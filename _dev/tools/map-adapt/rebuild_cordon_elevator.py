"""Cordon Rework Wave 1 (Builder 06B): Grain Elevator Complex (S07, East Barn & S13).

Ownership (strict disjoint bounds — ZERO edits outside):
  X = -4208..-4136, Y = 68..104, Z = 3496..3576

Shared seam contract with Builder 06A (Bridge S40, X=-4135..-4092, Z=3440..3516):
  - Picks up 06A's 6m gravel turnoff stub seamlessly at X=-4136, Z=3499..3504, Y=75 (feet Y=76)
    with a smooth grass slope on Z=3505 up to East Barn plinth Y=76; grades gently up 1m to
    Y=76 across X=-4136..-4148 curving north/west past East Barn into BOTH S07 drive-through
    grain silo chutes and the West turning loop into the Elevator concrete courtyard.

Audit fixes implemented:
  1. Graded 6m gravel/concrete access road from X=-4136, Z=3503..3509 with single-layer
     FramedBlocks grass embankment shoulders; complete demolition of the pointless 18m
     cobblestone ramp-wall (X=-4156..-4153, Z=3526..3543).
  2. Complete demolition of the legacy diamond_block/yellow_wool/melon-wheel truck
     (X=-4185..-4170, Z=3544..3549), replaced by ONE Svalka Motor Yard-grade Soviet ZIL-130
     grain truck parked logically under S07's East grain chute (X=-4157..-4155, Z=3513..3524).
  3. Monumental Soviet Grain Elevator S07: heavy grounded reinforced concrete piers,
     battered wheel-guards, monolithic FramedBlocks haunched girders & steel cross-bracing
     over a paved concrete drive-through loading apron (ZERO oak_fence stilts, ZERO grass
     under chutes); grounded 2m wide concrete/steel industrial staircase to a richly outfitted
     2nd-floor grain sorting & hopper control loft with thin FramedBlocks roof & skylight breach.
  4. East Barn (X=-4150..-4136, Z=3510..3526): removed obstructing North lean-to (opening the
     access road), opened wide 5x4m West yard double gates + West weigh-station door + South
     yard exit, rebuilt thin FramedBlocks pitched roof & cupola aligned seamlessly to X=-4135,
     added interior grounded staircase to 2F loft, outfitted as grain-sack storage & weigh-station.
  5. S13 Brick Mill & Gallery Annex: stripped 100% of emerald_block cubes, removed all 5 middle
     pillars choking the gallery center (supported cleanly on perimeter pilasters & overhead
     FramedBlocks transverse trusses), laid worn concrete/timber floor, moved open campfire OUT
     to ONE safe outdoor sheltered yard corner between S07 and East Barn, and wired full
     dian_xiang -> continuous raidpack:bunker_cable -> deng_1 industrial lighting across all rooms.
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from collections import Counter, deque
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import (  # noqa: E402
    StudioWorkbench,
    commit_workbench,
    det_hash,
    make_collapsible_be,
    make_collapsible_state,
)
from dress_agroprom import AIR, WorldView, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT, framed_camo_state  # noqa: E402

# Primary ownership + Coordinator-authorized seam expansions (ZERO overlap with Builder 06A!):
#   1. Primary plot:              X=-4208..-4136, Y=68..104, Z=3496..3576
#   2. East Barn east shell/eave: X=-4135..-4133, Y=75..100, Z=3506..3532 (NEVER touches 06A Z=3496..3505!)
#   3. Sliced SE oak tree clear:  X=-4140..-4134, Y=74..93,  Z=3570..3577
ALLOWED_BOUNDS = (-4208, -4133, 68, 104, 3496, 3577)
PRIMARY_BOUNDS = (-4208, -4136, 68, 104, 3496, 3576)
EAST_SHELL_BOUNDS = (-4135, -4133, 75, 100, 3506, 3532)
SE_TREE_BOUNDS = (-4140, -4134, 74, 93, 3570, 3577)
X0, X1, Y0, Y1, Z0, Z1 = PRIMARY_BOUNDS
VERIFY_BBOX = (-4208, -4133, 72, 103, 3496, 3577)


def in_authorized_bounds(p: tuple[int, int, int]) -> bool:
    x, y, z = p
    for bx0, bx1, by0, by1, bz0, bz1 in (PRIMARY_BOUNDS, EAST_SHELL_BOUNDS, SE_TREE_BOUNDS):
        if bx0 <= x <= bx1 and by0 <= y <= by1 and bz0 <= z <= bz1:
            return True
    return False

YARD_Y = 76   # Solid courtyard/building floor block Y (standing feet Y = 77)
FLOOR_Y = 77
LOFT_SLAB_Y = 86
LOFT_Y = 87

# Real outside surface entrances + key indoor/outdoor targets for map_verify.py
VERIFY_SPEC = {
    "entrances": [
        [-4138, 76, 3501],  # New 6m graded access road picking up Builder 06A seam (X=-4136, Z=3499..3504, Y=75)
    ],
    "targets": [
        [-4166, 77, 3516],  # S07 West drive-through grain chute lane
        [-4162, 77, 3531],  # Elevator central concrete courtyard
        [-4163, 87, 3516],  # S07 2nd-floor grain sorting & hopper control loft
        [-4144, 77, 3508],  # East Barn north grain-receiving lean-to wing
        [-4144, 77, 3517],  # East Barn ground-floor grain storage hall
        [-4144, 77, 3524],  # East Barn south weigh-station bay
        [-4144, 87, 3517],  # East Barn 2nd-floor upper headhouse loft
        [-4191, 77, 3541],  # S13 Brick Mill west processing hall
        [-4178, 77, 3554],  # S13 South Gallery unobstructed center
        [-4180, 77, 3560],  # S13 South Foreman alcove
        [-4139, 77, 3529],  # Safe sheltered outdoor stalker camp corner (SE yard beside East Barn)
    ],
}

CORNERS = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE (FramedBlocks face="up" order!)

BANNED_AFTER_REBUILD = frozenset({
    "minecraft:emerald_block",
    "minecraft:diamond_block",
    "minecraft:melon",
    "minecraft:oak_fence",
    "minecraft:oak_stairs",
    "minecraft:green_terracotta",
    "minecraft:black_concrete",
    "minecraft:cobweb",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:redstone_lamp",
    "minecraft:yellow_wool",
    "minecraft:blue_wool",
    "minecraft:pink_wool",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:sponge",
    "minecraft:crafting_table",
    "minecraft:chain",
    "minecraft:oak_door",
})


# ---------------------------------------------------------------------------
# FramedBlocks & Geometry Helpers
# ---------------------------------------------------------------------------

def up_ew(west_d: int, east_d: int) -> tuple[int, int, int, int]:
    """face='up' depths (NW, SW, SE, NE) sloping along X."""
    return (west_d, west_d, east_d, east_d)


def up_ns(north_d: int, south_d: int) -> tuple[int, int, int, int]:
    """face='up' depths (NW, SW, SE, NE) sloping along Z."""
    return (north_d, south_d, south_d, north_d)


def down_ew(west_d: int, east_d: int) -> tuple[int, int, int, int]:
    """face='down' depths (SW, NW, NE, SE) sloping along X."""
    return (west_d, west_d, east_d, east_d)


def down_ns(north_d: int, south_d: int) -> tuple[int, int, int, int]:
    """face='down' depths (SW, NW, NE, SE) sloping along Z."""
    return (south_d, north_d, north_d, south_d)


def make_framed_post_be(x: int, y: int, z: int, material: str) -> dict:
    full = material if ":" in material else "minecraft:" + material
    return {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, {"Name": (8, full)})}),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    wb.put(
        pos,
        state("framedblocks:framed_post", axis=axis, glowing="false", propagates_skylight="false", waterlogged="false"),
        make_framed_post_be(*pos, material),
    )


def put_glass_pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str, mat: str = "gray_stained_glass_pane"):
    wb.set_block(
        x, y, z, mat,
        east="true" if axis == "x" else "false",
        west="true" if axis == "x" else "false",
        north="true" if axis == "z" else "false",
        south="true" if axis == "z" else "false",
        waterlogged="false",
    )


def put_iron_bars(wb: StudioWorkbench, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north="true" if n else "false",
        south="true" if s else "false",
        east="true" if e else "false",
        west="true" if w else "false",
        waterlogged="false",
    )


def value_noise(x: float, z: float, salt: int) -> float:
    ix, iz = math.floor(x), math.floor(z)
    fx, fz = x - ix, z - iz
    ux = fx * fx * (3.0 - 2.0 * fx)
    uz = fz * fz * (3.0 - 2.0 * fz)
    n00 = det_hash(ix, 0, iz, salt)
    n10 = det_hash(ix + 1, 0, iz, salt)
    n01 = det_hash(ix, 0, iz + 1, salt)
    n11 = det_hash(ix + 1, 0, iz + 1, salt)
    nx0 = n00 * (1.0 - ux) + n10 * ux
    nx1 = n01 * (1.0 - ux) + n11 * ux
    return nx0 * (1.0 - uz) + nx1 * uz


def fbm(x: float, z: float, salt: int) -> float:
    return 0.62 * value_noise(x, z, salt) + 0.38 * value_noise(x * 2.1, z * 2.1, salt + 71)


def weathered_concrete(x: int, z: int, *, salt: int = 11, oily: bool = False) -> str:
    """Coherent large-scale Soviet concrete slab wear (ZERO patchy checkerboard noise!)."""
    w = fbm(x * 0.11, z * 0.11, salt)
    if oily and w > 0.56:
        return "clay"
    if w > 0.72:
        return "andesite"
    if w < 0.34:
        return "stone"
    return "smooth_stone"


def weathered_brick(x: int, y: int, z: int, *, salt: int = 37) -> str:
    h = det_hash(x, y, z, salt)
    w = fbm(x * 0.25 + y * 0.15, z * 0.25 - y * 0.1, salt + 19)
    if w > 0.72 and h < 0.55:
        return "gold_ore"  # weathered ochre Soviet brick in STALKER_X256
    if h < 0.10:
        return "cracked_stone_bricks"
    if h < 0.17:
        return "granite"
    return "bricks"


def weathered_plaster(x: int, y: int, z: int, *, salt: int = 53) -> str:
    w = fbm(x * 0.20, z * 0.20 + y * 0.18, salt)
    if w > 0.66:
        return "yellow_concrete"
    if w < 0.28:
        return "white_concrete"
    return "light_gray_wool"


def roof_metal(x: int, z: int, *, dark: bool = False, slate: bool = False) -> str:
    """Cohesive Soviet industrial roofing with directional seam rust (ZERO cow-spot blotches!)."""
    if slate:
        # S13 weathered dark-gray asbestos slate sheets with subtle rusty seam strips
        seam = fbm(x * 0.35, z * 0.08, 91)
        return "nether_bricks" if seam > 0.78 else "red_wool"
    if dark:
        return "terracotta" if fbm(x * 0.2, z * 0.2, 97) > 0.76 else "nether_bricks"
    # S07 & East Barn cohesive dark rusted corrugated iron with directional water-runoff patina
    runoff = fbm(x * 0.42, z * 0.10, 91)
    return "brown_wool" if runoff > 0.66 else "nether_bricks"


def _allow_all_own_bounds(wb: StudioWorkbench):
    """Permit clean overwrite of legacy Stalwar blocks/vegetation inside our exact authorized boxes."""
    for bx0, bx1, by0, by1, bz0, bz1 in (PRIMARY_BOUNDS, EAST_SHELL_BOUNDS, SE_TREE_BOUNDS):
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                for y in range(by0, by1 + 1):
                    p = (x, y, z)
                    on = get(wb.view.block(p), "Name", "")
                    if on.startswith(("examplemod:", "raidpack:")):
                        continue
                    if on in ("minecraft:chest", "minecraft:ender_chest", "minecraft:trapped_chest"):
                        continue
                    wb.allow_protected.add(p)


# ---------------------------------------------------------------------------
# Zone Predicates for Road, Courtyard, Buildings & Blend Ring
# ---------------------------------------------------------------------------

def in_north_road(x: float, z: float) -> bool:
    """6m wide gravel/concrete access road picking up Builder 06A seam at X=-4136, Z=3499..3504, Y=75,
    sweeping cleanly north of East Barn (Z=3506) and curving into S07 drive-through bays & West loop.
    """
    if -4150.5 <= x <= -4135.5:
        return 3499.0 <= z <= 3504.9
    if -4183.5 <= x < -4150.5:
        # Smooth S-curve shifting gently south from Z=3499..3505 (at X=-4151) to Z=3502..3509 (at X=-4168..-4183)
        t = max(0.0, min(1.0, (-4150.5 - x) / 14.0))
        t_s = t * t * (3.0 - 2.0 * t)
        z_lo = 3499.0 + 3.0 * t_s
        z_hi = 3505.0 + 4.0 * t_s
        return z_lo <= z <= z_hi
    return False


def in_west_loop_road(x: float, z: float) -> bool:
    """6m turning loop sweeping south around West end of S07 into the loading courtyard."""
    if -4183.5 <= x <= -4176.5 and 3506.0 <= z <= 3530.5:
        return True
    # Smooth corner fillet into courtyard
    if -4183.5 <= x <= -4171.0 and 3525.0 <= z <= 3531.5:
        return True
    return False


def in_courtyard_apron(x: float, z: float) -> bool:
    """Paved concrete loading apron serving S07 chutes, East Barn gates, and S13 mill."""
    # Under S07 drive-through bay + immediate north/south skirts (connects north road Z<=3509 to courtyard!)
    if -4175.0 <= x <= -4150.5 and 3506.0 <= z <= 3524.5:
        return True
    # Central Elevator courtyard (east of S13, south of S07, west of East Barn)
    if -4185.5 <= x <= -4147.0 and 3524.0 <= z <= 3541.5:
        return True
    # S13 inner L-courtyard apron (replaces old diamond/melon truck patch!)
    if -4186.0 <= x <= -4165.0 and 3541.0 <= z <= 3550.5:
        return True
    # East Barn south yard apron & service exit threshold
    if -4151.0 <= x <= -4136.0 and 3526.0 <= z <= 3531.0:
        return True
    # S13 East gallery exit threshold
    if -4166.5 <= x <= -4161.0 and 3551.0 <= z <= 3557.5:
        return True
    return False


def in_building_pad(x: float, z: float) -> bool:
    """Level Y=76 pads under S07, East Barn (full Z=3506..3526 matching X=-4135!), and S13."""
    if -4150.5 <= x <= -4135.5 and 3506.0 <= z <= 3526.5:
        return True
    if -4174.0 <= x <= -4150.5 and 3510.0 <= z <= 3526.5:
        return True
    if -4198.0 <= x <= -4185.5 and 3531.5 <= z <= 3550.5:
        return True
    if -4193.0 <= x <= -4165.5 and 3549.5 <= z <= 3558.5:
        return True
    if -4184.0 <= x <= -4177.5 and 3558.0 <= z <= 3563.5:
        return True
    return False


def in_editable_terrain(x: int, z: int) -> bool:
    """Editable terrain footprint inside own bounds (leaves a clean 1-2m rim where untouched)."""
    return (-4206 <= x <= -4136) and (3497 <= z <= 3574)


# ---------------------------------------------------------------------------
# PHASE 1: Demolition & Single-Layer Shared-Vertex Terrain / Road Grading
# ---------------------------------------------------------------------------

def build_terrain_and_roads(wb: StudioWorkbench):
    """Demolish legacy junk and grade seamless single-layer road, courtyard, and grass shoulders."""
    # 1A. Survey baseline natural ground height (in 1/16 blocks) across outer rim + interior
    base_h16: dict[tuple[int, int], tuple[int, int, int, int]] = {}
    base_y: dict[tuple[int, int], int] = {}
    TERRAIN_MATS = {
        "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
        "minecraft:gravel", "minecraft:stone", "minecraft:andesite", "minecraft:clay",
        "minecraft:cobblestone", "minecraft:sand", "minecraft:spruce_planks",
    }

    for x in range(X0 - 2, X1 + 3):
        for z in range(Z0 - 2, Z1 + 3):
            found_y = 75
            found_h = (16 * 76, 16 * 76, 16 * 76, 16 * 76)
            for y in range(84, 67, -1):
                p = (x, y, z)
                n = get(wb.view.block(p), "Name", "minecraft:air")
                if n == "framedblocks:framed_collapsible_block":
                    be = wb.view.entities.get(p)
                    if be and int(get(be, "face", -1)) == 1:
                        off = int(get(be, "offsets", 0))
                        ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
                        found_y = y
                        found_h = tuple(16 * y + d for d in ds)
                        break
                elif n in TERRAIN_MATS:
                    # Ignore elevated cobblestone ramp-wall blocks (Y>=77) when sampling natural ground!
                    if y >= 77 and n == "minecraft:cobblestone":
                        continue
                    found_y = y
                    found_h = (16 * (y + 1),) * 4
                    break
            base_y[(x, z)] = found_y
            base_h16[(x, z)] = found_h

    # 1B. Completely clear ALL legacy buildings, ramp-wall, diamond/melon truck, emerald_blocks,
    #     oak_fence stilts, floating stairs, and old props inside our exact disjoint bounds!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            # Clear everything above Y=76 inside editable area, and clear ramp/truck/structures cleanly
            in_ed = in_editable_terrain(x, z)
            for y in range(77, Y1 + 1):
                p = (x, y, z)
                n = wb.name(p)
                if n in AIR:
                    continue
                # Preserve untouched trees strictly outside the cleared complex/road zone (far SW/NW corners)
                in_far_tree_zone = (
                    (x <= -4199 and (z <= 3528 or z >= 3556))
                    or (z >= 3566 and x <= -4186)
                )
                if in_far_tree_zone and (n.endswith("_leaves") or n.endswith("_log") or n.endswith("_wood")):
                    continue
                if in_ed or n in BANNED_AFTER_REBUILD or n.startswith(("framedblocks:", "zcraft_decorations:")):
                    wb.put(p, state("air"))

    # 1B-2. Authorized East Barn legacy shell demolition (X=-4135..-4133, Y=76..100, Z=3506..3532)
    #       Erases all 332+ legacy light_gray_wool / orange framed_slope / glass / stone_bricks blocks!
    #       NEVER touches X=-4135, Z=3496..3505 (Builder 06A road & grass curb)!
    for x in range(-4135, -4132):
        for z in range(3506, 3533):
            for y in range(77, 101):
                p = (x, y, z)
                if wb.name(p) not in AIR:
                    wb.put(p, state("air"))
            # Restore clean ground surface at Y=76 along demolished legacy east wall footprint (X=-4135..-4134, Z=3506..3527)
            if x in (-4135, -4134) and 3506 <= z <= 3527:
                wb.set_block(x, 75, z, "dirt")
                wb.set_block(x, 76, z, "grass_block", snowy="false")

    # 1B-3. Authorized complete removal of sliced SE floating oak tree (X=-4140..-4134, Y=74..93, Z=3570..3577)
    for x in range(-4140, -4133):
        for z in range(3570, 3578):
            for y in range(74, 94):
                p = (x, y, z)
                n = wb.name(p)
                if any(tok in n for tok in ("leaves", "_log", "_wood")):
                    wb.put(p, state("air"))

    # 1C. Single-layer shared-vertex 1/16 heightfield solver anchored to exact outer rim + road seam!
    editable_cols = {(x, z) for x in range(X0, X1 + 1) for z in range(Z0, Z1 + 1) if in_editable_terrain(x, z)}
    verts: set[tuple[int, int]] = set()
    for x, z in editable_cols:
        for dx, dz in CORNERS:
            verts.add((x + dx, z + dz))

    def outer_h16(vx: int, vz: int) -> float:
        vals = []
        for ci, (dx, dz) in enumerate(CORNERS):
            cx, cz = vx - dx, vz - dz
            if (cx, cz) not in editable_cols:
                ch = base_h16.get((cx, cz))
                if ch is not None:
                    vals.append(float(ch[ci]))
        return sum(vals) / len(vals) if vals else float(16 * (YARD_Y + 1))

    def local_h16(vx: int, vz: int) -> float:
        vals = []
        for ci, (dx, dz) in enumerate(CORNERS):
            ch = base_h16.get((vx - dx, vz - dz))
            if ch is not None:
                vals.append(float(ch[ci]))
        return sum(vals) / len(vals) if vals else float(16 * (YARD_Y + 1))

    v_fixed: dict[tuple[int, int], float] = {}
    v_target: dict[tuple[int, int], float] = {}
    yard_h16 = float(16 * (YARD_Y + 1))   # Y=76 full block top -> 1232
    seam_h16 = float(16 * 76)             # Y=75 full block top -> 1216 (matches Builder 06A ~Y=75!)

    for vx, vz in verts:
        touches_outer = any((vx - dx, vz - dz) not in editable_cols for dx, dz in CORNERS)

        # Shared Seam Contract with Builder 06A at X=-4136, Z=3499..3504: EXACT Y=75.0 top surface (1216),
        # ramping smoothly UP 1.0m across X=-4136..-4148 (12m gentle grade = 8.3%) to Y=76.0 (1232)!
        # Z=3505 stays free to form a smooth grass slope up to East Barn plinth (Z=3506, Y=76.0)!
        if -4148 <= vx <= -4135 and 3499 <= vz <= 3505:
            t = max(0.0, min(1.0, (-4136.0 - float(vx)) / 12.0))
            t_s = t * t * (3.0 - 2.0 * t)
            h = seam_h16 + (yard_h16 - seam_h16) * t_s
            v_fixed[(vx, vz)] = h
            v_target[(vx, vz)] = h
        elif (
            in_building_pad(float(vx), float(vz))
            or in_courtyard_apron(float(vx), float(vz))
            or in_west_loop_road(float(vx), float(vz))
            or in_north_road(float(vx), float(vz))
        ):
            v_fixed[(vx, vz)] = yard_h16
            v_target[(vx, vz)] = yard_h16
        elif touches_outer:
            h = outer_h16(vx, vz)
            if vx >= -4136 and 3497 <= vz <= 3498:
                h = seam_h16
            v_fixed[(vx, vz)] = h
            v_target[(vx, vz)] = h
        else:
            v_target[(vx, vz)] = local_h16(vx, vz)

    # Relax free vertices smoothly + enforce <= 6/16 step per meter (ultra-gentle single-layer slopes!)
    free_v = sorted(v for v in v_target if v not in v_fixed)
    for _ in range(32):
        nxt = dict(v_target)
        for vx, vz in free_v:
            s_num, s_den = 0.0, 0.0
            for dx, dz, w in (
                (1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0),
            ):
                nv = (vx + dx, vz + dz)
                if nv in v_target:
                    s_num += w * v_target[nv]
                    s_den += w
            nxt[(vx, vz)] = 0.68 * (s_num / max(s_den, 1e-6)) + 0.32 * v_target[(vx, vz)]
        v_target = nxt

    for _ in range(40):
        changed = False
        for vx, vz in free_v:
            h = v_target[(vx, vz)]
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nv = (vx + dx, vz + dz)
                if nv in v_target:
                    nh = v_target[nv]
                    if h > nh + 6.0:
                        h = nh + 6.0
                        changed = True
                    elif h < nh - 6.0:
                        h = nh - 6.0
                        changed = True
            v_target[(vx, vz)] = h
        if not changed:
            break

    v_int = {v: int(round(h)) for v, h in v_target.items()}

    # 1D. Materialize strictly single-layer surface blocks + clean subsurface fill
    for x, z in sorted(editable_cols):
        hs = [v_int[(x + dx, z + dz)] for dx, dz in CORNERS]
        hi_h, lo_h = max(hs), min(hs)
        top_y = (hi_h - 1) // 16
        if lo_h < 16 * top_y:
            err_up = sum(max(0, 16 * top_y - h) for h in hs)
            err_dn = sum(max(0, h - 16 * top_y) for h in hs)
            if err_dn < err_up and top_y > 69:
                top_y -= 1
                hs = [min(16 * (top_y + 1), max(16 * top_y, h)) for h in hs]
            else:
                hs = [max(16 * top_y, min(16 * (top_y + 1), h)) for h in hs]
        depths = tuple(h - 16 * top_y for h in hs)
        if all(d == 0 for d in depths):
            top_y -= 1
            depths = (16, 16, 16, 16)

        # Clear any old blocks strictly above top_y up to Y=77 (ensures ZERO double-stacked grass!)
        for cy in range(top_y + 1, 79):
            if wb.name((x, cy, z)) not in AIR:
                wb.put((x, cy, z), state("air"))

        # Solid subsurface fill
        for fy in range(70, top_y):
            wb.set_block(x, fy, z, "stone" if fy < top_y - 2 else "dirt")

        # Choose coherent ground surface material by logistics zone
        cx, cz = x + 0.5, z + 0.5
        n_m = fbm(x * 0.14, z * 0.14, 137)
        n_track = fbm(x * 0.25, z * 0.25, 229)

        if in_building_pad(cx, cz):
            mat = weathered_concrete(x, z, salt=19)
        elif in_courtyard_apron(cx, cz):
            # Clean large-slab concrete courtyard with subtle tire tracks & localized oil bay under ZIL-130
            on_oil_pad = (-4157 <= x <= -4155 and 3520 <= z <= 3524)
            on_tire = (
                (x in (-4167, -4165, -4157, -4155) and 3509 <= z <= 3530)
                or (z in (3527, 3530) and -4181 <= x <= -4153)
            )
            is_apron_edge = (x == -4185 or z == 3541 or (x == -4147 and z >= 3531))
            if on_oil_pad:
                mat = "clay"
            elif is_apron_edge:
                mat = "stone_bricks" if n_m > 0.35 else "cobblestone"
            elif on_tire:
                mat = "andesite"
            elif n_m < 0.16:
                mat = "cobblestone"
            else:
                mat = weathered_concrete(x, z, salt=23)
        elif in_north_road(cx, cz) or in_west_loop_road(cx, cz):
            # Realistic Soviet gravel + cracked asphalt/concrete haul road (matching 06A gravel turnoff!)
            is_shoulder = (
                (in_north_road(cx, cz) and (-4150 <= x <= -4136) and z in (3499, 3504))
                or (in_west_loop_road(cx, cz) and x in (-4183, -4177))
            )
            if is_shoulder:
                mat = "gravel" if n_m < 0.65 else ("coarse_dirt" if n_m < 0.85 else "cobblestone")
            elif n_m < 0.42:
                mat = "gravel"
            elif n_m < 0.72:
                mat = "cobblestone"
            else:
                mat = "andesite"
        else:
            # Natural Zone grass & verge shoulders (smooth grass slope on Z=3505 up to East Barn plinth!)
            if -4150 <= x <= -4136 and z == 3505:
                mat = "grass_block"
            elif ((-4185 <= x <= -4136 and z == 3498) or (x in (-4184, -4176) and 3506 <= z <= 3532)) and n_m < 0.40:
                mat = "coarse_dirt" if n_track < 0.5 else "gravel"
            elif n_m < 0.14:
                mat = "coarse_dirt"
            else:
                mat = "grass_block"

        if depths == (16, 16, 16, 16):
            if mat == "grass_block":
                wb.set_block(x, top_y, z, "grass_block", snowy="false")
            else:
                wb.set_block(x, top_y, z, mat)
        else:
            camo_props = {"snowy": "false"} if mat == "grass_block" else None
            wb.put_collapsible((x, top_y, z), mat, "up", depths, camo_props=camo_props)

    # 1E. Eliminate ALL double-layered grass slope columns across ALL authorized bounds!
    #     Any buried grass_block directly below a framed_collapsible_block[grass_block] -> dirt!
    for bx0, bx1, by0, by1, bz0, bz1 in (PRIMARY_BOUNDS, EAST_SHELL_BOUNDS, SE_TREE_BOUNDS):
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                for y in range(max(71, by0 + 1), min(82, by1)):
                    p = (x, y, z)
                    if wb.name(p) == "framedblocks:framed_collapsible_block":
                        be = wb.bes.get(p) if p in wb.edits else wb.view.entities.get(p)
                        camo, _ = framed_camo_state(be)
                        if camo == "minecraft:grass_block":
                            below = (x, y - 1, z)
                            if in_authorized_bounds(below) and wb.name(below) == "minecraft:grass_block":
                                wb.set_block(*below, "dirt")


# ---------------------------------------------------------------------------
# PHASE 2: Monumental Soviet Grain Elevator S07 (X=-4174..-4151, Z=3510..3522)
# ---------------------------------------------------------------------------

def build_s07_grain_elevator(wb: StudioWorkbench):
    """Monumental concrete-supported Soviet grain silo with drive-through chutes,
    grounded industrial staircase, and richly articulated 2nd-floor hopper control loft.
    """
    sx0, sx1 = -4171, -4151
    sz0, sz1 = 3510, 3522

    # 2A. Paved concrete drive-through loading apron under S07 (ZERO grass under chutes!)
    for x in range(-4175, -4150):
        for z in range(3509, 3525):
            on_lane = (-4169 <= x <= -4163) or (-4159 <= x <= -4153)
            on_oil = (-4157 <= x <= -4155 and 3519 <= z <= 3524)
            if z in (3509, 3524) and not on_lane:
                wb.set_block(x, YARD_Y, z, "stone_bricks")
            elif on_oil:
                wb.set_block(x, YARD_Y, z, "clay")
            elif on_lane and x in (-4167, -4165, -4157, -4155):
                wb.set_block(x, YARD_Y, z, "andesite")
            else:
                wb.set_block(x, YARD_Y, z, weathered_concrete(x, z, salt=403))

    # 2B. SIX heavy grounded reinforced concrete structural piers (3 bents x N/S)
    #     Replacing ALL ~150 toothpick oak_fence stilts!
    #     Columns occupy Z=3510..3511 (North) and Z=3521..3522 (South) at X=-4171, -4161, -4151.
    #     Leaves wide 8-9m drive-through truck bays at X=-4170..-4162 and X=-4160..-4152!
    pier_xs = (-4171, -4161, -4151)
    for px in pier_xs:
        for pz_pair, inner_z, outer_z in (((3510, 3511), 3511, 3510), ((3521, 3522), 3521, 3522)):
            for pz in pz_pair:
                # Deep foundation footing anchored to Y=75..76
                wb.set_block(px, YARD_Y, pz, "magenta_wool")
                # Heavy reinforced concrete plinth Y=77..78
                for y in (77, 78):
                    wb.set_block(px, y, pz, "magenta_wool" if y == 77 else "stone_bricks")
                # Vertical precast concrete pier shaft Y=79..85
                for y in range(79, 86):
                    wb.set_block(px, y, pz, "gray_wool" if y % 2 == 1 else "stone_bricks")
            # 45-deg battered concrete wheel-guards flanking the pier base (protecting against trucks!)
            if px == -4161:
                # Center pier has wheel-guards on both East & West sides facing both truck lanes
                wb.put_collapsible((px - 1, 77, outer_z), "stone_bricks", "up", up_ew(2, 14))
                wb.put_collapsible((px + 1, 77, outer_z), "stone_bricks", "up", up_ew(14, 2))
                wb.set_block(px - 1, 77, inner_z, "emerald_ore")  # hazard bumper stripe!
                wb.set_block(px + 1, 77, inner_z, "emerald_ore")
            elif px == -4171:
                wb.put_collapsible((px - 1, 77, outer_z), "stone_bricks", "up", up_ew(2, 14))
                wb.set_block(px + 1, 77, inner_z, "emerald_ore")
            elif px == -4151:
                if inner_z == 3511:
                    wb.set_block(px - 1, 77, inner_z, "emerald_ore")

    # 2C. Monolithic FramedBlocks Concrete Ring Girders & Haunches (Y=84..85) + Steel Tie Cross-Bracing
    # Longitudinal North (Z=3510..3511) & South (Z=3521..3522) main carrying beams at Y=85 (full concrete) + Y=84 haunches!
    for bz in (3510, 3511, 3521, 3522):
        for x in range(sx0, sx1 + 1):
            wb.set_block(x, 85, bz, "stone_bricks" if bz in (3510, 3522) else "gray_wool")
    # Haunched concrete beams along Z=3510 and Z=3522 at Y=84 between piers (5.5m clear drive-through height!)
    for bz in (3510, 3522):
        for x_a, x_b in ((-4170, -4162), (-4160, -4152)):
            wb.build_monolithic_beam(axis="x", span_min=x_a, span_max=x_b, cross_coord=bz, y_beam=84, material="stone_bricks", depth=9)
    # Transverse haunched concrete girders spanning N-S at each pier bent (X=-4171, -4161, -4151) at Y=85 + Y=84 haunches!
    for px in pier_xs:
        for z in range(3512, 3521):
            wb.set_block(px, 85, z, "stone_bricks")
        wb.build_monolithic_beam(axis="z", span_min=3512, span_max=3520, cross_coord=px, y_beam=84, material="stone_bricks", depth=10)
        # Riveted steel tie-rods reinforcing high corners at Y=83 (solidly anchored to pier at Z=3511/3521 & girder at Y=84!)
        wb.put_collapsible((px, 83, 3512), "redstone_ore", "down", down_ns(16, 4))
        wb.put_collapsible((px, 83, 3520), "redstone_ore", "down", down_ns(4, 16))

    # 2D. TWO Sculpted Industrial Steel Grain Hoppers & Discharge Spouts (West X=-4166, East X=-4156, Z=3516)
    #     Taper cleanly from 7x7 (Y=85) -> 5x5 (Y=84) -> 3x3 (Y=83) -> 1x1 steel discharge nozzle (Y=82)!
    #     Provides 5.0m full headroom over Y=76 apron (hovering neatly over the ZIL-130 grain truck!).
    for hx in (-4166, -4156):
        hz = 3516
        # Y=85 upper concrete collar & hopper rim (7x7: dx=-3..3, dz=-3..3)
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                x, z = hx + dx, hz + dz
                is_rim = (abs(dx) == 3 or abs(dz) == 3)
                wb.set_block(x, 85, z, "cyan_terracotta" if is_rim else "nether_bricks")
        # Y=84 tapered hopper skirt (5x5 outer sloped steel plates + solid inner funnel)
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                x, z = hx + dx, hz + dz
                if abs(dx) == 2 and abs(dz) == 2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", (8, 8, 8, 8))
                elif dx == -2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ew(4, 16))
                elif dx == 2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ew(16, 4))
                elif dz == -2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ns(4, 16))
                elif dz == 2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ns(16, 4))
                else:
                    wb.set_block(x, 84, z, "nether_bricks")
        # Y=83 lower funnel cone (3x3 beveled steel flange)
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                x, z = hx + dx, hz + dz
                if dx == 0 and dz == 0:
                    wb.set_block(x, 83, z, "cyan_terracotta")
                elif dx == -1 and dz == 0:
                    wb.put_collapsible((x, 83, z), "cyan_terracotta", "down", down_ew(4, 16))
                elif dx == 1 and dz == 0:
                    wb.put_collapsible((x, 83, z), "cyan_terracotta", "down", down_ew(16, 4))
                elif dz == -1 and dx == 0:
                    wb.put_collapsible((x, 83, z), "cyan_terracotta", "down", down_ns(4, 16))
                elif dz == 1 and dx == 0:
                    wb.put_collapsible((x, 83, z), "cyan_terracotta", "down", down_ns(16, 4))
                else:
                    wb.put_collapsible((x, 83, z), "nether_bricks", "down", (8, 8, 8, 8))
        # Y=82 central steel grain discharge spout + iron slide-gate hatch!
        wb.put_collapsible((hx, 82, hz), "redstone_ore", "down", (10, 10, 10, 10))

    # Solid concrete underside ceiling slab at Y=86 spanning entire S07 floor (X=-4171..-4151, Z=3510..3522)
    for x in range(sx0, sx1 + 1):
        for z in range(sz0, sz1 + 1):
            on_edge = (x in (sx0, sx1) or z in (sz0, sz1))
            if on_edge:
                wb.set_block(x, LOFT_SLAB_Y, z, "magenta_wool" if (x in pier_xs or z in (sz0, sz1)) else "stone_bricks")
            else:
                # Industrial timber loft decking with concrete walkways around the two hopper mouths!
                near_hopper = any(abs(x - hx) <= 2 and abs(z - 3516) <= 2 for hx in (-4166, -4156))
                if near_hopper:
                    wb.set_block(x, LOFT_SLAB_Y, z, "smooth_stone")
                else:
                    wb.set_block(x, LOFT_SLAB_Y, z, "spruce_planks")
    # Recessed grated hopper mouths on 2nd-floor loft (safe solid industrial grates — ZERO drop-trap!)
    # Guardrails built from clean industrial FramedBlocks steel stanchions + tubular top rails (ZERO prison iron_bars!)
    for hx in (-4166, -4156):
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                if dx == 0 and dz == 0:
                    wb.set_block(hx, LOFT_SLAB_Y, 3516, "cyan_terracotta")
                    wb.set_block(hx, LOFT_Y, 3516, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
                else:
                    wb.set_block(hx + dx, LOFT_SLAB_Y, 3516 + dz, "chiseled_stone_bricks")
        # Industrial steel guardrail: grounded vertical corner posts + sleek horizontal tubular rails!
        for cx_p in (hx - 1, hx + 1):
            for cz_p in (3515, 3517):
                put_post(wb, (cx_p, LOFT_Y, cz_p), "cyan_terracotta", axis="y")
        put_post(wb, (hx, LOFT_Y, 3515), "nether_bricks", axis="x")
        put_post(wb, (hx, LOFT_Y, 3517), "nether_bricks", axis="x")
        put_post(wb, (hx - 1, LOFT_Y, 3516), "nether_bricks", axis="z")
        put_post(wb, (hx + 1, LOFT_Y, 3516), "nether_bricks", axis="z")

    # 2E. Sleek Grounded Industrial Concrete & Steel Exterior Staircase on West Gable (X=-4174..-4172, Z=3524 -> 3510)
    #     Continuous waist-high industrial railings on BOTH open sides AND full perimeter of Top Landing!
    for x in (-4174, -4173, -4172):
        for z in (3525, 3526):
            wb.set_block(x, YARD_Y, z, "smooth_stone")
    # Flight 1: 5 steps UP heading North (Z=3524..3520, Y=77..81) — solid base wall under lower flight (ZERO pinch!)
    for i in range(5):
        sz = 3524 - i
        sy = 77 + i
        for sx in (-4173, -4172):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(77, sy):
                wb.set_block(sx, fy, sz, "stone_bricks" if fy == sy - 1 else "gray_wool")
        # Full waist-high continuous sloped welded-steel parapet handrail on West outer edge (X=-4174)!
        wb.put_collapsible((-4174, sy + 1, sz), "cyan_terracotta", "up", up_ns(16, 8))
        wb.set_block(-4174, sy, sz, "cyan_terracotta")
        for fy in range(77, sy):
            wb.set_block(-4174, fy, sz, "magenta_wool" if fy == 77 else "stone_bricks")
    # Inner East edge continuous safety rail along open lower flight beside drive-through bay (X=-4171, Z=3524..3523)
    put_post(wb, (-4171, 78, 3524), "cyan_terracotta", axis="y")
    wb.set_block(-4171, 77, 3524, "stone_bricks")
    put_post(wb, (-4171, 79, 3523), "cyan_terracotta", axis="y")
    wb.set_block(-4171, 78, 3523, "stone_bricks")
    wb.set_block(-4171, 77, 3523, "magenta_wool")
    # Inner East safety handrail across open drive-through bay gap (X=-4171, Z=3520..3517, Y=82..83)
    # Anchored solidly between South pier (Z=3521) & overhead concrete girder (Y=84)!
    for sz in (3520, 3519, 3518, 3517):
        put_post(wb, (-4171, 82, sz), "nether_bricks", axis="z")
        put_post(wb, (-4171, 83, sz), "nether_bricks", axis="z")
    # Mid Landing (Z=3519..3518, solid concrete deck at Y=81, feet Y=82) on slender grounded concrete piers
    for sx in (-4174, -4172):
        for y in range(77, 81):
            wb.set_block(sx, y, 3519, "magenta_wool" if y == 77 else "gray_wool")
    for sz in (3519, 3518):
        for sx in (-4173, -4172):
            wb.set_block(sx, 81, sz, "smooth_stone")
            wb.put_collapsible((sx, 80, sz), "cyan_terracotta", "down", (8, 8, 8, 8))
        wb.set_block(-4174, 81, sz, "cyan_terracotta")
        wb.set_block(-4174, 82, sz, "cyan_terracotta")
    put_post(wb, (-4174, 83, 3519), "nether_bricks", axis="z")
    put_post(wb, (-4174, 83, 3518), "nether_bricks", axis="z")
    # Flight 2: 5 steps UP heading North (Z=3517..3513, Y=82..86) — sleek open steel-stringer underside!
    for i in range(5):
        sz = 3517 - i
        sy = 82 + i
        for sx in (-4173, -4172):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            wb.set_block(sx, sy - 1, sz, "stone_bricks")
            wb.put_collapsible((sx, sy - 2, sz), "nether_bricks", "down", down_ns(0, 16))
        # Continuous waist-high sloped outer parapet + top steel rail (X=-4174)!
        wb.put_collapsible((-4174, sy + 1, sz), "cyan_terracotta", "up", up_ns(16, 8))
        wb.set_block(-4174, sy, sz, "cyan_terracotta")
        wb.put_collapsible((-4174, sy - 1, sz), "nether_bricks", "down", down_ns(0, 16))
    # Grounded concrete support piers under Top Catwalk Landing (X=-4174 & -4172 at Z=3510, Y=77..85)
    for sx in (-4174, -4172):
        for y in range(77, 86):
            wb.set_block(sx, y, 3510, "magenta_wool" if y == 77 else "gray_wool")
    # Top Catwalk Landing (X=-4173..-4172, Z=3512..3510, solid slab at Y=86, feet Y=87)
    # Full waist-high industrial parapet + tubular top rail on West (X=-4174) & North (Z=3510) open edges!
    for sz in (3512, 3511, 3510):
        for sx in (-4173, -4172):
            wb.set_block(sx, LOFT_SLAB_Y, sz, "smooth_stone")
            wb.put_collapsible((sx, LOFT_SLAB_Y - 1, sz), "cyan_terracotta", "down", (8, 8, 8, 8))
        wb.set_block(-4174, LOFT_SLAB_Y, sz, "cyan_terracotta")
        wb.set_block(-4174, LOFT_Y, sz, "cyan_terracotta")
        put_post(wb, (-4174, LOFT_Y + 1, sz), "nether_bricks", axis="y" if sz in (3510, 3512) else "z")
    # North tubular steel guardrail across Top Landing edge (Z=3510, Y=87..88 — ZERO iron_bars, ZERO fall hazard!)
    put_post(wb, (-4173, LOFT_Y, 3510), "cyan_terracotta", axis="y")
    put_post(wb, (-4172, LOFT_Y, 3510), "cyan_terracotta", axis="y")
    put_post(wb, (-4173, LOFT_Y + 1, 3510), "nether_bricks", axis="x")
    put_post(wb, (-4172, LOFT_Y + 1, 3510), "nether_bricks", axis="x")
    # Small cantilevered corrugated metal rain canopy over S07 Loft doorway at Y=90 (X=-4173..-4172, Z=3511..3512)
    for sz in (3511, 3512):
        wb.put_collapsible((-4172, 90, sz), "nether_bricks", "up", up_ew(6, 12))
        wb.put_collapsible((-4173, 90, sz), "nether_bricks", "up", up_ew(2, 6))

    # 2F. S07 Upper Silo/Loft Walls (X=-4171..-4151, Z=3510..3522, Y=87..92)
    #     Articulated precast concrete pilasters + corrugated steel ribs + weathered plaster + ribbon windows!
    loft_pilaster_xs = {-4171, -4166, -4161, -4156, -4151}
    for x in range(sx0, sx1 + 1):
        for z in range(sz0, sz1 + 1):
            on_x = x in (sx0, sx1)
            on_z = z in (sz0, sz1)
            if not (on_x or on_z):
                continue
            is_pil = (on_z and x in loft_pilaster_xs) or (on_x and z in (3510, 3514, 3518, 3522))
            for y in range(LOFT_Y, 93):
                # Skip east shared wall X=-4151 (open connection to East Barn upper loft at X=-4150)
                if x == sx1 and sz0 < z < sz1:
                    continue
                if y == 92:
                    wb.set_block(x, y, z, "stone_bricks")
                elif is_pil:
                    wb.set_block(x, y, z, "gray_wool" if y % 2 == 1 else "stone_bricks")
                elif y == LOFT_Y:
                    wb.set_block(x, y, z, "cyan_concrete" if on_z else "stone_bricks")
                elif y == 91:
                    wb.set_block(x, y, z, "cyan_concrete")
                else:
                    wb.set_block(x, y, z, weathered_plaster(x, y, z, salt=421))

    # Cut S07 Loft West Entry Doorway (X=-4171, Z=3511..3512, Y=87..89) — wide 2x3m framed portal!
    wb.cut_through_portal(
        wall_axis="x", wall_coord=sx0, thickness=1, span_min=3511, span_max=3512,
        y_floor=LOFT_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False,
    )
    wb.set_block(sx0, LOFT_SLAB_Y, 3511, "chiseled_stone_bricks")
    wb.set_block(sx0, LOFT_SLAB_Y, 3512, "chiseled_stone_bricks")

    # High industrial ribbon windows along North (Z=3510) & South (Z=3522) silo facades + West gable (X=-4171)
    for wz in (sz0, sz1):
        for wx0, wx1 in ((-4169, -4167), (-4164, -4162), (-4159, -4157), (-4154, -4152)):
            for x in range(wx0, wx1 + 1):
                wb.set_block(x, 89, wz, "stone_bricks")
                put_glass_pane(wb, x, 90, wz, "x")
                put_glass_pane(wb, x, 91, wz, "x")
    # West gable factory windows (X=-4171, Z=3515..3517, Y=89..91)
    for z in (3515, 3516, 3517):
        wb.set_block(sx0, 88, z, "stone_bricks")
        put_glass_pane(wb, sx0, 89, z, "z")
        put_glass_pane(wb, sx0, 90, z, "z")
        wb.set_block(sx0, 91, z, "stone_bricks")

    # Fill West Gable Triangle solidly (X=-4171, Z=3511..3521, Y=93..98) + high louver vent!
    for z in range(3511, 3522):
        dist = abs(z - 3516)
        y_top = 98 - dist
        for y in range(93, y_top):
            wb.set_block(sx0, y, z, "cyan_concrete" if y == y_top - 1 else weathered_plaster(sx0, y, z, salt=433))
    wb.set_block(sx0, 95, 3516, "dropper", facing="west", triggered="false")
    wb.set_block(sx0, 94, 3516, "dropper", facing="west", triggered="false")

    # Also fill the step-down East Gable Triangle of S07 above East Barn's lower roof (X=-4151, Y=93..98)!
    for z in range(3511, 3522):
        dist = abs(z - 3516)
        y_top = 98 - dist
        for y in range(92, y_top):
            wb.set_block(sx1, y, z, "cyan_concrete" if y >= 94 else "stone_bricks")
    wb.set_block(sx1, 95, 3516, "dropper", facing="east", triggered="false")

    # 2G. Thin Continuous 45-deg FramedBlocks Pitched Metal Roof (X=-4172..-4150, Z=3509..3523, Y=92..98)
    #     with ONE controlled atmospheric roof skylight breach (X=-4165..-4163, Z=3518..3520) exposing
    #     anchored steel roof purlins (ZERO dangling stubs!).
    def in_s07_breach(x: int, z: int) -> bool:
        return (-4165 <= x <= -4163) and (3518 <= z <= 3520)

    for x in range(sx0 - 1, sx1 + 1):
        # North slope Z=3509..3515 (rising from Y=92 at eave Z=3509 up to Y=98 at Z=3515)
        for dz in range(7):
            z = 3509 + dz
            yr = 92 + dz
            mat = roof_metal(x, z)
            if dz == 0:
                wb.put_collapsible((x, yr, z), mat, "up", up_ns(2, 16))
            else:
                wb.put_collapsible((x, yr, z), mat, "up", up_ns(0, 16))
                # Seamless underside soffit directly below top slope (strictly inside walls!)
                if sx0 <= x <= sx1 and dz >= 2:
                    wb.put_collapsible((x, yr - 1, z), "nether_bricks", "down", down_ns(16, 0))
        # Ridge cap at Z=3516 (Y=98 solid cap + Y=99 thin metal ridge flashing!)
        wb.set_block(x, 98, 3516, "nether_bricks")
        wb.put_collapsible((x, 99, 3516), "cyan_terracotta", "up", (4, 4, 4, 4))
        # South slope Z=3523..3517 (rising from Y=92 at eave Z=3523 up to Y=98 at Z=3517)
        for dz in range(7):
            z = 3523 - dz
            yr = 92 + dz
            if in_s07_breach(x, z):
                # Continuous horizontal steel roof purlin spanning X=-4166..-4162 at Z=3519 (anchored at BOTH ends!)
                if z == 3519:
                    put_post(wb, (x, yr, z), "nether_bricks", axis="x")
                continue
            mat = roof_metal(x, z)
            if dz == 0:
                wb.put_collapsible((x, yr, z), mat, "up", up_ns(16, 2))
            else:
                wb.put_collapsible((x, yr, z), mat, "up", up_ns(16, 0))
                if sx0 <= x <= sx1 and dz >= 2 and not in_s07_breach(x, z + 1):
                    wb.put_collapsible((x, yr - 1, z), "nether_bricks", "down", down_ns(0, 16))

    # 2H. S07 Interior Overhead Transverse Roof Trusses (Y=92 beams + King-Post vertical struts up to Y=97 ridge!)
    #     PLUS Overhead Steel Grain Auger Conveyor Duct feeding both hoppers from East Barn Cupola!
    for bx in (-4166, -4161, -4156):
        wb.build_monolithic_beam(axis="z", span_min=3511, span_max=3521, cross_coord=bx, y_beam=92, material="stone_bricks", depth=10)
        for lz in (3515, 3516, 3517):
            wb.set_block(bx, 92, lz, "stone_bricks")
        # Vertical king-post steel roof truss struts anchored solidly to beam (Y=92) and ridge (Y=98)!
        for ky in range(93, 98):
            put_post(wb, (bx, ky, 3516), "nether_bricks", axis="y")
        for kz in (3513, 3519):
            for ky in range(93, 95):
                if not in_s07_breach(bx, kz):
                    put_post(wb, (bx, ky, kz), "nether_bricks", axis="y")
    # Longitudinal center lighting busway spine at Z=3515, Y=92 (X=-4169..-4151) DIRECTLY beside all 3 Z=3516 lamps!
    # Plus feeder bridge at X=-4166 (Z=3511..3515) on Y=92 for unbroken 100%-connected overhead cable trunk!
    for x in range(-4169, -4150):
        wb.set_block(x, 92, 3515, "stone_bricks")
    for z in range(3511, 3516):
        wb.set_block(-4166, 92, z, "stone_bricks")
    # Solid Y=85 ceiling cable backing at X=-4152 (Z=3511..3521), center-pier bypass pads (-4162/-4160, 85, 3512..3513 & 3519..3520) & lamp pads
    for z in range(3511, 3522):
        wb.set_block(-4152, 85, z, "stone_bricks")
    for lx in (-4166, -4156):
        wb.set_block(lx, 85, 3512, "stone_bricks")
        wb.set_block(lx, 85, 3520, "stone_bricks")
    for px_b in (-4162, -4160):
        for pz_b in (3512, 3513, 3519, 3520):
            wb.set_block(px_b, 85, pz_b, "stone_bricks")
    # Overhead Steel Grain Auger Conveyor Gallery Duct at Y=93, Z=3516 (X=-4166..-4151) feeding the 2 silo hoppers!
    for x in range(-4166, -4150):
        wb.set_block(x, 93, 3516, "cyan_terracotta" if x % 3 != 0 else "redstone_ore")

    # Embedded Soviet industrial gauge & hopper valve panels on North interior wall (Z=3510, Y=88)
    wb.set_block(-4164, 88, sz0, "white_glazed_terracotta", facing="south")
    wb.set_block(-4163, 88, sz0, "orange_glazed_terracotta", facing="south")
    wb.set_block(-4158, 88, sz0, "light_gray_glazed_terracotta", facing="south")


# ---------------------------------------------------------------------------
# PHASE 3: East Barn — Grain-Sack Storage, North Receiving Lean-To, South
#          Weigh-Station & Upper Headhouse (X=-4150..-4136, Z=3506..3526)
# ---------------------------------------------------------------------------

def build_east_barn(wb: StudioWorkbench):
    """Articulated Soviet brick/concrete storage barn with symmetric North Grain-Receiving Wing
    (Z=3506..3509, seamlessly aligned to existing X=-4135 east wall!) & South Weigh-Station Wing
    (Z=3523..3526), wide 5x4m West yard gates, interior grounded staircase to 2F, bucket elevator
    shaft ("нория") into the Cupola, and thin continuous FramedBlocks roofs.
    """
    bx0, bx1 = -4150, -4136
    bz_n_wing = 3506  # North outer wall of North Receiving Lean-To (matches X=-4135, Z=3506..3526!)
    bz_n = 3510       # North edge of tall main headhouse
    bz_mid = 3522     # South edge of tall main headhouse
    bz_s = 3526       # South outer wall of South Weigh-Station Lean-To

    # 3A. Ground-floor concrete slab (Y=76) spanning full barn Z=3506..3526
    for x in range(bx0, bx1 + 1):
        for z in range(bz_n_wing, bz_s + 1):
            in_gate_path = (3514 <= z <= 3518 and x <= -4141) or (z in (3507, 3508) and x <= -4145)
            if in_gate_path and fbm(x * 0.2, z * 0.2, 501) > 0.52:
                wb.set_block(x, YARD_Y, z, "andesite")
            else:
                wb.set_block(x, YARD_Y, z, weathered_concrete(x, z, salt=503))

    # 3B. Exterior Walls (West X=-4150, North Z=3506, South Z=3526, plus East interior lining X=-4136)
    pil_xs = {-4150, -4145, -4140, -4136}
    pil_zs = {3506, 3510, 3513, 3519, 3522, 3526}

    # Lower story walls (Y=77..85)
    for x in range(bx0, bx1 + 1):
        for z in range(bz_n_wing, bz_s + 1):
            on_w = (x == bx0)
            on_e = (x == bx1)
            on_n = (z == bz_n_wing)
            on_s = (z == bz_s)
            if not (on_w or on_e or on_n or on_s):
                continue
            is_pil = (on_w and z in pil_zs) or (on_e and z in pil_zs) or ((on_n or on_s) and x in pil_xs)
            if z < bz_n:
                max_y = 85 - (bz_n - z)   # Z=3509->84, 3508->83, 3507->82, 3506->81 (matches X=-4135!)
            elif z > bz_mid:
                max_y = 85 - (z - bz_mid) # Z=3523->84, 3524->83, 3525->82, 3526->81
            else:
                max_y = 85
            for y in range(FLOOR_Y, max_y + 1):
                if on_e:
                    # TRUE finished Soviet weathered brick & precast concrete EAST FACADE at X=-4136!
                    if y == FLOOR_Y:
                        wb.set_block(x, y, z, "magenta_wool" if is_pil else "andesite")
                    elif is_pil:
                        wb.set_block(x, y, z, "gray_wool" if y % 2 == 1 else "stone_bricks")
                    elif y == 81:
                        wb.set_block(x, y, z, "dark_oak_planks")
                    elif y == 85 and bz_n <= z <= bz_mid:
                        wb.set_block(x, y, z, "stone_bricks")
                    else:
                        wb.set_block(x, y, z, weathered_brick(x, y, z, salt=511))
                    continue

                if y == FLOOR_Y:
                    wb.set_block(x, y, z, "magenta_wool" if is_pil else "andesite")
                elif is_pil:
                    wb.set_block(x, y, z, "gray_wool" if y % 2 == 1 else "stone_bricks")
                elif y == 81 and (on_w or on_n or on_s):
                    wb.set_block(x, y, z, "dark_oak_planks")
                elif y == 85 and bz_n <= z <= bz_mid:
                    wb.set_block(x, y, z, "stone_bricks")
                else:
                    wb.set_block(x, y, z, weathered_brick(x, y, z, salt=515))

    # 3C. REAL Wide Yard Doorways & Gates on West Facade (X=-4150) + South Yard Exit (Z=3526)!
    # 1) Main Wide Double Barn Loading Gate (X=-4150, Z=3514..3518, Y=77..80 — 5m wide x 4m tall!)
    wb.cut_through_portal(
        wall_axis="x", wall_coord=bx0, thickness=1, span_min=3514, span_max=3518,
        y_floor=FLOOR_Y, height=4, frame_mat="cyan_terracotta", arch_chamfer=True,
    )
    for jz in (3513, 3519):
        for y in (77, 78):
            wb.set_block(bx0, y, jz, "emerald_ore")
    for z in range(3513, 3520):
        wb.put_collapsible((bx0 - 1, 81, z), "nether_bricks", "up", up_ew(4, 12))

    # 2) North-West Grain Receiving Door (X=-4150, Z=3507..3508, Y=77..79 — 2m x 3m opening right onto North Apron!)
    wb.cut_through_portal(
        wall_axis="x", wall_coord=bx0, thickness=1, span_min=3507, span_max=3508,
        y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False,
    )
    for z in (3507, 3508):
        wb.put_collapsible((bx0 - 1, 80, z), "nether_bricks", "up", up_ew(4, 12))

    # 3) Warm Glazed Weigh-Station Observation Window on West South-Wing Wall (X=-4150, Z=3523..3524, Y=79)
    wb.set_block(bx0, 78, 3523, "stone_bricks")
    wb.set_block(bx0, 78, 3524, "stone_bricks")
    put_glass_pane(wb, bx0, 79, 3523, "z")
    put_glass_pane(wb, bx0, 79, 3524, "z")

    # 4) South Yard Service Exit Door (Z=3526, X=-4144..-4143, Y=77..79 — 2m x 3m!)
    wb.cut_through_portal(
        wall_axis="z", wall_coord=bz_s, thickness=1, span_min=-4144, span_max=-4143,
        y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False,
    )
    for x in (-4145, -4144, -4143, -4142):
        wb.put_collapsible((x, 80, bz_s + 1), "nether_bricks", "up", up_ns(12, 4))

    # Industrial glazed barn windows (North lean-to Z=3506, South lean-to Z=3526 & NEW finished East Facade X=-4136!)
    for wx0, wx1 in ((-4148, -4146), (-4143, -4141), (-4139, -4137)):
        for x in range(wx0, wx1 + 1):
            wb.set_block(x, 78, bz_n_wing, "stone_bricks")
            put_glass_pane(wb, x, 79, bz_n_wing, "x")
            put_glass_pane(wb, x, 80, bz_n_wing, "x")
    for wx0, wx1 in ((-4148, -4146), (-4141, -4138)):
        for x in range(wx0, wx1 + 1):
            wb.set_block(x, 78, bz_s, "stone_bricks")
            put_glass_pane(wb, x, 79, bz_s, "x")
            put_glass_pane(wb, x, 80, bz_s, "x")
    # East Facade (X=-4136) factory glazing bays (clean grass turf at X=-4135..34 meets X=-4136 stone foundation; NEVER Z<=3505!)
    for wz0, wz1 in ((3507, 3508), (3511, 3512), (3520, 3521), (3524, 3525)):
        for z in range(wz0, wz1 + 1):
            wb.set_block(bx1, 78, z, "stone_bricks")
            put_glass_pane(wb, bx1, 79, z, "z")
            put_glass_pane(wb, bx1, 80, z, "z")

    # Open reinforced concrete colonnades on BOTH North (Z=3510) & South (Z=3522) sides of main barn hall!
    # North colonnade Z=3510 leaves wide walkthroughs at X=-4149..-4147 & X=-4139..-4137 (behind solid stair wall at X=-4148..-4140!)
    for x in range(bx0 + 1, bx1):
        wb.set_block(x, 85, bz_n, "stone_bricks")
        wb.set_block(x, 85, bz_mid, "stone_bricks")
        if x in (-4146, -4140):
            for y in range(FLOOR_Y, 85):
                mat_c = "magenta_wool" if y == FLOOR_Y else ("gray_wool" if y % 2 == 1 else "stone_bricks")
                wb.set_block(x, y, bz_n, mat_c)
                wb.set_block(x, y, bz_mid, mat_c)
        else:
            wb.put_collapsible((x, 84, bz_n), "stone_bricks", "down", (8, 8, 8, 8))
            wb.put_collapsible((x, 84, bz_mid), "stone_bricks", "down", (8, 8, 8, 8))

    # Solid ceiling decks at Y=81 for BOTH North Receiving Wing (Z=3507..3509) & South Weigh-Station Wing (Z=3523..3525)!
    for x in range(bx0 + 1, bx1):
        for z in (3507, 3508, 3509, 3523, 3524, 3525):
            wb.set_block(x, 81, z, "spruce_planks")

    # 3D. 2nd-Floor Headhouse Slab (Y=86, X=-4150..-4136, Z=3510..3522) + Interior Grounded Staircase!
    for x in range(bx0, bx1 + 1):
        for z in range(bz_n, bz_mid + 1):
            if x in (bx0, bx1) or z in (bz_n, bz_mid):
                wb.set_block(x, LOFT_SLAB_Y, z, "stone_bricks")
            else:
                wb.set_block(x, LOFT_SLAB_Y, z, "spruce_planks")
    # Flush structural concrete ceiling ribs embedded cleanly inside Y=86 slab (leaves Y=85 ceiling plane 100% continuous for cables!)
    for x in range(-4149, -4136):
        wb.set_block(x, LOFT_SLAB_Y, 3513, "stone_bricks")
    for bx in (-4145, -4140):
        for z in range(3513, 3522):
            wb.set_block(bx, LOFT_SLAB_Y, z, "stone_bricks")

    # Interior Grounded Industrial Staircase flush against North wall inside East Barn (Z=3511..3512, X=-4139..-4148!)
    # Clear stairwell cutout in Y=86 slab for X=-4148..-4139, Z=3511..3512 (guarantees >=4m headroom!)
    for x in range(-4148, -4138):
        for z in (3511, 3512):
            wb.put((x, LOFT_SLAB_Y, z), state("air"))
    # Build 10 walkable concrete steps (X=-4139 Y=77 -> X=-4148 Y=86), solidly grounded to floor!
    for i in range(10):
        sx = -4139 - i
        sy = 77 + i
        for sz in (3511, 3512):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
            # Solid structural masonry wall backing all under-stair space (eliminates dark dead pockets & pinch!)
            for fy in range(77, sy):
                wb.set_block(sx, fy, sz, "stone_bricks" if (sx % 2 == 0 or fy == sy - 1) else "andesite")
    # Top stair landing at X=-4149, Z=3511..3512 (Y=86 slab, feet Y=87) + sleek FramedBlocks stairwell guardrail (ZERO iron_bars!)
    wb.set_block(-4149, LOFT_SLAB_Y, 3511, "smooth_stone")
    wb.set_block(-4149, LOFT_SLAB_Y, 3512, "smooth_stone")
    for x in (-4148, -4143, -4138):
        put_post(wb, (x, LOFT_Y, 3513), "cyan_terracotta", axis="y")
    for x in range(-4147, -4138):
        if x != -4143:
            put_post(wb, (x, LOFT_Y, 3513), "nether_bricks", axis="x")
    put_post(wb, (-4138, LOFT_Y, 3511), "cyan_terracotta", axis="y")
    put_post(wb, (-4138, LOFT_Y, 3512), "nether_bricks", axis="z")

    # 3E. East Barn Upper Headhouse Walls (Y=87..89, Z=3510..3522) & Portal to S07 2nd-Floor Loft!
    for x in range(bx0, bx1 + 1):
        for z in range(bz_n, bz_mid + 1):
            if not (x in (bx0, bx1) or z in (bz_n, bz_mid)):
                continue
            for y in range(LOFT_Y, 90):
                if x == bx0:
                    # Shared partition between S07 2F Loft & East Barn 2F
                    wb.set_block(x, y, z, "gray_wool" if z in (3510, 3514, 3518, 3522) else weathered_plaster(x, y, z, salt=531))
                elif x == bx1:
                    wb.set_block(x, y, z, "gray_wool" if z in (3510, 3514, 3518, 3522) else weathered_plaster(x, y, z, salt=532))
                else:
                    is_p = x in pil_xs
                    wb.set_block(x, y, z, "gray_wool" if is_p else weathered_plaster(x, y, z, salt=533))
    # Fill East Gable Triangle solidly at X=-4136 AND shared partition gable at X=-4150 (Z=3511..3521, Y=90..yr-1 — 100% airtight!)
    for z in range(3511, 3522):
        dist = abs(z - 3516)
        y_top = min(95, 96 - dist)
        for y in range(90, y_top):
            wb.set_block(bx1, y, z, "cyan_concrete" if y == y_top - 1 else weathered_plaster(bx1, y, z, salt=537))
            wb.set_block(bx0, y, z, "stone_bricks" if (y == 90 or y == y_top - 1) else weathered_plaster(bx0, y, z, salt=538))
    wb.set_block(bx1, 92, 3516, "dropper", facing="east", triggered="false")
    # Cut wide 3x3m interior archway connecting East Barn 2F <-> S07 2F Loft at X=-4150, Z=3515..3517!
    wb.cut_through_portal(
        wall_axis="x", wall_coord=bx0, thickness=1, span_min=3515, span_max=3517,
        y_floor=LOFT_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False,
    )
    # Upper headhouse clerestory windows on North (Z=3510), South (Z=3522) & East Gable (X=-4136)
    for wz in (bz_n, bz_mid):
        for x in (-4148, -4147, -4143, -4142, -4138, -4137):
            put_glass_pane(wb, x, 88, wz, "x")
    for z in (3512, 3513, 3519, 3520):
        put_glass_pane(wb, bx1, 88, z, "z")

    # 3F. Thin Continuous FramedBlocks Pitched Roofs + Clean 1-block East Bargeboard Eave at X=-4135!
    # Main Headhouse Roof: X=-4150..-4135 (X=-4135 is clean exterior eave overhang, Z=3510..3522 -> NEVER touches Z<=3505!)
    for x in range(bx0, bx1 + 2):
        for dz in range(6):
            zn = 3510 + dz
            zs = 3522 - dz
            yr = 90 + dz
            wb.put_collapsible((x, yr, zn), roof_metal(x, zn), "up", up_ns(2 if dz == 0 else 0, 16))
            if dz >= 1 and bx0 < x < bx1:
                wb.put_collapsible((x, yr - 1, zn), "nether_bricks", "down", down_ns(16, 0))
            wb.put_collapsible((x, yr, zs), roof_metal(x, zs), "up", up_ns(16, 2 if dz == 0 else 0))
            if dz >= 1 and bx0 < x < bx1:
                wb.put_collapsible((x, yr - 1, zs), "nether_bricks", "down", down_ns(0, 16))
        wb.set_block(x, 95, 3516, "nether_bricks")
        if x < -4140 or x == bx1 + 1:
            wb.put_collapsible((x, 96, 3516), "cyan_terracotta", "up", (4, 4, 4, 4))
    # East Barn 2F interior overhead lighting beams + King-Post struts + 2-wide solid spine Z=3515..3516 (for unbroken cable!)
    for bx in (-4146, -4141):
        for z in range(3512, 3521):
            wb.set_block(bx, 91, z, "stone_bricks")
        for ky in range(92, 95):
            put_post(wb, (bx, ky, 3516), "nether_bricks", axis="y")
    for x in range(-4150, -4136):
        wb.set_block(x, 91, 3515, "stone_bricks")
        wb.set_block(x, 91, 3516, "stone_bricks")

    # Iconic Vertical Steel Bucket-Elevator Shaft ("Нория") rising from East Barn 1F straight into the Cupola!
    for y in range(FLOOR_Y, 96):
        wb.set_block(-4137, y, 3515, "redstone_ore" if y % 3 == 0 else "cyan_terracotta")
        wb.set_block(-4137, y, 3516, "nether_bricks" if y % 2 == 0 else "cyan_terracotta")
    for x in range(-4150, -4137):
        wb.set_block(x, 92, 3516, "cyan_terracotta" if x % 3 != 0 else "redstone_ore")

    # Symmetric North Grain-Receiving Lean-To Roof (X=-4150..-4135, Z=3506..3509; north eave at Z=3505 ONLY inside X=-4150..-4136!)
    for x in range(bx0, bx1 + 2):
        for i, z in enumerate((3509, 3508, 3507, 3506)):
            yr = 85 - i
            wb.put_collapsible((x, yr, z), roof_metal(x, z), "up", up_ns(2 if i == 3 else 0, 16))
            if i < 3 and x <= bx1:
                wb.put_collapsible((x, yr - 1, z), "nether_bricks", "down", down_ns(16, 0))
        if x <= bx1:
            wb.put_collapsible((x, 81, 3505), roof_metal(x, 3505), "up", up_ns(2, 14))

    # South Weigh-Station Lean-To Roof (X=-4150..-4135, Z=3523..3527, clean east eave at X=-4135!)
    for x in range(bx0, bx1 + 2):
        for i, z in enumerate((3523, 3524, 3525, 3526)):
            yr = 85 - i
            wb.put_collapsible((x, yr, z), roof_metal(x, z), "up", up_ns(16, 2 if i == 3 else 0))
            if i < 3 and x <= bx1:
                wb.put_collapsible((x, yr - 1, z), "nether_bricks", "down", down_ns(0, 16))
        wb.put_collapsible((x, 81, 3527), roof_metal(x, 3527), "up", up_ns(14, 2))

    # 3G. Iconic Grain Conveyor Cupola / Headhouse Penthouse (X=-4140..-4136, Z=3514..3518, Y=95..100)
    #     Uses crisp steel louver posts (ZERO iron_bars!) + clean east eave at X=-4135!
    cx0, cx1, cz0, cz1 = -4140, -4136, 3514, 3518
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            on_edge = (x in (cx0, cx1) or z in (cz0, cz1))
            if on_edge:
                for y in range(95, 99):
                    is_corner = x in (cx0, cx1) and z in (cz0, cz1)
                    if is_corner:
                        wb.set_block(x, y, z, "gray_wool")
                    elif y in (96, 97) and not is_corner:
                        put_glass_pane(wb, x, y, z, "z" if x in (cx0, cx1) else "x")
                    else:
                        wb.set_block(x, y, z, "cyan_concrete")
    for x in range(cx0, cx1 + 2):
        wb.put_collapsible((x, 99, 3514), "nether_bricks", "up", up_ns(2, 14))
        wb.put_collapsible((x, 99, 3515), "nether_bricks", "up", up_ns(14, 16))
        wb.set_block(x, 99, 3516, "nether_bricks")
        wb.put_collapsible((x, 100, 3516), "cyan_terracotta", "up", (6, 6, 6, 6))
        wb.put_collapsible((x, 99, 3517), "nether_bricks", "up", up_ns(16, 14))
        wb.put_collapsible((x, 99, 3518), "nether_bricks", "up", up_ns(14, 2))


# ---------------------------------------------------------------------------
# PHASE 4: S13 Brick Mill & Unobstructed Gallery Annex
#          (X=-4197..-4166, Z=3532..3563, Y=76..88)
# ---------------------------------------------------------------------------

def build_s13_brick_mill_gallery(wb: StudioWorkbench):
    """Strip ALL emerald_blocks and 5 choking middle pillars; rebuild S13 with perimeter
    pilasters, overhead monolithic FramedBlocks transverse trusses, concrete/timber floors,
    crisp thin pitched roofs, and unobstructed 3m gallery walkways.
    """
    # Footprints:
    #   West Mill Hall:  X=-4197..-4186, Z=3532..3550 (interior X=-4196..-4187, Z=3533..3549)
    #   South Gallery:   X=-4192..-4166, Z=3550..3558 (interior X=-4191..-4167, Z=3551..3557)
    #   South Alcove:    X=-4183..-4178, Z=3558..3563 (interior X=-4182..-4179, Z=3559..3562)

    # 4A. Solid Worn Concrete & Dry Timber Floors (Y=76) — replaces dirt/grass floor!
    for x in range(-4197, -4185):
        for z in range(3532, 3551):
            wb.set_block(x, YARD_Y, z, weathered_concrete(x, z, salt=601, oily=(x <= -4193)))
    for x in range(-4192, -4165):
        for z in range(3550, 3559):
            if x >= -4175 and 3551 <= z <= 3557:
                wb.set_block(x, YARD_Y, z, "spruce_planks")
            else:
                wb.set_block(x, YARD_Y, z, weathered_concrete(x, z, salt=607))
    for x in range(-4183, -4177):
        for z in range(3558, 3564):
            wb.set_block(x, YARD_Y, z, "dark_oak_planks" if (3559 <= z <= 3562 and -4182 <= x <= -4179) else "stone_bricks")

    # 4B. West Mill Hall Exterior Brick Walls + Perimeter Precast Concrete Pilasters (Y=77..81)
    wx0, wx1, wz0, wz1 = -4197, -4186, 3532, 3550
    w_pil_zs = {3532, 3536, 3541, 3546, 3550}
    w_pil_xs = {-4197, -4192, -4186}
    for x in range(wx0, wx1 + 1):
        for z in range(wz0, wz1 + 1):
            on_x = x in (wx0, wx1)
            on_z = z in (wz0, wz1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in w_pil_zs) or (on_z and x in w_pil_xs)
            for y in range(FLOOR_Y, 82):
                if y == FLOOR_Y:
                    wb.set_block(x, y, z, "magenta_wool" if is_pil else "andesite")
                elif y == 81:
                    wb.set_block(x, y, z, "stone_bricks")
                elif is_pil:
                    wb.set_block(x, y, z, "gray_wool" if y % 2 == 1 else "stone_bricks")
                else:
                    wb.set_block(x, y, z, weathered_brick(x, y, z, salt=611))

    # Battered concrete plinth on West & North exterior of West Mill
    for z in range(wz0, wz1 + 1):
        wb.put_collapsible((wx0 - 1, FLOOR_Y, z), "stone_bricks", "up", up_ew(2, 12))
    for x in range(wx0, wx1 + 1):
        wb.put_collapsible((x, FLOOR_Y, wz0 - 1), "stone_bricks", "up", up_ns(2, 12))

    # West Mill Industrial Windows (East courtyard wall & West wall & North gable)
    for z in (3534, 3535, 3543, 3544, 3547, 3548):
        wb.set_block(wx1, 78, z, "stone_bricks")
        put_glass_pane(wb, wx1, 79, z, "z")
        put_glass_pane(wb, wx1, 80, z, "z")
        wb.set_block(wx0, 78, z, "stone_bricks")
        put_glass_pane(wb, wx0, 79, z, "z")
        put_glass_pane(wb, wx0, 80, z, "z")
    for x in (-4195, -4194, -4190, -4189):
        wb.set_block(x, 78, wz0, "stone_bricks")
        put_glass_pane(wb, x, 79, wz0, "x")
        put_glass_pane(wb, x, 80, wz0, "x")

    # West Mill Wide East Yard Loading Portal (X=-4186, Z=3538..3540, Y=77..79 — 3m x 3m!)
    wb.cut_through_portal(
        wall_axis="x", wall_coord=wx1, thickness=1, span_min=3538, span_max=3540,
        y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True,
    )
    for z in range(3537, 3542):
        wb.put_collapsible((wx1 + 1, 80, z), "nether_bricks", "up", up_ew(12, 4))

    # 4C. South Gallery Exterior Brick Walls + Perimeter Pilasters (X=-4192..-4166, Z=3550..3558, Y=77..81)
    #     ZERO middle pillars inside Z=3551..3557!
    gx0, gx1, gz0, gz1 = -4192, -4166, 3550, 3558
    g_pil_xs = {-4192, -4186, -4180, -4174, -4166}
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            on_x = x in (gx0, gx1)
            on_z = z in (gz0, gz1)
            if not (on_x or on_z):
                continue
            # Preserve West Mill shared corner cleanly
            if z == gz0 and x <= -4186:
                continue
            is_pil = (on_z and x in g_pil_xs) or (on_x and z in (gz0, gz1))
            for y in range(FLOOR_Y, 82):
                if y == FLOOR_Y:
                    wb.set_block(x, y, z, "magenta_wool" if is_pil else "andesite")
                elif y == 81:
                    wb.set_block(x, y, z, "stone_bricks")
                elif is_pil:
                    wb.set_block(x, y, z, "gray_wool" if y % 2 == 1 else "stone_bricks")
                else:
                    wb.set_block(x, y, z, weathered_brick(x, y, z, salt=617))

    # South Gallery Industrial Windows (North yard side Z=3550 & South side Z=3558)
    for wx0_i, wx1_i in ((-4184, -4182), (-4172, -4170)):
        for x in range(wx0_i, wx1_i + 1):
            wb.set_block(x, 78, gz0, "stone_bricks")
            put_glass_pane(wb, x, 79, gz0, "x")
            put_glass_pane(wb, x, 80, gz0, "x")
    for wx0_i, wx1_i in ((-4190, -4188), (-4176, -4174), (-4170, -4168)):
        for x in range(wx0_i, wx1_i + 1):
            wb.set_block(x, 78, gz1, "stone_bricks")
            put_glass_pane(wb, x, 79, gz1, "x")
            put_glass_pane(wb, x, 80, gz1, "x")

    # 3 Wide Unobstructed Portals for South Gallery:
    # 1) Interior Archway from West Mill -> South Gallery (Z=3550, X=-4190..-4188, Y=77..79)
    wb.cut_through_portal(
        wall_axis="z", wall_coord=gz0, thickness=1, span_min=-4190, span_max=-4188,
        y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=True,
    )
    # 2) North Courtyard Portal into South Gallery (Z=3550, X=-4178..-4176, Y=77..79)
    wb.cut_through_portal(
        wall_axis="z", wall_coord=gz0, thickness=1, span_min=-4178, span_max=-4176,
        y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True,
    )
    for x in range(-4179, -4175):
        wb.put_collapsible((x, 80, gz0 - 1), "nether_bricks", "up", up_ns(4, 12))
    # 3) East Loading Portal on South Gallery gable (X=-4166, Z=3553..3555, Y=77..79)
    wb.cut_through_portal(
        wall_axis="x", wall_coord=gx1, thickness=1, span_min=3553, span_max=3555,
        y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True,
    )
    for z in range(3552, 3557):
        wb.put_collapsible((gx1 + 1, 80, z), "nether_bricks", "up", up_ew(12, 4))

    # 4D. South Foreman Alcove (X=-4183..-4178, Z=3558..3563, Y=77..80)
    ax0, ax1, az0, az1 = -4183, -4178, 3558, 3563
    for x in range(ax0, ax1 + 1):
        for z in range(az0 + 1, az1 + 1):
            if x in (ax0, ax1) or z == az1:
                for y in range(FLOOR_Y, 81):
                    wb.set_block(x, y, z, "andesite" if y == FLOOR_Y else weathered_brick(x, y, z, salt=623))
    # Wide 2x3m doorway connecting South Gallery -> Foreman Alcove (Z=3558, X=-4181..-4180)
    wb.cut_through_portal(
        wall_axis="z", wall_coord=gz1, thickness=1, span_min=-4181, span_max=-4180,
        y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False,
    )
    # Alcove south window + flat concrete ceiling (Y=81) + low sloped metal shed roof (Y=81..82)
    put_glass_pane(wb, -4181, 79, az1, "x")
    put_glass_pane(wb, -4180, 79, az1, "x")
    for x in range(ax0, ax1 + 1):
        for z in range(az0 + 1, az1 + 1):
            wb.set_block(x, 81, z, "stone_bricks")
        for i, z in enumerate((3559, 3560, 3561, 3562, 3563)):
            d_n = max(4, 16 - i * 3)
            d_s = max(2, d_n - 3)
            wb.put_collapsible((x, 82, z), roof_metal(x, z, slate=True), "up", up_ns(d_n, d_s))

    # 4E. Overhead Monolithic FramedBlocks Transverse Roof Trusses (Y=81, 4.0m clear headroom!)
    #     Replaces the 5 obstructing middle pillars cleanly with real perimeter-to-perimeter roof trusses!
    # West Mill trusses spanning X=-4196..-4187 along Z=3536, 3541, 3546
    for tz in (3536, 3541, 3546):
        wb.build_monolithic_beam(axis="x", span_min=-4196, span_max=-4187, cross_coord=tz, y_beam=81, material="stone_bricks", depth=10)
        for lx in (-4192, -4191):
            wb.set_block(lx, 81, tz, "stone_bricks")  # Solid 16/16 mount pad for deng_1!
    # Longitudinal 2-wide solid concrete lighting & cable spine in West Mill at X=-4192..-4191, Y=81 (Z=3533..3553)
    # Plus feeder cross-beam at Z=3536 from West pilaster X=-4196 to X=-4192 (100% solid cable backing!)
    for z in range(3533, 3554):
        wb.set_block(-4192, 81, z, "stone_bricks")
        if z <= 3549:
            wb.set_block(-4191, 81, z, "stone_bricks")
    for x in range(-4196, -4191):
        wb.set_block(x, 81, 3536, "stone_bricks")

    # South Gallery trusses spanning Z=3551..3557 at X=-4186, -4180, -4174, -4169!
    for tx in (-4186, -4180, -4174, -4169):
        wb.build_monolithic_beam(axis="z", span_min=3551, span_max=3557, cross_coord=tx, y_beam=81, material="stone_bricks", depth=10)
        for lz in (3553, 3554):
            wb.set_block(tx, 81, lz, "stone_bricks")
        # Vertical king-post steel roof struts tying every gallery beam cleanly to the Y=85 roof ridge!
        for ky in range(82, 85):
            put_post(wb, (tx, ky, 3554), "nether_bricks", axis="y")
    # Solid cable feeder from South Gallery Z=3553 into Foreman Alcove (X=-4181, Z=3554..3560, Y=81)!
    for z in range(3554, 3561):
        wb.set_block(-4181, 81, z, "stone_bricks")
    # Concrete machinery plinth behind West Mill heavy equipment (X=-4196, Z=3540..3547, Y=77) — ZERO dead alley pinch!
    for z in range(3540, 3548):
        wb.set_block(-4196, FLOOR_Y, z, "stone_bricks" if z % 2 == 0 else "magenta_wool")
    # Central Industrial Grain-Sifting & Sorting Table Island in West Mill Hall (X=-4190, Z=3540..3542)
    # Breaks up open center while preserving 2-3m clear walkways on ALL four sides!
    for z in (3541, 3542):
        wb.set_block(-4190, FLOOR_Y, z, "cyan_terracotta")
        wb.put_collapsible((-4190, FLOOR_Y + 1, z), "spruce_planks", "up", (5, 5, 5, 5))
    wb.set_block(-4190, FLOOR_Y, 3540, "redstone_ore")
    wb.put_collapsible((-4190, FLOOR_Y + 1, 3540), "nether_bricks", "up", (10, 10, 10, 10))
    # Longitudinal 2-wide solid lighting & cable busway spine in South Gallery at Z=3553..3554, Y=81 (X=-4191..-4167)
    for x in range(-4191, -4166):
        wb.set_block(x, 81, 3553, "stone_bricks")
        wb.set_block(x, 81, 3554, "stone_bricks")
    # Solid cable feeder from South Gallery spine Z=3553 to North electrical panel at (-4168, Z=3551..3553)
    for z in (3551, 3552, 3553):
        wb.set_block(-4168, 81, z, "stone_bricks")
    # Solid cable bridge in West Mill from Z=3549 spine X=-4192 -> archway X=-4190
    for x in (-4192, -4191, -4190):
        wb.set_block(x, 81, 3549, "stone_bricks")
    for z in (3551, 3552, 3553):
        wb.set_block(-4190, 81, z, "stone_bricks")

    # 4F. Crisp Thin 45-deg FramedBlocks Pitched Slate-Gray Roofs for West Mill & South Gallery!
    # West Mill Roof: ridge runs N-S at X=-4192..-4191 (Y=87), eaves at X=-4198 & X=-4185 (Y=81), Z=3531..3551
    for z in range(wz0 - 1, wz1 + 2):
        for dx in range(6):
            xw = -4198 + dx
            xe = -4185 - dx
            yr = 81 + dx
            wb.put_collapsible((xw, yr, z), roof_metal(xw, z, slate=True), "up", up_ew(2 if dx == 0 else 0, 16))
            if dx >= 2 and wz0 <= z <= wz1:
                wb.put_collapsible((xw, yr - 1, z), "nether_bricks", "down", down_ew(16, 0))
            wb.put_collapsible((xe, yr, z), roof_metal(xe, z, slate=True), "up", up_ew(16, 2 if dx == 0 else 0))
            if dx >= 2 and wz0 <= z <= wz1:
                wb.put_collapsible((xe, yr - 1, z), "nether_bricks", "down", down_ew(0, 16))
        # Ridge cap X=-4192..-4191 at Y=86..87
        for xr in (-4192, -4191):
            wb.set_block(xr, 86, z, "red_wool")
            wb.put_collapsible((xr, 87, z), "cyan_terracotta", "up", (6, 6, 6, 6))
    # Fill West Mill North (Z=3532) & South (Z=3550) Gable Triangles cleanly!
    for gz in (wz0, wz1):
        for dx in range(1, 6):
            xw, xe = -4198 + dx, -4185 - dx
            for y in range(82, 81 + dx):
                wb.set_block(xw, y, gz, weathered_brick(xw, y, gz, salt=641))
                wb.set_block(xe, y, gz, weathered_brick(xe, y, gz, salt=641))
        for xr in (-4192, -4191):
            for y in range(82, 86):
                wb.set_block(xr, y, gz, weathered_brick(xr, y, gz, salt=641))
        wb.set_block(-4192, 84, gz, "dropper", facing="north" if gz == wz0 else "south", triggered="false")
        wb.set_block(-4191, 84, gz, "dropper", facing="north" if gz == wz0 else "south", triggered="false")

    # South Gallery Roof: ridge runs E-W at Z=3554 (Y=85), eaves at Z=3549 & Z=3559 (Y=81), X=-4192..-4165
    for x in range(-4191, -4164):
        for dz in range(5):
            zn = 3549 + dz
            zs = 3559 - dz
            yr = 81 + dz
            # Avoid clipping inside West Mill roof valley where x <= -4186 and zn <= 3551
            if not (x <= -4186 and zn <= 3551):
                wb.put_collapsible((x, yr, zn), roof_metal(x, zn, slate=True), "up", up_ns(2 if dz == 0 else 0, 16))
                if dz >= 2 and x <= gx1 and not (x <= -4186 and zn <= 3552):
                    wb.put_collapsible((x, yr - 1, zn), "nether_bricks", "down", down_ns(16, 0))
            wb.put_collapsible((x, yr, zs), roof_metal(x, zs, slate=True), "up", up_ns(16, 2 if dz == 0 else 0))
            if dz >= 2 and x <= gx1:
                wb.put_collapsible((x, yr - 1, zs), "nether_bricks", "down", down_ns(0, 16))
        wb.set_block(x, 85, 3554, "red_wool")
        wb.put_collapsible((x, 86, 3554), "cyan_terracotta", "up", (5, 5, 5, 5))
    # Fill South Gallery West (X=-4192) & East (X=-4166) Gable Triangles + East attic vent!
    for gx in (gx0, gx1):
        for dz in range(1, 5):
            zn, zs = 3549 + dz, 3559 - dz
            for y in range(82, 81 + dz):
                if gx == gx0 and zn <= 3551:
                    continue
                wb.set_block(gx, y, zn, weathered_brick(gx, y, zn, salt=649))
                wb.set_block(gx, y, zs, weathered_brick(gx, y, zs, salt=649))
        for y in range(82, 85):
            wb.set_block(gx, y, 3554, weathered_brick(gx, y, 3554, salt=649))
    wb.set_block(gx1, 83, 3554, "dropper", facing="east", triggered="false")


# ---------------------------------------------------------------------------
# PHASE 5: ONE Svalka Motor Yard-Grade Soviet ZIL-130 Grain Truck +
#          ONE Safe Outdoor Sheltered Camp Corner (Between S07 & East Barn)
# ---------------------------------------------------------------------------

def build_zil130_grain_truck(wb: StudioWorkbench, cx: int = -4156, z_tail: int = 3513):
    """Single Svalka Motor Yard-grade Soviet ZIL-130 Agricultural Grain Truck parked logically
    under S07's East Grain Silo Chute (X=-4157..-4155, Z=3513..3524, facing SOUTH +Z into yard).

    100% HD STALKER_X256_PACK:
      - ZERO green_terracotta, ZERO black_concrete, ZERO melon wheels, ZERO cyan_wool!
      - Dusty Soviet ZIL blue cab (`light_blue_wool`) + iconic white ZIL roof & grille (`white_concrete`),
      - High-sided timber grain body (`spruce_planks`/`spruce_wood`) heaped with grain cargo under the chute,
      - Grounded `black_wool` tires + `stone_button` wheel hubs + raised `cyan_terracotta` steel chassis!
    """
    y0 = FLOOR_Y  # 77 (standing on paved concrete apron Y=76)
    CAB = "light_blue_wool"
    WHITE = "white_concrete"
    STEEL = "cyan_terracotta"
    RUST = "nether_bricks"
    TIRE = "black_wool"
    TARP = "lapis_ore"

    # u = -1..+1 -> X = cx+u; v = 0..11 -> Z = z_tail+v (v=0 tailboard, v=11 front bumper!)
    def p(u: int, dy: int, v: int) -> tuple[int, int, int]:
        return (cx + u, y0 + dy, z_tail + v)

    # Clear truck volume cleanly above apron
    for u in (-2, -1, 0, 1, 2):
        for v in range(0, 12):
            for dy in range(0, 5):
                pos = p(u, dy, v)
                if wb.name(pos) not in AIR and pos[1] <= 81:
                    wb.put(pos, state("air"))

    # 1. Sculpted Grounded Tires (chamfered 14/16 rubber tires tucked under wheel arches + sleek steel hubs!)
    for v in (2, 9):
        for u in (-1, 1):
            wb.put_collapsible(p(u, 0, v), TIRE, "up", (14, 14, 14, 14))
            hub_f = "west" if u < 0 else "east"
            wb.set_block(*p(u * 2, 0, v), "stone_button", face="wall", facing=hub_f, powered="false")

    # 2. Raised continuous steel chassis frame + curved mudguard fenders above tires (Y=77 face=down)
    for v in range(0, 11):
        wb.put_collapsible(p(0, 0, v), STEEL, "down", (6, 6, 6, 6))
        if v not in (2, 9):
            for u in (-1, 1):
                if v in (1, 3, 8, 10):
                    # Chamfered wheel-arch mudguards flanking front & rear tires!
                    wb.put_collapsible(p(u, 0, v), STEEL, "down", (5, 5, 5, 5))
                elif v in (0, 4, 5, 6, 7):
                    wb.put_collapsible(p(u, 0, v), RUST if v < 7 else STEEL, "down", (4, 4, 4, 4))

    # 3. High-sided Wooden Agricultural Grain Cargo Body (v=0..6 -> Z=3513..3519, right under East Chute at Z=3516!)
    #    Painted steel angle-iron corner stakes (cyan_terracotta/nether_bricks — ZERO raw tree-bark posts!)
    for v in range(0, 7):
        for u in (-1, 0, 1):
            wb.set_block(*p(u, 1, v), "spruce_planks" if (u == 0 or v != 2) else STEEL)
        if v in (0, 6):
            wb.put_collapsible(p(-1, 2, v), STEEL, "east", (6, 6, 6, 6))
            wb.put_collapsible(p(1, 2, v), STEEL, "west", (6, 6, 6, 6))
        else:
            wb.put_collapsible(p(-1, 2, v), "spruce_planks", "east", (4, 4, 4, 4))
            wb.put_collapsible(p(1, 2, v), "spruce_planks", "west", (4, 4, 4, 4))
    # Rear tailboard (v=0) & front cab-protecting bulkhead (v=6)
    wb.put_collapsible(p(0, 2, 0), "spruce_planks", "south", (4, 4, 4, 4))
    wb.set_block(*p(0, 2, 6), "spruce_planks")
    # Rolled olive canvas tarpaulin along front bulkhead (v=6, dy=3)
    for u in (-1, 0, 1):
        wb.put_collapsible(p(u, 3, 6), TARP, "up", (7, 7, 7, 7))
    # Mounded grain & grain-sack cargo inside the bed directly below the East chute (v=1..5, dy=2..3)
    # Filled solid up to side-board level so ZERO enclosed one-way pit trap inside the truck bed!
    for v in range(1, 6):
        wb.set_block(*p(0, 2, v), "yellow_concrete" if v in (2, 3, 4) else "gold_ore")
    wb.put_collapsible(p(0, 3, 3), "yellow_concrete", "up", (10, 10, 10, 10))
    wb.put_collapsible(p(0, 3, 2), "yellow_concrete", "up", up_ns(2, 10))
    wb.put_collapsible(p(0, 3, 4), "yellow_concrete", "up", up_ns(10, 2))

    # 4. Iconic Soviet ZIL-130 Blue-and-White Cab (v=7..8 -> Z=3520..3521)
    for v in (7, 8):
        for u in (-1, 0, 1):
            wb.set_block(*p(u, 1, v), CAB)
        # Running boards on sides (v=8)
        if v == 8:
            for u in (-2, 2):
                wb.put_collapsible(p(u, 1, v), STEEL, "up", (3, 3, 3, 3))
    # Cab pillars, wrap-around glass windshield (facing South at v=8) & classic rounded white ZIL-130 roof!
    for u in (-1, 0, 1):
        wb.set_block(*p(u, 2, 7), CAB)
    for u in (-1, 1):
        wb.set_block(*p(u, 2, 8), "gray_stained_glass")
        wb.set_block(*p(u * 2, 2, 7), "stone_button", face="wall", facing="west" if u < 0 else "east", powered="false")
    put_post(wb, p(0, 2, 8), WHITE, axis="y")  # Center windshield divider
    # White sloped ZIL-130 cab roof (dy=3)
    for v in (7, 8):
        wb.put_collapsible(p(-1, 3, v), WHITE, "up", up_ew(4, 10))
        wb.put_collapsible(p(0, 3, v), WHITE, "up", (10, 10, 10, 10))
        wb.put_collapsible(p(1, 3, v), WHITE, "up", up_ew(10, 4))

    # 5. Long Rounded ZIL-130 Hood, Iconic White Radiator Grille & Sleek Low Steel Front Bumper (v=9..11 -> Z=3522..3524)
    for v in (9, 10):
        wb.set_block(*p(0, 1, v), WHITE if v == 10 else CAB)
        for u in (-1, 1):
            wb.set_block(*p(u, 1, v), CAB)
    # Sloped fenders & tapered hood cap (dy=2)
    wb.put_collapsible(p(0, 2, 9), CAB, "up", (10, 8, 8, 10))
    wb.put_collapsible(p(0, 2, 10), WHITE, "up", up_ns(8, 5))
    for u in (-1, 1):
        wb.put_collapsible(p(u, 2, 9), CAB, "up", up_ew(4, 9) if u < 0 else up_ew(9, 4))
        wb.put_collapsible(p(u, 2, 10), CAB, "up", up_ew(3, 7) if u < 0 else up_ew(7, 3))
    # Sleek low horizontal steel front bumper at axle height (dy=0 top 6/16!) + exposed white grille + headlights at dy=1!
    for u in (-1, 0, 1):
        wb.put_collapsible(p(u, 0, 11), STEEL, "down", (6, 6, 6, 6))
    for u in (-1, 1):
        wb.set_block(*p(u, 1, 11), "stone_button", face="wall", facing="south", powered="false")


def build_sheltered_camp_corner(wb: StudioWorkbench):
    """Build ONE safe outdoor sheltered pedestrian stalker campfire nook tucked quietly beside
    East Barn's South-East exterior brick wall (X=-4140..-4136, Z=3527..3530) — 15+ meters
    away from ZIL-130 & all truck drive-through lanes and 4 meters east of East Barn's South door!
    """
    # Non-flammable cracked stone/concrete pedestrian hearth pad (X=-4140..-4136, Z=3527..3530)
    for x in range(-4140, -4135):
        for z in range(3527, 3531):
            wb.set_block(x, YARD_Y, z, "cobblestone" if (x == -4138 and z == 3528) else "smooth_stone")
    # Low weathered brick & concrete windbreak wing wall on the West flank (X=-4141, Z=3527..3528, Y=77..78)
    # Separates the quiet stalker rest nook from the South Barn exit path without blocking sightlines!
    for z in (3527, 3528):
        wb.set_block(-4141, FLOOR_Y, z, "andesite")
        wb.put_collapsible((-4141, FLOOR_Y + 1, z), "stone_bricks", "up", (12, 12, 12, 12))


# ---------------------------------------------------------------------------
# PHASE 6: 100% Graph-Connected Industrial Electrical Network
#          (dian_xiang -> continuous bunker_cable -> EVERY deng_1, BFS-asserted!)
# ---------------------------------------------------------------------------

def route_all_industrial_lighting_and_cables(wb: StudioWorkbench) -> dict[str, int]:
    """Install ALL 25 ceiling deng_1 lights and 100% orthogonally connected raidpack:bunker_cable
    trunks wired directly from dian_xiang panels to EVERY lamp (ZERO stubs, ZERO unpowered lamps!).
    """
    lights_placed = 0

    def must_light(pos: tuple[int, int, int], facing: str, label: str):
        nonlocal lights_placed
        ok = wb.place_prop("deng_1", pos, facing, role=label, group="Промышленное освещение", allow_floating=True)
        assert ok, f"CRITICAL LIGHT FAILED TO PLACE: deng_1 at {pos} ({label}), above={wb.name((pos[0], pos[1]+1, pos[2]))}, self={wb.name(pos)}"
        lights_placed += 1

    # 1. S07 Under-Silo Drive-Through Loading Bay (Y=84, fed from pier panel dian_xiang_1 @ (-4152, 77, 3522))
    #    Riser climbs East pier -> unbroken U-shaped ceiling busway, ducking cleanly under center concrete girder at X=-4161!
    for lx in (-4166, -4156):
        must_light((lx, 84, 3512), "south", "Светильник погрузочной рампы S07 (север)")
        must_light((lx, 84, 3520), "north", "Светильник погрузочной рампы S07 (юг)")
    wb.route_bunker_cable((-4152, 79, 3522), (-4152, 83, 3522), mount="wall_east")
    wb.set_block(-4152, 83, 3521, "raidpack:bunker_cable", axis="z", mount="wall_east")
    wb.set_block(-4152, 84, 3521, "raidpack:bunker_cable", axis="y", mount="wall_east")
    # East Bay South -> Center Girder Duck (Z=3519, Y=83 directly under solid (-4161, 84, 3519) girder!) -> West Bay South
    wb.route_bunker_cable((-4153, 84, 3521), (-4160, 84, 3521), mount="ceiling")
    wb.route_bunker_cable((-4160, 84, 3520), (-4160, 84, 3519), mount="ceiling", require_min_len=2)
    wb.set_block(-4160, 83, 3519, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4161, 83, 3519, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4162, 83, 3519, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.route_bunker_cable((-4162, 84, 3519), (-4162, 84, 3521), mount="ceiling")
    wb.route_bunker_cable((-4163, 84, 3521), (-4170, 84, 3521), mount="ceiling")
    # East Bay Cross -> East Bay North -> Center Girder Duck (Z=3513, Y=83) -> West Bay North
    wb.route_bunker_cable((-4152, 84, 3520), (-4152, 84, 3511), mount="ceiling")
    wb.route_bunker_cable((-4153, 84, 3511), (-4160, 84, 3511), mount="ceiling")
    wb.route_bunker_cable((-4160, 84, 3512), (-4160, 84, 3513), mount="ceiling", require_min_len=2)
    wb.set_block(-4160, 83, 3513, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4161, 83, 3513, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4162, 83, 3513, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.route_bunker_cable((-4162, 84, 3513), (-4162, 84, 3511), mount="ceiling")
    wb.route_bunker_cable((-4163, 84, 3511), (-4170, 84, 3511), mount="ceiling")

    # 2. S07 2F Loft + East Barn 2F Headhouse (ONE unbroken busway from dian_xiang_6 @ (-4166, 87, 3511)!)
    #    Drops vertically on solid X=-4150 portal header -> passes flush under Y=90 archway header -> East Barn 2F spine!
    for lx in (-4166, -4161, -4156):
        must_light((lx, 91, 3516), "south", "Светильник 2-го этажа элеватора S07")
    wb.route_bunker_cable((-4166, 89, 3511), (-4166, 91, 3511), mount="wall_north")
    wb.route_bunker_cable((-4166, 91, 3512), (-4166, 91, 3515), mount="ceiling")
    wb.route_bunker_cable((-4169, 91, 3515), (-4151, 91, 3515), mount="ceiling")
    wb.set_block(-4151, 90, 3515, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.set_block(-4151, 89, 3515, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.set_block(-4150, 89, 3515, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4149, 89, 3515, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.route_bunker_cable((-4149, 90, 3515), (-4138, 90, 3515), mount="ceiling")
    must_light((-4146, 90, 3516), "south", "Светильник 2-го этажа амбара (запад)")
    must_light((-4141, 90, 3516), "south", "Светильник 2-го этажа амбара (восток)")

    # 3. East Barn 1F Storage Hall + South Weigh-Station + North Receiving Wing
    #    ALL fed continuously from Main Panel dian_xiang_1 @ (-4137, 77, 3518)!
    for lx, lz in ((-4147, 3517), (-4142, 3517), (-4138, 3517), (-4143, 3519)):
        must_light((lx, 85, lz), "east", "Светильник восточного амбара 1F")
    wb.route_bunker_cable((-4137, 79, 3518), (-4137, 85, 3518), mount="wall_east")
    wb.route_bunker_cable((-4138, 85, 3518), (-4149, 85, 3518), mount="ceiling")
    # Branch to South Weigh-Station (drops down solid East wall X=-4137, Z=3521..3522 -> ceiling under Y=81 spruce deck!)
    wb.route_bunker_cable((-4137, 85, 3519), (-4137, 85, 3521), mount="ceiling")
    wb.route_bunker_cable((-4137, 84, 3521), (-4137, 80, 3521), mount="wall_east")
    wb.set_block(-4137, 80, 3522, "raidpack:bunker_cable", axis="z", mount="wall_east")
    wb.route_bunker_cable((-4137, 80, 3523), (-4137, 80, 3525), mount="ceiling")
    wb.route_bunker_cable((-4138, 80, 3525), (-4149, 80, 3525), mount="ceiling")
    must_light((-4146, 80, 3524), "south", "Светильник весовой восточного амбара (запад)")
    must_light((-4139, 80, 3524), "south", "Светильник весовой восточного амбара (восток)")
    # Branch to North Receiving Wing (runs along solid West upper wall X=-4149, Y=85..80 -> Z=3507 ceiling trunk!)
    wb.route_bunker_cable((-4149, 85, 3517), (-4149, 85, 3511), mount="ceiling")
    wb.route_bunker_cable((-4149, 84, 3511), (-4149, 80, 3511), mount="wall_west")
    wb.route_bunker_cable((-4149, 80, 3510), (-4149, 80, 3507), mount="wall_west")
    wb.route_bunker_cable((-4148, 80, 3507), (-4137, 80, 3507), mount="ceiling")
    must_light((-4146, 80, 3508), "south", "Светильник северного приёмного крыла амбара")
    must_light((-4139, 80, 3508), "south", "Светильник северного приёмного крыла амбара (восток)")

    # 4. S13 West Mill + South Gallery + South Foreman Alcove (ONE unbroken ring between BOTH S13 panels!)
    #    West Panel dian_xiang_1 @ (-4196, 77, 3536) <-> East Panel dian_xiang_6 @ (-4168, 77, 3551)!
    for lz in (3536, 3541, 3546):
        must_light((-4191, 80, lz), "east", "Светильник мельничного цеха S13")
    wb.route_bunker_cable((-4196, 79, 3536), (-4196, 80, 3536), mount="wall_west", require_min_len=2)
    wb.route_bunker_cable((-4195, 80, 3536), (-4192, 80, 3536), mount="ceiling")
    wb.route_bunker_cable((-4192, 80, 3534), (-4192, 80, 3549), mount="ceiling")
    # Pass cleanly through the Z=3550 archway header at X=-4190, Y=79 into South Gallery Z=3553 spine!
    wb.route_bunker_cable((-4191, 80, 3549), (-4190, 80, 3549), mount="ceiling", require_min_len=2)
    wb.set_block(-4190, 79, 3549, "raidpack:bunker_cable", axis="y", mount="wall_south")
    wb.set_block(-4190, 79, 3550, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4190, 79, 3551), (-4190, 80, 3551), mount="wall_north", require_min_len=2)
    wb.route_bunker_cable((-4190, 80, 3552), (-4190, 80, 3553), mount="ceiling", require_min_len=2)
    # South Gallery unbroken spine Z=3553 (X=-4190..-4168) -> rises directly from dian_xiang_6 @ (-4168, 77, 3551)!
    for lx in (-4186, -4180, -4174, -4169):
        must_light((lx, 80, 3554), "south", "Светильник галереи S13")
    wb.route_bunker_cable((-4190, 80, 3553), (-4168, 80, 3553), mount="ceiling")
    wb.route_bunker_cable((-4168, 80, 3552), (-4168, 80, 3551), mount="ceiling", require_min_len=2)
    wb.set_block(-4168, 79, 3551, "raidpack:bunker_cable", axis="y", mount="wall_north")
    # Branch South cleanly through Foreman Alcove doorway header at (-4181, 79, 3558) -> lamp (-4180, 80, 3560)!
    wb.route_bunker_cable((-4181, 80, 3554), (-4181, 80, 3557), mount="ceiling")
    wb.set_block(-4181, 79, 3557, "raidpack:bunker_cable", axis="y", mount="wall_south")
    wb.set_block(-4181, 79, 3558, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4181, 79, 3559), (-4181, 80, 3559), mount="wall_north", require_min_len=2)
    wb.set_block(-4181, 80, 3560, "raidpack:bunker_cable", axis="z", mount="ceiling")
    must_light((-4180, 80, 3560), "south", "Светильник кабинета мастера S13")

    return {"deng_1_lights": lights_placed}


def dress_interiors_and_yard(wb: StudioWorkbench) -> dict[str, int]:
    """Declarative LayoutSolver furnishing across S07, East Barn, S13, and Courtyard.
    Asserts EVERY critical prop landed cleanly (ZERO silent prop drops!).
    """
    critical_placed = 0
    clutter_placed = 0

    with wb.create_solver() as solver:
        # ------------------------------------------------------------------
        # HARD CORRIDOR & DOORWAY RESERVATIONS (NEVER obstructed by furniture!)
        # ------------------------------------------------------------------
        # Access road & S07 drive-through bays (including FULL unobstructed drive-out lane ahead of ZIL-130!)
        solver.reserve_corridor(-4183, -4136, FLOOR_Y, 3499, 3505, label="north_access_road")
        solver.reserve_corridor(-4170, -4162, FLOOR_Y, 3510, 3530, label="s07_west_truck_lane")
        solver.reserve_corridor(-4160, -4154, FLOOR_Y, 3510, 3535, label="s07_east_zil_driveout")
        solver.reserve_corridor(-4174, -4171, FLOOR_Y, 3523, 3526, label="s07_stair_foot")

        # S07 2nd-floor loft entry + walkways around hoppers + portal to East Barn 2F
        solver.reserve_doorway((-4171, LOFT_Y, 3512), "east", depth=1, half_width=1, label="s07_loft_entry")
        solver.reserve_corridor(-4170, -4150, LOFT_Y, 3513, 3514, label="s07_loft_north_walk")
        solver.reserve_corridor(-4152, -4148, LOFT_Y, 3514, 3518, label="s07_to_barn_2f_portal")
        solver.reserve_corridor(-4149, -4138, LOFT_Y, 3511, 3513, label="barn_2f_stair_well")
        solver.reserve_corridor(-4149, -4140, LOFT_Y, 3514, 3516, label="barn_2f_main_walk")

        # East Barn 1F doorways, central drive-in aisle, North receiving wing, filing cabinet fronts & stair approach
        solver.reserve_doorway((-4150, FLOOR_Y, 3516), "east", depth=3, half_width=2, label="barn_west_main_gate")
        solver.reserve_doorway((-4150, FLOOR_Y, 3507), "east", depth=2, half_width=1, label="barn_nw_receiving_door")
        solver.reserve_doorway((-4144, FLOOR_Y, 3526), "north", depth=2, half_width=1, label="barn_south_exit")
        solver.reserve_corridor(-4149, -4139, FLOOR_Y, 3507, 3509, label="barn_north_receiving_walk")
        solver.reserve_corridor(-4149, -4139, FLOOR_Y, 3515, 3518, label="barn_1f_main_aisle")
        solver.reserve_corridor(-4140, -4138, FLOOR_Y, 3511, 3514, label="barn_1f_stair_approach")
        solver.reserve_corridor(-4149, -4140, FLOOR_Y, 3522, 3524, label="barn_weigh_walkway_and_cabinet_front")

        # S13 doorways, unobstructed 3m South Gallery corridor, West Mill walks & blind exterior behind alcove!
        solver.reserve_doorway((-4186, FLOOR_Y, 3539), "west", depth=2, half_width=1, label="s13_west_yard_door")
        solver.reserve_doorway((-4189, FLOOR_Y, 3550), "south", depth=2, half_width=1, label="s13_mill_to_gallery")
        solver.reserve_doorway((-4177, FLOOR_Y, 3550), "south", depth=2, half_width=1, label="s13_gallery_north_door")
        solver.reserve_doorway((-4166, FLOOR_Y, 3554), "west", depth=2, half_width=1, label="s13_gallery_east_door")
        solver.reserve_doorway((-4180, FLOOR_Y, 3558), "south", depth=1, half_width=0, label="s13_alcove_door")
        solver.reserve_corridor(-4192, -4191, FLOOR_Y, 3536, 3549, label="s13_mill_west_walk")
        solver.reserve_corridor(-4189, -4188, FLOOR_Y, 3536, 3549, label="s13_mill_east_walk")
        solver.reserve_corridor(-4191, -4166, FLOOR_Y, 3553, 3555, label="s13_gallery_3m_center")
        solver.reserve_corridor(-4186, -4175, FLOOR_Y, 3564, 3567, label="s13_alcove_blind_rear_exterior")

        critical_failures: list[str] = []

        def must_exact(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            nonlocal critical_placed
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                critical_failures.append(f"EXACT {pid}@{pos} ({role}): {solver.rejected[-1] if solver.rejected else '?'}")
            else:
                critical_placed += 1
            return item

        def must_wall(pid: str, wall_side: str, wall_coord: int, along, fy: int, role: str, group: str):
            nonlocal critical_placed
            item = solver.place_against_wall(pid, wall_side, wall_coord, along, fy, role=role, group=group)
            if item is None:
                critical_failures.append(f"WALL {pid}@{wall_side}={wall_coord} ({role}): {solver.rejected[-1] if solver.rejected else '?'}")
            else:
                critical_placed += 1
            return item

        # S07 1F Under-Silo Pier Electrical Distribution Panel (feeds unbroken U-shaped loading bay lighting!)
        must_exact("dian_xiang_1", (-4152, FLOOR_Y, 3522), "south", "Электрощит погрузочной рампы S07", "Элеватор S07 (1-й этаж)")

        # ==================================================================
        # 1. S07 2ND-FLOOR GRAIN SORTING & HOPPER CONTROL LOFT (Y=87)
        # ==================================================================
        grp_loft = "Элеватор S07 (2-й этаж)"
        # Hopper electrical switchboard directly under vertical cable drop at solid pilaster (-4166, 87, 3511)
        must_wall("dian_xiang_6", "north", 3510, [-4166, -4165], LOFT_Y, "Пульт управления шнеками S07", grp_loft)
        # Hopper operator control desk + chair + desk lamp + radio + log sheets along North wall
        desk_loft = must_exact("sfz_zmzhuozi", (-4162, LOFT_Y, 3511), "south", "Стол диспетчера бункеров S07", grp_loft)
        if desk_loft is not None:
            must_exact("sfz_dengzi", (desk_loft.pos[0], LOFT_Y, desk_loft.pos[2] + 1), "north", "Стул диспетчера S07", grp_loft, require_front_clear=False)
            solver.place_tabletop("sfz_taidengai", desk_loft, dx=-1, dz=0, desired_front="south", group=grp_loft)
            solver.place_tabletop("sfz_laoshishouyinji", desk_loft, dx=1, dz=0, desired_front="south", group=grp_loft)
        # Maintenance workbench & grain sacks flush against South wall (keeps wide >=2m south walkway Z=3518..3519!)
        must_wall("sfz_lantugongjutai", "south", 3522, [-4155, -4156, -4154], LOFT_Y, "Верстак ремонта заслонок S07", grp_loft)
        must_wall("wu_zi_xiang_3", "south", 3522, [-4158, -4159], LOFT_Y, "Инструментальная тумба S07", grp_loft)
        must_wall("sfz_huowujia", "south", 3522, [-4169, -4168], LOFT_Y, "Стеллаж проб зерна S07", grp_loft)
        must_exact("shui_ni_dai_1", (-4161, LOFT_Y, 3520), "north", "Мешки зерна на сортировке S07", grp_loft, require_front_clear=False)
        must_wall("sfz_cangkuxiangzi", "north", 3510, [-4155, -4154], LOFT_Y, "Ящики запчастей элеватора", grp_loft)
        must_wall("sfz_gongjuxiang", "north", 3510, [-4152, -4153], LOFT_Y, "Инструмент оператора S07", grp_loft)

        # Clutter on S07 Loft (including fallen boards directly beneath the SW skylight roof breach at X=-4164, Z=3519!)
        for item in solver.place_floor_clutter_cluster(
            ["sfz_dishangsanluodemuban", "sfz_dishangsanluodezhuantou", "sfz_laji_4"],
            (-4164, LOFT_Y, 3520), radius=2, seed=701, group=grp_loft,
        ):
            clutter_placed += 1
        for item in solver.place_floor_clutter_cluster(
            ["sfz_wenjian_33", "sfz_sanluodebaozhi"], (-4162, LOFT_Y, 3513), radius=2, seed=702, group=grp_loft,
        ):
            clutter_placed += 1

        # ==================================================================
        # 2. EAST BARN — GRAIN-SACK STORAGE (1F), WEIGH-STATION & 2F HEADHOUSE
        # ==================================================================
        grp_barn = "Восточный амбар (склад зерна)"
        grp_weigh = "Восточный амбар (весовая)"

        # Main industrial electrical cabinet on East wall right beneath vertical cable riser (X=-4137, Z=3518)
        must_exact("dian_xiang_1", (-4137, FLOOR_Y, 3518), "west", "Главный электрощит амбара", grp_barn)

        # Grain-sack pallet stacks, pallet jack & warehouse shelving inside East Barn 1F + North Receiving Wing!
        must_exact("shui_ni_dai_1", (-4147, FLOOR_Y, 3520), "north", "Штабель мешков зерна (запад)", grp_barn, require_front_clear=False)
        must_exact("shui_ni_dai_1", (-4142, FLOOR_Y, 3520), "north", "Штабель мешков зерна (центр)", grp_barn, require_front_clear=False)
        must_exact("di_niu_1", (-4139, FLOOR_Y, 3520), "west", "Рохля с мешками у ворот амбара", grp_barn, require_front_clear=False)
        must_exact("sfz_daxinggongjuxiang", (-4147, FLOOR_Y, 3513), "south", "Большой тарный ящик у лестницы амбара", grp_barn, require_front_clear=False)
        must_wall("sfz_huojiaman", "east", -4136, [3520, 3521], FLOOR_Y, "Стеллаж хранения тары", grp_barn)
        must_wall("sfz_huowujia", "east", -4136, [3507, 3508], FLOOR_Y, "Приёмный стеллаж северного крыла", grp_barn)
        must_wall("sfz_cangkuxiangzi", "west", -4150, [3511, 3512], FLOOR_Y, "Складской ящик у ворот", grp_barn)
        must_exact("sfz_youtong", (-4149, FLOOR_Y, 3520), "east", "Бочка смазки погрузчика", grp_barn, require_front_clear=False)

        # South Weigh-Station Bay (Z=3523..3525) — Dispatcher desk flush against East wall (ZERO dead gap behind desk!)
        desk_weigh = must_exact("sfz_zmzhuozi", (-4137, FLOOR_Y, 3524), "west", "Стол весовщика", grp_weigh)
        if desk_weigh is not None:
            must_exact("sfz_dengzi", (desk_weigh.pos[0] - 1, FLOOR_Y, desk_weigh.pos[2]), "east", "Стул весовщика", grp_weigh, require_front_clear=False)
            solver.place_tabletop("sfz_taidengai", desk_weigh, dx=0, dz=-1, desired_front="west", group=grp_weigh)
            solver.place_tabletop("sfz_laoshishouyinji", desk_weigh, dx=0, dz=1, desired_front="west", group=grp_weigh)
        must_wall("sfz_wenjiangui", "south", 3526, [-4140, -4141], FLOOR_Y, "Картотека накладных весовой", grp_weigh)
        must_wall("sfz_baoxiangui", "south", 3526, [-4148, -4147], FLOOR_Y, "Сейф кладовщика весовой", grp_weigh)

        # East Barn 2F Active Soviet Grain-Elevator Mechanical Loft (Y=87, Z=3511..3521 — ZERO empty dancefloor!)
        # Bucket-elevator drive motor beside shaft + grain sacks flush to South wall + bagging/belt workbench + tools + shelving!
        grp_barn2 = "Восточный амбар (2-й этаж — машинный зал нории)"
        must_exact("sfz_fadianji", (-4139, LOFT_Y, 3517), "west", "Электропривод вертикальной нории", grp_barn2, require_front_clear=False)
        must_exact("shui_ni_dai_1", (-4145, LOFT_Y, 3520), "north", "Мешки зерна на фасовке 2F", grp_barn2, require_front_clear=False)
        must_wall("sfz_lantugongjutai", "south", 3522, [-4141, -4142], LOFT_Y, "Верстак обслуживания лент нории", grp_barn2)
        must_wall("wu_zi_xiang_3", "south", 3522, [-4139, -4138], LOFT_Y, "Инструментальная тумба механика 2F", grp_barn2)
        must_wall("sfz_huowujia", "south", 3522, [-4147, -4148], LOFT_Y, "Верхний стеллаж амбара", grp_barn2)
        must_wall("sfz_tiejiazi", "south", 3522, [-4143, -4144], LOFT_Y, "Стеллаж ремкомплектов", grp_barn2)
        must_wall("sfz_daxinggongjuxiang", "east", -4136, [3520, 3519], LOFT_Y, "Ящик приводов нории", grp_barn2)
        must_exact("sfz_youtong", (-4138, LOFT_Y, 3514), "west", "Бочка редукторного масла нории", grp_barn2, require_front_clear=False)
        must_exact("sfz_gongjuxiang", (-4141, LOFT_Y, 3518), "west", "Ящик инструмента у привода", grp_barn2, require_front_clear=False)

        for orig, seed in (((-4146, FLOOR_Y, 3520), 711), ((-4144, FLOOR_Y, 3525), 712), ((-4143, LOFT_Y, 3518), 713), ((-4146, LOFT_Y, 3516), 714)):
            for item in solver.place_floor_clutter_cluster(
                ["zhi_xiang_1", "sfz_laji_4", "sfz_laji_5", "sfz_wenjian_36"], orig, radius=1, seed=seed, group=grp_barn,
            ):
                clutter_placed += 1

        # ==================================================================
        # 3. S13 BRICK MILL WEST HALL & UNOBSTRUCTED SOUTH GALLERY (Y=77)
        # ==================================================================
        grp_mill = "Мельница S13 (западный зал)"
        grp_gal = "Галерея S13 (склад и фасовка)"

        # West Mill: Electrical switchboard on SOLID pilaster Z=3536 + milling equipment + Central Grain-Sorting Island!
        must_wall("dian_xiang_1", "west", -4197, [3536], FLOOR_Y, "Электрощит мельницы S13", grp_mill)
        must_wall("sfz_fadianji", "west", -4197, [3538, 3537], FLOOR_Y, "Приводной генератор мельницы", grp_mill)
        must_wall("chou_ji_1", "west", -4196, [3541, 3542], FLOOR_Y, "Зерноочистительная машина S13", grp_mill)
        must_wall("gong_zuo_tai_2", "west", -4196, [3547, 3546], FLOOR_Y, "Слесарный верстак мельницы", grp_mill)
        must_wall("wu_zi_xiang_3", "north", 3532, [-4194, -4193], FLOOR_Y, "Инструментальная тумба S13", grp_mill)
        must_exact("shui_xiang_1", (-4188, FLOOR_Y, 3534), "south", "Бункерная ёмкость зерна", grp_mill, require_front_clear=False)
        # Central Mill Sorting Island pallet/crates directly adjoining the framed sifter table (X=-4190, Z=3540..3542)!
        must_exact("sfz_mutouxiangzi", (-4190, FLOOR_Y, 3543), "east", "Приёмный короб просеивателя S13", grp_mill, require_front_clear=False)
        must_exact("sfz_gongjuxiang", (-4190, FLOOR_Y, 3544), "east", "Инструмент у просеивателя S13", grp_mill, require_front_clear=False)
        must_exact("sfz_huowujia", (-4187, FLOOR_Y, 3544), "west", "Стеллаж мешков муки у мельницы", grp_mill, require_front_clear=False)
        must_exact("sfz_cangkuxiangzi", (-4187, FLOOR_Y, 3547), "west", "Ящик запчастей мельницы", grp_mill, require_front_clear=False)
        must_exact("sfz_youtong", (-4195, FLOOR_Y, 3549), "north", "Бочка технического масла", grp_mill, require_front_clear=False)

        # South Gallery (center Z=3553..3555 100% OPEN!): secondary switchboard + packing bench + storage racks
        must_wall("dian_xiang_6", "north", 3550, [-4168, -4169], FLOOR_Y, "Распределительный щит галереи S13", grp_gal)
        must_wall("sfz_huojiaman", "north", 3550, [-4184, -4185], FLOOR_Y, "Стеллаж фасовки (север)", grp_gal)
        must_wall("sfz_tiejiazi", "north", 3550, [-4173, -4172], FLOOR_Y, "Стеллаж тары (север)", grp_gal)
        must_wall("sfz_huowujia", "south", 3558, [-4189, -4188], FLOOR_Y, "Стеллаж готовой продукции", grp_gal)
        must_wall("sfz_lantugongjutai", "south", 3558, [-4175, -4174], FLOOR_Y, "Упаковочный верстак галереи", grp_gal)
        must_wall("sfz_cangkuxiangzi", "south", 3558, [-4171, -4170], FLOOR_Y, "Ящики фасовки S13", grp_gal)
        must_exact("sfz_mutouxiangzi", (-4168, FLOOR_Y, 3557), "north", "Тара у восточного выхода S13", grp_gal, require_front_clear=False)

        # S13 South Foreman Alcove (X=-4182..-4179, Z=3559..3562)
        grp_alc = "Кабинет мастера S13"
        desk_alc = must_exact("sfz_zhuozi_3", (-4181, FLOOR_Y, 3562), "north", "Стол мастера мельницы S13", grp_alc, require_front_clear=False)
        if desk_alc is not None:
            must_exact("sfz_dengzi", (-4181, FLOOR_Y, 3561), "south", "Стул мастера S13", grp_alc, require_front_clear=False)
            solver.place_tabletop("sfz_taidengai", desk_alc, dx=0, dz=0, desired_front="north", group=grp_alc)
        must_wall("sfz_wenjiangui", "east", -4178, [3560, 3561], FLOOR_Y, "Архив мельницы S13", grp_alc)
        must_wall("sfz_baoxiangui", "south", 3563, [-4179, -4180], FLOOR_Y, "Сейф мастера S13", grp_alc)

        for orig, rad, seed in (
            ((-4193, FLOOR_Y, 3540), 2, 721),
            ((-4184, FLOOR_Y, 3556), 2, 722),
            ((-4172, FLOOR_Y, 3556), 2, 723),
            ((-4181, FLOOR_Y, 3560), 1, 724),  # radius=1 strictly INSIDE alcove -> ZERO outdoor spill!
        ):
            for item in solver.place_floor_clutter_cluster(
                ["sfz_laji_4", "sfz_laji_5", "zhi_xiang_1", "sfz_dishangsanluodemuban", "sfz_wenjian_33"],
                orig, radius=rad, seed=seed, group=grp_gal,
            ):
                clutter_placed += 1

        # ==================================================================
        # 4. SAFE OUTDOOR SHELTERED PEDESTRIAN CAMP CORNER (SE EAST BARN NOOK!)
        #    15+m away from ZIL-130 & all truck drive-through lanes, 4m east of South door!
        # ==================================================================
        grp_camp = "Укрытый привал у южной стены амбара"
        must_exact("sfz_gouhuo", (-4138, FLOOR_Y, 3528), "south", "Кострище сталкеров (укрытый южный угол)", grp_camp, require_front_clear=False)
        must_exact("mu_deng_zi", (-4138, FLOOR_Y, 3527), "south", "Скамья у кирпичной стены амбара", grp_camp, require_front_clear=False)
        must_exact("sfz_dengzi", (-4137, FLOOR_Y, 3529), "north", "Стул у костра", grp_camp, require_front_clear=False)
        must_exact("sfz_lvsebeibao", (-4140, FLOOR_Y, 3528), "east", "Рюкзак сталкера у привала", grp_camp, require_front_clear=False)
        for item in solver.place_floor_clutter_cluster(
            ["sfz_dishangguantou_1", "sfz_shuipinglaji", "sfz_laji_4"], (-4139, FLOOR_Y, 3528), radius=1, seed=731, group=grp_camp,
        ):
            clutter_placed += 1

        # Yard loading staging near S13 (replaces demolished legacy diamond/melon truck — NO duplicate vehicle!)
        grp_yard = "Погрузочный двор элеватора"
        must_exact("di_niu_1", (-4179, FLOOR_Y, 3545), "east", "Рохля на погрузочной площадке S13", grp_yard, require_front_clear=False)
        must_exact("shui_ni_dai_1", (-4182, FLOOR_Y, 3546), "east", "Мешки зерна к отгрузке у S13", grp_yard, require_front_clear=False)
        must_exact("sfz_diancangbandui", (-4172, FLOOR_Y, 3547), "north", "Штабель поддонов во дворе", grp_yard, require_front_clear=False)
        must_exact("you_tong_1", (-4174, FLOOR_Y, 3528), "east", "Бочки ГСМ у лестницы S07", grp_yard, require_front_clear=False)
        for item in solver.place_floor_clutter_cluster(
            ["sfz_dishangsanluodezhuantou", "sfz_laji_5", "sfz_dishangsanluodemuban"],
            (-4175, FLOOR_Y, 3546), radius=2, seed=741, group=grp_yard,
        ):
            clutter_placed += 1

        if critical_failures:
            raise AssertionError(
                f"{len(critical_failures)} CRITICAL PROPS FAILED TO PLACE:\n  - "
                + "\n  - ".join(critical_failures)
            )

    return {"critical_props": critical_placed, "clutter_props": clutter_placed, "total_props": len(wb.prop_log)}


# ---------------------------------------------------------------------------
# Self-Assertions (ZERO banned legacy materials, ZERO silent drops!)
# ---------------------------------------------------------------------------

def assert_audit_clean(wb: StudioWorkbench):
    """Hard gate: verify ZERO edits outside authorized bounds, ZERO banned/legacy blocks,
    ZERO double-layered grass slopes, ZERO floating SE oak leaves, ZERO iron_bars guardrails,
    and 100% BFS-connected electrical network (ZERO unpowered deng_1, ZERO orphan cables!).
    """
    # 1. Strict authorized-union ownership assertion (NEVER touches Builder 06A's X=-4135, Z=3496..3505!)
    unauthorized = [p for p in wb.edits if not in_authorized_bounds(p)]
    assert not unauthorized, f"UNAUTHORIZED EDITS OUTSIDE SEAM EXPANSION: {unauthorized[:10]}"

    # 2. Scan authorized bounds for banned blocks, double grass, SE floating oak leaves, iron_bars, and electrical graph
    offenders: Counter = Counter()
    sample_pos: dict[str, tuple[int, int, int]] = {}
    double_grass: list[tuple[int, int, int]] = []
    se_leaves: list[tuple[int, int, int]] = []
    iron_bars_cnt = 0
    cables: set[tuple[int, int, int]] = set()
    lamps: set[tuple[int, int, int]] = set()
    panels: list[tuple[int, int, int]] = []

    for bx0, bx1, by0, by1, bz0, bz1 in (PRIMARY_BOUNDS, EAST_SHELL_BOUNDS, SE_TREE_BOUNDS):
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                for y in range(by0, by1 + 1):
                    p = (x, y, z)
                    n = wb.name(p)
                    if n in BANNED_AFTER_REBUILD:
                        offenders[n] += 1
                        sample_pos.setdefault(n, p)
                    elif n == "minecraft:iron_bars":
                        iron_bars_cnt += 1
                    elif n == "raidpack:bunker_cable":
                        cables.add(p)
                    elif n == "zcraft_decorations:deng_1":
                        lamps.add(p)
                    elif n in ("zcraft_decorations:dian_xiang_1", "zcraft_decorations:dian_xiang_6"):
                        panels.append(p)
                    elif n == "minecraft:oak_leaves" and -4145 <= x <= -4134 and 3566 <= z <= 3577:
                        se_leaves.append(p)
                    elif n.startswith("framedblocks:"):
                        be = wb.bes.get(p) if p in wb.edits else wb.view.entities.get(p)
                        if be:
                            camo, _ = framed_camo_state(be)
                            if camo in BANNED_AFTER_REBUILD:
                                key = f"camo:{camo}"
                                offenders[key] += 1
                                sample_pos.setdefault(key, p)
                            if n == "framedblocks:framed_collapsible_block" and camo == "minecraft:grass_block":
                                if y > by0 and wb.name((x, y - 1, z)) == "minecraft:grass_block":
                                    double_grass.append((x, y - 1, z))

    if offenders:
        details = ", ".join(f"{k}={v}@{sample_pos[k]}" for k, v in offenders.most_common())
        raise AssertionError(f"BANNED LEGACY BLOCKS REMAIN IN BOUNDS: {details}")
    assert not double_grass, f"DOUBLE-LAYERED GRASS SLOPES REMAIN ({len(double_grass)}): {double_grass[:10]}"
    assert not se_leaves, f"FLOATING SE OAK LEAVES REMAIN ({len(se_leaves)}): {se_leaves[:10]}"
    assert iron_bars_cnt == 0, f"Expected 0 prison iron_bars guardrails, found {iron_bars_cnt}"

    # 3. Verify 100% legacy East Barn shell cleared on X=-4135..-4134, Z=3506..3529
    legacy_east = []
    for x in (-4135, -4134):
        for z in range(3506, 3530):
            for y in range(77, 100):
                n = wb.name((x, y, z))
                if n in ("minecraft:light_gray_wool", "framedblocks:framed_slope", "minecraft:glass_pane"):
                    legacy_east.append((x, y, z, n))
    assert not legacy_east, f"LEGACY EAST BARN SHELL REMAINS ({len(legacy_east)}): {legacy_east[:10]}"

    # 4. Graph BFS Electrical Continuity Gate: ZERO unpowered deng_1, ZERO orphan bunker_cable fragments!
    vis: set[tuple[int, int, int]] = set()
    q: deque[tuple[int, int, int]] = deque()
    for pp in panels:
        for dx in (-1, 0, 1):
            for dy in (0, 1, 2):
                for dz in (-1, 0, 1):
                    nb = (pp[0] + dx, pp[1] + dy, pp[2] + dz)
                    if nb in cables and nb not in vis:
                        vis.add(nb)
                        q.append(nb)
    while q:
        u = q.popleft()
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (u[0] + dx, u[1] + dy, u[2] + dz)
            if (nb in cables or nb in lamps) and nb not in vis:
                vis.add(nb)
                q.append(nb)
    unpowered_lamps = sorted(lamps - vis)
    orphan_cables = sorted(cables - vis)
    assert not unpowered_lamps, f"UNPOWERED deng_1 LAMPS ({len(unpowered_lamps)}): {unpowered_lamps}"
    assert not orphan_cables, f"ORPHAN/DISCONNECTED bunker_cable FRAGMENTS ({len(orphan_cables)}): {orphan_cables[:15]}"

    # 5. Assert exact single campfire & adequate lighting coverage
    prop_counts = Counter(p["id"] for p in wb.prop_log)
    assert prop_counts["sfz_gouhuo"] == 1, f"Expected exactly 1 outdoor campfire, got {prop_counts['sfz_gouhuo']}"
    assert prop_counts["deng_1"] >= 20, f"Expected >=20 deng_1 lights across S07+East Barn+S13, got {prop_counts['deng_1']}"
    assert prop_counts["dian_xiang_1"] + prop_counts["dian_xiang_6"] >= 5, "Expected >=5 electrical panels"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_all_own_bounds(wb)
    build_terrain_and_roads(wb)
    build_s07_grain_elevator(wb)
    build_east_barn(wb)
    build_s13_brick_mill_gallery(wb)
    build_zil130_grain_truck(wb, cx=-4156, z_tail=3513)
    build_sheltered_camp_corner(wb)
    light_stats = route_all_industrial_lighting_and_cables(wb)
    prop_stats = dress_interiors_and_yard(wb)
    assert_audit_clean(wb)
    wb.notes.append(f"Lights: {light_stats}, Props: {prop_stats}")
    return wb


# ---------------------------------------------------------------------------
# Standalone Preview World Staging (NEVER modifies saves/projecty-world!)
# ---------------------------------------------------------------------------

def write_preview_world(wb: StudioWorkbench, preview_dir: Path, source_world: Path):
    """Materialize a complete standalone readable preview world directory at `preview_dir`
    so `map_verify.py --world <preview_dir>` and `gpu_inspector.py --world <preview_dir>`
    can inspect the build + wide +40m surrounding context without touching `saves/projecty-world`.
    """
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_out = preview_dir / "region"
    reg_out.mkdir(parents=True, exist_ok=True)

    # Copy project_y_zones.json needed by WorldView
    zones_src = source_world / "project_y_zones.json"
    if zones_src.exists():
        shutil.copyfile(zones_src, preview_dir / "project_y_zones.json")

    # Copy all nearby +40m region MCA files first so wide context renders seamlessly
    for rx in (-9, -8):
        for rz in (6, 7):
            src_mca = source_world / "region" / f"r.{rx}.{rz}.mca"
            if src_mca.exists():
                shutil.copyfile(src_mca, reg_out / src_mca.name)

    # Stage modified chunks into preview_dir/region (leaves source_world 100% untouched!)
    paths, changes = stage_plan(wb, reg_out)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_out / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )
    print(f"PREVIEW_WORLD_WRITTEN: {preview_dir} (modified {len(paths)} region(s), {len(changes)} chunks, {len(wb.edits)} blocks)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world (coordinator only!)")
    parser.add_argument("--world", type=Path, default=WORLD_DEFAULT, help="Source world path")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Dry-run: materialize standalone preview world here")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on the built plan")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(args.world)
        wb = build_plan(view)
        try:
            prop_counts = Counter(p["id"] for p in wb.prop_log)
            print(
                f"PLANNED: edits={len(wb.edits)} bes={len(wb.bes)} "
                f"props={len(wb.prop_log)} features={dict(wb.features)}"
            )
            print("PROP_COUNTS:", json.dumps(dict(sorted(prop_counts.items())), ensure_ascii=False))
            write_preview_world(wb, args.preview_dir, args.world)
            if args.verify:
                from map_verify import print_verify_summary
                rep = wb.verify(VERIFY_BBOX, spec=VERIFY_SPEC, outdoor=True, check_hd=True)
                print_verify_summary(rep, limit=30)
                if rep["status"] != "PASS":
                    sys.exit(1)
        finally:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        world_path=args.world,
        backup_prefix="projecty-cordon-w1-elevator-",
        description="Cordon Wave 1 (06B): Grain Elevator Complex (S07, East Barn & S13)",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
