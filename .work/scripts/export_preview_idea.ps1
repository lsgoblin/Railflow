$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$proposalInput = Join-Path $projectRoot 'submission\rail-ticket-idea-en.docx'
$qaDirectory = Join-Path $projectRoot 'archive\qa\current'
[void](New-Item -ItemType Directory -Path $qaDirectory -Force)
$proposalPdf = Join-Path $qaDirectory 'rail-ticket-idea-en.pdf'
$proposalApp = $null
$proposalDocument = $null
$proposalOwnApp = $false
try {
    $proposalApp = New-Object -ComObject Word.Application
    if ($proposalApp.Documents.Count -ne 0) {
        throw 'The automation application has existing documents; preview export was stopped.'
    }
    $proposalOwnApp = $true
    $proposalApp.Visible = $false
    $proposalApp.DisplayAlerts = 0
    $proposalDocument = $proposalApp.Documents.Open($proposalInput, $false, $true, $false)
    $proposalDocument.Repaginate()
    $proposalPages = $proposalDocument.ComputeStatistics(2)
    $proposalDocument.ExportAsFixedFormat($proposalPdf, 17)
    Write-Output "Word preview exported with $proposalPages pages"
} finally {
    if ($null -ne $proposalDocument) {
        $proposalDocument.Close(0)
        [void][System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($proposalDocument)
    }
    if ($null -ne $proposalApp -and $proposalOwnApp) {
        $proposalApp.Quit(0)
        [void][System.Runtime.InteropServices.Marshal]::FinalReleaseComObject($proposalApp)
    }
}
