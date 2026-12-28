param([string]$InstancePath, [switch]$Restore)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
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
if ($runningGame) { throw 'Close Minecraft before installing the Hysteria headlamp patch.' }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mcRoot = Join-Path $InstancePath 'minecraft'
$shaderDir = Join-Path $mcRoot 'shaderpacks'
$backupPath = Join-Path $mcRoot 'project-y-hysteria-headlamp-backup.json'
$diffuseEntry = 'shaders/include/light/diffuse_lighting.glsl'
$headlampEntry = 'shaders/include/projecty/headlamp.glsl'
$utf8 = [Text.UTF8Encoding]::new($false)

$headlampGlsl = @'
#ifndef INCLUDE_PROJECTY_HEADLAMP
#define INCLUDE_PROJECTY_HEADLAMP

// Project Y: per-frame LED headlamp spotlight and colored anomaly point lights
// integrated directly into Hysteria's G-buffer lighting pass so dark underground
// surfaces keep full texture crispness and natural albedo colors without
// post-tonemap quantization or gray wash.
uniform float projectyHeadlampPower;
uniform vec3 projectyHeadlampPos;
uniform vec3 projectyHeadlampDir;
uniform vec4 projectyHeadlampBeam;
uniform vec4 projectyHeadlampSpill;
uniform vec3 projectyHeadlampColor;

uniform float projectyAnomalyLightCount;
uniform mat4 projectyAnomalyLightPack0;
uniform mat4 projectyAnomalyLightPack1;
uniform mat4 projectyAnomalyLightPack2;
uniform mat4 projectyAnomalyLightPack3;
uniform mat4 projectyAnomalyLightPack4;
uniform mat4 projectyAnomalyLightPack5;
uniform mat4 projectyAnomalyLightPack6;
uniform mat4 projectyAnomalyLightPack7;

void projecty_fetch_anomaly_light(int index, out vec4 pos_radius, out vec4 color_scatter) {
	if (index == 0)       { pos_radius = projectyAnomalyLightPack0[0]; color_scatter = projectyAnomalyLightPack0[1]; }
	else if (index == 1)  { pos_radius = projectyAnomalyLightPack0[2]; color_scatter = projectyAnomalyLightPack0[3]; }
	else if (index == 2)  { pos_radius = projectyAnomalyLightPack1[0]; color_scatter = projectyAnomalyLightPack1[1]; }
	else if (index == 3)  { pos_radius = projectyAnomalyLightPack1[2]; color_scatter = projectyAnomalyLightPack1[3]; }
	else if (index == 4)  { pos_radius = projectyAnomalyLightPack2[0]; color_scatter = projectyAnomalyLightPack2[1]; }
	else if (index == 5)  { pos_radius = projectyAnomalyLightPack2[2]; color_scatter = projectyAnomalyLightPack2[3]; }
	else if (index == 6)  { pos_radius = projectyAnomalyLightPack3[0]; color_scatter = projectyAnomalyLightPack3[1]; }
	else if (index == 7)  { pos_radius = projectyAnomalyLightPack3[2]; color_scatter = projectyAnomalyLightPack3[3]; }
	else if (index == 8)  { pos_radius = projectyAnomalyLightPack4[0]; color_scatter = projectyAnomalyLightPack4[1]; }
	else if (index == 9)  { pos_radius = projectyAnomalyLightPack4[2]; color_scatter = projectyAnomalyLightPack4[3]; }
	else if (index == 10) { pos_radius = projectyAnomalyLightPack5[0]; color_scatter = projectyAnomalyLightPack5[1]; }
	else if (index == 11) { pos_radius = projectyAnomalyLightPack5[2]; color_scatter = projectyAnomalyLightPack5[3]; }
	else if (index == 12) { pos_radius = projectyAnomalyLightPack6[0]; color_scatter = projectyAnomalyLightPack6[1]; }
	else if (index == 13) { pos_radius = projectyAnomalyLightPack6[2]; color_scatter = projectyAnomalyLightPack6[3]; }
	else if (index == 14) { pos_radius = projectyAnomalyLightPack7[0]; color_scatter = projectyAnomalyLightPack7[1]; }
	else                  { pos_radius = projectyAnomalyLightPack7[2]; color_scatter = projectyAnomalyLightPack7[3]; }
}

