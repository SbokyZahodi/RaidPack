"""Offline studio renderer and 128x128 GUI icon generator for AI-2 medkits."""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
TEX = OUT / "textures"

SUPER = 2
TAU = math.tau

MAT_PROPS = {
    "case": (0.14, 14.0),
    "lid": (0.16, 16.0),
    "rim": (0.12, 12.0),
    "tray": (0.12, 12.0),
    "can_cream": (0.18, 18.0),
    "can_red": (0.18, 18.0),
    "can_olive": (0.18, 18.0),
    "can_amber": (0.18, 18.0),
    "can_blue": (0.18, 18.0),
    "foil": (0.42, 38.0),
    "metal": (0.40, 36.0),
    "glass": (0.55, 64.0),
    "packet": (0.06, 8.0),
    "details": (0.10, 12.0),
}

LIGHTS = [
    (np.array([-0.42, 0.80, -0.52]), np.array([1.00, 0.96, 0.90]), 0.95),
    (np.array([0.65, 0.35, 0.55]), np.array([0.45, 0.55, 0.68]), 0.42),
    (np.array([0.10, 0.20, 0.92]), np.array([0.50, 0.52, 0.58]), 0.25),
]


def norm(v):
    v = np.asarray(v, dtype=np.float64)
    n = np.linalg.norm(v)
    return v / n if n > 1e-12 else v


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
                idx.append((int(parts[0]) - 1, int(parts[1]) - 1, int(parts[2]) - 1, int(parts[3]) - 1))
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


def make_opened_mesh(kit: str, angle_deg: float = 112.0) -> RenderMesh:
    """Open the lid exactly around MedkitVisual's hinge (Y=8.05, Z=12.35) by +angle_deg around X."""
    body = load_obj(OUT / f"{kit}_body.obj", OUT / f"{kit}_body.mtl")
    lid = load_obj(OUT / f"{kit}_lid.obj", OUT / f"{kit}_lid.mtl")
    rad = math.radians(angle_deg)
    c, s = math.cos(rad), math.sin(rad)
    rot_x = np.array([[1.0, 0.0, 0.0], [0.0, c, -s], [0.0, s, c]])
    hinge = np.array([0.0, 8.05, 12.35])
    for f in lid.faces:
        f.points = ((f.points - hinge) @ rot_x.T) + hinge
        f.normals = f.normals @ rot_x.T
    mesh = RenderMesh()
    mesh.faces.extend(body.faces)
    mesh.faces.extend(lid.faces)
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


def render_mesh(mesh: RenderMesh, width, height, cam_dir,
                focus=(8.0, 7.6, 8.0), distance=38.0, margin=0.07, zoom=1.0,
                supersample=SUPER, bg_color=(20, 22, 24), transparent=False):
    W, H = width * supersample, height * supersample
    camera = norm(cam_dir)
    right = norm(np.cross([0.0, 1.0, 0.0], camera))
    up = np.cross(camera, right)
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
        spec_power, shininess = MAT_PROPS.get(face.material, (0.12, 14.0))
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
            fresnel = (1.0 - np.maximum(0.0, nn @ camera)) ** 4 * 0.05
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


def build_icons():
    for kit in ("medkit", "army_medkit", "sci_medkit"):
        closed = load_obj(OUT / f"{kit}_closed.obj", OUT / f"{kit}_closed.mtl")
        # Front-top three-quarter angle matching AI-2 GUI perspective (front clasp -Z facing bottom-left/front)
        icon_hi = render_mesh(
            closed, 256, 256,
            cam_dir=(-0.48, 0.92, -1.35),
            focus=(8.0, 7.6, 8.0), distance=38.0, margin=0.05,
            supersample=3, transparent=True,
        )
        bbox = icon_hi.getbbox()
        cropped = icon_hi.crop(bbox)
        cropped.thumbnail((116, 116), Image.Resampling.LANCZOS)
        out = Image.new("RGBA", (128, 128), (0, 0, 0, 0))
        out.alpha_composite(cropped, ((128 - cropped.width) // 2, (128 - cropped.height) // 2))
        out.save(TEX / f"{kit}_ai_icon.png")
        print(f"Saved 128x128 icon: {TEX / f'{kit}_ai_icon.png'}")


if __name__ == "__main__":
    build_icons()
