param([switch]$NoBrowser)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$runtimeDir = Join-Path $projectRoot 'data/runtime'
$logDir = Join-Path $runtimeDir 'logs'
$backendUrl = 'http://127.0.0.1:9000/api/v1/health'
$targetUrl = 'http://127.0.0.1:5000'
$frontendPortCandidates = @(4173, 5173, 3000, 5500, 8500)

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

function Wait-Until([scriptblock]$condition, [int]$seconds, [string]$name) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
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

function Assert-ProjectPort([int]$port, [string]$marker) {
    $ownerId = Port-Owner $port
    if (-not $ownerId) { throw "$port 端口没有监听进程，服务状态可能已经变化。" }
    $owner = Get-CimInstance Win32_Process -Filter "ProcessId = $ownerId"
    if (-not $owner -or $owner.CommandLine -notlike "*$marker*") {
        throw "$port 端口由其他程序占用，无法复用。"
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

if (Http-Ready $backendUrl '"status":"UP"') {
    Assert-ProjectPort 9000 'com.graduation.smartwebtest.SmartWebTestApplication'
    Write-Host '后端已在运行：127.0.0.1:9000'
} else {
    if (Port-Owner 9000) { throw '9000 端口被其他进程占用。请关闭占用进程后重试。' }
    Start-Worker 'backend' (Join-Path $PSScriptRoot 'run-backend.ps1')
    Wait-Until { Http-Ready $backendUrl '"status":"UP"' } 120 '后端'
    Write-Host '后端已就绪：127.0.0.1:9000'
}

$frontendPort = $null
foreach ($candidate in $frontendPortCandidates) {
    $candidateUrl = "http://127.0.0.1:$candidate"
    if (Http-Ready $candidateUrl '<div id="root"></div>') {
        $ownerId = Port-Owner $candidate
        $owner = if ($ownerId) { Get-CimInstance Win32_Process -Filter "ProcessId = $ownerId" } else { $null }
        if ($owner -and $owner.CommandLine -like "*$(Join-Path $projectRoot 'frontend')*") {
            $frontendPort = $candidate
            Write-Host "前端已在运行：127.0.0.1:$frontendPort"
            break
        }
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
    Start-Worker 'frontend' (Join-Path $PSScriptRoot 'run-frontend.ps1')
    Wait-Until { Http-Ready $frontendUrl '<div id="root"></div>' } 60 '前端'
    Write-Host "前端已就绪：127.0.0.1:$frontendPort"
}
$frontendUrl = "http://127.0.0.1:$frontendPort"

Write-Host ''
Write-Host "启动完成。平台：$frontendUrl"
Write-Host '被测网站：http://127.0.0.1:5000'
Write-Host "运行日志：$logDir"
if (-not $NoBrowser) { Start-Process $frontendUrl | Out-Null }
