"""Procedural embossed foil, matte PVC, pressed-tablet grain, and print atlases."""

from __future__ import annotations

import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out" / "textures"

ATLAS_RECTS = {
    "front_strip": (0.02, 0.04, 0.96, 0.24),
    "back_foil": (0.02, 0.28, 0.96, 0.96),
}

VARIANTS = {
    "caffeine_tablets": {
        "title": "КОФЕИН-БЕНЗОАТ",
        "short": "КОФЕИН · 100 мг",
        "sub": "6 ТАБЛЕТОК · 100 МГ · СТИМУЛЯТОР",
        "accent": (176, 138, 42),
        "foil_bg": (182, 184, 186),
        "ink": (34, 36, 38),
    },
    "antirad_tablets": {
        "title": "АНТИРАД · ЦИСТАМИН",
        "short": "АНТИРАД · 200 мг",
        "sub": "6 ТАБЛЕТОК · РАДИОПРОТЕКТОР",
        "accent": (162, 54, 44),
        "foil_bg": (144, 146, 152),
        "ink": (28, 30, 32),
    },
    "bio_sorbent_tablets": {
        "title": "БИО-СОРБЕНТ МК",
        "short": "БИОСОРБЕНТ · 500 мг",
        "sub": "6 ТАБЛЕТОК · ДЕТОКСИКАЦИЯ",
        "accent": (52, 128, 86),
        "foil_bg": (168, 174, 170),
        "ink": (30, 34, 32),
    },
    "psi_blocker_tablets": {
        "title": "ПСИ-БЛОКАДА",
        "short": "ПСИ-БЛОК · 50 мг",
        "sub": "6 КАПСУЛ · НЕЙРОПРОТЕКТОР",
        "accent": (168, 42, 46),
        "foil_bg": (158, 162, 168),
        "ink": (28, 30, 32),
    },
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
        names = ("segoeuib.ttf", "arialbd.ttf")
    else:
        names = ("segoeui.ttf", "arial.ttf")
    for name in names:
        p = fonts / name
        if p.exists():
            return ImageFont.truetype(str(p), size)
    return ImageFont.load_default()


def build_common_plates():
    # Embossed blister aluminum foil (diamond micro-grid + brushed aluminum grain)
    w, h = 512, 512
    y, x = np.mgrid[:h, :w]
    d1 = np.abs(np.sin((x + y) * np.pi / 16.0))
    d2 = np.abs(np.sin((x - y) * np.pi / 16.0))
    emboss = (d1 * d2) ** 0.7
    streak = _fbm_periodic(w, h, 4, 64, 601, 3)
    val = 0.80 + 0.14 * emboss + 0.08 * (streak - 0.5)
    _save("foil.png", np.dstack([val, val, val]))

    # Smooth translucent-look PVC dome
    fine = _fbm_periodic(256, 256, 24, 24, 611, 3)
    val_p = 0.90 + 0.06 * (fine - 0.5)
    _save("pvc.png", np.dstack([val_p, val_p, val_p]))

    # Pressed powder tablet surface
    grain = _fbm_periodic(256, 256, 48, 48, 621, 3)
    val_t = 0.91 + 0.09 * (grain - 0.5)
    _save("pill.png", np.dstack([val_t, val_t, val_t]))


def build_variant_atlas(item_id: str, spec: dict):
    w, h = 1024, 512
    img = Image.new("RGB", (w, h), spec["foil_bg"])
    draw = ImageDraw.Draw(img)

    # 1) Front center strip label (between the two columns of pills, runs along Z)
    fx0, fy0, fx1, fy1 = [int(v * s) for v, s in zip(ATLAS_RECTS["front_strip"], (w, h, w, h))]
    accent = spec["accent"]
    draw.rectangle((fx0, fy0, fx1, fy1), fill=accent)
    draw.rectangle((fx0 + 10, fy0 + 8, fx1 - 10, fy1 - 8), outline=(235, 232, 224), width=2)
    draw.text((fx0 + 36, fy0 + 22), spec["short"],
              font=_font(44, bold=True, mono=True), fill=(240, 238, 230))
    # Small cross on right end of strip
    cx, cy = fx1 - 56, (fy0 + fy1) // 2
    draw.rectangle((cx - 8, cy - 22, cx + 8, cy + 22), fill=(240, 238, 230))
    draw.rectangle((cx - 22, cy - 8, cx + 22, cy + 8), fill=(240, 238, 230))

    # 2) Back printed aluminum foil (repeating industrial pharmaceutical pattern)
    bx0, by0, bx1, by1 = [int(v * s) for v, s in zip(ATLAS_RECTS["back_foil"], (w, h, w, h))]
    draw.rectangle((bx0, by0, bx1, by1), fill=spec["foil_bg"], outline=accent, width=4)
    # Accent header & footer bands
    draw.rectangle((bx0, by0, bx1, by0 + 44), fill=accent)
    draw.rectangle((bx0, by1 - 36, bx1, by1), fill=accent)
    draw.text((bx0 + 24, by0 + 8), f"{spec['title']}   ·   ОАО «МЕДСИНТЕЗ»",
              font=_font(24, bold=True), fill=(238, 234, 224))

    ink = spec["ink"]
    for row in range(3):
        ry = by0 + 66 + row * 78
        draw.text((bx0 + 36, ry), spec["title"], font=_font(30, bold=True), fill=ink)
        draw.text((bx0 + 36, ry + 36), spec["sub"], font=_font(18, bold=False, mono=True), fill=ink)
        draw.line((bx0 + 24, ry + 66, bx1 - 24, ry + 66), fill=(110, 114, 118), width=1)
        # Small pill seal circle marks on right
        for col_x in (bx1 - 210, bx1 - 95):
            draw.ellipse((col_x - 24, ry + 6, col_x + 24, ry + 54), outline=accent, width=3)
            draw.line((col_x - 14, ry + 30, col_x + 14, ry + 30), fill=ink, width=2)

    draw.text((bx0 + 24, by1 - 29), "СЕРИЯ 09-26   ХРАНИТЬ В СУХОМ МЕСТЕ",
              font=_font(18, bold=True, mono=True), fill=(238, 234, 224))

    # Subtle metallic foil brushing & scratches
    arr = np.asarray(img, dtype=np.float64) / 255.0
    streak = _fbm_periodic(w, h, 8, 64, 651, 3)
    arr *= 0.90 + 0.14 * streak[..., None]
    _save(f"{item_id}_details.png", arr)


def build_all():
    build_common_plates()
    for item_id, spec in VARIANTS.items():
        build_variant_atlas(item_id, spec)
    print(f"Generated tablet blister textures in {OUT}")


if __name__ == "__main__":
    build_all()
