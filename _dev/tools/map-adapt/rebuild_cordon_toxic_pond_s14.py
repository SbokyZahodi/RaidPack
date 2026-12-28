"""Wave 2 Builder 09B: West Toxic Pond / Chemical Drain Sump (S14) in Cordon.

Disjoint Ownership Bounds (STRICT, inclusive):
  X = -4470 .. -4414
  Y =    64 ..    92
  Z =  3614 ..  3694

Cordon Boundary Context (`cordon_location.py` POINTS):
  - `cordon_boundary` western edge runs straight along X=-4453 for Z=3614..3670,
    then angles gently SW to X=-4456 (Z=3680) and X=-4458 (Z=3690).
  - The entire playable toxic sump basin, Soviet concrete industrial drain culvert,
    approaches, and elevated SE observation ridge sit cleanly INSIDE `cordon_boundary`
    (X >= -4452), while the western marsh tail (X=-4465..-4453) is cleanly restored
    at the EXACT SAME uniform Y=72 water elevation with zero cobwebs, zero water
    pyramids, and zero sliced trees.

Architectural & Landscape Masterplan (Benchmark: `rework_svalka_kissel_v2.py` & `SVALKA_GORNILO.md`):
  1. Complete Legacy Purge & Tree Integrity:
     - Erases 100% of the absurd 7 m floating water pyramid (Y=73..79, 208 blocks),
       all 214 `cobweb`, all 48 `cobblestone_wall` posts, all pond wreckage, and the
       entire legacy Stalwar north camp (`red_mushroom_block`, `emerald_block`,
       `gold_block`, `sponge`, `oak_fence`, `lime_carpet`, etc.).
     - Cleanly removes ONLY 5 fully-isolated interior clearing trees (100% roots to
       top leaf, verified strictly inside bounds with zero shared canopy); ALL outer
       and boundary forest trees remain 100% untouched (ZERO sliced trees!).
  2. Uniform Y=72 Toxic Pond & Single-Layer FramedBlocks Shorelines:
     - ONE single continuous still water level (`Y=72`, `level=0`) across 100% of the
       organic multi-lobe basin and culvert discharge channel (ZERO waterfall steps!).
     - Sunken toxic sludge bed (`Y=69..71`, strictly submerged under Y=72 water) painted
       in smooth speckle-filtered macro-patches of glowing HD `slime_block` radiating
       from the twin culvert pipes, bordered by damp `clay`, `netherrack`, `podzol`,
       and `gravel`.
     - Organic curved shorelines sculpted via a strict single-layer FramedBlocks 9.4.3
       vertex-averaged heightfield (`rot_split_line=false`, ZERO double-stacked grass
       slopes) + 4 grounded corroded `minecraft:spruce_wood` deadwood snags/logs.
  3. Monumental Soviet Concrete Industrial Drain Culvert (NE Hillside, X=-4434..-4421, Z=3643..3655):
     - 12 m wide reinforced-concrete headwall (`Y=70..77`) embedded into the rising NE
       hillside with sloped brutalist wing buttresses, cracked concrete outfall apron
       walkways, and twin protruding 5x5-outer / 3x3-hollow-bore concrete & rusted-steel
       discharge pipes (south pipe asymmetrically ruptured at crown lip!) with rusted
       `iron_bars` grates, upper valve manifold deck (`Y=77`) reached via north side steps,
       `dian_xiang_5` breaker cabinet, continuous 11-block `raidpack:bunker_cable` run
       into an overhang-mounted `deng_1` bulkhead fixture, hazard sign (`sfz_biaozhi`),
       and spilled chemical drums (`sfz_youtong`, `you_tong_1`, `du_yao_tong_1`,
       `du_yao_tong_2`, `shui_xiang_1`).
  4. Safe Elevated Ecologist / Stalker Observation Nook on SE Rocky Ridge (X=-4428..-4418, Z=3678..3687, Y=76/77):
     - Perched >= 18 m away from the toxic sump edge, +4..5 m higher on dry rocky ground,
       and ~30 m inside `cordon_boundary`, overlooking the entire toxic pond and culvert.
     - Curved dry-stone windbreak wall, grounded open-sided olive tarp lean-to (`lapis_ore`
       on 3 `spruce_wood` posts, 3.0 m clear headroom), open-air campfire (`sfz_gouhuo`)
       with `spruce_wood` log seats, field sampling crate, analyzer/radio table, detector
       case, backpack, medkit, role-linked camp clutter, and worn dirt footpaths linking
       east to the Cordon trail network and north along the dry bank to the culvert!

Dry-run / preview-world safe by default; NEVER run `--apply` during builder validation!
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from collections import Counter, deque
from pathlib import Path

import numpy as np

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

# Strict disjoint ownership bounds (inclusive)
ALLOWED_BOUNDS = (-4470, -4414, 64, 92, 3614, 3694)
X0, X1, Y0, Y1, Z0, Z1 = ALLOWED_BOUNDS

# Verification bbox covers all playable features inside cordon_boundary + eastern approaches
VERIFY_BBOX = (-4454, -4414, 69, 86, 3634, 3692)

# REAL OUTSIDE SURFACE ENTRANCES (eastern approach openings!) & key walkable targets
VERIFY_SPEC = {
    "entrances": [
        [-4415, 75, 3682],  # SE Meadow Trail entry from East Cordon
        [-4415, 76, 3643],  # NE Woodland Trail entry from East/North Cordon
    ],
    "targets": [
        [-4424, 77, 3682],  # Elevated SE Observation Nook campfire/overlook deck
        [-4422, 77, 3683],  # Observation nook sampling table approach
        [-4431, 73, 3656],  # Culvert south concrete outfall apron & breaker access
        [-4432, 73, 3643],  # Culvert north concrete outfall apron & stair base
        [-4426, 78, 3649],  # Upper culvert concrete valve inspection deck
        [-4435, 73, 3668],  # Safe dry eastern shoreline overlook
    ],
}

WATER_Y = 72
FRAME = "framedblocks:framed_collapsible_block"
POST_BLOCK = "framedblocks:framed_post"

# 5 fully isolated interior clearing trees (verified 100% inside ALLOWED_BOUNDS, zero canopy touch with kept trees)
REMOVABLE_TREE_SEEDS = (
    (-4442, 3649),  # Isolated tree blocking NE pond shore & culvert outfall sightline
    (-4423, 3649),  # Isolated tree directly on culvert hillside footprint
    (-4427, 3669),  # Isolated tree blocking overlook-to-pond panoramic sightline
    (-4423, 3675),  # Twin SE clearing pair blocking overlook-to-culvert sightline
    (-4421, 3675),
)

LEGACY_PURGE_BLOCKS = frozenset({
    "minecraft:cobweb",
    "minecraft:cobblestone_wall",
    "minecraft:red_mushroom_block",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:sponge",
    "minecraft:oak_fence",
    "minecraft:nether_brick_fence",
    "minecraft:nether_bricks",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_brick_slab",
    "minecraft:iron_bars",
    "minecraft:brown_wool",
    "minecraft:blue_wool",
    "minecraft:smooth_stone_slab",
    "minecraft:lime_carpet",
    "minecraft:blue_carpet",
    "minecraft:oak_slab",
    "minecraft:hay_block",
    "framedblocks:framed_slope",
    "framedblocks:framed_fence",
})

SOIL_BLOCKS = frozenset({
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:clay",
    "minecraft:stone",
    "minecraft:smooth_stone",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:andesite",
    "minecraft:netherrack",
    "minecraft:slime_block",
})

CLEARABLE_FLORA = frozenset({
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:vine",
    "minecraft:cobweb",
})

BANNED_MATERIALS = frozenset({
    "minecraft:cobweb",
    "minecraft:red_mushroom_block",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:sponge",
    "minecraft:oak_fence",
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:mud",
    "minecraft:moss_block",
    "minecraft:moss_carpet",
    "minecraft:lantern",
    "minecraft:torch",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:chain",
    "minecraft:barrel",
})


# =============================================================================
# MATH & LOW-FREQUENCY NOISE HELPERS (ZERO 1x1 CHECKERBOARD!)
# =============================================================================

def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def value_noise_2d(x: float, z: float, scale: float, salt: int = 0) -> float:
    sx = x / scale
    sz = z / scale
    ix = math.floor(sx)
    iz = math.floor(sz)
    tx = smoothstep(sx - ix)
    tz = smoothstep(sz - iz)
    v00 = det_hash(ix, 0, iz, salt)
    v10 = det_hash(ix + 1, 0, iz, salt)
    v01 = det_hash(ix, 0, iz + 1, salt)
    v11 = det_hash(ix + 1, 0, iz + 1, salt)
    return (v00 * (1.0 - tx) + v10 * tx) * (1.0 - tz) + (v01 * (1.0 - tx) + v11 * tx) * tz


def fbm_2d(x: float, z: float, scale: float = 8.0, salt: int = 0) -> float:
    return 0.72 * value_noise_2d(x, z, scale, salt) + 0.28 * value_noise_2d(x, z, scale * 0.52, salt + 37)


def dist_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> tuple[float, float]:
    dx, dz = bx - ax, bz - az
    denom = dx * dx + dz * dz
    if denom <= 1e-9:
        return math.hypot(px - ax, pz - az), 0.0
    t = max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / denom))
    return math.hypot(px - (ax + t * dx), pz - (az + t * dz)), t


def polyline_dist_and_h(px: float, pz: float, pts: list[tuple[float, float, float]]) -> tuple[float, float]:
    best_d = 1e9
    best_h = pts[0][2]
    for a, b in zip(pts, pts[1:]):
        d, t = dist_to_segment(px, pz, a[0], a[1], b[0], b[1])
        if d < best_d:
            best_d = d
            best_h = a[2] + t * (b[2] - a[2])
    return best_d, best_h


def up_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (dw, dw, de, de)


def up_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (dn, ds, ds, dn)


def put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y", *, camo_props: dict[str, str] | None = None):
    full = material if ":" in material else "minecraft:" + material
    assert full not in BANNED_MATERIALS, f"Banned post camo {full} at {pos}"
    x, y, z = pos
    st: dict = {"Name": (8, full)}
    if camo_props:
        st["Properties"] = (10, {k: (8, str(v)) for k, v in camo_props.items()})
    be = {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, st)}),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }
    wb.put(pos, state(POST_BLOCK, axis=axis, solid="true", waterlogged="false"), be)
    wb.features["framed_posts"] += 1


def put_bars(wb: StudioWorkbench, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def decode_framed_up_heights(by: int, be: dict | None) -> tuple[int, int, int, int]:
    if not be or get(be, "face", 1) != 1 or "offsets" not in be:
        top = (by + 1) * 16
        return (top, top, top, top)
    off = int(get(be, "offsets", 0))
    return tuple((by + 1) * 16 - ((off >> (5 * i)) & 31) for i in range(4))


# =============================================================================
# ORGANIC POND & TOPOGRAPHY FIELD DEFINITIONS
# =============================================================================

# Footpath polylines (world x, z, target_surface_top_float where 74.0 = full block at Y=73)
TRAIL_EAST_TO_CAMP = [
    (-4414.0, 3682.5, 75.0),
    (-4417.5, 3682.5, 76.0),
    (-4420.5, 3682.5, 77.0),
    (-4423.5, 3682.0, 77.0),
]

TRAIL_CAMP_TO_CULVERT = [
    (-4425.0, 3680.5, 77.0),
    (-4428.0, 3677.0, 76.0),
    (-4430.0, 3672.0, 75.0),
    (-4430.5, 3666.0, 74.0),
    (-4431.0, 3661.0, 73.5),
    (-4431.5, 3656.5, 73.0),
]

TRAIL_CULVERT_NORTH_TO_EAST = [
    (-4431.5, 3643.0, 73.0),
    (-4429.0, 3643.0, 74.0),
    (-4426.5, 3643.0, 75.0),
    (-4423.5, 3643.0, 76.0),
    (-4419.0, 3643.0, 76.0),
    (-4414.0, 3643.0, 76.0),
]

# Organic curved toxic pond field: returns > 0 inside water basin (magnitude ~ depth in meters)
def pond_basin_field(wx: float, wz: float) -> float:
    """Smooth warped multi-lobe natural lagoon + culvert outfall channel (ZERO rectangular pool!)."""
    # Direct culvert discharge channel flowing straight west from twin pipes (Z=3646..3654, X=-4436..-4429)
    if -4436.0 <= wx <= -4428.5 and 3645.6 <= wz <= 3654.4:
        cz = abs(wz - 3650.0)
        if cz <= 3.8:
            return 2.0

    # Organic low-frequency domain warp breaking all geometric ovals/rectangles
    dxw = 2.8 * (fbm_2d(wx, wz, scale=11.0, salt=111) - 0.5)
    dzw = 2.8 * (fbm_2d(wx, wz, scale=11.0, salt=222) - 0.5)
    x = wx + dxw
    z = wz + dzw

    # Lobe 1 (Primary Deep Playable Sump in front of Culvert, INSIDE cordon_boundary X>=-4452!)
    r1 = math.hypot((x + 4442.5) / 9.2, (z - 3655.5) / 9.8)
    # Lobe 2 (Central-South Playable Toxic Lagoon, INSIDE cordon_boundary!)
    r2 = math.hypot((x + 4445.5) / 8.8, (z - 3668.5) / 10.2)
    # Lobe 3 (Organic Western Marsh Tail cleanly across boundary X=-4464..-4452, uniform Y=72!)
    r3 = math.hypot((x + 4456.0) / 8.2, (z - 3667.5) / 9.4)
    # Lobe 4 (Subtle NW Cove curving naturally away from western forest)
    r4 = math.hypot((x + 4453.5) / 6.8, (z - 3656.5) / 6.2)

    r_min = min(r1, r2, r3, r4)
    # Smooth depth profile: deep core (2.8 m -> Y=69 bed) in playable eastern sump, shallower (1.4 m -> Y=71 bed) in western tail
    if r_min >= 1.0:
        return 0.0
    depth_base = 1.0 - smoothstep(r_min)
    if wx >= -4452.0:
        return 0.8 + 2.2 * depth_base
    return 0.6 + 1.1 * depth_base


# =============================================================================
# PHASE 0: SURVEY LIVE TERRAIN & ISOLATE REMOVABLE VS KEPT TREES
# =============================================================================

class SiteContext:
    def __init__(self, wb: StudioWorkbench):
        self.wb = wb
        self.removable_tree_cells: set[tuple[int, int, int]] = set()
        self.kept_tree_cells: set[tuple[int, int, int]] = set()
        self.kept_trunk_cols: set[tuple[int, int]] = set()
        self.locked_cols: set[tuple[int, int]] = set()
        self.orig_y: dict[tuple[int, int], int] = {}
        self.orig_hs: dict[tuple[int, int], tuple[int, int, int, int]] = {}
        self.orig_mat: dict[tuple[int, int], str] = {}
        self.water_cols: set[tuple[int, int]] = set()
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_mat: dict[tuple[int, int], str] = {}
        self.framed_terrain_cols: set[tuple[int, int]] = set()


def phase0_survey(wb: StudioWorkbench) -> SiteContext:
    ctx = SiteContext(wb)
    view = wb.view

    # 1. Scan all trees in wide halo (X0-6..X1+6, Z0-6..Z1+6) so canopy connectivity is 100% exact
    all_tree: dict[tuple[int, int, int], str] = {}
    for x in range(X0 - 6, X1 + 7):
        for z in range(Z0 - 6, Z1 + 7):
            for y in range(68, 96):
                n = get(view.block((x, y, z)), "Name", "")
                if "_log" in n or "_wood" in n or "leaves" in n:
                    all_tree[(x, y, z)] = n

    # Flood-fill the 5 exact removable isolated clearing trees
    for sx, sz in REMOVABLE_TREE_SEEDS:
        seed = next(((sx, y, sz) for y in range(70, 82) if "_log" in all_tree.get((sx, y, sz), "")), None)
        if seed is None:
            continue
        q = deque([seed])
        comp = {seed}
        while q:
            cx, cy, cz = q.popleft()
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        nb = (cx + dx, cy + dy, cz + dz)
                        if nb in all_tree and nb not in comp:
                            comp.add(nb)
                            q.append(nb)
        # Hard safety check: NEVER remove any tree component extending outside our disjoint bounds!
        for p in comp:
            assert wb.in_bounds(p), f"Removable tree seed {(sx, sz)} leaked outside bounds at {p}!"
        ctx.removable_tree_cells |= comp

    # Every OTHER tree cell is 100% PROTECTED!
    for p, n in all_tree.items():
        if p in ctx.removable_tree_cells:
            continue
        ctx.kept_tree_cells.add(p)
        if ("_log" in n or "_wood" in n) and p[1] <= 79:
            ctx.kept_trunk_cols.add((p[0], p[2]))

    # Allow edits inside ALLOWED_BOUNDS EXCEPT kept tree cells, chests, examplemod/raidpack doors!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                p = (x, y, z)
                if p in ctx.kept_tree_cells:
                    continue
                on = get(view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)

    # 2. Sample true underlying terrain heights across ALLOWED_BOUNDS + 2 m halo
    gx0, gx1, gz0, gz1 = X0 - 2, X1 + 2, Z0 - 2, Z1 + 2
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            top_y = None
            top_hs = None
            top_mat = "minecraft:grass_block"
            for y in range(90, 64, -1):
                p = (x, y, z)
                b = view.block(p)
                n = get(b, "Name", "")
                if n in AIR or n in CLEARABLE_FLORA or n in LEGACY_PURGE_BLOCKS or n == "minecraft:water":
                    continue
                if "_log" in n or "_wood" in n or "leaves" in n:
                    continue
                if n == FRAME:
                    be = view.entities.get(p)
                    cm = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                    if cm in SOIL_BLOCKS:
                        top_y = y
                        top_hs = decode_framed_up_heights(y, be)
                        top_mat = cm
                        break
                elif n in SOIL_BLOCKS:
                    top_y = y
                    t16 = (y + 1) * 16
                    top_hs = (t16, t16, t16, t16)
                    top_mat = n
                    break
            assert top_y is not None, f"Missing terrain surface at {(x, z)}"
            ctx.orig_y[(x, z)] = top_y
            ctx.orig_hs[(x, z)] = top_hs
            ctx.orig_mat[(x, z)] = top_mat

    # Lock outer 1-block border of ALLOWED_BOUNDS (plus halo) AND 1-block root collar around every kept tree trunk!
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            if x <= X0 or x >= X1 or z <= Z0 or z >= Z1:
                ctx.locked_cols.add((x, z))
    for tx, tz in ctx.kept_trunk_cols:
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if dx * dx + dz * dz <= 4:
                    ctx.locked_cols.add((tx + dx, tz + dz))

    wb.features["removable_tree_blocks"] = len(ctx.removable_tree_cells)
    wb.features["kept_tree_cells_protected"] = len(ctx.kept_tree_cells)
    return ctx


# =============================================================================
# PHASE 1: PURGE ALL LEGACY STALWAR JUNK, 7m WATER PYRAMID, 214 COBWEBS & 5 TREES
# =============================================================================

def phase1_purge_legacy(wb: StudioWorkbench, ctx: SiteContext):
    # 1A. Cleanly remove all 5 isolated interior trees (100% roots to top leaf — ZERO floating leaves!)
    for p in sorted(ctx.removable_tree_cells):
        wb.put(p, state("air"))
    wb.features["interior_trees_removed"] = len(REMOVABLE_TREE_SEEDS)

    # 1B. Purge EVERY cobweb, high water (>72), legacy north camp block, and pond junk across ALLOWED_BOUNDS
    purged_cw = 0
    purged_hw = 0
    purged_legacy = 0
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(69, Y1 + 1):
                p = (x, y, z)
                if p in ctx.kept_tree_cells:
                    continue
                n = wb.name(p)
                if n == "minecraft:cobweb":
                    wb.put(p, state("air"))
                    purged_cw += 1
                elif n == "minecraft:water" and y > WATER_Y:
                    wb.put(p, state("air"))
                    purged_hw += 1
                elif n in LEGACY_PURGE_BLOCKS:
                    wb.put(p, state("air"))
                    purged_legacy += 1
    wb.features["cobwebs_purged"] = purged_cw
    wb.features["high_water_purged"] = purged_hw
    wb.features["legacy_junk_purged"] = purged_legacy


# =============================================================================
# PHASE 2: SINGLE-LAYER FRAMEDBLOCKS TERRAIN, CURVED SHORELINES & UNIFORM Y=72 POND
# =============================================================================

def _target_elevation_and_zone(wx: float, wz: float, orig_h: float) -> tuple[float, str]:
    """Return (target_top_Y_float, zone_tag). Note: 73.0 = full block at Y=72!"""
    # 1. Culvert buried headwall & upper inspection deck pad (X=-4428..-4422, Z=3644..3655)
    if -4428.5 <= wx <= -4421.5 and 3643.5 <= wz <= 3655.5:
        return 78.0, "culvert_core"

    # 2. Dry concrete culvert outfall aprons (North Z=3642..3644 & South Z=3655..3657, X=-4435..-4428) -> top 73.0 (Y=72)
    if -4435.5 <= wx <= -4428.5 and (3641.5 <= wz <= 3644.4 or 3654.6 <= wz <= 3657.5):
        return 73.0, "culvert_apron"

    # 3. Elevated SE Rocky Overlook Ridge Plateau (X=-4427..-4419, Z=3679..3686) -> flat top 77.0 (block Y=76, standing Y=77!)
    if -4427.2 <= wx <= -4418.8 and 3678.8 <= wz <= 3686.2:
        return 77.0, "overlook_camp"

    # 4. Toxic pond basin & culvert discharge channel (strictly water Y=72, bed carved separately!)
    p_dep = pond_basin_field(wx, wz)
    if p_dep > 0.0:
        # Return water edge baseline 73.0 for vertex blending around the shore; water columns carved below Y=72!
        return 73.0, "pond_water"

    # Smooth ridge shoulder around SE Overlook Camp
    dx_c = max(0.0, -4427.2 - wx, wx - (-4418.8))
    dz_c = max(0.0, 3678.8 - wz, wz - 3686.2)
    d_camp = math.hypot(dx_c, dz_c)

    # Smooth mound blend behind/around Culvert Buried Roof (east/north/south of X=-4428..-4422, Z=3644..3655)
    dx_cu = max(0.0, -4428.5 - wx, wx - (-4421.5))
    dz_cu = max(0.0, 3643.5 - wz, wz - 3655.5)
    d_culv = math.hypot(dx_cu, dz_cu)

    h = orig_h
    zone = "meadow"

    # Restore smooth natural meadow over former legacy Stalwar north camp (X=-4456..-4435, Z=3629..3647)
    if -4457.0 <= wx <= -4434.0 and 3628.0 <= wz <= 3647.5:
        # Gentle natural hillside sloping south toward Y=73 shore
        t_ns = max(0.0, min(1.0, (3647.0 - wz) / 18.0))
        t_ew = max(0.0, min(1.0, (wx + 4457.0) / 26.0))
        h = 73.05 + 2.3 * t_ns + 1.1 * t_ew + 0.25 * (fbm_2d(wx, wz, scale=9.0, salt=307) - 0.5)
        zone = "north_clearing"

    # Blend SE grassy/rocky overlook promontory into surrounding ridge (ZERO concrete ramps!)
    if d_camp < 6.5:
        wc = 1.0 - smoothstep(d_camp / 6.5)
        h = h * (1.0 - wc) + 77.0 * wc
        if d_camp < 2.4:
            zone = "rock_ridge"

    # Blend buried grassy earth mound smoothly over culvert east/north/south back (NOT west into pond!)
    if d_culv < 5.5 and wx >= -4428.5:
        wcu = 1.0 - smoothstep(d_culv / 5.5)
        h = max(h, h * (1.0 - wcu) + 77.8 * wcu)

    # Blend all 3 worn footpaths smoothly (strictly walkable!)
    d_tr1, h_tr1 = polyline_dist_and_h(wx, wz, TRAIL_EAST_TO_CAMP)
    d_tr2, h_tr2 = polyline_dist_and_h(wx, wz, TRAIL_CAMP_TO_CULVERT)
    d_tr3, h_tr3 = polyline_dist_and_h(wx, wz, TRAIL_CULVERT_NORTH_TO_EAST)
    for dt, ht in ((d_tr1, h_tr1), (d_tr2, h_tr2), (d_tr3, h_tr3)):
        if dt < 3.2:
            wt = 1.0 - smoothstep((dt - 1.1) / 2.1)
            h = h * (1.0 - wt) + ht * wt
            if dt < 1.75:
                zone = "footpath"

    # Gentle shore bank cushion right around pond perimeter (keeps shore >= 73.0 = dry above Y=72 water!)
    h = max(73.0, h)
    return h, zone


def _raw_land_material(x: int, z: int, ztag: str, near_pond: bool) -> str:
    """Pure low-frequency macro-cluster surface material (ZERO 1x1 speckle, ZERO grey stone ramps on grass!)."""
    n_big = fbm_2d(x, z, scale=9.0, salt=501)
    n_med = fbm_2d(x, z, scale=5.5, salt=601)

    if ztag == "culvert_apron":
        return "stone_bricks" if n_med > 0.45 else "mossy_cobblestone"
    if ztag == "overlook_camp":
        return "gravel" if n_med > 0.48 else "coarse_dirt"
    if ztag == "footpath":
        return "coarse_dirt" if n_med < 0.62 else "gravel"
    if ztag == "rock_ridge":
        # Natural grassy-earthen hillside flank (NO light concrete `stone` triangles!)
        if n_big > 0.50:
            return "grass_block"
        return "coarse_dirt" if n_med > 0.40 else "gravel"
    if near_pond:
        # Damp darkened bog/mire rim transitioning organically into meadow
        if x >= -4448 and 3645 <= z <= 3662 and n_med > 0.56:
            return "clay"
        if n_big < 0.46:
            return "podzol"
        if n_big < 0.78:
            return "coarse_dirt"
        return "gravel"
    return "grass_block" if n_big > 0.22 else "coarse_dirt"


def _speckle_filter(grid: list[list[str]], editable: np.ndarray, protected_tags: set[str], zgrid: list[list[str]]) -> list[list[str]]:
    w, h = len(grid), len(grid[0])
    cur = [r[:] for r in grid]
    for _ in range(2):
        nxt = [r[:] for r in cur]
        for ix in range(1, w - 1):
            for iz in range(1, h - 1):
                if not editable[ix, iz] or zgrid[ix][iz] in protected_tags:
                    continue
                me = cur[ix][iz]
                same4 = sum(1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if cur[ix + dx][iz + dz] == me)
                if same4 <= 1:
                    nb = Counter(
                        cur[ix + dx][iz + dz]
                        for dx in (-1, 0, 1) for dz in (-1, 0, 1)
                        if not (dx == 0 and dz == 0)
                    )
                    best_m, best_c = nb.most_common(1)[0]
                    if best_c >= 4:
                        nxt[ix][iz] = best_m
        cur = nxt
    return cur


def phase2_terrain_and_pond(wb: StudioWorkbench, ctx: SiteContext):
    gx0, gx1, gz0, gz1 = X0 - 2, X1 + 2, Z0 - 2, Z1 + 2
    w = gx1 - gx0 + 1
    h = gz1 - gz0 + 1
    vw, vh = w + 1, h + 1

    orig_y = np.zeros((w, h), dtype=np.int32)
    orig_hs = np.zeros((w, h, 4), dtype=np.int32)
    edit = np.ones((w, h), dtype=bool)
    is_water = np.zeros((w, h), dtype=bool)
    zgrid = [[""] * h for _ in range(w)]

    for ix in range(w):
        wx = gx0 + ix
        for iz in range(h):
            wz = gz0 + iz
            orig_y[ix, iz] = ctx.orig_y[(wx, wz)]
            orig_hs[ix, iz, :] = ctx.orig_hs[(wx, wz)]
            if (wx, wz) in ctx.locked_cols:
                edit[ix, iz] = False
            _, zt = _target_elevation_and_zone(wx + 0.5, wz + 0.5, float(orig_y[ix, iz] + 1))
            zgrid[ix][iz] = zt
            if zt == "pond_water" and edit[ix, iz]:
                is_water[ix, iz] = True
                ctx.water_cols.add((wx, wz))

    # Build vertex heightfield for ALL land columns (water columns lock their perimeter vertices cleanly to 73.0!)
    corners = ((0, 0, 0), (0, 1, 1), (1, 1, 2), (1, 0, 3))
    v_sum_orig = np.zeros((vw, vh), dtype=np.float64)
    v_cnt_orig = np.zeros((vw, vh), dtype=np.int32)
    v_sum_lock = np.zeros((vw, vh), dtype=np.float64)
    v_cnt_lock = np.zeros((vw, vh), dtype=np.int32)

    for dx, dz, ci in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_sum_orig[sl] += orig_hs[:, :, ci]
        v_cnt_orig[sl] += 1
        lm = ~edit
        v_sum_lock[sl] += np.where(lm, orig_hs[:, :, ci], 0.0)
        v_cnt_lock[sl] += lm.astype(np.int32)

    v_fixed = (v_cnt_orig < 4) | (v_cnt_lock > 0)
    orig_v = np.where(
        v_cnt_lock > 0,
        v_sum_lock / np.maximum(v_cnt_lock, 1),
        v_sum_orig / np.maximum(v_cnt_orig, 1),
    )

    # Mark vertices touching water, flat camp plateau, or flat concrete apron so edges stay crisp!
    v_shore_lock = np.zeros((vw, vh), dtype=bool)
    v_camp_lock = np.zeros((vw, vh), dtype=bool)
    v_apron_lock = np.zeros((vw, vh), dtype=bool)
    for dx, dz, _ in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_shore_lock[sl] |= is_water
        camp_m = np.array([[zgrid[ix][iz] == "overlook_camp" for iz in range(h)] for ix in range(w)])
        apron_m = np.array([[zgrid[ix][iz] == "culvert_apron" for iz in range(h)] for ix in range(w)])
        v_camp_lock[sl] |= camp_m
        v_apron_lock[sl] |= apron_m

    target_v = orig_v.copy()
    for vx in range(vw):
        wx = gx0 + vx
        for vz in range(vh):
            wz = gz0 + vz
            if v_fixed[vx, vz]:
                continue
            if v_camp_lock[vx, vz]:
                target_v[vx, vz] = 77.0 * 16.0
            elif v_apron_lock[vx, vz] or v_shore_lock[vx, vz]:
                target_v[vx, vz] = 73.0 * 16.0
            else:
                th, _ = _target_elevation_and_zone(float(wx), float(wz), orig_v[vx, vz] / 16.0)
                target_v[vx, vz] = th * 16.0

    # Smooth free vertices via 48-iteration Laplacian pass (organic rolling hills, zero faceted terraces!)
    t_smooth = target_v.copy()
    free_sm = (~v_fixed) & (~v_camp_lock) & (~v_apron_lock) & (~v_shore_lock)
    free_in = free_sm[1:-1, 1:-1]
    for _ in range(48):
        avg_nb = (
            2.0 * (t_smooth[:-2, 1:-1] + t_smooth[2:, 1:-1] + t_smooth[1:-1, :-2] + t_smooth[1:-1, 2:])
            + 1.0 * (t_smooth[:-2, :-2] + t_smooth[:-2, 2:] + t_smooth[2:, :-2] + t_smooth[2:, 2:])
        ) / 12.0
        upd = 0.74 * avg_nb + 0.26 * target_v[1:-1, 1:-1]
        t_smooth[1:-1, 1:-1] = np.where(free_in, upd, t_smooth[1:-1, 1:-1])

    # Strict single-layer feasibility solver (|layer[a] - layer[b]| <= 1, ZERO double-stacked grass slopes!)
    land_edit = edit & (~is_water)
    lo = np.where(land_edit, 71, np.where(is_water, WATER_Y, orig_y))
    hi = np.where(land_edit, 80, np.where(is_water, WATER_Y, orig_y))
    fixed_int = np.rint(orig_v).astype(np.int32)
    for dx, dz, _ in corners:
        fvm = v_fixed[dx : dx + w, dz : dz + h] & land_edit
        fh = fixed_int[dx : dx + w, dz : dz + h]
        lo = np.where(fvm, np.maximum(lo, ((fh + 15) // 16) - 1), lo)
        hi = np.where(fvm, np.minimum(hi, fh // 16), hi)

    for _ in range(32):
        old_lo, old_hi = lo.copy(), hi.copy()
        for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            xd = slice(max(0, sx), w + min(0, sx))
            zd = slice(max(0, sz), h + min(0, sz))
            xs = slice(max(0, -sx), w + min(0, -sx))
            zs = slice(max(0, -sz), h + min(0, -sz))
            lo[xd, zd] = np.where(land_edit[xd, zd], np.maximum(lo[xd, zd], lo[xs, zs] - 1), lo[xd, zd])
            hi[xd, zd] = np.where(land_edit[xd, zd], np.minimum(hi[xd, zd], hi[xs, zs] + 1), hi[xd, zd])
        inf = land_edit & (lo > hi)
        if np.any(inf):
            land_edit &= ~inf
            lo = np.where(land_edit, lo, orig_y)
            hi = np.where(land_edit, hi, orig_y)
        if np.array_equal(lo, old_lo) and np.array_equal(hi, old_hi):
            break

    avg_h = 0.25 * (
        t_smooth[0:w, 0:h] + t_smooth[0:w, 1 : h + 1] + t_smooth[1 : w + 1, 1 : h + 1] + t_smooth[1 : w + 1, 0:h]
    )
    pref = np.floor((avg_h - 0.5) / 16.0).astype(np.int32)
    for ix in range(w):
        for iz in range(h):
            if not land_edit[ix, iz]:
                continue
            if zgrid[ix][iz] == "overlook_camp":
                pref[ix, iz] = 76
            elif zgrid[ix][iz] == "culvert_apron":
                pref[ix, iz] = 72
    layers = np.where(land_edit, np.clip(pref, lo, hi), np.where(is_water, WATER_Y, orig_y))

    for _ in range(44):
        old_l = layers.copy()
        nb_min = np.full((w, h), 10**9, dtype=np.int32)
        nb_max = np.full((w, h), -(10**9), dtype=np.int32)
        for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            xd = slice(max(0, sx), w + min(0, sx))
            zd = slice(max(0, sz), h + min(0, sz))
            xs = slice(max(0, -sx), w + min(0, -sx))
            zs = slice(max(0, -sz), h + min(0, -sz))
            nb_min[xd, zd] = np.minimum(nb_min[xd, zd], layers[xs, zs])
            nb_max[xd, zd] = np.maximum(nb_max[xd, zd], layers[xs, zs])
        can = land_edit & ((nb_max - nb_min) <= 2)
        nlo = np.maximum(lo, nb_max - 1)
        nhi = np.minimum(hi, nb_min + 1)
        ok = can & (nlo <= nhi)
        layers = np.where(ok, np.clip(layers, nlo, nhi), layers)
        if np.array_equal(layers, old_l):
            break

    v_lo = np.full((vw, vh), -(10**9), dtype=np.int32)
    v_hi = np.full((vw, vh), 10**9, dtype=np.int32)
    for dx, dz, _ in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_lo[sl] = np.maximum(v_lo[sl], 16 * layers)
        v_hi[sl] = np.minimum(v_hi[sl], 16 * (layers + 1))

    final_v = np.where(
        v_fixed,
        fixed_int,
        np.where(v_lo <= v_hi, np.clip(np.rint(t_smooth).astype(np.int32), v_lo, v_hi), np.rint(orig_v).astype(np.int32)),
    )

    # Precompute near-pond land ring (distance <= 3.5 blocks from water) for dark boggy shore transitions
    near_pond_arr = np.zeros((w, h), dtype=bool)
    for ix in range(w):
        for iz in range(h):
            if is_water[ix, iz]:
                for dx in range(-3, 4):
                    for dz in range(-3, 4):
                        if dx * dx + dz * dz <= 11:
                            jx, jz = ix + dx, iz + dz
                            if 0 <= jx < w and 0 <= jz < h and not is_water[jx, jz]:
                                near_pond_arr[jx, jz] = True

    mat_grid = [[""] * h for _ in range(w)]
    for ix in range(w):
        wx = gx0 + ix
        for iz in range(h):
            wz = gz0 + iz
            mat_grid[ix][iz] = _raw_land_material(wx, wz, zgrid[ix][iz], bool(near_pond_arr[ix, iz]))
    mat_grid = _speckle_filter(mat_grid, land_edit, {"overlook_camp", "culvert_apron", "footpath"}, zgrid)

    # Precompute smooth-clamped water bed depths (guaranteeing |delta_bed| <= 1 EVERYWHERE -> 0 ONE_WAY_DROP_TRAP!)
    bed_grid = np.full((w, h), 72, dtype=np.int32)
    for ix in range(w):
        wx = gx0 + ix
        for iz in range(h):
            wz = gz0 + iz
            if is_water[ix, iz]:
                p_dep = pond_basin_field(wx + 0.5, wz + 0.5)
                if p_dep >= 2.25:
                    bed_grid[ix, iz] = 69
                elif p_dep >= 1.35:
                    bed_grid[ix, iz] = 70
                else:
                    bed_grid[ix, iz] = 71
            else:
                bed_grid[ix, iz] = int(layers[ix, iz])
    # Clamp water bed so every water cell is within <= 1 block of EVERY 4-neighbor (land or water!)
    for _ in range(8):
        changed = False
        for ix in range(1, w - 1):
            for iz in range(1, h - 1):
                if not is_water[ix, iz]:
                    continue
                nb_max = max(bed_grid[ix + 1, iz], bed_grid[ix - 1, iz], bed_grid[ix, iz + 1], bed_grid[ix, iz - 1])
                req = min(71, nb_max - 1)
                if bed_grid[ix, iz] < req:
                    bed_grid[ix, iz] = req
                    changed = True
        if not changed:
            break

    # Emit ALL land & uniform-water columns cleanly inside ALLOWED_BOUNDS!
    for ix in range(w):
        wx = gx0 + ix
        if not (X0 <= wx <= X1):
            continue
        for iz in range(h):
            wz = gz0 + iz
            if not (Z0 <= wz <= Z1):
                continue

            if not edit[ix, iz]:
                ctx.final_y[(wx, wz)] = int(orig_y[ix, iz])
                ctx.final_mat[(wx, wz)] = ctx.orig_mat[(wx, wz)].split(":")[-1]
                continue

            # A. UNIFORM Y=72 WATER BASIN + SUBMERGED TOXIC SLUDGE BED (Y=69..71) + FLUSH TOXIC SCUM SLICKS
            if is_water[ix, iz]:
                bed_y = int(bed_grid[ix, iz])

                # Clear everything above WATER_Y (73..82) — ZERO floating water or legacy debris!
                for cy in range(WATER_Y + 1, 83):
                    p = (wx, cy, wz)
                    if p not in ctx.kept_tree_cells and wb.name(p) not in AIR:
                        wb.put(p, state("air"))

                # Solid impermeable clay/stone sub-bed below bed_y
                for fy in range(67, bed_y):
                    wb.set_block(wx, fy, wz, "clay" if fy == bed_y - 1 else "stone")

                # Macro-patched submerged toxic sludge bed (glowing HD slime_block plume from twin pipes!)
                d_plume, _ = polyline_dist_and_h(
                    float(wx), float(wz),
                    [(-4429.0, 3647.0, 0.0), (-4436.0, 3651.0, 0.0), (-4443.0, 3659.0, 0.0), (-4446.0, 3669.0, 0.0)],
                )
                d_plume_b, _ = dist_to_segment(float(wx), float(wz), -4429.0, 3652.0, -4441.0, 3657.0)
                dp = min(d_plume, d_plume_b)
                n_sl = fbm_2d(wx, wz, scale=6.0, salt=709)
                if wx >= -4451 and (dp < 3.8 + 2.4 * (n_sl - 0.35)):
                    bed_mat = "slime_block" if (dp < 2.8 or n_sl > 0.42) else "clay"
                elif wx >= -4452 and n_sl > 0.62:
                    bed_mat = "netherrack"
                elif n_sl < 0.36:
                    bed_mat = "podzol"
                elif n_sl < 0.65:
                    bed_mat = "clay"
                else:
                    bed_mat = "gravel"

                # Organic flowing streaky toxic Kissel algal scum slick at Y=72 (exact water height 14/16 = 72.875!)
                # Forms a natural tapered chemical plume oozing WSW out of BOTH culvert pipes + tiny drifting tendrils
                # (ZERO circular blobs, ZERO dry-land slime!)
                d_stream_a, t_a = dist_to_segment(float(wx), float(wz), -4432.0, 3647.2, -4438.5, 3651.0)
                d_stream_b, t_b = dist_to_segment(float(wx), float(wz), -4432.0, 3652.0, -4443.5, 3658.5)
                d_wisp_1, t_w1 = dist_to_segment(float(wx), float(wz), -4444.0, 3661.5, -4447.5, 3666.0)
                w_noise = fbm_2d(wx, wz, scale=4.0, salt=827)
                slick_a = (wx <= -4433) and (d_stream_a < (1.45 - 0.55 * t_a) + 0.55 * (w_noise - 0.48))
                slick_b = (wx <= -4433) and (d_stream_b < (1.65 - 0.95 * t_b) + 0.65 * (w_noise - 0.45))
                slick_w = (d_wisp_1 < (1.05 - 0.35 * t_w1) + 0.45 * (w_noise - 0.52)) and (w_noise > 0.46)
                is_toxic_slick = (slick_a or slick_b or slick_w) and (
                    not any(
                        not is_water[ix + dx, iz + dz]
                        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                        if 0 <= ix + dx < w and 0 <= iz + dz < h
                    )
                )

                if is_toxic_slick:
                    # Solid damp clay/sludge underneath up to Y=71 so ZERO water beneath solid/framed blocks!
                    for fy in range(69, WATER_Y):
                        wb.set_block(wx, fy, wz, "clay")
                    wb.put_collapsible((wx, WATER_Y, wz), "slime_block", "up", (14, 14, 14, 14), rot_split=False)
                    ctx.final_y[(wx, wz)] = WATER_Y
                    ctx.final_mat[(wx, wz)] = "slime_block"
                    wb.features["surface_toxic_slicks"] += 1
                    continue

                wb.set_block(wx, bed_y, wz, bed_mat)
                # Fill 100% uniform still water from bed_y+1 through WATER_Y (72)!
                for wy in range(bed_y + 1, WATER_Y + 1):
                    wb.set_block(wx, wy, wz, "water", level="0")

                ctx.final_y[(wx, wz)] = bed_y
                ctx.final_mat[(wx, wz)] = bed_mat
                wb.features["water_columns"] += 1
                if bed_mat == "slime_block":
                    wb.features["submerged_slime_beds"] += 1
                continue

            # B. LAND COLUMNS — STRICT SINGLE-LAYER FRAMEDBLOCKS SOLVER!
            ny = int(layers[ix, iz])
            oy = int(orig_y[ix, iz])
            ztag = zgrid[ix][iz]
            hs_c = [
                int(final_v[ix, iz]),
                int(final_v[ix, iz + 1]),
                int(final_v[ix + 1, iz + 1]),
                int(final_v[ix + 1, iz]),
            ]
            depths = tuple(max(0, min(16, h16 - ny * 16)) for h16 in hs_c)

            if ztag == "overlook_camp":
                ny = 76
                depths = (16, 16, 16, 16)
            elif ztag == "culvert_apron":
                ny = 72
                depths = (16, 16, 16, 16)
            elif all(d == 0 for d in depths):
                ny -= 1
                depths = (16, 16, 16, 16)

            # Shoreline immediate rim (touching water): ALWAYS full solid block at Y=72 (top=73.0)
            # so there are ZERO tiny water-to-air seams AND ZERO 2-block cliffs into water!
            adj_water = any(
                is_water[ix + dx, iz + dz]
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                if 0 <= ix + dx < w and 0 <= iz + dz < h
            )
            if adj_water:
                ny = 72
                depths = (16, 16, 16, 16)

            mat = mat_grid[ix][iz]

            # Clear ALL old blocks/slopes/water above ny (never touching kept trees!)
            for cy in range(ny + 1, max(oy, ny, 79) + 3):
                if cy > Y1:
                    break
                p = (wx, cy, wz)
                if p in ctx.kept_tree_cells:
                    continue
                cn = wb.name(p)
                if cn not in AIR:
                    wb.put(p, state("air"))

            # Solid soil backing below ny (clears any buried legacy water or framed blocks!)
            sub_mat = "stone" if ztag in ("rock_ridge", "culvert_core", "culvert_apron") else "dirt"
            for fy in range(69, ny):
                p = (wx, fy, wz)
                if p in ctx.kept_tree_cells:
                    continue
                cn = wb.name(p)
                if cn in AIR | CLEARABLE_FLORA or cn in ("minecraft:water", FRAME) or fy >= ny - 2:
                    wb.set_block(wx, fy, wz, sub_mat)

            if all(d == 16 for d in depths):
                wb.set_block(wx, ny, wz, mat)
            else:
                # Guarantee minimum visible depth >= 1 on every corner so zero paper-thin Z-fighting slivers!
                depths = tuple(max(1, d) for d in depths)
                camo_props = {"snowy": "false"} if mat == "grass_block" else None
                wb.put_collapsible((wx, ny, wz), mat, "up", depths, rot_split=False, camo_props=camo_props)
                ctx.framed_terrain_cols.add((wx, wz))
                wb.features["single_layer_terrain_slopes"] += 1

            ctx.final_y[(wx, wz)] = ny
            ctx.final_mat[(wx, wz)] = mat


# =============================================================================
# PHASE 3: MONUMENTAL SOVIET CONCRETE INDUSTRIAL DRAIN CULVERT & VALVE DECK
# =============================================================================

def phase3_build_soviet_drain_culvert(wb: StudioWorkbench, ctx: SiteContext):
    """Build the 12 m wide Soviet concrete drainage headwall, twin protruding 5x5-outer /
    3x3-hollow-bore discharge pipes, sloped wing buttresses, cracked concrete aprons,
    open-sky 2-block-wide north concrete access stairs, wide upper valve deck, and continuous bunker_cable + deng_1!
    """
    # Coordinate anchor (shifted 1 block south to Z=3644..3655 so North stairs at Z=3642..3643 have 100% OPEN SKY!):
    # - Main headwall face: X = -4428, buried culvert chamber: X = -4427..-4422, Z = 3644..3655
    # - Upper valve/inspection deck floor: Y = 77 (walking Y = 78, full 3 m open aisle X=-4427..-4425!)
    # - Twin protruding cylindrical discharge pipes: X = -4432..-4428 (4 m projection!)
    #   * Pipe A (North): Z_c = 3647 (outer Z=3645..3649, hollow 3x3 bore Z=3646..3648, Y=72..74!)
    #   * Pipe B (South): Z_c = 3652 (outer Z=3650..3654, hollow 3x3 bore Z=3651..3653, Y=72..74!)

    # 3A. Main Reinforced-Concrete Headwall & Deep Twin Culvert Chambers (X=-4428..-4422, Z=3644..3655, Y=69..77)
    for x in range(-4428, -4421):
        for z in range(3644, 3656):
            ctx.framed_terrain_cols.discard((x, z))
            for y in range(69, 82):
                p = (x, y, z)
                if p in ctx.kept_tree_cells:
                    continue
                if y >= 78:
                    if wb.name(p) not in AIR:
                        wb.put(p, state("air"))
                    continue

                in_bore_a = (3646 <= z <= 3648) and (72 <= y <= 74) and (x <= -4424)
                in_bore_b = (3651 <= z <= 3653) and (72 <= y <= 74) and (x <= -4424)
                if in_bore_a or in_bore_b:
                    if y == 72:
                        wb.set_block(x, y, z, "water", level="0")
                    else:
                        wb.set_block(x, y, z, "air")
                    continue

                if y == 71 and x <= -4424 and (3646 <= z <= 3648 or 3651 <= z <= 3653):
                    wb.set_block(x, y, z, "slime_block" if (x + z) % 3 != 0 else "clay")
                    continue

                # Upper Concrete Inspection Deck (Y=77)
                if y == 77:
                    if x == -4428:
                        wb.set_block(x, y, z, "chiseled_stone_bricks" if z in (3644, 3649, 3650, 3655) else "brown_terracotta")
                    elif x <= -4423:
                        h = det_hash(x, y, z, 311)
                        wb.set_block(x, y, z, "clay" if h < 0.25 else ("smooth_stone" if h < 0.72 else "stone_bricks"))
                    else:
                        # Organic hillside earth cap tucking the back of the concrete culvert cleanly into the hill!
                        wb.set_block(x, y, z, "coarse_dirt" if z % 3 == 0 else "grass_block")
                    continue

                # Front Headwall Architectural Facade (X=-4428, Y=69..76)
                if x == -4428:
                    is_pil = z in (3644, 3649, 3650, 3655)
                    if y <= 71:
                        mat = "magenta_wool"
                    elif y == 76:
                        mat = "chiseled_stone_bricks" if is_pil else "stone_bricks"
                    elif is_pil:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        h = det_hash(x, y, z, 319)
                        mat = "cracked_stone_bricks" if h < 0.16 else ("clay" if y == 72 else "stone_bricks")
                    wb.set_block(x, y, z, mat)
                else:
                    if (3645 <= z <= 3654) and (71 <= y <= 75):
                        wb.set_block(x, y, z, "netherrack" if y == 75 else "clay")
                    else:
                        wb.set_block(x, y, z, "stone")

    # Smooth single-layer grassy hillside berm behind the culvert (X=-4421..-4420, Z=3645..3654)
    for z in range(3645, 3655):
        for bx, dw, de in ((-4421, 14, 7), (-4420, 7, 2)):
            p_top = (bx, 77, z)
            if p_top in ctx.kept_tree_cells or (bx, 76, z) in ctx.kept_tree_cells:
                continue
            if any((bx, yy, z) in ctx.kept_tree_cells for yy in range(74, 80)):
                continue
            ctx.framed_terrain_cols.discard((bx, z))
            for fy in range(73, 77):
                wb.set_block(bx, fy, z, "dirt")
            wb.put_collapsible(p_top, "grass_block", "up", up_ew(dw, de), rot_split=False, camo_props={"snowy": "false"})
            ctx.framed_terrain_cols.add((bx, z))

    # Concrete Overhang Lintel projecting 1 block West at (-4429, 77, 3644..3655)
    for z in range(3644, 3656):
        if z in (3644, 3645, 3654, 3655):
            wb.set_block(-4429, 77, z, "stone_bricks")
        else:
            wb.put_collapsible((-4429, 77, z), "stone_bricks", "down", (8, 8, 16, 16))
        wb.put_collapsible((-4429, 78, z), "brown_terracotta", "up", up_ew(3, 9))

    # 3B. Bold Sloped Brutalist Wing Buttresses framing the Outfall Channel (Z=3644 & Z=3655, X=-4433..-4429)
    for bz in (3644, 3655):
        steps = [
            (-4429, 75, up_ew(12, 16)),
            (-4430, 75, up_ew(8, 16)),
            (-4431, 74, up_ew(6, 16)),
            (-4432, 73, up_ew(5, 16)),
            (-4433, 73, up_ew(2, 10)),
        ]
        for bx, top_y, depths in steps:
            ctx.framed_terrain_cols.discard((bx, bz))
            for fy in range(70, top_y):
                mat = "magenta_wool" if fy <= 72 else ("emerald_ore" if (bx == -4432 and fy == 73) else "stone_bricks")
                wb.set_block(bx, fy, bz, mat)
            if bx == -4432 and top_y == 73:
                wb.set_block(bx, 73, bz, "emerald_ore")
                wb.put_collapsible((bx, 74, bz), "stone_bricks", "up", up_ew(4, 12))
            else:
                wb.put_collapsible((bx, top_y, bz), "stone_bricks" if bx != -4433 else "mossy_cobblestone", "up", depths)
            for cy in range(top_y + 2, 80):
                if (bx, cy, bz) not in ctx.kept_tree_cells and wb.name((bx, cy, bz)) not in AIR:
                    if not (bx == -4429 and cy in (76, 77, 78)):
                        wb.put((bx, cy, bz), state("air"))

    # 3C. TWO HUGE PROTRUDING CYLINDRICAL CONCRETE/STEEL DISCHARGE PIPES (X=-4432..-4429, 4 m projection!)
    #     Pipe A (North): Z_c = 3647 (outer Z=3645..3649, 3x3 hollow bore Z=3646..3648, Y=72..74!)
    #     Pipe B (South): Z_c = 3652 (outer Z=3650..3654, 3x3 hollow bore Z=3651..3653, Y=72..74, ruptured lip!)
    for p_idx, z_c in enumerate((3647, 3652)):
        for x in range(-4432, -4428):
            is_collar = x in (-4430, -4432)
            shell_mat = "redstone_ore" if is_collar else "stone_bricks"
            rust_mat = "nether_bricks" if x == -4432 else "terracotta"

            for z in range(z_c - 2, z_c + 3):
                ctx.framed_terrain_cols.discard((x, z))
                wb.set_block(x, 70, z, "magenta_wool")
            wb.set_block(x, 71, z_c - 2, "clay")
            wb.set_block(x, 71, z_c + 2, "clay")
            for zi in (z_c - 1, z_c, z_c + 1):
                wb.set_block(x, 71, zi, "slime_block")
                if x == -4432 and zi == z_c:
                    # Glowing toxic seepage tongue right at the pipe discharge lip (flush at 14/16 = 72.875!)
                    wb.set_block(x, 71, zi, "clay")
                    wb.put_collapsible((x, 72, zi), "slime_block", "up", (14, 14, 14, 14), rot_split=False)
                else:
                    wb.set_block(x, 72, zi, "water", level="0")
                wb.set_block(x, 73, zi, "air")
                wb.set_block(x, 74, zi, "air")

            for y in (72, 73, 74):
                if y == 74:
                    if not (p_idx == 1 and x == -4432):
                        wb.put_collapsible((x, y, z_c - 2), shell_mat, "up", up_ns(2, 12))
                        wb.put_collapsible((x, y, z_c + 2), shell_mat, "up", up_ns(12, 2))
                    else:
                        wb.set_block(x, y, z_c - 2, "air")
                        wb.set_block(x, y, z_c + 2, "air")
                else:
                    smat = rust_mat if (y == 72 and is_collar) else shell_mat
                    wb.set_block(x, y, z_c - 2, smat)
                    wb.set_block(x, y, z_c + 2, smat)

            if not (p_idx == 1 and x == -4432):
                wb.put_collapsible((x, 75, z_c - 1), shell_mat, "up", up_ns(5, 14))
                wb.put_collapsible((x, 75, z_c), rust_mat if is_collar else shell_mat, "up", (15, 15, 15, 15))
                wb.put_collapsible((x, 75, z_c + 1), shell_mat, "up", up_ns(14, 5))
            else:
                wb.put_collapsible((x, 75, z_c - 1), "mossy_cobblestone", "up", (3, 9, 12, 5))
                wb.set_block(x, 75, z_c, "air")
                wb.set_block(x, 75, z_c + 1, "air")

            for zi in range(z_c - 2, z_c + 3):
                for cy in range(76, 80):
                    if (x, cy, zi) not in ctx.kept_tree_cells and wb.name((x, cy, zi)) not in AIR:
                        if not (x == -4429 and cy in (76, 77, 78)):
                            wb.put((x, cy, zi), state("air"))

        # Corroded broken rusted iron outfall grate bars recessed inside dark mouths (X=-4429, Y=73..74)
        put_bars(wb, -4429, 74, z_c - 1, n=True)
        put_bars(wb, -4429, 73, z_c - 1, n=True)
        put_bars(wb, -4429, 74, z_c + 1, s=True)
        if p_idx == 0:
            put_bars(wb, -4429, 74, z_c, n=True, s=True)

    # 3D. Cracked Concrete Outfall Maintenance Aprons (North Z=3642..3643 & South Z=3656..3657, X=-4435..-4429, Y=72!)
    for x in range(-4435, -4428):
        for z in (3642, 3643, 3656, 3657):
            ctx.framed_terrain_cols.discard((x, z))
            for fy in (70, 71):
                wb.set_block(x, fy, z, "stone")
            h = det_hash(x, 72, z, 349)
            if x == -4435 or z in (3642, 3657):
                mat = "mossy_cobblestone" if h < 0.62 else "chiseled_stone_bricks"
            else:
                mat = "stone_bricks" if h < 0.55 else ("clay" if h < 0.80 else "smooth_stone")
            wb.set_block(x, 72, z, mat)
            for cy in range(73, 79):
                if (x, cy, z) not in ctx.kept_tree_cells and wb.name((x, cy, z)) not in AIR:
                    wb.put((x, cy, z), state("air"))
    # Extended south headwall pier at (-4428, 70..77, 3656) backing dian_xiang_5 + vertical bunker_cable riser!
    for y in range(70, 78):
        wb.set_block(-4428, y, 3656, "magenta_wool" if y <= 72 else ("chiseled_stone_bricks" if y == 77 else "gray_wool"))
    wb.set_block(-4429, 77, 3656, "stone_bricks")
    wb.put_collapsible((-4429, 78, 3656), "brown_terracotta", "up", up_ew(3, 9))

    # 3E. 100% Open-Sky Walkable 2-Block-Wide Concrete Service Steps up North Shoulder (Z=3642..3643, X=-4430..-4426!)
    #     5 smooth stairs: X=-4430 (73.75) -> -4429 (74.75) -> -4428 (75.75) -> -4427 (76.75) -> -4426 (77.75) -> -4425 (78.0)!
    #     EVERY step delta is <= 1.00 m -> 100% bidirectional UP & DOWN walkability!
    for step, sx in enumerate(range(-4430, -4425)):  # -4430, -4429, -4428, -4427, -4426
        sy = 73 + step  # 73, 74, 75, 76, 77
        for sz in (3642, 3643):
            ctx.framed_terrain_cols.discard((sx, sz))
            for fy in range(70, sy):
                wb.set_block(sx, fy, sz, "stone_bricks" if fy == sy - 1 else "stone")
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            for cy in range(sy + 1, sy + 5):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))
    # Top concrete landing at X=-4425..-4423, Z=3642..3643 (Y=77) seamlessly joining Upper Valve Deck (Z=3644..3655, Y=77)
    # AND stepping smoothly down East at X=-4422..-4420 (Y=76..75) into the NE Woodland Trail!
    for sx in (-4425, -4424, -4423):
        for sz in (3642, 3643):
            ctx.framed_terrain_cols.discard((sx, sz))
            for fy in range(72, 77):
                wb.set_block(sx, fy, sz, "stone")
            wb.set_block(sx, 77, sz, "stone_bricks")
            for cy in range(78, 82):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))
    for sx, sy in ((-4422, 76), (-4421, 75), (-4420, 75)):
        for sz in (3642, 3643, 3644):
            ctx.framed_terrain_cols.discard((sx, sz))
            for fy in range(72, sy):
                wb.set_block(sx, fy, sz, "dirt")
            wb.set_block(sx, sy, sz, "gravel" if sz == 3643 else "coarse_dirt")
            for cy in range(sy + 1, sy + 5):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))

    # 3E-2. Walkable 2-Block-Wide South Concrete Access Steps (X=-4426..-4425, Z=3656..3658)
    #       Connects Upper Valve Deck (Z=3655, 78.0) seamlessly down to South Hillside & East Bank Trail
    #       (Z=3656: 77.75 -> Z=3657: 76.75 -> Z=3658: 75.75 -> Z=3659: 75.0 -> Z=3660: 74.0 -> 73.2!)
    #       EVERY single transition delta <= 1.00 m -> 100% dry bidirectional walkable loop!
    for sz, sy in ((3656, 77), (3657, 76), (3658, 75)):
        for sx in (-4426, -4425):
            ctx.framed_terrain_cols.discard((sx, sz))
            for fy in range(72, sy):
                wb.set_block(sx, fy, sz, "stone_bricks" if fy == sy - 1 else "stone")
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for cy in range(sy + 1, sy + 5):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))
    # Smooth gravel landings at Z=3659 (Y=74 -> 75.0) & Z=3660 (Y=73 -> 74.0) joining East Bank Trail!
    for sz, sy in ((3659, 74), (3660, 73)):
        for sx in (-4426, -4425):
            ctx.framed_terrain_cols.discard((sx, sz))
            for fy in range(71, sy):
                wb.set_block(sx, fy, sz, "dirt")
            wb.set_block(sx, sy, sz, "gravel" if sz == 3659 else "coarse_dirt")
            for cy in range(sy + 1, sy + 5):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))

    # Solid concrete low curb along East Deck edge (X=-4422, Y=78, Z=3645..3654) tucking cleanly into grassy berm
    # so ZERO 1-block pinch alleys exist behind deck props AND all deck props sit 100% on full flat concrete!
    for cz in range(3645, 3655):
        if (-4422, 78, cz) not in ctx.kept_tree_cells:
            wb.set_block(-4422, 77, cz, "dirt")
            wb.put_collapsible((-4422, 78, cz), "grass_block", "up", up_ew(8, 12), rot_split=False, camo_props={"snowy": "false"})

    # 3F. Upper Culvert Concrete Deck Industrial Valve Manifold, Manhole & Safety Rail (Y=78..80)
    #     Shifted cleanly to East edge (X=-4424..-4423) so West walkway X=-4427..-4425 is a full 3.0 m wide (0 pinches!)
    wb.set_block(-4426, 78, 3647, "iron_trapdoor", facing="west", half="bottom", open="false", powered="false", waterlogged="false")

    # Soviet Discharge Sluice Valve Assembly over Pipe B (-4424..-4423, 78..80, 3651..3652)
    wb.set_block(-4424, 78, 3651, "redstone_ore")
    wb.set_block(-4424, 79, 3651, "anvil", facing="north")
    put_post(wb, (-4424, 80, 3651), "terracotta", axis="y")
    wb.set_block(-4423, 78, 3651, "cyan_terracotta")
    wb.set_block(-4423, 79, 3651, "white_glazed_terracotta", facing="west")  # Soviet gauge & valve panel "Б"!
    wb.set_block(-4423, 78, 3652, "nether_bricks")
    wb.set_block(-4423, 79, 3652, "lever", face="floor", facing="west", powered="false")
    put_post(wb, (-4424, 78, 3652), "nether_bricks", axis="y")
    put_post(wb, (-4424, 79, 3652), "nether_bricks", axis="y")

    # Rusted industrial safety guardrails along the western headwall drop (X=-4428, Y=78, Z=3645..3654)
    for rz in range(3645, 3655):
        if rz in (3645, 3649, 3654):
            put_post(wb, (-4428, 78, rz), "terracotta", axis="y")
        else:
            put_bars(wb, -4428, 78, rz, n=True, s=True)

    # 3G. Industrial Bulkhead Lamp (`deng_1`) & 100% Continuous Zero-Stub `raidpack:bunker_cable` Network!
    #     Power source: `dian_xiang_5` at (-4429, 73, 3656) (height 1.29 m -> top at Y=74.29)
    #     Vertical riser on solid concrete wall X=-4428: (-4429, 75..76, 3656) wall_east
    #     Continuous horizontal headwall conduit: (-4429, 76, 3655..3646) wall_east (backed 100% by X=-4428!)
    #     Terminates directly into working industrial lamp `deng_1` at (-4429, 76, 3645) flush under solid (-4429, 77, 3645)!
    assert wb.place_prop(
        "deng_1", (-4429, 76, 3645), "west",
        role="Промышленный фонарь водосброса", group="Коллектор S14", allow_floating=True,
    ), "CRITICAL: Failed to place culvert bulkhead lamp deng_1!"
    wb.set_block(-4429, 76, 3655, "air")
    wb.set_block(-4429, 75, 3655, "stone_bricks")
    wb.route_bunker_cable((-4429, 75, 3656), (-4429, 76, 3656), mount="wall_east", require_min_len=2)
    c_horiz = wb.route_bunker_cable((-4429, 76, 3655), (-4429, 76, 3646), mount="wall_east", require_min_len=6)
    assert c_horiz == 10, f"Expected 10 horizontal headwall bunker_cable blocks, got {c_horiz}"

    wb.features["soviet_drain_culvert"] = 1


# =============================================================================
# PHASE 4: CORRODED DEAD SPRUCE SNAGS, DROWNED LOGS & WILD ZONE SHORE FLORA
# =============================================================================

def phase4_deadwood_and_flora(wb: StudioWorkbench, ctx: SiteContext):
    """Add 4 grounded corroded `minecraft:spruce_wood` snags & half-submerged logs (bark on all 6 faces!)
    plus subtle wild grass/fern along outer dry meadows. ZERO cut-log rings, ZERO floating wood!
    """
    snags = [
        # 1. Half-submerged fallen spruce trunk jutting from NW mud bank into toxic shallows
        (
            (-4451, 3650),
            [(0, 0, 0, "x"), (1, 0, 0, "x"), (2, 0, 0, "x"), (2, 0, 1, "z"), (3, 0, 1, "x"), (4, 0, 1, "x")],
            [],
        ),
        # 2. Twisted dead spruce snag gripping the SW toxic shore (inside cordon_boundary!)
        (
            (-4449, 3681),
            [
                (0, 0, 0, "y"), (0, 1, 0, "y"), (0, 2, 0, "y"),
                (1, 2, 0, "x"), (1, 3, 0, "y"), (1, 3, -1, "z"), (2, 3, -1, "x"),
                (-1, 1, 0, "x"),
            ],
            [(2, 3, -2, "south", 2), (1, 2, -1, "south", 2)],
        ),
        # 3. Corroded leaning deadwood snag on the North-Central bank overlooking the culvert outfall
        (
            (-4444, 3644),
            [
                (0, 0, 0, "y"), (0, 1, 0, "y"), (0, 2, 0, "y"),
                (0, 2, 1, "z"), (1, 2, 1, "x"), (1, 3, 1, "y"), (1, 3, 2, "z"),
            ],
            [(1, 3, 3, "north", 2)],
        ),
        # 4. Half-drowned driftwood log along the SE toxic lagoon edge
        (
            (-4437, 3675),
            [(0, 0, 0, "x"), (-1, 0, 0, "x"), (-2, 0, 0, "x"), (-2, 0, -1, "z"), (-3, 0, -1, "x")],
            [],
        ),
    ]

    placed = 0
    for (rx, rz), segs, vines in snags:
        base_y = ctx.final_y.get((rx, rz), 72)
        if (rx, rz) in ctx.water_cols:
            base_y = WATER_Y - 1
        # Ground the root column solidly on podzol/clay
        wb.set_block(rx, base_y, rz, "podzol")
        for dx, dy, dz, ax in segs:
            p = (rx + dx, base_y + 1 + dy, rz + dz)
            if not wb.in_bounds(p) or p in ctx.kept_tree_cells:
                continue
            # Ensure horizontal fallen logs sit grounded on a shallow mud/podzol bar (never floating over water/air!)
            if dy == 0:
                for gy in range(69, p[1]):
                    if wb.name((p[0], gy, p[2])) in AIR | {"minecraft:water"}:
                        wb.set_block(p[0], gy, p[2], "podzol")
            if wb.name(p) in AIR | CLEARABLE_FLORA | {"minecraft:water"}:
                wb.set_block(*p, "spruce_wood", axis=ax)
                wb.features["spruce_wood_deadwood"] += 1
        for vdx, vdy, vdz, vface, vlen in vines:
            f_off = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0)}[vface]
            top_p = (rx + vdx, base_y + 1 + vdy, rz + vdz)
            adj = (top_p[0] + f_off[0], top_p[1] + f_off[1], top_p[2] + f_off[2])
            if wb.name(adj) != "minecraft:spruce_wood":
                continue
            vprops = {d: ("true" if d == vface else "false") for d in ("north", "south", "east", "west", "up")}
            for step in range(vlen):
                vp = (top_p[0], top_p[1] - step, top_p[2])
                if vp[1] <= WATER_Y or vp in ctx.kept_tree_cells or wb.name(vp) not in AIR:
                    break
                wb.set_block(*vp, "vine", **vprops)
                wb.features["hanging_vines"] += 1
        placed += 1
    wb.features["deadwood_snags"] = placed

    # Subtle wild Zone grass / fern / dead_bush on untouched flat grass_block meadow (strictly off footpaths & camps!)
    for (wx, wz), ny in ctx.final_y.items():
        if (wx, wz) in ctx.water_cols or (wx, wz) in ctx.framed_terrain_cols or (wx, wz) in ctx.locked_cols:
            continue
        if ctx.final_mat.get((wx, wz)) != "grass_block":
            continue
        # Stay clear of camp plateau, culvert, and trails
        if -4434 <= wx <= -4416 and (3640 <= wz <= 3657 or 3676 <= wz <= 3688):
            continue
        above = (wx, ny + 1, wz)
        if not wb.in_bounds(above) or above in ctx.kept_tree_cells or wb.name(above) not in AIR:
            continue
        hv = det_hash(wx, ny, wz, 409)
        if hv < 0.08:
            wb.set_block(*above, "dead_bush" if (wx <= -4434 and wz >= 3646 and hv < 0.03) else ("fern" if hv < 0.05 else "grass"))
            wb.features["wild_flora"] += 1


# =============================================================================
# PHASE 5: SAFE ELEVATED SE ECOLOGIST / STALKER OBSERVATION NOOK (X=-4427..-4418, Z=3679..3686)
# =============================================================================

def phase5_build_overlook_nook(wb: StudioWorkbench, ctx: SiteContext):
    """Build ONE compact, atmospheric stalker/ecologist observation nook on the elevated SE grassy
    rocky ridge (standing Y=77, +4..5 m above pond, >= 15 m from toxic edge, ~30 m inside cordon_boundary!).
    """
    # 5A. Dress level camp terrace floor (Y=76) with natural compacted earth, gravel & cobblestone hearth (ZERO bright concrete!)
    for x in range(-4427, -4418):
        for z in range(3679, 3687):
            ctx.framed_terrain_cols.discard((x, z))
            for fy in (74, 75):
                wb.set_block(x, fy, z, "dirt")
            if -4426 <= x <= -4424 and 3681 <= z <= 3683:
                mat = "cobblestone" if (x, z) == (-4425, 3682) else "gravel"
            elif -4424 <= x <= -4419 and 3684 <= z <= 3686:
                mat = "gravel" if (x + z) % 2 == 0 else "coarse_dirt"
            else:
                mat = "coarse_dirt" if det_hash(x, 76, z, 513) < 0.70 else "gravel"
            wb.set_block(x, 76, z, mat)
            for cy in range(77, 83):
                if (x, cy, z) not in ctx.kept_tree_cells and wb.name((x, cy, z)) not in AIR:
                    wb.put((x, cy, z), state("air"))

    # 5B. Low Curved Natural Dry-Stone Windbreak Wall along South & SE Edge (mossy_cobblestone + andesite!)
    for x in range(-4424, -4418):
        wb.set_block(x, 77, 3686, "mossy_cobblestone" if x in (-4424, -4421, -4419) else "andesite")
        if x in (-4424, -4419):
            wb.set_block(x, 78, 3686, "mossy_cobblestone")
        else:
            wb.put_collapsible((x, 78, 3686), "andesite", "up", up_ns(6, 12))
    # Short return wing on SE corner (X=-4419, Z=3685)
    wb.set_block(-4419, 77, 3685, "mossy_cobblestone")
    wb.put_collapsible((-4419, 78, 3685), "andesite", "up", up_ew(6, 12))

    # 5C. Grounded Open-Sided Olive Military Tarp Lean-To Canopy (`lapis_ore`, Y=80, 3.0 m clear headroom!)
    #     Slender realistic `framed_post` (`spruce_wood` camo) timber shelter poles (ZERO bulky 1x1 tree-trunk blocks!)
    for px, pz, y_lo in ((-4424, 3684, 77), (-4419, 3684, 77), (-4424, 3686, 79), (-4419, 3686, 79)):
        for py in range(y_lo, 80):
            put_post(wb, (px, py, pz), "spruce_wood", axis="y", camo_props={"axis": "y"})

    # Sloped single-layer olive military tarp canopy (`lapis_ore`, Y=80, draining south behind windbreak)
    for x in range(-4424, -4418):
        wb.put_collapsible((x, 80, 3684), "lapis_ore", "up", up_ns(11, 8))
        wb.put_collapsible((x, 80, 3685), "lapis_ore", "up", up_ns(8, 5))
        wb.put_collapsible((x, 80, 3686), "lapis_ore", "up", up_ns(5, 2))

    # 5D. Low Weathered Boulders on the NW Rim + Grounded Spruce Log Seats facing open-air campfire (-4425, 77, 3682)!
    wb.put_collapsible((-4427, 77, 3681), "andesite", "up", (4, 8, 12, 7))
    wb.put_collapsible((-4427, 77, 3682), "mossy_cobblestone", "up", (7, 5, 10, 11))
    wb.put_collapsible((-4425, 77, 3680), "spruce_wood", "up", (8, 8, 8, 8), camo_props={"axis": "x"})
    wb.put_collapsible((-4424, 77, 3680), "spruce_wood", "up", (8, 8, 8, 8), camo_props={"axis": "x"})
    wb.put_collapsible((-4423, 77, 3682), "spruce_wood", "up", (8, 8, 8, 8), camo_props={"axis": "z"})

    # 5E. Slender Dark Weathered Field Radio Antenna Mast rising beside SE corner (-4419, 80..84, 3686)
    put_post(wb, (-4419, 80, 3686), "terracotta", axis="y")
    for ay in (81, 82, 83):
        put_post(wb, (-4419, ay, 3686), "nether_bricks", axis="y")
    put_bars(wb, -4419, 84, 3686)

    wb.features["overlook_observation_nook"] = 1


# =============================================================================
# PHASE 6: DECLARATIVE LAYOUTSOLVER PROPS & CLUTTER (ZERO SILENT DROPS!)
# =============================================================================

def phase6_place_props(wb: StudioWorkbench, ctx: SiteContext):
    with wb.create_solver() as solver:
        # Strictly reserve ALL walkable footpaths, culvert access steps, upper 3m deck walkway & camp entry!
        solver.reserve_corridor(-4423, -4414, 75, 3681, 3683, height=4, label="east_approach_trail")
        solver.reserve_corridor(-4427, -4424, 77, 3679, 3680, height=3, label="camp_nw_exit")
        solver.reserve_corridor(-4432, -4430, 73, 3656, 3676, height=4, label="east_bank_trail")
        solver.reserve_corridor(-4431, -4424, 73, 3642, 3643, height=6, label="culvert_north_stairs")
        solver.reserve_corridor(-4427, -4425, 78, 3644, 3654, height=3, label="culvert_upper_deck_walk")

        dropped: list[str] = []

        def must_place(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                dropped.append(
                    f"{pid}@{pos} (front={front}, role={role}): {solver.rejected[-1] if solver.rejected else 'none'}"
                )
            return item

        # === A. SOVIET CONCRETE CULVERT OUTFALL & SUMP APRON PROPS ===
        # 1. Culvert electrical pump breaker box directly feeding vertical bunker_cable riser at (-4429, 75..76, 3656)!
        must_place("dian_xiang_5", (-4429, 73, 3656), "west", "Силовой щит дренажного коллектора", "Коллектор S14", require_front_clear=False)

        # 2. Spilled & leaking chemical drums along South & North cracked concrete outfall aprons
        must_place("du_yao_tong_1", (-4434, 73, 3656), "north", "Протекающая химбочка у водосброса", "Коллектор S14", require_front_clear=False)
        must_place("sfz_youtong", (-4435, 73, 3657), "south", "Корродированная бочка реагентов", "Коллектор S14", require_front_clear=False)
        must_place("du_yao_tong_2", (-4434, 73, 3643), "north", "Бочка с биомаркировкой у северного крыла", "Коллектор S14", require_front_clear=False)

        # 3. Upper culvert deck chemical storage strictly along East edge (100% supported on flat Y=77 concrete, 0 overhang & 0 pinch!)
        for ux in (-4424, -4423):
            for uz in (3646, 3647, 3648, 3649):
                wb.set_block(ux, 77, uz, "stone_bricks")
        must_place("you_tong_1", (-4424, 78, 3648), "west", "Штабель химических бочек на площадке коллектора", "Коллектор S14", raw_facing="west", require_front_clear=False)
        must_place("sfz_youtong", (-4423, 78, 3648), "west", "Резервная химбочка у откоса", "Коллектор S14", require_front_clear=False)
        must_place("shui_xiang_1", (-4423, 78, 3655), "west", "Повреждённый химконтейнер IBC на площадке коллектора", "Коллектор S14", require_front_clear=False)

        # 4. Warning hazard sign (`sfz_biaozhi`) seated flush on level east-bank gravel trail verge facing SOUTH!
        for sx, sz, sy in (
            (-4429, 3664, 73), (-4429, 3663, 73),
            (-4434, 3663, 72), (-4434, 3664, 72),
        ):
            ctx.framed_terrain_cols.discard((sx, sz))
            wb.set_block(sx, sy, sz, "gravel" if sy == 73 else "mossy_cobblestone")
            for cy in range(sy + 1, sy + 4):
                if (sx, cy, sz) not in ctx.kept_tree_cells and wb.name((sx, cy, sz)) not in AIR:
                    wb.put((sx, cy, sz), state("air"))
        must_place("sfz_biaozhi", (-4429, 74, 3664), "south", "Предупреждающий знак химопасности у тропы", "Коллектор S14", require_front_clear=False)

        # 5. Abandoned concrete pipe relic & rusted drum along the damp SE sump bank
        must_place("sfz_shuiniguan", (-4434, 73, 3663), "west", "Сброшенная бетонная труба на берегу", "Берег заводи", require_front_clear=False)
        must_place("sfz_youtong", (-4434, 73, 3664), "north", "Брошенная бочка у берега", "Берег заводи", require_front_clear=False)

        # 6. Concrete apron rubble & industrial spill debris (role-linked clutter, strictly off main routes!)
        must_place("sfz_dishanganluodeshitouzuan", (-4435, 73, 3643), "west", "Обломки бетонного оголовка", "Мусор коллектора", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-4435, 73, 3656), "north", "Битый бетон у южного откоса", "Мусор коллектора", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-4423, 78, 3647), "west", "Канистра на крыше коллектора", "Коллектор S14", require_front_clear=False)
        must_place("sfz_laji_5", (-4433, 73, 3657), "south", "Технический сор у водосброса", "Мусор коллектора", require_front_clear=False)
        must_place("sfz_laji_4", (-4424, 78, 3654), "north", "Упаковка и сор у задвижек", "Мусор коллектора", require_front_clear=False)

        # === B. SAFE ELEVATED SE OBSERVATION NOOK PROPS (X=-4427..-4419, Z=3679..3686, Y=77) ===
        # 1. Open-air campfire on cobblestone hearth (-4425, 77, 3682), >= 3 m from tarp & >= 18 m from toxic water!
        must_place("sfz_gouhuo", (-4425, 77, 3682), "west", "Кострище наблюдательного поста", "Наблюдательный пост", require_front_clear=False)

        # 2. Sheltered Ecologist / Stalker Field Station under the olive tarp (Z=3684..3685, facing NORTH toward pond!)
        #    Compact field table (-4421, 77, 3685) with rugged field analyzer laptop (`bi_ji_ben`) on top!
        must_place("sfz_lansezhuozi", (-4421, 77, 3685), "north", "Полевой столик пробоотбора", "Наблюдательный пост", raw_facing="north", require_front_clear=False)
        must_place("bi_ji_ben", (-4421, 78, 3685), "north", "Полевой анализатор проб Киселя", "Наблюдательный пост", allow_tabletop=True, require_front_clear=False)
        #    Observer chair tucked cleanly in front of table (-4421, 77, 3684) facing south toward analyzer
        must_place("sfz_dengzi", (-4421, 77, 3684), "south", "Стул наблюдателя-эколога", "Наблюдательный пост", require_front_clear=False)
        #    Field sampling supply crate (`sfz_cangkuxiangzi`, 3-cell wide? Check cells! Facing north -> spans X=-4423..-4421?
        #    Wait: visual bounds [-0.44..1.44] = 3 blocks along X when facing north! Put centered at (-4423, 77, 3685) -> occupies X=-4424..-4422?
        #    (-4424, 77, 3685) is FREE (front post is at 3684, back post at 3686)! Let's check (-4423, 77, 3685) -> proxy at -4424 and -4422!
        #    That sits cleanly between (-4424, 3686) and (-4421, 3685) with ZERO overlap!
        must_place("sfz_cangkuxiangzi", (-4423, 77, 3685), "north", "Контейнер для полевых проб", "Наблюдательный пост", require_front_clear=False)
        #    Vintage field radio sitting cleanly on top of the sampling crate (-4423, 78, 3685)!
        must_place("sfz_laoshishouyinji", (-4423, 78, 3685), "north", "Полевая рация связи с базой", "Наблюдательный пост", allow_tabletop=True, require_front_clear=False)
        #    Tool chest & first-aid kit along SE corner (-4420, 77, 3685) & (-4420, 77, 3684)
        must_place("sfz_gongjuxiang", (-4420, 77, 3685), "west", "Инструментальный ящик отбора проб", "Наблюдательный пост", require_front_clear=False)
        must_place("sfz_yiliaoxiangzi", (-4420, 77, 3684), "west", "Походная хим-аптечка", "Наблюдательный пост", require_front_clear=False)
        #    Portable detector case & stalker backpack beside the sampling table & campfire seats
        must_place("sfz_peijianxiang", (-4422, 77, 3684), "north", "Кейс портативного детектора", "Наблюдательный пост", require_front_clear=False)
        must_place("sfz_lvsebeibao", (-4423, 77, 3680), "south", "Рюкзак сталкера у сиденья", "Наблюдательный пост", require_front_clear=False)

        # 3. Role-linked outdoor camp clutter (ration cans, empty bottle, sample log sheets, trash — strictly off paths!)
        must_place("sfz_dishangguantou_1", (-4424, 77, 3681), "south", "Банки пайка у костра", "Мусор поста", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-4426, 77, 3683), "north", "Пустая бутылка у кострища", "Мусор поста", require_front_clear=False)
        must_place("sfz_wenjian_33", (-4423, 77, 3684), "north", "Полевые записи замеров", "Мусор поста", require_front_clear=False)
        must_place("sfz_laji_4", (-4424, 77, 3683), "west", "Бытовой сор на краю стоянки", "Мусор поста", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 7: HARD AUDIT & ENGINEERING INVARIANTS
# =============================================================================

def phase7_assert_invariants(wb: StudioWorkbench, ctx: SiteContext):
    # 1. ZERO cobwebs, ZERO banned/legacy blocks anywhere inside ALLOWED_BOUNDS!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                p = (x, y, z)
                n = wb.name(p)
                assert n not in BANNED_MATERIALS, f"Banned material {n} survived at {p}!"
                # ZERO water above uniform pond level WATER_Y (72)!
                if n == "minecraft:water":
                    assert y <= WATER_Y, f"High/floating water survived at {p}!"
                    assert wb.name((x, WATER_Y, z)) == "minecraft:water", (
                        f"Water column {(x, z)} top is below uniform WATER_Y={WATER_Y} (waterfall step bug)!"
                    )
                    # Verify still water level=0
                    lvl = get(get(wb.current(p), "Properties", {}), "level", "0")
                    assert str(lvl) == "0", f"Non-still water level={lvl} at {p}!"
                # ZERO dry exposed full slime_block (full slime_block stays submerged under WATER_Y water;
                # flush Y=72 surface slicks use framed_collapsible_block[slime_block] inside the pond only!)
                if n == "minecraft:slime_block":
                    assert y < WATER_Y and wb.name((x, y + 1, z)) == "minecraft:water", (
                        f"Dry/exposed slime_block at {p} (must stay submerged under water)!"
                    )

    # 2. ZERO double-stacked FramedBlocks terrain slopes in ANY (x, z) column!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            soil_frames = []
            for y in range(Y0, Y1 + 1):
                p = (x, y, z)
                if wb.name(p) == FRAME:
                    be = wb.bes.get(p) if p in wb.edits else wb.view.entities.get(p)
                    cm = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                    if cm in SOIL_BLOCKS:
                        soil_frames.append(y)
            assert len(soil_frames) <= 1, f"Double-stacked terrain FramedBlocks at {(x, z)}: Y={soil_frames}!"

    # 3. ZERO floating leaf chunks left behind from the 5 removed trees; 100% of kept trees untouched!
    for p in ctx.removable_tree_cells:
        assert "leaves" not in wb.name(p) and "_log" not in wb.name(p), f"Leftover removed tree block at {p}!"
    for p in ctx.kept_tree_cells:
        if wb.in_bounds(p):
            assert p not in wb.edits, f"Kept tree block was modified at {p}!"

    # 4. Safe camp distance invariant: campfire >= 15 m from every toxic water cell & strictly inside cordon_boundary!
    water_top_cells = [
        (x, z) for x in range(X0, X1 + 1) for z in range(Z0, Z1 + 1)
        if wb.name((x, WATER_Y, z)) == "minecraft:water"
    ]
    assert len(water_top_cells) >= 350, f"Pond unexpectedly small: {len(water_top_cells)} water columns"
    camp_fire = (-4425, 3682)
    min_water_dist = min(math.hypot(camp_fire[0] - wx, camp_fire[1] - wz) for wx, wz in water_top_cells)
    assert min_water_dist >= 15.0, f"Observation camp campfire too close to toxic pond: {min_water_dist:.1f} m < 15 m!"
    assert camp_fire[0] >= -4442, f"Campfire outside safe interior X>=-4442: {camp_fire}"
    wb.features["camp_min_water_dist_m"] = round(min_water_dist, 1)

    # 5. Cable & prop landing assertions
    deng_cnt = sum(1 for p in wb.prop_log if p["id"] == "deng_1")
    assert deng_cnt == 1, f"Expected 1 culvert bulkhead deng_1 light, got {deng_cnt}"
    cable_cnt = sum(
        1 for x in range(X0, X1 + 1) for z in range(Z0, Z1 + 1) for y in range(Y0, Y1 + 1)
        if wb.name((x, y, z)) == "raidpack:bunker_cable"
    )
    assert cable_cnt == 12, f"Expected 12 continuous bunker_cable blocks, got {cable_cnt}"
    assert len(wb.prop_log) >= 26, f"Expected >= 26 props placed, got {len(wb.prop_log)}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    ctx = phase0_survey(wb)
    phase1_purge_legacy(wb, ctx)
    phase2_terrain_and_pond(wb, ctx)
    phase3_build_soviet_drain_culvert(wb, ctx)
    phase4_deadwood_and_flora(wb, ctx)
    phase5_build_overlook_nook(wb, ctx)
    phase6_place_props(wb, ctx)
    phase7_assert_invariants(wb, ctx)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Write standalone preview world (region/*.mca + project_y_zones.json) WITHOUT touching saves/projecty-world!"""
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

    # Copy surrounding region files covering +80 m context for wide aerial renders
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-10, -9, -8):
        for rz in (6, 7, 8):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes transactionally to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export dry-run preview world here (NEVER touches live world)")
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
        backup_prefix="projecty-cordon-s14-toxic-pond-",
        description="Wave 2 09B: West Toxic Pond / Chemical Drain Sump (S14)",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
