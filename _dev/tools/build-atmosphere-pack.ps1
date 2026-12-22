Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
$devRoot = Split-Path -Parent $PSScriptRoot
$source = [IO.Path]::GetFullPath((Join-Path $devRoot 'assets-source/atmosphere/pack'))
$output = [IO.Path]::GetFullPath((Join-Path $devRoot 'modpack/overrides/resourcepacks/Project_Y_Atmosphere.zip'))
if (-not (Test-Path -LiteralPath (Join-Path $source 'pack.mcmeta'))) { throw 'Atmosphere source pack is missing.' }
[IO.Directory]::CreateDirectory((Split-Path -Parent $output)) | Out-Null
$temporary = $output + '.' + [Guid]::NewGuid().ToString('N') + '.tmp'
try {
    $stream = [IO.File]::Open($temporary, [IO.FileMode]::CreateNew)
    try {
        $archive = New-Object IO.Compression.ZipArchive($stream, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($file in Get-ChildItem -LiteralPath $source -File -Recurse | Sort-Object FullName) {
                $entryName = $file.FullName.Substring($source.Length + 1).Replace('\', '/')
                $entry = $archive.CreateEntry($entryName, [IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = [DateTimeOffset]::new(2026, 10, 2, 0, 0, 0, [TimeSpan]::Zero)
                $entryStream = $entry.Open()
                try { $bytes = [IO.File]::ReadAllBytes($file.FullName); $entryStream.Write($bytes, 0, $bytes.Length) }
                finally { $entryStream.Dispose() }
            }
        } finally { $archive.Dispose() }
    } finally { $stream.Dispose() }
    if (Test-Path -LiteralPath $output) { Move-Item -LiteralPath $temporary -Destination $output -Force }
    else { [IO.File]::Move($temporary, $output) }
} finally {
    if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
}
Write-Host 'Project Y atmosphere resource pack built.'
