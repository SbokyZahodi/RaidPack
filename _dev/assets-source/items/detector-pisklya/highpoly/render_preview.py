"""Offline studio renders of the high-poly Pisklya export.

The renderer reads the actual OBJ/MTL/textures that would be shipped, so the
preview is not a separate artist mock-up.  No Minecraft or OpenGL is started.

Run from the project root:

    py -3 _dev/assets-source/items/detector-pisklya/highpoly/render_preview.py
"""

from __future__ import annotations

import argparse
import json
import math
import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
TEX = OUT / "textures"
PREVIEW = HERE / "preview"
MODEL_ID = "detector_pisklya_hi"
ROOT = HERE.parents[4]
LEGACY_JSON = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/models/item/detector_pisklya_body.json"
LEGACY_TEX = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/detector_pisklya.png"

SUPER = 2
MARGIN = 0.085
TAU = math.tau

MAT_PROPS = {
    "shell": (0.13, 14.0, 0.0),
    "shell_dark": (0.10, 12.0, 0.0),
    "rubber": (0.05, 8.0, 0.0),
    "steel": (0.30, 28.0, 0.01),
    "steel_dark": (0.20, 20.0, 0.0),
    "gunmetal": (0.14, 16.0, 0.0),
    "brass": (0.28, 24.0, 0.01),
    "lens": (0.85, 110.0, 0.30),
    "dark": (0.08, 10.0, 0.0),
    "details": (0.05, 8.0, 0.0),
}

LIGHTS = [
    (np.array([-0.45, 0.78, 0.55]), np.array([1.00, 0.94, 0.82]), 0.95),
    (np.array([0.70, 0.20, -0.55]), np.array([0.38, 0.48, 0.62]), 0.38),
    (np.array([0.10, 0.35, -0.92]), np.array([0.55, 0.66, 0.78]), 0.26),
]


def _font(size, bold=True):
    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    names = ("segoeuib.ttf", "arialbd.ttf", "tahomabd.ttf") if bold else (
        "segoeui.ttf", "arial.ttf", "tahoma.ttf")
    for name in names:
        path = fonts / name
        if path.exists():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def _mix(a, b, t):
    a = np.asarray(a, dtype=np.float64)
    b = np.asarray(b, dtype=np.float64)
    t = np.asarray(t, dtype=np.float64)
    if t.ndim == 2:
        t = t[..., None]
    return a + (b - a) * t


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    n = np.linalg.norm(v)
    return v / n if n > 1e-12 else v


# ---------------------------------------------------------------------------
# asset loading
# ---------------------------------------------------------------------------


class RenderFace:
    __slots__ = ("part", "material", "points", "uvs", "normals", "colors", "texture")


class RenderMesh:
    def __init__(self):
        self.faces: list[RenderFace] = []
        self.bounds_min = None
        self.bounds_max = None

    def finish(self):
        pts = np.concatenate([f.points for f in self.faces], axis=0)
        self.bounds_min = pts.min(axis=0)
        self.bounds_max = pts.max(axis=0)


def load_obj(path: Path, mtl_path: Path) -> RenderMesh:
    # material -> texture path
    mtl_textures = {}
    current = None
    for line in mtl_path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "newmtl":
            current = " ".join(bits[1:])
        elif bits[0] == "map_Kd" and current:
            mtl_textures[current] = bits[-1]

    textures = {}
    for name, loc in mtl_textures.items():
        stem = loc.split("/")[-1]
        image = Image.open(TEX / (stem + ".png")).convert("RGB")
        textures[name] = np.asarray(image, dtype=np.float64) / 255.0

    positions, uvs, normals, colors = [], [], [], []
    mesh = RenderMesh()
    current_mat = None
    part = "body"
    for line in path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        tag = bits[0]
        if tag == "v":
            positions.append([float(v) for v in bits[1:4]])
        elif tag == "vt":
            uvs.append([float(v) for v in bits[1:3]])
        elif tag == "vn":
            normals.append([float(v) for v in bits[1:4]])
        elif tag == "vc":
            colors.append([float(v) for v in bits[1:4]])
        elif tag == "o":
            part = " ".join(bits[1:])
        elif tag == "usemtl":
            current_mat = " ".join(bits[1:])
        elif tag == "f":
            idx = []
            for token in bits[1:]:
                parts = token.split("/")
                vi = int(parts[0]) - 1
                ti = int(parts[1]) - 1 if len(parts) > 1 and parts[1] else vi
                ni = int(parts[2]) - 1 if len(parts) > 2 and parts[2] else vi
                ci = int(parts[3]) - 1 if len(parts) > 3 and parts[3] else vi
                idx.append((vi, ti, ni, ci))
            face = RenderFace()
            face.part = part
            face.material = current_mat
            face.points = np.array([positions[i[0]] for i in idx], dtype=np.float64) * 16.0
            face.uvs = np.array([uvs[i[1]] for i in idx], dtype=np.float64)
            face.normals = np.array([normals[i[2]] for i in idx], dtype=np.float64)
            face.colors = np.array([colors[i[3]] for i in idx], dtype=np.float64)
            face.texture = textures[current_mat]
            mesh.faces.append(face)
    mesh.finish()
    return mesh


