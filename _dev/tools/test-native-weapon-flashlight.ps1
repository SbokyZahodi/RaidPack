Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
. (Join-Path $PSScriptRoot 'file-hash.ps1')
$fixture = Join-Path ([IO.Path]::GetTempPath()) ('project-y-native-flashlight-test-' + [guid]::NewGuid().ToString('N'))
$mods = Join-Path $fixture 'minecraft/mods'
$config = Join-Path $fixture 'minecraft/config'
$utf8 = [Text.UTF8Encoding]::new($false)
New-Item -ItemType Directory -Path $mods, $config -Force | Out-Null
function Write-Mod([string]$Name, [string]$Id) {
    $path = Join-Path $mods $Name
    $zip = [IO.Compression.ZipFile]::Open($path, [IO.Compression.ZipArchiveMode]::Create)
    try {
        $entry = $zip.CreateEntry('META-INF/mods.toml')
        $writer = [IO.StreamWriter]::new($entry.Open())
        try { $writer.WriteLine('modId="' + $Id + '"') } finally { $writer.Dispose() }
    } finally { $zip.Dispose() }
}
try {
    Write-Mod 'openlights-1.20.1-1.8.3.jar' 'openlights'
    Write-Mod 'taczopenlights-1.20.1-1.1.2.jar' 'taczopenlights'
    Write-Mod 'tacz-1.20.1-1.1.8-hotfix.jar' 'tacz'
    Write-Mod 'flashlight-5.0-forge-1.20.1.jar' 'flashlight'
    foreach ($name in @('openlights-client.toml', 'taczopenlights-client.toml')) {
        [IO.File]::WriteAllText((Join-Path $config $name), 'retired=true', $utf8)
    }
    $options = Join-Path $fixture 'minecraft/options.txt'
    $cases = @(
        @{ Rows = @('key_key.taczflashierflashlights.toggle:key.keyboard.k'); Expected = 'key.keyboard.k' },
        @{ Rows = @('key_key.examplemod.weapon_flashlight:key.keyboard.f8'); Expected = 'key.keyboard.f8' },
        @{ Rows = @(); Expected = 'key.keyboard.n' },
        @{ Rows = @('key_key.examplemod.weapon_flashlight:key.keyboard.n', 'key_key.taczflashierflashlights.toggle:key.keyboard.j'); Expected = 'key.keyboard.n' },
        @{ Rows = @('key_key.taczflashierflashlights.toggle:key.keyboard.unknown'); Expected = 'key.keyboard.unknown' }
    )
    foreach ($case in $cases) {
        [IO.File]::WriteAllLines($options, @('fov:83', 'key_key.attack:key.mouse.left', 'key_key.flashlight.toggle:key.keyboard.v') + $case.Rows, $utf8)
        & (Join-Path $PSScriptRoot 'configure-weapon-flashlight.ps1') -InstancePath $fixture | Out-Null
        $rows = [IO.File]::ReadAllLines($options)
        $binding = @($rows | Where-Object { $_.StartsWith('key_key.examplemod.weapon_flashlight:') })
        if ($binding.Count -ne 1 -or $binding[0] -cne ('key_key.examplemod.weapon_flashlight:' + $case.Expected)) { throw 'Wrong native flashlight binding.' }
        if ($rows | Where-Object { $_.StartsWith('key_key.taczflashierflashlights.toggle:') }) { throw 'Retired addon key retained.' }
        foreach ($expected in @('fov:83', 'key_key.attack:key.mouse.left', 'key_key.flashlight.toggle:key.keyboard.v')) {
            if ($rows -cnotcontains $expected) { throw 'An unrelated option changed.' }
        }
        $hash = Get-ProjectYFileHash -LiteralPath $options -Algorithm SHA256
        & (Join-Path $PSScriptRoot 'configure-weapon-flashlight.ps1') -InstancePath $fixture | Out-Null
        if ($hash -ne (Get-ProjectYFileHash -LiteralPath $options -Algorithm SHA256)) { throw 'Native configuration is not idempotent.' }
    }
    foreach ($name in @('openlights-1.20.1-1.8.3.jar', 'taczopenlights-1.20.1-1.1.2.jar')) {
        if (Test-Path -LiteralPath (Join-Path $mods $name)) { throw 'Retired mod remains installed.' }
    }
    foreach ($name in @('tacz-1.20.1-1.1.8-hotfix.jar', 'flashlight-5.0-forge-1.20.1.jar')) {
        if (-not (Test-Path -LiteralPath (Join-Path $mods $name))) { throw 'An unrelated mod was removed.' }
    }
    if (@(Get-ChildItem -LiteralPath $config -File).Count -ne 0) { throw 'Retired configs retained.' }
    Write-Mod 'openlights-1.20.1-1.8.3.jar' 'another_mod'
    $rejected = $false
    try { & (Join-Path $PSScriptRoot 'configure-weapon-flashlight.ps1') -InstancePath $fixture | Out-Null }
    catch { if ($_.Exception.Message -notmatch 'Unexpected mod identity') { throw }; $rejected = $true }
    if (-not $rejected -or -not (Test-Path -LiteralPath (Join-Path $mods 'openlights-1.20.1-1.8.3.jar'))) { throw 'Unknown mod was not preserved.' }
    Write-Output 'Native flashlight migration: addon removal, key restoration, rebinding, idempotence and unrelated file preservation passed (no game started).'
} finally {
    $resolved = [IO.Path]::GetFullPath($fixture)
    $temp = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    if (-not $resolved.StartsWith($temp, [StringComparison]::OrdinalIgnoreCase) -or
            [IO.Path]::GetFileName($resolved) -notmatch '^project-y-native-flashlight-test-[a-f0-9]{32}$') { throw 'Unsafe fixture cleanup target.' }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
