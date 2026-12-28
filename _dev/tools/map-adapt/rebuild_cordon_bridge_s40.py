"""Wave 1 Builder 06A: Full architectural rebuild of Rail Bridge Military Checkpoint (S40) in Cordon.

Ownership bounds (STRICT): X=-4135..-4092, Y=68..98, Z=3440..3516
Shared seam with Builder 06B (Grain Elevator):
  - Grades a 6 m wide gravel/asphalt turnoff stub branching WEST from the main highway right past the
    KPP through X=-4135, Z=3499..3504 at Y=75 (respecting the live East Barn solid wall at
    X=-4135, Z=3506..3516 while keeping Z=3505 smoothly graded to Y=76 against the barn plinth).

Architecture (benchmarked against Svalka South KPP):
  1. Complete purge of legacy Stalwar clutter under & north/south of the rail bridge:
     all 36 white gray_terracotta cubes, 87 transverse coal_ore PO-2 walls, 34 red_mushroom_block
     canopy tiles, 22 cobwebs, 17 redstone_block wall blocks, 18 emerald_block piles, 10 old sponge
     blocks, 9 oak_fence posts, 2 dead-end iron_door blocks, 4 nether_quartz_ore blocks, 2 banned
     vanilla oak_wall_sign blocks, and the west-lane gravel mound.
     Preserves 100% of the collapsed steel truss rail bridge overhead (Y>=85), the East Barn wall
     (X=-4135..-4134, Z=3506..3516), and the living tree at (-4097, 75..82, 3504).
  2. Unobstructed >=11 m wide x >=6 m tall paved military convoy highway running continuously from
     Z=3440 straight under the bridge (X=-4122..-4112) and sweeping smoothly into the south Cordon
     highway (X=-4111..-4101 at Z=3508..3516), with coherent concrete road plates, dual worn wheel
     tracks, stone curbs, and single-layer FramedBlocks embankment transitions.
  3. Monumental Soviet poured-concrete bridge abutment dressing (X=-4126 west face, X=-4108 east
     face, Z=3458..3466, Y=74..84) + slim East Abutment inspection awning (X=-4111..-4109, strictly
     outside the 11 m carriageway) + high-clearance overhead steel checkpoint gantry spanning the
     roadway at Y=82..83 (6 full meters clearance underneath!) carrying two deng_1 floodlights and
     continuous raidpack:bunker_cable power lines.
  4. Svalka South-KPP-grade Reinforced-Concrete Guardhouse & Sandbagged Rooftop Watch Post OFF THE
     ROAD on the West Fork plateau (X=-4132..-4124, Z=3488..3497, floor Y=75 / walking Y=76):
     - Grounded concrete foundation with 45-deg battered plinth skirts and single-layer slope blend;
     - Weathered Soviet brick + precast concrete pilasters, 2-block-wide open bunker-door portals
       facing East (highway) and South (Grain Elevator turnoff), glazed observation windows facing
       North (bridge), East (highway), and South (turnoff);
     - Sculpted cantilevered FramedBlocks concrete roof canopy (projecting East & South on 0/16
       corbels), 2-block-wide exterior concrete staircase on West facade up to a sandbagged rooftop
       observation & heavy-MG post (Y=81) with corrugated steel shelter and radio antenna mast;
     - Sheltered exterior diesel generator & breaker kiosk (X=-4134..-4130, Z=3483..3487) feeding
       continuous, zero-stub raidpack:bunker_cable runs to the guardhouse interior, exterior canopy,
       and rooftop fixtures;
     - Lived-in guardhouse interior (pass-control & radio desk, rifle rack, weapon locker, military
       bunk, gear locker, filing cabinet, deng_1 lighting, and role-linked floor clutter).
  5. Roadside raised counterweight boom-gate housing (strictly behind West curb, never narrowing
     the highway) and low flanking 3D ZCraft sandbag nests strictly behind roadside curbs.

Dry-run / preview-world safe by default. NEVER run --apply while testing!
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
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

ALLOWED_BOUNDS = (-4135, -4092, 68, 98, 3440, 3516)
VERIFY_BBOX = (-4135, -4092, 72, 93, 3440, 3516)

# Real outside surface entrances & interior/rooftop/awning targets for map_verify.py
VERIFY_SPEC = {
    "entrances": [
        [-4117, 75, 3442],  # North highway arrival
        [-4106, 75, 3514],  # South highway arrival
        [-4134, 76, 3501],  # West Grain Elevator turnoff arrival
    ],
    "targets": [
        [-4117, 75, 3462],  # Highway center directly under Rail Bridge
        [-4110, 75, 3462],  # East abutment inspection awning bay
        [-4128, 76, 3492],  # KPP Guardhouse 1F interior center
        [-4127, 81, 3490],  # KPP Rooftop HMG gunner standing spot immediately behind grips
        [-4128, 81, 3494],  # KPP Rooftop observation deck under shelter
        [-4131, 76, 3485],  # Diesel generator kiosk wide service bay
        [-4131, 76, 3486],  # Diesel generator breaker access
        [-4106, 75, 3476],  # East roadside sandbag firing nest
    ],
}

POST_BLOCK = "framedblocks:framed_post"
PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:vine",
    "minecraft:cobweb",
}

LEGACY_PURGE_BLOCKS = {
    "minecraft:gray_terracotta",
    "minecraft:coal_ore",
    "minecraft:red_mushroom_block",
    "minecraft:cobweb",
    "minecraft:oak_wall_sign",
    "minecraft:iron_door",
    "minecraft:sponge",
    "minecraft:emerald_block",
    "minecraft:oak_fence",
    "minecraft:nether_quartz_ore",
    "minecraft:redstone_block",
}


def road_center_x(z: int) -> float:
    """Smooth centerline of the 11 m wide Cordon highway from Z=3440 to Z=3516."""
    if z <= 3468:
        return -4117.0
    if z >= 3508:
        return -4106.5
    t = (z - 3468) / 40.0
    s = t * t * (3.0 - 2.0 * t)
    return -4117.0 + 10.5 * s


def road_span_x(z: int) -> tuple[int, int]:
    """Return inclusive (x_west, x_east) of the 11-block unobstructed paved carriageway."""
    cx = int(round(road_center_x(z)))
    return cx - 5, cx + 5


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


def put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    """Place a grounded FramedBlocks slender steel/concrete structural post with HD camo."""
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
        x, y, z, "gray_stained_glass_pane",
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


def put_open_iron_door(wb: StudioWorkbench, x: int, y_floor: int, z: int, facing: str, hinge: str = "left"):
    """Place an authentic Soviet rusted bunker door propped wide open for unobstructed player flow."""
    wb.set_block(
        x, y_floor, z, "iron_door",
        facing=facing, half="lower", hinge=hinge, open="true", powered="false",
    )
    wb.set_block(
        x, y_floor + 1, z, "iron_door",
        facing=facing, half="upper", hinge=hinge, open="true", powered="false",
    )


def _is_preserved_barn(x: int, y: int, z: int) -> bool:
    """Strictly preserve the East Barn wall & roof overhang at X=-4135..-4134, Z=3506..3516."""
    return x <= -4134 and z >= 3506 and y >= 76


def _is_preserved_tree(x: int, z: int) -> bool:
    """Strictly preserve the living tree at (-4097, 75..82, 3504) and its canopy."""
    return -4100 <= x <= -4094 and 3501 <= z <= 3507


def _allow_safe_area(wb: StudioWorkbench):
    """Allow controlled edits inside ALLOWED_BOUNDS while protecting barn, tree, and bridge overhead."""
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if _is_preserved_tree(x, z):
                continue
            for y in range(y0, y1 + 1):
                if _is_preserved_barn(x, y, z):
                    continue
                if 3457 <= z <= 3467 and y >= 85:
                    continue
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                if any(t in on for t in ("_leaves", "_log", "_wood")):
                    continue
                wb.allow_protected.add(p)


# =============================================================================
# PHASE 1: PURGE LEGACY STALWAR CLUTTER & GRADE UNOBSTRUCTED HIGHWAY + TURNOFF
# =============================================================================

def purge_legacy_and_grade_roads(wb: StudioWorkbench):
    # 1A. Purge ALL legacy Stalwar roadblocks, white cubes, mushroom canopy, cobwebs, signs,
    #     and the west-lane gravel mound under the bridge (never touching Y>=85 bridge deck/truss!).
    for x in range(-4135, -4091):
        for z in range(3440, 3517):
            if _is_preserved_tree(x, z):
                continue
            for y in range(74, 85):
                if _is_preserved_barn(x, y, z):
                    continue
                pos = (x, y, z)
                n = wb.name(pos)
                if n in LEGACY_PURGE_BLOCKS:
                    wb.set_block(x, y, z, "air")
                elif n in PLANTS and y >= 75:
                    # Clean cobwebs/weeds on highway & build pads
                    if -4134 <= x <= -4100 and 3442 <= z <= 3512:
                        wb.set_block(x, y, z, "air")

    # 1B. Clear the 3-block legacy gravel mound & stray blocks in the under-bridge span (X=-4125..-4109, Z=3455..3470)
    for x in range(-4125, -4108):
        for z in range(3455, 3471):
            for y in range(75, 84):
                if wb.name((x, y, z)) not in AIR:
                    wb.set_block(x, y, z, "air")

    # 1C. Build continuous >=11 m unobstructed paved highway from Z=3440 to Z=3516 (Y=74, air Y=75..81)
    for z in range(3440, 3517):
        rx0, rx1 = road_span_x(z)
        # Ensure clean 1-block gravel shoulders outside curbs (where not hitting bridge abutments or tree)
        sh_lo = max(-4125 if 3457 <= z <= 3467 else -4126, rx0 - 2)
        sh_hi = min(-4109 if 3457 <= z <= 3467 else -4099, rx1 + 2)
        for x in range(sh_lo, sh_hi + 1):
            if _is_preserved_tree(x, z):
                continue
            # Solid road foundation at Y=72..73
            for fy in (72, 73):
                if wb.name((x, fy, z)) in AIR:
                    wb.set_block(x, fy, z, "stone")

            # Clear full 6 m+ vehicle headroom over carriageway + shoulders (Y=75..80, never Y>=85)
            clear_top = 81 if (rx0 <= x <= rx1) else 79
            for cy in range(75, clear_top + 1):
                if not _is_preserved_barn(x, cy, z) and wb.name((x, cy, z)) not in AIR:
                    wb.set_block(x, cy, z, "air")

            # Coherent Soviet PAG-14 concrete road plates + continuous dual tire tracks (ZERO checkerboard!)
            # Gently feather North (Z=3440..3442) & South (Z=3514..3516) seams into live road texture!
            edge_seam = (z <= 3442) or (z >= 3514)
            wave = math.sin(x * 0.18 + z * 0.10) + 0.35 * math.cos(z * 0.14 - x * 0.12)
            h = det_hash(x, 74, z, 17)
            if rx0 <= x <= rx1:
                rel = x - rx0  # 0..10
                if edge_seam and (rel in (0, 10) or h < 0.32):
                    wb.set_block(x, 74, z, "cobblestone" if rel not in (2, 3, 7, 8) else "clay")
                elif rel in (0, 10):
                    wb.set_block(x, 74, z, "chiseled_stone_bricks" if (z % 4 != 0) else "stone_bricks")
                elif rel in (2, 3, 7, 8):
                    # Continuous worn dual vehicle wheel tracks (smooth clay + subtle netherrack wear)
                    wb.set_block(x, 74, z, "clay" if (wave > -0.65 or h < 0.78) else "netherrack")
                else:
                    # Coherent precast concrete highway slabs (large continuous zones, zero checkerboard)
                    wb.set_block(x, 74, z, "smooth_stone" if wave > -0.35 else "stone")
            else:
                # Road verge / gravel drainage shoulder
                dist = (rx0 - x) if x < rx0 else (x - rx1)
                if dist == 1:
                    wb.set_block(x, 74, z, "gravel" if wave > -0.35 else "coarse_dirt")
                else:
                    if wb.name((x, 75, z)) in AIR:
                        wb.set_block(x, 74, z, "coarse_dirt" if wave > 0.1 else "grass_block")

    # 1D. Subtle recessed rainwater gutter strip across highway at North & South bridge mouths (Z=3457, Z=3467)
    for gz in (3457, 3467):
        rx0, rx1 = road_span_x(gz)
        for x in range(rx0 + 1, rx1):
            wb.set_block(x, 74, gz, "andesite" if x % 2 == 0 else "clay")

    # 1E. Coherent poured-concrete KPP forecourt apron between Guardhouse (X=-4124) & Highway (X=-4118..-4114)
    #     across Z=3484..3498 at Y=74 (ZERO checkerboard!)
    for z in range(3484, 3499):
        rx0, _ = road_span_x(z)
        for x in range(-4123, rx0):
            for fy in (72, 73):
                if wb.name((x, fy, z)) in AIR:
                    wb.set_block(x, fy, z, "stone")
            for cy in range(75, 80):
                if wb.name((x, cy, z)) not in AIR:
                    wb.set_block(x, cy, z, "air")
            if -4123 <= x <= -4119 and 3487 <= z <= 3498:
                # Crisp cohesive concrete inspection pad right outside Guardhouse steps & boom gate
                if x == -4119 or z == 3487:
                    wb.set_block(x, 74, z, "chiseled_stone_bricks")
                else:
                    wb.set_block(x, 74, z, "smooth_stone" if (x + z) % 5 != 0 else "stone")
            else:
                wb.set_block(x, 74, z, "gravel" if x >= -4118 else "coarse_dirt")

    # 1F. SHARED SEAM WITH BUILDER 06B: 6 m wide Grain Elevator Turnoff Stub!
    #     Branches WEST from main highway through Z=3499..3504 straight to X=-4135 at Y=75!
    #     Cohesive gravel roadbed + continuous parallel wheel ruts (Z=3500 & Z=3503) + crisp curbs!
    for z in range(3499, 3505):
        rx0, _ = road_span_x(z)
        rel_z = z - 3499  # 0..5
        # Level Y=74 flare connecting into highway
        for x in range(-4123, rx0):
            for fy in (72, 73):
                if wb.name((x, fy, z)) in AIR:
                    wb.set_block(x, fy, z, "stone")
            for cy in range(75, 81):
                wb.set_block(x, cy, z, "air")
            if rel_z in (0, 5):
                wb.set_block(x, 74, z, "stone_bricks")
            elif rel_z in (1, 4):
                wb.set_block(x, 74, z, "clay")
            else:
                wb.set_block(x, 74, z, "gravel")

        # Seamless 2-block single-layer FramedBlocks ramp at X=-4125..-4124 (Y=74 -> Y=75!)
        for x, d_w, d_e in ((-4124, 8, 1), (-4125, 16, 8)):
            wb.set_block(x, 73, z, "stone")
            wb.set_block(x, 74, z, "stone")
            for cy in range(76, 81):
                wb.set_block(x, cy, z, "air")
            camo = "stone_bricks" if rel_z in (0, 5) else ("clay" if rel_z in (1, 4) else "gravel")
            wb.put_collapsible((x, 75, z), camo, "up", up_ew(d_w, d_e))

        # Level Y=75 roadbed across X=-4135..-4126 (matches Builder 06B seam at X=-4135!)
        for x in range(-4135, -4125):
            wb.set_block(x, 73, z, "stone")
            wb.set_block(x, 74, z, "stone")
            for cy in range(76, 81):
                wb.set_block(x, cy, z, "air")
            if rel_z in (0, 5):
                wb.set_block(x, 75, z, "stone_bricks" if x % 4 != 0 else "chiseled_stone_bricks")
            elif rel_z in (1, 4):
                wb.set_block(x, 75, z, "clay")
            else:
                wb.set_block(x, 75, z, "gravel")

    # 1G. Single-layer grass/gravel slope at Z=3505 (X=-4135..-4124) protecting East Barn plinth (Z=3506, Y=76)
    #     and clean slope along X=-4125..-4124, Z=3506..3510 from East Barn yard (Y=76) down to highway shoulder (Y=74)
    for x in range(-4135, -4125):
        wb.set_block(x, 74, 3505, "dirt")
        wb.set_block(x, 75, 3505, "dirt")
        wb.set_block(x, 77, 3505, "air")
        wb.put_collapsible((x, 76, 3505), "grass_block", "up", up_ns(1, 16))
    wb.set_block(-4125, 74, 3505, "dirt")
    wb.set_block(-4125, 75, 3505, "dirt")
    wb.put_collapsible((-4125, 76, 3505), "grass_block", "up", (1, 16, 10, 1))
    wb.set_block(-4124, 74, 3505, "dirt")
    wb.set_block(-4124, 76, 3505, "air")
    wb.put_collapsible((-4124, 75, 3505), "grass_block", "up", (8, 16, 4, 1))

    # Clean single-layer slope along East flank of plateau (Z=3506..3510, X=-4124..-4123)
    for z in range(3506, 3511):
        wb.set_block(-4125, 74, z, "dirt")
        wb.set_block(-4125, 75, z, "dirt")
        wb.set_block(-4125, 77, z, "air")
        wb.put_collapsible((-4125, 76, z), "grass_block", "up", up_ew(16, 4))
        wb.set_block(-4124, 74, z, "dirt")
        wb.set_block(-4124, 76, z, "air")
        wb.put_collapsible((-4124, 75, z), "grass_block", "up", up_ew(16, 2))
        wb.set_block(-4123, 75, z, "air")
        wb.set_block(-4123, 74, z, "grass_block")


# =============================================================================
# PHASE 2: MONUMENTAL SOVIET CONCRETE BRIDGE ABUTMENTS, EAST AWNING & GANTRY
# =============================================================================

def dress_bridge_abutments_and_gantry(wb: StudioWorkbench):
    # 2A. Dress West Abutment face (X=-4126) & East Abutment face (X=-4108), Z=3458..3466, Y=74..84
    #     (NEVER touch Y>=85 bridge deck bearings or steel trusses!)
    pilaster_zs = {3458, 3462, 3466}
    for ax, is_west in ((-4126, True), (-4108, False)):
        for z in range(3458, 3467):
            is_pil = z in pilaster_zs
            is_corner = z in (3458, 3466)
            for y in range(74, 85):
                if y in (74, 75):
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y == 76 and is_corner:
                    # Iconic Soviet highway clearance hazard stripe at abutment corners
                    mat = "emerald_ore"
                elif y == 84:
                    # Heavy concrete bridge-seat cap
                    mat = "stone_bricks"
                elif y == 83:
                    mat = "chiseled_stone_bricks" if is_pil else "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                else:
                    h = det_hash(ax, y, z, 41)
                    if y == 76 and h < 0.45:
                        mat = "clay"
                    elif h < 0.18:
                        mat = "cracked_stone_bricks"
                    elif h < 0.48:
                        mat = "smooth_stone"
                    else:
                        mat = "stone_bricks"
                wb.set_block(ax, y, z, mat)

            # Exposed concrete corbel cornice under bridge seat at Y=84 (1 block inward from abutment face!)
            inward_x = ax + 1 if is_west else ax - 1
            if is_west:
                wb.put_collapsible((inward_x, 84, z), "stone_bricks", "down", down_ew(16, 6 if is_pil else 3))
            else:
                wb.put_collapsible((inward_x, 84, z), "stone_bricks", "down", down_ew(6 if is_pil else 3, 16))

        # Dress visible N/S wing corners of each abutment (Z=3458 & Z=3466, 2 blocks deep into embankment)
        wing_xs = (-4128, -4127) if is_west else (-4107, -4106)
        for wx in wing_xs:
            for wz in (3458, 3466):
                for y in range(75, 85):
                    if wb.name((wx, y, wz)) not in AIR and wb.name((wx, y, wz)) not in ("minecraft:grass_block", "minecraft:dirt", "framedblocks:framed_collapsible_block"):
                        wb.set_block(wx, y, wz, "magenta_wool" if y <= 75 else ("stone_bricks" if y >= 83 else "gray_wool" if wx in (-4127, -4107) else "smooth_stone"))

    # 2B. West Abutment Concrete Wheel-Guard Curb (X=-4125, Z=3458..3466, flush against X=-4126,
    #     keeping X=-4124..-4123 verge + X=-4122..-4112 11 m carriageway completely clear!)
    for z in range(3458, 3467):
        wb.set_block(-4125, 74, z, "stone_bricks")
        wb.set_block(-4124, 74, z, "smooth_stone")
        wb.set_block(-4123, 74, z, "gravel")
        if z in (3458, 3466):
            wb.set_block(-4125, 75, z, "emerald_ore")
            wb.put_collapsible((-4125, 76, z), "stone_bricks", "up", up_ew(10, 3))
        else:
            wb.put_collapsible((-4125, 75, z), "stone_bricks", "up", up_ew(14, 3))

    # 2C. East Abutment Slim Inspection & Searchlight Awning (X=-4111..-4109, Z=3458..3466)
    #     Strictly outside the 11 m carriageway (X=-4122..-4112)!
    for x in range(-4111, -4108):
        for z in range(3458, 3467):
            wb.set_block(x, 73, z, "stone")
            wb.set_block(x, 74, z, "smooth_stone" if x >= -4110 else "chiseled_stone_bricks")

    # Heavy concrete wheel-bumpers flanking the inspection bay at X=-4111 (Z=3458..3459 and Z=3465..3466)
    for bz in (3458, 3459, 3465, 3466):
        is_end = bz in (3458, 3466)
        wb.set_block(-4111, 75, bz, "emerald_ore" if not is_end else "stone_bricks")
        if is_end:
            wb.put_collapsible((-4111, 75, bz), "stone_bricks", "up", up_ns(3, 14) if bz == 3458 else up_ns(14, 3))
    # Two slender grounded steel awning stanchions on the Y=75 pedestals at (-4111, 76..78, 3459 & 3465)
    for pz in (3459, 3465):
        for py in range(76, 79):
            put_post(wb, (-4111, py, pz), "redstone_ore", axis="y")

    # Solid awning ceiling deck at Y=79 (chamfered drip fascia at X=-4111!)
    # + continuous mono-pitch corrugated steel roof cap at Y=80 draining West toward road gutter
    for z in range(3459, 3466):
        wb.set_block(-4109, 79, z, "stone_bricks")
        wb.set_block(-4110, 79, z, "stone_bricks")
        if z in (3459, 3465):
            wb.set_block(-4111, 79, z, "cyan_terracotta")
        else:
            wb.put_collapsible((-4111, 79, z), "cyan_terracotta", "down", down_ew(9, 16))
        wb.put_collapsible((-4109, 80, z), "nether_bricks", "up", up_ew(9, 13))
        wb.put_collapsible((-4110, 80, z), "nether_bricks", "up", up_ew(5, 9))
        wb.put_collapsible((-4111, 80, z), "cyan_terracotta" if z in (3459, 3465) else "nether_bricks", "up", up_ew(2, 5))

    # Overhead awning fluorescent fixture at (-4110, 78, 3462) mounted flush under solid Y=79 deck
    assert wb.place_prop("deng_1", (-4110, 78, 3462), "east", role="Светильник навеса досмотра", group="Навес у опоры", allow_floating=True)

    # 2D. High-Clearance Overhead Steel Checkpoint Gantry spanning Highway at Z=3466, Y=82..83!
    #     Leaves Y=75..80 = 6 FULL METERS unobstructed vehicle clearance across X=-4122..-4112!
    gz = 3466
    # End concrete haunches anchored directly into West (-4126) & East (-4108) abutments at Y=82
    wb.put_collapsible((-4125, 82, gz), "stone_bricks", "down", down_ew(16, 10))
    wb.put_collapsible((-4109, 82, gz), "stone_bricks", "down", down_ew(10, 16))
    # Lower steel chord & center solid floodlight/signage box (Y=82)
    for x in range(-4124, -4109):
        if -4120 <= x <= -4114:
            # Solid central steel gantry sign/light housing carrying 2 downward deng_1 floodlights
            wb.set_block(x, 82, gz, "emerald_ore" if x in (-4120, -4114) else "cyan_terracotta")
        else:
            wb.put_collapsible((x, 82, gz), "redstone_ore", "down", (8, 8, 8, 8))
    # Upper steel web truss chord at Y=83 spanning X=-4125..-4109
    for x in range(-4125, -4108):
        if x in (-4125, -4121, -4117, -4113, -4109):
            wb.put_collapsible((x, 83, gz), "nether_bricks", "up", (10, 10, 10, 10))
        else:
            put_bars(wb, x, 83, gz, e=True, w=True)
    # Two overhead highway floodlights mounted flush under solid Y=82 gantry housing at Y=81 (6 m clear below!)
    assert wb.place_prop("deng_1", (-4119, 81, gz), "north", role="Прожектор КПП (западная полоса)", group="Портал КПП", allow_floating=True)
    assert wb.place_prop("deng_1", (-4115, 81, gz), "north", role="Прожектор КПП (восточная полоса)", group="Портал КПП", allow_floating=True)

    # 2E. Continuous raidpack:bunker_cable power network from East Awning breaker (-4109, 75, 3465)
    #     with ZERO roof holes (Z=3459..3465 awning roof stays 100% intact & watertight!):
    #     1) Exterior vertical riser strictly OUTSIDE awning at south end Z=3466 (-4109, 77..81, 3466)
    #        mounted on solid East Abutment (X=-4108) -> gantry underside ceiling trunk (-4110..-4125, 81, 3466)
    #     2) Interior awning ceiling branch (-4109, 77..78, 3465 -> -4109, 78, 3464..3462) directly into
    #        deng_1 @ (-4110, 78, 3462)!
    #     Every single cable cell is 6-connected, solid-backed, and has ZERO 1-2 block stubs!
    wb.set_block(-4109, 77, 3465, "raidpack:bunker_cable", axis="z", mount="wall_east")
    wb.set_block(-4109, 78, 3465, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.route_bunker_cable((-4109, 78, 3464), (-4109, 78, 3462), mount="ceiling")
    for y in range(77, 82):
        wb.set_block(-4109, y, gz, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.route_bunker_cable((-4110, 81, gz), (-4114, 81, gz), mount="ceiling")
    wb.route_bunker_cable((-4116, 81, gz), (-4118, 81, gz), mount="ceiling")
    wb.route_bunker_cable((-4120, 81, gz), (-4125, 81, gz), mount="ceiling")


# =============================================================================
# PHASE 3: SVALKA SOUTH-KPP-GRADE GUARDHOUSE, ROOFTOP WATCH POST & GENERATOR
#          (OFF THE ROAD on West Fork Plateau X=-4134..-4122, Z=3483..3498!)
# =============================================================================

def build_guardhouse_rooftop_and_generator(wb: StudioWorkbench):
    # Main 1F concrete/brick blockhouse: X=-4132..-4124 (9 wide), Z=3488..3497 (10 deep)
    # Interior: X=-4131..-4125 (7 wide) x Z=3489..3496 (8 deep), floor Y=75 (walking Y=76), ceiling Y=80 (height 4 m!)
    gx0, gx1 = -4132, -4124
    gz0, gz1 = 3488, 3497

    # 3A. Clear & solidify grounded concrete foundation pad across plateau (X=-4135..-4122, Z=3483..3498)
    for x in range(-4135, -4122):
        for z in range(3483, 3499):
            # Preserve rising embankment at NW corner outside generator kiosk
            if z <= 3484 and x >= -4129:
                continue
            for fy in range(72, 75):
                if wb.name((x, fy, z)) in AIR:
                    wb.set_block(x, fy, z, "stone")
            for cy in range(76, 92):
                if wb.name((x, cy, z)) not in AIR:
                    wb.set_block(x, cy, z, "air")

    # Level Y=75 concrete/gravel pad under Guardhouse, West Staircase, South Apron & Generator Kiosk
    for x in range(-4135, -4123):
        for z in range(3488, 3499):
            wb.set_block(x, 75, z, "stone_bricks" if (gx0 <= x <= gx1 and gz0 <= z <= gz1) else "smooth_stone")
    # Generator kiosk concrete pad (X=-4134..-4130, Z=3483..3487, Y=75)
    for x in range(-4134, -4129):
        for z in range(3483, 3488):
            wb.set_block(x, 75, z, "smooth_stone")
    # Wide level North concrete service apron (X=-4129..-4125, Z=3485..3487, Y=75) with crisp curb at Z=3485
    # and clean single-layer grass slope along Z=3484 (X=-4129..-4124) & X=-4124 (Z=3485..3487) — ZERO raw dirt ledge!
    for x in range(-4129, -4124):
        for z in range(3485, 3488):
            wb.set_block(x, 75, z, "chiseled_stone_bricks" if z == 3485 else "smooth_stone")
    for x in range(-4129, -4124):
        wb.set_block(x, 74, 3484, "dirt")
        wb.set_block(x, 76, 3484, "air")
        if x <= -4127:
            # Already Y=75 grass at Z=3483 -> smooth flat lawn right up to concrete service curb!
            wb.set_block(x, 75, 3484, "grass_block")
        else:
            # Gentle single-layer slope from Y=75 walkway (Z=3485) down to live Y=74 terrain (Z=3483)
            wb.put_collapsible((x, 75, 3484), "grass_block", "up", up_ns(2, 16))
    # Smooth single-layer east terrace edge from Y=75 north apron down to Y=74 highway verge (X=-4124, Z=3485..3487)
    for z in range(3485, 3488):
        wb.set_block(-4124, 74, z, "dirt")
        wb.set_block(-4124, 76, z, "air")
        wb.put_collapsible((-4124, 75, z), "grass_block", "up", up_ew(16, 2))
        wb.set_block(-4123, 75, z, "air")
        wb.set_block(-4123, 74, z, "grass_block" if z <= 3486 else "chiseled_stone_bricks")
    # Corner blend at (-4124, 75, 3484)
    wb.set_block(-4124, 74, 3484, "dirt")
    wb.set_block(-4124, 76, 3484, "air")
    wb.put_collapsible((-4124, 75, 3484), "grass_block", "up", (2, 12, 2, 1))

    # 3B. East Concrete Entry Landing & Wide Stairs down to Highway Apron (Y=75 -> Y=74)
    #     Doorway is at X=-4124, Z=3491..3492! Landing spans X=-4123, Z=3490..3493 (Y=75).
    #     Wide stairs step smoothly down at X=-4122, Z=3490..3493 (Y=75 bottom stairs facing west).
    for z in range(3488, 3499):
        wb.set_block(-4123, 74, z, "stone_bricks")
        if 3490 <= z <= 3493:
            wb.set_block(-4123, 75, z, "smooth_stone")
            wb.set_block(-4122, 74, z, "stone_bricks")
            wb.set_block(-4122, 75, z, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
        else:
            # Single-layer concrete/grass transition along non-stair east terrace edge (X=-4123)
            wb.put_collapsible((-4123, 75, z), "stone_bricks" if z in (3489, 3494) else "grass_block", "up", up_ew(16, 2))
            wb.set_block(-4122, 75, z, "air")

    # 3C. 1F Interior Soviet Octagonal Tile Floor (Y=75)
    for x in range(gx0 + 1, gx1):
        for z in range(gz0 + 1, gz1):
            h = det_hash(x, 75, z, 61)
            wb.set_block(x, 75, z, "purpur_block" if h < 0.68 else ("smooth_stone" if h < 0.90 else "purpur_pillar"))

    # 3D. 1F Exterior Masonry Walls + Precast Concrete Pilasters (Y=76..79)
    pil_xs = {gx0, -4128, gx1}
    pil_zs = {gz0, 3493, gz1}
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            on_ew = x in (gx0, gx1)
            on_ns = z in (gz0, gz1)
            if not (on_ew or on_ns):
                continue
            is_pil = (on_ew and z in pil_zs) or (on_ns and x in pil_xs)
            for y in range(76, 80):
                if y == 76:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif y == 79:
                    mat = "stone_bricks"
                elif is_pil:
                    mat = "gray_wool" if y == 78 else "stone_bricks"
                else:
                    h = det_hash(x, y, z, 71)
                    mat = "cracked_stone_bricks" if h < 0.14 else ("granite" if h < 0.24 else "bricks")
                wb.set_block(x, y, z, mat)

    # Built-in Soviet technical wall panels (flush inside 1F walls!)
    wb.set_block(gx1, 77, 3496, "orange_glazed_terracotta", facing="west")       # radio console by east desk
    wb.set_block(gx0, 77, 3496, "light_gray_glazed_terracotta", facing="east")   # electrical breaker panel
    wb.set_block(gx0, 79, 3491, "dropper", facing="east", triggered="false")     # high exhaust vent
    wb.set_block(-4126, 79, gz0, "dropper", facing="south", triggered="false")   # north wall vent

    # 45-degree battered concrete plinth skirts outside non-doorway, non-stair facades (Y=76)
    for x in range(gx0, gx1 + 1):
        if x not in (-4130, -4129, -4124):
            wb.put_collapsible((x, 76, gz1 + 1), "stone_bricks", "up", up_ns(12, 2))
        if x >= -4129:
            wb.put_collapsible((x, 76, gz0 - 1), "stone_bricks", "up", up_ns(2, 12))

    # 3E. Two 2x3 m Full-Thickness Doorway Portals (Y=76..78) with Open Rusted Soviet Bunker Doors!
    #     1) East Road-Inspection Portal (X=-4124, Z=3491..3492)
    wb.fill(gx1, gx1, 76, 78, 3491, 3492, "air")
    wb.set_block(gx1, 75, 3491, "chiseled_stone_bricks")
    wb.set_block(gx1, 75, 3492, "chiseled_stone_bricks")
    wb.put_collapsible((gx1, 78, 3491), "stone_bricks", "down", down_ns(12, 2))
    wb.put_collapsible((gx1, 78, 3492), "stone_bricks", "down", down_ns(2, 12))
    wb.set_block(gx1, 79, 3491, "redstone_ore")
    wb.set_block(gx1, 79, 3492, "redstone_ore")
    put_open_iron_door(wb, gx1, 76, 3491, facing="east", hinge="left")

    #     2) South Turnoff Portal (Z=3497, X=-4130..-4129) — hinged LEFT cleanly to solid jamb X=-4128!
    wb.fill(-4130, -4129, 76, 78, gz1, gz1, "air")
    wb.set_block(-4130, 75, gz1, "chiseled_stone_bricks")
    wb.set_block(-4129, 75, gz1, "chiseled_stone_bricks")
    wb.put_collapsible((-4130, 78, gz1), "stone_bricks", "down", down_ew(12, 2))
    wb.put_collapsible((-4129, 78, gz1), "stone_bricks", "down", down_ew(2, 12))
    wb.set_block(-4130, 79, gz1, "redstone_ore")
    wb.set_block(-4129, 79, gz1, "redstone_ore")
    put_open_iron_door(wb, -4129, 76, gz1, facing="south", hinge="left")

    # 3F. Recessed Armored Glazed Observation Windows (Y=77..78, solid concrete sill Y=76, steel lintel Y=79)
    #     1) North Bridge-Watch Panoramic Window (Z=3488, X=-4130..-4126, staring straight at Rail Bridge!)
    for x in (-4129, -4127, -4126):
        wb.set_block(x, 76, gz0, "stone_bricks")
        put_glass(wb, x, 77, gz0, "x")
        put_glass(wb, x, 78, gz0, "x")
        wb.set_block(x, 79, gz0, "redstone_ore")
    #     2) East Highway-Control Pass Window (X=-4124, Z=3494..3496, beside duty desk!)
    for z in (3494, 3495, 3496):
        wb.set_block(gx1, 76, z, "stone_bricks")
        put_glass(wb, gx1, 77, z, "z")
        put_glass(wb, gx1, 78, z, "z")
        wb.set_block(gx1, 79, z, "redstone_ore")
    #     3) South Turnoff-Watch Window (Z=3497, X=-4127..-4126)
    for x in (-4127, -4126):
        wb.set_block(x, 76, gz1, "stone_bricks")
        put_glass(wb, x, 77, gz1, "x")
        put_glass(wb, x, 78, gz1, "x")
        wb.set_block(x, 79, gz1, "redstone_ore")

    # 3G. Solid Poured-Concrete Roof Deck (Y=80 — authentic weathered concrete both on rooftop deck
    #     AND 1F bunker ceiling!) + Sculpted Brutalist Cantilevered Overhang Canopy!
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            in_int = gx0 < x < gx1 and gz0 < z < gz1
            if not in_int:
                wb.set_block(x, 80, z, "stone_bricks")
            else:
                h = det_hash(x, 80, z, 83)
                wb.set_block(x, 80, z, "clay" if (x in (-4131, -4125) and h < 0.45) else ("smooth_stone" if h < 0.72 else "stone"))

    # Cantilevered Brutalist concrete roof canopy projecting 2 blocks EAST (X=-4123..-4122),
    # 1 block SOUTH (Z=3498), AND 1 block NORTH (Z=3487, shading the North Bridge-Watch window AND
    # providing solid Y=80 ceiling backing for the unbroken NE exterior bunker_cable turn!)
    for z in range(gz0 - 1, gz1 + 2):
        is_rib = z in (3493, 3497)
        # Solid inner overhang deck at X=-4123, Y=80 (supports exterior deng_1 & continuous NE cable turn!)
        wb.set_block(-4123, 80, z, "stone_bricks")
        # Beveled cantilever outer edge at X=-4122, Y=80
        wb.put_collapsible((-4122, 80, z), "stone_bricks", "down", down_ew(16, 4))
        if is_rib and z <= gz1:
            wb.put_collapsible((-4123, 79, z), "stone_bricks", "down", down_ew(16, 2))
    for x in range(gx0, gx1 + 1):
        is_rib = x in (gx0, -4130, -4128, -4126, gx1)
        wb.put_collapsible((x, 80, gz1 + 1), "stone_bricks", "down", down_ns(16, 5 if is_rib else 3))
        # Solid North overhang soffit at Z=3487 (X=-4130..-4124) carrying unbroken NE cable trunk cleanly!
        if x >= -4130:
            wb.set_block(x, 80, gz0 - 1, "stone_bricks")
    # Subtle continuous cantilevered roof fascia cap around outer edge (Y=81)
    for z in range(gz0 - 1, gz1 + 2):
        wb.put_collapsible((-4122, 81, z), "stone_bricks", "up", up_ew(6, 2))
        wb.put_collapsible((-4123, 81, z), "gray_wool" if z % 2 == 0 else "stone_bricks", "up", up_ew(10, 6))
    for x in range(gx0, gx1 + 1):
        wb.put_collapsible((x, 81, gz1 + 1), "stone_bricks", "up", up_ns(8, 2))
        if x >= -4130:
            wb.put_collapsible((x, 81, gz0 - 1), "stone_bricks", "up", up_ns(2, 8))

    # Exterior entry canopy lamp under solid (-4123, 80, 3492) deck!
    assert wb.place_prop("deng_1", (-4123, 79, 3492), "east", role="Светильник крыльца КПП", group="КПП моста", allow_floating=True)

    # 3H. Walkable 2-Block-Wide Exterior Concrete Staircase on West Facade (X=-4134..-4133)
    #     Climbs South -> North from South Apron (Z=3497, Y=76) up 5 steps (Z=3496..3492, Y=76..80)
    #     to a 2x2 solid rooftop landing (X=-4134..-4133, Z=3490..3491, Y=80 / walking Y=81)
    #     turning East through a 2-block-wide open rooftop entrance (X=-4132, Z=3490..3491)!
    for step in range(5):
        sz = 3496 - step  # 3496, 3495, 3494, 3493, 3492
        sy = 76 + step    # 76, 77, 78, 79, 80
        for sx in (-4134, -4133):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            # Solid grounded concrete stair stringer underneath every step
            for fy in range(75, sy):
                wb.set_block(sx, fy, sz, "stone_bricks" if fy == sy - 1 else "smooth_stone")
    # Solid 2x2 top landing pier (X=-4134..-4133, Z=3490..3491, Y=75..80)
    for sx in (-4134, -4133):
        for sz in (3490, 3491):
            for fy in range(75, 81):
                wb.set_block(sx, fy, sz, "stone_bricks" if fy in (75, 80) else "gray_wool")
    # Monolithic 45-deg sloped concrete stair balustrade strictly OUTSIDE stair width along X=-4135!
    for step in range(5):
        sz = 3496 - step
        sy = 76 + step
        for fy in range(75, sy + 1):
            wb.set_block(-4135, fy, sz, "stone_bricks" if fy == sy else "smooth_stone")
        wb.put_collapsible((-4135, sy + 1, sz), "stone_bricks", "up", up_ns(16, 4))
    # Flat top landing steel safety rail along West (X=-4135) & North (Z=3489) preventing drops!
    for sz in (3490, 3491):
        for fy in range(75, 81):
            wb.set_block(-4135, fy, sz, "stone_bricks")
        put_bars(wb, -4135, 81, sz, n=(sz == 3491), s=(sz == 3490))
        put_bars(wb, -4135, 82, sz, n=(sz == 3491), s=(sz == 3490))
    for sx in (-4134, -4133):
        for fy in range(75, 81):
            wb.set_block(sx, fy, 3489, "stone_bricks")
        put_bars(wb, sx, 81, 3489, e=(sx == -4134), w=(sx == -4133))
        put_bars(wb, sx, 82, 3489, e=(sx == -4134), w=(sx == -4133))

    # 3I. Sandbagged Rooftop Observation & Heavy-MG Post (X=-4132..-4124, Z=3488..3497, walking Y=81)
    #     1.5 m chest-high armored concrete parapet (Y=81 solid + Y=82 beveled 8/16 sill) wrapping
    #     entire perimeter (leaving 2-block entry open at X=-4132, Z=3490..3491 AND open HMG embrasure
    #     at (-4127, 82, 3488) so the Heavy MG mounts flush over the north parapet with full gunner space
    #     immediately behind at (-4127, 81, 3490)!).
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            on_ew = x in (gx0, gx1)
            on_ns = z in (gz0, gz1)
            if not (on_ew or on_ns):
                continue
            if x == gx0 and z in (3490, 3491):
                continue  # 2-block-wide open entrance from west exterior stair landing!
            is_corner = on_ew and on_ns
            wb.set_block(x, 81, z, "magenta_wool" if is_corner else "stone_bricks")
            # Skip roof shelter stanchion corners (handled by framed_post at Y=82..83), West conduit pier (-4132, 3495),
            # AND North HMG embrasure (-4127, 3488) where sfz_m_2hmg mounts directly at Y=82!
            if (x, z) in ((gx0, 3493), (gx0, 3495), (gx0, gz1), (gx1, 3493), (gx1, gz1), (-4127, gz0)):
                continue
            if on_ew and not on_ns:
                wb.put_collapsible((x, 82, z), "stone_bricks", "up", up_ew(8, 5) if x == gx1 else up_ew(5, 8))
            elif on_ns and not on_ew:
                wb.put_collapsible((x, 82, z), "stone_bricks", "up", up_ns(5, 8) if z == gz0 else up_ns(8, 5))
            else:
                wb.put_collapsible((x, 82, z), "stone_bricks", "up", (8, 8, 8, 8))

    # Solid 1-block concrete Heavy-MG rear tripod plinth at (-4127, 81, 3489) ONLY (paired with
    # North parapet (-4127, 81, 3488) -> leaves (-4127, 81, 3490) 100% OPEN for gunner standing spot!).
    wb.set_block(-4127, 81, 3489, "magenta_wool")

    # Solid West central conduit pier at (-4132, 82..83, 3495) supporting roof awning AND grounding
    # the rooftop bunker_cable riser cleanly down into the KPP power trunk!
    wb.set_block(gx0, 82, 3495, "stone_bricks")
    wb.set_block(gx0, 83, 3495, "stone_bricks")

    # Sleek, razor-thin mono-pitch corrugated steel rooftop weather shelter (Y=84 ONLY, draining West!)
    # Grounded steel stanchions on top of Y=81 parapet corners at (-4132, 3493/3497) and (-4124, 3493/3497).
    for px in (gx0, gx1):
        for pz in (3493, gz1):
            for py in (82, 83):
                put_post(wb, (px, py, pz), "redstone_ore", axis="y")
    for z in range(3493, gz1 + 1):
        for x in range(gx0, gx1 + 1):
            if (x, z) == (gx0, gz1):
                continue  # Continuous vertical steel antenna mast passes cleanly through Y=84 (ZERO gap!)
            dx = x - gx0  # 0 (west low) .. 8 (east high)
            h_w = 4 + dx
            h_e = 5 + dx
            # 100% slope-matched thin corrugated steel panels (ZERO protruding full cubes; flat Y=84.0 underside
            # gives solid ceiling backing for deng_1 @ (-4128, 83, 3495) & ceiling bunker_cable!)
            mat = "cyan_terracotta" if z == 3494 else "nether_bricks"
            wb.put_collapsible((x, 84, z), mat, "up", up_ew(h_w, h_e))

    # Rooftop shelter fluorescent lamp mounted flush under solid Y=84.0 roof underside (-4128, 84, 3495)!
    assert wb.place_prop("deng_1", (-4128, 83, 3495), "north", role="Светильник вышки КПП", group="Наблюдательный пост", allow_floating=True)

    # Rooftop Galvanized Steel Communications Antenna Mast rising CONTINUOUSLY through Y=82..91
    # directly out of SW corner parapet (-4132, 81, 3497) — ZERO air gap under mast!
    put_post(wb, (gx0, 84, gz1), "redstone_ore", axis="y")
    for ay in range(85, 92):
        put_post(wb, (gx0, ay, gz1), "cyan_terracotta" if ay < 90 else "iron_block", axis="y")
    for dx, dz, n, s, e, w in (
        (-1, 0, False, False, True, False),
        (1, 0, False, False, False, True),
        (0, -1, False, True, False, False),
        (0, 1, True, False, False, False),
    ):
        put_bars(wb, gx0 + dx, 88, gz1 + dz, n=n, s=s, e=e, w=w)
    put_bars(wb, gx0 - 1, 90, gz1, e=True)
    put_bars(wb, gx0 + 1, 90, gz1, w=True)

    # 3J. Sheltered Exterior Diesel Generator & Breaker Kiosk (X=-4134..-4130, Z=3483..3487, pad Y=75)
    #     Weathered red-brick blast/retaining wall with concrete corner pilasters; ZERO blocking mid-entry post!
    #     (East edge of rain hood spans cleanly from NE concrete pilaster (-4130, 76..79, 3483) to Guardhouse wall Z=3488,
    #     opening a full 3-block-wide unobstructed entry Z=3485..3487!)
    for x in range(-4134, -4129):
        for y in range(76, 80):
            is_corner = x in (-4134, -4130)
            wb.set_block(x, y, 3483, "magenta_wool" if (y == 76 and is_corner) else ("stone_bricks" if is_corner else ("andesite" if y == 76 else ("cracked_stone_bricks" if x == -4132 else "bricks"))))
    for z in range(3484, 3488):
        for y in range(76, 80):
            wb.set_block(-4134, y, z, "andesite" if y == 76 else "bricks")
    # Mono-pitch corrugated steel rain hood over generator (Y=80, Z=3483..3487, anchored between Z=3483 & Z=3488!)
    for z in range(3483, 3488):
        for dx, x in enumerate(range(-4134, -4129)):
            if z == 3487 and x == -4130:
                continue  # Meets Guardhouse North overhang deck cleanly at (-4130, 80, 3487)!
            wb.put_collapsible((x, 80, z), "cyan_terracotta" if z == 3485 else "nether_bricks", "up", up_ew(14 - dx * 2, 12 - dx * 2))

    # 3K. 1F Interior Ceiling Fluorescent Fixtures & 100% Continuous Zero-Stub raidpack:bunker_cable Wiring!
    assert wb.place_prop("deng_1", (-4128, 79, 3491), "north", role="Освещение КПП (север)", group="Интерьер КПП", allow_floating=True)
    assert wb.place_prop("deng_1", (-4128, 79, 3494), "north", role="Освещение КПП (юг)", group="Интерьер КПП", allow_floating=True)

    # Cable Run 1 (Exterior Generator Breaker (-4131, 76, 3487) -> Unbroken NE Overhang Soffit -> East Entry Canopy Lamp!):
    #   6-connected unbroken path: (-4130, 77..78, 3487) wall_south riser -> (-4130..-4123, 79, 3487) ceiling under solid Y=80
    #   North overhang -> 90-deg turn (-4123, 79, 3488..3491) ceiling under solid Y=80 East overhang -> deng_1 @ (-4123, 79, 3492)!
    wb.route_bunker_cable((-4130, 77, 3487), (-4130, 78, 3487), mount="wall_south", require_min_len=2)
    wb.route_bunker_cable((-4130, 79, 3487), (-4123, 79, 3487), mount="ceiling")
    wb.route_bunker_cable((-4123, 79, 3488), (-4123, 79, 3491), mount="ceiling")

    # Cable Run 2 (1F Guardhouse Interior Breaker Panel (-4132, 77, 3496) -> Ceiling Trunk -> BOTH 1F deng_1 Lamps!):
    #   Vertical riser (-4131, 77..79, 3496) -> ceiling trunk (-4131, 79, 3495..3494) -> South lamp (-4131..-4129, 79, 3494)
    #   -> branch north (-4130, 79, 3493..3491) -> continuously through (-4129, 79, 3491) right into North lamp (-4128, 79, 3491)!
    wb.route_bunker_cable((-4131, 77, 3496), (-4131, 79, 3496), mount="wall_west")
    wb.route_bunker_cable((-4131, 79, 3494), (-4131, 79, 3495), mount="ceiling", require_min_len=2)
    wb.route_bunker_cable((-4131, 79, 3494), (-4129, 79, 3494), mount="ceiling")
    wb.route_bunker_cable((-4130, 79, 3491), (-4130, 79, 3494), mount="ceiling")
    wb.set_block(-4129, 79, 3491, "raidpack:bunker_cable", axis="x", mount="ceiling")

    # Cable Run 3 (Rooftop Power Riser from KPP deck (-4131, 81..83, 3495) up solid West pier X=-4132 -> Rooftop deng_1!):
    #   100% grounded into roof slab directly above 1F electrical trunk -> climbs solid pier -> turns ceiling to lamp (-4128, 83, 3495)!
    wb.route_bunker_cable((-4131, 81, 3495), (-4131, 83, 3495), mount="wall_west")
    wb.route_bunker_cable((-4130, 83, 3495), (-4129, 83, 3495), mount="ceiling", require_min_len=2)


# =============================================================================
# PHASE 4: ROADSIDE RAISED BOOM-GATE PEDESTAL & FLANKING SANDBAG PADS (OFF ROAD!)
# =============================================================================

def build_roadside_structures(wb: StudioWorkbench):
    # 4A. Slender Raised Counterweight Boom-Gate («Шлагбаум») strictly BEHIND West highway curb!
    #     At Z=3487, highway carriageway is X=-4117..-4107; pivot sits at X=-4121 (4 m off road!)
    #     with a crisp slender vertical-raised red-white steel pole (framed_post) standing cleanly
    #     straight up out of the pivot pedestal (ZERO chunky floating stair-wedges, 100% clear road!).
    wb.set_block(-4121, 74, 3487, "stone_bricks")
    wb.set_block(-4122, 74, 3487, "stone_bricks")
    wb.set_block(-4121, 75, 3487, "emerald_ore")
    wb.set_block(-4121, 76, 3487, "redstone_ore")
    wb.put_collapsible((-4122, 75, 3487), "cyan_terracotta", "up", (10, 10, 10, 10))
    for by, bmat in ((77, "bricks"), (78, "white_concrete"), (79, "bricks"), (80, "white_concrete"), (81, "bricks")):
        put_post(wb, (-4121, by, 3487), bmat, axis="y")

    # 4B. Paved concrete pads strictly behind curbs for flanking sandbag positions (ZERO road intrusion!)
    #     1) East Roadside Sandbag Nest South of Bridge (X=-4108..-4104, Z=3474..3479, Y=74)
    for x in range(-4108, -4103):
        for z in range(3473, 3480):
            wb.set_block(x, 73, z, "stone")
            wb.set_block(x, 74, z, "smooth_stone" if -4107 <= x <= -4105 and 3475 <= z <= 3478 else "cobblestone")
            for cy in range(75, 80):
                if wb.name((x, cy, z)) not in AIR:
                    wb.set_block(x, cy, z, "air")
    # Blend east edge of firing pad cleanly into rising grass bank at X=-4103
    for z in range(3473, 3480):
        if wb.name((-4103, 75, z)) not in AIR:
            wb.set_block(-4103, 74, z, "dirt")
            wb.put_collapsible((-4103, 75, z), "grass_block", "up", up_ew(2, 16))

    #     2) North-West Verge Sandbag Nest North of Bridge (X=-4126..-4124, Z=3451..3455, Y=74)
    for x in range(-4126, -4123):
        for z in range(3451, 3456):
            wb.set_block(x, 73, z, "stone")
            wb.set_block(x, 74, z, "cobblestone" if x == -4124 else "gravel")
            for cy in range(75, 79):
                if wb.name((x, cy, z)) not in AIR:
                    wb.set_block(x, cy, z, "air")
    # Blend west edge of NW firing pad cleanly into embankment at X=-4127
    for z in range(3451, 3456):
        if wb.name((-4127, 75, z)) not in AIR:
            wb.set_block(-4127, 74, z, "dirt")
            wb.put_collapsible((-4127, 75, z), "grass_block", "up", up_ew(16, 2))

    #     3) South-East Approach Hazard Bollards strictly EAST of South Highway Curb (X=-4099, Z=3502 & 3505)
    for bz in (3502, 3505):
        if not _is_preserved_tree(-4099, bz):
            wb.set_block(-4099, 74, bz, "stone_bricks")
            wb.set_block(-4099, 75, bz, "emerald_ore")
            wb.put_collapsible((-4099, 76, bz), "stone_bricks", "up", (4, 4, 4, 4))


# =============================================================================
# PHASE 5: DECLARATIVE LAYOUTSOLVER INTERIORS, EXTERIOR HARDWARE & CLUTTER
#          (ASSERT EVERY CRITICAL PROP LANDS — ZERO SILENT DROPS!)
# =============================================================================

def dress_props(wb: StudioWorkbench):
    with wb.create_solver() as solver:
        # 1. Hard Spatial Reservations: 11 m Highway, 6 m Elevator Turnoff, KPP Doors, Stairs & Roof Entry!
        for z in range(3440, 3517):
            rx0, rx1 = road_span_x(z)
            solver.reserve_corridor(rx0, rx1, 75, z, z, height=6, label="highway_clear_lane")
        solver.reserve_corridor(-4135, -4115, 75, 3499, 3504, height=5, label="elevator_turnoff_road")
        solver.reserve_doorway((-4124, 76, 3491), "east", depth=2, half_width=1, label="kpp_east_door")
        solver.reserve_doorway((-4129, 76, 3497), "south", depth=2, half_width=1, label="kpp_south_door")
        solver.reserve_corridor(-4130, -4125, 76, 3491, 3493, height=3, label="kpp_1f_main_aisle")
        solver.reserve_corridor(-4130, -4128, 76, 3491, 3496, height=3, label="kpp_1f_south_aisle")
        solver.reserve_corridor(-4134, -4133, 76, 3490, 3497, height=7, label="kpp_west_exterior_stairs")
        solver.reserve_corridor(-4132, -4131, 81, 3490, 3491, height=3, label="kpp_roof_entry")

        dropped: list[str] = []

        def must_place(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                dropped.append(
                    f"{pid}@{pos} (front={front}, role={role}): {solver.rejected[-1] if solver.rejected else 'none'}"
                )
            return item

        # === A. 1F KPP GUARDHOUSE INTERIOR (X=-4131..-4125, Z=3489..3496, floor Y=76) ===
        # Full 3-block pass-control & radio desk centered along East observation window (X=-4125, Z=3494..3496)
        must_place("sfz_zmzhuozi", (-4125, 76, 3495), "west", "Стол дежурного по КПП", "Пост дежурного КПП", require_front_clear=False)
        must_place("sfz_dengzi", (-4126, 76, 3495), "east", "Стул дежурного", "Пост дежурного КПП", require_front_clear=False)
        must_place("sfz_laoshishouyinji", (-4125, 77, 3494), "west", "Полевая рация КПП", "Пост дежурного КПП", allow_tabletop=True, require_front_clear=False)
        must_place("bi_ji_ben", (-4125, 77, 3495), "west", "Терминал учёта пропусков", "Пост дежурного КПП", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_taidengai", (-4125, 77, 3496), "west", "Настольная лампа дежурного", "Пост дежурного КПП", allow_tabletop=True, require_front_clear=False)

        # Weapons rack, weapon locker & ready ammo crate along North wall (Z=3489)
        must_place("sfz_qiangjiazi", (-4130, 76, 3489), "south", "Пирамида с оружием КПП", "Оружейная зона КПП")
        must_place("sfz_qiangguizi", (-4127, 76, 3489), "south", "Оружейный шкаф дежурной смены", "Оружейная зона КПП")
        must_place("sfz_csdanyaoxiang", (-4125, 76, 3489), "south", "Ящик боекомплекта КПП", "Оружейная зона КПП", require_front_clear=False)

        # Off-duty guard bunk, shift gear locker & manifest cabinet along West wall (X=-4131)
        must_place("sfz_mubanchuang_2", (-4131, 76, 3492), "north", "Койка дежурной смены", "Бытовой уголок КПП", raw_facing="north", require_front_clear=False)
        must_place("tie_gui_1", (-4131, 76, 3494), "east", "Шкаф снаряжения бойцов", "Бытовой уголок КПП")
        must_place("sfz_wenjiangui", (-4131, 76, 3495), "east", "Картотека пропусков", "Бытовой уголок КПП")
        must_place("sfz_baoxiangui", (-4127, 76, 3496), "north", "Сейф начальника КПП", "Пост дежурного КПП")

        # Role-linked 1F floor clutter (kept strictly outside L-aisle AND clear of SW electrical breaker corner!)
        must_place("sfz_sanluodebaozhi", (-4127, 76, 3494), "west", "Рассыпанные бланки пропусков у стола", "Мусор КПП", require_front_clear=False)
        must_place("sfz_laji_4", (-4129, 76, 3490), "south", "Упаковка и сор у оружейной пирамиды", "Мусор КПП", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-4131, 76, 3493), "north", "Пустая бутылка у койки", "Мусор КПП", require_front_clear=False)

        # === B. ROOFTOP SANDBAGGED OBSERVATION & MG POST (X=-4132..-4124, Z=3488..3497, Y=81) ===
        # Real 3D ZCraft military HESCO earth-filled bastions reinforcing NE firing corner!
        for sx, sz, sfront in (
            (-4125, 3489, "north"),
            (-4125, 3491, "east"),
        ):
            must_place("sfz_xiao_sha_qiang", (sx, 81, sz), sfront, "Защитные габионы огневой точки", "Крыша КПП", require_front_clear=False)

        # Heavy mounted MG mounted on North parapet embrasure (-4127, 82, 3488, proxy at 3489) with barrel
        # aiming DEAD NORTH straight into the Rail Bridge underpass & (-4127, 81, 3490) 100% OPEN for gunner!
        must_place("sfz_m_2hmg", (-4127, 82, 3488), "north", "Крупнокалиберный пулемёт на крыше КПП", "Крыша КПП", raw_facing="north", require_front_clear=False)
        must_place("sfz_csdanyaoxiang", (-4126, 81, 3489), "north", "Ленты и БК у пулемёта", "Крыша КПП", require_front_clear=False)
        # Sheltered rooftop spotter log station under awning (Z=3495..3496, ZERO stray chair facing a block!)
        must_place("sfz_csmuxiang", (-4127, 81, 3496), "north", "Резервный ящик боеприпасов под навесом", "Крыша КПП", require_front_clear=False)
        must_place("sfz_xiaowenjiangui", (-4130, 81, 3496), "north", "Полевой журнал наблюдения", "Крыша КПП")
        must_place("sfz_dengzi", (-4130, 81, 3495), "south", "Место дежурного наблюдателя у журнала", "Крыша КПП", require_front_clear=False)
        must_place("sfz_laji", (-4128, 81, 3494), "south", "Гильзы и упаковка на наблюдательном посту", "Крыша КПП", require_front_clear=False)

        # === C. SHELTERED DIESEL GENERATOR & BREAKER KIOSK (X=-4134..-4130, Z=3483..3487, Y=76, >=2m wide entry!) ===
        must_place("sfz_fadianji", (-4132, 76, 3484), "south", "Дизель-генератор КПП", "Генераторная КПП", require_front_clear=False)
        must_place("dian_xiang_5", (-4131, 76, 3487), "north", "Распределительный щит КПП", "Генераторная КПП")
        must_place("sfz_youtong", (-4133, 76, 3486), "east", "Бочка дизтоплива генератора", "Генераторная КПП", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-4133, 76, 3485), "east", "Канистра солярки", "Генераторная КПП", require_front_clear=False)
        must_place("sfz_dianping", (-4130, 76, 3484), "south", "Стартерный аккумулятор генератора", "Генераторная КПП", require_front_clear=False)
        must_place("sfz_laji_5", (-4132, 76, 3487), "north", "Ветошь и упаковка ГСМ", "Генераторная КПП", require_front_clear=False)

        # === D. EAST ABUTMENT SLIM INSPECTION AWNING (X=-4111..-4109, Z=3459..3465, Y=75, 100% unpinched!) ===
        must_place("wu_zi_xiang_5", (-4109, 75, 3460), "west", "Изъятый контейнер досмотра", "Навес у опоры", require_front_clear=False)
        must_place("sfz_gongjuxiang", (-4109, 75, 3461), "west", "Инструмент досмотра", "Навес у опоры", require_front_clear=False)
        must_place("sfz_zhuozi_5", (-4109, 75, 3462), "west", "Полевой стол досмотра грузов", "Навес у опоры", raw_facing="west", require_front_clear=False)
        must_place("sfz_peijianxiang", (-4109, 76, 3462), "west", "Кейс досмотра на столе", "Навес у опоры", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_laji_3", (-4109, 75, 3464), "west", "Опилки и сор у щита досмотра", "Навес у опоры", require_front_clear=False)
        must_place("dian_xiang_5", (-4109, 75, 3465), "west", "Силовой щит портала освещения", "Навес у опоры")

        # === E. FLANKING ROADSIDE SANDBAG POSITIONS & SIGNAGE (STRICTLY OFF THE 11 m CARRIAGEWAY!) ===
        # 1) East Roadside Sandbag Firing Nest South of Bridge (X=-4108..-4104, Z=3474..3479, Y=75)
        #    Heavy 2x2 sandbag wall + flanking sandbag stack (zero overlap!)
        must_place("sfz_sha_qiang", (-4107, 75, 3477), "south", "Тяжёлый бруствер из мешков за обочиной", "Восточный пост", require_front_clear=False)
        must_place("sfz_xiao_sha_qiang", (-4104, 75, 3478), "south", "Фланговые мешки с песком", "Восточный пост", require_front_clear=False)
        must_place("sfz_ranhaodetietong", (-4105, 75, 3475), "west", "Обогревательная бочка смены", "Восточный пост", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-4106, 75, 3475), "west", "Пустые консервы у поста", "Восточный пост", require_front_clear=False)
        must_place("sfz_wuqimuxiang", (-4105, 75, 3476), "north", "Ящик снабжения поста", "Восточный пост", require_front_clear=False)
        must_place("sfz_luzhang", (-4108, 75, 3474), "west", "Дорожный барьер на обочине", "Восточный пост", raw_facing="west", require_front_clear=False)
        must_place("sfz_laji_4", (-4106, 75, 3474), "south", "Упаковка пайков у бочки", "Восточный пост", require_front_clear=False)

        # 2) North-West Road Verge Firing Nest North of Bridge (X=-4126..-4124, Z=3451..3455, Y=75 — 2+ m off road!)
        must_place("sfz_xiao_sha_qiang", (-4125, 75, 3452), "north", "Северная огневая точка за кюветом", "Северный пост", require_front_clear=False)
        must_place("sfz_xiao_sha_qiang", (-4124, 75, 3454), "east", "Боковое прикрытие северной точки", "Северный пост", require_front_clear=False)
        must_place("sfz_csdanyaoxiang", (-4125, 75, 3454), "north", "Боекомплект северной точки", "Северный пост", require_front_clear=False)

        # 3) Roadside Warning Signage & Waste Bin (strictly off carriageway, facing oncoming traffic!)
        must_place("sfz_biaozhi", (-4124, 75, 3447), "north", "Знак КПП для северного подхода", "Дорожные знаки", require_front_clear=False)
        must_place("sfz_biaozhi", (-4099, 75, 3503), "south", "Знак КПП для южного подхода", "Дорожные знаки", require_front_clear=False)
        must_place("sfz_biaozhi", (-4122, 75, 3488), "south", "Знак СТОП перед шлагбаумом КПП", "Дорожные знаки", require_front_clear=False)
        must_place("sfz_lajitong", (-4124, 76, 3498), "east", "Урна у южного угла КПП", "КПП моста", require_front_clear=False)
        must_place("sfz_laji_5", (-4122, 75, 3495), "south", "Сор у крыльца КПП", "КПП моста", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 6: HARD ENGINEERING ASSERTIONS (HIGHWAY CORRIDOR, TURNOFF & LEGACY PURGE)
# =============================================================================

def assert_engineering_invariants(wb: StudioWorkbench):
    # 1. Assert continuous >=9 m wide (actually 11 m!) x >=5 m tall (actually 6 m: Y=75..80!)
    #    100% unobstructed vehicle corridor from Z=3440 to Z=3516!
    for z in range(3440, 3517):
        rx0, rx1 = road_span_x(z)
        width = rx1 - rx0 + 1
        assert width >= 9, f"Highway width {width} < 9 m at Z={z}"
        for x in range(rx0, rx1 + 1):
            road_mat = wb.name((x, 74, z))
            assert road_mat not in AIR, f"Hole in highway roadbed at {(x, 74, z)}"
            for y in range(75, 80):
                blk = wb.name((x, y, z))
                assert blk in AIR, f"HIGHWAY OBSTRUCTION at {(x, y, z)}: {blk} (carriageway X={rx0}..{rx1})"

    # 2. Assert continuous >=5 m wide (actually 6 m: Z=3499..3504) Grain Elevator turnoff corridor to X=-4135!
    for x in range(-4135, -4114):
        for z in range(3499, 3505):
            y_base = 75 if x <= -4126 else 74
            assert wb.name((x, y_base, z)) not in AIR, f"Hole in turnoff road at {(x, y_base, z)}"
            for y in range(76, 80):
                blk = wb.name((x, y, z))
                assert blk in AIR, f"TURNOFF OBSTRUCTION at {(x, y, z)}: {blk}"

    # 3. Assert ZERO legacy Stalwar clutter remains inside ownership bounds (below Y=85)!
    for x in range(-4135, -4091):
        for z in range(3440, 3517):
            for y in range(74, 85):
                if _is_preserved_barn(x, y, z):
                    continue
                n = wb.name((x, y, z))
                # Exclude our own two legitimate open iron_door portals on the KPP Guardhouse!
                if n == "minecraft:iron_door" and (x, z) in ((-4124, 3491), (-4129, 3497)):
                    continue
                assert n not in LEGACY_PURGE_BLOCKS, f"Legacy clutter survived at {(x, y, z)}: {n}"

    # 4. Assert critical prop count landed
    assert len(wb.prop_log) >= 42, f"Expected >=42 props placed, got {len(wb.prop_log)}"
    deng_count = sum(1 for p in wb.prop_log if p["id"] == "deng_1")
    assert deng_count == 7, f"Expected 7 deng_1 fixtures, got {deng_count}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_safe_area(wb)
    purge_legacy_and_grade_roads(wb)
    dress_bridge_abutments_and_gantry(wb)
    build_guardhouse_rooftop_and_generator(wb)
    build_roadside_structures(wb)
    dress_props(wb)
    assert_engineering_invariants(wb)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Write a standalone preview world (region/*.mca + project_y_zones.json) WITHOUT touching saves/projecty-world!"""
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    zones_src = WORLD_DEFAULT / "project_y_zones.json"
    if zones_src.exists():
        shutil.copy2(zones_src, preview_dir / "project_y_zones.json")

    # Stage modified chunks into preview_dir/region
    paths, changes = stage_plan(wb, reg_dir)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )

    # Ensure surrounding region files covering +80 m context exist in preview_dir/region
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
            summary = {
                "preview_world": str(args.preview_dir),
                "allowed_bounds": list(ALLOWED_BOUNDS),
                "cells_changed": len(wb.edits),
                "block_entities": len(wb.bes),
                "features": dict(wb.features),
                "props_placed": len(wb.prop_log),
                "applied_to_live_world": False,
            }
            print("PREVIEW_WORLD_EXPORTED", json.dumps(summary, ensure_ascii=False, indent=2))
            if args.verify:
                from map_verify import print_verify_summary
                rep = wb.verify(VERIFY_BBOX, spec=VERIFY_SPEC, outdoor=True)
                print_verify_summary(rep, limit=25)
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
        backup_prefix="projecty-cordon-s40-bridge-",
        description="Wave 1 06A: Rail Bridge Military Checkpoint (S40) architectural rebuild",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
