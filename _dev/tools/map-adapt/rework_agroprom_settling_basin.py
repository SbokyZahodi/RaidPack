"""Rework Agroprom Arch-Anomaly #1: NII Agroprom Chemical Settling Basin (anomaly_zone_kissel).

Iteration 2 — incorporates all 11 findings from the independent blind critic:
  1. Hollow, cleanly cut rusted discharge pipes (zero inverted bottom fins, zero black plug)
     supported by solid concrete/steel saddle piers in the eastern basin floor (Z=2406..2407).
  2. Removed floating wall-only BIOHAZARD sign and bright Chinese-labeled yellow drums;
     replaced with authentic rusted Soviet drums, IBC tank, fuel cans, pallets, pipes,
     spill stains, and grounded cable-fed pump bay.
  3. Clean broken catwalk bridge: intact railings on west level span with closed bar ends
     (zero 1-block gap, zero isolated railing island on collapsed dip), thinner steel beam
     silhouette on snapped slope, and a tilted/broken concrete support pier in the water.
  4. Northern hillside genuinely envelops the portal back & NW/NE flanks (Y=75..77 ridge +
     single-layer FramedBlocks embankments, zero 4-step turf staircase, removed oak_log spike,
     unified PO-2 fence footing at Y=69 without accordion overhang).
  5. Smooth continuous FramedBlocks rubble ramps out of both south breaches (zero 1-block vertical
     curb, removed stray podzol block).
  6. Smooth single-layer FramedBlocks shorelines around the western outflow pool, asymmetric
     west approach, removed boxy T-shaped dead sticks.
  7. Organic wavy southern embankment with clustered ferns/reeds instead of a straight line.
"""
from __future__ import annotations

import argparse
import copy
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
    det_hash,
    make_collapsible_be,
    make_collapsible_state,
)
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from gpu_inspector import (  # noqa: E402
    CadOverlayData,
    GpuInspector,
    build_gpu_mesh,
    make_contact_sheet,
    render_cutaway_sheet,
)
from map_verify import print_verify_summary  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import AssetLibrary, framed_camo_state  # noqa: E402

BOUNDS = (-5360, -5254, 62, 84, 2384, 2454)
VERIFY_BBOX = (-5346, -5264, 63, 78, 2392, 2442)


def is_protected_exfil(x: int, z: int) -> bool:
    return x <= -5342 and z >= 2440


def _smooth_noise(x: float, z: float, scale: float = 0.16, seed: int = 11) -> float:
    return (
        math.sin(x * scale + seed * 1.3) * math.cos(z * scale * 0.9 - seed * 0.7)
        + 0.5 * math.sin((x + z) * scale * 0.55 + seed)
        + 0.35 * math.cos((x - z) * scale * 1.15 - seed * 2.1)
    ) / 1.85


def _hd_soil_for(x: int, y: int, z: int, *, wet: bool = False, edge: bool = False) -> str:
    n = _smooth_noise(x, z, scale=0.20, seed=7)
    n2 = _smooth_noise(x, z, scale=0.38, seed=29)
    if wet:
        if n > 0.20:
            return "mycelium"
        if n > -0.20:
            return "clay" if n2 > 0.15 else "podzol"
        return "red_sand"
    if edge:
        if n > 0.28:
            return "podzol"
        if n > -0.18:
            return "coarse_dirt"
        if n > -0.48:
            return "dirt"
        return "gravel"
    return "grass_block" if n > 0.18 else ("coarse_dirt" if n > -0.25 else "podzol")


def _concrete_wall_mat(x: int, y: int, z: int, *, base_y: int = 67) -> str:
    n = _smooth_noise(x, z, scale=0.30, seed=19)
    if y <= base_y:
        if n > 0.25:
            return "netherrack"
        if n > -0.25:
            return "clay"
        return "black_terracotta"
    if y == base_y + 1:
        if n > 0.38:
            return "clay"
        if n > -0.20:
            return "stone_bricks"
        return "cobblestone" if n < -0.50 else "stone"
    if n > 0.42:
        return "mossy_cobblestone"
    if n > -0.25:
        return "stone_bricks"
    return "chiseled_stone_bricks"


def _pad_slab_mat(x: int, z: int) -> str:
    n = _smooth_noise(x, z, scale=0.18, seed=41)
    n2 = _smooth_noise(x, z, scale=0.42, seed=73)
    # Chemical spill stains around barrel storage (-5277..-5272, 2412..2418) & basin edge
    d_spill = math.hypot(x - (-5275.0), z - 2415.0)
    if d_spill < 3.4:
        return "black_terracotta" if d_spill < 1.8 else "clay"
    if x <= -5281 and n2 > -0.15:
        return "clay"
    if n > 0.48:
        return "mossy_cobblestone"
    if n > 0.22:
        return "cobblestone" if n2 > 0.25 else "stone"
    if n < -0.38:
        return "clay"
    return "stone_bricks"


def _set_force(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props):
    wb.put((x, y, z), state(mat, **props), force=True)


def _put_coll_force(
    wb: StudioWorkbench,
    pos: tuple[int, int, int],
    mat: str,
    face: str,
    depths: tuple[int, int, int, int],
    *,
    rot_split: bool = False,
    camo_props: dict[str, str] | None = None,
):
    wb.put(
        pos,
        make_collapsible_state(face, rot_split=rot_split),
        make_collapsible_be(*pos, mat, face, depths, props=camo_props),
        force=True,
    )
    wb.features["framed_blocks"] += 1


def _clear_column_above(wb: StudioWorkbench, x: int, z: int, y_from: int, y_to: int = 82):
    for y in range(y_from, y_to + 1):
        cur = wb.name((x, y, z))
        if cur not in AIR:
            _set_force(wb, x, y, z, "air")


