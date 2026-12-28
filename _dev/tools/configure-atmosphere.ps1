param(
    [string]$InstancePath,
    [switch]$SyncOnly,
    [switch]$Restore
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($SyncOnly -and $Restore) { throw 'Use either -SyncOnly or -Restore.' }
$devRoot = Split-Path -Parent $PSScriptRoot
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
$mcRoot = [IO.Path]::GetFullPath((Join-Path $InstancePath 'minecraft'))
if (-not (Test-Path -LiteralPath (Join-Path $InstancePath 'mmc-pack.json'))) {
    throw "Prism instance not found: $InstancePath"
}
$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    ($_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient')
}
if ($runningGame) { throw 'Close Minecraft before changing the atmosphere profile.' }
$utf8 = New-Object Text.UTF8Encoding($false)
$manifest = Get-Content -LiteralPath (Join-Path $devRoot 'modpack/catalog/atmosphere.json') -Raw | ConvertFrom-Json
$backupPath = Join-Path $mcRoot 'project-y-atmosphere-backup.json'
$packName = 'Project_Y_Atmosphere.zip'
$shaderName = 'Hysteria-Shaders-Universal-v1.2.1.zip'
$shaderFogEntry = 'shaders/include/fog/air_fog_vl.glsl'
$shaderFogBackup = Join-Path $mcRoot 'project-y-hysteria-fog-backup.json'
$relativeConfigs = @(
    'config/sound_physics_remastered/soundphysics.properties',
    'config/sound_physics_remastered/sound_rates.properties',
    'config/sound_physics_remastered/reflectivity.properties',
    'config/sound_physics_remastered/occlusion.properties',
    "shaderpacks/$shaderName.txt",
    "resourcepacks/$packName"
)

function Resolve-McFile([string]$RelativePath) {
    $fullPath = [IO.Path]::GetFullPath((Join-Path $mcRoot $RelativePath))
    if (-not $fullPath.StartsWith($mcRoot.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Path escapes the Minecraft directory: $RelativePath"
    }
    return $fullPath
}

function Write-Utf8([string]$Path, [string]$Content) {
    [IO.Directory]::CreateDirectory((Split-Path -Parent $Path)) | Out-Null
    [IO.File]::WriteAllText($Path, $Content, $utf8)
}

function Set-TextOptions([string]$Path, [System.Collections.IDictionary]$Values, [string]$Separator) {
    $lines = if (Test-Path -LiteralPath $Path) { @(Get-Content -LiteralPath $Path) } else { @() }
    foreach ($key in $Values.Keys) {
        $pattern = '^' + [Regex]::Escape($key + $Separator)
        $lines = @($lines | Where-Object { $_ -notmatch $pattern })
        $lines += $key + $Separator + $Values[$key]
    }
    Write-Utf8 $Path (($lines -join "`n") + "`n")
}

# Edit one ZIP entry in memory, preserving every unrelated local shader change.
function Set-ShaderFogEntry([string]$ShaderPath, [byte[]]$Content) {
    $memory = New-Object IO.MemoryStream
    try {
        $originalBytes = [IO.File]::ReadAllBytes($ShaderPath)
        $memory.Write($originalBytes, 0, $originalBytes.Length)
        $memory.Position = 0
        $zip = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            $entry = $zip.GetEntry($shaderFogEntry)
            $timestamp = $entry.LastWriteTime
            $entry.Delete()
            $replacement = $zip.CreateEntry($shaderFogEntry, [IO.Compression.CompressionLevel]::Optimal)
            $replacement.LastWriteTime = $timestamp
            $entryStream = $replacement.Open()
            try { $entryStream.Write($Content, 0, $Content.Length) }
            finally { $entryStream.Dispose() }
        } finally { $zip.Dispose() }
        # Atomic replacement: an interrupted write cannot leave a truncated shader.
        $temporary = $ShaderPath + '.project-y-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $ShaderPath, [NullString]::Value)
        } finally {
            if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary }
        }
    } finally { $memory.Dispose() }
}

function Read-ShaderFogEntry([string]$ShaderPath) {
    $zip = [IO.Compression.ZipFile]::OpenRead($ShaderPath)
    try {
        $entry = $zip.GetEntry($shaderFogEntry)
        if (-not $entry) { throw "Missing Hysteria fog source: $shaderFogEntry" }
        $memory = New-Object IO.MemoryStream
        $entryStream = $entry.Open()
        try { $entryStream.CopyTo($memory); return ,$memory.ToArray() }
        finally { $entryStream.Dispose(); $memory.Dispose() }
    } finally { $zip.Dispose() }
}

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

