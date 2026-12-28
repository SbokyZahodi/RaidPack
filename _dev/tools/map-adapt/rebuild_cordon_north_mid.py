"""Builder 02 — Cordon North Industrial Yard: Mid Row (M1..M4), Central Avenue & Real South Gate.

Disjoint ownership bounds (STRICT — zero blocks outside):
    X = -4315..-4255, Y = 80..110, Z = 3048..3172

Shared seam contracts:
  - Yard concrete/asphalt elevation = Y=85 (player feet Y=86).
  - North edge Z=3048 seamlessly joins North KPP road (X=-4304..-4296) & North Apron (Z=3047).
  - West edge X=-4315 seamlessly joins West Row W1..W4 facade line (X=-4316).
  - East edge X=-4262..-4255 (west half of East Alley) is 100% open paved concrete at Y=85.

Architectural Highlights (Svalka Motor Yard / South KPP quality bar):
  1. Central Avenue (X=-4315..-4295, Z=3048..3153):
     - Clears all 5 spruce trees growing through asphalt + fills Z=3124..3134 crater cleanly.
     - Recessed flush cast-iron manholes (iron_trapdoor half=top sunk into Y=85 — zero protrusion).
     - Soviet weathered precast concrete plates, curbstones, and concrete streetlamp masts with
       cantilevered deng_1 floodlights fed by continuous raidpack:bunker_cable (leaving >=12m road lane).
  2. Real South Gate through Z=3154 Perimeter Wall & South Road Apron (Z=3150..3172):
     - Cuts a true 10m-wide vehicle gate (X=-4310..-4301) through Z=3154 with battered concrete piers,
       swung-open heavy riveted steel gate leaves, high overhead steel portal gantry with deng_1 lights,
       raised counterweight boom barrier, authentic 3D PO-2 fence wings (sovitwallbot/top + barbed wire),
       side brick KPP guard booth (outside road lane), and graded concrete-to-gravel south road apron
       (Z=3155..3172) leading smoothly onto the flat southern Cordon clearing.
  3. Open East Alley (X=-4262..-4255) & 5m-Wide Cross-Alleys between M1..M4:
     - Completely demolishes legacy Stalwar melon/wool/bedrock/sponge APC/sheds & south stacks.
     - Every cross-alley between M1/M2/M3/M4 and south of M4 is >=5m open concrete.
  4. Four Distinct Soviet Industrial Mid-Row Structures (ZERO clone boxes, ZERO banned materials):
     - M1 (Z=3049..3070): Command/Guard HQ (Briefing Map Room, Radio Dispatch, Secured Armory Cage)
       + attached 2-story Corner Watchtower (X=-4271..-4263, Z=3049..3060) with 100% grounded aligned
       interior concrete staircase, solid parapet sills + grounded glazing, cantilevered armored roof,
       and rooftop radio antenna mast.
     - M2 (Z=3076..3096): True Industrial Cargo Loading Dock — West brick dispatcher/weighing shed,
       elevated 1.0m concrete loading platform facing East Alley for truck tailgates (hazard dock bumpers),
       south 5m-wide FramedBlocks forklift ramp, north personnel stairs, cantilevered mono-pitch steel
       canopy on 6 grounded columns, and sheltered pallet/crate cargo staging.
     - M3 (Z=3102..3124): Tall Vehicle Repair & Garage Bay — wide 7x5m roll-up truck bay opening EAST onto
       East Alley, recessed concrete inspection pit with stairs + ladder, overhead hazard bridge crane,
       Svalka-tier FramedBlocks ZIL-131 blue-and-white service truck (zero cyan_wool/green_terracotta)
       cleanly driveable straight in/out, organic NW roof collapse with angled sagging rafters & 3D rubble
       mound, mechanic workbenches, compressor/gauges, switchgear & continuous bunker_cable.
     - M4 (Z=3130..3148): Ochre-Brick Monitor-Skylight Supply Warehouse — pitched corrugated roof crowned
       by glazed clerestory skylight monitor lantern, visible monolithic FramedBlocks roof beams, storekeeper
       receiving desk, and 4 navigable open-steel ZCraft industrial shelving rows with 3m-wide clear aisles.

Dry-run / preview by default! Pass --preview-dir <dir> to export a full readable preview world copy
(for map_verify.py and gpu_inspector.py). Pass --apply ONLY via coordinator with Minecraft closed.
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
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
from dress_agroprom import AIR, DIRECTION, WorldView, packed_position, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from map_verify import print_verify_summary, verify_region  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import PlanOverlay, WORLD_DEFAULT, framed_camo_state  # noqa: E402
from vignettes import place_archive_wall, place_debris_for_theme, place_operator_desk  # noqa: E402

# EXACT DISJOINT OWNERSHIP BOUNDS (NEVER WRITE OUTSIDE!)
ALLOWED_BOUNDS = (-4315, -4255, 80, 110, 3048, 3172)
GROUND_Y = 85
FLOOR_Y = 86

POST = "framedblocks:framed_post"

# Strict project-specific ban list enforced on BOTH raw blocks AND FramedBlocks camouflage
STRICT_BANNED = frozenset({
    "minecraft:green_terracotta",
    "minecraft:black_concrete",
    "minecraft:purple_wool",
    "minecraft:cyan_wool",
    "minecraft:orange_concrete",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:diamond_block",
    "minecraft:lapis_block",
    "minecraft:melon",
    "minecraft:sponge",
    "minecraft:pumpkin",
    "minecraft:red_bed",
    "minecraft:crafting_table",
    "minecraft:oak_door",
    "minecraft:oak_fence",
    "minecraft:cobweb",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:redstone_lamp",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:jack_o_lantern",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:end_rod",
    "minecraft:light",
    "minecraft:polished_blackstone_button",
})

# Real outside surface entrances for map_verify.py (NEVER cheated inside!)
REAL_VERIFY_SPEC = {
    "entrances": [
        (-4305, FLOOR_Y, 3050),  # Central Avenue north approach (from North KPP)
        (-4306, FLOOR_Y, 3168),  # South Road OUTSIDE the South Gate!
        (-4258, FLOOR_Y, 3113),  # Wide East Alley OUTSIDE M3 truck bay!
        (-4258, FLOOR_Y, 3139),  # Wide East Alley OUTSIDE M4 warehouse east door!
    ],
    "targets": [
        (-4285, FLOOR_Y, 3055),  # M1 Briefing / Map Room
        (-4286, FLOOR_Y, 3063),  # M1 Radio Dispatch Room (open floor in front of duty desk!)
        (-4273, FLOOR_Y, 3066),  # M1 Secured Armory Cage
        (-4268, 93, 3054),       # M1 Watchtower Upper Deck (reached via interior stairs!)
        (-4288, FLOOR_Y, 3086),  # M2 Dispatcher Shed
        (-4273, 87, 3086),       # M2 Elevated Cargo Loading Platform
        (-4275, 83, 3113),       # M3 Inspection Pit underneath ZIL-131 truck!
        (-4278, FLOOR_Y, 3119),  # M3 Mechanic Repair Bay south aisle
        (-4286, FLOOR_Y, 3133),  # M4 Warehouse North Shelving Aisle
        (-4278, FLOOR_Y, 3139),  # M4 Warehouse Central Corridor
        (-4270, FLOOR_Y, 3145),  # M4 Warehouse South Shelving Aisle
        (-4296, FLOOR_Y, 3153),  # South Gate KPP Guard Booth interior
    ],
}


# ---------------------------------------------------------------------------
# Helpers: FramedBlocks Geometry, Posts, Glazing, Strict Assertions
# ---------------------------------------------------------------------------

def up_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_west, d_west, d_east, d_east)


def up_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_north, d_south, d_south, d_north)


def down_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_west, d_west, d_east, d_east)


def down_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_south, d_north, d_north, d_south)


def _check_not_banned(material: str):
    full = material if ":" in material else "minecraft:" + material
    assert full not in STRICT_BANNED, f"STRICT_BANNED material attempted: {full}"
    for tok in ("deepslate", "copper", "basalt", "blackstone", "sign"):
        assert not (full.startswith("minecraft:") and tok in full), f"Disallowed vanilla token '{tok}': {full}"


def _set(wb: StudioWorkbench, x: int, y: int, z: int, material: str, **props):
    _check_not_banned(material)
    wb.set_block(x, y, z, material, **props)


def _fill(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, material: str, **props):
    _check_not_banned(material)
    wb.fill(x0, x1, y0, y1, z0, z1, material, **props)


def _col(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, face: str, depths: tuple[int, int, int, int]):
    _check_not_banned(material)
    wb.put_collapsible(pos, material, face, depths)


def _post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    _check_not_banned(material)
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
    wb.put(pos, state(POST, axis=axis, solid="true", waterlogged="false"), be)
    wb.features["framed_posts"] += 1


def _pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str, stained: bool = True):
    is_x = axis == "x"
    mat = "gray_stained_glass_pane" if stained else "glass_pane"
    _set(
        wb, x, y, z, mat,
        north=str(not is_x).lower(),
        south=str(not is_x).lower(),
        east=str(is_x).lower(),
        west=str(is_x).lower(),
        waterlogged="false",
    )


def _bars(wb: StudioWorkbench, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
    _set(
        wb, x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def _clear_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    """Clear legacy blocks/trees/webs cleanly inside bounds while preserving chests/raidpack doors."""
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)
                if wb.name(p) not in AIR:
                    wb.put(p, state("air"), force=True)


def _assert_prop(wb: StudioWorkbench, pid: str, pos: tuple[int, int, int], facing: str, *, role: str, group: str, allow_floating: bool = False):
    ok = wb.place_prop(pid, pos, facing, role=role, group=group, allow_floating=allow_floating)
    assert ok, f"CRITICAL PROP FAILED TO PLACE: {pid} at {pos} facing={facing} (cell={wb.name(pos)}, below={wb.name((pos[0], pos[1]-1, pos[2]))}, above={wb.name((pos[0], pos[1]+1, pos[2]))})"


def _assert_exact(solver, pid: str, pos: tuple[int, int, int], desired_front: str, *, role: str, group: str, require_front_clear: bool = True, allow_tabletop: bool = False):
    item = solver.try_place_exact(
        pid, pos, desired_front=desired_front, role=role, group=group,
        require_front_clear=require_front_clear, allow_tabletop=allow_tabletop,
    )
    if item is None:
        reasons = [r for r in solver.rejected if r["pid"] == pid and tuple(r["pos"]) == pos]
        raise AssertionError(f"CRITICAL SOLVER PROP DROPPED: {pid} at {pos} front={desired_front} reasons={reasons}")
    return item


def _assert_wall_row(solver, pids: list[str], wall_side: str, wall_coord: int, along_start: int, along_end: int, floor_y: int, *, gap: int = 1, role: str = "", group: str = ""):
    items = solver.place_wall_row(pids, wall_side, wall_coord, along_start, along_end, floor_y, gap=gap, role=role, group=group)
    assert len(items) == len(pids), (
        f"CRITICAL WALL ROW DROPPED PROPS in {group} along {wall_side}={wall_coord}: "
        f"wanted {len(pids)} ({pids}), placed {len(items)} ({[i.pid for i in items]}). "
        f"Recent rejects: {solver.rejected[-6:]}"
    )
    return items


def _floor_concrete(x: int, z: int, *, salt: int = 21, heavy: bool = False) -> str:
    """Cohesive Soviet concrete floor slabs (broad smooth wear zones, ZERO checkerboard 1x1 noise)."""
    wave = math.sin(x * 0.14 + salt * 0.7) * math.cos(z * 0.14 - salt * 0.4)
    if heavy and wave > 0.30:
        return "clay"
    if wave > 0.68:
        return "clay"
    if wave < -0.72:
        return "cobblestone"
    # Broad poured slab banding (4x4 precast plates)
    if (x // 4 + z // 4) % 3 == 0:
        return "stone"
    return "smooth_stone"


def _add_rubble_mound(wb: StudioWorkbench, cx: int, cz: int, radius: float, max_h: int = 2, salt: int = 530, bounds: tuple[int, int, int, int] | None = None):
    """Organic 3D fallen brick & concrete rubble mound using full blocks + FramedBlocks low slopes."""
    r_int = int(math.ceil(radius))
    for x in range(cx - r_int, cx + r_int + 1):
        for z in range(cz - r_int, cz + r_int + 1):
            if bounds and not (bounds[0] <= x <= bounds[1] and bounds[2] <= z <= bounds[3]):
                continue
            d = math.hypot(x - cx, z - cz)
            if d > radius:
                continue
            h_f = max_h * (1.0 - (d / radius) ** 1.35) + (det_hash(x, 0, z, salt) - 0.5) * 0.65
            if h_f <= 0.18:
                continue
            full_h = int(math.floor(h_f))
            frac = h_f - full_h
            for dy in range(full_h):
                h = det_hash(x, dy, z, salt + 1)
                mat = "bricks" if h < 0.50 else ("cracked_stone_bricks" if h < 0.80 else "cobblestone")
                _set(wb, x, FLOOR_Y + dy, z, mat)
            if frac > 0.22:
                d_val = max(3, min(14, int(frac * 16)))
                mat = "bricks" if det_hash(x, full_h, z, salt + 3) < 0.55 else "cobblestone"
                _col(wb, (x, FLOOR_Y + full_h, z), mat, "up", (d_val, max(2, d_val - 2), d_val, max(2, d_val - 1)))


# ---------------------------------------------------------------------------
# PHASE 1: FULL SITE CLEARANCE, CENTRAL AVENUE, EAST ALLEY & CROSS-ALLEYS
# ---------------------------------------------------------------------------

def clear_and_grade_yard(wb: StudioWorkbench):
    # 1A. Clear ALL legacy structures, trees, fences, cobwebs & Stalwar debris inside compound (Z=3048..3154)
    _clear_box(wb, -4315, -4255, FLOOR_Y, 108, 3048, 3154)

    # 1B. Clear blocking trees outside South Gate cleanly inside our bounds (Z<=3172):
    #     T1(-4313, 3162): X=-4315..-4308, Z=3157..3164
    #     T2(-4308, 3157): X=-4313..-4306, Z=3155..3162
    #     T3(-4304, 3169): X=-4306..-4302, Z=3167..3171
    #     T4(-4299, 3172): X=-4302..-4296, Z=3169..3172 (removes overhanging canopy cleanly at South Gate exit!)
    _clear_box(wb, -4315, -4306, FLOOR_Y, 104, 3155, 3165)
    _clear_box(wb, -4306, -4302, FLOOR_Y, 104, 3166, 3172)
    _clear_box(wb, -4302, -4296, FLOOR_Y, 104, 3169, 3172)
    _set(wb, -4299, GROUND_Y, 3172, "grass_block")
    # Clear any low grass/weeds right on the graded south road apron (Z=3155..3172, X=-4312..-4302)
    for x in range(-4312, -4301):
        for z in range(3155, 3173):
            for y in range(86, 89):
                n = wb.name((x, y, z))
                if n in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
                         "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:cobweb"):
                    wb.allow_protected.add((x, y, z))
                    wb.put((x, y, z), state("air"), force=True)

    # 1C. Solidify compound base pad down to Y=80 (fills buried hollow pocket X=-4305..-4301, Y=80..81, Z=3127..3131
    #     AND the Z=3124..3134 Central Avenue crater cleanly!)
    for x in range(-4315, -4254):
        for z in range(3048, 3155):
            for y in range(80, GROUND_Y):
                if wb.name((x, y, z)) in AIR:
                    _set(wb, x, y, z, "dirt" if y <= 83 else "stone")
            _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=10))

    # 1D. Central Avenue Paving (X=-4315..-4295, Z=3048..3154)
    #     - West sidewalk (X=-4315..-4313) meeting Builder 03 W1..W4 facades at X=-4316
    #     - West curbstone (X=-4312)
    #     - Wide 13m Vehicle Roadway (X=-4311..-4299) with cohesive dark tire tracks & crater patch repair
    #     - East curbstone (X=-4298)
    #     - East sidewalk & utility strip (X=-4297..-4295) along M1..M4 west walls
    for z in range(3048, 3155):
        # Leave cross-alley & gate junctions flush without raised curb strips
        in_cross_alley = (3071 <= z <= 3075) or (3097 <= z <= 3101) or (3125 <= z <= 3129) or (z >= 3149) or (z <= 3054)
        for x in range(-4315, -4294):
            h = det_hash(x, GROUND_Y, z, 77)
            if x in (-4312, -4298) and not in_cross_alley:
                _set(wb, x, GROUND_Y, z, "chiseled_stone_bricks")
            elif -4311 <= x <= -4299:
                # Dual cohesive tire-track ruts leading straight from North KPP (X=-4304..-4296) to South Gate (X=-4310..-4301)
                if z <= 3056:
                    # Smooth flare from North KPP centerline X=-4300 to Central Ave centerline X=-4305
                    shift = round((3056 - z) * 0.4)
                    t1, t2 = -4308 + shift, -4302 + shift
                else:
                    t1, t2 = -4308, -4302
                if x in (t1, t2):
                    _set(wb, x, GROUND_Y, z, "clay")
                elif 3124 <= z <= 3133 and -4307 <= x <= -4302:
                    # Realistic patched concrete repair over old crater
                    _set(wb, x, GROUND_Y, z, "cobblestone" if h < 0.45 else "stone")
                else:
                    # Broad Soviet concrete road slabs (5m longitudinal slab joints)
                    if z % 6 == 0:
                        _set(wb, x, GROUND_Y, z, "stone_bricks" if h < 0.65 else "cobblestone")
                    else:
                        _set(wb, x, GROUND_Y, z, "smooth_stone" if h < 0.78 else "stone")
            else:
                # Sidewalks
                _set(wb, x, GROUND_Y, z, "smooth_stone" if (x + z) % 5 != 0 else "stone")

    # 1E. Recessed FLUSH Cast-Iron Drainage Manholes sunk INTO Y=85 (ZERO protrusion on Y=86!)
    for mz in (3063, 3095, 3127):
        _set(wb, -4305, GROUND_Y - 1, mz, "andesite")  # dark catch-basin floor below grate
        _set(wb, -4305, GROUND_Y, mz, "iron_trapdoor", facing="north", half="top", open="false", powered="false", waterlogged="false")
        wb.features["flush_manholes"] += 1

    # 1F. Wide Open East Alley Paving (X=-4262..-4255, Z=3048..3153 — 100% OPEN PAVED CONCRETE!)
    for x in range(-4262, -4254):
        for z in range(3048, 3154):
            if x in (-4260, -4257) and 3052 <= z <= 3148:
                _set(wb, x, GROUND_Y, z, "clay")
            elif z % 6 == 0:
                _set(wb, x, GROUND_Y, z, "stone_bricks" if det_hash(x, GROUND_Y, z, 81) < 0.55 else "stone")
            else:
                _set(wb, x, GROUND_Y, z, "smooth_stone" if det_hash(x, GROUND_Y, z, 82) < 0.75 else "stone")

    # 1G. Wide Cross-Alleys Paving (Z=3071..3075, Z=3097..3101, Z=3125..3129, Z=3149..3153)
    for az0, az1 in ((3071, 3075), (3097, 3101), (3125, 3129), (3149, 3153)):
        for x in range(-4294, -4262):
            for z in range(az0, az1 + 1):
                if z == (az0 + az1) // 2:
                    _set(wb, x, GROUND_Y, z, "clay" if det_hash(x, GROUND_Y, z, 85) < 0.45 else "smooth_stone")
                else:
                    _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=88))

    # 1H. Soviet Concrete Streetlamp Masts along East Utility Strip (X=-4296, leaving >=12m road lane!)
    #     Placed cleanly between doorways/alleys at Z=3065 (M1), Z=3092 (M2), Z=3134 (M4).
    #     Each pole has an embedded breaker box at its base -> continuous vertical raidpack:bunker_cable up the
    #     west pole face -> continuous horizontal cable under the steel cantilever arm -> directly into deng_1!
    for sz in (3065, 3092, 3134):
        # Grounded concrete pole shaft at X=-4296, Y=86..91 with embedded west-facing Soviet breaker box at Y=86!
        _set(wb, -4296, 86, sz, "light_gray_glazed_terracotta", facing="west")
        for y in range(87, 92):
            _set(wb, -4296, y, sz, "gray_wool")
        # Solid steel cantilevered lamp arm at Y=92 extending west to X=-4299 (full solid backing for cable & deng_1!)
        for ax in (-4296, -4297, -4298, -4299):
            _set(wb, ax, 92, sz, "cyan_terracotta")
            _col(wb, (ax, 93, sz), "nether_bricks", "up", (3, 3, 3, 3))
        _assert_prop(wb, "deng_1", (-4299, 91, sz), "south", role="Уличный фонарь проезда", group="Освещение проезда", allow_floating=True)
        # Continuous unbroken bunker_cable: starts directly adjacent to west-facing breaker box (-4296, 86) -> climbs West pole face (-4297, 86..90) -> turns horizontally under arm (-4297..-4298, 91) -> straight into deng_1!
        wb.route_bunker_cable((-4297, 86, sz), (-4297, 90, sz), mount="wall_east", require_min_len=3)
        wb.set_block(-4297, 91, sz, "raidpack:bunker_cable", axis="x", mount="ceiling")
        wb.set_block(-4298, 91, sz, "raidpack:bunker_cable", axis="x", mount="ceiling")


# ---------------------------------------------------------------------------
# PHASE 2: REAL SOUTH GATE THROUGH Z=3154 WALL & SOUTH ROAD APRON (Z=3150..3172)
# ---------------------------------------------------------------------------

def build_real_south_gate(wb: StudioWorkbench):
    # 2A. Authentic Soviet PO-2 Precast Concrete Perimeter Wall along Z=3154 (X=-4315..-4255)
    #     Uses native STALKER_X256 diagonal-ribbed PO-2 concrete panels (brown_terracotta) + magenta_wool base
    #     + beveled stone_bricks piers + 3D concertina barbed wire (sfz_tiesiwang) on top!
    #     Wide 10m Vehicle Gate Opening: X=-4310..-4301
    #     Side KPP Guard Booth sits at X=-4299..-4293, Z=3151..3156
    pier_xs = {-4315, -4287, -4279, -4271, -4263, -4255}
    for x in range(-4315, -4254):
        if -4311 <= x <= -4293:
            continue  # Gate piers (-4311, -4300), 10m gate opening (-4310..-4301), KPP Guard Booth (-4299..-4293)
        _set(wb, x, GROUND_Y, 3154, "chiseled_stone_bricks")
        if x in pier_xs:
            for y in (86, 87, 88, 89):
                _set(wb, x, y, 3154, "magenta_wool" if y == 86 else "stone_bricks")
            _col(wb, (x, 90, 3154), "stone_bricks", "up", (4, 4, 4, 4))
            wb.features["fence_piers"] += 1
        else:
            _set(wb, x, 86, 3154, "magenta_wool")
            _set(wb, x, 87, 3154, "brown_terracotta")
            _set(wb, x, 88, 3154, "brown_terracotta")
            # 3D concertina barbed wire + collision_proxy on top of solid PO-2 concrete wall
            _set(wb, x, 89, 3154, "zcraft_decorations:sfz_tiesiwang", facing="north")
            wb.put(
                (x, 90, 3154),
                state("zcraft_decorations:collision_proxy"),
                {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, x),
                    "y": (3, 90),
                    "z": (3, 3154),
                    "keepPacked": (1, 0),
                    "Facing": (1, DIRECTION["north"]),
                    "Origin": (4, packed_position((x, 89, 3154))),
                    "BlockName": (8, "sfz_tiesiwang"),
                },
            )
            wb.features["po2_fence_panels"] += 1

    # 2B. Heavy Reinforced Battered Gate Piers at X=-4311 and X=-4300 (Z=3154, Y=86..91)
    for px in (-4311, -4300):
        _set(wb, px, GROUND_Y, 3154, "stone_bricks")
        for y in range(86, 92):
            if y == 86:
                mat = "magenta_wool"
            elif y == 87:
                mat = "emerald_ore"  # yellow-black industrial safety hazard band!
            elif y == 91:
                mat = "cyan_terracotta"
            else:
                mat = "stone_bricks"
            _set(wb, px, y, 3154, mat)
        _col(wb, (px, 92, 3154), "stone_bricks", "up", (5, 5, 5, 5))
        # Battered outer plinth skirt on south face (Z=3155)
        _col(wb, (px, 86, 3155), "stone_bricks", "up", up_ns(14, 2))

    # 2C. Heavy Riveted Steel Swinging Gate Leaves — SWUNG 90 DEG OPEN INWARD (Z=3150..3153)
    #     Leaves full 10m gate lane (X=-4310..-4301) 100% open & unobstructed!
    for gx in (-4311, -4300):
        for z in range(3150, 3154):
            _set(wb, gx, 86, z, "redstone_ore")  # riveted heavy steel kick-plate
            _bars(wb, gx, 87, z, n=(z > 3150), s=True)
            _bars(wb, gx, 88, z, n=(z > 3150), s=True)
            _set(wb, gx, 89, z, "cyan_terracotta")  # solid steel top rail anchored directly into gate pier!

    # 2D. High Overhead Steel Gate Portal Gantry (Y=91, 5.0m clear drive-through headroom Y=86..90!)
    _col(wb, (-4310, 91, 3154), "cyan_terracotta", "down", down_ew(16, 10))
    _col(wb, (-4301, 91, 3154), "cyan_terracotta", "down", down_ew(10, 16))
    for x in range(-4309, -4301):
        # Solid 16/16 structural gantry spine across -4308..-4301 so ceiling cables & BOTH deng_1 lamps are 100% solid-backed!
        if -4308 <= x <= -4302:
            _set(wb, x, 91, 3154, "cyan_terracotta")
        else:
            _col(wb, (x, 91, 3154), "cyan_terracotta", "down", (10, 10, 10, 10))
        _col(wb, (x, 92, 3154), "nether_bricks", "up", (4, 4, 4, 4))
    _set(wb, -4301, 91, 3154, "cyan_terracotta")
    _col(wb, (-4310, 92, 3154), "nether_bricks", "up", (4, 4, 4, 4))
    _col(wb, (-4301, 92, 3154), "nether_bricks", "up", (4, 4, 4, 4))

    # 2E. Side Brick South Gate KPP Guard Booth (X=-4299..-4293, Z=3151..3156 — COMPLETELY OUTSIDE LANE!)
    #     Ceiling slab aligns at Y=91 with the Gate Portal Gantry so ONE single continuous cable feeds KPP + BOTH gate lights!
    kx0, kx1, kz0, kz1 = -4299, -4293, 3151, 3156
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            _set(wb, x, GROUND_Y, z, "purpur_block" if (kx0 < x < kx1 and kz0 < z < kz1) else "stone_bricks")
            on_edge = x in (kx0, kx1) or z in (kz0, kz1)
            if on_edge:
                is_corner = (x in (kx0, kx1)) and (z in (kz0, kz1))
                for y in range(86, 91):
                    if is_corner:
                        mat = "magenta_wool" if y == 86 else "gray_wool"
                    elif y == 86:
                        mat = "andesite"
                    elif y >= 89:
                        mat = "stone_bricks"
                    else:
                        mat = "bricks"
                    _set(wb, x, y, z, mat)
            # Solid 16/16 concrete ceiling slab at Y=91 (matching gate gantry level!)
            _set(wb, x, 91, z, "purple_glazed_terracotta" if (kx0 < x < kx1 and kz0 < z < kz1) else "stone_bricks")

    # Cantilevered sloped mono-pitch FramedBlocks corrugated roof over KPP Guard Booth (Y=92, slopes N->S)
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            t = (z - kz0) / float(kz1 - kz0)
            dn = max(3, min(14, round(13 - t * 8)))
            ds = max(2, min(14, round(13 - (t + 1.0 / (kz1 - kz0)) * 8)))
            mat = "nether_bricks" if x % 3 != 0 else "cyan_terracotta"
            _col(wb, (x, 92, z), mat, "up", up_ns(dn, ds))

    # KPP Guard Booth Grounded Observation Windows (solid stone_bricks sill at Y=87, glazing at Y=88!)
    for z in (3152, 3153, 3155):
        _set(wb, kx0, 87, z, "stone_bricks")
        _pane(wb, kx0, 88, z, "z", stained=True)
    for x in (-4298, -4297, -4295):
        _set(wb, x, 87, kz1, "stone_bricks")
        _pane(wb, x, 88, kz1, "x", stained=True)
    # North yard-side doorway (Z=3151, X=-4297..-4296, 2 blocks wide x 3 tall!)
    wb.cut_through_portal(wall_axis="z", wall_coord=kz0, thickness=1, span_min=-4297, span_max=-4296, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)
    for x in range(-4298, -4294):
        _col(wb, (x, 89, kz0 - 1), "nether_bricks", "up", up_ns(2, 10))

    # ONE SINGLE UNBROKEN CONTINUOUS ELECTRICAL RUN:
    # KPP dian_xiang_5 (-4294, 86, 3155) -> rises (-4294, 88..90, 3155) -> KPP South wall (-4296..-4295, 90, 3155)
    # -> KPP ceiling branch (-4296, 90, 3154) into KPP deng_1 (-4296, 90, 3153)
    # -> continues West at Y=90, Z=3154 through recessed ceiling conduit chase (-4297..-4301, 90, 3154, backed by solid Y=91!)
    # -> East Gate deng_1 (-4303, 90, 3154) -> continues West (-4304..-4307, 90, 3154) -> West Gate deng_1 (-4308, 90, 3154)!
    _assert_prop(wb, "deng_1", (-4296, 90, 3153), "north", role="Светильник КПП южных ворот", group="Южные ворота", allow_floating=True)
    _assert_prop(wb, "deng_1", (-4303, 90, 3154), "north", role="Прожектор южных ворот восток", group="Южные ворота", allow_floating=True)
    _assert_prop(wb, "deng_1", (-4308, 90, 3154), "north", role="Прожектор южных ворот запад", group="Южные ворота", allow_floating=True)
    wb.route_bunker_cable((-4294, 88, 3155), (-4294, 90, 3155), mount="wall_east", require_min_len=3)
    wb.set_block(-4295, 90, 3155, "raidpack:bunker_cable", axis="x", mount="wall_south")
    wb.set_block(-4296, 90, 3155, "raidpack:bunker_cable", axis="x", mount="wall_south")
    wb.set_block(-4296, 90, 3154, "raidpack:bunker_cable", axis="z", mount="ceiling")
    # Recessed ceiling conduit pass-through at Y=90 (backed by solid Y=91 roof/pier/gantry!) connecting KPP directly to both gate floodlights!
    for cx in (-4297, -4298, -4299, -4300, -4301, -4302):
        wb.set_block(cx, 90, 3154, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.route_bunker_cable((-4307, 90, 3154), (-4304, 90, 3154), mount="ceiling", require_min_len=3)

    # 2F. Graded Concrete-to-Gravel South Road Apron (Z=3155..3172, aligned straight through South Gate!)
    #     Exits smoothly between intact trees (-4314, 3173) on west and (-4299, 3172) on east!
    for z in range(3155, 3173):
        # Gentle 1-block westward ease toward Z=3172 so center aligns right through natural clearing X=-4311..-4303
        shift = 0 if z <= 3163 else -1
        lane_x0 = -4310 + shift
        lane_x1 = -4301 + shift
        for x in range(-4315, -4295):
            # Never overwrite KPP Guard Booth footprint (-4299..-4293, Z=3151..3156)
            if -4299 <= x <= -4293 and z <= 3156:
                continue
            for y in range(83, GROUND_Y):
                if wb.name((x, y, z)) in AIR:
                    _set(wb, x, y, z, "dirt")
            h = det_hash(x, GROUND_Y, z, 93)
            if lane_x0 <= x <= lane_x1:
                if z <= 3162:
                    # Cohesive weathered Soviet concrete road apron with continuous dark wheel ruts
                    if x in (lane_x0 + 2, lane_x1 - 2):
                        _set(wb, x, GROUND_Y, z, "clay")
                    elif z % 4 == 0:
                        _set(wb, x, GROUND_Y, z, "stone")
                    else:
                        _set(wb, x, GROUND_Y, z, "smooth_stone" if h < 0.80 else "stone")
                elif z <= 3169:
                    # Smooth compacted gravel roadbed with subtle damp tire tracks (zero random square speckles!)
                    if x in (lane_x0 + 2, lane_x1 - 2):
                        _set(wb, x, GROUND_Y, z, "coarse_dirt" if h < 0.55 else "gravel")
                    else:
                        _set(wb, x, GROUND_Y, z, "gravel")
                else:
                    # Clean feathered gravel-to-meadow track joining flat Y=85 Cordon clearing
                    if lane_x0 + 1 <= x <= lane_x1 - 1:
                        _set(wb, x, GROUND_Y, z, "gravel" if z <= 3171 else ("gravel" if h < 0.65 else "coarse_dirt"))
                    else:
                        _set(wb, x, GROUND_Y, z, "coarse_dirt" if h < 0.65 else "grass_block")
            elif lane_x0 - 2 <= x <= lane_x1 + 2 and z <= 3170:
                _set(wb, x, GROUND_Y, z, "coarse_dirt" if (x in (lane_x0 - 1, lane_x1 + 1)) else "grass_block")
            elif -4315 <= x <= -4302 and z <= 3165:
                # Re-grass cleared tree spots smoothly
                if wb.name((x, GROUND_Y, z)) == "minecraft:dirt":
                    _set(wb, x, GROUND_Y, z, "grass_block")


# ---------------------------------------------------------------------------
# PHASE 3: M1 — GUARD COMMAND HQ + GROUNDED 2-STORY CORNER WATCHTOWER
#          (X=-4294..-4263, Z=3049..3070, Watchtower X=-4271..-4263, Z=3049..3060)
# ---------------------------------------------------------------------------

def build_m1_command_hq(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4294, -4263, 3049, 3070
    tx0, tx1, tz0, tz1 = -4271, -4263, 3049, 3060
    y_ceil = 91

    # 3A. Interior floors by room zone (Y=85)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x0 < x < -4279 and z0 < z < 3060:
                _set(wb, x, GROUND_Y, z, "dark_oak_planks")  # Briefing Map Room parquet
            elif x0 < x < -4279 and 3060 < z < z1:
                _set(wb, x, GROUND_Y, z, "purpur_block" if det_hash(x, 85, z, 112) < 0.85 else "purpur_pillar")  # Dispatch octagonal tile
            else:
                _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=115))

    # 3B. Exterior 1F Masonry Walls (Y=86..91) + Concrete Pilasters + Grounded Windows
    pil_xs = {x0, -4289, -4284, -4279, -4271, -4267, x1}
    pil_zs = {z0, 3054, 3060, 3065, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
                for y in range(FLOOR_Y, y_ceil + 1):
                    rel = y - FLOOR_Y
                    if y == y_ceil:
                        _set(wb, x, y, z, "stone_bricks")
                    elif is_pil:
                        _set(wb, x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        _set(wb, x, y, z, "andesite")
                    else:
                        h = det_hash(x + y * 3, y, z, 121)
                        _set(wb, x, y, z, "cracked_stone_bricks" if h < 0.10 else ("granite" if h < 0.18 else "bricks"))
            # Solid 1F ceiling deck at Y=91 (full 16/16; Watchtower footprint uses Y=92 slab above stairwell!)
            if not (tx0 < x < tx1 and tz0 < z < tz1):
                _set(wb, x, y_ceil, z, "stone_bricks" if (on_x or on_z) else "purple_glazed_terracotta")

    # 3C. Exterior 45-deg Battered Concrete Plinth along North Wall (Z=3048, skipping North doorway!)
    for x in range(x0, x1 + 1):
        if not (-4285 <= x <= -4281):
            _col(wb, (x, FLOOR_Y, z0 - 1), "stone_bricks", "up", up_ns(2, 14))

    # 3D. Grounded Recessed Multi-Pane 1F Windows (solid stone_bricks sill at Y=87, glazing at Y=88..89, lintel at Y=90)
    # West facade (X=-4294): north & south wing windows
    for wz0, wz1 in ((3051, 3053), (3055, 3056), (3062, 3064), (3066, 3068)):
        for z in range(wz0, wz1 + 1):
            _set(wb, x0, 87, z, "stone_bricks")
            _pane(wb, x0, 88, z, "z", stained=True)
            _pane(wb, x0, 89, z, "z", stained=True)
            _set(wb, x0, 90, z, "stone_bricks")
    # North facade (Z=3049) & South facade (Z=3070)
    for wx0, wx1 in ((-4292, -4290), (-4287, -4286), (-4277, -4273)):
        for x in range(wx0, wx1 + 1):
            for gz in (z0, z1):
                _set(wb, x, 87, gz, "stone_bricks")
                _pane(wb, x, 88, gz, "x", stained=True)
                _pane(wb, x, 89, gz, "x", stained=True)
                _set(wb, x, 90, gz, "stone_bricks")
    # East Armory / Stairwell high barred security windows (X=-4263, Z=3062..3068)
    for z in (3063, 3064, 3067, 3068):
        _set(wb, x1, 88, z, "stone_bricks")
        _bars(wb, x1, 89, z, n=(z in (3064, 3068)), s=(z in (3063, 3067)))
        _set(wb, x1, 90, z, "stone_bricks")

    # 3E. Crisp Flat-Parapet Soviet Command Roof on Main 1F Wing (Y=92..93 — cohesive tar-paper seams, ZERO dots!)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if tx0 <= x <= tx1 and tz0 <= z <= tz1:
                continue  # Watchtower rises seamlessly above here — ZERO roof hole!
            on_edge = x in (x0, x1) or z in (z0, z1)
            if on_edge:
                _set(wb, x, 92, z, "stone_bricks")
                _col(wb, (x, 93, z), "cyan_terracotta", "up", (5, 5, 5, 5))
            else:
                # Realistic rolled-bitumen roof membrane strips (continuous longitudinal seams, zero checkerboard!)
                seam = (x % 5 == 0)
                damp_patch = (math.sin(x * 0.25) * math.cos(z * 0.28) > 0.65)
                rmat = "clay" if (seam or damp_patch) else "smooth_stone"
                _col(wb, (x, 92, z), rmat, "up", (6, 6, 6, 6))
    # Rooftop HVAC vent box on NW HQ roof (adds realistic architectural roof detail!)
    _fill(wb, -4290, -4287, 92, 93, 3052, 3055, "cyan_terracotta")
    _set(wb, -4290, 93, 3053, "dropper", facing="west", triggered="false")
    _set(wb, -4290, 93, 3054, "dropper", facing="west", triggered="false")
    for x in range(-4290, -4286):
        for z in range(3052, 3056):
            _col(wb, (x, 94, z), "nether_bricks", "up", (5, 5, 5, 5))

    # 3F. Interior Subdivisions (Soviet green_wool / light_blue_terracotta / white_concrete — ZERO green_terracotta!)
    # West-East partition separating Briefing Room (N) from Radio Dispatch (S) at Z=3060, X=-4293..-4280
    for x in range(x0 + 1, -4279):
        for y in range(FLOOR_Y, y_ceil):
            if y in (88, 89) and x in (-4290, -4289, -4288):
                _pane(wb, x, y, 3060, "x", stained=False)  # interior dispatch pass-through window
            else:
                _set(wb, x, y, 3060, "green_wool" if y <= 87 else "white_concrete")
    # Main North-South Corridor Divider at X=-4279 (Z=3050..3069)
    for z in range(z0 + 1, z1):
        for y in range(FLOOR_Y, y_ceil):
            _set(wb, -4279, y, z, "green_wool" if y <= 87 else "white_concrete")
    # Secured Armory Cage along Z=3061 (X=-4278..-4264): olive military dado (light_blue_terracotta) + iron_bars cage!
    for x in range(-4278, x1):
        for y in range(FLOOR_Y, y_ceil):
            if y == FLOOR_Y:
                _set(wb, x, y, 3061, "light_blue_terracotta")
            elif y in (87, 88, 89):
                _bars(wb, x, y, 3061, e=(x < x1 - 1), w=(x > -4278))
            else:
                _set(wb, x, y, 3061, "stone_bricks")

    # 3G. Built-in Soviet Technical Wall Panels (Radio Console + Breaker Box + Vents)
    _set(wb, -4280, 87, 3068, "orange_glazed_terracotta", facing="west")
    _set(wb, -4293, 89, 3051, "dropper", facing="east", triggered="false")
    _set(wb, -4281, 89, 3069, "dropper", facing="north", triggered="false")

    # 3H. Full-Thickness Framed Doorways (3-wide outer portals + 2-wide interior doors)
    wb.cut_through_portal(wall_axis="x", wall_coord=x0, thickness=1, span_min=3057, span_max=3059, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True)
    # Sloped steel rain canopy over West Central Ave Entrance (X=-4295, Z=3056..3060)
    for z in range(3056, 3061):
        _col(wb, (x0 - 1, 89, z), "nether_bricks", "up", up_ew(2, 12))
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4284, span_max=-4282, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z1, thickness=1, span_min=-4284, span_max=-4282, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)
    # Interior connections: Briefing <-> Dispatch (Z=3060, X=-4284..-4282), West Wing <-> East Corridor (X=-4279, Z=3055..3057), Corridor <-> Armory (Z=3061, X=-4274..-4272)
    wb.cut_through_portal(wall_axis="z", wall_coord=3060, thickness=1, span_min=-4284, span_max=-4282, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="x", wall_coord=-4279, thickness=1, span_min=3055, span_max=3057, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=3061, thickness=1, span_min=-4274, span_max=-4272, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)

    # Monolithic FramedBlocks Ceiling Girders inside West Wing (0/16 step!)
    for bx in (-4289, -4284):
        wb.build_monolithic_beam(axis="z", span_min=z0 + 1, span_max=3059, cross_coord=bx, y_beam=90, material="stone_bricks", depth=6)
        wb.build_monolithic_beam(axis="z", span_min=3061, span_max=z1 - 1, cross_coord=bx, y_beam=90, material="stone_bricks", depth=6)

    # 3I. ATTACHED 2-STORY CORNER WATCHTOWER (X=-4271..-4263, Z=3049..3060, Y=86..104)
    #     100% continuous grounded masonry shaft from Y=85 -> Y=97; ZERO floating glass, ZERO roof hole!
    # Tower South Wall (Z=3060) & West Wall (X=-4271) grounded from Y=86..97
    for x in range(tx0, tx1 + 1):
        for z in range(tz0, tz1 + 1):
            on_x = x in (tx0, tx1)
            on_z = z in (tz0, tz1)
            is_corner = on_x and on_z
            is_mid_mullion = (on_x and z == 3054) or (on_z and x == -4267)
            if on_x or on_z:
                # 1F Tower shaft walls (Y=86..91)
                for y in range(FLOOR_Y, 92):
                    if is_corner or is_mid_mullion:
                        _set(wb, x, y, z, "magenta_wool" if y == FLOOR_Y else "gray_wool")
                    elif y == FLOOR_Y:
                        _set(wb, x, y, z, "andesite")
                    else:
                        _set(wb, x, y, z, "bricks")
                # 2F Watchtower floor band (Y=92)
                _set(wb, x, 92, z, "stone_bricks")
                # 2F Watchtower Observation Deck Walls (Y=93..96):
                #   Y=93: 100% SOLID continuous concrete/brick breast-height parapet sill!
                #   Y=94..95: Grounded gray_stained_glass_pane seated directly on solid Y=93 sill,
                #             framed by solid corner piers & mid-wall concrete mullions!
                #   Y=96: 100% SOLID concrete armor header beam!
                for y in range(93, 97):
                    if is_corner or is_mid_mullion:
                        _set(wb, x, y, z, "gray_wool")
                    elif y == 93:
                        _set(wb, x, y, z, "stone_bricks")  # SOLID grounded parapet sill!
                    elif y == 96:
                        _set(wb, x, y, z, "stone_bricks")  # SOLID lintel header!
                    else:
                        # Open armored MG/observation embrasures on North (X=-4269..-4268) & East (Z=3052..3053):
                        # Y=94 = open firing slot over solid Y=93 sill; Y=95 = SOLID concrete blast visor (ZERO floating glass!)
                        in_embrasure = (z == tz0 and x in (-4269, -4268)) or (x == tx1 and z in (3052, 3053))
                        if in_embrasure:
                            if y == 94:
                                _set(wb, x, y, z, "air")
                            else:
                                _col(wb, (x, y, z), "stone_bricks", "down", (10, 10, 10, 10))
                        else:
                            _pane(wb, x, y, z, "x" if on_z else "z", stained=True)
            else:
                # Interior 2F Watchtower solid concrete deck at Y=92 (feet Y=93)
                _set(wb, x, 92, z, "smooth_stone")
            # Solid 2F Ceiling Deck at Y=97 (full 16/16 so tower deng_1 lamp mounts cleanly!)
            _set(wb, x, 97, z, "purple_glazed_terracotta" if (tx0 < x < tx1 and tz0 < z < tz1) else "stone_bricks")

    # Wide grounded 1F entrance into Tower Stairwell from M1 Corridor (X=-4271, Z=3057..3059)
    wb.cut_through_portal(wall_axis="x", wall_coord=tx0, thickness=1, span_min=3057, span_max=3059, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)

    # 3J. 100% GROUNDED, ALIGNED 2-BLOCK-WIDE INTERIOR WATCHTOWER STAIRCASE!
    #     Climbs South -> North along East inner tower wall (X=-4265..-4264, Z=3057..3051, Y=86..92)!
    #     Bottom landing: Z=3058..3059 at Y=86 feet.
    #     Top step: Z=3051 at Y=92 -> flush onto Y=92 deck (feet Y=93) at Z=3050!
    #     Cut stairwell opening cleanly INSIDE Tower Y=92 slab at X=-4265..-4264, Z=3052..3057.
    _fill(wb, -4265, -4264, 92, 92, 3052, 3057, "air")
    for i in range(7):
        sz = 3057 - i  # 3057, 3056, 3055, 3054, 3053, 3052, 3051
        sy = FLOOR_Y + i  # 86, 87, 88, 89, 90, 91, 92
        for sx in (-4265, -4264):
            _set(wb, sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            # 100% SOLID masonry stair backing underneath every single step (ZERO floating steps!)
            for fy in range(FLOOR_Y, sy):
                _set(wb, sx, fy, sz, "stone_bricks")
            # Ensure >=4 full blocks clear headroom above every step!
            for hy in range(sy + 1, min(97, sy + 5)):
                _set(wb, sx, hy, sz, "air")
    # Solid stair stringer wall + stepped iron_bars handrail on West side of stairs (X=-4266)
    for i in range(7):
        sz = 3057 - i
        sy = FLOOR_Y + i
        for fy in range(FLOOR_Y, min(92, sy)):
            _set(wb, -4266, fy, sz, "stone_bricks")
    # Upper Deck Safety Guardrail around stairwell cutout (Y=93)
    for z in range(3051, 3059):
        _bars(wb, -4266, 93, z, n=(z > 3051), s=(z < 3058), e=(z == 3058))
    _bars(wb, -4265, 93, 3058, w=True, e=True)
    _bars(wb, -4264, 93, 3058, w=True)

    # 3K. Cantilevered Beveled Armored Concrete Watchtower Roof Cap (Y=97..99) + Radio Antenna Mast!
    #     Sculpted FramedBlocks corbels on West & South overhangs (staying strictly <= X=-4263 so East Alley stays 100% clear!)
    for z in range(tz0, tz1 + 1):
        _col(wb, (tx0 - 1, 97, z), "stone_bricks", "down", down_ew(4, 16))
        _col(wb, (tx0 - 1, 98, z), "nether_bricks", "up", up_ew(2, 12))
    for x in range(tx0, tx1 + 1):
        _col(wb, (x, 97, tz1 + 1), "stone_bricks", "down", down_ns(16, 4))
        _col(wb, (x, 98, tz1 + 1), "nether_bricks", "up", up_ns(12, 2))
    # Main beveled corrugated roof cap across Y=98 (cohesive longitudinal standing seams — ZERO polka-dot checkerboard!)
    for x in range(tx0, tx1 + 1):
        for z in range(tz0, tz1 + 1):
            on_w, on_e, on_n, on_s = (x == tx0), (x == tx1), (z == tz0), (z == tz1)
            if not (on_w or on_e or on_n or on_s):
                _set(wb, x, 98, z, "cyan_terracotta" if (x - tx0) % 3 == 0 else "nether_bricks")
            else:
                nw = 6 if (on_n or on_w) else 16
                sw = 6 if (on_s or on_w) else 16
                se = 6 if (on_s or on_e) else 16
                ne = 6 if (on_n or on_e) else 16
                _col(wb, (x, 98, z), "nether_bricks", "up", (nw, sw, se, ne))
    # Rooftop steel radio antenna mast at (-4267, 99..104, 3054)
    _set(wb, -4267, 99, 3054, "cyan_terracotta")
    for y in range(100, 105):
        _post(wb, (-4267, y, 3054), "cyan_terracotta" if y < 103 else "iron_block", axis="y")
    for dx, dz, n, s, e, w in ((-1, 0, False, False, True, False), (1, 0, False, False, False, True),
                               (0, -1, False, True, False, False), (0, 1, True, False, False, False)):
        _bars(wb, -4267 + dx, 102, 3054 + dz, n=n, s=s, e=e, w=w)

    # 3L. M1 100% STRICT 6-CONNECTED ELECTRICAL NETWORK:
    #     Panel 1 (dian_xiang_5 @ -4293, 86, 3065) -> West Wing Briefing & Dispatch lamps (-4286, 90, 3054 & 3065)!
    #     Panel 2 (dian_xiang_5 @ -4270, 86, 3050) -> East Corridor (-4275, 90, 3055), Armory (-4272, 90, 3066), AND Watchtower (-4268, 96, 3054)!
    m1_lamps = [
        (-4286, 90, 3054, "east"),  # Briefing Map Room
        (-4286, 90, 3065, "east"),  # Radio Dispatch Room
        (-4275, 90, 3055, "east"),  # East Guard Corridor
        (-4272, 90, 3066, "east"),  # Armory Cage
        (-4268, 96, 3054, "east"),  # Watchtower Deck (under solid Y=97!)
    ]
    for lx, ly, lz, lfac in m1_lamps:
        _assert_prop(wb, "deng_1", (lx, ly, lz), lfac, role="Промышленный светильник штаба", group="Штаб M1", allow_floating=True)

    # Circuit A (West Wing — runs cleanly on SOLID Y=87 lower wall sill band BELOW all windows & beams -> rises at X=-4286!)
    wb.route_bunker_cable((-4293, 87, 3061), (-4293, 87, 3064), mount="wall_west", require_min_len=3)
    wb.route_bunker_cable((-4292, 87, 3061), (-4286, 87, 3061), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-4286, 88, 3061), (-4286, 89, 3061), mount="wall_north", require_min_len=2)
    wb.set_block(-4286, 90, 3061, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4286, 90, 3062), (-4286, 90, 3064), mount="ceiling", require_min_len=3)
    # Recessed 1-block ceiling conduit pass-through at (-4286, 90, 3060) directly under solid Y=91 ceiling!
    wb.set_block(-4286, 90, 3060, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4286, 90, 3055), (-4286, 90, 3059), mount="ceiling", require_min_len=3)

    # Circuit B (East Wing + Watchtower — 100% continuous from dian_xiang_5 @ (-4270, 86, 3050)!)
    wb.route_bunker_cable((-4270, 88, 3050), (-4270, 91, 3050), mount="wall_west", require_min_len=3)
    # Branch 1 (1F East Corridor & Armory): runs south along West Tower wall (-4270, 90, 3051..3054) -> ceiling conduit pocket (-4270, 90, 3055 under solid Y=91 corbel) -> (-4271, 90, 3055)!
    wb.route_bunker_cable((-4270, 90, 3051), (-4270, 90, 3054), mount="wall_west", require_min_len=3)
    _set(wb, -4270, 91, 3055, "stone_bricks")  # solid ceiling conduit pocket at Y=91 (5m clear headroom!)
    wb.set_block(-4270, 90, 3055, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4271, 90, 3055, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.route_bunker_cable((-4274, 90, 3055), (-4272, 90, 3055), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4275, 90, 3056), (-4275, 90, 3060), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4274, 90, 3060), (-4272, 90, 3060), mount="ceiling", require_min_len=3)
    wb.set_block(-4272, 90, 3061, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4272, 90, 3062), (-4272, 90, 3065), mount="ceiling", require_min_len=3)
    # Branch 2 (2F Watchtower): continuous corner vertical riser through recessed floor conduit (-4270, 92, 3050) -> Y=96 -> (-4269, 96, 3054) -> deng_1!
    wb.set_block(-4270, 92, 3050, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.route_bunker_cable((-4270, 93, 3050), (-4270, 96, 3050), mount="wall_west", require_min_len=3)
    wb.route_bunker_cable((-4270, 96, 3051), (-4270, 96, 3054), mount="wall_west", require_min_len=3)
    wb.set_block(-4269, 96, 3054, "raidpack:bunker_cable", axis="x", mount="ceiling")

    # 3M. M1 Interior Dressing via LayoutSolver (ZERO silent drops!)
    with wb.create_solver() as solver:
        solver.reserve_doorway((x0, FLOOR_Y, 3058), "east", depth=2, half_width=2)
        solver.reserve_doorway((-4283, FLOOR_Y, z0), "south", depth=2, half_width=2)
        solver.reserve_doorway((-4283, FLOOR_Y, z1), "north", depth=2, half_width=2)
        solver.reserve_doorway((-4283, FLOOR_Y, 3060), "south", depth=2, half_width=2)
        solver.reserve_doorway((-4279, FLOOR_Y, 3056), "east", depth=2, half_width=2)
        solver.reserve_doorway((-4273, FLOOR_Y, 3061), "south", depth=2, half_width=2)
        solver.reserve_doorway((tx0, FLOOR_Y, 3058), "east", depth=2, half_width=2)
        solver.reserve_corridor(-4285, -4281, FLOOR_Y, z0 + 1, z1 - 1, label="m1_ns_corridor")
        solver.reserve_corridor(-4278, -4272, FLOOR_Y, 3055, 3060, label="m1_east_corridor")
        solver.reserve_corridor(-4270, -4264, FLOOR_Y, 3056, 3059, label="m1_stair_entry")
        solver.reserve_corridor(-4266, -4264, 93, 3050, 3058, label="m1_tower_landing")

        # 1) Briefing & Tactical Map Room (NW: X=-4293..-4280, Z=3050..3059)
        map_tbl = _assert_exact(solver, "sfz_zmzhuozi", (-4288, FLOOR_Y, 3054), "south", role="Стол тактической карты", group="Зал инструктажа M1")
        solver.place_tabletop("bi_ji_ben", map_tbl, dx=-1, dz=0, desired_front="south", group="Зал инструктажа M1")
        solver.place_tabletop("sfz_laoshishouyinji", map_tbl, dx=1, dz=0, desired_front="south", group="Зал инструктажа M1")
        _assert_exact(solver, "sfz_dengzi", (-4288, FLOOR_Y, 3053), "south", role="Стул командира у карты", group="Зал инструктажа M1", require_front_clear=False)
        _assert_exact(solver, "sfz_dengzi", (-4289, FLOOR_Y, 3056), "north", role="Стул брифинга", group="Зал инструктажа M1", require_front_clear=False)
        _assert_exact(solver, "sfz_dengzi", (-4287, FLOOR_Y, 3056), "north", role="Стул брифинга", group="Зал инструктажа M1", require_front_clear=False)
        _assert_exact(solver, "sfz_gongjuxiang", (-4286, FLOOR_Y, 3055), "east", role="Штабной кейс карт у стола", group="Зал инструктажа M1", require_front_clear=False)
        _assert_wall_row(solver, ["sfz_wenjiangui", "sfz_baoxiangui", "sfz_wenjiangui"], "north", z0, -4293, -4286, FLOOR_Y, gap=1, role="Штабной архив", group="Зал инструктажа M1")
        _assert_wall_row(solver, ["sfz_wenjiangui", "sfz_baoxianxiang"], "east", -4279, 3050, 3054, FLOOR_Y, gap=1, role="Сейф штаба", group="Зал инструктажа M1")
        # Tactical chalkboard mounted on interior South partition wall (Z=3059, Y=87)
        _assert_prop(wb, "sfz_heibanbao", (-4292, 87, 3059), "north", role="Оперативная доска", group="Зал инструктажа M1", allow_floating=True)

        # 2) Duty Guard & Radio Dispatch Room (SW: X=-4293..-4280, Z=3061..3069)
        _assert_exact(solver, "dian_xiang_5", (-4293, FLOOR_Y, 3065), "east", role="Главный электрощит штаба", group="Узел связи M1")
        desk_items = place_operator_desk(solver, "west", x0, 3067, FLOOR_Y, group="Узел связи M1")
        assert len(desk_items) >= 2, "M1 Radio Dispatch desk failed to place!"
        # Central Dispatch Duty Check-In Table & Stool — radio dial oriented SOUTH facing operator chair at Z=3066!
        d_ctr = _assert_exact(solver, "sfz_zhuozi_5", (-4287, FLOOR_Y, 3065), "south", role="Стол дежурного смены", group="Узел связи M1")
        solver.place_tabletop("sfz_laoshishouyinji", d_ctr, dx=0, dz=0, desired_front="south", group="Узел связи M1")
        _assert_exact(solver, "sfz_dengzi", (-4287, FLOOR_Y, 3066), "north", role="Стул дежурного смены", group="Узел связи M1", require_front_clear=False)
        _assert_exact(solver, "sfz_lajidai", (-4286, FLOOR_Y, 3066), "north", role="Мешок у стола дежурного", group="Узел связи M1", require_front_clear=False)
        # South wall archive shifted cleanly east (X=-4289..-4286, flush row) so drawers have >=1.5m open pull-out clearance from West desk!
        _assert_wall_row(solver, ["sfz_wenjiangui", "sfz_baoxiangui", "tie_gui_1"], "south", z1, -4289, -4286, FLOOR_Y, gap=0, role="Архив и шкаф дежурного", group="Узел связи M1")
        _assert_wall_row(solver, ["tie_gui_2", "sfz_cangkuxiangzi"], "east", -4279, 3062, 3068, FLOOR_Y, gap=1, role="Шкаф смены", group="Узел связи M1")
        _assert_prop(wb, "sfz_qiangshangyiliaoxiang", (-4287, 88, 3061), "south", role="Настенная аптечка дежурки", group="Узел связи M1", allow_floating=True)

        # 3) Secured Armory Cage (SE: X=-4278..-4264, Z=3062..3069)
        _assert_wall_row(solver, ["sfz_qiangguizi", "sfz_qiangjiazi", "sfz_daxingwuqixiang"], "south", z1, -4277, -4265, FLOOR_Y, gap=1, role="Оружейные стеллажи", group="Оружейная M1")
        _assert_wall_row(solver, ["sfz_duidiewuqimuxiang", "sfz_yiliaoxiangzi"], "west", -4279, 3063, 3068, FLOOR_Y, gap=1, role="Боекомплект и аптечки", group="Оружейная M1")
        _assert_exact(solver, "sfz_csdanyaoxiang", (-4266, FLOOR_Y, 3064), "west", role="Ящик патронов", group="Оружейная M1")

        # 4) East Guard Reserve Corridor & Tower Vestibule
        _assert_wall_row(solver, ["sfz_cangkuxiangzi", "sfz_huojiaman"], "north", z0, -4278, -4272, FLOOR_Y, gap=1, role="Резерв караула", group="Караулка M1")
        _assert_exact(solver, "dian_xiang_5", (-4270, FLOOR_Y, 3050), "east", role="Щит питания вышки", group="Вышка M1")

        # 5) Upper Watchtower Deck (Y=93, X=-4270..-4264, Z=3050..3059) — desk snapped flush to West tower wall!
        #    Heavy MG mounted on solid 1x2 steel-concrete firing pedestal at Y=93 (Z=3050..3051) -> Y=94 firing cleanly out North embrasure!
        _set(wb, -4268, 93, 3050, "cyan_terracotta")
        _set(wb, -4268, 93, 3051, "stone_bricks")
        _assert_exact(solver, "sfz_m_2hmg", (-4268, 94, 3050), "north", role="Станковый пулемёт вышки на тумбе", group="Вышка M1", require_front_clear=False)
        t_desk = _assert_exact(solver, "sfz_zhuozi_5", (-4270, 93, 3055), "east", role="Стол наблюдателя вышки", group="Вышка M1")
        solver.place_tabletop("sfz_laoshishouyinji", t_desk, dx=0, dz=0, desired_front="east", group="Вышка M1")
        _assert_exact(solver, "sfz_dengzi", (-4269, 93, 3055), "west", role="Стул наблюдателя", group="Вышка M1", require_front_clear=False)
        _assert_exact(solver, "sfz_csdanyaoxiang", (-4270, 93, 3051), "east", role="Патроны вышки", group="Вышка M1")
        _assert_exact(solver, "sfz_yiliaoxiangzi", (-4270, 93, 3058), "east", role="Аптечка вышки", group="Вышка M1")
        _assert_exact(solver, "sfz_lvsebeibao", (-4268, 93, 3058), "north", role="Рюкзак часового", group="Вышка M1")

        # Coherent floor clutter across M1 rooms & watchtower
        place_debris_for_theme(solver, "office", [(-4291, FLOOR_Y, 3057), (-4287, FLOOR_Y, 3063), (-4275, FLOOR_Y, 3053), (-4269, 93, 3053)], radius=2)


# ---------------------------------------------------------------------------
# PHASE 4: M2 — INDUSTRIAL CARGO LOADING DOCK & DISPATCH SHED
#          (X=-4294..-4263, Z=3076..3096)
# ---------------------------------------------------------------------------

def build_m2_cargo_loading_dock(wb: StudioWorkbench):
    # 4A. West Brick Cargo Dispatcher & Weighing Shed (X=-4294..-4284, Z=3077..3095)
    sx0, sx1, sz0, sz1 = -4294, -4284, 3077, 3095
    for x in range(sx0, sx1 + 1):
        for z in range(sz0, sz1 + 1):
            _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=210))
            on_x = x in (sx0, sx1)
            on_z = z in (sz0, sz1)
            if on_x or on_z:
                is_pil = (on_x and on_z) or (on_x and z in (3083, 3089)) or (on_z and x == -4289)
                for y in range(FLOOR_Y, 92):
                    rel = y - FLOOR_Y
                    if y == 91:
                        _set(wb, x, y, z, "stone_bricks")
                    elif is_pil:
                        _set(wb, x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        _set(wb, x, y, z, "andesite")
                    else:
                        _set(wb, x, y, z, "bricks" if det_hash(x, y, z, 214) < 0.85 else "cracked_stone_bricks")
            _set(wb, x, 91, z, "stone_bricks" if (on_x or on_z) else "purple_glazed_terracotta")
            # Sloped mono-pitch roof cap over shed (rising West -> East to meet high loading canopy!)
            t = (x - sx0) / float(sx1 - sx0)
            dw = max(3, min(15, round(4 + t * 10)))
            de = max(3, min(16, round(4 + (t + 1.0 / (sx1 - sx0)) * 10)))
            _col(wb, (x, 92, z), "nether_bricks" if z % 4 != 0 else "cyan_terracotta", "up", up_ew(dw, de))

    # Shed Grounded Dispatch Windows (West street + East overlooking cargo platform!)
    for z in (3079, 3080, 3081, 3091, 3092, 3093):
        _set(wb, sx0, 87, z, "stone_bricks")
        _pane(wb, sx0, 88, z, "z", stained=True)
        _pane(wb, sx0, 89, z, "z", stained=True)
        _set(wb, sx0, 90, z, "stone_bricks")
        _set(wb, sx1, 87, z, "stone_bricks")
        _pane(wb, sx1, 88, z, "z", stained=True)
        _pane(wb, sx1, 89, z, "z", stained=True)
        _set(wb, sx1, 90, z, "stone_bricks")

    # Shed Doorways: West Central Ave entry (X=-4294, Z=3085..3087) + Wide East Cargo Pass-Through onto Dock (X=-4284, Z=3084..3088)!
    wb.cut_through_portal(wall_axis="x", wall_coord=sx0, thickness=1, span_min=3085, span_max=3087, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True)
    wb.cut_through_portal(wall_axis="x", wall_coord=sx1, thickness=1, span_min=3084, span_max=3088, y_floor=FLOOR_Y, height=4, frame_mat="cyan_terracotta", arch_chamfer=True)

    # 4B. Elevated Industrial Concrete Cargo Loading Platform (X=-4283..-4263, Z=3078..3094)
    #     Platform surface sits at Y=86 (top Y=87.0 — authentic 1.0m Soviet truck tailgate dock height!)
    px0, px1, pz0, pz1 = -4283, -4263, 3078, 3094
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            on_east_dock = (x == px1)
            on_ns_edge = z in (pz0, pz1)
            if on_east_dock:
                # Heavy vertical concrete tailgate dock edge with yellow-black rubber/steel bumper hazard markers!
                mat = "emerald_ore" if z in (3080, 3084, 3088, 3092) else "magenta_wool"
                _set(wb, x, 86, z, mat)
            elif on_ns_edge:
                _set(wb, x, 86, z, "stone_bricks")
            else:
                _set(wb, x, 86, z, _floor_concrete(x, z, salt=226, heavy=True))

    # Internal concrete step up from West Shed (Y=86 feet) onto Elevated Platform (Y=87 feet) at X=-4283, Z=3084..3088
    for z in range(3084, 3089):
        _set(wb, -4283, 86, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")

    # 4C. South 5m-Wide Forklift / Hand-Truck Concrete Ramp (X=-4277..-4273, Z=3095..3096 -> rises smoothly to Y=87 dock!)
    for x in range(-4277, -4272):
        _col(wb, (x, 86, 3096), "smooth_stone", "up", up_ns(8, 2))   # rises S->N from 2/16 to 8/16
        _col(wb, (x, 86, 3095), "smooth_stone", "up", up_ns(16, 8))  # rises S->N from 8/16 to 16/16 flush with platform!
    # Concrete safety curbs flanking the forklift ramp
    for rx in (-4278, -4272):
        _col(wb, (rx, 86, 3096), "stone_bricks", "up", up_ns(10, 4))
        _set(wb, rx, 86, 3095, "stone_bricks")

    # 4D. North Compact Personnel Stairs (X=-4281..-4279, Z=3077) + Safety Guardrails along open N/S dock rims!
    for x in range(-4281, -4278):
        _set(wb, x, 86, 3077, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
    # Industrial steel safety railing along North dock edge (skipping stairs & columns)
    for x in range(-4278, -4265):
        if x not in (-4276, -4265):
            _bars(wb, x, 87, pz0, e=(x < -4266), w=(x > -4278))
    # South dock guardrail west of ramp
    for x in range(-4283, -4278):
        _bars(wb, x, 87, pz1, e=(x < -4279), w=(x > -4283))

    # 4E. Cantilevered Mono-Pitch FramedBlocks Steel Loading Canopy (X=-4283..-4263, Z=3077..3095)
    #     6 grounded heavy steel-and-concrete columns inset 2 blocks from East truck edge (X=-4276 and X=-4265)!
    #     Roof slopes UP toward East truck apron (Y=92 -> Y=94) giving 6m+ tall truck clearance,
    #     stopping strictly at X=-4263 so East Alley (X=-4262..-4255) stays 100% open!
    col_zs = (3079, 3086, 3093)
    for cz in col_zs:
        # Mid column (X=-4276, Y=87..92)
        _set(wb, -4276, 87, cz, "magenta_wool")
        for y in range(88, 93):
            _set(wb, -4276, y, cz, "gray_wool" if y < 92 else "cyan_terracotta")
        # East column (X=-4265, Y=87..93)
        _set(wb, -4265, 87, cz, "magenta_wool")
        for y in range(88, 94):
            _set(wb, -4265, y, cz, "gray_wool" if y < 93 else "cyan_terracotta")

        # Haunched steel cross-truss girders spanning West Shed (X=-4283) -> Mid (-4276) -> East (-4265) -> Cantilever (-4263)!
        for x in range(-4283, -4262):
            if x in (-4276, -4265):
                continue
            if x in (-4283, -4277, -4275, -4266, -4264):
                d_w = 14 if x in (-4283, -4275, -4264) else 6
                d_e = 6 if x in (-4283, -4275, -4264) else 14
                _col(wb, (x, 92, cz), "cyan_terracotta", "down", down_ew(d_w, d_e))
            elif x == -4263:
                _col(wb, (x, 92, cz), "cyan_terracotta", "down", down_ew(10, 4))
            else:
                _col(wb, (x, 92, cz), "cyan_terracotta", "down", (6, 6, 6, 6))
            # Open steel truss web bracing at Y=93 over eastern raised half
            if -4275 <= x <= -4264 and x != -4265:
                _bars(wb, x, 93, cz, e=(x < -4264), w=(x > -4275))

    # Longitudinal N-S steel tie beams linking the columns & carrying lights cleanly
    for z in range(3078, 3095):
        if z not in col_zs:
            _set(wb, -4276, 92, z, "cyan_terracotta")  # solid spine for ceiling cables & deng_1 lamps!
            _col(wb, (-4265, 93, z), "cyan_terracotta", "down", (6, 6, 6, 6))

    # Sloped Mono-Pitch FramedBlocks Corrugated Metal Canopy Roof (rising West->East: 1.5/16 per block, Y=92.5 -> Y=94.4!)
    for z in range(3077, 3096):
        for dx in range(0, 21):  # dx=0 -> X=-4283, dx=20 -> X=-4263
            x = -4283 + dx
            h_w = 92.4 + dx * 0.10
            h_e = 92.4 + (dx + 1) * 0.10
            y_lay = math.floor(min(h_w, h_e))
            dw = max(1, min(16, round((h_w - y_lay) * 16)))
            de = max(1, min(16, round((h_e - y_lay) * 16)))
            if de > 16:
                de = 16
            mat = "cyan_concrete" if (dx % 4 == 0) else "nether_bricks"
            _col(wb, (x, y_lay, z), mat, "up", up_ew(dw, de))
            # Seamless thin soffit across Y-layer transition so zero sliver gap
            if dw <= 3 and y_lay > 92:
                _col(wb, (x, y_lay - 1, z), "cyan_terracotta", "down", (4, 4, 4, 4))

    # Solid central power girder along Z=3086 (X=-4283..-4277, Y=92) + gusset pockets (-4277, 92, 3085/3087) carrying dock canopy power from West Shed!
    for x in range(-4283, -4276):
        _set(wb, x, 92, 3086, "cyan_terracotta")
    _set(wb, -4277, 92, 3085, "cyan_terracotta")
    _set(wb, -4277, 92, 3087, "cyan_terracotta")

    # 4F. M2 100% STRICT 6-CONNECTED LIGHTING (Shed dian_xiang_6 -> shed lamp -> East portal conduit -> canopy girder -> BOTH dock lamps!)
    _assert_prop(wb, "deng_1", (-4289, 90, 3086), "east", role="Светильник весовой", group="Платформа M2", allow_floating=True)
    for lz in (3082, 3090):
        _assert_prop(wb, "deng_1", (-4276, 91, lz), "north", role="Светильник погрузочной рампы", group="Платформа M2", allow_floating=True)
    # 1) Riser from dian_xiang_6 (-4285, 86, 3080) up East shed wall to Y=90, then south to portal (-4285, 90, 3086)
    wb.route_bunker_cable((-4285, 88, 3080), (-4285, 90, 3080), mount="wall_east", require_min_len=3)
    wb.route_bunker_cable((-4285, 90, 3081), (-4285, 90, 3085), mount="wall_east", require_min_len=3)
    wb.set_block(-4285, 90, 3086, "raidpack:bunker_cable", axis="x", mount="ceiling")
    # 2) Branch West under solid shed ceiling Y=91 straight into Shed lamp (-4289, 90, 3086)!
    wb.route_bunker_cable((-4288, 90, 3086), (-4286, 90, 3086), mount="ceiling", require_min_len=3)
    # 3) Continue East through recessed portal header conduit (-4284, 90, 3086) -> step up (-4283, 90..91, 3086) -> canopy girder (-4282..-4277, 91, 3086)!
    wb.set_block(-4284, 90, 3086, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4283, 90, 3086, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.route_bunker_cable((-4283, 91, 3086), (-4277, 91, 3086), mount="ceiling", require_min_len=3)
    # 4) Wrap cleanly around central steel column (-4276, 91, 3086) via gusset brackets (-4277, 91, 3085/3087) into BOTH dock lamps!
    wb.set_block(-4277, 91, 3085, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.set_block(-4277, 91, 3087, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4276, 91, 3083), (-4276, 91, 3085), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4276, 91, 3087), (-4276, 91, 3089), mount="ceiling", require_min_len=3)

    # 4G. M2 Interior & Cargo Staging via LayoutSolver (ZERO silent drops!)
    with wb.create_solver() as solver:
        solver.reserve_doorway((sx0, FLOOR_Y, 3086), "east", depth=2, half_width=2)
        solver.reserve_doorway((sx1, FLOOR_Y, 3086), "east", depth=2, half_width=2)
        solver.reserve_corridor(sx0 + 1, sx1, FLOOR_Y, 3085, 3087, label="m2_shed_aisle")
        solver.reserve_corridor(px0, px1, 87, 3085, 3087, label="m2_dock_main_aisle")
        solver.reserve_corridor(-4277, -4273, 87, 3087, 3094, label="m2_ramp_approach")
        solver.reserve_corridor(-4281, -4279, 87, 3078, 3085, label="m2_north_stair_landing")

        # West Dispatcher & Weighing Shed (Y=86) — Lived-in Cargo Manifest & Weighing Station!
        _assert_exact(solver, "dian_xiang_6", (-4285, FLOOR_Y, 3080), "west", role="Электрощит рампы", group="Весовая M2")
        s_desk = _assert_exact(solver, "sfz_zmzhuozi", (-4291, FLOOR_Y, 3078), "south", role="Стол кладовщика рампы", group="Весовая M2")
        solver.place_tabletop("bi_ji_ben", s_desk, dx=0, dz=0, desired_front="south", group="Весовая M2")
        solver.place_tabletop("sfz_taidengai", s_desk, dx=-1, dz=0, desired_front="south", group="Весовая M2")
        _assert_exact(solver, "sfz_dengzi", (-4291, FLOOR_Y, 3079), "north", role="Стул весовой", group="Весовая M2", require_front_clear=False)
        _assert_exact(solver, "sfz_wenjiangui", (-4288, FLOOR_Y, 3078), "south", role="Шкаф накладных", group="Весовая M2")
        _assert_exact(solver, "sfz_huowujia", (-4292, FLOOR_Y, 3082), "east", role="Взвешиваемая паллета", group="Весовая M2")
        _assert_exact(solver, "sfz_huowujia_2", (-4289, FLOOR_Y, 3083), "south", role="Паллета на весах", group="Весовая M2")
        _assert_wall_row(solver, ["sfz_tiejiazichang", "sfz_cangkuxiangzi", "sfz_huojiaman"], "south", sz1, -4293, -4285, FLOOR_Y, gap=1, role="Стеллажи и тара весовой", group="Весовая M2")
        _assert_exact(solver, "sfz_duidiepeijianxiang", (-4292, FLOOR_Y, 3090), "east", role="Ящики на проверке", group="Весовая M2")
        _assert_exact(solver, "sfz_zhixiang", (-4288, FLOOR_Y, 3091), "north", role="Распакованная коробка", group="Весовая M2")

        # Elevated Cargo Loading Platform (Y=87) — Organized North & South Cargo Bays!
        # North Cargo Bay (Z=3079..3083) + NW staging pallet breaking any open 7x7 corner
        _assert_exact(solver, "sfz_huowujia", (-4277, 87, 3082), "south", role="Паллета приёмки СЗ", group="Эстакада M2")
        _assert_exact(solver, "sfz_diancangbandui", (-4273, 87, 3080), "south", role="Штабель поддонов", group="Эстакада M2")
        _assert_exact(solver, "sfz_huowujia", (-4270, 87, 3080), "south", role="Груз на паллете", group="Эстакада M2")
        _assert_exact(solver, "sfz_cangkuxiangzi", (-4267, 87, 3081), "west", role="Экспедиционный контейнер", group="Эстакада M2")
        _assert_exact(solver, "sfz_duidiepeijianxiang", (-4274, 87, 3083), "south", role="Ящики с запчастями", group="Эстакада M2")
        _assert_exact(solver, "you_tong_1", (-4268, 87, 3083), "south", role="Бочки ГСМ к отправке", group="Эстакада M2")

        # South Cargo Bay (Z=3089..3093) — Flanking the 5m Forklift Ramp!
        _assert_exact(solver, "di_niu_1", (-4280, 87, 3089), "east", role="Гидравлическая рохля", group="Эстакада M2")
        _assert_exact(solver, "sfz_daxingwuqixiang", (-4281, 87, 3092), "north", role="Тяжёлый армейский ящик", group="Эстакада M2")
        _assert_exact(solver, "sfz_huowujia_2", (-4270, 87, 3090), "north", role="Собранная паллета", group="Эстакада M2")
        _assert_exact(solver, "sfz_zhixiangdui", (-4267, 87, 3092), "west", role="Штабель коробок к погрузке", group="Эстакада M2")
        _assert_exact(solver, "sfz_youtong", (-4264, 87, 3090), "west", role="Бочка у кромки рампы", group="Эстакада M2")

        # Packing scraps & floor debris on dock and inside weighing shed
        solver.place_floor_clutter_cluster(["zhi_xiang_1", "sfz_dishangsanluodemuban", "sfz_laji_4", "sfz_laji_5"], (-4270, 87, 3088), radius=2, seed=240, group="Мусор эстакады")
        place_debris_for_theme(solver, "warehouse", [(-4288, FLOOR_Y, 3091), (-4273, 87, 3082)], radius=2)


# ---------------------------------------------------------------------------
# PHASE 5: M3 — VEHICLE REPAIR & GARAGE BAY + SVALKA-TIER ZIL-131 SERVICE TRUCK
#          (X=-4294..-4263, Z=3102..3124)
# ---------------------------------------------------------------------------

def _build_soviet_service_truck(wb: StudioWorkbench, x_rear: int, y_base: int, z_center: int):
    """Svalka Motor Yard-grade FramedBlocks Soviet ZIL-131 Service Truck facing EAST (+X).

    Footprint: X = x_rear .. x_rear+12 (13m long), Z = z_center-2 .. z_center+2 (5m wide).
    Height: 3.875m max (Y=y_base..y_base+3.875 -> <= Y=89.875!) — drives straight out the 5m+ tall
    East Roll-Up Gate with +1.8m clearance and +1.6m under the bridge crane!
    Straddles the concrete inspection pit cleanly (chassis rails at Y=y_base face=down depths=5
    -> 3.69m standing headroom inside pit beneath the truck!).
    Sleek weathered Soviet metal panels (light_blue_terracotta + cyan_terracotta + nether_bricks),
    rounded FramedBlocks obsidian tires, forward-sloping engine hood, rounded cab roof & olive tarp.
    ZERO cyan_wool, ZERO green_terracotta, ZERO black_concrete, ZERO boxy wool cubes!
    """
    CAB = "light_blue_terracotta"  # Weathered Soviet olive-military painted steel cab (HD, non-wool!)
    RUST = "nether_bricks"         # Dark rusted heavy steel chassis, drop-sides & bumper
    STEEL = "cyan_terracotta"      # Riveted weathered steel frame, fenders & grille surround
    GRILLE = "iron_block"          # Louvered metallic radiator & engine block
    TIRE = "obsidian"              # Sleek dark rubber off-road tires (14/16 FramedBlocks profile!)
    TARP = "lapis_ore"             # Olive military canvas hoop-tilt tarp

    def p(u: int, y: int, v: int) -> tuple[int, int, int]:
        return (x_rear + u, y, z_center + v)

    # 6 Sleek FramedBlocks Heavy Rubber Tires grounded cleanly on Y=85 concrete pit curbs (v=-2 and v=+2)!
    for u in (1, 3, 9):
        for v in (-2, 2):
            _col(wb, p(u, y_base, v), TIRE, "up", (14, 14, 14, 14))
            hub_f = "north" if v < 0 else "south"
            _set(wb, *p(u, y_base, v + (-1 if v < 0 else 1)), "stone_button", face="wall", facing=hub_f, powered="false")

    # Raised dark steel chassis rails spanning OVER the inspection pit at Y=y_base (face=down, depth=5)
    for u in range(0, 12):
        for v in (-1, 0, 1):
            _col(wb, p(u, y_base, v), RUST if v != 0 else STEEL, "down", (5, 5, 5, 5))

    # Slatted Spruce & Steel Cargo Bed (u=0..5, Y=y_base+1..y_base+3 -> max Y=89.875 = 3.875m realistic height!)
    for u in range(0, 6):
        for v in (-2, -1, 0, 1, 2):
            if abs(v) == 2:
                _col(wb, p(u, y_base + 1, v), RUST, "down", (6, 6, 6, 6))
            else:
                _set(wb, *p(u, y_base + 1, v), "spruce_planks")
        # Side drop-boards at Y=y_base+2 (north intact, south partially lowered at u=3..4 showing unloading!)
        if u in (0, 5):
            _set(wb, *p(u, y_base + 2, -2), RUST)
            _set(wb, *p(u, y_base + 2, 2), RUST)
        else:
            _col(wb, p(u, y_base + 2, -2), RUST, "south", (3, 3, 3, 3))
            if u not in (3, 4):
                _col(wb, p(u, y_base + 2, 2), RUST, "north", (3, 3, 3, 3))
    # Rear tailboard (u=0) & front cargo bulkhead (u=5)
    for v in (-1, 0, 1):
        _col(wb, p(0, y_base + 2, v), RUST, "east", (3, 3, 3, 3))
        _set(wb, *p(5, y_base + 2, v), RUST)
    # Sleek Arched Olive Military Canvas Hoop-Tilt Canopy over cargo bed at Y=y_base+3 (max height = Y+3.875!)
    for u in range(0, 6):
        _col(wb, p(u, y_base + 3, -2), TARP, "up", up_ns(3, 13))
        _col(wb, p(u, y_base + 3, 2), TARP, "up", up_ns(13, 3))
        for v in (-1, 0, 1):
            _col(wb, p(u, y_base + 3, v), TARP, "up", (14, 14, 14, 14))

    # Sleek Non-Cubic FramedBlocks Soviet Military ZIL-131 Cab (u=6..8, Y=y_base+1..y_base+3 -> 3.5m height!)
    # Lower cab doors & interior seat at Y=y_base+1
    for u in (6, 7, 8):
        for v in (-1, 0, 1):
            _set(wb, *p(u, y_base + 1, v), CAB if (u != 7 or v != 0) else STEEL)
    # Slim steel running boards & door handles
    for v in (-2, 2):
        _col(wb, p(7, y_base + 1, v), STEEL, "up", (3, 3, 3, 3))
        hf = "north" if v < 0 else "south"
        _set(wb, *p(7, y_base + 1, v), "stone_button", face="wall", facing=hf, powered="false") if False else None
    # Cab upper greenhouse at Y=y_base+2: solid rear panel, side windows, split front windshield facing East!
    for v in (-1, 0, 1):
        _set(wb, *p(6, y_base + 2, v), CAB)
    for v in (-1, 1):
        _set(wb, *p(7, y_base + 2, v), "gray_stained_glass")
        _set(wb, *p(8, y_base + 2, v), "gray_stained_glass")
    _post(wb, p(8, y_base + 2, 0), CAB, axis="y")  # slim steel windshield center A-pillar
    # Rounded beveled automotive cab roof at Y=y_base+3 (max height Y=89.44!)
    for u in (6, 7, 8):
        _col(wb, p(u, y_base + 3, 0), CAB, "up", (7, 7, 7, 7))
        _col(wb, p(u, y_base + 3, -1), CAB, "up", up_ns(2, 7))
        _col(wb, p(u, y_base + 3, 1), CAB, "up", up_ns(7, 2))

    # Sleek Forward-Sloping Engine Hood (slopes cleanly DOWN west->east from windshield to radiator!) + Fenders!
    for u in (9, 10, 11):
        for v in (-1, 0, 1):
            if v == 0 and u == 11:
                _set(wb, *p(u, y_base + 1, v), GRILLE)  # metallic radiator grille
            elif v == 0:
                _set(wb, *p(u, y_base + 1, v), STEEL)   # engine block bay
            else:
                _set(wb, *p(u, y_base + 1, v), CAB)     # sculpted hood lower side walls
    # Curved FramedBlocks wheel-arch fenders over recessed front tires (u=9..10, v=-2/+2, Y=y_base+1)
    for v in (-2, 2):
        _col(wb, p(9, y_base + 1, v), CAB, "up", (5, 5, 5, 5))
        _col(wb, p(10, y_base + 1, v), STEEL, "up", up_ew(5, 2))
    # Forward-sloping engine hood crown at Y=y_base+2 (strictly descending West u=9 -> East u=11: 14->10->7->4!)
    hood_steps = ((9, 14, 11), (10, 11, 8), (11, 8, 5))
    for u, dw, de in hood_steps:
        # Center hood ridge
        _col(wb, p(u, y_base + 2, 0), CAB, "up", up_ew(dw, de))
        # Beveled hood side shoulders (tapering smoothly outward!)
        dw_o, de_o = max(2, dw - 4), max(1, de - 3)
        _col(wb, p(u, y_base + 2, -1), CAB, "up", (dw_o, dw, de, de_o))
        _col(wb, p(u, y_base + 2, 1), CAB, "up", (dw, dw_o, de_o, de))
    # Slim heavy rusted steel front bumper suspended at chassis height (u=12, Y=y_base -> NEVER blocks radiator!)
    for v in (-1, 0, 1):
        _col(wb, p(12, y_base, v), RUST, "down", (7, 7, 7, 7))
    # Round headlights on front fender noses (u=12, Y=y_base+1, v=-1/+1)
    for v in (-1, 1):
        _set(wb, *p(12, y_base + 1, v), "stone_button", face="wall", facing="east", powered="false")
    wb.features["soviet_trucks"] += 1


def build_m3_vehicle_repair_bay(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4294, -4263, 3102, 3124
    y_eave = 94  # Tall 8m industrial repair garage (Y=86..93) giving +1.6m..+1.8m clearance over ZIL-131!
    z_ridge = 3113

    # 5A. Oil-stained industrial workshop concrete floor (Y=85)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_bay = -4282 <= x <= -4264 and 3110 <= z <= 3116
            _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=333, heavy=in_bay))

    # 5B. Organic Partial NW Breach Shape (curved irregular hole — NEVER a laser-sawed rectangle!)
    def in_nw_collapse(x: int, z: int) -> bool:
        dx = (x - (-4287.5)) / 7.2
        dz = (z - 3106.5) / 5.5
        wobble = 0.22 * math.sin(x * 0.75 + z * 0.55) + 0.14 * math.cos(x * 0.4 - z * 0.9)
        return (dx * dx + dz * dz + wobble) < 1.0 and x <= -4279 and z <= 3112

    # 5C. Weathered Brick & Concrete Pilaster Walls (Y=86..93) with Jagged NW Collapse Profile
    pil_xs = {x0, -4288, -4282, -4276, -4270, x1}
    pil_zs = {z0, 3108, 3113, 3118, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
            max_y = y_eave
            if in_nw_collapse(x, z):
                dist = math.hypot(x - (-4289), z - 3104)
                jag = int(abs(math.sin(x * 0.65 + z * 0.45)) * 2.5)
                max_y = FLOOR_Y + min(6, max(2, int(dist * 0.45) + jag))
            for y in range(FLOOR_Y, max_y):
                rel = y - FLOOR_Y
                if is_pil:
                    _set(wb, x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                elif rel == 0:
                    _set(wb, x, y, z, "andesite")
                elif y >= y_eave - 2:
                    _set(wb, x, y, z, "stone_bricks")
                else:
                    h = det_hash(x + y * 5, y, z, 339)
                    _set(wb, x, y, z, "cracked_stone_bricks" if h < 0.14 else ("granite" if h < 0.22 else "bricks"))

    # Grounded high industrial workshop windows along South (Z=3124) & intact North (Z=3102) walls (Y=89..90)
    # Leaves solid stone_bricks lintel band across Y=92..93 above ALL windows!
    for wx0, wx1 in ((-4292, -4290), (-4286, -4284), (-4280, -4278), (-4274, -4272), (-4268, -4266)):
        for x in range(wx0, wx1 + 1):
            _set(wb, x, 88, z1, "stone_bricks")
            _pane(wb, x, 89, z1, "x", stained=True)
            _pane(wb, x, 90, z1, "x", stained=True)
            _set(wb, x, 91, z1, "stone_bricks")
            if x >= -4278:
                _set(wb, x, 88, z0, "stone_bricks")
                _pane(wb, x, 89, z0, "x", stained=True)
                _pane(wb, x, 90, z0, "x", stained=True)
                _set(wb, x, 91, z0, "stone_bricks")

    # 5D. Wide 7x5.7m East Truck Roll-Up Bay Opening Directly onto Open East Alley (X=-4263, Z=3110..3116)
    #     Clear full air Y=86..90 (5.0+ m tall!), shutter bottom lip at Y=91.69 (+1.81m clearance over ZIL-131!)
    _fill(wb, x1, x1, FLOOR_Y, 91, 3110, 3116, "air")
    for jz in (3109, 3117):
        for y in range(FLOOR_Y, 91):
            _set(wb, x1, y, jz, "emerald_ore")
    for z in range(3110, 3117):
        _set(wb, x1, 93, z, "cyan_concrete")
        _set(wb, x1, 92, z, "cyan_concrete")
        _col(wb, (x1, 91, z), "cyan_terracotta", "down", (5, 5, 5, 5))
    _col(wb, (x1, 91, 3110), "stone_bricks", "down", down_ns(12, 4))
    _col(wb, (x1, 91, 3116), "stone_bricks", "down", down_ns(4, 12))
    for z in range(3110, 3117):
        _set(wb, x1, GROUND_Y, z, "chiseled_stone_bricks")

    # Secondary doorways: West Central Ave personnel/parts door + North service door
    wb.cut_through_portal(wall_axis="x", wall_coord=x0, thickness=1, span_min=3117, span_max=3119, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=True)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4273, span_max=-4271, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)

    # 5E. True Continuous Pitched FramedBlocks Gable Roof (Y=94..98) + Organic Partial Collapse!
    for x in range(x0, x1 + 1):
        on_gable = x in (x0, x1)
        for z in range(z0, z1 + 1):
            if in_nw_collapse(x, z):
                continue
            half_span = 11.0
            h_n = y_eave + 0.125 + max(0.0, half_span - abs(z - z_ridge)) * 0.375
            h_s = y_eave + 0.125 + max(0.0, half_span - abs((z + 1) - z_ridge)) * 0.375
            if z == z_ridge:
                h_n = y_eave + 0.125 + half_span * 0.375
                h_s = y_eave + 0.125 + (half_span - 1.0) * 0.375
            base_y = math.floor(min(h_n, h_s))
            dn = max(1, min(16, round((h_n - base_y) * 16)))
            ds = max(1, min(16, round((h_s - base_y) * 16)))
            if on_gable:
                for fy in range(y_eave, base_y):
                    _set(wb, x, fy, z, "bricks" if fy < base_y - 1 else "stone_bricks")
                _col(wb, (x, base_y, z), "nether_bricks", "up", up_ns(dn, ds))
            else:
                mat = "cyan_terracotta" if ((x - x0) % 5 == 0 or z in (z0, z1)) else "nether_bricks"
                _col(wb, (x, base_y, z), mat, "up", up_ns(dn, ds))
                if min(dn, ds) <= 4 and base_y > y_eave:
                    _col(wb, (x, base_y - 1, z), mat, "down", (4, 4, 4, 4))

    _set(wb, x1, 96, z_ridge, "dropper", facing="east", triggered="false")

    # 5F. Monolithic Concrete Roof Girders at Y=93 + 100% FACE-TO-FACE ANCHORED BROKEN STUBS (ZERO FLOATING BLOCKS!)
    for bx in (-4276, -4270):
        wb.build_monolithic_beam(axis="z", span_min=z0 + 1, span_max=z1 - 1, cross_coord=bx, y_beam=93, material="stone_bricks", depth=8)
    for bx in (-4282, -4288):
        for z in range(3113, z1):
            _col(wb, (bx, 93, z), "stone_bricks", "down", down_ns(8, 16) if z == z1 - 1 else (8, 8, 8, 8))

    # 100% Face-to-Face Anchored Broken Roof Stubs (ZERO diagonal/floating Y-drop blocks!):
    # 1) Protruding broken steel purlin stubs anchored directly into intact X=-4278 roof blocks at exact base_y!
    for pz, py in ((3106, 95), (3109, 96), (3111, 97)):
        _post(wb, (-4279, py, pz), "nether_bricks", axis="x")
        _post(wb, (-4280, py, pz), "nether_bricks", axis="x")
    # 2) Short tapered broken beam ends face-to-face anchored to intact Z=3113 girders at Y=93 (same Y level!)
    _col(wb, (-4282, 93, 3112), "cyan_terracotta", "down", down_ns(3, 8))
    _col(wb, (-4288, 93, 3112), "nether_bricks", "down", down_ns(3, 8))

    # 3D Stepped Masonry & Fallen Corrugated Metal Rubble Mound directly under the NW collapse (100% grounded!)
    _add_rubble_mound(wb, -4288, 3106, radius=4.3, max_h=2, salt=340, bounds=(-4293, -4281, 3103, 3110))
    # Fallen broken steel beam & corrugated roof sheets resting SOLIDLY on the rubble mound (touching full blocks below!)
    _set(wb, -4289, 87, 3106, "bricks")
    _col(wb, (-4289, 88, 3106), "nether_bricks", "up", (3, 9, 6, 2))
    _set(wb, -4287, 87, 3107, "cracked_stone_bricks")
    _col(wb, (-4287, 88, 3107), "cyan_terracotta", "up", (7, 2, 4, 8))
    _set(wb, -4285, 86, 3105, "cobblestone")
    _col(wb, (-4285, 87, 3105), "nether_bricks", "up", (2, 6, 9, 4))

    # 5G. Overhead Industrial Bridge Crane («Кран-балка») at Y=92 (+1.625m CLEAR ABOVE ZIL-131!)
    for x in range(-4277, -4264):
        _col(wb, (x, 92, z0 + 1), "cyan_terracotta", "down", down_ns(12, 4))
        _col(wb, (x, 92, z1 - 1), "cyan_terracotta", "down", down_ns(4, 12))
    for z in range(z0 + 2, z1 - 1):
        mat = "emerald_ore" if z in (z0 + 2, z0 + 3, z1 - 3, z1 - 2) else "cyan_terracotta"
        _col(wb, (-4269, 92, z), mat, "down", (10, 10, 10, 10))
    # Raised central hoist trolley at Y=91 (bottom Y=91.50 — 1.625m clear above ZIL-131!)
    _set(wb, -4269, 92, 3113, "nether_bricks")
    _col(wb, (-4269, 91, 3113), "iron_block", "down", (8, 8, 8, 8))

    # 5H. Recessed Concrete Vehicle Inspection Pit («Смотровая яма» — X=-4279..-4271, Z=3112..3114, floor Y=82!)
    _fill(wb, -4282, -4270, 82, 85, 3111, 3115, "smooth_stone")
    _fill(wb, -4279, -4271, 83, 85, 3112, 3114, "air")
    for x in range(-4279, -4270):
        _set(wb, x, 82, 3113, "netherrack")
        _set(wb, x, 82, 3112, "clay")
        _set(wb, x, 82, 3114, "clay")
    _fill(wb, -4281, -4279, 83, 85, 3113, 3113, "air")
    for step in range(3):
        sx = -4281 + step
        sy = 85 - step
        _set(wb, sx, sy, 3113, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
        for fy in range(82, sy):
            _set(wb, sx, fy, 3113, "smooth_stone")

    # 5I. Svalka Motor Yard-Grade Soviet ZIL-131 Service Truck straddling the Inspection Pit facing EAST!
    _build_soviet_service_truck(wb, x_rear=-4278, y_base=FLOOR_Y, z_center=3113)

    # 5J. Built-in Pressure Gauge Manifold + Lighting (Y=92 under Y=93 beams) + 100% CONTINUOUS bunker_cable!
    #     ONE single unbroken electrical tree from dian_xiang_8 -> South lintel bus -> BOTH X=-4270 & X=-4276 -> ALL 3 lamps!
    _set(wb, -4281, 87, z1, "white_glazed_terracotta", facing="north")
    for lx, lz in ((-4276, 3119), (-4270, 3119), (-4276, 3106)):
        _set(wb, lx, 93, lz, "stone_bricks")  # solid 16/16 pocket right above deng_1!
        _assert_prop(wb, "deng_1", (lx, 92, lz), "east", role="Промышленный светильник автобокса", group="Автобокс M3", allow_floating=True)

    # Continuous armored cable tree (100% strict 6-connected from dian_xiang_8 to ALL 3 M3 deng_1 lamps!):
    # 1) Riser directly out of dian_xiang_8 (-4266, 86, 3123) up solid South wall to Y=91 solid lintel band (below Y=92 crane rail!)
    wb.route_bunker_cable((-4266, 87, 3123), (-4266, 91, 3123), mount="wall_south", require_min_len=3)
    # 2) Horizontal South lintel bus strictly from X=-4267 to X=-4276 on solid Y=91 stone_bricks band (ZERO dead-end branch!)
    wb.route_bunker_cable((-4276, 91, 3123), (-4267, 91, 3123), mount="wall_south", require_min_len=3)
    # 3) Step cleanly up under the two roof girders (X=-4270 and X=-4276) into continuous ceiling trays to ALL 3 lamps!
    wb.route_bunker_cable((-4270, 92, 3120), (-4270, 92, 3122), mount="ceiling", require_min_len=3)
    wb.set_block(-4270, 91, 3122, "raidpack:bunker_cable", axis="y", mount="ceiling")
    wb.route_bunker_cable((-4276, 92, 3120), (-4276, 92, 3122), mount="ceiling", require_min_len=3)
    wb.set_block(-4276, 91, 3122, "raidpack:bunker_cable", axis="y", mount="ceiling")
    wb.route_bunker_cable((-4276, 92, 3107), (-4276, 92, 3118), mount="ceiling", require_min_len=3)

    # 5K. M3 Workshop Equipment, Compressor, Tool Benches, SW Tire/Oil Bay & Clutter via LayoutSolver!
    with wb.create_solver() as solver:
        solver.reserve_doorway((x1, FLOOR_Y, 3113), "west", depth=3, half_width=3)
        solver.reserve_doorway((x0, FLOOR_Y, 3118), "east", depth=2, half_width=2)
        solver.reserve_doorway((-4272, FLOOR_Y, z0), "south", depth=2, half_width=2)
        solver.reserve_corridor(-4292, -4265, FLOOR_Y, 3118, 3120, label="m3_south_mechanic_aisle")
        solver.reserve_corridor(-4283, -4279, FLOOR_Y, 3112, 3117, label="m3_pit_stair_approach")
        solver.reserve_corridor(-4277, -4266, FLOOR_Y, 3106, 3108, label="m3_north_walkway")

        # South Mechanic & Compressor Wall (Z=3124)
        _assert_exact(solver, "dian_xiang_8", (-4266, FLOOR_Y, 3123), "north", role="Силовой электрощит автобокса", group="Автобокс M3")
        _assert_wall_row(
            solver,
            ["gong_zuo_tai_2", "wu_zi_xiang_3", "sfz_lantugongjutai", "sfz_fadianji", "sfz_daxinggongjuxiang"],
            "south", z1, -4291, -4270, FLOOR_Y, gap=2, role="Верстаки, компрессор и инструмент", group="Автобокс M3",
        )
        # Mechanic Tire & Service Focal Cluster in SW bay (breaks 7x7 empty SW floor while keeping 3m south aisle clear!)
        _assert_exact(solver, "sfz_luntai", (-4286, FLOOR_Y, 3115), "east", role="Стенд замены колеса ЗИЛ", group="Автобокс M3")
        _assert_exact(solver, "sfz_luntai_2", (-4286, FLOOR_Y, 3116), "east", role="Снятая покрышка у ямы", group="Автобокс M3")
        _assert_exact(solver, "sfz_youtong", (-4288, FLOOR_Y, 3115), "south", role="Бочка промывочного масла", group="Автобокс M3")
        _assert_exact(solver, "sfz_gongjuxiang", (-4277, FLOOR_Y, 3117), "south", role="Ящик инструментов у смотровой ямы", group="Автобокс M3")
        _assert_exact(solver, "sfz_luntai", (-4293, FLOOR_Y, 3114), "east", role="Запасное колесо у стены", group="Автобокс M3")

        # North Intact Parts & Oil Wall (Z=3102, east of collapse!)
        _assert_wall_row(
            solver,
            ["sfz_duidiepeijianxiang", "sfz_youtong", "sfz_peijianxiang", "sfz_gongjuxiang"],
            "north", z0, -4278, -4265, FLOOR_Y, gap=1, role="Запчасти и моторное масло", group="Автобокс M3",
        )
        _assert_exact(solver, "you_tong_1", (-4264, FLOOR_Y, 3107), "west", role="Бочки отработки у ворот", group="Автобокс M3")

        # Rubble debris fanning naturally from NW collapse + oily rags/tools by mechanic benches + inside pit
        solver.place_floor_clutter_cluster(
            ["sfz_yiduizhuantou", "sfz_dishangsanluodezhuantou", "sfz_dishangsanluodemuban", "sfz_laji_5"],
            (-4285, FLOOR_Y, 3111), radius=3, seed=355, group="Обвал автобокса M3",
        )
        place_debris_for_theme(solver, "industrial", [(-4285, FLOOR_Y, 3121), (-4273, FLOOR_Y, 3121), (-4268, FLOOR_Y, 3107)], radius=2)
        _assert_exact(solver, "sfz_laji_3", (-4275, 83, 3114), "north", role="Ветошь в смотровой яме", group="Автобокс M3", require_front_clear=False)


# ---------------------------------------------------------------------------
# PHASE 6: M4 — OCHRE-BRICK MONITOR-SKYLIGHT SUPPLY WAREHOUSE
#          (X=-4294..-4263, Z=3130..3148)
# ---------------------------------------------------------------------------

def build_m4_supply_warehouse(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4294, -4263, 3130, 3148
    y_eave = 92  # 6m interior headroom (Y=86..91)
    z_ridge = 3139

    # 6A. Industrial warehouse concrete floor (Y=85)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_main = 3138 <= z <= 3140
            _set(wb, x, GROUND_Y, z, _floor_concrete(x, z, salt=444, heavy=in_main))

    # 6B. Ochre-Brown Aged Brick (gold_ore) + Precast Concrete Pilaster Walls (distinct from M1/M3 red brick!)
    pil_xs = {x0, -4288, -4281, -4275, -4269, x1}
    pil_zs = {z0, 3135, 3139, 3143, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and z in pil_zs) or (on_z and x in pil_xs)
            for y in range(FLOOR_Y, y_eave):
                rel = y - FLOOR_Y
                if is_pil:
                    _set(wb, x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                elif rel == 0:
                    _set(wb, x, y, z, "andesite")
                elif rel == 5:
                    _set(wb, x, y, z, "stone_bricks")
                elif rel == 4 and not is_pil and ((on_z and (x - x0) % 6 in (2, 3, 4)) or (on_x and z in (3132, 3133, 3145, 3146))):
                    # High grounded warehouse clerestory windows on Y=89 stone_bricks sill!
                    _pane(wb, x, y, z, "x" if on_z else "z", stained=True)
                elif rel == 3 and not is_pil and ((on_z and (x - x0) % 6 in (2, 3, 4)) or (on_x and z in (3132, 3133, 3145, 3146))):
                    _set(wb, x, y, z, "stone_bricks")
                else:
                    h = det_hash(x + y * 7, y, z, 448)
                    _set(wb, x, y, z, "gold_ore" if h < 0.82 else "bricks")

    # 6C. Three Wide Full-Thickness Receiving & Shipping Portals
    #     West Central Avenue Shipping Portal (X=-4294, Z=3138..3140) + rain hood
    wb.cut_through_portal(wall_axis="x", wall_coord=x0, thickness=1, span_min=3138, span_max=3140, y_floor=FLOOR_Y, height=4, frame_mat="cyan_terracotta", arch_chamfer=True)
    for z in range(3137, 3142):
        _col(wb, (x0 - 1, 90, z), "nether_bricks", "up", up_ew(2, 12))
    #     East Alley Truck Receiving Portal (X=-4263, Z=3138..3140)
    wb.cut_through_portal(wall_axis="x", wall_coord=x1, thickness=1, span_min=3138, span_max=3140, y_floor=FLOOR_Y, height=4, frame_mat="cyan_terracotta", arch_chamfer=True)
    #     North Cross-Alley Personnel & Cart Door (Z=3130, X=-4279..-4277)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4279, span_max=-4277, y_floor=FLOOR_Y, height=3, frame_mat="cyan_terracotta", arch_chamfer=False)

    # 6D. Pitched Corrugated Metal Gable Roof + Raised Glazed Clerestory Skylight Monitor Lantern!
    #     Monitor spans X=-4288..-4269, Z=3137..3141 (Y=94..97) — unmistakable warehouse skyline!
    mx0, mx1, mz0, mz1 = -4288, -4269, 3137, 3141
    for x in range(x0, x1 + 1):
        on_gable = x in (x0, x1)
        in_mon_x = mx0 <= x <= mx1
        for z in range(z0, z1 + 1):
            if in_mon_x and mz0 < z < mz1:
                continue  # Open glazed skylight well up into monitor lantern!
            half_span = 9.0
            h_n = y_eave + 0.125 + max(0.0, half_span - abs(z - z_ridge)) * 0.35
            h_s = y_eave + 0.125 + max(0.0, half_span - abs((z + 1) - z_ridge)) * 0.35
            if z == z_ridge:
                h_n = y_eave + 0.125 + half_span * 0.35
                h_s = y_eave + 0.125 + (half_span - 1.0) * 0.35
            base_y = math.floor(min(h_n, h_s))
            dn = max(1, min(16, round((h_n - base_y) * 16)))
            ds = max(1, min(16, round((h_s - base_y) * 16)))
            if on_gable:
                for fy in range(y_eave, base_y):
                    _set(wb, x, fy, z, "gold_ore" if fy < base_y - 1 else "stone_bricks")
                _col(wb, (x, base_y, z), "stone_bricks", "up", up_ns(dn, ds))
            else:
                mat = "nether_bricks" if ((x - x0) % 5 == 0 or z in (z0, z1)) else "cyan_terracotta"
                _col(wb, (x, base_y, z), mat, "up", up_ns(dn, ds))
                if min(dn, ds) <= 4 and base_y > y_eave:
                    _col(wb, (x, base_y - 1, z), mat, "down", (4, 4, 4, 4))

    # Glazed Clerestory Monitor Lantern (X=-4288..-4269, Z=3137..3141, Y=94..97)
    for x in range(mx0, mx1 + 1):
        for z in range(mz0, mz1 + 1):
            on_edge = x in (mx0, mx1) or z in (mz0, mz1)
            if on_edge:
                _set(wb, x, 94, z, "stone_bricks")  # solid monitor curb seated onto roof
                if z in (mz0, mz1) and mx0 < x < mx1:
                    if (x - mx0) % 4 == 0:
                        _set(wb, x, 95, z, "gray_wool")
                    else:
                        _pane(wb, x, 95, z, "x", stained=True)
                else:
                    _set(wb, x, 95, z, "gray_wool" if z in (mz0, mz1) else "cyan_terracotta")
                _set(wb, x, 96, z, "stone_bricks")
    # Sloped corrugated metal monitor lantern roof hood (Y=96..97)
    for x in range(mx0, mx1 + 1):
        _col(wb, (x, 97, mz0), "nether_bricks", "up", up_ns(2, 10))
        _col(wb, (x, 97, mz1), "nether_bricks", "up", up_ns(10, 2))
        _col(wb, (x, 97, mz0 + 1), "nether_bricks", "up", up_ns(10, 15))
        _col(wb, (x, 97, mz1 - 1), "nether_bricks", "up", up_ns(15, 10))
        _col(wb, (x, 97, z_ridge), "nether_bricks", "up", (16, 16, 16, 16))
        # Solid underside ceiling soffit across monitor top so zero sky cracks
        for z in range(mz0 + 1, mz1):
            _col(wb, (x, 96, z), "cyan_terracotta", "down", (6, 6, 6, 6))

    # 6E. Monolithic FramedBlocks Roof Trusses + Industrial Lighting + Continuous bunker_cable!
    beam_xs = (-4288, -4281, -4275, -4269)
    for bx in beam_xs:
        wb.build_monolithic_beam(axis="z", span_min=z0 + 1, span_max=z1 - 1, cross_coord=bx, y_beam=91, material="stone_bricks", depth=8)

    # Solid 16/16 mounting pockets on the beams for 6 industrial warehouse deng_1 lamps (central + aisles)!
    m4_lamps = [
        (-4288, 90, 3139), (-4281, 90, 3139), (-4275, 90, 3139), (-4269, 90, 3139),
        (-4288, 90, 3133), (-4269, 90, 3145),
    ]
    for lx, ly, lz in m4_lamps:
        _set(wb, lx, 91, lz, "stone_bricks")  # solid 16/16 backing right above deng_1!
        _assert_prop(wb, "deng_1", (lx, ly, lz), "east", role="Промышленный светильник склада", group="Склад M4", allow_floating=True)

    # Continuous armored bunker_cable from East Receiving Switchgear (dian_xiang_5 at -4264, 86, 3136)
    # -> climbs solid East wall to Y=89 solid concrete window-sill band -> runs continuously along solid Y=89 band
    # (NEVER crossing clerestory glass windows at Y=90!) -> rises up solid concrete pilasters to beam ceiling cables!
    wb.route_bunker_cable((-4264, 88, 3136), (-4264, 89, 3136), mount="wall_east", require_min_len=2)
    wb.route_bunker_cable((-4264, 89, 3131), (-4264, 89, 3135), mount="wall_east", require_min_len=3)
    wb.route_bunker_cable((-4288, 89, 3131), (-4265, 89, 3131), mount="wall_north", require_min_len=3)
    # Step up 1 block at each solid concrete pilaster (X=-4288, -4281, -4275, -4269) into continuous beam ceiling runs!
    for px in (-4288, -4281, -4275, -4269):
        wb.set_block(px, 90, 3131, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.set_block(-4288, 90, 3132, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.route_bunker_cable((-4288, 90, 3134), (-4288, 90, 3138), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4281, 90, 3132), (-4281, 90, 3138), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4275, 90, 3132), (-4275, 90, 3138), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4269, 90, 3132), (-4269, 90, 3138), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4269, 90, 3140), (-4269, 90, 3144), mount="ceiling", require_min_len=3)

    # 6F. REAL Navigable Open-Steel ZCraft Shelving Aisles via LayoutSolver (ALL aisles >= 2-3 blocks wide!)
    #     Layout along Z=3131..3147:
    #       Z=3131: North Wall Racks (1m deep) + NE Storekeeper Receiving Desk
    #       Z=3132..3134: 3m-wide CLEAR North Aisle!
    #       Z=3135..3136: North Back-to-Back Open Steel Rack Islands (West & East of central N-S aisle)
    #       Z=3138..3140: 3m-wide CLEAR Main Shipping Corridor!
    #       Z=3142..3143: South Back-to-Back Open Steel Rack Islands (West & East of central N-S aisle)
    #       Z=3144..3146: 3m-wide CLEAR South Aisle!
    #       Z=3147: South Wall Racks (1m deep)
    with wb.create_solver() as solver:
        solver.reserve_doorway((x0, FLOOR_Y, 3139), "east", depth=2, half_width=2)
        solver.reserve_doorway((x1, FLOOR_Y, 3139), "west", depth=2, half_width=2)
        solver.reserve_doorway((-4278, FLOOR_Y, z0), "south", depth=2, half_width=2)
        solver.reserve_corridor(x0 + 1, x1 - 1, FLOOR_Y, 3138, 3140, label="m4_main_ew_corridor")
        solver.reserve_corridor(-4280, -4277, FLOOR_Y, z0 + 1, z1 - 1, label="m4_main_ns_cross_aisle")
        solver.reserve_corridor(x0 + 1, x1 - 1, FLOOR_Y, 3133, 3134, label="m4_north_aisle")
        solver.reserve_corridor(x0 + 1, x1 - 1, FLOOR_Y, 3144, 3145, label="m4_south_aisle")
        solver.reserve_corridor(x0 + 1, x0 + 2, FLOOR_Y, z0 + 2, z1 - 2, label="m4_west_end_aisle")
        solver.reserve_corridor(-4266, -4265, FLOOR_Y, z0 + 2, z1 - 2, label="m4_east_end_aisle")

        # East Receiving Electrical Switchboard (tucked flush on East wall at Z=3136, clear of all aisles & doorway!)
        _assert_exact(solver, "dian_xiang_5", (-4264, FLOOR_Y, 3136), "west", role="Электрощит склада M4", group="Склад M4")

        # North Wall Shelving (West half) + NE Storekeeper Receiving Office
        _assert_wall_row(solver, ["sfz_tiejiazichang", "sfz_huojiaman", "sfz_tiejiazichang", "sfz_cangkuxiangzi"], "north", z0, -4291, -4282, FLOOR_Y, gap=1, role="Северные стеллажи", group="Склад M4 север")
        sk_desk = _assert_exact(solver, "sfz_zmzhuozi", (-4272, FLOOR_Y, 3131), "south", role="Стол кладовщика", group="Приёмка M4")
        solver.place_tabletop("bi_ji_ben", sk_desk, dx=0, dz=0, desired_front="south", group="Приёмка M4")
        solver.place_tabletop("sfz_taidengai", sk_desk, dx=-1, dz=0, desired_front="south", group="Приёмка M4")
        _assert_exact(solver, "sfz_dengzi", (-4272, FLOOR_Y, 3132), "north", role="Стул кладовщика", group="Приёмка M4", require_front_clear=False)
        _assert_wall_row(solver, ["sfz_wenjiangui", "sfz_baoxiangui"], "north", z0, -4269, -4266, FLOOR_Y, gap=1, role="Учёт и сейф склада", group="Приёмка M4")

        # South Wall Shelving (Full East-West span)
        _assert_wall_row(solver, ["sfz_tiejiazichang", "sfz_huojiaman", "sfz_cangkuxiangzi", "sfz_tiejiazichang"], "south", z1, -4291, -4282, FLOOR_Y, gap=0, role="Юго-западные стеллажи", group="Склад M4 юг")
        _assert_wall_row(solver, ["sfz_huojiaman", "sfz_tiejiazichang", "you_tong_1", "sfz_huojiaman"], "south", z1, -4275, -4265, FLOOR_Y, gap=0, role="Юго-восточные стеллажи", group="Склад M4 юг")

        # 4 Navigable Open-Steel Island Shelving Rows (ZERO solid cube walls!)
        # NW Island (X=-4290..-4282, Z=3135..3136)
        _assert_exact(solver, "sfz_tiejiazichang", (-4289, FLOOR_Y, 3135), "north", role="Островной стеллаж СЗ-1", group="Стеллажи СЗ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4285, FLOOR_Y, 3135), "north", role="Островной стеллаж СЗ-2", group="Стеллажи СЗ M4")
        _assert_exact(solver, "sfz_huojiaman", (-4282, FLOOR_Y, 3135), "north", role="Торцевой стеллаж СЗ", group="Стеллажи СЗ M4")
        _assert_exact(solver, "sfz_huowujia", (-4289, FLOOR_Y, 3136), "south", role="Паллета снабжения СЗ", group="Стеллажи СЗ M4")
        _assert_exact(solver, "sfz_cangkuxiangzi", (-4285, FLOOR_Y, 3136), "south", role="Контейнер СЗ", group="Стеллажи СЗ M4")
        _assert_exact(solver, "sfz_zhixiang", (-4281, FLOOR_Y, 3137), "south", role="Коробка приёмки на перекрёстке", group="Стеллажи СЗ M4")

        # NE Island (X=-4275..-4268, Z=3135..3136)
        _assert_exact(solver, "sfz_tiejiazichang", (-4274, FLOOR_Y, 3135), "north", role="Островной стеллаж СВ-1", group="Стеллажи СВ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4270, FLOOR_Y, 3135), "north", role="Островной стеллаж СВ-2", group="Стеллажи СВ M4")
        _assert_exact(solver, "sfz_huojiaman", (-4268, FLOOR_Y, 3135), "north", role="Торцевой стеллаж СВ", group="Стеллажи СВ M4")
        _assert_exact(solver, "sfz_huowujia", (-4274, FLOOR_Y, 3136), "south", role="Паллета снабжения СВ", group="Стеллажи СВ M4")
        _assert_exact(solver, "sfz_cangkuxiangzi", (-4270, FLOOR_Y, 3136), "south", role="Ящик снабжения СВ", group="Стеллажи СВ M4")

        # SW Island (X=-4290..-4282, Z=3142..3143)
        _assert_exact(solver, "sfz_huowujia_2", (-4289, FLOOR_Y, 3142), "north", role="Паллета провизии ЮЗ", group="Стеллажи ЮЗ M4")
        _assert_exact(solver, "sfz_cangkuxiangzi", (-4285, FLOOR_Y, 3142), "north", role="Контейнер провизии ЮЗ", group="Стеллажи ЮЗ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4289, FLOOR_Y, 3143), "south", role="Островной стеллаж ЮЗ-1", group="Стеллажи ЮЗ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4285, FLOOR_Y, 3143), "south", role="Островной стеллаж ЮЗ-2", group="Стеллажи ЮЗ M4")
        _assert_exact(solver, "sfz_huojiaman", (-4282, FLOOR_Y, 3143), "south", role="Торцевой стеллаж ЮЗ", group="Стеллажи ЮЗ M4")

        # SE Island (X=-4275..-4268, Z=3142..3143)
        _assert_exact(solver, "sfz_cangkuxiangzi", (-4273, FLOOR_Y, 3142), "north", role="Контейнер снабжения ЮВ", group="Стеллажи ЮВ M4")
        _assert_exact(solver, "sfz_huowujia", (-4269, FLOOR_Y, 3142), "north", role="Паллета снабжения ЮВ", group="Стеллажи ЮВ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4274, FLOOR_Y, 3143), "south", role="Островной стеллаж ЮВ-1", group="Стеллажи ЮВ M4")
        _assert_exact(solver, "sfz_tiejiazichang", (-4270, FLOOR_Y, 3143), "south", role="Островной стеллаж ЮВ-2", group="Стеллажи ЮВ M4")
        _assert_exact(solver, "sfz_huojiaman", (-4268, FLOOR_Y, 3143), "south", role="Торцевой стеллаж ЮВ", group="Стеллажи ЮВ M4")

        # Realistic warehouse floor clutter at rack ends & receiving corners (aisles stay >=2m clear!)
        place_debris_for_theme(solver, "warehouse", [(-4292, FLOOR_Y, 3132), (-4292, FLOOR_Y, 3146), (-4266, FLOOR_Y, 3132), (-4266, FLOOR_Y, 3146)], radius=2)


# ---------------------------------------------------------------------------
# PHASE 7: SOUTH GATE KPP INTERIOR + CENTRAL AVENUE & GATE TACTICAL DRESSING
# ---------------------------------------------------------------------------

def dress_south_gate_and_avenue(wb: StudioWorkbench):
    with wb.create_solver() as solver:
        # Reserve the entire 11m+ Central Avenue road lane & 10m South Gate vehicle throat!
        solver.reserve_corridor(-4311, -4301, FLOOR_Y, 3048, 3172, label="main_highway_and_south_gate")
        solver.reserve_corridor(-4315, -4313, FLOOR_Y, 3048, 3153, label="west_sidewalk_w1_w4")
        solver.reserve_corridor(-4297, -4295, FLOOR_Y, 3048, 3150, label="east_sidewalk_m1_m4")
        solver.reserve_corridor(-4262, -4255, FLOOR_Y, 3048, 3153, label="east_alley_open_lane")
        solver.reserve_doorway((-4296, FLOOR_Y, 3151), "south", depth=2, half_width=1)

        # South Gate KPP Guard Booth Interior (X=-4298..-4294, Z=3152..3155)
        k_desk = _assert_exact(solver, "sfz_zhuozi_5", (-4297, FLOOR_Y, 3155), "north", role="Стол дежурного южного КПП", group="Южный КПП")
        solver.place_tabletop("sfz_laoshishouyinji", k_desk, dx=0, dz=0, desired_front="north", group="Южный КПП")
        _assert_exact(solver, "sfz_dengzi", (-4297, FLOOR_Y, 3154), "south", role="Стул дежурного КПП", group="Южный КПП", require_front_clear=False)
        _assert_exact(solver, "dian_xiang_5", (-4294, FLOOR_Y, 3155), "west", role="Электрощит южных ворот", group="Южный КПП")
        _assert_exact(solver, "sfz_yiliaoxiangzi", (-4294, FLOOR_Y, 3152), "west", role="Аптечка КПП", group="Южный КПП")
        solver.place_floor_clutter_cluster(["sfz_sanluodebaozhi", "sfz_laji_4"], (-4296, FLOOR_Y, 3153), radius=1, seed=701, group="Южный КПП")

        # Flanking Concrete Checkpoint Roadblocks OUTSIDE the 10m vehicle lane & West sidewalk!
        _assert_exact(solver, "sfz_shitouluzhang", (-4313, FLOOR_Y, 3157), "south", role="Западный дорожный блок южных ворот", group="Южные ворота")
        _assert_exact(solver, "lu_zhang_2", (-4296, FLOOR_Y, 3159), "south", role="Восточный бетонный барьер южных ворот", group="Южные ворота")
        _assert_exact(solver, "sfz_luzhang", (-4290, FLOOR_Y, 3153), "north", role="Барьер периметра за КПП", group="Южные ворота")

        # Restrained Central Avenue building-side utility props (tucked at alley corners, >=12m clear lane!)
        _assert_exact(solver, "sfz_shuiniguan", (-4294, FLOOR_Y, 3072), "west", role="Бетонная труба у проезда M1-M2", group="Центральный проезд")
        _assert_exact(solver, "sfz_youtong", (-4294, FLOOR_Y, 3100), "west", role="Бочка у проезда M2-M3", group="Центральный проезд")
        _assert_exact(solver, "sfz_diancangbandui", (-4293, FLOOR_Y, 3127), "west", role="Поддоны у склада M4", group="Центральный проезд")
        # Light curb gutter litter strictly outside the main roadway
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5"], (-4294, FLOOR_Y, 3074), radius=1, seed=711, group="Центральный проезд")
        solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_sanluodebaozhi"], (-4294, FLOOR_Y, 3128), radius=1, seed=712, group="Центральный проезд")
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_dishangguantou_1"], (-4298, FLOOR_Y, 3158), radius=1, seed=713, group="Южные ворота")


# ---------------------------------------------------------------------------
# FINAL STATIC AUDIT ASSERTIONS (BANNED MATERIALS, BOUNDS, ZERO STUBS)
# ---------------------------------------------------------------------------

def audit_plan_strict(wb: StudioWorkbench):
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for pos, blk in wb.edits.items():
        x, y, z = pos
        assert x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1, f"OUT OF BOUNDS EDIT: {pos}"
        n = get(blk, "Name", "")
        assert n not in STRICT_BANNED, f"STRICT_BANNED block placed at {pos}: {n}"
        if n.startswith("framedblocks:"):
            camo, _ = framed_camo_state(wb.bes.get(pos))
            assert camo not in STRICT_BANNED, f"STRICT_BANNED camo placed at {pos}: {camo}"

    # Verify East Alley X=-4262..-4255, Z=3048..3153 is 100% open air at Y=86..108 and paved at Y=85!
    for x in range(-4262, -4254):
        for z in range(3048, 3154):
            assert wb.name((x, GROUND_Y, z)) not in AIR, f"East Alley hole at {(x, GROUND_Y, z)}"
            for y in range(FLOOR_Y, 108):
                assert wb.name((x, y, z)) in AIR, f"East Alley obstacle at {(x, y, z)}: {wb.name((x, y, z))}"

    # Verify Central Avenue vehicle lane X=-4310..-4301 is 100% open air at Y=86..90 from Z=3048 all the way to Z=3172!
    for x in range(-4310, -4300):
        for z in range(3048, 3173):
            for y in range(FLOOR_Y, 90):
                n = wb.name((x, y, z))
                assert n in AIR, f"Central Avenue / South Gate vehicle lane blocked at {(x, y, z)}: {n}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    clear_and_grade_yard(wb)
    build_real_south_gate(wb)
    build_m1_command_hq(wb)
    build_m2_cargo_loading_dock(wb)
    build_m3_vehicle_repair_bay(wb)
    build_m4_supply_warehouse(wb)
    dress_south_gate_and_avenue(wb)
    audit_plan_strict(wb)
    return wb


# ---------------------------------------------------------------------------
# PREVIEW WORLD EXPORT (SAFE DRY-RUN COPY FOR map_verify.py & gpu_inspector.py)
# ---------------------------------------------------------------------------

def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Export a complete standalone readable preview world copy (NEVER touches saves/projecty-world!)."""
    preview_dir = Path(preview_dir)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    # Copy project_y_zones.json so WorldView(preview_dir) opens natively
    src_zones = WORLD_DEFAULT / "project_y_zones.json"
    if src_zones.exists():
        shutil.copy2(src_zones, preview_dir / "project_y_zones.json")

    # Add 1-chunk lighting halo around edited geometry chunks (exact parity with commit_workbench)
    geometry = {(x // 16, z // 16) for x, _, z in wb.edits}
    halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
    for cx, cz in halo - geometry:
        p = (cx * 16, 0, cz * 16)
        wb.edits[p] = wb.view.block(p)
        if p in wb.view.entities:
            wb.bes[p] = copy.deepcopy(wb.view.entities[p])

    # Pre-copy neighboring regions covering +96m margin around bounds for wide-context GPU renders
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS
    needed_regs = {
        (rx, rz)
        for rx in range((x0 - 96) // 512, (x1 + 96) // 512 + 1)
        for rz in range((z0 - 96) // 512, (z1 + 96) // 512 + 1)
    }
    for rx, rz in sorted(needed_regs):
        rname = f"r.{rx}.{rz}.mca"
        src_r = WORLD_DEFAULT / "region" / rname
        if src_r.exists():
            shutil.copy2(src_r, reg_dir / rname)

    # Stage modified region files into preview_dir/region (byte-verified by stage_plan!)
    paths, changes = stage_plan(wb, reg_dir)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )

    # Save concise build manifest inside preview_dir for coordinator & critic inspection
    manifest = {
        "script": str(Path(__file__).resolve()),
        "allowed_bounds": list(ALLOWED_BOUNDS),
        "cells_edited": len(wb.edits),
        "block_entities": len(wb.bes),
        "features": dict(wb.features),
        "props_placed": len(wb.prop_log),
        "props_by_group": dict(Counter(p.get("group", "") for p in wb.prop_log)),
        "props_by_id": dict(Counter(p.get("id", "") for p in wb.prop_log)),
        "verify_spec": REAL_VERIFY_SPEC,
    }
    (preview_dir / "build_manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
    return manifest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world (coordinator only)")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export readable preview world copy for verification & GPU renders")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on preview world (fails non-zero on errors)")
    args = parser.parse_args()

    if args.apply:
        res = commit_workbench(
            build_plan,
            apply=True,
            backup_prefix="projecty-cordon-north-mid-",
            description="Cordon North Industrial Yard — Mid Row (M1..M4), Central Avenue & Real South Gate",
            verify_bbox=ALLOWED_BOUNDS,
            verify_spec=REAL_VERIFY_SPEC,
            verify_outdoor=True,
            enforce_verify=True,
        )
        print("RESULT:", json.dumps(res, ensure_ascii=False))
        return

    view = WorldView(WORLD_DEFAULT)
    wb = build_plan(view)
    try:
        print(f"BUILT PLAN: edits={len(wb.edits)}, bes={len(wb.bes)}, props={len(wb.prop_log)}, features={dict(wb.features)}")
        print("PROPS BY GROUP:", dict(Counter(p.get("group", "") for p in wb.prop_log)))

        if args.preview_dir:
            manifest = export_preview_world(wb, args.preview_dir)
            print(f"PREVIEW WORLD EXPORTED: {args.preview_dir} ({manifest['cells_edited']} edits, {manifest['props_placed']} props)")

        if args.verify or not args.preview_dir:
            target_overlay = PlanOverlay(view=WorldView(args.preview_dir)) if args.preview_dir else wb.to_overlay()
            rep = verify_region(target_overlay, ALLOWED_BOUNDS, spec=REAL_VERIFY_SPEC, outdoor=True, check_hd=True)
            print_verify_summary(rep, limit=30)
            if args.preview_dir:
                (args.preview_dir / "verify_report.json").write_text(json.dumps(rep, indent=2, ensure_ascii=False), encoding="utf-8")
            if rep["status"] != "PASS":
                sys.exit(1)
    finally:
        wb.close()


if __name__ == "__main__":
    main()
