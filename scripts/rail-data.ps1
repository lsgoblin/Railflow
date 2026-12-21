$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$manifest = Get-Content (Join-Path $root 'data/manifest.json') -Raw -Encoding utf8 | ConvertFrom-Json
if (!$Directory) { $Directory = Join-Path $root ".local/data/$($manifest.release)" }
if (!$Jar) { $Jar = Join-Path $root 'src/backend/target/railflow-backend.jar' }

function Test-RailDataFile($Path, $Entry) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { throw "缺少 $Path" }
    if ((Get-Item -LiteralPath $Path).Length -ne $Entry.bytes -or
        (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -ne $Entry.sha256) {
        throw "数据文件大小或 SHA256 不匹配，保留原文件 $Path"
    }
}

function Invoke-RailDataCommand([string]$Profile, [string[]]$Options) {
    if (!$env:DB_URL -or !$env:DB_USERNAME -or !$env:DB_PASSWORD) { throw '请先配置当前进程的数据库环境变量' }
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java' } else { 'java' }
    & $java -Xmx2g -jar $Jar "--spring.profiles.active=$Profile" '--spring.main.web-application-type=none' @Options
    if ($LASTEXITCODE -ne 0) { throw "RailFlow $Profile 执行失败，退出码 $LASTEXITCODE" }
}
