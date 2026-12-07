param([ValidateSet('armor', 'nvg', 'primary_weapon', 'secondary_weapon', 'artefact_container')][string]$Icon)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName WindowsBase, PresentationCore

$root = (Resolve-Path (Join-Path $PSScriptRoot '../../../..')).Path
$destination = Join-Path $root 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/inventory'

function Export-Contour {
    param(
        [string]$Name,
        [int]$Width, [int]$Height,
        [double]$CanvasWidth, [double]$CanvasHeight,
        [string]$Outline, [string]$Details,
        [double]$StrokeScale = 1.0,
        [Windows.Media.Color]$Color = [Windows.Media.Color]::FromRgb(169, 178, 175)
    )
    if ($Icon -and $Name -ne $Icon) { return }

    $visual = [Windows.Media.DrawingVisual]::new()
    $drawing = $visual.RenderOpen()
    try {
        $drawing.PushTransform([Windows.Media.ScaleTransform]::new(
            $Width / $CanvasWidth, $Height / $CanvasHeight))
        $layers = @(@{ Path = $Outline; StrokeWidth = 1.1 }, @{ Path = $Details; StrokeWidth = 0.8 })
        foreach ($layer in $layers) {
            $pen = [Windows.Media.Pen]::new([Windows.Media.Brushes]::White, ($layer.StrokeWidth * $StrokeScale))
            $pen.StartLineCap = 'Round'
            $pen.EndLineCap = 'Round'
            $pen.LineJoin = 'Round'
            $geometry = [Windows.Media.Geometry]::Parse($layer.Path)
            $drawing.DrawGeometry($null, $pen, $geometry)
        }
        $drawing.Pop()
    } finally {
        $drawing.Close()
    }

    $bitmap = [Windows.Media.Imaging.RenderTargetBitmap]::new(
        $Width, $Height, 96, 96, [Windows.Media.PixelFormats]::Pbgra32)
    $bitmap.Render($visual)
    $stride = $Width * 4
    $pixels = [byte[]]::new($stride * $Height)
    $bitmap.CopyPixels($pixels, $stride, 0)
    # Preserve the line color even in transparent texels so GPU mipmaps average only coverage.
    for ($index = 0; $index -lt $pixels.Length; $index += 4) {
        $pixels[$index] = $Color.B
        $pixels[$index + 1] = $Color.G
        $pixels[$index + 2] = $Color.R
    }
    $image = [Windows.Media.Imaging.BitmapSource]::Create(
        $Width, $Height, 96, 96, [Windows.Media.PixelFormats]::Bgra32, $null, $pixels, $stride)
    $encoder = [Windows.Media.Imaging.PngBitmapEncoder]::new()
    $encoder.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($image))
    $path = Join-Path $destination "$Name.png"
    $temporary = Join-Path $destination "$Name.$([guid]::NewGuid()).tmp"
    try {
        $file = [IO.File]::Create($temporary)
        try {
            $encoder.Save($file)
        } finally {
            $file.Dispose()
        }
        if ([IO.File]::Exists($path)) {
            [IO.File]::Replace($temporary, $path, [NullString]::Value)
        } else {
            [IO.File]::Move($temporary, $path)
        }
    } finally {
        [IO.File]::Delete($temporary)
    }
}

if (!$Icon -or $Icon -eq 'armor') {
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'armor-ao5-imagegen-smooth-contour.png') `
        -Destination (Join-Path $destination 'armor.png')
}

# Keep the existing carbine profile. Small rail teeth and screws disappear at slot scale.
Export-Contour -Name primary_weapon -Width 768 -Height 256 -CanvasWidth 132 -CanvasHeight 44 -Outline @'
M 29,12 Q 29,10 31,10 H 46 V 14 H 49 V 12 H 52 L 54,10 H 55 V 7 Q 55,6 56,6
  Q 57,6 57,7 V 10 H 86 V 7 Q 86,6 87,6 Q 88,6 88,7 V 10 H 92 L 95,12
  V 13 H 100 V 12 H 103 V 16 H 100 V 15 H 95 V 16 L 93,17 H 71 V 19
  L 72,21 L 69,22 Q 70,28 73,34 L 66,36 Q 64,32 63,23 L 61,23
  Q 60,25 57,25 H 55 L 52,32 L 47,30 Q 46,30 47,28 L 51,21 L 52,16
  H 49 L 46,17 L 43,17 L 34,24 L 33,27 H 30 Z
M 32,15 H 41 L 33,22 Z M 46,10 V 16 M 52,12 V 16
M 54,15 H 64 M 64,10 V 16 M 71,10 V 17 M 95,13 V 15
M 54,24 H 57 Q 61,24 61,20 H 56 L 54,21 Z M 63,23 L 69,22
'@ -Details @'
M 67,23 Q 68,29 70,34 M 65,34 L 72,32 M 56,20 Q 55,23 58,23
M 53,12 H 63 M 66,12 H 69 M 66,14 H 69 M 74,14 H 78 M 81,14 H 85 M 88,14 H 92
'@

# Pistol: retain its slide, trigger guard and slanted grip.
Export-Contour -Name secondary_weapon -Width 512 -Height 341 -CanvasWidth 66 -CanvasHeight 44 -Outline @'
M 17,11 V 9 H 19 L 20,11 H 46 L 47,10 H 49 L 50,11 V 12 H 51 V 15 H 50 V 17
  Q 50,18 49,18 H 43 Q 41,18 41,20 L 40,23 Q 40,24 38,24 H 32
  Q 30,24 29,26 L 26,31 L 26,33 L 25,36 L 16,35 Q 14,35 15,33
  L 18,26 Q 21,20 18,18 Q 17,17 15,17 V 16 L 17,15 Z
M 17,15 H 50 M 18,34 L 24,35 M 31,21 Q 31,18 35,18 H 38 Q 40,18 39,20
  L 39,22 Q 39,23 37,23 H 34 Q 31,23 31,21 Z
'@ -Details @'
M 20,12 L 19,14 M 22,12 L 21,14 M 24,12 L 23,14 M 34,19 Q 34,21 36,22
M 22,21 H 28 L 23,32 L 19,32 Z
'@

# Night vision goggles: compact front-3/4 dual-tube unit with bridge mount and side knob.
Export-Contour -Name nvg -Width 256 -Height 256 -CanvasWidth 48 -CanvasHeight 48 -Outline @'
M 17,12 H 31 L 32,16 H 16 Z
M 20,16 V 20 H 28 V 16
M 9,23 Q 9,19 14,19 H 19 Q 22,19 22,23 V 31 Q 22,35 17,35 H 14 Q 9,35 9,31 Z
M 26,23 Q 26,19 31,19 H 34 Q 39,19 39,23 V 31 Q 39,35 34,35 H 31 Q 26,35 26,31 Z
M 22,24 H 26 M 22,29 H 26
M 39,24 H 41 V 29 H 39
M 7,25 H 9 V 29 H 7 Z
'@ -Details @'
M 11,27 A 4.5,4.5 0 1,1 20,27 A 4.5,4.5 0 1,1 11,27 Z
M 28,27 A 4.5,4.5 0 1,1 37,27 A 4.5,4.5 0 1,1 28,27 Z
M 13.5,25.5 Q 15.5,24 17.5,25.5
M 30.5,25.5 Q 32.5,24 34.5,25.5
M 21,13.5 H 27
'@

# Closed three-chamber case in the selected oblique view. Each lid and latch
# repeats at the same size, with a constant slope along the row.
Export-Contour -Name artefact_container -Width 512 -Height 512 -CanvasWidth 60 -CanvasHeight 60 `
    -Color ([Windows.Media.Color]::FromRgb(95, 103, 99)) -StrokeScale 0.82 -Outline @'