vec3 projecty_headlamp_irradiance(vec3 scene_pos, vec3 normal, vec3 flat_normal, float ao) {
	float power = clamp(projectyHeadlampPower, 0.0, 1.0);
	if (power <= 0.001) return vec3(0.0);

	vec3 from_light = scene_pos - projectyHeadlampPos;
	float dist_sqr = dot(from_light, from_light);
	float max_range = max(projectyHeadlampBeam.x, 1.0);
	if (dist_sqr >= max_range * max_range) return vec3(0.0);

	float dist = sqrt(max(dist_sqr, 1.0e-5));
	// Avoid glare on close first-person hands/weapons while lighting walls from 0.5 m onward.
	float near_mask = smoothstep(0.28, 0.56, dist);
	vec3 dir_from_light = from_light / dist;
	float cos_angle = dot(dir_from_light, projectyHeadlampDir);

	float wide_ir = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);

	// Focused TIR hotspot beam (or wide smooth IR field for NVG without close-range blowout).
	float core_raw = smoothstep(projectyHeadlampBeam.z, projectyHeadlampBeam.y, cos_angle);
	float core_cone = mix(core_raw * core_raw, core_raw, 0.52);
	float ratio = dist / max_range;
	float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
	float core_denom = mix(1.0 + 0.032 * dist + 0.0085 * dist_sqr, 1.85 + 0.045 * dist + 0.0055 * dist_sqr, wide_ir);
	float core_atten = (win * win) / core_denom;
	float core_light = core_cone * core_atten * projectyHeadlampBeam.w * 4.5;

	// Wide soft peripheral flood spill.
	float spill_cone = smoothstep(projectyHeadlampSpill.y, 0.94, cos_angle);
	float s_ratio = dist / max(projectyHeadlampSpill.x, 1.0);
	float s_win = clamp(1.0 - s_ratio * s_ratio, 0.0, 1.0);
	float spill_denom = mix(1.0 + 0.070 * dist + 0.020 * dist_sqr, 1.65 + 0.055 * dist + 0.012 * dist_sqr, wide_ir);
	float spill_atten = (s_win * s_win) / spill_denom;
	float spill_light = spill_cone * spill_atten * projectyHeadlampSpill.z * 3.1;

	// Gentle ultra-near bounce for steps/ledges right under foot.
	float near_cone = smoothstep(0.18, 0.72, cos_angle);
	float n_ratio = dist / 3.8;
	float n_win = clamp(1.0 - n_ratio * n_ratio, 0.0, 1.0);
	float near_light = near_cone * (n_win * n_win) * 0.42 / (1.0 + 0.25 * dist_sqr);

	float beam_sum = (core_light + spill_light + near_light) * near_mask;
	if (beam_sum <= 0.0002) return vec3(0.0);

	vec3 L = -dir_from_light;
	float raw_nol = dot(normal, L);
	float flat_nol = dot(flat_normal, L);
	float wrap = clamp((raw_nol + 0.22) / 1.22, 0.0, 1.0);
	float back_guard = smoothstep(-0.35, 0.05, flat_nol);
	float shade = (0.08 + 0.92 * pow(wrap, 1.06)) * mix(0.35, 1.0, back_guard);
	float ao_weight = mix(ao, 1.0, 0.30);

	float core_frac = clamp(core_light / max(core_light + spill_light + near_light, 1.0e-5), 0.0, 1.0);
	vec3 tint = mix(projectyHeadlampColor * vec3(0.96, 0.92, 0.86), projectyHeadlampColor, core_frac);
	return tint * (beam_sum * shade * ao_weight * power);
}

