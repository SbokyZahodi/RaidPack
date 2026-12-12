param([Parameter(Mandatory = $true)][string]$Validator)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$shaderSource = Join-Path $PSScriptRoot '../../mods/01-raidpack-core/src/main/resources/assets/raidpack/shaders/core'
$hudTempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$hudTestRoot = Join-Path $hudTempBase ('projecty-hud-glsl-' + [guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($hudTestRoot) | Out-Null
try {
    foreach ($shaderName in @('hud_rain', 'hud_contamination', 'hud_low_health')) {
        $definition = Get-Content -LiteralPath (Join-Path $shaderSource ($shaderName + '.json')) -Raw | ConvertFrom-Json
        $vertexName = ([string]$definition.vertex).Split(':')[-1]
        $fragmentName = ([string]$definition.fragment).Split(':')[-1]
        $vertexPath = Join-Path $hudTestRoot 'hud.vert'
        $fragmentPath = Join-Path $hudTestRoot 'hud.frag'
        Copy-Item -LiteralPath (Join-Path $shaderSource ($vertexName + '.vsh')) -Destination $vertexPath
        Copy-Item -LiteralPath (Join-Path $shaderSource ($fragmentName + '.fsh')) -Destination $fragmentPath
        $reflection = & $Validator -l -q $vertexPath $fragmentPath
        if ($LASTEXITCODE -ne 0) { throw ($reflection -join "`n") }
        # Check that every declared runtime uniform/sampler survives compilation and linking.
        $reflectionText = $reflection -join "`n"
        foreach ($name in @($definition.uniforms.name) + @($definition.samplers.name)) {
            if ($reflectionText -notmatch ('(?m)^' + [regex]::Escape($name) + ':')) {
                throw "Shader uniform not found after linking: $shaderName/$name"
            }
        }
        Write-Host "$shaderName GLSL compilation, linking and uniform reflection passed (no game or graphics context)."
    }
} finally {
    $resolvedRoot = [IO.Path]::GetFullPath($hudTestRoot)
    if ([IO.Path]::GetDirectoryName($resolvedRoot) -ne $hudTempBase -or
            [IO.Path]::GetFileName($resolvedRoot) -notlike 'projecty-hud-glsl-*') {
        throw 'Unexpected HUD shader test path; refusing cleanup.'
    }
    Remove-Item -LiteralPath $resolvedRoot -Recurse -Force
}
