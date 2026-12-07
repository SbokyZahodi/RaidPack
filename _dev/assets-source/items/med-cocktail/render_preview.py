"""Offline studio preview and 128x128 inventory icon generator for Med Cocktail MK-4B.

Reads the real exported OBJ/MTL/PNG assets from out/.
"""

from __future__ import annotations

import json
import math
import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
TEX = OUT / "textures"
PREVIEW = HERE / "preview"
ROOT = HERE.parents[3]

SUPER = 2
TAU = math.tau

MAT_PROPS = {
    "shell": (0.14, 16.0),
    "shell_dark": (0.12, 14.0),
    "rubber": (0.06, 8.0),
    "steel": (0.42, 42.0),
    "steel_dark": (0.28, 26.0),
    "brass": (0.36, 30.0),
    "dark": (0.05, 8.0),
    "glass": (0.65, 80.0),
    "fluid": (0.48, 56.0),
    "accent": (0.18, 18.0),
    "details": (0.08, 10.0),
}

LIGHTS = [
    (np.array([-0.40, 0.78, 0.52]), np.array([1.00, 0.96, 0.90]), 0.98),
    (np.array([0.65, 0.25, -0.58]), np.array([0.45, 0.56, 0.70]), 0.42),
    (np.array([0.15, -0.45, 0.85]), np.array([0.48, 0.52, 0.58]), 0.28),
]


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    n = np.linalg.norm(v)
    return v / n if n > 1e-12 else v


def _font(size, bold=True):
    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    names = ("segoeuib.ttf", "arialbd.ttf") if bold else ("segoeui.ttf", "arial.ttf")
    for name in names:
        p = fonts / name
        if p.exists():
            return ImageFont.truetype(str(p), size)
    return ImageFont.load_default()


class RenderFace:
    __slots__ = ("part", "material", "points", "uvs", "normals", "colors", "texture")


class RenderMesh:
    def __init__(self):
        self.faces: list[RenderFace] = []


def load_obj(path: Path, mtl_path: Path) -> RenderMesh:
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
                ti = int(parts[1]) - 1
                ni = int(parts[2]) - 1
                ci = int(parts[3]) - 1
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
    return mesh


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


def rotate_points(pts, rx_deg, ry_deg, rz_deg, center=(8.0, 8.0, 8.0)):
    p = pts - np.asarray(center, dtype=np.float64)
    rx, ry, rz = map(math.radians, (rx_deg, ry_deg, rz_deg))
    mx = np.array([[1, 0, 0], [0, math.cos(rx), -math.sin(rx)], [0, math.sin(rx), math.cos(rx)]])
    my = np.array([[math.cos(ry), 0, math.sin(ry)], [0, 1, 0], [-math.sin(ry), 0, math.cos(ry)]])
    mz = np.array([[math.cos(rz), -math.sin(rz), 0], [math.sin(rz), math.cos(rz), 0], [0, 0, 1]])
    return (p @ (mz @ my @ mx).T) + np.asarray(center, dtype=np.float64)


