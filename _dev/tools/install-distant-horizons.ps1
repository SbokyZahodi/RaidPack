param([string]$InstancePath, [switch]$Restore)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$devRoot = Split-Path -Parent $PSScriptRoot
$catalog = Get-Content -LiteralPath (Join-Path $devRoot 'modpack/catalog/distant-horizons.json') -Raw | ConvertFrom-Json
$mod = $catalog.files[0]
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve Prism instance.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
$pack = Get-Content -LiteralPath (Join-Path $InstancePath 'mmc-pack.json') -Raw | ConvertFrom-Json
if (-not ($pack.components | Where-Object { $_.uid -eq 'net.minecraft' -and $_.version -eq '1.20.1' }) -or
    -not ($pack.components | Where-Object { $_.uid -eq 'net.minecraftforge' })) {
    throw 'This DH test requires Minecraft 1.20.1 and Forge.'
}
function Assert-GameClosed {
    $runningGame = Get-CimInstance Win32_Process | Where-Object {
        $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
        $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
    }
    if ($runningGame) { throw 'Close Minecraft before installing or removing Distant Horizons.' }
}
function Write-Atomic([string]$Path, [byte[]]$Bytes) {
    [IO.Directory]::CreateDirectory((Split-Path -Parent $Path)) | Out-Null
    $temporary = $Path + '.' + [guid]::NewGuid().ToString('N') + '.tmp'
    try {
        [IO.File]::WriteAllBytes($temporary, $Bytes)
        if (Test-Path -LiteralPath $Path) { [IO.File]::Replace($temporary, $Path, [NullString]::Value) }
        else { [IO.File]::Move($temporary, $Path) }
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
    }
}
function Assert-ModHash([string]$Path) {
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA512).Hash -ne $mod.sha512) {
        throw "Unrecognized DH file; keeping it untouched: $Path"
    }
}
$utf8 = [Text.UTF8Encoding]::new($false)
$mcRoot = Join-Path $InstancePath 'minecraft'
$destination = Join-Path $mcRoot $mod.path
$disabled = $destination + '.disabled'
$configPath = Join-Path $mcRoot 'config/DistantHorizons.toml'
$backupPath = Join-Path $mcRoot 'project-y-dh-test-backup.json'
function Save-State($State) { Write-Atomic $backupPath $utf8.GetBytes(($State | ConvertTo-Json) + "`n") }
function Restore-Config($State) {
    if ($State.configExisted) { Write-Atomic $configPath ([Convert]::FromBase64String($State.configBase64)) }
    elseif (Test-Path -LiteralPath $configPath) { Remove-Item -LiteralPath $configPath }
}
Assert-GameClosed
$state = if (Test-Path -LiteralPath $backupPath) { Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json } else { $null }
if ($state -and ($state.profile -ne $catalog.profile -or $state.sha512 -ne $mod.sha512)) {
    throw 'Unrecognized DH rollback state; keeping existing files.'
}
if ($Restore) {
    if (-not $state -or -not $state.active) { throw 'No active Project Y DH test to restore.' }
    if (Test-Path -LiteralPath $destination) { Assert-ModHash $destination }
    if (Test-Path -LiteralPath $disabled) { Assert-ModHash $disabled }
    Assert-GameClosed
    if (Test-Path -LiteralPath $configPath) {
        # Keep later user edits and DH-expanded defaults before restoring the baseline.
        $savedConfig = Join-Path $mcRoot ('project-y-dh-test-config-' + [guid]::NewGuid().ToString('N') + '.toml')
        Copy-Item -LiteralPath $configPath -Destination $savedConfig
    }
    Restore-Config $state
    if (Test-Path -LiteralPath $destination) {
        if (Test-Path -LiteralPath $disabled) { Remove-Item -LiteralPath $destination }
        else { [IO.File]::Move($destination, $disabled) }
    }
    $state.active = $false
    Save-State $state
    Write-Host 'DH disabled; previous config restored, test settings saved. LOD databases preserved.'
    exit 0
}
if ($state -and $state.active) {
    if (-not (Test-Path -LiteralPath $destination)) { throw 'Active DH test JAR is missing; restore the test first.' }
    Assert-ModHash $destination
    Write-Host 'DH test already installed; current settings preserved.'
    exit 0
}
foreach ($dependency in @('oculus-mc1.20.1-1.8.0.jar', 'embeddium-0.3.31+mc1.20.1.jar')) {
    if (-not (Test-Path -LiteralPath (Join-Path $mcRoot "mods/$dependency"))) { throw "Required: $dependency" }
}
$existing = @(Get-ChildItem -LiteralPath (Join-Path $mcRoot 'mods') -Filter '*.jar' |
    Where-Object { $_.Name -match '(?i)distanthorizons|distant-horizons' })
if ($existing.Count) { throw 'DH is already present; refusing to replace an existing installation.' }
if (Test-Path -LiteralPath $disabled) { Assert-ModHash $disabled }
$cacheRoot = Join-Path $env:LOCALAPPDATA 'ProjectY/mod-cache'
$cachePath = Join-Path $cacheRoot ([IO.Path]::GetFileName($destination))
if (-not (Test-Path -LiteralPath $cachePath)) {
    [IO.Directory]::CreateDirectory($cacheRoot) | Out-Null
    $download = $cachePath + '.' + [guid]::NewGuid().ToString('N') + '.tmp'
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $mod.url -OutFile $download
        Assert-ModHash $download
        [IO.File]::Move($download, $cachePath)
    } finally {
        if (Test-Path -LiteralPath $download) { Remove-Item -LiteralPath $download }
    }
}
Assert-ModHash $cachePath
$configBytes = [IO.File]::ReadAllBytes((Join-Path $devRoot ('modpack/' + $catalog.config)))
$configExisted = Test-Path -LiteralPath $configPath
$state = [pscustomobject]@{
    profile = $catalog.profile
    sha512 = $mod.sha512
    active = $false
    configExisted = $configExisted
    configBase64 = if ($configExisted) { [Convert]::ToBase64String([IO.File]::ReadAllBytes($configPath)) } else { '' }
}
Assert-GameClosed
Save-State $state
try {
    Write-Atomic $configPath $configBytes
    Write-Atomic $destination ([IO.File]::ReadAllBytes($cachePath))
    Assert-ModHash $destination
    $state.active = $true
    Save-State $state
} catch {
    # Activation is last; failed installs return the exact previous configuration.
    if (Test-Path -LiteralPath $destination) {
        Assert-ModHash $destination
        Remove-Item -LiteralPath $destination
    }
    Restore-Config $state
    throw
}
Write-Host "Installed Distant Horizons $($mod.version): 128 chunks, medium quality, existing chunks only."
Write-Host 'Shader selection, Oculus settings, vanilla render distance and worlds were not changed.'
