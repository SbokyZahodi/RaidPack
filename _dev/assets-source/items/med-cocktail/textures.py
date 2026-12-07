"""Procedural material plates and simple field-medical label for Med Cocktail."""

from __future__ import annotations

import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out" / "textures"

SHELL = 512
METAL = 512
RUBBER = 512
FLUID = 512
DETAILS = (1024, 512)

ATLAS_RECTS = {
    "label": (0.02, 0.04, 0.98, 0.60),
    "scale": (0.02, 0.66, 0.80, 0.92),
}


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
    return (a + (b - a) * fx) * (1.0 - fy) + (c + (d - c) * fx) * fy


def _fbm_periodic(w, h, gx, gy, seed, octaves=4, gain=0.5):
    total = np.zeros((h, w), dtype=np.float64)
    amp = 1.0
    weight = 0.0
    for octv in range(octaves):
        step = 1 << octv
        total += _value_periodic(w, h, min(w, gx * step), min(h, gy * step),
                                 seed + octv * 977) * amp
        weight += amp
        amp *= gain
    return total / weight


def _save(name, pixels):
    OUT.mkdir(parents=True, exist_ok=True)
    pixels = np.asarray(pixels, dtype=np.float64)
    if pixels.ndim == 2:
        pixels = np.dstack([pixels, pixels, pixels])
    img = Image.fromarray(np.clip(pixels * 255.0, 0, 255).astype(np.uint8), mode="RGB")
    img.save(OUT / name)
    return img


def _font(size, bold=True, mono=False):
    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    if mono:
        names = ("consolab.ttf", "lucon.ttf") if bold else ("consola.ttf", "lucon.ttf")
    elif bold:
        names = ("segoeuib.ttf", "arialbd.ttf", "tahomabd.ttf")
    else:
        names = ("segoeui.ttf", "arial.ttf", "tahoma.ttf")
    for name in names:
        p = fonts / name
        if p.exists():
            return ImageFont.truetype(str(p), size)
    return ImageFont.load_default()


def _scratches(pixels, seed, count, bright=0.92, dark=0.55, alpha=24, length=(6, 36)):
    rng = np.random.default_rng(seed)
    h, w = pixels.shape[:2]
    base = Image.fromarray(np.clip(pixels * 255.0, 0, 255).astype(np.uint8), mode="RGB").convert("RGBA")
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(count):
        x = rng.uniform(0, w)
        y = rng.uniform(0, h)
        ang = rng.uniform(-0.35, 0.35) if rng.random() < 0.65 else rng.uniform(0, np.pi)
        ln = rng.uniform(*length)
        x2 = x + np.cos(ang) * ln
        y2 = y + np.sin(ang) * ln
        c = int((bright if rng.random() < 0.65 else dark) * 255)
        a = int(rng.uniform(alpha * 0.4, alpha))
        draw.line((x, y, x2, y2), fill=(c, c, c, a), width=1)
    merged = Image.alpha_composite(base, layer).convert("RGB")
    return np.asarray(merged, dtype=np.float64) / 255.0


def build_shell():
    n1 = _fbm_periodic(SHELL, SHELL, 10, 10, 101, 4)
    n2 = _fbm_periodic(SHELL, SHELL, 56, 56, 102, 3)
    val = 0.87 + 0.07 * (n1 - 0.5) + 0.06 * (n2 - 0.5)
    rgb = np.dstack([val, val, val])
    rgb = _scratches(rgb, 103, 120, bright=0.95, dark=0.68, alpha=20)
    _save("shell.png", rgb)


def build_metal():
    streak = _fbm_periodic(METAL, METAL, 6, 80, 201, 4)
    fine = _fbm_periodic(METAL, METAL, 48, 48, 202, 2)
    val = 0.86 + 0.12 * (streak - 0.5) + 0.04 * (fine - 0.5)
    rgb = np.dstack([val, val, val])
    rgb = _scratches(rgb, 203, 180, bright=1.0, dark=0.60, alpha=26, length=(10, 60))
    _save("metal.png", rgb)


