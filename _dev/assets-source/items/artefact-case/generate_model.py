"""Build high-poly K-04 shielded artefact containment case (intact & damaged).

Generates procedural weathered textures, high-poly OBJ/MTL meshes with baked AO
and edge wear, and forge:separate_transforms item models using the 256x256 2D
inventory icons for GUI perspective.

Run from the project root:
    py -3 _dev/assets-source/items/artefact-case/generate_model.py
"""
from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from case_mesh import Mesh

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / "mods/02-project-y-ai/src/main/resources/assets/examplemod"
TEX_OUT = ASSETS / "textures/item/artefact_case"
OBJ_OUT = ASSETS / "models/item/artefact_case"
MODEL_OUT = ASSETS / "models/item"

ATLAS_RECTS = {
    "hazard": (0.02, 0.02, 0.48, 0.48),
    "dosimeter": (0.52, 0.04, 0.98, 0.24),
    "lid_stencil": (0.04, 0.54, 0.46, 0.96),
    "glow": (0.54, 0.54, 0.96, 0.96),
}

DISPLAY = {
    "gui": {"rotation": [24, 216, 0], "translation": [0, -1, 0], "scale": [1.0, 1.0, 1.0]},
    "ground": {"translation": [0, 2.5, 0], "scale": [0.52, 0.52, 0.52]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1.0, 1.0, 1.0]},
    "thirdperson_righthand": {"rotation": [10, 90, 0], "translation": [0, 1.5, 0.5], "scale": [0.54, 0.54, 0.54]},
    "thirdperson_lefthand": {"rotation": [10, -90, 0], "translation": [0, 1.5, 0.5], "scale": [0.54, 0.54, 0.54]},
    "firstperson_righthand": {"rotation": [0, 135, 0], "translation": [0, -1.5, 0], "scale": [0.52, 0.52, 0.52]},
    "firstperson_lefthand": {"rotation": [0, -135, 0], "translation": [0, -1.5, 0], "scale": [0.52, 0.52, 0.52]},
}


def fbm2d(h: int, w: int, seed: int, octaves: int = 4) -> np.ndarray:
    rng = np.random.default_rng(seed)
    acc = np.zeros((h, w), dtype=np.float64)
    amp = 1.0
    norm_w = 0.0
    for k in range(octaves):
        grid_size = max(4, 4 << k)
        coarse = rng.random((grid_size, grid_size))
        img = Image.fromarray((coarse * 255).astype(np.uint8)).resize((w, h), Image.Resampling.BICUBIC)
        acc += (np.asarray(img, dtype=np.float64) / 255.0) * amp
        norm_w += amp
        amp *= 0.5
    return acc / norm_w