def load_legacy(path: Path, texture_path: Path) -> RenderMesh:
    data = json.loads(path.read_text(encoding="utf-8"))
    texture = np.asarray(Image.open(texture_path).convert("RGB"), dtype=np.float64) / 255.0
    mesh = RenderMesh()
    face_order = {
        "north": ((0, 1, 0), (1, 1, 0), (1, 0, 0), (0, 0, 0)),
        "south": ((1, 1, 1), (0, 1, 1), (0, 0, 1), (1, 0, 1)),
        "west": ((0, 1, 1), (0, 1, 0), (0, 0, 0), (0, 0, 1)),
        "east": ((1, 1, 0), (1, 1, 1), (1, 0, 1), (1, 0, 0)),
        "up": ((0, 1, 1), (1, 1, 1), (1, 1, 0), (0, 1, 0)),
        "down": ((0, 0, 0), (1, 0, 0), (1, 0, 1), (0, 0, 1)),
    }
    normals_by_side = {
        "north": np.array([0.0, 0.0, -1.0]), "south": np.array([0.0, 0.0, 1.0]),
        "west": np.array([-1.0, 0.0, 0.0]), "east": np.array([1.0, 0.0, 0.0]),
        "up": np.array([0.0, 1.0, 0.0]), "down": np.array([0.0, -1.0, 0.0]),
    }
    for element in data["elements"]:
        x, y, z = element["from"]
        X, Y, Z = element["to"]
        corners = np.array([
            [x, y, z], [X, y, z], [x, Y, z], [X, Y, z],
            [x, y, Z], [X, y, Z], [x, Y, Z], [X, Y, Z],
        ], dtype=np.float64)
        for side, order in face_order.items():
            face_data = element["faces"].get(side)
            if not face_data:
                continue
            ids = [ix + iy * 2 + iz * 4 for ix, iy, iz in order]
            u0, v0, u1, v1 = face_data["uv"]
            face = RenderFace()
            face.part = element.get("name", "part")
            face.material = "legacy"
            face.points = corners[ids]
            face.uvs = np.array([[u0 / 16.0, 1.0 - v0 / 16.0],
                                 [u1 / 16.0, 1.0 - v0 / 16.0],
                                 [u1 / 16.0, 1.0 - v1 / 16.0],
                                 [u0 / 16.0, 1.0 - v1 / 16.0]])
            face.normals = np.array([normals_by_side[side]] * 4)
            face.colors = np.ones((4, 3))
            face.texture = texture
            mesh.faces.append(face)
    mesh.finish()
    return mesh


# ---------------------------------------------------------------------------
# rasterizer
# ---------------------------------------------------------------------------


def camera_basis(azimuth, elevation):
    az, el = math.radians(azimuth), math.radians(elevation)
    camera = np.array([math.sin(az) * math.cos(el), math.sin(el),
                       math.cos(az) * math.cos(el)])
    camera = norm(camera)
    right = norm(np.cross([0.0, 1.0, 0.0], camera))
    up = np.cross(camera, right)
    return camera, np.stack([right, -up, camera])


def sample_texture(texture, u, v):
    th, tw = texture.shape[:2]
    x = np.clip(u, 0.0, 1.0) * (tw - 1)
    y = np.clip(1.0 - v, 0.0, 1.0) * (th - 1)
    x0 = np.floor(x).astype(np.int32)
    y0 = np.floor(y).astype(np.int32)
    x1 = np.minimum(x0 + 1, tw - 1)
    y1 = np.minimum(y0 + 1, th - 1)
    fx = (x - x0)[..., None]
    fy = (y - y0)[..., None]
    top = texture[y0, x0] * (1 - fx) + texture[y0, x1] * fx
    bottom = texture[y1, x0] * (1 - fx) + texture[y1, x1] * fx
    return top * (1 - fy) + bottom * fy


