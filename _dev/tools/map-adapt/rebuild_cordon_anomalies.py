"""Wave 2 Builder 10A: Arch-Anomaly 'Гиблый разлом' (Svalka Gornilo-Grade Tectonic Rift)
& Single Ecologist/Artifact-Hunter Field Observation Camp in Cordon (saves/projecty-world).

Benchmark quality: Svalka Gornilo (rebuild_svalka_gornilo.py) + StudioWorkbench / LayoutSolver v2.

STRICT DISJOINT OWNERSHIP BOUNDS (NEVER modified outside):
  X = -3960..-3824, Y = 64..106, Z = 3190..3285

SHARED SEAM CONTRACT WITH BUILDER 08B (NE Hamlet X=-4108..-3961):
  - Picks up Builder 08B's worn 2-3 m hunter's footpath cleanly at X = -3960, Z = 3262..3266
    (live elevation Y = 82, feet Y = 83; core Z=3263..3265 coarse_dirt, edges Z=3262,3266 podzol),
    winds southeast around the surviving giant spruce at (-3954, 3263) without cutting any giant
    pine, descends naturally into the SOLE Rift staging camp (X = -3925..-3913, Z = 3251..3263,
    Y = 79), and continues northeast as a faint scout track to the SW Rift rim lookout and down
    into the navigable SW ravine entry.

KEY ARCHITECTURAL & GEOLOGICAL FEATURES:
  1. Svalka Gornilo-Grade Single-Layer Tectonic Geology (2,000-3,200+ FramedBlocks, 100% HD STALKER_X256):
     - Preserves the actual undulating live Cordon meadow outside the Rift (ZERO 62 m flat shave!).
     - Replaces the legacy Stalwar mycelium/soul_sand dome with 3 asymmetric uplifted tectonic
       pressure ridges (+2.8..+5.0 m above ambient meadow) framing a dramatic 5.5-7.5 m deep
       multi-branch tectonic sinkhole and fractured core (11-12 m total vertical relief!).
     - Strict SINGLE-LAYER continuous FramedBlocks surface solver across BOTH grass backslopes
       (grass_block[snowy="false"]) AND rock fault faces (andesite, clay, stone, gravel,
       coarse_dirt, podzol, obsidian, netherrack, soul_sand, brown_terracotta, recessed deep
       magma_block stress seams — ZERO double-stacked terrace zebra bands, ZERO 16x16 vanilla
       basalt/blackstone/soul_soil!).
     - Two navigable 3 m gorges (Primary SW Ravine Entry + Secondary East Scree Ramp) guaranteeing
       100% bidirectional walkability & 0 ONE_WAY_DROP_TRAP across the entire rift.
  2. Coherent Soviet Geological Storytelling Inside the Rift:
     - Massive sheared-apart buried Soviet concrete drainage/utility collector pipe (5 m outer
       diameter FramedBlocks arched concrete shell with rusted steel flange collars and bent
       iron_bars rebar) torn clean in two and offset across the central obsidian/netherrack chasm.
     - Three uplifted, half-buried tilted monolithic concrete road/foundation slabs with bent
       iron_bars rebar protruding from their fractured chasm edges.
     - Half-buried concrete drain segments (sfz_shuiniguan, sfz_shuiniguan_1), rusted industrial &
       radiation specimen drums (sfz_youtong, sfz_fushetong), expedition crate/detector kit,
       scattered masonry rubble, and flush-grounded fallen charred spruce_wood deadwood trunks
       with tapered FramedBlocks splintered snags.
  3. EXACTLY ONE Ecologist / Artifact-Hunter Staging Camp (STRICTLY OUTSIDE R > 32 m!):
     - Positioned at X = -3925..-3913, Z = 3251..3263 (~41-50 m SW of Rift center -3875, 3238)
       on the natural Y = 79 terrace overlooking the SW canyon mouth (ZERO artificial oval cliff!).
     - Unified sleek Soviet Field Expedition Canopy (framed_post timber uprights + cohesive
       non-striped weathered cyan_concrete/cyan_terracotta sloped corrugated roof) sheltering
       BOTH the diesel generator (sfz_fadianji) + breaker panel (dian_xiang_5) AND the portable
       scientific analysis table (sfz_zmzhuozi + sfz_diannao + sfz_taidengai + sfz_dengzi), wired
       via an unbroken 6-block raidpack:bunker_cable run along the underside of the roof fascia
       straight to a slim framed_post steel Worklight Mast holding deng_1 floodlight + sfz_jingdeng
       red observation beacon!
     - Grounded Military Field Tent (sfz_militarytent), specimen containment barrel (sfz_fushetong),
       specimen transport crate (sfz_cangkuxiangzi), open medical case (sfz_dakaideyiliaoxiang),
       and EXACTLY ONE campfire (sfz_gouhuo) with realistic half-height FramedBlocks spruce_wood
       log benches & tasteful camp clutter.
  4. ZERO Sliced Floating Trees & Rich Natural Meadow Flora:
     - Connected-component BFS tree cleaner ensures zero floating leaves anywhere in our zone.
     - Organic meadow clusters of grass, tall_grass, fern, large_fern, dead_bush, podzol/coarse_dirt
       verges, and small weathered boulders planted strictly on solid full blocks.

Dry-run by default! Use --preview-dir <dir> [--verify] [--renders-dir <dir>] for isolated
testing. NEVER run --apply directly; coordinator applies approved scripts sequentially.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from datetime import datetime, timezone
import json
import math
from pathlib import Path
import shutil
import sys

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
REPO_ROOT = MAP_ADAPT.parents[2]
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT, framed_camo_state, framed_collapsible_depths  # noqa: E402

# =============================================================================
# STRICT DISJOINT OWNERSHIP & VERIFICATION CONSTANTS
# =============================================================================

ALLOWED_BOUNDS = (-3960, -3824, 64, 106, 3190, 3285)

# Verification bbox covers west seam footpath (-3960, 3264) -> sole camp -> SW ravine -> Rift core -> East ramp
VERIFY_BBOX = (-3960, -3836, 68, 96, 3202, 3274)

VERIFY_SPEC = {
    "entrances": [
        [-3959, 83, 3264],  # Real outside west hunter's footpath seam handoff from Builder 08B
        [-3842, 78, 3238],  # Real outside east meadow approach
    ],
    "targets": [
        [-3953, 82, 3268],  # Footpath winding south around giant spruce
        [-3938, 78, 3263],  # Meadow swale along footpath
        [-3920, 80, 3258],  # Sole Ecologist/Hunter Staging Camp central clearing
        [-3917, 80, 3259],  # Beside campfire hearth
        [-3918, 80, 3254],  # Under expedition canopy beside analysis table
        [-3898, 80, 3247],  # SW Rift Rim Lookout along scout track
        [-3888, 76, 3244],  # SW Navigable Ravine descent
        [-3876, 72, 3238],  # Deep Rift core floor between sheared concrete collector halves
        [-3875, 74, 3230],  # North sheared concrete collector apron & expedition crate
        [-3873, 73, 3244],  # South sheared concrete collector mouth
        [-3858, 76, 3239],  # East canyon scree ramp leading back out to east meadow
    ],
}

CX, CZ = -3875.0, 3238.0
CAMP_CENTER = (-3919.0, 3258.0)

POST = "framedblocks:framed_post"

CANONICAL_ZONES = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"
WORLD_ZONES = WORLD_DEFAULT / "raidpack_zones.json"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:snow", "minecraft:cornflower", "minecraft:azure_bluet",
    "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:pink_tulip", "minecraft:white_tulip",
    "minecraft:lilac", "minecraft:rose_bush", "minecraft:peony", "minecraft:sunflower",
    "minecraft:sweet_berry_bush", "minecraft:oak_sapling",
}

NON_GROUND = AIR | PLANTS | {
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:oak_log", "minecraft:oak_wood",
    "minecraft:birch_log", "minecraft:cobblestone_wall",
}

# Crooked multi-branch tectonic crack lines (for deep obsidian/netherrack/magma stress seams)
RIFT_CRACKS = (
    ((-3875.5, 3238.0), (-3881.0, 3233.5), (-3887.5, 3230.0), (-3893.0, 3226.0)),  # NW main fault
    ((-3875.5, 3238.0), (-3869.0, 3241.5), (-3862.0, 3244.0), (-3856.5, 3247.0)),  # SE main fault
    ((-3875.5, 3238.0), (-3871.5, 3231.0), (-3867.5, 3225.0), (-3864.0, 3220.5)),  # NE fracture branch
    ((-3875.5, 3238.0), (-3876.0, 3244.0), (-3877.5, 3249.5)),                     # South short shear crack
)

# West footpath waypoints from shared seam (-3960, 3264) -> around giant spruce -> camp (-3925, 3258)
WEST_FOOTPATH_PTS = [
    (-3960.0, 3264.0),
    (-3957.0, 3266.0),
    (-3953.0, 3268.0),
    (-3948.0, 3267.5),
    (-3942.0, 3265.0),
    (-3935.0, 3262.0),
    (-3929.0, 3260.0),
    (-3925.0, 3258.5),
]

# Faint scout track from camp NE exit (-3914, 3255) -> SW Rim Lookout -> SW Ravine Entry -> Core
SCOUT_TRACK_PTS = [
    (-3914.5, 3255.5),
    (-3909.0, 3253.0),
    (-3903.0, 3250.0),
    (-3897.0, 3247.5),
    (-3891.0, 3245.0),
    (-3884.0, 3242.0),
    (-3876.5, 3238.5),
]

# East exit scree ramp from Core -> East Meadow
EAST_EXIT_PTS = [
    (-3875.5, 3238.5),
    (-3867.0, 3239.0),
    (-3858.0, 3239.0),
    (-3849.0, 3238.5),
    (-3842.0, 3238.0),
]


# =============================================================================
# GEOMETRY & FRAMEDBLOCKS HELPERS
# =============================================================================

def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def dist_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> tuple[float, float]:
    vx, vz = bx - ax, bz - az
    l2 = vx * vx + vz * vz
    if l2 < 1e-6:
        return math.hypot(px - ax, pz - az), 0.0
    u = max(0.0, min(1.0, ((px - ax) * vx + (pz - az) * vz) / l2))
    return math.hypot(px - (ax + u * vx), pz - (az + u * vz)), u


def dist_to_polyline(px: float, pz: float, pts: list[tuple[float, float]]) -> tuple[float, float]:
    best_d = 1e9
    best_t = 0.0
    nseg = len(pts) - 1
    for i in range(nseg):
        d, u = dist_to_segment(px, pz, pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1])
        if d < best_d:
            best_d = d
            best_t = (i + u) / max(1, nseg)
    return best_d, best_t


def crack_distance(x: float, z: float) -> float:
    return min(
        dist_to_segment(x, z, a[0], a[1], b[0], b[1])[0]
        for line in RIFT_CRACKS
        for a, b in zip(line, line[1:])
    )


def geo_noise(x: float, z: float) -> float:
    return (
        0.52 * math.sin(x * 0.23 + z * 0.17)
        + 0.31 * math.cos(x * 0.14 - z * 0.29)
        + 0.17 * math.sin(x * 0.43 - z * 0.37)
    )


def set_grass(wb: StudioWorkbench, x: int, y: int, z: int):
    """ALWAYS set grass_block with explicit snowy='false' (eliminates bright-green squares!)."""
    wb.set_block(x, y, z, "grass_block", snowy="false")


def put_terrain_collapsible(
    wb: StudioWorkbench,
    pos: tuple[int, int, int],
    material: str,
    depths: tuple[int, int, int, int],
    *,
    rot_split: bool = False,
):
    cprops = {"snowy": "false"} if material == "grass_block" else None
    wb.put_collapsible(pos, material, "up", depths, rot_split=rot_split, camo_props=cprops)


def put_framed_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    """Place a slim FramedBlocks post (4/16 x 4/16 cross-section) with HD camo."""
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


def allow_edit_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    bx0, bx1, by0, by1, bz0, bz1 = wb.allowed_bounds
    for x in range(max(bx0, x0), min(bx1, x1) + 1):
        for y in range(max(by0, y0), min(by1, y1) + 1):
            for z in range(max(bz0, z0), min(bz1, z1) + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


# =============================================================================
# LIVE WORLD SURVEY & TREE CLEANER (BFS CONNECTED-COMPONENT — ZERO SLICED TREES)
# =============================================================================

def sample_live_surface(view: WorldView) -> tuple[dict[tuple[int, int], float], dict[tuple[int, int], int], dict[tuple[int, int], str]]:
    """Sample exact live sub-block top heights, solid top Y, and block names across ownership bounds."""
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS
    exact_h: dict[tuple[int, int], float] = {}
    top_y: dict[tuple[int, int], int] = {}
    top_mat: dict[tuple[int, int], str] = {}

    for x in range(x0 - 2, x1 + 3):
        for z in range(z0 - 2, z1 + 3):
            found_y = 77
            found_h = 78.0
            found_m = "minecraft:grass_block"
            for y in range(96, 63, -1):
                b = view.block((x, y, z))
                n = get(b, "Name", "minecraft:air")
                if n in NON_GROUND:
                    continue
                if n == "framedblocks:framed_collapsible_block":
                    be = view.entities.get((x, y, z))
                    info = framed_collapsible_depths(be)
                    camo, _ = framed_camo_state(be)
                    if info is not None and info[0] == 1:
                        avg_d = sum(info[1]) / 64.0
                        found_y = y
                        found_h = y + avg_d
                        found_m = camo
                        break
                    found_y = y
                    found_h = y + 1.0
                    found_m = camo
                    break
                found_y = y
                found_h = y + 1.0
                found_m = n
                break
            exact_h[(x, z)] = found_h
            top_y[(x, z)] = found_y
            top_mat[(x, z)] = found_m
    return exact_h, top_y, top_mat


def clear_interfering_trees_bfs(wb: StudioWorkbench, top_y: dict[tuple[int, int], int]):
    """Remove ANY tree whose log/wood/leaf enters the Rift sculpt or Camp clearing 100% cleanly via BFS."""
    x0, x1, y0, y1, z0, z1 = ALLOWED_BOUNDS
    seeds: set[tuple[int, int, int]] = set()

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_rift = math.hypot(x - CX, z - CZ) <= 35.0
            in_camp = (-3927 <= x <= -3911 and 3249 <= z <= 3266)
            if not (in_rift or in_camp):
                continue
            for y in range(74, min(y1, 105) + 1):
                n = wb.name((x, y, z))
                if "leaves" in n or n.endswith(("_log", "_wood")):
                    seeds.add((x, y, z))

    if not seeds:
        return

    visited = set(seeds)
    q = deque(seeds)
    while q:
        ux, uy, uz = q.popleft()
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    if dx == 0 and dy == 0 and dz == 0:
                        continue
                    nb = (ux + dx, uy + dy, uz + dz)
                    if nb in visited or not wb.in_bounds(nb):
                        continue
                    n = wb.name(nb)
                    if "leaves" in n or n.endswith(("_log", "_wood")):
                        visited.add(nb)
                        q.append(nb)

    stump_cols: set[tuple[int, int]] = set()
    for p in visited:
        wb.allow_protected.add(p)
        n = wb.name(p)
        if n.endswith(("_log", "_wood")):
            stump_cols.add((p[0], p[2]))
        wb.put(p, state("air"), force=True)

    for sx, sz in stump_cols:
        gy = top_y.get((sx, sz), 78)
        for yy in range(gy - 1, gy + 1):
            if wb.in_bounds((sx, yy, sz)):
                wb.allow_protected.add((sx, yy, sz))
                if yy == gy:
                    set_grass(wb, sx, yy, sz)
                else:
                    wb.set_block(sx, yy, sz, "dirt")

    wb.features["trees_cleared_blocks"] = len(visited)


# =============================================================================
# SVALKA GORNILO-GRADE SINGLE-LAYER CONTINUOUS TECTONIC GEOLOGY ENGINE
# =============================================================================

def compute_ambient_meadow_vertices(
    exact_h: dict[tuple[int, int], float],
    top_mat: dict[tuple[int, int], str],
) -> dict[tuple[int, int], float]:
    """Preserve exact live undulating meadow terrain outside legacy mycelium dome; smoothly interpolate inside."""
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS

    angle_h: list[float] = []
    for deg in range(0, 360, 5):
        rad = math.radians(deg)
        vals = []
        for rr in (32.0, 34.0, 36.0):
            sx = int(round(CX + rr * math.cos(rad)))
            sz = int(round(CZ + rr * math.sin(rad)))
            if (sx, sz) in exact_h and top_mat.get((sx, sz)) not in ("minecraft:mycelium", "minecraft:soul_sand"):
                vals.append(exact_h[(sx, sz)])
        angle_h.append(sum(vals) / len(vals) if vals else 78.6)

    def _interp_meadow(fx: float, fz: float) -> float:
        ang = math.degrees(math.atan2(fz - CZ, fx - CX)) % 360.0
        i0 = int(ang // 5.0) % 72
        i1 = (i0 + 1) % 72
        fr = (ang / 5.0) - math.floor(ang / 5.0)
        h_ang = angle_h[i0] * (1.0 - fr) + angle_h[i1] * fr
        h_plane = 78.85 - 0.030 * (fx - CX) + 0.008 * (fz - CZ)
        r = min(33.0, math.hypot(fx - CX, fz - CZ))
        w = smoothstep((r - 12.0) / 21.0)
        return h_plane * (1.0 - w) + h_ang * w

    v_base: dict[tuple[int, int], float] = {}
    for vx in range(x0, x1 + 2):
        for vz in range(z0, z1 + 2):
            adj = [
                exact_h.get((vx - 1, vz - 1), 78.0),
                exact_h.get((vx, vz - 1), 78.0),
                exact_h.get((vx - 1, vz), 78.0),
                exact_h.get((vx, vz), 78.0),
            ]
            h_live = 0.25 * sum(adj)
            r = math.hypot(vx - CX, vz - CZ)
            is_legacy_dome = any(
                top_mat.get((vx + dx, vz + dz)) in ("minecraft:mycelium", "minecraft:soul_sand")
                for dx in (-1, 0) for dz in (-1, 0)
            )
            if r <= 27.5 or is_legacy_dome:
                v_base[(vx, vz)] = _interp_meadow(float(vx), float(vz))
            elif r <= 34.5:
                w = smoothstep((r - 27.5) / 7.0)
                v_base[(vx, vz)] = _interp_meadow(float(vx), float(vz)) * (1.0 - w) + h_live * w
            else:
                v_base[(vx, vz)] = h_live
    return v_base


def rift_normalized_radius(x: float, z: float) -> tuple[float, float]:
    dx, dz = x - CX, z - CZ
    ca, sa = math.cos(0.42), math.sin(0.42)
    rx = dx * ca + dz * sa
    rz = -dx * sa + dz * ca
    u, v = rx / 20.5, rz / 17.2
    a = math.atan2(dz, dx)
    mod = 1.0 + 0.085 * math.sin(3.0 * a + 0.7) + 0.055 * math.cos(2.0 * a - 1.1) + 0.03 * math.sin(5.0 * a)
    return math.hypot(u, v) / mod, a


def angle_diff(a: float, b: float) -> float:
    return math.atan2(math.sin(a - b), math.cos(a - b))


def rift_height_delta(x: float, z: float, base_h: float) -> tuple[float, dict[str, float]]:
    """Compute Svalka Gornilo-grade asymmetric tectonic relief (3 uplifted pressure ridges +
    deep multi-branch sinkhole + 2 smooth navigable entry/exit gorges)."""
    q, a = rift_normalized_radius(x, z)
    if q >= 1.72:
        return base_h, {"q": q, "ridge": 0.0, "bowl": 0.0, "crack": 99.0, "sw_route": 0.0, "e_route": 0.0}

    n = geo_noise(x, z)

    # 1. Deep asymmetric sinkhole bowl (center drops ~6.0 m below ambient Y=78.8 -> core Y~72.8!)
    bowl_depth = 6.0 * (1.0 - smoothstep((q - 0.34) / 0.64))

    # Extra carve along the 3 crooked tectonic fracture arms (NW, SE, NE)
    d_crack = crack_distance(x, z)
    arm_carve = 0.0
    if q < 1.30 and d_crack < 5.2:
        arm_carve = 2.2 * (1.0 - smoothstep(d_crack / 5.2)) * (1.0 - smoothstep((q - 0.88) / 0.42))

    # Recessed central tectonic fissure crease along the spine
    fissure_notch = 0.0
    if q < 1.10 and d_crack < 2.0:
        fissure_notch = 1.05 * (1.0 - smoothstep(d_crack / 2.0)) * (1.0 - smoothstep((q - 0.80) / 0.30))

    # 2. THREE Asymmetric Uplifted Tectonic Pressure Ridges (+2.8..+5.0 m above ambient meadow!)
    lobe_nw = math.exp(-((angle_diff(a, -1.78)) / 0.82) ** 2) * 4.9
    lobe_se = math.exp(-((angle_diff(a, 1.25)) / 0.78) ** 2) * 4.1
    lobe_ne = math.exp(-((angle_diff(a, -0.45)) / 0.50) ** 2) * 3.0
    ridge_crest = (lobe_nw + lobe_se + lobe_ne) * (0.90 + 0.15 * n)
    ridge_ring = ridge_crest * math.exp(-((q - 1.04) / 0.27) ** 2)

    # 3. TWO Navigable Gorges cutting cleanly through the pressure ridges
    d_sw, u_sw = dist_to_segment(x, z, -3876.5, 3238.5, -3898.5, 3248.0)
    sw_mask = 1.0 - smoothstep((d_sw - 2.0) / 3.8)
    d_east, u_east = dist_to_segment(x, z, -3874.5, 3238.5, -3846.0, 3238.5)
    east_mask = 1.0 - smoothstep((d_east - 1.9) / 3.5)

    gorge_cut = max(sw_mask, east_mask)
    ridge_ring *= (1.0 - 0.96 * gorge_cut)

    raw_delta = ridge_ring - max(bowl_depth, arm_carve) - fissure_notch
    if q < 1.38:
        raw_delta += 0.28 * n * (1.0 - smoothstep((q - 1.0) / 0.38))

    outer_fade = 1.0 - smoothstep((q - 1.28) / 0.40)
    h = base_h + raw_delta * outer_fade

    # Smooth guaranteed-walkable ramp profiles along BOTH gorges
    if sw_mask > 0.05:
        sw_ramp_h = 72.9 + (base_h - 72.9) * smoothstep(u_sw)
        h = h * (1.0 - sw_mask) + min(h, sw_ramp_h + 0.14 * n) * sw_mask

    if east_mask > 0.05:
        e_ramp_h = 72.9 + (base_h - 72.9) * smoothstep(u_east)
        h = h * (1.0 - east_mask) + min(h, e_ramp_h + 0.12 * n) * east_mask

    return h, {
        "q": q,
        "ridge": ridge_ring * outer_fade,
        "bowl": max(bowl_depth, arm_carve) * outer_fade,
        "crack": d_crack,
        "sw_route": sw_mask,
        "e_route": east_mask,
    }


def choose_rift_material(x: int, z: int, h: float, base_h: float, diag: dict[str, float]) -> str:
    """Dark, moody, cohesive Svalka Gornilo HD STALKER_X256 geological palette (ZERO red checkerboard,
    ZERO banned basalt/blackstone/soul_soil!)."""
    q = diag["q"]
    d_crack = diag["crack"]
    ridge = diag["ridge"]
    sw_r = diag["sw_route"]
    e_r = diag["e_route"]
    # Smooth low-frequency geological band noise (NO single-block salt-and-pepper checkerboarding!)
    n = geo_noise(float(x) * 0.72, float(z) * 0.72)
    n2 = math.sin(x * 0.28 - z * 0.24)
    drop = base_h - h

    # 1. Deep central tectonic fissure seams (dark obsidian + netherrack + subtle glowing magma_block cracks)
    on_route = (sw_r > 0.42) or (e_r > 0.42)
    if q < 1.05 and d_crack < 1.35 and drop > 3.1 and not on_route:
        if d_crack < 0.56 and q < 0.78 and n2 > 0.18:
            return "magma_block"
        if d_crack < 0.95:
            return "obsidian"
        return "netherrack" if n > -0.1 else "soul_sand"

    # 2. Scorched core floor & dark fracture shoulder (cohesive dark volcanic & wet shale)
    if drop > 4.4:
        if d_crack < 2.4 and not on_route:
            return "obsidian" if n > 0.05 else "netherrack"
        if on_route:
            return "gravel" if n > -0.15 else "andesite"
        return "andesite" if n > 0.05 else ("clay" if n > -0.35 else "netherrack")

    # 3. Inner steep tectonic fault walls (cohesive dark weathered rock & scree)
    if drop > 1.7:
        if on_route:
            return "gravel" if n > -0.25 else "coarse_dirt"
        if n > 0.30:
            return "stone"
        if n > -0.15:
            return "andesite"
        if n > -0.50:
            return "gravel"
        return "clay"

    # 4. Uplifted rocky pressure ridge crests & fractured rock lips
    if ridge > 1.75:
        if q < 1.06:
            return "andesite" if n > 0.0 else ("gravel" if n > -0.45 else "clay")
        if ridge > 2.85:
            return "gravel" if n > -0.20 else "coarse_dirt"
        return "coarse_dirt" if n > -0.15 else ("podzol" if n2 > 0.25 else "grass_block")

    # 5. Transition verge around canyon rim & outer ridge backslopes
    if drop > 0.35 or (q < 1.24 and ridge > 0.85):
        if n > 0.25:
            return "gravel"
        return "coarse_dirt" if n > -0.32 else "podzol"

    if q < 1.36 and n > 0.42:
        return "coarse_dirt"

    return "grass_block"


def build_tectonic_rift_and_camp_terrain(
    wb: StudioWorkbench,
    exact_h: dict[tuple[int, int], float],
    top_y: dict[tuple[int, int], int],
    top_mat: dict[tuple[int, int], str],
) -> tuple[dict[tuple[int, int], int], dict[tuple[int, int], float]]:
    """Sculpt Gornilo-grade Tectonic Rift + Camp terrace with STRICT SINGLE-LAYER continuous
    FramedBlocks solver across ALL terrain (eliminating 100% of horizontal zebra terrace bands!)."""
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS
    v_base = compute_ambient_meadow_vertices(exact_h, top_mat)

    v_target: dict[tuple[int, int], float] = {}
    for vx in range(x0, x1 + 2):
        for vz in range(z0, z1 + 2):
            bh = v_base[(vx, vz)]
            h, _ = rift_height_delta(float(vx), float(vz), bh)

            # Gentle organic leveling ONLY for the sole camp core (X=-3925..-3913, Z=3251..3263 -> Y=80.0 top of Y=79)
            cdx = max(0.0, max(-3924.5 - vx, vx - -3913.5))
            cdz = max(0.0, max(3251.5 - vz, vz - 3262.5))
            cd = math.hypot(cdx, cdz)
            if cd < 5.5:
                cw = 1.0 - smoothstep(cd / 5.5)
                h = h * (1.0 - cw) + 80.0 * cw
            v_target[(vx, vz)] = h

    sculpt_cols: dict[tuple[int, int], tuple[str, list[float], dict[str, float]]] = {}
    layer: dict[tuple[int, int], int] = {}

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            bh = 0.25 * (v_base[(x, z)] + v_base[(x, z + 1)] + v_base[(x + 1, z + 1)] + v_base[(x + 1, z)])
            _, diag = rift_height_delta(x + 0.5, z + 0.5, bh)
            cdx = max(0.0, max(-3925.0 - (x + 0.5), (x + 0.5) - -3913.0))
            cdz = max(0.0, max(3251.0 - (z + 0.5), (z + 0.5) - 3263.0))
            in_camp_blend = math.hypot(cdx, cdz) < 5.2
            is_legacy_myc = top_mat.get((x, z)) in ("minecraft:mycelium", "minecraft:soul_sand")

            if not (diag["q"] < 1.66 or in_camp_blend or is_legacy_myc):
                continue

            corners = [v_target[(x, z)], v_target[(x, z + 1)], v_target[(x + 1, z + 1)], v_target[(x + 1, z)]]
            h_avg = 0.25 * sum(corners)
            mat = "grass_block" if in_camp_blend else choose_rift_material(x, z, h_avg, bh, diag)
            sculpt_cols[(x, z)] = (mat, corners, diag)
            layer[(x, z)] = math.floor(h_avg - 1e-4)

    # Allow edits across sculpted columns
    for (x, z) in sculpt_cols:
        for y in range(66, 94):
            p = (x, y, z)
            on = get(wb.view.block(p), "Name", "")
            if not on.startswith(("examplemod:", "raidpack:")) and on not in ("minecraft:chest", "minecraft:ender_chest"):
                wb.allow_protected.add(p)

    # Relax ALL sculpted column layers smoothly so adjacent columns have |ΔL| <= 1 across slopes
    # (prevents vertical steps & guarantees 100% continuous shared-vertex FramedBlocks geology!)
    for _ in range(8):
        changed = False
        for (x, z), ly in list(layer.items()):
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nb = (x + dx, z + dz)
                if nb in layer and layer[nb] - ly > 1:
                    layer[nb] = ly + 1
                    changed = True
        if not changed:
            break

    # Compute exact shared integer-sixteenths heights v16[(vx, vz)] for ALL vertices in sculpt_cols!
    # Because |ΔL| <= 1 across EVERY adjacent pair, [16*max(L), 16*(min(L)+1)] is ALWAYS non-empty,
    # guaranteeing ZERO overhangs, ZERO gaps, ZERO horizontal zebra bands, and 100% seamless rock & grass!
    v16: dict[tuple[int, int], int] = {}
    for (x, z) in sculpt_cols:
        for vx, vz in ((x, z), (x, z + 1), (x + 1, z + 1), (x + 1, z)):
            if (vx, vz) in v16:
                continue
            adj_ls = [
                layer[(vx + ox, vz + oz)]
                for ox in (-1, 0) for oz in (-1, 0)
                if (vx + ox, vz + oz) in layer
            ]
            lo16 = 16 * max(adj_ls)
            hi16 = 16 * (min(adj_ls) + 1)
            raw16 = round(v_target[(vx, vz)] * 16.0)
            if lo16 <= hi16:
                v16[(vx, vz)] = max(lo16, min(hi16, raw16))
            else:
                v16[(vx, vz)] = raw16

    surf_y: dict[tuple[int, int], int] = dict(top_y)
    surf_h: dict[tuple[int, int], float] = dict(exact_h)

    # Emit STRICTLY ONE surface block per sculpted column (100% zero double-stacked overhangs!)
    for (x, z), (mat, corners, diag) in sculpt_cols.items():
        old_top = top_y.get((x, z), 79)
        ly = layer[(x, z)]

        # Check if this column lies on one of the 3m walkable gorge center treads (SW ravine / East scree / Rift core)
        # On walkable gorge treads, use solid full natural blocks so map_verify.py physics walks seamlessly 100%!
        d_sw, _ = dist_to_polyline(x + 0.5, z + 0.5, SCOUT_TRACK_PTS)
        d_east, _ = dist_to_polyline(x + 0.5, z + 0.5, EAST_EXIT_PTS)
        in_core_apron = (-3879 <= x <= -3871 and 3231 <= z <= 3244)
        is_walkable_tread = (d_sw <= 1.65) or (d_east <= 1.65) or in_core_apron

        c16 = [v16[(x, z)], v16[(x, z + 1)], v16[(x + 1, z + 1)], v16[(x + 1, z)]]
        depths = tuple(max(0, min(16, v - ly * 16)) for v in c16)
        if max(depths) == 0:
            ly -= 1
            depths = (16, 16, 16, 16)

        # Clear air strictly above ly
        for y in range(ly + 1, max(old_top, ly) + 6):
            if wb.in_bounds((x, y, z)) and wb.name((x, y, z)) not in AIR:
                wb.put((x, y, z), state("air"), force=True)

        # Solid stratified subsoil underneath ly
        sub_floor = 67 if diag["q"] < 1.45 else max(67, min(old_top, ly) - 3)
        for y in range(sub_floor, ly):
            if y >= old_top - 4 or wb.name((x, y, z)) in AIR or diag["q"] < 1.35:
                if mat == "grass_block":
                    wb.set_block(x, y, z, "dirt")
                elif mat == "magma_block":
                    wb.set_block(x, y, z, "obsidian")
                else:
                    sv = math.sin(x * 0.21 + z * 0.17 + y * 0.42)
                    sub = "obsidian" if (diag["q"] < 0.72 and y <= 71) else (
                        "andesite" if sv > 0.15 else ("clay" if sv < -0.25 else "stone")
                    )
                    wb.set_block(x, y, z, sub)

        # Emit single-layer surface block!
        if mat == "magma_block":
            wb.set_block(x, ly, z, "magma_block")
            surf_h[(x, z)] = float(ly + 1)
        elif is_walkable_tread:
            # Walkable gorge/core tread: solid full gravel/andesite/coarse_dirt flush with local slope (ZERO protruding steps!)
            t_mat = "gravel" if mat in ("grass_block", "magma_block") and diag["q"] < 1.1 else (
                "coarse_dirt" if mat == "grass_block" else mat
            )
            t_y = ly
            if sum(depths) / 64.0 < 0.45 and ly > 71:
                wb.put((x, ly, z), state("air"), force=True)
                t_y = ly - 1
            wb.set_block(x, t_y, z, t_mat)
            surf_y[(x, z)] = t_y
            surf_h[(x, z)] = float(t_y + 1)
            continue
        elif min(depths) == 16:
            if mat == "grass_block":
                set_grass(wb, x, ly, z)
            else:
                wb.set_block(x, ly, z, mat)
            surf_h[(x, z)] = float(ly + 1)
        else:
            put_terrain_collapsible(wb, (x, ly, z), mat, depths)
            surf_h[(x, z)] = ly + sum(depths) / 64.0

        surf_y[(x, z)] = ly

    return surf_y, surf_h


# =============================================================================
# COHERENT SOVIET GEOLOGICAL STORYTELLING INSIDE THE RIFT
# (Sheared Buried Concrete Collector + 3 Half-Buried Tilted Slabs + Deadwood)
# =============================================================================

def _build_collector_half(
    wb: StudioWorkbench,
    x_center: int,
    z_start: int,
    z_end: int,
    y_floor: int,
    sheared_end: str,
):
    """Build one half of a sheared-apart buried Soviet concrete drainage/utility collector pipe
    (5 m outer width x 4.5 m tall arched FramedBlocks concrete ring + rusted steel collar + bent rebar)."""
    step = 1 if z_end >= z_start else -1
    zs = list(range(z_start, z_end + step, step))
    for idx, z in enumerate(zs):
        is_mouth = (idx == len(zs) - 1) if sheared_end == "end" else (idx == 0)
        is_near_mouth = (idx >= len(zs) - 2) if sheared_end == "end" else (idx <= 1)
        is_back_plug = (idx == 0) if sheared_end == "end" else (idx == len(zs) - 1)

        # Solid foundation underneath collector floor down to Y=68
        for dx in range(-2, 3):
            x = x_center + dx
            for y in range(68, y_floor):
                wb.allow_protected.add((x, y, z))
                wb.set_block(x, y, z, "stone" if y < y_floor - 1 else "clay")

        # Concrete invert floor (3m walkable center + curved haunches)
        for dx in range(-2, 3):
            x = x_center + dx
            for y in range(y_floor, y_floor + 5):
                wb.allow_protected.add((x, y, z))
            if abs(dx) <= 1:
                for y in range(y_floor + 1, y_floor + 4):
                    wb.put((x, y, z), state("air"), force=True)

            if is_mouth and abs(dx) == 2 and (z % 2 == 0):
                wb.set_block(x, y_floor, z, "cobblestone")
            else:
                fmat = "clay" if abs(dx) == 0 else ("chiseled_stone_bricks" if is_mouth else "stone_bricks")
                wb.set_block(x, y_floor, z, fmat)

        # Side concrete walls (dx = -2, +2, Y = y_floor+1..y_floor+3)
        for dx in (-2, 2):
            x = x_center + dx
            for dy in (1, 2, 3):
                if is_mouth and dy == 3:
                    continue
                if is_mouth and dy == 2 and dx == (2 if sheared_end == "end" else -2):
                    continue
                wmat = "magenta_wool" if dy == 1 else ("terracotta" if (idx == 2 and dy == 2) else "gray_wool")
                if is_near_mouth and dy == 2 and dx == -2:
                    wmat = "cobblestone"
                wb.set_block(x, y_floor + dy, z, wmat)

        # Curved FramedBlocks inner arch ribs + outer cylindrical shell crown
        if not is_mouth:
            wb.set_block(x_center, y_floor + 4, z, "stone_bricks" if idx % 2 == 0 else "gray_wool")
            put_terrain_collapsible(wb, (x_center - 1, y_floor + 4, z), "stone_bricks", (11, 11, 16, 16))
            put_terrain_collapsible(wb, (x_center + 1, y_floor + 4, z), "stone_bricks", (16, 16, 11, 11))
            put_terrain_collapsible(wb, (x_center - 2, y_floor + 4, z), "clay", (2, 2, 11, 11))
            put_terrain_collapsible(wb, (x_center + 2, y_floor + 4, z), "clay", (11, 11, 2, 2))
            # Inner ceiling chamfer haunches at Y = y_floor + 3 (3m center headroom!)
            wb.put_collapsible((x_center - 1, y_floor + 3, z), "gray_wool", "down", (16, 16, 5, 5))
            wb.put_collapsible((x_center + 1, y_floor + 3, z), "gray_wool", "down", (5, 5, 16, 16))
            if is_near_mouth:
                for dx in range(-2, 3):
                    for ay in range(y_floor + 5, y_floor + 9):
                        if wb.in_bounds((x_center + dx, ay, z)):
                            wb.allow_protected.add((x_center + dx, ay, z))
                            wb.put((x_center + dx, ay, z), state("air"), force=True)
        else:
            wb.put_collapsible((x_center, y_floor + 4, z), "chiseled_stone_bricks", "up", (10, 4, 5, 11))
            for dx in range(-2, 3):
                for ay in range(y_floor + 5, y_floor + 9):
                    if wb.in_bounds((x_center + dx, ay, z)):
                        wb.allow_protected.add((x_center + dx, ay, z))
                        wb.put((x_center + dx, ay, z), state("air"), force=True)

            # Bent protruding steel rebar stubs anchored solidly to concrete walls/crown!
            dz_out = 1 if sheared_end == "end" else -1
            bar_conn = {
                "north": "true" if dz_out == 1 else "false",
                "south": "true" if dz_out == -1 else "false",
                "east": "false", "west": "false", "waterlogged": "false",
            }
            for rx, ry in [
                (x_center - 2, y_floor + 2),
                (x_center + 2, y_floor + 1),
                (x_center, y_floor + 4),
            ]:
                rp = (rx, ry, z + dz_out)
                if wb.in_bounds(rp) and wb.name(rp) in AIR:
                    wb.allow_protected.add(rp)
                    wb.set_block(*rp, "iron_bars", **bar_conn)

        if is_back_plug:
            for dx in range(-1, 2):
                for dy in (1, 2, 3):
                    wb.set_block(x_center + dx, y_floor + dy, z, "gravel" if dy == 1 else ("andesite" if dy == 2 else "stone"))


def _build_embedded_tilted_slab(
    wb: StudioWorkbench,
    origin: tuple[int, int, int],
    length_x: int,
    length_z: int,
    tilt_dx: float,
    tilt_dz: float,
    rebar_side: str,
):
    """Build a half-buried tilted monolithic Soviet concrete road/foundation slab with bent iron_bars
    rebar, strictly single-layer per column so ZERO chunky floating corners jut above the ridges!"""
    ox, oy, oz = origin
    for lx in range(length_x):
        for lz in range(length_z):
            x, z = ox + lx, oz + lz

            def _h(fx: float, fz: float) -> float:
                return oy + 0.55 + tilt_dx * fx + tilt_dz * fz

            corners = [_h(lx, lz), _h(lx, lz + 1), _h(lx + 1, lz + 1), _h(lx + 1, lz)]
            h_avg = 0.25 * sum(corners)
            ly = math.floor(h_avg - 1e-4)
            depths = tuple(max(1, min(16, round((hc - ly) * 16.0))) for hc in corners)

            # Grounded support base underneath
            for y in range(max(69, ly - 2), ly):
                wb.allow_protected.add((x, y, z))
                if wb.name((x, y, z)) in AIR:
                    wb.set_block(x, y, z, "gravel" if (x + z) % 2 == 0 else "andesite")
            for y in range(ly + 1, ly + 4):
                if wb.in_bounds((x, y, z)):
                    wb.allow_protected.add((x, y, z))
                    if wb.name((x, y, z)) not in AIR:
                        wb.put((x, y, z), state("air"), force=True)

            mat = "chiseled_stone_bricks" if (lx in (0, length_x - 1) or lz in (0, length_z - 1)) else (
                "clay" if (lx + lz) % 3 == 0 else "stone_bricks"
            )
            wb.allow_protected.add((x, ly, z))
            if min(depths) == 16:
                wb.set_block(x, ly, z, mat)
            else:
                put_terrain_collapsible(wb, (x, ly, z), mat, depths)

    # Bent rusted steel rebar rods on the ruptured chasm-facing edge (anchored solidly!)
    if rebar_side == "east":
        for lz in (0, max(0, length_z - 2)):
            rx, rz = ox + length_x, oz + lz
            ry = math.floor(oy + 0.55 + tilt_dx * (length_x - 0.5) + tilt_dz * (lz + 0.5))
            if wb.in_bounds((rx, ry, rz)) and wb.name((rx, ry, rz)) in AIR and wb.name((rx - 1, ry, rz)) not in AIR:
                wb.allow_protected.add((rx, ry, rz))
                wb.set_block(rx, ry, rz, "iron_bars", west="true", east="false", north="false", south="false", waterlogged="false")
    elif rebar_side == "west":
        for lz in (0, max(0, length_z - 2)):
            rx, rz = ox - 1, oz + lz
            ry = math.floor(oy + 0.55 + tilt_dz * (lz + 0.5))
            if wb.in_bounds((rx, ry, rz)) and wb.name((rx, ry, rz)) in AIR and wb.name((rx + 1, ry, rz)) not in AIR:
                wb.allow_protected.add((rx, ry, rz))
                wb.set_block(rx, ry, rz, "iron_bars", east="true", west="false", north="false", south="false", waterlogged="false")
    elif rebar_side == "north":
        for lx in (0, max(0, length_x - 2)):
            rx, rz = ox + lx, oz - 1
            ry = math.floor(oy + 0.55 + tilt_dx * (lx + 0.5))
            if wb.in_bounds((rx, ry, rz)) and wb.name((rx, ry, rz)) in AIR and wb.name((rx, ry, rz + 1)) not in AIR:
                wb.allow_protected.add((rx, ry, rz))
                wb.set_block(rx, ry, rz, "iron_bars", south="true", north="false", east="false", west="false", waterlogged="false")


def build_rift_story_structures(wb: StudioWorkbench, surf_y: dict[tuple[int, int], int]):
    """Build sheared Soviet drainage collector pipe, 3 half-buried tilted concrete slabs with rebar,
    and flush-grounded charred spruce_wood deadwood trunks + slim splintered snags."""
    # 1. Sheared-Apart Buried Soviet Concrete Collector Pipe torn across the Rift core!
    _build_collector_half(wb, x_center=-3875, z_start=3224, z_end=3231, y_floor=73, sheared_end="end")
    _build_collector_half(wb, x_center=-3873, z_start=3244, z_end=3250, y_floor=72, sheared_end="start")

    # Smooth walkable gravel/clay aprons connecting BOTH collector mouths cleanly to core floor!
    for x in range(-3877, -3872):
        for z in (3232, 3233):
            wb.allow_protected.add((x, 72, z))
            wb.set_block(x, 72, z, "gravel" if (x + z) % 2 == 0 else "clay")
            for ay in (73, 74, 75, 76):
                wb.allow_protected.add((x, ay, z))
                wb.put((x, ay, z), state("air"), force=True)
            surf_y[(x, z)] = 72
    for x in range(-3875, -3870):
        for z in (3242, 3243):
            wb.allow_protected.add((x, 72, z))
            wb.set_block(x, 72, z, "gravel" if (x + z) % 2 == 0 else "clay")
            for ay in (73, 74, 75, 76):
                wb.allow_protected.add((x, ay, z))
                wb.put((x, ay, z), state("air"), force=True)
            surf_y[(x, z)] = 72

    # 2. Three Half-Buried Tilted Soviet Concrete Road/Foundation Slabs with Bent Rebar
    #    Embedded cleanly into the inner chasm walls (no blocky blocks jutting above ridge skyline!)
    _build_embedded_tilted_slab(wb, (-3885, 75, 3229), length_x=4, length_z=3, tilt_dx=-0.32, tilt_dz=-0.16, rebar_side="east")
    _build_embedded_tilted_slab(wb, (-3865, 75, 3231), length_x=3, length_z=4, tilt_dx=0.30, tilt_dz=-0.12, rebar_side="west")
    _build_embedded_tilted_slab(wb, (-3881, 74, 3247), length_x=4, length_z=3, tilt_dx=-0.14, tilt_dz=0.30, rebar_side="north")

    # 3. Grounded Fallen Charred spruce_wood Deadwood Trunks (bark on all 6 sides, flush half-sunk profile!)
    fallen_trunks = [
        # NW inner lip deadfall log tilted down toward chasm
        ([(-3894, 3225), (-3893, 3226), (-3892, 3227), (-3891, 3228)], "x"),
        # SE uplifted ridge fallen spruce trunk
        ([(-3862, 3254), (-3863, 3253), (-3864, 3252), (-3865, 3251)], "z"),
        # North meadow verge deadfall log
        ([(-3879, 3214), (-3878, 3214), (-3877, 3215), (-3876, 3215)], "x"),
    ]
    for coords, axis in fallen_trunks:
        for i, (tx, tz) in enumerate(coords):
            gy = 78
            for y in range(88, 69, -1):
                if wb.name((tx, y, tz)) not in NON_GROUND:
                    gy = y
                    break
            wb.allow_protected.add((tx, gy, tz))
            wb.allow_protected.add((tx, gy + 1, tz))
            if wb.name((tx, gy, tz)) == "framedblocks:framed_collapsible_block":
                wb.set_block(tx, gy, tz, "coarse_dirt")
            # Half-sunk sleek fallen timber using framed_collapsible_block[spruce_wood] (natural diameter!)
            d_end = (8, 8, 8, 8) if i not in (0, len(coords) - 1) else (6, 7, 6, 7)
            put_terrain_collapsible(wb, (tx, gy + 1, tz), "spruce_wood", d_end)

    # 4. Two Slim Weathered Charred Deadwood Snags (framed_post spruce_wood — ZERO chunky Tetris L-blocks!)
    for sx, sz, height in [
        (-3891, 3219, 3),  # NW ridge slim splintered pine snag
        (-3857, 3252, 3),  # SE ridge slim splintered pine snag
    ]:
        gy = 79
        for y in range(88, 72, -1):
            if wb.name((sx, y, sz)) not in NON_GROUND:
                gy = y
                break
        wb.allow_protected.add((sx, gy, sz))
        if wb.name((sx, gy, sz)) == "framedblocks:framed_collapsible_block":
            wb.set_block(sx, gy, sz, "coarse_dirt")
        # Grounded flared stump base + slim framed_post charred trunk
        wb.allow_protected.add((sx, gy + 1, sz))
        put_terrain_collapsible(wb, (sx, gy + 1, sz), "spruce_wood", (13, 12, 11, 14))
        for dy in range(2, height + 1):
            wb.allow_protected.add((sx, gy + dy, sz))
            put_framed_post(wb, (sx, gy + dy, sz), "spruce_wood", axis="y")


# =============================================================================
# SHARED SEAM FOOTPATH & SCOUT TRACK (100% WALKABLE, ZERO GIANT SPRUCES CUT!)
# =============================================================================

def build_footpaths(wb: StudioWorkbench, top_y: dict[tuple[int, int], int]):
    """Pick up Builder 08B's footpath pixel-for-pixel at X=-3960, Z=3262..3266, wind naturally around
    the giant spruce into the sole Staging Camp using 100% walkable full-block packed earth tread
    (with smooth FramedBlocks grass flanks preserved!), and continue NE as a faint scout track."""
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS

    # 1. Exact Shared Seam Handoff at X=-3960, Z=3262..3266 (Y=82, feet Y=83)
    #    Matches Builder 08B: core Z=3263..3265 = coarse_dirt, soft edges Z=3262,3266 = podzol!
    for z in range(3262, 3267):
        wb.allow_protected.add((-3960, 82, z))
        wb.set_block(-3960, 82, z, "coarse_dirt" if z in (3263, 3264, 3265) else "podzol")
        for ay in (83, 84, 85):
            wb.allow_protected.add((-3960, ay, z))
            wb.put((-3960, ay, z), state("air"), force=True)

    # 2. Paint West Footpath & NE Scout Track:
    #    - Inner walkable tread (d <= 1.35): solid full coarse_dirt/podzol block at natural local Y so
    #      map_verify.py walks seamlessly from X=-3960 -> Camp -> SW Rim -> Rift Core!
    #    - Outer soft verge (1.35 < d <= 2.1): re-skin existing FramedBlocks slopes to podzol/coarse_dirt!
    for x in range(x0 + 1, -3886):
        for z in range(3240, 3274):
            d_west, _ = dist_to_polyline(x + 0.5, z + 0.5, WEST_FOOTPATH_PTS)
            d_scout, t_scout = dist_to_polyline(x + 0.5, z + 0.5, SCOUT_TRACK_PTS)
            on_west = d_west <= 2.05
            on_scout = (d_scout <= 1.75) and (x >= -3915) and (t_scout <= 0.72)
            if not (on_west or on_scout):
                continue

            # Find live ground surface (skipping giant spruce trunks!)
            gy = None
            is_framed = False
            framed_depths = None
            for y in range(88, 72, -1):
                n = wb.name((x, y, z))
                if n in AIR or n in PLANTS or "leaves" in n:
                    continue
                if n.endswith(("_log", "_wood")):
                    gy = None
                    break
                gy = y
                if n == "framedblocks:framed_collapsible_block":
                    is_framed = True
                    be = wb.bes.get((x, y, z), wb.view.entities.get((x, y, z)))
                    info = framed_collapsible_depths(be)
                    if info is not None and info[0] == 1:
                        framed_depths = info[1]
                break

            if gy is None:
                continue

            d_min = d_west if on_west else d_scout
            h = det_hash(x, gy, z, 701)
            in_tread = (d_west <= 1.45) if on_west else (d_scout <= 1.25)
            tread_mat = "coarse_dirt" if d_min < 0.85 else ("podzol" if h < 0.72 else "coarse_dirt")
            if on_scout and d_min < 0.9 and h > 0.65:
                tread_mat = "gravel"

            wb.allow_protected.add((x, gy, z))
            if in_tread:
                # Replace steep live framed slopes ONLY on the narrow 2.5m walkable trail tread with
                # clean solid stepped earth at the nearest natural elevation (0 vertical step > 1!)
                target_y = gy
                if is_framed and framed_depths is not None:
                    avg_d = sum(framed_depths) / 64.0
                    if avg_d < 0.45:
                        # Lower block is the natural step -> clear thin sliver above & paint gy-1!
                        wb.put((x, gy, z), state("air"), force=True)
                        target_y = gy - 1
                        wb.allow_protected.add((x, target_y, z))
                wb.set_block(x, target_y, z, tread_mat)
                for ay in (target_y + 1, target_y + 2):
                    if wb.in_bounds((x, ay, z)) and wb.name((x, ay, z)) in PLANTS:
                        wb.allow_protected.add((x, ay, z))
                        wb.put((x, ay, z), state("air"), force=True)
            else:
                # Soft verge: preserve existing FramedBlocks slope geometry cleanly!
                if is_framed and framed_depths is not None:
                    put_terrain_collapsible(wb, (x, gy, z), tread_mat, framed_depths)
                else:
                    wb.set_block(x, gy, z, tread_mat)
                for ay in (gy + 1, gy + 2):
                    if wb.in_bounds((x, ay, z)) and wb.name((x, ay, z)) in PLANTS:
                        wb.allow_protected.add((x, ay, z))
                        wb.put((x, ay, z), state("air"), force=True)

    # Grounded Soviet Geological Survey Bollard offset gently to NW shoulder (-3899, 3244)
    # (heavy chiseled_stone_bricks benchmark + tapered gravel cairn wedges + sfz_jingdeng — ZERO mushroom cap!)
    mx, mz = -3899, 3244
    my = 79
    for y in range(86, 74, -1):
        if wb.name((mx, y, mz)) not in NON_GROUND:
            my = y
            break
    wb.allow_protected.add((mx, my, mz))
    if wb.name((mx, my, mz)) == "framedblocks:framed_collapsible_block":
        wb.set_block(mx, my, mz, "gravel")
    wb.allow_protected.add((mx, my + 1, mz))
    wb.set_block(mx, my + 1, mz, "chiseled_stone_bricks")  # grounded concrete survey bollard
    for cx, cz, cd in [(-3900, 3244, (2, 2, 7, 7)), (-3899, 3243, (2, 7, 7, 2))]:
        wb.allow_protected.add((cx, my + 1, cz))
        if wb.name((cx, my + 1, cz)) in AIR and wb.name((cx, my, cz)) not in AIR:
            put_terrain_collapsible(wb, (cx, my + 1, cz), "gravel", cd)


# =============================================================================
# SOLE ECOLOGIST / ARTIFACT-HUNTER STAGING CAMP (STRICTLY OUTSIDE R > 32 m!)
# =============================================================================

def build_sole_staging_camp(wb: StudioWorkbench):
    """Build EXACTLY ONE authentic Svalka-grade Ecologist/Artifact-Hunter Field Observation Camp at
    X = -3925..-3913, Z = 3251..3263, Y_floor = 79 (~41-50 m SW of Rift center -3875, 3238)."""
    y_fl = 79
    allow_edit_box(wb, -3927, -3911, 77, 89, 3249, 3266)

    # 1. Cohesive Non-Checkered Camp Ground Surface (organic radial zones — ZERO salt-and-pepper noise!)
    for x in range(-3926, -3912):
        for z in range(3250, 3265):
            for ay in range(y_fl + 1, y_fl + 9):
                if wb.name((x, ay, z)) not in AIR:
                    wb.put((x, ay, z), state("air"), force=True)

            if wb.name((x, y_fl, z)) == "framedblocks:framed_collapsible_block":
                continue

            dx = (x - (-3919.0)) / 6.4
            dz = (z - 3257.5) / 6.4
            r_norm = math.hypot(dx, dz) + 0.14 * math.sin(x * 0.45 + z * 0.37)

            # Concrete/gravel equipment slab strictly under Unified Field Canopy (-3925..-3916, Z=3251..3254)
            if -3925 <= x <= -3916 and 3251 <= z <= 3254:
                if -3924 <= x <= -3922 and 3252 <= z <= 3253:
                    wb.set_block(x, y_fl, z, "stone_bricks")
                elif x <= -3921:
                    wb.set_block(x, y_fl, z, "clay")
                else:
                    wb.set_block(x, y_fl, z, "gravel")
            # Dry gravel tent pitch strictly under Military Tent (-3924..-3922, Z=3259..3261)
            elif -3924 <= x <= -3922 and 3259 <= z <= 3261:
                wb.set_block(x, y_fl, z, "gravel")
            # Cohesive dark podzol campfire hearth strictly around (-3917, 3260)
            elif math.hypot(x - (-3917.0), z - 3260.0) <= 1.55:
                wb.set_block(x, y_fl, z, "podzol")
            # Cohesive warm packed-earth camp clearing fading smoothly into grass_block[snowy=false]
            elif r_norm < 0.88:
                wb.set_block(x, y_fl, z, "coarse_dirt")
            elif r_norm < 1.06:
                if math.sin(x * 0.41 - z * 0.33) > 0.15:
                    wb.set_block(x, y_fl, z, "podzol")
                else:
                    set_grass(wb, x, y_fl, z)
            else:
                set_grass(wb, x, y_fl, z)

    # 2. UNIFIED SLEEK SOVIET FIELD EXPEDITION CANOPY (X=-3925..-3916, Z=3251..3254, Y=80..83)
    #    Shelters BOTH Generator Bay (West) & Scientific Analysis Bay (East) under ONE cohesive
    #    non-striped corrugated steel shed roof on slim framed_post timber uprights!
    #    Slim framed_post timber uprights (Y=80..82) at corners & center bay divider:
    for px in (-3925, -3921, -3916):
        for pz in (3251, 3254):
            for py in range(80, 83):
                put_framed_post(wb, (px, py, pz), "spruce_wood", axis="y")

    #    Low weathered windbreak wall ONLY behind the West Generator Bay (Z=3251, X=-3924..-3922, Y=80..81)
    for x in (-3924, -3923, -3922):
        wb.set_block(x, 80, 3251, "brown_terracotta")
        wb.set_block(x, 81, 3251, "cyan_terracotta")

    #    Unified Non-Striped Sleek Corrugated Metal Shed Roof at Y=83 (pitches smoothly south -> north!)
    #    Cohesive weathered cyan_concrete sheeting + dark cyan_terracotta south fascia trim — ZERO zebra stripes!
    for x in range(-3925, -3915):
        put_terrain_collapsible(wb, (x, 83, 3254), "cyan_terracotta", (11, 14, 14, 11))
        put_terrain_collapsible(wb, (x, 83, 3253), "cyan_concrete", (8, 11, 11, 8))
        put_terrain_collapsible(wb, (x, 83, 3252), "cyan_concrete", (5, 8, 8, 5))
        put_terrain_collapsible(wb, (x, 83, 3251), "cyan_concrete", (2, 5, 5, 2))

    # 3. SLEEK STEEL WORKLIGHT MAST & UNBROKEN 6-BLOCK raidpack:bunker_cable RUN!
    #    - Slim framed_post steel mast at (-3915, 80..82, 3253) seamlessly meeting the canopy roofline at Y=83
    for py in range(80, 83):
        put_framed_post(wb, (-3915, py, 3253), "cyan_terracotta", axis="y")
    #    - Compact steel junction head inline with roofline (-3915, 83, 3253) + razor-thin 0.3m cantilevered lamp visor (-3914, 83, 3253)
    wb.set_block(-3915, 83, 3253, "cyan_terracotta")
    put_terrain_collapsible(wb, (-3914, 83, 3253), "cyan_terracotta", (6, 6, 4, 4))
    #    - UNBROKEN 6-BLOCK raidpack:bunker_cable from dian_xiang_5 (-3921, 80..81, 3253) -> Worklight Mast (-3915, 3253)!
    #      Vertical riser at (-3921, 82, 3253) backed solidly by center post (-3921, 82, 3254)
    wb.set_block(-3921, 82, 3253, "raidpack:bunker_cable", axis="y", mount="wall_south")
    #      Horizontal ceiling conduit along underside of canopy roof X=-3920..-3916, Y=82, Z=3253 (5 blocks!)
    placed_cables = wb.route_bunker_cable((-3920, 82, 3253), (-3916, 82, 3253), mount="ceiling", require_min_len=5)
    assert placed_cables == 5, f"Expected 5 horizontal ceiling cables, got {placed_cables}"
    wb.features["bunker_cables"] += 1

    # 4. Realistic Half-Height FramedBlocks spruce_wood Log Benches around SOLE Campfire (-3917, 80, 3260)
    #    (Height 9/16 = 0.56 m — natural sitting log height, ZERO giant 1 m wooden walls!)
    for bx, bz in [(-3918, 3262), (-3917, 3262), (-3919, 3260), (-3919, 3259)]:
        put_terrain_collapsible(wb, (bx, 80, bz), "spruce_wood", (9, 9, 9, 9))


# =============================================================================
# DECLARATIVE PROP DRESSING (LayoutSolver — ZERO SILENT DROPS!)
# =============================================================================

def dress_all_props(wb: StudioWorkbench, surf_y: dict[tuple[int, int], int]):
    """Place all camp & Rift storytelling ZCraft props via LayoutSolver and assert every critical prop landed."""
    with wb.create_solver() as solver:
        # Reserve the main 3 m camp walkway (west trail entry -> camp center -> NE scout track)
        solver.reserve_corridor(-3926, -3913, 80, 3256, 3258, height=3, label="camp_main_walkway")
        solver.reserve_corridor(-3896, -3878, 72, 3242, 3246, height=4, label="rift_sw_ravine")

        def must_place(pid: str, pos: tuple[int, int, int], desired_front: str, role: str, group: str, **kw):
            item = solver.try_place_exact(pid, pos, desired_front=desired_front, role=role, group=group, **kw)
            assert item is not None, (
                f"CRITICAL PROP DROPPED: {pid} at {pos} (front={desired_front}) -> "
                f"last_rejected={solver.rejected[-1] if solver.rejected else 'unknown'}"
            )
            return item

        # ---------------------------------------------------------------------
        # A. SOLE ECOLOGIST / ARTIFACT-HUNTER STAGING CAMP (R > 40 m from Rift!)
        # ---------------------------------------------------------------------
        cg = "Лагерь учёных и охотников (Гиблый разлом)"

        # 1. Sheltered Field Generator & Power Hub (West Bay of Expedition Canopy)
        must_place("sfz_fadianji", (-3923, 80, 3252), "south", "Полевой дизель-генератор", cg, require_front_clear=False)
        must_place("sfz_dishangdeqiyoutong", (-3924, 80, 3253), "south", "Канистра топлива", cg, require_front_clear=False)
        must_place("sfz_youtong", (-3925, 80, 3252), "east", "Бочка ГСМ", cg, require_front_clear=False)
        must_place("dian_xiang_5", (-3921, 80, 3253), "east", "Полевой распредщит", cg, require_front_clear=False)

        # 2. Mounted Worklight Mast & Canopy Fixtures (2x deng_1 + sfz_jingdeng beacon)
        must_place("deng_1", (-3914, 82, 3253), "east", "Прожектор мачты лагеря", cg, require_front_clear=False)
        must_place("deng_1", (-3918, 82, 3252), "south", "Подвесной светильник над столом эколога", cg, require_front_clear=False)
        must_place("sfz_jingdeng", (-3915, 84, 3253), "east", "Сигнальный маяк мачты", cg, require_front_clear=False)

        # 3. Military Field Tent (3x3 footprint centered at -3923, 80, 3260 — leaves full 2m clear path behind!)
        must_place("sfz_militarytent", (-3923, 80, 3260), "east", "Полевая армейская палатка", cg, require_front_clear=False)
        must_place("sfz_lvsebeibao", (-3921, 80, 3259), "east", "Рюкзак охотника", cg, require_front_clear=False)
        must_place("sfz_heisebeibao_2", (-3921, 80, 3261), "east", "Полевой вещмешок", cg, require_front_clear=False)
        must_place("sfz_yiliaoxiangzi", (-3920, 80, 3261), "north", "Полевая аптечка", cg, require_front_clear=False)

        # 4. Portable Scientific Analysis Table & Specimen Staging (East Bay of Expedition Canopy)
        desk = must_place("sfz_zmzhuozi", (-3918, 80, 3252), "south", "Полевой аналитический стол", cg, require_front_clear=False)
        must_place("sfz_dengzi", (-3918, 80, 3253), "north", "Складной стул исследователя", cg, require_front_clear=False)
        t_pc = solver.place_tabletop("sfz_diannao", desk, dx=0, dz=0, desired_front="south", role="Полевой анализатор аномалий", group=cg)
        assert t_pc is not None, f"Failed to place tabletop sfz_diannao: {solver.rejected[-1:]}"
        t_lamp = solver.place_tabletop("sfz_taidengai", desk, dx=-1, dz=0, desired_front="south", role="Настольная лампа эколога", group=cg)
        assert t_lamp is not None, f"Failed to place tabletop sfz_taidengai: {solver.rejected[-1:]}"
        # Specimen crate, radiation containment barrel, open medical case, detector box
        must_place("sfz_cangkuxiangzi", (-3914, 80, 3251), "south", "Контейнер для проб и артефактов", cg, require_front_clear=False)
        must_place("sfz_fushetong", (-3914, 80, 3252), "south", "Контейнер радиоактивных образцов", cg, require_front_clear=False)
        must_place("sfz_dakaideyiliaoxiang", (-3916, 80, 3252), "south", "Раскрытый медицинский кейс", cg, require_front_clear=False)
        must_place("sfz_gongjuxiang", (-3913, 80, 3253), "west", "Кейс детекторов и приборов", cg, require_front_clear=False)

        # 5. SOLE Campfire Hearth (EXACTLY ONE sfz_gouhuo in entire ownership zone!)
        must_place("sfz_gouhuo", (-3917, 80, 3260), "east", "Единственное кострище лагеря", cg, require_front_clear=False)

        # 6. Tasteful Camp Floor Clutter (per interior-layout.md Section 8 — strictly outside walkway!)
        camp_clutter = [
            ("sfz_laji_4", (-3916, 80, 3261), "south", "Бытовой мусор у костра"),
            ("sfz_laji_5", (-3919, 80, 3262), "east", "Упаковка пайков у лежака"),
            ("sfz_shuipinglaji", (-3916, 80, 3262), "west", "Пустые бутылки у костра"),
            ("sfz_lajidai", (-3922, 80, 3250), "south", "Мешок мусора за генератором"),
            ("sfz_wenjian_35", (-3917, 80, 3253), "south", "Полевые записи у стола"),
            ("sfz_dishangsanluodemuban", (-3914, 80, 3255), "north", "Щепки тары у мачты"),
            ("sfz_laji_3", (-3920, 80, 3254), "east", "Ветошь у распредщита"),
        ]
        for pid, pos, fr, rl in camp_clutter:
            must_place(pid, pos, fr, rl, cg, require_front_clear=False)

        # 7. Grounded Concrete Survey Benchmark Beacon (-3899, 3244 — NW shoulder of trailhead!)
        mx, mz = -3899, 3244
        cap_y = max(y for y in range(79, 88) if wb.name((mx, y, mz)) == "minecraft:chiseled_stone_bricks")
        must_place("sfz_jingdeng", (mx, cap_y + 1, mz), "west", "Предупреждающий маяк бровки разлома", "Бровка разлома", require_front_clear=False)

        # ---------------------------------------------------------------------
        # B. RIFT INTERIOR SOVIET GEOLOGICAL STORYTELLING PROPS
        # ---------------------------------------------------------------------
        rg = "Архианомалия Гиблый разлом — разрушенный коллектор"

        def seat_on_rift_floor(x: int, z: int) -> int:
            gy = surf_y.get((x, z), 73)
            for y in range(84, 69, -1):
                if wb.name((x, y, z)) not in NON_GROUND:
                    gy = y
                    break
            wb.allow_protected.add((x, gy, z))
            if wb.name((x, gy, z)) == "framedblocks:framed_collapsible_block":
                wb.set_block(x, gy, z, "gravel")
            for ay in (gy + 1, gy + 2, gy + 3):
                if wb.in_bounds((x, ay, z)) and wb.name((x, ay, z)) in PLANTS:
                    wb.allow_protected.add((x, ay, z))
                    wb.put((x, ay, z), state("air"), force=True)
            return gy

        # 1. Abandoned geological expedition crate & detector kit inside the North Sheared Collector apron
        must_place("sfz_cangkuxiangzi", (-3875, 74, 3228), "south", "Брошенный ящик геологоразведки в коллекторе", rg, require_front_clear=False)
        must_place("sfz_gongjuxiang", (-3874, 74, 3230), "west", "Приборный кейс в коллекторе", rg, require_front_clear=False)
        must_place("sfz_dishangsanluodezhuantou", (-3876, 74, 3231), "east", "Осколки бетона на срезе коллектора", rg, require_front_clear=False)

        # 2. Torn Concrete Drain Pipes & Half-Buried Survey Barrels / Rubble on walkable Rift ledges
        rift_props = [
            ("sfz_shuiniguan", -3878, 3234, "west", "Вырванное кольцо дренажной трубы"),
            ("sfz_shuiniguan_1", -3870, 3241, "north", "Обломок бетонного коллектора"),
            ("sfz_shuiniguan", -3866, 3236, "east", "Разбитая секция бетонной трубы"),
            ("sfz_youtong", -3879, 3236, "south", "Смятая техническая бочка"),
            ("sfz_fushetong", -3871, 3234, "west", "Повреждённый контейнер проб"),
            ("sfz_youtong", -3871, 3245, "north", "Ржавая бочка у южного коллектора"),
            ("sfz_yiduizhuantou", -3878, 3232, "east", "Обрушенная кладка коллектора"),
            ("sfz_yiduizhuantou", -3870, 3244, "west", "Битый бетон южного коллектора"),
            ("sfz_dishangsanluodezhuantou", -3882, 3238, "north", "Осколки породы и бетона"),
            ("sfz_dishangsanluodezhuantou", -3868, 3238, "south", "Крошка бетона у разлома"),
            ("sfz_dishangsanluodezhuantou", -3875, 3242, "east", "Осколки у южного среза"),
            ("sfz_dishangsanluodemuban", -3880, 3240, "west", "Сломанная опалубка"),
            ("sfz_laji_5", -3873, 3232, "south", "Технический мусор у коллектора"),
            ("sfz_laji_4", -3877, 3241, "north", "Ошмётки оборудования в разломе"),
            ("sfz_dishangsanluodezhuantou", -3884, 3233, "east", "Обломки под плитой A"),
            ("sfz_dishangsanluodezhuantou", -3866, 3234, "west", "Обломки под плитой B"),
        ]
        for pid, rx, rz, fr, rl in rift_props:
            ry = seat_on_rift_floor(rx, rz)
            must_place(pid, (rx, ry + 1, rz), fr, rl, rg, require_front_clear=False)


# =============================================================================
# RICH NATURAL MEADOW FLORA & BOULDERS (ZERO BARREN FLAT GREEN SQUARES!)
# =============================================================================

def plant_natural_meadow_flora(wb: StudioWorkbench):
    """Plant rich, organic clusters of grass, tall_grass, fern, large_fern, dead_bush,
    and small weathered boulders around the Rift outer rim, ridges, footpath verges, and camp fringes.
    STRICTLY planted only on full solid grass_block/coarse_dirt/podzol (NEVER on collapsible slopes!)."""
    x0, x1, _, _, z0, z1 = ALLOWED_BOUNDS
    planted = Counter()

    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, z1):
            if -3926 <= x <= -3912 and 3250 <= z <= 3264:
                continue
            d_west, _ = dist_to_polyline(x + 0.5, z + 0.5, WEST_FOOTPATH_PTS)
            d_scout, _ = dist_to_polyline(x + 0.5, z + 0.5, SCOUT_TRACK_PTS)
            d_east, _ = dist_to_polyline(x + 0.5, z + 0.5, EAST_EXIT_PTS)
            if d_west <= 2.2 or d_scout <= 2.0 or d_east <= 2.0:
                continue

            r_rift = math.hypot(x - CX, z - CZ)
            r_camp = math.hypot(x - CAMP_CENTER[0], z - CAMP_CENTER[1])
            if not (16.0 <= r_rift <= 48.0 or 6.5 <= r_camp <= 24.0):
                continue

            gy = None
            gn = ""
            for y in range(88, 70, -1):
                n = wb.name((x, y, z))
                if n in AIR:
                    continue
                if n in PLANTS or "leaves" in n or n.endswith(("_log", "_wood")) or n.startswith("zcraft_decorations:"):
                    gy = None
                    break
                gy = y
                gn = n
                break

            if gy is None:
                continue
            if gn not in ("minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:podzol"):
                continue
            if wb.name((x, gy + 1, z)) not in AIR:
                continue

            patch = 0.5 + 0.5 * math.sin(x * 0.19 + z * 0.15) * math.cos(x * 0.11 - z * 0.21)
            h = det_hash(x, gy, z, 919)

            if gn == "minecraft:grass_block" and 24.0 <= r_rift <= 40.0 and h < 0.008 and patch > 0.68:
                if wb.name((x, gy + 2, z)) in AIR:
                    wb.allow_protected.add((x, gy, z))
                    wb.allow_protected.add((x, gy + 1, z))
                    wb.set_block(x, gy, z, "coarse_dirt")
                    put_terrain_collapsible(wb, (x, gy + 1, z), "andesite", (9, 5, 7, 11))
                    planted["boulder"] += 1
                    continue

            if gn in ("minecraft:coarse_dirt", "minecraft:podzol"):
                if r_rift <= 32.0 and h < 0.10:
                    wb.allow_protected.add((x, gy + 1, z))
                    wb.set_block(x, gy + 1, z, "dead_bush")
                    planted["dead_bush"] += 1
                elif h < 0.06:
                    wb.allow_protected.add((x, gy + 1, z))
                    wb.set_block(x, gy + 1, z, "grass")
                    planted["grass"] += 1
                continue

            density = 0.14 + 0.28 * patch
            if h > density:
                continue
            wb.allow_protected.add((x, gy + 1, z))
            pick = det_hash(x, gy, z, 977)
            if pick < 0.56:
                wb.set_block(x, gy + 1, z, "grass")
                planted["grass"] += 1
            elif pick < 0.76:
                wb.set_block(x, gy + 1, z, "fern")
                planted["fern"] += 1
            elif pick < 0.91 and wb.name((x, gy + 2, z)) in AIR:
                wb.allow_protected.add((x, gy + 2, z))
                wb.set_block(x, gy + 1, z, "tall_grass", half="lower")
                wb.set_block(x, gy + 2, z, "tall_grass", half="upper")
                planted["tall_grass"] += 1
            elif wb.name((x, gy + 2, z)) in AIR:
                wb.allow_protected.add((x, gy + 2, z))
                wb.set_block(x, gy + 1, z, "large_fern", half="lower")
                wb.set_block(x, gy + 2, z, "large_fern", half="upper")
                planted["large_fern"] += 1

    for k, v in planted.items():
        wb.features[f"flora_{k}"] = v


# =============================================================================
# SELF-AUDIT INVARIANTS (HARD ASSERTIONS BEFORE PREVIEW / COMMIT!)
# =============================================================================

def assert_invariants(wb: StudioWorkbench):
    """Verify every mandatory audit rule & quality bar programmatically."""
    framed_total = sum(
        1 for b in wb.edits.values()
        if get(b, "Name", "") in ("framedblocks:framed_collapsible_block", "framedblocks:framed_post")
    )
    wb.features["framed_total_authored"] = framed_total
    assert framed_total >= 1500, f"Expected >=1500 FramedBlocks for Gornilo-grade geology, got {framed_total}"

    BANNED_SUBSTRS = ("basalt", "blackstone", "soul_soil", "deepslate", "copper", "green_terracotta", "purple_wool", "orange_concrete", "cyan_wool")
    for p, b in wb.edits.items():
        name = get(b, "Name", "")
        for ban in BANNED_SUBSTRS:
            assert ban not in name, f"Banned block {name} at {p}"
        if name == "minecraft:grass_block":
            props = get(b, "Properties", {}) or {}
            snowy = props.get("snowy")
            val = snowy[1] if isinstance(snowy, tuple) else snowy
            assert val == "false", f"grass_block missing snowy='false' at {p}: {props}"
        elif name == "framedblocks:framed_collapsible_block":
            camo, cprops = framed_camo_state(wb.bes.get(p))
            for ban in BANNED_SUBSTRS:
                assert ban not in camo, f"Banned FramedBlocks camo {camo} at {p}"
            if camo == "minecraft:grass_block":
                assert cprops.get("snowy") == "false", f"Framed grass_block missing snowy='false' at {p}: {cprops}"

    # ZERO double-stacked framed_collapsible_block[grass_block] in any column!
    grass_framed_cols: dict[tuple[int, int], list[int]] = {}
    for p, b in wb.edits.items():
        if get(b, "Name", "") == "framedblocks:framed_collapsible_block":
            camo, _ = framed_camo_state(wb.bes.get(p))
            if camo == "minecraft:grass_block":
                grass_framed_cols.setdefault((p[0], p[2]), []).append(p[1])
    stacked_grass = {k: v for k, v in grass_framed_cols.items() if len(v) > 1}
    assert not stacked_grass, f"Double-stacked framed grass_block columns detected: {list(stacked_grass.items())[:5]}"

    # EXACTLY ONE campfire camp — STRICTLY OUTSIDE R <= 32 m of (-3875, 3238)!
    counts = Counter(p["id"] for p in wb.prop_log)
    assert counts["sfz_gouhuo"] == 1, f"Expected EXACTLY 1 sfz_gouhuo campfire, got {counts['sfz_gouhuo']}"
    assert counts["sfz_militarytent"] == 1, f"Expected 1 sfz_militarytent, got {counts['sfz_militarytent']}"
    assert counts["sfz_fadianji"] == 1, f"Expected 1 sfz_fadianji, got {counts['sfz_fadianji']}"
    assert counts["dian_xiang_5"] >= 1, "Missing dian_xiang_5 breaker box"
    assert counts["deng_1"] >= 2, f"Expected >=2 deng_1 floodlights, got {counts['deng_1']}"
    assert counts["sfz_jingdeng"] >= 2, f"Expected >=2 sfz_jingdeng beacons, got {counts['sfz_jingdeng']}"
    assert counts["sfz_zmzhuozi"] >= 1, "Missing sfz_zmzhuozi analysis table"
    assert counts["sfz_diannao"] >= 1, "Missing sfz_diannao field analyzer"
    assert counts["sfz_taidengai"] >= 1, "Missing sfz_taidengai desk lamp"
    assert counts["sfz_cangkuxiangzi"] >= 2, f"Expected >=2 sfz_cangkuxiangzi crates, got {counts['sfz_cangkuxiangzi']}"
    assert counts["sfz_fushetong"] >= 2, f"Expected >=2 sfz_fushetong specimen drums, got {counts['sfz_fushetong']}"
    assert counts["sfz_shuiniguan"] >= 2, f"Expected >=2 sfz_shuiniguan pipes, got {counts['sfz_shuiniguan']}"

    CAMP_ONLY_PIDS = {"sfz_gouhuo", "sfz_militarytent", "sfz_fadianji", "sfz_zmzhuozi", "dian_xiang_5", "deng_1", "sfz_diannao", "sfz_taidengai"}
    for row in wb.prop_log:
        if row["id"] in CAMP_ONLY_PIDS:
            px, _, pz = row["pos"]
            r = math.hypot(px - CX, pz - CZ)
            assert r > 32.0, f"Camp prop {row['id']} at {row['pos']} is inside lethal Rift exclusion zone (R={r:.1f}m <= 32m)!"

    # Continuous raidpack:bunker_cable >= 6 blocks
    cables = [p for p, b in wb.edits.items() if get(b, "Name", "") == "raidpack:bunker_cable"]
    assert len(cables) >= 6, f"Expected >=6 continuous raidpack:bunker_cable blocks, got {len(cables)}"

    # Exact shared seam handoff X=-3960, Z=3262..3266 matching Builder 08B!
    for z in range(3262, 3267):
        g = wb.name((-3960, 82, z))
        expected = "minecraft:coarse_dirt" if z in (3263, 3264, 3265) else "minecraft:podzol"
        assert g == expected, f"West seam mismatch at {(-3960, 82, z)}: got {g}, expected {expected}"
        for ay in (83, 84, 85):
            assert wb.name((-3960, ay, z)) in AIR, f"West seam blocked at {(-3960, ay, z)}: {wb.name((-3960, ay, z))}"


# =============================================================================
# TIER-1 CORDON ANOMALY ZONE DEFINITIONS (IDEMPOTENT SYNC ON --apply ONLY)
# =============================================================================

def cordon_anomaly_zones() -> list[dict]:
    def oct_poly(cx: int, cz: int, rx: int, rz: int) -> list[dict]:
        pts = []
        for i in range(8):
            a = i * math.pi / 4.0 + math.pi / 8.0
            pts.append({"x": round(cx + rx * math.cos(a)), "y": -64, "z": round(cz + rz * math.sin(a))})
        return pts

    rift_pts = oct_poly(-3875, 3238, 28, 28)
    kissel_pts = oct_poly(-4452, 3654, 12, 20)
    carousel_pts = oct_poly(-3859, 3559, 20, 20)

    def poly_obj(zid: str, ztype: str, label: str, pts: list[dict]) -> dict:
        return {
            "kind": "region",
            "id": zid,
            "type": ztype,
            "label": label,
            "dimensionId": "minecraft:overworld",
            "shape": "polygon",
            "points": pts,
            "min": {"x": min(p["x"] for p in pts), "y": -64, "z": min(p["z"] for p in pts)},
            "max": {"x": max(p["x"] for p in pts), "y": 320, "z": max(p["z"] for p in pts)},
            "chunks": [],
        }

    return [
        poly_obj("cordon_archanomaly_rift", "anomaly_zone_trampoline_dense", "Архианомалия: Гиблый разлом", rift_pts),
        {
            "kind": "region",
            "id": "cordon_electra_tunnel",
            "type": "anomaly_zone_electra",
            "label": "Кордон — Электротоннель",
            "dimensionId": "minecraft:overworld",
            "shape": "box",
            "min": {"x": -4277, "y": 72, "z": 3457},
            "max": {"x": -4268, "y": 79, "z": 3482},
            "chunks": [],
        },
        poly_obj("cordon_west_kissel", "anomaly_zone_kissel", "Кордон — Токсичная заводь", kissel_pts),
        poly_obj("cordon_east_carousel", "anomaly_zone_carousel", "Кордон — Гравитационная поляна", carousel_pts),
    ]


def sync_cordon_anomaly_zones(apply: bool = False):
    new_zones = cordon_anomaly_zones()
    new_ids = {z["id"] for z in new_zones}
    data = json.loads(CANONICAL_ZONES.read_text(encoding="utf-8"))
    objs = data["objects"]

    protected = [o for o in objs if o["id"].startswith(("cordon_spawn_", "cordon_exfil_"))]
    for nz in new_zones:
        mn, mx = nz["min"], nz["max"]
        for pr in protected:
            if pr["kind"] == "point":
                px, pz = pr["position"]["x"], pr["position"]["z"]
                assert not (mn["x"] - 16 <= px <= mx["x"] + 16 and mn["z"] - 16 <= pz <= mx["z"] + 16), (
                    f"Anomaly {nz['id']} too close to spawn {pr['id']}!"
                )
            elif pr["kind"] == "region":
                pmn, pmx = pr["min"], pr["max"]
                assert not (
                    mx["x"] >= pmn["x"] - 16 and mn["x"] <= pmx["x"] + 16
                    and mx["z"] >= pmn["z"] - 16 and mn["z"] <= pmx["z"] + 16
                ), f"Anomaly {nz['id']} overlaps exfil {pr['id']}!"

    kept = [o for o in objs if o["id"] not in new_ids]
    data["objects"] = kept + new_zones
    encoded = (json.dumps(data, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    print(f"ZONES_VERIFIED: {len(new_zones)} Tier-1 Cordon anomaly zones (total objects={len(data['objects'])})")

    if not apply:
        return
    bak_dir = REPO_ROOT / "_dev/backups" / ("cordon-zones-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
    bak_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(CANONICAL_ZONES, bak_dir / "canonical_raidpack_zones.json")
    if WORLD_ZONES.exists():
        shutil.copy2(WORLD_ZONES, bak_dir / "world_raidpack_zones.json")
    CANONICAL_ZONES.write_bytes(encoded)
    WORLD_ZONES.write_bytes(encoded)
    assert CANONICAL_ZONES.read_bytes() == WORLD_ZONES.read_bytes()
    print(f"ZONES_APPLIED_AND_SYNCED: backup={bak_dir}")


# =============================================================================
# PLAN ASSEMBLY, STANDALONE PREVIEW EXPORT & WIDE-CONTEXT GPU VERIFICATION RENDERS
# =============================================================================

def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    exact_h, top_y, top_mat = sample_live_surface(view)
    clear_interfering_trees_bfs(wb, top_y)
    surf_y, _ = build_tectonic_rift_and_camp_terrain(wb, exact_h, top_y, top_mat)
    build_rift_story_structures(wb, surf_y)
    build_footpaths(wb, top_y)
    build_sole_staging_camp(wb)
    dress_all_props(wb, surf_y)
    plant_natural_meadow_flora(wb)
    assert_invariants(wb)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Materialize a standalone preview world copy (NEVER modifies saves/projecty-world!)."""
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    for zfile in ("project_y_zones.json", "raidpack_zones.json"):
        zsrc = WORLD_DEFAULT / zfile
        if zsrc.exists():
            shutil.copy2(zsrc, preview_dir / zfile)

    paths, changes = stage_plan(wb, reg_dir)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )

    staged_names = {Path(raw).name for raw in paths}
    for rx in (-9, -8, -7):
        for rz in (5, 6, 7):
            rname = f"r.{rx}.{rz}.mca"
            if rname not in staged_names:
                src = WORLD_DEFAULT / "region" / rname
                if src.exists():
                    shutil.copy2(src, reg_dir / rname)


