"""Build the high-poly modified Pisklya P-01M field detector.

Run from the project root:

    py -3 _dev/assets-source/items/detector-pisklya-modified/highpoly/build.py

Outputs (review only, not copied into the game yet):
    highpoly/out/detector_pisklya_m_hi.obj
    highpoly/out/detector_pisklya_m_hi.mtl
    highpoly/out/detector_pisklya_m_hi.json
    highpoly/out/textures/*.png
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
TEX = OUT / "textures"
MODEL_ID = "detector_pisklya_m_hi"

ATLAS = textures.atlas_uv
MATERIALS = {
    "shell": f"examplemod:item/{MODEL_ID}/shell",
    "shell_dark": f"examplemod:item/{MODEL_ID}/shell",
    "rubber": f"examplemod:item/{MODEL_ID}/rubber",
    "steel": f"examplemod:item/{MODEL_ID}/metal",
    "steel_dark": f"examplemod:item/{MODEL_ID}/metal",
    "brass": f"examplemod:item/{MODEL_ID}/brass",
    "lens": f"examplemod:item/{MODEL_ID}/lens",
    "dark": f"examplemod:item/{MODEL_ID}/rubber",
    "details": f"examplemod:item/{MODEL_ID}/details",
}

# Non-uniform body grid: dense over the rounded edges, sparse over the flat
# panels.  The surface is unchanged; only redundant interior quads disappear.
BODY_GRID = [0.0, 0.008, 0.020, 0.045, 0.080, 0.130, 0.200, 0.300,
             0.500, 0.700, 0.800, 0.870, 0.920, 0.955, 0.980, 0.992, 1.0]

DISPLAY = {
    "gui": {"rotation": [12, -22, 0], "translation": [0, -0.4, 0], "scale": [1.02, 1.02, 1.02]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.5, 0.5, 0.5]},
    "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [0.8, 0.8, 0.8]},
    "firstperson_righthand": {"rotation": [0, -20, -5], "translation": [0, 2, 0], "scale": [0.72, 0.72, 0.72]},
    "firstperson_lefthand": {"rotation": [0, 20, 5], "translation": [0, 2, 0], "scale": [0.72, 0.72, 0.72]},
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 1, 0], "scale": [0.6, 0.6, 0.6]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 1, 0], "scale": [0.6, 0.6, 0.6]},
}


def catmull_rom(points, samples=8):
    pts = [np.asarray(p, dtype=np.float64) for p in points]
    if len(pts) < 2:
        return pts
    extended = [pts[0] + (pts[0] - pts[1])] + pts + [pts[-1] + (pts[-1] - pts[-2])]
    out = []
    for i in range(1, len(extended) - 2):
        p0, p1, p2, p3 = extended[i - 1], extended[i], extended[i + 1], extended[i + 2]
        for k in range(samples):
            t = k / samples
            t2, t3 = t * t, t * t * t
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t +
                              (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 +
                              (-p0 + 3 * p1 - 3 * p2 + p3) * t3))
    out.append(pts[-1])
    return out


def led_uv(name):
    def fn(u, v):
        return ATLAS(name, 0.5 + (u - 0.5) * 0.76, 0.5 + (v - 0.5) * 0.76)
    return fn


def body_sdf(p):
    """Signed distance to the cast body; negative points are hidden inside it."""
    q = np.abs(np.asarray(p, dtype=np.float64) - np.array([8.0, 7.25, 7.5])) - \
        (np.array([3.15, 5.05, 1.50]) - 0.40)
    return float(np.linalg.norm(np.maximum(q, 0.0)) + min(float(np.max(q)), 0.0) - 0.40)


def build():
    m = Mesh()

    # ------------------------------------------------------------------
    # cast shell
    # ------------------------------------------------------------------
    m.rounded_box("Body", "shell", (8.0, 7.25, 7.5),
                  (3.15, 5.05, 1.50), 0.40, res=30, us=BODY_GRID)

    # front gasket and face plate
    m.ring("Front gasket", "dark", 2, (8.0, 7.25, 9.018),
           5.58, 9.28, 0.30, 0.10, thickness_outer=0.018, segments=10)
    m.prism("Faceplate", "shell", 2, (8.0, 7.25, 9.070),
            5.50, 9.20, 0.28, 0.10, bevel=0.035, segments=10, cap_back=False)
    m.ring("Faceplate seam", "dark", 2, (8.0, 7.25, 9.126),
           5.46, 9.16, 0.26, 0.035, segments=10)

    # ------------------------------------------------------------------
    # speaker: steel surround, recessed perforated grille, centre brace
    # ------------------------------------------------------------------
    m.ring("Speaker surround", "steel", 2, (8.0, 6.35, 9.180),
           5.02, 3.72, 0.28, 0.22, thickness_outer=0.070, segments=10)
    m.ring("Speaker recess", "dark", 2, (8.0, 6.35, 9.182),
           4.84, 3.54, 0.24, 0.12, segments=10)
    m.perforated_plate("Speaker grille", (8.0, 6.35), 4.50, 3.14,
                       9.196, 9.135, 0.078, 14, 9,
                       frame_material="steel", hole_material="dark", bulge=0.030,
                       segments=12)
    m.ring("Speaker frame", "steel", 2, (8.0, 6.35, 9.200),
           4.74, 3.38, 0.22, 0.10, segments=10)
    m.prism("Speaker brace", "steel", 2, (8.0, 6.35, 9.215),
            0.18, 3.22, 0.085, 0.045, bevel=0.008, segments=6, cap_back=False)
    for x in (5.62, 10.38):
        for y in (4.82, 7.88):
            m.screw("Speaker screw", (x, y, 9.192), (0, 0, 1), 0.105, 0.065,
                    material="steel", slot_angle=18 + (x + y) * 13)

    # ------------------------------------------------------------------
    # amber lamp: rubber seal, knurled brass bezel, glass, guard
    # ------------------------------------------------------------------
    m.lathe("Lamp seal", "rubber", (8.0, 10.25, 9.128), (0, 0, 1),
            [(1.52, 0.0), (1.50, 0.012), (1.34, 0.014), (1.32, 0.0)], 64)
    m.lathe("Lamp bezel", "brass", (8.0, 10.25, 9.140), (0, 0, 1),
            [(1.32, 0.0), (1.39, 0.030), (1.39, 0.095), (1.30, 0.135),
             (1.18, 0.170), (1.08, 0.210), (1.02, 0.250), (1.00, 0.290)],
            64)
    m.knurled("Bezel knurl", "brass", (8.0, 10.25, 9.208), (0, 0, 1),
              1.395, 0.075, flutes=56, depth=0.026, caps=False)
    m.lathe("Bezel lip", "steel", (8.0, 10.25, 9.430), (0, 0, 1),
            [(1.02, 0.0), (1.00, 0.018), (0.985, 0.035)], 64)
    m.lathe("Lamp lens", "lens", (8.0, 10.25, 9.435), (0, 0, 1),
            [(1.00, 0.0), (0.995, 0.018), (0.965, 0.040), (0.895, 0.068),
             (0.780, 0.096), (0.610, 0.122), (0.360, 0.140), (0.010, 0.148)],
            64, radial_uv=True)
    # three horizontal guard bars following the glass curve
    for y in (9.52, 10.25, 10.98):
        path = []
        for k in range(19):
            x = 6.94 + (9.06 - 6.94) * k / 18
            q = max(0.0, 1.0 - ((x - 8.0) / 1.08) ** 2)
            z = 9.430 + 0.165 * math.sqrt(q)
            path.append((x, y, z))
        m.tube("Lamp guard", "steel", path, 0.055, sides=8, cap=True)
        for x in (6.94, 9.06):
            m.lathe("Guard lug", "brass", (x, y, 9.430), (0, 0, 1),
                    [(0.095, 0.0), (0.095, 0.045), (0.070, 0.055)], 16,
                    cap_top=True)
    for k in range(4):
        a = math.radians(45 + k * 90)
        m.screw("Bezel screw", (8.0 + 1.20 * math.cos(a), 10.25 + 1.20 * math.sin(a), 9.428),
                (0, 0, 1), 0.085, 0.050, material="brass", slot_angle=20 + k * 31)

    # ------------------------------------------------------------------
    # warning stripe, nameplate, LED window, faceplate fasteners
    # ------------------------------------------------------------------
    m.prism("Caution plate", "dark", 2, (8.0, 8.56, 9.145),
            3.02, 0.42, 0.10, 0.025, bevel=0.008, segments=6, cap_back=False)
    m.label("Caution stripe", (8.0, 8.56, 9.170), (0, 0, 1),
            2.92, 0.36, lambda u, v: ATLAS("hazard", u, v))

    m.prism("Nameplate frame", "brass", 2, (8.0, 3.72, 9.148),
            5.10, 1.20, 0.16, 0.075, bevel=0.022, segments=10, cap_back=False)
    m.prism("Nameplate recess", "dark", 2, (8.0, 3.72, 9.190),
            4.88, 0.98, 0.12, 0.020, bevel=0.004, segments=10, cap_back=False)
    m.label("Nameplate", (8.0, 3.72, 9.214), (0, 0, 1),
            4.66, 0.88, lambda u, v: ATLAS("stencil", u, v))
    for x in (5.60, 10.40):
        for y in (3.26, 4.18):
            m.screw("Nameplate rivet", (x, y, 9.190), (0, 0, 1), 0.065, 0.038,
                    material="brass", slot_angle=12)

    m.prism("LED window", "dark", 2, (6.38, 2.87, 9.135),
            1.26, 0.48, 0.12, 0.030, bevel=0.008, segments=8, cap_back=False)
    m.label("LED labels", (6.38, 2.87, 9.160), (0, 0, 1),
            1.16, 0.42, lambda u, v: ATLAS("led_labels", u, v))
    for x, name in ((6.12, "led_green"), (6.52, "led_red")):
        m.led("LED " + name, (x, 2.76, 9.166), (0, 0, 1), 0.062, led_uv(name))
    m.prism("Serial plate", "brass", 2, (9.95, 2.88, 9.130),
            1.02, 0.34, 0.06, 0.018, bevel=0.005, segments=6, cap_back=False)
    m.label("Serial", (9.95, 2.88, 9.152), (0, 0, 1),
            0.94, 0.28, lambda u, v: ATLAS("serial", u, v))
    m.prism("Modification badge frame", "steel_dark", 2, (8.22, 2.88, 9.130),
            1.18, 0.46, 0.10, 0.045, bevel=0.009, segments=6, cap_back=False)
    m.label("Modification badge", (8.22, 2.88, 9.158), (0, 0, 1),
            1.06, 0.36, lambda u, v: ATLAS("mod_badge", u, v))

    for x in (5.43, 10.57):
        for y in (2.83, 11.67):
            m.screw("Faceplate screw", (x, y, 9.128), (0, 0, 1), 0.115, 0.070,
                    material="steel", slot_angle=15 + (x * 7 + y * 11) % 60)

    # ------------------------------------------------------------------
    # top deck, tuning knob and telescopic antenna
    # ------------------------------------------------------------------
    m.prism("Top deck", "shell", 1, (8.0, 12.38, 7.50),
            6.00, 2.60, 0.28, 0.20, bevel=0.035, segments=10)
    m.prism("Top plate", "steel", 1, (8.0, 12.505, 7.50),
            5.30, 2.10, 0.22, 0.045, bevel=0.012, segments=10, cap_back=False)
    m.prism("Top inset", "shell_dark", 1, (8.0, 12.535, 7.50),
            4.92, 1.82, 0.18, 0.018, bevel=0.004, segments=10, cap_back=False)
    m.ring("Deck gasket", "dark", 1, (8.0, 12.505, 7.50),
           5.38, 2.16, 0.22, 0.055, segments=10)
    m.label("Deck dial label", (8.22, 12.546, 7.50), (0, 1, 0),
            1.26, 0.42, lambda u, v: ATLAS("dial", u, v), up=(0, 0, -1))

    # knob
    m.lathe("Knob mount", "dark", (6.30, 12.545, 7.50), (0, 1, 0),
            [(1.20, 0.0), (1.20, 0.050), (1.10, 0.075)], 48)
    m.lathe("Knob skirt", "shell", (6.30, 12.600, 7.50), (0, 1, 0),
            [(0.98, 0.0), (1.02, 0.035), (0.98, 0.075)], 48)
    m.lathe("Knob body", "shell", (6.30, 12.665, 7.50), (0, 1, 0),
            [(0.79, 0.0), (0.81, 0.045), (0.79, 0.235)], 48)
    m.knurled("Knob grip", "rubber", (6.30, 12.950, 7.50), (0, 1, 0),
              0.815, 0.235, flutes=48, depth=0.045, caps=False)
    m.lathe("Knob shoulder", "steel", (6.30, 13.060, 7.50), (0, 1, 0),
            [(0.70, 0.0), (0.64, 0.095), (0.58, 0.130)], 48)
    m.lathe("Knob cap", "steel", (6.30, 13.190, 7.50), (0, 1, 0),
            [(0.53, 0.0), (0.53, 0.045), (0.46, 0.060)], 48, cap_top=True)
    # pointer: a small raised line from the knob centre to its edge
    m.box("Knob pointer", "steel", (6.30 + 0.24, 13.252, 7.50),
          (0.23, 0.006, 0.026))

    # 36 dial ticks, every sixth one longer
    for k in range(36):
        a = TAU * k / 36
        length = 0.16 if k % 6 == 0 else 0.085
        radial = np.array([math.cos(a), 0.0, math.sin(a)])
        tangent = np.array([-math.sin(a), 0.0, math.cos(a)])
        center = np.array([6.30, 12.558, 7.50]) + radial * (1.24 + length * .5)
        m.box("Dial tick", "steel", center, (length * .5, 0.008, 0.018),
              (radial, tangent, np.array([0.0, 1.0, 0.0])))

    # antenna
    m.lathe("Antenna boot", "rubber", (9.65, 12.535, 7.50), (0, 1, 0),
            [(0.68, 0.0), (0.72, 0.045), (0.64, 0.105), (0.70, 0.170),
             (0.62, 0.235), (0.65, 0.300), (0.58, 0.345)], 48)
    m.lathe("Antenna collar", "brass", (9.65, 12.880, 7.50), (0, 1, 0),
            [(0.52, 0.0), (0.55, 0.040), (0.52, 0.140), (0.48, 0.190)], 48)
    m.lathe("Antenna section one", "steel", (9.65, 13.070, 7.50), (0, 1, 0),
            [(0.32, 0.0), (0.315, 0.070), (0.300, 0.960)], 40)
    m.lathe("Antenna ferrule one", "brass", (9.65, 14.030, 7.50), (0, 1, 0),
            [(0.380, 0.0), (0.380, 0.110), (0.340, 0.125)], 40)
    m.lathe("Antenna section two", "steel", (9.65, 14.155, 7.50), (0, 1, 0),
            [(0.245, 0.0), (0.235, 0.060), (0.220, 0.820)], 36)
    m.lathe("Antenna ferrule two", "brass", (9.65, 14.975, 7.50), (0, 1, 0),
            [(0.305, 0.0), (0.305, 0.095), (0.270, 0.110)], 36)
    m.lathe("Antenna section three", "steel", (9.65, 15.085, 7.50), (0, 1, 0),
            [(0.185, 0.0), (0.175, 0.060), (0.120, 0.550)], 32)
    m.lathe("Antenna tip", "rubber", (9.65, 15.635, 7.50), (0, 1, 0),
            [(0.130, 0.0), (0.130, 0.045), (0.095, 0.085), (0.010, 0.110)],
            32, cap_top=True)

    # ------------------------------------------------------------------
    # rubber overmould, grips, thumb wheel and power slide
    # ------------------------------------------------------------------
    for side, x in (("L", 4.82), ("R", 11.18)):
        m.rounded_box(f"Bottom bumper {side}", "rubber", (x, 2.54, 7.45),
                      (0.18, 0.42, 1.35), 0.12, res=14)
        m.rounded_box(f"Top bumper {side}", "rubber", (x, 11.78, 7.45),
                      (0.18, 0.40, 1.35), 0.12, res=14)
        for y in (3.35, 4.15, 4.95, 5.75):
            m.rounded_box("Grip rib", "rubber", (x, y, 7.50),
                          (0.16, 0.095, 1.02), 0.075, res=10)

    m.prism("Thumb recess", "dark", 0, (4.835, 7.15, 7.60),
            1.20, 1.90, 0.18, 0.090, bevel=0.018, segments=8, cap_back=False)
    m.knurled("Thumb wheel", "rubber", (4.635, 7.15, 7.60), (1, 0, 0),
              0.620, 0.300, flutes=44, depth=0.045, caps=True)
    m.lathe("Thumb hub", "steel", (4.485, 7.15, 7.60), (1, 0, 0),
            [(0.22, 0.0), (0.22, 0.035), (0.18, 0.045)], 24, cap_top=True)
    m.box("Thumb pointer", "steel", (4.478, 7.60, 7.60),
          (0.006, 0.022, 0.10))

    m.prism("Power recess", "dark", 0, (11.165, 7.20, 7.50),
            1.20, 1.80, 0.18, 0.090, bevel=0.018, segments=8, cap_back=False)
    m.rounded_box("Power slider", "rubber", (11.255, 7.55, 7.50),
                  (0.105, 0.32, 0.42), 0.06, res=10)
    for y in (7.38, 7.55, 7.72):
        m.box("Slider ridge", "rubber", (11.345, y, 7.50),
              (0.022, 0.022, 0.30))
    m.box("Slider notch", "steel", (11.352, 6.98, 7.50),
          (0.010, 0.020, 0.26))

    # ------------------------------------------------------------------
    # modified: bolt-on passive scanner module, cable gland and stub aerial
    # ------------------------------------------------------------------
    # The module is a separate grey casting clamped to the right side; it is
    # what turns the P-01 into the inventory-operated P-01M.
    m.prism("Passive module gasket", "dark", 0, (11.258, 9.62, 7.50),
            2.36, 2.64, 0.20, 0.125, bevel=0.020, segments=10, cap_back=False)
    m.rounded_box("Passive module housing", "shell_dark",
                  (11.455, 9.62, 7.50), (0.275, 1.20, 1.15), 0.12, res=20)
    m.prism("Passive module outer plate", "shell", 0, (11.735, 9.62, 7.50),
            1.92, 2.14, 0.115, 0.075, bevel=0.018, segments=10, cap_back=False)
    m.ring("Passive module rim", "steel", 0, (11.779, 9.62, 7.50),
           2.08, 2.30, 0.12, 0.055, thickness_outer=0.028, segments=10)
    for y in (8.48, 10.70):
        m.box("Passive module strap", "steel_dark", (11.455, y, 7.50),
              (0.335, 0.046, 1.23))
        m.box("Passive strap ridge", "steel", (11.455, y, 7.50),
              (0.340, 0.020, 1.19))
    for x in (8.48, 10.76):
        for z in (6.72, 8.28):
            m.screw("Passive module screw", (11.800, x, z), (1, 0, 0),
                    0.063, 0.040, material="steel", slot_angle=14 + x * 9 + z * 7)
    m.led("Passive status lamp", (11.800, 9.98, 7.74), (1, 0, 0), 0.082,
          led_uv("led_green"))
    m.lathe("Passive lamp bezel", "brass", (11.790, 9.98, 7.74), (1, 0, 0),
            [(0.112, 0.0), (0.112, 0.012), (0.092, 0.024)], 20)
    # The side face reads left-to-right from the player's right, so the
    # standard label basis is correct here (unlike the old top placement).
    m.label("Passive module label", (11.784, 9.10, 7.50), (1, 0, 0),
            1.40, 0.50, lambda u, v: ATLAS("mod_label", u, v))

    # short flexible aerial on the module, clear of the rubber top bumper
    m.lathe("Passive aerial boot", "rubber", (11.455, 10.805, 7.50), (0, 1, 0),
            [(0.23, 0.0), (0.25, 0.040), (0.22, 0.100), (0.18, 0.150), (0.16, 0.210)],
            28)
    m.lathe("Passive aerial ferrule", "brass", (11.455, 11.005, 7.50), (0, 1, 0),
            [(0.155, 0.0), (0.165, 0.025), (0.150, 0.085), (0.128, 0.110)], 24)
    aerial_path = catmull_rom([
        (11.455, 11.100, 7.50), (11.470, 11.540, 7.50),
        (11.520, 12.020, 7.45), (11.560, 12.520, 7.38),
        (11.565, 13.000, 7.30),
    ], samples=4)
    m.tube("Passive aerial mast", "steel", aerial_path, 0.070, sides=10, cap=True)
    m.lathe("Passive aerial tip", "rubber", (11.565, 13.000, 7.30), (0, 1, 0),
            [(0.095, 0.0), (0.100, 0.030), (0.080, 0.075), (0.010, 0.105)],
            20, cap_top=True)

    # cable gland under the module, with a short lead entering the shell
    m.lathe("Passive cable gland", "brass", (11.455, 8.405, 7.50), (0, -1, 0),
            [(0.165, 0.0), (0.165, 0.035), (0.130, 0.075), (0.105, 0.100)], 24)
    cable = catmull_rom([
        (11.455, 8.300, 7.50), (11.410, 8.080, 7.58),
        (11.300, 7.900, 7.62), (11.190, 7.800, 7.50),
    ], samples=4)
    m.tube("Passive module lead", "rubber", cable, 0.055, sides=8, cap=True)
    m.rounded_box("Cable clamp", "steel_dark", (11.180, 7.800, 7.50),
                  (0.070, 0.115, 0.190), 0.045, res=8)
    m.screw("Cable clamp screw", (11.260, 7.800, 7.50), (1, 0, 0),
            0.045, 0.026, material="steel", slot_angle=36)

    # ------------------------------------------------------------------
    # back: service cover, battery hatch, belt clip, sticker, vents
    # ------------------------------------------------------------------
    m.prism("Rear cover", "shell_dark", 2, (8.0, 7.10, 5.950),
            5.40, 8.70, 0.28, -0.100, bevel=0.030, segments=10, cap_back=False)
    m.ring("Rear seam", "dark", 2, (8.0, 7.10, 5.895),
           5.50, 8.80, 0.30, 0.10, segments=10)
    m.prism("Battery hatch", "shell_dark", 2, (8.0, 4.25, 5.890),
            5.20, 3.80, 0.24, -0.070, bevel=0.022, segments=10, cap_back=False)
    m.ring("Battery gasket", "dark", 2, (8.0, 4.25, 5.850),
           5.32, 3.92, 0.26, 0.10, segments=10)
    m.prism("Battery latch", "steel", 2, (8.0, 2.46, 5.860),
            1.62, 0.34, 0.08, -0.045, bevel=0.010, segments=6, cap_back=False)
    for x in (7.35, 7.65, 7.95, 8.25, 8.55):
        m.box("Latch ridge", "steel", (x, 2.46, 5.835),
              (0.018, 0.13, 0.012))

    m.prism("Clip mount", "steel_dark", 2, (8.0, 10.78, 5.800),
            1.82, 0.82, 0.11, -0.080, bevel=0.014, segments=8)
    clip_path = catmull_rom([
        (8.0, 10.46, 5.800), (8.0, 10.22, 5.700), (8.0, 9.75, 5.560),
        (8.0, 8.55, 5.470), (8.0, 6.85, 5.465), (8.0, 5.72, 5.560),
        (8.0, 5.35, 5.740), (8.0, 5.18, 5.900),
    ], samples=5)
    m.ribbon("Belt clip", "steel_dark", clip_path, 0.68, 0.055)
    clip_rib = [p - np.array([0.0, 0.0, 0.035]) for p in clip_path]
    m.ribbon("Clip rib", "steel_dark", clip_rib, 0.08, 0.014)
    for side in (-0.34, 0.34):
        edge = [p + np.array([side, 0.0, 0.0]) for p in clip_path]
        m.tube("Clip edge", "steel_dark", edge, 0.020, sides=6, cap=True)
    m.tube("Clip roll", "steel_dark",
           [(7.62, 10.46, 5.80), (8.38, 10.46, 5.80)], 0.045, sides=8, cap=True)
    m.rounded_box("Clip end", "steel_dark", (8.0, 5.18, 5.900),
                  (0.34, 0.035, 0.045), 0.025, res=8)
    m.rounded_box("Clip mouth", "steel_dark", (8.0, 5.12, 5.950),
                  (0.40, 0.028, 0.050), 0.020, res=8)
    for x in (7.72, 8.28):
        m.screw("Clip rivet", (x, 10.78, 5.775), (0, 0, -1), 0.065, 0.038,
                material="steel", slot_angle=30)

    m.label("Service sticker", (6.50, 7.20, 5.892), (0, 0, -1),
            2.00, 0.62, lambda u, v: ATLAS("service_label", u, v))
    for y in (8.20, 8.55, 8.90):
        m.prism("Vent slot", "dark", 2, (9.90, y, 5.892),
                1.42, 0.14, 0.06, -0.020, bevel=0.005, segments=4, cap_back=False)
    for x in (5.35, 10.65):
        for y in (2.75, 11.35):
            m.screw("Rear cover screw", (x, y, 5.892), (0, 0, -1),
                    0.110, 0.068, material="steel",
                    slot_angle=18 + (x * 5 + y * 7) % 55)

    # small rear serial plate
    m.prism("Rear serial plate", "brass", 2, (9.30, 9.85, 5.892),
            1.55, 0.58, 0.08, -0.018, bevel=0.005, segments=6, cap_back=False)
    m.label("Rear serial", (9.30, 9.85, 5.878), (0, 0, -1),
            1.46, 0.50, lambda u, v: ATLAS("serial", u, v))

    # ------------------------------------------------------------------
    # bottom
    # ------------------------------------------------------------------
    m.prism("Bottom pad", "rubber", 1, (8.0, 2.155, 7.50),
            5.80, 2.40, 0.30, 0.120, bevel=0.030, segments=10, cap_back=False)
    for x in (6.00, 10.00):
        m.rounded_box("Rubber foot", "rubber", (x, 2.075, 7.50),
                      (0.66, 0.105, 0.80), 0.08, res=10)
    m.lathe("Tripod socket", "brass", (8.0, 2.095, 7.50), (0, -1, 0),
            [(0.30, 0.0), (0.30, 0.025), (0.25, 0.040), (0.18, 0.045)], 24)
    m.disk("Tripod hole", "dark", (8.0, 2.045, 7.50), (0, -1, 0), 0.155, 24)

    return m


def main():
    textures.build_all()
    m = build()
    m.cull_inside(body_sdf)
    print("raw stats:", json.dumps(m.stats(), ensure_ascii=False))
    m.finalize_colors()
    OUT.mkdir(parents=True, exist_ok=True)
    obj = OUT / f"{MODEL_ID}.obj"
    mtl = OUT / f"{MODEL_ID}.mtl"
    model = OUT / f"{MODEL_ID}.json"
    m.export(obj, mtl, model, MATERIALS, DISPLAY, MODEL_ID)

    # Contact variant: same mesh, a second MTL where only the lens material is
    # fullbright (Ka 1 1 1).  Forge's OBJ loader packs that into the vertex
    # lightmap, so the amber lens glows without a second copy of the geometry.
    contact_mtl = OUT / f"{MODEL_ID}_contact.mtl"
    blocks = mtl.read_text(encoding="utf-8").split("\n\n")
    for index, block in enumerate(blocks):
        if block.startswith("newmtl lens"):
            blocks[index] = block.replace("Ka 0 0 0", "Ka 1 1 1")
    contact_mtl.write_text("\n\n".join(blocks), encoding="utf-8")
    contact_json = OUT / f"{MODEL_ID}_contact.json"
    contact_data = json.loads(model.read_text(encoding="utf-8"))
    contact_data["mtl_override"] = f"examplemod:models/item/{MODEL_ID}_contact.mtl"
    contact_json.write_text(json.dumps(contact_data, ensure_ascii=False, indent=2) + "\n",
                            encoding="utf-8")

    stats = m.stats()
    (OUT / "build_report.json").write_text(
        json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("faces:", stats["faces"], "triangles:", stats["triangles"])
    print("bounds:", stats["bounds_min"], stats["bounds_max"])
    print("wrote:", obj, "+", contact_mtl.name, contact_json.name)


if __name__ == "__main__":
    main()

