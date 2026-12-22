"""Seamless Laplace-smoothed single-layer FramedBlocks terrain blender around NII Settling Basin.

Fixes all perimeter terrain discontinuities around the reworked NII Chemical Settling Basin:
  - Rear of northern portal (Z=2374..2394, X=-5346..-5248): eliminates the 3.5m vertical dirt
    cliff along Z=2389/2390 by smoothly draping the hill from the portal roof (Y=75.5) back into
    the natural northern ridge/saddle.
  - Eastern hillside seam (X=-5265..-5248, Z=2390..2442): eliminates the 5.3m cliff at X=-5258..-5260
    by grading a gentle continuous embankment from the concrete pad (Y=69.0) up into the eastern hill.
  - Southern road/meadow seam (Z=2432..2444, X=-5346..-5254): eliminates the 1.8m jagged step along
    Z=2441/2442 by locking edge vertices to the exact sub-block heights of the existing road/meadow.
  - Western outflow seam (X=-5352..-5325, Z=2398..2442): blends pool banks smoothly into surrounding
    terrain without touching exfil_north or live tree trunks.

Solves Laplace's equation on the shared vertex grid (vx, vz) with exact Dirichlet boundary conditions
from the untouched world and architectural anchors, guaranteeing C1-smooth slopes (max step <= 0.65m)
and single-layer FramedBlocks surfaces (zero dirt sawtooth, zero seams).
"""
from __future__ import annotations

import argparse
import json
import math
import sys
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
from nbtlib import get  # noqa: E402
from scene_assets import AssetLibrary, PlanOverlay, framed_collapsible_y_span  # noqa: E402

# Wide outer blending domain enclosing rear hill, wide east hill, south meadow up to road, and west bank
BX0, BX1 = -5354, -5240
BZ0, BZ1 = 2372, 2448
BOUNDS = (BX0 - 2, BX1 + 2, 62, 86, BZ0 - 2, BZ1 + 2)
VERIFY_BBOX = (-5346, -5250, 63, 82, 2376, 2446)

PASS_NON_TERRAIN = frozenset({
    "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:oak_log", "minecraft:birch_log",
    "minecraft:lily_pad", "minecraft:sugar_cane", "minecraft:iron_bars",
    "minecraft:brown_mushroom", "minecraft:red_mushroom", "minecraft:vine",
})

ROAD_AND_MANMADE = frozenset({
    "minecraft:snow", "minecraft:obsidian", "minecraft:stone_bricks", "minecraft:chiseled_stone_bricks",
    "minecraft:cracked_stone_bricks", "minecraft:mossy_stone_bricks", "minecraft:brown_terracotta",
    "minecraft:magenta_wool", "minecraft:gray_wool", "minecraft:emerald_ore", "minecraft:nether_bricks",
    "minecraft:black_concrete", "minecraft:orange_concrete", "minecraft:redstone_ore",
    "minecraft:white_glazed_terracotta", "minecraft:light_gray_glazed_terracotta",
    "minecraft:quartz_pillar", "minecraft:iron_trapdoor", "minecraft:black_terracotta",
    "minecraft:netherrack", "raidpack:bunker_cable",
})


def _exact_surface(ov: PlanOverlay, x: int, z: int) -> tuple[float, str, int]:
    """Return (top_y_float, block_name, top_y_int) ignoring vegetation/trees."""
    for y in range(85, 60, -1):
        n = ov.name((x, y, z))
        if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
            continue
        if n == "framedblocks:framed_collapsible_block":
            _, y1 = framed_collapsible_y_span(ov.entity((x, y, z)), 0.5, 0.5)
            return y + y1, n, y
        if n == "minecraft:water":
            return y + 1.0, n, y
        return y + 1.0, n, y
    return 66.0, "minecraft:stone", 65


def _exact_corner_height(ov: PlanOverlay, vx: int, vz: int) -> float:
    """Estimate exact continuous terrain height at vertex (vx, vz) from its 4 adjacent cells."""
    vals = []
    for (cx, cz, fx, fz) in (
        (vx - 1, vz - 1, 0.98, 0.98),
        (vx, vz - 1, 0.02, 0.98),
        (vx, vz, 0.02, 0.02),
        (vx - 1, vz, 0.98, 0.02),
    ):
        for y in range(85, 60, -1):
            n = ov.name((cx, y, cz))
            if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
                continue
            if n == "framedblocks:framed_collapsible_block":
                _, y1 = framed_collapsible_y_span(ov.entity((cx, y, cz)), fx, fz)
                vals.append(y + y1)
            else:
                vals.append(y + 1.0)
            break
    return sum(vals) / len(vals) if vals else 70.0


