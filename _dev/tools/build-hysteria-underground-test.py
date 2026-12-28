"""Build an isolated experimental underground lighting shaderpack + bloodsucker labPBR test pack.

Derivative of Hysteria-Project-Y-Overcast-v8-Mutant-TAA.zip (read-only source).
Does NOT modify the active shaderpack, oculus.properties, or any mod JAR.
Validates every enabled GLSL program pair on the local OpenGL 4.0 driver via moderngl.
"""

from __future__ import annotations

import argparse
from functools import lru_cache
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, sobel


REPO_ROOT = Path(__file__).resolve().parents[2]
TOOLS_DIR = Path(__file__).resolve().parent
SOURCE_PACK_NAME = "Hysteria-Project-Y-Overcast-v8-Mutant-TAA.zip"
OUTPUT_PACK_NAME = "Hysteria-Project-Y-Underground-Test.zip"
PBR_PACK_NAME = "Project_Y_Mutants_PBR_Test.zip"
MUTANTS_TEXTURE_DIR = REPO_ROOT / "mods/05-raidpack-content/src/main/resources/assets/projecty_mutants/textures"

RENDER_STAGES = """NONE SKY SUNSET CUSTOM_SKY SUN MOON STARS VOID TERRAIN_SOLID
TERRAIN_CUTOUT_MIPPED TERRAIN_CUTOUT ENTITIES BLOCK_ENTITIES DESTROY OUTLINE DEBUG
HAND_SOLID TERRAIN_TRANSLUCENT TRIPWIRE PARTICLES CLOUDS RAIN_SNOW WORLD_BORDER
HAND_TRANSLUCENT""".split()


