"""Build an isolated Hysteria atmosphere experiment; never modify its source ZIP.

Requires the installed Project Y Hysteria 1.2.1, including its compatibility fixes.
Validation uses glslang without starting Minecraft or creating a graphics context.
"""

from __future__ import annotations

import argparse
from functools import lru_cache
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import subprocess
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED


DEV = Path(__file__).resolve().parents[1]
ASSETS = DEV / "assets-source/hysteria-overcast"
PACK_NAME = "Hysteria-Project-Y-Overcast-v8.zip"
MUTANT_TAA_PACK_NAME = "Hysteria-Project-Y-Overcast-v8-Mutant-TAA.zip"
FOG = "shaders/include/fog/air_fog_vl.glsl"
LIGHT = "shaders/include/light/colors/light_color.glsl"
CLOUDS = "shaders/include/sky/clouds.glsl"
SKY = "shaders/include/sky/sky.glsl"
MIST = "shaders/include/projecty/ground_mist.glsl"
SETTINGS = "shaders/settings.glsl"
SPACE = "shaders/include/utility/space_conversion.glsl"
SKY_TEXTURED = "shaders/program/gbuffer/skytextured.glsl"
TEMPORAL = "shaders/program/post/temporal.glsl"
CLOUD_TEMPORAL = "shaders/program/deferred2.glsl"
SHADER_PROPERTIES = "shaders/shaders.properties"
ENTITY_PROPERTIES = "shaders/entity.properties"
MUTANT_TAA = "shaders/include/projecty/mutant_taa.glsl"
DIFFUSE = "shaders/include/light/diffuse_lighting.glsl"
FILL = "shaders/include/projecty/outdoor_fill.glsl"
# Oculus 1.8.0 StandardMacros uses WorldRenderingPhase enum ordinals.
RENDER_STAGES = """NONE SKY SUNSET CUSTOM_SKY SUN MOON STARS VOID TERRAIN_SOLID
TERRAIN_CUTOUT_MIPPED TERRAIN_CUTOUT ENTITIES BLOCK_ENTITIES DESTROY OUTLINE DEBUG
HAND_SOLID TERRAIN_TRANSLUCENT TRIPWIRE PARTICLES CLOUDS RAIN_SNOW WORLD_BORDER
HAND_TRANSLUCENT""".split()


def properties(text: str) -> dict[str, str]:
    return dict(line.strip().split("=", 1) for line in text.splitlines()
                if line.strip() and not line.lstrip().startswith(("#", "!")))


def replace_once(text: str, old: str, new: str, label: str) -> str:
    if text.count(old) != 1:
        raise ValueError(f"Unrecognized Hysteria source ({label}); no output written")
    return text.replace(old, new, 1)


def set_options(text: str, options: dict[str, str]) -> str:
    for name, value in options.items():
        if not re.fullmatch(r"[A-Za-z0-9_.+\-]+", value):
            raise ValueError(f"Invalid shader option value: {name}")
        pattern = re.compile(
            r"(?m)^(?P<indent>[ \t]*)(?://[ \t]*)?#define[ \t]+" + re.escape(name)
            + r"(?P<tail>(?:[ \t]+[^\n]*)?)$"
        )
        matches = list(pattern.finditer(text))
        if not matches:
            constant = re.compile(r"(?m)^(const (?:float|int|bool)[ \t]+" + re.escape(name)
                                  + r"[ \t]*=[ \t]*)[^;\n]+;")
            text, count = constant.subn(lambda m: m[1] + value + ";", text)
            if count == 1:
                continue
        if len(matches) != 1:
            raise ValueError(f"Unknown or duplicate Hysteria option: {name}")
        match = matches[0]
        tail = match["tail"]
        comment = " //" + tail.split("//", 1)[1] if "//" in tail else ""
        if value in ("true", "false"):
            define = ("//" if value == "false" else "") + f"#define {name}"
        else:
            define = f"#define {name} {value}"
        text = text[:match.start()] + match["indent"] + define + comment + text[match.end():]
    return text


