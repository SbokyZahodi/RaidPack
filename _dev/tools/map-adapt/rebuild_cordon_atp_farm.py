"""Cordon Full Rework — ATP Bandit Farm (S02) in saves/projecty-world.

Exact Disjoint Ownership: X=-4068..-3946, Y=58..108, Z=3614..3706.
Hard Protected Invariant: `minecraft:ender_chest @ (-4042, 63, 3684)` preserved 100% untouched
with unobstructed player access inside the rebuilt Underground Contraband Cellar (Y=63).

Architecture & Audit Fixes (Svalka Motor Yard + Svalka Village standard):
  1. West Gate, Checkpoint Barricades & Brick Dispatch Gatehouse (X=-4059..-4046, Z=3638..3654):
     - Aligned directly on the real west gravel road entering ATP (Z=3640..3646, >=6 m open lane).
     - Battered concrete gate piers, raised counterweight boom barrier, flanking 3D ZCraft barriers
       & sandbags (ZERO roadblock, ZERO `sponge`).
     - Roofed Soviet brick Dispatch Gatehouse replacing the outdoor grass desk (dispatch desk,
       radio, laptop, filing cabinet, electrical box + `raidpack:bunker_cable` + `deng_1`).
  2. North 3-Bay Repair Garage (X=-4010..-3986, Z=3623..3648, live floor Y=72 / feet Y=73):
     - Three wide 5x4 m open drive-in truck bays facing south into the concrete apron, open
       concrete pier arcades (NO solid brick walls blocking side bays, NO cow troughs).
     - Monumental pitched FramedBlocks corrugated metal gable roof with South factory gable,
       monolithic haunched concrete ceiling girders, overhead bridge hoist, and realistic
       Soviet ZIL-130 blue-and-white cargo truck parked cleanly in Bay 2 (ZERO banned blocks!).
  3. East Open Tractor/Truck Canopy (X=-4003..-3983, Z=3669..3693, 21x25 m, floor Y=71 / feet Y=72):
     - 8 real grounded reinforced concrete columns (Y=72..78) with battered plinths + 4 full-span
       engineered steel-and-concrete trusses + continuous pitched FramedBlocks roof (ZERO floating slabs!).
     - Interfering spruce tree (-3987, 3669) removed to roots; legacy melon trailers demolished.
     - Sheltered repair bench, tool trolley, fuel drums, diesel generator, tires & overhead `deng_1`.
  4. SW Bandit HQ (X=-4048..-4035, Z=3674..3699) + Underground Contraband Cellar (Y=63)
     + Attached South Brick Barn Wing (X=-4034..-4013, Z=3674..3694):
     - Unobstructed North Courtyard Entrance Lobby (Z=3674) — ZERO stairs near entrance!
     - Dedicated enclosed rear West Side Cellar Stairwell Alcove (X=-4047..-4046, Z=3685..3698)
       entered from rear of South HQ Room (Z=3696..3697), 9 bidirectional concrete steps with
       >=4 m headroom into vaulted cellar preserving `minecraft:ender_chest @ (-4042, 63, 3684)`.
     - Walkable 2F Attic Lookout / Nimble Hostage Loft (Y=77) + unified South Barn Wing (ZERO oak_fence).
     - Single sheltered bandit campfire nook (`sfz_gouhuo`) tucked beside South Barn north brick wall
       under a tin lean-to canopy, completely out of courtyard vehicle traffic.
  5. All Remaining ATP Buildings Upgraded Cohesively:
     - NW 2-Story Brick Admin & Lookout Building (X=-4036..-4023, Z=3617..3638, walkable 2F loft).
     - NE Brick Farm Machinery & Storage Barn (X=-3984..-3967, Z=3629..3655, live floor Y=72).
     - SE Higher-Terrace Brick Barn (X=-3971..-3954, Z=3666..3692, live floor Y=73, stairs & grass slope).
     - Central Courtyard Utility Shed (X=-4022..-4009, Z=3655..3666, broken pit filled, zero iron_doors;
       ruined north stub demolished to open central vehicle plaza).
     - Soviet PO-2 concrete perimeter fence (`brown_terracotta` + stone brick piers + 3D `sfz_tiesiwang`).
"""
from __future__ import annotations

import argparse
import copy
import json
import math
import shutil
import sys
from collections import Counter
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import (  # noqa: E402
    AIR,
    DIRECTION,
    WorldView,
    packed_position,
    stage_plan,
    state,
)
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT  # noqa: E402

# STRICT DISJOINT OWNERSHIP — Authorized expansion inside ATP exclusion (X=-4076..-3944)
ALLOWED_BOUNDS = (-4068, -3946, 58, 108, 3614, 3706)
ENDER_CHEST_POS = (-4042, 63, 3684)

GND_W = 71   # West Road, West Courtyard, Central Shed, SW HQ, South Barn, East Canopy (feet Y=72)
GND_N = 72   # North 3-Bay Garage, NE Barn & North Apron (feet Y=73)
GND_SE = 73  # SE Higher Terrace Barn & East Gate Exit Road (feet Y=74)
CELLAR_Y = 63

# Strictly forbidden / ugly / legacy Stalwar blocks that must NEVER exist in our rebuilt compound
# (Open hinged iron_door / oak_door on solid jambs ARE allowed & explicitly audited in assert_invariants!)
FORBIDDEN_OUTPUT_BLOCKS = frozenset({
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:cyan_wool",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:sponge",
    "minecraft:melon",
    "minecraft:pumpkin",
    "minecraft:lapis_ore",
    "minecraft:lapis_block",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:gold_ore",
    "minecraft:diamond_block",
    "minecraft:bookshelf",
    "minecraft:crafting_table",
    "minecraft:oak_fence",
    "minecraft:cobweb",
    "minecraft:quartz_block",
    "minecraft:quartz_stairs",
    "minecraft:quartz_slab",
    "minecraft:red_bed",
    "minecraft:redstone_lamp",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:petrified_oak_slab",
    "minecraft:red_wool",
    "minecraft:pink_terracotta",
})

PLANTS = frozenset({
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:snow",
})
TREE_BLOCKS = frozenset({
    "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:oak_wood",
    "minecraft:spruce_log", "minecraft:spruce_leaves", "minecraft:spruce_wood",
    "minecraft:birch_log", "minecraft:birch_leaves", "minecraft:birch_wood",
})
SOIL_BLOCKS = frozenset({
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:gravel", "minecraft:sand", "minecraft:podzol",
})


# ---------------------------------------------------------------------------
# FramedBlocks Corner-Depth Helpers (exact 0/16 seam algebra)
# ---------------------------------------------------------------------------

def up_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """face='up' order: (NW, SW, SE, NE)."""
    return (d_west, d_west, d_east, d_east)


def up_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """face='up' order: (NW, SW, SE, NE)."""
    return (d_north, d_south, d_south, d_north)


def down_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """face='down' order: (SW, NW, NE, SE)."""
    return (d_west, d_west, d_east, d_east)


def down_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """face='down' order: (SW, NW, NE, SE)."""
    return (d_south, d_north, d_north, d_south)


def _put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    full = material if ":" in material else "minecraft:" + material
    assert full not in FORBIDDEN_OUTPUT_BLOCKS, f"Forbidden post camo: {full}"
    be = {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, pos[0]),
        "y": (3, pos[1]),
        "z": (3, pos[2]),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, {"Name": (8, full)})}),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }
    wb.put(pos, state("framedblocks:framed_post", axis=axis, solid="true", waterlogged="false"), be)
    wb.features["framed_posts"] += 1


def _glass_pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str):
    is_x = axis == "x"
    wb.set_block(
        x, y, z, "glass_pane",
        north=str(not is_x).lower(),
        south=str(not is_x).lower(),
        east=str(is_x).lower(),
        west=str(is_x).lower(),
        waterlogged="false",
    )