def render_view(mesh: RenderMesh, width, height, azimuth, elevation,
                focus=(8.0, 7.5, 7.5), distance=38.0, lit=False,
                background=True, shadow=True, frame=None, zoom=1.0):
    W, H = width * SUPER, height * SUPER
    camera, basis = camera_basis(azimuth, elevation)
    focus = np.asarray(focus, dtype=np.float64)

    def project(points):
        rel = points - focus
        x = rel @ basis[0]
        y = rel @ basis[1]
        z = rel @ basis[2]
        w = np.maximum(distance - z, 1e-4)
        return x / w, y / w, w

    # fit the projected bounds
    all_points = np.concatenate([f.points for f in mesh.faces], axis=0)
    px, py, _ = project(all_points)
    x0, x1 = px.min(), px.max()
    y0, y1 = py.min(), py.max()
    scale = min(W * (1 - 2 * MARGIN) / max(x1 - x0, 1e-6),
                H * (1 - 2 * MARGIN) / max(y1 - y0, 1e-6)) * zoom
    if zoom > 1.0:
        fx, fy, _ = project(focus[None, :])
        cx = W * 0.5 - float(fx[0]) * scale
        cy = H * 0.5 - float(fy[0]) * scale
    else:
        cx = W * 0.5 - (x0 + x1) * 0.5 * scale
        cy = H * 0.5 - (y0 + y1) * 0.5 * scale

    frame_buffer = np.zeros((H, W, 3), dtype=np.float64)
    alpha = np.zeros((H, W), dtype=np.float64)
    depth = np.full((H, W), np.inf, dtype=np.float64)

    for face in mesh.faces:
        n_avg = norm(face.normals.mean(axis=0))
        if float(np.dot(n_avg, camera)) <= 1e-5:
            continue
        sx, sy, sw = project(face.points)
        screen = np.stack([cx + sx * scale, cy + sy * scale], axis=1)
        uv = face.uvs
        col = face.colors
        nrm = face.normals
        props = MAT_PROPS.get(face.material, MAT_PROPS["details"])
        spec_power, shininess, emissive = props
        if face.material == "legacy":
            spec_power, shininess, emissive = 0.12, 14.0, 0.0
        tex = face.texture

        triangles = [(0, 1, 2)] if len(face.points) == 3 else [(0, 1, 2), (0, 2, 3)]
        for ids in triangles:
            tri = screen[list(ids)]
            tw = sw[list(ids)]
            tz = depth  # local alias
            xmin = max(0, int(math.floor(tri[:, 0].min())))
            xmax = min(W - 1, int(math.ceil(tri[:, 0].max())))
            ymin = max(0, int(math.floor(tri[:, 1].min())))
            ymax = min(H - 1, int(math.ceil(tri[:, 1].max())))
            if xmax < xmin or ymax < ymin:
                continue
            a, b, c = tri
            denom = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(denom) < 1e-9:
                continue
            xx, yy = np.meshgrid(np.arange(xmin, xmax + 1) + 0.5,
                                 np.arange(ymin, ymax + 1) + 0.5)
            wa = ((b[1] - c[1]) * (xx - c[0]) + (c[0] - b[0]) * (yy - c[1])) / denom
            wb = ((c[1] - a[1]) * (xx - c[0]) + (a[0] - c[0]) * (yy - c[1])) / denom
            wc = 1.0 - wa - wb
            inside = (wa >= -0.01) & (wb >= -0.01) & (wc >= -0.01)
            if not inside.any():
                continue
            iw = wa / tw[0] + wb / tw[1] + wc / tw[2]
            wdepth = 1.0 / np.maximum(iw, 1e-9)
            region = depth[ymin:ymax + 1, xmin:xmax + 1]
            mask = inside & (wdepth <= region + 1e-6)
            if not mask.any():
                continue

            # perspective-correct UV, normal, vertex colour
            u = (wa * uv[ids[0], 0] / tw[0] + wb * uv[ids[1], 0] / tw[1] +
                 wc * uv[ids[2], 0] / tw[2]) / iw
            v = (wa * uv[ids[0], 1] / tw[0] + wb * uv[ids[1], 1] / tw[1] +
                 wc * uv[ids[2], 1] / tw[2]) / iw
            nn = (wa[:, :, None] * nrm[ids[0]] / tw[0] +
                  wb[:, :, None] * nrm[ids[1]] / tw[1] +
                  wc[:, :, None] * nrm[ids[2]] / tw[2]) / iw[:, :, None]
            cc = (wa[:, :, None] * col[ids[0]] / tw[0] +
                  wb[:, :, None] * col[ids[1]] / tw[1] +
                  wc[:, :, None] * col[ids[2]] / tw[2]) / iw[:, :, None]
            nn = nn / np.maximum(np.linalg.norm(nn, axis=2, keepdims=True), 1e-9)

            albedo = sample_texture(tex, u, v) * np.clip(cc, 0, 1)
            albedo = np.clip(albedo, 0.0, 1.0) ** 2.2
            shade = 0.30 + 0.06 * nn[..., 1]
            spec = np.zeros_like(shade)
            for direction, colour, weight in LIGHTS:
                diff = np.maximum(0.0, nn @ direction)
                shade += diff * weight
                half = norm(direction + camera)
                spec += (np.maximum(0.0, nn @ half) ** shininess) * weight * spec_power
            fresnel = (1.0 - np.maximum(0.0, nn @ camera)) ** 4 * 0.06
            pixels = albedo * shade[..., None]
            pixels += spec[..., None] * np.array([1.0, 0.94, 0.82]) * 0.55
            pixels += fresnel[..., None] * np.array([0.35, 0.45, 0.55])
            if face.material == "lens" and lit:
                pixels += albedo * 0.30
            # ACES tone map + gamma
            pixels = np.clip(pixels, 0.0, None)
            pixels = (pixels * (2.51 * pixels + 0.03)) / (pixels * (2.43 * pixels + 0.59) + 0.14)
            pixels = np.clip(pixels, 0.0, 1.0) ** (1.0 / 2.2)
            frame_buffer[ymin:ymax + 1, xmin:xmax + 1][mask] = pixels[mask]
            alpha[ymin:ymax + 1, xmin:xmax + 1][mask] = 1.0
            region[mask] = wdepth[mask]

    rgba = np.dstack([np.clip(frame_buffer, 0, 1) * 255, alpha * 255]).astype(np.uint8)
    model = Image.fromarray(rgba, mode="RGBA")
    if frame is not None:
        # optional crop window in final-image coordinates, used for close-ups
        x0, y0, x1, y1 = [int(v * SUPER) for v in frame]
        model = model.crop((x0, y0, x1, y1))
        W, H = model.width, model.height
    if not background:
        return model
    bg = studio_background(W, H)
    if shadow:
        shadow_layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        sd = ImageDraw.Draw(shadow_layer)
        sw, sh = W * 0.48, H * 0.035
        cx, cy = W * 0.50, H * 0.865
        sd.ellipse((cx - sw / 2, cy - sh / 2, cx + sw / 2, cy + sh / 2),
                   fill=(0, 0, 0, 110))
        shadow_layer = shadow_layer.filter(ImageFilter.GaussianBlur(W * 0.016))
        bg = Image.alpha_composite(bg, shadow_layer)
    result = Image.alpha_composite(bg, model)
    return result.convert("RGB").resize((width, height), Image.Resampling.LANCZOS)


