# Original code-native Pisklya geometry and deterministic material atlas.
# Run from any directory; writes only the detector's runtime model/texture assets.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$assets = Join-Path $root 'mods/05-project-y-content/src/main/resources/assets/examplemod'
$textureDir = Join-Path $assets 'textures/item'
[IO.Directory]::CreateDirectory($textureDir) | Out-Null
$utf8 = [Text.UTF8Encoding]::new($false)

# 4 x 4 material tiles. All UVs stay inside their own tile to avoid mip bleed.
$palette = @(
    @(81,91,65), @(28,32,31), @(122,131,132), @(160,130,70),
    @(91,50,19), @(255,178,43), @(209,197,150), @(62,70,51),
    @(11,15,15), @(80,88,86), @(194,155,58), @(67,77,55),
    @(50,58,56), @(189,132,43), @(36,42,38), @(104,69,42)
)
$bitmap = [Drawing.Bitmap]::new(256,256)
$random = [Random]::new(7319)
for ($tile=0; $tile -lt 16; $tile++) {
    $ox = ($tile % 4) * 64; $oy = [Math]::Floor($tile / 4) * 64
    for ($y=0; $y -lt 64; $y++) {
        for ($x=0; $x -lt 64; $x++) {
            $noise = $random.Next(-5,6)
            if ($tile -eq 5) { $noise += [int](18 * (1 - [Math]::Sqrt([Math]::Pow(($x-31.5)/45,2) + [Math]::Pow(($y-31.5)/45,2)))) }
            if ($tile -eq 12 -and (($x % 8) -lt 3 -or ($y % 8) -lt 3)) { $noise -= 25 }
            if ($tile -eq 14 -and ($y % 12) -lt 3) { $noise -= 10 }
            if ($tile -eq 10 -and (($x+$y) % 24) -lt 10) { $noise -= 100 }
            $rgb = foreach ($channel in $palette[$tile]) { [Math]::Clamp($channel + $noise,0,255) }
            $bitmap.SetPixel($ox+$x,$oy+$y,[Drawing.Color]::FromArgb(255,$rgb[0],$rgb[1],$rgb[2]))
        }
    }
}
$graphics = [Drawing.Graphics]::FromImage($bitmap)
$scratchPen = [Drawing.Pen]::new([Drawing.Color]::FromArgb(95,163,166,140),1)
foreach ($tile in @(0,2,3,11)) {
    $ox = ($tile % 4) * 64; $oy = [int][Math]::Floor($tile / 4) * 64
    for ($i=0; $i -lt 10; $i++) {
        $x = $random.Next(5,50); $y = $random.Next(5,58)
        $graphics.DrawLine($scratchPen,$ox+$x,$oy+$y,$ox+$x+$random.Next(3,9),$oy+$y)
    }
}
$font = [Drawing.Font]::new('Segoe UI',9,[Drawing.FontStyle]::Bold,[Drawing.GraphicsUnit]::Pixel)
$smallFont = [Drawing.Font]::new('Segoe UI',7,[Drawing.FontStyle]::Regular,[Drawing.GraphicsUnit]::Pixel)
$ink = [Drawing.SolidBrush]::new([Drawing.Color]::FromArgb(221,203,151))
$graphics.TextRenderingHint = [Drawing.Text.TextRenderingHint]::SingleBitPerPixelGridFit
$graphics.DrawString('ПИСКЛЯ',$font,$ink,195,83)
$graphics.DrawString('П-01 / 32м',$smallFont,$ink,195,98)
$graphics.DrawLine($scratchPen,196,78,250,78)
$graphics.DrawLine($scratchPen,196,112,250,112)
$graphics.Dispose(); $scratchPen.Dispose(); $font.Dispose(); $smallFont.Dispose(); $ink.Dispose()
$bitmap.Save((Join-Path $textureDir 'detector_pisklya.png'),[Drawing.Imaging.ImageFormat]::Png)
$bitmap.Dispose()