def _surface_y_orig(view: WorldView, x: int, z: int) -> int:
    for y in range(83, 61, -1):
        n = get(view.block((x, y, z)), "Name")
        if n not in AIR and n not in (
            "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
            "minecraft:dead_bush", "minecraft:spruce_leaves", "minecraft:spruce_wood",
            "minecraft:oak_log", "minecraft:oak_leaves",
            "minecraft:lily_pad", "minecraft:light", "minecraft:brown_mushroom", "minecraft:red_mushroom",
        ):
            return y
    return 67


def _apply_single_layer_terrain(
    wb: StudioWorkbench,
    x0: int,
    x1: int,
    z0: int,
    z1: int,
    height_fn,
    mat_fn,
    *,
    skip_fn=None,
):
    """Single-layer FramedBlocks continuous terrain solver (zero dirt-sawtooth, zero cubic stairs!)."""
    # Precompute continuous heights at vertex grid (vx, vz) for vx in [x0..x1+1], vz in [z0..z1+1]
    vh: dict[tuple[int, int], float] = {}
    for vx in range(x0, x1 + 2):
        for vz in range(z0, z1 + 2):
            vh[(vx, vz)] = float(height_fn(vx, vz))

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if skip_fn and skip_fn(x, z):
                continue
            # Corner heights: NW(x,z), SW(x,z+1), SE(x+1,z+1), NE(x+1,z)
            h_nw = vh[(x, z)]
            h_sw = vh[(x, z + 1)]
            h_se = vh[(x + 1, z + 1)]
            h_ne = vh[(x + 1, z)]
            h_max = max(h_nw, h_sw, h_se, h_ne)
            h_min = min(h_nw, h_sw, h_se, h_ne)
            y_cell = int(math.floor(h_max - 0.001))
            # Solid dirt/stone underneath y_cell
            for y in range(64, y_cell):
                _set_force(wb, x, y, z, "dirt" if y >= 65 else "stone")
            mat = mat_fn(x, y_cell, z, 0.25 * (h_nw + h_sw + h_se + h_ne))
            d_nw = max(1, min(16, int(round((h_nw - y_cell) * 16))))
            d_sw = max(1, min(16, int(round((h_sw - y_cell) * 16))))
            d_se = max(1, min(16, int(round((h_se - y_cell) * 16))))
            d_ne = max(1, min(16, int(round((h_ne - y_cell) * 16))))
            if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
                _set_force(wb, x, y_cell, z, mat)
            else:
                _put_coll_force(wb, (x, y_cell, z), mat, "up", (d_nw, d_sw, d_se, d_ne))
            _clear_column_above(wb, x, z, y_cell + 1, 82)


