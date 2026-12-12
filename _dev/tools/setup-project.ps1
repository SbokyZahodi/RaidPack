[CmdletBinding()]
param(
    [string]$PrismLauncherPath
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$configPath = Join-Path $projectRoot '.project\project.json'
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json

$configuredInstancePath = [Environment]::ExpandEnvironmentVariables([string]$config.game.instance.path)
$instancePath = if ($env:RAIDPACK_PRISM_INSTANCE) {
    [IO.Path]::GetFullPath($env:RAIDPACK_PRISM_INSTANCE)
} elseif ($env:PROJECT_Y_PRISM_INSTANCE) {
    [IO.Path]::GetFullPath($env:PROJECT_Y_PRISM_INSTANCE)
} else {
    [IO.Path]::GetFullPath($configuredInstancePath)
}

if (-not (Test-Path -LiteralPath (Join-Path $instancePath 'mmc-pack.json') -PathType Leaf)) {
    throw "Prism instance metadata not found: $instancePath\mmc-pack.json. Create the '$($config.game.instance.name)' instance first."
}

if (-not $PrismLauncherPath) {
    $command = Get-Command prismlauncher.exe -ErrorAction SilentlyContinue
    if ($command) {
        $PrismLauncherPath = $command.Source
    }
}

if (-not $PrismLauncherPath) {
    $candidates = @(
        (Join-Path ${env:LOCALAPPDATA} 'Programs\PrismLauncher\prismlauncher.exe'),
        (Join-Path ${env:ProgramFiles} 'PrismLauncher\prismlauncher.exe'),
        (Join-Path ${env:ProgramFiles(x86)} 'PrismLauncher\prismlauncher.exe')
    ) | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Leaf) }
    $PrismLauncherPath = $candidates | Select-Object -First 1
}

if (-not $PrismLauncherPath -or -not (Test-Path -LiteralPath $PrismLauncherPath -PathType Leaf)) {
    throw 'Prism Launcher executable not found. Pass -PrismLauncherPath explicitly.'
}

$shortcutPath = Join-Path $projectRoot ([string]$config.game.launch.shortcut).Replace('/', '\')
$shortcutDirectory = Split-Path -Parent $shortcutPath
New-Item -ItemType Directory -Path $shortcutDirectory -Force | Out-Null

$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = [IO.Path]::GetFullPath($PrismLauncherPath)
$shortcut.Arguments = '--launch "' + $config.game.instance.name + '"'
$shortcut.WorkingDirectory = Split-Path -Parent $shortcut.TargetPath
$shortcut.Description = 'Launch RaidPack'
$shortcut.Save()

Write-Host "Created local launch shortcut: $shortcutPath"
Write-Host "Instance: $($config.game.instance.name)"
Write-Host "Path:     $instancePath"
