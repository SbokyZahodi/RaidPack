"""Wave 2 Builder 07A: Rebuild Cordon West Electra Tunnel (X=-4286..-4254, Y=66..90, Z=3416..3498).

Replaces the raw Stalwar white-quartz box tunnel & jagged wingwalls with a full-length,
curved, non-cubic S.T.A.L.K.E.R. Soviet vehicular road underpass matching Svalka East Tunnel /
Depot architectural standards:
- Exact flush road grade at Y=71 (player feet Y=72) from Z=3416 to Z=3498 — ZERO cliffs or curbs!
- Full 61 m covered concrete bore (Z=3425..3485) following the natural cosine S-curve from
  X=-4264.5 (North Portal) to X=-4272.5 (South straight section), with smooth multi-cell
  FramedBlocks diagonal concrete walls on the curve (ZERO stair-steps!).
- Monumental Soviet concrete portals (North Z=3425..3426, South Z=3484..3485) with heavy piers,
  parapet cornices, subtle clearance chevrons, flared 45-deg FramedBlocks retaining wingwalls
  (North Z=3419..3424, South Z=3486..3491), and single-layer framed_collapsible_block[grass_block]
  hillside blending (ZERO double-stacked grass slopes, untouched railway embankment above Y=84).
- 2-stage FramedBlocks vaulted arch ceiling (Y=77, 6.0 m crown clearance under solid Y=78 roof)
  with monolithic arch ribs every ~6 m (5.5 m rib clearance) and zero-step haunches.
- Recessed Electrical Switchbay Alcove carved into the mid-tunnel West wall (Z=3457..3461) housing
  dian_xiang_6, dian_xiang_5, backup battery, toolbox, stepladder, wall gauges, and overhead work
  lamp, feeding ONE continuous portal-to-portal raidpack:bunker_cable network (ceiling tray +
  west-wall conduits, ZERO stubs) and 11 industrial zcraft_decorations:deng_1 lamps.
- Authentic Cordon Electra Tunnel storytelling strictly along the shoulders/alcove (>= 5.0 m clear
  vehicle roadway throughout!): stalled maintenance pallet-jack rig & diesel generator, fallen
  rookie stalker vignette (body, backpack, open medkit, radio), concrete conduit pipes, drainage
  manholes, road barricades at approaches, and weathered floor rubble/debris clusters.

Dry-run by default; pass --preview-dir <dir> [--verify] to stage an isolated preview world without
touching saves/projecty-world, or --apply (coordinator only) for transactional session-locked commit.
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

# =============================================================================
# EXACT DISJOINT OWNERSHIP & TUNNEL GEOMETRY CONSTANTS
# =============================================================================

ALLOWED_BOUNDS = (-4286, -4254, 66, 90, 3416, 3498)
VERIFY_BBOX = (-4285, -4255, 70, 83, 3416, 3497)

FLOOR_Y = 71          # Exact real North & South road surface elevation
FEET_Y = 72           # Player / vehicle standing elevation
WALL_TOP_Y = 76       # 5.0 m full vertical concrete wall (Y=72..76)
VAULT_Y = 77          # 2-stage FramedBlocks barrel arch & monolithic ribs (6.0 m crown!)
ROOF_Y = 78           # Solid concrete vault roof slab
PARAPET_Y = 79        # Monumental portal retaining parapet
COPING_Y = 80         # Sloped FramedBlocks coping cap on portal parapet

Z_ROAD_NORTH = 3416
Z_NORTH_WING_TIP = 3418
Z_NORTH_PORTAL = 3425   # Outer North portal collar face (collar Z=3425..3426)
Z_SOUTH_PORTAL = 3485   # Outer South portal collar face (collar Z=3484..3485)
Z_SOUTH_WING_TIP = 3492
Z_ROAD_SOUTH = 3498

HALF_WIDTH = 4.5        # Exact 9.0 m clear wall-to-wall interior span

# Arch rib Z stations (~6 m rhythm, framing electrical alcove Z=3457..3461 cleanly!)
RIB_ZS = frozenset({3425, 3431, 3437, 3443, 3449, 3455, 3463, 3469, 3475, 3480, 3485})

# Recessed Electrical Switchbay Alcove (West wall, mid-tunnel straight leg)
ALCOVE_Z0, ALCOVE_Z1 = 3457, 3461
ALCOVE_X0, ALCOVE_X1 = -4280, -4278  # Back solid wall at X=-4281; tunnel open wall edge at X=-4277
ALCOVE_CEIL_Y = 76

VERIFY_SPEC = {
    "entrances": [
        [-4274, FEET_Y, 3494],  # Real South exterior road approach
        [-4264, FEET_Y, 3418],  # Real North exterior road approach
    ],
    "targets": [
        [-4264, FEET_Y, 3418],  # North exterior road (bidirectional check)
        [-4274, FEET_Y, 3494],  # South exterior road (bidirectional check)
        [-4265, FEET_Y, 3426],  # North portal throat
        [-4269, FEET_Y, 3436],  # Mid-curve bore
        [-4279, FEET_Y, 3459],  # Electrical switchbay alcove interior
        [-4271, FEET_Y, 3446],  # Fallen stalker shoulder approach
        [-4272, FEET_Y, 3473],  # Stalled maintenance rig approach
        [-4272, FEET_Y, 3484],  # South portal throat
    ],
}

# Materials (100% STALKER_X256_PACK HD allowlist, ZERO quartz_block / black_concrete spam / banned blocks)
PLINTH_MAT = "magenta_wool"        # Dark heavy 2x2 Soviet concrete plinth slabs
WALL_MAIN_MAT = "stone_bricks"     # Weathered medium-gray cast concrete tunnel lining
WALL_ALT_MAT = "smooth_stone"      # Smooth concrete formwork panel variation
WALL_DAMP_MAT = "andesite"         # Damp dark concrete seepage zones
WALL_SEEP_MAT = "clay"             # Wet stained concrete joints
PILASTER_MAT = "gray_wool"         # Vertical-seam Soviet concrete structural pilasters & portal piers
RIB_MAT = "andesite"               # Dark reinforced concrete arch ribs & haunches
VAULT_CROWN_MAT = "stone_bricks"   # Vault roof soffit concrete
COFFER_MAT = "purple_glazed_terracotta"  # Coffered Soviet concrete ceiling panels
BACKING_MAT = "stone"              # Solid rock / structural backing


def centerline_x(z: float) -> float:
    """C1-smooth tunnel & approach road centerline fitting the real live Stalwar bore."""
    if z <= 3427.0:
        return -4264.5
    if z < 3443.0:
        t = (z - 3427.0) / 16.0
        s = 0.5 - 0.5 * math.cos(math.pi * t)
        return -4264.5 - 8.0 * s
    if z <= 3488.0:
        return -4272.5
    t = min(1.0, (z - 3488.0) / 10.0)
    s = 0.5 - 0.5 * math.cos(math.pi * t)
    return -4272.5 - 4.0 * s


def wall_edges(z: int) -> tuple[float, float, float, float]:
    """Return (x_left_n, x_left_s, x_right_n, x_right_s) for integer cell slice [z, z+1]."""
    cx_n = centerline_x(float(z))
    cx_s = centerline_x(float(z + 1))
    return (
        cx_n - HALF_WIDTH,
        cx_s - HALF_WIDTH,
        cx_n + HALF_WIDTH,
        cx_s + HALF_WIDTH,
    )


def _allow_work_volume(wb: StudioWorkbench):
    """Allow safe overwriting of legacy Stalwar blocks/frames strictly below Y=87 (railway top Y=87..90 untouched)."""
    x0, x1, y0, _, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for y in range(y0, 87):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


def _smooth_wave(x: float, z: float, freq: float = 0.22, salt: int = 11) -> float:
    return (
        math.sin(x * freq + salt * 0.7) * math.cos(z * freq * 0.9 - salt * 0.4)
        + 0.45 * math.sin((x + z) * freq * 0.6 + salt)
    )


def pick_road_mat(x: int, z: int, *, inside: bool) -> str:
    """Coherent weathered road surface (organic curve blend, straight tire ruts, ZERO zebra striping)."""
    cx = centerline_x(z + 0.5)
    dist = abs((x + 0.5) - cx)
    w = _smooth_wave(x, z, freq=0.25, salt=37)
    w2 = _smooth_wave(x, z, freq=0.14, salt=91)
    h = det_hash(x, FLOOR_Y, z, salt=61)

    if not inside:
        # Smooth blend from outer gravel country road into cracked concrete portal apron
        dist_portal = min(abs(z - Z_NORTH_PORTAL), abs(z - Z_SOUTH_PORTAL))
        if dist_portal >= 7:
            if dist <= 2.4:
                return "gravel" if w > -0.35 else "cobblestone"
            return "gravel" if w2 > -0.2 else "mossy_cobblestone"
        if dist > HALF_WIDTH - 1.0:
            return "mossy_cobblestone" if w2 > 0.0 else "andesite"
        if z >= Z_SOUTH_PORTAL and abs(dist - 1.35) < 0.6:
            return "clay" if w > 0.05 else "cobblestone"
        return "cobblestone" if w > -0.15 else "stone"

    # Inside tunnel bore: damp drainage shoulders along outer edges
    if dist > HALF_WIDTH - 1.15:
        if w2 > 0.35:
            return "mossy_cobblestone"
        if w > -0.15:
            return "andesite"
        return "clay"

    # Curved North section (Z=3425..3443): organic weathered concrete/cobble mix (matching Svalka East Tunnel!)
    # Eliminates rasterized diagonal "zebra" stripes across integer columns
    if z <= 3443:
        if dist > HALF_WIDTH - 1.8 and w > 0.25:
            return "clay"
        if h < 0.44:
            return "cobblestone"
        if h < 0.78:
            return "stone"
        return "smooth_stone" if w2 > -0.1 else "mossy_cobblestone"

    # Smooth 2-block transition zone (Z=3444..3445) from curved cobble/stone into straight concrete tire tracks
    if z <= 3445:
        if abs(dist - 1.35) < 0.6:
            return "cobblestone" if w > -0.2 else "clay"
        return "stone" if h < 0.55 else "smooth_stone"

    # Straight South bore (Z=3446..3485): clean concrete carriageway + twin continuous tire wear ruts
    if abs(dist - 1.35) < 0.6:
        return "clay" if w2 > -0.25 else "cobblestone"
    if w > 0.48:
        return "cobblestone"
    if w2 < -0.45:
        return "stone"
    return "smooth_stone"


def pick_wall_mat(x: int, y: int, z: int, *, is_pilaster: bool) -> str:
    """Stratified weathered Soviet tunnel concrete wall (coherent weathered grays, ZERO quartz_block)."""
    if y == FEET_Y:
        return WALL_DAMP_MAT if _smooth_wave(x, z, 0.28, 19) > 0.45 else PLINTH_MAT
    if is_pilaster:
        return PILASTER_MAT
    if y == WALL_TOP_Y:
        return PILASTER_MAT if det_hash(x, y, z, 53) < 0.55 else WALL_MAIN_MAT
    # Organic vertical seepage streaks & dark concrete weathering (no jarring bright patches)
    seep = _smooth_wave(x * 0.6, z * 0.45, freq=0.35, salt=73)
    if seep > 0.68 and y <= FEET_Y + 2:
        return WALL_SEEP_MAT
    if seep < -0.72 and y == FEET_Y + 1:
        return WALL_DAMP_MAT
    # Horizontal concrete pour course variation
    if y == FEET_Y + 2:
        return WALL_ALT_MAT if _smooth_wave(x, z, 0.18, 29) > 0.1 else WALL_MAIN_MAT
    return WALL_MAIN_MAT if det_hash(x, y, z, 41) < 0.76 else WALL_ALT_MAT


def _is_cable_chase(x: int, z: int) -> bool:
    """Cells at Y=77 kept open through ribs/haunches so the portal-to-portal ceiling cable tray is unbroken."""
    # Simplified 2-turn ceiling spine strictly inside wide open coffer bays (Z=3438 and Z=3434, clear of ribs!)
    if 3438 <= z <= 3484 and x == -4273:
        return True
    if z == 3438 and -4273 <= x <= -4270:
        return True
    if 3434 <= z <= 3438 and x == -4270:
        return True
    if z == 3434 and -4270 <= x <= -4267:
        return True
    if 3426 <= z <= 3434 and x == -4267:
        return True
    # Transverse ceiling feeders tying the West wall conduit into the ceiling tray at Z=3444, Z=3462 & Z=3484
    if z in (3444, 3462, 3484) and -4277 <= x <= -4273:
        return True
    return False


# =============================================================================
# 1. PURGE LEGACY STALWAR BLOCKS & BUILD FULL 61 m CURVING CONCRETE BORE
# =============================================================================

def build_tunnel_bore(wb: StudioWorkbench):
    """Carve and line the entire 61 m curving tunnel bore (Z=3425..3485) at exact road Y=71."""
    # First purge all legacy Stalwar quartz_block & smooth_stone_slab across the entire ownership corridor
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(FEET_Y, 82):
                nm = wb.name((x, y, z))
                if nm in ("minecraft:quartz_block", "minecraft:smooth_stone_slab", "minecraft:cobweb"):
                    wb.set_block(x, y, z, "air")

    for z in range(Z_NORTH_PORTAL, Z_SOUTH_PORTAL + 1):
        xl_n, xl_s, xr_n, xr_s = wall_edges(z)
        is_rib = z in RIB_ZS

        # Exact integer cell bounds for diagonal/straight lining
        # Cells strictly west of floor(min(xl_n, xl_s)) are behind the west lining wall
        min_xl = min(xl_n, xl_s)
        max_xl = max(xl_n, xl_s)
        min_xr = min(xr_n, xr_s)
        max_xr = max(xr_n, xr_s)

        solid_west_x = math.floor(min_xl) - 1
        solid_east_x = math.ceil(max_xr)
        # First & last fully open interior cells (100% air at Y=72..76)
        open_x0 = math.ceil(max_xl)
        open_x1 = math.floor(min_xr) - 1

        # Ensure solid rock/concrete backing outside lining so ZERO stray Stalwar caves remain
        for bx in range(solid_west_x - 3, solid_east_x + 4):
            if not (ALLOWED_BOUNDS[0] <= bx <= ALLOWED_BOUNDS[1]):
                continue
            if bx < solid_west_x or bx > solid_east_x:
                # Don't fill inside the electrical alcove or open exterior hillside air near portals
                if Z_NORTH_PORTAL + 2 <= z <= Z_SOUTH_PORTAL - 2:
                    if ALCOVE_Z0 - 1 <= z <= ALCOVE_Z1 + 1 and ALCOVE_X0 - 1 <= bx <= ALCOVE_X1:
                        continue
                    for y in range(FEET_Y, ROOF_Y + 1):
                        if wb.name((bx, y, z)) in AIR:
                            wb.set_block(bx, y, z, BACKING_MAT)

        # Sub-floor foundation (Y=70) & Flush Road Surface (Y=71)
        for x in range(solid_west_x, solid_east_x + 1):
            wb.set_block(x, FLOOR_Y - 1, z, BACKING_MAT)
            if solid_west_x < x < solid_east_x:
                wb.set_block(x, FLOOR_Y, z, pick_road_mat(x, z, inside=True))
            else:
                wb.set_block(x, FLOOR_Y, z, BACKING_MAT)

        # Clear interior cavity Y=72..77 and build solid concrete roof slab at Y=78
        for x in range(solid_west_x, solid_east_x + 1):
            for y in range(FEET_Y, VAULT_Y + 1):
                wb.set_block(x, y, z, "air")
            # Roof soffit at Y=78 (coherent precast Soviet coffered ceiling bays between ribs — ZERO checkerboard!)
            near_rib = any(abs(z - rz) <= 1 for rz in RIB_ZS)
            if open_x0 + 2 <= x <= open_x1 - 2 and not near_rib:
                wb.set_block(x, ROOF_Y, z, COFFER_MAT)
            else:
                wb.set_block(x, ROOF_Y, z, VAULT_CROWN_MAT)
            # Ensure solid backing at Y=79 above interior bore (except right at portal faces where parapet sits)
            if Z_NORTH_PORTAL + 2 <= z <= Z_SOUTH_PORTAL - 2 and wb.name((x, ROOF_Y + 1, z)) in AIR:
                wb.set_block(x, ROOF_Y + 1, z, BACKING_MAT)

        # Solid outer concrete lining walls (Y=72..78)
        for y in range(FEET_Y, ROOF_Y + 1):
            wb.set_block(solid_west_x, y, z, pick_wall_mat(solid_west_x, y, z, is_pilaster=is_rib))
            wb.set_block(solid_east_x, y, z, pick_wall_mat(solid_east_x, y, z, is_pilaster=is_rib))
            # Seal 1 block directly behind walls if air (away from portals)
            if Z_NORTH_PORTAL + 1 <= z <= Z_SOUTH_PORTAL - 1:
                for bx in (solid_west_x - 1, solid_east_x + 1):
                    if wb.in_bounds((bx, y, z)) and wb.name((bx, y, z)) in AIR:
                        wb.set_block(bx, y, z, BACKING_MAT)

        # Smooth multi-cell FramedBlocks curved walls along West & East edges (Y=72..76)
        # Left (West) wall: solid on -X, inside face points +X (face="east": (TS, BS, BN, TN))
        for x in range(solid_west_x + 1, open_x0):
            dn = max(0, min(16, round((xl_n - x) * 16)))
            ds = max(0, min(16, round((xl_s - x) * 16)))
            if dn == 16 and ds == 16:
                for y in range(FEET_Y, WALL_TOP_Y + 1):
                    wb.set_block(x, y, z, pick_wall_mat(x, y, z, is_pilaster=is_rib))
            elif max(dn, ds) > 0:
                for y in range(FEET_Y, WALL_TOP_Y + 1):
                    mat = pick_wall_mat(x, y, z, is_pilaster=is_rib)
                    wb.put_collapsible((x, y, z), mat, "east", (ds, ds, dn, dn))

        # Right (East) wall: solid on +X, inside face points -X (face="west": (TN, BN, BS, TS))
        for x in range(open_x1 + 1, solid_east_x):
            dn = max(0, min(16, round(((x + 1) - xr_n) * 16)))
            ds = max(0, min(16, round(((x + 1) - xr_s) * 16)))
            if dn == 16 and ds == 16:
                for y in range(FEET_Y, WALL_TOP_Y + 1):
                    wb.set_block(x, y, z, pick_wall_mat(x, y, z, is_pilaster=is_rib))
            elif max(dn, ds) > 0:
                for y in range(FEET_Y, WALL_TOP_Y + 1):
                    mat = pick_wall_mat(x, y, z, is_pilaster=is_rib)
                    wb.put_collapsible((x, y, z), mat, "west", (dn, dn, ds, ds))

        # Solid arch spandrel backing at Y=77 above any curved wall cells (x < open_x0 or x > open_x1)
        for x in range(solid_west_x + 1, open_x0):
            wb.set_block(x, VAULT_Y, z, RIB_MAT if is_rib else WALL_MAIN_MAT)
        for x in range(open_x1 + 1, solid_east_x):
            wb.set_block(x, VAULT_Y, z, RIB_MAT if is_rib else WALL_MAIN_MAT)

        # 2-Stage Vaulted Concrete Arch & Monolithic Ribs at Y=77 (ZERO step seams!)
        # down (0): (SW, NW, NE, SE) — bottom at y = 1 - d/16
        arch_mat = RIB_MAT if is_rib else WALL_MAIN_MAT
        for x in range(open_x0, open_x1 + 1):
            if _is_cable_chase(x, z):
                # Keep 1-block recessed ceiling utility chase clear for unbroken cable tray
                continue
            if x == open_x0:
                wb.put_collapsible((x, VAULT_Y, z), arch_mat, "down", (16, 16, 10, 10))
            elif x == open_x0 + 1:
                depths = (10, 10, 8, 8) if is_rib else (10, 10, 0, 0)
                wb.put_collapsible((x, VAULT_Y, z), arch_mat, "down", depths)
            elif x == open_x1:
                wb.put_collapsible((x, VAULT_Y, z), arch_mat, "down", (10, 10, 16, 16))
            elif x == open_x1 - 1:
                depths = (8, 8, 10, 10) if is_rib else (0, 0, 10, 10)
                wb.put_collapsible((x, VAULT_Y, z), arch_mat, "down", depths)
            elif is_rib:
                wb.put_collapsible((x, VAULT_Y, z), RIB_MAT, "down", (8, 8, 8, 8))

    # Recessed drainage inspection manholes flush on West shoulder (between ribs, off tire tracks)
    for mz in (3434, 3447, 3466, 3478):
        cx = centerline_x(mz + 0.5)
        mx = math.ceil(cx - HALF_WIDTH)  # outer west shoulder cell
        wb.add_manhole(mx, FEET_Y, mz)


# =============================================================================
# 2. RECESSED ELECTRICAL SWITCHBAY ALCOVE (WEST WALL, Z=3457..3461)
# =============================================================================

def build_electrical_alcove(wb: StudioWorkbench):
    """Carve a realistic Soviet tunnel substation alcove into the straight West wall (Z=3457..3461)."""
    # Solid reinforced concrete enclosure shell
    for x in range(ALCOVE_X0 - 1, ALCOVE_X1 + 1):
        for z in range(ALCOVE_Z0 - 1, ALCOVE_Z1 + 2):
            wb.set_block(x, FLOOR_Y - 1, z, BACKING_MAT)
            wb.set_block(x, ALCOVE_CEIL_Y, z, WALL_MAIN_MAT)
            wb.set_block(x, ALCOVE_CEIL_Y + 1, z, BACKING_MAT)

    for z in range(ALCOVE_Z0 - 1, ALCOVE_Z1 + 2):
        for x in range(ALCOVE_X0 - 1, ALCOVE_X1 + 1):
            in_x = ALCOVE_X0 <= x <= ALCOVE_X1
            in_z = ALCOVE_Z0 <= z <= ALCOVE_Z1
            if in_x and in_z:
                # Floor: clean concrete bay with subtle hazard threshold at tunnel edge X=-4278
                if x == ALCOVE_X1:
                    wb.set_block(x, FLOOR_Y, z, "chiseled_stone_bricks")
                elif x == ALCOVE_X0:
                    wb.set_block(x, FLOOR_Y, z, "clay")
                else:
                    wb.set_block(x, FLOOR_Y, z, "smooth_stone")
                for y in range(FEET_Y, ALCOVE_CEIL_Y):
                    wb.set_block(x, y, z, "air")
                # Coffered concrete alcove ceiling at Y=76
                wb.set_block(x, ALCOVE_CEIL_Y, z, COFFER_MAT if x == ALCOVE_X0 + 1 else WALL_MAIN_MAT)
            else:
                # Solid concrete back & side walls of alcove
                wb.set_block(x, FLOOR_Y, z, BACKING_MAT)
                for y in range(FEET_Y, ALCOVE_CEIL_Y + 1):
                    if y == FEET_Y:
                        mat = PLINTH_MAT
                    elif x == ALCOVE_X1:
                        mat = PILASTER_MAT  # Heavy concrete portal jambs framing the alcove
                    else:
                        mat = WALL_ALT_MAT if y == FEET_Y + 2 else WALL_MAIN_MAT
                    wb.set_block(x, y, z, mat)

    # FramedBlocks chamfered portal arch header at alcove entrance (X=-4278, Y=75)
    wb.put_collapsible((ALCOVE_X1, ALCOVE_CEIL_Y - 1, ALCOVE_Z0), PILASTER_MAT, "down", (0, 16, 16, 0))
    wb.put_collapsible((ALCOVE_X1, ALCOVE_CEIL_Y - 1, ALCOVE_Z1), PILASTER_MAT, "down", (16, 0, 0, 16))
    for z in range(ALCOVE_Z0 + 1, ALCOVE_Z1):
        wb.put_collapsible((ALCOVE_X1, ALCOVE_CEIL_Y - 1, z), PILASTER_MAT, "down", (6, 6, 6, 6))

    # Clean heavy concrete jamb piers on tunnel-side alcove flanks + subtle hazard threshold strip
    wb.set_block(ALCOVE_X1, FLOOR_Y, ALCOVE_Z0, "emerald_ore")
    wb.set_block(ALCOVE_X1, FLOOR_Y, ALCOVE_Z1, "emerald_ore")

    # Embedded Soviet instrumentation, gauges & wall cable conduits inside alcove
    wb.add_wall_panel_bay((ALCOVE_X0 - 1, FEET_Y + 2, 3458), "east", "electric")
    wb.add_wall_panel_bay((ALCOVE_X0 - 1, FEET_Y + 2, 3460), "east", "gauges")
    wb.add_wall_vent((ALCOVE_X0 - 1, FEET_Y + 3, 3459), "east")
    wb.add_wall_cable_drop(ALCOVE_X0 - 1, 3457, FEET_Y + 1, ALCOVE_CEIL_Y - 1)
    wb.add_wall_cable_drop(ALCOVE_X0 - 1, 3461, FEET_Y + 1, ALCOVE_CEIL_Y - 1)


# =============================================================================
# 3. MONUMENTAL SOVIET PORTALS, FLARED 45° WINGWALLS & APPROACH ROADS
# =============================================================================

def _build_portal_and_wingwalls(
    wb: StudioWorkbench,
    *,
    portal_z: int,
    step_dir: int,          # -1 for North portal (extending North), +1 for South portal (extending South)
    wing_len: int = 7,
    road_end_z: int,
):
    """Build a monumental 2-block-thick concrete portal headwall, parapet, coping cap, and monolithic 45° wingwalls."""
    cx_p = centerline_x(float(portal_z))
    inner_x0 = math.ceil(cx_p - HALF_WIDTH)       # -4269 (North) / -4277 (South)
    inner_x1 = math.floor(cx_p + HALF_WIDTH) - 1  # -4261 (North) / -4269 (South)
    pier_w0, pier_w1 = inner_x0 - 2, inner_x0 - 1
    pier_e0, pier_e1 = inner_x1 + 1, inner_x1 + 2

    collar_zs = (portal_z, portal_z - step_dir)  # Outer & inner headwall collar (2 m thick)

    # 1. Monumental Portal Headwall Piers, Lintel Beam (Y=78), Retaining Parapet (Y=79) & Sloped Coping (Y=80)
    for cz in collar_zs:
        is_outer = (cz == portal_z)
        # Flanking heavy concrete piers (2 m wide each side)
        for px in (pier_w0, pier_w1, pier_e0, pier_e1):
            wb.set_block(px, FLOOR_Y - 1, cz, BACKING_MAT)
            wb.set_block(px, FLOOR_Y, cz, PLINTH_MAT)
            for y in range(FEET_Y, PARAPET_Y + 1):
                if y == FEET_Y:
                    mat = PLINTH_MAT
                elif y == ROOF_Y:
                    mat = WALL_MAIN_MAT
                elif is_outer and px in (pier_w1, pier_e0) and y == WALL_TOP_Y:
                    # Subtle Soviet tunnel clearance marker at inner arch shoulder
                    mat = "emerald_ore"
                else:
                    mat = PILASTER_MAT
                wb.set_block(px, y, cz, mat)

        # Heavy concrete lintel beam (Y=78) & retaining parapet wall (Y=79) across full portal width
        # Outer flank piers (pier_w0 & pier_e1) transition smoothly at 45° from parapet top (Y=80.0) into
        # the 1:1 wingwalls (Y=79.0->72.0) — eliminating protruding square parapet "ears"!
        for x in range(pier_w0, pier_e1 + 1):
            wb.set_block(x, ROOF_Y, cz, PILASTER_MAT if is_outer else WALL_MAIN_MAT)
            is_outer_ear = x in (pier_w0, pier_e1)
            if is_outer and is_outer_ear:
                # Continuous 45° slope (80.0->79.0) joining parapet top directly to wingwall s=1 (79.0->78.0)!
                ear_depths = (0, 16, 16, 0) if step_dir < 0 else (16, 0, 0, 16)
                wb.put_collapsible((x, PARAPET_Y, cz), PILASTER_MAT, "up", ear_depths)
                wb.set_block(x, COPING_Y, cz, "air")
            elif (not is_outer) and is_outer_ear:
                # Inner flank pier sits cleanly flush under hillside earth at Y=79 (no sticking-out ear at Y=80)
                wb.set_block(x, PARAPET_Y, cz, PILASTER_MAT)
            else:
                wb.set_block(x, PARAPET_Y, cz, WALL_MAIN_MAT if is_outer else PILASTER_MAT)
                # Sloped FramedBlocks concrete coping cap on top of central parapet (Y=80)
                if is_outer:
                    depths = (3, 7, 7, 3) if step_dir < 0 else (7, 3, 3, 7)
                    wb.put_collapsible((x, COPING_Y, cz), PILASTER_MAT, "up", depths)
                else:
                    wb.put_collapsible((x, COPING_Y, cz), WALL_MAIN_MAT, "up", (7, 7, 7, 7))

        # Ensure open sky directly above outer parapet coping cap
        if is_outer:
            for x in range(pier_w0, pier_e1 + 1):
                for y in range(COPING_Y + 1, 84):
                    if wb.name((x, y, cz)) in ("minecraft:quartz_block", "minecraft:dirt", "minecraft:grass_block", "framedblocks:framed_collapsible_block"):
                        wb.set_block(x, y, cz, "air")

    # 2. Monolithic 1:1 (45°) Sloped Retaining Wingwalls along OUTER pier lines (pier_w0 & pier_e1)!
    # Creates a crisp 11 m wide open approach funnel (pier_w1..pier_e0) with ZERO staircase steps!
    # Slope drops EXACTLY 1.0 block per meter: Y=79.0 at s=0 -> Y=72.0 at s=7 (16->0 per block, 0/16 step!).
    wx_left = pier_w0
    wx_right = pier_e1
    for s in range(1, wing_len + 1):
        wz = portal_z + step_dir * s
        cap_y = PARAPET_Y - s  # s=1 -> Y=78 (79.0->78.0), ..., s=7 -> Y=72 (73.0->72.0)

        # Level unobstructed flush 11 m wide approach roadway between wingwalls (Y=71, open sky above!)
        for x in range(wx_left + 1, wx_right):
            if wb.in_bounds((x, FLOOR_Y, wz)):
                wb.set_block(x, FLOOR_Y - 1, wz, BACKING_MAT)
                wb.set_block(x, FLOOR_Y, wz, pick_road_mat(x, wz, inside=False))
                for y in range(FEET_Y, 83):
                    if wb.name((x, y, wz)) not in AIR:
                        wb.set_block(x, y, wz, "air")

        # Continuous razor-smooth 45-deg sloped cap (up: NW, SW, SE, NE)
        # step_dir < 0 (North): South edge near portal = 16, North edge far = 0 -> (0, 16, 16, 0)
        # step_dir > 0 (South): North edge near portal = 16, South edge far = 0 -> (16, 0, 0, 16)
        cap_depths = (0, 16, 16, 0) if step_dir < 0 else (16, 0, 0, 16)

        for wx, out_dx in ((wx_left, -1), (wx_right, 1)):
            if not wb.in_bounds((wx, FLOOR_Y, wz)):
                continue
            wb.set_block(wx, FLOOR_Y - 1, wz, BACKING_MAT)
            wb.set_block(wx, FLOOR_Y, wz, PLINTH_MAT)
            for y in range(FEET_Y, cap_y):
                mat = PLINTH_MAT if y == FEET_Y else (PILASTER_MAT if (s % 2 == 1) else WALL_MAIN_MAT)
                wb.set_block(wx, y, wz, mat)
            if cap_y >= FEET_Y:
                wb.put_collapsible((wx, cap_y, wz), PILASTER_MAT, "up", cap_depths)
            # Clear air above the sloped 45° wingwall coping
            for y in range(cap_y + 1, 83):
                if wb.name((wx, y, wz)) not in AIR:
                    wb.set_block(wx, y, wz, "air")
            # Seal solid earth backing immediately behind the wingwall up to wall height
            bx = wx + out_dx
            if wb.in_bounds((bx, FLOOR_Y, wz)):
                for y in range(FLOOR_Y, cap_y):
                    if wb.name((bx, y, wz)) in AIR:
                        wb.set_block(bx, y, wz, "dirt" if y >= FEET_Y else BACKING_MAT)

    # 3. Open Exterior Approach Road Blending smoothly to ownership boundary (Y=71 flush!)
    z_start = portal_z + step_dir * (wing_len + 1)
    z_step = step_dir
    for z in range(z_start, road_end_z + z_step, z_step):
        cx = centerline_x(z + 0.5)
        rx0 = max(ALLOWED_BOUNDS[0] + 1, math.floor(cx - HALF_WIDTH - 0.5))
        rx1 = min(ALLOWED_BOUNDS[1] - 1, math.ceil(cx + HALF_WIDTH + 0.5))
        for x in range(rx0, rx1 + 1):
            wb.set_block(x, FLOOR_Y - 1, z, BACKING_MAT)
            wb.set_block(x, FLOOR_Y, z, pick_road_mat(x, z, inside=False))
            for y in range(FEET_Y, 79):
                if wb.name((x, y, z)) not in AIR:
                    wb.set_block(x, y, z, "air")


# =============================================================================
# 4. SINGLE-LAYER FRAMED_COLLAPSIBLE_BLOCK[GRASS_BLOCK] HILLSIDE BLENDING
# =============================================================================

def _exact_ground_height(wb: StudioWorkbench, x: int, z: int) -> tuple[float, str]:
    """Read current top terrain height (respecting existing FramedBlocks slopes) up to Y=86."""
    for y in range(86, 68, -1):
        nm = wb.name((x, y, z))
        if nm in AIR or nm in ("minecraft:fern", "minecraft:grass", "minecraft:tall_grass", "minecraft:dead_bush"):
            continue
        if nm == "framedblocks:framed_collapsible_block":
            be = wb.bes.get((x, y, z)) or wb.view.entities.get((x, y, z))
            if be and "offsets" in be:
                off = int(be["offsets"][1] if isinstance(be["offsets"], tuple) else be["offsets"])
                ds = [16 - ((off >> (5 * i)) & 31) for i in range(4)]
                return y + (sum(ds) / 64.0), nm
            return y + 0.5, nm
        return float(y + 1), nm
    return float(FLOOR_Y + 1), "minecraft:stone"


def _blend_hillside_zone(
    wb: StudioWorkbench,
    editable_cells: set[tuple[int, int]],
    pinned_heights: dict[tuple[int, int], float],
    *,
    max_y_cap: int = 85,
):
    """Single-layer vertex-height terrain solver (1 surface block per column, |ΔL|<=1, ZERO double grass/floats!)."""
    if not editable_cells:
        return

    # Collect all corner vertices (vx, vz) touching editable cells
    verts: set[tuple[int, int]] = set()
    for (x, z) in editable_cells:
        verts.update(((x, z), (x + 1, z), (x, z + 1), (x + 1, z + 1)))

    # Initialize vertices: pin vertices touching non-editable cells (or explicit pinned_heights)
    vh: dict[tuple[int, int], float] = {}
    free_verts: set[tuple[int, int]] = set()

    for v in verts:
        vx, vz = v
        adj_cells = ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz))
        all_editable = all(c in editable_cells for c in adj_cells)
        if v in pinned_heights:
            vh[v] = pinned_heights[v]
        elif not all_editable:
            # Sample fixed neighbor cell heights (anchor seamlessly onto existing untouched terrain/parapet!)
            hs = []
            for c in adj_cells:
                if c not in editable_cells:
                    h, nm = _exact_ground_height(wb, c[0], c[1])
                    if nm in ("minecraft:gray_wool", "minecraft:stone_bricks", "minecraft:magenta_wool"):
                        h = min(h, float(PARAPET_Y + 0.8))
                    hs.append(h)
            vh[v] = sum(hs) / len(hs) if hs else float(FLOOR_Y + 1)
        else:
            h, _ = _exact_ground_height(wb, vx, vz)
            vh[v] = h
            free_verts.add(v)

    # Harmonic Laplacian relaxation on free vertices for silky-smooth hillside contours
    for _ in range(55):
        for v in free_verts:
            vx, vz = v
            nbrs = [vh[(vx + dx, vz + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (vx + dx, vz + dz) in vh]
            if nbrs:
                vh[v] = 0.25 * vh[v] + 0.75 * (sum(nbrs) / len(nbrs))

    # Assign single integer block layer L per editable cell (|ΔL| <= 1 across neighbors)
    cell_layer: dict[tuple[int, int], int] = {}
    for (x, z) in editable_cells:
        h_avg = 0.25 * (vh[(x, z)] + vh[(x, z + 1)] + vh[(x + 1, z + 1)] + vh[(x + 1, z)])
        cell_layer[(x, z)] = max(FLOOR_Y, min(max_y_cap, math.floor(h_avg)))

    for _ in range(25):
        changed = False
        for (x, z) in editable_cells:
            nbrs = [cell_layer[(x + dx, z + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in editable_cells]
            if not nbrs:
                continue
            lo = max(v - 1 for v in nbrs)
            hi = min(v + 1 for v in nbrs)
            if lo <= hi:
                nl = max(lo, min(hi, cell_layer[(x, z)]))
                if nl != cell_layer[(x, z)]:
                    cell_layer[(x, z)] = nl
                    changed = True
        if not changed:
            break

    # Clamp free vertices into exact valid intersection [max(L), min(L)+1] so ZERO multi-layer grass occurs!
    for v in free_verts:
        vx, vz = v
        ls = [cell_layer[c] for c in ((vx - 1, vz - 1), (vx, vz - 1), (vx, vz), (vx - 1, vz)) if c in editable_cells]
        lo = float(max(ls))
        hi = float(min(ls) + 1)
        if lo <= hi:
            vh[v] = max(lo, min(hi, vh[v]))

    # Write EXACTLY ONE surface block per column + solid dirt underneath (ZERO buried grass, ZERO floating Y=85!)
    for (x, z) in sorted(editable_cells):
        y_cell = cell_layer[(x, z)]
        d_nw = max(0, min(16, int(round((vh[(x, z)] - y_cell) * 16))))
        d_sw = max(0, min(16, int(round((vh[(x, z + 1)] - y_cell) * 16))))
        d_se = max(0, min(16, int(round((vh[(x + 1, z + 1)] - y_cell) * 16))))
        d_ne = max(0, min(16, int(round((vh[(x + 1, z)] - y_cell) * 16))))
        if max(d_nw, d_sw, d_se, d_ne) == 0:
            y_cell -= 1
            d_nw = d_sw = d_se = d_ne = 16

        # Never puncture the tunnel roof slab below Y=79 directly over the tunnel bore!
        cx_z = centerline_x(z + 0.5)
        over_bore = (Z_NORTH_PORTAL <= z <= Z_SOUTH_PORTAL) and (cx_z - HALF_WIDTH - 1.5 <= x + 0.5 <= cx_z + HALF_WIDTH + 1.5)
        min_dirt_y = ROOF_Y + 1 if over_bore else FLOOR_Y
        if y_cell < min_dirt_y:
            y_cell = min_dirt_y
            d_nw = d_sw = d_se = d_ne = max(2, max(d_nw, d_sw, d_se, d_ne))

        # Solid dirt foundation underneath surface block (backfills any old quartz pits & removes buried grass!)
        for y in range(min_dirt_y, y_cell):
            if wb.in_bounds((x, y, z)):
                cur = wb.name((x, y, z))
                if cur not in ("minecraft:gray_wool", "minecraft:stone_bricks", "minecraft:magenta_wool", "minecraft:andesite"):
                    wb.set_block(x, y, z, "dirt")

        # Single-layer surface block (grass_block camo, rot_split=False)
        if wb.in_bounds((x, y_cell, z)):
            if (d_nw, d_sw, d_se, d_ne) == (16, 16, 16, 16):
                wb.set_block(x, y_cell, z, "grass_block", snowy="false")
            else:
                wb.put_collapsible(
                    (x, y_cell, z), "grass_block", "up", (d_nw, d_sw, d_se, d_ne),
                    rot_split=False, camo_props={"snowy": "false"},
                )

        # Clear ALL stray legacy terrain/framed blocks strictly above y_cell up to Y=86 (ZERO floating Y=85!)
        for y in range(y_cell + 1, 87):
            if wb.in_bounds((x, y, z)):
                cur = wb.name((x, y, z))
                if cur in ("minecraft:grass_block", "minecraft:dirt", "minecraft:gravel", "minecraft:sand",
                           "minecraft:quartz_block", "framedblocks:framed_collapsible_block"):
                    wb.set_block(x, y, z, "air")


def blend_portal_hillsides(wb: StudioWorkbench) -> set[tuple[int, int]]:
    """Seamlessly blend hillside grass slopes onto BOTH portal parapets, cheeks, and monolithic 45° wingwalls."""
    blended_cols: set[tuple[int, int]] = set()

    # --- A. NORTH PORTAL HILLSIDE BLEND (Z=3418..3431, max_y_cap=85 -> ZERO floating Y=85 blocks!) ---
    # Wingwalls sit at wx_left=-4271 and wx_right=-4259 from Z=3424 down to Z=3418 (1:1 slope 79.0->72.0).
    north_cells: set[tuple[int, int]] = set()
    north_pins: dict[tuple[int, int], float] = {}

    # 1. Slope over North tunnel roof behind parapet up to Z=3431 (stitching cleanly into Y=85..86 hillside!)
    for z in range(3427, 3432):
        for x in range(-4276, -4254):
            north_cells.add((x, z))
    for x in range(-4272, -4258):
        north_pins[(x, 3427)] = 79.8

    # 2. Wide natural earth berms hugging BOTH North 45° wingwalls (Z=3418..3424)
    wx_l_n, wx_r_n = -4271, -4259
    for s in range(1, 8):
        wz = Z_NORTH_PORTAL - s
        h_s = float(PARAPET_Y - (s - 1))  # south vertex height along 1:1 wingwall
        h_n = float(PARAPET_Y - s)        # north vertex height along 1:1 wingwall
        # East berm shoulder (X=-4258..-4254)
        for x in range(wx_r_n + 1, -4254):
            north_cells.add((x, wz))
        north_pins[(wx_r_n + 1, wz)] = max(72.0, h_n)
        north_pins[(wx_r_n + 1, wz + 1)] = max(72.0, h_s)
        # Wide West embankment slope (X=-4284..-4272, 3-4 blocks wider smooth grass blend!)
        for x in range(-4284, wx_l_n):
            north_cells.add((x, wz))
        north_pins[(wx_l_n, wz)] = max(72.0, h_n)
        north_pins[(wx_l_n, wz + 1)] = max(72.0, h_s)

    # 3. Portal collar flanks (Z=3425..3426) on BOTH West (X=-4284..-4272) AND East (X=-4258..-4254)!
    for z in (3425, 3426):
        for x in range(-4258, -4254):
            north_cells.add((x, z))
        north_pins[(-4258, z)] = 79.6 if z == 3426 else 79.0
        north_pins[(-4258, z + 1)] = 79.9 if z == 3426 else 79.6
        for x in range(-4284, wx_l_n):
            north_cells.add((x, z))
        north_pins[(wx_l_n, z)] = 79.6 if z == 3426 else 79.0
        north_pins[(wx_l_n, z + 1)] = 79.9 if z == 3426 else 79.6

    _blend_hillside_zone(wb, north_cells, north_pins, max_y_cap=85)
    blended_cols |= north_cells

    # --- B. SOUTH PORTAL HILLSIDE BLEND (Z=3480..3492, INCLUDING Z=3484..3485 portal cheeks!) ---
    # Including Z=3484..3485 flanks completely backfills the (-4266, 72..76, 3485) pit & SW (-4280, 76, 3485) dip!
    south_cells: set[tuple[int, int]] = set()
    south_pins: dict[tuple[int, int], float] = {}

    # 1. Slope over South tunnel roof behind parapet (Z=3480..3483, X=-4283..-4261)
    for z in range(3480, 3484):
        for x in range(-4283, -4261):
            south_cells.add((x, z))
    for x in range(-4280, -4266):
        south_pins[(x, 3484)] = 79.8

    # 2. Portal collar cheeks (Z=3484..3485) on BOTH West (X=-4285..-4280) AND East (X=-4266..-4261)!
    wx_l_s, wx_r_s = -4279, -4267
    for z in (3484, 3485):
        for x in range(-4285, wx_l_s):
            south_cells.add((x, z))
        south_pins[(wx_l_s, z)] = 79.8 if z == 3484 else 79.6
        south_pins[(wx_l_s, z + 1)] = 79.6 if z == 3484 else 79.0
        for x in range(wx_r_s + 1, -4260):
            south_cells.add((x, z))
        south_pins[(wx_r_s + 1, z)] = 79.8 if z == 3484 else 79.6
        south_pins[(wx_r_s + 1, z + 1)] = 79.6 if z == 3484 else 79.0

    # 3. Earth slopes hugging both South 45° wingwalls (Z=3486..3492)
    for s in range(1, 8):
        wz = Z_SOUTH_PORTAL + s
        h_n = float(PARAPET_Y - (s - 1))  # north vertex height along 1:1 wingwall
        h_s = float(PARAPET_Y - s)        # south vertex height along 1:1 wingwall
        for x in range(-4285, wx_l_s):
            south_cells.add((x, wz))
        south_pins[(wx_l_s, wz)] = max(72.0, h_n)
        south_pins[(wx_l_s, wz + 1)] = max(72.0, h_s)
        for x in range(wx_r_s + 1, -4260):
            south_cells.add((x, wz))
        south_pins[(wx_r_s + 1, wz)] = max(72.0, h_n)
        south_pins[(wx_r_s + 1, wz + 1)] = max(72.0, h_s)

    _blend_hillside_zone(wb, south_cells, south_pins, max_y_cap=84)
    blended_cols |= south_cells
    return blended_cols


# =============================================================================
# 5. CONTINUOUS ELECTRICAL CONDUIT & ATMOSPHERIC INDUSTRIAL LIGHTING
# =============================================================================

def build_electrical_network_and_lights(wb: StudioWorkbench):
    """Install ONE single 6-connected portal-to-portal raidpack:bunker_cable network & 11 coffer-centered deng_1 lamps."""
    # --- A. Main Ceiling Cable Tray (mount="ceiling", Y=77) under solid Y=78 roof slab ---
    # Clean 2-turn architectural route strictly inside open coffer bays (Z=3438 & Z=3434, ZERO jagged zigzag!)
    wb.route_bunker_cable((-4273, VAULT_Y, 3484), (-4273, VAULT_Y, 3438), mount="ceiling")
    wb.route_bunker_cable((-4272, VAULT_Y, 3438), (-4270, VAULT_Y, 3438), mount="ceiling")
    wb.route_bunker_cable((-4270, VAULT_Y, 3437), (-4270, VAULT_Y, 3434), mount="ceiling")
    wb.route_bunker_cable((-4269, VAULT_Y, 3434), (-4267, VAULT_Y, 3434), mount="ceiling")
    wb.route_bunker_cable((-4267, VAULT_Y, 3433), (-4267, VAULT_Y, 3426), mount="ceiling")

    # --- B. Unbroken West-Wall Armored Power Trunk at Y=76 (Z=3444..3484) + Ring Tie-Ins ---
    # Runs straight across the solid Y=76 concrete lintel above the electrical alcove — ZERO broken ends!
    wb.route_bunker_cable((-4277, 76, 3444), (-4277, 76, 3484), mount="wall_west")

    # Three vertical risers (Z=3444, Z=3462, Z=3484) tying West-wall trunk into the Y=77 ceiling tray
    # (Z=3484 closes the South Portal end cleanly into the ceiling tray — ZERO bare wall end!)
    for rz in (3444, 3462, 3484):
        wb.set_block(-4277, VAULT_Y, rz, "raidpack:bunker_cable", axis="y", mount="wall_west")
        wb.features["bunker_cables"] += 1
        wb.route_bunker_cable((-4276, VAULT_Y, rz), (-4274, VAULT_Y, rz), mount="ceiling")

    # --- C. Continuous Switchbay Alcove Ring Circuit (dian_xiang_6 & dian_xiang_5 -> Dual Wall Sleeves -> Trunk!) ---
    # 1. Back-wall horizontal bus directly atop dian_xiang_5 (Z=3457), dian_xiang_6 (Z=3459) & battery (Z=3461)
    wb.route_bunker_cable((-4280, 74, 3457), (-4280, 74, 3461), mount="wall_west")

    # 2. North Alcove Feeder Sleeve (Z=3457, backed by solid Z=3456 north alcove wall at EVERY block!)
    wb.set_block(-4280, 75, 3457, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4279, 75, 3457, "raidpack:bunker_cable", axis="x", mount="wall_north")
    wb.set_block(-4279, 76, 3457, "raidpack:bunker_cable", axis="y", mount="wall_north")  # sleeve through alcove ceiling
    wb.set_block(-4278, 76, 3457, "raidpack:bunker_cable", axis="x", mount="wall_north")  # sleeve through tunnel lintel
    # At (-4277, 76, 3457) update mount to "ceiling" (solid Y=77 arch haunch above) since X=-4278 is now the cable sleeve!
    wb.set_block(-4277, 76, 3457, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.features["bunker_cables"] += 4

    # 3. South Alcove Feeder Sleeve (Z=3461, backed by solid Z=3462 south alcove wall at EVERY block!)
    wb.set_block(-4280, 75, 3461, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4279, 75, 3461, "raidpack:bunker_cable", axis="x", mount="wall_south")
    wb.set_block(-4279, 76, 3461, "raidpack:bunker_cable", axis="y", mount="wall_south")  # sleeve through alcove ceiling
    wb.set_block(-4278, 76, 3461, "raidpack:bunker_cable", axis="x", mount="wall_south")  # sleeve through tunnel lintel
    wb.set_block(-4277, 76, 3461, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.features["bunker_cables"] += 4

    # --- D. Industrial Ceiling Fluorescent Lamps (zcraft_decorations:deng_1) ---
    # EVERY SINGLE LAMP sits centered directly under a solid 16/16 purple_glazed_terracotta coffered bay!
    lamp_specs = [
        ((-4265, VAULT_Y, 3428), "east", "Светильник северного портала"),
        ((-4268, VAULT_Y, 3433), "east", "Светильник северного поворота 1"),
        ((-4272, VAULT_Y, 3440), "east", "Светильник северного поворота 2"),
        ((-4272, VAULT_Y, 3446), "east", "Светильник среднего участка (север)"),
        ((-4272, VAULT_Y, 3452), "east", "Светильник подхода к щитовой"),
        ((-4279, ALCOVE_CEIL_Y - 1, 3459), "east", "Рабочий светильник электрощитовой"),
        ((-4272, VAULT_Y, 3459), "east", "Светильник напротив электрощитовой"),
        ((-4272, VAULT_Y, 3466), "east", "Светильник среднего участка (юг)"),
        ((-4272, VAULT_Y, 3472), "east", "Светильник у ремонтного поста"),
        ((-4272, VAULT_Y, 3477), "east", "Светильник южного участка"),
        ((-4272, VAULT_Y, 3482), "east", "Светильник южного портала"),
    ]
    for pos, fac, role in lamp_specs:
        ceil_blk = wb.name((pos[0], pos[1] + 1, pos[2]))
        assert ceil_blk == "minecraft:purple_glazed_terracotta", (
            f"Lamp {pos} ({role}) not centered under coffered ceiling bay (found {ceil_blk})"
        )
        ok = wb.place_prop("deng_1", pos, fac, role=role, group="Освещение тоннеля", allow_floating=True)
        assert ok, f"CRITICAL LIGHT FAILED TO LAND: deng_1 at {pos} ({role})"


# =============================================================================
# 6. ELECTRA TUNNEL STORYTELLING PROPS & FLOOR CLUTTER (STRICTLY ON SHOULDERS!)
# =============================================================================

def dress_tunnel_props(wb: StudioWorkbench) -> list[str]:
    """Place grounded S.T.A.L.K.E.R. storytelling vignettes strictly in alcove & outer shoulders."""
    critical_placed: list[str] = []

    def must_place(solver, pid, pos, desired_front="west", *, raw_facing=None, role="", group="", require_front_clear=True):
        item = solver.try_place_exact(
            pid, pos, desired_front=desired_front, raw_facing=raw_facing,
            role=role, group=group, require_front_clear=require_front_clear,
        )
        assert item is not None, (
            f"CRITICAL PROP FAILED TO LAND: {pid} at {pos} (front={desired_front}, raw={raw_facing}) -> "
            f"rejected={solver.rejected[-1] if solver.rejected else 'unknown'}"
        )
        critical_placed.append(f"{pid}@{pos}")
        return item

    with wb.create_solver() as solver:
        # HARD RESERVATION: Continuous 4.5 m clear vehicular roadway through ENTIRE 83 m corridor!
        for z in range(Z_ROAD_NORTH, Z_ROAD_SOUTH + 1):
            cx = centerline_x(z + 0.5)
            solver.reserve_box(cx - 2.2, float(FEET_Y), float(z), cx + 2.2, float(FEET_Y + 4), float(z + 1), label="main_vehicle_lane")

        # --- VIGNETTE 1: Recessed Electrical Switchbay Alcove (Z=3457..3461, X=-4280..-4278) ---
        # Keep X=-4279..-4278 completely 2-block-wide walkable inside the alcove (ZERO NARROW_PINCH!)
        must_place(solver, "dian_xiang_6", (-4280, FEET_Y, 3459), desired_front="east",
                   role="Главный силовой распредшкаф тоннеля", group="Электрощитовая")
        must_place(solver, "dian_xiang_5", (-4280, FEET_Y, 3457), desired_front="east",
                   role="Шкаф релейной автоматики", group="Электрощитовая")
        must_place(solver, "sfz_dianping", (-4280, FEET_Y, 3461), desired_front="east",
                   role="Резервный промышленный аккумулятор", group="Электрощитовая")
        must_place(solver, "sfz_gongjuxiang", (-4279, FEET_Y, 3461), desired_front="north",
                   role="Ящик инструмента электрика", group="Электрощитовая")
        # Stepladder positioned right under the West-wall vertical cable riser outside the alcove (Z=3463)!
        must_place(solver, "ti_zi_1", (-4277, FEET_Y, 3463), raw_facing="east",
                   role="Стремянка под кабельным стояком", group="Электрощитовая", require_front_clear=False)

        # --- VIGNETTE 2: Abandoned Soviet Tunnel Maintenance Post (South-Mid East Shoulder, Z=3470..3477) ---
        # Neutral weathered Soviet industrial gear ONLY (ZERO Chinese-text props like di_niu_1!)
        must_place(solver, "sfz_cangkuxiangzi", (-4269, FEET_Y, 3471), desired_front="west",
                   role="Ящик ремонтных запчастей бригады", group="Ремонтная бригада")
        must_place(solver, "sfz_duidiepeijianxiang", (-4270, FEET_Y, 3473), desired_front="west",
                   role="Стопка ящиков с арматурой", group="Ремонтная бригада")
        must_place(solver, "sfz_fadianji", (-4269, FEET_Y, 3476), desired_front="west",
                   role="Аварийный дизель-генератор бригады", group="Ремонтная бригада")
        must_place(solver, "sfz_dishangdeqiyoutong", (-4269, FEET_Y, 3474), desired_front="west",
                   role="Канистра с соляркой", group="Ремонтная бригада")
        must_place(solver, "sfz_youtong", (-4277, FEET_Y, 3474), desired_front="east",
                   role="Масляная бочка у западной стены", group="Ремонтная бригада")
        must_place(solver, "sfz_gongjuxiang", (-4277, FEET_Y, 3472), desired_front="east",
                   role="Инструмент ремонтника на обочине", group="Ремонтная бригада")

        # --- VIGNETTE 3: Fallen Rookie Stalker Artifact-Hunter Clue (Mid-North East Shoulder, Z=3444..3449) ---
        must_place(solver, "sfz_siren_1", (-4270, FEET_Y, 3447), raw_facing="south",
                   role="Погибший в Электре сталкер", group="След сталкера", require_front_clear=False)
        must_place(solver, "sfz_lvsebeibao", (-4269, FEET_Y, 3445), desired_front="west",
                   role="Брошенный рюкзак сталкера", group="След сталкера")
        must_place(solver, "sfz_dakaideyiliaoxiang", (-4270, FEET_Y, 3444), desired_front="west",
                   role="Раскрытая аптечка на бетоне", group="След сталкера", require_front_clear=False)
        must_place(solver, "sfz_shouyinji", (-4269, FEET_Y, 3444), desired_front="west",
                   role="Обронённый приёмник/детектор", group="След сталкера", require_front_clear=False)

        # --- VIGNETTE 4: North Curve Utility Pipes, Spools & Crates (Curve & Straight Shoulders) ---
        must_place(solver, "sfz_shuiniguan", (-4262, FEET_Y, 3428), raw_facing="north",
                   role="Бетонная дренажная секция", group="Склад путевых работ")
        must_place(solver, "sfz_gangguandui", (-4269, FEET_Y, 3429), raw_facing="east",
                   role="Связка стальных кабельных труб", group="Склад путевых работ")
        must_place(solver, "sfz_youtong", (-4275, FEET_Y, 3439), desired_front="east",
                   role="Ржавая бочка на внешнем повороте", group="Склад путевых работ")
        must_place(solver, "sfz_heisebeibao", (-4275, FEET_Y, 3438), desired_front="east",
                   role="Забытая сумка ремонтника на повороте", group="Склад путевых работ")
        must_place(solver, "sfz_cangkuxiangzi", (-4277, FEET_Y, 3449), desired_front="east",
                   role="Ящик с изоляторами и арматурой", group="Склад путевых работ")
        must_place(solver, "sfz_duidiepeijianxiang", (-4276, FEET_Y, 3452), desired_front="east",
                   role="Стопка ящиков с деталями", group="Склад путевых работ")
        must_place(solver, "sfz_youtong", (-4269, FEET_Y, 3463), desired_front="west",
                   role="Ржавая бочка у восточной стены", group="Склад путевых работ")
        must_place(solver, "sfz_dianping", (-4277, FEET_Y, 3465), desired_front="east",
                   role="Снятый аккумулятор у стока", group="Склад путевых работ")

        # --- VIGNETTE 5: Portal Approach Barriers & Hazard Markers (Inside 11 m Wingwall Funnels!) ---
        # South Portal funnel (X=-4278..-4268 between straight 45° wingwalls -4279 & -4267!)
        must_place(solver, "conwallblocker_2", (-4277, FEET_Y, 3488), raw_facing="east",
                   role="Бетонный отбойник южного портала", group="Южный портал")
        must_place(solver, "sfz_luzhang", (-4269, FEET_Y, 3489), raw_facing="north",
                   role="Предупредительное дорожное ограждение (юг)", group="Южный портал")

        # North Portal funnel (X=-4270..-4260 between straight 45° wingwalls -4271 & -4259!)
        must_place(solver, "conwallblocker_2", (-4261, FEET_Y, 3421), raw_facing="east",
                   role="Бетонный отбойник северного портала", group="Северный портал")
        must_place(solver, "sfz_luzhang", (-4270, FEET_Y, 3421), raw_facing="north",
                   role="Предупредительное дорожное ограждение (север)", group="Северный портал")

        # --- FLOOR CLUTTER & WEATHERED SPALL / DEBRIS CLUSTERS (Section 8 interior-layout.md) ---
        # Linked to real sources (switchbay work, fallen stalker, repair rig, weathered vault joints, portals)
        clutter_clusters = [
            (["sfz_sanluodebaozhi", "sfz_laji_5"], (-4278, FEET_Y, 3460), 2, 701, "Электрощитовая"),
            (["sfz_shuipinglaji", "sfz_dishangguantou_1", "sfz_laji_4"], (-4270, FEET_Y, 3444), 2, 702, "След сталкера"),
            (["sfz_dishangsanluodezhuantou", "sfz_laji_5", "sfz_dishangsanluodemuban"], (-4270, FEET_Y, 3470), 2, 703, "Ремонтная бригада"),
            (["sfz_dishanganluodeshitouzuan", "sfz_laji_4"], (-4276, FEET_Y, 3453), 2, 704, "Склад путевых работ"),
            (["sfz_dishangsanluodezhuantou", "sfz_laji_4"], (-4263, FEET_Y, 3429), 2, 705, "Северный поворот"),
            (["sfz_dishangsanluodezhuantou", "sfz_laji_5", "sfz_shuipinglaji"], (-4277, FEET_Y, 3486), 2, 706, "Южный портал"),
            (["sfz_dishanganluodeshitouzuan", "sfz_laji_4"], (-4269, FEET_Y, 3423), 2, 707, "Северный портал"),
        ]
        clutter_total = 0
        for pids, center, rad, seed, grp in clutter_clusters:
            placed = solver.place_floor_clutter_cluster(pids, center, radius=rad, seed=seed, group=grp)
            clutter_total += len(placed)
        assert clutter_total >= 10, f"Too few floor clutter props landed: {clutter_total}"
        wb.notes.append(f"critical_props={len(critical_placed)}, floor_clutter={clutter_total}")

    return critical_placed


# =============================================================================
# 7. HARD ENGINEERING INVARIANTS ASSERTION
# =============================================================================

def assert_engineering_invariants(wb: StudioWorkbench, blended_cols: set[tuple[int, int]]):
    """Fail immediately if road continuity, 1x1 pits, floating/double grass, cables, or lights violate spec."""
    from collections import deque

    # 1. All edits strictly within disjoint ownership bounds
    for p in wb.edits:
        assert wb.in_bounds(p), f"Edit outside ownership bounds: {p}"

    # 2. Continuous unobstructed >=4-5 m wide × 4 m tall vehicle lane from Z=3417 to Z=3497 at Y=71/72!
    for z in range(Z_ROAD_NORTH + 1, Z_ROAD_SOUTH):
        cx = centerline_x(z + 0.5)
        lx0 = math.floor(cx - 2.3)
        lx1 = math.ceil(cx + 2.3) - 1
        assert lx1 - lx0 + 1 >= 4, f"Vehicle lane narrowed below 4 m at Z={z}: {lx0}..{lx1}"
        for x in range(lx0, lx1 + 1):
            flr = wb.name((x, FLOOR_Y, z))
            assert flr not in AIR and flr != "minecraft:water", f"Missing road floor at {(x, FLOOR_Y, z)}: {flr}"
            for y in range(FEET_Y, FEET_Y + 4):
                nm = wb.name((x, y, z))
                assert nm in AIR, f"Roadway obstruction at {(x, y, z)}: {nm}"

    # 3. ZERO legacy Stalwar quartz_block / smooth_stone_slab / grass_block / cobweb inside tunnel bore!
    banned_inside = {
        "minecraft:quartz_block", "minecraft:smooth_stone_slab", "minecraft:grass_block",
        "minecraft:cobweb", "minecraft:oak_fence", "minecraft:emerald_block",
    }
    for z in range(Z_NORTH_PORTAL, Z_SOUTH_PORTAL + 1):
        cx = centerline_x(z + 0.5)
        for x in range(math.floor(cx - HALF_WIDTH) - 1, math.ceil(cx + HALF_WIDTH) + 1):
            for y in range(FLOOR_Y, ROOF_Y + 1):
                nm = wb.name((x, y, z))
                assert nm not in banned_inside, f"Legacy banned block {nm} left inside tunnel at {(x, y, z)}"

    # 4. ZERO 1x1 vertical fall pits (depth >= 2 surrounded on all 4 sides) across ENTIRE ownership bbox!
    bx0, bx1, _, _, bz0, bz1 = ALLOWED_BOUNDS
    for x in range(bx0 + 1, bx1):
        for z in range(bz0 + 1, bz1):
            for y in range(FLOOR_Y, 84):
                if wb.name((x, y, z)) in AIR and wb.name((x, y - 1, z)) not in AIR:
                    if all(
                        wb.name((x + dx, y, z + dz)) not in AIR and wb.name((x + dx, y + 1, z + dz)) not in AIR
                        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                    ):
                        raise AssertionError(f"1x1 vertical fall-trap pit detected at {(x, y, z)}!")

    # 5. Single-layer grass & ZERO floating terrain blocks across all blended hillside columns!
    for (x, z) in blended_cols:
        grass_ys = []
        for y in range(FLOOR_Y, 87):
            nm = wb.name((x, y, z))
            if nm == "minecraft:grass_block":
                grass_ys.append(y)
            elif nm == "framedblocks:framed_collapsible_block":
                be = wb.bes.get((x, y, z)) or wb.view.entities.get((x, y, z))
                camo = ""
                if be and "camo" in be:
                    camo = get(get(be["camo"], "state", {}), "Name", "")
                if camo == "minecraft:grass_block":
                    grass_ys.append(y)
            if y >= 80 and nm not in AIR and wb.name((x, y - 1, z)) in AIR:
                raise AssertionError(f"Floating hillside block {nm} over air at {(x, y, z)}!")
        assert len(grass_ys) <= 1, f"Double-layer grass detected at {(x, z)}: Y={grass_ys}"

    # 6. Verify >= 10 deng_1 lamps, ZERO di_niu_1, and ONE single 6-connected bunker_cable graph (ZERO dead wall stubs!)
    lamps = sum(1 for p in wb.prop_log if p["id"] == "deng_1")
    assert lamps >= 10, f"Expected >= 10 deng_1 ceiling lamps, got {lamps}"
    assert all(p["id"] != "di_niu_1" for p in wb.prop_log), "Banned Chinese-text prop di_niu_1 found!"

    cables = {p for p, b in wb.edits.items() if get(b, "Name", "") == "raidpack:bunker_cable"}
    assert len(cables) >= 80, f"Expected >= 80 bunker_cable blocks, got {len(cables)}"
    # 6-neighbor BFS must reach 100% of all bunker_cable blocks from dian_xiang_6 back-wall bus (-4280, 74, 3459)!
    start = (-4280, 74, 3459)
    assert start in cables, f"Missing alcove switchgear cable anchor {start}"
    vis = {start}
    q = deque([start])
    while q:
        u = q.popleft()
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (u[0] + dx, u[1] + dy, u[2] + dz)
            if nb in cables and nb not in vis:
                vis.add(nb)
                q.append(nb)
    assert len(vis) == len(cables), f"Disconnected bunker_cable graph! Reached {len(vis)}/{len(cables)} from {start}"
    # Verify ZERO bare dead endpoints (only allowed deg-1 end is (-4267, 77, 3426) entering North Portal collar!)
    dead_ends = [
        u for u in sorted(cables)
        if sum(1 for d in ((1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1)) if (u[0]+d[0],u[1]+d[1],u[2]+d[2]) in cables) <= 1
        and u != (-4267, VAULT_Y, 3426)
    ]
    assert not dead_ends, f"Bare dead-end bunker_cable stubs detected: {dead_ends}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    _allow_work_volume(wb)
    build_tunnel_bore(wb)
    build_electrical_alcove(wb)
    _build_portal_and_wingwalls(
        wb, portal_z=Z_NORTH_PORTAL, step_dir=-1, wing_len=7, road_end_z=Z_ROAD_NORTH
    )
    _build_portal_and_wingwalls(
        wb, portal_z=Z_SOUTH_PORTAL, step_dir=1, wing_len=7, road_end_z=Z_ROAD_SOUTH
    )
    blended_cols = blend_portal_hillsides(wb)
    build_electrical_network_and_lights(wb)
    dress_tunnel_props(wb)
    assert_engineering_invariants(wb, blended_cols)
    return wb


# =============================================================================
# PREVIEW WORLD EXPORT & CLI
# =============================================================================

def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Write a standalone preview world (region/*.mca + project_y_zones.json) WITHOUT touching live world!"""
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

    # Copy neighboring region files covering +80 m wide context for aerial renders
    staged_names = {Path(raw).name for raw in paths}
    for rx in (-10, -9, -8):
        for rz in (5, 6, 7):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export dry-run preview world here (NEVER touches live world)")
    parser.add_argument("--verify", action="store_true", help="Run map_verify CI-gate on preview/plan")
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
                "tunnel_portals": {"north_z": Z_NORTH_PORTAL, "south_z": Z_SOUTH_PORTAL, "floor_y": FLOOR_Y, "feet_y": FEET_Y},
                "cells_changed": len(wb.edits),
                "block_entities": len(wb.bes),
                "features": dict(wb.features),
                "props_placed": len(wb.prop_log),
                "props_by_id": dict(sorted(prop_counts.items())),
                "notes": wb.notes,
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
        backup_prefix="projecty-cordon-electra-tunnel-",
        description="Wave 2 07A: Rebuild Cordon West Electra Tunnel (full 61 m curved bore, dual portals, alcove, lighting)",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
