param([string]$InstancePath, [switch]$Enable, [switch]$Restore, [switch]$MutantTaa)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($Enable -and $Restore) { throw 'Choose -Enable or -Restore.' }
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve Prism instance.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
$instancePack = Get-Content -LiteralPath (Join-Path $InstancePath 'mmc-pack.json') -Raw | ConvertFrom-Json
if (-not ($instancePack.components | Where-Object { $_.uid -eq 'net.minecraft' -and $_.version -eq '1.20.1' })) {
    throw 'Hysteria Overcast requires Minecraft 1.20.1.'
}
function Assert-GameClosed {
    $runningGame = Get-CimInstance Win32_Process | Where-Object {
        $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
        $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
    }
    if ($runningGame) { throw 'Close Minecraft before installing or switching shaders.' }
}
$mcRoot = Join-Path $InstancePath 'minecraft'
$configPath = Join-Path $mcRoot 'config/oculus.properties'
$profileSuffix = if ($MutantTaa) { '-Mutant-TAA' } else { '' }
$profileName = if ($MutantTaa) { 'Project Y Overcast v8 Mutant TAA' } else { 'Project Y Overcast experiment 8' }
$backupPath = Join-Path $mcRoot "project-y-overcast-v8$($profileSuffix.ToLowerInvariant())-selection-backup.json"
$shaderName = "Hysteria-Project-Y-Overcast-v8$profileSuffix.zip"
$utf8 = [Text.UTF8Encoding]::new($false)
function Write-Atomic([string]$Path, [byte[]]$Bytes, [switch]$CreateOnly) {
    [IO.Directory]::CreateDirectory((Split-Path -Parent $Path)) | Out-Null
    $temporary = $Path + '.' + [guid]::NewGuid().ToString('N') + '.tmp'
    try {
        [IO.File]::WriteAllBytes($temporary, $Bytes)
        if (-not $CreateOnly -and (Test-Path -LiteralPath $Path)) { [IO.File]::Replace($temporary, $Path, [NullString]::Value) }
        else { [IO.File]::Move($temporary, $Path) }
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
    }
}
function Read-Selection {
    if (Test-Path -LiteralPath $configPath) {
        Get-Content -LiteralPath $configPath | Where-Object { $_ -match '^\s*(shaderPack|enableShaders)\s*=' } |
            ForEach-Object { [string]$_ }
    }
}
function Write-Selection([string[]]$Selection) {
    $current = if (Test-Path -LiteralPath $configPath) { @(Get-Content -LiteralPath $configPath) } else { @() }
    $current = @($current | Where-Object { $_ -notmatch '^\s*(shaderPack|enableShaders)\s*=' }) + $Selection
    Write-Atomic $configPath $utf8.GetBytes(($current -join "`n") + "`n")
}
if ($Restore) {
    Assert-GameClosed
    $selection = @(Read-Selection)
    if ($selection -notcontains "shaderPack=$shaderName") { throw 'A different shader is selected; keeping your newer choice.' }
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    Write-Selection @($backup.selection)
    Write-Host 'Previous shader selection restored; other Oculus settings preserved.'
    exit 0
}
if (-not (Test-Path -LiteralPath (Join-Path $mcRoot 'mods/oculus-mc1.20.1-1.8.0.jar'))) { throw 'Oculus 1.8.0 required.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Assert-OvercastPack([string]$Path) {
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $zip.GetEntry('project-y-overcast.json')
        if (-not $entry) { throw "Unrecognized experiment ZIP; keeping existing files: $Path" }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { $metadata = $reader.ReadToEnd() | ConvertFrom-Json }
        finally { $reader.Dispose() }
        if ($metadata.profile -ne $profileName -or
            $metadata.source -ne 'Hysteria-Shaders-Universal-v1.2.1.zip') { throw 'Unexpected shader provenance.' }
    } finally { $zip.Dispose() }
}
$devRoot = Split-Path -Parent $PSScriptRoot
$packPath = Join-Path $devRoot "modpack/overrides/shaderpacks/$shaderName"
$destination = Join-Path $mcRoot "shaderpacks/$shaderName"
# A new comparison pack can be added without touching the loaded pack or
# Oculus settings. All replacements and selection changes keep the closed-game guard.
$installNewVariant = $MutantTaa -and -not $Enable -and -not (Test-Path -LiteralPath $destination) -and
    (@(Read-Selection) -notcontains "shaderPack=$shaderName")
if (-not $installNewVariant) { Assert-GameClosed }
Assert-OvercastPack $packPath
if (Test-Path -LiteralPath $destination) { Assert-OvercastPack $destination }
# A sidecar overrides baked defaults. Preserve any later user edits explicitly.
if (Test-Path -LiteralPath ($destination + '.txt')) {
    Write-Host 'Existing experiment option overrides preserved; Oculus may override the baked profile.'
}
if ($MutantTaa -and -not (Test-Path -LiteralPath ($destination + '.txt'))) {
    $baseOptions = Join-Path $mcRoot 'shaderpacks/Hysteria-Project-Y-Overcast-v8.zip.txt'
    $options = if (Test-Path -LiteralPath $baseOptions) {
        Get-Content -LiteralPath $baseOptions | Where-Object { $_ -notmatch '^\s*(TAA|FXAA)(\s*[=:]\s*|\s+)' }
    }
    $options = @($options) + 'TAA=true', 'FXAA=true'
    Write-Atomic ($destination + '.txt') $utf8.GetBytes(($options -join "`n") + "`n") -CreateOnly
}
if (-not $installNewVariant) { Assert-GameClosed }
Write-Atomic $destination ([IO.File]::ReadAllBytes($packPath)) -CreateOnly:$installNewVariant
if ((Get-FileHash -LiteralPath $packPath).Hash -ne (Get-FileHash -LiteralPath $destination).Hash) {
    throw 'Installed shader checksum mismatch.'
}
if ($Enable) {
    $selection = @(Read-Selection)
    if ($selection -notcontains "shaderPack=$shaderName") {
        Write-Atomic $backupPath $utf8.GetBytes((([pscustomobject]@{ selection = $selection } | ConvertTo-Json) + "`n"))
    } elseif (-not (Test-Path -LiteralPath $backupPath)) { throw 'Selected experiment has no selection backup.' }
    Write-Selection @("shaderPack=$shaderName", 'enableShaders=true')
}
Write-Host "Installed $shaderName; enabled: $Enable"