def build_settling_basin(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)

    # -------------------------------------------------------------------------
    # 0. GLOBAL SWEEP: Eliminate 100% of vanilla 16x16 mud/moss, legacy lights, & stray logs
    # -------------------------------------------------------------------------
    cleaned_vanilla = 0
    cleaned_lights = 0
    for x in range(-5358, -5255):
        for z in range(2385, 2452):
            if is_protected_exfil(x, z):
                continue
            for y in range(62, 83):
                p = (x, y, z)
                cur = wb.name(p)
                if cur in ("minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:spruce_leaves", "minecraft:oak_log", "minecraft:oak_leaves"):
                    if -5348 <= x <= -5260 and 2389 <= z <= 2442:
                        wb.allow_protected.add(p)
                if cur == "minecraft:light":
                    _set_force(wb, x, y, z, "air")
                    cleaned_lights += 1
                elif cur in ("minecraft:mud", "minecraft:moss_block", "minecraft:moss_carpet", "minecraft:rooted_dirt"):
                    wet = (y <= 67) or (wb.name((x, y + 1, z)) == "minecraft:water")
                    _set_force(wb, x, y, z, _hd_soil_for(x, y, z, wet=wet, edge=not wet))
                    cleaned_vanilla += 1
                elif cur == "minecraft:soul_sand" and y >= 68:
                    _set_force(wb, x, y, z, _hd_soil_for(x, y, z, wet=False, edge=True))
                elif cur.startswith("framedblocks:"):
                    be = view.entities.get(p)
                    cname, _ = framed_camo_state(be)
                    if cname in ("minecraft:mud", "minecraft:moss_block"):
                        new_be = copy.deepcopy(be)
                        rep = _hd_soil_for(x, y, z, wet=False, edge=True)
                        new_be["camo"][1]["state"][1]["Name"] = (8, "minecraft:" + rep)
                        wb.put(p, view.block(p), new_be, force=True)
                        cleaned_vanilla += 1
    wb.features["vanilla_blocks_replaced"] = cleaned_vanilla
    wb.features["legacy_lights_removed"] = cleaned_lights

    # Remove old props, old structures, and boxy T-shaped dead sticks inside the full working zone
    for x in range(-5346, -5262):
        for z in range(2390, 2441):
            for y in range(65, 83):
                p = (x, y, z)
                cur = wb.name(p)
                if cur.startswith("zcraft_decorations:") and not cur.endswith(":collision_proxy"):
                    wb.remove_zcraft_prop(p)
                elif cur == "zcraft_decorations:collision_proxy":
                    _set_force(wb, x, y, z, "air")
                elif cur in (
                    "minecraft:spruce_wood", "minecraft:oak_log", "minecraft:dead_bush",
                    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:lily_pad",
                    "minecraft:brown_mushroom", "minecraft:red_mushroom",
                    "minecraft:iron_bars", "minecraft:iron_trapdoor", "minecraft:white_glazed_terracotta",
                    "minecraft:light_gray_glazed_terracotta", "minecraft:orange_concrete",
                    "minecraft:cracked_stone_bricks", "minecraft:mossy_stone_bricks",
                    "minecraft:chiseled_stone_bricks", "minecraft:stone_bricks",
                    "minecraft:brown_terracotta", "minecraft:magenta_wool", "minecraft:emerald_ore",
                    "minecraft:nether_bricks", "minecraft:black_concrete", "minecraft:redstone_ore",
                    "minecraft:dropper", "minecraft:quartz_pillar", "minecraft:gray_wool",
                    "raidpack:bunker_cable",
                ):
                    _set_force(wb, x, y, z, "air")

    # -------------------------------------------------------------------------
    # 1. TWO-CHAMBER CONCRETE SETTLING BASIN (X[-5324..-5284], Z[2404..2430])
    # -------------------------------------------------------------------------
    BX0, BX1 = -5324, -5284
    BZ0, BZ1 = 2404, 2430
    DIV_X0, DIV_X1 = -5306, -5304
    FLOOR_Y = 65
    WATER_Y = 66

    for x in range(BX0, BX1 + 1):
        for z in range(BZ0, BZ1 + 1):
            _set_force(wb, x, FLOOR_Y - 1, z, "stone")
            _clear_column_above(wb, x, z, FLOOR_Y, 79)

            in_east = (DIV_X1 + 1 <= x <= BX1 - 1) and (BZ0 + 1 <= z <= BZ1 - 1)
            in_west = (BX0 + 1 <= x <= DIV_X0 - 1) and (BZ0 + 1 <= z <= BZ1 - 1)
            if in_east or in_west:
                d_pipe1 = math.hypot(x - (-5300), z - 2409)
                d_pipe2 = math.hypot(x - (-5290), z - 2411)
                if min(d_pipe1, d_pipe2) < 3.6:
                    fl_mat = "mycelium" if _smooth_noise(x, z, 0.45, 3) > -0.2 else "clay"
                else:
                    n = _smooth_noise(x, z, 0.25, 13)
                    fl_mat = "clay" if n > 0.15 else ("mycelium" if n < -0.25 else "netherrack")
                _set_force(wb, x, FLOOR_Y, z, fl_mat)

                bar_n = _smooth_noise(x, z, 0.22, 55)
                near_south_breach = (z >= BZ1 - 2) and ((-5317 <= x <= -5311) or (-5296 <= x <= -5289))
                near_west_breach = (x <= BX0 + 3) and (2410 <= z <= 2423)
                if near_south_breach:
                    # Gentle underwater rubble toe transitioning into south breach ramp
                    _set_force(wb, x, FLOOR_Y, z, "cobblestone")
                    _set_force(wb, x, WATER_Y, z, "water", level="0")
                elif near_west_breach:
                    _set_force(wb, x, WATER_Y, z, "water", level="0")
                elif (x in (BX0 + 1, BX1 - 1, DIV_X0 - 1, DIV_X1 + 1) or z in (BZ0 + 1, BZ1 - 1)) and bar_n > 0.38:
                    _set_force(wb, x, WATER_Y, z, "clay" if bar_n > 0.55 else "coarse_dirt")
                else:
                    _set_force(wb, x, WATER_Y, z, "water", level="0")

    def build_wall_column(x: int, z: int, top_y: int, *, cracked: bool = False):
        _set_force(wb, x, FLOOR_Y - 1, z, "stone")
        for y in range(FLOOR_Y, top_y + 1):
            _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=66))
        if cracked:
            d_base = 8 + int((det_hash(x, top_y, z, 71) - 0.5) * 6)
            d_base = max(4, min(14, d_base))
            d2 = max(3, min(15, d_base + int((det_hash(x, top_y, z, 72) - 0.5) * 6)))
            _put_coll_force(wb, (x, top_y + 1, z), _concrete_wall_mat(x, top_y + 1, z, base_y=66), "up", (d_base, d2, d2, d_base))

    # North wall (Z=2403..2404)
    for x in range(BX0 - 1, BX1 + 2):
        for z in (BZ0 - 1, BZ0):
            build_wall_column(x, z, 68, cracked=(z == BZ0 and (x < -5307 or x > -5283)))

    # East wall (X=BX1..BX1+1)
    for z in range(BZ0, BZ1 + 1):
        if 2415 <= z <= 2419:
            for x in (BX1, BX1 + 1):
                for y in range(FLOOR_Y, 68):
                    _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=66))
            continue
        for x in (BX1, BX1 + 1):
            build_wall_column(x, z, 68, cracked=(x == BX1 and det_hash(x, 69, z, 12) > 0.35))

    # South wall (Z=BZ1..BZ1+1) — TWO SMOOTH CONTINUOUS SLOPED RUBBLE RAMPS (Critic #5: zero 1-block curb!)
    for x in range(BX0 - 1, BX1 + 2):
        if (-5316 <= x <= -5312) or (-5295 <= x <= -5290):
            # Continuous gentle ramp from basin water floor (Z=2429 Y=66.0) -> Z=2430 (66.3..67.0) ->
            # Z=2431 (67.0..67.8) -> Z=2432 (67.8..68.6) -> south plateau Y=69!
            rmat = "cobblestone" if (x % 2 == 0) else "gravel"
            _set_force(wb, x, 65, BZ1 - 1, "clay")
            _put_coll_force(wb, (x, 66, BZ1 - 1), "gravel", "up", (4, 10, 10, 4))
            _set_force(wb, x, 65, BZ1, "clay")
            _set_force(wb, x, 66, BZ1, "cobblestone")
            _put_coll_force(wb, (x, 67, BZ1), rmat, "up", (2, 10, 10, 2))
            _set_force(wb, x, 66, BZ1 + 1, "stone")
            _set_force(wb, x, 67, BZ1 + 1, "cobblestone")
            _put_coll_force(wb, (x, 68, BZ1 + 1), rmat, "up", (4, 13, 13, 4))
            _clear_column_above(wb, x, BZ1, 68, 75)
            _clear_column_above(wb, x, BZ1 + 1, 69, 75)
            continue
        near_breach = x in (-5317, -5311, -5296, -5289)
        for z in (BZ1, BZ1 + 1):
            top = 67 if near_breach else 68
            build_wall_column(x, z, top, cracked=True)
            # Explicitly clear above wall coping so no stray podzol block ever remains at (-5289, 69, 2431)!
            _clear_column_above(wb, x, z, top + 2, 75)

    # West wall (X=BX0-1..BX0) — asymmetric jagged breach into western silt outflow pool
    for z in range(BZ0, BZ1 + 1):
        if (2410 <= z <= 2414) or (2420 <= z <= 2424):
            for x in (BX0 - 1, BX0):
                _set_force(wb, x, FLOOR_Y, z, "mycelium" if z % 2 == 0 else "clay")
                _set_force(wb, x, WATER_Y, z, "water", level="0")
            continue
        if 2415 <= z <= 2419:
            for x in (BX0 - 1, BX0):
                for y in range(FLOOR_Y, 70):
                    _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=66))
            continue
        for x in (BX0 - 1, BX0):
            top = 67 if z in (2409, 2425) else 68
            build_wall_column(x, z, top, cracked=True)

    # Central divider wall (X=-5306..-5304, Z=2405..2429)
    for z in range(BZ0 + 1, BZ1):
        if 2422 <= z <= 2426:
            for x in range(DIV_X0, DIV_X1 + 1):
                _set_force(wb, x, FLOOR_Y, z, "clay")
                _set_force(wb, x, WATER_Y, z, "water", level="0")
            continue
        if 2415 <= z <= 2419:
            for x in range(DIV_X0, DIV_X1 + 1):
                for y in range(FLOOR_Y, 70):
                    _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=66))
            continue
        for x in range(DIV_X0, DIV_X1 + 1):
            top = 67 if z in (2421, 2427) else 68
            build_wall_column(x, z, top, cracked=(x == DIV_X0 + 1))

    # -------------------------------------------------------------------------
    # 2. NORTHERN HILLSIDE ENVELOPING PORTAL + SMOOTH NE/NW EMBANKMENTS (Critic #4!)
    # -------------------------------------------------------------------------
    PX0, PX1 = -5304, -5286
    PZ_BACK, PZ_FACE = 2394, 2399

    # 2a. Smooth CONTINUOUS single-layer FramedBlocks hillside wrapping tightly behind & beside portal!
    # Zero step discontinuities at Z=2395 or X=-5306: aligns cleanly with wing buttresses (Y=74 at Z=2399 -> Y=69 at Z=2404)!
    def north_hill_height(vx: float, vz: float) -> float:
        n = 0.25 * _smooth_noise(vx, vz, scale=0.16, seed=91)
        ix = int(max(-5334, min(-5258, round(vx))))
        iz = int(max(2389, min(2405, round(vz))))
        orig = float(_surface_y_orig(view, ix, iz))

        # Smooth continuous Z slope from Y=75.6 at Z<=2394 down to Y=68.8 at Z=2404 (follows buttress wing!)
        tz = max(0.0, min(1.0, (vz - 2394.0) / 10.0))
        base_slope = 75.5 * (1.0 - tz) + 68.8 * tz + n

        # Gentle lateral taper towards original surrounding hillside at far edges X=-5332 and X=-5258
        edge_w = max(0.0, min(1.0, (vx - (-5332.0)) / 9.0))
        edge_e = max(0.0, min(1.0, (-5258.0 - vx) / 7.0))
        edge_n = max(0.0, min(1.0, (vz - 2390.0) / 4.0))
        w = edge_w * edge_e * (edge_n if vz < 2394.0 else 1.0)
        return orig * (1.0 - w) + base_slope * w

    _apply_single_layer_terrain(
        wb, -5332, -5258, 2390, 2404,
        north_hill_height,
        lambda x, y, z, h: "grass_block" if h >= 71.2 else _hd_soil_for(x, y, z, wet=False, edge=True),
        skip_fn=lambda x, z: (-5306 <= x <= -5284 and z >= 2395),
    )

    # 2b. Portal concrete monolith (Y=66..75) embedded INSIDE the hill mass!
    for x in range(PX0 - 2, PX1 + 3):
        for z in range(PZ_BACK, PZ_FACE + 1):
            _clear_column_above(wb, x, z, 75, 82)
            for y in range(FLOOR_Y, 75):
                if z < PZ_FACE:
                    _set_force(wb, x, y, z, "stone_bricks")
                else:
                    if PX0 <= x <= PX1:
                        if y == 74:
                            _set_force(wb, x, y, z, "magenta_wool")
                        elif y == 72 and (PX0 + 1 <= x <= PX1 - 1):
                            _set_force(wb, x, y, z, "emerald_ore")
                        elif y <= 67:
                            _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=67))
                        else:
                            _set_force(wb, x, y, z, "gray_wool" if (x % 3 == 0) else "stone_bricks")
                    else:
                        _set_force(wb, x, y, z, "magenta_wool" if y >= 72 else "stone_bricks")
        # Earth turf cap creeping over back half of portal roof (Z=2394..2396) so portal merges seamlessly into hill!
        for z in (2394, 2395, 2396):
            h_cap = 16 if z == 2394 else (12 if z == 2395 else 6)
            _put_coll_force(wb, (x, 75, z), "grass_block" if z == 2394 else "podzol", "up", (h_cap, max(2, h_cap - 4), max(2, h_cap - 4), h_cap))
        if x == -5295:
            _set_force(wb, x, 75, 2398, "iron_trapdoor", facing="south", half="bottom", open="false", powered="false", waterlogged="false")

    # Overhanging concrete cornice at Z=2400, Y=74 + protective parapet & safety railing (prevents pipe drop traps)
    for x in range(PX0 - 1, PX1 + 2):
        _set_force(wb, x, 74, PZ_FACE + 1, "magenta_wool")
        _set_force(wb, x, 75, PZ_FACE + 1, "chiseled_stone_bricks" if x in (PX0 - 1, PX1 + 1) else "stone_bricks")
        if PX0 <= x <= PX1:
            _set_force(
                wb, x, 76, PZ_FACE + 1, "iron_bars",
                east="true" if x < PX1 else "false",
                west="true" if x > PX0 else "false",
                north="false", south="false", waterlogged="false",
            )
        for z in range(PZ_FACE + 1, BZ0):
            for y in range(69, 74):
                _set_force(wb, x, y, z, "air")
        for z in range(PZ_FACE + 1, BZ0):
            for y in range(FLOOR_Y, 69):
                _set_force(wb, x, y, z, _concrete_wall_mat(x, y, z, base_y=67))

    # Winged angled buttress walls sloping smoothly from Y=74 (Z=2399) to Y=69 (Z=2404)
    for wing_xs in ((PX0 - 2, PX0 - 1), (PX1 + 1, PX1 + 2)):
        for x in wing_xs:
            for i, z in enumerate(range(PZ_FACE + 1, BZ0 + 1)):
                y_full = 73 - i
                for y in range(FLOOR_Y, y_full + 1):
                    _set_force(wb, x, y, z, "magenta_wool" if y == y_full else _concrete_wall_mat(x, y, z, base_y=67))
                _put_coll_force(wb, (x, y_full + 1, z), "stone_bricks", "up", (16, 2, 2, 16))
                _clear_column_above(wb, x, z, y_full + 2, 80)

    # 2c. TWO HOLLOW RUSTED OCTAGONAL DISCHARGE PIPES WITH CONCRETE SADDLE PIERS (Critic #1 FIXED!)
    def build_rusted_pipe(cx: int, cy: int, z_start: int, z_end: int, pier_z: int):
        # Clear 3x3 bore deep inside wall (4 blocks back) so interior reads truly deep & hollow!
        for z in range(z_start - 4, z_end + 1):
            # Flange rings STRICTLY inside body (never on mouth z_end so mouth never looks plugged black!)
            is_flange = z in (z_start, z_start + 4)
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    px, py = cx + dx, cy + dy
                    if dx == 0 and dy == 0:
                        _set_force(wb, px, py, z, "air")
                        continue
                    # Keep mouth clean and completely hollow (symmetric octagonal cylinder — NO inverted bottom fins!)
                    if is_flange:
                        mat = "black_concrete"
                    elif dy == -1 and z >= z_end - 1:
                        mat = "terracotta"
                    else:
                        mat = "nether_bricks"
                    if abs(dx) == 1 and abs(dy) == 1:
                        if dy == 1 and dx == -1:
                            _put_coll_force(wb, (px, py, z), mat, "up", (4, 4, 14, 14))
                        elif dy == 1 and dx == 1:
                            _put_coll_force(wb, (px, py, z), mat, "up", (14, 14, 4, 4))
                        elif dy == -1 and dx == -1:
                            _put_coll_force(wb, (px, py, z), mat, "down", (4, 4, 14, 14))
                        else:
                            _put_coll_force(wb, (px, py, z), mat, "down", (14, 14, 4, 4))
                    else:
                        _set_force(wb, px, py, z, mat)
        # Keep interior bore clear (only place deep iron grate bar inside wall at z_start-1, invisible as plug!)
        _set_force(wb, cx, cy, z_start - 1, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
        # Concrete pipe saddle cradle on portal apron (Z=2401..2403)
        for z in (2401, 2402, 2403):
            _set_force(wb, cx, cy - 2, z, "black_concrete")
            _set_force(wb, cx - 1, cy - 2, z, "stone_bricks")
            _set_force(wb, cx + 1, cy - 2, z, "stone_bricks")
        # Solid concrete-and-steel saddle support pier rooted in basin floor (Z=pier_z, Y=65..68 -> ZERO levitation!)
        for dx in (-1, 0, 1):
            for y in range(FLOOR_Y, cy - 1):
                if y == cy - 2:
                    mat = "black_concrete" if dx == 0 else "stone_bricks"
                elif y <= 66:
                    mat = "clay" if dx == 0 else "netherrack"
                else:
                    mat = "stone_bricks"
                _set_force(wb, cx + dx, y, pier_z, mat)

    build_rusted_pipe(-5300, 70, 2400, 2407, pier_z=2406)
    build_rusted_pipe(-5290, 70, 2400, 2409, pier_z=2407)

    # 2d. Central gauge & control bay between pipes (Critic #11: removed stray black dropper on flank!)
    for x in (-5296, -5294):
        _set_force(wb, x, 70, PZ_FACE, "white_glazed_terracotta", facing="south")
        _set_force(wb, x, 69, PZ_FACE, "light_gray_glazed_terracotta", facing="south")
    _set_force(wb, -5295, 70, PZ_FACE, "quartz_pillar", axis="y")
    _set_force(wb, -5295, 71, PZ_FACE, "quartz_pillar", axis="y")
    _set_force(wb, -5295, 69, PZ_FACE, "redstone_ore")

    # Continuous 19-block overhead raidpack:bunker_cable above pipes (anchored into both wing walls!)
    wb.route_bunker_cable((PX0, 73, PZ_FACE + 1), (PX1, 73, PZ_FACE + 1), mount="wall_north", require_min_len=10)

    # -------------------------------------------------------------------------
    # 3. BROKEN, TILTED RUSTED STEEL GRATE CATWALK BRIDGE (Critic #3 & #9 FIXED!)
    #    - Clean intact railings on west level span (-5324..-5307) with proper closed bar ends
    #    - ZERO isolated railing island on snapped dip; thinner single-beam deck on slope
    #    - Broken concrete/steel support pier in water under the snapped crease (-5300..-5299)!
    # -------------------------------------------------------------------------
    CZ0, CZ1 = 2416, 2418

    def bridge_deck_y(x: int) -> float:
        if x <= -5327:
            return 68.5
        if x == -5326:
            return 69.0
        if x == -5325:
            return 69.5
        if -5324 <= x <= -5306:
            return 70.0
        if -5305 <= x <= -5295:
            t = (x - (-5305)) / 10.0
            return 70.0 - 2.0 * t
        if -5294 <= x <= -5288:
            return 68.0
        if x == -5287:
            return 68.25
        if x == -5286:
            return 68.5
        if x == -5285:
            return 68.75
        return 69.0

    for x in range(-5327, -5282):
        h_left = bridge_deck_y(x)
        h_right = bridge_deck_y(x + 1)
        h_mid = 0.5 * (h_left + h_right)
        base_y = int(math.floor(min(h_left, h_right) - 0.001))
        for z in range(CZ0 - 1, CZ1 + 2):
            _clear_column_above(wb, x, z, base_y + 1, 76)

        for z in range(CZ0, CZ1 + 1):
            is_edge = (z == CZ0 or z == CZ1)
            deck_mat = "black_concrete" if is_edge else "orange_concrete"
            if abs(h_left - round(h_left)) < 0.01 and abs(h_right - round(h_right)) < 0.01 and abs(h_left - h_right) < 0.01:
                y_blk = int(round(h_left)) - 1
                _set_force(wb, x, y_blk, z, deck_mat)
            else:
                y_cell = int(math.floor(max(h_left, h_right) - 0.001))
                d_w = max(4, min(16, int(round((h_left - y_cell) * 16))))
                d_e = max(4, min(16, int(round((h_right - y_cell) * 16))))
                # Single slender sloped steel deck (no thick double-layer sausage underneath!)
                _put_coll_force(wb, (x, y_cell, z), deck_mat, "up", (d_w, d_w, d_e, d_e))

        # Sturdy steel/concrete piers rooted in basin floor (including broken pier under snapped dip at X=-5299!)
        if x in (-5315, -5299, -5290):
            top_sup = int(math.floor(h_mid)) - 1
            for z in (CZ0, CZ1):
                for y in range(FLOOR_Y, top_sup + 1):
                    if y == top_sup and x == -5299:
                        _set_force(wb, x, y, z, "cobblestone")
                    else:
                        _set_force(wb, x, y, z, "redstone_ore" if y == FLOOR_Y else "black_concrete")

        # Continuous intact railing strictly on level west span X[-5324..-5307] (closed bar ends -> zero dangling!)
        if -5324 <= x <= -5307:
            rail_y = 70
            for rz in (CZ0, CZ1):
                _set_force(
                    wb, x, rail_y, rz, "iron_bars",
                    east="true" if x < -5307 else "false",
                    west="true" if x > -5324 else "false",
                    north="false", south="false", waterlogged="false",
                )

    # -------------------------------------------------------------------------
    # 4. EASTERN CONCRETE CHEMICAL LOADING PAD (Critic #2 & #7 FIXED!)
    # -------------------------------------------------------------------------
    PAD_Y = 69
    for x in range(-5283, -5265):
        for z in range(2405, 2434):
            if x >= -5268 and z >= 2430:
                continue
            orig_y = _surface_y_orig(view, x, z)
            for y in range(66, PAD_Y):
                _set_force(wb, x, y, z, "stone" if y < PAD_Y - 1 else _pad_slab_mat(x, z))
            _clear_column_above(wb, x, z, PAD_Y, max(78, orig_y + 2))

    # Smooth single-layer FramedBlocks blend east of loading pad (X[-5266..-5258], Z[2405..2436])
    _apply_single_layer_terrain(
        wb, -5266, -5258, 2405, 2436,
        lambda vx, vz: (PAD_Y - 0.1) * (1.0 - max(0.0, min(1.0, (vx - (-5266.0)) / 8.0)))
        + min(72.5, max(69.0, float(_surface_y_orig(view, int(vx), int(vz))))) * max(0.0, min(1.0, (vx - (-5266.0)) / 8.0)),
        lambda x, y, z, h: _hd_soil_for(x, y, z, wet=False, edge=(x <= -5262)),
    )

    # -------------------------------------------------------------------------
    # 5. SOVIET PO-2 PERIMETER FENCE — UNIFIED FOOTING Y=69 (Critic #4 FIXED!)
    # -------------------------------------------------------------------------
    def build_po2_section(x0: int, x1: int, z: int, base_y: int, *, gap_xs: set[int] = frozenset(), broken_xs: set[int] = frozenset()):
        for x in range(x0, x1 + 1):
            if x in gap_xs:
                continue
            for y in range(66, base_y):
                _set_force(wb, x, y, z, "stone_bricks")
            _clear_column_above(wb, x, z, base_y, 76)
            if x in broken_xs:
                # Clean jagged low broken PO-2 stub (no weird double accordion!)
                _set_force(wb, x, base_y, z, "brown_terracotta")
                _put_coll_force(wb, (x, base_y + 1, z), "cobblestone", "up", (10, 8, 4, 6))
                continue
            is_post = ((x - x0) % 4 == 0)
            for y in range(base_y, base_y + 3):
                _set_force(wb, x, y, z, "stone_bricks" if is_post else "brown_terracotta")

    # West PO-2 on level terrace Y=69 (X[-5326..-5310], Z=2401), clean trail gap at -5319..-5317
    build_po2_section(-5326, -5310, 2401, 69, gap_xs={-5319, -5318, -5317}, broken_xs={-5316, -5315})
    # East PO-2 strictly on unified concrete pad edge Y=69 (X[-5281..-5269], Z=2405), clean gap at -5274..-5273
    build_po2_section(-5281, -5269, 2405, PAD_Y, gap_xs={-5274, -5273}, broken_xs={-5272})
    # Connect continuous bunker_cable along the north PO-2 wall feeding the pump & electric cabinet!
    wb.route_bunker_cable((-5280, PAD_Y + 1, 2406), (-5275, PAD_Y + 1, 2406), mount="wall_north", require_min_len=4)

    # -------------------------------------------------------------------------
    # 6. WESTERN OUTFLOW POOL WITH SMOOTH SINGLE-LAYER FRAMED SHORELINES (Critic #6!)
    # -------------------------------------------------------------------------
    def west_pool_dist(vx: float, vz: float) -> float:
        nx = (vx - (-5334.0)) / 9.5
        nz = (vz - 2418.0) / 11.5
        return math.hypot(nx, nz) + 0.18 * _smooth_noise(vx, vz, 0.24, 88)

    # First fill shallow outflow pool interior (dist < 0.72 -> water Y=66 over silt Y=65)
    for x in range(-5346, -5324):
        for z in range(2404, 2436):
            if is_protected_exfil(x, z):
                continue
            if x >= -5330 and 2415 <= z <= 2419:
                continue
            if west_pool_dist(x + 0.5, z + 0.5) < 0.72:
                _set_force(wb, x, 64, z, "stone")
                _set_force(wb, x, 65, z, _hd_soil_for(x, 65, z, wet=True))
                _set_force(wb, x, 66, z, "water", level="0")
                _clear_column_above(wb, x, z, 67, 76)

    # Smooth continuous FramedBlocks shoreline ring (0.72 <= dist <= 1.38 -> zero 90-deg cubic stairs!)
    def west_bank_height(vx: float, vz: float) -> float:
        d = west_pool_dist(vx, vz)
        if d <= 0.72:
            return 66.2
        t = max(0.0, min(1.0, (d - 0.72) / 0.60))
        orig = float(_surface_y_orig(view, int(vx), int(vz)))
        target = min(70.5, max(68.2, orig))
        return 66.25 * (1.0 - t) + target * t

    _apply_single_layer_terrain(
        wb, -5346, -5325, 2404, 2435,
        west_bank_height,
        lambda x, y, z, h: _hd_soil_for(x, y, z, wet=(h < 66.9), edge=(66.9 <= h < 68.5)),
        skip_fn=lambda x, z: (
            is_protected_exfil(x, z)
            or (x >= -5330 and 2415 <= z <= 2419)
            or (west_pool_dist(x + 0.5, z + 0.5) < 0.72)
        ),
    )

    # Asymmetric weathered gravel/earth west approach ramp onto bridge (X=-5331..-5326, Z=2415..2419)
    for x in range(-5331, -5326):
        t = (x - (-5331)) / 5.0
        h_w = 67.2 + 1.3 * t
        h_e = 67.2 + 1.3 * min(1.0, (x + 1 - (-5331)) / 5.0)
        for z in range(2415, 2420):
            # Subtle organic wobble so it doesn't read like a boat slip
            wob = 0.12 * _smooth_noise(x, z, 0.7, 31)
            y_cell = int(math.floor(max(h_w, h_e) + wob - 0.001))
            for y in range(65, y_cell):
                _set_force(wb, x, y, z, "dirt")
            d_w = max(2, min(16, int(round((h_w + wob - y_cell) * 16))))
            d_e = max(2, min(16, int(round((h_e + wob - y_cell) * 16))))
            mat = "coarse_dirt" if (z in (2415, 2419) or det_hash(x, y_cell, z, 9) > 0.6) else "gravel"
            _put_coll_force(wb, (x, y_cell, z), mat, "up", (d_w, d_w, d_e, d_e))
            _clear_column_above(wb, x, z, y_cell + 1, 75)

    # -------------------------------------------------------------------------
    # 7. ORGANIC WAVY SOUTHERN APPROACH APRON (Critic #10: zero straight line!)
    # -------------------------------------------------------------------------
    def south_apron_height(vx: float, vz: float) -> float:
        # Wavy contour shifts Z transition organically +-2.5m along X
        z_shift = 2.2 * _smooth_noise(vx, vz, scale=0.14, seed=64)
        t = max(0.0, min(1.0, (vz + z_shift - 2432.0) / 8.5))
        orig = max(69.2, min(70.4, float(_surface_y_orig(view, int(vx), int(vz)))))
        return 68.4 * (1.0 - t) + orig * t

    _apply_single_layer_terrain(
        wb, -5330, -5268, 2432, 2441,
        south_apron_height,
        lambda x, y, z, h: (
            ("cobblestone" if det_hash(x, y, z, 5) > 0.5 else "gravel")
            if ((-5317 <= x <= -5311 or -5296 <= x <= -5289) and z <= 2435)
            else (_hd_soil_for(x, y, z, wet=False, edge=(z <= 2436)) if z <= 2437 else "grass_block")
        ),
    )

    # -------------------------------------------------------------------------
    # 8. ZCRAFT INDUSTRIAL PROPS — COHESIVE SOVIET WORK ZONES (Critic #2 & #7 FIXED!)
    #    - ZERO floating BIOHAZARD wall sign
    #    - ZERO bright Chinese-labeled yellow drums
    #    - 3 logical work zones on eastern pad breaking up open concrete space
    # -------------------------------------------------------------------------
    def try_prop(pid: str, pos: tuple[int, int, int], facing: str, role: str, group: str):
        ok = wb.place_prop(pid, pos, facing, role=role, group=group)
        if not ok:
            wb.notes.append(f"prop_skipped:{pid}@{pos}")
        return ok

    # Zone A (North pump/control bay, fed by bunker_cable on Z=2406):
    try_prop("chou_ji_1", (-5277, PAD_Y, 2408), "south", "chemical_pump_unit", "pump_bay")
    try_prop("dian_xiang_1", (-5271, PAD_Y, 2408), "south", "pump_control_cabinet", "pump_bay")
    try_prop("sfz_gangguandui", (-5269, PAD_Y, 2412), "west", "spare_steel_pipes", "pump_bay")

    # Zone B (Central chemical drum & IBC storage on spill-stained concrete):
    try_prop("shui_xiang_1", (-5275, PAD_Y, 2414), "west", "ibc_reagent_tank", "reagent_storage")
    try_prop("you_tong_1", (-5277, PAD_Y, 2416), "south", "rusted_drum_group", "reagent_storage")
    try_prop("sfz_youtong", (-5273, PAD_Y, 2415), "north", "rusted_drum", "reagent_storage")
    try_prop("sfz_youtong", (-5272, PAD_Y, 2416), "east", "rusted_drum", "reagent_storage")
    try_prop("sfz_dishangdeqiyoutong", (-5274, PAD_Y, 2417), "south", "fuel_can", "reagent_storage")

    # Zone C (Mid-south pallet & staging cluster — breaks up formerly empty concrete field!):
    try_prop("sfz_mubandui", (-5271, PAD_Y, 2422), "north", "wooden_pallets", "staging_zone")
    try_prop("sfz_youtong", (-5274, PAD_Y, 2423), "west", "staging_drum", "staging_zone")
    try_prop("sfz_dishangsanluodemuban", (-5277, PAD_Y, 2422), "east", "scattered_planks", "staging_zone")

    # Zone D (South unloading barrier line — grounded concrete roadblocks & metal road barrier, NO floating sign!):
    try_prop("conwallblocker_2", (-5280, PAD_Y, 2429), "north", "concrete_barrier", "south_gate")
    try_prop("conwallblocker_3", (-5274, PAD_Y, 2429), "north", "concrete_barrier", "south_gate")
    try_prop("lu_zhang_2", (-5278, PAD_Y, 2426), "south", "metal_road_barrier", "south_gate")

    # Industrial brick/rubble & litter scatter around work zones
    try_prop("sfz_dishangsanluodezhuantou", (-5280, PAD_Y, 2421), "north", "scattered_bricks", "debris")
    try_prop("sfz_dishangsanluodezhuantou", (-5276, PAD_Y, 2425), "east", "scattered_bricks", "debris")
    try_prop("sfz_laji_4", (-5273, PAD_Y, 2420), "north", "industrial_litter", "debris")
    try_prop("sfz_laji_5", (-5279, PAD_Y, 2413), "west", "industrial_litter", "debris")
    try_prop("sfz_dishangsanluodezhuantou", (-5318, 69, 2403), "south", "fence_rubble", "debris")

    # -------------------------------------------------------------------------
    # 9. ORGANIC CLUSTERED VEGETATION (Critic #10: irregular clusters, ZERO straight row!)
    # -------------------------------------------------------------------------
    for x in range(-5345, -5267):
        for z in range(2402, 2441):
            if (BX0 - 1 <= x <= -5265) and (2395 <= z <= BZ1 + 1):
                continue
            # Use smooth cluster mask so plants appear in organic clumps, never a uniform row!
            clump = _smooth_noise(x, z, scale=0.35, seed=123)
            if clump < 0.15:
                continue
            for y in range(67, 72):
                below = wb.name((x, y - 1, z))
                if below in ("minecraft:coarse_dirt", "minecraft:podzol", "minecraft:grass_block") and wb.name((x, y, z)) in AIR:
                    h = det_hash(x, y, z, 303)
                    if h < 0.12:
                        _set_force(wb, x, y, z, "fern")
                    elif h < 0.18:
                        _set_force(wb, x, y, z, "dead_bush")
                    break

    return wb


def render_basin_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()
    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=25)
    cad = CadOverlayData.from_verify_report(rep)

    shots = [
        {"eye": (-5308.0, 75.5, 2443.0), "target": (-5295.0, 68.5, 2407.0), "fov": 68.0, "label": "1. South Approach (Hero)"},
        {"eye": (-5295.0, 70.6, 2415.0), "target": (-5295.0, 70.2, 2400.0), "fov": 76.0, "label": "2. Pipes Hollow Mouths & Piers"},
        {"eye": (-5308.0, 72.0, 2425.0), "target": (-5296.0, 68.5, 2417.0), "fov": 72.0, "label": "3. Bridge Break & Water Pier"},
        {"eye": (-5272.0, 74.5, 2416.0), "target": (-5294.0, 72.0, 2398.0), "fov": 70.0, "label": "4. NE Hillside & PO-2 Seam"},
        {"eye": (-5339.0, 73.5, 2426.0), "target": (-5318.0, 68.5, 2415.0), "fov": 70.0, "label": "5. West Sloped Outflow Pool"},
        {"eye": (-5272.0, 72.0, 2433.0), "target": (-5275.0, 69.5, 2413.0), "fov": 72.0, "label": "6. East Pad Zones (No Sign/Yellow)"},
    ]

    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(overlay, hd_assets, VERIFY_BBOX)
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "settling_basin_v5_views.png"
        make_contact_sheet(imgs, cols=2, title="Agroprom — NII Settling Basin (Post-Critic Polish)").save(sheet_p)

        cut_p = out_dir / "settling_basin_v5_overview.png"
        render_cutaway_sheet(
            insp, overlay, VERIFY_BBOX, clip_y=None, cad_overlay=cad, title="NII Settling Basin Post-Critic — CAD"
        ).save(cut_p)

    (out_dir / "verify_report.json").write_text(json.dumps(rep, indent=2, ensure_ascii=False), encoding="utf-8")
    return {"verify": rep, "sheet": str(sheet_p), "overview": str(cut_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None, help="Render GPU preview from memory to dir (no world write)")
    p.add_argument("--apply", action="store_true", help="Commit changes atomically to projecty-world")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_settling_basin(view)
        try:
            res = render_basin_preview(wb, args.preview)
            print("PREVIEW_DONE", json.dumps({
                "status": res["verify"]["status"],
                "errors": res["verify"]["counts"]["errors"],
                "warnings": res["verify"]["counts"]["warnings"],
                "cells_changed": len(wb.edits),
                "features": dict(wb.features),
                "notes": wb.notes[:10],
                "sheet": res["sheet"],
            }, ensure_ascii=False))
        finally:
            wb.close()
        return

    commit_workbench(
        build_settling_basin,
        apply=args.apply,
        backup_prefix="agroprom-settling-basin-polish-",
        world_path=args.world,
        description="Polish Agroprom NII Chemical Settling Basin addressing all 11 blind critic findings",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