M 5.2,28 L 3.2,27 Q 2.4,26.6 2.4,25.4 V 23 Q 2.4,21.5 4,21.5 L 7.7,21.8
L 11.3,17 Q 12.7,15.2 15,15.4 L 48.5,18.75 Q 51,19 52,21.4 L 53.8,25.5
L 55.8,25.7 Q 57.3,25.9 57.3,27.5 V 31.7 Q 57.3,33 55.9,33.6 L 52.3,35
V 39.2 Q 52.3,42.4 48.9,43.6 Q 41.3,46.6 35.6,42.5
Q 34.9,42 34.1,42.3 Q 26,45 20.1,40.95 Q 19.4,40.45 18.6,40.75
Q 13.3,42.7 8.6,40.65 Q 5.2,39.2 5.2,36.3 Z

M 5.6,26.25 L 8.7,21.95 Q 10.6,19.25 14.1,19.6 L 18.3,20.02 Q 22.2,20.4 20.7,23.6
L 18.5,28.1 Q 17.3,30.5 14,30.17 L 8.6,29.63 Q 4.6,29.23 5.6,26.25 Z
M 21.1,27.8 L 24.2,23.5 Q 26.1,20.8 29.6,21.15 L 33.8,21.57 Q 37.7,21.95 36.2,25.15
L 34,29.65 Q 32.8,32.05 29.5,31.72 L 24.1,31.18 Q 20.1,30.78 21.1,27.8 Z
M 36.6,29.35 L 39.7,25.05 Q 41.6,22.35 45.1,22.7 L 49.3,23.12 Q 53.2,23.5 51.7,26.7
L 49.5,31.2 Q 48.3,33.6 45,33.27 L 39.6,32.73 Q 35.6,32.33 36.6,29.35 Z
'@ -Details @'
M 10,20.5 L 12.6,17.65 Q 13.55,16.75 15,16.9 L 48.3,20.23 Q 49.9,20.39 50.55,21.9 L 51.3,23.7
M 22.95,17.7 L 21.1,21.9 M 38.45,19.25 L 36.6,23.45
M 4.15,23.25 V 25.3 M 55.5,27.7 V 31.4
M 5.2,28.3 Q 5.3,30.8 9.4,31.4 M 13.8,31.84 Q 18.2,32.3 19.8,28.8
M 20.7,29.85 Q 20.8,32.35 24.9,32.95 M 29.3,33.39 Q 33.7,33.85 35.3,30.35
M 36.2,31.4 Q 36.3,33.9 40.4,34.5 M 44.8,34.94 Q 49.2,35.4 50.8,31.9 L 52.3,28.85 V 35
M 19.4,29.55 V 40.64 M 34.9,31.1 V 42.19
M 9.4,30.3 L 13.8,30.74 V 34.8 Q 13.8,35.65 12.95,35.57 L 10.25,35.3 Q 9.4,35.21 9.4,34.36 Z
M 24.9,31.85 L 29.3,32.29 V 36.35 Q 29.3,37.2 28.45,37.12 L 25.75,36.85 Q 24.9,36.76 24.9,35.91 Z
M 40.4,33.4 L 44.8,33.84 V 37.9 Q 44.8,38.75 43.95,38.67 L 41.25,38.4 Q 40.4,38.31 40.4,37.46 Z
M 9.4,32.15 L 13.8,32.59 M 24.9,33.7 L 29.3,34.14 M 40.4,35.25 L 44.8,35.69
'@
