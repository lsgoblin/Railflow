param([string]$Directory, [string]$SupplementUrl)
. "$PSScriptRoot/rail-data.ps1"
New-Item -ItemType Directory -Force -Path $Directory | Out-Null
foreach ($entry in @($manifest.supplement, $manifest.base)) {
    $path = Join-Path $Directory $entry.file
    if (!(Test-Path -LiteralPath $path)) {
        $local = Join-Path $root ".local/data/$($entry.file)"
        $url = if ($entry -eq $manifest.supplement) { $SupplementUrl } else { $entry.url }
        $temp = "$path.$([guid]::NewGuid()).part"
        try {
            if (Test-Path -LiteralPath $local -PathType Leaf) {
                Copy-Item -LiteralPath $local -Destination $temp
            } elseif ($url -and ([uri]$url).Scheme -eq 'https') {
                Invoke-WebRequest -Uri $url -OutFile $temp
            } else {
                throw "没有已发布的下载地址。请提供 -SupplementUrl 或放置已备份的 $path"
            }
            Test-RailDataFile $temp $entry
            [IO.File]::Move((Resolve-Path -LiteralPath $temp).Path, $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($path))
        } finally {
            if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
        }
    }
    Test-RailDataFile $path $entry
    Write-Output "OK $path"
}
