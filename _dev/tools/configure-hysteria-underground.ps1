param(
    [string]$InstancePath,
    [string]$TargetZip,
    [switch]$Restore
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($TargetZip -and $Restore) { throw 'Cannot combine -TargetZip and -Restore.' }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$utf8 = [Text.UTF8Encoding]::new($false)
$shadowsEntry = 'shaders/include/light/shadows.glsl'
$composite0Entry = 'shaders/program/composite0.glsl'
$blockPropsEntry = 'shaders/block.properties'
$entryNames = @($shadowsEntry, $composite0Entry, $blockPropsEntry)

function Read-ZipEntry([string]$ZipPath, [string]$EntryName) {
    $archive = [IO.Compression.ZipFile]::OpenRead($ZipPath)
    try {
        $entry = $archive.GetEntry($EntryName)
        if (-not $entry) { return $null }
        $memory = [IO.MemoryStream]::new()
        $stream = $entry.Open()
        try { $stream.CopyTo($memory); return ,$memory.ToArray() }
        finally { $stream.Dispose(); $memory.Dispose() }
    } finally { $archive.Dispose() }
}

function Write-ZipEntries([string]$ZipPath, [hashtable]$Updates) {
    $memory = [IO.MemoryStream]::new()
    try {
        $bytes = [IO.File]::ReadAllBytes($ZipPath)
        $memory.Write($bytes, 0, $bytes.Length)
        $memory.Position = 0
        $archive = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            foreach ($key in $Updates.Keys) {
                $existing = $archive.GetEntry($key)
                $timestamp = if ($existing) { $existing.LastWriteTime } else { [DateTimeOffset]::UtcNow }
                if ($existing) { $existing.Delete() }
                $entry = $archive.CreateEntry($key, [IO.Compression.CompressionLevel]::Optimal)
                $entry.LastWriteTime = $timestamp
                $stream = $entry.Open()
                $content = [byte[]]$Updates[$key]
                try { $stream.Write($content, 0, $content.Length) } finally { $stream.Dispose() }
            }
        } finally { $archive.Dispose() }
        $temporary = $ZipPath + '.underground-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $ZipPath, [NullString]::Value)
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    } finally { $memory.Dispose() }
}

function Replace-Once([string]$Source, [string]$Anchor, [string]$Replacement, [string]$Label) {
    $count = [Regex]::Matches($Source, [Regex]::Escape($Anchor)).Count
    if ($count -ne 1) {
        throw "Unrecognized Hysteria source ($Label, matches=$count)."
    }
    return $Source.Replace($Anchor, $Replacement)
}

