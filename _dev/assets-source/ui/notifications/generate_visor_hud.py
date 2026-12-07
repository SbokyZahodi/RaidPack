"""Generate smooth, bloom-baked visor HUD assets for Project Y notifications.

Outputs white-alpha RGBA PNGs + .mcmeta into:
  mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/notifications/

Optional --preview renders offline 1920x1080 composites onto real gameplay frames
in the conversation scratch directory so edge smoothing, spacing, and tilt can be
verified visually before touching Java or building the mod.

Rebuild assets:
  py -3 _dev/assets-source/ui/notifications/generate_visor_hud.py
"""
from __future__ import annotations

import argparse
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[3]
DEST = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/notifications"
MCMETA = '{"texture":{"blur":true,"clamp":true}}\n'


def add_phosphor_bloom(mask_img: Image.Image, core_aa_radius: float,
                       glow_radius: float, glow_strength: float,
                       core_gain: float = 1.0) -> Image.Image:
    """Turn a white-alpha mask into a pre-antialiased phosphor sprite with Gaussian bloom.

    A gentle core blur before downsampling removes binary stair-stepping when the
    HUD sprite is tilted ~4 degrees in-game.
    """
    soft_core = mask_img.filter(ImageFilter.GaussianBlur(radius=core_aa_radius)) if core_aa_radius > 0 else mask_img
    alpha = np.array(soft_core.split()[3], dtype=np.float32) / 255.0

    glow_img = mask_img.filter(ImageFilter.GaussianBlur(radius=glow_radius))
    glow_alpha = np.array(glow_img.split()[3], dtype=np.float32) / 255.0

    wide_img = mask_img.filter(ImageFilter.GaussianBlur(radius=glow_radius * 2.4))
    wide_alpha = np.array(wide_img.split()[3], dtype=np.float32) / 255.0

    combined = np.clip(
        alpha * core_gain + glow_alpha * glow_strength + wide_alpha * (glow_strength * 0.52),
        0.0,
        1.0,
    )
    out = np.zeros((mask_img.height, mask_img.width, 4), dtype=np.uint8)
    out[..., 0] = 255
    out[..., 1] = 255
    out[..., 2] = 255
    out[..., 3] = np.round(combined * 255.0).astype(np.uint8)
    return Image.fromarray(out, mode="RGBA")


def build_haze(width: int = 512, height: int = 256) -> Image.Image:
    """Soft, edge-free optical shadow haze using a superellipse exponential falloff."""
    y, x = np.mgrid[0:height, 0:width].astype(np.float32)
    nx = np.abs((x + 0.5) / width - 0.5) * 2.0
    ny = np.abs((y + 0.5) / height - 0.5) * 2.0
    dist = np.power(np.power(nx, 2.5) + np.power(ny, 2.5), 1.0 / 2.5)
    falloff = np.exp(-2.8 * (dist ** 2.0))
    edge_taper = np.clip((1.0 - dist) / 0.25, 0.0, 1.0)
    edge_taper = edge_taper * edge_taper * (3.0 - 2.0 * edge_taper)
    alpha = np.clip(falloff * edge_taper, 0.0, 1.0)

    out = np.zeros((height, width, 4), dtype=np.uint8)
    out[..., 0] = 255
    out[..., 1] = 255
    out[..., 2] = 255
    out[..., 3] = np.round(alpha * 255.0).astype(np.uint8)
    return Image.fromarray(out, mode="RGBA")


