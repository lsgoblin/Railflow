# Run from the repository root with PowerShell 7 and curl.
$ErrorActionPreference = 'Stop'
$dir = '.local/cache/national'
New-Item -ItemType Directory -Force $dir | Out-Null
function Get-IndexFile($url, $file) {
    if (!(Test-Path $file)) {
        curl.exe --fail --silent --show-error --retry 3 --max-time 60 -o "$file.part" $url
        if ($LASTEXITCODE) { throw "Cannot read $url" }
        Move-Item -LiteralPath "$file.part" -Destination $file
    }
}
$dem = 'https://copernicus-dem-30m.s3.amazonaws.com'
$cover = 'https://esa-worldcover.s3.eu-central-1.amazonaws.com'
Get-IndexFile "$dem/tileList.txt" "$dir/dem.txt"
$items = foreach ($key in Get-Content "$dir/dem.txt") {
    if ($key -match 'N(\d+)_00_E(\d+)' -and [int]$Matches[1] -in 3..53 -and [int]$Matches[2] -in 72..137) {
        "d$($Matches[1])_$($Matches[2]) 700000 $dem/$key/$key.tif"
    }
}
$items | Set-Content "$dir/dem.list"
$prefix = "$cover/?list-type=2&prefix=v200/2021/map/ESA_WorldCover_10m_2021_v200_N"
$next = $prefix
$page = 0
$land = do {
    $page++
    Get-IndexFile $next "$dir/cover$page.xml"
    $index = ([xml](Get-Content "$dir/cover$page.xml" -Raw)).ListBucketResult
    foreach ($key in $index.Contents.Key) {
        if ($key -match 'N(\d+)E(\d+)' -and [int]$Matches[1] -in 3..53 -and [int]$Matches[2] -in 72..137) {
            "w$($Matches[1])_$($Matches[2]) 110000 $cover/$key"
        }
    }
    $next = "$prefix&continuation-token=" + [uri]::EscapeDataString([string]$index.NextContinuationToken)
} while ($index.IsTruncated -eq 'true')
$land | Set-Content "$dir/cover.list"
Get-IndexFile "https://copernicus-dem-90m.s3.amazonaws.com/tileList.txt" "$dir/90.txt"
$full = (Get-Content "$dir/90.txt" | Where-Object { $_ -match 'N(\d+)_00_E(\d+)' -and [int]$Matches[1] -in 3..53 -and [int]$Matches[2] -in 72..137 }) -replace 'COG_30','COG_10'
$public = $items | ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_.Split(' ')[2]) }
if (Compare-Object $full $public) { throw "Check for missing GLO-30 public tiles" }

function Get-Overviews($list) {
    $bytes = [int]$list[0].Split(' ')[1]
    $jobs = foreach ($item in $list) {
        $file, $length, $url = $item.Split(' ')
        if ([int]$length -ne $bytes) { throw "Mixed ranges in one batch" }
        if ((Test-Path "$dir/$file") -and (Get-Item "$dir/$file").Length -ge $bytes) { continue }
        "url = $url"
        "output = $dir/$file"
    }
    if ($jobs) {
        $jobs | Set-Content "$dir/batch.txt"
        curl.exe --parallel --parallel-max 12 --fail --silent --show-error --retry 3 --max-time 90 --range "0-$($bytes - 1)" --config "$dir/batch.txt"
        if ($LASTEXITCODE) { throw 'Incomplete download. Run again to resume.' }
    }
}
Get-Overviews $land
Get-Overviews $items
