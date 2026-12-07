"""Procedural material plates for the ergonomic Pisklya P-01 field detector.

Per-vertex colours in the OBJ carry paint/metal tint, ambient occlusion and
edge wear; these plates provide fine surface relief (matte polymer/cast grain,
pebbled rubber, brushed metal, weathered brass, smoked/lit Fresnel amber lens)
and a clean status LED dot without cluttered text stickers.
"""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = Path(__file__).resolve().parent
OUT = HERE / "out" / "textures"

SHELL = 512
RUBBER = 512
METAL = 512
BRASS = 512
LENS = 512
DETAILS = (256, 256)


def _ease(t):
    return t * t * (3.0 - 2.0 * t)


def _value_periodic(w, h, gx, gy, seed):
    rng = np.random.default_rng(seed)
    lattice = rng.random((gy, gx))
    xs = np.linspace(0.0, gx, w, endpoint=False)
    ys = np.linspace(0.0, gy, h, endpoint=False)
    x0 = np.floor(xs).astype(int)
    y0 = np.floor(ys).astype(int)
    fx = _ease(xs - x0)[None, :]
    fy = _ease(ys - y0)[:, None]
    x1 = (x0 + 1) % gx
    y1 = (y0 + 1) % gy
    a = lattice[np.ix_(y0 % gy, x0 % gx)]
    b = lattice[np.ix_(y0 % gy, x1)]
    c = lattice[np.ix_(y1, x0 % gx)]
    d = lattice[np.ix_(y1, x1)]
    top = a + (b - a) * fx
    bottom = c + (d - c) * fx
    return top + (bottom - top) * fy


def _fbm_periodic(w, h, gx, gy, seed, octaves=4, gain=0.5):
    total = np.zeros((h, w), dtype=np.float64)
    amplitude = 1.0
    weight = 0.0
    for octave in range(octaves):
        step = 1 << octave
        total += _value_periodic(w, h, min(w, gx * step), min(h, gy * step),
                                 seed + octave * 977) * amplitude
        weight += amplitude
        amplitude *= gain
    return total / weight


def _soften(pixels, radius):
    pixels = np.asarray(pixels, dtype=np.float64)
    if pixels.size and float(pixels.max()) > 1.5:
        pixels = pixels / 255.0
    if pixels.ndim == 2:
        pixels = np.dstack([pixels, pixels, pixels])
    image = Image.fromarray(np.clip(pixels * 255.0, 0, 255).astype(np.uint8), mode="RGB")
    return np.asarray(image.filter(ImageFilter.GaussianBlur(radius)), dtype=np.float64) / 255.0


def _save(name, pixels, scale=255.0):
    OUT.mkdir(parents=True, exist_ok=True)
    pixels = np.asarray(pixels, dtype=np.float64)
    if pixels.ndim == 2:
        pixels = np.dstack([pixels, pixels, pixels])
    image = Image.fromarray(np.clip(pixels * scale, 0, 255).astype(np.uint8), mode="RGB")
    image.save(OUT / name)
    return image


def _scratches(image, seed, count, brightness, alpha=34, length=(6, 48)):
    image = np.asarray(image, dtype=np.float64)
    if image.size and float(image.max()) > 1.5:
        image = image / 255.0
    if image.ndim == 2:
        image = np.dstack([image, image, image])
    rng = np.random.default_rng(seed)
    h, w = image.shape[:2]
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(count):
        x = rng.uniform(0, w)
        y = rng.uniform(0, h)
        angle = rng.uniform(0, math.tau)
        length_px = rng.uniform(*length)
        hue = 255 if rng.random() < brightness else 0
        value = (hue, hue, hue, int(alpha * rng.uniform(0.35, 1.0)))
        x2 = x + math.cos(angle) * length_px
        y2 = y + math.sin(angle) * length_px
        draw.line((x, y, x2, y2), fill=value, width=1)
    return np.asarray(Image.alpha_composite(
        Image.fromarray(np.clip(image * 255.0, 0, 255).astype(np.uint8), mode="RGB").convert("RGBA"),
        layer).convert("RGB"), dtype=np.float64) / 255.0


def shell_plate():
    w = h = SHELL
    coarse = _fbm_periodic(w, h, 4, 4, 9101, 4)
    medium = _fbm_periodic(w, h, 18, 18, 9107, 3)
    fine = _fbm_periodic(w, h, 110, 110, 9113, 2)
    pixels = 0.90 + 0.055 * (coarse - 0.5) + 0.030 * (medium - 0.5) + 0.020 * (fine - 0.5)
    rng = np.random.default_rng(9121)
    pits = rng.random((h, w))
    pixels -= (pits > 0.9985) * rng.uniform(0.04, 0.12, (h, w))
    pixels = _scratches(pixels, 9137, 45, 0.55, alpha=26, length=(6, 54))
    pixels = _soften(pixels, 0.25)
    return _save("shell.png", pixels)