if ($Restore) {
    & (Join-Path $PSScriptRoot 'configure-hysteria-armor.ps1') -InstancePath $InstancePath -Restore
    & (Join-Path $PSScriptRoot 'configure-hysteria-particles.ps1') -InstancePath $InstancePath -Restore
    & (Join-Path $PSScriptRoot 'configure-hysteria-headlamp.ps1') -InstancePath $InstancePath -Restore
    & (Join-Path $PSScriptRoot 'configure-hysteria-underground.ps1') -InstancePath $InstancePath -Restore
    & (Join-Path $PSScriptRoot 'configure-foliage.ps1') -InstancePath $InstancePath -Restore
    if (Test-Path -LiteralPath $shaderFogBackup) {
        $fogBackup = Get-Content -LiteralPath $shaderFogBackup -Raw | ConvertFrom-Json
        $shaderPath = Resolve-McFile "shaderpacks/$shaderName"
        $current = [Convert]::ToBase64String((Read-ShaderFogEntry $shaderPath))
        if ($current -eq $fogBackup.patched) {
            Set-ShaderFogEntry $shaderPath ([Convert]::FromBase64String($fogBackup.original))
        } elseif ($current -ne $fogBackup.original) {
            throw 'Hysteria fog was edited after patching; refusing to overwrite those changes during restore.'
        }
    }
    $backup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    foreach ($entry in $backup.files) {
        $target = Resolve-McFile $entry.path
        if ($null -eq $entry.content) {
            if (Test-Path -LiteralPath $target -PathType Leaf) { Remove-Item -LiteralPath $target }
        } else {
            [IO.Directory]::CreateDirectory((Split-Path -Parent $target)) | Out-Null
            [IO.File]::WriteAllBytes($target, [Convert]::FromBase64String($entry.content))
        }
    }
    Write-Host 'Atmosphere settings restored from the first-install backup.'
    exit 0
}

