param([string]$InstancePath, [switch]$Restore)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
if ([IO.Path]::GetFileName($InstancePath.TrimEnd('\')) -ne 'Project Y - TaCZ' -or
        -not (Test-Path -LiteralPath (Join-Path $InstancePath 'mmc-pack.json'))) {
    throw 'This profile requires the Project Y - TaCZ instance.'
}
$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
}
if ($runningGame) { throw 'Close Minecraft before changing the render profile.' }

$mcRoot = Join-Path $InstancePath 'minecraft'
$optionsPath = Join-Path $mcRoot 'shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip.txt'
$backupPath = Join-Path $mcRoot 'project-y-render-performance-backup.json'
$presetPath = Join-Path $PSScriptRoot '../modpack/overrides/shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip.txt'
$keys = @('shadowDistance', 'SHADOW_PCF_STEPS_MIN', 'SHADOW_PCF_STEPS_MAX', 'SHADOW_BLOCKER_SEARCH_STEPS', 'VL_QUALITY')
$utf8 = [Text.UTF8Encoding]::new($false)
if (-not (Test-Path -LiteralPath $optionsPath)) { throw 'Existing Hysteria settings are required.' }
$lines = @(Get-Content -LiteralPath $optionsPath)

function Read-Value([string[]]$Lines, [string]$Key) {
    $matches = @($Lines | Where-Object { $_ -match ('^' + [regex]::Escape($Key) + '=') })
    if ($matches.Count) { return $matches[-1].Substring($Key.Length + 1) }
    return $null
}

if ($Restore) {
    if (-not (Test-Path -LiteralPath $backupPath)) { throw 'No render profile backup found.' }
    $entries = @( (Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json).entries )
    foreach ($entry in $entries) {
        if ($entry.key -notin $keys) { throw 'Unrecognized backup option; no settings changed.' }
        $current = Read-Value $lines $entry.key
        if ($current -ne $entry.applied -and $current -ne $entry.original) {
            throw "Option $($entry.key) was edited after installation; preserving the current settings."
        }
    }
} else {
    $preset = @(Get-Content -LiteralPath $presetPath)
    $entries = @(foreach ($key in $keys) {
        $value = Read-Value $preset $key
        if ($null -eq $value) { throw "Option $key missing from the project preset." }
        [pscustomobject]@{ key = $key; original = (Read-Value $lines $key); applied = $value }
    })
    if (-not (Test-Path -LiteralPath $backupPath)) {
        [IO.File]::WriteAllText($backupPath, ([pscustomobject]@{ entries = $entries } | ConvertTo-Json -Depth 4) + "`n", $utf8)
    }
}

foreach ($entry in $entries) {
    $key = [string]$entry.key
    $lines = @($lines | Where-Object { $_ -notmatch ('^' + [regex]::Escape($key) + '=') })
    $value = if ($Restore) { $entry.original } else { $entry.applied }
    if ($null -ne $value) { $lines += $key + '=' + $value }
}
[IO.File]::WriteAllText($optionsPath, ($lines -join "`n") + "`n", $utf8)
if ($Restore) { Write-Host 'Previous Hysteria cost settings restored; other options preserved.' }
else { Write-Host "Balanced Hysteria cost settings applied. Rollback backup: $backupPath" }
