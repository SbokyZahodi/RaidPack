"""RTX 3060 Ti GPU-accelerated headless 3D Scene Inspector for Project Y.

Renders Minecraft 1.20.1 interiors, underground complexes, staircases, cutaways,
whitebox layouts, and CAD diagnostic overlays in < 1-2 seconds via ModernGL
(OpenGL 3.3+) directly from either:
  - saves/projecty-world (read-only), OR
  - live uncommitted PlanOverlay edits in memory (preview BEFORE writing to disk!).

Features:
  - Native 256x256 STALKER_X256_PACK textures via OpenGL 2D Texture Array + mipmaps
  - Exact ZCraft_Decorations, RaidPack (bunker_cable, vault doors, safes) & FramedBlocks 6-face camo geometry
  - Screen-Space Ambient Occlusion (SSAO) + directional/hemisphere + real industrial lamp lighting
  - Whitebox / Clay architectural mode (--whitebox) for pre-detailing layout approval
  - Depth-tested 3D CAD Diagnostic Overlays (--cad): walkability heatmaps, collision/headroom/floating boxes,
    and calibrated furniture true-front arrows
  - Automatic Player-POV Walkthrough camera rail (eye-level Y+1.62, FOV 80) along walkable routes,
    every doorway IN/OUT, and every staircase UP/DOWN
  - 4-direction (N/E/S/W) ZCraft prop front-face calibration sheet generator
"""
from __future__ import annotations

import argparse
import json
import math
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import moderngl
import numpy as np
from PIL import Image, ImageDraw, ImageFont

MAP_STUDIO = Path(__file__).resolve().parent
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from scene_assets import (  # noqa: E402
    AIR,
    CARDINAL_VEC,
    INDUSTRIAL_LIGHT_PROPS,
    NORMALS,
    PASSABLE_BLOCKS,
    WORLD_DEFAULT,
    AssetLibrary,
    PlanOverlay,
    WorldView,
    framed_camo_state,
)

# -----------------------------------------------------------------------------
# Shaders (OpenGL 3.3 Core)
# -----------------------------------------------------------------------------

SCENE_VS = """
#version 330 core
layout(location = 0) in vec3 in_pos;
layout(location = 1) in vec3 in_norm;
layout(location = 2) in vec2 in_uv;
layout(location = 3) in float in_layer;
layout(location = 4) in float in_ao;
layout(location = 5) in float in_emissive;
layout(location = 6) in vec3 in_tint;

uniform mat4 u_view;
uniform mat4 u_proj;

out vec3 v_world_pos;
out vec3 v_world_norm;
out vec3 v_view_norm;
out float v_view_depth;
out vec2 v_uv;
out float v_layer;
out float v_ao;
out float v_emissive;
out vec3 v_tint;

void main() {
    vec4 wp = vec4(in_pos, 1.0);
    vec4 vp = u_view * wp;
    gl_Position = u_proj * vp;
    v_world_pos = in_pos;
    v_world_norm = normalize(in_norm);
    v_view_norm = normalize(mat3(u_view) * in_norm);
    v_view_depth = -vp.z;
    v_uv = in_uv;
    v_layer = in_layer;
    v_ao = in_ao;
    v_emissive = in_emissive;
    v_tint = in_tint;
}
"""

SCENE_FS = """
#version 330 core
in vec3 v_world_pos;
in vec3 v_world_norm;
in vec3 v_view_norm;
in float v_view_depth;
in vec2 v_uv;
in float v_layer;
in float v_ao;
in float v_emissive;
in vec3 v_tint;

uniform sampler2DArray u_textures;
uniform int u_whitebox;
uniform float u_ambient;
uniform vec3 u_fog_color;
uniform float u_fog_start;
uniform float u_fog_end;
uniform int u_num_lights;
uniform vec3 u_light_pos[64];
uniform vec3 u_light_col[64];
uniform float u_light_rad[64];

layout(location = 0) out vec4 out_color;
layout(location = 1) out vec4 out_normal_depth;

void main() {
    vec4 tex = texture(u_textures, vec3(fract(v_uv), v_layer));
    if (tex.a < 0.25) {
        discard;
    }

    vec3 n = normalize(v_world_norm);
    if (!gl_FrontFacing) {
        n = -n;
    }

    vec3 albedo;
    if (u_whitebox == 1) {
        albedo = v_tint;
    } else {
        albedo = tex.rgb * v_tint;
    }

    // Hemisphere + directional fill for clear architectural readability
    vec3 key_dir = normalize(vec3(0.45, 0.82, 0.35));
    float ndl = max(dot(n, key_dir), 0.0);
    float hemi = mix(0.68, 1.04, clamp(n.y * 0.5 + 0.5, 0.0, 1.0));
    float side_contrast = (abs(n.x) > 0.5) ? 0.90 : ((abs(n.z) > 0.5) ? 0.96 : 1.0);
    vec3 light = vec3(u_ambient * hemi * side_contrast + 0.28 * ndl) * v_ao;

    // Local point lights from real fixtures
    for (int i = 0; i < u_num_lights; ++i) {
        vec3 to_l = u_light_pos[i] - v_world_pos;
        float dist = length(to_l);
        if (dist < u_light_rad[i]) {
            float att = clamp(1.0 - dist / u_light_rad[i], 0.0, 1.0);
            float nl = max(0.22, dot(n, to_l / max(dist, 0.001)));
            light += u_light_col[i] * (att * att * nl * 0.85);
        }
    }

    vec3 col = (v_emissive > 0.5) ? (albedo * 1.35) : (albedo * clamp(light, vec3(0.10), vec3(1.35)));

    float fog_f = clamp((v_view_depth - u_fog_start) / max(1.0, u_fog_end - u_fog_start), 0.0, 0.58);
    col = mix(col, u_fog_color, fog_f);

    out_color = vec4(col, 1.0);
    vec3 vn = normalize(v_view_norm);
    if (!gl_FrontFacing) vn = -vn;
    out_normal_depth = vec4(vn * 0.5 + 0.5, v_view_depth);
}
"""

SSAO_VS = """
#version 330 core
in vec2 in_pos;
out vec2 v_uv;
void main() {
    v_uv = in_pos * 0.5 + 0.5;
    gl_Position = vec4(in_pos, 0.0, 1.0);
}
"""