def build_rubber():
    pores = _fbm_periodic(RUBBER, RUBBER, 42, 42, 301, 4)
    macro = _fbm_periodic(RUBBER, RUBBER, 10, 10, 302, 3)
    val = 0.84 + 0.12 * (pores - 0.5) + 0.06 * (macro - 0.5)
    rgb = np.dstack([val, val, val])
    _save("rubber.png", rgb)


def build_fluid():
    w, h = FLUID, FLUID
    y, x = np.mgrid[:h, :w]
    u = x / w
    v = y / h
    turb = _fbm_periodic(w, h, 6, 6, 501, 3)
    base = 0.80 + 0.10 * (turb - 0.5) - 0.10 * np.abs(v - 0.5)
    spec1 = np.exp(-((u - 0.24) / 0.045) ** 2) * 0.34
    spec2 = np.exp(-((u - 0.74) / 0.035) ** 2) * 0.18
    rim = 0.10 * np.exp(-((u - 0.04) / 0.04) ** 2) + 0.10 * np.exp(-((u - 0.96) / 0.04) ** 2)
    lum = np.clip(base + spec1 + spec2 - rim, 0.42, 1.0)
    rgb = np.dstack([lum * 0.94, lum, lum * 0.98])
    _save("fluid.png", rgb)


def build_details():
    w, h = DETAILS
    img = Image.new("RGB", (w, h), (156, 158, 148))
    draw = ImageDraw.Draw(img)

    lx0, ly0, lx1, ly1 = [int(v * s) for v, s in zip(ATLAS_RECTS["label"], (w, h, w, h))]
    draw.rectangle((lx0, ly0, lx1, ly1), fill=(214, 209, 192), outline=(118, 116, 106), width=3)

    # Compensate ~2x cylinder aspect so cross & type look naturally proportioned on the barrel
    cx, cy = lx0 + 116, (ly0 + ly1) // 2
    draw.rectangle((cx - 26, cy - 42, cx + 26, cy + 42), fill=(154, 48, 42))
    draw.rectangle((cx - 82, cy - 13, cx + 82, cy + 13), fill=(154, 48, 42))

    tx = lx0 + 230
    draw.text((tx, ly0 + 44), "МЕДКОКТЕЙЛЬ", font=_font(52, bold=True), fill=(36, 38, 35))
    draw.line((tx, ly0 + 114, lx1 - 32, ly0 + 114), fill=(138, 134, 120), width=2)
    draw.text((tx, ly0 + 134), "РАСТВОР ДЛЯ ИНЪЕКЦИЙ · 2.5 МЛ",
              font=_font(28, bold=False), fill=(62, 64, 58))
    draw.text((tx, ly0 + 186), "СЕРИЯ 04-89   ГОДЕН ДО 11.2028",
              font=_font(22, bold=False, mono=True), fill=(96, 88, 76))

    sx0, sy0, sx1, sy1 = [int(v * s) for v, s in zip(ATLAS_RECTS["scale"], (w, h, w, h))]
    draw.rectangle((sx0, sy0, sx1, sy1), fill=(144, 146, 137))
    labels = ["0.5", "1", "1.5", "2", "2.5"]
    span = sx1 - sx0 - 52
    for idx in range(11):
        px = sx0 + 26 + int(span * (idx / 10.0))
        major = (idx % 2 == 0)
        tick_h = 34 if major else 18
        draw.line((px, sy1 - 6, px, sy1 - 6 - tick_h), fill=(44, 46, 44), width=4 if major else 2)
        if major and idx // 2 < len(labels):
            draw.text((px - 12, sy0 + 18), labels[idx // 2],
                      font=_font(24, bold=True, mono=True), fill=(44, 46, 44))
    draw.text((sx1 - 44, sy0 + 54), "ml", font=_font(20, bold=False, mono=True), fill=(60, 62, 58))

    arr = np.asarray(img, dtype=np.float64) / 255.0
    grime = _fbm_periodic(w, h, 14, 7, 709, 3)
    arr *= 0.93 + 0.09 * grime[..., None]
    arr = _scratches(arr, 710, 90, bright=0.92, dark=0.45, alpha=24, length=(6, 30))
    _save("details.png", arr)


def build_all():
    build_shell()
    build_metal()
    build_rubber()
    build_fluid()
    build_details()
    print(f"Generated 5 simple realistic textures in {OUT}")


if __name__ == "__main__":
    build_all()