vec3 projecty_headlamp_specular(Material material, vec3 scene_pos, vec3 normal, float ao, vec3 irradiance) {
	float lum = max(irradiance.r, max(irradiance.g, irradiance.b));
	if (lum <= 0.001) return vec3(0.0);

	vec3 L = normalize(projectyHeadlampPos - scene_pos);
	vec3 V = normalize(-scene_pos);
	vec3 H = normalize(L + V);
	float NoL = max(dot(normal, L), 0.0);
	float NoH = max(dot(normal, H), 0.0);
	float rough = clamp(material.roughness, 0.08, 1.0);
	float shininess = mix(96.0, 6.0, rough * rough);
	float spec = pow(NoH, shininess) * (0.08 + 0.28 * (1.0 - rough));
	vec3 f0 = material.is_metal ? material.albedo : vec3(0.045);
	return irradiance * f0 * (spec * NoL * mix(ao, 1.0, 0.50) * 0.65);
}

void projecty_anomaly_lights(
	Material material,
	vec3 scene_pos,
	vec3 normal,
	vec3 flat_normal,
	float ao,
	out vec3 out_irradiance,
	out vec3 out_specular
) {
	out_irradiance = vec3(0.0);
	out_specular = vec3(0.0);
	int count = clamp(int(projectyAnomalyLightCount + 0.5), 0, 16);
	if (count <= 0) return;

	vec3 V = normalize(-scene_pos);
	float rough = clamp(material.roughness, 0.08, 1.0);
	float shininess = mix(72.0, 6.0, rough * rough);
	float spec_strength = (0.06 + 0.24 * (1.0 - rough)) * mix(ao, 1.0, 0.45) * 0.50;
	vec3 f0 = material.is_metal ? material.albedo : vec3(0.04);
	float ao_weight = mix(ao, 1.0, 0.28);

	for (int i = 0; i < 16; i++) {
		if (i >= count) break;
		vec4 pos_rad;
		vec4 col_scat;
		projecty_fetch_anomaly_light(i, pos_rad, col_scat);
		vec3 to_light = pos_rad.xyz - scene_pos;
		float dist_sqr = dot(to_light, to_light);
		float radius = max(pos_rad.w, 0.5);
		float rad_sqr = radius * radius;
		if (dist_sqr >= rad_sqr) continue;

		float dist = sqrt(max(dist_sqr, 1.0e-4));
		vec3 L = to_light / dist;
		float ratio = dist / radius;
		float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
		float soft_win = win * win * win;
		float atten = (soft_win / (1.35 + 0.52 * dist_sqr)) * 4.4;

		float raw_nol = dot(normal, L);
		float flat_nol = dot(flat_normal, L);
		// Foliage/grass blades (sss_amount > 0) receive two-sided translucent illumination.
		float sss_blend = clamp(material.sss_amount * 2.0, 0.0, 1.0);
		float wrap = clamp((raw_nol + 0.48) / 1.48, 0.0, 1.0);
		float back_guard = smoothstep(-0.45, 0.12, flat_nol);
		float solid_shade = (0.10 + 0.90 * pow(wrap, 1.22)) * mix(0.32, 1.0, back_guard);
		float foliage_shade = 0.36 + 0.44 * mix(abs(raw_nol), 0.70, 0.40);
		float shade = mix(solid_shade, foliage_shade, sss_blend);

		vec3 irr = col_scat.rgb * (atten * shade * ao_weight);
		out_irradiance += irr;

		float NoL = max(raw_nol, 0.0);
		if (NoL > 0.02) {
			vec3 H = normalize(L + V);
			float NoH = max(dot(normal, H), 0.0);
			float spec = pow(NoH, shininess) * spec_strength * NoL * (1.0 - sss_blend);
			out_specular += irr * f0 * spec;
		}
	}
}

