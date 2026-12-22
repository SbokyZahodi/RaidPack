"""Complete architectural rebuild of Западный наблюдательный пост / Кордон лесничества
(West Watch Post) on Svalka (X[-4526..-4468], Z[2420..2472]) in saves/projecty-world.

Replaces the plain white-wool, oak/birch-plank, and red-mushroom-roof boxes with an
atmospheric, iconic Soviet Radiation-Monitoring & Forestry Watchtower Outpost:
  1. Tall Timber-and-Concrete Observation Watchtower (X[-4489..-4481], Z[2430..2438], Y=69..91):
     - Heavy battered poured-concrete bunker base (Y=69..73) with FramedBlocks tapered corner
       buttress plinths and a recessed armored dosimetry/storage room inside (West portal with
       emerald_ore hazard jambs, chamfered concrete haunches, switchgear & bunker_cable tray).
     - Braced dark minecraft:spruce_wood & steel-gusseted elevated tower shaft (Y=74..80) with
       100% walkable switchback staircase (ground Y=69 -> Y=74 bunker roof & wrap-around mid
       catwalk -> Y=77 mid-landing -> Y=81 panoramic watch cabin) and iron_bars safety rails.
     - Cantilevered 360-degree panoramic glass watch cabin (X[-4490..-4480], Z[2429..2439])
       crowned by a seamless 0/16 non-cubic FramedBlocks 4-way hipped rusted sheet-metal roof
       (Y=85..87), tall Soviet lattice radio antenna mast & dish (Y=88..91), and continuous
       external raidpack:bunker_cable power riser.
  2. Fortified Patrol Barrack & Radio House (X[-4498..-4482], Z[2447..2456], Y=69..77):
     - Weathered Soviet red-brick lower story, dark spruce_wood timber upper gables & concrete
       corner pilasters, continuous 0/16 non-cubic FramedBlocks pitched rusted sheet-metal gable
       roof with 1m overhangs, tall red-brick chimney rising over the West stove flue, recessed
       barred windows, and a deep cantilevered North porch (Z[2444..2446]) over concrete steps.
     - Divided lived-in interior: East Radio & Patrol Dispatch Room (desk, chair, vintage radio,
       instrument console, filing cabinet, weapons rack, safe) and West Sleeping Quarters (twin
       iron-frame bunks, lockers, backpacks, cast-iron stove, rations & floor grime).
  3. Sunken Concrete Root-Cellar / Supply Dugout & Generator Lean-To (West Flank):
     - Earth-bermed sunken concrete supply cellar (X[-4516..-4509], Z[2433..2439], floor Y=66)
       covered by a strictly single-layer FramedBlocks grass/dirt embankment (0 soil sawtooth!),
       entered from East via an angled FramedBlocks concrete bunker hood and 3 walkable steps.
     - Adjacent spruce_wood & rusted-steel Generator & Fuel Lean-To (X[-4517..-4507], Z[2446..2454])
       with slanted FramedBlocks roof, diesel generator, switchgear, fuel drums, workbench, and
       overhead raidpack:bunker_cable power lines on spruce_wood utility poles feeding the
       Watchtower and Patrol Barrack.
  4. 3D Volumetric Soviet PO-2 Perimeter Fence, Fortified Gate, East Breach & Camp Courtyard:
     - Volumetric sovitwallbot/sovitwalltop + sfz_tiesiwang barbed wire + beveled stone_bricks
       piers enclosing X[-4519..-4475], Z[2427..2464] on the flat Y=68 datum with smooth gravel
       blending into surrounding terrain (preserving North tree & West dugout untouched).
     - Fortified South Vehicle Gate (Z=2464, X[-4503..-4493]) with hazard-striped piers, steel
       overhead warning gantry, concrete chicane roadblocks, and sandbag guard nest.
     - Collapsed East Flank Breach (X=-4475, Z[2448..2454]) facing Vehicle Cemetery with tilted
       FramedBlocks rubble slabs, barricade, and patrol track.
     - Central burn-barrel camp hearth, SE covered supply shelter, SW outhouse, and ~50 grounded
       role-linked ZCraft props (props_skipped == 0).

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock, staged MCA
verification, refreshed chunk timestamps, Heightmaps reset / isLightOn=0, SHA-256 backup +
block journal + read-back verification + protected template SHA-256 check.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
import copy
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_ADAPT, MAP_STUDIO):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rebuild_nii_framed import make_collapsible_be, make_collapsible_state  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"

# Strict spatial boundary for all real block edits
EDIT_X0, EDIT_X1 = -4526, -4468
EDIT_Y0, EDIT_Y1 = 63, 93
EDIT_Z0, EDIT_Z1 = 2420, 2472

# Natural ground datum across the compound plateau
GROUND_Y = 68
WALK_Y = 69

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand", "minecraft:packed_mud",
}
BANNED_BLOCKS = {
    "minecraft:chain",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:redstone_lamp",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:jack_o_lantern",
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:white_wool",
    "zcraft_decorations:sfz_cslupai_2",
    "zcraft_decorations:sfz_cslupai_3",
}
FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def blockpos_as_long(x: int, y: int, z: int) -> int:
    val = ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF)
    return val - (1 << 64) if val >= (1 << 63) else val


def unpack_origin_long(raw: int) -> tuple[int, int, int]:
    raw &= (1 << 64) - 1
    ox = raw >> 38
    if ox >= (1 << 25):
        ox -= (1 << 26)
    oz = (raw >> 12) & ((1 << 26) - 1)
    if oz >= (1 << 25):
        oz -= (1 << 26)
    oy = raw & 4095
    if oy >= 2048:
        oy -= 4096
    return (ox, oy, oz)


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


class WestWatchPostPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.features: list[str] = []
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def is_preserved(self, pos: tuple[int, int, int]) -> bool:
        x, y, z = pos
        # Preserve the existing West map-edge dugout/tunnel depression at X <= -4525, Z=2435..2445
        if x <= -4525 and 2435 <= z <= 2445:
            return True
        # Preserve surrounding forest trees outside the fenced compound (e.g. North tree at Z <= 2423)
        on = self.orig_name(pos)
        if ("_log" in on or "_leaves" in on) and not (-4519 <= x <= -4475 and 2427 <= z <= 2464):
            return True
        return False

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        x, y, z = pos
        assert EDIT_X0 <= x <= EDIT_X1 and EDIT_Y0 <= y <= EDIT_Y1 and EDIT_Z0 <= z <= EDIT_Z1, (
            f"Out of strict West Watch Post edit bounds: {pos}"
        )
        assert not self.is_preserved(pos), f"Refusing to overwrite preserved tree/dugout at {pos}"
        n = get(blk, "Name")
        assert n not in BANNED_BLOCKS, f"Banned block {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign banned: {n} at {pos}"
        if "_log" in n or ("_wood" in n and n != "minecraft:spruce_wood"):
            raise AssertionError(f"Only minecraft:spruce_wood allowed for logs/beams, got {n} at {pos}")
        if be is not None and get(be, "id") == FRAME:
            camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
            assert camo not in BANNED_BLOCKS, f"Banned FramedBlocks camo {camo} at {pos}"
        self.edits[pos] = copy.deepcopy(blk)
        self.bes.pop(pos, None)
        if be is not None:
            self.bes[pos] = copy.deepcopy(be)

    def b(self, x: int, y: int, z: int, name: str, **props):
        self.put((x, y, z), state(name, **props))

    def fill(self, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, name: str, **props):
        blk = state(name, **props)
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    self.put((x, y, z), blk)

    def put_collapsible(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
    ):
        x, y, z = pos
        full = material if ":" in material else "minecraft:" + material
        assert full not in BANNED_BLOCKS, f"Banned collapsible material {full} at {pos}"
        assert max(depths) > 0 and min(depths) >= 0 and max(depths) <= 16, (
            f"Invalid collapsible depths {depths} at {pos}"
        )
        self.put(
            pos,
            make_collapsible_state(face, rot_split=rot_split),
            make_collapsible_be(x, y, z, material, face, depths, props),
        )
        self.stats["framed_collapsible"] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self.put(pos, state("raidpack:bunker_cable", axis=axis, mount=mount))
        self.stats["bunker_cables"] += 1

    def put_pane(self, x: int, y: int, z: int, axis: str, kind: str = "glass_pane"):
        ew = "true" if axis == "x" else "false"
        ns = "true" if axis == "z" else "false"
        self.b(x, y, z, kind, north=ns, south=ns, east=ew, west=ew, waterlogged="false")

    def put_rail_bar(self, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
        self.b(
            x, y, z, "iron_bars",
            north="true" if n else "false",
            south="true" if s else "false",
            east="true" if e else "false",
            west="true" if w else "false",
            waterlogged="false",
        )

    def is_full_solid_support(self, pos: tuple[int, int, int]) -> bool:
        n = self.cur_name(pos)
        if n in AIR | PLANTS:
            return False
        if n == FRAME or n.startswith("framedblocks:") or n.startswith("zcraft_decorations:") or n.startswith("raidpack:"):
            return False
        if any(n.endswith(suf) for suf in ("_slab", "_stairs", "_pane", "_bars", "_fence", "_wall", "rail", "ladder", "trapdoor", "door")):
            return False
        return True

    def place_zcraft(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        zone: str = "",
        role: str = "",
    ) -> bool:
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        assert f"zcraft_decorations:{pid}" not in BANNED_BLOCKS, f"Banned prop {pid}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if not (EDIT_X0 <= q[0] <= EDIT_X1 and EDIT_Y0 <= q[1] <= EDIT_Y1 and EDIT_Z0 <= q[2] <= EDIT_Z1):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "zone": zone, "why": f"oob:{q}"})
                return False
            if self.is_preserved(q):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "zone": zone, "why": f"preserved:{q}"})
                return False
            qn = self.cur_name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "zone": zone, "why": f"occupied:{qn}@{q}"})
                return False

        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            if not self.is_full_solid_support(below):
                self.skipped_props.append({
                    "id": pid,
                    "pos": [x, py, z],
                    "zone": zone,
                    "why": f"unsupported:{self.cur_name(below)}@{below}",
                })
                return False

        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if q == anchor:
                self.put(q, state("zcraft_decorations:" + pid, facing=facing))
            else:
                self.put(
                    q,
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, q[0]),
                        "y": (3, q[1]),
                        "z": (3, q[2]),
                        "keepPacked": (1, 0),
                        "Origin": (4, packed_position(anchor)),
                        "BlockName": (8, pid),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        self.prop_log.append({
            "id": pid,
            "pos": list(anchor),
            "facing": facing,
            "zone": zone,
            "role": role,
            "cells": len(cells),
        })
        self.stats["zcraft_props"] += 1
        return True

    # =========================================================================
    # PHASE 0: CLEAN DEMOLITION OF OLD WOOL/PLANK/MUSHROOM BOXES & ORPHAN PROXIES
    # =========================================================================
    def clear_old_structures(self):
        # Clear all old non-natural structures inside the outpost plateau + gate/breach aprons (Y=69..92)
        for x in range(-4520, -4469):
            for z in range(2425, 2470):
                for y in range(69, 93):
                    p = (x, y, z)
                    if self.is_preserved(p):
                        continue
                    n = self.orig_name(p)
                    if n in AIR:
                        continue
                    # Preserve natural hillside soil/grass slopes outside the fenced yard
                    in_yard = (-4519 <= x <= -4475 and 2427 <= z <= 2464)
                    if not in_yard:
                        if n in SOIL:
                            continue
                        if n == FRAME:
                            be = self.view.entities.get(p)
                            camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                            if camo in SOIL:
                                continue
                    self.b(x, y, z, "air")
                    self.stats["cleared_old_blocks"] += 1

        # Remove any stray old structural blocks embedded in Y=68 inside the yard (e.g. oak_planks floor)
        for x in range(-4519, -4474):
            for z in range(2427, 2465):
                n68 = self.orig_name((x, 68, z))
                if n68 not in SOIL and n68 not in AIR:
                    self.b(x, 68, z, "dirt")

        # Sweep any orphaned collision_proxy entities inside our box whose Origin was cleared
        for q, be in list(self.view.entities.items()):
            if not (EDIT_X0 <= q[0] <= EDIT_X1 and EDIT_Y0 <= q[1] <= EDIT_Y1 and EDIT_Z0 <= q[2] <= EDIT_Z1):
                continue
            if self.is_preserved(q) or q in self.edits:
                continue
            if get(be, "id") == "zcraft_decorations:collision_proxy":
                orig = unpack_origin_long(get(be, "Origin"))
                if orig in self.edits and self.cur_name(orig) in AIR:
                    self.b(*q, "air")
                    self.stats["cleared_orphan_proxies"] += 1

    # =========================================================================
    # PHASE 1: SUBGRADE, WEATHERED GRAVEL/MUD COURTYARD & APPROACH ROADS
    # =========================================================================
    def build_ground_and_paving(self):
        def ensure_subgrade(x: int, z: int):
            for y in (66, 67):
                if self.cur_name((x, y, z)) in AIR | PLANTS:
                    self.b(x, y, z, "dirt")

        # 1A. Enclosed Compound Courtyard & Building Pads (X[-4519..-4475], Z[2427..2464], Y=68)
        for x in range(-4519, -4474):
            for z in range(2427, 2465):
                ensure_subgrade(x, z)
                h = det_hash(x, z, 111)
                in_tower = (-4489 <= x <= -4481 and 2430 <= z <= 2438)
                in_barrack = (-4498 <= x <= -4482 and 2447 <= z <= 2456)
                in_porch = (-4496 <= x <= -4484 and 2444 <= z <= 2446)
                in_generator = (-4517 <= x <= -4507 and 2446 <= z <= 2454)
                in_se_shelter = (-4484 <= x <= -4477 and 2459 <= z <= 2462)
                in_camp = (-4506 <= x <= -4499 and 2440 <= z <= 2445)
                # Rutted patrol/vehicle tracks connecting South Gate -> Yard Center -> East Breach & Generator
                on_south_drive = (-4502 <= x <= -4494 and 2457 <= z <= 2464)
                on_west_drive = (-4506 <= x <= -4499 and 2445 <= z <= 2460)
                on_east_track = (-4493 <= x <= -4475 and 2448 <= z <= 2454) or (-4498 <= x <= -4480 and 2440 <= z <= 2443)
                fence_rim = (x in (-4519, -4475) or z in (2427, 2464))

                if in_tower:
                    mat = "smooth_stone" if h < 0.72 else "stone"
                elif in_barrack:
                    # East radio/dispatch room: smooth Soviet concrete; West bunk quarters: worn dark parquet!
                    if x >= -4490:
                        mat = "smooth_stone" if h < 0.65 else ("stone" if h < 0.88 else "clay")
                    else:
                        mat = "dark_oak_planks"
                elif in_porch:
                    mat = "stone" if h < 0.65 else "andesite"
                elif in_generator:
                    # Oil-stained concrete slab under diesel generator & fuel drums
                    mat = "clay" if (-4515 <= x <= -4510 and 2448 <= z <= 2452 and h < 0.55) else (
                        "smooth_stone" if h < 0.65 else "andesite"
                    )
                elif in_se_shelter:
                    mat = "stone" if h < 0.65 else "andesite"
                elif in_camp:
                    # Packed earth/gravel camp circle with stone hearth in the center (-4502, 2442)
                    if -4503 <= x <= -4501 and 2441 <= z <= 2443:
                        mat = "cobblestone" if h < 0.5 else "andesite"
                    else:
                        mat = "coarse_dirt" if h < 0.58 else "gravel"
                elif fence_rim:
                    mat = "stone" if h < 0.5 else "gravel"
                elif on_south_drive or on_west_drive or on_east_track:
                    # Muddy gravel wheel-rut tracks
                    mat = "gravel" if h < 0.58 else ("coarse_dirt" if h < 0.84 else "cobblestone")
                else:
                    # Weathered grassy-mud outpost compound (organic patches, zero checkerboard)
                    if h < 0.42:
                        mat = "coarse_dirt"
                    elif h < 0.72:
                        mat = "gravel"
                    elif h < 0.88:
                        mat = "grass_block"
                    else:
                        mat = "podzol"
                self.b(x, GROUND_Y, z, mat)
                if self.cur_name((x, WALK_Y, z)) in PLANTS:
                    self.b(x, WALK_Y, z, "air")

        # 1B. South Main Gravel Road Connection (X[-4503..-4493], Z[2465..2472], matching Y=68)
        for x in range(-4503, -4492):
            for z in range(2465, 2473):
                if self.orig_name((x, GROUND_Y, z)) in SOIL or self.cur_name((x, GROUND_Y, z)) in SOIL:
                    h = det_hash(x, z, 212)
                    edge = (x in (-4503, -4493))
                    mat = "coarse_dirt" if (edge and h < 0.65) else ("gravel" if h < 0.7 else "coarse_dirt")
                    self.b(x, GROUND_Y, z, mat)
                    if self.cur_name((x, WALK_Y, z)) in PLANTS:
                        self.b(x, WALK_Y, z, "air")

        # 1C. East Patrol Track out of Collapsed Breach toward Vehicle Cemetery (X[-4474..-4468], Z[2448..2455])
        for x in range(-4474, -4467):
            for z in range(2448, 2456):
                if self.orig_name((x, GROUND_Y, z)) in SOIL:
                    h = det_hash(x, z, 313)
                    mat = "gravel" if h < 0.62 else ("coarse_dirt" if h < 0.88 else "cobblestone")
                    self.b(x, GROUND_Y, z, mat)
                    if self.cur_name((x, WALK_Y, z)) in PLANTS:
                        self.b(x, WALK_Y, z, "air")

        # 1D. West Wicket Footpath toward Forest/West Dugout (X[-4524..-4520], Z[2445..2448])
        for x in range(-4524, -4519):
            for z in range(2445, 2449):
                if self.orig_name((x, GROUND_Y, z)) in SOIL and not self.is_preserved((x, GROUND_Y, z)):
                    h = det_hash(x, z, 414)
                    self.b(x, GROUND_Y, z, "coarse_dirt" if h < 0.6 else "gravel")
                    if self.cur_name((x, WALK_Y, z)) in PLANTS:
                        self.b(x, WALK_Y, z, "air")

        self.features.append("Weathered gravel/mud outpost yard on natural Y=68 datum with smooth South/East/West road blending")

    # =========================================================================
    # PHASE 2: TALL TIMBER-AND-CONCRETE OBSERVATION WATCHTOWER (Y=69..91)
    # =========================================================================
    def build_watchtower(self):
        tx0, tx1 = -4489, -4481
        tz0, tz1 = 2430, 2438
        cx, cz = -4485, 2434

        # 2A. Heavy Battered Concrete Bunker Base (X[-4489..-4481], Z[2430..2438], Y=69..73)
        # Clear interior room (X[-4488..-4482], Z[2431..2437], Y=69..72)
        self.fill(tx0 + 1, tx1 - 1, 69, 72, tz0 + 1, tz1 - 1, "air")
        for x in range(tx0, tx1 + 1):
            for z in range(tz0, tz1 + 1):
                if x not in (tx0, tx1) and z not in (tz0, tz1):
                    continue
                is_corner = (x in (tx0, tx1) and z in (tz0, tz1))
                for y in range(69, 74):
                    if y == 73:
                        mat = "stone_bricks" if is_corner else "stone"
                    elif is_corner:
                        mat = "stone_bricks" if y == 69 else "gray_wool"
                    elif y == 69:
                        mat = "magenta_wool" if (x + z) % 3 != 0 else "andesite"
                    else:
                        damp = (y == 70 and det_hash(x, z, y) < 0.3)
                        mat = "clay" if damp else ("gray_wool" if y == 72 else "stone")
                    self.b(x, y, z, mat)

        # Solid concrete bunker roof slab at Y=73 (serves as Tower Mid-Platform floor -> walk at Y=74!)
        for x in range(tx0 + 1, tx1):
            for z in range(tz0 + 1, tz1):
                self.b(x, 73, z, "smooth_stone" if det_hash(x, z, 501) < 0.7 else "stone")

        # Recessed Armored Storage Entrance on West face of Bunker Base (X=-4489, Z=2433..2435, Y=69..71)
        self.fill(tx0, tx0, 69, 71, 2433, 2435, "air")
        for z in range(2432, 2437):
            self.b(tx0, 72, z, "black_concrete")  # Heavy steel portal lintel
        # Chamfered FramedBlocks concrete haunches inside top corners of doorway (0/16 smooth)
        self.put_collapsible((tx0, 71, 2433), "gray_wool", "down", (6, 16, 16, 6))
        self.put_collapsible((tx0, 71, 2435), "gray_wool", "down", (16, 6, 6, 16))
        # Soviet yellow-black hazard striping on doorway jambs
        for jz in (2432, 2436):
            for y in (69, 70):
                self.b(tx0, y, jz, "emerald_ore")
        # Small armored firing slit / ventilation windows on North & East bunker faces (Y=71)
        for sx in (-4486, -4484):
            self.put_pane(sx, 71, tz0, "x", "iron_bars")
        for sz in (2433, 2435):
            self.put_pane(tx1, 71, sz, "z", "iron_bars")
        # Interior ceiling raidpack:bunker_cable tray + vertical drop to switchgear inside bunker room
        for x in range(tx0 + 1, tx1):
            self.put_cable((x, 72, 2432), axis="x", mount="ceiling")
        for y in (69, 70, 71):
            self.put_cable((-4482, y, 2432), axis="y", mount="wall_east")

        # Battered FramedBlocks Concrete Buttress Plinths on Bunker Base exterior corners & faces!
        # Smooth continuous 4-block vertical taper: 16->12 (Y69), 12->8 (Y70), 8->4 (Y71), 4->1 (Y72)
        bunker_batters = [
            # North face (Z=2429)
            (-4489, 2429, "north"), (-4488, 2429, "north"), (-4482, 2429, "north"), (-4481, 2429, "north"),
            # East face (X=-4480)
            (-4480, 2430, "east"), (-4480, 2431, "east"), (-4480, 2437, "east"), (-4480, 2438, "east"),
            # West face (X=-4490, clear of West doorway Z=2432..2436!)
            (-4490, 2430, "west"), (-4490, 2431, "west"), (-4490, 2437, "west"), (-4490, 2438, "west"),
            # South-West corner (clear of exterior entry stair climbing along Z=2439 X=-4488..-4483!)
            (-4489, 2439, "south"), (-4481, 2439, "south"),
        ]
        for bx, bz, face in bunker_batters:
            for y, (top_d, bot_d) in ((69, (12, 16)), (70, (8, 12)), (71, (4, 8)), (72, (1, 4))):
                mat = "stone_bricks" if y == 69 else "gray_wool"
                self.put_collapsible((bx, y, bz), mat, face, (top_d, bot_d, bot_d, top_d))

        # 2B. Flight 1 — Walkable Exterior Concrete Staircase climbing from Ground (Y=69) to Bunker Roof Deck (Y=74)
        # Climbs East along South bunker face (Z=2439, X=-4488..-4484 -> landing at X=-4483..-4482, Z=2439 -> steps North onto Z=2438!)
        for step in range(5):
            sx = -4488 + step
            sy = 69 + step
            self.b(sx, sy, 2439, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            for uy in range(69, sy):
                self.b(sx, uy, 2439, "stone_bricks" if uy == 69 else "stone")
            # Outer iron handrail on Z=2440? No, keep stair clean with side curb & handrail on South edge!
            self.put_rail_bar(sx, sy, 2440, e=(step < 4), w=(step > 0))
            if step >= 1:
                self.b(sx, sy - 1, 2440, "stone")
        # Top stair arrival landing at X=-4483..-4482, Z=2439, Y=73 (flush with Y=73 bunker roof!)
        for lx in (-4483, -4482):
            self.b(lx, 73, 2439, "stone")
            for uy in range(69, 73):
                if lx == -4482:
                    self.b(lx, uy, 2439, "gray_wool")
            self.put_rail_bar(lx, 74, 2440, e=(lx == -4483), w=True)
        # Landing handrail on East end (-4481, 74, 2439)
        self.put_rail_bar(-4481, 74, 2439, n=True, s=False, w=False)

        # 2C. Dramatic Braced minecraft:spruce_wood & Steel-Framed Elevated Tower Shaft (Y=74..80)
        # Four heavy vertical corner timber-and-steel legs at X∈{-4488, -4482}, Z∈{2431, 2437}
        leg_coords = ((-4488, 2431), (-4482, 2431), (-4488, 2437), (-4482, 2437))
        for lx, lz in leg_coords:
            for y in range(74, 81):
                # Steel gusset collars at floor/platform joints (Y=74, 77, 80), spruce_wood timber posts between
                if y in (74, 77, 80):
                    self.b(lx, y, lz, "black_concrete")
                else:
                    self.b(lx, y, lz, "spruce_wood", axis="y")

        # Horizontal perimeter timber tie-beams at Mid-Landing (Y=77) and Cabin Deck support (Y=80)
        for y in (77, 80):
            for x in range(-4487, -4482):
                self.b(x, y, 2431, "spruce_wood", axis="x")
                self.b(x, y, 2437, "spruce_wood", axis="x")
            for z in range(2432, 2437):
                self.b(-4488, y, z, "spruce_wood", axis="z")
                self.b(-4482, y, z, "spruce_wood", axis="z")

        # Continuous horizontal iron_bars tension ties connecting corner timber posts cleanly (zero floating staggered bars!)
        for y_tie in (76, 79):
            for x in range(-4487, -4482):
                self.put_rail_bar(x, y_tie, 2431, e=True, w=True)
                if y_tie == 79:
                    self.put_rail_bar(x, y_tie, 2437, e=True, w=True)
            for z in range(2432, 2437):
                self.put_rail_bar(-4482, y_tie, z, n=True, s=True)
                self.put_rail_bar(-4488, y_tie, z, n=True, s=True)

        # Perimeter Safety Rail around Bunker Roof Deck (Y=74, leaving South stair landing gap X=-4483..-4482 open!)
        for x in range(tx0, tx1 + 1):
            self.put_rail_bar(x, 74, tz0, e=(x < tx1), w=(x > tx0))
            if x not in (-4483, -4482):
                self.put_rail_bar(x, 74, tz1, e=(x < tx1 and x != -4484), w=(x > tx0 and x != -4481))
        for z in range(tz0 + 1, tz1):
            self.put_rail_bar(tx0, 74, z, n=True, s=True)
            self.put_rail_bar(tx1, 74, z, n=True, s=True)

        # 2D. Mid-Level Wrap-Around Observation Catwalk (Y=77 deck, standing Y=78)
        # Walkable ring X[-4489..-4481], Z[2430..2438] + outer cantilevered safety rail rim X[-4490..-4480], Z[2429..2439]!
        for x in range(tx0 - 1, tx1 + 2):
            for z in range(tz0 - 1, tz1 + 2):
                on_outer = (x in (tx0 - 1, tx1 + 1) or z in (tz0 - 1, tz1 + 1))
                on_walk = (not on_outer) and (x in (tx0, tx1) or z in (tz0, tz1))
                if on_outer:
                    self.put_collapsible((x, 77, z), "spruce_wood", "down", (8, 8, 8, 8))
                    n_c = (z > tz0 - 1 and x in (tx0 - 1, tx1 + 1))
                    s_c = (z < tz1 + 1 and x in (tx0 - 1, tx1 + 1))
                    e_c = (x < tx1 + 1 and z in (tz0 - 1, tz1 + 1))
                    w_c = (x > tx0 - 1 and z in (tz0 - 1, tz1 + 1))
                    self.put_rail_bar(x, 78, z, n=n_c, s=s_c, e=e_c, w=w_c)
                elif on_walk:
                    self.b(x, 77, z, "spruce_planks")
        # Sandbag firing parapet on East mid-catwalk edge overlooking Vehicle Cemetery!
        for sz in (2433, 2434, 2435):
            self.b(tx1 + 1, 78, sz, "sponge")
        # Interior Mid-Landing Deck Floor at Y=77 (X[-4487..-4483], Z[2432..2436], leaving stairwells open!)
        for x in range(-4487, -4482):
            for z in range(2432, 2437):
                self.b(x, 77, z, "spruce_planks")

        # 2E. Flight 2 (Y=74 -> Y=78) & Flight 3 (Y=78 -> Y=81) — 100% Walkable Switchback Timber Stairs!
        # Flight 2: Climbs North inside East interior bay (X=-4483, Z=2436..2433, Y=74..77 -> steps onto Y=77 landing at Z=2432!)
        # Carve stairwell opening in Y=77 deck along X=-4483, Z=2433..2436
        self.fill(-4483, -4483, 77, 77, 2433, 2436, "air")
        for step in range(4):
            sz = 2436 - step
            sy = 74 + step
            self.b(-4483, sy, sz, "spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            if step >= 1:
                self.b(-4483, sy - 1, sz, "spruce_planks")
            # Clear 3+ blocks headroom above every tread
            for cy in range(sy + 1, min(80, sy + 4)):
                self.b(-4483, cy, sz, "air")
        # Clear arrival at (-4483, 78..79, 2432) and safety rail beside Flight 2 stairwell (X=-4484, Z=2434..2436, Y=78)
        self.fill(-4483, -4483, 78, 79, 2432, 2432, "air")
        for rz in (2434, 2435, 2436):
            self.put_rail_bar(-4484, 78, rz, n=(rz > 2434), s=(rz < 2436))
        # Doorway gap onto South mid-catwalk at (-4485, 78..79, 2437) so players can walk 360° around the Y=78 catwalk!
        self.fill(-4485, -4485, 78, 79, 2437, 2437, "air")

        # 2F. Cantilevered 360-Degree Panoramic Watch Cabin (Deck Y=80, Cabin Y=81..84)
        # Walkable exterior 360° catwalk ring at X[-4490..-4480], Z[2429..2439] + outer handrail rim X[-4491..-4479], Z[2428..2440]!
        for x in range(tx0 - 2, tx1 + 3):
            for z in range(tz0 - 2, tz1 + 3):
                on_rail_rim = (x in (tx0 - 2, tx1 + 2) or z in (tz0 - 2, tz1 + 2))
                on_catwalk = (not on_rail_rim) and (x in (tx0 - 1, tx1 + 1) or z in (tz0 - 1, tz1 + 1))
                if on_rail_rim:
                    self.put_collapsible((x, 80, z), "stone", "down", (8, 8, 8, 8))
                    n_c = (z > tz0 - 2 and x in (tx0 - 2, tx1 + 2))
                    s_c = (z < tz1 + 2 and x in (tx0 - 2, tx1 + 2))
                    e_c = (x < tx1 + 2 and z in (tz0 - 2, tz1 + 2))
                    w_c = (x > tx0 - 2 and z in (tz0 - 2, tz1 + 2))
                    self.put_rail_bar(x, 81, z, n=n_c, s=s_c, e=e_c, w=w_c)
                elif on_catwalk:
                    self.b(x, 80, z, "stone")
                else:
                    self.b(x, 80, z, "dark_oak_planks" if (tx0 < x < tx1 and tz0 < z < tz1) else "spruce_wood", axis="x" if z in (tz0, tz1) else "z")

        # Flared FramedBlocks timber cantilever corbel brackets at Y=79 on the outer rim (above Y=78 handrail, zero head collision!)
        for bx in (-4488, -4485, -4482):
            self.put_collapsible((bx, 79, tz0 - 1), "spruce_wood", "north", (16, 4, 4, 16))
            self.put_collapsible((bx, 79, tz1 + 1), "spruce_wood", "south", (16, 4, 4, 16))
        for bz in (2431, 2434, 2437):
            self.put_collapsible((tx0 - 1, 79, bz), "spruce_wood", "west", (16, 4, 4, 16))
            self.put_collapsible((tx1 + 1, 79, bz), "spruce_wood", "east", (16, 4, 4, 16))

        # Flight 3: Climbs West along North interior bay (Z=2432, X=-4484..-4486, Y=78..80 -> steps onto Y=80 Cabin floor at X=-4487!)
        # Carve stairwell opening in Y=80 Cabin deck along Z=2432, X=-4484..-4486
        self.fill(-4486, -4484, 80, 80, 2432, 2432, "air")
        for step in range(3):
            sx = -4484 - step
            sy = 78 + step
            self.b(sx, sy, 2432, "spruce_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
            if step >= 1:
                self.b(sx, sy - 1, 2432, "spruce_planks")
            for cy in range(sy + 1, min(84, sy + 4)):
                self.b(sx, cy, 2432, "air")
        # Clear arrival at (-4487, 81..83, 2432) & safety rail along South edge of Cabin stairwell (Z=2433, X=-4486..-4484)
        self.fill(-4487, -4487, 81, 83, 2432, 2432, "air")
        for rx in (-4486, -4485, -4484):
            self.put_rail_bar(rx, 81, 2433, e=(rx < -4484), w=(rx > -4486))

        # Watch Cabin Walls (X[-4489..-4481], Z[2430..2438], Y=81..84)
        for x in range(tx0, tx1 + 1):
            for z in range(tz0, tz1 + 1):
                if x not in (tx0, tx1) and z not in (tz0, tz1):
                    continue
                is_corner = (x in (tx0, tx1) and z in (tz0, tz1))
                # Doorway onto South exterior catwalk at (-4485, 81..82, 2438)
                if x == -4485 and z == tz1:
                    self.b(x, 81, z, "air")
                    self.b(x, 82, z, "air")
                    self.b(x, 83, z, "black_concrete")
                    self.b(x, 84, z, "cyan_terracotta")
                    continue
                if is_corner:
                    for y in range(81, 85):
                        self.b(x, y, z, "black_concrete" if y in (82, 83) else "spruce_wood", **({} if y in (82, 83) else {"axis": "y"}))
                else:
                    # Weathered steel/timber waist parapet at Y=81, 360 panoramic glass at Y=82..83, fascia at Y=84
                    self.b(x, 81, z, "cyan_terracotta" if (x + z) % 2 == 0 else "spruce_planks")
                    axis = "x" if z in (tz0, tz1) else "z"
                    for y in (82, 83):
                        if x == -4483 and z == tz1 and y == 82:
                            self.b(x, y, z, "air")  # Subtle weathered broken observation pane
                        else:
                            self.put_pane(x, y, z, axis, "iron_bars" if (x + z) % 4 == 0 else "glass_pane")
                    self.b(x, 84, z, "cyan_terracotta")

        # Built-in Soviet Dosimetry/Radio Instrument Console facing East Window (X=-4482, Z=2434..2436, Y=81)
        for cz_i in (2434, 2435, 2436):
            self.b(-4482, 81, cz_i, "orange_glazed_terracotta", facing="west")
        # Solid cabin ceiling tie-ring at Y=84 (inside cabin) so roof mounts cleanly
        for x in range(tx0 + 1, tx1):
            for z in range(tz0 + 1, tz1):
                self.b(x, 84, z, "spruce_planks")

        # 2G. Non-Cubic 0/16 Seamless FramedBlocks 4-Way Hipped Rusted Sheet-Metal Roof (X[-4491..-4479], Z[2428..2440], Y=85..87)
        # Exact continuous pyramid heightfield H(vx, vz) = 85.0 + 0.5 * (6.5 - max(|vx - cx_c|, |vz - cz_c|))
        # Every vertex is an exact half-integer {85.0, 85.5, 86.0, 86.5, 87.0, 87.5, 88.0} -> 0/16 seamless on all 4 faces & hips!
        cx_c = cx + 0.5  # -4484.5
        cz_c = cz + 0.5  # 2434.5

        def hip_h(vx: int, vz: int) -> float:
            r = max(abs(vx - cx_c), abs(vz - cz_c))
            return 85.0 + 0.5 * max(0.0, 6.5 - r)

        for x in range(cx - 6, cx + 7):
            for z in range(cz - 6, cz + 7):
                # Corner order for FramedBlocks face="up": (NW, SW, SE, NE)
                hs = (
                    hip_h(x, z),
                    hip_h(x, z + 1),
                    hip_h(x + 1, z + 1),
                    hip_h(x + 1, z),
                )
                h_max = max(hs)
                h_min = min(hs)
                # Pick exact integer block layer containing [h_min, h_max]
                if h_min == h_max and abs(h_min - round(h_min)) < 1e-6:
                    fy = int(round(h_min)) - 1
                else:
                    fy = int(h_min)
                    if h_max > fy + 1.0 + 1e-6:
                        fy = int(h_max) - 1
                depths = tuple(int(round((hv - fy) * 16)) for hv in hs)
                # Fill solid underside deck below higher roof rings so cabin ceiling & eaves are airtight
                for sy in range(85, fy):
                    self.b(x, sy, z, "cyan_terracotta" if (abs(x - cx) >= 4 or abs(z - cz) >= 4) else "spruce_planks")
                # Material: rusted iron sheet metal with galvanized ridge/eave flashings
                on_eave = (abs(x - cx) == 6 or abs(z - cz) == 6)
                on_hip = (abs(x - cx) == abs(z - cz))
                if on_eave or on_hip:
                    mat = "cyan_terracotta"
                else:
                    mat = "brown_wool" if det_hash(x, z, 777) < 0.36 else "nether_bricks"
                # Orient diagonal split cleanly on NE/SW hip corners
                rot_split = ((x - cx) * (z - cz) > 0)
                if depths == (16, 16, 16, 16):
                    self.b(x, fy, z, "cyan_terracotta")
                else:
                    self.put_collapsible((x, fy, z), mat, "up", depths, rot_split=rot_split)

        # Apex metal cap + Tall Soviet Lattice Radio Antenna Mast & Parabolic Dish (Y=88..91)
        self.put_collapsible((cx, 88, cz), "cyan_terracotta", "up", (4, 4, 4, 4))
        # Main vertical lattice mast at (-4486, Y=88..91, 2433)
        self.b(-4486, 87, 2433, "black_concrete")
        for y in range(88, 92):
            self.put_rail_bar(-4486, y, 2433, n=(y == 90), s=(y == 90), e=(y in (89, 91)), w=(y in (89, 91)))
        for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            self.put_rail_bar(-4486 + dx, 90, 2433 + dz, n=(dz == 1), s=(dz == -1), e=(dx == -1), w=(dx == 1))
        # Secondary angled radio dish bracket on East roof slope (-4483, 87..88, 2434)
        self.put_rail_bar(-4483, 87, 2434, e=True)
        self.put_collapsible((-4482, 88, 2434), "iron_block", "west", (12, 4, 4, 12))

        # External armored raidpack:bunker_cable power riser climbing West face of Watchtower up to Y=79 under cabin deck!
        for y in range(69, 80):
            self.put_cable((-4490, y, 2432), axis="y", mount="wall_east")

        self.features.append("Tall ~17m Watchtower (Y=69..91): battered concrete bunker base + dosimetry room, braced spruce_wood shaft, 100% walkable switchback stairs, 360° panoramic cabin, seamless 0/16 FramedBlocks 4-way hipped roof & radio mast")

    # =========================================================================
    # PHASE 3: FORTIFIED PATROL BARRACK & RADIO HOUSE (X[-4498..-4482], Z[2447..2456])
    # =========================================================================
    def build_patrol_barrack(self):
        bx0, bx1 = -4498, -4482
        bz0, bz1 = 2447, 2456

        # 3A. Perimeter Walls (Y=69..72): Concrete plinth + Weathered Red Brick + Concrete Corner Pilasters
        pil_x = {bx0, -4490, bx1}
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                if x not in (bx0, bx1) and z not in (bz0, bz1):
                    continue
                is_pil = (x in pil_x and z in (bz0, bz1)) or (x in (bx0, bx1) and z in (bz0, 2451, bz1))
                for y in range(69, 73):
                    if y == 72:
                        mat = "spruce_wood"
                    elif is_pil:
                        mat = "stone_bricks" if y == 69 else "gray_wool"
                    elif y == 69:
                        mat = "magenta_wool" if (x + z) % 3 != 0 else "andesite"
                    else:
                        damp = (y == 70 and det_hash(x, z, y) < 0.25)
                        mat = "cracked_stone_bricks" if damp else "bricks"
                    if mat == "spruce_wood":
                        self.b(x, y, z, "spruce_wood", axis="x" if z in (bz0, bz1) else "z")
                    else:
                        self.b(x, y, z, mat)

        # Interior Brick/Timber Partition Wall at X=-4490 separating Radio Dispatch (East) & Sleeping Quarters (West)
        for z in range(bz0 + 1, bz1):
            for y in range(69, 73):
                if z in (2450, 2451) and y <= 71:
                    self.b(-4490, y, z, "air")  # Wide 2m interior doorway
                elif y == 72:
                    self.b(-4490, y, z, "spruce_wood", axis="z")
                else:
                    self.b(-4490, y, z, "green_wool" if y == 70 else ("white_concrete" if y == 71 else "stone"))

        # Main North Porch Doorway into Radio Dispatch Room (Z=2447, X=-4488..-4487, Y=69..71)
        self.fill(-4488, -4487, 69, 71, bz0, bz0, "air")
        for x in range(-4489, -4485):
            self.b(x, 72, bz0, "black_concrete")

        # Recessed Barred Soviet Patrol Windows (North, South, West, East)
        # North wall windows (flanking porch entrance)
        for wx in (-4496, -4495, -4493, -4492, -4485, -4484):
            self.b(wx, 69, bz0, "stone")
            for wy in (70, 71):
                self.put_pane(wx, wy, bz0, "x", "iron_bars" if (wx in (-4495, -4492, -4484)) else "glass_pane")
        # South wall windows (overlooking South Vehicle Gate!)
        for wx in (-4496, -4495, -4493, -4492, -4488, -4487, -4485, -4484):
            self.b(wx, 69, bz1, "stone")
            for wy in (70, 71):
                if wx == -4488 and wy == 70:
                    self.b(wx, wy, bz1, "air")  # Subtle weathered broken pane
                else:
                    self.put_pane(wx, wy, bz1, "x", "iron_bars" if (wx % 2 == 0) else "glass_pane")
        # West & East gable windows (Z=2449..2450 & Z=2453..2454)
        for gx in (bx0, bx1):
            for wz in (2449, 2450, 2453, 2454):
                self.b(gx, 69, wz, "stone")
                for wy in (70, 71):
                    self.put_pane(gx, wy, wz, "z", "iron_bars" if (wz in (2450, 2454)) else "glass_pane")

        # Built-in Radio Wall Console along East interior wall (X=-4483, Z=2451..2452, Y=70)
        self.b(-4483, 69, 2451, "stone")
        self.b(-4483, 69, 2452, "stone")
        self.b(-4483, 70, 2451, "orange_glazed_terracotta", facing="west")
        self.b(-4483, 70, 2452, "hay_block", axis="y")

        # Interior ceiling raidpack:bunker_cable conduit running along Z=2451 at Y=72 + drop on West wall
        for x in range(bx0 + 1, bx1):
            if x != -4490:
                self.put_cable((x, 72, 2451), axis="x", mount="ceiling")
        for y in (69, 70, 71):
            self.put_cable((bx0 + 1, y, 2451), axis="y", mount="wall_west")

        # 3B. Continuous 0/16 Non-Cubic FramedBlocks Pitched Rusted Sheet-Metal Gable Roof (E-W Ridge at Z=2451..2452)
        # Overhanging 1 block on all 4 sides: X[-4499..-4481], Z[2446..2457]
        barrack_roof_z = {
            2446: (None, 73, (2, 7)),
            2447: (None, 73, (7, 12)),
            2448: (None, 73, (12, 16)),
            2449: (73, 74, (0, 6)),
            2450: (73, 74, (6, 12)),
            2451: (73, 74, (12, 16)),
            2452: (73, 74, (16, 12)),
            2453: (73, 74, (12, 6)),
            2454: (73, 74, (6, 0)),
            2455: (None, 73, (16, 12)),
            2456: (None, 73, (12, 7)),
            2457: (None, 73, (7, 2)),
        }
        # Fill West (X=-4498) & East (X=-4482) triangular dark spruce_wood gable walls cleanly up under the roof!
        for gx in (bx0, bx1):
            for z in range(bz0, bz1 + 1):
                sy, fy, _ = barrack_roof_z[z]
                if sy is not None:
                    self.b(gx, sy, z, "spruce_wood", axis="z")
            # Small dark attic louver vent on each timber gable
            self.b(gx, 73, 2451, "dropper", facing="west" if gx == bx0 else "east", triggered="false")
        # Also fill interior ridge beam at Y=73 along Z=2451..2452 (clear headroom: ceiling is 4m high!)
        for x in range(bx0 - 1, bx1 + 2):
            for z, (sy, fy, (dn, ds)) in barrack_roof_z.items():
                if sy is not None and bx0 <= x <= bx1 and (x in (bx0, -4490, bx1) or z in (2451, 2452)):
                    self.b(x, sy, z, "spruce_wood" if x in (bx0, -4490, bx1) else "cyan_terracotta", **({"axis": "z"} if x in (bx0, -4490, bx1) else {}))
                mat = "cyan_terracotta" if z in (2446, 2451, 2452, 2457) or x in (bx0 - 1, bx1 + 1) else (
                    "brown_wool" if det_hash(x, z, 616) < 0.38 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dn, ds, ds, dn))

        # 3C. Weathered Soviet Red-Brick Chimney rising over the West Stove Flue (X[-4496..-4495], Z[2452..2453], Y=73..77)
        for y in range(73, 78):
            for x in (-4496, -4495):
                for z in (2452, 2453):
                    if y == 77:
                        self.put_collapsible((x, y, z), "stone_bricks", "up", (6, 6, 6, 6))
                    else:
                        self.b(x, y, z, "cracked_stone_bricks" if (y == 75 and x == -4496) else "bricks")

        # 3D. Deep Cantilevered North Porch over Concrete Steps (X[-4496..-4484], Z[2444..2446])
        # Raised porch timber/concrete deck? Keep porch at Y=69 floor? Wait: Barrack floor is Y=69 (on Y=68 slab),
        # so let's make the porch deck flush at Y=68 with a weathered concrete curb edge at Z=2444, OR slightly raised!
        # Wait: keeping porch walk surface at Y=69 (matching Barrack floor Y=69!) with concrete curb edges & open entry at X=-4489..-4486
        # ensures zero awkward step-down into the house AND clean porch railings!
        porch_posts = (-4496, -4492, -4489, -4486, -4484)
        for px in porch_posts:
            self.b(px, 69, 2444, "stone_bricks")  # Concrete post plinth
            self.b(px, 70, 2444, "spruce_wood", axis="y")
            self.b(px, 71, 2444, "spruce_wood", axis="y")
        # Porch safety handrail along Z=2444 (leaving wide 2m center entry X=-4488..-4487 completely open!)
        for x in range(-4495, -4484):
            if x in (-4492, -4489, -4488, -4487, -4486):
                continue
            self.put_rail_bar(x, 69, 2444, e=True, w=True)
        for z in (2445, 2446):
            self.put_rail_bar(-4496, 69, z, n=(z > 2445), s=True)
            self.put_rail_bar(-4484, 69, z, n=(z > 2445), s=True)
        # Porch horizontal eave beam at Y=71 (X[-4496..-4484], Z=2444)
        for x in range(-4496, -4483):
            if x not in porch_posts:
                self.put_collapsible((x, 71, 2444), "spruce_wood", "down", (8, 8, 8, 8))
        # Continuous slanted FramedBlocks rusted sheet-metal porch roof (Z=2443..2446, Y=72, sloping down toward North!)
        porch_slope = {
            2443: (2, 6),
            2444: (6, 10),
            2445: (10, 14),
            2446: (14, 16),
        }
        for x in range(-4497, -4482):
            for z, (dn, ds) in porch_slope.items():
                mat = "cyan_terracotta" if z == 2443 or x in (-4497, -4483) else (
                    "brown_wool" if det_hash(x, z, 633) < 0.35 else "nether_bricks"
                )
                self.put_collapsible((x, 72, z), mat, "up", (dn, ds, ds, dn))

        self.features.append("Fortified Patrol Barrack & Radio House (X[-4498..-4482]): brick-and-timber walls, 0/16 FramedBlocks pitched metal roof, red-brick chimney, deep cantilevered North porch, and divided Radio/Sleeping quarters")

    # =========================================================================
    # PHASE 4: SUNKEN CONCRETE ROOT-CELLAR / SUPPLY DUGOUT & GENERATOR LEAN-TO
    # =========================================================================
    def build_cellar_and_generator(self):
        # 4A. Sunken Concrete Root-Cellar / Supply Dugout (Chamber X[-4515..-4509], Z[2433..2439], Floor Y=66!)
        cx0, cx1 = -4515, -4509
        cz0, cz1 = 2433, 2439

        # Excavate underground room cleanly (Y=66..68, solid floor at Y=65, solid ceiling slab at Y=69)
        self.fill(cx0 - 1, cx1 + 1, 65, 69, cz0 - 1, cz1 + 1, "stone")
        self.fill(cx0, cx1, 66, 68, cz0, cz1, "air")
        # Cellar interior floor (Y=65): weathered damp Soviet concrete
        for x in range(cx0, cx1 + 1):
            for z in range(cz0, cz1 + 1):
                h = det_hash(x, z, 801)
                self.b(x, 65, z, "clay" if h < 0.35 else ("smooth_stone" if h < 0.78 else "stone"))
        # Cellar interior walls (Y=66..68): damp magenta_wool lower course + stone/gray_wool upper + concrete ribs
        for x in range(cx0 - 1, cx1 + 2):
            for z in range(cz0 - 1, cz1 + 2):
                if cx0 <= x <= cx1 and cz0 <= z <= cz1:
                    continue
                for y in range(66, 69):
                    self.b(x, y, z, "magenta_wool" if y == 66 else ("gray_wool" if y == 68 else "stone"))
        # Monolithic FramedBlocks haunched ceiling beams inside cellar (Y=68 along X=-4514 & X=-4511)
        for bx in (-4514, -4511):
            for z in range(cz0, cz1 + 1):
                if z == cz0:
                    d = (8, 16, 16, 8)
                elif z == cz1:
                    d = (16, 8, 8, 16)
                else:
                    d = (8, 8, 8, 8)
                self.put_collapsible((bx, 68, z), "gray_wool", "down", d)
        # Cellar ceiling raidpack:bunker_cable conduit running along Z=2436 at Y=68 (clear of ribs? Put on Z=2436, X=-4515..-4510, skipping ribs or putting cable at Z=2435!)
        for x in (-4515, -4513, -4512, -4510):
            self.put_cable((x, 68, 2436), axis="x", mount="ceiling")

        # 4B. Angled Concrete Bunker Entrance Hood & 3 Walkable Descending Steps (X[-4508..-4505], Z[2435..2437])
        # Carve East entrance doorway into cellar at X=-4508, Z=2435..2437, Y=66..68
        self.fill(-4508, -4505, 66, 70, 2435, 2437, "air")
        # Descending concrete stairs: X=-4506 (Y=68), X=-4507 (Y=67), X=-4508 (Y=66) -> walks right onto Y=66 cellar floor at X=-4509!
        for sx, sy in ((-4506, 68), (-4507, 67), (-4508, 66)):
            for sz in (2435, 2436, 2437):
                self.b(sx, sy, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
                for uy in range(65, sy):
                    self.b(sx, uy, sz, "stone")
        # Concrete floor pad at top of stairs (X=-4505, Z=2435..2437, Y=68)
        for sz in (2435, 2436, 2437):
            self.b(-4505, 68, sz, "smooth_stone")
            self.b(-4505, 67, sz, "stone")

        # Concrete Bunker Hood Lintel & Angled Wing Walls (Z=2434 & Z=2438, X=-4509..-4505)
        for wz in (2434, 2438):
            for x in range(-4509, -4504):
                # Solid concrete retaining wall down to Y=65
                for y in range(65, 69):
                    self.b(x, y, wz, "stone_bricks" if y == 68 else "stone")
            # Angled wing wall tops sloping smoothly down from Y=70 at hood (-4508) to Y=69 at yard (-4505)!
            self.b(-4509, 69, wz, "gray_wool")
            self.b(-4509, 70, wz, "gray_wool")
            self.b(-4508, 69, wz, "gray_wool")
            self.b(-4508, 70, wz, "stone_bricks")
            self.b(-4507, 69, wz, "gray_wool")
            self.put_collapsible((-4507, 70, wz), "stone_bricks", "up", (14, 14, 4, 4))
            self.put_collapsible((-4506, 69, wz), "stone_bricks", "up", (16, 16, 8, 8))
            self.put_collapsible((-4505, 69, wz), "stone_bricks", "up", (8, 8, 2, 2))
        # Concrete hood roof canopy over portal (X=-4509..-4508, Z=2435..2437, Y=70 -> 4m headroom over Y=66 stair!)
        for x in (-4509, -4508):
            for z in (2435, 2436, 2437):
                self.b(x, 70, z, "gray_wool")
        # Chamfered FramedBlocks concrete hood cap at Y=71 along X=-4508, Z=2434..2438
        for z in range(2434, 2439):
            self.put_collapsible((-4508, 71, z), "stone", "up", (8, 8, 2, 2))

        # 4C. Strictly Single-Layer FramedBlocks Grass/Dirt Earth Berm covering the Sunken Cellar!
        # Covers X[-4518..-4508], Z[2430..2442] (skipping the concrete stair/hood at X>=-4509, Z=2434..2438)
        # Continuous half-integer heightfield H(vx, vz) in [69.0..70.5] (where 69.0 = top of Y=68 ground!)
        # -> EXACT 1 grass_block collapsible per column, 0 soil sawtooth, 0 dip below Y=68 ground!
        def berm_h(vx: int, vz: int) -> float:
            # Distance outside core concrete roof X[-4515..-4509] (vertices -4515..-4508), Z[2433..2439] (vertices 2433..2440)
            dx = 0.0
            if vx < -4515:
                dx = -4515 - vx
            elif vx > -4508:
                dx = vx - (-4508)
            dz = 0.0
            if vz < 2433:
                dz = 2433 - vz
            elif vz > 2440:
                dz = vz - 2440
            dist = max(dx, dz)
            # Smooth slope: 70.5 on core roof -> 70.0 -> 69.5 -> 69.0 (flush with top of Y=68 ground!)
            return max(69.0, 70.5 - 0.5 * dist)

        for x in range(-4518, -4507):
            for z in range(2430, 2443):
                # Do not cover the concrete portal hood & stairway opening
                if x >= -4509 and 2434 <= z <= 2438:
                    continue
                hs = (
                    berm_h(x, z),
                    berm_h(x, z + 1),
                    berm_h(x + 1, z + 1),
                    berm_h(x + 1, z),
                )
                h_max = max(hs)
                h_min = min(hs)
                if h_max <= 69.0 + 1e-6:
                    continue
                if h_min == h_max and abs(h_min - round(h_min)) < 1e-6:
                    fy = int(round(h_min)) - 1
                else:
                    fy = int(h_min)
                    if h_max > fy + 1.0 + 1e-6:
                        fy = int(h_max) - 1
                depths = tuple(int(round((hv - fy) * 16)) for hv in hs)
                # Fill solid dirt beneath the single grass surface layer (strictly preserving cellar concrete at Y<=69!)
                for dy in range(69, fy):
                    if not (cx0 - 1 <= x <= cx1 + 1 and cz0 - 1 <= z <= cz1 + 1 and dy <= 69):
                        self.b(x, dy, z, "dirt")
                if depths == (16, 16, 16, 16):
                    self.b(x, fy, z, "grass_block")
                elif max(depths) > 0:
                    self.put_collapsible((x, fy, z), "grass_block", "up", depths)

        # 4D. Adjacent Timber-and-Metal Generator & Fuel Lean-To (X[-4517..-4508], Z[2446..2454], Y=69..73)
        gx0, gx1 = -4517, -4508
        gz0, gz1 = 2446, 2454
        # Back (West X=-4517) & Side (North Z=2446, South Z=2454) walls in dark spruce_wood + corrugated steel; East face OPEN to yard!
        for z in range(gz0, gz1 + 1):
            is_post = (z in (gz0, 2450, gz1))
            for y in range(69, 72):
                if is_post:
                    self.b(gx0, y, z, "spruce_wood", axis="y")
                elif y == 69:
                    self.b(gx0, y, z, "stone_bricks")
                else:
                    self.b(gx0, y, z, "spruce_planks" if z % 2 == 0 else "cyan_terracotta")
        for x in range(gx0 + 1, gx1):
            for sz in (gz0, gz1):
                for y in range(69, 72):
                    if y == 69:
                        self.b(x, y, sz, "stone_bricks")
                    else:
                        self.b(x, y, sz, "spruce_planks" if x % 2 == 0 else "cyan_terracotta")
        # Open East front timber columns (X=-4508, Z=2446, 2450, 2454, Y=69..72) + top header beam
        for z in (gz0, 2450, gz1):
            self.b(gx1, 69, z, "stone_bricks")
            self.b(gx1, 70, z, "spruce_wood", axis="y")
            self.b(gx1, 71, z, "spruce_wood", axis="y")
            self.b(gx1, 72, z, "spruce_wood", axis="y")
        for z in range(gz0 + 1, gz1):
            if z != 2450:
                self.b(gx1, 72, z, "spruce_wood", axis="z")
        # Slanted 0/16 FramedBlocks rusted sheet-metal lean-to roof sloping down toward West (X[-4518..-4507], Z[2445..2455])
        gen_slope = {
            -4518: (None, 72, (2, 5)),
            -4517: (None, 72, (5, 8)),
            -4516: (None, 72, (8, 11)),
            -4515: (None, 72, (11, 14)),
            -4514: (None, 72, (14, 16)),
            -4513: (72, 73, (0, 3)),
            -4512: (72, 73, (3, 6)),
            -4511: (72, 73, (6, 9)),
            -4510: (72, 73, (9, 12)),
            -4509: (72, 73, (12, 14)),
            -4508: (72, 73, (14, 16)),
            -4507: (None, 73, (16, 13)),
        }
        for z in range(gz0 - 1, gz1 + 2):
            for x, (sy, fy, (dw, de)) in gen_slope.items():
                if sy is not None and gz0 <= z <= gz1 and z in (gz0, 2450, gz1):
                    self.b(x, sy, z, "spruce_wood", axis="x")
                mat = "cyan_terracotta" if x in (-4518, -4507) or z in (gz0 - 1, gz1 + 1) else (
                    "brown_wool" if det_hash(x, z, 844) < 0.36 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dw, dw, de, de))

        # 4E. Overhead raidpack:bunker_cable Power Distribution on spruce_wood Utility Poles!
        # Pole 1 beside Generator Lean-To (-4507, Y=69..75, 2445) -> Overhead span East to Patrol Barrack (-4498, 74, 2445)
        # AND North-East to Pole 2 (-4501, Y=69..76, 2432) -> Overhead span East into Watchtower Cable Riser (-4490, 75, 2432)!
        for px, pz, top_y in ((-4507, 2445, 75), (-4501, 2432, 76)):
            self.b(px, 69, pz, "stone_bricks")
            for y in range(70, top_y + 1):
                self.b(px, y, pz, "spruce_wood", axis="y")
            # Steel crossarm insulator bracket near top
            self.put_rail_bar(px - 1, top_y - 1, pz, e=True)
            self.put_rail_bar(px + 1, top_y - 1, pz, w=True)
        # Vertical cable drop from Pole 1 down to Generator switchgear
        for y in (69, 70, 71, 72, 73, 74):
            self.put_cable((-4508, y, 2445), axis="y", mount="wall_east")
        # Overhead cable run #1: Pole 1 -> East to Patrol Barrack West gable (-4506..-4499, Y=74, Z=2445 -> South to Z=2447!)
        for x in range(-4506, -4498):
            self.put_cable((x, 74, 2445), axis="x", mount="ceiling")
        self.put_cable((-4498, 74, 2446), axis="z", mount="ceiling")
        # Overhead cable run #2: Pole 1 (-4507, Z=2444..2432) -> Pole 2 (-4501, Z=2432) -> Watchtower Riser (-4490, Z=2432)!
        for z in range(2433, 2445):
            self.put_cable((-4507, 74, z), axis="z", mount="ceiling")
        for x in range(-4507, -4501):
            self.put_cable((x, 74, 2432), axis="x", mount="ceiling")
        for x in range(-4500, -4490):
            self.put_cable((x, 75, 2432), axis="x", mount="ceiling")

        self.features.append("Earth-bermed Sunken Concrete Root-Cellar (single-layer FramedBlocks berm + 3 walkable steps) & Generator Lean-To feeding Watchtower & Barrack via overhead raidpack:bunker_cable utility poles")

    # =========================================================================
    # PHASE 5: 3D VOLUMETRIC PO-2 PERIMETER FENCE, FORTIFIED GATE, EAST BREACH & SE SHELTER
    # =========================================================================
    def build_perimeter_and_yard_structures(self):
        fx0, fx1 = -4519, -4475
        fz0, fz1 = 2427, 2464

        def place_pier(x: int, z: int):
            for y in (69, 70, 71):
                self.b(x, y, z, "stone_bricks")
            self.put_collapsible((x, 72, z), "stone_bricks", "up", (4, 4, 4, 4))
            self.stats["fence_piers"] += 1

        def place_panel(x: int, z: int, axis: str):
            facing = "north" if axis == "x" else "east"
            self.b(x, 69, z, "zcraft_decorations:sovitwallbot", facing=facing)
            self.b(x, 70, z, "zcraft_decorations:sovitwallbot", facing=facing)
            self.b(x, 71, z, "zcraft_decorations:sovitwalltop", facing=facing)
            self.b(x, 72, z, "zcraft_decorations:sfz_tiesiwang", facing=facing)
            self.put(
                (x, 73, z),
                state("zcraft_decorations:collision_proxy"),
                {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, x),
                    "y": (3, 73),
                    "z": (3, z),
                    "keepPacked": (1, 0),
                    "Facing": (1, FACING_BYTE[facing]),
                    "Origin": (4, blockpos_as_long(x, 72, z)),
                    "BlockName": (8, "sfz_tiesiwang"),
                },
            )
            self.stats["sovitwall_panels"] += 1

        # 5A. North Perimeter Fence (Z=2427, X=-4519..-4475)
        north_piers = {-4519, -4511, -4503, -4495, -4487, -4479, -4475}
        for x in range(fx0, fx1 + 1):
            if x in north_piers:
                place_pier(x, fz0)
            else:
                place_panel(x, fz0, "x")

        # 5B. West Perimeter Fence (X=-4519, Z=2428..2464) with 3m Wicket Footpath Gate at Z=2445..2447!
        west_skip = {2445, 2446, 2447}
        west_piers = {2435, 2444, 2448, 2456, 2464}
        for z in range(fz0 + 1, fz1 + 1):
            if z in west_skip:
                continue
            if z in west_piers:
                place_pier(fx0, z)
            else:
                place_panel(fx0, z, "z")
        # Timber lintel over West Wicket Footpath Gate
        for z in (2445, 2446, 2447):
            self.b(fx0, 72, z, "spruce_wood", axis="z")

        # 5C. South Perimeter Fence (Z=2464, X=-4518..-4475) with Fortified 11m South Vehicle Gate X[-4503..-4493]!
        south_skip = set(range(-4503, -4492))
        south_piers = {-4512, -4504, -4492, -4483, -4475}
        for x in range(fx0 + 1, fx1 + 1):
            if x in south_skip:
                continue
            if x in south_piers:
                place_pier(x, fz1)
            else:
                place_panel(x, fz1, "x")

        # Fortified Main South Vehicle Gate Piers (X=-4504 & X=-4492), Hazard Striping & Overhead Warning Gantry!
        for gx in (-4504, -4492):
            self.b(gx, 69, fz1, "stone_bricks")
            self.b(gx, 70, fz1, "emerald_ore")
            self.b(gx, 71, fz1, "emerald_ore")
            self.b(gx, 72, fz1, "black_concrete")
            self.b(gx, 73, fz1, "black_concrete")
            # Heavy battered concrete buttress flanking each gate pier
            self.put_collapsible((gx, 69, fz1 + 1), "stone_bricks", "south", (8, 15, 15, 8))
            self.put_collapsible((gx, 70, fz1 + 1), "gray_wool", "south", (2, 8, 8, 2))
        # Overhead steel warning truss gantry spanning between solid gate piers X[-4503..-4493] at Y=73..74 (zero air gap at piers!)
        for x in range(-4503, -4492):
            self.put_collapsible((x, 73, fz1), "nether_bricks", "down", (8, 8, 8, 8))
            if x in (-4503, -4493):
                self.b(x, 74, fz1, "emerald_ore")
            elif -4502 <= x <= -4494:
                self.put_rail_bar(x, 74, fz1, e=(x < -4494), w=(x > -4502))
        # Partially swung-open rusted steel gate leaves flanking the wide vehicle entry (leaving central 7m wide clear!)
        for gx, dir_z in ((-4503, -1), (-4493, -1)):
            for dz in (1, 2):
                self.b(gx, 69, fz1 + dz * dir_z, "nether_bricks")
                self.put_rail_bar(gx, 70, fz1 + dz * dir_z, n=(dz == 1), s=(dz == 2))
                self.put_rail_bar(gx, 71, fz1 + dz * dir_z, n=(dz == 1), s=(dz == 2))

        # 5D. East Perimeter Fence (X=-4475, Z=2428..2463) with Dramatic Collapsed Breach at Z=2448..2454 facing Vehicle Cemetery!
        east_breach = set(range(2448, 2455))
        east_piers = {2435, 2443, 2447, 2455, 2464}
        for z in range(fz0 + 1, fz1):
            if z in east_breach:
                continue
            if z in east_piers:
                place_pier(fx1, z)
            else:
                place_panel(fx1, z, "z")
        # Shattered tilted FramedBlocks concrete slab rubble flanking the East Breach (leaving Z=2450..2453 wide walkable!)
        self.b(fx1, 69, 2448, "cobblestone")
        self.put_collapsible((fx1, 70, 2448), "stone_bricks", "up", (14, 4, 2, 12))
        self.put_collapsible((fx1 + 1, 69, 2448), "brown_terracotta", "up", (10, 4, 2, 6))
        self.b(fx1, 69, 2454, "cobblestone")
        self.put_collapsible((fx1, 70, 2454), "stone_bricks", "up", (4, 14, 12, 2))
        self.put_collapsible((fx1 - 1, 69, 2454), "brown_terracotta", "up", (6, 10, 8, 2))

        # 5E. SE Covered Supply & Wood Lean-To Shelter along South-East Fence (X[-4484..-4477], Z[2459..2462], Y=69..72)
        for sx in (-4484, -4480, -4477):
            self.b(sx, 69, 2459, "stone_bricks")
            self.b(sx, 70, 2459, "spruce_wood", axis="y")
            self.b(sx, 71, 2459, "spruce_wood", axis="y")
            self.b(sx, 69, 2462, "stone_bricks")
            self.b(sx, 70, 2462, "spruce_wood", axis="y")
            self.b(sx, 71, 2462, "spruce_wood", axis="y")
        # Slanted FramedBlocks rusted sheet-metal canopy sloping down toward South fence (Z=2459..2462, Y=72)
        se_slope = {
            2459: (14, 10),
            2460: (10, 7),
            2461: (7, 4),
            2462: (4, 1),
        }
        for x in range(-4484, -4476):
            for z, (dn, ds) in se_slope.items():
                mat = "cyan_terracotta" if z in (2459, 2462) else (
                    "brown_wool" if det_hash(x, z, 919) < 0.35 else "nether_bricks"
                )
                self.put_collapsible((x, 72, z), mat, "up", (dn, ds, ds, dn))

        self.features.append("3D volumetric Soviet PO-2 perimeter fence + fortified South Vehicle Gate (warning gantry & chicane) + collapsed East Breach facing Vehicle Cemetery + SE yard supply shelter")

    # =========================================================================
    # PHASE 6: GROUNDED ROLE-LINKED ZCRAFT PROPS (~50 PROPS, 0 SKIPPED)
    # =========================================================================
    def place_props(self):
        props: list[tuple[str, int, int, int, str, str, str]] = [
            # --- 1. PATROL BARRACK: EAST RADIO & DISPATCH ROOM (Y=69) ---
            ("sfz_zhuozi_5", -4485, 69, 2453, "north", "barrack_radio", "Стол дежурного связиста"),
            ("sfz_dengzi", -4485, 69, 2452, "south", "barrack_radio", "Стул дежурного лицом к столу"),
            ("sfz_laoshishouyinji", -4483, 69, 2454, "west", "barrack_radio", "Запасной армейский радиоприёмник у консоли"),
            ("sfz_wenjiangui", -4489, 69, 2455, "north", "barrack_radio", "Архивный шкаф журналов наблюдения"),
            ("sfz_baoxiangui", -4488, 69, 2455, "north", "barrack_radio", "Сейф шифроблокнотов и дозиметров"),
            ("sfz_qiangguizi", -4483, 69, 2449, "west", "barrack_radio", "Оружейный шкаф дежурного караула"),
            ("sfz_csdanyaoxiang", -4485, 69, 2448, "south", "barrack_radio", "Ящик с патронами у оружейного шкафа"),
            ("sfz_sanluodebaozhi", -4487, 69, 2451, "east", "barrack_radio", "Рассыпанные сводки радиационного контроля"),

            # --- 2. PATROL BARRACK: WEST SLEEPING QUARTERS & WOOD STOVE (Y=69) ---
            ("sfz_tiejiachuang", -4497, 69, 2449, "south", "barrack_bunks", "Караульная койка у северной стены"),
            ("sfz_tiejiachuang_2", -4492, 69, 2454, "north", "barrack_bunks", "Вторая койка смены у южной стены"),
            ("sfz_zaotai", -4496, 69, 2453, "east", "barrack_bunks", "Чугунная печь под кирпичным дымоходом"),
            ("tie_gui_2", -4491, 69, 2448, "south", "barrack_bunks", "Личный металлический шкафчик патруля"),
            ("sfz_dengshanbao", -4495, 69, 2448, "south", "barrack_bunks", "Походный рюкзак у северной койки"),
            ("sfz_lvsebeibao", -4494, 69, 2455, "north", "barrack_bunks", "Зелёный вещмешок у южной койки"),
            ("sfz_dishangguantou_1", -4494, 69, 2452, "east", "barrack_bunks", "Пустые консервные банки возле печи"),
            ("sfz_laji_5", -4495, 69, 2451, "north", "barrack_bunks", "Бытовая упаковка и сор в казарме"),

            # --- 3. BARRACK NORTH PORCH (Y=69) ---
            ("sfz_mutouxiangzi", -4495, 69, 2446, "north", "barrack_porch", "Деревянный ящик хоззапасов на веранде"),
            ("sfz_lajitong", -4485, 69, 2445, "west", "barrack_porch", "Мусорный бак у края крыльца"),

            # --- 4. WATCHTOWER BUNKER BASE DOSIMETRY ROOM (Y=69) & TOP WATCH CABIN (Y=81) ---
            ("dian_xiang_5", -4482, 69, 2431, "west", "tower_bunker", "Силовой электрощит вышки у кабельного ввода"),
            ("sfz_fushetong", -4483, 69, 2436, "north", "tower_bunker", "Контейнер проб радиационного контроля"),
            ("sfz_cangkuxiangzi", -4485, 69, 2437, "north", "tower_bunker", "Ящик измерительной аппаратуры в бункере"),
            ("sfz_huojia", -4487, 69, 2431, "south", "tower_bunker", "Стеллаж дозиметрического снаряжения"),
            ("sfz_laji_3", -4485, 69, 2433, "east", "tower_bunker", "Обрывки упаковки в основании вышки"),
            # Top 360° Watch Cabin (Y=81, on Y=80 dark_oak_planks!)
            ("sfz_zhuozi_5", -4484, 81, 2435, "east", "tower_cabin", "Рабочий стол наблюдателя на вышке"),
            ("sfz_dengzi", -4485, 81, 2435, "east", "tower_cabin", "Стул наблюдателя лицом к Свалке техники"),
            ("sfz_shouyinji", -4487, 81, 2436, "north", "tower_cabin", "Полевая рация на посту вышки"),
            ("sfz_wuqimuxiang", -4487, 81, 2434, "east", "tower_cabin", "Оружейный ящик боезапаса наблюдателя"),
            ("sfz_laji", -4484, 81, 2437, "north", "tower_cabin", "Упаковка пайка дежурного на вышке"),

            # --- 5. SUNKEN CONCRETE ROOT-CELLAR / SUPPLY DUGOUT (Y=66, on Y=65 floor!) ---
            ("huo_jia_3", -4513, 66, 2433, "south", "cellar", "Складской стеллаж провизии в погребе"),
            ("tie_jia_1", -4513, 66, 2439, "north", "cellar", "Металлический стеллаж резервного запаса"),
            ("wu_zi_xiang_1", -4515, 66, 2436, "east", "cellar", "Крупный ящик снабжения в торце погреба"),
            ("sfz_yiliaoxiangzi", -4510, 66, 2433, "south", "cellar", "Аптечный чемодан неприкосновенного запаса"),
            ("sfz_zhuangmanshuilanzi", -4510, 66, 2439, "north", "cellar", "Ёмкость с запасом питьевой воды в погребе"),
            ("sfz_dishangsanluodemuban", -4510, 66, 2437, "west", "cellar", "Сломанные рейки ящика у спуска в погреб"),

            # --- 6. GENERATOR & FUEL LEAN-TO (Y=69) ---
            ("sfz_fadianji", -4514, 69, 2449, "east", "generator", "Дизель-генератор питания вышки и караулки"),
            ("dian_xiang_3", -4515, 69, 2447, "south", "generator", "Распределительный щит под навесом генератора"),
            ("you_tong_1", -4515, 69, 2452, "east", "generator", "Бочки с дизельным топливом у задней стены"),
            ("sfz_dishangdeqiyoutong", -4512, 69, 2452, "north", "generator", "Красная канистра ГСМ у генератора"),
            ("sfz_dianping", -4512, 69, 2448, "east", "generator", "Аккумуляторная батарея запуска генератора"),
            ("sfz_gongjuxiang", -4510, 69, 2453, "north", "generator", "Ящик инструментов механика"),
            ("sfz_laji_3", -4511, 69, 2450, "east", "generator", "Ветошь и следы техобслуживания генератора"),

            # --- 7. COURTYARD CAMP, SE SHELTER, SOUTH GATE & EAST BREACH (Y=69) ---
            # Central Burn-Barrel Camp Hearth
            ("firebarrol_2", -4502, 69, 2442, "south", "camp_yard", "Костровая бочка обогрева во дворе поста"),
            ("mu_deng_zi", -4502, 69, 2440, "south", "camp_yard", "Северная деревянная скамья у бочки"),
            ("mu_deng_zi", -4502, 69, 2444, "north", "camp_yard", "Южная деревянная скамья у бочки"),
            ("sfz_sanluodeshiwu", -4500, 69, 2443, "west", "camp_yard", "Остатки походного ужина у костра"),
            # SE Covered Supply Shelter & SW Outhouse
            ("sfz_diancangbandui", -4482, 69, 2461, "north", "se_shelter", "Поддоны хоззапасов под юго-восточным навесом"),
            ("sfz_daxingwuqixiang", -4479, 69, 2461, "north", "se_shelter", "Тяжёлый армейский ящик под навесом"),
            ("wc_1", -4517, 69, 2462, "east", "yard_utility", "Уличная туалетная кабина в юго-западном углу двора"),
            # Fortified South Vehicle Gate & Approach
            ("conwallblocker_2", -4501, 69, 2467, "south", "south_gate", "Бетонный блок-шикана на южном подъезде"),
            ("lu_zhang_2", -4495, 69, 2462, "south", "south_gate", "Дорожное заграждение за створкой ворот"),
            ("sfz_sha_qiang", -4506, 69, 2466, "south", "south_gate", "Огневая позиция из мешков с песком у ворот"),
            ("sfz_csganranbiaozhi", -4491, 69, 2466, "south", "south_gate", "Знак радиационной опасности у въезда на пост"),
            # East Collapsed Breach facing Vehicle Cemetery
            ("lu_zhang_3", -4473, 69, 2450, "east", "east_breach", "Заграждение на внешнем фланге восточного пролома"),
            ("sfz_xiao_sha_qiang", -4477, 69, 2449, "east", "east_breach", "Укрытие из мешков с песком у восточного пролома"),
            ("sfz_dishangsanluodezhuantou", -4475, 69, 2449, "east", "east_breach", "Осыпавшиеся обломки бетона в восточном проломе"),
        ]
        for pid, px, py, pz, fac, zone, role in props:
            self.place_zcraft(pid, px, py, pz, fac, zone=zone, role=role)

    # =========================================================================
    # BUILT-IN STATIC WALKABILITY & INTEGRITY CHECK
    # =========================================================================
    def validate_walkability(self):
        PASSABLE = AIR | PLANTS

        def can_stand(q: tuple[int, int, int]) -> bool:
            x, y, z = q
            if not (EDIT_X0 <= x <= EDIT_X1 and 65 <= y <= 84 and EDIT_Z0 <= z <= EDIT_Z1):
                return False
            n0 = self.cur_name((x, y, z))
            n1 = self.cur_name((x, y + 1, z))
            below = self.cur_name((x, y - 1, z))
            if n0.endswith("_stairs"):
                return n1 in PASSABLE and self.cur_name((x, y + 2, z)) in PASSABLE
            if n0 not in PASSABLE or n1 not in PASSABLE:
                return False
            return below not in AIR | PLANTS

        start = (-4498, 69, 2470)  # South gravel approach road outside main gate
        assert can_stand(start), f"Start node blocked: {start}"
        seen = {start}
        todo = deque([start])
        while todo:
            x, y, z = todo.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                for dy in (0, 1, -1):
                    nxt = (x + dx, y + dy, z + dz)
                    if nxt in seen or not can_stand(nxt):
                        continue
                    if dy == 1 and self.cur_name((x, y + 2, z)) not in PASSABLE:
                        continue
                    seen.add(nxt)
                    todo.append(nxt)

        targets = {
            "south_gate_entry": (-4498, 69, 2464),
            "courtyard_camp": (-4500, 69, 2442),
            "barrack_porch": (-4488, 69, 2445),
            "barrack_radio_room": (-4487, 69, 2450),
            "barrack_bunk_room": (-4493, 69, 2451),
            "generator_leanto": (-4510, 69, 2449),
            "sunken_cellar_floor": (-4511, 66, 2436),
            "tower_bunker_room": (-4485, 69, 2434),
            "tower_bunker_roof_deck": (-4485, 74, 2435),
            "tower_mid_landing": (-4485, 78, 2434),
            "tower_mid_catwalk": (-4485, 78, 2430),
            "tower_watch_cabin_360": (-4486, 81, 2435),
            "tower_top_catwalk": (-4485, 81, 2439),
            "east_breach_exit": (-4471, 69, 2452),
            "west_wicket_exit": (-4522, 69, 2446),
        }
        missing = {k: v for k, v in targets.items() if v not in seen}
        assert not missing, f"Unreachable West Watch Post targets: {missing}"
        self.stats["walkable_stand_cells"] = len(seen)

    def build(self):
        self.clear_old_structures()
        self.build_ground_and_paving()
        self.build_watchtower()
        self.build_patrol_barrack()
        self.build_cellar_and_generator()
        self.build_perimeter_and_yard_structures()
        self.place_props()
        self.validate_walkability()

        # Filter strictly unchanged cells
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = WestWatchPostPlan(view).build()
            assert len(plan.skipped_props) == 0, f"Props skipped: {plan.skipped_props}"

            journal = [
                {
                    "pos": list(p),
                    "before": view.block(p),
                    "after": b,
                    "before_entity": view.entities.get(p),
                    "after_entity": plan.bes.get(p),
                }
                for p, b in sorted(plan.edits.items())
            ]
            geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = view.block(p)
                if p in view.entities:
                    plan.bes[p] = view.entities[p]

            for cx, cz in halo:
                view.root(cx * 16, cz * 16)
                reg_path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[reg_path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

            summary = {
                "world": str(WORLD),
                "location": "Западный наблюдательный пост / Кордон лесничества (X[-4526..-4468], Z[2420..2472])",
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "block_entities": len(plan.bes),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "stats": dict(plan.stats),
                "props_placed": len(plan.prop_log),
                "props_skipped": len(plan.skipped_props),
                "skipped_details": plan.skipped_props,
                "features": plan.features,
                "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            }

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-west-post-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage, compact_palette=True)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                summary["regions"] = sorted(Path(r).name for r in paths)
                if not apply:
                    print("DRY_RUN_VERIFIED")
                    print(json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary

                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("svalka-west-post-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw in originals.items():
                    assert p.read_bytes() == raw
                    (backup / p.name).write_bytes(raw)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                (backup / "props-log.json").write_text(
                    json.dumps(plan.prop_log, indent=2, ensure_ascii=False), encoding="utf-8"
                )
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced = []
                try:
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".wp-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as stream:
                                stream.write((stage / p.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                            os.replace(tmp_name, p)
                            replaced.append(p)
                        finally:
                            if Path(tmp_name).exists():
                                Path(tmp_name).unlink()

                    actual = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                        assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                    for raw in paths:
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if view.originals[key][0] == raw:
                                verify_changed(
                                    view.roots[key],
                                    read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                    key,
                                    allowed,
                                    plan.edits,
                                    plan.bes,
                                )
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, template_unchanged=True)
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup / p.name, p)
                    raise
                print("APPLIED_AND_VERIFIED")
                print(json.dumps(summary, ensure_ascii=False, indent=2))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true")
    run(apply=ap.parse_args().apply)
