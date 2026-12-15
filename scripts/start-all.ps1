param(
    [ValidateSet('Start', 'Menu', 'Diagnose', 'RepairMysql', 'Stop', 'Logs')]
    [string]$Action = 'Start',
    [switch]$NoBrowser,
    [switch]$IncludeDatabase,
    [switch]$ResetDatabase,
    [int]$MysqlPort = 0
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\dev-common.ps1"
. "$PSScriptRoot\mysql-local.ps1"
Initialize-ProcessEnvironment

$projectRoot = $script:ProjectRoot
$runtimeDir = $script:RuntimeDir
$logDir = $script:LogDir
$targetUrl = $script:TargetUrl
$setupScript = Join-Path $PSScriptRoot 'setup-dev-mysql.ps1'
$preferredBackendPort = 0
if ($env:WEBTEST_BACKEND_PORT -match '^\d+$') { $preferredBackendPort = [int]$env:WEBTEST_BACKEND_PORT }
$backendPortCandidates = @()
if ($preferredBackendPort -gt 0) { $backendPortCandidates += $preferredBackendPort }
$backendPortCandidates += @(9000, 9300, 19000, 29000)
$backendPortCandidates = @($backendPortCandidates | Select-Object -Unique)
$frontendPortCandidates = @(5173, 4173, 3000, 5500, 8500)
$backendHealthMarker = '"status":"UP"'
$frontendRootMarker = '<div id="root"></div>'

New-Item -ItemType Directory -Force -Path $logDir | Out-Null

function Get-ListeningPortsByProcessName([string]$ProcessName) {
    $ports = @()
    try {
        $connections = Get-NetTCPConnection -State Listen -ErrorAction SilentlyContinue
        foreach ($connection in $connections) {
            $process = Get-Process -Id $connection.OwningProcess -ErrorAction SilentlyContinue
            if ($process -and $process.ProcessName -eq $ProcessName) { $ports += [int]$connection.LocalPort }
        }
    } catch { }
    return @($ports | Sort-Object -Unique)
}

function Test-BackendReady([int]$Port) {
    if ($Port -le 0) { return $false }
    return (Test-HttpReady "http://127.0.0.1:$Port/api/v1/health" $backendHealthMarker)
}

function Find-RunningBackend {
    $candidates = @()
    if ($preferredBackendPort -gt 0) { $candidates += $preferredBackendPort }
    $recorded = Read-RuntimePort 'backend'
    if ($recorded -gt 0) { $candidates += $recorded }
    $candidates += $backendPortCandidates
    $candidates += Get-ListeningPortsByProcessName 'java'
    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        if (Test-BackendReady $candidate) { return [int]$candidate }
    }
    return 0
}

function Test-FrontendPage([int]$Port) {
    if ($Port -le 0) { return $false }
    return (Test-HttpReady "http://127.0.0.1:$Port" $frontendRootMarker)
}

function Test-FrontendReady([int]$Port) {
    if ($Port -le 0) { return $false }
    $baseUrl = "http://127.0.0.1:$Port"
    return ((Test-FrontendPage $Port) -and (Test-HttpReady "$baseUrl/api/v1/health" $backendHealthMarker))
}

function Find-RunningFrontend {
    $candidates = @()
    $recorded = Read-RuntimePort 'frontend'
    if ($recorded -gt 0) { $candidates += $recorded }
    $candidates += $frontendPortCandidates
    $candidates += Get-ListeningPortsByProcessName 'node'
    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        if (Test-FrontendReady $candidate) { return [int]$candidate }
    }
    return 0
}

function Assert-Java17 {
    Require-Command 'java' '请安装 Java 17 并加入 PATH。'
    $javaOutput = @(& java --version 2>&1)
    $javaLine = "$($javaOutput | Select-Object -First 1)"
    if ($LASTEXITCODE -ne 0 -or $javaLine -notmatch '\b17\.') {
        throw '本项目需要 Java 17。当前 java 命令未指向 Java 17。'
    }
}

