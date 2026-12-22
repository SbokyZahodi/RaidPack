"""Comprehensive Map Studio v2 overhaul of the Underground Laboratory beneath NII Agroprom (Rev 3 — Final Polish).

Built strictly on the 5-layer Project Y Map Studio v2 pipeline:
  - StudioWorkbench (arch_kit.py, strict_hd=True — 256x256 STALKER_X256_PACK HD allowlist)
  - LayoutSolver (layout_solver.py — calibrated true_front, flush wall snapping, 0 clipping)
  - Vignettes & thematic floor clutter (vignettes.py)
  - Mandatory map_verify CI-gate on ALL 6 sections + explicit spiral-stair reachability + 3D flood-fill vault hermeticity
  - RTX 3060 Ti GPU Scene Inspector preview directly from uncommitted memory BEFORE --apply

Incorporates EVERY MUST-FIX and polish note from Blind Independent Critics v2 & v3:
  0. `nii_lab_vault`: rotate 2 backwards cabinets, replace hotel lamp, keep 100% hermeticity & door/safe.
  1. `sec6_stash`: replace smooth iron_block & cobblestone-like polished_andesite desk ends with textured
     Soviet industrial cabinets/stone_bricks; widen NW bunk approach; clear west doorway threshold prop.
  2. `sec6_medbay`: push northern hospital beds flush against north wall Z=2533 (kills 5 NARROW_PINCH_1BLOCK!);
     replace opaque Decon Booth column with open-counter glass quarantine checkpoint; dress West Lobby &
     nii_lab portal approach with quarantine desk, biohazard drums & clutter; soften noisy black_concrete
     nii_lab surround (door untouched!); expand render bbox to X=-5287 so west wall is verified solid.
  3. `sec4b_central_hall`: kill 7x7 NE/East EMPTY_CENTER_HALL (-5271,49,2429) with power/supply island;
     turn central reactor cube into rich Soviet "Emitter-4B" setup (radial consoles, overhead bunker_cable
     feeds into core, dramatic dual lamps, clean concrete/gray_wool frame replacing noisy black_concrete);
     add tactical center table to NW observation room & abundant combat debris on South Hall floor.
  4. `sec1_upper_lab`: break 55m dark East Corridor with structural concrete portal ribs, rhythmic
     ceiling lamps every 10m, & grouped zig-zag sandbag/crate/barrel combat cover; replace last white
     hotel lamp in South Room (-5165,63,2370); dress west portal edges.
  5. `sec7_far_south`: FIX CRITICAL NAVIGATION BLOCKER in SE curving tunnel (remove blocking clutter from
     Z=2600..2601, widen diagonal pinch Z=2599..2605 to >=3m orthogonal width, verify explicit reachability
     to spiral stairs (-5217,49,2607)!); unify central arch (X=-5249..-5247) to clean concrete/steel
     eliminating cobblestone/black_concrete material soup; remove stray red brick patch in mid-corridor.
"""
from __future__ import annotations

import argparse
from collections import deque
import json
from pathlib import Path
import sys
import time

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_STUDIO, MAP_ADAPT):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from nbtlib import get as nbt_get  # noqa: E402
from arch_kit import StudioWorkbench, commit_workbench  # noqa: E402
from gpu_inspector import (  # noqa: E402
    CadOverlayData,
    GpuInspector,
    render_beauty_vs_cad_pair,
    render_cutaway_sheet,
)
from map_verify import verify_region  # noqa: E402
from scene_assets import AIR, AssetLibrary, PlanOverlay, WORLD_DEFAULT, WorldView  # noqa: E402
from vignettes import place_debris_for_theme  # noqa: E402

LAB_BOUNDS = (-5316, -5145, 47, 74, 2323, 2616)

PROTECTED_EXACT: dict[tuple[int, int, int], tuple[str, dict[str, str]]] = {
    (-5171, 62, 2344): ("raidpack:security_vault_door", {"facing": "south", "half": "lower", "lock": "nii_archive", "sealed": "true"}),
    (-5171, 63, 2344): ("raidpack:security_vault_door", {"facing": "south", "half": "upper", "lock": "nii_archive", "sealed": "true"}),
    (-5175, 62, 2336): ("raidpack:granit_gold_safe", {"facing": "south"}),
    (-5285, 49, 2541): ("raidpack:security_vault_door", {"facing": "east", "half": "lower", "lock": "nii_lab", "sealed": "true"}),
    (-5285, 50, 2541): ("raidpack:security_vault_door", {"facing": "east", "half": "upper", "lock": "nii_lab", "sealed": "true"}),
    (-5295, 49, 2541): ("raidpack:granit_gold_safe", {"facing": "east"}),
}

VERIFY_SECTIONS: list[tuple[str, tuple[int, int, int, int, int, int], int, dict]] = [
    ("nii_lab_vault", (-5297, -5285, 48, 54, 2537, 2545), 52, {}),
    ("sec6_stash", (-5226, -5208, 54, 60, 2514, 2529), 58, {}),
    ("sec6_medbay", (-5286, -5246, 48, 53, 2524, 2546), 51, {}),
    (
        "sec4b_central_hall",
        (-5315, -5265, 48, 54, 2425, 2463),
        52,
        {"entrances": [(-5285, 49, 2456)], "targets": [(-5281, 49, 2441), (-5281, 49, 2434)]},  # Enforce wide entry & loop INSIDE cube!
    ),
    ("sec1_upper_lab", (-5193, -5145, 55, 69, 2326, 2378), 66, {}),
    (
        "sec7_far_south",
        (-5278, -5212, 48, 56, 2570, 2616),
        52,
        {"entrances": [(-5272, 49, 2585)], "targets": [(-5217, 49, 2607)]},  # Explicitly enforce spiral stair reachability!
    ),
]


def _prop_dict(blk: dict) -> dict[str, str]:
    raw = nbt_get(blk, "Properties", {})
    if not isinstance(raw, dict):
        return {}
    return {k: str(nbt_get(raw, k)) for k in raw}


def _remove_props_in_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, *, ids: set[str] | None = None) -> int:
    cnt = 0
    for item in wb.scan_existing_props(x0, x1, y0, y1, z0, z1):
        if ids is not None and item["id"] not in ids:
            continue
        if wb.remove_zcraft_prop(item["pos"]):
            cnt += 1
    return cnt


def _thin_ceiling_lamps(wb: StudioWorkbench, x0: int, x1: int, y: int, z0: int, z1: int, keep_pred) -> int:
    removed = 0
    for item in wb.scan_existing_props(x0, x1, y, y, z0, z1):
        if item["id"] == "deng_1" and not keep_pred(item["pos"]):
            if wb.remove_zcraft_prop(item["pos"]):
                removed += 1
    return removed


