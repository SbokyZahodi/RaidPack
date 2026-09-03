Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$configPath = Join-Path $projectRoot '.project\project.json'
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
$configuredPath = [Environment]::ExpandEnvironmentVariables([string]$config.game.instance.path)
$instancePath = if ($env:PROJECT_Y_PRISM_INSTANCE) {
    $env:PROJECT_Y_PRISM_INSTANCE
} else {
    $configuredPath
}
[Console]::Write([IO.Path]::GetFullPath($instancePath))