def render_mesh(mesh: RenderMesh, width, height, azimuth, elevation, roll=0.0,
                focus=(8.0, 8.0, 8.0), distance=38.0, margin=0.08, zoom=1.0,
                supersample=SUPER, bg_color=(20, 22, 24), transparent=False):
    W, H = width * supersample, height * supersample
    az, el = math.radians(azimuth), math.radians(elevation)
    camera = norm(np.array([math.sin(az) * math.cos(el), math.sin(el), math.cos(az) * math.cos(el)]))
    right = norm(np.cross([0.0, 1.0, 0.0], camera))
    up = np.cross(camera, right)
    if abs(roll) > 1e-6:
        rr = math.radians(roll)
        right2 = right * math.cos(rr) + up * math.sin(rr)
        up2 = -right * math.sin(rr) + up * math.cos(rr)
        right, up = right2, up2
    basis = np.stack([right, -up, camera])
    focus = np.asarray(focus, dtype=np.float64)

    def project(points):
        rel = points - focus
        x = rel @ basis[0]
        y = rel @ basis[1]
        z = rel @ basis[2]
        w = np.maximum(distance - z, 1e-4)
        return x / w, y / w, w

    all_points = np.concatenate([f.points for f in mesh.faces], axis=0)
    px, py, _ = project(all_points)
    x0, x1 = px.min(), px.max()
    y0, y1 = py.min(), py.max()
    scale = min(W * (1 - 2 * margin) / max(x1 - x0, 1e-6),
                H * (1 - 2 * margin) / max(y1 - y0, 1e-6)) * zoom
    if zoom > 1.0:
        fx, fy, _ = project(focus[None, :])
        cx = W * 0.5 - float(fx[0]) * scale
        cy = H * 0.5 - float(fy[0]) * scale
    else:
        cx = W * 0.5 - (x0 + x1) * 0.5 * scale
        cy = H * 0.5 - (y0 + y1) * 0.5 * scale

    frame_buffer = np.zeros((H, W, 3), dtype=np.float64)
    if not transparent:
        frame_buffer[:] = np.asarray(bg_color, dtype=np.float64) / 255.0
    alpha = np.zeros((H, W), dtype=np.float64)
    depth = np.full((H, W), np.inf, dtype=np.float64)

    for face in mesh.faces:
        n_avg = norm(face.normals.mean(axis=0))
        if float(np.dot(n_avg, camera)) <= -0.05:
            continue
        sx, sy, sw = project(face.points)
        screen = np.stack([cx + sx * scale, cy + sy * scale], axis=1)
        uv = face.uvs
        col = face.colors
        nrm = face.normals
        spec_power, shininess = MAT_PROPS.get(face.material, (0.10, 12.0))
        tex = face.texture

        triangles = [(0, 1, 2)] if len(face.points) == 3 else [(0, 1, 2), (0, 2, 3)]
        for ids in triangles:
            tri = screen[list(ids)]
            tw = sw[list(ids)]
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
            inside = (wa >= -0.005) & (wb >= -0.005) & (wc >= -0.005)
            if not inside.any():
                continue
            iw = wa / tw[0] + wb / tw[1] + wc / tw[2]
            wdepth = 1.0 / np.maximum(iw, 1e-9)
            region = depth[ymin:ymax + 1, xmin:xmax + 1]
            mask = inside & (wdepth <= region + 1e-6)
            if not mask.any():
                continue

            u = (wa * uv[ids[0], 0] / tw[0] + wb * uv[ids[1], 0] / tw[1] + wc * uv[ids[2], 0] / tw[2]) / iw
            v = (wa * uv[ids[0], 1] / tw[0] + wb * uv[ids[1], 1] / tw[1] + wc * uv[ids[2], 1] / tw[2]) / iw
            nn = (wa[:, :, None] * nrm[ids[0]] / tw[0] +
                  wb[:, :, None] * nrm[ids[1]] / tw[1] +
                  wc[:, :, None] * nrm[ids[2]] / tw[2]) / iw[:, :, None]
            cc = (wa[:, :, None] * col[ids[0]] / tw[0] +
                  wb[:, :, None] * col[ids[1]] / tw[1] +
                  wc[:, :, None] * col[ids[2]] / tw[2]) / iw[:, :, None]
            nn = nn / np.maximum(np.linalg.norm(nn, axis=2, keepdims=True), 1e-9)

            albedo = sample_texture(tex, u, v) * np.clip(cc, 0, 1)
            albedo = np.clip(albedo, 0.0, 1.0) ** 2.2
            shade = 0.34 + 0.07 * nn[..., 1]
            spec = np.zeros_like(shade)
            for direction, colour, weight in LIGHTS:
                d = norm(direction)
                diff = np.maximum(0.0, nn @ d)
                shade += diff * weight
                half = norm(d + camera)
                spec += (np.maximum(0.0, nn @ half) ** shininess) * weight * spec_power
            fresnel = (1.0 - np.maximum(0.0, nn @ camera)) ** 4 * 0.07
            pixels = albedo * shade[..., None] + spec[..., None] + fresnel[..., None]
            pixels = np.clip(pixels, 0.0, 1.0) ** (1.0 / 2.2)

            fb_reg = frame_buffer[ymin:ymax + 1, xmin:xmax + 1]
            al_reg = alpha[ymin:ymax + 1, xmin:xmax + 1]
            fb_reg[mask] = pixels[mask]
            al_reg[mask] = 1.0
            region[mask] = wdepth[mask]

    if transparent:
        rgba = np.zeros((H, W, 4), dtype=np.uint8)
        rgba[..., :3] = np.clip(frame_buffer * 255.0, 0, 255).astype(np.uint8)
        rgba[..., 3] = np.clip(alpha * 255.0, 0, 255).astype(np.uint8)
        img = Image.fromarray(rgba, mode="RGBA")
    else:
        img = Image.fromarray(np.clip(frame_buffer * 255.0, 0, 255).astype(np.uint8), mode="RGB")
    return img.resize((width, height), Image.Resampling.LANCZOS)