SSAO_FS = """
#version 330 core
in vec2 v_uv;
uniform sampler2D u_color;
uniform sampler2D u_norm_depth;
uniform vec2 u_texel;
uniform float u_ssao_strength;
out vec4 out_rgba;

void main() {
    vec4 base = texture(u_color, v_uv);
    vec4 nd = texture(u_norm_depth, v_uv);
    float d0 = nd.a;
    if (d0 <= 0.001 || d0 > 500.0 || u_ssao_strength <= 0.001) {
        out_rgba = base;
        return;
    }

    vec3 n0 = normalize(nd.rgb * 2.0 - 1.0);
    float radius = clamp(12.0 / max(d0, 1.2), 2.0, 10.0);
    const vec2 dirs[12] = vec2[12](
        vec2(1.0, 0.0), vec2(-1.0, 0.0), vec2(0.0, 1.0), vec2(0.0, -1.0),
        vec2(0.707, 0.707), vec2(-0.707, 0.707), vec2(0.707, -0.707), vec2(-0.707, -0.707),
        vec2(0.38, 0.92), vec2(-0.92, 0.38), vec2(-0.38, -0.92), vec2(0.92, -0.38)
    );

    float occ = 0.0;
    for (int i = 0; i < 12; ++i) {
        float sc = (i < 4) ? 0.55 : ((i < 8) ? 1.0 : 1.55);
        vec2 suv = clamp(v_uv + dirs[i] * u_texel * radius * sc, vec2(0.001), vec2(0.999));
        vec4 snd = texture(u_norm_depth, suv);
        float ds = snd.a;
        if (ds > 0.001 && ds < 500.0) {
            float diff = d0 - ds;
            if (diff > 0.04 && diff < 1.35) {
                vec3 ns = normalize(snd.rgb * 2.0 - 1.0);
                float angle_w = clamp(1.0 - max(dot(n0, ns), 0.0) * 0.55, 0.25, 1.0);
                float range_w = 1.0 - smoothstep(0.65, 1.35, diff);
                occ += angle_w * range_w;
            }
        }
    }
    float ao = 1.0 - clamp((occ / 12.0) * u_ssao_strength, 0.0, 0.48);
    // Subtle contrast & tone lift
    vec3 final_col = pow(clamp(base.rgb * ao, vec3(0.0), vec3(1.0)), vec3(0.96));
    out_rgba = vec4(final_col, 1.0);
}
"""

OVERLAY_VS = """
#version 330 core
layout(location = 0) in vec3 in_pos;
layout(location = 1) in vec4 in_col;
uniform mat4 u_view;
uniform mat4 u_proj;
out vec4 v_col;
void main() {
    gl_Position = u_proj * (u_view * vec4(in_pos, 1.0));
    v_col = in_col;
}
"""

OVERLAY_FS = """
#version 330 core
in vec4 v_col;
out vec4 out_rgba;
void main() {
    out_rgba = v_col;
}
"""


# -----------------------------------------------------------------------------
# Math helpers
# -----------------------------------------------------------------------------

def look_at(eye: tuple[float, float, float], target: tuple[float, float, float], up=(0.0, 1.0, 0.0)) -> np.ndarray:
    e = np.array(eye, dtype=np.float32)
    t = np.array(target, dtype=np.float32)
    u = np.array(up, dtype=np.float32)
    f = t - e
    fl = float(np.linalg.norm(f))
    if fl < 1e-5:
        f = np.array([0.0, 0.0, -1.0], dtype=np.float32)
    else:
        f /= fl
    s = np.cross(f, u)
    sl = float(np.linalg.norm(s))
    if sl < 1e-4:
        s = np.array([1.0, 0.0, 0.0], dtype=np.float32)
    else:
        s /= sl
    u2 = np.cross(s, f)
    m = np.eye(4, dtype=np.float32)
    m[0, :3] = s
    m[1, :3] = u2
    m[2, :3] = -f
    m[0, 3] = -np.dot(s, e)
    m[1, 3] = -np.dot(u2, e)
    m[2, 3] = np.dot(f, e)
    return m


def perspective(fov_deg: float, aspect: float, near: float = 0.12, far: float = 280.0) -> np.ndarray:
    f = 1.0 / math.tan(math.radians(fov_deg) * 0.5)
    m = np.zeros((4, 4), dtype=np.float32)
    m[0, 0] = f / max(aspect, 1e-4)
    m[1, 1] = f
    m[2, 2] = (far + near) / (near - far)
    m[2, 3] = (2.0 * far * near) / (near - far)
    m[3, 2] = -1.0
    return m


def orthographic(left: float, right: float, bottom: float, top: float, near: float = 0.1, far: float = 300.0) -> np.ndarray:
    m = np.eye(4, dtype=np.float32)
    m[0, 0] = 2.0 / max(right - left, 1e-4)
    m[1, 1] = 2.0 / max(top - bottom, 1e-4)
    m[2, 2] = -2.0 / max(far - near, 1e-4)
    m[0, 3] = -(right + left) / max(right - left, 1e-4)
    m[1, 3] = -(top + bottom) / max(top - bottom, 1e-4)
    m[2, 3] = -(far + near) / max(far - near, 1e-4)
    return m


# -----------------------------------------------------------------------------
# CAD Overlay specification
# -----------------------------------------------------------------------------

@dataclass
class CadOverlayData:
    """3D diagnostic shapes drawn over the scene in CAD mode."""
    boxes: list[tuple[tuple[float, float, float, float, float, float], tuple[float, float, float, float]]] = field(default_factory=list)
    wire_boxes: list[tuple[tuple[float, float, float, float, float, float], tuple[float, float, float, float]]] = field(default_factory=list)
    arrows: list[tuple[tuple[float, float, float], tuple[float, float, float], tuple[float, float, float, float]]] = field(default_factory=list)
    floor_tiles: list[tuple[int, float, int, tuple[float, float, float, float]]] = field(default_factory=list)

    @classmethod
    def from_verify_report(cls, report: dict) -> "CadOverlayData":
        """Build CAD diagnostic overlay geometry directly from a map_verify report."""
        ov = cls()
        nav = report.get("overlay_data") or {}

        # Walkability width tiles (green = wide >=2, yellow = pinch 1, red = one-way trap)
        for item in nav.get("walk_tiles", []):
            x, y, z, kind = item["x"], item["y"], item["z"], item["kind"]
            if kind == "wide":
                col = (0.14, 0.85, 0.34, 0.34)
            elif kind == "pinch":
                col = (0.98, 0.78, 0.12, 0.56)
            else:
                col = (0.98, 0.16, 0.16, 0.70)
            ov.floor_tiles.append((x, y + 0.04, z, col))

        # Defect boxes
        kind_colors = {
            "collision": (1.0, 0.15, 0.15, 0.42),
            "headroom": (1.0, 0.25, 0.08, 0.48),
            "floating": (1.0, 0.45, 0.05, 0.45),
            "structural": (0.92, 0.15, 0.92, 0.45),
            "cable": (0.85, 0.15, 0.98, 0.50),
            "material": (1.0, 0.10, 0.55, 0.42),
            "doorway": (1.0, 0.55, 0.08, 0.48),
            "front_blocked": (0.15, 0.65, 1.0, 0.45),
        }
        for dbox in nav.get("defect_boxes", []):
            b = tuple(float(v) for v in dbox["box"])
            col = kind_colors.get(dbox.get("kind", "collision"), (1.0, 0.18, 0.18, 0.45))
            ov.boxes.append((b, col))  # type: ignore[arg-type]
            ov.wire_boxes.append((b, (col[0], col[1], col[2], 0.95)))  # type: ignore[arg-type]

        # Prop true_front arrows
        for arr in nav.get("front_arrows", []):
            p0 = tuple(float(v) for v in arr["from"])
            p1 = tuple(float(v) for v in arr["to"])
            ok = arr.get("ok", True)
            col = (0.12, 0.88, 1.0, 0.95) if ok else (1.0, 0.20, 0.20, 0.98)
            ov.arrows.append((p0, p1, col))  # type: ignore[arg-type]

        return ov


