param(
    [string]$ItemId,
    [string]$SourcePath
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'generation.json') -Raw | ConvertFrom-Json
$assets = @($manifest.assets | Where-Object { -not $ItemId -or $_.id -eq $ItemId })
if ($assets.Count -eq 0) { throw "Unknown item: $ItemId" }
if ($SourcePath -and -not $ItemId) { throw 'SourcePath requires ItemId.' }
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../../..'))

foreach ($asset in $assets) {
    $source = Join-Path $PSScriptRoot $asset.source
    if ($SourcePath) { Copy-Item -LiteralPath $SourcePath -Destination $source -Force }
    $target = Join-Path $projectRoot $asset.runtime
    $original = [Drawing.Image]::FromFile($source)
    try {
        if ($original.Width -ne $original.Height) { throw "Expected a square source: $source" }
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
    Write-Output "Exported $($asset.id): 128x128 RGBA"
}
