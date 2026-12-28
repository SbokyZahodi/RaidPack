param([string]$InstancePath, [string]$Validator)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}

$shaderDir = Join-Path $InstancePath 'minecraft/shaderpacks'
$packNames = @('Hysteria-Shaders-Universal-v1.2.1.zip', 'Hysteria-Project-Y-Overcast-v8-Mutant-TAA.zip')
$expectedChanged = @(
    'shaders/block.properties',
    'shaders/include/light/shadows.glsl',
    'shaders/program/composite0.glsl'
)
$installer = Join-Path $PSScriptRoot 'configure-hysteria-underground.ps1'
$tempBase = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$testRoot = Join-Path $tempBase ('projecty-underground-test-' + [guid]::NewGuid().ToString('N'))
$utf8 = [Text.UTF8Encoding]::new($false)

function Read-ZipMap([string]$Path) {
    $entries = @{}
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        foreach ($entry in $zip.Entries) {
            $memory = [IO.MemoryStream]::new()
            $stream = $entry.Open()
            try { $stream.CopyTo($memory); $entries[$entry.FullName] = [Convert]::ToBase64String($memory.ToArray()) }
            finally { $stream.Dispose(); $memory.Dispose() }
        }
    } finally { $zip.Dispose() }
    return $entries
}

function Run-Script([string[]]$Arguments, [switch]$ExpectFailure) {
    $savedPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $output = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $installer @Arguments 2>&1; $exitCode = $LASTEXITCODE }
    finally { $ErrorActionPreference = $savedPref }
    if ($ExpectFailure) {
        if ($exitCode -eq 0) { throw "Expected failure for args: $($Arguments -join ' ')" }
    } elseif ($exitCode -ne 0) {
        throw ($output -join "`n")
    }
    return ($output -join "`n")
}

function Assert-PreprocessorBalanced([string]$Text, [string]$Label) {
    $depth = 0
    foreach ($line in ($Text -split "`n")) {
        $t = $line.Trim()
        if ($t -match '^#if\b|^#ifdef\b|^#ifndef\b') { $depth++ }
        elseif ($t -match '^#endif\b') {
            $depth--
            if ($depth -lt 0) { throw "Negative #if/#endif balance in $Label" }
        }
    }
    if ($depth -ne 0) { throw "Unbalanced #if/#endif ($depth) in $Label" }

    $brace = 0
    $inLineComment = $false
    $clean = [Regex]::Replace($Text, '/\*[\s\S]*?\*/', '')
    foreach ($line in ($clean -split "`n")) {
        $code = [Regex]::Replace($line, '//.*$', '')
        if ($code.Trim().StartsWith('#')) { continue }
        foreach ($ch in $code.ToCharArray()) {
            if ($ch -eq '{') { $brace++ }
            elseif ($ch -eq '}') {
                $brace--
                if ($brace -lt 0) { throw "Negative brace balance in $Label" }
            }
        }
    }
    if ($brace -ne 0) { throw "Unbalanced braces ($brace) in $Label" }
}

$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
}