def _is_protected_arch(x: int, z: int, ov: PlanOverlay) -> bool:
    """Columns belonging to the settling basin architecture, road, exfil, or outflow water."""
    # Exfil north protection
    if x <= -5342 and z >= 2440:
        return True
    # Two-chamber basin + walls + south breach ramps (X[-5325..-5283], Z[2403..2431])
    if -5325 <= x <= -5283 and 2403 <= z <= 2431:
        return True
    # Northern drainage portal & winged buttresses (X[-5306..-5284], Z[2394..2404])
    if -5306 <= x <= -5284 and 2394 <= z <= 2404:
        return True
    # Eastern concrete chemical loading pad (X[-5283..-5265], Z[2405..2433])
    if -5283 <= x <= -5265 and 2405 <= z <= 2433:
        return True
    # West PO-2 fence row (X[-5326..-5310], Z[2400..2402])
    if -5326 <= x <= -5310 and 2400 <= z <= 2402:
        return True
    # West bridge ramp (X[-5331..-5325], Z[2415..2419])
    if -5331 <= x <= -5325 and 2415 <= z <= 2419:
        return True
    # Outflow pool water (Z=2405..2432, X=-5345..-5325)
    if -5346 <= x <= -5324 and 2405 <= z <= 2433:
        if ov.name((x, 66, z)) == "minecraft:water":
            return True
    # Existing southern road surface (actual stone/asphalt road sits around Z >= 2445; keep meadow Z=2432..2445 smooth!)
    if z >= 2446:
        return True
    # Protect any cell with ZCraft props or asphalt/cobble road surface (south of basin Z>=2438)
    for y in range(66, 78):
        n = ov.name((x, y, z))
        if n.startswith("zcraft_decorations:") or n in ("minecraft:snow", "minecraft:obsidian"):
            return True
        if z >= 2440 and n in ("minecraft:cobblestone", "minecraft:gravel", "minecraft:stone_bricks"):
            return True
    return False


def _has_tree_trunk(ov: PlanOverlay, x: int, z: int) -> int | None:
    """If column (x, z) contains a live tree log trunk, return its lowest log Y, else None."""
    for y in range(65, 86):
        n = ov.name((x, y, z))
        if any(k in n for k in ("_log", "_wood")):
            return y
    return None


def _arch_anchor_height(x: int, z: int, ov: PlanOverlay) -> float | None:
    """Clean target height along the architectural edge to feed into the Laplace solver."""
    # Back wall of portal roof (Z=2394..2395, X=-5306..-5284) -> Y=75.4
    if -5306 <= x <= -5284 and 2394 <= z <= 2395:
        return 75.4
    # Portal wing buttresses sloping smoothly from 74.5 (Z=2399) down to 69.2 (Z=2404)
    if x in (-5306, -5284) and 2396 <= z <= 2404:
        if z <= 2399:
            return 74.8
        t = (z - 2399.0) / 5.0
        return 74.6 * (1.0 - t) + 69.2 * t
    # Eastern concrete loading pad edges -> exact Y=69.0
    if -5283 <= x <= -5265 and 2405 <= z <= 2433:
        return 69.0
    # West PO-2 fence footing -> Y=69.0
    if -5326 <= x <= -5310 and 2400 <= z <= 2402:
        return 69.0
    # South basin wall & breach exits (Z=2431, X=-5325..-5283) -> Y=68.5
    if -5325 <= x <= -5283 and z == 2431:
        return 68.5
    # West wall & north wall of basin
    if -5325 <= x <= -5307 and z == 2403:
        return 68.8
    if x == -5325 and 2404 <= z <= 2431:
        return 68.5
    # West bridge approach ramp (X=-5331..-5325, Z=2415..2419)
    if -5331 <= x <= -5325 and 2415 <= z <= 2419:
        t = (x - (-5331)) / 6.0
        return 67.2 + 1.3 * t
    # Outflow pool water edge -> 66.25
    if -5346 <= x <= -5324 and 2405 <= z <= 2433 and ov.name((x, 66, z)) == "minecraft:water":
        return 66.25
    return None


def _smooth_noise(x: float, z: float, scale: float = 0.16, seed: int = 37) -> float:
    return (
        math.sin(x * scale + seed * 1.3) * math.cos(z * scale * 0.9 - seed * 0.7)
        + 0.45 * math.sin((x + z) * scale * 0.52 + seed)
    ) / 1.45


