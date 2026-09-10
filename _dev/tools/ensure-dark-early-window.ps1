param(
    [Parameter(Mandatory = $true)]
    [string]$InstancePath
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Forces Forge's early loading window into its built-in dark scheme.
# The early window (DisplayWindow) renders before mod coremods are loaded, so
# no coremod can retexture it; the only supported switch is the vanilla
# options.txt flag darkMojangStudiosBackground, which DisplayWindow reads on
# every launch. This script is idempotent: it replaces the flag line when
# present and appends it otherwise. A missing options.txt (fresh instance) is
# created with just this flag; the game fills in the rest on first launch
# (the dark scheme then applies from the second launch on).

$optionsPath = Join-Path $InstancePath 'minecraft\options.txt'
$flagKey = 'darkMojangStudiosBackground:'
$flagLine = 'darkMojangStudiosBackground:true'

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
if (-not (Test-Path -LiteralPath $optionsPath -PathType Leaf)) {
    $minecraftDir = Split-Path -Parent $optionsPath
    if (-not (Test-Path -LiteralPath $minecraftDir -PathType Container)) {
        New-Item -ItemType Directory -Path $minecraftDir | Out-Null
    }
    [System.IO.File]::WriteAllLines($optionsPath, @($flagLine), $utf8NoBom)
    Write-Output "Created $optionsPath with $flagLine"
    exit 0
}

$lines = [System.IO.File]::ReadAllLines($optionsPath, [System.Text.Encoding]::UTF8)
$found = $false
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].StartsWith($flagKey)) {
        $lines[$i] = $flagLine
        $found = $true
    }
}
if (-not $found) {
    $lines += $flagLine
}
[System.IO.File]::WriteAllLines($optionsPath, $lines, $utf8NoBom)
Write-Output "Early Forge window forced to dark scheme in $optionsPath"
