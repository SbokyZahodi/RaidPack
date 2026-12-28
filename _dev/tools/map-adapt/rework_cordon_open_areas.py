"""Wave 2 (Builder 10B): Cordon Open Areas, Highway Fleet (S20, S23, S25+S27),
Wired Highway Power Line, Micro-POIs (M1, M2, M3, M5, S39) & North Yard South Gate Road Link.

Complete architectural redesign to Svalka Depot / Motor Yard standard:
  1. North Yard South Gate Road Link (Z=3173..3263): Picks up Builder 02's South Gate apron at Z=3173,
     removes obstructing axis oaks root-to-top-leaf, grades a 5-6m weathered gravel/dirt track joining
     the live Cordon gravel trail to Pig Farm.
  2. S23 Soviet Bus Stop (-4141..-4137, 74, 3611..3618): Rotated 180 deg to face STRICTLY WEST (-X)
     directly toward the highway with a flush paved pull-off bay, weathered Soviet concrete/brick/peeling
     plaster, cantilevered FramedBlocks roof overhang, west-facing benches, bin, bus signpost & guardrail.
  3. S20 Soviet LAZ-695/PAZ-672 Bus (-4201..-4198, 75, 3695..3707): Moved out of the ravine onto the
     live east highway shoulder just south of the culvert exit (highway >=12m unobstructed!), gravel skid
     ruts off asphalt, low 0.375m FramedBlocks clearance skirt, recessed wheel arches, black_wool tires,
     bumpers, radiator grille, headlights, sloped windshield, cream/faded steel/rust palette, walkable
     interior aisle & passenger seats; legacy ravine bus 100% demolished & grassed over.
  4. S25+S27 Roadside Military Trailer & Ambush (-4281..-4271, 75, 3736..3752): 100% wipe of all 37
     leftover Stalwar emerald_block cubes & wool junk; low-clearance 4-wheel cargo trailer with A-frame
     drawbar hitch, weathered timber/steel bed, partial olive canvas bow (lapis_ore), real ZCraft cargo
     crates inside bed, sloped rear ramp & angled roadside ambush cover (highway 100% clear).
  5. M5 Fork Ambush (-4115..-4092, 74, 3615..3631): Moved out of deep forest onto the real ATP gravel
     road bend (strictly west of ATP exclusion X<=-4083), flanking both shoulders with >=5.5m open road.
  6. M3 Soviet KTP Brick Drainage Substation (-3849..-3831, 80, 3598..3615): Moved strictly off the
     live gravel road onto the north shoulder with a 4m service apron, red-brick KTP transformer kiosk,
     interior deng_1 + bunker_cable + switchgear, broken PO-2 concrete & mesh fence, and 2 wired power
     poles feeding rooftop HV insulators via overhead raidpack:bunker_cable.
  7. M2 Tactical Zigzag Trench + Roofed Dugout (-4267..-4241, 85..86, 3180..3195): Moved out of deep
     forest onto the open elevated overlook ridge south of North Yard (Z>=3180, >40m west of Bunker S24)
     with 60+m southern firing sightline, spruce_wood timber revetment, sloped FramedBlocks earth parapet,
     roofed log-and-earth dugout nook & bidirectional exit ramps.
  8. S39 East Overlook Recon Post (-3782..-3772, 83, 3457..3467): 100% wipe of all 32 leftover Stalwar
     emerald_block cubes & junk; removes only 2 vista-blocking oaks root-to-top-leaf; distinctive
     camouflaged recon observation post (stone/sandbag crest parapet + olive camo lean-to awning on
     spruce_wood posts + field radio/ammo spotting station; zero tent/campfire clone).
  9. M1 West Covert Stalker Hideout (-4374..-4364, 79..81, 3608..3617): Organically tucked against a
     natural rock outcrop & fallen spruce_wood trunk on the hillside slope (no circular level pad, no
     tent clone) with low camo tarp shelter, ringed stone firepit & covert stash.
 10. Auto-Tracked Wired Highway Power Line + Safe Natural Deadwood & Boulders: Traces live east highway
     shoulder from South KPP to North Yard (4-6m off asphalt, ~28-34m spacing, strictly outside all 14
     exclusion zones + 6m buffer), real sagging overhead raidpack:bunker_cable spans + 2 broken poles
     with snapped dangling vertical cables; all boulders/spruce_wood logs >=10m off every road & rail.

Dry-run by default; NEVER combines --apply with --preview-dir.
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from collections import Counter, deque
from pathlib import Path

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
from scene_assets import WORLD_DEFAULT  # noqa: E402

# Strict overall edit bounds (Z >= 3173 guarantees zero overlap into North Yard Z<=3172!)
ALLOWED_BOUNDS = (-4460, -3710, 62, 114, 3173, 4148)

# 14 Hard Spatial Exclusion Zones (raw bounds: name -> (x0, x1, z0, z1))
# All zones enforce a +6m buffer (except the explicitly approved North Yard South Gate
# road connector strip X=-4315..-4296, Z=3173..3178 which connects to Builder 02 at Z=3172).
EXCLUSION_ZONES: dict[str, tuple[int, int, int, int]] = {
    "North_Yard_01_02_03": (-4368, -4205, 2995, 3172),
    "ATP_04": (-4076, -3944, 3606, 3714),
    "Sidorovich_Rookie_Village_05": (-4470, -4350, 3765, 3850),
    "South_KPP_Accepted": (-4405, -4268, 4156, 4286),
    "Bridge_S40_Elevator_06AB": (-4214, -4088, 3436, 3582),
    "Electra_Tunnel_07A": (-4290, -4250, 3412, 3502),
    "Railcar_S18_07B": (-3930, -3852, 3376, 3440),
    "East_Rail_Portal_07C": (-3732, -3650, 3292, 3344),
    "Pig_Farm_08A": (-4232, -4140, 3288, 3368),
    "NE_Hamlet_08B": (-4112, -3961, 3252, 3336),
    "Bunker_S24_09A": (-4194, -4140, 3198, 3242),
    "Toxic_Pond_S14_09B": (-4474, -4408, 3608, 3700),
    "East_Outpost_S26_S32_09C": (-3818, -3710, 3642, 3710),
    "Arch_Anomaly_Rift_10A": (-3964, -3820, 3186, 3290),
}
EXCLUSION_BUFFER = 6
SOUTH_GATE_CONNECTOR_WINDOW = (-4316, -4295, 3173, 3178)

# Cordon anomaly & spawn/exfil safety boxes (no poles/props/boulders inside)
ZONE_NO_BUILD: list[tuple[str, int, int, int, int]] = [
    ("cordon_exfil_south", -4346, -4324, 4109, 4131),
    ("cordon_spawn_south", -4342, -4328, 3963, 3977),
    ("cordon_spawn_west", -4408, -4392, 3442, 3458),
    ("cordon_spawn_east", -3723, -3707, 3372, 3388),
    ("cordon_east_carousel", -3880, -3838, 3538, 3580),
    ("cordon_west_kissel", -4466, -4438, 3633, 3675),
    ("cordon_archanomaly_rift", -3905, -3845, 3208, 3268),
]

# Verification bounding boxes for all 9 sites + power line sample span
VERIFY_BBOXES: dict[str, tuple[int, int, int, int, int, int]] = {
    "SOUTH_GATE_ROAD": (-4316, -4278, 74, 98, 3173, 3264),
    "S23_BUS_STOP": (-4154, -4132, 71, 84, 3604, 3628),
    "S20_BUS": (-4212, -4190, 68, 84, 3691, 3712),
    "S25_S27_TRAILER": (-4288, -4266, 72, 84, 3733, 3758),
    "M5_ATP_FORK": (-4120, -4086, 71, 84, 3611, 3636),
    "M3_SUBSTATION": (-3854, -3826, 77, 94, 3594, 3618),
    "M2_TRENCH": (-4273, -4236, 80, 94, 3179, 3200),
    "S39_OVERLOOK": (-3791, -3766, 79, 92, 3452, 3473),
    "M1_HIDEOUT": (-4379, -4360, 76, 88, 3605, 3622),
    "POWER_LINE_SOUTH": (-4360, -4334, 71, 88, 3960, 4040),
}

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:cornflower",
    "minecraft:oxeye_daisy", "minecraft:azure_bluet", "minecraft:allium", "minecraft:blue_orchid",
    "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip", "minecraft:pink_tulip",
    "minecraft:lily_of_the_valley", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush",
    "minecraft:peony", "minecraft:vine", "minecraft:snow", "minecraft:moss_carpet",
}

ROAD_MATS = {
    "minecraft:stone", "minecraft:cobblestone", "minecraft:smooth_stone", "minecraft:andesite",
    "minecraft:stone_bricks", "minecraft:cracked_stone_bricks", "minecraft:obsidian",
    "minecraft:gray_concrete", "minecraft:black_concrete", "minecraft:clay",
    "minecraft:gray_wool", "minecraft:black_wool", "minecraft:snow_block",
}

GRAVEL_TRAIL_MATS = {"minecraft:gravel", "minecraft:coarse_dirt", "minecraft:dirt_path"}

NATURAL_SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand",
}

# Banned/ugly blocks we strictly refuse to emit anywhere in our build
BANNED_EMIT_BLOCKS = {
    "minecraft:emerald_block", "minecraft:gold_block", "minecraft:diamond_block", "minecraft:lapis_block",
    "minecraft:melon", "minecraft:sponge", "minecraft:pumpkin", "minecraft:cobweb",
    "minecraft:green_terracotta", "minecraft:cyan_wool", "minecraft:black_concrete",
    "minecraft:purple_wool", "minecraft:orange_concrete", "minecraft:oak_fence",
    "minecraft:chain", "minecraft:barrel", "minecraft:red_bed", "minecraft:crafting_table",
    "minecraft:lantern", "minecraft:soul_lantern", "minecraft:torch", "minecraft:wall_torch",
    "minecraft:redstone_lamp", "minecraft:glowstone", "minecraft:sea_lantern", "minecraft:end_rod",
}


# =============================================================================
# SPATIAL SAFETY & PRIMITIVE HELPERS
# =============================================================================

def in_exclusion(x: int, z: int, *, allow_south_gate_connector: bool = False) -> str | None:
    """Return exclusion zone name if (x, z) violates any exclusion zone + 6m buffer."""
    for name, (x0, x1, z0, z1) in EXCLUSION_ZONES.items():
        if name == "North_Yard_01_02_03":
            if z <= z1 and (x0 - EXCLUSION_BUFFER) <= x <= (x1 + EXCLUSION_BUFFER) and z >= (z0 - EXCLUSION_BUFFER):
                return name
            if (x0 - EXCLUSION_BUFFER) <= x <= (x1 + EXCLUSION_BUFFER) and (z1 + 1) <= z <= (z1 + EXCLUSION_BUFFER):
                sx0, sx1, sz0, sz1 = SOUTH_GATE_CONNECTOR_WINDOW
                if allow_south_gate_connector and sx0 <= x <= sx1 and sz0 <= z <= sz1:
                    continue
                return f"{name}_buffer"
        else:
            if (x0 - EXCLUSION_BUFFER) <= x <= (x1 + EXCLUSION_BUFFER) and (z0 - EXCLUSION_BUFFER) <= z <= (z1 + EXCLUSION_BUFFER):
                return name
    return None


def in_zone_no_build(x: int, z: int) -> str | None:
    for name, x0, x1, z0, z1 in ZONE_NO_BUILD:
        if x0 <= x <= x1 and z0 <= z <= z1:
            return name
    return None


def _allow_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, *, allow_connector: bool = False):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if in_exclusion(x, z, allow_south_gate_connector=allow_connector):
                continue
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                if not wb.in_bounds(p):
                    continue
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest", "minecraft:trapped_chest"):
                    continue
                wb.allow_protected.add(p)


def set_grass(wb: StudioWorkbench, x: int, y: int, z: int):
    wb.set_block(x, y, z, "grass_block", snowy="false")


def put_framed_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    full = material if ":" in material else "minecraft:" + material
    assert full not in BANNED_EMIT_BLOCKS, f"Banned framed_post camo {full} at {pos}"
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
    wb.put(pos, state("framedblocks:framed_post", axis=axis, solid="true", waterlogged="false"), be)
    wb.features["framed_posts"] += 1


def put_col_grass(wb: StudioWorkbench, pos: tuple[int, int, int], depths: tuple[int, int, int, int], *, face: str = "up"):
    wb.put_collapsible(pos, "grass_block", face, depths, camo_props={"snowy": "false"})


def _surface_y(wb: StudioWorkbench, x: int, z: int, y_hi: int = 104, y_lo: int = 62) -> int:
    for y in range(y_hi, y_lo - 1, -1):
        n = wb.name((x, y, z))
        if n in AIR or n in PLANTS or "leaves" in n or "_log" in n or "_wood" in n:
            continue
        return y
    return y_lo


def _orig_surface_y(view: WorldView, x: int, z: int, y_hi: int = 104, y_lo: int = 62) -> tuple[int, str]:
    for y in range(y_hi, y_lo - 1, -1):
        b = view.block((x, y, z))
        n = get(b, "Name")
        if n in AIR or n in PLANTS or "leaves" in n or "_log" in n or "_wood" in n:
            continue
        if n.startswith("framedblocks:"):
            be = view.entities.get((x, y, z), {})
            camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
            if camo:
                return y, camo
        return y, n
    return y_lo, "minecraft:air"


def _coherent_ground(x: int, z: int, mat: str) -> str:
    wave = math.sin(x * 0.27 + z * 0.21) + 0.5 * math.cos(x * 0.17 - z * 0.25)
    if mat == "smooth_stone":
        return "clay" if wave > 0.78 else ("stone" if wave < -0.75 else "smooth_stone")
    if mat == "gravel":
        return "coarse_dirt" if wave > 0.55 else "gravel"
    if mat == "podzol":
        return "coarse_dirt" if wave > 0.48 else "podzol"
    return "podzol" if wave > 0.72 else "coarse_dirt"


def remove_tree_completely(
    wb: StudioWorkbench,
    seed_x: int,
    seed_z: int,
    *,
    max_r: int = 7,
    max_h: int = 24,
    allow_connector: bool = False,
) -> int:
    """Remove an obstructing tree 100% cleanly from root trunk to highest leaf (ZERO sliced canopies!)."""
    gy = _surface_y(wb, seed_x, seed_z)
    logs_q: deque[tuple[int, int, int]] = deque()
    cleared_logs: set[tuple[int, int, int]] = set()

    # Locate trunk start within +-1 around seed
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            for dy in range(0, 5):
                p = (seed_x + dx, gy + dy, seed_z + dz)
                if not wb.in_bounds(p) or in_exclusion(p[0], p[2], allow_south_gate_connector=allow_connector):
                    continue
                n = wb.name(p)
                if "_log" in n or "_wood" in n:
                    logs_q.append(p)
                    cleared_logs.add(p)

    if not logs_q:
        return 0

    # 26-connected flood-fill of all trunk & branch logs
    while logs_q:
        cx, cy, cz = logs_q.popleft()
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    if dx == 0 and dy == 0 and dz == 0:
                        continue
                    np = (cx + dx, cy + dy, cz + dz)
                    if np in cleared_logs or not wb.in_bounds(np):
                        continue
                    if abs(np[0] - seed_x) > max_r or abs(np[2] - seed_z) > max_r or np[1] > gy + max_h or np[1] < gy - 1:
                        continue
                    if in_exclusion(np[0], np[2], allow_south_gate_connector=allow_connector):
                        continue
                    nn = wb.name(np)
                    if "_log" in nn or "_wood" in nn:
                        cleared_logs.add(np)
                        logs_q.append(np)

    # Identify surviving nearby logs outside cleared_logs so we don't bite into an adjacent healthy tree
    bx0 = min(p[0] for p in cleared_logs) - 5
    bx1 = max(p[0] for p in cleared_logs) + 5
    by0 = max(62, min(p[1] for p in cleared_logs) - 1)
    by1 = min(113, max(p[1] for p in cleared_logs) + 6)
    bz0 = min(p[2] for p in cleared_logs) - 5
    bz1 = max(p[2] for p in cleared_logs) + 5

    other_logs: list[tuple[int, int, int]] = []
    for x in range(bx0 - 3, bx1 + 4):
        for z in range(bz0 - 3, bz1 + 4):
            for y in range(by0, by1 + 1):
                p = (x, y, z)
                if p in cleared_logs or not wb.in_bounds(p):
                    continue
                nn = wb.name(p)
                if "_log" in nn or "_wood" in nn:
                    other_logs.append(p)

    to_clear: set[tuple[int, int, int]] = set(cleared_logs)
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            if in_exclusion(x, z, allow_south_gate_connector=allow_connector):
                continue
            for y in range(by0, by1 + 1):
                p = (x, y, z)
                if not wb.in_bounds(p) or p in to_clear:
                    continue
                if "leaves" not in wb.name(p):
                    continue
                d_cleared = min(max(abs(x - lx), abs(y - ly), abs(z - lz)) for lx, ly, lz in cleared_logs)
                if d_cleared <= 4:
                    d_other = min((max(abs(x - ox), abs(y - oy), abs(z - oz)) for ox, oy, oz in other_logs), default=99)
                    if d_cleared <= d_other:
                        to_clear.add(p)

    for p in to_clear:
        wb.allow_protected.add(p)
        wb.put(p, state("air"), force=True)

    # Restore grass on stump footprint
    for lx, ly, lz in cleared_logs:
        if ly <= gy + 1 and wb.name((lx, gy, lz)) in ("minecraft:dirt", "minecraft:air"):
            if not in_exclusion(lx, lz, allow_south_gate_connector=allow_connector):
                set_grass(wb, lx, gy, lz)

    wb.features["trees_removed_clean"] += 1
    return len(to_clear)


def _must_place(solver, pid: str, pos: tuple[int, int, int], desired_front: str, *, role: str, group: str, allow_tabletop: bool = False):
    """Place a critical prop via LayoutSolver and ASSERT it actually landed (zero silent drops!)."""
    res = solver.try_place_exact(
        pid,
        pos,
        desired_front=desired_front,
        role=role,
        group=group,
        require_front_clear=False,
        allow_tabletop=allow_tabletop,
    )
    if res is None:
        reason = solver.rejected[-1] if solver.rejected else "unknown"
        raise AssertionError(f"CRITICAL PROP FAILED TO LAND: {pid} at {pos} (front={desired_front}, group={group}): {reason}")
    return res


def _blend_single_layer_skirt(wb: StudioWorkbench, pad_cells: dict[tuple[int, int], int], *, ring: int = 3, allow_connector: bool = False):
    """Smooth single-layer terrain skirt around a graded pad using grass_block[snowy=false] + FramedBlocks slopes."""
    all_pts = list(pad_cells.keys())
    x0 = min(p[0] for p in all_pts) - ring
    x1 = max(p[0] for p in all_pts) + ring
    z0 = min(p[1] for p in all_pts) - ring
    z1 = max(p[1] for p in all_pts) + ring

    # Record untouched ground heights first
    orig_y: dict[tuple[int, int], int] = {}
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            if (x, z) in pad_cells:
                orig_y[(x, z)] = pad_cells[(x, z)]
            else:
                orig_y[(x, z)] = _surface_y(wb, x, z)

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x, z) in pad_cells or in_exclusion(x, z, allow_south_gate_connector=allow_connector):
                continue
            # Distance to closest pad cell
            best_d = 99.0
            best_py = orig_y[(x, z)]
            for px, pz in all_pts:
                if abs(px - x) <= ring and abs(pz - z) <= ring:
                    d = math.hypot(px - x, pz - z)
                    if d < best_d:
                        best_d = d
                        best_py = pad_cells[(px, pz)]
            if best_d > ring + 0.2:
                continue
            ny = orig_y[(x, z)]
            cur_top = wb.name((x, ny, z))
            if cur_top in ROAD_MATS:
                continue  # NEVER overwrite active highway asphalt!
            diff = ny - best_py
            max_step = max(1, int(round(best_d)))
            if abs(diff) > max_step:
                ty = best_py + (max_step if diff > 0 else -max_step)
                _allow_box(wb, x, x, min(ny, ty) - 2, max(ny, ty) + 4, z, z, allow_connector=allow_connector)
                for y in range(min(ny, ty) - 2, ty):
                    wb.set_block(x, y, z, "dirt")
                set_grass(wb, x, ty, z)
                for y in range(ty + 1, max(ny, ty) + 4):
                    if wb.name((x, y, z)) not in AIR and "leaves" not in wb.name((x, y, z)) and "_log" not in wb.name((x, y, z)):
                        wb.put((x, y, z), state("air"), force=True)
                orig_y[(x, z)] = ty
            elif best_d <= 1.5 and diff == -1:
                # Single-layer grass collapsible slope transitioning cleanly from pad edge down 1 block
                _allow_box(wb, x, x, best_py - 1, best_py + 2, z, z, allow_connector=allow_connector)
                # Compute per-corner heights (NW, SW, SE, NE) in 0..16 for face='up' at y=best_py
                corners = []
                for cdx, cdz in ((-0.5, -0.5), (-0.5, 0.5), (0.5, 0.5), (0.5, -0.5)):
                    # Check if neighboring cells toward corner are at best_py
                    nx1 = x + (-1 if cdx < 0 else 1)
                    nz1 = z + (-1 if cdz < 0 else 1)
                    hi = (
                        orig_y.get((nx1, z), ny) >= best_py
                        or orig_y.get((x, nz1), ny) >= best_py
                        or orig_y.get((nx1, nz1), ny) >= best_py
                    )
                    corners.append(15 if hi else 3)
                if max(corners) > 3 and min(corners) < 15:
                    wb.set_block(x, ny, z, "dirt")
                    put_col_grass(wb, (x, best_py, z), tuple(corners))
                    if wb.name((x, best_py + 1, z)) in PLANTS:
                        wb.put((x, best_py + 1, z), state("air"), force=True)


# =============================================================================
# 1. NORTH YARD SOUTH GATE ROAD LINK (Z=3173..3263)
# =============================================================================

def build_north_yard_south_gate_road(wb: StudioWorkbench):
    """Pick up Builder 02's South Gate apron at Z=3173 (X=-4311..-4302, Y=85), remove axis oaks
    root-to-top-leaf, and grade a natural 5-6m Soviet gravel/dirt track curving cleanly SE into the
    live Cordon gravel road / Pig Farm NW trail at (-4285, 77, 3262).
    """
    # Centerline waypoints from Builder 02 handoff (Z=3173) to existing gravel trail (Z=3262)
    waypoints = [
        (-4306.5, 3173.0),
        (-4305.5, 3183.0),
        (-4302.5, 3196.0),
        (-4298.0, 3212.0),
        (-4293.0, 3230.0),
        (-4288.0, 3248.0),
        (-4285.0, 3262.0),
    ]

    def center_x(z: int) -> float:
        for i in range(len(waypoints) - 1):
            x0, z0 = waypoints[i]
            x1, z1 = waypoints[i + 1]
            if z0 <= z <= z1:
                t = (z - z0) / max(1.0, z1 - z0)
                return x0 + (x1 - x0) * t
        return waypoints[-1][0]

    # Step 1: Cleanly remove all oaks standing on/encroaching the 6m road corridor (including (-4304,3177) & (-4305,3183))
    explicit_oaks = [(-4304, 3177), (-4305, 3183)]
    for ox, oz in explicit_oaks:
        remove_tree_completely(wb, ox, oz, allow_connector=True)

    # Seam sync with Builder 02: remove overhanging south canopy remnant of tree (-4299, 3172) strictly on Z>=3173!
    _allow_box(wb, -4302, -4296, 87, 103, 3173, 3175, allow_connector=True)
    for x in range(-4302, -4295):
        for z in range(3173, 3176):
            for y in range(87, 104):
                n = wb.name((x, y, z))
                if "leaves" in n or "_log" in n or "_wood" in n:
                    wb.put((x, y, z), state("air"), force=True)
    wb.features["seam02_canopy_remnant_cleared"] = 1

    for z in range(3173, 3264):
        cx = center_x(z)
        half_w = 4.5 if z <= 3178 else 3.8
        for x in range(int(math.floor(cx - half_w - 1)), int(math.ceil(cx + half_w + 2))):
            if in_exclusion(x, z, allow_south_gate_connector=True):
                continue
            gy = _surface_y(wb, x, z)
            for dy in (1, 2):
                n = wb.name((x, gy + dy, z))
                if "_log" in n or "_wood" in n:
                    remove_tree_completely(wb, x, z, allow_connector=True)
                    break

    # Step 2: Sample & smooth longitudinal road Y profile (Z=3173 -> Y=85 down to Z=3262 -> Y=77)
    raw_y: dict[int, float] = {}
    for z in range(3173, 3264):
        cx = int(round(center_x(z)))
        samples = [_surface_y(wb, cx + dx, z) for dx in (-2, -1, 0, 1, 2)]
        raw_y[z] = 85.0 if z <= 3176 else (sum(samples) / len(samples))

    # Gentle monotone-friendly smoothing so there are ZERO abrupt 2-block ledges
    smooth_y: dict[int, int] = {}
    for z in range(3173, 3264):
        win = [raw_y[zz] for zz in range(max(3173, z - 4), min(3263, z + 4) + 1)]
        smooth_y[z] = 85 if z <= 3175 else int(round(sum(win) / len(win)))
    # Enforce |smooth_y[z] - smooth_y[z-1]| <= 1
    for z in range(3174, 3264):
        if smooth_y[z] < smooth_y[z - 1] - 1:
            smooth_y[z] = smooth_y[z - 1] - 1
        elif smooth_y[z] > smooth_y[z - 1] + 1:
            smooth_y[z] = smooth_y[z - 1] + 1

    # Step 3: Lay 5-6m weathered gravel track + darker coarse_dirt wheel ruts + feathered verges
    road_cells: dict[tuple[int, int], int] = {}
    for z in range(3173, 3263):
        cx = center_x(z)
        ry = smooth_y[z]
        # Slightly wider mouth at Z=3173..3178 to meet Builder 02's 8-10m gate apron seamlessly
        half_road = 3.8 if z <= 3176 else (3.3 if z <= 3182 else 2.8)
        for x in range(int(math.floor(cx - half_road - 2)), int(math.ceil(cx + half_road + 3))):
            if in_exclusion(x, z, allow_south_gate_connector=True):
                continue
            dist = abs(x - cx)
            if dist <= half_road + 0.4:
                _allow_box(wb, x, x, ry - 3, ry + 6, z, z, allow_connector=True)
                for y in range(ry - 2, ry):
                    wb.set_block(x, y, z, "dirt")
                # Two believable continuous tire ruts at dist ~1.4m, compacted gravel center
                h = det_hash(x, ry, z, 101)
                if 1.1 <= dist <= 1.9:
                    mat = "coarse_dirt" if h < 0.72 else "gravel"
                elif dist <= half_road - 0.5:
                    mat = "gravel" if h < 0.80 else "coarse_dirt"
                else:
                    mat = "coarse_dirt" if h < 0.65 else "grass_block"
                if mat == "grass_block":
                    set_grass(wb, x, ry, z)
                else:
                    wb.set_block(x, ry, z, mat)
                for y in range(ry + 1, ry + 6):
                    cur = wb.name((x, y, z))
                    if cur not in AIR and "leaves" not in cur and "_log" not in cur:
                        wb.put((x, y, z), state("air"), force=True)
                    elif cur in PLANTS:
                        wb.put((x, y, z), state("air"), force=True)
                road_cells[(x, z)] = ry

    _blend_single_layer_skirt(wb, road_cells, ring=2, allow_connector=True)

    # Subtle concrete road-edge delineator posts on outer east verge (well clear of 6m carriageway!)
    for pz in (3190, 3214, 3238):
        px = int(round(center_x(pz) + 4.4))
        if not in_exclusion(px, pz):
            py = _surface_y(wb, px, pz)
            _allow_box(wb, px, px, py, py + 2, pz, pz)
            wb.set_block(px, py, pz, "coarse_dirt")
            put_framed_post(wb, (px, py + 1, pz), "chiseled_quartz_block", axis="y")

    wb.features["south_gate_road_cells"] = len(road_cells)


# =============================================================================
# 2. S23 SOVIET BUS STOP (ROTATED 180 DEG TO FACE WEST TOWARD HIGHWAY!)
# =============================================================================

def build_s23_soviet_bus_stop(wb: StudioWorkbench):
    """Weathered Soviet concrete/brick rural bus stop at X=-4141..-4137, Z=3611..3618 (Y=74),
    facing STRICTLY WEST (-X) directly toward the main highway (X=-4155..-4144) with a flush paved
    bus pull-off bay, thin FramedBlocks overhanging sloped roof, west-facing benches & road guardrail.
    """
    ty = 74
    flr_y = ty + 1  # 75

    # Remove obstructing oak on south highway/bay shoulder cleanly root-to-top-leaf
    for tx, tz in ((-4153, 3630),):
        remove_tree_completely(wb, tx, tz)
    # Also scan south bay shoulder X=-4149..-4134, Z=3618..3630 for any encroaching sapling/tree
    for x in range(-4149, -4133):
        for z in range(3618, 3631):
            gy = _surface_y(wb, x, z)
            if "_log" in wb.name((x, gy + 1, z)) or "_wood" in wb.name((x, gy + 1, z)):
                remove_tree_completely(wb, x, z)

    # Demolish 100% of legacy Stalwar quartz bus stop (X=-4143..-4136, Y=74..79, Z=3610..3619)
    _allow_box(wb, -4148, -4133, ty - 2, ty + 8, 3606, 3626)
    for x in range(-4146, -4135):
        for z in range(3608, 3624):
            for y in range(flr_y, ty + 8):
                if wb.name((x, y, z)) not in AIR:
                    wb.put((x, y, z), state("air"), force=True)

    # Flush paved bus pull-off bay (X=-4147..-4136, Z=3609..3620, Y=74) merging seamlessly with highway on west!
    pad_cells: dict[tuple[int, int], int] = {}
    for x in range(-4147, -4135):
        for z in range(3608, 3623):
            # Taper north (Z=3608) & south (Z=3621..3622) ends gently into road shoulder
            if z == 3608 and x > -4141:
                continue
            if z == 3622 and x > -4142:
                continue
            if z == 3621 and x > -4139:
                continue
            for y in range(ty - 2, ty):
                wb.set_block(x, y, z, "dirt")
            h = det_hash(x, ty, z, 203)
            if -4141 <= x <= -4137 and 3611 <= z <= 3618:
                # Pavilion concrete floor slab
                mat = "chiseled_stone_bricks" if x == -4141 else ("clay" if h < 0.22 else "smooth_stone")
            elif -4146 <= x <= -4142 and 3610 <= z <= 3620:
                # Bus pull-off lane with dark tire-wear track along X=-4144 & X=-4142
                if x in (-4144, -4142):
                    mat = "clay" if h < 0.72 else "cobblestone"
                else:
                    mat = "smooth_stone" if h < 0.70 else "stone"
            else:
                mat = "gravel" if h < 0.65 else "coarse_dirt"
            wb.set_block(x, ty, z, mat)
            pad_cells[(x, z)] = ty
    _blend_single_layer_skirt(wb, pad_cells, ring=2)

    # Pavilion shell: X=-4141..-4137 (5m deep), Z=3611..3618 (8m wide)
    # BACK WALL strictly on EAST (X=-4137); OPEN FRONT strictly facing WEST (X=-4141) toward highway!
    px0, px1 = -4141, -4137
    pz0, pz1 = 3611, 3618

    # Back east wall (X=px1, Z=pz0..pz1, Y=75..77) — weathered concrete/brick/peeling plaster (ZERO neon stripes!)
    for z in range(pz0, pz1 + 1):
        for y in range(flr_y, flr_y + 3):
            is_corner = z in (pz0, pz1)
            if is_corner:
                wb.set_block(px1, y, z, "gray_wool")
            elif y == flr_y:
                # Concrete plinth with exposed weathered Soviet brick damage on SE corner (Z=3616..3617)
                wb.set_block(px1, y, z, "bricks" if z >= 3616 else "stone_bricks")
            elif y == flr_y + 1:
                if z == 3617:
                    wb.set_block(px1, y, z, "cracked_stone_bricks")
                elif z in (3613, 3614, 3615):
                    wb.set_block(px1, y, z, "white_concrete")
                else:
                    wb.set_block(px1, y, z, "yellow_concrete")
            else:
                wb.set_block(px1, y, z, "chiseled_quartz_block" if z % 2 == 0 else "white_concrete")

    # Symmetric North (Z=pz0) & South (Z=pz1) wing walls rising flush to roof + windbreak iron_bars window!
    for wz in (pz0, pz1):
        for x in range(px0 + 1, px1):
            wb.set_block(x, flr_y, wz, "bricks" if (wz == pz1 and x == px1 - 1) else "stone_bricks")
            if x == px0 + 2:
                wb.set_block(x, flr_y + 1, wz, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
            else:
                wb.set_block(x, flr_y + 1, wz, "white_concrete" if wz == pz0 else "yellow_concrete")
            wb.set_block(x, flr_y + 2, wz, "chiseled_quartz_block")
        # Front west concrete support columns (X=px0) grounding the cantilevered roof overhang cleanly!
        for y in range(flr_y, flr_y + 3):
            wb.set_block(px0, y, wz, "gray_wool")

    # Thin cantilevered sloped FramedBlocks concrete/sheet-metal roof (Y=78, X=px0-1..px1+1, Z=pz0-1..pz1+1)
    # High on WEST highway-facing lip (X=-4142, depth=13) sloping smoothly down toward EAST rear (X=-4136, depth=3)!
    # Face="up" corner order: (NW, SW, SE, NE) -> West=(NW,SW), East=(SE,NE)
    for x in range(px0 - 1, px1 + 2):
        idx = x - (px0 - 1)  # 0 (west lip) .. 6 (east rear)
        dw = max(3, min(14, 14 - idx * 2))
        de = max(2, min(14, dw - 2))
        for z in range(pz0 - 1, pz1 + 2):
            rmat = "cyan_terracotta" if (z in (pz0 - 1, pz1 + 1) or x == px0 - 1) else ("stone_bricks" if det_hash(x, 78, z, 211) < 0.72 else "nether_bricks")
            wb.put_collapsible((x, flr_y + 3, z), rmat, "up", (dw, dw, de, de))

    # Concrete low curb edging north & south shoulder corners + Soviet bus-stop signpost at NW bay corner
    for cz in (3609, 3610):
        wb.put_collapsible((-4141, flr_y, cz), "chiseled_stone_bricks", "up", (5, 5, 5, 5))
    for cz in (3619, 3620):
        wb.put_collapsible((-4141, flr_y, cz), "chiseled_stone_bricks", "up", (5, 5, 5, 5))
    # Bus stop signpost (framed_post gray_wool + cyan_terracotta signboard plate at (-4142, 75..78, 3610), off asphalt!)
    for sy in (flr_y, flr_y + 1, flr_y + 2):
        put_framed_post(wb, (-4142, sy, 3610), "gray_wool", axis="y")
    wb.put_collapsible((-4142, flr_y + 3, 3610), "cyan_terracotta", "west", (5, 5, 5, 5))

    # Props via LayoutSolver (STRICTLY asserted landed!)
    with wb.create_solver() as solver:
        # Waiting benches along EAST back wall facing STRICTLY WEST (-X) toward oncoming highway traffic!
        _must_place(solver, "sfz_publicseats", (px1 - 1, flr_y, 3613), "west", role="Скамья ожидания (лицом к шоссе)", group="Остановка S23")
        _must_place(solver, "sfz_publicseats", (px1 - 1, flr_y, 3615), "west", role="Скамья ожидания (лицом к шоссе)", group="Остановка S23")
        _must_place(solver, "sfz_lajitong", (px1 - 1, flr_y, 3617), "west", role="Уличная урна остановки", group="Остановка S23")
        # Shoulder guardrails well clear of the bus bay opening & asphalt
        _must_place(solver, "lu_zhang_2", (-4142, flr_y, 3622), "west", role="Дорожный отбойник южной кромки", group="Остановка S23")
        _must_place(solver, "conwallblocker_2", (-4138, flr_y, 3621), "south", role="Отбойный блок за остановкой", group="Остановка S23")
        _must_place(solver, "sfz_luntai_2", (-4136, flr_y, 3612), "east", role="Старая покрышка за павильоном", group="Остановка S23")
        # Believable edge litter leaving bench & front bay completely unobstructed
        _must_place(solver, "sfz_laji_4", (px0 + 1, flr_y, 3612), "west", role="Мелкий дорожный сор у угла", group="Остановка S23")
        _must_place(solver, "sfz_shuipinglaji", (px0 + 1, flr_y, 3617), "north", role="Пустая бутылка у урны", group="Остановка S23")
        _must_place(solver, "sfz_dishangsanluodezhuantou", (px1 - 1, flr_y, 3619), "south", role="Осыпавшийся кирпич угла", group="Остановка S23")


# =============================================================================
# 3. S20 SOVIET BUS ON HIGHWAY SHOULDER (SVALKA DEPOT ROLLING-STOCK STANDARD!)
# =============================================================================

def build_s20_soviet_bus(wb: StudioWorkbench):
    """Demolish legacy S20 ravine bus (-4175..-4170, 3694..3708) and build a Svalka-Depot-grade
    Soviet LAZ-695/PAZ-672 bus directly on the flat Y=75 EAST highway shoulder south of the culvert
    exit (X=-4201..-4198, Z=3695..3707) with skid ruts off asphalt, low 0.375m FramedBlocks clearance,
    recessed wheel arches, headlights, grille, sloped windshield, cream/steel/rust palette & walkable interior.
    """
    # Step 1: 100% Demolish legacy Stalwar S20 junk bus in ravine (X=-4176..-4169, Y=69..75, Z=3693..3709)
    _allow_box(wb, -4177, -4168, 68, 76, 3692, 3710)
    for x in range(-4176, -4169):
        for z in range(3693, 3710):
            for y in range(70, 76):
                if wb.name((x, y, z)) not in AIR:
                    wb.put((x, y, z), state("air"), force=True)
            wb.set_block(x, 68, z, "dirt")
            set_grass(wb, x, 69, z)
    wb.features["legacy_s20_demolished"] = 1

    # Step 2: Grade east highway pull-off shoulder at Y=75 (X=-4204..-4196, Z=3693..3709)
    # Main highway asphalt lies at X=-4222..-4204 (remains >=12m 100% unobstructed!).
    ty = 75
    x0, x1 = -4201, -4198  # 4m wide bus
    z0, z1 = 3695, 3707    # 13m long bus facing NORTH (-Z) along highway
    y_low = ty + 1         # 76: wheels, low 0.375m skirt & interior floor deck top=77.0
    y_waist = ty + 2       # 77: body beltline, radiator grille, headlights, interior seats & aisle
    y_win = ty + 3         # 78: panoramic windows, sloped windshield, 2.0m interior headroom
    y_roof = ty + 4        # 79: rounded beveled FramedBlocks roof

    _allow_box(wb, -4209, -4192, ty - 4, y_roof + 3, 3692, 3712)
    for x in range(-4204, -4194):
        for z in range(3693, 3711):
            for y in range(ty + 1, y_roof + 3):
                if wb.name((x, y, z)) not in AIR:
                    wb.put((x, y, z), state("air"), force=True)

    pad_cells: dict[tuple[int, int], int] = {}
    for x in range(-4204, -4195):
        for z in range(3693, 3710):
            cur = wb.name((x, ty, z))
            if cur in ROAD_MATS and x <= -4204:
                continue
            for y in range(ty - 3, ty):
                wb.set_block(x, y, z, "dirt")
            h = det_hash(x, ty, z, 305)
            # Gravel shoulder + believable dark skid ruts curving from highway (-4206, 3708) into rear/front tires
            is_skid = (
                (z in (3705, 3706, 3707, 3708) and x in (-4204, -4203, -4202, -4201))
                or (z in (3700, 3701, 3702, 3703, 3704) and x in (-4203, -4202, -4201))
                or (z in (3696, 3697, 3698, 3699) and x in (-4202, -4201))
            )
            if is_skid:
                mat = "clay" if h < 0.55 else "coarse_dirt"
            elif x <= -4197:
                mat = "gravel" if h < 0.72 else "coarse_dirt"
            else:
                mat = "coarse_dirt" if h < 0.65 else "grass_block"
            if mat == "grass_block":
                set_grass(wb, x, ty, z)
            else:
                wb.set_block(x, ty, z, mat)
            pad_cells[(x, z)] = ty

    # Paint skid ruts right off the asphalt edge onto the shoulder (strictly gravel/coarse_dirt shoulder cells!)
    for sx, sz in ((-4205, 3706), (-4206, 3707), (-4205, 3707), (-4207, 3708), (-4206, 3708), (-4205, 3704), (-4205, 3705)):
        sy = _surface_y(wb, sx, sz)
        if abs(sy - ty) <= 1:
            wb.set_block(sx, sy, sz, "clay" if (sx + sz) % 2 == 0 else "cobblestone")

    _blend_single_layer_skirt(wb, pad_cells, ring=3)

    # Step 3: Build S20 Soviet LAZ-695/PAZ-672 Bus (ZERO cyan_wool, ZERO green_terracotta, ZERO black_concrete spam!)
    # Palette: weathered peeling cream (white_concrete / yellow_concrete) upper + faded blue-grey riveted steel
    # (redstone_ore / cyan_terracotta) lower skirt + terracotta/brown_wool rust patches + black_wool tires!
    wheel_zs = (z0 + 2, z1 - 2)  # Z=3697 (front axle) & Z=3705 (rear axle)
    door_zs = (z0 + 3, z0 + 4)   # Z=3698..3699 on EAST (shoulder side, safe boarding away from highway!)

    for z in range(z0, z1 + 1):
        for x in range(x0, x1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            is_wheel = on_x and z in wheel_zs
            is_door = (x == x1) and (z in door_zs)

            # --- LAYER Y=76 (Wheels, low 0.375m clearance skirt, bumpers & interior floor deck) ---
            if is_wheel:
                wb.set_block(x, y_low, z, "black_wool")
                # Wheel hubcap on outer face
                hub_x = x - 1 if x == x0 else x + 1
                hub_f = "west" if x == x0 else "east"
                wb.set_block(hub_x, y_low, z, "stone_button", face="wall", facing=hub_f, powered="false")
            elif is_door:
                # Low flush boarding step (0.5m) inside open east doorway — walkable straight onto Y=77.0 floor!
                wb.set_block(x, y_low, z, "stone_brick_slab", type="bottom", waterlogged="false")
            elif on_z:
                # Front & rear steel bumpers (low 0.44m clearance via face="down" depths=9)
                wb.put_collapsible((x, y_low, z), "gray_wool" if x in (x0, x1) else "cyan_terracotta", "down", (9, 9, 9, 9))
            elif on_x:
                # Low realistic bus skirt (0.375m ground clearance via face="down" depths=10 -> ZERO monster-truck gap!)
                rust = det_hash(x, y_low, z, 311) < 0.28
                smat = "terracotta" if rust else ("nether_bricks" if z in (z0 + 1, z0 + 3, z1 - 3, z1 - 1) else "cyan_terracotta")
                wb.put_collapsible((x, y_low, z), smat, "down", (10, 10, 10, 10))
            else:
                # Interior solid underbody & aisle floor (top flush at 77.0, 0.375m clearance below!)
                fmat = "cyan_terracotta" if z in wheel_zs else "dark_oak_planks"
                wb.put_collapsible((x, y_low, z), fmat, "down", (10, 10, 10, 10))

            # --- LAYER Y=77 (Waist beltline, front radiator grille & headlights, interior seats & aisle) ---
            if is_door:
                wb.set_block(x, y_waist, z, "air")
            elif z == z0:
                # Front nose: headlights on outer corners, radiator grille in center
                if x in (x0, x1):
                    wb.set_block(x, y_waist, z, "redstone_ore")
                    wb.set_block(x, y_waist, z - 1, "stone_button", face="wall", facing="north", powered="false")
                else:
                    wb.set_block(x, y_waist, z, "gray_wool")
                    wb.set_block(x, y_waist, z - 1, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
            elif z == z1:
                # Rear engine access bulkhead
                if x in (x0, x1):
                    wb.set_block(x, y_waist, z, "redstone_ore")
                else:
                    wb.set_block(x, y_waist, z, "dropper", facing="south", triggered="false")
            elif on_x:
                # Lower painted bus beltline (faded blue-grey steel + cream + rust streaks)
                h = det_hash(x, y_waist, z, 317)
                if z in wheel_zs:
                    wmat = "terracotta" if h < 0.5 else "redstone_ore"
                elif h < 0.16:
                    wmat = "brown_wool"
                elif h < 0.48:
                    wmat = "redstone_ore"
                else:
                    wmat = "yellow_concrete"
                wb.set_block(x, y_waist, z, wmat)
            else:
                # Interior: driver's dashboard at front-left, passenger seats along west row (x0+1),
                # continuous 100% open walkable aisle along east row (x1-1)!
                if x == x0 + 1 and z == z0 + 1:
                    wb.set_block(x, y_waist, z, "orange_glazed_terracotta", facing="south")
                elif x == x0 + 1 and z in (z0 + 3, z0 + 5, z0 + 7, z0 + 9):
                    wb.set_block(x, y_waist, z, "spruce_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
                elif x == x0 + 1 and z == z1 - 1:
                    wb.set_block(x, y_waist, z, "spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
                else:
                    wb.set_block(x, y_waist, z, "air")

            # --- LAYER Y=78 (Panoramic window belt, sloped windshield A-pillars, 2.0m walkable headroom) ---
            if is_door:
                wb.set_block(x, y_win, z, "air")
            elif z == z0:
                # Sloped front windshield (chamfered corner A-pillars + gray stained glass windshield)
                if x == x0:
                    wb.put_collapsible((x, y_win, z), "white_concrete", "north", (10, 16, 16, 10))
                elif x == x1:
                    wb.put_collapsible((x, y_win, z), "white_concrete", "north", (10, 16, 16, 10))
                else:
                    wb.set_block(x, y_win, z, "gray_stained_glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
            elif z == z1:
                if x in (x0, x1):
                    wb.set_block(x, y_win, z, "white_concrete")
                else:
                    wb.set_block(x, y_win, z, "gray_stained_glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
            elif on_x:
                # Alternating tall panoramic side windows (some shattered!) & slim cream window mullions
                is_mullion = (z - z0) % 3 == 0
                if is_mullion:
                    wb.set_block(x, y_win, z, "white_concrete" if det_hash(x, y_win, z, 323) < 0.7 else "yellow_concrete")
                elif det_hash(x, y_win, z, 329) < 0.72:
                    wb.set_block(x, y_win, z, "gray_stained_glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                else:
                    wb.set_block(x, y_win, z, "air")  # broken window opening
            else:
                wb.set_block(x, y_win, z, "air")

            # --- LAYER Y=79 (Sleek rounded beveled FramedBlocks Soviet bus roof) ---
            rmat = "terracotta" if det_hash(x, y_roof, z, 331) < 0.14 else ("yellow_concrete" if det_hash(x, y_roof, z, 337) < 0.42 else "white_concrete")
            # face="up" corners: (NW, SW, SE, NE)
            if z == z0:
                if x == x0:
                    ds = (2, 3, 10, 6)
                elif x == x1:
                    ds = (6, 10, 3, 2)
                else:
                    ds = (7, 12, 12, 7)
            elif z == z1:
                if x == x0:
                    ds = (3, 2, 6, 10)
                elif x == x1:
                    ds = (10, 6, 2, 3)
                else:
                    ds = (12, 7, 7, 12)
            elif x == x0:
                ds = (3, 3, 11, 11)
            elif x == x1:
                ds = (11, 11, 3, 3)
            else:
                ds = (12, 12, 12, 12)
            wb.put_collapsible((x, y_roof, z), rmat, "up", ds)

    # Exterior wing mirrors on front A-pillars
    wb.set_block(x0 - 1, y_win, z0 + 1, "iron_bars", east="true", west="false", north="false", south="false", waterlogged="false")
    wb.set_block(x1 + 1, y_win, z0 + 1, "iron_bars", west="true", east="false", north="false", south="false", waterlogged="false")

    # Step 4: Interior & shoulder storytelling props (STRICTLY asserted landed!)
    with wb.create_solver() as solver:
        # Interior aisle stays clear; place stash/medkit on interior deck spots & shoulder props off highway!
        _must_place(solver, "sfz_yiliaoxiangzi", (x0 + 1, y_waist, z0 + 2), "east", role="Аптечка водителя в салоне", group="Автобус S20")
        _must_place(solver, "sfz_lvsebeibao", (x0 + 1, y_waist, z1 - 2), "east", role="Забытый рюкзак пассажира", group="Автобус S20")
        _must_place(solver, "sfz_laji_4", (x1 - 1, y_waist, z0 + 6), "west", role="Мелкий мусор в проходе салона", group="Автобус S20")
        _must_place(solver, "sfz_shuipinglaji", (x1 - 1, y_waist, z1 - 2), "north", role="Пустая бутылка в конце салона", group="Автобус S20")
        # Shoulder props strictly east/south of bus (ZERO highway encroachment!)
        _must_place(solver, "sfz_youtong", (x1 + 2, y_low, z1 - 3), "east", role="Ржавая бочка на обочине", group="Автобус S20")
        _must_place(solver, "sfz_luntai_2", (x1 + 2, y_low, z0 + 1), "north", role="Сорванная покрышка на обочине", group="Автобус S20")
        _must_place(solver, "sfz_dishangsanluodemuban", (x1 + 2, y_low, z0 + 4), "east", role="Обломки у входа в автобус", group="Автобус S20")


# =============================================================================
# 4. S25+S27 ROADSIDE TRAILER & AMBUSH (ZERO EMERALD_BLOCK, LOW CHASSIS!)
# =============================================================================

def build_s25_s27_roadside_trailer(wb: StudioWorkbench):
    """Demolish ALL 37 leftover emerald_block + Stalwar wool junk (X=-4288..-4266, Z=3732..3759)
    and build a realistic low-clearance 4-wheel Soviet military trailer with A-frame drawbar hitch,
    ZCraft cargo crates inside bed, dropped rear ramp & angled highway ambush cover (highway 100% clear!).
    """
    ty = 75
    flr_y = ty + 1  # 76

    # Step 1: 100% Wipe of ALL legacy Stalwar blocks & ALL 37 emerald_block cubes!
    _allow_box(wb, -4290, -4264, ty - 2, ty + 7, 3731, 3761)
    for x in range(-4289, -4265):
        for z in range(3732, 3760):
            gy = _surface_y(wb, x, z)
            for y in range(min(gy, ty) + 1, ty + 7):
                n = wb.name((x, y, z))
                if n in (
                    "minecraft:emerald_block", "minecraft:brown_wool", "minecraft:yellow_wool",
                    "minecraft:smooth_stone_slab", "framedblocks:framed_sloped_stairs",
                    "minecraft:cobblestone_wall",
                ):
                    wb.put((x, y, z), state("air"), force=True)
            # Clean any remaining air-space legacy debris inside our build footprint
            if -4285 <= x <= -4269 and 3735 <= z <= 3755:
                for y in range(flr_y, ty + 7):
                    n = wb.name((x, y, z))
                    if n not in AIR and "leaves" not in n and "_log" not in n and "_wood" not in n:
                        wb.put((x, y, z), state("air"), force=True)

    # Step 2: Compacted gravel roadside pull-off apron west of highway (highway sits east at X>=-4266!)
    pad_cells: dict[tuple[int, int], int] = {}
    for x in range(-4285, -4268):
        for z in range(3735, 3756):
            # Keep highway asphalt at SE corner untouched!
            if wb.name((x, ty, z)) in ROAD_MATS:
                continue
            d = math.hypot((x + 4277.0) / 8.2, (z - 3745.0) / 10.2)
            if d > 1.08:
                continue
            for y in range(ty - 2, ty):
                wb.set_block(x, y, z, "dirt")
            h = det_hash(x, ty, z, 401)
            if d <= 0.78:
                wb.set_block(x, ty, z, "gravel" if h < 0.70 else "coarse_dirt")
            else:
                mat = "coarse_dirt" if h < 0.62 else "grass_block"
                if mat == "grass_block":
                    set_grass(wb, x, ty, z)
                else:
                    wb.set_block(x, ty, z, mat)
            pad_cells[(x, z)] = ty
    _blend_single_layer_skirt(wb, pad_cells, ring=2)

    # Step 3: Low-Clearance 4-Wheel Military Cargo Trailer (X=-4281..-4278, Z=3741..3749)
    # Deck top sits at Y=77.0 (1.0m realistic bed height — ZERO 2m monster-truck lift!)
    tx0, tx1, tz0, tz1 = -4281, -4278, 3741, 3749
    for z in range(tz0, tz1 + 1):
        for x in range(tx0, tx1 + 1):
            is_edge_x = x in (tx0, tx1)
            is_wheel = is_edge_x and z in (tz0 + 2, tz1 - 2)
            # Y=76: Tires + low-clearance steel chassis rails + spruce_planks cargo deck (top=77.0!)
            if is_wheel:
                wb.set_block(x, flr_y, z, "black_wool")
                hx = x - 1 if x == tx0 else x + 1
                hf = "west" if x == tx0 else "east"
                wb.set_block(hx, flr_y, z, "stone_button", face="wall", facing=hf, powered="false")
            elif is_edge_x or z in (tz0, tz1):
                wb.put_collapsible((x, flr_y, z), "nether_bricks" if (x + z) % 2 == 0 else "cyan_terracotta", "down", (9, 9, 9, 9))
            else:
                # Full top solid cargo deck for ZCraft crates to sit solidly at Y=77!
                wb.set_block(x, flr_y, z, "spruce_planks")

            # Y=77: Thin weathered drop-side rails (FramedBlocks thin side walls) + breached east flank
            if z == tz0:
                wb.put_collapsible((x, flr_y + 1, z), "cyan_terracotta" if is_edge_x else "nether_bricks", "north", (4, 4, 4, 4))
            elif x == tx0 and z < tz1:
                if z in (tz0 + 3, tz0 + 6):
                    put_framed_post(wb, (x, flr_y + 1, z), "nether_bricks", axis="y")
                else:
                    wb.put_collapsible((x, flr_y + 1, z), "spruce_planks" if z % 2 == 0 else "terracotta", "west", (4, 4, 4, 4))
            elif x == tx1 and z < tz1:
                # Breached/ripped right drop-side at Z=3746..3747 revealing cargo inside!
                if z in (tz0 + 5, tz0 + 6):
                    wb.set_block(x, flr_y + 1, z, "air")
                elif z == tz0 + 3:
                    put_framed_post(wb, (x, flr_y + 1, z), "nether_bricks", axis="y")
                else:
                    wb.put_collapsible((x, flr_y + 1, z), "spruce_planks" if z % 2 == 0 else "terracotta", "east", (4, 4, 4, 4))

    # Partial torn olive military canvas bow (lapis_ore) over front bay Z=3741..3743 (ZERO green_terracotta!)
    for z in (tz0, tz0 + 1, tz0 + 2):
        put_framed_post(wb, (tx0, flr_y + 2, z), "cyan_terracotta", axis="y") if z in (tz0, tz0 + 2) else wb.put_collapsible((tx0, flr_y + 2, z), "lapis_ore", "west", (3, 3, 3, 3))
        put_framed_post(wb, (tx1, flr_y + 2, z), "cyan_terracotta", axis="y") if z in (tz0, tz0 + 2) else wb.put_collapsible((tx1, flr_y + 2, z), "lapis_ore", "east", (3, 3, 3, 3))
        wb.put_collapsible((tx0, flr_y + 3, z), "lapis_ore", "up", (3, 3, 11, 11))
        wb.put_collapsible((tx1, flr_y + 3, z), "lapis_ore", "up", (11, 11, 3, 3))
        wb.put_collapsible((tx0 + 1, flr_y + 3, z), "lapis_ore", "up", (11, 11, 11, 11))
        wb.put_collapsible((tx1 - 1, flr_y + 3, z), "lapis_ore", "up", (11, 11, 11, 11))

    # Proper A-Frame Drawbar Tow Hitch extending NORTH (Z=3740..3738) grounded on jockey leg!
    put_framed_post(wb, (tx0 + 1, flr_y, tz0 - 1), "cyan_terracotta", axis="z")
    put_framed_post(wb, (tx1 - 1, flr_y, tz0 - 1), "cyan_terracotta", axis="z")
    put_framed_post(wb, (tx0 + 1, flr_y, tz0 - 2), "nether_bricks", axis="x")
    put_framed_post(wb, (tx1 - 1, flr_y, tz0 - 2), "nether_bricks", axis="y")  # grounded jockey jack stand!

    # Dropped sloped rear unloading ramp at Z=3750 (X=-4280..-4279) leading down to spilled supplies
    for rx in (tx0 + 1, tx1 - 1):
        wb.put_collapsible((rx, flr_y, tz1 + 1), "spruce_planks", "up", (14, 3, 3, 14))

    # Step 4: Angled Roadside Ambush Cover (X=-4275..-4271, Z=3737..3745) overlooking SE highway curve!
    # Low sloped earthen/cobble berm reinforced with spaced 3D ZCraft sandbags (ZERO sponge!)
    berm_pts = [(-4273, 3739), (-4272, 3741), (-4272, 3743), (-4273, 3745)]
    for bx, bz in berm_pts:
        wb.put_collapsible((bx, flr_y, bz), "coarse_dirt" if bz % 2 == 0 else "cobblestone", "up", (13, 13, 8, 8))

    # Step 5: REAL ZCraft cargo crates INSIDE trailer bed + ambush & spilled loot (ZERO emerald_block!)
    with wb.create_solver() as solver:
        # Cargo loaded squarely inside trailer bed on Y=77 (on top of solid Y=76 spruce_planks deck!)
        _must_place(solver, "sfz_cangkuxiangzi", (tx0 + 1, flr_y + 1, tz0 + 2), "east", role="Грузовой контейнер в кузове", group="Прицеп S25+S27")
        _must_place(solver, "wu_zi_xiang_1", (tx0 + 1, flr_y + 1, tz0 + 5), "east", role="Военный ящик снабжения в кузове", group="Прицеп S25+S27")
        _must_place(solver, "sfz_csdanyaoxiang", (tx1 - 1, flr_y + 1, tz0 + 7), "south", role="Патронный ящик у заднего борта", group="Прицеп S25+S27")

        # Spilled cargo behind dropped ramp
        _must_place(solver, "sfz_diancangbandui", (-4280, flr_y, 3752), "south", role="Высыпавшиеся деревянные поддоны", group="Прицеп S25+S27")
        _must_place(solver, "wu_zi_xiang_1", (-4276, flr_y, 3751), "east", role="Сброшенный армейский ящик", group="Прицеп S25+S27")
        _must_place(solver, "sfz_gongjuxiang", (-4276, flr_y, 3748), "north", role="Инструментальный ящик у пролома", group="Прицеп S25+S27")

        # Spaced 3D sandbag ambush cover & highway-facing barricade (strictly west of highway!)
        _must_place(solver, "sfz_xiao_sha_qiang", (-4272, flr_y, 3740), "east", role="Мешки с песком засады", group="Прицеп S25+S27")
        _must_place(solver, "sfz_xiao_sha_qiang", (-4272, flr_y, 3744), "east", role="Мешки с песком засады", group="Прицеп S25+S27")
        _must_place(solver, "conwallblocker_2", (-4274, flr_y, 3737), "southeast" if False else "east", role="Бетонный блок прикрытия", group="Прицеп S25+S27")
        _must_place(solver, "sfz_youtong", (-4274, flr_y, 3742), "east", role="Ржавая бочка на позиции", group="Прицеп S25+S27")
        _must_place(solver, "sfz_csdanyaoxiang", (-4274, flr_y, 3744), "east", role="Боезапас засадной позиции", group="Прицеп S25+S27")

        # Believable unloading & ambush floor clutter
        _must_place(solver, "sfz_dishangsanluodemuban", (-4278, flr_y, 3752), "east", role="Разломанные доски борта", group="Прицеп S25+S27")
        _must_place(solver, "sfz_laji_5", (-4275, flr_y, 3746), "south", role="Раздавленная упаковка груза", group="Прицеп S25+S27")
        _must_place(solver, "sfz_laji_4", (-4275, flr_y, 3741), "west", role="Сор на огневой позиции", group="Прицеп S25+S27")


# =============================================================================
# 5. M5 FORK AMBUSH ON REAL ATP GRAVEL ROAD BEND (X<=-4083, >=5.5m CLEAR!)
# =============================================================================

def build_m5_atp_fork_ambush(wb: StudioWorkbench):
    """Build M5 flanking ambush directly alongside the real live ATP gravel road bend
    (X=-4115..-4092, Z=3615..3632, strictly outside ATP exclusion + 6m buffer X<=-4083!),
    maintaining a continuous >=5.5m unobstructed gravel carriageway with clear road sightlines.
    """
    # Clear ONLY any lone tree sitting directly on the two flanking shoulder pockets
    for tx, tz in ((-4108, 3628), (-4106, 3628)):
        gy = _surface_y(wb, tx, tz)
        for dy in (1, 2, 3):
            if "_log" in wb.name((tx, gy + dy, tz)) or "_wood" in wb.name((tx, gy + dy, tz)):
                remove_tree_completely(wb, tx, tz)
                break

    # North-East flanking shoulder pocket (X=-4105..-4095, Z=3614..3618, Y=75 -> strictly north of gravel!)
    ne_y = 75
    _allow_box(wb, -4106, -4094, ne_y - 2, ne_y + 5, 3613, 3619)
    ne_pad: dict[tuple[int, int], int] = {}
    for x in range(-4105, -4095):
        for z in range(3614, 3619):
            if wb.name((x, ne_y, z)) == "minecraft:gravel":
                continue
            for y in range(ne_y - 2, ne_y):
                wb.set_block(x, y, z, "dirt")
            wb.set_block(x, ne_y, z, "coarse_dirt" if det_hash(x, ne_y, z, 501) < 0.65 else "gravel")
            for y in range(ne_y + 1, ne_y + 5):
                if wb.name((x, y, z)) not in AIR and "leaves" not in wb.name((x, y, z)):
                    wb.put((x, y, z), state("air"), force=True)
            ne_pad[(x, z)] = ne_y
    _blend_single_layer_skirt(wb, ne_pad, ring=2)

    # Low sloped earthen/cobble parapet along NE shoulder overlooking ATP road bend
    for bx in (-4102, -4101, -4099):
        wb.put_collapsible((bx, ne_y + 1, 3617), "coarse_dirt" if bx != -4101 else "cobblestone", "up", (14, 7, 7, 14))

    # South-West counter-flank shoulder pocket (X=-4115..-4105, Z=3625..3631, Y=74..75 -> strictly south of gravel!)
    # Carriageway between Z=3618 and Z=3625 is >=6m wide & 100% unobstructed!
    sw_y = 75
    _allow_box(wb, -4116, -4104, sw_y - 2, sw_y + 5, 3624, 3632)
    sw_pad: dict[tuple[int, int], int] = {}
    for x in range(-4115, -4105):
        for z in range(3625, 3631):
            if wb.name((x, sw_y, z)) == "minecraft:gravel":
                continue
            for y in range(sw_y - 2, sw_y):
                wb.set_block(x, y, z, "dirt")
            wb.set_block(x, sw_y, z, "coarse_dirt" if det_hash(x, sw_y, z, 507) < 0.65 else "gravel")
            for y in range(sw_y + 1, sw_y + 5):
                if wb.name((x, y, z)) not in AIR and "leaves" not in wb.name((x, y, z)):
                    wb.put((x, y, z), state("air"), force=True)
            sw_pad[(x, z)] = sw_y
    _blend_single_layer_skirt(wb, sw_pad, ring=2)

    # Low timber-and-stone flank breastwork on SW shoulder
    for bx in (-4112, -4111):
        wb.set_block(bx, sw_y + 1, 3626, "spruce_wood", axis="x")

    with wb.create_solver() as solver:
        # NE Flanking Ambush Position (facing south/SW onto the ATP gravel bend)
        _must_place(solver, "sfz_xiao_sha_qiang", (-4103, ne_y + 1, 3617), "south", role="Мешки с песком северного фланга", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_xiao_sha_qiang", (-4098, ne_y + 1, 3617), "south", role="Мешки с песком северного фланга", group="Засада на дороге к АТП M5")
        _must_place(solver, "conwallblocker_2", (-4098, ne_y + 1, 3615), "south", role="Бетонный отбойник фланга", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_csdanyaoxiang", (-4101, ne_y + 1, 3615), "south", role="Ящик боеприпасов засады", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_youtong", (-4104, ne_y + 1, 3615), "south", role="Бочка прикрытия", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_laji_4", (-4102, ne_y + 1, 3615), "west", role="Следы засады", group="Засада на дороге к АТП M5")

        # SW Counter-Flank Position (facing north/NE across the open >=5.5m road carriageway)
        _must_place(solver, "lu_zhang_2", (-4108, sw_y + 1, 3626), "north", role="Дорожный барьер на обочине", group="Засада на дороге к АТП M5")
        _must_place(solver, "conwallblocker_2", (-4112, sw_y + 1, 3628), "north", role="Бетонный блок южного фланга", group="Засада на дороге к АТП M5")
        _must_place(solver, "wu_zi_xiang_1", (-4108, sw_y + 1, 3629), "north", role="Брошенный ящик снабжения", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_luntai_2", (-4110, sw_y + 1, 3629), "east", role="Старая покрышка у барьера", group="Засада на дороге к АТП M5")
        _must_place(solver, "sfz_laji_5", (-4110, sw_y + 1, 3627), "north", role="Мусор на обочине развилки", group="Засада на дороге к АТП M5")


# =============================================================================
# 6. M3 SOVIET KTP BRICK DRAINAGE SUBSTATION ON NORTH SHOULDER (Z<=3615!)
# =============================================================================

def build_m3_drainage_substation(wb: StudioWorkbench):
    """Build a crisp Soviet KTP Brick Transformer Kiosk + Broken PO-2 Concrete/Mesh Fence +
    2 Wired Power Poles (raidpack:bunker_cable feeding rooftop HV insulators!) strictly on the
    NORTH shoulder (X=-3850..-3830, Z=3597..3615, Y=80) with a 4m service apron off the live
    gravel road (Z=3616..3626 remains 100% continuous and unobstructed!).
    """
    ty = 80
    flr_y = ty + 1  # 81

    # Grade flat substation compound (X=-3848..-3833, Z=3597..3611) + 4m gravel apron (X=-3843..-3838, Z=3611..3615)
    # STRICTLY Z <= 3615 (ZERO edits on the live gravel road Z>=3616!)
    _allow_box(wb, -3851, -3829, ty - 2, ty + 12, 3596, 3615)
    pad_cells: dict[tuple[int, int], int] = {}
    for x in range(-3848, -3832):
        for z in range(3597, 3612):
            for y in range(ty - 2, ty):
                wb.set_block(x, y, z, "dirt")
            for y in range(flr_y, ty + 12):
                if wb.name((x, y, z)) not in AIR and "leaves" not in wb.name((x, y, z)) and "_log" not in wb.name((x, y, z)) and "_wood" not in wb.name((x, y, z)):
                    wb.put((x, y, z), state("air"), force=True)
            if -3844 <= x <= -3839 and 3600 <= z <= 3605:
                wb.set_block(x, ty, z, "smooth_stone" if (x + z) % 3 != 0 else "clay")
            elif -3846 <= x <= -3835 and 3599 <= z <= 3609:
                wb.set_block(x, ty, z, _coherent_ground(x, z, "gravel"))
            else:
                wb.set_block(x, ty, z, "coarse_dirt" if det_hash(x, ty, z, 601) < 0.7 else "gravel")
            pad_cells[(x, z)] = ty

    # Short 4m gravel service apron joining compound south gate (Z=3610) to gravel road edge (Z=3615)
    for x in range(-3844, -3837):
        for z in range(3611, 3616):
            for y in range(ty - 2, ty):
                wb.set_block(x, y, z, "dirt")
            wb.set_block(x, ty, z, "gravel" if -3843 <= x <= -3838 else "coarse_dirt")
            for y in range(flr_y, flr_y + 4):
                if wb.name((x, y, z)) in PLANTS:
                    wb.put((x, y, z), state("air"), force=True)
            pad_cells[(x, z)] = ty

    _blend_single_layer_skirt(wb, pad_cells, ring=2)

    # --- A. Soviet Red-Brick KTP Transformer Kiosk (X=-3844..-3839, Z=3600..3605, Y=81..85) ---
    kx0, kx1, kz0, kz1 = -3844, -3839, 3600, 3605
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            is_wall = x in (kx0, kx1) or z in (kz0, kz1)
            is_corner = x in (kx0, kx1) and z in (kz0, kz1)
            is_door = (z == kz1) and (x in (-3842, -3841))
            for y in range(flr_y, flr_y + 4):  # Y=81..84 (3.5m+ ceiling headroom!)
                if not is_wall:
                    wb.set_block(x, y, z, "air")
                elif is_door and y < flr_y + 3:
                    wb.set_block(x, y, z, "air")
                elif is_door and y == flr_y + 3:
                    wb.set_block(x, y, z, "cyan_terracotta")
                elif is_corner:
                    wb.set_block(x, y, z, "magenta_wool" if y == flr_y else "gray_wool")
                elif y == flr_y:
                    wb.set_block(x, y, z, "stone_bricks")
                elif y == flr_y + 2 and x in (kx0, kx1) and z in (kz0 + 2, kz0 + 3):
                    # Steel cooling louvre vents
                    wb.set_block(x, y, z, "dropper", facing="west" if x == kx0 else "east", triggered="false")
                elif y == flr_y + 3:
                    wb.set_block(x, y, z, "stone_bricks")
                else:
                    wb.set_block(x, y, z, "cracked_stone_bricks" if det_hash(x, y, z, 607) < 0.25 else "bricks")

    # Hazard threshold on open south service doorway
    for dx in (-3842, -3841):
        wb.set_block(dx, ty, kz1, "emerald_ore")
    # Solid interior ceiling slab at Y=85 (full 16/16 backing over interior deng_1 & cables!) + sloped overhanging metal roof
    for x in range(kx0 - 1, kx1 + 2):
        for z in range(kz0 - 1, kz1 + 2):
            inside_kiosk = kx0 <= x <= kx1 and kz0 <= z <= kz1
            rmat = "nether_bricks" if det_hash(x, flr_y + 4, z, 613) < 0.28 else "cyan_terracotta"
            if inside_kiosk:
                wb.set_block(x, flr_y + 4, z, rmat)
            else:
                # Cantilevered sloped eave
                ds = (10, 10, 10, 10)
                if z == kz0 - 1:
                    ds = (4, 12, 12, 4)
                elif z == kz1 + 1:
                    ds = (12, 4, 4, 12)
                elif x == kx0 - 1:
                    ds = (4, 4, 12, 12)
                elif x == kx1 + 1:
                    ds = (12, 12, 4, 4)
                wb.put_collapsible((x, flr_y + 4, z), rmat, "up", ds)

    # Rooftop Ceramic HV Insulator Bushings & Steel Receiving Portal Gantry (Y=86..88, Z=3602)
    for ix in (-3843, -3840):
        wb.set_block(ix, flr_y + 5, 3602, "chiseled_quartz_block")  # Y=86 ceramic base collar
        wb.set_block(ix, flr_y + 6, 3602, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")  # Y=87 insulator
        put_framed_post(wb, (ix, flr_y + 7, 3602), "cyan_terracotta", axis="y")  # Y=88 gantry tie-in

    # --- B. Broken Soviet PO-2 Concrete & Iron-Mesh Safety Fence (X=-3847..-3834, Z=3598..3610) ---
    fx0, fx1, fz0, fz1 = -3847, -3834, 3598, 3610
    for x in range(fx0, fx1 + 1):
        for z in (fz0, fz1):
            # Wide open south service gate (X=-3843..-3839, Z=3610)
            if z == fz1 and -3843 <= x <= -3839:
                continue
            is_pier = x in (fx0, fx1, -3844, -3838) or ((x - fx0) % 4 == 0)
            if is_pier:
                wb.set_block(x, flr_y, z, "gray_wool")
                wb.set_block(x, flr_y + 1, z, "gray_wool")
                wb.put_collapsible((x, flr_y + 2, z), "chiseled_stone_bricks", "up", (6, 6, 6, 6))
            else:
                wb.set_block(x, flr_y, z, "brown_terracotta")
                wb.set_block(x, flr_y + 1, z, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
    for z in range(fz0 + 1, fz1):
        for x in (fx0, fx1):
            # Dramatic collapsed breach on East fence (X=-3834, Z=3604..3606)
            if x == fx1 and z in (3604, 3605, 3606):
                if z == 3604:
                    wb.put_collapsible((x, flr_y, z), "brown_terracotta", "up", (8, 5, 5, 8))
                continue
            is_pier = (z - fz0) % 4 == 0
            if is_pier:
                wb.set_block(x, flr_y, z, "gray_wool")
                wb.set_block(x, flr_y + 1, z, "gray_wool")
                wb.put_collapsible((x, flr_y + 2, z), "chiseled_stone_bricks", "up", (6, 6, 6, 6))
            else:
                wb.set_block(x, flr_y, z, "brown_terracotta")
                wb.set_block(x, flr_y + 1, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")

    # --- C. 2 Wired Concrete Power Poles Flanking Substation (West -3849, 3602 & East -3831, 3602) ---
    for px in (-3849, -3831):
        pgy = _surface_y(wb, px, 3602)
        _allow_box(wb, px - 1, px + 1, pgy - 1, flr_y + 9, 3600, 3604)
        wb.set_block(px, pgy, 3602, "stone_bricks")
        wb.set_block(px, pgy + 1, 3602, "gray_wool")
        wb.set_block(px, pgy + 2, 3602, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
        for y in range(pgy + 3, flr_y + 8):  # rises cleanly up to Y=88
            put_framed_post(wb, (px, y, 3602), "gray_wool", axis="y")
        # Steel crossarm at Y=88 (Z=3601..3603) + ceramic insulators
        for cz in (3601, 3602, 3603):
            put_framed_post(wb, (px, flr_y + 7, cz), "cyan_terracotta", axis="z")
        wb.set_block(px, flr_y + 8, 3601, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
        wb.set_block(px, flr_y + 8, 3603, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")

    # Continuous Overhead HV Feeder Wire Spans: Pole W (-3849) -> KTP Insulators (-3843..-3840) -> Pole E (-3831)!
    # Sleek framed_post steel messenger carrier at Y=88 + raidpack:bunker_cable bolted flush underneath at Y=87!
    for x in range(-3848, -3831):
        if x not in (-3843, -3840):
            put_framed_post(wb, (x, flr_y + 7, 3602), "cyan_terracotta", axis="x")
        if x not in (-3843, -3840):
            wb.set_block(x, flr_y + 6, 3602, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.features["bunker_cables"] += 15

    # --- D. Interior Switchgear, Working Ceiling Light (deng_1), Wired Interior Conduit & Drainage Yard Props ---
    with wb.create_solver() as solver:
        # Interior KTP switchgear & ceiling fluorescent light (backed by full Y=85 roof slab!)
        _must_place(solver, "dian_xiang_6", (-3842, flr_y, kz0 + 1), "south", role="Главный шкаф КТП", group="Подстанция M3")
        _must_place(solver, "dian_xiang_5", (-3840, flr_y, kz0 + 3), "west", role="Вводной автомат КТП", group="Подстанция M3")
        _must_place(solver, "deng_1", (-3842, flr_y + 3, kz0 + 2), "south", role="Потолочный светильник КТП", group="Подстанция M3")
        # Exterior fenced yard drainage equipment & switchgear
        _must_place(solver, "dian_xiang_8", (-3837, flr_y, 3601), "south", role="Наружный распредшкаф", group="Подстанция M3")
        _must_place(solver, "sfz_dianping", (-3845, flr_y, 3604), "east", role="Аккумуляторная батарея", group="Подстанция M3")
        _must_place(solver, "sfz_shuiniguan", (-3837, flr_y, 3607), "south", role="Бетонная дренажная труба", group="Подстанция M3")
        _must_place(solver, "sfz_shuiniguan_1", (-3835, flr_y, 3608), "west", role="Дренажное кольцо", group="Подстанция M3")
        _must_place(solver, "sfz_gangguandui", (-3845, flr_y, 3608), "north", role="Штабель стальных труб", group="Подстанция M3")
        _must_place(solver, "sfz_gongjuxiang", (-3843, flr_y, 3607), "east", role="Ящик электрика", group="Подстанция M3")
        # Industrial clutter & fence breach rubble
        _must_place(solver, "sfz_dishangsanluodezhuantou", (-3834, flr_y, 3605), "east", role="Обломки пролома забора", group="Подстанция M3")
        _must_place(solver, "sfz_laji_5", (-3840, flr_y, 3608), "south", role="Технический мусор двора", group="Подстанция M3")
        _must_place(solver, "sfz_laji_4", (-3842, flr_y, 3603), "south", role="Сор на полу КТП", group="Подстанция M3")

    # Continuous interior bunker_cable rising above dian_xiang_6 (Y=83..84) along north wall -> ceiling -> deng_1 & dian_xiang_5!
    wb.set_block(-3842, flr_y + 2, kz0 + 1, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.set_block(-3842, flr_y + 3, kz0 + 1, "raidpack:bunker_cable", axis="x", mount="wall_north")
    wb.set_block(-3841, flr_y + 3, kz0 + 1, "raidpack:bunker_cable", axis="x", mount="wall_north")
    wb.set_block(-3840, flr_y + 3, kz0 + 1, "raidpack:bunker_cable", axis="x", mount="wall_north")
    wb.set_block(-3840, flr_y + 3, kz0 + 2, "raidpack:bunker_cable", axis="z", mount="wall_east")
    wb.set_block(-3840, flr_y + 3, kz0 + 3, "raidpack:bunker_cable", axis="z", mount="wall_east")
    wb.set_block(-3840, flr_y + 2, kz0 + 3, "raidpack:bunker_cable", axis="y", mount="wall_east")
    wb.set_block(-3841, flr_y + 3, kz0 + 2, "raidpack:bunker_cable", axis="z", mount="ceiling")
    wb.features["bunker_cables"] += 8


# =============================================================================
# 7. M2 TACTICAL ZIGZAG TRENCH + ROOFED DUGOUT ON OPEN OVERLOOK RIDGE
# =============================================================================

def build_m2_overlook_trench(wb: StudioWorkbench):
    """Build a realistic sunken spruce_wood timber-revetted zigzag firing trench + roofed dugout
    nook on the open elevated overlook ridge south of North Yard (X=-4267..-4241, Z=3180..3195,
    strictly Z>=3179 and >40m west of Bunker S24 X<=-4194), with a 60+m open southern firing sightline.
    Leaves old forest clearcut site (-4322, 3258) 100% untouched!
    """
    # Ridge elevation at X=-4267..-4241, Z=3181..3193 is Y=85..86
    ridge_y = 85
    trench_flr = ridge_y - 2  # Y=83 duckboard -> player stands at Y=84.0 (protected by Y=85..86 parapet!)

    # Clear any lone sapling inside the trench footprint cleanly (almost zero trees here!)
    for x in range(-4270, -4238):
        for z in range(3180, 3196):
            gy = _surface_y(wb, x, z)
            if "_log" in wb.name((x, gy + 1, z)) or "_wood" in wb.name((x, gy + 1, z)):
                remove_tree_completely(wb, x, z)

    _allow_box(wb, -4270, -4238, trench_flr - 2, ridge_y + 5, 3179, 3197)

    # Excavated 2-block-wide zigzag trench channel facing SOUTH (+Z) down the open ridge!
    # West bay: X=-4265..-4256, Z=3184..3185 (with Roofed Dugout Nook at X=-4265..-4260, Z=3184..3185!)
    # Dogleg connector: X=-4256..-4254, Z=3185..3187
    # Center-East bay: X=-4254..-4243, Z=3186..3187
    trench_cells: set[tuple[int, int]] = set()
    for x in range(-4265, -4255):
        trench_cells.add((x, 3184))
        trench_cells.add((x, 3185))
    for x in (-4256, -4255):
        trench_cells.add((x, 3186))
    for x in range(-4255, -4242):
        trench_cells.add((x, 3186))
        trench_cells.add((x, 3187))

    dugout_cells = {(x, z) for x in range(-4265, -4259) for z in (3184, 3185)}

    # Carve trench channel + lay spruce_planks/coarse_dirt duckboard floor
    for tx, tz in sorted(trench_cells):
        wb.set_block(tx, trench_flr - 1, tz, "dirt")
        wb.set_block(tx, trench_flr, tz, "spruce_planks" if (tx + tz) % 3 != 0 else "coarse_dirt")
        for y in (trench_flr + 1, trench_flr + 2, trench_flr + 3, trench_flr + 4):
            wb.set_block(tx, y, tz, "air")

    # Full minecraft:spruce_wood timber revetment lining along ALL perimeter walls of the trench!
    revet_cells: set[tuple[int, int]] = set()
    for tx, tz in sorted(trench_cells):
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = tx + dx, tz + dz
            if (nx, nz) in trench_cells:
                continue
            revet_cells.add((nx, nz))
            axis = "x" if dz != 0 else "z"
            wb.set_block(nx, trench_flr, nz, "dirt")
            wb.set_block(nx, trench_flr + 1, nz, "spruce_wood", axis=axis)  # Y=84 inner log wall
            wb.set_block(nx, trench_flr + 2, nz, "spruce_wood", axis=axis)  # Y=85 upper log curb
            # Ensure solid earth backing behind revetment (zero exposed side gaps!)
            bx, bz = nx + dx, nz + dz
            if (bx, bz) not in trench_cells and (bx, bz) not in revet_cells:
                for y in (trench_flr, trench_flr + 1, trench_flr + 2):
                    if wb.name((bx, y, bz)) in AIR:
                        wb.set_block(bx, y, bz, "dirt")
                if wb.name((bx, ridge_y, bz)) in AIR or wb.name((bx, ridge_y, bz)) == "minecraft:dirt":
                    set_grass(wb, bx, ridge_y, bz)

    # South-facing sloped FramedBlocks earthen parapet berm (Y=86) with 3 firing embrasures looking downrange (+Z)!
    south_rim = sorted((nx, nz) for (nx, nz) in revet_cells if (nx, nz - 1) in trench_cells)
    embrasure_xs = {-4258, -4251, -4246}
    for sx, sz in south_rim:
        if sx <= -4260:
            continue  # dugout south wall handled below
        if sx in embrasure_xs:
            # Low timber firing rest slab so player has clean open sightline south!
            wb.put_collapsible((sx, ridge_y + 1, sz), "spruce_wood", "up", (6, 6, 6, 6))
        elif sx in (-4256, -4249, -4244):
            # Vertical timber revetment corner post
            wb.set_block(sx, ridge_y + 1, sz, "spruce_wood", axis="y")
        else:
            # Sloped earth/turf parapet berm (high inside north=13, sloping down south=4 into hillside!)
            put_col_grass(wb, (sx, ridge_y + 1, sz), (13, 4, 4, 13))
            # Soft outer earth apron one cell south
            if wb.name((sx, ridge_y + 1, sz + 1)) in AIR:
                wb.set_block(sx, ridge_y, sz + 1, "dirt")
                put_col_grass(wb, (sx, ridge_y + 1, sz + 1), (4, 1, 1, 4))

    # Rear north edge blends cleanly back into natural Y=85..86 ridge turf
    north_rim = sorted((nx, nz) for (nx, nz) in revet_cells if (nx, nz + 1) in trench_cells)
    for nx, nz in north_rim:
        if nx <= -4260:
            continue
        gy_n = _surface_y(wb, nx, nz - 1)
        if gy_n >= ridge_y + 1:
            put_col_grass(wb, (nx, ridge_y + 1, nz), (14, 4, 4, 14))
        else:
            set_grass(wb, nx, ridge_y, nz)

    # --- Roofed Log-and-Earth Dugout Nook (Блиндаж) at West Elbow (X=-4265..-4260, Z=3183..3186) ---
    # Headroom inside dugout: trench floor top = 84.0; roof beams at Y=86 (bottom=86.0 -> 2.0m full headroom!)
    for x in range(-4265, -4259):
        for z in (3183, 3184, 3185, 3186):
            if z in (3183, 3186):
                wb.set_block(x, ridge_y + 1, z, "spruce_wood", axis="x")  # Y=86 support wall beams
            else:
                wb.set_block(x, ridge_y + 1, z, "spruce_wood", axis="z")  # Y=86 solid log ceiling!
            # Sloped turf earth camouflage cap at Y=87 blending organically into the ridge!
            if z == 3183:
                put_col_grass(wb, (x, ridge_y + 2, z), (3, 12, 12, 3))
            elif z == 3186:
                put_col_grass(wb, (x, ridge_y + 2, z), (12, 3, 3, 12))
            else:
                put_col_grass(wb, (x, ridge_y + 2, z), (13, 13, 13, 13))
    # Close west end of dugout at X=-4266 (except keep north ramp entry open? Put NW ramp at X=-4259, Z=3183..3182!)
    for z in (3184, 3185):
        wb.set_block(-4266, trench_flr + 1, z, "spruce_wood", axis="z")
        wb.set_block(-4266, trench_flr + 2, z, "spruce_wood", axis="z")
        wb.set_block(-4266, ridge_y + 1, z, "spruce_wood", axis="z")
        put_col_grass(wb, (-4266, ridge_y + 2, z), (3, 3, 12, 12))

    # --- Two Bidirectional Walk-Out Entry Ramps (ZERO drop traps!) ---
    # Ramp 1: Rear North exit stair at X=-4258..-4257, Z=3183 -> Z=3181 (leading gently out to ridge Y=86!)
    for rx in (-4258, -4257):
        wb.set_block(rx, trench_flr, 3183, "spruce_planks")
        wb.set_block(rx, trench_flr + 1, 3183, "spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        for hy in (trench_flr + 2, trench_flr + 3, trench_flr + 4):
            wb.set_block(rx, hy, 3183, "air")
        wb.set_block(rx, trench_flr + 1, 3182, "dirt")
        wb.set_block(rx, trench_flr + 2, 3182, "spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        for hy in (trench_flr + 3, trench_flr + 4):
            wb.set_block(rx, hy, 3182, "air")
        wb.set_block(rx, ridge_y, 3181, "coarse_dirt")
        for hy in (ridge_y + 1, ridge_y + 2, ridge_y + 3):
            wb.set_block(rx, hy, 3181, "air")

    # Ramp 2: East exit stair at X=-4242..-4241, Z=3186..3187 (leading cleanly out to Y=85 meadow!)
    for rz in (3186, 3187):
        wb.set_block(-4242, trench_flr, rz, "spruce_planks")
        wb.set_block(-4242, trench_flr + 1, rz, "spruce_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        for hy in (trench_flr + 2, trench_flr + 3, trench_flr + 4):
            wb.set_block(-4242, hy, rz, "air")
        wb.set_block(-4241, trench_flr + 1, rz, "dirt")
        wb.set_block(-4241, trench_flr + 2, rz, "spruce_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        for hy in (trench_flr + 3, trench_flr + 4):
            wb.set_block(-4241, hy, rz, "air")
        wb.set_block(-4240, ridge_y, rz, "coarse_dirt")
        for hy in (ridge_y + 1, ridge_y + 2, ridge_y + 3):
            wb.set_block(-4240, hy, rz, "air")

    # Props via LayoutSolver (STRICTLY asserted landed!)
    with wb.create_solver() as solver:
        # Dugout nook interior (Y=84): command crate, field radio, stool, ammo box
        _must_place(solver, "wu_zi_xiang_7", (-4264, trench_flr + 1, 3184), "south", role="Ящик снаряжения в блиндаже", group="Окоп на гребне M2")
        _must_place(solver, "sfz_laoshishouyinji", (-4262, trench_flr + 1, 3184), "south", role="Полевая рация блиндажа", group="Окоп на гребне M2")
        _must_place(solver, "sfz_dengzi", (-4262, trench_flr + 1, 3185), "north", role="Табурет радиста", group="Окоп на гребне M2")
        _must_place(solver, "sfz_csdanyaoxiang", (-4260, trench_flr + 1, 3185), "east", role="Патронный ящик у входа в блиндаж", group="Окоп на гребне M2")

        # Main firing trench bay (Y=84): ready ammunition & trench floor clutter
        _must_place(solver, "sfz_csdanyaoxiang", (-4252, trench_flr + 1, 3187), "south", role="Боекомплект на огневой точке", group="Окоп на гребне M2")
        _must_place(solver, "sfz_csdanyaoxiang", (-4246, trench_flr + 1, 3187), "south", role="Боекомплект восточного фланга", group="Окоп на гребне M2")
        _must_place(solver, "sfz_dishangsanluodemuban", (-4249, trench_flr + 1, 3186), "east", role="Разбитые доски настила", group="Окоп на гребне M2")
        _must_place(solver, "sfz_dishangguantou_1", (-4256, trench_flr + 1, 3185), "south", role="Пустые консервы в окопе", group="Окоп на гребне M2")

        # Exterior downslope barbed wire (south of parapet, Z=3191..3193) + spaced 3D sandbags + open-air rear burn barrel!
        for wx, wz in ((-4262, 3190), (-4255, 3191), (-4249, 3192), (-4243, 3192)):
            wy = _surface_y(wb, wx, wz)
            wb.set_block(wx, wy, wz, "coarse_dirt")
            _must_place(solver, "tie_si_wang_1", (wx, wy + 1, wz), "south", role="Колючая проволока перед окопом", group="Окоп на гребне M2")
        # Open-air rear warm-up burn barrel safely outside wooden dugout on north meadow
        by_b = _surface_y(wb, -4250, 3182)
        wb.set_block(-4250, by_b, 3182, "coarse_dirt")
        _must_place(solver, "sfz_ranhaodetietong", (-4250, by_b + 1, 3182), "south", role="Бочка-кострище в тылу позиции", group="Окоп на гребне M2")
        _must_place(solver, "sfz_laji_4", (-4248, by_b + 1, 3182), "west", role="Окопный мусор в тылу", group="Окоп на гребне M2")


# =============================================================================
# 8. S39 EAST OVERLOOK CAMOUFLAGED RECON POST (ZERO EMERALDS, NO TENT/FIRE!)
# =============================================================================

def build_s39_east_overlook_post(wb: StudioWorkbench):
    """Demolish ALL 32 leftover Stalwar emerald_block cubes & junk (X=-3790..-3772, Z=3452..3472),
    remove ONLY the 2 vista-blocking oaks cleanly root-to-top-leaf, and build a distinctive
    camouflaged recon observation post overlooking East Rail Portal & the valley.
    """
    ty = 83
    flr_y = ty + 1  # 84

    # Step 1: 100% Wipe of ALL 32 emerald_block + legacy sponge/birch_stairs/oak_slab/birch_log row!
    _allow_box(wb, -3792, -3768, 81, 90, 3451, 3473)
    for x in range(-3791, -3770):
        for z in range(3452, 3473):
            for y in range(82, 89):
                n = wb.name((x, y, z))
                if n in (
                    "minecraft:emerald_block", "minecraft:sponge", "minecraft:birch_stairs",
                    "minecraft:oak_slab", "minecraft:birch_log", "minecraft:cobblestone_wall",
                ):
                    wb.put((x, y, z), state("air"), force=True)
            # Restore clean flat crest grass where legacy junk was dug into Y=82..83
            if wb.name((x, 83, z)) in AIR and wb.name((x, 82, z)) in ("minecraft:dirt", "minecraft:grass_block"):
                wb.set_block(x, 82, z, "dirt")
                set_grass(wb, x, 83, z)

    # Step 2: Remove ONLY the 2 vista-blocking oaks right in front of the NE overlook cleanly root-to-top-leaf!
    remove_tree_completely(wb, -3765, 3459)
    remove_tree_completely(wb, -3767, 3461)

    # Step 3: Natural organic observation post footing (X=-3782..-3772, Z=3457..3467, Y=83)
    pad_cells: dict[tuple[int, int], int] = {}
    for x in range(-3782, -3771):
        for z in range(3457, 3468):
            d = math.hypot((x + 3776.5) / 5.5, (z - 3462.0) / 5.5)
            if d > 1.05:
                continue
            wb.set_block(x, ty - 1, z, "dirt")
            h = det_hash(x, ty, z, 801)
            if d <= 0.72:
                wb.set_block(x, ty, z, "coarse_dirt" if h < 0.65 else "podzol")
            else:
                mat = "podzol" if h < 0.55 else "grass_block"
                if mat == "grass_block":
                    set_grass(wb, x, ty, z)
                else:
                    wb.set_block(x, ty, z, mat)
            for y in range(flr_y, flr_y + 5):
                if wb.name((x, y, z)) in PLANTS:
                    wb.put((x, y, z), state("air"), force=True)
            pad_cells[(x, z)] = ty
    _blend_single_layer_skirt(wb, pad_cells, ring=2)

    # Step 4: Low natural stone & weathered boulder observation parapet curving along the NE vista crest!
    parapet_stone = [
        (-3779, 3458), (-3778, 3458), (-3776, 3458), (-3774, 3459),
        (-3773, 3460), (-3773, 3462), (-3773, 3464),
    ]
    for px, pz in parapet_stone:
        mat = "mossy_cobblestone" if (px + pz) % 2 == 0 else "cobblestone"
        wb.put_collapsible((px, flr_y, pz), mat, "up", (14, 14, 10, 10))

    # Step 5: Distinctive Improvised Lean-To Olive Camo Tarpaulin Awning on 4 slim spruce_wood posts!
    # Awning footprint: X=-3780..-3775 (6m), Z=3460..3464 (5m); high NE (Y=87) sloping gently down SW (Y=86)!
    # 4 corner posts grounded cleanly on Y=83 -> Y=84..86 (2.6m+ open headroom underneath!)
    post_corners = [(-3780, 3460), (-3775, 3460), (-3780, 3464), (-3775, 3464)]
    for cx, cz in post_corners:
        top_y = flr_y + 3 if (cx == -3775 or cz == 3460) else flr_y + 2
        for y in range(flr_y, top_y + 1):
            put_framed_post(wb, (cx, y, cz), "spruce_wood", axis="y")
    # Horizontal timber ridge purlins along NE front & SW rear
    for rx in range(-3779, -3775):
        put_framed_post(wb, (rx, flr_y + 3, 3460), "spruce_wood", axis="x")
        put_framed_post(wb, (rx, flr_y + 2, 3464), "spruce_wood", axis="x")
    # Sloped crumpled olive military canvas awning (lapis_ore) spanning smoothly over the spotting nest!
    for x in range(-3780, -3774):
        for z in range(3460, 3465):
            # Pitch gently from North/NE high (Z=3460, Y=87 low slab) down to South/SW (Z=3464, Y=86 high slab)
            if z == 3460:
                wb.put_collapsible((x, flr_y + 3, z), "lapis_ore", "up", (14, 11, 11, 14)) if (x not in (-3780, -3775)) else wb.put_collapsible((x, flr_y + 4, z), "lapis_ore", "up", (3, 2, 2, 3))
            elif z == 3461:
                wb.put_collapsible((x, flr_y + 3, z), "lapis_ore", "up", (11, 8, 8, 11))
            elif z == 3462:
                wb.put_collapsible((x, flr_y + 3, z), "lapis_ore", "up", (8, 5, 5, 8))
            elif z == 3463:
                wb.put_collapsible((x, flr_y + 3, z), "lapis_ore", "up", (5, 2, 2, 5))
            else:
                wb.put_collapsible((x, flr_y + 2, z), "lapis_ore", "up", (16, 11, 11, 16)) if x not in (-3780, -3775) else wb.put_collapsible((x, flr_y + 3, z), "lapis_ore", "up", (3, 1, 1, 3))

    # Step 6: Recon Spotting Gear (ZERO tent, ZERO campfire, ZERO emerald_block!)
    with wb.create_solver() as solver:
        # Spaced 3D sandbags anchoring the NE parapet arc
        _must_place(solver, "sfz_xiao_sha_qiang", (-3777, flr_y, 3458), "north", role="Мешки с песком наблюдательного поста", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_xiao_sha_qiang", (-3773, flr_y, 3461), "east", role="Мешки с песком восточного сектора", group="Наблюдательный пост S39")
        # Improvised spotting desk + field comms radio + spotter stool facing NE vista
        _must_place(solver, "wu_zi_xiang_1", (-3777, flr_y, 3461), "north", role="Ящик-стол наблюдателя", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_laoshishouyinji", (-3776, flr_y, 3462), "northeast" if False else "east", role="Полевая радиостанция разведки", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_dengzi", (-3778, flr_y, 3462), "east", role="Табурет наблюдателя", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_csdanyaoxiang", (-3779, flr_y, 3461), "east", role="Боезапас разведчика", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_lvsebeibao", (-3779, flr_y, 3463), "north", role="Рюкзак разведчика под навесом", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_yiliaoxiangzi", (-3776, flr_y, 3463), "north", role="Полевая аптечка поста", group="Наблюдательный пост S39")
        # Rear perimeter wire & subtle lived-in recon debris
        _must_place(solver, "tie_si_wang_1", (-3781, flr_y, 3466), "south", role="Колючка прикрытия тыла", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_dishangguantou_1", (-3778, flr_y, 3463), "south", role="Сухпаёк разведчика", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_shuipinglaji", (-3776, flr_y, 3460), "north", role="Фляга/бутылка у бруствера", group="Наблюдательный пост S39")
        _must_place(solver, "sfz_laji_4", (-3778, flr_y, 3460), "east", role="Сор на позиции", group="Наблюдательный пост S39")


# =============================================================================
# 9. M1 WEST COVERT STALKER HIDEOUT (ROCK OUTCROP + FALLEN SPRUCE TRUNK!)
# =============================================================================

def build_m1_west_covert_hideout(wb: StudioWorkbench):
    """Build a unique covert stalker cache tucked naturally into the Y=80..82 hillside slope at
    X=-4374..-4364, Z=3608..3617 under a natural glacial rock outcrop & fallen spruce_wood trunk
    (NO circular cut level pad, NO tent clone!), strictly south of existing spruce cluster Z<=3608.
    """
    # Natural ground sits at Y=81 along Z=3609..3610 and Y=80 along Z=3611..3616!
    _allow_box(wb, -4376, -4362, 78, 86, 3608, 3619)

    # Organic foot-worn podzol/coarse_dirt pocket strictly following natural Y=80..81 contour (NO cut circle!)
    base_y = 80
    for x in range(-4374, -4364):
        for z in range(3611, 3618):
            if math.hypot((x + 4369.0) / 4.8, (z - 3614.0) / 3.4) > 1.05:
                continue
            wb.set_block(x, base_y - 1, z, "dirt")
            wb.set_block(x, base_y, z, _coherent_ground(x, z, "podzol"))
            for y in range(base_y + 1, base_y + 5):
                n = wb.name((x, y, z))
                if n not in AIR and "leaves" not in n and "_log" not in n and "_wood" not in n:
                    wb.put((x, y, z), state("air"), force=True)

    # --- A. Natural Glacial Rock Outcrop Backdrop embedded into the north Y=81 hillside (Z=3609..3611) ---
    rock_core = [
        (-4373, 3609, 2), (-4372, 3609, 3), (-4371, 3609, 3), (-4370, 3609, 3), (-4369, 3609, 2),
        (-4373, 3610, 2), (-4372, 3610, 3), (-4371, 3610, 3), (-4370, 3610, 2), (-4369, 3610, 2),
        (-4373, 3611, 1), (-4372, 3611, 2), (-4368, 3610, 1),
    ]
    for rx, rz, rh in rock_core:
        gy = _surface_y(wb, rx, rz)
        for dy in range(0, rh):
            mat = "mossy_cobblestone" if (rx + rz + dy) % 3 == 0 else ("cobblestone" if dy == rh - 1 else "stone")
            wb.set_block(rx, gy + dy, rz, mat)
        # Asymmetric faceted boulder cap
        wb.put_collapsible((rx, gy + rh, rz), "mossy_cobblestone" if (rx + rz) % 2 == 0 else "cobblestone", "up", (9, 5, 11, 7))

    # --- B. Massive Fallen minecraft:spruce_wood Trunk + Mossy Stump framing the west flank ---
    wb.set_block(-4374, base_y + 1, 3611, "spruce_wood", axis="y")  # weathered root stump
    wb.set_block(-4374, base_y + 2, 3611, "spruce_wood", axis="y")
    for lz in (3612, 3613, 3614, 3615, 3616):
        wb.set_block(-4373, base_y + 1, lz, "spruce_wood", axis="z")
        if lz in (3612, 3613):
            wb.set_block(-4373, base_y + 2, lz, "spruce_wood", axis="z")

    # --- C. Improvised Low Camo Tarpaulin Lean-To tucked directly under the Rock Outcrop Lip! ---
    # Slung from rock outcrop (Z=3610, Y=83) out south over stash hollow (Z=3611..3613, X=-4371..-4369)
    put_framed_post(wb, (-4371, base_y + 1, 3613), "spruce_wood", axis="y")
    put_framed_post(wb, (-4371, base_y + 2, 3613), "spruce_wood", axis="y")
    put_framed_post(wb, (-4369, base_y + 1, 3613), "spruce_wood", axis="y")
    put_framed_post(wb, (-4369, base_y + 2, 3613), "spruce_wood", axis="y")
    for x in (-4371, -4370, -4369):
        wb.put_collapsible((x, base_y + 3, 3611), "lapis_ore", "up", (13, 8, 8, 13))
        wb.put_collapsible((x, base_y + 3, 3612), "lapis_ore", "up", (8, 3, 3, 8))
        wb.put_collapsible((x, base_y + 2, 3613), "lapis_ore", "up", (16, 11, 11, 16)) if x == -4370 else wb.put_collapsible((x, base_y + 3, 3613), "lapis_ore", "up", (3, 1, 1, 3))

    # --- D. Small Ringed Stone Firepit strictly OUTSIDE the lean-to + sitting spruce_wood log ---
    wb.set_block(-4367, base_y, 3615, "cobblestone")
    for fdx, fdz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        # Low pebble curb ring around firepit
        if (fdx, fdz) in ((1, 0), (0, 1)):
            wb.put_collapsible((-4367 + fdx, base_y + 1, 3615 + fdz), "cobblestone", "up", (4, 4, 4, 4))
    # Sitting spruce_wood log facing the firepit
    wb.set_block(-4369, base_y + 1, 3616, "spruce_wood", axis="x")
    wb.set_block(-4368, base_y + 1, 3616, "spruce_wood", axis="x")

    # --- E. Covert Stash & Natural Camp Clutter (STRICTLY asserted landed!) ---
    with wb.create_solver() as solver:
        _must_place(solver, "sfz_gouhuo", (-4367, base_y + 1, 3615), "south", role="Скрытое кострище схрона", group="Скрытый схрон M1")
        _must_place(solver, "sfz_dengshanbao", (-4370, base_y + 1, 3611), "south", role="Рюкзак сталкера под скалой", group="Скрытый схрон M1")
        _must_place(solver, "sfz_gongjuxiang", (-4370, base_y + 1, 3612), "east", role="Инструмент и ремнабор", group="Скрытый схрон M1")
        _must_place(solver, "sfz_yiliaoxiangzi", (-4371, base_y + 1, 3612), "east", role="Спрятанная аптечка", group="Скрытый схрон M1")
        _must_place(solver, "sfz_youtong", (-4368, base_y + 1, 3611), "south", role="Тайниковая бочка у валуна", group="Скрытый схрон M1")
        _must_place(solver, "sfz_dishangguantou_1", (-4368, base_y + 1, 3614), "south", role="Консервы у кострища", group="Скрытый схрон M1")
        _must_place(solver, "sfz_shuipinglaji", (-4366, base_y + 1, 3614), "west", role="Пустая бутылка", group="Скрытый схрон M1")
        _must_place(solver, "sfz_laji_4", (-4371, base_y + 1, 3615), "east", role="Следы ночёвки у бревна", group="Скрытый схрон M1")


# =============================================================================
# 10. AUTO-TRACKED WIRED HIGHWAY POWER LINE + SAFE DEADWOOD & BOULDERS
# =============================================================================

def _scan_live_highway_and_roads(view: WorldView) -> tuple[dict[int, tuple[int, int, int]], set[tuple[int, int]]]:
    """Trace the exact live highway asphalt span (x_west, x_east, ground_y) for every Z=3173..4148
    and collect all road/gravel columns across Cordon so boulders/logs never encroach within 10m.
    """
    raw_hwy: dict[int, tuple[int, int, int]] = {}
    all_road_cols: set[tuple[int, int]] = set()

    # Scan main highway corridor Z=3173..4148 (step 1)
    for z in range(3173, 4149):
        # Expected highway X band from south to north to keep scan fast & accurate
        if z >= 3850:
            sx0, sx1 = -4385, -4315
        elif z >= 3650:
            sx0, sx1 = -4355, -4155
        elif z >= 3520:
            sx0, sx1 = -4190, -4100
        else:
            sx0, sx1 = -4145, -4085
        rxs = []
        ys = []
        for x in range(sx0, sx1 + 1):
            gy, eff = _orig_surface_y(view, x, z, y_hi=96, y_lo=64)
            if eff in ROAD_MATS:
                rxs.append(x)
                ys.append(gy)
                all_road_cols.add((x, z))
        if len(rxs) >= 4:
            # Find widest contiguous run (gap <= 2)
            best_run = (rxs[0], rxs[0])
            s = e = rxs[0]
            for v in rxs[1:]:
                if v <= e + 2:
                    e = v
                else:
                    if e - s > best_run[1] - best_run[0]:
                        best_run = (s, e)
                    s = e = v
            if e - s > best_run[1] - best_run[0]:
                best_run = (s, e)
            if best_run[1] - best_run[0] >= 3:
                ym = sorted(ys)[len(ys) // 2]
                raw_hwy[z] = (best_run[0], best_run[1], ym)

    # Smooth highway east/west edges across small gaps (median filter window=7)
    hwy_trace: dict[int, tuple[int, int, int]] = {}
    for z in range(3173, 4149):
        nbrs = [raw_hwy[zz] for zz in range(z - 5, z + 6) if zz in raw_hwy]
        if nbrs:
            xw = sorted(t[0] for t in nbrs)[len(nbrs) // 2]
            xe = sorted(t[1] for t in nbrs)[len(nbrs) // 2]
            ym = sorted(t[2] for t in nbrs)[len(nbrs) // 2]
            hwy_trace[z] = (xw, xe, ym)

    return hwy_trace, all_road_cols


def _string_sagging_wire(wb: StudioWorkbench, p0: tuple[int, int, int], p1: tuple[int, int, int]) -> int:
    """String a REAL continuous sagging overhead raidpack:bunker_cable wire between two intact power poles!
    Backed directly above by a sleek 0.25m steel messenger carrier (framed_post cyan_terracotta) so the
    span forms a genuine catenary curve with ZERO CABLE_DETACHED / CABLE_STUB / FLOATING_ISLAND errors.
    """
    x0, y0, z0 = p0
    x1, y1, z1 = p1
    dx = x1 - x0
    dz = z1 - z0
    dist = math.hypot(dx, dz)
    if dist < 6.0 or dist > 42.0:
        return 0

    steps = max(abs(dx), abs(dz))
    sag_amp = min(2.2, max(1.2, dist * 0.065))

    # Build 6-connected staircase path of (x, y, z) cells between poles
    raw_pts: list[tuple[int, int, int]] = []
    for i in range(1, steps):
        t = i / float(steps)
        wx = int(round(x0 + dx * t))
        wz = int(round(z0 + dz * t))
        wy = int(round(y0 + (y1 - y0) * t - sag_amp * 4.0 * t * (1.0 - t)))
        if in_exclusion(wx, wz) or not wb.in_bounds((wx, wy, wz)) or not wb.in_bounds((wx, wy + 1, wz)):
            return 0  # Abort span cleanly if it would cross an exclusion zone
        raw_pts.append((wx, wy, wz))

    # Deduplicate and bridge diagonal/vertical transitions so BOTH carrier & cable are 100% 6-connected
    path: list[tuple[int, int, int]] = []
    prev = p0
    for pt in raw_pts:
        if pt == prev:
            continue
        # Insert horizontal corner bridge if both X and Z changed simultaneously
        if pt[0] != prev[0] and pt[2] != prev[2]:
            mid = (pt[0], prev[1], prev[2])
            if not in_exclusion(mid[0], mid[2]):
                path.append(mid)
                prev = mid
        # Insert intermediate step if Y changed by 1 along same step
        if pt[1] != prev[1] and (pt[0] != prev[0] or pt[2] != prev[2]):
            mid = (pt[0], prev[1], pt[2])
            if not in_exclusion(mid[0], mid[2]):
                path.append(mid)
        path.append(pt)
        prev = pt

    placed = 0
    for idx, (wx, wy, wz) in enumerate(path):
        # Determine local horizontal cable axis
        nx, ny, nz = path[idx + 1] if idx + 1 < len(path) else p1
        px, py, pz = path[idx - 1] if idx > 0 else p0
        dom_axis = "x" if abs(nx - px) > abs(nz - pz) else "z"
        _allow_box(wb, wx, wx, wy, wy + 1, wz, wz)
        if wb.name((wx, wy + 1, wz)) in AIR or "leaves" in wb.name((wx, wy + 1, wz)):
            put_framed_post(wb, (wx, wy + 1, wz), "cyan_terracotta", axis=dom_axis)
        if wb.name((wx, wy, wz)) in AIR or "leaves" in wb.name((wx, wy, wz)):
            wb.set_block(wx, wy, wz, "raidpack:bunker_cable", axis=dom_axis, mount="ceiling")
            placed += 1
    wb.features["bunker_cables"] += placed
    wb.features["power_wire_spans"] += 1
    return placed


def build_highway_power_line(wb: StudioWorkbench, hwy_trace: dict[int, tuple[int, int, int]], all_road_cols: set[tuple[int, int]]):
    """Auto-track the LIVE east highway shoulder from South KPP north to North Yard (4-6m off asphalt,
    ~28-34m spacing, skipping exclusion zones & roadside sites cleanly), build concrete utility poles
    (including 2 dramatic broken/leaning poles with snapped dangling vertical wires), and string REAL
    sagging overhead raidpack:bunker_cable spans between every consecutive pair of intact poles!
    """
    # Reserved Z bands occupied by roadside structures (S20 bus, S23 stop + ATP turnoff)
    roadside_skip_z = [(3600, 3624), (3690, 3711)]

    def min_asphalt_dist(px: int, pz: int) -> float:
        best = 99.0
        for dx in range(-9, 10):
            for dz in range(-9, 10):
                if (px + dx, pz + dz) in all_road_cols:
                    d = math.hypot(dx, dz)
                    if d < best:
                        best = d
        return best

    # Walk south-to-north along live highway east shoulder placing poles ~30m arc-length apart
    selected_poles: list[dict] = []
    last_pos: tuple[int, int] | None = None
    for z in range(4104, 3181, -1):
        if z not in hwy_trace:
            continue
        if any(a <= z <= b for a, b in roadside_skip_z):
            continue
        xw, xe, hy = hwy_trace[z]
        cand_x = xe + 5  # Strictly 5m east of live highway asphalt edge!
        if last_pos is not None and math.hypot(cand_x - last_pos[0], z - last_pos[1]) < 29.0:
            continue
        # Search tiny +-1m X tweak to hit clean [4.2, 6.8]m from live asphalt & avoid trees/exclusions
        chosen = None
        for dx_try in (0, 1, -1, 2):
            px = cand_x + dx_try
            if not wb.in_bounds((px, hy, z)):
                continue
            if in_exclusion(px, z) or in_zone_no_build(px, z):
                continue
            # Also ensure +-2m crossarm & ground collar stay outside all exclusion zones!
            if any(in_exclusion(px + ox, z + oz) for ox in (-2, 2) for oz in (-2, 2)):
                continue
            d_asp = min_asphalt_dist(px, z)
            if not (4.0 <= d_asp <= 7.5):
                continue
            gy = _surface_y(wb, px, z)
            if abs(gy - hy) > 5:
                continue
            gmat = wb.name((px, gy, z))
            if gmat not in NATURAL_SOIL and not gmat.startswith("framedblocks:"):
                continue
            chosen = (px, gy, z, d_asp)
            break
        if chosen is not None:
            px, gy, pz, d_asp = chosen
            selected_poles.append({"x": px, "y": gy, "z": pz, "d_asp": round(d_asp, 2), "broken": False})
            last_pos = (px, pz)

    # Pick 2 dramatic broken/leaning poles (1 in South Cordon near Z~3880, 1 in North Cordon near Z~3380)
    broken_targets = [3880, 3380]
    for bt in broken_targets:
        cands = [p for p in selected_poles if abs(p["z"] - bt) <= 45]
        if cands:
            best_p = min(cands, key=lambda p: abs(p["z"] - bt))
            best_p["broken"] = True

    # Build every pole & track wire attachment top points
    pole_anchors: list[tuple[dict, tuple[int, int, int] | None]] = []
    for idx, p in enumerate(selected_poles):
        px, gy, pz = p["x"], p["y"], p["z"]
        # Cleanly clear any tree directly intersecting this pole
        for tx in range(px - 1, px + 2):
            for tz in range(pz - 1, pz + 2):
                tgy = _surface_y(wb, tx, tz)
                if "_log" in wb.name((tx, tgy + 1, tz)) or "_wood" in wb.name((tx, tgy + 1, tz)):
                    remove_tree_completely(wb, tx, tz)
        gy = _surface_y(wb, px, pz)
        p["y"] = gy
        _allow_box(wb, px - 2, px + 6, gy - 1, gy + 12, pz - 2, pz + 2)
        # Weathered earth base collar
        wb.set_block(px, gy, pz, "stone_bricks")
        for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            if not in_exclusion(px + ox, pz + oz) and wb.name((px + ox, gy, pz + oz)) == "minecraft:grass_block":
                wb.set_block(px + ox, gy, pz + oz, "coarse_dirt")

        if p["broken"]:
            # Snapped Soviet concrete pole stub (gy+1..gy+4) + fallen shaft lying EAST away from road (+X)!
            wb.set_block(px, gy + 1, pz, "gray_wool")
            wb.set_block(px, gy + 2, pz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            put_framed_post(wb, (px, gy + 3, pz), "gray_wool", axis="y")
            put_framed_post(wb, (px, gy + 4, pz), "gray_wool", axis="y")
            # Leaning/tilted snapped crossarm stub at (px+1, gy+4, pz) with 3-block dangling snapped wire!
            put_framed_post(wb, (px + 1, gy + 4, pz), "cyan_terracotta", axis="x")
            for wy in (gy + 3, gy + 2, gy + 1):
                if wb.name((px + 1, wy, pz)) in AIR:
                    wb.set_block(px + 1, wy, pz, "raidpack:bunker_cable", axis="y", mount="ceiling")
                    wb.features["bunker_cables"] += 1
            # Fallen broken concrete shaft lying east away from highway (px+2..px+6)
            for k in range(2, 7):
                fx = px + k
                if in_exclusion(fx, pz) or (fx, pz) in all_road_cols:
                    break
                fgy = _surface_y(wb, fx, pz)
                if abs(fgy - gy) <= 2 and wb.name((fx, fgy + 1, pz)) in AIR | PLANTS:
                    put_framed_post(wb, (fx, fgy + 1, pz), "gray_wool", axis="x")
            wb.features["power_poles_broken"] += 1
            pole_anchors.append((p, None))
        else:
            # Tall intact Soviet reinforced-concrete utility pole (SV-95, 10m tall!)
            wb.set_block(px, gy + 1, pz, "gray_wool")
            wb.set_block(px, gy + 2, pz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            for dy in range(3, 10):
                put_framed_post(wb, (px, gy + dy, pz), "gray_wool", axis="y")
            # Horizontal steel crossarm perpendicular to road (E-W: px-1..px+1 at gy+9) + ceramic insulators
            put_framed_post(wb, (px - 1, gy + 9, pz), "cyan_terracotta", axis="x")
            put_framed_post(wb, (px, gy + 9, pz), "cyan_terracotta", axis="x")
            put_framed_post(wb, (px + 1, gy + 9, pz), "cyan_terracotta", axis="x")
            wb.set_block(px - 1, gy + 10, pz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            wb.set_block(px + 1, gy + 10, pz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            wb.features["power_poles_intact"] += 1
            # Wire attaches directly under center crossarm at (px, gy + 8, pz) with messenger at gy + 9
            pole_anchors.append((p, (px, gy + 8, pz)))

    # String REAL sagging overhead raidpack:bunker_cable wires between every consecutive pair of intact poles!
    for i in range(len(pole_anchors) - 1):
        p0, a0 = pole_anchors[i]
        p1, a1 = pole_anchors[i + 1]
        if a0 is None or a1 is None:
            # Add a dramatic 3-block snapped dangling wire on the intact pole adjacent to a broken pole!
            intact_anchor = a0 if a0 is not None else a1
            if intact_anchor is not None:
                ix, iy, iz = intact_anchor
                # Hang under east crossarm tip (ix+1, iy+1, iz) -> solid backing = crossarm!
                for wy in (iy, iy - 1, iy - 2):
                    if wb.name((ix + 1, wy, iz)) in AIR:
                        wb.set_block(ix + 1, wy, iz, "raidpack:bunker_cable", axis="y", mount="ceiling")
                        wb.features["bunker_cables"] += 1
            continue
        dist = math.hypot(p1["x"] - p0["x"], p1["z"] - p0["z"])
        if dist <= 38.0:
            _string_sagging_wire(wb, a0, a1)

    return selected_poles


def build_natural_deadwood_and_boulders(wb: StudioWorkbench, all_road_cols: set[tuple[int, int]]):
    """Scatter natural fallen spruce_wood trunks, deadwood snags, and low asymmetric glacial boulders
    strictly OUTSIDE all 14 exclusion zones (+6m buffer), outside anomaly zones, AND >=10m off EVERY
    road, gravel trail, and rail embankment (Z=3450..3495)!
    """
    # Also scan secondary gravel roads near ATP/M3/PigFarm for the >=10m road clearance check
    def is_safe_wilderness(cx: int, cz: int, r: int = 5) -> bool:
        # Check rail embankment corridor (Z=3452..3498 across X=-4460..-3710 -> >=10m clear means Z not in 3442..3508!)
        if 3442 <= cz <= 3508:
            return False
        for ox in range(-r, r + 1, 2):
            for oz in range(-r, r + 1, 2):
                if not wb.in_bounds((cx + ox, 75, cz + oz)):
                    return False
                if in_exclusion(cx + ox, cz + oz) or in_zone_no_build(cx + ox, cz + oz):
                    return False
        # Check no living tree sits right on the boulder/log/snag footprint
        for ox in range(-r, r + 1):
            for oz in range(-r, r + 1):
                gy = _surface_y(wb, cx + ox, cz + oz)
                for dy in range(1, 8):
                    nn = wb.name((cx + ox, gy + dy, cz + oz))
                    if "leaves" in nn or "_log" in nn or "_wood" in nn:
                        return False
        # Strictly >= 10m off every highway/road/gravel column!
        for ox in range(-10, 11, 2):
            for oz in range(-10, 11, 2):
                if (cx + ox, cz + oz) in all_road_cols:
                    return False
                gy = _surface_y(wb, cx + ox, cz + oz)
                gm = wb.name((cx + ox, gy, cz + oz))
                if gm in ROAD_MATS or gm in GRAVEL_TRAIL_MATS:
                    return False
        return True

    fallen_logs = [
        (-4390, 3690, "x", 5), (-4358, 3555, "z", 5), (-4310, 3640, "x", 4),
        (-4380, 3360, "z", 5), (-4350, 3290, "x", 5), (-4268, 3236, "z", 4),
        (-4076, 3230, "x", 5), (-3960, 3325, "z", 5), (-3810, 3350, "x", 4),
        (-3890, 3525, "z", 5), (-3780, 3555, "x", 5), (-3920, 3595, "z", 4),
        (-4050, 3765, "x", 5), (-4230, 3880, "z", 5), (-4410, 3960, "x", 4),
        (-4260, 4020, "z", 5), (-4110, 3830, "x", 4),
    ]
    for lx, lz, ax, length in fallen_logs:
        if not is_safe_wilderness(lx + (length // 2 if ax == "x" else 0), lz + (length // 2 if ax == "z" else 0), r=length):
            continue
        gy = _surface_y(wb, lx, lz)
        if wb.name((lx, gy, lz)) not in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol"):
            continue
        _allow_box(wb, lx - 1, lx + length + 2, gy, gy + 4, lz - 1, lz + length + 2)
        wb.set_block(lx, gy + 1, lz, "spruce_wood", axis="y")
        for k in range(2, length + 2):
            px = lx + (k if ax == "x" else 0)
            pz = lz + (k if ax == "z" else 0)
            if in_exclusion(px, pz):
                break
            py = _surface_y(wb, px, pz)
            if abs(py - gy) <= 2 and wb.name((px, py + 1, pz)) in AIR | PLANTS:
                wb.set_block(px, py + 1, pz, "spruce_wood", axis=ax)
        wb.features["fallen_spruce_logs"] += 1

    snags = [
        (-4395, 3645, 6), (-4345, 3530, 7), (-4375, 3320, 6), (-4328, 3285, 7),
        (-4072, 3212, 6), (-3978, 3230, 7), (-3795, 3325, 6), (-3818, 3535, 7),
        (-3945, 3568, 6), (-4070, 3745, 6), (-4245, 3920, 7), (-4395, 3915, 6),
    ]
    for sx, sz, h in snags:
        if not is_safe_wilderness(sx, sz, r=2):
            continue
        gy = _surface_y(wb, sx, sz)
        if wb.name((sx, gy, sz)) not in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol"):
            continue
        _allow_box(wb, sx, sx, gy, gy + h + 1, sz, sz)
        for dy in range(1, h + 1):
            wb.set_block(sx, gy + dy, sz, "spruce_wood", axis="y")
        wb.features["deadwood_snags"] += 1

    boulders = [
        (-4355, 3655), (-4325, 3580), (-4365, 3395), (-4285, 3325), (-4055, 3220),
        (-3945, 3355), (-3905, 3530), (-3792, 3592), (-4215, 3775),
        (-4285, 3865), (-4385, 3985), (-4245, 3985), (-4030, 3785),
    ]
    for bx, bz in boulders:
        if not is_safe_wilderness(bx, bz, r=3):
            continue
        gy = _surface_y(wb, bx, bz)
        if wb.name((bx, gy, bz)) not in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol"):
            continue
        _allow_box(wb, bx - 2, bx + 2, gy, gy + 3, bz - 2, bz + 2)
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                if abs(dx) + abs(dz) == 2 and det_hash(bx + dx, 0, bz + dz, 899) < 0.5:
                    continue
                if in_exclusion(bx + dx, bz + dz):
                    continue
                py = _surface_y(wb, bx + dx, bz + dz)
                mat = "mossy_cobblestone" if det_hash(bx + dx, 1, bz + dz, 898) < 0.42 else ("cobblestone" if (dx + dz) % 2 == 0 else "stone")
                if dx == 0 and dz == 0:
                    wb.set_block(bx, py + 1, bz, mat)
                    wb.put_collapsible((bx, py + 2, bz), mat, "up", (7, 5, 9, 6))
                else:
                    wb.put_collapsible((bx + dx, py + 1, bz + dz), mat, "up", (10, 6, 8, 12))
        wb.features["glacial_boulders"] += 1


# =============================================================================
# STRICT POST-BUILD INVARIANT ASSERTIONS
# =============================================================================

def assert_all_invariants(wb: StudioWorkbench, poles: list[dict], all_road_cols: set[tuple[int, int]]):
    """Hard gate verifying ALL 10 audit rules before preview export or commit!"""
    # 1. ZERO blocks placed inside ANY of the 14 exclusion zones (+6m buffer, respecting South Gate Z>=3173 connector!)
    for (x, y, z) in wb.edits:
        excl = in_exclusion(x, z, allow_south_gate_connector=True)
        assert excl is None, f"EXCLUSION ZONE VIOLATION at {(x, y, z)}: inside {excl}!"
        assert z >= 3173, f"NORTH YARD VIOLATION at {(x, y, z)}: Z < 3173!"

    # 2. ZERO banned/ugly blocks emitted, ALL grass_block have snowy=false, ALL logs/wood are spruce_wood
    for pos, blk in wb.edits.items():
        n = get(blk, "Name")
        assert n not in BANNED_EMIT_BLOCKS, f"Banned/ugly block emitted: {n} at {pos}"
        if n == "minecraft:grass_block":
            props = get(blk, "Properties", {}) or {}
            assert str(get(props, "snowy", "")) == "false", f"grass_block missing snowy=false at {pos}"
        if n == "framedblocks:framed_collapsible_block" or n == "framedblocks:framed_post":
            be = wb.bes.get(pos, {})
            camo_st = get(get(be, "camo", {}), "state", {})
            camo_n = get(camo_st, "Name", "")
            assert camo_n not in BANNED_EMIT_BLOCKS, f"Banned FramedBlocks camo {camo_n} at {pos}"
            if camo_n == "minecraft:grass_block":
                cprops = get(camo_st, "Properties", {}) or {}
                assert str(get(cprops, "snowy", "")) == "false", f"Framed grass_block missing snowy=false at {pos}"
        if ("_log" in n or "_wood" in n) and n != "minecraft:spruce_wood":
            raise AssertionError(f"Non-spruce wood emitted: {n} at {pos}")

    # 3. ZERO leftover minecraft:emerald_block at S25+S27 and S39!
    for label, (x0, x1, y0, y1, z0, z1) in (
        ("S25+S27", (-4289, -4265, 73, 82, 3732, 3760)),
        ("S39", (-3791, -3770, 81, 88, 3452, 3473)),
    ):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    assert wb.name((x, y, z)) != "minecraft:emerald_block", f"Leftover emerald_block at {label} {(x, y, z)}!"

    # 4. ZERO legacy S20 Stalwar bus blocks left in ravine!
    for x in range(-4176, -4169):
        for z in range(3693, 3710):
            for y in range(70, 75):
                assert wb.name((x, y, z)) in AIR, f"Leftover legacy S20 ravine junk {wb.name((x, y, z))} at {(x, y, z)}!"

    # 5. ZERO power poles on asphalt, every pole strictly 4..7.5m off east shoulder, and real wires strung!
    assert len(poles) >= 12, f"Expected >=12 auto-tracked highway poles, got {len(poles)}"
    for p in poles:
        assert (p["x"], p["z"]) not in all_road_cols, f"Power pole dropped on highway asphalt at {p}!"
        assert 4.0 <= p["d_asp"] <= 7.5, f"Power pole drifted off shoulder: {p}"
    assert wb.features["power_wire_spans"] >= 8, f"Expected >=8 wired overhead spans, got {wb.features['power_wire_spans']}"
    assert wb.features["bunker_cables"] >= 150, f"Expected >=150 bunker_cable segments, got {wb.features['bunker_cables']}"

    # 6. ZERO edits on M3 live gravel road Z=3616..3626
    for (x, y, z) in wb.edits:
        if -3865 <= x <= -3820 and 3616 <= z <= 3628:
            raise AssertionError(f"M3 edit encroached onto live gravel road at {(x, y, z)}!")

    # 7. ZERO edits in old forest clearcut M2 (-4336..-4308, 3246..3272) or M4 camp (-3945..-3910, 3235..3270) or old M5 (-4112..-4092, 3648..3668)
    for (x, y, z) in wb.edits:
        assert not (-4336 <= x <= -4308 and 3246 <= z <= 3272), f"Edit leaked into untouched M2 forest at {(x, y, z)}"
        assert not (-3945 <= x <= -3910 and 3235 <= z <= 3270), f"Edit leaked into forbidden M4 Rift camp area at {(x, y, z)}"
        assert not (-4112 <= x <= -4092 and 3648 <= z <= 3668), f"Edit leaked into old forest M5 at {(x, y, z)}"

    # 8. Builder 02 seam sync: ZERO overhanging oak leaves left at X=-4301..-4297, Y=88..102, Z=3173..3175
    for x in range(-4301, -4296):
        for z in range(3173, 3176):
            for y in range(88, 103):
                assert "leaves" not in wb.name((x, y, z)), f"Leftover Builder-02 canopy leaf at {(x, y, z)}"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    hwy_trace, all_road_cols = _scan_live_highway_and_roads(view)

    build_north_yard_south_gate_road(wb)
    build_s23_soviet_bus_stop(wb)
    build_s20_soviet_bus(wb)
    build_s25_s27_roadside_trailer(wb)
    build_m5_atp_fork_ambush(wb)
    build_m3_drainage_substation(wb)
    build_m2_overlook_trench(wb)
    build_s39_east_overlook_post(wb)
    build_m1_west_covert_hideout(wb)
    poles = build_highway_power_line(wb, hwy_trace, all_road_cols)
    build_natural_deadwood_and_boulders(wb, all_road_cols)

    assert_all_invariants(wb, poles, all_road_cols)
    wb.notes.append(f"Auto-tracked {len(poles)} highway poles ({wb.features['power_poles_intact']} intact, {wb.features['power_poles_broken']} broken), {wb.features['power_wire_spans']} wired spans.")
    return wb


# =============================================================================
# PREVIEW WORLD EXPORT & WIDE +40m / CLOSE-UP GPU VERIFICATION SUITE
# =============================================================================

def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Materialize a standalone readable preview world copy (NEVER touches saves/projecty-world!)."""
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

    # Copy neighboring unedited region files so +40m context renders never hit empty void
    staged_names = {Path(raw).name for raw in paths}
    src_reg = WORLD_DEFAULT / "region"
    for rx in (-10, -9, -8, -7):
        for rz in (5, 6, 7, 8, 9):
            fname = f"r.{rx}.{rz}.mca"
            if fname not in staged_names and (src_reg / fname).exists():
                shutil.copy2(src_reg / fname, reg_dir / fname)