def build(source: Path, source_options: Path | None) -> tuple[dict[str, bytes], dict]:
    with ZipFile(source) as archive:
        if len(archive.namelist()) != len(set(archive.namelist())):
            raise ValueError("Duplicate entries in source shader")
        if archive.testzip() is not None:
            raise ValueError("Corrupt source shader")
        original = {name: archive.read(name) for name in archive.namelist()}
    entries = original.copy()

    # Keep this a derivative of the known version and retain Project Y's fixes.
    required_markers = {
        FOG: b"Project Y: quiet sunlight shafts",
        "shaders/program/gbuffer/solid.glsl": b"Project Y",
        "shaders/program/gbuffer/translucent.glsl": b"Project Y",
    }
    for name, marker in required_markers.items():
        if marker not in entries.get(name, b""):
            raise ValueError(f"Missing installed Project Y compatibility fix: {name}")
    if MIST in entries or FILL in entries:
        raise ValueError("Use the original Hysteria ZIP, not an already built experiment")

    def read(name: str) -> str:
        return entries[name].decode("utf-8").replace("\r\n", "\n").replace("\r", "")

    options = properties(source_options.read_text(encoding="utf-8-sig")) if source_options else {}
    options.update(properties((ASSETS / "profile.properties").read_text(encoding="utf-8")))
    settings = set_options(read(SETTINGS), options)
    entries[SETTINGS] = settings.encode("utf-8")

    fog = read(FOG)
    anchor = "vec2 air_fog_density(vec3 world_pos) {"
    fog = replace_once(fog, anchor, f'#include "/include/projecty/ground_mist.glsl"\n\n{anchor}', "fog helper")
    fog = replace_once(
        fog,
        "\tconst vec3 wind = 0.03 * vec3(1.0, 0.0, 0.7);\n\n"
        "\tfloat noise = texture(NOISE_3D, 0.015 * world_pos + wind * frameTimeCounter).x;\n\n"
        "\tdensity.y *= 2.0 * sqr(1.0 - noise);",
        "\tdensity.y *= projecty_ground_mist(world_pos);", "ground fog noise",
    )
    fog = replace_once(
        fog, "mix(0.12, 1.0, clamp(rainStrength, 0.0, 1.0))",
        "mix(0.10, 0.35, clamp(rainStrength, 0.0, 1.0))", "quiet fog light",
    ).replace("// Project Y: quiet sunlight shafts, original full-rain scattering.",
              "// Project Y Overcast: restrained shafts, including during rain.")
    entries[FOG] = fog.encode("utf-8")
    entries[MIST] = (ASSETS / "ground_mist.glsl").read_bytes()

    light = read(LIGHT)
    light = replace_once(light, "vec3(1.05, 0.84, 0.93) * 1.2", "vec3(1.03, 0.98, 0.88)", "pink dawn/dusk tint")
    light = replace_once(light, "vec3(1.0, 0.85, 0.95)", "vec3(0.94, 0.97, 1.0)", "pink blue-hour tint")
    light = replace_once(light, "\treturn light_color;",
                         "\t// Project Y Overcast v3: softer daytime key light; moonlight unchanged.\n"
                         "\treturn light_color * mix(0.70, 1.0, step(0.5, sunAngle));", "daytime key light")
    light = replace_once(light, "return 1.0 + max0(night_skylight_boost);",
                         "// Project Y Overcast v3: lift daytime shade without brightening nights.\n"
                         "\treturn 1.0 + max0(night_skylight_boost) + 0.35 * smoothstep(0.0, 0.25, sun_dir.y);",
                         "daytime diffuse fill")
    entries[LIGHT] = light.encode("utf-8")

    # In the first in-game screenshot the low cloud layer looked uniformly lit.
    # Its powder multiplier can amplify successive scattering orders. Bound
    # that fill so optical-depth differences remain visible on cloud undersides.
    clouds = read(CLOUDS)
    old_decay = "scatter_amount *= 0.55 * mix(lift(clamp01(scattering_coeff / 0.1), 0.33), 1.0, cos_theta * 0.5 + 0.5) * powder_effect;"
    if clouds.count(old_decay) != 2:
        raise ValueError("Unrecognized low/mid cloud scattering; no output written")
    clouds = clouds.replace(old_decay,
                            "// Project Y Overcast v2: bounded multiple-scattering fill.\n"
                            "\t\tscatter_amount *= 0.42 * min(powder_effect, 1.10);")
    # Only the low and middle volumetric layers use this energy integral.
    # The ring-shaped congestus and high cirrus implementations are preserved.
    for start, end in (("CloudsResult draw_cumulus_clouds(", "// jcucon"),
                       ("CloudsResult draw_altocumulus_clouds(", "// jci")):
        first = clouds.index(start)
        last = clouds.index(end, first)
        region = clouds[first:last]
        region = replace_once(region,
                              "vec3 clouds_scattering = scattering.x * light_color + scattering.y * sky_color;",
                              "// Project Y Overcast v2: retain darker undersides and lit edges.\n"
                              "\tvec3 clouds_scattering = 0.85 * scattering.x * light_color + 0.70 * scattering.y * sky_color;",
                              "cloud radiance")
        clouds = clouds[:first] + region + clouds[last:]
    entries[CLOUDS] = clouds.encode("utf-8")

    # Control the disk independently of ground/sky illumination. Reducing SUN_I
    # would also dim the field and make the already dark grass harder to read.
    sky = replace_once(read(SKY), "const float sun_luminance  = 40.0;",
                       "const float sun_luminance  = 4.0;", "sun disk luminance")
    # Project Y Overcast: the weather director holds drizzle at rain level 0.40,
    # which left ~60% of the clear-sky gradient visible while it rained. Any
    # directed rain must own the sky lid: full grey cover by 0.40, with the
    # vanilla 0.01/tick fade passing through the ramp smoothly.
    sky = replace_once(
        sky,
        "\tsky *= atmosphere_transmittance(ray_dir.y, planet_radius) * (1.0 - rainStrength);",
        "\t// Project Y Overcast: hide sun, moon and stars under any directed rain.\n"
        "\tfloat rain_lid = linear_step(0.15, 0.40, rainStrength);\n"
        "\tsky *= atmosphere_transmittance(ray_dir.y, planet_radius) * (1.0 - rain_lid);",
        "rain lid celestial fade")
    sky = replace_once(
        sky,
        "\tsky = mix(sky, rain_sky, rainStrength * mix(1.0, 0.9, time_sunrise + time_sunset));",
        "\tsky = mix(sky, rain_sky, rain_lid * mix(1.0, 0.9, time_sunrise + time_sunset));",
        "rain lid sky blend")
    entries[SKY] = sky.encode("utf-8")

    # Hysteria's world geometry and native Project Y grass both rasterize with
    # 0.66 jitter. Inverse projection and vanilla sky must use that same offset.
    space = read(SPACE)
    if space.count("taa_offset * 0.75") != 2:
        raise ValueError("Unrecognized native TAA projection offsets")
    space = space.replace("taa_offset * 0.75", "taa_offset * 0.66")
    # The first-person hand is anchored to the camera, not to the world. Hysteria
    # reprojects hand pixels with the previous camera rotation, so a view-static
    # watch is sampled from where the world behind it used to be; thin emissive
    # strokes then crawl during every turn. Keep hand pixels on the same screen
    # position instead. The cleared hand pass depth keeps this branch exclusive.
    space = replace_once(space,
                         "vec3 reproject(vec3 screen_pos, bool is_dh_terrain) {\n"
                         "\tvec3 pos = screen_to_view_space(screen_pos, false, is_dh_terrain);",
                         "vec3 reproject(vec3 screen_pos, bool is_dh_terrain) {\n"
                         "\t// Project Y: camera-anchored first-person geometry keeps its screen position.\n"
                         "\tif (screen_pos.z < hand_depth) return vec3(screen_pos.xy, 0.0);\n\n"
                         "\tvec3 pos = screen_to_view_space(screen_pos, false, is_dh_terrain);",
                         "hand TAA reprojection")
    entries[SPACE] = space.encode("utf-8")
    sky_textured = replace_once(read(SKY_TEXTURED),
                                 "clip_pos.xy += taa_offset * clip_pos.w * 0.75;",
                                 "clip_pos.xy += taa_offset * clip_pos.w * 0.66;", "sky raster jitter")
    entries[SKY_TEXTURED] = sky_textured.encode("utf-8")
    shader_properties = replace_once(read(SHADER_PROPERTIES),
                                      "uniform.vec2.taa_offset = vec2(jitter_x / viewWidth, jitter_y / viewWidth)",
                                      "uniform.vec2.taa_offset = vec2(jitter_x / viewWidth, jitter_y / viewHeight)",
                                      "jitter pixel aspect")
    entries[SHADER_PROPERTIES] = shader_properties.encode("utf-8")

    temporal = read(TEMPORAL)
    temporal = replace_once(temporal, "#define TAA_OFFCENTER_REJECTION 0.25",
                            "#define TAA_OFFCENTER_REJECTION 0.10", "TAA motion rejection")
    temporal = replace_once(temporal, "vec3 e_clip = 0.5 * (max_color - min_color);",
                            "vec3 e_clip = max(0.5 * (max_color - min_color), vec3(eps));",
                            "zero-width TAA clipping box")
    temporal = replace_once(temporal, "sqrt(moments[1] - moments[0] * moments[0])",
                            "sqrt(max(moments[1] - moments[0] * moments[0], vec3(0.0)))",
                            "TAA variance roundoff")
    entries[TEMPORAL] = temporal.encode("utf-8")

    cloud_temporal = read(CLOUD_TEMPORAL)
    cloud_temporal = replace_once(cloud_temporal,
                                  "exp(-16.0 * length(cameraPosition - previousCameraPosition))",
                                  "exp(-2.0 * length(cameraPosition - previousCameraPosition))",
                                  "cloud history while walking")
    cloud_temporal = replace_once(cloud_temporal,
                                  "offcenter_rejection = mix(1.0, offcenter_rejection, history_weight);",
                                  "offcenter_rejection = mix(1.0, offcenter_rejection, 0.10);",
                                  "cloud history offcenter rejection")
    entries[CLOUD_TEMPORAL] = cloud_temporal.encode("utf-8")

    # Keep the user-confirmed motion fix and sky intact. Lift shaded daytime
    # surfaces through diffuse sky bounce, before material albedo is applied.
    diffuse = read(DIFFUSE)
    diffuse = replace_once(diffuse, '#include "/include/light/colors/skylight_approx.glsl"',
                            '#include "/include/light/colors/skylight_approx.glsl"\n'
                            '#include "/include/projecty/outdoor_fill.glsl"', "outdoor fill include")
    diffuse = replace_once(diffuse, "\tlighting += skylight * get_skylight_falloff(light_levels.y);",
                            "\tlighting += skylight * get_skylight_falloff(light_levels.y);\n\n"
                            "#if defined WORLD_OVERWORLD && defined PROGRAM_DEFERRED4\n"
                            "\tlighting += projecty_outdoor_fill(ambient_color, light_levels.y, shadows.x, ao, sun_dir.y);\n"
                            "#endif", "daytime surface fill")
    entries[DIFFUSE] = diffuse.encode("utf-8")
    entries[FILL] = (ASSETS / "outdoor_fill.glsl").read_bytes()

    changed = sorted(name for name in original if entries[name] != original[name])
    if changed != sorted([SETTINGS, FOG, LIGHT, CLOUDS, SKY, SPACE, SKY_TEXTURED,
                          TEMPORAL, CLOUD_TEMPORAL, SHADER_PROPERTIES, DIFFUSE]):
        raise AssertionError(f"Unrelated entries changed: {changed}")
    manifest = {
        "profile": "Project Y Overcast experiment 8",
        "source": source.name,
        "source_sha256": hashlib.sha256(source.read_bytes()).hexdigest(),
        "source_options_sha256": hashlib.sha256(source_options.read_bytes()).hexdigest() if source_options else None,
        "changed_entries": changed,
        "added_entries": [MIST, FILL, "project-y-overcast.json"],
        "options": options,
    }
    entries["project-y-overcast.json"] = (json.dumps(manifest, indent=2) + "\n").encode("utf-8")
    return entries, manifest


