$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$secretPath = Join-Path $projectRoot '.env.prestashop.local'
$composePath = Join-Path $PSScriptRoot 'prestashop.compose.yml'
$runtimeDir = Join-Path $projectRoot 'data/runtime'
$portFile = Join-Path $runtimeDir 'prestashop.port'

function Test-BindablePort([int]$Port) {
    try {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $Port)
        $listener.Start()
        $listener.Stop()
        return $true
    } catch {
        return $false
    }
}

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

New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null

# Reuse an already-published container port; otherwise pick a Windows-bindable port.
# 8088 is commonly reserved by Hyper-V dynamic port ranges, so 18088 is the preferred fallback.
$previousPreference = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$published = docker port webtest-prestashop-shop-1 80/tcp 2>$null
$portExit = $LASTEXITCODE
$ErrorActionPreference = $previousPreference
$currentPort = 0
if ($portExit -eq 0 -and "$published" -match ':(\d+)$') { $currentPort = [int]$Matches[1] }

$candidates = New-Object System.Collections.Generic.List[int]
if ($env:WEBTEST_SHOP_PORT -match '^\d+$') { $candidates.Add([int]$env:WEBTEST_SHOP_PORT) }
if ($currentPort -gt 0) { $candidates.Add($currentPort) }
if (Test-Path -LiteralPath $portFile) {
    $recorded = 0
    if ([int]::TryParse((Get-Content -LiteralPath $portFile -Raw).Trim(), [ref]$recorded) -and $recorded -ge 1 -and $recorded -le 65535) {
        $candidates.Add($recorded)
    }
}
foreach ($candidate in @(18088, 8088, 18089, 28088, 9088, 8688)) { $candidates.Add($candidate) }

$port = 0
if ($currentPort -gt 0) {
    $port = $currentPort
} else {
    foreach ($candidate in ($candidates | Select-Object -Unique)) {
        if (Test-BindablePort $candidate) { $port = $candidate; break }
    }
}
if ($port -le 0) { throw 'No bindable host port found for PrestaShop (tried WEBTEST_SHOP_PORT, 18088, 8088, 18089, 28088, 9088, 8688).' }

$lines = @(Get-Content -LiteralPath $secretPath | Where-Object { $_ -notmatch '^SHOP_PORT=' })
$lines += "SHOP_PORT=$port"
Set-Content -LiteralPath $secretPath -Value $lines -Encoding ascii
Set-Content -LiteralPath $portFile -Value ([string]$port) -Encoding ascii

$shopUrl = "http://127.0.0.1:$port"
Write-Host "Starting PrestaShop on $shopUrl ..."
docker compose --env-file $secretPath -f $composePath up -d
if ($LASTEXITCODE -ne 0) { throw 'PrestaShop containers could not be started.' }

# Existing installations store the shop domain in the database; keep it aligned with the host port.
$domainSet = $false
for ($i = 0; $i -lt 40; $i++) {
    $out = & docker compose --env-file $secretPath -f $composePath exec -T shop php bin/console prestashop:config set PS_SHOP_DOMAIN --value="127.0.0.1:$port" --env=prod --no-interaction 2>&1
    if ($LASTEXITCODE -eq 0) {
        & docker compose --env-file $secretPath -f $composePath exec -T shop php bin/console prestashop:config set PS_SHOP_DOMAIN_SSL --value="127.0.0.1:$port" --env=prod --no-interaction 2>&1 | Out-Null
        $domainSet = $true
        break
    }
    Start-Sleep -Seconds 3
}
if (-not $domainSet) { throw "PrestaShop domain could not be updated to 127.0.0.1:$port. Check docker logs webtest-prestashop-shop-1." }

# PrestaShop also stores the storefront URLs in ps_shop_url; update it so requests do not redirect to the old port.
$shopUrlSql = "UPDATE ps_shop_url SET domain='127.0.0.1:$port', domain_ssl='127.0.0.1:$port', physical_uri='/' WHERE id_shop=1;"
$shopUrlSql | docker compose --env-file $secretPath -f $composePath exec -T database sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -uprestashop prestashop'
if ($LASTEXITCODE -ne 0) { throw "Could not update PrestaShop shop URL to 127.0.0.1:$port." }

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
    throw "PrestaShop did not show the demo catalog at $shopUrl. Check docker logs webtest-prestashop-shop-1."
}

# The local demo uses disposable addresses and has no mail transport.
docker compose --env-file $secretPath -f $composePath exec -T shop php bin/console prestashop:config set PS_MAIL_METHOD --value=3 --env=prod --no-interaction --quiet
if ($LASTEXITCODE -ne 0) { throw 'Could not disable outgoing email for the local demo shop.' }
Write-Host "PrestaShop storefront is ready at $shopUrl"