def render_verification_suite(preview_dir: Path, renders_dir: Path):
    """Render wide +40m context overviews & close-up architectural/interior GPU sheets for ALL 9 sites + power line."""
    from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    renders_dir.mkdir(parents=True, exist_ok=True)
    pview = WorldView(preview_dir)
    overlay = PlanOverlay(view=pview)

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        def render_sheet(filename: str, title: str, shots: list[tuple[str, tuple[int, int, int, int, int, int], tuple[float, float, float], tuple[float, float, float], float]]):
            imgs = []
            for label, bbox, eye, target, fov in shots:
                mesh = build_gpu_mesh(overlay, hd_assets, bbox, whitebox=False)
                cam = {"label": label, "eye": list(eye), "target": list(target), "fov": fov}
                imgs.append(insp.render_views(mesh, [cam], size=(820, 480), outdoor=True)[0])
            out_p = renders_dir / filename
            make_contact_sheet(imgs, cols=2, title=title).save(out_p)
            print(f"RENDER_SAVED: {out_p}")
            return out_p

        # Sheet 1: S23 Bus Stop (West-Facing!) & M5 ATP Fork Ambush (Wide + Close-ups)
        render_sheet(
            "01_s23_bus_stop_and_m5_atp_fork.png",
            "10B Sheet 1 — S23 Soviet Bus Stop (Facing West to Highway) & M5 Real ATP Road Bend",
            [
                ("1A. S23 + M5 Wide +40m Aerial Context (Highway, Bus Bay, ATP Road)", (-4175, -4076, 68, 92, 3594, 3646), (-4155.0, 108.0, 3645.0), (-4125.0, 75.0, 3616.0), 66.0),
                ("1B. S23 Highway Approach Looking East (West-Facing Pavilion & Pull-Off Bay)", (-4164, -4130, 71, 86, 3602, 3628), (-4155.0, 77.2, 3618.0), (-4139.0, 76.2, 3614.5), 68.0),
                ("1C. S23 Close-Up Interior (West-Facing Benches, Bin, Overhang, Masonry)", (-4150, -4133, 72, 84, 3606, 3624), (-4144.5, 76.8, 3611.0), (-4138.0, 76.0, 3615.0), 72.0),
                ("1D. M5 ATP Gravel Road Approach Looking SE (Open >=5.5m Carriageway & Flanking Cover)", (-4128, -4084, 71, 86, 3608, 3640), (-4118.0, 78.2, 3616.5), (-4101.0, 75.2, 3623.0), 72.0),
            ],
        )

        # Sheet 2: S20 Soviet Bus on Highway Shoulder (Wide, Exterior 3/4, Low Clearance & Interior)
        render_sheet(
            "02_s20_soviet_bus_shoulder.png",
            "10B Sheet 2 — S20 Soviet LAZ/PAZ Bus on Highway Shoulder (Svalka Rolling-Stock Standard)",
            [
                ("2A. S20 Wide +40m Aerial (Highway, Culvert Exit, Shoulder Bus & Cleared Ravine)", (-4232, -4164, 65, 92, 3676, 3724), (-4185.0, 102.0, 3726.0), (-4202.0, 75.0, 3698.0), 66.0),
                ("2B. S20 Highway Approach Looking SE (Front Grille, Sloped Windshield, Unobstructed Road)", (-4218, -4188, 70, 86, 3688, 3714), (-4212.5, 77.6, 3690.5), (-4199.5, 77.2, 3700.0), 68.0),
                ("2C. S20 East Shoulder 3/4 (Low 0.375m Skirt, Recessed Tires, Open Boarding Door)", (-4208, -4188, 70, 85, 3690, 3713), (-4191.5, 77.5, 3694.0), (-4199.5, 77.0, 3701.5), 68.0),
                ("2D. S20 Interior Walkable Aisle & Seats Looking North Through Open Door", (-4204, -4194, 74, 82, 3694, 3709), (-4196.2, 77.8, 3700.5), (-4200.0, 77.5, 3697.5), 76.0),
            ],
        )

        # Sheet 3: S25+S27 Roadside Trailer & Ambush (Zero Emerald Blocks!) + Highway Power Line Spans
        render_sheet(
            "03_s25_trailer_and_power_line.png",
            "10B Sheet 3 — S25+S27 Military Trailer & Ambush (0 Emeralds) + Wired Highway Power Line",
            [
                ("3A. S25+S27 Wide +40m Aerial (West Shoulder Trailer, Ambush, Clear Highway & Power Line)", (-4304, -4242, 70, 92, 3722, 3772), (-4258.0, 104.0, 3768.0), (-4275.0, 75.5, 3745.0), 66.0),
                ("3B. S25+S27 Close-Up 3/4 NE (Low Chassis, A-Frame Drawbar, ZCraft Cargo, Rear Ramp)", (-4288, -4266, 72, 84, 3733, 3757), (-4270.0, 78.8, 3737.0), (-4279.0, 76.8, 3745.0), 70.0),
                ("3C. S25+S27 Rear Unloading Ramp & Spilled Cargo Looking NW", (-4288, -4266, 72, 84, 3735, 3757), (-4271.5, 78.5, 3754.5), (-4279.0, 76.8, 3746.0), 70.0),
                ("3D. Wired Highway Power Line Looking North Along East Shoulder (Sagging bunker_cable)", (-4375, -4335, 70, 94, 3930, 4050), (-4358.0, 81.5, 4025.0), (-4348.0, 81.5, 3970.0), 66.0),
            ],
        )

        # Sheet 4: North Yard South Gate Road Link & M2 Tactical Zigzag Overlook Trench
        render_sheet(
            "04_south_gate_road_and_m2_trench.png",
            "10B Sheet 4 — North Yard South Gate Road Link (Z>=3173) & M2 Open Ridge Overlook Trench",
            [
                ("4A. Wide +40m Aerial: South Gate Road Link & M2 Overlook Ridge (Clear Vista South)", (-4324, -4226, 74, 108, 3168, 3268), (-4285.0, 128.0, 3248.0), (-4274.0, 83.0, 3196.0), 66.0),
                ("4B. North Yard South Gate Road Looking South From Z=3173 (Axis Oaks Cleared Cleanly)", (-4322, -4276, 74, 102, 3170, 3255), (-4306.5, 89.2, 3173.5), (-4296.0, 82.0, 3222.0), 70.0),
                ("4C. M2 Trench & Roofed Dugout Nook 3/4 SE (Timber Revetment, Sloped Parapet, Barbed Wire)", (-4274, -4236, 79, 98, 3177, 3199), (-4240.0, 92.0, 3196.5), (-4256.0, 85.0, 3185.5), 68.0),
                ("4D. M2 Eye-Level Inside Firing Trench & Dugout Looking West", (-4270, -4238, 80, 94, 3180, 3194), (-4246.5, 85.7, 3186.8), (-4262.0, 85.2, 3184.8), 76.0),
            ],
        )

        # Sheet 5: M3 Soviet KTP Drainage Substation (North Shoulder + Wired Poles!)
        render_sheet(
            "05_m3_drainage_substation.png",
            "10B Sheet 5 — M3 Soviet KTP Brick Substation (North Shoulder, Unobstructed Gravel Road & Wired Poles)",
            [
                ("5A. M3 Wide +40m Aerial (Substation on North Shoulder, Clear Gravel Road South)", (-3870, -3818, 74, 98, 3586, 3638), (-3836.0, 106.0, 3634.0), (-3841.0, 81.0, 3606.0), 66.0),
                ("5B. M3 Approach From Gravel Road Looking North (Apron, Open Gate, KTP & Wired Poles)", (-3856, -3826, 77, 94, 3594, 3624), (-3841.0, 84.0, 3621.0), (-3841.0, 84.0, 3603.0), 70.0),
                ("5C. M3 3/4 SE View (Brick Kiosk, Rooftop Insulators, Overhead Wire, Broken East Fence)", (-3854, -3826, 77, 94, 3594, 3618), (-3829.5, 87.5, 3614.0), (-3841.5, 83.5, 3602.5), 68.0),
                ("5D. M3 KTP Interior Eye-Level (Switchgear, Ceiling deng_1 Light & bunker_cable)", (-3846, -3837, 79, 87, 3599, 3609), (-3841.5, 82.6, 3607.2), (-3841.5, 82.6, 3601.5), 76.0),
            ],
        )

        # Sheet 6: S39 Camouflaged Recon Overlook Post & M1 West Covert Stalker Hideout
        render_sheet(
            "06_s39_overlook_and_m1_hideout.png",
            "10B Sheet 6 — S39 East Recon Observation Post (0 Emeralds) & M1 West Covert Rock/Log Hideout",
            [
                ("6A. S39 Wide +40m Aerial (Cleared Vista NE, Zero Emeralds, Camo Awning Outpost)", (-3804, -3752, 76, 98, 3440, 3482), (-3792.0, 102.0, 3476.0), (-3776.0, 84.0, 3461.0), 66.0),
                ("6B. S39 Close-Up 3/4 SE (Stone/Sandbag Crest, Camo Tarpaulin Lean-To, Radio & Spotting Gear)", (-3788, -3768, 80, 92, 3454, 3471), (-3770.5, 87.2, 3467.5), (-3777.5, 84.8, 3461.5), 68.0),
                ("6C. M1 Wide +40m Context (Hillside Slope, Intact Spruces, No Cut Pad)", (-4392, -4348, 74, 96, 3596, 3632), (-4354.0, 96.0, 3628.0), (-4370.0, 81.0, 3613.0), 66.0),
                ("6D. M1 Close-Up SE (Glacial Rock Outcrop, Fallen Spruce Trunk, Low Tarp & Stone Firepit)", (-4378, -4361, 77, 89, 3606, 3620), (-4363.2, 83.2, 3618.5), (-4370.0, 81.4, 3612.5), 68.0),
            ],
        )

        # Sheet 7: Power Line Broken Pole Detail & North Segment Span
        render_sheet(
            "07_power_line_details.png",
            "10B Sheet 7 — Auto-Tracked Highway Power Line (Intact Spans & Broken Pole with Snapped Wire)",
            [
                ("7A. South Broken Concrete Pole & Snapped Dangling Wire (East Shoulder, Clear Highway)", (-4370, -4326, 70, 92, 3855, 3920), (-4358.0, 81.5, 3905.0), (-4341.0, 77.5, 3882.0), 68.0),
                ("7B. Highway Curve Span Near S25+S27 Looking NE (East Shoulder Consistency)", (-4290, -4220, 70, 94, 3710, 3785), (-4275.0, 88.0, 3772.0), (-4252.0, 80.5, 3738.0), 68.0),
                ("7C. North Highway Segment Power Line & Broken Pole Looking North (Z=3355..3425)", (-4135, -4085, 70, 94, 3350, 3428), (-4118.0, 84.0, 3418.0), (-4103.0, 79.0, 3378.0), 68.0),
                ("7D. S20 Legacy Ravine Site Restored Cleanly to Natural Grass (Zero Junk Remaining)", (-4190, -4160, 66, 84, 3686, 3716), (-4163.0, 81.0, 3714.0), (-4174.0, 70.0, 3701.0), 66.0),
            ],
        )


