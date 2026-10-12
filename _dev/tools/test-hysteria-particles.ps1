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
$tempBase = [IO.Path]::GetTempPath().TrimEnd('\')
$testRoot = Join-Path $tempBase ('projecty-particles-test-' + [guid]::NewGuid().ToString('N'))
$testShaderPath = Join-Path $testRoot "minecraft/shaderpacks/$shaderName"
$installer = Join-Path $PSScriptRoot 'configure-hysteria-particles.ps1'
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
function Edit-Zip([string]$Name, [string]$Text) {
    $zip = [IO.Compression.ZipFile]::Open($testShaderPath, [IO.Compression.ZipArchiveMode]::Update)
    try {
        $zip.GetEntry($Name).Delete()
        $stream = $zip.CreateEntry($Name).Open()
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

try {
    [IO.Directory]::CreateDirectory((Split-Path -Parent $testShaderPath)) | Out-Null
    Copy-Item -LiteralPath $sourcePath -Destination $testShaderPath
    [IO.File]::WriteAllText((Join-Path $testRoot 'mmc-pack.json'), '{}', $utf8)
    # On subsequent runs use the original sources from the durable rollback backup.
    $sourceBackup = Join-Path $InstancePath 'minecraft/project-y-hysteria-particles-backup.json'
    if (Test-Path -LiteralPath $sourceBackup) {
        $backup = Get-Content -LiteralPath $sourceBackup -Raw | ConvertFrom-Json
        foreach ($file in $backup.files) { Edit-Zip $file.path $file.original }
    }
    $original = Read-Zip $testShaderPath
    Install
    $patched = Read-Zip $testShaderPath
    $changed = @($original.Keys | Where-Object { $original[$_] -cne $patched[$_] })
    if ($changed.Count -ne 8 -or $patched.Count -ne $original.Count) { throw 'Unexpected changed shader entries.' }
    foreach ($name in $changed) {
        if ($name -notmatch '^shaders/(shaders\.properties|program/gbuffer/translucent\.glsl|world(?:0|1|-1)/gbuffers_particles\.(?:vsh|fsh))$') {
            throw "Unrelated shader entry changed: $name"
        }
    }
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    Install
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash) { throw 'Second installation rewrote the shader.' }

    if ($Validator) {
        foreach ($world in @('world0', 'world-1', 'world1')) {
            foreach ($program in @('gbuffers_particles', 'gbuffers_particles_translucent',
                                  'gbuffers_water', 'gbuffers_entities_translucent')) {
                foreach ($mapping in @($false, $true)) {
                    $shaderFiles = @()
                    foreach ($stage in @('vsh', 'fsh')) {
                        $source = Expand-Shader "shaders/$world/$program.$stage" $patched
                        # Inputs normally supplied by Oculus, not shader settings.
                        $defines = "#define IS_IRIS`n#define MC_VERSION 12001`n#define MC_SHADOW_QUALITY 1.0`n#define MC_RENDER_QUALITY 1.0`n"
                        if ($mapping) { $defines += "#define NORMAL_MAPPING`n#define SPECULAR_MAPPING`n" }
                        $source = [Regex]::Replace($source, '(?m)^(#version[^\n]+)', ('$1' + "`n" + $defines))
                        $extension = if ($stage -eq 'vsh') { 'vert' } else { 'frag' }
                        $path = Join-Path $testRoot "$program.$extension"
                        [IO.File]::WriteAllText($path, $source, $utf8)
                        $shaderFiles += $path
                    }
                    $savedPreference = $ErrorActionPreference
                    $ErrorActionPreference = 'Continue'
                    try { $validation = & $Validator -l @shaderFiles 2>&1; $exitCode = $LASTEXITCODE }
                    finally { $ErrorActionPreference = $savedPreference }
                    if ($exitCode -ne 0) { throw ("$world/$program mapping=$mapping`n" + ($validation -join "`n")) }
                }
            }
        }
        Write-Host 'GLSL compiled and linked: both particle programs and shared water/entity materials, three dimensions, normal/specular mapping on and off.'
    }

    Install -Restore
    $restored = Read-Zip $testShaderPath
    foreach ($name in $original.Keys) {
        if ($original[$name] -cne $restored[$name]) { throw "Restore did not recover original bytes: $name" }
    }
    Install
    if ((Read-Zip $testShaderPath)['shaders/program/gbuffer/translucent.glsl'] -cne $patched['shaders/program/gbuffer/translucent.glsl']) {
        throw 'Reinstallation after restore changed the patch.'
    }
    Edit-Zip 'shaders/program/gbuffer/translucent.glsl' ($utf8.GetString([Convert]::FromBase64String($patched['shaders/program/gbuffer/translucent.glsl'])) + "`n// Local edit`n")
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    Install -ExpectFailure
    Install -Restore -ExpectFailure
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash) { throw 'Installer overwrote later edits.' }
    $testBackup = Join-Path $testRoot 'minecraft/project-y-hysteria-particles-backup.json'
    Remove-Item -LiteralPath $testBackup
    Edit-Zip 'shaders/world0/gbuffers_particles.fsh' '#version 400 compatibility'
    $hash = (Get-FileHash -LiteralPath $testShaderPath).Hash
    Install -ExpectFailure
    if ((Get-FileHash -LiteralPath $testShaderPath).Hash -ne $hash -or (Test-Path -LiteralPath $testBackup)) {
        throw 'Unknown source partially changed the shader or created a backup.'
    }
    Write-Host 'Particle installer passed: unrelated entries preserved, idempotent install, exact restore, reinstall and edit/unknown-source guards. No game started.'
} finally {
    $resolved = [IO.Path]::GetFullPath($testRoot)
    if ([IO.Path]::GetDirectoryName($resolved) -ne $tempBase -or [IO.Path]::GetFileName($resolved) -notlike 'projecty-particles-test-*') {
        throw 'Unexpected particle test directory; refusing cleanup.'
    }
    if (Test-Path -LiteralPath $resolved) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
