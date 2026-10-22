param([string]$InstancePath, [switch]$Restore)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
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
if ($runningGame) { throw 'Close Minecraft before installing the Hysteria armor patch.' }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mcRoot = Join-Path $InstancePath 'minecraft'
$shaderPath = Join-Path $mcRoot 'shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip'
$backupPath = Join-Path $mcRoot 'project-y-hysteria-armor-backup.json'
$entryName = 'shaders/program/gbuffer/solid.glsl'
$utf8 = [Text.UTF8Encoding]::new($false)
if (-not (Test-Path -LiteralPath $shaderPath)) { Write-Host 'Hysteria absent; armor patch skipped.'; exit 0 }

function Write-Entry([byte[]]$Content) {
    $memory = [IO.MemoryStream]::new()
    try {
        $bytes = [IO.File]::ReadAllBytes($shaderPath)
        $memory.Write($bytes, 0, $bytes.Length)
        $memory.Position = 0
        $archive = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            $entry = $archive.GetEntry($entryName)
            $timestamp = $entry.LastWriteTime
            $entry.Delete()
            $entry = $archive.CreateEntry($entryName, [IO.Compression.CompressionLevel]::Optimal)
            $entry.LastWriteTime = $timestamp
            $stream = $entry.Open()
            try { $stream.Write($Content, 0, $Content.Length) } finally { $stream.Dispose() }
        } finally { $archive.Dispose() }
        $temporary = $shaderPath + '.armor-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $shaderPath, [NullString]::Value)
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    } finally { $memory.Dispose() }
}

$archive = [IO.Compression.ZipFile]::OpenRead($shaderPath)
try {
    $entry = $archive.GetEntry($entryName)
    if (-not $entry) { throw 'Hysteria 1.2.1 solid source missing.' }
    $memory = [IO.MemoryStream]::new()
    $stream = $entry.Open()
    try { $stream.CopyTo($memory); $currentBytes = $memory.ToArray() }
    finally { $stream.Dispose(); $memory.Dispose() }
} finally { $archive.Dispose() }
$currentBase64 = [Convert]::ToBase64String($currentBytes)

if (Test-Path -LiteralPath $backupPath) {
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    if ($backup.version -ne 1 -or $backup.path -cne $entryName -or
            ($currentBase64 -cne $backup.original -and $currentBase64 -cne $backup.patched)) {
        throw 'Hysteria solid source edited after patching; preserving those changes.'
    }
    $target = if ($Restore) { $backup.original } else { $backup.patched }
    if ($currentBase64 -cne $target) { Write-Entry ([Convert]::FromBase64String($target)) }
    Write-Host $(if ($Restore) { 'Original Hysteria armor shading restored.' } else { 'Hysteria smooth armor shading already installed (or reapplied).' })
    exit 0
}
if ($Restore) { Write-Host 'No Hysteria armor backup to restore.'; exit 0 }

$source = $utf8.GetString($currentBytes)
$newline = if ($source.Contains("`r`n")) { "`r`n" } else { "`n" }
$condition = 'defined PROGRAM_GBUFFERS_ENTITIES || defined PROGRAM_GBUFFERS_HAND'
$replacements = [ordered]@{
    # Hysteria's flat TBN selects one corner normal for the whole triangle.
    # OBJ armor has authored smooth normals: interpolate them, including the
    # tangent basis for normal maps. Block surfaces retain their flat basis.
    'flat out mat3 tbn;' = "// Project Y: preserve authored smooth armor and character normals.`n#if $condition`nout mat3 tbn;`n#else`nflat out mat3 tbn;`n#endif"
    'flat in mat3 tbn;' = "#if $condition`nin mat3 tbn;`n#else`nflat in mat3 tbn;`n#endif"
    # Interpolated normals are no longer unit length. Normalize before both
    # the normal-map lighting and packed normal used by rain reflections.
    'normal = tbn * normal;' = "#if $condition`nnormal = normalize(tbn * normal);`n#else`nnormal = tbn * normal;`n#endif"
    '#define flat_normal tbn[2]' = "#if $condition`n#define flat_normal normalize(tbn[2])`n#else`n#define flat_normal tbn[2]`n#endif"
}
foreach ($anchor in $replacements.Keys) {
    if ([Regex]::Matches($source, [Regex]::Escape($anchor)).Count -ne 1) {
        throw "Unrecognized Hysteria solid source near: $anchor"
    }
}
if ($source.Contains('// Project Y: preserve authored smooth armor')) { throw 'Armor patch has no rollback backup.' }
foreach ($anchor in $replacements.Keys) {
    $source = $source.Replace($anchor, $replacements[$anchor].Replace("`n", $newline))
}
$patchedBytes = $utf8.GetBytes($source)
$backup = [ordered]@{
    version = 1
    path = $entryName
    original = $currentBase64
    patched = [Convert]::ToBase64String($patchedBytes)
}
[IO.File]::WriteAllText($backupPath, ($backup | ConvertTo-Json) + "`n", $utf8)
Write-Entry $patchedBytes
Write-Host 'Installed smooth Hysteria armor, character and hand lighting; terrain shading preserved.'
