$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))
$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'generation.json') -Raw | ConvertFrom-Json
foreach ($id in $manifest.subjects.PSObject.Properties.Name) {
    $source = Join-Path $PSScriptRoot "$id.source.png"
    $target = Join-Path $root "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/trade_loot/$id.png"
    $original = [Drawing.Image]::FromFile($source)
    try {
        if ($original.Width -ne $original.Height) { throw "Expected square source: $source" }
        $icon = [Drawing.Bitmap]::new(128, 128, [Drawing.Imaging.PixelFormat]::Format32bppArgb)
        try {
            $graphics = [Drawing.Graphics]::FromImage($icon)
            try {
                $graphics.Clear([Drawing.Color]::Transparent)
                $graphics.CompositingMode = [Drawing.Drawing2D.CompositingMode]::SourceCopy
                $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
                $graphics.DrawImage($original, [Drawing.Rectangle]::new(0, 0, 128, 128))
            } finally { $graphics.Dispose() }
            $icon.Save($target, [Drawing.Imaging.ImageFormat]::Png)
        } finally { $icon.Dispose() }
    } finally { $original.Dispose() }
    Write-Output "Exported $id`: 128x128 RGBA"
}
