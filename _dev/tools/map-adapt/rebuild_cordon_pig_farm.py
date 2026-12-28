"""Cordon Rework Wave 2 (Builder 08A): Northern Pig Farm (S06) Full Architectural Rebuild.

Ownership bounds (STRICT — ZERO edits outside):
  X = -4226..-4146, Y = 73..98, Z = 3294..3362

Architectural Benchmark: Svalka Village (rebuild_svalka_village.py) & Svalka Motor Yard
(rebuild_svalka_motor_yard.py).

Audit Fixes & Soviet Kolkhoz Pig Farm Masterplan:
  1. Open Eastern Highway Entry & Unified Soviet Farm Courtyard:
     - Preserves a 100% OPEN 7–9 m wide x 5 m tall vehicle carriageway along the eastern
       highway gravel approach (X=-4168..-4146, Z=3326..3334, Y=78..82) straight into the
       unified farm courtyard and curving seamlessly out onto the NW dirt road (X=-4226,
       Z=3308..3312) via single-layer FramedBlocks verge blending (ZERO double-stacked slopes!).
     - Frames the gateway strictly OUTSIDE the carriageway with weathered brick kolkhoz gate
       piers (Z=3324..3325 & Z=3335..3336), an overhead high-clearance rusted steel farm arch
       truss (Y=83..84, 5 m clear drive-under), open swung-back rusted steel farm gate leaves,
       and low flanking wing-walls + ZCraft sandbag cover strictly off-road.
     - Completely demolishes 100% of legacy Stalwar junk: bisecting oak_fence (-4189), broken
       west oak_fence (-4203), floating cobblestone_wall/nether_brick_fence frame (-4196),
       quartz_block shelves, both white chiseled_quartz_block + red_wool prism barns, 1-block
       oak_door mini-vestibules, and floating glass_pane shards.
     - Places EXACTLY ONE sheltered stalker campfire nook (sfz_gouhuo) tucked under a rustic
       timber/corrugated lean-to beside South Barn's north courtyard wall and shielded from
       highway sightlines by a low brick windbreak (ZERO duplicate fires!).
  2. South Barn — Intact Soviet Kolkhoz Pigsty -> Stalker Forward Base & Supply Store
     (X=-4202..-4170, Z=3337..3347, interior 31x9 m, >=4.5 m height to trusses):
     - Weathered red/ochre Soviet brick & peeling limewash walls with concrete pilasters,
       45-deg battered plinth skirts, recessed barred barn windows, thin continuous 0/16
       FramedBlocks pitched corrugated/slate roof crowned by an unmistakable Soviet Pigsty
       Ridge Ventilator Lantern (коньковая вентиляционная шахта).
     - Wide 4x4 m East gable double barn doors (open swung-back weathered timber-and-iron
       leaves), direct 2x3 m roofed courtyard doorway opening straight to the campfire nook,
       and 2x3 m West service doorway opening to the SW feed-silo loading pad.
     - Real brick/timber partition wall (X=-4186) with 2x3 m framed doorway separating:
       (a) Stalker Guard & Living Quarters (potbelly stove hearth + continuous slim metal flue
           to roof cap, ACTUALLY PLACED operator radio desk + chair + radio + laptop + lamp,
           dining table + fridge + ration cabinet, 3 bunks + lockers, dian_xiang_5 -> continuous
           zero-stub raidpack:bunker_cable -> deng_1 ceiling lamps);
       (b) Gear, Feed & Supply Store (structured perimeter shelving aisles + central weapon-
           cleaning bench, rifle rack, stacked kolkhoz feed sacks guo_s_hi_dai_1, pallet jack,
           crate stacks, role-linked floor clutter — ZERO empty hall syndrome!).
  3. North Barn — Tractor Repair & Feed Shed with Realistic Western Collapse
     (X=-4203..-4169, Z=3308..3319, standing east bay 21x12 m + collapsed west bay):
     - Distinct taller corrugated steel & brick workshop silhouette with south-pitch skylights,
       4x4 m East drive-in tractor bay (hazard jambs + rolled shutter lip) + 4x3.5 m South
       courtyard drive-in bay, flush cast-iron recessed drainage trough, monolithic roof trusses,
       ACTUALLY PLACED workbench gong_zuo_tai_2, exterior-vented diesel generator (sfz_fadianji
       with north exterior exhaust stack) -> dian_xiang_6 -> continuous bunker_cable -> 3 deng_1
       ceiling lamps, fuel barrels, tool racks, and farm repair supplies.
     - Dramatic grounded Western Collapse (X=-4202..-4189): jagged masonry step-down, connected
       exposed FramedBlocks roof rafters & broken ridge beam overhanging clean breaks, fallen
       diagonal spruce_wood rafters resting on conical brick/timber FramedBlocks rubble piles
       (ZERO floating glass_pane or disconnected islands!), with walkable passage to NW trail.
  4. Unmistakable SW Soviet Agricultural Landmark — Weathered Steel Feed-Silo Hopper Tower
     (X=-4211..-4205, Z=3335..3341, Y=78..95):
     - Grounded battered concrete piers & riveted steel support legs with 4 m drive-under
       loading bay, tapered FramedBlocks conical steel hopper funnel, chamfered octagonal
       corrugated steel silo drum, conical metal roof + breather vent, angled steel feed auger
       pipe bridging into South Barn's west gable loft, concrete kolkhoz pig-feeding troughs,
       and a weathered timber farm flatbed wagon parked off the NW track.

Dry-run / preview-world safe by default. NEVER run --apply while testing!
"""
from __future__ import annotations

import argparse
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
from dress_agroprom import AIR, WorldView, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT  # noqa: E402

ALLOWED_BOUNDS = (-4226, -4146, 73, 98, 3294, 3362)
X0, X1, Y0, Y1, Z0, Z1 = ALLOWED_BOUNDS

VERIFY_BBOX = (-4225, -4147, 75, 97, 3296, 3356)
VERIFY_SPEC = {
    "entrances": [
        [-4150, 78, 3330],  # Real outside East highway gravel approach road
        [-4218, 78, 3326],  # Real outside NW dirt road approach
    ],
    "targets": [
        [-4178, 78, 3329],  # Unified farm courtyard center
        [-4184, 78, 3332],  # Sheltered courtyard stalker campfire nook
        [-4178, 78, 3342],  # South Barn Room A: Stalker Guard & Living Quarters
        [-4194, 78, 3340],  # South Barn Room B: Gear & Supply Store (north aisle)
        [-4194, 78, 3344],  # South Barn Room B: Gear & Supply Store (south aisle)
        [-4178, 78, 3314],  # North Barn: Tractor & Repair Workshop bay
        [-4196, 78, 3314],  # North Barn: Western structural collapse passage
        [-4208, 78, 3339],  # SW Agricultural Landmark: Under Feed-Silo Hopper bay
    ],
}

GND_Y = 77
FLR_Y = 78

POST_BLOCK = "framedblocks:framed_post"
PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:cobweb",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:podzol", "minecraft:gravel", "minecraft:sand",
}
TREE_BLOCKS = {
    "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:oak_wood",
    "minecraft:spruce_log", "minecraft:spruce_leaves", "minecraft:spruce_wood",
    "minecraft:birch_log", "minecraft:birch_leaves", "minecraft:birch_wood",
}
LEGACY_PURGE_BLOCKS = frozenset({
    "minecraft:chiseled_quartz_block",
    "minecraft:quartz_block",
    "minecraft:red_wool",
    "minecraft:oak_fence",
    "minecraft:oak_door",
    "minecraft:oak_slab",
    "minecraft:oak_stairs",
    "minecraft:jungle_stairs",
    "minecraft:nether_brick_fence",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_brick_slab",
    "minecraft:cobweb",
    "minecraft:sponge",
    "minecraft:emerald_block",
    "minecraft:green_terracotta",
    "minecraft:black_concrete",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:crafting_table",
    "minecraft:redstone_lamp",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:red_bed",
    "framedblocks:framed_slope",
    "framedblocks:framed_inner_corner_slope",
})


# =============================================================================
# FRAMEDBLOCKS & HELPER PRIMITIVES
# =============================================================================

def up_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """face='up' corner order: (NW, SW, SE, NE)."""
    return (d_west, d_west, d_east, d_east)


def up_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """face='up' corner order: (NW, SW, SE, NE)."""
    return (d_north, d_south, d_south, d_north)


def down_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """face='down' corner order: (SW, NW, NE, SE)."""
    return (d_west, d_west, d_east, d_east)


def down_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """face='down' corner order: (SW, NW, NE, SE)."""
    return (d_south, d_north, d_north, d_south)