function Build-PatchedShadows([byte[]]$OriginalBytes, [string]$PackName) {
    $raw = $utf8.GetString($OriginalBytes)
    $newline = if ($raw.Contains("`r`n")) { "`r`n" } else { "`n" }
    $src = $raw.Replace("`r`n", "`n")

    $a1 = "`tsss_depth = 0.0;`n`tdistance_fade = 0.0;"
    $r1 = @"
	sss_depth = 0.0;
	distance_fade = 0.0;

#if defined WORLD_OVERWORLD
	// Project Y: prevent sunlight/moonlight and SSS from leaking underground
	// when low sun rays escape shadowDistance where solid rock has no inner faces.
	float projecty_sky_mask = smoothstep(0.015, 0.065, skylight);
	if (projecty_sky_mask <= 0.0) {
		sss_depth = 1000.0;
		return vec3(0.0);
	}
#endif
"@.Replace("`r`n", "`n")
    $src = Replace-Once $src $a1 $r1 "$PackName shadows.glsl entry guard"

    $a2 = "`tif (distance_fade >= 1.0) return vec3(distant_shadow * cloud_shadows);`n`n`tdistant_shadow = ((1.0 - distance_fade) + distance_fade * distant_shadow);`n`n#if defined WORLD_OVERWORLD `n`tdistant_shadow *= cloud_shadows;`n#endif"
    $a2Alt = $a2.Replace("#if defined WORLD_OVERWORLD `n", "#if defined WORLD_OVERWORLD`n")
    $r2 = @"
	if (distance_fade >= 1.0) {
#if defined WORLD_OVERWORLD
		sss_depth += (1.0 - projecty_sky_mask) * 20.0;
		return vec3(distant_shadow * cloud_shadows * projecty_sky_mask);
#else
		return vec3(distant_shadow * cloud_shadows);
#endif
	}

	distant_shadow = ((1.0 - distance_fade) + distance_fade * distant_shadow);

#if defined WORLD_OVERWORLD
	distant_shadow *= cloud_shadows * projecty_sky_mask;
#endif
"@.Replace("`r`n", "`n")
    if ($src.Contains($a2)) {
        $src = Replace-Once $src $a2 $r2 "$PackName shadows.glsl distant_shadow mask"
    } else {
        $src = Replace-Once $src $a2Alt $r2 "$PackName shadows.glsl distant_shadow mask"
    }

    $a3 = "`t// SSS depth computed together with blocker depth`n`tsss_depth = mix(blocker_search_result.y, sss_depth, distance_fade);"
    $r3 = @"
	// SSS depth computed together with blocker depth
	sss_depth = mix(blocker_search_result.y, sss_depth, distance_fade);
#if defined WORLD_OVERWORLD
	sss_depth += (1.0 - projecty_sky_mask) * 20.0;
#endif
"@.Replace("`r`n", "`n")
    $src = Replace-Once $src $a3 $r3 "$PackName shadows.glsl sss_depth mask"

    if ($newline -ne "`n") { $src = $src.Replace("`n", $newline) }
    return ,$utf8.GetBytes($src)
}

function Build-PatchedComposite0([byte[]]$OriginalBytes, [string]$PackName) {
    $raw = $utf8.GetString($OriginalBytes)
    $newline = if ($raw.Contains("`r`n")) { "`r`n" } else { "`n" }
    $src = $raw.Replace("`r`n", "`n")

    $anchor = "`t`t`t#if defined WORLD_OVERWORLD`n`t`t`tmat2x3 fog = raymarch_air_fog(world_start_pos, world_end_pos, depth0 == 1.0, skylight, dither);"
    $replacement = @"
			#if defined WORLD_OVERWORLD
			// Project Y: suppress outdoor sunlight fog scattering deep underground
			// while keeping shafts visible whenever either the camera or target sees skylight.
			float projecty_vl_sky = (depth0 == 1.0) ? 1.0 : smoothstep(0.015, 0.065, max(eye_skylight, skylight));
			mat2x3 fog = mat2x3(vec3(0.0), vec3(1.0));
			if (projecty_vl_sky > 0.0) {
				fog = raymarch_air_fog(world_start_pos, world_end_pos, depth0 == 1.0, skylight, dither);
				fog[0] *= projecty_vl_sky;
				fog[1] = mix(vec3(1.0), fog[1], projecty_vl_sky);
			}
"@.Replace("`r`n", "`n")
    $src = Replace-Once $src $anchor $replacement "$PackName composite0.glsl VL skylight guard"

    if ($newline -ne "`n") { $src = $src.Replace("`n", $newline) }
    return ,$utf8.GetBytes($src)
}

function Build-PatchedBlockProperties([byte[]]$OriginalBytes, [string]$PackName) {
    $raw = $utf8.GetString($OriginalBytes)
    $newline = if ($raw.Contains("`r`n")) { "`r`n" } else { "`n" }
    $src = $raw.Replace("`r`n", "`n")

    # In STALKER_X256_PACK, packed_ice is matte white ceiling plaster (not translucent ice),
    # and opaque *_wool blocks (except purple_wool glass blocks) are concrete/plaster/metal.
    $src = Replace-Once $src 'block.10008 = ice blue_ice packed_ice' 'block.10008 = ice blue_ice' "$PackName block.properties packed_ice"
    $woolAnchor = 'block.10015 = cobweb white_wool orange_wool magenta_wool light_blue_wool yellow_wool lime_wool pink_wool gray_wool light_gray_wool cyan_wool purple_wool blue_wool brown_wool green_wool red_wool black_wool '
    $woolReplacement = 'block.10015 = cobweb purple_wool '
    $src = Replace-Once $src $woolAnchor $woolReplacement "$PackName block.properties wool SSS"

    if ($newline -ne "`n") { $src = $src.Replace("`n", $newline) }
    return ,$utf8.GetBytes($src)
}

