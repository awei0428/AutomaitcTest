param(
    [string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
$source = Join-Path $ProjectRoot 'backend/src/main/resources/skills/webtest-test-design'
$zip = Join-Path $ProjectRoot 'backend/src/main/resources/skills/webtest-test-design.zip'

if (-not (Test-Path -LiteralPath $source)) {
    throw "Skill 源目录不存在：$source"
}
if (Test-Path -LiteralPath $zip) {
    Remove-Item -LiteralPath $zip -Force
}
Compress-Archive -Path (Join-Path $source '*') -DestinationPath $zip -CompressionLevel Optimal
$item = Get-Item -LiteralPath $zip
Write-Host "已打包：$($item.FullName)（$([math]::Round($item.Length / 1024, 1)) KB）"
