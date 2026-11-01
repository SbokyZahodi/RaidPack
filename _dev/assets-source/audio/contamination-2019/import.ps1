param([Parameter(Mandatory = $true)][string]$Source)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../../../..')).Path
$dest = Join-Path $repo 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/contamination'
$pairs = @()
foreach ($index in 1..8) { $pairs += @{source="geiger_${index}_.ogg"; target="geiger_${index}.ogg"} }
foreach ($name in @('biological.ogg', 'psy_voices_1.ogg', 'psy_voices_2.ogg')) {
    $pairs += @{source=$name; target=$name}
}
foreach ($pair in $pairs) {
    if (-not (Test-Path -LiteralPath (Join-Path $Source $pair.source) -PathType Leaf)) {
        throw "Missing source: $($pair.source)"
    }
}
New-Item -ItemType Directory -Path $dest -Force | Out-Null
foreach ($pair in $pairs) {
    Copy-Item -LiteralPath (Join-Path $Source $pair.source) -Destination (Join-Path $dest $pair.target) -Force
}
Write-Output "Imported $($pairs.Count) source OGG files."