# =============================================================================
# SECTION 0: Locked Vault `nii_lab` (rotate 2 backwards cabinets, keep hermetic)
# =============================================================================
def build_sec0_nii_lab_vault(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()
    for pos in [(-5295, 49, 2544), (-5288, 49, 2538), (-5293, 50, 2544)]:
        wb.remove_zcraft_prop(pos)

    assert solver.try_place_exact("sfz_wenjiangui", (-5295, 49, 2544), desired_front="north", group="nii_lab_fix")
    assert solver.try_place_exact("yi_liao_gui_1", (-5288, 49, 2538), desired_front="south", group="nii_lab_fix")
    assert solver.try_place_exact("sfz_laoshishouyinji", (-5293, 50, 2544), desired_front="north", allow_tabletop=True, require_front_clear=False, group="nii_lab_fix")
    solver.close()


# =============================================================================
# SECTION 1: Strelok's Stash (`sec6_stash`)
# =============================================================================
def build_sec1_strelok_stash(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()
    # Reserve full west doorway throat & bunk approach so ZERO clutter creates threshold pinches!
    solver.reserve_corridor(-5225, -5221, 55, 2520, 2523, height=3, label="stash_west_entry")
    solver.reserve_corridor(-5223, -5222, 55, 2515, 2519, height=3, label="stash_bunk_approach")
    solver.reserve_corridor(-5213, -5209, 55, 2522, 2525, height=3, label="stash_east_exit")
    solver.reserve_corridor(-5213, -5210, 55, 2514, 2515, height=3, label="stash_north_alcove")
    solver.reserve_corridor(-5220, -5213, 55, 2518, 2519, height=3, label="stash_north_aisle")
    solver.reserve_corridor(-5220, -5213, 55, 2523, 2524, height=3, label="stash_south_aisle")
    solver.reserve_corridor(-5220, -5219, 55, 2518, 2523, height=3, label="stash_west_aisle")
    solver.reserve_corridor(-5213, -5212, 55, 2521, 2524, height=3, label="stash_east_aisle")

    # 1. Demolish wooden/mint pergola, ALL white hotel lamps, backwards bed & cabinet, & SW pinch-loop crate
    _remove_props_in_box(wb, -5225, -5209, 55, 58, 2515, 2528, ids={"sfz_taidengai", "sfz_tiejiachuang"})
    wb.remove_zcraft_prop((-5210, 55, 2516))
    wb.remove_zcraft_prop((-5223, 55, 2527))
    wb.fill(-5224, -5222, 55, 58, 2515, 2518, "air")

    for x in range(-5224, -5209):
        for y in (56, 57):
            if wb.name((x, y, 2528)) == "minecraft:bricks":
                wb.set_block(x, y, 2528, "stone_bricks")
    for z in range(2516, 2528):
        for y in (56, 57):
            if wb.name((-5209, y, z)) == "minecraft:bricks":
                wb.set_block(-5209, y, z, "stone_bricks")

    # Frame West & East doorways cleanly
    for z in (2520, 2523):
        for y in (56, 57, 58):
            wb.set_block(-5225, y, z, "gray_wool")
    for z in (2521, 2522):
        wb.set_block(-5225, 54, z, "clay")
        if wb.name((-5225, 58, z)) in AIR:
            wb.put_collapsible((-5225, 58, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
    for z in (2521, 2526):
        for y in (56, 57, 58):
            wb.set_block(-5209, y, z, "gray_wool")
    for z in (2522, 2523, 2524, 2525):
        wb.set_block(-5209, 54, z, "clay")
        if wb.name((-5209, 58, z)) in AIR:
            wb.put_collapsible((-5209, 58, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))

    for x in range(-5224, -5212):
        for z in (2521, 2522):
            if wb.name((x, 54, z)) == "minecraft:smooth_stone":
                wb.set_block(x, 54, z, "clay")

    # 2. Rotate bunk bed & NE filing cabinet
    assert solver.try_place_exact("sfz_tiejiachuang", (-5224, 55, 2516), desired_front="east", allow_in_reservation=True, group="stash_bunk")
    assert solver.try_place_exact("sfz_wenjiangui", (-5210, 55, 2516), desired_front="west", group="stash_storage")

    # 3. Light 2-block-tall open-mesh bunk alcove screen (X=-5221, Z=2515..2517) + UNBLOCKED 2m approach to bunk!
    for z in (2515, 2516, 2517):
        wb.set_block(-5221, 55, z, "gray_wool" if z == 2515 else "magenta_wool")
        wb.set_block(-5221, 56, z, "iron_bars" if z != 2516 else "gray_stained_glass")
    # Put personal gear strictly along west wall south of bed (-5224, 2518) so center (-5223..-5222, 2515..2518) is wide open!
    solver.try_place_exact("sfz_lvsebeibao", (-5224, 55, 2517), desired_front="east", require_front_clear=False, group="stash_bunk")
    solver.try_place_exact("sfz_mutouxiangzi", (-5224, 55, 2518), desired_front="east", require_front_clear=False, group="stash_bunk")
    solver.try_place_exact("sfz_dishangguantou_1", (-5222, 55, 2515), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="stash_bunk")

    # Eliminate SW 1-block pinch loop cleanly
    solver.try_place_exact("sfz_daxingwuqixiang", (-5223, 55, 2528), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="stash_sw_corner")
    solver.try_place_exact("sfz_youtong", (-5225, 55, 2528), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="stash_sw_corner")

    # 4. Central Armory / Planning Workbench Island (X=-5218..-5214, Z=2520..2522)
    #    Use real ZCraft desk sfz_zmzhuozi flanked by REAL ZCraft cabinets sfz_xiaowenjiangui (NO smooth iron_block or cobbled polished_andesite cubes!)
    assert solver.try_place_exact("sfz_zmzhuozi", (-5216, 55, 2521), desired_front="north", require_front_clear=False, group="stash_island")
    assert solver.try_place_exact("sfz_xiaowenjiangui", (-5218, 55, 2521), desired_front="west", require_front_clear=False, group="stash_island")
    assert solver.try_place_exact("sfz_xiaowenjiangui", (-5214, 55, 2521), desired_front="east", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_wuqimuxiang", (-5218, 55, 2522), desired_front="south", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5216, 55, 2522), desired_front="south", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5214, 55, 2522), desired_front="south", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_dengzi", (-5217, 55, 2520), desired_front="south", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_dengzi", (-5215, 55, 2520), desired_front="south", require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5218, 55, 2520), desired_front="north", require_front_clear=False, group="stash_island")
    #    Tabletop gear on real desk & side cabinet anchors
    solver.try_place_exact("bi_ji_ben", (-5216, 56, 2521), desired_front="north", allow_tabletop=True, require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_laoshishouyinji", (-5218, 56, 2521), desired_front="west", allow_tabletop=True, require_front_clear=False, group="stash_island")
    solver.try_place_exact("sfz_gongjuxiang", (-5214, 56, 2521), desired_front="east", allow_tabletop=True, require_front_clear=False, group="stash_island")

    # Clean ceiling bunker_cable run & focused lamp over workbench
    _thin_ceiling_lamps(wb, -5224, -5210, 59, 2515, 2527, keep_pred=lambda p: p[0] == -5212 and p[2] == 2521)
    if wb.name((-5216, 59, 2521)) in AIR and wb.name((-5216, 60, 2521)) not in AIR:
        wb.place_prop("deng_1", (-5216, 59, 2521), "east", allow_floating=True, role="Свет над верстаком")
    wb.route_bunker_cable((-5224, 59, 2522), (-5210, 59, 2522), mount="ceiling")

    # 5. Entry defensive barricade (strictly clear of west doorway throat!)
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5221, 55, 2524), desired_front="west", require_front_clear=False, group="stash_cover")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5221, 55, 2525), desired_front="west", require_front_clear=False, group="stash_cover")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5220, 55, 2525), desired_front="north", require_front_clear=False, group="stash_cover")
    solver.try_place_exact("sfz_youtong", (-5219, 55, 2525), desired_front="north", require_front_clear=False, group="stash_cover")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5224, 55, 2519), desired_front="east", require_front_clear=False, group="stash_entry")
    solver.try_place_exact("sfz_dishangdeqiyoutong", (-5224, 55, 2524), desired_front="east", require_front_clear=False, group="stash_entry")

    # 6. NE power hub flush against wall
    wb.remove_zcraft_prop((-5210, 55, 2518))
    wb.remove_zcraft_prop((-5210, 55, 2519))
    solver.try_place_exact("sfz_fadianji", (-5210, 55, 2519), desired_front="west", require_front_clear=False, group="stash_power")
    solver.try_place_exact("sfz_dishangdeqiyoutong", (-5210, 55, 2518), desired_front="west", require_front_clear=False, group="stash_power")
    solver.try_place_exact("sfz_dishangmeiqiguan", (-5210, 55, 2520), desired_front="west", require_front_clear=False, group="stash_power")

    # 7. North wall bunker_cable & lived-in clutter (away from doorway throat!)
    wb.route_bunker_cable((-5220, 57, 2515), (-5213, 57, 2515), mount="wall_north")
    place_debris_for_theme(
        solver, "checkpoint",
        [(-5219, 55, 2524), (-5214, 55, 2523), (-5215, 55, 2517), (-5212, 55, 2519), (-5220, 55, 2516)],
        radius=2,
    )
    solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_shuipinglaji", "sfz_lajidai"], (-5213, 55, 2526), radius=2, seed=77)
    solver.close()