def _build_overlay_buffers(ov: CadOverlayData) -> tuple[np.ndarray, np.ndarray]:
    """Return (tri_verts [N,7], line_verts [M,7]) with xyz + rgba."""
    tris: list[list[float]] = []
    lines: list[list[float]] = []

    def add_quad(p0, p1, p2, p3, col):
        r, g, b, a = col
        for p in (p0, p1, p2, p0, p2, p3):
            tris.append([p[0], p[1], p[2], r, g, b, a])

    def add_box(box, col):
        x0, y0, z0, x1, y1, z1 = box
        add_quad((x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1), col)
        add_quad((x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0), col)
        add_quad((x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1), col)
        add_quad((x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0), col)
        add_quad((x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0), col)
        add_quad((x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1), col)

    def add_wire(box, col):
        x0, y0, z0, x1, y1, z1 = box
        r, g, b, a = col
        edges = [
            ((x0, y0, z0), (x1, y0, z0)), ((x1, y0, z0), (x1, y0, z1)),
            ((x1, y0, z1), (x0, y0, z1)), ((x0, y0, z1), (x0, y0, z0)),
            ((x0, y1, z0), (x1, y1, z0)), ((x1, y1, z0), (x1, y1, z1)),
            ((x1, y1, z1), (x0, y1, z1)), ((x0, y1, z1), (x0, y1, z0)),
            ((x0, y0, z0), (x0, y1, z0)), ((x1, y0, z0), (x1, y1, z0)),
            ((x1, y0, z1), (x1, y1, z1)), ((x0, y0, z1), (x0, y1, z1)),
        ]
        for a0, a1 in edges:
            lines.append([a0[0], a0[1], a0[2], r, g, b, a])
            lines.append([a1[0], a1[1], a1[2], r, g, b, a])

    for x, y, z, col in ov.floor_tiles:
        add_quad((x + 0.06, y, z + 0.06), (x + 0.94, y, z + 0.06), (x + 0.94, y, z + 0.94), (x + 0.06, y, z + 0.94), col)

    for box, col in ov.boxes:
        add_box(box, col)
    for box, col in ov.wire_boxes:
        add_wire(box, col)

    for p0, p1, col in ov.arrows:
        r, g, b, a = col
        v0 = np.array(p0, dtype=np.float32)
        v1 = np.array(p1, dtype=np.float32)
        d = v1 - v0
        dl = float(np.linalg.norm(d))
        if dl < 1e-4:
            continue
        dn = d / dl
        side = np.cross(dn, np.array([0.0, 1.0, 0.0], dtype=np.float32))
        if np.linalg.norm(side) < 1e-3:
            side = np.array([1.0, 0.0, 0.0], dtype=np.float32)
        else:
            side /= np.linalg.norm(side)
        # Shaft + arrowhead
        lines.append([v0[0], v0[1], v0[2], r, g, b, a])
        lines.append([v1[0], v1[1], v1[2], r, g, b, a])
        h_base = v1 - dn * min(0.26, dl * 0.42)
        for sign in (-1.0, 1.0):
            wing = h_base + side * (0.14 * sign)
            lines.append([v1[0], v1[1], v1[2], r, g, b, a])
            lines.append([wing[0], wing[1], wing[2], r, g, b, a])
            # Also add visible arrow triangle
            for p in (v1, h_base + side * 0.14, h_base - side * 0.14):
                tris.append([float(p[0]), float(p[1]), float(p[2]), r, g, b, min(0.95, a)])

    tri_arr = np.array(tris, dtype=np.float32) if tris else np.zeros((0, 7), dtype=np.float32)
    line_arr = np.array(lines, dtype=np.float32) if lines else np.zeros((0, 7), dtype=np.float32)
    return tri_arr, line_arr


# -----------------------------------------------------------------------------
# Scene Mesh Builder (Python -> Flat float32 GPU Buffer)
# -----------------------------------------------------------------------------

def _whitebox_tint(name: str, props: dict[str, str]) -> tuple[float, float, float]:
    if name.startswith("zcraft_decorations:"):
        return (0.58, 0.67, 0.78)
    if name.startswith("raidpack:") or name.startswith("examplemod:"):
        if "door" in name or "bulkhead" in name:
            return (0.92, 0.62, 0.22)
        if "safe" in name:
            return (0.95, 0.80, 0.24)
        if "cable" in name:
            return (0.35, 0.38, 0.42)
        return (0.72, 0.64, 0.56)
    if "door" in name or "trapdoor" in name:
        return (0.90, 0.64, 0.26)
    if "stairs" in name or "ladder" in name:
        return (0.36, 0.76, 0.72)
    if name.startswith("framedblocks:"):
        return (0.68, 0.70, 0.74)
    if "glass" in name or "bars" in name:
        return (0.56, 0.72, 0.78)
    return (0.76, 0.77, 0.78)


@dataclass
class GpuSceneMesh:
    vertices: np.ndarray        # (N, 13) float32: pos3, norm3, uv2, layer1, ao1, emissive1, tint3
    tex_ids: list[str]
    lights: list[tuple[tuple[float, float, float], tuple[float, float, float], float]]
    bounds: tuple[int, int, int, int, int, int]
    build_ms: float


