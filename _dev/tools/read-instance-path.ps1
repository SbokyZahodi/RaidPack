Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$configPath = Join-Path $projectRoot '.project\project.json'
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
$configuredPath = [Environment]::ExpandEnvironmentVariables([string]$config.game.instance.path)
$overriddenPath = if ($env:RAIDPACK_PRISM_INSTANCE) {
    $env:RAIDPACK_PRISM_INSTANCE
} elseif ($env:PROJECT_Y_PRISM_INSTANCE) {
    $env:PROJECT_Y_PRISM_INSTANCE
}
if ($overriddenPath) {
    [Console]::Write([IO.Path]::GetFullPath($overriddenPath))
    exit 0
}

$candidates = @($configuredPath)
if ($config.game.instance.PSObject.Properties['fallbackPaths'] -and $config.game.instance.fallbackPaths) {
    foreach ($fallback in $config.game.instance.fallbackPaths) {
        if ($fallback) {
            $candidates += [Environment]::ExpandEnvironmentVariables([string]$fallback)
        }
    }
}

$instancePath = $null
foreach ($candidate in $candidates) {
    $full = [IO.Path]::GetFullPath($candidate)
    if (Test-Path -LiteralPath (Join-Path $full 'mmc-pack.json') -PathType Leaf) {
        $instancePath = $full
        break
    }
}
if (-not $instancePath) {
    foreach ($candidate in $candidates) {
        $full = [IO.Path]::GetFullPath($candidate)
        if (Test-Path -LiteralPath $full -PathType Container) {
            $instancePath = $full
            break
        }
    }
}
if (-not $instancePath) {
    $instancePath = [IO.Path]::GetFullPath($configuredPath)
}
[Console]::Write($instancePath)
