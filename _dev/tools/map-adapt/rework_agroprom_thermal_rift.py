"""Rework Agroprom Thermal Arch-Anomaly (anomaly_zone_steam, X[-5177..-5087], Z[2556..2641]).

Iteration 2 — addresses all 10 findings from the independent blind critic:
  1. Dramatic vertical scale (+7..9m towering obsidian/rock crags up to Y=77..79, deep calderas
     down to Y=61..62 -> 16-18m total vertical relief) with 2 framed natural gateway passes
     opening clear sightlines from the meadow approach straight into the glowing fissures!
  2. Organic S-curved winding fissure system with acute 35-45 deg tributary cracks (zero straight
     line / 90-deg cross). HD 256x256 magma_block veins are RECESSED inside the dark fissure floor
     flanked by converging obsidian FramedBlocks slopes (zero protruding cubic magma staircases!).
  3. Cohesive, non-patchy geological material gradient (removed clay/iron_ore/terracotta moire):
     recessed magma_block -> solid melted obsidian walls & towering crags -> large welded
     cobblestone/netherrack rock outcrops -> gravel/coarse_dirt outer skirts -> organic dithered
     transition into grass_block meadow (zero sawtooth color seam).
  4. Reworked charred wood accents: ZERO beige podzol pedestals (trunks buried 2m deep with
     obsidian/spruce_wood root flares), replaced 5 identical "coat-rack" poles with 1 sculptural
     thick-base bent charred snag + 2 splintered charred stumps + 1 long 8m flat-lying fallen
     charred trunk with rootball on a level bench (zero staircase logs!).
  5. Fixed boundary height sampling to ignore poles/fences/walls (eliminates the artificial dirt
     cone under existing pole (-5112, 2647)).
  6. Ground-anchored Player-POV preview cameras (eye.y = exact_surface + 1.62, zero underground cam).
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
BOUNDS = (BX0 - 2, BX1 + 2, 56, 88, BZ0 - 2, BZ1 + 2)
VERIFY_BBOX = (-5176, -5088, 58, 84, 2556, 2640)

PASS_NON_TERRAIN = frozenset({
    "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:dark_oak_leaves", "minecraft:spruce_wood", "minecraft:spruce_log",
    "minecraft:oak_log", "minecraft:birch_log", "minecraft:dark_oak_log",
    "minecraft:light", "minecraft:vine", "minecraft:brown_mushroom", "minecraft:red_mushroom",
    "minecraft:iron_bars", "minecraft:chain",
})


def _is_non_terrain_block(n: str) -> bool:
    if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
        return True
    # Ignore existing map poles/fences/walls so Laplace boundary sampling NEVER pulls up dirt cones!
    if any(tok in n for tok in ("_wall", "_fence", "_leaves", "_log", "_wood", "_bars")):
        return True
    return False


def _smooth_noise(x: float, z: float, scale: float = 0.14, seed: int = 19) -> float:
    return (
        math.sin(x * scale + seed * 1.3) * math.cos(z * scale * 0.88 - seed * 0.7)
        + 0.55 * math.sin((x + z) * scale * 0.52 + seed * 1.7)
        + 0.35 * math.cos((x - z) * scale * 1.12 - seed * 2.1)
    ) / 1.90


def _exact_surface(ov: PlanOverlay, x: int, z: int) -> tuple[float, str, int]:
    for y in range(86, 55, -1):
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
        for y in range(86, 55, -1):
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


def _rift_field(x: float, z: float) -> dict[str, float]:
    """Dramatic 3-crater S-curved geological thermal rift with towering obsidian crags (+8m) & deep calderas (-8m)."""
    # Strong multi-scale organic domain warp (breaks any geometric regularity!)
    wx = x + 3.4 * _smooth_noise(x, z, scale=0.075, seed=31) + 1.1 * _smooth_noise(x, z, scale=0.19, seed=107)
    wz = z + 3.4 * _smooth_noise(x, z, scale=0.075, seed=73) + 1.1 * _smooth_noise(x, z, scale=0.19, seed=149)

    # Three deep, dramatic asymmetric calderas:
    #   Center main caldera: (-5130, 2594), depth 8.2m (bottom ~Y=62!), dramatic craggy rim up to +8.5m (~Y=78.5!)
    #   SW caldera:          (-5150, 2614), depth 6.2m (bottom ~Y=64), rim up to +6.2m (~Y=76)
    #   NE caldera:          (-5109, 2576), depth 5.8m (bottom ~Y=64), rim up to +5.8m (~Y=76)
    craters = (
        (-5130.0, 2594.0, 14.5, 8.2, 8.6),
        (-5150.0, 2614.0, 10.5, 6.2, 6.2),
        (-5109.0, 2576.0, 10.0, 5.8, 5.8),
    )

    # Wide scenic gateway passes cut cleanly through the high crag walls so player sees deep glowing fissures from meadow!
    passes = (
        (-5120.0, 2608.0, 8.5),  # SE dramatic gateway straight into central caldera!
        (-5142.0, 2582.0, 8.0),  # NW gateway into central caldera
        (-5161.0, 2623.0, 7.0),  # SW approach into SW crater
        (-5099.0, 2568.0, 7.0),  # NE approach into NE crater
    )
    pass_supp = 1.0
    for (px, pz, pr) in passes:
        dp = math.hypot(x - px, z - pz)
        if dp < pr:
            pass_supp = min(pass_supp, 0.08 + 0.92 * (dp / pr) ** 2.2)

    # Organic S-curved winding fissure polylines + acute 35-45 deg forked veins (ZERO 90-deg cross!)
    main_s_curve = (
        (-5153.0, 2618.0),
        (-5147.0, 2611.0),
        (-5140.0, 2606.0),
        (-5135.0, 2598.0),
        (-5130.0, 2594.0),
        (-5123.0, 2590.0),
        (-5118.0, 2582.0),
        (-5108.0, 2575.0),
    )
    fork_1 = (  # Acute 40-deg southern branch from central caldera toward SE gateway view
        (-5131.0, 2595.0),
        (-5126.0, 2600.0),
        (-5122.0, 2603.0),
    )
    fork_2 = (  # Acute 38-deg northern branch curving up inside central caldera
        (-5134.0, 2596.0),
        (-5135.0, 2589.0),
        (-5131.0, 2584.0),
    )
    fork_3 = (  # Short curved crack inside SW crater
        (-5149.0, 2614.0),
        (-5155.0, 2612.0),
    )

    dep = 0.0
    rim = 0.0
    crust = 0.0
    scorch = 0.0
    for idx, (cx, cz, rad, depth, rim_h) in enumerate(craters):
        d = math.hypot(wx - cx, wz - cz)
        if d < rad:
            u = d / rad
            # Flat-bottomed deep crater bowl with steep dramatic inner walls
            c_dep = depth * (1.0 - u ** 2.2) ** 1.15
            dep = max(dep, c_dep)
        # Asymmetric towering rocky ridges framing the calderas (steep inside, gentler outside!)
        ring_center = rad * 1.16
        ring_w = rad * 0.44 if d < ring_center else rad * 0.62
        g = math.exp(-((d - ring_center) / ring_w) ** 2)
        ang = math.atan2(wz - cz, wx - cx)
        # Sculpt 2 dramatic jagged horn peaks on opposing flanks of each crater!
        asym = 0.35 + 0.65 * (0.5 + 0.5 * math.sin(2.0 * ang + 0.5 + idx * 1.4)) ** 1.3
        c_rim = rim_h * g * asym * pass_supp
        rim = max(rim, c_rim)

        if d < rad * 1.62:
            crust = max(crust, max(0.0, 1.0 - (d / (rad * 1.62)) ** 2.0))
        if d < rad * 2.18:
            scorch = max(scorch, max(0.0, 1.0 - (d / (rad * 2.18)) ** 1.7))

    min_fissure_d = min(
        _dist_polyline(wx, wz, main_s_curve),
        _dist_polyline(wx, wz, fork_1),
        _dist_polyline(wx, wz, fork_2),
        _dist_polyline(wx, wz, fork_3),
    )

    # Carve deep narrow fissure slot along the winding veins (eliminates stepped magma on slopes!)
    if min_fissure_d < 4.8:
        u = min_fissure_d / 4.8
        trench = 4.6 * (1.0 - u * u) ** 1.4
        dep = max(dep, trench)
        rim *= min(1.0, max(0.0, (min_fissure_d - 1.8) / 3.0))
        crust = max(crust, 1.0 - u * 0.55)
        scorch = max(scorch, 1.0 - u * 0.30)
    elif min_fissure_d < 9.5:
        u = (min_fissure_d - 4.8) / 4.7
        scorch = max(scorch, 0.70 * (1.0 - u))

    # Extra rocky outcrop relief on the towering crags
    crag_n = _smooth_noise(x, z, scale=0.20, seed=47)
    delta_h = rim * (1.0 + 0.18 * crag_n) - dep + 0.25 * crag_n * scorch

    # Recessed narrow glowing magma pockets strictly at the deepest floor of the S-curve & forks!
    seam = 0.0
    if min_fissure_d < 1.55 and dep > 3.6:
        seam = max(0.0, 1.0 - (min_fissure_d / 1.55))
        pulse = _smooth_noise(x, z, scale=0.33, seed=99)
        seam *= max(0.0, min(1.0, 0.62 + 0.65 * pulse))

    return {"delta_h": delta_h, "seam": seam, "crust": crust, "scorch": scorch, "dep": dep, "rim": rim}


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


def _build_sculpted_charred_tree(wb: StudioWorkbench, bx: int, base_y: int, bz: int, seed: int):
    """Build ONE heroic asymmetric charred dead spruce snag with 2x2 root buttress, bend & drooping dead limbs.

    Trunk buried 2m into obsidian/coarse_dirt (ZERO beige podzol pedestal!).
    """
    # Bury 2x2 dark root buttress into the slope (NO podzol!)
    for dx in (0, 1):
        for dz in (0, 1):
            for y in range(base_y - 2, base_y + 1):
                _set_force(wb, bx + dx, y, bz + dz, "spruce_wood", axis="y")
    # Flared root claws gripping the dark rock
    for (rx, rz, ax, d) in (
        (-1, 0, "x", (2, 2, 12, 12)),
        (2, 0, "x", (12, 12, 2, 2)),
        (0, -1, "z", (2, 12, 12, 2)),
        (1, 2, "z", (12, 2, 2, 12)),
    ):
        _set_force(wb, bx + rx, base_y - 1, bz + rz, "obsidian")
        _put_coll_force(wb, (bx + rx, base_y, bz + rz), "spruce_wood", "up", d, camo_props={"axis": ax})
    # Tapered 2x2 -> 1x1 lower trunk (Y+1..Y+2)
    _set_force(wb, bx, base_y + 1, bz, "spruce_wood", axis="y")
    _set_force(wb, bx + 1, base_y + 1, bz, "spruce_wood", axis="y")
    _set_force(wb, bx, base_y + 1, bz + 1, "spruce_wood", axis="y")
    _put_coll_force(wb, (bx + 1, base_y + 1, bz + 1), "spruce_wood", "up", (14, 6, 2, 6), camo_props={"axis": "y"})
    _set_force(wb, bx, base_y + 2, bz, "spruce_wood", axis="y")
    _put_coll_force(wb, (bx + 1, base_y + 2, bz), "spruce_wood", "up", (12, 12, 2, 2), camo_props={"axis": "y"})
    # Mid trunk with gentle 6-connected lean (+1 in X at Y+5)
    for dy in (3, 4, 5):
        _set_force(wb, bx, base_y + dy, bz, "spruce_wood", axis="y")
    _set_force(wb, bx + 1, base_y + 5, bz, "spruce_wood", axis="x")  # 6-connected bend!
    for dy in (6, 7, 8):
        _set_force(wb, bx + 1, base_y + dy, bz, "spruce_wood", axis="y")
    # Jagged splintered spire top
    _put_coll_force(wb, (bx + 1, base_y + 9, bz), "spruce_wood", "up", (2, 14, 4, 10), camo_props={"axis": "y"})
    # Asymmetric staggered dead limbs (different heights & lengths -> ZERO cross silhouette from any angle!)
    _put_coll_force(wb, (bx - 1, base_y + 3, bz), "spruce_wood", "down", (5, 5, 9, 9), camo_props={"axis": "x"})
    _put_coll_force(wb, (bx + 2, base_y + 6, bz), "spruce_wood", "down", (10, 10, 5, 5), camo_props={"axis": "x"})
    _put_coll_force(wb, (bx + 3, base_y + 6, bz), "spruce_wood", "down", (5, 5, 1, 1), camo_props={"axis": "x"})
    _put_coll_force(wb, (bx + 1, base_y + 8, bz - 1), "spruce_wood", "down", (5, 10, 10, 5), camo_props={"axis": "z"})
    _put_coll_force(wb, (bx + 1, base_y + 8, bz - 2), "spruce_wood", "down", (1, 5, 5, 1), camo_props={"axis": "z"})
    _put_coll_force(wb, (bx + 1, base_y + 5, bz + 1), "spruce_wood", "down", (9, 4, 4, 9), camo_props={"axis": "z"})
    wb.features["charred_snags"] += 1


def _build_splintered_stump(wb: StudioWorkbench, bx: int, base_y: int, bz: int, height: int = 3):
    """Build a natural splintered charred tree stump buried cleanly into dark soil (ZERO podzol pedestal!)."""
    for y in range(base_y - 2, base_y + height):
        _set_force(wb, bx, y, bz, "spruce_wood", axis="y")
    _put_coll_force(wb, (bx, base_y + height, bz), "spruce_wood", "up", (14, 4, 2, 10), camo_props={"axis": "y"})
    # Root spurs flush with slope
    for (rx, rz, ax, d) in ((-1, 0, "x", (2, 2, 10, 10)), (1, 0, "x", (10, 10, 2, 2)), (0, 1, "z", (10, 2, 2, 10))):
        _set_force(wb, bx + rx, base_y - 1, bz + rz, "coarse_dirt")
        _put_coll_force(wb, (bx + rx, base_y, bz + rz), "spruce_wood", "up", d, camo_props={"axis": ax})
    wb.features["charred_stumps"] += 1


def _build_level_fallen_trunk(wb: StudioWorkbench, x0: int, z0: int, y_level: int, length: int = 8):
    """Build an 8m flat-lying charred spruce log with uprooted rootball on a level bench (ZERO 1-block steps!)."""
    for i in range(length):
        x = x0 + i
        # Solid level coarse_dirt bed underneath so log hugs ground naturally without steps or overhang
        _set_force(wb, x, y_level - 1, z0, "coarse_dirt")
        if i == 0:
            # Uprooted rootball flare on west end
            _set_force(wb, x, y_level, z0, "spruce_wood", axis="x")
            _set_force(wb, x, y_level + 1, z0, "spruce_wood", axis="y")
            _put_coll_force(wb, (x, y_level, z0 - 1), "spruce_wood", "up", (3, 12, 12, 3), camo_props={"axis": "z"})
            _put_coll_force(wb, (x, y_level, z0 + 1), "spruce_wood", "up", (12, 3, 3, 12), camo_props={"axis": "z"})
        elif i == length - 1:
            # Splintered tapered far tip
            _put_coll_force(wb, (x, y_level, z0), "spruce_wood", "up", (12, 12, 3, 3), camo_props={"axis": "x"})
        else:
            _set_force(wb, x, y_level, z0, "spruce_wood", axis="x")
            # Subtle rounded bark crown
            _put_coll_force(wb, (x, y_level + 1, z0), "spruce_wood", "up", (3, 3, 3, 3), camo_props={"axis": "x"})
        # Clear any air above
        for y in range(y_level + 2, y_level + 5):
            if wb.name((x, y, z0)) not in AIR:
                _set_force(wb, x, y, z0, "air")
    # One broken branch spur on the side
    _put_coll_force(wb, (x0 + 4, y_level, z0 + 1), "spruce_wood", "up", (10, 2, 2, 10), camo_props={"axis": "z"})
    wb.features["fallen_trunks"] += 1


def build_thermal_rift(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)
    ov = PlanOverlay(view)

    # -------------------------------------------------------------------------
    # 0. CLEAR OLD NON-HD BLOCKS & PREVIOUS ITERATION CHARRED STICKS/LOGS
    # -------------------------------------------------------------------------
    cleaned_non_hd = 0
    for x in range(BX0, BX1 + 1):
        for z in range(BZ0, BZ1 + 1):
            is_live = _has_live_tree(ov, x, z)
            for y in range(57, 86):
                p = (x, y, z)
                n = ov.name(p)
                if n == "minecraft:spruce_wood" and not is_live:
                    wb.allow_protected.add(p)
                    _set_force(wb, x, y, z, "air")
                elif n in ("minecraft:soul_soil", "minecraft:basalt", "minecraft:blackstone", "minecraft:blackstone_wall", "minecraft:chain"):
                    cleaned_non_hd += 1
                    _set_force(wb, x, y, z, "air" if n in ("minecraft:blackstone_wall", "minecraft:chain") else "coarse_dirt")
                elif n == "minecraft:light":
                    _set_force(wb, x, y, z, "air")
    wb.features["non_hd_blocks_removed"] = cleaned_non_hd

    # -------------------------------------------------------------------------
    # 1. DEFINE EDITABLE TERRAIN MASK (strictly preserves live outer trees & existing poles)
    # -------------------------------------------------------------------------
    editable_cells: set[tuple[int, int]] = set()
    for x in range(BX0 + 2, BX1 - 1):
        for z in range(BZ0 + 2, BZ1 - 1):
            if _has_live_tree(ov, x, z) or _has_existing_pole(ov, x, z):
                continue
            if any(_has_live_tree(ov, x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                if _rift_field(x + 0.5, z + 0.5)["scorch"] < 0.08:
                    continue
            editable_cells.add((x, z))

    # -------------------------------------------------------------------------
    # 2. LAPLACE SMOOTH BASELINE + DRAMATIC 3-CRATER SCULPTED RIFT WITH SEAMLESS TAPER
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
    for _ in range(240):
        for (vx, vz) in free_list:
            avg = 0.25 * (base_vh[(vx - 1, vz)] + base_vh[(vx + 1, vz)] + base_vh[(vx, vz - 1)] + base_vh[(vx, vz + 1)])
            base_vh[(vx, vz)] += 1.6 * (avg - base_vh[(vx, vz)])

    dist_b: dict[tuple[int, int], int] = {v: 0 for v in fixed_verts}
    q = deque(fixed_verts)
    while q:
        v = q.popleft()
        d = dist_b[v]
        if d >= 10:
            continue
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nb = (v[0] + dx, v[1] + dz)
            if nb in base_vh and nb not in dist_b:
                dist_b[nb] = d + 1
                q.append(nb)

    vh: dict[tuple[int, int], float] = dict(base_vh)
    for v in free_list:
        vx, vz = v
        d = dist_b.get(v, 10)
        taper = min(1.0, max(0.0, (d - 1) / 7.5))
        taper = taper * taper * (3.0 - 2.0 * taper)
        rf = _rift_field(float(vx), float(vz))
        vh[v] = base_vh[v] + taper * rf["delta_h"]

    # Light 2-pass smoothing keeps towering crags dramatic while preventing unwalkable sheer cliffs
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
    # 4. COHESIVE GEOLOGICAL PALETTE + RECESSED MAGMA VEINS (Critic #3, #7, #9 FIXED!)
    #    Zero clay/iron_ore/terracotta mosaic; smooth dithered meadow edge; recessed glowing seams!
    # -------------------------------------------------------------------------
    cell_heights: dict[tuple[int, int], float] = {}
    magma_count = 0
    for (x, z) in sorted(editable_cells):
        h_nw = vh[(x, z)]
        h_sw = vh[(x, z + 1)]
        h_se = vh[(x + 1, z + 1)]
        h_ne = vh[(x + 1, z)]
        h_mid = 0.25 * (h_nw + h_sw + h_se + h_ne)
        cell_heights[(x, z)] = h_mid

        y_cell = cell_layer[(x, z)]
        d_nw = max(0, min(16, int(round((h_nw - y_cell) * 16))))
        d_sw = max(0, min(16, int(round((h_sw - y_cell) * 16))))
        d_se = max(0, min(16, int(round((h_se - y_cell) * 16))))
        d_ne = max(0, min(16, int(round((h_ne - y_cell) * 16))))
        if max(d_nw, d_sw, d_se, d_ne) == 0:
            y_cell -= 1
            d_nw = d_sw = d_se = d_ne = 16

        rf = _rift_field(x + 0.5, z + 0.5)
        # Large coherent geological bands (low-frequency noise 0.11 -> 5-8m welded rock strata, zero 1x1 mosaic!)
        strata = _smooth_noise(x, z, scale=0.11, seed=29)
        dither = det_hash(x, 0, z, 777)

        is_magma = False
        if rf["seam"] > 0.36:
            # Glowing HD magma_block strictly recessed at y_cell - 1 (with low 3/16 glowing frame or flush pit!)
            # Wait: full magma_block sits at y_cell (ONLY where slope is flat/deep) so it NEVER juts up as stairs!
            slope_span = max(h_nw, h_sw, h_se, h_ne) - min(h_nw, h_sw, h_se, h_ne)
            if slope_span <= 0.65:
                is_magma = True
                mat = "magma_block"
            else:
                mat = "obsidian"
        elif rf["crust"] > 0.36:
            # Massive dark melted obsidian caldera walls & towering crags + large welded cobblestone outcrops
            if rf["rim"] > 2.2 and strata > 0.32:
                mat = "cobblestone"
            else:
                mat = "obsidian"
        elif rf["crust"] > 0.14:
            # Outer fractured rock & scree skirt (large welded bands of cobblestone & gravel)
            if strata > 0.20:
                mat = "obsidian"
            elif strata > -0.25:
                mat = "cobblestone"
            else:
                mat = "gravel"
        elif rf["scorch"] > 0.30:
            # Scorched ash-earth belt (gravel + coarse_dirt — NO bright beige podzol side faces!)
            mat = "gravel" if strata > 0.15 else "coarse_dirt"
        elif rf["scorch"] > 0.04:
            # Smooth 3-4m dithered transition into green Agroprom grass (ZERO sawtooth color line!)
            p_scorch = (rf["scorch"] - 0.04) / 0.26
            p_scorch = max(0.0, min(1.0, p_scorch + 0.25 * strata))
            mat = "coarse_dirt" if dither < p_scorch else "grass_block"
        else:
            mat = "grass_block"

        for y in range(57, y_cell):
            _set_force(wb, x, y, z, "stone" if y < y_cell - 2 else ("obsidian" if rf["crust"] > 0.35 else "dirt"))

        if is_magma:
            # Recessed glowing fissure floor: magma_block at y_cell - 1 (recessed 0.5-1m below surrounding obsidian!)
            # with air at y_cell -> glowing lava-like seam recessed cleanly inside the dark obsidian crack!
            _set_force(wb, x, y_cell - 1, z, "magma_block")
            _set_force(wb, x, y_cell, z, "air")
            magma_count += 1
        elif (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
            _set_force(wb, x, y_cell, z, mat)
        else:
            _put_coll_force(wb, (x, y_cell, z), mat, "up", (d_nw, d_sw, d_se, d_ne))

        for y in range(y_cell + 1, 86):
            cur = ov.name((x, y, z))
            if cur in AIR or _is_non_terrain_block(cur):
                continue
            _set_force(wb, x, y, z, "air")

        # Organic dead bushes & dry ferns along the dithered singed meadow edge (breaks up boundary line!)
        if mat in ("coarse_dirt", "grass_block") and 0.05 <= rf["scorch"] <= 0.38 and y_cell + 1 < 83:
            if _smooth_noise(x, z, scale=0.32, seed=141) > 0.32 and det_hash(x, y_cell, z, 511) < 0.14:
                _set_force(wb, x, y_cell + 1, z, "dead_bush")

    wb.features["magma_vein_blocks"] = magma_count
    wb.features["editable_terrain_columns"] = len(editable_cells)

    # -------------------------------------------------------------------------
    # 5. NATURAL CHARRED WOOD ACCENTS (Critic #1, #2, #6 FIXED!)
    #    - 1 heroic bent 2x2-base charred tree on west ridge
    #    - 2 splintered charred stumps (buried cleanly, zero podzol pedestals)
    #    - 1 long 8m level fallen charred log with uprooted rootball on flat southern meadow bench
    # -------------------------------------------------------------------------
    if (-5146, 2594) in cell_heights:
        _build_sculpted_charred_tree(wb, -5146, int(math.floor(cell_heights[(-5146, 2594)])), 2594, seed=301)
    if (-5115, 2610) in cell_heights:
        _build_splintered_stump(wb, -5115, int(math.floor(cell_heights[(-5115, 2610)])), 2610, height=3)
    if (-5101, 2583) in cell_heights:
        _build_splintered_stump(wb, -5101, int(math.floor(cell_heights[(-5101, 2583)])), 2583, height=2)

    # Level 8m fallen charred trunk embedded flush into the SW outer bench (-5145..-5138, Z=2626 -> NO dirt step!)
    bench_y = int(math.floor(min(cell_heights.get((x, 2626), 70.0) for x in range(-5145, -5137))))
    _build_level_fallen_trunk(wb, -5145, 2626, bench_y, length=8)

    # Explicitly restore 1-block gap in live northern spruce trunk at (-5162, 74, 2553)
    _set_force(wb, -5162, 74, 2553, "spruce_wood", axis="y")

    return wb


def render_thermal_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=15)

    def pov(x: float, z: float, tx: float, tz: float, ty_off: float, label: str, fov: float = 76.0) -> dict:
        sy, _, _ = _exact_surface(ov, int(round(x)), int(round(z)))
        ty, _, _ = _exact_surface(ov, int(round(tx)), int(round(tz)))
        return {"eye": (x, sy + 1.62, z), "target": (tx, ty + ty_off, tz), "fov": fov, "label": label}

    shots = [
        {"eye": (-5106.0, 84.0, 2624.0), "target": (-5132.0, 68.0, 2594.0), "fov": 68.0, "label": "1. SE Elevated Hero (Towering Crags)"},
        pov(-5108.0, 2617.0, -5130.0, 2594.0, 1.0, "2. Player-POV: SE Approach & Gateway View", fov=76.0),
        pov(-5122.0, 2606.0, -5131.0, 2593.0, 0.5, "3. Player-POV: Inside SE Gateway -> Magma Rift", fov=78.0),
        pov(-5133.0, 2597.0, -5146.0, 2594.0, 3.0, "4. Player-POV: Crater Floor -> West Crag & Snag", fov=78.0),
        pov(-5140.0, 2632.0, -5141.0, 2626.0, 0.5, "5. Player-POV: Level 8m Fallen Log & Dither Edge", fov=74.0),
        {"eye": (-5132.0, 114.0, 2632.0), "target": (-5130.0, 68.0, 2594.0), "fov": 68.0, "label": "6. High Overview (S-Curve Rift & All Borders)"},
    ]
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(ov, hd_assets, (BX0, BX1, 58, 86, BZ0, BZ1))
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "thermal_rift_v2_views.png"
        make_contact_sheet(imgs, cols=2, title="Agroprom — Natural Thermal Rift v2 (Post-Critic Overhaul)").save(sheet_p)

    return {"verify": rep, "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_thermal_rift(view)
        try:
            res = render_thermal_preview(wb, args.preview)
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
        build_thermal_rift,
        apply=args.apply,
        backup_prefix="agroprom-thermal-rift-v2-",
        world_path=args.world,
        description="Overhaul Agroprom Thermal Rift addressing all 10 blind critic findings (dramatic crags, recessed S-curve magma, clean palette)",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
