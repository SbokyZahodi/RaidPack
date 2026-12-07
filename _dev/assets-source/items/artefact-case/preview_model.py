"""Offline studio renderer for inspecting both OBJ artefact case models.

Usage: py -3 _dev/assets-source/items/artefact-case/preview_model.py --output <path.png>
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / "mods/02-project-y-ai/src/main/resources/assets/examplemod"
OBJ_DIR = ASSETS / "models/item/artefact_case"
TEX_DIR = ASSETS / "textures/item/artefact_case"

LIGHTS = [
    (np.array([-0.45, 0.82, -0.52]), np.array([1.00, 0.96, 0.90]), 0.92),
    (np.array([0.65, 0.35, 0.55]), np.array([0.48, 0.58, 0.70]), 0.40),
    (np.array([0.10, 0.25, 0.90]), np.array([0.50, 0.52, 0.58]), 0.25),
]


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    n = np.linalg.norm(v)
    return v / n if n > 1e-12 else v


def load_obj(obj_path: Path, mtl_path: Path):
    mtl_textures = {}
    current = None
    for line in mtl_path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "newmtl":
            current = " ".join(bits[1:])
        elif bits[0] == "map_Kd" and current:
            stem = bits[-1].split("/")[-1]
            img = Image.open(TEX_DIR / f"{stem}.png").convert("RGB")
            mtl_textures[current] = np.asarray(img, dtype=np.float64) / 255.0

    positions, uvs, normals, colors = [], [], [], []
    faces = []
    current_mat = None
    for line in obj_path.read_text(encoding="utf-8").splitlines():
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
        elif tag == "usemtl":
            current_mat = " ".join(bits[1:])
        elif tag == "f":
            idx = []
            for token in bits[1:]:
                p = token.split("/")
                idx.append((int(p[0]) - 1, int(p[1]) - 1, int(p[2]) - 1, int(p[3]) - 1))
            faces.append((
                current_mat,
                np.array([positions[i[0]] for i in idx], dtype=np.float64) * 16.0,
                np.array([uvs[i[1]] for i in idx], dtype=np.float64),
                np.array([normals[i[2]] for i in idx], dtype=np.float64),
                np.array([colors[i[3]] for i in idx], dtype=np.float64),
                mtl_textures[current_mat],
            ))
    return faces


def sample_tex(tex, u, v):
    th, tw = tex.shape[:2]
    x = np.clip(u, 0.0, 1.0) * (tw - 1)
    y = np.clip(1.0 - v, 0.0, 1.0) * (th - 1)
    x0 = np.floor(x).astype(np.int32)
    y0 = np.floor(y).astype(np.int32)
    x1 = np.minimum(x0 + 1, tw - 1)
    y1 = np.minimum(y0 + 1, th - 1)
    fx, fy = (x - x0)[..., None], (y - y0)[..., None]
    return (tex[y0, x0] * (1 - fx) + tex[y0, x1] * fx) * (1 - fy) + (tex[y1, x0] * (1 - fx) + tex[y1, x1] * fx) * fy


def render_view(faces, cam_dir, size=380):
    camera = norm(cam_dir)
    right = norm(np.cross([0.0, 1.0, 0.0], camera))
    up = np.cross(camera, right)
    basis = np.stack([right, -up, camera])
    focus = np.array([8.0, 7.6, 8.0])
    distance = 38.0

    def project(pts):
        rel = pts - focus
        w = np.maximum(distance - rel @ basis[2], 1e-4)
        return (rel @ basis[0]) / w, (rel @ basis[1]) / w, w

    all_pts = np.concatenate([f[1] for f in faces], axis=0)
    px, py, _ = project(all_pts)
    scale = min(size * 0.84 / max(px.max() - px.min(), 1e-6),
                size * 0.84 / max(py.max() - py.min(), 1e-6))
    cx = size * 0.5 - (px.min() + px.max()) * 0.5 * scale
    cy = size * 0.5 - (py.min() + py.max()) * 0.5 * scale

    fb = np.full((size, size, 3), np.array([27.0, 35.0, 38.0]) / 255.0, dtype=np.float64)
    depth = np.full((size, size), np.inf, dtype=np.float64)

    for mat, pts, uvs, nrms, cols, tex in faces:
        if float(np.dot(norm(nrms.mean(axis=0)), camera)) <= -0.05:
            continue
        sx, sy, sw = project(pts)
        screen = np.stack([cx + sx * scale, cy + sy * scale], axis=1)
        tris = [(0, 1, 2)] if len(pts) == 3 else [(0, 1, 2), (0, 2, 3)]
        for ids in tris:
            tri = screen[list(ids)]
            tw = sw[list(ids)]
            xmin, xmax = max(0, int(math.floor(tri[:, 0].min()))), min(size - 1, int(math.ceil(tri[:, 0].max())))
            ymin, ymax = max(0, int(math.floor(tri[:, 1].min()))), min(size - 1, int(math.ceil(tri[:, 1].max())))
            if xmax < xmin or ymax < ymin:
                continue
            a, b, c = tri
            denom = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(denom) < 1e-9:
                continue
            xx, yy = np.meshgrid(np.arange(xmin, xmax + 1) + 0.5, np.arange(ymin, ymax + 1) + 0.5)
            wa = ((b[1] - c[1]) * (xx - c[0]) + (c[0] - b[0]) * (yy - c[1])) / denom
            wb = ((c[1] - a[1]) * (xx - c[0]) + (a[0] - c[0]) * (yy - c[1])) / denom
            wc = 1.0 - wa - wb
            inside = (wa >= -0.004) & (wb >= -0.004) & (wc >= -0.004)
            if not inside.any():
                continue
            iw = wa / tw[0] + wb / tw[1] + wc / tw[2]
            wdepth = 1.0 / np.maximum(iw, 1e-9)
            reg = depth[ymin:ymax + 1, xmin:xmax + 1]
            mask = inside & (wdepth <= reg + 1e-6)
            if not mask.any():
                continue

            u = (wa * uvs[ids[0], 0] / tw[0] + wb * uvs[ids[1], 0] / tw[1] + wc * uvs[ids[2], 0] / tw[2]) / iw
            v = (wa * uvs[ids[0], 1] / tw[0] + wb * uvs[ids[1], 1] / tw[1] + wc * uvs[ids[2], 1] / tw[2]) / iw
            nn = (wa[..., None] * nrms[ids[0]] / tw[0] + wb[..., None] * nrms[ids[1]] / tw[1] + wc[..., None] * nrms[ids[2]] / tw[2]) / iw[..., None]
            cc = (wa[..., None] * cols[ids[0]] / tw[0] + wb[..., None] * cols[ids[1]] / tw[1] + wc[..., None] * cols[ids[2]] / tw[2]) / iw[..., None]
            nn = nn / np.maximum(np.linalg.norm(nn, axis=2, keepdims=True), 1e-9)

            albedo = (sample_tex(tex, u, v) * np.clip(cc, 0, 1)) ** 2.2
            if mat == "glow":
                pixels = albedo ** (1.0 / 2.2)
            else:
                shade = 0.36 + 0.08 * nn[..., 1]
                for ldir, _, w in LIGHTS:
                    shade += np.maximum(0.0, nn @ norm(ldir)) * w
                pixels = np.clip(albedo * shade[..., None], 0.0, 1.0) ** (1.0 / 2.2)
            fb_reg = fb[ymin:ymax + 1, xmin:xmax + 1]
            fb_reg[mask] = pixels[mask]
            reg[mask] = wdepth[mask]
    return Image.fromarray(np.clip(fb * 255.0, 0, 255).astype(np.uint8))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    sheet = Image.new("RGB", (1140, 820), (20, 26, 28))
    draw = ImageDraw.Draw(sheet)
    views = [((-0.78, 0.56, -1.10), "Front 3/4"), ((0.85, 0.48, 1.05), "Rear 3/4"), ((1.20, 0.45, -0.55), "Right Side")]
    for row, item_id in enumerate(("rift_artefact_case", "unstable_artefact_case")):
        faces = load_obj(OBJ_DIR / f"{item_id}.obj", OBJ_DIR / f"{item_id}.mtl")
        for col, (cam, label) in enumerate(views):
            img = render_view(faces, cam, size=360)
            x, y = col * 380 + 10, row * 405 + 36
            sheet.paste(img, (x, y))
            draw.text((x + 8, y - 22), f"{item_id} - {label}", fill=(224, 220, 200))
    sheet.save(args.output)
    print(args.output)


if __name__ == "__main__":
    main()
