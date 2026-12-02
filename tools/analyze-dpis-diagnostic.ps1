param(
    [Parameter(Mandatory = $true)]
    [string]$ArchivePath,
    [string]$OutputPath,
    [switch]$Json
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Get-FieldValue([string]$Message, [string]$Key) {
    $marker = "$Key="
    $start = $Message.IndexOf($marker, [StringComparison]::Ordinal)
    if ($start -lt 0) { return $null }
    $start += $marker.Length
    $end = $Message.Length
    foreach ($delimiter in @(',', ';', ' ')) {
        $candidate = $Message.IndexOf($delimiter, $start)
        if ($candidate -ge 0 -and $candidate -lt $end) { $end = $candidate }
    }
    return $Message.Substring($start, $end - $start).Trim()
}

function Add-Count([hashtable]$Map, [string]$Key, [long]$Value = 1) {
    if ([string]::IsNullOrWhiteSpace($Key)) { $Key = 'unknown' }
    if (-not $Map.ContainsKey($Key)) { $Map[$Key] = 0L }
    $Map[$Key] += $Value
}

function Get-Percentile([long[]]$Values, [double]$Percentile) {
    if ($null -eq $Values -or $Values.Count -eq 0) { return 0L }
    $sorted = @($Values | Sort-Object)
    $index = [int][Math]::Floor(($sorted.Count - 1) * $Percentile)
    return [long]$sorted[$index]
}

$resolvedArchive = (Resolve-Path -LiteralPath $ArchivePath).Path
$tempRoot = Join-Path ([IO.Path]::GetTempPath()) ('dpis-diagnostic-analysis-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $tempRoot | Out-Null
try {
    [IO.Compression.ZipFile]::ExtractToDirectory($resolvedArchive, $tempRoot)
    $timelinePath = Join-Path $tempRoot 'timeline.tsv'
    if (-not (Test-Path -LiteralPath $timelinePath)) { throw 'timeline.tsv is missing from the archive' }

    $lines = @(Get-Content -LiteralPath $timelinePath)
    $expectedColumns = 9
    $malformedRows = 0
    $rows = [Collections.Generic.List[object]]::new()
    for ($i = 1; $i -lt $lines.Count; $i++) {
        if ([string]::IsNullOrWhiteSpace($lines[$i])) { continue }
        $columns = $lines[$i].Split([char]9)
        if ($columns.Count -ne $expectedColumns) { $malformedRows++; continue }
        $rows.Add([pscustomobject]@{
            Time = $columns[0]; Source = $columns[1]; Category = $columns[2]
            Module = $columns[3]; Route = $columns[4]; Stage = $columns[5]
            Process = $columns[6]; Package = $columns[7]; Message = $columns[8]
        })
    }

    $effects = @($rows | Where-Object { $_.Route -eq 'viewport_effect' -and $_.Stage -eq 'effect_applied' })
    $effectKinds = @{}; $effectScopes = @{}; $effectOwners = @{}; $durations = [Collections.Generic.List[long]]::new()
    foreach ($row in $effects) {
        $kind = Get-FieldValue $row.Message 'kind'; Add-Count $effectKinds $kind
        $scope = Get-FieldValue $row.Message 'scope'; Add-Count $effectScopes $scope
        $owner = Get-FieldValue $row.Message 'owner'; $actor = Get-FieldValue $row.Message 'actor'; Add-Count $effectOwners ("$owner/$actor")
        $durationText = Get-FieldValue $row.Message 'durationUs'; $duration = 0L
        if ([long]::TryParse($durationText, [ref]$duration)) { $durations.Add($duration) }
    }

    $snapshots = @{}
    $routeSnapshots = @{}
    foreach ($row in ($rows | Where-Object { $_.Category -eq 'performance' -and $_.Stage -eq 'aggregate' })) {
        $process = Get-FieldValue $row.Message 'process'; $processId = Get-FieldValue $row.Message 'pid'
        $key = "$process|pid=$processId"
        if (-not $snapshots.ContainsKey($key)) { $snapshots[$key] = [Collections.Generic.List[object]]::new() }
        $counterText = Get-FieldValue $row.Message 'counters'
        $counters = @{}
        foreach ($entry in ($counterText -split '\|')) {
            $separator = $entry.LastIndexOf(':')
            if ($separator -gt 0 -and $entry.Substring(0, $separator).StartsWith('viewport_audit/')) {
                $name = $entry.Substring(0, $separator).Substring('viewport_audit/'.Length)
                $value = 0L
                if ([long]::TryParse($entry.Substring($separator + 1), [ref]$value)) { $counters[$name] = $value }
            }
        }
        $snapshots[$key].Add([pscustomobject]@{ Time = $row.Time; Counters = $counters })
        foreach ($routePart in ($row.Message -split ';route=')) {
            if ($routePart.StartsWith('process=') -or [string]::IsNullOrWhiteSpace($routePart)) { continue }
            $route = Get-FieldValue ("route=" + $routePart) 'route'
            if ([string]::IsNullOrWhiteSpace($route)) { continue }
            $routeKey = "$key|route=$route"
            if (-not $routeSnapshots.ContainsKey($routeKey)) { $routeSnapshots[$routeKey] = [Collections.Generic.List[object]]::new() }
            $calls = 0L
            [long]::TryParse((Get-FieldValue $routePart 'calls'), [ref]$calls) | Out-Null
            $paths = @{}
            $pathText = Get-FieldValue $routePart 'pathCounts'
            foreach ($pathEntry in ($pathText -split '\|')) {
                $pathSeparator = $pathEntry.LastIndexOf(':')
                if ($pathSeparator -gt 0) {
                    $pathName = $pathEntry.Substring(0, $pathSeparator)
                    $pathValue = 0L
                    if ([long]::TryParse($pathEntry.Substring($pathSeparator + 1), [ref]$pathValue)) {
                        $paths[$pathName] = $pathValue
                    }
                }
            }
            $routeSnapshots[$routeKey].Add(
                [pscustomobject]@{ Time = $row.Time; Calls = $calls; Paths = $paths }
            )
        }
    }

    $counterSummary = @{}
    foreach ($key in $snapshots.Keys) {
        $ordered = @($snapshots[$key] | Sort-Object Time)
        $names = @($ordered | ForEach-Object { $_.Counters.Keys } | Sort-Object -Unique)
        $counterSummary[$key] = @{}
        foreach ($name in $names) {
            $first = $null; $last = $null
            foreach ($snapshot in $ordered) {
                if ($snapshot.Counters.ContainsKey($name)) {
                    if ($null -eq $first) { $first = [long]$snapshot.Counters[$name] }
                    $last = [long]$snapshot.Counters[$name]
                }
            }
            if ($null -ne $last) { $counterSummary[$key][$name] = [pscustomobject]@{ First = $first; Last = $last; Delta = $last - $first; Snapshots = $ordered.Count } }
        }
    }

    $routePathSummary = @{}
    foreach ($routeKey in $routeSnapshots.Keys) {
        $orderedRoutes = @($routeSnapshots[$routeKey] | Sort-Object Time)
        $pathNames = @($orderedRoutes | ForEach-Object { $_.Paths.Keys } | Sort-Object -Unique)
        $routePathSummary[$routeKey] = @{}
        foreach ($pathName in $pathNames) {
            $first = $null; $last = $null
            foreach ($snapshot in $orderedRoutes) {
                if ($snapshot.Paths.ContainsKey($pathName)) {
                    if ($null -eq $first) { $first = [long]$snapshot.Paths[$pathName] }
                    $last = [long]$snapshot.Paths[$pathName]
                }
            }
            if ($null -ne $last) {
                $routePathSummary[$routeKey][$pathName] = [pscustomobject]@{
                    First = $first; Last = $last; Delta = $last - $first; Snapshots = $orderedRoutes.Count
                }
            }
        }
    }

    $sortedDurations = @($durations | Sort-Object)
    $result = [ordered]@{
        archive = $resolvedArchive
        timelineRows = $rows.Count
        malformedRows = $malformedRows
        effectEvents = $effects.Count
        effectKinds = $effectKinds
        effectScopes = $effectScopes
        effectOwners = $effectOwners
        durationUs = [ordered]@{ min = if ($sortedDurations.Count) { $sortedDurations[0] } else { 0 }; p50 = Get-Percentile $durations.ToArray() .50; p95 = Get-Percentile $durations.ToArray() .95; p99 = Get-Percentile $durations.ToArray() .99; max = if ($sortedDurations.Count) { $sortedDurations[-1] } else { 0 } }
        auditCountersByProcess = $counterSummary
        routePathCountsByProcess = $routePathSummary
    }
    $text = $result | ConvertTo-Json -Depth 8
    if ($OutputPath) { $text | Set-Content -LiteralPath $OutputPath -Encoding UTF8 }
    if ($Json) { $text } else {
        'timelineRows=' + $result.timelineRows
        'malformedRows=' + $result.malformedRows
        'effectEvents=' + $result.effectEvents
        'effectKinds=' + (($effectKinds.GetEnumerator() | Sort-Object Name | ForEach-Object { $_.Name + ':' + $_.Value }) -join '|')
        'effectScopes=' + (($effectScopes.GetEnumerator() | Sort-Object Name | ForEach-Object { $_.Name + ':' + $_.Value }) -join '|')
        'effectOwners=' + (($effectOwners.GetEnumerator() | Sort-Object Name | ForEach-Object { $_.Name + ':' + $_.Value }) -join '|')
        'durationUs=' + ($result.durationUs | ConvertTo-Json -Compress)
        'auditCountersByProcess=' + ($counterSummary | ConvertTo-Json -Compress -Depth 8)
        'routePathCountsByProcess=' + ($routePathSummary | ConvertTo-Json -Compress -Depth 8)
    }
} finally {
    if (Test-Path -LiteralPath $tempRoot) { Remove-Item -LiteralPath $tempRoot -Recurse -Force }
}
