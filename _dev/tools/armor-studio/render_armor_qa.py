#!/usr/bin/env python3
"""
Project Y Armor Studio — Headless GPU QA Renderer & Inventory Icon Exporter.

Renders deterministic multi-angle turnaround sheets, 1st-person arm close-ups,
A/B side-by-side comparisons against legacy Stalcraft 2019 suits, and transparent
128x128 RGBA inventory bust icons directly from any RaidPack armor OBJ + texture
using ModernGL (no Minecraft launch required).

Usage:
    py -3 _dev/tools/armor-studio/render_armor_qa.py --armor rp_berill_5m --compare sc2019_25041 --out qa.png
    py -3 _dev/tools/armor-studio/render_armor_qa.py --armor rp_berill_5m --export-icon
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

import moderngl
import numpy as np
from PIL import Image, ImageDraw, ImageFont

REPO_ROOT = Path(__file__).resolve().parents[3]
ASSETS_ROOT = (
    REPO_ROOT
    / "mods"
    / "05-raidpack-content"
    / "src"
    / "main"
    / "resources"
    / "assets"
    / "raidpack"
)
MODELS_ROOT = ASSETS_ROOT / "models" / "armor"
TEXTURES_ROOT = ASSETS_ROOT / "textures" / "models" / "armor"
ICONS_ITEM_ROOT = ASSETS_ROOT / "textures" / "item" / "armor"
ICONS_ITEMS_ROOT = ASSETS_ROOT / "textures" / "items" / "armor"
SOURCE_ROOT = REPO_ROOT / "_dev" / "assets-source" / "armor"

REQUIRED_GROUPS = ("head", "body", "arm_l", "arm_r", "leg_l", "leg_r")

VERT_SHADER = """
#version 330
in vec3 in_pos;
in vec3 in_norm;
in vec2 in_uv;

uniform mat4 u_mvp;
uniform mat4 u_model;

out vec3 v_world_pos;
out vec3 v_norm;
out vec2 v_uv;

void main() {
    vec4 wp = u_model * vec4(in_pos, 1.0);
    v_world_pos = wp.xyz;
    v_norm = normalize(mat3(u_model) * in_norm);
    v_uv = in_uv;
    gl_Position = u_mvp * wp;
}
"""

FRAG_SHADER = """
#version 330
in vec3 v_world_pos;
in vec3 v_norm;
in vec2 v_uv;

uniform sampler2D u_tex;
uniform vec3 u_cam_pos;
uniform vec3 u_key_dir;
uniform vec3 u_rim_dir;
uniform float u_key_strength;
uniform float u_rim_strength;
uniform float u_ambient_low;
uniform float u_ambient_high;

out vec4 out_color;

