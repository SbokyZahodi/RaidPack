"""Cordon Wave 1 — Sidorovich's Trader Bunker & Rookie Village Underground Shelter (S12).

Exact disjoint ownership bounds (strictly enforced by runtime assertions):
  - Box A (Sidorovich Bunker & Hillside Portal):
      X=-4464..-4426, Y=54..78, Z=3794..3816
  - Box B (Rookie Village Underground Shelter & Cellar Entrance):
      X=-4414..-4392, Y=52..74, Z=3770..3806

Hard protected invariants (asserted on every run):
  1. ZERO edits to ANY block of the 7 accepted Rookie Village houses, timber fences,
     or existing surface trees (North Ruin X<=-4410, White House X>=-4394, timber fences
     at Z=3791 & X=-4401 Z=3791..3796, oak trees in Box A & Box B).
  2. Exact preservation of `minecraft:chest @ (-4400, 60, 3786)` (untouched block & NBT,
     100% reachable on foot from the outside surface).
  3. 100% HD STALKER_X256_PACK allowlist, ZERO banned textures (`green_terracotta`,
     `black_concrete` spam, `purple_wool` windows, `orange_concrete` catwalks,
     `sfz_bingxiang` bright-red fridge, `black_terracotta`, `gold_ore`, `emerald_block`,
     vanilla lights/signs/beds/crafting_table).
  4. Single-layer `framed_collapsible_block[grass_block]` hillside blending (<=1 per column).
  5. Continuous `raidpack:bunker_cable` power runs (ZERO 1-2 block stubs) & ZERO silently
     dropped critical props/lights.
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
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT, framed_camo_state  # noqa: E402

# Disjoint ownership boxes
BOX_A = (-4464, -4426, 54, 78, 3794, 3816)
BOX_B = (-4414, -4392, 52, 74, 3770, 3806)
ALLOWED_BOUNDS = (-4464, -4392, 52, 78, 3770, 3816)

VERIFY_BBOX_WEST = (-4464, -4428, 56, 77, 3795, 3815)
VERIFY_BBOX_CELLAR = (-4414, -4392, 54, 74, 3771, 3806)

PRESERVED_CHEST = (-4400, 60, 3786)

SPEC_WEST = {
    "entrances": [(-4450, 70, 3799)],
    "targets": [
        (-4450, 60, 3808),  # Inside Chamber 1 Airlock
        (-4449, 60, 3811),  # Inside Diesel Alcove
        (-4439, 60, 3808),  # Chamber 2 Visitor Side (trade window)
        (-4432, 60, 3808),  # Behind Sidorovich Counter (Wall of Loot)
    ],
}

SPEC_CELLAR = {
    "entrances": [(-4407, 70, 3805)],
    "targets": [
        (-4408, 65, 3789),  # Upper Shelter center
        (-4400, 60, 3785),  # Lower Cellar directly in front of preserved chest (-4400, 60, 3786)
        (-4404, 60, 3775),  # Integrated North Workshop & Stash Room
    ],
}

BANNED_AUTHORED_BLOCKS = frozenset({
    "minecraft:green_terracotta",
    "minecraft:black_concrete",
    "minecraft:black_terracotta",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:gold_ore",
    "minecraft:emerald_block",
    "minecraft:red_bed",
    "minecraft:crafting_table",
    "minecraft:oak_wall_sign",
    "minecraft:oak_sign",
    "minecraft:carved_pumpkin",
    "minecraft:pumpkin",
    "minecraft:nether_brick_slab",
    "minecraft:nether_brick_stairs",
    "minecraft:redstone_block",
    "minecraft:glass",
    "zcraft_decorations:sfz_bingxiang",
})


def _in_box(p: tuple[int, int, int], box: tuple[int, int, int, int, int, int]) -> bool:
    x, y, z = p
    x0, x1, y0, y1, z0, z1 = box
    return x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1


def _is_tree_block(name: str) -> bool:
    return any(tok in name for tok in ("_log", "_leaves", "_wood"))


def _floor_bunker(x: int, y: int, z: int, salt: int = 31) -> str:
    """Coherent weathered Soviet bunker concrete floor (smooth patches, ZERO checkerboard noise)."""
    wave = math.sin(x * 0.24 + salt) + math.cos(z * 0.27 - salt * 0.5)
    if wave > 1.15:
        return "clay"
    if wave < -1.35:
        return "andesite"
    return "smooth_stone"


def _allow_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, *, skip_trees: bool = True):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                if p == PRESERVED_CHEST:
                    continue
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on == "minecraft:chest":
                    continue
                if skip_trees and _is_tree_block(on):
                    continue
                wb.allow_protected.add(p)


def _place_iron_double_door(
    wb: StudioWorkbench,
    p1: tuple[int, int, int],
    p2: tuple[int, int, int],
    facing: str,
    *,
    open_state: str = "true",
    hinges: tuple[str, str] = ("left", "right"),
):
    """Place a realistic 2-block-wide open Soviet steel bunker double door with explicit jamb hinges."""
    for pos, hinge in ((p1, hinges[0]), (p2, hinges[1])):
        x, y, z = pos
        wb.set_block(x, y, z, "iron_door", facing=facing, half="lower", hinge=hinge, open=open_state, powered="false")
        wb.set_block(x, y + 1, z, "iron_door", facing=facing, half="upper", hinge=hinge, open=open_state, powered="false")


def _place_iron_single_door(wb: StudioWorkbench, pos: tuple[int, int, int], facing: str, *, hinge: str = "left", open_state: str = "false"):
    x, y, z = pos
    wb.set_block(x, y, z, "iron_door", facing=facing, half="lower", hinge=hinge, open=open_state, powered="false")
    wb.set_block(x, y + 1, z, "iron_door", facing=facing, half="upper", hinge=hinge, open=open_state, powered="false")


def _check_prop(item, label: str, solver, drops: list[str]):
    if item is None:
        recent = solver.rejected[-3:] if solver and solver.rejected else []
        drops.append(f"{label}: {json.dumps(recent, ensure_ascii=False)}")
    return item


def _assert_direct_prop(wb: StudioWorkbench, pid: str, pos: tuple[int, int, int], facing: str, **kwargs):
    ok = wb.place_prop(pid, pos, facing, **kwargs)
    assert ok, f"CRITICAL DIRECT PROP FAILED TO PLACE: {pid} @ {pos} ({facing})"


def _clear_col_above(wb: StudioWorkbench, x: int, z: int, y_from: int, y_to: int):
    """Clear non-tree surface blocks above terrain."""
    for y in range(y_from, y_to + 1):
        cur = wb.name((x, y, z))
        if _is_tree_block(cur):
            continue
        if cur not in AIR:
            wb.set_block(x, y, z, "air")


# =============================================================================
# BOX A: SIDOROVICH'S TRADER BUNKER & MONUMENTAL HILLSIDE PORTAL
# =============================================================================

def build_sidorovich_bunker(wb: StudioWorkbench):
    # Allow editing inside Box A (strictly protecting oak trees & leaves!)
    _allow_box(wb, -4464, -4426, 54, 77, 3794, 3816, skip_trees=True)

    # 1. Cleanly backfill ALL underground legacy Stalwar voids & black_terracotta inside Box A (Y=54..68)
    #    before carving our clean stairwell and chambers (including Y=54 & Z=3816 deep pockets!).
    for x in range(-4463, -4427):
        for z in range(3797, 3817):
            for y in range(54, 69):
                cur = wb.name((x, y, z))
                if cur in AIR or cur in (
                    "minecraft:black_terracotta", "minecraft:chiseled_quartz_block", "minecraft:quartz_block",
                    "minecraft:redstone_block", "minecraft:bricks", "minecraft:birch_planks", "minecraft:birch_slab",
                    "minecraft:nether_brick_stairs", "minecraft:nether_brick_slab", "minecraft:nether_bricks",
                    "minecraft:iron_door", "minecraft:iron_bars", "minecraft:iron_block", "minecraft:emerald_block",
                    "minecraft:pumpkin", "minecraft:cyan_wool", "minecraft:gray_terracotta", "minecraft:light_gray_wool",
                    "framedblocks:framed_slope", "framedblocks:framed_stairs",
                ):
                    wb.set_block(x, y, z, "stone")

    # Also clean legacy black_terracotta / nether_brick_slab / framed_slope in portal zone Y=69..74
    for x in range(-4462, -4451):
        for z in range(3797, 3804):
            for y in range(69, 75):
                cur = wb.name((x, y, z))
                if _is_tree_block(cur):
                    continue
                if cur in (
                    "minecraft:black_terracotta", "minecraft:chiseled_quartz_block", "minecraft:quartz_block",
                    "minecraft:nether_brick_slab", "framedblocks:framed_slope",
                ):
                    wb.set_block(x, y, z, "dirt" if y <= 72 else "air")

    # -------------------------------------------------------------------------
    # 2. MONUMENTAL SOVIET HILLSIDE CONCRETE PORTAL, WINGWALLS & HILLTOP VENT
    # -------------------------------------------------------------------------
    # Concrete bunker headwall at X=-4455 (Z=3798..3801, Y=69..73) with overhanging
    # canopy extending east to X=-4453 (Y=73) and 1:1 FramedBlocks wingwalls X=-4453..-4452.
    # Grounded concrete apron threshold Y=69 across X=-4456..-4452, Z=3798..3801
    for x in range(-4456, -4451):
        for z in range(3798, 3802):
            wb.set_block(x, 68, z, "stone")
            wb.set_block(x, 69, z, "chiseled_stone_bricks" if z in (3799, 3800) else "magenta_wool")
            _clear_col_above(wb, x, z, 70, 74)

    # Side concrete cheek piers (Z=3798 and Z=3801)
    for z in (3798, 3801):
        # Inner headwall pier X=-4456..-4454
        for x in (-4456, -4455, -4454):
            wb.set_block(x, 70, z, "magenta_wool")
            wb.set_block(x, 71, z, "gray_wool")
            wb.set_block(x, 72, z, "gray_wool")
            wb.set_block(x, 73, z, "stone_bricks")
        # 1:1 FramedBlocks retaining wingwall sloping east (X=-4453..-4452)
        wb.set_block(-4453, 70, z, "magenta_wool")
        wb.set_block(-4453, 71, z, "gray_wool")
        wb.put_collapsible((-4453, 72, z), "stone_bricks", "up", (16, 16, 0, 0))
        wb.put_collapsible((-4452, 70, z), "stone_bricks", "up", (16, 16, 0, 0))

    # Overhanging reinforced concrete canopy roof (Y=73, Z=3798..3801, X=-4456..-4453)
    for z in range(3798, 3802):
        wb.set_block(-4456, 73, z, "stone_bricks")
        wb.set_block(-4455, 73, z, "gray_wool")
        wb.set_block(-4454, 73, z, "stone_bricks")
        # Rain-shedding cantilevered concrete visor lip at X=-4453
        wb.put_collapsible((-4453, 73, z), "stone_bricks", "up", (13, 13, 7, 7))
        # Subtle concrete drip-lip fascia above doorway at X=-4454, Y=74? Keep Y=74 open so hill blends over X=-4456!

    # Smooth SINGLE-LAYER grass_block hillside berm blending smoothly into the concrete headwall
    # Existing hill: X=-4458 is Y=74 (depth ~8), X=-4457 was Y=73..74, headwall parapet is X=-4455 Y=73.
    # For each column in X=-4457..-4456, Z=3798..3801: solid dirt to Y=73, single grass slope at Y=74!
    # Wait: headwall top at X=-4455 is Y=73 (y=74.0 top surface). So X=-4456 at Y=74 slopes W=6 -> E=0,
    # and X=-4457 at Y=74 slopes W=10 -> E=6, meeting X=-4458 (existing Y=74 depth ~8-10)!
    # Let's verify NO lower framed grass block exists in any column we touch!
    for x, d_w, d_e in ((-4457, 10, 5), (-4456, 5, 1)):
        for z in range(3798, 3802):
            # Clean any old collapsible block below Y=74
            for yy in range(70, 74):
                if wb.name((x, yy, z)) == "framedblocks:framed_collapsible_block":
                    wb.set_block(x, yy, z, "dirt")
            wb.set_block(x, 73, z, "stone_bricks" if x == -4456 else "dirt")
            wb.put_collapsible((x, 74, z), "grass_block", "up", (d_w, d_w, d_e, d_e))
            _clear_col_above(wb, x, z, 75, 75)

    # Smooth flanks directly beside the headwall & wingwalls (Z=3797 & Z=3802, strictly preserving oak tree at (-4455, 72..78, 3796)!)
    flank_blend = [
        # (x, z, base_dirt_y, slope_y, (nw, sw, se, ne))
        (-4456, 3797, 72, 73, (16, 16, 12, 16)),
        (-4455, 3797, 72, 73, (16, 12, 6, 8)),
        (-4454, 3797, 71, 72, (16, 16, 4, 4)),
        (-4453, 3797, 70, 71, (10, 12, 0, 0)),
        (-4456, 3802, 72, 73, (16, 14, 10, 14)),
        (-4455, 3802, 72, 73, (14, 10, 4, 10)),
        (-4454, 3802, 71, 72, (16, 14, 4, 10)),
        (-4453, 3802, 70, 71, (12, 10, 0, 2)),
    ]
    for fx, fz, base_y, sl_y, ds in flank_blend:
        for yy in range(69, sl_y + 2):
            if _is_tree_block(wb.name((fx, yy, fz))):
                continue
            if yy <= base_y:
                wb.set_block(fx, yy, fz, "dirt")
            elif yy == sl_y:
                wb.put_collapsible((fx, yy, fz), "grass_block", "up", ds)
            else:
                wb.set_block(fx, yy, fz, "air")

    # Top heavy steel bunker entrance double door at X=-4455, Z=3799..3800, Y=70..71 (flat landing BOTH sides!)
    # For facing="west": right=north (3799 jamb at 3798), left=south (3800 jamb at 3801) so doors fold flush against jambs!
    _place_iron_double_door(wb, (-4455, 70, 3799), (-4455, 70, 3800), facing="west", open_state="true", hinges=("right", "left"))
    # Reinforced steel doorway jambs at X=-4455 (Y=70..72) & riveted lintel at Y=73
    for z in (3798, 3801):
        wb.set_block(-4455, 70, z, "redstone_ore")
        wb.set_block(-4455, 71, z, "redstone_ore")
        wb.set_block(-4455, 72, z, "redstone_ore")
    # Exterior portal light centered cleanly under THREE solid 16/16 ceiling blocks (X=-4456..-4454, Y=73)!
    _assert_direct_prop(wb, "deng_1", (-4455, 72, 3799), "south", role="Наружный фонарь портала", group="Портал Сидоровича", allow_floating=True)

    # Hilltop Soviet Concrete Ventilation Kiosk (2x2 grounded monolith at X=-4459..-4458, Z=3806..3807, Y=71..75)
    # Recessed dark louver faces (dropper per stalker-materials.md) + compact hipped concrete hood, ZERO floating corners/fins!
    for vx in (-4459, -4458):
        for vz in (3806, 3807):
            wb.set_block(vx, 71, vz, "stone")
            wb.set_block(vx, 72, vz, "magenta_wool")
            wb.set_block(vx, 73, vz, "gray_wool")
    # Recessed Soviet louver intake faces pointing outward on all 4 sides at Y=74
    wb.set_block(-4458, 74, 3806, "dropper", facing="east", triggered="false")
    wb.set_block(-4458, 74, 3807, "dropper", facing="south", triggered="false")
    wb.set_block(-4459, 74, 3807, "dropper", facing="west", triggered="false")
    wb.set_block(-4459, 74, 3806, "dropper", facing="north", triggered="false")
    # Compact sloped 2x2 concrete/steel hipped cap at Y=75 (100% supported on solid Y=74, ZERO floating overhangs!)
    # face="up" corner order: (NW, SW, SE, NE) — peak=13 at shared center (-4458.0, 3807.0), edges=6, outer corners=4
    kiosk_cap = {
        (-4459, 3806): (4, 6, 13, 6),
        (-4459, 3807): (6, 4, 6, 13),
        (-4458, 3806): (6, 13, 6, 4),
        (-4458, 3807): (13, 6, 4, 6),
    }
    for (hx, hz), ds in kiosk_cap.items():
        wb.put_collapsible((hx, 75, hz), "cyan_terracotta", "up", ds)

    # Natural worn gravel footpath from portal threshold (X=-4452, Z=3799..3800) east to Rookie Village street (X=-4436)
    for x in range(-4452, -4435):
        t = (x + 4452) / 16.0  # 0.0 at portal -> 1.0 at X=-4436
        cz = 3799.5 + t * 5.2  # Curves gently ESE toward existing village trail at Z~3805
        for z in range(3798, 3809):
            dist = abs(z - cz)
            if dist <= 1.35:
                h = det_hash(x, 69, z, salt=701)
                if dist <= 0.65:
                    mat = "gravel" if h < 0.62 else ("cobblestone" if h < 0.85 else "coarse_dirt")
                else:
                    mat = "coarse_dirt" if h < 0.55 else ("gravel" if h < 0.82 else "mossy_cobblestone")
                wb.set_block(x, 69, z, mat)
                # Ensure path is clear of grass/weeds at Y=70
                if wb.name((x, 70, z)) in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:dandelion", "minecraft:poppy"):
                    wb.set_block(x, 70, z, "air")

    # -------------------------------------------------------------------------
    # 3. Z-SHAPED FULL-HEADROOM LIT STAIRWELL (X=-4463..-4455, Z=3798..3810, Y=60..73)
    #    Every single step has width=2 and >=3.25m vertical headroom!
    # -------------------------------------------------------------------------
    def _line_shaft_cell(x: int, y_floor: int, y_ceil: int, z: int, *, step_dir: str | None = None, step_y: int | None = None):
        """Carve & dress a 1x1 column of the concrete stairwell shaft."""
        wb.set_block(x, y_floor - 1, z, "stone")
        wb.set_block(x, y_floor, z, _floor_bunker(x, y_floor, z, salt=41))
        for yy in range(y_floor + 1, y_ceil):
            wb.set_block(x, yy, z, "air")
        if step_dir is not None and step_y is not None:
            wb.set_block(x, step_y - 1, z, "stone_bricks")
            wb.set_block(x, step_y, z, "stone_brick_stairs", facing=step_dir, half="bottom", shape="straight", waterlogged="false")
        wb.set_block(x, y_ceil, z, "purple_glazed_terracotta")
        if y_ceil + 1 <= 72:
            if wb.name((x, y_ceil + 1, z)) in AIR:
                wb.set_block(x, y_ceil + 1, z, "stone")

    # Flight 1 (West along Z=3799..3800): X=-4456 flat landing (Y=70 feet) -> X=-4457..-4460 (4 steps Y=69..66) -> NW Landing X=-4462..-4461 (Y=66 feet)
    for z in (3799, 3800):
        _line_shaft_cell(-4456, 69, 73, z)
        _line_shaft_cell(-4457, 68, 73, z, step_dir="east", step_y=69)
        _line_shaft_cell(-4458, 67, 73, z, step_dir="east", step_y=68)
        _line_shaft_cell(-4459, 66, 72, z, step_dir="east", step_y=67)
        _line_shaft_cell(-4460, 65, 71, z, step_dir="east", step_y=66)
        _line_shaft_cell(-4461, 65, 70, z)
        _line_shaft_cell(-4462, 65, 70, z)

    # Flight 2 (South along X=-4462..-4461): Z=3801 flat (Y=66 feet) -> Z=3802..3804 (3 steps Y=65..63) -> Mid Gallery & SW Landing Z=3805..3808 (Y=63 feet)
    for x in (-4462, -4461):
        _line_shaft_cell(x, 65, 70, 3801)
        _line_shaft_cell(x, 64, 70, 3802, step_dir="north", step_y=65)
        _line_shaft_cell(x, 63, 69, 3803, step_dir="north", step_y=64)
        _line_shaft_cell(x, 62, 68, 3804, step_dir="north", step_y=63)
        for z in (3805, 3806, 3807, 3808):
            _line_shaft_cell(x, 62, 67, z)

    # Flight 3 (East along Z=3807..3808): X=-4460..-4458 (3 steps Y=62..60) -> Lower Airlock Approach X=-4457..-4456 (Y=60 feet)
    # Note: X=-4458 ceiling Y=64 gives 3.25m clear headroom above Step 10 (Y=60) AND full 16/16 backing for (-4457, 63, 3808) lamp!
    for z in (3807, 3808):
        _line_shaft_cell(-4460, 61, 67, z, step_dir="west", step_y=62)
        _line_shaft_cell(-4459, 60, 66, z, step_dir="west", step_y=61)
        _line_shaft_cell(-4458, 59, 64, z, step_dir="west", step_y=60)
        _line_shaft_cell(-4457, 59, 64, z)
        _line_shaft_cell(-4456, 59, 64, z)

    # Dress concrete stairwell perimeter walls (plinth + quartz/concrete + weathered steel handrail dado band)
    def _dress_shaft_wall(x: int, z: int, y_base: int, y_top: int, *, pilaster: bool = False):
        for yy in range(y_base, y_top + 1):
            cur = wb.name((x, yy, z))
            if cur in AIR or cur.endswith("_stairs") or cur.endswith("_door") or _is_tree_block(cur):
                continue
            rel = yy - y_base
            if pilaster:
                wb.set_block(x, yy, z, "magenta_wool" if rel == 0 else "gray_wool")
            elif rel == 0:
                wb.set_block(x, yy, z, "magenta_wool")
            elif rel == 1:
                wb.set_block(x, yy, z, "cyan_terracotta")  # riveted steel rub-rail / handrail band
            else:
                wb.set_block(x, yy, z, "quartz_block" if rel == 2 else "stone_bricks")

    # Flight 1 N/S walls (Z=3798, Z=3801)
    for x, yb, yt in ((-4456, 70, 72), (-4457, 69, 72), (-4458, 68, 72), (-4459, 67, 71), (-4460, 66, 70), (-4461, 66, 69), (-4462, 66, 69)):
        _dress_shaft_wall(x, 3798, yb, yt, pilaster=(x in (-4456, -4459, -4462)))
        if x >= -4460:
            _dress_shaft_wall(x, 3801, yb, yt, pilaster=(x in (-4456, -4459)))
    # Flight 2 W/E walls (X=-4463, X=-4460)
    for z, yb, yt in ((3799, 66, 69), (3800, 66, 69), (3801, 66, 69), (3802, 65, 69), (3803, 64, 68), (3804, 63, 67), (3805, 63, 66), (3806, 63, 66), (3807, 63, 66), (3808, 63, 66)):
        _dress_shaft_wall(-4463, z, yb, yt, pilaster=(z in (3799, 3802, 3805, 3808)))
        if 3801 <= z <= 3806:
            _dress_shaft_wall(-4460, z, yb, yt, pilaster=(z in (3801, 3804, 3806)))
    # Flight 3 N/S walls (Z=3806, Z=3809)
    for x, yb, yt in ((-4462, 63, 66), (-4461, 63, 66), (-4460, 62, 66), (-4459, 61, 65), (-4458, 60, 64), (-4457, 60, 63), (-4456, 60, 63)):
        _dress_shaft_wall(x, 3809, yb, yt, pilaster=(x in (-4462, -4459, -4456)))
        if x >= -4460:
            _dress_shaft_wall(x, 3806, yb, yt, pilaster=(x in (-4460, -4456)))

    # Stairwell ceiling lights (EVERY 1.41m fixture 100% under 3 solid 16/16 ceiling blocks!)
    _assert_direct_prop(wb, "deng_1", (-4461, 69, 3800), "east", role="Свет верхней площадки", group="Лестница Сидоровича", allow_floating=True)
    _assert_direct_prop(wb, "deng_1", (-4461, 66, 3806), "east", role="Свет среднего марша", group="Лестница Сидоровича", allow_floating=True)
    _assert_direct_prop(wb, "deng_1", (-4461, 66, 3808), "south", role="Свет нижней площадки", group="Лестница Сидоровича", allow_floating=True)
    _assert_direct_prop(wb, "deng_1", (-4457, 63, 3808), "south", role="Свет перед гермодверью", group="Лестница Сидоровича", allow_floating=True)

    # Continuous stairwell bunker_cable runs — EVERY end terminates flush into solid concrete wall/ceiling/riser (ZERO dead ends!)
    # Flight 1: (-4460,71,3799) enters solid ceiling step X=-4461 -> east to (-4456,71,3799) -> riser up (-4456,72,3799) into solid Y=73 canopy slab!
    wb.route_bunker_cable((-4460, 71, 3799), (-4456, 71, 3799), mount="wall_north")
    wb.set_block(-4456, 72, 3799, "raidpack:bunker_cable", axis="y", mount="wall_north")
    wb.features["bunker_cables"] += 1
    # Flight 2 + Flight 3 unified continuous west->south wall conduit:
    #   North end (-4462,67,3799) enters solid north wall Z=3798 -> runs south to (-4462,67,3804) -> steps down at (-4462,66,3804)
    #   -> continues south to (-4462,66,3808) (solid south wall Z=3809) -> steps down at (-4462,65,3808) -> runs east to (-4459,65,3808)
    #   entering solid ceiling drop at X=-4458 (completely overhead, clear of all stairs and open vault portal)!
    wb.route_bunker_cable((-4462, 67, 3799), (-4462, 67, 3804), mount="wall_west")
    wb.set_block(-4462, 66, 3804, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.features["bunker_cables"] += 1
    wb.route_bunker_cable((-4462, 66, 3805), (-4462, 66, 3808), mount="wall_west")
    wb.route_bunker_cable((-4462, 65, 3808), (-4459, 65, 3808), mount="wall_south")
    wb.add_wall_vent((-4463, 65, 3806), "east")

    # -------------------------------------------------------------------------
    # 4. CHAMBER 1 (AIRLOCK & DIESEL ALCOVE) + CHAMBER 2 (SIDOROVICH BARTER ROOM)
    # -------------------------------------------------------------------------
    # Main bunker envelope: walls at X=-4455 (west), X=-4430 (east), Z=3805 (north), Z=3811 (south)
    # Interior: X=-4454..-4431, Z=3806..3810, floor Y=59 (feet Y=60), ceiling Y=64 (4m height!)
    bx0, bx1, bz0, bz1 = -4455, -4430, 3805, 3811
    y_flr, y_ceil = 60, 64

    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            wb.set_block(x, 58, z, "stone")
            wb.set_block(x, 59, z, _floor_bunker(x, 59, z, salt=121))
            wb.set_block(x, y_ceil, z, "stone_bricks" if (x in (bx0, bx1) or z in (bz0, bz1)) else "purple_glazed_terracotta")
            wb.set_block(x, y_ceil + 1, z, "stone")
            on_x = x in (bx0, bx1)
            on_z = z in (bz0, bz1)
            if on_x or on_z:
                pil = (on_x and on_z) or (on_z and x in (-4451, -4447, -4443, -4439, -4436, -4434))
                # Distinct warm lived-in plaster in Chamber 2 (X>=-4442) vs Soviet bunker green in Chamber 1!
                dado_mat = "yellow_terracotta" if x >= -4442 else "green_wool"
                for y in range(y_flr, y_ceil):
                    rel = y - y_flr
                    if pil:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, y, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, y, z, dado_mat)
                    else:
                        wb.set_block(x, y, z, "white_concrete" if rel == 2 else "quartz_block")
            else:
                for y in range(y_flr, y_ceil):
                    wb.set_block(x, y, z, "air")

    # Recessed Partitioned Diesel/Generator Alcove on south flank of Chamber 1:
    # Interior X=-4452..-4445, Z=3811..3812 (walls X=-4453, X=-4444, Z=3813), floor Y=59, ceiling Y=64
    for x in range(-4453, -4443):
        for z in range(3811, 3814):
            wb.set_block(x, 58, z, "stone")
            wb.set_block(x, 59, z, "clay" if (x + z) % 3 != 0 else "andesite")
            wb.set_block(x, y_ceil, z, "stone_bricks" if (x in (-4453, -4444) or z == 3813) else "purple_glazed_terracotta")
            wb.set_block(x, y_ceil + 1, z, "stone")
            if x in (-4453, -4444) or z == 3813:
                for y in range(y_flr, y_ceil):
                    rel = y - y_flr
                    wb.set_block(x, y, z, "magenta_wool" if rel == 0 else ("cyan_terracotta" if rel == 1 else "stone_bricks"))
            else:
                for y in range(y_flr, y_ceil):
                    wb.set_block(x, y, z, "air")

    # Diesel Alcove steel/concrete safety screen at Z=3811 (open 4-block bay X=-4450..-4447; screened flanks X=-4452..-4451 & X=-4445)
    for x in range(-4452, -4444):
        wb.set_block(x, 63, 3811, "gray_wool")
    for x in (-4452, -4445):
        wb.set_block(x, 60, 3811, "magenta_wool")
        wb.set_block(x, 61, 3811, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
        wb.set_block(x, 62, 3811, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")

    # Lower Steel Airlock Vault Door Portal at X=-4455, Z=3807..3808 (Y=60..62 clear, Y=63 riveted steel lintel)
    for z in (3807, 3808):
        wb.set_block(-4455, 59, z, "emerald_ore")
        wb.set_block(-4455, 60, z, "air")
        wb.set_block(-4455, 61, z, "air")
        wb.set_block(-4455, 62, z, "air")
        wb.set_block(-4455, 63, z, "redstone_ore")
        wb.set_block(-4455, 64, z, "stone_bricks")
    for z in (3806, 3809):
        for y in range(60, 64):
            wb.set_block(-4455, y, z, "redstone_ore")
    _place_iron_double_door(wb, (-4455, 60, 3807), (-4455, 60, 3808), facing="east", open_state="true")

    # Bulkhead Partition & Double Security Door between Chamber 1 & Chamber 2 at X=-4443
    for z in range(3806, 3811):
        for y in range(60, 64):
            wb.set_block(-4443, y, z, "magenta_wool" if y == 60 else ("cyan_terracotta" if y == 61 else "gray_wool"))
    # 2-block-wide portal Z=3807..3808
    for z in (3807, 3808):
        wb.set_block(-4443, 59, z, "emerald_ore")
        for y in (60, 61, 62):
            wb.set_block(-4443, y, z, "air")
        wb.set_block(-4443, 63, z, "redstone_ore")
    for z in (3806, 3809):
        for y in range(60, 64):
            wb.set_block(-4443, y, z, "redstone_ore")
    # Observation grille slit looking into Sidorovich's room at Z=3809
    wb.set_block(-4443, 61, 3809, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    _place_iron_double_door(wb, (-4443, 60, 3807), (-4443, 60, 3808), facing="east", open_state="true")

    # Monolithic FramedBlocks vaulted cross-beams at Y=63 (0/16 haunch step!)
    for bx in (-4451, -4447, -4439, -4434):
        wb.build_monolithic_beam(axis="z", span_min=3806, span_max=3810, cross_coord=bx, y_beam=63, material="stone_bricks", depth=6)

    # -------------------------------------------------------------------------
    # 5. FULL WALL-TO-WALL BARRED COUNTER AT X=-4436 (Z=3806..3810)
    #    Solid brick lower counter + rusted steel grille across ENTIRE width +
    #    central pass-through trade window (Z=3807..3808) + narrow latched service gate (Z=3810)
    # -------------------------------------------------------------------------
    for z in range(3806, 3811):
        wb.set_block(-4436, 63, z, "stone_bricks")
    # Z=3806 (north counter pillar — solid concrete cap at Y=62 anchors both Chamber 2 wall cables cleanly!)
    wb.set_block(-4436, 60, 3806, "bricks")
    wb.set_block(-4436, 61, 3806, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.set_block(-4436, 62, 3806, "gray_wool")
    # Z=3807..3808 (central pass-through trade window: brick counter Y=60, open Y=61, overhead grille Y=62)
    for z in (3807, 3808):
        wb.set_block(-4436, 60, z, "bricks")
        wb.set_block(-4436, 61, z, "air")
        wb.set_block(-4436, 62, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    # Z=3809 (counter + full security grille separating trade window from service gate)
    wb.set_block(-4436, 60, 3809, "bricks")
    wb.set_block(-4436, 61, 3809, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.set_block(-4436, 62, 3809, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    # Z=3810 (narrow 1-block latched steel service gate with wall release buttons!)
    wb.set_block(-4436, 59, 3810, "chiseled_stone_bricks")
    _place_iron_single_door(wb, (-4436, 60, 3810), facing="west", hinge="left", open_state="false")
    wb.set_block(-4436, 62, 3810, "redstone_ore")
    wb.set_block(-4437, 61, 3810, "stone_button", face="wall", facing="north", powered="false")
    wb.set_block(-4435, 61, 3810, "stone_button", face="wall", facing="north", powered="false")

    # Unified brick barter counter shelf flush directly behind trade window & Sidorovich's desk (X=-4435, Z=3807..3808)
    for z in (3807, 3808):
        wb.set_block(-4435, 60, z, "bricks")

    # Continuous raidpack:bunker_cable power buses, wall vents & Soviet panels (100% wall-to-wall, ZERO dead ends!)
    wb.route_bunker_cable((-4452, 62, 3812), (-4445, 62, 3812), mount="wall_south")   # Diesel alcove bus (8m)
    wb.route_bunker_cable((-4454, 62, 3806), (-4444, 62, 3806), mount="wall_north")   # Chamber 1 bus (11m)
    wb.route_bunker_cable((-4442, 62, 3806), (-4437, 62, 3806), mount="wall_north")   # Chamber 2 visitor bus (6m)
    wb.route_bunker_cable((-4435, 62, 3806), (-4431, 62, 3806), mount="wall_north")   # Chamber 2 trader bus (5m)

    # Ceiling lighting deng_1 (ALL under 3 consecutive solid 16/16 Y=64 ceiling blocks!)
    for lx, lz, fac, role in [
        (-4453, 3808, "east", "Свет шлюза запад"),
        (-4449, 3808, "east", "Свет шлюза центр"),
        (-4445, 3808, "east", "Свет перед переборкой"),
        (-4449, 3812, "south", "Свет дизельной ниши"),
        (-4441, 3808, "east", "Свет зала посетителей"),
        (-4437, 3808, "east", "Свет над торговым окном"),
        (-4432, 3808, "east", "Свет склада Сидоровича"),
    ]:
        _assert_direct_prop(wb, "deng_1", (lx, 63, lz), fac, role=role, group="Освещение Сидоровича", allow_floating=True)

    # Recessed wall vents & Soviet wall control panels
    wb.add_wall_vent((-4449, 62, 3805), "south")
    wb.add_wall_vent((-4440, 62, 3811), "north")
    wb.add_wall_panel_bay((-4430, 62, 3807), "west", "radio")
    wb.add_wall_panel_bay((-4430, 62, 3809), "west", "gauges")
    wb.add_wall_panel_bay((-4444, 61, 3812), "west", "electric")

    # -------------------------------------------------------------------------
    # 6. DECLARATIVE FURNISHING VIA LayoutSolver (ZERO SILENT DROPS ASSERTED!)
    # -------------------------------------------------------------------------
    drops: list[str] = []
    with wb.create_solver() as solver:
        # Reserve walkable routes & doorways (full >=2.3m clear aisle while allowing flush wall benches)
        solver.reserve_box(-4455.0, 60.0, 3807.35, -4442.0, 63.0, 3809.65, label="ch1_main_corridor")
        solver.reserve_box(-4450.0, 60.0, 3810.0, -4448.0, 63.0, 3811.8, label="diesel_alcove_entry")
        solver.reserve_box(-4442.0, 60.0, 3807.35, -4436.0, 63.0, 3809.65, label="ch2_visitor_approach")
        solver.reserve_box(-4438, 60, 3810, -4435, 63, 3811, label="service_gate_landing")
        solver.reserve_corridor(-4435, -4432, 60, 3810, 3810, label="behind_counter_south_aisle")
        solver.reserve_corridor(-4432, -4432, 60, 3806, 3810, label="behind_counter_east_aisle")

        # Exterior delivery staging beside portal (south of south wingwall, clear of footpath)
        _check_prop(solver.try_place_exact("sfz_cangkuxiangzi", (-4450, 70, 3803), desired_front="north", role="Доставленный ящик", group="Портал Сидоровича"), "portal_crate", solver, drops)
        _check_prop(solver.try_place_exact("sfz_youtong", (-4452, 70, 3803), desired_front="east", role="Бочка топлива у входа", group="Портал Сидоровича"), "portal_drum_1", solver, drops)
        _check_prop(solver.try_place_exact("sfz_youtong", (-4452, 70, 3804), desired_front="north", role="Вторая бочка у входа", group="Портал Сидоровича"), "portal_drum_2", solver, drops)
        solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_laji_4"], (-4448, 70, 3804), radius=1, seed=501, group="Портал Сидоровича")

        # Chamber 1 — Partitioned Diesel Alcove (X=-4452..-4445, Z=3811..3812)
        _check_prop(solver.place_against_wall("sfz_fadianji", "south", 3813, [-4451, -4450], 60, role="Дизель-генератор", group="Дизельная Сидоровича"), "diesel_generator", solver, drops)
        _check_prop(solver.place_against_wall("dian_xiang_6", "south", 3813, [-4447], 60, role="Силовой электрощит", group="Дизельная Сидоровича"), "diesel_breaker_panel", solver, drops)
        _check_prop(solver.try_place_exact("sfz_gongjuxiang", (-4449, 60, 3812), desired_front="north", role="Ящик механика", group="Дизельная Сидоровича", require_front_clear=False), "diesel_toolbox", solver, drops)
        _check_prop(solver.try_place_exact("sfz_youtong", (-4452, 60, 3812), desired_front="north", role="Бочка дизеля", group="Дизельная Сидоровича", require_front_clear=False), "diesel_drum", solver, drops)

        # Chamber 1 — Airlock Staging Bench & Cargo Crates (North Wall Z=3805 -> Z=3806)
        _check_prop(solver.place_against_wall("sfz_publicseats", "north", 3805, [-4452], 60, role="Скамья шлюза", group="Шлюз Сидоровича"), "airlock_bench", solver, drops)
        _check_prop(solver.place_against_wall("sfz_cangkuxiangzi", "north", 3805, [-4449], 60, role="Грузовой ящик", group="Шлюз Сидоровича"), "airlock_crate", solver, drops)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "north", 3805, [-4446], 60, role="Стеллаж тамбура", group="Шлюз Сидоровича"), "airlock_shelf", solver, drops)
        _check_prop(solver.try_place_exact("sfz_zhixiang", (-4444, 60, 3806), desired_front="south", role="Коробка снабжения", group="Шлюз Сидоровича", require_front_clear=False), "airlock_box", solver, drops)
        _check_prop(solver.try_place_exact("dian_xiang_12", (-4454, 61, 3806), desired_front="south", role="Настенный щиток шлюза", group="Шлюз Сидоровича", require_front_clear=False), "airlock_wall_breaker", solver, drops)
        solver.place_floor_clutter_cluster(["sfz_peijianxiang", "sfz_laji_5", "sfz_laji_4"], (-4449, 60, 3811), radius=2, seed=511, group="Шлюз Сидоровича")

        # Chamber 2 — Visitor Side (X=-4442..-4437)
        vis_table = _check_prop(solver.try_place_exact("sfz_zmzhuozi", (-4439, 60, 3806), desired_front="south", role="Стол осмотра хабара", group="Зал посетителей"), "visitor_table", solver, drops)
        if vis_table:
            _check_prop(solver.place_tabletop("sfz_yiliaoxiangzi", vis_table, dx=0, dz=0, desired_front="south", role="Аптечка на столе", group="Зал посетителей"), "visitor_medkit", solver, drops)
            _check_prop(solver.place_tabletop("sfz_dishangguantou_1", vis_table, dx=1, dz=0, desired_front="south", role="Консервы для обмена", group="Зал посетителей"), "visitor_cans", solver, drops)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "north", 3805, [-4442], 60, role="Витрина снаряжения", group="Зал посетителей"), "visitor_shelf", solver, drops)
        _check_prop(solver.try_place_exact("sfz_zhixiang", (-4437, 60, 3806), desired_front="south", role="Тара у прилавка", group="Зал посетителей", require_front_clear=False), "visitor_crate", solver, drops)
        _check_prop(solver.place_against_wall("sfz_publicseats", "south", 3811, [-4441], 60, role="Скамья ожидания", group="Зал посетителей"), "visitor_bench", solver, drops)
        _check_prop(solver.try_place_exact("sfz_lvsebeibao", (-4439, 60, 3810), desired_front="north", role="Рюкзак сталкера", group="Зал посетителей", require_front_clear=False), "visitor_backpack", solver, drops)
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_shuipinglaji", "sfz_laji_4"], (-4440, 60, 3809), radius=2, seed=521, group="Зал посетителей")

        # Chamber 2 — Behind Counter: Sidorovich's Trading Desk (X=-4434), Chair facing WEST (X=-4433), Warm Focal Lamp
        sid_desk = _check_prop(
            solver.try_place_exact("sfz_zmzhuozi", (-4434, 60, 3808), desired_front="east", role="Рабочий стол Сидоровича", group="Лавка Сидоровича"),
            "sidorovich_desk", solver, drops,
        )
        if sid_desk:
            _check_prop(solver.place_tabletop("bi_ji_ben", sid_desk, dx=0, dz=0, desired_front="east", role="Ноутбук торговца", group="Лавка Сидоровича"), "sidorovich_laptop", solver, drops)
            # Radio true_front="east" (raw facing="west") faces Sidorovich directly so he sees the dial, not the back!
            _check_prop(solver.place_tabletop("sfz_laoshishouyinji", sid_desk, dx=0, dz=-1, desired_front="east", role="Радиоприёмник торговца", group="Лавка Сидоровича"), "sidorovich_radio", solver, drops)
            _check_prop(solver.place_tabletop("sfz_wenjian_33", sid_desk, dx=0, dz=1, desired_front="east", role="Бумаги учёта", group="Лавка Сидоровича"), "sidorovich_papers", solver, drops)
        # Warm focal desk lamp tucked neatly on north corner of counter shelf + rations in window
        _check_prop(solver.try_place_exact("sfz_taidengai", (-4435, 61, 3807), desired_front="west", role="Тёплая лампа над окном", group="Лавка Сидоровича", allow_tabletop=True, require_front_clear=False), "sidorovich_lamp", solver, drops)
        _check_prop(solver.try_place_exact("sfz_dishangguantou_1", (-4435, 61, 3808), desired_front="west", role="Консервы на прилавке", group="Лавка Сидоровича", allow_tabletop=True, require_front_clear=False), "counter_cans", solver, drops)
        _check_prop(
            solver.try_place_exact("sfz_dengzi", (-4433, 60, 3808), desired_front="west", role="Кресло Сидоровича", group="Лавка Сидоровича", require_front_clear=False),
            "sidorovich_chair", solver, drops,
        )

        # Dense "Wall of Loot" behind Sidorovich (X=-4431 backed flush against X=-4430, ALL facing WEST!)
        _check_prop(solver.place_against_wall("sfz_baoxiangui", "east", -4430, [3806], 60, role="Сейф Сидоровича", group="Стена хабара"), "loot_wall_safe", solver, drops)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "east", -4430, [3807], 60, role="Стеллаж товаров 1", group="Стена хабара"), "loot_wall_shelf_1", solver, drops)
        _check_prop(solver.place_against_wall("sfz_wenjiangui", "east", -4430, [3808], 60, role="Картотека заказов", group="Стена хабара"), "loot_wall_filing", solver, drops)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "east", -4430, [3809], 60, role="Стеллаж товаров 2", group="Стена хабара"), "loot_wall_shelf_2", solver, drops)
        _check_prop(solver.place_against_wall("tie_gui_1", "east", -4430, [3810], 60, role="Советский шкаф запасов", group="Стена хабара"), "loot_wall_locker", solver, drops)

        # North wall backroom cargo crates (Z=3806, X=-4435..-4433) — authentic Soviet olive/cardboard crates!
        crate_n = _check_prop(solver.try_place_exact("chu_gui_3", (-4435, 60, 3806), desired_front="east", role="Тумба запасов", group="Стена хабара"), "backroom_crate", solver, drops)
        if crate_n:
            _check_prop(solver.place_tabletop("sfz_csdanyaoxiang", crate_n, dx=0, dz=0, desired_front="east", role="Патронный цинк", group="Стена хабара"), "backroom_ammo", solver, drops)
        _check_prop(solver.try_place_exact("sfz_zhixiang", (-4433, 60, 3806), desired_front="south", role="Коробка консервов", group="Стена хабара", require_front_clear=False), "backroom_box", solver, drops)
        solver.place_floor_clutter_cluster(["sfz_wenjian_36", "sfz_laji_4", "sfz_shuipinglaji"], (-4433, 60, 3809), radius=2, seed=531, group="Лавка Сидоровича")
    assert not drops, "BOX A DROPPED CRITICAL PROPS:\n  " + "\n  ".join(drops)


# =============================================================================
# BOX B: ROOKIE VILLAGE UNIFIED TWO-LEVEL UNDERGROUND SHELTER
# =============================================================================

def build_village_underground_shelter(wb: StudioWorkbench):
    # Allow editing ONLY safe underground volumes (Y=52..68) + exact non-house courtyard cellar surface zones!
    _allow_box(wb, -4414, -4392, 52, 68, 3770, 3806, skip_trees=True)
    # Surface Zone 1: West bulkhead & entry apron (X=-4408..-4404, Z=3798..3806, Y=69..74)
    #   Strictly east of North Ruin (X<=-4410, buffer X=-4409 untouched) and west of timber fence (X=-4401)!
    _allow_box(wb, -4408, -4404, 69, 74, 3798, 3806, skip_trees=True)
    # Surface Zone 2: East legacy sarcophagus demolition (X=-4401..-4396, Z=3795..3801, Y=69..73)
    #   EXCEPT timber fence at (X=-4401, Z=3795..3796, Y=69..70)!
    for x in range(-4401, -4395):
        for z in range(3795, 3802):
            if x == -4401 and z <= 3796:
                continue
            for y in range(69, 74):
                p = (x, y, z)
                if not _is_tree_block(wb.name(p)):
                    wb.allow_protected.add(p)

    # -------------------------------------------------------------------------
    # 1. DEMOLISH DUPLICATE EASTERN SARCOPHAGUS & BACKFILL LEGACY VOIDS
    # -------------------------------------------------------------------------
    # 1a. Clear above-ground eastern brick sarcophagus & stray brick pile -> restore clean yard grass
    for x in range(-4401, -4395):
        for z in range(3795, 3802):
            if x == -4401 and z <= 3796:
                continue  # NEVER touch accepted timber fence!
            for y in range(70, 74):
                wb.set_block(x, y, z, "air")
            wb.set_block(x, 69, z, "grass_block")
            wb.set_block(x, 68, z, "dirt")
            wb.set_block(x, 67, z, "dirt")
            wb.set_block(x, 66, z, "dirt")
            wb.set_block(x, 65, z, "stone")

    # 1b. Backfill old eastern subterranean stairwell shaft (X=-4400..-4395, Z=3787..3801, Y=59..68)
    for x in range(-4400, -4395):
        for z in range(3787, 3802):
            for y in range(59, 69):
                wb.set_block(x, y, z, "dirt" if y >= 66 else "stone")

    # 1c. Backfill legacy Stalwar Y=53 hollow void (X=-4410..-4392 INCLUSIVE, Z=3770..3789, Y=53) & Y=58 sub-pit!
    for x in range(-4410, -4391):
        for z in range(3770, 3790):
            if wb.name((x, 53, z)) in AIR:
                wb.set_block(x, 53, z, "stone")
            for y in (58,):
                cur = wb.name((x, y, z))
                if cur != "minecraft:stone":
                    wb.set_block(x, y, z, "stone")

    # 1d. Strip ALL legacy junk (gold_ore, red_bed, emerald_block, crafting_table, oak_wall_sign,
    #     carved_pumpkin, glass, black_terracotta) across Box B underground (Y=59..68),
    #     strictly skipping PRESERVED_CHEST @ (-4400, 60, 3786)!
    for x in range(-4413, -4393):
        for z in range(3772, 3805):
            for y in range(59, 69):
                p = (x, y, z)
                if p == PRESERVED_CHEST:
                    continue
                cur = wb.name(p)
                if cur in (
                    "minecraft:gold_ore", "minecraft:red_bed", "minecraft:emerald_block",
                    "minecraft:crafting_table", "minecraft:oak_wall_sign", "minecraft:carved_pumpkin",
                    "minecraft:glass", "minecraft:black_terracotta", "minecraft:chiseled_quartz_block",
                    "minecraft:oak_planks", "minecraft:quartz_block", "minecraft:cobblestone",
                    "minecraft:cobweb", "minecraft:netherrack", "minecraft:bricks", "minecraft:gray_wool",
                    "minecraft:stone_brick_stairs", "minecraft:oak_slab",
                    "framedblocks:framed_slope", "framedblocks:framed_inner_corner_slope",
                ) or cur in AIR:
                    wb.set_block(x, y, z, "stone" if y <= 65 else "dirt")

    # -------------------------------------------------------------------------
    # 2. SINGLE WIDE RURAL SOVIET CELLAR BULKHEAD (X=-4408..-4405, Z=3798..3804)
    #    Clear 2-block-wide stairs (X=-4407..-4406), >=3m headroom on every tread!
    # -------------------------------------------------------------------------
    # Clear old West sarcophagus above ground (X=-4408..-4405, Z=3798..3805, Y=70..74)
    for x in range(-4408, -4404):
        for z in range(3798, 3807):
            for y in range(70, 74):
                wb.set_block(x, y, z, "air")

    # Worn gravel/cobble entry apron in courtyard (X=-4408..-4405, Z=3805..3806, Y=69)
    for x in range(-4408, -4404):
        for z in (3805, 3806):
            h = det_hash(x, 69, z, salt=812)
            wb.set_block(x, 69, z, "gravel" if h < 0.55 else ("cobblestone" if h < 0.8 else "coarse_dirt"))

    # Bulkhead threshold & flat top vestibule (Z=3804..3803, X=-4407..-4406, floor Y=69, feet Y=70.0)
    for x in (-4407, -4406):
        wb.set_block(x, 68, 3804, "stone")
        wb.set_block(x, 69, 3804, "chiseled_stone_bricks")
        wb.set_block(x, 68, 3803, "stone")
        wb.set_block(x, 69, 3803, "smooth_stone")
        for y in (70, 71, 72):
            wb.set_block(x, y, 3804, "air")
            wb.set_block(x, y, 3803, "air")

    # 2-block-wide descending cellar stairs (X=-4407..-4406, Z=3802..3798, 5 treads Y=69..65)
    # Continuous sloped roof sits 1 block higher over Z=3801..3798 giving 3-4m open headroom & 16/16 backing over Z=3802..3804!
    stair_spec_b = [
        # (z, tread_y, clear_top_y, roof_y)
        (3802, 69, 72, 73),
        (3801, 68, 72, 73),
        (3800, 67, 71, 72),
        (3799, 66, 70, 71),
        (3798, 65, 68, 69),
    ]
    for sz, ty, cy_top, ry in stair_spec_b:
        for x in (-4407, -4406):
            wb.set_block(x, ty - 1, sz, "stone_bricks")
            wb.set_block(x, ty, sz, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
            for yy in range(ty + 1, cy_top + 1):
                wb.set_block(x, yy, sz, "air")
            if ry == 69:
                wb.set_block(x, 69, sz, "stone_bricks")  # Seals south face of Z=3797 grass_block with concrete header!

    # Side concrete/brick cheek walls of bulkhead (X=-4408 and X=-4405, Z=3798..3804)
    # Clean rural Soviet brick & concrete piers matching the 0/16 continuous roof slope!
    wall_top_by_z = {3804: 72, 3803: 72, 3802: 72, 3801: 72, 3800: 71, 3799: 70, 3798: 69}
    for x in (-4408, -4405):
        for sz, wtop in wall_top_by_z.items():
            for yy in range(64, wtop + 1):
                if yy <= 69:
                    wb.set_block(x, yy, sz, "magenta_wool" if yy == 65 else ("stone_bricks" if yy <= 68 else "bricks"))
                elif yy == 70:
                    wb.set_block(x, yy, sz, "bricks" if (x + sz) % 2 == 0 else "cracked_stone_bricks")
                elif yy == 71:
                    wb.set_block(x, yy, sz, "bricks" if sz >= 3801 else "stone_bricks")
                else:
                    wb.set_block(x, yy, sz, "gray_wool" if sz == 3804 else "stone_bricks")

    # Sleek overhanging rural Soviet concrete-and-slate sloped bulkhead roof (red_wool slate matching village houses!)
    # - Z=3805 Y=73: crisp thin FramedBlocks eave visor overhanging the doorway (0/16 seam at Z=3804, slopes 16->8)!
    # - Z=3804..3802 Y=73: THREE consecutive SOLID 16/16 stone_bricks ceiling blocks (100% backing for entry deng_1!)
    # - Z=3804..3802 Y=74: low 5/16 corrugated slate ridge cap smoothly joining Z=3801..3798 1:1 slate slope down to yard grass!
    for x in range(-4408, -4404):
        wb.put_collapsible((x, 73, 3805), "red_wool", "up", (16, 8, 8, 16))
        wb.set_block(x, 73, 3804, "stone_bricks")
        wb.set_block(x, 73, 3803, "stone_bricks")
        wb.set_block(x, 73, 3802, "stone_bricks")
        wb.put_collapsible((x, 74, 3804), "red_wool", "up", (5, 0, 0, 5))
        wb.put_collapsible((x, 74, 3803), "red_wool", "up", (5, 5, 5, 5))
        wb.put_collapsible((x, 74, 3802), "red_wool", "up", (0, 5, 5, 0))
        wb.put_collapsible((x, 73, 3801), "red_wool", "up", (0, 16, 16, 0))
        wb.put_collapsible((x, 72, 3800), "red_wool", "up", (0, 16, 16, 0))
        wb.put_collapsible((x, 71, 3799), "red_wool", "up", (0, 16, 16, 0))
        wb.put_collapsible((x, 70, 3798), "red_wool", "up", (0, 16, 16, 0))

    # Double open heavy steel cellar bulkhead door at Z=3804 (X=-4407..-4406, Y=70..71) — flat landing BOTH sides!
    _place_iron_double_door(wb, (-4407, 70, 3804), (-4406, 70, 3804), facing="north", open_state="true", hinges=("left", "right"))
    # Sheltered entry light 100% under 3 consecutive SOLID 16/16 ceiling blocks (Z=3802..3804, Y=73)!
    _assert_direct_prop(wb, "deng_1", (-4407, 72, 3803), "east", role="Фонарь входа в погреб", group="Вход в убежище", allow_floating=True)

    # Subterranean 2-block-wide entry vestibule corridor (X=-4407..-4406, Z=3797..3793, floor Y=64, feet Y=65, ceiling Y=68)
    for z in range(3793, 3798):
        for x in (-4408, -4407, -4406, -4405):
            wb.set_block(x, 63, z, "stone")
            wb.set_block(x, 64, z, _floor_bunker(x, 64, z, salt=145))
            wb.set_block(x, 68, z, "stone_bricks" if x in (-4408, -4405) else "purple_glazed_terracotta")
            if x in (-4408, -4405):
                for yy in (65, 66, 67):
                    wb.set_block(x, yy, z, "magenta_wool" if yy == 65 else ("yellow_terracotta" if yy == 66 else "white_concrete"))
            else:
                for yy in (65, 66, 67):
                    wb.set_block(x, yy, z, "air")
    # Reinforced entry archway at Z=3793 into Upper Shelter
    for x in (-4408, -4405):
        for yy in (65, 66, 67):
            wb.set_block(x, yy, 3793, "gray_wool")
    for x in (-4407, -4406):
        wb.set_block(x, 64, 3793, "chiseled_stone_bricks")
    # Lamp aligned along Z (facing="east") so 1.41m fixture sits 100% under solid Z=3794..3796 ceiling with ZERO wall touch!
    _assert_direct_prop(wb, "deng_1", (-4406, 67, 3795), "east", role="Свет тамбура погреба", group="Убежище деревни", allow_floating=True)
    # Note: omit disconnected vestibule corridor cable stub per framed-architecture §3 (both ends open into stair/room)!

    # -------------------------------------------------------------------------
    # 3. UPPER SHELTER ROOM (Y=65 feet, interior X=-4411..-4405, Z=3786..3792)
    #    Walls: X=-4412, X=-4404, Z=3785, Z=3793. Ceiling Y=68 (solid, ZERO gold_ore!)
    # -------------------------------------------------------------------------
    ux0, ux1, uz0, uz1 = -4412, -4404, 3785, 3793
    for x in range(ux0, ux1 + 1):
        for z in range(uz0, uz1 + 1):
            wb.set_block(x, 63, z, "stone")
            wb.set_block(x, 64, z, _floor_bunker(x, 64, z, salt=155))
            wb.set_block(x, 68, z, "stone_bricks" if (x in (ux0, ux1) or z in (uz0, uz1)) else "purple_glazed_terracotta")
            on_x = x in (ux0, ux1)
            on_z = z in (uz0, uz1)
            if on_x or on_z:
                # Keep south entry archway open at X=-4407..-4406, Z=3793
                if z == uz1 and x in (-4407, -4406):
                    continue
                pil = (on_x and on_z) or (on_z and x == -4408) or (on_x and z == 3789)
                for y in (65, 66, 67):
                    rel = y - 65
                    if pil:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, y, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, y, z, "yellow_terracotta")
                    else:
                        wb.set_block(x, y, z, "white_concrete")
            else:
                for y in (65, 66, 67):
                    wb.set_block(x, y, z, "air")

    # Monolithic FramedBlocks ceiling beam across Upper Shelter at X=-4408, Y=67 (depth=5 -> 2.69m clear headroom!)
    wb.build_monolithic_beam(axis="z", span_min=3786, span_max=3792, cross_coord=-4408, y_beam=67, material="stone_bricks", depth=5)
    # 2x ceiling lights under solid Y=68 + continuous bunker_cable on north wall!
    _assert_direct_prop(wb, "deng_1", (-4410, 67, 3789), "south", role="Свет зоны коек", group="Убежище деревни", allow_floating=True)
    _assert_direct_prop(wb, "deng_1", (-4406, 67, 3789), "south", role="Свет медуголка", group="Убежище деревни", allow_floating=True)
    wb.route_bunker_cable((-4411, 67, 3786), (-4405, 67, 3786), mount="wall_north")
    wb.add_wall_vent((-4412, 67, 3788), "east")
    wb.add_wall_panel_bay((-4409, 66, 3793), "north", "electric")

    # -------------------------------------------------------------------------
    # 4. INTERNAL WIDE STAIRCASE (width=2, headroom>=3m) CONNECTING UPPER SHELTER (Y=65)
    #    DOWN TO LOWER CELLAR (Y=60)!
    #    Portal in Upper East Wall: X=-4404, Z=3791..3792 (leaving Z=3786..3790 unbroken for medical wall!)
    #    5 descending steps east: X=-4403..-4399 (Y=64..60) -> Lower Landing X=-4398..-4397, Z=3791..3792 (Y=60)
    #    -> 2-block-wide Lower Corridor X=-4398..-4397, Z=3787..3790 -> Lower Cellar Z=3786!
    # -------------------------------------------------------------------------
    # Portal through Upper Shelter East Wall at X=-4404, Z=3791..3792
    for z in (3791, 3792):
        wb.set_block(-4404, 64, z, "chiseled_stone_bricks")
        for yy in (65, 66, 67):
            wb.set_block(-4404, yy, z, "air")
        wb.set_block(-4404, 68, z, "stone_bricks")
    for z in (3790, 3793):
        for yy in (65, 66, 67):
            wb.set_block(-4404, yy, z, "gray_wool")

    # 5 wide descending treads going EAST along Z=3791..3792
    int_stairs = [
        # (x, tread_y, ceil_y)
        (-4403, 64, 68),
        (-4402, 63, 68),
        (-4401, 62, 67),
        (-4400, 61, 66),
        (-4399, 60, 65),
    ]
    for sx, ty, cy in int_stairs:
        for z in (3790, 3791, 3792, 3793):
            if z in (3791, 3792):
                wb.set_block(sx, ty - 1, z, "stone_bricks")
                wb.set_block(sx, ty, z, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
                for yy in range(ty + 1, cy):
                    wb.set_block(sx, yy, z, "air")
                wb.set_block(sx, cy, z, "stone_bricks")
            else:
                for yy in range(ty, cy + 1):
                    wb.set_block(sx, yy, z, "magenta_wool" if yy == ty else ("cyan_terracotta" if yy == ty + 1 else "stone_bricks"))

    # Lower Landing (X=-4398..-4397, Z=3791..3792) + Lower Corridor (X=-4398..-4397, Z=3787..3790)
    # Floor Y=59 (feet Y=60), clear Y=60..63 (4m high!), ceiling Y=64
    for z in range(3787, 3794):
        for x in range(-4399, -4395):
            on_wall = (x in (-4399, -4396)) or (z == 3793)
            if x == -4399 and z in (3791, 3792):
                continue  # Don't overwrite bottom stair tread!
            wb.set_block(x, 58, z, "stone")
            wb.set_block(x, 59, z, _floor_bunker(x, 59, z, salt=161))
            wb.set_block(x, 64, z, "stone_bricks" if on_wall else "purple_glazed_terracotta")
            if on_wall:
                for yy in range(60, 64):
                    rel = yy - 60
                    wb.set_block(x, yy, z, "magenta_wool" if rel == 0 else ("green_wool" if rel == 1 else "quartz_block"))
            else:
                for yy in range(60, 64):
                    wb.set_block(x, yy, z, "air")
    _assert_direct_prop(wb, "deng_1", (-4398, 63, 3791), "east", role="Свет нижней площадки", group="Внутренняя лестница", allow_floating=True)
    # Continuous ceiling tray from solid south landing wall (Z=3793) straight into Lower Cellar monolithic beam (Z=3783)!
    # Placed after Lower Cellar shell is built below so every ceiling block Y=64 is 100% solid.

    # -------------------------------------------------------------------------
    # 5. LOWER CELLAR (Y=59 floor / Y=60 feet, ceiling Y=64! Interior X=-4402..-4395, Z=3780..3786)
    #    STRICTLY PRESERVES `minecraft:chest @ (-4400, 60, 3786)`!
    # -------------------------------------------------------------------------
    lx0, lx1, lz0, lz1 = -4403, -4394, 3779, 3787
    for x in range(lx0, lx1 + 1):
        for z in range(lz0, lz1 + 1):
            wb.set_block(x, 58, z, "stone")
            wb.set_block(x, 59, z, _floor_bunker(x, 59, z, salt=166))
            wb.set_block(x, 64, z, "stone_bricks" if (x in (lx0, lx1) or z in (lz0, lz1)) else "purple_glazed_terracotta")
            on_x = x in (lx0, lx1)
            on_z = z in (lz0, lz1)
            if on_x or on_z:
                # Keep south corridor entrance open at X=-4398..-4397, Z=3787
                if z == lz1 and x in (-4398, -4397):
                    continue
                pil = (on_x and on_z) or (on_x and z == 3783) or (on_z and x in (-4399, -4396))
                for yy in range(60, 64):
                    rel = yy - 60
                    if pil:
                        wb.set_block(x, yy, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, yy, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, yy, z, "green_wool")
                    else:
                        wb.set_block(x, yy, z, "quartz_block" if rel == 2 else "stone_bricks")
            else:
                for yy in range(60, 64):
                    if (x, yy, z) == PRESERVED_CHEST:
                        continue  # HARD INVARIANT: NEVER TOUCH CHEST!
                    wb.set_block(x, yy, z, "air")

    # Monolithic FramedBlocks vault cross-beam in Lower Cellar at Z=3783, Y=63 (depth=6)
    wb.build_monolithic_beam(axis="x", span_min=-4402, span_max=-4395, cross_coord=3783, y_beam=63, material="stone_bricks", depth=6)
    _assert_direct_prop(wb, "deng_1", (-4399, 63, 3781), "east", role="Свет нижнего схрона север", group="Нижний схрон", allow_floating=True)
    _assert_direct_prop(wb, "deng_1", (-4398, 63, 3785), "east", role="Свет нижнего схрона у сундука", group="Нижний схрон", allow_floating=True)
    wb.route_bunker_cable((-4395, 62, 3786), (-4395, 62, 3780), mount="wall_east")
    # Continuous overhead cable tray connecting lower stair landing (solid Z=3793 wall) to Lower Cellar cross-beam (solid Z=3783)!
    wb.route_bunker_cable((-4397, 63, 3792), (-4397, 63, 3784), mount="ceiling")

    # -------------------------------------------------------------------------
    # 6. INTEGRATED NORTH NOVICE WORKSHOP & STASH ROOM (X=-4408..-4395, Z=3773..3778, Y=59..64)
    #    Connected via 2-block-wide framed archway at X=-4398..-4397, Z=3779!
    # -------------------------------------------------------------------------
    nx0, nx1, nz0, nz1 = -4409, -4394, 3772, 3779
    for x in range(nx0, nx1 + 1):
        for z in range(nz0, nz1 + 1):
            wb.set_block(x, 58, z, "stone")
            wb.set_block(x, 59, z, _floor_bunker(x, 59, z, salt=179))
            wb.set_block(x, 64, z, "stone_bricks" if (x in (nx0, nx1) or z in (nz0, nz1)) else "purple_glazed_terracotta")
            on_x = x in (nx0, nx1)
            on_z = z in (nz0, nz1)
            if on_x or on_z:
                pil = (on_x and on_z) or (on_z and x in (-4405, -4401, -4397))
                for yy in range(60, 64):
                    rel = yy - 60
                    if pil:
                        wb.set_block(x, yy, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, yy, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, yy, z, "green_wool")
                    else:
                        wb.set_block(x, yy, z, "white_concrete" if rel == 2 else "quartz_block")
            else:
                for yy in range(60, 64):
                    wb.set_block(x, yy, z, "air")

    # Wide 2-block framed archway connecting Lower Cellar (Z=3780) -> North Stash Room (Z=3778) at X=-4398..-4397, Z=3779
    for x in (-4398, -4397):
        wb.set_block(x, 59, 3779, "chiseled_stone_bricks")
        for yy in (60, 61, 62):
            wb.set_block(x, yy, 3779, "air")
        wb.set_block(x, 63, 3779, "redstone_ore")
    for x in (-4399, -4396):
        for yy in range(60, 64):
            wb.set_block(x, yy, 3779, "redstone_ore")

    # Monolithic FramedBlocks cross-beams across North Stash Room at X=-4405, -4401, -4397 (Y=63, depth=6)
    for bx in (-4405, -4401, -4397):
        wb.build_monolithic_beam(axis="z", span_min=3773, span_max=3778, cross_coord=bx, y_beam=63, material="stone_bricks", depth=6)
    for lx, role in ((-4407, "Свет западного отсека схрона"), (-4403, "Свет верстака схрона"), (-4399, "Свет восточного отсека схрона")):
        _assert_direct_prop(wb, "deng_1", (lx, 63, 3775), "east", role=role, group="Северный схрон", allow_floating=True)
    wb.route_bunker_cable((-4408, 62, 3773), (-4395, 62, 3773), mount="wall_north")
    wb.add_wall_vent((-4403, 62, 3772), "south")

    # -------------------------------------------------------------------------
    # 7. DECLARATIVE FURNISHING VIA LayoutSolver (ZERO SILENT DROPS ASSERTED!)
    # -------------------------------------------------------------------------
    drops_b: list[str] = []
    with wb.create_solver() as solver:
        # Reserve ALL main walkways, staircases & preserved chest front!
        solver.reserve_box(-4407.0, 65.0, 3789.0, -4405.2, 68.0, 3798.0, label="upper_entry_corridor")
        solver.reserve_corridor(-4406, -4404, 65, 3791, 3792, label="upper_to_internal_stairs")
        solver.reserve_corridor(-4398, -4397, 60, 3779, 3792, label="lower_main_axis")
        solver.reserve_box(-4401, 60, 3785, -4399, 63, 3787, label="preserve_original_chest")
        solver.reserve_corridor(-4400, -4397, 60, 3782, 3785, label="lower_cellar_walkway")
        solver.reserve_box(-4406.0, 60.0, 3775.6, -4396.0, 63.0, 3777.5, label="north_room_walkway")

        # Yard crate beside cellar bulkhead (east flank, X=-4404, Z=3802)
        _check_prop(solver.try_place_exact("sfz_cangkuxiangzi", (-4404, 70, 3802), desired_front="east", role="Ящик у погреба", group="Вход в убежище"), "bulkhead_yard_crate", solver, drops_b)
        solver.place_floor_clutter_cluster(["sfz_laji_4"], (-4404, 70, 3804), radius=1, seed=601, group="Вход в убежище")

        # UPPER SHELTER (Y=65, interior X=-4411..-4405, Z=3786..3792)
        _check_prop(solver.place_against_wall("sfz_mubanchuang_2", "west", -4412, [3787], 65, role="Койка новичка 1", group="Убежище деревни"), "upper_bunk_1", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_mubanchuang_2", "west", -4412, [3790], 65, role="Койка новичка 2", group="Убежище деревни"), "upper_bunk_2", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_lvsebeibao", (-4411, 65, 3792), desired_front="east", role="Вещмешок у койки", group="Убежище деревни", require_front_clear=False), "upper_backpack", solver, drops_b)

        # East Wall (X=-4404, unbroken Z=3786..3790): medical shelves & med cabinet — ZERO silent drops!
        _check_prop(solver.place_against_wall("sfz_yaojiazi", "east", -4404, [3786, 3787], 65, role="Аптечный стеллаж", group="Медуголок убежища"), "upper_med_rack", solver, drops_b)
        med_cab = _check_prop(solver.place_against_wall("chu_gui_3", "east", -4404, [3789], 65, role="Тумба медпункта", group="Медуголок убежища"), "upper_med_cab", solver, drops_b)
        if med_cab:
            _check_prop(solver.place_tabletop("sfz_yiliaoxiangzi", med_cab, dx=0, dz=0, desired_front="west", role="Медицинский кейс", group="Медуголок убежища"), "upper_med_box", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_zhixiang", (-4405, 65, 3790), desired_front="west", role="Коробка бинтов и сухпайка", group="Медуголок убежища", require_front_clear=False), "upper_supply_box", solver, drops_b)

        # North Wall (Z=3785): compact survivor Radio, Stove & Dining Side-Table Nook (NO oversized office desk!)
        wb.set_block(-4409, 65, 3786, "furnace", facing="south", lit="false")
        radio_cab = _check_prop(solver.place_against_wall("chu_gui_3", "north", 3785, [-4408], 65, role="Тумба радиоприёмника", group="Бытовой уголок"), "upper_radio_cabinet", solver, drops_b)
        if radio_cab:
            _check_prop(solver.place_tabletop("sfz_laoshishouyinji", radio_cab, dx=0, dz=0, desired_front="south", role="Радио убежища", group="Бытовой уголок"), "upper_radio", solver, drops_b)
        # Compact side table at (-4407, 65, 3786) with canned rations ON TOP (Y=66) & chair facing table (north)!
        side_tbl = _check_prop(solver.place_against_wall("chu_gui_10", "north", 3785, [-4407], 65, role="Пристенный столик", group="Бытовой уголок"), "upper_side_table", solver, drops_b)
        if side_tbl:
            _check_prop(solver.place_tabletop("sfz_dishangguantou_1", side_tbl, dx=0, dz=0, desired_front="south", role="Консервы на столике", group="Бытовой уголок"), "upper_cans", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_dengzi", (-4407, 65, 3787), desired_front="north", role="Стул у столика", group="Бытовой уголок", require_front_clear=False), "upper_stool", solver, drops_b)
        _check_prop(solver.try_place_exact("dian_xiang_12", (-4409, 66, 3792), desired_front="north", role="Щиток убежища", group="Убежище деревни", require_front_clear=False), "upper_breaker", solver, drops_b)
        solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_laji_4", "sfz_sanluoyaopin_2"], (-4408, 65, 3789), radius=2, seed=611, group="Убежище деревни")

        # LOWER CELLAR (Y=60, beside preserved chest @ (-4400, 60, 3786))
        _check_prop(solver.place_against_wall("sfz_huojiaman", "west", -4403, [3781], 60, role="Стеллаж барахолки", group="Нижний схрон"), "lower_west_rack", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_gongjuxiang", (-4402, 60, 3783), desired_front="east", role="Ящик инструмента", group="Нижний схрон", require_front_clear=False), "lower_toolbox", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_zhixiang", (-4402, 60, 3784), desired_front="east", role="Коробка находок", group="Нижний схрон", require_front_clear=False), "lower_crate", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_lvsebeibao", (-4402, 60, 3786), desired_front="east", role="Рюкзак у сундука", group="Нижний схрон", require_front_clear=False), "lower_backpack", solver, drops_b)
        _check_prop(solver.place_against_wall("tie_gui_1", "east", -4394, [3781], 60, role="Металлический шкафчик", group="Нижний схрон"), "lower_locker", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_cangkuxiangzi", "east", -4394, [3784], 60, role="Грузовой ящик схрона", group="Нижний схрон"), "lower_east_crate", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_csdanyaoxiang", (-4395, 60, 3782), desired_front="west", role="Ящик патронов", group="Нижний схрон", require_front_clear=False), "lower_ammo", solver, drops_b)
        solver.place_floor_clutter_cluster(["zhi_xiang_1", "sfz_laji_5", "sfz_wenjian_33"], (-4400, 60, 3782), radius=2, seed=621, group="Нижний схрон")

        # INTEGRATED NORTH WORKSHOP & STASH ROOM (Y=60, interior X=-4408..-4395, Z=3773..3778)
        # Flush-to-wall stalker repair workbench at Z=3773 (ZERO 1-block gap behind it!)
        north_bench = _check_prop(solver.try_place_exact("sfz_zmzhuozi", (-4402, 60, 3773), desired_front="south", role="Верстак новичков", group="Северный схрон"), "north_workbench", solver, drops_b)
        if north_bench:
            _check_prop(solver.place_tabletop("sfz_gongjuxiang", north_bench, dx=-1, dz=0, desired_front="south", role="Инструмент на верстаке", group="Северный схрон"), "north_bench_tools", solver, drops_b)
            _check_prop(solver.place_tabletop("sfz_laoshishouyinji", north_bench, dx=0, dz=0, desired_front="south", role="Приёмник в ремонте", group="Северный схрон"), "north_bench_radio", solver, drops_b)
            _check_prop(solver.place_tabletop("sfz_peijianxiang", north_bench, dx=1, dz=0, desired_front="south", role="Запчасти на верстаке", group="Северный схрон"), "north_bench_parts", solver, drops_b)
        _check_prop(solver.place_against_wall("dian_xiang_6", "north", 3772, [-4396], 60, role="Распределительный щит", group="Северный схрон"), "north_breaker_panel", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "north", 3772, [-4406], 60, role="Стеллаж запчастей", group="Северный схрон"), "north_parts_rack", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_baoxiangui", "north", 3772, [-4408], 60, role="Сейф общака", group="Северный схрон"), "north_safe", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_mubanchuang_2", "west", -4409, [3776], 60, role="Запасная койка схрона", group="Северный схрон"), "north_cot", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_cangkuxiangzi", "south", 3779, [-4405], 60, role="Резервный ящик", group="Северный схрон"), "north_south_crate", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_csdanyaoxiang", (-4402, 60, 3778), desired_front="north", role="Ящик боезапаса", group="Северный схрон", require_front_clear=False), "north_south_box", solver, drops_b)
        _check_prop(solver.try_place_exact("sfz_youtong", (-4400, 60, 3778), desired_front="north", role="Запасная бочка", group="Северный схрон", require_front_clear=False), "north_drum", solver, drops_b)
        _check_prop(solver.place_against_wall("sfz_huojiaman", "east", -4394, [3776], 60, role="Стеллаж припасов", group="Северный схрон"), "north_east_shelf", solver, drops_b)
        solver.place_floor_clutter_cluster(["sfz_peijianxiang", "sfz_laji_5", "sfz_laji_4", "sfz_dishangguantou_1"], (-4403, 60, 3776), radius=2, seed=631, group="Северный схрон")
    assert not drops_b, "BOX B DROPPED CRITICAL PROPS:\n  " + "\n  ".join(drops_b)


# =============================================================================
# STRICT INVARIANT AUDIT & PREVIEW WORLD EXPORTER
# =============================================================================

def verify_invariants(wb: StudioWorkbench):
    """Mathematically assert ALL ownership, Rookie Village protection, chest, terrain & material invariants."""
    # 1. Disjoint ownership bounds (Box A OR Box B only!)
    for p, blk in wb.edits.items():
        in_a = _in_box(p, BOX_A)
        in_b = _in_box(p, BOX_B)
        assert in_a or in_b, f"OWNERSHIP VIOLATION: edit at {p} outside BOTH Box A & Box B!"

        # 2. Protected Rookie Village houses, timber fences & surface trees in Box B (Y>=69)
        if in_b and p[1] >= 69:
            x, y, z = p
            ok_west_bulkhead = (-4408 <= x <= -4404 and 3798 <= z <= 3806)
            ok_east_demolish = (-4401 <= x <= -4396 and 3795 <= z <= 3801 and not (x == -4401 and z <= 3796))
            assert ok_west_bulkhead or ok_east_demolish, (
                f"PROTECTED ROOKIE VILLAGE VIOLATION at {p}! Only courtyard cellar zones may be edited at Y>=69 in Box B."
            )

        # 3. Never overwrite existing oak trees/leaves in Box A or Box B
        orig_n = get(wb.view.block(p), "Name", "")
        assert not _is_tree_block(orig_n), f"PROTECTED TREE VIOLATION: overwrote {orig_n} at {p}"

        # 4. Banned blocks & FramedBlocks camo audit
        new_n = get(blk, "Name", "")
        assert new_n not in BANNED_AUTHORED_BLOCKS, f"BANNED BLOCK placed at {p}: {new_n}"
        if new_n.startswith("framedblocks:"):
            camo_n, _ = framed_camo_state(wb.bes.get(p))
            assert camo_n not in BANNED_AUTHORED_BLOCKS, f"BANNED CAMO placed at {p}: {camo_n}"

    # 5. Preserved chest @ (-4400, 60, 3786) 100% untouched & front clear!
    assert PRESERVED_CHEST not in wb.edits, "HARD INVARIANT VIOLATION: minecraft:chest @ (-4400, 60, 3786) was edited!"
    assert wb.name(PRESERVED_CHEST) == "minecraft:chest", f"Chest missing at {PRESERVED_CHEST}!"
    assert wb.name((-4400, 60, 3785)) in AIR, "Access cell (-4400, 60, 3785) in front of preserved chest is blocked!"

    # 6. Single-layer grass_block collapsible check in Box A (NEVER double-stacked grass slopes!)
    for x in range(BOX_A[0], BOX_A[1] + 1):
        for z in range(BOX_A[4], BOX_A[5] + 1):
            grass_ys = []
            for y in range(68, 78):
                if wb.name((x, y, z)) == "framedblocks:framed_collapsible_block":
                    be = wb.bes.get((x, y, z)) if (x, y, z) in wb.edits else wb.view.entities.get((x, y, z))
                    cn, _ = framed_camo_state(be)
                    if cn == "minecraft:grass_block":
                        grass_ys.append(y)
            assert len(grass_ys) <= 1, f"DOUBLE-STACKED GRASS SLOPE at ({x},{z}): Y={grass_ys}"

    # 7. Assert EVERY placed deng_1 ceiling lamp sits 100% under 3 consecutive SOLID 16/16 ceiling blocks (ZERO overhang!)
    for entry in wb.prop_log:
        if entry["id"] != "deng_1":
            continue
        lx, ly, lz = entry["pos"]
        fac = entry["facing"]
        span = [(-1, 0), (0, 0), (1, 0)] if fac in ("north", "south") else [(0, -1), (0, 0), (0, 1)]
        for dx, dz in span:
            cn = wb.name((lx + dx, ly + 1, lz + dz))
            is_full_16 = (
                cn not in AIR
                and not cn.startswith(("framedblocks:", "zcraft_decorations:", "raidpack:"))
                and not cn.endswith(("_slab", "_stairs", "_bars", "_door", "_trapdoor", "_fence"))
            )
            assert is_full_16, f"OVERHANGING deng_1 @ {(lx, ly, lz)} ({fac}): ceiling {(lx+dx, ly+1, lz+dz)} is {cn} (not 16/16 solid!)"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    build_sidorovich_bunker(wb)
    build_village_underground_shelter(wb)
    verify_invariants(wb)
    return wb


def export_preview_world(wb: StudioWorkbench, preview_dir: Path):
    """Export a standalone read-ready preview Minecraft world (touched .mca + project_y_zones.json).
    NEVER modifies saves/projecty-world!
    """
    preview_dir.mkdir(parents=True, exist_ok=True)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)
    zones_src = WORLD_DEFAULT / "project_y_zones.json"
    if zones_src.exists():
        shutil.copy2(zones_src, preview_dir / "project_y_zones.json")
    stage_plan(wb, reg_dir)
    print(f"Exported standalone preview world to {preview_dir}")


def render_verification_suite(preview_world: Path, renders_dir: Path, rep_w: dict, rep_c: dict):
    """Render comprehensive WIDE +40m aerial, road approaches, exteriors, interiors & cutaways."""
    from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, make_contact_sheet, render_cutaway_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    renders_dir.mkdir(parents=True, exist_ok=True)
    view = WorldView(preview_world)
    ov = PlanOverlay(view=view)

    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        # 1. WIDE +40m Surface Aerial & Exterior Approaches
        surf_box = (-4485, -4368, 64, 84, 3762, 3842)
        mesh_surf = build_gpu_mesh(ov, hd_assets, surf_box, whitebox=False)
        cams_surf = [
            {"label": "1. Wide Aerial Overview (Sidorovich Hill + Rookie Village)", "eye": [-4428.0, 114.0, 3842.0], "target": [-4428.0, 70.0, 3798.0], "fov": 68.0},
            {"label": "2. Sidorovich Approach from Village Path (looking W)", "eye": [-4441.0, 72.2, 3802.0], "target": [-4456.0, 71.2, 3799.5], "fov": 72.0},
            {"label": "3. Sidorovich Portal 3/4 + Vent Hood (from SE)", "eye": [-4447.0, 74.5, 3809.5], "target": [-4456.5, 72.5, 3801.5], "fov": 72.0},
            {"label": "4. Village Courtyard Bulkhead & Restored Yard (from SE)", "eye": [-4395.5, 74.5, 3810.0], "target": [-4405.5, 70.8, 3799.5], "fov": 72.0},
            {"label": "5. Village Cellar Bulkhead Approach (from S)", "eye": [-4406.5, 71.8, 3809.5], "target": [-4406.5, 71.0, 3801.0], "fov": 72.0},
            {"label": "6. Village Courtyard Bulkhead 3/4 (from SW)", "eye": [-4411.5, 74.2, 3810.5], "target": [-4402.0, 70.8, 3799.0], "fov": 72.0},
        ]
        imgs_surf = insp.render_views(mesh_surf, cams_surf, size=(840, 480), outdoor=True)
        p_surf = renders_dir / "01_wide_exteriors_and_approaches.png"
        make_contact_sheet(imgs_surf, cols=2, title="S12 — Wide Context Aerial, Sidorovich Portal & Rookie Village Cellar Entrance").save(p_surf)
        print(f"Saved {p_surf}")

        # 2. Sidorovich Bunker Interior Views (Stairwell, Airlock, Diesel, Barter Room both sides)
        mesh_w = build_gpu_mesh(ov, hd_assets, (-4464, -4428, 58, 74, 3797, 3814), whitebox=False)
        cams_w = [
            {"label": "1. Sidorovich Stairwell Flight 1->NW Landing", "eye": [-4455.5, 71.6, 3799.5], "target": [-4461.5, 67.5, 3799.5], "fov": 82.0},
            {"label": "2. Sidorovich Stairwell Flight 3->Airlock Vault Door", "eye": [-4461.0, 64.2, 3807.5], "target": [-4453.0, 61.3, 3807.5], "fov": 82.0},
            {"label": "3. Chamber 1 Airlock & Partitioned Diesel Alcove (looking SE)", "eye": [-4453.5, 61.6, 3807.0], "target": [-4447.0, 61.2, 3811.0], "fov": 82.0},
            {"label": "4. Chamber 2 Visitor Side -> Full Barred Counter (looking E)", "eye": [-4441.5, 61.6, 3808.0], "target": [-4433.0, 61.3, 3807.8], "fov": 80.0},
            {"label": "5. Behind Sidorovich Counter -> Looking WEST to Visitors", "eye": [-4432.2, 61.6, 3808.2], "target": [-4441.0, 61.3, 3808.0], "fov": 82.0},
            {"label": "6. Sidorovich Wall of Loot, Safe & Shelves (looking E)", "eye": [-4434.2, 61.6, 3810.3], "target": [-4430.5, 61.4, 3807.2], "fov": 82.0},
        ]
        imgs_w = insp.render_views(mesh_w, cams_w, size=(840, 480), outdoor=False)
        p_w = renders_dir / "02_sidorovich_bunker_interiors.png"
        make_contact_sheet(imgs_w, cols=2, title="S12 — Sidorovich Bunker: Stairwell, Airlock/Diesel & Trading Den").save(p_w)
        print(f"Saved {p_w}")

        # 3. Rookie Village Underground Shelter Views (Bulkhead Stairs, Upper Shelter, Internal Stairs, Lower Cellar & Chest, North Stash)
        mesh_c = build_gpu_mesh(ov, hd_assets, (-4414, -4392, 58, 73, 3771, 3806), whitebox=False)
        cams_c = [
            {"label": "1. Cellar Bulkhead Stairs Down (looking N)", "eye": [-4406.5, 71.5, 3803.8], "target": [-4406.5, 66.2, 3795.0], "fov": 82.0},
            {"label": "2. Upper Shelter — Bunks, Radio/Stove & Med Wall (looking NW)", "eye": [-4405.8, 66.6, 3791.8], "target": [-4410.5, 66.0, 3786.5], "fov": 84.0},
            {"label": "3. Upper Shelter — East Med Wall & Internal Stairs (looking E)", "eye": [-4409.5, 66.6, 3789.5], "target": [-4403.0, 65.8, 3789.8], "fov": 84.0},
            {"label": "4. Internal Wide Staircase Down to Lower Cellar (looking E)", "eye": [-4404.5, 66.5, 3791.5], "target": [-4398.0, 61.5, 3791.5], "fov": 82.0},
            {"label": "5. Lower Cellar & Preserved Chest (-4400,60,3786) (looking SW)", "eye": [-4396.8, 61.6, 3781.8], "target": [-4400.2, 60.6, 3786.0], "fov": 82.0},
            {"label": "6. Integrated North Workshop & Stash Room (looking W)", "eye": [-4396.5, 61.6, 3776.5], "target": [-4407.0, 61.2, 3774.5], "fov": 84.0},
        ]
        imgs_c = insp.render_views(mesh_c, cams_c, size=(840, 480), outdoor=False)
        p_c = renders_dir / "03_village_shelter_interiors.png"
        make_contact_sheet(imgs_c, cols=2, title="S12 — Rookie Village Two-Level Underground Shelter & North Stash").save(p_c)
        print(f"Saved {p_c}")

        # 4. Architectural Cutaways + CAD Overlays (Walkability & Calibrated Front Arrows!)
        cad_w = CadOverlayData.from_verify_report(rep_w)
        p_cut_w = renders_dir / "04_sidorovich_cutaway_cad.png"
        render_cutaway_sheet(insp, ov, (-4464, -4429, 59, 64, 3804, 3814), clip_y=63, cad_overlay=cad_w, title="Sidorovich Bunker Cutaway (Y=59..63) + CAD").save(p_cut_w)
        print(f"Saved {p_cut_w}")

        cad_c = CadOverlayData.from_verify_report(rep_c)
        p_cut_c_lo = renders_dir / "05_village_shelter_lower_cutaway_cad.png"
        render_cutaway_sheet(insp, ov, (-4410, -4393, 59, 64, 3771, 3794), clip_y=63, cad_overlay=cad_c, title="Village Shelter Lower Level + North Stash Cutaway (Y=59..63) + CAD").save(p_cut_c_lo)
        print(f"Saved {p_cut_c_lo}")

        p_cut_c_hi = renders_dir / "06_village_shelter_upper_cutaway_cad.png"
        render_cutaway_sheet(insp, ov, (-4413, -4396, 64, 68, 3784, 3805), clip_y=67, cad_overlay=cad_c, title="Village Shelter Upper Level + Bulkhead Stairs Cutaway (Y=64..67) + CAD").save(p_cut_c_hi)
        print(f"Saved {p_cut_c_hi}")

        # 5. Close-Up Verification Sheet (Doors, Vent Kiosk, Bulkhead Eave, Stairwell Cables, Radio, Upper Table)
        mesh_ext = build_gpu_mesh(ov, hd_assets, (-4466, -4390, 66, 80, 3792, 3814), whitebox=False)
        imgs_cu = []
        imgs_cu.extend(insp.render_views(mesh_ext, [
            {"label": "1. Sidorovich Doors Flush Against Jambs", "eye": [-4450.5, 71.4, 3799.5], "target": [-4456.0, 71.0, 3799.5], "fov": 68.0},
            {"label": "2. Solid 2x2 Concrete Hilltop Vent Kiosk", "eye": [-4454.0, 75.5, 3811.0], "target": [-4458.5, 74.0, 3806.5], "fov": 65.0},
            {"label": "3. Village Bulkhead Sleek Overhanging Eave", "eye": [-4402.0, 72.5, 3809.0], "target": [-4406.5, 72.0, 3802.0], "fov": 68.0},
        ], size=(800, 460), outdoor=True))
        imgs_cu.extend(insp.render_views(mesh_w, [
            {"label": "4. Sidorovich Stairwell Cables & Lamps", "eye": [-4461.5, 68.2, 3799.6], "target": [-4461.5, 65.2, 3807.5], "fov": 82.0},
            {"label": "5. Sidorovich Radio Facing East + Brick Counter", "eye": [-4432.5, 61.7, 3808.5], "target": [-4434.8, 61.1, 3807.4], "fov": 68.0},
        ], size=(800, 460), outdoor=False))
        imgs_cu.extend(insp.render_views(mesh_c, [
            {"label": "6. Upper Shelter Side Table, Can & Chair", "eye": [-4405.5, 66.5, 3789.8], "target": [-4408.0, 65.8, 3786.2], "fov": 72.0},
        ], size=(800, 460), outdoor=False))
        p_cu = renders_dir / "07_critic_fixes_closeups.png"
        make_contact_sheet(imgs_cu, cols=2, title="S12 — Close-Up Verification of All Critic Fixes").save(p_cu)
        print(f"Saved {p_cu}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export standalone dry-run preview world (NEVER touches saves/projecty-world)")
    parser.add_argument("--renders-dir", type=Path, default=None, help="Directory for GPU verification PNGs (defaults to <preview-dir>/../renders)")
    parser.add_argument("--verify", action="store_true", help="Run strict map_verify CI-gate on both Box A & Box B")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        print(f"Planned edits: {len(wb.edits)}, BEs: {len(wb.bes)}, features: {dict(wb.features)}, props: {len(wb.prop_log)}")
        export_preview_world(wb, args.preview_dir)
        rep_w = wb.verify(VERIFY_BBOX_WEST, spec=SPEC_WEST, outdoor=False)
        rep_c = wb.verify(VERIFY_BBOX_CELLAR, spec=SPEC_CELLAR, outdoor=False)
        # Filter the hard-protected preserved vanilla chest @ (-4400, 60, 3786) from Box B HD check
        authored_err_c = [
            e for e in rep_c.get("errors", [])
            if not (e.get("code") == "LOWRES_16PX_BLOCK" and e.get("pos") == list(PRESERVED_CHEST))
        ]
        print(f"VERIFY BOX A (SIDOROVICH): status={rep_w['status']} counts={rep_w['counts']}")
        for e in rep_w.get("errors", [])[:20]:
            print("  BOX A ERR:", e)
        for w_item in rep_w.get("warnings", [])[:15]:
            print("  BOX A WRN:", w_item)
        print(f"VERIFY BOX B (VILLAGE SHELTER): raw_status={rep_c['status']} authored_errors={len(authored_err_c)} counts={rep_c['counts']}")
        for e in rep_c.get("errors", [])[:20]:
            print("  BOX B ERR:", e)
        for w_item in rep_c.get("warnings", [])[:15]:
            print("  BOX B WRN:", w_item)

        renders_dir = args.renders_dir or (args.preview_dir.parent / "renders")
        render_verification_suite(args.preview_dir, renders_dir, rep_w, rep_c)
        wb.close()
        if args.verify and (rep_w["status"] != "PASS" or len(authored_err_c) > 0):
            sys.exit(1)
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-w1-sidorovich-",
        description="Cordon Wave 1: Sidorovich Trader Bunker & Rookie Village Two-Level Underground Shelter (S12)",
        verify_bbox=VERIFY_BBOX_WEST,
        verify_spec=SPEC_WEST,
        verify_outdoor=False,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