# =============================================================================
# SECTION 2: Medbay & West Lobby (`sec6_medbay`)
# =============================================================================
def build_sec2_medbay_and_lobby(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()

    # Strictly preserve nii_lab vault door approach & primary 2-3m walk corridors
    solver.reserve_corridor(-5284, -5282, 49, 2539, 2543, height=3, label="nii_lab_vault_approach")
    solver.reserve_corridor(-5284, -5282, 49, 2525, 2538, height=3, label="lobby_west_aisle")
    solver.reserve_corridor(-5279, -5277, 49, 2525, 2545, height=3, label="lobby_east_aisle")
    solver.reserve_corridor(-5276, -5262, 49, 2536, 2541, height=3, label="medbay_west_entry")
    solver.reserve_corridor(-5268, -5247, 49, 2536, 2537, height=3, label="medbay_north_aisle")
    solver.reserve_corridor(-5268, -5247, 49, 2541, 2542, height=3, label="medbay_south_aisle")

    # 1. Soften noisy black_concrete & garish emerald_ore around `nii_lab` portal (-5285, 48..52, 2540..2542) — DOOR UNTOUCHED!
    for z in (2540, 2542):
        for y in (49, 50, 51, 52):
            if wb.name((-5285, y, z)) == "minecraft:black_concrete":
                wb.set_block(-5285, y, z, "magenta_wool" if y == 49 else "gray_wool")
    if wb.name((-5285, 51, 2541)) == "minecraft:emerald_ore":
        wb.set_block(-5285, 51, 2541, "gray_wool")
    if wb.name((-5285, 52, 2541)) == "minecraft:black_concrete":
        wb.set_block(-5285, 52, 2541, "chiseled_quartz_block")

    #    Reroute bunker_cable off nii_lab portal frame -> clean ceiling tray (-5283, 52, 2537..2543)!
    for z in range(2538, 2547):
        if wb.name((-5284, 51, z)) == "raidpack:bunker_cable":
            wb.set_block(-5284, 51, z, "air")
    wb.route_bunker_cable((-5283, 52, 2537), (-5283, 52, 2543), mount="ceiling")

    # 2. Demolish 2 heavy stone/glass cages, 1x1 iron_bars mini-cage, & beige floor patch
    for x in range(-5270, -5262):
        for y in range(49, 53):
            for z in list(range(2533, 2537)) + list(range(2542, 2546)):
                n = wb.name((x, y, z))
                if n in ("minecraft:stone_bricks", "minecraft:light_gray_stained_glass", "minecraft:black_concrete", "minecraft:iron_bars"):
                    wb.set_block(x, y, z, "air")
    wb.fill(-5255, -5255, 49, 50, 2544, 2545, "air")
    for x in range(-5256, -5250):
        if wb.name((x, 48, 2543)) in ("minecraft:yellow_terracotta", "minecraft:black_concrete"):
            wb.set_block(x, 48, 2543, "smooth_stone")
    for x in range(-5270, -5246):
        for z in range(2533, 2546):
            if wb.name((x, 48, z)) == "minecraft:stone":
                wb.set_block(x, 48, z, "smooth_stone")

    # 3. FIX ALL 5 NARROW_PINCH_1BLOCK IN MEDBAY: push northern beds flush to north wall Z=2533!
    #    Remove old beds & cramped side items on Z=2533..2536, plus floor box blocking south med cabinets (-5260, 49, 2543)!
    for pos in [(-5261, 49, 2545), (-5258, 49, 2545), (-5268, 49, 2534), (-5261, 49, 2534), (-5261, 49, 2536), (-5254, 49, 2534), (-5258, 49, 2534), (-5260, 49, 2543)]:
        wb.remove_zcraft_prop(pos)
    _remove_props_in_box(wb, -5270, -5247, 49, 51, 2533, 2545, ids={"sfz_taidengai"})

    #    Re-place northern beds using yi_liao_chuang at Z=2534 (occupies Z=2533..2535 flush to north wall Z=2532, 0 rear gap & 0 clipping!)
    assert solver.try_place_exact("yi_liao_chuang", (-5268, 49, 2534), desired_front="south", group="med_north_wall")
    assert solver.try_place_exact("yi_liao_chuang", (-5261, 49, 2534), desired_front="south", group="med_north_wall")
    assert solver.try_place_exact("ping_zhang_1", (-5258, 49, 2534), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="med_north_wall")
    assert solver.try_place_exact("yi_liao_chuang", (-5255, 49, 2534), desired_front="south", group="med_north_wall")
    #    Re-place rotated med cabinets on south wall Z=2545
    assert solver.try_place_exact("yi_liao_gui_1", (-5261, 49, 2545), desired_front="north", group="med_south_wall")
    assert solver.try_place_exact("yi_liao_gui_2", (-5258, 49, 2545), desired_front="north", group="med_south_wall")

    # 4. Light hospital quarantine glass divider fins (NO opaque dark cube at entry!)
    for z in (2533, 2545):
        wb.set_block(-5264, 49, z, "white_concrete")
        wb.set_block(-5264, 50, z, "gray_stained_glass")
        wb.set_block(-5264, 51, z, "gray_stained_glass")

    # 5. West Lobby — OPEN-COUNTER TRANSPARENT DECON & TRIAGE CHECKPOINT (X=-5281..-5280, Z=2529..2534)
    #    NO opaque solid pillar! Low 1m counter + thin iron_bars corner posts + open pass-through reception + glass windows + focused lamp!
    for x in (-5281, -5280):
        for z in range(2529, 2535):
            wb.set_block(x, 49, z, "gray_wool" if z in (2529, 2534) else "white_concrete")
            wb.put_collapsible((x, 52, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
    #    Thin iron_bars corner posts ONLY at the 4 corners (leaves counter completely airy, transparent & readable as a checkpoint!)
    for cx, cz in [(-5281, 2529), (-5280, 2529), (-5281, 2534), (-5280, 2534)]:
        wb.set_block(cx, 50, cz, "iron_bars")
        wb.set_block(cx, 51, cz, "iron_bars")
    #    Low glass sneeze-guard strictly on west side (-5281, 50..51, 2531..2532); east counter wide open with equipment!
    for z in (2531, 2532):
        wb.set_block(-5281, 50, z, "gray_stained_glass")
        wb.set_block(-5281, 51, z, "gray_stained_glass")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5280, 50, 2530), desired_front="east", allow_tabletop=True, require_front_clear=False, group="lobby_decon")
    solver.try_place_exact("bi_ji_ben", (-5280, 50, 2532), desired_front="east", allow_tabletop=True, require_front_clear=False, group="lobby_decon")
    solver.try_place_exact("sfz_laoshishouyinji", (-5280, 50, 2533), desired_front="east", allow_tabletop=True, require_front_clear=False, group="lobby_decon")
    solver.try_place_exact("sfz_dakaideyiliaoxiang", (-5281, 50, 2533), desired_front="west", allow_tabletop=True, require_front_clear=False, group="lobby_decon")

    #    West Lobby Quarantine Security Post framing `nii_lab` Portal approach (NO bare 7x5m concrete slab!)
    #    Flanking biohazard drums & quarantine crate stations on BOTH north & south edges of the vault approach (Z=2539..2543 wide open!)
    solver.try_place_exact("du_yao_tong_1", (-5284, 49, 2537), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="lobby_quarantine")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5284, 49, 2538), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="lobby_quarantine")
    solver.try_place_exact("du_yao_tong_2", (-5284, 49, 2544), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="lobby_quarantine")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5283, 49, 2545), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="lobby_quarantine")
    #    South-east quarantine barricade & supply desk facing the vault lobby (-5281..-5278, Z=2544..2545)
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5281, 49, 2544), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="lobby_south_post")
    solver.try_place_exact("sfz_xiaowenjiangui", (-5280, 49, 2544), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="lobby_south_post")
    solver.try_place_exact("sfz_laoshishouyinji", (-5280, 50, 2544), desired_front="north", allow_tabletop=True, allow_in_reservation=True, require_front_clear=False, group="lobby_south_post")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5279, 49, 2544), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="lobby_south_post")
    solver.try_place_exact("sfz_lajitong", (-5278, 49, 2545), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="lobby_south_post")
    #    Overhead lamp directly highlighting nii_lab vault portal (-5283, 52, 2541 -> wait, cable is on -5283, put lamp at -5282, 52, 2541!)
    if wb.name((-5282, 52, 2541)) in AIR and wb.name((-5282, 53, 2541)) not in AIR:
        wb.place_prop("deng_1", (-5282, 52, 2541), "north", allow_floating=True, role="Свет портала nii_lab")

    for z in range(2529, 2545):
        if wb.name((-5282, 48, z)) == "minecraft:smooth_stone":
            wb.set_block(-5282, 48, z, "clay")
        if wb.name((-5279, 48, z)) == "minecraft:smooth_stone":
            wb.set_block(-5279, 48, z, "clay")
    for bz in (2528, 2536, 2544):
        for x in range(-5284, -5275):
            if wb.name((x, 52, bz)) in AIR and wb.name((x, 53, bz)) not in AIR:
                wb.put_collapsible((x, 52, bz), "chiseled_quartz_block", "down", (8, 8, 8, 8))

    # 6. Medbay Central Operating / Triage Island (X=-5261..-5254, Z=2538..2539) — clean hospital palette!
    wb.set_block(-5261, 49, 2538, "white_concrete")
    solver.try_place_exact("sfz_xiaowenjiangui", (-5261, 49, 2539), desired_front="west", require_front_clear=False, group="med_island")
    assert solver.try_place_exact("sfz_zhuozi_2", (-5260, 49, 2538), raw_facing="north", allow_in_reservation=True, require_front_clear=False, group="med_island")
    solver.try_place_exact("bi_ji_ben", (-5260, 50, 2538), desired_front="south", allow_tabletop=True, require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5261, 50, 2538), desired_front="south", allow_tabletop=True, require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_dakaideyiliaoxiang", (-5261, 50, 2539), desired_front="west", allow_tabletop=True, require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_dengzi", (-5260, 49, 2539), desired_front="north", require_front_clear=False, group="med_island")

    for z in (2538, 2539):
        wb.set_block(-5258, 49, z, "white_concrete")
        wb.set_block(-5258, 50, z, "gray_stained_glass")

    solver.try_place_exact("yi_hu_chuang_1", (-5256, 49, 2539), desired_front="south", require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_diaozhen_1", (-5257, 49, 2538), desired_front="east", require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_xiaowenjiangui", (-5254, 49, 2538), desired_front="east", require_front_clear=False, group="med_island")
    solver.try_place_exact("sfz_sanluoyaopin_2", (-5254, 50, 2538), desired_front="west", allow_tabletop=True, require_front_clear=False, group="med_island")

    # 7. Monolithic FramedBlocks transverse ceiling beams across Medbay
    for bx in (-5268, -5263, -5258, -5253, -5248):
        _remove_props_in_box(wb, bx, bx, 52, 52, 2533, 2545, ids={"deng_1"})
        for z in range(2533, 2546):
            cur = wb.name((bx, 52, z))
            if cur in AIR or cur == "framedblocks:framed_collapsible_block":
                depths = (8, 16, 16, 8) if z == 2533 else ((16, 8, 8, 16) if z == 2545 else (8, 8, 8, 8))
                wb.put_collapsible((bx, 52, z), "chiseled_quartz_block", "down", depths)

    _thin_ceiling_lamps(wb, -5270, -5246, 52, 2533, 2545, keep_pred=lambda p: p[0] in (-5266, -5256, -5250) and 2537 <= p[2] <= 2541)
    for lx in (-5260, -5255):
        if wb.name((lx, 52, 2539)) in AIR and wb.name((lx, 53, 2539)) not in AIR:
            wb.place_prop("deng_1", (lx, 52, 2539), "east", allow_floating=True, role="Хирургический свет")

    place_debris_for_theme(
        solver, "medbay",
        [(-5280, 49, 2527), (-5282, 49, 2537), (-5280, 49, 2542), (-5283, 49, 2543), (-5266, 49, 2543), (-5255, 49, 2540), (-5250, 49, 2535)],
        radius=2,
    )
    solver.close()


