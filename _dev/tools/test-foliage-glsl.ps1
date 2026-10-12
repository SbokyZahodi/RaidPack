param([Parameter(Mandatory = $true)][string]$Validator)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$instance = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
if ($LASTEXITCODE -ne 0) { throw 'Cannot locate shader source.' }
$zip = [IO.Compression.ZipFile]::OpenRead((Join-Path $instance 'minecraft/shaderpacks/Hysteria-Shaders-Universal-v1.2.1.zip'))
try {
    $reader = [IO.StreamReader]::new($zip.GetEntry('shaders/include/vertex/displacement.glsl').Open())
    try { $source = $reader.ReadToEnd().Replace("`r`n", "`n") } finally { $reader.Dispose() }
} finally { $zip.Dispose() }
if (-not $source.Contains('project_y_leaf_wind')) {
    $wind = [IO.File]::ReadAllText((Join-Path $PSScriptRoot '../assets-source/vegetation/foliage/leaf_wind.glsl')).Replace("`r`n", "`n")
    $source = $source.Replace('vec3 animate_vertex(', $wind + "`nvec3 animate_vertex(").Replace(
        'return world_pos + get_wind_displacement(world_pos, wind_speed, wind_strength * 0.5, false);',
        'return world_pos + project_y_leaf_wind(world_pos, skylight);')
}
$tempBase = [IO.Path]::GetTempPath().TrimEnd('\')
$testRoot = Join-Path $tempBase ('projecty-foliage-glsl-' + [guid]::NewGuid().ToString('N'))
$preamble = @'
#version 330 compatibility
// Hysteria 1.2.1 defaults from settings.glsl for the retained water branch.
#define WATER_WAVE_FREQUENCY 1.00
#define WATER_WAVE_SPEED_STILL 1.00
uniform float frameTimeCounter;
uniform float rainStrength;
uniform sampler2D noisetex;
const float tau = 6.28318530718;
const float degree = 0.01745329252;
const float golden_angle = 2.39996322973;
float sqr(float x) { return x * x; }
'@
try {
    New-Item -ItemType Directory -Path $testRoot | Out-Null
    foreach ($program in @('PROGRAM_GBUFFERS_TERRAIN', 'PROGRAM_SHADOW')) {
        foreach ($leaves in @($true, $false)) {
            $leafDefine = if ($leaves) { "#define WAVING_LEAVES`n" } else { '' }
            $text = $preamble + "`n#define $program`n#define WAVING_PLANTS`n#define WATER_DISPLACEMENT`n" + $leafDefine +
                $source + "`nvoid main() { gl_Position = vec4(animate_vertex(vec3(3.0, 70.0, 5.0), true, 0.8, 5u), 1.0); }`n"
            $path = Join-Path $testRoot ($program + '-' + $leaves + '.vert')
            [IO.File]::WriteAllText($path, $text, [Text.UTF8Encoding]::new($false))
            & $Validator -S vert -l $path
            if ($LASTEXITCODE -ne 0) { throw "GLSL compilation failed: $program / leaves=$leaves" }
        }
    }
    Write-Host 'Foliage GLSL passed: terrain and shadow, leaves enabled/disabled, stock plant/water code retained (no graphics context or game started).'
} finally {
    if (Test-Path -LiteralPath $testRoot) {
        $resolved = (Resolve-Path -LiteralPath $testRoot).Path
        if ([IO.Path]::GetDirectoryName($resolved) -ne $tempBase -or [IO.Path]::GetFileName($resolved) -notlike 'projecty-foliage-glsl-*') {
            throw 'Unexpected shader test directory; refusing cleanup.'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