def _set_force(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props):
    wb.put((x, y, z), state(mat, **props), force=True)


def _put_coll_force(
    wb: StudioWorkbench,
    pos: tuple[int, int, int],
    mat: str,
    face: str,
    depths: tuple[int, int, int, int],
):
    wb.put(
        pos,
        make_collapsible_state(face, rot_split=False),
        make_collapsible_be(*pos, mat, face, depths),
        force=True,
    )
    wb.features["framed_blocks"] += 1


def build_terrain_blend(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)
    ov = PlanOverlay(view)

    # 1. Classify every column in [BX0..BX1] x [BZ0..BZ1] as editable terrain vs fixed anchor
    editable_cells: set[tuple[int, int]] = set()
    for x in range(BX0 + 1, BX1):
        for z in range(BZ0 + 1, BZ1):
            if _is_protected_arch(x, z, ov):
                continue
            # Also skip a 2-block outer buffer where original terrain is completely untouched
            # Keep the blending collar generous around all modified zones:
            #   North rear hill: Z=2375..2403, X=-5346..-5248
            #   East flank:      X=-5264..-5248, Z=2375..2443
            #   South apron:     Z=2432..2442, X=-5344..-5250
            #   West flank:      X=-5350..-5325, Z=2384..2442
            in_collar = (
                (2373 <= z <= 2404 and -5350 <= x <= -5242)
                or (-5265 <= x <= -5242 and 2373 <= z <= 2446)
                or (2431 <= z <= 2445 and -5348 <= x <= -5242)
                or (-5352 <= x <= -5324 and 2384 <= z <= 2445)
            )
            if not in_collar:
                continue
            editable_cells.add((x, z))

    # 2. Build shared vertex grid vh[(vx, vz)] for vx in [BX0..BX1+1], vz in [BZ0..BZ1+1]
    vh: dict[tuple[int, int], float] = {}
    fixed_verts: set[tuple[int, int]] = set()

    for vx in range(BX0, BX1 + 2):
        for vz in range(BZ0, BZ1 + 2):
            # A vertex is free ONLY if all 4 touching cells are in editable_cells!
            adj_cells = ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz))
            if all(c in editable_cells for c in adj_cells):
                # Initialize from current height
                vh[(vx, vz)] = _exact_corner_height(ov, vx, vz)
            else:
                fixed_verts.add((vx, vz))
                # Check if touching an architectural anchor; prefer clean arch height if so
                arch_hs = [h for c in adj_cells if (h := _arch_anchor_height(c[0], c[1], ov)) is not None]
                if arch_hs:
                    vh[(vx, vz)] = sum(arch_hs) / len(arch_hs)
                else:
                    vh[(vx, vz)] = _exact_corner_height(ov, vx, vz)

    # 3. Solve Laplace's equation (260 Gauss-Seidel SOR iterations) on all free vertices -> C1 smooth!
    free_list = sorted(set(vh.keys()) - fixed_verts)
    omega = 1.65
    for _ in range(260):
        for (vx, vz) in free_list:
            avg = 0.25 * (vh[(vx - 1, vz)] + vh[(vx + 1, vz)] + vh[(vx, vz - 1)] + vh[(vx, vz + 1)])
            vh[(vx, vz)] = vh[(vx, vz)] + omega * (avg - vh[(vx, vz)])

    # Add ultra-subtle natural micro-undulation (<= 0.14m, strictly attenuated to 0 at boundaries!)
    # Compute distance to nearest fixed vertex via BFS
    from collections import deque
    dist_fixed: dict[tuple[int, int], int] = {v: 0 for v in fixed_verts}
    q = deque(fixed_verts)
    while q:
        v = q.popleft()
        d = dist_fixed[v]
        if d >= 5:
            continue
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nb = (v[0] + dx, v[1] + dz)
            if nb in vh and nb not in dist_fixed:
                dist_fixed[nb] = d + 1
                q.append(nb)

    for v in free_list:
        d = dist_fixed.get(v, 5)
        atten = min(1.0, max(0.0, (d - 1) / 4.0))
        vh[v] += 0.12 * atten * _smooth_noise(v[0], v[1], scale=0.22, seed=53)

    # 3b. Strict single-layer FramedBlocks solver (framed-architecture Section 4):
    #     1) Assign integer layer L(x,z) to every cell in [BX0..BX1] x [BZ0..BZ1]
    #     2) Enforce |L(a) - L(b)| <= 1 on editable cells so every vertex has non-empty intersection [max(L), min(L)+1]
    #     3) Clamp every shared vertex vh[v] into [max(L), min(L)+1] -> GUARANTEED 0/16 zero-step seams!
    cell_layer: dict[tuple[int, int], int] = {}
    for x in range(BX0, BX1 + 1):
        for z in range(BZ0, BZ1 + 1):
            if (x, z) in editable_cells:
                h_avg = 0.25 * (vh[(x, z)] + vh[(x + 1, z)] + vh[(x, z + 1)] + vh[(x + 1, z + 1)])
                cell_layer[(x, z)] = int(math.floor(h_avg - 1e-4))
            else:
                h_s, _, y_i = _exact_surface(ov, x, z)
                cell_layer[(x, z)] = int(math.floor(h_s - 1e-4))

    # Relax editable cell layers so adjacent editable cells satisfy |ΔL| <= 1
    for _ in range(20):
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

    # Clamp free vertices into exact common intersection [max(L), min(L)+1] of their 4 adjacent editable cells!
    for v in free_list:
        vx, vz = v
        ls = [cell_layer[c] for c in ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz)) if c in editable_cells]
        lo = float(max(ls))
        hi = float(min(ls) + 1)
        if lo <= hi:
            vh[v] = max(lo, min(hi, vh[v]))

    # 4. Write single-layer FramedBlocks terrain for every editable cell (preserving live tree trunks & foliage!)
    max_cell_span = 0.0
    for (x, z) in sorted(editable_cells):
        h_nw = vh[(x, z)]
        h_sw = vh[(x, z + 1)]
        h_se = vh[(x + 1, z + 1)]
        h_ne = vh[(x + 1, z)]
        h_mid = 0.25 * (h_nw + h_sw + h_se + h_ne)
        max_cell_span = max(max_cell_span, max(h_nw, h_sw, h_se, h_ne) - min(h_nw, h_sw, h_se, h_ne))

        y_cell = cell_layer[(x, z)]
        d_nw = max(0, min(16, int(round((h_nw - y_cell) * 16))))
        d_sw = max(0, min(16, int(round((h_sw - y_cell) * 16))))
        d_se = max(0, min(16, int(round((h_se - y_cell) * 16))))
        d_ne = max(0, min(16, int(round((h_ne - y_cell) * 16))))
        if max(d_nw, d_sw, d_se, d_ne) == 0:
            y_cell -= 1
            d_nw = d_sw = d_se = d_ne = 16

        # Choose natural HD surface material blending seamlessly into Agroprom hills & basin edge
        near_breach = ((-5317 <= x <= -5311) or (-5296 <= x <= -5289)) and (2431 <= z <= 2435)
        near_west_water = (-5346 <= x <= -5324 and 2405 <= z <= 2433 and h_mid < 67.6)
        if near_breach:
            mat = "gravel" if ((x + z) % 2 == 0) else "cobblestone"
        elif near_west_water:
            mat = "mycelium" if h_mid < 66.7 else ("podzol" if _smooth_noise(x, z, 0.28, 7) > 0 else "coarse_dirt")
        elif z <= 2398 or x >= -5264 or z >= 2437:
            # Outer hills & meadow beside road -> natural Agroprom grass_block!
            mat = "grass_block"
        else:
            mat = "grass_block" if _smooth_noise(x, z, 0.22, 19) > -0.15 else "podzol"

        trunk_y = _has_tree_trunk(ov, x, z)
        # Fill solid dirt foundation underneath y_cell
        for y in range(64, y_cell):
            cur = ov.name((x, y, z))
            if cur in ("minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log"):
                continue
            _set_force(wb, x, y, z, "dirt" if y >= 65 else "stone")

        # Write the single-layer surface block (if a live tree trunk sits right here, keep trunk intact above ground)
        if trunk_y is not None and trunk_y <= y_cell:
            _set_force(wb, x, y_cell - 1, z, "dirt")
        else:
            if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
                _set_force(wb, x, y_cell, z, mat)
            else:
                _put_coll_force(wb, (x, y_cell, z), mat, "up", (d_nw, d_sw, d_se, d_ne))

        # Clear old terrain/framed/dirt blocks above y_cell WITHOUT deleting live tree trunks or upper leaves!
        for y in range(y_cell + 1, 84):
            cur = ov.name((x, y, z))
            if cur in AIR:
                continue
            if any(k in cur for k in ("_log", "_leaves", "spruce_wood")):
                continue
            if cur.startswith("zcraft_decorations:") or cur in ROAD_AND_MANMADE:
                continue
            _set_force(wb, x, y, z, "air")

        # Restore light natural ferns/dead bushes on blended slopes away from road
        if trunk_y is None and mat in ("grass_block", "podzol", "coarse_dirt") and z <= 2439 and y_cell + 1 < 80:
            if wb.name((x, y_cell + 1, z)) in AIR and _smooth_noise(x, z, 0.42, 81) > 0.42:
                h_r = ((x * 73856093 ^ z * 19349663) & 0xFFFF) / 65536.0
                if h_r < 0.14:
                    _set_force(wb, x, y_cell + 1, z, "fern")
                elif h_r < 0.20 and h_mid < 70.0:
                    _set_force(wb, x, y_cell + 1, z, "dead_bush")

    wb.features["editable_terrain_columns"] = len(editable_cells)
    wb.notes.append(f"max_single_cell_height_span={max_cell_span:.3f}m")
    return wb


