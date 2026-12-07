"""Build high-poly AI-2 clamshell medkits (Field, Army, Scientific).

Run from the project root:
    py -3 _dev/assets-source/items/ai-medkits/build.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path

import numpy as np

from mesh_lib import Mesh, norm, TAU
import textures

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"

DISPLAY = {
    "gui": {"rotation": [65, 25, 0], "scale": [1, 1, 1]},
    "ground": {"translation": [0, 3, 0], "scale": [0.48, 0.48, 0.48]},
    "fixed": {"rotation": [75, 0, 0], "scale": [0.85, 0.85, 0.85]},
    "thirdperson_righthand": {"rotation": [0, -15, 0], "translation": [0, 1.7, 0], "scale": [0.55, 0.55, 0.55]},
    "thirdperson_lefthand": {"rotation": [0, -15, 0], "translation": [0, 1.7, 0], "scale": [0.55, 0.55, 0.55]},
    "firstperson_righthand": {"rotation": [-12, 162, -6], "translation": [0, 1, 0], "scale": [0.64, 0.64, 0.64]},
    "firstperson_lefthand": {"rotation": [-12, 162, -6], "translation": [0, 1, 0], "scale": [0.64, 0.64, 0.64]},
}

PALETTES = {
    "medkit": {
        "case": (0.64, 0.25, 0.08),
        "lid": (0.74, 0.30, 0.11),
        "rim": (0.50, 0.19, 0.06),
        "tray": (0.64, 0.58, 0.43),
        "can_cream": (0.82, 0.78, 0.64),
        "can_red": (0.58, 0.17, 0.12),
        "can_olive": (0.34, 0.39, 0.26),
        "can_amber": (0.68, 0.48, 0.15),
        "can_blue": (0.20, 0.38, 0.58),
        "cap_1": "can_red",
        "cap_2": "can_cream",
        "cap_3": "can_olive",
        "cap_4": "can_red",
        "syringe_cap": "can_red",
    },
    "army_medkit": {
        "case": (0.13, 0.30, 0.49),
        "lid": (0.16, 0.36, 0.57),
        "rim": (0.10, 0.23, 0.39),
        "tray": (0.60, 0.56, 0.44),
        "can_cream": (0.80, 0.77, 0.65),
        "can_red": (0.56, 0.16, 0.12),
        "can_olive": (0.31, 0.36, 0.24),
        "can_amber": (0.66, 0.47, 0.14),
        "can_blue": (0.18, 0.37, 0.60),
        "cap_1": "can_blue",
        "cap_2": "can_red",
        "cap_3": "can_cream",
        "cap_4": "can_olive",
        "syringe_cap": "can_blue",
    },
    "sci_medkit": {
        "case": (0.66, 0.52, 0.12),
        "lid": (0.76, 0.61, 0.15),
        "rim": (0.52, 0.40, 0.09),
        "tray": (0.63, 0.58, 0.45),
        "can_cream": (0.82, 0.79, 0.66),
        "can_red": (0.58, 0.17, 0.12),
        "can_olive": (0.32, 0.37, 0.24),
        "can_amber": (0.68, 0.48, 0.14),
        "can_blue": (0.20, 0.38, 0.58),
        "cap_1": "can_amber",
        "cap_2": "can_cream",
        "cap_3": "can_blue",
        "cap_4": "can_red",
        "syringe_cap": "can_amber",
    },
}


def materials_for(kit: str) -> dict[str, str]:
    return {
        "case": "examplemod:item/ai_medkit/plastic",
        "lid": "examplemod:item/ai_medkit/plastic",
        "rim": "examplemod:item/ai_medkit/plastic",
        "tray": "examplemod:item/ai_medkit/plastic",
        "can_cream": "examplemod:item/ai_medkit/plastic",
        "can_red": "examplemod:item/ai_medkit/plastic",
        "can_olive": "examplemod:item/ai_medkit/plastic",
        "can_amber": "examplemod:item/ai_medkit/plastic",
        "can_blue": "examplemod:item/ai_medkit/plastic",
        "foil": "examplemod:item/ai_medkit/metal",
        "metal": "examplemod:item/ai_medkit/metal",
        "glass": "examplemod:item/ai_medkit/plastic",
        "packet": "examplemod:item/ai_medkit/paper",
        "details": f"examplemod:item/ai_medkit/{kit}_details",
    }


def add_canister_hex(m: Mesh, cx: float, cz: float, y_floor: float, r: float, length: float,
                     body_mat: str, cap_mat: str, sides: int = 8):
    """Realistic cylindrical/octagonal AI-2 medicine tube with ribbed screw cap."""
    yc = y_floor + r * 0.92
    z0 = cz - length * 0.5
    z1 = cz + length * 0.5
    cap_len = 0.72
    center = np.array([cx, yc, z0])
    axis = (0.0, 0.0, 1.0)

    # Tube body (z = cap_len .. length)
    m.lathe_multi("Canister body", body_mat, center, axis, [
        [(r * 0.88, cap_len), (r * 0.96, cap_len + 0.06)],
        [(r * 0.96, cap_len + 0.06), (r * 0.96, length - 0.14)],
        [(r * 0.96, length - 0.14), (r * 0.80, length)],
    ], segments=sides, cap_top=True)

    # Screw cap on front (-Z side, z = 0 .. cap_len)
    m.lathe_multi("Canister cap", cap_mat, center, axis, [
        [(r * 0.82, 0.0), (r * 1.04, 0.08)],
        [(r * 1.04, 0.08), (r * 1.04, cap_len - 0.04)],
        [(r * 1.04, cap_len - 0.04), (r * 0.90, cap_len)],
    ], segments=max(sides, 16), cap_bottom=True)

    # Fine grip ridges along the cap
    for k in range(6):
        a = TAU * k / 6.0
        ry, rx = math.sin(a), math.cos(a)
        if ry < -0.3:
            continue
        m.prism("Cap grip rib", cap_mat, 2,
                np.array([cx + r * 1.04 * rx, yc + r * 1.04 * ry, z0 + 0.09]),
                0.08, 0.08, 0.02, cap_len - 0.16, bevel=0.015, segments=2)


def add_mini_blister(m: Mesh, cx: float, cz: float, y_floor: float):
    """Small silver-foil tablet blister pack with raised cells (one pressed/opened)."""
    w_x, d_z = 2.05, 3.15
    y_base = y_floor + 0.05
    # Foil backing sheet
    m.prism("Blister foil", "foil", 1, np.array([cx, y_base, cz]),
            d_z, w_x, 0.16, 0.11, bevel=0.02, segments=4)
    # 2x3 pill domes (back-left cell collapsed/empty to match the taken pill)
    for ix, dx in enumerate((-0.48, 0.48)):
        for iz, dz in enumerate((-0.92, 0.0, 0.92)):
            px, pz = cx + dx, cz + dz
            if ix == 0 and iz == 0:
                # Crushed empty foil dimple
                m.lathe_section("Empty cell", "foil", np.array([px, y_base + 0.11, pz]),
                                (0.0, 1.0, 0.0),
                                [(0.34, 0.0), (0.28, 0.06), (0.14, 0.03), (0.0, 0.04)],
                                segments=14)
            else:
                m.lathe_section("Tablet dome", "can_cream", np.array([px, y_base + 0.11, pz]),
                                (0.0, 1.0, 0.0),
                                [(0.36, 0.0), (0.35, 0.14), (0.28, 0.25), (0.14, 0.30), (0.0, 0.31)],
                                segments=16)


def add_syrette(m: Mesh, x_left: float, cz: float, y_floor: float, cap_mat: str):
    """Classic AI-2 soft tube syrette lying horizontally in the rear slot."""
    r = 0.50
    yc = y_floor + r * 0.80
    center = np.array([x_left, yc, cz])
    axis = (1.0, 0.0, 0.0)
    # Crimp tail (0.0 .. 0.65)
    m.prism("Syrette crimp", "can_cream", 0, np.array([x_left, yc, cz]),
            0.22, 0.96, 0.04, 0.65, bevel=0.025, segments=3)
    # Slightly flattened soft body (0.65 .. 2.75)
    m.lathe_multi("Syrette body", "can_cream", center, axis, [
        [(0.44, 0.62), (0.50, 0.95), (0.50, 2.35), (0.42, 2.65)],
        [(0.42, 2.65), (0.24, 2.86)],
    ], segments=20, squash=(0.74, 1.08))
    # Protective needle cap (2.84 .. 4.15)
    m.lathe_multi("Syrette cap", cap_mat, center, axis, [
        [(0.28, 2.84), (0.32, 2.94), (0.32, 3.30)],
        [(0.32, 3.30), (0.23, 3.36), (0.16, 4.12)],
    ], segments=18, cap_top=True)


def add_sterile_packet(m: Mesh, kit: str, cx: float, cz: float, y_floor: float):
    """Pillow-shaped sterile dressing packet with heat-sealed seams and top print."""
    w_x, d_z = 3.70, 2.30
    m.pouch("Sterile packet", "packet", (cx, y_floor + 0.02, cz),
            w_x, d_z, 0.24, bulge=0.52, nx=8, nz=8)
    m.label("Packet print", "details",
            np.array([cx, y_floor + 0.59, cz]),
            (0.0, 1.0, 0.0),
            2.35, 1.38,
            textures.ATLAS_RECTS["packet"],
            up=(0.0, 0.0, -1.0))


def add_vial(m: Mesh, cx: float, cz: float, y_floor: float):
    """Small amber glass vial with crimped aluminum cap and wrap label."""
    r = 0.54
    yc = y_floor + r * 0.96
    z0 = cz - 1.05
    center = np.array([cx, yc, z0])
    axis = (0.0, 0.0, 1.0)
    # Amber glass body + shoulder + neck (0.0 .. 1.72)
    m.lathe_multi("Vial glass", "glass", center, axis, [
        [(r * 0.85, 0.0), (r, 0.12)],
        [(r, 0.12), (r, 1.28)],
        [(r, 1.28), (r * 0.85, 1.44), (0.32, 1.56)],
        [(0.32, 1.56), (0.32, 1.76)],
    ], segments=24, cap_bottom=True)
    # Crimped aluminum cap (1.74 .. 2.08)
    m.lathe_multi("Vial cap", "metal", center, axis, [
        [(0.37, 1.74), (0.37, 2.04)],
        [(0.37, 2.04), (0.31, 2.08)],
    ], segments=24, cap_top=True)
    # Top printed label patch curving gently over top half of vial
    m.label("Vial label", "details",
            np.array([cx, yc + r + 0.015, z0 + 0.72]),
            (0.0, 1.0, 0.0),
            0.72, 0.96,
            textures.ATLAS_RECTS["vial_label"],
            up=(0.0, 0.0, -1.0))


def build_body(kit: str, spec: dict) -> Mesh:
    m = Mesh()
    cx, cz = 8.0, 8.0
    y_floor = 6.32

    # 1. Molded rounded lower case with recessed lid lip step at Y=7.90..8.05
    m.rounded_tray(
        "Case base", "case", cx, cz,
        y_bottom=5.80, y_top=8.05,
        w_out=13.0, h_out=9.0, r_out=0.65,
        w_in=11.9, h_in=7.9, r_in=0.42,
        y_floor=y_floor,
        bevel_bot=0.14, rim_step_y=7.90, rim_step_inset=0.10, segments=6,
    )

    # 2. Molded exterior grip ribs (front & sides)
    for x in (2.6, 3.25, 3.9, 4.55, 11.45, 12.1, 12.75, 13.4):
        m.prism("Front grip rib", "lid", 1, np.array([x, 6.40, 3.45]),
                0.16, 0.24, 0.05, 1.42, bevel=0.03, segments=3)
    for sx in (-1.0, 1.0):
        px = cx + sx * 6.53
        for z in (4.9, 5.8, 6.7, 7.6, 8.5, 9.4, 10.3, 11.2):
            m.prism("Side grip rib", "lid", 1, np.array([px, 6.40, z]),
                    0.26, 0.16, 0.05, 1.38, bevel=0.03, segments=3)

    # Front clasp recess & catch tooth (at z=3.48)
    m.prism("Clasp recess", "rim", 2, np.array([cx, 7.36, 3.48]),
            2.95, 1.15, 0.12, -0.09, bevel=0.025, segments=4)
    m.prism("Clasp tooth", "rim", 2, np.array([cx, 7.45, 3.38]),
            1.65, 0.22, 0.04, 0.12, bevel=0.02, segments=3)

    # Rear hinge sockets centered around (Y=8.05, Z=12.35)
    for hx in (3.6, 12.4):
        m.prism("Hinge bracket", "rim", 0, np.array([hx - 0.65, 7.86, 12.35]),
                0.52, 0.56, 0.22, 1.30, bevel=0.04, segments=4)
    # Hinge pin running cleanly along hinge axis (Y=8.05, Z=12.35)
    m.lathe_section("Hinge pin", "metal", np.array([2.95, 8.05, 12.35]), (1.0, 0.0, 0.0),
                    [(0.12, 0.0), (0.12, 10.10)], segments=14, cap_bottom=True, cap_top=True)

    # 3. Molded interior compartment tray & dividers
    m.prism("Tray floor", "tray", 1, np.array([cx, 6.28, cz]),
            7.85, 11.85, 0.36, 0.06, bevel=0.0, segments=4)
    # Long divider separating canisters (front) and syrette/packet/vial (rear)
    m.prism("Long divider", "tray", 1, np.array([cx, y_floor, 8.78]),
            0.22, 11.75, 0.06, 1.24, bevel=0.03, segments=3)
    # Three transverse dividers forming 4 front slots
    for dx in (5.05, 7.95, 10.90):
        m.prism("Slot divider", "tray", 1, np.array([dx, y_floor, 6.45]),
                4.55, 0.20, 0.05, 1.18, bevel=0.03, segments=3)

    # 4. Realistic contents inside the tray (all below Y=7.85)
    add_canister_hex(m, 3.55, 6.42, y_floor, 0.62, 3.35, "can_cream", spec["cap_1"], sides=8)
    add_canister_hex(m, 6.50, 6.42, y_floor, 0.56, 3.25, "can_cream", spec["cap_2"], sides=16)
    add_mini_blister(m, 9.42, 6.45, y_floor)
    add_canister_hex(m, 12.40, 6.42, y_floor, 0.56, 3.25, spec["cap_4"], "can_cream", sides=14)

    add_syrette(m, 2.55, 10.45, y_floor, spec["syringe_cap"])
    add_sterile_packet(m, kit, 9.20, 10.45, y_floor)
    add_vial(m, 12.65, 10.45, y_floor)

    return m


def build_lid(kit: str) -> Mesh:
    m = Mesh()
    cx = 8.0
    # Lid Z extends 3.45 .. 12.35 (cz = 7.90, h = 8.90) so back edge sits cleanly at hinge Z=12.35
    lid_cz = 7.90
    lid_h = 8.90

    # 1. Molded clamshell lid with outer bevel & recessed top panel
    m.rounded_lid_shell(
        "Lid shell", "lid", cx, lid_cz,
        y_bottom=8.04, y_top=9.48,
        w_out=13.10, h_out=lid_h, r_out=0.68,
        w_in=12.02, h_in=lid_h - 1.02, r_in=0.45,
        y_ceil=9.12,
        bevel_top=0.18, recess_inset=0.82, recess_depth=0.045, segments=6,
    )

    # Protective longitudinal edge ridges flanking the label recess
    for sx in (-1.0, 1.0):
        m.prism("Lid guard ridge", "lid", 1, np.array([cx + sx * 5.75, 9.45, lid_cz]),
                7.20, 0.24, 0.06, 0.11, bevel=0.025, segments=3)

    # 2. Top silkscreen printed panel (normal=+Y, up=+Z so readable from front -Z)
    m.label("Top silkscreen", "details",
            np.array([cx, 9.442, lid_cz]),
            (0.0, 1.0, 0.0),
            10.50, 5.90,
            textures.ATLAS_RECTS["lid_label"],
            up=(0.0, 0.0, 1.0))

    # 3. Ergonomic front snap clasp with finger shelf & thumb grip ribs
    m.prism("Snap clasp", "lid", 2, np.array([cx, 8.26, 3.46]),
            2.65, 1.32, 0.14, -0.34, bevel=0.045, segments=4)
    m.prism("Clasp thumb lip", "can_cream", 2, np.array([cx, 7.72, 3.12]),
            1.85, 0.22, 0.04, -0.11, bevel=0.02, segments=3)

    # 5. Rear lid hinge knuckles hugging the hinge axis (Y=8.05, Z=12.35)
    for hx in (4.95, 11.05):
        m.lathe_section("Lid hinge knuckle", "lid", np.array([hx - 0.55, 8.05, 12.35]), (1.0, 0.0, 0.0),
                        [(0.28, 0.0), (0.28, 1.10)], segments=16, cap_bottom=True, cap_top=True)
        m.prism("Hinge neck", "lid", 0, np.array([hx - 0.55, 8.20, 12.22]),
                0.44, 0.36, 0.08, 1.10, bevel=0.02, segments=3)

    return m


def write_obj_json(path: Path, model_rel: str, particle: str, display: dict | None = None):
    data = {
        "loader": "forge:obj",
        "model": model_rel,
        "flip_v": True,
        "automatic_culling": False,
        "shade_quads": True,
        "render_type": "minecraft:cutout",
        "textures": {"particle": particle},
    }
    if display is not None:
        data["display"] = display
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def write_item_json(path: Path, kit: str, particle: str):
    data = {
        "loader": "forge:separate_transforms",
        "gui_light": "front",
        "textures": {"particle": particle},
        "base": {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/medical/{kit}_closed.obj",
            "flip_v": True,
            "automatic_culling": False,
            "shade_quads": True,
            "render_type": "minecraft:cutout",
            "textures": {"particle": particle},
            "display": DISPLAY,
        },
        "perspectives": {
            "gui": {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": f"examplemod:item/{kit}_ai_icon"},
            }
        },
    }
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main():
    textures.build_all()
    OUT.mkdir(parents=True, exist_ok=True)

    for kit, spec in PALETTES.items():
        mats = materials_for(kit)
        body = build_body(kit, spec)
        lid = build_lid(kit)

        body.finalize_colors(spec, samples=3, ao_radius=0.65, ao_strength=0.14)
        lid.finalize_colors(spec, samples=3, ao_radius=0.65, ao_strength=0.14)

        closed = Mesh()
        closed.faces = body.faces + lid.faces

        for part_name, mesh in (("body", body), ("lid", lid), ("closed", closed)):
            obj_p = OUT / f"{kit}_{part_name}.obj"
            mtl_p = OUT / f"{kit}_{part_name}.mtl"
            mesh.export_obj(obj_p, mtl_p, mats)
            write_obj_json(
                OUT / f"{kit}_{part_name}.json",
                f"examplemod:models/item/medical/{kit}_{part_name}.obj",
                mats["case"],
                DISPLAY if part_name == "closed" else None,
            )

        write_item_json(OUT / f"{kit}.json", kit, mats["case"])
        s_body = body.stats()
        s_lid = lid.stats()
        print(f"{kit:12s}: body {s_body['triangles']:4d} tris ({s_body['bounds_min']}..{s_body['bounds_max']}), "
              f"lid {s_lid['triangles']:4d} tris ({s_lid['bounds_min']}..{s_lid['bounds_max']})")


if __name__ == "__main__":
    main()