def build_corners(cell: int = 128) -> Image.Image:
    """2x2 sprite sheet (256x256) of smooth anti-aliased corner brackets with phosphor bloom."""
    ss = 4
    w = cell * ss
    pad = 28 * ss
    arm = 64 * ss
    thick = 6.4 * ss

    tl_mask = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    draw = ImageDraw.Draw(tl_mask)
    draw.rounded_rectangle((pad, pad, pad + arm, pad + thick), radius=thick * 0.48, fill=(255, 255, 255, 255))
    draw.rounded_rectangle((pad, pad, pad + thick, pad + arm), radius=thick * 0.48, fill=(255, 255, 255, 255))

    tl_glow = add_phosphor_bloom(
        tl_mask,
        core_aa_radius=1.5 * ss,
        glow_radius=9.0 * ss,
        glow_strength=0.76,
        core_gain=0.98,
    )
    tl = tl_glow.convert("RGBa").resize((cell, cell), Image.Resampling.LANCZOS).convert("RGBA")

    sheet = Image.new("RGBA", (cell * 2, cell * 2), (0, 0, 0, 0))
    sheet.paste(tl, (0, 0))
    sheet.paste(tl.transpose(Image.Transpose.FLIP_LEFT_RIGHT), (cell, 0))
    sheet.paste(tl.transpose(Image.Transpose.FLIP_TOP_BOTTOM), (0, cell))
    sheet.paste(tl.transpose(Image.Transpose.ROTATE_180), (cell, cell))
    return sheet


def build_arc_pair(width: int = 112, height: int = 256) -> tuple[Image.Image, Image.Image]:
    """Curved left visor decay arc: 16 smooth anti-aliased radial ticks with phosphor aura."""
    ss = 4
    w = width * ss
    h = height * ss

    y_pad = 16.0 * ss
    half_chord = (h - 2.0 * y_pad) * 0.5
    bulge = 34.0 * ss
    radius = (half_chord * half_chord + bulge * bulge) / (2.0 * bulge)
    x_ends = 76.0 * ss
    x_peak = x_ends - bulge
    cx = x_peak + radius
    cy = h * 0.5

    half_angle = math.asin(min(0.98, half_chord / radius))
    top_ang = math.pi + half_angle
    bot_ang = math.pi - half_angle
    span = top_ang - bot_ang

    ticks = 16
    step = span / ticks
    tick_span = step * 0.54
    r_in = radius - 8.4 * ss
    r_out = radius + 8.4 * ss

    mask = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw = ImageDraw.Draw(mask)

    for i in range(ticks):
        a0 = bot_ang + i * step + (step - tick_span) * 0.5
        a1 = a0 + tick_span
        pts = [
            (cx + r_in * math.cos(a0), cy + r_in * math.sin(a0)),
            (cx + r_out * math.cos(a0), cy + r_out * math.sin(a0)),
            (cx + r_out * math.cos(a1), cy + r_out * math.sin(a1)),
            (cx + r_in * math.cos(a1), cy + r_in * math.sin(a1)),
        ]
        draw.polygon(pts, fill=(255, 255, 255, 255))

    lit_aura = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    adraw = ImageDraw.Draw(lit_aura)
    segs = 64
    for i in range(segs):
        a0 = bot_ang + span * i / segs
        a1 = bot_ang + span * (i + 1) / segs
        pts = [
            (cx + (radius - 3.2 * ss) * math.cos(a0), cy + (radius - 3.2 * ss) * math.sin(a0)),
            (cx + (radius + 3.2 * ss) * math.cos(a0), cy + (radius + 3.2 * ss) * math.sin(a0)),
            (cx + (radius + 3.2 * ss) * math.cos(a1), cy + (radius + 3.2 * ss) * math.sin(a1)),
            (cx + (radius - 3.2 * ss) * math.cos(a1), cy + (radius - 3.2 * ss) * math.sin(a1)),
        ]
        adraw.polygon(pts, fill=(255, 255, 255, 130))
    lit_aura = lit_aura.filter(ImageFilter.GaussianBlur(radius=11.0 * ss))

    track_soft = mask.filter(ImageFilter.GaussianBlur(radius=1.1 * ss))
    lit_bloom = add_phosphor_bloom(
        mask,
        core_aa_radius=1.2 * ss,
        glow_radius=6.4 * ss,
        glow_strength=0.78,
        core_gain=0.98,
    )
    lit_full = Image.alpha_composite(lit_aura, lit_bloom)

    track = track_soft.convert("RGBa").resize((width, height), Image.Resampling.LANCZOS).convert("RGBA")
    lit = lit_full.convert("RGBa").resize((width, height), Image.Resampling.LANCZOS).convert("RGBA")
    return track, lit


