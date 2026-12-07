#!/usr/bin/env python3
"""Bake StalCraft artefact OBJs for the Forge ``forge:obj`` model loader.

Pipeline per artefact (all 34 registered in ``ArtefactContent``)::

    .mcsa --sc-file--> .obj --normalize--> models/item/artefacts/<id>.obj
    .mcmtl -----------------> models/item/artefacts/<id>.mtl (map_Kd / Kd)
    .ol   --sc-file--> .dds --Pillow--> textures/models/artefacts/<id>[__<mat>].png
    --> models/item/artefacts/<id>.json (world mesh; the item JSON stays a
        flat icon, selected by the client ArtefactModels wrapper)

Normalisation: uniform scale so the longest bounding-box edge is TARGET_SIZE
(0.8) and the centre lands on (0.5, 0.5, 0.5), i.e. the model behaves like a
vanilla cube-item in hand, on ground and in GUI. N-gons are fan-triangulated
(Forge accepts triangles; quads from some exporters would break baking).
A canonical ``mtllib <id>.mtl`` first line is emitted: Forge only loads the
material library referenced by the OBJ (or ``mtl_override``) — without it
every ``usemtl`` fails with ``NoSuchElementException``. ``s`` lines are
stripped (shading comes from the exported vertex normals anyway).

Multi-material handling: each ``newmtl`` in the source ``.mcmtl`` keeps its
own ``diffuse map``, diffuse tint and opacity (except gloss/specular alpha).
Transparent textures use the translucent render type. Faded glow layers retain
their authored tint intensity, and duplicate triangles with the same winding
are removed before baking. Materials whose diffuse
basename is ``dist*`` (``dist``, ``dist2`` ...) are refraction shells in the
source engine. They are excluded because a translucent substitute obscures the
core in Minecraft; bounds are recalculated from the remaining geometry.
When ``alpha transparency`` is set but the DDS
alpha is fully opaque, alpha is derived from luminance so crystal materials
actually blend. Optional ``normal map`` is baked into diffuse as a simple
hemisphere light (Forge has no normal maps on OBJ items). Materials without a
diffuse map (``art_vspyshka/bod2``) or with ``diffuse map none`` (``art_studen``)
get a flat-colour PNG plus ``map_Kd``. UV repeat tiling is computed over kept
faces only, then applied globally so shared vertices stay consistent.

Requires: ``pip install sc-file Pillow`` (uses ``py -3 -m scfile`` on Windows).

Example::

    py -3 _dev/tools/bake-artefact-obj.py
    py -3 _dev/tools/bake-artefact-obj.py --ids gravi,meduza,goldfish --force
"""

from __future__ import annotations

import argparse
import json
import math
import re
import subprocess
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
RES = REPO_ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"

# artefact id -> (model .mcsa relpath, material .mcmtl relpath).
# map_Kd values are derived per material from the .mcmtl ``diffuse map`` and
# MUST stay direct "namespace:path" texture references, NOT "#diffuse":
# proven in game 12.09.2026 — "#" keys resolve against the JSON "textures"
# block only at bake time, but the stitching collection runs with a
# texture-less owner, so "#" materials never reach the atlas (magenta quads
# + "Missing textures in model" despite the file being in the jar). Direct
# paths texture the geometry correctly.
ARTEFACTS: dict[str, tuple[str, str]] = {
    # Electra group
    "batareyka": ("electra/art_batareyka.mcsa", "electra/art_batareyka.mcmtl"),
    "bengal": ("electra/art_bengal.mcsa", "electra/art_bengal.mcmtl"),
    "moonlight": ("electra/art_moonlight.mcsa", "electra/art_moonlight.mcmtl"),
    "snejinka": ("electra/art_snejinka.mcsa", "electra/art_snejinka.mcmtl"),
    "vspyshka_electra": ("electra/art_vspyshka.mcsa", "electra/art_vspyshka.mcmtl"),
    # Jarka group
    "kaplya": ("jarka/art_kaplya.mcsa", "jarka/art_kaplya.mcmtl"),
    "mamybusi": ("jarka/art_mamybusi.mcsa", "jarka/art_mamybusi.mcmtl"),
    "ogneny_shar": ("jarka/art_ogneny_shar.mcsa", "jarka/art_ogneny_shar.mcmtl"),
    "plamya": ("jarka/art_plamya.mcsa", "jarka/art_plamya.mcmtl"),
    "solnce": ("jarka/art_solnce.mcsa", "jarka/art_solnce.mcmtl"),
    "vslezy": ("jarka/art_vslezy.mcsa", "jarka/art_vslezy.mcmtl"),
    # Carousel group
    "dusha": ("karusel/art_dusha.mcsa", "karusel/art_dusha.mcmtl"),
    "gnilec": ("karusel/art_gnilec.mcsa", "karusel/art_gnilec.mcmtl"),
    "jelch_kamnya": ("karusel/art_jelch_kamnya.mcsa", "karusel/art_jelch_kamnya.mcmtl"),
    "krov_kamnya": ("karusel/art_krov_kamnya.mcsa", "karusel/art_krov_kamnya.mcmtl"),
    "lomot_masa": ("karusel/art_lomot_masa.mcsa", "karusel/art_lomot_masa.mcmtl"),
    "prujina": ("karusel/art_prujina.mcsa", "karusel/art_prujina.mcmtl"),
    # Kissel group
    "plenka": ("kisel/art_plenka.mcsa", "kisel/art_plenka.mcmtl"),
    "puzir": ("kisel/art_puzir.mcsa", "kisel/art_puzir.mcmtl"),
    "sliz": ("kisel/art_sliz.mcsa", "kisel/art_sliz.mcmtl"),
    "sliznyak": ("kisel/art_sliznyak.mcsa", "kisel/art_sliznyak.mcmtl"),
    "slyda": ("kisel/art_slyda.mcsa", "kisel/art_slyda.mcmtl"),
    "studen": ("kisel/art_studen.mcsa", "kisel/art_studen.mcmtl"),
    "svetlyak": ("kisel/art_svetlyak.mcsa", "kisel/art_svetlyak.mcmtl"),
    "ulitka": ("kisel/art_ulitka.mcsa", "kisel/art_ulitka.mcmtl"),
    # Puh group
    "koluchka": ("puh/art_koluchka.mcsa", "puh/art_koluchka.mcmtl"),
    # Trump group
    "kametsvet": ("trump/art_kametsvet.mcsa", "trump/art_kametsvet.mcmtl"),
    "meduza": ("trump/art_meduza.mcsa", "trump/meduza.mcmtl"),
    "night_star": ("trump/art_nigstar.mcsa", "trump/art_nigstar.mcmtl"),
    # Voronka group + crystal
    "goldfish": ("voronka/art_goldfish.mcsa", "voronka/art_goldfish.mcmtl"),
    "gravi": ("voronka/art_gravi.mcsa", "voronka/art_gravi.mcmtl"),
    "vivert": ("voronka/art_vivert.mcsa", "voronka/art_vivert.mcmtl"),
    "yantar": ("voronka/art_yantar.mcsa", "voronka/art_yantar.mcmtl"),
    "kristal": ("krisstal.mcsa", "krisstal.mcmtl"),
}

