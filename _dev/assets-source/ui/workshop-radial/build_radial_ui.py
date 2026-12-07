"""Generate 3x supersampled radial workshop UI textures for Project Y.

Outputs into mods/10-project-y-hideout/src/main/resources/assets/examplemod/textures/gui/workshop/:
- radial_stage.png          (1200x1200 -> 600x600 design space: spotlight, shadow, subtle track bridges)
- radial_quadrants_idle.png (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_quadrants_inst.png (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_quadrants_act.png  (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_forks_idle.png     (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_forks_inst.png     (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_forks_act.png      (2400x2400 -> 800x800 design space, 4 quadrants)
- radial_nodes.png          (1440x288  -> 5 sockets of 288x288 = 96x96 design space)
- hover_card_shadow.png     (128x128   -> 9-slice soft diffused drop shadow)
- workshop_stat_icons.png   (640x64    -> 10 monochrome 64x64 stat icons)
"""

import math
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", ".."))
OUT_DIR = os.path.join(
    ROOT,
    "mods", "10-project-y-hideout", "src", "main", "resources",
    "assets", "examplemod", "textures", "gui", "workshop"
)
PROT_DIR = os.path.join(
    ROOT,
    "mods", "01-project-y-core", "src", "main", "resources",
    "assets", "examplemod", "textures", "gui", "protection"
)
FONT_PATH = r"C:\Windows\Fonts\segoeui.ttf"

os.makedirs(OUT_DIR, exist_ok=True)

# Design-space constants matching WorkshopLayout.java
R_INNER = 236.0
R_OUTER = 310.0
R_LABEL = 166.0
R_NODE = 31.0

# 3x final texture scale, 2x internal supersampling (6x total)
OUT_SCALE = 3
SS = 2
PX = OUT_SCALE * SS  # 6 px per design unit during drawing


def safe_save(img, path):
    tmp = path + ".tmp.png"
    img.save(tmp, format="PNG")
    os.replace(tmp, path)


def polar(cx, cy, r, deg):
    rad = math.radians(deg)
    return cx + r * math.cos(rad), cy + r * math.sin(rad)


def draw_curved_text(canvas, cx, cy, r, center_deg, text, font, fill_rgba, clockwise=True):
    """Draw anti-aliased Cyrillic text curved cleanly along a circle."""
    dummy = Image.new("RGBA", (1, 1), (0, 0, 0, 0))
    dd = ImageDraw.Draw(dummy)
    widths = [dd.textlength(ch, font=font) for ch in text]
    tracking = 1.8 * PX
    total_arc_len = sum(widths) + tracking * max(0, len(text) - 1)

    sign = 1.0 if clockwise else -1.0
    cur_deg = center_deg - sign * math.degrees(total_arc_len / r) / 2.0

    for ch, w in zip(text, widths):
        half_deg = math.degrees((w * 0.5) / r)
        ch_deg = cur_deg + sign * half_deg
        px, py = polar(cx, cy, r, ch_deg)

        pad = int(42 * PX)
        glyph_img = Image.new("RGBA", (pad * 2, pad * 2), (0, 0, 0, 0))
        gd = ImageDraw.Draw(glyph_img)
        gd.text((pad, pad), ch, font=font, fill=fill_rgba, anchor="mm")

        rot = -(ch_deg + 90.0) if clockwise else -(ch_deg - 90.0)
        rotated = glyph_img.rotate(rot, resample=Image.Resampling.BICUBIC, expand=False)
        canvas.alpha_composite(rotated, (int(round(px - pad)), int(round(py - pad))))

        cur_deg += sign * math.degrees((w + tracking) / r)


def draw_thick_arc(draw, cx, cy, r, start_deg, end_deg, width_px, fill):
    steps = max(72, int(abs(end_deg - start_deg) * 3))
    pts = [polar(cx, cy, r, start_deg + (end_deg - start_deg) * i / steps) for i in range(steps + 1)]
    draw.line(pts, fill=fill, width=int(round(width_px)), joint="curve")