def run_all_verifications(preview_dir: Path) -> tuple[bool, dict]:
    from map_verify import print_verify_summary, verify_region
    from scene_assets import PlanOverlay

    pview = WorldView(preview_dir)
    overlay = PlanOverlay(view=pview)
    all_ok = True
    reports: dict[str, dict] = {}
    for label, box in VERIFY_BBOXES.items():
        rep = verify_region(overlay, box, outdoor=True)
        reports[label] = {
            "status": rep["status"],
            "counts": rep["counts"],
            "errors": rep.get("errors", [])[:15],
            "warnings": rep.get("warnings", [])[:10],
        }
        print(f"\n=== VERIFY {label} {box}: status={rep['status']} counts={rep['counts']} ===")
        if rep["status"] != "PASS":
            all_ok = False
            print_verify_summary(rep, limit=15)
    (preview_dir / "verify_reports_all.json").write_text(
        json.dumps(reports, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    return all_ok, reports


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes transactionally to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export standalone dry-run preview world (NEVER touches live world)")
    parser.add_argument("--renders-dir", type=Path, default=None, help="Render wide +40m & close-up GPU verification suite PNGs")
    parser.add_argument("--verify", action="store_true", help="Run map_verify (--outdoor) across ALL site bboxes")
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
                "notes": wb.notes,
                "applied_to_live_world": False,
            }
            print("PREVIEW_WORLD_EXPORTED", json.dumps(summary, ensure_ascii=False, indent=2))

            all_ok = True
            if args.verify:
                all_ok, _ = run_all_verifications(args.preview_dir)
            if args.renders_dir is not None:
                render_verification_suite(args.preview_dir, args.renders_dir)
            if args.verify and not all_ok:
                sys.exit(1)
        finally:
            wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-open-areas-10b-",
        description="Wave 2 10B: Cordon Open Areas, Highway Fleet (S20/S23/S25+S27), Wired Power Line, Micro-POIs (M1/M2/M3/M5/S39) & South Gate Road Link",
        verify_bbox=VERIFY_BBOXES["M3_SUBSTATION"],
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
