param([Parameter(Mandatory = $true)][string]$InstancePath)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'file-hash.ps1')
$manifest = Get-Content -LiteralPath (Join-Path $PSScriptRoot '..\modpack\catalog\weapon-lighting.json') -Raw | ConvertFrom-Json
$fixtureRoot = Join-Path ([IO.Path]::GetTempPath()) ('project-y-weapon-lighting-test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path (Join-Path $fixtureRoot 'minecraft\mods') -Force | Out-Null
$utf8 = [Text.UTF8Encoding]::new($false)
try {
    foreach ($file in $manifest.files) {
        Copy-Item -LiteralPath (Join-Path (Join-Path $InstancePath 'minecraft') $file.path) `
            -Destination (Join-Path (Join-Path $fixtureRoot 'minecraft') $file.path)
    }
    $options = Join-Path $fixtureRoot 'minecraft\options.txt'
    $cases = @(
        @{ Rows = @('key_key.examplemod.weapon_flashlight:key.keyboard.n'); Expected = 'key.keyboard.n' },
        @{ Rows = @('key_key.examplemod.weapon_flashlight:key.keyboard.f8'); Expected = 'key.keyboard.f8' },
        @{ Rows = @(); Expected = 'key.keyboard.n' },
        @{ Rows = @('key_key.taczflashierflashlights.toggle:key.keyboard.k'); Expected = 'key.keyboard.k' },
        @{ Rows = @('key_key.examplemod.weapon_flashlight:key.keyboard.n', 'key_key.taczflashierflashlights.toggle:key.keyboard.j'); Expected = 'key.keyboard.j' }
    )
    foreach ($case in $cases) {
        [IO.File]::WriteAllLines($options, @('fov:83', 'key_key.attack:key.mouse.left') + $case.Rows, $utf8)
        & (Join-Path $PSScriptRoot 'install-weapon-lighting.ps1') -InstancePath $fixtureRoot | Out-Null
        $rows = [IO.File]::ReadAllLines($options)
        $binding = @($rows | Where-Object { $_.StartsWith('key_key.taczflashierflashlights.toggle:') })
        if ($binding.Count -ne 1 -or $binding[0] -cne ('key_key.taczflashierflashlights.toggle:' + $case.Expected)) {
            throw 'Incorrect flashlight binding migration'
        }
        if ($rows -cnotcontains 'fov:83' -or $rows -cnotcontains 'key_key.attack:key.mouse.left') { throw 'Unrelated option changed' }
        if ($rows | Where-Object { $_.StartsWith('key_key.examplemod.weapon_flashlight:') }) { throw 'Obsolete key retained' }
        $before = Get-ProjectYFileHash -LiteralPath $options -Algorithm SHA256
        & (Join-Path $PSScriptRoot 'install-weapon-lighting.ps1') -InstancePath $fixtureRoot | Out-Null
        if ($before -ne (Get-ProjectYFileHash -LiteralPath $options -Algorithm SHA256)) { throw 'Installer is not idempotent' }
    }
    $preset = Join-Path $PSScriptRoot '..\modpack\overrides\config\taczopenlights-client.toml'
    $installedConfig = Join-Path $fixtureRoot 'minecraft\config\taczopenlights-client.toml'
    if ((Get-ProjectYFileHash -LiteralPath $preset) -ne (Get-ProjectYFileHash -LiteralPath $installedConfig)) { throw 'Wrong emitter config installed' }

    # A mismatched existing jar must be rejected and preserved for inspection.
    $badJar = Join-Path (Join-Path $fixtureRoot 'minecraft') $manifest.files[0].path
    [IO.File]::WriteAllText($badJar, 'corrupted fixture', $utf8)
    $rejected = $false
    try { & (Join-Path $PSScriptRoot 'install-weapon-lighting.ps1') -InstancePath $fixtureRoot | Out-Null }
    catch { if ($_.Exception.Message -notmatch 'differs from the pinned release') { throw }; $rejected = $true }
    if (-not $rejected -or [IO.File]::ReadAllText($badJar) -ne 'corrupted fixture') { throw 'Corrupt jar was silently replaced' }
    Write-Output 'Weapon-light installer: binding migration, rebinding preservation, idempotence, presets and checksum rejection passed (no game started).'
} finally {
    $resolved = [IO.Path]::GetFullPath($fixtureRoot)
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    if (-not $resolved.StartsWith($tempRoot, [StringComparison]::OrdinalIgnoreCase) -or
        [IO.Path]::GetFileName($resolved) -notmatch '^project-y-weapon-lighting-test-[a-f0-9]{32}$') {
        throw "Unsafe fixture cleanup target: $resolved"
    }
    Remove-Item -LiteralPath $resolved -Recurse -Force
}