vec3 projecty_nvg_starlight(
	vec3 normal,
	vec3 shadows,
	float sky_level,
	float ao,
	float directional_lighting,
	float NoL,
	float sss_amount,
	float sun_height,
	float rain_strength
) {
	float power = clamp(projectyHeadlampPower, 0.0, 1.0);
	float wide_ir = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
	float nvg = power * wide_ir;
	if (nvg <= 0.001) return vec3(0.0);

	float sky_open = smoothstep(0.06, 0.82, sky_level);
	float night_mask = 1.0 - smoothstep(-0.06, 0.18, sun_height);
	float weight = nvg * sky_open * night_mask;
	if (weight <= 0.001) return vec3(0.0);

	float weather = mix(1.0, 0.78, clamp(rain_strength, 0.0, 1.0));
	float hemi = 0.38 + 0.62 * clamp(normal.y * 0.5 + 0.5, 0.0, 1.0);
	float foliage = clamp(sss_amount * 2.0, 0.0, 1.0);
	float ao_term = mix(pow(clamp(ao, 0.0, 1.0), 0.90), mix(clamp(ao, 0.0, 1.0), 1.0, 0.35), foliage);
	float star_fill = mix(0.95, 1.25, foliage) * hemi * directional_lighting * ao_term * weather;

	float moon_wrap = clamp((NoL + 0.30) / 1.30, 0.0, 1.0);
	float shadow_term = mix(0.24, 1.0, clamp(shadows.x, 0.0, 1.0));
	float moon_fill = 0.90 * moon_wrap * shadow_term * ao_term * mix(1.0, 0.45, clamp(rain_strength, 0.0, 1.0));

	return projectyHeadlampColor * ((star_fill + moon_fill) * weight);
}

#endif // INCLUDE_PROJECTY_HEADLAMP
'@.Replace("`r`n", "`n")

if (-not (Test-Path -LiteralPath $shaderDir)) {
    Write-Host 'Shaderpacks folder absent; headlamp patch skipped.'
    exit 0
}

$shaderZips = @(Get-ChildItem -LiteralPath $shaderDir -Filter 'Hysteria*.zip' -File | Sort-Object Name)
if ($shaderZips.Count -eq 0) {
    Write-Host 'Hysteria absent; headlamp patch skipped.'
    exit 0
}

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

function Write-ZipEntries([string]$ZipPath, [hashtable]$Updates, [string[]]$Deletes) {
    $memory = [IO.MemoryStream]::new()
    try {
        $bytes = [IO.File]::ReadAllBytes($ZipPath)
        $memory.Write($bytes, 0, $bytes.Length)
        $memory.Position = 0
        $archive = [IO.Compression.ZipArchive]::new($memory, [IO.Compression.ZipArchiveMode]::Update, $true)
        try {
            foreach ($del in $Deletes) {
                $existing = $archive.GetEntry($del)
                if ($existing) { $existing.Delete() }
            }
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
        $temporary = $ZipPath + '.headlamp-writing'
        try {
            [IO.File]::WriteAllBytes($temporary, $memory.ToArray())
            [IO.File]::Replace($temporary, $ZipPath, [NullString]::Value)
        } finally { if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary } }
    } finally { $memory.Dispose() }
}

$backups = @{}
if (Test-Path -LiteralPath $backupPath) {
    $rawBackup = Get-Content -LiteralPath $backupPath -Raw | ConvertFrom-Json
    if ($rawBackup.PSObject.Properties['packs']) {
        foreach ($prop in $rawBackup.packs.PSObject.Properties) {
            $backups[$prop.Name] = [ordered]@{
                original = [string]$prop.Value.original
                patched  = [string]$prop.Value.patched
            }
        }
    }
}

$headlampBytes = $utf8.GetBytes($headlampGlsl)
$headlampBase64 = [Convert]::ToBase64String($headlampBytes)
$includeAnchor = '#include "/include/misc/material.glsl"'
$returnAnchor = "`treturn max0(lighting) * material.albedo * rcp_pi * mix(1.0, metal_diffuse_amount, float(material.is_metal));"

