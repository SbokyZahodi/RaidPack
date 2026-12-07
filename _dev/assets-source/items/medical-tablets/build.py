"""Build high-poly blister packs and loose pill models for all four tablet items.

Run from the project root:
    py -3 _dev/assets-source/items/medical-tablets/build.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path

import numpy as np

from mesh_lib import Mesh, TAU
import textures

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"

DISPLAY = {
    "gui": {"rotation": [55, 20, -25], "scale": [1.15, 1.15, 1.15]},
    "ground": {"translation": [0, 2, 0], "scale": [0.42, 0.42, 0.42]},
    "fixed": {"rotation": [90, 0, 0], "scale": [0.75, 0.75, 0.75]},
    "firstperson_righthand": {"rotation": [0, -20, 15], "scale": [0.50, 0.50, 0.50]},
    "firstperson_lefthand": {"rotation": [0, 20, -15], "scale": [0.50, 0.50, 0.50]},
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.42, 0.42, 0.42]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.42, 0.42, 0.42]},
}

PALETTES = {
    "caffeine_tablets": {
        "shape": "round_scored",
        "foil": (0.72, 0.74, 0.76),
        "pvc": (0.80, 0.83, 0.85),
        "pill": (0.88, 0.85, 0.77),
        "pill_rim": (0.80, 0.77, 0.70),
        "score": (0.62, 0.59, 0.53),
        "accent": (0.68, 0.53, 0.16),
    },
    "antirad_tablets": {
        "shape": "round_beveled",
        "foil": (0.48, 0.50, 0.53),
        "pvc": (0.64, 0.63, 0.62),
        "pill": (0.82, 0.64, 0.28),
        "pill_rim": (0.72, 0.54, 0.22),
        "score": (0.58, 0.42, 0.16),
        "accent": (0.62, 0.20, 0.16),
    },
    "bio_sorbent_tablets": {
        "shape": "round_scored",
        "foil": (0.64, 0.68, 0.66),
        "pvc": (0.72, 0.76, 0.74),
        "pill": (0.24, 0.27, 0.25),
        "pill_rim": (0.19, 0.22, 0.20),
        "score": (0.12, 0.14, 0.13),
        "accent": (0.19, 0.48, 0.32),
    },
    "psi_blocker_tablets": {
        "shape": "capsule",
        "foil": (0.56, 0.58, 0.61),
        "pvc": (0.70, 0.68, 0.70),
        "pill": (0.68, 0.15, 0.17),
        "pill_rim": (0.42, 0.11, 0.13),
        "score": (0.35, 0.10, 0.11),
        "accent": (0.66, 0.16, 0.18),
    },
}

LOOSE_PILLS = {
    "medkit": {"shape": "round_scored", "pill": (0.90, 0.88, 0.82), "pill_rim": (0.82, 0.80, 0.74), "score": (0.64, 0.62, 0.56)},
    "caffeine_tablets": PALETTES["caffeine_tablets"],
    "antirad_tablets": PALETTES["antirad_tablets"],
    "bio_sorbent_tablets": PALETTES["bio_sorbent_tablets"],
    "psi_blocker_tablets": PALETTES["psi_blocker_tablets"],
}

CELL_CENTERS = [
    (x, z) for z in (4.0, 8.0, 12.0) for x in (5.0, 11.0)
]


def materials_for(item_id: str) -> dict[str, str]:
    return {
        "foil": "examplemod:item/medical_tablets/foil",
        "pvc": "examplemod:item/medical_tablets/pvc",
        "pill": "examplemod:item/medical_tablets/pill",
        "pill_rim": "examplemod:item/medical_tablets/pill",
        "score": "examplemod:item/medical_tablets/pill",
        "accent": "examplemod:item/medical_tablets/pvc",
        "details": f"examplemod:item/medical_tablets/{item_id}_details",
    }


def add_blister_cell(m: Mesh, cx: float, cz: float, spec: dict, y_base: float = 7.60):
    """One blister pocket: molded flange ring + pill/capsule dome matching drug type."""
    shape = spec["shape"]
    if shape == "capsule":
        # Elongated oval blister collar + realistic two-piece horizontal gelatin capsule along Z
        sq = (0.72, 1.18)
        m.lathe_section("Pocket collar", "pvc", np.array([cx, y_base, cz]), (0.0, 1.0, 0.0),
                        [(1.42, 0.0), (1.36, 0.08), (1.16, 0.14)], segments=24, squash=sq)
        cap_center = np.array([cx, y_base + 0.46, cz])
        cap_sq = (1.0, 0.68)
        m.lathe_section("Capsule body", "pill", cap_center, (0.0, 0.0, 1.0),
                        [(0.0, -1.16), (0.28, -1.12), (0.50, -0.96), (0.60, -0.76), (0.62, -0.58), (0.62, 0.02)],
                        segments=24, squash=cap_sq)
        m.lathe_section("Capsule cap", "pill_rim", cap_center, (0.0, 0.0, 1.0),
                        [(0.62, -0.04), (0.665, -0.01), (0.665, 0.58), (0.64, 0.78), (0.52, 0.98), (0.28, 1.13), (0.0, 1.18)],
                        segments=24, squash=cap_sq)
    elif shape == "round_beveled":
        m.lathe_section("Pocket collar", "pvc", np.array([cx, y_base, cz]), (0.0, 1.0, 0.0),
                        [(1.36, 0.0), (1.30, 0.08), (1.12, 0.12)], segments=24)
        m.lathe_section("Tablet dome", "pill", np.array([cx, y_base + 0.10, cz]), (0.0, 1.0, 0.0),
                        [(1.10, 0.0), (1.12, 0.26), (1.04, 0.48), (0.78, 0.66), (0.38, 0.75), (0.0, 0.77)],
                        segments=24)
    else:
        # Scored flat-beveled tablet inside molded pocket
        m.lathe_section("Pocket collar", "pvc", np.array([cx, y_base, cz]), (0.0, 1.0, 0.0),
                        [(1.38, 0.0), (1.32, 0.08), (1.16, 0.12)], segments=24)
        m.lathe_multi("Tablet dome", "pill", np.array([cx, y_base + 0.10, cz]), (0.0, 1.0, 0.0), [
            [(1.14, 0.0), (1.14, 0.36)],
            [(1.14, 0.36), (1.02, 0.56), (0.86, 0.64), (0.0, 0.64)],
        ], segments=24)
        # Clean crisp score line confined strictly within the flat r<=0.86 face
        m.prism("Tablet score", "score", 1, np.array([cx, y_base + 0.715, cz]),
                0.10, 1.44, 0.025, 0.035, bevel=0.014, segments=2)


def add_blister_base(m: Mesh, item_id: str, spec: dict, omitted_cell: tuple[float, float] | None):
    """Embossed aluminum foil underside + molded PVC carrier sheet + remaining cells."""
    # Aluminum foil backing (Y: 7.00 .. 7.20)
    m.prism("Foil sheet", "foil", 1, np.array([8.0, 7.00, 8.0]),
            12.40, 10.80, 0.62, 0.20, bevel=0.03, segments=5)
    # Printed back foil label facing -Y (reads upright when held/tilted)
    m.label("Foil back print", "details",
            np.array([8.0, 6.996, 8.0]),
            (0.0, -1.0, 0.0),
            9.60, 11.20,
            textures.ATLAS_RECTS["back_foil"],
            up=(0.0, 0.0, -1.0))

    # Molded upper carrier sheet (Y: 7.20 .. 7.60)
    m.prism("Carrier sheet", "pvc", 1, np.array([8.0, 7.20, 8.0]),
            12.30, 10.70, 0.58, 0.40, bevel=0.05, segments=5)

    # Center printed drug band between the two tablet columns (runs along Z at X=8.0)
    m.label("Center label strip", "details",
            np.array([8.0, 7.608, 8.0]),
            (0.0, 1.0, 0.0),
            11.00, 1.15,
            textures.ATLAS_RECTS["front_strip"],
            up=(1.0, 0.0, 0.0))

    # Subtle snap-perforation notches at top/bottom ends of the center seam
    for pz in (2.06, 13.94):
        m.prism("Snap notch", "accent", 1, np.array([8.0, 7.56, pz]),
                0.28, 0.14, 0.03, 0.06, bevel=0.01, segments=2)

    # Flat foil pad strictly under pill/capsule footprint so all 6 cells match when intact
    if spec["shape"] == "capsule":
        foil_r, foil_sq = 0.68, (0.72, 1.18)
    else:
        foil_r, foil_sq = 0.96, (1.0, 1.0)
    for cx, cz in CELL_CENTERS:
        if omitted_cell is not None and abs(cx - omitted_cell[0]) < 0.01 and abs(cz - omitted_cell[1]) < 0.01:
            m.lathe_section("Foil window", "foil", np.array([cx, 7.601, cz]), (0.0, 1.0, 0.0),
                            [(foil_r, 0.0), (foil_r - 0.06, 0.012), (0.0, 0.012)], segments=20, squash=foil_sq)
        else:
            add_blister_cell(m, cx, cz, spec, y_base=7.60)


def build_loose_pill(spec: dict) -> Mesh:
    """Small realistic pill/capsule centered at (8, 8, 8), ~1.0 model unit wide."""
    m = Mesh()
    shape = spec["shape"]
    if shape == "capsule":
        cap_sq = (1.0, 0.72)
        m.lathe_section("Loose capsule body", "pill", np.array([8.0, 8.0, 8.0]), (0.0, 0.0, 1.0),
                        [(0.0, -0.72), (0.18, -0.69), (0.31, -0.58), (0.36, -0.44), (0.36, 0.02)],
                        segments=20, squash=cap_sq)
        m.lathe_section("Loose capsule cap", "pill_rim", np.array([8.0, 8.0, 8.0]), (0.0, 0.0, 1.0),
                        [(0.36, -0.02), (0.39, 0.01), (0.39, 0.42), (0.32, 0.58), (0.18, 0.69), (0.0, 0.72)],
                        segments=20, squash=cap_sq)
    else:
        m.lathe_multi("Loose pill", "pill", np.array([8.0, 7.82, 8.0]), (0.0, 1.0, 0.0), [
            [(0.0, 0.0), (0.36, 0.01), (0.48, 0.10)],
            [(0.48, 0.10), (0.48, 0.26)],
            [(0.48, 0.26), (0.36, 0.35), (0.0, 0.36)],
        ], segments=20)
        if shape == "round_scored":
            m.prism("Loose pill score", "score", 1, np.array([8.0, 8.174, 8.0]),
                    0.055, 0.62, 0.010, 0.009, bevel=0.003, segments=2)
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


def write_item_json(path: Path, item_id: str, particle: str):
    data = {
        "loader": "forge:separate_transforms",
        "gui_light": "front",
        "textures": {"particle": particle},
        "base": {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/medical/{item_id}_blister_full.obj",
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
                "textures": {"layer0": f"examplemod:item/{item_id}_icon"},
            }
        },
    }
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main():
    textures.build_all()
    OUT.mkdir(parents=True, exist_ok=True)

    for item_id, spec in PALETTES.items():
        mats = materials_for(item_id)
        prefix = "caffeine" if item_id == "caffeine_tablets" else item_id

        body = Mesh()
        add_blister_base(body, item_id, spec, omitted_cell=(5.0, 12.0))
        body.finalize_colors(spec, samples=3, ao_radius=0.55, ao_strength=0.14)

        cell = Mesh()
        add_blister_cell(cell, 5.0, 12.0, spec, y_base=7.60)
        cell.finalize_colors(spec, samples=3, ao_radius=0.55, ao_strength=0.14)

        body_left = Mesh()
        add_blister_base(body_left, item_id, spec, omitted_cell=(11.0, 12.0))
        body_left.finalize_colors(spec, samples=3, ao_radius=0.55, ao_strength=0.14)

        cell_left = Mesh()
        add_blister_cell(cell_left, 11.0, 12.0, spec, y_base=7.60)
        cell_left.finalize_colors(spec, samples=3, ao_radius=0.55, ao_strength=0.14)

        full = Mesh()
        full.faces = body.faces + cell.faces

        exports = (
            (f"{prefix}_blister_body", body),
            (f"{prefix}_blister_cell", cell),
            (f"{prefix}_blister_body_left", body_left),
            (f"{prefix}_blister_cell_left", cell_left),
            (f"{item_id}_blister_full", full),
        )
        for model_name, mesh in exports:
            mesh.export_obj(OUT / f"{model_name}.obj", OUT / f"{model_name}.mtl", mats)
            if not model_name.endswith("_full"):
                write_obj_json(
                    OUT / f"{model_name}.json",
                    f"examplemod:models/item/medical/{model_name}.obj",
                    mats["foil"],
                )

        write_item_json(OUT / f"{item_id}.json", item_id, mats["foil"])
        s = full.stats()
        print(f"{item_id:20s}: {s['triangles']:4d} tris, bounds {s['bounds_min']} .. {s['bounds_max']}")

    # Loose pills for TabletVisual
    for pill_id, spec in LOOSE_PILLS.items():
        mats = {
            "pill": "examplemod:item/medical_tablets/pill",
            "pill_rim": "examplemod:item/medical_tablets/pill",
            "score": "examplemod:item/medical_tablets/pill",
        }
        pill = build_loose_pill(spec)
        pill.finalize_colors(spec, samples=3, ao_radius=0.30, ao_strength=0.12)
        name = f"{pill_id}_pill"
        pill.export_obj(OUT / f"{name}.obj", OUT / f"{name}.mtl", mats)
        write_obj_json(
            OUT / f"{name}.json",
            f"examplemod:models/item/medical/{name}.obj",
            mats["pill"],
        )
        print(f"loose {name:20s}: {pill.stats()['triangles']:4d} tris")


if __name__ == "__main__":
    main()
