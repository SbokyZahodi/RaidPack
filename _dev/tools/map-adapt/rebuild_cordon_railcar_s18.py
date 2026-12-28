"""Wave 2 Builder 07B: Soviet Railcar S18 (ПМС-18 служебно-технический вагон) & Ballasted Railway Siding Spur in Cordon.

Disjoint Ownership Bounds (inclusive):
  X = -3926 .. -3856
  Y =    78 ..    98
  Z =  3378 ..  3434

Architectural & Engineering Masterplan (Benchmark: Svalka Depot `build_rolling_stock` & `build_railway_tracks_and_buffers`):
  1. Main Diagonal Railway Embankment Cleanup (Z=3378..3414, railbed Y=86):
     - Purges 100% of all ~181 legacy Stalwar `minecraft:cobweb` blocks inside ownership bounds (hard assertion: 0 cobwebs!).
     - Cleans and reinforces the diagonal railway boundary `iron_bars` fence with grounded steel `framed_post` stanchions
       while opening a clean turnout throat (`X=-3924..-3905`) for the industrial siding spur and preserving seamless
       continuity at the perimeter borders (`X=-3926`, `X=-3856`, `Z=3378`).
     - Dresses the diagonal gravel embankment roadbed (`Y=86`) with compacted ballast variation and weathered timber ties.
  2. Curved -> Straight Ballasted Industrial Siding Spur & Buffer Stop (X=-3922..-3860, railbed Y=86, rails Y=87):
     - Smoothly curves off the main diagonal railway at `X=-3922..-3903` using continuous twin `minecraft:rail` curves
       on compacted `gravel` ballast + `minecraft:spruce_wood` sleepers, straightening onto dead-level East-West track
       (`Z_c = 3418`, 2 m broad gauge `Z=3417` & `Z=3419` `detector_rail`, center `Z=3418` `powered_rail`, matching
       Svalka Depot's exact track standard).
     - Terminates cleanly at a grounded heavy Soviet Steel+Timber Railway Buffer Stop (`Тупиковый упор`, `X=-3863..-3860`)
       with concrete footings, `emerald_ore` hazard-striped timber bumper beam, angled FramedBlocks steel back-braces,
       and compacted ballast earth-stop prism.
     - Trackside railway details: manual switch stand (`Стрелочный перевод`, `X=-3912, Z=3417`), Soviet shunting signal
       post & trackside relay cabinet (`X=-3902..-3901, Z=3414`), spare `spruce_wood` sleeper stack, and single-layer
       `framed_collapsible_block` ballast-to-meadow terrain blending (ZERO double-stacked grass slopes!).
  3. Svalka Depot-Tier Soviet Railcar S18 (`X=-3897..-3871`, couplers `-3898`/`-3870`, `Z=3416..3420`, `Y=87..93`):
     - Articulated Twin Bogies (`X=-3893..-3890` & `X=-3878..-3875`) with sculpted HD forged-steel wheelsets (`anvil` /
       dark steel hubs) resting directly on the 2 m gauge rails, `framed_post` horizontal steel axles (`Z=3418`),
       suspended FramedBlocks bogie sideframes/coil-spring bolsters (`Z=3416, 3420`), continuous steel rails running
       unbroken under the entire car body and BETWEEN the bogie axles, plus underframe battery box & compressed-air
       brake cylinder tank (`X=-3886..-3881`).
     - Authentic Soviet Coach Ends (`X=-3898` & `X=-3870`): central SA-3 automatic couplers (`framed_post` drawbar +
       coupler head), twin protruding round buffers (`obsidian`/`black_wool` FramedBlocks), corrugated rubber end
       gangway diaphragms (`Суфле`), vertical steel roof-access ladders, and `emerald_ore` hazard buffer-beam corners.
     - Recessed End Vestibules (`Западный тамбур X=-3896..-3894`, `Восточный тамбур X=-3874..-3872`) with 2-block-wide
       open boarding doorways, grounded 2-tier rusty steel boarding stairs (`nether_brick_stairs`), vertical grab rails,
       and wide gravel boarding aprons (West South, West North, and East South — 100% unobstructed bidirectional access!).
     - Sleek 5-block-wide curved Soviet ЦМВ roof (`5 -> 13 -> 16 -> 13 -> 5` smooth FramedBlocks profile at `Y=92`)
       crowned with TsAGI roof mushroom ventilators and an insulated potbelly stove chimney flue (`Y=93`).
     - Spacious 3.0 m wide x 3.0 m tall interior (`Z=3417..3419`, `Y=89..91`) with continuous 2.0 m wide unobstructed
       corridor (`Z=3418..3419`), 2 compartment partitions, West electrical switchboard (`dian_xiang_5`) + battery bank
       (`sfz_dianping`) feeding a continuous overhead `raidpack:bunker_cable` bus to 3 working `deng_1` emergency lights,
       wooden stalker bunk, mess table with vintage radio & rations, iron potbelly stove (`sfz_bilu_1`), track-crew
       workbench with vise (`sfz_lantugongjutai`), locker, stash gear, and realistic floor clutter.
     - 100% HD STALKER_X256 allowlist (ZERO `green_terracotta`, ZERO `black_concrete`, ZERO `cyan_wool`, ZERO vanilla lights,
       ZERO `cobweb`, ZERO silent prop drops!).

Dry-run / preview by default; NEVER run `--apply` during builder validation.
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

# Strict disjoint ownership bounds (inclusive)
ALLOWED_BOUNDS = (-3926, -3856, 78, 98, 3378, 3434)
X0, X1, Y0, Y1, Z0, Z1 = ALLOWED_BOUNDS

# Verification bbox covers the entire railcar, siding spur, turnout throat, buffer stop & boarding aprons
VERIFY_BBOX = (-3924, -3858, 84, 95, 3404, 3428)

# REAL OUTSIDE SURFACE ENTRANCES (strictly outside the railcar & steps!)
VERIFY_SPEC = {
    "entrances": [
        [-3918, 87, 3412],  # West turnout throat on main railway embankment
        [-3896, 87, 3424],  # South-West meadow approach pad -> West South boarding steps
        [-3873, 87, 3424],  # South-East meadow approach pad -> East South boarding steps
        [-3896, 87, 3412],  # North trackside path -> West North boarding steps
    ]
}

POST_BLOCK = "framedblocks:framed_post"

# Coach constants (aligned cleanly on straight level siding Z_c = 3418, ballast Y = 86, rails Y = 87)
TRACK_Z = 3418
RAIL_N = 3417
RAIL_S = 3419
BALLAST_Y = 86
RAIL_Y = 87
DECK_Y = 88      # Coach steel chassis & floor slab (interior feet at Y = 89)
FLR_Y = 89       # Interior standing floor Y (head at 90.8, ceiling at 92.0 -> 3.0 m clear height!)
WIN_Y = 90       # Eye-level window belt
FRIEZE_Y = 91    # Upper wall frieze, ceiling cable bus & deng_1 emergency lamps
ROOF_Y = 92      # Smooth curved Soviet ЦМВ roof (5 -> 13 -> 16 -> 13 -> 5)
EQUIP_Y = 93     # Roof deflectors & stove flue

CAR_X0, CAR_X1 = -3897, -3871  # 27 m coach body (couplers at -3898 and -3870)
CAR_Z0, CAR_Z1 = 3416, 3420    # 5 m outer width -> 3.0 m clear interior (Z=3417..3419)
AXLE_XS = (-3893, -3890, -3878, -3875)
BOGIE_SPANS = (range(-3893, -3889), range(-3878, -3874))

# Strictly forbidden legacy / ugly blocks inside our ownership bounds
BANNED_MATERIALS = frozenset({
    "minecraft:cobweb",
    "minecraft:green_terracotta",
    "minecraft:black_concrete",
    "minecraft:cyan_wool",
    "minecraft:nether_quartz_ore",
})

# Curved turnout centerline z_c(x) branching smoothly from main diagonal embankment (X=-3922, Z=3412)
# onto straight East-West siding (X=-3902..-3864, Z=3418).
def siding_center_z(x: int) -> int:
    if x >= -3902:
        return 3418
    if x >= -3904:
        return 3417
    if x >= -3907:
        return 3416
    if x >= -3911:
        return 3415
    if x >= -3915:
        return 3414
    if x >= -3919:
        return 3413
    return 3412


def main_embankment_center_z(x: float) -> float:
    """Linear centerline fit of the live SW->NE diagonal main railway embankment across X=-3926..-3856."""
    # Surveyed: X=-3924 -> Z~3409.5, X=-3900 -> Z~3397.8, X=-3880 -> Z~3389.0, X=-3860 -> Z~3379.0
    return 3409.5 - 0.48 * (x + 3924.0)


def put_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    """Place a FramedBlocks slender steel/concrete post with strict HD camo."""
    full = material if ":" in material else "minecraft:" + material
    assert full not in BANNED_MATERIALS, f"Banned camo {full} at {pos}"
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


def put_bars(wb: StudioWorkbench, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def _allow_safe_area(wb: StudioWorkbench):
    """Allow edits inside ALLOWED_BOUNDS while protecting any trees/chests/examplemod/raidpack doors."""
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                if any(t in on for t in ("_leaves", "_log", "_wood")):
                    continue
                wb.allow_protected.add(p)


def _sample_natural_ground(wb: StudioWorkbench) -> dict[tuple[int, int], float]:
    """Sample exact pre-edit natural terrain top height (in world Y float) across ALLOWED_BOUNDS + 1 m halo."""
    heights: dict[tuple[int, int], float] = {}
    legacy_skip = {
        "minecraft:iron_bars", "minecraft:cobweb", "minecraft:green_terracotta",
        "minecraft:yellow_terracotta", "minecraft:brown_wool", "minecraft:glass",
        "minecraft:smooth_stone_slab", "minecraft:nether_quartz_ore",
        "minecraft:spruce_leaves", "minecraft:spruce_wood", "minecraft:cobblestone_wall",
    }
    for x in range(X0 - 1, X1 + 2):
        for z in range(Z0 - 1, Z1 + 2):
            top = 84.0
            for y in range(95, 77, -1):
                blk = wb.view.block((x, y, z))
                n = get(blk, "Name", "")
                if n in AIR or n in legacy_skip:
                    continue
                if n == "framedblocks:framed_collapsible_block":
                    be = wb.view.entities.get((x, y, z))
                    if be is not None and get(be, "face", 1) == 1:
                        off = int(get(be, "offsets", 0))
                        ds = [16 - ((off >> (5 * i)) & 31) for i in range(4)]
                        top = y + (sum(ds) / 4.0) / 16.0
                    else:
                        top = y + 0.5
                    break
                top = float(y + 1)
                break
            heights[(x, z)] = top
    return heights


# =============================================================================
# PHASE 1: PURGE LEGACY COBWEBS & OLD RAILCAR + MAIN EMBANKMENT CLEANUP
# =============================================================================

def phase1_purge_and_embankment(wb: StudioWorkbench):
    """Purge all 181 legacy cobwebs, clear legacy boxy S18 railcar, and tidy the diagonal main embankment."""
    # 1A. Purge EVERY cobweb anywhere inside ALLOWED_BOUNDS (including border columns!)
    purged_webs = 0
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                if wb.name((x, y, z)) == "minecraft:cobweb":
                    wb.set_block(x, y, z, "air")
                    purged_webs += 1
    wb.features["cobwebs_purged"] = purged_webs

    # 1B. Completely remove legacy boxy S18 railcar (X=-3895..-3870, Z=3415..3422, Y=86..93)
    legacy_car_mats = {
        "minecraft:green_terracotta", "minecraft:yellow_terracotta",
        "minecraft:brown_wool", "minecraft:glass",
        "minecraft:smooth_stone_slab", "minecraft:nether_quartz_ore",
    }
    for x in range(-3896, -3869):
        for z in range(3415, 3423):
            for y in range(86, 94):
                if wb.name((x, y, z)) in legacy_car_mats:
                    wb.set_block(x, y, z, "air")

    # 1C. Open clean turnout throat on the South fence of the diagonal embankment (X=-3924..-3903)
    #     AND open a clean trackside crew gate at X=-3897..-3894 so players can pass between embankment & siding!
    #     Keep North fence intact (minus cobwebs!) and East South fence intact (X>=-3893) for border continuity.
    fence_cols_kept: list[tuple[int, int]] = []
    for x in range(X0, X1 + 1):
        zc = main_embankment_center_z(x)
        for z in range(Z0, Z1 + 1):
            is_south_side = z > zc
            has_bar = (wb.name((x, 87, z)) == "minecraft:iron_bars") or (wb.name((x, 88, z)) == "minecraft:iron_bars")
            if not has_bar:
                continue
            # Clear south fence across the entire siding turnout throat & West North boarding walkway!
            if is_south_side and (-3924 <= x <= -3894):
                for y in (87, 88, 89):
                    if wb.name((x, y, z)) == "minecraft:iron_bars":
                        wb.set_block(x, y, z, "air")
                continue
            fence_cols_kept.append((x, z))

    # Upgrade every ~7th kept fence post (strictly interior to bounds) to a grounded rusted steel framed_post
    for x, z in fence_cols_kept:
        if x in (X0, X1) or z in (Z0, Z1):
            continue
        if (x + z) % 7 == 0 and wb.name((x, 86, z)) not in AIR:
            put_post(wb, (x, 87, z), "terracotta", axis="y")
            put_post(wb, (x, 88, z), "terracotta", axis="y")

    # 1D. Subtle compacted ballast texture on the main diagonal gravel roadbed (Y=86, zero dark polka-dots!)
    for x in range(X0 + 1, X1):
        zc = main_embankment_center_z(x)
        for z in range(Z0 + 1, Z1):
            if wb.name((x, 86, z)) != "minecraft:gravel":
                continue
            if wb.name((x, 87, z)) not in AIR:
                continue
            dz = abs(z - zc)
            if dz <= 3.2 and det_hash(x, 86, z, 19) < 0.22:
                wb.set_block(x, 86, z, "andesite" if det_hash(x, 86, z, 23) < 0.58 else "cobblestone")


# =============================================================================
# PHASE 2: SINGLE-LAYER BALLAST EMBANKMENT & CONTINUOUS TERRAIN BLENDING
# =============================================================================

def phase2_grade_siding_and_blend_terrain(wb: StudioWorkbench, nat_h: dict[tuple[int, int], float]):
    """Grade the siding ballast prism & boarding aprons cleanly to Y=86 (top=87.0) and smoothly blend
    all surrounding ground to untouched border terrain via a strict SINGLE-LAYER FramedBlocks heightfield!
    """
    # Define target top surface height (world float Y: 87.0 means full block at Y=86!)
    # Interior edit window keeps the outer 1-block border (X0, X1, Z0, Z1) 100% flush with neighbors!
    flat_pad: set[tuple[int, int]] = set()
    ballast_cols: set[tuple[int, int]] = set()
    apron_cols: set[tuple[int, int]] = set()

    # Siding ballast prism from turnout throat (X=-3922) to buffer stop (X=-3860)
    for x in range(-3922, -3859):
        zc = siding_center_z(x)
        half_w = 2 if x < -3902 else 2
        for z in range(zc - half_w, zc + half_w + 1):
            flat_pad.add((x, z))
            ballast_cols.add((x, z))

    # Wide unobstructed gravel boarding aprons on South (Z=3421..3424) & North-West (Z=3413..3415)
    for x in range(-3899, -3868):
        for z in range(3421, 3425):
            flat_pad.add((x, z))
            apron_cols.add((x, z))
    for x in range(-3904, -3892):
        for z in range(3412, 3416):
            flat_pad.add((x, z))
            apron_cols.add((x, z))
    # Switch stand & signal post footings
    for x in range(-3914, -3910):
        for z in range(3416, 3419):
            flat_pad.add((x, z))
            apron_cols.add((x, z))
    for x in range(-3904, -3900):
        for z in range(3413, 3416):
            flat_pad.add((x, z))
            apron_cols.add((x, z))

    # Compute smooth distance-blended continuous target heightfield in the siding zone (X=-3925..-3857, Z=3405..3432)
    # Only touch columns that are inside the siding/apron/blend zone AND south of the main embankment fence!
    blend_box = (-3925, -3857, 3405, 3432)
    bx0, bx1, bz0, bz1 = blend_box

    # Protect columns north of main embankment centerline from accidental regrading
    def in_editable_blend(x: int, z: int) -> bool:
        if not (bx0 <= x <= bx1 and bz0 <= z <= bz1):
            return False
        if (x, z) in flat_pad:
            return True
        # Stay cleanly clear of kept main-embankment fence & north meadow
        zc_main = main_embankment_center_z(x)
        if z <= zc_main + 4.5 and x >= -3903:
            return False
        if z <= zc_main + 1.5:
            return False
        # Only regrade within 6 blocks of flat_pad!
        return True

    # Precompute Euclidean distance to nearest flat_pad cell for smooth 5.5 m embankments
    target_h: dict[tuple[int, int], float] = dict(nat_h)
    editable_blend: set[tuple[int, int]] = set()
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            if not in_editable_blend(x, z):
                continue
            if (x, z) in flat_pad:
                target_h[(x, z)] = 87.0
                editable_blend.add((x, z))
                continue
            # Check distance to flat_pad within radius 6
            best_d2 = 999.0
            for dx in range(-6, 7):
                for dz in range(-6, 7):
                    if (x + dx, z + dz) in flat_pad:
                        d2 = dx * dx + dz * dz
                        if d2 < best_d2:
                            best_d2 = d2
            if best_d2 <= 36.0:
                d = math.sqrt(best_d2)
                # Smoothstep blend from 87.0 at d=0 to natural height at d=6.0
                t = max(0.0, min(1.0, (d - 0.5) / 5.5))
                s = t * t * (3.0 - 2.0 * t)
                nh = nat_h[(x, z)]
                target_h[(x, z)] = 87.0 * (1.0 - s) + nh * s
                editable_blend.add((x, z))

    # Vertex-averaged single-layer heightfield solver (SKILL.md Section 4: ZERO double-stacked grass slopes!)
    # Vertex (vx, vz) sits at corner of cells (vx-1, vz-1), (vx, vz-1), (vx-1, vz), (vx, vz).
    def vertex_h(vx: int, vz: int) -> float:
        vals = [
            target_h.get((vx - 1, vz - 1), 86.0),
            target_h.get((vx, vz - 1), 86.0),
            target_h.get((vx - 1, vz), 86.0),
            target_h.get((vx, vz), 86.0),
        ]
        # Snap vertices touching flat_pad cleanly to 87.0 so ballast/apron edges meet with 0 step!
        if any((px, pz) in flat_pad for px in (vx - 1, vx) for pz in (vz - 1, vz)):
            if all(v >= 86.55 for v in vals):
                return 87.0
        return sum(vals) / 4.0

    for (x, z) in sorted(editable_blend):
        # Clear any old blocks/slopes above Y=85 up to Y=90 first (so NEVER double-stacked!)
        for y in range(85, 91):
            cur = wb.name((x, y, z))
            if cur not in AIR and cur != "minecraft:iron_bars":
                wb.set_block(x, y, z, "air")

        if (x, z) in flat_pad:
            # Solid substrate down to Y=83..85 and flat top block at Y=86
            for y in range(83, 86):
                if wb.name((x, y, z)) in AIR:
                    wb.set_block(x, y, z, "dirt")
            if (x, z) in ballast_cols:
                h = det_hash(x, 86, z, 31)
                bmat = "gravel" if h < 0.78 else ("andesite" if h < 0.90 else "cobblestone")
                wb.set_block(x, 86, z, bmat)
            else:
                # Boarding apron: compacted gravel/dirt path with natural edges
                h = det_hash(x, 86, z, 37)
                if z == 3424:
                    amat = "coarse_dirt" if h < 0.55 else ("gravel" if h < 0.80 else "grass_block")
                else:
                    amat = "gravel" if h < 0.62 else ("coarse_dirt" if h < 0.88 else "cobblestone")
                wb.set_block(x, 86, z, amat)
            continue

        # Smooth single-layer sloped transition cell
        # FramedBlocks face="up" corner order: (NW, SW, SE, NE) = ((x,z), (x,z+1), (x+1,z+1), (x+1,z))
        vh = [vertex_h(x, z), vertex_h(x, z + 1), vertex_h(x + 1, z + 1), vertex_h(x + 1, z)]
        # Choose single layer L so all 4 corners lie cleanly in [L, L+1] (clamping gently if delta > 1)
        h_max = max(vh)
        layer_y = int(math.ceil(h_max - 1e-4)) - 1
        layer_y = max(83, min(86, layer_y))
        depths = tuple(max(1, min(16, int(round((v - layer_y) * 16.0)))) for v in vh)

        # Solid dirt backing underneath layer_y
        for y in range(82, layer_y):
            if wb.name((x, y, z)) in AIR or wb.name((x, y, z)) == "framedblocks:framed_collapsible_block":
                wb.set_block(x, y, z, "dirt")

        # Choose coherent natural material (ballast shoulder -> coarse_dirt -> grass_block)
        near_ballast = any(
            (x + dx, z + dz) in ballast_cols for dx in (-1, 0, 1) for dz in (-1, 0, 1)
        )
        near_apron = any(
            (x + dx, z + dz) in apron_cols for dx in (-1, 0, 1) for dz in (-1, 0, 1)
        )
        h = det_hash(x, layer_y, z, 41)
        if near_ballast:
            smat = "gravel" if h < 0.65 else "coarse_dirt"
        elif near_apron:
            smat = "coarse_dirt" if h < 0.55 else "grass_block"
        else:
            smat = "grass_block" if h < 0.85 else "coarse_dirt"

        if depths == (16, 16, 16, 16):
            wb.set_block(x, layer_y, z, smat)
        else:
            camo_props = {"snowy": "false"} if smat == "grass_block" else None
            wb.put_collapsible((x, layer_y, z), smat, "up", depths, rot_split=False, camo_props=camo_props)


# =============================================================================
# PHASE 3: CONTINUOUS 2m GAUGE SIDING TRACK, TURNOUT CURVE & SOVIET BUFFER STOP
# =============================================================================

def phase3_tracks_turnout_and_buffer(wb: StudioWorkbench):
    """Build the curved turnout + straight 2m gauge siding track (Svalka Depot standard) + Soviet Buffer Stop."""
    # 3A. Crisp 3-block-wide Timber Sleepers (`spruce_wood`, axis="z") directly under the 2m rail gauge
    #     with clean compacted gravel shoulders outside (Z = zc-2, zc+2) — zero chunky 5-block dark patches!
    for x in range(-3923, -3863):
        zc = siding_center_z(x)
        for z in range(zc - 2, zc + 3):
            if x % 2 == 0 and (zc - 1 <= z <= zc + 1):
                wb.set_block(x, BALLAST_Y, z, "spruce_wood", axis="z")
            else:
                bmat = "gravel" if det_hash(x, BALLAST_Y, z, 53) < 0.86 else "andesite"
                wb.set_block(x, BALLAST_Y, z, bmat)

    # 3B. Curved Turnout Twin Rails (X=-3923..-3903, Y=87) branching cleanly off the main diagonal embankment!
    for dz in (-1, 1):
        for x in range(-3923, -3902):
            z_cur = siding_center_z(x) + dz
            z_prev = siding_center_z(x - 1) + dz if x > -3923 else z_cur
            if z_cur > z_prev:
                wb.set_block(x, RAIL_Y, z_prev, "rail", shape="south_west", waterlogged="false")
                wb.set_block(x, RAIL_Y, z_cur, "rail", shape="north_east", waterlogged="false")
            else:
                wb.set_block(x, RAIL_Y, z_cur, "rail", shape="east_west", waterlogged="false")

    # 3C. Straight Level 2m Broad-Gauge Siding Track (X=-3902..-3864, Z_c=3418, Y=87)
    #     Matches Svalka Depot verbatim: detector_rail at Z=3417 & Z=3419, powered_rail at Z=3418!
    for x in range(-3902, -3863):
        wb.set_block(x, RAIL_Y, RAIL_N, "detector_rail", shape="east_west", powered="false", waterlogged="false")
        wb.set_block(x, RAIL_Y, TRACK_Z, "powered_rail", shape="east_west", powered="false", waterlogged="false")
        wb.set_block(x, RAIL_Y, RAIL_S, "detector_rail", shape="east_west", powered="false", waterlogged="false")

    # 3D. Grounded Heavy Soviet Steel + Timber Railway Buffer Stop (`Тупиковый упор`, X=-3863..-3860, Z=3416..3420)
    for x in range(-3863, -3859):
        for z in range(3416, 3421):
            wb.set_block(x, BALLAST_Y, z, "stone_bricks" if z in (3417, 3418, 3419) else "cobblestone")

    # Front vertical steel impact uprights (X=-3863, Y=87) + Chamfered Hazard Bumper Crossbar (X=-3863, Y=88)
    wb.set_block(-3863, 87, 3417, "obsidian")
    wb.set_block(-3863, 87, 3418, "stone_bricks")
    wb.set_block(-3863, 87, 3419, "obsidian")
    # Timber + yellow-black hazard bumper beam at Y=88 (exact buffer height = coach buffer beam Y=88!)
    wb.put_collapsible((-3863, 88, 3416), "nether_bricks", "up", (10, 10, 10, 10))
    wb.set_block(-3863, 88, 3417, "emerald_ore")
    wb.set_block(-3863, 88, 3418, "spruce_wood", axis="z")
    wb.set_block(-3863, 88, 3419, "emerald_ore")
    wb.put_collapsible((-3863, 88, 3420), "nether_bricks", "up", (10, 10, 10, 10))
    # Soviet red-steel dead-end stop marker post & target plate (X=-3863, Y=89, Z=3418)
    put_post(wb, (-3863, 89, 3418), "terracotta", axis="y")

    # Rear angled steel A-frame back-braces (X=-3862..-3860, Z=3417 & 3419) + compacted gravel stop prism (Z=3418)
    for rz in (3417, 3419):
        wb.set_block(-3862, 87, rz, "terracotta")
        wb.put_collapsible((-3862, 88, rz), "nether_bricks", "up", (16, 16, 4, 4))
        wb.put_collapsible((-3861, 87, rz), "terracotta", "up", (16, 16, 6, 6))
        wb.set_block(-3860, 87, rz, "stone_bricks")
    wb.set_block(-3862, 87, 3418, "gravel")
    wb.put_collapsible((-3861, 87, 3418), "gravel", "up", (14, 14, 6, 6))
    wb.put_collapsible((-3860, 87, 3418), "gravel", "up", (6, 6, 2, 2))
    wb.features["rail_buffer_stops"] = 1

    # 3E. Trackside Manual Railway Switch Stand (`Стрелочный перевод`, X=-3912, Z=3417)
    wb.set_block(-3912, BALLAST_Y, 3417, "stone_bricks")
    wb.set_block(-3913, BALLAST_Y, 3417, "stone_bricks")
    wb.put_collapsible((-3912, 87, 3417), "terracotta", "up", (10, 10, 10, 10))
    wb.set_block(-3913, 87, 3417, "lever", face="floor", facing="north", powered="false")
    put_post(wb, (-3912, 88, 3417), "gray_wool", axis="y")
    wb.features["railway_switch_stands"] = 1

    # 3F. Sleek Soviet Shunting Signal Mast (`Маневровый светофор`, X=-3902, Z=3414) — monolithic vertical head!
    wb.set_block(-3902, BALLAST_Y, 3414, "magenta_wool")
    wb.put_collapsible((-3902, 87, 3414), "chiseled_stone_bricks", "up", (10, 10, 10, 10))
    put_post(wb, (-3902, 88, 3414), "gray_wool", axis="y")
    put_post(wb, (-3902, 89, 3414), "gray_wool", axis="y")
    # Slim vertical signal lamp box mounted squarely atop the mast (x in [0..10/16] overlaps mast [4/16..12/16]!)
    wb.put_collapsible((-3902, 90, 3414), "obsidian", "east", (10, 10, 10, 10))
    wb.put_collapsible((-3902, 91, 3414), "terracotta", "east", (11, 11, 11, 11))
    wb.features["railway_signal_posts"] = 1

    # 3G. Authentic Soviet Concrete Railway Picket Marker (`Пикетный столб`, X=-3901, Z=3422) — replaces non-Soviet STOP sign!
    wb.set_block(-3901, BALLAST_Y, 3422, "stone_bricks")
    put_post(wb, (-3901, 87, 3422), "chiseled_quartz_block", axis="y")
    put_post(wb, (-3901, 88, 3422), "obsidian", axis="y")
    wb.features["railway_picket_posts"] = 1

    # 3H. Neatly Stacked Spare Railway Timber Sleepers (`spruce_wood` ONLY!) on South yard verge (X=-3889..-3885, Z=3424..3425)
    for x in range(-3889, -3885):
        for sz in (3424, 3425):
            wb.set_block(x, BALLAST_Y, sz, "coarse_dirt")
            wb.put_collapsible((x, 87, sz), "spruce_wood", "up", (8, 8, 8, 8), camo_props={"axis": "x"})
    wb.features["sleeper_stacks"] = 1


# =============================================================================
# PHASE 4: SVALKA DEPOT-TIER SOVIET RAILCAR S18 (BOGIES, BODY, ENDS, VESTIBULES, ROOF)
# =============================================================================

def _coach_wall_mat(x: int, y: int, z: int) -> str:
    """Cohesive weathered Soviet MPS/ПМС coach green livery (ZERO banned green_terracotta, ZERO random speckles!)."""
    # Localized rain/rust drip streaks strictly under the 2 broken windows (-3887 south, -3879 north)
    is_drip = (x == -3887 and z == CAR_Z1) or (x == -3879 and z == CAR_Z0)
    if y == FLR_Y:
        if is_drip:
            return "terracotta"
        return "light_blue_terracotta"
    if y == WIN_Y:
        return "lime_wool"
    # Upper frieze (Y=91): cohesive faded sage-green with weathered steel corner trim at vestibule bulkheads
    if x in (-3894, -3874):
        return "cyan_terracotta"
    return "lime_wool"


def _coach_roof_mat(x: int, z: int) -> str:
    """Cohesive macro-weathered corrugated Soviet steel roof (cyan_terracotta + oxidized rust seams)."""
    patch = math.sin(x * 0.28 + z * 0.45) + 0.5 * math.cos(x * 0.61 - z * 0.33)
    if patch > 0.72:
        return "nether_bricks"
    if patch < -0.78:
        return "terracotta"
    if (x - CAR_X0) % 6 == 0:
        return "redstone_ore"
    return "cyan_terracotta"


def phase4_build_soviet_railcar_s18(wb: StudioWorkbench):
    """Build the 27 m non-cubic Soviet utility/passenger railcar S18 on straight level track Z_c=3418."""
    # Clear entire railcar air envelope (Y=88..94) before construction (keeps Y=87 rails untouched!)
    for x in range(CAR_X0 - 1, CAR_X1 + 2):
        for z in range(CAR_Z0 - 1, CAR_Z1 + 2):
            for y in range(DECK_Y, 95):
                wb.set_block(x, y, z, "air")

    # ------------------------------------------------------------------
    # 4A. ARTICULATED TWIN BOGIES & UNDERFRAME EQUIPMENT (Y = 87)
    #     NOTE: Continuous 2 m gauge steel rails at Y=87 remain UNBROKEN
    #     under the entire center span AND between the two axles of EACH bogie!
    # ------------------------------------------------------------------
    for bx in AXLE_XS:
        # Sculpted HD forged-steel flanged wheelsets resting directly on the 2 m gauge rails (Z=3417, 3419)
        # Anvil facing="north" aligns its long 16/16 wheel flange along X (parallel to rails) and slim 10/16 hub across Z!
        wb.set_block(bx, RAIL_Y, RAIL_N, "anvil", facing="north")
        wb.set_block(bx, RAIL_Y, RAIL_S, "anvil", facing="north")
        # Horizontal steel railway axle shaft connecting North & South wheels cleanly above the sleepers!
        put_post(wb, (bx, RAIL_Y, TRACK_Z), "obsidian", axis="z")

    # Sleek bogie sideframe bolster lips ONLY between the two axles (bx0+1 .. bx0+2, depth=4/16),
    # leaving ALL 4 sculpted forged-steel `anvil` wheelsets & horizontal axles 100% OPEN & VISIBLE from 3/4 views!
    for bspan in BOGIE_SPANS:
        for bx in (bspan.start + 1, bspan.start + 2):
            wb.put_collapsible((bx, RAIL_Y, CAR_Z0), "terracotta", "down", (5, 5, 5, 5))
            wb.put_collapsible((bx, RAIL_Y, CAR_Z1), "terracotta", "down", (5, 5, 5, 5))

    # Underframe Battery Bank (North side Z=3416, X=-3887..-3884) & Air-Brake Reservoir Tanks (South Z=3420, X=-3885..-3881)
    for x in range(-3887, -3883):
        wb.put_collapsible((x, RAIL_Y, CAR_Z0), "cyan_terracotta" if x % 2 == 0 else "nether_bricks", "down", (10, 10, 10, 10))
    for x in range(-3885, -3880):
        put_post(wb, (x, RAIL_Y, CAR_Z1), "terracotta" if x != -3883 else "redstone_ore", axis="x")

    # ------------------------------------------------------------------
    # 4B. HEAVY STEEL CHASSIS & COACH FLOOR DECK (Y = 88)
    # ------------------------------------------------------------------
    # Boarding doorway X-coords (2 blocks wide each for generous bidirectional player movement!)
    west_door_xs = (-3896, -3895)  # Open on BOTH South (Z=3420) & North (Z=3416)!
    east_door_xs = (-3873, -3872)  # Open on South (Z=3420); closed steel door on North (Z=3416)!

    for x in range(CAR_X0, CAR_X1 + 1):
        is_end = x in (CAR_X0, CAR_X1)
        is_vestibule = (CAR_X0 + 1 <= x <= -3894) or (-3874 <= x <= CAR_X1 - 1)
        for z in range(CAR_Z0, CAR_Z1 + 1):
            is_side = z in (CAR_Z0, CAR_Z1)
            if is_end:
                # Heavy steel buffer beam with yellow-black railway hazard stripes at corners
                wb.set_block(x, DECK_Y, z, "emerald_ore" if is_side else "obsidian")
            elif is_side:
                # Recessed boarding step cut right into the outer sill at open vestibule doors!
                if z == CAR_Z1 and (x in west_door_xs or x in east_door_xs):
                    wb.set_block(x, DECK_Y, z, "nether_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
                elif z == CAR_Z0 and x in west_door_xs:
                    wb.set_block(x, DECK_Y, z, "nether_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
                else:
                    # Cohesive unbroken Soviet ochre-yellow passenger skirt stripe along saloon; dark steel under vestibules!
                    wb.set_block(x, DECK_Y, z, "terracotta" if is_vestibule else "yellow_terracotta")
            else:
                # Interior coach deck: steel chequer/damp floor in vestibules, clean continuous floorboards in compartments!
                if is_vestibule:
                    wb.set_block(x, DECK_Y, z, "cyan_terracotta" if (x + z) % 2 == 0 else "clay")
                elif (-3883 <= x <= -3882) and z == 3417:
                    # Fireproof stone/iron hearth plate directly underneath the boiler stove (`sfz_bilu_1`)!
                    wb.set_block(x, DECK_Y, z, "andesite")
                elif z == 3419:
                    # Continuous worn dark oak aisle runner along South corridor (zero random floor speckle!)
                    wb.set_block(x, DECK_Y, z, "dark_oak_planks")
                else:
                    wb.set_block(x, DECK_Y, z, "spruce_planks")

    # ------------------------------------------------------------------
    # 4C. COACH BODY WALLS, RECESSED GLAZED WINDOWS & END VESTIBULES (Y = 89..91)
    # ------------------------------------------------------------------
    # Window bay X positions (rhythmic Soviet 2-block-wide passenger windows separated by 1-block steel mullions!)
    # Compartment 1 (X=-3892..-3885): windows at (-3891,-3890) and (-3888,-3887)
    # Compartment 2 (X=-3883..-3876): windows at (-3882,-3881) and (-3879,-3878) and (-3876)
    window_xs = {-3891, -3890, -3888, -3887, -3882, -3881, -3879, -3878}
    # 2 realistic shattered/broken panes + 1 wooden repair plank slat for authentic Zone wear
    broken_win_cells = {(-3887, CAR_Z1), (-3879, CAR_Z0)}
    boarded_win_cells = {(-3882, CAR_Z0)}  # Right behind the stove, boarded with weathered spruce plank!

    for x in range(CAR_X0, CAR_X1 + 1):
        is_end = x in (CAR_X0, CAR_X1)
        for z in range(CAR_Z0, CAR_Z1 + 1):
            is_side = z in (CAR_Z0, CAR_Z1)
            if not (is_end or is_side):
                continue

            # 1) Coach End Bulkheads (X=-3897 and X=-3871)
            if is_end:
                for y in (FLR_Y, WIN_Y, FRIEZE_Y):
                    if z == TRACK_Z:
                        # Sealed inter-car steel gangway bulkhead door with recessed glazed porthole at eye level
                        if y == WIN_Y:
                            wb.set_block(x, y, z, "gray_stained_glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                        else:
                            wb.set_block(x, y, z, "redstone_ore")
                    elif z in (RAIL_N, RAIL_S) and y == WIN_Y:
                        # Narrow end-vestibule observation slit on the non-ladder side; solid steel behind the ladder!
                        is_ladder_back = (x == CAR_X0 and z == RAIL_N) or (x == CAR_X1 and z == RAIL_S)
                        if is_ladder_back:
                            wb.set_block(x, y, z, _coach_wall_mat(x, y, z))
                        else:
                            wb.set_block(x, y, z, "gray_stained_glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                    elif is_side and y == FRIEZE_Y:
                        # Corner steel framing & unlit tail-lamp housings
                        wb.set_block(x, y, z, "redstone_ore")
                    else:
                        wb.set_block(x, y, z, _coach_wall_mat(x, y, z))
                continue

            # 2) Open Vestibule Boarding Doorways (West South, West North, East South)
            is_open_door = (
                (z == CAR_Z1 and (x in west_door_xs or x in east_door_xs))
                or (z == CAR_Z0 and x in west_door_xs)
            )
            if is_open_door:
                wb.set_block(x, FLR_Y, z, "air")
                wb.set_block(x, WIN_Y, z, "air")
                # Sleek recessed steel doorway header at Y=91 (underside at 91.625 -> >3.1 m headroom over step!)
                wb.put_collapsible((x, FRIEZE_Y, z), "redstone_ore", "down", (6, 6, 6, 6))
                continue

            # 3) Closed East-North Vestibule Steel Door (X=-3873..-3872, Z=3416)
            if z == CAR_Z0 and x in east_door_xs:
                wb.set_block(x, FLR_Y, z, "redstone_ore")
                wb.set_block(x, WIN_Y, z, "gray_stained_glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
                wb.set_block(x, FRIEZE_Y, z, "redstone_ore")
                continue

            # 4) Main Side Walls (Lower hull Y=89, Recessed Glazed Windows Y=90, Upper Frieze Y=91)
            wb.set_block(x, FLR_Y, z, _coach_wall_mat(x, FLR_Y, z))
            if x in window_xs:
                if (x, z) in broken_win_cells:
                    wb.set_block(x, WIN_Y, z, "air")
                elif (x, z) in boarded_win_cells:
                    wb.set_block(x, WIN_Y, z, "spruce_planks")
                else:
                    wb.set_block(x, WIN_Y, z, "gray_stained_glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
            else:
                wb.set_block(x, WIN_Y, z, _coach_wall_mat(x, WIN_Y, z))
            wb.set_block(x, FRIEZE_Y, z, _coach_wall_mat(x, FRIEZE_Y, z))

    # ------------------------------------------------------------------
    # 4D. INTERIOR COMPARTMENT PARTITIONS (X=-3893, -3884, -3875)
    #     Unified warm wood-paneled Soviet coach bulkheads + strict 2.0 m corridor (Z=3418..3419)!
    # ------------------------------------------------------------------
    for px in (-3893, -3884, -3875):
        wb.set_block(px, FLR_Y, RAIL_N, "spruce_planks")
        wb.set_block(px, WIN_Y, RAIL_N, "gray_stained_glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
        wb.set_block(px, FRIEZE_Y, RAIL_N, "spruce_planks")
        # Matching slim wood archway valance over South corridor edge (Z=3418 remains open for continuous cable!)
        wb.put_collapsible((px, FRIEZE_Y, RAIL_S), "spruce_planks", "down", (5, 5, 5, 5))

    # ------------------------------------------------------------------
    # 4E. CURVED SOVIET ЦМВ PASSENGER COACH ROOF (Y = 92) & ROOF VENTS (Y = 93)
    #     Seamless 5 -> 13 -> 16 -> 13 -> 5 continuous elliptical cross-section!
    # ------------------------------------------------------------------
    for x in range(CAR_X0, CAR_X1 + 1):
        for z in range(CAR_Z0, CAR_Z1 + 1):
            rmat = _coach_roof_mat(x, z)
            if z == CAR_Z0:       # North outer eave: North=5, South=13
                wb.put_collapsible((x, ROOF_Y, z), rmat, "up", (5, 13, 13, 5))
            elif z == RAIL_N:     # North inner curve: North=13, South=16
                wb.put_collapsible((x, ROOF_Y, z), rmat, "up", (13, 16, 16, 13))
            elif z == TRACK_Z:    # Center crown ridge: FULL 16/16 solid ceiling backing for cables & deng_1!
                wb.set_block(x, ROOF_Y, z, rmat)
            elif z == RAIL_S:     # South inner curve: North=16, South=13
                wb.put_collapsible((x, ROOF_Y, z), rmat, "up", (16, 13, 13, 16))
            else:                 # South outer eave: North=13, South=5
                wb.put_collapsible((x, ROOF_Y, z), rmat, "up", (13, 5, 5, 13))

        # Authentic TsAGI roof mushroom ventilators (`Дефлекторы`) along the center ridge (Y=93, Z=3418)
        if x in (-3892, -3886, -3879, -3874):
            wb.put_collapsible((x, EQUIP_Y, TRACK_Z), "gray_wool", "up", (5, 5, 5, 5))

    # Boiler Stove Insulated Chimney Flue Pipe centered dead-over `sfz_bilu_1` firebox (-3883, Y=91..93, Z=3417)
    wb.set_block(-3883, ROOF_Y, RAIL_N, "terracotta")  # Solid collar flashing through roof!
    put_post(wb, (-3883, FRIEZE_Y, RAIL_N), "terracotta", axis="y")
    put_post(wb, (-3883, EQUIP_Y, RAIL_N), "terracotta", axis="y")

    # ------------------------------------------------------------------
    # 4F. AUTHENTIC SOVIET COACH ENDS (X=-3898 West & X=-3870 East)
    #     Contrasting metallic SA-3 Automatic Coupler, Twin Round Buffers, Ribbed Diaphragm & Roof Ladder!
    # ------------------------------------------------------------------
    for ex, face_to_wall, ladder_fac, lad_z in (
        (CAR_X0 - 1, "west", "west", RAIL_N),   # West End X=-3898 (face="west" hugs X=-3897!)
        (CAR_X1 + 1, "east", "east", RAIL_S),   # East End X=-3870 (face="east" hugs X=-3871!)
    ):
        # Central SA-3 Automatic Coupler Drawbar (`Автосцепка СА-3`, metallic riveted steel contrasting with dark frame!)
        put_post(wb, (ex, DECK_Y, TRACK_Z), "iron_block", axis="x")
        # Twin Round Steel Buffers (Y=88, Z=3417 & Z=3419, weathered dark-brown steel separated from black diaphragm!)
        wb.put_collapsible((ex, DECK_Y, RAIL_N), "nether_bricks", face_to_wall, (4, 4, 4, 4))
        wb.put_collapsible((ex, DECK_Y, RAIL_S), "nether_bricks", face_to_wall, (4, 4, 4, 4))
        # Accordion Ribbed Inter-Car Gangway Diaphragm (`Суфле`, Y=89..91, Z=3418, crisp slim 4/16 depth!)
        wb.put_collapsible((ex, FLR_Y, TRACK_Z), "obsidian", face_to_wall, (4, 4, 4, 4))
        wb.put_collapsible((ex, WIN_Y, TRACK_Z), "black_wool", face_to_wall, (3, 3, 3, 3))
        wb.put_collapsible((ex, FRIEZE_Y, TRACK_Z), "obsidian", face_to_wall, (4, 4, 4, 4))
        # Vertical steel roof-access maintenance ladder above the buffer step (Y=89..92) -> steps cleanly onto coach roof!
        for ly in (FLR_Y, WIN_Y, FRIEZE_Y, ROOF_Y):
            wb.set_block(ex, ly, lad_z, "ladder", facing=ladder_fac, waterlogged="false")

    # ------------------------------------------------------------------
    # 4G. GROUNDED STEEL BOARDING STEPS & SLENDER DARK-STEEL GRAB RAILS
    # ------------------------------------------------------------------
    # South Boarding Steps (West Doorway X=-3896..-3895 & East Doorway X=-3873..-3872)
    for door_xs in (west_door_xs, east_door_xs):
        for sx in door_xs:
            wb.set_block(sx, BALLAST_Y, CAR_Z1 + 1, "stone_bricks")  # Concrete curb under bottom step!
            wb.set_block(sx, RAIL_Y, CAR_Z1 + 1, "nether_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for hy in (DECK_Y, FLR_Y, WIN_Y, FRIEZE_Y):
                wb.set_block(sx, hy, CAR_Z1 + 1, "air")
        # Grounded slender dark-steel vertical boarding handrails (replaces noisy bright silver iron_bars!)
        for gx in (door_xs[0] - 1, door_xs[-1] + 1):
            wb.set_block(gx, BALLAST_Y, CAR_Z1 + 1, "stone_bricks")
            for gy in (RAIL_Y, DECK_Y, FLR_Y):
                put_post(wb, (gx, gy, CAR_Z1 + 1), "terracotta", axis="y")

    # North Boarding Steps (West Doorway X=-3896..-3895, facing the embankment walkway)
    for sx in west_door_xs:
        wb.set_block(sx, BALLAST_Y, CAR_Z0 - 1, "stone_bricks")
        wb.set_block(sx, RAIL_Y, CAR_Z0 - 1, "nether_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
        for hy in (DECK_Y, FLR_Y, WIN_Y, FRIEZE_Y):
            wb.set_block(sx, hy, CAR_Z0 - 1, "air")
    for gx in (west_door_xs[0] - 1, west_door_xs[-1] + 1):
        wb.set_block(gx, BALLAST_Y, CAR_Z0 - 1, "stone_bricks")
        for gy in (RAIL_Y, DECK_Y, FLR_Y):
            put_post(wb, (gx, gy, CAR_Z0 - 1), "terracotta", axis="y")

    wb.features["soviet_railcar_s18"] = 1


# =============================================================================
# PHASE 5: ELECTRICAL BUS (`raidpack:bunker_cable`), LIGHTING & ZCRAFT PROPS
# =============================================================================

def phase5_lighting_cables_and_props(wb: StudioWorkbench):
    """Install 3 ceiling-mounted `deng_1` emergency lights wired continuously to the West Vestibule
    switchboard (`dian_xiang_5`) + rich, story-driven interior & trackside ZCraft props (ZERO silent drops!).
    """
    # 5A. Working Battery-Backed Emergency Fluorescent Lights (`deng_1` on solid Y=92 crown ridge!)
    lamp_positions = [
        (-3889, FRIEZE_Y, TRACK_Z),  # West Living & Mess Compartment
        (-3880, FRIEZE_Y, TRACK_Z),  # East Stove & Track-Crew Workbench Compartment
        (-3873, FRIEZE_Y, TRACK_Z),  # East Vestibule
    ]
    for lp in lamp_positions:
        ok = wb.place_prop("deng_1", lp, "east", role="Аварийный потолочный светильник вагона", group="Освещение S18", allow_floating=True)
        assert ok, f"CRITICAL: Failed to place deng_1 at {lp}"

    # 5B. Continuous `raidpack:bunker_cable` Ceiling Bus from West Switchboard (-3896, 91, 3417) -> all 3 lights!
    #     Segment 1: (-3896, 91, 3417) -> (-3896..-3890, 91, 3418) [8 contiguous blocks!] -> Lamp 1 (-3889)
    #     Segment 2: (-3888..-3881, 91, 3418) [8 contiguous blocks!] -> Lamp 2 (-3880)
    #     Segment 3: (-3879..-3874, 91, 3418) [6 contiguous blocks!] -> Lamp 3 (-3873)
    #     Make (-3896, ROOF_Y, RAIL_N) full solid 16/16 backing right above the switchboard cable feed!
    wb.set_block(-3896, ROOF_Y, RAIL_N, _coach_roof_mat(-3896, RAIL_N))
    wb.set_block(-3896, FRIEZE_Y, RAIL_N, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.features["bunker_cables"] += 1
    c1 = wb.route_bunker_cable((-3896, FRIEZE_Y, TRACK_Z), (-3890, FRIEZE_Y, TRACK_Z), mount="ceiling")
    c2 = wb.route_bunker_cable((-3888, FRIEZE_Y, TRACK_Z), (-3881, FRIEZE_Y, TRACK_Z), mount="ceiling")
    c3 = wb.route_bunker_cable((-3879, FRIEZE_Y, TRACK_Z), (-3874, FRIEZE_Y, TRACK_Z), mount="ceiling")
    assert c1 == 7 and c2 == 8 and c3 == 6, f"Unexpected cable counts: {(c1, c2, c3)}"

    # 5C. Declarative LayoutSolver Prop Placement (ASSERT EVERY SINGLE PROP LANDS!)
    with wb.create_solver() as solver:
        # Strictly reserve the FULL 2.0 m wide interior corridor (Z=3418..3419) & ALL 3 boarding doorway approaches!
        solver.reserve_corridor(CAR_X0 + 1, CAR_X1 - 1, FLR_Y, TRACK_Z, RAIL_S, height=3, label="coach_main_corridor")
        solver.reserve_corridor(-3896, -3895, RAIL_Y, 3421, 3424, height=4, label="west_south_apron")
        solver.reserve_corridor(-3896, -3895, RAIL_Y, 3412, 3415, height=4, label="west_north_apron")
        solver.reserve_corridor(-3873, -3872, RAIL_Y, 3421, 3424, height=4, label="east_south_apron")

        dropped: list[str] = []

        def must_place(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                dropped.append(
                    f"{pid}@{pos} (front={front}, role={role}): {solver.rejected[-1] if solver.rejected else 'none'}"
                )
            return item

        # === 1. WEST VESTIBULE (X=-3896..-3894): Power Switchboard & Backup Battery Bank ===
        must_place("dian_xiang_5", (-3896, FLR_Y, RAIL_N), "east", "Вагонный электрощит питания", "Западный тамбур", require_front_clear=False)
        must_place("sfz_dianping", (-3895, FLR_Y, RAIL_N), "south", "Аварийный аккумулятор освещения", "Западный тамбур", require_front_clear=False)
        must_place("sfz_laji_4", (-3894, FLR_Y, RAIL_N), "south", "Сор у перегородки тамбура", "Западный тамбур", require_front_clear=False)

        # === 2. WEST COMPARTMENT (X=-3892..-3885): Stalker Bunk, Mess Table, Radio & Stash ===
        # Wooden bunk flush along North wall (Z=3417, X=-3892..-3891)
        must_place("sfz_mubanchuang_2", (-3892, FLR_Y, RAIL_N), "south", "Спальная полка сталкера", "Жилое купе S18", raw_facing="east", require_front_clear=False)
        # Stalker's backpack right beside the bunk head
        must_place("sfz_lvsebeibao", (-3890, FLR_Y, RAIL_N), "south", "Рюкзак сталкера у полки", "Жилое купе S18", require_front_clear=False)
        # Compact 1 m deep Soviet blue compartment table (-3888) with vintage field radio on top!
        must_place("sfz_lansezhuozi", (-3888, FLR_Y, RAIL_N), "south", "Откидной столик купе", "Жилое купе S18", raw_facing="north", require_front_clear=False)
        must_place("sfz_laoshishouyinji", (-3888, WIN_Y, RAIL_N), "south", "Старый радиоприёмник на столике", "Жилое купе S18", allow_tabletop=True, require_front_clear=False)
        # Stool tucked cleanly beside mess table (-3887, zero protrusion into 2 m corridor!)
        must_place("sfz_hongsedengzi", (-3887, FLR_Y, RAIL_N), "west", "Табурет у столика купе", "Жилое купе S18", require_front_clear=False)
        # Conductor's first-aid kit beside cabinet (-3886)
        must_place("sfz_yiliaoxiangzi", (-3886, FLR_Y, RAIL_N), "south", "Походная аптечка проводника", "Жилое купе S18", require_front_clear=False)
        # Conductor's cabinet against mid bulkhead (-3885) with tinned food rations on top!
        must_place("sfz_xiaowenjiangui", (-3885, FLR_Y, RAIL_N), "south", "Тумба проводника у перегородки", "Жилое купе S18", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-3885, WIN_Y, RAIL_N), "south", "Банки тушёнки на тумбе", "Жилое купе S18", allow_tabletop=True, require_front_clear=False)

        # === 3. EAST COMPARTMENT (X=-3883..-3876): Potbelly Stove, Workbench, Locker & Tools ===
        # Iron stove / hearth (`sfz_bilu_1`) seated on fireproof andesite hearth directly beneath chimney flue (-3882)!
        must_place("sfz_bilu_1", (-3883, FLR_Y, RAIL_N), "east", "Чугунная печка-буржуйка вагона", "Мастерская S18", raw_facing="east", require_front_clear=False)
        # Portable tool chest right beside stove & workbench
        must_place("sfz_gongjuxiang", (-3881, FLR_Y, RAIL_N), "south", "Инструментальный ящик у печки", "Мастерская S18", require_front_clear=False)
        # Technical track-crew workbench with vise (3 blocks along X=-3880..-3878, facing south into 2 m corridor!)
        must_place("sfz_lantugongjutai", (-3879, FLR_Y, RAIL_N), "south", "Слесарный верстак путевой бригады", "Мастерская S18", require_front_clear=False)
        # Field medical bag tucked neatly between workbench & locker
        must_place("sfz_dishangyiliaobao", (-3877, FLR_Y, RAIL_N), "south", "Медицинская сумка бригады", "Мастерская S18", require_front_clear=False)
        # Metal crew gear locker flush against North wall & East partition (-3876, 89, 3417)
        must_place("tie_gui_1", (-3876, FLR_Y, RAIL_N), "south", "Шкаф спецодежды и снаряжения", "Мастерская S18", require_front_clear=False)

        # === 4. EAST VESTIBULE (X=-3874..-3872): Track Maintenance Supplies (North side, corridor 100% open!) ===
        must_place("wu_zi_xiang_5", (-3874, FLR_Y, RAIL_N), "south", "Транспортный кейс путеобходчика", "Восточный тамбур", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-3873, FLR_Y, RAIL_N), "south", "Канистра керосина в тамбуре", "Восточный тамбур", require_front_clear=False)
        must_place("sfz_youtong", (-3872, FLR_Y, RAIL_N), "south", "Бочка смазки в восточном тамбуре", "Восточный тамбур", require_front_clear=False)

        # === 5. WALKABLE INTERIOR FLOOR CLUTTER (Section 8 interior-layout.md, low <=0.16m passable models!) ===
        # Placed along South wall edge (Z=3419) or under broken windows — ZERO obstruction to player walking!
        must_place("sfz_shuipinglaji", (-3888, FLR_Y, RAIL_S), "north", "Пустая бутылка под разбитым окном", "Мусор S18", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_laji_4", (-3887, FLR_Y, RAIL_S), "north", "Мелкий сор и осколки под окном", "Мусор S18", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_wenjian_33", (-3880, FLR_Y, RAIL_S), "north", "Путевые ведомости на полу мастерской", "Мусор S18", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_laji", (-3878, FLR_Y, RAIL_S), "north", "Ветошь и упаковка у верстака", "Мусор S18", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-3891, FLR_Y, RAIL_S), "north", "Сломанная доска обшивки в купе", "Мусор S18", allow_in_reservation=True, require_front_clear=False)

        # === 6. TRACKSIDE EXTERIOR PROPS (Relay Box, Unloaded Track Supplies & Verge Clutter) ===
        # Trackside signal relay cabinet right beside the Soviet shunting signal post (X=-3901, Z=3414)
        must_place("dian_xiang_5", (-3901, RAIL_Y, 3414), "south", "Релейный шкаф маневрового светофора", "Путевая автоматика", require_front_clear=False)
        # Spare rail fastener parts case beside the Soviet picket marker & sleeper staging
        must_place("sfz_peijianxiang", (-3880, RAIL_Y, 3423), "south", "Кейс путевых креплений у рельсов", "Припутевая площадка", require_front_clear=False)
        # South trackside work staging beside sleeper stack (well clear of both West & East boarding aprons!)
        must_place("sfz_youtong", (-3883, RAIL_Y, 3423), "south", "Ржавая бочка у пути", "Припутевая площадка", require_front_clear=False)
        must_place("sfz_lajitong", (-3892, RAIL_Y, 3423), "south", "Мусорный бак у западной посадки", "Припутевая площадка", require_front_clear=False)
        must_place("sfz_mutouxiangzi", (-3878, RAIL_Y, 3423), "south", "Ящик с костылями и накладками", "Припутевая площадка", require_front_clear=False)
        # East buffer-stop staging crate (cleanly east of East boarding steps!)
        must_place("sfz_cangkuxiangzi", (-3868, RAIL_Y, 3422), "south", "Выгруженный путевой контейнер у тупика", "Припутевая площадка", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-3885, RAIL_Y, 3423), "south", "Обломки шпал у штабеля", "Мусор площадки", require_front_clear=False)
        must_place("sfz_laji_5", (-3891, RAIL_Y, 3423), "south", "Бытовой сор у бака", "Мусор площадки", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-3870, RAIL_Y, 3423), "south", "Выброшенная бутылка у тупика", "Мусор площадки", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 6: HARD ENGINEERING & MATERIAL ASSERTIONS
# =============================================================================

def assert_invariants(wb: StudioWorkbench):
    # 1. ZERO cobwebs, ZERO banned green_terracotta / black_concrete / cyan_wool anywhere in ALLOWED_BOUNDS!
    for x in range(X0, X1 + 1):
        for z in range(Z0, Z1 + 1):
            for y in range(Y0, Y1 + 1):
                n = wb.name((x, y, z))
                assert n not in BANNED_MATERIALS, f"Banned/legacy material {n} survived at {(x, y, z)}"

    # 2. Verify continuous steel rails on straight siding EXCEPT the 4 exact single-block axle wheelset stations!
    for x in range(-3902, -3863):
        if x in AXLE_XS:
            assert wb.name((x, RAIL_Y, RAIL_N)) == "minecraft:anvil", f"Missing north wheel at {(x, RAIL_Y, RAIL_N)}"
            assert wb.name((x, RAIL_Y, RAIL_S)) == "minecraft:anvil", f"Missing south wheel at {(x, RAIL_Y, RAIL_S)}"
            assert wb.name((x, RAIL_Y, TRACK_Z)) == POST_BLOCK, f"Missing steel axle at {(x, RAIL_Y, TRACK_Z)}"
        else:
            assert wb.name((x, RAIL_Y, RAIL_N)) == "minecraft:detector_rail", f"Broken north rail at {(x, RAIL_Y, RAIL_N)}"
            assert wb.name((x, RAIL_Y, TRACK_Z)) == "minecraft:powered_rail", f"Broken center track at {(x, RAIL_Y, TRACK_Z)}"
            assert wb.name((x, RAIL_Y, RAIL_S)) == "minecraft:detector_rail", f"Broken south rail at {(x, RAIL_Y, RAIL_S)}"

    # 3. Verify all 3 deng_1 lights and all 32+ ZCraft props landed!
    deng_cnt = sum(1 for p in wb.prop_log if p["id"] == "deng_1")
    assert deng_cnt == 3, f"Expected 3 deng_1 emergency lights, got {deng_cnt}"
    assert len(wb.prop_log) >= 32, f"Expected >=32 ZCraft props placed, got {len(wb.prop_log)}"

    # 4. Verify all 3 bunker_cable segments are present (total = 22 blocks)
    cable_cnt = sum(
        1 for x in range(CAR_X0, CAR_X1 + 1) for z in range(CAR_Z0, CAR_Z1 + 1)
        if wb.name((x, FRIEZE_Y, z)) == "raidpack:bunker_cable"
    )
    assert cable_cnt == 22, f"Expected 22 continuous bunker_cable blocks, got {cable_cnt}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_safe_area(wb)
    nat_h = _sample_natural_ground(wb)
    phase1_purge_and_embankment(wb)
    phase2_grade_siding_and_blend_terrain(wb, nat_h)
    phase3_tracks_turnout_and_buffer(wb)
    phase4_build_soviet_railcar_s18(wb)
    phase5_lighting_cables_and_props(wb)
    assert_invariants(wb)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Write a standalone preview world (region/*.mca + project_y_zones.json) WITHOUT touching saves/projecty-world!"""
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
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export dry-run preview world here (NEVER touches live world)")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on plan/preview and exit non-zero on error")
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
        backup_prefix="projecty-cordon-s18-railcar-",
        description="Wave 2 07B: Soviet Railcar S18 & Ballasted Railway Siding Spur",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