def make_animated_mesh(dose_val: float) -> RenderMesh:
    body = load_obj(OUT / "med_cocktail_body.obj", OUT / "med_cocktail_body.mtl")
    plunger = load_obj(OUT / "med_cocktail_plunger.obj", OUT / "med_cocktail_plunger.mtl")
    dose = load_obj(OUT / "med_cocktail_dose.obj", OUT / "med_cocktail_dose.mtl")
    shift = -2.5 * dose_val
    for f in plunger.faces:
        f.points[:, 0] += shift
    mesh = RenderMesh()
    mesh.faces.extend(body.faces)
    mesh.faces.extend(plunger.faces)
    if dose_val < 0.999:
        front = 5.7
        for f in dose.faces:
            f.points[:, 0] = front + (f.points[:, 0] - front) * (1.0 - dose_val)
        mesh.faces.extend(dose.faces)
    return mesh


def build_inventory_icon(full_mesh: RenderMesh):
    # Diagonal presentation similar to classic syringe GUI (tip bottom-left, cap top-right)
    # Render at 512x512 with 4x supersampling, then crop & center nicely into 128x128
    icon_hi = render_mesh(
        full_mesh, 256, 256,
        azimuth=18.0, elevation=16.0, roll=39.0,
        focus=(8.0, 8.0, 8.0), distance=38.0, margin=0.05, zoom=1.0,
        supersample=3, transparent=True,
    )
    bbox = icon_hi.getbbox()
    cropped = icon_hi.crop(bbox)
    cropped.thumbnail((116, 116), Image.Resampling.LANCZOS)
    out = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
    out.alpha_composite(cropped, ((128 - cropped.width) // 2, (128 - cropped.height) // 2))
    out.save(TEX / "med_cocktail_icon.png")
    print(f"Saved 128x128 GUI icon: {TEX / 'med_cocktail_icon.png'}")


def main():
    PREVIEW.mkdir(parents=True, exist_ok=True)
    full = load_obj(OUT / "med_cocktail_full.obj", OUT / "med_cocktail_full.mtl")
    build_inventory_icon(full)

    # Studio sheet: 1) full side/3-quarter, 2) 55% pressed plunger view, 3) closeup tip/chamber, 4) closeup label/plunger
    v1 = render_mesh(full, 720, 420, azimuth=18, elevation=18, roll=14, bg_color=(18, 20, 22))
    half = make_animated_mesh(0.55)
    v2 = render_mesh(half, 720, 420, azimuth=12, elevation=14, roll=10, bg_color=(18, 20, 22))
    v3 = render_mesh(full, 720, 420, azimuth=24, elevation=20, roll=0,
                     focus=(5.2, 8.0, 8.0), distance=28.0, zoom=2.3, bg_color=(18, 20, 22))
    v4 = render_mesh(full, 720, 420, azimuth=-22, elevation=22, roll=0,
                     focus=(12.0, 8.1, 8.0), distance=28.0, zoom=2.1, bg_color=(18, 20, 22))

    sheet = Image.new("RGB", (1480, 920), (14, 15, 17))
    sheet.paste(v1, (16, 48))
    sheet.paste(v2, (748, 48))
    sheet.paste(v3, (16, 484))
    sheet.paste(v4, (748, 484))
    d = ImageDraw.Draw(sheet)
    f_hdr = _font(22, True)
    f_sub = _font(15, False)
    d.text((20, 14), "МК-4Б «МЕДКОКТЕЙЛЬ» — ОБЩИЙ ВИД", font=f_hdr, fill=(224, 220, 210))
    d.text((752, 14), "ПОРШЕНЬ НА 55% (ВИДНО УПЛОТНИТЕЛЬ ВНУТРИ АМПУЛЫ)", font=f_hdr, fill=(224, 220, 210))
    d.text((20, 452), "КРУПНЫЙ ПЛАН: ИГЛА СО СРЕЗОМ, ЛУЕР-ЛОК И АМПУЛА", font=f_sub, fill=(185, 185, 178))
    d.text((752, 452), "КРУПНЫЙ ПЛАН: ШИЛЬДИК, РИФЛЕНИЕ, ГАРДА И ХВОСТОВИК", font=f_sub, fill=(185, 185, 178))
    sheet.save(PREVIEW / "med-cocktail-preview.png")
    print(f"Saved preview sheet: {PREVIEW / 'med-cocktail-preview.png'}")


if __name__ == "__main__":
    main()
