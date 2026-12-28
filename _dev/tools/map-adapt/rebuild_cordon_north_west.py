"""Cordon Full Rework — North Industrial Yard: West Row (W1..W4) & West Perimeter.

Disjoint Ownership Bounds (STRICT):
  X = -4368..-4316, Y = 80..108, Z = 3048..3156
  Yard / walkway elevation = Y=85 (player feet Y=86).
  Shared East Seam with Builder 02 (Central Avenue X=-4315): X=-4316 (Z=3048..3153) is
  completely cleared of all 549+ legacy Stalwar wall blocks (Y=86..107) and paved as a
  clean concrete sidewalk/curb at Y=85; at Z=3154 (-4316, 86..89, 3154) the South PO-2
  concrete perimeter wall seals cleanly to X=-4315 with zero breach.

Architectural Program (benchmark: SVALKA_MOTOR_YARD.md & SVALKA_DEPOT.md):
  - West PO-2 Concrete Perimeter Fence (X=-4349, Z=3048..3154) + South PO-2 Fence
    (Z=3154, X=-4349..-4316): Soviet brown_terracotta PO-2 panels, beveled stone_bricks
    piers, 3D sfz_tiesiwang concertina barbed wire (ZERO cobwebs!), 4-9m clear of ALL
    building west walls & eaves.
  - West Service Gate (Z=3125..3129) & W4 Ruined Fence Breach (Z=3134..3137) connected
    smoothly to the real exterior west gravel road (X=-4366..-4350) while preserving
    all living SW oak trees and natural hillside slopes.
  - W1 Barracks & Mess Hall (X=-4343..-4318, Z=3049..3070): pitched rust-red roof with
    kitchen chimney; subdivided into Mess Hall (4 open-legged Soviet dining tables
    sfz_zhuozi_2 with facing wooden chairs ban_deng_1 & serving counter hatch), Real Kitchen
    right behind the hatch (stoves, exhaust hood, paired sinks + tiled counters, central
    prep island, fridges, weathered Soviet steel pantry racks huo_jia_3/tie_jia_1 — ZERO
    bright-orange supermarket racks!), and Barracks Dorm (6 well-spaced iron bunk beds,
    inward-facing lockers tie_gui_1/2 + sfz_huangsetiepigui_2, central barracks table &
    dressing bench — ZERO sfz_publicseats, ZERO EMPTY_CENTER_HALL).
  - W2 Field Medbay & Command Clinic (X=-4342..-4320, Z=3076..3096): articulated Soviet
    clinic silhouette with framed cornice bands, stepped corner parapet piers, rooftop HVAC
    + sheet-metal ventilation ducts, and sleek thin FramedBlocks cantilevered ambulance
    awning on slim framed_post steel struts; real glazed windows (ZERO purple_wool!),
    island Reception triage counter facing incoming patients (medic chair facing SOUTH
    toward door, filing cabinets on solid north wall, ZERO rusty oil drums!), Surgery/Exam
    room (all cabinets/medkits facing INTO room), and Recovery Ward with 3 hospital beds +
    nurse chart table.
  - W3 Machine & Maintenance Shop (X=-4340..-4318, Z=3102..3124): tallest industrial hall
    with glazed clerestory skylight monitor, 5x4m East drive-in workshop doorway, OUTSIDE
    west concrete pad with diesel generator sfz_fadianji under a seamless sloped lean-to
    hood + continuous overhead conduit entering through wall directly into indoor
    dian_xiang_6 switchgear feeding ALL 9 deng_1 lamps via an overhead ceiling cable grid;
    inside: glass-walled Foreman/Tool Crib, 2 painted-steel multi-block Soviet 1K62 lathes
    (cyan_terracotta/redstone_ore/cyan_concrete — ZERO masonry stumps!), floor-standing
    radial pillar drill press, 2-piece flanged hoist I-beam, central heavy assembly island
    (gong_zuo_tai_2 + red tool trolley + steel pipe stock), Soviet pegboard workbenches
    gong_zuo_tai_8/7/3 (ZERO sci-fi holo-terminals or Chinese-text pallet jacks!).
  - W4 Shelled Ruin & Stalker Outpost (X=-4342..-4319, Z=3130..3151): jagged partially
    collapsed brick shell with 3 continuous 45-deg fallen FramedBlocks rafters plunging
    unbroken from the roof rim into weathered floor rubble (ZERO bright-orange fresh brick
    pallets!), wide west breach linking straight to the west gravel road, and EXACTLY ONE
    safe campfire strictly under OPEN SKY sheltered by a broken masonry windbreak with
    spruce_wood log benches, sleeping mat/cot, crate stash & floor debris.

Dry-run / preview by default. NEVER run --apply against saves/projecty-world during
Wave 1 parallel builds — use --preview-dir <dir> to stage an isolated preview world.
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
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, HORIZONTAL, WorldView, stage_plan, state, unpacked_position  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT, framed_camo_state  # noqa: E402
from vignettes import place_debris_for_theme  # noqa: E402

# EXACT DISJOINT OWNERSHIP BOUNDS (NEVER place a single block outside these bounds!)
ALLOWED_BOUNDS = (-4368, -4316, 80, 108, 3048, 3156)
# Verification bbox includes +2m outside East seam (-4314) for real outside entrances
VERIFY_BBOX = (-4368, -4313, 83, 106, 3048, 3156)

# Per-building indoor verification boxes (outdoor=False -> enforces ZERO EMPTY_CENTER_HALL & ZERO UNCOVERED_CEILING_FRAME!)
INDOOR_VERIFY_SPECS = [
    (
        "W1_Barracks_Mess",
        (-4343, -4318, 85, 92, 3049, 3070),
        {
            "entrances": [(-4318, 86, 3062), (-4325, 86, 3049), (-4337, 86, 3070)],
            "targets": [(-4326, 86, 3063), (-4324, 86, 3053), (-4337, 86, 3060), (-4337, 86, 3052)],
        },
    ),
    (
        "W2_Medbay_Clinic",
        (-4342, -4320, 85, 91, 3076, 3096),
        {
            "entrances": [(-4320, 86, 3086), (-4324, 86, 3076), (-4324, 86, 3096)],
            "targets": [(-4324, 86, 3086), (-4335, 86, 3082), (-4335, 86, 3090)],
        },
    ),
    (
        "W3_Machine_Shop",
        (-4340, -4318, 85, 93, 3102, 3124),
        {
            "entrances": [(-4318, 86, 3113), (-4328, 86, 3124), (-4324, 86, 3102)],
            "targets": [(-4322, 86, 3113), (-4335, 86, 3106), (-4334, 86, 3116), (-4326, 86, 3116)],
        },
    ),
]

GROUND_Y = 85
FLOOR_Y = 86

# Strict material banlist (Policy + Aesthetic Rules)
STRICT_BANNED_BLOCKS = frozenset({
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:purple_wool",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:diamond_block",
    "minecraft:lapis_block",
    "minecraft:melon",
    "minecraft:sponge",
    "minecraft:pumpkin",
    "minecraft:quartz_block",
    "minecraft:chiseled_quartz_block",
    "minecraft:smooth_quartz",
    "minecraft:red_bed",
    "minecraft:crafting_table",
    "minecraft:oak_door",
    "minecraft:oak_fence",
    "minecraft:cobweb",
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:redstone_lamp",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:end_rod",
})

# Immersion-breaking modern/sci-fi/Chinese/fresh-pallet props strictly banned here
BANNED_PROPS = frozenset({
    "sfz_daxingshipingui",
    "sfz_shipingui",
    "sfz_kongshipingui",
    "sfz_lantugongjutai",
    "di_niu_1",
    "gong_zuo_tai_5",
    "sfz_yiduizhuantou",
    "sfz_publicseats",
})

NATURAL_PRESERVE_BLOCKS = frozenset({
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:gravel",
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:oak_log",
    "minecraft:oak_leaves",
    "minecraft:oak_wood",
    "minecraft:spruce_log",
    "minecraft:spruce_leaves",
    "minecraft:spruce_wood",
    "minecraft:birch_log",
    "minecraft:birch_leaves",
})


def _is_preserved_tree_or_hill(wb: StudioWorkbench, x: int, y: int, z: int) -> bool:
    """Protect living SW oak trees (X<=-4352, Z>=3138) and natural outer hills."""
    orig = wb.view.block((x, y, z))
    on = get(orig, "Name", "minecraft:air")
    if on in ("minecraft:oak_log", "minecraft:oak_leaves", "minecraft:spruce_log", "minecraft:spruce_leaves"):
        if x <= -4352 and z >= 3137:
            return True
    if (x <= -4352 and z >= 3149) or (x <= -4361 and z >= 3100):
        if on in NATURAL_PRESERVE_BLOCKS:
            return True
        if on.startswith("framedblocks:"):
            camo = framed_camo_state(wb.view.entities.get((x, y, z)))[0]
            if camo in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:gravel"):
                return True
    return False


def _clear_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, *, respect_nature: bool = False):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                orig = wb.view.block(p)
                on = get(orig, "Name", "minecraft:air")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                if respect_nature and _is_preserved_tree_or_hill(wb, x, y, z):
                    continue
                wb.allow_protected.add(p)
                if wb.name(p) not in AIR:
                    wb.put(p, state("air"), force=True)


def _floor_concrete(x: int, z: int, *, salt: int = 21, heavy: bool = False) -> str:
    """Contiguous weathered concrete floor without noisy 1x1 checkerboard speckles."""
    wave = math.sin(x * 0.24 + salt) * math.cos(z * 0.22 - salt * 0.37)
    if heavy and wave > 0.22:
        return "clay" if wave < 0.62 else "netherrack"
    if wave > 0.56:
        return "clay"
    if wave < -0.60:
        return "cobblestone"
    return "smooth_stone" if math.sin((x + z) * 0.17 + salt) > -0.35 else "stone"


def _brick_wall(x: int, y: int, z: int, salt: int = 101) -> str:
    h = det_hash(x, y, z, salt)
    if h < 0.08:
        return "cracked_stone_bricks"
    if h < 0.14:
        return "granite"
    return "bricks"


def _pane(wb: StudioWorkbench, x: int, y: int, z: int, axis: str, mat: str = "glass_pane"):
    is_x = axis == "x"
    wb.set_block(
        x, y, z, mat,
        north=str(not is_x).lower(),
        south=str(not is_x).lower(),
        east=str(is_x).lower(),
        west=str(is_x).lower(),
        waterlogged="false",
    )


def _put_framed_post(wb: StudioWorkbench, pos: tuple[int, int, int], material: str, axis: str = "y"):
    """Place a slim FramedBlocks 9.4.3 structural post/strut with HD camo."""
    x, y, z = pos
    full = material if ":" in material else "minecraft:" + material
    assert full not in STRICT_BANNED_BLOCKS, f"Banned framed_post camo: {full}"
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
    wb.features["framed_blocks"] += 1


def _up_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='up' corner order (NW, SW, SE, NE)."""
    return (dw, dw, de, de)


def _up_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='up' corner order (NW, SW, SE, NE)."""
    return (dn, ds, ds, dn)


def _down_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='down' corner order (SW, NW, NE, SE)."""
    return (dw, dw, de, de)


