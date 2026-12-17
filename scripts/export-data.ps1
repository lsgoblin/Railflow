param([string]$Directory, [string]$Jar)
. "$PSScriptRoot/rail-data.ps1"
New-Item -ItemType Directory -Force -Path $Directory | Out-Null
$file = Join-Path $Directory $manifest.supplement.file
if (Test-Path -LiteralPath $file) { throw "拒绝覆盖 $file" }
Invoke-RailDataCommand supplement @('--railflow.data.action=export', "--railflow.data.file=$file")
Get-FileHash -LiteralPath $file -Algorithm SHA256
