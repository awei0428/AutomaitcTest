$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$secretPath = Join-Path $projectRoot '.env.local'
function New-RandomBytes([int]$count) {
    $bytes = New-Object byte[] $count
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return $bytes
}
$container = docker ps -a --filter 'name=^/smart-web-test-mysql$' --format '{{.Names}}'
if ($LASTEXITCODE -ne 0) { throw 'Docker 不可用' }
$volume = docker volume ls --filter 'name=^smart-web-test-mysql-data$' --format '{{.Name}}'
if ($LASTEXITCODE -ne 0) { throw 'Docker 存储卷检查失败' }

if (-not (Test-Path -LiteralPath $secretPath) -and
    ($container -eq 'smart-web-test-mysql' -or $volume -eq 'smart-web-test-mysql-data')) {
    throw '数据库容器或存储卷已存在，但 .env.local 丢失；请恢复原凭据文件'
}

if (-not (Test-Path -LiteralPath $secretPath)) {
    $appPassword = [Convert]::ToBase64String((New-RandomBytes 24)).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    $rootPassword = [Convert]::ToBase64String((New-RandomBytes 24)).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    $secretLines = @(
        "MYSQL_ROOT_PASSWORD=$rootPassword"
        'MYSQL_DATABASE=smart_web_test'
        'MYSQL_USER=smart_test'
        "MYSQL_PASSWORD=$appPassword"
        'DB_USERNAME=smart_test'
        "DB_PASSWORD=$appPassword"
    )
    [IO.File]::WriteAllLines($secretPath, $secretLines, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output '已创建本地凭据文件 .env.local（Git 忽略）'
}

$existingLines = [IO.File]::ReadAllLines($secretPath)
$additionalLines = @()
if (-not ($existingLines | Where-Object { $_ -match '^APP_SETTINGS_KEY=' })) {
    $additionalLines += 'APP_SETTINGS_KEY=' + [Convert]::ToBase64String((New-RandomBytes 32))
}
if (-not ($existingLines | Where-Object { $_ -match '^MCP_TOKEN=' })) {
    $additionalLines += 'MCP_TOKEN=' + [Convert]::ToBase64String((New-RandomBytes 32)).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}
if ($additionalLines.Count -gt 0) {
    [IO.File]::WriteAllLines($secretPath, @($existingLines) + $additionalLines, (New-Object System.Text.UTF8Encoding($false)))
    Write-Output '已补齐本地设置加密密钥与 MCP 访问令牌（Git 忽略）'
}

if ($container -eq 'smart-web-test-mysql') {
    docker start smart-web-test-mysql | Out-Null
} else {
    docker run -d --name smart-web-test-mysql --env-file $secretPath -p 127.0.0.1:3307:3306 -v smart-web-test-mysql-data:/var/lib/mysql mysql:8.0 | Out-Null
}
if ($LASTEXITCODE -ne 0) { throw 'MySQL 容器启动失败' }
Write-Output 'MySQL 容器已启动：127.0.0.1:3307'
