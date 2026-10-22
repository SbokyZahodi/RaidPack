param(
    [Parameter(Mandatory = $true)]
    [string]$InstancePath
)

$ErrorActionPreference = 'Stop'
$presetPath = Join-Path $PSScriptRoot '..\modpack\overrides\journeymap\field-hud.json'
$configDirectory = Join-Path $InstancePath 'minecraft\journeymap\config\6.0'
$preset = Get-Content -LiteralPath $presetPath -Raw -Encoding UTF8 | ConvertFrom-Json
$utf8 = New-Object System.Text.UTF8Encoding($false)

foreach ($filePatch in $preset.PSObject.Properties) {
    $configPath = Join-Path $configDirectory $filePatch.Name
    if (-not (Test-Path -LiteralPath $configPath -PathType Leaf)) {
        Write-Output "JourneyMap HUD preset deferred (config does not exist): $($filePatch.Name)"
        continue
    }
    # JourneyMap writes JSON with a // comment header. Merge only presentation keys;
    # retain the active profile, map zoom, mapping/radar permissions and every other setting.
    # The minimap itself is disabled: the field HUD keeps only status effects top-right.
    $original = Get-Content -LiteralPath $configPath -Raw -Encoding UTF8
    $config = ($original -replace '(?m)^\s*//[^\r\n]*', '') | ConvertFrom-Json
    if ($config.configVersion -ne '6.0.4') {
        throw "Unsupported JourneyMap config version in $configPath; expected 6.0.4."
    }
    $changed = $false
    foreach ($entry in $filePatch.Value.PSObject.Properties) {
        $property = $config.PSObject.Properties[$entry.Name]
        if ($null -eq $property) {
            throw "JourneyMap presentation property '$($entry.Name)' is missing in $configPath."
        }
        if ($property.Value -cne $entry.Value) {
            $property.Value = $entry.Value
            $changed = $true
        }
    }
    if ($changed) {
        $json = $config | ConvertTo-Json -Depth 20
        [System.IO.File]::WriteAllText($configPath, $json + [Environment]::NewLine, $utf8)
    }
    Write-Output "JourneyMap field HUD configured: $($filePatch.Name)"
}
