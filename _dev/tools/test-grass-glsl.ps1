param([Parameter(Mandatory = $true)][string]$Validator)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$shaderSource = Join-Path $PSScriptRoot '../../mods/05-project-y-content/src/main/resources/assets/examplemod/shaders/core'
$grassTempBase = [IO.Path]::GetTempPath().TrimEnd('\')
$grassTestRoot = Join-Path $grassTempBase ('projecty-grass-glsl-' + [guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($grassTestRoot) | Out-Null
$grassVertex = Join-Path $grassTestRoot 'grass.vert'
$grassFragment = Join-Path $grassTestRoot 'grass.frag'
try {
    foreach ($grassShader in @('grass_wind', 'grass_light', 'grass_hysteria')) {
        $grassVertexName = if ($grassShader -eq 'grass_hysteria') { 'grass_wind' } else { $grassShader }
        Copy-Item -LiteralPath (Join-Path $shaderSource ($grassVertexName + '.vsh')) -Destination $grassVertex
        Copy-Item -LiteralPath (Join-Path $shaderSource ($grassShader + '.fsh')) -Destination $grassFragment
        $grassValidation = & $Validator -l -q $grassVertex $grassFragment
        if ($LASTEXITCODE -ne 0) {
            $grassValidation | Write-Host
            throw ($grassShader + ' GLSL compilation/linking failed.')
        }
        $grassReflection = $grassValidation -join "`n"
        $grassDefinition = Get-Content -LiteralPath (Join-Path $shaderSource ($grassShader + '.json')) -Raw | ConvertFrom-Json
        foreach ($grassUniform in $grassDefinition.uniforms) {
            if ($grassReflection -notmatch ('(?m)^' + [Regex]::Escape($grassUniform.name) + ':')) {
                throw ($grassShader + ' declares an inactive uniform: ' + $grassUniform.name)
            }
        }
        Write-Host ($grassShader + ' GLSL passed: vertex/fragment linked and JSON uniforms active (no graphics context or game started).')
    }
} finally {
    $grassResolvedRoot = [IO.Path]::GetFullPath($grassTestRoot)
    if ([IO.Path]::GetDirectoryName($grassResolvedRoot) -ne $grassTempBase -or
            [IO.Path]::GetFileName($grassResolvedRoot) -notlike 'projecty-grass-glsl-*') {
        throw 'Unexpected grass test path; refusing cleanup.'
    }
    Remove-Item -LiteralPath $grassVertex, $grassFragment -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $grassResolvedRoot -Force
}
