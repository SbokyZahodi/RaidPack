param(
    [string]$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path,
    [string]$OutputZip = (Join-Path $ProjectRoot '_dev\modpack\overrides\tacz\00_project_y_ammo_boxes.zip')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$sourceDir = Join-Path $ProjectRoot '_dev\assets-source\tacz-ammo'
$tempRoot = Join-Path $env:TEMP ('project-y-tacz-ammo-' + [Guid]::NewGuid().ToString('N'))
$packRoot = Join-Path $tempRoot 'pack'
$slotDir = Join-Path $packRoot 'assets\tacz\textures\ammo\slot'
$outputDir = Split-Path -Parent $OutputZip

New-Item -ItemType Directory -Force -Path $slotDir, $outputDir | Out-Null

$meta = @'
{
  "namespace": "tacz"
}
'@
Set-Content -LiteralPath (Join-Path $packRoot 'gunpack.meta.json') -Value $meta -Encoding utf8

$families = @{
    compact = 'compact_box.png'
    shotgun = 'shotgun_box.png'
    handgun = 'heavy_box.png'
    rifle   = 'heavy_box.png'
    sniper  = 'heavy_box.png'
    grenade = 'grenade_40mm.png'
    rpg     = 'rpg_rocket.png'
}

$items = @(
    @{ Id = '12g';        Family = 'shotgun' }
    @{ Id = '20x82';      Family = 'handgun' }
    @{ Id = '22wmr';      Family = 'compact' }
    @{ Id = '30_06';      Family = 'rifle' }
    @{ Id = '308';        Family = 'rifle' }
    @{ Id = '338';        Family = 'sniper' }
    @{ Id = '357mag';     Family = 'handgun' }
    @{ Id = '40mm';       Family = 'grenade' }
    @{ Id = '45acp';      Family = 'compact' }
    @{ Id = '45_70';      Family = 'rifle' }
    @{ Id = '46x30';      Family = 'compact' }
    @{ Id = '500mag';     Family = 'handgun' }
    @{ Id = '50ae';       Family = 'handgun' }
    @{ Id = '50bmg';      Family = 'sniper' }
    @{ Id = '545x39';     Family = 'compact' }
    @{ Id = '556x45';     Family = 'compact' }
    @{ Id = '57x28';      Family = 'compact' }
    @{ Id = '58x42';      Family = 'compact' }
    @{ Id = '68x51fury';  Family = 'rifle' }
    @{ Id = '762x25';     Family = 'compact' }
    @{ Id = '762x39';     Family = 'rifle' }
    @{ Id = '762x54';     Family = 'rifle' }
    @{ Id = '792x57';     Family = 'rifle' }
    @{ Id = '9mm';        Family = 'compact' }
    @{ Id = 'rpg_rocket'; Family = 'rpg' }
)

foreach ($item in $items) {
    $sourceName = $families[$item.Family]
    if (-not $sourceName) {
        $sourceName = 'compact_box.png'
    }

    $source = Join-Path $sourceDir $sourceName
    if (-not (Test-Path -LiteralPath $source)) { throw "Missing generated source image: $source" }

    $input = [Drawing.Bitmap]::new($source)
    $canvas = [Drawing.Bitmap]::new(256, 256, [Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $graphics = [Drawing.Graphics]::FromImage($canvas)
    $graphics.Clear([Drawing.Color]::Transparent)
    $graphics.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceOver
    $graphics.CompositingQuality = [Drawing.Drawing2D.CompositingQuality]::HighQuality
    $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $graphics.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $graphics.DrawImage($input, 0, 0, 256, 256)

    $output = Join-Path $slotDir ($item.Id + '.png')
    $canvas.Save($output, [Drawing.Imaging.ImageFormat]::Png)
    $graphics.Dispose(); $canvas.Dispose(); $input.Dispose()
}

if (Test-Path -LiteralPath $OutputZip) { Remove-Item -LiteralPath $OutputZip -Force }
Add-Type -AssemblyName System.IO.Compression
$zipStream = [IO.File]::Create($OutputZip)
$archive = [IO.Compression.ZipArchive]::new($zipStream, [IO.Compression.ZipArchiveMode]::Create)
try {
    Get-ChildItem -LiteralPath $packRoot -Recurse -File | ForEach-Object {
        $relative = $_.FullName.Substring($packRoot.Length).TrimStart([char]0x5c, [char]0x2f) -replace '\\', '/'
        $entry = $archive.CreateEntry($relative, [IO.Compression.CompressionLevel]::Optimal)
        $inputStream = [IO.File]::OpenRead($_.FullName)
        $outputStream = $entry.Open()
        try { $inputStream.CopyTo($outputStream) }
        finally { $outputStream.Dispose(); $inputStream.Dispose() }
    }
}
finally {
    $archive.Dispose()
    $zipStream.Dispose()
}
Remove-Item -LiteralPath $tempRoot -Recurse -Force
Write-Output "Created $OutputZip"
