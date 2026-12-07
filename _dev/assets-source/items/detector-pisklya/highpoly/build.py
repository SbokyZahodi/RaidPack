"""Build the redesigned ergonomic Pisklya P-01 ("Otklik"-style) field detector.

Run from the project root:

    py -3 _dev/assets-source/items/detector-pisklya/highpoly/build.py

Outputs in highpoly/out/:
    detector_pisklya_hi.obj
    detector_pisklya_hi.mtl
    detector_pisklya_hi.json
    detector_pisklya_hi_contact.mtl
    detector_pisklya_hi_contact.json
    detector_otklik.json
    textures/*.png
"""

from __future__ import annotations

import json
import math
from pathlib import Path

import numpy as np

from mesh_lib import Mesh, norm, lerp, smoothstep, basis_from_normal, TAU
import textures

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
MODEL_ID = "detector_pisklya_hi"

ATLAS = textures.atlas_uv
MATERIALS = {
    "shell": f"examplemod:item/{MODEL_ID}/shell",
    "shell_dark": f"examplemod:item/{MODEL_ID}/shell",
    "rubber": f"examplemod:item/{MODEL_ID}/rubber",
    "steel": f"examplemod:item/{MODEL_ID}/metal",
    "steel_dark": f"examplemod:item/{MODEL_ID}/metal",
    "gunmetal": f"examplemod:item/{MODEL_ID}/metal",
    "brass": f"examplemod:item/{MODEL_ID}/brass",
    "lens": f"examplemod:item/{MODEL_ID}/lens",
    "dark": f"examplemod:item/{MODEL_ID}/rubber",
    "details": f"examplemod:item/{MODEL_ID}/details",
}

DISPLAY = {
    "gui": {"rotation": [14, -24, 0], "translation": [-0.2, -0.1, 0], "scale": [1.18, 1.18, 1.18]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.55, 0.55, 0.55]},
    "fixed": {"rotation": [0, 180, 0], "translation": [0, -0.3, 0], "scale": [0.92, 0.92, 0.92]},
    "firstperson_righthand": {"rotation": [0, -20, -5], "translation": [0, 2.2, 0], "scale": [0.76, 0.76, 0.76]},
    "firstperson_lefthand": {"rotation": [0, 20, 5], "translation": [0, 2.2, 0], "scale": [0.76, 0.76, 0.76]},
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 1.8, 0.2], "scale": [0.64, 0.64, 0.64]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 1.8, 0.2], "scale": [0.64, 0.64, 0.64]},
}

HEAD_TILT_DEG = 22.0
HEAD_RAD = math.radians(HEAD_TILT_DEG)
U_FACE = np.array([1.0, 0.0, 0.0])
V_FACE = np.array([0.0, math.cos(HEAD_RAD), -math.sin(HEAD_RAD)])
N_FACE = np.array([0.0, math.sin(HEAD_RAD), math.cos(HEAD_RAD)])
HEAD_ANCHOR = np.array([8.0, 7.15, 7.82])
FRONT_HALF_Z = 1.08


def head_front_point(u: float, d: float, offset: float = 0.0) -> np.ndarray:
    """Point on the 22-deg angled upper front face (offset along N_FACE)."""
    return HEAD_ANCHOR + U_FACE * u + V_FACE * d + N_FACE * (FRONT_HALF_Z + offset)


def head_back_point(u: float, d: float, back_half: float, offset: float = 0.0) -> np.ndarray:
    return HEAD_ANCHOR + U_FACE * u + V_FACE * d - N_FACE * (back_half + offset)


