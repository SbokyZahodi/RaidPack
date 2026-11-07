[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$local = Join-Path $PSScriptRoot '.local'
$distribution = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'distribution.json') -Raw | ConvertFrom-Json
$setup = Get-Content -LiteralPath (Join-Path $local 'setup.json') -Raw | ConvertFrom-Json
$running = Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -like ('*' + $distribution.bluemap.file + '*') }
if ($running) { throw 'Stop the existing BlueMap service before rendering Kishka.' }
$config = [ordered]@{
    world = $setup.world
    dimension = 'minecraft:overworld'
    name = 'Kishka zony'
    'start-pos' = @{x=-3000;z=3650}
    'sky-color' = '#7dabff'
    'void-color' = '#22252b'
    'sky-light' = 1
    'ambient-light' = 0.15
    'remove-caves-below-y' = -10000
    'min-inhabited-time' = 0
    'render-edges' = $false
    'enable-perspective-view' = $true
    'enable-flat-view' = $true
    'enable-free-flight-view' = $true
    'enable-hires' = $true
    storage = 'file'
    'ignore-missing-light-data' = $true
    'render-mask' = @(@{type='box';'min-x'=-3550;'max-x'=-2510;'min-z'=3110;'max-z'=4130})
}
$utf8 = New-Object System.Text.UTF8Encoding($false)
$path = Join-Path $local 'config/maps/kishka.conf'
[IO.File]::WriteAllText($path, ($config | ConvertTo-Json -Depth 12), $utf8)
$java = Join-Path $local ('java/' + $distribution.java.directory + '/bin/java.exe')
$jar = Join-Path $local $distribution.bluemap.file
Push-Location $local
try {
    & $java '-Xmx4G' '-jar' $jar '-c' 'config' '-v' '1.20.1' '-n' $setup.mods '-m' 'kishka' '-r' '-f' '-g' '-s'
    if ($LASTEXITCODE -ne 0) { throw "BlueMap Kishka render failed: $LASTEXITCODE" }
} finally {
    Pop-Location
    $config['ignore-missing-light-data'] = $false
    [IO.File]::WriteAllText($path, ($config | ConvertTo-Json -Depth 12), $utf8)
}
Write-Host 'Kishka meshes generated with approximate offline lighting. No game was launched.'
