# Convert the retained ImageGen sources to mip-safe game textures, without changing their artwork.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$source = Join-Path $projectRoot '_dev/assets-source/vegetation/foliage'
$runtime = Join-Path $projectRoot 'mods/05-raidpack-content/src/main/resources/assets/raidpack/textures/block/vegetation'
foreach ($name in @('spruce_spray', 'spruce_spray_2', 'spruce_spray_3', 'leaf_spray', 'leaf_spray_2', 'leaf_spray_3')) {
    $image = [Drawing.Image]::FromFile((Join-Path $source ($name + '.png')))
    $texture = [Drawing.Bitmap]::new(256, 256, [Drawing.Imaging.PixelFormat]::Format32bppArgb)
    try {
        $graphics = [Drawing.Graphics]::FromImage($texture)
        try {
            $graphics.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceCopy
            $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
            $graphics.Clear([Drawing.Color]::Transparent)
            $graphics.DrawImage($image, [Drawing.Rectangle]::new(0, 0, 256, 256))
        } finally { $graphics.Dispose() }
        $texture.Save((Join-Path $runtime ($name + '.png')), [Drawing.Imaging.ImageFormat]::Png)
    } finally { $texture.Dispose(); $image.Dispose() }
}
Write-Host 'Prepared transparent 256px foliage textures; four atlas mip levels remain available.'
