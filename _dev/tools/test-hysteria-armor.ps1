param([string]$InstancePath, [string]$Validator)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}
$shaderName = 'Hysteria-Shaders-Universal-v1.2.1.zip'
$sourcePath = Join-Path $InstancePath "minecraft/shaderpacks/$shaderName"
$tempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$testRoot = Join-Path $tempBase ('projecty-armor-test-' + [guid]::NewGuid().ToString('N'))
$testShaderPath = Join-Path $testRoot "minecraft/shaderpacks/$shaderName"
$testBackup = Join-Path $testRoot 'minecraft/project-y-hysteria-armor-backup.json'
$installer = Join-Path $PSScriptRoot 'configure-hysteria-armor.ps1'
$entryName = 'shaders/program/gbuffer/solid.glsl'
$utf8 = [Text.UTF8Encoding]::new($false)

function Read-Zip([string]$Path) {
    $entries = @{}
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        foreach ($entry in $zip.Entries) {
            $memory = [IO.MemoryStream]::new()
            $stream = $entry.Open()
            try { $stream.CopyTo($memory); $entries[$entry.FullName] = [Convert]::ToBase64String($memory.ToArray()) }
            finally { $stream.Dispose(); $memory.Dispose() }
        }
    } finally { $zip.Dispose() }
    return $entries
}
function Edit-Solid([string]$Text) {
    $zip = [IO.Compression.ZipFile]::Open($testShaderPath, [IO.Compression.ZipArchiveMode]::Update)
    try {
        $zip.GetEntry($entryName).Delete()
        $stream = $zip.CreateEntry($entryName).Open()
        try { $bytes = $utf8.GetBytes($Text); $stream.Write($bytes, 0, $bytes.Length) }
        finally { $stream.Dispose() }
    } finally { $zip.Dispose() }
}
function Install([switch]$Restore, [switch]$ExpectFailure) {
    $arguments = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $installer, '-InstancePath', $testRoot)
    if ($Restore) { $arguments += '-Restore' }
    $savedPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $output = & powershell.exe @arguments 2>&1; $exitCode = $LASTEXITCODE }
    finally { $ErrorActionPreference = $savedPreference }
    if ($ExpectFailure) {
        if ($exitCode -eq 0) { throw 'Installer accepted edited or unknown shader source.' }
    } elseif ($exitCode -ne 0) { throw ($output -join "`n") }
}
function Expand-Shader([string]$Name, $Entries) {
    $text = $utf8.GetString([Convert]::FromBase64String($Entries[$Name]))
    return [Regex]::Replace($text, '#include\s+"([^"]+)"', {
        param($match)
        Expand-Shader ('shaders' + $match.Groups[1].Value) $Entries
    })
}
function Run-Validator([string[]]$Arguments) {
    $savedPreference = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $output = & $Validator @Arguments 2>&1; $exitCode = $LASTEXITCODE }
    finally { $ErrorActionPreference = $savedPreference }
    if ($exitCode -ne 0) { throw ($output -join "`n") }
    return ($output -join "`n")
}