function Start-Worker([string]$Name, [string]$ScriptPath) {
    $process = Start-Process -FilePath (Get-Command powershell.exe).Source -WindowStyle Hidden -PassThru `
        -WorkingDirectory $projectRoot `
        -ArgumentList @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', "`"$ScriptPath`"") `
        -RedirectStandardOutput (Join-Path $logDir "$Name.out.log") `
        -RedirectStandardError (Join-Path $logDir "$Name.err.log")
    Write-WorkerPid $Name $process.Id
    Write-Step "已启动 $Name 启动进程（PID $($process.Id)）"
    return $process
}

function Start-DockerIfNeeded {
    if (Test-DockerReady) {
        Write-Ok "Docker 引擎已就绪（$(Get-DockerServerVersion)）"
        return
    }
    $desktop = 'C:\Program Files\Docker\Docker\Docker Desktop.exe'
    if (-not (Test-Path -LiteralPath $desktop)) {
        throw 'Docker 引擎未运行，且未找到 Docker Desktop；请先手动启动 Docker。'
    }
    Write-Step '正在启动 Docker Desktop...'
    Start-Process -FilePath $desktop -WindowStyle Hidden | Out-Null
    Wait-Until { Test-DockerReady } 180 'Docker Desktop'
    Write-Ok 'Docker 引擎已就绪'
}

function Ensure-TargetSite {
    if (Test-HttpReady $targetUrl 'PrestaShop') {
        Write-Ok "被测网站已就绪：$targetUrl"
    } else {
        Write-Warn "被测网站暂不可用（$targetUrl）。平台仍会启动，请确认 PrestaShop 容器已运行。"
    }
}

function Ensure-FrontendDependencies {
    if (-not (Test-Path -LiteralPath (Join-Path $projectRoot 'frontend/node_modules/vite'))) {
        Write-Step '首次运行：正在安装锁定的前端项目依赖...'
        Push-Location (Join-Path $projectRoot 'frontend')
        try {
            & npm ci
            if ($LASTEXITCODE -ne 0) { throw 'npm ci 失败' }
        } finally { Pop-Location }
    }

    $browserCache = Join-Path $env:LOCALAPPDATA 'ms-playwright'
    $chromium = Get-ChildItem -LiteralPath $browserCache -Directory -Filter 'chromium-*' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $chromium) {
        Write-Step '首次运行：正在安装 Playwright Chromium...'
        Push-Location (Join-Path $projectRoot 'backend')
        try {
            mvn -q exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
            if ($LASTEXITCODE -ne 0) { throw 'Chromium 安装失败' }
        } finally { Pop-Location }
    }
}

function Read-BackendDatabaseUrl {
    $path = Join-Path $runtimeDir 'backend.dburl'
    if (-not (Test-Path -LiteralPath $path)) { return '' }
    return ([IO.File]::ReadAllText($path)).Trim()
}

function Write-BackendDatabaseUrl([string]$Url) {
    New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
    [IO.File]::WriteAllText((Join-Path $runtimeDir 'backend.dburl'), $Url, (New-Object System.Text.UTF8Encoding($false)))
}

function Remove-StaleWorkerPid([string]$Name) {
    $workerId = Read-WorkerPid $Name
    if ($workerId -gt 0 -and -not (Test-ProcessAlive $workerId)) {
        Remove-WorkerPid $Name
    }
}

function Stop-Worker([string]$Name) {
    $stopped = $false
    $workerId = Read-WorkerPid $Name
    if ($workerId -gt 0) {
        if (Test-ProcessAlive $workerId) {
            if (Stop-ProcessTree $workerId) {
                Write-Ok "已停止 $Name（PID $workerId 及其子进程）"
                $stopped = $true
            } else {
                Write-Warn "停止 $Name 的进程 $workerId 失败"
            }
        } else {
            Write-Info "$Name 的 PID 文件已过期，已清理"
        }
        Remove-WorkerPid $Name
    }
    return $stopped
}

# 结束占用指定端口的本项目服务进程（用于清理旧启动器或手动启动的遗留进程）。
function Stop-PortOwner([string]$Name, [int]$Port) {
    $ownerId = Get-PortOwnerProcessId $Port
    if ($ownerId -le 0) { return $false }
    if (Stop-ProcessTree $ownerId) {
        Write-Ok "已停止占用端口 $Port 的 $Name 进程（PID $ownerId）"
        return $true
    }
    Write-Warn "停止占用端口 $Port 的进程 $ownerId 失败"
    return $false
}

function Stop-BackendService {
    $stopped = Stop-Worker 'backend'
    $port = Read-RuntimePort 'backend'
    if ($port -gt 0 -and (Test-BackendReady $port)) {
        if (Stop-PortOwner '后端' $port) { $stopped = $true }
    }
    return $stopped
}

function Stop-FrontendService {
    $stopped = Stop-Worker 'frontend'
    $port = Read-RuntimePort 'frontend'
    # 后端停止后前端代理会返回 502，因此只要求前端页面仍是本项目页面即可判定归属。
    if ($port -gt 0 -and ((Test-FrontendPage $port) -or (Test-FrontendReady $port))) {
        if (Stop-PortOwner '前端' $port) { $stopped = $true }
    }
    return $stopped
}

# 启动前端前清理占用记录端口的遗留前端（例如后端端口变化后代理失效的旧实例）。
function Remove-OrphanFrontend {
    $port = Read-RuntimePort 'frontend'
    if ($port -gt 0 -and ((Test-FrontendPage $port) -or (Test-FrontendReady $port))) {
        Write-Warn "端口 $port 上仍有旧的前端实例，正在停止..."
        Stop-PortOwner '前端' $port | Out-Null
        Start-Sleep -Seconds 1
    }
}

function Stop-Platform([switch]$IncludeDatabase) {
    Write-Section '停止平台服务'
    $frontendStopped = Stop-FrontendService
    $backendStopped = Stop-BackendService
    if (-not $frontendStopped -and -not $backendStopped) {
        Write-Info '未发现正在运行的前后端进程（可能已停止）。'
    }

    if ($IncludeDatabase) {
        Stop-MySqlContainer
    } else {
        Write-Info 'MySQL 容器保持运行（如需停止：菜单 4 执行时可选择，或运行 scripts/setup-dev-mysql.ps1 -Action Stop）。'
    }
    Write-Info 'Docker Desktop 不会自动退出。'
}

function Show-Status {
    Write-Section '本地环境状态检查'
    $problems = @()

    if (Test-DockerReady) {
        Write-Ok "Docker 引擎：$(Get-DockerServerVersion)"
    } else {
        Write-Fail 'Docker 引擎未运行'
        $problems += 'Docker Desktop 未启动：先启动 Docker Desktop，再选择 1 启动。'
    }

    Show-MySqlStatus
    $mysql = Get-MySqlStatus
    if (-not ($mysql.State -eq 'running' -and $mysql.PublishedPort -and $mysql.HostReachable -and $mysql.AppLoginOk)) {
        $problems += 'MySQL 不可用：选择 3 修复（自动重建容器并挑选可用端口，数据卷保留）。'
    }

    if (Test-HttpReady $targetUrl 'PrestaShop') {
        Write-Ok "被测网站（PrestaShop）：$targetUrl 可访问"
    } else {
        Write-Warn "被测网站未运行：$targetUrl（不影响平台启动）"
    }

    $backendPort = Find-RunningBackend
    if ($backendPort -gt 0) {
        Write-Ok "后端：http://127.0.0.1:$backendPort（健康检查 UP）"
    } else {
        Write-Fail '后端未运行或健康检查未通过'
        $problems += '后端未运行：选择 1 启动。'
    }

    $frontendPort = Find-RunningFrontend
    if ($frontendPort -gt 0) {
        Write-Ok "前端：http://127.0.0.1:$frontendPort"
    } else {
        $recordedFrontendPort = Read-RuntimePort 'frontend'
        if ($recordedFrontendPort -gt 0 -and (Test-FrontendPage $recordedFrontendPort)) {
            Write-Warn "前端页面仍在 http://127.0.0.1:$recordedFrontendPort，但 API 代理不可用（后端已停止或端口已变化）"
            $problems += '前端代理失效：选择 1 会自动重启前端。'
        } else {
            Write-Fail '前端未运行或页面检查未通过'
            $problems += '前端未运行：选择 1 启动。'
        }
    }

    foreach ($name in @('backend', 'frontend')) {
        $workerId = Read-WorkerPid $name
        if ($workerId -gt 0 -and -not (Test-ProcessAlive $workerId)) {
            Write-Warn "$name 的 PID 文件已过期（启动时会自动清理）"
        }
    }

    Write-Section '结论'
    if ($problems.Count -eq 0) {
        Write-Ok '全部服务正常；再次运行菜单 1 会复用现有服务，不会重复启动。'
        return $true
    }
    foreach ($problem in $problems) { Write-Fail $problem }
    Write-Info '提示：菜单 1 = 一键启动/复用；菜单 3 = 修复 MySQL 容器与端口映射。'
    return $false
}

function Show-RuntimeLogs {
    Write-Section '运行日志（最后 40 行）'
    $found = $false
    foreach ($name in @('backend', 'frontend')) {
        foreach ($suffix in @('out', 'err')) {
            $path = Join-Path $logDir "$name.$suffix.log"
            if (-not (Test-Path -LiteralPath $path)) { continue }
            $found = $true
            Write-Host ''
            Write-Host "  ---- $name.$suffix.log ----" -ForegroundColor DarkCyan
            foreach ($line in (Get-LogTail $path 40)) { Write-Host "  $line" }
        }
    }
    if (-not $found) { Write-Info "暂无日志文件：$logDir" }

    if (Test-ContainerExists $script:MySqlContainerName) {
        Write-Host ''
        Write-Host '  ---- MySQL 容器日志 ----' -ForegroundColor DarkCyan
        $result = Invoke-External 'docker' @('logs', '--tail', '30', $script:MySqlContainerName)
        foreach ($line in $result.Output) { Write-Host "  $line" }
    }
    Write-Info "完整日志目录：$logDir"
}

function Ensure-Backend([string]$DatabaseUrl) {
    $backendPort = Find-RunningBackend
    if ($backendPort -gt 0) {
        Remove-StaleWorkerPid 'backend'
        $recordedDatabaseUrl = Read-BackendDatabaseUrl
        if ($recordedDatabaseUrl -and $recordedDatabaseUrl -ne $DatabaseUrl) {
            Write-Warn '现有后端连接的数据库地址与当前 MySQL 不一致，正在重启后端...'
            Stop-BackendService | Out-Null
            Start-Sleep -Seconds 1
        } else {
            Write-RuntimePort 'backend' $backendPort
            Write-Ok "后端已在运行，复用：http://127.0.0.1:$backendPort"
            return $backendPort
        }
    }

    $workerId = Read-WorkerPid 'backend'
    if ($workerId -gt 0 -and (Test-ProcessAlive $workerId)) {
        $recorded = Read-RuntimePort 'backend'
        if ($recorded -gt 0) {
            Write-Warn "后端启动进程仍在运行（PID $workerId），但健康检查未通过；最多再等 30 秒..."
            try {
                Wait-Until { Test-BackendReady $recorded } 30 '后端' $null
                Write-RuntimePort 'backend' $recorded
                Write-BackendDatabaseUrl $DatabaseUrl
                Write-Ok "后端已就绪：http://127.0.0.1:$recorded"
                return $recorded
            } catch {
                Write-Warn '后端进程无响应，已停止并重新启动。'
            }
        }
        Stop-ProcessTree $workerId | Out-Null
        Remove-WorkerPid 'backend'
        Start-Sleep -Seconds 1
    } elseif ($workerId -gt 0) {
        Remove-WorkerPid 'backend'
    }

    $port = $backendPortCandidates | Where-Object { Test-LocalPortBindable $_ } | Select-Object -First 1
    if (-not $port) { $port = Get-FreeTcpPort }
    if (-not $port) { throw '找不到可用于后端的主机端口。' }

    $env:SERVER_PORT = [string]$port
    $env:DB_URL = $DatabaseUrl
    Write-Step "正在使用端口 $port 启动后端..."
    $worker = Start-Worker 'backend' (Join-Path $PSScriptRoot 'run-backend.ps1')
    Wait-Until { Test-BackendReady $port } 180 '后端' $worker
    Write-RuntimePort 'backend' $port
    Write-BackendDatabaseUrl $DatabaseUrl
    Write-Ok "后端已就绪：http://127.0.0.1:$port"
    return $port
}

function Ensure-Frontend([int]$BackendPort) {
    $frontendPort = Find-RunningFrontend
    if ($frontendPort -gt 0) {
        Remove-StaleWorkerPid 'frontend'
        Write-RuntimePort 'frontend' $frontendPort
        Write-Ok "前端已在运行，复用：http://127.0.0.1:$frontendPort"
        return $frontendPort
    }

    $workerId = Read-WorkerPid 'frontend'
    if ($workerId -gt 0 -and (Test-ProcessAlive $workerId)) {
        $recorded = Read-RuntimePort 'frontend'
        if ($recorded -gt 0) {
            Write-Warn "前端启动进程仍在运行（PID $workerId），但页面检查未通过；最多再等 30 秒..."
            try {
                Wait-Until { Test-FrontendReady $recorded } 30 '前端' $null
                Write-Ok "前端已就绪：http://127.0.0.1:$recorded"
                return $recorded
            } catch {
                Write-Warn '前端进程无响应，已停止并重新启动。'
            }
        }
        Stop-ProcessTree $workerId | Out-Null
        Remove-WorkerPid 'frontend'
        Start-Sleep -Seconds 1
    } elseif ($workerId -gt 0) {
        Remove-WorkerPid 'frontend'
    }

    Remove-OrphanFrontend

    $port = $frontendPortCandidates | Where-Object { Test-LocalPortBindable $_ } | Select-Object -First 1
    if (-not $port) { $port = Get-FreeTcpPort }
    if (-not $port) { throw '找不到可用于前端的主机端口。' }

    $env:FRONTEND_PORT = [string]$port
    $env:VITE_WEBTEST_BACKEND_PORT = [string]$BackendPort
    Write-Step "正在使用端口 $port 启动前端..."
    $worker = Start-Worker 'frontend' (Join-Path $PSScriptRoot 'run-frontend.ps1')
    $frontendUrl = "http://127.0.0.1:$port"
    Wait-Until { (Test-HttpReady $frontendUrl $frontendRootMarker) -and (Test-HttpReady "$frontendUrl/api/v1/health" $backendHealthMarker) } 90 '前端' $worker
    Write-RuntimePort 'frontend' $port
    Write-Ok "前端已就绪：http://127.0.0.1:$port"
    return $port
}

function Invoke-StartPlatform {
    Write-Section '启动本地环境'
    Require-Command 'powershell.exe'
    Require-Command 'docker' '请先安装并启动 Docker Desktop。'
    Require-Command 'mvn' '请先安装 Maven 并加入 PATH。'
    Require-Command 'node' '请先安装 Node.js 并加入 PATH。'
    Require-Command 'npm' '请先安装 npm（随 Node.js 提供）。'
    Assert-Java17

    Start-DockerIfNeeded

    # MySQL：状态正确就复用；端口映射失效会自动重建（保留数据卷）。
    $previousMysqlPort = Read-RuntimePort 'mysql'
    Write-Step '检查 MySQL 容器与端口映射...'
    try {
        & $setupScript -Action Ensure -Port $MysqlPort
    } catch {
        Write-Fail $_.Exception.Message
        Write-Info '提示：在菜单选择 3 修复 MySQL 容器与端口映射，或执行 scripts/setup-dev-mysql.ps1 -Action Repair。'
        throw
    }
    $mysqlPort = Read-RuntimePort 'mysql'
    if ($mysqlPort -le 0) { throw '未能确定 MySQL 主机端口。' }
    Write-Ok "MySQL 已就绪：127.0.0.1:$mysqlPort"

    if ($previousMysqlPort -gt 0 -and $previousMysqlPort -ne $mysqlPort) {
        $runningBackend = Find-RunningBackend
        if ($runningBackend -gt 0) {
            Write-Warn "MySQL 主机端口由 $previousMysqlPort 变为 $mysqlPort，正在重启后端以连接新端口..."
            Stop-BackendService | Out-Null
        }
    }
    $databaseUrl = "jdbc:mysql://127.0.0.1:$mysqlPort/smart_web_test?connectionTimeZone=UTC"

    Ensure-TargetSite
    Ensure-FrontendDependencies

    $backendPort = Ensure-Backend $databaseUrl
    $frontendPort = Ensure-Frontend $backendPort
    $frontendUrl = "http://127.0.0.1:$frontendPort"

    Write-Section '启动完成'
    Write-Ok "平台：$frontendUrl"
    Write-Step "MCP：http://127.0.0.1:$backendPort/mcp"
    Write-Step "被测网站（PrestaShop）：$targetUrl"
    Write-Step "MySQL：127.0.0.1:$mysqlPort"
    Write-Step "运行日志：$logDir"
    Write-Info '服务在后台运行，关闭此窗口不会停止服务。'

    if (-not $NoBrowser) {
        Start-Process $frontendUrl | Out-Null
    }
}

function Invoke-RepairMysql {
    Write-Section '修复 MySQL 容器与端口映射'
    $previousPort = Read-RuntimePort 'mysql'
    & $setupScript -Action Repair -Port $MysqlPort -ResetVolume:$ResetDatabase
    $newPort = Read-RuntimePort 'mysql'
    if ($newPort -gt 0) {
        Write-Ok "MySQL 修复完成：127.0.0.1:$newPort"
    }
    if ($previousPort -gt 0 -and $newPort -gt 0 -and $previousPort -ne $newPort) {
        if ((Find-RunningBackend) -gt 0) {
            Write-Warn "数据库端口已变化（$previousPort -> $newPort）。正在重启后端以使用新端口..."
            Stop-BackendService | Out-Null
            Write-Info '请在菜单选择 1 重新启动后端。'
        }
    }
}

function Show-MainMenu {
    while ($true) {
        Write-Host ''
        Write-Host '  ==================================================' -ForegroundColor Cyan
        Write-Host '     智能 Web 测试平台 · 一键启动' -ForegroundColor Cyan
        Write-Host '  ==================================================' -ForegroundColor Cyan
        Write-Host '    1. 一键启动 / 复用已运行的服务'
        Write-Host '    2. 检查运行状态（诊断）'
        Write-Host '    3. 修复 MySQL 容器与端口映射'
        Write-Host '    4. 停止平台服务'
        Write-Host '    5. 查看运行日志'
        Write-Host '    0. 退出'
        Write-Host ''
        $choice = ''
        try { $choice = Read-Host '  请选择' } catch { return }
        if (-not $choice) { continue }

        switch ($choice.Trim()) {
            '0' { Write-Host ''; Write-Host '  已退出。'; return }
            '1' {
                try { Invoke-StartPlatform } catch { Write-Fail $_.Exception.Message }
                Wait-MenuReturn
                break
            }
            '2' {
                try { Show-Status | Out-Null } catch { Write-Fail $_.Exception.Message }
                Wait-MenuReturn
                break
            }
            '3' {
                try { Invoke-RepairMysql } catch { Write-Fail $_.Exception.Message }
                Wait-MenuReturn
                break
            }
            '4' {
                try {
                    $answer = Read-Host '  同时停止 MySQL 容器吗？(y/N)'
                    $includeDatabase = ($answer -eq 'y' -or $answer -eq 'Y')
                    Stop-Platform -IncludeDatabase:$includeDatabase
                } catch { Write-Fail $_.Exception.Message }
                Wait-MenuReturn
                break
            }
            '5' {
                try { Show-RuntimeLogs } catch { Write-Fail $_.Exception.Message }
                Wait-MenuReturn
                break
            }
            default {
                Write-Warn '无效选项，请输入 0-5。'
                Start-Sleep -Milliseconds 600
                break
            }
        }
    }
}

function Wait-MenuReturn {
    Write-Host ''
    try { Read-Host '按 Enter 返回菜单（Ctrl+C 退出）' | Out-Null } catch { }
}

switch ($Action) {
    'Menu' {
        Show-MainMenu
        exit 0
    }
    'Start' {
        try {
            Invoke-StartPlatform
            exit 0
        } catch {
            Write-Host ''
            Write-Fail $_.Exception.Message
            exit 1
        }
    }
    'Diagnose' {
        try {
            Show-Status | Out-Null
            exit 0
        } catch {
            Write-Fail $_.Exception.Message
            exit 1
        }
    }
    'RepairMysql' {
        try {
            Invoke-RepairMysql
            exit 0
        } catch {
            Write-Host ''
            Write-Fail $_.Exception.Message
            exit 1
        }
    }
    'Stop' {
        try {
            Stop-Platform -IncludeDatabase:$IncludeDatabase
            exit 0
        } catch {
            Write-Host ''
            Write-Fail $_.Exception.Message
            exit 1
        }
    }
    'Logs' {
        try {
            Show-RuntimeLogs
            exit 0
        } catch {
            Write-Fail $_.Exception.Message
            exit 1
        }
    }
}