def build_gpu_mesh(
    overlay: PlanOverlay,
    assets: AssetLibrary,
    bounds: tuple[int, int, int, int, int, int],
    *,
    max_y_clip: int | None = None,
    min_y_clip: int | None = None,
    slice_x: tuple[int, int] | None = None,
    slice_z: tuple[int, int] | None = None,
    whitebox: bool = False,
) -> GpuSceneMesh:
    """Compile a world/draft bounding box into a single flat GPU vertex array."""
    t0 = time.perf_counter()
    x0, x1, y0, y1, z0, z1 = bounds
    if max_y_clip is not None:
        y1 = min(y1, max_y_clip)
    if min_y_clip is not None:
        y0 = max(y0, min_y_clip)
    if slice_x is not None:
        x0, x1 = max(x0, slice_x[0]), min(x1, slice_x[1])
    if slice_z is not None:
        z0, z1 = max(z0, slice_z[0]), min(z1, slice_z[1])

    solid: set[tuple[int, int, int]] = set()
    blocks: dict[tuple[int, int, int], tuple[str, dict[str, str], dict | None]] = {}
    lights: list[tuple[tuple[float, float, float], tuple[float, float, float], float]] = []

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                pos = (x, y, z)
                name = overlay.name(pos)
                if name in AIR or name in ("zcraft_decorations:collision_proxy", "raidpack:prop_collider", "raidpack:weapon_flashlight_light"):
                    continue
                props = overlay.props(pos)
                be = overlay.entity(pos) if name.startswith(("framedblocks:", "raidpack:", "examplemod:")) else None
                blocks[pos] = (name, props, be)
                if assets.is_full_opaque(name, props):
                    solid.add(pos)
                if name.startswith("zcraft_decorations:"):
                    pid = name.split(":", 1)[1]
                    if pid in INDUSTRIAL_LIGHT_PROPS:
                        r, g, b, rad = INDUSTRIAL_LIGHT_PROPS[pid]
                        lights.append(((x + 0.5, y + 0.5, z + 0.5), (r, g, b), rad))

    tex_to_layer: dict[str, int] = {}
    tex_ids: list[str] = []

    def layer_for(tid: str) -> int:
        idx = tex_to_layer.get(tid)
        if idx is None:
            idx = len(tex_ids)
            tex_to_layer[tid] = idx
            tex_ids.append(tid)
        return idx

    neighbor_offsets = {
        "north": (0, 0, -1), "south": (0, 0, 1),
        "west": (-1, 0, 0), "east": (1, 0, 0),
        "up": (0, 1, 0), "down": (0, -1, 0),
    }

    chunks: list[np.ndarray] = []

    for (x, y, z), (name, props, be) in blocks.items():
        is_opaque = (x, y, z) in solid
        if is_opaque:
            if all((x + dx, y + dy, z + dz) in solid for dx, dy, dz in neighbor_offsets.values()):
                continue

        quads = assets.block_quads(name, props, be)
        if not quads:
            continue

        emissive = 1.0 if (
            name.startswith("zcraft_decorations:") and name.split(":", 1)[1] in INDUSTRIAL_LIGHT_PROPS
        ) else 0.0
        tint = _whitebox_tint(name, props) if whitebox else (1.0, 1.0, 1.0)

        verts_local = []
        for pts, uv, n, tex_id, cull in quads:
            if cull and cull in neighbor_offsets:
                dx, dy, dz = neighbor_offsets[cull]
                if (x + dx, y + dy, z + dz) in solid:
                    continue

            # Simple per-face voxel AO for full opaque blocks
            ao = 1.0
            if is_opaque:
                nx, ny, nz = int(round(float(n[0]))), int(round(float(n[1]))), int(round(float(n[2])))
                fx, fy, fz = x + nx, y + ny, z + nz
                occ = 0
                if ny != 0:
                    for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if (fx + ox, fy, fz + oz) in solid:
                            occ += 1
                elif nx != 0:
                    for oy, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if (fx, fy + oy, fz + oz) in solid:
                            occ += 1
                else:
                    for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if (fx + ox, fy + oy, fz) in solid:
                            occ += 1
                ao = 1.0 - 0.08 * occ

            lay = float(layer_for(tex_id))
            wp0 = pts[0] + (x, y, z)
            wp1 = pts[1] + (x, y, z)
            wp2 = pts[2] + (x, y, z)
            wp3 = pts[3] + (x, y, z)
            n0, n1, n2 = float(n[0]), float(n[1]), float(n[2])
            tr, tg, tb = tint

            for idx in (0, 1, 2, 0, 2, 3):
                p = (wp0, wp1, wp2, wp3)[idx]
                u, v = float(uv[idx, 0]), float(uv[idx, 1])
                verts_local.append((float(p[0]), float(p[1]), float(p[2]), n0, n1, n2, u, v, lay, ao, emissive, tr, tg, tb))

        if verts_local:
            chunks.append(np.array(verts_local, dtype=np.float32))

    vertices = np.concatenate(chunks, axis=0) if chunks else np.zeros((0, 14), dtype=np.float32)
    return GpuSceneMesh(
        vertices=vertices,
        tex_ids=tex_ids,
        lights=lights[:64],
        bounds=(x0, x1, y0, y1, z0, z1),
        build_ms=(time.perf_counter() - t0) * 1000.0,
    )


# -----------------------------------------------------------------------------
# Headless GPU Renderer (ModernGL on RTX 3060 Ti)
# -----------------------------------------------------------------------------

