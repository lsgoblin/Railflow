param([string]$Directory, [string]$Jar)
. "$PSScriptRoot/rail-data.ps1"
$base = Join-Path $Directory $manifest.base.file
$file = Join-Path $Directory $manifest.supplement.file
Test-RailDataFile $base $manifest.base
Test-RailDataFile $file $manifest.supplement
Invoke-RailDataCommand schema
Invoke-RailDataCommand import @("--railflow.import.file=$base", "--railflow.import.version=$($manifest.base.version)",
    "--railflow.import.expected-sha256=$($manifest.base.sha256)")
Invoke-RailDataCommand supplement @('--railflow.data.action=import', "--railflow.data.file=$file",
    "--railflow.data.digest=$($manifest.supplement.contentSha256)")
