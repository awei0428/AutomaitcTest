# dev-common.ps1 — 本地一键启动脚本共用的工具函数。
# 用法：. "$PSScriptRoot\dev-common.ps1"

$script:ProjectRoot = if ($PSScriptRoot) { Split-Path -Parent $PSScriptRoot } else { (Get-Location).ProviderPath }
$script:RuntimeDir = Join-Path $script:ProjectRoot 'data/runtime'
$script:LogDir = Join-Path $script:RuntimeDir 'logs'
$script:SecretPath = Join-Path $script:ProjectRoot '.env.local'
$script:MySqlContainerName = 'smart-web-test-mysql'
$script:MySqlVolumeName = 'smart-web-test-mysql-data'
$script:ShopPort = 18088
$shopPortFile = Join-Path $script:RuntimeDir 'prestashop.port'
if (Test-Path -LiteralPath $shopPortFile) {
    $parsedShopPort = 0
    if ([int]::TryParse((Get-Content -LiteralPath $shopPortFile -Raw).Trim(), [ref]$parsedShopPort) -and $parsedShopPort -ge 1 -and $parsedShopPort -le 65535) {
        $script:ShopPort = $parsedShopPort
    }
}
$script:TargetUrl = "http://127.0.0.1:$($script:ShopPort)"

function Write-Section([string]$Title) {
    Write-Host ''
    Write-Host ('=' * 66) -ForegroundColor DarkCyan
    Write-Host "  $Title" -ForegroundColor Cyan
    Write-Host ('=' * 66) -ForegroundColor DarkCyan
}

function Write-Step([string]$Message) { Write-Host "  $Message" }
function Write-Info([string]$Message) { Write-Host "  $Message" -ForegroundColor Gray }
function Write-Ok([string]$Message) { Write-Host "  [正常] $Message" -ForegroundColor Green }
function Write-Warn([string]$Message) { Write-Host "  [警告] $Message" -ForegroundColor Yellow }
function Write-Fail([string]$Message) { Write-Host "  [异常] $Message" -ForegroundColor Red }

function Require-Command([string]$Name, [string]$Hint) {
    if (-not (Get-Command $Name -ErrorAction SilentlyContinue)) {
        if (-not $Hint) { $Hint = "请先安装 $Name（脚本不会自动安装系统软件）。" }
        throw "缺少 $Name。$Hint"
    }
}

# PowerShell 5.1 在环境变量里存在仅大小写不同的重名项（如 no_proxy 与 NO_PROXY）时，
# Start-Process 和 Env: 提供程序会报 “Item has already been added”；启动前先按名称去重。
function Initialize-ProcessEnvironment {
    try {
        $variables = [Environment]::GetEnvironmentVariables()
        $seen = @{}
        foreach ($key in @($variables.Keys)) {
            $lower = "$key".ToLowerInvariant()
            if ($seen.ContainsKey($lower)) {
                [Environment]::SetEnvironmentVariable("$key", $null, 'Process')
            } else {
                $seen[$lower] = $true
            }
        }
    } catch {
        # 个别环境不允许修改进程级变量；失败时继续，不影响启动流程。
    }
}

# 运行外部命令并把输出与退出码一起返回，避免 NativeCommandError 中断流程。
function Invoke-External([string]$FilePath, [string[]]$Arguments) {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & $FilePath @Arguments 2>&1
        $exitCode = $LASTEXITCODE
        if ($null -eq $exitCode) { $exitCode = 0 }
        return [pscustomobject]@{
            ExitCode = $exitCode
            Output   = @($output | ForEach-Object { "$_" })
        }
    } finally {
        $ErrorActionPreference = $previousPreference
    }
}

function Test-DockerReady {
    $result = Invoke-External 'docker' @('info', '--format', '{{.ServerVersion}}')
    return ($result.ExitCode -eq 0 -and (($result.Output -join '').Trim().Length -gt 0))
}

function Get-DockerServerVersion {
    $result = Invoke-External 'docker' @('info', '--format', '{{.ServerVersion}}')
    if ($result.ExitCode -ne 0) { return $null }
    return (($result.Output -join '').Trim())
}

function Test-ContainerExists([string]$Name) {
    if (-not $Name) { return $false }
    $result = Invoke-External 'docker' @('inspect', '--format', '{{.State.Status}}', $Name)
    return ($result.ExitCode -eq 0)
}

function Get-ContainerState([string]$Name) {
    if (-not $Name) { return $null }
    $result = Invoke-External 'docker' @('inspect', '--format', '{{.State.Status}}', $Name)
    if ($result.ExitCode -ne 0) { return $null }
    return (($result.Output | Select-Object -First 1) -as [string]).Trim()
}

