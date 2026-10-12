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
if ($runningGame) { throw 'Close Minecraft before installing the Hysteria particle patch.' }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mcRoot = Join-Path $InstancePath 'minecraft'
$shaderPath = Join-Path $mcRoot 'shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip'
$backupPath = Join-Path $mcRoot 'project-y-hysteria-particles-backup.json'
$utf8 = [Text.UTF8Encoding]::new($false)
if (-not (Test-Path -LiteralPath $shaderPath)) { Write-Host 'Hysteria absent; particle patch skipped.'; exit 0 }

function Read-Entries {
    $result = [ordered]@{}
    $archive = [IO.Compression.ZipFile]::OpenRead($shaderPath)
    try {
        $names = @('shaders/shaders.properties', 'shaders/program/gbuffer/translucent.glsl')
        foreach ($world in @('world0', 'world-1', 'world1')) {
            foreach ($stage in @('vsh', 'fsh')) { $names += "shaders/$world/gbuffers_particles.$stage" }
        }
        foreach ($name in $names) {
            $entry = $archive.GetEntry($name)
            if (-not $entry) { throw "Hysteria 1.2.1 source missing: $name" }
            $reader = [IO.StreamReader]::new($entry.Open(), $utf8)
            try { $result[$name] = $reader.ReadToEnd() } finally { $reader.Dispose() }
        }
    } finally { $archive.Dispose() }
    return $result
}

