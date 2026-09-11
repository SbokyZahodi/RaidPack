#Requires -Version 5.1
<#
.SYNOPSIS
  Converts StalCraft reference textures (.mic) to PNG and prints an audit.
.DESCRIPTION
  The .mic format of the reference client is a PNG with the 8-byte signature
  replaced. The script swaps the first 8 bytes for the PNG magic, writes .png
  files preserving relative paths, and prints: path, size, W x H (from IHDR).
  Shaders (.f), containers (.ol) and models (.mcsa/.mcmtl/.anm) are NOT
  converted - they need separate inspectors.
.PARAMETER SourceDir
  Directory with .mic files (recursive).
.PARAMETER TargetDir
  Directory for .png results (subdirectory structure is preserved).
.PARAMETER Force
  Overwrite existing .png files.
#>
param(
    [Parameter(Mandatory = $true)][string]$SourceDir,
    [Parameter(Mandatory = $true)][string]$TargetDir,
    [switch]$Force
)

$ErrorActionPreference = 'Stop'

if (-not (Test-Path -LiteralPath $SourceDir -PathType Container)) {
    Write-Error ("SourceDir not found: " + $SourceDir)
    exit 1
}
if (-not (Test-Path -LiteralPath $TargetDir -PathType Container)) {
    New-Item -ItemType Directory -Path $TargetDir | Out-Null
}

$pngMagic = [byte[]](0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
$files = Get-ChildItem -LiteralPath $SourceDir -Recurse -Filter '*.mic' -File

$converted = 0
$skipped = 0
$failed = 0

foreach ($file in $files) {
    $relative = $file.FullName.Substring($SourceDir.Length).TrimStart('\', '/')
    $outRelative = [IO.Path]::ChangeExtension($relative, '.png')
    $outPath = Join-Path $TargetDir $outRelative
    if ((Test-Path -LiteralPath $outPath) -and (-not $Force)) {
        $skipped++
        continue
    }
    try {
        $bytes = [IO.File]::ReadAllBytes($file.FullName)
        if ($bytes.Length -lt 33) {
            throw 'file shorter than PNG header (33 bytes)'
        }
        [Array]::Copy($pngMagic, 0, $bytes, 0, 8)
        $outDir = Split-Path -Parent $outPath
        if (-not (Test-Path -LiteralPath $outDir -PathType Container)) {
            New-Item -ItemType Directory -Path $outDir | Out-Null
        }
        [IO.File]::WriteAllBytes($outPath, $bytes)
        $ihdr = [Text.Encoding]::ASCII.GetString($bytes, 12, 4)
        if ($ihdr -ne 'IHDR') {
            throw ("missing IHDR chunk, got '" + $ihdr + "', maybe not a PNG")
        }
        $w = ($bytes[16] * 16777216) + ($bytes[17] * 65536) + ($bytes[18] * 256) + $bytes[19]
        $h = ($bytes[20] * 16777216) + ($bytes[21] * 65536) + ($bytes[22] * 256) + $bytes[23]
        $kb = [Math]::Round($file.Length / 1024.0, 1)
        $tab = [char]9
        Write-Output ("OK" + $tab + $outRelative + $tab + $kb + "KB" + $tab + $w + "x" + $h)
        $converted++
    }
    catch {
        $tab = [char]9
        Write-Output ("FAIL" + $tab + $relative + $tab + $_.Exception.Message)
        $failed++
    }
}

$tab = [char]9
Write-Output ("SUMMARY" + $tab + "converted=" + $converted + $tab + "skipped=" + $skipped + $tab + "failed=" + $failed + $tab + "total=" + $files.Count)
