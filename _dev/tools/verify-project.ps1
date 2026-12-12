Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$projectConfigPath = Join-Path $projectRoot '.project\project.json'

if (-not (Test-Path -LiteralPath $projectConfigPath -PathType Leaf)) {
    throw "Project config not found: $projectConfigPath"
}

$projectConfig = Get-Content -LiteralPath $projectConfigPath -Raw | ConvertFrom-Json
$game = $projectConfig.game
$instance = $game.instance
$launch = $game.launch
$activeModPath = Join-Path $projectRoot $projectConfig.workflow.activeCustomMod

if (-not (Test-Path -LiteralPath $activeModPath -PathType Container)) {
    throw "Active custom mod directory not found: $activeModPath"
}

$shortcutPath = [IO.Path]::GetFullPath((Join-Path $projectRoot $launch.shortcut))
if (-not (Test-Path -LiteralPath $shortcutPath -PathType Leaf)) {
    throw "Project launch shortcut not found: $shortcutPath"
}

$shortcutShell = New-Object -ComObject WScript.Shell
$shortcut = $shortcutShell.CreateShortcut($shortcutPath)
$targetLeaf = [IO.Path]::GetFileName($shortcut.TargetPath)
if ($targetLeaf -notmatch '(?i)^prismlauncher\.exe$') {
    throw "The project shortcut must target prismlauncher.exe, got: $($shortcut.TargetPath)"
}

if ($shortcut.Arguments -notmatch [Regex]::Escape($instance.name)) {
    throw "The project shortcut does not launch the configured Prism instance '$($instance.name)'. Arguments: $($shortcut.Arguments)"
}

$configuredInstancePath = [Environment]::ExpandEnvironmentVariables([string]$instance.path)
$overriddenPath = if ($env:RAIDPACK_PRISM_INSTANCE) {
    $env:RAIDPACK_PRISM_INSTANCE
} elseif ($env:PROJECT_Y_PRISM_INSTANCE) {
    $env:PROJECT_Y_PRISM_INSTANCE
}
$instancePath = if ($overriddenPath) {
    [IO.Path]::GetFullPath($overriddenPath)
} else {
    [IO.Path]::GetFullPath($configuredInstancePath)
}
$packPath = Join-Path $instancePath 'mmc-pack.json'
if (-not (Test-Path -LiteralPath $packPath -PathType Leaf)) {
    throw "Prism instance metadata not found: $packPath"
}

$pack = Get-Content -LiteralPath $packPath -Raw | ConvertFrom-Json
$minecraftComponent = @($pack.components) | Where-Object { $_.uid -eq 'net.minecraft' } | Select-Object -First 1
if ($null -eq $minecraftComponent) {
    throw "Minecraft component is missing from $packPath"
}

if ([string]$minecraftComponent.version -ne [string]$game.minecraftVersion) {
    throw "Minecraft version mismatch: expected $($game.minecraftVersion), got $($minecraftComponent.version)"
}

$forgeComponent = @($pack.components) | Where-Object { $_.uid -eq 'net.minecraftforge' } | Select-Object -First 1
if ($null -eq $forgeComponent) {
    throw "Forge component is missing from $packPath"
}

if ([string]$forgeComponent.version -ne [string]$instance.runtimeForgeVersion) {
    throw "Forge version mismatch: expected $($instance.runtimeForgeVersion), got $($forgeComponent.version)"
}

$gradlePropertiesPath = Join-Path $projectRoot 'gradle.properties'
$gradleMinecraftLine = Get-Content -LiteralPath $gradlePropertiesPath | Where-Object { $_ -match '^minecraft_version=' } | Select-Object -First 1
if ($null -eq $gradleMinecraftLine -or $gradleMinecraftLine -ne "minecraft_version=$($game.minecraftVersion)") {
    throw "gradle.properties is not locked to Minecraft $($game.minecraftVersion)"
}

$gradleProperties = @{}
foreach ($line in Get-Content -LiteralPath $gradlePropertiesPath) {
    if ($line -match '^\s*([^#\s][^=]*)=(.*)$') {
        $gradleProperties[$matches[1].Trim()] = $matches[2].Trim()
    }
}

function Resolve-InstanceModPath {
    param(
        [string]$PropertyName,
        [string]$DefaultFileName
    )

    if ($gradleProperties.ContainsKey($PropertyName) -and $gradleProperties[$PropertyName]) {
        return [IO.Path]::GetFullPath(([Environment]::ExpandEnvironmentVariables($gradleProperties[$PropertyName])).Replace('/', '\'))
    }

    return Join-Path $instancePath "minecraft\mods\$DefaultFileName"
}

$dependencySpecs = @(
    @{ Name = 'TaCZ'; Property = 'tacz_jar'; FileName = 'tacz-1.20.1-1.1.8-hotfix.jar' },
    @{ Name = 'TACZ: NPCs'; Property = 'tacz_npcs_jar'; FileName = 'tacznpcs-2.1.0-1.20.1.jar' },
    @{ Name = 'Modern UI'; Property = 'modern_ui_jar'; FileName = 'ModernUI-Forge-1.20.1-3.12.0.1-universal.jar' },
    @{ Name = 'JourneyMap'; Property = 'journeymap_jar'; FileName = 'journeymap-forge-1.20.1-6.0.4.jar' },
    @{ Name = 'First-person Model'; Property = 'firstperson_jar'; FileName = 'firstperson-forge-2.7.2-mc1.20.1.jar' }
)
foreach ($dependency in $dependencySpecs) {
    $dependencyPath = Resolve-InstanceModPath $dependency.Property $dependency.FileName
    if (-not (Test-Path -LiteralPath $dependencyPath -PathType Leaf)) {
        throw "$($dependency.Name) dependency jar not found: $dependencyPath"
    }
}

$modsPath = Join-Path $instancePath 'minecraft\mods'
if (-not (Test-Path -LiteralPath $modsPath -PathType Container)) {
    throw "Prism mods directory not found: $modsPath"
}

Write-Host "RaidPack verification passed."
Write-Host "  Minecraft: $($game.minecraftVersion)"
Write-Host "  Forge:     $($instance.runtimeForgeVersion)"
Write-Host "  Instance:  $($instance.name)"
Write-Host "  Shortcut:  $shortcutPath"
Write-Host "  Mods dir:  $modsPath"