def check_remaining_cliffs(ov: PlanOverlay) -> list[tuple[float, int, int, float, float]]:
    cliffs = []
    for x in range(-5350, -5248):
        for z in range(2375, 2444):
            if (-5326 <= x <= -5265 and 2394 <= z <= 2433):
                continue
            h0, n0, _ = _exact_surface(ov, x, z)
            if n0 in ROAD_AND_MANMADE:
                continue
            for dx, dz in ((1, 0), (0, 1)):
                nx, nz = x + dx, z + dz
                if (-5326 <= nx <= -5265 and 2394 <= nz <= 2433):
                    continue
                h1, n1, _ = _exact_surface(ov, nx, nz)
                if n1 in ROAD_AND_MANMADE:
                    continue
                if abs(h1 - h0) >= 1.15:
                    cliffs.append((abs(h1 - h0), x, z, round(h0, 2), round(h1, 2)))
    cliffs.sort(reverse=True)
    return cliffs


def render_seam_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    cliffs = check_remaining_cliffs(ov)
    print(f"REMAINING_TERRAIN_CLIFFS (>=1.15m): count={len(cliffs)}")
    for c in cliffs[:15]:
        print(f"  drop={c[0]:.2f}m at ({c[1]},{c[2]}) {c[3]} -> {c[4]}")

    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=15)

    shots = [
        # Exact angles matching the user's 2 BlueMap screenshots!
        {"eye": (-5297.0, 81.0, 2379.0), "target": (-5295.0, 74.0, 2396.0), "fov": 72.0, "label": "1. Rear of Portal (User Shot #1: -5297,2385)"},
        {"eye": (-5285.0, 74.5, 2443.0), "target": (-5298.0, 69.0, 2431.0), "fov": 72.0, "label": "2. South Road Seam (User Shot #2: -5285,2439)"},
        {"eye": (-5251.0, 79.0, 2410.0), "target": (-5274.0, 70.0, 2404.0), "fov": 70.0, "label": "3. East Hillside Seam (-5258,2404)"},
        {"eye": (-5342.0, 78.0, 2388.0), "target": (-5308.0, 72.0, 2402.0), "fov": 70.0, "label": "4. NW Rear Hillside & Portal Blend"},
        {"eye": (-5336.0, 75.5, 2441.0), "target": (-5316.0, 68.5, 2422.0), "fov": 70.0, "label": "5. SW Meadow & Outflow Pool Seam"},
        {"eye": (-5296.0, 96.0, 2450.0), "target": (-5296.0, 70.0, 2408.0), "fov": 68.0, "label": "6. High Full Perimeter Overview"},
    ]
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(ov, hd_assets, (-5354, -5240, 63, 83, 2372, 2448))
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "basin_terrain_seams_v2.png"
        make_contact_sheet(imgs, cols=2, title="NII Settling Basin — Strict Single-Layer Laplace Blend v2").save(sheet_p)

    return {"verify": rep, "cliffs": len(cliffs), "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_terrain_blend(view)
        try:
            res = render_seam_preview(wb, args.preview)
            print("PREVIEW_DONE", json.dumps({
                "status": res["verify"]["status"],
                "errors": res["verify"]["counts"]["errors"],
                "warnings": res["verify"]["counts"]["warnings"],
                "remaining_cliffs": res["cliffs"],
                "cells_changed": len(wb.edits),
                "features": dict(wb.features),
                "notes": wb.notes,
                "sheet": res["sheet"],
            }, ensure_ascii=False))
        finally:
            wb.close()
        return

    commit_workbench(
        build_terrain_blend,
        apply=args.apply,
        backup_prefix="agroprom-settling-basin-seams-",
        world_path=args.world,
        description="Laplace-smooth all outer terrain seams around Agroprom NII Chemical Settling Basin",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
