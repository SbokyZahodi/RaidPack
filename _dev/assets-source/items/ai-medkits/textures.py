"""Procedural polypropylene, foil, paper, and per-variant silkscreen/instruction atlases."""

from __future__ import annotations

import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out" / "textures"

ATLAS_RECTS = {
    "lid_label": (0.02, 0.03, 0.54, 0.56),
    "instructions": (0.56, 0.03, 0.98, 0.56),
    "packet": (0.02, 0.60, 0.54, 0.96),
    "vial_label": (0.56, 0.60, 0.98, 0.96),
}

VARIANTS = {
    "medkit": {
        "lid_rgb": (173, 70, 26),
        "ink": (236, 226, 198),
        "title": "ИНДИВИДУАЛЬНАЯ",
        "sub": "АПТЕЧКА · № 01",
        "code": "ГОСТ 23267-78",
        "packet_title": "ПАКЕТ ПЕРВОЙ ПОМОЩИ",
        "packet_sub": "ПЕРЕВЯЗОЧНЫЙ · СТЕРИЛЬНО",
        "vial": "РАСТВОР 2%",
    },
    "army_medkit": {
        "lid_rgb": (37, 84, 133),
        "ink": (234, 226, 200),
        "title": "АРМЕЙСКАЯ",
        "sub": "БОЕВОЙ КОМПЛЕКТ · № 02",
        "code": "ТУ 9398-042",
        "packet_title": "ИПП-1М  АРМЕЙСКИЙ",
        "packet_sub": "ГЕМОСТАТИК · СТЕРИЛЬНО",
        "vial": "СТИМУЛ. Б-4",
    },
    "sci_medkit": {
        "lid_rgb": (178, 143, 35),
        "ink": (44, 46, 36),
        "title": "НАУЧНАЯ",
        "sub": "СПЕЦКОМПЛЕКТ · № 03",
        "code": "НИИ-МЕД № 14",
        "packet_title": "БИО-ДЕЗИНФЕКТОР",
        "packet_sub": "СОРБЕНТ-ГЕЛЬ · СТЕРИЛЬНО",
        "vial": "РАД-БЛОК",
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


def _scratches(pixels, seed, count, bright=0.96, dark=0.60, alpha=24, length=(6, 40)):
    rng = np.random.default_rng(seed)
    h, w = pixels.shape[:2]
    base = Image.fromarray(np.clip(pixels * 255.0, 0, 255).astype(np.uint8), mode="RGB").convert("RGBA")
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    for _ in range(count):
        x = rng.uniform(0, w)
        y = rng.uniform(0, h)
        ang = rng.uniform(0, np.pi)
        ln = rng.uniform(*length)
        x2 = x + np.cos(ang) * ln
        y2 = y + np.sin(ang) * ln
        c = int((bright if rng.random() < 0.65 else dark) * 255)
        a = int(rng.uniform(alpha * 0.4, alpha))
        draw.line((x, y, x2, y2), fill=(c, c, c, a), width=1)
    merged = Image.alpha_composite(base, layer).convert("RGB")
    return np.asarray(merged, dtype=np.float64) / 255.0


def build_common_plates():
    # Molded polypropylene micro-pebble grain
    grain = _fbm_periodic(512, 512, 48, 48, 401, 3)
    macro = _fbm_periodic(512, 512, 8, 8, 402, 3)
    val = 0.88 + 0.08 * (grain - 0.5) + 0.06 * (macro - 0.5)
    rgb = _scratches(np.dstack([val, val, val]), 403, 140, bright=0.98, dark=0.68, alpha=22)
    _save("plastic.png", rgb)

    # Brushed metal / blister foil
    streak = _fbm_periodic(256, 256, 4, 48, 411, 3)
    fine = _fbm_periodic(256, 256, 32, 32, 412, 2)
    val_m = 0.87 + 0.10 * (streak - 0.5) + 0.05 * (fine - 0.5)
    rgb_m = _scratches(np.dstack([val_m, val_m, val_m]), 413, 90, bright=1.0, dark=0.62, alpha=24)
    _save("metal.png", rgb_m)

    # Waxed medical paper / cloth
    weave = _fbm_periodic(256, 256, 42, 42, 421, 3)
    val_p = 0.89 + 0.08 * (weave - 0.5)
    _save("paper.png", np.dstack([val_p, val_p, val_p]))


def build_variant_atlas(kit: str, spec: dict):
    w, h = 1024, 512
    # Start with neutral grain so lid background blends cleanly
    img = Image.new("RGB", (w, h), (196, 192, 180))
    draw = ImageDraw.Draw(img)

    # 1) Lid silkscreen panel (uses neutral white base; vertex color tints plastic? Wait:
    # details material has neutral vertex color ~0.96, so lid_label paints the exact lid hue!)
    lx0, ly0, lx1, ly1 = [int(v * s) for v, s in zip(ATLAS_RECTS["lid_label"], (w, h, w, h))]
    lid_rgb = spec["lid_rgb"]
    ink = spec["ink"]
    rim = tuple(max(0, c - 46) for c in lid_rgb)
    draw.rectangle((lx0, ly0, lx1, ly1), fill=lid_rgb)
    draw.rounded_rectangle((lx0 + 10, ly0 + 10, lx1 - 10, ly1 - 10), 14, outline=rim, width=4)

    # Medical cross on left + vertical separator
    cx = lx0 + 96
    cy = (ly0 + ly1) // 2
    draw.rectangle((cx - 18, cy - 58, cx + 18, cy + 58), fill=ink)
    draw.rectangle((cx - 58, cy - 18, cx + 58, cy + 18), fill=ink)
    draw.line((lx0 + 178, ly0 + 36, lx0 + 178, ly1 - 36), fill=ink, width=3)

    tx = lx0 + 204
    max_tw = (lx1 - 22) - tx
    title_size = 34
    while title_size > 18:
        tf = _font(title_size, bold=True)
        bbox = draw.textbbox((0, 0), spec["title"], font=tf)
        if bbox[2] - bbox[0] <= max_tw:
            break
        title_size -= 2
    draw.text((tx, ly0 + 32), "АИ-2", font=_font(76, bold=True, mono=True), fill=ink)
    draw.text((tx, ly0 + 124 + (34 - title_size) // 2), spec["title"], font=_font(title_size, bold=True), fill=ink)
    draw.text((tx, ly0 + 170), spec["sub"], font=_font(20, bold=False, mono=True), fill=ink)
    draw.text((tx, ly0 + 206), spec["code"], font=_font(16, bold=False, mono=True), fill=ink)

    # Subtle silkscreen wear
    rng = np.random.default_rng(700 + hash(kit) % 97)
    for _ in range(28):
        sx = int(rng.integers(lx0 + 16, lx1 - 24))
        sy = int(rng.integers(ly0 + 16, ly1 - 16))
        draw.line((sx, sy, sx + int(rng.integers(4, 18)), sy + int(rng.integers(-2, 3))),
                  fill=lid_rgb, width=2)

    # 2) Inner paper instruction leaflet (seen when lid opens 112 deg!)
    ix0, iy0, ix1, iy1 = [int(v * s) for v, s in zip(ATLAS_RECTS["instructions"], (w, h, w, h))]
    draw.rectangle((ix0, iy0, ix1, iy1), fill=(224, 217, 196), outline=(145, 138, 120), width=3)
    draw.rectangle((ix0 + 10, iy0 + 10, ix1 - 10, iy1 - 10), outline=(110, 106, 94), width=2)
    draw.text((ix0 + 22, iy0 + 20), "ПАМЯТКА АПТЕЧКИ АИ-2", font=_font(24, bold=True), fill=(42, 44, 40))
    draw.line((ix0 + 22, iy0 + 52, ix1 - 22, iy0 + 52), fill=(80, 82, 76), width=2)
    lines = [
        "1. ПРОТИВОБОЛЕВОЕ (ШПРИЦ-ТЮБИК)",
        "2. РАДИОЗАЩИТНОЕ СР-ВО № 1",
        "3. ПРОТИВОБАКТЕРИАЛЬНОЕ № 2",
        "4. ТАБЛЕТИР. СРЕДСТВО (ГН. 3)",
        "5. ПРОТИВОРВОТНОЕ / СОРБЕНТ",
        "6. ПЕРЕВЯЗ. ПАКЕТ / АНТИСЕПТ.",
    ]
    for idx, line in enumerate(lines):
        draw.text((ix0 + 22, iy0 + 64 + idx * 28), line,
                  font=_font(16, bold=False, mono=True), fill=(54, 56, 50))
    # Small blue stamp
    draw.rounded_rectangle((ix1 - 122, iy1 - 54, ix1 - 22, iy1 - 18), 6, outline=(52, 78, 126), width=2)
    draw.text((ix1 - 112, iy1 - 46), "ОТК-14", font=_font(18, bold=True, mono=True), fill=(52, 78, 126))

    # 3) Sterile packet print inside tray
    px0, py0, px1, py1 = [int(v * s) for v, s in zip(ATLAS_RECTS["packet"], (w, h, w, h))]
    draw.rectangle((px0, py0, px1, py1), fill=(214, 206, 184), outline=(156, 148, 130), width=3)
    draw.rectangle((px0 + 18, py0 + 22, px1 - 18, py0 + 48), fill=(150, 50, 42))
    draw.text((px0 + 28, py0 + 24), spec["packet_title"], font=_font(22, bold=True), fill=(238, 232, 218))
    draw.text((px0 + 26, py0 + 68), spec["packet_sub"], font=_font(20, bold=True, mono=True), fill=(48, 50, 46))
    draw.text((px0 + 26, py0 + 104), "ВСКРЫТЬ ПО НАДРЕЗУ", font=_font(18, bold=False, mono=True), fill=(88, 84, 74))

    # 4) Vial wrap label
    vx0, vy0, vx1, vy1 = [int(v * s) for v, s in zip(ATLAS_RECTS["vial_label"], (w, h, w, h))]
    draw.rectangle((vx0, vy0, vx1, vy1), fill=(224, 220, 206), outline=(110, 108, 100), width=3)
    draw.rectangle((vx0 + 10, vy0 + 14, vx1 - 10, vy0 + 42), fill=(142, 48, 42))
    draw.text((vx0 + 24, vy0 + 64), spec["vial"], font=_font(34, bold=True, mono=True), fill=(36, 38, 36))
    draw.text((vx0 + 24, vy0 + 114), "5 МЛ · СЕР. 07", font=_font(22, bold=False, mono=True), fill=(72, 70, 64))

    # Fine molded grain & wear across the atlas
    arr = np.asarray(img, dtype=np.float64) / 255.0
    grain = _fbm_periodic(w, h, 48, 24, 801, 3)
    arr *= 0.94 + 0.08 * grain[..., None]
    arr = _scratches(arr, 809, 130, bright=0.95, dark=0.55, alpha=26, length=(6, 34))
    _save(f"{kit}_details.png", arr)


def build_all():
    build_common_plates()
    for kit, spec in VARIANTS.items():
        build_variant_atlas(kit, spec)
    print(f"Generated AI-2 textures in {OUT}")


if __name__ == "__main__":
    build_all()