def build_textures():
    TEX_OUT.mkdir(parents=True, exist_ok=True)
    rng = np.random.default_rng(20261205)

    # 1. Olive-drab weathered military armor plate (256x256)
    n1 = fbm2d(256, 256, 101, 4)
    n2 = fbm2d(256, 256, 102, 5)
    base = np.array([86.0, 94.0, 68.0])[None, None, :]
    olive = base * (0.84 + 0.30 * n1[..., None]) + (n2[..., None] - 0.5) * 14.0
    olive_img = Image.fromarray(np.clip(olive, 0, 255).astype(np.uint8))
    draw = ImageDraw.Draw(olive_img)
    for _ in range(90):
        x0, y0 = int(rng.integers(0, 256)), int(rng.integers(0, 256))
        dx, dy = int(rng.integers(-18, 19)), int(rng.integers(-12, 13))
        col = (138, 143, 128) if rng.random() < 0.45 else (56, 62, 46)
        draw.line((x0, y0, x0 + dx, y0 + dy), fill=col, width=1)
    olive_img.save(TEX_OUT / "olive_armor.png")

    # 2. Molded dark charcoal rubber (256x256)
    rn = fbm2d(256, 256, 201, 4)
    grain = rng.normal(0, 3.2, (256, 256, 1))
    rubber = np.array([34.0, 37.0, 39.0])[None, None, :] * (0.88 + 0.22 * rn[..., None]) + grain
    Image.fromarray(np.clip(rubber, 0, 255).astype(np.uint8)).save(TEX_OUT / "rubber.png")

    # 3. Brushed forged steel (256x256)
    sn = fbm2d(256, 256, 301, 4)
    streak = rng.normal(0, 4.5, (256, 1, 1))
    steel = np.array([138.0, 144.0, 146.0])[None, None, :] * (0.86 + 0.24 * sn[..., None]) + streak
    Image.fromarray(np.clip(steel, 0, 255).astype(np.uint8)).save(TEX_OUT / "steel.png")

    # 4. Details atlases (512x512) for intact & damaged variants
    for unstable in (False, True):
        atlas = Image.new("RGB", (512, 512), (78, 86, 64))
        d = ImageDraw.Draw(atlas)

        # Quadrant 1 (0..256, 0..256): Radiation hazard plate
        d.rounded_rectangle((14, 14, 242, 242), radius=14, fill=(196, 162, 58), outline=(30, 34, 28), width=8)
        d.rounded_rectangle((26, 26, 230, 230), radius=8, outline=(32, 35, 30), width=4)
        for start in (30, 150, 270):
            d.pieslice((62, 62, 194, 194), start, start + 60, fill=(28, 32, 27))
        d.ellipse((104, 104, 152, 152), fill=(196, 162, 58))
        d.ellipse((113, 113, 143, 143), fill=(28, 32, 27))
        for _ in range(32):
            sx, sy = int(rng.integers(24, 230)), int(rng.integers(24, 230))
            d.line((sx, sy, sx + int(rng.integers(-14, 15)), sy + int(rng.integers(-6, 7))),
                   fill=(140, 124, 62) if not unstable else (78, 68, 42), width=2)

        # Quadrant 2 (256..512, 0..128): Dosimeter display strip
        d.rectangle((260, 14, 502, 114), fill=(22, 29, 31), outline=(54, 60, 62), width=4)
        if not unstable:
            d.rectangle((274, 30, 392, 98), fill=(86, 242, 200))
            d.rectangle((278, 34, 388, 94), fill=(122, 252, 218))
            d.rectangle((396, 30, 488, 98), fill=(36, 52, 48))
            for x in range(282, 486, 14):
                d.line((x, 30, x, 98), fill=(22, 29, 31), width=2)
        else:
            d.rectangle((274, 30, 488, 98), fill=(242, 118, 28))
            d.rectangle((278, 34, 484, 94), fill=(255, 162, 52))
            d.rectangle((454, 30, 488, 98), fill=(228, 52, 24))
            for x in range(282, 486, 14):
                d.line((x, 30, x, 98), fill=(58, 24, 12), width=2)
            d.line((345, 16, 405, 112), fill=(22, 14, 12), width=3)
            d.line((382, 56, 428, 30), fill=(22, 14, 12), width=2)

        # Quadrant 3 (0..256, 256..512): Top lid dark stamped K-04 serial plate
        d.rounded_rectangle((18, 274, 238, 494), radius=12, fill=(44, 49, 43), outline=(28, 32, 28), width=6)
        for start in (30, 150, 270):
            d.pieslice((78, 304, 178, 404), start, start + 60, fill=(138, 134, 96))
        d.ellipse((110, 336, 146, 372), fill=(44, 49, 43))
        d.ellipse((118, 344, 138, 364), fill=(138, 134, 96))
        try:
            font = ImageFont.truetype("C:/Windows/Fonts/consolab.ttf", 26)
        except OSError:
            font = ImageFont.load_default()
        d.text((54, 432), "K-04 / 017", font=font, fill=(184, 180, 146))

        # Quadrant 4 (256..512, 256..512): Warm amber leak glow patch
        for y in range(266, 502):
            t = abs(y - 384) / 118.0
            r = int(255 - 45 * t)
            g = int(172 - 96 * t)
            b = int(52 - 36 * t)
            d.line((266, y, 502, y), fill=(max(0, r), max(0, g), max(0, b)))

        name = "details_unstable.png" if unstable else "details_intact.png"
        atlas.save(TEX_OUT / name)