try {
    [IO.Directory]::CreateDirectory((Split-Path -Parent $testShaderPath)) | Out-Null
    Copy-Item -LiteralPath $sourcePath -Destination $testShaderPath
    [IO.File]::WriteAllText((Join-Path $testRoot 'mmc-pack.json'), '{}', $utf8)
    $options = "shaderPack=$shaderName`nenableShaders=true`n"
    $optionsPath = Join-Path $testRoot 'minecraft/config/oculus.properties'
    [IO.Directory]::CreateDirectory((Split-Path -Parent $optionsPath)) | Out-Null
    [IO.File]::WriteAllText($optionsPath, $options, $utf8)
    # Re-run against the actual original source, even after installation.
    $sourceBackup = Join-Path $InstancePath 'minecraft/project-y-hysteria-armor-backup.json'
    if (Test-Path -LiteralPath $sourceBackup) {
        $backup = Get-Content -LiteralPath $sourceBackup -Raw | ConvertFrom-Json
        Edit-Solid ($utf8.GetString([Convert]::FromBase64String($backup.original)))
    }
    $original = Read-Zip $testShaderPath
    Install
    $patched = Read-Zip $testShaderPath
    $changed = @($original.Keys | Where-Object { $original[$_] -cne $patched[$_] })
    if ($changed.Count -ne 1 -or $changed[0] -cne $entryName -or $patched.Count -ne $original.Count) {
        throw 'Armor patch changed unrelated shader entries.'
    }
    if ([IO.File]::ReadAllText($optionsPath) -cne $options) { throw 'Shader selection or settings changed.' }
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    $backupHash = (Get-FileHash -LiteralPath $testBackup).Hash
    Install
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash -or
            (Get-FileHash -LiteralPath $testBackup).Hash -ne $backupHash) {
        throw 'Second installation rewrote the shader or its backup.'
    }

    if ($Validator) {
        foreach ($world in @('world0', 'world-1', 'world1')) {
            foreach ($program in @('gbuffers_entities', 'gbuffers_hand', 'gbuffers_terrain', 'gbuffers_block')) {
                foreach ($mapping in @($false, $true)) {
                    $shaderFiles = @()
                    foreach ($stage in @('vsh', 'fsh')) {
                        $source = Expand-Shader "shaders/$world/$program.$stage" $patched
                        $defines = "#define IS_IRIS`n#define MC_VERSION 12001`n#define MC_SHADOW_QUALITY 1.0`n#define MC_RENDER_QUALITY 1.0`n"
                        if ($mapping) { $defines += "#define NORMAL_MAPPING`n#define SPECULAR_MAPPING`n" }
                        $source = [Regex]::Replace($source, '(?m)^(#version[^\n]+)', ('$1' + "`n" + $defines))
                        $extension = if ($stage -eq 'vsh') { 'vert' } else { 'frag' }
                        $path = Join-Path $testRoot "$program.$extension"
                        [IO.File]::WriteAllText($path, $source, $utf8)
                        $shaderFiles += $path
                        # Test the effective program, not the unprocessed #if text:
                        # characters must interpolate; cubes keep face normals.
                        $preprocessed = Run-Validator @('-E', $path)
                        $flatBasis = $preprocessed -match 'flat\s+(?:in|out)\s+mat3\s+tbn\s*;'
                        $character = $program -in @('gbuffers_entities', 'gbuffers_hand')
                        if ($flatBasis -eq $character) { throw "Wrong normal interpolation: $world/$program.$stage" }
                        if ($character -and $stage -eq 'fsh') {
                            if ($preprocessed -notmatch 'encode_unit_vector\s*\(\s*normalize\s*\(\s*tbn\s*\[\s*2\s*\]\s*\)') {
                                throw 'Rain reflection normal is not normalized after interpolation.'
                            }
                            if ($mapping -and $preprocessed -notmatch 'normal\s*=\s*normalize\s*\(\s*tbn\s*\*\s*normal\s*\)') {
                                throw 'Mapped character normal is not normalized.'
                            }
                        }
                    }
                    Run-Validator (@('-l') + $shaderFiles) | Out-Null
                }
            }
        }
        Write-Host 'GLSL passed: 24 linked programs, three dimensions, mapping on/off, smooth characters, unit normals and flat terrain/blocks.'
    }

    Install -Restore
    $restored = Read-Zip $testShaderPath
    foreach ($name in $original.Keys) {
        if ($original[$name] -cne $restored[$name]) { throw "Restore did not recover original bytes: $name" }
    }
    Install
    if ((Read-Zip $testShaderPath)[$entryName] -cne $patched[$entryName]) { throw 'Reinstallation changed the patch.' }
    Edit-Solid ($utf8.GetString([Convert]::FromBase64String($patched[$entryName])) + "`n// Local edit`n")
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    Install -ExpectFailure
    Install -Restore -ExpectFailure
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash) { throw 'Installer overwrote later edits.' }
    Remove-Item -LiteralPath $testBackup
    Edit-Solid ($utf8.GetString([Convert]::FromBase64String($original[$entryName])).Replace('normal = tbn * normal;', '// Unknown source'))
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    Install -ExpectFailure
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash -or (Test-Path -LiteralPath $testBackup)) {
        throw 'Unknown source partially changed the shader or created a backup.'
    }
    Write-Host 'Armor installer passed: one-entry patch, preserved settings/entries, idempotence, exact restore, reinstall and later-edit/unknown-source guards. No game started.'
} finally {
    $resolved = [IO.Path]::GetFullPath($testRoot)
    if ([IO.Path]::GetDirectoryName($resolved) -ne $tempBase -or [IO.Path]::GetFileName($resolved) -notlike 'projecty-armor-test-*') {
        throw 'Unexpected armor test directory; refusing cleanup.'
    }
    if (Test-Path -LiteralPath $resolved) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