# =============================================================================
# SECTION 3: Central Hall 4B (`sec4b_central_hall`)
# =============================================================================
def build_sec3_central_hall_4b(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()

    solver.reserve_corridor(-5277, -5275, 49, 2426, 2460, height=3, label="4b_east_inner_aisle")
    solver.reserve_corridor(-5269, -5266, 49, 2426, 2456, height=3, label="4b_east_outer_aisle")
    solver.reserve_corridor(-5277, -5266, 49, 2442, 2446, height=3, label="4b_east_cross_lane")
    solver.reserve_corridor(-5297, -5277, 49, 2444, 2446, height=3, label="4b_south_main_lane")
    solver.reserve_corridor(-5297, -5277, 49, 2454, 2455, height=3, label="4b_south_rear_lane")
    solver.reserve_corridor(-5286, -5284, 49, 2442, 2445, height=3, label="4b_cube_doorway")

    # 1. FULL-SPAN CEILING TRUSS RIBS (Y=53 under Y=54 roof) & STRUCTURAL CONCRETE COLUMNS
    for bz in (2428, 2434, 2440, 2446, 2452, 2458):
        _remove_props_in_box(wb, -5312, -5266, 53, 53, bz, bz, ids={"deng_1"})
        for x in range(-5312, -5265):
            # Exact central cube shell is X=-5287..-5275, Z=2431..2443
            if -5287 <= x <= -5275 and 2431 <= bz <= 2443:
                continue
            if wb.name((x, 53, bz)) in AIR and wb.name((x, 54, bz)) not in AIR:
                wb.put_collapsible((x, 53, bz), "chiseled_quartz_block", "down", (8, 8, 8, 8))

    columns_4b = [
        (-5295, 2452), (-5281, 2452),
        (-5275, 2446), (-5275, 2458),
        (-5295, 2458), (-5281, 2458),
    ]
    for cx, cz in columns_4b:
        _remove_props_in_box(wb, cx, cx, 49, 53, cz, cz)
        wb.set_block(cx, 49, cz, "stone_bricks")
        for cy in (50, 51, 52):
            wb.set_block(cx, cy, cz, "gray_wool")
        wb.set_block(cx, 53, cz, "chiseled_quartz_block")
    if wb.name((-5296, 52, 2452)) == "raidpack:bunker_cable":
        wb.set_block(-5296, 52, 2452, "air")

    # 2. REBUILD CENTRAL CUBE (EXACT SHELL: X=-5287..-5275, Z=2431..2443, TRUE CENTER: (-5281, 2437), SOUTH DOORWAY: X=-5282..-5280, Z=2443)!
    #    A) Replace noisy black_concrete across FULL cube perimeter (-5287..-5275, 49..53, 2431..2443) with clean Soviet industrial concrete!
    for x in range(-5287, -5274):
        for y in range(49, 54):
            for z in range(2431, 2444):
                if wb.name((x, y, z)) == "minecraft:black_concrete":
                    wb.set_block(x, y, z, "stone_bricks" if y == 49 else ("chiseled_quartz_block" if y >= 52 else "gray_wool"))
    #    B) Unify ALL patchy floor blocks across cube & apron (-5288..-5274, Y=48, Z=2430..2444) into clean smooth_stone + centered andesite pad!
    for x in range(-5288, -5274):
        for z in range(2430, 2445):
            f = wb.name((x, 48, z))
            if f in (
                "minecraft:cyan_stained_glass", "minecraft:emerald_ore", "minecraft:orange_concrete",
                "minecraft:black_concrete", "minecraft:nether_bricks", "minecraft:redstone_ore", "minecraft:iron_trapdoor",
            ):
                in_core_pad = (-5283 <= x <= -5279 and 2435 <= z <= 2439)
                wb.set_block(x, 48, z, "andesite" if in_core_pad else "smooth_stone")
    #    C) Guarantee clean 3x3 south doorway at X=-5282..-5280, Z=2443 (Y=49..51 air, Y=48 smooth_stone) & clear ALL old fountain blocks inside cube!
    for x in (-5282, -5281, -5280):
        wb.set_block(x, 48, 2443, "smooth_stone")
        for y in (49, 50, 51):
            wb.set_block(x, y, 2443, "air")
    for x in range(-5286, -5275):
        for y in range(49, 53):
            for z in range(2432, 2443):
                n = wb.name((x, y, z))
                if n not in AIR:
                    wb.set_block(x, y, z, "air")
    _remove_props_in_box(wb, -5286, -5276, 49, 52, 2432, 2442)
    #       Also clear old stray barrels immediately outside east wall (-5274, Z=2435..2439) so east aisle is clean
    _remove_props_in_box(wb, -5274, -5274, 49, 50, 2434, 2440)

    #    D) Iconic Soviet "Emitter-4B" Industrial Containment Reactor CENTERED at (-5281, 49..52, 2437) (X=-5282..-5280, Z=2436..2438):
    #       Leaves huge 3-4m GREEN circular walk loop all around inside the 11x11m cube (0 pinches, 0 UNCOVERED_CEILING_FRAME)!
    for x in range(-5282, -5279):
        for z in range(2436, 2439):
            is_corner = (x in (-5282, -5280)) and (z in (2436, 2438))
            is_center = (x == -5281 and z == 2437)
            if is_corner:
                wb.put_collapsible((x, 49, z), "gray_wool", "up", (8, 8, 8, 8))
                wb.set_block(x, 50, z, "iron_bars")
                wb.set_block(x, 51, z, "iron_bars")
                wb.set_block(x, 52, z, "gray_wool")
            elif is_center:
                wb.set_block(x, 49, z, "iron_block")
                wb.set_block(x, 50, z, "redstone_ore")
                wb.set_block(x, 51, z, "redstone_ore")
                wb.set_block(x, 52, z, "iron_block")
            else:
                wb.set_block(x, 49, z, "stone_bricks")
                wb.set_block(x, 50, z, "gray_stained_glass")
                wb.set_block(x, 51, z, "gray_stained_glass")
                wb.set_block(x, 52, z, "chiseled_quartz_block")
    #       Scientific analyzer banks & control desk FLUSH against inner cube walls (clearly visible left, right & behind core in Row 1!)
    solver.try_place_exact("yao_xiang_4", (-5281, 49, 2432), desired_front="south", group="4b_cube_core")
    solver.try_place_exact("yao_xiang_2", (-5278, 49, 2432), desired_front="south", group="4b_cube_core")
    solver.try_place_exact("sfz_fadianji", (-5285, 49, 2432), desired_front="south", group="4b_cube_core")
    solver.try_place_exact("dian_xiang_6", (-5286, 49, 2437), desired_front="east", group="4b_cube_core")
    solver.try_place_exact("dian_xiang_6", (-5276, 49, 2437), desired_front="west", group="4b_cube_core")
    solver.try_place_exact("sfz_gongjuxiang", (-5286, 49, 2440), desired_front="east", require_front_clear=False, group="4b_cube_core")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5276, 49, 2440), desired_front="west", require_front_clear=False, group="4b_cube_core")
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4", "sfz_laji_5"], (-5285, 49, 2440), radius=2, seed=44)
    solver.place_floor_clutter_cluster(["sfz_wenjian_36", "sfz_laji_4"], (-5277, 49, 2440), radius=2, seed=48)
    #       Ensure solid ceiling deck at Y=53 above the 3 converging cable rays & lamps inside the cube!
    for z in range(2432, 2442):
        wb.set_block(-5281, 53, z, "stone_bricks")
    for x in range(-5286, -5275):
        wb.set_block(x, 53, 2437, "stone_bricks")
    #       Visible continuous overhead bunker_cable feeds converging into Emitter-4B collector from north, west & east (solid roof at Y=53!)
    wb.route_bunker_cable((-5281, 52, 2432), (-5281, 52, 2435), mount="ceiling")
    wb.route_bunker_cable((-5286, 52, 2437), (-5283, 52, 2437), mount="ceiling")
    wb.route_bunker_cable((-5279, 52, 2437), (-5276, 52, 2437), mount="ceiling")
    #       Dramatic dual focal lamps illuminating the glass containment reactor & consoles
    for lx, lz in [(-5281, 2440), (-5281, 2434), (-5284, 2437), (-5278, 2437)]:
        if wb.name((lx, 52, lz)) in AIR and wb.name((lx, 53, lz)) not in AIR:
            wb.place_prop("deng_1", (lx, 52, lz), "east", allow_floating=True, role="Свет ядра 4Б")

    # 3. Rotate 2 backwards cabinets, flush 3-unit SW bank, remove concrete sewer pipes, & furnish center of NW Observation Room!
    for pos in [(-5301, 49, 2435), (-5306, 49, 2452), (-5307, 49, 2456)]:
        wb.remove_zcraft_prop(pos)
    assert solver.try_place_exact("sfz_wenjiangui", (-5301, 49, 2435), desired_front="east", group="4b_nw_fix")
    assert solver.try_place_exact("sfz_baoxiangui", (-5306, 49, 2451), desired_front="east", group="4b_sw_fix")
    assert solver.try_place_exact("sfz_wenjiangui", (-5306, 49, 2452), desired_front="east", group="4b_sw_fix")
    assert solver.try_place_exact("sfz_xiaowenjiangui", (-5306, 49, 2453), desired_front="east", group="4b_sw_fix")
    solver.try_place_exact("dian_xiang_5", (-5307, 49, 2456), desired_front="east", group="4b_sw_fix")
    solver.try_place_exact("sfz_gongjuxiang", (-5306, 49, 2456), desired_front="east", require_front_clear=False, group="4b_sw_fix")
    #    Furnish empty center of NW Observation Room (-5303, 49, 2437) with briefing table + laptop + stools + papers!
    if solver.try_place_exact("sfz_zhuozi_2", (-5303, 49, 2437), raw_facing="north", require_front_clear=False, group="4b_nw_center"):
        solver.try_place_exact("bi_ji_ben", (-5303, 50, 2437), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_nw_center")
        solver.try_place_exact("sfz_dengzi", (-5303, 49, 2438), desired_front="north", require_front_clear=False, group="4b_nw_center")
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-5302, 49, 2436), radius=2, seed=55)

    #    Remove old flat divider & stray east rack
    _remove_props_in_box(wb, -5298, -5280, 49, 52, 2451, 2455)
    _remove_props_in_box(wb, -5274, -5268, 49, 52, 2446, 2457)
    wb.fill(-5294, -5282, 49, 52, 2451, 2454, "air")

    # 4. East Gallery — 3 Industrial Islands (KILLS 7x7 NE EMPTY_CENTER_HALL at -5271, 49, 2429 -> 0 dancefloors!)
    #    A) NE Power & Supply Island (X=-5273..-5270, Z=2427..2429) — kills NE empty corner!
    solver.try_place_exact("sfz_fadianji", (-5272, 49, 2428), desired_front="west", allow_in_reservation=True, require_front_clear=False, group="4b_ne_island")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5271, 49, 2428), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="4b_ne_island")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5272, 49, 2429), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="4b_ne_island")
    solver.try_place_exact("sfz_youtong", (-5271, 49, 2429), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="4b_ne_island")
    solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_gongjuxiang", "sfz_laji_4"], (-5270, 49, 2427), radius=2, seed=63)

    #    B) East-North Generator & Switchboard Island (X=-5273..-5270, Z=2433..2440) — cohesive gray stone_bricks/gray_wool (NO pink-beige magenta_wool!)
    for z in range(2433, 2441):
        for x in (-5272, -5271):
            wb.set_block(x, 49, z, "stone_bricks")
            wb.set_block(x, 50, z, "gray_wool")
            wb.put_collapsible((x, 51, z), "chiseled_quartz_block", "up", (6, 6, 6, 6))
    for pid, z in [("dian_xiang_6", 2434), ("yao_xiang_2", 2437), ("dian_xiang_6", 2439)]:
        solver.try_place_exact(pid, (-5273, 49, z), desired_front="west", group="4b_east_north_island")
    for pid, z in [("sfz_fadianji", 2434), ("dian_xiang_5", 2437), ("sfz_fadianji", 2439)]:
        solver.try_place_exact(pid, (-5270, 49, z), desired_front="east", group="4b_east_north_island")
    #    Visible continuous wall bunker_cable run clamped along solid upper fascia beam of Cube East Wall (X=-5275, Y=52 -> Z=2432..2442)!
    wb.route_bunker_cable((-5274, 52, 2432), (-5274, 52, 2442), mount="wall_west")

    #    North Gallery tactical equipment stations (breaks bare ~4x14m north corridor!)
    solver.try_place_exact("sfz_cangkuxiangzi", (-5286, 49, 2425), desired_front="south", require_front_clear=False, group="4b_north_gallery")
    solver.try_place_exact("sfz_youtong", (-5285, 49, 2425), desired_front="south", require_front_clear=False, group="4b_north_gallery")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5280, 49, 2425), desired_front="south", require_front_clear=False, group="4b_north_gallery")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5279, 49, 2425), desired_front="south", require_front_clear=False, group="4b_north_gallery")

    #    C) East-South Cargo & Transformer Island (X=-5273..-5270, Z=2448..2455) — textured stone_bricks base (no cobbled polished_andesite!)
    for x in (-5272, -5271):
        for z in range(2448, 2455):
            wb.set_block(x, 49, z, "stone_bricks")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5272, 50, 2449), desired_front="west", allow_tabletop=True, require_front_clear=False, group="4b_east_south_island")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5271, 50, 2451), desired_front="east", allow_tabletop=True, require_front_clear=False, group="4b_east_south_island")
    solver.try_place_exact("sfz_gongjuxiang", (-5272, 50, 2453), desired_front="west", allow_tabletop=True, require_front_clear=False, group="4b_east_south_island")
    solver.try_place_exact("sfz_youtong", (-5273, 49, 2448), desired_front="west", require_front_clear=False, group="4b_east_south_island")
    solver.try_place_exact("sfz_youtong", (-5273, 49, 2454), desired_front="west", require_front_clear=False, group="4b_east_south_island")
    solver.try_place_exact("dian_xiang_5", (-5270, 49, 2450), desired_front="east", group="4b_east_south_island")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5270, 49, 2453), desired_front="east", require_front_clear=False, group="4b_east_south_island")
    for z in range(2427, 2458):
        if wb.name((-5275, 48, z)) == "minecraft:smooth_stone":
            wb.set_block(-5275, 48, z, "clay")
    for x in range(-5302, -5274):
        if wb.name((x, 48, 2446)) == "minecraft:smooth_stone":
            wb.set_block(x, 48, 2446, "clay")

    # 5. Grounded South Observation Post (between concrete columns -5295 & -5281, Z=2452)
    for x in (-5294, -5289, -5288, -5287, -5282):
        wb.set_block(x, 49, 2452, "gray_wool" if x == -5288 else "stone_bricks")
    assert solver.try_place_exact("sfz_zmzhuozi", (-5292, 49, 2452), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="4b_obs_post")
    assert solver.try_place_exact("sfz_zmzhuozi", (-5285, 49, 2452), desired_front="south", allow_in_reservation=True, require_front_clear=False, group="4b_obs_post")
    solver.try_place_exact("bi_ji_ben", (-5292, 50, 2452), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_obs_post")
    solver.try_place_exact("bi_ji_ben", (-5285, 50, 2452), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_obs_post")
    solver.try_place_exact("sfz_laoshishouyinji", (-5288, 50, 2452), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_obs_post")
    solver.try_place_exact("sfz_gongjuxiang", (-5282, 50, 2452), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_obs_post")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5294, 50, 2452), desired_front="south", allow_tabletop=True, require_front_clear=False, group="4b_obs_post")
    for x in (-5292, -5285):
        solver.try_place_exact("sfz_dengzi", (x, 49, 2453), desired_front="north", require_front_clear=False, group="4b_obs_post")

    # 6. Tactical Combat Cover & Equipment Islands (0 EMPTY_CENTER_HALL!)
    solver.try_place_exact("sfz_xiaowenjiangui", (-5281, 49, 2448), desired_front="west", allow_in_reservation=True, require_front_clear=False, group="4b_center_cover")
    solver.try_place_exact("sfz_laoshishouyinji", (-5281, 50, 2448), desired_front="west", allow_tabletop=True, allow_in_reservation=True, require_front_clear=False, group="4b_center_cover")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5282, 49, 2448), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="4b_center_cover")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5280, 49, 2448), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="4b_center_cover")

    solver.try_place_exact("sfz_xiaowenjiangui", (-5293, 49, 2447), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="4b_mid_cart")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5293, 50, 2447), desired_front="east", allow_tabletop=True, allow_in_reservation=True, require_front_clear=False, group="4b_mid_cart")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5294, 49, 2447), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="4b_mid_cart")

    for x in (-5290, -5289, -5288, -5285, -5284):
        solver.try_place_exact("sfz_xiao_sha_qiang", (x, 49, 2458), desired_front="south", require_front_clear=False, group="4b_barricade_s")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5283, 49, 2458), desired_front="north", require_front_clear=False, group="4b_barricade_s")
    solver.try_place_exact("sfz_youtong", (-5291, 49, 2458), desired_front="south", require_front_clear=False, group="4b_barricade_s")

    solver.try_place_exact("sfz_xiaowenjiangui", (-5300, 49, 2448), desired_front="east", require_front_clear=False, group="4b_sw_island")
    solver.try_place_exact("sfz_gongjuxiang", (-5300, 50, 2448), desired_front="east", allow_tabletop=True, require_front_clear=False, group="4b_sw_island")
    solver.try_place_exact("sfz_wuqimuxiang", (-5299, 49, 2447), desired_front="north", require_front_clear=False, group="4b_sw_island")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5301, 49, 2448), desired_front="west", require_front_clear=False, group="4b_sw_island")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5299, 49, 2457), desired_front="north", require_front_clear=False, group="4b_barricade_sw")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5298, 49, 2458), desired_front="south", require_front_clear=False, group="4b_barricade_sw")
    solver.try_place_exact("sfz_youtong", (-5272, 49, 2459), desired_front="north", require_front_clear=False, group="4b_se_cover")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5271, 49, 2459), desired_front="north", require_front_clear=False, group="4b_se_cover")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5277, 49, 2451), desired_front="west", allow_in_reservation=True, require_front_clear=False, group="4b_east_cover")
    solver.try_place_exact("sfz_youtong", (-5277, 49, 2450), desired_front="west", allow_in_reservation=True, require_front_clear=False, group="4b_east_cover")
    #    Low mid-east equipment trolley & sandbag cover at (-5272..-5271, 49, 2444) — KILLS the last 7x7 EMPTY_CENTER_HALL in 4B while keeping >=2.5m aisles!
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5272, 49, 2444), desired_front="west", allow_in_reservation=True, require_front_clear=False, group="4b_mid_east_cover")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5271, 49, 2444), desired_front="east", allow_in_reservation=True, require_front_clear=False, group="4b_mid_east_cover")
    solver.try_place_exact("sfz_gongjuxiang", (-5271, 49, 2443), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="4b_mid_east_cover")

    # 7. Rich lived-in floor debris & overhead cables across North, East & South 4B galleries!
    _thin_ceiling_lamps(wb, -5312, -5266, 53, 2426, 2461, keep_pred=lambda p: (p[0] + p[2]) % 11 < 6)
    #    Overhead ceiling bunker_cable trunk along north corridor (-5294..-5270, 53, 2426) — skips rib axes if needed, 2426 is clean between ribs!
    wb.route_bunker_cable((-5294, 53, 2426), (-5270, 53, 2426), mount="ceiling")
    place_debris_for_theme(
        solver, "industrial",
        [
            (-5286, 49, 2460), (-5289, 49, 2460), (-5282, 49, 2460), (-5285, 49, 2459),
            (-5296, 49, 2456), (-5284, 49, 2448), (-5274, 49, 2444), (-5274, 49, 2455),
            (-5299, 49, 2449), (-5304, 49, 2454), (-5276, 49, 2459), (-5272, 49, 2431),
            (-5288, 49, 2427), (-5280, 49, 2427), (-5268, 49, 2436), (-5268, 49, 2444),
        ],
        radius=2,
    )
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_shuipinglaji", "sfz_dishangguantou_1", "sfz_lajidai"], (-5285, 49, 2460), radius=2, seed=88)
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_dishangdeqiyoutong"], (-5268, 49, 2440), radius=2, seed=94)
    #    Extra foreground clutter directly visible in East Gallery (Row 2) & South Center (Row 3)!
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_wenjian_33"], (-5274, 49, 2431), radius=2, seed=97)
    solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_shuipinglaji", "sfz_wenjian_36"], (-5286, 49, 2455), radius=2, seed=99)
    solver.close()


