param(
    [ValidateSet('Ensure', 'Repair', 'Diagnose', 'Stop')]
    [string]$Action = 'Ensure',
    [int]$Port = 0,
    [switch]$ResetVolume
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\dev-common.ps1"
. "$PSScriptRoot\mysql-local.ps1"

function New-RandomBytes([int]$Count) {
    $bytes = New-Object byte[] $Count
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return $bytes
}

function New-RandomToken([int]$ByteCount) {
    return [Convert]::ToBase64String((New-RandomBytes $ByteCount)).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

# 首次运行生成随机凭据；已存在时只补齐缺失的设置密钥与 MCP 令牌，绝不覆盖已有密码。
function Initialize-DevSecrets {
    if (-not (Test-Path -LiteralPath $script:SecretPath)) {
        $appPassword = New-RandomToken 24
        $rootPassword = New-RandomToken 24
        $secretLines = @(
            "MYSQL_ROOT_PASSWORD=$rootPassword"
            'MYSQL_DATABASE=smart_web_test'
            'MYSQL_USER=smart_test'
            "MYSQL_PASSWORD=$appPassword"
            'DB_USERNAME=smart_test'
            "DB_PASSWORD=$appPassword"
        )
        [IO.File]::WriteAllLines($script:SecretPath, $secretLines, (New-Object System.Text.UTF8Encoding($false)))
        Write-Output '已创建本地凭据文件 .env.local（Git 忽略）'
    }

    $existingLines = @([IO.File]::ReadAllLines($script:SecretPath))
    $additionalLines = @()
    if (-not ($existingLines | Where-Object { $_ -match '^APP_SETTINGS_KEY=' })) {
        $additionalLines += 'APP_SETTINGS_KEY=' + [Convert]::ToBase64String((New-RandomBytes 32))
    }
    if (-not ($existingLines | Where-Object { $_ -match '^MCP_TOKEN=' })) {
        $additionalLines += 'MCP_TOKEN=' + (New-RandomToken 32)
    }
    if ($additionalLines.Count -gt 0) {
        [IO.File]::WriteAllLines($script:SecretPath, @($existingLines) + $additionalLines, (New-Object System.Text.UTF8Encoding($false)))
        Write-Output '已补齐本地设置加密密钥与 MCP 访问令牌（Git 忽略）'
    }
}

function Confirm-ResetVolume {
    if (-not $ResetVolume) { return }
    Write-Warn '即将删除本地 MySQL 容器与数据卷 smart-web-test-mysql-data，数据库中的全部测试数据会丢失。'
    $answer = Read-Host '  确认请输入 DELETE（其他任意输入取消）'
    if ($answer -ne 'DELETE') {
        throw '已取消重建数据库数据卷。'
    }
}

switch ($Action) {
    'Stop' {
        Stop-MySqlContainer
        return
    }
    'Diagnose' {
        Show-MySqlStatus
        return
    }
    default {
        if ($Action -eq 'Repair') {
            Write-Section '检查本地 MySQL 容器'
            Show-MySqlStatus
            if (-not (Test-DockerReady)) {
                throw 'Docker 引擎未就绪：请先启动 Docker Desktop。'
            }
        }
        Initialize-DevSecrets
        Confirm-ResetVolume
        $result = Ensure-MySqlContainer -Port $Port -ResetVolume:$ResetVolume
        Write-Output "MySQL 容器已就绪：127.0.0.1:$($result.Port)"
    }
}