def build_wave(size: int = 128) -> Image.Image:
    """7-bar symmetrical radio waveform icon with soft anti-aliased core and bloom."""
    ss = 4
    w = size * ss
    bars = [
        (16, 14),
        (30, 30),
        (44, 50),
        (58, 76),
        (72, 50),
        (86, 30),
        (100, 14),
    ]
    bar_w = 7.8 * ss
    cy = (size * 0.5) * ss
    mask = Image.new("RGBA", (w, w), (0, 0, 0, 0))
    draw = ImageDraw.Draw(mask)
    for bx, bh in bars:
        x0 = (bx + 6) * ss - bar_w * 0.5
        x1 = x0 + bar_w
        y0 = cy - (bh * 0.5) * ss
        y1 = cy + (bh * 0.5) * ss
        draw.rounded_rectangle((x0, y0, x1, y1), radius=bar_w * 0.5, fill=(255, 255, 255, 255))

    bloom = add_phosphor_bloom(
        mask,
        core_aa_radius=1.1 * ss,
        glow_radius=6.5 * ss,
        glow_strength=0.68,
        core_gain=0.98,
    )
    return bloom.convert("RGBa").resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")


def tint(img: Image.Image, rgb: tuple[int, int, int], alpha_mul: float = 1.0) -> Image.Image:
    arr = np.array(img, dtype=np.float32)
    arr[..., 0] = rgb[0]
    arr[..., 1] = rgb[1]
    arr[..., 2] = rgb[2]
    arr[..., 3] = np.clip(arr[..., 3] * alpha_mul, 0.0, 255.0)
    return Image.fromarray(arr.astype(np.uint8), mode="RGBA")