# =============================================================================
# SECTION 4: Upper Lab (`sec1_upper_lab`)
# =============================================================================
def build_sec4_upper_lab(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()
    solver.reserve_corridor(-5191, -5155, 62, 2354, 2358, height=3, label="sec1_main_axis")
    solver.reserve_corridor(-5173, -5169, 62, 2344, 2348, height=3, label="sec1_archive_approach")
    solver.reserve_corridor(-5173, -5168, 62, 2366, 2370, height=3, label="sec1_south_doorway")
    solver.reserve_corridor(-5149, -5148, 64, 2327, 2374, height=3, label="sec1_east_corridor_center")

    # 1. Widen 1-block west entrance bottleneck (-5188, Z=2355..2357) into clean 3x3 concrete portal
    for z in (2355, 2356, 2357):
        for y in (62, 63, 64):
            wb.set_block(-5188, y, z, "air")
        wb.put_collapsible((-5188, 65, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
    for z in (2354, 2358):
        wb.set_block(-5188, 62, z, "magenta_wool")
        for y in (63, 64, 65):
            wb.set_block(-5188, y, z, "gray_wool")
    #    Subtle debris flanking west portal edges (not blocking 3m center!)
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-5187, 62, 2354), radius=1, seed=19)
    solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_laji_5"], (-5187, 62, 2358), radius=1, seed=23)

    # 2. P0: Remove banned vanilla sea_lantern at bottom of central sump (-5176, 55, 2356)
    if wb.name((-5176, 55, 2356)) == "minecraft:sea_lantern":
        wb.set_block(-5176, 55, 2356, "andesite")

    # 3. P0: Rotate backwards cabinet, fix 3 clipping props, chair, remove concrete sewer pipes & LAST WHITE HOTEL LAMP in South Room!
    for pos in [(-5166, 62, 2376), (-5175, 62, 2369), (-5166, 62, 2343), (-5164, 62, 2362), (-5184, 62, 2346), (-5159, 62, 2362), (-5165, 63, 2370)]:
        wb.remove_zcraft_prop(pos)
    assert solver.try_place_exact("sfz_wenjiangui", (-5166, 62, 2376), desired_front="north", group="sec1_p0_fix")
    solver.try_place_exact("du_yao_tong_1", (-5174, 62, 2369), desired_front="east", require_front_clear=False, group="sec1_p0_fix")
    solver.try_place_exact("sfz_peijianxiang", (-5166, 62, 2342), desired_front="west", require_front_clear=False, group="sec1_p0_fix")
    solver.try_place_exact("gong_zuo_tai_1", (-5164, 62, 2362), desired_front="east", group="sec1_p0_fix")
    solver.try_place_exact("sfz_dengzi", (-5184, 62, 2346), desired_front="north", require_front_clear=False, group="sec1_p0_fix")
    solver.try_place_exact("yao_xiang_2", (-5159, 62, 2362), desired_front="west", group="sec1_p0_fix")
    # Replace blinding-white hotel table lamp (-5165, 63, 2370) in South Room with rugged field radio!
    solver.try_place_exact("sfz_laoshishouyinji", (-5165, 63, 2370), desired_front="west", allow_tabletop=True, require_front_clear=False, group="sec1_p0_fix")

    # 4. Clean ALL checkerboard floor noise in main hall (Y=61) AND 55m east corridor (Y=63)
    for x in range(-5191, -5150):
        for z in range(2335, 2378):
            cur = wb.name((x, 61, z))
            if cur in ("minecraft:netherrack", "minecraft:stone", "minecraft:clay", "minecraft:cobblestone"):
                near_sump = (-5179 <= x <= -5173) and (2353 <= z <= 2359)
                wb.set_block(x, 61, z, "clay" if near_sump else "smooth_stone")
    for x in range(-5150, -5146):
        for z in range(2326, 2376):
            cur = wb.name((x, 63, z))
            if cur in ("minecraft:clay", "minecraft:netherrack", "minecraft:stone", "minecraft:cobblestone"):
                wb.set_block(x, 63, z, "smooth_stone")

    # 5. Softened `nii_archive` portal (DOOR ITSELF 100% UNTOUCHED!) + approach props
    if wb.name((-5171, 64, 2344)) == "minecraft:emerald_ore":
        wb.set_block(-5171, 64, 2344, "gray_wool")
    for x in (-5172, -5170):
        for y in (62, 63, 64):
            if wb.name((x, y, 2344)) == "minecraft:black_concrete":
                wb.set_block(x, y, 2344, "magenta_wool" if y == 62 else "gray_wool")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5174, 62, 2345), desired_front="south", require_front_clear=False, group="sec1_archive_approach")
    solver.try_place_exact("sfz_gongjuxiang", (-5169, 62, 2345), desired_front="south", require_front_clear=False, group="sec1_archive_approach")
    solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_wenjian_36", "sfz_laji_4"], (-5172, 62, 2346), radius=2, seed=91)

    # 6. Restrain zebra pillars + vertical extractor hood over central sump
    for px, pz in [
        (-5180, 2352), (-5179, 2352), (-5180, 2353),
        (-5173, 2352), (-5172, 2352), (-5172, 2353),
        (-5180, 2359), (-5180, 2360), (-5179, 2360),
        (-5172, 2359), (-5173, 2360), (-5172, 2360),
    ]:
        if wb.name((px, 62, pz)) == "minecraft:black_concrete":
            wb.set_block(px, 62, pz, "magenta_wool")
        if wb.name((px, 66, pz)) == "minecraft:black_concrete":
            wb.set_block(px, 66, pz, "chiseled_quartz_block")

    _remove_props_in_box(wb, -5178, -5174, 65, 66, 2354, 2358, ids={"deng_1"})
    for x in range(-5177, -5174):
        for z in range(2355, 2358):
            is_corner = (x in (-5177, -5175) and z in (2355, 2357))
            is_edge = (x in (-5177, -5175) or z in (2355, 2357))
            wb.set_block(x, 66, z, "gray_wool" if is_edge else "stone_bricks")
            if is_corner:
                wb.set_block(x, 65, z, "iron_bars")
    wb.place_prop("deng_1", (-5176, 65, 2356), "east", allow_floating=True, role="Свет вытяжного купола")

    # 7. Main hall lab islands (using real ZCraft cabinets/desks & stone_bricks — NO cobbled polished_andesite!)
    _remove_props_in_box(wb, -5185, -5183, 62, 63, 2351, 2352)
    solver.try_place_exact("sfz_xiaowenjiangui", (-5185, 62, 2352), desired_front="west", require_front_clear=False, group="sec1_nw_island")
    assert solver.try_place_exact("sfz_zhuozi_2", (-5184, 62, 2352), raw_facing="north", allow_in_reservation=True, require_front_clear=False, group="sec1_nw_island")
    solver.try_place_exact("bi_ji_ben", (-5184, 63, 2352), desired_front="north", allow_tabletop=True, require_front_clear=False, group="sec1_nw_island")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5185, 63, 2352), desired_front="south", allow_tabletop=True, require_front_clear=False, group="sec1_nw_island")
    solver.try_place_exact("sfz_dengzi", (-5184, 62, 2351), desired_front="south", require_front_clear=False, group="sec1_nw_island")

    for x in (-5185, -5184, -5183):
        wb.set_block(x, 62, 2360, "gray_wool" if x == -5185 else "stone_bricks")
    solver.try_place_exact("sfz_laoshishouyinji", (-5184, 63, 2360), desired_front="north", allow_tabletop=True, require_front_clear=False, group="sec1_sw_island")
    solver.try_place_exact("sfz_gongjuxiang", (-5183, 63, 2360), desired_front="north", allow_tabletop=True, require_front_clear=False, group="sec1_sw_island")
    solver.try_place_exact("du_yao_tong_2", (-5185, 62, 2361), desired_front="east", require_front_clear=False, group="sec1_sw_island")

    solver.try_place_exact("sfz_xiaowenjiangui", (-5162, 62, 2353), desired_front="west", require_front_clear=False, group="sec1_east_island")
    solver.try_place_exact("sfz_laoshishouyinji", (-5162, 63, 2353), desired_front="west", allow_tabletop=True, require_front_clear=False, group="sec1_east_island")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5161, 62, 2353), desired_front="west", require_front_clear=False, group="sec1_east_island")
    solver.try_place_exact("sfz_xiaowenjiangui", (-5162, 62, 2359), desired_front="west", require_front_clear=False, group="sec1_east_island")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5162, 63, 2359), desired_front="west", allow_tabletop=True, require_front_clear=False, group="sec1_east_island")
    solver.try_place_exact("du_yao_tong_2", (-5161, 62, 2359), desired_front="west", require_front_clear=False, group="sec1_east_island")

    # 8. BREAK 55M DARK EAST CORRIDOR: Concrete Structural Bulkhead Portals + Rhythmic Lamps Every 10m + Grouped Zig-Zag Combat Cover!
    for bz in (2333, 2343, 2353, 2363, 2371):
        _remove_props_in_box(wb, -5150, -5147, 67, 67, bz, bz, ids={"deng_1"})
        # Structural concrete wall pilasters on solid flanking walls + full overhead bulkhead arch (headroom 3m!)
        for px in (-5151, -5146):
            if wb.name((px, 65, bz)) not in AIR:
                wb.set_block(px, 64, bz, "magenta_wool")
                for py in (65, 66, 67):
                    wb.set_block(px, py, bz, "gray_wool")
        for x in range(-5150, -5146):
            if wb.name((x, 67, bz)) in AIR and wb.name((x, 68, bz)) not in AIR:
                w_solid = wb.name((x - 1, 67, bz)) not in AIR
                e_solid = wb.name((x + 1, 67, bz)) not in AIR
                depths = (16, 8, 8, 16) if (x == -5150 and w_solid) else ((8, 16, 16, 8) if (x == -5147 and e_solid) else (8, 8, 8, 8))
                wb.put_collapsible((x, 67, bz), "chiseled_quartz_block", "down", depths)
        # Subtle floor expansion seam under each bulkhead arch
        for x in range(-5150, -5146):
            if wb.name((x, 63, bz)) == "minecraft:smooth_stone":
                wb.set_block(x, 63, bz, "clay")
    #    Guarantee rhythmic industrial ceiling lamps every 10m centered in the bays so the middle NEVER falls into a dark void!
    _remove_props_in_box(wb, -5150, -5147, 67, 67, 2328, 2373, ids={"deng_1"})
    for lz in (2330, 2338, 2348, 2358, 2367):
        if wb.name((-5148, 67, lz)) in AIR and wb.name((-5148, 68, lz)) not in AIR:
            wb.place_prop("deng_1", (-5148, 67, lz), "north", allow_floating=True, role="Свет восточного коридора")
    #    Grouped zig-zag combat cover clusters every ~8-9m (crate + sandbags + barrel + debris!)
    staggered_cover = [
        ("sfz_xiao_sha_qiang", -5150, 2335, "south"),
        ("sfz_cangkuxiangzi", -5150, 2336, "east"),
        ("sfz_youtong", -5150, 2337, "east"),
        ("sfz_youtong", -5147, 2344, "west"),
        ("sfz_xiao_sha_qiang", -5147, 2345, "north"),
        ("sfz_cangkuxiangzi", -5147, 2346, "west"),
        ("sfz_duidiewuqimuxiang", -5150, 2350, "east"),
        ("sfz_xiao_sha_qiang", -5150, 2351, "south"),
        ("sfz_xiao_sha_qiang", -5147, 2359, "south"),
        ("sfz_cangkuxiangzi", -5147, 2360, "west"),
        ("sfz_youtong", -5147, 2361, "west"),
        ("sfz_youtong", -5150, 2365, "east"),
        ("sfz_xiao_sha_qiang", -5150, 2366, "north"),
        ("sfz_cangkuxiangzi", -5150, 2367, "east"),
    ]
    for pid, cx, cz, front in staggered_cover:
        solver.try_place_exact(pid, (cx, 64, cz), desired_front=front, require_front_clear=False, group="sec1_east_corr_cover")
    place_debris_for_theme(solver, "industrial", [(-5149, 64, 2336), (-5148, 64, 2345), (-5149, 64, 2351), (-5148, 64, 2360), (-5149, 64, 2366)], radius=1)

    place_debris_for_theme(
        solver, "office",
        [(-5184, 62, 2353), (-5183, 62, 2361), (-5174, 62, 2351), (-5168, 62, 2362)],
        radius=2,
    )
    solver.close()


