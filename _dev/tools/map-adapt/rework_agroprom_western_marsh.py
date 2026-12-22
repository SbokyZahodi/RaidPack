"""Rework Agroprom Arch-Anomaly #2: The Sinkhole Mire (western_marsh_kissel).

Iteration 2 — addresses all 11 findings from the independent blind critic:
  1. Dead spruce skeletons (minecraft:spruce_wood): 100% 6-connected trunks (zero diagonally
     detached tops) with slender FramedBlocks broken branch stubs instead of 90-deg "cactus" arms.
  2. Act I Pump Shack: exterior back-plate hides interior gauge panels from outside; slender
     sloped rusted intake pipe (no 1x1 zebra beam) + interior pump manifold; cohesive rusted
     sheet-metal walls (cyan_terracotta + nether_bricks base, redstone_ore corners), barred
     windows, roof-collapse debris, and 0 one-way drop traps.
  3. Act II Central Crossing: corrugated rusted 20ft ISO container (bone_block/cyan_concrete)
     with smooth continuous sloped roofline, interior drum/litter, and 3-section barbed wire run;
     half-submerged circular concrete culvert arches & well ring (no "doghouse" roof peak);
     continuous fallen spruce trunk across causeway gap; zero stray blocks / narrowed pinches.
  4. Act III South Sinkhole: lookout pier RAISED to Y=66 on visible spruce pilings out over the
     open water with a framed wooden ramp from shore, structurally connected beam tying the
     leaning half-roof to front post, campfire moved off planks onto shoreline stone/peat,
     organic varied-height cattails (1-3m), and lily pads clustered along banks leaving the deep
     dark obsidian sinkhole center clear and ominous.
"""
from __future__ import annotations

import argparse
import copy
import json
import math
import sys
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import (  # noqa: E402
    StudioWorkbench,
    WORLD_DEFAULT,
    commit_workbench,
    det_hash,
    make_collapsible_be,
    make_collapsible_state,
)
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from gpu_inspector import (  # noqa: E402
    GpuInspector,
    build_gpu_mesh,
    make_contact_sheet,
)
from map_verify import print_verify_summary  # noqa: E402
from scene_assets import AssetLibrary, framed_camo_state  # noqa: E402

BOUNDS = (-5596, -5494, 61, 82, 2360, 2674)
ACT1_BBOX = (-5562, -5520, 62, 76, 2388, 2422)
ACT2_BBOX = (-5558, -5518, 62, 75, 2492, 2528)
ACT3_BBOX = (-5568, -5524, 62, 78, 2596, 2642)


def _smooth_noise(x: float, z: float, scale: float = 0.14, seed: int = 17) -> float:
    return (
        math.sin(x * scale + seed * 1.1) * math.cos(z * scale * 0.85 - seed * 0.9)
        + 0.55 * math.sin((x + z) * scale * 0.48 + seed * 1.7)
        + 0.35 * math.cos((x - z) * scale * 1.05 - seed * 2.3)
    ) / 1.90


def _peat_mat(x: int, y: int, z: int, *, submerged: bool = False, shoreline: bool = False) -> str:
    n = _smooth_noise(x, z, scale=0.14, seed=23)
    n2 = _smooth_noise(x, z, scale=0.31, seed=61)
    if submerged:
        if n > 0.20:
            return "mycelium"
        if n > -0.20:
            return "clay" if n2 > 0.10 else "red_sand"
        return "podzol"
    if shoreline:
        if n > 0.32:
            return "mycelium"
        if n > -0.08:
            return "podzol"
        if n > -0.38:
            return "red_sand" if n2 > 0.0 else "coarse_dirt"
        return "coarse_dirt"
    if n > 0.35:
        return "podzol"
    if n > -0.15:
        return "coarse_dirt"
    return "grass_block"


def _set_force(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props):
    wb.put((x, y, z), state(mat, **props), force=True)


def _put_coll_force(
    wb: StudioWorkbench,
    pos: tuple[int, int, int],
    mat: str,
    face: str,
    depths: tuple[int, int, int, int],
    *,
    rot_split: bool = False,
    camo_props: dict[str, str] | None = None,
):
    wb.put(
        pos,
        make_collapsible_state(face, rot_split=rot_split),
        make_collapsible_be(*pos, mat, face, depths, props=camo_props),
        force=True,
    )
    wb.features["framed_blocks"] += 1


def _clear_above(wb: StudioWorkbench, x: int, z: int, y_from: int, y_to: int = 80):
    for y in range(y_from, y_to + 1):
        cur = wb.name((x, y, z))
        if cur not in AIR:
            _set_force(wb, x, y, z, "air")


