#Requires -Version 5.1
<#
.SYNOPSIS
  Re-imports StalCraft reference artefacts into Project Y.
.DESCRIPTION
  Uses sc-file (pip install sc-file) to convert proprietary formats:
    .mcsa -> .obj (3D reference, kept outside the jar)
    .ol   -> .dds  (3D reference, kept outside the jar)
  The inventory icons are NOT imported here: they come from the verified icon
  pack in _dev/assets-source/artefact-icons and are applied by
  _dev/tools/import-artefact-icons.ps1. The old numeric-id mapping of this
  script was provisional and assigned icons by anomaly group without checking
  the images, which shifted them.
.PARAMETER ReferenceDir
  Root of the unpacked reference client, e.g. "$env:USERPROFILE\Downloads\stalcraft_pre (1)".
.PARAMETER Force
  Overwrite existing outputs.
#>
param(
    [string]$ReferenceDir = "$env:USERPROFILE\Downloads\stalcraft_pre (1)",
    [switch]$Force
)

$ErrorActionPreference = 'Stop'

$modelsDir = Join-Path $ReferenceDir 'stalcraft\modassets\assets\stalker\models\artefacts'
foreach ($dir in @($modelsDir)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        Write-Error ("Reference dir not found: " + $dir)
        exit 1
    }
}

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$stage = Join-Path ([IO.Path]::GetTempPath()) 'projecty-artefacts'
$refOut = Join-Path $repoRoot '_dev\assets-source\artefacts'
foreach ($dir in @($stage, $refOut)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        New-Item -ItemType Directory -Path $dir | Out-Null
    }
}

$conflict = 'skip'
if ($Force) { $conflict = 'replace' }

& py -3 -m scfile convert $modelsDir -O (Join-Path $stage 'models') -F obj -I mcsa -I ol --on-conflict $conflict
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# 3D reference (OBJ/DDS) stays outside the jar for future forge:obj work.
Copy-Item -LiteralPath (Join-Path $stage 'models\artefacts') -Destination (Join-Path $refOut 'scfile-obj-dds') -Recurse -Force

Write-Output ("3D reference (OBJ/DDS) staged at " + (Join-Path $refOut 'scfile-obj-dds'))
Write-Output ("Icons are applied separately by _dev\tools\import-artefact-icons.ps1")