def _body_stations():
    """Return (center, u_ax, v_ax, w, h, r) stations from bottom heel to crown."""
    stations = []

    # 1. Lower ergonomic grip (upright, slight palm swell, narrower waist)
    lower_spec = [
        (2.38, 8.15, 0.0, 2.25, 1.02, 0.44),
        (2.48, 8.15, 0.0, 3.05, 1.54, 0.56),
        (2.68, 8.15, 0.0, 3.56, 1.88, 0.58),
        (3.15, 8.15, 0.0, 3.66, 1.96, 0.56),
        (4.30, 8.15, 0.0, 3.64, 1.96, 0.56),
        (5.40, 8.14, 2.0, 3.54, 1.94, 0.54),
        (6.05, 8.08, 6.5, 3.66, 1.98, 0.54),
        (6.62, 7.97, 14.0, 4.24, 2.08, 0.55),
    ]
    for y, z, deg, w, h, r in lower_spec:
        rad = math.radians(deg)
        v_ax = np.array([0.0, math.sin(rad), math.cos(rad)])
        stations.append((np.array([8.0, y, z]), U_FACE, v_ax, w, h, r))

    # 2. Angled upper sensor head: front face stays strictly on HEAD_ANCHOR + N_FACE * FRONT_HALF_Z
    # over the flat faceplate region (d <= 3.70), then tapers symmetrically to a smooth dome crown.
    upper_spec = [
        (0.00, 4.86, 1.08, 0.56, True),
        (0.55, 4.98, 1.08, 0.56, True),
        (1.45, 5.04, 1.08, 0.56, True),
        (2.45, 5.00, 1.06, 0.56, True),
        (3.30, 4.88, 1.02, 0.56, True),
        (3.75, 4.72, 0.96, 0.54, True),
        (4.02, 4.34, 0.84, 0.46, False),
        (4.24, 3.68, 0.66, 0.36, False),
        (4.40, 2.75, 0.44, 0.26, False),
        (4.50, 1.75, 0.24, 0.16, False),
    ]
    top_center_shift = FRONT_HALF_Z - (FRONT_HALF_Z + 0.96) * 0.5
    for d, w, back_half, r, keep_front_plane in upper_spec:
        if keep_front_plane:
            h = FRONT_HALF_Z + back_half
            center_shift = FRONT_HALF_Z - h * 0.5
        else:
            h = back_half * 2.0
            center_shift = top_center_shift
        c = HEAD_ANCHOR + V_FACE * d + N_FACE * center_shift
        stations.append((c, U_FACE, N_FACE, w, h, r))

    return stations