function Get-ContainerPublishedPort([string]$Name, [string]$ContainerPort) {
    if (-not $Name) { return $null }
    $result = Invoke-External 'docker' @('port', $Name, $ContainerPort)
    if ($result.ExitCode -ne 0) { return $null }
    foreach ($line in $result.Output) {
        if ("$line" -match ':(\d+)\s*$') { return [int]$Matches[1] }
    }
    return $null
}

function Test-DockerVolume([string]$Name) {
    if (-not $Name) { return $false }
    $result = Invoke-External 'docker' @('volume', 'ls', '--filter', "name=^$Name`$", '--format', '{{.Name}}')
    if ($result.ExitCode -ne 0) { return $false }
    return (@($result.Output) -contains $Name)
}

# 本机 127.0.0.1 端口当前能否绑定；Windows 保留端口（Hyper-V/WinNAT）会返回 false。
function Test-LocalPortBindable([int]$Port) {
    if ($Port -le 0 -or $Port -gt 65535) { return $false }
    $listener = $null
    try {
        $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Parse('127.0.0.1'), $Port)
        $listener.Start()
        return $true
    } catch {
        return $false
    } finally {
        if ($listener) { try { $listener.Stop() } catch { } }
    }
}

function Test-LocalTcpPort([int]$Port, [int]$TimeoutMs = 800) {
    if ($Port -le 0 -or $Port -gt 65535) { return $false }
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect('127.0.0.1', $Port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($TimeoutMs)) { return $false }
        $client.EndConnect($async)
        return $true
    } catch {
        return $false
    } finally {
        try { $client.Close() } catch { }
    }
}

function Get-FreeTcpPort {
    $listener = $null
    try {
        $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Parse('127.0.0.1'), 0)
        $listener.Start()
        return [int]([System.Net.IPEndPoint]$listener.LocalEndpoint).Port
    } catch {
        return 0
    } finally {
        if ($listener) { try { $listener.Stop() } catch { } }
    }
}

function Get-PortOwnerProcessId([int]$Port) {
    try {
        $connection = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($connection) { return [int]$connection.OwningProcess }
    } catch { }
    return 0
}

function Get-WindowsExcludedTcpRanges {
    $ranges = @()
    $result = Invoke-External 'netsh' @('interface', 'ipv4', 'show', 'excludedportrange', 'protocol=tcp')
    if ($result.ExitCode -ne 0) { return $ranges }
    foreach ($line in $result.Output) {
        if ("$line" -match '^\s*(\d{1,5})\s+(\d{1,5})\s*(\*)?\s*$') {
            $ranges += [pscustomobject]@{
                Start        = [int]$Matches[1]
                End          = [int]$Matches[2]
                Administered = [bool]($Matches[3])
            }
        }
    }
    return $ranges
}

function Find-ExcludedRangeContaining([int]$Port) {
    foreach ($range in (Get-WindowsExcludedTcpRanges)) {
        if ($Port -ge $range.Start -and $Port -le $range.End) { return $range }
    }
    return $null
}

# 返回 Docker 容器已经占用的宿主机端口（含已停止容器），用于避开重复映射。
function Get-DockerPublishedHostPorts {
    $items = @()
    $result = Invoke-External 'docker' @('ps', '-a', '--format', '{{.Names}}|{{.Ports}}')
    if ($result.ExitCode -ne 0) { return $items }
    foreach ($line in $result.Output) {
        $parts = "$line" -split '\|', 2
        if ($parts.Count -lt 2) { continue }
        $name = $parts[0].Trim()
        foreach ($match in [regex]::Matches($parts[1], ':(\d+)->')) {
            $items += [pscustomobject]@{ Name = $name; HostPort = [int]$match.Groups[1].Value }
        }
    }
    return $items
}

function Test-DockerHostPortBusy([int]$Port, [string]$ExcludeContainer) {
    foreach ($item in (Get-DockerPublishedHostPorts)) {
        if ($item.HostPort -eq $Port -and $item.Name -ne $ExcludeContainer) { return $true }
    }
    return $false
}

# 解释端口为什么不可用；可用时返回空字符串。
function Get-PortConflictReason([int]$Port, [string]$ExcludeContainer = '') {
    if ($Port -le 0 -or $Port -gt 65535) { return '' }
    $range = Find-ExcludedRangeContaining $Port
    if ($range) {
        return "端口 $Port 位于 Windows 保留区间 $($range.Start)-$($range.End)（Hyper-V/WinNAT 预留），Docker 无法绑定"
    }
    foreach ($item in (Get-DockerPublishedHostPorts)) {
        if ($item.HostPort -eq $Port -and $item.Name -ne $ExcludeContainer) {
            return "端口 $Port 已被 Docker 容器 $($item.Name) 映射"
        }
    }
    $ownerId = Get-PortOwnerProcessId $Port
    if ($ownerId) {
        $process = Get-Process -Id $ownerId -ErrorAction SilentlyContinue
        $name = if ($process) { $process.ProcessName } else { '未知进程' }
        return "端口 $Port 已被进程 $name（PID $ownerId）占用"
    }
    if (-not (Test-LocalPortBindable $Port)) {
        return "端口 $Port 当前不可绑定（可能被系统保留或占用）"
    }
    return ''
}