def put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    full = material if ":" in material else "minecraft:" + material
    x, y, z = pos
    be = {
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
    wb.put(pos, state(POST_BLOCK, axis=axis, solid="true", waterlogged="false"), be)
    wb.features["framed_posts"] += 1


def put_glass(wb: StudioWorkbench, x: int, y: int, z: int, axis: str):
    is_x = axis == "x"
    wb.set_block(
        x, y, z, "glass_pane",
        north=str(not is_x).lower(),
        south=str(not is_x).lower(),
        east=str(is_x).lower(),
        west=str(is_x).lower(),
        waterlogged="false",
    )


def put_bars(wb: StudioWorkbench, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def fbm(x: float, z: float, salt: int = 17) -> float:
    """Coherent low-frequency wave noise in [0, 1] (ZERO 1x1 checkerboard!)."""
    v = (
        math.sin(x * 0.23 + z * 0.14 + salt * 0.7)
        + 0.65 * math.cos(x * 0.16 - z * 0.25 + salt * 1.3)
        + 0.35 * math.sin((x + z) * 0.31 - salt * 0.4)
    )
    return max(0.0, min(1.0, (v + 2.0) / 4.0))


def concrete_slab(x: int, z: int, *, salt: int = 31, heavy: bool = False) -> str:
    w = fbm(x, z, salt)
    if heavy and w > 0.66:
        return "clay"
    if w > 0.78:
        return "clay"
    if w < 0.12:
        return "cobblestone"
    return "smooth_stone" if w < 0.58 else "stone"


def _allow_site_cells(wb: StudioWorkbench):
    """Allow safe clearing of legacy Stalwar blocks & ONLY the 2 trees colliding with rebuilt footprint."""
    # Allow editing all non-vegetation/non-protected blocks in ownership
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "minecraft:air")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                if any(tok in on for tok in ("leaves", "_wood", "_log")):
                    # Allow ONLY the 2 colliding trees:
                    # 1) Tiny 3-block oak stump inside South Barn south wall (-4184, 3347)
                    # 2) Oak tree directly blocking North Barn east tractor drive-in apron (-4167..-4163, 3316..3320)
                    # 3) Any stray overhanging leaves inside the barn/silo roof envelopes
                    in_stump = (-4185 <= x <= -4183 and 3346 <= z <= 3348)
                    in_apron_tree = (-4167 <= x <= -4163 and 3316 <= z <= 3320)
                    in_barn_roof_envelope = (
                        (-4204 <= x <= -4168 and 3307 <= z <= 3348 and y <= 92)
                        or (-4212 <= x <= -4203 and 3334 <= z <= 3343 and y <= 96)
                    )
                    if in_stump or in_apron_tree or in_barn_roof_envelope:
                        wb.allow_protected.add(p)
                else:
                    wb.allow_protected.add(p)


def _nw_road_center_z(x: int) -> float:
    """Smooth centerline Z of the NW dirt/gravel trail from courtyard (X=-4204) to West seam (X=-4226)."""
    if x >= -4204:
        return 3328.0
    if x <= -4226:
        return 3310.0
    # Smooth S-curve matching the live Stalwar gravel track:
    # (-4204, 3328) -> (-4212, 3325.5) -> (-4218, 3322.5) -> (-4222, 3316.5) -> (-4226, 3310)
    t = (-4204.0 - x) / 22.0
    s = t * t * (3.0 - 2.0 * t)
    # Slight westward bend so (-4218, 3326) sits cleanly on the south shoulder/lane of the NW track!
    return 3328.0 - 18.0 * s + 3.2 * math.sin(math.pi * t)


# =============================================================================
# PHASE 1: SURGICAL LEGACY PURGE, TERRAIN BLENDING & UNIFIED FARM ROADS
# =============================================================================

def purge_legacy_and_grade_roads(wb: StudioWorkbench):
    # 1A. Strip 100% of legacy barns, fences, courtyard frame, shelves, and the 2 colliding trees
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            in_active_yard = (-4213 <= x <= -4155 and 3306 <= z <= 3349)
            in_east_road = (-4155 <= x <= -4146 and 3323 <= z <= 3337)
            in_nw_corridor = (-4226 <= x <= -4204 and abs(z - _nw_road_center_z(x)) <= 5.5)
            in_apron_tree = (-4167 <= x <= -4163 and 3316 <= z <= 3320)
            in_stump = (-4185 <= x <= -4183 and 3346 <= z <= 3348)

            for y in range(FLR_Y, 96):
                p = (x, y, z)
                on = wb.name(p)
                if on in AIR:
                    continue
                if in_apron_tree or in_stump:
                    wb.put(p, state("air"))
                    continue
                # Purge any legacy building/fence/frame/glass block anywhere inside ownership
                if on in LEGACY_PURGE_BLOCKS or on == "minecraft:glass_pane":
                    wb.put(p, state("air"))
                    continue
                # Purge ONLY the courtyard cobblestone_wall frame at X=-4196, Z=3327..3329 (preserve outer spruce deadwood!)
                if on == "minecraft:cobblestone_wall" and -4198 <= x <= -4194 and 3325 <= z <= 3331:
                    wb.put(p, state("air"))
                    continue
                # Clear vegetation/plants/old terrain lumps strictly inside the flat active farm footprint
                if in_active_yard and y <= 92:
                    if on in PLANTS or on in SOIL or on == "framedblocks:framed_collapsible_block":
                        # Keep gentle south slope at Z=3349 (blended cleanly below)
                        if z == 3349 and x <= -4188:
                            continue
                        wb.put(p, state("air"))
                    elif on in TREE_BLOCKS and p in wb.allow_protected:
                        wb.put(p, state("air"))
                elif (in_east_road or in_nw_corridor) and y <= 82:
                    if on in PLANTS:
                        wb.put(p, state("air"))

    # 1B. Ensure solid foundation earth/stone under the entire farm plateau & road corridors (Y=74..77)
    for x in range(-4213, -4145):
        for z in range(3306, 3349):
            # Keep far NE/SE wooded edges untouched beyond active farm footprint
            if x >= -4155 and not (3323 <= z <= 3337):
                continue
            if z == 3348 and (x <= -4204 or x >= -4168):
                continue
            for fy in range(74, GND_Y):
                if wb.name((x, fy, z)) in AIR | PLANTS:
                    wb.set_block(x, fy, z, "stone" if fy <= 75 else "dirt")
            # Default clean grass plateau before road/courtyard painting
            if wb.name((x, GND_Y, z)) in AIR | PLANTS | {"framedblocks:framed_collapsible_block"}:
                wb.set_block(x, GND_Y, z, "grass_block", snowy="false")

    # 1C. Main Eastern Highway Gravel Approach Road (X=-4164..-4146, Z=3325..3335, Y=77)
    #     Seamlessly matches the live eastern gravel road at X=-4146, Z=3326..3334!
    for x in range(-4164, -4145):
        for z in range(3324, 3337):
            w = fbm(x, z, 11)
            if 3326 <= z <= 3334:
                # 9 m wide main vehicle approach carriageway — gravel + packed wheel ruts
                if z in (3328, 3332) and w < 0.62:
                    mat = "cobblestone" if w < 0.34 else "andesite"
                elif w < 0.66:
                    mat = "gravel"
                elif w < 0.86:
                    mat = "cobblestone"
                else:
                    mat = "coarse_dirt"
            elif z in (3325, 3335):
                # Compacted gravel/earth shoulders
                mat = "coarse_dirt" if w < 0.58 else "gravel"
            else:
                mat = "coarse_dirt" if w < 0.30 else "grass_block"
            if mat == "grass_block":
                wb.set_block(x, GND_Y, z, "grass_block", snowy="false")
            else:
                wb.set_block(x, GND_Y, z, mat)
            # Guarantee 5 m clear headroom over road approach
            for cy in range(FLR_Y, FLR_Y + 5):
                if wb.name((x, cy, z)) in SOIL | PLANTS:
                    wb.set_block(x, cy, z, "air")

    # 1D. Unified Soviet Kolkhoz Farm Courtyard (X=-4206..-4159, Z=3319..3337, Y=77)
    for x in range(-4206, -4158):
        for z in range(3319, 3337):
            w = fbm(x, z, 23)
            # Main E-W vehicle drive lane linking East Gate -> Courtyard -> NW Road (Z=3326..3332)
            in_main_drive = (3326 <= z <= 3332)
            # North turn-in apron into North Barn South Bay (-4181..-4175) & East Tractor Bay (-4169..-4161)
            in_north_apron = (
                (-4182 <= x <= -4174 and 3319 <= z <= 3326)
                or (-4169 <= x <= -4160 and 3319 <= z <= 3327)
            )
            # South turn-in apron to South Barn East Double Doors & Campfire Nook
            in_south_apron = (
                (-4170 <= x <= -4161 and 3332 <= z <= 3337)
                or (-4189 <= x <= -4175 and 3332 <= z <= 3336)
            )
            # Concrete driving slab bays in courtyard center (weathered Soviet farm concrete plates)
            in_concrete_core = (-4186 <= x <= -4164 and 3324 <= z <= 3333)

            if in_north_apron or (-4189 <= x <= -4176 and 3332 <= z <= 3336):
                mat = concrete_slab(x, z, salt=29)
            elif in_main_drive:
                if z in (3327, 3331) and w < 0.50:
                    mat = "clay" if w < 0.30 else "andesite"
                elif in_concrete_core and w < 0.68:
                    mat = "smooth_stone" if w < 0.45 else "stone"
                elif w < 0.58:
                    mat = "gravel"
                elif w < 0.88:
                    mat = "coarse_dirt"
                else:
                    mat = "stone"
            elif in_south_apron:
                mat = concrete_slab(x, z, salt=37) if w < 0.74 else "gravel"
            else:
                # Worn kolkhoz barnyard earth, gravel patches, and grassy edges near outer barns
                if z in (3320, 3321) and -4203 <= x <= -4188:
                    mat = "coarse_dirt" if w < 0.68 else ("gravel" if w < 0.86 else "grass_block")
                elif w < 0.60:
                    mat = "coarse_dirt"
                elif w < 0.88:
                    mat = "gravel"
                else:
                    mat = "andesite"
            if mat == "grass_block":
                wb.set_block(x, GND_Y, z, "grass_block", snowy="false")
            else:
                wb.set_block(x, GND_Y, z, mat)

    # 1E. East Tractor Drive-In Apron for North Barn & East Double-Door Apron for South Barn
    for x in range(-4169, -4159):
        for z in range(3309, 3320):
            wb.set_block(x, GND_Y, z, concrete_slab(x, z, salt=41, heavy=(3312 <= z <= 3315)))
        for z in range(3337, 3346):
            if x <= -4164 or z <= 3343:  # leave SE oak tree roots (-4163, 3345) undisturbed!
                wb.set_block(x, GND_Y, z, concrete_slab(x, z, salt=43))

    # 1F. NW Dirt/Gravel Road (X=-4226..-4204) + Single-Layer FramedBlocks Hillside Seam Blending!
    #     Guarantees (-4218, 78, 3326) and the entire 5-6 m NW track from X=-4226 to Courtyard are 100% open & smooth!
    for x in range(-4226, -4204):
        cz = _nw_road_center_z(x)
        for z in range(3306, 3334):
            dist = abs(z - cz)
            # Also explicitly flatten the (-4218, 3326) approach pad smoothly into the NW trail
            on_nw_entry_pad = (-4220 <= x <= -4215 and 3324 <= z <= 3327)
            if dist <= 3.0 or on_nw_entry_pad:
                for fy in range(74, GND_Y):
                    if wb.name((x, fy, z)) in AIR | PLANTS:
                        wb.set_block(x, fy, z, "dirt")
                # Clear Y=78..81 strictly along the road (never touch living tree trunks outside road!)
                for cy in range(FLR_Y, FLR_Y + 4):
                    cn = wb.name((x, cy, z))
                    if cn in SOIL | PLANTS or cn == "framedblocks:framed_collapsible_block":
                        wb.set_block(x, cy, z, "air")
                w = fbm(x, z, 53)
                if dist <= 1.8 or (-4219 <= x <= -4216 and 3325 <= z <= 3326):
                    mat = "gravel" if w < 0.56 else ("coarse_dirt" if w < 0.84 else "cobblestone")
                else:
                    mat = "coarse_dirt" if w < 0.68 else "gravel"
                wb.set_block(x, GND_Y, z, mat)
            elif 3.0 < dist <= 4.4:
                # Single-layer FramedBlocks grass transition where the rising west hill meets the NW track!
                cur78 = wb.name((x, FLR_Y, z))
                if cur78 in SOIL or cur78 == "framedblocks:framed_collapsible_block":
                    # Check if outer neighbor (away from road) is higher (Y>=78)
                    step_dir = 1 if z > cz else -1
                    outer_high = wb.name((x, FLR_Y, z + step_dir)) in SOIL | {"framedblocks:framed_collapsible_block"}
                    if outer_high and wb.name((x, FLR_Y + 1, z)) in AIR | PLANTS:
                        wb.set_block(x, GND_Y, z, "dirt")
                        depths = up_ns(2, 14) if step_dir > 0 else up_ns(14, 2)
                        wb.put_collapsible((x, FLR_Y, z), "grass_block", "up", depths, camo_props={"snowy": "false"})

    # 1G. Smooth Single-Layer Grass Verge along South Barn Rear Edge (Z=3348..3349) & SW Silo West Slope
    for x in range(-4203, -4169):
        # Z=3348 is right outside South Barn south wall Z=3347; keep Z=3348 clean Y=77 grass/plinth
        # and blend Z=3349 smoothly if terrain behind at Z=3350 is Y=78!
        if wb.name((x, FLR_Y, 3349)) in SOIL | {"framedblocks:framed_collapsible_block"} and wb.name((x, FLR_Y + 1, 3349)) in AIR | PLANTS:
            wb.set_block(x, GND_Y, 3349, "dirt")
            wb.put_collapsible((x, FLR_Y, 3349), "grass_block", "up", up_ns(3, 14), camo_props={"snowy": "false"})
    # Blend SW hillside edge immediately west of Feed Silo pad (X=-4213, Z=3335..3344)
    for z in range(3335, 3345):
        if wb.name((-4214, FLR_Y, z)) in SOIL | {"framedblocks:framed_collapsible_block"} and wb.name((-4213, FLR_Y + 1, z)) in AIR | PLANTS:
            wb.set_block(-4213, GND_Y, z, "dirt")
            wb.put_collapsible((-4213, FLR_Y, z), "grass_block", "up", up_ew(14, 2), camo_props={"snowy": "false"})


# =============================================================================
# PHASE 2: EASTERN KOLKHOZ FARM GATE, OVERHEAD TRUSS ARCH & FLANKING COVER
#          (X=-4158, 9 m OPEN CARRIAGEWAY Z=3326..3334, Y=78..82!)
# =============================================================================

def build_east_farm_gate(wb: StudioWorkbench):
    # 2A. Two Grounded Brick & Concrete Kolkhoz Gate Piers strictly OUTSIDE Z=3326..3334!
    #     North Pier: X=-4158..-4157, Z=3324..3325, Y=78..82
    #     South Pier: X=-4158..-4157, Z=3335..3336, Y=78..82
    for pz0, pz1 in ((3324, 3325), (3335, 3336)):
        for x in (-4158, -4157):
            for z in (pz0, pz1):
                wb.set_block(x, GND_Y, z, "stone_bricks")
                wb.set_block(x, 78, z, "magenta_wool")
                wb.set_block(x, 79, z, "bricks" if (x + z) % 2 == 0 else "cracked_stone_bricks")
                wb.set_block(x, 80, z, "bricks")
                wb.set_block(x, 81, z, "gold_ore" if (x == -4157 and z in (3325, 3335)) else "bricks")
                wb.set_block(x, 82, z, "stone_bricks")
        # Beveled precast concrete pier cap overhang (only on outer/E/W sides, never protruding into road!)
        wb.put_collapsible((-4158, 83, pz0), "stone_bricks", "up", (8, 8, 8, 8))
        wb.put_collapsible((-4157, 83, pz0), "stone_bricks", "up", (8, 8, 8, 8))
        wb.put_collapsible((-4158, 83, pz1), "stone_bricks", "up", (8, 8, 8, 8))
        wb.put_collapsible((-4157, 83, pz1), "stone_bricks", "up", (8, 8, 8, 8))

    # 2B. High-Clearance Overhead Soviet Kolkhoz Steel Entrance Arch (X=-4158, Z=3325..3335, Y=83..84)
    #     Guarantees 5 FULL METERS (Y=78..82) unobstructed vehicle clearance across Z=3326..3334!
    #     Anchored directly into North Pier (-4158, 82..83, 3325) & South Pier (-4158, 82..83, 3335).
    wb.set_block(-4158, 83, 3325, "redstone_ore")
    wb.set_block(-4158, 83, 3335, "redstone_ore")
    for z in range(3326, 3335):
        # Lower riveted steel chord at Y=83 (8/16 thin profile at top of Y=83 -> bottom at 83.5!)
        if z == 3326:
            wb.put_collapsible((-4158, 83, z), "redstone_ore", "down", down_ns(16, 8))
        elif z == 3334:
            wb.put_collapsible((-4158, 83, z), "redstone_ore", "down", down_ns(8, 16))
        else:
            wb.put_collapsible((-4158, 83, z), "redstone_ore", "down", (8, 8, 8, 8))
        # Upper kolkhoz steel portal truss & central weathered signboard backing (Y=84)
        if 3328 <= z <= 3332:
            # Central weathered Soviet kolkhoz metal arch fascia panel (no vanilla signs!)
            wb.set_block(-4158, 84, z, "cyan_terracotta" if z in (3329, 3330, 3331) else "nether_bricks")
            # Slight peaked metal arch crest at Y=85
            if z == 3330:
                wb.put_collapsible((-4158, 85, z), "nether_bricks", "up", (10, 10, 10, 10))
            elif z in (3329, 3331):
                wb.put_collapsible((-4158, 85, z), "nether_bricks", "up", up_ns(4, 10) if z == 3329 else up_ns(10, 4))
        elif z in (3326, 3334):
            wb.put_collapsible((-4158, 84, z), "nether_bricks", "up", up_ns(10, 4) if z == 3326 else up_ns(4, 10))
        else:
            put_bars(wb, -4158, 84, z, n=True, s=True)

    # 2C. Open Swung-Back Rusted Steel Farm Gate Leaves latched parallel to the flanks!
    #     North gate leaf: X=-4162..-4159, Z=3325 (strictly outside Z=3326..3334 carriageway!)
    #     South gate leaf: X=-4162..-4159, Z=3335
    for gz in (3325, 3335):
        for gx in range(-4162, -4158):
            if gx == -4162:
                # Grounded steel gate latch end-stile
                for gy in (78, 79, 80):
                    put_post(wb, (gx, gy, gz), "redstone_ore", axis="y")
            else:
                wb.put_collapsible((gx, 78, gz), "nether_bricks", "up", (10, 10, 10, 10))
                put_bars(wb, gx, 79, gz, e=True, w=True)
                put_bars(wb, gx, 80, gz, e=True, w=True)

    # 2D. Low Flanking Brick & Precast Farm Perimeter Wing-Walls (X=-4158, strictly outside road!)
    #     North wing: Z=3319..3323 | South wing: Z=3337..3341
    for z in range(3319, 3324):
        wb.set_block(-4158, GND_Y, z, "stone_bricks")
        if z == 3321:
            # Weathered low gap in north farm wall for visual asymmetry
            wb.set_block(-4158, 78, z, "cracked_stone_bricks")
            wb.put_collapsible((-4158, 79, z), "bricks", "up", up_ns(12, 4))
        else:
            wb.set_block(-4158, 78, z, "andesite" if z % 2 == 0 else "bricks")
            wb.set_block(-4158, 79, z, "bricks" if z != 3319 else "stone_bricks")
            wb.put_collapsible((-4158, 80, z), "stone_bricks", "up", (5, 5, 5, 5))
    for z in range(3337, 3342):
        wb.set_block(-4158, GND_Y, z, "stone_bricks")
        if z == 3340:
            wb.set_block(-4158, 78, z, "cracked_stone_bricks")
            wb.put_collapsible((-4158, 79, z), "bricks", "up", up_ns(4, 12))
        else:
            wb.set_block(-4158, 78, z, "andesite" if z % 2 == 0 else "bricks")
            wb.set_block(-4158, 79, z, "bricks" if z != 3341 else "stone_bricks")
            wb.put_collapsible((-4158, 80, z), "stone_bricks", "up", (5, 5, 5, 5))


# =============================================================================
# PHASE 3: SOUTH BARN — INTACT SOVIET KOLKHOZ PIGSTY -> STALKER BASE & STORE
#          Walls X=-4202..-4170 (33 m), Z=3337..3347 (11 m, 9 m clear interior!)
# =============================================================================

def build_south_barn(wb: StudioWorkbench):
    bx0, bx1 = -4202, -4170
    bz0, bz1 = 3337, 3347
    pil_xs = {bx0, -4196, -4191, -4186, -4181, -4175, bx1}

    # 3A. Interior Floor (Y=77): Guard Quarters (spruce planks + concrete entry) & Supply Store (concrete)
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            on_wall = x in (bx0, bx1) or z in (bz0, bz1)
            if on_wall:
                wb.set_block(x, GND_Y, z, "stone_bricks")
                continue
            if x >= -4185:
                # Room A: Stalker Guard & Living Quarters
                on_hearth = (-4177 <= x <= -4175 and 3345 <= z <= 3346)
                on_entry_apron = (x >= -4174) or (-4181 <= x <= -4178 and z <= 3339)
                if on_hearth:
                    wb.set_block(x, GND_Y, z, "andesite" if x == -4176 else "cobblestone")
                elif on_entry_apron:
                    wb.set_block(x, GND_Y, z, concrete_slab(x, z, salt=61))
                else:
                    # Warm lived-in timber floorboards
                    wb.set_block(x, GND_Y, z, "spruce_planks")
            elif x == -4186:
                wb.set_block(x, GND_Y, z, "chiseled_stone_bricks" if z in (3341, 3342) else "stone_bricks")
            else:
                # Room B: Gear, Feed & Supply Store — heavy worn concrete
                wb.set_block(x, GND_Y, z, concrete_slab(x, z, salt=67, heavy=(z in (3340, 3344))))

    # 3B. Exterior Weathered Soviet Kolkhoz Masonry Walls (Y=78..82, 5 m tall!)
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            on_ew = x in (bx0, bx1)
            on_ns = z in (bz0, bz1)
            if not (on_ew or on_ns):
                continue
            is_corner = on_ew and on_ns
            is_pil = is_corner or (on_ns and x in pil_xs) or (on_ew and z in (3337, 3340, 3344, 3347))
            for y in range(78, 83):
                h = det_hash(x, y, z, 73)
                w = fbm(x + y * 0.7, z, 79)
                if y == 78:
                    mat = "magenta_wool" if is_pil else ("andesite" if w < 0.72 else "cracked_stone_bricks")
                elif y == 82:
                    mat = "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y in (80, 81) else "stone_bricks"
                elif y == 81:
                    # Peeling aged Soviet limewash plaster band revealing brick beneath!
                    if w < 0.42:
                        mat = "light_gray_terracotta"
                    elif w < 0.62:
                        mat = "yellow_concrete"
                    elif h < 0.25:
                        mat = "cracked_stone_bricks"
                    else:
                        mat = "bricks"
                else:
                    # Rich red & ochre Soviet kolkhoz brick masonry
                    if w > 0.72:
                        mat = "gold_ore"
                    elif h < 0.14:
                        mat = "cracked_stone_bricks"
                    elif h < 0.24:
                        mat = "granite"
                    else:
                        mat = "bricks"
                wb.set_block(x, y, z, mat)

    # Flush technical Soviet radio console panel embedded inside North wall behind operator desk!
    wb.set_block(-4183, 79, bz0, "orange_glazed_terracotta", facing="south")

    # 3C. 45-deg Battered Concrete Plinth Skirts around South Barn Exterior (skipping doorways & lean-to!)
    for x in range(bx0, bx1 + 1):
        # South exterior plinth (Z=3348)
        wb.put_collapsible((x, 78, bz1 + 1), "stone_bricks", "up", up_ns(12, 2))
        # North exterior plinth (Z=3336) — skip courtyard doorway & campfire lean-to zone (-4189..-4175)
        if x < -4189 or x > -4175:
            wb.put_collapsible((x, 78, bz0 - 1), "stone_bricks", "up", up_ns(2, 12))
    for z in range(bz0, bz1 + 1):
        if z not in (3340, 3341, 3342, 3343):
            wb.put_collapsible((bx0 - 1, 78, z), "stone_bricks", "up", up_ew(2, 12))
        if z not in (3339, 3340, 3341, 3342, 3343, 3344):
            wb.put_collapsible((bx1 + 1, 78, z), "stone_bricks", "up", up_ew(12, 2))

    # 3D. Recessed High Kolkhoz Barn Ribbon Windows (Y=80..81) with Concrete Sills, Iron Bars & Glass!
    win_spans_ns = [(-4200, -4198), (-4194, -4192), (-4189, -4187), (-4184, -4182), (-4174, -4172)]
    for wx0, wx1 in win_spans_ns:
        for wz in (bz0, bz1):
            for x in range(wx0, wx1 + 1):
                wb.set_block(x, 79, wz, "stone_bricks")
                for y in (80, 81):
                    # Authentic broken Zone barn glazing: barred frames + glass + occasional missing pane
                    if (x == -4193 and y == 80 and wz == bz0) or (x == -4173 and y == 81 and wz == bz1):
                        wb.set_block(x, y, wz, "air")
                    elif (x + y) % 2 == 0:
                        put_glass(wb, x, y, wz, "x")
                    else:
                        put_bars(wb, x, y, wz, e=(x < wx1), w=(x > wx0))
    # West gable flank windows (Z=3339 & Z=3345, Y=80..81)
    for wz in (3339, 3345):
        wb.set_block(bx0, 79, wz, "stone_bricks")
        put_glass(wb, bx0, 80, wz, "z")
        put_bars(wb, bx0, 81, wz, n=True, s=True)

    # 3E. THREE Full-Thickness Portals (ZERO 1-block oak_door mini-vestibules!)
    #     1) Wide East Gable Double Barn Doors (X=-4170, Z=3340..3343, 4 m wide x 4 m tall Y=78..81!)
    wb.fill(bx1, bx1, 78, 81, 3340, 3343, "air")
    for z in range(3340, 3344):
        wb.set_block(bx1, GND_Y, z, "chiseled_stone_bricks")
        wb.set_block(bx1, 82, z, "redstone_ore")
    for jz in (3339, 3344):
        for y in range(78, 82):
            wb.set_block(bx1, y, jz, "stone_bricks" if y != 78 else "magenta_wool")
    wb.put_collapsible((bx1, 81, 3340), "stone_bricks", "down", down_ns(12, 2))
    wb.put_collapsible((bx1, 81, 3343), "stone_bricks", "down", down_ns(2, 12))
    # Weather overhang drip-lintel above east double doors (X=-4169, Z=3339..3344, Y=82)
    for z in range(3339, 3345):
        wb.put_collapsible((bx1 + 1, 82, z), "nether_bricks", "down", down_ew(10, 2))
    # Two Asymmetric Open Weathered Timber-and-Iron Double Barn Door Leaves swung outward!
    # North leaf swung open along Z=3339 (X=-4169..-4168), South leaf swung open along Z=3344 (X=-4169..-4168)
    for dz in (3339, 3344):
        for dx in (-4169, -4168):
            for y in range(78, 82):
                # Alternating horizontal riveted steel strap hinges & dark spruce door planks!
                mat = "redstone_ore" if y in (78, 81) else "spruce_planks"
                # Thin door-leaf thickness using FramedBlocks vertical collapsible on outer face!
                face = "south" if dz == 3339 else "north"
                wb.put_collapsible((dx, y, dz), mat, face, (5, 5, 5, 5))

    #     2) Direct Courtyard Campfire Doorway (X=-4180..-4179, Z=3337, 2 m wide x 3 m tall Y=78..80!)
    wb.fill(-4180, -4179, 78, 80, bz0, bz0, "air")
    for x in (-4180, -4179):
        wb.set_block(x, GND_Y, bz0, "chiseled_stone_bricks")
        wb.set_block(x, 81, bz0, "redstone_ore")
    for jx in (-4181, -4178):
        for y in (78, 79, 80):
            wb.set_block(jx, y, bz0, "spruce_wood", axis="y")

    #     3) West Service Doorway to SW Feed-Silo Pad (X=-4202, Z=3341..3342, 2 m wide x 3 m tall Y=78..80!)
    wb.fill(bx0, bx0, 78, 80, 3341, 3342, "air")
    for z in (3341, 3342):
        wb.set_block(bx0, GND_Y, z, "chiseled_stone_bricks")
        wb.set_block(bx0, 81, z, "redstone_ore")
    for jz in (3340, 3343):
        for y in (78, 79, 80):
            wb.set_block(bx0, y, jz, "stone_bricks")
    # Small rain hood over West service door (X=-4203, Z=3340..3343, Y=81)
    for z in range(3340, 3344):
        wb.put_collapsible((bx0 - 1, 81, z), "nether_bricks", "up", up_ew(2, 10))

    # 3F. Real Brick & Timber Interior Partition Wall (X=-4186, Z=3338..3346, Y=78..85)
    for z in range(bz0 + 1, bz1):
        for y in range(78, 86):
            if z in (3341, 3342) and y <= 80:
                continue  # 2x3 m framed interior doorway!
            if z == 3339 and y in (79, 80):
                put_glass(wb, -4186, y, z, "z")  # glazed supervisor pass-window!
                continue
            if z in (3340, 3343) and y <= 81:
                wb.set_block(-4186, y, z, "spruce_wood", axis="y")
            elif y <= 79:
                wb.set_block(-4186, y, z, "bricks")
            elif y <= 81:
                wb.set_block(-4186, y, z, "yellow_terracotta")
            elif y == 82:
                wb.set_block(-4186, y, z, "spruce_wood", axis="z")
            else:
                # Upper attic gable partition up to roof underside
                dist_ridge = abs(z - 3342)
                y_max_attic = 85 - (dist_ridge // 2)
                if y <= y_max_attic:
                    wb.set_block(-4186, y, z, "spruce_planks")

    # 3G. Continuous Thin FramedBlocks Pitched Corrugated/Slate Roof (Y=83..86)
    #     + Unmistakable Soviet Pigsty Ridge Ventilator Lantern (X=-4197..-4175, Z=3341..3343, Y=86..88)!
    #     Eaves at Z=3336 (north) & Z=3348 (south), Y=83 -> 8/16 slope rising to ridge Z=3342 (Y=86)!
    for x in range(bx0 - 1, bx1 + 2):
        in_lantern_x = (-4197 <= x <= -4175)
        for side in (-1, 1):  # -1 = north slope (Z=3336..3342), +1 = south slope (Z=3348..3342)
            max_dz = 4 if in_lantern_x else 6  # dz=4 stops cleanly at Z=3340 / Z=3344 alongside lantern curb!
            for dz in range(0, max_dz + 1):
                if dz == 6 and side == 1:
                    continue
                z = (3336 + dz) if side == -1 else (3348 - dz)
                y_base = 83 + (dz // 2)
                mat = "cyan_terracotta" if (x % 5 == 0) else "nether_bricks"
                if dz == 6:
                    # Standard peaked ridge cap outside lantern ends
                    wb.put_collapsible((x, 86, 3342), "nether_bricks", "up", (7, 7, 7, 7))
                    wb.set_block(x, 85, 3342, "spruce_wood", axis="x")
                elif dz % 2 == 0:
                    d_out = 2 if dz == 0 else 0
                    d_in = 8
                    d_top = up_ns(d_out, d_in) if side == -1 else up_ns(d_in, d_out)
                    wb.put_collapsible((x, y_base, z), mat, "up", d_top)
                    if dz > 0 and x not in (bx0, bx1):
                        d_bot = down_ns(16, 8) if side == -1 else down_ns(8, 16)
                        wb.put_collapsible((x, y_base - 1, z), mat, "down", d_bot)
                else:
                    d_top = up_ns(8, 16) if side == -1 else up_ns(16, 8)
                    wb.put_collapsible((x, y_base, z), mat, "up", d_top)
                    if dz > 1 and x not in (bx0, bx1):
                        d_bot = down_ns(8, 0) if side == -1 else down_ns(0, 8)
                        wb.put_collapsible((x, y_base - 1, z), mat, "down", d_bot)

    # Raised Soviet Pigsty Ridge Ventilator Lantern (X=-4197..-4175, Z=3341..3343, Y=85..88)
    for x in range(-4197, -4174):
        is_end = x in (-4197, -4175)
        for z in (3341, 3343):
            # Solid curb at Y=85 connecting seamlessly to roof slope at Z=3340/3344
            wb.set_block(x, 85, z, "stone_bricks")
            # Louvered pigsty vent monitors at Y=86
            if is_end or x % 3 == 0:
                wb.set_block(x, 86, z, "spruce_wood", axis="y")
            elif x % 2 == 0:
                wb.set_block(x, 86, z, "dropper", facing="north" if z == 3341 else "south", triggered="false")
            else:
                put_bars(wb, x, 86, z, e=True, w=True)
        if is_end:
            wb.set_block(x, 85, 3342, "spruce_planks")
            wb.set_block(x, 86, 3342, "spruce_planks")
            wb.set_block(x, 87, 3342, "spruce_wood", axis="x")
    # Thin pitched corrugated metal lantern hood (X=-4198..-4174, Z=3340..3344, Y=87..88)
    for x in range(-4198, -4173):
        mat_l = "cyan_terracotta" if x % 4 == 0 else "nether_bricks"
        wb.put_collapsible((x, 87, 3340), mat_l, "up", up_ns(2, 8))
        wb.put_collapsible((x, 87, 3341), mat_l, "up", up_ns(8, 16))
        wb.put_collapsible((x, 87, 3343), mat_l, "up", up_ns(16, 8))
        wb.put_collapsible((x, 87, 3344), mat_l, "up", up_ns(8, 2))
        wb.set_block(x, 87, 3342, "spruce_wood", axis="x")
        wb.put_collapsible((x, 88, 3342), "nether_bricks", "up", (7, 7, 7, 7))

    # Seal West (X=-4202) & East (X=-4170) Brick Gable Triangles 100% Watertight right under roof slope!
    for gx in (bx0, bx1):
        for side in (-1, 1):
            for dz in range(1, 6):
                z = (3336 + dz) if side == -1 else (3348 - dz)
                y_roof = 83 + (dz // 2)
                for y in range(83, y_roof):
                    wb.set_block(gx, y, z, "bricks" if y < y_roof - 1 else "stone_bricks")
        wb.set_block(gx, 83, 3342, "bricks")
        wb.set_block(gx, 84, 3342, "dropper", facing="west" if gx == bx0 else "east", triggered="false")
        wb.set_block(gx, 85, 3342, "stone_bricks")

    # 3H. Interior Structural Roof Tie-Beams & Central Lighting Spine (Y=82 — 4.5+ m clear height!)
    for tx in (-4198, -4194, -4190, -4182, -4178, -4174):
        wb.build_monolithic_beam(
            axis="z", span_min=3338, span_max=3346, cross_coord=tx,
            y_beam=82, material="spruce_wood", depth=8,
        )
    # Continuous solid central timber spine at Z=3342, Y=82 carrying ceiling bunker_cable & deng_1 lamps!
    for x in range(bx0 + 1, bx1):
        wb.set_block(x, 82, 3342, "spruce_wood", axis="x")

    # 3I. Potbelly Stove / Brick Hearth & Continuous Slim Metal Chimney Flue (-4176, Z=3346)
    wb.set_block(-4176, 78, 3346, "furnace", facing="north", lit="false")
    # Brick heat-shield backing behind stove on South wall (Z=3347)
    for y in (78, 79, 80):
        wb.set_block(-4176, y, 3347, "bricks")
    # Continuous slim iron flue rising from furnace top (Y=79) straight through roof thimble (Y=84) to cap (Y=88)!
    for y in range(79, 84):
        put_post(wb, (-4176, y, 3346), "nether_bricks", axis="y")
    wb.set_block(-4176, 84, 3346, "bricks")  # watertight brick roof thimble collar
    for y in range(85, 88):
        put_post(wb, (-4176, y, 3346), "cyan_terracotta", axis="y")
    wb.put_collapsible((-4176, 88, 3346), "nether_bricks", "up", (6, 6, 6, 6))
    # Firewood logs stacked beside hearth (-4175, 78, 3346)
    wb.set_block(-4175, 78, 3346, "spruce_wood", axis="z")

    # 3J. Continuous Zero-Stub Electrical Wiring: dian_xiang_5 (-4171, 78, 3338) -> ALL 4 deng_1 Lamps!
    #     Lamps placed at (-4174, 81, 3342), (-4181, 81, 3342), (-4190, 81, 3342), (-4197, 81, 3342).
    #     deng_1 with facing="east" has long axis along Z (0.41 m along X) -> zero conflict with adjacent X cables!
    for lx, lbl in (
        (-4174, "Светильник поста (восток)"),
        (-4181, "Светильник поста (радиоузел)"),
        (-4190, "Светильник склада (восток)"),
        (-4197, "Светильник склада (запад)"),
    ):
        assert wb.place_prop("deng_1", (lx, 81, 3342), "east", role=lbl, group="Свиноферма юг", allow_floating=True), (
            f"CRITICAL: South Barn deng_1 failed at {(lx, 81, 3342)}"
        )
    # Riser from dian_xiang_5 (-4171, 78..79, 3338) up East wall X=-4170 -> ceiling beam X=-4171 -> central spine!
    for z in range(3338, 3343):
        wb.set_block(-4171, 82, z, "stone_bricks")  # solid ceiling header backing east feeder cable above barn doors!
    wb.set_block(-4171, 80, 3338, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.set_block(-4171, 81, 3338, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.route_bunker_cable((-4171, 81, 3339), (-4171, 81, 3342), mount="ceiling")
    # Ceiling tray along Z=3342, Y=81 connecting (-4171) -> lamps -> West wall (-4202)!
    # (-4172..-4173) connects directly to (-4171, 81, 3342), forming an 8-block continuous run!
    wb.set_block(-4172, 81, 3342, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4173, 81, 3342, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.route_bunker_cable((-4175, 81, 3342), (-4180, 81, 3342), mount="ceiling")
    wb.route_bunker_cable((-4182, 81, 3342), (-4185, 81, 3342), mount="ceiling")
    wb.route_bunker_cable((-4187, 81, 3342), (-4189, 81, 3342), mount="ceiling")
    wb.route_bunker_cable((-4191, 81, 3342), (-4196, 81, 3342), mount="ceiling")
    wb.route_bunker_cable((-4198, 81, 3342), (-4201, 81, 3342), mount="ceiling")

    # 3K. Sheltered Courtyard Campfire Lean-To Awning & Highway Sightline Windbreak
    #     Awning along North face of South Barn (X=-4188..-4177, Z=3335..3336, Y=81)
    #     Campfire sfz_gouhuo sits openly just forward at (-4184, 78, 3333) so smoke vents freely to sky!
    for px in (-4188, -4182, -4177):
        for py in (78, 79, 80):
            put_post(wb, (px, py, 3335), "spruce_wood", axis="y")
    for x in range(-4188, -4176):
        mat_a = "cyan_terracotta" if x in (-4188, -4182, -4177) else "nether_bricks"
        wb.put_collapsible((x, 81, 3336), mat_a, "up", up_ns(8, 14))
        wb.put_collapsible((x, 81, 3335), mat_a, "up", up_ns(2, 8))
    # Low L-shaped brick courtyard windbreak & highway sightline cover at X=-4175, Z=3334..3336
    # (strictly south of the Z=3326..3333 main vehicle carriageway!)
    for z in (3334, 3335, 3336):
        wb.set_block(-4175, 78, z, "bricks" if z != 3334 else "stone_bricks")
        wb.put_collapsible((-4175, 79, z), "stone_bricks", "up", (10, 10, 10, 10) if z != 3334 else up_ns(2, 10))
    # Stone hearth apron under the single courtyard campfire (-4184, 77, 3333)
    for hx in (-4185, -4184, -4183):
        for hz in (3332, 3333, 3334):
            wb.set_block(hx, GND_Y, hz, "cobblestone" if (hx == -4184 and hz == 3333) else "andesite")
    # Two realistic 0.5 m knee-height hewn spruce_wood log benches facing the campfire under the lean-to!
    for bx in (-4186, -4185, -4182, -4181):
        wb.put_collapsible((bx, 78, 3334), "spruce_wood", "up", (8, 8, 8, 8), camo_props={"axis": "x"})


# =============================================================================
# PHASE 4: NORTH BARN — TRACTOR REPAIR & FEED SHED + REALISTIC WESTERN COLLAPSE
#          Standing East Bay: X=-4189..-4169, Z=3308..3319 (21x12 m, 10 m interior!)
#          Collapsed West Bay: X=-4202..-4190, Z=3308..3319
# =============================================================================

def _add_rubble_mound(
    wb: StudioWorkbench,
    cx: int,
    y_flr: int,
    cz: int,
    rx: float = 3.2,
    rz: float = 2.4,
    max_h: int = 2,
    salt: int = 410,
):
    rx_i, rz_i = int(math.ceil(rx)), int(math.ceil(rz))
    for x in range(cx - rx_i, cx + rx_i + 1):
        for z in range(cz - rz_i, cz + rz_i + 1):
            # Keep central collapse footpath Z=3313..3315 cleanly walkable!
            if 3313 <= z <= 3315:
                continue
            d = math.hypot((x - cx) / rx, (z - cz) / rz)
            if d > 1.0:
                continue
            h_f = max_h * (1.0 - d ** 1.35) + (det_hash(x, 0, z, salt) - 0.5) * 0.45
            if h_f <= 0.22:
                continue
            full_h = int(math.floor(h_f))
            frac = h_f - full_h
            for dy in range(full_h):
                mat = "bricks" if det_hash(x, dy, z, salt + 1) < 0.55 else "cracked_stone_bricks"
                wb.set_block(x, y_flr + dy, z, mat)
            if frac > 0.25:
                d_val = max(4, min(14, int(frac * 16)))
                wb.put_collapsible(
                    (x, y_flr + full_h, z),
                    "bricks" if det_hash(x, 9, z, salt) < 0.62 else "cracked_stone_bricks",
                    "up",
                    (d_val, max(2, d_val - 2), d_val, max(2, d_val - 1)),
                )


def build_north_barn(wb: StudioWorkbench):
    nx0_ruin, nx0_stand, nx1 = -4202, -4189, -4169
    nz0, nz1 = 3308, 3319
    pil_xs = {-4189, -4184, -4179, -4174, -4169}

    # 4A. Concrete Floor (Y=77) + Recessed Workshop Drainage Trough (Z=3314, X=-4187..-4170)
    for x in range(nx0_ruin, nx1 + 1):
        for z in range(nz0, nz1 + 1):
            if x < nx0_stand:
                # Collapsed western bay floor: cracked concrete & dirty gravel/earth
                w = fbm(x, z, 81)
                if 3313 <= z <= 3315:
                    wb.set_block(x, GND_Y, z, "cobblestone" if w < 0.45 else ("gravel" if w < 0.78 else "smooth_stone"))
                else:
                    wb.set_block(x, GND_Y, z, "cobblestone" if w < 0.50 else ("coarse_dirt" if w < 0.80 else "stone"))
            else:
                on_wall = x == nx1 or z in (nz0, nz1)
                if on_wall:
                    wb.set_block(x, GND_Y, z, "stone_bricks")
                elif z == 3314 and -4187 <= x <= -4170:
                    # Recessed concrete workshop drainage trough with flush cast-iron grates (walkable Y=78.0!)
                    wb.set_block(x, GND_Y - 1, z, "clay")
                    if x % 2 == 0:
                        wb.set_block(
                            x, GND_Y, z, "iron_trapdoor",
                            facing="north", half="top", open="false", powered="false", waterlogged="false",
                        )
                    else:
                        wb.set_block(x, GND_Y, z, "chiseled_stone_bricks")
                else:
                    wb.set_block(x, GND_Y, z, concrete_slab(x, z, salt=83, heavy=(3312 <= z <= 3316)))

    # 4B. Standing East Workshop Walls (X=-4189..-4169, Z=3308..3319, Y=78..82)
    for x in range(nx0_stand, nx1 + 1):
        for z in range(nz0, nz1 + 1):
            on_ew = x == nx1
            on_ns = z in (nz0, nz1)
            if not (on_ew or on_ns):
                continue
            is_pil = (on_ns and x in pil_xs) or (on_ew and z in (nz0, 3311, 3316, nz1))
            for y in range(78, 83):
                h = det_hash(x, y, z, 89)
                w = fbm(x + y * 0.5, z, 97)
                if y == 78:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y == 82:
                    mat = "cyan_terracotta" if not is_pil else "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y in (79, 81) else "stone_bricks"
                else:
                    # Industrial Soviet workshop: weathered brick lower + grey silicate/concrete upper
                    if y == 81 and w < 0.45:
                        mat = "stone_bricks"
                    elif w > 0.76:
                        mat = "gold_ore"
                    elif h < 0.14:
                        mat = "cracked_stone_bricks"
                    else:
                        mat = "bricks"
                wb.set_block(x, y, z, mat)

    # Battered concrete exterior plinth skirts on North (Z=3307), East (X=-4168), and South (Z=3320)
    for x in range(nx0_stand, nx1 + 1):
        if x != -4174:  # keep (-4174, 3307) open for exterior diesel exhaust stack!
            wb.put_collapsible((x, 78, nz0 - 1), "stone_bricks", "up", up_ns(2, 12))
        if not (-4180 <= x <= -4175):
            wb.put_collapsible((x, 78, nz1 + 1), "stone_bricks", "up", up_ns(12, 2))
    for z in range(nz0, nz1 + 1):
        if not (3311 <= z <= 3316):
            wb.put_collapsible((nx1 + 1, 78, z), "stone_bricks", "up", up_ew(12, 2))

    # High industrial workshop windows: North wall Z=3308 has clerestory glazing at Y=80 with solid concrete lintel
    # at Y=81 (backing the continuous bunker_cable trunk!); South wall Z=3319 has 2-high glazed bays at Y=80..81.
    for wx0, wx1 in ((-4187, -4185), (-4182, -4180), (-4172, -4170)):
        for x in range(wx0, wx1 + 1):
            wb.set_block(x, 79, nz0, "stone_bricks")
            put_glass(wb, x, 80, nz0, "x")
            wb.set_block(x, 81, nz0, "stone_bricks")
    for wx0, wx1 in ((-4187, -4185), (-4182, -4181), (-4173, -4171)):
        for x in range(wx0, wx1 + 1):
            wb.set_block(x, 79, nz1, "stone_bricks")
            put_glass(wb, x, 80, nz1, "x")
            put_bars(wb, x, 81, nz1, e=(x < wx1), w=(x > wx0))

    # 4C. TWO Wide Drive-In Tractor & Workshop Portals!
    #     1) East Gable Wide Drive-In Tractor Bay (X=-4169, Z=3312..3315, 4 m wide x 4 m tall Y=78..81!)
    wb.fill(nx1, nx1, 78, 81, 3312, 3315, "air")
    for z in range(3312, 3316):
        wb.set_block(nx1, GND_Y, z, "chiseled_stone_bricks")
        wb.set_block(nx1, 82, z, "cyan_concrete")
        wb.put_collapsible((nx1, 81, z), "cyan_concrete", "down", (8, 8, 8, 8))  # rolled steel shutter lip!
    for jz in (3311, 3316):
        for y in (78, 79, 80):
            wb.set_block(nx1, y, jz, "emerald_ore")  # yellow-black hazard jambs!
        wb.set_block(nx1, 81, jz, "stone_bricks")
    # Chamfered outer steel/concrete drip cornice over tractor bay (X=-4168, Z=3311..3316, Y=82)
    for z in range(3311, 3317):
        wb.put_collapsible((nx1 + 1, 82, z), "stone_bricks", "down", down_ew(10, 2))

    #     2) South Courtyard Wide Access Bay (X=-4179..-4176, Z=3319, 4 m wide x 3.5 m tall Y=78..81!)
    wb.fill(-4179, -4176, 78, 80, nz1, nz1, "air")
    for x in range(-4179, -4175):
        wb.set_block(x, GND_Y, nz1, "chiseled_stone_bricks")
        wb.put_collapsible((x, 81, nz1), "redstone_ore", "down", (8, 8, 8, 8))
        wb.set_block(x, 82, nz1, "redstone_ore")
    for jx in (-4180, -4175):
        for y in (78, 79, 80, 81):
            wb.set_block(jx, y, nz1, "stone_bricks" if y != 78 else "magenta_wool")
    # Small corrugated drip awning over South workshop portal (X=-4180..-4175, Z=3320, Y=82)
    for x in range(-4180, -4174):
        wb.put_collapsible((x, 82, nz1 + 1), "nether_bricks", "up", up_ns(10, 2))

    # 4D. Exterior-Vented Diesel Exhaust Flue on North Wall (-4174, Z=3308 -> Z=3307)
    #     Directly vents the sfz_fadianji generator inside at (-4174, 78, 3309)!
    wb.set_block(-4174, 79, nz0, "dropper", facing="north", triggered="false")
    wb.set_block(-4174, GND_Y, 3307, "stone_bricks")
    wb.set_block(-4174, 78, 3307, "redstone_ore")  # concrete/steel muffler base
    for y in range(79, 85):
        put_post(wb, (-4174, y, 3307), "cyan_terracotta", axis="y")
    wb.put_collapsible((-4174, 85, 3307), "nether_bricks", "up", (6, 6, 6, 6))

    # 4E. Standing Pitched Corrugated Steel Roof (X=-4189..-4168, Z=3307..3320, Y=83..88)
    #     Taller 14 m wide roof span (7 steps per pitch, ridge at Z=3313..3314, Y=86..87) with south skylights!
    for x in range(nx0_stand, nx1 + 2):
        for side in (-1, 1):  # -1 = north slope (Z=3307..3313), +1 = south slope (Z=3320..3314)
            for dz in range(0, 7):
                z = (3307 + dz) if side == -1 else (3320 - dz)
                y_base = 83 + (dz // 2)
                # Glazed industrial skylight panes on south pitch at dz=3..4 in mid-workshop bays!
                is_skylight = (side == 1 and dz in (3, 4) and x in (-4186, -4185, -4177, -4176, -4172, -4171))
                mat = "gray_stained_glass" if is_skylight else ("cyan_terracotta" if (x % 4 == 0) else "nether_bricks")
                if dz == 6:
                    # Twin ridge plates meeting seamlessly at Z=3313 & Z=3314, Y=86!
                    d_top = up_ns(0, 10) if side == -1 else up_ns(10, 0)
                    wb.put_collapsible((x, y_base, z), "nether_bricks", "up", d_top)
                    if x != nx1:
                        d_bot = down_ns(16, 6) if side == -1 else down_ns(6, 16)
                        wb.put_collapsible((x, y_base - 1, z), "cyan_terracotta", "down", d_bot)
                elif dz % 2 == 0:
                    d_out = 2 if dz == 0 else 0
                    d_in = 8
                    d_top = up_ns(d_out, d_in) if side == -1 else up_ns(d_in, d_out)
                    wb.put_collapsible((x, y_base, z), mat, "up", d_top)
                    if dz > 0 and x != nx1:
                        d_bot = down_ns(16, 8) if side == -1 else down_ns(8, 16)
                        wb.put_collapsible((x, y_base - 1, z), mat, "down", d_bot)
                else:
                    d_top = up_ns(8, 16) if side == -1 else up_ns(16, 8)
                    wb.put_collapsible((x, y_base, z), mat, "up", d_top)
                    if dz > 1 and x != nx1:
                        d_bot = down_ns(8, 0) if side == -1 else down_ns(0, 8)
                        wb.put_collapsible((x, y_base - 1, z), mat, "down", d_bot)

    # Seal East Gable Triangle (X=-4169) 100% watertight right under roof slope!
    for side in (-1, 1):
        for dz in range(1, 7):
            z = (3307 + dz) if side == -1 else (3320 - dz)
            y_roof = 83 + (dz // 2)
            for y in range(83, y_roof):
                wb.set_block(nx1, y, z, "bricks" if y < y_roof - 1 else "stone_bricks")
    wb.set_block(nx1, 84, 3313, "dropper", facing="east", triggered="false")
    wb.set_block(nx1, 84, 3314, "dropper", facing="east", triggered="false")

    # 4F. Interior Structural Steel & Concrete Roof Girders + Central Lighting Spine (Y=82)
    #     End-frame structural boundary at X=-4189 supporting the collapse cut cleanly!
    for z in range(nz0 + 1, nz1):
        wb.set_block(nx0_stand, 82, z, "redstone_ore")
    for gx in (-4184, -4179, -4174):
        wb.build_monolithic_beam(
            axis="z", span_min=nz0 + 1, span_max=nz1 - 1, cross_coord=gx,
            y_beam=82, material="stone_bricks", depth=8,
        )
    # Solid E-W lighting & hoist spine along Z=3314, Y=82 (X=-4189..-4170)
    # + solid cross-cable beam along X=-4174, Z=3309..3314, Y=82
    for x in range(nx0_stand, nx1):
        wb.set_block(x, 82, 3314, "redstone_ore")
    for z in range(3309, 3315):
        wb.set_block(-4174, 82, z, "stone_bricks")

    # 4G. Continuous Electrical Network: dian_xiang_6 (-4171, 78, 3309) -> Generator -> 3 deng_1 Lamps!
    for lx, lbl in (
        (-4173, "Светильник въезда мастерской"),
        (-4179, "Светильник центра мастерской"),
        (-4185, "Светильник верстака мастерской"),
    ):
        assert wb.place_prop("deng_1", (lx, 81, 3314), "east", role=lbl, group="Свиноферма север", allow_floating=True), (
            f"CRITICAL: North Barn deng_1 failed at {(lx, 81, 3314)}"
        )
    # Riser from dian_xiang_6 (-4171, 78..79, 3309) up North wall Z=3308 -> horizontal wall run X=-4171..-4188!
    wb.set_block(-4171, 80, 3309, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.set_block(-4171, 81, 3309, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.route_bunker_cable((-4172, 81, 3309), (-4188, 81, 3309), mount="wall_north")
    # Ceiling power feeder south from (-4174, 81, 3309) along X=-4174 -> central spine Z=3314!
    wb.route_bunker_cable((-4174, 81, 3310), (-4174, 81, 3314), mount="ceiling")
    # Ceiling spine along Z=3314, Y=81 connecting (-4174) -> lamps -> collapse truss (-4189)!
    wb.route_bunker_cable((-4175, 81, 3314), (-4178, 81, 3314), mount="ceiling")
    wb.route_bunker_cable((-4180, 81, 3314), (-4184, 81, 3314), mount="ceiling")
    wb.route_bunker_cable((-4186, 81, 3314), (-4188, 81, 3314), mount="ceiling")

    # 4H. DRAMATIC GROUNDED WESTERN STRUCTURAL COLLAPSE (X=-4202..-4190, Z=3308..3319)
    #     Clean jagged masonry breaks + connected overhanging FramedBlocks rafters + conical rubble piles!
    #     ZERO floating glass_pane! ZERO disconnected blocks!
    north_heights = {
        -4190: 81, -4191: 80, -4192: 80, -4193: 79, -4194: 79,
        -4195: 79, -4196: 78, -4197: 78, -4198: 78, -4199: 78,
        -4200: 78, -4201: 79, -4202: 80,
    }
    south_heights = {
        -4190: 81, -4191: 81, -4192: 80, -4193: 79, -4194: 78,
        -4195: 77, -4196: 77, -4197: 77, -4198: 77,
        -4199: 78, -4200: 78, -4201: 79, -4202: 79,
    }
    for x, top_y in north_heights.items():
        for y in range(78, top_y + 1):
            mat = "andesite" if y == 78 else ("cracked_stone_bricks" if y == top_y else "bricks")
            wb.set_block(x, y, nz0, mat)
        if top_y >= 78 and x % 2 == 0:
            wb.put_collapsible((x, top_y + 1, nz0), "bricks", "up", up_ew(4, 12))
    for x, top_y in south_heights.items():
        for y in range(78, top_y + 1):
            mat = "andesite" if y == 78 else ("cracked_stone_bricks" if y == top_y else "bricks")
            wb.set_block(x, y, nz1, mat)
        if top_y >= 78 and x % 2 == 1:
            wb.put_collapsible((x, top_y + 1, nz1), "bricks", "up", up_ew(4, 12))
    # Ruined West Gable corner stubs (X=-4202, leaving Z=3311..3316 wide open to NW dirt trail!)
    for z, top_y in ((3309, 79), (3310, 78), (3317, 78), (3318, 79)):
        for y in range(78, top_y + 1):
            wb.set_block(nx0_ruin, y, z, "bricks" if y > 78 else "andesite")

    # Connected ASYMMETRIC Jagged Roof Overhangs & Exposed Angled Timber Rafters at X=-4190..-4192!
    # North pitch shears off tightly at X=-4190 while South pitch & broken rafters tear jaggedly out to X=-4192!
    for dz in (1, 2):
        zn = 3307 + dz
        yb = 83 + (dz // 2)
        d_top = up_ns(0, 8) if dz % 2 == 0 else up_ns(8, 16)
        wb.put_collapsible((-4190, yb, zn), "nether_bricks", "up", d_top)
    wb.put_collapsible((-4190, 84, 3310), "spruce_wood", "up", up_ns(8, 16))
    for dz in (1, 2, 3, 4, 5):
        zs = 3320 - dz
        yb = 83 + (dz // 2)
        d_top = up_ns(8, 0) if dz % 2 == 0 else up_ns(16, 8)
        wb.put_collapsible((-4190, yb, zs), "nether_bricks", "up", d_top)
        if dz in (2, 3, 4):
            wb.put_collapsible((-4191, yb, zs), "nether_bricks" if dz == 3 else "spruce_wood", "up", d_top)
        if dz == 3:
            wb.put_collapsible((-4192, yb, zs), "spruce_wood", "up", d_top)
    # Jagged cantilevered broken spruce_wood ridge beam projecting cleanly 2 m past X=-4189!
    wb.set_block(-4190, 85, 3314, "spruce_wood", axis="x")
    wb.put_collapsible((-4190, 85, 3313), "spruce_wood", "down", down_ew(8, 16))
    wb.put_collapsible((-4191, 85, 3314), "spruce_wood", "down", down_ew(6, 16))
    # Asymmetric broken upper gable timber framing under standing cut edge at X=-4189
    for z in (3309, 3317, 3318):
        wb.set_block(nx0_stand, 83, z, "spruce_planks")
    for z in (3315, 3316):
        wb.set_block(nx0_stand, 84, z, "spruce_wood", axis="z")
    wb.set_block(nx0_stand, 85, 3314, "spruce_wood", axis="x")

    # Conical Brick & Timber Rubble Mounds inside & spilling slightly out of the collapsed West bay!
    _add_rubble_mound(wb, -4195, FLR_Y, 3310, rx=3.6, rz=2.1, max_h=2, salt=418)
    _add_rubble_mound(wb, -4199, FLR_Y, 3317, rx=3.2, rz=2.0, max_h=2, salt=421)
    _add_rubble_mound(wb, -4192, FLR_Y, 3318, rx=2.6, rz=1.8, max_h=2, salt=424)

    # Fallen Diagonal Weathered spruce_wood Roof Rafters resting solidly from broken walls onto rubble!
    wb.set_block(-4193, 79, 3309, "spruce_wood", axis="z")
    wb.set_block(-4193, 78, 3310, "spruce_wood", axis="z")
    wb.set_block(-4193, 78, 3311, "spruce_wood", axis="z")
    wb.set_block(-4198, 78, 3311, "spruce_wood", axis="x")
    wb.set_block(-4197, 78, 3311, "spruce_wood", axis="x")
    wb.set_block(-4196, 78, 3311, "spruce_wood", axis="x")
    wb.set_block(-4193, 79, 3318, "spruce_wood", axis="z")
    wb.set_block(-4193, 78, 3317, "spruce_wood", axis="z")


# =============================================================================
# PHASE 5: SW AGRICULTURAL LANDMARK — RUSTED STEEL FEED-SILO HOPPER TOWER
#          (X=-4211..-4205, Z=3335..3341, Y=78..95) + PIG TROUGHS + FARM WAGON
# =============================================================================

def build_agricultural_landmark(wb: StudioWorkbench):
    # 5A. Paved Concrete Loading Apron under & around Feed-Silo Tower (X=-4212..-4203, Z=3334..3343)
    for x in range(-4212, -4202):
        for z in range(3334, 3344):
            is_border = (x == -4212 or z in (3334, 3343))
            wb.set_block(x, GND_Y, z, "stone_bricks" if is_border else concrete_slab(x, z, salt=107))

    # 5B. FOUR Heavy Grounded Concrete Piers & Riveted Steel Support Legs (Y=78..83)
    #     Leaves a 3x3 m clear drive-under feed-wagon loading bay (X=-4209..-4207, Z=3337..3339, Y=78..81)!
    leg_coords = [(-4210, 3336), (-4206, 3336), (-4210, 3340), (-4206, 3340)]
    for lx, lz in leg_coords:
        wb.set_block(lx, GND_Y, lz, "magenta_wool")
        wb.set_block(lx, 78, lz, "stone_bricks")
        for y in range(79, 85):
            wb.set_block(lx, y, lz, "redstone_ore" if y in (79, 82, 84) else "nether_bricks")
    # 45-deg battered concrete footing skirts on outer sides of all 4 silo piers
    wb.put_collapsible((-4211, 78, 3336), "stone_bricks", "up", up_ew(2, 14))
    wb.put_collapsible((-4211, 78, 3340), "stone_bricks", "up", up_ew(2, 14))
    wb.put_collapsible((-4205, 78, 3336), "stone_bricks", "up", up_ew(14, 2))
    wb.put_collapsible((-4205, 78, 3340), "stone_bricks", "up", up_ew(14, 2))
    # Perimeter horizontal steel ring tie-beams at Y=82 + upper steel cross-bracing on West face (Y=81)
    for x in (-4209, -4208, -4207):
        wb.put_collapsible((x, 82, 3336), "redstone_ore", "down", (8, 8, 8, 8))
        wb.put_collapsible((x, 82, 3340), "redstone_ore", "down", (8, 8, 8, 8))
    for z in (3337, 3338, 3339):
        wb.put_collapsible((-4210, 82, z), "redstone_ore", "down", (8, 8, 8, 8))
        wb.put_collapsible((-4206, 82, z), "redstone_ore", "down", (8, 8, 8, 8))
        put_bars(wb, -4210, 81, z, n=True, s=True)

    # 5C. Tapered Conical Steel Hopper Funnel (Y=82..84, centered at X=-4208, Z=3338)
    hx, hz = -4208, 3338
    # Y=84 upper hopper ring (5x5 beveled underside around 3x3 core)
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            x, z = hx + dx, hz + dz
            if (x, z) in leg_coords:
                continue
            if abs(dx) == 2 or abs(dz) == 2:
                if dx == -2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ew(6, 16))
                elif dx == 2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ew(16, 6))
                elif dz == -2:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ns(6, 16))
                else:
                    wb.put_collapsible((x, 84, z), "nether_bricks", "down", down_ns(16, 6))
            else:
                wb.set_block(x, 84, z, "nether_bricks")
    # Y=83 lower steel funnel cone (3x3 beveled)
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            x, z = hx + dx, hz + dz
            if dx == 0 and dz == 0:
                wb.set_block(x, 83, z, "cyan_terracotta")
            elif dx == -1 and dz == 0:
                wb.put_collapsible((x, 83, z), "nether_bricks", "down", down_ew(4, 16))
            elif dx == 1 and dz == 0:
                wb.put_collapsible((x, 83, z), "nether_bricks", "down", down_ew(16, 4))
            elif dz == -1 and dx == 0:
                wb.put_collapsible((x, 83, z), "nether_bricks", "down", down_ns(4, 16))
            elif dz == 1 and dx == 0:
                wb.put_collapsible((x, 83, z), "nether_bricks", "down", down_ns(16, 4))
            else:
                wb.put_collapsible((x, 83, z), "nether_bricks", "down", (8, 8, 8, 8))
    # Y=82 central steel feed discharge nozzle (4 full meters clear underneath!)
    wb.put_collapsible((hx, 82, hz), "cyan_terracotta", "down", (10, 10, 10, 10))

    # 5D. Tall Chamfered Octagonal Weathered Steel Silo Drum (Y=85..91, 5x5 octagon — cohesive rust-galvanized tone!)
    for y in range(85, 92):
        # Cohesive weathered rusted steel drum with riveted bottom/top hoop bands (NO zebra stripes!)
        if y in (85, 91):
            ring_mat = "redstone_ore"
        elif y <= 87:
            ring_mat = "nether_bricks"
        else:
            ring_mat = "cyan_terracotta"
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                x, z = hx + dx, hz + dz
                is_corner = (abs(dx) == 2 and abs(dz) == 2)
                is_outer = (abs(dx) == 2 or abs(dz) == 2)
                if is_corner:
                    continue
                if is_outer:
                    w = fbm(x + y * 0.4, z, 113)
                    if ring_mat == "cyan_terracotta" and w < 0.46:
                        mat = "nether_bricks"
                    elif ring_mat == "nether_bricks" and w > 0.72:
                        mat = "cyan_terracotta"
                    else:
                        mat = ring_mat
                    wb.set_block(x, y, z, mat)
                elif y in (85, 91):
                    wb.set_block(x, y, z, "nether_bricks")

    # 5E. Conical FramedBlocks Rusted Metal Silo Cap Roof (Y=92..94) + Breather Vent (Y=95)
    # Y=92 outer sloped ring (5x5 minus corners) + solid 3x3 core
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            x, z = hx + dx, hz + dz
            if abs(dx) == 2 and abs(dz) == 2:
                wb.put_collapsible((x, 92, z), "nether_bricks", "up", (4, 4, 4, 4))
            elif dx == -2:
                wb.put_collapsible((x, 92, z), "nether_bricks", "up", up_ew(2, 12))
            elif dx == 2:
                wb.put_collapsible((x, 92, z), "nether_bricks", "up", up_ew(12, 2))
            elif dz == -2:
                wb.put_collapsible((x, 92, z), "nether_bricks", "up", up_ns(2, 12))
            elif dz == 2:
                wb.put_collapsible((x, 92, z), "nether_bricks", "up", up_ns(12, 2))
            else:
                wb.set_block(x, 92, z, "nether_bricks")
    # Y=93 upper conical slope (3x3)
    for dx in range(-1, 2):
        for dz in range(-1, 2):
            x, z = hx + dx, hz + dz
            if dx == 0 and dz == 0:
                wb.set_block(x, 93, z, "cyan_terracotta")
            elif dx == -1 and dz == 0:
                wb.put_collapsible((x, 93, z), "nether_bricks", "up", up_ew(2, 14))
            elif dx == 1 and dz == 0:
                wb.put_collapsible((x, 93, z), "nether_bricks", "up", up_ew(14, 2))
            elif dz == -1 and dx == 0:
                wb.put_collapsible((x, 93, z), "nether_bricks", "up", up_ns(2, 14))
            elif dz == 1 and dx == 0:
                wb.put_collapsible((x, 93, z), "nether_bricks", "up", up_ns(14, 2))
            else:
                wb.put_collapsible((x, 93, z), "nether_bricks", "up", (7, 7, 7, 7))
    # Y=94 peak cap + Y=95 slender galvanized steel breather vent pipe
    wb.put_collapsible((hx, 94, hz), "cyan_terracotta", "up", (10, 10, 10, 10))
    put_post(wb, (hx, 95, hz), "iron_block", axis="y")

    # 5F. Sleek Angled Steel Feed Auger Conveyor Pipe bridging Silo Drum -> South Barn West Gable!
    #     Slopes smoothly along Z=3339 from Silo East face (-4206, 85, 3339) into South Barn (-4202, 84, 3339)!
    wb.put_collapsible((-4205, 85, 3339), "cyan_terracotta", "up", up_ew(16, 10))
    wb.put_collapsible((-4204, 85, 3339), "redstone_ore", "up", up_ew(10, 4))
    wb.put_collapsible((-4204, 84, 3339), "cyan_terracotta", "down", down_ew(4, 14))
    wb.put_collapsible((-4203, 84, 3339), "cyan_terracotta", "down", down_ew(14, 10))

    # 5G. Concrete Kolkhoz Pig-Feeding Troughs (immediately recognizable farm architecture!)
    #     Trough 1: Just north of Feed-Silo apron (X=-4209..-4205, Z=3333 — clear of NW road!)
    #     Trough 2: Along courtyard NW edge outside North Barn collapse (X=-4198..-4194, Z=3322)
    for tx0, tx1, tz in ((-4209, -4205, 3333), (-4198, -4194, 3322)):
        for x in range(tx0, tx1 + 1):
            wb.set_block(x, GND_Y, tz, "stone_bricks")
            if x in (tx0, tx1):
                wb.put_collapsible((x, 78, tz), "stone_bricks", "up", (10, 10, 10, 10))
            else:
                wb.set_block(x, 78, tz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")

    # 5H. Weathered Wooden Soviet Farm Flatbed Cart/Wagon parked off the NW track (X=-4208..-4204, Z=3316..3318)
    #     Slim iron-rimmed vertical wheels at Y=78, timber flatbed at Y=79, slatted spruce_fence rails!
    for wx in (-4208, -4205):
        wb.put_collapsible((wx, 78, 3316), "nether_bricks", "south", (6, 6, 6, 6))
        wb.put_collapsible((wx, 78, 3318), "nether_bricks", "north", (6, 6, 6, 6))
        put_post(wb, (wx, 78, 3317), "nether_bricks", axis="z")
    # Timber wagon flatbed (X=-4208..-4205, Z=3316..3318, Y=79) + slatted wooden side rails
    for wx in range(-4208, -4204):
        for wz in (3316, 3317, 3318):
            wb.put_collapsible((wx, 79, wz), "spruce_planks", "up", (6, 6, 6, 6))
            if wz in (3316, 3318):
                wb.set_block(
                    wx, 80, wz, "spruce_fence",
                    north="false", south="false",
                    east=str(wx < -4205).lower(), west=str(wx > -4208).lower(),
                    waterlogged="false",
                )
    wb.put_collapsible((-4204, 78, 3317), "spruce_wood", "up", up_ew(8, 2), camo_props={"axis": "x"})


# =============================================================================
# PHASE 6: DECLARATIVE ZCRAFT INTERIORS, COURTYARD CAMPFIRE & CLUTTER
#          (100% ASSERTED — ZERO SILENT DROPS!)
# =============================================================================

def dress_all_props(wb: StudioWorkbench):
    dropped: list[str] = []

    with wb.create_solver() as solver:
        # Reserve ALL main walkways, doorways, vehicle lanes, and sightlines FIRST!
        # 1) Eastern highway entry & main farm courtyard carriageway (Z=3326..3333)
        solver.reserve_corridor(-4206, -4146, FLR_Y, 3326, 3333, height=4, label="east_courtyard_carriageway")
        # 2) South Barn East Double Doors -> Living Quarters main aisle -> Partition Door -> West Service Door
        solver.reserve_doorway((-4170, FLR_Y, 3341), "east", depth=2, half_width=2, label="south_barn_east_doors")
        solver.reserve_doorway((-4179, FLR_Y, 3337), "north", depth=2, half_width=1, label="south_barn_courtyard_door")
        solver.reserve_doorway((-4186, FLR_Y, 3341), "east", depth=2, half_width=1, label="south_barn_partition_door")
        solver.reserve_doorway((-4202, FLR_Y, 3341), "west", depth=2, half_width=1, label="south_barn_west_door")
        solver.reserve_corridor(-4185, -4171, FLR_Y, 3340, 3342, height=3, label="south_barn_quarters_aisle")
        solver.reserve_corridor(-4180, -4179, FLR_Y, 3337, 3342, height=3, label="south_barn_campfire_link")
        solver.reserve_corridor(-4201, -4187, FLR_Y, 3339, 3339, height=3, label="south_barn_store_north_aisle")
        solver.reserve_corridor(-4201, -4187, FLR_Y, 3344, 3344, height=3, label="south_barn_store_south_aisle")
        # 3) North Barn East Tractor Bay -> Central Workshop Drive Lane -> South Courtyard Bay -> West Collapse Path
        solver.reserve_doorway((-4169, FLR_Y, 3313), "east", depth=2, half_width=2, label="north_barn_east_bay")
        solver.reserve_doorway((-4177, FLR_Y, 3319), "south", depth=2, half_width=2, label="north_barn_south_bay")
        solver.reserve_corridor(-4202, -4169, FLR_Y, 3313, 3315, height=4, label="north_barn_tractor_lane")
        # 4) Under Feed-Silo loading bay
        solver.reserve_corridor(-4209, -4207, FLR_Y, 3337, 3339, height=3, label="silo_loading_bay")

        def must_place(
            pid: str,
            pos: tuple[int, int, int],
            desired_front: str,
            role: str,
            group: str,
            *,
            raw_facing: str | None = None,
            allow_tabletop: bool = False,
            allow_in_reservation: bool = False,
            require_front_clear: bool = True,
        ):
            item = solver.try_place_exact(
                pid, pos, desired_front=desired_front, raw_facing=raw_facing,
                role=role, group=group, allow_tabletop=allow_tabletop,
                allow_in_reservation=allow_in_reservation,
                require_front_clear=require_front_clear,
            )
            if item is None:
                last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"{pid}@{pos}(front={desired_front}, group={group}): {last_reason}")
            return item

        # =====================================================================
        # A. SOUTH BARN ROOM A — STALKER GUARD & LIVING QUARTERS (X=-4185..-4171, Z=3338..3346)
        # =====================================================================
        # 1) Electrical Switchboard feeding South Barn bunker_cable & 4 deng_1 lamps!
        must_place("dian_xiang_5", (-4171, FLR_Y, 3338), "south", "Распределительный щит базы", "Свиноферма юг")

        # 2) ACTUALLY PLACED Operator Radio & Duty Desk (North wall Z=3338, X=-4183)
        desk = must_place("sfz_zmzhuozi", (-4183, FLR_Y, 3338), "south", "Радиостол дежурного сталкера", "Пост связи Свинофермы")
        must_place("sfz_dengzi", (-4183, FLR_Y, 3339), "north", "Стул дежурного радиста", "Пост связи Свинофермы", require_front_clear=False)
        if desk is not None:
            must_place("sfz_taidengai", (-4184, FLR_Y + 1, 3338), "south", "Настольная лампа радиста", "Пост связи Свинофермы", allow_tabletop=True, require_front_clear=False)
            must_place("bi_ji_ben", (-4183, FLR_Y + 1, 3338), "south", "Полевой ноутбук учёта", "Пост связи Свинофермы", allow_tabletop=True, require_front_clear=False)
            must_place("sfz_laoshishouyinji", (-4182, FLR_Y + 1, 3338), "south", "Радиоприёмник поста", "Пост связи Свинофермы", allow_tabletop=True, require_front_clear=False)

        # 3) Kitchen & Ration Corner along NE wall (X=-4176..-4173, Z=3338)
        must_place("sfz_bingxiang", (-4176, FLR_Y, 3338), "south", "Холодильник провизии", "Быт сталкеров")
        must_place("sfz_huojiaman", (-4174, FLR_Y, 3338), "south", "Стеллаж сухпайков и провизии", "Быт сталкеров")

        # 4) Stalker Dining & Briefing Table Group in center-south-east (X=-4174, Z=3343..3344)
        #    Leaves main aisle Z=3340..3342 & East Doorway clear!
        d_tbl = must_place("zhuo_zi_2", (-4174, FLR_Y, 3344), "north", "Обеденный стол смены", "Быт сталкеров", require_front_clear=False)
        must_place("sfz_dengzi", (-4174, FLR_Y, 3343), "south", "Стул у обеденного стола 1", "Быт сталкеров", require_front_clear=False)
        must_place("sfz_dengzi", (-4172, FLR_Y, 3344), "west", "Стул у обеденного стола 2", "Быт сталкеров", require_front_clear=False)
        if d_tbl is not None:
            must_place("sfz_dishangguantou_1", (-4173, FLR_Y + 1, 3344), "north", "Консервы на обеденном столе", "Быт сталкеров", allow_tabletop=True, require_front_clear=False)

        # 5) THREE Stalker Bunks + Personal Lockers along South Wall (X=-4185..-4178, Z=3345..3346)
        #    sfz_mubanchuang_2 facing="north" occupies Z=3345..3346 (dz=-1..0 when front=north -> check via wall snap!)
        #    Place 3 bunks spaced neatly with lockers & personal backpacks!
        for bx, b_lbl in ((-4185, "Койка сталкера 1"), (-4183, "Койка сталкера 2"), (-4180, "Койка сталкера 3")):
            bunk = solver.place_against_wall("sfz_mubanchuang_2", "south", 3347, bx, FLR_Y, role=b_lbl, group="Казарма Свинофермы")
            if bunk is None:
                last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"sfz_mubanchuang_2@x={bx}: {last_reason}")
        # Personal metal gear lockers between/flanking bunks (strictly flush to South wall Z=3347!)
        for lx, l_lbl in ((-4181, "Личный шкафчик сталкера 1"), (-4178, "Личный шкафчик сталкера 2")):
            lck = solver.place_against_wall("sfz_huangsetiepigui", "south", 3347, lx, FLR_Y, role=l_lbl, group="Казарма Свинофермы")
            if lck is None:
                last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"sfz_huangsetiepigui@x={lx}: {last_reason}")
        must_place("sfz_lvsebeibao", (-4184, FLR_Y, 3345), "north", "Рюкзак у койки", "Казарма Свинофермы", require_front_clear=False)
        must_place("sfz_heisebeibao", (-4179, FLR_Y, 3345), "north", "Вещмешок у койки", "Казарма Свинофермы", require_front_clear=False)
        must_place("sfz_yiliaoxiangzi", (-4185, FLR_Y, 3343), "east", "Дежурная аптечка базы", "Казарма Свинофермы", require_front_clear=False)
        must_place("sfz_lajitong", (-4171, FLR_Y, 3346), "north", "Мусорный бак у входа", "Быт сталкеров", require_front_clear=False)

        # Quarters role-linked floor clutter (outside aisles & doorways!)
        must_place("sfz_sanluodebaozhi", (-4182, FLR_Y, 3343), "north", "Газеты и заметки у коек", "Мусор казармы", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-4176, FLR_Y, 3344), "south", "Пустая бутылка у печки", "Мусор казармы", require_front_clear=False)
        must_place("sfz_laji_4", (-4175, FLR_Y, 3339), "south", "Упаковка пайков у холодильника", "Мусор казармы", require_front_clear=False)

        # =====================================================================
        # B. SOUTH BARN ROOM B — GEAR, FEED & SUPPLY STORE (X=-4201..-4187, Z=3338..3346)
        #    Structured shelving aisles + central weapon cleaning bench & feed sacks!
        # =====================================================================
        # North Wall Shelving Row (Z=3338, facing south into north aisle Z=3340!)
        for pid, rx, role in (
            ("sfz_tiejiazichang", -4199, "Стеллаж снаряжения (СЗ)"),
            ("sfz_huojiaman", -4196, "Полка с припасами"),
            ("sfz_tiejiazichang", -4193, "Стеллаж хозинвентаря"),
            ("sfz_cangkuxiangzi", -4189, "Складской ящик снабжения"),
        ):
            item = solver.place_against_wall(pid, "north", 3337, rx, FLR_Y, role=role, group="Склад Свинофермы")
            if item is None:
                last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"{pid}@north(x={rx}): {last_reason}")

        # South Wall Heavy Supply, Armory Rack & Crates Row (Z=3346, facing north into south aisle Z=3344!)
        # sfz_qiangjiazi sits FLUSH against South brick wall Z=3347 so its pegboard back is cleanly hidden!
        for pid, rx, role in (
            ("sfz_huowujia", -4200, "Грузовой стеллаж склада"),
            ("sfz_huojiaman", -4197, "Заполненный стеллаж припасов"),
            ("sfz_qiangjiazi", -4193, "Оружейная стойка сталкеров у стены"),
            ("sfz_tiejiazichang", -4189, "Стеллаж боеприпасов и тары"),
        ):
            item = solver.place_against_wall(pid, "south", 3347, rx, FLR_Y, role=role, group="Склад Свинофермы")
            if item is None:
                last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"{pid}@south(x={rx}): {last_reason}")
        must_place("sfz_csdanyaoxiang", (-4191, FLR_Y, 3346), "north", "Ящик с патронами у оружейной стойки", "Склад Свинофермы", require_front_clear=False)

        # Central Island Row (Z=3342, X=-4198..-4190) — breaks up the 15x9 m hall into TWO crisp aisles!
        # Rugged weathered wooden weapon-cleaning bench + stacked wooden military crates + kolkhoz feed sacks!
        w_bench = must_place("zhuo_zi_5", (-4191, FLR_Y, 3342), "north", "Стол чистки оружия и снаряжения", "Остров склада", require_front_clear=False)
        if w_bench is not None:
            must_place("sfz_gongjuxiang", (-4191, FLR_Y + 1, 3342), "north", "Набор инструмента для чистки оружия", "Остров склада", allow_tabletop=True, require_front_clear=False)
            must_place("sfz_csdanyaoxiang", (-4190, FLR_Y + 1, 3342), "north", "Патронный ящик на столе чистки", "Остров склада", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_duidiewuqimuxiang", (-4194, FLR_Y, 3342), "north", "Штабель оружейных и хозяйственных ящиков", "Остров склада", require_front_clear=False)
        must_place("guo_s_hi_dai_1", (-4197, FLR_Y, 3342), "south", "Штабель колхозных мешков комбикорма", "Остров склада", raw_facing="south", require_front_clear=False)
        must_place("sfz_zhixiang", (-4187, FLR_Y, 3338), "south", "Коробка запчастей и ЗИП у перегородки", "Остров склада", require_front_clear=False)

        # Supply Store role-linked unpacking clutter
        must_place("sfz_zhixiang", (-4195, FLR_Y, 3338), "south", "Коробки снабжения у стеллажей", "Мусор склада", require_front_clear=False)
        must_place("sfz_laji_5", (-4195, FLR_Y, 3345), "north", "Обрывки упаковки у поддонов", "Мусор склада", require_front_clear=False)
        must_place("sfz_wenjian_33", (-4190, FLR_Y, 3341), "north", "Накладные склада на полу", "Мусор склада", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4201, FLR_Y, 3345), "east", "Щепки тары у западного выхода", "Мусор склада", require_front_clear=False)

        # =====================================================================
        # C. NORTH BARN — TRACTOR REPAIR & FEED WORKSHOP (X=-4188..-4170, Z=3309..3318)
        # =====================================================================
        # 1) Electrical Switchboard + Exterior-Vented Diesel Generator along NE wall (Z=3309)!
        must_place("dian_xiang_6", (-4171, FLR_Y, 3309), "south", "Силовой электрощит мастерской", "Мастерская север")
        must_place("sfz_fadianji", (-4174, FLR_Y, 3309), "south", "Дизель-генератор с вытяжкой наружу", "Мастерская север")
        must_place("sfz_dianping", (-4176, FLR_Y, 3309), "south", "Тракторный аккумулятор у генератора", "Мастерская север", require_front_clear=False)

        # 2) ACTUALLY PLACED Heavy Repair Workbench gong_zuo_tai_2 + Tool & Parts Wall (North wall Z=3309..3310)!
        wb_item = solver.place_against_wall("gong_zuo_tai_2", "north", 3308, -4181, FLR_Y, role="Главный верстак мастерской", group="Мастерская север")
        if wb_item is None:
            last_reason = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
            dropped.append(f"gong_zuo_tai_2@north(x=-4181): {last_reason}")
        must_place("wu_zi_xiang_3", (-4183, FLR_Y, 3309), "south", "Инструментальная тумба механика", "Мастерская север")
        must_place("sfz_duidiepeijianxiang", (-4186, FLR_Y, 3310), "south", "Ящики тракторных запчастей", "Мастерская север", require_front_clear=False)
        must_place("sfz_gongjuxiang", (-4179, FLR_Y, 3309), "south", "Чемодан с гаечными ключами", "Мастерская север", require_front_clear=False)
        must_place("ti_zi_1", (-4188, FLR_Y, 3311), "east", "Ремонтная стремянка", "Мастерская север", require_front_clear=False)

        # 3) South Workshop Wall: Fuel Barrels, Feed & Farm Equipment Storage (Z=3318, flanking South Bay X=-4179..-4176!)
        must_place("you_tong_1", (-4172, FLR_Y, 3318), "north", "Бочки солярки и масла", "ГСМ мастерской", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-4174, FLR_Y, 3318), "north", "Канистра топлива", "ГСМ мастерской", require_front_clear=False)
        must_place("sfz_huowujia", (-4182, FLR_Y, 3318), "north", "Стеллаж сельхоззапчастей", "Склад мастерской", require_front_clear=False)
        must_place("sfz_cangkuxiangzi", (-4185, FLR_Y, 3318), "north", "Ящик сельхоззапчастей мастерской", "Склад мастерской", require_front_clear=False)
        must_place("sfz_youtong", (-4188, FLR_Y, 3318), "north", "Ржавая бочка отработки", "Склад мастерской", require_front_clear=False)
        must_place("di_niu_1", (-4165, FLR_Y, 3318), "north", "Ручная тележка-рохля у въезда мастерской", "Хоздвор фермы", require_front_clear=False)

        # 4) Workshop & Western Collapse Debris Clutter
        must_place("sfz_peijianxiang", (-4180, FLR_Y, 3312), "south", "Лоток с деталями у верстака", "Мусор мастерской", require_front_clear=False)
        must_place("sfz_laji_3", (-4173, FLR_Y, 3311), "west", "Ветошь и стружка у генератора", "Мусор мастерской", require_front_clear=False)
        must_place("sfz_laji_5", (-4183, FLR_Y, 3316), "north", "Упаковка запчастей на полу", "Мусор мастерской", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-4191, FLR_Y, 3312), "south", "Битый кирпич обрушения", "Обвал западного крыла", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4195, FLR_Y, 3316), "north", "Обломки стропил обвала", "Обвал западного крыла", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-4201, FLR_Y, 3312), "east", "Рассыпанный битый кирпич западного пролома", "Обвал западного крыла", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4199, FLR_Y, 3312), "south", "Обломанные доски крыши у пролома", "Обвал западного крыла", require_front_clear=False)

        # =====================================================================
        # D. COURTYARD CAMPFIRE NOOK (EXACTLY ONE FIRE!), FARM SILO & GATE COVER
        # =====================================================================
        # 1) THE SINGLE COURTYARD CAMPFIRE (strictly sheltered & open to sky — ZERO duplicate fires!)
        must_place("sfz_gouhuo", (-4184, FLR_Y, 3333), "south", "Единственный костёр лагеря во дворе", "Лагерь Свинофермы", require_front_clear=False, allow_in_reservation=True)
        must_place("sfz_lvsebeibao", (-4187, FLR_Y, 3335), "north", "Рюкзак под навесом костра", "Лагерь Свинофермы", require_front_clear=False)
        must_place("sfz_cangkuxiangzi", (-4185, FLR_Y, 3336), "north", "Ящик припасов под навесом", "Лагерь Свинофермы", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-4183, FLR_Y, 3334), "north", "Консервные банки у костра", "Лагерь Свинофермы", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-4181, FLR_Y, 3335), "north", "Бутылка у лавки", "Лагерь Свинофермы", require_front_clear=False)
        must_place("sfz_laji_4", (-4186, FLR_Y, 3332), "south", "Бытовой сор стоянки сталкеров", "Лагерь Свинофермы", require_front_clear=False, allow_in_reservation=True)

        # 2) SW Feed-Silo Apron & Farm Courtyard Props (strictly off main vehicle lane Z=3326..3333!)
        must_place("guo_s_hi_dai_1", (-4211, FLR_Y, 3338), "east", "Мешки комбикорма у кормового бункера", "Кормовой бункер", require_front_clear=False)
        must_place("sfz_diancangbandui", (-4208, FLR_Y, 3342), "north", "Поддоны под мешки у бункера", "Кормовой бункер", require_front_clear=False)
        must_place("sfz_youtong", (-4205, FLR_Y, 3342), "north", "Бочка воды у бункера", "Кормовой бункер", require_front_clear=False)
        must_place("sfz_mubandui", (-4189, FLR_Y, 3322), "south", "Штабель досок у северного сарая", "Хоздвор фермы", require_front_clear=False)
        must_place("sfz_youtong", (-4172, FLR_Y, 3321), "south", "Топливная бочка у мастерской", "Хоздвор фермы", require_front_clear=False)
        must_place("sfz_diancangbandui", (-4167, FLR_Y, 3321), "south", "Поддоны у въезда мастерской", "Хоздвор фермы", require_front_clear=False)

        # 3) Low Flanking Gate Perimeter Cover (strictly OUTSIDE Z=3326..3334 carriageway!)
        must_place("sfz_xiao_sha_qiang", (-4161, FLR_Y, 3323), "east", "Фланговое прикрытие у северной опоры ворот", "Въезд фермы", require_front_clear=False)
        must_place("sfz_xiao_sha_qiang", (-4161, FLR_Y, 3337), "east", "Фланговое прикрытие у южной опоры ворот", "Въезд фермы", require_front_clear=False)
        must_place("sfz_laji_5", (-4160, FLR_Y, 3338), "north", "Сор у южной опоры ворот", "Въезд фермы", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 7: HARD ENGINEERING & AUDIT INVARIANT ASSERTIONS
# =============================================================================

def assert_engineering_invariants(wb: StudioWorkbench):
    # 1. Assert 100% OPEN 7-9 m wide x 5 m tall Eastern Highway Vehicle Entry (X=-4164..-4146, Z=3326..3334, Y=78..82)!
    for x in range(-4164, -4145):
        for z in range(3326, 3335):
            assert wb.name((x, GND_Y, z)) not in AIR, f"Hole in eastern approach road at {(x, GND_Y, z)}"
            for y in range(FLR_Y, FLR_Y + 5):
                blk = wb.name((x, y, z))
                assert blk in AIR, f"HIGHWAY ENTRY OBSTRUCTED at {(x, y, z)}: {blk}"

    # 2. Assert continuous >= 5 m wide Courtyard Vehicle Corridor (X=-4204..-4164, Z=3326..3331, Y=78..81)!
    for x in range(-4204, -4164):
        for z in range(3326, 3332):
            assert wb.name((x, GND_Y, z)) not in AIR, f"Hole in courtyard carriageway at {(x, GND_Y, z)}"
            for y in range(FLR_Y, FLR_Y + 4):
                blk = wb.name((x, y, z))
                assert blk in AIR, f"COURTYARD LANE OBSTRUCTED at {(x, y, z)}: {blk}"

    # 3. Assert ZERO legacy/banned blocks survive anywhere inside ownership bounds!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                n = wb.name((x, y, z))
                assert n not in LEGACY_PURGE_BLOCKS, f"Banned/legacy block survived at {(x, y, z)}: {n}"
                if n == "minecraft:cobblestone_wall" and -4198 <= x <= -4194 and 3325 <= z <= 3331:
                    raise AssertionError(f"Courtyard cobblestone_wall frame survived at {(x, y, z)}")

    # 4. Assert EXACTLY ONE fire on the entire farm & ALL critical props landed!
    prop_counts = Counter(p["id"] for p in wb.prop_log)
    assert prop_counts["sfz_gouhuo"] == 1, f"Expected EXACTLY 1 campfire, got {prop_counts['sfz_gouhuo']}"
    assert prop_counts["sfz_ranhaodetietong"] == 0, f"Forbidden duplicate burn barrel: {prop_counts['sfz_ranhaodetietong']}"
    assert prop_counts["firebarrol_2"] == 0, f"Forbidden duplicate fire barrel: {prop_counts['firebarrol_2']}"
    assert prop_counts["deng_1"] == 7, f"Expected 7 deng_1 ceiling lamps (4 South + 3 North), got {prop_counts['deng_1']}"
    assert prop_counts["dian_xiang_5"] >= 1, "South Barn electrical panel dian_xiang_5 missing!"
    assert prop_counts["dian_xiang_6"] >= 1, "North Barn electrical panel dian_xiang_6 missing!"
    assert prop_counts["sfz_zmzhuozi"] >= 1, "South Barn operator radio desk sfz_zmzhuozi missing!"
    assert prop_counts["gong_zuo_tai_2"] >= 1, "North Barn workbench gong_zuo_tai_2 missing!"
    assert prop_counts["sfz_fadianji"] >= 1, "North Barn diesel generator sfz_fadianji missing!"
    assert prop_counts["sfz_mubanchuang_2"] == 3, f"Expected 3 stalker bunks, got {prop_counts['sfz_mubanchuang_2']}"
    assert prop_counts["guo_s_hi_dai_1"] >= 2, f"Expected >=2 stacked feed sack groups, got {prop_counts['guo_s_hi_dai_1']}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_site_cells(wb)
    purge_legacy_and_grade_roads(wb)
    build_east_farm_gate(wb)
    build_south_barn(wb)
    build_north_barn(wb)
    build_agricultural_landmark(wb)
    dress_all_props(wb)
    assert_engineering_invariants(wb)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Export standalone dry-run preview world (region/*.mca + project_y_zones.json) WITHOUT touching saves/projecty-world!"""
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

    # Copy adjacent region files covering +80 m context for wide GPU renders & critic inspection
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-9, -8):
        for rz in (6, 7):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes transactionally to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export dry-run preview world to this directory (NEVER touches live world)")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on plan/preview and fail on any error")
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
                "prop_counts": dict(sorted(prop_counts.items())),
                "applied_to_live_world": False,
            }
            print("PREVIEW_WORLD_EXPORTED", json.dumps(summary, ensure_ascii=False, indent=2))
            if args.verify:
                from map_verify import print_verify_summary
                rep = wb.verify(VERIFY_BBOX, spec=VERIFY_SPEC, outdoor=True)
                print_verify_summary(rep, limit=30)
                (args.preview_dir / "verify_report.json").write_text(
                    json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8"
                )
                if rep["status"] != "PASS":
                    sys.exit(1)
        finally:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-s06-pig-farm-",
        description="Wave 2 08A: Northern Pig Farm (S06) full architectural rebuild",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