try {
    [IO.Directory]::CreateDirectory($testRoot) | Out-Null

    foreach ($packName in $packNames) {
        $sourceZip = Join-Path $shaderDir $packName
        if (-not (Test-Path -LiteralPath $sourceZip)) { continue }

        $copyZip = Join-Path $testRoot $packName
        Copy-Item -LiteralPath $sourceZip -Destination $copyZip
        $before = Read-ZipMap $copyZip

        Run-Script @('-TargetZip', $copyZip) | Out-Null
        $after = Read-ZipMap $copyZip

        $changed = @($before.Keys | Where-Object { $before[$_] -cne $after[$_] } | Sort-Object)
        if (($changed -join ',') -cne ($expectedChanged -join ',') -or $after.Count -ne $before.Count) {
            throw "Unexpected changed entries in ${packName}: $($changed -join ', ')"
        }

        $shadowsText = $utf8.GetString([Convert]::FromBase64String($after['shaders/include/light/shadows.glsl']))
        $comp0Text = $utf8.GetString([Convert]::FromBase64String($after['shaders/program/composite0.glsl']))
        $bpText = $utf8.GetString([Convert]::FromBase64String($after['shaders/block.properties']))

        if (-not $shadowsText.Contains('projecty_sky_mask') -or -not $shadowsText.Contains('sss_depth = 1000.0;')) {
            throw "Missing underground shadow/SSS guard in $packName"
        }
        if (-not $comp0Text.Contains('projecty_vl_sky')) {
            throw "Missing underground VL guard in $packName"
        }
        if ($bpText -match '(?m)^block\.10008\s*=.*\bpacked_ice\b') {
            throw "packed_ice still in block.10008 in $packName"
        }
        if ($bpText -match '(?m)^block\.10015\s*=.*\b(gray_wool|magenta_wool|green_wool|white_wool)\b') {
            throw "Opaque wool still in block.10015 in $packName"
        }
        if ($bpText -notmatch '(?m)^block\.10015\s*=.*\bpurple_wool\b') {
            throw "purple_wool glass-block SSS entry missing in $packName"
        }
        Assert-PreprocessorBalanced $shadowsText "$packName/shadows.glsl"
        Assert-PreprocessorBalanced $comp0Text "$packName/composite0.glsl"

        # Idempotence on -TargetZip
        $hash1 = (Get-FileHash -LiteralPath $copyZip).Hash
        Run-Script @('-TargetZip', $copyZip) | Out-Null
        if ((Get-FileHash -LiteralPath $copyZip).Hash -ne $hash1) {
            throw "Second -TargetZip run modified $packName"
        }

        if ($Validator) {
            & py -3 (Join-Path $PSScriptRoot 'build-hysteria-overcast.py') --validate-pack $copyZip --distant-horizons --validator $Validator
            if ($LASTEXITCODE -ne 0) { throw "GLSL validation failed for $packName" }
        }
        Write-Host "Verified -TargetZip patch & GLSL invariants for $packName"
    }

    # Test instance-mode behavior (guard when game is open; full apply/restore cycle when game is closed)
    $fakeInstance = Join-Path $testRoot 'fake-instance'
    $fakeShaderDir = Join-Path $fakeInstance 'minecraft/shaderpacks'
    [IO.Directory]::CreateDirectory($fakeShaderDir) | Out-Null
    [IO.File]::WriteAllText((Join-Path $fakeInstance 'mmc-pack.json'), '{}', $utf8)
    $sourceBase = Join-Path $shaderDir $packNames[0]
    $fakeBase = Join-Path $fakeShaderDir $packNames[0]
    Copy-Item -LiteralPath $sourceBase -Destination $fakeBase
    $origHash = (Get-FileHash -LiteralPath $fakeBase).Hash

    if ($runningGame) {
        Run-Script @('-InstancePath', $fakeInstance) -ExpectFailure | Out-Null
        Run-Script @('-TargetZip', $fakeBase) -ExpectFailure | Out-Null
        if ((Get-FileHash -LiteralPath $fakeBase).Hash -ne $origHash) {
            throw 'Running-game guard failed and modified shaderpack!'
        }
        Write-Host 'Verified running-game guard: instance shaderpacks untouched while Minecraft is open.'
    } else {
        $origMap = Read-ZipMap $fakeBase
        Run-Script @('-InstancePath', $fakeInstance) | Out-Null
        $patchedHash = (Get-FileHash -LiteralPath $fakeBase).Hash
        Run-Script @('-InstancePath', $fakeInstance) | Out-Null
        if ((Get-FileHash -LiteralPath $fakeBase).Hash -ne $patchedHash) {
            throw 'Second instance-mode run rewrote the shaderpack.'
        }
        Run-Script @('-InstancePath', $fakeInstance, '-Restore') | Out-Null
        $restoredMap = Read-ZipMap $fakeBase
        foreach ($k in $origMap.Keys) {
            if ($origMap[$k] -cne $restoredMap[$k]) { throw "Restore mismatch for $k" }
        }
        Write-Host 'Verified full instance apply, idempotence, and exact byte-for-byte restore.'
    }

    Write-Host 'Underground lighting patch tests PASSED. Live instance untouched; no game started.'
} finally {
    if (Test-Path -LiteralPath $testRoot) {
        Remove-Item -LiteralPath $testRoot -Recurse -Force
    }
}
