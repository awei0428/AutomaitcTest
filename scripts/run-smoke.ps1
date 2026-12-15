<#
  定时冒烟入口：供 Windows 任务计划程序 / CI 调用。
  必需环境变量：
    WEBTEST_USERNAME、WEBTEST_PASSWORD、WEBTEST_PROJECT_ID
  可选：
    WEBTEST_BASE_URL  默认 http://127.0.0.1:9300
  退出码：0 全部通过；1 有失败或执行异常。
#>
$ErrorActionPreference = 'Stop'
$baseUrl = if ($env:WEBTEST_BASE_URL) { $env:WEBTEST_BASE_URL.TrimEnd('/') } else { 'http://127.0.0.1:9300' }
$username = $env:WEBTEST_USERNAME
$password = $env:WEBTEST_PASSWORD
$projectId = $env:WEBTEST_PROJECT_ID
if (-not $username -or -not $password -or -not $projectId) {
    throw '请设置 WEBTEST_USERNAME / WEBTEST_PASSWORD / WEBTEST_PROJECT_ID'
}

$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$login = Invoke-RestMethod -Method Post -Uri "$baseUrl/api/v1/auth/login" -WebSession $session `
    -Headers @{ 'X-Webtest-Request' = '1' } -ContentType 'application/json' `
    -Body (@{ username = $username; password = $password } | ConvertTo-Json)

$batch = Invoke-RestMethod -Method Post -Uri "$baseUrl/api/v1/projects/$projectId/run-batches" `
    -WebSession $session -Headers @{ 'X-Webtest-Request' = '1' } -ContentType 'application/json' `
    -Body (@{ scope = 'SMOKE' } | ConvertTo-Json)
Write-Host "冒烟批次：$($batch.group)，共 $($batch.total) 条"

$deadline = (Get-Date).AddMinutes(15)
do {
    Start-Sleep -Seconds 5
    $current = Invoke-RestMethod -Uri "$baseUrl/api/v1/projects/$projectId/run-batches/$($batch.group)" -WebSession $session
} while ((Get-Date) -lt $deadline -and $current.running -gt 0)

Write-Host "结果：通过 $($current.passed)，失败 $($current.failed)，未完成 $($current.running)"
if ($current.failed -gt 0 -or $current.running -gt 0) { exit 1 }
exit 0
