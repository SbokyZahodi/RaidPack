param([string]$InstancePath)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance.' }
}
$runningGame = Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'" |
    Where-Object { $_.CommandLine -notmatch 'org\.gradle|forge_gradle|GradleWrapperMain' } |
    Where-Object { $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|bootstraplauncher|org\.prismlauncher\.EntryPoint' }
if ($runningGame) { throw 'Close Minecraft before configuring the native weapon flashlight.' }
$minecraftPath = [IO.Path]::GetFullPath((Join-Path $InstancePath 'minecraft'))
$modsPath = Join-Path $minecraftPath 'mods'
$configPath = Join-Path $minecraftPath 'config'
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$retired = @(
    @{ File = 'openlights-1.20.1-1.8.3.jar'; Id = 'openlights' },
    @{ File = 'taczopenlights-1.20.1-1.1.2.jar'; Id = 'taczopenlights' }
)
# Verify both identities before changing anything. Never remove a differently named/user mod.
foreach ($mod in $retired) {
    $path = [IO.Path]::GetFullPath((Join-Path $modsPath $mod.File))
    if ([IO.Path]::GetDirectoryName($path) -ne $modsPath) { throw 'Unsafe mod removal target.' }
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { continue }
    $zip = [IO.Compression.ZipFile]::OpenRead($path)
    try {
        $entry = $zip.GetEntry('META-INF/mods.toml')
        if ($null -eq $entry) { throw "Missing Forge metadata: $path" }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { $text = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($text -notmatch ('(?m)^\s*modId\s*=\s*"' + [regex]::Escape($mod.Id) + '"\s*$')) {
            throw "Unexpected mod identity; preserving $path"
        }
    } finally { $zip.Dispose() }
}
foreach ($mod in $retired) {
    $path = Join-Path $modsPath $mod.File
    if (Test-Path -LiteralPath $path -PathType Leaf) { Remove-Item -LiteralPath $path }
}
foreach ($name in @('openlights-client.toml', 'taczopenlights-client.toml')) {
    $path = [IO.Path]::GetFullPath((Join-Path $configPath $name))
    if ([IO.Path]::GetDirectoryName($path) -ne $configPath) { throw 'Unsafe config removal target.' }
    if (Test-Path -LiteralPath $path -PathType Leaf) { Remove-Item -LiteralPath $path }
}

$options = Join-Path $minecraftPath 'options.txt'
if (Test-Path -LiteralPath $options -PathType Leaf) {
    $lines = [IO.File]::ReadAllLines($options)
    $nativePrefix = 'key_key.examplemod.weapon_flashlight:'
    $addonPrefix = 'key_key.taczflashierflashlights.toggle:'
    $native = @($lines | Where-Object { $_.StartsWith($nativePrefix) })
    $addon = @($lines | Where-Object { $_.StartsWith($addonPrefix) })
    $binding = if ($native.Count) { $native[0].Substring($nativePrefix.Length) }
               elseif ($addon.Count) { $addon[0].Substring($addonPrefix.Length) }
               else { 'key.keyboard.n' }
    if ($addon.Count -or $native.Count -ne 1) {
        $result = @($lines | Where-Object { -not $_.StartsWith($nativePrefix) -and -not $_.StartsWith($addonPrefix) })
        $result += $nativePrefix + $binding
        [IO.File]::WriteAllLines($options, $result, [Text.UTF8Encoding]::new($false))
    }
}
Write-Output 'Native Project Y weapon flashlight configured; Open Lights addons removed. No game started.'