def draw_radial_stage():
    # 600x600 design space -> 1200x1200 final (2x is plenty for smooth vignette + thin bridge track)
    scale = 2
    ss = 2
    s = scale * ss
    design = 600
    size = design * s
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    cx = cy = size / 2.0

    # Soft radial dark ambient backdrop behind suit
    px = img.load()
    max_r = 215.0 * s
    for y in range(size):
        dy = y - cy
        for x in range(size):
            dx = x - cx
            d = math.hypot(dx, dy)
            if d < max_r:
                t = 1.0 - (d / max_r)
                alpha = int(58 * (t ** 1.5))
                px[x, y] = (7, 11, 13, alpha)

    # Subtle floor shadow directly under suit boots (y = +140 design units)
    sh = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sh)
    sy = cy + 140 * s
    sd.ellipse((cx - 56 * s, sy - 11 * s, cx + 56 * s, sy + 11 * s), fill=(4, 6, 8, 175))
    sh = sh.filter(ImageFilter.GaussianBlur(radius=8 * s))
    img.alpha_composite(sh)

    out = img.resize((design * scale, design * scale), Image.Resampling.LANCZOS)
    safe_save(out, os.path.join(OUT_DIR, "radial_stage.png"))


def build_quadrants():
    design_size = 800
    full = design_size * PX
    cx = cy = full / 2.0
    r_in = R_INNER * PX
    r_out = R_OUTER * PX
    r_lbl = R_LABEL * PX
    font = ImageFont.truetype(FONT_PATH, int(14.5 * PX))

    # Arcs run STRICTLY between Node I and Node III-A (zero protruding tails!)
    quads = [
        # (arc_start, arc_end, label_center, label_text, clockwise, p2_deg, p3b_deg)
        (198.0, 246.0, 220.0, "Баллистика", True, 222.0, 218.0),
        (294.0, 342.0, 320.0, "Аномалии", True, 318.0, 322.0),
        (116.0, 162.0, 141.0, "Мутанты", False, 139.0, 143.0),
        (18.0, 64.0, 39.0, "Утилитарные", False, 41.0, 37.0),
    ]

    states = {
        "idle": ((84, 96, 100, 74), (144, 154, 152, 175), None, 2.2),
        "inst": ((172, 148, 102, 195), (218, 212, 192, 230), (172, 148, 102, 42), 2.6),
        "act": ((236, 200, 122, 245), (244, 216, 148, 255), (234, 196, 116, 135), 3.1),
    }

    for st_name, (arc_col, txt_col, glow_col, width_dp) in states.items():
        q_img = Image.new("RGBA", (full, full), (0, 0, 0, 0))
        f_img = Image.new("RGBA", (full, full), (0, 0, 0, 0))

        if glow_col is not None:
            qg = Image.new("RGBA", (full, full), (0, 0, 0, 0))
            fg = Image.new("RGBA", (full, full), (0, 0, 0, 0))
            qgd = ImageDraw.Draw(qg)
            fgd = ImageDraw.Draw(fg)
            for a0, a1, _, _, _, p2_deg, p3b_deg in quads:
                draw_thick_arc(qgd, cx, cy, r_in, a0, a1, width_dp * 3.8 * PX, glow_col)
                p2 = polar(cx, cy, r_in, p2_deg)
                p3b = polar(cx, cy, r_out, p3b_deg)
                fgd.line([p2, p3b], fill=glow_col, width=int(round(width_dp * 3.8 * PX)))
            blur = 6.5 * PX
            q_img.alpha_composite(qg.filter(ImageFilter.GaussianBlur(blur)))
            f_img.alpha_composite(fg.filter(ImageFilter.GaussianBlur(blur)))

        qd = ImageDraw.Draw(q_img)
        fd = ImageDraw.Draw(f_img)
        w_px = width_dp * PX

        for a0, a1, lbl_deg, lbl_txt, cw, p2_deg, p3b_deg in quads:
            draw_thick_arc(qd, cx, cy, r_in, a0, a1, w_px, arc_col)
            draw_curved_text(q_img, cx, cy, r_lbl, lbl_deg, lbl_txt, font, txt_col, clockwise=cw)

            p2 = polar(cx, cy, r_in, p2_deg)
            p3b = polar(cx, cy, r_out, p3b_deg)
            fd.line([p2, p3b], fill=arc_col, width=int(round(w_px)))

        final_size = design_size * OUT_SCALE
        safe_save(q_img.resize((final_size, final_size), Image.Resampling.LANCZOS),
                  os.path.join(OUT_DIR, f"radial_quadrants_{st_name}.png"))
        safe_save(f_img.resize((final_size, final_size), Image.Resampling.LANCZOS),
                  os.path.join(OUT_DIR, f"radial_forks_{st_name}.png"))