if (-not $SyncOnly) {
    $pack = Get-Content -LiteralPath (Join-Path $InstancePath 'mmc-pack.json') -Raw | ConvertFrom-Json
    if (-not ($pack.components | Where-Object { $_.uid -eq 'net.minecraft' -and $_.version -eq $manifest.minecraft })) {
        throw 'This atmosphere profile requires Minecraft 1.20.1.'
    }
    if (-not ($pack.components | Where-Object { $_.uid -eq 'net.minecraftforge' })) { throw 'Forge is required.' }
    foreach ($required in @('embeddium-0.3.31+mc1.20.1.jar', 'oculus-mc1.20.1-1.8.0.jar')) {
        if (-not (Test-Path -LiteralPath (Resolve-McFile "mods/$required"))) { throw "Missing $required" }
    }
    if (-not (Test-Path -LiteralPath $backupPath)) {
        $paths = @('options.txt', 'config/oculus.properties') + $relativeConfigs +
            @($manifest.files | Where-Object { $_.path -like 'mods/*' } | ForEach-Object path)
        $files = foreach ($relative in $paths) {
            $target = Resolve-McFile $relative
            $content = if (Test-Path -LiteralPath $target -PathType Leaf) {
                [Convert]::ToBase64String([IO.File]::ReadAllBytes($target))
            } else { $null }
            [pscustomobject]@{ path = $relative; content = $content }
        }
        Write-Utf8 $backupPath (([pscustomobject]@{ profile = $manifest.profile; files = @($files) } | ConvertTo-Json -Depth 5) + "`n")
    }
    foreach ($file in $manifest.files) {
        $target = Resolve-McFile $file.path
        if (-not (Test-Path -LiteralPath $target)) {
            [IO.Directory]::CreateDirectory((Split-Path -Parent $target)) | Out-Null
            Invoke-WebRequest -Uri $file.url -OutFile $target -UseBasicParsing
        }
        $hash = (Get-FileHash -LiteralPath $target -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($hash -ne $file.sha512) {
            if ($file.path -like 'shaderpacks/*') {
                Write-Warning "Preserving locally modified shader: $($file.path)"
            } else { throw "SHA512 mismatch: $target" }
        }
    }
}

# The stock shader couples atmospheric fog and sharp sunlight shafts. Keep its
# rain scattering and extinction intact; soften only the dry-weather sun term.
$shaderPath = Resolve-McFile "shaderpacks/$shaderName"
if (Test-Path -LiteralPath $shaderPath) {
    $originalFog = Read-ShaderFogEntry $shaderPath
    $fogText = $utf8.GetString($originalFog)
    $anchor = "`tlight_sun[0] *= air_fog_coeff[0][0];`n`tlight_sun[1] *= air_fog_coeff[0][1];"
    $replacement = "`t// Project Y: quiet sunlight shafts, original full-rain scattering.`n" +
        "`tfloat project_y_sun_fog = mix(0.12, 1.0, clamp(rainStrength, 0.0, 1.0));`n" +
        "`tlight_sun[0] *= air_fog_coeff[0][0] * project_y_sun_fog;`n" +
        "`tlight_sun[1] *= air_fog_coeff[0][1] * project_y_sun_fog;"
    if ($fogText.Contains($replacement)) {
        if (-not (Test-Path -LiteralPath $shaderFogBackup)) { throw 'Patched Hysteria fog has no rollback backup.' }
        Write-Host 'Hysteria dry-weather fog patch already applied.'
    } else {
        if (-not $fogText.Contains($anchor)) { throw 'Unrecognized Hysteria fog source; no shader files changed.' }
        $patchedFog = $utf8.GetBytes($fogText.Replace($anchor, $replacement))
        if (-not (Test-Path -LiteralPath $shaderFogBackup)) {
            Write-Utf8 $shaderFogBackup (([pscustomobject]@{
                original = [Convert]::ToBase64String($originalFog)
                patched = [Convert]::ToBase64String($patchedFog)
            } | ConvertTo-Json) + "`n")
        } else {
            $fogBackup = Get-Content -LiteralPath $shaderFogBackup -Raw | ConvertFrom-Json
            if ([Convert]::ToBase64String($originalFog) -ne $fogBackup.original -or
                [Convert]::ToBase64String($patchedFog) -ne $fogBackup.patched) {
                throw 'Existing fog backup describes a different shader; refusing to overwrite it.'
            }
        }
        Set-ShaderFogEntry $shaderPath $patchedFog
        Write-Host 'Hysteria sunlight shafts softened; full-rain fog preserved.'
    }
}

# Rebuild independently of the game; only this installer touches instance settings.
& (Join-Path $PSScriptRoot 'configure-hysteria-armor.ps1') -InstancePath $InstancePath
& (Join-Path $PSScriptRoot 'configure-hysteria-particles.ps1') -InstancePath $InstancePath
& (Join-Path $PSScriptRoot 'configure-hysteria-headlamp.ps1') -InstancePath $InstancePath
& (Join-Path $PSScriptRoot 'configure-hysteria-underground.ps1') -InstancePath $InstancePath
& (Join-Path $PSScriptRoot 'configure-foliage.ps1') -InstancePath $InstancePath
& (Join-Path $PSScriptRoot 'build-atmosphere-pack.ps1')

foreach ($relative in $relativeConfigs) {
    $target = Resolve-McFile $relative
    [IO.Directory]::CreateDirectory((Split-Path -Parent $target)) | Out-Null
    Copy-Item -LiteralPath (Join-Path $devRoot "modpack/overrides/$relative") -Destination $target -Force
}
if (-not $SyncOnly) {
    Set-TextOptions (Resolve-McFile 'config/oculus.properties') ([ordered]@{
        shaderPack = $shaderName
        enableShaders = 'true'
        maxShadowRenderDistance = '8'
    }) '='
    $optionsPath = Resolve-McFile 'options.txt'
    $line = Get-Content -LiteralPath $optionsPath | Where-Object { $_ -match '^resourcePacks:' } | Select-Object -First 1
    if (-not $line) { throw 'resourcePacks entry missing in options.txt.' }
    $decodedPacks = ConvertFrom-Json -InputObject $line.Substring('resourcePacks:'.Length)
    $packs = @($decodedPacks | ForEach-Object { [string]$_ })
    $packs = @($packs | Where-Object { $_ -ne "file/$packName" }) + "file/$packName"
    Set-TextOptions $optionsPath ([ordered]@{
        resourcePacks = (ConvertTo-Json -InputObject $packs -Compress)
        soundCategory_weather = '0.55'
        soundCategory_ambient = '0.75'
    }) ':'
}
Write-Host 'Project Y atmosphere profile copied.'
if (-not $SyncOnly) { Write-Host "Enabled $shaderName and $packName. Backup: $backupPath" }
