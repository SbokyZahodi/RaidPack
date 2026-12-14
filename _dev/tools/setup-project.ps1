[CmdletBinding()]
param(
    [string]$PrismLauncherPath
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$configPath = Join-Path $projectRoot '.project\project.json'
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json

$instancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
if ($LASTEXITCODE -ne 0 -or -not $instancePath) {
    throw 'Cannot resolve Prism instance path.'
}
$instancePath = [IO.Path]::GetFullPath([string]$instancePath)
$instanceName = Split-Path -Leaf $instancePath

if (-not (Test-Path -LiteralPath (Join-Path $instancePath 'mmc-pack.json') -PathType Leaf)) {
    throw "Prism instance metadata not found: $instancePath\mmc-pack.json. Import the 'RaidPack' instance first."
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

$shortcutPath = Join-Path (Split-Path -Parent $projectRoot) 'RaidPack.lnk'
$shortcutDirectory = Split-Path -Parent $shortcutPath
New-Item -ItemType Directory -Path $shortcutDirectory -Force | Out-Null

$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($shortcutPath)
$shortcut.TargetPath = [IO.Path]::GetFullPath($PrismLauncherPath)
$shortcut.Arguments = '--launch "' + $instanceName + '"'
$shortcut.WorkingDirectory = Split-Path -Parent $shortcut.TargetPath
$shortcut.Description = 'Launch RaidPack'
$shortcut.Save()

Write-Host "Created local launch shortcut: $shortcutPath"
Write-Host "Instance: $instanceName"
Write-Host "Path:     $instancePath"
