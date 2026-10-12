param([Parameter(Mandatory = $true)][string]$Validator)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$shaderSource = Join-Path $PSScriptRoot '../../mods/09-project-y-anomalies/src/main/resources/assets/examplemod/shaders/core'
$anomalyTempBase = [IO.Path]::GetTempPath().TrimEnd('\')
$anomalyTestRoot = Join-Path $anomalyTempBase ('projecty-anomaly-glsl-' + [guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($anomalyTestRoot) | Out-Null
try {
    foreach ($anomalyShader in @('anomaly_volume', 'anomaly_volume_screen', 'anomaly_steam')) {
        $shaderDefinition = Get-Content -LiteralPath (Join-Path $shaderSource ($anomalyShader + '.json')) -Raw | ConvertFrom-Json
        $vertexName = ([string]$shaderDefinition.vertex).Split(':')[-1]
        $fragmentName = ([string]$shaderDefinition.fragment).Split(':')[-1]
        $vertexPath = Join-Path $anomalyTestRoot 'anomaly.vert'
        $fragmentPath = Join-Path $anomalyTestRoot 'anomaly.frag'
        Copy-Item -LiteralPath (Join-Path $shaderSource ($vertexName + '.vsh')) -Destination $vertexPath
        Copy-Item -LiteralPath (Join-Path $shaderSource ($fragmentName + '.fsh')) -Destination $fragmentPath
        & $Validator -l $vertexPath $fragmentPath
        if ($LASTEXITCODE -ne 0) { throw ($anomalyShader + ' GLSL compilation/linking failed.') }
        Write-Host ($anomalyShader + ' GLSL passed (no graphics context or game started).')
    }
} finally {
    $resolvedRoot = [IO.Path]::GetFullPath($anomalyTestRoot)
    if ([IO.Path]::GetDirectoryName($resolvedRoot) -ne $anomalyTempBase -or
            [IO.Path]::GetFileName($resolvedRoot) -notlike 'projecty-anomaly-glsl-*') {
        throw 'Unexpected anomaly shader test path; refusing cleanup.'
    }
    Remove-Item -LiteralPath $resolvedRoot -Recurse -Force
}
