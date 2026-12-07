param(
    [string]$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path,
    [string]$OutputZip = (Join-Path $ProjectRoot '_dev\modpack\overrides\tacz\00_project_y_ammo_boxes.zip')
)

$ErrorActionPreference = 'Stop'
$builder = Join-Path $ProjectRoot '_dev\assets-source\tacz-ammo\build.py'
& py -3 $builder --output-zip $OutputZip
if ($LASTEXITCODE -ne 0) { throw "Ammo icon build failed (exit $LASTEXITCODE)." }
