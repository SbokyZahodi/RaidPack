param([Parameter(Mandatory = $true)][string]$Validator)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$shaderSource = Join-Path $PSScriptRoot '../../mods/01-project-y-core/src/main/resources/assets/examplemod/shaders/core'
$menuTempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$menuTestRoot = Join-Path $menuTempBase ('projecty-menu-glsl-' + [guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($menuTestRoot) | Out-Null
try {
    $definition = Get-Content -LiteralPath (Join-Path $shaderSource 'menu_scene.json') -Raw | ConvertFrom-Json
    $vertexPath = Join-Path $menuTestRoot 'menu.vert'
    $fragmentPath = Join-Path $menuTestRoot 'menu.frag'
    Copy-Item -LiteralPath (Join-Path $shaderSource 'menu_scene.vsh') -Destination $vertexPath
    Copy-Item -LiteralPath (Join-Path $shaderSource 'menu_scene.fsh') -Destination $fragmentPath
    $reflection = & $Validator -l -q $vertexPath $fragmentPath
    if ($LASTEXITCODE -ne 0) { throw ($reflection -join "`n") }
    $reflectionText = $reflection -join "`n"
    foreach ($name in @($definition.uniforms.name) + @($definition.samplers.name) + @($definition.attributes)) {
        if ($reflectionText -notmatch ('(?m)^' + [regex]::Escape($name) + ':')) {
            throw "Menu scene shader input not found after linking: $name"
        }
    }
    Write-Host 'Menu scene GLSL compilation, linking, uniforms and vertex attributes passed (no game or graphics context).'
} finally {
    $resolvedRoot = [IO.Path]::GetFullPath($menuTestRoot)
    if ([IO.Path]::GetDirectoryName($resolvedRoot) -ne $menuTempBase -or
            [IO.Path]::GetFileName($resolvedRoot) -notlike 'projecty-menu-glsl-*') {
        throw 'Unexpected menu shader test path; refusing cleanup.'
    }
    Remove-Item -LiteralPath $resolvedRoot -Recurse -Force
}