$elements = [Collections.Generic.List[object]]::new()
function Add-Part([string]$name, [double[]]$from, [double[]]$to, [int]$tile, [bool]$lamp=$false) {
    $u = ($tile % 4)*4; $v = [Math]::Floor($tile / 4)*4
    $faces = [ordered]@{}
    foreach ($face in @('north','south','east','west','up','down')) {
        $faces[$face] = [ordered]@{ uv=@(($u+0.125),($v+0.125),($u+3.875),($v+3.875)); texture='#atlas' }
    }
    $part = [ordered]@{ name=$name; from=$from; to=$to; faces=$faces }
    if ($lamp) { $part.shade = $false }
    $elements.Add($part)
}

Add-Part 'Olive cast housing' @(4.85,2.25,6) @(11.15,12.2,9) 0
Add-Part 'Lower bevel' @(5.2,1.95,6.25) @(10.8,2.25,8.75) 0
Add-Part 'Upper bevel' @(5.2,12.2,6.25) @(10.8,12.55,8.75) 0
Add-Part 'Rear service cover' @(5.3,2.8,5.8) @(10.7,11.7,6) 11
Add-Part 'Front recessed panel' @(5.25,2.8,9) @(10.75,11.85,9.12) 1
Add-Part 'Olive face plate' @(5.45,3,9.12) @(10.55,11.65,9.22) 0
foreach ($x in @(4.65,10.9)) {
    Add-Part 'Rubber bottom corner' @($x,1.85,5.85) @(($x+0.45),3.1,9.15) 1
    Add-Part 'Rubber upper corner' @($x,11.3,5.85) @(($x+0.45),12.6,9.15) 1
    for ($y=4; $y -lt 10; $y+=1.2) {
        Add-Part 'Side grip rib' @($x,$y,6.5) @(($x+0.45),($y+0.35),8.65) 14
    }
}
Add-Part 'Speaker steel surround' @(5.8,4.65,9.22) @(10.2,8.15,9.29) 2
Add-Part 'Recessed speaker mesh' @(6,4.85,9.29) @(10,7.95,9.33) 12
for ($y=5; $y -le 7.5; $y+=0.5) {
    Add-Part 'Dark speaker aperture' @(6.15,$y,9.33) @(9.85,($y+0.20),9.35) 8
}
Add-Part 'Speaker center brace' @(7.9,4.8,9.35) @(8.1,8,9.42) 2
Add-Part 'Name plate brass edge' @(5.8,3.25,9.22) @(10.2,4.25,9.30) 3
Add-Part 'Pisklya stencil plate' @(5.95,3.32,9.30) @(10.05,4.18,9.32) 7
foreach ($x in @(5.65,10.1)) {
    foreach ($y in @(3.02,11.12)) {
        Add-Part 'Recessed steel fastener' @($x,$y,9.22) @(($x+0.26),($y+0.26),9.32) 9
        Add-Part 'Fastener slot' @(($x+0.04),($y+0.11),9.32) @(($x+0.22),($y+0.15),9.335) 8
    }
}
# Stepped octagonal lamp: opaque amber lens in both states, only its lit faces emit.
Add-Part 'Lamp socket rubber seal' @(6.85,9.15,9.22) @(9.15,11.45,9.35) 1
Add-Part 'Lamp brass bezel' @(7,9.3,9.35) @(9,11.3,9.48) 3
Add-Part 'Lamp lens center' @(7.2,9.65,9.48) @(8.8,10.95,9.80) 4 $true
Add-Part 'Lamp lens lower bevel' @(7.45,9.4,9.48) @(8.55,9.65,9.73) 4 $true
Add-Part 'Lamp lens upper bevel' @(7.45,10.95,9.48) @(8.55,11.2,9.73) 4 $true
Add-Part 'Indicator caution stripe' @(6.65,8.6,9.22) @(9.35,8.78,9.24) 10
Add-Part 'Knob steel mounting' @(5.5,12.55,6.6) @(7,12.75,8.1) 2
Add-Part 'Knurled tuning knob' @(5.7,12.75,6.8) @(6.8,13.45,7.9) 14
Add-Part 'Knob marker' @(6.16,13.45,7.1) @(6.33,13.47,7.7) 6
Add-Part 'Antenna rubber boot' @(9.3,12.55,6.6) @(10.7,13,8) 1
Add-Part 'Antenna brass collar' @(9.55,13,6.85) @(10.45,13.35,7.75) 3
Add-Part 'Antenna lower section' @(9.76,13.35,7.06) @(10.24,14.65,7.54) 2
Add-Part 'Antenna upper section' @(9.85,14.65,7.15) @(10.15,16,7.45) 2
Add-Part 'Antenna protective cap' @(9.8,15.75,7.1) @(10.2,16.1,7.5) 1
Add-Part 'Rear belt clip upper mount' @(7,10.4,5.45) @(9,11.4,5.8) 2
Add-Part 'Rear belt clip spring' @(7.4,5.3,5.3) @(8.6,10.4,5.55) 2
Add-Part 'Rear belt clip return' @(7.4,5.1,5.55) @(8.6,5.55,5.85) 2
Add-Part 'Battery latch' @(7.1,2.35,5.6) @(8.9,2.75,5.8) 9