function Build-PatchedEntry([string]$EntryName, [byte[]]$OriginalBytes, [string]$PackName) {
    switch ($EntryName) {
        $shadowsEntry    { return ,(Build-PatchedShadows $OriginalBytes $PackName) }
        $composite0Entry { return ,(Build-PatchedComposite0 $OriginalBytes $PackName) }
        $blockPropsEntry { return ,(Build-PatchedBlockProperties $OriginalBytes $PackName) }
        default          { throw "Unexpected entry: $EntryName" }
    }
}

function Test-AlreadyPatched([string]$EntryName, [byte[]]$CurrentBytes) {
    $text = $utf8.GetString($CurrentBytes)
    switch ($EntryName) {
        $shadowsEntry    { return $text.Contains('projecty_sky_mask') }
        $composite0Entry { return $text.Contains('projecty_vl_sky') }
        $blockPropsEntry { return ($text.Contains("block.10008 = ice blue_ice`n") -or $text.Contains("block.10008 = ice blue_ice`r`n")) -and $text.Contains('block.10015 = cobweb purple_wool ') }
        default          { return $false }
    }
}

if ($TargetZip) {
    $resolvedZip = [IO.Path]::GetFullPath($TargetZip)
    if (-not (Test-Path -LiteralPath $resolvedZip -PathType Leaf)) {
        throw "Target shader ZIP not found: $resolvedZip"
    }
    $runningGame = Get-CimInstance Win32_Process | Where-Object {
        $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
        $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
    }
    if ($runningGame -and $resolvedZip -match '[\\/]minecraft[\\/]shaderpacks[\\/]') {
        throw 'Close Minecraft before patching a live instance shaderpack.'
    }
    $packName = [IO.Path]::GetFileName($resolvedZip)
    $updates = @{}
    foreach ($entryName in $entryNames) {
        $cur = Read-ZipEntry $resolvedZip $entryName
        if (-not $cur) { throw "Missing $entryName in $packName" }
        if (Test-AlreadyPatched $entryName $cur) { continue }
        $updates[$entryName] = Build-PatchedEntry $entryName $cur $packName
    }
    if ($updates.Count -gt 0) {
        Write-ZipEntries $resolvedZip $updates
        Write-Host "Installed underground sunlight leak fix in $packName ($($updates.Count) entries updated)."
    } else {
        Write-Host "Underground sunlight leak fix already present in $packName."
    }
    exit 0
}

if (-not $InstancePath) {
    $InstancePath = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'read-instance-path.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'Cannot resolve the Prism instance path.' }
}
$InstancePath = [IO.Path]::GetFullPath($InstancePath)
if (-not (Test-Path -LiteralPath (Join-Path $InstancePath 'mmc-pack.json'))) { throw 'Prism instance not found.' }
$runningGame = Get-CimInstance Win32_Process | Where-Object {
    $_.Name -match '^javaw?\.exe$' -and $_.CommandLine -and
    $_.CommandLine -match 'net\.minecraft\.client\.main\.Main|cpw\.mods\.bootstraplauncher\.BootstrapLauncher|forgeclient|org\.prismlauncher\.EntryPoint'
}
if ($runningGame) { throw 'Close Minecraft before installing the Hysteria underground lighting patch.' }

$mcRoot = Join-Path $InstancePath 'minecraft'
$shaderDir = Join-Path $mcRoot 'shaderpacks'
$backupPath = Join-Path $mcRoot 'project-y-hysteria-underground-backup.json'

if (-not (Test-Path -LiteralPath $shaderDir)) {
    Write-Host 'Shaderpacks folder absent; underground lighting patch skipped.'
    exit 0
}

$shaderZips = @(Get-ChildItem -LiteralPath $shaderDir -Filter 'Hysteria*.zip' -File | Sort-Object Name)
if ($shaderZips.Count -eq 0) {
    Write-Host 'Hysteria absent; underground lighting patch skipped.'
    exit 0
}