void main() {
    vec4 tex = texture(u_tex, v_uv);
    if (tex.a < 0.15) discard;

    vec3 N = normalize(gl_FrontFacing ? v_norm : -v_norm);
    vec3 V = normalize(u_cam_pos - v_world_pos);
    vec3 L1 = normalize(u_key_dir);
    vec3 L2 = normalize(u_rim_dir);

    float diff1 = max(dot(N, L1), 0.0);
    float diff2 = max(dot(N, L2), 0.0) * 0.35;
    float hemi = N.y * 0.5 + 0.5;
    vec3 amb = mix(vec3(u_ambient_low), vec3(u_ambient_high), hemi);

    vec3 H = normalize(L1 + V);
    float spec = pow(max(dot(N, H), 0.0), 26.0) * 0.09;
    float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * u_rim_strength;

    vec3 col = tex.rgb * (amb + diff1 * vec3(1.02, 0.99, 0.95) * u_key_strength + diff2 * vec3(0.72, 0.82, 0.94))
             + vec3(spec) + vec3(0.76, 0.82, 0.86) * rim;
    // Soft filmic shoulder matching Minecraft/studio look without crushing dark olive tones
    col = col / (col + vec3(0.82)) * 1.52;
    out_color = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

LINE_VERT_SHADER = """
#version 330
in vec3 in_pos;
uniform mat4 u_mvp;
void main() {
    gl_Position = u_mvp * vec4(in_pos, 1.0);
}
"""

LINE_FRAG_SHADER = """
#version 330
uniform vec4 u_color;
out vec4 out_color;
void main() {
    out_color = u_color;
}
"""


def resolve_armor_files(armor_id: str) -> tuple[Path, Path]:
    rt_obj = MODELS_ROOT / armor_id / f"{armor_id}.obj"
    rt_tex = TEXTURES_ROOT / armor_id / "texture.png"
    if rt_obj.is_file() and rt_tex.is_file():
        return rt_obj, rt_tex
    src_obj = SOURCE_ROOT / armor_id / f"{armor_id}.obj"
    src_tex = SOURCE_ROOT / armor_id / "texture.png"
    if src_obj.is_file() and src_tex.is_file():
        return src_obj, src_tex
    raise FileNotFoundError(f"Armor '{armor_id}' not found in runtime or _dev/assets-source/armor/")


def parse_obj(obj_path: Path) -> tuple[dict[str, np.ndarray], dict]:
    positions: list[tuple[float, float, float]] = []
    uvs: list[tuple[float, float]] = []
    normals: list[tuple[float, float, float]] = []
    groups: dict[str, list[float]] = {}
    cur = "default"
    uv_oob = 0

    for raw in obj_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("v "):
            p = line.split()
            positions.append((float(p[1]), float(p[2]), float(p[3])))
        elif line.startswith("vt "):
            p = line.split()
            u, v = float(p[1]), float(p[2])
            if u < -0.005 or u > 1.005 or v < -0.005 or v > 1.005:
                uv_oob += 1
            uvs.append((u, 1.0 - v))
        elif line.startswith("vn "):
            p = line.split()
            normals.append((float(p[1]), float(p[2]), float(p[3])))
        elif line.startswith(("o ", "g ")):
            cur = line[2:].strip().lower() or "default"
            if "." in cur and cur.rsplit(".", 1)[1].isdigit():
                cur = cur.rsplit(".", 1)[0]
            groups.setdefault(cur, [])
        elif line.startswith("f "):
            toks = line.split()[1:]
            if len(toks) < 3:
                continue
            fverts = []
            for tok in toks:
                parts = tok.split("/")
                vi = int(parts[0])
                ti = int(parts[1]) if len(parts) > 1 and parts[1] else 0
                ni = int(parts[2]) if len(parts) > 2 and parts[2] else 0
                pos = positions[vi + len(positions) if vi < 0 else vi - 1]
                uv = uvs[ti + len(uvs) if ti < 0 else ti - 1] if ti else (0.5, 0.5)
                norm = normals[ni + len(normals) if ni < 0 else ni - 1] if ni else None
                fverts.append((pos, uv, norm))
            buf = groups.setdefault(cur, [])
            a = fverts[0]
            for k in range(1, len(fverts) - 1):
                b, c = fverts[k], fverts[k + 1]
                fn = None
                if a[2] is None or b[2] is None or c[2] is None:
                    e1 = (b[0][0] - a[0][0], b[0][1] - a[0][1], b[0][2] - a[0][2])
                    e2 = (c[0][0] - a[0][0], c[0][1] - a[0][1], c[0][2] - a[0][2])
                    nx = e1[1] * e2[2] - e1[2] * e2[1]
                    ny = e1[2] * e2[0] - e1[0] * e2[2]
                    nz = e1[0] * e2[1] - e1[1] * e2[0]
                    l = math.sqrt(nx * nx + ny * ny + nz * nz) or 1.0
                    fn = (nx / l, ny / l, nz / l)
                for vert in (a, b, c):
                    n = vert[2] if vert[2] is not None else fn
                    buf.extend((vert[0][0], vert[0][1], vert[0][2], n[0], n[1], n[2], vert[1][0], vert[1][1]))

    arrays: dict[str, np.ndarray] = {}
    group_stats = {}
    total_tris = 0
    g_min = np.array([1e9, 1e9, 1e9])
    g_max = np.array([-1e9, -1e9, -1e9])

    for name, flat in groups.items():
        if not flat:
            continue
        arr = np.asarray(flat, dtype=np.float32).reshape(-1, 8)
        arrays[name] = arr
        tris = len(arr) // 3
        total_tris += tris
        mn = arr[:, :3].min(axis=0)
        mx = arr[:, :3].max(axis=0)
        g_min = np.minimum(g_min, mn)
        g_max = np.maximum(g_max, mx)
        group_stats[name] = {
            "tris": tris,
            "min_px": [round(float(x * 16), 2) for x in mn],
            "max_px": [round(float(x * 16), 2) for x in mx],
        }

    # Check closed hands & coversFace (mirrors LegacyArmorModel checks)
    closed_hands = True
    for side in ("arm_l", "arm_r"):
        if side not in arrays:
            closed_hands = False
        else:
            min_y_px = float(arrays[side][:, 1].min() * 16)
            if min_y_px > 12.6:
                closed_hands = False

    covers_face = False
    if "head" in arrays:
        h = arrays["head"].reshape(-1, 3, 8)
        centers = h[:, :, :3].mean(axis=1)
        hits = np.sum((centers[:, 2] > 0.14) & (np.abs(centers[:, 0]) < 0.16) & (centers[:, 1] > 1.56) & (centers[:, 1] < 1.88))
        covers_face = bool(hits >= 12)

    missing = [g for g in REQUIRED_GROUPS if g not in arrays]
    diag = {
        "total_tris": total_tris,
        "uv_out_of_range": uv_oob,
        "missing_groups": missing,
        "closed_hands": closed_hands,
        "covers_face": covers_face,
        "height_px": round(float((g_max[1] - g_min[1]) * 16), 2) if total_tris else 0.0,
        "width_px": round(float((g_max[0] - g_min[0]) * 16), 2) if total_tris else 0.0,
        "depth_px": round(float((g_max[2] - g_min[2]) * 16), 2) if total_tris else 0.0,
        "groups": group_stats,
    }
    return arrays, diag


def perspective(fov_deg: float, aspect: float, near: float, far: float) -> np.ndarray:
    f = 1.0 / math.tan(math.radians(fov_deg) * 0.5)
    m = np.zeros((4, 4), dtype=np.float32)
    m[0, 0] = f / aspect
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = (2.0 * far * near) / (near - far)
    m[3, 2] = -1.0
    return m


def look_at(eye: np.ndarray, target: np.ndarray, up: np.ndarray = np.array([0.0, 1.0, 0.0])) -> np.ndarray:
    f = target - eye
    f = f / (np.linalg.norm(f) + 1e-8)
    s = np.cross(f, up)
    s = s / (np.linalg.norm(s) + 1e-8)
    u = np.cross(s, f)
    m = np.eye(4, dtype=np.float32)
    m[0, :3] = s
    m[1, :3] = u
    m[2, :3] = -f
    m[0, 3] = -np.dot(s, eye)
    m[1, 3] = -np.dot(u, eye)
    m[2, 3] = np.dot(f, eye)
    return m


def translate_mat(tx: float, ty: float, tz: float) -> np.ndarray:
    m = np.eye(4, dtype=np.float32)
    m[0, 3] = tx
    m[1, 3] = ty
    m[2, 3] = tz
    return m


def build_mc_wireframe_lines() -> np.ndarray:
    """Classic Minecraft Steve bounding boxes (head 8x8x8, body 8x12x4, arms/legs 4x12x4) in OBJ meters."""
    boxes = [
        (-4, 24, -4, 4, 32, 4),     # head
        (-4, 12, -2, 4, 24, 2),     # body
        (4, 12, -2, 8, 24, 2),      # arm_l
        (-8, 12, -2, -4, 24, 2),    # arm_r
        (0, 0, -2, 4, 12, 2),       # leg_l
        (-4, 0, -2, 0, 12, 2),      # leg_r
    ]
    segs = []
    edges = [
        (0, 1), (1, 2), (2, 3), (3, 0),
        (4, 5), (5, 6), (6, 7), (7, 4),
        (0, 4), (1, 5), (2, 6), (3, 7),
    ]
    for x0, y0, z0, x1, y1, z1 in boxes:
        c = [
            (x0 / 16, y0 / 16, z0 / 16), (x1 / 16, y0 / 16, z0 / 16),
            (x1 / 16, y1 / 16, z0 / 16), (x0 / 16, y1 / 16, z0 / 16),
            (x0 / 16, y0 / 16, z1 / 16), (x1 / 16, y0 / 16, z1 / 16),
            (x1 / 16, y1 / 16, z1 / 16), (x0 / 16, y1 / 16, z1 / 16),
        ]
        for a, b in edges:
            segs.extend(c[a])
            segs.extend(c[b])
    return np.asarray(segs, dtype=np.float32)


class GpuArmorRenderer:
    def __init__(self):
        self.ctx = moderngl.create_standalone_context()
        self.ctx.enable(moderngl.DEPTH_TEST)
        self.prog = self.ctx.program(vertex_shader=VERT_SHADER, fragment_shader=FRAG_SHADER)
        self.line_prog = self.ctx.program(vertex_shader=LINE_VERT_SHADER, fragment_shader=LINE_FRAG_SHADER)
        wf = build_mc_wireframe_lines()
        self.wf_vbo = self.ctx.buffer(wf.tobytes())
        self.wf_vao = self.ctx.simple_vertex_array(self.line_prog, self.wf_vbo, "in_pos")

    def upload_suit(self, groups: dict[str, np.ndarray], tex_path: Path, include_groups: set[str] | None = None):
        chunks = [arr for name, arr in groups.items() if include_groups is None or name in include_groups]
        if not chunks:
            raise ValueError("No mesh geometry selected for rendering")
        merged = np.concatenate(chunks, axis=0).astype(np.float32)
        vbo = self.ctx.buffer(merged.tobytes())
        vao = self.ctx.vertex_array(self.prog, [(vbo, "3f 3f 2f", "in_pos", "in_norm", "in_uv")])
        img = Image.open(tex_path).convert("RGBA")
        tex = self.ctx.texture(img.size, 4, img.tobytes())
        tex.filter = (moderngl.LINEAR_MIPMAP_LINEAR, moderngl.LINEAR)
        tex.build_mipmaps()
        return vao, vbo, tex

    def render_view(
        self,
        suits: list[tuple],
        size: tuple[int, int],
        eye: tuple[float, float, float],
        target: tuple[float, float, float],
        fov: float = 34.0,
        bg: tuple[float, float, float, float] = (0.086, 0.110, 0.118, 1.0),
        show_wireframe_at: list[float] | None = None,
        icon_lighting: bool = False,
    ) -> Image.Image:
        w, h = size
        fbo = self.ctx.framebuffer(
            color_attachments=[self.ctx.texture((w, h), 4)],
            depth_attachment=self.ctx.depth_renderbuffer((w, h)),
        )
        fbo.use()
        self.ctx.viewport = (0, 0, w, h)
        self.ctx.clear(*bg)

        proj = perspective(fov, w / h, 0.05, 40.0)
        eye_v = np.array(eye, dtype=np.float32)
        view = look_at(eye_v, np.array(target, dtype=np.float32))
        vp = proj @ view

        self.prog["u_cam_pos"].value = tuple(float(x) for x in eye_v)
        if icon_lighting:
            self.prog["u_key_dir"].value = (0.45, 0.80, 0.72)
            self.prog["u_rim_dir"].value = (-0.75, 0.45, -0.55)
            self.prog["u_key_strength"].value = 0.88
            self.prog["u_rim_strength"].value = 0.34
            self.prog["u_ambient_low"].value = 0.24
            self.prog["u_ambient_high"].value = 0.44
        else:
            self.prog["u_key_dir"].value = (0.52, 0.84, 0.56)
            self.prog["u_rim_dir"].value = (-0.68, 0.42, -0.62)
            self.prog["u_key_strength"].value = 0.82
            self.prog["u_rim_strength"].value = 0.24
            self.prog["u_ambient_low"].value = 0.22
            self.prog["u_ambient_high"].value = 0.42

        for vao, tex, x_offset in suits:
            model = translate_mat(x_offset, 0.0, 0.0)
            self.prog["u_model"].write(model.T.tobytes())
            self.prog["u_mvp"].write((vp @ model).T.tobytes())
            tex.use(0)
            vao.render(moderngl.TRIANGLES)

        if show_wireframe_at:
            self.ctx.disable(moderngl.DEPTH_TEST)
            self.line_prog["u_color"].value = (0.85, 0.72, 0.35, 0.55)
            for x_off in show_wireframe_at:
                model = translate_mat(x_off, 0.0, 0.0)
                self.line_prog["u_mvp"].write((vp @ model).T.tobytes())
                self.wf_vao.render(moderngl.LINES)
            self.ctx.enable(moderngl.DEPTH_TEST)

        raw = fbo.color_attachments[0].read()
        img = Image.frombytes("RGBA", (w, h), raw).transpose(Image.FLIP_TOP_BOTTOM)
        fbo.release()
        return img


def render_qa_sheet(
    renderer: GpuArmorRenderer,
    armor_id: str,
    groups: dict[str, np.ndarray],
    tex_path: Path,
    diag: dict,
    compare_id: str | None,
    out_path: Path,
):
    main_vao, main_vbo, main_tex = renderer.upload_suit(groups, tex_path)
    cmp_assets = None
    if compare_id:
        c_obj, c_tex = resolve_armor_files(compare_id)
        c_groups, _ = parse_obj(c_obj)
        cmp_assets = renderer.upload_suit(c_groups, c_tex)

    # 6 panels (3x2 grid) of 640x540 -> 1920x1080 QA contact sheet
    pw, ph = 640, 540
    panels: list[tuple[str, Image.Image]] = [
        (
            f"{armor_id} - 3/4 Front (Hero)",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (-1.65, 1.35, 3.25), (0.0, 1.04, 0.0), fov=36),
        ),
        (
            f"{armor_id} - Front + MC Proportions",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (0.0, 1.15, 3.55), (0.0, 1.04, 0.0), fov=36, show_wireframe_at=[0.0]),
        ),
        (
            f"{armor_id} - Back 3/4",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (1.65, 1.35, -3.25), (0.0, 1.04, 0.0), fov=36),
        ),
        (
            f"{armor_id} - Head / Helmet Close-Up",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (-0.60, 1.84, 1.24), (0.0, 1.72, 0.02), fov=36),
        ),
        (
            f"{armor_id} - Blocky Hand & Chest Close-Up",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (-1.15, 1.18, 1.48), (-0.16, 1.06, 0.05), fov=36),
        ),
    ]
    if cmp_assets is not None:
        c_vao, _, c_tex_gl = cmp_assets
        panels.append((
            f"A/B: {armor_id} (Left) vs {compare_id} (Right)",
            renderer.render_view(
                [(main_vao, main_tex, -0.52), (c_vao, c_tex_gl, 0.52)],
                (pw, ph),
                (-0.12, 1.22, 4.45),
                (0.0, 1.04, 0.0),
                fov=38,
            ),
        ))
    else:
        panels.append((
            f"{armor_id} - Side Profile",
            renderer.render_view([(main_vao, main_tex, 0.0)], (pw, ph), (-3.55, 1.15, 0.0), (0.0, 1.04, 0.0), fov=36),
        ))

    sheet = Image.new("RGB", (pw * 3, ph * 2), (18, 22, 24))
    draw = ImageDraw.Draw(sheet)
    for idx, (label, im) in enumerate(panels):
        col, row = idx % 3, idx // 3
        x0, y0 = col * pw, row * ph
        sheet.paste(im.convert("RGB"), (x0, y0))
        draw.rectangle([x0, y0, x0 + pw - 1, y0 + ph - 1], outline=(52, 60, 65), width=2)
        draw.rectangle([x0 + 8, y0 + 8, x0 + 360, y0 + 34], fill=(16, 20, 22))
        draw.text((x0 + 16, y0 + 15), label, fill=(215, 205, 175))

    summary = (
        f"TRIS: {diag['total_tris']}  |  H: {diag['height_px']}px  W: {diag['width_px']}px  D: {diag['depth_px']}px  |  "
        f"closedHands: {diag['closed_hands']}  coversFace: {diag['covers_face']}  missing: {diag['missing_groups']}"
    )
    draw.rectangle([8, ph * 2 - 34, pw * 3 - 8, ph * 2 - 8], fill=(16, 20, 22))
    draw.text((18, ph * 2 - 27), summary, fill=(175, 215, 185) if not diag["missing_groups"] else (240, 130, 120))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)
    main_vbo.release()
    main_tex.release()


