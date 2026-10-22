$ErrorActionPreference = 'Stop'
$srsRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$srsInput = Join-Path $srsRoot 'submission\srs\rail-ticket-srs-en.docx'
$srsQa = Join-Path $srsRoot 'archive\qa\srs'
[void](New-Item -ItemType Directory -Path $srsQa -Force)
$srsPdf = Join-Path $srsQa 'rail-ticket-srs-en.pdf'
$srsApp = $null
$srsDoc = $null
$srsOwnApp = $false
try {
    $srsApp = New-Object -ComObject Word.Application
    if ($srsApp.Documents.Count -ne 0) {
        throw 'Preview stopped because the automation instance has existing documents.'
    }
    $srsOwnApp = $true
    $srsApp.Visible = $false
    $srsApp.DisplayAlerts = 0
    $srsDoc = $srsApp.Documents.Open($srsInput, $false, $false, $false)
    [void]$srsDoc.Fields.Update()
    foreach ($srsToc in $srsDoc.TablesOfContents) { $srsToc.Update() }
    $srsDoc.Repaginate()
    foreach ($srsToc in $srsDoc.TablesOfContents) { $srsToc.UpdatePageNumbers() }
    $srsDoc.Save()
    $srsPages = $srsDoc.ComputeStatistics(2)
    $srsDoc.ExportAsFixedFormat($srsPdf, 17)
    Write-Output "Word preview exported with $srsPages pages"
} finally {
    if ($null -ne $srsDoc) {
        $srsDoc.Close(0)
        [void][System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($srsDoc)
    }
    if ($null -ne $srsApp -and $srsOwnApp) {
        $srsApp.Quit(0)
        [void][System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($srsApp)
    }
}
