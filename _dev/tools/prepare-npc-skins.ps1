param(
    [switch]$VerifyOnly,
    [ValidateSet('stalker', 'bandit', 'military', 'zombified')]
    [string[]]$Faction = @('stalker', 'bandit', 'military', 'zombified')
)

# Technical UV conversion only. Artwork is generated with image_gen and kept
# in assets-source/npc-skins; no game or renderer is launched by this script.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$sourceRoot = Join-Path $projectRoot '_dev/assets-source/npc-skins'
$outputRoot = Join-Path $projectRoot 'mods/02-project-y-ai/src/main/resources/assets/examplemod/entity/npc'

# Body rectangles were measured against the three matching 1254px atlases.
# Heads now come from separate 2-column / 3-row square-panel sheets:
# front, right / back, left / top, underside. Never reuse the old portrait
# panels: they contain frontal ears as well as a second pair on the sides.
# Each row: source x/y/w/h, then destination x/y/w/h in standard 64px skin UVs.
# Outer layers stay empty: helmets and suits are supplied by the armor renderer.
$faces = @(
    @(182, 2, 260, 150, 8, 0, 8, 8),       # head top
    @(246, 320, 108, 23, 16, 0, 8, 8),     # chin / neck underside
    @(2, 158, 178, 185, 0, 8, 8, 8),
    @(184, 158, 258, 185, 8, 8, 8, 8),     # face
    @(448, 158, 175, 185, 16, 8, 8, 8),
    @(630, 158, 176, 185, 24, 8, 8, 8),
    @(427, 351, 153, 78, 20, 16, 8, 4),    # body top / collar
    @(372, 708, 249, 29, 28, 16, 8, 4),
    @(283, 441, 78, 296, 16, 20, 4, 12),
    @(372, 441, 249, 296, 20, 20, 8, 12),  # chest
    @(866, 441, 77, 296, 28, 20, 4, 12),
    @(629, 441, 229, 296, 32, 20, 8, 12),  # back
    @(93, 350, 88, 81, 44, 16, 4, 4),     # right arm top
    @(103, 682, 70, 53, 48, 16, 4, 4),
    @(11, 441, 77, 296, 40, 20, 4, 12),
    @(95, 441, 86, 296, 44, 20, 4, 12),
    @(190, 441, 84, 296, 48, 20, 4, 12),
    @(284, 441, 77, 296, 52, 20, 4, 12),
    @(950, 350, 90, 81, 36, 48, 4, 4),    # left arm top
    @(1052, 682, 70, 53, 40, 48, 4, 4),
    @(867, 441, 74, 296, 32, 52, 4, 12),
    @(953, 441, 86, 296, 36, 52, 4, 12),
    @(1049, 441, 86, 296, 40, 52, 4, 12),
    @(1148, 441, 91, 296, 44, 52, 4, 12),
    @(95, 752, 82, 79, 4, 16, 4, 4),      # right leg top
    @(99, 1222, 75, 20, 8, 16, 4, 4),
    @(11, 842, 78, 399, 0, 20, 4, 12),
    @(97, 842, 79, 399, 4, 20, 4, 12),
    @(188, 842, 84, 399, 8, 20, 4, 12),
    @(285, 842, 76, 399, 12, 20, 4, 12),
    @(675, 753, 93, 77, 20, 48, 4, 4),    # left leg top
    @(680, 1222, 83, 20, 24, 48, 4, 4),
    @(592, 842, 71, 399, 16, 52, 4, 12),
    @(676, 842, 92, 399, 20, 52, 4, 12),
    @(782, 842, 73, 399, 24, 52, 4, 12),
    @(870, 842, 70, 399, 28, 52, 4, 12)
)