$display = [ordered]@{
    gui=@{ rotation=@(12,-22,0); translation=@(0,-0.4,0); scale=@(1.02,1.02,1.02) }
    ground=@{ rotation=@(0,0,0); translation=@(0,3,0); scale=@(0.5,0.5,0.5) }
    fixed=@{ rotation=@(0,180,0); translation=@(0,0,0); scale=@(0.8,0.8,0.8) }
    firstperson_righthand=@{ rotation=@(0,-20,-5); translation=@(0,2,0); scale=@(0.72,0.72,0.72) }
    firstperson_lefthand=@{ rotation=@(0,20,5); translation=@(0,2,0); scale=@(0.72,0.72,0.72) }
    thirdperson_righthand=@{ rotation=@(0,0,0); translation=@(0,1,0); scale=@(0.6,0.6,0.6) }
    thirdperson_lefthand=@{ rotation=@(0,0,0); translation=@(0,1,0); scale=@(0.6,0.6,0.6) }
}
$modelDir = Join-Path $assets 'models/item'
$chassis = [ordered]@{
    parent='minecraft:block/block'; credit='Project Y: Pisklya field detector; generate-model.ps1'
    textures=@{ particle='examplemod:item/detector_pisklya'; atlas='examplemod:item/detector_pisklya' }
    elements=$elements.ToArray(); display=$display
}
# Share one chassis parent; the item selector and lit variant never inherit each other's overrides.
[IO.File]::WriteAllText((Join-Path $modelDir 'detector_pisklya_body.json'),($chassis | ConvertTo-Json -Depth 20)+"`n",$utf8)
$selector = [ordered]@{
    parent='examplemod:item/detector_pisklya_body'
    overrides=@(@{ predicate=@{ 'examplemod:detector_contact'=1 }; model='examplemod:item/detector_pisklya_contact' })
}
[IO.File]::WriteAllText((Join-Path $modelDir 'detector_otklik.json'),($selector | ConvertTo-Json -Depth 20)+"`n",$utf8)
foreach ($part in $elements) {
    if ($part.name -like 'Lamp lens*') {
        foreach ($face in $part.faces.Values) {
            $face.uv = @(4.125,4.125,7.875,7.875)
            $face.forge_data = @{ block_light=15; sky_light=15; ambient_occlusion=$false }
        }
    }
}
$lit = [ordered]@{ parent='examplemod:item/detector_pisklya_body'; elements=$elements.ToArray() }
[IO.File]::WriteAllText((Join-Path $modelDir 'detector_pisklya_contact.json'),($lit | ConvertTo-Json -Depth 20)+"`n",$utf8)
Write-Output "Pisklya: $($elements.Count) parts, 256x256 atlas, unlit/contact models generated."
