"""Wave 2 (09A) Full Architectural Rebuild of North Bunker DOT (S24) in Cordon.

Replaces the cramped, broken Stalwar pit shelter (which had a missing off-by-one East wall,
exposed emerald_block/oak_stairs, sealed north pocket, and 1-block furniture slaloms) with
an unmistakable two-tier Soviet Reinforced Concrete Hillside Machine-Gun DOT (ДОТ «Северный»):

  1. Monumental Sunken Concrete Entrance Trench & Footpath (X=-4180..-4166, Z=3215..3235):
     - Coherent worn dirt/gravel trail curving smoothly from the south clearing & west meadow
       onto a concrete entrance apron flanked by low sculpted sandbag cover.
     - FramedBlocks sloped concrete retaining wing walls blended into the hillside with
       single-layer framed_collapsible_block[grass_block] slopes (ZERO stacked grass slopes!).
     - Upper & lower heavy iron drainage grates (orange_concrete), wide 3-block concrete stairs
       descending smoothly from Y=78 down to Y=72, overhanging beveled concrete blast shield,
       and a 2-block-wide armored blast portal with an open steel bunker door (iron_door)
       hinged cleanly flush against the solid north concrete jamb.
  2. Sealed Lower Reinforced Concrete Bunker Chamber (X=-4165..-4155, Z=3215..3221, Y=71..76):
     - ALL 4 monolithic walls (including sealed East Wall X=-4155 + backing!) finished in
       100% HD STALKER_X256 concrete & muted bunker-green dado (ZERO emerald_block, oak_stairs,
       cobweb, quartz_block, green_terracotta, or black_concrete spam).
     - Spacious 10m x 5m x 4m interior with coffered concrete ceiling (Y=76), monolithic
       FramedBlocks transverse beams, >=2-3m unobstructed central circulation spine, East radio/
       command desk with properly oriented chair, field radio & medkit, North armory cabinet &
       wall-mounted medical cabinet facing into the room, South bunk & soldier gear locker, and
       tasteful military floor clutter.
  3. Integrated Old North Room — Ammo, Radio & Generator Alcove (X=-4164..-4159, Z=3211..3214):
     - Connected seamlessly via a wide 3-block chamfered concrete archway (X=-4163..-4161, Z=3215)
       with ZERO hidden dead pockets!
     - Houses backup bunker diesel generator, fuel jerrycan, starter battery, main Soviet
       electrical switchboard (dian_xiang_5), heavy reserve ammunition crates, and continuous
       raidpack:bunker_cable trunking feeding every ceiling deng_1 lamp (ZERO cable stubs!).
  4. Wide 2-Block Interior Staircase & Upper Armored Firing Casemate (X=-4162..-4148, Z=3221..3230):
     - Walkable 2-block-wide reinforced concrete staircase (7 steps, >=3.25m headroom) rising
       from the lower chamber (feet Y=72) directly into the upper hillside firing casemate
       (feet Y=79, ceiling Y=82) behind an iron_bars safety handrail.
     - 2-block-thick armored East & South firing fronts with REAL splayed beveled FramedBlocks
       firing embrasures (Амбразуры), sloped concrete blast sills, steel shutter lintels, and
       overhanging anti-grenade brow visors commanding an unobstructed line of fire east toward
       the Cordon highway (X=-4108) and southeast across the open clearing!
     - Mounted heavy machine gun (sfz_m_2hmg, calibrated raw_facing="west" aiming EAST) on a
       solid concrete firing table right behind the Main East Embrasure with clear gunner deck,
       plus a South-East Flank Observation/Firing Embrasure!
     - Heavy sloped monolithic FramedBlocks concrete roof dome (Y=83) with an armored concrete
       vent pipe hood (Y=83..85) and single-layer framed_collapsible_block[grass_block] earth
       camouflage berm seamlessly blending into the hillside beneath the existing hilltop spruces
       (preserving all tall spruce trees untouched — ZERO half-sliced floating leaves!).

Dry-run by default! Use --preview-dir <dir> [--verify] [--renders-dir <dir>] for isolated
testing & GPU inspection (NEVER modifies saves/projecty-world). Pass --apply ONLY under
coordinator lock with Minecraft closed.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
import json
import math
from pathlib import Path
import shutil
import sys

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT  # noqa: E402

# STRICT DISJOINT OWNERSHIP — NEVER place or modify any block outside these bounds!
ALLOWED_BOUNDS = (-4188, -4146, 70, 94, 3204, 3236)

# Verification bounding box (focuses on bunker, entrance trench, footpath & hillside casemate)
VERIFY_BBOX = (-4182, -4146, 70, 88, 3209, 3236)

# Real OUTSIDE entrances -> full interior tour targets for bidirectional physics verification!
VERIFY_SPEC = {
    "entrances": [
        [-4176, 78, 3233],  # Real outside footpath from south clearing
        [-4175, 78, 3217],  # Real outside concrete entrance apron
    ],
    "targets": [
        [-4175, 78, 3217],  # Entrance apron
        [-4167, 72, 3217],  # Lower entrance sump vestibule
        [-4163, 72, 3217],  # Lower chamber west
        [-4158, 72, 3218],  # Lower chamber east (standing in front of comms desk)
        [-4162, 72, 3213],  # Integrated North Ammo/Radio/Generator Alcove
        [-4164, 72, 3222],  # Interior staircase bottom landing
        [-4156, 79, 3223],  # Interior staircase top landing (Upper Casemate)
        [-4151, 79, 3226],  # Gunner standing spot directly behind East MG Embrasure
        [-4156, 79, 3227],  # Spotter standing spot behind SE Flank Embrasure
    ],
}

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:pink_tulip", "minecraft:vine",
}
TREE_TOKENS = ("_log", "_wood", "_leaves")

# Strict banned list inside our authored DOT (beyond arch_kit's global HD allowlist)
FORBIDDEN_IN_DOT = {
    "minecraft:emerald_block",
    "minecraft:oak_stairs",
    "minecraft:oak_slab",
    "minecraft:cobweb",
    "minecraft:quartz_block",
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:purple_wool",
    "minecraft:cyan_wool",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:glowstone",
    "minecraft:redstone_lamp",
    "framedblocks:framed_fence",
}


# ---------------------------------------------------------------------------
# FramedBlocks 9.4.3 Depth Helpers (face='up', 'down', 'north', 'south', 'west', 'east')
# ---------------------------------------------------------------------------

def up_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='up' corner order: (NW, SW, SE, NE)."""
    return (dw, dw, de, de)


def up_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='up' corner order: (NW, SW, SE, NE)."""
    return (dn, ds, ds, dn)


def down_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='down' corner order: (SW, NW, NE, SE)."""
    return (dw, dw, de, de)


def down_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='down' corner order: (SW, NW, NE, SE)."""
    return (ds, dn, dn, ds)


def north_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='north' (z = 1 - d/16) corner order: (TE, BE, BW, TW)."""
    return (de, de, dw, dw)


def south_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='south' (z = d/16) corner order: (TW, BW, BE, TE)."""
    return (dw, dw, de, de)


def west_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='west' (x = 1 - d/16) corner order: (TN, BN, BS, TS)."""
    return (dn, dn, ds, ds)