def build_nodes():
    cell_dp = 96
    cell_ss = cell_dp * PX
    sheet = Image.new("RGBA", (cell_ss * 5, cell_ss), (0, 0, 0, 0))
    r = R_NODE * PX

    specs = [
        # (fill, rim, rim_w_dp, halo_col, halo_blur_dp, check_col)
        ((17, 22, 25, 228), (64, 76, 80, 125), 1.4, None, 0, None),                       # 0: locked/skipped
        ((23, 31, 34, 242), (170, 148, 100, 225), 1.8, (170, 148, 100, 38), 4.5, (224, 196, 130, 255)),  # 1: installed
        ((26, 33, 36, 242), (208, 176, 110, 238), 1.9, (218, 186, 120, 74), 6.5, None),   # 2: available
        ((42, 36, 24, 248), (246, 214, 136, 255), 2.5, (240, 200, 110, 175), 10.0, None), # 3: hovered available
        ((32, 39, 42, 246), (224, 216, 198, 242), 2.1, (216, 206, 182, 90), 7.5, None),   # 4: hovered other
    ]

    for idx, (fill, rim, rim_w, halo_col, halo_blur, check_col) in enumerate(specs):
        tile = Image.new("RGBA", (cell_ss, cell_ss), (0, 0, 0, 0))
        cx = cy = cell_ss / 2.0

        sh = Image.new("RGBA", (cell_ss, cell_ss), (0, 0, 0, 0))
        sd = ImageDraw.Draw(sh)
        sr = r + 2 * PX
        sd.ellipse((cx - sr, cy - sr + 3 * PX, cx + sr, cy + sr + 3 * PX), fill=(0, 0, 0, 145))
        tile.alpha_composite(sh.filter(ImageFilter.GaussianBlur(4.2 * PX)))

        if halo_col is not None:
            hl = Image.new("RGBA", (cell_ss, cell_ss), (0, 0, 0, 0))
            hd = ImageDraw.Draw(hl)
            hr = r + 3.5 * PX
            hd.ellipse((cx - hr, cy - hr, cx + hr, cy + hr), fill=halo_col)
            tile.alpha_composite(hl.filter(ImageFilter.GaussianBlur(halo_blur * PX)))

        td = ImageDraw.Draw(tile)
        td.ellipse((cx - r, cy - r, cx + r, cy + r), fill=fill)

        sheen = Image.new("RGBA", (cell_ss, cell_ss), (0, 0, 0, 0))
        shd = ImageDraw.Draw(sheen)
        ir = r - 2.0 * PX
        draw_thick_arc(shd, cx, cy, ir, 212, 328, 1.1 * PX, (255, 255, 255, 26))
        tile.alpha_composite(sheen)

        td = ImageDraw.Draw(tile)
        td.ellipse((cx - r, cy - r, cx + r, cy + r), outline=rim, width=int(round(rim_w * PX)))

        if check_col is not None:
            bx = cx + r * 0.68
            by = cy - r * 0.72
            br = 6.5 * PX
            td.ellipse((bx - br, by - br, bx + br, by + br), fill=(22, 29, 32, 245), outline=rim,
                       width=int(round(1.1 * PX)))
            u = 2.7 * PX
            td.line([(bx - u * 1.1, by + u * 0.1), (bx - u * 0.25, by + u * 0.95), (bx + u * 1.2, by - u * 0.85)],
                    fill=check_col, width=int(round(1.7 * PX)), joint="curve")

        sheet.alpha_composite(tile, (idx * cell_ss, 0))

    final_w = cell_dp * OUT_SCALE * 5
    final_h = cell_dp * OUT_SCALE
    safe_save(sheet.resize((final_w, final_h), Image.Resampling.LANCZOS), os.path.join(OUT_DIR, "radial_nodes.png"))