def add_corner_bumper(m: Mesh, cx: float, cz: float, sx: float, sz: float, y0: float, y1: float, top_bolt: bool = False):
    """Heavy molded rubber corner bumper wrapping corner (cx, cz) with recessed hex bolts."""
    bx = cx - sx * 0.62
    bz = cz - sz * 0.62
    m.prism("Corner bumper", "rubber", 1, (bx, y0, bz), 1.65, 1.65, 0.34, y1 - y0, bevel=0.14, segments=5)
    ym = 0.5 * (y0 + y1)
    m.lathe_section("Bumper bolt", "steel", (bx, ym, cz + sz * 0.21), (0.0, 0.0, sz),
                    [(0.19, 0.0), (0.19, 0.05), (0.11, 0.07)], segments=10, cap_top=True)
    m.lathe_section("Bumper bolt", "steel", (cx + sx * 0.21, ym, bz), (sx, 0.0, 0.0),
                    [(0.19, 0.0), (0.19, 0.05), (0.11, 0.07)], segments=10, cap_top=True)
    if top_bolt:
        m.lathe_section("Bumper bolt top", "steel", (bx, y1, bz), (0.0, 1.0, 0.0),
                        [(0.19, 0.0), (0.19, 0.05), (0.11, 0.07)], segments=10, cap_top=True)


def add_latch(m: Mesh, x: float):
    """Over-center brushed-steel compression latch spanning the front lid seam."""
    z_front = 2.95
    m.prism("Latch upper bracket", "steel", 2, (x, 10.10, z_front),
            1.28, 1.38, 0.14, -0.34, bevel=0.05, segments=4)
    m.prism("Latch catch", "dark_steel", 2, (x, 7.65, z_front + 0.04),
            1.16, 1.15, 0.12, -0.28, bevel=0.04, segments=4)
    m.prism("Latch lever", "steel", 2, (x, 8.35, z_front - 0.16),
            0.94, 3.60, 0.12, -0.26, bevel=0.05, segments=4)
    m.lathe_section("Latch pin", "dark_steel", (x - 0.56, 9.52, z_front - 0.22), (1.0, 0.0, 0.0),
                    [(0.16, 0.0), (0.16, 1.12)], segments=12, cap_bottom=True, cap_top=True)
    m.lathe_section("Latch pin", "dark_steel", (x - 0.48, 7.25, z_front - 0.22), (1.0, 0.0, 0.0),
                    [(0.14, 0.0), (0.14, 0.96)], segments=12, cap_bottom=True, cap_top=True)


def add_rear_hinge(m: Mesh, x: float):
    """Heavy barrel hinge on the rear face (Z = 13.05)."""
    z_rear = 13.05
    m.prism("Rear hinge plate", "dark_steel", 2, (x, 9.15, z_rear - 0.05),
            1.28, 2.35, 0.12, 0.30, bevel=0.04, segments=4)
    m.lathe_section("Hinge barrel", "steel", (x - 0.58, 9.15, z_rear + 0.18), (1.0, 0.0, 0.0),
                    [(0.24, 0.0), (0.24, 1.16)], segments=14, cap_bottom=True, cap_top=True)