if (-not $VerifyOnly) {
    New-Item -ItemType Directory -Force -Path $outputRoot | Out-Null
    foreach ($id in @('stalker', 'bandit', 'military') | Where-Object { $Faction -contains $_ }) {
        $source = [Drawing.Bitmap]::new((Join-Path $sourceRoot "$id-source.png"))
        $head = [Drawing.Bitmap]::new((Join-Path $sourceRoot "$id-head-source.png"))
        $skin = [Drawing.Bitmap]::new(1024, 1024, [Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $graphics = [Drawing.Graphics]::FromImage($skin)
        try {
            if ($source.Width -ne 1254 -or $source.Height -ne 1254) {
                throw "Unexpected source dimensions: $id"
            }
            if ($head.Width % 2 -ne 0 -or $head.Height % 3 -ne 0 -or $head.Width / 2 -ne $head.Height / 3) {
                throw "Expected a 2x3 sheet of square head panels: $id"
            }
            $tile = [int]($head.Width / 2)
            # The military sheet's side cells were generated in reverse order.
            # Select by front-edge orientation: right side meets front on its
            # right edge, left side on its left edge. Do not mirror the face.
            $rightSideRow = if ($id -eq 'military') { 1 } else { 0 }
            $leftSideRow = 1 - $rightSideRow
            $headFaces = @(
                @(0, (2 * $tile), $tile, $tile, 8, 0, 8, 8),
                @($tile, (2 * $tile), $tile, $tile, 16, 0, 8, 8),
                @($tile, ($rightSideRow * $tile), $tile, $tile, 0, 8, 8, 8),
                @(0, 0, $tile, $tile, 8, 8, 8, 8),
                @($tile, ($leftSideRow * $tile), $tile, $tile, 16, 8, 8, 8),
                @(0, $tile, $tile, $tile, 24, 8, 8, 8)
            )
            $graphics.Clear([Drawing.Color]::Transparent)
            $graphics.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceCopy
            $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::Half
            foreach ($panelSet in @(
                @{ Image = $source; Faces = $faces[6..35] },
                @{ Image = $head; Faces = $headFaces }
            )) {
              foreach ($face in $panelSet.Faces) {
                # RGB conversion makes every base face solid; alpha is reserved
                # for genuinely unused UVs, never for holes in skin geometry.
                $panel = [Drawing.Bitmap]::new($face[2], $face[3], [Drawing.Imaging.PixelFormat]::Format24bppRgb)
                $panelGraphics = [Drawing.Graphics]::FromImage($panel)
                $attributes = [Drawing.Imaging.ImageAttributes]::new()
                try {
                    $panelGraphics.DrawImage($panelSet.Image,
                        [Drawing.Rectangle]::new(0, 0, $face[2], $face[3]),
                        $face[0], $face[1], $face[2], $face[3], [Drawing.GraphicsUnit]::Pixel)
                    $attributes.SetWrapMode([Drawing.Drawing2D.WrapMode]::TileFlipXY)
                    $graphics.DrawImage($panel,
                        [Drawing.Rectangle]::new($face[4] * 16, $face[5] * 16, $face[6] * 16, $face[7] * 16),
                        0, 0, $panel.Width, $panel.Height, [Drawing.GraphicsUnit]::Pixel, $attributes)
                } finally {
                    $attributes.Dispose()
                    $panelGraphics.Dispose()
                    $panel.Dispose()
                }
              }
            }
            $skin.Save((Join-Path $outputRoot "$id-hd.png"), [Drawing.Imaging.ImageFormat]::Png)
            '{"texture":{"blur":true,"clamp":true}}' | Set-Content -Encoding ASCII -LiteralPath (Join-Path $outputRoot "$id-hd.png.mcmeta")
        } finally {
            $graphics.Dispose()
            $skin.Dispose()
            $head.Dispose()
            $source.Dispose()
        }
    }

    if ($Faction -contains 'zombified') {
        # The existing outfit is the bandit material. Restore its natural colors and replace only the head UVs.
        $skin = [Drawing.Bitmap]::new((Join-Path $outputRoot 'bandit-hd.png'))
        $head = [Drawing.Bitmap]::new((Join-Path $sourceRoot 'zombified-head-source.png'))
        $graphics = [Drawing.Graphics]::FromImage($skin)
        try {
            if ($head.Width -ne 1024 -or $head.Height -ne 1536) { throw 'Expected a 1024x1536 zombified head sheet' }
            $graphics.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceCopy
            $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::Half
            # Trim the panel seams and the cheeks at the side edges, where the front panel already shows the hood.
            $headFaces = @(
                @(3, 1027, 506, 506, 8, 0), @(515, 1027, 506, 506, 16, 0),
                @(515, 515, 424, 506, 0, 8), @(3, 3, 506, 506, 8, 8),
                @(597, 3, 424, 506, 16, 8), @(3, 515, 506, 506, 24, 8)
            )
            foreach ($face in $headFaces) {
                $destination = [Drawing.Rectangle]::new($face[4] * 16, $face[5] * 16, 128, 128)
                $graphics.DrawImage($head, $destination, $face[0], $face[1], $face[2], $face[3], [Drawing.GraphicsUnit]::Pixel)
            }
            $skin.Save((Join-Path $outputRoot 'zombified-hd.png'), [Drawing.Imaging.ImageFormat]::Png)
        } finally {
            $graphics.Dispose()
            $head.Dispose()
            $skin.Dispose()
        }
    }
}

# Validate every pixel, including opaque base faces and transparent outer layers.
Add-Type -TypeDefinition @'
using System;
using System.Drawing;
public static class NpcSkinUvCheck {
    public static void Check(string path, int[][] faces) {
        var covered = new bool[1024,1024];
        foreach (var f in faces)
            for (int y=f[5]*16; y<(f[5]+f[7])*16; y++)
                for (int x=f[4]*16; x<(f[4]+f[6])*16; x++) {
                    if (covered[x,y]) throw new Exception("Overlapping base UVs");
                    covered[x,y]=true;
                }
        using (var image = new Bitmap(path)) {
            if (image.Width!=1024 || image.Height!=1024) throw new Exception("Expected 1024x1024");
            for (int y=0; y<1024; y++)
                for (int x=0; x<1024; x++) {
                    int expected=covered[x,y] ? 255 : 0;
                    if (image.GetPixel(x,y).A!=expected)
                        throw new Exception("Bad alpha at "+x+","+y+" in "+path);
                }
        }
    }
}
'@ -ReferencedAssemblies System.Drawing

$loadouts = Get-Content -Raw -LiteralPath (Join-Path $projectRoot '_dev/modpack/overrides/config/tacznpc_loadouts.json') | ConvertFrom-Json
foreach ($id in $Faction) {
    $path = Join-Path $outputRoot "$id-hd.png"
    [NpcSkinUvCheck]::Check($path, [int[][]]$faces)
    Write-Output "Verified $id HD skin: 1024x1024, 36 solid base faces, transparent outer layers"
}
foreach ($entry in $loadouts.PSObject.Properties) {
    if (-not $entry.Name.StartsWith('project_y_')) { continue }
    $aligned = @($entry.Value.aligned)
    $id = if ($aligned -contains 'project_y_stalker') { 'stalker' }
        elseif ($aligned -contains 'project_y_military') { 'military' }
        elseif ($aligned -contains 'project_y_mercenary') { 'mercenary' }
        elseif ($aligned -contains 'project_y_zombified') { 'zombified' }
        else { 'bandit' }
    $expected = "examplemod:entity/npc/$id-hd.png"
    if ($entry.Value.skin.id -ne $expected) { throw "Wrong faction skin for $($entry.Name): expected $expected" }
}
Write-Output 'Verified all Project Y loadout skin references'
