"""Wave 2 Builder 08B: Complete Architectural Rebuild of NE Forester's Hamlet & Charred Ruin
(S15 + S16) + Forest Road & Rift Hunter's Footpath Connections in Cordon (saves/projecty-world).

Benchmark quality: Svalka Village (rebuild_svalka_village.py) + StudioWorkbench / LayoutSolver v2.

STRICT DISJOINT OWNERSHIP BOUNDS (NEVER modified outside):
  X = -4108..-3961, Y = 74..98, Z = 3256..3330

SHARED SEAM CONTRACT WITH BUILDER 10A (Arch-Anomaly Rift X=-3960..-3824, Z=3190..3285):
  - Natural worn 2-3 m hunter's footpath (coarse_dirt/podzol) arrives cleanly at
    X = -3961, Z = 3262..3266 at live ground elevation Y = 82 (feet Y = 83).

ARCHITECTURAL COMPONENTS:
  1. West Forest Dirt Track (X = -4103..-4025, 3.5-4.0 m wide):
     - Flared seamlessly from the live main Cordon highway east shoulder (X = -4103, Y = 75)
       without obstructing or narrowing the highway (X = -4108..-4104 stays 100% open!).
     - Winds smoothly uphill (Y = 75 -> 79) preserving existing single-layer FramedBlocks
       terrain slopes (re-skinned to coarse_dirt/podzol/gravel — ZERO double-stacked slopes!).
     - Surgically fells ONLY slim oak_log trees directly on the 4 m track cleanly to roots &
       full canopy (Voronoi canopy ownership — ZERO half-sliced canopies, ZERO giant pines cut!).
  2. Unified Hamlet Courtyard (X = -4028..-4005, Z = 3284..3297, Y = 79):
     - Worn packed-earth & cobblestone rural yard linking the West Forest Track, S15 roofed
       front porch, covered timber wellhead (spruce_wood posts, framed_post windlass, iron_bars
       drop — ZERO minecraft:chain!), sloped firewood woodshed lean-to, broken rustic timber
       fence flanking the 7 m road opening, and ONE outdoor hunter's campfire with spruce_wood
       log seats, pack & supply crate.
  3. East Hunter's Footpath (X = -4008, Z = 3288 -> X = -3961, Z = 3264, 2.5-3.0 m wide):
     - Winds ENE through the natural glade between surviving giant spruces, preserving smooth
       single-layer FramedBlocks slopes (Y = 79 -> 82) straight to the shared seam at
       X = -3961, Z = 3262..3266 (Y = 82).
  4. S15 Soviet Forester's House («Дом лесника», X = -4024..-4009, Z = 3273..3283, floor Y = 79):
     - Full 4.0 m interior ceiling height (Y = 80..83 clear; 3.625 m under monolithic FramedBlocks
       spruce_wood ceiling joists at Y = 84!).
     - Cohesive brick-and-timber masonry (andesite/stone plinth, weathered red bricks & peeling
       plaster, spruce_wood corner posts & window lintels) under ONE unified thin FramedBlocks
       pitched dark-metal/slate gable roof with crisp eaves, sealed timber gable triangles,
       projecting south attic dormer («слуховое окно»), and weathered red-brick stove chimney.
     - Wide roofed wooden front veranda porch (X = -4025..-4017, Z = 3284..3286) with 3-block
       open entry facing the courtyard & road (ZERO 1-block blind chutes!).
     - Wide 3-block unobstructed interior doorway (X = -4018, Z = 3277..3279, Y = 80..82)
       between Entry Mudroom (wardrobe, firewood, tools, fuse box dian_xiang_5, supply crate)
       and Main Living Room (Russian masonry stove + range, forester's map/radio desk pushed
       cleanly against the east window wall, wooden bunk, provisions shelf, warm deng_1 +
       sfz_taidengai lighting, continuous raidpack:bunker_cable wiring with ZERO stubs,
       tasteful floor clutter).
  5. S16 Charred Brick Barn Ruin & Covert Stash (X = -4025..-4014, Z = 3297..3316, floor Y = 79):
     - Dramatic burnt-out Soviet brick farm barn: wide 4-block north drive-in portal, variable-
       height crumbled brick walls with beveled FramedBlocks crests, charred timber window
       lintels, collapsed east wall breach opening a sightline toward the Rift trail, natural 3D
       brick rubble slopes, and fallen angled spruce_wood rafters & torn corrugated roof panels
       grounded on the rubble.
     - Sole surviving NE pitched roofed corner shelters a hidden hunter's stash & observation
       nook behind a pallet barricade (2x sfz_cangkuxiangzi, weapon crate, ammo, medkit, fuel
       barrel, jerrycan, pack, plus rich barn workshop & ruin debris across the full 20 m span).

Dry-run by default! Use --preview-dir <dir> [--verify] [--renders-dir <dir>] for isolated
verification. Pass --apply ONLY via coordinator after blind-critic approval.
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
from scene_assets import WORLD_DEFAULT, framed_collapsible_depths  # noqa: E402

# =============================================================================
# STRICT DISJOINT OWNERSHIP & VERIFICATION CONSTANTS
# =============================================================================

ALLOWED_BOUNDS = (-4108, -3961, 74, 98, 3256, 3330)

# Verification bbox covers BOTH real outside entrances (West Track X=-4050 & East Footpath X=-3965),
# the full hamlet courtyard, S15 house, and S16 charred barn ruin.
VERIFY_BBOX = (-4056, -3961, 74, 94, 3258, 3322)

VERIFY_SPEC = {
    "entrances": [
        [-4050, 79, 3288],  # Real outside west forest dirt track approach
        [-3965, 83, 3264],  # Real outside east hunter's footpath approach
    ],
    "targets": [
        [-4026, 80, 3289],  # Forest track entering hamlet courtyard
        [-4017, 80, 3288],  # Central courtyard between well & campfire
        [-4021, 80, 3285],  # S15 roofed front porch
        [-4021, 80, 3278],  # S15 Entry Mudroom
        [-4015, 80, 3278],  # S15 Main Living Room (through 3-block interior doorway!)
        [-4012, 80, 3279],  # S15 desk/bunk area
        [-4020, 80, 3299],  # S16 Barn Ruin north drive-in interior
        [-4016, 80, 3302],  # S16 Covert Hunter's Stash nook under NE roof
        [-4019, 80, 3310],  # S16 Southern burnt barn interior
        [-3962, 83, 3264],  # East Hunter's Footpath shared seam handoff
    ],
}

POST = "framedblocks:framed_post"
FRAME = "framedblocks:framed_collapsible_block"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:snow", "minecraft:cornflower", "minecraft:azure_bluet",
    "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:pink_tulip", "minecraft:white_tulip",
    "minecraft:lilac", "minecraft:rose_bush", "minecraft:peony", "minecraft:sunflower",
    "minecraft:sweet_berry_bush", "minecraft:oak_sapling",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand",
}

LEGACY_FORBIDDEN_BLOCKS = {
    "minecraft:gold_block",
    "minecraft:emerald_block",
    "minecraft:sponge",
    "minecraft:quartz_block",
    "minecraft:quartz_slab",
    "minecraft:quartz_stairs",
    "minecraft:ladder",
    "minecraft:red_bed",
    "minecraft:oak_wall_sign",
    "minecraft:oak_sign",
    "minecraft:spruce_wall_sign",
    "minecraft:spruce_sign",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:green_terracotta",
    "minecraft:coal_block",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:redstone_lamp",
    "minecraft:melon",
    "minecraft:pumpkin",
    "minecraft:lapis_block",
    "minecraft:diamond_block",
    "minecraft:spruce_door",
    "minecraft:dark_oak_door",
    "minecraft:birch_door",
    "minecraft:furnace",
}

# Winding centerline waypoints (x, z)
WEST_TRACK_WAYPOINTS: list[tuple[float, float]] = [
    (-4104.0, 3289.0),
    (-4100.0, 3289.0),
    (-4094.0, 3290.5),
    (-4088.0, 3291.5),
    (-4080.0, 3290.5),
    (-4070.0, 3288.5),
    (-4060.0, 3287.5),
    (-4048.0, 3288.0),
    (-4036.0, 3289.0),
    (-4025.0, 3289.0),
]

EAST_PATH_WAYPOINTS: list[tuple[float, float]] = [
    (-4010.0, 3288.5),
    (-4003.0, 3287.0),
    (-3997.0, 3282.5),
    (-3994.0, 3274.5),
    (-3991.0, 3266.0),
    (-3985.0, 3264.0),
    (-3976.0, 3264.0),
    (-3968.0, 3264.0),
    (-3961.0, 3264.0),
]


# =============================================================================
# GEOMETRY & FRAMEDBLOCKS HELPERS
# =============================================================================

def up_depths_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_west, d_west, d_east, d_east)


def up_depths_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_north, d_south, d_south, d_north)


def down_depths_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_west, d_west, d_east, d_east)


def down_depths_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_south, d_north, d_north, d_south)


def put_framed_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    x, y, z = pos
    full = material if ":" in material else "minecraft:" + material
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
    wb.put(pos, state(POST, axis=axis, solid="true", waterlogged="false"), be, force=True)
    wb.features["framed_posts"] += 1


def put_glass_pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str):
    is_x = axis == "x"
    wb.put(
        (x, y, z),
        state(
            "glass_pane",
            north=str(not is_x).lower(),
            south=str(not is_x).lower(),
            east=str(is_x).lower(),
            west=str(is_x).lower(),
            waterlogged="false",
        ),
        force=True,
    )


def put_iron_bar(wb: StudioWorkbench, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
    wb.put(
        (x, y, z),
        state(
            "iron_bars",
            north=str(n).lower(),
            south=str(s).lower(),
            east=str(e).lower(),
            west=str(w).lower(),
            waterlogged="false",
        ),
        force=True,
    )


def put_spruce_fence(wb: StudioWorkbench, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
    wb.put(
        (x, y, z),
        state(
            "spruce_fence",
            north=str(n).lower(),
            south=str(s).lower(),
            east=str(e).lower(),
            west=str(w).lower(),
            waterlogged="false",
        ),
        force=True,
    )


def dist_to_polyline(px: float, pz: float, pts: list[tuple[float, float]]) -> tuple[float, float]:
    """Return (min_euclidean_dist, signed_offset_approx) from (px, pz) to polyline."""
    best_d2 = 1e18
    best_signed = 0.0
    for (ax, az), (bx, bz) in zip(pts, pts[1:]):
        dx, dz = bx - ax, bz - az
        l2 = dx * dx + dz * dz
        t = 0.0 if l2 < 1e-9 else max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / l2))
        cx, cz = ax + t * dx, az + t * dz
        vx, vz = px - cx, pz - cz
        d2 = vx * vx + vz * vz
        if d2 < best_d2:
            best_d2 = d2
            # Left/right sign relative to travel direction
            cross = dx * vz - dz * vx
            best_signed = math.sqrt(d2) * (1.0 if cross >= 0 else -1.0)
    return math.sqrt(best_d2), best_signed


def orig_ground_cell(view: WorldView, x: int, z: int) -> tuple[int, str]:
    """Find natural ground surface (ignoring plants & trees) in original world."""
    for y in range(95, 72, -1):
        n = get(view.block((x, y, z)), "Name")
        if n in AIR or n in PLANTS or "_log" in n or "_leaves" in n or "_wood" in n:
            continue
        return y, n
    return 75, "minecraft:dirt"


def _allow_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                if not wb.in_bounds(p):
                    continue
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


# =============================================================================
# PHASE 1: COMPLETE-TREE OAK REMOVAL (6-CONNECTED COMPONENTS — ZERO SLICED CANOPIES!)
# =============================================================================

def clear_interfering_oak_trees(wb: StudioWorkbench):
    """Remove ONLY complete 6-connected oak (oak_log + oak_leaves) tree components whose
    trunk or canopy intrudes on the West Track, East Footpath, or Hamlet footprint.
    NEVER slices a surviving tree's canopy and NEVER cuts giant spruce_wood pines!
    """
    view = wb.view
    # 1. Collect all oak_log & oak_leaves across extended scan region
    oak_cells: set[tuple[int, int, int]] = set()
    for x in range(-4116, -3952):
        for z in range(3248, 3338):
            for y in range(74, 99):
                n = get(view.block((x, y, z)), "Name")
                if n in ("minecraft:oak_log", "minecraft:oak_leaves"):
                    oak_cells.add((x, y, z))

    # 2. Partition into exact 6-connected oak tree/grove components
    visited: set[tuple[int, int, int]] = set()
    removed_blocks = 0
    felled_components = 0
    for p in sorted(oak_cells):
        if p in visited:
            continue
        comp: list[tuple[int, int, int]] = []
        q = deque([p])
        visited.add(p)
        while q:
            cx, cy, cz = q.popleft()
            comp.append((cx, cy, cz))
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (cx + dx, cy + dy, cz + dz)
                if nb in oak_cells and nb not in visited:
                    visited.add(nb)
                    q.append(nb)

        # Check if this oak component intrudes on West Track, East Path, or Hamlet footprint
        # (and is completely contained within ALLOWED_BOUNDS so we never half-cut across border!)
        all_in_bounds = all(wb.in_bounds(c) for c in comp)
        if not all_in_bounds:
            continue

        intrudes = False
        for (x, y, z) in comp:
            dw, _ = dist_to_polyline(float(x), float(z), WEST_TRACK_WAYPOINTS)
            de, _ = dist_to_polyline(float(x), float(z), EAST_PATH_WAYPOINTS)
            in_hamlet = (
                (-4028 <= x <= -4004 and 3272 <= z <= 3297)
                or (-4027 <= x <= -4012 and 3296 <= z <= 3318)
            )
            if (dw <= 2.3 and y <= 84) or (de <= 1.8 and y <= 86) or in_hamlet:
                intrudes = True
                break

        if intrudes:
            felled_components += 1
            for c in comp:
                wb.put(c, state("air"), force=True)
                removed_blocks += 1

    wb.features["oak_components_felled_cleanly"] = felled_components
    wb.features["tree_blocks_cleared"] = removed_blocks


# =============================================================================
# PHASE 2: TOTAL DEMOLITION OF LEGACY STALWAR S15 & S16 BOXES & TRASH
# =============================================================================

def demolish_legacy_hamlet(wb: StudioWorkbench):
    """Strip 100% of legacy Stalwar S15+S16 junk (gold_block, emerald_block, sponge,
    quartz_block, cobblestone_slab cage, oak_fence, ladders, red_bed, etc.) and grade
    the hamlet plateau cleanly to Y=79 with smooth single-layer terrain blending (ZERO ditch!).
    """
    _allow_box(wb, -4032, -4003, 75, 96, 3270, 3323)

    # Clear ONLY non-tree legacy blocks inside S15, Courtyard, and S16 footprints
    # (NEVER guillotine-slice surviving trees! Only purge legacy Stalwar spruce_log wall stubs inside old S16!)
    for x in range(-4029, -4005):
        for z in range(3271, 3322):
            for y in range(80, 95):
                p = (x, y, z)
                n = wb.name(p)
                if n in AIR:
                    continue
                is_old_s16_wall_log = (n == "minecraft:spruce_log" and -4026 <= x <= -4016 and 3296 <= z <= 3317 and y <= 84)
                if ("_log" in n or "_leaves" in n or "_wood" in n) and not is_old_s16_wall_log:
                    continue
                wb.put(p, state("air"), force=True)

            # Grade hamlet plateau cleanly to Y=79 across S15, Courtyard & S16 (stopping at Z=3317!)
            in_plateau = (
                (-4028 <= x <= -4004 and 3272 <= z <= 3297)
                or (-4026 <= x <= -4013 and 3297 <= z <= 3317)
            )
            if in_plateau:
                for y in (77, 78):
                    if wb.name((x, y, z)) in AIR | PLANTS | {"minecraft:grass_block"}:
                        wb.set_block(x, y, z, "dirt")
                wb.put((x, 79, z), state("grass_block"), force=True)
            elif -4027 <= x <= -4012 and z in (3318, 3319):
                # Restore smooth 2-block single-layer terrain slope south of S16 (ZERO linear ditch!)
                # Z=3318: Y=79 FC(16->8) over Y=78 dirt; Z=3319: Y=79 FC(8->0) over Y=78 dirt -> Z=3320 Y=78 grass!
                wb.set_block(x, 77, z, "dirt")
                wb.set_block(x, 78, z, "dirt")
                if z == 3318:
                    if x == -4027:
                        wb.put_collapsible((x, 79, z), "grass_block", "up", (0, 0, 8, 8))
                    else:
                        wb.put_collapsible((x, 79, z), "grass_block", "up", up_depths_ns(16, 8))
                else:
                    if x == -4027:
                        wb.put((x, 79, z), state("air"), force=True)
                        wb.put((x, 78, z), state("grass_block"), force=True)
                    else:
                        wb.put_collapsible((x, 79, z), "grass_block", "up", up_depths_ns(8, 0))
            else:
                cur79 = wb.name((x, 79, z))
                if cur79 not in SOIL | {FRAME} and not ("_log" in cur79 or "_wood" in cur79):
                    wb.put((x, 79, z), state("grass_block"), force=True)

    # Defensive global sweep inside ALLOWED_BOUNDS for ANY stray legacy forbidden blocks
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(ALLOWED_BOUNDS[2], ALLOWED_BOUNDS[3] + 1):
                p = (x, y, z)
                n = wb.name(p)
                if n in LEGACY_FORBIDDEN_BLOCKS:
                    wb.put(p, state("air"), force=True)


# =============================================================================
# PHASE 3: FOREST DIRT TRACK (WEST), UNIFIED COURTYARD & HUNTER'S FOOTPATH (EAST)
# =============================================================================

def _paint_ground_preserving_slope(wb: StudioWorkbench, x: int, z: int, mat: str, clear_height: int = 4):
    """Re-skin ground at (x, z) to `mat` preserving single-layer FramedBlocks slopes,
    replacing buried grass_block beneath slopes with dirt, and NEVER slicing surviving tree leaves!
    """
    gy, gn = orig_ground_cell(wb.view, x, z)
    cur_n = wb.name((x, gy, z))
    if cur_n in AIR:
        if wb.name((x, 79, z)) not in AIR:
            gy = 79
            cur_n = wb.name((x, 79, z))

    if cur_n == FRAME:
        be = wb.bes.get((x, gy, z)) or wb.view.entities.get((x, gy, z))
        info = framed_collapsible_depths(be) if be else None
        if info:
            face_idx, depths = info
            face_name = {0: "down", 1: "up", 2: "north", 3: "south", 4: "west", 5: "east"}.get(face_idx, "up")
            # Replace ANY buried grass_block directly beneath the road slope with clean dirt!
            if gy - 1 >= ALLOWED_BOUNDS[2] and wb.name((x, gy - 1, z)) == "minecraft:grass_block":
                wb.put((x, gy - 1, z), state("dirt"), force=True)
            wb.put_collapsible((x, gy, z), mat, face_name, depths)
        else:
            wb.put((x, gy, z), state(mat), force=True)
    elif cur_n in SOIL | {"minecraft:stone", "minecraft:cobblestone", "minecraft:mossy_cobblestone"}:
        if x <= -4104 and cur_n in ("minecraft:stone", "minecraft:cobblestone", "minecraft:mossy_cobblestone"):
            return
        wb.put((x, gy, z), state(mat), force=True)
    else:
        return

    # Clear ONLY ground-level plants (grass/ferns/flowers) — NEVER slice surviving tree canopies!
    for ay in range(gy + 1, min(ALLOWED_BOUNDS[3], gy + clear_height + 1)):
        an = wb.name((x, ay, z))
        if an in PLANTS:
            wb.put((x, ay, z), state("air"), force=True)


def build_roads_yard_and_trails(wb: StudioWorkbench):
    """Grade the West Forest Dirt Track, Unified Hamlet Courtyard, and East Hunter's Footpath."""
    # 3A. West Forest Dirt Track (X=-4104..-4025): 3.5-4.0 m wide with flared highway turnout!
    #     Cohesive coarse_dirt roadbed + linear gravel wheel ruts + soft podzol outer verge (ZERO checkerboard!)
    for x in range(-4104, -4024):
        for z in range(3282, 3297):
            dist, signed = dist_to_polyline(float(x), float(z), WEST_TRACK_WAYPOINTS)
            flare = max(0.0, (-4098 - x) * 0.22) if x < -4098 else 0.0
            half_w = 2.05 + flare
            if dist > half_w + 0.70:
                continue

            h = det_hash(x, 0, z, 301)
            rut_wave = math.sin(x * 0.19) * 0.5 + 0.5
            abs_off = abs(signed)
            if dist <= half_w:
                # Continuous cohesive packed-earth track with twin linear gravel wheel-rut streaks
                if 0.75 <= abs_off <= 1.45 and flare < 0.4 and rut_wave > 0.32:
                    mat = "gravel" if h < 0.52 else "coarse_dirt"
                else:
                    mat = "coarse_dirt"
                _paint_ground_preserving_slope(wb, x, z, mat, clear_height=4)
            else:
                # Soft continuous podzol outer verge blending track organically into forest grass
                verge_wave = math.sin(x * 0.24 + z * 0.21)
                if verge_wave > -0.20:
                    _paint_ground_preserving_slope(wb, x, z, "podzol", clear_height=3)

    # 3B. Unified Hamlet Courtyard (X=-4028..-4004, Z=3284..3297, Y=79) — cohesive packed dirt & stone aprons!
    for x in range(-4028, -4003):
        for z in range(3284, 3298):
            h = det_hash(x, 79, z, 313)
            wave = math.sin(x * 0.18 - z * 0.16)
            near_well = (-4014 <= x <= -4010 and 3287 <= z <= 3291)
            near_porch = (-4023 <= x <= -4019 and 3287 <= z <= 3288)
            near_fire = math.hypot(x + 4018.0, z - 3291.0) <= 1.55
            in_yard_core = (-4026 <= x <= -4007 and 3286 <= z <= 3296)

            if near_well or near_fire:
                mat = "cobblestone" if h < 0.62 else "mossy_cobblestone"
            elif near_porch:
                mat = "cobblestone" if h < 0.55 else "coarse_dirt"
            elif in_yard_core:
                mat = "coarse_dirt" if wave < 0.68 else "podzol"
            elif wave > -0.15:
                mat = "podzol"
            else:
                continue
            wb.put((x, 79, z), state(mat), force=True)

    # 3C. East Hunter's Footpath (X=-4010, Z=3288.5 -> X=-3961, Z=3264.0): 2.5-3.0 m wide!
    #     Cohesive coarse_dirt core + soft podzol border arriving cleanly at X=-3961, Z=3262..3266 (Y=82)!
    for x in range(-4010, -3960):
        for z in range(3260, 3293):
            dist, _ = dist_to_polyline(float(x), float(z), EAST_PATH_WAYPOINTS)
            if dist > 2.2:
                continue
            wave = math.sin(x * 0.22 + z * 0.19)
            if dist <= 1.45:
                _paint_ground_preserving_slope(wb, x, z, "coarse_dirt", clear_height=3)
            elif dist <= 2.15 and (wave > -0.15 or (x == -3961 and 3262 <= z <= 3266)):
                _paint_ground_preserving_slope(wb, x, z, "podzol", clear_height=3)

    # Guarantee exact clean seam surface at X=-3961, Z=3262..3266 (Y=82 solid ground, air above)
    for z in range(3262, 3267):
        mat = "coarse_dirt" if 3263 <= z <= 3265 else "podzol"
        wb.put((-3961, 82, z), state(mat), force=True)
        for ay in range(83, 87):
            if wb.name((-3961, ay, z)) in PLANTS:
                wb.put((-3961, ay, z), state("air"), force=True)

    # Global sweep: ensure ZERO buried grass_block remains directly under ANY FramedBlocks slope on roads/trails!
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(75, 86):
                if wb.name((x, y, z)) == FRAME and wb.name((x, y - 1, z)) == "minecraft:grass_block":
                    be = wb.bes.get((x, y, z)) or wb.view.entities.get((x, y, z))
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "") if be else ""
                    if camo in ("minecraft:coarse_dirt", "minecraft:podzol", "minecraft:gravel", "minecraft:grass_block", "minecraft:dirt"):
                        wb.put((x, y - 1, z), state("dirt"), force=True)