def render_verification_suite(preview_dir: Path, renders_dir: Path, verify_report: dict | None = None):
    """Render WIDE +50 m aerials, User Screenshot #2 exact angle, ridge silhouettes, Rift interior
    collector & slabs, sole staging camp close-up, and CAD walkability cutaway."""
    from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, make_contact_sheet, render_cutaway_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    renders_dir.mkdir(parents=True, exist_ok=True)
    pview = WorldView(preview_dir)
    overlay = PlanOverlay(view=pview)

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        # 1. WIDE +50m AERIALS, EXACT USER SCREENSHOT #2 & EYE-LEVEL SEAM FOOTPATH ARRIVAL
        wide_box = (-3972, -3816, 68, 104, 3184, 3292)
        mesh_wide = build_gpu_mesh(overlay, hd_assets, wide_box, whitebox=False)
        aerial_imgs = insp.render_views(
            mesh_wide,
            [
                {
                    "label": "1A. Wide +50m High Bird's-Eye (Seam Footpath -> Sole Camp -> Tectonic Rift)",
                    "eye": [-3898.0, 178.0, 3296.0],
                    "target": [-3894.0, 77.0, 3242.0],
                    "fov": 68.0,
                },
                {
                    "label": "1B. EXACT User Screenshot #2 Angle (-3883,87,3246 -> SW Camp & Meadow)",
                    "eye": [-3883.0, 87.0, 3246.0],
                    "target": [-3919.0, 79.5, 3258.0],
                    "fov": 74.0,
                },
                {
                    "label": "1C. West Seam Footpath Player POV (Curving SE around Giant Spruce -> Camp)",
                    "eye": [-3959.2, 84.2, 3265.2],
                    "target": [-3944.0, 80.2, 3267.5],
                    "fov": 76.0,
                },
                {
                    "label": "1D. Wide Oblique from NE (Uplifted Pressure Ridges, Rift Core & Distant SW Camp)",
                    "eye": [-3834.0, 106.0, 3202.0],
                    "target": [-3882.0, 76.0, 3242.0],
                    "fov": 70.0,
                },
            ],
            size=(880, 500),
            outdoor=True,
        )
        p1 = renders_dir / "01_wide_aerial_and_screenshot2.png"
        make_contact_sheet(aerial_imgs, cols=2, title="10A Arch-Anomaly 'Гиблый разлом' — Wide +50m Aerial & User Screenshot #2 Angle").save(p1)

        # 2. TECTONIC RIDGE SILHOUETTES & RIFT GEOLOGY (Full-tree, full-camp bounding box — ZERO render clipping!)
        rift_box = (-3934, -3824, 68, 104, 3190, 3282)
        mesh_rift = build_gpu_mesh(overlay, hd_assets, rift_box, whitebox=False)
        geo_imgs = insp.render_views(
            mesh_rift,
            [
                {
                    "label": "2A. Low-Angle Tectonic Ridge Silhouette from SW Rim Scout Track (Looking NE)",
                    "eye": [-3907.0, 83.2, 3252.0],
                    "target": [-3874.0, 77.2, 3234.0],
                    "fov": 74.0,
                },
                {
                    "label": "2B. Low-Angle Tectonic Ridge Silhouette from East Meadow (Looking West-NW)",
                    "eye": [-3840.0, 82.2, 3238.5],
                    "target": [-3876.0, 77.0, 3238.0],
                    "fov": 74.0,
                },
                {
                    "label": "2C. Rift Basin Overview from SW Rim (Single-Layer Geology, Collector & Slabs)",
                    "eye": [-3899.0, 93.0, 3259.0],
                    "target": [-3874.0, 74.0, 3236.0],
                    "fov": 70.0,
                },
                {
                    "label": "2D. Rift Basin Overview from SE Crest (NW Ridge, Collector & Distant Camp)",
                    "eye": [-3853.0, 91.0, 3257.0],
                    "target": [-3876.0, 75.0, 3232.0],
                    "fov": 70.0,
                },
            ],
            size=(880, 500),
            outdoor=True,
        )
        p2 = renders_dir / "02_tectonic_ridges_and_geology.png"
        make_contact_sheet(geo_imgs, cols=2, title="10A Arch-Anomaly 'Гиблый разлом' — Uplifted Tectonic Ridges & Single-Layer Geology").save(p2)

        # 3. RIFT INTERIOR EYE-LEVEL: SHEARED COLLECTOR, TILTED SLABS, REBAR & CORE FISSURE
        int_imgs = insp.render_views(
            mesh_rift,
            [
                {
                    "label": "3A. SW Ravine Walk-In Descent Eye-Level (Looking NE into Core & North Collector)",
                    "eye": [-3891.0, 79.2, 3245.5],
                    "target": [-3875.0, 74.2, 3232.0],
                    "fov": 80.0,
                },
                {
                    "label": "3B. Core Chasm Eye-Level — North Sheared Concrete Collector, Rebar & Expedition Crate",
                    "eye": [-3876.5, 74.6, 3237.5],
                    "target": [-3875.0, 74.8, 3228.0],
                    "fov": 80.0,
                },
                {
                    "label": "3C. Core Chasm Eye-Level — South Offset Sheared Collector, Pipes & Dark Fissure",
                    "eye": [-3876.0, 74.8, 3235.0],
                    "target": [-3872.5, 74.0, 3246.0],
                    "fov": 80.0,
                },
                {
                    "label": "3D. Tilted Embedded Concrete Slab A with Bent Rebar & Smooth NW Fault Cliff",
                    "eye": [-3879.0, 75.8, 3236.0],
                    "target": [-3884.0, 76.2, 3230.0],
                    "fov": 78.0,
                },
            ],
            size=(880, 500),
            outdoor=True,
        )
        p3 = renders_dir / "03_rift_interior_collector_and_slabs.png"
        make_contact_sheet(int_imgs, cols=2, title="10A Arch-Anomaly 'Гиблый разлом' — Rift Interior, Sheared Collector & Slabs").save(p3)

        # 4. SOLE STAGING CAMP CLOSE-UP (Unified Expedition Canopy, Continuous Cable, Worklight Mast, Tent, Campfire)
        camp_box = (-3934, -3904, 76, 92, 3244, 3272)
        mesh_camp = build_gpu_mesh(overlay, hd_assets, camp_box, whitebox=False)
        camp_imgs = insp.render_views(
            mesh_camp,
            [
                {
                    "label": "4A. Sole Staging Camp Overview from SE (Unified Canopy, Tent, Campfire & Rift Trail)",
                    "eye": [-3907.5, 86.0, 3268.0],
                    "target": [-3919.5, 80.5, 3256.5],
                    "fov": 72.0,
                },
                {
                    "label": "4B. Field Canopy — Generator, Breaker Panel, Unbroken bunker_cable & Worklight Mast",
                    "eye": [-3914.0, 81.8, 3259.5],
                    "target": [-3920.5, 81.4, 3252.5],
                    "fov": 78.0,
                },
                {
                    "label": "4C. Scientific Analysis Desk Under Canopy (Analyzer, Lamp, Specimen Crates & Mast)",
                    "eye": [-3912.5, 81.8, 3257.0],
                    "target": [-3917.8, 81.0, 3252.2],
                    "fov": 78.0,
                },
                {
                    "label": "4D. Campfire Hearth, Half-Height Log Benches, Military Tent & Canopy Silhouette",
                    "eye": [-3924.5, 82.0, 3264.5],
                    "target": [-3916.5, 80.8, 3255.5],
                    "fov": 76.0,
                },
            ],
            size=(880, 500),
            outdoor=True,
        )
        p4 = renders_dir / "04_sole_staging_camp_closeup.png"
        make_contact_sheet(camp_imgs, cols=2, title="10A Sole Ecologist/Hunter Staging Camp — Unified Canopy, Cable, Mast & Tent").save(p4)

        # 5. TOP-DOWN WALKABILITY CAD & RELIEF SECTION
        cad = CadOverlayData.from_verify_report(verify_report) if verify_report else None
        p5 = renders_dir / "05_cutaway_walkability_cad.png"
        render_cutaway_sheet(
            insp,
            overlay,
            (-3960, -3836, 70, 90, 3206, 3274),
            clip_y=88,
            cad_overlay=cad,
            whitebox=False,
            title="10A Arch-Anomaly & Sole Camp — Full Seam-to-Rift Walkability CAD Overlay",
        ).save(p5)

    print("RENDERS_SAVED:", [str(p1), str(p2), str(p3), str(p4), str(p5)])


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
            sync_cordon_anomaly_zones(apply=False)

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
        backup_prefix="projecty-cordon-10a-archanomaly-",
        description="Wave 2 10A: Arch-Anomaly 'Гиблый разлом' (Gornilo-Grade Tectonic Rift) & Sole Staging Camp",
        verify_bbox=VERIFY_BBOX,
        verify_spec=VERIFY_SPEC,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("TERRAIN_RESULT:", res)
    sync_cordon_anomaly_zones(apply=args.apply)


if __name__ == "__main__":
    main()