def render_preview(preview_dir: Path, dark_rain_src: Path) -> None:
    """Composite onto the latest dark rain frame to check smoothed brackets, spacing, and arc."""
    preview_dir.mkdir(parents=True, exist_ok=True)
    if not dark_rain_src.exists():
        return
    haze_tex = Image.open(DEST / "visor_haze.png").convert("RGBA")
    corners_tex = Image.open(DEST / "visor_corners.png").convert("RGBA")
    arc_track_tex = Image.open(DEST / "visor_arc_track.png").convert("RGBA")
    arc_lit_tex = Image.open(DEST / "visor_arc_lit.png").convert("RGBA")
    wave_tex = Image.open(DEST / "visor_wave.png").convert("RGBA")

    scale = 1920.0 / 872.0

    def px(v: float) -> int:
        return round(v * scale)

    font_path = Path("C:/Windows/Fonts/segoeui.ttf")
    font_bold_path = Path("C:/Windows/Fonts/seguisb.ttf")
    font_title = ImageFont.truetype(str(font_bold_path if font_bold_path.exists() else font_path), px(11.0))
    font_meta = ImageFont.truetype(str(font_path), px(8.4))

    amber = (255, 193, 94)
    ivory = (245, 241, 230)
    muted = (184, 188, 183)
    haze_rgb = (6, 8, 9)

    img = Image.open(dark_rain_src).convert("RGBA")
    # Patch bottom-left above rings cleanly
    patch = img.crop((0, int(img.height * 0.56), int(img.width * 0.30), int(img.height * 0.72)))
    img.paste(patch, (0, int(img.height * 0.72)))

    left, bottom, width, height = 22.0, 424.0, 192.0, 46.0
    margin = 40.0
    layer = Image.new("RGBA", (px(width + 2 * margin), px(height + 2 * margin)), (0, 0, 0, 0))
    ox, oy = margin, margin

    haze = tint(haze_tex, haze_rgb, 0.72).resize((px(width + 44), px(height + 36)), Image.Resampling.LANCZOS)
    layer.alpha_composite(haze, (px(ox - 22), px(oy - 18)))

    csize = px(18.0)
    cs = tint(corners_tex, amber, 0.90)
    off = 2.5
    layer.alpha_composite(cs.crop((0, 0, 128, 128)).resize((csize, csize), Image.Resampling.LANCZOS), (px(ox - off), px(oy - off)))
    layer.alpha_composite(cs.crop((128, 0, 256, 128)).resize((csize, csize), Image.Resampling.LANCZOS), (px(ox + width + off) - csize, px(oy - off)))
    layer.alpha_composite(cs.crop((0, 128, 128, 256)).resize((csize, csize), Image.Resampling.LANCZOS), (px(ox - off), px(oy + height + off) - csize))
    layer.alpha_composite(cs.crop((128, 128, 256, 256)).resize((csize, csize), Image.Resampling.LANCZOS), (px(ox + width + off) - csize, px(oy + height + off) - csize))

    arc_h = max(38.0, height - 8.0)
    arc_w = arc_h * (112.0 / 256.0)
    arc_top = oy + (height - arc_h) * 0.5
    arc_x = ox + 1.0
    layer.alpha_composite(tint(arc_track_tex, ivory, 0.38).resize((px(arc_w), px(arc_h)), Image.Resampling.LANCZOS), (px(arc_x), px(arc_top)))
    lit_full = tint(arc_lit_tex, amber, 0.96).resize((px(arc_w), px(arc_h)), Image.Resampling.LANCZOS)
    crop_y = int(round(lit_full.height * 0.45))
    layer.alpha_composite(lit_full.crop((0, crop_y, lit_full.width, lit_full.height)), (px(arc_x), px(arc_top) + crop_y))

    content_x = ox + 26.0
    title_y = oy + (height - 11.0) * 0.5
    layer.alpha_composite(tint(wave_tex, amber, 1.0).resize((px(18.0), px(18.0)), Image.Resampling.LANCZOS), (px(content_x), px(title_y - 3.5)))
    draw = ImageDraw.Draw(layer)
    draw.text((px(content_x + 23.0), px(title_y - 1.5)), "Приветствую тебя сталкер", font=font_title, fill=(*ivory, 255))
    hint = "Alt"
    hw = draw.textlength(hint, font=font_meta)
    draw.text((px(ox + width - 9.0) - hw, px(oy + height - 11.5)), hint, font=font_meta, fill=(*muted, 165))

    rotated = layer.rotate(3.8, resample=Image.Resampling.BICUBIC, expand=False)
    img.alpha_composite(rotated, (px(left - margin), px(bottom - height - margin)))
    img.convert("RGB").save(preview_dir / "preview_smooth_rain.png")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--preview", action="store_true")
    args = parser.parse_args()

    DEST.mkdir(parents=True, exist_ok=True)
    haze = build_haze()
    corners = build_corners()
    arc_track, arc_lit = build_arc_pair()
    wave = build_wave()

    outputs = {
        "visor_haze.png": haze,
        "visor_corners.png": corners,
        "visor_arc_track.png": arc_track,
        "visor_arc_lit.png": arc_lit,
        "visor_wave.png": wave,
    }
    for name, img in outputs.items():
        img.save(DEST / name)
        (DEST / f"{name}.mcmeta").write_text(MCMETA, encoding="utf-8")
        print(name, img.size)

    if args.preview:
        brain = Path.home() / (
            ".t3/userdata/providers/antigravity/"
            "ac0a3dfd6dddb20962cecff6ee5fe65e19d3923be20e52c5ab52ff877f7e4c32/"
            "antigravity-acp/brain/a259f313-c4fd-4e27-8c5c-bc96d4737490"
        )
        render_preview(brain / "scratch", brain / ".user_uploaded/uploaded_media_1796622439438.jpg")
        print("Preview saved.")


if __name__ == "__main__":
    main()