# =============================================================================
# PHASE 4: S15 — SOVIET FORESTER'S HOUSE («ДОМ ЛЕСНИКА»)
#          Walls X=-4024..-4009, Z=3273..3283 | Floor Y=79 | Interior Y=80..83 (4.0m!)
#          Roofed Porch X=-4025..-4017, Z=3284..3286
# =============================================================================

def build_s15_forester_house(wb: StudioWorkbench):
    x0, x1 = -4024, -4009
    z0, z1 = 3273, 3283
    part_x = -4018  # Partition wall separating Mudroom (west) from Living Room (east)

    # 4A. Foundation (Y=78) & Interior Floor (Y=79) — Cohesive plank courses (ZERO checkerboard!)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, 78, z, "stone_bricks")
            if x < part_x:
                # Entry Mudroom: smooth stone threshold pad inside front entry, warm spruce floorboards beyond
                if -4022 <= x <= -4020 and z >= 3281:
                    wb.set_block(x, 79, z, "smooth_stone" if z == 3281 else "cobblestone")
                else:
                    wb.set_block(x, 79, z, "spruce_planks")
            elif x == part_x:
                wb.set_block(x, 79, z, "spruce_planks")
            else:
                # Main Living Room: fireproof brick/stone hearth pad in front of Russian stove;
                # cohesive dark Soviet parquet/plank strips elsewhere (worn spruce strip along entry spine!)
                if -4017 <= x <= -4014 and 3274 <= z <= 3276:
                    wb.set_block(x, 79, z, "stone_bricks" if z == 3276 else "bricks")
                elif z in (3277, 3278, 3279) and x <= -4013:
                    wb.set_block(x, 79, z, "spruce_planks")  # cohesive worn walkway planks from doorway!
                else:
                    wb.set_block(x, 79, z, "dark_oak_planks")

    # 4B. Exterior Masonry & Timber Walls (Y=80..83 — full 4.0 m interior ceiling height!)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_ew = x in (x0, x1)
            on_ns = z in (z0, z1)
            if not (on_ew or on_ns):
                continue
            is_corner = on_ew and on_ns
            is_timber_post = is_corner or (on_ns and x == part_x)
            for y in range(80, 84):
                h = det_hash(x + y * 5, y, z * 3, 409)
                if is_timber_post:
                    wb.set_block(x, y, z, "spruce_wood", axis="y")
                elif y == 80:
                    # Damp Soviet stone & brick plinth course
                    wb.set_block(x, y, z, "andesite" if h < 0.45 else ("stone_bricks" if h < 0.75 else "bricks"))
                elif y == 83:
                    # Upper timber/plaster frieze plate supporting roof eaves
                    wb.set_block(x, y, z, "light_gray_terracotta" if h < 0.68 else "bricks")
                else:
                    # Weathered Soviet rural red-brick & peeling whitewashed plaster
                    near_edge = (min(abs(x - x0), abs(x - x1)) <= 2) or (y == 81)
                    brick_p = 0.55 if near_edge else 0.32
                    if h < brick_p * 0.70:
                        mat = "bricks"
                    elif h < brick_p:
                        mat = "cracked_stone_bricks"
                    elif h < 0.80:
                        mat = "light_gray_terracotta"
                    else:
                        mat = "white_concrete"
                    wb.set_block(x, y, z, mat)

    # Battered stone plinth skirts on North, West & East exterior bases (Y=80)
    for x in range(x0, x1 + 1):
        wb.put_collapsible((x, 80, z0 - 1), "andesite", "up", up_depths_ns(2, 11))
    for z in range(z0, z1 + 1):
        wb.put_collapsible((x0 - 1, 80, z), "andesite", "up", up_depths_ew(2, 11))
        wb.put_collapsible((x1 + 1, 80, z), "andesite", "up", up_depths_ew(11, 2))
    # East living room exterior south plinth (east of porch!)
    for x in range(-4016, x1 + 1):
        wb.put_collapsible((x, 80, z1 + 1), "andesite", "up", up_depths_ns(11, 2))

    # 4C. Windows with Timber Lintels & Weathered Shutters (Intact Glazed Casements & Generous Daylight!)
    # South Living Room 3-block casement window: X=-4015..-4013, Z=3283, Y=81..82 (all 6 panes intact!)
    for wx in range(-4015, -4012):
        wb.set_block(wx, 80, z1, "stone_bricks")
        wb.set_block(wx, 83, z1, "spruce_wood", axis="x")
        put_glass_pane(wb, wx, 81, z1, "x")
        put_glass_pane(wb, wx, 82, z1, "x")
    # Decorative exterior wooden shutters flanking south living window
    for wy in (81, 82):
        wb.put_collapsible((-4016, wy, z1 + 1), "spruce_planks", "north", (3, 3, 3, 3))
        wb.put_collapsible((-4012, wy, z1 + 1), "spruce_planks", "north", (3, 3, 3, 3))

    # West Mudroom window overlooking arriving forest track: X=-4024, Z=3277..3279, Y=81..82
    for wz in range(3277, 3280):
        wb.set_block(x0, 80, wz, "stone_bricks")
        wb.set_block(x0, 83, wz, "spruce_wood", axis="z")
        put_glass_pane(wb, x0, 81, wz, "z")
        put_glass_pane(wb, x0, 82, wz, "z")

    # East Living Room forester's study window (generous 3-block casement over map desk Z=3277..3279!)
    for wz in range(3277, 3280):
        wb.set_block(x1, 80, wz, "stone_bricks")
        wb.set_block(x1, 83, wz, "spruce_wood", axis="z")
        put_glass_pane(wb, x1, 81, wz, "z")
        put_glass_pane(wb, x1, 82, wz, "z")

    # North facade twin windows: Mudroom (-4021..-4020) & Living Room (-4012..-4011), Y=81..82
    for wx in (-4021, -4020, -4012, -4011):
        wb.set_block(wx, 80, z0, "stone_bricks")
        wb.set_block(wx, 83, z0, "spruce_wood", axis="x")
        put_glass_pane(wb, wx, 81, z0, "x")
        put_glass_pane(wb, wx, 82, z0, "x")

    # 4D. Wide Unobstructed Exterior Entry Doorway (with REAL open hinged oak_door leaves!) & Interior Doorway!
    #     2-block double entryway X=-4021..-4020, Z=3283, Y=80..81 flanked by solid spruce_wood jambs at X=-4022 & -4019!
    wb.fill(-4021, -4020, 80, 81, z1, z1, "air")
    for y in (80, 81, 82):
        wb.set_block(-4022, y, z1, "spruce_wood", axis="y")
        wb.set_block(-4019, y, z1, "spruce_wood", axis="y")
    for x in range(-4022, -4018):
        wb.set_block(x, 82, z1, "spruce_wood", axis="x")
        wb.set_block(x, 83, z1, "spruce_wood", axis="x")
    # Real open hinged oak_door double leaves: west leaf hinged flush on X=-4022 jamb, east leaf hinged flush on X=-4019 jamb!
    wb.set_block(-4021, 80, z1, "oak_door", facing="north", half="lower", hinge="left", open="true", powered="false")
    wb.set_block(-4021, 81, z1, "oak_door", facing="north", half="upper", hinge="left", open="true", powered="false")
    wb.set_block(-4020, 80, z1, "oak_door", facing="north", half="lower", hinge="right", open="true", powered="false")
    wb.set_block(-4020, 81, z1, "oak_door", facing="north", half="upper", hinge="right", open="true", powered="false")

    # Interior Partition Wall at X=-4018 (Z=3274..3282, Y=80..83) — cohesive Soviet plaster (NO stripes!)
    for z in range(z0 + 1, z1):
        for y in range(80, 84):
            if y == 80:
                wb.set_block(part_x, y, z, "spruce_planks")
            elif y == 81:
                wb.set_block(part_x, y, z, "yellow_terracotta")
            else:
                wb.set_block(part_x, y, z, "white_concrete")

    # WIDE 3-BLOCK UNOBSTRUCTED INTERIOR DOORWAY: X=-4018, Z=3277..3279, Y=80..82!
    wb.fill(part_x, part_x, 80, 82, 3277, 3279, "air")
    for y in (80, 81, 82):
        wb.set_block(part_x, y, 3276, "spruce_wood", axis="y")
        wb.set_block(part_x, y, 3280, "spruce_wood", axis="y")
    for z in range(3276, 3281):
        wb.set_block(part_x, 83, z, "spruce_wood", axis="z")

    # 4E. Interior Ceiling Deck (Y=84 = full 4.0m clearance!) + E-W Monolithic FramedBlocks Timber Beams!
    #     Every haunch terminates cleanly into a solid masonry/partition wall (ZERO FLOATING_HAUNCH_EDGE!).
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            wb.set_block(x, 84, z, "spruce_planks")
    # Mudroom E-W beam along Z=3280 (leaves Z=3274..3279 north/center ceiling open for fuse-box cable!)
    wb.build_monolithic_beam(
        axis="x", span_min=-4023, span_max=-4019, cross_coord=3280, y_beam=83, material="spruce_wood", depth=6
    )
    # Living Room E-W beams along Z=3276 & Z=3280 (framing central lighting & cable spine Z=3278 cleanly!)
    for bz in (3276, 3280):
        wb.build_monolithic_beam(
            axis="x", span_min=-4017, span_max=-4010, cross_coord=bz, y_beam=83, material="spruce_wood", depth=6
        )

    # 4F. Built-in Russian Masonry Stove («Русская печь») flush against Partition Wall (X=-4017..-4015, Z=3274..3275)
    #     Authentic recessed masonry firebox with dark cast-iron damper door (ZERO modern white furnace!)
    for x in (-4017, -4016, -4015):
        for z in (3274, 3275):
            wb.set_block(x, 80, z, "bricks" if (x + z) % 2 == 0 else "cracked_stone_bricks")
            if x == -4016 and z == 3275:
                # Authentic cast-iron Russian stove firebox mouth flush in dark soot recess!
                wb.set_block(x, 81, z, "iron_trapdoor", facing="south", half="bottom", open="true", powered="false", waterlogged="false")
            elif x == -4016 and z == 3274:
                wb.set_block(x, 81, z, "clay")
            else:
                wb.set_block(x, 81, z, "white_concrete" if z == 3275 else "bricks")
            if x == -4016 and z == 3275:
                wb.put_collapsible((x, 82, z), "andesite", "down", (10, 10, 10, 10))
            else:
                wb.set_block(x, 82, z, "white_concrete" if (x + z) % 3 != 0 else "yellow_concrete")
            if z == 3274:
                wb.set_block(x, 83, z, "white_concrete" if x == -4016 else "bricks")
            elif x == -4016:
                wb.put_collapsible((x, 83, z), "white_concrete", "up", up_depths_ns(14, 4))

    # 4G. ONE Unified Thin FramedBlocks Pitched Slate/Metal Gable Roof (E-W Ridge Z=3278, Y=84..87)
    #     Cohesive dark weathered standing-seam sheet runs (ZERO diagonal checkerboard polka-dots!)
    for x in range(x0 - 1, x1 + 2):
        # Standing-seam sheet runs constant down each slope (dark rusty metal + subtle repaired grey sheet bays)
        is_repair_bay_n = (-4019 <= x <= -4018) or (-4012 <= x <= -4011)
        is_repair_bay_s = (-4022 <= x <= -4021) or (-4011 <= x <= -4010)
        for side in (-1, 1):
            for dz in range(0, 7):
                z = (3272 + dz) if side == -1 else (3284 - dz)
                if dz == 6 and side == 1:
                    continue
                if side == -1 and is_repair_bay_n and 1 <= dz <= 4:
                    mat = "cyan_terracotta"
                elif side == 1 and is_repair_bay_s and 1 <= dz <= 3:
                    mat = "cyan_terracotta"
                elif x % 3 == 0:
                    mat = "terracotta"  # warm dark weathered rusty sheet seam!
                else:
                    mat = "nether_bricks"  # primary dark Soviet slate/metal sheet!
                if dz == 6:
                    wb.set_block(x, 86, 3278, "spruce_wood", axis="x")
                    wb.put_collapsible((x, 87, 3278), "nether_bricks", "up", (6, 6, 6, 6))
                else:
                    y_base = 84 + (dz // 2)
                    if dz % 2 == 0:
                        d_out = 2 if dz == 0 else 0
                        d_in = 8
                        depths_top = up_depths_ns(d_out, d_in) if side == -1 else up_depths_ns(d_in, d_out)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
                        if dz > 0 and (y_base - 1 >= 85 or x in (x0 - 1, x1 + 1)):
                            depths_bot = down_depths_ns(16, 8) if side == -1 else down_depths_ns(8, 16)
                            wb.put_collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                    else:
                        depths_top = up_depths_ns(8, 16) if side == -1 else up_depths_ns(16, 8)
                        wb.put_collapsible((x, y_base, z), mat, "up", depths_top)
                        if dz > 1 and (y_base - 1 >= 85 or x in (x0 - 1, x1 + 1)):
                            depths_bot = down_depths_ns(8, 0) if side == -1 else down_depths_ns(0, 8)
                            wb.put_collapsible((x, y_base - 1, z), mat, "down", depths_bot)

    # 100% Sealed Weathered Timber Gable Triangles at West (X=-4024) & East (X=-4009)
    for gx in (x0, x1):
        for side in (-1, 1):
            for dz in range(1, 6):
                z = (3272 + dz) if side == -1 else (3284 - dz)
                y_max = 83 + ((dz + 1) // 2)
                for y in range(84, y_max + 1):
                    if wb.name((gx, y, z)) != FRAME:
                        wb.set_block(gx, y, z, "spruce_planks")
        wb.set_block(gx, 84, 3278, "spruce_planks")
        wb.set_block(gx, 85, 3278, "dropper", facing="west" if gx == x0 else "east", triggered="false")
        wb.set_block(gx, 86, 3278, "spruce_wood", axis="x")

    # 4H. Projecting South Gable Attic Dormer («Слуховое окно») at X=-4015..-4013, Z=3279..3282!
    for z in (3280, 3281, 3282):
        for y in (85, 86):
            wb.set_block(-4015, y, z, "spruce_wood" if z == 3282 else "spruce_planks", **({"axis": "y"} if z == 3282 else {}))
            wb.set_block(-4013, y, z, "spruce_wood" if z == 3282 else "spruce_planks", **({"axis": "y"} if z == 3282 else {}))
    wb.set_block(-4014, 85, 3282, "spruce_planks")
    put_glass_pane(wb, -4014, 86, 3282, "x")
    wb.set_block(-4014, 85, 3281, "air")
    wb.set_block(-4014, 86, 3281, "air")
    wb.set_block(-4014, 85, 3280, "spruce_planks")
    wb.set_block(-4014, 86, 3280, "spruce_planks")
    for z in range(3279, 3284):
        wb.put_collapsible((-4015, 87, z), "nether_bricks", "up", up_depths_ew(2, 11))
        wb.put_collapsible((-4013, 87, z), "nether_bricks", "up", up_depths_ew(11, 2))
        wb.put_collapsible((-4014, 87, z), "nether_bricks", "up", (14, 14, 14, 14))
    wb.put_collapsible((-4014, 87, 3278), "nether_bricks", "up", (14, 14, 14, 14))

    # 4I. Weathered Red-Brick Russian Stove Chimney rising directly above stove (X=-4016, Z=3274..3275, Y=84..89)
    for y in range(84, 90):
        wb.set_block(-4016, y, 3275, "bricks" if y != 87 else "cracked_stone_bricks")
        wb.set_block(-4016, y, 3274, "cracked_stone_bricks" if y == 86 else "bricks")
    wb.put_collapsible((-4016, 90, 3275), "stone_bricks", "up", (5, 5, 5, 5))
    wb.put_collapsible((-4016, 90, 3274), "stone_bricks", "up", (5, 5, 5, 5))

    # 4J. Roofed Wooden Front Porch («Крыльцо-веранда») facing South onto Courtyard & West Road!
    #     Sleek grounded framed_post (spruce_wood camo) columns — refined open rural porch!
    for x in range(-4025, -4016):
        for z in range(3284, 3287):
            wb.set_block(x, 78, z, "stone_bricks")
            wb.set_block(x, 79, z, "spruce_planks")
    for px in (-4025, -4023, -4019, -4017):
        for y in (80, 81, 82):
            put_framed_post(wb, (px, y, 3286), "spruce_wood", axis="y")
    put_spruce_fence(wb, -4024, 80, 3286, e=True, w=True)
    put_spruce_fence(wb, -4018, 80, 3286, e=True, w=True)
    for z in (3284, 3285):
        put_spruce_fence(wb, -4025, 80, z, n=True, s=True)
        put_spruce_fence(wb, -4017, 80, z, n=True, s=True)
    # Cohesive dark metal porch lean-to roof (ZERO bright stripes!)
    for x in range(-4025, -4016):
        mat_p = "terracotta" if x in (-4023, -4020, -4018) else "nether_bricks"
        wb.put_collapsible((x, 83, 3284), mat_p, "up", up_depths_ns(14, 10))
        wb.put_collapsible((x, 83, 3285), mat_p, "up", up_depths_ns(10, 6))
        wb.put_collapsible((x, 83, 3286), mat_p, "up", up_depths_ns(6, 2))

    # 4K. ONE Single Continuous Unbroken raidpack:bunker_cable Electrical Circuit (ZERO dead ends, ZERO air gaps!)
    #     Full-height 2.0m electrical cabinet dian_xiang_9@(-4019, 80, 3274) reaches Y=82.00 flush ->
    #     vertical wall riser (-4019, 82..83, 3274) -> ceiling spine Z=3278 ->
    #     Mudroom deng_1@(-4021, 83, 3278) & Living Room deng_1@(-4013, 83, 3278) (terminates cleanly at lamp!)
    wb.route_bunker_cable((-4019, 82, 3274), (-4019, 83, 3274), mount="wall_north", require_min_len=2)
    wb.route_bunker_cable((-4019, 83, 3275), (-4019, 83, 3278), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-4020, 83, 3278), (-4019, 83, 3278), mount="ceiling", require_min_len=2)
    wb.set_block(part_x, 83, 3278, "air")  # neat cable pass-through bore at top of partition!
    wb.route_bunker_cable((-4018, 83, 3278), (-4014, 83, 3278), mount="ceiling", require_min_len=3)

    ok_l1 = wb.place_prop("deng_1", (-4021, 83, 3278), "south", role="Светильник прихожей дома лесника", group="Дом лесника S15", allow_floating=True)
    ok_l2 = wb.place_prop("deng_1", (-4013, 83, 3278), "south", role="Светильник горницы дома лесника", group="Дом лесника S15", allow_floating=True)
    assert ok_l1 and ok_l2, f"Critical ceiling deng_1 dropped: mudroom={ok_l1}, living={ok_l2}"


# =============================================================================
# PHASE 5: COURTYARD STRUCTURES — COVERED TIMBER WELLHEAD, WOODSHED & RUSTIC FENCES
# =============================================================================

def build_courtyard_structures(wb: StudioWorkbench):
    # 5A. Covered Timber Village Wellhead («Колодец с навесом») at X=-4013..-4011, Z=3288..3290
    wx0, wx1, wz0, wz1 = -4013, -4011, 3288, 3290
    cx, cz = -4012, 3289
    # Deep water shaft down to Y=76
    wb.set_block(cx, 76, cz, "cobblestone")
    wb.set_block(cx, 77, cz, "water", level="0")
    wb.set_block(cx, 78, cz, "water", level="0")
    wb.set_block(cx, 79, cz, "air")
    wb.set_block(cx, 80, cz, "air")
    for x in range(wx0, wx1 + 1):
        for z in range(wz0, wz1 + 1):
            if x == cx and z == cz:
                continue
            for y in (77, 78, 79):
                wb.set_block(x, y, z, "cobblestone")
            # Curbing rim at Y=80 with beveled corners
            if x in (wx0, wx1) and z in (wz0, wz1):
                wb.put_collapsible((x, 80, z), "mossy_cobblestone", "up", (12, 12, 12, 12))
            else:
                wb.set_block(x, 80, z, "cobblestone" if (x + z) % 2 == 0 else "mossy_cobblestone")
    # Two sleek grounded framed_post (spruce_wood camo) well posts + horizontal windlass + iron_bars drop (ZERO chain!)
    for px in (wx0, wx1):
        put_framed_post(wb, (px, 81, cz), "spruce_wood", axis="y")
        put_framed_post(wb, (px, 82, cz), "spruce_wood", axis="y")
    put_framed_post(wb, (cx, 82, cz), "spruce_wood", axis="x")  # horizontal wooden windlass roller
    put_iron_bar(wb, cx, 81, cz)  # vertical iron winch rod (NO minecraft:chain!)
    # Pitched FramedBlocks timber-shingle well hood (Y=83..84)
    for x in range(wx0, wx1 + 1):
        wb.put_collapsible((x, 83, wz0), "spruce_planks", "up", up_depths_ns(2, 12))
        wb.put_collapsible((x, 83, wz1), "spruce_planks", "up", up_depths_ns(12, 2))
        wb.put_collapsible((x, 83, cz), "spruce_planks", "down", (6, 6, 6, 6))
        wb.put_collapsible((x, 84, cz), "nether_bricks", "up", (6, 6, 6, 6))

    # 5B. Sloped Firewood Woodshed / Lean-To («Дровник») on East Yard Edge (X=-4008..-4004, Z=3291..3296)
    #     2-block-wide walkable floor X=-4007..-4006 inside (ZERO 1-block pinch!) + cohesive dark metal roof!
    for x in range(-4008, -4003):
        for z in range(3291, 3297):
            wb.set_block(x, 78, z, "dirt")
            wb.set_block(x, 79, z, "coarse_dirt" if x <= -4006 else "spruce_planks")
    for pz in (3291, 3296):
        for y in (80, 81, 82):
            wb.set_block(-4008, y, pz, "spruce_wood", axis="y")
    for z in range(3291, 3297):
        for y in (80, 81):
            wb.set_block(-4004, y, z, "spruce_wood" if z in (3291, 3296) else "spruce_planks", **({"axis": "y"} if z in (3291, 3296) else {}))
    for x in (-4007, -4006, -4005):
        wb.set_block(x, 80, 3296, "spruce_planks")
        wb.set_block(x, 81, 3296, "spruce_planks")
    for z in range(3291, 3297):
        mat_w = "terracotta" if z in (3293, 3294) else "nether_bricks"
        wb.put_collapsible((-4008, 83, z), mat_w, "up", up_depths_ew(10, 5))
        wb.put_collapsible((-4007, 83, z), mat_w, "up", up_depths_ew(5, 0))
        wb.put_collapsible((-4007, 82, z), "spruce_planks", "down", (4, 4, 4, 4))
        wb.put_collapsible((-4006, 82, z), mat_w, "up", up_depths_ew(16, 12))
        wb.put_collapsible((-4005, 82, z), mat_w, "up", up_depths_ew(12, 7))
        wb.put_collapsible((-4004, 82, z), mat_w, "up", up_depths_ew(7, 2))
    # Neatly stacked spruce_wood firewood logs tucked along back wall inside woodshed!
    for z in range(3292, 3296):
        wb.set_block(-4005, 80, z, "spruce_wood", axis="z")
        if z in (3293, 3294, 3295):
            wb.put_collapsible((-4005, 81, z), "spruce_wood", "up", (10, 10, 10, 10))

    # 5C. Grounded spruce_wood Log Benches flanking the ONE Courtyard Hunter's Campfire (-4018, 80, 3291)
    wb.set_block(-4020, 80, 3290, "spruce_wood", axis="z")
    wb.set_block(-4020, 80, 3291, "spruce_wood", axis="z")
    wb.set_block(-4018, 80, 3293, "spruce_wood", axis="x")
    wb.set_block(-4017, 80, 3293, "spruce_wood", axis="x")

    # 5D. Broken Rustic Timber Fence framing Road Entry & Yard Edge (WIDE 7-block road entry Z=3286..3292!)
    fence_runs: list[list[tuple[int, int]]] = [
        # North road verge approaching hamlet (Z=3285)
        [(x, 3285) for x in range(-4034, -4026)],
        # South road verge approaching hamlet (Z=3293) + tying cleanly into S16 NW barn corner (ZERO 1-block alley!)
        [(x, 3293) for x in range(-4034, -4026)],
        [(-4027, z) for z in range(3293, 3298)],
        [(-4027, 3297), (-4026, 3297)],
        # North-east yard corner fence (flanking well & east footpath without blocking Z=3285..3290!)
        [(x, 3284) for x in range(-4008, -4003)],
    ]
    fence_set: set[tuple[int, int]] = set()
    post_set: set[tuple[int, int]] = set()
    for run in fence_runs:
        post_set.add(run[0])
        post_set.add(run[-1])
        for pt in run:
            fence_set.add(pt)

    for x, z in sorted(fence_set):
        gy, _ = orig_ground_cell(wb.view, x, z)
        fy = 80 if (-4028 <= x <= -4004 and 3272 <= z <= 3298) else (gy + 1)
        if not wb.in_bounds((x, fy, z)) or wb.name((x, fy, z)) not in AIR | PLANTS:
            continue
        if (x, z) in post_set:
            put_framed_post(wb, (x, fy, z), "spruce_wood", axis="y")
        else:
            # Rustic broken missing picket gaps for authentic Zone decay
            if det_hash(x, fy, z, 521) < 0.16:
                continue
            put_spruce_fence(
                wb, x, fy, z,
                n=(x, z - 1) in fence_set,
                s=(x, z + 1) in fence_set,
                e=(x + 1, z) in fence_set,
                w=(x - 1, z) in fence_set,
            )


# =============================================================================
# PHASE 6: S16 — CHARRED SOVIET BRICK BARN RUIN & COVERT HUNTER'S STASH
#          Exterior Walls X=-4025..-4014, Z=3297..3316 | Floor Y=79
# =============================================================================

def _add_brick_rubble_mound(
    wb: StudioWorkbench,
    cx: float,
    y_flr: int,
    cz: float,
    rx: float,
    rz: float,
    max_h: float,
    salt: int,
    skip_cells: set[tuple[int, int]] = (),
):
    """Organic 3D brick rubble slope using solid bricks + single-layer framed_collapsible_block caps."""
    for x in range(int(math.floor(cx - rx)), int(math.ceil(cx + rx)) + 1):
        for z in range(int(math.floor(cz - rz)), int(math.ceil(cz + rz)) + 1):
            if (x, z) in skip_cells:
                continue
            d = math.hypot((x - cx) / rx, (z - cz) / rz)
            if d > 1.0:
                continue
            h_f = max_h * (1.0 - d ** 1.3) + (det_hash(x, 0, z, salt) - 0.5) * 0.40
            if h_f <= 0.18:
                continue
            full_h = int(math.floor(h_f))
            frac = h_f - full_h
            for dy in range(full_h):
                mat = "bricks" if det_hash(x, dy, z, salt + 1) < 0.55 else "cracked_stone_bricks"
                wb.set_block(x, y_flr + dy, z, mat)
            if frac > 0.20:
                d_hi = max(3, min(14, int(frac * 16)))
                d_lo = max(2, d_hi - 5)
                # Slope gently away from mound center!
                d_w = d_hi if x >= cx else d_lo
                d_e = d_lo if x >= cx else d_hi
                d_n = d_hi if z >= cz else d_lo
                d_s = d_lo if z >= cz else d_hi
                depths = (
                    (d_w + d_n) // 2,
                    (d_w + d_s) // 2,
                    (d_e + d_s) // 2,
                    (d_e + d_n) // 2,
                )
                mat = "bricks" if det_hash(x, 7, z, salt) < 0.55 else "cobblestone"
                wb.put_collapsible((x, y_flr + full_h, z), mat, "up", depths)


def build_s16_charred_barn_ruin(wb: StudioWorkbench):
    x0, x1 = -4025, -4014
    z0, z1 = 3297, 3316

    # 6A. Cracked Barn Concrete / Cobble / Soot-Stained Floor (Y=79) — coherent patches, ZERO checkerboard!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wb.set_block(x, 78, z, "stone_bricks")
            h = det_hash(x, 79, z, 601)
            wave = math.sin(x * 0.30 + z * 0.22)
            under_roof = (-4019 <= x <= -4014 and 3297 <= z <= 3305)
            in_driveway = (-4021 <= x <= -4018 and 3297 <= z <= 3304)
            if under_roof:
                # Dry shelter concrete floor under surviving NE roofed stash bay
                wb.set_block(x, 79, z, "smooth_stone" if wave < 0.35 else "cobblestone")
            elif in_driveway:
                wb.set_block(x, 79, z, "cobblestone" if h < 0.55 else "coarse_dirt")
            elif wave > 0.45:
                # Coherent soot-darkened / charred damp clay patch where roof collapsed!
                wb.set_block(x, 79, z, "clay" if h < 0.72 else "netherrack")
            elif wave < -0.35:
                wb.set_block(x, 79, z, "coarse_dirt" if h < 0.65 else "mossy_cobblestone")
            else:
                wb.set_block(x, 79, z, "cobblestone" if h < 0.60 else "stone")

    # 6B. Variable-Height Broken Soviet Brick Perimeter Walls!
    #     Surviving NE roofed corner stands full 4.0m (Y=80..83); west & south crumble organically!
    def wall_brick(x: int, y: int, z: int) -> str:
        h = det_hash(x + y * 7, y, z * 5, 613)
        if y == 80:
            return "andesite" if h < 0.45 else "bricks"
        if h < 0.48:
            return "bricks"
        if h < 0.76:
            return "cracked_stone_bricks"
        if h < 0.90:
            return "gold_ore"  # ochre aged Soviet brick variation!
        return "andesite"  # fire-charred scorch streak!

    # North front wall (Z=3297): wide 4-block open barn portal X=-4021..-4018, Y=80..83!
    north_h = {
        -4025: 83, -4024: 83, -4023: 82, -4022: 83,
        -4017: 83, -4016: 83, -4015: 83, -4014: 83,
    }
    for x, top_y in north_h.items():
        for y in range(80, top_y + 1):
            wb.set_block(x, y, z0, wall_brick(x, y, z0))
    # Charred timber portal jambs & broken lintel across drive-in opening X=-4021..-4018
    for y in (80, 81, 82):
        wb.set_block(-4022, y, z0, "spruce_wood", axis="y")
        wb.set_block(-4017, y, z0, "spruce_wood", axis="y")
    for x in (-4019, -4018, -4017):
        wb.set_block(x, 83, z0, "spruce_wood", axis="x")  # intact east half of lintel
    wb.set_block(-4022, 83, z0, "spruce_wood", axis="x")
    put_framed_post(wb, (-4021, 83, z0), "spruce_wood", axis="x")  # snapped charred lintel stub!
    # Half-hanging weathered timber barn door leaf on east jamb (outside Z=3296, clear of gate!)
    for y in (80, 81, 82):
        wb.put_collapsible((-4017, y, 3296), "spruce_planks", "east", (3, 3, 3, 3))

    # West brick wall (X=-4025, Z=3298..3316): crumbling cleanly with 100% supported piers & lintels!
    #   - Full-height piers at Z=3301 & Z=3304 (Y=83) solidly carry the charred window lintel at Z=3302..3303!
    #   - Crumbled open west gap at Z=3311..3312 (ZERO floating brick above air!)
    west_h = {
        3298: 83, 3299: 83, 3300: 82, 3301: 83, 3302: 83, 3303: 83, 3304: 83,
        3305: 81, 3306: 80, 3307: 80, 3308: 81, 3309: 82, 3310: 82, 3311: 81,
        3312: 80, 3313: 81, 3314: 81, 3315: 82, 3316: 82,
    }
    for z, top_y in west_h.items():
        for y in range(80, top_y + 1):
            wb.set_block(x0, y, z, wall_brick(x0, y, z))
        # Crumble-bevel crests ONLY where grounded squarely on full solid masonry below (ZERO floating wedges!)
        if top_y in (81, 82) and z in (3300, 3305, 3313):
            wb.put_collapsible((x0, top_y + 1, z), "bricks", "up", up_depths_ns(10, 3) if z % 2 == 0 else up_depths_ns(3, 10))
    # Shattered west barn window Z=3302..3303 with fully supported charred spruce_wood lintel resting on Z=3301 & 3304 piers!
    for wz in (3302, 3303):
        wb.set_block(x0, 83, wz, "spruce_wood", axis="z")
        wb.set_block(x0, 82, wz, "air")
        put_iron_bar(wb, x0, 81, wz, n=(wz == 3303), s=(wz == 3302))
    # Crumbled open southern west window notch at Z=3311 (solid sill at Y=80, single iron bar stub at Y=81 — ZERO floating brick!)
    put_iron_bar(wb, x0, 81, 3311, n=True)

    # East brick wall (X=-4014, Z=3298..3316):
    #   - Intact full height Y=80..83 across surviving NE stash corner (Z=3298..3305)!
    #   - Dramatic open EAST WALL BREACH at Z=3307..3310 (walkable sightline & exit toward Rift trail!)
    #   - Jagged ruin south of breach (Z=3311..3316)
    east_h = {
        3298: 83, 3299: 83, 3300: 83, 3301: 83, 3302: 83, 3303: 83, 3304: 83, 3305: 83,
        3306: 81,
        # 3307..3310 = OPEN BREACH (height 0 above floor!)
        3311: 81, 3312: 82, 3313: 82, 3314: 81, 3315: 81, 3316: 82,
    }
    for z, top_y in east_h.items():
        for y in range(80, top_y + 1):
            wb.set_block(x1, y, z, wall_brick(x1, y, z))
        if z in (3306, 3311):
            wb.put_collapsible((x1, top_y + 1, z), "bricks", "up", up_depths_ns(12, 2) if z == 3306 else up_depths_ns(2, 12))
    # East lookout window inside covert stash bay overlooking east forest / Rift trail! (Z=3301..3302, Y=81..82)
    for wz in (3301, 3302):
        wb.set_block(x1, 83, wz, "spruce_wood", axis="z")
        wb.set_block(x1, 82, wz, "air")
        put_iron_bar(wb, x1, 81, wz, n=(wz == 3302), s=(wz == 3301))

    # South ruined gable wall (Z=3316, X=-4024..-4015): dramatic jagged burnt collapse (Y=81..82)!
    south_h = {
        -4024: 82, -4023: 82, -4022: 81, -4021: 81, -4020: 81,
        -4019: 81, -4018: 81, -4017: 82, -4016: 82, -4015: 82,
    }
    for x, top_y in south_h.items():
        for y in range(80, top_y + 1):
            wb.set_block(x, y, z1, wall_brick(x, y, z1))
        if x in (-4022, -4018):
            wb.put_collapsible((x, top_y + 1, z1), "cracked_stone_bricks", "up", up_depths_ew(10, 3) if x == -4022 else up_depths_ew(3, 10))

    # 6C. Sole Surviving Pitched Roofed Corner (NE Stash Bay: X=-4019..-4013, Z=3297..3305)
    #     Cleanly grounded on East brick wall (X=-4014) + interior spruce_wood posts (X=-4019, Z=3301 & 3305)
    #     + structural timber tie-beam at the south cut edge (Z=3305) — ZERO cantilevered stubs!
    for pz in (3301, 3305):
        for y in range(80, 86):
            wb.set_block(-4019, y, pz, "spruce_wood", axis="y")
    # South cut-edge timber end-frame beam spanning solidly from ridge post (-4019) to East brick wall (-4014)
    for x in range(-4018, -4014):
        wb.set_block(x, 84, 3305, "spruce_wood", axis="x")
    # North gable support beam over east portal edge (-4019..-4014, Z=3297)
    for x in range(-4019, -4013):
        wb.set_block(x, 84, z0, "spruce_planks" if x >= -4017 else "spruce_wood", **({} if x >= -4017 else {"axis": "x"}))
    for x in range(-4019, -4015):
        wb.set_block(x, 85, z0, "spruce_planks")
    wb.set_block(-4019, 85, z0, "spruce_wood", axis="y")
    # Main ridge timber beam terminating flush at grounded post Z=3305 (ZERO cantilevered stub at Z=3306!)
    for z in range(3297, 3306):
        wb.set_block(-4019, 86, z, "spruce_wood", axis="z")

    # Continuous pitched FramedBlocks corrugated metal roof shedding East (X=-4019 -> X=-4013, Z=3296..3305)
    # Cohesive dark rusted steel sheets (ZERO zebra stripes, ZERO dangling west overhang stubs!)
    for z in range(3296, 3306):
        mat_r = "terracotta" if z in (3302, 3303, 3304) else ("cyan_terracotta" if z == 3298 else "nether_bricks")
        wb.put_collapsible((-4013, 84, z), mat_r, "up", up_depths_ew(8, 2))
        wb.put_collapsible((-4014, 84, z), mat_r, "up", up_depths_ew(16, 8))
        wb.put_collapsible((-4015, 85, z), mat_r, "up", up_depths_ew(8, 0))
        wb.put_collapsible((-4015, 84, z), mat_r, "down", down_depths_ew(8, 16))
        wb.put_collapsible((-4016, 85, z), mat_r, "up", up_depths_ew(16, 8))
        if z < 3305:
            wb.put_collapsible((-4016, 84, z), mat_r, "down", down_depths_ew(0, 8))
        wb.put_collapsible((-4017, 86, z), mat_r, "up", up_depths_ew(8, 0))
        wb.put_collapsible((-4017, 85, z), mat_r, "down", down_depths_ew(8, 16))
        wb.put_collapsible((-4018, 86, z), mat_r, "up", up_depths_ew(16, 8))
        wb.put_collapsible((-4018, 85, z), mat_r, "down", down_depths_ew(0, 8))
        wb.put_collapsible((-4019, 87, z), "nether_bricks", "up", (6, 6, 6, 6))

    # 6D. Natural 3D Brick Rubble Slopes & 100% SOLID-BACKED Fallen Rafters + Torn Corrugated Sheets!
    #     Every single sloped block sits directly on a FULL solid brick block at Y-1 (ZERO air gaps!)
    walk_keep = {(x, z) for x in range(-4021, -4016) for z in range(3297, 3312)}
    walk_keep |= {(x, z) for x in range(-4018, -4013) for z in range(3306, 3311)}

    # Mound 1: Collapsed West Brick Wall Rubble (X=-4024..-4022, Z=3305..3310)
    _add_brick_rubble_mound(wb, -4024.0, 80, 3307.5, rx=2.6, rz=3.0, max_h=2.0, salt=641, skip_cells=walk_keep)
    # Mound 2: Collapsed South Gable Brick Rubble (X=-4023..-4016, Z=3313..3315)
    _add_brick_rubble_mound(wb, -4019.5, 80, 3315.0, rx=4.2, rz=2.4, max_h=2.0, salt=653, skip_cells=walk_keep)

    # Fallen angled charred rafters & torn corrugated roof sheets — 100% GROUNDED on full-block masonry!
    # 1) West rubble mound collapse: solid brick core at Y=80 (+ Y=81 under high end), sloped rafter & sheet directly on top!
    wb.set_block(-4024, 80, 3306, "bricks")
    wb.set_block(-4024, 81, 3306, "cracked_stone_bricks")
    wb.put_collapsible((-4024, 82, 3306), "spruce_wood", "up", up_depths_ew(14, 6))
    wb.set_block(-4023, 80, 3306, "bricks")
    wb.put_collapsible((-4023, 81, 3306), "spruce_wood", "up", up_depths_ew(14, 4))
    wb.set_block(-4023, 80, 3307, "cracked_stone_bricks")
    wb.put_collapsible((-4023, 81, 3307), "nether_bricks", "up", up_depths_ew(12, 4))
    wb.put_collapsible((-4022, 80, 3307), "nether_bricks", "up", up_depths_ew(10, 2))
    # 2) South rubble mound collapse: solid brick core at Y=80 (+ Y=81 under high end), ZERO air gaps under Y=82!
    wb.set_block(-4021, 80, 3315, "bricks")
    wb.set_block(-4021, 81, 3315, "cracked_stone_bricks")
    wb.put_collapsible((-4021, 82, 3315), "spruce_wood", "up", up_depths_ns(4, 14))
    wb.set_block(-4021, 80, 3314, "bricks")
    wb.put_collapsible((-4021, 81, 3314), "spruce_wood", "up", up_depths_ns(2, 10))
    wb.set_block(-4018, 80, 3315, "bricks")
    wb.set_block(-4018, 81, 3315, "bricks")
    wb.put_collapsible((-4018, 82, 3315), "cyan_terracotta", "up", up_depths_ns(3, 12))
    wb.set_block(-4018, 80, 3314, "cracked_stone_bricks")
    wb.put_collapsible((-4018, 81, 3314), "terracotta", "up", up_depths_ns(2, 9))
    wb.set_block(-4017, 80, 3314, "bricks")
    wb.put_collapsible((-4017, 81, 3314), "nether_bricks", "up", up_depths_ns(2, 10))
    # 3) Low grounded brick rubble pile at (-4022, 80, 3311) replacing bright-orange sfz_yiduizhuantou!
    wb.put_collapsible((-4022, 80, 3311), "bricks", "up", (10, 12, 5, 4))
    wb.put_collapsible((-4022, 80, 3312), "cobblestone", "up", (8, 5, 3, 5))


# =============================================================================
# PHASE 7: ROLE-LINKED ZCRAFT INTERIORS, COURTYARD, COVERT STASH & CLUTTER
#          (100% LayoutSolver verified, ZERO silently dropped props!)
# =============================================================================

def dress_all_props(wb: StudioWorkbench):
    dropped: list[str] = []

    with wb.create_solver() as solver:
        # -----------------------------------------------------------------
        # 1. HARD SPATIAL RESERVATIONS (Guarantees ZERO obstructed doorways/corridors!)
        # -----------------------------------------------------------------
        # S15 front porch 3-block center entry -> Mudroom -> 3-block interior doorway -> Living room core!
        solver.reserve_corridor(-4022, -4020, 80, 3277, 3287, height=3, label="s15_porch_and_mudroom_aisle")
        solver.reserve_corridor(-4021, -4013, 80, 3277, 3279, height=3, label="s15_interior_doorway_and_living_spine")
        # S16 barn 3-block drive-in corridor (X=-4021..-4019) & walk-in to east breach
        solver.reserve_corridor(-4021, -4019, 80, 3296, 3310, height=3, label="s16_barn_central_aisle")
        solver.reserve_corridor(-4018, -4014, 80, 3307, 3310, height=3, label="s16_east_breach_exit")

        def must_place(
            pid: str,
            pos: tuple[int, int, int],
            front: str,
            role: str,
            group: str,
            *,
            raw_facing: str | None = None,
            allow_tabletop: bool = False,
            allow_in_res: bool = False,
            require_front_clear: bool = True,
        ):
            item = solver.try_place_exact(
                pid,
                pos,
                desired_front=front,
                raw_facing=raw_facing,
                role=role,
                group=group,
                allow_tabletop=allow_tabletop,
                allow_in_reservation=allow_in_res,
                require_front_clear=require_front_clear,
            )
            if item is None:
                rej = solver.rejected[-1]["reason"] if solver.rejected else "unknown"
                dropped.append(f"{pid}@{pos}({front}) [{group}]: {rej}")
            return item

        # -----------------------------------------------------------------
        # 2. S15 ENTRY MUDROOM («Прихожая / Сени», X=-4023..-4019, Z=3274..3282, Y=80)
        # -----------------------------------------------------------------
        # Full 2.0m-tall electrical cabinet dian_xiang_9 flush against north wall -> top at Y=82.00 meets bunker_cable with 0.00m gap!
        must_place("dian_xiang_9", (-4019, 80, 3274), "south", "Силовой электрошкаф ввода проводки", "S15 Прихожая")
        # Wooden forester's coat/gear wardrobe against NW wall (proxies occupy -4023..-4022, 3274..3275)
        must_place("sfz_muyigui", (-4023, 80, 3275), "east", "Деревянный шкаф одежды лесника", "S15 Прихожая")
        # Mudroom supply crate tucked cleanly in SE corner against partition wall (clear of doorway!)
        must_place("sfz_cangkuxiangzi", (-4019, 80, 3281), "west", "Хозяйственный ящик прихожей", "S15 Прихожая", require_front_clear=False)
        # Compact SW mudroom corner gear & kindling (replaces bulky 2-block log step!)
        must_place("sfz_gongjuxiang", (-4023, 80, 3280), "east", "Ящик с пилой и топором", "S15 Прихожая", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4023, 80, 3281), "east", "Колотые щепки и растопка", "S15 Прихожая", require_front_clear=False)
        must_place("sfz_zhixiang", (-4023, 80, 3282), "east", "Коробка с хозприпасами у входа", "S15 Прихожая", require_front_clear=False)
        # Field pack, basket & folded cloak/boots tucked along North & West mudroom walls!
        must_place("sfz_lvsebeibao", (-4020, 80, 3274), "south", "Полевой рюкзак лесника", "S15 Прихожая", require_front_clear=False)
        must_place("sfz_dimiandeyifu", (-4020, 80, 3276), "south", "Плащ и сапоги у шкафа", "S15 Прихожая", require_front_clear=False)
        must_place("sfz_lanzi", (-4021, 80, 3274), "south", "Корзина для грибов/снаряжения", "S15 Прихожая", require_front_clear=False)
        # Mudroom floor clutter (off main doorway!)
        must_place("sfz_laji_4", (-4021, 80, 3276), "east", "Мусор и щепки у шкафа", "S15 Прихожая", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-4023, 80, 3279), "east", "Брошенная бутылка у окна", "S15 Прихожая", require_front_clear=False)

        # -----------------------------------------------------------------
        # 3. S15 MAIN LIVING ROOM («Горница лесника», X=-4017..-4010, Z=3274..3282, Y=80)
        # -----------------------------------------------------------------
        # A) Forester's Map & Radio Desk Group — PUSHED CLEANLY AGAINST EAST WINDOW WALL (X=-4010)!
        desk = must_place(
            "sfz_zhuozi_2", (-4010, 80, 3278), "west",
            "Картографический стол лесника у восточного окна", "S15 Горница",
            raw_facing="east", require_front_clear=False,
        )
        must_place("sfz_dengzi", (-4011, 80, 3278), "east", "Деревянный стул у стола лесника", "S15 Горница", require_front_clear=False)
        must_place("sfz_laoshishouyinji", (-4010, 81, 3278), "west", "Старый советский радиоприёмник", "S15 Горница", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_taidengai", (-4010, 81, 3279), "west", "Тёплая настольная лампа лесника", "S15 Горница", allow_tabletop=True, require_front_clear=False)

        # B) Rural Stove & Hearth Nook (aligned beside brick Russian stove — ZERO stray unaddressed chairs!)
        must_place("sfz_zaotai", (-4014, 80, 3274), "south", "Кухонная плита рядом с русской печью", "S15 Горница")

        # C) Provisions & Medical Storage along NE Wall (Z=3274..3275)
        must_place("sfz_huojiaman", (-4011, 80, 3274), "south", "Полка с припасами и консервами", "S15 Горница")
        must_place("sfz_yiliaoxiangzi", (-4010, 80, 3275), "west", "Походная аптечка лесника", "S15 Горница", require_front_clear=False)
        must_place("sfz_zhixiang", (-4012, 80, 3274), "south", "Коробка сухпайков", "S15 Горница", require_front_clear=False)

        # D) Forester's Bunk & Personal Gear (South Wall, clear of window & doorway!)
        must_place("sfz_mubanchuang_2", (-4011, 80, 3282), "north", "Деревянная койка лесника", "S15 Горница", raw_facing="west", require_front_clear=False)
        must_place("sfz_xiaowenjiangui", (-4014, 80, 3282), "north", "Прикроватная тумба с журналами обхода", "S15 Горница")
        must_place("sfz_heisebeibao", (-4013, 80, 3282), "north", "Рюкзак с припасами у койки", "S15 Горница", require_front_clear=False)
        # SW Living corner storage (behind partition, south of doorway)
        must_place("sfz_mutouxiangzi", (-4017, 80, 3282), "north", "Сундук со снаряжением", "S15 Горница", require_front_clear=False)
        must_place("sfz_baoxiangui", (-4016, 80, 3282), "north", "Малый сейф лесника", "S15 Горница")

        # E) Tasteful Living Room Floor Clutter (grouped by stove, desk & bed; center spine clear!)
        must_place("sfz_sanluodebaozhi", (-4013, 80, 3280), "south", "Старые газеты у койки и стола", "S15 Горница", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-4012, 80, 3276), "west", "Пустые консервы у плиты", "S15 Горница", require_front_clear=False)
        must_place("sfz_wenjian_33", (-4012, 80, 3279), "west", "Обронённые карты обхода у стола", "S15 Горница", require_front_clear=False)
        must_place("sfz_sanluodeshiwu", (-4015, 80, 3281), "north", "Остатки пайка у тумбы", "S15 Горница", require_front_clear=False)
        must_place("sfz_laji_3", (-4016, 80, 3276), "south", "Зола и сор у русской печи", "S15 Горница", require_front_clear=False)

        # -----------------------------------------------------------------
        # 4. S15 ROOFED FRONT PORCH & COURTYARD (Well, Woodshed, Campfire)
        # -----------------------------------------------------------------
        # Porch details (on West & East porch wings — 3-block center X=-4022..-4020 stays 100% open!)
        must_place("ban_deng_1", (-4024, 80, 3284), "south", "Деревянный стул на крыльце", "Двор хутора", require_front_clear=False)
        must_place("sfz_lajitong", (-4018, 80, 3284), "south", "Хозяйственный бак на крыльце", "Двор хутора", require_front_clear=False)
        must_place("sfz_lajidai", (-4017, 80, 3287), "south", "Мешок мусора у крыльца", "Двор хутора", require_front_clear=False)

        # Wellhead props (-4013..-4011, 3288..3290)
        must_place("sfz_zhuangmanshuilanzi", (-4010, 80, 3289), "east", "Полное ведро воды у колодца", "Двор хутора", require_front_clear=False)
        must_place("sfz_suliaop", (-4014, 80, 3289), "west", "Пластиковая бочка для воды у колодца", "Двор хутора", require_front_clear=False)

        # Woodshed lean-to props (X=-4009..-4007, Z=3292..3296, clear of back firewood logs at X=-4006!)
        must_place("sfz_mubandui", (-4009, 80, 3294), "west", "Штабель сухих досок у дровника", "Двор хутора", require_front_clear=False)
        must_place("sfz_youtong", (-4008, 80, 3292), "west", "Ржавая бочка у дровника", "Двор хутора", require_front_clear=False)

        # ONE Authentic Hunter's Campfire Site (-4018, 80, 3291) flanked by log benches!
        must_place("sfz_gouhuo", (-4018, 80, 3291), "south", "Охотничий костёр во дворе хутора", "Двор хутора", require_front_clear=False)
        must_place("sfz_lvsebeibao", (-4020, 80, 3292), "east", "Рюкзак охотника у бревна", "Двор хутора", require_front_clear=False)
        must_place("sfz_mutouxiangzi", (-4016, 80, 3293), "north", "Ящик припасов у костра", "Двор хутора", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-4019, 80, 3292), "north", "Консервные банки у костра", "Двор хутора", require_front_clear=False)
        must_place("sfz_laji_4", (-4017, 80, 3291), "south", "Обёртки и щепки у кострища", "Двор хутора", require_front_clear=False)
        # Rustic yard tire & barrel near west barn corner
        must_place("sfz_luntai", (-4025, 80, 3295), "north", "Старая тракторная шина у сарая", "Двор хутора", require_front_clear=False)
        must_place("sfz_laji", (-4023, 80, 3294), "east", "Дворовый сор у входа в сарай", "Двор хутора", require_front_clear=False)

        # -----------------------------------------------------------------
        # 5. S16 CHARRED BRICK BARN RUIN & COVERT HUNTER'S STASH (X=-4024..-4015, Z=3298..3315)
        # -----------------------------------------------------------------
        # A) Covert Hunter's Stash & Observation Nook under Surviving NE Roof (X=-4018..-4015, Z=3298..3305)!
        #    Wide 2-block walk-in entrance at X=-4018..-4016, Z=3299..3302; pallet barricade screens SW flank!
        must_place("wooden_tray_2", (-4018, 80, 3303), "west", "Поставленный на ребро поддон — укрытие схрона", "S16 Схрон в руине", raw_facing="west", require_front_clear=False)
        must_place("sfz_diancangbandui", (-4018, 80, 3305), "south", "Стопка поддонов, прикрывающая схрон", "S16 Схрон в руине", raw_facing="north", require_front_clear=False)
        #    ACTUALLY PLACED stash crates, weapon/ammo boxes, medkit, fuel barrel & observation pack!
        must_place("sfz_cangkuxiangzi", (-4015, 80, 3299), "west", "Скрытый складской ящик охотника #1", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_cangkuxiangzi", (-4015, 80, 3303), "west", "Скрытый складской ящик охотника #2", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_wuqimuxiang", (-4017, 80, 3298), "south", "Длинный оружейный ящик схрона", "S16 Схрон в руине", raw_facing="north", require_front_clear=False)
        must_place("sfz_csdanyaoxiang", (-4015, 80, 3301), "west", "Цинк с боеприпасами у окна наблюдения", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_yiliaoxiangzi", (-4017, 80, 3304), "north", "Полевая аптечка схрона", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_youtong", (-4015, 80, 3305), "west", "Ржавая бочка ГСМ в углу схрона", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-4016, 80, 3305), "north", "Канистра топлива схрона", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_heisebeibao", (-4016, 80, 3304), "north", "Запасной рюкзак наблюдателя", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-4017, 80, 3303), "north", "Следы перекуса наблюдателя", "S16 Схрон в руине", require_front_clear=False)
        must_place("sfz_laji_4", (-4017, 80, 3300), "south", "Упаковка и тряпки в схроне", "S16 Схрон в руине", require_front_clear=False)

        # B) Burnt NW Farm Barn Workshop Remnants (X=-4024..-4022, Z=3298..3304 — weathered crates, ZERO glossy dresser!)
        must_place("you_tong_1", (-4024, 80, 3299), "east", "Обгоревшие бочки ГСМ у западной стены", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_mutouxiangzi", (-4024, 80, 3302), "east", "Обгоревший хозяйственный ящик сарая", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_luntai_2", (-4022, 80, 3301), "east", "Старая шина в проходе сарая", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_gongjuxiang", (-4023, 80, 3298), "south", "Брошенный ящик инструментов сарая", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_laji_3", (-4023, 80, 3302), "east", "Зола и обгоревшая щепа у стены", "S16 Руина сарая", require_front_clear=False)

        # C) Collapsed Southern Barn Ruin Storytelling & Rubble Debris (Z=3306..3313 — ZERO bright-orange brick pile!)
        must_place("sfz_dishangsanluodezhuantou", (-4021, 80, 3311), "east", "Битый кирпич у южного завала", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-4022, 80, 3305), "south", "Битый кирпич под западным обвалом", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-4017, 80, 3311), "north", "Обломки кирпичной кладки у южного обвала", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4020, 80, 3309), "east", "Обгоревшие упавшие доски крыши", "S16 Руина сарая", allow_in_res=True, require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-4016, 80, 3309), "west", "Обломки стропил у восточного пролома", "S16 Руина сарая", allow_in_res=True, require_front_clear=False)
        must_place("sfz_daoxiadehongdengzi", (-4016, 80, 3312), "west", "Опрокинутый табурет в выгоревшей части", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_laji_5", (-4022, 80, 3304), "south", "Горелый мусор и щепа", "S16 Руина сарая", require_front_clear=False)
        must_place("sfz_laji_3", (-4020, 80, 3312), "north", "Пепел и обломки в южном пролёте", "S16 Руина сарая", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 8: HARD ENGINEERING, PURGE & SEAM ASSERTIONS
# =============================================================================

def assert_invariants(wb: StudioWorkbench):
    # 1. Assert ZERO legacy forbidden blocks survive anywhere inside ALLOWED_BOUNDS!
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(ALLOWED_BOUNDS[2], ALLOWED_BOUNDS[3] + 1):
                n = wb.name((x, y, z))
                assert n not in LEGACY_FORBIDDEN_BLOCKS, f"FORBIDDEN/LEGACY BLOCK SURVIVED at {(x, y, z)}: {n}"

    # 2. Assert main highway inside our western strip (X=-4108..-4104, Z=3282..3298) stays 100% open!
    for x in range(-4108, -4103):
        for z in range(3284, 3295):
            for y in (76, 77, 78, 79):
                n = wb.name((x, y, z))
                assert n in AIR | PLANTS, f"Highway obstructed at {(x, y, z)}: {n}"

    # 3. Assert East Seam handoff at X=-3961, Z=3262..3266 is clean coarse_dirt/podzol at Y=82 with clear air above!
    for z in range(3262, 3267):
        g = wb.name((-3961, 82, z))
        assert g in ("minecraft:coarse_dirt", "minecraft:podzol"), f"East seam mismatch at {(-3961, 82, z)}: {g}"
        for ay in (83, 84, 85):
            assert wb.name((-3961, ay, z)) in AIR, f"East seam blocked at {(-3961, ay, z)}: {wb.name((-3961, ay, z))}"

    # 4. Assert critical props & lights actually landed!
    counts = Counter(p["id"] for p in wb.prop_log)
    assert counts["deng_1"] == 2, f"Expected 2 deng_1 lights, got {counts['deng_1']}"
    assert counts["sfz_taidengai"] >= 1, "Missing sfz_taidengai desk lamp"
    assert counts["dian_xiang_9"] >= 1, "Missing dian_xiang_9 full-height electrical cabinet"
    assert counts["sfz_cangkuxiangzi"] >= 3, f"Expected >=3 sfz_cangkuxiangzi crates, got {counts['sfz_cangkuxiangzi']}"
    assert counts["sfz_gouhuo"] == 1, f"Expected exactly 1 outdoor campfire, got {counts['sfz_gouhuo']}"
    assert counts["sfz_wuqimuxiang"] >= 1, "Missing S16 stash weapon crate"
    assert counts["sfz_csdanyaoxiang"] >= 1, "Missing S16 stash ammo box"
    assert counts["sfz_yiliaoxiangzi"] >= 2, "Expected >=2 medkits (S15 + S16)"
    assert counts.get("sfz_yiduizhuantou", 0) == 0, "Bright-orange sfz_yiduizhuantou must not be placed!"
    assert counts.get("sfz_daoxiadeyigui", 0) == 0, "Glossy domestic dresser must not be placed in charred barn!"
    assert len(wb.prop_log) >= 48, f"Expected >=48 props placed, got {len(wb.prop_log)}"

    # 5. Assert S15 interior doorway (X=-4018, Z=3277..3279, Y=80..82) is 100% open air!
    for z in (3277, 3278, 3279):
        for y in (80, 81, 82):
            assert wb.name((-4018, y, z)) in AIR, f"S15 interior doorway blocked at {(-4018, y, z)}"

    # 6. HARD ASSERT: ZERO buried grass_block beneath any FramedBlocks ground slope in ALLOWED_BOUNDS!
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(75, 86):
                if wb.name((x, y, z)) == FRAME and wb.name((x, y - 1, z)) == "minecraft:grass_block":
                    be = wb.bes.get((x, y, z)) or wb.view.entities.get((x, y, z))
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "") if be else ""
                    if camo in ("minecraft:coarse_dirt", "minecraft:podzol", "minecraft:gravel", "minecraft:grass_block", "minecraft:dirt"):
                        raise AssertionError(f"Buried grass_block beneath terrain slope at {(x, y - 1, z)} (camo={camo})")

    # 7. HARD ASSERT: ZERO floating blocks, lintels, or stacked partial collapsible wedges in S16 ruin!
    for x in range(-4026, -4012):
        for z in range(3296, 3317):
            for y in range(80, 89):
                p = (x, y, z)
                n = wb.name(p)
                if n in AIR or n.startswith("zcraft_decorations:") or n == "minecraft:iron_bars":
                    continue
                # Roof zone (-4019..-4013, 3296..3305, Y>=84) is continuously supported on East wall + ridge posts + end beam
                in_roof = (-4019 <= x <= -4013 and 3296 <= z <= 3305 and y >= 84)
                if in_roof:
                    continue
                # Portal lintel (-4021..-4018, 83, 3297) & west window lintel (-4025, 83, 3302..3303) & east window lintel (-4014, 83, 3301..3302)
                is_supported_lintel = (
                    (z == 3297 and y == 83 and -4021 <= x <= -4018)
                    or (x == -4025 and y == 83 and z in (3302, 3303))
                    or (x == -4014 and y == 83 and z in (3301, 3302))
                    or (x == -4017 and z == 3296 and y in (80, 81, 82))  # hinged barn door leaf attached to -4017, 3297 jamb!
                )
                if is_supported_lintel:
                    # Verify lintel has solid horizontal flanking support on at least 1 side (and both sides for window lintels!)
                    if x in (-4025, -4014) and y == 83:
                        assert wb.name((x, 83, z - 1)) not in AIR or wb.name((x, 83, z + 1)) not in AIR
                    continue
                # Every other wall/rubble/fallen-rafter block in S16 MUST rest on a FULL solid block at Y-1 (ZERO air or partial FC gap!)
                below_n = wb.name((x, y - 1, z))
                assert below_n not in AIR and below_n != FRAME and not below_n.startswith("zcraft_decorations:") and below_n != "minecraft:iron_bars", (
                    f"S16 FLOATING/GAP BLOCK at {p} ({n}) above {below_n}!"
                )

    # 8. HARD ASSERT: ZERO orphan oak_leaves clusters inside ALLOWED_BOUNDS!
    oak_rem: set[tuple[int, int, int]] = set()
    for x in range(ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1] + 1):
        for z in range(ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5] + 1):
            for y in range(ALLOWED_BOUNDS[2], ALLOWED_BOUNDS[3] + 1):
                n = wb.name((x, y, z))
                if n in ("minecraft:oak_log", "minecraft:oak_leaves"):
                    oak_rem.add((x, y, z))
    vis_o: set[tuple[int, int, int]] = set()
    for p in oak_rem:
        if p in vis_o:
            continue
        comp = []
        has_log_or_border = False
        q = deque([p])
        vis_o.add(p)
        while q:
            cx, cy, cz = q.popleft()
            comp.append((cx, cy, cz))
            if wb.name((cx, cy, cz)) == "minecraft:oak_log":
                has_log_or_border = True
            if cx in (ALLOWED_BOUNDS[0], ALLOWED_BOUNDS[1]) or cz in (ALLOWED_BOUNDS[4], ALLOWED_BOUNDS[5]):
                has_log_or_border = True
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (cx + dx, cy + dy, cz + dz)
                if nb in oak_rem and nb not in vis_o:
                    vis_o.add(nb)
                    q.append(nb)
        assert has_log_or_border, f"ORPHAN OAK CANOPY ({len(comp)} leaves) survived at {comp[0]}!"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    clear_interfering_oak_trees(wb)
    demolish_legacy_hamlet(wb)
    build_roads_yard_and_trails(wb)
    build_s15_forester_house(wb)
    build_courtyard_structures(wb)
    build_s16_charred_barn_ruin(wb)
    dress_all_props(wb)
    assert_invariants(wb)
    return wb


