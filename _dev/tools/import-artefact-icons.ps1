#Requires -Version 5.1
<#
.SYNOPSIS
  Applies the verified StalCraft artefact icon pack to Project Y.
.DESCRIPTION
  The inventory icons of the artefacts used to be imported from the reference
  client with a provisional mapping (numeric .mic id -> artefact id, assigned
  by anomaly group in sorted order). That mapping was never verified and turned
  out to be shifted: the icon of one artefact showed the artwork of another.

  This script applies the verified icon pack instead: every artefact id points
  at the icon that actually depicts it. Icons are copied to
  mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/artefact/<id>.png
  and the artefact item models are switched to flat icons
  (minecraft:item/generated -> examplemod:item/artefact/<id>), so the pack is
  what the player sees in the inventory, the creative tab, the trader and the PDA.

  The world keeps the 3D geometry: models/item/artefacts/<id>.json (forge:obj,
  written by bake-artefact-obj.py) is baked as an additional model and selected
  by com.example.examplemod.client.ArtefactModels for every display context
  except the GUI. This script does not touch those files.

.PARAMETER SourceDir
  Folder with the verified icon pack. Default: _dev/assets-source/artefact-icons.
.PARAMETER ModelOnly
  Only copy the icons, do not rewrite the item model JSON files.
#>
param(
    [string]$SourceDir = '',
    [switch]$ModelOnly
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
if (-not $SourceDir) {
    $SourceDir = Join-Path $repoRoot '_dev\assets-source\artefact-icons'
}
$contentRoot = Join-Path $repoRoot 'mods\05-project-y-content\src\main\resources\assets\examplemod'
$iconDst = Join-Path $contentRoot 'textures\item\artefact'
$modelDst = Join-Path $contentRoot 'models\item'

if (-not (Test-Path -LiteralPath $SourceDir -PathType Container)) {
    Write-Error ("Icon pack not found: " + $SourceDir)
    exit 1
}

# Verified icon mapping: artefact id -> icon file inside the pack.
# Icons named in Russian follow the artefact names of the reference client
# (see ArtefactCatalog / the artefact model table in bake-artefact-obj.py).
# Four artefacts have no named icon in the pack and use the numeric ids of the
# reference client: 11153/11154 close the Kissel group (sliznyak, studen),
# 11200 is the Puh group icon (koluchka), and "Частотный кристалл" matches the
# shape and palette of the crystal model (kristal).
$Map = [ordered]@{
    'batareyka' = 'Батарейка.png'
    'bengal' = 'Бенгальский огонь.png'
    'moonlight' = 'Лунный свет.png'
    'snejinka' = 'Снежинка.png'
    'vspyshka_electra' = 'Вспышка.png'
    'kaplya' = 'Капля.png'
    'mamybusi' = 'Мамины бусы.png'
    'ogneny_shar' = 'Огненный шар.png'
    'plamya' = 'Пламя.png'
    'solnce' = 'Солнце.png'
    'vslezy' = 'Волчьи слёзы.png'
    'dusha' = 'Душа.png'
    'gnilec' = 'Болотный гнилец.png'
    'jelch_kamnya' = 'Желчь камня.png'
    'krov_kamnya' = 'Кровь камня.png'
    'lomot_masa' = 'Ломоть мяса.png'
    'prujina' = 'Пружина.png'
    'plenka' = 'Плёнка.png'
    'puzir' = 'Пузырь.png'
    'sliz' = 'Кисель.png'
    'sliznyak' = '11153.png'
    'slyda' = 'Слюда.png'
    'studen' = '11154.png'
    'svetlyak' = 'Светляк.png'
    'ulitka' = 'Улитка.png'
    'koluchka' = '11200.png'
    'kametsvet' = 'Каменный цветок.png'
    'meduza' = 'Медуза.png'
    'night_star' = 'Ночная звезда.png'
    'goldfish' = 'Золотая рыбка.png'
    'gravi' = 'Грави.png'
    'vivert' = 'Выверт.png'
    'yantar' = 'Янтарь.png'
    'kristal' = 'Частотный кристалл.png'
}

$missing = @()
foreach ($id in $Map.Keys) {
    $src = Join-Path $SourceDir $Map[$id]
    if (-not (Test-Path -LiteralPath $src -PathType Leaf)) {
        $missing += $id + ' -> ' + $Map[$id]
    }
}
if ($missing.Count -gt 0) {
    Write-Error ("Missing icon files in pack: " + ($missing -join ', '))
    exit 1
}

if (-not (Test-Path -LiteralPath $iconDst -PathType Container)) {
    New-Item -ItemType Directory -Path $iconDst | Out-Null
}

foreach ($id in $Map.Keys) {
    Copy-Item -LiteralPath (Join-Path $SourceDir $Map[$id]) -Destination (Join-Path $iconDst ($id + '.png')) -Force
}

Write-Output ("Applied " + $Map.Count + " artefact icons to " + $iconDst)

if (-not $ModelOnly) {
    foreach ($id in $Map.Keys) {
        $modelPath = Join-Path $modelDst ('artefact_' + $id + '.json')
        $text = @"
{
  "parent": "minecraft:item/generated",
  "textures": {
    "layer0": "examplemod:item/artefact/$id"
  }
}
"@
        [System.IO.File]::WriteAllText($modelPath, ($text -replace "`r`n", "`n"), (New-Object System.Text.UTF8Encoding($false)))
    }
    Write-Output ("Rewrote " + $Map.Count + " artefact item models to flat icons")
}

$unused = Get-ChildItem -LiteralPath $SourceDir -File -Filter *.png |
    Where-Object { $Map.Values -notcontains $_.Name } |
    ForEach-Object { $_.Name }
if ($unused) {
    Write-Output ("Icons of the pack without an artefact yet (" + $unused.Count + "):")
    $unused | ForEach-Object { Write-Output ("  " + $_) }
}