TARGET_SIZE = 0.8
CENTER = (0.5, 0.5, 0.5)

ITEM_JSON_TEMPLATE = {
    "loader": "forge:obj",
    "parent": "minecraft:item/generated",
    "flip_v": True,
    "automatic_culling": False,
}


def run_scfile(paths: list[Path], out_dir: Path) -> None:
    import os

    cmd = [
        sys.executable, "-m", "scfile", "convert",
        *(str(p) for p in paths),
        "-O", str(out_dir), "-F", "obj",
        "-I", "mcsa", "-I", "ol", "--on-conflict", "replace",
    ]
    # sc-file uses rich progress with unicode glyphs; force UTF-8 IO so the
    # Windows cp1251 console codec cannot choke on them (see chcp 65001).
    env = dict(os.environ)
    env["PYTHONIOENCODING"] = "utf-8"
    env["PYTHONUTF8"] = "1"
    proc = subprocess.run(cmd, capture_output=True, text=True, env=env)
    if proc.returncode != 0:
        raise RuntimeError(f"scfile failed:\n{proc.stdout}\n{proc.stderr}")


def parse_mcmtl(mcmtl: Path) -> dict[str, dict]:
    """Read each material's diffuse texture, tint and opacity semantics."""
    if mcmtl.suffix.lower() == ".mcxd":
        data = subprocess.check_output(["node", str(REPO_ROOT / "_dev/tools/decode-stalcraft-2019.cjs"), str(mcmtl)])
        text = data.decode("utf-8", errors="replace")
        # Some packed resources prefix the first material with a binary path.
        text = re.sub(r"^.*?(?=newmtl\s)", "", text, count=1, flags=re.DOTALL)
    else:
        text = mcmtl.read_text(encoding="utf-8", errors="replace")
    # Split on newmtl; first chunk is header.
    chunks = re.split(r"(?m)^\s*newmtl\s+(\S+)\s*$", text)
    materials: dict[str, dict] = {}
    # chunks[0] header, then (name, body) pairs.
    for i in range(1, len(chunks), 2):
        name = chunks[i].strip()
        body = chunks[i + 1] if i + 1 < len(chunks) else ""
        m = re.search(r"(?m)^\s*diffuse\s+map\s+(\S+)", body)
        diffuse_map = m.group(1).strip().strip('"') if m else None
        n = re.search(r"(?m)^\s*normal\s+map\s+(\S+)", body)
        normal_map = n.group(1).strip().strip('"') if n else None
        spec = re.search(r"(?m)^\s*specular\s+map\s+(\S+)", body)
        specular_map = spec.group(1).strip().strip('"') if spec else None
        c = re.search(
            r"(?m)^\s*diffuse\s+color\s+([0-9eE.+-]+)\s+([0-9eE.+-]+)\s+([0-9eE.+-]+)",
            body,
        )
        color = (float(c.group(1)), float(c.group(2)), float(c.group(3))) if c else None
        def flag(key: str) -> bool:
            return re.search(r"(?m)^\s*" + key + r"\s+true\s*$", body) is not None

        alpha = flag("alpha transparency") and not (flag("alpha as gloss") or flag("alpha as specular"))
        factor = re.search(r"(?m)^\s*alpha factor\s+([0-9eE.+-]+)", body)
        opacity = min(1.0, max(0.0, float(factor.group(1)))) if alpha and factor else 1.0
        glow = re.search(r"(?m)^\s*burn factor\s+([0-9eE.+-]+)", body)
        materials[name] = {"diffuse_map": diffuse_map, "normal_map": normal_map,
                           "specular_map": specular_map if flag("colourful specular") else None,
                           "distortion": re.search(r"(?m)^\s*shader\s+hook\s+distortion\s*$", body) is not None,
                           "diffuse_color": color,
                           "opacity": opacity,
                           "preserve_intensity": opacity < 1.0 and glow is not None and float(glow.group(1)) > 0,
                           "alpha": alpha, "glass_shell": False}
    return materials


