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
    compact = @{ Source = 'compact_box.png'; Points = @(@(68, 151), @(225, 126), @(226, 190), @(67, 218)) }
    shotgun = @{ Source = 'shotgun_box.png'; Points = @(@(67, 154), @(220, 154), @(219, 207), @(64, 205)) }
    handgun = @{ Source = 'heavy_box.png'; Points = @(@(65, 152), @(222, 151), @(219, 205), @(64, 205)) }
    rifle   = @{ Source = 'heavy_box.png'; Points = @(@(68, 151), @(225, 126), @(226, 190), @(67, 218)) }
    sniper  = @{ Source = 'heavy_box.png'; Points = @(@(65, 152), @(222, 151), @(219, 205), @(64, 205)) }
    grenade = @{ Source = 'grenade_40mm.png'; Points = @(@(83, 153), @(218, 145), @(216, 192), @(82, 200)) }
    rpg = @{ Source = 'rpg_rocket.png'; Points = @(@(76, 156), @(220, 150), @(218, 194), @(75, 201)) }
}

$palette = @{
    green  = '#6D7B4B'
    orange = '#A66A2D'
    red    = '#7E4246'
    blue   = '#536E7E'
    yellow = '#A18C35'
    violet = '#62546E'
    gray   = '#77776D'
    olive  = '#56644C'
}

$items = @(
    @{ Id = '12g';        Label = '12 GA';    Family = 'shotgun'; Fill = 'orange'; Ink = '#1D1815' }
    @{ Id = '20x82';      Label = '20x82';    Family = 'handgun'; Fill = 'red';    Ink = '#F1E3C3' }
    @{ Id = '22wmr';      Label = '.22 WMR';  Family = 'compact'; Fill = 'green';  Ink = '#F0E7CC' }
    @{ Id = '30_06';      Label = '.30-06';   Family = 'rifle';   Fill = 'orange'; Ink = '#201B17' }
    @{ Id = '308';        Label = '.308';     Family = 'rifle';   Fill = 'gray';   Ink = '#1B1B18' }
    @{ Id = '338';        Label = '.338';     Family = 'sniper';  Fill = 'blue';   Ink = '#F2EBD7' }
    @{ Id = '357mag';     Label = '.357 MAG'; Family = 'handgun'; Fill = 'violet'; Ink = '#F2EBD7' }
    @{ Id = '40mm';       Label = '40 MM';    Family = 'grenade'; Fill = 'olive';  Ink = '#F2EBD7' }
    @{ Id = '45acp';      Label = '.45 ACP';  Family = 'compact'; Fill = 'violet'; Ink = '#F2EBD7' }
    @{ Id = '45_70';      Label = '.45-70';   Family = 'rifle';   Fill = 'yellow'; Ink = '#201B17' }
    @{ Id = '46x30';      Label = '4.6x30';   Family = 'compact'; Fill = 'blue';   Ink = '#F2EBD7' }
    @{ Id = '500mag';     Label = '.500 MAG'; Family = 'handgun'; Fill = 'yellow'; Ink = '#201B17' }
    @{ Id = '50ae';       Label = '.50 AE';   Family = 'handgun'; Fill = 'red';    Ink = '#F2EBD7' }
    @{ Id = '50bmg';      Label = '.50 BMG';  Family = 'sniper';  Fill = 'blue';   Ink = '#F2EBD7' }
    @{ Id = '545x39';     Label = '5.45x39';  Family = 'compact'; Fill = 'orange'; Ink = '#201B17' }
    @{ Id = '556x45';     Label = '5.56x45';  Family = 'compact'; Fill = 'blue';   Ink = '#F2EBD7' }
    @{ Id = '57x28';      Label = '5.7x28';   Family = 'compact'; Fill = 'yellow'; Ink = '#201B17' }
    @{ Id = '58x42';      Label = '5.8x42';   Family = 'compact'; Fill = 'green';  Ink = '#F2EBD7' }
    @{ Id = '68x51fury';  Label = '6.8x51';   Family = 'rifle';   Fill = 'red';    Ink = '#F2EBD7' }
    @{ Id = '762x25';     Label = '7.62x25';  Family = 'compact'; Fill = 'green';  Ink = '#F2EBD7' }
    @{ Id = '762x39';     Label = '7.62x39';  Family = 'rifle';   Fill = 'green';  Ink = '#F2EBD7' }
    @{ Id = '762x54';     Label = '7.62x54';  Family = 'rifle';   Fill = 'red';    Ink = '#F2EBD7' }
    @{ Id = '792x57';     Label = '7.92x57';  Family = 'rifle';   Fill = 'gray';   Ink = '#1B1B18' }
    @{ Id = '9mm';        Label = '9x19';     Family = 'compact'; Fill = 'green';  Ink = '#F2EBD7' }
    @{ Id = 'rpg_rocket'; Label = 'RPG-7';    Family = 'rpg';     Fill = 'olive';  Ink = '#F2EBD7' }
)