def build_case(unstable: bool) -> Mesh:
    m = Mesh()
    cx, cz = 8.0, 8.0

    # 1. Bottom skid rails so Y_min sits at exactly 1.50 (flush on ground in AnomalousDeviceRenderer)
    for sx in (-1.0, 1.0):
        m.prism("Skid rail", "rubber", 1, (cx + sx * 4.55, 1.50, cz),
                9.20, 1.30, 0.20, 0.30, bevel=0.06, segments=4)

    # 2. Armored lower chassis (Y = 1.72 .. 8.78, W = 12.6, D = 9.6)
    m.prism("Lower chassis", "olive_armor", 1, (cx, 1.72, cz),
            9.60, 12.60, 0.72, 7.06, bevel=0.20, segments=6)

    for rx in (3.15, 5.25, 10.75, 12.85):
        m.prism("Chassis rib", "olive_armor", 2, (rx, 5.25, 3.24),
                0.56, 6.20, 0.10, -0.22, bevel=0.05, segments=4)
        m.prism("Chassis rib", "olive_armor", 2, (rx, 5.25, 12.76),
                0.56, 6.20, 0.10, 0.22, bevel=0.05, segments=4)

    for sx in (-1.0, 1.0):
        m.prism("Side armor plate", "olive_armor", 0, (cx + sx * 6.26, 5.25, cz),
                5.40, 6.80, 0.26, sx * 0.22, bevel=0.06, segments=5)
        for ry in (3.70, 5.25, 6.80):
            m.prism("Side rib", "olive_armor", 0, (cx + sx * 6.46, ry, cz),
                    0.34, 5.10, 0.08, sx * 0.12, bevel=0.03, segments=3)
    m.lathe_section("Pressure valve", "steel", (14.48, 5.25, cz), (1.0, 0.0, 0.0),
                    [(0.72, 0.0), (0.72, 0.16), (0.58, 0.24), (0.58, 0.34)],
                    segments=18, cap_top=True)

    # 3. Double-lip rubber perimeter gasket (Y = 8.70 .. 9.36)
    m.prism("Lower gasket lip", "rubber", 1, (cx, 8.72, cz),
            9.84, 12.84, 0.76, 0.28, bevel=0.05, segments=6)
    if not unstable:
        m.prism("Upper gasket lip", "rubber", 1, (cx, 9.04, cz),
                9.84, 12.84, 0.76, 0.28, bevel=0.05, segments=6)
    else:
        # Left intact half + breached/warped front-right seam revealing amber glow slit
        m.prism("Upper gasket intact", "rubber", 1, (cx - 2.35, 9.04, cz),
                9.84, 8.15, 0.74, 0.28, bevel=0.05, segments=6)
        m.prism("Upper gasket rear", "rubber", 1, (11.95, 9.04, 9.55),
                6.70, 4.95, 0.64, 0.28, bevel=0.05, segments=6)
        m.prism("Breached gasket", "rubber", 1, (12.15, 9.18, 3.22),
                0.42, 3.85, 0.08, 0.24, bevel=0.04, segments=3)
        m.label("Breach glow front", "glow", (12.25, 9.08, 3.16), (0.0, 0.0, -1.0),
                3.30, 0.22, ATLAS_RECTS["glow"], up=(0.0, 1.0, 0.0))
        m.label("Breach glow side", "glow", (14.28, 9.08, 4.65), (1.0, 0.0, 0.0),
                3.00, 0.22, ATLAS_RECTS["glow"], up=(0.0, 1.0, 0.0))

    # 4. Clamshell lid (Y = 9.32 .. 11.45) + raised protective ribs
    lid_y = 9.32 if not unstable else 9.38
    m.prism("Clamshell lid", "olive_armor", 1, (cx, lid_y, cz),
            9.70, 12.70, 0.72, 2.08, bevel=0.22, segments=6)
    m.prism("Lid top deck", "olive_armor", 1, (cx, lid_y + 2.04, cz),
            6.60, 8.80, 0.36, 0.12, bevel=0.05, segments=5)
    m.label("Top stencil", "details", (cx, lid_y + 2.17, cz), (0.0, 1.0, 0.0),
            3.90, 3.90, ATLAS_RECTS["lid_stencil"], up=(0.0, 0.0, 1.0))
    for rx in (3.15, 5.25, 10.75, 12.85):
        m.prism("Lid rib", "olive_armor", 1, (rx, lid_y + 2.02, cz),
                9.20, 0.62, 0.14, 0.28, bevel=0.06, segments=4)

    # 5. Eight rubber corner bumpers with steel bolts
    for sx in (-1.0, 1.0):
        for sz in (-1.0, 1.0):
            corner_x = cx + sx * 6.32
            corner_z = cz + sz * 4.82
            add_corner_bumper(m, corner_x, corner_z, sx, sz, 1.50, 3.85, top_bolt=False)
            add_corner_bumper(m, corner_x, corner_z, sx, sz, lid_y + 0.25, lid_y + 2.25, top_bolt=True)

    # 6. Twin front compression latches & twin rear barrel hinges
    for lx in (4.25, 11.75):
        add_latch(m, lx)
        add_rear_hinge(m, lx)

    # 7. Stout folding top carry handle
    for hx in (5.65, 10.35):
        m.prism("Handle bracket", "steel", 1, (hx, lid_y + 2.12, cz),
                1.30, 0.88, 0.14, 0.42, bevel=0.06, segments=4)
        m.lathe_section("Bracket bolt", "dark_steel", (hx, lid_y + 2.54, cz), (0.0, 1.0, 0.0),
                        [(0.16, 0.0), (0.16, 0.06)], segments=10, cap_top=True)
    handle_path = [
        (5.65, lid_y + 2.40, cz),
        (5.65, lid_y + 4.10, cz),
        (5.95, lid_y + 4.42, cz),
        (10.05, lid_y + 4.42, cz),
        (10.35, lid_y + 4.10, cz),
        (10.35, lid_y + 2.40, cz),
    ]
    m.tube("Handle steel bar", "steel", handle_path, 0.22, sides=12, cap=True)
    m.prism("Handle rubber grip", "rubber", 0, (6.55, lid_y + 4.42, cz),
            0.74, 0.74, 0.22, 2.90, bevel=0.08, segments=5)

    # 8. Front telemetry dosimeter & radiation hazard bay (X = 8.0, Z = 3.10)
    m.prism("Dosimeter bezel", "dark_steel", 2, (cx, 6.95, 3.22),
            3.15, 0.92, 0.10, -0.24, bevel=0.04, segments=4)
    m.label("Dosimeter screen", "details", (cx, 6.95, 2.97), (0.0, 0.0, -1.0),
            2.80, 0.64, ATLAS_RECTS["dosimeter"], up=(0.0, 1.0, 0.0))

    m.prism("Hazard plate frame", "dark_steel", 2, (cx, 4.55, 3.22),
            2.58, 2.58, 0.14, -0.18, bevel=0.04, segments=4)
    m.label("Hazard trefoil", "details", (cx, 4.55, 3.03), (0.0, 0.0, -1.0),
            2.28, 2.28, ATLAS_RECTS["hazard"], up=(0.0, 1.0, 0.0))

    m.finalize_colors(unstable=unstable, samples=3, ao_radius=0.85, ao_strength=0.12)
    return m


