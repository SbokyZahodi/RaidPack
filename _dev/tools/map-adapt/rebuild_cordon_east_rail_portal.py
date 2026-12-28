"""Wave 2 Builder 07C: Monumental East Rail Portal, Vaulted Tunnel Bore, Recessed Safety Niches,
Sculpted Natural Hillside & Hermetic Cordon-Boundary Rockfall Collapse in Cordon.

Ownership bounds (STRICT, disjoint): X=-3726..-3656, Y=78..106, Z=3298..3338

Benchmarked against Svalka East Tunnel (`rebuild_svalka_east_tunnel.py`) and Svalka Depot (`SVALKA_DEPOT.md`):
  1. Unblocks the entire railway corridor (`X=-3726..-3674`):
     - Completely demolishes the legacy Stalwar barbed-wire fences (`iron_bars` + `cobweb`) cutting
       across the active railway approach (`X=-3726..-3708`) and replaces legacy `oak_log` debris.
     - Builds a continuous Soviet broad-gauge railway track bed (`gravel` ballast, `dark_oak_planks`
       creosote sleepers, continuous twin `minecraft:rail` tracks curving smoothly from the incoming
       west embankment `Z=3324 & 3327` at `X=-3726` into the straight portal tangent `Z=3317 & 3320`
       at `X=-3712..-3673`, flanked by precast concrete inspection walks & drainage gutters).
  2. Erases the giant 24x16 white `quartz_block` slab on the hilltop (`X=-3704..-3681, Y=86..95`):
     - Zero `quartz_block` anywhere in bounds.
     - Sculpts a seamless, gently domed green hillside over the concrete tunnel crown and behind both
       splayed retaining wingwalls via a Laplace-smoothed single-layer FramedBlocks terrain solver
       (`framed_collapsible_block[grass_block]`, `rot_split_line=false`, `|dL| <= 1`, ZERO double-stacked
       grass slopes, ZERO dirt sawtooth), accented with mossy stone outcrops, grounded `spruce_wood`
       fallen logs, and sparse woodland ferns while preserving all live spruce trees.
  3. Monumental Soviet Concrete Rail Portal & Splayed Retaining Wingwalls (`X=-3714..-3704`):
     - Heavy poured-concrete headwall (`gray_wool`, `stone_bricks`, `smooth_stone`, `magenta_wool` plinth),
       projecting chamfered arch collar (`X=-3706`), 5-segment smooth elliptical FramedBlocks arch crown,
       central raised keystone & date frieze tablet, weathered hazard clearance reveals (`emerald_ore`),
       sloped splayed concrete retaining wingwalls holding back the cutting banks, overhead catenary/floodlight
       bracket, and a trackside Soviet railway signal mast («Светофор») outside the track gauge.
  4. Vaulted Tunnel Bore, Recessed Safety/Maintenance Niches & Continuous `bunker_cable` (`X=-3704..-3674`):
     - 5-segment elliptical FramedBlocks barrel vault (`10 m` clear width, `6.8 m` crown height) with
       monolithic structural cross-ribs every 6 m (`X=-3704, -3698, -3692, -3686, -3680, -3674`),
       sealing off Stalwar's hollow subsurface void behind the north wall.
     - ZERO equipment inside the train clearance gauge (`Z=3315..3322`): three recessed 3 m deep
       concrete safety/maintenance alcoves carved into the tunnel walls between structural ribs:
         * North Niche 1 (`X=-3698..-3692, Z=3310..3312`): Backup diesel generator (`sfz_fadianji`),
           Soviet electrical distribution cabinet (`dian_xiang_6`), fuel drum, jerrycan & starter battery.
         * South Niche (`X=-3692..-3686, Z=3325..3327`): Trackman's repair workbench, steel tool locker
           (`tie_gui_1`), toolboxes, and spare track parts.
         * North Niche 2 (`X=-3686..-3680, Z=3310..3312`): Stalker field refuge alcove with supply crate,
           backpack (`sfz_lvsebeibao`), field medkit, stool, field lamp & camp traces.
     - Unbroken zero-stub `raidpack:bunker_cable` power network from `dian_xiang_6` along both tunnel walls
       and ceiling light trays feeding industrial `deng_1` ceiling lamps.
  5. Dramatic 100% Light-Tight Tunnel Seal at `cordon_boundary` (`X=-3674..-3663`):
     - Hermetic solid rock & concrete plug (`X=-3668..-3663`) closing both the 150 m raw void tunnel and
       the north hollow underworld void (verified by 3D BFS: ZERO sky bleed, ZERO walk-out past boundary).
     - Buckled heavy steel blast bulkhead (`X=-3670..-3669`), half-buried crushed Soviet freight railcar
       chassis/bogie on the tracks (`X=-3674..-3670`), fallen concrete vault chunks, anchored twisted rebar
       (`iron_bars`), and dramatic warning beacons (`sfz_jingdeng`) illuminating the cave-in.

Dry-run / preview-world safe by default. NEVER run --apply while testing!
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from collections import deque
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
from scene_assets import WORLD_DEFAULT, PlanOverlay, framed_collapsible_y_span  # noqa: E402

# STRICT disjoint ownership bounds
ALLOWED_BOUNDS = (-3726, -3656, 78, 106, 3298, 3338)
VERIFY_BBOX = (-3726, -3662, 85, 99, 3304, 3334)

# Real outside track/cutting entrances -> portal, all 3 recessed niches, and front of sealed collapse!
VERIFY_SPEC = {
    "entrances": [
        [-3724, 87, 3319],  # Real outside approach (prompt-specified west entrance)
        [-3725, 87, 3325],  # Real outside incoming railway track centerline
    ],
    "targets": [
        [-3705, 87, 3318],  # Portal mouth threshold on railway centerline
        [-3695, 87, 3311],  # North Niche 1: Backup diesel generator & electrical bay
        [-3689, 87, 3326],  # South Niche: Trackman's maintenance & tool alcove
        [-3683, 87, 3311],  # North Niche 2: Stalker shelter & refuge alcove
        [-3677, 87, 3318],  # Front of sealed rockfall collapse & crushed railcar
    ],
}

# Tunnel structural constants
X_PORTAL_COLLAR = -3706
X_PORTAL_FACE = -3705
X_PORTAL_INNER = -3704
X_TUNNEL_END = -3674
X_SEAL_BACK = -3663

Z_WALL_N = 3313
Z_IN_N = 3314
Z_IN_S = 3323
Z_WALL_S = 3324
Z_RAIL_N = 3317
Z_RAIL_S = 3320

Y_SUBBASE = 85
Y_BED = 86
Y_FEET = 87
Y_CROWN_AIR = 93
Y_ROOF_SLAB = 94

RIB_XS = (-3704, -3698, -3692, -3686, -3680, -3674)

POST_BLOCK = "framedblocks:framed_post"

LEGACY_PURGE_SET = frozenset({
    "minecraft:quartz_block",
    "minecraft:quartz_slab",
    "minecraft:quartz_stairs",
    "minecraft:cobweb",
    "minecraft:oak_log",
    "minecraft:iron_door",
})

PASS_NON_TERRAIN = frozenset({
    "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:oak_log", "minecraft:birch_log",
    "minecraft:iron_bars", "minecraft:cobweb", "minecraft:vine", "minecraft:rail",
    "minecraft:cobblestone_wall",
})


# =============================================================================
# GEOMETRY HELPERS
# =============================================================================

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
    """Place a grounded FramedBlocks slender steel/concrete post with HD camo."""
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


def put_bars(wb: StudioWorkbench, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
    wb.set_block(
        x, y, z, "iron_bars",
        north=str(n).lower(),
        south=str(s).lower(),
        east=str(e).lower(),
        west=str(w).lower(),
        waterlogged="false",
    )


def _is_preserved_tree_col(x: int, z: int) -> bool:
    """Strictly preserve existing live spruce tree trunks & root collars on the hilltop."""
    # Tree 1: (-3685..-3684, 3307..3308), Tree 2: (-3667..-3666, 3312..3313),
    # Tree 3: (-3657..-3656, 3322..3323), Tree 4: (-3658..-3656, 3296..3298)
    if -3686 <= x <= -3682 and 3305 <= z <= 3310:
        return True
    if -3669 <= x <= -3663 and 3310 <= z <= 3315:
        return True
    if x >= -3660:
        return True
    return False


def _smooth_noise(x: float, z: float, scale: float = 0.17, seed: int = 41) -> float:
    return (
        math.sin(x * scale + seed * 1.1) * math.cos(z * scale * 0.9 - seed * 0.6)
        + 0.45 * math.sin((x - z) * scale * 0.55 + seed)
    ) / 1.45


def track_rail_zs(x: int) -> tuple[int, int]:
    """Return (z_north_rail, z_south_rail) along X=-3726..-3673.

    Curves smoothly from incoming Stalwar gravel corridor center Z=3325.5 at X=-3726
    (rails at Z=3324 & 3327, dead center of clear incoming opening Z=3323..3329 at X=-3727)
    into the dead-straight portal & tunnel tangent Z=3317 & 3320 from X=-3712 eastward!
    """
    if x >= -3712:
        return (Z_RAIL_N, Z_RAIL_S)
    # 1 block north every 2 blocks east: X=-3726 -> shift +7; X=-3712 -> shift 0
    step = (-3712 - x + 1) // 2
    return (Z_RAIL_N + step, Z_RAIL_S + step)


def wingwall_north_z(x: int) -> int:
    """Monumental 2-tier Soviet north retaining wingwall Z coordinate for X=-3715..-3706."""
    # Straight concrete wall at Z=3312 (X=-3706..-3710), stepping cleanly once at buttress pier to Z=3311 (X=-3711..-3715)
    return 3312 if x >= -3710 else 3311


def wingwall_south_z(x: int) -> int:
    """Monumental 2-tier Soviet south retaining wingwall Z coordinate for X=-3715..-3706."""
    # Straight concrete wall at Z=3325 (X=-3706..-3710), stepping cleanly once at buttress pier to Z=3326 (X=-3711..-3715)
    return 3325 if x >= -3710 else 3326


def wingwall_top_h(x: float) -> float:
    """Continuous smooth sloped coping elevation of retaining wingwalls from X=-3706 (94.6) to X=-3715 (87.4)."""
    t = max(0.0, min(1.0, (-3706.0 - x) / 9.0))
    return 94.6 - 7.2 * t


# =============================================================================
# PHASE 1: ALLOW SAFE AREA & COMPLETE LEGACY PURGE
# =============================================================================

def _allow_safe_area(wb: StudioWorkbench):
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                # Preserve live spruce trees (trunks & leaves); allow legacy oak_log purge!
                if on in ("minecraft:spruce_wood", "minecraft:spruce_leaves", "minecraft:spruce_log"):
                    continue
                wb.allow_protected.add(p)


def purge_legacy_clutter(wb: StudioWorkbench):
    """Demolish ALL quartz_block, cobweb, oak_log, orphan iron_door, and cross-track iron_bars."""
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                pos = (x, y, z)
                n = wb.name(pos)
                if n in LEGACY_PURGE_SET:
                    wb.set_block(x, y, z, "air")
                elif n == "minecraft:iron_bars" and x <= -3704:
                    wb.set_block(x, y, z, "air")
                elif n in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern") and x <= -3704 and 3310 <= z <= 3332 and y >= 87:
                    wb.set_block(x, y, z, "air")


# =============================================================================
# PHASE 2: UNOBSTRUCTED RAILWAY APPROACH, BALLAST, SLEEPERS & TWIN RAILS
# =============================================================================

def build_railway_trackbed(wb: StudioWorkbench):
    """Build continuous curved-to-tangent railway bed from X=-3726 right into the collapse at X=-3673."""
    # 2A. Clear full railway cutting & approach envelope (X=-3726..-3706)
    for x in range(-3726, X_PORTAL_FACE):
        zn, zs = track_rail_zs(x)
        # Keep cutting floor wide enough to connect smoothly with incoming Stalwar gravel (Z=3321..3330 at X=-3726),
        # north cutting maintenance walk (Z=3316..3320 at X=-3726 -> Z=3314 at portal), and south drainage shoulder!
        if x >= -3715:
            z_cut_n = wingwall_north_z(x) + 1
            z_cut_s = wingwall_south_z(x) - 1
        else:
            z_cut_n = min(3316, zn - 3)
            z_cut_s = max(3330, zs + 3) if x <= -3722 else zs + 3

        for z in range(z_cut_n, z_cut_s + 1):
            # Solid sub-ballast foundation
            wb.set_block(x, Y_SUBBASE, z, "stone")
            # Clear air envelope above tracks (Y=87..96) so zero stray earth/fence/quartz intrudes!
            for y in range(Y_FEET, 97):
                if wb.name((x, y, z)) not in AIR:
                    wb.set_block(x, y, z, "air")

            # Choose surface material at Y=86 (ballast, sleepers, concrete drainage gutters, inspection apron)
            in_ballast = (zn - 1) <= z <= (zs + 1)
            # Soften western boundary transition (X=-3726..-3725 blends weathered gravel into Stalwar track bed;
            # wooden sleepers start cleanly at X=-3724 and tighten to full gauge+1 on the straight portal tangent!)
            is_sleeper = (x >= -3724) and ((zn - 1) <= z <= (zs + 1) if x >= -3712 else (zn <= z <= zs)) and (x % 2 == 0)
            is_gutter = (x >= -3715) and (z in (Z_IN_N, Z_IN_S) or z in (z_cut_n, z_cut_s))
            is_walk_curb = (x >= -3713) and (z in (Z_IN_N + 1, Z_IN_S - 1)) and not in_ballast

            if is_sleeper:
                wb.set_block(x, Y_BED, z, "dark_oak_planks")
            elif in_ballast:
                wb.set_block(x, Y_BED, z, "gravel" if (x > -3725 or det_hash(x, Y_BED, z, 13) < 0.72) else "cobblestone")
            elif is_gutter:
                wb.set_block(x, Y_BED, z, "clay" if (x % 3 == 0) else "chiseled_stone_bricks")
            elif is_walk_curb:
                wb.set_block(x, Y_BED, z, "smooth_stone")
            else:
                # Weathered gravel/cobble trackside shoulder blending organically into X=-3727 Stalwar approach!
                h = det_hash(x, Y_BED, z, salt=71)
                if x <= -3724 and (z < zn - 1 or z > zs + 1):
                    wb.set_block(x, Y_BED, z, "gravel" if h < 0.55 else ("coarse_dirt" if h < 0.80 else "cobblestone"))
                elif z < zn - 1 and x <= -3715:
                    wb.set_block(x, Y_BED, z, "gravel" if h < 0.65 else "cobblestone")
                else:
                    wb.set_block(x, Y_BED, z, "gravel" if h < 0.78 else "cobblestone")

    # 2B. Lay continuous twin steel rails (minecraft:rail) from X=-3726 to X=-3673!
    #     On the curve X=-3726..-3713 (stepping north 1 block every odd X):
    #       even X (-3726, -3724, ...): straight east_west at (zn, zs)
    #       odd  X (-3725, -3723, ...): north_west at (zn_prev, zs_prev) + south_east at (zn_next, zs_next)
    for x in range(-3726, -3712):
        if x % 2 == 0:
            zn, zs = track_rail_zs(x)
            wb.set_block(x, Y_FEET, zn, "rail", shape="east_west", waterlogged="false")
            wb.set_block(x, Y_FEET, zs, "rail", shape="east_west", waterlogged="false")
        else:
            zn_prev, zs_prev = track_rail_zs(x - 1)
            zn_next, zs_next = track_rail_zs(x + 1)
            # Ensure ballast/sleeper sits cleanly underneath BOTH corner cells of the curve!
            for cz in (zn_prev, zn_next, zs_prev, zs_next):
                wb.set_block(x, Y_BED, cz, "gravel")
            wb.set_block(x, Y_FEET, zn_prev, "rail", shape="north_west", waterlogged="false")
            wb.set_block(x, Y_FEET, zn_next, "rail", shape="south_east", waterlogged="false")
            wb.set_block(x, Y_FEET, zs_prev, "rail", shape="north_west", waterlogged="false")
            wb.set_block(x, Y_FEET, zs_next, "rail", shape="south_east", waterlogged="false")

    # Straight tangent rails from X=-3712 straight into the portal and up to the crushed railcar at X=-3673!
    for x in range(-3712, -3672):
        wb.set_block(x, Y_FEET, Z_RAIL_N, "rail", shape="east_west", waterlogged="false")
        wb.set_block(x, Y_FEET, Z_RAIL_S, "rail", shape="east_west", waterlogged="false")


# =============================================================================
# PHASE 3: VAULTED TUNNEL BORE (X=-3704..-3674) & 3 RECESSED CONCRETE NICHES
# =============================================================================

def _build_vault_slice(wb: StudioWorkbench, x: int, is_rib: bool, mat_wall: str = "stone_bricks", mat_rib: str = "gray_wool"):
    """Construct one X-slice of the 5-segment smooth elliptical FramedBlocks railway vault."""
    # 1. Floor Y=85..86 across Z=3313..3324
    for z in range(Z_WALL_N, Z_WALL_S + 1):
        wb.set_block(x, Y_SUBBASE, z, "stone")
        if z in (Z_WALL_N, Z_WALL_S):
            wb.set_block(x, Y_BED, z, "stone_bricks")
        elif z in (Z_IN_N, Z_IN_S):
            # Flanking concrete drainage gutter with recessed damp concrete channels
            wb.set_block(x, Y_BED, z, "clay" if ((x - X_PORTAL_INNER) % 3 == 0) else "chiseled_stone_bricks")
        elif z in (Z_IN_N + 1, Z_IN_S - 1):
            # Precast trackman inspection walk
            wb.set_block(x, Y_BED, z, "smooth_stone")
        elif Z_RAIL_N - 1 <= z <= Z_RAIL_S + 1:
            # Crushed ballast & creosote sleepers
            wb.set_block(x, Y_BED, z, "dark_oak_planks" if (x % 2 == 0) else "gravel")

    # 2. Clear interior air Y=87..93 across Z=3314..3323
    for z in range(Z_IN_N, Z_IN_S + 1):
        for y in range(Y_FEET, Y_ROOF_SLAB):
            wb.set_block(x, y, z, "air")

    # 3. Solid tunnel side lining walls at Z=3313 & Z=3324 (Y=87..94) + earth/stone jacket behind
    for wz, out_dz in ((Z_WALL_N, -1), (Z_WALL_S, 1)):
        for y in range(Y_FEET, Y_ROOF_SLAB + 1):
            if y == Y_FEET:
                mat = "magenta_wool" if is_rib else ("andesite" if ((x + wz) % 4 == 0) else "magenta_wool")
            elif is_rib:
                mat = mat_rib
            else:
                mat = "smooth_stone" if y == 89 else mat_wall
            wb.set_block(x, y, wz, mat)
        # Solid structural stone backing 1 block behind walls (seals Stalwar's hollow north void!)
        for by in range(Y_BED, Y_ROOF_SLAB + 1):
            if wb.name((x, by, wz + out_dz)) in AIR:
                wb.set_block(x, by, wz + out_dz, "stone")

    # 4. Solid concrete barrel roof slab at Y=94 across Z=3313..3324 (100% light-tight, zero dirt ceiling!)
    for z in range(Z_WALL_N, Z_WALL_S + 1):
        wb.set_block(x, Y_ROOF_SLAB, z, "stone_bricks")

    # 5. Smooth 5-segment elliptical FramedBlocks barrel arch (Y=91..93) — ZERO jagged steps, ZERO floating edges!
    arch_mat = "andesite" if is_rib else "stone_bricks"

    # Y=91 springline haunches at Z=3314 & Z=3323 (16/16 flush against solid wall Z=3313/3324, solid arch above at Y=92!)
    d_low = 6 if is_rib else 3
    wb.put_collapsible((x, 91, Z_IN_N), arch_mat, "down", down_ns(16, d_low))
    wb.put_collapsible((x, 91, Z_IN_S), arch_mat, "down", down_ns(d_low, 16))

    # Y=92 shoulder blocks (Z=3314 & Z=3323 SOLID masonry; Z=3315 & Z=3322 sloped haunches!)
    wb.set_block(x, 92, Z_IN_N, arch_mat)
    wb.set_block(x, 92, Z_IN_S, arch_mat)
    d_mid = 8 if is_rib else 5
    wb.put_collapsible((x, 92, Z_IN_N + 1), arch_mat, "down", down_ns(16, d_mid))
    wb.put_collapsible((x, 92, Z_IN_S - 1), arch_mat, "down", down_ns(d_mid, 16))

    # Y=93 upper crown arch (Z=3314..3315 & Z=3322..3323 SOLID masonry; Z=3316 & Z=3321 sloped crown shoulders!)
    for z in (Z_IN_N, Z_IN_N + 1, Z_IN_S - 1, Z_IN_S):
        wb.set_block(x, 93, z, arch_mat)
    if is_rib:
        # Full monolithic cross-rib spanning Z=3316..3321 at Y=93 (depths 16->8 -> 8 -> 8 -> 8 -> 8->16 = ZERO steps!)
        wb.put_collapsible((x, 93, 3316), arch_mat, "down", down_ns(16, 8))
        wb.put_collapsible((x, 93, 3321), arch_mat, "down", down_ns(8, 16))
        for cz in (3317, 3318, 3319, 3320):
            wb.put_collapsible((x, 93, cz), arch_mat, "down", (8, 8, 8, 8))
    else:
        # Vault bay between ribs: sleek haunch cove on Z=3316 & Z=3321 (16 -> 2), leaving Z=3317..3320 open
        # right up to the solid Y=94 concrete vault roof so deng_1 fixtures & ceiling cables mount flush!
        wb.put_collapsible((x, 93, 3316), arch_mat, "down", down_ns(16, 2))
        wb.put_collapsible((x, 93, 3321), arch_mat, "down", down_ns(2, 16))


def _carve_recessed_niche(
    wb: StudioWorkbench,
    *,
    side: str,  # "north" or "south"
    open_x0: int,
    open_x1: int,
    cham_x0: int,
    cham_x1: int,
    hazard_threshold: bool = False,
):
    """Carve a 3 m deep reinforced-concrete safety/maintenance alcove OUTSIDE the train clearance gauge.

    Keeps Z_WALL_N / Z_WALL_S at Y=90 100% SOLID concrete lintel so the main tunnel bunker_cable bus
    runs continuously over the doorway with zero detachment!
    """
    is_n = (side == "north")
    z_wall = Z_WALL_N if is_n else Z_WALL_S
    dz = -1 if is_n else 1
    z_in_near = z_wall + dz      # 3312 (N) or 3325 (S)
    z_in_mid = z_wall + 2 * dz   # 3311 (N) or 3326 (S)
    z_in_far = z_wall + 3 * dz   # 3310 (N) or 3327 (S)
    z_back = z_wall + 4 * dz     # 3309 (N) or 3328 (S)
    z_jacket = z_wall + 5 * dz   # 3308 (N) or 3329 (S)

    z_lo, z_hi = min(z_in_near, z_in_far), max(z_in_near, z_in_far)

    # 1. Seal solid rock/concrete shell around entire chamber (back wall, side walls, roof, under-floor, outer jacket)
    for x in range(cham_x0 - 1, cham_x1 + 2):
        for y in range(Y_SUBBASE, 94):
            # Back concrete wall & stone earth jacket behind it
            if y == Y_FEET:
                bmat = "magenta_wool"
            elif y in (88, 89):
                bmat = "smooth_stone" if (x % 2 == 0) else "stone_bricks"
            else:
                bmat = "stone_bricks"
            wb.set_block(x, y, z_back, bmat)
            wb.set_block(x, y, z_jacket, "stone")

    for z in range(z_lo, z_hi + 1):
        for sx in (cham_x0 - 1, cham_x1 + 1):
            for y in range(Y_SUBBASE, 94):
                wb.set_block(sx, y, z, "magenta_wool" if y == Y_FEET else "gray_wool")
            # Solid rock outside side walls
            out_sx = sx - 1 if sx < cham_x0 else sx + 1
            for y in range(Y_BED, 93):
                if wb.name((out_sx, y, z)) in AIR:
                    wb.set_block(out_sx, y, z, "stone")

    # 2. Carve interior floor (Y=86), air volume (Y=87..90 -> 4.0 m tall!), and solid concrete roof (Y=91..93)
    for x in range(cham_x0, cham_x1 + 1):
        for z in range(z_lo, z_hi + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            # Smooth concrete floor with subtle damp border along back wall
            wb.set_block(x, Y_BED, z, "clay" if z == z_in_far else "smooth_stone")
            for y in range(Y_FEET, 91):
                wb.set_block(x, y, z, "air")
            # Solid structural concrete roof slabs at Y=91..93 (100% solid above niche deng_1 & cables!)
            wb.set_block(x, 91, z, "stone_bricks")
            wb.set_block(x, 92, z, "stone")
            wb.set_block(x, 93, z, "stone")

    # 3. Cut clean 5-block doorway opening through tunnel wall (Y=87..89 clear, Y=90 SOLID lintel header!)
    for x in range(open_x0, open_x1 + 1):
        wb.set_block(x, Y_BED, z_wall, "emerald_ore" if hazard_threshold else "chiseled_stone_bricks")
        for y in range(Y_FEET, 90):
            wb.set_block(x, y, z_wall, "air")
        wb.set_block(x, 90, z_wall, "gray_wool")  # SOLID continuous cable backing & concrete lintel!
    # Chamfered top corners of the 5-block niche portal at Y=89 (leaving full 3-block center at 3.0 m height!)
    wb.put_collapsible((open_x0, 89, z_wall), "gray_wool", "down", down_ew(16, 0))
    wb.put_collapsible((open_x1, 89, z_wall), "gray_wool", "down", down_ew(0, 16))
    # Dark concrete jamb pilasters flanking the opening
    for jx in (open_x0 - 1, open_x1 + 1):
        for y in range(Y_FEET, 91):
            wb.set_block(jx, y, z_wall, "magenta_wool" if y == Y_FEET else "gray_wool")


def build_tunnel_bore_and_niches(wb: StudioWorkbench):
    """Build vaulted concrete tunnel bore from X=-3704 to X=-3674 plus 3 recessed maintenance/refuge niches."""
    # First seal the Stalwar hollow underworld pocket along Z=3304..3312 for the whole tunnel length
    # so zero underground void leaks anywhere near our tunnel or niches!
    for x in range(X_PORTAL_INNER, X_SEAL_BACK + 1):
        for z in range(3304, Z_WALL_N):
            for y in range(Y_BED, Y_ROOF_SLAB + 1):
                if wb.name((x, y, z)) in AIR:
                    wb.set_block(x, y, z, "stone")

    # Build every X-slice of the vaulted barrel bore (X=-3704..-3674)
    for x in range(X_PORTAL_INNER, X_TUNNEL_END + 1):
        is_rib = (x in RIB_XS)
        _build_vault_slice(wb, x, is_rib=is_rib)

    # Flush cast-iron drainage inspection manholes in the north & south concrete gutters every 8 m
    for mx in (-3701, -3693, -3685, -3677):
        wb.set_block(mx, Y_FEET, Z_IN_N, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
        wb.set_block(mx, Y_FEET, Z_IN_S, "iron_trapdoor", facing="south", half="bottom", open="false", powered="false", waterlogged="false")

    # Re-lay straight rails inside the bore (X=-3704..-3674) on top of the finished sleepers
    for x in range(X_PORTAL_INNER, X_TUNNEL_END + 1):
        wb.set_block(x, Y_FEET, Z_RAIL_N, "rail", shape="east_west", waterlogged="false")
        wb.set_block(x, Y_FEET, Z_RAIL_S, "rail", shape="east_west", waterlogged="false")

    # Carve THREE recessed concrete safety & maintenance niches strictly between structural ribs!
    #   1) North Niche 1 (Bay 2, X=-3697..-3693 opening, X=-3698..-3692 chamber): Backup Diesel Generator & Electrical Bay
    _carve_recessed_niche(wb, side="north", open_x0=-3697, open_x1=-3693, cham_x0=-3698, cham_x1=-3692, hazard_threshold=True)
    #      Dedicated vertical diesel exhaust pipe & recessed flue chase directly behind sfz_fadianji (-3697, Z=3309)!
    wb.set_block(-3697, Y_BED, 3309, "andesite")
    for ey in (87, 88, 89):
        put_post(wb, (-3697, ey, 3309), "nether_bricks", axis="y")
    wb.set_block(-3697, 90, 3309, "dropper", facing="south", triggered="false")
    for ey in range(86, 94):
        wb.set_block(-3697, ey, 3308, "stone_bricks")

    #   2) South Niche (Bay 3, X=-3691..-3687 opening, X=-3692..-3685 chamber): Trackman's Maintenance & Tool Alcove
    _carve_recessed_niche(wb, side="south", open_x0=-3691, open_x1=-3687, cham_x0=-3692, cham_x1=-3685, hazard_threshold=False)
    #      Recessed 1-block concrete tool-pegboard alcove in South Niche back wall (X=-3691..-3689, Y=87..88, Z=3328)
    #      so authentic Soviet mechanic workbench gong_zuo_tai_1 tucks 100% flush with zero wall clip!
    for bx in range(-3691, -3688):
        wb.set_block(bx, Y_BED, 3328, "clay")
        wb.set_block(bx, 87, 3328, "air")
        wb.set_block(bx, 88, 3328, "air")
        for by in range(Y_SUBBASE, 94):
            wb.set_block(bx, by, 3329, "stone_bricks" if by <= 90 else "stone")
            wb.set_block(bx, by, 3330, "stone")

    #   3) North Niche 2 (Bay 4, X=-3685..-3681 opening, X=-3686..-3680 chamber): Stalker Field Shelter & Refuge Alcove
    _carve_recessed_niche(wb, side="north", open_x0=-3685, open_x1=-3681, cham_x0=-3686, cham_x1=-3680, hazard_threshold=False)

    # Embedded concrete conduit sleeves (quartz_pillar) linking ALL 3 niches cleanly into main wall buses (ZERO dead ends!)
    #   - North Niche 1 cabinet back riser + wall penetration to North Wall Bus:
    wb.set_block(-3693, 88, 3309, "quartz_pillar", axis="y")
    wb.set_block(-3693, 89, 3309, "quartz_pillar", axis="y")
    wb.set_block(-3693, 90, Z_WALL_N, "quartz_pillar", axis="z")
    #   - South Niche wall penetration from South Wall Bus + back-wall junction box:
    wb.set_block(-3688, 90, Z_WALL_S, "quartz_pillar", axis="z")
    wb.set_block(-3688, 90, 3328, "quartz_pillar", axis="z")
    #   - North Niche 2 wall penetration from North Wall Bus + back-wall junction box:
    wb.set_block(-3682, 90, Z_WALL_N, "quartz_pillar", axis="z")
    wb.set_block(-3682, 90, 3309, "quartz_pillar", axis="z")


# =============================================================================
# PHASE 4: MONUMENTAL SOVIET CONCRETE RAIL PORTAL & SPLAYED RETAINING WINGWALLS
# =============================================================================

def build_monumental_portal_and_wingwalls(wb: StudioWorkbench):
    """Build heavy Soviet monolithic concrete rail portal (X=-3706..-3705), keystone frieze,
    splayed retaining wingwalls (X=-3714..-3706), overhead signal/floodlight bracket, and signal mast."""
    # 4A. Main Poured-Concrete Portal Headwall at X=-3705 (Z=3311..3326, Y=86..95)
    #     First build the exact same vaulted tunnel arch opening through X=-3705!
    _build_vault_slice(wb, X_PORTAL_FACE, is_rib=True, mat_wall="gray_wool", mat_rib="gray_wool")
    # Re-lay rails at X=-3705
    wb.set_block(X_PORTAL_FACE, Y_FEET, Z_RAIL_N, "rail", shape="east_west", waterlogged="false")
    wb.set_block(X_PORTAL_FACE, Y_FEET, Z_RAIL_S, "rail", shape="east_west", waterlogged="false")

    # Heavy flanking concrete portal buttress piers at Z=3311..3313 & Z=3324..3326 (X=-3705..-3704)
    for x in (X_PORTAL_FACE, X_PORTAL_INNER):
        for z in (3311, 3312, 3313, 3324, 3325, 3326):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            wb.set_block(x, Y_BED, z, "magenta_wool")
            for y in range(Y_FEET, 96):
                if y == Y_FEET:
                    mat = "magenta_wool"
                elif z in (3313, 3324) and x == X_PORTAL_FACE and y in (88, 89):
                    # Authentic Soviet yellow-black tunnel clearance warning stripes on inner portal jambs!
                    mat = "emerald_ore"
                elif z in (3311, 3326):
                    mat = "stone_bricks" if y < 94 else "chiseled_stone_bricks"
                else:
                    mat = "gray_wool" if y < 94 else "stone_bricks"
                wb.set_block(x, y, z, mat)

    # Upper headwall attic spandrel across Z=3311..3326 at Y=94..95 (X=-3705)
    # Plus concealed portal cross-over conduit (quartz_pillar inside X=-3705 rib linking North Bus <-> Ceiling <-> South Bus!)
    for z in range(3311, 3327):
        wb.set_block(X_PORTAL_FACE, 94, z, "quartz_pillar" if 3313 <= z <= 3324 else ("gray_wool" if (z % 2 == 0) else "stone_bricks"),
                     **({"axis": "z"} if 3313 <= z <= 3324 else {}))
        wb.set_block(X_PORTAL_FACE, 95, z, "chiseled_stone_bricks" if 3313 <= z <= 3324 else "stone_bricks")
        # Beveled concrete parapet coping at Y=96 (shedding water cleanly backward into the green hill!)
        wb.put_collapsible((X_PORTAL_FACE, 96, z), "stone_bricks", "up", up_ew(8, 5))
    # Concealed vertical portal risers linking Y=90 wall cables up to Y=94 portal cross-over conduit!
    for py in range(90, 94):
        wb.set_block(X_PORTAL_FACE, py, Z_WALL_N, "quartz_pillar", axis="y")
        wb.set_block(X_PORTAL_FACE, py, Z_WALL_S, "quartz_pillar", axis="y")
    # Open central crown bay at X=-3705, Y=93 (Z=3318..3319) so portal deng_1 sits 1 block INSIDE the concrete arch!
    wb.set_block(X_PORTAL_FACE, 93, 3318, "air")
    wb.set_block(X_PORTAL_FACE, 93, 3319, "air")

    # 4B. Proud Projecting Portal Arch Collar, Pilasters & Central Keystone Frieze at X=-3706!
    #     Gives real 3D architectural relief & deep shadow reveal on the facade!
    for z in (3312, 3313, 3324, 3325):
        wb.set_block(X_PORTAL_COLLAR, Y_SUBBASE, z, "stone")
        wb.set_block(X_PORTAL_COLLAR, Y_BED, z, "magenta_wool")
        for y in range(Y_FEET, 95):
            if z in (3312, 3325):
                # Outer stepped pilaster wing columns
                wb.set_block(X_PORTAL_COLLAR, y, z, "magenta_wool" if y == Y_FEET else "stone_bricks")
            else:
                # Inner arch jamb pilasters (Z=3313, 3324)
                wb.set_block(X_PORTAL_COLLAR, y, z, "magenta_wool" if y == Y_FEET else "gray_wool")
        # Stepped pilaster top cornice caps at Y=95
        wb.put_collapsible((X_PORTAL_COLLAR, 95, z), "chiseled_stone_bricks", "up", up_ew(10, 14))

    # Solid concrete pier springline capitals at (-3706, 90, 3314 & 3323) cleanly anchoring West ends of main tunnel cables!
    wb.put_collapsible((X_PORTAL_COLLAR, 90, Z_IN_N), "gray_wool", "down", down_ns(16, 4))
    wb.put_collapsible((X_PORTAL_COLLAR, 90, Z_IN_S), "gray_wool", "down", down_ns(4, 16))

    # Projecting Beveled Concrete Arch Voussoir Ring at X=-3706 (Y=91..94, Z=3314..3323)
    # 100% UNBROKEN smooth semicircular concrete arch crown (indoor deng_1 moved safely inside to X=-3705!)
    wb.put_collapsible((X_PORTAL_COLLAR, 91, 3314), "chiseled_stone_bricks", "down", down_ns(16, 4))
    wb.put_collapsible((X_PORTAL_COLLAR, 91, 3323), "chiseled_stone_bricks", "down", down_ns(4, 16))
    wb.set_block(X_PORTAL_COLLAR, 92, 3314, "stone_bricks")
    wb.set_block(X_PORTAL_COLLAR, 92, 3323, "stone_bricks")
    wb.put_collapsible((X_PORTAL_COLLAR, 92, 3315), "chiseled_stone_bricks", "down", down_ns(16, 6))
    wb.put_collapsible((X_PORTAL_COLLAR, 92, 3322), "chiseled_stone_bricks", "down", down_ns(6, 16))
    for z in (3314, 3315, 3322, 3323):
        wb.set_block(X_PORTAL_COLLAR, 93, z, "stone_bricks")
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3316), "chiseled_stone_bricks", "down", down_ns(16, 6))
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3321), "chiseled_stone_bricks", "down", down_ns(6, 16))
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3317), "chiseled_stone_bricks", "down", down_ns(6, 3))
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3320), "chiseled_stone_bricks", "down", down_ns(3, 6))
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3318), "chiseled_stone_bricks", "down", (3, 3, 3, 3))
    wb.put_collapsible((X_PORTAL_COLLAR, 93, 3319), "chiseled_stone_bricks", "down", (3, 3, 3, 3))
    # Central projecting arch crown & keystone frieze tablet at Y=94..96
    for z in range(3314, 3324):
        is_keystone = 3317 <= z <= 3320
        wb.set_block(X_PORTAL_COLLAR, 94, z, "chiseled_stone_bricks" if is_keystone else "gray_wool")
        if is_keystone:
            wb.set_block(X_PORTAL_COLLAR, 95, z, "chiseled_stone_bricks")
            wb.put_collapsible((X_PORTAL_COLLAR, 96, z), "stone_bricks", "up", up_ew(4, 8))
        else:
            wb.put_collapsible((X_PORTAL_COLLAR, 95, z), "stone_bricks", "up", up_ew(8, 12))

    # 4C. Monumental 2-Tier Monolithic Concrete Retaining Wingwalls (X=-3715..-3707)
    #     Unbroken smooth sloped concrete coping from portal height (Y=94.6) down to cutting grade (Y=87.4)
    #     with bold vertical concrete buttress pilasters at X=-3710 & X=-3714!
    for x in range(-3715, X_PORTAL_COLLAR):
        h_e = wingwall_top_h(x + 0.5)
        h_w = wingwall_top_h(x - 0.5)
        y_base = max(Y_FEET, int(math.floor(min(h_w, h_e))))
        d_w = max(1, min(16, int(round((h_w - y_base) * 16))))
        d_e = max(1, min(16, int(round((h_e - y_base) * 16))))
        is_buttress = (x in (-3714, -3710, -3707))

        zn = wingwall_north_z(x)
        zs = wingwall_south_z(x)

        for wz, out_dz in ((zn, -1), (zs, 1)):
            # Exposed front retaining wall column at wz
            wb.set_block(x, Y_SUBBASE, wz, "stone")
            wb.set_block(x, Y_BED, wz, "magenta_wool")
            for y in range(Y_FEET, y_base):
                mat = "magenta_wool" if y == Y_FEET else ("gray_wool" if is_buttress else "stone_bricks")
                wb.set_block(x, y, wz, mat)
            wb.put_collapsible((x, y_base, wz), "chiseled_stone_bricks" if is_buttress else "gray_wool", "up", up_ew(d_w, d_e))
            for cy in range(y_base + 1, 97):
                if wb.name((x, cy, wz)) not in AIR:
                    wb.set_block(x, cy, wz, "air")
            # Solid buried stone backing behind retaining wall strictly BELOW the grass turf line (owned by Phase 6!)
            wb.set_block(x, Y_SUBBASE, wz + out_dz, "stone")
            for y in range(Y_BED, max(Y_FEET, y_base - 1)):
                wb.set_block(x, y, wz + out_dz, "stone")

            if x in (-3712, -3709):
                wb.set_block(x, Y_FEET, wz, "andesite")

        # Seal the single architectural step transition cleanly at X=-3710/-3711
        if x == -3711:
            for step_z in (3312, 3325):
                for y in range(Y_BED, y_base):
                    wb.set_block(x, y, step_z, "gray_wool")
                wb.put_collapsible((x, y_base, step_z), "chiseled_stone_bricks", "up", up_ew(d_w, d_e))

    # 4D. Trackside Soviet Railway Signal Mast («Светофор») at (-3710, Y=87..91, Z=3324)
    #     Positioned cleanly on the south ballast shoulder strictly OUTSIDE the rail gauge (rails at Z=3317, 3320)!
    wb.set_block(-3710, Y_BED, 3324, "stone_bricks")
    wb.set_block(-3710, Y_FEET, 3324, "emerald_ore")         # Hazard-striped concrete signal plinth
    for sy in (88, 89):
        put_post(wb, (-3710, sy, 3324), "redstone_ore", axis="y")
    wb.set_block(-3710, 90, 3324, "cyan_terracotta")         # Steel signal head housing (supports sfz_jingdeng at Y=91!)
    # Ultra-sleek horizontal steel signal bracket arm pointing west toward oncoming trains
    put_post(wb, (-3711, 90, 3324), "redstone_ore", axis="x")


# =============================================================================
# PHASE 5: HERMETIC TUNNEL SEAL, BUCKLED BLAST BULKHEAD & CRUSHED RAILCAR AT CORDON BOUNDARY
# =============================================================================

def build_collapse_and_hermetic_seal(wb: StudioWorkbench):
    """Seal the 150 m raw void tunnel 100% light-tight right at cordon_boundary (X=-3671.5)
    with a dramatic rockfall cave-in, buckled steel blast bulkhead, and crushed Soviet freight railcar."""
    # 5A. 100% HERMETIC SOLID ROCK & CONCRETE SEAL (X=-3668..-3663, Y=85..95, Z=3300..3330)
    #     Completely plugs BOTH the main tunnel bore AND the north Stalwar subsurface void!
    for x in range(-3668, X_SEAL_BACK + 1):
        for z in range(3300, 3331):
            for y in range(Y_SUBBASE, Y_ROOF_SLAB + 1):
                if wb.name((x, y, z)) in AIR or (Z_WALL_N <= z <= Z_WALL_S and Y_BED <= y <= Y_ROOF_SLAB):
                    h = det_hash(x, y, z, salt=91)
                    wb.set_block(x, y, z, "cobblestone" if h < 0.25 else "stone")

    # 5B. Buckled Heavy Soviet Steel Blast Bulkhead & Collapsed Concrete Crown (X=-3670..-3669)
    for x in (-3670, -3669):
        for z in range(Z_WALL_N, Z_WALL_S + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            wb.set_block(x, Y_BED, z, "cobblestone" if z in range(Z_IN_N, Z_IN_S + 1) else "stone_bricks")
            for y in range(Y_FEET, Y_ROOF_SLAB + 1):
                if x == -3669:
                    # Solid back backup bulkhead wall (100% light-tight secondary seal!)
                    if y <= 90 and 3315 <= z <= 3322:
                        wb.set_block(x, y, z, "redstone_ore" if ((z + y) % 2 == 0) else "nether_bricks")
                    else:
                        wb.set_block(x, y, z, "cobblestone" if det_hash(x, y, z, 19) < 0.5 else "stone")
                else:
                    # Front buckled bulkhead face at X=-3670:
                    #   - South half (Z=3319..3323, Y=87..90): bent riveted steel blast door leaves & yellow-black hazard jamb!
                    #   - North half & upper crown (Z=3314..3318 or Y>=91): massive collapsed rock & concrete vault chunks!
                    if z in (Z_WALL_N, Z_WALL_S) or y == Y_ROOF_SLAB:
                        wb.set_block(x, y, z, "stone_bricks")
                    elif z == 3323 and 87 <= y <= 90:
                        wb.set_block(x, y, z, "emerald_ore")  # Blast door hazard frame
                    elif 3319 <= z <= 3322 and 87 <= y <= 90:
                        wb.set_block(x, y, z, "redstone_ore" if y in (88, 89) else "nether_bricks")
                    elif 3317 <= z <= 3321 and y == 91:
                        wb.set_block(x, y, z, "cyan_terracotta")  # Buckled steel header beam
                    else:
                        # Crushing cave-in gray concrete & bedrock boulders (NO red-brick cracked_stone_bricks!)
                        h = det_hash(x, y, z, salt=107)
                        wb.set_block(x, y, z, "chiseled_stone_bricks" if h < 0.35 else ("cobblestone" if h < 0.72 else "andesite"))

    # 5C. Massive Sloped Rockfall Mound & Fallen Concrete Vault Chunks (X=-3673..-3671)
    #     All gray shattered concrete & bedrock (ZERO red-brick textures!) + eliminates 1-block pinch at (-3673, 87, 3321)!
    rubble_profile = [
        # (x, z, top_full_y, slope_depths_ew, mat)
        (-3671, 3314, 91, (4, 16), "cobblestone"),
        (-3671, 3315, 92, (2, 16), "chiseled_stone_bricks"),
        (-3671, 3316, 91, (6, 16), "cobblestone"),
        (-3671, 3321, 90, (5, 16), "stone_bricks"),
        (-3671, 3322, 90, (4, 15), "stone"),
        (-3671, 3323, 91, (6, 16), "chiseled_stone_bricks"),
        (-3672, 3314, 89, (3, 14), "cobblestone"),
        (-3672, 3315, 90, (2, 14), "andesite"),
        (-3672, 3316, 89, (5, 14), "cobblestone"),
        (-3672, 3321, 88, (3, 14), "cobblestone"),
        (-3672, 3322, 88, (3, 13), "stone"),
        (-3672, 3323, 89, (4, 15), "chiseled_stone_bricks"),
        (-3673, 3314, 87, (2, 12), "cobblestone"),
        (-3673, 3315, 88, (2, 11), "chiseled_stone_bricks"),
        (-3673, 3316, 87, (2, 10), "cobblestone"),
        (-3673, 3321, 87, (3, 11), "cobblestone"),
        (-3673, 3322, 87, (2, 10), "stone"),
        (-3673, 3323, 87, (3, 13), "andesite"),
    ]
    for rx, rz, ry_top, ew, rmat in rubble_profile:
        for y in range(Y_FEET, ry_top):
            h = det_hash(rx, y, rz, salt=213)
            wb.set_block(rx, y, rz, rmat if h < 0.6 else "stone")
        wb.put_collapsible((rx, ry_top, rz), rmat, "up", up_ew(ew[0], ew[1]))

    # Fallen shattered concrete vault beam hanging diagonally down onto the crushed railcar at X=-3671..-3672, Y=91..92
    wb.set_block(-3671, 92, 3317, "stone_bricks")
    wb.set_block(-3671, 92, 3318, "chiseled_stone_bricks")
    wb.put_collapsible((-3672, 92, 3317), "stone_bricks", "down", down_ew(0, 14))
    wb.put_collapsible((-3672, 92, 3318), "chiseled_stone_bricks", "down", down_ew(2, 16))
    wb.put_collapsible((-3671, 91, 3319), "chiseled_stone_bricks", "down", down_ew(4, 16))

    # 5D. Crushed Soviet Freight Railcar Rear Frame & Bogie Pinned by the Collapse (X=-3674..-3671, Z=3317..3320)
    #     Riveted blue-gray/rusted Soviet industrial steel (redstone_ore + cyan_terracotta + nether_bricks) on dark bogies!
    for x in (-3674, -3673, -3672, -3671):
        if x in (-3674, -3672):
            wb.put_collapsible((x, Y_FEET, Z_RAIL_N), "obsidian", "up", (12, 12, 12, 12))
            wb.put_collapsible((x, Y_FEET, Z_RAIL_S), "obsidian", "up", (12, 12, 12, 12))
        else:
            wb.put_collapsible((x, Y_FEET, Z_RAIL_N), "nether_bricks", "up", (9, 9, 9, 9))
            wb.put_collapsible((x, Y_FEET, Z_RAIL_S), "nether_bricks", "up", (9, 9, 9, 9))
        for cz in (3318, 3319):
            wb.set_block(x, Y_FEET, cz, "nether_bricks" if x >= -3673 else "cyan_terracotta")

    # Rear steel bumper coupler beam at X=-3674, Y=88 (Z=3317..3320)
    for cz in range(Z_RAIL_N, Z_RAIL_S + 1):
        wb.put_collapsible((-3674, 88, cz), "redstone_ore" if cz in (3317, 3320) else "emerald_ore", "up", (10, 10, 10, 10))

    # Buckled riveted steel freight-car body (X=-3673..-3671, Z=3317..3320, Y=88..90)
    for x in (-3673, -3672, -3671):
        for cz in range(Z_RAIL_N, Z_RAIL_S + 1):
            wb.set_block(x, 88, cz, "redstone_ore" if cz in (3318, 3319) else "cyan_terracotta")
            if x >= -3672 or cz in (Z_RAIL_N, Z_RAIL_S):
                wb.set_block(x, 89, cz, "nether_bricks" if (cz in (Z_RAIL_N, Z_RAIL_S) and x == -3672) else "redstone_ore")
        if x == -3673:
            wb.put_collapsible((x, 90, 3317), "cyan_terracotta", "up", up_ew(2, 11))
            wb.put_collapsible((x, 90, 3320), "nether_bricks", "up", up_ew(4, 13))
            wb.put_collapsible((x, 89, 3318), "cyan_terracotta", "up", up_ew(4, 14))
            wb.put_collapsible((x, 89, 3319), "redstone_ore", "up", up_ew(6, 15))
        elif x == -3672:
            wb.put_collapsible((x, 90, 3317), "nether_bricks", "up", up_ew(9, 16))
            wb.put_collapsible((x, 90, 3318), "cyan_terracotta", "up", up_ew(8, 15))
            wb.put_collapsible((x, 90, 3319), "cyan_terracotta", "up", up_ew(6, 13))
            wb.put_collapsible((x, 90, 3320), "nether_bricks", "up", up_ew(10, 16))
        else:
            for cz in (3317, 3318, 3319, 3320):
                wb.set_block(x, 90, cz, "cobblestone" if cz in (3317, 3318) else "nether_bricks")

    # Grounded twisted rebar & torn railcar struts (iron_bars) tucked cleanly into solid boulders/chassis!
    put_bars(wb, -3673, 90, 3318, e=True, n=True)
    put_bars(wb, -3673, 89, 3315, e=True)
    put_bars(wb, -3673, 88, 3323, e=True)

    # Two hazard-striped concrete beacon pedestals FLUSH against north & south tunnel walls (Z=3314 & Z=3323,
    # keeping full 8 m wide front viewing floor clear with ZERO 1-block pinch warnings!)
    for pz in (3314, 3323):
        wb.set_block(-3676, Y_FEET, pz, "emerald_ore")

    # Soviet striped railway track-end buffer chocks on the twin rails right in front of the crushed railcar!
    for rz in (Z_RAIL_N, Z_RAIL_S):
        wb.put_collapsible((-3675, Y_FEET, rz), "emerald_ore", "up", up_ew(3, 10))


# =============================================================================
# PHASE 6: LAPLACE SINGLE-LAYER FRAMEDBLOCKS HILLSIDE SCULPTOR (ERASES QUARTZ PLATEAU!)
# =============================================================================

def _exact_surface_y(ov: PlanOverlay, x: int, z: int) -> float:
    for y in range(104, 78, -1):
        n = ov.name((x, y, z))
        if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
            continue
        if n == "framedblocks:framed_collapsible_block":
            _, y1 = framed_collapsible_y_span(ov.entity((x, y, z)), 0.5, 0.5)
            return y + y1
        return y + 1.0
    return 86.0


def _exact_corner_y(ov: PlanOverlay, vx: int, vz: int) -> float:
    vals = []
    for (cx, cz, fx, fz) in (
        (vx - 1, vz - 1, 0.98, 0.98),
        (vx, vz - 1, 0.02, 0.98),
        (vx, vz, 0.02, 0.02),
        (vx - 1, vz, 0.98, 0.02),
    ):
        for y in range(104, 78, -1):
            n = ov.name((cx, y, cz))
            if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
                continue
            if n == "framedblocks:framed_collapsible_block":
                _, y1 = framed_collapsible_y_span(ov.entity((cx, y, cz)), fx, fz)
                vals.append(y + y1)
            else:
                vals.append(y + 1.0)
            break
    return sum(vals) / len(vals) if vals else 87.0


def sculpt_hillside_and_cutting_slopes(wb: StudioWorkbench):
    """Replace the erased 24x16 quartz_block hilltop slab and blend BOTH cutting embankments into a
    seamless, naturally domed grassy hillside using a strict single-layer FramedBlocks Laplace solver."""
    # Read original world heights (for untouched outer boundary Dirichlet anchors)
    orig_ov = PlanOverlay(wb.view)

    # Blending domain covering the entire portal hillside, erased quartz zone, and wide NW/SW cutting slopes
    hx0, hx1 = -3725, -3676
    hz0, hz1 = 3299, 3337

    def is_cutting_or_portal(x: int, z: int) -> bool:
        # Portal main headwall X=-3705 covers Z=3311..3326; projecting arch collar X=-3706 covers ONLY Z=3312..3325!
        # That keeps (-3706, 3311) & (-3706, 3326) inside editable_cells so ZERO 1x1 death shafts can exist!
        if x == X_PORTAL_FACE and 3311 <= z <= 3326:
            return True
        if x == X_PORTAL_COLLAR and 3312 <= z <= 3325:
            return True
        if -3715 <= x <= X_PORTAL_COLLAR - 1:
            if wingwall_north_z(x) <= z <= wingwall_south_z(x):
                return True
        if x <= -3716:
            zn, zs = track_rail_zs(x)
            if min(3315, zn - 3) <= z <= zs + 3:
                return True
        return False

    editable_cells: set[tuple[int, int]] = set()
    for x in range(hx0 + 1, hx1):
        for z in range(hz0 + 1, hz1):
            if is_cutting_or_portal(x, z):
                continue
            if _is_preserved_tree_col(x, z):
                continue
            in_hill_crown = (-3704 <= x <= -3677 and 3306 <= z <= 3335)
            in_north_wing_bank = (-3724 <= x <= -3704 and 3300 <= z <= 3312)
            in_south_wing_bank = (-3720 <= x <= -3704 and 3325 <= z <= 3335)
            if in_hill_crown or in_north_wing_bank or in_south_wing_bank:
                editable_cells.add((x, z))

    def arch_anchor_y(x: int, z: int) -> float | None:
        if x == X_PORTAL_FACE and 3311 <= z <= 3326:
            return 95.30
        # Tuck turf cleanly 0.35 m BELOW the concrete wingwall parapet coping so ZERO grass wedges poke through concrete!
        if x == X_PORTAL_COLLAR and z in (3312, 3325):
            return wingwall_top_h(x) - 0.35
        if -3715 <= x <= X_PORTAL_COLLAR - 1:
            if z == wingwall_north_z(x) or z == wingwall_south_z(x):
                return max(87.0, wingwall_top_h(x) - 0.35)
        if x <= -3716 and is_cutting_or_portal(x, z):
            return 87.0
        return None

    # Build shared vertex height field vh[(vx, vz)]
    vh: dict[tuple[int, int], float] = {}
    fixed_verts: set[tuple[int, int]] = set()
    for vx in range(hx0, hx1 + 2):
        for vz in range(hz0, hz1 + 2):
            adj = ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz))
            if all(c in editable_cells for c in adj):
                vh[(vx, vz)] = _exact_corner_y(orig_ov, vx, vz)
            else:
                fixed_verts.add((vx, vz))
                ahs = [h for c in adj if (h := arch_anchor_y(c[0], c[1])) is not None]
                if ahs:
                    vh[(vx, vz)] = sum(ahs) / len(ahs)
                else:
                    vh[(vx, vz)] = _exact_corner_y(orig_ov, vx, vz)

    # Pin a gentle, organic hilltop dome ridge over the erased quartz slab so it reads as a natural hill,
    # NEVER a flat plateau AND guaranteeing >= 1.5 m earth cover over the Y=94 concrete tunnel vault!
    dome_targets: dict[tuple[int, int], float] = {}
    free_list = sorted(set(vh.keys()) - fixed_verts)

    # Compute distance to fixed vertices for smooth zero-at-boundary attenuation
    dist_fixed: dict[tuple[int, int], int] = {v: 0 for v in fixed_verts}
    q = deque(fixed_verts)
    while q:
        v = q.popleft()
        d = dist_fixed[v]
        if d >= 7:
            continue
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nb = (v[0] + dx, v[1] + dz)
            if nb in vh and nb not in dist_fixed:
                dist_fixed[nb] = d + 1
                q.append(nb)

    # Solve Laplace equation with soft harmonic dome pull over the tunnel crown (X=-3702..-3680, Z=3313..3325)
    omega = 1.62
    for _ in range(280):
        for (vx, vz) in free_list:
            avg = 0.25 * (vh[(vx - 1, vz)] + vh[(vx + 1, vz)] + vh[(vx, vz - 1)] + vh[(vx, vz + 1)])
            # Soft natural Gaussian hillock rise (+1.45 m peak around (-3693, 3318)) over former quartz slab!
            dx_d = (vx - (-3693.0)) / 9.5
            dz_d = (vz - 3318.5) / 6.5
            r2 = dx_d * dx_d + dz_d * dz_d
            if r2 < 2.2:
                dome_bump = 0.045 * math.exp(-r2 * 1.35)
                avg += dome_bump
            vh[(vx, vz)] = vh[(vx, vz)] + omega * (avg - vh[(vx, vz)])
            # Guarantee tunnel overburden cover >= 95.35 directly over concrete vault (X=-3704..-3676, Z=3313..3324)
            if -3704 <= vx <= -3676 and 3313 <= vz <= 3325:
                vh[(vx, vz)] = max(vh[(vx, vz)], 95.38)

    # Add subtle organic micro-relief (strictly attenuated to 0 at boundary!)
    for v in free_list:
        d = dist_fixed.get(v, 7)
        atten = min(1.0, max(0.0, (d - 1) / 4.5))
        vh[v] += 0.14 * atten * _smooth_noise(v[0], v[1], scale=0.21, seed=67)
        if -3704 <= v[0] <= -3676 and 3313 <= v[1] <= 3325:
            vh[v] = max(vh[v], 95.30)

    # Strict Single-Layer FramedBlocks Layer Assignment (|dL| <= 1, ZERO double-stacked grass slopes!)
    cell_layer: dict[tuple[int, int], int] = {}
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            if (x, z) in editable_cells:
                h_avg = 0.25 * (vh[(x, z)] + vh[(x + 1, z)] + vh[(x, z + 1)] + vh[(x + 1, z + 1)])
                cell_layer[(x, z)] = int(math.floor(h_avg - 1e-4))
            else:
                h_s = _exact_surface_y(orig_ov, x, z)
                cell_layer[(x, z)] = int(math.floor(h_s - 1e-4))

    for _ in range(24):
        changed = False
        for (x, z) in editable_cells:
            nbrs = [cell_layer[(x + dx, z + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in editable_cells]
            if not nbrs:
                continue
            lo_n = max(v - 1 for v in nbrs)
            hi_n = min(v + 1 for v in nbrs)
            if lo_n <= hi_n:
                nl = max(lo_n, min(hi_n, cell_layer[(x, z)]))
                # Never dip below Y=95 directly above Y=94 tunnel vault!
                if -3704 <= x <= -3677 and 3313 <= z <= 3324:
                    nl = max(nl, 95)
                if nl != cell_layer[(x, z)]:
                    cell_layer[(x, z)] = nl
                    changed = True
        if not changed:
            break

    # Clamp free vertices into exact common intersection [max(L), min(L)+1] -> 0/16 zero-step seams!
    for v in free_list:
        vx, vz = v
        ls = [cell_layer[c] for c in ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz)) if c in editable_cells]
        lo = float(max(ls))
        hi = float(min(ls) + 1)
        if lo <= hi:
            vh[v] = max(lo, min(hi, vh[v]))

    # Write strict single-layer hillside columns!
    for (x, z) in sorted(editable_cells):
        h_nw = vh[(x, z)]
        h_sw = vh[(x, z + 1)]
        h_se = vh[(x + 1, z + 1)]
        h_ne = vh[(x + 1, z)]
        y_cell = cell_layer[(x, z)]
        d_nw = max(0, min(16, int(round((h_nw - y_cell) * 16))))
        d_sw = max(0, min(16, int(round((h_sw - y_cell) * 16))))
        d_se = max(0, min(16, int(round((h_se - y_cell) * 16))))
        d_ne = max(0, min(16, int(round((h_ne - y_cell) * 16))))
        if max(d_nw, d_sw, d_se, d_ne) == 0:
            y_cell -= 1
            d_nw = d_sw = d_se = d_ne = 16

        # Protect tunnel vault (Y=94) & exact 3 niche roof slabs (Y=91..93), solidly backfilling ALL air & buried grass!
        over_main_vault = (-3704 <= x <= -3674 and 3313 <= z <= 3324)
        over_niche = (
            (-3699 <= x <= -3691 and 3309 <= z <= 3312)
            or (-3693 <= x <= -3684 and 3325 <= z <= 3329)
            or (-3687 <= x <= -3679 and 3309 <= z <= 3312)
        )
        fill_y0 = (Y_ROOF_SLAB + 1) if over_main_vault else (Y_ROOF_SLAB if over_niche else 80)
        for y in range(fill_y0, y_cell):
            cur = wb.name((x, y, z))
            if cur in ("minecraft:spruce_wood", "minecraft:spruce_leaves"):
                continue
            if y >= Y_BED or cur in AIR or cur in ("minecraft:grass_block", "framedblocks:framed_collapsible_block"):
                wb.set_block(x, y, z, "dirt" if y >= y_cell - 2 else "stone")

        # Lush natural Cordon grass_block topsoil across the entire sculpted hillside (no artificial dark rings!)
        mat = "grass_block"

        if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
            wb.set_block(x, y_cell, z, mat)
        else:
            wb.put(
                (x, y_cell, z),
                make_collapsible_state("up", rot_split=False),
                make_collapsible_be(x, y_cell, z, mat, "up", (d_nw, d_sw, d_se, d_ne)),
            )
            wb.features["framed_blocks"] += 1

        # Clear any old blocks/quartz/double-slopes strictly above y_cell (preserving live spruce trees!)
        for y in range(y_cell + 1, 102):
            cur = wb.name((x, y, z))
            if cur in AIR or cur in ("minecraft:spruce_wood", "minecraft:spruce_leaves"):
                continue
            wb.set_block(x, y, z, "air")

        # Natural sparse ferns & dry grass tufts on flat/gentle crest patches (only over full 16/16 tops!)
        if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16) and mat == "grass_block" and wb.name((x, y_cell + 1, z)) in AIR:
            hr = det_hash(x, y_cell, z, salt=309)
            if hr < 0.09:
                wb.set_block(x, y_cell + 1, z, "fern")
            elif hr < 0.16:
                wb.set_block(x, y_cell + 1, z, "grass")
            elif hr < 0.185 and x <= -3698:
                wb.set_block(x, y_cell + 1, z, "dead_bush")

    # 6B. Natural Half-Embedded Mossy Granite Outcrop & Contour-Flat Grounded Spruce Deadwood Logs!
    def surface_top_int(x: int, z: int) -> int:
        for y in range(100, 88, -1):
            n = wb.name((x, y, z))
            if n not in AIR and n not in ("minecraft:fern", "minecraft:grass", "minecraft:dead_bush"):
                return y
        return 95

    # Low sculpted mossy outcrop embedded naturally into the hill dome at (-3695..-3693, Z=3320..3321)
    for bx, bz, d_cap, bmat in (
        (-3695, 3320, (6, 10, 14, 8), "mossy_cobblestone"),
        (-3694, 3320, (12, 16, 15, 10), "stone"),
        (-3693, 3320, (10, 12, 6, 4), "mossy_cobblestone"),
        (-3694, 3321, (14, 8, 6, 12), "cobblestone"),
    ):
        sy = surface_top_int(bx, bz)
        wb.set_block(bx, sy, bz, "dirt")
        wb.put_collapsible((bx, sy + 1, bz), bmat, "up", d_cap)

    # Grounded half-embedded fallen spruce deadwood logs (`minecraft:spruce_wood`, bark on all 6 faces!)
    # Nestled flush directly into the sculpted hill turf (ZERO elevated dirt plinths, ZERO vertical kinks!)
    for lz, x_start, x_end in ((3317, -3697, -3693), (3319, -3687, -3683)):
        log_y = min(surface_top_int(lx, lz) for lx in range(x_start, x_end))
        for lx in range(x_start, x_end):
            wb.set_block(lx, log_y - 1, lz, "dirt")
            wb.set_block(lx, log_y, lz, "spruce_wood", axis="x")
            if wb.name((lx, log_y + 1, lz)) not in AIR:
                wb.set_block(lx, log_y + 1, lz, "air")


    # 6C. Global Single-Layer Grass Hygiene & Floating Leaf Purge across ALL of ALLOWED_BOUNDS!
    #     1) Eliminate ALL double-layered grass columns (convert any grass_block / grass frame strictly beneath highest grass to dirt)
    #     2) Backfill dirt under ANY framed grass block floating over air (e.g. (-3717, 86, 3302), (-3716, 86, 3301..3302))
    #     3) Delete ALL isolated 6-disconnected spruce_leaves inside ALLOWED_BOUNDS while keeping connected live canopies intact!
    bx0, bx1, by0, by1, bz0, bz1 = ALLOWED_BOUNDS
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            grass_cells: list[int] = []
            for y in range(by0, by1 + 1):
                p = (x, y, z)
                n = wb.name(p)
                if n == "minecraft:grass_block":
                    grass_cells.append(y)
                elif n == "framedblocks:framed_collapsible_block":
                    be = wb.bes.get(p) or wb.view.entities.get(p)
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "") if be else ""
                    if camo in ("minecraft:grass_block", "minecraft:podzol", "minecraft:coarse_dirt"):
                        grass_cells.append(y)
                        # Guarantee solid earth support directly underneath every framed grass slope!
                        sy = y - 1
                        while sy >= by0 and wb.name((x, sy, z)) in AIR:
                            wb.set_block(x, sy, z, "dirt")
                            sy -= 1
            if len(grass_cells) >= 2:
                top_gy = max(grass_cells)
                for gy in grass_cells:
                    if gy < top_gy:
                        wb.set_block(x, gy, z, "dirt")

    # Remove 6-disconnected floating spruce_leaves inside ALLOWED_BOUNDS (BFS from live spruce_wood trunks!)
    all_leaves: set[tuple[int, int, int]] = set()
    all_woods: set[tuple[int, int, int]] = set()
    for x in range(bx0 - 2, bx1 + 3):
        for z in range(bz0 - 2, bz1 + 3):
            for y in range(by0, by1 + 2):
                p = (x, y, z)
                n = wb.name(p) if wb.in_bounds(p) else get(wb.view.block(p), "Name", "")
                if n == "minecraft:spruce_leaves":
                    all_leaves.add(p)
                elif n == "minecraft:spruce_wood":
                    all_woods.add(p)
    vis_l = set(all_woods)
    ql = deque(all_woods)
    while ql:
        cx, cy, cz = ql.popleft()
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (cx + dx, cy + dy, cz + dz)
            if nb in all_leaves and nb not in vis_l:
                vis_l.add(nb)
                ql.append(nb)
    for lp in sorted(all_leaves - vis_l):
        if wb.in_bounds(lp):
            wb.allow_protected.add(lp)
            wb.set_block(*lp, "air")


# =============================================================================
# PHASE 7: INDUSTRIAL LIGHTING (deng_1) & 100% CONNECTED ZERO-DEAD-END raidpack:bunker_cable
# =============================================================================

def build_lighting_and_cables(wb: StudioWorkbench):
    """Install industrial ZCraft deng_1 fixtures & 100% connected, zero-dead-end raidpack:bunker_cable network."""
    # 7A. Ceiling fluorescent lamps (deng_1) — ALL indoors under SOLID concrete Y+1!
    lamp_positions = [
        # Portal inner arch floodlight (1 block INSIDE the concrete arch at X=-3705 under solid Y=94 headwall slab!)
        ((X_PORTAL_FACE, 93, 3318), "north", "Портальный светильник под сводом въезда"),
        # Tunnel vault crown lamps centered in each 5 m structural bay (under solid Y=94 vault roof slab!)
        ((-3701, 93, 3318), "north", "Освещение тоннеля — пролёт 1"),
        ((-3695, 93, 3318), "north", "Освещение тоннеля — пролёт 2"),
        ((-3689, 93, 3318), "north", "Освещение тоннеля — пролёт 3"),
        ((-3683, 93, 3318), "north", "Освещение тоннеля — пролёт 4"),
        ((-3677, 93, 3318), "north", "Освещение тоннеля — перед обвалом"),
        # Recessed niche interior ceiling lamps (under solid Y=91 concrete niche roofs!)
        ((-3695, 90, 3311), "north", "Освещение генераторной ниши"),
        ((-3689, 90, 3326), "north", "Освещение ремонтной ниши путейцев"),
        ((-3683, 90, 3311), "north", "Освещение сталкерской ниши"),
    ]
    for pos, fac, role in lamp_positions:
        ok = wb.place_prop("deng_1", pos, fac, role=role, group="Тоннельное освещение", allow_floating=True)
        assert ok, f"CRITICAL LIGHT DROPPED: deng_1 at {pos} ({role})"

    # 7B. 100% Connected Zero-Dead-End raidpack:bunker_cable Power Network!
    #     1) North Niche 1 Power Feed (5 connected blocks, ZERO dead tails!):
    #        Vertical riser out of dian_xiang_6 (-3693, 89..90, 3310) -> ceiling trunk (-3693, 90, 3311..3312)
    #        straight into quartz_pillar wall sleeve (-3693, 90, 3313) -> North Wall Bus, PLUS 1-block branch
    #        (-3694, 90, 3311) straight into niche lamp deng_1 (-3695, 90, 3311)!
    assert wb.route_bunker_cable((-3693, 89, 3310), (-3693, 90, 3310), mount="wall_north", require_min_len=2) == 2
    assert wb.route_bunker_cable((-3693, 90, 3311), (-3693, 90, 3312), mount="ceiling", require_min_len=2) == 2
    assert wb.route_bunker_cable((-3694, 90, 3311), (-3694, 90, 3311), mount="ceiling", require_min_len=1) == 1

    #     2) Unbroken 34 m North Tunnel Wall Main Armored Conduit (X=-3705..-3672, Z=3314, Y=90):
    #        West end terminates solidly into portal pier capital (-3706, 90, 3314) + portal cross-over conduit;
    #        East end plunges directly into solid rockfall boulder (-3671, 90, 3314)!
    assert wb.route_bunker_cable((-3705, 90, Z_IN_N), (-3672, 90, Z_IN_N), mount="wall_north") == 34

    #     3) Unbroken 34 m South Tunnel Wall Return Conduit (X=-3705..-3672, Z=3323, Y=90):
    #        West end terminates solidly into portal pier capital (-3706, 90, 3323) + portal cross-over conduit;
    #        East end plunges directly into solid rockfall boulder (-3671, 90, 3323)!
    assert wb.route_bunker_cable((-3705, 90, Z_IN_S), (-3672, 90, Z_IN_S), mount="wall_south") == 34

    #     4) Continuous Overhead Ceiling Cable Trays along Z=3319, Y=93 (5-block spans anchored at BOTH ends into
    #        solid concrete cross-ribs X=-3704, -3698, -3692, -3686, -3680, -3674, feeding all crown deng_1 lamps!)
    #        Plus concealed connection from portal headwall conduit (-3705, 94, 3319) through (-3705, 93, 3319)!
    for rx0, rx1 in ((-3703, -3699), (-3697, -3693), (-3691, -3687), (-3685, -3681), (-3679, -3675)):
        placed = wb.route_bunker_cable((rx0, 93, 3319), (rx1, 93, 3319), mount="ceiling")
        assert placed == 5, f"Expected 5 ceiling cable blocks in bay {rx0}..{rx1}, got {placed}"

    #     5) South Niche & North Niche 2 interior ceiling feeders:
    #        BOTH route cleanly from main wall trunk through solid quartz_pillar wall sleeve right past the
    #        niche deng_1 lamp and terminate into a solid quartz_pillar back-wall junction box (ZERO dangling ends!)
    assert wb.route_bunker_cable((-3688, 90, 3325), (-3688, 90, 3327), mount="ceiling") == 3
    assert wb.route_bunker_cable((-3682, 90, 3310), (-3682, 90, 3312), mount="ceiling") == 3


# =============================================================================
# PHASE 8: DECLARATIVE LAYOUTSOLVER PROPS, NICHES, COLLAPSE BEACONS & CLUTTER
# =============================================================================

def dress_props(wb: StudioWorkbench):
    """Populate all 3 recessed niches, collapse warning zone, and portal approach via LayoutSolver.
    STRICTLY ZERO equipment inside the railway clearance gauge (Z=3315..3322) and ZERO silent drops!"""
    with wb.create_solver() as solver:
        # Hard reservations: full unobstructed railway track envelope from X=-3726 straight to X=-3675!
        for x in range(-3726, -3674):
            zn, zs = track_rail_zs(x)
            solver.reserve_corridor(x, x, Y_FEET, zn - 1, zs + 1, height=5, label="active_rail_gauge")
        # Reserve exterior west entrance path around (-3724, 87, 3319) -> portal
        solver.reserve_corridor(-3726, -3705, Y_FEET, 3316, 3321, height=4, label="portal_approach_walk")
        # Reserve full walkthrough inspection strips inside tunnel & niche entry thresholds!
        solver.reserve_corridor(-3705, -3676, Y_FEET, 3316, 3321, height=5, label="tunnel_rail_gauge")
        solver.reserve_corridor(-3697, -3693, Y_FEET, 3312, 3314, height=3, label="niche1_entry")
        solver.reserve_corridor(-3691, -3687, Y_FEET, 3323, 3325, height=3, label="niche_south_entry")
        solver.reserve_corridor(-3685, -3681, Y_FEET, 3312, 3314, height=3, label="niche2_entry")

        dropped: list[str] = []

        def must_place(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                dropped.append(
                    f"{pid}@{pos} (front={front}, role={role}): {solver.rejected[-1] if solver.rejected else 'none'}"
                )
            return item

        # === A. NORTH NICHE 1 (X=-3698..-3692, Z=3310..3312): BACKUP DIESEL GENERATOR & ELECTRICAL BAY ===
        # Back wall is Z=3309 (with dedicated steel exhaust pipe & flue behind generator!) -> fronts face SOUTH!
        must_place("sfz_fadianji", (-3696, Y_FEET, 3310), "south", "Резервный дизель-генератор тоннеля", "Генераторная ниша", require_front_clear=False)
        must_place("dian_xiang_6", (-3693, Y_FEET, 3310), "south", "Силовой распределительный шкаф тоннеля", "Генераторная ниша", require_front_clear=False)
        must_place("sfz_youtong", (-3698, Y_FEET, 3310), "south", "Бочка с дизельным топливом", "Генераторная ниша", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-3698, Y_FEET, 3311), "east", "Канистра солярки для генератора", "Генераторная ниша", require_front_clear=False)
        must_place("sfz_dianping", (-3695, Y_FEET, 3310), "south", "Стартерный аккумулятор", "Генераторная ниша", require_front_clear=False)
        must_place("sfz_laji_5", (-3692, Y_FEET, 3311), "west", "Ветошь и упаковка ГСМ у щитка", "Генераторная ниша", require_front_clear=False)
        must_place("sfz_laji_3", (-3696, Y_FEET, 3311), "south", "Мелкий технический сор у генератора", "Генераторная ниша", require_front_clear=False)

        # === B. SOUTH NICHE (X=-3692..-3685, Z=3325..3327): TRACKMAN'S MAINTENANCE & TOOL ALCOVE ===
        # Authentic Soviet green-steel mechanic workbench gong_zuo_tai_1 (ZERO sci-fi screens!) + 100% clear fronts!
        must_place("tie_gui_1", (-3692, Y_FEET, 3327), "north", "Металлический шкаф путевого обходчика", "Ремонтная ниша")
        must_place("gong_zuo_tai_1", (-3690, Y_FEET, 3327), "north", "Советский слесарный верстак путейца", "Ремонтная ниша")
        must_place("sfz_gongjuxiang", (-3688, Y_FEET, 3327), "north", "Ящик путевого инструмента у верстака", "Ремонтная ниша", require_front_clear=False)
        must_place("sfz_cangkuxiangzi", (-3686, Y_FEET, 3327), "north", "Ящик с путевым инвентарём", "Ремонтная ниша")
        # Workshop debris & timber offcuts (strictly outside locker & crate door swings!)
        must_place("sfz_dishangsanluodemuban", (-3689, Y_FEET, 3326), "north", "Щепки и обломки шпал у верстака", "Ремонтная ниша", require_front_clear=False)
        must_place("sfz_laji_4", (-3691, Y_FEET, 3326), "north", "Промасленная ветошь и обёртки", "Ремонтная ниша", require_front_clear=False)

        # === C. NORTH NICHE 2 (X=-3686..-3680, Z=3310..3312): STALKER FIELD SHELTER & REFUGE ALCOVE ===
        # Weathered wooden camp table sfz_zhuozi_2 holding field medkit & Soviet radio ON TOP, chair facing table!
        must_place("sfz_cangkuxiangzi", (-3685, Y_FEET, 3310), "south", "Сталкерский схрон в нише", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_lvsebeibao", (-3686, Y_FEET, 3311), "east", "Брошенный рюкзак сталкера у ящика", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_zhuozi_2", (-3682, Y_FEET, 3310), "south", "Полевой деревянный стол стоянки", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_yiliaoxiangzi", (-3683, Y_FEET + 1, 3310), "south", "Полевая аптечка на столе", "Сталкерский схрон", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_laoshishouyinji", (-3682, Y_FEET + 1, 3310), "south", "Советский радиоприёмник на столе", "Сталкерский схрон", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_dengzi", (-3682, Y_FEET, 3311), "north", "Стул наблюдателя лицом к столу", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_baoxiangui", (-3680, Y_FEET, 3310), "south", "Тоннельный сейф аварийного запаса", "Сталкерский схрон")
        # Stalker camp traces (bottles, notes, ration wrappers — NO campfire in enclosed tunnel!)
        must_place("sfz_shuipinglaji", (-3684, Y_FEET, 3311), "south", "Пустая бутылка у стола", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_wenjian_33", (-3681, Y_FEET, 3311), "south", "Старые схемы путей и записки", "Сталкерский схрон", require_front_clear=False)
        must_place("sfz_laji", (-3685, Y_FEET, 3311), "south", "Упаковки пайков у ящика", "Сталкерский схрон", require_front_clear=False)

        # === D. DRAMATIC WARNING BEACONS & RUBBLE FAN IN FRONT OF SEALED COLLAPSE (X=-3676..-3675) ===
        # Two glowing red/amber industrial warning beacons mounted cleanly on solid Y=87 wall-flush pedestals!
        # (ZERO American STOP road signs!)
        must_place("sfz_jingdeng", (-3676, 88, 3314), "west", "Аварийный проблесковый маяк (север)", "Обвал тоннеля", require_front_clear=False)
        must_place("sfz_jingdeng", (-3676, 88, 3323), "west", "Аварийный проблесковый маяк (юг)", "Обвал тоннеля", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-3675, Y_FEET, 3315), "west", "Обломки бетона у завала", "Обвал тоннеля", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-3675, Y_FEET, 3322), "west", "Осыпь породы на южной обочине", "Обвал тоннеля", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-3675, Y_FEET, 3318), "west", "Щепки разбитого вагона на путях", "Обвал тоннеля", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_laji_4", (-3676, Y_FEET, 3315), "west", "Мусор и пыль обрушения", "Обвал тоннеля", require_front_clear=False)

        # === E. EXTERIOR PORTAL SIGNAL LIGHT & CUTTING DETAILS (OFF RAIL GAUGE, ZERO AMERICAN STOP SIGNS!) ===
        must_place("sfz_jingdeng", (-3710, 91, 3324), "west", "Сигнальный огонь входного светофора", "Входной портал", require_front_clear=False)
        must_place("sfz_shuiniguan", (-3713, Y_FEET, 3325), "north", "Дренажная труба у южной подпорной стенки", "Входной портал", require_front_clear=False)
        must_place("sfz_laji_5", (-3708, Y_FEET, 3314), "south", "Занесённый сор у северного кювета портала", "Входной портал", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 9: HARD ENGINEERING & AUDIT INVARIANT ASSERTIONS
# =============================================================================

def assert_engineering_invariants(wb: StudioWorkbench):
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS

    # 1. Assert ZERO quartz_block, ZERO cobweb, ZERO oak_log, ZERO double-layered grass, AND ZERO floating framed grass!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            grass_all_ys = []
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                n = wb.name(p)
                assert n != "minecraft:quartz_block", f"Forbidden quartz_block survived at {p}"
                assert n != "minecraft:cobweb", f"Forbidden cobweb survived at {p}"
                assert n != "minecraft:oak_log", f"Forbidden oak_log survived at {p}"
                if n == "minecraft:grass_block":
                    grass_all_ys.append(y)
                elif n == "framedblocks:framed_collapsible_block":
                    be = wb.bes.get(p) or wb.view.entities.get(p)
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "") if be else ""
                    assert camo != "minecraft:quartz_block", f"Forbidden quartz_block camo at {p}"
                    if camo in ("minecraft:grass_block", "minecraft:podzol", "minecraft:coarse_dirt"):
                        grass_all_ys.append(y)
                        assert wb.name((x, y - 1, z)) not in AIR, f"Floating framed grass over air at {p}"
            assert len(grass_all_ys) <= 1, f"Double-layered grass column at ({x},{z}) Y={grass_all_ys}"

    # 1B. Assert ZERO isolated 6-disconnected spruce_leaves inside ALLOWED_BOUNDS!
    all_leaves: set[tuple[int, int, int]] = set()
    all_woods: set[tuple[int, int, int]] = set()
    for x in range(x0 - 2, x1 + 3):
        for z in range(z0 - 2, z1 + 3):
            for y in range(y0, y1 + 2):
                p = (x, y, z)
                n = wb.name(p) if wb.in_bounds(p) else get(wb.view.block(p), "Name", "")
                if n == "minecraft:spruce_leaves":
                    all_leaves.add(p)
                elif n == "minecraft:spruce_wood":
                    all_woods.add(p)
    vis_l = set(all_woods)
    ql = deque(all_woods)
    while ql:
        cx, cy, cz = ql.popleft()
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (cx + dx, cy + dy, cz + dz)
            if nb in all_leaves and nb not in vis_l:
                vis_l.add(nb)
                ql.append(nb)
    floating_leaves = [p for p in (all_leaves - vis_l) if wb.in_bounds(p)]
    assert not floating_leaves, f"Floating 6-disconnected spruce_leaves survived: {floating_leaves[:10]}"

    # 1C. Assert ZERO 1x1 vertical fall-trap shafts on the surface slope!
    def sky_top_y(tx: int, tz: int) -> int:
        for ty in range(y1, y0 - 1, -1):
            tn = wb.name((tx, ty, tz))
            if tn not in PASS_NON_TERRAIN and not tn.startswith("zcraft_decorations:"):
                return ty
        return y0

    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            my = sky_top_y(x, z)
            nb_ys = [sky_top_y(x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))]
            assert min(nb_ys) - my < 3, f"1x1 vertical fall-trap pit detected at ({x}, {my}, {z}) surrounded by {nb_ys}!"

    # 2. Assert ZERO cross-track fence & continuous unobstructed railway clearance envelope (X=-3726..-3676)!
    for x in range(-3726, -3675):
        zn, zs = track_rail_zs(x)
        for z in range(zn, zs + 1):
            assert wb.name((x, Y_BED, z)) not in AIR, f"Hole in railway ballast at {(x, Y_BED, z)}"
            for y in range(Y_FEET, 91):
                blk = wb.name((x, y, z))
                if y == Y_FEET and blk == "minecraft:rail":
                    continue
                assert blk in AIR, f"RAILWAY ENVELOPE OBSTRUCTION at {(x, y, z)}: {blk}"
        for z in range(3313, 3328):
            for y in range(Y_FEET, 92):
                assert wb.name((x, y, z)) != "minecraft:iron_bars", f"Legacy fence/iron_bars in open rail corridor at {(x, y, z)}"

    # 3. Assert 100% HERMETIC LIGHT-TIGHT SEAL at cordon_boundary (X=-3668):
    start = (-3680, 88, 3318)
    visited = {start}
    q = deque([start])
    while q:
        cx, cy, cz = q.popleft()
        assert cx < -3667, f"HERMETIC SEAL BREACH! Open path from tunnel reached {(cx, cy, cz)} past cordon_boundary!"
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nx, ny, nz = cx + dx, cy + dy, cz + dz
            if (nx, ny, nz) in visited:
                continue
            if not (-3686 <= nx <= -3662 and 85 <= ny <= 95 and 3300 <= nz <= 3334):
                continue
            nn = wb.name((nx, ny, nz))
            if nn in AIR or nn in ("minecraft:rail", "raidpack:bunker_cable", "minecraft:iron_bars") or nn.startswith("zcraft_decorations:"):
                visited.add((nx, ny, nz))
                q.append((nx, ny, nz))

    # 4. Assert 100% CONNECTED ZERO-DEAD-END raidpack:bunker_cable ELECTRICAL CIRCUIT!
    cables: dict[tuple[int, int, int], tuple[str, str]] = {}
    conduits: set[tuple[int, int, int]] = set()
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                blk = wb.current(p)
                nm = get(blk, "Name", "")
                if nm == "raidpack:bunker_cable":
                    pr = get(blk, "Properties", {}) or {}
                    ax = str(pr.get("axis", ("", "x"))[1] if isinstance(pr.get("axis"), tuple) else pr.get("axis", "x"))
                    mt = str(pr.get("mount", ("", "ceiling"))[1] if isinstance(pr.get("mount"), tuple) else pr.get("mount", "ceiling"))
                    cables[p] = (ax, mt)
                elif nm == "minecraft:quartz_pillar":
                    conduits.add(p)

    # 4a. Every cable block's BOTH axis-endpoints must connect to another cable, solid backing/conduit, deng_1, or dian_xiang_6!
    axis_vec = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}
    for cp, (ax, _mt) in cables.items():
        vx, vy, vz = axis_vec[ax]
        for sgn in (-1, 1):
            nb = (cp[0] + vx * sgn, cp[1] + vy * sgn, cp[2] + vz * sgn)
            nb_name = wb.name(nb)
            is_valid_term = (
                nb in cables
                or nb in conduits
                or nb_name not in PASS_NON_TERRAIN
                or nb_name in ("zcraft_decorations:deng_1", "zcraft_decorations:dian_xiang_6", "zcraft_decorations:collision_proxy")
            )
            assert is_valid_term, f"DANGLING CABLE DEAD END at {cp} (axis={ax}) pointing into {nb}={nb_name}!"

    # 4b. Full electrical graph BFS from dian_xiang_6 riser (-3693, 89, 3310) through cables, quartz_pillar conduits,
    #     and tunnel concrete cross-rib pass-throughs (RIB_XS, 93, 3319) + portal headwall crown!
    pass_nodes = set(cables.keys()) | conduits | {(rx, 93, 3319) for rx in RIB_XS} | {(X_PORTAL_FACE, 93, 3319)}
    c_start = (-3693, 89, 3310)
    assert c_start in cables
    c_vis = {c_start}
    cq = deque([c_start])
    while cq:
        u = cq.popleft()
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            v = (u[0] + dx, u[1] + dy, u[2] + dz)
            if v in pass_nodes and v not in c_vis:
                c_vis.add(v)
                cq.append(v)
    unreached = sorted(set(cables.keys()) - c_vis)
    assert not unreached, f"DISCONNECTED bunker_cable blocks ({len(unreached)}) unreachable from dian_xiang_6: {unreached[:10]}"

    # 5. Assert all critical lights & authentic Soviet props landed (ZERO sci-fi bench, ZERO American STOP signs)!
    prop_counts = {}
    for entry in wb.prop_log:
        prop_counts[entry["id"]] = prop_counts.get(entry["id"], 0) + 1
    assert prop_counts.get("sfz_lantugongjutai", 0) == 0, "Forbidden sci-fi neon bench sfz_lantugongjutai present!"
    assert prop_counts.get("sfz_biaozhi", 0) == 0, "Forbidden American STOP sign sfz_biaozhi present!"
    assert prop_counts.get("deng_1", 0) == 9, f"Expected 9 deng_1 lamps, got {prop_counts.get('deng_1', 0)}"
    assert prop_counts.get("sfz_jingdeng", 0) == 3, f"Expected 3 sfz_jingdeng beacons, got {prop_counts.get('sfz_jingdeng', 0)}"
    for req_id in ("sfz_fadianji", "dian_xiang_6", "tie_gui_1", "gong_zuo_tai_1", "sfz_zhuozi_2", "sfz_lvsebeibao", "sfz_yiliaoxiangzi", "sfz_laoshishouyinji"):
        assert prop_counts.get(req_id, 0) >= 1, f"Missing critical prop: {req_id}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_safe_area(wb)
    purge_legacy_clutter(wb)
    build_railway_trackbed(wb)
    build_tunnel_bore_and_niches(wb)
    build_monumental_portal_and_wingwalls(wb)
    build_collapse_and_hermetic_seal(wb)
    sculpt_hillside_and_cutting_slopes(wb)
    build_lighting_and_cables(wb)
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

    paths, changes = stage_plan(wb, reg_dir)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )

    # Copy neighboring region files if any +80 m context falls outside staged regions
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-8, -7):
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
            prop_by_id: dict[str, int] = {}
            for p in wb.prop_log:
                prop_by_id[p["id"]] = prop_by_id.get(p["id"], 0) + 1
            summary = {
                "preview_world": str(args.preview_dir),
                "allowed_bounds": list(ALLOWED_BOUNDS),
                "cells_changed": len(wb.edits),
                "block_entities": len(wb.bes),
                "features": dict(wb.features),
                "props_placed": len(wb.prop_log),
                "props_by_id": dict(sorted(prop_by_id.items())),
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
        backup_prefix="projecty-cordon-07c-east-rail-portal-",
        description="Wave 2 07C: East Rail Portal, Vaulted Tunnel Bore, Recessed Safety Niches, Sculpted Hillside & Hermetic Collapse Seal",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
