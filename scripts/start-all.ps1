param([switch]$NoBrowser)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$runtimeDir = Join-Path $projectRoot 'data/runtime'
$logDir = Join-Path $runtimeDir 'logs'
$targetUrl = 'http://127.0.0.1:5000'
$backendPortCandidates = @(9000, 9300, 19000, 29000)
$frontendPortCandidates = @(5173, 4173, 3000, 5500, 8500)

function Require-Command([string]$name) {
    if (-not (Get-Command $name -ErrorAction SilentlyContinue)) {
        throw "缺少 $name。请先按 README 安装运行环境；脚本不会安装或升级系统软件。"
    }
}

function Http-Ready([string]$url, [string]$expected) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri $url -TimeoutSec 3
        return $response.StatusCode -eq 200 -and $response.Content.Contains($expected)
    } catch {
        return $false
    }
}

function Wait-Until([scriptblock]$condition, [int]$seconds, [string]$name, $worker = $null) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        if ($worker -and $worker.HasExited) { throw "$name 启动进程已退出；请查看 $logDir 中的日志。" }
        if (& $condition) { return }
        Start-Sleep -Seconds 2
    }
    throw "$name 未在 $seconds 秒内就绪；请查看 $logDir 中的日志。"
}

function Port-Owner([int]$port) {
    $listener = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($listener) { return $listener.OwningProcess }
    return $null
}

function Port-Available([int]$port) {
    $listener = $null
    try {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Parse('127.0.0.1'), $port)
        $listener.Start()
        return $true
    } catch {
        return $false
    } finally {
        if ($listener) { $listener.Stop() }
    }
}

function Get-SystemPort {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Parse('127.0.0.1'), 0)
    try {
        $listener.Start()
        return ([System.Net.IPEndPoint]$listener.LocalEndpoint).Port
    } finally {
        $listener.Stop()
    }
}

function Is-ProjectPort([int]$port, [string]$marker) {
    $ownerId = Port-Owner $port
    if (-not $ownerId) { return $false }
    $owner = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerId"
    return $owner -and $owner.CommandLine -like "*$marker*"
}

function Read-Port([string]$path) {
    if (-not (Test-Path -LiteralPath $path)) { return }
    $value = 0
    if ([int]::TryParse((Get-Content -LiteralPath $path -Raw), [ref]$value) -and $value -ge 1 -and $value -le 65535) {
        return $value
    }
}

function Docker-Ready {
    $previousPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        docker info --format '{{.ServerVersion}}' 2>$null | Out-Null
        return $LASTEXITCODE -eq 0
    } finally {
        $ErrorActionPreference = $previousPreference
    }
}

