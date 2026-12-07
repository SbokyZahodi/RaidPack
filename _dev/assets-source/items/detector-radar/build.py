"""Build the redesigned ergonomic DPA-02 Radar detector directly into Content resources.

Run from the project root:
    py -3 _dev/assets-source/items/detector-radar/build.py
"""

from __future__ import annotations

import json
import math
import sys
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
PISKLYA_HP = ROOT / "_dev/assets-source/items/detector-pisklya/highpoly"
sys.path.insert(0, str(HERE))
sys.path.append(str(PISKLYA_HP))

from mesh_lib import Mesh, norm  # noqa: E402
import textures  # noqa: E402

MODELS_OUT = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/models/item"
MODEL_ID = "detector_radar"
ATLAS = textures.atlas_uv

MATERIALS = {
    "slate": f"examplemod:item/{MODEL_ID}/shell",
    "slate_dark": f"examplemod:item/{MODEL_ID}/shell",
    "rubber": f"examplemod:item/{MODEL_ID}/rubber",
    "steel": f"examplemod:item/{MODEL_ID}/metal",
    "steel_dark": f"examplemod:item/{MODEL_ID}/metal",
    "gunmetal": f"examplemod:item/{MODEL_ID}/metal",
    "copper": f"examplemod:item/{MODEL_ID}/metal",
    "dark": f"examplemod:item/{MODEL_ID}/rubber",
    "details": f"examplemod:item/{MODEL_ID}/details",
}

DISPLAY = {
    "gui": {"rotation": [14, -24, 0], "translation": [0.0, -0.1, 0], "scale": [1.14, 1.14, 1.14]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.55, 0.55, 0.55]},
    "fixed": {"rotation": [0, 180, 0], "translation": [0, -0.2, 0], "scale": [0.90, 0.90, 0.90]},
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

SCREEN_D = 2.38
SCREEN_W = 3.80
SCREEN_H = 2.40
SCREEN_OFFSET = 0.088


def head_front_point(u: float, d: float, offset: float = 0.0) -> np.ndarray:
    return HEAD_ANCHOR + U_FACE * u + V_FACE * d + N_FACE * (FRONT_HALF_Z + offset)


def head_back_point(u: float, d: float, back_half: float, offset: float = 0.0) -> np.ndarray:
    return HEAD_ANCHOR + U_FACE * u + V_FACE * d - N_FACE * (back_half + offset)