# =============================================================================
# SECTION 5: Far South & Spiral Shaft (`sec7_far_south`)
# =============================================================================
def build_sec5_far_south(wb: StudioWorkbench) -> None:
    solver = wb.create_solver()
    solver.reserve_corridor(-5273, -5270, 49, 2580, 2587, height=3, label="sec7_west_entry")
    solver.reserve_corridor(-5270, -5256, 49, 2585, 2587, height=3, label="sec7_main_south_lane")
    solver.reserve_corridor(-5258, -5232, 49, 2585, 2587, height=3, label="sec7_east_tunnel_lane")
    solver.reserve_corridor(-5233, -5223, 49, 2586, 2597, height=3, label="sec7_curve_lane")
    # STRICTLY RESERVE ENTIRE SE DIAGONAL TUNNEL & SPIRAL ENTRY so ZERO clutter can EVER block navigation!
    solver.reserve_corridor(-5227, -5214, 49, 2597, 2612, height=3, label="sec7_se_tunnel_and_spiral")

    # 1. UNIFY CENTRAL ARCH-BULKHEAD (X=-5250..-5247, Row 2) — banish black_concrete/cobblestone/red-glass material soup!
    for x in range(-5256, -5251):
        if wb.name((x, 52, 2585)) == "framedblocks:framed_collapsible_block":
            wb.put_collapsible((x, 52, 2585), "chiseled_quartz_block", "down", (8, 16, 16, 8))
    for x in (-5249, -5248, -5247):
        for y in (49, 50, 51, 52):
            for z in range(2583, 2590):
                cur = wb.name((x, y, z))
                if cur == "minecraft:black_concrete":
                    wb.set_block(x, y, z, "magenta_wool" if y == 49 else ("chiseled_quartz_block" if y == 52 else "gray_wool"))
                elif cur in ("minecraft:red_stained_glass", "minecraft:orange_stained_glass"):
                    wb.set_block(x, y, z, "gray_wool")
                elif cur == "framedblocks:framed_collapsible_block" and y == 52:
                    wb.put_collapsible((x, y, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
    #    Replace stray vertical cobblestone/andesite strip directly west of the arch (-5250, 49..52, 2583..2584)
    for y in (49, 50, 51, 52):
        for z in (2583, 2584):
            if wb.name((-5250, y, z)) in ("minecraft:cobblestone", "minecraft:andesite", "minecraft:stone"):
                wb.set_block(-5250, y, z, "magenta_wool" if y == 49 else "stone_bricks")

    # 2. P0: Fix 3 detached floating bunker_cable -> solid ceiling tray Y=52
    for x in range(-5254, -5249):
        if wb.name((x, 51, 2588)) == "raidpack:bunker_cable":
            wb.set_block(x, 51, 2588, "air")
    wb.route_bunker_cable((-5254, 52, 2588), (-5250, 52, 2588), mount="ceiling")

    # 3. P0: Rotate 2 backwards props + remove stray thin panel, hotel lamp, Chinese food-box crate (-5233,49,2592) & random red brick patch!
    for pos in [(-5264, 49, 2572), (-5242, 49, 2589), (-5266, 49, 2572), (-5270, 50, 2574), (-5233, 49, 2592)]:
        wb.remove_zcraft_prop(pos)
    assert solver.try_place_exact("sfz_wenjiangui", (-5264, 49, 2572), desired_front="south", group="sec7_p0_fix")
    assert solver.try_place_exact("sfz_wuqibaoxianxiang", (-5242, 49, 2589), desired_front="north", group="sec7_p0_fix")
    solver.try_place_exact("sfz_laoshishouyinji", (-5270, 50, 2574), desired_front="east", allow_tabletop=True, require_front_clear=False, group="sec7_p0_fix")
    solver.try_place_exact("sfz_wuqimuxiang", (-5233, 49, 2592), desired_front="north", allow_in_reservation=True, require_front_clear=False, group="sec7_p0_fix")
    for x in range(-5246, -5230):
        for y in (49, 50, 51, 52):
            for z in (2582, 2590, 2591):
                if wb.name((x, y, z)) == "minecraft:bricks":
                    wb.set_block(x, y, z, "stone_bricks")

    # 4. P1: Replace crude lego barricade + build AAA NW checkpoint
    wb.fill(-5241, -5240, 49, 50, 2584, 2585, "air")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5241, 49, 2584), desired_front="west", require_front_clear=False, group="sec7_barricade")
    solver.try_place_exact("sfz_wuqimuxiang", (-5240, 49, 2584), desired_front="south", require_front_clear=False, group="sec7_barricade")

    wb.set_block(-5266, 49, 2583, "gray_wool")
    wb.set_block(-5265, 49, 2583, "stone_bricks")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5266, 50, 2583), desired_front="south", allow_tabletop=True, require_front_clear=False, group="sec7_checkpoint")
    solver.try_place_exact("sfz_gongjuxiang", (-5265, 50, 2583), desired_front="south", allow_tabletop=True, require_front_clear=False, group="sec7_checkpoint")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5267, 49, 2583), desired_front="west", require_front_clear=False, group="sec7_checkpoint")
    solver.try_place_exact("sfz_xiao_sha_qiang", (-5264, 49, 2583), desired_front="south", require_front_clear=False, group="sec7_checkpoint")
    solver.try_place_exact("sfz_youtong", (-5268, 49, 2582), desired_front="west", require_front_clear=False, group="sec7_checkpoint")
    solver.try_place_exact("sfz_cangkuxiangzi", (-5263, 49, 2582), desired_front="east", require_front_clear=False, group="sec7_checkpoint")

    # 5. CRITICAL FIX: WIDEN SE CURVING TUNNEL (Z=2598..2606) TO >=3m ORTHOGONAL WIDTH & GUARANTEE CONTINUOUS GREEN ROUTE TO SPIRAL STAIRS!
    #    Clear any stray props in diagonal throat AND carve 1 extra block on outer curve so orthogonal width >= 3 everywhere!
    _remove_props_in_box(wb, -5225, -5216, 49, 51, 2598, 2606)
    widen_cells = [
        (-5222, 2598), (-5221, 2599), (-5220, 2600), (-5219, 2601),
        (-5218, 2602), (-5217, 2603), (-5216, 2604), (-5215, 2605),
    ]
    for wx, wz in widen_cells:
        wb.set_block(wx, 48, wz, "smooth_stone")
        for wy in (49, 50, 51, 52):
            wb.set_block(wx, wy, wz, "air")
        wb.set_block(wx, 53, wz, "stone_bricks")

    #    Overhead structural ribs in tunnel approach
    for rx in (-5237, -5232, -5227):
        for z in range(2584, 2592):
            if wb.name((rx, 52, z)) in AIR and wb.name((rx, 53, z)) not in AIR:
                wb.put_collapsible((rx, 52, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))

    #    Unify walls & clad exposed raw stone/dirt/nether_bricks along SE tunnel & spiral shaft
    for x in range(-5228, -5212):
        for y in range(49, 56):
            for z in range(2594, 2616):
                cur = wb.name((x, y, z))
                if cur not in ("minecraft:stone", "minecraft:dirt", "minecraft:andesite", "minecraft:nether_bricks", "minecraft:chiseled_quartz_block"):
                    continue
                touches_air = any(
                    wb.name((x + dx, y + dy, z + dz)) in AIR
                    for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
                )
                if not touches_air:
                    continue
                if cur == "minecraft:chiseled_quartz_block" and y <= 51:
                    wb.set_block(x, y, z, "stone_bricks")
                elif cur in ("minecraft:stone", "minecraft:dirt", "minecraft:andesite", "minecraft:nether_bricks"):
                    wb.set_block(x, y, z, "magenta_wool" if y == 49 else ("gray_wool" if cur == "minecraft:nether_bricks" else "stone_bricks"))

    #    Lit Spiral Shaft Portal & CLEAN flat concrete ceiling in diagonal SE tunnel (ZERO FLOATING_HAUNCH_EDGE, ZERO jagged stairstep cables!)
    #    Remove old severed FramedBlocks haunch at Z=2600 (-5223..-5221, 52, 2600) that floated after widening the turn!
    for x in (-5223, -5222, -5221):
        if wb.name((x, 52, 2600)) == "framedblocks:framed_collapsible_block":
            wb.set_block(x, 52, 2600, "air")
    #    Clean dark corner block at (-5225..-5223, 51..52, 2597..2599) if black_concrete
    for x in range(-5226, -5214):
        for y in (49, 50, 51, 52):
            for z in range(2597, 2607):
                if wb.name((x, y, z)) == "minecraft:black_concrete":
                    wb.set_block(x, y, z, "magenta_wool" if y == 49 else "gray_wool")
    for x in (-5218, -5217, -5216):
        if wb.name((x, 48, 2605)) == "minecraft:smooth_stone":
            wb.set_block(x, 48, 2605, "clay")
        if wb.name((x, 52, 2605)) in AIR and wb.name((x, 53, 2605)) not in AIR:
            wb.put_collapsible((x, 52, 2605), "chiseled_quartz_block", "down", (8, 8, 8, 8))
    if wb.name((-5217, 52, 2606)) in AIR and wb.name((-5217, 53, 2606)) not in AIR:
        wb.place_prop("deng_1", (-5217, 52, 2606), "east", allow_floating=True, role="Свет портала шахты")
    if wb.name((-5223, 52, 2599)) in AIR and wb.name((-5223, 53, 2599)) not in AIR:
        wb.place_prop("deng_1", (-5223, 52, 2599), "north", allow_floating=True, role="Свет ЮВ-тоннеля")

    # 6. Localized checkpoint clutter (strictly OUTSIDE reserved diagonal tunnel!)
    place_debris_for_theme(
        solver, "checkpoint",
        [(-5266, 49, 2584), (-5263, 49, 2584), (-5240, 49, 2585), (-5228, 49, 2591)],
        radius=2,
    )
    solver.close()