class GpuInspector:
    """Reusable ModernGL headless renderer with SSAO & 3D CAD diagnostic overlays."""

    def __init__(self, assets: AssetLibrary, tex_res: int = 256):
        self.assets = assets
        self.tex_res = tex_res
        self.ctx = moderngl.create_standalone_context()
        self.scene_prog = self.ctx.program(vertex_shader=SCENE_VS, fragment_shader=SCENE_FS)
        self.ssao_prog = self.ctx.program(vertex_shader=SSAO_VS, fragment_shader=SSAO_FS)
        self.overlay_prog = self.ctx.program(vertex_shader=OVERLAY_VS, fragment_shader=OVERLAY_FS)

        quad = np.array([-1.0, -1.0, 1.0, -1.0, -1.0, 1.0, 1.0, -1.0, 1.0, 1.0, -1.0, 1.0], dtype=np.float32)
        self.quad_vbo = self.ctx.buffer(quad.tobytes())
        self.quad_vao = self.ctx.vertex_array(self.ssao_prog, [(self.quad_vbo, "2f", "in_pos")])

    def close(self):
        self.ctx.release()

    def __enter__(self) -> "GpuInspector":
        return self

    def __exit__(self, *_args):
        self.close()

    def _upload_mesh(self, mesh: GpuSceneMesh):
        n_layers = max(1, len(mesh.tex_ids))
        tex_data = np.zeros((n_layers, self.tex_res, self.tex_res, 4), dtype=np.uint8)
        if mesh.tex_ids:
            for i, tid in enumerate(mesh.tex_ids):
                tex_data[i] = self.assets.texture_rgba(tid, res=self.tex_res)
        else:
            tex_data[0] = (128, 128, 128, 255)
        tex_arr = self.ctx.texture_array((self.tex_res, self.tex_res, n_layers), 4, tex_data.tobytes())
        tex_arr.build_mipmaps()
        tex_arr.filter = (moderngl.LINEAR_MIPMAP_LINEAR, moderngl.NEAREST)
        try:
            tex_arr.anisotropy = 8.0
        except Exception:
            pass

        vbo = self.ctx.buffer(mesh.vertices.tobytes() if len(mesh.vertices) else np.zeros((1, 14), dtype=np.float32).tobytes())
        vao = self.ctx.vertex_array(
            self.scene_prog,
            [(vbo, "3f 3f 2f 1f 1f 1f 3f", "in_pos", "in_norm", "in_uv", "in_layer", "in_ao", "in_emissive", "in_tint")],
        )
        return tex_arr, vbo, vao

    def render_views(
        self,
        mesh: GpuSceneMesh,
        views: list[dict[str, Any]],
        *,
        size: tuple[int, int] = (960, 540),
        whitebox: bool = False,
        cad_overlay: CadOverlayData | None = None,
        outdoor: bool = False,
        ssao_strength: float = 0.72,
    ) -> list[Image.Image]:
        """Render any number of camera views from a compiled GPU mesh in milliseconds."""
        w, h = size
        tex_arr, vbo, vao = self._upload_mesh(mesh)

        # G-buffer FBO (color + normal/depth + depth)
        c_tex = self.ctx.texture((w, h), 4, dtype="f2")
        nd_tex = self.ctx.texture((w, h), 4, dtype="f4")
        depth_rb = self.ctx.depth_texture((w, h))
        g_fbo = self.ctx.framebuffer(color_attachments=[c_tex, nd_tex], depth_attachment=depth_rb)

        # Final composite FBO (shares depth_rb so CAD overlays depth-test against real scene!)
        out_tex = self.ctx.texture((w, h), 4, dtype="f1")
        out_fbo = self.ctx.framebuffer(color_attachments=[out_tex], depth_attachment=depth_rb)

        # Optional CAD overlay buffers
        ov_tri_vbo = ov_tri_vao = ov_line_vbo = ov_line_vao = None
        ov_tri_count = ov_line_count = 0
        if cad_overlay is not None:
            t_arr, l_arr = _build_overlay_buffers(cad_overlay)
            ov_tri_count = len(t_arr)
            ov_line_count = len(l_arr)
            if ov_tri_count:
                ov_tri_vbo = self.ctx.buffer(t_arr.tobytes())
                ov_tri_vao = self.ctx.vertex_array(self.overlay_prog, [(ov_tri_vbo, "3f 4f", "in_pos", "in_col")])
            if ov_line_count:
                ov_line_vbo = self.ctx.buffer(l_arr.tobytes())
                ov_line_vao = self.ctx.vertex_array(self.overlay_prog, [(ov_line_vbo, "3f 4f", "in_pos", "in_col")])

        # Upload lights once
        n_lights = len(mesh.lights)
        l_pos = np.zeros((64, 3), dtype=np.float32)
        l_col = np.zeros((64, 3), dtype=np.float32)
        l_rad = np.ones(64, dtype=np.float32)
        for i, (lp, lc, lr) in enumerate(mesh.lights[:64]):
            l_pos[i] = lp
            l_col[i] = lc
            l_rad[i] = lr

        images: list[Image.Image] = []
        try:
            for v in views:
                eye = tuple(float(c) for c in v["eye"])
                target = tuple(float(c) for c in v["target"])
                fov = float(v.get("fov", 80.0))
                is_ortho = bool(v.get("ortho", False))
                v_whitebox = bool(v.get("whitebox", whitebox))
                v_cad = bool(v.get("cad", cad_overlay is not None))
                v_outdoor = bool(v.get("outdoor", outdoor))

                view_m = look_at(eye, target, up=v.get("up", (0.0, 1.0, 0.0)))
                if is_ortho:
                    half_h = float(v.get("ortho_half_height", 12.0))
                    half_w = half_h * (w / float(h))
                    proj_m = orthographic(-half_w, half_w, -half_h, half_h, 0.1, 250.0)
                else:
                    proj_m = perspective(fov, w / float(h), 0.12, 260.0)

                bg = (0.48, 0.53, 0.58) if v_outdoor else (0.09, 0.10, 0.12)
                ambient = 0.78 if v_outdoor else (0.64 if v_whitebox else 0.56)

                # Pass 1: Geometry
                g_fbo.use()
                self.ctx.viewport = (0, 0, w, h)
                self.ctx.enable(moderngl.DEPTH_TEST)
                self.ctx.disable(moderngl.BLEND)
                self.ctx.disable(moderngl.CULL_FACE)
                self.ctx.depth_mask = True
                g_fbo.clear(bg[0], bg[1], bg[2], 1.0, depth=1.0)
                # Clear normal/depth target specifically to depth=0
                nd_tex.write(np.zeros((h, w, 4), dtype=np.float32).tobytes())

                if len(mesh.vertices):
                    tex_arr.use(location=0)
                    self.scene_prog["u_textures"].value = 0
                    self.scene_prog["u_view"].write(view_m.T.tobytes())
                    self.scene_prog["u_proj"].write(proj_m.T.tobytes())
                    self.scene_prog["u_whitebox"].value = 1 if v_whitebox else 0
                    self.scene_prog["u_ambient"].value = ambient
                    self.scene_prog["u_fog_color"].value = bg
                    self.scene_prog["u_fog_start"].value = 10.0 if not v_outdoor else 30.0
                    self.scene_prog["u_fog_end"].value = 56.0 if not v_outdoor else 140.0
                    self.scene_prog["u_num_lights"].value = 0 if v_whitebox else n_lights
                    self.scene_prog["u_light_pos"].write(l_pos.tobytes())
                    self.scene_prog["u_light_col"].write(l_col.tobytes())
                    self.scene_prog["u_light_rad"].write(l_rad.tobytes())
                    vao.render(moderngl.TRIANGLES, vertices=len(mesh.vertices))

                # Pass 2: SSAO Composite (do NOT overwrite depth buffer!)
                out_fbo.use()
                self.ctx.viewport = (0, 0, w, h)
                self.ctx.disable(moderngl.DEPTH_TEST)
                self.ctx.depth_mask = False
                c_tex.use(location=0)
                nd_tex.use(location=1)
                self.ssao_prog["u_color"].value = 0
                self.ssao_prog["u_norm_depth"].value = 1
                self.ssao_prog["u_texel"].value = (1.0 / w, 1.0 / h)
                self.ssao_prog["u_ssao_strength"].value = ssao_strength
                self.quad_vao.render(moderngl.TRIANGLES)

                # Pass 3: Depth-tested 3D CAD Diagnostic Overlays
                if v_cad and cad_overlay is not None and (ov_tri_count or ov_line_count):
                    self.ctx.enable(moderngl.DEPTH_TEST)
                    self.ctx.enable(moderngl.BLEND)
                    self.ctx.blend_func = (moderngl.SRC_ALPHA, moderngl.ONE_MINUS_SRC_ALPHA)
                    self.ctx.depth_mask = False
                    self.overlay_prog["u_view"].write(view_m.T.tobytes())
                    self.overlay_prog["u_proj"].write(proj_m.T.tobytes())
                    if ov_tri_vao is not None:
                        ov_tri_vao.render(moderngl.TRIANGLES, vertices=ov_tri_count)
                    if ov_line_vao is not None:
                        self.ctx.line_width = 2.0
                        ov_line_vao.render(moderngl.LINES, vertices=ov_line_count)
                    self.ctx.disable(moderngl.BLEND)

                self.ctx.depth_mask = True
                raw = out_fbo.read(components=3, alignment=1)
                im = Image.frombytes("RGB", (w, h), raw).transpose(Image.Transpose.FLIP_TOP_BOTTOM)

                label = v.get("label", "")
                badge = "CAD" if (v_cad and cad_overlay is not None) else ("WHITEBOX" if v_whitebox else "BEAUTY")
                if v.get("show_hud", True) and label:
                    im = _annotate_frame(im, label, eye, target, badge)
                images.append(im)
        finally:
            tex_arr.release()
            vbo.release()
            vao.release()
            c_tex.release()
            nd_tex.release()
            depth_rb.release()
            out_tex.release()
            g_fbo.release()
            out_fbo.release()
            for obj in (ov_tri_vbo, ov_tri_vao, ov_line_vbo, ov_line_vao):
                if obj is not None:
                    obj.release()

        return images

    def render_prop_calibration_card(self, pid: str, panel_size: tuple[int, int] = (220, 220)) -> Image.Image:
        """Render a 4-direction (N, E, S, W) calibration card for a ZCraft prop at facing=north.

        Panel N = camera looking from North (-Z) at the prop's NORTH face.
        Panel E = camera looking from East (+X) at the prop's EAST face.
        Panel S = camera looking from South (+Z) at the prop's SOUTH face.
        Panel W = camera looking from West (-X) at the prop's WEST face.
        Whatever panel shows the front/drawers/seat/screen IS true_front_north!
        """
        edits = {(0, 0, 0): {"Name": (8, f"zcraft_decorations:{pid}"), "Properties": (10, {"facing": (8, "north")})}}
        # Add subtle checkerboard studio floor below y=0
        for fx in range(-2, 3):
            for fz in range(-2, 3):
                mat = "minecraft:smooth_stone" if (fx + fz) % 2 == 0 else "minecraft:stone"
                edits[(fx, -1, fz)] = {"Name": (8, mat)}
        ov = PlanOverlay(view=None, edits=edits)
        mesh = build_gpu_mesh(ov, self.assets, (-2, 2, -1, 3, -2, 2))
        vboxes = self.assets.visual_boxes(f"zcraft_decorations:{pid}", (("facing", "north"),))
        if vboxes:
            x0 = min(b[0] for b in vboxes)
            y0 = min(b[1] for b in vboxes)
            z0 = min(b[2] for b in vboxes)
            x1 = max(b[3] for b in vboxes)
            y1 = max(b[4] for b in vboxes)
            z1 = max(b[5] for b in vboxes)
            cx, cy, cz = (x0 + x1) * 0.5, (y0 + y1) * 0.5, (z0 + z1) * 0.5
            span = max(x1 - x0, y1 - y0, z1 - z0, 0.6)
        else:
            cx, cy, cz, span = 0.5, 0.5, 0.5, 1.0

        dist = max(1.75, span * 1.85)
        el = span * 0.38
        views = [
            {"eye": (cx, cy + el, cz - dist), "target": (cx, cy, cz), "fov": 44.0, "show_hud": False},
            {"eye": (cx + dist, cy + el, cz), "target": (cx, cy, cz), "fov": 44.0, "show_hud": False},
            {"eye": (cx, cy + el, cz + dist), "target": (cx, cy, cz), "fov": 44.0, "show_hud": False},
            {"eye": (cx - dist, cy + el, cz), "target": (cx, cy, cz), "fov": 44.0, "show_hud": False},
        ]
        panels = self.render_views(mesh, views, size=panel_size, outdoor=True, ssao_strength=0.45)
        pw, ph = panel_size
        card = Image.new("RGB", (pw * 4 + 10, ph + 34), (18, 20, 24))
        draw = ImageDraw.Draw(card)
        font_b = _load_font(15, bold=True)
        font_s = _load_font(13, bold=False)
        dim_txt = f"{x1-x0:.2f}x{y1-y0:.2f}x{z1-z0:.2f}m" if vboxes else "?"
        draw.text((8, 6), f"{pid}  [{dim_txt}]  (facing=north)", font=font_b, fill=(245, 224, 160))
        side_labels = [("N", (240, 95, 95)), ("E", (240, 210, 85)), ("S", (95, 220, 120)), ("W", (95, 180, 250))]
        for i, (im, (lbl, col)) in enumerate(zip(panels, side_labels)):
            px = 2 + i * (pw + 2)
            card.paste(im, (px, 30))
            draw.rectangle((px + 4, 34, px + 34, 56), fill=(16, 18, 22))
            draw.text((px + 12, 36), lbl, font=font_b, fill=col)
        return card