def studio_background(width, height):
    yy, xx = np.mgrid[0:height, 0:width]
    t = (yy / max(height - 1, 1))[:, :, None]
    pixels = _mix((25, 29, 30), (9, 12, 13), t ** 0.78)
    cx, cy = width * 0.52, height * 0.38
    glow = np.exp(-(((xx - cx) / (width * 0.55)) ** 2 +
                    ((yy - cy) / (height * 0.50)) ** 2) * 1.7)
    pixels += glow[..., None] * np.array([13.0, 11.0, 7.0])
    vx = (xx - width / 2) / (width * 0.62)
    vy = (yy - height / 2) / (height * 0.62)
    vignette = np.clip(1.0 - 0.46 * (vx * vx + vy * vy), 0.42, 1.0)
    pixels *= vignette[..., None]
    rng = np.random.default_rng(7401)
    pixels += rng.normal(0.0, 1.3, (height, width, 1))
    return Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), mode="RGB").convert("RGBA")


# ---------------------------------------------------------------------------
# sheets
# ---------------------------------------------------------------------------


def add_header(sheet, title, subtitle, note):
    draw = ImageDraw.Draw(sheet)
    draw.text((44, 28), title, font=_font(44), fill=(226, 222, 206))
    draw.text((46, 82), subtitle, font=_font(21, bold=False), fill=(153, 159, 150))
    draw.text((sheet.width - 44, 36), note, font=_font(18, bold=False),
              fill=(134, 140, 132), anchor="ra")
    draw.line((44, 118, sheet.width - 44, 118), fill=(62, 68, 64), width=1)


