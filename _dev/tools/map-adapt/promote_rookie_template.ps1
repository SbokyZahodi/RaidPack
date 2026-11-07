[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$instance = [IO.Path]::GetFullPath((Join-Path $env:APPDATA 'PrismLauncher/instances/Project Y - TaCZ'))
$game = Join-Path $instance 'minecraft'
$source = [IO.Path]::GetFullPath((Join-Path $game 'saves/projecty-world'))
$root = [IO.Path]::GetFullPath((Join-Path $game 'projecty'))
$target = [IO.Path]::GetFullPath((Join-Path $root 'projecty-world'))
$stamp = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-cordon-rookie-village'
$receiptRoot = [IO.Path]::GetFullPath((Join-Path $root ('template-backups/' + $stamp)))
$previous = [IO.Path]::GetFullPath((Join-Path $receiptRoot 'projecty-world'))
$manifestName = 'project_y_template.sha256'

function Confirm-Manifest([string]$Snapshot, [string]$CompareSource = '', [switch]$AllowLegacyLock) {
    $manifest = Join-Path $Snapshot $manifestName
    if (-not (Test-Path -LiteralPath $manifest -PathType Leaf)) { throw "Missing manifest: $manifest" }
    $names = [Collections.Generic.HashSet[string]]::new()
    foreach ($line in [IO.File]::ReadAllLines($manifest)) {
        if ($line -notmatch '^([a-f0-9]{64})  (.+)$') { throw 'Malformed template manifest' }
        $expected = $Matches[1]; $name = $Matches[2]
        if ($name.Contains('\') -or $name.Contains(':') -or [IO.Path]::IsPathRooted($name)) { throw "Unsafe manifest path: $name" }
        $file = [IO.Path]::GetFullPath((Join-Path $Snapshot $name))
        $prefix = [IO.Path]::GetFullPath($Snapshot).TrimEnd('\') + '\'
        if (-not $file.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) { throw "Manifest escaped snapshot: $name" }
        if (-not $names.Add($name)) { throw "Duplicate manifest entry: $name" }
        if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) { throw "Template checksum mismatch: $name" }
        if ($CompareSource -and (Get-FileHash -LiteralPath (Join-Path $CompareSource $name) -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) { throw "Source checksum mismatch: $name" }
    }
    if (-not $names.Contains('level.dat') -or -not $names.Contains('project_y_zones.json')) { throw 'Incomplete snapshot manifest' }
    $files = @(Get-ChildItem -LiteralPath $Snapshot -Recurse -File)
    $legacyLock = $AllowLegacyLock -and (Test-Path -LiteralPath (Join-Path $Snapshot 'session.lock') -PathType Leaf)
    $expectedFiles = $names.Count + 1 + [int]$legacyLock
    if ($files.Count -ne $expectedFiles) { throw 'Unlisted files in template snapshot' }
    foreach ($excluded in @('session.lock', 'playerdata', 'players', 'advancements', 'stats')) {
        if ($excluded -eq 'session.lock' -and $legacyLock) { continue }
        if (Test-Path -LiteralPath (Join-Path $Snapshot $excluded)) { throw "Player/lock payload in template: $excluded" }
    }
    return $names.Count
}

# These exact absolute paths are checked before the recursive directory move.
if ($target -ne (Join-Path $root 'projecty-world') -or -not $previous.StartsWith($root + '\template-backups\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Unexpected template or backup path' }
if ($previous.StartsWith($target + '\', [StringComparison]::OrdinalIgnoreCase) -or $receiptRoot.StartsWith($source + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Backup overlaps a world' }
if (Test-Path -LiteralPath $receiptRoot) { throw 'Backup destination already exists' }
if (-not (Test-Path -LiteralPath $target -PathType Container)) { throw 'Expected an existing protected template' }
$playing = @(Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -match 'net\.minecraft|cpw\.mods|BootstrapLauncher|fabricmc' })
if ($playing.Count) { throw 'Close Minecraft before template promotion; no process was stopped' }
$lock = [IO.File]::Open((Join-Path $source 'session.lock'), [IO.FileMode]::Open, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None)
$lock.Dispose()
$previousFiles = Confirm-Manifest $target -AllowLegacyLock
$previousManifestHash = (Get-FileHash -LiteralPath (Join-Path $target $manifestName) -Algorithm SHA256).Hash.ToLowerInvariant()
[IO.Directory]::CreateDirectory($receiptRoot) | Out-Null
$receipt = [ordered]@{
    accepted = 'User explicitly accepted the Cordon rookie village and revised timber fences, then approved closing the grey chimney joint while retaining four authored roof collapses before promotion.'
    accepted_location = @(-4385, 70, 3828)
    utc = [DateTime]::UtcNow.ToString('o')
    source = $source; target = $target; previous = $previous
    previous_files = $previousFiles; previous_manifest_sha256 = $previousManifestHash
    status = 'preparing'; game_tested_by_agent = $false
}
$receiptPath = Join-Path $receiptRoot 'promotion-receipt.json'
$receipt | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $receiptPath -Encoding UTF8
Move-Item -LiteralPath $target -Destination $previous
try {
    if ((Get-FileHash -LiteralPath (Join-Path $previous $manifestName) -Algorithm SHA256).Hash.ToLowerInvariant() -ne $previousManifestHash) { throw 'Previous template manifest changed during backup' }
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $repo '_dev/tools/prepare-character-template.ps1') -InstancePath $instance -SourceWorldPath $source
    if ($LASTEXITCODE -ne 0) { throw 'Official template preparation failed' }
    $count = Confirm-Manifest $target $source
    $receipt.status = 'published_and_verified'
    $receipt['new_files_verified'] = $count
    $receipt['new_manifest_sha256'] = (Get-FileHash -LiteralPath (Join-Path $target $manifestName) -Algorithm SHA256).Hash.ToLowerInvariant()
    $receipt | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $receiptPath -Encoding UTF8
    Write-Host "PUBLISHED_AND_VERIFIED files=$count previous=$previous receipt=$receiptPath"
} catch {
    if (Test-Path -LiteralPath $target) {
        $failed = [IO.Path]::GetFullPath((Join-Path $receiptRoot 'failed-new-template'))
        if (-not $failed.StartsWith($receiptRoot + '\', [StringComparison]::OrdinalIgnoreCase) -or (Test-Path -LiteralPath $failed)) { throw 'Unsafe failed-template retention path' }
        Move-Item -LiteralPath $target -Destination $failed
    }
    Move-Item -LiteralPath $previous -Destination $target
    $restoredFiles = Confirm-Manifest $target -AllowLegacyLock
    $receipt.status = 'rolled_back'
    $receipt['restored_files_verified'] = $restoredFiles
    $receipt | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $receiptPath -Encoding UTF8
    throw
}