# -----------------------------------------------------------------------------
# Annotation & Contact Sheet helpers
# -----------------------------------------------------------------------------

def _load_font(size: int, bold: bool = False):
    paths = (
        ["C:/Windows/Fonts/arialbd.ttf", "C:/Windows/Fonts/seguisb.ttf"]
        if bold
        else ["C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/segoeui.ttf"]
    )
    for p in paths:
        if Path(p).exists():
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def _annotate_frame(im: Image.Image, label: str, eye: tuple[float, float, float], target: tuple[float, float, float], badge: str) -> Image.Image:
    w, _h = im.size
    draw = ImageDraw.Draw(im)
    f_lbl = _load_font(15, bold=True)
    f_meta = _load_font(12, bold=False)
    draw.rectangle((0, 0, w, 28), fill=(15, 18, 22))
    badge_colors = {"BEAUTY": (64, 156, 110), "CAD": (196, 68, 68), "WHITEBOX": (108, 128, 168)}
    bc = badge_colors.get(badge, (90, 95, 105))
    draw.rectangle((6, 5, 86, 23), fill=bc)
    draw.text((12, 6), badge, font=f_meta, fill=(255, 255, 255))
    draw.text((94, 5), label, font=f_lbl, fill=(242, 228, 195))
    meta = f"eye=({eye[0]:.1f},{eye[1]:.1f},{eye[2]:.1f})"
    draw.text((max(96, w - 185), 7), meta, font=f_meta, fill=(168, 178, 190))
    return im


def make_contact_sheet(images: list[Image.Image], cols: int = 2, title: str = "") -> Image.Image:
    if not images:
        return Image.new("RGB", (640, 360), (20, 22, 26))
    w, h = images[0].size
    rows = math.ceil(len(images) / cols)
    head = 38 if title else 0
    pad = 8
    sheet = Image.new("RGB", (cols * (w + pad) + pad, head + rows * (h + pad) + pad), (12, 14, 18))
    draw = ImageDraw.Draw(sheet)
    if title:
        draw.text((12, 8), title, font=_load_font(19, bold=True), fill=(245, 218, 148))
    for i, im in enumerate(images):
        c, r = i % cols, i // cols
        sheet.paste(im, (pad + c * (w + pad), head + pad + r * (h + pad)))
    return sheet


