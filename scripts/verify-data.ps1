param([string]$Directory, [string]$Jar)
. "$PSScriptRoot/rail-data.ps1"
foreach ($entry in @($manifest.base, $manifest.supplement)) {
    Test-RailDataFile (Join-Path $Directory $entry.file) $entry
}
Invoke-RailDataCommand supplement @('--railflow.data.action=verify',
    "--railflow.data.file=$(Join-Path $Directory $manifest.supplement.file)",
    "--railflow.data.digest=$($manifest.supplement.contentSha256)")