def sanitize_material(name: str) -> str:
    slug = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
    return slug or "mat"


def is_dist_texture(diffuse_map: str | None) -> bool:
    if not diffuse_map:
        return False
    stem = Path(diffuse_map.strip().strip('"')).stem.lower()
    return stem == "dist" or re.fullmatch(r"dist\d+", stem) is not None


def resolve_material_ol(diffuse_map: str | None, mcmtl: Path, ref_root: Path) -> Path | None:
    """Resolve a material's ``diffuse map X.dds`` to the sibling .ol file.

    Returns None for materials without a texture (no line or ``none``).
    The reference uses paths relative to the .mcmtl (e.g. ``../sopli.dds``);
    fall back to the artefacts root when the relative file is absent.
    """
    if not diffuse_map:
        return None
    cleaned = diffuse_map.strip().strip('"')
    if cleaned.lower() == "none":
        return None
    rel = Path(cleaned).with_suffix(".ol")
    candidate = (mcmtl.parent / rel).resolve()
    if candidate.is_file():
        return candidate
    fallback = (ref_root / rel.name).resolve()
    if fallback.is_file():
        return fallback
    raise RuntimeError(f"diffuse texture not found: {candidate} nor {fallback}")


def diffuse_ol_for(mcmtl: Path, ref_root: Path) -> Path:
    """Legacy single-texture resolver (first diffuse map). Kept for tests."""
    text = mcmtl.read_text(encoding="utf-8", errors="replace")
    m = re.search(r"^\s*diffuse\s+map\s+(\S+)", text, re.MULTILINE)
    if not m:
        raise RuntimeError(f"no 'diffuse map' in {mcmtl}")
    ol = resolve_material_ol(m.group(1).strip().strip('"'), mcmtl, ref_root)
    if ol is None:
        raise RuntimeError(f"no 'diffuse map' in {mcmtl}")
    return ol


def texture_rl_for(arte_id: str, mat_name: str, single_textured: bool) -> str:
    if single_textured:
        return f"examplemod:models/artefacts/{arte_id}"
    return f"examplemod:models/artefacts/{arte_id}__{sanitize_material(mat_name)}"


def png_path_for(arte_id: str, mat_name: str, single_textured: bool) -> Path:
    if single_textured:
        return RES / f"textures/models/artefacts/{arte_id}.png"
    return RES / f"textures/models/artefacts/{arte_id}__{sanitize_material(mat_name)}.png"