def _body_stations():
    stations = []

    # 1. Ergonomic palm grip matching Pisklya's hand fit
    lower_spec = [
        (2.38, 8.15, 0.0, 2.25, 1.02, 0.44),
        (2.48, 8.15, 0.0, 3.05, 1.54, 0.56),
        (2.68, 8.15, 0.0, 3.56, 1.88, 0.58),
        (3.15, 8.15, 0.0, 3.66, 1.96, 0.56),
        (4.30, 8.15, 0.0, 3.64, 1.96, 0.56),
        (5.40, 8.14, 2.0, 3.54, 1.94, 0.54),
        (6.05, 8.08, 6.5, 3.74, 1.98, 0.54),
        (6.62, 7.97, 14.0, 4.46, 2.08, 0.55),
    ]
    for y, z, deg, w, h, r in lower_spec:
        rad = math.radians(deg)
        v_ax = np.array([0.0, math.sin(rad), math.cos(rad)])
        stations.append((np.array([8.0, y, z]), U_FACE, v_ax, w, h, r))

    # 2. Wider 22-deg angled display head for the 180-deg OLED sector screen
    upper_spec = [
        (0.00, 5.20, 1.08, 0.56, True),
        (0.55, 5.38, 1.08, 0.56, True),
        (1.45, 5.46, 1.08, 0.56, True),
        (2.45, 5.44, 1.06, 0.56, True),
        (3.30, 5.32, 1.02, 0.56, True),
        (3.80, 5.14, 0.96, 0.54, True),
        (4.08, 4.74, 0.84, 0.46, False),
        (4.30, 4.02, 0.66, 0.36, False),
        (4.46, 3.05, 0.44, 0.26, False),
        (4.56, 2.00, 0.24, 0.16, False),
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
    # 1. Sculpted ergonomic slate chassis
    # ------------------------------------------------------------------
    m.loft_rounded("Body", "slate", _body_stations(), corner_segments=6,
                   cap_bottom=True, cap_top=True)

    # ------------------------------------------------------------------
    # 2. Lower handle rubber grips + heel bumper + lanyard loop
    # ------------------------------------------------------------------
    for sx in (-1.0, 1.0):
        m.prism("Grip pad", "rubber", 0, (8.0 + sx * 1.71, 4.30, 8.15),
                1.14, 2.25, 0.26, sx * 0.14, bevel=0.055, segments=6, cap_back=False)
        for ry in (3.54, 3.92, 4.30, 4.68, 5.06):
            m.prism("Grip rib", "dark", 0, (8.0 + sx * 1.80, ry, 8.15),
                    0.86, 0.12, 0.04, sx * 0.03, bevel=0.012, segments=4, cap_back=False)

    m.prism("Bottom bumper", "rubber", 1, (8.0, 2.45, 8.15),
            2.30, 1.12, 0.38, -0.09, bevel=0.03, segments=6, cap_front=False)
    m.ring("Lanyard mount", "gunmetal", 1, (8.0, 2.38, 8.15),
           0.70, 0.32, 0.11, 0.085, thickness_outer=0.05, segments=6)

    # ------------------------------------------------------------------
    # 3. 22-deg angled gunmetal display shroud, recessed OLED & visor brow
    # ------------------------------------------------------------------
    m.ring("Faceplate gasket", "dark", 2, head_front_point(0.0, 2.08, 0.004),
           4.78, 3.78, 0.42, 0.08, thickness_outer=0.025, segments=8, basis=face_basis)
    m.prism("Faceplate shroud", "gunmetal", 2, head_front_point(0.0, 2.08, 0.032),
            4.64, 3.64, 0.38, 0.08, bevel=0.035, segments=8, cap_back=False, basis=face_basis)

    # Corner screws clear of the visor ears
    for su, sd in ((-2.10, 3.48), (2.10, 3.48), (-2.04, 0.58), (2.04, 0.58)):
        m.screw("Shroud screw", head_front_point(su, sd, 0.072), N_FACE,
                0.085, 0.040, material="steel", slot_angle=18 + (su * 9 + sd * 13) % 55)

    # Recessed OLED frame + glass bay
    screen_center = head_front_point(0.0, SCREEN_D, SCREEN_OFFSET)
    m.ring("OLED bezel", "steel_dark", 2, head_front_point(0.0, SCREEN_D, 0.115),
           SCREEN_W + 0.30, SCREEN_H + 0.28, 0.18, 0.15, thickness_outer=0.085,
           segments=6, basis=face_basis)
    m.label("OLED glass", screen_center, N_FACE,
            SCREEN_W, SCREEN_H, lambda u, v: ATLAS("screen_off", u, v), up=V_FACE)

    # Anti-glare protective visor hood perched cleanly inside the top screws
    m.prism("OLED visor hood", "gunmetal", 2, head_front_point(0.0, 3.70, 0.26),
            3.86, 0.22, 0.07, 0.40, bevel=0.035, segments=4,
            cap_back=False, basis=face_basis)
    for sx in (-1.0, 1.0):
        m.prism("OLED visor ear", "gunmetal", 2, head_front_point(sx * 1.87, 3.38, 0.21),
                0.13, 0.66, 0.04, 0.28, bevel=0.025, segments=4, cap_back=False, basis=face_basis)

    # Clean acoustic buzzer louvers + green status LED below the OLED screen
    for sd in (0.56, 0.78):
        slot_c = head_front_point(0.18, sd, 0.062)
        m.prism("Buzzer louver rim", "steel", 2, slot_c,
                2.64, 0.135, 0.04, 0.025, bevel=0.008, segments=4, cap_back=False, basis=face_basis)
        m.prism("Buzzer louver hole", "dark", 2, slot_c + N_FACE * 0.010,
                2.52, 0.085, 0.028, 0.014, bevel=0.0, segments=4, cap_back=False, basis=face_basis)

    led_pos = head_front_point(-1.52, 0.67, 0.074)
    m.lathe("Power LED bezel", "steel", led_pos - N_FACE * 0.015, N_FACE,
            [(0.13, 0.0), (0.13, 0.022), (0.098, 0.030)], 16)
    m.led("Power LED", led_pos + N_FACE * 0.016, N_FACE, 0.082,
          lambda u, v: ATLAS("led_power", 0.5 + (u - 0.5) * 0.72, 0.5 + (v - 0.5) * 0.72))

    # ------------------------------------------------------------------
    # 4. Top crown 180-deg phased-array emitter bar & twin sensor horns
    # ------------------------------------------------------------------
    # Proud low-profile phased-array emitter pod sitting clearly atop the crown
    crown_base = HEAD_ANCHOR + V_FACE * 4.32 + N_FACE * 0.12
    m.prism("Emitter housing", "gunmetal", 1, crown_base + V_FACE * 0.28,
            2.62, 0.92, 0.22, 0.66, bevel=0.05, segments=6, basis=(U_FACE, -N_FACE, V_FACE))
    m.prism("Emitter window", "dark", 2, crown_base + V_FACE * 0.32 + N_FACE * 0.44,
            2.12, 0.34, 0.06, 0.08, bevel=0.015, segments=4, cap_back=False, basis=face_basis)
    for cu in (-0.62, 0.0, 0.62):
        m.prism("Waveguide fin", "copper", 2, crown_base + U_FACE * cu + V_FACE * 0.32 + N_FACE * 0.46,
                0.32, 0.20, 0.03, 0.06, bevel=0.01, segments=4, cap_back=False, basis=face_basis)
    m.tube("Emitter guard", "steel",
           [crown_base + U_FACE * (-1.14) + V_FACE * 0.32 + N_FACE * 0.56,
            crown_base + U_FACE * 1.14 + V_FACE * 0.32 + N_FACE * 0.56],
           0.045, sides=8, cap=True)

    # Twin symmetrical directional radar horns on the upper shoulders
    for sx in (-1.0, 1.0):
        pod_base = HEAD_ANCHOR + U_FACE * (sx * 2.26) + V_FACE * 3.68 + N_FACE * (-0.02)
        horn_dir = norm(np.array([sx * 0.28, 0.90, -0.34]))
        m.prism("Horn saddle", "gunmetal", 0, pod_base,
                0.76, 0.78, 0.20, sx * 0.34, bevel=0.04, segments=6,
                basis=(N_FACE, V_FACE, U_FACE))
        m.lathe("Horn collar", "copper", pod_base + U_FACE * (sx * 0.12) + V_FACE * 0.24, horn_dir,
                [(0.28, 0.0), (0.30, 0.09), (0.25, 0.22), (0.21, 0.28)], 20)
        m.lathe("Horn barrel", "steel_dark", pod_base + U_FACE * (sx * 0.12) + V_FACE * 0.24 + horn_dir * 0.28, horn_dir,
                [(0.20, 0.0), (0.18, 0.65), (0.145, 1.22)], 18)
        m.lathe("Horn ring", "steel", pod_base + U_FACE * (sx * 0.12) + V_FACE * 0.24 + horn_dir * 1.08, horn_dir,
                [(0.185, 0.0), (0.185, 0.11), (0.155, 0.13)], 18)
        m.lathe("Horn tip", "rubber", pod_base + U_FACE * (sx * 0.12) + V_FACE * 0.24 + horn_dir * 1.48, horn_dir,
                [(0.150, 0.0), (0.165, 0.09), (0.135, 0.20), (0.015, 0.26)], 18, cap_top=True)

    # ------------------------------------------------------------------
    # 5. Side controls: left thumb mode wheel & right power slider
    # ------------------------------------------------------------------
    m.prism("Thumbwheel recess", "dark", 0, (5.92, 6.72, 7.98),
            0.90, 1.24, 0.16, -0.14, bevel=0.02, segments=6, cap_front=False)
    m.knurled("Thumbwheel", "rubber", (5.68, 6.72, 7.98), (1, 0, 0),
              0.46, 0.24, flutes=26, depth=0.040, caps=True)
    m.lathe("Thumbwheel hub", "steel", (5.56, 6.72, 7.98), (-1, 0, 0),
            [(0.18, 0.0), (0.18, 0.03), (0.14, 0.04)], 18, cap_top=True)

    m.prism("Power recess", "gunmetal", 0, (9.84, 5.85, 8.10),
            0.76, 1.12, 0.14, 0.10, bevel=0.015, segments=6, cap_back=False)
    m.prism("Power slider", "rubber", 0, (9.94, 6.00, 8.10),
            0.46, 0.42, 0.08, 0.12, bevel=0.022, segments=6, cap_back=False)

    # ------------------------------------------------------------------
    # 6. Clean back panel: battery door + upper vent slots (no stickers)
    # ------------------------------------------------------------------
    m.prism("Battery hatch", "slate_dark", 2, (8.0, 4.55, 7.16),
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
                2.35, 0.12, 0.04, -0.025, bevel=0.005, segments=4, cap_front=False, basis=face_basis)

    return m, screen_center


def main():
    textures.build_all()
    m, screen_center = build()
    m.finalize_colors()
    MODELS_OUT.mkdir(parents=True, exist_ok=True)
    obj = MODELS_OUT / f"{MODEL_ID}.obj"
    mtl = MODELS_OUT / f"{MODEL_ID}.mtl"
    model = MODELS_OUT / f"{MODEL_ID}.json"
    m.export(obj, mtl, model, MATERIALS, DISPLAY, MODEL_ID)
    stats = m.stats()
    print(f"Built {MODEL_ID}: faces={stats['faces']}, triangles={stats['triangles']}")
    print("bounds:", stats["bounds_min"], stats["bounds_max"])
    print(
        f"screen_center=({screen_center[0]:.6f}, {screen_center[1]:.6f}, {screen_center[2]:.6f}), "
        f"size=({SCREEN_W:.4f}, {SCREEN_H:.4f}), tilt={HEAD_TILT_DEG:.2f}"
    )


if __name__ == "__main__":
    main()
