$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$secretPath = Join-Path $projectRoot '.env.local'
if (-not (Test-Path -LiteralPath $secretPath)) {
    throw '缺少 .env.local；请先运行 scripts/setup-dev-mysql.ps1'
}

foreach ($line in Get-Content -LiteralPath $secretPath) {
    if ($line -match '^(DB_USERNAME|DB_PASSWORD|AI_BASE_URL|AI_MODEL|AI_API_KEY|AI_ALLOWED_HOSTS|APP_SETTINGS_KEY|MCP_TOKEN|REPORT_PDF_FONT|TEST_SECRET_[A-Z0-9_]{1,48})=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'

Push-Location (Join-Path $projectRoot 'backend')
try {
    mvn spring-boot:run
} finally {
    Pop-Location
}