# Validate every entry before replacing the ZIP; preserve all other shader patches.
function Write-Entries($Entries) {
    $memory = [IO.MemoryStream]::new()
    try {
        $bytes = [IO.File]::ReadAllBytes($shaderPath)
        $memory.Write($bytes, 0, $bytes.Length)
        $memory.Position = 0
        $archive = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            foreach ($name in $Entries.Keys) {
                $entry = $archive.GetEntry($name)
                $timestamp = $entry.LastWriteTime
                $entry.Delete()
                $entry = $archive.CreateEntry($name, [IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = $timestamp
                $stream = $entry.Open()
                try {
                    $content = $utf8.GetBytes($Entries[$name])
                    $stream.Write($content, 0, $content.Length)
                } finally { $stream.Dispose() }
            }
        } finally { $archive.Dispose() }
        $temporary = $shaderPath + '.particles-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $shaderPath, [NullString]::Value)
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    } finally { $memory.Dispose() }
}

function Replace-Anchor([string]$Source, [string]$Anchor, [string]$Replacement) {
    if ([Regex]::Matches($Source, [Regex]::Escape($Anchor)).Count -ne 1) {
        throw "Unrecognized Hysteria particle source near: $Anchor"
    }
    return $Source.Replace($Anchor, $Replacement)
}

$current = Read-Entries
if (Test-Path -LiteralPath $backupPath) {
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    $entries = [ordered]@{}
    foreach ($file in $backup.files) {
        if (-not $current.Contains($file.path) -or
                ($current[$file.path] -cne $file.original -and $current[$file.path] -cne $file.patched)) {
            throw "Hysteria source edited after patching; preserving changes: $($file.path)"
        }
        $entries[$file.path] = if ($Restore) { $file.original } else { $file.patched }
    }
    $changed = @($entries.Keys | Where-Object { $current[$_] -cne $entries[$_] }).Count -gt 0
    if ($changed) { Write-Entries $entries }
    Write-Host $(if ($Restore) { 'Original Hysteria particles restored.' } else { 'Hysteria particle patch installed (or already current).' })
    exit 0
}
if ($Restore) { Write-Host 'No Hysteria particle backup to restore.'; exit 0 }

$patched = [ordered]@{}
foreach ($name in $current.Keys) { $patched[$name] = $current[$name].Replace("`r`n", "`n") }
foreach ($world in @('world0', 'world-1', 'world1')) {
    foreach ($stage in @('vsh', 'fsh')) {
        $name = "shaders/$world/gbuffers_particles.$stage"
        # The stock solid program only writes colortex1. After deferred that
        # leaves a depth silhouette with no particle color (flame/smoke/dust).
        $patched[$name] = Replace-Anchor $patched[$name] '#include "/program/gbuffer/solid.glsl"' '#include "/program/gbuffer/translucent.glsl"'
    }
}
$name = 'shaders/program/gbuffer/translucent.glsl'
$source = $patched[$name]
$particleCondition = 'defined PROGRAM_GBUFFERS_PARTICLES || defined PROGRAM_GBUFFERS_PARTICLES_TRANSLUCENT'
$source = Replace-Anchor $source '#if defined PROGRAM_GBUFFERS_TEXTURED || defined PROGRAM_GBUFFERS_PARTICLES_TRANSLUCENT' "#if defined PROGRAM_GBUFFERS_TEXTURED || $particleCondition"
$source = Replace-Anchor $source '/* RENDERTARGETS: 0,1 */' @"
#if $particleCondition
// Project Y: forward particles write color only, never packed material data.
/* RENDERTARGETS: 0 */
#else
/* RENDERTARGETS: 0,1 */
"@
$source = Replace-Anchor $source "/* RENDERTARGETS: 0,1,2 */`n#endif`n`nin vec2 uv;" "/* RENDERTARGETS: 0,1,2 */`n#endif`n#endif`n`nin vec2 uv;"
$source = Replace-Anchor $source 'if (base_color.a < 0.1) discard;' @"
#if $particleCondition
        // Preserve soft vapor edges and the authored lifetime fade.
        if (base_color.a < (1.0 / 255.0)) discard;
#else
        if (base_color.a < 0.1) discard;
#endif
"@
$anchor = 'material = material_from(base_color.rgb * base_color.a, material_mask, world_pos, tbn[2], adjusted_light_levels);'
$source = Replace-Anchor $source $anchor @"
#if $particleCondition
        // Decode straight sRGB first; opacity is applied once by blending.
        material = material_from(base_color.rgb, material_mask, world_pos, tbn[2], adjusted_light_levels);
#else
        $anchor
#endif
"@
$source = Replace-Anchor $source 'scene_color = vec4(radiance / max(alpha, eps), alpha);' @"
#if $particleCondition
    scene_color = vec4(radiance, alpha);
#else
    scene_color = vec4(radiance / max(alpha, eps), alpha);
#endif
"@
# Keep the stock opaque particle portal emission heuristic in its new program.
$source = Replace-Anchor $source '#if defined PROGRAM_GBUFFERS_TEXTURED && !defined IS_IRIS' '#if defined PROGRAM_GBUFFERS_PARTICLES || (defined PROGRAM_GBUFFERS_TEXTURED && !defined IS_IRIS)'
$patched[$name] = $source

$name = 'shaders/shaders.properties'
if ($patched[$name] -notmatch '(?m)^blend\.gbuffers_particles\s*=\s*off\s*$') { throw 'Unrecognized Hysteria particle blending.' }
$options = [ordered]@{
    'particles.ordering' = 'after'
    'blend.gbuffers_particles.colortex0' = 'SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ZERO'
}
foreach ($key in $options.Keys) {
    $pattern = '(?m)^' + [Regex]::Escape($key) + '\s*=.*$'
    $patched[$name] = [Regex]::Replace($patched[$name], $pattern, '').TrimEnd() + "`n$key = $($options[$key])`n"
}
$files = foreach ($name in $current.Keys) {
    [pscustomobject]@{ path = $name; original = $current[$name]; patched = $patched[$name] }
}
[IO.File]::WriteAllText($backupPath, ([pscustomobject]@{ version = 1; files = @($files) } | ConvertTo-Json -Depth 5) + "`n", $utf8)
Write-Entries $patched
Write-Host 'Installed Hysteria forward particles and straight-alpha vapor; other shader entries preserved.'
