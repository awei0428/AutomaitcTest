$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location (Join-Path $projectRoot 'frontend')
try {
    if (-not $env:FRONTEND_PORT) { throw '缺少前端端口，请通过 start.cmd 启动。' }
    npm run dev -- --strictPort --port $env:FRONTEND_PORT
    if ($LASTEXITCODE -ne 0) { throw '前端服务启动失败' }
} finally {
    Pop-Location
}