def rubber_plate():
    w = h = RUBBER
    coarse = _fbm_periodic(w, h, 10, 10, 9203, 3)
    grain = _fbm_periodic(w, h, 56, 56, 9209, 3)
    micro = _fbm_periodic(w, h, 180, 180, 9217, 2)
    pixels = 0.80 + 0.16 * (grain - 0.5) + 0.09 * (coarse - 0.5) + 0.05 * (micro - 0.5)
    rng = np.random.default_rng(9221)
    pores = rng.random((h, w))
    pixels -= (pores > 0.994) * rng.uniform(0.06, 0.18, (h, w))
    pixels = _soften(pixels, 0.30)
    return _save("rubber.png", pixels)


def metal_plate():
    w = h = METAL
    broad = _fbm_periodic(w, h, 5, 5, 9301, 3)
    streak = _fbm_periodic(w, h, 2, 160, 9307, 3)
    fine = _fbm_periodic(w, h, 140, 140, 9311, 2)
    pixels = 0.82 + 0.10 * (streak - 0.5) + 0.07 * (broad - 0.5) + 0.03 * (fine - 0.5)
    pixels = _scratches(pixels, 9319, 60, 0.72, alpha=34, length=(10, 100))
    pixels = _scratches(pixels, 9323, 28, 0.25, alpha=28, length=(6, 60))
    pixels = _soften(pixels, 0.28)
    return _save("metal.png", pixels)


def brass_plate():
    w = h = BRASS
    patina = _fbm_periodic(w, h, 4, 4, 9401, 4)
    grain = _fbm_periodic(w, h, 72, 72, 9407, 3)
    pits = _fbm_periodic(w, h, 200, 200, 9413, 2)
    pixels = 0.84 + 0.09 * (grain - 0.5) + 0.08 * (patina - 0.5) + 0.03 * (pits - 0.5)
    pixels = _scratches(pixels, 9421, 42, 0.62, alpha=30, length=(8, 70))
    pixels = _soften(pixels, 0.32)
    return _save("brass.png", pixels)


def _fresnel_lens(lit: bool):
    w = h = LENS
    yy, xx = np.mgrid[0:h, 0:w]
    nx = (xx - (w - 1) * 0.5) / (w * 0.5)
    ny = (yy - (h - 1) * 0.5) / (h * 0.5)
    radius = np.clip(np.hypot(nx, ny), 0.0, 1.0)
    core = np.clip(1.0 - radius, 0.0, 1.0) ** (0.48 if lit else 0.75)

    if lit:
        pixels = np.dstack([
            152.0 + core * 103.0,
            68.0 + core * 138.0,
            12.0 + core * 78.0,
        ])
    else:
        # Unlit smoked amber glass: dark warm amber-brown so idle vs flash contrast is obvious.
        pixels = np.dstack([
            58.0 + core * 64.0,
            32.0 + core * 36.0,
            10.0 + core * 14.0,
        ])

    ring = 0.5 + 0.5 * np.cos(radius * 36.0)
    ring_amp = np.array([12.0, 9.0, 4.0]) if lit else np.array([7.0, 4.5, 2.0])
    pixels += (ring - 0.5)[..., None] * ring_amp

    # Subtle internal glass texture + diagonal specular glint
    glow = np.exp(-(((xx - w * 0.35) ** 2 + (yy - h * 0.29) ** 2) / (w * 0.16) ** 2))
    glow_amp = np.array([62.0, 48.0, 24.0]) if lit else np.array([34.0, 26.0, 16.0])
    pixels += glow[..., None] * glow_amp

    rim = np.clip((radius - 0.80) / 0.20, 0.0, 1.0)
    pixels *= (1.0 - (0.38 if lit else 0.52) * rim)[..., None]
    pixels = _soften(pixels, 0.35)
    return _save("lens_lit.png" if lit else "lens.png", pixels)


RECTS = {
    "led_green": (16, 16, 112, 112),
    "led_amber": (144, 16, 240, 112),
}


def atlas_uv(name, u, v):
    x0, y0, x1, y1 = RECTS[name]
    return ((x0 + u * (x1 - x0)) / DETAILS[0],
            1.0 - (y0 + v * (y1 - y0)) / DETAILS[1])


def details_plate():
    w, h = DETAILS
    image = Image.new("RGB", (w, h), (18, 20, 18))
    draw = ImageDraw.Draw(image)
    for name, colour in (("led_green", (86, 232, 118)), ("led_amber", (245, 172, 60))):
        x0, y0, x1, y1 = RECTS[name]
        draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill=(12, 14, 12))
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        r = (x1 - x0) * 0.40
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=colour)
        draw.ellipse((cx - r * 0.45, cy - r * 0.52, cx + r * 0.12, cy - r * 0.08),
                     fill=tuple(min(255, c + 80) for c in colour))
    _save("details.png", np.asarray(image, dtype=np.float64) / 255.0)
    return image


def build_all():
    shell_plate()
    rubber_plate()
    metal_plate()
    brass_plate()
    _fresnel_lens(lit=False)
    _fresnel_lens(lit=True)
    details_plate()
    print("textures:", OUT)


if __name__ == "__main__":
    build_all()
