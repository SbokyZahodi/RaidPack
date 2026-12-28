"""Rework Agroprom Thermal Arch-Anomaly — Concept B: Multi-Tiered Thermal Sinkhole (Термальный провал вниз).

Purely natural geological collapse into the flat Agroprom meadow (X[-5186..-5078], Z[2548..2648]):
  - ZERO artificial raised hills or ridges above the meadow horizon (strictly <= baseline meadow Y~70..71!).
  - Dramatic DOWNWARD multi-tiered karst collapse (6-9m below the flat meadow):
      * Flat grassy meadow rim (Y~70..71) with crumbling scorched-earth lip and exposed weathered spruce roots
      * Upper rocky collapse terrace (Y~66..67) exposing fractured grey stone & cobblestone strata
      * Deep scorched sinkhole floor (Y~61..63) across 3 interconnected sunken pits (SW, Center, NE)
      * 4 broad natural scree chutes descending smoothly from the meadow down to the terrace & pit floor
        so the entire sinkhole is 100% bidirectionally navigable (0 one-way drop traps!)
  - Organic S-curved winding fissure veins recessed cleanly into the deepest blackened obsidian pit floor
    with glowing 256x256 HD magma_block seams (zero protruding cubic stairs).
  - 100% STALKER_X256 HD geological palette (grass_block, coarse_dirt, gravel, stone, cobblestone,
    obsidian, magma_block, spruce_wood) — ZERO vanilla 16x16 blocks, ZERO podzol pedestals, ZERO moire.
  - Strict single-layer FramedBlocks + Laplace baseline guarantees 0.00m seamless meadow horizon.
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from collections import deque
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import (  # noqa: E402
    StudioWorkbench,
    WORLD_DEFAULT,
    commit_workbench,
    det_hash,
    make_collapsible_be,
    make_collapsible_state,
)
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from gpu_inspector import (  # noqa: E402
    GpuInspector,
    build_gpu_mesh,
    make_contact_sheet,
)
from map_verify import print_verify_summary  # noqa: E402
from scene_assets import AssetLibrary, PlanOverlay, framed_collapsible_y_span  # noqa: E402

BX0, BX1 = -5186, -5078
BZ0, BZ1 = 2548, 2648
BOUNDS = (BX0 - 2, BX1 + 2, 54, 94, BZ0 - 2, BZ1 + 2)
VERIFY_BBOX = (-5176, -5088, 56, 82, 2556, 2640)

CLEARABLE_PLANTS = frozenset({
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy",
    "minecraft:vine", "minecraft:brown_mushroom", "minecraft:red_mushroom",
    "minecraft:light",
})

PASS_NON_TERRAIN = frozenset({
    "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:dark_oak_leaves", "minecraft:spruce_wood", "minecraft:spruce_log",
    "minecraft:oak_log", "minecraft:birch_log", "minecraft:dark_oak_log",
    "minecraft:iron_bars", "minecraft:chain",
}) | CLEARABLE_PLANTS


def _is_non_terrain_block(n: str) -> bool:
    if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
        return True
    if any(tok in n for tok in ("_wall", "_fence", "_leaves", "_log", "_wood", "_bars")):
        return True
    return False


def _is_preserved_structure(n: str) -> bool:
    if n in CLEARABLE_PLANTS or n in AIR:
        return False
    if n.startswith("zcraft_decorations:"):
        return True
    return any(tok in n for tok in ("_wall", "_fence", "_leaves", "_log", "_wood", "_bars"))


def _smooth_noise(x: float, z: float, scale: float = 0.14, seed: int = 19) -> float:
    return (
        math.sin(x * scale + seed * 1.3) * math.cos(z * scale * 0.88 - seed * 0.7)
        + 0.55 * math.sin((x + z) * scale * 0.52 + seed * 1.7)
        + 0.35 * math.cos((x - z) * scale * 1.12 - seed * 2.1)
    ) / 1.90


def _exact_surface(ov: PlanOverlay, x: int, z: int) -> tuple[float, str, int]:
    for y in range(86, 54, -1):
        n = ov.name((x, y, z))
        if _is_non_terrain_block(n):
            continue
        if n == "framedblocks:framed_collapsible_block":
            _, y1 = framed_collapsible_y_span(ov.entity((x, y, z)), 0.5, 0.5)
            return y + y1, n, y
        return y + 1.0, n, y
    return 70.0, "minecraft:stone", 69


def _exact_corner_height(ov: PlanOverlay, vx: int, vz: int) -> float:
    vals = []
    for (cx, cz, fx, fz) in (
        (vx - 1, vz - 1, 0.98, 0.98),
        (vx, vz - 1, 0.02, 0.98),
        (vx, vz, 0.02, 0.02),
        (vx - 1, vz, 0.98, 0.02),
    ):
        for y in range(86, 54, -1):
            n = ov.name((cx, y, cz))
            if _is_non_terrain_block(n):
                continue
            if n == "framedblocks:framed_collapsible_block":
                _, y1 = framed_collapsible_y_span(ov.entity((cx, y, cz)), fx, fz)
                vals.append(y + y1)
            else:
                vals.append(y + 1.0)
            break
    return sum(vals) / len(vals) if vals else 70.0


def _dist_polyline(px: float, pz: float, pts: tuple[tuple[float, float], ...]) -> float:
    best = 999.0
    for i in range(len(pts) - 1):
        ax, az = pts[i]
        bx, bz = pts[i + 1]
        vx, vz = bx - ax, bz - az
        l2 = vx * vx + vz * vz
        t = 0.0 if l2 < 1e-6 else max(0.0, min(1.0, ((px - ax) * vx + (pz - az) * vz) / l2))
        d = math.hypot(px - (ax + t * vx), pz - (az + t * vz))
        if d < best:
            best = d
    return best


def _smoothstep(edge0: float, edge1: float, x: float) -> float:
    t = max(0.0, min(1.0, (x - edge0) / max(1e-6, edge1 - edge0)))
    return t * t * (3.0 - 2.0 * t)


def _sinkhole_field(x: float, z: float) -> dict[str, float]:
    """Purely DOWNWARD multi-tiered karst sinkhole collapse field (delta_h <= 0.0 ALWAYS — ZERO hills!).

    Returns:
      delta_h: <= 0.0 depression relative to flat meadow baseline (~Y=70..71)
      seam:    [0..1] intensity of recessed glowing magma veins at the deepest pit floor
      tier:    0=meadow, 1=rim/upper terrace, 2=deep obsidian pit
      chute:   [0..1] scree chute mask (for gravel/cobble scree trails)
      scorch:  [0..1] outer scorched meadow halo
    """
    # Multi-scale organic rock fracture warp (breaks all circular symmetry!)
    wx = x + 3.2 * _smooth_noise(x, z, scale=0.075, seed=31) + 1.1 * _smooth_noise(x, z, scale=0.19, seed=107)
    wz = z + 3.2 * _smooth_noise(x, z, scale=0.075, seed=73) + 1.1 * _smooth_noise(x, z, scale=0.19, seed=149)

    # Three interconnected multi-tiered downward karst collapse pits (strictly downward, NO positive rim!):
    #   (cx, cz, outer_terrace_rad, inner_pit_rad, terrace_depth, total_pit_depth)
    # Smooth natural wall gradients (<= 0.65 block/cell) completely eliminate triangular "dragon teeth" spikes!
    pits = (
        (-5130.0, 2594.0, 22.0, 11.2, 3.2, 7.8),  # Center main sinkhole: meadow 71 -> wide rocky terrace 67.8 -> pit 63.2
        (-5149.0, 2614.0, 16.0, 7.8,  2.9, 6.5),  # SW sinkhole
        (-5109.0, 2576.0, 15.8, 7.8,  2.8, 6.4),  # NE sinkhole
    )

    # S-curved deep fissure channel linking all three sunken pits + acute lateral fractures
    main_s_curve = (
        (-5151.0, 2616.0),
        (-5146.0, 2610.0),
        (-5139.0, 2605.0),
        (-5135.0, 2598.0),
        (-5130.0, 2594.0),
        (-5123.0, 2590.0),
        (-5118.0, 2582.0),
        (-5109.0, 2576.0),
    )
    fork_se = ((-5130.0, 2594.0), (-5125.0, 2599.0), (-5122.0, 2602.0))
    fork_nw = ((-5134.0, 2595.0), (-5134.0, 2588.0), (-5130.0, 2584.0))
    fork_sw = ((-5149.0, 2614.0), (-5155.0, 2612.0))

    # 4 broad natural scree chutes gently ramping from flat meadow straight down to terrace & pit floor!
    chutes = (
        ((-5114.0, 2618.0), (-5122.0, 2606.0), (-5127.0, 2599.0)),  # SE main scree descent into center
        ((-5146.0, 2574.0), (-5138.0, 2583.0), (-5133.0, 2589.0)),  # NW scree descent into center
        ((-5163.0, 2628.0), (-5155.0, 2620.0), (-5150.0, 2615.0)),  # SW scree descent into SW pit
        ((-5095.0, 2562.0), (-5103.0, 2570.0), (-5108.0, 2575.0)),  # NE scree descent into NE pit
    )

    dep = 0.0
    scorch = 0.0
    for (cx, cz, r_out, r_in, d_ter, d_tot) in pits:
        d = math.hypot(wx - cx, wz - cz)
        # Step 1: Smooth upper collapse wall (7.2m horizontal span -> ~0.44 slope, ZERO dragon-teeth!)
        t_upper = 1.0 - _smoothstep(r_out - 7.2, r_out, d)
        # Step 2: Second rocky collapse drop from mid-terrace down to deep pit floor (6.8m span -> ~0.65 slope)
        t_lower = 1.0 - _smoothstep(r_in - 2.4, r_in + 4.4, d)
        pit_dep = d_ter * t_upper + (d_tot - d_ter) * t_lower
        dep = max(dep, pit_dep)
        if d < r_out + 7.5:
            scorch = max(scorch, 1.0 - _smoothstep(r_out - 1.5, r_out + 7.5, d))

    # Connecting collapsed canyon trench between the 3 sunken pits
    min_fissure_d = min(
        _dist_polyline(wx, wz, main_s_curve),
        _dist_polyline(wx, wz, fork_se),
        _dist_polyline(wx, wz, fork_nw),
        _dist_polyline(wx, wz, fork_sw),
    )
    if min_fissure_d < 9.0:
        t_ch = 1.0 - _smoothstep(2.4, 9.0, min_fissure_d)
        dep = max(dep, 5.9 * t_ch)
        scorch = max(scorch, 0.85 * t_ch)

    # Blend gentle linear ramp along the 4 scree chutes so walls flatten into walkable scree slopes!
    chute_val = 0.0
    for ch in chutes:
        cd = _dist_polyline(x, z, ch)
        if cd < 6.4:
            d_start = math.hypot(x - ch[0][0], z - ch[0][1])
            d_end = math.hypot(x - ch[-1][0], z - ch[-1][1])
            frac = d_start / max(1.0, d_start + d_end)
            ramp_dep = 7.0 * _smoothstep(0.05, 0.92, frac)
            w_ch = 1.0 - _smoothstep(2.6, 6.4, cd)
            dep = dep * (1.0 - w_ch) + ramp_dep * w_ch
            chute_val = max(chute_val, w_ch)
            scorch = max(scorch, 0.6 * w_ch * frac)

    # Gentle smooth volcanic channel dip along the deepest glowing fissure veins (no harsh 1-block cubic cut!)
    if min_fissure_d < 3.0 and dep >= 4.4:
        dep += 0.40 * (1.0 - _smoothstep(0.6, 3.0, min_fissure_d))

    # Subtle natural rock micro-roughness ONLY inside the collapse (strictly keeps delta_h <= 0!)
    rough = 0.16 * _smooth_noise(x, z, scale=0.22, seed=47) * min(1.0, dep / 2.4)
    delta_h = min(0.0, -dep + rough)

    # Glowing magma veins along the winding S-curve + slightly wider glowing hearts at the 3 pit centers
    seam = 0.0
    heart_boost = 0.0
    for (cx, cz, _, _, _, _) in pits:
        hd = math.hypot(wx - cx, wz - cz)
        if hd < 4.4:
            heart_boost = max(heart_boost, 1.0 - _smoothstep(1.2, 4.4, hd))
    vein_w = 2.25 + 1.15 * heart_boost
    if min_fissure_d < vein_w and dep >= 4.4:
        seam = max(0.0, 1.0 - (min_fissure_d / vein_w))
        pulse = _smooth_noise(x, z, scale=0.26, seed=99)
        seam *= max(0.0, min(1.0, 0.75 + 0.45 * pulse))

    return {
        "delta_h": delta_h,
        "dep": dep,
        "seam": seam,
        "chute": chute_val,
        "scorch": scorch,
    }


def _set_force(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props):
    wb.put((x, y, z), state(mat, **props), force=True)


def _put_coll_force(
    wb: StudioWorkbench,
    pos: tuple[int, int, int],
    mat: str,
    face: str,
    depths: tuple[int, int, int, int],
    *,
    camo_props: dict[str, str] | None = None,
):
    wb.put(
        pos,
        make_collapsible_state(face, rot_split=False),
        make_collapsible_be(*pos, mat, face, depths, props=camo_props),
        force=True,
    )
    wb.features["framed_blocks"] += 1


def _has_live_tree(ov: PlanOverlay, x: int, z: int) -> bool:
    for y in range(65, 96):
        n = ov.name((x, y, z))
        if any(k in n for k in ("oak_log", "birch_log", "spruce_log", "dark_oak_log", "_leaves")):
            return True
    return False


def _has_existing_pole(ov: PlanOverlay, x: int, z: int) -> bool:
    for y in range(68, 86):
        n = ov.name((x, y, z))
        if any(k in n for k in ("_wall", "_fence", "iron_bars")):
            return True
    return False


def _build_rim_stump_with_roots(
    wb: StudioWorkbench,
    cell_heights: dict[tuple[int, int], float],
    bx: int,
    bz: int,
    dir_x: int,
    dir_z: int,
    variant: int = 0,
):
    """Build a unique, low weathered charred stump strictly on the earthen rim with flush tapered roots."""
    if (bx, bz) not in cell_heights:
        return
    base_y = int(math.floor(cell_heights[(bx, bz)] - 0.15))

    # Grounded earthen base collar (coarse_dirt) directly below trunk
    _set_force(wb, bx, base_y - 2, bz, "coarse_dirt")
    _set_force(wb, bx, base_y - 1, bz, "coarse_dirt")

    if variant == 0:
        # Short shattered earthen stump (1 full block + asymmetric splintered crown)
        _set_force(wb, bx, base_y, bz, "spruce_wood", axis="y")
        _put_coll_force(wb, (bx, base_y + 1, bz), "spruce_wood", "up", (11, 3, 2, 7), camo_props={"axis": "y"})
        roots = [(dir_x, dir_z, (6, 5, 1, 2)), (-dir_z, dir_x, (4, 3, 1, 2))]
    elif variant == 1:
        # Slightly taller gnarled broken stump with diagonal split
        _set_force(wb, bx, base_y, bz, "spruce_wood", axis="y")
        _set_force(wb, bx, base_y + 1, bz, "spruce_wood", axis="y")
        _put_coll_force(wb, (bx, base_y + 2, bz), "spruce_wood", "up", (2, 13, 8, 1), camo_props={"axis": "y"})
        roots = [(dir_x, dir_z, (8, 6, 2, 2)), (dir_z, -dir_x, (5, 4, 2, 1))]
    else:
        # Very low charred flush root-crown hugging the crumbling grass lip
        _set_force(wb, bx, base_y, bz, "spruce_wood", axis="y")
        _put_coll_force(wb, (bx, base_y + 1, bz), "spruce_wood", "up", (6, 8, 3, 2), camo_props={"axis": "y"})
        roots = [(dir_x, dir_z, (5, 4, 1, 1)), (-dir_x, -dir_z, (4, 2, 2, 3))]

    # Tapered wedge roots embedded flush in local terrain (NO rectangular stair-steps in rock!)
    for (rx_off, rz_off, depths) in roots:
        rx, rz = bx + rx_off, bz + rz_off
        if (rx, rz) not in cell_heights:
            continue
        ry = int(math.floor(cell_heights[(rx, rz)] + 0.05))
        ax = "x" if rx_off != 0 else "z"
        # Rotate depths so high end touches stump (bx, bz) and low end tapers into soil
        hi, lo = max(depths[:2]), min(depths[2:])
        if rx_off > 0:      # stump is West -> NW, SW high; SE, NE low
            rd = (hi, hi, lo, lo)
        elif rx_off < 0:    # stump is East -> SE, NE high; NW, SW low
            rd = (lo, lo, hi, hi)
        elif rz_off > 0:    # stump is North -> NW, NE high; SW, SE low
            rd = (hi, lo, lo, hi)
        else:               # stump is South -> SW, SE high; NW, NE low
            rd = (lo, hi, hi, lo)
        _set_force(wb, rx, ry - 1, rz, "coarse_dirt")
        _put_coll_force(wb, (rx, ry, rz), "spruce_wood", "up", rd, camo_props={"axis": ax})

    wb.features["rim_root_stumps"] += 1


def _build_embedded_fallen_log(wb: StudioWorkbench, cell_heights: dict[tuple[int, int], float]):
    """Build a natural half-buried charred fallen trunk with slight organic bend on ONE unified ground level."""
    segs = [
        (-5144, 2628, "x", (10, 12, 13, 11)),  # thick weathered root-butt flush in dirt
        (-5143, 2628, "x", (12, 12, 12, 12)),
        (-5142, 2628, "x", (11, 12, 11, 10)),
        (-5141, 2627, "x", (10, 11, 9, 8)),    # natural 1-block bend (same Y=71 level!)
        (-5140, 2627, "x", (8, 9, 6, 6)),
        (-5139, 2627, "x", (6, 6, 2, 2)),      # splintered tapered tip sinking smoothly into meadow soil
    ]
    valid = [cell_heights[(x, z)] for (x, z, _, _) in segs if (x, z) in cell_heights]
    if not valid:
        return
    y_lvl = int(round(sum(valid) / len(valid)))
    for (x, z, ax, depths) in segs:
        if (x, z) not in cell_heights:
            continue
        _set_force(wb, x, y_lvl - 1, z, "coarse_dirt")
        _put_coll_force(wb, (x, y_lvl, z), "spruce_wood", "up", depths, camo_props={"axis": ax})
        _set_force(wb, x, y_lvl + 1, z, "air")
    wb.features["fallen_trunks"] += 1


def build_thermal_sinkhole(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)
    ov = PlanOverlay(view)

    # -------------------------------------------------------------------------
    # 0. CLEAN OLD NON-HD BLOCKS & PREVIOUS ITERATION HILLS/STICKS (UP TO Y=93!)
    # -------------------------------------------------------------------------
    cleaned_non_hd = 0
    for x in range(BX0, BX1 + 1):
        for z in range(BZ0, BZ1 + 1):
            is_live = _has_live_tree(ov, x, z)
            for y in range(55, 93):
                p = (x, y, z)
                n = ov.name(p)
                if n == "minecraft:spruce_wood" and not is_live:
                    wb.allow_protected.add(p)
                    _set_force(wb, x, y, z, "air")
                elif n == "framedblocks:framed_collapsible_block" and y >= 78 and not is_live:
                    # Clear any elevated framed wooden snag remnants (e.g. (-5145, 87..88, 2592..2594))
                    wb.allow_protected.add(p)
                    _set_force(wb, x, y, z, "air")
                elif n in ("minecraft:soul_soil", "minecraft:basalt", "minecraft:blackstone", "minecraft:blackstone_wall", "minecraft:chain"):
                    cleaned_non_hd += 1
                    _set_force(wb, x, y, z, "air" if n in ("minecraft:blackstone_wall", "minecraft:chain") else "coarse_dirt")
                elif n in CLEARABLE_PLANTS:
                    _set_force(wb, x, y, z, "air")
    # Remove stray orphaned floating leaf cubes near the outer perimeter
    for lp in ((-5171, 76, 2588), (-5166, 76, 2555), (-5185, 77, 2591)):
        if ov.name(lp) == "minecraft:spruce_leaves":
            wb.allow_protected.add(lp)
            _set_force(wb, lp[0], lp[1], lp[2], "air")
    wb.features["non_hd_blocks_removed"] = cleaned_non_hd

    # -------------------------------------------------------------------------
    # 1. EDITABLE MASK (strictly preserves live outer trees & existing poles)
    # -------------------------------------------------------------------------
    editable_cells: set[tuple[int, int]] = set()
    for x in range(BX0 + 2, BX1 - 1):
        for z in range(BZ0 + 2, BZ1 - 1):
            if _has_live_tree(ov, x, z) or _has_existing_pole(ov, x, z):
                continue
            if any(_has_live_tree(ov, x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                if _sinkhole_field(x + 0.5, z + 0.5)["scorch"] < 0.08:
                    continue
            editable_cells.add((x, z))

    # -------------------------------------------------------------------------
    # 2. LAPLACE FLAT MEADOW BASELINE + PURELY DOWNWARD MULTI-TIERED SINKHOLE!
    # -------------------------------------------------------------------------
    base_vh: dict[tuple[int, int], float] = {}
    fixed_verts: set[tuple[int, int]] = set()
    for vx in range(BX0, BX1 + 2):
        for vz in range(BZ0, BZ1 + 2):
            adj = ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz))
            base_vh[(vx, vz)] = _exact_corner_height(ov, vx, vz)
            if not all(c in editable_cells for c in adj):
                fixed_verts.add((vx, vz))

    free_list = sorted(set(base_vh.keys()) - fixed_verts)
    for _ in range(260):
        for (vx, vz) in free_list:
            avg = 0.25 * (base_vh[(vx - 1, vz)] + base_vh[(vx + 1, vz)] + base_vh[(vx, vz - 1)] + base_vh[(vx, vz + 1)])
            base_vh[(vx, vz)] += 1.62 * (avg - base_vh[(vx, vz)])

    dist_b: dict[tuple[int, int], int] = {v: 0 for v in fixed_verts}
    q = deque(fixed_verts)
    while q:
        v = q.popleft()
        d = dist_b[v]
        if d >= 9:
            continue
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nb = (v[0] + dx, v[1] + dz)
            if nb in base_vh and nb not in dist_b:
                dist_b[nb] = d + 1
                q.append(nb)

    vh: dict[tuple[int, int], float] = dict(base_vh)
    for v in free_list:
        vx, vz = v
        d = dist_b.get(v, 9)
        taper = _smoothstep(1.5, 8.5, float(d))
        sf = _sinkhole_field(float(vx), float(vz))
        # Strictly downward (delta_h <= 0) -> NEVER rises above flat meadow horizon!
        vh[v] = base_vh[v] + taper * sf["delta_h"]

    # 2-pass gentle Laplacian smoothing eliminates spiky collapsible dragon-teeth while keeping 2 crisp tiers
    for _ in range(2):
        nxt = dict(vh)
        for (vx, vz) in free_list:
            avg = 0.25 * (vh[(vx - 1, vz)] + vh[(vx + 1, vz)] + vh[(vx, vz - 1)] + vh[(vx, vz + 1)])
            nxt[(vx, vz)] = 0.72 * vh[(vx, vz)] + 0.28 * avg
        vh = nxt

    # -------------------------------------------------------------------------
    # 3. STRICT SINGLE-LAYER FRAMEDBLOCKS SOLVER (|ΔL| <= 1, ZERO dirt sawtooth)
    # -------------------------------------------------------------------------
    cell_layer: dict[tuple[int, int], int] = {}
    for x in range(BX0, BX1 + 1):
        for z in range(BZ0, BZ1 + 1):
            if (x, z) in editable_cells:
                h_avg = 0.25 * (vh[(x, z)] + vh[(x + 1, z)] + vh[(x, z + 1)] + vh[(x + 1, z + 1)])
                cell_layer[(x, z)] = int(math.floor(h_avg - 1e-4))
            else:
                h_s, _, _ = _exact_surface(ov, x, z)
                cell_layer[(x, z)] = int(math.floor(h_s - 1e-4))

    for _ in range(30):
        changed = False
        for (x, z) in editable_cells:
            nbrs = [cell_layer[(x + dx, z + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in editable_cells]
            if not nbrs:
                continue
            lo_n = max(v - 1 for v in nbrs)
            hi_n = min(v + 1 for v in nbrs)
            if lo_n <= hi_n:
                nl = max(lo_n, min(hi_n, cell_layer[(x, z)]))
                if nl != cell_layer[(x, z)]:
                    cell_layer[(x, z)] = nl
                    changed = True
        if not changed:
            break

    for v in free_list:
        vx, vz = v
        ls = [cell_layer[c] for c in ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz)) if c in editable_cells]
        lo = float(max(ls))
        hi = float(min(ls) + 1)
        if lo <= hi:
            vh[v] = max(lo, min(hi, vh[v]))

    # -------------------------------------------------------------------------
    # 4. HARMONIOUS MUTED GEOLOGICAL STRATA + SMOOTH 4-CONNECTED MAGMA VEINS (100% HD!)
    #    No harsh pale-grey stone checkerboard; wavy organic obsidian boundary (+/-1.4m):
    #      0.00..0.40m -> flat green grass_block / scorched coarse_dirt meadow rim
    #      0.40..1.55m -> crumbling dark coarse_dirt topsoil lip
    #      1.55..2.50m -> weathered earthy gravel scree transition (bridges dirt & rock!)
    #      2.50..4.15m -> fractured weathered cobblestone terrace & cliff walls
    #      >= 4.15m (+ wavy +/-1.4m scorch undulation) -> blackened obsidian + smooth magma_block veins!
    # -------------------------------------------------------------------------
    cell_heights: dict[tuple[int, int], float] = {}
    cell_info: dict[tuple[int, int], tuple[float, float, dict[str, float], int, tuple[int, int, int, int]]] = {}
    raw_magma: set[tuple[int, int]] = set()

    for (x, z) in sorted(editable_cells):
        h_nw = vh[(x, z)]
        h_sw = vh[(x, z + 1)]
        h_se = vh[(x + 1, z + 1)]
        h_ne = vh[(x + 1, z)]
        h_mid = 0.25 * (h_nw + h_sw + h_se + h_ne)
        cell_heights[(x, z)] = h_mid

        base_mid = 0.25 * (base_vh[(x, z)] + base_vh[(x + 1, z)] + base_vh[(x, z + 1)] + base_vh[(x + 1, z + 1)])
        actual_dep = max(0.0, base_mid - h_mid)

        y_cell = cell_layer[(x, z)]
        d_nw = max(0, min(16, int(round((h_nw - y_cell) * 16))))
        d_sw = max(0, min(16, int(round((h_sw - y_cell) * 16))))
        d_se = max(0, min(16, int(round((h_se - y_cell) * 16))))
        d_ne = max(0, min(16, int(round((h_ne - y_cell) * 16))))
        if max(d_nw, d_sw, d_se, d_ne) == 0:
            y_cell -= 1
            d_nw = d_sw = d_se = d_ne = 16

        sf = _sinkhole_field(x + 0.5, z + 0.5)
        slope_span = max(h_nw, h_sw, h_se, h_ne) - min(h_nw, h_sw, h_se, h_ne)
        cell_info[(x, z)] = (actual_dep, slope_span, sf, y_cell, (d_nw, d_sw, d_se, d_ne))
        if sf["seam"] > 0.28 and actual_dep >= 4.2 and slope_span <= 0.65:
            raw_magma.add((x, z))

    # Morphological 4-connected smoothing of magma veins (removes 1x1 diagonal staircases & isolated dots!)
    magma_cells = set(raw_magma)
    for (x, z) in list(raw_magma):
        for (dx, dz) in ((1, 1), (1, -1)):
            if (x + dx, z + dz) in raw_magma:
                a, b = (x + dx, z), (x, z + dz)
                if a not in magma_cells and b not in magma_cells:
                    # Bridge the diagonal corner on whichever neighbor has stronger fissure seam
                    sa = cell_info[a][2]["seam"] if a in cell_info else -1.0
                    sb = cell_info[b][2]["seam"] if b in cell_info else -1.0
                    pick = a if sa >= sb else b
                    if pick in cell_info and cell_info[pick][0] >= 3.8 and cell_info[pick][1] <= 0.75:
                        magma_cells.add(pick)
    # Prune isolated 1-cell magma speckles (require at least 2 cardinal magma neighbors)
    magma_cells = {
        c for c in magma_cells
        if sum(1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (c[0] + dx, c[1] + dz) in magma_cells) >= 2
    }

    magma_count = 0
    placed_bushes: set[tuple[int, int]] = set()
    for (x, z) in sorted(editable_cells):
        actual_dep, slope_span, sf, y_cell, (d_nw, d_sw, d_se, d_ne) = cell_info[(x, z)]
        # Strong organic vertical wave (+/-1.4m) breaks any flat horizontal "waterline" between obsidian and rock!
        obs_wave = 1.25 * _smooth_noise(x, z, scale=0.085, seed=83) + 0.50 * _smooth_noise(x, z, scale=0.17, seed=191)
        band_w = 0.45 * _smooth_noise(x, z, scale=0.09, seed=29)
        strat_dep = actual_dep + band_w
        dither = det_hash(x, 0, z, 777)

        is_magma = (x, z) in magma_cells
        if is_magma:
            mat = "magma_block"
        elif actual_dep + obs_wave >= 4.25:
            # Deep blackened scorched volcanic floor & rising charred rock tongues
            mat = "obsidian"
        elif sf["chute"] > 0.42 and actual_dep >= 0.70:
            # Natural walkable scree chutes (gravel & weathered cobblestone)
            mat = "gravel" if _smooth_noise(x, z, scale=0.12, seed=61) > -0.15 else "cobblestone"
        elif strat_dep >= 2.45:
            # Middle collapse terrace & lower cliff walls: cohesive weathered cobblestone (NO harsh bright stone!)
            mat = "cobblestone"
        elif strat_dep >= 1.45:
            # Upper talus scree band bridging dark topsoil & grey cobblestone seamlessly
            mat = "gravel"
        elif strat_dep >= 0.36:
            # Crumbling dark topsoil directly beneath the flat meadow turf
            mat = "coarse_dirt"
        elif actual_dep >= 0.10 or sf["scorch"] > 0.25:
            p_dirt = min(1.0, max(0.0, actual_dep * 2.0 + sf["scorch"] * 0.65 + 0.18 * band_w))
            mat = "coarse_dirt" if dither < p_dirt else "grass_block"
        else:
            mat = "grass_block"

        for y in range(55, y_cell):
            _set_force(wb, x, y, z, "stone" if y < y_cell - 2 else ("obsidian" if actual_dep >= 4.0 else "cobblestone" if actual_dep >= 1.5 else "dirt"))

        if is_magma:
            if min(d_nw, d_sw, d_se, d_ne) >= 13:
                _set_force(wb, x, y_cell, z, "magma_block")
            else:
                _put_coll_force(wb, (x, y_cell, z), "magma_block", "up", (d_nw, d_sw, d_se, d_ne))
            magma_count += 1
        elif (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
            _set_force(wb, x, y_cell, z, mat)
        else:
            _put_coll_force(wb, (x, y_cell, z), mat, "up", (d_nw, d_sw, d_se, d_ne))

        for y in range(y_cell + 1, 93):
            cur = ov.name((x, y, z))
            if cur in AIR or _is_preserved_structure(cur):
                continue
            _set_force(wb, x, y, z, "air")

        # Sparse dry bushes ONLY on true solid/flush blocks (min_d >= 15 -> ZERO floating gap!) & spaced >= 3m apart
        if (
            mat in ("coarse_dirt", "grass_block")
            and min(d_nw, d_sw, d_se, d_ne) >= 15
            and actual_dep < 0.35
            and sf["scorch"] > 0.10
            and y_cell + 1 < 83
            and not any(abs(x - bx) <= 2 and abs(z - bz) <= 2 for (bx, bz) in placed_bushes)
        ):
            if _smooth_noise(x, z, scale=0.25, seed=141) > 0.28 and det_hash(x, y_cell, z, 511) < 0.10:
                _set_force(wb, x, y_cell + 1, z, "dead_bush")
                placed_bushes.add((x, z))

    wb.features["magma_vein_blocks"] = magma_count
    wb.features["editable_terrain_columns"] = len(editable_cells)

    # -------------------------------------------------------------------------
    # 5. 3 VARIED EARTHEN-RIM STUMPS WITH FLUSH ROOTS + 1 HALF-BURIED FALLEN LOG
    #    Positioned strictly on the flat crumbling earthen lip (actual_dep ~ 0.1..0.5m, NOT bare rock!)
    # -------------------------------------------------------------------------
    rim_stumps = [
        (-5153, 2594, 1, 0, 0),   # West earthen rim -> short shattered stump
        (-5109, 2601, -1, 0, 1),  # East earthen rim -> gnarled split stump
        (-5132, 2571, 0, 1, 2),   # North earthen rim -> low flush root-crown
    ]
    for (sx, sz, dx, dz, var) in rim_stumps:
        _build_rim_stump_with_roots(wb, cell_heights, sx, sz, dx, dz, variant=var)

    # One half-buried weathered charred log with slight organic bend on the outer SW rim
    _build_embedded_fallen_log(wb, cell_heights)

    # Keep live northern spruce trunk intact at (-5162, 74, 2553)
    _set_force(wb, -5162, 74, 2553, "spruce_wood", axis="y")

    return wb


def render_sinkhole_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=15)

    def pov(x: float, z: float, tx: float, tz: float, ty_off: float, label: str, fov: float = 78.0) -> dict:
        sy, _, _ = _exact_surface(ov, int(round(x)), int(round(z)))
        ty, _, _ = _exact_surface(ov, int(round(tx)), int(round(tz)))
        return {"eye": (x, sy + 1.62, z), "target": (tx, ty + ty_off, tz), "fov": fov, "label": label}

    shots = [
        pov(-5114.0, 2617.0, -5130.0, 2594.0, -1.0, "1. Player-POV: Flat SE Rim Looking DOWN into Chasm"),
        pov(-5146.0, 2576.0, -5130.0, 2594.0, -1.0, "2. Player-POV: Flat NW Rim -> Stepped Collapse"),
        pov(-5123.0, 2604.0, -5131.0, 2593.0, -0.5, "3. Player-POV: Descending SE Scree Chute"),
        pov(-5130.0, 2596.0, -5148.0, 2612.0, 1.5, "4. Player-POV: Deep Pit Floor Looking SW"),
        {"eye": (-5104.0, 82.0, 2622.0), "target": (-5132.0, 65.0, 2594.0), "fov": 68.0, "label": "5. SE Elevated (Flat Horizon + Deep Sinkhole)"},
        {"eye": (-5132.0, 114.0, 2630.0), "target": (-5130.0, 65.0, 2594.0), "fov": 68.0, "label": "6. High Overview (3 Pits, 4 Chutes & Flat Meadow)"},
    ]
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(ov, hd_assets, (BX0, BX1, 56, 82, BZ0, BZ1))
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "thermal_sinkhole_views.png"
        make_contact_sheet(imgs, cols=2, title="Agroprom — Concept B: Multi-Tiered Thermal Sinkhole (ZERO Hills)").save(sheet_p)

    return {"verify": rep, "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_thermal_sinkhole(view)
        try:
            res = render_sinkhole_preview(wb, args.preview)
            print("PREVIEW_DONE", json.dumps({
                "status": res["verify"]["status"],
                "errors": res["verify"]["counts"]["errors"],
                "warnings": res["verify"]["counts"]["warnings"],
                "cells_changed": len(wb.edits),
                "features": dict(wb.features),
                "sheet": res["sheet"],
            }, ensure_ascii=False))
        finally:
            wb.close()
        return

    commit_workbench(
        build_thermal_sinkhole,
        apply=args.apply,
        backup_prefix="agroprom-thermal-sinkhole-",
        world_path=args.world,
        description="Rebuild Agroprom anomaly_zone_steam as Concept B: Multi-Tiered Downward Thermal Sinkhole (zero hills, 100% HD)",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
