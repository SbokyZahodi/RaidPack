param(
    [string]$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path,
    [string]$OutputZip = (Join-Path $ProjectRoot '_dev\modpack\overrides\tacz\02_project_y_extended_mags.zip')
)

$ErrorActionPreference = 'Stop'
$builder = Join-Path $ProjectRoot '_dev\assets-source\tacz-extended-mags\build.py'
& py -3 $builder --output-zip $OutputZip
if ($LASTEXITCODE -ne 0) { throw "Extended mag icon build failed (exit $LASTEXITCODE)." }