def export_inventory_icon(
    renderer: GpuArmorRenderer,
    groups: dict[str, np.ndarray],
    tex_path: Path,
    out_paths: list[Path],
    size: int = 128,
):
    # Render 4x supersampled transparent RGBA bust (clean head + body without sliced arm artifacts)
    bust_groups = {"head", "body"}
    vao, vbo, tex = renderer.upload_suit(groups, tex_path, include_groups=bust_groups)
    hi = renderer.render_view(
        [(vao, tex, 0.0)],
        (512, 512),
        eye=(-0.82, 1.64, 1.96),
        target=(0.0, 1.44, 0.02),
        fov=35.0,
        bg=(0.0, 0.0, 0.0, 0.0),
        icon_lighting=True,
    )
    # Trim alpha bbox and center neatly inside square with 10% margin
    bbox = hi.getbbox()
    if bbox:
        crop = hi.crop(bbox)
        cw, ch = crop.size
        side_len = int(max(cw, ch) * 1.18)
        padded = Image.new("RGBA", (side_len, side_len), (0, 0, 0, 0))
        padded.paste(crop, ((side_len - cw) // 2, (side_len - ch) // 2), crop)
        icon = padded.resize((size, size), Image.LANCZOS)
    else:
        icon = hi.resize((size, size), Image.LANCZOS)

    for p in out_paths:
        p.parent.mkdir(parents=True, exist_ok=True)
        icon.save(p)
    vbo.release()
    tex.release()


def main():
    ap = argparse.ArgumentParser(description="Project Y Armor Studio Headless GPU QA & Icon Exporter")
    ap.add_argument("--armor", required=True, help="Armor id (e.g. rp_berill_5m or sc2019_25041)")
    ap.add_argument("--compare", default=None, help="Optional reference armor id for A/B panel")
    ap.add_argument("--out", default=None, help="Output path for 1920x1080 QA contact sheet PNG")
    ap.add_argument("--export-icon", action="store_true", help="Export 128x128 RGBA inventory bust icon")
    ap.add_argument("--install-runtime", action="store_true", help="Also write exported icon into runtime mods/ textures")
    ap.add_argument("--icon-out", default=None, help="Custom icon output path (default: _dev/assets-source/armor/<id>/icon.png)")
    args = ap.parse_args()

    obj_path, tex_path = resolve_armor_files(args.armor)
    groups, diag = parse_obj(obj_path)
    tex_img = Image.open(tex_path)
    diag["texture_size"] = list(tex_img.size)
    diag["obj_path"] = str(obj_path)
    diag["texture_path"] = str(tex_path)

    print(json.dumps(diag, indent=2, ensure_ascii=False))

    renderer = GpuArmorRenderer()
    if args.out:
        out_p = Path(args.out)
        render_qa_sheet(renderer, args.armor, groups, tex_path, diag, args.compare, out_p)
        print(f"QA sheet saved: {out_p}")

    if args.export_icon:
        if args.icon_out:
            targets = [Path(args.icon_out)]
        elif args.install_runtime:
            targets = [
                ICONS_ITEM_ROOT / f"{args.armor}.png",
                ICONS_ITEMS_ROOT / f"{args.armor}.png",
                SOURCE_ROOT / args.armor / "icon.png",
            ]
        else:
            targets = [SOURCE_ROOT / args.armor / "icon.png"]
        export_inventory_icon(renderer, groups, tex_path, targets)
        print("Icons exported:", [str(t) for t in targets])

    if diag["missing_groups"]:
        sys.exit(2)


if __name__ == "__main__":
    main()