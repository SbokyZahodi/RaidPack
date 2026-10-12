# Exercise the real installer against an isolated copy; never start a game.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$instance = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Cannot locate test shader.' }
$tempBase = [IO.Path]::GetTempPath().TrimEnd('\')
$testRoot = Join-Path $tempBase ('projecty-foliage-test-' + [guid]::NewGuid().ToString('N'))
$utf8 = [Text.UTF8Encoding]::new($false)
function Require([bool]$Condition, [string]$Message) { if (-not $Condition) { throw $Message } }
function Entries([string]$Path) {
    $entries = @{}
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        foreach ($entry in $zip.Entries) {
            $stream = $entry.Open(); $memory = [IO.MemoryStream]::new()
            try { $stream.CopyTo($memory); $entries[$entry.FullName] = [Convert]::ToBase64String($memory.ToArray()) }
            finally { $stream.Dispose(); $memory.Dispose() }
        }
    } finally { $zip.Dispose() }
    return $entries
}
try {
    $shaderDir = Join-Path $testRoot 'minecraft/shaderpacks'
    New-Item -ItemType Directory -Path $shaderDir -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $instance 'mmc-pack.json') -Destination $testRoot
    $shader = Join-Path $shaderDir 'Hysteria-Shaders-Universal-v1.2.1.zip'
    Copy-Item -LiteralPath (Join-Path $instance 'minecraft/shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip') -Destination $shader
    $original = Entries $shader
    $entryName = 'shaders/include/vertex/displacement.glsl'
    # This test deliberately starts from a stock displacement source. If the
    # live shader is already installed, recover its retained original entry.
    $liveBackup = Join-Path $instance 'minecraft/project-y-foliage-wind-backup.json'
    if (Test-Path -LiteralPath $liveBackup) {
        $backup = Get-Content -LiteralPath $liveBackup -Raw | ConvertFrom-Json
        $zip = [IO.Compression.ZipFile]::Open($shader, [IO.Compression.ZipArchiveMode]::Update)
        try {
            $zip.GetEntry($entryName).Delete()
            $stream = $zip.CreateEntry($entryName).Open(); $bytes = $utf8.GetBytes($backup.original)
            try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
        } finally { $zip.Dispose() }
        $original = Entries $shader
    }
    [IO.File]::WriteAllText($shader + '.txt', "# retained user settings`nGRADE_BRIGHTNESS=0.83`nWAVING_LEAVES=false`nWAVING_PLANTS=false`n", $utf8)
    $installer = Join-Path $PSScriptRoot 'configure-foliage.ps1'
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer -InstancePath $testRoot
    Require ($LASTEXITCODE -eq 0) 'Installer failed'
    $patched = Entries $shader
    Require ($patched.Count -eq $original.Count) 'Archive entry count changed'
    foreach ($name in $original.Keys) {
        if ($name -ne $entryName) { Require ($original[$name] -eq $patched[$name]) "Unrelated shader entry changed: $name" }
    }
    Require ($original[$entryName] -ne $patched[$entryName]) 'Wind was not installed'
    $options = [IO.File]::ReadAllText($shader + '.txt')
    Require ($options.Contains('GRADE_BRIGHTNESS=0.83') -and $options.Contains('WAVING_PLANTS=false') -and
        $options.Contains('WAVING_LEAVES=true')) 'Unrelated settings changed'
    $hash = (Get-FileHash -LiteralPath $shader).Hash
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer -InstancePath $testRoot
    Require ($LASTEXITCODE -eq 0 -and (Get-FileHash -LiteralPath $shader).Hash -eq $hash) 'Repeat install changed archive'
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer -InstancePath $testRoot -Restore
    Require ($LASTEXITCODE -eq 0) 'Restore failed'
    $restored = Entries $shader
    foreach ($name in $original.Keys) { Require ($original[$name] -eq $restored[$name]) "Restore changed $name" }
    Require ([IO.File]::ReadAllText($shader + '.txt').Contains('WAVING_LEAVES=false')) 'Original waving option not restored'
    # Refuse to overwrite a later user edit during rollback.
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer -InstancePath $testRoot
    Require ($LASTEXITCODE -eq 0) 'Reinstall failed'
    $zip = [IO.Compression.ZipFile]::Open($shader, [IO.Compression.ZipArchiveMode]::Update)
    try {
        $zip.GetEntry($entryName).Delete()
        $writer = [IO.StreamWriter]::new($zip.CreateEntry($entryName).Open(), $utf8)
        try { $writer.Write('// later user shader edit') } finally { $writer.Dispose() }
    } finally { $zip.Dispose() }
    $hash = (Get-FileHash -LiteralPath $shader).Hash
    $rejection = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer -InstancePath $testRoot -Restore 2>&1
    Require ($LASTEXITCODE -ne 0 -and (Get-FileHash -LiteralPath $shader).Hash -eq $hash) 'Restore overwrote a user edit'
    Write-Host 'Foliage installer passed: single-entry patch, preserved options, idempotence, full entry rollback and later-edit protection (no game started).'
} finally {
    if (Test-Path -LiteralPath $testRoot) {
        $resolved = (Resolve-Path -LiteralPath $testRoot).Path
        if ([IO.Path]::GetDirectoryName($resolved) -ne $tempBase -or [IO.Path]::GetFileName($resolved) -notlike 'projecty-foliage-test-*') {
            throw 'Unexpected test directory; refusing recursive cleanup.'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
