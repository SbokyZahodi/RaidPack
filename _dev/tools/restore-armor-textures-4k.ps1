<#
.SYNOPSIS
Restores the 4K armor texture atlases archived by downscale-armor-textures.py.

.DESCRIPTION
Reads manifest.json from the backup directory, verifies every SHA-256, copies
the originals back into the content module and verifies the result. Minecraft
must be closed while the mod jar is replaced afterwards.

.PARAMETER BackupDir
Directory created by --backup-dir, for example
_dev/backups/armor-textures-4k-20261111T123456Z.

.PARAMETER VerifyOnly
Only check the archive against its manifest; do not copy anything.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$BackupDir,

    [switch]$VerifyOnly
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$backupRoot = [IO.Path]::GetFullPath($BackupDir)
$manifestPath = Join-Path $backupRoot 'manifest.json'

if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw "Backup manifest not found: $manifestPath"
}

$manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
$files = @($manifest.files)
if ($files.Count -eq 0) {
    throw "Backup manifest contains no files: $manifestPath"
}

$restored = 0
foreach ($entry in $files) {
    $relative = [string]$entry.path
    $source = Join-Path $backupRoot (Join-Path 'files' $relative)
    $destination = Join-Path $repoRoot $relative
    if (-not (Test-Path -LiteralPath $source -PathType Leaf)) {
        throw "Backup file is missing: $source"
    }
    $sourceHash = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash
    if ($sourceHash -ne ([string]$entry.sha256).ToUpperInvariant()) {
        throw "Backup file is corrupted: $source"
    }
    if ($VerifyOnly) {
        continue
    }
    $parent = Split-Path -Parent $destination
    if (-not (Test-Path -LiteralPath $parent -PathType Container)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    Copy-Item -LiteralPath $source -Destination $destination -Force
    $destinationHash = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash
    if ($destinationHash -ne $sourceHash) {
        throw "Restored file differs from the backup: $destination"
    }
    $restored++
}

if ($VerifyOnly) {
    Write-Host ("Verified {0} archived armor atlases in {1}" -f $files.Count, $backupRoot)
} else {
    Write-Host ("Restored {0} armor atlases from {1}" -f $restored, $backupRoot)
}