# -----------------------------------------------------------------------------
# Automatic Player-POV Walkthrough & Cutaway Camera Generator
# -----------------------------------------------------------------------------

def auto_cameras_from_report(
    bbox: tuple[int, int, int, int, int, int],
    report: dict | None = None,
    max_views: int = 12,
) -> list[dict[str, Any]]:
    """Build unbiased Player-POV cameras from map_verify findings & walkable graph."""
    x0, x1, y0, y1, z0, z1 = bbox
    views: list[dict[str, Any]] = []
    ov = (report or {}).get("overlay_data") or {}

    # 1. Auto cameras generated by physics navigator (filtered strictly to rendered bbox!)
    for cam in ov.get("auto_cameras", []):
        ex, ey, ez = cam["eye"]
        if x0 <= ex <= x1 + 1 and y0 <= ey <= y1 + 1 and z0 <= ez <= z1 + 1:
            views.append(cam)

    # 2. Focus cameras straight onto top critical defects (so critic NEVER misses them!)
    for i, dbox in enumerate(ov.get("defect_boxes", [])[:4]):
        bx0, by0, bz0, bx1, by1, bz1 = dbox["box"]
        cx, cy, cz = (bx0 + bx1) * 0.5, (by0 + by1) * 0.5, (bz0 + bz1) * 0.5
        # Stand 3.2m back inside bbox towards center
        midx, midz = (x0 + x1) * 0.5, (z0 + z1) * 0.5
        dx, dz = midx - cx, midz - cz
        dl = math.hypot(dx, dz) or 1.0
        ex = cx + (dx / dl) * 3.0
        ez = cz + (dz / dl) * 3.0
        ey = max(by0 + 1.2, min(y1 - 1.2, cy + 0.8))
        views.append({
            "eye": (ex, ey, ez),
            "target": (cx, cy, cz),
            "fov": 75.0,
            "label": f"DEFECT #{i+1}: {dbox.get('label', dbox.get('kind', 'issue'))}",
            "cad": True,
        })

    # 3. Fallback corner eye-level views if no nav cameras
    if len(views) < 4:
        floor_y = y0 + 1
        eye_y = floor_y + 1.62
        cx, cz = (x0 + x1) * 0.5, (z0 + z1) * 0.5
        pad_x = min(2.0, (x1 - x0) * 0.15)
        pad_z = min(2.0, (z1 - z0) * 0.15)
        views.extend([
            {"eye": (x0 + pad_x, eye_y, z0 + pad_z), "target": (cx, floor_y + 1.2, cz), "fov": 82.0, "label": "NW corner (eye-level)"},
            {"eye": (x1 - pad_x, eye_y, z1 - pad_z), "target": (cx, floor_y + 1.2, cz), "fov": 82.0, "label": "SE corner (eye-level)"},
            {"eye": (x1 - pad_x, eye_y, z0 + pad_z), "target": (cx, floor_y + 1.2, cz), "fov": 82.0, "label": "NE corner (eye-level)"},
            {"eye": (x0 + pad_x, eye_y, z1 - pad_z), "target": (cx, floor_y + 1.2, cz), "fov": 82.0, "label": "SW corner (eye-level)"},
        ])

    return views[:max_views]


def render_cutaway_sheet(
    inspector: GpuInspector,
    overlay: PlanOverlay,
    bbox: tuple[int, int, int, int, int, int],
    *,
    clip_y: int | None = None,
    cad_overlay: CadOverlayData | None = None,
    whitebox: bool = False,
    title: str = "Cutaway Floorplan & Isometric",
    size: tuple[int, int] = (960, 600),
) -> Image.Image:
    """Render top-down orthographic plan + 2 opposing dollhouse cutaway angles."""
    x0, x1, y0, y1, z0, z1 = bbox
    cy_clip = clip_y if clip_y is not None else (y1 - 1)
    mesh = build_gpu_mesh(overlay, inspector.assets, bbox, max_y_clip=cy_clip, whitebox=whitebox)

    cx, cz = (x0 + x1 + 1) * 0.5, (z0 + z1 + 1) * 0.5
    span_x = max(4.0, x1 - x0 + 1)
    span_z = max(4.0, z1 - z0 + 1)
    span = max(span_x, span_z)
    floor_y = y0 + 1.0

    views = [
        {
            "eye": (cx, cy_clip + span * 1.4, cz + 0.01),
            "target": (cx, floor_y, cz),
            "ortho": True,
            "ortho_half_height": span_z * 0.56 + 1.0,
            "up": (0.0, 0.0, -1.0),
            "label": f"Top-Down Ortho Plan (clip Y<={cy_clip})",
            "cad": False,
        },
        {
            "eye": (cx, cy_clip + span * 1.4, cz + 0.01),
            "target": (cx, floor_y, cz),
            "ortho": True,
            "ortho_half_height": span_z * 0.56 + 1.0,
            "up": (0.0, 0.0, -1.0),
            "label": f"Top-Down CAD Diagnostic (clip Y<={cy_clip})",
            "cad": cad_overlay is not None,
        },
        {
            "eye": (x1 + span * 0.35, cy_clip + span * 0.72, z1 + span * 0.35),
            "target": (cx, floor_y + 1.0, cz),
            "fov": 52.0,
            "label": f"Dollhouse SE->NW (clip Y<={cy_clip})",
            "cad": False,
        },
        {
            "eye": (x0 - span * 0.35, cy_clip + span * 0.72, z0 - span * 0.35),
            "target": (cx, floor_y + 1.0, cz),
            "fov": 52.0,
            "label": f"Dollhouse NW->SE (clip Y<={cy_clip})",
            "cad": cad_overlay is not None,
        },
    ]
    imgs = inspector.render_views(mesh, views, size=size, whitebox=whitebox, cad_overlay=cad_overlay)
    return make_contact_sheet(imgs, cols=2, title=title)


def render_beauty_vs_cad_pair(
    inspector: GpuInspector,
    overlay: PlanOverlay,
    bbox: tuple[int, int, int, int, int, int],
    cameras: list[dict[str, Any]],
    cad_overlay: CadOverlayData,
    *,
    title: str = "Beauty vs CAD Diagnostic",
    size: tuple[int, int] = (720, 440),
    clip_y: int | None = None,
) -> Image.Image:
    mesh = build_gpu_mesh(overlay, inspector.assets, bbox, max_y_clip=clip_y)
    paired_views = []
    for c in cameras:
        b_cam = {**c, "cad": False}
        d_cam = {**c, "cad": True}
        paired_views.append(b_cam)
        paired_views.append(d_cam)
    imgs = inspector.render_views(mesh, paired_views, size=size, cad_overlay=cad_overlay)
    return make_contact_sheet(imgs, cols=2, title=title)