def _build_slender_spruce_skeleton(
    wb: StudioWorkbench,
    bx: int,
    by: int,
    bz: int,
    height: int,
    seed: int = 1,
):
    """Build a slender, 100% 6-connected dead spruce snag (minecraft:spruce_wood) with tapered FramedBlocks twigs.

    Zero diagonal disconnects, zero 90-degree blocky 'cactus' arms!
    """
    _set_force(wb, bx, by - 2, bz, "dirt")
    _set_force(wb, bx, by - 1, bz, "podzol")
    # Low tapered roots gripping the peat bank
    for rdx, rdz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        if det_hash(bx + rdx, by, bz + rdz, seed) > 0.38:
            _set_force(wb, bx + rdx, by - 2, bz + rdz, "dirt")
            _set_force(wb, bx + rdx, by - 1, bz + rdz, "podzol")
            d = (
                (10, 10, 2, 2) if rdx == 1 else
                (2, 2, 10, 10) if rdx == -1 else
                (2, 10, 10, 2) if rdz == -1 else
                (10, 2, 2, 10)
            )
            _put_coll_force(wb, (bx + rdx, by, bz + rdz), "spruce_wood", "up", d, camo_props={"axis": "x" if rdx else "z"})

    # Continuous straight 6-connected trunk with tapered upper section & splintered top!
    for i in range(height):
        if i == height - 1:
            # Sharp splintered spire tip
            _put_coll_force(wb, (bx, by + i, bz), "spruce_wood", "up", (3, 12, 4, 8), camo_props={"axis": "y"})
        else:
            _set_force(wb, bx, by + i, bz, "spruce_wood", axis="y")

        # Short slender drooping/snapped branch stubs (FramedBlocks 5-6/16 thick — NO full-block cactus arms!)
        if 3 <= i <= height - 2:
            dirs = [(-1, 0, "x"), (1, 0, "x"), (0, -1, "z"), (0, 1, "z")]
            for idx, (dx, dz, ax) in enumerate(dirs):
                h = det_hash(bx, by + i, bz, seed * 23 + idx)
                if h < 0.24:
                    # Thin downward-drooping snapped dead bough attached flush to trunk face!
                    if dx == 1:  # extends east -> thick on west (trunk), thin on east
                        d = (8, 8, 2, 2)
                    elif dx == -1:  # extends west -> thin on west, thick on east (trunk)
                        d = (2, 2, 8, 8)
                    elif dz == -1:  # extends north -> thin on north, thick on south (trunk)
                        d = (2, 8, 8, 2)
                    else:  # extends south -> thick on north (trunk), thin on south
                        d = (8, 2, 2, 8)
                    _put_coll_force(wb, (bx + dx, by + i, bz + dz), "spruce_wood", "down", d, camo_props={"axis": ax})
    wb.features["spruce_skeletons"] += 1


def _build_well_ring(wb: StudioWorkbench, cx: int, cy: int, cz: int):
    """Build a crisp half-sunken vertical Soviet concrete well ring (3x3 hollow octagon, one chipped edge)."""
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            _set_force(wb, cx + dx, cy - 2, cz + dz, "dirt")
            _set_force(wb, cx + dx, cy - 1, cz + dz, "clay")
            _clear_above(wb, cx + dx, cz + dz, cy, cy + 3)
            if dx == 0 and dz == 0:
                _set_force(wb, cx, cy - 1, cz, "mycelium")
                _set_force(wb, cx, cy, cz, "water", level="0")
                continue
            mat = "stone_bricks" if (dx == 0 or dz == 0) else "clay"
            if abs(dx) == 1 and abs(dz) == 1:
                # Chamfered circular outer corners via horizontal face collapsibles
                _put_coll_force(wb, (cx + dx, cy, cz + dz), mat, "up", (10, 10, 10, 10))
            else:
                # Slightly chipped rim on east side (dx=1, dz=0)
                if dx == 1 and dz == 0:
                    _put_coll_force(wb, (cx + dx, cy, cz + dz), "cobblestone", "up", (10, 10, 6, 6))
                else:
                    _set_force(wb, cx + dx, cy, cz + dz, mat)
                    _put_coll_force(wb, (cx + dx, cy + 1, cz + dz), "stone_bricks", "up", (4, 4, 4, 4))
    wb.features["concrete_rings"] += 1


def _build_sunken_culvert_arch(wb: StudioWorkbench, cx: int, cy: int, cz: int):
    """Half-submerged horizontal concrete culvert pipe protruding gently out of peat (rounded arch, NO roof peak!)."""
    # Runs 3 blocks along X (cx-1..cx+1), width 3 along Z (cz-1..cz+1), half-buried so only low arch shows!
    for x in (cx - 1, cx, cx + 1):
        for dz in (-1, 0, 1):
            z = cz + dz
            _set_force(wb, x, cy - 2, z, "dirt")
            _set_force(wb, x, cy - 1, z, "clay")
            _clear_above(wb, x, z, cy, cy + 3)
            if dz == 0:
                # Hollow bore filled with wet silt at cy-1, low curved concrete top shell at cy+1 (thin 5/16)
                _set_force(wb, x, cy, z, "air")
                _put_coll_force(wb, (x, cy + 1, z), "stone_bricks", "up", (5, 5, 5, 5))
            elif dz == -1:
                # North curved haunch rising from ground (6/16) up to top shell (16/16)
                _put_coll_force(wb, (x, cy, z), "clay", "up", (6, 16, 16, 6))
            else:
                # South curved haunch rising from ground (6/16) up to top shell (16/16)
                _put_coll_force(wb, (x, cy, z), "clay", "up", (16, 6, 6, 16))
    wb.features["concrete_rings"] += 1