def read_instance_path() -> Path:
    out = subprocess.check_output(
        ["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(TOOLS_DIR / "read-instance-path.ps1")],
        text=True,
    ).strip()
    return Path(out)


def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise ValueError(f"Expected 1 occurrence for {label}, found {count}")
    return text.replace(old, new, 1)


def set_options(text: str, options: dict[str, str]) -> str:
    for name, value in options.items():
        pattern = re.compile(
            r"(?m)^(?P<indent>[ \t]*)(?://[ \t]*)?#define[ \t]+" + re.escape(name)
            + r"(?P<tail>(?:[ \t]+[^\n]*)?)$"
        )
        matches = list(pattern.finditer(text))
        if len(matches) != 1:
            raise ValueError(f"Expected 1 option definition for {name}, found {len(matches)}")
        match = matches[0]
        tail = match["tail"]
        comment = " //" + tail.split("//", 1)[1] if "//" in tail else ""
        if value in ("true", "false"):
            define = ("//" if value == "false" else "") + f"#define {name}"
        else:
            define = f"#define {name} {value}"
        text = text[:match.start()] + match["indent"] + define + comment + text[match.end():]
    return text


HEADLAMP_GLSL = r"""#ifndef INCLUDE_PROJECTY_HEADLAMP
#define INCLUDE_PROJECTY_HEADLAMP

// Project Y Underground Test: high-contrast directional tactical headlamp,
// screen-space contact shadows (in deferred4), GGX microfacet specular with
// Fresnel for wet blood/skin and rough concrete, plus colored anomaly lights.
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

// Offset the virtual emitter slightly up and left in first-person camera space so
// directional shading carves cheekbones/muscles and contact shadows project cleanly
// beneath limbs onto stairs and behind bodies onto corridor walls.
vec3 projecty_headlamp_origin(mat4 model_view_inv) {
	vec3 pos = projectyHeadlampPos;
	if (dot(pos, pos) < 0.09) {
		pos += model_view_inv[1].xyz * 0.22 - model_view_inv[0].xyz * 0.14 + model_view_inv[2].xyz * 0.04;
	}
	return pos;
}

vec3 projecty_headlamp_irradiance(
	vec3 scene_pos,
	vec3 normal,
	vec3 flat_normal,
	float ao,
	float contact_shadow,
	vec3 hl_pos
) {
	float power = clamp(projectyHeadlampPower, 0.0, 1.0);
	if (power <= 0.001) return vec3(0.0);

	vec3 from_light = scene_pos - hl_pos;
	float dist_sqr = dot(from_light, from_light);
	// Wide-angle NVG IR illuminators pass outerCos < 0.85; keep the focused 1.5x LED headlamp curve untouched.
	float wide_ir = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
	float max_range = mix(max(projectyHeadlampBeam.x * 1.50, 42.0), max(projectyHeadlampBeam.x, 1.0), wide_ir);
	if (dist_sqr >= max_range * max_range) return vec3(0.0);

	float dist = sqrt(max(dist_sqr, 1.0e-5));
	// Avoid glare on close first-person hands/weapons while lighting surfaces from 0.45 m onward.
	float near_mask = smoothstep(0.28, 0.56, dist);
	vec3 dir_from_light = from_light / dist;
	float cos_angle = dot(dir_from_light, projectyHeadlampDir);

	// Focused 1.5x throw tactical TIR hotspot (~42 m) for headlamp; wide soft IR field for NVG.
	float core_outer = mix(max(projectyHeadlampBeam.z - 0.055, 0.835), projectyHeadlampBeam.z, wide_ir);
	float core_raw = smoothstep(core_outer, projectyHeadlampBeam.y, cos_angle);
	float core_cone = mix(pow(core_raw, 1.35), mix(core_raw * core_raw, core_raw, 0.52), wide_ir);
	float ratio = dist / max_range;
	float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
	float led_atten = (win * win) / (1.0 + 0.0213 * dist + 0.0038 * dist_sqr);
	float ir_atten = (win * win) / (1.85 + 0.045 * dist + 0.0055 * dist_sqr);
	float core_atten = mix(led_atten, ir_atten, wide_ir);
	float core_light = core_cone * core_atten * projectyHeadlampBeam.w * mix(4.1, 4.4, wide_ir);

	// Controlled moody peripheral spill (~19.5 m) for headlamp; wider legible peripheral IR fill for NVG.
	float spill_outer = min(projectyHeadlampSpill.y, 0.58);
	float spill_cone = smoothstep(spill_outer, 0.94, cos_angle);
	float spill_range = mix(max(projectyHeadlampSpill.x * 1.35, 19.5), max(projectyHeadlampSpill.x, 1.0), wide_ir);
	float s_ratio = dist / spill_range;
	float s_win = clamp(1.0 - s_ratio * s_ratio, 0.0, 1.0);
	float spill_denom = mix(1.0 + 0.052 * dist + 0.0125 * dist_sqr, 1.65 + 0.055 * dist + 0.012 * dist_sqr, wide_ir);
	float spill_atten = (s_win * s_win) / spill_denom;
	float spill_light = spill_cone * spill_atten * projectyHeadlampSpill.z * mix(2.10, 2.85, wide_ir);

	// Subtle near corridor bounce-fill without turning whole rooms bright.
	float near_cone = smoothstep(0.14, 0.75, cos_angle);
	float n_ratio = dist / 4.8;
	float n_win = clamp(1.0 - n_ratio * n_ratio, 0.0, 1.0);
	float near_light = near_cone * (n_win * n_win) * 0.36 / (1.0 + 0.24 * dist_sqr);

	float beam_sum = (core_light + spill_light + near_light) * near_mask;
	if (beam_sum <= 0.0002) return vec3(0.0);

	vec3 L = -dir_from_light;
	float raw_nol = dot(normal, L);
	float flat_nol = dot(flat_normal, L);
	// Sculptural yet comfortable shading: strong relief with rich dark corners.
	float wrap = clamp((raw_nol + 0.14) / 1.14, 0.0, 1.0);
	float back_guard = smoothstep(-0.30, 0.08, flat_nol);
	float shade = (0.04 + 0.96 * pow(wrap, 1.15)) * mix(0.24, 1.0, back_guard);
	float ao_weight = pow(clamp(ao, 0.0, 1.0), 1.20);

	float core_frac = clamp(core_light / max(core_light + spill_light + near_light, 1.0e-5), 0.0, 1.0);
	// Warm neutral core on targets, subtle cool rolloff toward the dark perimeter (neutral for NVG IR).
	vec3 led_tint = mix(projectyHeadlampColor * vec3(0.89, 0.92, 0.97), projectyHeadlampColor * vec3(1.02, 0.98, 0.92), core_frac);
	vec3 tint = mix(led_tint, projectyHeadlampColor, wide_ir);
	return tint * (beam_sum * shade * ao_weight * contact_shadow * power);
}

// Headlamp illumination for first-person weapons, armor sleeves & held items (medkits, etc.):
// calibrated to Hysteria's pre-rcp_pi lighting scale so guns, armor and medkits read clearly
// under the headlamp without turning dark items murky or flat plastic.
void projecty_headlamp_hand_lighting(
	Material material,
	vec3 scene_pos,
	vec3 normal,
	vec3 flat_normal,
	float hand_ao,
	mat4 model_view_inv,
	out vec3 out_irr,
	out vec3 out_spec
) {
	out_irr = vec3(0.0);
	out_spec = vec3(0.0);
	float power = clamp(projectyHeadlampPower, 0.0, 1.0);
	if (power <= 0.001) return;

	vec3 cam_right = model_view_inv[0].xyz;
	vec3 cam_up    = model_view_inv[1].xyz;
	// Vector FROM held item/weapon/armor BACK-UP-LEFT toward the forehead emitter
	vec3 L = normalize(-projectyHeadlampDir * 0.68 + cam_up * 0.70 - cam_right * 0.18);
	vec3 V = normalize(-scene_pos);
	vec3 H = normalize(L + V);

	float raw_nol = dot(normal, L);
	float flat_nol = dot(flat_normal, L);
	float diff_term = clamp((raw_nol + 0.16) / 1.16, 0.0, 1.0);
	float back_guard = smoothstep(-0.40, 0.18, flat_nol);
	float NoL = max(raw_nol, 0.0);
	float NoV = max(dot(normal, V), 1.0e-4);
	float NoH = max(dot(normal, H), 0.0);
	float VoH = max(dot(V, H), 0.0);

	float ao_weight = pow(clamp(hand_ao, 0.0, 1.0), 1.08);
	float wide_ir = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
	float hand_scale = mix(1.0, 0.72, wide_ir);
	vec3 tint = projectyHeadlampColor * vec3(0.96, 0.97, 0.99);

	// Real headlamp irradiance level on arms/weapons/medkits (~0.5 m from forehead), keeping shaded faces deep
	out_irr = tint * ((0.16 + 1.75 * pow(diff_term, 1.25) * mix(0.28, 1.0, back_guard)) * ao_weight * power * hand_scale);

	// Clean satin sheen on armor plates, weapon bevels and medkit casing (albedo-tinted, never plastic white)
	float rough = clamp(material.roughness, 0.38, 0.62);
	float a = rough * rough;
	float a2 = a * a;
	float denom = (NoH * NoH) * (a2 - 1.0) + 1.0;
	float D = a2 / max(3.14159265 * denom * denom, 1.0e-5);
	float k = (rough + 1.0);
	k = (k * k) * 0.125;
	float G = (NoV / (NoV * (1.0 - k) + k)) * (NoL / (NoL * (1.0 - k) + k));
	vec3 f0 = mix(vec3(0.032), material.albedo * 0.85 + vec3(0.025), 0.60);
	vec3 F = f0 + (vec3(1.0) - f0) * pow(clamp(1.0 - VoH, 0.0, 1.0), 5.0);
	vec3 brdf = min((D * G * F) / max(4.0 * NoV * NoL, 1.0e-4), vec3(1.4));
	out_spec = tint * brdf * (NoL * ao_weight * 0.55 * power);
}

vec3 projecty_headlamp_irradiance(vec3 scene_pos, vec3 normal, vec3 flat_normal, float ao) {
	return projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao, 1.0, projectyHeadlampPos);
}

// Shared GGX microfacet specular BRDF with Schlick Fresnel (used by both headlamp & anomaly lights).
vec3 projecty_ggx_brdf(Material material, vec3 N, vec3 L, vec3 V, float clamp_max) {
	float NoL = max(dot(N, L), 0.0);
	float NoV = max(dot(N, V), 1.0e-4);
	if (NoL <= 0.001) return vec3(0.0);
	vec3 H = normalize(L + V);
	float NoH = max(dot(N, H), 0.0);
	float VoH = max(dot(V, H), 0.0);

	float rough = clamp(material.roughness, 0.075, 1.0);
	float a = rough * rough;
	float a2 = a * a;
	float denom = (NoH * NoH) * (a2 - 1.0) + 1.0;
	float D = a2 / max(3.14159265 * denom * denom, 1.0e-5);

	float k = rough + 1.0;
	k = (k * k) * 0.125;
	float Gv = NoV / (NoV * (1.0 - k) + k);
	float Gl = NoL / (NoL * (1.0 - k) + k);
	float G = Gv * Gl;

	vec3 f0 = material.is_metal ? material.albedo : max(material.f0, vec3(0.030));
	float fresnel_pow = pow(clamp(1.0 - VoH, 0.0, 1.0), 5.0);
	vec3 F = f0 + (vec3(1.0) - f0) * fresnel_pow;

	return min((D * G * F) / max(4.0 * NoV * NoL, 1.0e-4), vec3(clamp_max)) * NoL;
}

vec3 projecty_headlamp_specular(
	Material material,
	vec3 scene_pos,
	vec3 normal,
	float ao,
	vec3 irradiance,
	vec3 hl_pos,
	float contact_shadow,
	float eye_tapetum
) {
	float lum = max(irradiance.r, max(irradiance.g, irradiance.b));
	if (lum <= 0.0004 && eye_tapetum <= 0.01) return vec3(0.0);

	vec3 L = normalize(hl_pos - scene_pos);
	vec3 V = normalize(-scene_pos);

	vec3 spec_out = vec3(0.0);
	if (lum > 0.0004) {
		vec3 brdf = projecty_ggx_brdf(material, normal, L, V, 7.5);
		float spec_ao = mix(clamp(ao, 0.0, 1.0), 1.0, 0.22);
		spec_out = irradiance * brdf * (spec_ao * 1.15);
	}

	// Tapetum lucidum retro-reflection on mutant eyes strictly inside the headlamp beam:
	// zero glow in total darkness or outside the beam; predatory amber-white glint when lit head-on.
	if (eye_tapetum > 0.01 && projectyHeadlampPower > 0.005) {
		vec3 from_l = scene_pos - hl_pos;
		float d = length(from_l);
		if (d > 0.35 && d < 46.0) {
			float cos_a = dot(from_l / d, projectyHeadlampDir);
			float beam_hit = smoothstep(max(projectyHeadlampSpill.y, 0.56), projectyHeadlampBeam.y, cos_a);
			if (beam_hit > 0.001) {
				float NoV = max(dot(normal, V), 0.0);
				float NoL = max(dot(normal, L), 0.0);
				float VoL = max(dot(V, L), 0.0);
				float retro = pow(VoL, 10.0);
				float facing = smoothstep(0.08, 0.55, NoV) * smoothstep(0.05, 0.45, NoL);
				float dist_vis = (1.0 - smoothstep(26.0, 46.0, d)) / (1.0 + 0.014 * d + 0.0016 * d * d);
				vec3 tapetum_tint = mix(vec3(1.00, 0.76, 0.38), vec3(1.00, 0.92, 0.72), retro) * projectyHeadlampColor;
				float glint = eye_tapetum * retro * facing * beam_hit * dist_vis * contact_shadow * clamp(projectyHeadlampPower, 0.0, 1.0);
				spec_out += tapetum_tint * (glint * 5.8);
			}
		}
	}
	return spec_out;
}

vec3 projecty_headlamp_specular(Material material, vec3 scene_pos, vec3 normal, float ao, vec3 irradiance) {
	return projecty_headlamp_specular(material, scene_pos, normal, ao, irradiance, projectyHeadlampPos, 1.0, 0.0);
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
	float ao_weight = mix(pow(clamp(ao, 0.0, 1.0), 1.15), 1.0, 0.18);
	float spec_ao = mix(clamp(ao, 0.0, 1.0), 1.0, 0.25);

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
		float sss_blend = clamp(material.sss_amount * 2.0, 0.0, 1.0);
		float wrap = clamp((raw_nol + 0.44) / 1.44, 0.0, 1.0);
		float back_guard = smoothstep(-0.45, 0.12, flat_nol);
		float solid_shade = (0.08 + 0.92 * pow(wrap, 1.22)) * mix(0.28, 1.0, back_guard);
		float foliage_shade = 0.36 + 0.44 * mix(abs(raw_nol), 0.70, 0.40);
		float shade = mix(solid_shade, foliage_shade, sss_blend);

		vec3 irr = col_scat.rgb * (atten * shade * ao_weight);
		out_irradiance += irr;

		// Full GGX + Schlick Fresnel specular so Electro/Burner/Ball Lightning shimmer
		// vividly on damp concrete, wet blood, armor plates and bumped walls.
		if (raw_nol > 0.01 && sss_blend < 0.99) {
			vec3 brdf = projecty_ggx_brdf(material, normal, L, V, 6.5);
			out_specular += irr * brdf * (spec_ao * (1.0 - sss_blend) * 1.15);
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

	// Real image-intensifier behavior: amplifies nighttime starlight & moonlight under open sky
	// while remaining zero deep underground (sky_level == 0) and during daylight.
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
"""


SOLID_AUTOBUMP_HELPERS = r"""#if defined NORMAL_MAPPING && !defined NO_NORMAL
mat3 projecty_safe_tbn(mat3 in_tbn, vec3 pos, vec2 tex_uv, vec3 fallback_n) {
	vec3 N = dot(fallback_n, fallback_n) > 1.0e-6 ? normalize(fallback_n)
	       : (dot(in_tbn[2], in_tbn[2]) > 1.0e-6 ? normalize(in_tbn[2]) : vec3(0.0, 1.0, 0.0));
	vec3 T = in_tbn[0];
	vec3 B = in_tbn[1];
	float t2 = dot(T, T);
	float b2 = dot(B, B);
	if (t2 < 1.0e-5 || b2 < 1.0e-5 || isnan(t2) || isnan(b2)) {
		vec3 dp1 = dFdx(pos);
		vec3 dp2 = dFdy(pos);
		vec2 duv1 = dFdx(tex_uv);
		vec2 duv2 = dFdy(tex_uv);
		vec3 dp2perp = cross(dp2, N);
		vec3 dp1perp = cross(N, dp1);
		T = dp2perp * duv1.x + dp1perp * duv2.x;
		B = dp2perp * duv1.y + dp1perp * duv2.y;
		float invmax = inversesqrt(max(max(dot(T, T), dot(B, B)), 1.0e-10));
		return mat3(T * invmax, B * invmax, N);
	}
	T = T - N * dot(T, N);
	float tn2 = dot(T, T);
	if (tn2 < 1.0e-6) {
		vec3 up = abs(N.y) < 0.99 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
		T = normalize(cross(up, N));
	} else {
		T *= inversesqrt(tn2);
	}
	vec3 cross_nt = cross(N, T);
	B = cross_nt * (dot(cross_nt, B) < 0.0 ? -1.0 : 1.0);
	return mat3(T, B, N);
}

// Scale-invariant Mikkelsen surface-gradient auto-bump for textures without _n.png.
// Uses the already-sampled center texel + 2 forward taps (half the atlas bandwidth).
vec3 projecty_auto_bump(vec3 N, vec3 pos, vec2 tex_uv, vec3 center_albedo, float bump_depth_m) {
	vec3 dPdx = dFdx(pos);
	vec3 dPdy = dFdy(pos);
	vec3 r1 = cross(dPdy, N);
	vec3 r2 = cross(N, dPdx);
	float det = dot(dPdx, r1);
	if (abs(det) < 1.0e-8) return N;

	vec2 duX = dFdx(tex_uv);
	vec2 duY = dFdy(tex_uv);
#if defined PROGRAM_GBUFFERS_TERRAIN
	float max_step = 0.0022;
#else
	float max_step = 0.0038;
#endif
	float max_du = max(length(duX), length(duY));
	if (max_du < 1.0e-7) return N;
	float step_scale = min(1.0, max_step / max_du);
	float sample_k = step_scale * 0.65;
	vec2 offX = duX * sample_k;
	vec2 offY = duY * sample_k;

	const vec3 luma_w = vec3(0.299, 0.587, 0.114);
	float hC = sqrt(max(dot(center_albedo, luma_w), 0.0));
	float hR = sqrt(max(dot(texture(gtexture, tex_uv + offX, lod_bias).rgb, luma_w), 0.0));
	float hU = sqrt(max(dot(texture(gtexture, tex_uv + offY, lod_bias).rgb, luma_w), 0.0));

	float inv_span = 1.0 / max(sample_k, 0.20);
	float dHdx = clamp((hR - hC) * inv_span, -0.42, 0.42);
	float dHdy = clamp((hU - hC) * inv_span, -0.42, 0.42);

	vec3 surf_grad = sign(det) * (dHdx * r1 + dHdy * r2);
	vec3 grad_n = surf_grad / max(abs(det), 1.0e-8);
	float slope = length(grad_n) * bump_depth_m;
	const float max_slope = 1.05;
	if (slope > max_slope) {
		grad_n *= max_slope / max(slope, 1.0e-6);
	}
	return normalize(N - bump_depth_m * grad_n);
}
#endif
"""


DEFERRED4_CONTACT_SHADOW_FN = r"""
float projecty_headlamp_contact_shadow(
	vec3 view_pos,
	vec3 scene_pos,
	vec3 flat_normal,
	vec3 hl_pos,
	ivec2 texel,
	bool is_hand,
	bool is_dh_terrain
) {
	if (is_hand || is_dh_terrain || projectyHeadlampPower <= 0.001) return 1.0;

	vec3 from_light_scene = scene_pos - hl_pos;
	float scene_dist_sq = dot(from_light_scene, from_light_scene);
	float max_r = min(projectyHeadlampBeam.x, 22.0);
	if (scene_dist_sq < 0.1225 || scene_dist_sq > max_r * max_r) return 1.0;
	if (scene_dist_sq > 23.04) {
		float spill_outer = min(projectyHeadlampSpill.y, 0.58) - 0.04;
		if (dot(from_light_scene * inversesqrt(scene_dist_sq), projectyHeadlampDir) < spill_outer) return 1.0;
	}

	vec3 l_view = scene_to_view_space(hl_pos);
	vec3 to_light = l_view - view_pos;
	float dist_to_light = length(to_light);
	if (dist_to_light < 0.35 || dist_to_light > max_r) return 1.0;

	vec3 ray_dir = to_light / dist_to_light;
	vec3 view_n = normalize(mat3(gbufferModelView) * flat_normal);
	if (dot(view_n, ray_dir) < -0.15) return 1.0;

	float dither = r1(frameCounter, texelFetch(noisetex, texel & 511, 0).b);
	float trace_len = min(dist_to_light * 0.58, clamp(dist_to_light * 0.38, 0.45, 2.60));
	vec3 p0 = view_pos + view_n * (0.018 + 0.008 * abs(view_pos.z));

	const int steps = 12;
	ivec2 max_texel = max(ivec2(view_res * taau_render_scale) - 1, ivec2(0));
	float occ = 0.0;

	for (int i = 0; i < steps; ++i) {
		float u = (float(i) + dither) / float(steps);
		float step_d = trace_len * (0.14 * u + 0.86 * u * u);
		vec3 p_sample = p0 + ray_dir * step_d;
		if (p_sample.z > -near * 1.15) break;

		vec3 s_pos = view_to_screen_space(gbufferProjection, p_sample, true);
		if (s_pos.x <= 0.002 || s_pos.x >= 0.998 || s_pos.y <= 0.002 || s_pos.y >= 0.998) break;

		ivec2 s_texel = clamp(ivec2(s_pos.xy * view_res * taau_render_scale), ivec2(0), max_texel);
		float s_depth = texelFetch(depthtex1, s_texel, 0).x;
		if (s_depth < hand_depth || s_depth >= 0.99998) continue;

		// screen_to_view_space_depth returns POSITIVE linear depth (-view.z).
		float scene_z = screen_to_view_space_depth(gbufferProjectionInverse, s_depth);
		float ray_z = -p_sample.z;
		float diff = ray_z - scene_z; // > 0 means scene occluder sits in front of the light ray
		float bias = 0.018 + 0.009 * ray_z;
		float thickness = 0.095 + 0.065 * ray_z;

		if (diff > bias && diff < thickness * 2.5) {
			float hit = smoothstep(bias, bias + 0.045, diff)
			          * (1.0 - smoothstep(thickness, thickness * 2.5, diff));
			float edge = smoothstep(0.0, 0.05, min(min(s_pos.x, 1.0 - s_pos.x), min(s_pos.y, 1.0 - s_pos.y)));
			float fade = 1.0 - smoothstep(0.68, 1.0, u);
			occ = max(occ, hit * edge * fade);
			if (occ > 0.98) break;
		}
	}

	float range_fade = 1.0 - smoothstep(14.0, 22.0, dist_to_light);
	return 1.0 - occ * 0.90 * range_fade;
}

// Fast 8-tap hemisphere screen-space AO restricted to first-person hand_depth so weapon
// rails, optic housings and receiver crevices get crisp contact shadows without halos.
float projecty_hand_ao(vec2 screen_uv, float raw_depth, vec3 flat_normal, ivec2 texel) {
	vec3 p_c = screen_to_view_space(gbufferProjectionInverse, vec3(screen_uv, raw_depth), true);
	vec3 v_n = normalize(mat3(gbufferModelView) * flat_normal);
	float z_scale = max(abs(p_c.z), 0.02);
	float max_dist = z_scale * 0.26;
	const float bias_ndot = 0.12;

	vec2 dither = r2(frameCounter, vec2(
		texelFetch(noisetex, texel & 511, 0).b,
		texelFetch(noisetex, (texel + 173) & 511, 0).b
	));
	float angle0 = dither.x * 6.2831853;
	vec2 scaled_res = max(view_res * taau_render_scale, vec2(1.0));
	ivec2 max_texel = max(ivec2(scaled_res) - 1, ivec2(0));
	vec2 px_size = vec2(1.0) / scaled_res;

	const int taps = 8;
	float occ = 0.0;
	for (int i = 0; i < taps; ++i) {
		float a = angle0 + float(i) * (6.2831853 / float(taps));
		float rad_px = mix(3.0, 22.0, (float(i) + dither.y) / float(taps));
		vec2 s_uv = screen_uv + vec2(cos(a), sin(a)) * (rad_px * px_size);
		if (s_uv.x <= 0.0 || s_uv.x >= 1.0 || s_uv.y <= 0.0 || s_uv.y >= 1.0) continue;

		ivec2 s_texel = clamp(ivec2(s_uv * scaled_res), ivec2(0), max_texel);
		float s_d = texelFetch(depthtex1, s_texel, 0).x;
		if (s_d >= hand_depth || s_d <= 0.0001) continue;

		vec3 p_s = screen_to_view_space(gbufferProjectionInverse, vec3(s_uv, s_d), true);
		vec3 diff = p_s - p_c;
		float dist = length(diff);
		if (dist < 1.0e-5 || dist > max_dist) continue;

		float ndot = dot(diff / dist, v_n);
		float range_w = 1.0 - smoothstep(max_dist * 0.35, max_dist, dist);
		occ += smoothstep(bias_ndot, 0.72, ndot) * range_w;
	}
	return 1.0 - clamp((occ / float(taps)) * 1.45, 0.0, 0.64);
}
"""


COMPOSITE0_HEADLAMP_VL = r"""
			// Project Y Underground Test: subtle dusty volumetric spotlight cone for visible headlamp (suppressed for wide NVG IR).
			float projecty_vl_vis = smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
			if (projectyHeadlampPower > 0.001 && projecty_vl_vis > 0.001 && depth0 >= hand_depth) {
				float hl_dark = 1.0 - smoothstep(0.05, 0.42, max(eye_skylight, skylight)) * smoothstep(-0.10, 0.18, sun_dir.y);
				if (hl_dark > 0.01) {
					vec3 cam_origin = gbufferModelViewInverse[3].xyz;
					vec3 ray_vec = scene_pos - cam_origin;
					float ray_len = length(ray_vec);
					float surf_dist = (depth0 == 1.0) ? 20.0 : ray_len;
					float t_min = 1.60;
					float t_max = min(surf_dist, 18.0);
					if (t_max > t_min && ray_len > 1.0e-4) {
						vec3 r_dir = ray_vec / ray_len;
						vec3 hl_pos = projectyHeadlampPos;
						if (dot(hl_pos, hl_pos) < 0.09) {
							hl_pos += gbufferModelViewInverse[1].xyz * 0.22 - gbufferModelViewInverse[0].xyz * 0.14 + gbufferModelViewInverse[2].xyz * 0.04;
						}
						float span = t_max - t_min;
						const int vl_steps = 8;
						float scatter = 0.0;
						float core_outer = max(projectyHeadlampBeam.z - 0.040, 0.85);
						for (int s = 0; s < vl_steps; ++s) {
							float t = t_min + span * ((float(s) + dither) / float(vl_steps));
							vec3 p_scene = cam_origin + r_dir * t;
							vec3 v_light = p_scene - hl_pos;
							float d = length(v_light);
							if (d < 0.50) continue;
							float c = dot(v_light / d, projectyHeadlampDir);
							float core = smoothstep(core_outer, projectyHeadlampBeam.y, c);
							float outer = smoothstep(0.68, 0.94, c) * 0.06;
							float cone = core * core + outer;
							if (cone <= 0.001) continue;
							vec3 p_world = p_scene + cameraPosition;
							float dust_n = texture(colortex0, p_world * 0.12 + vec3(0.014, -0.024, 0.010) * frameTimeCounter).r;
							float dust = 0.45 + 0.95 * dust_n;
							float near_fade = smoothstep(t_min, t_min + 3.6, t);
							float atten = exp(-d * 0.12) / (1.0 + 0.075 * d * d);
							scatter += cone * dust * near_fade * atten;
						}
						float step_len = span / float(vl_steps);
						vec3 hl_fog = projectyHeadlampColor * vec3(0.92, 0.95, 1.00)
						            * (scatter * step_len * 0.0085 * projectyHeadlampPower * projecty_vl_vis * hl_dark);
						fog[0] += hl_fog;
					}
				}
			}
"""


def build_shaderpack(source: Path) -> tuple[dict[str, bytes], dict]:
    with ZipFile(source) as z:
        if z.testzip() is not None:
            raise ValueError("Corrupt source shaderpack")
        entries = {name: z.read(name) for name in z.namelist()}

    def read(name: str) -> str:
        return entries[name].decode("utf-8").replace("\r\n", "\n").replace("\r", "")

    def write(name: str, text: str) -> None:
        entries[name] = text.encode("utf-8")

    # 1. settings.glsl: enable GTAO, labPBR normal/specular mapping, CAS, deep cave darkness;
    #    disable 4-ray rough SSR (keeps SPECULAR_MAPPING labPBR/GGX while avoiding 64-tap bicubic
    #    sky reflection storms on iron_bars/metals) and set VL_QUALITY=1 (8-25 steps instead of 16-50).
    settings = set_options(read("shaders/settings.glsl"), {
        "GTAO": "true",
        "NORMAL_MAPPING": "true",
        "SPECULAR_MAPPING": "true",
        "SSR_ROUGHNESS_SUPPORT": "false",
        "VL_QUALITY": "1",
        "CAS": "true",
        "CAS_INTENSITY": "0.50",
        "CAVE_LIGHTING_I": "0.050",
        "VIGNETTE": "false",
    })
    write("shaders/settings.glsl", settings)

    # 2. deferred3.glsl: close-range deep-crevice GTAO keeping Hysteria's fast 2x3 sampling (12 taps/px)
    d3 = read("shaders/program/deferred3.glsl")
    d3 = replace_once(d3, "#define GTAO_RADIUS        2.0", "#define GTAO_RADIUS        1.65", "GTAO_RADIUS")
    d3 = replace_once(d3, "#define GTAO_FALLOFF_START 0.75", "#define GTAO_FALLOFF_START 0.65", "GTAO_FALLOFF_START")
    d3 = replace_once(
        d3,
        "float ao_radius = max(0.25 + 0.75 * smoothstep(0.0, 81.0, length_squared(view_pos)), 0.5);",
        "float ao_radius = max(0.28 + 0.72 * smoothstep(0.0, 49.0, length_squared(view_pos)), 0.42);",
        "GTAO radius",
    )
    d3 = replace_once(
        d3,
        "const float albedo = 0.2; // albedo of surroundings (for multibounce approx)",
        "const float albedo = 0.08; // Project Y Underground Test: deeper crevice occlusion",
        "GTAO multibounce albedo",
    )
    d3 = replace_once(
        d3,
        "\tdepth += 0.38 * float(depth < hand_depth); // Hand lighting fix from Capt Tatsu",
        "\tif (depth < hand_depth) {\n\t\tao.xyz = vec3(1.0, 1.0, 1.0 - (depth + 0.38));\n\t\treturn;\n\t}\n\tdepth += 0.38 * float(depth < hand_depth); // Hand lighting fix from Capt Tatsu",
        "deferred3 skip world GTAO on first-person hand",
    )
    write("shaders/program/deferred3.glsl", d3)

    # 3. solid.glsl: safe orthogonalized TBN + labPBR cavity AO + 2-tap Mikkelsen auto-bump (<=16m)
    solid = read("shaders/program/gbuffer/solid.glsl")
    solid = replace_once(
        solid,
        "const float lod_bias = log2(taau_render_scale);",
        "const float lod_bias = log2(taau_render_scale);\n\n" + SOLID_AUTOBUMP_HELPERS,
        "solid auto-bump helpers",
    )
    solid = replace_once(
        solid,
        "\tvec4 base_color   = read_tex(gtexture) * tint;",
        "\tvec4 projecty_raw_tex = read_tex(gtexture);\n\tvec4 base_color   = projecty_raw_tex * tint;",
        "solid capture raw albedo",
    )
    solid = replace_once(
        solid,
        "#ifdef NORMAL_MAPPING\n\tvec3 normal_map   = read_tex(normals).xyz;\n#endif",
        "#ifdef NORMAL_MAPPING\n\t#if defined PROGRAM_GBUFFERS_ENTITIES\n\tvec3 normal_map   = texture(normals, uv, lod_bias + (material_mask == 240u ? 0.50 : 0.0)).xyz;\n\t#else\n\tvec3 normal_map   = read_tex(normals).xyz;\n\t#endif\n#endif",
        "solid entity normal map mip bias",
    )
    old_solid_nm = """#ifdef NORMAL_MAPPING
\tvec3 normal; float material_ao;
\tdecode_normal_map(normal_map, normal, material_ao);

\t#if defined PROGRAM_GBUFFERS_ENTITIES || defined PROGRAM_GBUFFERS_HAND
normal = normalize(tbn * normal);
#else
normal = tbn * normal;
#endif

\tadjusted_light_levels *= mix(0.7, 1.0, material_ao);

\t#ifdef DIRECTIONAL_LIGHTMAPS
\tadjusted_light_levels *= get_directional_lightmaps(normal);
\t#endif
#endif"""
    new_solid_nm = """#if !defined NO_NORMAL
\t#if defined PROGRAM_GBUFFERS_ENTITIES
\tvec3 projecty_geom_normal = normalize(tbn[2]) * (gl_FrontFacing ? 1.0 : -1.0);
\t#elif defined PROGRAM_GBUFFERS_HAND
\tvec3 projecty_geom_normal = normalize(tbn[2]);
\t#else
\tvec3 projecty_geom_normal = tbn[2];
\t#endif
#endif
#ifdef NORMAL_MAPPING
\tvec3 normal; float material_ao = 1.0;
\t#if defined NO_NORMAL
\tnormal = vec3(0.0, 1.0, 0.0);
\t#else
\tvec3 geom_normal = projecty_geom_normal;
\tbool has_normal_map = (length(normal_map.xy - vec2(0.5)) > 0.012) || (normal_map.z < 0.98);
\tif (has_normal_map) {
\t\tdecode_normal_map(normal_map, normal, material_ao);
\t\t#if !defined PROGRAM_GBUFFERS_ENTITIES && !defined PROGRAM_GBUFFERS_HAND
\t\tnormal.xy *= 1.15;
\t\tnormal.z = sqrt(clamp01(1.0 - dot(normal.xy, normal.xy)));
\t\t#endif
\t\tmat3 safe_tbn = projecty_safe_tbn(tbn, scene_pos, uv, geom_normal);
\t\tnormal = normalize(safe_tbn * normal);
\t\t#if defined PROGRAM_GBUFFERS_HAND
\t\tadjusted_light_levels *= mix(0.85, 1.0, material_ao);
\t\t#else
\t\tadjusted_light_levels *= mix(0.55, 1.0, material_ao);
\t\tbase_color.rgb *= mix(0.70, 1.0, material_ao);
\t\t#endif
\t} else {
\t\tnormal = geom_normal;
\t\tbool allow_bump = (material_mask != 1u) && (material_mask < 2u || material_mask > 5u) && (material_mask != 18u) && (material_mask != 32u) && (material_mask != 80u);
\t\tfloat dist_sq = dot(scene_pos, scene_pos);
\t\tif (allow_bump && dist_sq < 256.0) {
\t\t\tfloat dist_fade = 1.0 - smoothstep(7.0, 16.0, sqrt(dist_sq));
\t\t\t#if defined PROGRAM_GBUFFERS_HAND
\t\t\tfloat bump_depth = 0.0;
\t\t\t#elif defined PROGRAM_GBUFFERS_ENTITIES
\t\t\tfloat bump_depth = 0.0045 * dist_fade;
\t\t\t#else
\t\t\tfloat bump_depth = 0.0070 * dist_fade;
\t\t\t#endif
\t\t\tif (bump_depth > 0.0002) {
\t\t\t\tnormal = projecty_auto_bump(geom_normal, scene_pos, uv, projecty_raw_tex.rgb, bump_depth);
\t\t\t}
\t\t}
\t}
\t#ifdef DIRECTIONAL_LIGHTMAPS
\tadjusted_light_levels *= get_directional_lightmaps(normal);
\t#endif
\t#endif
#endif"""
    solid = replace_once(solid, old_solid_nm, new_solid_nm, "solid normal mapping block")
    solid = replace_once(
        solid,
        "\t#if defined PROGRAM_GBUFFERS_ENTITIES || defined PROGRAM_GBUFFERS_HAND\n#define flat_normal normalize(tbn[2])\n#else\n#define flat_normal tbn[2]\n#endif",
        "\t#define flat_normal projecty_geom_normal",
        "solid flat_normal front-facing",
    )
    write("shaders/program/gbuffer/solid.glsl", solid)

    # 4. material.glsl: preserve HARDCODED_SPECULAR when a texture lacks _s.png, add rough matte response
    mat = read("shaders/include/misc/material.glsl")
    old_mat_lab = """\tmaterial.roughness = sqr(1.0 - specular_map.r);
\tmaterial.emission = max(material.emission, material.albedo * specular_map.a * float(specular_map.a != 1.0));"""
    new_mat_lab = """\tbool projecty_has_spec = (specular_map.r > 0.004) || (specular_map.g > 0.004) || (specular_map.b > 0.004)
\t                      || (specular_map.a > 0.004 && specular_map.a < 0.996);
\tif (!projecty_has_spec) {
\t\tif (!material.is_metal && material.sss_amount < 0.05 && material.roughness > 0.78) {
\t\t\tmaterial.roughness = 0.74;
\t\t\tmaterial.f0 = max(material.f0, vec3(0.030));
\t\t}
\t\treturn;
\t}
\tmaterial.roughness = sqr(1.0 - specular_map.r);
\tmaterial.emission = max(material.emission, material.albedo * specular_map.a * float(specular_map.a != 1.0));"""
    mat = replace_once(mat, old_mat_lab, new_mat_lab, "material labPBR default guard")
    write("shaders/include/misc/material.glsl", mat)

    # 5. headlamp.glsl: high-contrast spotlight + offset emitter + GGX Fresnel specular
    write("shaders/include/projecty/headlamp.glsl", HEADLAMP_GLSL)

    # 6. diffuse_lighting.glsl: accept headlamp contact shadow & origin in deferred4 + crisper underground AO
    diff = read("shaders/include/light/diffuse_lighting.glsl")
    diff = replace_once(
        diff,
        "\tfloat LoV\n) {",
        "\tfloat LoV\n#if defined PROGRAM_DEFERRED4\n\t, float projecty_hl_shadow\n\t, vec3 projecty_hl_pos\n\t, bool projecty_is_hand\n\t, float projecty_eye_tapetum\n#endif\n) {",
        "get_diffuse_lighting signature",
    )
    old_hl_block_v1 = (
        "\tvec3 projecty_hl_irr = projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao);\n"
        "\tvec3 projecty_an_irr, projecty_an_spec;\n"
        "\tprojecty_anomaly_lights(material, scene_pos, normal, flat_normal, ao, projecty_an_irr, projecty_an_spec);\n"
        "\tlighting += projecty_hl_irr + projecty_an_irr;\n"
        "\tvec3 projecty_hl_spec = projecty_headlamp_specular(material, scene_pos, normal, ao, projecty_hl_irr);"
    )
    old_hl_block_v2 = (
        "\tvec3 projecty_hl_irr = projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao);\n"
        "\tvec3 projecty_an_irr, projecty_an_spec;\n"
        "\tprojecty_anomaly_lights(material, scene_pos, normal, flat_normal, ao, projecty_an_irr, projecty_an_spec);\n"
        "\tlighting += projecty_hl_irr + projecty_an_irr;\n"
        "#if defined WORLD_OVERWORLD\n"
        "\tlighting += projecty_nvg_starlight(normal, shadows, light_levels.y, ao, directional_lighting, NoL, material.sss_amount, sun_dir.y, rainStrength);\n"
        "#endif\n"
        "\tvec3 projecty_hl_spec = projecty_headlamp_specular(material, scene_pos, normal, ao, projecty_hl_irr);"
    )
    new_hl_block = (
        "#if defined PROGRAM_DEFERRED4\n"
        "\tvec3 projecty_hl_irr, projecty_hl_spec;\n"
        "\tif (projecty_is_hand) {\n"
        "\t\tprojecty_headlamp_hand_lighting(material, scene_pos, normal, flat_normal, ao, gbufferModelViewInverse, projecty_hl_irr, projecty_hl_spec);\n"
        "\t} else {\n"
        "\t\tprojecty_hl_irr = projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao, projecty_hl_shadow, projecty_hl_pos);\n"
        "\t\tprojecty_hl_spec = projecty_headlamp_specular(material, scene_pos, normal, ao, projecty_hl_irr, projecty_hl_pos, projecty_hl_shadow, projecty_eye_tapetum);\n"
        "\t}\n"
        "#else\n"
        "\tvec3 projecty_hl_irr = projecty_headlamp_irradiance(scene_pos, normal, flat_normal, ao);\n"
        "\tvec3 projecty_hl_spec = projecty_headlamp_specular(material, scene_pos, normal, ao, projecty_hl_irr);\n"
        "#endif\n"
        "\tvec3 projecty_an_irr, projecty_an_spec;\n"
        "\tprojecty_anomaly_lights(material, scene_pos, normal, flat_normal, ao, projecty_an_irr, projecty_an_spec);\n"
        "\tlighting += projecty_hl_irr + projecty_an_irr;\n"
        "#if defined WORLD_OVERWORLD\n"
        "\tlighting += projecty_nvg_starlight(normal, shadows, light_levels.y, ao, directional_lighting, NoL, material.sss_amount, sun_dir.y, rainStrength);\n"
        "#endif"
    )
    diff = replace_once(
        diff,
        old_hl_block_v2 if old_hl_block_v2 in diff else old_hl_block_v1,
        new_hl_block,
        "diffuse_lighting headlamp call",
    )
    diff = replace_once(
        diff,
        "mix(1.0, metal_diffuse_amount, float(material.is_metal))",
        "mix(1.0, mix(metal_diffuse_amount, 0.78, smoothstep(0.06, 0.45, material.roughness)), float(material.is_metal))",
        "diffuse_lighting rough metal ambient fallback",
    )
    write("shaders/include/light/diffuse_lighting.glsl", diff)

    # 7. deferred4.glsl: compute headlamp origin + 16-step screen-space contact shadow and pass to get_diffuse_lighting
    d4 = read("shaders/program/deferred4.glsl")
    d4 = replace_once(
        d4,
        "\t\t// Apply common fog\n\t\tvec4 fog = common_fog(far, true);\n\t\tscene_color = mix(fog.rgb, scene_color.rgb, fog.a);",
        "\t\t// Apply common fog\n"
        "\t\tvec4 fog = common_fog(far, true);\n"
        "\t\tscene_color = mix(fog.rgb, scene_color.rgb, fog.a);\n"
        "#if defined WORLD_OVERWORLD\n"
        "\t\t// Subtle amplified night-sky horizon lift in NVG so distant trees & hills silhouette cleanly.\n"
        "\t\tfloat projecty_nvg_sky = clamp(projectyHeadlampPower, 0.0, 1.0)\n"
        "\t\t                       * (1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z))\n"
        "\t\t                       * (1.0 - smoothstep(-0.06, 0.18, sun_dir.y));\n"
        "\t\tif (projecty_nvg_sky > 0.001) {\n"
        "\t\t\tfloat horizon_glow = mix(0.48, 1.0, exp(-abs(world_dir.y) * 3.0));\n"
        "\t\t\tscene_color += vec3(0.052, 0.056, 0.062) * (horizon_glow * projecty_nvg_sky);\n"
        "\t\t}\n"
        "#endif",
        "deferred4 nvg sky horizon lift",
    )
    d4 = replace_once(
        d4,
        "\t\tvec3 border_fog_color = mix(atmosphere, horizon_color, sqr(horizon_factor)) * (1.0 - biome_cave);",
        "\t\tvec3 border_fog_color = mix(atmosphere, horizon_color, sqr(horizon_factor)) * (1.0 - biome_cave);\n"
        "\t\tfloat projecty_nvg_fog = clamp(projectyHeadlampPower, 0.0, 1.0)\n"
        "\t\t                       * (1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z))\n"
        "\t\t                       * (1.0 - smoothstep(-0.06, 0.18, sun_dir.y));\n"
        "\t\tborder_fog_color += vec3(0.048, 0.052, 0.058) * (projecty_nvg_fog * (1.0 - biome_cave));",
        "deferred4 nvg border fog lift",
    )
    d4 = replace_once(
        d4,
        "vec4 read_clouds(out float apparent_distance) {",
        DEFERRED4_CONTACT_SHADOW_FN + "\nvec4 read_clouds(out float apparent_distance) {",
        "deferred4 contact shadow fn",
    )
    d4 = replace_once(
        d4,
        "\tdepth += 0.38 * float(depth < hand_depth); // Hand lighting fix from Capt Tatsu",
        "\tfloat projecty_raw_depth = depth;\n\tbool projecty_is_hand = depth < hand_depth;\n\tdepth += 0.38 * float(projecty_is_hand); // Hand lighting fix from Capt Tatsu",
        "deferred4 hand flag",
    )
    d4 = replace_once(
        d4,
        "\t\t// Diffuse lighting\n\n\t\tscene_color = get_diffuse_lighting(",
        "\t\t// Project Y Underground Test v8: sparse damp/condensation patches on underground floors\n"
        "\t\tif (!projecty_is_hand && !is_dh_terrain && material_mask != 1u && material_mask != 240u && !material.is_metal && material.sss_amount < 0.05) {\n"
        "\t\t\tfloat ug_floor = (1.0 - smoothstep(0.01, 0.06, light_levels.y)) * smoothstep(0.88, 0.97, flat_normal.y);\n"
        "\t\t\tif (ug_floor > 0.001) {\n"
        "\t\t\t\tfloat floor_lvl = floor(world_pos.y * 0.35);\n"
        "\t\t\t\tvec2 floor_seed = vec2(floor_lvl * 0.19, floor_lvl * 0.31);\n"
        "\t\t\t\tfloat damp_coarse = texture(noisetex, world_pos.xz * 0.028 + floor_seed).w;\n"
        "\t\t\t\tfloat damp_mid    = texture(noisetex, world_pos.xz * 0.095 + floor_seed * 1.7 + vec2(0.37, 0.71)).y;\n"
        "\t\t\t\tfloat damp_fine   = texture(noisetex, world_pos.xz * 0.310 + vec2(0.13, 0.59)).r;\n"
        "\t\t\t\tfloat damp_n = damp_coarse * 0.62 + damp_mid * 0.28 + damp_fine * 0.10;\n"
        "\t\t\t\tfloat damp = smoothstep(0.55, 0.76, damp_n) * ug_floor;\n"
        "\t\t\t\tif (damp > 0.001) {\n"
        "\t\t\t\t\tmaterial.albedo *= (1.0 - 0.30 * damp);\n"
        "\t\t\t\t\tmaterial.roughness = mix(material.roughness, 0.19, damp);\n"
        "\t\t\t\t\tmaterial.f0 = max(material.f0, vec3(0.028 + 0.024 * damp));\n"
        "\t\t\t\t\tnormal = normalize(mix(normal, flat_normal, damp * 0.42));\n"
        "\t\t\t\t}\n"
        "\t\t\t}\n"
        "\t\t}\n"
        "\t\t// Extract mutant eye tapetum lucidum marker from dielectric F0 > 0.60, restoring real cornea F0\n"
        "\t\tfloat projecty_eye_tapetum = 0.0;\n"
        "\t\tif (material_mask == 240u && !material.is_metal && material.f0.x > 0.60) {\n"
        "\t\t\tprojecty_eye_tapetum = smoothstep(0.60, 0.80, material.f0.x);\n"
        "\t\t\tmaterial.f0 = mix(material.f0, vec3(0.055), projecty_eye_tapetum);\n"
        "\t\t}\n\n"
        "\t\t// Project Y: Rebalance first-person weapon & hand PBR + clean AO.\n"
        "\t\t// TaCZ _s.png tags ~99% of guns (even grey receivers & polymer) as raw Iron (G=230),\n"
        "\t\t// which crushes diffuse to 10% without an environment cubemap/rough SSR.\n"
        "\t\t// Keep true gunmetal grey diffuse + satin steel specular without world-GTAO bleed.\n"
        "\t\tif (projecty_is_hand) {\n"
        "\t\t\tao = 1.0;\n"
        "\t\t\tif (material.is_metal) {\n"
        "\t\t\t\tmaterial.is_metal = false;\n"
        "\t\t\t\tmaterial.is_hardcoded_metal = false;\n"
        "\t\t\t\tmaterial.roughness = clamp(mix(material.roughness, 0.48, 0.45), 0.36, 0.70);\n"
        "\t\t\t\tmaterial.f0 = mix(vec3(0.045), clamp(material.albedo * 1.40 + vec3(0.040), vec3(0.045), vec3(0.22)), 0.65);\n"
        "\t\t\t\tmaterial.ssr_multiplier = 0.0;\n"
        "\t\t\t} else {\n"
        "\t\t\t\tmaterial.roughness = max(material.roughness, 0.48);\n"
        "\t\t\t\tmaterial.f0 = min(material.f0, vec3(0.045));\n"
        "\t\t\t\tmaterial.ssr_multiplier = 0.0;\n"
        "\t\t\t}\n"
        "\t\t}\n"
        "\t\tvec3 projecty_hl_pos = projecty_headlamp_origin(gbufferModelViewInverse);\n"
        "\t\tfloat projecty_hl_shadow = projecty_headlamp_contact_shadow(\n"
        "\t\t\tview_pos, scene_pos, flat_normal, projecty_hl_pos, texel, projecty_is_hand, is_dh_terrain\n"
        "\t\t);\n\n"
        "\t\t// Diffuse lighting\n\n\t\tscene_color = get_diffuse_lighting(",
        "deferred4 headlamp contact shadow call",
    )
    d4 = replace_once(
        d4,
        "\t\t\tNoH,\n\t\t\tLoV\n\t\t);",
        "\t\t\tNoH,\n\t\t\tLoV,\n\t\t\tprojecty_hl_shadow,\n\t\t\tprojecty_hl_pos,\n\t\t\tprojecty_is_hand,\n\t\t\tprojecty_eye_tapetum\n\t\t);",
        "deferred4 pass headlamp shadow",
    )
    d4 = replace_once(
        d4,
        "\t\tscene_color += get_specular_highlight(material, NoL, NoV, NoH, LoV, LoH) * light_color * shadows * ao;",
        "\t\t// Project Y: Screen-space geometric & normal-map Specular AA (Kaplanyan 2016)\n"
        "\t\t// Kills shimmering white sun-sparkle dots on curved normal-mapped mutants\n"
        "\t\t// while keeping smooth eyes, wet blood and close-up sheen razor-sharp.\n"
        "\t\tvec3 projecty_dndx = dFdx(normal);\n"
        "\t\tvec3 projecty_dndy = dFdy(normal);\n"
        "\t\tfloat projecty_n_var = dot(projecty_dndx, projecty_dndx) + dot(projecty_dndy, projecty_dndy);\n"
        "\t\tif (isnan(projecty_n_var) || isinf(projecty_n_var)) projecty_n_var = 0.0;\n"
        "\t\tMaterial projecty_sun_mat = material;\n"
        "\t\tif (!projecty_is_hand && !is_dh_terrain) {\n"
        "\t\t\tfloat aa_k   = (material_mask == 240u) ? 2.40 : 0.65;\n"
        "\t\t\tfloat aa_cap = (material_mask == 240u) ? 0.58 : 0.22;\n"
        "\t\t\tfloat aa_r2  = min(aa_k * projecty_n_var, aa_cap);\n"
        "\t\t\tprojecty_sun_mat.roughness = sqrt(clamp01(sqr(material.roughness) + aa_r2));\n"
        "\t\t}\n"
        "\t\tvec3 projecty_sun_spec = get_specular_highlight(projecty_sun_mat, NoL, NoV, NoH, LoV, LoH) * light_color * shadows * ao;\n"
        "\t\tif (material_mask == 240u) {\n"
        "\t\t\t// Soft-knee firefly limiter on sunlit mutant skin so isolated micro-facets never explode into white dots\n"
        "\t\t\tprojecty_sun_spec = projecty_sun_spec / (vec3(1.0) + projecty_sun_spec * 0.45);\n"
        "\t\t}\n"
        "\t\tscene_color += projecty_sun_spec;",
        "deferred4 specular AA and mutant firefly limiter",
    )
    write("shaders/program/deferred4.glsl", d4)

    # 7b. composite1.glsl: restore real wet-cornea F0 on mutant eyes so daytime sky reflections stay natural,
    #     and skip sky-only reflection lookup underground where skylight == 0 multiplies it to zero anyway.
    c1 = read("shaders/program/composite1.glsl")
    c1 = replace_once(
        c1,
        "\tdepth0 += 0.38 * float(depth0 < hand_depth); // Hand lighting fix from Capt Tatsu",
        "\tbool projecty_is_hand_c1 = depth0 < hand_depth;\n\tdepth0 += 0.38 * float(projecty_is_hand_c1); // Hand lighting fix from Capt Tatsu",
        "composite1 hand flag",
    )
    c1 = replace_once(
        c1,
        "\t\tdecode_specular_map(specular_map, material);",
        "\t\tdecode_specular_map(specular_map, material);\n"
        "\t\tif (material_mask == 240u && !material.is_metal && material.f0.x > 0.60) {\n"
        "\t\t\tmaterial.f0 = vec3(0.055);\n"
        "\t\t}",
        "composite1 eye cornea f0",
    )
    c1 = replace_once(
        c1,
        "\tif (material.ssr_multiplier > eps && (depth0 < 1.0 || front_is_dh_terrain)) {",
        "#if !defined ENVIRONMENT_REFLECTIONS && defined WORLD_OVERWORLD\n"
        "\tbool projecty_run_refl = is_water || light_levels.y >= 0.01;\n"
        "#else\n"
        "\tconst bool projecty_run_refl = true;\n"
        "#endif\n"
        "\tif (projecty_run_refl && !projecty_is_hand_c1 && material.ssr_multiplier > eps && (depth0 < 1.0 || front_is_dh_terrain)) {",
        "composite1 skip sky-only reflections underground and on hand",
    )
    write("shaders/program/composite1.glsl", c1)

    # 7c. specular_lighting.glsl: dampen grazing mirror Fresnel & smooth low-NoV/NoL rolloff on rough
    #     non-water surfaces so curved mutant/NPC geometry never explodes into bright white sky-mirror
    #     bands or blocky black texel dropouts when SSR_ROUGHNESS_SUPPORT is disabled.
    spec_l = read("shaders/include/light/specular_lighting.glsl")
    spec_l = replace_once(
        spec_l,
        "\tvec3 reflection  = trace_specular_ray(screen_pos, view_pos, ray_dir, dither, skylight, SSR_INTERSECTION_STEPS_SMOOTH, SSR_REFINEMENT_STEPS, 0);\n"
        "\t     reflection *= albedo_tint * fresnel;",
        "\tfloat projecty_rough_guard = 1.0;\n"
        "\tif (!is_water && material.roughness > 0.05) {\n"
        "\t\tfloat rough_ceiling = max(material.f0.x, sqr(1.0 - material.roughness));\n"
        "\t\tif (!material.is_metal && !material.is_hardcoded_metal) {\n"
        "\t\t\tfresnel = min(fresnel, vec3(rough_ceiling));\n"
        "\t\t}\n"
        "\t\tprojecty_rough_guard = smoothstep(0.02, 0.22, NoV) * smoothstep(0.02, 0.22, NoL);\n"
        "\t}\n\n"
        "\tvec3 reflection  = trace_specular_ray(screen_pos, view_pos, ray_dir, dither, skylight, SSR_INTERSECTION_STEPS_SMOOTH, SSR_REFINEMENT_STEPS, 0);\n"
        "\t     reflection *= albedo_tint * fresnel * projecty_rough_guard;",
        "specular_lighting rough grazing fresnel guard",
    )
    write("shaders/include/light/specular_lighting.glsl", spec_l)

    # 8. composite0.glsl: add dusty volumetric spotlight cone for headlamp in dark areas
    c0 = read("shaders/program/composite0.glsl")
    c0 = replace_once(
        c0,
        "uniform float eye_skylight;\nuniform float desert_sandstorm;",
        "uniform float eye_skylight;\nuniform float desert_sandstorm;\n\n"
        "uniform float projectyHeadlampPower;\n"
        "uniform vec3 projectyHeadlampPos;\n"
        "uniform vec3 projectyHeadlampDir;\n"
        "uniform vec4 projectyHeadlampBeam;\n"
        "uniform vec4 projectyHeadlampSpill;\n"
        "uniform vec3 projectyHeadlampColor;",
        "composite0 headlamp uniforms",
    )
    c0 = replace_once(
        c0,
        "\t\t\t\tfog[0] *= projecty_vl_sky;\n\t\t\t\tfog[1] = mix(vec3(1.0), fog[1], projecty_vl_sky);\n\t\t\t}",
        "\t\t\t\tfog[0] *= projecty_vl_sky;\n\t\t\t\tfog[1] = mix(vec3(1.0), fog[1], projecty_vl_sky);\n\t\t\t}\n"
        + COMPOSITE0_HEADLAMP_VL,
        "composite0 headlamp VL cone",
    )
    write("shaders/program/composite0.glsl", c0)

    # 9. grade.glsl: gentle underground vignette, minimal shadow toe, balanced contrast and warm/cool split toning
    grade = read("shaders/program/post/grade.glsl")
    grade = replace_once(
        grade,
        "vec3 grade_input(vec3 rgb) {\n\tfloat brightness = 0.83 * GRADE_BRIGHTNESS;\n\tfloat contrast   = 1.00 * GRADE_CONTRAST;",
        "vec3 grade_input(vec3 rgb) {\n"
        "\tfloat projecty_ug = 1.0 - smoothstep(0.02, 0.28, eye_skylight);\n"
        "\tfloat brightness = 0.83 * GRADE_BRIGHTNESS;\n"
        "\tfloat contrast   = 1.00 * GRADE_CONTRAST * mix(1.0, 1.07, projecty_ug);",
        "grade_input underground contrast",
    )
    grade = replace_once(
        grade,
        "\t// Brightness\n\trgb *= brightness;",
        "\t// Brightness\n\trgb *= brightness;\n\n"
        "\t// Project Y Underground Test v2: very light shadow toe keeping side-wall midtones intact\n"
        "\tfloat ug_lum = dot(rgb, luminance_weights);\n"
        "\trgb *= mix(1.0, smoothstep(0.0, 0.008, ug_lum + 0.0015), 0.12 * projecty_ug);",
        "grade_input shadow toe",
    )
    grade = replace_once(
        grade,
        "\trgb = gain(rgb, 1.05);\n\n\treturn sqr(rgb);",
        "\tfloat projecty_ug_out = 1.0 - smoothstep(0.02, 0.28, eye_skylight);\n"
        "\trgb = gain(rgb, mix(1.05, 1.07, projecty_ug_out));\n"
        "\tfloat out_luma = clamp01(dot(rgb, vec3(0.299, 0.587, 0.114)));\n"
        "\tvec3 ug_tint = mix(vec3(0.96, 0.98, 1.03), vec3(1.03, 1.00, 0.96), smoothstep(0.18, 0.72, out_luma));\n"
        "\trgb = clamp01(rgb * mix(vec3(1.0), ug_tint, 0.45 * projecty_ug_out));\n\n"
        "\treturn sqr(rgb);",
        "grade_output split toning",
    )
    grade = replace_once(
        grade,
        "#ifdef VIGNETTE\n\tscene_color *= vignette(uv);\n#endif",
        "#ifdef VIGNETTE\n\tscene_color *= vignette(uv);\n#endif\n"
        "\t// Project Y Underground Test v2: subtle corner vignette underground only (no keyhole)\n"
        "\tfloat projecty_ug_vig_amt = 1.0 - smoothstep(0.02, 0.28, eye_skylight);\n"
        "\tif (projecty_ug_vig_amt > 0.001) {\n"
        "\t\tvec2 v_uv = uv * 2.0 - 1.0;\n"
        "\t\tfloat r2 = dot(v_uv * vec2(0.92, 0.88), v_uv * vec2(0.92, 0.88));\n"
        "\t\tfloat ug_vig = mix(1.0, clamp(1.0 - 0.20 * smoothstep(0.55, 1.90, r2), 0.80, 1.0), projecty_ug_vig_amt);\n"
        "\t\tscene_color *= ug_vig;\n"
        "\t}",
        "grade underground vignette",
    )
    write("shaders/program/post/grade.glsl", grade)

    # 10. fxaa.glsl: balanced subpixel AA (0.35) — keeps world/concrete/watch sharp while suppressing
    # isolated bright sparkle pixels on moving silhouettes and fine textures.
    fxaa = read("shaders/program/post/fxaa.glsl")
    fxaa = replace_once(
        fxaa,
        "const float subpixel_quality  = 0.75;",
        "const float subpixel_quality  = 0.35; // Project Y: balanced sharpness + subpixel sparkle suppression",
        "fxaa subpixel_quality",
    )
    write("shaders/program/post/fxaa.glsl", fxaa)

    # 10b. final.glsl: bypass aggressive CAS sharpening on mutant pixels (material_mask == 240u) so
    #      CAS keeps walls/weapons/world crisp without turning mutant pores/fur into bright white dots.
    final_glsl = read("shaders/program/post/final.glsl")
    final_glsl = replace_once(
        final_glsl,
        "uniform sampler2D colortex0; // Scene color",
        "uniform sampler2D colortex0; // Scene color\nuniform sampler2D colortex1; // Packed G-buffer material ID",
        "final colortex1 uniform",
    )
    final_glsl = replace_once(
        final_glsl,
        "\tif (abs(MC_RENDER_QUALITY - 1.0) < 0.01) {\n\t\tscene_color = cas_filter(colortex0, texel, CAS_INTENSITY * 2.0 - 1.0);",
        "\tif (abs(MC_RENDER_QUALITY - 1.0) < 0.01) {\n"
        "\t\tscene_color = cas_filter(colortex0, texel, CAS_INTENSITY * 2.0 - 1.0);\n"
        "\t\tivec2 mat_size = textureSize(colortex1, 0);\n"
        "\t\tivec2 mat_texel = clamp(ivec2(uv * vec2(mat_size)), ivec2(0), mat_size - ivec2(1));\n"
        "\t\tbool is_mutant_px = (uint(round(texelFetch(colortex1, mat_texel, 0).y * 65535.0)) >> 8u) == 240u;\n"
        "\t\tif (is_mutant_px) {\n"
        "\t\t\tscene_color = mix(display_eotf(texelFetch(colortex0, texel, 0).rgb), scene_color, 0.12);\n"
        "\t\t}",
        "final attenuate CAS on mutants",
    )
    write("shaders/program/post/final.glsl", final_glsl)

    # 10c. mutant_taa.glsl: keep temporal smoothing over small micro-shimmer deltas while still
    #      rejecting genuine pose/silhouette changes immediately without ghosting.
    if "shaders/include/projecty/mutant_taa.glsl" in entries:
        mtaa = read("shaders/include/projecty/mutant_taa.glsl")
        mtaa = replace_once(
            mtaa,
            "\tfloat change = smoothstep(0.025, 0.10, difference);\n\treturn mix(alpha, max(alpha, 0.90), change);",
            "\tfloat change = smoothstep(0.055, 0.18, difference);\n\treturn mix(alpha, max(alpha, 0.85), change);",
            "mutant_taa shimmer tolerance",
        )
        write("shaders/include/projecty/mutant_taa.glsl", mtaa)

    manifest = {
        "profile": "Project Y Underground Lighting Test v2-perf",
        "source": source.name,
        "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
        "features": [
            "1: deep cave ambient (0.050), tight headlamp beam, underground vignette/contrast/split-tone, CAS, VL_QUALITY=1",
            "2: GTAO (2x3 fast, deeper crevices) + 12-step cone-culled screen-space headlamp contact shadows with offset emitter",
            "3: labPBR normal/specular mapping + 2-tap Mikkelsen auto-bump (<=16m) + GGX Fresnel headlamp specular + single-ray sky reflections",
            "4: 8-step volumetric dusty headlamp cone in composite0 using 3D Worley noise",
        ],
    }
    write("project-y-underground-test.json", json.dumps(manifest, indent=2) + "\n")
    return entries, manifest


def validate_with_moderngl(entries: dict[str, bytes], distant_horizons: bool = False) -> int:
    import moderngl

    settings_source = entries["shaders/settings.glsl"].decode("utf-8")

    @lru_cache(maxsize=None)
    def expand(name: str, stack: tuple[str, ...] = ()) -> str:
        if name in stack:
            raise ValueError(f"Shader include cycle: {name}")
        text = (settings_source if name == "shaders/settings.glsl" else entries[name].decode("utf-8")).replace("\r", "")

        def include(match: re.Match) -> str:
            target = match[1]
            path = "shaders" + target if target.startswith("/") else str(PurePosixPath(name).parent / target)
            return expand(path, stack + (name,))

        return re.sub(r'^\s*#include\s+"([^"]+)"[^\n]*$', include, text, flags=re.MULTILINE)

    enabled_options = set(re.findall(r"(?m)^[ \t]*#define[ \t]+(\w+)", settings_source))
    enabled_rules = dict(re.findall(
        r"(?m)^program\.([^\s=]+)\.enabled\s*=\s*(\w+)[ \t]*$",
        entries["shaders/shaders.properties"].decode("utf-8"),
    ))

    def enabled(program: str) -> bool:
        name = program.removeprefix("shaders/")
        if PurePosixPath(name).name.startswith("dh_") and not distant_horizons:
            return False
        rule = enabled_rules.get(name, enabled_rules.get(PurePosixPath(name).name, "true"))
        return rule == "true" or rule in enabled_options

    candidates = sorted(
        name[:-4] for name in entries
        if re.fullmatch(r"shaders/world(?:0|1|-1)/[^/]+\.vsh", name)
    )
    programs = [p for p in candidates if enabled(p)]

    ctx = moderngl.create_standalone_context(require=400)
    count = 0
    try:
        for program in programs:
            sources = {}
            for ext in ("vsh", "fsh"):
                src = expand(f"{program}.{ext}")
                defines = (
                    "#define IS_IRIS\n"
                    "#define MC_VERSION 12001\n"
                    "#define MC_SHADOW_QUALITY 1.0\n"
                    "#define MC_RENDER_QUALITY 1.0\n"
                )
                defines += "".join(f"#define MC_RENDER_STAGE_{n} {i}\n" for i, n in enumerate(RENDER_STAGES))
                if distant_horizons:
                    mats = "UNKNOWN LEAVES STONE WOOD METAL DIRT LAVA DEEPSLATE SNOW SAND TERRACOTTA NETHER_STONE WATER GRASS AIR ILLUMINATED".split()
                    defines += "#define DISTANT_HORIZONS\n"
                    defines += "".join(f"#define DH_BLOCK_{n} {i}\n" for i, n in enumerate(mats))
                    if PurePosixPath(program).name.startswith("dh_") and ext == "vsh":
                        defines += "int dhMaterialId;\n"
                src = re.sub(r"(?m)^(#version[^\n]+)", lambda m: m[1] + "\n" + defines, src, count=1)
                sources[ext] = src
            try:
                prog = ctx.program(vertex_shader=sources["vsh"], fragment_shader=sources["fsh"])
                prog.release()
                count += 1
            except Exception as exc:
                raise RuntimeError(f"GLSL error in {program} (DH={distant_horizons}):\n{exc}") from exc
    finally:
        ctx.release()
    return count


MUTANT_PBR_PROFILES: dict[str, dict] = {
    "krovosos/krovosos.png": {
        "kind": "body", "base_smooth": (0.24, 0.14), "wet_smooth": (0.76, 0.14),
        "norm_w": (3.6, 5.0, 3.2), "matte_factor": 0.55, "f0_base": 0.036,
        "eyes": [(38.6 / 1024.0, 36.9 / 1024.0, 34.0 / 1024.0)], "tapetum": 0.85,
    },
    "boar/boar.png": {
        "kind": "body", "base_smooth": (0.18, 0.12), "wet_smooth": (0.74, 0.14),
        "norm_w": (3.4, 4.6, 2.8), "matte_factor": 0.45, "f0_base": 0.032,
        "eyes": [(0.278, 0.625, 0.022)], "tapetum": 0.82,
    },
    "boar/boar_fur.png": {
        "kind": "fur", "base_smooth": (0.13, 0.08), "norm_w": (2.2, 2.0, 0.8), "f0_base": 0.024,
    },
    "cat/gray.png": {
        "kind": "body", "base_smooth": (0.14, 0.10), "wet_smooth": (0.74, 0.14),
        "norm_w": (2.8, 3.4, 2.0), "matte_factor": 0.40, "f0_base": 0.028,
        "eyes": [(0.845, 0.662, 0.022)], "tapetum": 0.88,
    },
    "chimera/chimera.png": {
        "kind": "body", "base_smooth": (0.22, 0.13), "wet_smooth": (0.76, 0.14),
        "norm_w": (3.8, 5.2, 3.4), "matte_factor": 0.45, "f0_base": 0.036,
        "eyes": [(0.328, 0.240, 0.015), (0.398, 0.242, 0.015), (0.495, 0.365, 0.012), (0.555, 0.365, 0.012)],
        "tapetum": 0.86,
    },
    "chimera/chimera_teeth.png": {
        "kind": "teeth", "base_smooth": (0.78, 0.13), "norm_w": (2.6, 2.2, 0.8), "f0_base": 0.056,
    },
    "dog/act_dogs_brown.png": {
        "kind": "body", "base_smooth": (0.18, 0.12), "wet_smooth": (0.76, 0.14),
        "norm_w": (3.0, 3.8, 2.2), "matte_factor": 0.45, "f0_base": 0.032,
        "eyes": [], "tapetum": 0.0,  # Blind dog: lore-accurate no eye reflection
    },
    "dog/act_dog_red_teeth.png": {
        "kind": "teeth", "base_smooth": (0.80, 0.12), "norm_w": (2.6, 2.2, 0.8), "f0_base": 0.058,
    },
    "flesh/flesh.png": {
        "kind": "body", "base_smooth": (0.24, 0.11), "wet_smooth": (0.78, 0.13),
        "norm_w": (3.8, 5.4, 3.6), "matte_factor": 0.45, "f0_base": 0.036,
        "wet_thresh": (0.045, 0.095, 1.38, 0.55),
        "eyes": [(0.908, 0.648, 0.025)], "tapetum": 0.80,
    },
    "pseudodog/pseudodog.png": {
        "kind": "body", "base_smooth": (0.15, 0.10), "wet_smooth": (0.76, 0.14),
        "norm_w": (3.0, 3.8, 2.2), "matte_factor": 0.45, "f0_base": 0.030,
        "eyes": [(0.105, 0.720, 0.018)], "tapetum": 0.86,
    },
    "pseudodog/pseudodog_fur.png": {
        "kind": "fur", "base_smooth": (0.13, 0.07), "norm_w": (2.2, 2.0, 0.8), "f0_base": 0.024,
    },
    "pseudogigant/psevdogigant.png": {
        "kind": "body", "base_smooth": (0.24, 0.15), "wet_smooth": (0.74, 0.14),
        "norm_w": (4.0, 5.8, 4.0), "matte_factor": 0.50, "f0_base": 0.038,
        "wet_thresh": (0.085, 0.120, 1.65, 0.65),
        "eyes": [(0.224, 0.304, 0.018)], "tapetum": 0.78,
    },
    "pseudogigant/psevdogigant_teeth.png": {
        "kind": "teeth", "base_smooth": (0.78, 0.12), "norm_w": (2.6, 2.2, 0.8), "f0_base": 0.056,
    },
    "snork/snork.png": {
        "kind": "snork", "base_smooth": (0.30, 0.16), "wet_smooth": (0.78, 0.13),
        "norm_w": (3.4, 4.6, 3.0), "matte_factor": 0.50, "f0_base": 0.040,
        "eyes": [], "tapetum": 0.0,  # Gas mask glass lens + metal rim handled explicitly
    },
    "tushkan/act_rat01.png": {
        "kind": "body", "base_smooth": (0.18, 0.12), "wet_smooth": (0.74, 0.14),
        "norm_w": (2.8, 3.4, 2.0), "matte_factor": 0.45, "f0_base": 0.032,
        "eyes": [(0.618, 0.556, 0.022)], "tapetum": 0.85,
    },
}


def generate_mutant_pbr_pair(src_tex: Path, profile: dict) -> tuple[bytes, bytes, dict]:
    """Generate labPBR 1.3 normal (_n.png) and specular (_s.png) maps for one mutant texture."""
    img = Image.open(src_tex).convert("RGBA")
    arr = np.asarray(img, dtype=np.float32) / 255.0
    r, g, b, alpha = arr[..., 0], arr[..., 1], arr[..., 2], arr[..., 3]
    h_res, w_res = r.shape
    scale = max(min(w_res, h_res) / 1024.0, 0.125)

    luma = np.clip(0.299 * r + 0.587 * g + 0.114 * b, 0.0, 1.0)
    height = np.sqrt(luma)
    # Fill transparent cutout background with median opaque height to prevent false edge spikes
    opaque = alpha > 0.25
    if not np.all(opaque) and np.any(opaque):
        fill_h = float(np.median(height[opaque]))
        height = np.where(opaque, height, fill_h)

    def grad(field: np.ndarray, sigma: float) -> tuple[np.ndarray, np.ndarray]:
        s = sigma * scale
        sm = gaussian_filter(field, sigma=s, mode="nearest") if s > 0.15 else field
        dx = sobel(sm, axis=1, mode="nearest") / 8.0
        dy = sobel(sm, axis=0, mode="nearest") / 8.0
        return dx, dy

    w1, w2, w3 = profile["norm_w"]
    # Filter out 1-px photo grain (sigma>=1.35) so sun specular never explodes into sparkling white dots,
    # while keeping medium/macro muscle, fold and scar relief crisp and deep.
    dx1, dy1 = grad(height, 1.35)
    dx2, dy2 = grad(height, 2.8)
    dx3, dy3 = grad(height, 6.5)

    nx = -(dx1 * (w1 * 0.42) + dx2 * (w2 * 0.85) + dx3 * w3)
    ny = +(dy1 * (w1 * 0.42) + dy2 * (w2 * 0.85) + dy3 * w3)
    nz = np.ones_like(nx)
    inv_len = 1.0 / np.sqrt(nx * nx + ny * ny + nz * nz + 1e-8)
    nx *= inv_len
    ny *= inv_len

    s_mid = max(5.0 * scale, 1.0)
    s_wide = max(18.0 * scale, 2.5)
    blur_mid = gaussian_filter(height, sigma=s_mid, mode="nearest")
    blur_wide = gaussian_filter(height, sigma=s_wide, mode="nearest")
    cavity = np.clip((height - blur_mid) * 2.8 + (height - blur_wide) * 1.4, -0.75, 0.25)
    dark_crevice = np.clip((luma - 0.04) / 0.26, 0.0, 1.0)
    ao = np.clip(0.88 + cavity * 0.65, 0.34, 1.0) * (0.58 + 0.42 * dark_crevice)
    ao = np.clip(ao, 0.30, 0.972)

    ridge = np.clip((height - blur_mid) * 3.0 + 0.5, 0.0, 1.0)
    kind = profile["kind"]
    yy_n, xx_n = np.mgrid[0:h_res, 0:w_res].astype(np.float32)
    u_grid = (xx_n + 0.5) / float(w_res)
    v_grid = (yy_n + 0.5) / float(h_res)

    metal_mask = np.zeros_like(r)
    eye_orb = np.zeros_like(r)
    tapetum_core = np.zeros_like(r)

    if kind in ("fur", "teeth"):
        s0, s1 = profile["base_smooth"]
        smoothness = np.clip(s0 + s1 * ridge, 0.10, 0.94)
        f0 = np.full_like(r, profile["f0_base"])
        if kind == "fur":
            ao = np.clip(0.70 + 0.26 * dark_crevice, 0.45, 0.96)
    else:
        # Wet blood / mouth / gums / open wounds
        max_gb = np.maximum(g, b)
        red_diff = r - max_gb
        red_ratio = r / (max_gb + 0.025)
        wd0, wd_span, wr0, wr_span = profile.get("wet_thresh", (0.020, 0.065, 1.18, 0.42))
        wet_raw = np.clip((red_diff - wd0) / wd_span, 0.0, 1.0) * np.clip((red_ratio - wr0) / wr_span, 0.0, 1.0)

        # Eye orbs (convex cornea normal + glassy smoothness + tapetum lucidum marker)
        for cu, cv, rad in profile.get("eyes", []):
            ex = (u_grid - cu) / max(rad, 1e-4)
            ey = (v_grid - cv) / max(rad, 1e-4)
            er2 = ex * ex + ey * ey
            orb = np.clip(1.0 - np.maximum(er2 - 0.50, 0.0) / 0.55, 0.0, 1.0)
            core = np.clip(1.0 - np.maximum(er2 - 0.38, 0.0) / 0.48, 0.0, 1.0)
            nx = nx * (1.0 - orb) + np.clip(ex * 0.45, -0.55, 0.55) * orb
            ny = ny * (1.0 - orb) + np.clip(-ey * 0.45, -0.55, 0.55) * orb
            ao = ao * (1.0 - orb) + 0.96 * orb
            eye_orb = np.maximum(eye_orb, orb)
            tapetum_core = np.maximum(tapetum_core, core)

        wet_mask = np.clip(
            gaussian_filter(np.maximum(wet_raw, eye_orb * 0.95), sigma=max(1.4 * scale, 0.6), mode="nearest") * 1.25,
            0.0, 1.0,
        )

        # Cool/desaturated matte areas (fur/cloth/grime)
        sat = (np.maximum(r, max_gb) - np.minimum(r, np.minimum(g, b))) / (np.maximum(r, max_gb) + 1e-4)
        cool = np.clip((b - r * 0.72) / 0.14 + (0.28 - sat) / 0.25, 0.0, 1.0)
        matte_mask = np.clip(
            gaussian_filter(cool * (1.0 - wet_mask), sigma=max(2.0 * scale, 0.8), mode="nearest"),
            0.0, 1.0,
        )

        bs0, bs1 = profile["base_smooth"]
        ws0, ws1 = profile["wet_smooth"]
        skin_smooth = bs0 + bs1 * ridge * dark_crevice
        smoothness = skin_smooth * (1.0 - profile["matte_factor"] * matte_mask)
        smoothness = smoothness * (1.0 - wet_mask) + (ws0 + ws1 * ridge) * wet_mask

        f0_base = profile["f0_base"]
        f0 = f0_base * (1.0 - 0.35 * matte_mask)
        f0 = f0 * (1.0 - wet_mask) + 0.058 * wet_mask

        # Special UV zones for Snork: military cloth, leather belt/boots, GP-5 rubber mask, glass lens & metal hardware
        if kind == "snork":
            # Left uniform fabric (matte)
            cloth = np.clip((0.41 - u_grid) / 0.03, 0.0, 1.0) * (1.0 - wet_mask)
            smoothness = smoothness * (1.0 - cloth) + (0.14 + 0.08 * ridge) * cloth
            f0 = f0 * (1.0 - cloth) + 0.024 * cloth

            # Leather belt (V=0.40..0.47, U<0.42) & metal buckle (U=0.03..0.10, V=0.41..0.47)
            belt = np.clip(1.0 - np.abs(v_grid - 0.435) / 0.035, 0.0, 1.0) * cloth
            smoothness = smoothness * (1.0 - belt) + (0.38 + 0.10 * ridge) * belt
            buckle = (
                np.clip(1.0 - np.abs(u_grid - 0.065) / 0.035, 0.0, 1.0)
                * np.clip(1.0 - np.abs(v_grid - 0.438) / 0.030, 0.0, 1.0)
            )
            metal_mask = np.maximum(metal_mask, buckle)

            # Boots (top right U>0.72, V<0.20)
            boots = np.clip((u_grid - 0.72) / 0.03, 0.0, 1.0) * np.clip((0.20 - v_grid) / 0.03, 0.0, 1.0)
            smoothness = smoothness * (1.0 - boots) + (0.30 + 0.12 * ridge) * boots

            # GP-5 rubber gas mask (U=0.44..0.74, V=0.58..1.0)
            gasmask = (
                np.clip((u_grid - 0.44) / 0.025, 0.0, 1.0)
                * np.clip((0.74 - u_grid) / 0.025, 0.0, 1.0)
                * np.clip((v_grid - 0.58) / 0.025, 0.0, 1.0)
            )
            smoothness = smoothness * (1.0 - gasmask) + (0.44 + 0.10 * ridge) * gasmask
            f0 = f0 * (1.0 - gasmask) + 0.044 * gasmask

            # Metal valve assembly at bottom of gas mask (U=0.46..0.60, V=0.86..0.99)
            valve = (
                np.clip((u_grid - 0.46) / 0.02, 0.0, 1.0)
                * np.clip((0.60 - u_grid) / 0.02, 0.0, 1.0)
                * np.clip((v_grid - 0.86) / 0.02, 0.0, 1.0)
            )
            metal_mask = np.maximum(metal_mask, valve * 0.85)

            # Circular glass lens at (0.525, 0.635), glass r=0.034, metal rim r=0.034..0.046
            lx = (u_grid - 0.525) / 0.034
            ly = (v_grid - 0.635) / 0.034
            lr = np.sqrt(lx * lx + ly * ly)
            lens_glass = np.clip((1.02 - lr) / 0.14, 0.0, 1.0)
            lens_rim = np.clip((lr - 0.94) / 0.12, 0.0, 1.0) * np.clip((1.36 - lr) / 0.14, 0.0, 1.0)

            nx = nx * (1.0 - lens_glass) + np.clip(lx * 0.25, -0.35, 0.35) * lens_glass
            ny = ny * (1.0 - lens_glass) + np.clip(-ly * 0.25, -0.35, 0.35) * lens_glass
            ao = ao * (1.0 - lens_glass) + 0.96 * lens_glass
            # High-gloss dusty glass lens catches sharp cold specular from headlamp & anomalies
            smoothness = smoothness * (1.0 - lens_glass) + 0.96 * lens_glass
            f0 = f0 * (1.0 - lens_glass) + 0.12 * lens_glass
            metal_mask = np.maximum(metal_mask, lens_rim)
            smoothness = smoothness * (1.0 - lens_rim) + 0.72 * lens_rim

        # Apply glassy cornea + tapetum lucidum marker on eyes (dielectric F0 ~ 0.78..0.88)
        if profile.get("tapetum", 0.0) > 0.0:
            smoothness = smoothness * (1.0 - eye_orb) + 0.97 * eye_orb
            f0 = f0 * (1.0 - tapetum_core) + profile["tapetum"] * tapetum_core

        smoothness = np.clip(smoothness, 0.12, 0.975)

    n_rgba = np.empty((h_res, w_res, 4), dtype=np.uint8)
    n_rgba[..., 0] = np.clip(np.round((nx * 0.5 + 0.5) * 255.0), 0, 255).astype(np.uint8)
    n_rgba[..., 1] = np.clip(np.round((ny * 0.5 + 0.5) * 255.0), 0, 255).astype(np.uint8)
    n_rgba[..., 2] = np.clip(np.round(ao * 255.0), 0, 248).astype(np.uint8)
    n_rgba[..., 3] = 255

    s_rgba = np.empty((h_res, w_res, 4), dtype=np.uint8)
    s_rgba[..., 0] = np.clip(np.round(smoothness * 255.0), 1, 255).astype(np.uint8)
    # labPBR G channel: 0..228 dielectric F0, 230 hardcoded Iron metal (for snork buckle/rim/valve)
    g_dielectric = np.clip(np.round(f0 * 255.0), 1, 228)
    g_channel = np.where(metal_mask > 0.5, 230.0, g_dielectric)
    s_rgba[..., 1] = np.clip(np.round(g_channel), 1, 255).astype(np.uint8)
    s_rgba[..., 2] = 0
    s_rgba[..., 3] = 255  # labPBR 1.3: alpha=255 means 0 emission

    def encode_png(rgba: np.ndarray) -> bytes:
        buf = io.BytesIO()
        Image.fromarray(rgba, mode="RGBA").save(buf, format="PNG", optimize=True)
        return buf.getvalue()

    stats = {
        "size": f"{w_res}x{h_res}",
        "med_smooth": int(np.median(s_rgba[..., 0])),
        "wet_pct": float((s_rgba[..., 0] >= 165).mean() * 100.0),
        "eye_px": int(((s_rgba[..., 1] >= 160) & (s_rgba[..., 1] <= 228)).sum()),
        "metal_px": int((s_rgba[..., 1] >= 230).sum()),
    }
    return encode_png(n_rgba), encode_png(s_rgba), stats


def build_all_mutants_pbr_pack(tex_root: Path) -> tuple[dict[str, bytes], dict[str, dict]]:
    """Generate labPBR 1.3 normal + specular maps for all 10 Project Y mutants (15 textures)."""
    mcmeta = {
        "pack": {
            "pack_format": 15,
            "description": "Project Y Test: All 10 Mutants labPBR Normals, Wet Specular & Tapetum Eyes",
        }
    }
    entries: dict[str, bytes] = {
        "pack.mcmeta": (json.dumps(mcmeta, indent=2) + "\n").encode("utf-8"),
    }
    all_stats: dict[str, dict] = {}
    for rel, profile in sorted(MUTANT_PBR_PROFILES.items()):
        src_path = tex_root / rel
        if not src_path.is_file():
            raise FileNotFoundError(f"Missing mutant texture: {src_path}")
        n_bytes, s_bytes, stats = generate_mutant_pbr_pair(src_path, profile)
        stem = rel.removesuffix(".png")
        entries[f"assets/projecty_mutants/textures/{stem}_n.png"] = n_bytes
        entries[f"assets/projecty_mutants/textures/{stem}_s.png"] = s_bytes
        all_stats[rel] = stats
    return entries, all_stats


def write_zip_atomic(path: Path, entries: dict[str, bytes]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=path.name + ".", suffix=".tmp", dir=path.parent)
    os.close(fd)
    try:
        with ZipFile(tmp, "w", compression=ZIP_DEFLATED, compresslevel=6) as z:
            for name, data in sorted(entries.items()):
                info = ZipInfo(name, date_time=(2026, 12, 27, 0, 0, 0))
                info.compress_type = ZIP_DEFLATED
                z.writestr(info, data)
        with ZipFile(tmp) as z:
            if z.testzip() is not None:
                raise RuntimeError(f"ZIP integrity check failed for {path}")
        os.replace(tmp, path)
    finally:
        Path(tmp).unlink(missing_ok=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--instance", type=Path, help="Prism instance path")
    parser.add_argument("--skip-install", action="store_true", help="Only build & validate into temp dir")
    parser.add_argument("--shader-only", action="store_true", help="Do not overwrite the PBR resourcepack")
    parser.add_argument("--pbr-only", action="store_true", help="Only rebuild the mutants labPBR resourcepack")
    args = parser.parse_args()

    inst = args.instance.resolve() if args.instance else read_instance_path()
    mc = inst / "minecraft"
    source = mc / "shaderpacks" / SOURCE_PACK_NAME
    if not source.is_file():
        raise FileNotFoundError(f"Source shaderpack not found: {source}")

    source_sha_before = hashlib.sha256(source.read_bytes()).hexdigest()
    entries = None
    if not args.pbr_only:
        entries, _ = build_shaderpack(source)
        c_std = validate_with_moderngl(entries, distant_horizons=False)
        print(f"OpenGL 4.0 validated (standard): {c_std} program pairs OK", flush=True)
        c_dh = validate_with_moderngl(entries, distant_horizons=True)
        print(f"OpenGL 4.0 validated (Distant Horizons): {c_dh} program pairs OK", flush=True)

    pbr_entries = None
    if not args.shader_only:
        pbr_entries, pbr_stats = build_all_mutants_pbr_pack(MUTANTS_TEXTURE_DIR)
        total_kb = sum(len(v) for v in pbr_entries.values()) // 1024
        print(f"Generated labPBR maps for {len(pbr_stats)} mutant textures ({total_kb} KiB total):", flush=True)
        for rel, st in pbr_stats.items():
            print(
                f"  {rel:36s} {st['size']:9s} medSmooth={st['med_smooth']:3d} "
                f"wet={st['wet_pct']:5.1f}% eyePx={st['eye_px']:4d} metalPx={st['metal_px']:5d}",
                flush=True,
            )

    if not args.skip_install:
        if entries is not None:
            out_shader = mc / "shaderpacks" / OUTPUT_PACK_NAME
            write_zip_atomic(out_shader, entries)
            src_txt = mc / "shaderpacks" / (SOURCE_PACK_NAME + ".txt")
            out_txt = mc / "shaderpacks" / (OUTPUT_PACK_NAME + ".txt")
            if src_txt.is_file() and not out_txt.exists():
                out_txt.write_bytes(src_txt.read_bytes())
            print(f"Installed shaderpack:   {out_shader}")
        if pbr_entries is not None:
            out_pbr = mc / "resourcepacks" / PBR_PACK_NAME
            write_zip_atomic(out_pbr, pbr_entries)
            print(f"Installed resourcepack: {out_pbr}")

    source_sha_after = hashlib.sha256(source.read_bytes()).hexdigest()
    assert source_sha_before == source_sha_after, "Source shaderpack changed unexpectedly!"
    print(f"Source shaderpack untouched (SHA-256: {source_sha_after[:16]}...)")


if __name__ == "__main__":
    main()