def bake_obj(src: Path, dst: Path, keep_materials: set[str] | None = None) -> dict:
    """Normalize + triangulate OBJ, emit canonical mtllib line. Returns stats.

    keep_materials: when not None, faces (and usemtl) of other materials are
    dropped (distortion shells). UV tiling is computed over kept faces only.
    None keeps everything (legacy behaviour, used by the regression test).
    """
    verts: list[list[float]] = []
    # Pass 1: collect raw structure with material per face.
    raw_faces: list[tuple[str | None, list[str]]] = []
    vt_list: list[tuple[float, float]] = []
    materials_in_order: list[str] = []
    stats = {"verts": 0, "faces_in": 0, "tris_out": 0, "duplicates": 0, "ngons_fixed": 0, "no_uv": 0}
    other_prefixes: dict[str, int] = {}
    cur_mat: str | None = None

    raw = src.read_text(encoding="utf-8", errors="replace").splitlines()
    # First pass: gather verts for bounds, vts, faces.
    out_pre: list[str] = []  # v/vt/vn/o/g lines + placeholders
    for line in raw:
        s = line.strip()
        if not s or s.startswith("#"):
            continue
        parts = s.split()
        key = parts[0]
        if key == "v":
            verts.append([float(parts[1]), float(parts[2]), float(parts[3])])
            out_pre.append(f"v {parts[1]} {parts[2]} {parts[3]}")
        elif key in ("vt", "vn"):
            out_pre.append(s)
            if key == "vt":
                vt_list.append((float(parts[1]), float(parts[2])))
        elif key == "f":
            stats["faces_in"] += 1
            corners = parts[1:]
            if any("/" not in c or c.startswith("/") for c in corners):
                stats["no_uv"] += 1
            raw_faces.append((cur_mat, corners))
        elif key == "usemtl":
            cur_mat = parts[1]
            if cur_mat not in materials_in_order:
                materials_in_order.append(cur_mat)
        elif key in ("o", "g"):
            out_pre.append(s)
        elif key in ("mtllib", "s"):
            continue  # stripped: sidecar .mtl is auto-loaded; shading from vn
        else:
            other_prefixes[key] = other_prefixes.get(key, 0) + 1

    if not verts:
        raise RuntimeError(f"no vertices in {src}")
    if other_prefixes:
        print(f"  WARN dropped unknown OBJ statements: {other_prefixes}", flush=True)

    def kept(mat: str | None) -> bool:
        return keep_materials is None or (mat is not None and mat in keep_materials)

    kept_mats = [m for m in materials_in_order if keep_materials is None or m in (keep_materials or set())]
    dropped_mats = [m for m in materials_in_order if keep_materials is not None and m not in (keep_materials or set())]

    # Keep one copy of each identical oriented triangle. Opposite winding
    # is intentional for some glow cards rendered with back-face culling.
    tri_faces: list[tuple[str | None, list[str]]] = []
    seen_triangles: set[tuple[str | None, tuple[str, ...]]] = set()
    for mat, corners in raw_faces:
        if not kept(mat):
            continue
        tris = (
            [corners]
            if len(corners) == 3
            else [[corners[0], corners[i], corners[i + 1]] for i in range(1, len(corners) - 1)]
        )
        if len(corners) != 3:
            stats["ngons_fixed"] += 1
        for tri in tris:
            key = (mat, min(tuple(tri[i:] + tri[:i]) for i in range(3)))
            if key in seen_triangles:
                stats["duplicates"] += 1
                continue
            seen_triangles.add(key)
            tri_faces.append((mat, tri))
            stats["tris_out"] += 1

    # Rebuild OBJ body: kept usemtl + triangulated faces, preserving v/vt/vn/o/g.
    # We need vt remap over kept faces only.
    # Collect vt indices referenced by kept faces.
    used_vt: set[int] = set()
    for _, tri in tri_faces:
        for c in tri:
            parts = c.split("/")
            if len(parts) >= 2 and parts[1] != "":
                try:
                    idx = int(parts[1])
                    # OBJ indices are 1-based, may be negative (relative). Handle positives
                    # (sc-file emits positives); negatives resolved against vt_list length.
                    if idx < 0:
                        idx = len(vt_list) + idx + 1
                    if 1 <= idx <= len(vt_list):
                        used_vt.add(idx - 1)
                except ValueError:
                    pass
    if used_vt:
        kept_uvs = [vt_list[i] for i in used_vt]
    else:
        kept_uvs = list(vt_list)

    # Bounds from kept faces only: dropped distortion shells may be larger
    # than the visible core (e.g. slyda) and must not shrink/off-center it.
    used_v: set[int] = set()
    for _, tri in tri_faces:
        for c in tri:
            v_idx = c.split("/")[0]
            try:
                idx = int(v_idx)
                if idx < 0:
                    idx = len(verts) + idx + 1
                if 1 <= idx <= len(verts):
                    used_v.add(idx - 1)
            except ValueError:
                pass
    bound_verts = [verts[i] for i in used_v] if used_v else verts
    xs = [v[0] for v in bound_verts]
    ys = [v[1] for v in bound_verts]
    zs = [v[2] for v in bound_verts]
    lo = (min(xs), min(ys), min(zs))
    hi = (max(xs), max(ys), max(zs))
    size = tuple(h - l for l, h in zip(lo, hi))
    longest = max(size)
    if longest <= 0:
        raise RuntimeError(f"degenerate bounds in {src}")
    scale = TARGET_SIZE / longest
    mid = tuple((l + h) / 2 for l, h in zip(lo, hi))

    # OBJ UVs can repeat outside [0, 1]; an atlas sprite cannot wrap there.
    # Bake whole repeats into one sprite and remap UVs without splitting faces.
    uvs = kept_uvs if kept_uvs else [(0.0, 0.0)]

    # The source format quantizes UVs: tolerate tiny overshoots at 0 and 1.
    def snap_uv(value: float) -> float:
        return float(round(value)) if abs(value - round(value)) < 0.0001 else value

    uv_lo = tuple(math.floor(min(snap_uv(uv[i]) for uv in uvs)) for i in (0, 1))
    uv_hi = tuple(math.ceil(max(snap_uv(uv[i]) for uv in uvs)) for i in (0, 1))
    tiles = tuple(max(1, uv_hi[i] - uv_lo[i]) for i in (0, 1))
    stats["texture_tiles"] = tiles

    baked: list[str] = []
    for line in out_pre:
        if line.startswith("v "):
            _, x, y, z = line.split()
            nx = (float(x) - mid[0]) * scale + CENTER[0]
            ny = (float(y) - mid[1]) * scale + CENTER[1]
            nz = (float(z) - mid[2]) * scale + CENTER[2]
            baked.append(f"v {nx:.6f} {ny:.6f} {nz:.6f}")
        elif line.startswith("vt "):
            u, v = (snap_uv(float(value)) for value in line.split()[1:3])
            baked.append(f"vt {(u - uv_lo[0]) / tiles[0]:.6f} {(v - uv_lo[1]) / tiles[1]:.6f}")
        else:
            baked.append(line)

    # Append kept faces grouped to keep usemtl ordering stable.
    last_mat: str | None = "__none__"
    for mat, tri in tri_faces:
        if mat != last_mat:
            baked.append(f"usemtl {mat}")
            last_mat = mat
        baked.append("f " + " ".join(tri))

    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(f"mtllib {dst.stem}.mtl\n" + "\n".join(baked) + "\n", encoding="utf-8")
    stats["verts"] = len(verts)
    stats["materials"] = kept_mats
    stats["dropped_materials"] = dropped_mats
    stats["bounds_in"] = tuple(round(v, 4) for v in (*lo, *hi))
    stats["scale"] = round(scale, 4)
    return stats