def build_hover_shadow():
    # Soft 9-slice diffused shadow tile (128x128) for floating hover card
    sz = 256
    pad = 48
    img = Image.new("RGBA", (sz, sz), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((pad, pad, sz - pad, sz - pad), radius=20, fill=(0, 0, 0, 175))
    img = img.filter(ImageFilter.GaussianBlur(radius=18))
    safe_save(img.resize((128, 128), Image.Resampling.LANCZOS), os.path.join(OUT_DIR, "hover_card_shadow.png"))


def to_white_mask(path, size=64):
    src = Image.open(path).convert("RGBA").resize((size, size), Image.Resampling.LANCZOS)
    px = src.load()
    for y in range(size):
        for x in range(size):
            _, _, _, a = px[x, y]
            px[x, y] = (255, 255, 255, a)
    return src


def build_stat_icons():
    sheet = Image.new("RGBA", (64 * 10, 64), (0, 0, 0, 0))
    names = ["bullet", "rupture", "bio", "electric", "thermal", "radiation", "psi", "shield"]
    for i, nm in enumerate(names):
        sheet.alpha_composite(to_white_mask(os.path.join(PROT_DIR, f"{nm}.png"), 64), (i * 64, 0))

    ss_sz = 256
    boot = Image.new("RGBA", (ss_sz, ss_sz), (0, 0, 0, 0))
    bd = ImageDraw.Draw(boot)
    poly = [
        (56, 48), (126, 48), (126, 134), (186, 150), (206, 174),
        (206, 200), (48, 200), (48, 178), (56, 146)
    ]
    bd.polygon(poly, fill=(255, 255, 255, 255))
    bd.rectangle((46, 206, 114, 218), fill=(255, 255, 255, 255))
    bd.rectangle((132, 206, 208, 218), fill=(255, 255, 255, 255))
    sheet.alpha_composite(boot.resize((64, 64), Image.Resampling.LANCZOS), (8 * 64, 0))

    med = Image.new("RGBA", (ss_sz, ss_sz), (0, 0, 0, 0))
    md = ImageDraw.Draw(med)
    md.rounded_rectangle((36, 56, 220, 212), radius=24, outline=(255, 255, 255, 255), width=20)
    md.rounded_rectangle((88, 28, 168, 64), radius=10, outline=(255, 255, 255, 255), width=16)
    md.rectangle((116, 94, 140, 174), fill=(255, 255, 255, 255))
    md.rectangle((88, 122, 168, 146), fill=(255, 255, 255, 255))
    sheet.alpha_composite(med.resize((64, 64), Image.Resampling.LANCZOS), (9 * 64, 0))

    safe_save(sheet, os.path.join(OUT_DIR, "workshop_stat_icons.png"))


if __name__ == "__main__":
    draw_radial_stage()
    build_quadrants()
    build_nodes()
    build_hover_shadow()
    build_stat_icons()
    print("Generated 3x radial workshop UI textures in", OUT_DIR)
