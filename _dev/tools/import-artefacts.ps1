#Requires -Version 5.1
<#
.SYNOPSIS
  Re-imports StalCraft reference artefacts into Project Y.
.DESCRIPTION
  Uses sc-file (pip install sc-file) to convert proprietary formats:
    .mcsa -> .obj (3D reference, kept outside the jar)
    .ol   -> .dds  (3D reference, kept outside the jar)
    .mic  -> .png  (inventory icons, copied into 05-content with mapping)
  Icon-to-artefact mapping is provisional: reference .t configs are encrypted,
  so numeric icon ids are assigned by anomaly group in sorted order (see $Map).
  Swapping an icon later is just replacing one PNG in textures/item/artefact/.
.PARAMETER ReferenceDir
  Root of the unpacked reference client, e.g. 'C:\Users\sboky\Downloads\stalcraft_pre (1)'.
.PARAMETER Force
  Overwrite existing outputs.
#>
param(
    [string]$ReferenceDir = 'C:\Users\sboky\Downloads\stalcraft_pre (1)',
    [switch]$Force
)

$ErrorActionPreference = 'Stop'

$modelsDir = Join-Path $ReferenceDir 'stalcraft\modassets\assets\stalker\models\artefacts'
$iconsDir = Join-Path $ReferenceDir 'stalcraft\modassets\assets\stalker\textures\items\artefacts'
foreach ($dir in @($modelsDir, $iconsDir)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        Write-Error ("Reference dir not found: " + $dir)
        exit 1
    }
}

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$stage = Join-Path ([IO.Path]::GetTempPath()) 'projecty-artefacts'
$refOut = Join-Path $repoRoot '_dev\assets-source\artefacts'
$iconDst = Join-Path $repoRoot 'mods\05-project-y-content\src\main\resources\assets\examplemod\textures\item\artefact'
foreach ($dir in @($stage, $refOut, $iconDst)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        New-Item -ItemType Directory -Path $dir | Out-Null
    }
}

$conflict = 'skip'
if ($Force) { $conflict = 'replace' }

& py -3 -m scfile convert $modelsDir -O (Join-Path $stage 'models') -F obj -I mcsa -I ol --on-conflict $conflict
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& py -3 -m scfile convert $iconsDir -O (Join-Path $stage 'icons') -I mic --on-conflict $conflict
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# 3D reference (OBJ/DDS) stays outside the jar for future forge:obj work.
Copy-Item -LiteralPath (Join-Path $stage 'models\artefacts') -Destination (Join-Path $refOut 'scfile-obj-dds') -Recurse -Force

# Provisional icon mapping: numeric .mic id -> artefact registry id (see ArtefactContent.java).
$Map = @{
    '11000' = 'batareyka'; '11001' = 'bengal'; '11002' = 'moonlight'; '11003' = 'snejinka'; '11004' = 'vspyshka_electra';
    '11050' = 'kaplya'; '11051' = 'mamybusi'; '11052' = 'ogneny_shar'; '11053' = 'plamya'; '11054' = 'solnce'; '11055' = 'vslezy';
    '11100' = 'dusha'; '11101' = 'gnilec'; '11102' = 'jelch_kamnya'; '11103' = 'krov_kamnya'; '11104' = 'lomot_masa'; '11105' = 'prujina';
    '11150' = 'plenka'; '11151' = 'puzir'; '11152' = 'sliz'; '11153' = 'sliznyak'; '11154' = 'slyda'; '11155' = 'studen'; '11156' = 'svetlyak'; '11157' = 'ulitka';
    '11200' = 'koluchka';
    '11250' = 'kametsvet'; '11251' = 'meduza'; '11252' = 'night_star';
    '11300' = 'goldfish'; '11301' = 'gravi'; '11302' = 'vivert'; '11303' = 'yantar'; '11304' = 'kristal'
}
$iconStage = Join-Path $stage 'icons\artefacts'
foreach ($id in $Map.Keys) {
    Copy-Item -LiteralPath (Join-Path $iconStage ($id + '.png')) -Destination (Join-Path $iconDst ($Map[$id] + '.png')) -Force
}
Write-Output ("Imported " + $Map.Count + " artefact icons to " + $iconDst)
Write-Output ("3D reference (OBJ/DDS) staged at " + (Join-Path $refOut 'scfile-obj-dds'))