def write_mtl(dst: Path, materials: list[str], map_kd: str = "#diffuse") -> None:
    lines = []
    for m in materials:
        lines += [f"newmtl {m}", f"map_Kd {map_kd}", ""]
    dst.write_text("\n".join(lines), encoding="utf-8")


def write_mtl_multi(
    dst: Path,
    entries: list[tuple[str, str | None, tuple[float, float, float] | None, bool]],
) -> None:
    """Write MTL with per-material map_Kd and/or flat Kd colour.

    entries: (material, map_Kd RL or None, diffuse colour or None, preserve intensity).
    Colours are clamped to [0, 1]; a missing texture falls back to the colour
    (default white) so colour-only materials still render.
    """
    lines: list[str] = []
    for mat, map_kd, color, preserve_intensity in entries:
        lines.append(f"newmtl {mat}")
        if map_kd:
            lines.append(f"map_Kd {map_kd}")
        # Preserve source tint, including on grayscale glow maps. Black
        # textured materials use ambient lighting in the source renderer;
        # keep their texture visible in this diffuse-only approximation.
        if color is not None and (not map_kd or any(color)):
            # Source lighting/reflections compensate diffuse intensity; Forge
            # does not. Transfer chromaticity only for textured materials,
            # otherwise e.g. gnilec's (0.1, 0.1, 0.1) dims its texture tenfold.
            # Faded effects already have a source brightness and opacity.
            # Normalizing their tint makes a soft grey glow pure white.
            if map_kd and not preserve_intensity:
                peak = max(color)
                color = tuple(c / peak for c in color)
            r, g, b = (min(1.0, max(0.0, float(c))) for c in color)
            lines.append(f"Kd {r:.6f} {g:.6f} {b:.6f}")
        elif not map_kd:
            lines.append("Kd 1.000000 1.000000 1.000000")
        lines.append("")
    dst.write_text("\n".join(lines), encoding="utf-8")


def bake_normal_lighting(diffuse_rgba, normal_rgb) -> None:
    """Modulate RGB in-place with a simple hemisphere light from a normal map."""
    try:
        from PIL import Image
    except ImportError:
        return
    nrm = normal_rgb.convert("RGB").resize(diffuse_rgba.size, Image.Resampling.BILINEAR)
    lx, ly, lz = 0.35, 0.75, 0.55
    length = (lx * lx + ly * ly + lz * lz) ** 0.5
    lx, ly, lz = lx / length, ly / length, lz / length
    src = diffuse_rgba.load()
    nsrc = nrm.load()
    width, height = diffuse_rgba.size
    for y in range(height):
        for x in range(width):
            r, g, b, a = src[x, y]
            nr, ng, nb = nsrc[x, y]
            nx, ny, nz = nr / 127.5 - 1.0, ng / 127.5 - 1.0, nb / 127.5 - 1.0
            ndotl = max(0.0, min(1.0, nx * lx + ny * ly + nz * lz))
            fresnel = max(0.0, min(1.0, 1.0 - max(0.0, min(1.0, nz)))) ** 2
            shade = 0.42 + 0.9 * ndotl
            src[x, y] = (
                max(0, min(255, round(r * shade + fresnel * 71))),
                max(0, min(255, round(g * shade + fresnel * 71))),
                max(0, min(255, round(b * shade + fresnel * 71))),
                a,
            )


