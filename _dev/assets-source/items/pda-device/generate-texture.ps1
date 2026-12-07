# Original code-native PDA shell atlas for the first-person field device.
# Run from any directory; writes only the PDA runtime texture.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$assets = Join-Path $root 'mods/01-project-y-core/src/main/resources/assets/examplemod'
$textureDir = Join-Path $assets 'textures/entity'
[IO.Directory]::CreateDirectory($textureDir) | Out-Null

# 4 x 4 material tiles of 64 px. UVs stay inside their own tile so mipmaps
# never bleed between materials.
$palette = @(
    @(44,49,48), @(23,26,25), @(99,104,101), @(255,190,70),
    @(12,14,14), @(128,124,106), @(7,9,10), @(142,112,54),
    @(58,64,62), @(30,34,33), @(82,88,85), @(219,157,55),
    @(16,18,18), @(110,104,88), @(37,42,41), @(171,137,72)
)
$bitmap = [Drawing.Bitmap]::new(256, 256)
$random = [Random]::new(9247)
for ($tile = 0; $tile -lt 16; $tile++) {
    $ox = ($tile % 4) * 64
    $oy = [Math]::Floor($tile / 4) * 64
    for ($y = 0; $y -lt 64; $y++) {
        for ($x = 0; $x -lt 64; $x++) {
            $noise = $random.Next(-4, 5)
            if ($tile -eq 1) {
                # Rubber: coarse bumps.
                $noise += $random.Next(-7, 8)
            }
            if ($tile -eq 2 -and ($y % 5) -lt 2) {
                # Brushed steel: faint horizontal streaks.
                $noise += 7
            }
            if ($tile -eq 3) {
                # Amber lamp: warm radial falloff.
                $distance = [Math]::Sqrt([Math]::Pow(($x - 31.5) / 30, 2) + [Math]::Pow(($y - 31.5) / 30, 2))
                $noise -= [int](120 * [Math]::Min(1.0, $distance))
            }
            if ($tile -eq 4 -and ($y -gt 27) -and ($y -lt 37)) {
                # Recessed port slot.
                $noise -= 9
            }
            if ($tile -eq 6) {
                $noise = $random.Next(-2, 3)
            }
            $rgb = foreach ($channel in $palette[$tile]) {
                [Math]::Max(0, [Math]::Min(255, $channel + $noise))
            }
            $bitmap.SetPixel($ox + $x, $oy + $y, [Drawing.Color]::FromArgb(255, $rgb[0], $rgb[1], $rgb[2]))
        }
    }
}

$graphics = [Drawing.Graphics]::FromImage($bitmap)
$scratchPen = [Drawing.Pen]::new([Drawing.Color]::FromArgb(90, 132, 140, 136), 1)
foreach ($tile in @(0, 2)) {
    $ox = ($tile % 4) * 64
    $oy = [int][Math]::Floor($tile / 4) * 64
    for ($i = 0; $i -lt 12; $i++) {
        $x = $random.Next(4, 52)
        $y = $random.Next(4, 58)
        $graphics.DrawLine($scratchPen, $ox + $x, $oy + $y, $ox + $x + $random.Next(4, 10), $oy + $y)
    }
}
$graphics.Dispose()
$scratchPen.Dispose()
$bitmap.Save((Join-Path $textureDir 'pda_device.png'), [Drawing.Imaging.ImageFormat]::Png)
$bitmap.Dispose()
Copy-Item -LiteralPath (Join-Path $textureDir 'pda_device.png') -Destination (Join-Path $PSScriptRoot 'hardware-atlas.png')
Write-Output 'PDA device: 256x256 shell atlas written to textures/entity/pda_device.png'
