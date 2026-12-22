"""Complete architectural rebuild of Северная контора, автопарк и бытовка у северного выхода
(North Office «Северное АТП», Bus Park & North Exfil Dispatch Booth) on Svalka
in saves/projecty-world.

Replaces the old flat 1-story office box, flimsy wooden shed canopy, partial fence,
and plain exfil trailer with an iconic Soviet Industrial Bus-Depot Complex:

  BOX A — «Северное АТП / Контора и автопарк» (strictly inside X[-4470..-4305], Z[1908..2000],
          actual edits X[-4469..-4417], Z[1942..1999] — 100% north of Gornilo Z>=2001,
          100% west of svalka_poi_camp (-4391, 1979) and eastern vehicle clusters):
    1. Monumental 2-Story Brutalist Concrete-and-Brick Administration Building
       (X[-4468..-4452], Z[1976..1996], Y=73..95):
       - Agroprom-NII caliber late-Soviet modernist silhouette: protruding precast
         concrete vertical fins rising from battered FramedBlocks corner buttresses
         into an overhanging beveled concrete roof cornice, over aged red brick and
         deep recessed horizontal ribbon windows on both 1F and 2F.
       - Dramatic cantilevered brutalist entrance portico (X[-4451..-4448], Z[1979..1986])
         on two battered concrete columns with beveled FramedBlocks rain canopy, wide
         concrete entry steps, and a walkable 2F concrete overlook balcony with steel railings.
       - Asymmetric rooftop mechanical/stairhead penthouse with sloped FramedBlocks
         rusted sheet-metal roof + tall riveted steel communications mast (to Y=95).
       - Spacious 100% walkable interiors: 1F Lobby & Dispatch, 1F Drivers' Locker &
         Briefing Room, 2-wide concrete L-stairwell to 2F Archive & Route Accounting,
         2F Director's Office («Кабинет начальника АТП»), monolithic FramedBlocks
         haunched ceiling girders, and continuous raidpack:bunker_cable power trays.
    2. Arched Concrete-and-Steel Bus Inspection Canopy & Service Bay
       (X[-4455..-4430], Z[1943..1956], Y=71..81):
       - Seamless 0/16 barrel-vaulted FramedBlocks rusted corrugated steel roof on
         chamfered concrete portal piers with battered plinths and NW windbreak wall.
       - Walk-in recessed concrete bus inspection pit («Смотровая яма», Y=71..72) with
         hazard-striped curbing, iron drainage grating, and East entry stairs.
       - Overhead raidpack:bunker_cable tray dropping to electrical switchgear, plus
         grounded mechanic workbench, parts racks, generator, oil drums, and tire stacks.
    3. 3D Volumetric Soviet PO-2 Perimeter Fence & Open Bus-Yard Gate (Z<=1998):
       - sovitwallbot + sovitwalltop + sfz_tiesiwang barbed wire + beveled stone_bricks
         piers cleanly framing West/North/South flanks, wide open SE vehicle gate with
         hazard gate piers and concrete roadblock chicanes, and weathered concrete apron.
       - Strictly preserves all 4 upgraded FramedBlocks Soviet buses, the upgraded Long
         Soviet Truck (with plates), the Compact Car Wreck, and all surrounding trees.

  BOX B — «Бытовка / Диспетчерский пост у северного выхода» (X[-4112..-4088], Z[1916..1932]):
    4. Upgraded Soviet Railway/Highway Dispatch Kiosk (X[-4107..-4097], Z[1921..1927], Y=73..81):
       - Weathered red-brick and dark-concrete kiosk with battered FramedBlocks pilasters,
         panoramic dispatch windows overlooking the northern road, wide 2m South entry,
         cantilevered sloped FramedBlocks rusted metal awning roof on steel struts,
         stovepipe chimney + radio antenna, exterior electrical cabinet with continuous
         raidpack:bunker_cable feed, concrete porch step, and cozy lived-in interior.

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock,
staged MCA verification, refreshed chunk timestamps, Heightmaps reset / isLightOn=0,
SHA-256 backup + block journal + read-back verification + protected template check.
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

# Strict spatial boundaries for all real block edits
BOX_A = (-4470, -4305, 69, 96, 1908, 2000)  # North Office & Bus Park (strictly Z <= 2000!)
BOX_B = (-4112, -4088, 69, 86, 1916, 1932)  # North Exfil Dispatch Booth

# Preserved upgraded FramedBlocks Soviet vehicles in Box A (NEVER overwrite!)
PRESERVED_VEHICLES = [
    (-4450, -4447, 73, 76, 1962, 1975),  # Bus 1 (west)
    (-4443, -4440, 73, 76, 1962, 1975),  # Bus 2 (center)
    (-4436, -4433, 73, 76, 1962, 1975),  # Bus 3 (east)
    (-4424, -4421, 73, 76, 1980, 1993),  # Bus 4 (far east lane)
    (-4446, -4433, 73, 77, 1987, 1990),  # Long Soviet Truck (with plates)
    (-4440, -4437, 73, 76, 1939, 1942),  # Compact Car Wreck (north of canopy)
]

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
    "minecraft:obsidian",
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
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "zcraft_decorations:sfz_cslupai_2",
    "zcraft_decorations:sfz_cslupai_3",
}
FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def in_box(pos: tuple[int, int, int], box: tuple[int, int, int, int, int, int]) -> bool:
    x, y, z = pos
    return box[0] <= x <= box[1] and box[2] <= y <= box[3] and box[4] <= z <= box[5]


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


class NorthOfficePlan:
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

    def in_allowed_bounds(self, pos: tuple[int, int, int]) -> bool:
        x, y, z = pos
        # Hard Gornilo arch-anomaly exclusion guard!
        if x <= -4394 and z >= 2001:
            return False
        return in_box(pos, BOX_A) or in_box(pos, BOX_B)

    def is_preserved(self, pos: tuple[int, int, int]) -> bool:
        for vbox in PRESERVED_VEHICLES:
            if in_box(pos, vbox):
                return True
        x, y, z = pos
        on = self.orig_name(pos)
        # Preserve natural trees outside the building/canopy demolition footprint
        if ("_leaves" in on or "birch_wood" in on or "oak_log" in on or "birch_log" in on) and (
            z <= 1941 or x >= -4420
        ):
            return True
        # Preserve existing north road curb/guardrails in Box B (Z<=1919) and east sidewalk curb (X>=-4093)
        if in_box(pos, BOX_B) and (z <= 1919 or x >= -4093):
            return True
        return False

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        x, y, z = pos
        assert not (x <= -4394 and z >= 2001), f"GORNILO EXCLUSION VIOLATION at {pos}"
        assert self.in_allowed_bounds(pos), f"Out of strict Box A / Box B bounds: {pos}"
        assert not self.is_preserved(pos), f"Refusing to overwrite preserved vehicle/tree/curb at {pos}"
        n = get(blk, "Name")
        assert n not in BANNED_BLOCKS, f"Banned block {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign banned: {n} at {pos}"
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
            if not self.in_allowed_bounds(q):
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
    # PHASE 0: CLEAN DEMOLITION OF OLD BOXES, FLIMSY SHED & ORPHAN PROXIES
    # =========================================================================
    def clear_old_structures(self):
        clear_zones = [
            # Box A: Old flat North Office & surrounding yard clutter (skips all preserved vehicles!)
            (-4469, -4451, 73, 95, 1974, 1999),
            # Box A: Old flimsy wooden ruined canopy & scattered ruin stubs north of buses
            (-4460, -4429, 73, 82, 1943, 1961),
            # Box A: Old partial West/South sovitwall fence & yard debris (strictly skips buses & truck!)
            (-4460, -4418, 73, 80, 1956, 1999),
            # Box B: Old plain North Exfil Cabin & stray red_terracotta/emerald blocks (skips road curbs!)
            (-4109, -4094, 73, 80, 1920, 1931),
        ]
        for x0, x1, y0, y1, z0, z1 in clear_zones:
            for x in range(x0, x1 + 1):
                for z in range(z0, z1 + 1):
                    for y in range(y0, y1 + 1):
                        p = (x, y, z)
                        if self.is_preserved(p):
                            continue
                        n = self.orig_name(p)
                        if n in AIR:
                            continue
                        if n in SOIL:
                            continue
                        if n == FRAME:
                            be = self.view.entities.get(p)
                            camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                            if camo in SOIL:
                                continue
                        self.b(x, y, z, "air")
                        self.stats["cleared_old_blocks"] += 1

        # Sweep any orphaned collision_proxy entities whose Origin was cleared
        for q, be in list(self.view.entities.items()):
            if not self.in_allowed_bounds(q):
                continue
            if self.is_preserved(q) or q in self.edits:
                continue
            if get(be, "id") == "zcraft_decorations:collision_proxy":
                orig = unpack_origin_long(get(be, "Origin"))
                if orig in self.edits and self.cur_name(orig) in AIR:
                    self.b(*q, "air")
                    self.stats["cleared_orphan_proxies"] += 1

    # =========================================================================
    # PHASE 1: SOLID SUB-SLAB & WEATHERED CONCRETE BUS-PARK APRON (BOX A)
    # =========================================================================
    def build_box_a_ground_and_paving(self):
        def ensure_subgrade(x: int, z: int):
            for y in (70, 71):
                if self.cur_name((x, y, z)) in AIR | PLANTS:
                    self.b(x, y, z, "stone")

        # Full compound concrete pad & courtyard X[-4469..-4418], Z[1942..1999] (strictly Z <= 1999!)
        for x in range(-4469, -4417):
            for z in range(1942, 2000):
                ensure_subgrade(x, z)
                h = det_hash(x, z, 111)
                in_admin = (-4468 <= x <= -4452 and 1976 <= z <= 1996)
                in_portico = (-4451 <= x <= -4448 and 1979 <= z <= 1986)
                in_canopy = (-4455 <= x <= -4430 and 1943 <= z <= 1956)
                in_pit = (-4444 <= x <= -4434 and 1948 <= z <= 1951)
                under_veh = any(
                    vx0 <= x <= vx1 and vz0 <= z <= vz1
                    for vx0, vx1, _, _, vz0, vz1 in PRESERVED_VEHICLES
                )
                outer_shoulder = (
                    x <= -4469
                    or x >= -4418
                    or z <= 1942
                    or z >= 1999
                    or (x < -4460 and z < 1975)
                    or (x <= -4461 and z >= 1997)
                )

                if in_pit:
                    # Handled in build_bus_inspection_canopy (recessed Y=70..72 pit!)
                    continue
                elif in_admin:
                    # 1F Admin interior floors: Soviet tiled lobby (N/E), worn concrete briefing room (S), smooth stairwell (NW)
                    if z <= 1987 and x >= -4458:
                        # Entry lobby & dispatch: faded Soviet square floor tiles + worn stone walkway
                        mat = "smooth_stone" if (1981 <= z <= 1984 and h < 0.55) else (
                            "pink_glazed_terracotta" if h < 0.72 else "stone"
                        )
                    elif z >= 1989:
                        # Drivers' locker & briefing room: clean worn grey concrete
                        mat = "smooth_stone" if h < 0.78 else "stone"
                    else:
                        mat = "smooth_stone" if h < 0.80 else "andesite"
                elif in_portico:
                    mat = "stone_bricks" if (x == -4448 or z in (1979, 1986)) else "smooth_stone"
                elif in_canopy:
                    # Oil-stained Soviet service bay floor around inspection pit
                    near_pit = (-4446 <= x <= -4432 and 1946 <= z <= 1953)
                    if near_pit and h < 0.48:
                        mat = "clay" if h < 0.34 else "netherrack"
                    else:
                        mat = "smooth_stone" if h < 0.65 else "andesite"
                elif under_veh:
                    # Oil-stained dark concrete under the 4 buses & long truck
                    mat = "clay" if h < 0.52 else ("andesite" if h < 0.84 else "netherrack")
                elif outer_shoulder:
                    # Leave outer perimeter edges as natural grass (except open SE vehicle gate approach!)
                    if x < -4461 and z < 1974:
                        continue
                    if z >= 1999 and -4430 <= x <= -4419:
                        mat = "gravel" if h < 0.62 else "coarse_dirt"
                    else:
                        mat = "grass_block" if h < 0.85 else "coarse_dirt"
                else:
                    # Cracked weathered Soviet concrete bus-park apron (with crisp slab expansion joints)
                    joint = (
                        (z in (1959, 1978, 1994) and -4459 <= x <= -4420)
                        or (x in (-4451, -4438, -4427) and 1957 <= z <= 1997)
                    )
                    if joint:
                        mat = "cobblestone" if h < 0.65 else "gravel"
                    elif h < 0.58:
                        mat = "andesite"
                    elif h < 0.86:
                        mat = "stone"
                    else:
                        mat = "cobblestone"

                self.b(x, 72, z, mat)
                if not self.is_preserved((x, 73, z)) and self.cur_name((x, 73, z)) in PLANTS:
                    self.b(x, 73, z, "air")

        self.features.append("Weathered concrete bus-park apron with slab joints, oil-stained bus bays, and soft gravel perimeter blending")

    # =========================================================================
    # PHASE 2: MONUMENTAL 2-STORY BRUTALIST ADMINISTRATION BUILDING
    #          (X[-4468..-4452], Z[1976..1996], Y=73..95)
    # =========================================================================
    def build_admin_building(self):
        x0, x1 = -4468, -4452
        z0, z1 = 1976, 1996
        fin_z = {1976, 1981, 1986, 1991, 1996}
        fin_x = {-4468, -4463, -4458, -4452}

        # 2A. Exterior Perimeter Walls: Precast Vertical Concrete Fins + Aged Red Brick + Spandrel Bands (Y=73..84)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x not in (x0, x1) and z not in (z0, z1):
                    continue
                is_corner = (x in (x0, x1) and z in (z0, z1))
                is_fin = (
                    (x in (x0, x1) and z in fin_z)
                    or (z in (z0, z1) and x in fin_x)
                )
                for y in range(73, 85):
                    if y in (78, 84):
                        # Bold precast horizontal floor & roof spandrel stringcourses
                        mat = "quartz_block" if (is_fin or is_corner) else "stone"
                    elif is_fin or is_corner:
                        mat = "stone_bricks" if y == 73 else "gray_wool"
                    elif y == 73:
                        # Damp dark concrete foundation dado
                        mat = "magenta_wool" if (x + z) % 3 != 0 else "andesite"
                    elif y in (74, 77, 79, 80, 83):
                        # Aged Soviet red brick wall panels with damp lower weathering
                        damp = (y in (74, 79) and det_hash(x, z, y) < 0.25)
                        mat = "cracked_stone_bricks" if damp else "bricks"
                    else:
                        # Window belt fallback (carved into ribbon windows below)
                        mat = "bricks"
                    self.b(x, y, z, mat)

        # 2B. Protruding Precast Concrete Vertical Fins & Battered Corner Buttresses (matching concept art!)
        # Protruding 1 block outward on all 4 facades along fin axes (Y=73..84)
        protruding_fins: list[tuple[int, int, str]] = []
        for z in fin_z:
            protruding_fins.append((x0 - 1, z, "west"))
            if z not in (1981, 1986):  # Portico cleanly occupies East Z=1979..1986
                protruding_fins.append((x1 + 1, z, "east"))
        for x in fin_x:
            protruding_fins.append((x, z0 - 1, "north"))
            protruding_fins.append((x, z1 + 1, "south"))

        for fx, fz, face in protruding_fins:
            is_main_corner = (
                (fx in (x0 - 1, x1 + 1) and fz in (z0, z1))
                or (fz in (z0 - 1, z1 + 1) and fx in (x0, x1))
            )
            for y in range(73, 84):
                if y == 73:
                    # Heavy battered plinth base on every vertical fin!
                    self.put_collapsible((fx, y, fz), "stone_bricks", face, (11, 16, 16, 11))
                elif y == 74 and is_main_corner:
                    self.put_collapsible((fx, y, fz), "gray_wool", face, (8, 13, 13, 8))
                else:
                    # Crisp rhythmic vertical precast fin rib (depth 7/16)
                    self.put_collapsible((fx, y, fz), "gray_wool", face, (7, 7, 7, 7))

        # Extra diagonal corner batter plinths at the 4 corners (Y=73..75) for monumental Soviet stability!
        for cx, cz, face in (
            (x0 - 1, z0 - 1, "west"),
            (x1 + 1, z0 - 1, "east"),
            (x0 - 1, z1 + 1, "west"),
            (x1 + 1, z1 + 1, "east"),
        ):
            self.put_collapsible((cx, 73, cz), "stone_bricks", "up", (14, 14, 14, 14))
            self.put_collapsible((cx, 74, cz), "gray_wool", "up", (8, 8, 8, 8))

        # 2C. Deep Recessed Horizontal Ribbon Windows (1F Y=75..76, 2F Y=81..82) with Sloped Sills & Broken Panes
        def carve_ribbon_z(wx: int, z_start: int, z_end: int, y_bot: int, y_top: int, break_z: int | None = None):
            for z in range(z_start, z_end + 1):
                self.b(wx, y_bot - 1, z, "chiseled_quartz_block")  # Crisp precast concrete sill course
                for y in range(y_bot, y_top + 1):
                    if break_z is not None and z == break_z and y == y_bot:
                        self.b(wx, y, z, "air")  # Weathered broken pane
                    else:
                        is_mullion = ((z - z_start) == 2)
                        self.put_pane(wx, y, z, "z", "iron_bars" if is_mullion else "glass_pane")

        def carve_ribbon_x(wz: int, x_start: int, x_end: int, y_bot: int, y_top: int, break_x: int | None = None):
            for x in range(x_start, x_end + 1):
                self.b(x, y_bot - 1, wz, "chiseled_quartz_block")
                for y in range(y_bot, y_top + 1):
                    if break_x is not None and x == break_x and y == y_bot:
                        self.b(x, y, wz, "air")
                    else:
                        is_mullion = ((x - x_start) == 2)
                        self.put_pane(x, y, wz, "x", "iron_bars" if is_mullion else "glass_pane")

        # West facade ribbon windows (all 4 bays on 1F & 2F; leave NW stairwell mid-bay intact on 1F)
        for zb0, zb1, brk in ((1977, 1980, None), (1982, 1985, 1984), (1987, 1990, None), (1992, 1995, 1993)):
            if zb0 >= 1987:
                carve_ribbon_z(x0, zb0, zb1, 75, 76, break_z=brk)
            carve_ribbon_z(x0, zb0, zb1, 81, 82, break_z=brk)
        # Tall vertical stairwell light window on West wall (Z=1978..1979, Y=76..82)
        for z in (1978, 1979):
            for y in range(76, 83):
                if y == 78:
                    self.b(x0, y, z, "black_concrete")
                else:
                    self.put_pane(x0, y, z, "z", "glass_pane")

        # East facade ribbon windows (facing Bus Park — South & North bays on 1F, all 4 bays on 2F except balcony door!)
        carve_ribbon_z(x1, 1977, 1979, 75, 76, break_z=None)
        carve_ribbon_z(x1, 1987, 1990, 75, 76, break_z=1989)
        carve_ribbon_z(x1, 1992, 1995, 75, 76, break_z=None)
        carve_ribbon_z(x1, 1977, 1980, 81, 82, break_z=1978)
        carve_ribbon_z(x1, 1987, 1990, 81, 82, break_z=None)
        carve_ribbon_z(x1, 1992, 1995, 81, 82, break_z=1994)

        # North facade ribbon windows (3 bays; East-Center bay holds North 1F service door!)
        carve_ribbon_x(z0, -4467, -4464, 81, 82, break_x=None)
        carve_ribbon_x(z0, -4462, -4459, 81, 82, break_x=-4460)
        carve_ribbon_x(z0, -4457, -4453, 75, 76, break_x=None)
        carve_ribbon_x(z0, -4457, -4453, 81, 82, break_x=-4455)

        # South facade ribbon windows (3 bays on 1F & 2F — facing south approach!)
        for xb0, xb1, brk in ((-4467, -4464, -4465), (-4462, -4459, None), (-4457, -4453, -4454)):
            carve_ribbon_x(z1, xb0, xb1, 75, 76, break_x=brk)
            carve_ribbon_x(z1, xb0, xb1, 81, 82, break_x=brk)

        # 2D. Grand East Main Entrance Portal (X=-4452, Z=1981..1984) + North Service Door (Z=1976, X=-4461..-4460)
        self.fill(x1, x1, 73, 76, 1981, 1984, "air")
        for z in range(1980, 1986):
            self.b(x1, 77, z, "black_concrete")  # Heavy steel entrance lintel
        # Chamfered FramedBlocks concrete portal haunches at Y=76
        self.put_collapsible((x1, 76, 1981), "gray_wool", "down", (6, 16, 16, 6))
        self.put_collapsible((x1, 76, 1984), "gray_wool", "down", (16, 6, 6, 16))
        # Subtle Soviet hazard/concrete jambs framing main entry
        self.b(x1, 73, 1980, "stone_bricks")
        self.b(x1, 73, 1985, "stone_bricks")

        # North Service Door opening toward Bus Inspection Canopy & Bus Park (Z=1976, X=-4461..-4460, Y=73..75)
        self.fill(-4461, -4460, 73, 75, z0, z0, "air")
        for x in range(-4462, -4458):
            self.b(x, 76, z0, "black_concrete")

        # 2E. Dramatic Cantilevered Brutalist Entrance Portico & Walkable 2F Overlook Balcony (X[-4451..-4448], Z[1979..1986])
        # Two battered brutalist concrete support columns at X=-4449, Z=1980 & Z=1985 (Y=73..77)
        for cz in (1980, 1985):
            for y in range(73, 78):
                self.b(-4449, y, cz, "stone_bricks" if y == 73 else "gray_wool")
            # Outward battered concrete buttress nose on East side (X=-4448, Y=73..76)
            self.put_collapsible((-4448, 73, cz), "stone_bricks", "east", (10, 15, 15, 10))
            self.put_collapsible((-4448, 74, cz), "gray_wool", "east", (5, 10, 10, 5))
            self.put_collapsible((-4448, 75, cz), "gray_wool", "east", (1, 5, 5, 1))
            # Tapered capital corbel flaring up into cantilevered slab at Y=77
            self.put_collapsible((-4448, 77, cz), "quartz_block", "down", (16, 16, 6, 6))
            self.put_collapsible((-4450, 77, cz), "gray_wool", "down", (8, 8, 16, 16))

        # Cantilevered 2F Balcony Slab at Y=78 (X[-4451..-4448], Z[1979..1986])
        for x in range(-4451, -4447):
            for z in range(1979, 1987):
                is_edge = (x == -4448 or z in (1979, 1986))
                self.b(x, 78, z, "quartz_block" if is_edge else "smooth_stone")
        # Beveled underside cornice drip fascia around portico perimeter at Y=77 (zero boxy overhang!)
        for z in range(1981, 1985):
            self.put_collapsible((-4448, 77, z), "quartz_block", "down", (14, 14, 6, 6))
        for x in (-4451, -4450, -4449):
            self.put_collapsible((x, 77, 1979), "quartz_block", "down", (6, 14, 14, 6))
            self.put_collapsible((x, 77, 1986), "quartz_block", "down", (14, 6, 6, 14))
        self.put_collapsible((-4448, 77, 1979), "quartz_block", "down", (6, 6, 6, 6))
        self.put_collapsible((-4448, 77, 1986), "quartz_block", "down", (6, 6, 6, 6))

        # 2F Balcony Doorway from East 2F Corridor/Archive (X=-4452, Z=1982..1983, Y=79..81) + flanking windows
        self.fill(x1, x1, 79, 81, 1982, 1983, "air")
        for z in (1981, 1984):
            for y in (80, 81):
                self.put_pane(x1, y, z, "z", "glass_pane")
        # Balcony Rusted Steel Safety Railings along X=-4448, Z=1979, Z=1986 (Y=79)
        for z in range(1979, 1987):
            self.put_rail_bar(-4448, 79, z, n=(z > 1979), s=(z < 1986), w=(z in (1979, 1986)))
        for x in (-4451, -4450, -4449):
            self.put_rail_bar(x, 79, 1979, e=True, w=(x > -4451))
            self.put_rail_bar(x, 79, 1986, e=True, w=(x > -4451))

        # 2F. Sculpted Overhanging Brutalist Roofline Cornice (Y=84..85, X[-4469..-4451], Z[1975..1997])
        # Roof deck slab at Y=84 across entire building interior
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                h = det_hash(x, z, 840)
                mat = "andesite" if h < 0.65 else ("stone" if h < 0.88 else "cobblestone")
                self.b(x, 84, z, mat)
        # Parapet perimeter coping wall at Y=85 (flush concrete rim) + overhanging beveled cornice at Y=84..85
        for x in range(x0, x1 + 1):
            self.b(x, 85, z0, "quartz_block")
            self.b(x, 85, z1, "quartz_block")
            # Overhanging beveled north & south cornice brackets at Y=84 + top fascia cap at Y=85
            self.put_collapsible((x, 84, z0 - 1), "quartz_block", "north", (15, 5, 5, 15))
            self.put_collapsible((x, 85, z0 - 1), "stone_bricks", "up", (8, 12, 12, 8))
            self.put_collapsible((x, 84, z1 + 1), "quartz_block", "south", (15, 5, 5, 15))
            self.put_collapsible((x, 85, z1 + 1), "stone_bricks", "up", (12, 8, 8, 12))
        for z in range(z0, z1 + 1):
            self.b(x0, 85, z, "quartz_block")
            self.b(x1, 85, z, "quartz_block")
            self.put_collapsible((x0 - 1, 84, z), "quartz_block", "west", (15, 5, 5, 15))
            self.put_collapsible((x0 - 1, 85, z), "stone_bricks", "up", (8, 8, 12, 12))
            self.put_collapsible((x1 + 1, 84, z), "quartz_block", "east", (15, 5, 5, 15))
            self.put_collapsible((x1 + 1, 85, z), "stone_bricks", "up", (12, 12, 8, 8))
        # Clean 4 outer cornice corners (zero diagonal holes!)
        for cx, cz in ((x0 - 1, z0 - 1), (x1 + 1, z0 - 1), (x0 - 1, z1 + 1), (x1 + 1, z1 + 1)):
            self.put_collapsible((cx, 84, cz), "quartz_block", "down", (9, 9, 9, 9))
            self.put_collapsible((cx, 85, cz), "stone_bricks", "up", (8, 8, 8, 8))

        # 2G. Asymmetric Rooftop Mechanical Penthouse (X[-4465..-4457], Z[1979..1986], Y=85..90) + Steel Radio Mast
        px0, px1, pz0, pz1 = -4465, -4457, 1979, 1986
        for x in range(px0, px1 + 1):
            for z in range(pz0, pz1 + 1):
                if x not in (px0, px1) and z not in (pz0, pz1):
                    continue
                is_c = (x in (px0, px1) and z in (pz0, pz1))
                for y in range(85, 89):
                    if is_c:
                        mat = "black_concrete" if y == 88 else "gray_wool"
                    elif y == 85:
                        mat = "stone_bricks"
                    else:
                        # Weathered ribbed corrugated metal penthouse cladding (cyan_concrete / cyan_terracotta)
                        mat = "cyan_terracotta" if (x + z) % 3 == 0 else "cyan_concrete"
                    self.b(x, y, z, mat)
        # Mechanical louver exhaust vents on East & South faces of penthouse + service door
        self.b(px1, 87, 1981, "dispenser", facing="east")
        self.b(px1, 87, 1984, "dispenser", facing="east")
        self.b(-4461, 87, pz1, "dispenser", facing="south")
        self.b(px1, 85, 1982, "redstone_ore")  # Closed rusted steel maintenance door panel
        self.b(px1, 86, 1982, "redstone_ore")

        # Seamless 0/16 Sloped FramedBlocks Rusted Metal Shed Roof over Penthouse (sloping down West->East, Y=89..90)
        ph_slope = {
            -4466: (None, 89, (11, 14)),
            -4465: (None, 89, (14, 16)),
            -4464: (89, 90, (0, 3)),
            -4463: (89, 90, (3, 5)),
            -4462: (89, 90, (5, 5)),
            -4461: (89, 90, (5, 3)),
            -4460: (89, 90, (3, 0)),
            -4459: (None, 89, (16, 13)),
            -4458: (None, 89, (13, 9)),
            -4457: (None, 89, (9, 5)),
            -4456: (None, 89, (5, 2)),
        }
        for z in range(pz0 - 1, pz1 + 2):
            for x, (sy, fy, (dw, de)) in ph_slope.items():
                if sy is not None and pz0 <= z <= pz1:
                    self.b(x, sy, z, "cyan_terracotta")
                mat = "cyan_terracotta" if x in (-4466, -4456) else (
                    "brown_wool" if det_hash(x, z, 890) < 0.38 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dw, dw, de, de))

        # Tall Riveted Soviet Steel Communications & Radio Mast (South-West Roof, X=-4464, Z=1992, Y=85..95)
        mx, mz = -4464, 1992
        # Concrete anchor pedestal on roof
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                if abs(dx) + abs(dz) <= 1:
                    self.put_collapsible((mx + dx, 85, mz + dz), "stone_bricks", "up", (8, 8, 8, 8))
        self.b(mx, 85, mz, "black_concrete")
        self.b(mx, 86, mz, "black_concrete")
        # Steel lattice mast rising cleanly to Y=95 with antenna cross-arms at Y=91 & Y=94
        for y in range(87, 96):
            self.put_rail_bar(mx, y, mz, n=(y in (91, 94)), s=(y in (91, 94)), e=(y in (91, 94)), w=(y in (91, 94)))
        for arm_y in (91, 94):
            self.put_rail_bar(mx - 1, arm_y, mz, e=True)
            self.put_rail_bar(mx + 1, arm_y, mz, w=True)
            self.put_rail_bar(mx, arm_y, mz - 1, s=True)
            self.put_rail_bar(mx, arm_y, mz + 1, n=True)
        # Small rooftop ventilation cowl on SE roof quadrant
        self.b(-4456, 85, 1992, "cyan_terracotta")
        self.b(-4456, 86, 1992, "nether_bricks")
        self.put_collapsible((-4456, 87, 1992), "cyan_terracotta", "up", (4, 4, 4, 4))

        # 2H. 2F Floor Slab (Y=78), Interior Partitions, Soviet Plaster Dado, 2-Wide L-Staircase & Haunched Girders
        # Solid 2F floor slab across X[-4467..-4453], Z[1977..1995] (leaving stairwell opening X[-4467..-4462], Z[1978..1982]!)
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                if -4467 <= x <= -4462 and 1978 <= z <= 1982:
                    continue  # Spacious open stairwell shaft!
                if z >= 1987:
                    # 2F Director's Office: dark Soviet herringbone parquet!
                    mat = "dark_oak_planks"
                else:
                    # 2F Archive & Hallway: clean smooth concrete
                    mat = "smooth_stone" if det_hash(x, z, 780) < 0.8 else "stone"
                self.b(x, 78, z, mat)

        # Interior 1F Partition Wall dividing Lobby (N) from Drivers' Locker/Briefing Room (S) at Z=1988 (Y=73..77)
        for x in range(x0 + 1, x1):
            if -4457 <= x <= -4455:
                continue  # Wide 3m doorway!
            for y in range(73, 78):
                # Classic Soviet interior: pale green plaster lower dado (Y=73..74), peeling whitewash upper (Y=75..77)
                mat = "green_wool" if y <= 74 else ("white_concrete" if y <= 76 else "stone")
                self.b(x, y, 1988, mat)
        for x in (-4457, -4456, -4455):
            self.b(x, 76, 1988, "black_concrete")  # Doorway lintel
            self.b(x, 77, 1988, "stone")

        # Interior 1F Soviet glass-block & plaster screen partially framing the NW stairwell (X=-4460, Z=1983..1987)
        for z in range(1983, 1988):
            if z in (1985, 1986):
                continue  # Wide 2m doorway from Lobby straight into Stairwell foot!
            for y in range(73, 78):
                mat = "green_wool" if y <= 74 else ("purple_wool" if y in (75, 76) and z == 1984 else "white_concrete")
                self.b(-4460, y, z, mat)
        for z in (1985, 1986):
            self.b(-4460, 76, z, "black_concrete")
            self.b(-4460, 77, z, "stone")

        # Interior 2F Partition Wall dividing Archive/Corridor (N) from Director's Office (S) at Z=1986 (Y=79..83)
        for x in range(x0 + 1, x1):
            if -4458 <= x <= -4456:
                continue  # Wide 3m doorway into Director's Office!
            for y in range(79, 84):
                # 2F Soviet blue-grey staff plaster dado (Y=79..80) + peeling cream/whitewash upper (Y=81..83)
                mat = "light_blue_wool" if y <= 80 else ("white_concrete" if y <= 82 else "stone")
                self.b(x, y, 1986, mat)
        for x in (-4458, -4457, -4456):
            self.b(x, 82, 1986, "black_concrete")
            self.b(x, 83, 1986, "stone")

        # 2-Wide Walkable Concrete L-Staircase (1F Y=73 -> Mid-Landing Y=76 -> 2F Y=79)
        # Flight 1 (Northbound along X=-4467..-4466): Z=1982 (Y73), Z=1981 (Y74), Z=1980 (Y75)
        for sx in (-4467, -4466):
            self.b(sx, 73, 1982, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            self.b(sx, 73, 1981, "stone")
            self.b(sx, 74, 1981, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            self.b(sx, 73, 1980, "stone")
            self.b(sx, 74, 1980, "stone")
            self.b(sx, 75, 1980, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        # Mid-Landing at X[-4467..-4465], Z[1978..1979], Y=75 (player stands at Y=76!)
        for lx in range(-4467, -4464):
            for lz in (1978, 1979):
                self.b(lx, 75, lz, "smooth_stone")
                # Support concrete piers under outer corner of landing (keeps space under stairs clean!)
                if lx == -4465 and lz == 1979:
                    self.b(lx, 73, lz, "stone_bricks")
                    self.b(lx, 74, lz, "stone_bricks")
        # Flight 2 (Eastbound along Z=1978..1979): X=-4464 (Y76), X=-4463 (Y77), X=-4462 (Y78) -> flush with 2F Y=78!
        for sz in (1978, 1979):
            self.b(-4464, 75, sz, "stone")
            self.b(-4464, 76, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            self.b(-4463, 76, sz, "stone")
            self.b(-4463, 77, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            self.b(-4462, 77, sz, "stone")
            self.b(-4462, 78, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        # 2F Stairwell Safety Railings (Y=79 along South rim Z=1983 & East rim X=-4462, Z=1980..1982)
        for rx in range(-4467, -4461):
            self.put_rail_bar(rx, 79, 1983, e=(rx < -4462), w=(rx > -4467), n=(rx == -4462))
        for rz in (1980, 1981, 1982):
            self.put_rail_bar(-4462, 79, rz, n=(rz > 1980), s=True)

        # 2I. Monolithic FramedBlocks Haunched Concrete Ceiling Girders (1F Y=77 & 2F Y=83)
        # Span E-W cleanly on non-partition bays, leaving stairwell & ceiling cable tracks clear!
        for girder_y, girder_zs in ((77, (1981, 1991)), (83, (1981, 1991))):
            for gz in girder_zs:
                for gx in range(x0 + 1, x1):
                    if girder_y == 77 and gx <= -4460 and gz == 1981:
                        continue  # Never obstruct stairwell headroom!
                    if self.cur_name((gx, girder_y, gz)) not in AIR:
                        continue
                    if gx == x0 + 1:
                        depths = (16, 16, 8, 8)
                    elif gx == x1 - 1:
                        depths = (8, 8, 16, 16)
                    else:
                        depths = (8, 8, 8, 8)
                    self.put_collapsible((gx, girder_y, gz), "gray_wool", "down", depths)

        # 2J. Continuous Overhead & Wall raidpack:bunker_cable Power Trays (1F & 2F)
        # 1F ceiling cable tray along X=-4454 from Z=1978..1987, dropping into switchgear at (-4453, 73, 1979)
        for z in range(1979, 1988):
            if self.cur_name((-4454, 77, z)) in AIR:
                self.put_cable((-4454, 77, z), axis="z", mount="ceiling")
        # Vertical armored riser down East interior wall at (-4453, Y=75..77, 1979) directly over dian_xiang_5!
        for y in (75, 76, 77):
            self.put_cable((-4453, y, 1979), axis="y", mount="wall_east")
        # 1F branch south into Drivers' Room ceiling at X=-4456, Z=1989..1994
        for z in range(1989, 1995):
            if self.cur_name((-4456, 77, z)) in AIR:
                self.put_cable((-4456, 77, z), axis="z", mount="ceiling")
        # 2F ceiling cable tray along X=-4455 from Z=1978..1985 & Z=1987..1994
        for z in list(range(1978, 1986)) + list(range(1987, 1995)):
            if self.cur_name((-4455, 83, z)) in AIR:
                self.put_cable((-4455, 83, z), axis="z", mount="ceiling")
        # Exterior armored power feeder running up North facade from yard conduit up to roof mast zone!
        for y in range(74, 84):
            self.put_cable((-4465, y, z0 - 1), axis="y", mount="wall_south")

        self.features.append("2-story brutalist concrete-and-brick Administration Building with rhythmic vertical fins, battered buttresses, cantilevered entrance portico & 2F overlook balcony, rooftop penthouse & Y=95 steel mast")

    # =========================================================================
    # PHASE 3: ARCHED CONCRETE-AND-STEEL BUS INSPECTION CANOPY & SERVICE PIT
    #          (X[-4455..-4430], Z[1943..1956], Y=71..81)
    # =========================================================================
    def build_bus_inspection_canopy(self):
        cx0, cx1 = -4455, -4430
        cz0, cz1 = 1943, 1956
        pier_xs = (-4454, -4446, -4438, -4431)

        # 3A. Sturdy Concrete Portal Piers (Z=1944 & Z=1955, Y=73..77) with Battered Plinths & Corbels
        for px in pier_xs:
            for pz, out_face in ((1944, "north"), (1955, "south")):
                for y in range(73, 78):
                    mat = "stone_bricks" if y == 73 else ("black_concrete" if y == 77 else "gray_wool")
                    self.b(px, y, pz, mat)
                # Battered FramedBlocks plinth base at Y=73 on outer face
                obz = pz - 1 if out_face == "north" else pz + 1
                self.put_collapsible((px, 73, obz), "stone_bricks", out_face, (8, 14, 14, 8))
                # Tapered inner concrete corbel bracket at Y=77 supporting the roof vault truss
                ibz = pz + 1 if out_face == "north" else pz - 1
                in_face = "south" if out_face == "north" else "north"
                self.put_collapsible((px, 77, ibz), "gray_wool", in_face, (16, 4, 4, 16))

        # 3B. Partial Brick-and-Concrete NW Service Windbreak Wall (X[-4454..-4446], Z=1944 & X=-4454, Z=1944..1955)
        # Creates a sheltered workshop bay on the West end while leaving East & South 100% open drive-through!
        for x in range(-4453, -4446):
            for y in range(73, 78):
                if y == 73:
                    mat = "magenta_wool"
                elif y == 77:
                    mat = "stone"
                elif y in (75, 76) and -4452 <= x <= -4448:
                    mat = "purple_wool"  # Authentic Soviet industrial glass blocks!
                else:
                    mat = "bricks"
                self.b(x, y, 1944, mat)
        for z in range(1945, 1955):
            for y in range(73, 78):
                if y == 73:
                    mat = "magenta_wool"
                elif y == 77:
                    mat = "stone"
                elif y in (75, 76) and 1947 <= z <= 1952:
                    mat = "purple_wool"
                else:
                    mat = "bricks"
                self.b(-4454, y, z, mat)

        # 3C. Steel Longitudinal Eave Beams & Transverse Arch Tie Trusses at Y=78
        for x in range(cx0, cx1 + 1):
            self.b(x, 78, 1944, "black_concrete")
            self.b(x, 78, 1955, "black_concrete")
        for px in pier_xs:
            for z in range(1945, 1955):
                # Thin steel tie-beam spanning under the barrel vault at Y=78 (full 5m bus clearance below!)
                self.put_collapsible((px, 78, z), "black_concrete", "down", (6, 6, 6, 6))

        # 3D. True Seamless 0/16 Barrel-Vaulted / Arched FramedBlocks Corrugated Metal Roof (Z=1943..1956, Y=78..81)
        # Profile along Z from North eave (1943) -> Crown apex (1949..1950) -> South eave (1956):
        # z -> (solid_under_y_or_None, framed_y, (d_north, d_south))
        arch_profile = {
            1943: (None, 78, (2, 9)),
            1944: (None, 79, (0, 6)),
            1945: (None, 79, (6, 13)),
            1946: (79,   80, (0, 6)),
            1947: (79,   80, (6, 12)),
            1948: (79,   80, (12, 16)),
            1949: (80,   81, (0, 4)),
            1950: (80,   81, (4, 0)),
            1951: (79,   80, (16, 12)),
            1952: (79,   80, (12, 6)),
            1953: (79,   80, (6, 0)),
            1954: (None, 79, (13, 6)),
            1955: (None, 79, (6, 0)),
            1956: (None, 78, (9, 2)),
        }
        # Note: at Z=1944 and Z=1955, Y=78 has solid black_concrete eave beam so (0, 6) at Y=79 meets eave at 0/16!
        # And at Z=1943, Y=78 has (2, 9) where south edge (9/16) meets the top of Y=78 beam smoothly!
        # Let's make Z=1943 (4, 16) at Y=78 so south edge (16/16) is 100% seamless with Z=1944 Y=79 (0, 6)!!
        arch_profile[1943] = (None, 78, (4, 16))
        arch_profile[1956] = (None, 78, (16, 4))

        for x in range(cx0, cx1 + 1):
            is_rib = (x in pier_xs or x in (cx0, cx1))
            for z, (sy, fy, (dn, ds)) in arch_profile.items():
                if sy is not None and is_rib:
                    # Arch structural rib underside along pier planes & gable ends
                    self.b(x, sy, z, "cyan_terracotta")
                if is_rib:
                    mat = "cyan_terracotta"
                else:
                    h = det_hash(x, z, 313)
                    mat = "brown_wool" if h < 0.36 else "nether_bricks"
                self.put_collapsible((x, fy, z), mat, "up", (dn, ds, ds, dn))

        # 3E. Overhead raidpack:bunker_cable Power Tray under Canopy -> Down West Wall to Switchgear!
        # Solid steel ceiling spine at Z=1949, Y=80 so ceiling-mounted cable tray has solid backing!
        for x in range(-4453, -4431):
            self.b(x, 80, 1949, "cyan_terracotta")
            self.put_cable((x, 79, 1949), axis="x", mount="ceiling")
        # Drop down interior West brick wall at (-4453, Y=75..78, 1949) into electrical cabinet at (-4453, 73, 1949)
        for y in range(75, 79):
            self.put_cable((-4453, y, 1949), axis="y", mount="wall_west")

        # 3F. Recessed Walk-In Bus Inspection Pit («Смотровая яма», X[-4444..-4434], Z[1948..1951], Y=70..72)
        for x in range(-4444, -4433):
            for z in range(1948, 1952):
                is_pit_wall = (x == -4444 or z in (1948, 1951))
                is_interior = (-4443 <= x <= -4435 and 1949 <= z <= 1950)
                is_steps = (x == -4434 and 1949 <= z <= 1950)
                # Solid concrete floor below pit at Y=69..70
                self.b(x, 69, z, "stone")
                if is_interior:
                    # Recessed pit floor at Y=70 (walk on Y=71!), iron sump grate in center!
                    if x in (-4440, -4439):
                        self.b(x, 70, z, "orange_concrete")  # Heavy rusted drainage grating
                    else:
                        self.b(x, 70, z, "clay" if det_hash(x, z, 700) < 0.55 else "andesite")
                    self.b(x, 71, z, "air")
                    self.b(x, 72, z, "air")
                elif is_steps:
                    # Walk-in concrete steps descending cleanly from Y=72 down into Y=71 pit!
                    self.b(x, 70, z, "stone")
                    self.b(x, 71, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
                    self.b(x, 72, z, "air")
                elif is_pit_wall:
                    # Pit lining walls (Y=70..71) + yellow-black hazard warning curb top (Y=72)
                    self.b(x, 70, z, "stone")
                    self.b(x, 71, z, "stone_bricks")
                    if x in (-4444, -4434) or (x % 3 == 0):
                        self.b(x, 72, z, "emerald_ore")  # Soviet yellow-black hazard striping!
                    else:
                        self.b(x, 72, z, "stone_bricks")
        # Extra top step at X=-4433, Z=1949..1950, Y=72 facing east so player steps smoothly down!
        for sz in (1949, 1950):
            self.b(-4433, 72, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")

        self.features.append("Barrel-vaulted FramedBlocks corrugated-metal Bus Inspection Canopy with concrete portal piers, walk-in hazard-striped inspection pit, and overhead bunker_cable tray")

    # =========================================================================
    # PHASE 4: 3D VOLUMETRIC SOVIET PO-2 PERIMETER FENCE & OPEN BUS-YARD GATE
    #          (strictly Z <= 1998 — 100% north of Gornilo Z >= 2001!)
    # =========================================================================
    def build_perimeter_fence(self):
        def place_pier(x: int, z: int):
            for y in (73, 74, 75):
                self.b(x, y, z, "stone_bricks")
            self.put_collapsible((x, 76, z), "stone_bricks", "up", (3, 3, 3, 3))
            self.stats["fence_piers"] += 1

        def place_panel(x: int, z: int, axis: str):
            facing = "north" if axis == "x" else "east"
            self.b(x, 73, z, "zcraft_decorations:sovitwallbot", facing=facing)
            self.b(x, 74, z, "zcraft_decorations:sovitwallbot", facing=facing)
            self.b(x, 75, z, "zcraft_decorations:sovitwalltop", facing=facing)
            self.b(x, 76, z, "zcraft_decorations:sfz_tiesiwang", facing=facing)
            self.put(
                (x, 77, z),
                state("zcraft_decorations:collision_proxy"),
                {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, x),
                    "y": (3, 77),
                    "z": (3, z),
                    "keepPacked": (1, 0),
                    "Facing": (1, FACING_BYTE[facing]),
                    "Origin": (4, blockpos_as_long(x, 76, z)),
                    "BlockName": (8, "sfz_tiesiwang"),
                },
            )
            self.stats["sovitwall_panels"] += 1

        # West Perimeter Fence (X=-4460, Z=1944..1974 — connects Canopy NW wing straight down to Admin Building!)
        west_piers = {1944, 1952, 1960, 1968, 1974}
        for z in range(1944, 1975):
            if z in west_piers:
                place_pier(-4460, z)
            else:
                place_panel(-4460, z, "z")

        # North Perimeter Wing Fences flanking the Bus Inspection Canopy (Z=1944)
        # NW short link X[-4459..-4455] & NE wing X[-4429..-4420] (leaves East road completely open!)
        for x in range(-4459, -4454):
            place_panel(x, 1944, "x")
        ne_piers = {-4420}
        for x in range(-4429, -4419):
            if x in ne_piers:
                place_pier(x, 1944)
            else:
                place_panel(x, 1944, "x")

        # South Perimeter Fence (Z=1998, X[-4460..-4431] — 3 blocks safely north of Gornilo Z>=2001!)
        # Leaves wide 11m open Bus-Yard Vehicle Gate at X[-4430..-4420] with heavy hazard gate piers!
        south_piers = {-4460, -4451, -4441, -4431}
        for x in range(-4460, -4430):
            if x in south_piers:
                place_pier(x, 1998)
            else:
                place_panel(x, 1998, "x")
        # Eastern gate pier at (-4419, 1998) + battered hazard jambs framing the open Bus Yard Gate!
        place_pier(-4419, 1998)
        for gx, gface in ((-4431, "east"), (-4419, "west")):
            self.b(gx, 74, 1998, "emerald_ore")
            adj_x = gx + 1 if gface == "east" else gx - 1
            self.put_collapsible((adj_x, 73, 1998), "stone_bricks", gface, (8, 14, 14, 8))

        self.features.append("3D volumetric Soviet PO-2 concrete perimeter fence (sovitwall + barbed wire + beveled piers) with wide open SE bus-yard vehicle gate strictly north of Gornilo")

    # =========================================================================
    # PHASE 5: BOX B — UPGRADED NORTH EXFIL DISPATCH BOOTH
    #          (X[-4107..-4097], Z[1921..1927], Y=73..81)
    # =========================================================================
    def build_north_exfil_booth(self):
        bx0, bx1 = -4107, -4097
        bz0, bz1 = 1921, 1927

        # 5A. Solid Concrete Pad & Weathered Gravel Surroundings (X[-4110..-4094], Z[1920..1931])
        for x in range(-4110, -4093):
            for z in range(1920, 1932):
                if self.is_preserved((x, 72, z)):
                    continue
                for y in (70, 71):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "stone")
                h = det_hash(x, z, 505)
                in_kiosk = (bx0 <= x <= bx1 and bz0 <= z <= bz1)
                in_porch = (-4105 <= x <= -4100 and 1928 <= z <= 1929)
                if in_kiosk:
                    mat = "pink_glazed_terracotta" if h < 0.65 else "smooth_stone"
                elif in_porch:
                    mat = "stone_bricks" if z == 1929 else "smooth_stone"
                else:
                    mat = "gravel" if h < 0.62 else ("andesite" if h < 0.85 else "coarse_dirt")
                self.b(x, 72, z, mat)
                if not self.is_preserved((x, 73, z)) and self.cur_name((x, 73, z)) in PLANTS:
                    self.b(x, 73, z, "air")

        # 5B. Weathered Red-Brick & Concrete Kiosk Walls (Y=73..76) with Battered Pilasters & Panoramic Windows
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                if x not in (bx0, bx1) and z not in (bz0, bz1):
                    continue
                is_c = (x in (bx0, bx1) and z in (bz0, bz1))
                is_mid_post = (z in (bz0, bz1) and x == -4102)
                for y in range(73, 77):
                    if is_c:
                        mat = "stone_bricks" if y == 73 else "gray_wool"
                    elif y == 73:
                        mat = "magenta_wool" if (x + z) % 2 == 0 else "andesite"
                    elif y == 76:
                        mat = "quartz_block" if (is_mid_post or x in (bx0 + 1, bx1 - 1)) else "stone"
                    else:
                        mat = "cracked_stone_bricks" if det_hash(x, z, y) < 0.25 else "bricks"
                    self.b(x, y, z, mat)

        # Battered FramedBlocks Corner Plinths (Y=73) on NW, NE, SW, SE exterior flanks
        for px, pz, face in (
            (bx0 - 1, bz0, "west"), (bx0 - 1, bz1, "west"),
            (bx1 + 1, bz0, "east"), (bx1 + 1, bz1, "east"),
        ):
            self.put_collapsible((px, 73, pz), "stone_bricks", face, (8, 14, 14, 8))

        # Wide 2m South Entry Doorway (Z=1927, X=-4103..-4102, Y=73..75)
        self.fill(-4103, -4102, 73, 75, bz1, bz1, "air")
        for x in range(-4104, -4100):
            self.b(x, 76, bz1, "black_concrete")

        # Panoramic Road Observation Windows: North (Z=1921, X=-4106..-4098), East (X=-4097, Z=1923..1925), South flank
        for x in (-4106, -4105, -4104, -4103, -4101, -4100, -4099, -4098):
            self.b(x, 73, bz0, "chiseled_quartz_block")
            for y in (74, 75):
                if x == -4100 and y == 74:
                    self.b(x, y, bz0, "air")  # Occasional weathered broken pane
                else:
                    self.put_pane(x, y, bz0, "x", "iron_bars" if x in (-4104, -4099) else "glass_pane")
        for z in (1923, 1924, 1925):
            self.b(bx1, 73, z, "chiseled_quartz_block")
            for y in (74, 75):
                self.put_pane(bx1, y, z, "z", "iron_bars" if z == 1924 else "glass_pane")
        for x in (-4106, -4105, -4099, -4098):
            self.b(x, 73, bz1, "chiseled_quartz_block")
            self.put_pane(x, 74, bz1, "x", "glass_pane")
            self.put_pane(x, 75, bz1, "x", "glass_pane")

        # 5C. Cantilevered Sloped FramedBlocks Rusted Metal Roof (Z=1920..1929, X=-4108..-4096, Y=77..78)
        # Slopes cleanly down from North peak (Z=1920..1921) toward the overhanging South entrance awning (Z=1928..1929)!
        kiosk_slope = {
            1920: (None, 77, (14, 16)),
            1921: (77,   78, (0, 3)),
            1922: (77,   78, (3, 5)),
            1923: (77,   78, (5, 3)),
            1924: (77,   78, (3, 0)),
            1925: (None, 77, (16, 13)),
            1926: (None, 77, (13, 10)),
            1927: (None, 77, (10, 7)),
            1928: (None, 77, (7, 4)),
            1929: (None, 77, (4, 1)),
        }
        for x in range(bx0 - 1, bx1 + 2):
            for z, (sy, fy, (dn, ds)) in kiosk_slope.items():
                if sy is not None and bx0 <= x <= bx1 and bz0 <= z <= bz1:
                    self.b(x, sy, z, "stone" if x in (bx0, bx1) else "white_concrete")
                mat = "cyan_terracotta" if (x in (bx0 - 1, bx1 + 1) or z in (1920, 1929)) else (
                    "brown_wool" if det_hash(x, z, 515) < 0.36 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dn, ds, ds, dn))

        # Interior ceiling slab under south half (Z=1925..1926, Y=76) + Angled Steel Awning Supports (Z=1928)
        for ax in (-4106, -4098):
            for y in (73, 74, 75, 76):
                self.put_rail_bar(ax, y, 1928, n=(y == 76))
            self.put_collapsible((ax, 76, 1928), "black_concrete", "down", (8, 8, 8, 8))

        # Stovepipe Chimney & Radio Whip Antenna on Kiosk Roof
        self.b(-4105, 78, 1922, "cyan_terracotta")
        self.b(-4105, 79, 1922, "nether_bricks")
        self.put_collapsible((-4105, 80, 1922), "cyan_terracotta", "up", (4, 4, 4, 4))
        for y in (78, 79, 80, 81):
            self.put_rail_bar(-4099, y, 1923, e=(y == 80), w=(y == 80))

        # Exterior West Electrical Feed with Continuous raidpack:bunker_cable (X=-4108, Z=1924..1925)
        for y in (75, 76):
            self.put_cable((bx0 - 1, y, 1924), axis="y", mount="wall_east")
        self.put_cable((bx0 - 1, 76, 1925), axis="z", mount="wall_east")
        # Interior ceiling bunker_cable feeding from West wall to North dispatch desk
        for x in range(-4106, -4100):
            self.put_cable((x, 76, 1923), axis="x", mount="ceiling")

        self.features.append("Upgraded Soviet brick-and-concrete North Exfil Dispatch Booth with panoramic windows, cantilevered FramedBlocks awning roof, stovepipe/antenna, bunker_cable feed, and lived-in interior")

    # =========================================================================
    # PHASE 6: GROUNDED ROLE-LINKED ZCRAFT PROPS (~66 PROPS, 0 SKIPPED)
    # =========================================================================
    def place_props(self):
        props: list[tuple[str, int, int, int, str, str, str]] = [
            # --- 1. ADMIN 1F: ENTRY LOBBY & DISPATCH (Y=73) ---
            ("dian_xiang_5", -4453, 73, 1979, "west", "admin_1f_lobby", "Главный вводной электрощит под кабельным стояком"),
            ("sfz_zhuozi_5", -4456, 73, 1978, "south", "admin_1f_lobby", "Стол дежурного диспетчера автопарка"),
            ("sfz_dengzi", -4456, 73, 1977, "south", "admin_1f_lobby", "Стул диспетчера за столом"),
            ("sfz_laoshishouyinji", -4458, 73, 1978, "south", "admin_1f_lobby", "Диспетчерский радиоприёмник на углу поста"),
            ("sfz_xiaowenjiangui", -4459, 73, 1978, "east", "admin_1f_lobby", "Журнальная тумба путевых листов"),
            ("sfz_publicseats", -4459, 73, 1983, "east", "admin_1f_lobby", "Скамья ожидания водителей в вестибюле"),
            ("sfz_zhixiang", -4453, 73, 1987, "north", "admin_1f_lobby", "Коробка с бланками у перегородки"),
            ("sfz_laji_4", -4455, 73, 1980, "south", "admin_1f_debris", "Рассыпанные путевые листы перед стойкой"),
            ("sfz_shuipinglaji", -4458, 73, 1984, "east", "admin_1f_debris", "Пустая бутылка возле скамьи ожидания"),
            ("sfz_laji", -4463, 73, 1986, "north", "admin_1f_debris", "Занесённый сор у основания лестницы"),

            # --- 2. ADMIN 1F: DRIVERS' LOCKER & BRIEFING ROOM (Y=73) ---
            ("tie_gui_2", -4467, 73, 1990, "east", "admin_1f_briefing", "Металлический шкафчик водителей у западной стены"),
            ("sfz_lansedeguizi", -4467, 73, 1992, "east", "admin_1f_briefing", "Синий личный шкафчик смены"),
            ("tie_gui_1", -4467, 73, 1994, "east", "admin_1f_briefing", "Угловой шкаф спецодежды"),
            ("sfz_baoxiangui", -4453, 73, 1990, "west", "admin_1f_briefing", "Сейф с ключами и талонами ГСМ"),
            ("sfz_bingxiang", -4453, 73, 1994, "west", "admin_1f_briefing", "Старый советский холодильник комнаты отдыха"),
            ("sfz_zhuozi_2", -4460, 73, 1992, "south", "admin_1f_briefing", "Стол предрейсового инструктажа водителей"),
            ("sfz_dengzi", -4461, 73, 1994, "north", "admin_1f_briefing", "Стул у стола инструктажа"),
            ("sfz_dengzi", -4460, 73, 1990, "south", "admin_1f_briefing", "Второй стул за столом инструктажа"),
            ("sfz_xlx_1", -4465, 73, 1995, "north", "admin_1f_briefing", "Забытый чемодан у шкафчиков"),
            ("sfz_gongwenbao", -4458, 73, 1995, "north", "admin_1f_briefing", "Кожаный портфель механика"),
            ("sfz_dishangguantou_1", -4455, 73, 1994, "west", "admin_1f_debris", "Пустые консервы у холодильника"),
            ("sfz_laji_3", -4464, 73, 1991, "east", "admin_1f_debris", "Бумажная обёртка и ветошь перед шкафчиками"),

            # --- 3. ADMIN 2F: DIRECTOR'S OFFICE («Кабинет начальника АТП», Y=79) ---
            ("dian_nao_zhuo", -4462, 79, 1992, "north", "admin_2f_director", "Рабочий стол начальника АТП со старым ПК"),
            ("sfz_dengzi", -4462, 79, 1994, "north", "admin_2f_director", "Кресло начальника за столом"),
            ("sfz_baoxiangui", -4467, 79, 1994, "east", "admin_2f_director", "Кабинетный сейф начальника"),
            ("sfz_muyigui", -4466, 79, 1988, "east", "admin_2f_director", "Деревянный платяной и книжный шкаф"),
            ("sfz_changshafa", -4454, 79, 1991, "west", "admin_2f_director", "Длинный диван для посетителей у восточной стены"),
            ("sfz_shouyinji", -4453, 79, 1995, "north", "admin_2f_director", "Напольный приёмник у угла кабинета"),
            ("sfz_sanluodebaozhi", -4460, 79, 1989, "south", "admin_2f_debris", "Рассыпанные приказы и газеты на паркете"),
            ("sfz_laji_4", -4456, 79, 1993, "west", "admin_2f_debris", "Следы спешного обыска у дивана"),

            # --- 4. ADMIN 2F: ARCHIVE, ROUTE ACCOUNTING & OVERLOOK BALCONY (Y=79) ---
            ("sfz_wenjiangui", -4460, 79, 1977, "south", "admin_2f_archive", "Высокий шкаф архива маршрутов"),
            ("zi_liao_gui_1", -4457, 79, 1977, "south", "admin_2f_archive", "Двойная картотека учёта автопарка"),
            ("sfz_xiaowenjiangui", -4454, 79, 1977, "south", "admin_2f_archive", "Тумба текущих нарядов"),
            ("sfz_zhuozi_2", -4454, 79, 1980, "west", "admin_2f_archive", "Стол разбора архивных папок"),
            ("sfz_daoxiadehongdengzi", -4456, 79, 1980, "east", "admin_2f_archive", "Опрокинутый стул архивариуса"),
            ("sfz_zhixiang", -4460, 79, 1984, "north", "admin_2f_archive", "Архивная коробка у перегородки"),
            ("sfz_laji_4", -4457, 79, 1980, "south", "admin_2f_debris", "Выпотрошенные папки на полу архива"),
            ("sfz_laji_5", -4450, 79, 1985, "west", "admin_2f_balcony", "Занесённый ветром мусор на балконе"),

            # --- 5. BUS INSPECTION CANOPY & SERVICE PIT (Y=73 + pit Y=71) ---
            ("dian_xiang_8", -4453, 73, 1949, "east", "canopy_bay", "Силовой распредшкаф навеса под кабельным стояком"),
            ("gong_zuo_tai_2", -4450, 73, 1945, "south", "canopy_bay", "Слесарный верстак ремонта автобусов"),
            ("sfz_fadianji", -4452, 73, 1953, "east", "canopy_bay", "Компрессорный дизель-генератор техзоны"),
            ("huo_jia_3", -4442, 73, 1945, "south", "canopy_bay", "Стеллаж запчастей вдоль северного края навеса"),
            ("tie_jia_1", -4435, 73, 1945, "south", "canopy_bay", "Металлический стеллаж расходников"),
            ("you_tong_1", -4452, 73, 1946, "east", "canopy_bay", "Бочки моторного масла у стены мастерской"),
            ("sfz_youtong", -4432, 73, 1946, "west", "canopy_bay", "Отработанная бочка у восточной опоры"),
            ("sfz_luntai_2", -4447, 73, 1954, "north", "canopy_bay", "Снятая автобусная покрышка у южной опоры"),
            ("sfz_luntai_2", -4432, 73, 1954, "west", "canopy_bay", "Запасная покрышка у въезда на эстакаду"),
            ("sfz_duidiepeijianxiang", -4448, 73, 1951, "east", "canopy_bay", "Стопка ящиков с автобусными запчастями"),
            ("sfz_gongjuxiang", -4447, 73, 1947, "south", "canopy_bay", "Ящик с ключами рядом с верстаком"),
            ("sfz_peijianxiang", -4442, 71, 1950, "east", "canopy_pit", "Кейс прокладок и фильтров на дне смотровой ямы"),
            ("sfz_laji_3", -4449, 73, 1949, "east", "canopy_debris", "Ветошь и упаковка деталей перед верстаком"),
            ("sfz_dishangsanluodemuban", -4436, 73, 1954, "north", "canopy_debris", "Щепки разбитых колодок у смотровой ямы"),

            # --- 6. BUS-PARK COURTYARD, GATES & PERIMETER (Y=73) ---
            ("conwallblocker_2", -4428, 73, 1996, "north", "yard_gate", "Бетонный отбойник западной стороны въезда"),
            ("lu_zhang_2", -4422, 73, 1997, "north", "yard_gate", "Дорожное заграждение на восточном краю ворот"),
            ("sfz_diancangbandui", -4457, 73, 1966, "east", "yard_west", "Штабель поддонов вдоль западного забора"),
            ("sfz_shuiniguan", -4457, 73, 1958, "east", "yard_west", "Бетонные трубы в северо-западном углу двора"),
            ("sfz_laji_5", -4454, 73, 1972, "east", "yard_debris", "Смятый картон и мусор у западного автобуса"),
            ("sfz_dishangsanluodezhuantou", -4450, 73, 1995, "east", "yard_debris", "Осыпавшаяся кирпичная крошка у южного угла конторы"),

            # --- 7. BOX B: NORTH EXFIL DISPATCH BOOTH (INTERIOR & EXTERIOR, Y=73) ---
            ("sfz_zhuozi_5", -4105, 73, 1922, "south", "exfil_interior", "Стол дежурного поста у северного окна"),
            ("sfz_dengzi", -4105, 73, 1923, "north", "exfil_interior", "Табурет дежурного лицом к дороге"),
            ("sfz_laoshishouyinji", -4102, 73, 1922, "south", "exfil_interior", "Радиоприёмник поста связи на северной полке"),
            ("sfz_xiaowenjiangui", -4099, 73, 1922, "south", "exfil_interior", "Тумба журналов пропускного поста"),
            ("tie_gui_1", -4098, 73, 1925, "west", "exfil_interior", "Шкафчик снаряжения дежурного"),
            ("mu_deng_zi", -4105, 73, 1926, "north", "exfil_interior", "Скамья отдыха у южной стены бытовки"),
            ("sfz_dishangguantou_1", -4101, 73, 1924, "south", "exfil_debris", "Консервные банки дежурной смены"),
            ("sfz_laji_4", -4106, 73, 1924, "east", "exfil_debris", "Брошенные ведомости у рабочего стола"),
            ("dian_xiang_1", -4108, 73, 1924, "west", "exfil_exterior", "Наружный электрощит бытовки под кабельным стояком"),
            ("sfz_daxinggongjuxiang", -4096, 73, 1925, "east", "exfil_exterior", "Хозяйственный ящик на восточной площадке бытовки"),
            ("sfz_luntai_2", -4108, 73, 1926, "west", "exfil_exterior", "Старая покрышка у юго-западного угла поста"),
            ("conwallblocker_2", -4099, 73, 1930, "south", "exfil_exterior", "Бетонный дорожный блок на подходе к посту"),
        ]
        for pid, px, py, pz, fac, zone, role in props:
            self.place_zcraft(pid, px, py, pz, fac, zone=zone, role=role)

    # =========================================================================
    # BUILT-IN STATIC WALKABILITY & INTEGRITY CHECKS (BOX A + BOX B)
    # =========================================================================
    def validate_walkability(self):
        PASSABLE = AIR | PLANTS | {"minecraft:rail"}

        def bfs(box: tuple[int, int, int, int, int, int], start: tuple[int, int, int], targets: dict[str, tuple[int, int, int]]):
            def can_stand(q: tuple[int, int, int]) -> bool:
                x, y, z = q
                if not in_box(q, box):
                    return False
                n0 = self.cur_name((x, y, z))
                n1 = self.cur_name((x, y + 1, z))
                below = self.cur_name((x, y - 1, z))
                if n0.endswith("_stairs"):
                    return n1 in PASSABLE and self.cur_name((x, y + 2, z)) in PASSABLE
                if n0 not in PASSABLE or n1 not in PASSABLE:
                    return False
                return below not in AIR | PLANTS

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
            missing = {k: v for k, v in targets.items() if v not in seen}
            assert not missing, f"Unreachable targets: {missing}"
            return len(seen)

        a_cells = bfs(
            BOX_A,
            (-4425, 73, 1998),  # Open SE Bus-Yard Vehicle Gate
            {
                "courtyard_center": (-4445, 73, 1982),
                "portico_entry": (-4450, 73, 1982),
                "admin_1f_lobby": (-4455, 73, 1983),
                "admin_1f_briefing": (-4456, 73, 1991),
                "admin_1f_stair_foot": (-4466, 73, 1983),
                "admin_mid_landing": (-4466, 76, 1978),
                "admin_2f_archive": (-4458, 79, 1982),
                "admin_2f_director": (-4457, 79, 1990),
                "admin_2f_balcony": (-4450, 79, 1982),
                "canopy_north_service": (-4446, 73, 1951),
                "inspection_pit_floor": (-4438, 71, 1949),
                "bus_apron": (-4440, 73, 1959),
            },
        )
        b_cells = bfs(
            BOX_B,
            (-4103, 73, 1930),  # South approach to North Exfil Booth
            {
                "exfil_porch": (-4103, 73, 1928),
                "exfil_interior_center": (-4102, 73, 1924),
                "exfil_interior_desk": (-4104, 73, 1924),
                "exfil_interior_east": (-4100, 73, 1924),
            },
        )
        self.stats["walkable_stand_cells_box_a"] = a_cells
        self.stats["walkable_stand_cells_box_b"] = b_cells

    def build(self):
        self.clear_old_structures()
        self.build_box_a_ground_and_paving()
        self.build_admin_building()
        self.build_bus_inspection_canopy()
        self.build_perimeter_fence()
        self.build_north_exfil_booth()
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
            plan = NorthOfficePlan(view).build()
            assert len(plan.skipped_props) == 0, f"Props skipped: {plan.skipped_props}"

            # Final paranoia check: ZERO edits inside Gornilo exclusion zone!
            gornilo_hits = [p for p in plan.edits if p[0] <= -4394 and p[2] >= 2001]
            assert not gornilo_hits, f"GORNILO EXCLUSION VIOLATED: {gornilo_hits[:5]}"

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

            # Compute exact edited X/Z bounding boxes per zone for reporting
            a_pts = [p for p in journal if p["pos"][0] < -4200]
            b_pts = [p for p in journal if p["pos"][0] >= -4200]
            box_a_bounds = (
                {
                    "x": [min(p["pos"][0] for p in a_pts), max(p["pos"][0] for p in a_pts)],
                    "y": [min(p["pos"][1] for p in a_pts), max(p["pos"][1] for p in a_pts)],
                    "z": [min(p["pos"][2] for p in a_pts), max(p["pos"][2] for p in a_pts)],
                }
                if a_pts else None
            )
            box_b_bounds = (
                {
                    "x": [min(p["pos"][0] for p in b_pts), max(p["pos"][0] for p in b_pts)],
                    "y": [min(p["pos"][1] for p in b_pts), max(p["pos"][1] for p in b_pts)],
                    "z": [min(p["pos"][2] for p in b_pts), max(p["pos"][2] for p in b_pts)],
                }
                if b_pts else None
            )

            summary = {
                "world": str(WORLD),
                "location": "Северное АТП (Контора и автопарк) + Бытовка у северного выхода",
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "cells_box_a": len(a_pts),
                "cells_box_b": len(b_pts),
                "actual_bounds_box_a": box_a_bounds,
                "actual_bounds_box_b": box_b_bounds,
                "gornilo_exclusion_hits": len(gornilo_hits),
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
            with tempfile.TemporaryDirectory(prefix="svalka-north-office-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-north-office-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".no-", suffix=".tmp", dir=p.parent)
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