$backups = @{}
if (Test-Path -LiteralPath $backupPath) {
    $rawBackup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    if ($rawBackup.PSObject.Properties['packs']) {
        foreach ($packProp in $rawBackup.packs.PSObject.Properties) {
            $packEntries = @{}
            foreach ($entryProp in $packProp.Value.PSObject.Properties) {
                $packEntries[$entryProp.Name] = [ordered]@{
                    original = [string]$entryProp.Value.original
                    patched  = [string]$entryProp.Value.patched
                }
            }
            $backups[$packProp.Name] = $packEntries
        }
    }
}

$touched = 0
foreach ($zipFile in $shaderZips) {
    $zipPath = $zipFile.FullName
    $packName = $zipFile.Name
    $currentMap = @{}
    $missing = $false
    foreach ($entryName in $entryNames) {
        $bytes = Read-ZipEntry $zipPath $entryName
        if (-not $bytes) { $missing = $true; break }
        $currentMap[$entryName] = $bytes
    }
    if ($missing) { continue }

    if ($Restore) {
        if (-not $backups.ContainsKey($packName)) { continue }
        $packBackup = $backups[$packName]
        $updates = @{}
        foreach ($entryName in $entryNames) {
            if (-not $packBackup.ContainsKey($entryName)) { continue }
            $curB64 = [Convert]::ToBase64String($currentMap[$entryName])
            $entryBackup = $packBackup[$entryName]
            if ($curB64 -cne $entryBackup.original -and $curB64 -cne $entryBackup.patched) {
                throw "Hysteria $entryName edited after patching in $packName; preserving those changes."
            }
            if ($curB64 -cne $entryBackup.original) {
                $updates[$entryName] = [Convert]::FromBase64String($entryBackup.original)
            }
        }
        if ($updates.Count -gt 0) {
            Write-ZipEntries $zipPath $updates
            $touched++
        }
        continue
    }

    $updates = @{}
    $newPackBackup = [ordered]@{}
    foreach ($entryName in $entryNames) {
        $curBytes = $currentMap[$entryName]
        $curB64 = [Convert]::ToBase64String($curBytes)
        $origB64 = $curB64
        $hadBackup = $backups.ContainsKey($packName) -and $backups[$packName].ContainsKey($entryName)

        if ($hadBackup) {
            $entryBackup = $backups[$packName][$entryName]
            if ($curB64 -ceq $entryBackup.patched) {
                $origB64 = $entryBackup.original
            } elseif ($curB64 -cne $entryBackup.original) {
                if (Test-AlreadyPatched $entryName $curBytes) {
                    throw "Hysteria $entryName edited after patching in $packName; preserving those changes."
                }
                $origB64 = $curB64
            }
        } elseif (Test-AlreadyPatched $entryName $curBytes) {
            # Already carries the exact patch (e.g. copied from pre-patched overrides).
            continue
        }

        $origBytes = [Convert]::FromBase64String($origB64)
        $patchedBytes = Build-PatchedEntry $entryName $origBytes $packName
        $patchedB64 = [Convert]::ToBase64String($patchedBytes)
        if ($curB64 -cne $patchedB64) {
            $updates[$entryName] = $patchedBytes
        }
        $newPackBackup[$entryName] = [ordered]@{
            original = $origB64
            patched  = $patchedB64
        }
    }

    if ($updates.Count -gt 0) {
        Write-ZipEntries $zipPath $updates
        $touched++
    }
    if ($newPackBackup.Count -gt 0) {
        $backups[$packName] = $newPackBackup
    }
}

if ($Restore) {
    if (Test-Path -LiteralPath $backupPath) { Remove-Item -LiteralPath $backupPath -Force }
    Write-Host "Original Hysteria underground lighting restored ($touched pack(s))."
} else {
    if ($backups.Count -gt 0) {
        $payload = [ordered]@{ version = 1; packs = $backups }
        [IO.File]::WriteAllText($backupPath, ($payload | ConvertTo-Json -Depth 6) + "`n", $utf8)
    }
    if ($touched -gt 0) {
        Write-Host "Installed Hysteria underground sunlight leak fix in $touched pack(s)."
    } else {
        Write-Host 'Hysteria underground sunlight leak fix already installed (or reapplied).'
    }
}
