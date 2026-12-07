"""Procedural material plates for the ergonomic DPA-02 Radar detector."""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[4]
TEX_OUT = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/detector_radar"

SHELL = 512
RUBBER = 512
METAL = 512
DETAILS = (1024, 512)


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


def _scratches(image, seed, count, brightness, alpha=30, length=(6, 48)):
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


def _save(name, pixels):
    TEX_OUT.mkdir(parents=True, exist_ok=True)
    arr = np.asarray(pixels, dtype=np.float64)
    if arr.max() <= 1.5:
        arr = arr * 255.0
    if arr.ndim == 2:
        arr = np.dstack([arr, arr, arr])
    Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), mode="RGB").save(TEX_OUT / name)


def shell_plate():
    """Neutral cast polymer plate tinted per-vertex by slate/slate_dark."""
    w = h = SHELL
    coarse = _fbm_periodic(w, h, 4, 4, 3101, 4)
    medium = _fbm_periodic(w, h, 20, 20, 3102, 3)
    fine = _fbm_periodic(w, h, 120, 120, 3103, 2)
    pixels = 0.90 + 0.05 * (coarse - 0.5) + 0.03 * (medium - 0.5) + 0.02 * (fine - 0.5)
    pixels = _scratches(pixels, 3105, 42, 0.58, alpha=24, length=(6, 48))
    _save("shell.png", _soften(pixels, 0.25))


def rubber_plate():
    w = h = RUBBER
    coarse = _fbm_periodic(w, h, 10, 10, 3201, 3)
    grain = _fbm_periodic(w, h, 56, 56, 3202, 3)
    micro = _fbm_periodic(w, h, 180, 180, 3203, 2)
    pixels = 0.80 + 0.16 * (grain - 0.5) + 0.09 * (coarse - 0.5) + 0.05 * (micro - 0.5)
    rng = np.random.default_rng(3209)
    pores = rng.random((h, w))
    pixels -= (pores > 0.994) * rng.uniform(0.06, 0.18, (h, w))
    _save("rubber.png", _soften(pixels, 0.30))


def metal_plate():
    w = h = METAL
    broad = _fbm_periodic(w, h, 5, 5, 3301, 3)
    streak = _fbm_periodic(w, h, 2, 160, 3302, 3)
    fine = _fbm_periodic(w, h, 140, 140, 3303, 2)
    pixels = 0.82 + 0.10 * (streak - 0.5) + 0.07 * (broad - 0.5) + 0.03 * (fine - 0.5)
    pixels = _scratches(pixels, 3307, 56, 0.70, alpha=32, length=(10, 96))
    _save("metal.png", _soften(pixels, 0.28))


RECTS = {
    "screen_off": (16, 16, 752, 496),
    "led_power": (784, 32, 992, 240),
}


def atlas_uv(name, u, v):
    x0, y0, x1, y1 = RECTS[name]
    return ((x0 + u * (x1 - x0)) / DETAILS[0],
            1.0 - (y0 + v * (y1 - y0)) / DETAILS[1])


def details_plate():
    w, h = DETAILS
    image = Image.new("RGB", (w, h), (16, 18, 18))

    # Crisp etched OLED standby/inventory screen (high-contrast phosphor radar grid for 32px+ icons)
    x0, y0, x1, y1 = RECTS["screen_off"]
    sw, sh = x1 - x0, y1 - y0
    scr = Image.new("RGB", (sw, sh), (10, 22, 16))
    sd = ImageDraw.Draw(scr)
    cx, cy = sw // 2, int(sh * 0.88)
    rx = int(sw * 0.43)
    ry = int(sh * 0.82)
    sd.polygon([(cx, cy), (cx + int(rx * 0.22), cy - int(ry * 0.94)),
                (cx + int(rx * 0.66), cy - int(ry * 0.72))], fill=(22, 64, 38))
    for frac in (0.36, 0.68, 1.0):
        arx = int(rx * frac)
        ary = int(ry * frac)
        sd.arc((cx - arx, cy - ary, cx + arx, cy + ary), start=180, end=360,
               fill=(68, 168, 92) if frac == 1.0 else (46, 118, 66),
               width=6 if frac == 1.0 else 4)
    sd.line((cx - rx, cy, cx + rx, cy), fill=(68, 168, 92), width=5)
    sd.line((cx, cy, cx, cy - int(ry * 1.04)), fill=(46, 118, 66), width=3)
    sd.line((cx, cy, cx + int(rx * 0.66), cy - int(ry * 0.72)), fill=(122, 238, 134), width=6)
    sd.ellipse((cx - int(rx * 0.34) - 14, cy - int(ry * 0.56) - 14,
                cx - int(rx * 0.34) + 14, cy - int(ry * 0.56) + 14), fill=(128, 248, 132))
    sd.ellipse((cx + int(rx * 0.24) - 12, cy - int(ry * 0.36) - 12,
                cx + int(rx * 0.24) + 12, cy - int(ry * 0.36) + 12), fill=(240, 188, 64))
    sd.polygon([(0, 0), (int(sw * 0.40), 0), (0, int(sh * 0.45))], fill=(18, 36, 26))
    image.paste(scr, (x0, y0))

    # Power LED dot
    x0, y0, x1, y1 = RECTS["led_power"]
    ld = ImageDraw.Draw(image)
    ld.rectangle((x0, y0, x1 - 1, y1 - 1), fill=(10, 12, 11))
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
    r = (x1 - x0) * 0.40
    ld.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(80, 232, 122))
    ld.ellipse((cx - r * 0.45, cy - r * 0.52, cx + r * 0.12, cy - r * 0.08),
               fill=(170, 255, 195))

    TEX_OUT.mkdir(parents=True, exist_ok=True)
    image.save(TEX_OUT / "details.png")


def build_all():
    shell_plate()
    rubber_plate()
    metal_plate()
    details_plate()
    print("Generated radar textures in", TEX_OUT)


if __name__ == "__main__":
    build_all()
