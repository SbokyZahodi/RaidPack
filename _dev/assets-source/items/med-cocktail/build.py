"""Build a grounded, realistic field-medical syringe model for Med Cocktail.

Run from the project root:
    py -3 _dev/assets-source/items/med-cocktail/build.py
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
MODEL_ID = "med_cocktail"

MATERIALS = {
    "shell": "examplemod:item/med_cocktail/shell",
    "shell_dark": "examplemod:item/med_cocktail/shell",
    "rubber": "examplemod:item/med_cocktail/rubber",
    "steel": "examplemod:item/med_cocktail/metal",
    "plunger_plastic": "examplemod:item/med_cocktail/shell",
    "dark": "examplemod:item/med_cocktail/rubber",
    "fluid": "examplemod:item/med_cocktail/fluid",
    "details": "examplemod:item/med_cocktail/details",
}

DISPLAY = {
    "gui": {"rotation": [12, -10, 40], "translation": [0, 0, 0], "scale": [0.95, 0.95, 0.95]},
    "ground": {"translation": [0, 2, 0], "scale": [0.48, 0.48, 0.48]},
    "fixed": {"rotation": [0, 0, 40], "scale": [0.78, 0.78, 0.78]},
    "thirdperson_righthand": {"rotation": [60, 0, 0], "translation": [0, 3, 1], "scale": [0.46, 0.46, 0.46]},
    "thirdperson_lefthand": {"rotation": [60, 0, 0], "translation": [0, 3, 1], "scale": [0.46, 0.46, 0.46]},
    "firstperson_righthand": {"rotation": [0, 0, 8], "translation": [0, 1, 0], "scale": [0.55, 0.55, 0.55]},
    "firstperson_lefthand": {"rotation": [0, 180, -8], "translation": [0, 1, 0], "scale": [0.55, 0.55, 0.55]},
}

X_AXIS = (1.0, 0.0, 0.0)


def pt(x, y=8.0, z=8.0):
    return np.array([x, y, z], dtype=np.float64)


def add_bevel_needle(m: Mesh):
    """Thin surgical needle with tip at (0.10, 8.0, 8.0) and clean bevel cut."""
    r = 0.082
    segs = 16
    x_back = 3.45
    x_bevel_end = 0.42

    m.lathe_section("Needle shaft", "steel", pt(0.0), X_AXIS,
                    [(r, x_bevel_end), (r, x_back)], segments=segs)

    ring_back, ring_front, n_back, n_front = [], [], [], []
    for j in range(segs):
        a = TAU * j / segs
        cy, cz = math.cos(a), math.sin(a)
        n_rad = norm(np.array([0.0, cy, cz]))
        ring_back.append(np.array([x_bevel_end, 8.0 + r * cy, 8.0 + r * cz]))
        n_back.append(n_rad)
        t = 0.5 * (1.0 + cy)
        xf = 0.10 + (x_bevel_end - 0.10) * (t ** 0.85)
        rf = r * (0.18 + 0.82 * t) if t > 0.05 else 0.012
        ring_front.append(np.array([xf, 8.0 + rf * cy * 0.65 - (1.0 - t) * 0.004, 8.0 + rf * cz * 0.72]))
        n_front.append(norm(np.array([-0.35, cy, cz])))

    for j in range(segs):
        k = (j + 1) % segs
        quad = [ring_front[j], ring_front[k], ring_back[k], ring_back[j]]
        qn = [n_front[j], n_front[k], n_back[k], n_back[j]]
        if np.dot(np.cross(quad[1] - quad[0], quad[2] - quad[0]), np.mean(qn, axis=0)) < 0:
            quad, qn = quad[::-1], qn[::-1]
        m.add_face("Needle bevel outer", "steel", quad, qn)

    bevel_c = np.mean(ring_front, axis=0)
    bevel_n = norm(np.array([-0.35, 0.92, 0.0]))
    for j in range(segs):
        k = (j + 1) % segs
        tri = [bevel_c, ring_front[j], ring_front[k]]
        if np.dot(np.cross(tri[1] - tri[0], tri[2] - tri[0]), bevel_n) < 0:
            tri = [bevel_c, ring_front[k], ring_front[j]]
        m.add_face("Needle bevel face", "steel", tri, [bevel_n] * 3)
    m.disk("Needle bore", "dark", np.array([0.26, 8.022, 8.0]), bevel_n, 0.025, segments=8)


def add_needle_hub(m: Mesh):
    """Simple, realistic stepped needle hub & plastic cone (3.44 .. 4.90)."""
    # Small stainless sleeve gripping the needle
    m.lathe_multi("Needle sleeve", "steel", pt(0.0), X_AXIS, [
        [(0.09, 3.44), (0.17, 3.50)],
        [(0.17, 3.50), (0.17, 3.70)],
    ], segments=20, cap_bottom=True)

    # Smooth tapered polymer hub with a single grip collar
    m.lathe_multi("Plastic hub", "shell_dark", pt(0.0), X_AXIS, [
        [(0.17, 3.70), (0.28, 3.76)],
        [(0.28, 3.76), (0.38, 4.32)],
        [(0.38, 4.32), (0.50, 4.38)],
        [(0.50, 4.38), (0.50, 4.78)],
        [(0.50, 4.78), (0.44, 4.90)],
    ], segments=28)

    # Subtle longitudinal grip ribs around the hub collar
    for j in range(6):
        a = TAU * j / 6.0
        cy, cz = math.cos(a), math.sin(a)
        basis = (
            np.array([1.0, 0.0, 0.0]),
            np.array([0.0, cy, cz]),
            np.array([0.0, -cz, cy]),
        )
        m.box("Hub rib", "shell_dark", pt(4.58, 8.0 + 0.50 * cy, 8.0 + 0.50 * cz),
              (0.16, 0.035, 0.035), basis=basis)


def add_cylinder_arc(m: Mesh, part: str, material: str, x0: float, x1: float,
                     r_in: float, r_out: float, a_start: float, a_end: float, segs: int = 12):
    """Smooth cylindrical arc wall between angles a_start..a_end (radians from +Y toward +Z)."""
    angles = [a_start + (a_end - a_start) * (i / segs) for i in range(segs + 1)]

    def ring(r, x):
        return [np.array([x, 8.0 + r * math.cos(a), 8.0 + r * math.sin(a)]) for a in angles]

    ro0, ro1 = ring(r_out, x0), ring(r_out, x1)
    ri0, ri1 = ring(r_in, x0), ring(r_in, x1)
    n_rad = [norm(np.array([0.0, math.cos(a), math.sin(a)])) for a in angles]

    for i in range(segs):
        # Outer curved surface
        q = [ro0[i], ro0[i + 1], ro1[i + 1], ro1[i]]
        n = [n_rad[i], n_rad[i + 1], n_rad[i + 1], n_rad[i]]
        if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), np.mean(n, axis=0)) < 0:
            q, n = q[::-1], n[::-1]
        m.add_face(part, material, q, n)
        # Inner curved surface
        q = [ri0[i], ri1[i], ri1[i + 1], ri0[i + 1]]
        n = [-n_rad[i], -n_rad[i], -n_rad[i + 1], -n_rad[i + 1]]
        if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), np.mean(n, axis=0)) < 0:
            q, n = q[::-1], n[::-1]
        m.add_face(part, material, q, n)

    # Two side window edges (flat cut edges along X)
    for idx, sign in ((0, -1.0), (-1, 1.0)):
        a = angles[idx]
        t_n = norm(np.array([0.0, -sign * math.sin(a), sign * math.cos(a)]))
        q = [ri0[idx], ro0[idx], ro1[idx], ri1[idx]]
        if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), t_n) < 0:
            q = q[::-1]
        m.add_face(part, material, q, [t_n] * 4)


def add_curved_label(m: Mesh, part: str, material: str, x0: float, x1: float,
                     r: float, a_start: float, a_end: float, uv_rect, segs: int = 12):
    """Paper label wrapped smoothly around a cylindrical arc."""
    u0, v0, u1, v1 = uv_rect
    t0, t1 = 1.0 - v1, 1.0 - v0
    angles = [a_start + (a_end - a_start) * (i / segs) for i in range(segs + 1)]
    # When looking from +Z (a ~ +pi/2), +X is right, +Y is up -> u increases along +X, v along +Y (decreasing a from pi to 0)
    for i in range(segs):
        a0, a1 = angles[i], angles[i + 1]
        # Map angle fraction to vertical V of label
        f0 = i / segs
        f1 = (i + 1) / segs
        # If a goes from top (+Y, a smaller) to bottom (-Y, a larger), v_img goes top->bottom, so t_obj goes t1->t0
        va = t1 + (t0 - t1) * f0
        vb = t1 + (t0 - t1) * f1
        p00 = np.array([x0, 8.0 + r * math.cos(a0), 8.0 + r * math.sin(a0)])
        p10 = np.array([x1, 8.0 + r * math.cos(a0), 8.0 + r * math.sin(a0)])
        p11 = np.array([x1, 8.0 + r * math.cos(a1), 8.0 + r * math.sin(a1)])
        p01 = np.array([x0, 8.0 + r * math.cos(a1), 8.0 + r * math.sin(a1)])
        n0 = norm(np.array([0.0, math.cos(a0), math.sin(a0)]))
        n1 = norm(np.array([0.0, math.cos(a1), math.sin(a1)]))
        # Check orientation of u along X:
        # For +Z side (sin > 0): +X is left->right when viewed from +Z -> u0 at x0, u1 at x1
        # For -Z side (sin < 0): +X is right->left when viewed from -Z -> u1 at x0, u0 at x1
        mid_sin = math.sin(0.5 * (a0 + a1))
        ux0, ux1 = (u0, u1) if mid_sin >= 0 else (u1, u0)
        q = [p00, p10, p11, p01]
        qn = [n0, n0, n1, n1]
        uvs = [np.array([ux0, va]), np.array([ux1, va]), np.array([ux1, vb]), np.array([ux0, vb])]
        if np.dot(np.cross(q[1] - q[0], q[2] - q[0]), np.mean(qn, axis=0)) < 0:
            q, qn, uvs = q[::-1], qn[::-1], uvs[::-1]
        m.add_face(part, material, q, qn, uvs)


def add_syringe_barrel(m: Mesh):
    """Smooth cylindrical field syringe barrel with viewing cutouts, paper label & finger flange."""
    r_out = 1.24
    r_in = 0.94

    # 1. Front barrel shoulder / nozzle transition (4.90 .. 5.75)
    m.lathe_multi("Barrel nose", "shell", pt(0.0), X_AXIS, [
        [(0.44, 4.90), (0.62, 4.98), (1.16, 5.22), (1.24, 5.36)],
        [(1.24, 5.36), (1.24, 5.75)],
    ], segments=36)

    # Front rubber piston stop / seal inside chamber (5.58 .. 5.71, liquid front is at 5.70)
    m.lathe_section("Front seal", "rubber", pt(0.0), X_AXIS,
                    [(0.20, 5.58), (0.93, 5.58), (0.93, 5.71), (0.20, 5.71)],
                    segments=28, cap_bottom=True, cap_top=True)

    # Front collar ring where window opens cleanly (5.65 .. 5.78)
    m.annular_ring("Window front collar", "shell", pt(0.0), X_AXIS, r_in, r_out, 5.65, 5.78, segments=36)

    # 2. Smooth upper and lower cylindrical arches framing wide side viewing windows (5.75 .. 9.05)
    # Angle from +Y: -44 deg to +44 deg on top, 136 deg to 224 deg on bottom
    half_arc = math.radians(44.0)
    add_cylinder_arc(m, "Barrel window top", "shell", 5.75, 9.05, r_in, r_out,
                     -half_arc, half_arc, segs=12)
    add_cylinder_arc(m, "Barrel window bottom", "shell", 5.75, 9.05, r_in, r_out,
                     math.pi - half_arc, math.pi + half_arc, segs=12)

    # Printed dosage scale conforming smoothly onto upper cylinder edge on both sides
    add_curved_label(m, "Dosage scale S", "details", 5.88, 8.88, r_out + 0.008,
                     math.radians(31.0), math.radians(43.5), textures.ATLAS_RECTS["scale"], segs=4)
    add_curved_label(m, "Dosage scale N", "details", 5.88, 8.88, r_out + 0.008,
                     math.radians(-31.0), math.radians(-43.5), textures.ATLAS_RECTS["scale"], segs=4)

    # 3. Solid rear barrel (9.02 .. 12.16) with hollow bore for the plunger rod
    m.annular_ring("Barrel rear", "shell", pt(0.0), X_AXIS, 0.54, r_out, 9.02, 12.16, segments=36)
    # Inner dark step at chamber end (9.02 .. 9.15)
    m.annular_ring("Chamber rear lip", "shell", pt(0.0), X_AXIS, 0.54, r_in, 9.02, 9.12, segments=32)

    # 4. Classic smooth oval syringe finger flange (12.15 .. 12.56) with central plunger bore
    m.annular_ring("Flange bore", "dark", pt(0.0), X_AXIS, 0.52, 0.78, 12.15, 12.57, segments=28)
    m.prism("Finger flange", "shell", 0, pt(12.15, 8.0, 8.0),
            4.05, 2.86, 1.15, 0.41, bevel=0.07, segments=10)


def add_plunger(m: Mesh):
    """Simple realistic syringe plunger: black rubber stopper, cross-ribbed plastic rod & flat thumb pad."""
    # Double-seal black rubber stopper inside glass chamber (8.20 .. 8.70)
    m.lathe_multi("Rubber piston", "rubber", pt(0.0), X_AXIS, [
        [(0.0, 8.20), (0.83, 8.20), (0.89, 8.24)],
        [(0.89, 8.24), (0.89, 8.37)],
        [(0.89, 8.37), (0.74, 8.42), (0.74, 8.49), (0.89, 8.54)],
        [(0.89, 8.54), (0.89, 8.66)],
        [(0.89, 8.66), (0.78, 8.70), (0.36, 8.70)],
    ], segments=32)

    # Simple 4-ribbed medical polymer plunger rod (8.70 .. 15.62)
    m.lathe_section("Plunger core", "plunger_plastic", pt(0.0), X_AXIS,
                    [(0.18, 8.70), (0.18, 15.62)], segments=16)
    m.prism("Plunger rib V", "plunger_plastic", 0, pt(8.72, 8.0, 8.0),
            0.84, 0.14, 0.02, 6.88, bevel=0.01, segments=2)
    m.prism("Plunger rib H", "plunger_plastic", 0, pt(8.72, 8.0, 8.0),
            0.14, 0.84, 0.02, 6.88, bevel=0.01, segments=2)

    # Simple flat circular thumb pad with gentle bevel (15.60 .. 16.00)
    m.lathe_multi("Thumb pad", "plunger_plastic", pt(0.0), X_AXIS, [
        [(0.34, 15.60), (1.06, 15.65), (1.14, 15.72)],
        [(1.14, 15.72), (1.14, 15.92)],
        [(1.14, 15.92), (1.06, 15.99), (0.98, 16.00)],
    ], segments=36, cap_top=True)


def add_dose(m: Mesh):
    """Compressing biomedical serum column inside barrel (5.70 .. 8.20)."""
    r = 0.88
    segs = 32
    x0, x1 = 5.70, 8.20
    for xa, xb, ra, rb in (
        (x0, x0 + 0.04, r * 0.90, r),
        (x0 + 0.04, x1 - 0.04, r, r),
        (x1 - 0.04, x1, r, r * 0.90),
    ):
        for j in range(segs):
            a0 = TAU * j / segs
            a1 = TAU * (j + 1) / segs
            p00 = np.array([xa, 8.0 + ra * math.cos(a0), 8.0 + ra * math.sin(a0)])
            p01 = np.array([xa, 8.0 + ra * math.cos(a1), 8.0 + ra * math.sin(a1)])
            p11 = np.array([xb, 8.0 + rb * math.cos(a1), 8.0 + rb * math.sin(a1)])
            p10 = np.array([xb, 8.0 + rb * math.cos(a0), 8.0 + rb * math.sin(a0)])
            n0 = norm(np.array([0.0, math.cos(a0), math.sin(a0)]))
            n1 = norm(np.array([0.0, math.cos(a1), math.sin(a1)]))
            v0 = (xa - x0) / (x1 - x0)
            v1 = (xb - x0) / (x1 - x0)
            u0, u1 = j / segs, (j + 1) / segs
            quad = [p00, p01, p11, p10]
            qn = [n0, n1, n1, n0]
            uvs = [np.array([u0, v0]), np.array([u1, v0]), np.array([u1, v1]), np.array([u0, v1])]
            if np.dot(np.cross(quad[1] - quad[0], quad[2] - quad[0]), np.mean(qn, axis=0)) < 0:
                quad, qn, uvs = quad[::-1], qn[::-1], uvs[::-1]
            m.add_face("Dose fluid", "fluid", quad, qn, uvs)
    m.disk("Dose cap front", "fluid", pt(x0), (-1.0, 0.0, 0.0), r * 0.90, segments=segs)
    m.disk("Dose cap rear", "fluid", pt(x1), (1.0, 0.0, 0.0), r * 0.90, segments=segs)


def write_obj_json(path: Path, model_rel: str, display: dict | None = None):
    data = {
        "loader": "forge:obj",
        "model": model_rel,
        "flip_v": True,
        "automatic_culling": False,
        "shade_quads": True,
        "render_type": "minecraft:cutout",
        "textures": {"particle": "examplemod:item/med_cocktail/shell"},
    }
    if display is not None:
        data["display"] = display
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def write_item_json(path: Path, display: dict):
    data = {
        "loader": "forge:separate_transforms",
        "gui_light": "front",
        "textures": {"particle": "examplemod:item/med_cocktail/shell"},
        "base": {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/medical/{MODEL_ID}_full.obj",
            "flip_v": True,
            "automatic_culling": False,
            "shade_quads": True,
            "render_type": "minecraft:cutout",
            "textures": {"particle": "examplemod:item/med_cocktail/shell"},
            "display": display,
        },
        "perspectives": {
            "gui": {
                "parent": "minecraft:item/generated",
                "textures": {"layer0": "examplemod:item/med_cocktail_icon"},
            }
        },
    }
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main():
    textures.build_all()
    OUT.mkdir(parents=True, exist_ok=True)

    body = Mesh()
    add_bevel_needle(body)
    add_needle_hub(body)
    add_syringe_barrel(body)

    plunger = Mesh()
    add_plunger(plunger)

    dose = Mesh()
    add_dose(dose)

    body.finalize_colors(samples=3, ao_radius=0.70, ao_strength=0.12)
    plunger.finalize_colors(samples=3, ao_radius=0.60, ao_strength=0.11)
    dose.finalize_colors(samples=2, ao_radius=0.50, ao_strength=0.07)

    full = Mesh()
    full.faces = body.faces + plunger.faces + dose.faces

    for name, mesh in (("body", body), ("plunger", plunger), ("dose", dose), ("full", full)):
        obj_p = OUT / f"{MODEL_ID}_{name}.obj"
        mtl_p = OUT / f"{MODEL_ID}_{name}.mtl"
        mesh.export_obj(obj_p, mtl_p, MATERIALS)
        write_obj_json(
            OUT / f"{MODEL_ID}_{name}.json",
            f"examplemod:models/item/medical/{MODEL_ID}_{name}.obj",
            DISPLAY if name == "full" else None,
        )
        s = mesh.stats()
        print(f"{name:8s}: {s['faces']:5d} faces ({s['triangles']:5d} tris), bounds {s['bounds_min']} .. {s['bounds_max']}")

    write_item_json(OUT / f"{MODEL_ID}.json", DISPLAY)


if __name__ == "__main__":
    main()