function Start-Worker([string]$name, [string]$scriptPath) {
    $process = Start-Process -FilePath (Get-Command powershell.exe).Source -WindowStyle Hidden -PassThru `
        -WorkingDirectory $projectRoot `
        -ArgumentList @('-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', "`"$scriptPath`"") `
        -RedirectStandardOutput (Join-Path $logDir "$name.out.log") `
        -RedirectStandardError (Join-Path $logDir "$name.err.log")
    Set-Content -LiteralPath (Join-Path $runtimeDir "$name.pid") -Value $process.Id -Encoding ascii
    Write-Host "已启动 $name（PID $($process.Id)）"
    return $process
}

Require-Command 'powershell.exe'
Require-Command 'docker'
Require-Command 'java'
Require-Command 'mvn'
Require-Command 'node'
Require-Command 'npm'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

$javaOutput = @(java --version)
$javaLine = $javaOutput[0]
if ($LASTEXITCODE -ne 0 -or $javaLine -notmatch '\b17\.') {
    throw '本项目需要 Java 17。当前 java 命令未指向 Java 17。'
}

if (-not (Docker-Ready)) {
    $desktop = 'C:\Program Files\Docker\Docker\Docker Desktop.exe'
    if (-not (Test-Path -LiteralPath $desktop)) { throw 'Docker Desktop 不可用，请先启动 Docker。' }
    Write-Host '正在启动 Docker Desktop...'
    Start-Process -FilePath $desktop -WindowStyle Hidden | Out-Null
    Wait-Until { Docker-Ready } 120 'Docker Desktop'
}

& (Join-Path $PSScriptRoot 'setup-dev-mysql.ps1')
if ($LASTEXITCODE -ne 0) { throw 'MySQL 容器启动失败' }
$targetContainer = docker ps -a --filter 'name=^/the-internet-demo$' --format '{{.Names}}'
if ($LASTEXITCODE -ne 0 -or $targetContainer -ne 'the-internet-demo') {
    throw '缺少 the-internet-demo 容器；请按 docs/06-阶段二实施记录.md 完成被测站部署。'
}
docker start the-internet-demo | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'The Internet 容器启动失败' }
Wait-Until { Http-Ready $targetUrl 'The Internet' } 45 'The Internet'
Write-Host 'The Internet 已就绪：127.0.0.1:5000'

if (-not (Test-Path -LiteralPath (Join-Path $projectRoot 'frontend/node_modules/vite'))) {
    Write-Host '首次运行：正在安装锁定的前端项目依赖...'
    Push-Location (Join-Path $projectRoot 'frontend')
    try {
        npm ci
        if ($LASTEXITCODE -ne 0) { throw 'npm ci 失败' }
    } finally { Pop-Location }
}

$browserCache = Join-Path $env:LOCALAPPDATA 'ms-playwright'
if (-not (Get-ChildItem -LiteralPath $browserCache -Directory -Filter 'chromium-*' -ErrorAction SilentlyContinue | Select-Object -First 1)) {
    Write-Host '首次运行：正在安装 Playwright Chromium...'
    Push-Location (Join-Path $projectRoot 'backend')
    try {
        mvn -q exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
        if ($LASTEXITCODE -ne 0) { throw 'Chromium 安装失败' }
    } finally { Pop-Location }
}

$backendPortPath = Join-Path $runtimeDir 'backend.port'
$frontendPortPath = Join-Path $runtimeDir 'frontend.port'
$backendPort = $null
foreach ($candidate in (@((Read-Port $backendPortPath)) + $backendPortCandidates | Where-Object { $_ } | Select-Object -Unique)) {
    if ((Is-ProjectPort $candidate 'com.graduation.smartwebtest.SmartWebTestApplication') -and
        (Http-Ready "http://127.0.0.1:$candidate/api/v1/health" '"status":"UP"')) {
        $backendPort = $candidate
        break
    }
}
if ($backendPort) {
    Write-Host "后端已在运行：127.0.0.1:$backendPort"
} else {
    $backendPort = $backendPortCandidates | Where-Object { Port-Available $_ } | Select-Object -First 1
    if (-not $backendPort) { $backendPort = Get-SystemPort }
    $env:SERVER_PORT = [string]$backendPort
    $backendUrl = "http://127.0.0.1:$backendPort/api/v1/health"
    Write-Host "正在使用可用端口 $backendPort 启动后端..."
    $worker = Start-Worker 'backend' (Join-Path $PSScriptRoot 'run-backend.ps1')
    Wait-Until { Http-Ready $backendUrl '"status":"UP"' } 120 '后端' $worker
    Write-Host "后端已就绪：127.0.0.1:$backendPort"
}
Set-Content -LiteralPath $backendPortPath -Value $backendPort -Encoding ascii
$env:VITE_WEBTEST_BACKEND_PORT = [string]$backendPort

$frontendPort = $null
foreach ($candidate in (@((Read-Port $frontendPortPath)) + $frontendPortCandidates | Where-Object { $_ } | Select-Object -Unique)) {
    $candidateUrl = "http://127.0.0.1:$candidate"
    if ((Is-ProjectPort $candidate (Join-Path $projectRoot 'frontend')) -and
        (Http-Ready $candidateUrl '<div id="root"></div>') -and
        (Http-Ready "$candidateUrl/api/v1/health" '"status":"UP"')) {
        $frontendPort = $candidate
        Write-Host "前端已在运行：127.0.0.1:$frontendPort"
        break
    }
}

if (-not $frontendPort) {
    foreach ($candidate in $frontendPortCandidates) {
        if (Port-Available $candidate) {
            $frontendPort = $candidate
            break
        }
    }
    if (-not $frontendPort) { $frontendPort = Get-SystemPort }
    $env:FRONTEND_PORT = [string]$frontendPort
    $frontendUrl = "http://127.0.0.1:$frontendPort"
    Write-Host "正在使用可用端口 $frontendPort 启动前端..."
    $worker = Start-Worker 'frontend' (Join-Path $PSScriptRoot 'run-frontend.ps1')
    Wait-Until { (Http-Ready $frontendUrl '<div id="root"></div>') -and (Http-Ready "$frontendUrl/api/v1/health" '"status":"UP"') } 60 '前端' $worker
    Write-Host "前端已就绪：127.0.0.1:$frontendPort"
}
$frontendUrl = "http://127.0.0.1:$frontendPort"
Set-Content -LiteralPath $frontendPortPath -Value $frontendPort -Encoding ascii

Write-Host ''
Write-Host "启动完成。平台：$frontendUrl"
Write-Host "MCP：http://127.0.0.1:$backendPort/mcp"
Write-Host '被测网站：http://127.0.0.1:5000'
Write-Host "运行日志：$logDir"
if (-not $NoBrowser) { Start-Process $frontendUrl | Out-Null }