def build():
    m = Mesh()
    face_basis = (U_FACE, V_FACE, N_FACE)

    # ------------------------------------------------------------------
    # 1. Sculpted ergonomic chassis (lofted handle -> angled head)
    # ------------------------------------------------------------------
    m.loft_rounded("Body", "shell", _body_stations(), corner_segments=6,
                   cap_bottom=True, cap_top=True)

    # ------------------------------------------------------------------
    # 2. Lower handle rubber side grips + heel bumper + lanyard loop
    # ------------------------------------------------------------------
    for sx in (-1.0, 1.0):
        # Contoured side rubber grip pad tucked cleanly inside the handle profile
        m.prism("Grip pad", "rubber", 0, (8.0 + sx * 1.71, 4.30, 8.15),
                1.14, 2.25, 0.26, sx * 0.14, bevel=0.055, segments=6, cap_back=False)
        for ry in (3.54, 3.92, 4.30, 4.68, 5.06):
            m.prism("Grip rib", "dark", 0, (8.0 + sx * 1.80, ry, 8.15),
                    0.86, 0.12, 0.04, sx * 0.03, bevel=0.012, segments=4, cap_back=False)

    # Heel bumper pad & flush lanyard loop
    m.prism("Bottom bumper", "rubber", 1, (8.0, 2.45, 8.15),
            2.30, 1.12, 0.38, -0.09, bevel=0.03, segments=6, cap_front=False)
    m.ring("Lanyard mount", "gunmetal", 1, (8.0, 2.38, 8.15),
           0.70, 0.32, 0.11, 0.085, thickness_outer=0.05, segments=6)

    # ------------------------------------------------------------------
    # 3. Angled upper gunmetal shroud, bezel, hooded amber lamp & speaker
    # ------------------------------------------------------------------
    shroud_c = head_front_point(0.0, 2.08, 0.032)
    m.ring("Faceplate gasket", "dark", 2, head_front_point(0.0, 2.08, 0.004),
           4.02, 3.48, 0.42, 0.08, thickness_outer=0.025, segments=8, basis=face_basis)
    m.prism("Faceplate shroud", "gunmetal", 2, shroud_c,
            3.88, 3.34, 0.38, 0.08, bevel=0.035, segments=8, cap_back=False, basis=face_basis)

    # Corner slotted screws cleanly inside the flat gunmetal shroud
    for su in (-1.56, 1.56):
        for sd in (0.68, 3.48):
            m.screw("Shroud screw", head_front_point(su, sd, 0.072), N_FACE,
                    0.090, 0.042, material="steel", slot_angle=22 + (su * 13 + sd * 9) % 55)

    # Large hooded amber contact lamp (upper focus of the angled head)
    lamp_d = 2.54
    lamp_base = head_front_point(0.0, lamp_d, 0.070)
    m.lathe("Lamp gasket", "rubber", lamp_base, N_FACE,
            [(1.26, 0.0), (1.24, 0.018), (1.12, 0.022), (1.08, 0.0)], 40)
    m.lathe("Lamp collar", "steel_dark", lamp_base + N_FACE * 0.015, N_FACE,
            [(1.16, 0.0), (1.18, 0.055), (1.12, 0.125), (1.01, 0.185), (0.93, 0.230)], 40)
    m.lathe("Lamp brass ring", "brass", lamp_base + N_FACE * 0.235, N_FACE,
            [(1.00, 0.0), (1.01, 0.025), (0.94, 0.060), (0.89, 0.075)], 40)
    m.lathe("Lamp lens", "lens", lamp_base + N_FACE * 0.295, N_FACE,
            [(0.89, 0.0), (0.875, 0.045), (0.80, 0.105), (0.66, 0.165),
             (0.45, 0.210), (0.20, 0.232), (0.01, 0.238)],
            40, radial_uv=True)

    # Bold protective visor hood overhanging the upper half of the lamp bezel
    m.arc_hood("Lamp hood", "gunmetal",
               lamp_base + N_FACE * 0.03, U_FACE, V_FACE, N_FACE,
               r_inner=1.05, r_outer=1.26, depth_front=0.76, depth_back=0.0,
               angle_start_deg=8.0, angle_end_deg=172.0, segments=22, bevel=0.040)

    # Two slim horizontal steel guard wires across the dome (do not block glow)
    for gv in (-0.33, 0.33):
        span_x = math.sqrt(max(0.0, 0.96 * 0.96 - gv * gv))
        path = []
        for k in range(13):
            t = -1.0 + 2.0 * k / 12.0
            gu = t * span_x
            q = max(0.0, 1.0 - (gu * gu + gv * gv) / (1.00 * 1.00))
            gz = 0.32 + 0.24 * math.sqrt(q)
            path.append(lamp_base + U_FACE * gu + V_FACE * gv + N_FACE * gz)
        m.tube("Lamp guard", "steel", path, 0.034, sides=8, cap=True)

    # Clean horizontal speaker louver slots below the lamp
    for sd in (0.72, 0.95, 1.18):
        slot_c = head_front_point(0.18, sd, 0.062)
        m.prism("Speaker louver rim", "steel", 2, slot_c,
                2.32, 0.140, 0.042, 0.026, bevel=0.008, segments=4, cap_back=False, basis=face_basis)
        m.prism("Speaker louver hole", "dark", 2, slot_c + N_FACE * 0.010,
                2.20, 0.088, 0.028, 0.014, bevel=0.0, segments=4, cap_back=False, basis=face_basis)

    # Single clean power status LED dot to the left of the speaker slots
    led_pos = head_front_point(-1.34, 0.95, 0.074)
    m.lathe("Power LED bezel", "steel", led_pos - N_FACE * 0.015, N_FACE,
            [(0.14, 0.0), (0.14, 0.022), (0.105, 0.030)], 16)
    m.led("Power LED", led_pos + N_FACE * 0.016, N_FACE, 0.088,
          lambda u, v: ATLAS("led_green", 0.5 + (u - 0.5) * 0.72, 0.5 + (v - 0.5) * 0.72))

    # ------------------------------------------------------------------
    # 4. Folding side antenna on upper-right shoulder (+X)
    # ------------------------------------------------------------------
    # Stowage channel milled visibly along the outer right flank
    stow_center = HEAD_ANCHOR + U_FACE * 2.51 + V_FACE * 1.45
    m.prism("Antenna channel rim", "gunmetal", 0, stow_center,
            0.38, 1.95, 0.08, 0.06, bevel=0.015, segments=4, cap_back=False,
            basis=(N_FACE, V_FACE, U_FACE))
    m.prism("Antenna channel", "dark", 0, stow_center + U_FACE * 0.022,
            0.24, 1.80, 0.05, 0.02, bevel=0.0, segments=4, cap_back=False,
            basis=(N_FACE, V_FACE, U_FACE))

    # Two-ear clevis hinge bracket + brass pivot bolt at upper-right shoulder (d = 2.68)
    hinge_base = HEAD_ANCHOR + U_FACE * 2.40 + V_FACE * 2.68
    for nz in (-0.19, 0.19):
        m.prism("Antenna clevis ear", "gunmetal", 0, hinge_base + U_FACE * 0.18 + N_FACE * nz,
                0.14, 0.56, 0.06, 0.40, bevel=0.02, segments=4,
                basis=(N_FACE, V_FACE, U_FACE))
    m.lathe("Antenna pivot pin", "brass", hinge_base + U_FACE * 0.24 - N_FACE * 0.30, N_FACE,
            [(0.11, 0.0), (0.11, 0.60)], 16, cap_bottom=True, cap_top=True)

    # Deployed antenna rod angled slightly outward (+X) & back (-Z)
    ant_origin = hinge_base + U_FACE * 0.26
    ant_dir = norm(np.array([0.16, 0.94, -0.30]))
    m.lathe("Antenna boot", "rubber", ant_origin, ant_dir,
            [(0.26, 0.0), (0.28, 0.12), (0.23, 0.25), (0.26, 0.38), (0.21, 0.52)], 24)
    m.lathe("Antenna collar", "brass", ant_origin + ant_dir * 0.52, ant_dir,
            [(0.21, 0.0), (0.23, 0.06), (0.20, 0.18), (0.17, 0.24)], 24)
    m.lathe("Antenna rod lower", "steel", ant_origin + ant_dir * 0.76, ant_dir,
            [(0.16, 0.0), (0.145, 1.35)], 20)
    m.lathe("Antenna ferrule", "brass", ant_origin + ant_dir * 2.11, ant_dir,
            [(0.185, 0.0), (0.185, 0.12), (0.155, 0.14)], 20)
    m.lathe("Antenna rod upper", "steel", ant_origin + ant_dir * 2.25, ant_dir,
            [(0.125, 0.0), (0.095, 1.38)], 18)
    m.lathe("Antenna tip", "rubber", ant_origin + ant_dir * 3.63, ant_dir,
            [(0.130, 0.0), (0.145, 0.09), (0.120, 0.20), (0.015, 0.26)], 18, cap_top=True)

    # ------------------------------------------------------------------
    # 5. Side controls: left thumb gain wheel & right power slider
    # ------------------------------------------------------------------
    # Left waist sensitivity thumbwheel positioned right at thumb reach
    m.prism("Thumbwheel recess", "dark", 0, (5.92, 6.72, 7.98),
            0.90, 1.24, 0.16, -0.14, bevel=0.02, segments=6, cap_front=False)
    m.knurled("Thumbwheel", "rubber", (5.68, 6.72, 7.98), (1, 0, 0),
              0.46, 0.24, flutes=26, depth=0.040, caps=True)
    m.lathe("Thumbwheel hub", "steel", (5.56, 6.72, 7.98), (-1, 0, 0),
            [(0.18, 0.0), (0.18, 0.03), (0.14, 0.04)], 18, cap_top=True)

    # Right waist sliding power switch
    m.prism("Power recess", "gunmetal", 0, (9.84, 5.85, 8.10),
            0.76, 1.12, 0.14, 0.10, bevel=0.015, segments=6, cap_back=False)
    m.prism("Power slider", "rubber", 0, (9.94, 6.00, 8.10),
            0.46, 0.42, 0.08, 0.12, bevel=0.022, segments=6, cap_back=False)

    # ------------------------------------------------------------------
    # 6. Clean back panel: battery door + upper vent slots (no stickers)
    # ------------------------------------------------------------------
    m.prism("Battery hatch", "shell_dark", 2, (8.0, 4.55, 7.16),
            2.32, 2.15, 0.26, -0.06, bevel=0.02, segments=6, cap_front=False)
    m.ring("Battery gasket", "dark", 2, (8.0, 4.55, 7.14),
           2.40, 2.22, 0.28, 0.055, segments=6)
    m.prism("Battery latch", "steel", 2, (8.0, 3.62, 7.13),
            0.92, 0.22, 0.05, -0.04, bevel=0.01, segments=4, cap_front=False)
    for sx in (7.16, 8.84):
        m.screw("Battery screw", (sx, 5.40, 7.13), (0, 0, -1), 0.082, 0.04,
                material="steel", slot_angle=28 + sx * 11)

    for sd in (2.30, 2.60, 2.90):
        m.prism("Rear vent", "dark", 2, head_back_point(0.0, sd, 1.05, 0.008),
                2.15, 0.12, 0.04, -0.025, bevel=0.005, segments=4, cap_front=False, basis=face_basis)

    return m