def dds_to_png(src: Path, dst: Path, tiles: tuple[int, int] = (1, 1),
               alpha: bool = False, opacity: float = 1.0,
               normal_src: Path | None = None, specular_src: Path | None = None,
               derive_opaque_alpha: bool = True) -> tuple[int, int, str]:
    try:
        from PIL import Image, ImageChops
    except ImportError:
        raise RuntimeError("Pillow is required: py -3 -m pip install Pillow")
    # Gloss/specular alpha is not opacity; transparent glow shells are.
    with Image.open(src) as source:
        tile = source.convert("RGBA" if alpha else "RGB")
    if alpha:
        channel = tile.getchannel("A")
        lo, hi = channel.getextrema()
        if lo == 255 and hi == 255 and derive_opaque_alpha:
            # Marked transparent in mcmtl but DDS alpha unused (crystal/mica):
            # derive glass alpha from luminance so translucent blending works.
            gray = tile.convert("L")
            derived = gray.point(lambda value: max(48, min(230, round((70 + value * 0.65) * opacity))))
            tile.putalpha(derived)
        else:
            tile.putalpha(channel.point(lambda value: round(value * opacity)))
        if normal_src is not None and normal_src.is_file():
            with Image.open(normal_src) as normal_image:
                bake_normal_lighting(tile, normal_image)
    elif normal_src is not None and normal_src.is_file():
        rgba = tile.convert("RGBA")
        with Image.open(normal_src) as normal_image:
            bake_normal_lighting(rgba, normal_image)
        tile = rgba.convert("RGB")
    if specular_src is not None:
        # The source uses coloured PBR reflections (notably red/green holiday
        # spheres). Approximate the colour in diffuse; Forge OBJ has no PBR.
        with Image.open(specular_src) as source_specular:
            specular = source_specular.convert('RGB').resize(tile.size, Image.Resampling.BILINEAR)
        original_alpha = tile.getchannel('A') if tile.mode == 'RGBA' else None
        rgb = tile.convert('RGB')
        tile = Image.blend(rgb, ImageChops.screen(rgb, specular), 0.55)
        if original_alpha is not None:
            tile.putalpha(original_alpha)
    # Repeated UVs must retain whole tiles, but unbounded repetition can make
    # one sprite exceed the hardware texture limit and exhaust the block atlas.
    ratio = min(1.0, 2048 / (tile.width * tiles[0]), 2048 / (tile.height * tiles[1]))
    if ratio < 1.0:
        def mip_size(size: int) -> int:
            scaled = max(1, int(size * ratio))
            return scaled // 16 * 16 if scaled >= 16 else scaled
        tile = tile.resize((mip_size(tile.width), mip_size(tile.height)), Image.Resampling.LANCZOS)
    im = Image.new(tile.mode, (tile.width * tiles[0], tile.height * tiles[1]))
    for y in range(tiles[1]):
        for x in range(tiles[0]):
            im.paste(tile, (x * tile.width, y * tile.height))
    dst.parent.mkdir(parents=True, exist_ok=True)
    im.save(dst)
    return im.size[0], im.size[1], im.mode


def write_flat_png(dst: Path, color: tuple[float, float, float] | None,
                   size: int = 16, opacity: float | None = None) -> tuple[int, int, str]:
    """Bake a flat-colour diffuse map for a colour-only material.

    Forge's OBJ loader has no texture-less ``Kd`` path: a material without
    ``map_Kd`` falls back to the missing-texture sprite, and the diffuse tint
    then multiplies it to black (studen's green ``Kd`` over the black/magenta
    checker renders fully black). A flat PNG supplies the colour instead, and
    the material's ``Kd`` is dropped so the tint is not applied twice.
    When ``opacity`` is set, the PNG is RGBA for translucent glass shells.
    """
    try:
        from PIL import Image
    except ImportError:
        raise RuntimeError("Pillow is required: py -3 -m pip install Pillow")
    rgb = (1.0, 1.0, 1.0) if color is None else color
    pixel = [max(0, min(255, round(channel * 255))) for channel in rgb]
    if opacity is None:
        im = Image.new("RGB", (size, size), tuple(pixel))
    else:
        pixel.append(max(0, min(255, round(opacity * 255))))
        im = Image.new("RGBA", (size, size), tuple(pixel))
    dst.parent.mkdir(parents=True, exist_ok=True)
    im.save(dst)
    return im.size[0], im.size[1], im.mode


