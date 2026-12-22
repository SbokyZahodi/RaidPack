param([string]$ValidatorPath)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
$devRoot = Split-Path -Parent $PSScriptRoot
$source = [IO.Path]::GetFullPath((Join-Path $devRoot 'assets-source/zone-lite/pack'))
$shaderRoot = Join-Path $source 'shaders'
$output = Join-Path $devRoot 'modpack/overrides/shaderpacks/Project_Y_Zone_Lite.zip'
$utf8 = [Text.UTF8Encoding]::new($false)

function Expand-Shader([string]$Path, [string[]]$Stack = @()) {
    $resolved = [IO.Path]::GetFullPath($Path)
    if (-not $resolved.StartsWith($shaderRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Shader include escapes source: $Path"
    }
    if ($Stack -contains $resolved) { throw "Shader include cycle: $Path" }
    $lines = foreach ($line in [IO.File]::ReadAllLines($resolved)) {
        if ($line -match '^\s*#include\s+"([^"]+)"\s*$') {
            $include = $Matches[1]
            $base = if ($include.StartsWith('/')) { $shaderRoot } else { Split-Path -Parent $resolved }
            Expand-Shader (Join-Path $base $include.TrimStart('/')) ($Stack + $resolved)
        } else { $line }
    }
    return ($lines -join "`n") + "`n"
}

$vertices = @(Get-ChildItem -LiteralPath $shaderRoot -Filter '*.vsh' -File)
if ($vertices.Count -eq 0) { throw 'No shader programs found.' }
foreach ($vertex in $vertices) {
    $fragment = [IO.Path]::ChangeExtension($vertex.FullName, '.fsh')
    if (-not (Test-Path -LiteralPath $fragment)) { throw "Missing fragment shader: $fragment" }
    $null = Expand-Shader $vertex.FullName
    $null = Expand-Shader $fragment
}
if ($ValidatorPath) {
    if (-not (Test-Path -LiteralPath $ValidatorPath -PathType Leaf)) { throw 'GLSL compiler not found.' }
    $validationRoot = Join-Path ([IO.Path]::GetTempPath()) ('project-y-glsl-' + [Guid]::NewGuid().ToString('N'))
    [IO.Directory]::CreateDirectory($validationRoot) | Out-Null
    try {
        # Compile AND link every pair, including optional sharpening and no wind.
        foreach ($variant in @('LITE', 'BALANCED', 'BLEAK', 'NO_WIND')) {
            foreach ($vertex in $vertices) {
                foreach ($stage in @('vsh', 'fsh')) {
                    $expanded = Expand-Shader ([IO.Path]::ChangeExtension($vertex.FullName, $stage))
                    if ($variant -eq 'BALANCED') { $expanded = $expanded.Replace('#define ZONE_SHARPNESS 0 ', '#define ZONE_SHARPNESS 15 ') }
                    if ($variant -eq 'BLEAK') {
                        $expanded = $expanded.Replace('#define ZONE_SATURATION 0.72 ', '#define ZONE_SATURATION 0.65 ')
                        $expanded = $expanded.Replace('#define ZONE_EXPOSURE 1.02 ', '#define ZONE_EXPOSURE 0.96 ')
                        $expanded = $expanded.Replace('#define ZONE_FOG 1.0 ', '#define ZONE_FOG 1.25 ')
                    }
                    if ($variant -eq 'NO_WIND') {
                        $expanded = $expanded.Replace('#define WAVING_FOLIAGE', '// disabled WAVING_FOLIAGE')
                        $expanded = $expanded.Replace('#define ZONE_FOG 1.0 ', '#define ZONE_FOG 0.0 ')
                    }
                    $extension = if ($stage -eq 'vsh') { 'vert' } else { 'frag' }
                    [IO.File]::WriteAllText((Join-Path $validationRoot ($vertex.BaseName + '.' + $extension)), $expanded, $utf8)
                }
                $compiler = [Diagnostics.Process]::new()
                try {
                    $compiler.StartInfo.FileName = [IO.Path]::GetFullPath($ValidatorPath)
                    $compiler.StartInfo.Arguments = '-l "' + (Join-Path $validationRoot ($vertex.BaseName + '.vert')) + '" "' + (Join-Path $validationRoot ($vertex.BaseName + '.frag')) + '"'
                    $compiler.StartInfo.UseShellExecute = $false
                    $compiler.StartInfo.CreateNoWindow = $true
                    $compiler.StartInfo.RedirectStandardOutput = $true
                    $compiler.StartInfo.RedirectStandardError = $true
                    $null = $compiler.Start()
                    $stdout = $compiler.StandardOutput.ReadToEndAsync()
                    $stderr = $compiler.StandardError.ReadToEndAsync()
                    $compiler.WaitForExit()
                    $messages = $stdout.Result + $stderr.Result
                    if ($compiler.ExitCode -ne 0) { throw "GLSL $variant/$($vertex.BaseName):`n$messages" }
                } finally { $compiler.Dispose() }
            }
        }
        Write-Host "GLSL compiled and linked: $($vertices.Count) programs, 4 variants each."
    } finally {
        # Only remove the exact GUID workspace created by this invocation.
        $resolvedTemp = [IO.Path]::GetFullPath($validationRoot)
        $expectedTempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\') + '\'
        if (-not $resolvedTemp.StartsWith($expectedTempRoot, [StringComparison]::OrdinalIgnoreCase)) { throw 'Unexpected validation workspace.' }
        Remove-Item -LiteralPath $resolvedTemp -Recurse -Force
    }
} else { Write-Host 'Includes and program pairs checked. GLSL compilation requires -ValidatorPath.' }

[IO.Directory]::CreateDirectory((Split-Path -Parent $output)) | Out-Null
$temporary = $output + '.' + [Guid]::NewGuid().ToString('N') + '.tmp'
try {
    $stream = [IO.File]::Open($temporary, [IO.FileMode]::CreateNew)
    try {
        $zip = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($file in Get-ChildItem -LiteralPath $source -File -Recurse | Sort-Object FullName) {
                $name = $file.FullName.Substring($source.Length + 1).Replace('\', '/')
                $entry = $zip.CreateEntry($name, [IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = [DateTimeOffset]::new(2026, 10, 6, 0, 0, 0, [TimeSpan]::Zero)
                $target = $entry.Open()
                try { $bytes = [IO.File]::ReadAllBytes($file.FullName); $target.Write($bytes, 0, $bytes.Length) }
                finally { $target.Dispose() }
            }
        } finally { $zip.Dispose() }
    } finally { $stream.Dispose() }
    if (Test-Path -LiteralPath $output) { Move-Item -LiteralPath $temporary -Destination $output -Force }
    else { [IO.File]::Move($temporary, $output) }
} finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
Write-Host "Built $output"