# =============================================================================
# PREVIEW WORLD EXPORT & WIDE-CONTEXT GPU VERIFICATION RENDERS
# =============================================================================

def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Materialize a standalone preview world copy (NEVER modifies saves/projecty-world!)."""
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

    # Copy surrounding region files covering +40 m context
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-9, -8):
        for rz in (6,):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def render_verification_suite(preview_dir: Path, renders_dir: Path, verify_report: dict | None = None):
    """Render WIDE +40 m aerials, road approaches, exteriors, interiors & cutaway via gpu_inspector."""
    from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, make_contact_sheet, render_cutaway_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    renders_dir.mkdir(parents=True, exist_ok=True)
    pview = WorldView(preview_dir)
    overlay = PlanOverlay(view=pview)

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        # 1. WIDE +40m AERIAL OVERVIEW (Highway + West Forest Track + Hamlet + East Footpath to Seam!)
        wide_box = (-4118, -3950, 74, 98, 3248, 3336)
        mesh_wide = build_gpu_mesh(overlay, hd_assets, wide_box, whitebox=False)
        aerial_imgs = insp.render_views(
            mesh_wide,
            [
                {
                    "label": "1A. Wide High Aerial (West Highway -> Forest Track -> Hamlet -> East Rift Footpath)",
                    "eye": [-4032.0, 178.0, 3328.0],
                    "target": [-4028.0, 79.0, 3284.0],
                    "fov": 68.0,
                },
                {
                    "label": "1B. West Track Highway Turnout & Forest Approach (Looking East)",
                    "eye": [-4108.0, 86.0, 3294.0],
                    "target": [-4048.0, 79.0, 3288.0],
                    "fov": 72.0,
                },
                {
                    "label": "1C. East Hunter's Footpath & Seam X=-3961, Z=3262..3266 (Looking West-SW)",
                    "eye": [-3958.0, 86.0, 3264.0],
                    "target": [-3996.0, 81.0, 3266.0],
                    "fov": 74.0,
                },
                {
                    "label": "1D. Hamlet Context Oblique from SE (S16 Ruin + Yard + S15 + East Trail)",
                    "eye": [-3990.0, 102.0, 3322.0],
                    "target": [-4018.0, 81.0, 3288.0],
                    "fov": 68.0,
                },
            ],
            size=(860, 500),
            outdoor=True,
        )
        p_aerial = renders_dir / "01_wide_aerial_and_approaches.png"
        make_contact_sheet(aerial_imgs, cols=2, title="08B NE Hamlet — Wide +40m Aerial, West Track & East Footpath Seam").save(p_aerial)

        # 2. EXTERIOR 3/4 ARCHITECTURAL VIEWS (S15 House, Porch, Well, Woodshed, Campfire, S16 Ruin)
        hamlet_box = (-4040, -3996, 77, 94, 3266, 3324)
        mesh_ext = build_gpu_mesh(overlay, hd_assets, hamlet_box, whitebox=False)
        ext_imgs = insp.render_views(
            mesh_ext,
            [
                {
                    "label": "2A. Forest Road Arrival into Hamlet Yard (SW 3/4: S15 Porch + Well + S16 Gate)",
                    "eye": [-4035.0, 85.5, 3296.0],
                    "target": [-4016.0, 82.0, 3284.0],
                    "fov": 72.0,
                },
                {
                    "label": "2B. S15 Forester's House South-East 3/4 (Dormer, Pitched Roof, Chimney, Porch & Well)",
                    "eye": [-4000.0, 86.2, 3288.5],
                    "target": [-4017.0, 83.0, 3279.0],
                    "fov": 72.0,
                },
                {
                    "label": "2C. S15 Forester's House North-West Rear 3/4 (Plinth, Gable, Chimney & Roof)",
                    "eye": [-4033.0, 87.0, 3267.0],
                    "target": [-4016.0, 83.0, 3279.0],
                    "fov": 70.0,
                },
                {
                    "label": "2D. Courtyard Close-Up (Covered Well, Woodshed Lean-To, Campfire & S16 Portal)",
                    "eye": [-4024.0, 83.5, 3287.0],
                    "target": [-4013.0, 81.2, 3293.0],
                    "fov": 76.0,
                },
            ],
            size=(860, 500),
            outdoor=True,
        )
        p_ext = renders_dir / "02_exteriors_s15_and_courtyard.png"
        make_contact_sheet(ext_imgs, cols=2, title="08B NE Hamlet — S15 Forester's House & Courtyard Exteriors").save(p_ext)

        # 3. S16 CHARRED BRICK BARN RUIN & COVERT STASH VIEWS
        s16_imgs = insp.render_views(
            mesh_ext,
            [
                {
                    "label": "3A. S16 Charred Barn Ruin SW 3/4 (Broken Brick Walls, Rubble & Surviving NE Roof)",
                    "eye": [-4034.0, 87.5, 3319.0],
                    "target": [-4018.0, 81.5, 3305.0],
                    "fov": 72.0,
                },
                {
                    "label": "3B. S16 Charred Barn Ruin East Breach & Rift Sightline (Looking West-NW)",
                    "eye": [-4003.0, 86.0, 3313.0],
                    "target": [-4019.0, 81.5, 3304.0],
                    "fov": 72.0,
                },
                {
                    "label": "3C. S16 Interior — Looking South from North Gate (Rafters, Rubble & Stash Screen)",
                    "eye": [-4020.0, 82.0, 3298.0],
                    "target": [-4019.0, 81.2, 3311.0],
                    "fov": 80.0,
                },
                {
                    "label": "3D. S16 Covert Hunter's Stash Nook under NE Roof (Crates, Weapon Box, Ammo, Medkit)",
                    "eye": [-4018.2, 81.7, 3299.2],
                    "target": [-4015.2, 80.8, 3303.2],
                    "fov": 82.0,
                },
            ],
            size=(860, 500),
            outdoor=True,
        )
        p_s16 = renders_dir / "03_s16_barn_ruin_and_stash.png"
        make_contact_sheet(s16_imgs, cols=2, title="08B NE Hamlet — S16 Charred Brick Barn Ruin & Covert Stash").save(p_s16)

        # 4. S15 INTERIORS (Mudroom, Unobstructed 3-Block Doorway, Living Room, Stove, Map Desk & Wiring)
        s15_box = (-4026, -4007, 78, 86, 3272, 3287)
        mesh_s15 = build_gpu_mesh(overlay, hd_assets, s15_box, whitebox=False)
        int_imgs = insp.render_views(
            mesh_s15,
            [
                {
                    "label": "4A. S15 Porch -> Mudroom Entry & 3-Block Interior Doorway (Looking N-NE)",
                    "eye": [-4021.0, 81.7, 3285.2],
                    "target": [-4020.2, 81.5, 3275.5],
                    "fov": 82.0,
                },
                {
                    "label": "4B. S15 Mudroom Looking East Through WIDE 3-Block Interior Doorway into Living Room",
                    "eye": [-4022.4, 81.7, 3278.5],
                    "target": [-4010.5, 81.5, 3278.5],
                    "fov": 82.0,
                },
                {
                    "label": "4C. S15 Living Room (Russian Stove, Ceiling Beams, Cable Run, Map Desk & East Window)",
                    "eye": [-4016.0, 81.7, 3280.6],
                    "target": [-4010.4, 81.4, 3277.2],
                    "fov": 84.0,
                },
                {
                    "label": "4D. S15 Living Room Looking SW (Bunk, Nightstand, Strongbox & Wide Interior Doorway)",
                    "eye": [-4011.2, 81.8, 3275.4],
                    "target": [-4017.2, 81.2, 3280.6],
                    "fov": 84.0,
                },
            ],
            size=(860, 500),
            outdoor=False,
        )
        p_int = renders_dir / "04_s15_interiors_eye_level.png"
        make_contact_sheet(int_imgs, cols=2, title="08B NE Hamlet — S15 Forester's House Interiors (4.0m Ceiling & Wide Doorway)").save(p_int)

        # 5. SECTION CUTAWAY + CAD FLOORPLAN (S15 + Courtyard + S16 at Y=82)
        cad = CadOverlayData.from_verify_report(verify_report) if verify_report else None
        p_cut = renders_dir / "05_cutaway_plan_and_cad.png"
        render_cutaway_sheet(
            insp,
            overlay,
            (-4028, -4004, 78, 86, 3271, 3319),
            clip_y=83,
            cad_overlay=cad,
            whitebox=False,
            title="08B NE Hamlet — Horizontal Cutaway (Y<=83) & Walkability CAD",
        ).save(p_cut)

    print("RENDERS_SAVED:", [str(p_aerial), str(p_ext), str(p_s16), str(p_int), str(p_cut)])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes transactionally to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export standalone dry-run preview world (NEVER touches live world)")
    parser.add_argument("--renders-dir", type=Path, default=None, help="Render GPU verification suite PNGs from preview world")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate with REAL outside entrances")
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
                "prop_counts": dict(Counter(p["id"] for p in wb.prop_log)),
                "applied_to_live_world": False,
            }
            print("PREVIEW_WORLD_EXPORTED", json.dumps(summary, ensure_ascii=False, indent=2))

            verify_report = None
            if args.verify:
                from map_verify import print_verify_summary, verify_region
                from scene_assets import PlanOverlay

                pview = WorldView(args.preview_dir)
                verify_report = verify_region(
                    PlanOverlay(view=pview),
                    VERIFY_BBOX,
                    spec=VERIFY_SPEC,
                    outdoor=True,
                )
                print_verify_summary(verify_report, limit=30)
                (args.preview_dir / "verify_report.json").write_text(
                    json.dumps(verify_report, ensure_ascii=False, indent=2), encoding="utf-8"
                )
                if args.renders_dir is not None:
                    render_verification_suite(args.preview_dir, args.renders_dir, verify_report=verify_report)
                if verify_report["status"] != "PASS":
                    sys.exit(1)
            elif args.renders_dir is not None:
                render_verification_suite(args.preview_dir, args.renders_dir)
        finally:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-ne-hamlet-08b-",
        description="Wave 2 08B: NE Forester's Hamlet & Charred Ruin (S15+S16) + Forest Track & Rift Footpath",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
