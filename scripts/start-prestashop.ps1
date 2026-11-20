$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$secretPath = Join-Path $projectRoot '.env.prestashop.local'
$composePath = Join-Path $PSScriptRoot 'prestashop.compose.yml'
$shopUrl = 'http://127.0.0.1:8088'

docker info --format '{{.ServerVersion}}' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop before running this script.' }

if (-not (Test-Path -LiteralPath $secretPath)) {
    $existingVolume = docker volume ls --filter 'name=^webtest-prestashop_database$' --format '{{.Name}}'
    if ($LASTEXITCODE -ne 0) { throw 'Could not check the existing PrestaShop database volume.' }
    if ($existingVolume) { throw 'The PrestaShop database already exists. Restore its local credentials file before starting.' }

    @(
        "SHOP_DB_PASSWORD=$([guid]::NewGuid().ToString('N'))"
        "SHOP_DB_ROOT_PASSWORD=$([guid]::NewGuid().ToString('N'))"
        "SHOP_ADMIN_PASSWORD=Aa1$([guid]::NewGuid().ToString('N'))"
    ) | Set-Content -LiteralPath $secretPath -Encoding ascii
}

docker compose --env-file $secretPath -f $composePath up -d
if ($LASTEXITCODE -ne 0) { throw 'PrestaShop containers could not be started.' }

$deadline = (Get-Date).AddMinutes(5)
$ready = $false
while ((Get-Date) -lt $deadline) {
    try {
        $page = Invoke-WebRequest -UseBasicParsing -Uri $shopUrl -TimeoutSec 5
        if ($page.StatusCode -eq 200 -and $page.Content.Contains('product-miniature')) {
            $ready = $true
            break
        }
    } catch {
        # The first installation runs before the storefront answers.
    }
    Start-Sleep -Seconds 3
}
if (-not $ready) {
    throw 'PrestaShop did not show the demo catalog. Check docker logs webtest-prestashop-shop-1.'
}

# The local demo uses disposable addresses and has no mail transport.
docker compose --env-file $secretPath -f $composePath exec -T shop php bin/console prestashop:config set PS_MAIL_METHOD --value=3 --env=prod --no-interaction --quiet
if ($LASTEXITCODE -ne 0) { throw 'Could not disable outgoing email for the local demo shop.' }
Write-Host "PrestaShop storefront is ready at $shopUrl"