def _iron_bar(wb: StudioWorkbench, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def _place_open_door(wb: StudioWorkbench, x: int, y: int, z: int, door_mat: str, facing: str, hinge: str):
    """Place a grounded, open hinged door leaf (lower+upper) swung cleanly against its solid masonry jamb."""
    wb.set_block(x, y, z, door_mat, facing=facing, half="lower", hinge=hinge, open="true", powered="false")
    wb.set_block(x, y + 1, z, door_mat, facing=facing, half="upper", hinge=hinge, open="true", powered="false")
    wb.features["hinged_doors"] += 1


def _floor_concrete(x: int, z: int, *, salt: int = 41, heavy: bool = False) -> str:
    wave = math.sin(x * 0.27 + salt) * math.cos(z * 0.25 - salt * 0.3)
    h = det_hash(x, 71, z, salt)
    if heavy and wave > 0.22:
        return "clay" if h < 0.68 else "netherrack"
    if wave > 0.52:
        return "clay"
    if wave < -0.58 and h < 0.35:
        return "cobblestone"
    return "smooth_stone"


def _brick_mat(x: int, y: int, z: int, *, salt: int = 19) -> str:
    h = det_hash(x + y * 5, y, z * 3, salt)
    if h < 0.11:
        return "cracked_stone_bricks"
    if h < 0.18:
        return "granite"
    return "bricks"


def _must_prop(
    wb: StudioWorkbench,
    pid: str,
    pos: tuple[int, int, int],
    facing: str,
    *,
    role: str = "",
    group: str = "",
    allow_floating: bool = False,
):
    ok = wb.place_prop(pid, pos, facing, role=role, group=group, allow_floating=allow_floating)
    assert ok, f"CRITICAL PROP FAILED TO PLACE: {pid}({facing}) @ {pos} [{group}: {role}]"


def _must_exact(
    solver,
    pid: str,
    pos: tuple[int, int, int],
    desired_front: str,
    *,
    role: str = "",
    group: str = "",
    allow_tabletop: bool = False,
    require_front_clear: bool = True,
):
    item = solver.try_place_exact(
        pid, pos, desired_front=desired_front,
        role=role, group=group,
        allow_tabletop=allow_tabletop,
        require_front_clear=require_front_clear,
    )
    if item is None:
        why = solver.rejected[-1] if solver.rejected else "unknown"
        raise AssertionError(f"CRITICAL SOLVER PROP FAILED: {pid}(front={desired_front}) @ {pos} [{group}] -> {why}")
    return item


def _must_wall(
    solver,
    pid: str,
    wall_side: str,
    wall_coord: int,
    along_candidates,
    floor_y: int,
    *,
    role: str = "",
    group: str = "",
):
    item = solver.place_against_wall(pid, wall_side, wall_coord, along_candidates, floor_y, role=role, group=group)
    if item is None:
        why = solver.rejected[-3:] if solver.rejected else "unknown"
        raise AssertionError(
            f"CRITICAL WALL PROP FAILED: {pid} against {wall_side}={wall_coord} along={list(along_candidates)[:6]} Y={floor_y} -> {why}"
        )
    return item


def _allow_clear_box(
    wb: StudioWorkbench,
    x0: int, x1: int, y0: int, y1: int, z0: int, z1: int,
    *,
    clear_air: bool = True,
    preserve_trees: bool = False,
):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                if p == ENDER_CHEST_POS:
                    continue
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on == "minecraft:ender_chest":
                    continue
                if preserve_trees and on in TREE_BLOCKS:
                    continue
                wb.allow_protected.add(p)
                if clear_air and wb.name(p) not in AIR:
                    wb.put(p, state("air"), force=True)


# ---------------------------------------------------------------------------
# Parametric Non-Cubic Pitched Gable Roof Builder (0/16 exact continuous slope!)
# ---------------------------------------------------------------------------

def _roof_sheet_mat(d: int, along: int, mat_a: str, mat_b: str, salt: int = 17) -> str:
    """Coherent vertical weathered sheet-metal strips (ZERO checkerboard polka dots!)."""
    # Group into 3-block wide sheet panels along the ridge; occasional weathered panel patch
    panel = along // 3
    h = det_hash(panel, d // 4, salt, 73)
    return mat_b if h < 0.24 else mat_a


def _build_gable_roof(
    wb: StudioWorkbench,
    *,
    ridge_axis: str,  # "z" (N-S ridge, slopes W/E) or "x" (E-W ridge, slopes N/S)
    x0: int, x1: int,  # outer eave X bounds (inclusive)
    z0: int, z1: int,  # outer eave Z bounds (inclusive)
    y_eave: int,
    roof_mat_a: str = "nether_bricks",
    roof_mat_b: str = "terracotta",
    ridge_beam_mat: str = "stone_bricks",
    gable_wall_ends: tuple[int, ...] = (),  # e.g. (z_wall_n, z_wall_s) for ridge_axis="z"
    gable_mat: str = "bricks",
    add_vents: bool = True,
):
    """Build a continuous watertight 8/16-pitch FramedBlocks corrugated gable roof + sealed gable triangles."""
    # Trim any overhanging tree leaves inside the exact roof envelope so roofs stay clean!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y_eave, min(ALLOWED_BOUNDS[3] + 1, y_eave + 10)):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.endswith("_leaves"):
                    wb.allow_protected.add(p)
                    if wb.name(p).endswith("_leaves"):
                        wb.put(p, state("air"), force=True)

    salt = abs(x0 * 7 + z0 * 13) % 97
    if ridge_axis == "z":
        width = x1 - x0 + 1
        half = width // 2
        is_odd = (width % 2 == 1)
        xc = x0 + half  # ridge center if odd

        for z in range(z0, z1 + 1):
            for side in (-1, 1):
                for d in range(0, half):
                    x = (x0 + d) if side == -1 else (x1 - d)
                    y_base = y_eave + (d // 2)
                    mat = _roof_sheet_mat(d, z, roof_mat_a, roof_mat_b, salt + (11 if side > 0 else 0))
                    if d % 2 == 0:
                        d_out = 2 if d == 0 else 0
                        d_in = 8
                        depths_top = up_ew(d_out, d_in) if side == -1 else up_ew(d_in, d_out)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
                        if d > 0:
                            depths_bot = down_ew(8, 0) if side == -1 else down_ew(0, 8)
                            wb.put_collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                    else:
                        depths_top = up_ew(8, 16) if side == -1 else up_ew(16, 8)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
            if is_odd:
                # Odd-width ridge center column xc
                if half % 2 == 0:
                    y_r = y_eave + (half // 2)
                    wb.set_block(xc, y_r - 1, z, ridge_beam_mat)
                    wb.put_collapsible((xc, y_r, z), roof_mat_a, "up", (5, 5, 5, 5))
                else:
                    y_r = y_eave + (half // 2)
                    wb.set_block(xc, y_r - 1, z, ridge_beam_mat)
                    wb.put_collapsible((xc, y_r, z), roof_mat_a, "up", (10, 10, 10, 10))
            else:
                y_under = y_eave + ((half - 1) // 2) - 1
                wb.set_block(x0 + half - 1, y_under, z, ridge_beam_mat)
                wb.set_block(x1 - half + 1, y_under, z, ridge_beam_mat)

        # Seal triangular gable end walls cleanly up to roof underside
        for gz in gable_wall_ends:
            for side in (-1, 1):
                for d in range(1, half):
                    x = (x0 + d) if side == -1 else (x1 - d)
                    y_fill_max = (y_eave - 1) + ((d + 1) // 2)
                    for y in range(y_eave, y_fill_max + 1):
                        if wb.name((x, y, gz)) != "framedblocks:framed_collapsible_block":
                            wb.set_block(x, y, gz, gable_mat if y < y_fill_max else "stone_bricks")
            if is_odd:
                y_peak = y_eave + (half // 2) - 1
                for y in range(y_eave, y_peak):
                    wb.set_block(xc, y, gz, gable_mat)
            else:
                y_peak = y_eave + ((half - 1) // 2)
                for rx in (x0 + half - 1, x1 - half + 1):
                    for y in range(y_eave, y_peak):
                        wb.set_block(rx, y, gz, gable_mat)
            if add_vents:
                vf = "north" if gz == min(gable_wall_ends) else "south"
                vy = y_eave + max(1, (half // 2) - 2)
                if is_odd:
                    wb.set_block(xc, vy, gz, "dropper", facing=vf, triggered="false")
                else:
                    wb.set_block(x0 + half - 1, vy, gz, "dropper", facing=vf, triggered="false")
                    wb.set_block(x1 - half + 1, vy, gz, "dropper", facing=vf, triggered="false")

        return y_eave + (half // 2)

    else:
        # ridge_axis == "x" (E-W ridge, slopes North and South)
        width = z1 - z0 + 1
        half = width // 2
        is_odd = (width % 2 == 1)
        zc = z0 + half

        for x in range(x0, x1 + 1):
            for side in (-1, 1):
                for d in range(0, half):
                    z = (z0 + d) if side == -1 else (z1 - d)
                    y_base = y_eave + (d // 2)
                    mat = _roof_sheet_mat(d, x, roof_mat_a, roof_mat_b, salt + (19 if side > 0 else 0))
                    if d % 2 == 0:
                        d_out = 2 if d == 0 else 0
                        d_in = 8
                        depths_top = up_ns(d_out, d_in) if side == -1 else up_ns(d_in, d_out)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
                        if d > 0:
                            depths_bot = down_ns(8, 0) if side == -1 else down_ns(0, 8)
                            wb.put_collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                    else:
                        depths_top = up_ns(8, 16) if side == -1 else up_ns(16, 8)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
            if is_odd:
                y_r = y_eave + (half // 2)
                wb.set_block(x, y_r - 1, zc, ridge_beam_mat)
                cap_d = 5 if half % 2 == 0 else 10
                wb.put_collapsible((x, y_r, zc), roof_mat_a, "up", (cap_d, cap_d, cap_d, cap_d))
            else:
                y_under = y_eave + ((half - 1) // 2) - 1
                wb.set_block(x, y_under, z0 + half - 1, ridge_beam_mat)
                wb.set_block(x, y_under, z1 - half + 1, ridge_beam_mat)

        for gx in gable_wall_ends:
            for side in (-1, 1):
                for d in range(1, half):
                    z = (z0 + d) if side == -1 else (z1 - d)
                    y_fill_max = (y_eave - 1) + ((d + 1) // 2)
                    for y in range(y_eave, y_fill_max + 1):
                        if wb.name((gx, y, z)) != "framedblocks:framed_collapsible_block":
                            wb.set_block(gx, y, z, gable_mat if y < y_fill_max else "stone_bricks")
            if is_odd:
                y_peak = y_eave + (half // 2) - 1
                for y in range(y_eave, y_peak):
                    wb.set_block(gx, y, zc, gable_mat)
            else:
                y_peak = y_eave + ((half - 1) // 2)
                for rz in (z0 + half - 1, z1 - half + 1):
                    for y in range(y_eave, y_peak):
                        wb.set_block(gx, y, rz, gable_mat)
            if add_vents:
                vf = "west" if gx == min(gable_wall_ends) else "east"
                vy = y_eave + max(1, (half // 2) - 2)
                if is_odd:
                    wb.set_block(gx, vy, zc, "dropper", facing=vf, triggered="false")
                else:
                    wb.set_block(gx, vy, z0 + half - 1, "dropper", facing=vf, triggered="false")
                    wb.set_block(gx, vy, z1 - half + 1, "dropper", facing=vf, triggered="false")

        return y_eave + (half // 2)


# ---------------------------------------------------------------------------
# PHASE 1: SITE CLEARANCE, TREE PROTECTION & 3-LEVEL COURTYARD GRADING
# ---------------------------------------------------------------------------

def _is_preserved_outer_tree(x: int, z: int) -> bool:
    """Protect living perimeter trees OUTSIDE the ATP compound fence."""
    # NW corner forest trees (west of NW Bldg & north of West Fence)
    if x <= -4046 and z <= 3630:
        return True
    # Far NW corner outside fence
    if x <= -4059 and z <= 3638:
        return True
    # SW outer oak tree (-4052, 3699)
    if x <= -4050 and z >= 3694:
        return True
    # North border trees (Z <= 3620, outside buildings)
    if z <= 3620 and (x >= -4020 or x <= -4039):
        return True
    # SE corner giant spruce (-3953, 3702)
    if x >= -3958 and z >= 3696:
        return True
    return False


def clear_and_grade_compound(wb: StudioWorkbench):
    """Demolish all legacy Stalwar junk/buildings inside ATP, remove the ENTIRE interfering canopy spruce
    up to Y=108, demolish East Gate emerald_block/sponge barricade, preserve living outer perimeter trees
    and ender_chest @ (-4042, 63, 3684), and grade smooth roads/ramps across all 3 terraces.
    """
    # 1. Remove the ENTIRE interfering spruce tree at (-3987, 3669) cleanly from roots (Y=72) ALL the way to treetop (Y=108)!
    _allow_clear_box(wb, -3994, -3979, 72, 108, 3663, 3675, clear_air=True, preserve_trees=False)

    # 2. Clear all legacy buildings, fences, melons, trailers, East Gate barricade, and stale props inside compound + road edges
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            in_main = (-4060 <= x <= -3952 and 3616 <= z <= 3702)
            in_west_road = (-4068 <= x <= -4055 and 3637 <= z <= 3654)
            in_east_road = (-3964 <= x <= -3946 and 3652 <= z <= 3666)
            preserve_t = _is_preserved_outer_tree(x, z)
            if not (in_main or in_west_road or in_east_road):
                # Still strip any stray forbidden/legacy Stalwar blocks in outer buffer
                for y in range(72, 108):
                    p = (x, y, z)
                    n = get(wb.view.block(p), "Name", "")
                    if n in FORBIDDEN_OUTPUT_BLOCKS or n in ("framedblocks:framed_fence", "minecraft:chiseled_quartz_block"):
                        wb.allow_protected.add(p)
                        wb.put(p, state("air"), force=True)
                    elif n == "framedblocks:framed_collapsible_block":
                        be = wb.view.entities.get(p, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in FORBIDDEN_OUTPUT_BLOCKS:
                            wb.allow_protected.add(p)
                            wb.put(p, state("air"), force=True)
                continue

            for y in range(72, 108):
                p = (x, y, z)
                n = get(wb.view.block(p), "Name", "")
                if n in AIR:
                    continue
                if preserve_t and n in TREE_BLOCKS:
                    continue
                if preserve_t and n in SOIL_BLOCKS | PLANTS:
                    continue
                if in_east_road and not in_main:
                    # Demolish ALL legacy emerald_block / sponge / framed(sponge) / framed_fence & clear road above Y=73
                    if y >= 74 or n in FORBIDDEN_OUTPUT_BLOCKS or n == "framedblocks:framed_fence":
                        wb.allow_protected.add(p)
                        wb.put(p, state("air"), force=True)
                    elif n == "framedblocks:framed_collapsible_block":
                        be = wb.view.entities.get(p, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in FORBIDDEN_OUTPUT_BLOCKS:
                            wb.allow_protected.add(p)
                            wb.put(p, state("air"), force=True)
                    continue
                # Outside SE Barn/NE Barn/North/South borders keep natural hillside soil above Y=72
                if z <= 3622 and x >= -4022 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if z >= 3701 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if x <= -4057 and z >= 3654 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if x <= -4057 and z <= 3638 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if x >= -3966 and z <= 3652 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if x >= -3953 and z >= 3665 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if x >= -3970 and z >= 3694 and n in SOIL_BLOCKS | PLANTS | TREE_BLOCKS:
                    continue
                if n == "framedblocks:framed_collapsible_block" and (
                    preserve_t
                    or (z <= 3622 and x >= -4022)
                    or z >= 3701
                    or x <= -4057
                    or (x >= -3966 and z <= 3652)
                    or (x >= -3953 and z >= 3665)
                    or (x >= -3970 and z >= 3694)
                ):
                    be = wb.view.entities.get(p, {})
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                    if camo in SOIL_BLOCKS:
                        continue
                wb.allow_protected.add(p)
                wb.put(p, state("air"), force=True)

    # Also clean any orphaned collision_proxy inside ownership bounds
    for p, be in list(wb.view.entities.items()):
        if not wb.in_bounds(p):
            continue
        if get(be, "id") == "zcraft_decorations:collision_proxy":
            wb.allow_protected.add(p)
            wb.put(p, state("air"), force=True)

    # Fill the broken Central Shed subterranean trap pit (X=-4022..-4008, Y=68..71, Z=3654..3667)
    _allow_clear_box(wb, -4023, -4007, 68, 71, 3654, 3668, clear_air=False)
    for x in range(-4022, -4008):
        for z in range(3655, 3667):
            for y in range(68, 71):
                wb.set_block(x, y, z, "dirt")
            wb.set_block(x, GND_W, z, "smooth_stone")

    # 3. Grade base ground across the 3 natural ATP terraces:
    #    - West/Central/SW/South/Canopy zone: GND_W = Y=71 (feet Y=72)
    #    - North Garage & NE Barn & North Apron: GND_N = Y=72 (feet Y=73)
    #    - SE Terrace Barn & North Ramp: GND_SE = Y=73 (feet Y=74)
    def _ensure_solid_ground(x: int, z: int, top_y: int, mat: str):
        for y in range(top_y - 2, top_y):
            p = (x, y, z)
            if wb.name(p) in AIR | PLANTS or wb.name(p) in FORBIDDEN_OUTPUT_BLOCKS:
                wb.allow_protected.add(p)
                wb.put(p, state("dirt" if y < top_y - 1 else "stone"), force=True)
        wb.allow_protected.add((x, top_y, z))
        wb.set_block(x, top_y, z, mat)
        # Clear any stray dirt/grass block immediately above top_y inside active pads
        for cy in range(top_y + 1, 76):
            if wb.name((x, cy, z)) in SOIL_BLOCKS | PLANTS | FORBIDDEN_OUTPUT_BLOCKS:
                wb.allow_protected.add((x, cy, z))
                wb.put((x, cy, z), state("air"), force=True)

    # 3a. West Approach Road outside & through West Gate (X=-4068..-4045, Z=3639..3647, Y=71)
    #     Coherent gravel roadway + packed-earth tire ruts (ZERO random checkerboard noise!)
    for x in range(-4068, -4044):
        for z in range(3639, 3648):
            w = math.sin(x * 0.21) * math.cos(z * 0.35)
            if 3641 <= z <= 3645:
                if z in (3642, 3644):
                    mat = "coarse_dirt" if w > -0.2 else "gravel"
                else:
                    mat = "gravel" if w > -0.45 else "cobblestone"
            else:
                mat = "coarse_dirt" if w > 0.0 else "grass_block"
            _ensure_solid_ground(x, z, GND_W, mat)

    # 3b. Main West/Central/SW/East-Canopy Courtyard at Y=71 (feet Y=72)
    #     Smooth low-frequency concrete & worn gravel yard (ZERO checkerboard speckles!)
    for x in range(-4055, -3972):
        for z in range(3633, 3701):
            if x >= -4011 and z <= 3658:
                continue
            patch = math.sin(x * 0.16 + 0.7) * math.cos(z * 0.17 - 0.4)
            in_main_drive = (
                (-4053 <= x <= -4012 and 3640 <= z <= 3654)
                or (-4044 <= x <= -4024 and 3654 <= z <= 3673)
                or (-4008 <= x <= -3974 and 3659 <= z <= 3670)
                or (-3982 <= x <= -3974 and 3668 <= z <= 3695)
            )
            tire_rut = (
                (z in (3642, 3645) and -4053 <= x <= -4013)
                or (x in (-4036, -4032) and 3646 <= z <= 3672)
                or (z in (3663, 3666) and -4008 <= x <= -3976)
            )
            if tire_rut:
                mat = "clay" if patch > -0.25 else "gravel"
            elif in_main_drive:
                if patch > 0.42:
                    mat = "cobblestone"
                elif patch < -0.35:
                    mat = "gravel"
                else:
                    mat = "stone"
            else:
                if patch > 0.30:
                    mat = "coarse_dirt"
                elif patch < -0.45:
                    mat = "gravel"
                else:
                    mat = "grass_block"
            _ensure_solid_ground(x, z, GND_W, mat)

    # 3c. NW Building & North Courtyard Strip (X=-4037..-4012, Z=3617..3638, Y=71)
    for x in range(-4037, -4012):
        for z in range(3617, 3639):
            if _is_preserved_outer_tree(x, z):
                continue
            patch = math.sin(x * 0.19) * math.cos(z * 0.21)
            mat = "gravel" if (x >= -4022 and z >= 3628 and patch > -0.1) else ("coarse_dirt" if patch > 0.25 else "grass_block")
            _ensure_solid_ground(x, z, GND_W, mat)

    # 3d. North 3-Bay Garage + NE Barn + Wide Concrete Apron at LIVE Y=72 (feet Y=73)
    for x in range(-4011, -3965):
        for z in range(3623, 3659):
            patch = math.sin(x * 0.18 + 1.1) * math.cos(z * 0.18 - 0.5)
            if z >= 3649:
                tire = (x in (-4006, -4004, -3999, -3997, -3991, -3989, -3977, -3975) and z <= 3656)
                if tire:
                    mat = "clay" if patch > -0.3 else "stone"
                elif patch > 0.48:
                    mat = "cobblestone"
                else:
                    mat = "smooth_stone" if patch > -0.25 else "stone"
            else:
                mat = "smooth_stone" if patch > -0.4 else "stone"
            _ensure_solid_ground(x, z, GND_N, mat)

    # 3e. Smooth Walkable & Drivable 0.5m FramedBlocks Ramp Transitions between Y=71 and Y=72!
    # West edge of North Apron (X=-4012, Z=3649..3658): ramps smoothly from X=-4013 (Y=71) up to X=-4011 (Y=72)
    for z in range(3649, 3659):
        wb.set_block(-4012, GND_W, z, "stone")
        wb.put_collapsible((-4012, GND_N, z), "smooth_stone", "up", up_ew(2, 14))
    # Widen West walkway beside North Garage (X=-4011..-4012) cleanly along full West Garage wall Z=3623..3648!
    for z in range(3623, 3649):
        _ensure_solid_ground(-4012, z, GND_N, "stone")
        wb.set_block(-4013, GND_W, z, "stone")
        wb.put_collapsible((-4013, GND_N, z), "smooth_stone", "up", up_ew(2, 14))
    # South edge of North Apron (Z=3659, X=-4011..-3966): ramps smoothly from Z=3660 (Y=71) up to Z=3658 (Y=72)
    for x in range(-4011, -3965):
        wb.set_block(x, GND_W, 3659, "stone")
        wb.put_collapsible((x, GND_N, 3659), "smooth_stone", "up", up_ns(14, 2))
    # Corner tile (-4012, 72, 3659): gentle outer corner slope
    wb.set_block(-4012, GND_W, 3659, "stone")
    wb.put_collapsible((-4012, GND_N, 3659), "smooth_stone", "up", (2, 2, 2, 14))

    # 3f. SE Higher Terrace Barn Pad & Smooth East Gate Truck Road Ramp (X=-3966..-3946, Z=3653..3665)
    #     Connects NE Barn Apron (Y=72) smoothly up a 0.5-block FramedBlocks ramp at X=-3962 onto the
    #     level Y=73 Eastern Gravel Road (X=-3961..-3946, Z=3656..3662) with ZERO vertical cliff!
    for x in range(-3971, -3953):
        for z in range(3663, 3693):
            patch = math.sin(x * 0.21) * math.cos(z * 0.21)
            mat = "gravel" if (z <= 3665 and patch > -0.2) else ("stone" if patch > -0.35 else "cobblestone")
            _ensure_solid_ground(x, z, GND_SE, mat)

    # Backfill old Stalwar SE Barn east wall trench (X=-3953..-3952, Z=3665..3693) flush with natural hill (X=-3951)
    # AND backfill South edge Z=3693 behind SE Barn South wall (Z=3692) flush with South hillside (Z=3694)
    # so ZERO one-way drop ditch remains around SE Barn!
    for z in range(3665, 3694):
        hill_y = 73 if z <= 3679 else (74 if z <= 3683 else (75 if z <= 3692 else 76))
        for x in (-3953, -3952):
            for y in range(70, hill_y):
                wb.allow_protected.add((x, y, z))
                wb.set_block(x, y, z, "dirt")
            wb.allow_protected.add((x, hill_y, z))
            wb.set_block(x, hill_y, z, "grass_block")
    for x in range(-3970, -3953):
        south_y = 74 if x <= -3967 else (75 if x <= -3959 else 76)
        for y in range(70, south_y):
            wb.allow_protected.add((x, y, 3693))
            wb.set_block(x, y, 3693, "dirt")
        wb.allow_protected.add((x, south_y, 3693))
        wb.set_block(x, south_y, 3693, "grass_block")
        if wb.name((x, 73, 3694)) in AIR and wb.name((x, 74, 3694)) in AIR:
            _ensure_solid_ground(x, 3694, south_y, "grass_block")
    # Fill narrow 1-block ditch behind old NE Barn east fence (X=-3966..-3962, Z=3629..3652) flush with Y=73 hillside
    for z in range(3629, 3653):
        for x in range(-3966, -3958):
            if wb.name((x, 72, z)) in AIR and wb.name((x, 73, z)) in AIR:
                _ensure_solid_ground(x, z, GND_SE, "grass_block")

    # Smooth East Gate Approach & 7m Open Eastern Truck Road (Z=3656..3662, X=-3966..-3946)
    for z in range(3653, 3666):
        is_road = 3656 <= z <= 3662
        is_rut = z in (3658, 3660)
        # West of gate (X=-3966..-3963): smooth level Y=72 connecting to NE Barn Apron
        for x in range(-3966, -3962):
            if is_road:
                mat = "coarse_dirt" if is_rut else "gravel"
            else:
                mat = "coarse_dirt" if z in (3655, 3663) else "grass_block"
            _ensure_solid_ground(x, z, GND_N, mat)
        # Gate threshold ramp (X=-3962): single-layer 0.5m FramedBlocks slope from Y=72 (West) -> Y=73 (East)!
        if is_road:
            _ensure_solid_ground(-3962, z, GND_N, "stone")
            wb.put_collapsible((-3962, GND_SE, z), "gravel" if not is_rut else "cobblestone", "up", up_ew(2, 14))
        elif z in (3653, 3654, 3655, 3663, 3664, 3665):
            # Flanking verges rise smoothly from Y=72 to Y=73
            _ensure_solid_ground(-3962, z, GND_N, "dirt")
            wb.put_collapsible((-3962, GND_SE, z), "grass_block", "up", up_ew(2, 14))
        # East of gate (X=-3961..-3946): level Y=73 matching existing Eastern Gravel Road seamlessly!
        for x in range(-3961, -3945):
            w = math.sin(x * 0.22) * math.cos(z * 0.27)
            if is_road:
                if is_rut:
                    mat = "coarse_dirt" if w > -0.25 else "gravel"
                else:
                    mat = "gravel" if w > -0.45 else "cobblestone"
            elif z in (3655, 3663):
                mat = "coarse_dirt" if w > -0.1 else "grass_block"
            else:
                mat = "grass_block"
            _ensure_solid_ground(x, z, GND_SE, mat)

    # Smooth North Drive Ramp connecting NE Barn Apron (Y=72, Z=3658) -> SE Barn North Apron (Y=73, Z=3663)
    for x in range(-3971, -3966):
        _ensure_solid_ground(x, 3659, GND_N, "gravel")
        _ensure_solid_ground(x, 3660, GND_N, "cobblestone")
        _ensure_solid_ground(x, 3661, GND_N, "stone")
        wb.put_collapsible((x, GND_SE, 3661), "cobblestone", "up", up_ns(2, 14))
        _ensure_solid_ground(x, 3662, GND_SE, "gravel")
    for x in range(-3966, -3962):
        _ensure_solid_ground(x, 3662, GND_N, "stone")
        wb.put_collapsible((x, GND_SE, 3662), "cobblestone", "up", up_ns(2, 14))

    # Smooth single-layer FramedBlocks grass_block bank along West terrace drop (X=-3973..-3972, Z=3662..3695)
    # (Skip West Stairs of SE Barn at Z=3677..3679!)
    for z in range(3662, 3696):
        if 3677 <= z <= 3679:
            continue
        # X=-3973 rises gently from Y=71 (West) to Y=72 (East)
        wb.set_block(-3973, GND_W, z, "dirt")
        wb.put_collapsible((-3973, GND_N, z), "grass_block", "up", up_ew(2, 14))
        # X=-3972 rises gently from Y=72 (West) to Y=73 (East)
        wb.set_block(-3972, GND_W, z, "dirt")
        wb.set_block(-3972, GND_N, z, "dirt")
        wb.put_collapsible((-3972, GND_SE, z), "grass_block", "up", up_ew(2, 14))

    # Clean outer west/south perimeter ground transition (fill any single-block holes)
    for x in range(-4056, -4035):
        for z in range(3674, 3701):
            if wb.name((x, GND_W, z)) in AIR:
                _ensure_solid_ground(x, z, GND_W, "grass_block")


# ---------------------------------------------------------------------------
# PHASE 2: WEST GATE, CHECKPOINT BARRICADES & BRICK DISPATCH GATEHOUSE
# ---------------------------------------------------------------------------

def build_west_gate_and_gatehouse(wb: StudioWorkbench, solver):
    """Build West Main Road Gate (Z=3640..3646 open 7m!) + Roofed Brick Dispatch Gatehouse (X=-4058..-4052, Z=3647..3653)."""
    y0 = GND_W  # 71; feet = 72
    fy = y0 + 1

    # 1. North Battered Concrete Gate Pier at (-4056, Y=72..76, 3639)
    for y in range(fy, fy + 4):
        mat = "magenta_wool" if y == fy else ("emerald_ore" if y == fy + 1 else "stone_bricks")
        wb.set_block(-4056, y, 3639, mat)
    wb.put_collapsible((-4056, fy + 4, 3639), "stone_bricks", "up", (4, 4, 4, 4))
    wb.put_collapsible((-4057, fy, 3639), "stone_bricks", "up", up_ew(2, 14))
    wb.put_collapsible((-4055, fy, 3639), "stone_bricks", "up", up_ew(14, 2))

    # Solidly Grounded Vertically-Raised Steel Boom Barrier (Шлагбаум) attached to North Pier (-4056, Z=3640)
    # ZERO floating triangles — continuous vertical red-and-white arm resting directly on pivot housing!
    wb.set_block(-4056, fy, 3640, "nether_bricks")
    wb.set_block(-4056, fy + 1, 3640, "emerald_ore")
    _put_post(wb, (-4056, fy + 2, 3640), "bricks", axis="y")
    _put_post(wb, (-4056, fy + 3, 3640), "white_concrete", axis="y")
    _put_post(wb, (-4056, fy + 4, 3640), "bricks", axis="y")
    _put_post(wb, (-4056, fy + 5, 3640), "white_concrete", axis="y")

    # 2. Roofed Soviet Brick Dispatch Gatehouse (X=-4058..-4052, Z=3647..3653, 7x7m)
    #    Replaces the old outdoor grass desk with an authentic guarded ATP KPP!
    kx0, kx1, kz0, kz1 = -4058, -4052, 3647, 3653
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            wb.set_block(x, y0, z, "smooth_stone" if (kx0 < x < kx1 and kz0 < z < kz1) else "stone_bricks")
            on_x = x in (kx0, kx1)
            on_z = z in (kz0, kz1)
            if on_x or on_z:
                is_corner = on_x and on_z
                for y in range(fy, fy + 4):  # Y=72..75 (4m tall walls!)
                    if y == fy:
                        mat = "magenta_wool" if is_corner else "andesite"
                    elif is_corner:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    elif y == fy + 3:
                        mat = "stone_bricks"
                    else:
                        mat = _brick_mat(x, y, z, salt=107)
                    wb.set_block(x, y, z, mat)
            # Solid 16/16 concrete ceiling slab at Y=76 (supports interior deng_1 cleanly!)
            wb.set_block(x, fy + 4, z, "smooth_stone")

    # Sloped mono-pitch FramedBlocks corrugated metal roof on top of gatehouse (Y=77, sloping W -> E)
    for z in range(kz0 - 1, kz1 + 2):
        for dx, x in enumerate(range(kx0 - 1, kx1 + 2)):  # 9 cols: dx=0..8
            d_w = max(2, 16 - dx * 2)
            d_e = max(0, 14 - dx * 2)
            if d_w <= 2 and d_e == 0:
                d_w, d_e = 2, 1
            mat = "nether_bricks" if (z // 3) % 2 == 0 else "terracotta"
            wb.put_collapsible((x, fy + 5, z), mat, "up", up_ew(d_w, d_e))

    # Observation windows watching West Road (North & West walls) and Courtyard (East wall)
    for x in (-4057, -4056, -4054, -4053):
        _glass_pane(wb, x, fy + 1, kz0, "x")
        _glass_pane(wb, x, fy + 2, kz0, "x")
    for z in (3648, 3649, 3651):
        _glass_pane(wb, kx0, fy + 1, z, "z")
        _glass_pane(wb, kx0, fy + 2, z, "z")
    _glass_pane(wb, kx1, fy + 1, 3648, "z")
    _glass_pane(wb, kx1, fy + 2, 3648, "z")

    # Wide East Courtyard Doorway (X=-4052, Z=3650..3651, Y=72..74 = 2x3m!) + open hinged steel doors + sloped rain canopy
    wb.fill(kx1, kx1, fy, fy + 2, 3650, 3651, "air")
    wb.set_block(kx1, y0, 3650, "chiseled_stone_bricks")
    wb.set_block(kx1, y0, 3651, "chiseled_stone_bricks")
    _place_open_door(wb, kx1, fy, 3650, "iron_door", facing="west", hinge="right")
    _place_open_door(wb, kx1, fy, 3651, "iron_door", facing="west", hinge="left")
    for z in (3649, 3650, 3651, 3652):
        wb.put_collapsible((kx1 + 1, fy + 3, z), "nether_bricks", "up", up_ew(12, 2))
    wb.put_collapsible((kx1 + 1, fy + 2, 3649), "stone_bricks", "down", down_ew(12, 2))
    wb.put_collapsible((kx1 + 1, fy + 2, 3652), "stone_bricks", "down", down_ew(12, 2))

    # Gatehouse electrical harness: breaker panel (-4057, 72, 3652) -> wall cable -> ceiling cable -> deng_1!
    wb.route_bunker_cable((-4057, fy + 2, 3652), (-4057, fy + 3, 3652), mount="wall_west", require_min_len=2)
    wb.route_bunker_cable((-4057, fy + 3, 3651), (-4057, fy + 3, 3650), mount="wall_west", require_min_len=2)
    wb.set_block(-4056, fy + 3, 3650, "raidpack:bunker_cable", axis="x", mount="ceiling")
    _must_prop(wb, "deng_1", (-4055, fy + 3, 3650), "east", role="Светильник КПП", group="КПП АТП", allow_floating=True)

    # Gatehouse interior & flanking West Gate checkpoint barricades via LayoutSolver!
    # Reserve the entire 6m West Road vehicle lane (Z=3641..3646) + Gatehouse doorway!
    solver.reserve_corridor(-4068, -4042, fy, 3641, 3646, height=4, label="west_road_vehicle_lane")
    solver.reserve_doorway((-4052, fy, 3650), "east", depth=1, half_width=1, label="kpp_east_door")

    # Dispatch desk & equipment inside Gatehouse (replacing old grass desk!)
    desk = _must_exact(solver, "sfz_zmzhuozi", (-4056, fy, 3648), desired_front="south", role="Стол диспетчера КПП", group="КПП АТП")
    _must_exact(solver, "sfz_dengzi", (-4056, fy, 3649), desired_front="north", role="Стул диспетчера", group="КПП АТП", require_front_clear=False)
    _must_exact(solver, "sfz_taidengai", (-4057, fy + 1, 3648), desired_front="south", role="Настольная лампа КПП", group="КПП АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "bi_ji_ben", (-4056, fy + 1, 3648), desired_front="south", role="Ноутбук учёта КПП", group="КПП АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_laoshishouyinji", (-4055, fy + 1, 3648), desired_front="south", role="Радиоприёмник КПП", group="КПП АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_wenjiangui", (-4054, fy, 3652), desired_front="north", role="Журналы КПП", group="КПП АТП")
    _must_exact(solver, "dian_xiang_5", (-4057, fy, 3652), desired_front="east", role="Электрощит КПП", group="КПП АТП")
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-4055, fy, 3651), radius=1, seed=101, group="КПП АТП")

    # Flanking checkpoint barricades STRICTLY OUTSIDE the Z=3641..3646 vehicle lane!
    _must_exact(solver, "lu_zhang_2", (-4060, fy, 3639), desired_front="north", role="Бетонный блок севера ворот", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_shitouluzhang", (-4061, fy, 3648), desired_front="north", role="Бетонный блок юга ворот", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4053, fy, 3639), desired_front="west", role="Мешки с песком (север)", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4051, fy, 3639), desired_front="west", role="Мешки с песком (север)", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4049, fy, 3648), desired_front="west", role="Огневая точка (юг ворот)", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4047, fy, 3648), desired_front="west", role="Огневая точка (юг ворот)", group="Западные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_luzhang", (-4048, fy, 3639), desired_front="north", role="Внутренний бетонный блок ворот", group="Западные ворота АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_laji_4"], (-4050, fy, 3650), radius=1, seed=109, group="Западные ворота АТП")


# ---------------------------------------------------------------------------
# PHASE 3: NW 2-STORY BRICK ADMIN & LOOKOUT BUILDING (X=-4036..-4023, Z=3617..3638)
# ---------------------------------------------------------------------------

def build_nw_admin_building(wb: StudioWorkbench, solver):
    """Rebuild NW 2-Story Brick Admin & Lookout Building with walkable 2F stairs & pitched FramedBlocks roof."""
    x0, x1 = -4036, -4023  # 14m wide (even -> eaves -4037..-4022 = 16m!)
    z0, z1 = 3617, 3638    # 22m long
    y0 = GND_W             # 71
    f1 = y0 + 1            # 72 (1F feet, clear Y=72..75 = 4m!)
    f2_slab = f1 + 4       # 76 (2F timber floor)
    f2 = f2_slab + 1       # 77 (2F feet, walls up to Y=79, roof Y=80..84)

    # 1. Ground floor (Y=71) & 2F floor (Y=76)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            h = det_hash(x, y0, z, 201)
            if x0 < x < x1 and z0 < z < z1:
                if z >= 3628:
                    wb.set_block(x, y0, z, "spruce_planks" if h < 0.80 else "dark_oak_planks")
                else:
                    wb.set_block(x, y0, z, _floor_concrete(x, z, salt=203))
                wb.set_block(x, f2_slab, z, "spruce_planks")
            else:
                wb.set_block(x, y0, z, "stone_bricks")

    # 2. Exterior Brick & Concrete Pilaster Masonry (Y=72..79)
    pil_zs = {z0, 3622, 3627, 3633, z1}
    pil_xs = {x0, -4032, -4027, x1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
            for y in range(f1, f2_slab + 4):  # Y=72..79
                if y == f1:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y == f2_slab:
                    mat = "stone_bricks"
                elif y == f2_slab + 3:
                    mat = "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                else:
                    mat = _brick_mat(x, y, z, salt=211)
                wb.set_block(x, y, z, mat)

    # Battered concrete plinth skirts on West/East/South exterior (skipping doors!)
    for z in range(z0, z1 + 1):
        if z not in (3633, 3634):
            wb.put_collapsible((x1 + 1, f1, z), "stone_bricks", "up", up_ew(14, 2))
    for x in range(x0, x1 + 1):
        if x not in (-4031, -4030, -4029, -4028):
            wb.put_collapsible((x, f1, z1 + 1), "stone_bricks", "up", up_ns(14, 2))

    # 3. 1F & 2F Interior Partitions (Z=3627) dividing NW Admin into Barracks + Officer/Supply Rooms!
    for x in range(x0 + 1, x1):
        for y in range(f1, f2_slab):
            wb.set_block(x, y, 3627, "green_wool" if y <= f1 + 1 else "white_concrete")
        # 2F Partition (skip West stair landing X=-4035..-4034, solid elsewhere up to roof underside!)
        if x >= -4033:
            for y in range(f2, f2 + 3):
                wb.set_block(x, y, 3627, "green_wool" if y == f2 else "white_concrete")
    wb.fill(-4031, -4028, f1, f1 + 2, 3627, 3627, "air")
    wb.put_collapsible((-4031, f1 + 2, 3627), "stone_bricks", "down", down_ew(14, 2))
    wb.put_collapsible((-4028, f1 + 2, 3627), "stone_bricks", "down", down_ew(2, 14))
    wb.fill(-4031, -4029, f2, f2 + 2, 3627, 3627, "air")

    # 4. Ground Floor Entrances (2-wide x 3-tall) + Open Hinged Doors + Sloped Porch Canopy
    # South Courtyard Main Door (X=-4030..-4029, Z=3638, Y=72..74)
    wb.fill(-4030, -4029, f1, f1 + 2, z1, z1, "air")
    for dx in (-4030, -4029):
        wb.set_block(dx, y0, z1, "chiseled_stone_bricks")
    _place_open_door(wb, -4030, f1, z1, "oak_door", facing="north", hinge="left")
    _place_open_door(wb, -4029, f1, z1, "oak_door", facing="north", hinge="right")
    for x in range(-4031, -4027):
        wb.put_collapsible((x, f1 + 3, z1 + 1), "nether_bricks", "up", up_ns(12, 2))
    wb.put_collapsible((-4031, f1 + 2, z1 + 1), "stone_bricks", "down", down_ns(12, 2))
    wb.put_collapsible((-4028, f1 + 2, z1 + 1), "stone_bricks", "down", down_ns(12, 2))
    # East Side Door (X=-4023, Z=3633..3634, Y=72..74)
    wb.fill(x1, x1, f1, f1 + 2, 3633, 3634, "air")
    for dz in (3633, 3634):
        wb.set_block(x1, y0, dz, "chiseled_stone_bricks")

    # 5. Recessed Industrial Windows on 1F (Y=73..74) & 2F Lookout (Y=78..79)
    for x in (-4034, -4033, -4026, -4025):
        _glass_pane(wb, x, f1 + 1, z1, "x")
        _glass_pane(wb, x, f1 + 2, z1, "x")
        _glass_pane(wb, x, f2 + 1, z1, "x")
        _glass_pane(wb, x, f2 + 2, z1, "x")
    # 2F Central South Sniper/Lookout Window overlooking courtyard
    for x in (-4030, -4029):
        wb.set_block(x, f2, z1, "stone_bricks")
        _glass_pane(wb, x, f2 + 1, z1, "x")
        wb.set_block(x, f2 + 2, z1, "air")  # broken lookout pane!
    # West windows watching West Gate approach
    for z in (3629, 3630, 3635, 3636):
        _glass_pane(wb, x0, f1 + 1, z, "z")
        _glass_pane(wb, x0, f2 + 1, z, "z")
        _glass_pane(wb, x0, f2 + 2, z, "z")
    # East windows
    for z in (3620, 3621, 3624, 3625, 3629, 3630):
        _glass_pane(wb, x1, f1 + 1, z, "z")
        _glass_pane(wb, x1, f2 + 1, z, "z")

    # 6. Walkable 2-Wide Interior Wooden Staircase (1F Y=72 -> 2F Y=77)
    #    Along West wall of South Room: X=-4035..-4034, climbing NORTH Z=3633 (Y=72) -> Z=3629 (Y=76)
    #    Clear opening in 2F slab at X=-4035..-4034, Z=3629..3633 (full >=3.5m headroom!)
    for i in range(5):
        sz = 3633 - i
        sy = f1 + i  # 72..76
        for sx in (-4035, -4034):
            wb.set_block(sx, sy, sz, "spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(f1, sy):
                wb.set_block(sx, fy, sz, "spruce_planks")
            for cy in range(sy + 1, f2 + 4):
                wb.set_block(sx, cy, sz, "air")
    # 2F flush landing north of top step (X=-4035..-4034, Z=3627..3628, Y=76 solid, Y=77..79 clear)
    for sx in (-4035, -4034):
        for sz in (3627, 3628):
            wb.set_block(sx, f2_slab, sz, "spruce_planks")
            for cy in (f2, f2 + 1, f2 + 2):
                wb.set_block(sx, cy, sz, "air")
    # 2F Safety railing along East & South edges of stairwell opening (X=-4033, Z=3629..3633 & Z=3634)
    for z in range(3629, 3634):
        _iron_bar(wb, -4033, f2, z, n=(z > 3629), s=True)
    _iron_bar(wb, -4033, f2, 3634, n=True, w=True)
    _iron_bar(wb, -4034, f2, 3634, e=True, w=True)
    _iron_bar(wb, -4035, f2, 3634, e=True)

    # 7. Continuous Pitched FramedBlocks Gable Roof (Y=80..84, N-S ridge) + Brick Chimney
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=x0 - 1, x1=x1 + 1,
        z0=z0 - 1, z1=z1 + 1,
        y_eave=f2_slab + 4,  # 80
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="spruce_wood",
        gable_wall_ends=(z0, z1),
        gable_mat="bricks",
        add_vents=True,
    )
    # Brick chimney stack on NE roof slope (X=-4026..-4025, Z=3621, Y=81..86)
    for y in range(81, 87):
        wb.set_block(-4026, y, 3621, "bricks" if y < 86 else "cracked_stone_bricks")
        wb.set_block(-4025, y, 3621, "cracked_stone_bricks" if y == 84 else "bricks")
    wb.put_collapsible((-4026, 87, 3621), "stone_bricks", "up", (4, 4, 4, 4))
    wb.put_collapsible((-4025, 87, 3621), "stone_bricks", "up", (4, 4, 4, 4))

    # 8. Logical Electrical Run: 1F Breaker Box (-4035, 72, 3620) -> 1F ceiling lamps -> riser -> 2F ridge lamps!
    # Vertical cable on west wall (-4035, Y=74..75, 3620) + 1F ceiling spine (X=-4035..-4030, Z=3620, then Z=3620..3633 at X=-4030)
    wb.route_bunker_cable((-4035, f1 + 2, 3620), (-4035, f1 + 3, 3620), mount="wall_west", require_min_len=2)
    wb.route_bunker_cable((-4034, f1 + 3, 3620), (-4030, f1 + 3, 3620), mount="ceiling", require_min_len=4)
    wb.route_bunker_cable((-4030, f1 + 3, 3621), (-4030, f1 + 3, 3633), mount="ceiling", require_min_len=6)
    # Note: partition wall at Z=3627 is solid at Y=75 -> route stops at 3626 and continues at 3628? No! Open cable conduit hole or pass through at Z=3627!
    wb.set_block(-4030, f1 + 3, 3627, "raidpack:bunker_cable", axis="z", mount="ceiling")
    _must_prop(wb, "deng_1", (-4029, f1 + 3, 3622), "south", role="Светильник склада СЗ дома", group="СЗ дом АТП", allow_floating=True)
    _must_prop(wb, "deng_1", (-4029, f1 + 3, 3632), "south", role="Светильник казармы СЗ дома", group="СЗ дом АТП", allow_floating=True)

    # 2F Continuous Electrical Run: 2F Sub-Panel (-4035, 77, 3618) -> stepped cleanly up solid North brick gable Z=3618
    # straight into continuous Y=81 ceiling ridge trunk (-4030, 81, 3619..3634) -> BOTH 2F deng_1 lamps (ZERO dead stubs!)
    wb.route_bunker_cable((-4035, f2 + 2, 3618), (-4033, f2 + 2, 3618), mount="wall_north", require_min_len=3)
    wb.set_block(-4033, f2 + 3, 3618, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.set_block(-4032, f2 + 3, 3618, "raidpack:bunker_cable", axis="x", mount="wall_north")
    wb.route_bunker_cable((-4032, 81, 3618), (-4030, 81, 3618), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-4030, 81, 3619), (-4030, 81, 3634), mount="ceiling", require_min_len=6)
    _must_prop(wb, "deng_1", (-4029, 81, 3623), "south", role="Светильник 2эт офицерской СЗ дома", group="СЗ дом 2эт", allow_floating=True)
    _must_prop(wb, "deng_1", (-4029, 81, 3633), "south", role="Светильник 2эт казармы СЗ дома", group="СЗ дом 2эт", allow_floating=True)

    # 9. Declarative 1F & 2F Interiors
    solver.reserve_doorway((-4030, f1, z1), "south", depth=2, half_width=2, label="nw_south_door")
    solver.reserve_doorway((x1, f1, 3633), "east", depth=2, half_width=1, label="nw_east_door")
    solver.reserve_corridor(-4031, -4028, f1, 3621, 3626, height=3, label="nw_1f_north_room_center")
    solver.reserve_corridor(-4031, -4029, f1, 3625, 3637, height=3, label="nw_1f_hall")
    solver.reserve_corridor(-4035, -4033, f1, 3628, 3636, height=4, label="nw_1f_stair")
    solver.reserve_corridor(-4035, -4032, f2, 3626, 3633, height=3, label="nw_2f_landing")
    solver.reserve_corridor(-4031, -4029, f2, 3621, 3634, height=3, label="nw_2f_central_spine")

    # 1F North Supply Room (Z=3618..3626)
    _must_exact(solver, "dian_xiang_6", (-4035, f1, 3620), desired_front="east", role="Щит СЗ здания", group="СЗ дом АТП")
    _must_wall(solver, "huo_jia_3", "north", z0, [-4031, -4030], f1, role="Стеллаж припасов", group="СЗ дом АТП")
    _must_wall(solver, "sfz_huojiaman", "north", z0, [-4027, -4026], f1, role="Стеллаж бандитов", group="СЗ дом АТП")
    _must_wall(solver, "sfz_cangkuxiangzi", "east", x1, [3620, 3621], f1, role="Ящики снабжения", group="СЗ дом АТП")
    _must_wall(solver, "wu_zi_xiang_11", "east", x1, [3624, 3625], f1, role="Тара инвентаря", group="СЗ дом АТП")
    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_laji_4", "sfz_shuipinglaji"], (-4033, f1, 3624), radius=2, seed=221, group="СЗ дом АТП")

    # 1F South Barracks Room (Z=3628..3637)
    _must_exact(solver, "sfz_mubanchuang_2", (-4024, f1, 3629), desired_front="west", role="Койка бандита", group="СЗ дом АТП")
    _must_exact(solver, "sfz_mubanchuang_2", (-4024, f1, 3636), desired_front="west", role="Койка бандита", group="СЗ дом АТП")
    _must_wall(solver, "tie_gui_1", "north", 3627, [-4026], f1, role="Шкафчик", group="СЗ дом АТП")
    _must_exact(solver, "sfz_zhuozi_5", (-4027, f1, 3630), desired_front="west", role="Стол казармы", group="СЗ дом АТП")
    _must_exact(solver, "sfz_dengzi", (-4028, f1, 3630), desired_front="east", role="Табурет", group="СЗ дом АТП", require_front_clear=False)
    _must_exact(solver, "sfz_heisebeibao", (-4026, f1, 3635), desired_front="west", role="Рюкзак бандита", group="СЗ дом АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_laji_4"], (-4028, f1, 3635), radius=2, seed=229, group="СЗ дом АТП")

    # 2F North Officer & Map Room (Z=3618..3626) — richly furnished with chair at desk!
    _must_exact(solver, "dian_xiang_5", (-4035, f2, 3618), desired_front="south", role="Щиток 2эт СЗ дома", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_zmzhuozi", (-4024, f2, 3622), desired_front="west", role="Командирский стол 2эт", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_dengzi", (-4026, f2, 3622), desired_front="east", role="Стул командира 2эт", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_taidengai", (-4024, f2 + 1, 3621), desired_front="west", role="Настольная лампа 2эт", group="СЗ дом 2эт", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "bi_ji_ben", (-4024, f2 + 1, 3622), desired_front="west", role="Ноутбук с картами 2эт", group="СЗ дом 2эт", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_laoshishouyinji", (-4024, f2 + 1, 3623), desired_front="west", role="Радиостанция 2эт", group="СЗ дом 2эт", allow_tabletop=True, require_front_clear=False)
    _must_wall(solver, "sfz_wenjiangui", "north", z0, [-4031, -4030], f2, role="Картотека карт 2эт", group="СЗ дом 2эт")
    _must_wall(solver, "sfz_baoxiangui", "north", z0, [-4028], f2, role="Сейф главаря 2эт", group="СЗ дом 2эт")
    _must_wall(solver, "tie_gui_1", "north", z0, [-4026], f2, role="Шкафчик снаряжения", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_mubanchuang_2", (-4035, f2, 3622), desired_front="east", role="Койка офицера 2эт", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_cangkuxiangzi", (-4026, f2, 3626), desired_front="north", role="Ящик карт и патронов", group="СЗ дом 2эт", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4", "sfz_shuipinglaji"], (-4031, f2, 3623), radius=2, seed=231, group="СЗ дом 2эт")

    # 2F South Bandit Barracks & Sniper Lookout (Z=3628..3637)
    _must_exact(solver, "sfz_mubanchuang_2", (-4024, f2, 3629), desired_front="west", role="Койка бойца 2эт", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_mubanchuang_2", (-4024, f2, 3634), desired_front="west", role="Койка бойца 2эт", group="СЗ дом 2эт")
    _must_wall(solver, "tie_gui_2", "north", 3627, [-4026], f2, role="Шкафчик бойца", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_zhuozi_5", (-4027, f2, 3631), desired_front="west", role="Стол инструктажа 2эт", group="СЗ дом 2эт")
    _must_exact(solver, "sfz_dengzi", (-4028, f2, 3631), desired_front="east", role="Табурет инструктажа", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4031, f2, 3636), desired_front="south", role="Мешки с песком наблюдателя", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_csdanyaoxiang", (-4027, f2, 3636), desired_front="north", role="Ящик патронов наблюдателя", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4029, f2, 3635), desired_front="south", role="Табурет наблюдателя", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_lvsebeibao", (-4034, f2, 3636), desired_front="east", role="Рюкзак снайпера", group="СЗ дом 2эт", require_front_clear=False)
    _must_exact(solver, "sfz_zhixiang", (-4035, f2, 3636), desired_front="east", role="Коробка сухпайков", group="СЗ дом 2эт", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_sanluodebaozhi", "sfz_dishangguantou_1", "sfz_laji_4"], (-4030, f2, 3633), radius=2, seed=233, group="СЗ дом 2эт")


# ---------------------------------------------------------------------------
# PHASE 4: NORTH 3-BAY REPAIR GARAGE & HERO SOVIET ZIL-130 TRUCK
#          (X=-4010..-3986, Z=3623..3648, LIVE FLOOR Y=72 / FEET Y=73!)
# ---------------------------------------------------------------------------

def _build_zil_130_truck(wb: StudioWorkbench, x_center: int, y_feet: int, z_rear: int):
    """Build a Svalka Depot-grade unified 5-wide Soviet ZIL-130 flatbed utility truck facing SOUTH (+Z).

    Footprint: X = x_center-2..x_center+2 (5m uniform width — matched front & rear axle tracks!),
    Z = z_rear..z_rear+11 (12m long), Y = y_feet..y_feet+3.
    ZERO missing cargo walls, ZERO floating running-board wings, ZERO bulldozer bumper, ZERO cube headlights,
    ZERO banned blocks (100% HD STALKER_X256)!
    """
    CAB = "light_blue_wool"     # Classic Soviet ZIL-130 dusty blue cab & wheel arches
    TRIM = "gray_wool"          # Soviet radiator grille & roof belt trim
    RUST = "nether_bricks"      # Dark rusted steel chassis rails & sleek low bumpers
    STEEL = "cyan_terracotta"   # Weathered cab trim & engine bay
    TIRE = "black_wool"         # Heavy rubber tires (matched 5-wide track on front & rear!)

    def p(v: int, dy: int, u: int) -> tuple[int, int, int]:
        return (x_center + v, y_feet + dy, z_rear + u)

    for u in range(12):  # u=0..5 cargo bed, u=6..8 cab, u=9..11 hood & front grille
        is_bed = u <= 5
        is_cab = 6 <= u <= 8
        is_hood = u >= 9
        for v in (-2, -1, 0, 1, 2):
            is_edge = abs(v) == 2
            # dy=0 (Y=73): Matched-width heavy tires (u in (1, 2, 9, 10) on v=+-2) + sleek low FramedBlocks bumpers & chassis!
            if is_edge and u in (1, 2, 9, 10):
                wb.set_block(*p(v, 0, u), TIRE)
            elif u in (0, 11) and not is_edge:
                wb.put_collapsible(p(v, 0, u), RUST, "down", (7, 7, 7, 7))
            elif abs(v) == 1 and 1 <= u <= 10:
                wb.put_collapsible(p(v, 0, u), RUST, "down", (8, 8, 8, 8))

            # dy=1 (Y=74): Complete timber flatbed, full-width 5m cab, curved front fenders & sleek grille!
            if is_bed:
                wb.set_block(*p(v, 1, u), "spruce_wood" if (is_edge or u in (0, 5)) else "spruce_planks")
            elif is_cab:
                wb.set_block(*p(v, 1, u), CAB if u != 7 else STEEL)
            else:  # is_hood (u=9..11)
                if not is_edge:
                    if u == 11:
                        # Sleek low FramedBlocks ZIL-130 front radiator grille & nose (NO bulldozer wall, NO cube headlights!)
                        wb.put_collapsible(p(v, 1, u), TRIM if v == 0 else CAB, "up", (11, 11, 11, 11))
                    else:
                        wb.set_block(*p(v, 1, u), CAB)
                elif u == 9:
                    # Curved wheel-arch fender directly over front tire!
                    wb.put_collapsible(p(v, 1, u), CAB, "up", (10, 10, 10, 10))
                elif u == 10:
                    # Sloped front fender nose dipping cleanly toward bumper!
                    wb.put_collapsible(p(v, 1, u), CAB, "up", up_ns(10, 5))

            # dy=2..3 (Y=75..76): Complete 4-sided drop-side bed boards + glazed panoramic cab + rounded Soviet roof!
            if is_bed:
                if is_edge or u in (0, 5):
                    # 100% COMPLETE FramedBlocks drop-side boards all around (ZERO missing right-side blocks!)
                    wb.put_collapsible(p(v, 2, u), "spruce_planks", "up", (9, 9, 9, 9))
                elif 1 <= u <= 3 and v == -1:
                    wb.set_block(*p(v, 2, u), "spruce_wood", axis="z")
                elif u in (3, 4) and v == 1:
                    wb.set_block(*p(v, 2, u), "terracotta")
            elif is_cab:
                if u == 8 or is_edge:
                    wb.set_block(*p(v, 2, u), CAB if (u == 6 and is_edge) else "gray_stained_glass")
                else:
                    wb.set_block(*p(v, 2, u), RUST if u == 7 else CAB)
                # Rounded FramedBlocks ZIL-130 roof (dy=3)
                if v == -2:
                    ds = up_ew(4, 11)
                elif v == 2:
                    ds = up_ew(11, 4)
                else:
                    ds = (12, 12, 12, 12)
                wb.put_collapsible(p(v, 3, u), TRIM if u == 7 else CAB, "up", ds)
            elif is_hood and u == 9 and v == 0:
                # Subtle hood intake/bonnet crown ridge
                wb.put_collapsible(p(v, 2, u), CAB, "up", up_ns(5, 2))
    # Subtle flush headlight buttons on front nose corners (u=11, dy=1 -> wait: button on u=12!)
    for v in (-1, 1):
        wb.set_block(*p(v, 1, 12), "stone_button", face="wall", facing="south", powered="false")
    wb.features["zil_130_trucks"] += 1


def build_north_3bay_garage(wb: StudioWorkbench, solver):
    """Rebuild North 3-Bay Repair Garage at LIVE floor Y=72 (feet Y=73) with 3 wide 5x4m truck bays & ZIL-130!"""
    x0, x1 = -4010, -3986  # 25m wide (odd -> center ridge X=-3998!)
    z0, z1 = 3623, 3648    # 26m deep
    y0 = GND_N             # 72 (live ground!)
    fy = y0 + 1            # 73 (feet!)
    y_eave = fy + 6        # 79 (6m tall industrial walls Y=73..78!)

    # 1. Concrete workshop floor at Y=72 with oil wear in each bay
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            in_bay_oil = (
                (-4008 <= x <= -4004 or -4000 <= x <= -3996 or -3992 <= x <= -3988)
                and 3628 <= z <= 3646
            )
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=301, heavy=in_bay_oil))

    # 2. Exterior Masonry Walls (Y=73..78) with concrete pilasters
    pil_xs = {x0, -4002, -3994, x1}
    pil_zs = {z0, 3630, 3638, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
            for y in range(fy, y_eave):  # Y=73..78
                if y == fy:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y == y_eave - 1:
                    mat = "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                else:
                    mat = _brick_mat(x, y, z, salt=313)
                wb.set_block(x, y, z, mat)

    # 3. THREE REAL WIDE 5x4m OPEN TRUCK GARAGE BAYS on South Courtyard Facade (Z=3648)!
    #    Bay 1: X=-4008..-4004 | Bay 2: X=-4000..-3996 (ZIL-130!) | Bay 3: X=-3992..-3988
    bays = [
        (-4008, -4004, False),
        (-4000, -3996, True),
        (-3992, -3988, False),
    ]
    for bx0, bx1, tall in bays:
        wb.fill(bx0, bx1, fy, fy + 4, z1, z1, "air")
        # Hazard-striped concrete jambs (emerald_ore = yellow-black hazard steel in STALKER_X256!)
        for jx in (bx0 - 1, bx1 + 1):
            for y in range(fy, fy + 4):
                wb.set_block(jx, y, z1, "emerald_ore")
        # Partially rolled corrugated steel garage shutter at top
        for x in range(bx0, bx1 + 1):
            wb.set_block(x, fy + 5, z1, "cyan_concrete")
            if not tall:
                wb.put_collapsible((x, fy + 4, z1), "cyan_concrete", "down", (10, 10, 10, 10))
            else:
                wb.put_collapsible((x, fy + 4, z1), "redstone_ore", "down", (5, 5, 5, 5))
        # Chamfered concrete corner haunches framing the bay entrance
        hy = fy + 4 if tall else fy + 3
        wb.put_collapsible((bx0, hy, z1), "stone_bricks", "down", down_ew(14, 2))
        wb.put_collapsible((bx1, hy, z1), "stone_bricks", "down", down_ew(2, 14))
        # Outer concrete drip cornice above each bay at Z=3649, Y=78
        for x in range(bx0 - 1, bx1 + 2):
            wb.put_collapsible((x, fy + 5, z1 + 1), "stone_bricks", "down", down_ns(10, 2))

    # 4. Internal Open Concrete Pier Arcades separating Bay 1 / Bay 2 / Bay 3 (ZERO solid blocking walls!)
    for px in (-4002, -3994):
        for pz in (3630, 3638):
            for y in range(fy, y_eave):  # Y=73..78
                wb.set_block(px, y, pz, "magenta_wool" if y == fy else ("gray_wool" if y % 2 == 0 else "stone_bricks"))
        # Continuous overhead concrete tie-beam along pier lines at Y=78 (Z=3624..3647)
        for z in range(z0 + 1, z1):
            if z not in (3630, 3638):
                wb.put_collapsible((px, y_eave - 1, z), "stone_bricks", "down", (8, 8, 8, 8))

    # 5. Recessed High Industrial Ribbon Windows (West, East, North walls)
    for wz0, wz1 in ((3625, 3628), (3632, 3636), (3640, 3645)):
        for z in range(wz0, wz1 + 1):
            wb.set_block(x0, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x0, fy + 3, z, "z")
            _glass_pane(wb, x0, fy + 4, z, "z")
            wb.set_block(x1, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x1, fy + 3, z, "z")
            _glass_pane(wb, x1, fy + 4, z, "z")
    for wx0, wx1 in ((-4008, -4004), (-4000, -3996), (-3992, -3988)):
        for x in range(wx0, wx1 + 1):
            wb.set_block(x, fy + 2, z0, "stone_bricks")
            _glass_pane(wb, x, fy + 3, z0, "x")
            _glass_pane(wb, x, fy + 4, z0, "x")

    # 6. Monumental Pitched FramedBlocks Corrugated Metal Gable Roof (N-S ridge along X=-3998, Y=79..85)
    #    Width X=-4011..-3985 = 27m (odd! half=13 -> Y=79 to Y=85, monumental South Factory Gable!)
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=x0 - 1, x1=x1 + 1,
        z0=z0 - 1, z1=z1 + 1,
        y_eave=y_eave,  # 79
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(z0, z1),
        gable_mat="bricks",
        add_vents=True,
    )
    # Add high South Factory Gable Clerestory Windows right above the 3 bays (Z=3648, Y=80..81)!
    for x in (-4003, -4002, -4001, -3999, -3998, -3997, -3995, -3994, -3993):
        if wb.name((x, 80, z1)) in ("minecraft:bricks", "minecraft:stone_bricks"):
            _glass_pane(wb, x, 80, z1, "x")

    # 7. Monolithic Haunched Concrete Ceiling Girders (E-W at Z=3630, 3638, Y=78)
    #    + Solid 16/16 Concrete Lamp Spine Beams down each Bay Center (X=-4006, -3998, -3990, Y=79)
    for gz in (3630, 3638):
        for span_a, span_b in ((-4009, -4003), (-4001, -3995), (-3993, -3987)):
            wb.build_monolithic_beam(axis="x", span_min=span_a, span_max=span_b, cross_coord=gz, y_beam=y_eave - 1, material="stone_bricks", depth=8)

    # Overhead Yellow-Black Bridge Hoist Beam directly over Bay 2 ZIL-130 engine hood (Z=3641, Y=78)
    for x in range(-4001, -3995):
        wb.put_collapsible((x, y_eave - 1, 3641), "emerald_ore", "down", (10, 10, 10, 10))

    # Solid 16/16 ceiling lighting/cable spine beams spanning N-S at Y=80 (CLEAR ABOVE Y=78 cross-beams!)
    for bx in (-4006, -3998, -3990):
        for z in range(z0 + 1, z1):
            wb.set_block(bx, 80, z, "stone_bricks")

    # 8. Logical Electrical Network: Main Switchgear (-4008, 73, 3624) -> vertical riser -> North E-W bus (Y=79) -> 3 unbroken bay spines (Y=79) -> 6 deng_1 lamps!
    wb.route_bunker_cable((-4008, fy + 2, 3624), (-4008, 79, 3624), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-4008, 79, 3624), (-3990, 79, 3624), mount="wall_north", require_min_len=6)
    for bx in (-4006, -3998, -3990):
        wb.route_bunker_cable((bx, 79, 3625), (bx, 79, 3643), mount="ceiling", require_min_len=6)
        for lz in (3633, 3643):
            wb.set_block(bx, 79, lz, "air")
            _must_prop(wb, "deng_1", (bx, 79, lz), "south", role=f"Светильник гаража X={bx}", group="Гараж АТП", allow_floating=True)

    # 9. Hero Soviet ZIL-130 Cargo Truck parked cleanly inside Bay 2 (X=-4000..-3996, Z=3632..3643)!
    _build_zil_130_truck(wb, x_center=-3998, y_feet=fy, z_rear=3632)

    # 10. Declarative 3-Bay Workshop Interiors
    solver.reserve_corridor(-4009, -3987, fy, 3645, 3656, height=4, label="north_garage_apron")
    solver.reserve_corridor(-4007, -4005, fy, 3628, 3648, height=4, label="bay1_drive_lane")
    solver.reserve_corridor(-4000, -3996, fy, 3631, 3648, height=4, label="bay2_zil_envelope")
    solver.reserve_corridor(-3992, -3990, fy, 3628, 3648, height=4, label="bay3_drive_lane")
    solver.reserve_corridor(-4008, -3988, fy, 3633, 3636, height=3, label="cross_bay_passage")

    # Bay 1 (West: Electrical & Engine Power Bay)
    _must_exact(solver, "dian_xiang_8", (-4008, fy, 3624), desired_front="south", role="Главный щит гаража", group="Гараж Бокс 1")
    _must_wall(solver, "sfz_fadianji", "west", x0, [3627, 3628], fy, role="Дизель-генератор гаража", group="Гараж Бокс 1")
    _must_wall(solver, "dian_xiang_6", "west", x0, [3631, 3632], fy, role="Силовой шкаф бокса 1", group="Гараж Бокс 1")
    _must_wall(solver, "sfz_daxinggongjuxiang", "west", x0, [3638, 3639], fy, role="Ящик ключей бокса 1", group="Гараж Бокс 1")
    _must_wall(solver, "you_tong_1", "west", x0, [3642, 3643], fy, role="Бочки ГСМ бокса 1", group="Гараж Бокс 1")
    _must_exact(solver, "sfz_youtong", (-4004, fy, 3625), desired_front="south", role="Бочка масла", group="Гараж Бокс 1", require_front_clear=False)

    # Bay 2 (Center: ZIL-130 Heavy Repair Bay)
    _must_wall(solver, "gong_zuo_tai_1", "north", z0, [-3998, -3999], fy, role="Верстак переборки двигателя", group="Гараж Бокс 2")
    _must_exact(solver, "wu_zi_xiang_3", (-4001, fy, 3625), desired_front="south", role="Инструментальная тележка", group="Гараж Бокс 2")
    _must_exact(solver, "sfz_luntai", (-3995, fy, 3625), desired_front="south", role="Запасное колесо ЗИЛ", group="Гараж Бокс 2", require_front_clear=False)
    _must_exact(solver, "sfz_luntai_2", (-3995, fy, 3627), desired_front="west", role="Снятая покрышка ЗИЛ", group="Гараж Бокс 2", require_front_clear=False)
    _must_exact(solver, "sfz_gongjuxiang", (-3995, fy, 3642), desired_front="west", role="Ящик инструмента у капота", group="Гараж Бокс 2", require_front_clear=False)

    # Bay 3 (East: Parts Storage & Fabrication Bay)
    _must_wall(solver, "huo_jia_3", "north", z0, [-3991, -3990], fy, role="Стеллаж запчастей бокса 3", group="Гараж Бокс 3")
    _must_wall(solver, "sfz_lantugongjutai", "east", x1, [3628, 3629], fy, role="Чертёжный верстак бокса 3", group="Гараж Бокс 3")
    _must_wall(solver, "sfz_huojiaman", "east", x1, [3632, 3633], fy, role="Стеллаж расходников", group="Гараж Бокс 3")
    _must_wall(solver, "sfz_duidiepeijianxiang", "east", x1, [3639, 3640], fy, role="Штабель запчастей", group="Гараж Бокс 3")
    _must_exact(solver, "di_niu_1", (-3993, fy, 3626), desired_front="south", role="Рохля бокса 3", group="Гараж Бокс 3", require_front_clear=False)

    # Localized garage oily rags & scrap clutter
    solver.place_floor_clutter_cluster(["sfz_laji_3", "sfz_laji_4"], (-4007, fy, 3637), radius=2, seed=341, group="Гараж АТП")
    solver.place_floor_clutter_cluster(["sfz_laji_3", "sfz_laji_5"], (-3998, fy, 3628), radius=2, seed=347, group="Гараж АТП")
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_zhixiang"], (-3990, fy, 3637), radius=2, seed=353, group="Гараж АТП")


# ---------------------------------------------------------------------------
# PHASE 5: NE BRICK FARM MACHINERY & STORAGE BARN (X=-3984..-3967, Z=3629..3655)
# ---------------------------------------------------------------------------

def build_ne_machinery_barn(wb: StudioWorkbench, solver):
    """Cohesively rebuild NE Barn at live Y=72 (feet Y=73) with 2m alley beside North Garage, pitched roof & depot interior."""
    x0, x1 = -3983, -3967  # 17m wide (odd -> center ridge X=-3975; leaves clean 2m alley X=-3985..-3984!)
    z0, z1 = 3629, 3655    # 27m long
    y0 = GND_N             # 72
    fy = y0 + 1            # 73
    y_eave = fy + 6        # 79

    # 1. Floor (Y=72) & Masonry Walls (Y=73..78)
    pil_xs = {x0, -3978, -3972, x1}
    pil_zs = {z0, 3636, 3642, 3649, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=401))
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
                for y in range(fy, y_eave):
                    if y == fy:
                        mat = "magenta_wool" if is_pil else "andesite"
                    elif y == y_eave - 1:
                        mat = "stone_bricks"
                    elif is_pil:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        mat = _brick_mat(x, y, z, salt=409)
                    wb.set_block(x, y, z, mat)

    # 2. Wide 5x4m Open South Barn Gate (X=-3977..-3973, Z=3655, Y=73..76) + West Alley Door (X=-3983, Z=3644..3645)
    wb.fill(-3977, -3973, fy, fy + 4, z1, z1, "air")
    for jx in (-3978, -3972):
        for y in range(fy, fy + 4):
            wb.set_block(jx, y, z1, "emerald_ore")
    for x in range(-3977, -3972):
        wb.set_block(x, fy + 5, z1, "cyan_concrete")
        wb.put_collapsible((x, fy + 4, z1), "cyan_concrete", "down", (8, 8, 8, 8))
    wb.put_collapsible((-3977, fy + 3, z1), "stone_bricks", "down", down_ew(14, 2))
    wb.put_collapsible((-3973, fy + 3, z1), "stone_bricks", "down", down_ew(2, 14))
    # West side door connecting to North Garage 2m alley
    wb.fill(x0, x0, fy, fy + 2, 3644, 3645, "air")
    wb.set_block(x0, y0, 3644, "chiseled_stone_bricks")
    wb.set_block(x0, y0, 3645, "chiseled_stone_bricks")

    # 3. High Industrial Ribbon Windows
    for wz0, wz1 in ((3631, 3634), (3638, 3640), (3651, 3653)):
        for z in range(wz0, wz1 + 1):
            wb.set_block(x0, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x0, fy + 3, z, "z")
            _glass_pane(wb, x0, fy + 4, z, "z")
            wb.set_block(x1, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x1, fy + 3, z, "z")
            _glass_pane(wb, x1, fy + 4, z, "z")
    for x in range(-3980, -3970):
        if x not in (-3978, -3972):
            wb.set_block(x, fy + 2, z0, "stone_bricks")
            _glass_pane(wb, x, fy + 3, z0, "x")
            _glass_pane(wb, x, fy + 4, z0, "x")

    # 4. Pitched FramedBlocks Gable Roof (N-S ridge X=-3975, Y=79..83) + Monolithic Beams + Solid Lamp Spine at Y=80!
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=x0 - 1, x1=x1 + 1,
        z0=z0 - 1, z1=z1 + 1,
        y_eave=y_eave,
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(z0, z1),
        gable_mat="bricks",
        add_vents=True,
    )
    for gz in (3636, 3642, 3649):
        wb.build_monolithic_beam(axis="x", span_min=x0 + 1, span_max=x1 - 1, cross_coord=gz, y_beam=y_eave - 1, material="stone_bricks", depth=8)
    # Solid 16/16 central ceiling spine beam at X=-3975, Y=80 (CLEAR ABOVE Y=78 cross-beams!)
    for z in range(z0 + 1, z1):
        wb.set_block(-3975, y_eave + 1, z, "stone_bricks")

    # 4b. Internal Masonry Workshop Partition along Z=3642 (wide 5m central drive-through arch X=-3977..-3973!)
    for x in range(x0 + 1, x1):
        if -3977 <= x <= -3973:
            continue
        for y in range(fy, fy + 4):  # Y=73..76
            wb.set_block(x, y, 3642, "magenta_wool" if y == fy else ("green_wool" if y == fy + 1 else "white_concrete"))
        wb.put_collapsible((x, fy + 4, 3642), "stone_bricks", "up", (4, 4, 4, 4))

    # 5. Logical Continuous Electrical Run: Breaker (-3981, 73, 3630) on solid North brick gable -> vertical riser ->
    #    North gable bus (Y=79) -> Center spine (Y=79) -> 3 deng_1 lamps (ZERO corner gap!)
    wb.route_bunker_cable((-3981, fy + 2, 3630), (-3981, y_eave, 3630), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-3980, y_eave, 3630), (-3975, y_eave, 3630), mount="wall_north", require_min_len=4)
    wb.route_bunker_cable((-3975, y_eave, 3631), (-3975, y_eave, 3651), mount="ceiling", require_min_len=6)
    for lz in (3635, 3643, 3651):
        wb.set_block(-3975, y_eave, lz, "air")
        _must_prop(wb, "deng_1", (-3975, y_eave, lz), "south", role="Светильник СВ ангара", group="СВ ангар АТП", allow_floating=True)

    # 6. Dense Svalka-Grade Machinery & Spare Parts Depot Interior (2 subdivided bays + shelving aisles!)
    solver.reserve_corridor(-3977, -3973, fy, 3633, 3657, height=4, label="ne_barn_central_drive")
    solver.reserve_doorway((x0, fy, 3644), "west", depth=2, half_width=1, label="ne_barn_west_door")

    # North Bay (Z=3630..3641): Heavy Machinery, Generator & Engine Repair Shop
    _must_exact(solver, "dian_xiang_5", (-3981, fy, 3630), desired_front="south", role="Щит СВ ангара", group="СВ ангар АТП")
    _must_exact(solver, "sfz_fadianji", (-3982, fy, 3633), desired_front="east", role="Генератор сельхозцеха", group="СВ ангар АТП")
    _must_wall(solver, "dian_xiang_6", "west", x0, [3637, 3638], fy, role="Силовой шкаф цеха", group="СВ ангар АТП")
    _must_wall(solver, "gong_zuo_tai_1", "north", z0, [-3976, -3975], fy, role="Ремонтный верстак СВ цеха", group="СВ ангар АТП")
    _must_wall(solver, "huo_jia_3", "north", z0, [-3971, -3970], fy, role="Стеллаж запчастей", group="СВ ангар АТП")
    _must_exact(solver, "wu_zi_xiang_3", (-3979, fy, 3632), desired_front="south", role="Инструментальная тележка", group="СВ ангар АТП")
    _must_exact(solver, "sfz_daxinggongjuxiang", (-3981, fy, 3641), desired_front="north", role="Большой ящик инструмента", group="СВ ангар АТП", require_front_clear=False)
    _must_wall(solver, "sfz_huojiaman", "east", x1, [3633, 3634], fy, role="Заполненный стеллаж деталей", group="СВ ангар АТП")
    _must_wall(solver, "sfz_duidiepeijianxiang", "east", x1, [3637, 3638], fy, role="Штабель деталей", group="СВ ангар АТП")
    _must_exact(solver, "you_tong_1", (-3969, fy, 3641), desired_front="north", role="Бочки моторного масла", group="СВ ангар АТП", require_front_clear=False)
    # North Bay inner machinery pallet row (flanking central drive!)
    _must_exact(solver, "wu_zi_xiang_11", (-3979, fy, 3636), desired_front="east", role="Контейнер тракторных узлов", group="СВ ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_luntai", (-3979, fy, 3639), desired_front="east", role="Тракторное колесо", group="СВ ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_cangkuxiangzi", (-3971, fy, 3636), desired_front="west", role="Ящик агрегатов", group="СВ ангар АТП", require_front_clear=False)

    # South Bay (Z=3643..3654): Receiving, Spare Parts Shelving & Pallet Loading Bay
    _must_wall(solver, "sfz_huojiaman", "west", x0, [3647, 3648], fy, role="Стеллаж приёмки", group="СВ ангар АТП")
    _must_wall(solver, "sfz_cangkuxiangzi", "west", x0, [3651, 3652], fy, role="Складские ящики", group="СВ ангар АТП")
    _must_exact(solver, "sfz_youtong", (-3982, fy, 3654), desired_front="east", role="Бочка солярки", group="СВ ангар АТП", require_front_clear=False)
    _must_wall(solver, "sfz_gangguandui", "east", x1, [3644, 3645], fy, role="Склад стальных труб", group="СВ ангар АТП")
    _must_wall(solver, "sfz_shuiniguan", "east", x1, [3647, 3648], fy, role="Бетонная труба", group="СВ ангар АТП")
    _must_exact(solver, "sfz_zhuozi_5", (-3968, fy, 3651), desired_front="west", role="Стол приёмки грузов", group="СВ ангар АТП")
    _must_exact(solver, "sfz_taidengai", (-3968, fy + 1, 3651), desired_front="west", role="Лампа кладовщика", group="СВ ангар АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-3970, fy, 3651), desired_front="east", role="Табурет кладовщика", group="СВ ангар АТП", require_front_clear=False)
    _must_wall(solver, "sfz_wenjiangui", "south", z1, [-3969], fy, role="Накладные СВ ангара", group="СВ ангар АТП")
    # South Bay inner shelving & pallet stacks flanking central drive!
    _must_exact(solver, "sfz_duidiepeijianxiang", (-3979, fy, 3648), desired_front="east", role="Паллета запчастей", group="СВ ангар АТП", require_front_clear=False)
    _must_exact(solver, "di_niu_1", (-3979, fy, 3652), desired_front="north", role="Гидравлическая рохля", group="СВ ангар АТП", require_front_clear=False)
    _must_exact(solver, "tie_jia_1", (-3971, fy, 3645), desired_front="west", role="Островной стеллаж", group="СВ ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_luntai_2", (-3971, fy, 3648), desired_front="west", role="Запасная шина", group="СВ ангар АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["zhi_xiang_1", "sfz_laji_4", "sfz_shuipinglaji"], (-3976, fy, 3638), radius=2, seed=421, group="СВ ангар АТП")
    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_laji_3", "sfz_laji_5"], (-3974, fy, 3649), radius=2, seed=427, group="СВ ангар АТП")
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_gongjuxiang"], (-3975, fy, 3633), radius=2, seed=433, group="СВ ангар АТП")


# ---------------------------------------------------------------------------
# PHASE 6: SE HIGHER-TERRACE BRICK BARN (X=-3971..-3954, Z=3666..3692)
# ---------------------------------------------------------------------------

def build_se_terrace_barn(wb: StudioWorkbench, solver):
    """Rebuild SE Terrace Barn at LIVE Y=73 (feet Y=74), strictly inside X<=-3952 (eave at X=-3953)."""
    x0, x1 = -3971, -3954  # 18m wide -> eaves X=-3972..-3953 (100% inside -3952!)
    z0, z1 = 3666, 3692    # 27m long
    y0 = GND_SE            # 73
    fy = y0 + 1            # 74
    y_eave = fy + 6        # 80

    # 1. Floor (Y=73) & Brick/Concrete Walls (Y=74..79)
    pil_xs = {x0, -3966, -3959, x1}
    pil_zs = {z0, 3673, 3680, 3686, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=501))
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
                for y in range(fy, y_eave):
                    if y == fy:
                        mat = "magenta_wool" if is_pil else "andesite"
                    elif y == y_eave - 1:
                        mat = "stone_bricks"
                    elif is_pil:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        mat = _brick_mat(x, y, z, salt=509)
                    wb.set_block(x, y, z, mat)

    # 2. Wide 5x4m North Gate (X=-3965..-3961, Z=3666, Y=74..77) + West Courtyard Door with wide stairs!
    wb.fill(-3965, -3961, fy, fy + 4, z0, z0, "air")
    for jx in (-3966, -3960):
        for y in range(fy, fy + 4):
            wb.set_block(jx, y, z0, "emerald_ore")
    for x in range(-3965, -3960):
        wb.set_block(x, fy + 5, z0, "cyan_concrete")
        wb.put_collapsible((x, fy + 4, z0), "cyan_concrete", "down", (8, 8, 8, 8))
    wb.put_collapsible((-3965, fy + 3, z0), "stone_bricks", "down", down_ew(14, 2))
    wb.put_collapsible((-3961, fy + 3, z0), "stone_bricks", "down", down_ew(2, 14))

    # West Doorway (X=-3971, Z=3677..3679, Y=74..76) + 3-wide exterior concrete stairs down from Y=73 to Y=71!
    wb.fill(x0, x0, fy, fy + 2, 3677, 3679, "air")
    for z in (3677, 3678, 3679):
        wb.set_block(x0, y0, z, "chiseled_stone_bricks")
        # Step down westwards: X=-3972 (Y=73 stair facing east), X=-3973 (Y=72 stair facing east) -> Y=71 lane!
        wb.set_block(x0 - 1, GND_W, z, "stone_bricks")
        wb.set_block(x0 - 1, GND_N, z, "stone_bricks")
        wb.set_block(x0 - 1, GND_SE, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(x0 - 2, GND_W, z, "stone_bricks")
        wb.set_block(x0 - 2, GND_N, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        for cy in range(74, 78):
            wb.set_block(x0 - 1, cy, z, "air")
            wb.set_block(x0 - 2, cy, z, "air")

    # 3. High Ribbon Windows
    for wz0, wz1 in ((3668, 3671), (3682, 3684), (3688, 3690)):
        for z in range(wz0, wz1 + 1):
            wb.set_block(x0, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x0, fy + 3, z, "z")
            _glass_pane(wb, x0, fy + 4, z, "z")
            wb.set_block(x1, fy + 2, z, "stone_bricks")
            _glass_pane(wb, x1, fy + 3, z, "z")
            _glass_pane(wb, x1, fy + 4, z, "z")

    # 4. Pitched FramedBlocks Gable Roof (Y=80..84) + Monolithic Beams + Solid Lamp Spine
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=x0 - 1, x1=x1 + 1,
        z0=z0 - 1, z1=z1 + 1,
        y_eave=y_eave,
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(z0, z1),
        gable_mat="bricks",
        add_vents=True,
    )
    for gz in (3673, 3680, 3686):
        wb.build_monolithic_beam(axis="x", span_min=x0 + 1, span_max=x1 - 1, cross_coord=gz, y_beam=y_eave - 1, material="stone_bricks", depth=8)
    # Solid 16/16 central ceiling spine beam at X=-3963, Y=81 (CLEAR ABOVE Y=79 cross-beams!)
    for z in range(z0 + 1, z1):
        wb.set_block(-3963, y_eave + 1, z, "stone_bricks")

    # 5. Logical Continuous Electrical Run: Breaker (-3969, 74, 3667) on solid North brick gable -> vertical riser ->
    #    North gable bus (Y=80) -> Center spine (Y=80) -> 3 deng_1 lamps (ZERO corner gap!)
    wb.route_bunker_cable((-3969, fy + 2, 3667), (-3969, y_eave, 3667), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-3968, y_eave, 3667), (-3963, y_eave, 3667), mount="wall_north", require_min_len=4)
    wb.route_bunker_cable((-3963, y_eave, 3668), (-3963, y_eave, 3688), mount="ceiling", require_min_len=6)
    for lz in (3672, 3680, 3688):
        wb.set_block(-3963, y_eave, lz, "air")
        _must_prop(wb, "deng_1", (-3963, y_eave, lz), "south", role="Светильник ЮВ склада", group="ЮВ склад АТП", allow_floating=True)

    # 6. Structured Soviet Contraband Warehouse Interior (multi-row shelving aisles + sorting bay!)
    solver.reserve_corridor(-3964, -3961, fy, 3664, 3687, height=4, label="se_barn_center_aisle")
    solver.reserve_corridor(-3971, -3957, fy, 3677, 3679, height=3, label="se_barn_cross_aisle")

    # Perimeter walls
    _must_exact(solver, "dian_xiang_5", (-3969, fy, 3667), desired_front="south", role="Щит ЮВ склада", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_huojiaman", "west", x0, [3670, 3671], fy, role="Стеллаж контрабанды", group="ЮВ склад АТП")
    _must_wall(solver, "huo_jia_3", "west", x0, [3674, 3675], fy, role="Стеллаж провизии", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_cangkuxiangzi", "west", x0, [3682, 3683], fy, role="Ящики трофеев", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_csdanyaoxiang", "west", x0, [3686, 3687], fy, role="Ящик боеприпасов", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_huojiaman", "west", x0, [3689, 3690], fy, role="Стеллаж снаряжения", group="ЮВ склад АТП")
    _must_wall(solver, "tie_jia_1", "east", x1, [3670, 3671], fy, role="Металлический стеллаж", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_huojiaman", "east", x1, [3674, 3675], fy, role="Стеллаж контрабанды", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_duidiepeijianxiang", "east", x1, [3681, 3682], fy, role="Штабель запчастей", group="ЮВ склад АТП")
    _must_wall(solver, "you_tong_1", "east", x1, [3686, 3687], fy, role="Бочки топлива", group="ЮВ склад АТП")
    _must_exact(solver, "sfz_lajidai", (-3955, fy, 3690), desired_front="west", role="Мешок мусора", group="ЮВ склад АТП", require_front_clear=False)

    # Multi-Row Interior Warehouse Shelving & Crate Aisles (West row X=-3966, East row X=-3959!)
    _must_exact(solver, "huo_jia_3", (-3966, fy, 3673), desired_front="east", role="Внутренний стеллаж (СЗ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "sfz_cangkuxiangzi", (-3966, fy, 3682), desired_front="east", role="Ряд ящиков (ЮЗ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "sfz_duidiepeijianxiang", (-3966, fy, 3685), desired_front="east", role="Штабель тары (ЮЗ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "wu_zi_xiang_11", (-3959, fy, 3673), desired_front="west", role="Контейнер груза (СВ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "sfz_huojiaman", (-3959, fy, 3682), desired_front="west", role="Внутренний стеллаж (ЮВ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "sfz_cangkuxiangzi", (-3959, fy, 3685), desired_front="west", role="Ряд контрабанды (ЮВ)", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "di_niu_1", (-3966, fy, 3670), desired_front="south", role="Рохля приёмки склада", group="ЮВ склад АТП", require_front_clear=False)

    # South Contraband Sorting & Accounting Station (Z=3689..3691)
    _must_exact(solver, "sfz_zmzhuozi", (-3962, fy, 3691), desired_front="north", role="Стол учёта трофеев", group="ЮВ склад АТП")
    _must_exact(solver, "sfz_dengzi", (-3962, fy, 3689), desired_front="south", role="Стул кладовщика", group="ЮВ склад АТП", require_front_clear=False)
    _must_exact(solver, "sfz_taidengai", (-3963, fy + 1, 3691), desired_front="north", role="Лампа учёта", group="ЮВ склад АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "bi_ji_ben", (-3962, fy + 1, 3691), desired_front="north", role="Ноутбук учёта склада", group="ЮВ склад АТП", allow_tabletop=True, require_front_clear=False)
    _must_wall(solver, "sfz_baoxiangui", "south", z1, [-3966], fy, role="Сейф склада", group="ЮВ склад АТП")
    _must_wall(solver, "sfz_wenjiangui", "south", z1, [-3958], fy, role="Архив накладных", group="ЮВ склад АТП")

    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_laji_4", "sfz_laji_5"], (-3963, fy, 3674), radius=2, seed=521, group="ЮВ склад АТП")
    solver.place_floor_clutter_cluster(["zhi_xiang_1", "sfz_laji_3", "sfz_shuipinglaji"], (-3962, fy, 3684), radius=2, seed=529, group="ЮВ склад АТП")
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-3962, fy, 3688), radius=2, seed=535, group="ЮВ склад АТП")

    # East Gate flanking 3D sandbags STRICTLY OUTSIDE the 7m Eastern Truck Road (Z=3656..3662)!
    solver.reserve_corridor(-3966, -3946, GND_SE + 1, 3656, 3662, height=4, label="east_gate_truck_road")
    _must_exact(solver, "sfz_xiao_sha_qiang", (-3958, GND_SE + 1, 3654), desired_front="east", role="Боковое прикрытие восточных ворот (север)", group="Восточные ворота АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-3958, GND_SE + 1, 3664), desired_front="east", role="Боковое прикрытие восточных ворот (юг)", group="Восточные ворота АТП", require_front_clear=False)


# ---------------------------------------------------------------------------
# PHASE 7: EAST OPEN TRACTOR/TRUCK CANOPY (X=-4003..-3983, Z=3669..3693, 21x25m)
#          MANDATORY FIX #1 — REAL GROUNDED COLUMNS + ROOF TRUSSES + ZERO FLOATING SLABS!
# ---------------------------------------------------------------------------

def build_east_repair_canopy(wb: StudioWorkbench, solver):
    """Build engineered 21x25m Soviet tractor/truck repair awning with 8 grounded columns (Y=72..78),
    4 full-span steel-and-concrete Warren trusses, continuous pitched FramedBlocks roof, & overhead deng_1!
    """
    x0, x1 = -4003, -3983  # 21m wide (odd -> center ridge X=-3993!)
    z0, z1 = 3669, 3693    # 25m long
    y0 = GND_W             # 71
    fy = y0 + 1            # 72
    y_eave = 78            # Columns Y=72..77 + capitals/beams at Y=78, roof Y=78..83!

    # 1. Oil-stained concrete repair apron slab (Y=71)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            heavy = (-3998 <= x <= -3988 and 3673 <= z <= 3688)
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=601, heavy=heavy))

    # 2. EIGHT REAL GROUNDED REINFORCED CONCRETE & STEEL COLUMNS (Y=72..78) with 45-deg battered plinths!
    #    West column row: X=-4002 | East column row: X=-3984 | Spacing Z=3670, 3677, 3685, 3692
    col_zs = (3670, 3677, 3685, 3692)
    for cz in col_zs:
        for cx in (-4002, -3984):
            for y in range(fy, y_eave + 1):  # Y=72..78!
                mat = "magenta_wool" if y == fy else ("stone_bricks" if y in (fy + 1, y_eave) else "gray_wool")
                wb.set_block(cx, y, cz, mat)
            # Outer 45-deg battered concrete plinth collars (keep inner bay floor wide open!)
            if cx == -4002:
                wb.put_collapsible((cx - 1, fy, cz), "stone_bricks", "up", up_ew(2, 14))
            else:
                wb.put_collapsible((cx + 1, fy, cz), "stone_bricks", "up", up_ew(14, 2))

    # Center-south masonry anchor pilaster (X=-3993, Z=3692, Y=72..78) + South Brick Windbreak Wall (Z=3692)
    for x in range(-4001, -3984):
        if x == -3993:
            for y in range(fy, y_eave + 1):
                wb.set_block(x, y, 3692, "magenta_wool" if y == fy else "stone_bricks")
        else:
            for y in range(fy, fy + 4):  # Y=72..75 solid brick windbreak wall
                wb.set_block(x, y, 3692, "andesite" if y == fy else _brick_mat(x, y, 3692, salt=613))
            wb.put_collapsible((x, fy + 4, 3692), "stone_bricks", "up", (4, 4, 4, 4))

    # 3. Longitudinal Steel Eaves Beams (X=-4002 & X=-3984, Y=78) + Central Solid 16/16 Spine Beam (X=-3993, Y=78)
    for z in range(3670, 3693):
        if z not in col_zs:
            wb.put_collapsible((-4002, y_eave, z), "redstone_ore", "down", (8, 8, 8, 8))
            wb.put_collapsible((-3984, y_eave, z), "redstone_ore", "down", (8, 8, 8, 8))
        # Central solid 16/16 concrete/steel spine beam at X=-3993, Y=78 supporting ceiling cable & deng_1!
        wb.set_block(-3993, y_eave, z, "stone_bricks")

    # 4. FOUR FULL-SPAN ENGINEERED ROOF TRUSSES (Z=3670, 3677, 3685, 3692)
    #    Bottom steel tie chord (Y=78) + king-post (-3993, Y=79..82) + steel iron_bars web bracing!
    for cz in col_zs:
        # Haunched steel bottom chord spanning between West & East columns (avoid overwriting solid -3993 spine!)
        for span_a, span_b in ((-4001, -3994), (-3992, -3985)):
            wb.build_monolithic_beam(axis="x", span_min=span_a, span_max=span_b, cross_coord=cz, y_beam=y_eave, material="redstone_ore", depth=8)
        # Central king-post rising from tie beam Y=78 straight into ridge beam Y=82!
        for ky in range(y_eave + 1, y_eave + 5):  # Y=79..82
            wb.set_block(-3993, ky, cz, "stone_bricks")
        # Open steel truss web bracing under pitched rafters (Y=79..81)
        for dx in range(2, 9):
            y_top_air = y_eave + (dx // 2) - 1
            for side in (-1, 1):
                tx = (-4003 + dx) if side == -1 else (-3983 - dx)
                for ty in range(y_eave + 1, y_top_air + 1):
                    _iron_bar(wb, tx, ty, cz, e=(tx < -3985), w=(tx > -4001))

    # 5. Continuous Pitched FramedBlocks Roof (exact 21x25m, X=-4003..-3983, Z=3669..3693, Y=78..83)
    #    ZERO floating slabs — every column, beam, truss & king-post connects continuously!
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=x0, x1=x1,
        z0=z0, z1=z1,
        y_eave=y_eave,  # 78 -> ridge peak Y=83!
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(),  # Open-ended industrial canopy showing engineered steel trusses!
        add_vents=False,
    )

    # 6. Logical Electrical Network: Switchgear (-3993, 72, 3691) -> vertical riser -> central spine Y=77 -> 3 overhead deng_1!
    wb.route_bunker_cable((-3993, fy + 2, 3691), (-3993, y_eave - 1, 3691), mount="wall_south", require_min_len=3)
    wb.route_bunker_cable((-3993, y_eave - 1, 3690), (-3993, y_eave - 1, 3674), mount="ceiling", require_min_len=6)
    for lz in (3674, 3681, 3688):
        wb.set_block(-3993, y_eave - 1, lz, "air")
        _must_prop(wb, "deng_1", (-3993, y_eave - 1, lz), "south", role="Светильник навеса АТП", group="Восточный навес АТП", allow_floating=True)
    # Note: cable segments remaining are 3675..3680 (6 blocks), 3682..3687 (6 blocks), 3689..3691 (3+ blocks via riser) — ZERO stubs!

    # 6b. Horizontal Cylindrical Soviet Diesel Cistern Tank on Battered Concrete Saddle Cradles!
    #     East side under canopy: X=-3989..-3987, Z=3673..3680 (leaves wide 9m drive-in center X=-3998..-3990!)
    for cz in (3674, 3679):
        for cx in (-3989, -3988, -3987):
            wb.set_block(cx, fy, cz, "stone_bricks")
        wb.put_collapsible((-3990, fy, cz), "stone_bricks", "up", up_ew(2, 14))
        wb.put_collapsible((-3986, fy, cz), "stone_bricks", "up", up_ew(14, 2))
    for z in range(3673, 3681):
        is_band = z == 3677
        bmat = "emerald_ore" if is_band else ("nether_bricks" if z % 3 == 0 else "cyan_terracotta")
        wb.set_block(-3988, fy + 1, z, bmat)
        wb.put_collapsible((-3989, fy + 1, z), bmat, "down", down_ew(2, 16))
        wb.put_collapsible((-3987, fy + 1, z), bmat, "down", down_ew(16, 2))
        for cx in (-3989, -3988, -3987):
            wb.set_block(cx, fy + 2, z, bmat)
        wb.put_collapsible((-3988, fy + 3, z), bmat, "up", (10, 10, 10, 10))
        wb.put_collapsible((-3989, fy + 3, z), bmat, "up", up_ew(0, 10))
        wb.put_collapsible((-3987, fy + 3, z), bmat, "up", up_ew(10, 0))
    wb.set_block(-3988, fy + 4, 3677, "iron_trapdoor", facing="west", half="bottom", open="false", powered="false", waterlogged="false")
    wb.set_block(-3988, fy, 3681, "stone_bricks")
    wb.set_block(-3988, fy + 1, 3681, "white_glazed_terracotta", facing="south")  # Soviet pressure gauge manifold!

    # 7. Sheltered Soviet Tractor/Truck Awning Dressing (keeps wide 7m central drive-in pad open!)
    solver.reserve_corridor(-3998, -3992, fy, 3668, 3686, height=4, label="canopy_drive_in_bay")

    _must_exact(solver, "dian_xiang_8", (-3993, fy, 3691), desired_front="north", role="Силовой щит навеса", group="Восточный навес АТП")
    _must_wall(solver, "gong_zuo_tai_1", "south", 3692, [-3997, -3998], fy, role="Ремонтный верстак под навесом", group="Восточный навес АТП")
    _must_exact(solver, "wu_zi_xiang_3", (-4000, fy, 3690), desired_front="north", role="Тележка инструмента", group="Восточный навес АТП")
    _must_wall(solver, "sfz_daxinggongjuxiang", "south", 3692, [-3989, -3990], fy, role="Ящик тракторного инструмента", group="Восточный навес АТП")
    _must_wall(solver, "huo_jia_3", "south", 3692, [-3986, -3987], fy, role="Стеллаж запчастей навеса", group="Восточный навес АТП")

    # SE Fuel & Generator Corner under Canopy (directly south of the diesel cistern!)
    _must_exact(solver, "sfz_fadianji", (-3986, fy, 3686), desired_front="west", role="Генератор навеса", group="Восточный навес АТП")
    _must_exact(solver, "you_tong_1", (-3987, fy, 3683), desired_front="west", role="Бочки дизтоплива", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "sfz_youtong", (-3990, fy, 3684), desired_front="west", role="Бочка масла", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "sfz_dishangdeqiyoutong", (-3989, fy, 3682), desired_front="west", role="Канистра ГСМ", group="Восточный навес АТП", require_front_clear=False)

    # SW Parts, Tires & Pallet Jack under Canopy
    _must_exact(solver, "sfz_duidiepeijianxiang", (-4000, fy, 3683), desired_front="east", role="Ящики запчастей трактора", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "sfz_gangguandui", (-4000, fy, 3679), desired_front="east", role="Запас стальных труб", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "sfz_luntai", (-4000, fy, 3674), desired_front="east", role="Тракторное колесо", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "sfz_luntai_2", (-4000, fy, 3672), desired_front="east", role="Запасная шина", group="Восточный навес АТП", require_front_clear=False)
    _must_exact(solver, "di_niu_1", (-4000, fy, 3687), desired_front="north", role="Гидравлическая тележка", group="Восточный навес АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_laji_3", "sfz_laji_4", "sfz_gongjuxiang"], (-3996, fy, 3688), radius=2, seed=641, group="Восточный навес АТП")
    solver.place_floor_clutter_cluster(["sfz_laji_3", "sfz_laji_4"], (-3988, fy, 3682), radius=2, seed=649, group="Восточный навес АТП")


# ---------------------------------------------------------------------------
# PHASE 8: CENTRAL COURTYARD UTILITY SHED (X=-4022..-4009, Z=3655..3666)
#          (Pit filled cleanly, zero locked iron_doors, ruined north stub removed!)
# ---------------------------------------------------------------------------

def build_central_utility_shed(wb: StudioWorkbench, solver):
    """Rebuild Central Courtyard Shed with solid concrete floor, pitched FramedBlocks roof, & supply interior."""
    x0, x1 = -4022, -4009  # 14m wide
    z0, z1 = 3655, 3666    # 12m deep -> eaves Z=3654..3667 = 14m!
    y0 = GND_W             # 71
    fy = y0 + 1            # 72
    y_eave = fy + 4        # 76 (4m interior walls Y=72..75)

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=701))
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_corner = on_x and on_z
                is_pil = is_corner or (on_z and x in (-4018, -4013))
                for y in range(fy, y_eave):
                    if y == fy:
                        mat = "magenta_wool" if is_pil else "andesite"
                    elif y == y_eave - 1:
                        mat = "stone_bricks"
                    elif is_pil:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        mat = _brick_mat(x, y, z, salt=709)
                    wb.set_block(x, y, z, mat)

    # Open 2x3m North Courtyard Doorway (X=-4016..-4015, Z=3655) & East Doorway (X=-4009, Z=3660..3661)
    wb.fill(-4016, -4015, fy, fy + 2, z0, z0, "air")
    for dx in (-4016, -4015):
        wb.set_block(dx, y0, z0, "chiseled_stone_bricks")
    wb.fill(x1, x1, fy, fy + 2, 3660, 3661, "air")
    for dz in (3660, 3661):
        wb.set_block(x1, y0, dz, "chiseled_stone_bricks")

    # Recessed iron-barred shed windows
    for x in (-4020, -4019, -4012, -4011):
        _glass_pane(wb, x, fy + 1, z0, "x")
        _glass_pane(wb, x, fy + 2, z0, "x")
        _glass_pane(wb, x, fy + 1, z1, "x")
        _glass_pane(wb, x, fy + 2, z1, "x")
    for z in (3658, 3659, 3662, 3663):
        _glass_pane(wb, x0, fy + 1, z, "z")
        _glass_pane(wb, x0, fy + 2, z, "z")

    # Pitched FramedBlocks Gable Roof (E-W ridge along Z=3660..3661, Y=76..79)
    _build_gable_roof(
        wb,
        ridge_axis="x",
        x0=x0 - 1, x1=x1 + 1,
        z0=z0 - 1, z1=z1 + 1,
        y_eave=y_eave,
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(x0, x1),
        gable_mat="bricks",
        add_vents=True,
    )
    # Solid 16/16 ceiling beam at Z=3660, Y=76 spanning X=-4021..-4010 for lamps & cable!
    for x in range(x0 + 1, x1):
        wb.set_block(x, y_eave, 3660, "stone_bricks")

    # Logical electrical run: Breaker (-4021, 72, 3656) -> West wall riser -> North/West wall -> ceiling spine Z=3660 -> 2 deng_1 lamps!
    wb.route_bunker_cable((-4021, fy + 2, 3656), (-4021, y_eave - 1, 3656), mount="wall_west", require_min_len=2)
    wb.route_bunker_cable((-4021, y_eave - 1, 3657), (-4021, y_eave - 1, 3660), mount="wall_west", require_min_len=4)
    wb.route_bunker_cable((-4020, y_eave - 1, 3660), (-4012, y_eave - 1, 3660), mount="ceiling", require_min_len=6)
    for lx in (-4018, -4012):
        wb.set_block(lx, y_eave - 1, 3660, "air")
        _must_prop(wb, "deng_1", (lx, y_eave - 1, 3660), "east", role="Светильник хозблока", group="Хозблок двора", allow_floating=True)
    # Clear 1-block cable tail if any at -4020..-4019 -> check: -4021(wall_west, 3656..3660) connects to -4020,-4019 (total 7 connected blocks!), -4017..-4013 (5 blocks)! ZERO stubs!

    # Interior Supply & Med/Tool Shed Dressing
    solver.reserve_doorway((-4016, fy, z0), "north", depth=2, half_width=1, label="shed_north_door")
    solver.reserve_doorway((x1, fy, 3660), "east", depth=2, half_width=1, label="shed_east_door")
    solver.reserve_corridor(-4017, -4010, fy, 3656, 3662, height=3, label="shed_walkway")

    _must_exact(solver, "dian_xiang_5", (-4021, fy, 3656), desired_front="east", role="Щит хозблока", group="Хозблок двора")
    _must_wall(solver, "sfz_huojiaman", "south", z1, [-4020, -4019], fy, role="Стеллаж хозблока", group="Хозблок двора")
    _must_wall(solver, "sfz_cangkuxiangzi", "south", z1, [-4016, -4015], fy, role="Ящик припасов", group="Хозблок двора")
    _must_wall(solver, "sfz_yiliaoxiangzi", "south", z1, [-4012, -4011], fy, role="Аптечный ящик", group="Хозблок двора")
    _must_exact(solver, "sfz_zhuozi_5", (-4021, fy, 3661), desired_front="east", role="Верстак хозблока", group="Хозблок двора")
    _must_exact(solver, "sfz_gongjuxiang", (-4021, fy + 1, 3661), desired_front="east", role="Набор инструментов", group="Хозблок двора", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4019, fy, 3661), desired_front="west", role="Табурет", group="Хозблок двора", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_laji_4", "sfz_shuipinglaji"], (-4015, fy, 3663), radius=2, seed=721, group="Хозблок двора")


# ---------------------------------------------------------------------------
# PHASE 9: SW BANDIT HQ + UNDERGROUND CONTRABAND CELLAR (PRESERVING ENDER_CHEST!)
#          + ATTACHED SOUTH BARN WING + SINGLE SHELTERED CAMPFIRE NOOK
# ---------------------------------------------------------------------------

def build_sw_hq_cellar_and_south_barn(wb: StudioWorkbench, solver):
    """Rebuild SW HQ (X=-4048..-4035, Z=3674..3699), Underground Contraband Cellar (Y=63) with
    rear enclosed West Side Stairwell Alcove (ZERO stairs near entrance!) preserving ender_chest
    @ (-4042, 63, 3684), Attached South Barn Wing (X=-4034..-4013, Z=3674..3694), and ONE sheltered campfire!
    """
    y0 = GND_W  # 71
    f1 = y0 + 1  # 72 (1F feet, clear Y=72..75)
    f2_slab = f1 + 4  # 76 (2F attic timber floor)
    f2 = f2_slab + 1  # 77 (2F feet)

    # =====================================================================
    # A. UNDERGROUND CONTRABAND CELLAR (X=-4043..-4034, Z=3683..3693, Y=62..67)
    #    100% PRESERVES minecraft:ender_chest @ (-4042, 63, 3684)!
    # =====================================================================
    cx0, cx1, cz0, cz1 = -4043, -4034, 3683, 3693
    _allow_clear_box(wb, cx0 - 5, cx1 + 1, 61, 71, cz0 - 2, cz1 + 5, clear_air=False)
    # Strip any legacy gold_ore / pink_terracotta left behind the old cellar walls
    for x in range(cx0 - 3, cx1 + 2):
        for z in range(cz0 - 2, cz1 + 6):
            for y in range(61, 71):
                if (x, y, z) == ENDER_CHEST_POS:
                    continue
                if wb.name((x, y, z)) in ("minecraft:gold_ore", "minecraft:pink_terracotta", "minecraft:red_bed", "framedblocks:framed_ladder", "framedblocks:framed_slope"):
                    wb.put((x, y, z), state("stone"), force=True)

    # Clear cellar interior (skipping ENDER_CHEST_POS!)
    for x in range(cx0 + 1, cx1):
        for z in range(cz0 + 1, cz1):
            for y in range(CELLAR_Y, 67):
                if (x, y, z) == ENDER_CHEST_POS:
                    continue
                wb.put((x, y, z), state("air"), force=True)

    # Cellar solid floor (Y=62), 5-tier Soviet bunker walls (Y=63..66), solid ceiling (Y=67..70)
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            wb.set_block(x, 61, z, "stone")
            wb.set_block(x, 62, z, _floor_concrete(x, z, salt=801, heavy=True))
            wb.set_block(x, 67, z, "stone_bricks")
            for fy_fill in range(68, y0):
                wb.set_block(x, fy_fill, z, "stone")
            on_x = x in (cx0, cx1)
            on_z = z in (cz0, cz1)
            if on_x or on_z:
                pil = (on_x and on_z) or (on_x and (z - cz0) % 4 == 0) or (on_z and (x - cx0) % 4 == 0)
                for y in range(CELLAR_Y, 67):
                    rel = y - CELLAR_Y
                    if pil:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, y, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, y, z, "light_blue_terracotta")
                    else:
                        wb.set_block(x, y, z, "white_concrete" if (x + z) % 2 == 0 else "light_gray_terracotta")

    # Monolithic vaulted concrete beams inside cellar at Y=66 (Z=3687 & Z=3691 — clear of portal Z=3685..3686!)
    wb.build_monolithic_beam(axis="x", span_min=cx0 + 1, span_max=cx1 - 1, cross_coord=3687, y_beam=66, material="stone_bricks", depth=6)
    wb.build_monolithic_beam(axis="x", span_min=cx0 + 1, span_max=cx1 - 1, cross_coord=3691, y_beam=66, material="stone_bricks", depth=6)

    # Cellar electrical run: Breaker (-4035, 63, 3684) -> East wall cable -> ceiling to 2 deng_1 lamps cleanly between beams!
    wb.route_bunker_cable((-4035, 65, 3684), (-4035, 65, 3692), mount="wall_east", require_min_len=5)
    wb.route_bunker_cable((-4035, 66, 3685), (-4038, 66, 3685), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4035, 66, 3689), (-4038, 66, 3689), mount="ceiling", require_min_len=3)
    wb.set_block(-4038, 66, 3685, "air")
    wb.set_block(-4038, 66, 3689, "air")
    _must_prop(wb, "deng_1", (-4038, 66, 3685), "south", role="Светильник подвала (север)", group="Подвал АТП", allow_floating=True)
    _must_prop(wb, "deng_1", (-4038, 66, 3689), "south", role="Светильник подвала (юг)", group="Подвал АТП", allow_floating=True)
    # Connect wall cable up to ceiling at Z=3685 & Z=3689 -> already adjacent at (-4035, 65, 3685/3689) <-> (-4035, 66, 3685/3689) -> single connected network!
    wb.add_wall_vent((cx1, 65, 3688), "west")

    # =====================================================================
    # B. SW BANDIT HQ SHELL (X=-4048..-4035, Z=3674..3699, 14x26m)
    # =====================================================================
    hx0, hx1, hz0, hz1 = -4048, -4035, 3674, 3699
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            h = det_hash(x, y0, z, 811)
            if hx0 < x < hx1 and hz0 < z < hz1:
                wb.set_block(x, y0, z, "spruce_planks" if z >= 3686 else _floor_concrete(x, z, salt=813))
                wb.set_block(x, f2_slab, z, "spruce_planks")
            else:
                wb.set_block(x, y0, z, "stone_bricks")

    pil_hxs = {hx0, -4044, -4039, hx1}
    pil_hzs = {hz0, 3680, 3685, 3692, hz1}
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            on_x = x in (hx0, hx1)
            on_z = z in (hz0, hz1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in pil_hzs) or (on_z and x in pil_hxs)
            for y in range(f1, f2_slab + 4):  # Y=72..79
                if y == f1:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y in (f2_slab, f2_slab + 3):
                    mat = "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                else:
                    mat = _brick_mat(x, y, z, salt=821)
                wb.set_block(x, y, z, mat)

    # Interior 1F & 2F Partitions dividing North Lobby / Captive Loft from South HQ / Barracks Rooms (Z=3685)
    for x in range(hx0 + 1, hx1):
        for y in range(f1, f2_slab):
            wb.set_block(x, y, 3685, "green_wool" if y <= f1 + 1 else "white_concrete")
        # 2F Timber-and-Plaster Attic Partition (Z=3685, Y=77..79) dividing "Nimble's Loft" into 2 rich rooms!
        for y in range(f2, f2 + 3):
            wb.set_block(x, y, 3685, "spruce_wood" if x in (-4043, -4039) else ("green_wool" if y == f2 else "white_concrete"))
    # Wide 3-wide open central archways at Z=3685 (1F & 2F)
    wb.fill(-4042, -4040, f1, f1 + 2, 3685, 3685, "air")
    wb.put_collapsible((-4042, f1 + 2, 3685), "stone_bricks", "down", down_ew(14, 2))
    wb.put_collapsible((-4040, f1 + 2, 3685), "stone_bricks", "down", down_ew(2, 14))
    wb.fill(-4042, -4040, f2, f2 + 2, 3685, 3685, "air")

    # MAIN FRONT ENTRANCE on North Courtyard Facade (X=-4042..-4040, Z=3674, Y=72..74) + Open Hinged Doors + Porch Awning!
    # 100% UNOBSTRUCTED ENTRY LOBBY — ZERO STAIRS ANYWHERE NEAR ENTRANCE!
    wb.fill(-4042, -4040, f1, f1 + 2, hz0, hz0, "air")
    for dx in (-4042, -4041, -4040):
        wb.set_block(dx, y0, hz0, "chiseled_stone_bricks")
    _place_open_door(wb, -4042, f1, hz0, "oak_door", facing="south", hinge="right")
    _place_open_door(wb, -4040, f1, hz0, "oak_door", facing="south", hinge="left")
    for x in range(-4043, -4038):
        wb.put_collapsible((x, f1 + 3, hz0 - 1), "nether_bricks", "up", up_ns(2, 12))
    wb.put_collapsible((-4043, f1 + 2, hz0 - 1), "stone_bricks", "down", down_ns(2, 12))
    wb.put_collapsible((-4039, f1 + 2, hz0 - 1), "stone_bricks", "down", down_ns(2, 12))

    # Internal Door to South Barn Wing (X=-4035, Z=3682..3683)
    wb.fill(hx1, hx1, f1, f1 + 2, 3682, 3683, "air")
    for dz in (3682, 3683):
        wb.set_block(hx1, y0, dz, "chiseled_stone_bricks")

    # Recessed 1F & 2F Windows on SW HQ
    for x in (-4046, -4045, -4038, -4037):
        _glass_pane(wb, x, f1 + 1, hz0, "x")
        _glass_pane(wb, x, f1 + 2, hz0, "x")
        _glass_pane(wb, x, f2 + 1, hz0, "x")
        _glass_pane(wb, x, f2 + 2, hz0, "x")
    # 2F Central North Courtyard Lookout Window (Nimble's attic!)
    for x in (-4042, -4041):
        wb.set_block(x, f2, hz0, "stone_bricks")
        _glass_pane(wb, x, f2 + 1, hz0, "x")
        wb.set_block(x, f2 + 2, hz0, "air")
    for z in (3677, 3678, 3681, 3682):
        _glass_pane(wb, hx0, f1 + 1, z, "z")
        _glass_pane(wb, hx0, f2 + 1, z, "z")
        _glass_pane(wb, hx0, f2 + 2, z, "z")
    for x in (-4043, -4042, -4039, -4038):
        _glass_pane(wb, x, f1 + 1, hz1, "x")
        _glass_pane(wb, x, f2 + 1, hz1, "x")

    # =====================================================================
    # C. DEDICATED ENCLOSED REAR WEST-SIDE CELLAR STAIRWELL ALCOVE!
    #    (X=-4047..-4046, Z=3685..3698) — Entered from rear of South HQ Room at X=-4045, Z=3696..3697!
    #    22m away from the North main entrance, ZERO floor hole in lobby, >=4m headroom on every step!
    # =====================================================================
    # Brick partition wall X=-4045 enclosing the stairwell alcove on 1F (Z=3691..3698, Y=72..75)
    for z in range(3691, 3699):
        for y in range(f1, f2_slab):
            wb.set_block(-4045, y, z, "green_wool" if y <= f1 + 1 else "white_concrete")
    # Framed 2-wide x 3-tall doorway into Stairwell Alcove at X=-4045, Z=3696..3697, Y=72..74 + open hinged steel doors!
    wb.fill(-4045, -4045, f1, f1 + 2, 3696, 3697, "air")
    wb.set_block(-4045, y0, 3696, "chiseled_stone_bricks")
    wb.set_block(-4045, y0, 3697, "chiseled_stone_bricks")
    _place_open_door(wb, -4045, f1, 3696, "iron_door", facing="west", hinge="right")
    _place_open_door(wb, -4045, f1, 3697, "iron_door", facing="west", hinge="left")
    # Top landing inside alcove: X=-4047..-4046, Z=3696..3698, Y=71 solid floor, Y=72..75 clear air
    for sx in (-4047, -4046):
        for sz in (3696, 3697, 3698):
            wb.set_block(sx, y0, sz, "smooth_stone")
            for y in range(f1, f2_slab):
                wb.set_block(sx, y, sz, "air")

    # 9 Bidirectional Concrete Steps descending NORTH (Z=3695 Y=71 -> Z=3687 Y=63)
    # facing="south" means ascending south goes UP, descending north goes DOWN!
    for i in range(9):
        sz = 3695 - i
        ty = (f1 - 1) - i  # 71 down to 63
        for sx in (-4047, -4046):
            wb.set_block(sx, ty - 1, sz, "stone_bricks")
            wb.set_block(sx, ty, sz, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
            # Clear >= 4 full blocks of headroom above EVERY step (never cut above Y=75!)
            top_clear = min(f2_slab - 1, ty + 4)
            for h_y in range(ty + 1, top_clear + 1):
                wb.set_block(sx, h_y, sz, "air")
            # Underground stairwell ceiling lining (for ty + 5 <= 71, i.e., Z <= 3690 -> flush with 1F floor Y=71!)
            if ty + 5 <= y0:
                for cy in range(ty + 5, y0):
                    wb.set_block(sx, cy, sz, "stone_bricks")
                # Use smooth_stone concrete ceiling on Z=3690 (hides wood underside inside concrete stairwell!)
                wb.set_block(sx, y0, sz, "smooth_stone" if sz == 3690 else ("spruce_planks" if sz >= 3686 else _floor_concrete(sx, sz, salt=813)))
            else:
                # Upper half (Z=3691..3695): stairwell rises cleanly to solid 2F floor slab Y=76!
                for h_y in range(ty + 1, f2_slab):
                    wb.set_block(sx, h_y, sz, "air")
        # Solid concrete cheek walls encasing the underground stairwell shaft (X=-4048 & X=-4045)
        for wx in (-4048, -4045):
            for wy in range(max(62, ty - 1), min(y0 + 1, ty + 5)):
                wb.set_block(wx, wy, sz, "stone_bricks")

    # Bottom Stairwell Landing (X=-4047..-4046, Z=3685..3686, Floor Y=62, Feet Y=63, Headroom Y=63..66!)
    for sx in (-4047, -4046):
        for sz in (3685, 3686):
            wb.set_block(sx, 61, sz, "stone")
            wb.set_block(sx, 62, sz, "smooth_stone")
            for y in range(CELLAR_Y, 67):
                wb.set_block(sx, y, sz, "air")
            for y in range(67, y0):
                wb.set_block(sx, y, sz, "stone_bricks")
            # Solid 1F floor above bottom landing!
            wb.set_block(sx, y0, sz, "spruce_planks")
    # Solid North & West enclosing walls around bottom landing (Z=3684 & X=-4048)
    for y in range(62, 68):
        for sx in (-4048, -4047, -4046, -4045, -4044):
            wb.set_block(sx, y, 3684, "stone_bricks")
        for sz in (3685, 3686, 3687):
            wb.set_block(-4048, y, sz, "stone_bricks")
    # Wide 2-wide x 3-tall Chamfered Concrete Cellar Portal (X=-4045..-4043, Z=3685..3686, Y=63..65) opening EAST into Cellar!
    for px in (-4045, -4044, -4043):
        for sz in (3685, 3686):
            wb.set_block(px, 61, sz, "stone")
            wb.set_block(px, 62, sz, "chiseled_stone_bricks")
            for y in (63, 64, 65):
                wb.set_block(px, y, sz, "air")
            wb.set_block(px, 66, sz, "stone_bricks")
            wb.set_block(px, 67, sz, "stone_bricks")
        # Solid North & South tunnel walls flanking the short portal (Z=3684 & Z=3687)
        for y in range(62, 68):
            if (px, y, 3684) != ENDER_CHEST_POS:
                wb.set_block(px, y, 3684, "stone_bricks")
            wb.set_block(px, y, 3687, "stone_bricks")
    # Open hinged heavy steel cellar portal doors at X=-4043, Z=3685..3686 (swung cleanly against solid Z=3684 & Z=3687 jambs!)
    _place_open_door(wb, -4043, CELLAR_Y, 3685, "iron_door", facing="east", hinge="left")
    _place_open_door(wb, -4043, CELLAR_Y, 3686, "iron_door", facing="east", hinge="right")

    # Continuous Stairwell Electrical Run: connected directly from 1F Breaker (-4047, 72, 3676) along solid West wall (-4048)
    # -> Top Stairwell Lamp (-4046, 75, 3697) -> stepped down West concrete stairwell wall -> Bottom Stairwell Lamp (-4046, 66, 3686)!
    wb.route_bunker_cable((-4047, 75, 3677), (-4047, 75, 3697), mount="wall_west", require_min_len=6)
    wb.set_block(-4047, 75, 3685, "raidpack:bunker_cable", axis="z", mount="wall_west")
    _must_prop(wb, "deng_1", (-4046, 75, 3697), "south", role="Светильник спуска в подвал", group="Лестница подвала", allow_floating=True)
    # Stepped concrete wall drop along X=-4047 (100% backed by solid X=-4048, >=3m above every stair tread!)
    for wy in range(70, 75):
        wb.set_block(-4047, wy, 3691, "raidpack:bunker_cable", axis="y", mount="wall_west")
    for sx_z, sx_y in [
        (3690, 70), (3690, 69),
        (3689, 69), (3689, 68),
        (3688, 68), (3688, 67),
        (3687, 67), (3687, 66),
        (3686, 66),
    ]:
        wb.set_block(-4047, sx_y, sx_z, "raidpack:bunker_cable", axis="z", mount="wall_west")
    _must_prop(wb, "deng_1", (-4046, 66, 3686), "south", role="Светильник нижней площадки подвала", group="Лестница подвала", allow_floating=True)

    # =====================================================================
    # D. 2F ATTIC STAIRCASE (1F Y=72 -> 2F Y=77) + PITCHED ROOF ON SW HQ
    # =====================================================================
    # Along East wall of South HQ Room: X=-4037..-4036, climbing SOUTH Z=3689 (Y=72) -> Z=3693 (Y=76)
    for i in range(5):
        sz = 3689 + i
        sy = f1 + i  # 72..76
        for sx in (-4037, -4036):
            wb.set_block(sx, sy, sz, "spruce_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
            for fy_s in range(f1, sy):
                wb.set_block(sx, fy_s, sz, "spruce_planks")
            for cy in range(sy + 1, f2 + 4):
                wb.set_block(sx, cy, sz, "air")
    # 2F landing south of top step (X=-4037..-4036, Z=3694..3698, Y=76 solid)
    for sx in (-4037, -4036):
        for sz in range(3694, 3699):
            wb.set_block(sx, f2_slab, sz, "spruce_planks")
            for cy in (f2, f2 + 1, f2 + 2):
                wb.set_block(sx, cy, sz, "air")
    # 2F Safety railing along West & North edges of attic stair opening (X=-4038, Z=3688..3693)
    for z in range(3689, 3694):
        _iron_bar(wb, -4038, f2, z, n=True, s=(z < 3693))
    _iron_bar(wb, -4038, f2, 3688, s=True, e=True)
    _iron_bar(wb, -4037, f2, 3688, w=True, e=True)
    _iron_bar(wb, -4036, f2, 3688, w=True)

    # Continuous Pitched FramedBlocks Gable Roof on SW HQ (N-S ridge, Y=80..84) + Chimney
    _build_gable_roof(
        wb,
        ridge_axis="z",
        x0=hx0 - 1, x1=hx1 + 1,
        z0=hz0 - 1, z1=hz1 + 1,
        y_eave=f2_slab + 4,  # 80
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="spruce_wood",
        gable_wall_ends=(hz0, hz1),
        gable_mat="bricks",
        add_vents=True,
    )
    for y in range(81, 87):
        wb.set_block(-4046, y, 3695, "bricks" if y < 86 else "cracked_stone_bricks")
        wb.set_block(-4045, y, 3695, "cracked_stone_bricks" if y == 84 else "bricks")
    wb.put_collapsible((-4046, 87, 3695), "stone_bricks", "up", (4, 4, 4, 4))
    wb.put_collapsible((-4045, 87, 3695), "stone_bricks", "up", (4, 4, 4, 4))

    # SW HQ 1F & 2F Logical Electrical Runs (100% continuous from panels to lamps, ZERO dead stubs!)
    wb.route_bunker_cable((-4047, f1 + 2, 3676), (-4047, f1 + 3, 3676), mount="wall_west", require_min_len=2)
    wb.route_bunker_cable((-4046, f1 + 3, 3676), (-4041, f1 + 3, 3676), mount="ceiling", require_min_len=4)
    wb.route_bunker_cable((-4041, f1 + 3, 3677), (-4041, f1 + 3, 3694), mount="ceiling", require_min_len=6)
    wb.set_block(-4041, f1 + 3, 3685, "raidpack:bunker_cable", axis="z", mount="ceiling")
    _must_prop(wb, "deng_1", (-4040, f1 + 3, 3679), "south", role="Светильник вестибюля штаба", group="Штаб АТП", allow_floating=True)
    _must_prop(wb, "deng_1", (-4040, f1 + 3, 3691), "south", role="Светильник комнаты штаба", group="Штаб АТП", allow_floating=True)
    # 2F Attic Continuous Run: 2F Sub-Panel (-4047, 77, 3675) -> along solid brick sill Y=77 under window ->
    # solid brick pier X=-4044 (Y=77..81) -> North gable bus to Y=81 ceiling ridge trunk (100% solid brick backing!)
    wb.route_bunker_cable((-4046, f2, 3675), (-4044, f2, 3675), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-4044, f2 + 1, 3675), (-4044, 81, 3675), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-4043, 81, 3675), (-4042, 81, 3675), mount="wall_north", require_min_len=2)
    wb.route_bunker_cable((-4042, 81, 3676), (-4042, 81, 3694), mount="ceiling", require_min_len=6)
    _must_prop(wb, "deng_1", (-4041, 81, 3680), "south", role="Светильник чердака штаба", group="Чердак штаба АТП", allow_floating=True)
    _must_prop(wb, "deng_1", (-4041, 81, 3691), "south", role="Светильник чердака штаба (юг)", group="Чердак штаба АТП", allow_floating=True)

    # =====================================================================
    # E. ATTACHED SOUTH BRICK BARN WING (X=-4034..-4013, Z=3674..3694)
    #    Replaces all oak_fence rafters & locked iron_doors with FramedBlocks roof & open armory hall!
    # =====================================================================
    bx0, bx1, bz0, bz1 = -4034, -4013, 3674, 3694  # 22m wide, 21m deep (odd Z -> ridge Z=3684!)
    by_eave = f1 + 5  # 77 (5m walls Y=72..76)

    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            wb.set_block(x, y0 - 1, z, "stone")
            wb.set_block(x, y0, z, _floor_concrete(x, z, salt=851))
            on_x = (x == bx1)  # West side abuts SW HQ East wall X=-4035!
            on_z = z in (bz0, bz1)
            if on_x or on_z:
                is_pil = (on_x and z in (bz0, 3679, 3684, 3689, bz1)) or (on_z and x in (-4030, -4024, -4018, bx1))
                for y in range(f1, by_eave):  # Y=72..76
                    if y == f1:
                        mat = "magenta_wool" if is_pil else "andesite"
                    elif y == by_eave - 1:
                        mat = "stone_bricks"
                    elif is_pil:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        mat = _brick_mat(x, y, z, salt=857)
                    wb.set_block(x, y, z, mat)

    # Wide Open North Courtyard Gate (X=-4021..-4018, Z=3674, Y=72..75) & East Canopy Gate (X=-4013, Z=3682..3685, Y=72..75)
    wb.fill(-4021, -4018, f1, f1 + 3, bz0, bz0, "air")
    for jx in (-4022, -4017):
        for y in range(f1, f1 + 3):
            wb.set_block(jx, y, bz0, "emerald_ore")
    wb.put_collapsible((-4021, f1 + 3, bz0), "stone_bricks", "down", down_ew(14, 2))
    wb.put_collapsible((-4018, f1 + 3, bz0), "stone_bricks", "down", down_ew(2, 14))

    wb.fill(bx1, bx1, f1, f1 + 3, 3682, 3685, "air")
    for jz in (3681, 3686):
        for y in range(f1, f1 + 3):
            wb.set_block(bx1, y, jz, "emerald_ore")
    wb.put_collapsible((bx1, f1 + 3, 3682), "stone_bricks", "down", down_ns(14, 2))
    wb.put_collapsible((bx1, f1 + 3, 3685), "stone_bricks", "down", down_ns(2, 14))

    # Recessed iron-barred industrial windows on South & North Barn walls
    for x in (-4032, -4031, -4027, -4026, -4016, -4015):
        _glass_pane(wb, x, f1 + 2, bz1, "x")
        _glass_pane(wb, x, f1 + 3, bz1, "x")
    for x in (-4028, -4027, -4015, -4014):
        if x != -4014:
            _glass_pane(wb, x, f1 + 2, bz0, "x")
            _glass_pane(wb, x, f1 + 3, bz0, "x")

    # Continuous Pitched FramedBlocks Gable Roof on South Barn Wing (E-W ridge along Z=3684, Y=77..82)
    # West edge X=-4034 abuts SW HQ East wall X=-4035 seamlessly; East gable X=-4013 sealed with vent!
    _build_gable_roof(
        wb,
        ridge_axis="x",
        x0=bx0, x1=bx1 + 1,
        z0=bz0 - 1, z1=bz1 + 1,
        y_eave=by_eave,  # 77 -> ridge peak Y=82!
        roof_mat_a="nether_bricks",
        roof_mat_b="terracotta",
        ridge_beam_mat="stone_bricks",
        gable_wall_ends=(bx1,),
        gable_mat="bricks",
        add_vents=True,
    )
    # Monolithic ceiling girders inside South Barn (N-S at X=-4028, -4021, Y=76) + solid lamp spine (Z=3684, Y=78, CLEAR ABOVE cross-beams!)
    for gx in (-4028, -4021):
        wb.build_monolithic_beam(axis="z", span_min=bz0 + 1, span_max=bz1 - 1, cross_coord=gx, y_beam=by_eave - 1, material="stone_bricks", depth=8)
    for x in range(bx0, bx1):
        wb.set_block(x, by_eave + 1, 3684, "stone_bricks")

    # Internal Brick & Plaster Armory Partition dividing South Barn Wing along X=-4024 (wide 4m central arch Z=3682..3685!)
    for z in range(bz0 + 1, bz1):
        if 3682 <= z <= 3685:
            continue
        for y in range(f1, f1 + 4):  # Y=72..75
            wb.set_block(-4024, y, z, "magenta_wool" if y == f1 else ("green_wool" if y == f1 + 1 else "white_concrete"))
        wb.put_collapsible((-4024, f1 + 4, z), "stone_bricks", "up", (4, 4, 4, 4))

    # Logical Electrical Run inside South Barn: Breaker (-4034, 72, 3676) -> West wall -> ceiling spine Z=3684 (Y=77) -> 3 deng_1 lamps!
    wb.route_bunker_cable((-4034, f1 + 2, 3676), (-4034, by_eave, 3676), mount="wall_west", require_min_len=3)
    wb.route_bunker_cable((-4034, by_eave, 3677), (-4034, by_eave, 3684), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-4033, by_eave, 3684), (-4016, by_eave, 3684), mount="ceiling", require_min_len=6)
    for lx in (-4029, -4022, -4016):
        wb.set_block(lx, by_eave, 3684, "air")
        _must_prop(wb, "deng_1", (lx, by_eave, 3684), "east", role="Светильник южного ангара", group="Южный ангар АТП", allow_floating=True)

    # =====================================================================
    # F. SINGLE SHELTERED BANDIT CAMPFIRE NOOK (OUTSIDE VEHICLE TRAFFIC!)
    #    Tucked against South Barn North brick wall (X=-4032..-4024, Z=3669..3673)
    #    Open-air campfire `sfz_gouhuo` under edge of tin rain lean-to — ONLY ONE FIRE IN ATP!
    # =====================================================================
    for x in range(-4032, -4023):
        for z in range(3669, 3674):
            wb.set_block(x, y0, z, "cobblestone" if (x + z) % 2 == 0 else "stone")
    # Two grounded spruce_wood corner posts (bark on all sides!) supporting sloped tin lean-to canopy
    for px in (-4031, -4025):
        for py in range(f1, f1 + 3):  # Y=72..74
            wb.set_block(px, py, 3671, "spruce_wood", axis="y")
    for x in range(-4031, -4024):
        wb.put_collapsible((x, f1 + 3, 3673), "nether_bricks", "up", up_ns(12, 16))
        wb.put_collapsible((x, f1 + 3, 3672), "nether_bricks", "up", up_ns(6, 12))
        wb.put_collapsible((x, f1 + 3, 3671), "cyan_terracotta", "up", up_ns(2, 6))
    # Horizontal spruce_wood log benches flanking the single open-air campfire (-4028, 72, 3670)
    wb.set_block(-4030, f1, 3672, "spruce_wood", axis="x")
    wb.set_block(-4029, f1, 3672, "spruce_wood", axis="x")
    wb.set_block(-4027, f1, 3672, "spruce_wood", axis="x")
    wb.set_block(-4026, f1, 3672, "spruce_wood", axis="x")

    # =====================================================================
    # G. DECLARATIVE INTERIORS: CELLAR + SW HQ (1F & 2F) + SOUTH BARN + CAMPFIRE NOOK
    # =====================================================================
    # 1. Cellar Reservations (PROTECT ENDER_CHEST @ (-4042, 63, 3684) + Portal Z=3685..3686!)
    solver.reserve_box(-4043, 63, 3683.5, -4040.2, 66, 3687, label="cellar_ender_chest_and_portal")
    solver.reserve_corridor(-4041, -4038, CELLAR_Y, 3684, 3688, height=3, label="cellar_main_walkway")

    _must_exact(solver, "dian_xiang_5", (-4035, CELLAR_Y, 3684), desired_front="west", role="Щит подвала", group="Подвал АТП")
    _must_exact(solver, "sfz_zmzhuozi", (-4035, CELLAR_Y, 3688), desired_front="west", role="Контрабандный стол подвала", group="Подвал АТП")
    _must_exact(solver, "sfz_dengzi", (-4037, CELLAR_Y, 3688), desired_front="east", role="Стул контрабандиста", group="Подвал АТП", require_front_clear=False)
    _must_exact(solver, "sfz_taidengai", (-4035, CELLAR_Y + 1, 3687), desired_front="west", role="Лампа подвала", group="Подвал АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "bi_ji_ben", (-4035, CELLAR_Y + 1, 3688), desired_front="west", role="Ноутбук схрона", group="Подвал АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_laoshishouyinji", (-4035, CELLAR_Y + 1, 3689), desired_front="west", role="Радиоприёмник подвала", group="Подвал АТП", allow_tabletop=True, require_front_clear=False)
    _must_wall(solver, "sfz_qiangguizi", "south", cz1, [-4041, -4040], CELLAR_Y, role="Оружейный шкаф схрона", group="Подвал АТП")
    _must_wall(solver, "sfz_csdanyaoxiang", "south", cz1, [-4038], CELLAR_Y, role="Ящик патронов схрона", group="Подвал АТП")
    _must_wall(solver, "sfz_baoxiangui", "south", cz1, [-4036], CELLAR_Y, role="Сейф бандитов", group="Подвал АТП")
    _must_exact(solver, "sfz_mubanchuang_2", (-4042, CELLAR_Y, 3690), desired_front="north", role="Спальное место в подвале", group="Подвал АТП")
    _must_exact(solver, "sfz_lvsebeibao", (-4042, CELLAR_Y, 3687), desired_front="east", role="Рюкзак контрабандиста", group="Подвал АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_shuipinglaji", "sfz_wenjian_33"], (-4039, CELLAR_Y, 3689), radius=2, seed=861, group="Подвал АТП")

    # 2. SW HQ 1F Reservations (Front Lobby + South Room + Stairwell Alcove + Attic Stair!)
    solver.reserve_doorway((-4041, f1, hz0), "north", depth=3, half_width=2, label="sw_hq_main_front_door")
    solver.reserve_doorway((hx1, f1, 3682), "east", depth=2, half_width=1, label="sw_hq_barn_door")
    solver.reserve_corridor(-4041, -4039, f1, 3675, 3695, height=3, label="sw_hq_central_spine")
    solver.reserve_corridor(-4047, -4045, f1, 3695, 3698, height=4, label="sw_hq_cellar_stair_door")
    solver.reserve_corridor(-4047, -4046, f1, 3690, 3694, height=4, label="sw_hq_cellar_stair_shaft")
    solver.reserve_corridor(-4038, -4036, f1, 3687, 3695, height=4, label="sw_hq_attic_stair")

    # SW HQ 1F North Entry Lobby & Guardroom (Z=3675..3684)
    _must_exact(solver, "dian_xiang_6", (-4047, f1, 3676), desired_front="east", role="Главный щит штаба", group="Штаб АТП")
    _must_exact(solver, "sfz_zmzhuozi", (-4047, f1, 3681), desired_front="east", role="Стол дежурного штаба", group="Штаб АТП")
    _must_exact(solver, "sfz_dengzi", (-4045, f1, 3681), desired_front="west", role="Стул дежурного", group="Штаб АТП", require_front_clear=False)
    _must_exact(solver, "sfz_taidengai", (-4047, f1 + 1, 3680), desired_front="east", role="Лампа дежурного", group="Штаб АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_laoshishouyinji", (-4047, f1 + 1, 3682), desired_front="east", role="Рация штаба", group="Штаб АТП", allow_tabletop=True, require_front_clear=False)
    _must_wall(solver, "sfz_qiangguizi", "east", hx1, [3677, 3678], f1, role="Оружейка дежурки", group="Штаб АТП")
    _must_wall(solver, "tie_gui_1", "north", 3685, [-4037], f1, role="Шкафчик бандита", group="Штаб АТП")
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-4044, f1, 3678), radius=2, seed=871, group="Штаб АТП")

    # SW HQ 1F South Room / Holding Room (Z=3686..3698)
    _must_exact(solver, "sfz_mubanchuang_2", (-4044, f1, 3688), desired_front="south", role="Койка бандита", group="Штаб АТП")
    _must_exact(solver, "sfz_zhuozi_5", (-4044, f1, 3693), desired_front="east", role="Стол допроса", group="Штаб АТП")
    _must_exact(solver, "sfz_dengzi", (-4042, f1, 3693), desired_front="west", role="Табурет", group="Штаб АТП", require_front_clear=False)
    _must_wall(solver, "sfz_cangkuxiangzi", "south", hz1, [-4041, -4040], f1, role="Ящик снаряжения штаба", group="Штаб АТП")
    _must_exact(solver, "sfz_heisebeibao", (-4038, f1, 3697), desired_front="north", role="Рюкзак бандита", group="Штаб АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_dishangguantou_1", "sfz_laji_4"], (-4040, f1, 3692), radius=2, seed=877, group="Штаб АТП")

    # SW HQ 2F Attic / "Nimble's Loft" (Y=77) — subdivided into 2 richly furnished bandit rooms!
    solver.reserve_corridor(-4039, -4036, f2, 3687, 3697, height=3, label="sw_hq_2f_stair_landing")
    solver.reserve_corridor(-4042, -4040, f2, 3678, 3690, height=3, label="sw_hq_2f_hallway")

    # 2F North Room — "Nimble's Captive & Lookout Loft" (Z=3675..3684)
    _must_exact(solver, "dian_xiang_5", (-4047, f2, 3675), desired_front="south", role="Щиток чердака штаба", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_mubanchuang_2", (-4047, f2, 3679), desired_front="east", role="Лежак пленника (Шустрый)", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_mubanchuang_2", (-4036, f2, 3678), desired_front="west", role="Лежак охранника чердака", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4043, f2, 3676), desired_front="north", role="Мешки с песком у окна (запад)", group="Чердак штаба АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4039, f2, 3676), desired_front="north", role="Мешки с песком у окна (восток)", group="Чердак штаба АТП", require_front_clear=False)
    _must_exact(solver, "sfz_csdanyaoxiang", (-4041, f2, 3676), desired_front="south", role="Патроны чердачного поста", group="Чердак штаба АТП", require_front_clear=False)
    _must_wall(solver, "sfz_qiangguizi", "south", 3685, [-4046, -4045], f2, role="Оружейный шкаф чердака", group="Чердак штаба АТП")
    _must_wall(solver, "sfz_huojiaman", "south", 3685, [-4037], f2, role="Стеллаж добычи чердака", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_zhuozi_5", (-4036, f2, 3681), desired_front="west", role="Стол радиста чердака", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_laoshishouyinji", (-4036, f2 + 1, 3681), desired_front="west", role="Радиоприёмник чердака", group="Чердак штаба АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4038, f2, 3681), desired_front="east", role="Табурет охранника", group="Чердак штаба АТП", require_front_clear=False)
    _must_exact(solver, "sfz_cangkuxiangzi", (-4045, f2, 3681), desired_front="east", role="Ящик трофеев пленника", group="Чердак штаба АТП", require_front_clear=False)
    _must_exact(solver, "sfz_lvsebeibao", (-4046, f2, 3677), desired_front="east", role="Рюкзак пленника", group="Чердак штаба АТП", require_front_clear=False)

    # 2F South Room — Bandit Attic Bunk & Loot Stash (Z=3686..3698)
    _must_exact(solver, "sfz_mubanchuang_2", (-4047, f2, 3688), desired_front="east", role="Койка бандита 2эт", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_mubanchuang_2", (-4047, f2, 3693), desired_front="east", role="Койка бандита 2эт", group="Чердак штаба АТП")
    _must_wall(solver, "tie_gui_1", "north", 3685, [-4046], f2, role="Шкафчик бандита 2эт", group="Чердак штаба АТП")
    _must_wall(solver, "tie_gui_2", "north", 3685, [-4044], f2, role="Шкафчик снаряжения 2эт", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_zhuozi_5", (-4044, f2, 3691), desired_front="west", role="Стол разбора добычи", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_taidengai", (-4044, f2 + 1, 3691), desired_front="west", role="Лампа чердака", group="Чердак штаба АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4045, f2, 3691), desired_front="east", role="Табурет чердака", group="Чердак штаба АТП", require_front_clear=False)
    _must_wall(solver, "huo_jia_3", "south", hz1, [-4045, -4044], f2, role="Стеллаж контрабанды 2эт", group="Чердак штаба АТП")
    _must_wall(solver, "sfz_duidiepeijianxiang", "south", hz1, [-4041, -4040], f2, role="Ящики запчастей 2эт", group="Чердак штаба АТП")
    _must_exact(solver, "sfz_heisebeibao", (-4046, f2, 3696), desired_front="east", role="Рюкзак главаря на чердаке", group="Чердак штаба АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_sanluodebaozhi", "sfz_laji_4", "sfz_dishangguantou_1"], (-4041, f2, 3680), radius=2, seed=883, group="Чердак штаба АТП")
    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_shuipinglaji", "sfz_laji_4"], (-4043, f2, 3695), radius=2, seed=885, group="Чердак штаба АТП")

    # 3. South Barn Wing Interior (X=-4034..-4013, Z=3674..3694, Y=72) — Subdivided into West Armory + East Staging Bay!
    solver.reserve_corridor(-4021, -4018, f1, 3673, 3685, height=4, label="south_barn_north_gate")
    solver.reserve_corridor(-4034, -4012, f1, 3682, 3685, height=4, label="south_barn_ew_lane")

    # West Half (X=-4034..-4025): Bandit Armory & Gunsmith Bay
    _must_exact(solver, "dian_xiang_5", (-4034, f1, 3676), desired_front="east", role="Щит южного ангара", group="Южный ангар АТП")
    _must_wall(solver, "huo_jia_3", "north", bz0, [-4031, -4030], f1, role="Стеллаж арсенала", group="Южный ангар АТП")
    _must_wall(solver, "sfz_qiangguizi", "north", bz0, [-4027, -4026], f1, role="Оружейный шкаф ангара", group="Южный ангар АТП")
    _must_exact(solver, "sfz_lantugongjutai", (-4025, f1, 3677), desired_front="west", role="Верстак оружейника", group="Южный ангар АТП")
    _must_exact(solver, "sfz_cangkuxiangzi", (-4030, f1, 3679), desired_front="south", role="Ящики выдачи боекомплекта", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_csdanyaoxiang", (-4026, f1, 3680), desired_front="west", role="Ящик патронов у прохода", group="Южный ангар АТП", require_front_clear=False)
    _must_wall(solver, "sfz_cangkuxiangzi", "south", bz1, [-4032, -4031], f1, role="Ящики снабжения", group="Южный ангар АТП")
    _must_wall(solver, "gong_zuo_tai_1", "south", bz1, [-4028, -4027], f1, role="Оружейный верстак", group="Южный ангар АТП")
    _must_wall(solver, "sfz_baoxiangui", "east", -4024, [3689], f1, role="Сейф арсенала", group="Южный ангар АТП")
    _must_exact(solver, "wu_zi_xiang_3", (-4031, f1, 3688), desired_front="north", role="Тележка разборки оружия", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_zhuozi_5", (-4028, f1, 3688), desired_front="north", role="Стол чистки оружия", group="Южный ангар АТП")
    _must_exact(solver, "sfz_taidengai", (-4028, f1 + 1, 3688), desired_front="north", role="Лампа оружейника", group="Южный ангар АТП", allow_tabletop=True, require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4028, f1, 3686), desired_front="south", role="Табурет оружейника", group="Южный ангар АТП", require_front_clear=False)

    # East Half (X=-4023..-4014): Supply Staging, Fuel & Loading Bay
    _must_wall(solver, "sfz_huojiaman", "west", -4024, [3677, 3678], f1, role="Стеллаж склада", group="Южный ангар АТП")
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4023, f1, 3675), desired_front="north", role="Огневое прикрытие ворот", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_xiao_sha_qiang", (-4016, f1, 3676), desired_front="north", role="Прикрытие ворот (восток)", group="Южный ангар АТП", require_front_clear=False)
    _must_wall(solver, "tie_jia_1", "east", bx1, [3678, 3679], f1, role="Стеллаж разгрузки", group="Южный ангар АТП")
    _must_wall(solver, "sfz_huojiaman", "east", bx1, [3688, 3689], f1, role="Стеллаж ящиков", group="Южный ангар АТП")
    _must_exact(solver, "sfz_youtong", (-4014, f1, 3675), desired_front="west", role="Бочка керосина", group="Южный ангар АТП", require_front_clear=False)
    _must_wall(solver, "wu_zi_xiang_11", "south", bz1, [-4021, -4020], f1, role="Контейнер запчастей", group="Южный ангар АТП")
    _must_wall(solver, "sfz_cangkuxiangzi", "south", bz1, [-4017, -4016], f1, role="Ящики контрабанды", group="Южный ангар АТП")
    _must_exact(solver, "sfz_duidiepeijianxiang", (-4021, f1, 3688), desired_front="north", role="Штабель контрабанды", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "you_tong_1", (-4018, f1, 3688), desired_front="north", role="Бочки ГСМ ангара", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "di_niu_1", (-4016, f1, 3689), desired_front="north", role="Рохля разгрузки", group="Южный ангар АТП", require_front_clear=False)
    _must_exact(solver, "sfz_csdanyaoxiang", (-4014, f1, 3692), desired_front="north", role="Ящик боеприпасов", group="Южный ангар АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["zhi_xiang_1", "sfz_laji_3", "sfz_laji_4"], (-4029, f1, 3686), radius=2, seed=889, group="Южный ангар АТП")
    solver.place_floor_clutter_cluster(["sfz_zhixiang", "sfz_laji_5"], (-4017, f1, 3679), radius=2, seed=893, group="Южный ангар АТП")
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_shuipinglaji"], (-4020, f1, 3690), radius=2, seed=897, group="Южный ангар АТП")

    # 4. Single Sheltered Bandit Campfire Nook (X=-4032..-4024, Z=3669..3673) — ONLY ONE CAMPFIRE IN ATP!
    _must_exact(solver, "sfz_gouhuo", (-4028, f1, 3670), desired_front="north", role="Единственный костёр бандитов АТП", group="Привал бандитов АТП", require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4031, f1, 3670), desired_front="east", role="Табурет у костра", group="Привал бандитов АТП", require_front_clear=False)
    _must_exact(solver, "sfz_dengzi", (-4025, f1, 3670), desired_front="west", role="Табурет у костра", group="Привал бандитов АТП", require_front_clear=False)
    _must_exact(solver, "sfz_heisebeibao", (-4029, f1, 3673), desired_front="north", role="Рюкзак под навесом", group="Привал бандитов АТП", require_front_clear=False)
    _must_exact(solver, "sfz_lvsebeibao", (-4026, f1, 3673), desired_front="north", role="Рюкзак под навесом", group="Привал бандитов АТП", require_front_clear=False)
    solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_shuipinglaji", "sfz_laji_4"], (-4028, f1, 3671), radius=2, seed=899, group="Привал бандитов АТП")


# ---------------------------------------------------------------------------
# PHASE 10: SOVIET PO-2 CONCRETE PERIMETER FENCE (brown_terracotta + piers + 3D sfz_tiesiwang)
# ---------------------------------------------------------------------------

def build_perimeter_po2_fence(wb: StudioWorkbench):
    """Build authentic Soviet PO-2 diamond-ribbed concrete perimeter wall (brown_terracotta + stone_bricks piers
    + 3D sfz_tiesiwang concertina barbed wire) with wide West Road Gate & 3 tactical breaches!
    """
    west_breach = {(-4054, z) for z in range(3668, 3671)}       # 3m tactical West breach
    north_breach = {(x, 3623) for x in range(-4018, -4015)}     # 3m tactical North breach
    south_breach = {(x, 3700) for x in range(-4008, -4004)}     # 4m tactical South rear breach
    east_gate = {(-3962, z) for z in range(3656, 3663)}         # 7m wide open East truck road gate!

    segments: list[tuple[str, list[tuple[int, int]], set[tuple[int, int]], int]] = [
        # West-North fence (south of NW giant spruce tree -4050, 3625)
        ("z", [(-4056, z) for z in range(3632, 3639)], set(), GND_W),
        ("x", [(x, 3632) for x in range(-4056, -4036)], set(), GND_W),
        # West-South fence (south of Gatehouse Z=3653 to SW HQ West wall Z=3686)
        ("z", [(-4054, z) for z in range(3654, 3687)], west_breach, GND_W),
        ("x", [(x, 3686) for x in range(-4054, -4048)], set(), GND_W),
        # North fence between NW Bldg (-4023) and North Garage (-4010)
        ("x", [(x, 3623) for x in range(-4022, -4010)], north_breach, GND_W),
        # North fence between North Garage (-3986) and NE Barn (-3967, Z=3629)
        ("x", [(x, 3623) for x in range(-3985, -3966)], set(), GND_N),
        ("z", [(-3967, z) for z in range(3623, 3629)], set(), GND_N),
        # East fence between NE Barn (Z=3655) and SE Barn (Z=3666)
        ("z", [(-3962, z) for z in range(3655, 3666)], east_gate, GND_N),
        # South perimeter wall along Z=3700 (from SW HQ East -4034 to SE Barn West -3971)
        ("x", [(x, 3700) for x in range(-4034, -3971)], south_breach, GND_W),
        ("z", [(-3971, z) for z in range(3693, 3701)], set(), GND_W),
    ]

    points: dict[tuple[int, int], tuple[str, int]] = {}
    piers: set[tuple[int, int]] = set()
    for axis, pts, skip, gnd_y in segments:
        n = len(pts)
        for idx, pt in enumerate(pts):
            if pt in skip:
                continue
            if pt in points:
                piers.add(pt)
            else:
                points[pt] = (axis, gnd_y)
            is_end = idx == 0 or idx == n - 1
            prev_skip = idx > 0 and pts[idx - 1] in skip
            next_skip = idx < n - 1 and pts[idx + 1] in skip
            if is_end or prev_skip or next_skip or (idx % 5 == 0):
                piers.add(pt)

    for (x, z), (axis, gnd_y) in sorted(points.items()):
        # Ensure solid concrete footing down to gnd_y
        for y in range(gnd_y - 1, gnd_y + 1):
            wb.set_block(x, y, z, "stone_bricks")
        if (x, z) in piers:
            wb.set_block(x, gnd_y + 1, z, "magenta_wool")
            wb.set_block(x, gnd_y + 2, z, "stone_bricks")
            wb.set_block(x, gnd_y + 3, z, "stone_bricks")
            wb.put_collapsible((x, gnd_y + 4, z), "stone_bricks", "up", (4, 4, 4, 4))
            wb.features["po2_piers"] += 1
        else:
            # Authentic Soviet PO-2 diamond-ribbed concrete wall panel (brown_terracotta!)
            wb.set_block(x, gnd_y + 1, z, "stone_bricks")
            wb.set_block(x, gnd_y + 2, z, "brown_terracotta")
            wb.set_block(x, gnd_y + 3, z, "brown_terracotta")
            wb.features["po2_panels"] += 1
            # 3D Concertina barbed wire along top (Y=gnd_y+4 + proxy at Y=gnd_y+5) when clear air!
            wire_y = gnd_y + 4
            if wb.name((x, wire_y, z)) in AIR and wb.name((x, wire_y + 1, z)) in AIR:
                facing = "north" if axis == "x" else "east"
                wb.put((x, wire_y, z), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
                wb.put(
                    (x, wire_y + 1, z),
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, x),
                        "y": (3, wire_y + 1),
                        "z": (3, z),
                        "keepPacked": (1, 0),
                        "Facing": (1, DIRECTION[facing]),
                        "Origin": (4, packed_position((x, wire_y, z))),
                        "BlockName": (8, "sfz_tiesiwang"),
                    },
                )
                wb.features["barbed_wire_panels"] += 1

    # Low rubble edges on tactical breaches (center 100% clear walkable!)
    for bx, bz in (west_breach | north_breach | south_breach):
        wb.set_block(bx, GND_W, bz, "cobblestone")


# ---------------------------------------------------------------------------
# SELF-AUDIT & HARD INVARIANT ASSERTIONS
# ---------------------------------------------------------------------------

def fix_double_grass_slopes(wb: StudioWorkbench):
    """Enforce strictly single-layer grass slopes across the ENTIRE ownership box:
    replace every buried `minecraft:grass_block` directly beneath `framed_collapsible_block[grass_block]` with `minecraft:dirt`!
    """
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    ov = wb.to_overlay()
    fixed = 0
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(64, 92):
                p = (x, y, z)
                if ov.name(p) != "framedblocks:framed_collapsible_block":
                    continue
                be = ov.entity(p)
                if not be:
                    continue
                camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                if camo == "minecraft:grass_block" and ov.name((x, y - 1, z)) == "minecraft:grass_block":
                    bp = (x, y - 1, z)
                    wb.allow_protected.add(bp)
                    wb.put(bp, state("dirt"), force=True)
                    fixed += 1
    wb.features["double_grass_slopes_fixed"] = fixed


def cleanup_orphan_leaves(wb: StudioWorkbench):
    """Remove ANY detached floating tree logs/wood/leaves across Y=72..108 inside ownership bounds!
    Grounded tree trunks touching soil/stone at Y<=79 (and trunks just outside bounds) stay 100% intact.
    """
    from collections import deque
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    ov = wb.to_overlay()
    tree_wood: set[tuple[int, int, int]] = set()
    tree_leaves: set[tuple[int, int, int]] = set()
    grounded_seeds: set[tuple[int, int, int]] = set()

    # Scan slightly wider (-5..+5) so border trees rooted outside bounds keep their branches intact!
    for x in range(x0 - 5, x1 + 6):
        for z in range(z0 - 5, z1 + 6):
            for y in range(72, y1 + 1):
                p = (x, y, z)
                n = ov.name(p)
                if n.endswith(("_log", "_wood")):
                    # Exclude our built architectural spruce_wood ridge beams/benches/cargo inside buildings!
                    below = ov.name((x, y - 1, z))
                    in_owned = x0 <= x <= x1 and z0 <= z <= z1
                    if not in_owned or below not in AIR:
                        grounded_seeds.add(p)
                    tree_wood.add(p)
                elif n.endswith("_leaves") and x0 <= x <= x1 and z0 <= z <= z1:
                    tree_leaves.add(p)

    # 1. BFS 26-connected from grounded wood seeds through all wood to find grounded trunks/branches
    grounded_wood: set[tuple[int, int, int]] = set(grounded_seeds)
    q = deque(grounded_seeds)
    nbr26 = [(dx, dy, dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1) if (dx, dy, dz) != (0, 0, 0)]
    while q:
        cx, cy, cz = q.popleft()
        for dx, dy, dz in nbr26:
            nb = (cx + dx, cy + dy, cz + dz)
            if nb in tree_wood and nb not in grounded_wood:
                grounded_wood.add(nb)
                q.append(nb)

    floating_wood = {p for p in (tree_wood - grounded_wood) if x0 <= p[0] <= x1 and z0 <= p[2] <= z1}
    for p in floating_wood:
        wb.allow_protected.add(p)
        wb.put(p, state("air"), force=True)

    # 2. BFS up to 7 steps from grounded_wood through leaves to keep ONLY attached canopies
    connected_leaves: set[tuple[int, int, int]] = set()
    ql = deque((t, 0) for t in grounded_wood)
    while ql:
        (cx, cy, cz), dist = ql.popleft()
        if dist >= 7:
            continue
        for dx, dy, dz in ((1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1)):
            nb = (cx + dx, cy + dy, cz + dz)
            if nb in tree_leaves and nb not in connected_leaves:
                connected_leaves.add(nb)
                ql.append((nb, dist + 1))
    orphans = tree_leaves - connected_leaves
    for p in orphans:
        wb.allow_protected.add(p)
        wb.put(p, state("air"), force=True)
    wb.features["floating_wood_cleaned"] = len(floating_wood)
    wb.features["orphan_leaves_cleaned"] = len(orphans)


def assert_invariants(wb: StudioWorkbench):
    """Hard programmatic assertions: ender_chest preserved, zero banned blocks, zero double-grass slopes,
    zero floating treetops, zero dead/disconnected bunker_cable components, open hinged doors on solid jambs!
    """
    from collections import deque
    ov = wb.to_overlay()

    # 1. HARD PROTECTED INVARIANT: minecraft:ender_chest @ (-4042, 63, 3684)
    assert ov.name(ENDER_CHEST_POS) == "minecraft:ender_chest", (
        f"HARD INVARIANT VIOLATED: expected minecraft:ender_chest @ {ENDER_CHEST_POS}, got {ov.name(ENDER_CHEST_POS)}"
    )
    ec_be = ov.entity(ENDER_CHEST_POS)
    assert ec_be is not None and get(ec_be, "id") == "minecraft:ender_chest", (
        f"HARD INVARIANT VIOLATED: missing ender_chest BlockEntity @ {ENDER_CHEST_POS}"
    )
    for adj in ((-4041, 63, 3684), (-4042, 63, 3685)):
        assert ov.name(adj) in AIR and ov.name((adj[0], adj[1] + 1, adj[2])) in AIR, (
            f"ender_chest access blocked at {adj}: {ov.name(adj)}"
        )
        assert ov.name((adj[0], adj[1] - 1, adj[2])) not in AIR, f"ender_chest access floor missing below {adj}"

    # 2. Full ownership scan: forbidden blocks, double-grass slopes, doors, campfires, lamps, cables
    bad_hits: list[tuple[str, tuple[int, int, int]]] = []
    double_grass: list[tuple[int, int, int]] = []
    bad_doors: list[tuple[str, tuple[int, int, int]]] = []
    campfires: list[tuple[int, int, int]] = []
    deng_lamps: set[tuple[int, int, int]] = set()
    panels: set[tuple[int, int, int]] = set()
    cables: set[tuple[int, int, int]] = set()
    high_trees: list[tuple[str, tuple[int, int, int]]] = []

    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                n = ov.name(p)
                if n in AIR:
                    continue
                if n in FORBIDDEN_OUTPUT_BLOCKS:
                    bad_hits.append((n, p))
                if n == "framedblocks:framed_collapsible_block":
                    be = ov.entity(p)
                    if be:
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in FORBIDDEN_OUTPUT_BLOCKS:
                            bad_hits.append((f"camo:{camo}", p))
                        if camo == "minecraft:grass_block" and ov.name((x, y - 1, z)) == "minecraft:grass_block":
                            double_grass.append(p)
                if n in ("minecraft:iron_door", "minecraft:oak_door"):
                    pr = ov.props(p)
                    if pr.get("open") != "true":
                        bad_doors.append((f"closed:{n}", p))
                if n == "zcraft_decorations:sfz_gouhuo":
                    campfires.append(p)
                if n == "zcraft_decorations:deng_1":
                    deng_lamps.add(p)
                    assert ov.name((x, y + 1, z)) not in AIR, f"Floating deng_1 lamp @ {p}!"
                if n.startswith("zcraft_decorations:dian_xiang"):
                    panels.add(p)
                if n == "raidpack:bunker_cable":
                    cables.add(p)
                if y >= 94 and -4004 <= x <= -3978 and 3662 <= z <= 3694 and n in TREE_BLOCKS:
                    high_trees.append((n, p))

    assert not bad_hits, f"FORBIDDEN/LEGACY BLOCKS FOUND ({len(bad_hits)}): {bad_hits[:12]}"
    assert not double_grass, f"DOUBLE-LAYER GRASS SLOPES FOUND ({len(double_grass)}): {double_grass[:10]}"
    assert not bad_doors, f"CLOSED/INVALID DOORS FOUND ({len(bad_doors)}): {bad_doors[:10]}"
    assert not high_trees, f"FLOATING CANOPY TREETOP STILL PRESENT ({len(high_trees)}): {high_trees[:10]}"
    assert len(campfires) == 1, f"Expected EXACTLY 1 campfire in ATP, found {len(campfires)}: {campfires}"
    assert len(deng_lamps) >= 20, f"Expected >=20 deng_1 lamps across all 9 ATP buildings, found {len(deng_lamps)}"

    # 3. Verify EVERY connected bunker_cable component has length >= 3 AND connects to a real lamp or breaker panel!
    seen_c: set[tuple[int, int, int]] = set()
    dead_cables: list[tuple[int, tuple[int, int, int]]] = []
    for c in sorted(cables):
        if c in seen_c:
            continue
        comp: list[tuple[int, int, int]] = []
        q = deque([c])
        seen_c.add(c)
        while q:
            u = q.popleft()
            comp.append(u)
            for dx, dy, dz in ((1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1)):
                nb = (u[0] + dx, u[1] + dy, u[2] + dz)
                if nb in cables and nb not in seen_c:
                    seen_c.add(nb)
                    q.append(nb)
        # Check if component touches a lamp or panel (within 2 blocks vertically for tall breaker panels)
        touches_io = False
        for u in comp:
            for dx in (-1, 0, 1):
                for dy in (-2, -1, 0, 1):
                    for dz in (-1, 0, 1):
                        if abs(dx) + abs(dz) <= 1:
                            nb = (u[0] + dx, u[1] + dy, u[2] + dz)
                            if nb in deng_lamps or nb in panels:
                                touches_io = True
                                break
                    if touches_io:
                        break
                if touches_io:
                    break
            if touches_io:
                break
        if len(comp) < 3 or not touches_io:
            dead_cables.append((len(comp), comp[0]))
    assert not dead_cables, f"DISCONNECTED/DEAD BUNKER_CABLE RUNS ({len(dead_cables)}): {dead_cables}"

    # 4. Verify EVERY edited cell is strictly inside ALLOWED_BOUNDS
    for p in wb.edits:
        assert wb.in_bounds(p), f"OUTSIDE OWNERSHIP BOUNDS {ALLOWED_BOUNDS}: {p}"


def build_plan(view: WorldView) -> StudioWorkbench:
    # Pre-check hard invariant in live world
    assert get(view.block(ENDER_CHEST_POS), "Name") == "minecraft:ender_chest", (
        f"Baseline world missing minecraft:ender_chest @ {ENDER_CHEST_POS}!"
    )

    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    clear_and_grade_compound(wb)

    with wb.create_solver() as solver:
        build_west_gate_and_gatehouse(wb, solver)
        build_nw_admin_building(wb, solver)
        build_north_3bay_garage(wb, solver)
        build_ne_machinery_barn(wb, solver)
        build_se_terrace_barn(wb, solver)
        build_east_repair_canopy(wb, solver)
        build_central_utility_shed(wb, solver)
        build_sw_hq_cellar_and_south_barn(wb, solver)
        build_perimeter_po2_fence(wb)

        wb.notes.append(f"solver_placed={len(solver.placed)}, solver_rejected={len(solver.rejected)}")
        assert len(solver.placed) >= 150, f"Too few solver props landed: {len(solver.placed)}"

    fix_double_grass_slopes(wb)
    cleanup_orphan_leaves(wb)
    assert_invariants(wb)
    return wb


# ---------------------------------------------------------------------------
# VERIFICATION SPEC (REAL OUTSIDE SURFACE ENTRANCES -> ALL 9 BUILDINGS + CELLAR + EAST GATE EXIT!)
# ---------------------------------------------------------------------------

VERIFY_SPEC = {
    "entrances": [
        (-4065, 72, 3643),  # Real outside West Gravel Road approach!
    ],
    "targets": [
        (-4055, 72, 3650),  # West Gatehouse interior
        (-4030, 72, 3632),  # NW Bldg 1F barracks
        (-4029, 72, 3622),  # NW Bldg 1F north storage
        (-4030, 77, 3633),  # NW Bldg 2F barracks/lookout
        (-4030, 77, 3622),  # NW Bldg 2F officer/map room
        (-4006, 73, 3638),  # North Garage Bay 1
        (-3995, 73, 3638),  # North Garage Bay 2 beside ZIL-130
        (-3990, 73, 3638),  # North Garage Bay 3
        (-3975, 73, 3648),  # NE Machinery Barn South bay
        (-3975, 73, 3636),  # NE Machinery Barn North workshop bay
        (-3963, 74, 3678),  # SE Higher Terrace Barn warehouse center
        (-3948, 74, 3659),  # East Gate outer Eastern Gravel Road exit!
        (-3993, 72, 3680),  # East Open Repair Canopy center
        (-4015, 72, 3660),  # Central Courtyard Utility Shed interior
        (-4028, 72, 3669),  # Sheltered Campfire Nook
        (-4028, 72, 3683),  # Attached South Barn Wing West Armory bay
        (-4018, 72, 3683),  # Attached South Barn Wing East Staging bay
        (-4041, 72, 3679),  # SW HQ 1F North Entry Lobby
        (-4040, 72, 3692),  # SW HQ 1F South Room
        (-4041, 77, 3681),  # SW HQ 2F North Captive Loft ("Nimble")
        (-4041, 77, 3690),  # SW HQ 2F South Bandit Bunk Loft
        (-4041, 63, 3684),  # Underground Cellar right in front of minecraft:ender_chest @ (-4042, 63, 3684)!
        (-4038, 63, 3688),  # Underground Contraband Cellar center
    ],
}


def write_preview_world(wb: StudioWorkbench, preview_dir: Path, source_world: Path = WORLD_DEFAULT):
    """Write a complete self-contained read-only preview world (NEVER touching saves/projecty-world!)."""
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    # Copy project_y_zones.json so WorldView / map_verify / gpu_inspector open preview_dir seamlessly
    zones_src = source_world / "project_y_zones.json"
    if zones_src.exists():
        shutil.copy2(zones_src, preview_dir / "project_y_zones.json")

    # Copy unmodified neighbor regions covering +40m margin around ATP (X=-4120..-3900, Z=3560..3760)
    needed_regions = {
        (rx, rz)
        for rx in range(-4120 // 512, (-3900 // 512) + 1)
        for rz in range(3560 // 512, (3760 // 512) + 1)
    }
    for rx, rz in sorted(needed_regions):
        src_mca = source_world / "region" / f"r.{rx}.{rz}.mca"
        if src_mca.exists():
            shutil.copy2(src_mca, reg_dir / src_mca.name)

    # Stage modified chunks into preview_dir/region/
    paths, changes = stage_plan(wb, reg_dir)

    # Re-read staged preview world to verify ender_chest & key edits landed on disk!
    pv = WorldView(preview_dir)
    assert get(pv.block(ENDER_CHEST_POS), "Name") == "minecraft:ender_chest", (
        f"STAGED PREVIEW LOST ender_chest @ {ENDER_CHEST_POS}!"
    )
    assert pv.entities.get(ENDER_CHEST_POS) is not None, "STAGED PREVIEW LOST ender_chest BE!"
    print(f"PREVIEW WORLD STAGED: {preview_dir} ({len(paths)} regions modified, {len(changes)} chunks, ender_chest verified!)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Stage standalone dry-run preview world here")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on preview/memory plan")
    parser.add_argument("--verify-out", type=Path, default=None, help="Optional JSON path for map_verify output")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        prop_counts = Counter(p["id"] for p in wb.prop_log)
        print(
            f"PLANNED: edits={len(wb.edits)}, bes={len(wb.bes)}, props={len(wb.prop_log)} "
            f"({len(prop_counts)} unique), features={dict(wb.features)}"
        )
        write_preview_world(wb, args.preview_dir, WORLD_DEFAULT)
        if args.verify:
            from map_verify import print_verify_summary, verify_region
            pv = WorldView(args.preview_dir)
            from scene_assets import PlanOverlay
            ov = PlanOverlay(view=pv)
            # 1. Full compound + cellar + ender_chest reachability verification (physics, props, cables, frames)
            rep_full = verify_region(ov, ALLOWED_BOUNDS, spec=VERIFY_SPEC, outdoor=True, check_hd=False)
            print("--- VERIFY FULL COMPOUND + CELLAR (physics/props/cables/reachability) ---")
            print_verify_summary(rep_full, limit=30)
            # 2. Full HD material audit (assert ZERO non-HD blocks except protected minecraft:ender_chest @ (-4042, 63, 3684))
            rep_hd = verify_region(ov, ALLOWED_BOUNDS, spec=VERIFY_SPEC, outdoor=True, check_hd=True)
            unexpected_errs = [
                e for e in rep_hd.get("errors", [])
                if not (
                    e.get("code") == "LOWRES_16PX_BLOCK"
                    and (e.get("block") == "minecraft:ender_chest" or e.get("detail", {}).get("block") == "minecraft:ender_chest")
                    and tuple(e.get("pos", ())) == ENDER_CHEST_POS
                )
            ]
            print(f"--- VERIFY HD AUDIT: total_errors={len(rep_hd.get('errors', []))} unexpected_errors={len(unexpected_errs)} (1 expected: protected ender_chest @ {ENDER_CHEST_POS}) ---")
            for e in unexpected_errs[:20]:
                print("  [UNEXPECTED ERR]", e)
            if args.verify_out:
                args.verify_out.parent.mkdir(parents=True, exist_ok=True)
                args.verify_out.write_text(json.dumps(rep_full, ensure_ascii=False, indent=2), encoding="utf-8")
            wb.close()
            if rep_full["status"] != "PASS" or unexpected_errs:
                sys.exit(1)
        else:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-s02-atp-farm-",
        description="Cordon S02: Full architectural rebuild of ATP Bandit Farm (all 9 buildings, 3-bay garage + ZIL-130, 21x25m trussed canopy, West KPP Gatehouse, SW HQ + rear cellar stairwell preserving ender_chest)",
        verify_bbox=(-4068, -3946, 64, 108, 3614, 3706),
        verify_spec={
            "entrances": VERIFY_SPEC["entrances"],
            "targets": [t for t in VERIFY_SPEC["targets"] if t[1] >= 64],
        },
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