# =============================================================================
# VERIFICATION: Protected blocks + 3D flood-fill hermeticity + map_verify ALL 6
# =============================================================================
def verify_protected_and_hermeticity(overlay) -> dict:
    for pos, (exp_name, exp_props) in PROTECTED_EXACT.items():
        blk = overlay.block(pos)
        act_name = overlay.name(pos)
        act_props = _prop_dict(blk)
        if act_name != exp_name:
            raise AssertionError(f"Protected block altered at {pos}: {act_name} != {exp_name}")
        for k, v in exp_props.items():
            if act_props.get(k) != v:
                raise AssertionError(f"Protected property altered at {pos} ({k}): {act_props.get(k)} != {v}")

    def is_sealed(p):
        n = overlay.name(p)
        if n == "raidpack:security_vault_door":
            return True
        if n in AIR or n in ("raidpack:bunker_cable", "zcraft_decorations:collision_proxy"):
            return False
        if n.startswith("zcraft_decorations:"):
            return False
        return True

    start = (-5286, 49, 2541)
    assert not is_sealed(start), "nii_lab flood-fill start blocked!"
    vis = {start}
    q = deque([start])
    while q:
        cx, cy, cz = q.popleft()
        if not (-5295 <= cx <= -5286 and 2538 <= cz <= 2544 and 49 <= cy <= 52):
            raise AssertionError(f"HERMETICITY BREACH in nii_lab at {(cx, cy, cz)}!")
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (cx + dx, cy + dy, cz + dz)
            if nb not in vis and not is_sealed(nb):
                vis.add(nb)
                q.append(nb)
    assert (-5294, 49, 2541) in vis, "nii_lab gold safe unreachable from doorway!"
    return {"protected_ok": len(PROTECTED_EXACT), "nii_lab_sealed_cells": len(vis)}