def add_panel_label(image, label, index):
    draw = ImageDraw.Draw(image)
    draw.text((28, 22), f"{index:02d}", font=_font(18, bold=False), fill=(123, 130, 121))
    draw.text((28, 46), label, font=_font(24), fill=(212, 209, 194))
    draw.line((28, 82, 106, 82), fill=(154, 119, 64), width=2)


def hero_sheet(mesh: RenderMesh, lit_mesh: RenderMesh, preview_dir: Path = PREVIEW):
    panel_w, panel_h = 720, 1000
    gap, header, footer = 30, 122, 44
    width = panel_w * 3 + gap * 4
    height = header + panel_h + footer + gap
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    add_header(sheet, "ПИСКЛЯ П-01",
               "эргономичный полевой детектор · Project Y",
               "ПРЕДПРОСМОТР ДО ИНТЕГРАЦИИ")
    views = [
        (lit_mesh, 18, 16, "ВИД СПЕРЕДИ (СИГНАЛ)", 1, 34.0, (8.1, 7.6, 7.7), True),
        (mesh, 164, 12, "ЗАДНЯЯ ПАНЕЛЬ", 2, 34.0, (8.1, 7.6, 7.7), False),
        (mesh, 76, 10, "ПРОФИЛЬ", 3, 34.0, (8.1, 7.6, 7.7), False),
    ]
    for index, (model, az, el, label, number, dist, focus, lit) in enumerate(views):
        panel = render_view(model, panel_w, panel_h, az, el, focus=focus,
                            distance=dist, lit=lit)
        add_panel_label(panel, label, number)
        sheet.paste(panel, (gap + index * (panel_w + gap), header))
    draw = ImageDraw.Draw(sheet)
    draw.text((44, height - 32),
              "Геометрия, UV и материалы: _dev/assets-source/items/detector-pisklya/highpoly",
              font=_font(16, bold=False), fill=(108, 115, 107))
    draw.text((width - 44, height - 32),
              f"{sum(2 if len(f.points) == 4 else 1 for f in mesh.faces):,} треугольников · 9 материалов · собственные текстуры".replace(",", " "),
              font=_font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = preview_dir / "detector-pisklya-hi-preview.png"
    sheet.save(out)
    print("hero:", out)


def detail_sheet(mesh: RenderMesh, lit_mesh: RenderMesh, preview_dir: Path = PREVIEW):
    panel_w, panel_h = 820, 760
    gap, header, footer = 30, 122, 44
    icon_strip_h = 220
    width = panel_w * 2 + gap * 3
    height = header + panel_h * 2 + icon_strip_h + footer + gap * 2
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    add_header(sheet, "ПИСКЛЯ П-01 · ДЕТАЛИ",
               "козырёк лампы, динамик, откидная антенна и хват",
               "МАСШТАБ 1:1 НА ЭКРАНЕ НЕ ГАРАНТИРУЕТСЯ")

    closeups = [
        (lit_mesh, 8.0, 9.2, 8.2, 16, 16, "ЛАМПА И ЗАЩИТНЫЙ КОЗЫРЁК (СИГНАЛ)", 1, True, 2.35),
        (mesh, 8.0, 8.2, 8.4, -14, 12, "ДИНАМИК, КОЛЁСИКО И ЛАМПА (ВЫКЛ.)", 2, False, 2.25),
        (mesh, 10.2, 10.6, 6.9, 28, 14, "ОТКИДНАЯ АНТЕННА И ШАРНИР", 3, False, 2.15),
        (mesh, 8.0, 4.6, 7.6, 156, 10, "ХВАТ И БАТАРЕЙНЫЙ ОТСЕК", 4, False, 2.25),
    ]
    for index, (model, fx, fy, fz, az, el, label, number, lit, zoom) in enumerate(closeups):
        panel = render_view(model, panel_w, panel_h, az, el,
                            focus=(fx, fy, fz), distance=24.0, lit=lit,
                            shadow=False, zoom=zoom)
        add_panel_label(panel, label, number)
        x = gap + (index % 2) * (panel_w + gap)
        y = header + (index // 2) * (panel_h + gap)
        sheet.paste(panel, (x, y))

    strip_y = header + panel_h * 2 + gap
    draw = ImageDraw.Draw(sheet)
    draw.text((gap, strip_y + 2), "ЧИТАЕМОСТЬ В ИНВЕНТАРЕ",
              font=_font(20), fill=(212, 209, 194))
    icon = render_view(lit_mesh, 512, 512, 24, 14, focus=(8.1, 7.6, 7.7),
                       distance=34.0, background=False, lit=True)
    bbox = icon.getbbox()
    icon = icon.crop(bbox)
    icon.thumbnail((190, 190), Image.Resampling.LANCZOS)
    sizes = (128, 96, 64, 48, 32)
    start_x = gap + 22
    for index, size in enumerate(sizes):
        tile = Image.new("RGB", (196, 170), (19, 23, 24))
        td = ImageDraw.Draw(tile)
        td.rectangle((0, 0, 195, 169), outline=(44, 51, 48), width=1)
        small = icon.copy()
        small.thumbnail((size, size), Image.Resampling.LANCZOS)
        tile.paste(small, ((196 - small.width) // 2, (150 - small.height) // 2),
                   small if small.mode == "RGBA" else None)
        td.text((10, 148), f"{size}px", font=_font(14, bold=False),
                fill=(130, 136, 128))
        sheet.paste(tile, (start_x + index * 206, strip_y + 36))
    draw.text((width - 44, height - 30),
              "Рендер выполнен по фактическому OBJ/MTL/PNG, без запуска игры",
              font=_font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = preview_dir / "detector-pisklya-hi-detail.png"
    sheet.save(out)
    print("detail:", out)


def compare_sheet(old: RenderMesh, new: RenderMesh, preview_dir: Path = PREVIEW):
    panel_w, panel_h = 860, 1020
    gap, header, footer = 30, 122, 50
    width = panel_w * 2 + gap * 3
    height = header + panel_h + footer + gap
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    add_header(sheet, "ПИСКЛЯ П-01 · БЫЛО / СТАЛО",
               "одна и та же поза, свет и камера",
               "СРАВНЕНИЕ ДО ИНТЕГРАЦИИ")
    for index, (model, label, number, lit) in enumerate((
            (old, "ПРЕЖНЯЯ КУБИЧЕСКАЯ МОДЕЛЬ", 1, False),
            (new, "НОВАЯ ЭРГОНОМИЧНАЯ МОДЕЛЬ", 2, True))):
        panel = render_view(model, panel_w, panel_h, 18, 14,
                            focus=(8.0, 7.6, 7.5), distance=34.0, lit=lit)
        add_panel_label(panel, label, number)
        sheet.paste(panel, (gap + index * (panel_w + gap), header))
    draw = ImageDraw.Draw(sheet)
    draw.text((44, height - 34),
              "Слева — текущая игровая геометрия; справа — новый эргономичный OBJ",
              font=_font(16, bold=False), fill=(108, 115, 107))
    draw.text((width - 44, height - 34),
              f"{sum(2 if len(f.points) == 4 else 1 for f in new.faces):,} треугольников · плавные нормали · запечённое AO".replace(",", " "),
              font=_font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = preview_dir / "detector-pisklya-hi-compare.png"
    sheet.save(out)
    print("compare:", out)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out-dir", type=Path, default=PREVIEW)
    args = parser.parse_args()
    out_dir = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)
    mesh = load_obj(OUT / f"{MODEL_ID}.obj", OUT / f"{MODEL_ID}.mtl")
    lit_mesh = load_obj(OUT / f"{MODEL_ID}.obj", OUT / f"{MODEL_ID}_contact.mtl")
    print("loaded:", len(mesh.faces), "faces")
    hero_sheet(mesh, lit_mesh, out_dir)
    detail_sheet(mesh, lit_mesh, out_dir)
    if LEGACY_JSON.exists() and LEGACY_TEX.exists():
        old = load_legacy(LEGACY_JSON, LEGACY_TEX)
        compare_sheet(old, lit_mesh, out_dir)


if __name__ == "__main__":
    main()