def build_western_marsh(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)

    # -------------------------------------------------------------------------
    # 0. GLOBAL 100% HD SWEEP across entire western_marsh_kissel
    # -------------------------------------------------------------------------
    cleaned_vanilla = 0
    cleaned_camos = 0
    cleaned_lights = 0
    cleaned_seagrass = 0
    for x in range(-5594, -5496):
        for z in range(2362, 2674):
            for y in range(62, 78):
                p = (x, y, z)
                cur = wb.name(p)
                if cur == "minecraft:light":
                    _set_force(wb, x, y, z, "air")
                    cleaned_lights += 1
                elif cur in ("minecraft:seagrass", "minecraft:tall_seagrass"):
                    _set_force(wb, x, y, z, "water", level="0")
                    cleaned_seagrass += 1
                elif cur in ("minecraft:mud", "minecraft:moss_block", "minecraft:moss_carpet", "minecraft:rooted_dirt"):
                    above = wb.name((x, y + 1, z))
                    sub = (y <= 64) or (above == "minecraft:water")
                    shore = (not sub) and (y <= 66)
                    _set_force(wb, x, y, z, _peat_mat(x, y, z, submerged=sub, shoreline=shore))
                    cleaned_vanilla += 1
                elif cur.startswith("framedblocks:"):
                    be = view.entities.get(p)
                    cname, _ = framed_camo_state(be)
                    if cname in ("minecraft:mud", "minecraft:moss_block"):
                        new_be = copy.deepcopy(be)
                        rep = _peat_mat(x, y, z, submerged=False, shoreline=(y <= 66))
                        new_be["camo"][1]["state"][1]["Name"] = (8, "minecraft:" + rep)
                        wb.put(p, view.block(p), new_be, force=True)
                        cleaned_camos += 1
    wb.features["vanilla_blocks_replaced"] = cleaned_vanilla
    wb.features["framed_camos_replaced"] = cleaned_camos
    wb.features["legacy_lights_removed"] = cleaned_lights
    wb.features["seagrass_removed"] = cleaned_seagrass

    # Allow replacing old structures/props/trees inside the 3 focal act footprints
    for (fx0, fx1, fz0, fz1) in (
        (-5560, -5520, 2389, 2418),  # Act I
        (-5556, -5520, 2493, 2525),  # Act II
        (-5564, -5528, 2602, 2638),  # Act III
    ):
        for x in range(fx0, fx1 + 1):
            for z in range(fz0, fz1 + 1):
                for y in range(63, 79):
                    p = (x, y, z)
                    n = wb.name(p)
                    if n in ("minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:spruce_leaves"):
                        wb.allow_protected.add(p)

    # Clean previous iteration props, previous snags, and previous structures in focal footprints
    for (fx0, fx1, fz0, fz1) in (
        (-5556, -5522, 2391, 2412),
        (-5550, -5522, 2494, 2522),
        (-5562, -5530, 2600, 2638),
    ):
        for x in range(fx0, fx1 + 1):
            for z in range(fz0, fz1 + 1):
                for y in range(66, 79):
                    p = (x, y, z)
                    cur = wb.name(p)
                    if cur.startswith("zcraft_decorations:") and not cur.endswith(":collision_proxy"):
                        wb.remove_zcraft_prop(p)
                    elif cur == "zcraft_decorations:collision_proxy":
                        _set_force(wb, x, y, z, "air")
                    elif cur in (
                        "minecraft:spruce_wood", "minecraft:spruce_planks", "minecraft:dark_oak_planks",
                        "minecraft:nether_bricks", "minecraft:terracotta", "minecraft:black_concrete",
                        "minecraft:cyan_terracotta", "minecraft:cyan_concrete", "minecraft:redstone_ore",
                        "minecraft:orange_concrete", "minecraft:white_glazed_terracotta",
                        "minecraft:light_gray_glazed_terracotta", "minecraft:stone_bricks",
                        "minecraft:mossy_cobblestone", "minecraft:clay", "minecraft:cobblestone",
                        "minecraft:iron_bars", "minecraft:bone_block", "raidpack:bunker_cable",
                        "minecraft:sugar_cane", "minecraft:fern", "minecraft:dead_bush", "minecraft:lily_pad",
                    ):
                        _set_force(wb, x, y, z, "air")
                    elif cur.startswith("framedblocks:"):
                        # Clear framed structures/snags at Y>=66 inside focal footprints (keep natural hill slopes outside)
                        _set_force(wb, x, y, z, "air")

    # -------------------------------------------------------------------------
    # 1. ACT I (NORTH BASIN): HALF-SUNKEN SOVIET RECLAMATION PUMP SHACK (Critic #2, #3, #7, #9 FIXED!)
    # -------------------------------------------------------------------------
    for x in range(-5553, -5536):
        for z in range(2397, 2408):
            _clear_above(wb, x, z, 66, 76)
            if wb.name((x, 65, z)) != "minecraft:water":
                _set_force(wb, x, 64, z, _peat_mat(x, 64, z, submerged=True))
                _set_force(wb, x, 65, z, "water", level="0")

    SX0, SX1 = -5547, -5541
    SZ0, SZ1 = 2400, 2405
    DECK_Y = 66

    # Pilings into bog floor
    for px in (-5547, -5544, -5541, -5539):
        for pz in (2399, 2402, 2405, 2406):
            for y in range(62, DECK_Y):
                is_wood = (px + pz) % 2 == 0
                _set_force(wb, px, y, pz, "spruce_wood" if is_wood else "stone_bricks", **({"axis": "y"} if is_wood else {}))

    # Spruce-plank & rusted floor grate deck at Y=66
    for x in range(-5547, -5538):
        for z in range(2399, 2407):
            _clear_above(wb, x, z, DECK_Y + 1, 75)
            if x >= -5540 and z in (2399, 2406):
                continue
            mat = "orange_concrete" if (-5545 <= x <= -5542 and 2401 <= z <= 2404) else "spruce_planks"
            _set_force(wb, x, DECK_Y, z, mat)

    # Cohesive rusted sheet-metal walls (Critic #7: nether_bricks base, cyan_terracotta body, redstone_ore corners, barred windows!)
    for x in range(SX0, SX1 + 1):
        for z in range(SZ0, SZ1 + 1):
            if not (x in (SX0, SX1) or z in (SZ0, SZ1)):
                continue
            if x == SX1 and z in (2402, 2403):
                continue
            is_corner = (x in (SX0, SX1) and z in (SZ0, SZ1))
            for y in range(DECK_Y + 1, DECK_Y + 4):
                # Barred rusted windows on south & north walls
                if (z == SZ1 and x in (-5545, -5544) and y == 68) or (z == SZ0 and x == -5544 and y == 68):
                    _set_force(wb, x, y, z, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
                    continue
                if is_corner:
                    mat = "redstone_ore"
                elif y == DECK_Y + 1:
                    mat = "nether_bricks"
                else:
                    mat = "cyan_terracotta"
                _set_force(wb, x, y, z, mat)

    # Sloped dark-rusted roof (nether_bricks + subtle terracotta rust; clean collapsed hole with rafters & debris below)
    for x in range(SX0, SX1 + 1):
        for z in range(SZ0, SZ1 + 1):
            if -5543 <= x <= -5542 and 2403 <= z <= 2404:
                # Exposed spruce rafter beam across roof hole
                if z == 2403:
                    _put_coll_force(wb, (x, 70, z), "spruce_wood", "up", (6, 4, 4, 6), camo_props={"axis": "x"})
                continue
            rmat = "nether_bricks" if det_hash(x, 70, z, 33) > 0.30 else "terracotta"
            if z == 2400:
                _put_coll_force(wb, (x, 70, z), rmat, "up", (4, 12, 12, 4))
            elif z == 2401:
                _put_coll_force(wb, (x, 70, z), rmat, "up", (12, 16, 16, 12))
            elif z in (2402, 2403):
                _set_force(wb, x, 70, z, rmat)
                if z == 2402:
                    _put_coll_force(wb, (x, 71, z), rmat, "up", (2, 10, 10, 2))
                else:
                    _put_coll_force(wb, (x, 71, z), rmat, "up", (10, 2, 2, 10))
            elif z == 2404:
                _put_coll_force(wb, (x, 70, z), rmat, "up", (16, 12, 12, 16))
            else:
                _put_coll_force(wb, (x, 70, z), rmat, "up", (12, 4, 4, 12))

    # Interior gauges hidden from OUTSIDE by thin exterior sheet-metal cladding (Critic #2 FIXED!)
    _set_force(wb, SX0, 68, 2402, "white_glazed_terracotta", facing="east")
    _set_force(wb, SX0, 68, 2403, "light_gray_glazed_terracotta", facing="east")
    for gz in (2402, 2403):
        # Thin 3/16 sheet-metal exterior cladding on X=-5548 flush against west wall (face="west" hugs x=1 -> X=-5547!)
        _put_coll_force(wb, (SX0 - 1, 68, gz), "cyan_terracotta", "west", (3, 3, 3, 3))

    # Interior pump manifold block connecting to the exterior intake pipe (Critic #3 FIXED!)
    _set_force(wb, SX0 + 1, 67, 2402, "redstone_ore")
    _put_coll_force(wb, (SX0 + 1, 68, 2402), "nether_bricks", "up", (6, 6, 6, 6))
    wb.route_bunker_cable((-5546, 69, 2401), (-5542, 69, 2401), mount="wall_north", require_min_len=4)

    # Slender sloped rusted intake pipe descending smoothly into bog water on a concrete support (Critic #3 FIXED!)
    _put_coll_force(wb, (-5548, 67, 2402), "nether_bricks", "up", (6, 6, 12, 12))
    _put_coll_force(wb, (-5549, 67, 2402), "nether_bricks", "up", (2, 2, 6, 6))
    _put_coll_force(wb, (-5549, 66, 2402), "terracotta", "up", (12, 12, 16, 16))
    _put_coll_force(wb, (-5550, 66, 2402), "nether_bricks", "up", (4, 4, 12, 12))
    # Support piling under pipe at X=-5549 down to bog floor Y=63
    for y in range(63, 66):
        _set_force(wb, -5549, y, 2402, "stone_bricks")

    # Wide 2-block walkway to east bank + clean water transition at (-5538, 65, 2401) (Critic #9: 0 drop traps!)
    for x in range(-5538, -5528):
        for dz in (0, 1):
            z = 2402 + dz
            _clear_above(wb, x, z, DECK_Y + 1, 74)
            if (x - (-5538)) % 3 == 0:
                for y in range(63, DECK_Y):
                    _set_force(wb, x, y, z, "spruce_wood", axis="y")
            if x >= -5530:
                _set_force(wb, x, 65, z, "spruce_planks")
                d = 12 if x == -5530 else 6
                _put_coll_force(wb, (x, DECK_Y, z), "spruce_planks", "up", (d, d, max(2, d - 4), max(2, d - 4)))
            else:
                _set_force(wb, x, DECK_Y, z, "spruce_planks")
    # Ensure north side of walkway (-5538..-5536, 2400..2401) is clean water with zero 1-way trap ledge
    for x in (-5538, -5537, -5536):
        for z in (2400, 2401):
            _set_force(wb, x, 64, z, "mycelium")
            _set_force(wb, x, 65, z, "water", level="0")
            _clear_above(wb, x, z, 66, 72)

    for x in range(-5528, -5522):
        for z in range(2398, 2409):
            _set_force(wb, x, 64, z, "dirt")
            _set_force(wb, x, 65, z, _peat_mat(x, 65, z, shoreline=True))
            _clear_above(wb, x, z, 66, 74)

    # Soviet melioration hardware + floor debris inside pump shack under roof hole (Critic #11!)
    wb.place_prop("sfz_youtong", (-5545, 67, 2404), "east", role="pump_oil_drum", group="pump_shack")
    wb.place_prop("sfz_dishangdeqiyoutong", (-5545, 67, 2401), "south", role="pump_fuel_can", group="pump_shack")
    wb.place_prop("sfz_laji_4", (-5543, 67, 2404), "north", role="roof_collapse_debris", group="pump_shack")
    wb.place_prop("sfz_dishangsanluodemuban", (-5542, 67, 2403), "west", role="fallen_roof_boards", group="pump_shack")
    wb.place_prop("sfz_gangguandui", (-5526, 66, 2400), "north", role="melioration_pipes", group="pump_bank")
    wb.place_prop("sfz_youtong", (-5525, 66, 2405), "west", role="rusted_drum", group="pump_bank")
    wb.place_prop("sfz_mubandui", (-5526, 66, 2406), "east", role="rotting_planks", group="pump_bank")
    wb.place_prop("sfz_laji_5", (-5524, 66, 2403), "south", role="shore_debris", group="pump_bank")
    _build_well_ring(wb, -5529, 66, 2397)

    # -------------------------------------------------------------------------
    # 2. ACT II (CENTRAL CROSSING): CAUSEWAY + LONG FALLEN LOG + CORRUGATED CONTAINER +
    #    ARCHED CULVERT + 3-SECTION BARBED WIRE (Critic #4, #6, #8 FIXED!)
    # -------------------------------------------------------------------------
    for x in range(-5548, -5524):
        for z in range(2495, 2518):
            if wb.name((x, 65, z)) in ("minecraft:spruce_planks", "minecraft:cobblestone", "minecraft:stone_bricks", "minecraft:nether_bricks", "minecraft:spruce_wood"):
                _set_force(wb, x, 64, z, _peat_mat(x, 64, z, submerged=True))
                _set_force(wb, x, 65, z, "water", level="0")

    def causeway_z(x: int) -> int:
        if x >= -5530:
            return 2507
        if x >= -5535:
            return 2506
        if x >= -5541:
            return 2507
        return 2508

    for x in range(-5548, -5522):
        cz = causeway_z(x)
        if -5537 <= x <= -5534:
            for z in (cz, cz + 1):
                _clear_above(wb, x, z, 66, 74)
                _set_force(wb, x, 64, z, _peat_mat(x, 64, z, submerged=True))
                _set_force(wb, x, 65, z, "water", level="0")
            continue

        for dz in (0, 1):
            z = cz + dz
            _clear_above(wb, x, z, 66, 74)
            if (x - (-5548)) % 3 == 0:
                for y in range(63, 65):
                    _set_force(wb, x, y, z, "spruce_wood", axis="y")
            mat = ("cobblestone" if det_hash(x, 65, z, 51) > 0.45 else "stone_bricks") if x >= -5528 else "spruce_planks"
            _set_force(wb, x, 65, z, mat)
        if (x - (-5547)) % 6 == 0 and x < -5528:
            pz = cz - 1 if (x % 2 == 0) else cz + 2
            for y in range(63, 67):
                _set_force(wb, x, y, pz, "spruce_wood", axis="y")

    # Continuous fallen spruce trunk spanning the collapsed gap cleanly (X=-5539..-5532, NO stray cube!)
    for idx, x in enumerate(range(-5539, -5532)):
        z_log = 2506 if idx < 4 else 2507
        _set_force(wb, x, 64, z_log, "mycelium")
        _set_force(wb, x, 64, z_log + 1, "mycelium")
        _set_force(wb, x, 65, z_log, "spruce_wood", axis="x")
        _set_force(wb, x, 65, z_log + 1, "spruce_wood", axis="x")
        # Rounded log crown along main axis (6/16 high -> unmistakable thick fallen spruce trunk!)
        _put_coll_force(wb, (x, 66, z_log), "spruce_wood", "up", (6, 8, 8, 6), camo_props={"axis": "x"})
    # Uprooted root flare on west bank (-5539, 66, 2507)
    _put_coll_force(wb, (-5539, 66, 2507), "spruce_wood", "up", (10, 4, 4, 10), camo_props={"axis": "z"})

    # Southern spur walkway (X=-5532..-5531, Z=2509..2516)
    for z in range(2509, 2517):
        for x in (-5532, -5531):
            _clear_above(wb, x, z, 66, 74)
            if z % 3 == 0:
                for y in range(63, 65):
                    _set_force(wb, x, y, z, "spruce_wood", axis="y")
            _set_force(wb, x, 65, z, "spruce_planks")

    # 2b. Corrugated rusted 20ft ISO shipping container (Critic #6: bone_block/cyan_concrete corrugated walls,
    #     continuous smooth sloped roof with ZERO steps, interior drum + debris!)
    for x in range(-5546, -5537):
        t_w = max(0.0, (x - (-5546)) / 8.0)
        t_e = min(1.0, (x + 1 - (-5546)) / 8.0)
        # Smooth gentle tilt from 68.0 (west) to 69.0 (east) -> single Y=68 roof band with ZERO step jumps!
        h_w = 68.1 + 0.9 * t_w
        h_e = 68.1 + 0.9 * t_e
        d_w = max(2, min(16, int(round((h_w - 68.0) * 16))))
        d_e = max(2, min(16, int(round((h_e - 68.0) * 16))))
        for z in range(2496, 2501):
            is_wall = (z in (2496, 2500)) or (x == -5546)
            _clear_above(wb, x, z, 66, 75)
            _set_force(wb, x, 63, z, "dirt")
            _set_force(wb, x, 64, z, "clay")
            _set_force(wb, x, 65, z, "nether_bricks")
            # Corrugated rusted metal siding (bone_block = rusty horizontal corrugation, cyan_concrete = grey corrugation)
            cmat = "bone_block" if (x % 2 == 0) else "cyan_concrete"
            frame = "redstone_ore"
            if x == -5538 and 2497 <= z <= 2499:
                for y in (66, 67):
                    _set_force(wb, x, y, z, "air")
                _put_coll_force(wb, (x, 68, z), frame, "up", (d_w, d_w, d_e, d_e))
            elif is_wall:
                for y in (66, 67):
                    mat = frame if x in (-5546, -5538) else ("nether_bricks" if y == 66 and det_hash(x, y, z, 4) > 0.6 else cmat)
                    if mat == "bone_block":
                        _set_force(wb, x, y, z, mat, axis="y")
                    else:
                        _set_force(wb, x, y, z, mat)
                _put_coll_force(wb, (x, 68, z), "nether_bricks", "up", (d_w, d_w, d_e, d_e))
            else:
                for y in (66, 67):
                    _set_force(wb, x, y, z, "air")
                _put_coll_force(wb, (x, 68, z), "nether_bricks", "up", (d_w, d_w, d_e, d_e))

    # Grounded interior drum & litter inside open container!
    wb.place_prop("sfz_youtong", (-5544, 66, 2498), "east", role="container_drum", group="central_crossing")
    wb.place_prop("sfz_laji_5", (-5541, 66, 2498), "south", role="container_litter", group="central_crossing")

    # Authentic concrete drainage culvert arch & half-sunken well ring (Critic #4: ZERO doghouse roof peak!)
    _build_well_ring(wb, -5543, 66, 2503)
    _build_sunken_culvert_arch(wb, -5535, 65, 2501)

    # Wide peat shoulders & 3-section barbed wire run along bog edge (eliminates NARROW_PINCH_1BLOCK!)
    for (px, pz) in ((-5526, 2505), (-5525, 2510), (-5548, 2501), (-5546, 2502), (-5544, 2501)):
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                if wb.name((px + dx, 65, pz + dz)) in ("minecraft:air", "minecraft:water"):
                    _set_force(wb, px + dx, 64, pz + dz, "dirt")
                    _set_force(wb, px + dx, 65, pz + dz, _peat_mat(px + dx, 65, pz + dz, shoreline=True))
    wb.place_prop("sfz_tiesiwang", (-5548, 66, 2501), "south", role="bog_barbed_wire", group="central_crossing")
    wb.place_prop("sfz_tiesiwang", (-5547, 66, 2503), "south", role="bog_barbed_wire", group="central_crossing")
    wb.place_prop("sfz_tiesiwang", (-5546, 66, 2505), "east", role="bog_barbed_wire", group="central_crossing")
    wb.place_prop("sfz_dishangsanluodemuban", (-5526, 66, 2505), "north", role="causeway_planks", group="central_crossing")
    wb.place_prop("sfz_youtong", (-5525, 66, 2510), "west", role="bog_drum", group="central_crossing")
    wb.place_prop("sfz_laji_4", (-5527, 66, 2508), "east", role="causeway_litter", group="central_crossing")

    # -------------------------------------------------------------------------
    # 3. ACT III (SOUTH SINKHOLE): RAISED LOOKOUT PIER OVER OPEN WATER (Y=66 on pilings!),
    #    STRUCTURALLY TIED LEAN-TO BEAM, CAMPFIRE ON STONE SHORE (Critic #5 FIXED!)
    # -------------------------------------------------------------------------
    # Restore open bog water under the pier footprint (Z=2610..2619) so pier genuinely stands OVER WATER!
    for x in range(-5556, -5547):
        for z in range(2604, 2610):
            _clear_above(wb, x, z, 66, 78)
            _set_force(wb, x, 64, z, "dirt")
            _set_force(wb, x, 65, z, _peat_mat(x, 65, z, shoreline=True))
        for z in range(2610, 2620):
            _clear_above(wb, x, z, 66, 78)
            _set_force(wb, x, 63, z, "clay")
            _set_force(wb, x, 64, z, _peat_mat(x, 64, z, submerged=True))
            _set_force(wb, x, 65, z, "water", level="0")

    # Gentle wooden ramp from dry north bank (Z=2608..2609) climbing smoothly to raised pier deck Y=66!
    for x in (-5553, -5552, -5551):
        _set_force(wb, x, 65, 2608, "spruce_planks")
        _put_coll_force(wb, (x, 66, 2608), "spruce_planks", "up", (2, 8, 8, 2))
        _set_force(wb, x, 65, 2609, "spruce_planks")
        _put_coll_force(wb, (x, 66, 2609), "spruce_planks", "up", (8, 16, 16, 8))

    # Raised 5x5 wooden lookout platform OVER THE WATER at Y=66 (X[-5554..-5550], Z[2610..2614])
    for x in range(-5554, -5549):
        for z in range(2610, 2615):
            _set_force(wb, x, 66, z, "spruce_planks")
    # Sturdy submerged spruce pilings supporting all 4 corners + center + pier tip down to Y=62
    for (px, pz) in ((-5554, 2610), (-5550, 2610), (-5554, 2614), (-5550, 2614), (-5552, 2612), (-5552, 2618), (-5551, 2618)):
        for y in range(62, 66):
            _set_force(wb, px, y, pz, "spruce_wood", axis="y")

    # Corner posts above deck (Y=67..70; SE post broken at Y=68)
    for (px, pz, ph) in ((-5554, 2610, 4), (-5550, 2610, 4), (-5554, 2614, 4), (-5550, 2614, 2)):
        for y in range(67, 67 + ph):
            _set_force(wb, px, y, pz, "spruce_wood", axis="y")

    # Structural header & tie beams connecting front-left post (-5554, 70, 2614) to back frame (ZERO floating roof!)
    for z in range(2610, 2615):
        _set_force(wb, -5554, 70, z, "spruce_wood", axis="z")
    for x in range(-5554, -5549):
        _set_force(wb, x, 70, 2610, "spruce_wood", axis="x")

    # Slanted half-collapsed spruce-plank lean-to roof resting solidly on tie beams (Y=71 -> Y=70)
    for x in range(-5554, -5549):
        for z in (2610, 2611, 2612, 2613):
            if x >= -5551 and z >= 2612:
                continue  # Collapsed SE corner
            if z == 2610:
                _put_coll_force(wb, (x, 71, z), "spruce_planks", "up", (10, 4, 4, 10))
            elif z == 2611:
                _put_coll_force(wb, (x, 71, z), "spruce_planks", "up", (4, 1, 1, 4))
                _set_force(wb, x, 70, z, "spruce_planks")
            elif z == 2612:
                _put_coll_force(wb, (x, 70, z), "spruce_planks", "up", (14, 8, 8, 14))
            else:
                _put_coll_force(wb, (x, 70, z), "spruce_planks", "up", (8, 3, 3, 8))

    # Extended rotting fishing/mooring pier jutting south into deep sinkhole (X=-5552..-5551, Z=2615..2619, Y=66!)
    for z in range(2615, 2620):
        for x in (-5552, -5551):
            _set_force(wb, x, 66, z, "spruce_planks")

    # Props: campfire MOVED OFF PLANKS onto stony peat shore at (-5552, 66, 2606)!
    _set_force(wb, -5552, 65, 2606, "cobblestone")
    wb.place_prop("sfz_gouhuo", (-5552, 66, 2606), "south", role="shore_campfire", group="south_lookout")
    # Lookout platform props on raised Y=66 deck (anchored at Y=67!)
    wb.place_prop("sfz_lvsebeibao", (-5553, 67, 2611), "east", role="abandoned_pack", group="south_lookout")
    wb.place_prop("sfz_dishangdeqiyoutong", (-5551, 67, 2611), "west", role="pier_fuel_can", group="south_lookout")
    wb.place_prop("sfz_dishangsanluodemuban", (-5550, 67, 2613), "west", role="collapsed_boards", group="south_lookout")
    wb.place_prop("sfz_laji_4", (-5553, 67, 2613), "south", role="pier_litter", group="south_lookout")

    # Deep circular sinkhole pool south of pier (Y=63 obsidian abyss center, clear of lily pads!)
    for x in range(-5558, -5536):
        for z in range(2619, 2637):
            if wb.name((x, 65, z)) != "minecraft:water":
                continue
            d = math.hypot((x - (-5547.0)) / 9.5, (z - 2628.0) / 8.0)
            if d < 0.62:
                _set_force(wb, x, 62, z, "stone")
                _set_force(wb, x, 63, z, "obsidian" if d < 0.38 else "mycelium")
                _set_force(wb, x, 64, z, "water", level="0")
                _set_force(wb, x, 65, z, "water", level="0")
            elif d < 0.90:
                _set_force(wb, x, 63, z, "clay")
                _set_force(wb, x, 64, z, _peat_mat(x, 64, z, submerged=True))
                _set_force(wb, x, 65, z, "water", level="0")

    # -------------------------------------------------------------------------
    # 4. SLENDER 6-CONNECTED DEAD SPRUCE SKELETONS (Critic #1 FIXED!)
    # -------------------------------------------------------------------------
    skeletons = [
        (-5553, 66, 2408, 10, 101),  # Act I west island overlooking pump shack
        (-5534, 66, 2394, 9, 102),   # Act I north bank
        (-5547, 66, 2513, 11, 103),  # Act II hero snag by causeway & container
        (-5528, 66, 2519, 9, 104),   # Act II SE shore
        (-5558, 66, 2619, 10, 105),  # Act III west edge of sinkhole
        (-5534, 66, 2627, 9, 106),   # Act III east edge of sinkhole
    ]
    for (tx, ty, tz, th, seed) in skeletons:
        _build_slender_spruce_skeleton(wb, tx, ty, tz, th, seed=seed)

    # -------------------------------------------------------------------------
    # 5. ORGANIC MARSH FOLIAGE (Critic #10: varied-height cattails 1-3m, bank-clustered lily pads,
    #    clear dark sinkhole abyss center!)
    # -------------------------------------------------------------------------
    for (fx0, fx1, fz0, fz1) in (
        (-5560, -5520, 2388, 2422),
        (-5558, -5518, 2494, 2528),
        (-5566, -5524, 2598, 2642),
    ):
        for x in range(fx0, fx1 + 1):
            for z in range(fz0, fz1 + 1):
                cur65 = wb.name((x, 65, z))
                cur66 = wb.name((x, 66, z))
                # Keep deep obsidian sinkhole eye (-5554..-5540, 2622..2633) completely dark & clear of lily pads!
                in_abyss = (-5554 <= x <= -5540 and 2622 <= z <= 2633)
                clump = _smooth_noise(x, z, scale=0.32, seed=404)
                if cur65 == "minecraft:water" and cur66 in AIR and not in_abyss:
                    # Cluster lily pads organically near shorelines & pilings!
                    near_solid = any(
                        wb.name((x + dx, 65, z + dz)) not in ("minecraft:water", "minecraft:air")
                        for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2)
                    )
                    if near_solid and clump > 0.10 and det_hash(x, 66, z, 707) < 0.14:
                        _set_force(wb, x, 66, z, "lily_pad")
                elif cur65 in ("minecraft:podzol", "minecraft:mycelium", "minecraft:coarse_dirt", "minecraft:grass_block") and cur66 in AIR:
                    adj_water = any(wb.name((x + dx, 65, z + dz)) == "minecraft:water" for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                    h = det_hash(x, 66, z, 709)
                    if adj_water and clump > -0.05 and h < 0.18:
                        # Varied organic cattail heights: 1, 2, or 3 blocks!
                        ch = 1 if h < 0.05 else (2 if h < 0.13 else 3)
                        for dy in range(ch):
                            if wb.name((x, 66 + dy, z)) in AIR:
                                _set_force(wb, x, 66 + dy, z, "sugar_cane", age="0")
                    elif clump > 0.05 and h < 0.12:
                        _set_force(wb, x, 66, z, "fern")
                    elif h < 0.15:
                        _set_force(wb, x, 66, z, "dead_bush")

    return wb


def render_marsh_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()

    reports = {}
    for name, bbox in (("act1_pump", ACT1_BBOX), ("act2_causeway", ACT2_BBOX), ("act3_sinkhole", ACT3_BBOX)):
        rep = wb.verify(bbox, outdoor=True, check_hd=True)
        print(f"\n>>> VERIFY {name}")
        print_verify_summary(rep, limit=15)
        reports[name] = rep

    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        all_imgs = []

        mesh1 = build_gpu_mesh(overlay, hd_assets, ACT1_BBOX)
        all_imgs.extend(insp.render_views(mesh1, [
            {"eye": (-5554.0, 69.5, 2398.0), "target": (-5546.0, 67.5, 2402.5), "fov": 70.0, "label": "Act I: NW Exterior (No Gauges, Sloped Pipe)"},
            {"eye": (-5534.0, 68.6, 2402.8), "target": (-5546.0, 68.2, 2402.5), "fov": 76.0, "label": "Act I: Player-POV Walkway -> Pump Door"},
        ], size=(960, 540), outdoor=True))

        mesh2 = build_gpu_mesh(overlay, hd_assets, ACT2_BBOX)
        all_imgs.extend(insp.render_views(mesh2, [
            {"eye": (-5528.0, 70.5, 2513.0), "target": (-5541.0, 67.0, 2500.0), "fov": 68.0, "label": "Act II: Corrugated Container & Culvert Arch"},
            {"eye": (-5527.0, 67.8, 2507.5), "target": (-5544.0, 67.0, 2506.0), "fov": 76.0, "label": "Act II: Player-POV Causeway & Fallen Log"},
        ], size=(960, 540), outdoor=True))

        mesh3 = build_gpu_mesh(overlay, hd_assets, ACT3_BBOX)
        all_imgs.extend(insp.render_views(mesh3, [
            {"eye": (-5536.0, 72.0, 2635.0), "target": (-5552.0, 68.0, 2614.0), "fov": 68.0, "label": "Act III: Clear Sinkhole -> Raised Pier & Snags"},
            {"eye": (-5545.0, 68.2, 2618.0), "target": (-5552.0, 68.0, 2612.0), "fov": 74.0, "label": "Act III: Raised Pier on Pilings & Tied Roof"},
        ], size=(960, 540), outdoor=True))

        sheet_p = out_dir / "western_marsh_v3_views.png"
        make_contact_sheet(all_imgs, cols=2, title="Agroprom — Sinkhole Mire v3 (Post-Critic Polish)").save(sheet_p)

    (out_dir / "verify_reports.json").write_text(json.dumps({
        k: {"status": v["status"], "counts": v["counts"], "metrics": v["metrics"], "errors": v["errors"][:20]}
        for k, v in reports.items()
    }, indent=2, ensure_ascii=False), encoding="utf-8")

    return {"reports": reports, "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None, help="Verify all 3 acts & render GPU preview from memory")
    p.add_argument("--apply", action="store_true", help="Commit changes atomically to projecty-world")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_western_marsh(view)
        try:
            res = render_marsh_preview(wb, args.preview)
            statuses = {k: (v["status"], v["counts"]["errors"], v["counts"]["warnings"], v["metrics"]["one_way_trap_clusters"]) for k, v in res["reports"].items()}
            print("PREVIEW_DONE", json.dumps({
                "statuses": statuses,
                "cells_changed": len(wb.edits),
                "features": dict(wb.features),
                "sheet": res["sheet"],
            }, ensure_ascii=False))
        finally:
            wb.close()
        return

    def build_and_check(view: WorldView) -> StudioWorkbench:
        wb = build_western_marsh(view)
        if args.apply:
            for name, bbox in (("act1", ACT1_BBOX), ("act2", ACT2_BBOX), ("act3", ACT3_BBOX)):
                rep = wb.verify(bbox, outdoor=True, check_hd=True)
                if rep["status"] != "PASS":
                    print_verify_summary(rep, limit=15)
                    raise RuntimeError(f"BLOCKED --apply: {name} FAILED map_verify ({rep['counts']['errors']} errors)")
        return wb

    commit_workbench(
        build_and_check,
        apply=args.apply,
        backup_prefix="agroprom-western-marsh-polish-",
        world_path=args.world,
        description="Polish Agroprom Sinkhole Mire addressing all 11 blind critic findings",
        verify_bbox=ACT2_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
