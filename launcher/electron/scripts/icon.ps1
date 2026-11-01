param([string]$Output)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$bitmap = New-Object System.Drawing.Bitmap 256,256
$graphics = [Drawing.Graphics]::FromImage($bitmap)
$graphics.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
$graphics.Clear([Drawing.Color]::Transparent)
$background = New-Object Drawing.SolidBrush ([Drawing.ColorTranslator]::FromHtml('#101518'))
$amber = New-Object Drawing.SolidBrush ([Drawing.ColorTranslator]::FromHtml('#ffaf32'))
$shape = New-Object Drawing.Drawing2D.GraphicsPath
$shape.AddArc(0,0,104,104,180,90)
$shape.AddArc(152,0,104,104,270,90)
$shape.AddArc(152,152,104,104,0,90)
$shape.AddArc(0,152,104,104,90,90)
$shape.CloseFigure()
$graphics.FillPath($background,$shape)
$points = [Drawing.PointF[]]@((New-Object Drawing.PointF 64,56),(New-Object Drawing.PointF 100,56),(New-Object Drawing.PointF 128,105),(New-Object Drawing.PointF 156,56),(New-Object Drawing.PointF 192,56),(New-Object Drawing.PointF 145,138),(New-Object Drawing.PointF 145,204),(New-Object Drawing.PointF 111,204),(New-Object Drawing.PointF 111,138))
$graphics.FillPolygon($amber,$points)
$png = New-Object IO.MemoryStream
$bitmap.Save($png,[Drawing.Imaging.ImageFormat]::Png)
$bytes = $png.ToArray()
$stream = [IO.File]::Create($Output)
$writer = New-Object IO.BinaryWriter $stream
try {
    $writer.Write([UInt16]0); $writer.Write([UInt16]1); $writer.Write([UInt16]1)
    $writer.Write([byte]0); $writer.Write([byte]0); $writer.Write([byte]0); $writer.Write([byte]0)
    $writer.Write([UInt16]1); $writer.Write([UInt16]32); $writer.Write([UInt32]$bytes.Length); $writer.Write([UInt32]22); $writer.Write($bytes)
} finally { $writer.Dispose(); $stream.Dispose(); $png.Dispose(); $shape.Dispose(); $graphics.Dispose(); $bitmap.Dispose(); $background.Dispose(); $amber.Dispose() }
