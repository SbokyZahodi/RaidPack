[CmdletBinding()]
param(
    [string[]]$Catalogs = @(
        '../map-adapt/scientist_hub_catalog.json',
        '../map-adapt/stalker_hub_catalog.json'
    )
)
$ErrorActionPreference = 'Stop'
$local = Join-Path $PSScriptRoot '.local'
$distribution = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'distribution.json') -Raw | ConvertFrom-Json
$setup = Get-Content -LiteralPath (Join-Path $local 'setup.json') -Raw | ConvertFrom-Json
$java = Join-Path $local ('java/' + $distribution.java.directory + '/bin/java.exe')
$jar = Join-Path $local $distribution.bluemap.file
$running = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -eq 'java.exe' -and $_.CommandLine -like ('*' + $distribution.bluemap.file + '*')
}
if ($running) { throw 'Stop the existing BlueMap process before rendering faction hubs.' }
$utf8 = New-Object System.Text.UTF8Encoding($false)
$paths = @()
foreach ($catalog in $Catalogs) {
    $hub = Get-Content -LiteralPath (Join-Path $PSScriptRoot $catalog) -Raw -Encoding UTF8 | ConvertFrom-Json
    $mapId = 'hub_' + $hub.id
    $bounds = $hub.bounds
    $config = [ordered]@{
        world = $setup.world
        dimension = 'minecraft:overworld'
        name = ('Project Y - ' + $hub.id)
        'start-pos' = @{x = $hub.arrival.x; z = $hub.arrival.z}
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
        'render-mask' = @(@{type='box'; 'min-x'=$bounds.minX - 16; 'max-x'=$bounds.maxX + 16;
            'min-z'=$bounds.minZ - 16; 'max-z'=$bounds.maxZ + 16})
    }
    $path = Join-Path $local ('config/maps/' + $mapId + '.conf')
    [IO.File]::WriteAllText($path, ($config | ConvertTo-Json -Depth 12), $utf8)
    $paths += @{path=$path; config=$config; id=$mapId}
}
Push-Location $local
try {
    & $java '-Xmx4G' '-jar' $jar '-c' 'config' '-v' '1.20.1' '-n' $setup.mods '-m' (($paths | ForEach-Object {$_.id}) -join ',') '-r' '-f' '-g' '-s'
    if ($LASTEXITCODE -ne 0) { throw "BlueMap faction hub render failed: $LASTEXITCODE" }
} finally {
    Pop-Location
    # Offline world edits invalidate light caches. Approximate light is for this render only.
    foreach ($entry in $paths) {
        $entry.config['ignore-missing-light-data'] = $false
        [IO.File]::WriteAllText($entry.path, ($entry.config | ConvertTo-Json -Depth 12), $utf8)
    }
}
Write-Host 'Faction hub meshes generated; approximate offline lighting. No game or web server was launched.'
