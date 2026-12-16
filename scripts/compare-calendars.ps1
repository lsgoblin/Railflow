# Compare two calendar CLI exports. Never imports geometry or writes to a database.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string] $Previous,
    [Parameter(Mandatory)][string] $Current
)
$ErrorActionPreference = 'Stop'

function Read-CalendarSnapshot([string]$File) {
    $doc = Get-Content -LiteralPath $File -Encoding UTF8 -Raw | ConvertFrom-Json
    if (!$doc.version -or !$doc.calendar.reliableEnd -or !$doc.trips -or !$doc.daily) {
        throw 'Invalid calendar snapshot'
    }
    return $doc
}

function Get-CalendarIdentity($Trip) {
    # Same direction, ordered stops and cumulative times. Do not inherit geometry on a number match.
    return "$($Trip.name)|$($Trip.calls)"
}

function Test-SameCalendarRule($Left, $Right) {
    if ($Left.grade -cne $Right.grade -or $Left.pattern.Length -ne $Right.pattern.Length) { return $false }
    $length = $Left.pattern.Length
    if (!$length) { return $true }
    # Express both shortest repeating cycles at the new anchor, including earlier releases.
    $days = ([datetime]$Right.anchor - [datetime]$Left.anchor).Days
    $offset = (($days % $length) + $length) % $length
    return ($Left.pattern + $Left.pattern).Substring($offset, $length) -ceq $Right.pattern
}

$old = Read-CalendarSnapshot $Previous
$new = Read-CalendarSnapshot $Current
$lookup = @{}
$oldCounts = @{}
foreach ($entry in $old.trips.PSObject.Properties) {
    $key = Get-CalendarIdentity $entry.Value
    $oldCounts[$key]++
}
foreach ($entry in $new.trips.PSObject.Properties) {
    $key = Get-CalendarIdentity $entry.Value
    if ($lookup.ContainsKey($key)) { $lookup[$key] = $null } else { $lookup[$key] = $entry }
}
$matched = @{}
$currentStart = ($new.daily.PSObject.Properties.Name | Sort-Object | Select-Object -First 1)
$from = ([datetime]$old.calendar.reliableEnd).AddDays(1)
$until = [datetime]$old.calendar.planningEnd
$dates = @(for ($day=$from; $day -le $until; $day=$day.AddDays(1)) {
    $iso = $day.ToString('yyyy-MM-dd')
    if ($iso -ge $currentStart -and $iso -le $new.calendar.reliableEnd) { $iso }
})
foreach ($entry in $old.trips.PSObject.Properties) {
    $before = $entry.Value
    $key = Get-CalendarIdentity $before
    $next = $lookup[$key]
    if (!$next -or $oldCounts[$key] -ne 1) {
        [pscustomobject]@{ Previous=$entry.Name; Current=''; Train=$before.name; Status='UNMATCHED'; Geometry='RECHECK'; Days=0; Extra=0; Missed=0 }
        continue
    }
    $matched[$next.Name] = $true
    $after = $next.Value
    $left = $old.rules.($before.service)
    $right = $new.rules.($after.service)
    $state = if (Test-SameCalendarRule $left $right) {
        'SAME_RULE'
    } else { 'CHANGED_RULE' }
    $extra = $missed = $checked = 0
    if ($old.calendar.simulationEnabled -and $left.eligible) {
        foreach ($date in $dates) {
            if ($date -in $old.originals.($before.service)) { continue }
            $checked++
            $predicted = $date -in $old.projections.($before.service)
            $actual = $date -in $new.originals.($after.service)
            if ($predicted -and !$actual) { $extra++ }
            if (!$predicted -and $actual) { $missed++ }
        }
    }
    $geometry = if ($old.sha256 -eq $new.sha256 -and $entry.Name -eq $next.Name) {'SAME_DATASET'}
        elseif ($after.shape) {'NEW_ORIGINAL'} else {'RECHECK'}
    [pscustomobject]@{ Previous=$entry.Name; Current=$next.Name; Train=$before.name; Status=$state; Geometry=$geometry; Days=$checked; Extra=$extra; Missed=$missed }
}
foreach ($entry in $new.trips.PSObject.Properties) {
    if (!$matched.ContainsKey($entry.Name)) {
        [pscustomobject]@{ Previous=''; Current=$entry.Name; Train=$entry.Value.name; Status='NEW_OR_UNMATCHED'; Geometry='RECHECK'; Days=0; Extra=0; Missed=0 }
    }
}