def _down_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='down' corner order (SW, NW, NE, SE)."""
    return (ds, dn, dn, ds)


def _must_prop(wb: StudioWorkbench, pid: str, pos: tuple[int, int, int], facing: str, *, role: str, group: str, allow_floating: bool = False):
    assert pid not in BANNED_PROPS, f"Banned prop {pid} at {pos}"
    ok = wb.place_prop(pid, pos, facing, role=role, group=group, allow_floating=allow_floating)
    assert ok, f"CRITICAL PROP FAILED TO PLACE: {pid}({facing}) at {pos} [{group}: {role}] (cur={wb.name(pos)})"


def _must_solve(item, label: str, solver):
    if item is None:
        tail = solver.rejected[-5:] if solver.rejected else []
        raise AssertionError(f"CRITICAL SOLVER PROP FAILED TO PLACE: {label}; recent_rejects={tail}")
    assert item.pid not in BANNED_PROPS, f"Banned prop {item.pid} placed via solver: {label}"
    return item


def _must_row(items: list, expected: int, label: str, solver):
    if len(items) < expected:
        tail = solver.rejected[-8:] if solver.rejected else []
        raise AssertionError(
            f"CRITICAL WALL/ISLAND ROW SHORTFALL ({len(items)}/{expected}): {label}; recent_rejects={tail}"
        )
    for it in items:
        assert it.pid not in BANNED_PROPS, f"Banned prop {it.pid} in row {label}"
    return items


def _add_rubble_mound(wb: StudioWorkbench, cx: int, cz: int, radius: float, max_h: int = 2, salt: int = 500, skip_fn=None):
    """Organic 3D fallen brick & concrete rubble mound using full blocks + FramedBlocks low skirts."""
    r_int = int(math.ceil(radius))
    for x in range(cx - r_int, cx + r_int + 1):
        for z in range(cz - r_int, cz + r_int + 1):
            if not wb.in_bounds((x, FLOOR_Y, z)):
                continue
            if skip_fn and skip_fn(x, z):
                continue
            d = math.hypot(x - cx, z - cz)
            if d > radius:
                continue
            h_f = max_h * (1.0 - (d / radius) ** 1.35) + (det_hash(x, 0, z, salt) - 0.5) * 0.55
            if h_f <= 0.22:
                continue
            full_h = int(math.floor(h_f))
            frac = h_f - full_h
            for dy in range(full_h):
                h = det_hash(x, dy, z, salt + 1)
                mat = "bricks" if h < 0.45 else ("cracked_stone_bricks" if h < 0.78 else "cobblestone")
                wb.set_block(x, FLOOR_Y + dy, z, mat)
            if frac > 0.22:
                d_val = max(3, min(14, int(frac * 16)))
                mat = "bricks" if det_hash(x, full_h, z, salt + 3) < 0.50 else "cobblestone"
                wb.put_collapsible((x, FLOOR_Y + full_h, z), mat, "up", (d_val, max(2, d_val - 2), d_val, max(2, d_val - 1)))


def _build_pitched_roof_ew_ridge(
    wb: StudioWorkbench,
    x0: int, x1: int, z0: int, z1: int,
    y_eave: int,
    *,
    mat: str = "red_wool",
    trim_mat: str = "nether_bricks",
    gable_mat: str = "bricks",
    pitch_per_m: float = 0.28,
    overhang_x: int = 1,
    overhang_z: int = 1,
    breach_fn=None,
):
    """Continuous FramedBlocks pitched gable roof (ridge running E-W) with watertight solid gable ends."""
    zc = 0.5 * (z0 + z1)
    half_z = max(1.0, 0.5 * (z1 - z0))
    for z in range(z0 - overhang_z, z1 + overhang_z + 1):
        h_n = y_eave + 0.30 + max(0.0, (half_z - abs(z - zc))) * pitch_per_m
        h_s = y_eave + 0.30 + max(0.0, (half_z - abs((z + 1) - zc))) * pitch_per_m
        base_y = math.floor(min(h_n, h_s))
        dn = max(1, min(16, round((h_n - base_y) * 16)))
        ds = max(1, min(16, round((h_s - base_y) * 16)))
        for x in range(x0 - overhang_x, x1 + overhang_x + 1):
            if not wb.in_bounds((x, base_y, z)):
                continue
            if breach_fn and breach_fn(x, z):
                continue
            in_body_z = z0 <= z <= z1
            on_gable = (x == x0 or x == x1) and in_body_z
            if on_gable:
                for fy in range(y_eave, base_y):
                    wb.set_block(x, fy, z, gable_mat if fy < base_y - 1 else "stone_bricks")
                wb.put_collapsible((x, base_y, z), trim_mat, "up", _up_ns(dn, ds))
            else:
                use_mat = trim_mat if (z in (z0 - overhang_z, z1 + overhang_z) or x in (x0 - overhang_x, x1 + overhang_x) or (x - x0) % 5 == 0) else mat
                wb.put_collapsible((x, base_y, z), use_mat, "up", _up_ns(dn, ds))
                if in_body_z and x0 < x < x1 and base_y > y_eave:
                    if dn == 16 or ds == 16 or (base_y >= y_eave + 1):
                        wb.set_block(x, base_y - 1, z, "stone_bricks" if (x - x0) % 5 == 0 else "cyan_terracotta")


# =============================================================================
# PHASE 0: SITE CLEARANCE, EAST SIDEWALK/CURB, ALLEYS, WEST GRAVEL ROAD & FENCE
# =============================================================================

def clear_and_grade_site(wb: StudioWorkbench):
    # 1. Completely clear ALL legacy Stalwar buildings, walls (esp. X=-4316!), cobwebs, fences, oak_planks, props
    _clear_box(wb, -4350, -4316, FLOOR_Y, 107, 3048, 3155, respect_nature=False)
    _clear_box(wb, -4368, -4351, FLOOR_Y, 107, 3048, 3156, respect_nature=True)

    # 2. Solidify sub-base Y=84 & pave yard/alleys/sidewalk at GROUND_Y=85 across X=-4349..-4316
    for x in range(-4349, -4315):
        for z in range(3048, 3156):
            if wb.name((x, GROUND_Y - 1, z)) in AIR:
                wb.set_block(x, GROUND_Y - 1, z, "stone")
            if x == -4316:
                wb.set_block(x, GROUND_Y, z, "chiseled_stone_bricks" if z <= 3154 else "stone")
            elif x in (-4318, -4317):
                wb.set_block(x, GROUND_Y, z, "smooth_stone" if (z % 4 != 0) else "stone")
            elif x == -4348:
                h = det_hash(x, 85, z, 19)
                wb.set_block(x, GROUND_Y, z, "cobblestone" if (3124 <= z <= 3138 or h < 0.45) else "coarse_dirt")
            elif -4347 <= x <= -4344:
                wb.set_block(x, GROUND_Y, z, _floor_concrete(x, z, salt=33, heavy=(3124 <= z <= 3138)))
            else:
                wb.set_block(x, GROUND_Y, z, _floor_concrete(x, z, salt=41, heavy=(3125 <= z <= 3129)))

    # 3. Cleanly grade & extend the REAL exterior west gravel road (X=-4357..-4350) south from Z=3110
    #    straight to the West Service Gate (Z=3125..3129) and W4 Ruin Breach (Z=3134..3137)!
    for z in range(3108, 3140):
        if z <= 3129:
            rc = -4352.0 - min(1.5, (z - 3108) * 0.12)
            half_w = 2.6
        else:
            rc = -4353.0 + (z - 3129) * 0.25
            half_w = 2.0
        for x in range(-4358, -4349):
            if _is_preserved_tree_or_hill(wb, x, GROUND_Y, z):
                continue
            d = abs(x - rc)
            in_gate_flare = (3125 <= z <= 3129 and -4355 <= x <= -4350)
            in_breach_spur = (3134 <= z <= 3137 and -4353 <= x <= -4350)
            if in_gate_flare or in_breach_spur or d <= half_w:
                if wb.name((x, GROUND_Y - 1, z)) in AIR:
                    wb.set_block(x, GROUND_Y - 1, z, "dirt")
                h = det_hash(x, 85, z, 71)
                if in_gate_flare and x >= -4351:
                    wb.set_block(x, GROUND_Y, z, "cobblestone" if h < 0.55 else "gravel")
                elif d <= half_w - 0.7 or in_gate_flare:
                    wb.set_block(x, GROUND_Y, z, "gravel" if h < 0.72 else "cobblestone")
                else:
                    wb.set_block(x, GROUND_Y, z, "coarse_dirt" if h < 0.65 else "gravel")

    # 4. Clean Alley 3-4 West Service Road (Z=3125..3129, X=-4349..-4316) with tire wear tracks!
    for x in range(-4349, -4316):
        for z in range(3125, 3130):
            if z in (3126, 3128):
                wb.set_block(x, GROUND_Y, z, "clay" if det_hash(x, 85, z, 88) < 0.55 else "cobblestone")
            else:
                wb.set_block(x, GROUND_Y, z, "smooth_stone" if det_hash(x, 85, z, 89) < 0.72 else "stone")


def build_po2_perimeter_fences(wb: StudioWorkbench):
    """Build volumetric Soviet PO-2 concrete perimeter fences along West (X=-4349) & South (Z=3154).

    - 4..9m clear of ALL building west walls & roof eaves.
    - ZERO cobwebs! Real 3D zcraft_decorations:sfz_tiesiwang barbed wire on top of brown_terracotta PO-2 panels.
    - Wide 5m West Service Gate (Z=3125..3129) + 4m Ruined Breach into W4 (Z=3134..3137).
    - Seals South PO-2 fence cleanly across X=-4349..-4316 at Z=3154 (NO 1-block gap at -4316, 3154!),
      while keeping X=-4316, Z=3048..3153 100% open sidewalk/curb onto Central Avenue!
    """
    west_gate_zs = set(range(3125, 3130))
    west_breach_zs = set(range(3134, 3138))
    west_skip = west_gate_zs | west_breach_zs
    west_piers = {3048, 3054, 3060, 3066, 3072, 3078, 3084, 3090, 3096, 3102, 3108, 3114, 3120, 3124, 3130, 3133, 3138, 3144, 3149, 3154}

    for z in range(3048, 3155):
        if z in west_skip:
            continue
        wb.set_block(-4349, GROUND_Y, z, "chiseled_stone_bricks")
        if z in (3124, 3130):
            wb.set_block(-4349, 86, z, "stone_bricks")
            wb.set_block(-4349, 87, z, "emerald_ore")
            wb.set_block(-4349, 88, z, "stone_bricks")
            wb.set_block(-4349, 89, z, "stone_bricks")
            wb.put_collapsible((-4349, 90, z), "stone_bricks", "up", (4, 4, 4, 4))
        elif z in (3133, 3138):
            wb.set_block(-4349, 86, z, "cracked_stone_bricks")
            wb.set_block(-4349, 87, z, "cobblestone")
            wb.put_collapsible((-4349, 88, z), "brown_terracotta", "up", _up_ns(12, 3) if z == 3133 else _up_ns(3, 12))
        elif z in west_piers:
            for y in (86, 87, 88):
                wb.set_block(-4349, y, z, "stone_bricks")
            wb.put_collapsible((-4349, 89, z), "stone_bricks", "up", (4, 4, 4, 4))
        else:
            wb.set_block(-4349, 86, z, "andesite")
            wb.set_block(-4349, 87, z, "brown_terracotta")
            wb.set_block(-4349, 88, z, "brown_terracotta")
            _must_prop(wb, "sfz_tiesiwang", (-4349, 89, z), "east", role="Колючая проволока ПО-2", group="Западный периметр")

    # Open rusted steel service gate leaf swung cleanly inward along north edge of gate (Z=3124, X=-4348..-4346)
    for gx in (-4348, -4347, -4346):
        wb.set_block(gx, 86, 3124, "nether_bricks" if gx == -4348 else "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
        wb.set_block(gx, 87, 3124, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
        wb.set_block(gx, 88, 3124, "nether_bricks" if gx == -4346 else "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")

    # Low crumbled concrete skirt on outer edges of W4 fence breach (center Z=3135..3136 stays 100% smooth!)
    wb.put_collapsible((-4349, 86, 3134), "cobblestone", "up", _up_ns(7, 2))
    wb.put_collapsible((-4349, 86, 3137), "cobblestone", "up", _up_ns(2, 6))

    # South PO-2 Concrete Perimeter Wall along Z=3154 (X=-4348..-4316 INCLUSIVE — seals cleanly to X=-4315!)
    south_piers = {-4349, -4344, -4339, -4334, -4329, -4324, -4317}
    for x in range(-4348, -4315):
        wb.set_block(x, GROUND_Y, 3154, "chiseled_stone_bricks")
        if x in south_piers:
            for y in (86, 87, 88):
                wb.set_block(x, y, 3154, "stone_bricks")
            wb.put_collapsible((x, 89, 3154), "stone_bricks", "up", (4, 4, 4, 4))
        elif x in (-4322, -4321, -4320):
            wb.set_block(x, 86, 3154, "cracked_stone_bricks")
            wb.put_collapsible((x, 87, 3154), "brown_terracotta", "up", _up_ew(10, 4) if x == -4322 else _up_ew(4, 9))
        else:
            # Includes X=-4316, Z=3154 sealing the south perimeter cleanly to X=-4315!
            wb.set_block(x, 86, 3154, "andesite")
            wb.set_block(x, 87, 3154, "brown_terracotta")
            wb.set_block(x, 88, 3154, "brown_terracotta")
            _must_prop(wb, "sfz_tiesiwang", (x, 89, 3154), "north", role="Колючая проволока ПО-2 юг", group="Южный периметр")

    # Subtle perimeter props beside West Service Gate & Breach (ZERO bright-orange fresh brick pallets!)
    with wb.create_solver() as solver:
        solver.reserve_corridor(-4356, -4316, FLOOR_Y, 3125, 3129, label="west_service_road")
        solver.reserve_corridor(-4354, -4340, FLOOR_Y, 3134, 3137, label="w4_west_breach")
        _must_solve(solver.try_place_exact("sfz_shitouluzhang", (-4352, FLOOR_Y, 3123), desired_front="west", role="Бетонный блок ворот", group="Западные ворота"), "west_gate_blocker_n", solver)
        _must_solve(solver.try_place_exact("sfz_dishangsanluodezhuantou", (-4348, FLOOR_Y, 3133), desired_front="south", role="Битый кирпич пролома ПО-2", group="Пролом W4"), "breach_rubble_n", solver)
        _must_solve(solver.try_place_exact("sfz_dishangsanluodezhuantou", (-4350, FLOOR_Y, 3138), desired_front="north", role="Щебень пролома", group="Пролом W4"), "breach_rubble_s", solver)
        _must_solve(solver.try_place_exact("sfz_shuiniguan", (-4347, FLOOR_Y, 3073), desired_front="east", role="Бетонные трубы у забора", group="Западный проезд"), "west_alley_pipe", solver)


# =============================================================================
# BUILDING W1: BARRACKS & MESS HALL (X=-4343..-4318, Z=3049..3070)
#   3 Real Subdivided Rooms (ZERO EMPTY_CENTER_HALL, ZERO modern orange racks!):
#     (a) West Barracks Dorm (X=-4342..-4332, Z=3050..3069)
#     (b) East-South Mess Hall (X=-4330..-4319, Z=3058..3069)
#     (c) East-North Real Kitchen (X=-4330..-4319, Z=3050..3056) right behind Serving Hatch!
# =============================================================================

def build_w1_barracks_and_mess(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4343, -4318, 3049, 3070
    y_ceil = 91

    # 1. Room-differentiated floors at GROUND_Y=85
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_b = (x0 < x < x1 and z0 < z < z1)
            if not in_b:
                wb.set_block(x, GROUND_Y, z, "stone_bricks")
            elif x <= -4332:
                wb.set_block(x, GROUND_Y, z, "dark_oak_planks")
            elif z <= 3056:
                wb.set_block(x, GROUND_Y, z, "end_stone")
            else:
                on_border = (x in (-4330, -4319) or z in (3058, 3069))
                wb.set_block(x, GROUND_Y, z, "purpur_block" if on_border else "pink_glazed_terracotta")

    # 2. Articulated Exterior Masonry Walls (Y=86..90) + Pilasters + Recessed Glazed Windows
    pil_xs = {x0, -4337, -4331, -4324, x1}
    pil_zs = {z0, 3057, 3064, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_pil = (on_x and on_z) or (on_x and z in pil_zs) or (on_z and x in pil_xs)
                for y in range(FLOOR_Y, y_ceil):
                    rel = y - FLOOR_Y
                    if is_pil:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, y, z, "magenta_wool")
                    elif rel == 4:
                        wb.set_block(x, y, z, "stone_bricks")
                    else:
                        wb.set_block(x, y, z, _brick_wall(x, y, z, salt=101))
            wb.set_block(x, y_ceil, z, "stone_bricks" if (on_x or on_z) else "purple_glazed_terracotta")

    # Recessed real glass_pane windows (ZERO purple_wool!)
    for wx, za, zb, ya, yb in [
        (x1, 3052, 3054, 87, 88), (x1, 3066, 3068, 87, 88),
        (x0, 3052, 3055, 88, 89), (x0, 3062, 3066, 88, 89),
    ]:
        for z in range(za, zb + 1):
            wb.set_block(wx, ya - 1, z, "stone_bricks")
            for y in range(ya, yb + 1):
                _pane(wb, wx, y, z, "z")
            wb.set_block(wx, yb + 1, z, "stone_bricks")

    for wz, xa, xb, ya, yb in [
        (z0, -4341, -4339, 87, 88), (z0, -4335, -4333, 87, 88), (z0, -4329, -4327, 87, 88),
        (z1, -4341, -4339, 87, 88), (z1, -4329, -4326, 87, 88), (z1, -4322, -4320, 87, 88),
    ]:
        for x in range(xa, xb + 1):
            wb.set_block(x, ya - 1, wz, "stone_bricks")
            for y in range(ya, yb + 1):
                _pane(wb, x, y, wz, "x")
            wb.set_block(x, yb + 1, wz, "stone_bricks")

    # 3. Full Interior Partition Walls (Dorm | Mess Hall | Kitchen)
    for z in range(z0 + 1, z1):
        for y in range(FLOOR_Y, y_ceil):
            wb.set_block(-4331, y, z, "yellow_terracotta" if y <= 87 else "white_concrete")

    # Kitchen vs Mess Hall wall at Z=3057 with 4m Serving Counter Hatch (X=-4328..-4325) & Staff Door (X=-4321..-4320)
    for x in range(-4330, x1):
        for y in range(FLOOR_Y, y_ceil):
            if -4328 <= x <= -4325:
                if y == FLOOR_Y:
                    wb.set_block(x, y, 3057, "dark_prismarine")
                elif y in (87, 88):
                    wb.set_block(x, y, 3057, "air")
                else:
                    wb.set_block(x, y, 3057, "stone_bricks" if y == 89 else "white_concrete")
            else:
                wb.set_block(x, y, 3057, "dark_prismarine" if y == 86 else ("prismarine_bricks" if y == 87 else "white_concrete"))

    # Two low masonry bay dividers inside Dorm at Z=3059 (leaving 3m wide central N-S corridor X=-4338..-4336)
    for x in (-4342, -4341, -4340, -4334, -4333, -4332):
        wb.set_block(x, 86, 3059, "yellow_terracotta")
        wb.set_block(x, 87, 3059, "white_concrete")

    # 4. Full-Thickness Framed Portals
    wb.cut_through_portal(wall_axis="x", wall_coord=x1, thickness=1, span_min=3061, span_max=3063, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=True)
    wb.cut_through_portal(wall_axis="x", wall_coord=-4331, thickness=1, span_min=3061, span_max=3063, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=3057, thickness=1, span_min=-4321, span_max=-4320, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4325, span_max=-4324, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z1, thickness=1, span_min=-4338, span_max=-4336, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)

    # Sloped FramedBlocks rain canopy over East Entrance at X=-4317 (leaves X=-4316 completely clear!)
    for z in range(3060, 3065):
        wb.put_collapsible((-4317, 89, z), "nether_bricks", "up", _up_ew(10, 2))
    wb.put_collapsible((-4317, 88, 3060), "stone_bricks", "down", _down_ew(12, 2))
    wb.put_collapsible((-4317, 88, 3064), "stone_bricks", "down", _down_ew(12, 2))

    # 5. Monolithic FramedBlocks Ceiling Beams (Y=90) + Pitched Gable Roof + Brick Kitchen Chimney
    for bx in (-4340, -4334, -4326, -4322):
        wb.build_monolithic_beam(axis="z", span_min=z0 + 1, span_max=z1 - 1, cross_coord=bx, y_beam=y_ceil - 1, material="stone_bricks", depth=6)

    _build_pitched_roof_ew_ridge(
        wb, x0, x1, z0, z1, y_eave=y_ceil + 1,
        mat="red_wool", trim_mat="nether_bricks", gable_mat="bricks",
        pitch_per_m=0.28, overhang_x=1, overhang_z=1,
    )

    # Brick Kitchen Chimney Stack (X=-4320..-4319, Z=3051, Y=86..98) + Rain Cap + Exhaust Hood
    for y in range(FLOOR_Y, 98):
        wb.set_block(-4319, y, 3051, "bricks" if y < 97 else "stone_bricks")
        wb.set_block(-4320, y, 3051, "bricks" if y < 97 else "stone_bricks")
    wb.put_collapsible((-4319, 98, 3051), "nether_bricks", "up", (5, 5, 5, 5))
    wb.put_collapsible((-4320, 98, 3051), "nether_bricks", "up", (5, 5, 5, 5))
    # Gas stoves (2x white 4-burner Soviet gas stoves) & sloped metal exhaust hood inside Kitchen!
    wb.set_block(-4319, FLOOR_Y, 3052, "furnace", facing="west", lit="false")
    wb.set_block(-4319, FLOOR_Y, 3053, "furnace", facing="west", lit="false")
    for hz in (3052, 3053, 3054):
        wb.put_collapsible((-4319, 89, hz), "cyan_terracotta", "down", _down_ew(4, 14))
        wb.set_block(-4319, 90, hz, "cyan_terracotta")
    # Tiled wash/prep counter flanking BOTH kitchen sinks at Z=3050 (X=-4323 & X=-4320)!
    wb.set_block(-4323, FLOOR_Y, 3050, "dark_prismarine")
    wb.set_block(-4320, FLOOR_Y, 3050, "dark_prismarine")

    # 6. 100% CONNECTED ELECTRICAL GRAPH (dian_xiang_5 -> wall bus Y=89 -> THREE N-S ceiling trays Y=90 -> ALL 11 deng_1 lamps!)
    wb.route_bunker_cable((-4319, 88, 3065), (-4319, 89, 3065), mount="wall_east", require_min_len=2)
    wb.route_bunker_cable((-4319, 89, 3066), (-4319, 89, 3069), mount="wall_east")
    wb.route_bunker_cable((-4320, 89, 3069), (-4330, 89, 3069), mount="wall_south")
    wb.set_block(-4331, 89, 3069, "raidpack:bunker_cable", axis="x", mount="wall_south")
    wb.route_bunker_cable((-4332, 89, 3069), (-4336, 89, 3069), mount="wall_south")
    # Tray A (East Mess & Kitchen: X=-4324), Tray B (West Mess & Kitchen: X=-4329), Tray C (Dorm: X=-4336)
    for tx in (-4324, -4329):
        wb.set_block(tx, 90, 3069, "raidpack:bunker_cable", axis="y", mount="wall_south")
        wb.route_bunker_cable((tx, 90, 3068), (tx, 90, 3058), mount="ceiling")
        wb.set_block(tx, 90, 3057, "raidpack:bunker_cable", axis="z", mount="ceiling")
        wb.route_bunker_cable((tx, 90, 3056), (tx, 90, 3052), mount="ceiling")
    wb.set_block(-4336, 90, 3069, "raidpack:bunker_cable", axis="y", mount="wall_south")
    wb.route_bunker_cable((-4336, 90, 3068), (-4336, 90, 3052), mount="ceiling")

    w1_lamps = [
        # Barracks Dorm (5 lamps, ALL directly 6-adjacent to X=-4336 tray!)
        (-4337, 90, 3052), (-4337, 90, 3056), (-4337, 90, 3061), (-4337, 90, 3065), (-4337, 90, 3068),
        # Mess Hall (4 lamps, ALL directly 6-adjacent to X=-4329 & X=-4324 trays!)
        (-4328, 90, 3060), (-4328, 90, 3067), (-4323, 90, 3060), (-4323, 90, 3067),
        # Kitchen (2 lamps, ALL directly 6-adjacent to X=-4329 & X=-4324 trays!)
        (-4328, 90, 3053), (-4323, 90, 3053),
    ]
    for lx, ly, lz in w1_lamps:
        _must_prop(wb, "deng_1", (lx, ly, lz), "east", role="Светильник W1", group="Казарма и столовая W1", allow_floating=True)

    # 7. Purposeful Soviet Interior Layout via LayoutSolver (ZERO modern orange racks, ZERO EMPTY_CENTER_HALL!)
    with wb.create_solver() as solver:
        solver.reserve_doorway((x1, FLOOR_Y, 3062), "west", depth=2, half_width=1)
        solver.reserve_doorway((-4331, FLOOR_Y, 3062), "east", depth=2, half_width=1)
        solver.reserve_doorway((-4320, FLOOR_Y, 3057), "south", depth=2, half_width=1)
        solver.reserve_doorway((-4325, FLOOR_Y, z0), "south", depth=1, half_width=1)
        solver.reserve_doorway((-4337, FLOOR_Y, z1), "north", depth=2, half_width=1)
        solver.reserve_corridor(-4331, -4319, FLOOR_Y, 3062, 3063, label="w1_mess_main_aisle")
        solver.reserve_corridor(-4328, -4320, FLOOR_Y, 3058, 3058, label="w1_serving_queue")

        # Main electrical panel feeding the W1 cable bus!
        _must_solve(solver.try_place_exact("dian_xiang_5", (-4319, FLOOR_Y, 3065), desired_front="west", role="Электрощит W1", group="Казарма W1"), "w1_power_panel", solver)

        # (a) MESS HALL: 4 Open-Legged Soviet Wooden Dining Tables (sfz_zhuozi_2) + Facing Wooden Chairs (ban_deng_1)!
        #     Fills Mess Hall naturally with proper legroom & wide aisles (ZERO EMPTY_CENTER_HALL, ZERO door pinches!)
        # North Dining Row (Z=3060, clear of both doorway reservations, leaves Z=3058..3059 serving queue & Z=3062..3063 corridor!)
        mt1 = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4327, FLOOR_Y, 3060), raw_facing="north", role="Обеденный стол 1", group="Столовая W1"), "w1_mess_t1", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4327, FLOOR_Y, 3061), desired_front="north", role="Стул 1А к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c1a", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4326, FLOOR_Y, 3061), desired_front="north", role="Стул 1Б к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c1b", solver)
        _must_solve(solver.place_tabletop("sfz_dishangguantou_1", mt1, dx=0, dz=0, role="Консервы на столе 1", group="Столовая W1"), "w1_mess_cans1", solver)

        mt2 = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4323, FLOOR_Y, 3060), raw_facing="north", role="Обеденный стол 2", group="Столовая W1"), "w1_mess_t2", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4323, FLOOR_Y, 3061), desired_front="north", role="Стул 2А к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c2a", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4322, FLOOR_Y, 3061), desired_front="north", role="Стул 2Б к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c2b", solver)

        # South Dining Row (Z=3066, facing chairs on BOTH North Z=3065 & South Z=3067!)
        mt3 = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4329, FLOOR_Y, 3066), raw_facing="north", role="Обеденный стол 3", group="Столовая W1"), "w1_mess_t3", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4329, FLOOR_Y, 3065), desired_front="south", role="Стул 3С к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c3n", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4328, FLOOR_Y, 3065), desired_front="south", role="Стул 3С2 к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c3n2", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4329, FLOOR_Y, 3067), desired_front="north", role="Стул 3Ю к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c3s", solver)
        _must_solve(solver.place_tabletop("sfz_dishangguantou_1", mt3, dx=1, dz=0, role="Консервы на столе 3", group="Столовая W1"), "w1_mess_cans3", solver)

        mt4 = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4324, FLOOR_Y, 3066), raw_facing="north", role="Обеденный стол 4", group="Столовая W1"), "w1_mess_t4", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4324, FLOOR_Y, 3065), desired_front="south", role="Стул 4С к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c4n", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4323, FLOOR_Y, 3065), desired_front="south", role="Стул 4С2 к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c4n2", solver)
        _must_solve(solver.try_place_exact("ban_deng_1", (-4323, FLOOR_Y, 3067), desired_front="north", role="Стул 4Ю к столу", group="Столовая W1", require_front_clear=False), "w1_mess_c4s", solver)

        # Weathered Soviet steel tray-return rack along South Mess wall (NO bright-orange supermarket racks!)
        _must_solve(solver.place_against_wall("huo_jia_3", "south", z1, [-4326, -4325], FLOOR_Y, role="Стеллаж подносов и посуды", group="Столовая W1"), "w1_mess_rack", solver)
        _must_solve(solver.try_place_exact("sfz_lajitong", (-4319, FLOOR_Y, 3068), desired_front="west", role="Бак пищевых отходов", group="Столовая W1"), "w1_mess_bin", solver)

        # (b) REAL KITCHEN right behind serving hatch (stoves + paired sinks/counters + central prep island + fridges + Soviet steel racks!)
        _must_solve(solver.try_place_exact("sfz_zaotai", (-4319, FLOOR_Y, 3054), desired_front="west", role="Кухонная плита", group="Кухня W1"), "w1_kitchen_stove", solver)
        _must_solve(solver.place_against_wall("sfz_xishouchi", "north", z0, [-4322], FLOOR_Y, role="Кухонная мойка 1", group="Кухня W1"), "w1_kitchen_sink1", solver)
        _must_solve(solver.place_against_wall("sfz_xishouchi", "north", z0, [-4321], FLOOR_Y, role="Кухонная мойка 2", group="Кухня W1"), "w1_kitchen_sink2", solver)
        _must_solve(solver.place_against_wall("sfz_bingxiang", "west", -4331, [3051], FLOOR_Y, role="Холодильник кухни 1", group="Кухня W1"), "w1_kitchen_fridge1", solver)
        _must_solve(solver.place_against_wall("sfz_bingxiang", "west", -4331, [3052], FLOOR_Y, role="Холодильник кухни 2", group="Кухня W1"), "w1_kitchen_fridge2", solver)
        # Weathered Soviet steel pantry racks (replacing bright-orange sfz_daxingshipingui & sfz_shipingui!)
        _must_solve(solver.place_against_wall("huo_jia_3", "north", z0, [-4328, -4327], FLOOR_Y, role="Стеллаж провизии", group="Кухня W1"), "w1_kitchen_pantry1", solver)
        _must_solve(solver.place_against_wall("sfz_tiejiazi", "west", -4331, [3054], FLOOR_Y, role="Металлический стеллаж продуктов", group="Кухня W1"), "w1_kitchen_pantry2", solver)
        _must_solve(solver.place_against_wall("sfz_huojiaman", "west", -4331, [3055], FLOOR_Y, role="Полка сухпайков", group="Кухня W1"), "w1_kitchen_pantry3", solver)
        # Central Kitchen Prep Island + Serving Table right behind the Serving Hatch!
        k_island = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4326, FLOOR_Y, 3053), raw_facing="north", role="Центральный разделочный стол", group="Кухня W1"), "w1_kitchen_island", solver)
        _must_solve(solver.place_tabletop("sfz_dishangguantou_1", k_island, dx=0, dz=0, role="Консервы на разделке", group="Кухня W1"), "w1_kitchen_island_cans", solver)
        prep = _must_solve(solver.try_place_exact("sfz_zhuozi_3", (-4326, FLOOR_Y, 3056), desired_front="north", role="Раздаточный стол кухни", group="Кухня W1", require_front_clear=False), "w1_kitchen_prep", solver)
        _must_solve(solver.place_tabletop("sfz_dishangguantou_1", prep, dx=0, dz=0, role="Консервы к раздаче", group="Кухня W1"), "w1_kitchen_cans", solver)
        _must_solve(solver.try_place_exact("sfz_cangkuxiangzi", (-4323, FLOOR_Y, 3056), desired_front="north", role="Ящик сухпайков", group="Кухня W1"), "w1_kitchen_crate", solver)
        # Trash bag tucked safely in SW pantry corner (AWAY from stove sfz_zaotai!)
        _must_solve(solver.try_place_exact("sfz_lajidai", (-4329, FLOOR_Y, 3056), desired_front="east", role="Мешок кухонного мусора", group="Кухня W1"), "w1_kitchen_trashbag", solver)

        # (c) BARRACKS DORM: 6 cleanly separated iron bunks (>=3m Z-spacing, ZERO fusion!), inward-facing lockers,
        #     central barracks common table & dressing bench breaking EMPTY_CENTER_HALL! (ZERO sfz_publicseats!)
        for bz in (3051, 3055, 3063):
            _must_solve(solver.place_against_wall("sfz_tiejiachuang", "west", x0, [bz], FLOOR_Y, role="Армейская койка запад", group="Спальня казармы W1"), f"w1_bunk_w_{bz}", solver)
        for bz in (3051, 3055, 3066):
            _must_solve(solver.place_against_wall("sfz_tiejiachuang", "east", -4331, [bz], FLOOR_Y, role="Армейская койка восток", group="Спальня казармы W1"), f"w1_bunk_e_{bz}", solver)
        # Metal personal lockers along North wall — ALL facing SOUTH INTO THE ROOM (sfz_huangsetiepigui_2 visually calibrated!)
        _must_solve(solver.place_against_wall("tie_gui_1", "north", z0, [-4340], FLOOR_Y, role="Шкафчик солдата 1", group="Спальня казармы W1"), "w1_locker_n1", solver)
        _must_solve(solver.place_against_wall("tie_gui_2", "north", z0, [-4338], FLOOR_Y, role="Шкафчик солдата 2", group="Спальня казармы W1"), "w1_locker_n2", solver)
        _must_solve(solver.place_against_wall("sfz_huangsetiepigui_2", "north", z0, [-4336], FLOOR_Y, role="Жёлтый шкафчик казармы", group="Спальня казармы W1"), "w1_locker_n3", solver)
        _must_solve(solver.place_against_wall("tie_gui_3", "south", z1, [-4334, -4333], FLOOR_Y, role="Шкаф караула", group="Спальня казармы W1"), "w1_dorm_locker_s", solver)

        # Central Dorm Islands (North bay common table + stools, South bay footlocker & bench — leaves >=2m aisles both sides!)
        dorm_mid = _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4338, FLOOR_Y, 3055), raw_facing="north", role="Общий стол казармы", group="Спальня казармы W1"), "w1_dorm_center_table", solver)
        _must_solve(solver.try_place_exact("sfz_hongsedengzi", (-4338, FLOOR_Y, 3054), desired_front="south", role="Табурет у стола С", group="Спальня казармы W1", require_front_clear=False), "w1_dorm_stool_n", solver)
        _must_solve(solver.try_place_exact("sfz_hongsedengzi", (-4337, FLOOR_Y, 3056), desired_front="north", role="Табурет у стола Ю", group="Спальня казармы W1", require_front_clear=False), "w1_dorm_stool_s", solver)
        _must_solve(solver.place_tabletop("sfz_laoshishouyinji", dorm_mid, dx=0, dz=0, desired_front="south", role="Радиоприёмник казармы", group="Спальня казармы W1"), "w1_dorm_radio", solver)

        # South bay central wooden dressing bench & footlocker (X=-4337, Z=3063..3065 — wide 2m aisles on West & East!)
        _must_solve(solver.try_place_exact("mu_deng_zi", (-4337, FLOOR_Y, 3064), desired_front="west", role="Скамья переобувания", group="Спальня казармы W1", require_front_clear=False), "w1_dorm_bench_s", solver)
        _must_solve(solver.try_place_exact("sfz_cangkuxiangzi", (-4340, FLOOR_Y, 3061), desired_front="east", role="Личный рундук 1", group="Спальня казармы W1"), "w1_dorm_trunk1", solver)
        # SW corner duty table + facing chair
        dorm_sw = _must_solve(solver.try_place_exact("sfz_zhuozi_3", (-4341, FLOOR_Y, 3069), desired_front="north", role="Письменный стол дневального", group="Спальня казармы W1"), "w1_dorm_table_sw", solver)
        _must_solve(solver.try_place_exact("sfz_dengzi", (-4341, FLOOR_Y, 3068), desired_front="south", role="Стул дневального", group="Спальня казармы W1", require_front_clear=False), "w1_dorm_chair_sw", solver)
        _must_solve(solver.try_place_exact("sfz_lvsebeibao", (-4341, FLOOR_Y, 3057), desired_front="east", role="Вещмешок солдата", group="Спальня казармы W1"), "w1_dorm_bag1", solver)
        _must_solve(solver.try_place_exact("sfz_heisebeibao", (-4333, FLOOR_Y, 3068), desired_front="west", role="Рюкзак бойца", group="Спальня казармы W1"), "w1_dorm_bag2", solver)

        # Coherent floor clutter tied to each zone (keeping stoves & walkways unobstructed)
        solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_laji_4", "sfz_dishangguantou_1"], (-4324, FLOOR_Y, 3068), radius=2, seed=111, group="Мусор столовой")
        solver.place_floor_clutter_cluster(["sfz_laji_4"], (-4328, FLOOR_Y, 3055), radius=1, seed=112, group="Мусор кухни")
        place_debris_for_theme(solver, "office", [(-4340, FLOOR_Y, 3066), (-4334, FLOOR_Y, 3053)], radius=2)


# =============================================================================
# BUILDING W2: FIELD MEDBAY & COMMAND CLINIC (X=-4342..-4320, Z=3076..3096)
#   Upgraded Soviet Clinic Silhouette:
#     - Projecting FramedBlocks stone cornice bands, stronger pilasters & stepped corner parapet piers
#     - Sleek thin FramedBlocks cantilevered ambulance awning on slim framed_post steel struts + glazed vestibule
#     - Rooftop HVAC housing + sheet-metal ventilation ducts & twin exhaust hoods
#   Subdivided Interiors (ZERO EMPTY_CENTER_HALL, ZERO rusty drums, medic facing patients!):
#     (a) Island Reception & Waiting Room (East)
#     (b) Examination & Surgery Room (NW, cabinets/medkits ALL facing INTO room!)
#     (c) Recovery Ward (SW, 3 hospital recovery beds + anchored nurse chart table!)
# =============================================================================

def build_w2_medbay_clinic(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4342, -4320, 3076, 3096
    y_ceil = 90

    # 1. Clean Soviet clinical tiled floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_b = (x0 < x < x1 and z0 < z < z1)
            if not in_b:
                wb.set_block(x, GROUND_Y, z, "stone_bricks")
            elif 3085 <= z <= 3087 and x <= -4329:
                wb.set_block(x, GROUND_Y, z, "purpur_block")
            else:
                wb.set_block(x, GROUND_Y, z, "end_stone")

    # 2. Articulated Soviet Clinic Exterior Walls (brick plinth + turquoise/green dado + white plaster + bold pilasters)
    pil_xs = {x0, -4336, -4329, x1}
    pil_zs = {z0, 3083, 3089, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if on_x or on_z:
                is_pil = (on_x and on_z) or (on_x and z in pil_zs) or (on_z and x in pil_xs)
                for y in range(FLOOR_Y, y_ceil):
                    rel = y - FLOOR_Y
                    if is_pil:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif rel == 0:
                        wb.set_block(x, y, z, "bricks")
                    elif rel == 1:
                        wb.set_block(x, y, z, "green_wool")
                    else:
                        wb.set_block(x, y, z, "white_concrete")
            wb.set_block(x, y_ceil, z, "stone_bricks" if (on_x or on_z) else "purple_glazed_terracotta")

    # Projecting beveled FramedBlocks stone cornice molding around all 4 facades at Y=90!
    for z in range(z0, z1 + 1):
        wb.put_collapsible((x0 - 1, 90, z), "stone_bricks", "down", _down_ew(2, 10))
        if not (3084 <= z <= 3088):
            wb.put_collapsible((x1 + 1, 90, z), "stone_bricks", "down", _down_ew(10, 2))
    for x in range(x0, x1 + 1):
        wb.put_collapsible((x, 90, z0 - 1), "stone_bricks", "down", _down_ns(2, 10))
        wb.put_collapsible((x, 90, z1 + 1), "stone_bricks", "down", _down_ns(10, 2))

    # Real glazed clinical windows (ZERO purple_wool!; East solid piers kept clean!)
    for wx, za, zb in [(x1, 3078, 3082), (x1, 3090, 3094), (x0, 3079, 3082), (x0, 3090, 3093)]:
        for z in range(za, zb + 1):
            wb.set_block(wx, 86, z, "stone_bricks")
            _pane(wb, wx, 87, z, "z", "light_gray_stained_glass_pane")
            _pane(wb, wx, 88, z, "z", "light_gray_stained_glass_pane")
            wb.set_block(wx, 89, z, "stone_bricks")

    for wz, xa, xb in [
        (z0, -4340, -4337), (z0, -4334, -4331),
        (z1, -4340, -4337), (z1, -4334, -4331), (z1, -4328, -4327),
    ]:
        for x in range(xa, xb + 1):
            wb.set_block(x, 86, wz, "stone_bricks")
            _pane(wb, x, 87, wz, "x", "light_gray_stained_glass_pane")
            _pane(wb, x, 88, wz, "x", "light_gray_stained_glass_pane")
            wb.set_block(x, 89, wz, "stone_bricks")
    # Note: North reception wall Z=3076, X=-4328..-4322 stays SOLID masonry (with small high clerestory transom
    # at Y=88, X=-4328..-4327 only) so medical filing cabinets sit flush against SOLID walls, NEVER blocking windows!

    # 3. Interior Clinical Partitions (Reception | Central Corridor | Surgery/Exam | Recovery Ward)
    for z in range(z0 + 1, z1):
        for y in range(FLOOR_Y, y_ceil):
            if y in (87, 88) and (3079 <= z <= 3082 or 3090 <= z <= 3093):
                _pane(wb, -4329, y, z, "z", "light_gray_stained_glass_pane")
            else:
                wb.set_block(-4329, y, z, "prismarine_bricks" if y <= 87 else "white_concrete")

    for cz in (3084, 3088):
        for x in range(x0 + 1, -4329):
            for y in range(FLOOR_Y, y_ceil):
                if y in (87, 88) and (-4340 <= x <= -4337 or -4333 <= x <= -4331):
                    _pane(wb, x, y, cz, "x", "light_gray_stained_glass_pane")
                else:
                    wb.set_block(x, y, cz, "dark_prismarine" if y == 86 else "white_concrete")

    # Low turquoise-tile hospital bay privacy nibs in Recovery Ward
    for px in (-4337, -4333):
        for z in (3094, 3095):
            wb.set_block(px, 86, z, "dark_prismarine")
            wb.set_block(px, 87, z, "white_concrete")

    # Tiled & glazed Reception Waiting-Zone Divider separating Ambulance Entry (Z=3085..3087) from South Waiting Lounge (Z=3090..3095)!
    # Breaks Reception 7x7m open floor cleanly while leaving wide 2-3m walkways on BOTH East & West sides!
    for x in (-4326, -4325):
        wb.set_block(x, 86, 3089, "dark_prismarine")
        _pane(wb, x, 87, 3089, "x", "light_gray_stained_glass_pane")

    # 4. Portals & SLEEK THIN FRAMEDBLOCKS CANTILEVERED AMBULANCE AWNING ON SLIM STEEL STRUTS!
    wb.cut_through_portal(wall_axis="x", wall_coord=x1, thickness=1, span_min=3085, span_max=3087, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=True)
    # Glazed vestibule sidelight panes flanking the double ambulance doors at Z=3084 & Z=3088
    for sz in (3084, 3088):
        wb.set_block(x1, 86, sz, "dark_prismarine")
        _pane(wb, x1, 87, sz, "z", "light_gray_stained_glass_pane")
        _pane(wb, x1, 88, sz, "z", "light_gray_stained_glass_pane")
        wb.set_block(x1, 89, sz, "stone_bricks")

    wb.cut_through_portal(wall_axis="x", wall_coord=-4329, thickness=1, span_min=3085, span_max=3087, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=3084, thickness=1, span_min=-4336, span_max=-4335, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=3088, thickness=1, span_min=-4336, span_max=-4335, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z1, thickness=1, span_min=-4325, span_max=-4324, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4325, span_max=-4324, y_floor=FLOOR_Y, height=3, frame_mat="stone_bricks", arch_chamfer=False)

    # Sleek thin cantilevered ambulance awning (X=-4319..-4318, Z=3084..3088, Y=90) on slim framed_post dark-steel struts!
    for pz in (3084, 3088):
        wb.put_collapsible((-4318, 86, pz), "stone_bricks", "up", (14, 14, 14, 14))  # Compact grounded plinth
        _put_framed_post(wb, (-4318, 87, pz), "nether_bricks", axis="y")
        _put_framed_post(wb, (-4318, 88, pz), "nether_bricks", axis="y")
        _put_framed_post(wb, (-4318, 89, pz), "nether_bricks", axis="y")
    for pz in range(3084, 3089):
        # Continuous thin sloped sheet-metal awning shedding rain eastward (ZERO chunky 1m slab cube!)
        wb.put_collapsible((-4319, 90, pz), "cyan_terracotta" if pz in (3084, 3088) else "nether_bricks", "up", _up_ew(11, 6))
        wb.put_collapsible((-4318, 90, pz), "cyan_terracotta" if pz in (3084, 3088) else "nether_bricks", "up", _up_ew(6, 2))
    # Solid steel fascia bracket directly under X=-4319, Z=3086 for portico light mounting
    wb.set_block(-4319, 90, 3086, "cyan_terracotta")

    # 5. Articulated Flat Parapet Roof + Stepped Corner Piers + Rooftop HVAC & Sheet-Metal Ventilation Ducts!
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_edge = x in (x0, x1) or z in (z0, z1)
            is_pier_top = (x in pil_xs and z in (z0, z1)) or (z in pil_zs and x in (x0, x1))
            if on_edge:
                wb.set_block(x, 91, z, "gray_wool" if is_pier_top else "stone_bricks")
                wb.put_collapsible((x, 92, z), "stone_bricks", "up", (8, 8, 8, 8) if is_pier_top else (3, 3, 3, 3))
            else:
                t = (x - x0) / float(x1 - x0)
                dw = max(2, min(10, round(2 + t * 6)))
                de = max(2, min(10, round(2 + (t + 1.0 / (x1 - x0)) * 6)))
                wb.put_collapsible((x, 91, z), "cyan_terracotta" if (z - z0) % 4 == 0 else "gray_terracotta", "up", _up_ew(dw, de))

    # Central Rooftop HVAC Air Filtration Housing (X=-4335..-4330, Z=3084..3088, Y=91..93)
    for x in range(-4335, -4329):
        for z in range(3084, 3089):
            wb.set_block(x, 91, z, "cyan_concrete")
            if x == -4330 and z in (3085, 3087):
                wb.set_block(x, 92, z, "dispenser", facing="east", triggered="false")
            else:
                wb.set_block(x, 92, z, "cyan_terracotta")
            wb.put_collapsible((x, 93, z), "nether_bricks", "up", (5, 5, 5, 5))
    # Branching sheet-metal rooftop ventilation ducts & twin exhaust hoods to Surgery (North) & Recovery (South)!
    for dz in (3080, 3081, 3082, 3083, 3089, 3090, 3091, 3092):
        wb.put_collapsible((-4333, 91, dz), "cyan_concrete", "up", (12, 12, 12, 12))
    for hz in (3079, 3093):
        wb.set_block(-4333, 91, hz, "cyan_terracotta")
        wb.set_block(-4333, 92, hz, "dispenser", facing="north" if hz == 3079 else "south", triggered="false")
        wb.put_collapsible((-4333, 93, hz), "nether_bricks", "up", (4, 4, 4, 4))
    # East rooftop exhaust duct running toward Reception
    for dx in (-4329, -4328, -4327, -4326):
        wb.put_collapsible((dx, 91, 3086), "cyan_concrete", "up", (11, 11, 11, 11))
    wb.set_block(-4325, 91, 3086, "cyan_terracotta")
    wb.put_collapsible((-4325, 92, 3086), "nether_bricks", "up", (5, 5, 5, 5))

    # Monolithic ceiling beams inside Reception & Clinical Wing (ending at Z=3094 so South ceiling cable bus Z=3095 is 100% unbroken!)
    for bx in (-4336, -4331, -4325):
        wb.build_monolithic_beam(axis="z", span_min=z0 + 1, span_max=z1 - 2, cross_coord=bx, y_beam=y_ceil - 1, material="stone_bricks", depth=5)

    # 6. 100% CONNECTED CLINICAL ELECTRICAL BUS (dian_xiang_5 -> ALL 8 deng_1 lamps including Reception-corridor & Portico!)
    wb.route_bunker_cable((-4321, 88, 3077), (-4321, 89, 3077), mount="wall_east", require_min_len=2)
    wb.route_bunker_cable((-4321, 89, 3078), (-4321, 89, 3095), mount="ceiling")
    # Portico feeder branch through solid transom (-4320, 89, 3086) directly powering portico lamp (-4319, 89, 3086)!
    wb.set_block(-4320, 89, 3086, "raidpack:bunker_cable", axis="x", mount="ceiling")
    # South main ceiling bus at Y=89 (100% backed by solid Y=90 ceiling!)
    wb.route_bunker_cable((-4322, 89, 3095), (-4328, 89, 3095), mount="ceiling")
    wb.set_block(-4329, 89, 3095, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.route_bunker_cable((-4330, 89, 3095), (-4338, 89, 3095), mount="ceiling")
    # 4 continuous N-S ceiling trays strictly between beams (-4325, -4331, -4336)
    wb.route_bunker_cable((-4323, 89, 3094), (-4323, 89, 3078), mount="ceiling")
    wb.route_bunker_cable((-4327, 89, 3094), (-4327, 89, 3087), mount="ceiling")  # Powers (-4327, 89, 3086) lamp!
    for tx in (-4334, -4338):
        wb.route_bunker_cable((tx, 89, 3094), (tx, 89, 3078), mount="ceiling")
        wb.set_block(tx, 89, 3084, "raidpack:bunker_cable", axis="z", mount="ceiling")
        wb.set_block(tx, 89, 3088, "raidpack:bunker_cable", axis="z", mount="ceiling")

    w2_lamps = [
        # Reception & Waiting (3 lamps — ALL directly 6-adjacent to X=-4323 & X=-4327 trays!)
        (-4324, 89, 3081), (-4324, 89, 3091), (-4327, 89, 3086),
        # Examination / Surgery Room (2 lamps — directly 6-adjacent to X=-4338 & X=-4334 trays!)
        (-4339, 89, 3080), (-4333, 89, 3080),
        # Recovery Ward (2 lamps — directly 6-adjacent to X=-4338 & X=-4334 trays!)
        (-4339, 89, 3092), (-4333, 89, 3092),
        # East Ambulance Awning (1 entry lamp — directly 6-adjacent to (-4320, 89, 3086) feeder!)
        (-4319, 89, 3086),
    ]
    for lx, ly, lz in w2_lamps:
        _must_prop(wb, "deng_1", (lx, ly, lz), "east", role="Клинический светильник W2", group="Медблок W2", allow_floating=True)

    # 7. Purposeful Clinical Interiors via LayoutSolver (ZERO EMPTY_CENTER_HALL, ZERO rusty oil drums, medic facing door!)
    with wb.create_solver() as solver:
        solver.reserve_doorway((x1, FLOOR_Y, 3086), "west", depth=2, half_width=1)
        solver.reserve_doorway((-4329, FLOOR_Y, 3086), "east", depth=2, half_width=1)
        solver.reserve_doorway((-4335, FLOOR_Y, 3084), "north", depth=2, half_width=1)
        solver.reserve_doorway((-4335, FLOOR_Y, 3088), "south", depth=2, half_width=1)
        solver.reserve_doorway((-4324, FLOOR_Y, z0), "south", depth=1, half_width=1)
        solver.reserve_doorway((-4324, FLOOR_Y, z1), "north", depth=2, half_width=1)
        solver.reserve_corridor(-4340, -4321, FLOOR_Y, 3085, 3087, label="w2_main_corridor")

        # Main clinical electrical box at solid NE corner feeding W2 cable bus!
        _must_solve(solver.try_place_exact("dian_xiang_5", (-4321, FLOOR_Y, 3077), desired_front="west", role="Электрощит медблока", group="Медблок W2"), "w2_power_panel", solver)

        # (a) CLEAN RECEPTION & TRIAGE ISLAND (East, X=-4328..-4321)
        #     Island registration desk at Z=3080 facing SOUTH toward patients; medic chair BEHIND desk at Z=3079 facing SOUTH!
        rec_desk = _must_solve(solver.try_place_exact("sfz_zmzhuozi", (-4325, FLOOR_Y, 3080), desired_front="south", role="Островная стойка регистратуры", group="Приёмная W2"), "w2_reception_desk", solver)
        _must_solve(solver.try_place_exact("sfz_dengzi", (-4325, FLOOR_Y, 3079), desired_front="south", role="Стул дежурного медика (лицом к входу)", group="Приёмная W2", require_front_clear=False), "w2_reception_chair", solver)
        _must_solve(solver.place_tabletop("bi_ji_ben", rec_desk, dx=0, dz=0, desired_front="north", role="Медкомпьютер регистратуры", group="Приёмная W2"), "w2_reception_laptop", solver)
        _must_solve(solver.place_tabletop("sfz_taidengai", rec_desk, dx=1, dz=0, desired_front="south", role="Настольная лампа", group="Приёмная W2"), "w2_reception_lamp", solver)
        # Medical archive filing cabinets on SOLID North wall behind medic (NEVER blocking glazed East windows or North door!)
        _must_solve(solver.place_against_wall("sfz_wenjiangui", "north", z0, [-4328], FLOOR_Y, role="Картотека пациентов 1", group="Приёмная W2"), "w2_reception_arch1", solver)
        _must_solve(solver.place_against_wall("sfz_wenjiangui", "north", z0, [-4327], FLOOR_Y, role="Картотека пациентов 2", group="Приёмная W2"), "w2_reception_arch2", solver)
        _must_solve(solver.place_against_wall("yao_xiang_4", "west", -4329, [3081, 3080], FLOOR_Y, role="Медицинская стойка приёмной", group="Приёмная W2"), "w2_reception_console", solver)

        # Waiting Area on South (benches + sofa + central waiting coffee table breaking EMPTY_CENTER_HALL!)
        _must_solve(solver.place_against_wall("mu_deng_zi", "west", -4329, [3092, 3091], FLOOR_Y, role="Скамья ожидания", group="Приёмная W2"), "w2_waiting_bench", solver)
        _must_solve(solver.place_against_wall("sfz_changshafa", "east", x1, [3092, 3091], FLOOR_Y, role="Диван ожидания", group="Приёмная W2"), "w2_waiting_sofa", solver)
        _must_solve(solver.try_place_exact("sfz_zhuozi_2", (-4326, FLOOR_Y, 3092), raw_facing="north", role="Журнальный стол ожидания", group="Приёмная W2"), "w2_waiting_table", solver)
        _must_solve(solver.try_place_exact("sfz_lajitong", (-4321, FLOOR_Y, 3095), desired_front="west", role="Урна приёмной", group="Приёмная W2"), "w2_reception_bin", solver)
        _must_solve(solver.place_against_wall("sfz_xishouchi", "west", x0, [3086], FLOOR_Y, role="Умывальник коридора", group="Медблок W2"), "w2_corridor_sink", solver)

        # (b) EXAMINATION & SURGERY ROOM (NW, X=-4341..-4330, Z=3077..3083) — ALL cabinets facing INTO room!
        _must_solve(solver.try_place_exact("yi_liao_chuang", (-4336, FLOOR_Y, 3080), desired_front="south", role="Операционно-смотровой стол", group="Процедурная W2", require_front_clear=False), "w2_exam_bed", solver)
        _must_solve(solver.place_against_wall("yao_xiang_1", "north", z0, [-4339, -4338], FLOOR_Y, role="Медаппаратура", group="Процедурная W2"), "w2_exam_apparatus1", solver)
        _must_solve(solver.place_against_wall("yao_xiang_6", "north", z0, [-4335, -4334], FLOOR_Y, role="Диагностический шкаф", group="Процедурная W2"), "w2_exam_apparatus2", solver)
        _must_solve(solver.place_against_wall("yao_xiang_2", "north", z0, [-4332, -4331], FLOOR_Y, role="Тумба инструментов", group="Процедурная W2"), "w2_exam_cabinet", solver)
        _must_solve(solver.place_against_wall("sfz_bingxiang", "east", -4329, [3078, 3079], FLOOR_Y, role="Холодильник вакцин", group="Процедурная W2"), "w2_exam_fridge", solver)
        _must_solve(solver.place_against_wall("sfz_xishouchi", "west", x0, [3079], FLOOR_Y, role="Хирургическая мойка", group="Процедурная W2"), "w2_exam_sink", solver)
        _must_solve(solver.place_against_wall("sfz_yaojiazi", "west", x0, [3081, 3082], FLOOR_Y, role="Аптечный стеллаж", group="Процедурная W2"), "w2_exam_shelf", solver)
        _must_solve(solver.try_place_exact("sfz_dakaideyiliaoxiang", (-4331, FLOOR_Y, 3082), desired_front="west", role="Открытая аптечка хирурга", group="Процедурная W2"), "w2_exam_medkit", solver)
        _must_prop(wb, "sfz_qiangshangyiliaoxiang", (-4330, 87, 3083), "west", role="Настенная аптечка", group="Процедурная W2", allow_floating=True)

        # (c) RECOVERY WARD (SW, X=-4341..-4330, Z=3089..3095) — 3 Hospital Recovery Beds + anchored nurse chart table!
        _must_solve(solver.try_place_exact("yi_hu_chuang_1", (-4339, FLOOR_Y, 3094), desired_front="north", role="Больничная койка 1", group="Палата W2", require_front_clear=False), "w2_ward_bed1", solver)
        _must_solve(solver.try_place_exact("yi_hu_chuang_1", (-4335, FLOOR_Y, 3094), desired_front="north", role="Больничная койка 2", group="Палата W2", require_front_clear=False), "w2_ward_bed2", solver)
        _must_solve(solver.try_place_exact("yi_hu_chuang_1", (-4331, FLOOR_Y, 3094), desired_front="north", role="Больничная койка 3", group="Палата W2", require_front_clear=False), "w2_ward_bed3", solver)
        _must_solve(solver.place_against_wall("sfz_yaojiazi", "west", x0, [3090, 3091], FLOOR_Y, role="Полка медикаментов палаты", group="Палата W2"), "w2_ward_shelf", solver)
        _must_solve(solver.place_against_wall("yao_xiang_2", "east", -4329, [3090, 3091], FLOOR_Y, role="Пост медсестры", group="Палата W2"), "w2_ward_nurse_cab", solver)
        # Anchored nurse chart table + paired stool facing table (clear of ward doorway X=-4336..-4335!)
        _must_solve(solver.try_place_exact("sfz_zhuozi_3", (-4332, FLOOR_Y, 3091), desired_front="west", role="Стол обхода медсестры", group="Палата W2", require_front_clear=False), "w2_ward_chart_table", solver)
        _must_solve(solver.try_place_exact("sfz_dengzi", (-4333, FLOOR_Y, 3091), desired_front="east", role="Стул медсестры к столу", group="Палата W2", require_front_clear=False), "w2_ward_stool", solver)
        _must_solve(solver.try_place_exact("sfz_yiliaoxiangzi", (-4338, FLOOR_Y, 3091), desired_front="south", role="Медкейс палаты", group="Палата W2"), "w2_ward_medcase", solver)

        solver.place_floor_clutter_cluster(["sfz_sanluoyaopin_3", "sfz_wenjian_33"], (-4334, FLOOR_Y, 3082), radius=2, seed=211, group="Следы медблока")
        solver.place_floor_clutter_cluster(["sfz_sanluoyaopin_3", "sfz_laji_4"], (-4337, FLOOR_Y, 3091), radius=2, seed=212, group="Следы палаты")
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-4324, FLOOR_Y, 3083), radius=2, seed=213, group="Следы приёмной")


# =============================================================================
# BUILDING W3: MACHINE & MAINTENANCE SHOP (X=-4340..-4318, Z=3102..3124)
#   + EXTERIOR WEST CONCRETE GENERATOR PAD & LEAN-TO HOOD (X=-4345..-4341, Z=3106..3113)
#   - Tall industrial hall with glazed clerestory skylight monitor & 5x4m East drive-in door!
#   - 100% painted Soviet steel lathes (2x 1K62) + floor-standing radial pillar drill press!
#   - Central heavy assembly island breaking EMPTY_CENTER_HALL while keeping wide bay entry!
#   - 100% continuous electrical graph: Outdoor sfz_fadianji -> wall -> indoor dian_xiang_6 -> ALL 9 deng_1 lamps!
#   - ZERO sci-fi terminals (sfz_lantugongjutai) or Chinese-text pallet jacks (di_niu_1)!
# =============================================================================

def _build_soviet_lathe_ew(wb: StudioWorkbench, x_head: int, z: int, *, flip: bool = False):
    """Realistic 6-block Soviet 1K62 industrial screw-cutting lathe in PAINTED SOVIET STEEL (ZERO stone masonry!)."""
    xs = [x_head + i for i in range(6)] if not flip else [x_head - i for i in range(6)]
    # 1. Painted steel base pedestals, sump & chamfered chip bed at Y=86 (cyan_terracotta / redstone_ore / cyan_concrete!)
    wb.set_block(xs[0], 86, z, "redstone_ore")        # Heavy riveted steel headstock pedestal
    wb.set_block(xs[1], 86, z, "cyan_terracotta")     # Gearbox cabinet leg
    wb.put_collapsible((xs[2], 86, z), "cyan_concrete", "up", (10, 10, 10, 10))    # Ribbed steel swarf pan
    wb.put_collapsible((xs[3], 86, z), "cyan_concrete", "up", (10, 10, 10, 10))    # Leadscrew apron & bed
    wb.set_block(xs[4], 86, z, "cyan_terracotta")     # Carriage support steel cabinet
    wb.set_block(xs[5], 86, z, "redstone_ore")        # Tailstock steel pedestal
    # 2. Upper headstock motor, spindle chuck, turning bar & carriage at Y=87
    wb.set_block(xs[0], 87, z, "cyan_terracotta")     # Painted steel headstock housing
    wb.set_block(xs[0], 88, z, "iron_trapdoor", facing="north", half="bottom", open="false", waterlogged="false")
    chuck_fac = "west" if flip else "east"
    wb.set_block(xs[1], 87, z, "dispenser", facing=chuck_fac, triggered="false")   # 3-jaw chuck face
    wb.set_block(xs[2], 87, z, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
    wb.set_block(xs[3], 87, z, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
    wb.put_collapsible((xs[4], 87, z), "nether_bricks", "up", _up_ew(6, 13) if not flip else _up_ew(13, 6))    # Cross-slide toolpost
    wb.put_collapsible((xs[5], 87, z), "redstone_ore", "up", _up_ew(12, 5) if not flip else _up_ew(5, 12))     # Tailstock quill


def _build_radial_drill_press(wb: StudioWorkbench, x: int, z: int):
    """Floor-standing Soviet 2A55 industrial radial pillar drill press in painted steel (3x1 footprint, Y=86..88)."""
    # Heavy painted steel T-slot base plate & worktable at Y=86
    wb.set_block(x, 86, z, "redstone_ore")                                         # Heavy column base
    wb.put_collapsible((x + 1, 86, z), "cyan_terracotta", "up", (12, 12, 12, 12))  # Slotted steel drill table
    wb.put_collapsible((x + 2, 86, z), "cyan_concrete", "up", (7, 7, 7, 7))        # Coolant sump skirt
    # Heavy dark painted steel pillar column (Y=87..88) + vertical drill quill over worktable
    wb.set_block(x, 87, z, "redstone_ore")
    wb.set_block(x + 1, 87, z, "iron_bars", north="false", south="false", east="false", west="true", waterlogged="false")
    # Overhanging steel radial arm & drive motor gearbox at Y=88 (ZERO face=down uncovered warning!)
    wb.set_block(x, 88, z, "cyan_terracotta")                                      # Top column gearbox
    wb.set_block(x + 1, 88, z, "dispenser", facing="down", triggered="false")      # Spindle head motor
    wb.put_collapsible((x + 2, 88, z), "redstone_ore", "up", _up_ew(10, 4))        # Radial arm tip counterweight


def build_w3_machine_shop(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4340, -4318, 3102, 3124
    y_eave = 92

    # 1. Heavy oil-worn concrete workshop floor at GROUND_Y=85
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_crib = (-4339 <= x <= -4333 and 3103 <= z <= 3107)
            if in_crib:
                wb.set_block(x, GROUND_Y, z, "pink_glazed_terracotta")
            elif 3110 <= z <= 3116 and x >= -4334:
                wb.set_block(x, GROUND_Y, z, _floor_concrete(x, z, salt=313, heavy=True))
            else:
                wb.set_block(x, GROUND_Y, z, _floor_concrete(x, z, salt=311, heavy=False))

    # 2. Tall Industrial Masonry & Cladding Exterior Walls (Y=86..91) + Crisp Factory Glazing
    pil_xs = {x0, -4335, -4329, -4324, x1}
    pil_zs = {z0, 3109, 3117, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            is_pil = (on_x and on_z) or (on_x and z in pil_zs) or (on_z and x in pil_xs)
            for y in range(FLOOR_Y, y_eave):
                rel = y - FLOOR_Y
                if is_pil:
                    wb.set_block(x, y, z, "andesite" if rel == 0 else "gray_wool")
                elif rel == 0:
                    wb.set_block(x, y, z, "andesite")
                elif rel <= 3:
                    wb.set_block(x, y, z, _brick_wall(x, y, z, salt=303))
                else:
                    wb.set_block(x, y, z, "cyan_terracotta" if rel == 4 else "stone_bricks")

    # High factory ribbon windows (crisp real glass_pane industrial muntins!)
    for wx, za, zb in [(x0, 3104, 3107), (x0, 3111, 3115), (x0, 3119, 3122), (x1, 3104, 3107), (x1, 3119, 3122)]:
        for z in range(za, zb + 1):
            wb.set_block(wx, 88, z, "stone_bricks")
            _pane(wb, wx, 89, z, "z", "glass_pane")
            _pane(wb, wx, 90, z, "z", "glass_pane")
    for wz, xa, xb in [(z0, -4338, -4336), (z0, -4333, -4330), (z0, -4322, -4320), (z1, -4338, -4336), (z1, -4333, -4331), (z1, -4322, -4320)]:
        for x in range(xa, xb + 1):
            wb.set_block(x, 88, wz, "stone_bricks")
            _pane(wb, x, 89, wz, "x", "glass_pane")
            _pane(wb, x, 90, wz, "x", "glass_pane")

    # 3. Wide 5x4m East Drive-In Workshop Doorway (X=-4318, Z=3111..3115) + South & North Service Doors
    for z in range(3111, 3116):
        for y in range(86, 90):
            wb.set_block(x1, y, z, "air")
        wb.set_block(x1, GROUND_Y, z, "chiseled_stone_bricks")
        wb.set_block(x1, 90, z, "cyan_concrete")
        wb.set_block(x1, 91, z, "stone_bricks")
    for jz in (3110, 3116):
        for y in range(86, 90):
            wb.set_block(x1, y, jz, "emerald_ore")
    wb.put_collapsible((x1, 89, 3111), "stone_bricks", "down", _down_ns(14, 2))
    wb.put_collapsible((x1, 89, 3115), "stone_bricks", "down", _down_ns(2, 14))
    for z in range(3110, 3117):
        wb.put_collapsible((x1 + 1, 91, z), "stone_bricks", "down", _down_ew(10, 2))

    wb.cut_through_portal(wall_axis="z", wall_coord=z1, thickness=1, span_min=-4329, span_max=-4327, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4325, span_max=-4323, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)

    # 4. Pitched Corrugated Metal Roof + Raised Glazed Clerestory Skylight Monitor Lantern (Y=92..97)!
    def monitor_cutout(x: int, z: int) -> bool:
        return (-4337 <= x <= -4321 and 3111 <= z <= 3115)

    _build_pitched_roof_ew_ridge(
        wb, x0, x1, z0, z1, y_eave=y_eave,
        mat="nether_bricks", trim_mat="cyan_terracotta", gable_mat="bricks",
        pitch_per_m=0.30, overhang_x=1, overhang_z=1, breach_fn=monitor_cutout,
    )
    mx0, mx1, mz0, mz1 = -4337, -4321, 3111, 3115
    for x in range(mx0, mx1 + 1):
        for z in range(mz0, mz1 + 1):
            on_edge = x in (mx0, mx1) or z in (mz0, mz1)
            if on_edge:
                wb.set_block(x, 94, z, "stone_bricks")
                if z in (mz0, mz1) and mx0 < x < mx1:
                    if (x - mx0) % 4 == 0:
                        wb.set_block(x, 95, z, "gray_terracotta")
                    else:
                        _pane(wb, x, 95, z, "x", "glass_pane")
                else:
                    wb.set_block(x, 95, z, "cyan_terracotta")
            d_mid = abs(z - 3113)
            dn = 16 if d_mid == 0 else (14 if z < 3113 else 8)
            ds = 16 if d_mid == 0 else (8 if z < 3113 else 14)
            wb.put_collapsible((x, 96, z), "nether_bricks" if d_mid > 0 else "cyan_terracotta", "up", _up_ns(dn, ds))
            if d_mid == 0:
                wb.put_collapsible((x, 97, z), "cyan_terracotta", "up", (4, 4, 4, 4))

    # 5. Structural Ceiling Truss Grid (Y=91) + 2-Piece Flanged Hoist I-Beam (ZERO UNCOVERED_CEILING_FRAME!)
    # Solid transverse concrete tie-beams at Y=91 (full-height solid stone_bricks so zero daylight leak or uncovered frame warning!)
    for bx in (-4336, -4331, -4326, -4321):
        for z in range(z0 + 1, z1):
            wb.set_block(bx, 91, z, "stone_bricks")
    # Solid longitudinal structural purlins at Y=91 along Z=3109, Z=3118 & West collector X=-4339 (backs overhead cable grid 100%!)
    for x in range(x0 + 1, x1):
        wb.set_block(x, 91, 3109, "stone_bricks")
        wb.set_block(x, 91, 3118, "stone_bricks")
        # 2-Piece Flanged Overhead Yellow-Black Hoist I-Beam («Кран-балка») at Z=3113 (starts X=-4338 so West cable X=-4339 stays 100% continuous!)
        wb.set_block(x, 91, 3113, "cyan_terracotta")
        if x >= x0 + 2:
            mat_g = "nether_bricks" if x in (x0 + 2, x1 - 1, -4327) else "emerald_ore"
            wb.put_collapsible((x, 90, 3113), mat_g, "down", (8, 8, 8, 8))
    for z in range(3109, 3119):
        wb.set_block(-4339, 91, z, "stone_bricks")

    # 6. NW Glass-Walled Foreman & Tool Crib (X=-4339..-4332, Z=3103..3108, solid ceiling Y=90)
    for x in range(-4339, -4331):
        for z in range(3103, 3109):
            wb.set_block(x, 90, z, "stone_bricks" if (x == -4332 or z == 3108) else "purple_glazed_terracotta")
    for z in range(3103, 3109):
        wb.set_block(-4332, 86, z, "bricks")
        wb.set_block(-4332, 87, z, "stone_bricks")
        _pane(wb, -4332, 88, z, "z", "glass_pane")
        wb.set_block(-4332, 89, z, "stone_bricks")
    for x in range(-4339, -4332):
        wb.set_block(x, 86, 3108, "bricks")
        wb.set_block(x, 87, 3108, "stone_bricks")
        _pane(wb, x, 88, 3108, "x", "glass_pane")
        wb.set_block(x, 89, 3108, "stone_bricks")
    wb.cut_through_portal(wall_axis="z", wall_coord=3108, thickness=1, span_min=-4335, span_max=-4334, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)

    # 7. EXTERIOR WEST CONCRETE GENERATOR PAD & SLEEK GROUNDED SLOPED LEAN-TO HOOD (X=-4345..-4341, Z=3106..3113)
    for x in range(-4345, -4340):
        for z in range(3106, 3114):
            on_edge = x == -4345 or z in (3106, 3113)
            wb.set_block(x, GROUND_Y, z, "chiseled_stone_bricks" if on_edge else "smooth_stone")
    for pz in (3106, 3113):
        wb.set_block(-4345, 86, pz, "stone_bricks")
        _put_framed_post(wb, (-4345, 87, pz), "nether_bricks", axis="y")
        _put_framed_post(wb, (-4345, 88, pz), "nether_bricks", axis="y")
    for z in range(3106, 3114):
        mat_s = "cyan_terracotta" if z in (3106, 3113) else "nether_bricks"
        wb.put_collapsible((-4341, 89, z), mat_s, "up", _up_ew(13, 16))
        wb.put_collapsible((-4342, 89, z), mat_s, "up", _up_ew(10, 13))
        wb.put_collapsible((-4343, 89, z), mat_s, "up", _up_ew(7, 10))
        wb.put_collapsible((-4344, 89, z), mat_s, "up", _up_ew(4, 7))
        wb.put_collapsible((-4345, 89, z), mat_s, "up", _up_ew(2, 4))

    # 8. 100% CONTINUOUS W3 ELECTRICAL GRAPH (Outdoor sfz_fadianji -> Canopy Conduit -> Through Wall -> Indoor dian_xiang_6 -> Overhead Ceiling Grid -> ALL 9 deng_1 Lamps!)
    # Canopy overhead conduit directly from generator top (-4342, 86..87, 3110) through wall (-4340, 88, 3110) into indoor switchgear top (-4339, 87, 3110)!
    wb.set_block(-4340, 89, 3110, "stone_bricks")
    wb.set_block(-4340, 90, 3110, "stone_bricks")
    wb.set_block(-4342, 87, 3110, "raidpack:bunker_cable", axis="y", mount="ceiling")
    wb.set_block(-4342, 88, 3110, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4341, 88, 3110, "raidpack:bunker_cable", axis="x", mount="ceiling")
    wb.set_block(-4340, 88, 3110, "raidpack:bunker_cable", axis="x", mount="ceiling")
    # Indoor vertical steel riser directly above dian_xiang_6 (-4339, 86..87, 3110) up solid pilaster to Y=90 overhead cable grid!
    wb.set_block(-4339, 88, 3110, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4339, 89, 3110, "raidpack:bunker_cable", axis="y", mount="wall_west")
    wb.set_block(-4339, 90, 3110, "raidpack:bunker_cable", axis="y", mount="wall_west")
    # Tool Crib branch at Y=89 from riser (-4339, 89, 3110) -> North into Tool Crib ceiling -> lamp (-4336, 89, 3105)!
    wb.set_block(-4339, 89, 3109, "raidpack:bunker_cable", axis="z", mount="wall_west")
    wb.set_block(-4339, 89, 3108, "raidpack:bunker_cable", axis="z", mount="wall_west")
    wb.route_bunker_cable((-4339, 89, 3107), (-4339, 89, 3105), mount="ceiling")
    wb.route_bunker_cable((-4338, 89, 3105), (-4337, 89, 3105), mount="ceiling", require_min_len=2)
    # Main Shop Overhead Cable Grid at Y=90 (100% backed by solid Y=91 longitudinal stone_bricks purlins, ZERO breaks!)
    wb.route_bunker_cable((-4339, 90, 3109), (-4339, 90, 3118), mount="ceiling")
    wb.route_bunker_cable((-4338, 90, 3109), (-4321, 90, 3109), mount="ceiling")
    wb.route_bunker_cable((-4338, 90, 3118), (-4321, 90, 3118), mount="ceiling")

    # 9 Bright Industrial deng_1 Overhead Shop Lamps (ALL 9 directly 6-adjacent to the Y=90/89 cable grid!)
    shop_lamp_coords = [
        (-4338, 90, 3115),  # West bay over switchgear (adjacent to X=-4339 collector, clear of Z=3113 hoist beam!)
        (-4331, 90, 3108), (-4326, 90, 3108), (-4321, 90, 3108),  # North bay (adjacent to Z=3109 bus, clear of Tool Crib!)
        (-4336, 90, 3119), (-4331, 90, 3119), (-4326, 90, 3119), (-4321, 90, 3119),  # South bay (adjacent to Z=3118 bus!)
    ]
    for lx, ly, lz in shop_lamp_coords:
        wb.set_block(lx, ly + 1, lz, "stone_bricks")
        _must_prop(wb, "deng_1", (lx, ly, lz), "east", role="Промышленный светильник цеха", group="Мастерская W3", allow_floating=True)
    _must_prop(wb, "deng_1", (-4336, 89, 3105), "east", role="Светильник инструменталки", group="Инструменталка W3", allow_floating=True)

    # 9. Painted-Steel Multi-Block Soviet 1K62 Lathes (x2), Radial Pillar Drill Press & Engine Overhaul Stand under Hoist!
    _build_soviet_lathe_ew(wb, -4329, 3107, flip=False)   # NE Bay Lathe #1 (X=-4329..-4324, Z=3107)
    _build_soviet_lathe_ew(wb, -4337, 3118, flip=False)   # SW Bay Lathe #2 (X=-4337..-4332, Z=3118)
    _build_radial_drill_press(wb, -4324, 3118)             # SE Bay 3-block Radial Pillar Drill Press (X=-4324..-4322, Z=3118)
    # Compact Heavy Steel Engine/Gearbox Overhaul Cradle directly beneath overhead hoist beam (X=-4324, Z=3113)
    # Breaks East bay 8x8m empty square to ZERO EMPTY_CENTER_HALL while keeping wide 4-5m bay entry & 3-4m side loops!
    wb.set_block(-4324, 86, 3113, "cyan_terracotta")
    wb.put_collapsible((-4324, 87, 3113), "redstone_ore", "up", (12, 12, 12, 12))
    wb.put_collapsible((-4325, 86, 3113), "nether_bricks", "up", (8, 8, 8, 8))

    # 10. Purposeful Machinery, Generator, Switchgear, Central Assembly Island & Soviet Workbenches via LayoutSolver
    with wb.create_solver() as solver:
        solver.reserve_doorway((x1, FLOOR_Y, 3113), "west", depth=2, half_width=2)
        solver.reserve_doorway((-4328, FLOOR_Y, z1), "north", depth=2, half_width=1)
        solver.reserve_doorway((-4324, FLOOR_Y, z0), "south", depth=1, half_width=1)
        solver.reserve_doorway((-4335, FLOOR_Y, 3108), "south", depth=2, half_width=1)
        # Wide clear East drive-in entry apron (-4323..-4319) + dual loops around central assembly & engine cradle!
        solver.reserve_corridor(-4323, -4319, FLOOR_Y, 3111, 3115, label="w3_east_drive_in_apron")
        solver.reserve_corridor(-4337, -4325, FLOOR_Y, 3110, 3111, label="w3_north_loop")
        solver.reserve_corridor(-4337, -4325, FLOOR_Y, 3115, 3116, label="w3_south_loop")
        solver.reserve_corridor(-4329, -4327, FLOOR_Y, 3116, 3123, label="w3_south_service_aisle")
        solver.reserve_corridor(-4348, -4346, FLOOR_Y, 3104, 3124, label="w3_west_fence_clearance")

        # EXTERIOR DIESEL GENERATOR positioned directly under canopy conduit (-4342, 88, 3110)!
        _must_solve(solver.try_place_exact("sfz_fadianji", (-4342, FLOOR_Y, 3110), desired_front="west", role="Наружный дизель-генератор W3", group="Генераторная W3"), "w3_ext_generator", solver)
        _must_solve(solver.try_place_exact("sfz_dishangdeqiyoutong", (-4343, FLOOR_Y, 3107), desired_front="west", role="Канистра дизеля", group="Генераторная W3"), "w3_ext_jerrycan", solver)
        _must_solve(solver.try_place_exact("sfz_youtong", (-4343, FLOOR_Y, 3112), desired_front="west", role="Бочка топлива у генератора", group="Генераторная W3"), "w3_ext_fueldrum", solver)

        # INDOOR SWITCHGEAR right below vertical conduit riser (-4339, 88..90, 3110)!
        _must_solve(solver.place_against_wall("dian_xiang_6", "west", x0, [3110, 3111], FLOOR_Y, role="Вводной щит от генератора", group="Мастерская W3"), "w3_indoor_switchgear", solver)

        # CENTRAL HEAVY ASSEMBLY & MACHINING WORKBENCH ISLAND (breaks EMPTY_CENTER_HALL while keeping wide bay loops!)
        _must_solve(solver.try_place_exact("gong_zuo_tai_2", (-4331, FLOOR_Y, 3113), desired_front="south", role="Центральный сборочный верстак", group="Центральный остров W3"), "w3_center_bench", solver)
        _must_solve(solver.try_place_exact("wu_zi_xiang_3", (-4328, FLOOR_Y, 3113), desired_front="east", role="Инструментальная тележка механика", group="Центральный остров W3"), "w3_center_cart", solver)
        _must_solve(solver.try_place_exact("sfz_gangguandui", (-4335, FLOOR_Y, 3113), desired_front="east", role="Заготовки стальных труб", group="Центральный остров W3"), "w3_center_pipes", solver)

        # FOREMAN / TOOL CRIB (NW, X=-4339..-4333, Z=3103..3107 — desk flush against north wall!)
        f_desk = _must_solve(solver.try_place_exact("sfz_zmzhuozi", (-4336, FLOOR_Y, 3103), desired_front="south", role="Стол мастера цеха", group="Инструменталка W3"), "w3_foreman_desk", solver)
        _must_solve(solver.try_place_exact("sfz_dengzi", (f_desk.pos[0], FLOOR_Y, f_desk.pos[2] + 1), desired_front="north", role="Стул мастера", group="Инструменталка W3", require_front_clear=False), "w3_foreman_chair", solver)
        _must_solve(solver.place_tabletop("bi_ji_ben", f_desk, dx=0, dz=0, desired_front="south", role="Журнал ремонта", group="Инструменталка W3"), "w3_foreman_laptop", solver)
        _must_solve(solver.place_tabletop("sfz_taidengai", f_desk, dx=-1, dz=0, desired_front="south", role="Лампа мастера", group="Инструменталка W3"), "w3_foreman_lamp", solver)
        _must_solve(solver.place_against_wall("sfz_wenjiangui", "west", x0, [3105, 3106], FLOOR_Y, role="Чертежи и техдокументация", group="Инструменталка W3"), "w3_foreman_archive", solver)
        _must_solve(solver.place_against_wall("sfz_baoxiangui", "north", z0, [-4339], FLOOR_Y, role="Сейф инструменталки", group="Инструменталка W3"), "w3_foreman_safe", solver)
        _must_solve(solver.place_against_wall("sfz_huojiaman", "east", -4332, [3104, 3105], FLOOR_Y, role="Полка специнструмента", group="Инструменталка W3"), "w3_foreman_shelf", solver)

        # SOVIET PERIMETER WORKBENCHES, TOOL CHESTS, PARTS RACKS & CRATES (ZERO sci-fi holo-bench or Chinese pallet jack!)
        _must_solve(solver.place_against_wall("gong_zuo_tai_8", "south", z1, [-4336, -4335], FLOOR_Y, role="Слесарный верстак с инструментальным щитом", group="Мастерская W3"), "w3_bench_sw", solver)
        _must_solve(solver.place_against_wall("gong_zuo_tai_7", "south", z1, [-4323, -4322], FLOOR_Y, role="Слесарный верстак с тисками", group="Мастерская W3"), "w3_bench_se", solver)
        _must_solve(solver.place_against_wall("sfz_daxinggongjuxiang", "south", z1, [-4332, -4331], FLOOR_Y, role="Тяжёлый инструментальный ящик", group="Мастерская W3"), "w3_toolchest_s", solver)
        _must_solve(solver.place_against_wall("gong_zuo_tai_3", "north", z0, [-4329, -4328], FLOOR_Y, role="Заточной и контрольный верстак", group="Мастерская W3"), "w3_bench_n", solver)
        # Flush against East wall X=-4318 (eliminates pointless 1-block gap at X=-4319!)
        _must_solve(solver.place_against_wall("sfz_duidiepeijianxiang", "east", x1, [3104, 3105], FLOOR_Y, role="Штабель запчастей", group="Мастерская W3"), "w3_parts_ne", solver)
        _must_solve(solver.place_against_wall("you_tong_1", "east", x1, [3107, 3108], FLOOR_Y, role="Бочки СОЖ", group="Мастерская W3"), "w3_oil_drums", solver)
        _must_solve(solver.place_against_wall("wu_zi_xiang_11", "east", x1, [3119, 3120], FLOOR_Y, role="Ящик промышленных узлов", group="Мастерская W3"), "w3_east_crate", solver)
        _must_solve(solver.place_against_wall("huo_jia_3", "west", x0, [3115, 3116], FLOOR_Y, role="Стеллаж деталей", group="Мастерская W3"), "w3_rack_w", solver)
        _must_solve(solver.place_against_wall("tie_jia_1", "west", x0, [3120, 3121], FLOOR_Y, role="Стеллаж заготовок", group="Мастерская W3"), "w3_rack_sw", solver)
        # Lathe #1, Lathe #2 & Radial Drill local mechanic toolboxes (breaks final 7x7m W3 aisle square while leaving 3m door route clear!)
        _must_solve(solver.try_place_exact("sfz_gongjuxiang", (-4326, FLOOR_Y, 3109), desired_front="south", role="Ящик резцов у станка 1", group="Мастерская W3"), "w3_box_lathe1", solver)
        _must_solve(solver.try_place_exact("sfz_peijianxiang", (-4334, FLOOR_Y, 3120), desired_front="north", role="Ящик деталей у станка 2", group="Мастерская W3"), "w3_box_lathe2", solver)
        _must_solve(solver.try_place_exact("sfz_gongjuxiang", (-4325, FLOOR_Y, 3118), desired_front="north", role="Ящик свёрл у радиально-сверлильного станка", group="Мастерская W3"), "w3_box_drill", solver)
        _must_solve(solver.try_place_exact("sfz_luntai_2", (-4320, FLOOR_Y, 3122), desired_front="north", role="Покрышка в ремонтной зоне", group="Мастерская W3"), "w3_tire_se", solver)

        place_debris_for_theme(solver, "industrial", [(-4328, FLOOR_Y, 3109), (-4335, FLOOR_Y, 3120), (-4324, FLOOR_Y, 3121), (-4336, FLOOR_Y, 3106)], radius=2)
        solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_lajidai"], (-4344, FLOOR_Y, 3112), radius=2, seed=319, group="Площадка генератора")


# =============================================================================
# BUILDING W4: SHELLED RUIN & STALKER OUTPOST (X=-4342..-4319, Z=3130..3151)
#   - 3 sleek continuous 45-deg fallen FramedBlocks rafters plunging unbroken from roof rim
#     (Z=3137, Y=91) right into floor brick/timber rubble (Z=3141, Y=86..87) — ZERO sawtooth comb!
#   - ZERO bright-orange fresh brick pallets (sfz_yiduizhuantou)!
#   - EXACTLY ONE safe campfire (sfz_gouhuo) strictly UNDER OPEN SKY + L-shaped brick windbreak!
# =============================================================================

def build_w4_shelled_ruin_outpost(wb: StudioWorkbench):
    x0, x1, z0, z1 = -4342, -4319, 3130, 3151
    y_eave = 91

    # 1. Weathered cracked/mossy ruin floor + scorched campfire hearth at (-4335, 85, 3143)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            in_ne = (x >= -4333 and z <= 3137)
            if in_ne:
                wb.set_block(x, GROUND_Y, z, _floor_concrete(x, z, salt=441, heavy=True))
            else:
                h = det_hash(x, 85, z, 444)
                wb.set_block(x, GROUND_Y, z, "mossy_cobblestone" if h < 0.25 else ("cobblestone" if h < 0.65 else "stone"))
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            wb.set_block(-4335 + dx, GROUND_Y, 3143 + dz, "netherrack" if (dx == 0 and dz == 0) else "clay")

    # 2. Jagged Artillery-Blasted Brick Shell Walls
    pil_xs = {x0, -4336, -4330, -4324, x1}
    pil_zs = {z0, 3137, 3144, z1}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            if x == x0 and 3133 <= z <= 3138:
                continue
            if (x == x1 and z >= 3145) or (z == z1 and x >= -4326):
                continue
            in_ne_shell = (x >= -4334 and z <= 3137)
            if in_ne_shell:
                max_y = y_eave
            elif z == z0 and x < -4334:
                max_y = FLOOR_Y + max(2, 5 - ((-4334 - x) // 2))
            elif x == x0 and z > 3138:
                max_y = FLOOR_Y + (3 if z <= 3145 else 2)
            elif z == z1:
                max_y = FLOOR_Y + int(1 + abs(math.sin(x * 0.55)) * 2.5)
            else:
                max_y = FLOOR_Y + max(2, 5 - ((z - 3137) // 2))

            is_pil = (on_x and on_z) or (on_x and z in pil_zs) or (on_z and x in pil_xs)
            for y in range(FLOOR_Y, max_y):
                rel = y - FLOOR_Y
                if is_pil:
                    wb.set_block(x, y, z, "andesite" if rel == 0 else "gray_wool")
                elif rel == 0:
                    wb.set_block(x, y, z, "andesite")
                else:
                    h = det_hash(x, y, z, 461)
                    wb.set_block(x, y, z, "bricks" if h < 0.68 else ("cracked_stone_bricks" if h < 0.88 else "cobblestone"))
            if not in_ne_shell and max_y < y_eave and max_y >= FLOOR_Y + 2:
                d_cap = 5 + int(det_hash(x, max_y, z, 465) * 8)
                wb.put_collapsible((x, max_y, z), "bricks" if det_hash(x, 1, z, 466) < 0.6 else "cobblestone", "up", (d_cap, max(2, d_cap - 3), max(2, d_cap - 2), d_cap))

    wb.cut_through_portal(wall_axis="x", wall_coord=x1, thickness=1, span_min=3133, span_max=3135, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4328, span_max=-4326, y_floor=FLOOR_Y, height=3, frame_mat="nether_bricks", arch_chamfer=False)

    # 3. Partial Surviving NE Pitched Roof (ONLY X=-4334..-4319, Z=3130..3137 — 100% OPEN SKY over Campfire!)
    def w4_open_sky(x: int, z: int) -> bool:
        if x < -4334 or z > 3137:
            return True
        if (x - (-4334)) + (3137 - z) < 3:
            return True
        return False

    _build_pitched_roof_ew_ridge(
        wb, -4334, x1, z0, 3137, y_eave=y_eave,
        mat="red_wool", trim_mat="nether_bricks", gable_mat="bricks",
        pitch_per_m=0.30, overhang_x=1, overhang_z=0, breach_fn=w4_open_sky,
    )
    for z in range(3130, 3136):
        h_rib = y_eave if z <= 3134 else 89
        for y in range(FLOOR_Y, h_rib):
            wb.set_block(-4334, y, z, "bricks" if y < h_rib - 1 else "cracked_stone_bricks")

    # 4. REAL 3D MASONRY RUBBLE MOUNDS (keeping campfire zone & breach routes 100% clear!)
    def keep_clear_w4(x: int, z: int) -> bool:
        if 3133 <= z <= 3138 and x <= -4335:
            return True
        if -4338 <= x <= -4332 and 3140 <= z <= 3146:
            return True
        if -4326 <= x <= -4319 and 3145 <= z <= 3151:
            return True
        if -4329 <= x <= -4325 and z <= 3135:
            return True
        if x >= -4323 and 3132 <= z <= 3136:
            return True
        return False

    _add_rubble_mound(wb, -4328, 3149, radius=2.8, max_h=2, salt=480, skip_fn=keep_clear_w4)
    _add_rubble_mound(wb, -4320, 3142, radius=2.4, max_h=2, salt=481, skip_fn=keep_clear_w4)
    _add_rubble_mound(wb, -4340, 3131, radius=2.2, max_h=2, salt=482, skip_fn=keep_clear_w4)
    _add_rubble_mound(wb, -4326, 3142, radius=2.4, max_h=1, salt=483, skip_fn=keep_clear_w4)

    # 5. THREE CONTINUOUS GROUNDED 45-DEG FALLEN ROOF RAFTERS (unbroken from roof rim Z=3137@Y=91 straight into floor rubble Z=3141@Y=86!)
    for idx, rx in enumerate((-4329, -4326, -4323)):
        rmat = "nether_bricks" if idx == 1 else "spruce_wood"
        # Solid beam socket anchored into roof rim at Z=3137, Y=91
        wb.set_block(rx, 91, 3137, "nether_bricks")
        # Continuous thin 45-deg sloping beam: every block's North edge meets previous block's South edge seamlessly!
        wb.put_collapsible((rx, 90, 3138), rmat, "up", _up_ns(16, 4))
        wb.put_collapsible((rx, 89, 3139), rmat, "up", _up_ns(16, 4))
        wb.put_collapsible((rx, 88, 3140), rmat, "up", _up_ns(16, 4))
        wb.put_collapsible((rx, 87, 3141), rmat, "up", _up_ns(16, 4))
        # Grounded masonry & splintered beam landing directly on floor Y=86!
        wb.set_block(rx, 86, 3141, "cracked_stone_bricks")
        wb.put_collapsible((rx, 86, 3142), rmat, "up", _up_ns(14, 3))

    # 6. BROKEN L-SHAPED MASONRY WINDBREAK SHELTERING THE OPEN-SKY CAMPFIRE
    for z in range(3141, 3148):
        h_wb = 3 if 3142 <= z <= 3146 else 2
        for y in range(FLOOR_Y, FLOOR_Y + h_wb):
            wb.set_block(-4339, y, z, "bricks" if y < FLOOR_Y + 2 else "cracked_stone_bricks")
    for x in range(-4339, -4332):
        h_wb = 3 if -4338 <= x <= -4334 else 2
        for y in range(FLOOR_Y, FLOOR_Y + h_wb):
            wb.set_block(x, y, 3147, "bricks" if y < FLOOR_Y + 2 else "cracked_stone_bricks")
    wb.put_collapsible((-4339, 88, 3141), "bricks", "up", _up_ns(3, 12))
    wb.put_collapsible((-4333, 88, 3147), "bricks", "up", _up_ew(12, 3))

    # Firewood log benches around the SINGLE open-sky campfire (spruce_wood bark on all sides!)
    wb.set_block(-4337, FLOOR_Y, 3142, "spruce_wood", axis="z")
    wb.set_block(-4337, FLOOR_Y, 3143, "spruce_wood", axis="z")
    wb.set_block(-4335, FLOOR_Y, 3145, "spruce_wood", axis="x")
    wb.set_block(-4334, FLOOR_Y, 3145, "spruce_wood", axis="x")

    # 7. Stalker Campfire Outpost & Salvage Stash via LayoutSolver (EXACTLY ONE campfire, OPEN SKY, ZERO bright-orange brick pallets!)
    with wb.create_solver() as solver:
        solver.reserve_corridor(-4343, -4335, FLOOR_Y, 3134, 3138, label="w4_west_breach_route")
        solver.reserve_corridor(-4326, -4318, FLOOR_Y, 3145, 3150, label="w4_se_breach_route")
        solver.reserve_corridor(-4336, -4333, FLOOR_Y, 3140, 3142, label="w4_campfire_approach")
        solver.reserve_doorway((x1, FLOOR_Y, 3134), "west", depth=2, half_width=1)
        solver.reserve_doorway((-4327, FLOOR_Y, z0), "south", depth=2, half_width=1)

        _must_solve(solver.try_place_exact("sfz_gouhuo", (-4335, FLOOR_Y, 3143), desired_front="south", role="Единственный безопасный костёр под открытым небом", group="Привал сталкеров W4"), "w4_single_campfire", solver)
        _must_solve(solver.try_place_exact("sfz_dengzi", (-4333, FLOOR_Y, 3143), desired_front="west", role="Табурет у костра", group="Привал сталкеров W4", require_front_clear=False), "w4_camp_stool", solver)
        _must_solve(solver.try_place_exact("sfz_chuangdian_2", (-4338, FLOOR_Y, 3143), raw_facing="north", role="Спальник сталкера", group="Привал сталкеров W4"), "w4_camp_sleepmat", solver)
        _must_solve(solver.try_place_exact("sfz_mubanchuang_2", (-4336, FLOOR_Y, 3146), raw_facing="east", role="Настил для сна", group="Привал сталкеров W4", require_front_clear=False), "w4_camp_cot", solver)
        _must_solve(solver.try_place_exact("sfz_lvsebeibao", (-4338, FLOOR_Y, 3141), desired_front="east", role="Рюкзак сталкера 1", group="Привал сталкеров W4"), "w4_camp_bag1", solver)
        _must_solve(solver.try_place_exact("sfz_heisebeibao", (-4338, FLOOR_Y, 3146), desired_front="north", role="Рюкзак сталкера 2", group="Привал сталкеров W4"), "w4_camp_bag2", solver)
        _must_solve(solver.try_place_exact("sfz_csdanyaoxiang", (-4333, FLOOR_Y, 3146), desired_front="north", role="Схрон боеприпасов", group="Привал сталкеров W4"), "w4_camp_ammo", solver)
        _must_solve(solver.try_place_exact("sfz_cangkuxiangzi", (-4332, FLOOR_Y, 3145), desired_front="west", role="Ящик припасов привала", group="Привал сталкеров W4"), "w4_camp_stash", solver)

        # Surviving NE roofed corner
        _must_solve(solver.place_against_wall("sfz_cangkuxiangzi", "north", z0, [-4332, -4331], FLOOR_Y, role="Уцелевший ящик", group="Руина W4"), "w4_ne_crate", solver)
        _must_solve(solver.place_against_wall("sfz_huojiaman", "north", z0, [-4322, -4321], FLOOR_Y, role="Стеллаж руины", group="Руина W4"), "w4_ne_shelf", solver)
        _must_solve(solver.try_place_exact("sfz_gongjuxiang", (-4332, FLOOR_Y, 3134), desired_front="east", role="Ящик инструментов", group="Руина W4"), "w4_ne_toolbox", solver)
        _must_solve(solver.try_place_exact("sfz_youtong", (-4320, FLOOR_Y, 3131), desired_front="south", role="Ржавая бочка в углу", group="Руина W4"), "w4_ne_drum", solver)

        # Weathered masonry & splintered wood debris (ZERO bright-orange fresh brick pallets sfz_yiduizhuantou!)
        solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_shuipinglaji", "sfz_laji_4"], (-4334, FLOOR_Y, 3142), radius=2, seed=491, group="Следы привала")
        solver.place_floor_clutter_cluster(["sfz_dishangsanluodezhuantou", "sfz_dishangsanluodemuban", "sfz_dishangsanluodezhuantou", "sfz_laji_5"], (-4324, FLOOR_Y, 3144), radius=3, seed=492, group="Обломки руины")
        solver.place_floor_clutter_cluster(["sfz_dishangsanluodezhuantou", "sfz_dishangsanluodemuban"], (-4339, FLOOR_Y, 3138), radius=2, seed=493, group="Обломки пролома")


# =============================================================================
# STRICT POST-BUILD SELF-ASSERTIONS (Materials, Electrical BFS, Open-Sky, East Seam, Fence)
# =============================================================================

def assert_design_invariants(wb: StudioWorkbench):
    # 1. Zero banned blocks (direct or FramedBlocks camo) & zero banned props
    for pos, blk in wb.edits.items():
        assert wb.in_bounds(pos), f"OUT-OF-BOUNDS EDIT at {pos}"
        name = get(blk, "Name", "")
        assert name not in STRICT_BANNED_BLOCKS, f"STRICT BANNED BLOCK {name} at {pos}"
        if name.startswith("framedblocks:"):
            camo = framed_camo_state(wb.bes.get(pos))[0]
            assert camo not in STRICT_BANNED_BLOCKS, f"STRICT BANNED FRAMED CAMO {camo} at {pos}"
    for p in wb.prop_log:
        assert p["id"] not in BANNED_PROPS, f"BANNED PROP {p}"

    # 2. East Seam X=-4316 (Z=3048..3153) completely unbricked & paved; South PO-2 fence sealed at (-4316, 86..89, 3154)!
    for z in range(3048, 3154):
        assert wb.name((-4316, GROUND_Y, z)) not in AIR, f"Unpaved east seam at (-4316, 85, {z})"
        for y in range(FLOOR_Y, 108):
            cur = wb.name((-4316, y, z))
            assert cur in AIR, f"OBSTRUCTION ON SHARED EAST SEAM (-4316, {y}, {z}) = {cur}"
    assert wb.name((-4316, 86, 3154)) == "minecraft:andesite", "South perimeter PO-2 base missing at (-4316, 86, 3154)"
    assert wb.name((-4316, 87, 3154)) == "minecraft:brown_terracotta", "South perimeter PO-2 panel missing at (-4316, 87, 3154)"
    assert wb.name((-4316, 88, 3154)) == "minecraft:brown_terracotta", "South perimeter PO-2 panel missing at (-4316, 88, 3154)"
    assert wb.name((-4316, 89, 3154)) == "zcraft_decorations:sfz_tiesiwang", "South perimeter barbed wire missing at (-4316, 89, 3154)"

    # 3. ZERO cobwebs left anywhere inside X=-4368..-4316, Z=3048..3156
    for x in range(-4368, -4315):
        for z in range(3048, 3157):
            for y in range(FLOOR_Y, 96):
                assert wb.name((x, y, z)) != "minecraft:cobweb", f"LEFT-OVER COBWEB at {(x, y, z)}"

    # 4. EXACTLY ONE campfire/fire source across entire sector, and 100% OPEN SKY directly above it!
    fire_props = [p for p in wb.prop_log if p["id"] in ("sfz_gouhuo", "sfz_ranhaodetietong")]
    assert len(fire_props) == 1, f"Expected EXACTLY 1 campfire across sector, got {len(fire_props)}: {fire_props}"
    fx, fy, fz = fire_props[0]["pos"]
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            for y in range(fy + 1, 108):
                above = wb.name((fx + dx, y, fz + dz))
                assert above in AIR, f"CAMPFIRE AT {(fx, fy, fz)} NOT OPEN SKY: {above} at {(fx+dx, y, fz+dz)}"

    # 5. ZERO rusty oil drums in W2 Medbay!
    for p in wb.prop_log:
        if p["id"] == "sfz_youtong" and 3076 <= p["pos"][2] <= 3096:
            raise AssertionError(f"Rusty oil drum sfz_youtong forbidden in W2 Medbay: {p}")

    # 6. STRICT 6-NEIGHBOR ELECTRICAL GRAPH BFS ASSERTION!
    #    100% of raidpack:bunker_cable blocks AND 100% of deng_1 lamps AND outdoor sfz_fadianji
    #    MUST connect continuously to a dian_xiang panel with ZERO dead fragments or unpowered lamps!
    cables = {pos for pos, blk in wb.edits.items() if get(blk, "Name", "") == "raidpack:bunker_cable"}
    panel_cells: set[tuple[int, int, int]] = set()
    gen_cells: set[tuple[int, int, int]] = set()
    lamp_positions: list[tuple[int, int, int]] = []
    for p in wb.prop_log:
        pid = p["id"]
        ax, ay, az = p["pos"]
        fac = p["facing"]
        if pid == "deng_1":
            lamp_positions.append((ax, ay, az))
        if pid.startswith("dian_xiang") or pid == "sfz_fadianji":
            sk = f"{pid}|{HORIZONTAL[fac]}|FULL"
            cells = {(0, 0, 0)}
            if sk in wb.shapes:
                cells |= {unpacked_position(k) for k in wb.shapes[sk]["shapes"]}
            for dx, dy, dz in cells:
                c = (ax + dx, ay + dy, az + dz)
                if pid.startswith("dian_xiang"):
                    panel_cells.add(c)
                else:
                    gen_cells.add(c)

    nbr6 = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
    seeds = [c for c in cables if any((c[0] + dx, c[1] + dy, c[2] + dz) in panel_cells for dx, dy, dz in nbr6)]
    visited: set[tuple[int, int, int]] = set(seeds)
    q = deque(seeds)
    while q:
        u = q.popleft()
        for dx, dy, dz in nbr6:
            nb = (u[0] + dx, u[1] + dy, u[2] + dz)
            if nb in cables and nb not in visited:
                visited.add(nb)
                q.append(nb)

    dead_cables = sorted(cables - visited)
    assert not dead_cables, f"DISCONNECTED/DEAD CABLE FRAGMENTS ({len(dead_cables)}): {dead_cables[:15]}"
    unpowered_lamps = [
        lp for lp in lamp_positions
        if not any((lp[0] + dx, lp[1] + dy, lp[2] + dz) in visited for dx, dy, dz in nbr6)
    ]
    assert not unpowered_lamps, f"UNPOWERED deng_1 LAMPS ({len(unpowered_lamps)}): {unpowered_lamps}"
    gen_powered = any((g[0] + dx, g[1] + dy, g[2] + dz) in visited for g in gen_cells for dx, dy, dz in nbr6)
    assert gen_powered, f"OUTDOOR GENERATOR NOT CONNECTED TO CABLE GRAPH! gen_cells={sorted(gen_cells)}"

    # 7. Minimum lighting coverage per building
    w1_lamps = [p for p in lamp_positions if 3049 <= p[2] <= 3070]
    w2_lamps = [p for p in lamp_positions if 3076 <= p[2] <= 3096]
    w3_lamps = [p for p in lamp_positions if 3102 <= p[2] <= 3124]
    assert len(w1_lamps) >= 8, f"W1 underlit: {len(w1_lamps)} lamps"
    assert len(w2_lamps) >= 8, f"W2 underlit: {len(w2_lamps)} lamps"
    assert len(w3_lamps) >= 9, f"W3 underlit: {len(w3_lamps)} lamps"


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    clear_and_grade_site(wb)
    build_po2_perimeter_fences(wb)
    build_w1_barracks_and_mess(wb)
    build_w2_medbay_clinic(wb)
    build_w3_machine_shop(wb)
    build_w4_shelled_ruin_outpost(wb)
    assert_design_invariants(wb)
    return wb


# =============================================================================
# ISOLATED PREVIEW WORLD STAGING & WIDE +40m GPU VERIFICATION RENDERS
# =============================================================================

def export_preview_world(wb: StudioWorkbench, preview_dir: Path) -> Path:
    """Stage an isolated runnable preview world copy (NEVER modifying saves/projecty-world!)."""
    preview_dir = Path(preview_dir)
    reg_dir = preview_dir / "region"
    reg_dir.mkdir(parents=True, exist_ok=True)

    for meta in ("project_y_zones.json", "level.dat"):
        src = WORLD_DEFAULT / meta
        if src.exists():
            shutil.copy2(src, preview_dir / meta)
    rx0, rx1 = (-4368 - 64) // 512, (-4316 + 64) // 512
    rz0, rz1 = (3048 - 64) // 512, (3156 + 64) // 512
    for rx in range(rx0, rx1 + 1):
        for rz in range(rz0, rz1 + 1):
            src_mca = WORLD_DEFAULT / "region" / f"r.{rx}.{rz}.mca"
            if src_mca.exists():
                shutil.copy2(src_mca, reg_dir / src_mca.name)

    paths, changes = stage_plan(wb, reg_dir, compact_palette=True)
    for raw in paths:
        refresh_chunk_timestamps(
            reg_dir / Path(raw).name,
            [c for c in changes if wb.view.originals[c][0] == raw],
        )
    return preview_dir


def verify_spec() -> dict:
    """Real OUTSIDE entrances (Central Avenue X=-4314 + Exterior West Gravel Road X=-4360)."""
    return {
        "entrances": [
            (-4314, FLOOR_Y, 3062),  # Central Avenue outside W1 East Entrance
            (-4314, FLOOR_Y, 3086),  # Central Avenue outside W2 Ambulance Awning
            (-4314, FLOOR_Y, 3113),  # Central Avenue outside W3 Drive-In Door
            (-4314, FLOOR_Y, 3134),  # Central Avenue outside W4 Ruin
            (-4360, FLOOR_Y, 3062),  # Exterior West Gravel Road (North)
            (-4355, FLOOR_Y, 3127),  # Exterior West Gravel Road approaching West Service Gate
        ],
        "targets": [
            (-4326, FLOOR_Y, 3063),
            (-4324, FLOOR_Y, 3053),
            (-4337, FLOOR_Y, 3060),
            (-4324, FLOOR_Y, 3086),
            (-4335, FLOOR_Y, 3082),
            (-4335, FLOOR_Y, 3090),
            (-4322, FLOOR_Y, 3113),
            (-4335, FLOOR_Y, 3106),
            (-4344, FLOOR_Y, 3109),
            (-4327, FLOOR_Y, 3134),
            (-4334, FLOOR_Y, 3142),
            (-4346, FLOOR_Y, 3135),
            (-4346, FLOOR_Y, 3127),
        ],
    }


def render_verification_sheets(world_dir: Path, out_dir: Path, verify_report: dict | None = None):
    """Render WIDE +40m aerial, East facades, West perimeter/gate/breach, cutaways & ALL interiors."""
    from gpu_inspector import CadOverlayData, GpuInspector, build_gpu_mesh, make_contact_sheet, render_cutaway_sheet
    from scene_assets import AssetLibrary, PlanOverlay

    out_dir.mkdir(parents=True, exist_ok=True)
    view = WorldView(world_dir)
    overlay = PlanOverlay(view=view)
    cad = CadOverlayData.from_verify_report(verify_report) if verify_report else None

    with AssetLibrary(tex_res=192) as assets, GpuInspector(assets, tex_res=192) as insp:
        wide_bbox = (-4404, -4278, 82, 108, 3012, 3192)
        mesh_wide = build_gpu_mesh(overlay, assets, wide_bbox, whitebox=False)

        cams_ext = [
            {"label": "1. Wide +40m Aerial Bird's-Eye (SE->NW)", "eye": [-4266.0, 148.0, 3188.0], "target": [-4335.0, 86.0, 3100.0], "fov": 64.0},
            {"label": "2. Wide +40m Aerial Bird's-Eye (NW->SE)", "eye": [-4402.0, 142.0, 3018.0], "target": [-4332.0, 86.0, 3104.0], "fov": 64.0},
            {"label": "3. East Facades & Sealed South PO-2 Seam (-4316, 3154)", "eye": [-4313.5, 89.5, 3150.0], "target": [-4322.0, 88.0, 3082.0], "fov": 74.0},
            {"label": "4. East Facades W1-W3 from Central Ave (N->S)", "eye": [-4312.5, 91.0, 3047.0], "target": [-4326.0, 88.5, 3112.0], "fov": 72.0},
            {"label": "5. West Gravel Road -> Service Gate & W4 Breach", "eye": [-4366.0, 95.0, 3112.0], "target": [-4340.0, 87.5, 3132.0], "fov": 72.0},
            {"label": "6. Sealed South-East PO-2 Wall Seam (-4316, 3154)", "eye": [-4310.0, 90.0, 3161.0], "target": [-4317.0, 87.5, 3153.5], "fov": 70.0},
        ]
        imgs_ext = insp.render_views(mesh_wide, cams_ext, size=(840, 480), outdoor=True)
        p_ext = out_dir / "01_wide_exteriors_roads.png"
        make_contact_sheet(imgs_ext, cols=2, title="Cordon North-West — Wide +40m Context, East Seam X=-4316 & Sealed South PO-2 Perimeter").save(p_ext)
        print(f"Saved {p_ext}")

        local_bbox = (-4368, -4312, 83, 105, 3046, 3156)
        mesh_loc = build_gpu_mesh(overlay, assets, local_bbox, whitebox=False)
        cams_arch = [
            {"label": "1. W2 Upgraded Silhouette, Awning & HVAC Ducts (East)", "eye": [-4315.2, 89.2, 3077.5], "target": [-4324.0, 88.8, 3088.0], "fov": 76.0},
            {"label": "2. W3 Tall Machine Shop & 5x4m Bay Door (East)", "eye": [-4312.5, 90.5, 3124.0], "target": [-4326.0, 89.2, 3111.0], "fov": 76.0},
            {"label": "3. W3 Exterior Diesel Generator + Overhead Conduit (West)", "eye": [-4347.5, 88.2, 3115.0], "target": [-4341.5, 87.4, 3109.5], "fov": 76.0},
            {"label": "4. W4 Shelled Ruin & Continuous 45-deg Rafters (SE)", "eye": [-4313.0, 93.0, 3153.0], "target": [-4330.0, 87.8, 3139.0], "fov": 72.0},
            {"label": "5. West Service Gate & Alley 3-4 Approach (West)", "eye": [-4358.0, 88.2, 3127.0], "target": [-4330.0, 87.8, 3127.0], "fov": 76.0},
            {"label": "6. W4 Open-Sky Stalker Campfire & Windbreak", "eye": [-4329.0, 89.2, 3140.0], "target": [-4336.5, 86.8, 3144.0], "fov": 78.0},
        ]
        imgs_arch = insp.render_views(mesh_loc, cams_arch, size=(840, 480), outdoor=True)
        p_arch = out_dir / "02_exteriors_silhouettes_ruin.png"
        make_contact_sheet(imgs_arch, cols=2, title="Cordon North-West — Upgraded W2 Silhouette, W3 Generator Conduit & W4 Grounded Rafters").save(p_arch)
        print(f"Saved {p_arch}")

        cams_int1 = [
            {"label": "1. W1 Mess Hall (4 Open-Leg Tables + Facing Chairs)", "eye": [-4319.5, 87.9, 3062.5], "target": [-4328.0, 87.0, 3065.0], "fov": 84.0},
            {"label": "2. W1 Real Kitchen (Island, Paired Sinks, Steel Racks)", "eye": [-4329.2, 87.8, 3055.2], "target": [-4320.0, 87.2, 3051.8], "fov": 84.0},
            {"label": "3. W1 Barracks Dorm (Spaced Bunks, Lockers, Center Island)", "eye": [-4337.0, 87.9, 3068.2], "target": [-4337.0, 87.1, 3051.5], "fov": 84.0},
            {"label": "4. W2 Medbay Island Reception (Medic Facing Door!)", "eye": [-4322.0, 87.9, 3086.5], "target": [-4326.0, 87.1, 3079.5], "fov": 84.0},
            {"label": "5. W2 Surgery/Exam Room (Cabinets Facing Inward!)", "eye": [-4331.0, 87.8, 3083.0], "target": [-4338.5, 87.2, 3078.5], "fov": 84.0},
            {"label": "6. W2 Recovery Ward (3 Beds + Anchored Nurse Table)", "eye": [-4331.0, 87.8, 3089.5], "target": [-4338.5, 87.0, 3093.5], "fov": 84.0},
        ]
        imgs_int1 = insp.render_views(mesh_loc, cams_int1, size=(840, 480), outdoor=False)
        p_int1 = out_dir / "03_interiors_w1_w2.png"
        make_contact_sheet(imgs_int1, cols=2, title="Cordon North-West — W1 Barracks/Mess/Kitchen & W2 Field Medbay Interiors").save(p_int1)
        print(f"Saved {p_int1}")

        cams_int2 = [
            {"label": "1. W3 Machine Shop Center Assembly Island & Hoist", "eye": [-4319.5, 88.0, 3113.0], "target": [-4334.0, 87.3, 3113.0], "fov": 84.0},
            {"label": "2. W3 Painted-Steel Soviet 1K62 Lathe #1 & Overhead Grid", "eye": [-4321.0, 87.9, 3110.5], "target": [-4327.5, 87.2, 3106.5], "fov": 82.0},
            {"label": "3. W3 Painted-Steel Lathe #2, Radial Drill & Pegboard Bench", "eye": [-4327.5, 88.0, 3114.5], "target": [-4335.5, 87.2, 3120.5], "fov": 84.0},
            {"label": "4. W3 Radial Pillar Drill Press & East Crate (No Sci-Fi!)", "eye": [-4328.5, 87.9, 3115.0], "target": [-4321.5, 87.2, 3119.5], "fov": 82.0},
            {"label": "5. W4 Stalker Campfire & Log Benches (Open Sky!)", "eye": [-4332.0, 87.8, 3140.5], "target": [-4337.0, 86.8, 3145.0], "fov": 82.0},
            {"label": "6. W4 Grounded 45-deg Rafters & West Breach to Road", "eye": [-4322.5, 88.2, 3136.5], "target": [-4336.0, 87.3, 3140.0], "fov": 82.0},
        ]
        imgs_int2 = insp.render_views(mesh_loc, cams_int2, size=(840, 480), outdoor=False)
        p_int2 = out_dir / "04_interiors_w3_w4.png"
        make_contact_sheet(imgs_int2, cols=2, title="Cordon North-West — W3 Painted-Steel Machinery & W4 Grounded Rafters/Camp").save(p_int2)
        print(f"Saved {p_int2}")

        p_cut1 = out_dir / "05_cutaway_w1_w2.png"
        render_cutaway_sheet(insp, overlay, (-4350, -4316, 85, 95, 3048, 3098), clip_y=89, cad_overlay=cad, title="Cutaway Plan & CAD Arrows — W1 Barracks/Mess & W2 Medbay", size=(840, 540)).save(p_cut1)
        print(f"Saved {p_cut1}")

        p_cut2 = out_dir / "06_cutaway_w3_w4.png"
        render_cutaway_sheet(insp, overlay, (-4356, -4316, 85, 96, 3100, 3155), clip_y=89, cad_overlay=cad, title="Cutaway Plan & CAD Arrows — W3 Machine Shop & W4 Ruin + West Gate", size=(840, 540)).save(p_cut2)
        print(f"Saved {p_cut2}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world (COORDINATOR ONLY)")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Stage isolated preview world copy here (NEVER modifies saves/projecty-world)")
    parser.add_argument("--render-dir", type=Path, default=None, help="Render wide exterior, interior & cutaway PNGs here")
    parser.add_argument("--verify", action="store_true", help="Run BOTH outdoor AND per-building indoor map_verify.py CI-gate")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        prop_counts = Counter(p["id"] for p in wb.prop_log)
        print(f"Planned edits: {len(wb.edits)}, BEs: {len(wb.bes)}, props: {len(wb.prop_log)} ({len(prop_counts)} unique IDs)")
        print("Prop counts:", dict(sorted(prop_counts.items())))

        staged = export_preview_world(wb, args.preview_dir)
        print(f"Exported isolated preview world -> {staged}")
        wb.close()

        rep = None
        all_pass = True
        if args.verify:
            from map_verify import print_verify_summary, verify_region
            from scene_assets import PlanOverlay

            pview = WorldView(staged)
            ov = PlanOverlay(view=pview)
            rep = verify_region(ov, VERIFY_BBOX, spec=verify_spec(), outdoor=True, check_hd=True)
            print_verify_summary(rep, limit=30)
            rep_path = staged.parent / "verify_report.json"
            rep_path.write_text(json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Saved outdoor verify report -> {rep_path}")
            if rep["status"] != "PASS":
                all_pass = False

            # Per-building INDOOR verification (enforces ZERO EMPTY_CENTER_HALL & ZERO UNCOVERED_CEILING_FRAME!)
            indoor_reports = {}
            for name, ibbox, ispec in INDOOR_VERIFY_SPECS:
                irep = verify_region(ov, ibbox, spec=ispec, outdoor=False, check_hd=True, check_composition=True)
                print(f"\n--- INDOOR VERIFY: {name} ---")
                print_verify_summary(irep, limit=20)
                indoor_reports[name] = {
                    "status": irep["status"],
                    "counts": irep["counts"],
                    "metrics": irep["metrics"],
                    "warnings": irep["warnings"],
                    "errors": irep["errors"],
                }
                if irep["status"] != "PASS":
                    all_pass = False
            irep_path = staged.parent / "verify_indoor_reports.json"
            irep_path.write_text(json.dumps(indoor_reports, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Saved indoor verify reports -> {irep_path}")

        if args.render_dir:
            render_verification_sheets(staged, args.render_dir, verify_report=rep)

        if args.verify and not all_pass:
            sys.exit(1)
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-north-west-",
        description="Cordon North Industrial Yard: West Row (W1..W4) & West Perimeter",
        verify_bbox=VERIFY_BBOX,
        verify_spec=verify_spec(),
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