def build_mutant_taa(source: Path) -> tuple[dict[str, bytes], dict]:
    with ZipFile(source) as archive:
        if len(archive.namelist()) != len(set(archive.namelist())) or archive.testzip() is not None:
            raise ValueError("Invalid Overcast ZIP")
        entries = {name: archive.read(name) for name in archive.namelist()}

    manifest = json.loads(entries["project-y-overcast.json"])
    if manifest["profile"] != "Project Y Overcast experiment 8" or MUTANT_TAA in entries:
        raise ValueError("Use the unmodified Overcast v8 ZIP")

    # Oculus matches these resource IDs when setting its entityId uniform.
    # Hysteria stores entityId - 10000 in the gbuffer's 8-bit material field.
    material_id = 240
    kinds = "boar flesh dog pseudodog snork krovosos chimera pseudogigant tushkan cat".split()
    entity_ids = " ".join(f"examplemod:mutant_{kind}" for kind in kinds)
    mapping = entries[ENTITY_PROPERTIES].decode("utf-8").replace("\r\n", "\n")
    mapping = replace_once(mapping, "entity.10102 = lightning_bolt",
                           f"entity.10102 = lightning_bolt\n\nentity.{10000 + material_id} = {entity_ids}",
                           "Project Y mutant entity IDs")
    entries[ENTITY_PROPERTIES] = mapping.encode("utf-8")
    entries[MUTANT_TAA] = (ASSETS / "mutant_taa.glsl").read_text(encoding="utf-8").replace(
        "PROJECTY_MUTANT_MATERIAL_ID", str(material_id)).encode("utf-8")

    temporal = entries[TEMPORAL].decode("utf-8").replace("\r\n", "\n")
    temporal = replace_once(temporal, '#include "/include/utility/space_conversion.glsl"',
                            '#include "/include/utility/space_conversion.glsl"\n'
                            '#include "/include/projecty/mutant_taa.glsl"', "mutant TAA helper")
    temporal = replace_once(
        temporal,
        "\tfloat pixel_age = texelFetch(colortex5, ivec2(previous_uv * view_res), 0).a;\n"
        "\t      pixel_age = max0(pixel_age * float(clamp01(previous_uv) == previous_uv) + 1.0);",
        "\tfloat previous_age = projecty_history_age(previous_uv);\n"
        "\tfloat pixel_age = abs(previous_age) + 1.0;\n"
        "\tbool previous_mutant = previous_age < 0.0;\n"
        "\tbool current_mutant = projecty_mutant_pixel(texel);", "classify current and previous pixels")
    temporal = replace_once(
        temporal,
        "\tcurrent_color = mix(reinhard(history_color), reinhard(current_color), alpha);",
        "\tvec3 current_tone = reinhard(current_color);\n"
        "\tvec3 history_tone = reinhard(history_color);\n"
        "\tif (current_mutant != previous_mutant) {\n"
        "\t\talpha = 1.0;\n"
        "\t\tpixel_age = 1.0;\n"
        "\t} else if (current_mutant) {\n"
        "\t\talpha = projecty_mutant_blend(alpha, current_tone, history_tone);\n"
        "\t}\n"
        "\tcurrent_color = mix(history_tone, current_tone, alpha);", "reject stale mutant history")
    temporal = replace_once(
        temporal,
        "\tresult = vec4(current_color, pixel_age * offcenter_rejection);",
        "\t// The sign records coverage, leaving the magnitude available for sample age.\n"
        "\tresult = vec4(current_color, (current_mutant ? -1.0 : 1.0) * pixel_age * offcenter_rejection);",
        "store mutant history coverage")
    temporal = replace_once(temporal, "if (texel == ivec2(0)) result.a = exposure;",
                            "if (ivec2(gl_FragCoord.xy) == ivec2(0)) result.a = exposure;",
                            "reserve the exposure texel at both render scales")
    entries[TEMPORAL] = temporal.encode("utf-8")

    manifest["profile"] = "Project Y Overcast v8 Mutant TAA"
    manifest["base_pack"] = source.name
    manifest["base_pack_sha256"] = hashlib.sha256(source.read_bytes()).hexdigest()
    manifest["changed_entries"] = sorted(set(manifest["changed_entries"]) | {ENTITY_PROPERTIES})
    manifest["added_entries"] = sorted([*manifest["added_entries"], MUTANT_TAA])
    entries["project-y-overcast.json"] = (json.dumps(manifest, indent=2) + "\n").encode("utf-8")
    return entries, manifest


