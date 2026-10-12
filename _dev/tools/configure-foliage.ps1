param([string]$InstancePath, [switch]$Restore)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$devRoot = Split-Path -Parent $PSScriptRoot
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
if (-not (Test-Path -LiteralPath (Join-Path $InstancePath 'mmc-pack.json'))) { throw 'Prism instance not found.' }
$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
}
if ($runningGame) { throw 'Close Minecraft before installing foliage wind.' }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mcRoot = Join-Path $InstancePath 'minecraft'
$shaderPath = Join-Path $mcRoot 'shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip'
$optionsPath = $shaderPath + '.txt'
$backupPath = Join-Path $mcRoot 'project-y-foliage-wind-backup.json'
$entryName = 'shaders/include/vertex/displacement.glsl'
$utf8 = [Text.UTF8Encoding]::new($false)

function Write-Entry([byte[]]$Bytes) {
    $memory = [IO.MemoryStream]::new()
    try {
        $archiveBytes = [IO.File]::ReadAllBytes($shaderPath)
        $memory.Write($archiveBytes, 0, $archiveBytes.Length)
        $memory.Position = 0
        $archive = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            $entry = $archive.GetEntry($entryName)
            $timestamp = $entry.LastWriteTime
            $entry.Delete()
            $entry = $archive.CreateEntry($entryName, [IO.Compression.CompressionLevel]::Optimal)
            $entry.LastWriteTime = $timestamp
            $stream = $entry.Open()
            try { $stream.Write($Bytes, 0, $Bytes.Length) } finally { $stream.Dispose() }
        } finally { $archive.Dispose() }
        $temporary = $shaderPath + '.foliage-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $shaderPath, [NullString]::Value)
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    } finally { $memory.Dispose() }
}

function Set-WavingOption([string]$Value) {
    $lines = if (Test-Path -LiteralPath $optionsPath) { @(Get-Content -LiteralPath $optionsPath) } else { @() }
    $lines = @($lines | Where-Object { $_ -notmatch '^WAVING_LEAVES=' })
    if ($Value) { $lines += 'WAVING_LEAVES=' + $Value }
    [IO.File]::WriteAllText($optionsPath, ($lines -join "`n") + "`n", $utf8)
}

if (-not (Test-Path -LiteralPath $shaderPath)) { throw 'Hysteria 1.2.1 is required for foliage wind.' }
$archive = [IO.Compression.ZipFile]::OpenRead($shaderPath)
try {
    $entry = $archive.GetEntry($entryName)
    if (-not $entry) { throw 'Hysteria displacement source missing.' }
    $reader = [IO.StreamReader]::new($entry.Open(), $utf8)
    try { $current = $reader.ReadToEnd() } finally { $reader.Dispose() }
} finally { $archive.Dispose() }

if ($Restore) {
    if (-not (Test-Path -LiteralPath $backupPath)) { Write-Host 'No foliage wind backup to restore.'; exit 0 }
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    if ($current -eq $backup.patched) { Write-Entry $utf8.GetBytes($backup.original) }
    elseif ($current -ne $backup.original) { throw 'Displacement source changed after installation; preserving those changes.' }
    Set-WavingOption $backup.wavingLeaves
    Write-Host 'Original foliage wind restored; other shader entries and settings preserved.'
    exit 0
}

$anchor = 'vec3 animate_vertex(vec3 world_pos, bool is_top_vertex, float skylight, uint material_mask) {'
$oldLeaf = 'return world_pos + get_wind_displacement(world_pos, wind_speed, wind_strength * 0.5, false);'
$newLeaf = 'return world_pos + project_y_leaf_wind(world_pos, skylight);'
$windSource = [IO.File]::ReadAllText((Join-Path $devRoot 'assets-source/vegetation/foliage/leaf_wind.glsl')).Replace("`r`n", "`n")
$normalized = $current.Replace("`r`n", "`n")
if ($normalized.Contains($windSource) -and $normalized.Contains($newLeaf)) {
    if (-not (Test-Path -LiteralPath $backupPath)) { throw 'Foliage wind is patched but has no rollback backup.' }
    Set-WavingOption 'true'
    Write-Host 'Project Y foliage wind already installed.'
    exit 0
}
if (-not $normalized.Contains($anchor) -or -not $normalized.Contains($oldLeaf) -or $normalized.Contains('project_y_leaf_wind')) {
    throw 'Unrecognized Hysteria displacement source; no shader files changed.'
}
$patched = $normalized.Replace($anchor, $windSource + "`n" + $anchor).Replace($oldLeaf, $newLeaf)
if (Test-Path -LiteralPath $backupPath) {
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    if ($current -ne $backup.original -or $patched -ne $backup.patched) {
        throw 'Existing foliage backup belongs to a different source; preserving it.'
    }
} else {
    $oldOption = @(if (Test-Path -LiteralPath $optionsPath) {
        Get-Content -LiteralPath $optionsPath | Where-Object { $_ -match '^WAVING_LEAVES=' }
    })
    $oldValue = if ($oldOption.Count) { $oldOption[-1].Substring('WAVING_LEAVES='.Length) } else { '' }
    $backup = [ordered]@{ original = $current; patched = $patched; wavingLeaves = $oldValue }
    [IO.File]::WriteAllText($backupPath, ($backup | ConvertTo-Json) + "`n", $utf8)
}
Write-Entry $utf8.GetBytes($patched)
Set-WavingOption 'true'
Write-Host 'Installed canopy gusts and leaf flutter in terrain and shadow passes.'