$touched = 0
foreach ($zipFile in $shaderZips) {
    $zipPath = $zipFile.FullName
    $packName = $zipFile.Name
    if (Read-ZipEntry $zipPath 'project-y-underground-test.json') { continue }
    $currentBytes = Read-ZipEntry $zipPath $diffuseEntry
    if (-not $currentBytes) { continue }
    $currentBase64 = [Convert]::ToBase64String($currentBytes)

    if ($Restore) {
        if (-not $backups.ContainsKey($packName)) { continue }
        $entryBackup = $backups[$packName]
        if ($currentBase64 -cne $entryBackup.original -and $currentBase64 -cne $entryBackup.patched) {
            throw "Hysteria diffuse_lighting edited after patching in $packName; preserving those changes."
        }
        if ($currentBase64 -cne $entryBackup.original -or (Read-ZipEntry $zipPath $headlampEntry)) {
            Write-ZipEntries $zipPath @{ $diffuseEntry = [Convert]::FromBase64String($entryBackup.original) } @($headlampEntry)
            $touched++
        }
        continue
    }

    $originalBase64 = $currentBase64
    if ($backups.ContainsKey($packName)) {
        $entryBackup = $backups[$packName]
        if ($currentBase64 -ceq $entryBackup.patched) {
            $originalBase64 = $entryBackup.original
        } elseif ($currentBase64 -cne $entryBackup.original) {
            # Re-base only if this file doesn't already carry our patch marker.
            $curText = $utf8.GetString($currentBytes)
            if ($curText.Contains('projecty_headlamp_irradiance')) {
                throw "Hysteria diffuse_lighting edited after patching in $packName; preserving those changes."
            }
            $originalBase64 = $currentBase64
        }
    } else {
        $curText = $utf8.GetString($currentBytes)
        if ($curText.Contains('projecty_headlamp_irradiance')) {
            Write-Host "Preserving custom headlamp lighting in $packName."
            continue
        }
    }

    $originalBytes = [Convert]::FromBase64String($originalBase64)
    $source = $utf8.GetString($originalBytes)
    $newline = if ($source.Contains("`r`n")) { "`r`n" } else { "`n" }
    if (-not $source.Contains($includeAnchor) -or -not $source.Contains($returnAnchor)) {
        throw "Unrecognized Hysteria diffuse_lighting source in $packName"
    }

    $patchedSource = $source.Replace(
        $includeAnchor,
        $includeAnchor + $newline + '#include "/include/projecty/headlamp.glsl"'
    ).Replace(
        $returnAnchor,
        "`tvec3 projecty_hl_irr = projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao);" + $newline +
        "`tvec3 projecty_an_irr, projecty_an_spec;" + $newline +
        "`tprojecty_anomaly_lights(material, scene_pos, normal, flat_normal, ao, projecty_an_irr, projecty_an_spec);" + $newline +
        "`tlighting += projecty_hl_irr + projecty_an_irr;" + $newline +
        "#if defined WORLD_OVERWORLD" + $newline +
        "`tlighting += projecty_nvg_starlight(normal, shadows, light_levels.y, ao, directional_lighting, NoL, material.sss_amount, sun_dir.y, rainStrength);" + $newline +
        "#endif" + $newline +
        "`tvec3 projecty_hl_spec = projecty_headlamp_specular(material, scene_pos, normal, ao, projecty_hl_irr);" + $newline +
        "`treturn max0(lighting) * material.albedo * rcp_pi * mix(1.0, metal_diffuse_amount, float(material.is_metal)) + projecty_hl_spec + projecty_an_spec;"
    )
    $patchedBytes = $utf8.GetBytes($patchedSource)
    $patchedBase64 = [Convert]::ToBase64String($patchedBytes)

    $existingHeadlamp = Read-ZipEntry $zipPath $headlampEntry
    $existingHeadlampB64 = if ($existingHeadlamp) { [Convert]::ToBase64String($existingHeadlamp) } else { '' }
    if ($currentBase64 -cne $patchedBase64 -or $existingHeadlampB64 -cne $headlampBase64) {
        Write-ZipEntries $zipPath @{
            $diffuseEntry  = $patchedBytes
            $headlampEntry = $headlampBytes
        } @()
        $touched++
    }
    $backups[$packName] = [ordered]@{
        original = $originalBase64
        patched  = $patchedBase64
    }
}

if ($Restore) {
    if (Test-Path -LiteralPath $backupPath) { Remove-Item -LiteralPath $backupPath -Force }
    Write-Host "Original Hysteria headlamp lighting restored ($touched pack(s))."
} else {
    $payload = [ordered]@{ version = 1; packs = $backups }
    [IO.File]::WriteAllText($backupPath, ($payload | ConvertTo-Json -Depth 5) + "`n", $utf8)
    if ($touched -gt 0) {
        Write-Host "Installed native Hysteria headlamp lighting in $touched pack(s)."
    } else {
        Write-Host 'Hysteria headlamp lighting already installed (or reapplied).'
    }
}
