$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Push-Location (Join-Path $projectRoot 'frontend')
try {
    npm run dev -- --strictPort
    if ($LASTEXITCODE -ne 0) { throw '前端服务启动失败' }
} finally {
    Pop-Location
}
