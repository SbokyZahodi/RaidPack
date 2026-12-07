"""Procedural material plates for the high-poly Pisklya detector.

The colour of painted and metal parts is carried by per-vertex colours in the
mesh; these plates only add micro-relief (cast grain, rubber pores, brushed
metal, brass patina).  The details plate holds the printed decals.
"""

from __future__ import annotations

import math
import os
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
OUT = HERE / "out" / "textures"

SHELL = 1024
RUBBER = 512
METAL = 1024
BRASS = 512
LENS = 512
DETAILS = (2048, 1024)


# ---------------------------------------------------------------------------
# periodic noise
# ---------------------------------------------------------------------------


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


def _gray(w, h, value):
    return np.full((h, w, 3), value, dtype=np.float64)


def _save(name, pixels, scale=255.0, size=None):
    OUT.mkdir(parents=True, exist_ok=True)
    pixels = np.asarray(pixels, dtype=np.float64)
    if pixels.ndim == 2:
        pixels = np.dstack([pixels, pixels, pixels])
    image = Image.fromarray(np.clip(pixels * scale, 0, 255).astype(np.uint8), mode="RGB")
    if size:
        image = image.resize(size, Image.Resampling.LANCZOS)
    image.save(OUT / name)
    return image


def _font(size, bold=True):
    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    names = ("segoeuib.ttf", "arialbd.ttf", "tahomabd.ttf") if bold else (
        "segoeui.ttf", "arial.ttf", "tahoma.ttf")
    for name in names:
        path = fonts / name
        if path.exists():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


def _scratches(image, seed, count, brightness, dark=0.0, alpha=42, length=(4, 48)):
    """Draw thin irregular scratches; all coordinates are inside one tile."""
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


# ---------------------------------------------------------------------------
# material plates
# ---------------------------------------------------------------------------


def shell_plate():
    w = h = SHELL
    coarse = _fbm_periodic(w, h, 4, 4, 9101, 4)
    medium = _fbm_periodic(w, h, 22, 22, 9107, 3)
    fine = _fbm_periodic(w, h, 150, 150, 9113, 2)
    pixels = 0.89 + 0.055 * (coarse - 0.5) + 0.028 * (medium - 0.5)
    pixels += 0.018 * (fine - 0.5)
    # sparse cast pores and tiny pits
    rng = np.random.default_rng(9121)
    pits = rng.random((h, w))
    pixels -= (pits > 0.9985) * rng.uniform(0.05, 0.16, (h, w))
    pits2 = rng.random((h, w))
    pixels += (pits2 > 0.999) * rng.uniform(0.02, 0.07, (h, w))
    # faint sweep marks from the sand cast / paint brush
    yy, xx = np.mgrid[0:h, 0:w]
    sweep = 0.5 + 0.5 * np.sin(xx * 0.021 + _fbm_periodic(w, h, 8, 4, 9131, 3) * 9.0)
    pixels += 0.012 * (sweep - 0.5)
    pixels = _scratches(pixels, 9137, 70, 0.55, alpha=30, length=(8, 84))
    pixels = _soften(pixels, 0.22)
    return _save("shell.png", pixels)


def rubber_plate():
    w = h = RUBBER
    coarse = _fbm_periodic(w, h, 10, 10, 9203, 3)
    grain = _fbm_periodic(w, h, 64, 64, 9209, 3)
    micro = _fbm_periodic(w, h, 220, 220, 9217, 2)
    pixels = 0.78 + 0.18 * (grain - 0.5) + 0.10 * (coarse - 0.5)
    pixels += 0.055 * (micro - 0.5)
    rng = np.random.default_rng(9221)
    pores = rng.random((h, w))
    pixels -= (pores > 0.994) * rng.uniform(0.08, 0.22, (h, w))
    pixels = _soften(pixels, 0.3)
    return _save("rubber.png", pixels)


def metal_plate():
    w = h = METAL
    broad = _fbm_periodic(w, h, 5, 5, 9301, 3)
    # brushed streaks run along U; the geometry changes direction per part
    streak = _fbm_periodic(w, h, 2, 220, 9307, 3)
    fine = _fbm_periodic(w, h, 180, 180, 9311, 2)
    pixels = 0.80 + 0.11 * (streak - 0.5) + 0.08 * (broad - 0.5)
    pixels += 0.035 * (fine - 0.5)
    pixels = _scratches(pixels, 9319, 95, 0.7, alpha=38, length=(16, 160))
    pixels = _scratches(pixels, 9323, 40, 0.22, alpha=30, length=(8, 96))
    pixels = _soften(pixels, 0.28)
    return _save("metal.png", pixels)


