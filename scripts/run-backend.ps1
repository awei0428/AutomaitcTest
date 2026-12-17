$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$secretPath = Join-Path $projectRoot '.env.local'
if (-not (Test-Path -LiteralPath $secretPath)) {
    throw '缺少 .env.local；请先运行 scripts/setup-dev-mysql.ps1'
}

foreach ($line in Get-Content -LiteralPath $secretPath) {
    if ($line -match '^(DB_URL|DB_USERNAME|DB_PASSWORD|AI_BASE_URL|AI_MODEL|AI_API_KEY|AI_ALLOWED_HOSTS|APP_SETTINGS_KEY|MCP_TOKEN|REPORT_PDF_FONT|TEST_SECRET_[A-Z0-9_]{1,48})=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}

# MySQL 主机端口由 setup-dev-mysql.ps1 写入 data/runtime/mysql.port；
# 独立运行本脚本时也按该文件连接，避免固定 3307 与 Windows 保留端口冲突。
if (-not $env:DB_URL) {
    $mysqlPort = 3307
    $portPath = Join-Path $projectRoot 'data/runtime/mysql.port'
    if (Test-Path -LiteralPath $portPath) {
        $parsed = 0
        if ([int]::TryParse((Get-Content -LiteralPath $portPath -Raw).Trim(), [ref]$parsed) -and $parsed -ge 1 -and $parsed -le 65535) {
            $mysqlPort = $parsed
        }
    }
    $env:DB_URL = "jdbc:mysql://127.0.0.1:$mysqlPort/smart_web_test?connectionTimeZone=UTC"
}

# 被测站端口由 start-prestashop.ps1 写入 data/runtime/prestashop.port；
# 后端允许的目标源跟随该端口，避免 Windows 保留端口导致 PrestaShop 换端口后无法执行。
if (-not $env:TARGET_ALLOWED_ORIGINS) {
    $shopPort = 18088
    $shopPortPath = Join-Path $projectRoot 'data/runtime/prestashop.port'
    if (Test-Path -LiteralPath $shopPortPath) {
        $parsedShopPort = 0
        if ([int]::TryParse((Get-Content -LiteralPath $shopPortPath -Raw).Trim(), [ref]$parsedShopPort) -and $parsedShopPort -ge 1 -and $parsedShopPort -le 65535) {
            $shopPort = $parsedShopPort
        }
    }
    $env:TARGET_ALLOWED_ORIGINS = "http://127.0.0.1:$shopPort"
}

$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'

Push-Location (Join-Path $projectRoot 'backend')
try {
    mvn spring-boot:run
} finally {
    Pop-Location
}