function Test-HttpReady([string]$Url, [string]$Expected, [int]$TimeoutSec = 3) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec $TimeoutSec
        return ($response.StatusCode -eq 200 -and $response.Content.Contains($Expected))
    } catch {
        return $false
    }
}

function Wait-Until([scriptblock]$Condition, [int]$Seconds, [string]$Name, $Worker = $null, [int]$IntervalSec = 2) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        if ($Worker -and $Worker.HasExited) {
            throw "$Name 启动进程已退出（退出码 $($Worker.ExitCode)）；请查看 $script:LogDir 中的日志。"
        }
        if (& $Condition) { return }
        Start-Sleep -Seconds $IntervalSec
    }
    throw "$Name 未在 $Seconds 秒内就绪；请查看 $script:LogDir 中的日志。"
}

function Get-RuntimePath([string]$FileName) {
    return (Join-Path $script:RuntimeDir $FileName)
}

function Read-RuntimePort([string]$Name) {
    $path = Join-Path $script:RuntimeDir "$Name.port"
    if (-not (Test-Path -LiteralPath $path)) { return 0 }
    $text = ([IO.File]::ReadAllText($path)).Trim()
    $value = 0
    if ([int]::TryParse($text, [ref]$value) -and $value -ge 1 -and $value -le 65535) { return $value }
    return 0
}

function Write-RuntimePort([string]$Name, [int]$Port) {
    New-Item -ItemType Directory -Force -Path $script:RuntimeDir | Out-Null
    [IO.File]::WriteAllText((Join-Path $script:RuntimeDir "$Name.port"), [string]$Port, (New-Object System.Text.ASCIIEncoding))
}

function Read-WorkerPid([string]$Name) {
    $path = Join-Path $script:RuntimeDir "$Name.pid"
    if (-not (Test-Path -LiteralPath $path)) { return 0 }
    $value = 0
    if ([int]::TryParse((([IO.File]::ReadAllText($path)).Trim()), [ref]$value) -and $value -gt 0) { return $value }
    return 0
}

function Write-WorkerPid([string]$Name, [int]$ProcessId) {
    New-Item -ItemType Directory -Force -Path $script:RuntimeDir | Out-Null
    [IO.File]::WriteAllText((Join-Path $script:RuntimeDir "$Name.pid"), [string]$ProcessId, (New-Object System.Text.ASCIIEncoding))
}

function Remove-WorkerPid([string]$Name) {
    $path = Join-Path $script:RuntimeDir "$Name.pid"
    if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path -Force -ErrorAction SilentlyContinue }
}

function Test-ProcessAlive([int]$ProcessId) {
    if ($ProcessId -le 0) { return $false }
    $process = Get-Process -Id $ProcessId -ErrorAction SilentlyContinue
    return [bool]$process
}

function Get-ProcessCommandLineById([int]$ProcessId) {
    try {
        $process = Get-CimInstance Win32_Process -Filter "ProcessId = $ProcessId" -ErrorAction SilentlyContinue
        if ($process) { return [string]$process.CommandLine }
    } catch { }
    return ''
}

# 结束进程及其子进程；失败返回 false 而不抛异常。
function Stop-ProcessTree([int]$ProcessId) {
    if ($ProcessId -le 0) { return $false }
    if (-not (Test-ProcessAlive $ProcessId)) { return $true }
    $result = Invoke-External 'taskkill.exe' @('/PID', [string]$ProcessId, '/T', '/F')
    return ($result.ExitCode -eq 0)
}

function Get-DotEnv([string]$Path) {
    $values = @{}
    if (-not (Test-Path -LiteralPath $Path)) { return $values }
    foreach ($line in [IO.File]::ReadAllLines($Path)) {
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)$') {
            $values[$Matches[1]] = $Matches[2].Trim()
        }
    }
    return $values
}

function Get-LogTail([string]$Path, [int]$Lines = 40) {
    if (-not (Test-Path -LiteralPath $Path)) { return @() }
    try {
        return @(Get-Content -LiteralPath $Path -Tail $Lines -ErrorAction SilentlyContinue)
    } catch {
        return @()
    }
}