def main():
    textures.build_all()
    m = build()
    print("raw stats:", json.dumps(m.stats(), ensure_ascii=False))
    m.finalize_colors()
    OUT.mkdir(parents=True, exist_ok=True)
    obj = OUT / f"{MODEL_ID}.obj"
    mtl = OUT / f"{MODEL_ID}.mtl"
    model = OUT / f"{MODEL_ID}.json"
    m.export(obj, mtl, model, MATERIALS, DISPLAY, MODEL_ID)

    # Contact variant: fullbright Ka 1 1 1 AND swapped glowing lens_lit texture on `lens`
    contact_mtl = OUT / f"{MODEL_ID}_contact.mtl"
    blocks = mtl.read_text(encoding="utf-8").split("\n\n")
    for index, block in enumerate(blocks):
        if block.startswith("newmtl lens"):
            block = block.replace("Ka 0 0 0", "Ka 1 1 1")
            block = block.replace(
                f"map_Kd examplemod:item/{MODEL_ID}/lens",
                f"map_Kd examplemod:item/{MODEL_ID}/lens_lit",
            )
            blocks[index] = block
    contact_mtl.write_text("\n\n".join(blocks), encoding="utf-8")

    contact_json = OUT / f"{MODEL_ID}_contact.json"
    contact_data = json.loads(model.read_text(encoding="utf-8"))
    contact_data["mtl_override"] = f"examplemod:models/item/{MODEL_ID}_contact.mtl"
    contact_json.write_text(json.dumps(contact_data, ensure_ascii=False, indent=2) + "\n",
                            encoding="utf-8")

    selector = json.loads(model.read_text(encoding="utf-8"))
    selector["overrides"] = [{
        "predicate": {"examplemod:detector_contact": 1},
        "model": f"examplemod:item/{MODEL_ID}_contact",
    }]
    (OUT / "detector_otklik.json").write_text(
        json.dumps(selector, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    stats = m.stats()
    (OUT / "build_report.json").write_text(
        json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("faces:", stats["faces"], "triangles:", stats["triangles"])
    print("bounds:", stats["bounds_min"], stats["bounds_max"])
    print("wrote:", obj, "+", contact_mtl.name, contact_json.name)


if __name__ == "__main__":
    main()
