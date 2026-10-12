param(
    [Parameter(Mandatory = $true)]
    [string]$InstancePath
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'file-hash.ps1')
$runningGame = Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'java.exe'" |
    Where-Object { $_.CommandLine -match 'minecraft|bootstraplauncher' }
if ($runningGame) { throw 'Close Minecraft before installing weapon lighting.' }

$manifestPath = Join-Path $PSScriptRoot '..\modpack\catalog\weapon-lighting.json'
$presetPath = Join-Path $PSScriptRoot '..\modpack\overrides\config\taczopenlights-client.toml'
$manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
$minecraftPath = Join-Path $InstancePath 'minecraft'
$modsPath = Join-Path $minecraftPath 'mods'
$configPath = Join-Path $minecraftPath 'config'
New-Item -ItemType Directory -Path $modsPath, $configPath -Force | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem

foreach ($file in $manifest.files) {
    $target = Join-Path $minecraftPath $file.path
    if (-not (Test-Path -LiteralPath $target -PathType Leaf)) {
        # Download alongside the destination; verify before publishing a loadable JAR.
        $partial = $target + '.projecty-download'
        if (Test-Path -LiteralPath $partial) { throw "Existing download must be inspected: $partial" }
        try {
            Invoke-WebRequest -Uri $file.url -OutFile $partial -UseBasicParsing
            if ((Get-ProjectYFileHash -LiteralPath $partial -Algorithm SHA512) -ine $file.sha512) {
                throw "Checksum mismatch for $($file.name)"
            }
            Move-Item -LiteralPath $partial -Destination $target
        } finally {
            if (Test-Path -LiteralPath $partial) { Remove-Item -LiteralPath $partial -Force }
        }
    }
    if ((Get-ProjectYFileHash -LiteralPath $target -Algorithm SHA512) -ine $file.sha512) {
        throw "Installed file differs from the pinned release: $target"
    }
    $archive = [IO.Compression.ZipFile]::OpenRead($target)
    try {
        $entry = $archive.GetEntry('META-INF/mods.toml')
        if ($null -eq $entry) { throw "Missing Forge metadata: $target" }
        $reader = [IO.StreamReader]::new($entry.Open())
        try { $metadata = $reader.ReadToEnd() } finally { $reader.Dispose() }
        if ($metadata -notmatch ('modId\s*=\s*"' + [regex]::Escape($file.modId) + '"') -or
            $metadata -notmatch ('version\s*=\s*"' + [regex]::Escape($file.version) + '"')) {
            throw "Unexpected mod identity in $target"
        }
    } finally { $archive.Dispose() }
    Write-Output "Verified $($file.name) $($file.version)"
}

Copy-Item -LiteralPath $presetPath -Destination (Join-Path $configPath 'taczopenlights-client.toml') -Force

# Keep the existing Project Y flashlight binding on first migration. Preserve a
# user's later native-addon binding instead of resetting it on every build.
$optionsPath = Join-Path $minecraftPath 'options.txt'
if (Test-Path -LiteralPath $optionsPath -PathType Leaf) {
    $lines = [IO.File]::ReadAllLines($optionsPath)
    $oldPrefix = 'key_key.examplemod.weapon_flashlight:'
    $newPrefix = 'key_key.taczflashierflashlights.toggle:'
    $nativeBinding = @($lines | Where-Object { $_.StartsWith($newPrefix) })
    $oldBinding = @($lines | Where-Object { $_.StartsWith($oldPrefix) })
    $changed = $oldBinding.Count -gt 0
    $result = @($lines | Where-Object { -not $_.StartsWith($oldPrefix) })
    if ($nativeBinding.Count -eq 0) {
        $binding = if ($oldBinding.Count -gt 0) { $oldBinding[0].Substring($oldPrefix.Length) } else { 'key.keyboard.n' }
        $result += $newPrefix + $binding
        $changed = $true
    }
    if ($changed) { [IO.File]::WriteAllLines($optionsPath, $result, [Text.UTF8Encoding]::new($false)) }
    Write-Output 'Weapon-light binding migrated; existing addon rebinding preserved.'
}

Write-Output 'Project Y weapon lighting installed. No game was launched.'