def brass_plate():
    w = h = BRASS
    patina = _fbm_periodic(w, h, 4, 4, 9401, 4)
    grain = _fbm_periodic(w, h, 80, 80, 9407, 3)
    pits = _fbm_periodic(w, h, 240, 240, 9413, 2)
    pixels = 0.83 + 0.10 * (grain - 0.5) + 0.08 * (patina - 0.5)
    pixels += 0.035 * (pits - 0.5)
    # soft polishing arcs
    yy, xx = np.mgrid[0:h, 0:w]
    arc = 0.5 + 0.5 * np.sin(np.hypot(xx - w * .5, yy - h * .5) * 0.11 + patina * 7.0)
    pixels += 0.014 * (arc - 0.5)
    pixels = _scratches(pixels, 9421, 55, 0.62, alpha=34, length=(10, 90))
    pixels = _soften(pixels, 0.35)
    return _save("brass.png", pixels)


def lens_plate():
    w = h = LENS
    yy, xx = np.mgrid[0:h, 0:w]
    nx = (xx - (w - 1) * .5) / (w * .5)
    ny = (yy - (h - 1) * .5) / (h * .5)
    radius = np.clip(np.hypot(nx, ny), 0.0, 1.0)
    core = np.clip(1.0 - radius, 0.0, 1.0) ** 0.55
    pixels = np.dstack([
        110 + core * 145,
        48 + core * 148,
        12 + core * 92,
    ])
    # concentric Fresnel rings
    ring = 0.5 + 0.5 * np.cos(radius * 40.0)
    pixels += (ring - 0.5)[..., None] * np.array([11.0, 8.0, 4.0])
    # glass bubbles and a highlight
    rng = np.random.default_rng(9503)
    bubbles = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    bd = ImageDraw.Draw(bubbles)
    for _ in range(130):
        r = rng.uniform(1.0, 5.0)
        x = rng.uniform(0, w)
        y = rng.uniform(0, h)
        a = int(rng.uniform(18, 72))
        bd.ellipse((x - r, y - r, x + r, y + r), fill=(255, 238, 195, a))
    pixels = np.asarray(Image.alpha_composite(
        Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), mode="RGB").convert("RGBA"),
        bubbles).convert("RGB"), dtype=np.float64)
    glow = np.exp(-(((xx - w * .36) ** 2 + (yy - h * .28) ** 2) / (w * .17) ** 2))
    pixels += glow[..., None] * np.array([65.0, 48.0, 22.0])
    rim = np.clip((radius - .82) / .18, 0, 1)
    pixels *= (1.0 - .45 * rim)[..., None]
    pixels = _soften(pixels, 0.35)
    return _save("lens.png", pixels)


# ---------------------------------------------------------------------------
# details atlas
# ---------------------------------------------------------------------------

DETAIL_SIZE = (2048, 1024)
RECTS = {
    "stencil": (0, 0, 1024, 256),
    "service_label": (0, 256, 1024, 512),
    "hazard": (0, 544, 1024, 672),
    "led_labels": (0, 832, 512, 1024),
    "serial": (0, 672, 512, 800),
    "dial": (512, 832, 1024, 1024),
    "led_green": (1056, 544, 1184, 672),
    "led_red": (1216, 544, 1344, 672),
    "led_amber": (1376, 544, 1504, 672),
    "mod_badge": (1056, 704, 1504, 864),
    "mod_label": (1536, 704, 2016, 880),
}


def atlas_uv(name, u, v):
    x0, y0, x1, y1 = RECTS[name]
    return ((x0 + u * (x1 - x0)) / DETAIL_SIZE[0],
            1.0 - (y0 + v * (y1 - y0)) / DETAIL_SIZE[1])