def write_item_json(dst: Path, arte_id: str) -> None:
    # NOTE: "layer0" is a stitch hint, not a rendered layer: vanilla stitches
    # layer sprites of generated-item-rooted models, but never sees MTL/JSON
    # texture keys of custom OBJ geometry (proven 12.09.2026: magenta quads +
    # "Missing textures in model" with the file present in the jar). The OBJ
    # bake ignores layers (custom geometry branch wins), so layer0 only pulls
    # the model PNG into the blocks atlas under the same RL the quads use.
    data = dict(ITEM_JSON_TEMPLATE)
    data["model"] = f"examplemod:models/item/artefacts/{arte_id}.obj"
    data["textures"] = {
        "layer0": f"examplemod:models/artefacts/{arte_id}",
        "diffuse": f"examplemod:models/artefacts/{arte_id}",
        "particle": f"examplemod:models/artefacts/{arte_id}",
    }
    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def write_item_json_multi(dst: Path, arte_id: str, texture_rls: list[str], translucent: bool = False) -> None:
    """Write the forge:obj world-mesh JSON for one or more model textures.

    The flat item JSON (GUI icon) is written by import-artefact-icons.ps1 and
    is not touched here. Single-texture output keeps the layer0/diffuse/particle
    shape.
    Multi-texture output adds layer<N> stitch hints for every extra PNG;
    the OBJ geometry itself uses the MTL map_Kd paths.
    """
    data = dict(ITEM_JSON_TEMPLATE)
    if translucent:
        data["render_type"] = "minecraft:translucent"
    data["model"] = f"examplemod:models/item/artefacts/{arte_id}.obj"
    if not texture_rls:
        # Colour-only model (e.g. studen): keep the flat icon as the
        # particle/layer sprite so breaking particles match the item.
        icon = f"examplemod:item/artefact/{arte_id}"
        data["textures"] = {
            "layer0": icon,
            "particle": icon,
        }
    elif len(texture_rls) == 1:
        data["textures"] = {
            "layer0": texture_rls[0],
            "diffuse": texture_rls[0],
            "particle": texture_rls[0],
        }
    else:
        textures: dict[str, str] = {}
        for i, rl in enumerate(texture_rls):
            textures[f"layer{i}"] = rl
        textures["diffuse"] = texture_rls[0]
        textures["particle"] = texture_rls[0]
        data["textures"] = textures
    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--reference", default=str(Path.home() / "Downloads/stalcraft_pre (1)"))
    ap.add_argument("--ids", default=",".join(sorted(ARTEFACTS)))
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--models", type=Path, help="Source models/artefacts directory")
    ap.add_argument("--manifest", type=Path, help="JSON list with id, model and material paths")
    args = ap.parse_args()

    if args.manifest:
        ARTEFACTS.update({row["id"]: (row["model"], row["material"]) for row in json.loads(args.manifest.read_text(encoding="utf-8"))})
        # The parser default was constructed before the manifest was loaded.
        if args.ids == ap.get_default("ids"):
            args.ids = ",".join(row["id"] for row in json.loads(args.manifest.read_text(encoding="utf-8")))
    ref_models = args.models or Path(args.reference) / r"stalcraft/modassets/assets/stalker/models/artefacts"
    if not ref_models.is_dir():
        print(f"reference models dir not found: {ref_models}")
        return 1

    ids = [i.strip() for i in args.ids.split(",") if i.strip()]
    unknown = [i for i in ids if i not in ARTEFACTS]
    if unknown:
        print(f"unknown artefact ids: {unknown} (known: {sorted(ARTEFACTS)})")
        return 1

    with tempfile.TemporaryDirectory(prefix="artefact-bake-") as tmp:
        stage_root = Path(tmp)
        for arte_id in ids:
            mcsa_rel, mcmtl_rel = ARTEFACTS[arte_id]
            mcsa = ref_models / mcsa_rel
            mcmtl = ref_models / mcmtl_rel
            if not mcsa.is_file():
                print(f"SKIP {arte_id}: missing {mcsa}")
                continue
            if not mcmtl.is_file():
                print(f"SKIP {arte_id}: missing {mcmtl}")
                continue
            try:
                mat_info = parse_mcmtl(mcmtl)
            except RuntimeError as e:
                print(f"SKIP {arte_id}: {e}")
                continue
            if not mat_info:
                print(f"SKIP {arte_id}: no materials in {mcmtl}")
                continue

            # Distortion is a screen-space effect in the old engine. A pale
            # surface over the same core washes out fire and hides jelly.
            kept: list[str] = []
            dropped: list[str] = []
            ol_by_material: dict[str, Path | None] = {}
            normal_ol_by_material: dict[str, Path | None] = {}
            specular_ol_by_material: dict[str, Path | None] = {}
            ol_needed: dict[str, Path] = {}  # stem -> source .ol
            failed = False
            for mat_name, info in mat_info.items():
                dmap = info["diffuse_map"]
                if is_dist_texture(dmap) or info["distortion"]:
                    dropped.append(mat_name)
                    continue
                kept.append(mat_name)
                try:
                    ol = resolve_material_ol(dmap, mcmtl, ref_models)
                except RuntimeError as e:
                    print(f"SKIP {arte_id}: {e}")
                    failed = True
                    break
                ol_by_material[mat_name] = ol
                if ol is not None:
                    # De-duplicate by resolved path: two materials may share one .ol.
                    key = str(ol.resolve())
                    ol_needed[key] = ol
                normal_ol = None
                if info.get("normal_map") and not is_dist_texture(info["normal_map"]):
                    try:
                        normal_ol = resolve_material_ol(info["normal_map"], mcmtl, ref_models)
                    except RuntimeError:
                        normal_ol = None
                    if normal_ol is not None and ol is not None and normal_ol.resolve() == ol.resolve():
                        # Diffuse already is the normal map (e.g. puzir) — do not
                        # re-light with itself.
                        normal_ol = None
                    elif normal_ol is not None:
                        ol_needed[str(normal_ol.resolve())] = normal_ol
                normal_ol_by_material[mat_name] = normal_ol
                specular_ol = None
                if info.get("specular_map"):
                    try:
                        specular_ol = resolve_material_ol(info["specular_map"], mcmtl, ref_models)
                    except RuntimeError:
                        specular_ol = None
                    if specular_ol is not None:
                        ol_needed[str(specular_ol.resolve())] = specular_ol
                specular_ol_by_material[mat_name] = specular_ol
            if failed:
                continue
            if not kept:
                print(f"SKIP {arte_id}: no usable materials")
                continue

            textured_mats = [m for m in kept if ol_by_material.get(m) is not None]
            # Naming follows every kept material, not just the textured ones, so
            # a flat-colour material can never collide with a single real map.
            single_textured = len(kept) <= 1

            obj_json = RES / f"models/item/artefacts/{arte_id}.json"
            if obj_json.exists() and not args.force and obj_json.read_text().find('"loader": "forge:obj"') >= 0:
                print(f"SKIP {arte_id}: already baked (use --force)")
                continue
            print(f"== {arte_id} ({mcsa_rel}; kept={kept}; dropped={dropped})", flush=True)
            stage = stage_root / arte_id
            stage.mkdir(parents=True, exist_ok=True)
            run_scfile([mcsa, *ol_needed.values()], stage)
            # scfile --layout rooted nests outputs; find by stem
            objs = list(stage.rglob(mcsa.stem + ".obj"))
            if not objs:
                print(f"  FAIL {arte_id}: scfile produced no obj")
                return 1
            dds_by_stem: dict[str, Path] = {}
            for dds in stage.rglob("*.dds"):
                dds_by_stem.setdefault(dds.stem, dds)
            missing_dds = []
            for m in textured_mats:
                ol = ol_by_material[m]
                assert ol is not None
                if ol.stem not in dds_by_stem:
                    missing_dds.append(f"{m} <- {ol.name}")
            if missing_dds:
                print(f"  FAIL {arte_id}: scfile produced no dds for {missing_dds}")
                return 1
            stats = bake_obj(objs[0], RES / f"models/item/artefacts/{arte_id}.obj",
                             keep_materials=set(kept))
            tiles = stats["texture_tiles"]
            mtl_entries: list[tuple[str, str | None, tuple[float, float, float] | None, bool]] = []
            texture_rls: list[str] = []
            for m in kept:
                ol = ol_by_material.get(m)
                info = mat_info[m]
                color = info["diffuse_color"]
                if ol is None:
                    # When the old material has no diffuse image, bake its
                    # actual colour, normal and coloured-specular maps instead
                    # of a featureless solid-colour square (notably Kissel).
                    rl = texture_rl_for(arte_id, m, single_textured)
                    png = png_path_for(arte_id, m, single_textured)
                    normal_ol = normal_ol_by_material.get(m)
                    normal_dds = dds_by_stem.get(normal_ol.stem) if normal_ol is not None else None
                    specular_ol = specular_ol_by_material.get(m)
                    specular_dds = dds_by_stem.get(specular_ol.stem) if specular_ol is not None else None
                    if normal_dds is not None:
                        from PIL import Image
                        with Image.open(normal_dds) as normal_image:
                            size = normal_image.size
                        flat_source = stage / (sanitize_material(m) + '_flat.png')
                        rgb = color or (1.0, 1.0, 1.0)
                        pixel = tuple(max(0, min(255, round(c * 0.65 * 255))) for c in rgb)
                        Image.new('RGB', size, pixel).save(flat_source)
                        w, h, mode = dds_to_png(flat_source, png, tiles,
                                                normal_src=normal_dds, specular_src=specular_dds)
                    else:
                        w, h, mode = write_flat_png(png, color)
                    texture_rls.append(rl)
                    mtl_entries.append((m, rl, None, False))
                    print(f"  color-only material {m}: Kd={color} -> {png.name} "
                          f"tex={w}x{h} {mode}", flush=True)
                    continue
                rl = texture_rl_for(arte_id, m, single_textured)
                texture_rls.append(rl)
                dds = dds_by_stem[ol.stem]
                png = png_path_for(arte_id, m, single_textured)
                normal_ol = normal_ol_by_material.get(m)
                normal_dds = dds_by_stem.get(normal_ol.stem) if normal_ol is not None else None
                specular_ol = specular_ol_by_material.get(m)
                specular_dds = dds_by_stem.get(specular_ol.stem) if specular_ol is not None else None
                w, h, mode = dds_to_png(dds, png, tiles, info["alpha"], info["opacity"],
                                        normal_src=normal_dds, specular_src=specular_dds,
                                        derive_opaque_alpha=ol.name.lower() not in ('sh_lava1.ol', 'sh_lava2.ol'))
                mtl_entries.append((m, rl, color, info["preserve_intensity"]))
                print(f"  {m}: {ol.name} -> {png.name} tex={w}x{h} {mode}"
                      f"{' lit' if normal_dds else ''}", flush=True)
            # Deterministic JSON order follows kept-material order.
            write_mtl_multi(RES / f"models/item/artefacts/{arte_id}.mtl", mtl_entries)
            write_item_json_multi(obj_json, arte_id, texture_rls,
                                  translucent=any(mat_info[m]["alpha"] for m in kept))
            print(
                f"  verts={stats['verts']} tris={stats['tris_out']} "
                f"(duplicates removed={stats['duplicates']}, ngons fixed={stats['ngons_fixed']}, "
                f"faces w/o uv={stats['no_uv']}) "
                f"materials={stats['materials']} dropped={stats.get('dropped_materials')} "
                f"bounds={stats['bounds_in']} "
                f"scale={stats['scale']} tiles={tiles}",
                flush=True,
            )
    print("OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
