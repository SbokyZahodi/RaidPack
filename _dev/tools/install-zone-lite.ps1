param([string]$InstancePath, [switch]$Enable, [switch]$Restore)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($Enable -and $Restore) { throw 'Choose -Enable or -Restore.' }
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve Prism instance.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
if (-not (Test-Path -LiteralPath (Join-Path $InstancePath 'mmc-pack.json'))) { throw 'Prism instance missing.' }
$instancePack = Get-Content -LiteralPath (Join-Path $InstancePath 'mmc-pack.json') -Raw | ConvertFrom-Json
if (-not ($instancePack.components | Where-Object { $_.uid -eq 'net.minecraft' -and $_.version -eq '1.20.1' })) {
    throw 'Zone Lite requires Minecraft 1.20.1.'
}
$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
}
if ($runningGame) { throw 'Close Minecraft before installing or switching shaders.' }
$mcRoot = Join-Path $InstancePath 'minecraft'
$configPath = Join-Path $mcRoot 'config/oculus.properties'
$backupPath = Join-Path $mcRoot 'project-y-zone-lite-selection-backup.json'
$shaderName = 'Project_Y_Zone_Lite.zip'
$utf8 = [Text.UTF8Encoding]::new($false)
function Write-Selection([string[]]$Selection) {
    $current = if (Test-Path -LiteralPath $configPath) { @(Get-Content -LiteralPath $configPath) } else { @() }
    $current = @($current | Where-Object { $_ -notmatch '^\s*(shaderPack|enableShaders)\s*=' }) + $Selection
    [IO.Directory]::CreateDirectory((Split-Path -Parent $configPath)) | Out-Null
    [IO.File]::WriteAllText($configPath, ($current -join "`n") + "`n", $utf8)
}
if ($Restore) {
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    $selection = @(Get-Content -LiteralPath $configPath | Where-Object { $_ -match '^\s*shaderPack\s*=' })
    if ($selection -notcontains "shaderPack=$shaderName") { throw 'A different shader is selected; keeping your newer choice.' }
    Write-Selection @($backup.selection)
    Write-Host 'Previous shader selection restored; other Oculus settings preserved.'
    exit 0
}
if (-not (Test-Path -LiteralPath (Join-Path $mcRoot 'mods/oculus-mc1.20.1-1.8.0.jar'))) { throw 'Oculus 1.8.0 required.' }
$devRoot = Split-Path -Parent $PSScriptRoot
& (Join-Path $PSScriptRoot 'build-zone-lite.ps1')
$packPath = Join-Path $devRoot "modpack/overrides/shaderpacks/$shaderName"
$destination = Join-Path $mcRoot "shaderpacks/$shaderName"
[IO.Directory]::CreateDirectory((Split-Path -Parent $destination)) | Out-Null
Copy-Item -LiteralPath $packPath -Destination $destination -Force
if ($Enable) {
    if (-not (Test-Path -LiteralPath $backupPath)) {
        $selection = if (Test-Path -LiteralPath $configPath) {
            @(Get-Content -LiteralPath $configPath | Where-Object { $_ -match '^\s*(shaderPack|enableShaders)\s*=' } | ForEach-Object { [string]$_ })
        } else { @() }
        [IO.File]::WriteAllText($backupPath, (([pscustomobject]@{ selection = $selection } | ConvertTo-Json) + "`n"), $utf8)
    }
    Write-Selection @("shaderPack=$shaderName", 'enableShaders=true')
}
Write-Host "Installed $shaderName; enabled: $Enable"