def _noise_fill(target, box, base, spread, seed):
    x0, y0, x1, y1 = box
    rng = np.random.default_rng(seed)
    sy, sx = max(2, (y1 - y0) // 6), max(2, (x1 - x0) // 6)
    small = rng.random((sy, sx))
    pixels = np.clip(small[..., None] * spread + np.asarray(base), 0, 255).astype(np.uint8)
    tile = Image.fromarray(pixels, mode="RGB").resize((x1 - x0, y1 - y0),
                                                     Image.Resampling.BICUBIC)
    target.paste(tile, (x0, y0))


def _details_plate():
    w, h = DETAIL_SIZE
    image = Image.new("RGB", (w, h), (28, 30, 26))
    draw = ImageDraw.Draw(image)

    # stencil plate ---------------------------------------------------------
    x0, y0, x1, y1 = RECTS["stencil"]
    _noise_fill(image, (x0, y0, x1, y1), (198, 192, 168), 26, 9601)
    plate = image.crop((x0, y0, x1, y1))
    pd = ImageDraw.Draw(plate)
    pd.rectangle((0, 0, x1 - x0 - 1, y1 - y0 - 1), outline=(92, 88, 74), width=4)
    pd.line((12, y1 - y0 - 12, x1 - x0 - 12, y1 - y0 - 12), fill=(154, 148, 126), width=2)
    font_big = _font(112)
    font_small = _font(50, bold=False)
    text = "ПИСКЛЯ"
    pd.text((40 + 3, 18 + 3), text, font=font_big, fill=(224, 220, 198))
    pd.text((40, 18), text, font=font_big, fill=(36, 38, 32))
    pd.text((x1 - x0 - 245 + 2, 48 + 2), "П-01М", font=font_small, fill=(226, 222, 200))
    pd.text((x1 - x0 - 245, 48), "П-01М", font=font_small, fill=(44, 46, 38))
    pd.text((42, 174), "ПОЛЕВОЙ ДЕТЕКТОР · МОД", font=_font(28, bold=False), fill=(78, 76, 62))
    image.paste(plate, (x0, y0))

    # service label ---------------------------------------------------------
    x0, y0, x1, y1 = RECTS["service_label"]
    _noise_fill(image, (x0, y0, x1, y1), (202, 196, 172), 24, 9611)
    label = image.crop((x0, y0, x1, y1))
    ld = ImageDraw.Draw(label)
    ld.rectangle((0, 0, x1 - x0 - 1, y1 - y0 - 1), outline=(64, 62, 52), width=4)
    ld.rectangle((14, 14, x1 - x0 - 15, y1 - y0 - 15), outline=(146, 140, 120), width=2)
    lf = _font(48)
    lf_small = _font(36, bold=False)
    ld.text((30, 24), "ИНВ. № 447-М", font=lf, fill=(44, 46, 38))
    ld.text((30, 82), "ПАССИВ 24/7", font=lf_small, fill=(58, 60, 50))
    ld.text((30, 132), "НЕ ВСКРЫВАТЬ", font=lf_small, fill=(112, 48, 38))
    ld.text((30, 182), "32 м · ±1%", font=lf_small, fill=(58, 60, 50))
    ld.line((30, y1 - y0 - 30, x1 - x0 - 34, y1 - y0 - 30), fill=(126, 122, 106), width=2)
    image.paste(label, (x0, y0))

    # hazard ----------------------------------------------------------------
    x0, y0, x1, y1 = RECTS["hazard"]
    hz = Image.new("RGB", (x1 - x0, y1 - y0), (196, 166, 44))
    hd = ImageDraw.Draw(hz)
    for offset in range(-(y1 - y0), (x1 - x0) + (y1 - y0), 44):
        hd.polygon([(offset, y1 - y0), (offset + 22, y1 - y0),
                    (offset + 22 + (y1 - y0), 0), (offset + (y1 - y0), 0)],
                   fill=(34, 34, 32))
    chips = Image.new("RGBA", hz.size, (0, 0, 0, 0))
    cd = ImageDraw.Draw(chips)
    rng = np.random.default_rng(9621)
    for _ in range(60):
        cx = rng.uniform(0, x1 - x0)
        cy = rng.uniform(0, y1 - y0)
        r = rng.uniform(2, 12)
        cd.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(150, 140, 112, int(rng.uniform(70, 150))))
    hz = Image.alpha_composite(hz.convert("RGBA"), chips).convert("RGB")
    image.paste(hz, (x0, y0))

    # led labels ------------------------------------------------------------
    x0, y0, x1, y1 = RECTS["led_labels"]
    ld = ImageDraw.Draw(image)
    ld.rectangle((x0, y0, x1 - 1, y1 - 1), fill=(24, 26, 24))
    ld.rectangle((x0 + 4, y0 + 4, x1 - 5, y1 - 5), outline=(52, 56, 52), width=2)
    ld.text((x0 + 26, y0 + 28), "ПИТ", font=_font(44), fill=(214, 208, 186))
    ld.text((x0 + 230, y0 + 28), "ИМП", font=_font(44), fill=(214, 208, 186))

    # serial plate ----------------------------------------------------------
    x0, y0, x1, y1 = RECTS["serial"]
    _noise_fill(image, (x0, y0, x1, y1), (188, 156, 82), 32, 9631)
    ser = image.crop((x0, y0, x1, y1))
    sd = ImageDraw.Draw(ser)
    sd.rectangle((0, 0, x1 - x0 - 1, y1 - y0 - 1), outline=(96, 76, 32), width=4)
    sd.text((22, 16), "П-01М", font=_font(58), fill=(58, 48, 22))
    sd.text((22, 80), "9 В · 32 МГЦ", font=_font(28, bold=False), fill=(78, 62, 28))
    image.paste(ser, (x0, y0))

    # dial plate ------------------------------------------------------------
    x0, y0, x1, y1 = RECTS["dial"]
    dd = ImageDraw.Draw(image)
    dd.rectangle((x0, y0, x1 - 1, y1 - 1), fill=(26, 28, 26))
    dd.rectangle((x0 + 4, y0 + 4, x1 - 5, y1 - 5), outline=(62, 66, 60), width=2)
    dd.text((x0 + 26, y0 + 20), "НАСТРОЙКА", font=_font(34), fill=(212, 208, 190))
    dd.text((x0 + 26, y0 + 66), "0        5        10", font=_font(28, bold=False), fill=(178, 176, 160))

    # modification badge ----------------------------------------------------
    x0, y0, x1, y1 = RECTS["mod_badge"]
    _noise_fill(image, (x0, y0, x1, y1), (92, 96, 98), 22, 9647)
    badge = image.crop((x0, y0, x1, y1))
    bd = ImageDraw.Draw(badge)
    bd.rectangle((0, 0, x1 - x0 - 1, y1 - y0 - 1), outline=(38, 42, 43), width=4)
    bd.rectangle((10, 10, x1 - x0 - 11, y1 - y0 - 11), outline=(138, 144, 143), width=2)
    bd.text((28, 20), "МОД", font=_font(54), fill=(228, 230, 220))
    bd.text((28, 82), "П-01М · ПАССИВ", font=_font(30, bold=False), fill=(198, 204, 196))
    image.paste(badge, (x0, y0))

    # passive module cap ----------------------------------------------------
    x0, y0, x1, y1 = RECTS["mod_label"]
    _noise_fill(image, (x0, y0, x1, y1), (38, 43, 40), 18, 9653)
    cap = image.crop((x0, y0, x1, y1))
    cd = ImageDraw.Draw(cap)
    cd.rectangle((0, 0, x1 - x0 - 1, y1 - y0 - 1), outline=(104, 112, 106), width=3)
    cd.text((22, 12), "ПАССИВНЫЙ БЛОК", font=_font(34), fill=(196, 214, 190))
    cd.text((22, 64), "П-01М · 32 МГЦ", font=_font(28, bold=False), fill=(154, 186, 150))
    cd.line((22, y1 - y0 - 22, x1 - x0 - 24, y1 - y0 - 22), fill=(92, 130, 94), width=2)
    image.paste(cap, (x0, y0))

    # led dots --------------------------------------------------------------
    for name, colour in (("led_green", (96, 255, 130)), ("led_red", (255, 78, 58)),
                         ("led_amber", (255, 188, 72))):
        x0, y0, x1, y1 = RECTS[name]
        dd = ImageDraw.Draw(image)
        dd.rectangle((x0, y0, x1 - 1, y1 - 1), fill=(10, 12, 10))
        cx, cy = (x0 + x1) / 2, (y0 + y1) / 2
        r = (x1 - x0) * .38
        dd.ellipse((cx - r, cy - r, cx + r, cy + r), fill=colour)
        dd.ellipse((cx - r * .45, cy - r * .55, cx + r * .1, cy - r * .1),
                   fill=tuple(min(255, c + 80) for c in colour))

    # faint paper grain over the whole plate
    grain = np.asarray(image, dtype=np.float64)
    rng = np.random.default_rng(9641)
    grain += rng.normal(0, 2.0, (h, w, 1))
    image = Image.fromarray(np.clip(grain, 0, 255).astype(np.uint8), mode="RGB")
    return image


def details_plate():
    return _details_plate()


def build_all():
    shell_plate()
    rubber_plate()
    metal_plate()
    brass_plate()
    lens_plate()
    details_plate().save(OUT / "details.png")
    print("textures:", OUT)


if __name__ == "__main__":
    build_all()