def verify_all_sections(overlay, assets: AssetLibrary) -> dict[str, dict]:
    prot = verify_protected_and_hermeticity(overlay)
    print(f"[PROTECTED & HERMETICITY] OK: {prot}")
    reports: dict[str, dict] = {}
    all_pass = True
    for name, bbox, _clip, spec in VERIFY_SECTIONS:
        rep = verify_region(overlay, bbox, assets=assets, spec=spec or None, check_hd=True, check_composition=True)
        reports[name] = rep
        c = rep["counts"]
        print(f"  [{name:18s}] status={rep['status']:4s}  errors={c['errors']}  warnings={c['warnings']}  err_codes={c['errors_by_code']}  warn_codes={c['warnings_by_code']}")
        for e in rep["errors"]:
            print(f"      ERR  {e['code']} @ {e['pos']}: {e['message']}")
        for w in rep["warnings"]:
            if w["code"] in ("EMPTY_CENTER_HALL", "FLOOR_CHECKERBOARD_NOISE", "FLOATING_HAUNCH_EDGE"):
                print(f"      WARN {w['code']} @ {w['pos']}: {w['message']}")
        if rep["status"] != "PASS":
            all_pass = False
    if not all_pass:
        raise AssertionError("One or more sections FAILED map_verify!")
    return reports


def render_previews(overlay, reports: dict[str, dict], out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    # Render bounding boxes with 1-block shell margin on west lobby so solid walls render cleanly!
    render_bbox_overrides = {
        "sec6_medbay": (-5287, -5246, 48, 53, 2524, 2546),
        "sec4b_central_hall": (-5315, -5261, 48, 54, 2424, 2463),
    }
    custom_cams = {
        "sec6_stash": [
            {"eye": [-5224.2, 56.6, 2521.5], "target": [-5215.5, 55.8, 2521.0], "fov": 80, "label": "West Entrance -> Textured Workbench & Clean Threshold"},
            {"eye": [-5211.5, 56.6, 2516.5], "target": [-5219.5, 55.8, 2523.5], "fov": 80, "label": "NE Corner -> Cabinet Desk Ends & Cover"},
            {"eye": [-5222.5, 56.6, 2518.5], "target": [-5224.0, 55.8, 2515.5], "fov": 80, "label": "NW Bunk Alcove -> Wide Unblocked Approach"},
            {"eye": [-5214.0, 56.6, 2525.5], "target": [-5218.5, 56.0, 2519.0], "fov": 80, "label": "South Wall -> Ceiling Cable & Flush SW Corner"},
        ],
        "sec6_medbay": [
            {"eye": [-5283.2, 50.6, 2526.0], "target": [-5279.5, 50.2, 2534.0], "fov": 80, "label": "West Lobby -> Open-Counter Glass Decon Checkpoint"},
            {"eye": [-5278.0, 50.6, 2540.5], "target": [-5285.0, 50.2, 2541.0], "fov": 80, "label": "nii_lab Portal -> Softened Frame & Quarantine Post"},
            {"eye": [-5268.5, 50.6, 2537.5], "target": [-5254.0, 50.2, 2539.5], "fov": 80, "label": "Medbay -> Operating Island, Beams & Flush North Beds"},
            {"eye": [-5251.5, 50.6, 2542.0], "target": [-5262.0, 50.2, 2545.0], "fov": 80, "label": "Medbay South Aisle -> Rotated Cabinets & Clean Floor"},
        ],
        "sec4b_central_hall": [
            {"eye": [-5281.0, 50.6, 2443.2], "target": [-5281.0, 50.8, 2435.5], "fov": 82, "label": "South Doorway -> Centered Emitter-4B, Overhead Cables & Consoles"},
            {"eye": [-5274.5, 50.6, 2426.5], "target": [-5271.5, 50.4, 2444.0], "fov": 80, "label": "East Gallery -> Concrete Island, Wall Cables & Debris"},
            {"eye": [-5285.5, 50.6, 2461.0], "target": [-5283.0, 50.4, 2440.0], "fov": 80, "label": "South Hall -> Grounded Obs Post, Trusses & Debris"},
            {"eye": [-5302.5, 50.6, 2454.0], "target": [-5306.5, 50.2, 2452.5], "fov": 80, "label": "SW Wall -> Flush 3-Unit Cabinet Bank"},
        ],
        "sec1_upper_lab": [
            {"eye": [-5189.5, 63.6, 2356.0], "target": [-5174.0, 63.2, 2356.0], "fov": 80, "label": "Widened 3x3 West Portal -> Lab Hall & Extractor"},
            {"eye": [-5171.5, 63.6, 2350.0], "target": [-5171.0, 63.2, 2344.0], "fov": 80, "label": "nii_archive Portal -> Softened Pilasters & Approach"},
            {"eye": [-5170.5, 63.6, 2370.5], "target": [-5166.5, 62.8, 2375.5], "fov": 80, "label": "South Room -> Rotated Cabinet & No White Lamp"},
            {"eye": [-5148.5, 65.6, 2331.0], "target": [-5148.5, 65.2, 2365.0], "fov": 80, "label": "East 55m Corridor -> Bulkheads, 10m Lamps & Zig-Zag Cover"},
        ],
        "sec7_far_south": [
            {"eye": [-5271.5, 50.6, 2586.0], "target": [-5264.0, 50.2, 2582.0], "fov": 80, "label": "NW Checkpoint Barricade & Guard Office"},
            {"eye": [-5254.0, 50.6, 2586.5], "target": [-5247.5, 50.8, 2586.5], "fov": 80, "label": "Unified Concrete Central Arch & Ceiling Cable Tray"},
            {"eye": [-5245.5, 50.6, 2586.5], "target": [-5241.5, 50.0, 2589.0], "fov": 80, "label": "CLOSE-UP: Rotated Weapon Safe & Mid-Corridor"},
            {"eye": [-5222.5, 50.6, 2599.5], "target": [-5217.0, 50.2, 2607.5], "fov": 80, "label": "WIDENED SE Tunnel -> Continuous Green CAD to Spiral Stairs!"},
        ],
    }

    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        for name, bbox, clip_y, _spec in VERIFY_SECTIONS:
            if name not in custom_cams:
                continue
            rbbox = render_bbox_overrides.get(name, bbox)
            rep = reports[name]
            cad = CadOverlayData.from_verify_report(rep)
            (out_dir / f"{name}.json").write_text(json.dumps(rep, ensure_ascii=False), encoding="utf-8")
            render_cutaway_sheet(
                insp, overlay, rbbox, clip_y=clip_y, cad_overlay=cad,
                title=f"OVERHAULED REV3 {name} — Cutaway & CAD", size=(640, 420),
            ).save(out_dir / f"{name}_cutaway.png")
            render_beauty_vs_cad_pair(
                insp, overlay, rbbox, custom_cams[name], cad,
                title=f"OVERHAULED REV3 {name} — Player-POV Beauty vs CAD", size=(680, 420),
            ).save(out_dir / f"{name}_cad.png")
            print(f"  Rendered {name} cutaway + beauty/CAD to {out_dir}")


def build_all(wb: StudioWorkbench) -> None:
    build_sec0_nii_lab_vault(wb)
    build_sec1_strelok_stash(wb)
    build_sec2_medbay_and_lobby(wb)
    build_sec3_central_hall_4b(wb)
    build_sec4_upper_lab(wb)
    build_sec5_far_south(wb)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    ap.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world (Minecraft MUST be closed)")
    ap.add_argument("--preview-dir", type=Path, default=None, help="Optional directory to render Beauty + CAD previews from memory")
    args = ap.parse_args()

    def plan_builder(v: WorldView) -> StudioWorkbench:
        plan = StudioWorkbench(v, allowed_bounds=LAB_BOUNDS, strict_hd=True)
        build_all(plan)
        return plan

    t0 = time.perf_counter()
    if args.apply:
        # First verify in-memory before touching disk (and then commit_workbench acquires session.lock + builds + verifies!)
        def verified_builder(v: WorldView) -> StudioWorkbench:
            plan = plan_builder(v)
            print(f"Built plan under session.lock: {len(plan.edits)} block edits, {len(plan.bes)} BlockEntities in {(time.perf_counter()-t0):.2f}s")
            with AssetLibrary(tex_res=64) as assets:
                verify_all_sections(plan.to_overlay(), assets)
            return plan

        res = commit_workbench(
            verified_builder,
            apply=True,
            backup_prefix="overhaul-nii-lab-studio-v2-",
            world_path=args.world,
            description="Map Studio v2 full 6-section overhaul of NII Agroprom Underground Lab",
            enforce_verify=False,  # verified_builder enforces all 6 sections + hermeticity + reachability!
        )
        print("Committed:", json.dumps(res, ensure_ascii=False, indent=2))
        print("\n=== READ-BACK VERIFICATION FROM DISK ===")
        rb_view = WorldView(args.world)
        with AssetLibrary(tex_res=64) as assets:
            verify_all_sections(PlanOverlay(view=rb_view), assets)
        print("READ-BACK VERIFICATION: 6/6 SECTIONS PASS!")
        return

    view = WorldView(args.world)
    wb = plan_builder(view)
    try:
        print(f"Built uncommitted plan: {len(wb.edits)} block edits, {len(wb.bes)} BlockEntities in {(time.perf_counter()-t0):.2f}s")
        overlay = wb.to_overlay()
        with AssetLibrary(tex_res=64) as assets:
            reports = verify_all_sections(overlay, assets)

        if args.preview_dir:
            render_previews(overlay, reports, args.preview_dir)

        print("\nDRY-RUN COMPLETE (world untouched). Pass --apply after Blind Critic approval.")
    finally:
        wb.close()


if __name__ == "__main__":
    main()
