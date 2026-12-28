"""Wave 2 Builder 09C: East Portal Outpost (S26) & Underground Highway KPP Tunnel (S32) in Cordon.

Ownership bounds (STRICT, disjoint): X=-3812..-3716, Y=68..96, Z=3648..3704

Benchmarked against Svalka East Tunnel (`rebuild_svalka_east_tunnel.py`), Svalka South KPP
(`rebuild_svalka_south_kpp.py`), and East Rail Portal (`rebuild_cordon_east_rail_portal.py`):
  1. Unobstructed NW Highway Approach (`X=-3812..-3767`, `Y=76` roadbed, `Y=77` feet):
     - Curves smoothly from the real NW gravel road (`X=-3806, Z=3651`) straight into the full
       9 m wide tunnel portal (`X=-3766, Z=3671..3679`) with a >=7.5-9 m wide unobstructed
       carriageway (ZERO roadblock tents, generators, concrete blockers, or burn barrels in the lane!).
     - Exterior checkpoint support facilities sit strictly OFF the carriageway on the flat North
       shoulder (`Z=3656..3665`): brick-and-concrete sheltered generator & switchgear bay
       (`sfz_fadianji`, `dian_xiang_5`, fuel drum, jerrycan) and concrete/sandbag overwatch nook
       overlooking the incoming NW approach.
  2. Monumental Full-Width 9 m Soviet Concrete Tunnel Portal (`X=-3767..-3765`, `Z=3669..3681`):
     - Heavy poured-concrete headwall & projecting FramedBlocks 5-segment elliptical arch collar
       (`Y=76..85`), central clearance/date frieze tablet, yellow-black clearance hazard jambs
       (`emerald_ore`), wide-open retracted riveted steel tunnel gates leaving a 7 m open drive-in,
       splayed monolithic concrete retaining wingwalls sloping seamlessly into the real hillside,
       exterior floodlights (`deng_1`) + continuous `raidpack:bunker_cable`, and a strict single-layer
       Laplace FramedBlocks grass hillside blend (ZERO floating slopes, ZERO double-stacked grass,
       ZERO freestanding cheese-slice wedges!).
  3. Atmospheric 40 m Underground Highway Tunnel & Rebuilt Underground KPP Booth S32 (`X=-3765..-3729`):
     - Smooth 14 m diagonal FramedBlocks entrance curve (`X=-3765..-3753`, zero sawtooth walls!)
       transitioning into a straight 25 m subterranean Soviet Highway KPP hall (`X=-3752..-3728`,
       `Z=3674..3682`, 9 m wide x 6 m tall arched concrete barrel vault with monolithic cross-ribs,
       2-lane worn asphalt road, maintenance sidewalks, flush storm drains, spaced `deng_1` lamps &
       continuous zero-stub `raidpack:bunker_cable` conduits).
     - Rebuilt Underground KPP Booth S32 (`X=-3747..-3739`, interior `X=-3746..-3740, Z=3684..3687`,
       100% inside `cordon_boundary`): Soviet green-plaster dispatch post built into the south tunnel
       wall with wide recessed armored viewing window (`gray_stained_glass_pane`) overlooking the
       highway lane, proper open steel door (`minecraft:iron_door` hinged to solid jamb), duty desk
       with warm task lamp (`sfz_taidengai`) & logbooks, field radio, rifle rack, lockers, electrical
       cabinet (`dian_xiang_6`), coffered concrete ceiling (`deng_1`), floor clutter, counterweight
       steel boom barrier («Шлагбаум») outside S32, and military supply crates staged strictly along
       the north curb leaving a wide >=6 m walkway!
  4. Dramatic 100% Light-Tight Sealed Blast Bulkhead & Vault Collapse Behind S32 (`X=-3728..-3716`):
     - Massive buckled twin Soviet riveted steel hermetic blast doors pinned by collapsed concrete
       vault boulders & anchored twisted rebar (`iron_bars`), illuminated by twin industrial red
       warning beacons (`sfz_jingdeng`), backed by a 100% hermetic solid rock & concrete plug
       (`X=-3724..-3716`) closing BOTH the straight bore and the legacy Stalwar diagonal void.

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
ALLOWED_BOUNDS = (-3812, -3716, 68, 96, 3648, 3704)
VERIFY_BBOX = (-3810, -3718, 74, 90, 3648, 3696)

# Real outside NW road entrances -> exterior outpost -> portal -> tunnel -> inside S32 -> front of blast gate!
VERIFY_SPEC = {
    "entrances": [
        [-3805, 77, 3651],  # Real outside NW gravel highway centerline
        [-3790, 77, 3662],  # Real outside mid-curve NW road approach
    ],
    "targets": [
        [-3774, 77, 3671],  # Clear open checkpoint highway apron before portal
        [-3772, 77, 3663],  # Exterior north generator & switchgear bay
        [-3780, 77, 3658],  # Exterior north overwatch guard nook
        [-3766, 77, 3675],  # Monumental 9 m tunnel portal mouth
        [-3756, 77, 3677],  # Inside smooth diagonal arched tunnel bore
        [-3743, 77, 3678],  # Underground KPP checkpoint lane in front of S32 window
        [-3743, 77, 3685],  # INSIDE rebuilt Underground KPP Booth S32!
        [-3731, 77, 3678],  # Front of buckled Soviet hermetic blast bulkhead
    ],
}

# Vertical structural levels
Y_SUBBASE = 75
Y_BED = 76
Y_FEET = 77
Y_CROWN_AIR = 82
Y_ROOF_SLAB = 83

# Portal & Tunnel X milestones
X_PORTAL_COLLAR = -3767
X_PORTAL_FACE = -3766
X_PORTAL_INNER = -3765
X_CURVE_END = -3753
X_S32_W = -3747
X_S32_E = -3739
X_TUNNEL_END = -3729
X_BULKHEAD_FRONT = -3728
X_SEAL_BACK = -3716

# Straight KPP Hall Z geometry (X=-3753..-3729)
Z_HALL_WALL_N = 3673
Z_HALL_IN_N = 3674
Z_HALL_CENTER = 3678
Z_HALL_IN_S = 3682
Z_HALL_WALL_S = 3683

# Underground KPP Booth S32 geometry (built into South wall Z=3683, interior X=-3746..-3740, Z=3684..3687)
Z_S32_FACADE = 3683
Z_S32_IN_N = 3684
Z_S32_IN_S = 3687
Z_S32_BACK = 3688
Y_S32_CEIL = 81

# Structural arch cross-rib X stations
RIB_XS = (-3765, -3759, -3753, -3747, -3739, -3734, -3729)

POST_BLOCK = "framedblocks:framed_post"

LEGACY_PURGE_BLOCKS = frozenset({
    "minecraft:gold_block",
    "minecraft:melon",
    "minecraft:sponge",
    "minecraft:yellow_terracotta",
    "minecraft:light_gray_wool",
    "minecraft:brown_wool",
    "minecraft:quartz_stairs",
    "minecraft:quartz_block",
    "minecraft:quartz_slab",
    "minecraft:glass",
    "minecraft:cobweb",
    "minecraft:oak_log",
    "minecraft:nether_bricks",
    "framedblocks:framed_slope",
    "framedblocks:framed_sloped_stairs",
    "framedblocks:framed_corner_slope",
    "framedblocks:framed_inner_corner_slope",
})

BANNED_OUTPUT_BLOCKS = frozenset({
    "minecraft:gold_block",
    "minecraft:melon",
    "minecraft:sponge",
    "minecraft:emerald_block",
    "minecraft:diamond_block",
    "minecraft:lapis_block",
    "minecraft:pumpkin",
    "minecraft:quartz_block",
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:cobweb",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:oak_fence",
    "minecraft:oak_door",
    "minecraft:red_bed",
    "minecraft:crafting_table",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:redstone_lamp",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
})

PASS_NON_TERRAIN = frozenset({
    "minecraft:air", "minecraft:cave_air", "minecraft:void_air",
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:vine",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:oak_log", "minecraft:jungle_log",
    "minecraft:iron_bars", "minecraft:cobweb", "minecraft:cobblestone_wall",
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


def put_glass_pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str = "x"):
    is_x = (axis == "x")
    wb.set_block(
        x, y, z, "glass_pane",
        north=str(not is_x).lower(),
        south=str(not is_x).lower(),
        east=str(is_x).lower(),
        west=str(is_x).lower(),
        waterlogged="false",
    )


def _smooth_noise(x: float, z: float, scale: float = 0.19, seed: int = 53) -> float:
    return (
        math.sin(x * scale + seed * 1.1) * math.cos(z * scale * 0.9 - seed * 0.6)
        + 0.45 * math.sin((x - z) * scale * 0.55 + seed)
    ) / 1.45


def road_center_z(x: float) -> float:
    """Continuous highway centerline from NW gravel road (-3806, 3651.5) into 9 m portal (-3766, 3675.0)."""
    if x <= -3806.0:
        return 3651.5
    if x >= X_PORTAL_FACE:
        return 3675.0
    t = (x - (-3806.0)) / float(X_PORTAL_FACE - (-3806.0))
    return 3651.5 + 23.5 * t + 2.4 * t * (1.0 - t)


def tunnel_center_z(x: float) -> float:
    """Continuous tunnel centerline: curves smoothly from Z=3675.0 at portal (-3766) to Z=3678.0 at X=-3753,
    then runs straight east along Z=3678.0 through the underground KPP hall to the sealed bulkhead."""
    if x <= X_PORTAL_FACE:
        return 3675.0
    if x >= X_CURVE_END:
        return float(Z_HALL_CENTER)
    t = (x - float(X_PORTAL_FACE)) / float(X_CURVE_END - X_PORTAL_FACE)
    return 3675.0 + 3.0 * t


def north_wingwall_z(x: int) -> int:
    """Splayed North concrete retaining wingwall Z coordinate for X=-3772..-3767."""
    # (-3767 -> 3669) splays NW cleanly to (-3772 -> 3666)
    mapping = {-3767: 3669, -3768: 3669, -3769: 3668, -3770: 3667, -3771: 3666, -3772: 3666}
    return mapping[x]


def north_wingwall_h(x: float) -> float:
    """Top elevation of North concrete retaining wingwall sloping smoothly from X=-3766.5 (84.0) to X=-3772.5 (77.6)."""
    t = (-3766.5 - x) / 6.0
    return 84.0 - 6.4 * max(0.0, min(1.0, t))


def south_wingwall_z(x: int) -> int:
    """Splayed South concrete retaining wingwall Z coordinate for X=-3774..-3767 following real south cliff contour."""
    mapping = {
        -3767: 3680,
        -3768: 3679,
        -3769: 3679,
        -3770: 3678,
        -3771: 3678,
        -3772: 3677,
        -3773: 3677,
        -3774: 3676,
    }
    return mapping[x]


def south_wingwall_h(x: float) -> float:
    """Top elevation of South concrete retaining wingwall sloping smoothly from X=-3766.5 (84.0) to X=-3774.5 (77.4)."""
    t = (-3766.5 - x) / 8.0
    return 84.0 - 6.6 * max(0.0, min(1.0, t))


# =============================================================================
# PHASE 1: SAFE OWNERSHIP & LEGACY STALWAR CLUTTER PURGE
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
                # Strictly preserve ALL live hilltop spruce trees & the north edge tree at (-3795, 3646)!
                if on in ("minecraft:spruce_wood", "minecraft:spruce_leaves", "minecraft:spruce_log", "minecraft:jungle_log"):
                    continue
                if on == "minecraft:oak_leaves" and z <= 3650:
                    continue
                wb.allow_protected.add(p)


def purge_legacy_clutter(wb: StudioWorkbench):
    """Remove all legacy Stalwar portal/tunnel/S32 trash blocks while keeping natural trees & outer terrain intact."""
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                # Preserve untouched outer NW corner road slope transitions outside our active portal/tunnel/pad
                if x <= -3796 and z <= 3650:
                    continue
                pos = (x, y, z)
                n = wb.name(pos)
                if n in LEGACY_PURGE_BLOCKS:
                    wb.set_block(x, y, z, "air")
                elif n == "minecraft:cobblestone_wall" and y >= 94:
                    # Leave unrelated distant hilltop feature alone
                    continue
                elif n in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern") and -3796 <= x <= -3765 and 3654 <= z <= 3682 and y >= 77:
                    wb.set_block(x, y, z, "air")


# =============================================================================
# PHASE 2: CONTINUOUS UNOBSTRUCTED NW HIGHWAY APPROACH (X=-3806..-3767)
# =============================================================================

def build_unobstructed_nw_road(wb: StudioWorkbench):
    """Ensure a continuous >=8 m wide unobstructed highway curving smoothly from the real NW gravel road
    into the full 9 m wide tunnel portal mouth (Z=3671..3679), ZERO obstacles in the carriageway."""
    for x in range(-3806, X_PORTAL_FACE):
        cz = road_center_z(float(x))
        # Half-width widens gently from 4.3 m on NW approach to 4.6 m at portal apron
        hw = 4.3 if x < -3780 else 4.6
        z_min = max(3648, int(math.floor(cz - hw)))
        z_max = min(3682, int(math.ceil(cz + hw)))

        # Respect the splayed retaining wingwalls once inside X=-3774..-3767
        if x >= -3772:
            z_min = max(z_min, north_wingwall_z(x) + 1)
        if x >= -3774:
            z_max = min(z_max, south_wingwall_z(x) - 1)

        for z in range(z_min, z_max + 1):
            # Solid compacted sub-base
            wb.set_block(x, Y_SUBBASE, z, "stone")

            # Clear full vertical vehicle clearance envelope (Y=77..85)
            for y in range(Y_FEET, 86):
                cur = wb.name((x, y, z))
                if cur not in AIR and cur not in ("minecraft:oak_leaves", "minecraft:jungle_log"):
                    wb.set_block(x, y, z, "air")

            # Choose realistic Soviet rural-to-tunnel highway surface at Y=76 (coherent patches, ZERO checkerboard speckle!)
            dist = abs(z + 0.5 - cz)
            nv = _smooth_noise(float(x), float(z), scale=0.34, seed=41)
            is_tire = (1.15 <= dist <= 2.35)
            is_curb = (z == z_min or z == z_max) and x >= -3784

            if x < -3792:
                # Seamless dark compacted gravel matching incoming NW Stalwar road, with subtle dark tire ruts
                if dist <= 3.7:
                    wb.set_block(x, Y_BED, z, "clay" if (is_tire and nv > 0.15) else "gravel")
                else:
                    if wb.name((x, Y_BED, z)) in AIR:
                        wb.set_block(x, Y_BED, z, "gravel")
            elif x < -3784:
                # Cohesive gravel-to-weathered-asphalt transition apron (NO random checkerboard!)
                if is_tire:
                    wb.set_block(x, Y_BED, z, "clay" if nv > -0.25 else "netherrack")
                elif nv > 0.35:
                    wb.set_block(x, Y_BED, z, "stone")
                else:
                    wb.set_block(x, Y_BED, z, "gravel" if x < -3788 else "smooth_stone")
            else:
                # Concrete & weathered Soviet asphalt tunnel approach apron (X=-3784..-3767)
                if is_curb:
                    wb.set_block(x, Y_BED, z, "chiseled_stone_bricks")
                elif is_tire:
                    wb.set_block(x, Y_BED, z, "clay" if nv > -0.30 else "netherrack")
                elif dist <= 0.55 and (x % 4 in (0, 1)) and x >= -3780:
                    # Subtle weathered pale concrete road centerline dashes
                    wb.set_block(x, Y_BED, z, "chiseled_stone_bricks")
                elif nv > 0.58:
                    # Localized coherent cracked-concrete slab wear patches
                    wb.set_block(x, Y_BED, z, "cobblestone")
                else:
                    wb.set_block(x, Y_BED, z, "smooth_stone" if nv > -0.20 else "stone")

    # Recessed storm drainage trench with cast-iron inspection covers right before portal mouth (X=-3768)
    for z in range(3671, 3680):
        wb.set_block(-3768, Y_BED, z, "chiseled_stone_bricks" if z in (3671, 3679) else "clay")
    for gz in (3672, 3675, 3678):
        wb.set_block(-3768, Y_FEET, gz, "iron_trapdoor", facing="west", half="bottom", open="false", powered="false", waterlogged="false")


# =============================================================================
# PHASE 3: EXTERIOR S26 CHECKPOINT SUPPORT PAD (STRICTLY NORTH OF ROAD!)
# =============================================================================

def build_exterior_outpost_pad(wb: StudioWorkbench):
    """Build off-road checkpoint support structures strictly on the flat North shoulder (Z=3656..3665):
      1. Brick-and-concrete sheltered Generator & Switchgear Bay (X=-3774..-3769, Z=3659..3664)
      2. Concrete & sandbag Overwatch Guard Nook (X=-3783..-3777, Z=3656..3661)
      3. Paved maintenance forecourt connecting them cleanly to the North roadside curb.
    ZERO encroachment into the curved vehicle carriageway!
    """
    # 3A. Grade flat North support yard (X=-3784..-3769, Z=3655..3666) cleanly at Y=76
    for x in range(-3784, -3768):
        cz = road_center_z(float(x))
        z_road_n = int(math.floor(cz - 4.4))
        for z in range(3655, min(3667, z_road_n + 1)):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            for y in range(Y_FEET, 84):
                if wb.name((x, y, z)) not in AIR:
                    wb.set_block(x, y, z, "air")
            h = det_hash(x, Y_BED, z, salt=63)
            in_gen = (-3774 <= x <= -3769 and 3659 <= z <= 3664)
            in_nook = (-3783 <= x <= -3777 and 3656 <= z <= 3661)
            in_apron = (-3782 <= x <= -3770 and 3661 <= z <= z_road_n)
            if in_gen:
                wb.set_block(x, Y_BED, z, "clay" if (x in (-3772, -3771) and z == 3661) else ("smooth_stone" if h < 0.75 else "stone"))
            elif in_nook:
                wb.set_block(x, Y_BED, z, "smooth_stone" if h < 0.55 else "cobblestone")
            elif in_apron:
                wb.set_block(x, Y_BED, z, "cobblestone" if h < 0.48 else ("gravel" if h < 0.80 else "coarse_dirt"))
            else:
                wb.set_block(x, Y_BED, z, "coarse_dirt" if h < 0.45 else "grass_block")

    # 3B. Sheltered Brick-and-Concrete Generator & Switchgear Bay (X=-3774..-3769, Z=3659..3664)
    #     Solid weathered red-brick & concrete-pilaster East wall (X=-3769, Z=3659..3665) tying into North wingwall!
    #     Solid North back wall (Z=3659, X=-3774..-3769) protecting diesel equipment from weather!
    for z in range(3659, 3666):
        is_pilaster = z in (3659, 3662, 3665)
        for y in (77, 78, 79):
            if y == 77:
                mat = "magenta_wool" if is_pilaster else "andesite"
            elif is_pilaster:
                mat = "gray_wool" if y == 78 else "stone_bricks"
            else:
                mat = "cracked_stone_bricks" if ((z + y) % 4 == 0) else "bricks"
            wb.set_block(-3769, y, z, mat)
        # Solid concrete coping cap on top of East blast wall
        wb.set_block(-3769, 80, z, "stone_bricks")

    for x in range(-3774, -3769):
        is_pilaster = x in (-3774, -3771)
        for y in (77, 78, 79):
            if y == 77:
                mat = "magenta_wool" if is_pilaster else "andesite"
            elif is_pilaster:
                mat = "gray_wool" if y == 78 else "stone_bricks"
            else:
                mat = "cracked_stone_bricks" if ((x + y) % 5 == 0) else "bricks"
            wb.set_block(x, y, 3659, mat)

    # Slender grounded dark steel support posts at open SW corner (-3774, 3664) & mid-west (-3774, 3662)
    for pz in (3662, 3664):
        for y in (77, 78, 79):
            put_post(wb, (-3774, y, pz), "nether_bricks", axis="y")

    # Continuous mono-pitch FramedBlocks corrugated sheet-metal rain canopy over Generator Bay (Y=80, draining North!)
    # Cohesive weathered corrugated gray steel (`cyan_concrete`) with rusted rear drip edge (`cyan_terracotta`) — ZERO checkerboard!
    for x in range(-3774, -3769):
        for dz in range(6):  # dz=0 -> Z=3659 (north), dz=5 -> Z=3664 (south)
            z = 3659 + dz
            d_n = 4 + dz * 2
            d_s = 6 + dz * 2
            mat = "cyan_terracotta" if dz == 0 else "cyan_concrete"
            wb.put_collapsible((x, 80, z), mat, "up", up_ns(d_n, d_s))
    # Subtle steel fascia beam along open South edge (-3773..-3771, 79, 3664) — leaves -3770 open for switchgear cable!
    for x in range(-3773, -3770):
        wb.put_collapsible((x, 79, 3664), "cyan_terracotta", "down", (4, 4, 4, 4))

    # 3C. Concrete Overwatch Guard Nook (X=-3783..-3778, Z=3656..3660, strictly north of NW road!)
    #     Low reinforced-concrete waist-high L-parapet facing West/North-West toward incoming traffic!
    for x, z in ((-3783, 3657), (-3783, 3658), (-3783, 3659), (-3782, 3660), (-3782, 3656), (-3781, 3656), (-3780, 3656)):
        wb.set_block(x, 77, z, "stone_bricks" if (x == -3783 and z == 3657) else "gray_wool")
    # Sloped concrete firing sill cap along the parapet top (Y=78, low 4/16 so guards see over cleanly!)
    for x, z in ((-3783, 3658), (-3783, 3659), (-3782, 3660), (-3781, 3656), (-3780, 3656)):
        wb.put_collapsible((x, 78, z), "chiseled_stone_bricks", "up", (4, 4, 4, 4))
    # Concrete corner pillar at NW corner (-3783, 3656) & grounded steel rear posts (-3779, 3656), (-3783, 3660), (-3779, 3660)
    for y in (77, 78, 79):
        wb.set_block(-3783, y, 3656, "magenta_wool" if y == 77 else "stone_bricks")
    for px, pz in ((-3779, 3656), (-3783, 3660), (-3779, 3660)):
        for y in (77, 78, 79):
            put_post(wb, (px, y, pz), "nether_bricks", axis="y")
    # Cohesive mono-pitch corrugated steel rain hood over Guard Nook (X=-3783..-3779, Z=3656..3660, Y=80, draining North!)
    for x in range(-3783, -3778):
        for dz in range(5):
            z = 3656 + dz
            d_n = 4 + dz * 2
            d_s = 6 + dz * 2
            mat = "cyan_terracotta" if dz == 0 else "cyan_concrete"
            wb.put_collapsible((x, 80, z), mat, "up", up_ns(d_n, d_s))


# =============================================================================
# PHASE 4: MONUMENTAL FULL-WIDTH 9 M SOVIET CONCRETE TUNNEL PORTAL & WINGWALLS
# =============================================================================

def _build_straight_vault_slice(
    wb: StudioWorkbench,
    x: int,
    z_in_n: int,
    z_in_s: int,
    *,
    is_rib: bool,
    wall_mat: str = "stone_bricks",
    rib_mat: str = "andesite",
    include_floor: bool = True,
):
    """Build one orthogonal X-slice of the 9 m wide, 6 m tall 5-segment elliptical concrete barrel vault."""
    z_wall_n = z_in_n - 1
    z_wall_s = z_in_s + 1
    cz = 0.5 * (z_in_n + z_in_s)

    if include_floor:
        for z in range(z_wall_n, z_wall_s + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            if z in (z_wall_n, z_wall_s):
                wb.set_block(x, Y_BED, z, "stone_bricks")
            elif z in (z_in_n, z_in_s):
                # Flanking concrete curb & drainage gutter
                wb.set_block(x, Y_BED, z, "clay" if ((x - X_PORTAL_INNER) % 3 == 0) else "chiseled_stone_bricks")
            elif z in (z_in_n + 1, z_in_s - 1):
                # Maintenance concrete walk shoulder
                wb.set_block(x, Y_BED, z, "smooth_stone")
            else:
                # 2-lane worn Soviet asphalt highway roadbed (coherent wear, ZERO per-block speckle!)
                nv = _smooth_noise(float(x), float(z), scale=0.35, seed=77)
                dist = abs(z - cz)
                if 0.8 <= dist <= 1.3:
                    wb.set_block(x, Y_BED, z, "clay" if nv > -0.35 else "netherrack")
                elif dist < 0.25 and (x % 4 in (0, 1)):
                    wb.set_block(x, Y_BED, z, "chiseled_stone_bricks")
                elif nv > 0.62:
                    wb.set_block(x, Y_BED, z, "cobblestone")
                else:
                    wb.set_block(x, Y_BED, z, "smooth_stone" if nv > -0.25 else "stone")

    # Clear full interior air Y=77..82 across z_in_n..z_in_s
    for z in range(z_in_n, z_in_s + 1):
        for y in range(Y_FEET, Y_ROOF_SLAB):
            wb.set_block(x, y, z, "air")

    # Solid concrete side walls at z_wall_n & z_wall_s (Y=77..83) + solid rock backing behind
    for wz, out_dz in ((z_wall_n, -1), (z_wall_s, 1)):
        for y in range(Y_FEET, Y_ROOF_SLAB + 1):
            if y == Y_FEET:
                mat = "magenta_wool"
            elif is_rib:
                mat = "gray_wool"
            else:
                mat = "smooth_stone" if y == 79 else wall_mat
            wb.set_block(x, y, wz, mat)
        for by in range(Y_BED, Y_ROOF_SLAB + 1):
            if wb.name((x, by, wz + out_dz)) in AIR:
                wb.set_block(x, by, wz + out_dz, "stone")

    # Solid concrete barrel vault roof slab at Y=83 (100% light-tight, backs all lamps & ceiling cables!)
    for z in range(z_wall_n, z_wall_s + 1):
        wb.set_block(x, Y_ROOF_SLAB, z, "stone_bricks")

    # 5-segment elliptical FramedBlocks barrel vault (Y=81..82)
    arch_mat = rib_mat if is_rib else "stone_bricks"

    # Y=81 lower springline haunches (16/16 flush against solid wall & backed directly above by solid Y=82!)
    d_low = 6 if is_rib else 3
    wb.put_collapsible((x, 81, z_in_n), arch_mat, "down", down_ns(16, d_low))
    wb.put_collapsible((x, 81, z_in_s), arch_mat, "down", down_ns(d_low, 16))

    # Y=82 upper arch shoulders (z_in_n & z_in_s SOLID masonry; z_in_n+1 & z_in_s-1 sloped haunches!)
    wb.set_block(x, 82, z_in_n, arch_mat)
    wb.set_block(x, 82, z_in_s, arch_mat)
    if is_rib:
        # Full monolithic cross-rib spanning z_in_n+1..z_in_s-1 at Y=82 (16->8 -> 8 -> 8 -> 8->16 = 0/16 steps!)
        wb.put_collapsible((x, 82, z_in_n + 1), arch_mat, "down", down_ns(16, 8))
        wb.put_collapsible((x, 82, z_in_s - 1), arch_mat, "down", down_ns(8, 16))
        for cz_i in range(z_in_n + 2, z_in_s - 1):
            wb.put_collapsible((x, 82, cz_i), arch_mat, "down", (8, 8, 8, 8))
    else:
        # Smooth ceiling bay leaving central 5 m open flush up to solid Y=83 roof slab (for deng_1 & cables!)
        wb.put_collapsible((x, 82, z_in_n + 1), arch_mat, "down", down_ns(16, 4))
        wb.put_collapsible((x, 82, z_in_s - 1), arch_mat, "down", down_ns(4, 16))


def build_monumental_portal_and_wingwalls(wb: StudioWorkbench):
    """Build monumental 9 m Soviet reinforced-concrete tunnel portal (X=-3767..-3766, Z=3669..3681),
    wide-open steel gates, splayed concrete retaining wingwalls, and hillside tie-in."""
    # 4A. Main Portal Arch Opening at X=-3766 (Z=3671..3679 clear 9 m width!)
    _build_straight_vault_slice(wb, X_PORTAL_FACE, 3671, 3679, is_rib=True, wall_mat="gray_wool", rib_mat="gray_wool")

    # Heavy flanking monolithic concrete portal buttress piers (Z=3669..3670 & Z=3680..3681, X=-3766..-3765)
    for x in (X_PORTAL_FACE, X_PORTAL_INNER):
        for z in (3669, 3670, 3680, 3681):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            wb.set_block(x, Y_BED, z, "magenta_wool")
            for y in range(Y_FEET, 85):
                if y == Y_FEET:
                    mat = "magenta_wool"
                elif z in (3670, 3680) and x == X_PORTAL_FACE and y in (78, 79):
                    # Authentic Soviet yellow-black tunnel clearance hazard stripes on inner jambs!
                    mat = "emerald_ore"
                elif z in (3669, 3681):
                    mat = "stone_bricks" if y < 84 else "chiseled_stone_bricks"
                else:
                    mat = "gray_wool" if y < 84 else "stone_bricks"
                wb.set_block(x, y, z, mat)

    # Upper headwall attic lintel & beveled parapet coping across Z=3669..3681 (X=-3766, Y=83..85)
    for z in range(3669, 3682):
        wb.set_block(X_PORTAL_FACE, 83, z, "gray_wool" if (z % 2 == 0) else "stone_bricks")
        wb.set_block(X_PORTAL_FACE, 84, z, "chiseled_stone_bricks" if 3672 <= z <= 3678 else "stone_bricks")
        wb.put_collapsible((X_PORTAL_FACE, 85, z), "stone_bricks", "up", up_ew(8, 5))

    # 4B. Proud Projecting 3D Portal Arch Collar, Stepped Pilasters & Central Keystone Frieze at X=-3767!
    for z in (3669, 3670, 3680, 3681):
        wb.set_block(X_PORTAL_COLLAR, Y_SUBBASE, z, "stone")
        wb.set_block(X_PORTAL_COLLAR, Y_BED, z, "magenta_wool")
        for y in range(Y_FEET, 84):
            if z in (3669, 3681):
                wb.set_block(X_PORTAL_COLLAR, y, z, "magenta_wool" if y == Y_FEET else "stone_bricks")
            else:
                wb.set_block(X_PORTAL_COLLAR, y, z, "magenta_wool" if y == Y_FEET else "gray_wool")
        wb.put_collapsible((X_PORTAL_COLLAR, 84, z), "chiseled_stone_bricks", "up", up_ew(10, 14))

    # Projecting beveled concrete arch voussoir ring at X=-3767 (Z=3671..3679, Y=81..84)
    # Every face="down" haunch sits directly beneath SOLID masonry at Y+1 (0 floating/uncovered warnings!)
    wb.put_collapsible((X_PORTAL_COLLAR, 81, 3671), "chiseled_stone_bricks", "down", down_ns(16, 4))
    wb.put_collapsible((X_PORTAL_COLLAR, 81, 3679), "chiseled_stone_bricks", "down", down_ns(4, 16))
    wb.set_block(X_PORTAL_COLLAR, 82, 3671, "stone_bricks")
    wb.set_block(X_PORTAL_COLLAR, 82, 3679, "stone_bricks")
    wb.put_collapsible((X_PORTAL_COLLAR, 82, 3672), "chiseled_stone_bricks", "down", down_ns(16, 6))
    wb.put_collapsible((X_PORTAL_COLLAR, 82, 3678), "chiseled_stone_bricks", "down", down_ns(6, 16))
    # Solid lintel & central projecting keystone frieze across Z=3671..3679 at Y=83..85!
    # Leaves Y=82 at Z=3673..3677 open directly under solid Y=83 soffit so 2 exterior deng_1 floodlights mount flush!
    for z in range(3671, 3680):
        is_keystone = 3673 <= z <= 3677
        wb.set_block(X_PORTAL_COLLAR, 83, z, "chiseled_stone_bricks" if is_keystone else "gray_wool")
        if is_keystone:
            wb.set_block(X_PORTAL_COLLAR, 84, z, "chiseled_stone_bricks")
            wb.put_collapsible((X_PORTAL_COLLAR, 85, z), "stone_bricks", "up", up_ew(4, 9))
        else:
            wb.put_collapsible((X_PORTAL_COLLAR, 84, z), "stone_bricks", "up", up_ew(8, 12))

    # 4C. Wide-Open Retracted Heavy Steel Tunnel Gates (pinned cleanly back along Z=3671 & Z=3679 at X=-3766..-3765!)
    #     Leaves a massive 7 m wide open central drive-in (Z=3672..3678) unobstructed!
    for gz, is_north in ((3671, True), (3679, False)):
        # Heavy riveted steel lower leaf & upper security grille tucked flat along the inner sidewalk wall
        wb.set_block(X_PORTAL_FACE, 77, gz, "redstone_ore")
        wb.set_block(X_PORTAL_FACE, 78, gz, "redstone_ore")
        wb.set_block(X_PORTAL_FACE, 79, gz, "emerald_ore")
        put_bars(wb, X_PORTAL_FACE, 80, gz, n=is_north, s=not is_north, e=True, w=False)
        wb.set_block(X_PORTAL_INNER, 77, gz, "nether_bricks")
        wb.set_block(X_PORTAL_INNER, 78, gz, "nether_bricks")
        put_bars(wb, X_PORTAL_INNER, 79, gz, n=is_north, s=not is_north, w=True)
        put_bars(wb, X_PORTAL_INNER, 80, gz, n=is_north, s=not is_north, w=True)

    # 4D. Splayed Monolithic Concrete Retaining Wingwalls (North X=-3772..-3768, South X=-3774..-3768)
    #     Clean sloped monolithic concrete retaining walls with ZERO raw exposed dirt blocks!
    for x in range(-3772, X_PORTAL_COLLAR):
        wz = north_wingwall_z(x)
        h_e = north_wingwall_h(x + 0.5)
        h_w = north_wingwall_h(x - 0.5)
        y_base = max(Y_FEET, int(math.floor(min(h_w, h_e))))
        d_w = max(1, min(16, int(round((h_w - y_base) * 16))))
        d_e = max(1, min(16, int(round((h_e - y_base) * 16))))
        is_buttress = (x in (-3771, -3768))

        wb.set_block(x, Y_SUBBASE, wz, "stone")
        wb.set_block(x, Y_BED, wz, "magenta_wool")
        for y in range(Y_FEET, y_base):
            mat = "magenta_wool" if y == Y_FEET else ("gray_wool" if is_buttress else "stone_bricks")
            wb.set_block(x, y, wz, mat)
        wb.put_collapsible((x, y_base, wz), "chiseled_stone_bricks" if is_buttress else "gray_wool", "up", up_ew(d_w, d_e))
        for cy in range(y_base + 1, 86):
            if wb.name((x, cy, wz)) not in AIR:
                wb.set_block(x, cy, wz, "air")

        # Keep diagonal Z-step corners 100% solid concrete & leak-free!
        if x < X_PORTAL_COLLAR - 1:
            wz_next = north_wingwall_z(x + 1)
            if wz != wz_next:
                for y in range(Y_BED, y_base):
                    wb.set_block(x, y, wz_next, "stone_bricks")
                wb.put_collapsible((x, y_base, wz_next), "gray_wool", "up", up_ew(d_w, d_e))

    for x in range(-3774, X_PORTAL_COLLAR):
        wz = south_wingwall_z(x)
        h_e = south_wingwall_h(x + 0.5)
        h_w = south_wingwall_h(x - 0.5)
        y_base = max(Y_FEET, int(math.floor(min(h_w, h_e))))
        d_w = max(1, min(16, int(round((h_w - y_base) * 16))))
        d_e = max(1, min(16, int(round((h_e - y_base) * 16))))
        is_buttress = (x in (-3773, -3770, -3768))

        wb.set_block(x, Y_SUBBASE, wz, "stone")
        wb.set_block(x, Y_BED, wz, "magenta_wool")
        for y in range(Y_FEET, y_base):
            mat = "magenta_wool" if y == Y_FEET else ("gray_wool" if is_buttress else "stone_bricks")
            wb.set_block(x, y, wz, mat)
        wb.put_collapsible((x, y_base, wz), "chiseled_stone_bricks" if is_buttress else "gray_wool", "up", up_ew(d_w, d_e))
        for cy in range(y_base + 1, 87):
            if wb.name((x, cy, wz)) not in AIR:
                wb.set_block(x, cy, wz, "air")

        if x < X_PORTAL_COLLAR - 1:
            wz_next = south_wingwall_z(x + 1)
            if wz != wz_next:
                for y in range(Y_BED, y_base):
                    wb.set_block(x, y, wz_next, "stone_bricks")
                wb.put_collapsible((x, y_base, wz_next), "gray_wool", "up", up_ew(d_w, d_e))


# =============================================================================
# PHASE 5: 40 M ARCHED TUNNEL BORE & REBUILT UNDERGROUND KPP BOOTH S32
# =============================================================================

def build_tunnel_bore_and_s32_kpp(wb: StudioWorkbench):
    """Build smooth diagonal entry curve (X=-3765..-3753), straight subterranean KPP hall (X=-3752..-3729),
    rebuilt Underground KPP Booth S32 (X=-3747..-3739, Z=3683..3688), and counterweight boom barrier."""
    # First seal any abandoned legacy diagonal Stalwar air pockets OUTSIDE our new tunnel envelope (X=-3765..-3725)
    for x in range(X_PORTAL_INNER, -3724):
        cz = tunnel_center_z(float(x))
        for z in range(3666, 3698):
            if abs(z - cz) > 5.8:
                for y in range(Y_BED, 86):
                    if wb.name((x, y, z)) in AIR:
                        wb.set_block(x, y, z, "stone")

    # 5A. Segment 1 — Smooth Diagonal FramedBlocks Entrance Curve (X=-3765..-3754)
    #     Uses Svalka East Tunnel's exact diagonal FramedBlocks smoothing so ZERO sawtooth walls remain!
    HALF_W = 4.6
    for x in range(X_PORTAL_INNER, X_CURVE_END):
        cz_w = tunnel_center_z(float(x))
        cz_e = tunnel_center_z(float(x + 1))
        zn_w, zn_e = cz_w - HALF_W, cz_e - HALF_W
        zs_w, zs_e = cz_w + HALF_W, cz_e + HALF_W

        in_z0 = math.floor(min(zn_w, zn_e))
        in_z1 = math.floor(max(zs_w, zs_e))
        wz_n = in_z0 - 1
        wz_s = in_z1 + 1
        is_rib = (x in RIB_XS)

        # Floor Y=75..76
        for z in range(wz_n, wz_s + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            if z in (wz_n, wz_s):
                wb.set_block(x, Y_BED, z, "stone_bricks")
            else:
                dist = abs(z + 0.5 - 0.5 * (cz_w + cz_e))
                h = det_hash(x, Y_BED, z, salt=83)
                if dist > HALF_W - 1.0:
                    wb.set_block(x, Y_BED, z, "chiseled_stone_bricks" if h < 0.65 else "clay")
                elif 1.0 <= dist <= 1.8:
                    wb.set_block(x, Y_BED, z, "clay" if h < 0.65 else "netherrack")
                elif dist <= 0.45 and (x % 4 in (0, 1)):
                    wb.set_block(x, Y_BED, z, "chiseled_stone_bricks")
                else:
                    wb.set_block(x, Y_BED, z, "smooth_stone" if h < 0.58 else ("stone" if h < 0.85 else "cobblestone"))

        # Solid concrete lining walls (1 block thick) + stone backing behind
        for wz, out_dz in ((wz_n, -1), (wz_s, 1)):
            for y in range(Y_FEET, Y_ROOF_SLAB + 1):
                wb.set_block(x, y, wz, "magenta_wool" if y == Y_FEET else ("gray_wool" if is_rib else "stone_bricks"))
            for by in range(Y_BED, Y_ROOF_SLAB + 1):
                if wb.name((x, by, wz + out_dz)) in AIR:
                    wb.set_block(x, by, wz + out_dz, "stone")

        # Solid concrete barrel roof slab at Y=83
        for z in range(wz_n, wz_s + 1):
            wb.set_block(x, Y_ROOF_SLAB, z, "stone_bricks")

        # Clear interior air Y=77..82
        for z in range(in_z0, in_z1 + 1):
            for y in range(Y_FEET, Y_ROOF_SLAB):
                wb.set_block(x, y, z, "air")

        # Smooth diagonal wall faces using FramedBlocks (stone_bricks / magenta_wool plinth)
        # Skip X=-3765 where retracted steel tunnel gates sit cleanly on Z=3671 & Z=3679!
        if x > X_PORTAL_INNER:
            # North wall (inside face points +Z -> face="south": (TW, BW, BE, TE) at z = d/16)
            dw_n = max(0, min(16, round((zn_w - in_z0) * 16)))
            de_n = max(0, min(16, round((zn_e - in_z0) * 16)))
            if max(dw_n, de_n) > 0:
                for y in range(Y_FEET, 81):
                    wmat = "magenta_wool" if y == Y_FEET else ("gray_wool" if is_rib else ("smooth_stone" if y == 79 else "stone_bricks"))
                    wb.put_collapsible((x, y, in_z0), wmat, "south", (dw_n, dw_n, de_n, de_n))

            # South wall (inside face points -Z -> face="north": (TE, BE, BW, TW) at z = 1 - d/16)
            dw_s = max(0, min(16, round(((in_z1 + 1) - zs_w) * 16)))
            de_s = max(0, min(16, round(((in_z1 + 1) - zs_e) * 16)))
            if max(dw_s, de_s) > 0:
                for y in range(Y_FEET, 81):
                    wmat = "magenta_wool" if y == Y_FEET else ("gray_wool" if is_rib else ("smooth_stone" if y == 79 else "stone_bricks"))
                    wb.put_collapsible((x, y, in_z1), wmat, "north", (de_s, de_s, dw_s, dw_s))

        # Arched concrete ceiling haunches & monolithic cross-ribs at Y=81..82!
        arch_mat = "andesite" if is_rib else "stone_bricks"
        d_low = 6 if is_rib else 3
        wb.put_collapsible((x, 81, in_z0), arch_mat, "down", down_ns(16, d_low))
        wb.put_collapsible((x, 81, in_z1), arch_mat, "down", down_ns(d_low, 16))
        wb.set_block(x, 82, in_z0, arch_mat)
        wb.set_block(x, 82, in_z1, arch_mat)
        if is_rib:
            wb.put_collapsible((x, 82, in_z0 + 1), arch_mat, "down", down_ns(16, 8))
            wb.put_collapsible((x, 82, in_z1 - 1), arch_mat, "down", down_ns(8, 16))
            for cz_i in range(in_z0 + 2, in_z1 - 1):
                wb.put_collapsible((x, 82, cz_i), arch_mat, "down", (8, 8, 8, 8))
        else:
            wb.put_collapsible((x, 82, in_z0 + 1), arch_mat, "down", down_ns(16, 4))
            wb.put_collapsible((x, 82, in_z1 - 1), arch_mat, "down", down_ns(4, 16))

    # Re-apply retracted steel gate inner leaves at X=-3765 so curve slice didn't erase them
    for gz, is_north in ((3671, True), (3679, False)):
        wb.set_block(X_PORTAL_INNER, 77, gz, "nether_bricks")
        wb.set_block(X_PORTAL_INNER, 78, gz, "nether_bricks")
        put_bars(wb, X_PORTAL_INNER, 79, gz, n=is_north, s=not is_north, w=True)
        put_bars(wb, X_PORTAL_INNER, 80, gz, n=is_north, s=not is_north, w=True)

    # 5B. Segment 2 — Straight Underground Highway KPP Hall (X=-3753..-3729, Z=3674..3682, 9 m clear width!)
    for x in range(X_CURVE_END, X_TUNNEL_END + 1):
        _build_straight_vault_slice(wb, x, Z_HALL_IN_N, Z_HALL_IN_S, is_rib=(x in RIB_XS))

    # Flush cast-iron drainage storm grates along tunnel sidewalks (aligned cleanly with rib bays, clear of curb crates!)
    for mx in (-3751, -3747, -3735):
        wb.set_block(mx, Y_FEET, Z_HALL_IN_N, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
        wb.set_block(mx, Y_FEET, Z_HALL_IN_S, "iron_trapdoor", facing="south", half="bottom", open="false", powered="false", waterlogged="false")

    # 5C. REBUILT UNDERGROUND KPP BOOTH S32 (X=-3747..-3739, interior X=-3746..-3740, Z=3684..3687, Y=77..80!)
    #     100% strictly inside cordon_boundary, built cleanly into South tunnel wall Z=3683!
    # 1) Solid outer concrete & bedrock shell enclosing S32 on West, East, South, Floor & Roof
    for x in range(X_S32_W - 1, X_S32_E + 2):
        for z in range(Z_S32_FACADE, Z_S32_BACK + 3):
            for y in range(Y_SUBBASE, Y_ROOF_SLAB + 2):
                in_room = (X_S32_W < x < X_S32_E) and (Z_S32_IN_N <= z <= Z_S32_IN_S) and (Y_FEET <= y < Y_S32_CEIL)
                if in_room:
                    continue
                if z == Z_S32_FACADE and X_S32_W <= x <= X_S32_E and Y_FEET <= y <= Y_ROOF_SLAB:
                    continue  # built separately as architectural facade
                if z <= Z_S32_BACK and X_S32_W <= x <= X_S32_E and y == Y_BED:
                    continue  # tile floor built separately
                if z > Z_S32_BACK or x < X_S32_W or x > X_S32_E or y > Y_S32_CEIL:
                    if wb.name((x, y, z)) in AIR or (z >= Z_S32_BACK and y <= Y_ROOF_SLAB):
                        wb.set_block(x, y, z, "stone")

    # 2) S32 Interior Floor (Soviet octagonal tiles purpur_block / smooth_stone / purpur_pillar at Y=76)
    #    & Coffered Concrete Ceiling Deck (purple_glazed_terracotta at Y=81, 100% solid for deng_1 lamps!)
    for x in range(X_S32_W + 1, X_S32_E):
        for z in range(Z_S32_IN_N, Z_S32_IN_S + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            h = det_hash(x, Y_BED, z, salt=131)
            wb.set_block(x, Y_BED, z, "purpur_block" if h < 0.64 else ("smooth_stone" if h < 0.88 else "purpur_pillar"))
            for y in range(Y_FEET, Y_S32_CEIL):
                wb.set_block(x, y, z, "air")
            wb.set_block(x, Y_S32_CEIL, z, "purple_glazed_terracotta")
            wb.set_block(x, Y_S32_CEIL + 1, z, "stone_bricks")
            wb.set_block(x, Y_S32_CEIL + 2, z, "stone")

    # 3) S32 Interior Painted Walls (Soviet bunker-green plaster lower Y=77..78, weathered white plaster upper Y=79..80!)
    #    Back South wall Z=3688, West wall X=-3747, East wall X=-3739
    for x in range(X_S32_W, X_S32_E + 1):
        for y in range(Y_FEET, Y_S32_CEIL + 1):
            if y == Y_FEET:
                mat = "lime_wool"
            elif y == 78:
                mat = "green_wool"
            elif y in (79, 80):
                mat = "white_concrete"
            else:
                mat = "stone_bricks"
            wb.set_block(x, y, Z_S32_BACK, mat)

    for z in range(Z_S32_IN_N, Z_S32_BACK):
        for sx in (X_S32_W, X_S32_E):
            for y in range(Y_FEET, Y_S32_CEIL + 1):
                if y == Y_FEET:
                    mat = "lime_wool"
                elif y == 78:
                    mat = "green_wool"
                elif y in (79, 80):
                    mat = "white_concrete"
                else:
                    mat = "stone_bricks"
                wb.set_block(sx, y, z, mat)

    # Embedded Soviet technical wall details inside S32:
    #   - Built-in radio/instrument console flush in West wall (-3747, 78, 3685)
    wb.set_block(X_S32_W, 78, 3685, "orange_glazed_terracotta", facing="east")
    #   - High ventilation exhaust grilles (dropper) in South back wall at Y=80
    wb.set_block(-3745, 80, Z_S32_BACK, "dropper", facing="north", triggered="false")
    wb.set_block(-3742, 80, Z_S32_BACK, "dropper", facing="north", triggered="false")
    #   - Conduit pass-through sleeve (quartz_pillar) linking South tunnel bus directly into S32 ceiling at (-3741, 80, Z_S32_FACADE)!

    # 4) S32 Highway-Facing Glazed Concrete Dispatch Facade (Z=3683, X=-3747..-3739, Y=77..81)
    #    - Concrete corner pilasters at X=-3747 & X=-3739
    #    - Wide recessed armored observation window X=-3746..-3742 (Y=78..79, solid concrete sill Y=77, mullion at X=-3744)
    #    - Solid concrete jamb at X=-3741 (with yellow-black hazard stripe Y=77..78!)
    #    - Proper OPEN heavy steel bunker door (`minecraft:iron_door`) at X=-3740, Y=77..78 hinged to solid East jamb X=-3739!
    #    - Continuous SOLID concrete header at Y=80 across entire facade so main tunnel South bunker_cable mounts 100% flush!
    for x in range(X_S32_W, X_S32_E + 1):
        wb.set_block(x, Y_BED, Z_S32_FACADE, "chiseled_stone_bricks" if x == -3740 else "stone_bricks")
        wb.set_block(x, 80, Z_S32_FACADE, "gray_wool")  # SOLID cable backing header!
        wb.set_block(x, 81, Z_S32_FACADE, "stone_bricks")

    # Framing piers X=-3747, X=-3741, X=-3739 (clean concrete interior & exterior jambs!)
    for px in (X_S32_W, -3741, X_S32_E):
        for y in (77, 78, 79):
            mat = "magenta_wool" if y == 77 else "gray_wool"
            wb.set_block(px, y, Z_S32_FACADE, mat)

    # Armored road-observation window X=-3746..-3742 (mullion post at X=-3744)
    for wx in (-3746, -3745, -3744, -3743, -3742):
        wb.set_block(wx, 77, Z_S32_FACADE, "magenta_wool" if wx == -3744 else "stone_bricks")
        if wx == -3744:
            wb.set_block(wx, 78, Z_S32_FACADE, "cyan_terracotta")
            wb.set_block(wx, 79, Z_S32_FACADE, "cyan_terracotta")
        else:
            put_glass_pane(wb, wx, 78, Z_S32_FACADE, axis="x")
            put_glass_pane(wb, wx, 79, Z_S32_FACADE, axis="x")

    # Conduit sleeve through solid Y=80 header directly above S32 electrical panel side
    wb.set_block(-3741, 80, Z_S32_FACADE, "quartz_pillar", axis="z")

    # Proper OPEN heavy steel bunker door (`minecraft:iron_door`) at (-3740, 77..78, 3683), hinged cleanly to East jamb (-3739)!
    wb.set_block(-3740, 77, Z_S32_FACADE, "iron_door", facing="south", half="lower", hinge="left", open="true", powered="false")
    wb.set_block(-3740, 78, Z_S32_FACADE, "iron_door", facing="south", half="upper", hinge="left", open="true", powered="false")
    # Solid steel door lintel at Y=79 above doorway
    wb.set_block(-3740, 79, Z_S32_FACADE, "cyan_terracotta")

    # 5D. Underground Slender Steel Overhead Boom Barrier («Шлагбаум») at X=-3747, Z=3682..3678!
    #     Grounded hazard-striped pivot column anchored solidly from floor (Y=77) right up to concrete arch (Y=81),
    #     with a continuous slender red-and-white framed_post steel crossbar at Y=80 (3.0 FULL m clearance underneath, ZERO gaps!).
    wb.set_block(-3747, 77, 3682, "nether_bricks")
    wb.set_block(-3747, 78, 3682, "emerald_ore")
    wb.set_block(-3747, 79, 3682, "cyan_terracotta")
    wb.set_block(-3747, 80, 3682, "nether_bricks")
    # Slender horizontal alternating red/white steel barrier arm (`framed_post`, axis="z") cleanly attached to Y=80 pivot!
    put_post(wb, (-3747, 80, 3681), "bricks", axis="z")
    put_post(wb, (-3747, 80, 3680), "white_concrete", axis="z")
    put_post(wb, (-3747, 80, 3679), "bricks", axis="z")
    put_post(wb, (-3747, 80, 3678), "white_concrete", axis="z")
    wb.features["boom_barriers"] += 1


# =============================================================================
# PHASE 6: DRAMATIC 100% LIGHT-TIGHT SEALED BLAST BULKHEAD & COLLAPSE (X=-3728..-3716)
# =============================================================================

def build_sealed_blast_bulkhead(wb: StudioWorkbench):
    """Seal the eastern tunnel bore 100% light-tight behind S32 (strictly inside X=-3728..-3716) with:
      - Monumental buckled twin Soviet hermetic riveted steel blast doors + yellow-black hazard frame
      - Massive fallen concrete vault collapse & sloped boulders pinning the blast doors shut
      - Strictly anchored twisted steel rebar (`iron_bars`) + twin hazard beacon pedestals
      - 100% solid rock & concrete hermetic plug closing BOTH our straight bore AND the legacy Stalwar diagonal void!
    """
    # 6A. 100% HERMETIC SOLID ROCK & CONCRETE PLUG (X=-3726..-3716, Y=74..88, Z=3668..3698)
    #     Completely seals the legacy Stalwar diagonal tunnel (which ran to Z=3693 at X=-3716) + our straight hall!
    for x in range(-3726, X_SEAL_BACK + 1):
        for z in range(3668, 3699):
            for y in range(74, 89):
                cur = wb.name((x, y, z))
                if cur in AIR or cur == "minecraft:gravel" or (Z_HALL_WALL_N <= z <= Z_HALL_WALL_S and Y_BED <= y <= Y_ROOF_SLAB):
                    h = det_hash(x, y, z, salt=97)
                    wb.set_block(x, y, z, "cobblestone" if h < 0.22 else "stone")

    # 6B. Massive Buckled Soviet Hermetic Blast Bulkhead Wall (X=-3728..-3727, Z=3673..3683, Y=76..83)
    for x in (-3728, -3727):
        for z in range(Z_HALL_WALL_N, Z_HALL_WALL_S + 1):
            wb.set_block(x, Y_SUBBASE, z, "stone")
            wb.set_block(x, Y_BED, z, "chiseled_stone_bricks" if Z_HALL_IN_N <= z <= Z_HALL_IN_S else "stone_bricks")
            for y in range(Y_FEET, Y_ROOF_SLAB + 1):
                if x == -3727:
                    # Solid backup steel/stone blast core (100% light-tight secondary seal!)
                    if 77 <= y <= 81 and 3675 <= z <= 3681:
                        wb.set_block(x, y, z, "redstone_ore" if ((z + y) % 2 == 0) else "nether_bricks")
                    else:
                        wb.set_block(x, y, z, "stone_bricks")
                else:
                    # Front monumental bulkhead face at X=-3728:
                    #   - Outer jambs Z=3674 & Z=3682 (Y=77..80): iconic yellow-black hazard blast door frame (`emerald_ore`)!
                    #   - Twin riveted hermetic blast doors Z=3675..3681 (Y=77..80): `redstone_ore` / `cyan_terracotta` / central lock rib `nether_bricks` at Z=3678!
                    #   - Heavy steel blast header lintel Y=81 (`cyan_terracotta` / `nether_bricks`)
                    #   - Shattered concrete ceiling collapse pressing down on upper north half (Z=3674..3678, Y=81..82)!
                    if z in (Z_HALL_WALL_N, Z_HALL_WALL_S) or y == Y_ROOF_SLAB:
                        wb.set_block(x, y, z, "stone_bricks")
                    elif z in (3674, 3682) and 77 <= y <= 80:
                        wb.set_block(x, y, z, "emerald_ore")
                    elif z == 3678 and 77 <= y <= 80:
                        # Central heavy steel interlocking blast-gate seam & locking wheel housing
                        wb.set_block(x, y, z, "nether_bricks" if y != 78 else "cyan_terracotta")
                    elif 3675 <= z <= 3681 and 77 <= y <= 80:
                        if z in (3675, 3676) and y == 80:
                            # Collapsed shattered concrete vault slab crushing upper-north blast door corner!
                            wb.set_block(x, y, z, "cobblestone")
                        else:
                            wb.set_block(x, y, z, "redstone_ore" if ((y in (78, 79)) and (z != 3678)) else "cyan_terracotta")
                    elif y == 81 and 3674 <= z <= 3682:
                        wb.set_block(x, y, z, "cobblestone" if z <= 3677 else "nether_bricks")
                    else:
                        wb.set_block(x, y, z, "stone_bricks" if ((z % 2) == 0) else "cobblestone")

    # 6C. Dramatic Sloped Fallen Concrete Vault Chunks & Rockfall Talus Pinning the Blast Doors (X=-3730..-3729)
    #     100% authentic gray shattered concrete (ZERO red-brick cracked_stone_bricks!) leaving Z=3676..3680 walkable!
    rubble_talus = [
        # (x, z, top_y, (d_west, d_east), mat)
        (-3729, 3674, 80, (4, 16), "chiseled_stone_bricks"),
        (-3729, 3675, 79, (2, 15), "cobblestone"),
        (-3729, 3676, 78, (2, 12), "andesite"),
        (-3729, 3681, 78, (2, 13), "cobblestone"),
        (-3729, 3682, 79, (4, 16), "chiseled_stone_bricks"),
        (-3730, 3674, 78, (2, 12), "cobblestone"),
        (-3730, 3675, 77, (2, 10), "stone_bricks"),
        (-3730, 3682, 77, (3, 12), "andesite"),
    ]
    for rx, rz, ry_top, ew, rmat in rubble_talus:
        for y in range(Y_FEET, ry_top):
            wb.set_block(rx, y, rz, rmat if det_hash(rx, y, rz, salt=151) < 0.65 else "stone")
        wb.put_collapsible((rx, ry_top, rz), rmat, "up", up_ew(ew[0], ew[1]))

    # Fallen broken concrete vault rib jutting diagonally down from ceiling onto north blast door corner (-3729, 81, 3675..3676)
    wb.put_collapsible((-3729, 81, 3675), "chiseled_stone_bricks", "down", down_ew(2, 16))
    wb.put_collapsible((-3729, 81, 3676), "stone_bricks", "down", down_ew(0, 12))
    # Buckled steel girder beam pinned between blast bulkhead and fallen concrete chunk!
    put_post(wb, (-3729, 80, 3676), "nether_bricks", axis="z")
    put_post(wb, (-3729, 80, 3677), "nether_bricks", axis="z")

    # Strictly anchored twisted steel rebar (`iron_bars`) protruding cleanly from solid rubble/bulkhead (ZERO floating islands!)
    put_bars(wb, -3729, 79, 3676, e=True, n=True)   # anchored to (-3728, 79, 3676) bulkhead & (-3729, 79, 3675) boulder
    put_bars(wb, -3729, 80, 3675, e=True, n=True)   # anchored to (-3728, 80, 3675) & (-3729, 80, 3674)
    put_bars(wb, -3730, 78, 3682, e=True)           # anchored to (-3729, 78, 3682) boulder
    put_bars(wb, -3729, 79, 3681, e=True, s=True)   # anchored to (-3728, 79, 3681) & (-3729, 79, 3682)

    # Twin yellow-black hazard beacon pedestals at X=-3731 (Z=3675 & Z=3681, strictly on curbs!) for glowing sfz_jingdeng beacons!
    for pz in (3675, 3681):
        wb.set_block(-3731, Y_FEET, pz, "emerald_ore")


# =============================================================================
# PHASE 7: STRICT SINGLE-LAYER FRAMEDBLOCKS HILLSIDE BLEND (ZERO CHEESE SLICES!)
# =============================================================================

def _exact_surface_y(ov: PlanOverlay, x: int, z: int) -> float:
    for y in range(96, 70, -1):
        n = ov.name((x, y, z))
        if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
            continue
        if n == "framedblocks:framed_collapsible_block":
            _, y1 = framed_collapsible_y_span(ov.entity((x, y, z)), 0.5, 0.5)
            return y + y1
        return y + 1.0
    return 77.0


def _exact_corner_y(ov: PlanOverlay, vx: int, vz: int) -> float:
    vals = []
    for (cx, cz, fx, fz) in (
        (vx - 1, vz - 1, 0.98, 0.98),
        (vx, vz - 1, 0.02, 0.98),
        (vx, vz, 0.02, 0.02),
        (vx - 1, vz, 0.98, 0.02),
    ):
        for y in range(96, 70, -1):
            n = ov.name((cx, y, cz))
            if n in PASS_NON_TERRAIN or n.startswith("zcraft_decorations:"):
                continue
            if n == "framedblocks:framed_collapsible_block":
                _, y1 = framed_collapsible_y_span(ov.entity((cx, y, cz)), fx, fz)
                vals.append(y + y1)
            else:
                vals.append(y + 1.0)
            break
    return sum(vals) / len(vals) if vals else 77.0


def sculpt_portal_hillside_blend(wb: StudioWorkbench):
    """Blend the natural steep hillside cleanly behind the portal headwall and BOTH splayed retaining wingwalls
    via a strict single-layer FramedBlocks Laplace solver (|dL| <= 1, ZERO double-stacked grass, ZERO cheese slices!)."""
    orig_ov = PlanOverlay(wb.view)

    # Compact blending collar around the portal & wingwalls (leaves untouched steep cliff above Y=88 & all trees natural!)
    hx0, hx1 = -3777, -3758
    hz0, hz1 = 3659, 3688

    def is_arch_or_road(x: int, z: int) -> bool:
        # Portal concrete headwall & collar (X=-3767..-3766, Z=3669..3681)
        if X_PORTAL_COLLAR <= x <= X_PORTAL_FACE and 3669 <= z <= 3681:
            return True
        # Open roadway & splayed wingwall throat (X=-3774..-3768)
        if -3774 <= x <= X_PORTAL_COLLAR - 1:
            zn = north_wingwall_z(x) if x >= -3772 else int(math.floor(road_center_z(float(x)) - 4.5))
            zs = south_wingwall_z(x)
            if zn <= z <= zs:
                return True
        # Open NW highway road & north generator bay footprint
        if x <= -3769 and z <= 3665:
            return True
        if x <= -3775 and abs(z - road_center_z(float(x))) <= 5.0:
            return True
        return False

    editable_cells: set[tuple[int, int]] = set()
    for x in range(hx0 + 1, hx1):
        for z in range(hz0 + 1, hz1):
            if is_arch_or_road(x, z):
                continue
            # Never disturb live spruce tree trunks on the upper hilltop (Y >= 92)!
            if orig_ov.name((x, 95, z)) == "minecraft:spruce_wood" or orig_ov.name((x, 94, z)) == "minecraft:spruce_wood":
                continue
            # Blend ONLY the exact earth collars abutting:
            #   1) Directly behind portal headwall (X=-3765..-3759, Z=3667..3682)
            #   2) Behind North wingwall & East of Generator Bay (X=-3772..-3759, Z=3659..3670)
            #   3) Behind South wingwall (X=-3775..-3765, Z=3676..3685)
            in_portal_cap = (-3765 <= x <= -3759 and 3667 <= z <= 3682)
            in_north_bank = (-3772 <= x <= -3759 and 3659 <= z <= 3670)
            in_south_bank = (-3775 <= x <= -3765 and 3676 <= z <= 3685)
            if in_portal_cap or in_north_bank or in_south_bank:
                editable_cells.add((x, z))

    def arch_anchor_y(x: int, z: int) -> float | None:
        if x == X_PORTAL_FACE and 3669 <= z <= 3681:
            return 84.55
        if -3772 <= x <= X_PORTAL_COLLAR - 1 and z == north_wingwall_z(x):
            return north_wingwall_h(float(x))
        if -3774 <= x <= X_PORTAL_COLLAR - 1 and z == south_wingwall_z(x):
            return south_wingwall_h(float(x))
        if x == -3769 and 3659 <= z <= 3665:
            return 80.2  # tucks cleanly into East brick wall of Generator Bay!
        return None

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

    free_list = sorted(set(vh.keys()) - fixed_verts)
    for _ in range(220):
        for (vx, vz) in free_list:
            avg = 0.25 * (vh[(vx - 1, vz)] + vh[(vx + 1, vz)] + vh[(vx, vz - 1)] + vh[(vx, vz + 1)])
            vh[(vx, vz)] = vh[(vx, vz)] + 1.55 * (avg - vh[(vx, vz)])
            # Guarantee >= 1.2 m overburden above Y=83 tunnel vault!
            if -3765 <= vx <= -3758 and 3670 <= vz <= 3681:
                vh[(vx, vz)] = max(vh[(vx, vz)], 84.5)

    # Strict single-layer assignment (|dL| <= 1, ZERO double-stacked grass blocks!)
    cell_layer: dict[tuple[int, int], int] = {}
    for x in range(hx0, hx1 + 1):
        for z in range(hz0, hz1 + 1):
            if (x, z) in editable_cells:
                h_avg = 0.25 * (vh[(x, z)] + vh[(x + 1, z)] + vh[(x, z + 1)] + vh[(x + 1, z + 1)])
                cell_layer[(x, z)] = int(math.floor(h_avg - 1e-4))
            else:
                h_s = _exact_surface_y(orig_ov, x, z)
                cell_layer[(x, z)] = int(math.floor(h_s - 1e-4))

    for _ in range(20):
        changed = False
        for (x, z) in editable_cells:
            nbrs = [cell_layer[(x + dx, z + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in editable_cells]
            if not nbrs:
                continue
            lo_n = max(v - 1 for v in nbrs)
            hi_n = min(v + 1 for v in nbrs)
            if lo_n <= hi_n:
                nl = max(lo_n, min(hi_n, cell_layer[(x, z)]))
                if -3765 <= x <= -3758 and 3670 <= z <= 3680:
                    nl = max(nl, 84)
                if nl != cell_layer[(x, z)]:
                    cell_layer[(x, z)] = nl
                    changed = True
        if not changed:
            break

    for v in free_list:
        vx, vz = v
        ls = [cell_layer[c] for c in ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz)) if c in editable_cells]
        lo = float(max(ls))
        hi = float(min(ls) + 1)
        if lo <= hi:
            vh[v] = max(lo, min(hi, vh[v]))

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

        # Protect the Y=83 tunnel vault roof beneath X >= -3765!
        over_tunnel = (x >= X_PORTAL_INNER and 3670 <= z <= 3681)
        fill_y0 = Y_ROOF_SLAB + 1 if over_tunnel else Y_BED
        for y in range(fill_y0, y_cell):
            cur = wb.name((x, y, z))
            if cur in ("minecraft:spruce_wood", "minecraft:spruce_leaves"):
                continue
            if cur in AIR or cur == "framedblocks:framed_collapsible_block" or y >= y_cell - 2:
                wb.set_block(x, y, z, "dirt" if y >= y_cell - 2 else "stone")

        nv = _smooth_noise(x, z, scale=0.25, seed=79)
        mat = "grass_block" if nv > -0.52 else "coarse_dirt"
        if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
            wb.set_block(x, y_cell, z, mat)
        else:
            wb.put(
                (x, y_cell, z),
                make_collapsible_state("up", rot_split=False),
                make_collapsible_be(x, y_cell, z, mat, "up", (d_nw, d_sw, d_se, d_ne)),
            )
            wb.features["framed_blocks"] += 1

        # Clear any stray double-stacked framed grass slopes strictly above y_cell
        for y in range(y_cell + 1, 97):
            cur = wb.name((x, y, z))
            if cur in AIR or cur in ("minecraft:spruce_wood", "minecraft:spruce_leaves"):
                continue
            wb.set_block(x, y, z, "air")


# =============================================================================
# PHASE 8: INDUSTRIAL LIGHTING (deng_1) & CONTINUOUS ZERO-STUB raidpack:bunker_cable
# =============================================================================

def build_lighting_and_cables(wb: StudioWorkbench):
    """Install industrial ZCraft deng_1 fixtures & continuous zero-stub raidpack:bunker_cable conduits."""
    # 8A. Industrial Ceiling Fluorescent Fixtures (`deng_1`) — EVERY fixture mounted directly beneath SOLID Y+1!
    lamps = [
        # 2 Exterior Portal Floodlights under solid X=-3767, Y=83 concrete arch soffit!
        ((-3767, 82, 3674), "north", "Портальный прожектор над въездом (север)"),
        ((-3767, 82, 3676), "north", "Портальный прожектор над въездом (юг)"),
        # 7 Tunnel Bore Ceiling Lamps centered in every structural vault bay (under solid Y=83 vault roof!)
        ((-3762, 82, 3676), "north", "Освещение тоннеля — входной поворот 1"),
        ((-3756, 82, 3677), "north", "Освещение тоннеля — входной поворот 2"),
        ((-3750, 82, 3678), "north", "Освещение тоннеля — подход к КПП S32"),
        ((-3745, 82, 3678), "north", "Освещение подземного КПП S32 (запад)"),
        ((-3741, 82, 3678), "north", "Освещение подземного КПП S32 (восток)"),
        ((-3736, 82, 3678), "north", "Освещение тоннеля — за постом КПП"),
        ((-3731, 82, 3678), "north", "Освещение тоннеля — перед гермозатвором"),
        # 2 Underground KPP Booth S32 Interior Ceiling Lamps (under solid Y=81 purple_glazed_terracotta ceiling!)
        ((-3745, 80, 3685), "north", "Потолочный светильник КПП S32 (запад)"),
        ((-3741, 80, 3685), "north", "Потолочный светильник КПП S32 (восток)"),
    ]
    for pos, fac, role in lamps:
        ok = wb.place_prop("deng_1", pos, fac, role=role, group="Тоннельное освещение", allow_floating=True)
        assert ok, f"CRITICAL LIGHT DROPPED: deng_1 at {pos} ({role})"

    # 8B. Continuous Zero-Stub raidpack:bunker_cable Power Network!
    #     1) Exterior Generator Bay Power Trunk:
    #        Horizontal armored conduit running straight along the solid West face of the brick East wall
    #        X=-3769 (at X=-3770, Y=79, Z=3660..3664, directly above switchgear dian_xiang_5 at (-3770, 77..78, 3664)!)
    assert wb.route_bunker_cable((-3770, 79, 3660), (-3770, 79, 3664), mount="wall_east") == 5

    #     2) Continuous Tunnel Overhead Ceiling Cable Trays along Z=3675..3676 (curve bays) & Z=3679 (straight hall bays),
    #        adjacent to EVERY tunnel ceiling deng_1 lamp and anchored cleanly at both ends into solid Y=82 cross-ribs!
    #        Curve Bay 1: X=-3764..-3760, Y=82, Z=3675 (5 blocks, right next to lamp at (-3762, 82, 3676)!)
    assert wb.route_bunker_cable((-3764, 82, 3675), (-3760, 82, 3675), mount="ceiling") == 5
    #        Curve Bay 2: X=-3758..-3754, Y=82, Z=3676 (5 blocks, right next to lamp at (-3756, 82, 3677)!)
    assert wb.route_bunker_cable((-3758, 82, 3676), (-3754, 82, 3676), mount="ceiling") == 5
    #        Straight Hall Bays along Z=3679, Y=82 (right next to all 5 centerline lamps along Z=3678!)
    for rx0, rx1 in ((-3752, -3748), (-3746, -3740), (-3738, -3735), (-3733, -3730)):
        n_expected = rx1 - rx0 + 1
        assert wb.route_bunker_cable((rx0, 82, 3679), (rx1, 82, 3679), mount="ceiling") == n_expected

    #     3) Unbroken 24 m North Tunnel Wall Main Armored Bus (X=-3753..-3730, Y=80, Z=3674, terminating cleanly into collapse at -3729!)
    assert wb.route_bunker_cable((X_CURVE_END, 80, Z_HALL_IN_N), (X_TUNNEL_END - 1, 80, Z_HALL_IN_N), mount="wall_north") == 24

    #     4) Unbroken South Tunnel Wall KPP Bus (Y=80, Z=3682, feeding boom barrier motor at -3747 & continuing over S32 to bulkhead!)
    assert wb.route_bunker_cable((X_CURVE_END, 80, Z_HALL_IN_S), (X_S32_W - 1, 80, Z_HALL_IN_S), mount="wall_south") == 6
    assert wb.route_bunker_cable((X_S32_W + 1, 80, Z_HALL_IN_S), (X_TUNNEL_END, 80, Z_HALL_IN_S), mount="wall_south") == 18

    #     5) Underground KPP Booth S32 Internal Power Distribution Network (ONE 10-block connected component!):
    #        Vertical riser from dian_xiang_6 (-3741, 77..78, 3687) at (-3741, 79..80, 3687, wall_south) ->
    #        ceiling main along Z=3686 from X=-3741 to X=-3745 (feeding both S32 ceiling lamps at Z=3685!) ->
    #        north branch at X=-3741, Z=3685..3684? Wait: lamp is at (-3741, 80, 3685), so branch north at X=-3742, Z=3686..3684
    #        connecting straight into the quartz_pillar wall pass-through!
    assert wb.route_bunker_cable((-3741, 79, 3687), (-3741, 80, 3687), mount="wall_south", require_min_len=2) == 2
    assert wb.route_bunker_cable((-3741, 80, 3686), (-3745, 80, 3686), mount="ceiling") == 5
    assert wb.route_bunker_cable((-3742, 80, 3685), (-3742, 80, 3684), mount="ceiling", require_min_len=2) == 2


# =============================================================================
# PHASE 9: DECLARATIVE LAYOUTSOLVER PROPS, S32 DISPATCH POST & FLOOR CLUTTER
# =============================================================================

def dress_props(wb: StudioWorkbench):
    """Populate exterior S26 outpost pad, tunnel inspection lane, rebuilt S32 KPP interior, and sealed
    bulkhead zone using LayoutSolver with strict road/walkway reservations and ZERO silent drops!"""
    with wb.create_solver() as solver:
        # HARD RESERVATIONS:
        # 1) Full unobstructed NW road carriageway into 9 m tunnel portal!
        for x in range(-3806, X_PORTAL_FACE + 1):
            cz = int(round(road_center_z(float(x))))
            solver.reserve_corridor(x, x, Y_FEET, cz - 3, cz + 3, height=5, label="open_nw_highway")
        # 2) Full unobstructed tunnel highway lane (Z=3676..3680, 5 m central lane + curbs!) from portal straight to bulkhead!
        solver.reserve_corridor(X_PORTAL_FACE, -3730, Y_FEET, 3676, 3680, height=4, label="tunnel_highway_lane")
        # 3) Doorway approach & interior aisle of Underground KPP Booth S32!
        solver.reserve_doorway((-3740, Y_FEET, Z_S32_FACADE), "north", depth=2, half_width=1, height=3, label="s32_door_north")
        solver.reserve_corridor(-3742, -3740, Y_FEET, 3685, 3685, height=3, label="s32_interior_aisle")
        # 4) Walkable entry into exterior generator bay & guard nook!
        solver.reserve_corridor(-3772, -3771, Y_FEET, 3663, 3665, height=3, label="gen_bay_entry")
        solver.reserve_corridor(-3780, -3779, Y_FEET, 3658, 3660, height=3, label="nook_entry")

        dropped: list[str] = []

        def must_place(pid: str, pos: tuple[int, int, int], front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=front, role=role, group=group, **kw)
            if item is None:
                dropped.append(
                    f"{pid}@{pos} (front={front}, role={role}): {solver.rejected[-1] if solver.rejected else 'none'}"
                )
            return item

        # === A. EXTERIOR NORTH GENERATOR & SWITCHGEAR BAY (X=-3773..-3770, Z=3660..3664, STRICTLY OFF ROAD!) ===
        must_place("sfz_fadianji", (-3772, Y_FEET, 3661), "south", "Дизель-генератор заставы и тоннеля", "Генераторная S26", require_front_clear=False)
        must_place("dian_xiang_5", (-3770, Y_FEET, 3664), "west", "Вводной электрощит портала", "Генераторная S26", require_front_clear=False)
        must_place("sfz_youtong", (-3773, Y_FEET, 3660), "south", "Бочка дизельного топлива", "Генераторная S26", require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-3772, Y_FEET, 3660), "south", "Канистра солярки у генератора", "Генераторная S26", require_front_clear=False)
        must_place("sfz_dianping", (-3770, Y_FEET, 3660), "west", "Стартерный аккумулятор генератора", "Генераторная S26", require_front_clear=False)
        must_place("sfz_gongjuxiang", (-3770, Y_FEET, 3662), "west", "Инструментальный ящик механика", "Генераторная S26", require_front_clear=False)
        must_place("sfz_laji_3", (-3773, Y_FEET, 3663), "east", "Ветошь и технический сор у генератора", "Генераторная S26", require_front_clear=False)

        # === B. EXTERIOR NORTH OVERWATCH GUARD NOOK & ROADSIDE EDGE (STRICTLY OFF CARRIAGEWAY!) ===
        must_place("sfz_csdanyaoxiang", (-3782, Y_FEET, 3657), "east", "Ящик дежурного боекомплекта", "Пост охраны S26", require_front_clear=False)
        must_place("sfz_dengzi", (-3781, Y_FEET, 3658), "west", "Табурет часового под навесом", "Пост охраны S26", require_front_clear=False)
        must_place("sfz_lajitong", (-3780, Y_FEET, 3657), "south", "Урна поста охраны", "Пост охраны S26", require_front_clear=False)
        # Charred warming barrel safely outdoors on concrete beside guard nook (NOT inside roofed canopy, NOT in road!)
        must_place("sfz_ranhaodetietong", (-3777, Y_FEET, 3659), "south", "Бочка-кострище обогрева караула на открытой площадке", "Пост охраны S26", require_front_clear=False)
        must_place("sfz_dishangguantou_1", (-3778, Y_FEET, 3658), "south", "Консервные банки у бочки обогрева", "Пост охраны S26", require_front_clear=False)
        must_place("sfz_laji", (-3777, Y_FEET, 3660), "south", "Мелкий бытовой сор у караульного поста", "Пост охраны S26", require_front_clear=False)
        # Roadside warning sign & low curb barrier strictly along the NORTH road verge (leaving >=8 m open highway!)
        must_place("sfz_biaozhi", (-3782, Y_FEET, 3662), "west", "Дорожный знак «КПП / ТОННЕЛЬ» на северной обочине", "Въезд S26", require_front_clear=False)
        must_place("lu_zhang_2", (-3776, Y_FEET, 3664), "south", "Бетонный отбойник северной обочины", "Въезд S26", require_front_clear=False)
        must_place("sfz_shuiniguan", (-3770, Y_FEET, 3665), "north", "Запасная дренажная труба у северной подпорной стенки", "Въезд S26", require_front_clear=False)

        # === C. REBUILT UNDERGROUND KPP BOOTH S32 INTERIOR (X=-3746..-3740, Z=3684..3687) ===
        # 1) Duty inspection workstation directly behind the armored viewing window (Z=3684, looking North at highway!)
        #    sfz_zhuozi_5 with raw_facing="north" spans [-1,0,0],[0,0,0] -> anchor (-3744, 77, 3684) occupies X=-3745..-3744, Z=3684!
        desk = must_place("sfz_zhuozi_5", (-3744, Y_FEET, 3684), "north", "Дежурный стол досмотра у смотрового окна КПП S32", "Подземный КПП S32", raw_facing="north", require_front_clear=False)
        #    Warm task desk lamp & duty manifest logbooks sitting cleanly ON TOP of the desk (surface_top_y == 1.0 -> Y=78!)
        must_place("sfz_taidengai", (-3745, Y_FEET + 1, 3684), "south", "Настольная лампа дежурного офицера КПП", "Подземный КПП S32", allow_tabletop=True, require_front_clear=False)
        must_place("sfz_wenjian_33", (-3744, Y_FEET + 1, 3684), "south", "Журнал учёта транспорта и пропусков", "Подземный КПП S32", allow_tabletop=True, require_front_clear=False)
        #    Small side cabinet + Soviet field radio in NW window corner (-3746, 77, 3684)
        must_place("sfz_xiaowenjiangui", (-3746, Y_FEET, 3684), "south", "Тумба связиста у окна", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_laoshishouyinji", (-3746, Y_FEET + 1, 3684), "south", "Радиоприёмник дежурной смены", "Подземный КПП S32", allow_tabletop=True, require_front_clear=False)
        #    Duty officer chair facing NORTH toward desk & highway observation window!
        must_place("sfz_dengzi", (-3744, Y_FEET, 3685), "north", "Стул дежурного офицера КПП", "Подземный КПП S32", allow_in_reservation=True, require_front_clear=False)
        #    Field safe & waste bin along East/North corners
        must_place("sfz_baoxiangui", (-3742, Y_FEET, 3684), "south", "Сейф секретных пропусков под окном", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_lajitong", (-3740, Y_FEET, 3686), "west", "Корзина для бумаг у входа КПП", "Подземный КПП S32", require_front_clear=False)

        # 2) South Back Wall Armory, Records & Power Cabinet (Z=3687, fronts face NORTH!)
        #    Full flush Soviet KPP service wall:
        #      X=-3746..-3745: sfz_qiangguizi (armored rifle cabinet)
        #      X=-3744:        sfz_wenjiangui (pass & manifest filing cabinet)
        #      X=-3743:        tie_gui_1 (guard shift metal locker)
        #      X=-3742..-3740: dian_xiang_6 (main KPP electrical distribution cabinet)
        must_place("sfz_qiangguizi", (-3746, Y_FEET, 3687), "north", "Оружейный шкаф гарнизона КПП S32", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_wenjiangui", (-3744, Y_FEET, 3687), "north", "Картотека пропусков и путевых журналов", "Подземный КПП S32", require_front_clear=False)
        must_place("tie_gui_1", (-3743, Y_FEET, 3687), "north", "Металлический шкафчик караульной смены", "Подземный КПП S32", require_front_clear=False)
        must_place("dian_xiang_6", (-3741, Y_FEET, 3687), "north", "Силовой распределительный шкаф КПП S32", "Подземный КПП S32", require_front_clear=False)

        # 3) S32 Interior Storytelling Traces & Fine Floor Clutter (keeping doorway & Soviet tile floor crisp!)
        must_place("sfz_yiliaoxiangzi", (-3746, Y_FEET, 3686), "east", "Полевая аптечка на посту", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_lvsebeibao", (-3745, Y_FEET, 3686), "north", "Оставленный вещмешок дежурного", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_shuipinglaji", (-3746, Y_FEET, 3685), "east", "Пустая бутылка у рабочего места", "Подземный КПП S32", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_laji_3", (-3743, Y_FEET, 3686), "north", "Смятые бланки и мелкий сор у шкафа", "Подземный КПП S32", require_front_clear=False)
        must_place("sfz_wenjian_33", (-3742, Y_FEET, 3686), "north", "Уроненные путевые листы на полу КПП", "Подземный КПП S32", require_front_clear=False)

        # === D. TUNNEL CHECKPOINT INSPECTION LANE & NORTH CURB CARGO STAGING (Z=3674, WIDE >=6 M LANE OPEN!) ===
        # Unified military checkpoint inspection & supply staging strip strictly along North curb opposite S32!
        must_place("sfz_gongjuxiang", (-3748, Y_FEET, 3674), "south", "Ящик досмотрового инструмента у северного бордюра", "Досмотровая полоса S32", require_front_clear=False)
        must_place("sfz_cangkuxiangzi", (-3745, Y_FEET, 3674), "south", "Конфискованный складской ящик на досмотровой полосе", "Досмотровая полоса S32", require_front_clear=False)
        must_place("sfz_wuqimuxiang", (-3742, Y_FEET, 3674), "south", "Армейский оружейный ящик снабжения КПП", "Досмотровая полоса S32", require_front_clear=False)
        must_place("wu_zi_xiang_5", (-3739, Y_FEET, 3674), "south", "Чёрный транспортный кейс досмотра", "Досмотровая полоса S32", require_front_clear=False)
        must_place("sfz_youtong", (-3738, Y_FEET, 3674), "south", "Резервная бочка масла у северного тротуара", "Досмотровая полоса S32", require_front_clear=False)
        must_place("sfz_biaozhi", (-3748, Y_FEET, 3682), "west", "Знак «СТОП — КОНТРОЛЬ КПП» перед шлагбаумом", "Досмотровая полоса S32", require_front_clear=False)
        # Tunnel curb sweepings & inspection litter (strictly on sidewalks, keeping 6 m central highway clean!)
        must_place("sfz_laji_5", (-3750, Y_FEET, 3674), "south", "Занесённый дорожный сор вдоль северного кювета", "Тоннель S26-S32", require_front_clear=False)
        must_place("sfz_dishangsanluodemuban", (-3737, Y_FEET, 3674), "south", "Обломки вскрытой тары у северной обочины", "Досмотровая полоса S32", require_front_clear=False)
        must_place("sfz_laji_3", (-3736, Y_FEET, 3682), "north", "Мелкий мусор на южном тротуаре за КПП", "Тоннель S26-S32", require_front_clear=False)

        # === E. SEALED BLAST BULKHEAD WARNING BEACONS & COLLAPSE RUBBLE FAN (X=-3732..-3730) ===
        # Twin glowing red industrial warning beacons on solid Y=77 emerald_ore curb pedestals (no redundant STOP sign!)
        must_place("sfz_jingdeng", (-3731, Y_FEET + 1, 3675), "west", "Аварийный проблесковый маяк гермозатвора (север)", "Гермозатвор тоннеля", require_front_clear=False)
        must_place("sfz_jingdeng", (-3731, Y_FEET + 1, 3681), "west", "Аварийный проблесковый маяк гермозатвора (юг)", "Гермозатвор тоннеля", require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-3730, Y_FEET, 3676), "west", "Осыпь разбитого бетона перед затвором (север)", "Гермозатвор тоннеля", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-3730, Y_FEET, 3680), "west", "Осыпь разбитого бетона перед затвором (юг)", "Гермозатвор тоннеля", allow_in_reservation=True, require_front_clear=False)
        must_place("sfz_laji_4", (-3731, Y_FEET, 3674), "west", "Пыль и строительный сор у завала", "Гермозатвор тоннеля", require_front_clear=False)

        assert not dropped, f"CRITICAL PROPS DROPPED ({len(dropped)}):\n  " + "\n  ".join(dropped)


# =============================================================================
# PHASE 10: HARD ENGINEERING & AUDIT INVARIANT ASSERTIONS
# =============================================================================

def assert_engineering_invariants(wb: StudioWorkbench):
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS

    # 1. Assert ZERO banned/legacy blocks in bounds AND ZERO double-stacked grass FramedBlocks columns!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            grass_frame_ys = []
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                n = wb.name(p)
                assert n not in BANNED_OUTPUT_BLOCKS, f"Forbidden block survived at {p}: {n}"
                if n == "framedblocks:framed_collapsible_block":
                    be = wb.bes.get(p) or wb.view.entities.get(p)
                    camo = get(get(get(be, "camo", {}), "state", {}), "Name", "") if be else ""
                    assert camo not in BANNED_OUTPUT_BLOCKS, f"Forbidden FramedBlocks camo {camo} at {p}"
                    if camo in ("minecraft:grass_block", "minecraft:podzol", "minecraft:coarse_dirt"):
                        grass_frame_ys.append(y)
            assert len(grass_frame_ys) <= 1, f"Double-stacked grass FramedBlocks slope at ({x},{z}) Y={grass_frame_ys}"

    # 2. Assert continuous unobstructed highway clearance (>=6 m wide, >=3 m tall) from NW road straight through
    #    the 9 m portal and past Underground KPP S32 right up to X=-3732!
    for x in range(-3805, -3731):
        cz = road_center_z(float(x)) if x <= X_PORTAL_FACE else tunnel_center_z(float(x))
        z_lo = int(math.floor(cz - 2.6))
        z_hi = int(math.ceil(cz + 2.6))
        for z in range(z_lo, z_hi + 1):
            assert wb.name((x, Y_BED, z)) not in AIR, f"Hole in highway roadbed at {(x, Y_BED, z)}"
            for y in (77, 78, 79):
                blk = wb.name((x, y, z))
                if y == 77 and blk == "minecraft:iron_trapdoor":
                    continue
                assert blk in AIR, f"HIGHWAY CARRIAGEWAY OBSTRUCTED at {(x, y, z)}: {blk}"

    # 3. Assert 100% HERMETIC LIGHT-TIGHT SEAL behind S32 (X=-3726..-3716):
    #    3D flood-fill from inside tunnel (-3743, 78, 3678) MUST NEVER reach X >= -3726 or escape through roof/walls!
    start = (-3743, 78, 3678)
    visited = {start}
    q = deque([start])
    while q:
        cx, cy, cz = q.popleft()
        assert cx < -3726, f"HERMETIC SEAL BREACH! Tunnel air leaked east to {(cx, cy, cz)}!"
        assert cy <= Y_CROWN_AIR, f"TUNNEL ROOF LEAK! Tunnel air leaked upward to {(cx, cy, cz)}!"
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nx, ny, nz = cx + dx, cy + dy, cz + dz
            if (nx, ny, nz) in visited:
                continue
            if not (X_PORTAL_INNER <= nx <= X_SEAL_BACK and 74 <= ny <= 88 and 3664 <= nz <= 3698):
                continue
            nn = wb.name((nx, ny, nz))
            if nn in AIR or nn in ("raidpack:bunker_cable", "minecraft:iron_bars", "minecraft:iron_trapdoor", "minecraft:iron_door") or nn.startswith("zcraft_decorations:"):
                visited.add((nx, ny, nz))
                q.append((nx, ny, nz))

    # 4. Assert every critical light & prop actually landed!
    prop_counts: dict[str, int] = {}
    for entry in wb.prop_log:
        prop_counts[entry["id"]] = prop_counts.get(entry["id"], 0) + 1
    assert prop_counts.get("deng_1", 0) == 11, f"Expected 11 deng_1 lamps, got {prop_counts.get('deng_1', 0)}"
    assert prop_counts.get("sfz_jingdeng", 0) == 2, f"Expected 2 sfz_jingdeng beacons, got {prop_counts.get('sfz_jingdeng', 0)}"
    assert prop_counts.get("sfz_taidengai", 0) == 1, f"Expected 1 sfz_taidengai desk lamp, got {prop_counts.get('sfz_taidengai', 0)}"
    for req_id in ("sfz_fadianji", "dian_xiang_5", "dian_xiang_6", "sfz_zhuozi_5", "sfz_qiangguizi", "sfz_wenjiangui", "tie_gui_1", "sfz_laoshishouyinji"):
        assert prop_counts.get(req_id, 0) >= 1, f"Missing critical prop: {req_id}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_safe_area(wb)
    purge_legacy_clutter(wb)
    build_unobstructed_nw_road(wb)
    build_exterior_outpost_pad(wb)
    build_monumental_portal_and_wingwalls(wb)
    build_tunnel_bore_and_s32_kpp(wb)
    build_sealed_blast_bulkhead(wb)
    sculpt_portal_hillside_blend(wb)
    build_lighting_and_cables(wb)
    dress_props(wb)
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

    # Copy neighboring region files so +40..80 m context renders seamlessly
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-8, -7):
        for rz in (6, 7, 8):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes transactionally to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export dry-run preview world to this dir (NEVER touches live world)")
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
        backup_prefix="projecty-cordon-09c-east-outpost-s26-",
        description="Wave 2 09C: East Portal Outpost (S26), 40 m Arched Highway Tunnel, Rebuilt Underground KPP Booth (S32) & Sealed Blast Bulkhead",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
