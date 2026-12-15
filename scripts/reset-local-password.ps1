param(
    [string]$Username = 'Administrator',
    [string]$NewPassword
)

# 本机应急：直接用数据库恢复某个账号的登录密码。
# 适用于邮箱未绑定、SMTP 不可用或忘记邮箱的情况；密码哈希算法与后端完全一致。
# 用法：powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\reset-local-password.ps1
#       可附加 -Username Administrator（默认）或 -NewPassword（不推荐，会出现在命令行历史）。

$ErrorActionPreference = 'Stop'
$container = 'smart-web-test-mysql'

function Invoke-Docker([string[]]$Arguments) {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & docker @Arguments 2>$null
        return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = @($output) }
    } finally {
        $ErrorActionPreference = $previous
    }
}

function Invoke-MySql([string]$Sql) {
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $arguments = @('exec', '-i', $container, 'sh', '-c',
            'exec mysql --protocol=TCP -h127.0.0.1 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" -N smart_web_test')
        $output = $Sql | & docker @arguments 2>$null
        return [pscustomobject]@{ ExitCode = $LASTEXITCODE; Output = @($output) }
    } finally {
        $ErrorActionPreference = $previous
    }
}

if (-not $Username -or $Username -notmatch '^[A-Za-z0-9._-]{3,80}$') {
    throw '用户名只能包含字母、数字、点、下划线或短横线，长度为 3–80。'
}

if (-not $NewPassword) {
    $secure = Read-Host "请输入 $Username 的新密码（至少 10 位）" -AsSecureString
    $confirmation = Read-Host '请再次输入新密码' -AsSecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
    $bstr2 = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($confirmation)
    try {
        $NewPassword = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
        $confirmationText = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr2)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr2)
    }
    if ($NewPassword -ne $confirmationText) { throw '两次输入的密码不一致。' }
}

if ($NewPassword.Length -lt 10 -or $NewPassword.Length -gt 128) {
    throw '新密码需为 10–128 位。'
}

$state = Invoke-Docker @('inspect', '--format', '{{.State.Status}}', $container)
if ($state.ExitCode -ne 0) {
    throw "找不到 MySQL 容器 $container。请先运行 start.cmd 启动本地环境。"
}
$containerState = ($state.Output | Select-Object -First 1).Trim()
if ($containerState -ne 'running') {
    throw "MySQL 容器未运行（状态：$containerState）。请先运行 start.cmd 启动本地环境。"
}

$salt = New-Object byte[] 16
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($salt) } finally { $rng.Dispose() }
$kdf = New-Object System.Security.Cryptography.Rfc2898DeriveBytes(
    $NewPassword, $salt, 210000, [System.Security.Cryptography.HashAlgorithmName]::SHA256)
try { $hash = $kdf.GetBytes(32) } finally { $kdf.Dispose() }
$encoded = 'pbkdf2$210000$' + [Convert]::ToBase64String($salt) + '$' + [Convert]::ToBase64String($hash)

$lookup = Invoke-MySql "SELECT id FROM app_user WHERE username='$Username';"
if ($lookup.ExitCode -ne 0) { throw '读取账号失败，请检查 MySQL 容器状态。' }
$userId = ($lookup.Output -join '').Trim()
if (-not $userId -or $userId -notmatch '^\d+$') {
    $names = Invoke-MySql 'SELECT username FROM app_user ORDER BY id;'
    throw "账号 $Username 不存在。当前账号：$((@($names.Output) | ForEach-Object { "$_".Trim() }) -join '、')"
}

$sql = @"
UPDATE app_user SET password_hash='$encoded' WHERE id=$userId;
DELETE FROM auth_session WHERE user_id=$userId;
DELETE FROM mcp_access_token WHERE user_id=$userId;
SELECT ROW_COUNT();
"@
$update = Invoke-MySql $sql
if ($update.ExitCode -ne 0) { throw '更新密码失败，请查看 MySQL 容器日志。' }

Write-Host ''
Write-Host "已重置账号 $Username 的密码。" -ForegroundColor Green
Write-Host '该账号原有的登录会话和 MCP 访问令牌已全部撤销，请用新密码重新登录。' -ForegroundColor Yellow
Write-Host '提示：登录后可在“成员管理”中为账号绑定找回邮箱，之后即可使用登录页的“忘记密码”。'