function Get-PointArray([object[]]$points) {
    return [Drawing.Point[]]@($points | ForEach-Object { [Drawing.Point]::new([int]$_.Item(0), [int]$_.Item(1)) })
}

function Get-Font([string]$label) {
    if ($label.Length -ge 8) { return [Drawing.Font]::new('Arial', 15, [Drawing.FontStyle]::Bold) }
    if ($label.Length -ge 6) { return [Drawing.Font]::new('Arial', 18, [Drawing.FontStyle]::Bold) }
    return [Drawing.Font]::new('Arial', 22, [Drawing.FontStyle]::Bold)
}

foreach ($item in $items) {
    $family = $families[$item.Family]
    if ($null -eq $family) {
        $family = @{ Source = 'compact_box.png'; Points = @(@(68, 151), @(225, 126), @(226, 190), @(67, 218)) }
    }

    $source = Join-Path $sourceDir $family.Source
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

    $points = Get-PointArray $family.Points
    $fill = [Drawing.ColorTranslator]::FromHtml($palette[$item.Fill])
    $ink = [Drawing.ColorTranslator]::FromHtml($item.Ink)
    $panel = [Drawing.Color]::FromArgb(238, $fill.R, $fill.G, $fill.B)
    $outline = [Drawing.Color]::FromArgb(230, 20, 18, 15)
    $graphics.FillPolygon([Drawing.SolidBrush]::new($panel), $points)
    $graphics.DrawPolygon([Drawing.Pen]::new($outline, 2), $points)

    $bounds = [Drawing.RectangleF]::new(76, 151, 142, 45)
    $smallFont = [Drawing.Font]::new('Arial', 7, [Drawing.FontStyle]::Bold)
    $mainFont = Get-Font $item.Label
    $tinyFont = [Drawing.Font]::new('Arial', 6, [Drawing.FontStyle]::Bold)
    $center = [Drawing.StringFormat]::new()
    $center.Alignment = [Drawing.StringAlignment]::Center
    $center.LineAlignment = [Drawing.StringAlignment]::Center
    $textBrush = [Drawing.SolidBrush]::new($ink)
    $graphics.DrawString('PROJECT Y', $smallFont, $textBrush, [Drawing.RectangleF]::new(80, 153, 134, 10), $center)
    $graphics.DrawString($item.Label, $mainFont, $textBrush, [Drawing.RectangleF]::new(79, 159, 136, 27), $center)
    $graphics.DrawString('REG', $tinyFont, $textBrush, [Drawing.RectangleF]::new(80, 185, 134, 9), $center)

    $output = Join-Path $slotDir ($item.Id + '.png')
    $canvas.Save($output, [Drawing.Imaging.ImageFormat]::Png)
    $tinyFont.Dispose(); $mainFont.Dispose(); $smallFont.Dispose(); $textBrush.Dispose(); $center.Dispose(); $graphics.Dispose(); $canvas.Dispose(); $input.Dispose()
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
Write-Output "Created $OutputZip"