def materials_for(unstable: bool) -> dict[str, str]:
    details = "details_unstable" if unstable else "details_intact"
    return {
        "olive_armor": "examplemod:item/artefact_case/olive_armor",
        "rubber": "examplemod:item/artefact_case/rubber",
        "steel": "examplemod:item/artefact_case/steel",
        "dark_steel": "examplemod:item/artefact_case/steel",
        "details": f"examplemod:item/artefact_case/{details}",
        "glow": f"examplemod:item/artefact_case/{details}",
    }


def write_item_json(item_id: str, icon_name: str):
    data = {
        "loader": "forge:separate_transforms",
        "gui_light": "front",
        "textures": {
            "particle": "examplemod:item/artefact_case/olive_armor",
        },
        "base": {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/artefact_case/{item_id}.obj",
            "flip_v": True,
            "automatic_culling": False,
            "shade_quads": True,
            "render_type": "minecraft:cutout",
            "textures": {
                "particle": "examplemod:item/artefact_case/olive_armor",
            },
            "display": DISPLAY,
        },
        "perspectives": {
            "gui": {
                "parent": "minecraft:item/generated",
                "textures": {
                    "layer0": f"examplemod:item/{icon_name}",
                },
            }
        },
    }
    (MODEL_OUT / f"{item_id}.json").write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def main():
    build_textures()
    for item_id, unstable, icon_name in (
        ("rift_artefact_case", False, "rift_artefact_case_icon"),
        ("unstable_artefact_case", True, "unstable_artefact_case_icon"),
    ):
        mesh = build_case(unstable=unstable)
        mesh.export_obj(
            OBJ_OUT / f"{item_id}.obj",
            OBJ_OUT / f"{item_id}.mtl",
            materials_for(unstable=unstable),
        )
        write_item_json(item_id, icon_name)
        s = mesh.stats()
        print(f"{item_id:24s}: {s['triangles']:4d} tris, bounds {s['bounds_min']} .. {s['bounds_max']}")


if __name__ == "__main__":
    main()