# -----------------------------------------------------------------------------
# CLI Entry Point (for AI Builder, Independent Critic & Calibration)
# -----------------------------------------------------------------------------

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--mode", choices=["camera", "cutaway", "section", "walkthrough", "cad", "calibrate-props"], required=True)
    p.add_argument("--bbox", nargs=6, type=int, metavar=("X0", "X1", "Y0", "Y1", "Z0", "Z1"))
    p.add_argument("--eye", nargs=3, type=float)
    p.add_argument("--target", nargs=3, type=float)
    p.add_argument("--fov", type=float, default=80.0)
    p.add_argument("--clip-y", type=int, default=None)
    p.add_argument("--slice-x", nargs=2, type=int, default=None)
    p.add_argument("--slice-z", nargs=2, type=int, default=None)
    p.add_argument("--whitebox", action="store_true")
    p.add_argument("--outdoor", action="store_true")
    p.add_argument("--verify-json", type=Path, default=None, help="Optional map_verify JSON for CAD overlays & auto cameras")
    p.add_argument("--cameras-json", type=Path, default=None, help="Optional JSON list of {eye, target, fov, label, cad, whitebox}")
    p.add_argument("--props", type=str, default="", help="Comma-separated ZCraft prop IDs for calibrate-props mode")
    p.add_argument("--width", type=int, default=960)
    p.add_argument("--height", type=int, default=540)
    p.add_argument("--cols", type=int, default=2)
    p.add_argument("--title", type=str, default="")
    p.add_argument("--out", type=Path, required=True)
    args = p.parse_args()

    t_start = time.perf_counter()
    with AssetLibrary(tex_res=256) as assets, GpuInspector(assets, tex_res=256) as insp:
        if args.mode == "calibrate-props":
            ids = [s.strip() for s in args.props.split(",") if s.strip()]
            cards = [insp.render_prop_calibration_card(pid) for pid in ids]
            sheet = make_contact_sheet(cards, cols=1, title=args.title or f"ZCraft 4-Side Calibration ({len(ids)} props)")
            args.out.parent.mkdir(parents=True, exist_ok=True)
            sheet.save(args.out)
            print(f"Saved calibration sheet {args.out} ({sheet.size[0]}x{sheet.size[1]}) in {(time.perf_counter()-t_start)*1000:.0f} ms")
            return

        assert args.bbox, "--bbox X0 X1 Y0 Y1 Z0 Z1 is required"
        bbox = tuple(args.bbox)
        view = WorldView(args.world)
        overlay = PlanOverlay(view=view)

        report = json.loads(args.verify_json.read_text(encoding="utf-8")) if args.verify_json else None
        cad = CadOverlayData.from_verify_report(report) if report else None

        if args.mode == "cutaway":
            sheet = render_cutaway_sheet(
                insp, overlay, bbox,
                clip_y=args.clip_y,
                cad_overlay=cad,
                whitebox=args.whitebox,
                title=args.title or f"Cutaway {bbox}",
                size=(args.width, args.height),
            )
            args.out.parent.mkdir(parents=True, exist_ok=True)
            sheet.save(args.out)
            print(f"Saved cutaway {args.out} ({sheet.size[0]}x{sheet.size[1]}) in {(time.perf_counter()-t_start)*1000:.0f} ms")
            return

        mesh = build_gpu_mesh(
            overlay, assets, bbox,
            max_y_clip=args.clip_y,
            slice_x=tuple(args.slice_x) if args.slice_x else None,
            slice_z=tuple(args.slice_z) if args.slice_z else None,
            whitebox=args.whitebox,
        )

        if args.mode == "camera":
            if args.cameras_json:
                cams = json.loads(args.cameras_json.read_text(encoding="utf-8"))
            else:
                assert args.eye and args.target, "--eye and --target required in camera mode"
                cams = [{"eye": args.eye, "target": args.target, "fov": args.fov, "label": args.title or "Custom Camera"}]
            imgs = insp.render_views(mesh, cams, size=(args.width, args.height), whitebox=args.whitebox, cad_overlay=cad, outdoor=args.outdoor)
            out_im = imgs[0] if len(imgs) == 1 else make_contact_sheet(imgs, cols=args.cols, title=args.title)
        elif args.mode == "section":
            x0, x1, y0, y1, z0, z1 = mesh.bounds
            cx, cy, cz = (x0 + x1 + 1) * 0.5, (y0 + y1 + 1) * 0.5, (z0 + z1 + 1) * 0.5
            span = max(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1)
            if args.slice_x:
                cams = [
                    {"eye": (x1 + span * 0.9, cy, cz), "target": (cx, cy, cz), "fov": 50.0, "label": f"X-Section [{x0}..{x1}] from East"},
                    {"eye": (x0 - span * 0.9, cy, cz), "target": (cx, cy, cz), "fov": 50.0, "label": f"X-Section [{x0}..{x1}] from West"},
                ]
            else:
                cams = [
                    {"eye": (cx, cy, z1 + span * 0.9), "target": (cx, cy, cz), "fov": 50.0, "label": f"Z-Section [{z0}..{z1}] from South"},
                    {"eye": (cx, cy, z0 - span * 0.9), "target": (cx, cy, cz), "fov": 50.0, "label": f"Z-Section [{z0}..{z1}] from North"},
                ]
            imgs = insp.render_views(mesh, cams, size=(args.width, args.height), whitebox=args.whitebox, cad_overlay=cad, outdoor=args.outdoor)
            out_im = make_contact_sheet(imgs, cols=2, title=args.title or f"Vertical Cross-Section {mesh.bounds}")
        elif args.mode == "walkthrough":
            cams = auto_cameras_from_report(bbox, report, max_views=8)
            imgs = insp.render_views(mesh, cams, size=(args.width, args.height), whitebox=args.whitebox, cad_overlay=cad, outdoor=args.outdoor)
            out_im = make_contact_sheet(imgs, cols=args.cols, title=args.title or f"Auto Player-POV Walkthrough {bbox}")
        else:  # cad
            cams = json.loads(args.cameras_json.read_text(encoding="utf-8")) if args.cameras_json else auto_cameras_from_report(bbox, report, max_views=4)
            out_im = render_beauty_vs_cad_pair(insp, overlay, bbox, cams, cad or CadOverlayData(), title=args.title or "Beauty vs CAD", size=(args.width, args.height), clip_y=args.clip_y)

        args.out.parent.mkdir(parents=True, exist_ok=True)
        out_im.save(args.out)
        print(
            f"Saved {args.out} ({out_im.size[0]}x{out_im.size[1]}, verts={len(mesh.vertices)}, "
            f"textures={len(mesh.tex_ids)}, lights={len(mesh.lights)}, mesh={mesh.build_ms:.0f}ms, "
            f"total={(time.perf_counter()-t_start)*1000:.0f}ms)"
        )


if __name__ == "__main__":
    main()