def validate(entries: dict[str, bytes], validator: Path, distant_horizons: bool = False) -> int:
    settings_source = entries[SETTINGS].decode("utf-8")

    @lru_cache(maxsize=None)
    def expand(name: str, stack: tuple[str, ...] = ()) -> str:
        if name in stack:
            raise ValueError(f"Shader include cycle: {name}")
        text = (settings_source if name == SETTINGS else entries[name].decode("utf-8")).replace("\r", "")

        def include(match: re.Match) -> str:
            target = match[1]
            path = "shaders" + target if target.startswith("/") else str(PurePosixPath(name).parent / target)
            if ".." in PurePosixPath(path).parts:
                raise ValueError(f"Shader include escapes source: {path}")
            return expand(path, stack + (name,))
        return re.sub(r'^\s*#include\s+"([^"]+)"[^\n]*$', include, text, flags=re.MULTILINE)

    settings = entries[SETTINGS].decode("utf-8")
    enabled_options = set(re.findall(r"(?m)^[ \t]*#define[ \t]+(\w+)", settings))
    enabled_rules = dict(re.findall(r"(?m)^program\.([^\s=]+)\.enabled\s*=\s*(\w+)[ \t]*$",
                                    entries["shaders/shaders.properties"].decode("utf-8")))

    def enabled(program: str) -> bool:
        name = program.removeprefix("shaders/")
        if PurePosixPath(name).name.startswith("dh_") and not distant_horizons:
            return False
        rule = enabled_rules.get(name, enabled_rules.get(PurePosixPath(name).name, "true"))
        return rule == "true" or rule in enabled_options

    # Optional passes deliberately contain #error when disabled; follow the same
    # enabled rules as Oculus instead of compiling passes it will never load.
    candidates = sorted(name[:-4] for name in entries
                        if re.fullmatch(r"shaders/world(?:0|1|-1)/[^/]+\.vsh", name))
    count = 0
    with tempfile.TemporaryDirectory(prefix="projecty-overcast-glsl-") as folder:
        work = Path(folder)
        # Also exercise TAAU: the shared jitter uniform must work at either scale.
        variants = ["default", "noise-off-mapping", "taau"]
        if MUTANT_TAA in entries:
            variants.append("taa-off")
        for variant in variants:
            settings_source = entries[SETTINGS].decode("utf-8")
            if variant == "noise-off-mapping":
                settings_source = set_options(settings_source, {
                    "AIR_FOG_CLOUDY_NOISE": "false", "NORMAL_MAPPING": "true", "SPECULAR_MAPPING": "true",
                })
            elif variant == "taau":
                settings_source = set_options(settings_source, {"TAAU": "true"})
            elif variant == "taa-off":
                settings_source = set_options(settings_source, {"TAA": "false"})
            enabled_options = set(re.findall(r"(?m)^[ \t]*#define[ \t]+(\w+)", settings_source))
            programs = [program for program in candidates if enabled(program)]
            expand.cache_clear()
            for program in programs:
                files = []
                for source_ext, compiler_ext in (("vsh", "vert"), ("fsh", "frag")):
                    source = expand(f"{program}.{source_ext}")
                    # Oculus preprocesses macros before driver compilation. Splice
                    # continued macro lines too (GLSL 400 glslang otherwise rejects
                    # Hysteria's unchanged bloom macros before parsing the program).
                    source = source.replace("\\\n", "")
                    defines = "#define IS_IRIS\n#define MC_VERSION 12001\n#define MC_SHADOW_QUALITY 1.0\n#define MC_RENDER_QUALITY 1.0\n"
                    defines += "".join(f"#define MC_RENDER_STAGE_{name} {index}\n"
                                       for index, name in enumerate(RENDER_STAGES))
                    if distant_horizons:
                        # Oculus 1.8.0 StandardMacros material IDs; its DH terrain
                        # transformer declares the vertex-local dhMaterialId.
                        materials = "UNKNOWN LEAVES STONE WOOD METAL DIRT LAVA DEEPSLATE SNOW SAND TERRACOTTA NETHER_STONE WATER GRASS AIR ILLUMINATED".split()
                        defines += "#define DISTANT_HORIZONS\n"
                        defines += "".join(f"#define DH_BLOCK_{name} {index}\n" for index, name in enumerate(materials))
                        if PurePosixPath(program).name.startswith("dh_") and source_ext == "vsh":
                            defines += "int dhMaterialId;\n"
                    source = re.sub(r"(?m)^(#version[^\n]+)", lambda m: m[1] + "\n" + defines, source, count=1)
                    path = work / f"program.{compiler_ext}"
                    path.write_text(source, encoding="utf-8")
                    files.append(str(path))
                result = subprocess.run([str(validator), "-l", *files], capture_output=True, text=True)
                if result.returncode:
                    raise RuntimeError(f"GLSL {variant}/{program}:\n{result.stdout}{result.stderr}")
                count += 1
            mode = "DH enabled, " if distant_horizons else ""
            print(f"GLSL compiled and linked: {len(programs)} programs ({mode}{variant})", flush=True)
    return count


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path)
    parser.add_argument("--source-options", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--mutant-taa", action="store_true", help="Build the mutant TAA variant from Overcast v8")
    parser.add_argument("--validator", type=Path, required=True)
    parser.add_argument("--validate-pack", type=Path, help="Validate an existing pack without rebuilding or changing it")
    parser.add_argument("--distant-horizons", action="store_true", help="Validate the full DH pipeline and its terrain/water programs")
    args = parser.parse_args()
    if args.validate_pack:
        if args.source or args.source_options or args.mutant_taa:
            parser.error("--validate-pack is separate from the build options")
        with ZipFile(args.validate_pack) as archive:
            entries = {name: archive.read(name) for name in archive.namelist()}
        count = validate(entries, args.validator.resolve(), args.distant_horizons)
        print(f"Validated {count} program pairs; existing pack unchanged: {args.validate_pack}")
        return
    if not args.source:
        parser.error("--source or --validate-pack is required")
    pack_name = MUTANT_TAA_PACK_NAME if args.mutant_taa else PACK_NAME
    if args.output is None:
        args.output = DEV / "modpack/overrides/shaderpacks" / pack_name
    if args.output.resolve() == args.source.resolve():
        parser.error("Source and destination must differ")
    if args.mutant_taa:
        if args.source.name != PACK_NAME or args.source_options:
            parser.error(f"--mutant-taa requires {PACK_NAME} as --source")
    elif args.source.name != "Hysteria-Shaders-Universal-v1.2.1.zip":
        parser.error("Expected the installed Project Y Hysteria 1.2.1")
    source_hash = hashlib.sha256(args.source.read_bytes()).hexdigest()
    if args.mutant_taa:
        entries, _ = build_mutant_taa(args.source)
    else:
        entries, _ = build(args.source, args.source_options)
    count = validate(entries, args.validator.resolve(), args.distant_horizons)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    descriptor, temporary = tempfile.mkstemp(prefix=args.output.name + ".", suffix=".tmp", dir=args.output.parent)
    os.close(descriptor)
    try:
        with ZipFile(temporary, "w", compression=ZIP_DEFLATED, compresslevel=6) as archive:
            for name, data in sorted(entries.items()):
                info = ZipInfo(name, date_time=(2026, 11, 8, 0, 0, 0))
                info.compress_type = ZIP_DEFLATED
                archive.writestr(info, data)
        with ZipFile(temporary) as archive:
            if archive.testzip() is not None:
                raise RuntimeError("Built ZIP verification failed")
        if hashlib.sha256(args.source.read_bytes()).hexdigest() != source_hash:
            raise RuntimeError("Source shader changed during the build; retry after it settles")
        os.replace(temporary, args.output)
    finally:
        Path(temporary).unlink(missing_ok=True)
    print(f"Built {args.output}; {count} program pairs validated")
    print(f"Preserved source SHA-256: {source_hash}")


if __name__ == "__main__":
    main()