def east_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='east' (x = d/16) corner order: (TS, BS, BN, TN)."""
    return (ds, ds, dn, dn)


def _concrete_floor(x: int, y: int, z: int, *, wear: bool = False, salt: int = 241) -> str:
    """Coherent weathered bunker concrete floor (ZERO 1x1 checkerboard noise!)."""
    wave = math.sin(x * 0.31 + salt) * math.cos(z * 0.29 - salt * 0.7)
    if wear:
        return "clay" if wave > -0.15 else "smooth_stone"
    if wave > 0.58:
        return "clay"
    return "smooth_stone" if det_hash(x, y, z, salt) < 0.78 else "stone"


def _natural_ground_y(view: WorldView, x: int, z: int, y_hi: int = 86, y_lo: int = 70) -> int:
    for y in range(y_hi, y_lo - 1, -1):
        n = get(view.block((x, y, z)), "Name")
        if n in AIR or n in PLANTS or any(t in n for t in TREE_TOKENS):
            continue
        return y
    return y_lo


def _is_tree_block(name: str) -> bool:
    return any(t in name for t in TREE_TOKENS)


def _allow_work_zones(wb: StudioWorkbench):
    """Explicitly allow editing legacy Stalwar bunker/pit blocks & framed grass slopes,
    while keeping all living trees strictly protected!
    """
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(ALLOWED_BOUNDS[2], ALLOWED_BOUNDS[3] + 1):
                p = (x, y, z)
                n = get(wb.view.block(p), "Name", "")
                if n.startswith(("examplemod:", "raidpack:")) or n in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                # Legacy Stalwar horizontal timber logs roofing the old pit at X=-4170 & -4168, Y=79, Z=3214..3220
                if n in ("minecraft:spruce_log", "minecraft:spruce_wood") and y == 79 and x in (-4170, -4168) and 3214 <= z <= 3220:
                    wb.allow_protected.add(p)
                    continue
                # Never unlock living trees!
                if _is_tree_block(n):
                    continue
                wb.allow_protected.add(p)


def _clear_legacy_stalwar_artifacts(wb: StudioWorkbench):
    """Purge all legacy Stalwar pit logs, scattered sandbags, emerald_block, oak_stairs,
    framed_fence glowstone lamps, and old iron doors inside our bunker footprint.
    """
    # 1. Remove legacy Stalwar horizontal pit logs at X=-4170 & -4168, Y=79, Z=3214..3220
    for x in (-4170, -4168):
        for z in range(3214, 3221):
            if wb.name((x, 79, z)) in ("minecraft:spruce_log", "minecraft:spruce_wood"):
                wb.set_block(x, 79, z, "dirt")

    # 2. Remove scattered legacy Stalwar sponge sandbags around the old west pit (Y=78)
    for x in range(-4181, -4169):
        for z in range(3213, 3228):
            for y in (77, 78, 79):
                if wb.name((x, y, z)) == "minecraft:sponge":
                    wb.set_block(x, y, z, "air")

    # 3. Purge any legacy emerald_block / oak_stairs / oak_slab / cobweb / iron_door / framed_fence
    #    inside the entire bunker + north room footprint
    for x in range(-4176, -4153):
        for z in range(3210, 3226):
            for y in range(70, 79):
                n = wb.name((x, y, z))
                if n in (
                    "minecraft:emerald_block", "minecraft:oak_stairs", "minecraft:oak_slab",
                    "minecraft:cobweb", "minecraft:iron_door", "minecraft:sponge",
                    "framedblocks:framed_fence", "minecraft:cobblestone", "minecraft:stone_brick_stairs",
                ):
                    wb.set_block(x, y, z, "stone")


# ---------------------------------------------------------------------------
# PHASE 1: LOWER SEALED BUNKER CHAMBER & INTEGRATED NORTH ALCOVE
# ---------------------------------------------------------------------------

def build_lower_bunker_and_north_alcove(wb: StudioWorkbench):
    """Build 100% sealed lower reinforced concrete bunker (X=-4165..-4155, Z=3215..3221, Y=71..76)
    and cleanly integrated Old North Room ammo/radio/generator alcove (X=-4165..-4158, Z=3210..3215).
    """
    # 1A. MAIN LOWER CHAMBER SHELL:
    #     Interior air: X=-4165..-4156 (10m) x Z=3216..3220 (5m) x Y=72..75 (4m tall!)
    #     Walls: West X=-4166, East X=-4155 (100% SOLID + backing X=-4154!), North Z=3215, South Z=3221
    #     Floor slab: Y=71 (feet Y=72) | Solid 16/16 ceiling slab: Y=76 (4m overburden under spruces!)

    # Solidify outer backing behind East Wall (X=-4154) and under floor (Y=70) so ZERO voids remain!
    wb.fill(-4166, -4154, 70, 70, 3210, 3222, "stone")
    wb.fill(-4154, -4154, 71, 76, 3214, 3222, "stone")

    pilaster_xs = {-4166, -4164, -4160, -4155}
    for x in range(-4166, -4154):  # inclusive -4166..-4155!
        for z in range(3215, 3222):  # inclusive 3215..3221!
            on_ew = x in (-4166, -4155)
            on_ns = z in (3215, 3221)
            is_wall = on_ew or on_ns
            is_pilaster = (on_ew and z in (3215, 3218, 3221)) or (on_ns and x in pilaster_xs)

            # Floor Y=71
            if is_wall:
                wb.set_block(x, 71, z, "stone_bricks")
            else:
                in_path = (3217 <= z <= 3218) or (-4163 <= x <= -4161 and z == 3216) or (-4165 <= x <= -4164 and z >= 3218)
                wb.set_block(x, 71, z, _concrete_floor(x, 71, z, wear=in_path, salt=241))

            # Ceiling Y=76 (100% solid 16/16 coffered concrete deck)
            if is_wall or x in (-4164, -4160, -4156):
                wb.set_block(x, 76, z, "stone_bricks")
            else:
                wb.set_block(x, 76, z, "purple_glazed_terracotta")

            # Walls Y=72..75 or clear interior air
            for y in range(72, 76):
                if is_wall:
                    if is_pilaster:
                        mat = "magenta_wool" if y == 72 else "stone_bricks"
                    elif y == 72:
                        mat = "andesite"
                    elif y == 73:
                        # Subtle Soviet bunker-green dado on inner bay walls, precast concrete on west/east
                        mat = "lime_wool" if (on_ns and not on_ew) else "gray_wool"
                    elif y == 74:
                        mat = "gray_wool"
                    else:
                        mat = "stone_bricks"
                    wb.set_block(x, y, z, mat)
                else:
                    wb.set_block(x, y, z, "air")

    # Monolithic FramedBlocks transverse concrete ceiling beams at X=-4164 & X=-4156 (Y=75, depth=8 -> 3.5m headroom!)
    # Leaves X=-4163..-4157 open for uninterrupted overhead cable tray and deng_1 lamps!
    wb.build_monolithic_beam(axis="z", span_min=3216, span_max=3220, cross_coord=-4164, y_beam=75, material="stone_bricks", depth=8)
    wb.build_monolithic_beam(axis="z", span_min=3216, span_max=3220, cross_coord=-4156, y_beam=75, material="stone_bricks", depth=8)

    # Built-in technical wall panels & vents in Lower Chamber (flush in solid concrete walls!)
    # East wall radio/instrument console directly behind comms desk
    wb.set_block(-4155, 73, 3218, "orange_glazed_terracotta", facing="west")
    wb.set_block(-4155, 74, 3217, "dropper", facing="west", triggered="false")  # East exhaust vent
    wb.set_block(-4157, 74, 3221, "dropper", facing="north", triggered="false")  # South intake vent

    # 1B. INTEGRATED OLD NORTH ROOM (AMMO, RADIO & GENERATOR ALCOVE):
    #     Interior air: X=-4164..-4159 (6m) x Z=3211..3214 (4m) x Y=72..75 (4m tall!)
    #     Walls: West X=-4165, East X=-4158, North Z=3210, South partition Z=3215
    for x in range(-4165, -4157):  # inclusive -4165..-4158
        for z in range(3210, 3216):  # inclusive 3210..3215
            on_ew = x in (-4165, -4158)
            on_ns = z in (3210, 3215)
            is_wall = on_ew or on_ns
            is_corner = on_ew and on_ns

            # Don't clobber already-built Z=3215 wall outside -4165..-4158; refine Z=3215 where shared
            if z == 3215:
                continue

            wb.set_block(x, 71, z, "stone_bricks" if is_wall else _concrete_floor(x, 71, z, wear=(x in (-4162, -4161)), salt=249))
            wb.set_block(x, 76, z, "stone_bricks" if (is_wall or x == -4162) else "purple_glazed_terracotta")

            for y in range(72, 76):
                if is_wall:
                    if is_corner or (z == 3210 and x in (-4162, -4161)):
                        mat = "magenta_wool" if y == 72 else "stone_bricks"
                    elif y == 72:
                        mat = "andesite"
                    elif y == 73:
                        mat = "gray_wool"
                    else:
                        mat = "stone_bricks" if y == 75 else "smooth_stone"
                    wb.set_block(x, y, z, mat)
                else:
                    wb.set_block(x, y, z, "air")

    # Technical wall details inside North Alcove:
    # Soviet gauge/breaker insert & exhaust vent duct in North wall Z=3210
    wb.set_block(-4161, 73, 3210, "white_glazed_terracotta", facing="south")
    wb.set_block(-4162, 74, 3210, "dropper", facing="south", triggered="false")  # Generator exhaust vent!
    wb.set_block(-4163, 73, 3210, "light_gray_glazed_terracotta", facing="south")  # Breaker panel behind generator

    # 1C. WIDE 3-BLOCK FRAMED ARCHWAY CONNECTING LOWER CHAMBER <-> NORTH ALCOVE (Z=3215, X=-4163..-4161):
    #     Open Y=72..74 full 3m width, Y=75 central cable pass-through at X=-4162 with chamfered concrete haunches
    #     at X=-4163 & X=-4161 so the overhead bunker_cable tray runs continuously with ZERO break!
    for x in (-4163, -4162, -4161):
        wb.set_block(x, 71, 3215, "chiseled_stone_bricks")
        for y in (72, 73, 74):
            wb.set_block(x, y, 3215, "air")
    wb.set_block(-4162, 75, 3215, "air")  # Continuous ceiling tray pass-through directly under solid Y=76 slab!
    wb.put_collapsible((-4163, 75, 3215), "stone_bricks", "down", down_ew(16, 4))
    wb.put_collapsible((-4161, 75, 3215), "stone_bricks", "down", down_ew(4, 16))
    # Riveted steel jamb accents flanking the archway
    for y in (72, 73, 74, 75):
        wb.set_block(-4164, y, 3215, "redstone_ore" if y in (73, 74) else "stone_bricks")
        wb.set_block(-4160, y, 3215, "redstone_ore" if y in (73, 74) else "stone_bricks")


# ---------------------------------------------------------------------------
# PHASE 2: WIDE INTERIOR CONCRETE STAIRCASE & UPPER ARMORED FIRING CASEMATE
# ---------------------------------------------------------------------------

def build_staircase_and_upper_casemate(wb: StudioWorkbench):
    """Build walkable 2-block-wide concrete staircase (feet Y=72 -> Y=79) and the
    heavy Soviet Reinforced Concrete Armored Firing Casemate (Боевой каземат ДОТа)
    emerging out of the SE hillside at X=-4162..-4148, Z=3221..3230 (Y=78..85).
    """
    # 2A. LOWER-TO-UPPER INTERIOR STAIRCASE (Z=3222..3223, climbing W -> E from X=-4163 to X=-4157):
    #     Portal from Lower Chamber through Z=3221 at X=-4165..-4164 (2m wide x 3m tall, chamfered lintel)
    for x in (-4165, -4164):
        wb.set_block(x, 71, 3221, "chiseled_stone_bricks")
        for y in (72, 73, 74):
            wb.set_block(x, y, 3221, "air")
        wb.set_block(x, 75, 3221, "redstone_ore")
    wb.put_collapsible((-4165, 74, 3221), "stone_bricks", "down", down_ew(12, 0))
    wb.put_collapsible((-4164, 74, 3221), "stone_bricks", "down", down_ew(0, 12))

    # Bottom landing at X=-4165..-4164, Z=3222..3223 (floor Y=71, feet Y=72, ceiling Y=76)
    for x in (-4166, -4165, -4164):
        for z in (3221, 3222, 3223, 3224):
            if z == 3221 and x in (-4165, -4164):
                continue
            is_wall = (x == -4166) or (z in (3221, 3224))
            wb.set_block(x, 71, z, "stone_bricks" if is_wall else _concrete_floor(x, 71, z, wear=True, salt=255))
            wb.set_block(x, 76, z, "stone_bricks")
            for y in range(72, 76):
                if is_wall:
                    wb.set_block(x, y, z, "andesite" if y == 72 else ("gray_wool" if y == 73 else "stone_bricks"))
                else:
                    wb.set_block(x, y, z, "air")

    # 7 concrete steps climbing East (X=-4163..-4157, Z=3222..3223, stair Y=72..78)
    for i in range(7):
        sx = -4163 + i  # -4163 .. -4157
        sy = 72 + i     # 72 .. 78
        ceil_y = min(82, sy + 5)  # Steps 1-3 enclosed tunnel (ceil 77,78,79); Steps 4-7 open to casemate ceil Y=82!
        for z in (3221, 3222, 3223, 3224):
            if z in (3222, 3223):
                # Solid concrete stringer underneath each tread down to Y=71
                for fy in range(71, sy):
                    wb.set_block(sx, fy, z, "stone_bricks")
                wb.set_block(sx, sy, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
                # Generous headroom >= 3.25m above every step!
                for hy in range(sy + 1, ceil_y):
                    wb.set_block(sx, hy, z, "air")
                if ceil_y < 82:
                    wb.set_block(sx, ceil_y, z, "stone_bricks")
            else:
                # North & South concrete stairwell walls (keep Z=3224 open above Y=79 inside casemate for handrail!)
                top_w = ceil_y if (z == 3221 or sx <= -4162) else 78
                for wy in range(71, top_w + 1):
                    if z == 3221 and wy <= 76 and sx >= -4165:
                        # Preserve Lower Chamber interior wall finish on Z=3221!
                        continue
                    wb.set_block(sx, wy, z, "andesite" if wy <= 72 else ("gray_wool" if wy in (74, 75, 79, 80) else "stone_bricks"))

    # 2B. UPPER ARMORED FIRING CASEMATE SHELL (Боевой каземат ДОТа):
    #     Exterior footprint: X=-4162..-4148 (15m E-W), Z=3221..3230 (10m N-S)
    #     Interior air:       X=-4161..-4150 (12m E-W), Z=3222..3228 (7m N-S), Y=79..81 (3.0m clear!)
    #     Floor slab: Y=78 (feet Y=79) | Solid 16/16 ceiling slab: Y=82 | Monolithic dome cap: Y=83
    #     2-BLOCK THICK ARMORED FIRING WALLS on East (X=-4149..-4148) & South (Z=3229..3230)!
    cx0, cx1 = -4162, -4148
    cz0, cz1 = 3221, 3230

    # Solid concrete foundation footing down to Y=75 underneath entire casemate perimeter & floor (ZERO floating!)
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            is_stair_col = (-4162 <= x <= -4157 and z in (3222, 3223))
            if is_stair_col:
                continue
            for y in range(75, 79):
                if z == 3221 and y <= 76 and x <= -4155:
                    continue  # Preserve Lower Chamber south wall finish
                if y == 78:
                    in_int = (cx0 < x < -4149) and (cz0 < z < 3229)
                    if in_int:
                        in_walk = (-4156 <= x <= -4151 and 3223 <= z <= 3227)
                        wb.set_block(x, 78, z, _concrete_floor(x, 78, z, wear=in_walk, salt=263))
                    else:
                        wb.set_block(x, 78, z, "magenta_wool" if (x in (cx0, cx1) or z in (cz0, cz1)) else "stone_bricks")
                else:
                    # Deep grounded footing
                    if x in (cx0, cx1, cx1 - 1) or z in (cz0, cz1, cz1 - 1) or y == 77:
                        wb.set_block(x, y, z, "andesite" if y <= 76 else "magenta_wool")

    # Casemate Walls Y=79..81 + Solid Ceiling Slab Y=82
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            on_w = (x == cx0)
            on_e = (x in (-4149, -4148))  # 2-block-thick armored East firing front!
            on_n = (z == cz0)
            on_s = (z in (3229, 3230))    # 2-block-thick armored South firing front!
            is_wall = on_w or on_e or on_n or on_s
            is_corner_pier = (x in (cx0, -4149, -4148)) and (z in (cz0, 3229, 3230))
            is_stair_void = (-4161 <= x <= -4157 and z in (3222, 3223))

            # Solid 16/16 ceiling deck at Y=82
            in_int_ceil = (cx0 < x < -4149) and (cz0 < z < 3229)
            if in_int_ceil and x not in (-4157, -4153):
                wb.set_block(x, 82, z, "purple_glazed_terracotta")
            else:
                wb.set_block(x, 82, z, "stone_bricks")

            for y in (79, 80, 81):
                if is_wall:
                    if is_corner_pier:
                        mat = "magenta_wool" if y == 79 else "stone_bricks"
                    elif y == 79:
                        # Coherent heavy 2x2 Soviet concrete plinth belt on ALL exposed exterior walls (E/S/W);
                        # muted Soviet bunker-green dado ONLY on the buried North inner wall (Z=3221)!
                        mat = "lime_wool" if (on_n and not (on_w or on_e)) else ("magenta_wool" if (x in (cx0, cx1) or z == cz1) else "stone_bricks")
                    elif y == 80:
                        mat = "lime_wool" if (on_n and not (on_w or on_e)) else "gray_wool"
                    else:
                        mat = "stone_bricks"
                    wb.set_block(x, y, z, mat)
                elif not is_stair_void:
                    wb.set_block(x, y, z, "air")

    # Monolithic FramedBlocks transverse concrete ceiling ribs in Upper Casemate (Y=81, depth=6 -> 3.62m headroom!)
    # Positioned clear of ceiling cable (X=-4154..-4151, Z=3222..3226) and deng_1 lamps!
    wb.build_monolithic_beam(axis="z", span_min=3222, span_max=3228, cross_coord=-4158, y_beam=81, material="stone_bricks", depth=6)
    wb.build_monolithic_beam(axis="z", span_min=3222, span_max=3228, cross_coord=-4150, y_beam=81, material="stone_bricks", depth=6)

    # Chamfered outer SE armored concrete corner (X=-4148, Z=3230) so DOT has hexagonal/fortified Soviet silhouette!
    for y in (78, 79, 80, 81):
        wb.put_collapsible((-4148, y, 3230), "stone_bricks", "east", east_ns(16, 4))
    # Subtle exterior concrete vertical pilasters on East & South armored faces for sculptural depth
    for y in (79, 80, 81):
        wb.set_block(-4148, y, 3223, "stone_bricks")
        wb.set_block(-4148, y, 3228, "stone_bricks")
        wb.set_block(-4159, y, 3230, "stone_bricks")
        wb.set_block(-4152, y, 3230, "stone_bricks")

    # Stairwell Safety Handrail (iron_bars at Y=79 along Z=3224, X=-4161..-4157) — prevents falling into stairs!
    for hx in range(-4161, -4156):
        wb.set_block(
            hx, 79, 3224, "iron_bars",
            north="false", south="false",
            west="true" if hx > -4161 else "true",
            east="true" if hx < -4157 else "false",
            waterlogged="false",
        )
    # Concrete safety newel post at the east end of the handrail (-4157, 79, 3224) capped nicely? No, iron_bars connects cleanly into West wall X=-4162!

    # Built-in Upper Casemate Soviet Electrical Breaker Panel in North wall Z=3221 at top of stairs!
    wb.set_block(-4154, 80, 3221, "light_gray_glazed_terracotta", facing="south")
    wb.set_block(-4152, 80, 3221, "dropper", facing="south", triggered="false")  # Upper casemate exhaust vent!

    # 2C. REAL SPLAYED BEVELED FIRING EMBRASURES (АМБРАЗУРЫ)!
    #     1) MAIN EAST MACHINE-GUN EMBRASURE (X=-4149..-4148, Z=3225..3226, Y=80; cheeks Z=3224 & Z=3227)
    #        Clear line of fire EAST (+X) directly down the tree-free Z=3225..3228 corridor to the highway!
    for z in (3225, 3226):
        # Inner steel-framed firing sill (-4149, 79) & open port (-4149..-4148, 80)
        wb.set_block(-4149, 79, z, "redstone_ore")
        wb.set_block(-4149, 80, z, "air")
        wb.set_block(-4148, 80, z, "air")
        # Outer sloped concrete blast sill (-4148, 79): 15/16 inside -> 8/16 outside
        wb.put_collapsible((-4148, 79, z), "stone_bricks", "up", up_ew(15, 8))
        # Armored steel inner shutter header (-4149, 81) + beveled overhanging brow (-4148, 81)
        wb.set_block(-4149, 81, z, "redstone_ore")
        wb.put_collapsible((-4148, 81, z), "stone_bricks", "down", down_ew(16, 10))
    # Continuous 2-block-deep splayed funnel cheeks at Z=3224 (North cheek) and Z=3227 (South cheek), Y=80!
    # North cheek (Z=3224): solid concrete fills north side, face='south' tapers 16 -> 8 (X=-4149) -> 2 (X=-4148)!
    wb.put_collapsible((-4149, 80, 3224), "stone_bricks", "south", south_ew(16, 8))
    wb.put_collapsible((-4148, 80, 3224), "stone_bricks", "south", south_ew(8, 2))
    wb.put_collapsible((-4148, 79, 3224), "stone_bricks", "up", up_ew(16, 11))
    wb.put_collapsible((-4148, 81, 3224), "stone_bricks", "down", down_ew(16, 12))
    # South cheek (Z=3227): solid concrete fills south side, face='north' tapers 16 -> 8 (X=-4149) -> 2 (X=-4148)!
    wb.put_collapsible((-4149, 80, 3227), "stone_bricks", "north", north_ew(16, 8))
    wb.put_collapsible((-4148, 80, 3227), "stone_bricks", "north", north_ew(8, 2))
    wb.put_collapsible((-4148, 79, 3227), "stone_bricks", "up", up_ew(16, 11))
    wb.put_collapsible((-4148, 81, 3227), "stone_bricks", "down", down_ew(16, 12))

    # Solid concrete Heavy Machine-Gun Firing Table right behind Main East Embrasure!
    # Supports sfz_m_2hmg at (-4150, 80, 3226) aiming EAST (+X) into (-4149, 80, 3226),
    # with sleek lower 10/16 beveled concrete ammunition shelf beside it at (-4150, 79, 3225)!
    wb.set_block(-4150, 79, 3226, "stone_bricks")
    wb.put_collapsible((-4150, 79, 3225), "stone_bricks", "up", (10, 10, 10, 10))

    #     2) SECONDARY SOUTH-EAST FLANK EMBRASURE (Z=3229..3230, X=-4156..-4155, Y=80; cheeks X=-4157 & X=-4154)
    #        Overlooks the open southern clearing & trail approach!
    for x in (-4156, -4155):
        wb.set_block(x, 79, 3229, "redstone_ore")
        wb.set_block(x, 80, 3229, "air")
        wb.set_block(x, 80, 3230, "air")
        wb.put_collapsible((x, 79, 3230), "stone_bricks", "up", up_ns(15, 8))
        wb.set_block(x, 81, 3229, "redstone_ore")
        wb.put_collapsible((x, 81, 3230), "stone_bricks", "down", down_ns(16, 10))
    # Continuous 2-block-deep splayed funnel cheeks at X=-4157 (West cheek) and X=-4154 (East cheek), Y=80!
    wb.put_collapsible((-4157, 80, 3229), "stone_bricks", "east", east_ns(16, 8))
    wb.put_collapsible((-4157, 80, 3230), "stone_bricks", "east", east_ns(8, 2))
    wb.put_collapsible((-4157, 79, 3230), "stone_bricks", "up", up_ns(16, 11))
    wb.put_collapsible((-4157, 81, 3230), "stone_bricks", "down", down_ns(16, 12))

    wb.put_collapsible((-4154, 80, 3229), "stone_bricks", "west", west_ns(16, 8))
    wb.put_collapsible((-4154, 80, 3230), "stone_bricks", "west", west_ns(8, 2))
    wb.put_collapsible((-4154, 79, 3230), "stone_bricks", "up", up_ns(16, 11))
    wb.put_collapsible((-4154, 81, 3230), "stone_bricks", "down", down_ns(16, 12))

    # Concrete spotter/rifleman firing bench inside SE embrasure (Z=3228, X=-4156..-4155, Y=79)
    wb.put_collapsible((-4156, 79, 3228), "stone_bricks", "up", (11, 11, 11, 11))
    wb.put_collapsible((-4155, 79, 3228), "stone_bricks", "up", (11, 11, 11, 11))

    # 2D. OVERHANGING ANTI-GRENADE CONCRETE BROW VISOR (Y=82) + MONOLITHIC SLOPED ROOF DOME (Y=83)
    #     Cantilevered beveled concrete brow projecting 1 block East (X=-4147) & South (Z=3231) at Y=82!
    for z in range(cz0 + 1, cz1 + 1):
        wb.put_collapsible((-4147, 82, z), "stone_bricks", "down", down_ew(16, 5))
    for x in range(cx0 + 1, cx1 + 1):
        wb.put_collapsible((x, 82, 3231), "stone_bricks", "down", down_ns(16, 5))
    # SE brow corner bevel (-4147, 82, 3231)
    wb.put_collapsible((-4147, 82, 3231), "stone_bricks", "down", (4, 16, 4, 4))

    # Heavy Sloped Monolithic Reinforced Concrete Roof Dome Cap (Y=83, X=-4162..-4148, Z=3221..3230)
    # Strictly <= Y=83.8 so ZERO spruce leaves at Y>=84 are ever touched!
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            on_w = (x == cx0)
            on_e = (x == cx1)
            on_n = (z == cz0)
            on_s = (z == cz1)
            if not (on_w or on_e or on_n or on_s):
                # Inner concrete dome crown — slight weathered chamfered rise on inner core, grass camo on NW!
                in_nw_camo = (x <= -4156 and z <= 3224) or (x <= -4159 and z <= 3226)
                if in_nw_camo:
                    # Single-layer grass camouflage berm draping smoothly onto NW shoulder of DOT roof!
                    d_n = 10 if z <= 3223 else 7
                    d_s = 7 if z <= 3223 else 4
                    wb.put_collapsible((x, 83, z), "grass_block", "up", up_ns(d_n, d_s))
                else:
                    # Heavy weathered monolithic concrete dome slab (12/16..15/16)
                    in_core = (-4158 <= x <= -4151 and 3224 <= z <= 3227)
                    d_h = 15 if in_core else 12
                    mat = "gray_wool" if (x + z) % 3 == 0 else "stone_bricks"
                    wb.put_collapsible((x, 83, z), mat, "up", (d_h, d_h, d_h, d_h))
            else:
                # Seamless 4-corner beveled concrete armor eaves (12/16 inner -> 3/16 outer lip)
                in_nw_edge = (on_n and x <= -4155) or (on_w and z <= 3226)
                mat = "grass_block" if in_nw_edge else "stone_bricks"
                nw = 3 if (on_n or on_w) else 12
                sw = 3 if (on_s or on_w) else 12
                se = 3 if (on_s or on_e) else 12
                ne = 3 if (on_n or on_e) else 12
                wb.put_collapsible((x, 83, z), mat, "up", (nw, sw, se, ne))

    # 2E. ARMORED SOVIET CONCRETE VENT PIPE HOOD ON CASEMATE ROOF (-4157, 83..85, 3226)
    #     Well clear of all spruce crowns (spruce leaves are Z<=3224!) — unmistakable bunker silhouette!
    wb.set_block(-4157, 83, 3226, "stone_bricks")  # Concrete collar anchored directly to Y=82 slab!
    wb.set_block(-4157, 84, 3226, "dropper", facing="east", triggered="false")  # Recessed intake/exhaust louver!
    wb.put_collapsible((-4157, 85, 3226), "cyan_terracotta", "up", (5, 5, 5, 5))  # Weathered steel mushroom rain cap!
    # Low beveled concrete apron collar around vent base at Y=83
    wb.put_collapsible((-4158, 83, 3226), "stone_bricks", "up", up_ew(12, 16))
    wb.put_collapsible((-4156, 83, 3226), "stone_bricks", "up", up_ew(16, 12))

    # 2F. BATTERED CONCRETE PLINTH SKIRTS AROUND EXPOSED EAST & SOUTH CASEMATE BASES (Y=78)
    #     With solid stone/dirt base directly at Y=77 underneath every single plinth block!
    for z in range(cz0 + 1, cz1 + 1):
        wb.set_block(-4147, 77, z, "stone")
        wb.put_collapsible((-4147, 78, z), "stone_bricks", "up", up_ew(14, 2))
    for x in range(cx0, cx1 + 1):
        wb.set_block(x, 77, 3231, "stone")
        wb.put_collapsible((x, 78, 3231), "stone_bricks", "up", up_ns(14, 2))
    # SE battered plinth corner (-4147, 78, 3231)
    wb.set_block(-4147, 77, 3231, "stone")
    wb.put_collapsible((-4147, 78, 3231), "stone_bricks", "up", (10, 2, 2, 2))


# ---------------------------------------------------------------------------
# PHASE 3: MONUMENTAL SUNKEN CONCRETE ENTRANCE TRENCH, DOOR & FOOTPATH
# ---------------------------------------------------------------------------

def build_entrance_trench_and_footpath(wb: StudioWorkbench):
    """Build sunken Soviet concrete entrance trench (X=-4174..-4166, Z=3215..3219),
    overhanging blast shield visor, open iron bunker door hinged cleanly against solid north jamb,
    drainage grates, sculpted sandbag cover, and clean worn footpath out to the clearing!
    """
    # 3A. SUNKEN CONCRETE ENTRANCE TRENCH & 6-STEP STAIRCASE (X=-4174..-4167, Z=3216..3218):
    #     Entry concrete apron at X=-4175..-4174 (floor Y=77, feet Y=78)
    for x in (-4175, -4174):
        for z in (3216, 3217, 3218):
            wb.set_block(x, 76, z, "stone")
            # Heavy rusted iron drainage grate across trench mouth at X=-4174!
            wb.set_block(x, 77, z, "orange_concrete" if x == -4174 else "smooth_stone")
            for ay in range(78, 82):
                if not _is_tree_block(wb.name((x, ay, z))):
                    wb.set_block(x, ay, z, "air")

    # 6 wide reinforced concrete steps descending West -> East (X=-4173..-4168, stair Y=77..72)
    for i in range(6):
        sx = -4173 + i  # -4173 .. -4168
        sy = 77 - i     # 77 .. 72
        for z in (3216, 3217, 3218):
            for fy in range(71, sy):
                wb.set_block(sx, fy, z, "stone_bricks")
            wb.set_block(sx, sy, z, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
            top_clear = 81 if sx <= -4171 else (78 if sx == -4170 else (77 if sx == -4169 else 76))
            for ay in range(sy + 1, top_clear):
                if not _is_tree_block(wb.name((sx, ay, z))):
                    wb.set_block(sx, ay, z, "air")

    # Lower drainage sump vestibule at X=-4167, Z=3216..3218 (floor Y=71 grate, feet Y=72, ceiling Y=76!)
    for z in (3216, 3217, 3218):
        wb.set_block(-4167, 70, z, "stone")
        wb.set_block(-4167, 71, z, "orange_concrete")  # Heavy rusted sump drainage grate before blast door!
        for ay in (72, 73, 74, 75):
            wb.set_block(-4167, ay, z, "air")
        wb.set_block(-4167, 76, z, "stone_bricks")

    # 3B. CONCRETE RETAINING WING WALLS (Z=3215 & Z=3219, X=-4175..-4167) WITH SLOPED COPINGS!
    #     Rise cleanly from apron (Y=78 at X=-4175) up to portal headwall (Y=80 at X=-4168..-4166)
    for z_wall in (3215, 3219):
        for x in range(-4175, -4166):  # -4175 .. -4167
            # Solid concrete footing down to Y=71
            top_full = 77 if x <= -4174 else (78 if x <= -4171 else 79)
            for y in range(71, top_full + 1):
                if y <= 73:
                    mat = "andesite"
                elif y == top_full:
                    mat = "stone_bricks"
                else:
                    mat = "gray_wool" if (x + y) % 2 == 0 else "stone_bricks"
                wb.set_block(x, y, z_wall, mat)
            # Continuous FramedBlocks sloped concrete coping cap!
            if x == -4175:
                wb.put_collapsible((x, 78, z_wall), "stone_bricks", "up", up_ew(4, 10))
            elif x == -4174:
                wb.put_collapsible((x, 78, z_wall), "stone_bricks", "up", up_ew(10, 16))
            elif x == -4173:
                wb.put_collapsible((x, 79, z_wall), "stone_bricks", "up", up_ew(4, 9))
            elif x == -4172:
                wb.put_collapsible((x, 79, z_wall), "stone_bricks", "up", up_ew(9, 13))
            elif x == -4171:
                wb.put_collapsible((x, 79, z_wall), "stone_bricks", "up", up_ew(13, 16))
            elif x == -4170:
                wb.put_collapsible((x, 80, z_wall), "stone_bricks", "up", up_ew(6, 12))
            elif x == -4169:
                wb.put_collapsible((x, 80, z_wall), "stone_bricks", "up", up_ew(12, 16))
            else:
                wb.set_block(x, 80, z_wall, "stone_bricks")

    # 3C. OVERHANGING CONCRETE BLAST SHIELD / PORTAL VISOR (X=-4170..-4166, Z=3215..3219, Y=77..80):
    #     Cantilevered beveled concrete brow overhanging the stairwell with >=3.25m stair headroom!
    for z in (3216, 3217, 3218):
        # X=-4170: cantilevered beveled visor soffit at Y=78, solid brow at Y=79, sloped cap at Y=80!
        wb.put_collapsible((-4170, 78, z), "stone_bricks", "down", down_ew(6, 16))
        wb.set_block(-4170, 79, z, "stone_bricks")
        wb.put_collapsible((-4170, 80, z), "stone_bricks", "up", up_ew(6, 12))
        # X=-4169: solid concrete portal roof Y=77..79, sloped grass-blended concrete top Y=80
        wb.set_block(-4169, 77, z, "stone_bricks")
        wb.set_block(-4169, 78, z, "stone_bricks")
        wb.set_block(-4169, 79, z, "dirt")
        wb.put_collapsible((-4169, 80, z), "grass_block", "up", up_ew(12, 16))
        # X=-4168..-4166: full concrete overburden roof Y=76..78 + dirt Y=79 + grass Y=80 flush with hillside!
        for x in (-4168, -4167, -4166):
            wb.set_block(x, 76, z, "stone_bricks")
            wb.set_block(x, 77, z, "stone_bricks")
            wb.set_block(x, 78, z, "dirt")
            wb.set_block(x, 79, z, "dirt")
            wb.set_block(x, 80, z, "grass_block")
    # Portal brow subtle concrete rib at X=-4170, Y=79 across Z=3215..3219
    wb.set_block(-4170, 79, 3215, "magenta_wool")
    wb.set_block(-4170, 79, 3219, "magenta_wool")

    # 3D. MONUMENTAL BLAST DOOR PORTAL AT X=-4166 (Z=3216..3217 OPEN, SOLID JAMB AT Z=3215 & Z=3218):
    #     2-block-wide doorway (Y=72..74), chamfered concrete header, subtle hazard threshold,
    #     and ONE open steel bunker door (iron_door) hinged cleanly FLUSH against solid north jamb Z=3215!
    for z in (3216, 3217):
        wb.set_block(-4166, 71, z, "emerald_ore")  # Yellow-black military blast-door threshold strip!
        for y in (72, 73, 74):
            wb.set_block(-4166, y, z, "air")
        wb.set_block(-4166, 75, z, "redstone_ore")  # Riveted steel blast-door lintel!
    wb.put_collapsible((-4166, 74, 3216), "stone_bricks", "down", down_ns(12, 0))
    wb.put_collapsible((-4166, 74, 3217), "stone_bricks", "down", down_ns(0, 12))
    # Solid steel-reinforced door jambs at Z=3215 and Z=3218
    for zj in (3215, 3218):
        for y in (72, 73, 74, 75):
            wb.set_block(-4166, y, zj, "redstone_ore" if y in (72, 73) else "stone_bricks")
    # Open heavy steel bunker door hinged cleanly against solid north jamb (-4166, 72..73, 3215)!
    # facing='east', hinge='left', open='true' folds the door leaf FLAT against the NORTH side (Z=3215)!
    wb.set_block(-4166, 72, 3216, "iron_door", facing="east", half="lower", hinge="left", open="true", powered="false")
    wb.set_block(-4166, 73, 3216, "iron_door", facing="east", half="upper", hinge="left", open="true", powered="false")

    # 3E. WORN DIRT & GRAVEL ACCESS FOOTPATH CURVING FROM ENTRANCE APRON OUT TO SOUTH CLEARING!
    #     Wide 3m clean footpath: X=-4176..-4174 at entrance Z=3217, curving gently SW->S->SE through
    #     the tree-free meadow (Z=3218..3236) — ZERO obstructions, ZERO 1x1 noise!
    trail_waypoints = [
        (-4175.5, 3217.5),
        (-4178.0, 3218.5),
        (-4178.5, 3221.5),
        (-4177.0, 3225.0),
        (-4175.5, 3229.0),
        (-4174.5, 3233.0),
        (-4172.0, 3236.0),
    ]
    for x in range(-4181, -4168):
        for z in range(3215, 3237):
            # Compute min distance to polyline segments
            best_d = 99.0
            for (ax, az), (bx, bz) in zip(trail_waypoints, trail_waypoints[1:]):
                vx, vz = bx - ax, bz - az
                l2 = vx * vx + vz * vz
                t = max(0.0, min(1.0, ((x + 0.5 - ax) * vx + (z + 0.5 - az) * vz) / l2))
                d = math.hypot(x + 0.5 - (ax + vx * t), z + 0.5 - (az + vz * t))
                best_d = min(best_d, d)
            if best_d > 2.2:
                continue
            # Never overwrite concrete trench/apron or tree trunks!
            if -4175 <= x <= -4166 and 3215 <= z <= 3219:
                continue
            gy = _natural_ground_y(wb.view, x, z)
            if gy < 76 or gy > 79:
                continue
            # Preserve any existing tree trunks/canopies
            if any(_is_tree_block(wb.name((x, ty, z))) for ty in range(gy, gy + 4)):
                continue
            # Smoothly grade trail surface to Y=77 (matching natural meadow!)
            target_y = 77
            wb.set_block(x, target_y - 1, z, "dirt")
            wave = math.sin(x * 0.42 + z * 0.37)
            if best_d <= 1.25:
                mat = "gravel" if wave > 0.2 else ("cobblestone" if (x >= -4178 and z <= 3221 and wave < -0.35) else "coarse_dirt")
            else:
                mat = "coarse_dirt" if wave > -0.2 else "grass_block"
            wb.set_block(x, target_y, z, mat)
            for ay in range(target_y + 1, target_y + 4):
                if wb.name((x, ay, z)) not in AIR and not _is_tree_block(wb.name((x, ay, z))):
                    wb.set_block(x, ay, z, "air")

    # Compact utility pad just north of entrance apron (-4175, 77, 3214) for technical drum
    wb.set_block(-4175, 76, 3214, "dirt")
    wb.set_block(-4175, 77, 3214, "coarse_dirt")
    for ay in (78, 79, 80):
        if not _is_tree_block(wb.name((-4175, ay, 3214))):
            wb.set_block(-4175, ay, 3214, "air")

    # 3F. COMPACT SANDBAG COVER GUARDING THE SOUTH FLANK OF THE ENTRANCE TRENCH (X=-4176..-4173, Z=3220..3221)
    #     Strictly south of the apron (never blocking the footpath at X=-4178 or entrance at Z=3216..3218!)
    for sx, sz in ((-4175, 3220), (-4174, 3220), (-4173, 3220), (-4175, 3221)):
        wb.set_block(sx, 77, sz, "coarse_dirt")
        wb.set_block(sx, 78, sz, "sponge")
    wb.put_collapsible((-4174, 79, 3220), "sponge", "up", (7, 7, 7, 7))
    wb.put_collapsible((-4173, 79, 3220), "sponge", "up", (5, 5, 5, 5))


# ---------------------------------------------------------------------------
# PHASE 4: SINGLE-LAYER HILLSIDE TERRAIN BLENDING & GLACIS SIGHTLINE GRADING
# ---------------------------------------------------------------------------

def _sample_surface_top(wb: StudioWorkbench, x: int, z: int) -> float:
    """Return exact continuous top-surface elevation (in float blocks) of terrain at (x, z)."""
    from scene_assets import framed_collapsible_y_span
    for y in range(85, 70, -1):
        p = (x, y, z)
        n = wb.name(p)
        if n in AIR or n in PLANTS or _is_tree_block(n):
            continue
        if n == "framedblocks:framed_collapsible_block":
            be = wb.bes.get(p) if p in wb.edits else wb.view.entities.get(p)
            _y0, y1 = framed_collapsible_y_span(be, 0.5, 0.5)
            return y + y1
        return float(y + 1)
    return 77.0


def _solve_single_layer_grass_patch(
    wb: StudioWorkbench,
    x0: int, x1: int, z0: int, z1: int,
    *,
    fixed_verts: dict[tuple[int, int], float] | None = None,
    min_cell_h: dict[tuple[int, int], float] | None = None,
    skip_cells: set[tuple[int, int]] | None = None,
    protect_under: dict[tuple[int, int], int] | None = None,
):
    """True continuous vertex-shared single-layer FramedBlocks grass terrain solver (SKILL.md §4).

    Computes a C0-continuous harmonic height field on shared grid vertices (vx, vz), clamps
    every cell span <= 14/16 so ONE framed_collapsible_block[grass_block] per column meets
    all 4 neighbors at exact 0/16 seam (ZERO exposed brown earth sawtooth, ZERO stacked grass!).
    """
    fixed_verts = dict(fixed_verts or {})
    min_cell_h = min_cell_h or {}
    skip_cells = skip_cells or set()
    protect_under = protect_under or {}

    # Sample untouched boundary heights around perimeter of [x0..x1] x [z0..z1]
    H: dict[tuple[int, int], float] = {}
    for vx in range(x0, x1 + 2):
        for vz in range(z0, z1 + 2):
            if (vx, vz) in fixed_verts:
                H[(vx, vz)] = fixed_verts[(vx, vz)]
                continue
            on_edge = vx in (x0, x1 + 1) or vz in (z0, z1 + 1)
            # Average heights of touching outside cells for perimeter vertices
            samples = []
            for cx in (vx - 1, vx):
                for cz in (vz - 1, vz):
                    in_patch = (x0 <= cx <= x1 and z0 <= cz <= z1) and (cx, cz) not in skip_cells
                    if not in_patch:
                        samples.append(_sample_surface_top(wb, cx, cz))
            if on_edge and samples:
                H[(vx, vz)] = sum(samples) / len(samples)
                fixed_verts[(vx, vz)] = H[(vx, vz)]
            else:
                H[(vx, vz)] = _sample_surface_top(wb, min(x1, vx), min(z1, vz))

    # Harmonic Laplacian smoothing + Lipschitz slope clamp (<= 0.75m/cell) so single-layer always holds!
    for _ in range(70):
        for vx in range(x0, x1 + 2):
            for vz in range(z0, z1 + 2):
                if (vx, vz) in fixed_verts:
                    continue
                nbrs = [H[(vx + dx, vz + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (vx + dx, vz + dz) in H]
                if nbrs:
                    val = sum(nbrs) / len(nbrs)
                    # Respect underground roof clearance constraints
                    for cx in (vx - 1, vx):
                        for cz in (vz - 1, vz):
                            if (cx, cz) in min_cell_h:
                                val = max(val, min_cell_h[(cx, cz)])
                    H[(vx, vz)] = val

    # Quantize to 1/16 block steps and iteratively clamp every adjacent vertex pair <= 12/16
    Q: dict[tuple[int, int], int] = {k: int(round(v * 16.0)) for k, v in H.items()}
    for _ in range(25):
        for vx in range(x0, x1 + 2):
            for vz in range(z0, z1 + 2):
                if (vx, vz) in fixed_verts:
                    continue
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nb = (vx + dx, vz + dz)
                    if nb not in Q:
                        continue
                    diff = Q[(vx, vz)] - Q[nb]
                    if diff > 12:
                        Q[(vx, vz)] = Q[nb] + 12
                    elif diff < -12:
                        Q[(vx, vz)] = Q[nb] - 12

    # Materialize STRICTLY ONE grass surface block per column (x, z)!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x, z) in skip_cells:
                continue
            if any(_is_tree_block(wb.name((x, ty, z))) for ty in range(77, 84)):
                continue
            nw = Q[(x, z)]
            sw = Q[(x, z + 1)]
            se = Q[(x + 1, z + 1)]
            ne = Q[(x + 1, z)]
            hi = max(nw, sw, se, ne)
            lo = min(nw, sw, se, ne)
            # Pick single integer block layer L such that [16*L, 16*(L+1)] covers all 4 corners as closely as possible
            L = (hi - 1) // 16
            if hi - lo > 16:
                lo_clamp = 16 * L
                nw = max(lo_clamp, min(16 * (L + 1), nw))
                sw = max(lo_clamp, min(16 * (L + 1), sw))
                se = max(lo_clamp, min(16 * (L + 1), se))
                ne = max(lo_clamp, min(16 * (L + 1), ne))
            dnw, dsw, dse, dne = (nw - 16 * L, sw - 16 * L, se - 16 * L, ne - 16 * L)
            dnw = max(0, min(16, dnw))
            dsw = max(0, min(16, dsw))
            dse = max(0, min(16, dse))
            dne = max(0, min(16, dne))
            if max(dnw, dsw, dse, dne) == 0:
                L -= 1
                dnw = dsw = dse = dne = 16

            # Clear ALL blocks above single surface layer L (eliminates double-stacked grass!)
            for ay in range(L + 1, 84):
                if not _is_tree_block(wb.name((x, ay, z))):
                    wb.set_block(x, ay, z, "air")
            # Fill solid dirt under layer L down to protected underground roof or Y=76
            y_min_fill = protect_under.get((x, z), 76)
            for dy in range(y_min_fill, L):
                wb.set_block(x, dy, z, "dirt")
            # Place single grass block or collapsible slope at Y=L
            if dnw == 16 and dsw == 16 and dse == 16 and dne == 16:
                wb.set_block(x, L, z, "grass_block")
            else:
                wb.put_collapsible((x, L, z), "grass_block", "up", (dnw, dsw, dse, dne))


def blend_hillside_and_glacis(wb: StudioWorkbench):
    """Smoothly blend the DOT casemate, entrance wing walls, and East/SE firing glacis
    into the surrounding hillside using our TRUE continuous vertex-shared single-layer
    FramedBlocks grass solver (ZERO brown earth sawtooth, ZERO stacked grass, ZERO pinches!).
    """
    # 4A. West & SW Hillside Earth Berm wrapping the Casemate West Wall (X=-4162) & Stair Tunnel (X=-4166..-4163)
    #     AND South Entrance Wing Shoulder (X=-4172..-4167, Z=3220..3224) — ONE continuous silky-smooth mesh!
    fixed_w: dict[tuple[int, int], float] = {}
    # Anchor east edge along casemate west wall X=-4162 (vx=-4162) smoothly tapering from Y=80.9 (N) to Y=78.8 (S plinth)
    for vz in range(3221, 3232):
        t = (vz - 3221) / 10.0
        fixed_w[(-4162, vz)] = 80.9 - 2.1 * t
    # Anchor north edge along entrance south wing wall Z=3220 (vz=3220) matching coping height
    for vx in range(-4172, -4165):
        t = (vx - (-4172)) / 6.0
        fixed_w[(vx, 3220)] = 79.4 + 1.2 * t
    min_h_w: dict[tuple[int, int], float] = {}
    prot_w: dict[tuple[int, int], int] = {}
    for x in range(-4166, -4162):
        for z in (3221, 3222, 3223, 3224):
            roof_top = 79 if x == -4163 else 77
            prot_w[(x, z)] = roof_top + 1
            min_h_w[(x, z)] = float(roof_top + 1.2)
    skip_w = {(x, z) for x in range(-4172, -4166) for z in range(3225, 3232)}  # Keep SW footpath meadow untouched!
    _solve_single_layer_grass_patch(
        wb, -4172, -4163, 3220, 3230,
        fixed_verts=fixed_w, min_cell_h=min_h_w, skip_cells=skip_w, protect_under=prot_w,
    )

    # 4B. North Entrance Retaining Wall Shoulder (X=-4174..-4167, Z=3214)
    fixed_n: dict[tuple[int, int], float] = {}
    for vx in range(-4174, -4165):
        t = (vx - (-4174)) / 8.0
        fixed_n[(vx, 3215)] = 78.9 + 1.6 * t
    _solve_single_layer_grass_patch(wb, -4174, -4167, 3214, 3214, fixed_verts=fixed_n)

    # 4C. East & South-East Firing Glacis Apron (X=-4162..-4146, Z=3222..3235 outside casemate/plinth!)
    #     Single smooth grass slope from plinth toes down into natural meadow -> ZERO pinches & 100% clear fire!
    skip_g = {(x, z) for x in range(-4162, -4146) for z in range(3221, 3232)}  # Preserve casemate + plinth (-4162..-4147, 3221..3231)
    fixed_g: dict[tuple[int, int], float] = {}
    # Pin vertices right along the South plinth toe (vz=3232) & East plinth toe (vx=-4146) smoothly at Y=78.15..77.9
    for vx in range(-4161, -4146):
        fixed_g[(vx, 3232)] = 78.10 if vx <= -4152 else 77.95
    for vz in range(3222, 3233):
        fixed_g[(-4146, vz)] = 78.55 if vz <= 3227 else (78.25 if vz <= 3230 else 77.95)
    _solve_single_layer_grass_patch(
        wb, -4161, -4146, 3222, 3235,
        fixed_verts=fixed_g, skip_cells=skip_g,
    )
    # Clear any stray tall grass/weeds in the line of fire (Y=78..81)
    for x in range(-4161, -4145):
        for z in range(3222, 3236):
            for ay in range(78, 82):
                if wb.name((x, ay, z)) in PLANTS:
                    wb.set_block(x, ay, z, "air")


# ---------------------------------------------------------------------------
# PHASE 5: CONTINUOUS ELECTRICAL NETWORK (raidpack:bunker_cable) & LAMPS
# ---------------------------------------------------------------------------

def build_electrical_network_and_lights(wb: StudioWorkbench):
    """Install 5 grounded industrial ceiling lamps (deng_1, 100% under solid 16/16 ceiling)
    and continuous raidpack:bunker_cable trunking connecting real breaker panels to every lamp!
    ZERO 1-2 block stubs, ZERO unbacked cables!
    """
    # 1. LOWER NETWORK (North Alcove dian_xiang_5 @ (-4164, 72, 3213) -> North Lamp -> Lower Chamber Lamps):
    #    Vertical armored riser up West wall X=-4165 directly above dian_xiang_5 (Y=74..75):
    wb.set_block(-4164, 74, 3213, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4164, 75, 3213, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.features["bunker_cables"] += 2

    #    Horizontal ceiling trunk East into North Alcove (-4163..-4162, 75, 3213) -> turns South through
    #    the open center of the North Archway (-4162, 75, 3214..3217) -> runs East along Main Chamber
    #    ceiling (-4161..-4157, 75, 3217)! ONE SINGLE UNBROKEN 13-BLOCK CONNECTED CABLE RUN!
    for x in (-4163, -4162):
        wb.set_block(x, 75, 3213, "raidpack:bunker_cable", axis="x", mount="ceiling")
        wb.features["bunker_cables"] += 1
    for z in (3214, 3215, 3216, 3217):
        wb.set_block(-4162, 75, z, "raidpack:bunker_cable", axis="z", mount="ceiling")
        wb.features["bunker_cables"] += 1
    for x in (-4161, -4160, -4159, -4158, -4157):
        wb.set_block(x, 75, 3217, "raidpack:bunker_cable", axis="x", mount="ceiling")
        wb.features["bunker_cables"] += 1

    #    3 Grounded Lower Ceiling Lamps + 1 Entrance Vestibule Lamp (all Y=75 under solid 16/16 Y=76!)
    #    Vestibule cable spans Z=3216..3218 (3 blocks wall-to-wall between solid Z=3215 and Z=3219!)
    for z in (3216, 3217, 3218):
        wb.set_block(-4167, 75, z, "raidpack:bunker_cable", axis="z", mount="ceiling")
        wb.features["bunker_cables"] += 1

    lower_lamps = [
        ("deng_1", (-4168, 75, 3217), "north", "Светильник входного тамбура", "Освещение ДОТа"),
        ("deng_1", (-4161, 75, 3213), "north", "Светильник северного отсека", "Освещение ДОТа"),
        ("deng_1", (-4162, 75, 3218), "east", "Светильник западного сектора бункера", "Освещение ДОТа"),
        ("deng_1", (-4158, 75, 3218), "east", "Светильник поста связи", "Освещение ДОТа"),
    ]
    for pid, pos, fac, role, grp in lower_lamps:
        ok = wb.place_prop(pid, pos, fac, role=role, group=grp, allow_floating=True)
        assert ok, f"CRITICAL: Failed to place ceiling lamp {pid} at {pos}!"

    # 2. UPPER CASEMATE NETWORK (North wall breaker panel @ (-4154, 80, 3221) -> 2 Upper Casemate Lamps):
    #    Continuous 8-block ceiling trunk under solid 16/16 Y=82 slab:
    #    South from North wall breaker (-4154, 81, 3222..3226) -> East to Gunner Bay (-4153..-4151, 81, 3226)
    for z in (3222, 3223, 3224, 3225, 3226):
        wb.set_block(-4154, 81, z, "raidpack:bunker_cable", axis="z", mount="ceiling")
        wb.features["bunker_cables"] += 1
    for x in (-4153, -4152, -4151):
        wb.set_block(x, 81, 3226, "raidpack:bunker_cable", axis="x", mount="ceiling")
        wb.features["bunker_cables"] += 1

    #    2 Grounded Upper Casemate Ceiling Lamps (deng_1 at Y=81, under solid Y=82 slab, touching trunk!):
    upper_lamps = [
        ("deng_1", (-4155, 81, 3225), "north", "Светильник боевого каземата (запад)", "Освещение каземата"),
        ("deng_1", (-4151, 81, 3225), "north", "Светильник пулемётной амбразуры", "Освещение каземата"),
    ]
    for pid, pos, fac, role, grp in upper_lamps:
        ok = wb.place_prop(pid, pos, fac, role=role, group=grp, allow_floating=True)
        assert ok, f"CRITICAL: Failed to place upper ceiling lamp {pid} at {pos}!"


# ---------------------------------------------------------------------------
# PHASE 6: ROLE-LINKED INTERIOR & EXTERIOR PROPS (LayoutSolver + ASSERTIONS)
# ---------------------------------------------------------------------------

def dress_bunker_props(wb: StudioWorkbench):
    """Furnish every chamber via LayoutSolver with hard corridor reservations,
    calibrated true_front orientations (ZERO wall-facing lockers/medkits!),
    and strict assertions guaranteeing ZERO silent prop drops.
    """
    critical_placed: dict[str, bool] = {}

    with wb.create_solver() as solver:
        # ---- HARD SPATIAL RESERVATIONS (>=2m wide circulation & doorway approaches!) ----
        # Main Lower Chamber 2-3m central spine (Z=3217..3219, X=-4165..-4158; desk sits flush at X=-4156, chair at X=-4157!)
        solver.reserve_corridor(-4165, -4158, 72, 3217, 3219, height=3, label="lower_main_spine")
        # West Blast Door threshold & entry swing space
        solver.reserve_corridor(-4166, -4164, 72, 3216, 3218, height=3, label="west_blast_door")
        # North 3m Archway approach (both sides)
        solver.reserve_corridor(-4163, -4161, 72, 3213, 3216, height=3, label="north_archway")
        # South Staircase Portal & landing
        solver.reserve_corridor(-4165, -4164, 72, 3220, 3223, height=3, label="south_stair_portal")
        # Upper Casemate top stair landing & main circulation to BOTH embrasures!
        solver.reserve_corridor(-4156, -4153, 79, 3222, 3227, height=3, label="upper_main_spine")
        # Gunner standing deck directly behind East HMG mount!
        solver.reserve_corridor(-4153, -4151, 79, 3225, 3226, height=3, label="east_gunner_deck")
        # Spotter standing deck directly behind South-East Flank Embrasure!
        solver.reserve_corridor(-4156, -4155, 79, 3226, 3227, height=3, label="se_spotter_deck")

        # =====================================================================
        # A. UPPER ARMORED FIRING CASEMATE (feet Y=79)
        # =====================================================================
        # 1. HEAVY MACHINE GUN (sfz_m_2hmg) mounted on concrete firing table (-4150, 79, 3226)
        #    CALIBRATED raw_facing="west" -> barrel aims EAST (+X) directly into open East Embrasure!
        hmg = solver.try_place_exact(
            "sfz_m_2hmg", (-4150, 80, 3226),
            raw_facing="west",
            role="Станковый пулемёт восточной амбразуры",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["sfz_m_2hmg"] = hmg is not None

        # 2. Ready MG ammo box beside gun table & reserve heavy ammo chest along North wall
        ammo_mg = solver.try_place_exact(
            "sfz_csdanyaoxiang", (-4150, 79, 3224),
            desired_front="west",
            role="Патронный ящик у пулемёта",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_mg_ammo"] = ammo_mg is not None

        ammo_res = solver.try_place_exact(
            "sfz_wuqimuxiang", (-4152, 79, 3222),
            raw_facing="north",
            role="Запасной ящик боекомплекта",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_reserve_ammo"] = ammo_res is not None

        # 3. South-East Flank Embrasure ammo & gunner equipment along South/West walls
        ammo_se = solver.try_place_exact(
            "sfz_csdanyaoxiang", (-4157, 79, 3228),
            desired_front="north",
            role="Боекомплект южной амбразуры",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_se_ammo"] = ammo_se is not None

        tools_up = solver.try_place_exact(
            "sfz_gongjuxiang", (-4159, 79, 3228),
            desired_front="north",
            role="ЗИП и инструмент пулемётчика",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_tools"] = tools_up is not None

        case_up = solver.try_place_exact(
            "wu_zi_xiang_7", (-4161, 79, 3226),
            raw_facing="east",  # 2m long military crate flush along West wall X=-4162 (Z=3225..3226)!
            role="Длинный оружейный ящик резерва",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_case"] = case_up is not None

        pack_up = solver.try_place_exact(
            "sfz_lvsebeibao", (-4161, 79, 3228),
            desired_front="east",
            role="Вещмешок наблюдателя",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_pack"] = pack_up is not None

        stool_up = solver.try_place_exact(
            "sfz_dengzi", (-4160, 79, 3227),
            desired_front="east",
            role="Табурет отдыха дежурного расчёта",
            group="Боевой каземат ДОТа",
            require_front_clear=False,
        )
        critical_placed["upper_stool"] = stool_up is not None

        # Upper Casemate floor clutter (empty tins, bottles, paper manuals — strictly off firing/stair lines!)
        solver.try_place_exact("sfz_laji_4", (-4158, 79, 3226), desired_front="east", role="Сор каземата", group="Мусор каземата", require_front_clear=False)
        solver.try_place_exact("sfz_shuipinglaji", (-4153, 79, 3228), desired_front="north", role="Пустая бутылка", group="Мусор каземата", require_front_clear=False)
        solver.try_place_exact("sfz_wenjian_33", (-4159, 79, 3225), desired_front="south", role="Карточка огня", group="Мусор каземата", require_front_clear=False)

        # =====================================================================
        # B. LOWER SEALED BUNKER CHAMBER (feet Y=72)
        # =====================================================================
        # 1. East Radio & Command Workstation FLUSH against sealed East Wall X=-4155, facing WEST!
        desk = solver.try_place_exact(
            "sfz_zmzhuozi", (-4156, 72, 3218),
            desired_front="west",
            role="Стол поста связи и управления",
            group="Пост связи и управления ДОТа",
            require_front_clear=True,
        )
        chair = solver.try_place_exact(
            "sfz_dengzi", (-4157, 72, 3218),
            desired_front="east",
            role="Стул радиста",
            group="Пост связи и управления ДОТа",
            require_front_clear=False,
        )
        radio = solver.place_tabletop("sfz_laoshishouyinji", desk, dz=-1, desired_front="west", role="Радиостанция ДОТа") if desk else None
        dlamp = solver.place_tabletop("sfz_taidengai", desk, dz=0, desired_front="west", role="Настольная лампа") if desk else None
        tmed = solver.place_tabletop("sfz_yiliaoxiangzi", desk, dz=1, desired_front="west", role="Аптечка дежурного") if desk else None
        critical_placed["lower_desk"] = desk is not None
        critical_placed["lower_chair"] = chair is not None
        critical_placed["lower_radio"] = radio is not None
        critical_placed["lower_table_lamp"] = dlamp is not None
        critical_placed["lower_table_medkit"] = tmed is not None

        # 2. North Armory & Medical Wall (Z=3215 wall -> interior Z=3216, east of North Archway X=-4163..-4161)
        armory = solver.place_against_wall(
            "sfz_qiangguizi", "north", 3215, [-4159, -4158], 72,
            role="Оружейный шкаф расчёта",
            group="Оружейный пост",
        )
        critical_placed["lower_armory"] = armory is not None

        # Wall-mounted green-cross bunker medical cabinet facing SOUTH into room!
        wall_med = solver.place_against_wall(
            "sfz_qiangshangyiliaoxiang", "north", 3215, [-4157, -4156], 73,
            role="Настенная бункерная аптечка",
            group="Медуголок ДОТа",
        )
        critical_placed["lower_wall_medkit"] = wall_med is not None

        # 3. South Garrison Living & Gear Wall (Z=3221 wall -> interior Z=3220, east of South Stair Portal)
        locker = solver.place_against_wall(
            "tie_gui_1", "south", 3221, [-4162, -4163], 72,
            role="Шкаф снаряжения расчёта",
            group="Бытовой угол ДОТа",
        )
        critical_placed["lower_locker"] = locker is not None

        # Wooden military duty bunk oriented along East-West wall (depth=1m at Z=3220, leaves Z=3217..3219 wide open!)
        # Note: sfz_mubanchuang_2 at facing="north" has length 2m along Z; facing="west" makes length 2m along X
        # with true_front="west" pointing cleanly toward (-4161, 72, 3220) open aisle!
        bunk = solver.try_place_exact(
            "sfz_mubanchuang_2", (-4160, 72, 3220),
            desired_front="west",
            role="Дежурная койка расчёта",
            group="Бытовой угол ДОТа",
            require_front_clear=True,
        )
        critical_placed["lower_bunk"] = bunk is not None

        pack_lo = solver.try_place_exact(
            "sfz_lvsebeibao", (-4158, 72, 3220),
            desired_front="north",
            role="Рюкзак дежурного",
            group="Бытовой угол ДОТа",
            require_front_clear=False,
        )
        critical_placed["lower_pack"] = pack_lo is not None

        # Lower chamber realistic floor clutter (scattered manuals near comms desk, rations/trash near bunk!)
        solver.try_place_exact("sfz_wenjian_33", (-4157, 72, 3219), desired_front="west", role="Журнал дежурства", group="Мусор бункера", require_front_clear=False)
        solver.try_place_exact("sfz_laji_4", (-4157, 72, 3216), desired_front="north", role="Бумажный мусор", group="Мусор бункера", require_front_clear=False)
        solver.try_place_exact("sfz_shuipinglaji", (-4163, 72, 3220), desired_front="east", role="Пустая бутылка", group="Мусор бункера", require_front_clear=False)

        # =====================================================================
        # C. INTEGRATED NORTH ALCOVE — GENERATOR, POWER & AMMO RESERVE (feet Y=72)
        # =====================================================================
        # 1. Main Soviet Electrical Distribution Switchboard (dian_xiang_5) flush against West Wall X=-4165
        #    directly beneath the vertical raidpack:bunker_cable riser at (-4164, 74..75, 3213)!
        elec = solver.try_place_exact(
            "dian_xiang_5", (-4164, 72, 3213),
            desired_front="east",
            role="Главный электрощит ДОТа",
            group="Энергоузел и боезапас",
            require_front_clear=True,
        )
        critical_placed["north_dian_xiang"] = elec is not None

        # 2. Backup Bunker Diesel Generator flush against North Wall Z=3210, facing SOUTH!
        gen = solver.place_against_wall(
            "sfz_fadianji", "north", 3210, [-4163], 72,
            role="Резервный дизель-генератор ДОТа",
            group="Энергоузел и боезапас",
        )
        critical_placed["north_generator"] = gen is not None

        # 3. Red diesel jerrycan beside generator & starter battery beside electrical panel
        fuel = solver.try_place_exact(
            "sfz_dishangdeqiyoutong", (-4162, 72, 3211),
            desired_front="south",
            role="Канистра с дизтопливом",
            group="Энергоузел и боезапас",
            require_front_clear=False,
        )
        critical_placed["north_fuel"] = fuel is not None

        batt = solver.try_place_exact(
            "sfz_dianping", (-4164, 72, 3214),
            desired_front="east",
            role="Аккумулятор аварийного питания",
            group="Энергоузел и боезапас",
            require_front_clear=False,
        )
        critical_placed["north_battery"] = batt is not None

        # 4. East Ammo & Tactical Comms Reserve Wall (flush against East Wall X=-4158)
        ammo_big = solver.try_place_exact(
            "sfz_csmuxiang", (-4159, 72, 3211),
            raw_facing="east",  # 2m length runs along Z=3211..3212 flush against East wall X=-4158!
            role="Ящик основного боезапаса",
            group="Энергоузел и боезапас",
            require_front_clear=False,
        )
        critical_placed["north_big_ammo"] = ammo_big is not None

        comms_case = solver.try_place_exact(
            "wu_zi_xiang_5", (-4159, 72, 3213),
            desired_front="west",
            role="Кейс запасной радиоаппаратуры",
            group="Энергоузел и боезапас",
            require_front_clear=False,
        )
        critical_placed["north_comms_case"] = comms_case is not None

        ammo_small = solver.try_place_exact(
            "sfz_csdanyaoxiang", (-4160, 72, 3211),
            desired_front="south",
            role="Цинки патронов",
            group="Энергоузел и боезапас",
            require_front_clear=False,
        )
        critical_placed["north_small_ammo"] = ammo_small is not None

        # North Alcove industrial clutter
        solver.try_place_exact("sfz_laji_5", (-4161, 72, 3212), desired_front="west", role="Ветошь и упаковка генератора", group="Мусор энергоузла", require_front_clear=False)

        # =====================================================================
        # D. EXTERIOR ENTRANCE TRENCH APPROACH ACCENTS (strictly clear of trail!)
        # =====================================================================
        drum = solver.try_place_exact(
            "sfz_youtong", (-4175, 78, 3214),
            desired_front="south",
            role="Техническая бочка у северного крыла входа",
            group="Входной траншейный узел",
            require_front_clear=False,
        )
        critical_placed["ext_drum"] = drum is not None
        solver.try_place_exact("sfz_laji_4", (-4176, 78, 3219), desired_front="west", role="Мусор у мешков входа", group="Входной траншейный узел", require_front_clear=False)

        # Report any solver rejections for full transparency
        if solver.rejected:
            wb.notes.append(f"LayoutSolver rejected {len(solver.rejected)} attempts: {solver.rejected}")

    # STRICT ASSERTION: ZERO SILENT PROP DROPS!
    missing = [k for k, ok in critical_placed.items() if not ok]
    assert not missing, f"CRITICAL PROPS FAILED TO LAND: {missing}! Rejections: {wb.notes}"


# ---------------------------------------------------------------------------
# PHASE 7: BUILT-IN ENGINEERING & QUALITY ASSERTIONS
# ---------------------------------------------------------------------------

def assert_dot_invariants(wb: StudioWorkbench):
    """Hard programmatic audit guaranteeing ZERO audit regressions."""
    # 1. Every edit strictly inside ALLOWED_BOUNDS
    for p in wb.edits:
        assert wb.in_bounds(p), f"Edit outside disjoint bounds {ALLOWED_BOUNDS}: {p}"

    # 2. East Wall X=-4155 (Z=3215..3221, Y=71..76) 100% SOLID SEALED CONCRETE!
    for z in range(3215, 3222):
        for y in range(71, 77):
            n = wb.name((-4155, y, z))
            assert n not in AIR and n not in FORBIDDEN_IN_DOT, f"East Wall breach/bad block at (-4155,{y},{z}): {n}"

    # 3. ZERO banned/legacy blocks inside the entire bunker, alcove, trench & casemate!
    for x in range(-4176, -4147):
        for z in range(3210, 3231):
            for y in range(71, 86):
                n = wb.name((x, y, z))
                assert n not in FORBIDDEN_IN_DOT, f"Forbidden/legacy block {n} found at {(x,y,z)}"

    # 4. All 6 ceiling deng_1 lamps landed AND have solid 16/16 ceiling directly above!
    lamps = [p for p in wb.prop_log if p["id"] == "deng_1"]
    assert len(lamps) == 6, f"Expected 6 deng_1 ceiling lamps, got {len(lamps)}"
    for lp in lamps:
        lx, ly, lz = lp["pos"]
        above = wb.name((lx, ly + 1, lz))
        assert above not in AIR and not above.startswith("framedblocks:"), f"Lamp at {(lx,ly,lz)} not under solid 16/16 ceiling (above={above})!"

    # 5. ZERO 1-2 block bunker_cable stubs (every connected cable run >= 3 blocks!)
    cables = {
        p for p in wb.edits
        if get(wb.edits[p], "Name") == "raidpack:bunker_cable"
    }
    assert len(cables) >= 18, f"Expected >= 18 continuous bunker_cable blocks, got {len(cables)}"
    vis = set()
    for c in cables:
        if c in vis:
            continue
        q = deque([c])
        vis.add(c)
        comp = []
        while q:
            u = q.popleft()
            comp.append(u)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (u[0] + dx, u[1] + dy, u[2] + dz)
                if nb in cables and nb not in vis:
                    vis.add(nb)
                    q.append(nb)
        assert len(comp) >= 3, f"Short {len(comp)}-block bunker_cable stub detected at {comp}!"

    # 6. Clear firing sightlines out of BOTH embrasures inside our ownership bounds!
    for x in (-4148, -4147, -4146):
        for z in (3225, 3226):
            assert wb.name((x, 80, z)) in AIR, f"East embrasure sightline blocked at {(x, 80, z)}: {wb.name((x, 80, z))}"
    for z in range(3230, 3237):
        for x in (-4156, -4155):
            assert wb.name((x, 80, z)) in AIR, f"SE embrasure sightline blocked at {(x, 80, z)}: {wb.name((x, 80, z))}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_work_zones(wb)
    _clear_legacy_stalwar_artifacts(wb)
    build_lower_bunker_and_north_alcove(wb)
    build_staircase_and_upper_casemate(wb)
    build_entrance_trench_and_footpath(wb)
    blend_hillside_and_glacis(wb)
    build_electrical_network_and_lights(wb)
    dress_bunker_props(wb)
    assert_dot_invariants(wb)
    return wb


# ---------------------------------------------------------------------------
# STANDALONE PREVIEW WORLD EXPORT & GPU VERIFICATION RENDER SUITE
# ---------------------------------------------------------------------------

def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Export standalone dry-run preview world copy (NEVER modifies saves/projecty-world!)."""
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    zones_src = WORLD_DEFAULT / "project_y_zones.json"
    if zones_src.exists():
        shutil.copy2(zones_src, preview_dir / "project_y_zones.json")

    paths, changes = stage_plan(wb, reg_dir)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )

    # Copy neighboring region files covering +60m wide context for aerial & sightline renders
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-9, -8):
        for rz in (5, 6, 7):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def render_verification_suite(preview_world: Path, renders_dir: Path, rep: dict):
    """Render comprehensive WIDE +40m aerial, entrance approach, exterior embrasures,
    gunner eye-level sightlines, full interiors, north alcove, and cutaway CAD plan!
    """
    from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, make_contact_sheet, render_cutaway_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    renders_dir.mkdir(parents=True, exist_ok=True)
    view = WorldView(preview_world)
    ov = PlanOverlay(view=view)
    cad = CadOverlayData.from_verify_report(rep)

    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        # 1. WIDE +40m AERIAL, HILLSIDE CAMOUFLAGE & EXTERIOR APPROACHES
        wide_box = (-4202, -4110, 70, 102, 3190, 3254)
        mesh_wide = build_gpu_mesh(ov, hd_assets, wide_box, whitebox=False)
        cams_ext = [
            {"label": "1. Wide +40m Aerial (DOT Hillside + Highway East)", "eye": [-4118.0, 118.0, 3256.0], "target": [-4158.0, 79.0, 3222.0], "fov": 66.0},
            {"label": "2. DOT Casemate 3/4 Exterior (East & South Embrasures)", "eye": [-4143.5, 83.2, 3238.5], "target": [-4153.5, 80.4, 3226.5], "fov": 68.0},
            {"label": "3. East Approach Looking West at Main MG Embrasure", "eye": [-4137.0, 80.5, 3226.0], "target": [-4150.0, 80.2, 3226.0], "fov": 64.0},
            {"label": "4. South Clearing Approach -> Footpath & SE Embrasure", "eye": [-4164.0, 83.0, 3243.0], "target": [-4161.0, 79.5, 3225.0], "fov": 68.0},
            {"label": "5. West Entrance Footpath -> Sunken Concrete Trench", "eye": [-4179.5, 80.2, 3222.5], "target": [-4170.0, 77.2, 3217.5], "fov": 72.0},
            {"label": "6. Concrete Entrance Trench, Visor & Open Steel Door", "eye": [-4173.8, 78.7, 3217.5], "target": [-4166.0, 73.3, 3217.0], "fov": 78.0},
        ]
        imgs_ext = insp.render_views(mesh_wide, cams_ext, size=(840, 480), outdoor=True)
        p1 = renders_dir / "01_wide_aerial_and_exteriors.png"
        make_contact_sheet(imgs_ext, cols=2, title="S24 North Bunker DOT — Wide +40m Context, Hillside Dome, Embrasures & Trench").save(p1)
        print(f"Saved {p1}")

        # 2. UPPER CASEMATE INTERIORS & GUNNER EYE-LEVEL SIGHTLINES!
        #    Include full eastern valley to X=-4105 so gunner POV shows the real clearing & highway!
        mesh_up = build_gpu_mesh(ov, hd_assets, (-4166, -4104, 72, 92, 3216, 3252), whitebox=False)
        cams_up = [
            {"label": "1. Gunner Eye-Level Behind East M2 HMG (Looking Out!)", "eye": [-4151.6, 80.55, 3226.45], "target": [-4125.0, 78.5, 3226.45], "fov": 76.0, "outdoor": True},
            {"label": "2. Upper Casemate Overview (HMG, Embrasures & Railing)", "eye": [-4160.2, 80.65, 3224.8], "target": [-4150.5, 80.0, 3226.2], "fov": 82.0},
            {"label": "3. Spotter Eye-Level Out SE Flank Embrasure (Looking S)", "eye": [-4155.5, 80.55, 3227.2], "target": [-4155.5, 78.0, 3246.0], "fov": 76.0, "outdoor": True},
            {"label": "4. Upper Casemate Looking West (Stairwell, Railing & Supplies)", "eye": [-4150.6, 80.62, 3223.4], "target": [-4160.5, 79.8, 3225.5], "fov": 82.0},
        ]
        imgs_up = insp.render_views(mesh_up, cams_up, size=(840, 480), outdoor=False)
        p2 = renders_dir / "02_upper_casemate_and_gunner_pov.png"
        make_contact_sheet(imgs_up, cols=2, title="S24 North Bunker DOT — Upper Armored Casemate & Real Gunner Sightlines").save(p2)
        print(f"Saved {p2}")

        # 3. LOWER BUNKER INTERIORS, INTEGRATED NORTH ALCOVE & INTERIOR STAIRCASE!
        mesh_lo = build_gpu_mesh(ov, hd_assets, (-4174, -4153, 70, 82, 3209, 3226), whitebox=False)
        cams_lo = [
            {"label": "1. Lower Chamber from West Blast Door -> Sealed East Wall", "eye": [-4165.4, 73.62, 3217.8], "target": [-4156.0, 73.2, 3218.0], "fov": 82.0},
            {"label": "2. Lower Chamber from East Desk -> West Door & Archway", "eye": [-4158.6, 73.62, 3218.0], "target": [-4165.0, 73.2, 3217.0], "fov": 82.0},
            {"label": "3. North Wall Armory, Medkit & Wide 3m North Archway", "eye": [-4159.5, 73.62, 3219.6], "target": [-4161.2, 73.2, 3213.5], "fov": 82.0},
            {"label": "4. Integrated North Alcove (Generator, Breaker, Ammo)", "eye": [-4161.5, 73.62, 3214.4], "target": [-4162.0, 73.0, 3211.2], "fov": 84.0},
            {"label": "5. Interior Concrete Staircase UP (Lower -> Casemate)", "eye": [-4164.2, 73.62, 3222.8], "target": [-4157.0, 79.0, 3222.8], "fov": 82.0},
            {"label": "6. Blast Door Close-Up (Hinged Flush on North Jamb)", "eye": [-4168.5, 73.8, 3217.5], "target": [-4165.8, 73.2, 3216.6], "fov": 76.0},
        ]
        imgs_lo = insp.render_views(mesh_lo, cams_lo, size=(840, 480), outdoor=False)
        p3 = renders_dir / "03_lower_bunker_north_alcove_stairs.png"
        make_contact_sheet(imgs_lo, cols=2, title="S24 North Bunker DOT — Lower Chamber, Integrated North Alcove & Stairs").save(p3)
        print(f"Saved {p3}")

        # 4. ARCHITECTURAL CUTAWAY PLANS + CAD OVERLAYS (BOTH LEVELS!)
        p4 = renders_dir / "04_lower_level_cutaway_cad.png"
        render_cutaway_sheet(
            insp, ov, (-4175, -4154, 71, 76, 3210, 3225),
            clip_y=75, cad_overlay=cad,
            title="S24 Lower Chamber + North Alcove + Trench Cutaway (Y=71..75) + CAD",
        ).save(p4)
        print(f"Saved {p4}")

        p5 = renders_dir / "05_upper_casemate_cutaway_cad.png"
        render_cutaway_sheet(
            insp, ov, (-4166, -4146, 77, 82, 3220, 3232),
            clip_y=81, cad_overlay=cad,
            title="S24 Upper Armored Firing Casemate Cutaway (Y=77..81) + CAD",
        ).save(p5)
        print(f"Saved {p5}")

        # 5. VERTICAL ARCHITECTURAL CROSS-SECTIONS (Trench->Lower Chamber & Stairs->Upper Casemate->Embrasure)
        mesh_sec_a = build_gpu_mesh(ov, hd_assets, (-4176, -4153, 70, 84, 3210, 3218), whitebox=False)
        mesh_sec_b = build_gpu_mesh(ov, hd_assets, (-4167, -4145, 70, 86, 3220, 3227), whitebox=False)
        imgs_sec = [
            insp.render_views(mesh_sec_a, [{"label": "1. Section A (Z<=3218): Trench -> Door -> Lower Chamber & Sealed East Wall", "eye": [-4165.0, 76.5, 3232.0], "target": [-4165.0, 75.5, 3216.0], "fov": 56.0}], size=(880, 480), outdoor=True)[0],
            insp.render_views(mesh_sec_b, [{"label": "2. Section B (Z<=3227): Interior Stairs -> Upper Casemate -> East MG Embrasure", "eye": [-4156.5, 78.5, 3241.0], "target": [-4156.5, 78.0, 3224.0], "fov": 56.0}], size=(880, 480), outdoor=True)[0],
        ]
        p6 = renders_dir / "06_vertical_sections.png"
        make_contact_sheet(imgs_sec, cols=1, title="S24 North Bunker DOT — Longitudinal Architectural Cross-Sections").save(p6)
        print(f"Saved {p6}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export standalone dry-run preview world (NEVER touches live world)")
    parser.add_argument("--renders-dir", type=Path, default=None, help="Output directory for GPU verification PNGs")
    parser.add_argument("--verify", action="store_true", help="Run strict map_verify CI-gate on preview world")
    args = parser.parse_args()

    if args.preview_dir is not None:
        assert not args.apply, "Refusing --apply combined with --preview-dir!"
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        try:
            export_preview_world(wb, args.preview_dir)
            prop_counts = Counter(p["id"] for p in wb.prop_log)
            summary = {
                "preview_world": str(args.preview_dir),
                "allowed_bounds": list(ALLOWED_BOUNDS),
                "cells_changed": len(wb.edits),
                "block_entities": len(wb.bes),
                "features": dict(wb.features),
                "props_placed": len(wb.prop_log),
                "props_by_id": dict(sorted(prop_counts.items())),
                "notes": wb.notes,
                "applied_to_live_world": False,
            }
            print("PREVIEW_WORLD_EXPORTED", json.dumps(summary, ensure_ascii=False, indent=2))
            rep = wb.verify(VERIFY_BBOX, spec=VERIFY_SPEC, outdoor=True)
            from map_verify import print_verify_summary
            print_verify_summary(rep, limit=30)
            (args.preview_dir / "verify_report.json").write_text(
                json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8"
            )
            if args.renders_dir is not None:
                render_verification_suite(args.preview_dir, args.renders_dir, rep)
            if args.verify and rep["status"] != "PASS":
                sys.exit(1)
        finally:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-w2-09a-bunker-s24-",
        description="Wave 2 09A: Rebuild Cordon North Bunker DOT (S24) — two-tier reinforced concrete pillbox, splayed embrasures, integrated north alcove",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
