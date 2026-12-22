"""Complete architectural rebuild of Северная станция (North Station / «Свалка-Север»)
on Svalka (X[-4074..-3994], Z[1970..2024]) in saves/projecty-world.

Replaces the plain vanilla/STALCRAFT grey concrete skeleton and barred box with an
iconic asymmetrical Soviet heavy-freight railway sorting terminal & gantry crane depot:
  1. Main Heavy Freight & Sorting Hall (X[-4023..-3999], Z[1977..2001], Y=73..90):
     - Monumental ribbed red-brick & precast-concrete facades, battered FramedBlocks
       corner/portal buttress plinths, tall recessed factory windows, and twin 6x6m
       South drive-in portals with yellow-black hazard jambs and chamfered haunches.
     - Non-cubic 0/16 seamless FramedBlocks sloped rusted sheet-metal gable roof
       crowned by a raised Clerestory Skylight Monitor + 3 rooftop exhaust cowls.
     - Overhead yellow-ochre/rusted steel bridge gantry crane spanning the double-height
       sorting nave on corbelled runway beams, complete with suspended operator cab,
       central hoist trolley, and vertical raidpack:bunker_cable hoist cables over a
       staged cargo container.
     - Monolithic FramedBlocks haunched concrete girders & continuous raidpack:bunker_cable
       power trays dropping into grounded electrical switchgear.
  2. 2F Mezzanine Control Gallery & NE Brutalist Dispatch Control Tower (Y=73..94):
     - Walkable 2-wide stone_brick_stairs climbing from 1F to the 2F mezzanine overlook
       (iron_bars railings) and interior tower stairs up to the 3F cantilevered
       panoramic glass observation cabin with perimeter catwalk and rooftop radio mast.
  3. Cantilevered External West Loading Canopy, Dock & Soviet Freight Flatcar:
     - Elevated concrete loading dock (Y=73) with end stairs, rubber bumper tires,
       slanted FramedBlocks sheet-metal canopy roof on tapered corbels, and an embedded
       N-S rail spur holding a bespoke rusted 4-axle Soviet freight flatcar with cargo.
  4. Southern Brick Boiler & Transformer Annex + Smokestack + Overhead Pipe Bridge:
     - Cohesive red-brick & concrete utility wing (X[-4059..-4048], Z[2009..2022]) with
       pitched FramedBlocks steel roof, tapered banded red-brick smokestack chimney
       rising to Y=90 with iron climbing ladder, and an overhead steel pipe-and-cable
       bridge spanning to the Main Hall with 4m vehicle clearance.
  5. Authentic 3D Soviet PO-2 Perimeter Fence, KPP Gate Booth & Weathered Courtyard:
     - Volumetric sovitwallbot/sovitwalltop + sfz_tiesiwang barbed wire + beveled
       stone_bricks piers framing North/East/SE/West flanks with wide West & South
       vehicle gates, KPP weighbridge booth, concrete roadblocks, weathered yard
       paving, and ~56 grounded role-linked ZCraft props (interior, dock, boiler,
       dispatch, flatcar, perimeter, and lived-in floor debris).
     - Strictly preserves all 5 existing trees (SW & SE hills) and both upgraded
       rounded FramedBlocks Soviet trucks in the south yard (Z=2010..2021).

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
import hashlib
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
EDIT_X0, EDIT_X1 = -4074, -3994
EDIT_Y0, EDIT_Y1 = 68, 96
EDIT_Z0, EDIT_Z1 = 1970, 2024

# Preserved upgraded FramedBlocks Soviet trucks in the southern yard
TRUCK_1 = (-4044, -4041, 73, 77, 2010, 2021)
TRUCK_2 = (-4037, -4034, 73, 77, 2010, 2021)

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


class NorthStationPlan:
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
        if in_box(pos, TRUCK_1) or in_box(pos, TRUCK_2):
            return True
        on = self.orig_name(pos)
        if ("_log" in on or "_leaves" in on) and (
            (pos[0] <= -4064 and pos[2] >= 2000) or (pos[0] >= -4010 and pos[2] >= 2011)
        ):
            return True
        return False

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        x, y, z = pos
        assert EDIT_X0 <= x <= EDIT_X1 and EDIT_Y0 <= y <= EDIT_Y1 and EDIT_Z0 <= z <= EDIT_Z1, (
            f"Out of strict North Station edit bounds: {pos}"
        )
        assert not self.is_preserved(pos), f"Refusing to overwrite preserved truck/tree at {pos}"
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

        # Check bounds and that all occupied 3D cells are free air/plants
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

        # Strictly require a full solid block at py - 1 under EVERY base cell (dy == 0)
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
    # PHASE 0: CLEAN DEMOLITION OF OLD SKELETON, CAGE & ORPHAN PROXIES
    # =========================================================================
    def clear_old_structures(self):
        clear_zones = [
            # Main boring concrete skeleton, old ruins & wooden salvage shed
            (-4056, -3995, 73, 92, 1971, 2008),
            # Old SW barred utility box & southern yard scraps (strictly skips TRUCK_1 & TRUCK_2)
            (-4060, -4047, 73, 82, 2009, 2023),
            # Old KPP zone & west stone curb clutter
            (-4063, -4057, 73, 80, 1991, 2001),
            # Stray curbs / ruins along west turnaround inside gate
            (-4073, -4057, 73, 76, 1981, 1991),
            # Stray South-East old slabs around Z=2009..2012
            (-4047, -3995, 73, 78, 2009, 2022),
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
                        # Preserve natural hillsides (dirt/grass/soil FramedBlocks) above Y=72 outside buildings
                        if n in SOIL:
                            continue
                        if n == FRAME:
                            be = self.view.entities.get(p)
                            camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                            if camo in SOIL:
                                continue
                        self.b(x, y, z, "air")
                        self.stats["cleared_old_blocks"] += 1

        # Remove any old southern apron loose ZCraft props (e.g. (-4039, 73, 2023)) so we place fresh role-linked ones
        for x in range(-4046, -4025):
            for z in range(2009, 2024):
                for y in range(73, 78):
                    p = (x, y, z)
                    if self.is_preserved(p):
                        continue
                    if self.orig_name(p).startswith("zcraft_decorations:"):
                        self.b(x, y, z, "air")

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
    # PHASE 1: SOLID SUB-SLAB & WEATHERED CONCRETE/GRAVEL COURTYARD PAVING
    # =========================================================================
    def build_ground_and_paving(self):
        def ensure_subgrade(x: int, z: int):
            for y in (70, 71):
                if self.cur_name((x, y, z)) in AIR | PLANTS:
                    self.b(x, y, z, "stone")

        # 1A. Main compound yard & building pads (X[-4056..-3995], Z[1971..2010])
        for x in range(-4056, -3994):
            for z in range(1971, 2011):
                ensure_subgrade(x, z)
                h = det_hash(x, z, 101)
                in_hall = (-4023 <= x <= -3999 and 1977 <= z <= 2001)
                in_tower = (-4006 <= x <= -3998 and 1975 <= z <= 1983)
                in_rail_bed = (-4036 <= x <= -4032 and 1971 <= z <= 2006)
                if in_hall:
                    # Smooth Soviet concrete sorting hall floor + oil-stained working crane aisle
                    if -4015 <= x <= -4008 and 1984 <= z <= 1998 and h < 0.42:
                        mat = "clay" if h < 0.28 else "netherrack"
                    elif h < 0.72:
                        mat = "smooth_stone"
                    else:
                        mat = "stone"
                elif in_tower:
                    mat = "stone"
                elif in_rail_bed:
                    # Rail spur ballast & spruce timber cross-sleepers every 2 blocks!
                    if z % 2 == 0 and -4035 <= x <= -4033:
                        mat = "spruce_wood"
                    else:
                        mat = "gravel" if h < 0.75 else "cobblestone"
                else:
                    # Broad weathered Soviet concrete courtyard with natural cracks (no checkerboard!)
                    edge_strip = (x <= -4055 or x >= -3996 or z <= 1972 or z >= 2009)
                    crack = (
                        (z == 1985 and -4054 <= x <= -4038)
                        or (z == 2003 and -4048 <= x <= -4018)
                        or (x == -4045 and 1982 <= z <= 2006)
                        or (x == -4026 and 2002 <= z <= 2009)
                    )
                    if edge_strip:
                        mat = "gravel" if h < 0.65 else "coarse_dirt"
                    elif crack:
                        mat = "cobblestone" if h < 0.6 else "gravel"
                    elif h < 0.62:
                        mat = "andesite"
                    elif h < 0.88:
                        mat = "stone"
                    else:
                        mat = "cobblestone"
                if mat == "spruce_wood":
                    self.b(x, 72, z, "spruce_wood", axis="x")
                else:
                    self.b(x, 72, z, mat)
                if self.cur_name((x, 73, z)) in PLANTS:
                    self.b(x, 73, z, "air")

        # 1B. Southern yard around preserved trucks + Boiler Annex footprint (X[-4059..-4014], Z[2009..2023])
        for x in range(-4059, -4013):
            for z in range(2009, 2024):
                ensure_subgrade(x, z)
                h = det_hash(x, z, 202)
                in_boiler = (-4059 <= x <= -4048 and 2009 <= z <= 2022)
                under_trucks = (
                    (-4044 <= x <= -4041 and 2010 <= z <= 2021)
                    or (-4037 <= x <= -4034 and 2010 <= z <= 2021)
                )
                if in_boiler:
                    mat = "clay" if (-4055 <= x <= -4051 and 2013 <= z <= 2017 and h < 0.45) else (
                        "smooth_stone" if h < 0.7 else "andesite"
                    )
                elif under_trucks:
                    # Oil-stained dark concrete under the two parked Soviet trucks
                    mat = "clay" if h < 0.55 else ("andesite" if h < 0.85 else "netherrack")
                elif z >= 2022 or x >= -4016:
                    # Soft gravel/coarse_dirt shoulder blending seamlessly to south Y=72 grass
                    mat = "gravel" if h < 0.62 else "coarse_dirt"
                else:
                    mat = "andesite" if h < 0.65 else ("stone" if h < 0.88 else "cobblestone")
                self.b(x, 72, z, mat)
                if not self.is_preserved((x, 73, z)) and self.cur_name((x, 73, z)) in PLANTS:
                    self.b(x, 73, z, "air")

        # 1C. KPP Gate Booth footprint & West approach road connection (X[-4073..-4057], Z[1982..1999])
        for x in range(-4073, -4056):
            for z in range(1982, 2000):
                if z >= 1991 and x <= -4064:
                    continue  # Respect existing SW terrain slope & trees!
                ensure_subgrade(x, z)
                h = det_hash(x, z, 303)
                in_kpp = (-4062 <= x <= -4057 and 1993 <= z <= 1999)
                if in_kpp:
                    mat = "smooth_stone" if h < 0.7 else "stone"
                elif 1983 <= z <= 1989:
                    mat = "stone" if h < 0.62 else ("andesite" if h < 0.86 else "cobblestone")
                else:
                    mat = "gravel" if h < 0.65 else "coarse_dirt"
                self.b(x, 72, z, mat)
                if self.cur_name((x, 73, z)) in PLANTS:
                    self.b(x, 73, z, "air")
        # Low beveled FramedBlocks concrete curbs framing the West entry road
        for x in range(-4072, -4057):
            self.put_collapsible((x, 73, 1982), "stone_bricks", "up", (6, 6, 6, 6))
            if x <= -4064:
                self.put_collapsible((x, 73, 1990), "stone_bricks", "up", (6, 6, 6, 6))

        # 1D. Soft gravel shoulder along North (Z=1970) & East (X=-3994) perimeter fence exterior (matching Y=72)
        for x in range(-4056, -3994):
            if self.orig_name((x, 72, 1970)) in SOIL:
                self.b(x, 72, 1970, "gravel" if det_hash(x, 1970, 404) < 0.55 else "coarse_dirt")
                if self.cur_name((x, 73, 1970)) in PLANTS:
                    self.b(x, 73, 1970, "air")
        for z in range(1971, 2011):
            if self.orig_name((-3994, 72, z)) in SOIL:
                self.b(-3994, 72, z, "gravel" if det_hash(-3994, z, 405) < 0.55 else "coarse_dirt")
                if self.cur_name((-3994, 73, z)) in PLANTS:
                    self.b(-3994, 73, z, "air")

        self.features.append("Weathered concrete/gravel courtyard paving, oil-stained work bays, zero-cliff Y=72 blending")

    # =========================================================================
    # PHASE 2: MAIN HEAVY FREIGHT & SORTING HALL (X[-4023..-3999], Z[1977..2001])
    # =========================================================================
    def build_main_hall(self):
        x0, x1 = -4023, -3999
        z0, z1 = 1977, 2001
        pilaster_z = {1977, 1983, 1989, 1995, 2001}
        pilaster_x_n = {-4023, -4017, -4011, -4005, -3999}
        pilaster_x_s = {-4023, -4021, -4014, -4013, -4012, -4005, -3999}

        # 2A. Perimeter Masonry Walls & Ribbed Concrete Pilasters (Y=73..81)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x not in (x0, x1) and z not in (z0, z1):
                    continue
                is_pilaster = (
                    (x in (x0, x1) and z in pilaster_z)
                    or (z == z0 and x in pilaster_x_n)
                    or (z == z1 and x in pilaster_x_s)
                )
                for y in range(73, 82):
                    if y == 81:
                        mat = "quartz_block" if is_pilaster else "stone"
                    elif is_pilaster:
                        mat = "stone_bricks" if y == 73 else "gray_wool"
                    elif y == 73:
                        mat = "magenta_wool" if (x + z) % 3 != 0 else "andesite"
                    else:
                        # Aged Soviet red brickwork with damp lower weathering near corners
                        damp = (y == 74 and det_hash(x, z, y) < 0.28)
                        mat = "cracked_stone_bricks" if damp else "bricks"
                    self.b(x, y, z, mat)

        # 2B. Twin Monumental South Drive-In Freight Portals (Z=2001) + Hazard Jambs + Chamfered Haunches
        for px0, px1 in ((-4020, -4015), (-4011, -4006)):
            self.fill(px0, px1, 73, 78, z1, z1, "air")
            # Heavy steel lintel beam across Y=79
            for x in range(px0 - 1, px1 + 2):
                self.b(x, 79, z1, "black_concrete")
            # Chamfered FramedBlocks concrete portal haunches at Y=78 (seamless 0/16 transition)
            self.put_collapsible((px0, 78, z1), "gray_wool", "down", (16, 16, 6, 6))
            self.put_collapsible((px1, 78, z1), "gray_wool", "down", (6, 6, 16, 16))
        # Yellow-black Soviet hazard striping on all 4 drive-in portal jambs (Y=73..75)
        for jx in (-4021, -4014, -4012, -4005):
            for y in (73, 74, 75):
                self.b(jx, y, z1, "emerald_ore")

        # 2C. West Loading Dock Portal (X=-4023, Z=1987..1991, Y=74..77, opens to Y=73 dock!)
        self.fill(x0, x0, 74, 77, 1987, 1991, "air")
        self.fill(x0, x0, 73, 73, 1987, 1991, "stone")  # Flush with elevated Y=73 loading platform!
        for z in range(1986, 1993):
            self.b(x0, 78, z, "black_concrete")
        self.put_collapsible((x0, 77, 1987), "gray_wool", "down", (6, 16, 16, 6))
        self.put_collapsible((x0, 77, 1991), "gray_wool", "down", (16, 6, 6, 16))
        for jz in (1986, 1992):
            for y in (74, 75):
                self.b(x0, y, jz, "emerald_ore")

        # 2D. North Service Portal (Z=1977, X=-4016..-4012, Y=73..77)
        self.fill(-4016, -4012, 73, 77, z0, z0, "air")
        for x in range(-4017, -4011):
            self.b(x, 78, z0, "black_concrete")
        self.put_collapsible((-4016, 77, z0), "gray_wool", "down", (16, 16, 6, 6))
        self.put_collapsible((-4012, 77, z0), "gray_wool", "down", (6, 6, 16, 16))

        # 2E. Tall Recessed Industrial Factory Window Bays (glass_pane + iron_bars mullions + weathered breaks)
        # West facade: tall vertical window bay near SW corner (Z=1996..1999, Y=74..80) + upper clerestory bays above canopy (Y=79..80)
        for z in range(1996, 2000):
            self.b(x0, 73, z, "stone")
            for y in range(74, 81):
                if y == 77:
                    self.b(x0, y, z, "black_concrete")  # Horizontal transom bar
                elif z == 1998 and y in (75, 79):
                    self.b(x0, y, z, "air")  # Weathered broken pane
                else:
                    self.put_pane(x0, y, z, "z", "iron_bars" if z == 1997 else "glass_pane")
        for wz0, wz1 in ((1978, 1982), (1984, 1988), (1990, 1994)):
            for z in range(wz0, wz1 + 1):
                for y in (79, 80):
                    if z == wz0 + 2 and y == 79 and wz0 == 1984:
                        self.b(x0, y, z, "air")
                    else:
                        self.put_pane(x0, y, z, "z", "iron_bars" if (z - wz0) == 2 else "glass_pane")

        # East facade: tall industrial factory windows in south & mid bays (clear of NE tower at Z<=1983!)
        for ez0, ez1 in ((1985, 1988), (1990, 1994), (1996, 1999)):
            for z in range(ez0, ez1 + 1):
                self.b(x1, 74, z, "stone")
                for y in range(75, 81):
                    if y == 78:
                        self.b(x1, y, z, "black_concrete")
                    elif z == ez0 + 1 and y == 76 and ez0 == 1990:
                        self.b(x1, y, z, "air")
                    else:
                        self.put_pane(x1, y, z, "z", "iron_bars" if (z - ez0) == 2 else "glass_pane")

        # North facade: industrial window bay in NW bay (X=-4022..-4018, Y=75..80)
        for x in range(-4022, -4017):
            self.b(x, 74, z0, "stone")
            for y in range(75, 80):
                if y == 77:
                    self.b(x, y, z0, "black_concrete")
                else:
                    self.put_pane(x, y, z0, "x", "iron_bars" if x == -4020 else "glass_pane")

        # 2F. Monumental Battered FramedBlocks Concrete Buttress Plinths (SW, SE, NW corners + South portal flanks)
        buttress_specs = [
            # SW corner heavy battered buttress (faces west & south, just like the concept art!)
            (-4024, 2001, "west"), (-4024, 2000, "west"), (-4023, 2002, "south"), (-4022, 2002, "south"),
            # SE corner heavy battered buttress
            (-3998, 2001, "east"), (-3998, 2000, "east"), (-3999, 2002, "south"), (-4000, 2002, "south"),
            # NW corner buttress
            (-4024, 1977, "west"), (-4023, 1976, "north"),
            # Central South pier battered base
            (-4013, 2002, "south"),
        ]
        for bx, bz, face in buttress_specs:
            # Smooth continuous 4-block vertical taper: 16->12 (Y73), 12->8 (Y74), 8->4 (Y75), 4->0 (Y76)
            for y, (top_d, bot_d) in ((73, (12, 16)), (74, (8, 12)), (75, (4, 8)), (76, (1, 4))):
                mat = "stone_bricks" if y == 73 else "gray_wool"
                self.put_collapsible((bx, y, bz), mat, face, (top_d, bot_d, bot_d, top_d))

        # 2G. Non-Cubic Sloped Rusted Sheet-Metal Gable Roof (0/16 seamless!) + Raised Clerestory Monitor
        # Exact slope profile from X=-4024 (eave) to X=-4011 (ridge) and mirrored to X=-3998:
        # Each entry: x -> (solid_under_y_or_None, framed_y, (d_west, d_east))
        west_slope = {
            -4024: (None, 82, (2, 7)),
            -4023: (None, 82, (7, 12)),
            -4022: (None, 82, (12, 16)),
            -4021: (82, 83, (0, 5)),
            -4020: (82, 83, (5, 11)),
            -4019: (82, 83, (11, 16)),
            -4018: (83, 84, (0, 5)),
            -4017: (83, 84, (5, 11)),
            -4016: (83, 84, (11, 16)),
        }
        east_slope = {
            -4006: (83, 84, (16, 11)),
            -4005: (83, 84, (11, 5)),
            -4004: (83, 84, (5, 0)),
            -4003: (82, 83, (16, 11)),
            -4002: (82, 83, (11, 5)),
            -4001: (82, 83, (5, 0)),
            -4000: (None, 82, (16, 12)),
            -3999: (None, 82, (12, 7)),
            -3998: (None, 82, (7, 2)),
        }
        center_gable_slope = {
            -4015: (84, 85, (0, 4)),
            -4014: (84, 85, (4, 8)),
            -4013: (84, 85, (8, 12)),
            -4012: (84, 85, (12, 15)),
            -4011: (84, 85, (15, 15)),
            -4010: (84, 85, (15, 12)),
            -4009: (84, 85, (12, 8)),
            -4008: (84, 85, (8, 4)),
            -4007: (84, 85, (4, 0)),
        }

        def roof_mat(x: int, z: int) -> str:
            if x in (-4024, -3998, -4011):
                return "cyan_terracotta"
            h = det_hash(x, z, 707)
            return "brown_wool" if h < 0.35 else "nether_bricks"

        # Fill South (Z=2001) & North (Z=1977) triangular brick gable walls cleanly up under the roof planes
        all_slope = {**west_slope, **center_gable_slope, **east_slope}
        for gz in (z0, z1):
            for x in range(x0, x1 + 1):
                if gz == z0 and x >= -4006:
                    continue  # NE Dispatch Tower occupies X[-4006..-3998], Z[1975..1983]
                solid_y, framed_y, _ = all_slope[x]
                top_brick = solid_y if solid_y is not None else (framed_y - 1)
                for y in range(82, top_brick + 1):
                    # Reinforced concrete gable tie-beam at Y=82 on pilasters, aged red brick infill
                    mat = "gray_wool" if (y == 82 and x in (x0, x1, -4014, -4012)) else "bricks"
                    self.b(x, y, gz, mat)

        # Place sloped roof sheets along entire length Z=1976..2002 (1-block gable overhangs!)
        for z in range(z0 - 1, z1 + 2):
            in_monitor_z = (1980 <= z <= 1998)
            for x, (solid_y, framed_y, (dw, de)) in all_slope.items():
                # Skip NE Dispatch Control Tower shaft footprint
                if x >= -4006 and z <= 1983:
                    continue
                # Skip center zone where raised Clerestory Monitor pierces the roof
                if in_monitor_z and -4015 <= x <= -4007:
                    continue
                if solid_y is not None and z0 <= z <= z1:
                    # Only put solid underside deck at gables or structural purlins so interior stays open & dramatic
                    if z in (z0, z1) or z in pilaster_z or solid_y == framed_y - 1:
                        self.b(x, solid_y, z, "gray_wool" if z in (z0, z1) else "cyan_terracotta")
                self.put_collapsible((x, framed_y, z), roof_mat(x, z), "up", (dw, dw, de, de))

        # 2H. Raised Clerestory Skylight Monitor (X[-4015..-4007], Z[1980..1998], Y=85..90)
        mx0, mx1, mz0, mz1 = -4015, -4007, 1980, 1998
        for z in range(mz0, mz1 + 1):
            for x in (mx0, mx1):
                if x >= -4006 and z <= 1983:
                    continue
                is_post = z in (1980, 1986, 1992, 1998)
                self.b(x, 85, z, "black_concrete" if is_post else "stone")
                if is_post:
                    self.b(x, 86, z, "black_concrete")
                elif z in (1983, 1995) and x == mx0:
                    self.b(x, 86, z, "air")  # Occasional missing pane
                else:
                    self.put_pane(x, 86, z, "z", "iron_bars" if z % 3 == 0 else "glass_pane")
        # Monitor North & South end walls (Z=1980 & Z=1998)
        for z in (mz0, mz1):
            for x in range(mx0 + 1, mx1):
                self.b(x, 85, z, "cyan_terracotta")
                self.b(x, 86, z, "cyan_terracotta")
        # Monitor sloped sheet-metal roof (X[-4016..-4006], Z[1979..1999], overhanging 1 block)
        mon_slope = {
            -4016: (None, 87, (2, 6)),
            -4015: (None, 87, (6, 10)),
            -4014: (None, 87, (10, 14)),
            -4013: (None, 87, (14, 16)),
            -4012: (87, 88, (0, 4)),
            -4011: (87, 88, (4, 4)),
            -4010: (87, 88, (4, 0)),
            -4009: (None, 87, (16, 14)),
            -4008: (None, 87, (14, 10)),
            -4007: (None, 87, (10, 6)),
            -4006: (None, 87, (6, 2)),
        }
        for z in range(mz0 - 1, mz1 + 2):
            for x, (sy, fy, (dw, de)) in mon_slope.items():
                if x >= -4006 and z <= 1983:
                    continue
                if sy is not None and mz0 <= z <= mz1:
                    self.b(x, sy, z, "cyan_terracotta")
                mat = "cyan_terracotta" if x in (-4016, -4011, -4006) else (
                    "brown_wool" if det_hash(x, z, 709) < 0.35 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dw, dw, de, de))

        # 3 Rusted Steel Rooftop Exhaust Cowls along the Monitor Ridge
        for cz in (1983, 1989, 1995):
            self.b(-4011, 88, cz, "cyan_terracotta")
            self.b(-4011, 89, cz, "nether_bricks")
            self.put_collapsible((-4011, 90, cz), "cyan_terracotta", "up", (4, 4, 4, 4))

        # 2I. Interior Monolithic Haunched Concrete Ceiling Girders (Y=82 under roof slope)
        for gz in (1983, 1989, 1995):
            for gx in range(-4022, -4000):
                if gx >= -4006 and gz <= 1983:
                    continue
                if self.cur_name((gx, 82, gz)) not in AIR:
                    continue
                if gx == -4022:
                    depths = (16, 16, 8, 8)
                elif gx == -4000:
                    depths = (8, 8, 16, 16)
                else:
                    depths = (8, 8, 8, 8)
                self.put_collapsible((gx, 82, gz), "gray_wool", "down", depths)

        # 2J. Iconic Overhead Yellow-Ochre/Rusted Steel Bridge Gantry Crane (Y=78..81)
        # Longitudinal steel crane runway beams along West (X=-4022) & East (X=-4000) walls at Y=79
        for z in range(1984, 2001):
            for cx, corbel_face in ((-4022, "east"), (-4000, "west")):
                if cx == -4000 and z <= 1983:
                    continue
                self.b(cx, 79, z, "black_concrete" if z % 2 == 0 else "redstone_ore")
                if z in pilaster_z:
                    # Tapered FramedBlocks concrete runway bracket corbel at Y=78
                    self.put_collapsible((cx, 78, z), "gray_wool", corbel_face, (16, 4, 4, 16))
        # Twin Yellow-Ochre Bridge Girders spanning E-W across the nave at Z=1989 & Z=1991, Y=80..81
        for x in range(-4022, -3999):
            for gz in (1989, 1991):
                if x in (-4022, -4000):
                    # End-truck carriage resting directly on runway rail at Y=79
                    self.b(x, 80, gz, "black_concrete")
                    self.put_collapsible((x, 81, gz), "yellow_terracotta", "up", (10, 10, 10, 10))
                else:
                    mat = "light_gray_glazed_terracotta" if x in (-4021, -4001) else (
                        "brown_wool" if det_hash(x, gz, 811) < 0.22 else "yellow_terracotta"
                    )
                    self.b(x, 80, gz, mat)
                    self.put_collapsible((x, 81, gz), "yellow_terracotta", "up", (6, 6, 6, 6))
            # Maintenance catwalk walkway & iron handrail along north side of bridge (Z=1988)
            if -4021 <= x <= -4001:
                self.put_collapsible((x, 80, 1988), "orange_concrete", "up", (4, 4, 4, 4))
                self.put_rail_bar(x, 81, 1988, e=(x < -4001), w=(x > -4021))
        # Suspended Crane Operator Cab near East end (X[-4005..-4003], Z[1989..1990], Y=78..79)
        for x in range(-4005, -4002):
            for z in (1989, 1990):
                self.put_collapsible((x, 78, z), "yellow_terracotta", "up", (5, 5, 5, 5))
                if x in (-4005, -4003):
                    self.put_pane(x, 79, z, "z", "glass_pane")
                elif z == 1990:
                    self.put_pane(x, 79, z, "x", "glass_pane")
        # Central Steel Hoist Trolley + Vertical raidpack:bunker_cable Hoist Drop + Spreader Beam
        for x in (-4013, -4012, -4011):
            self.b(x, 80, 1990, "black_concrete")
            self.put_collapsible((x, 79, 1990), "redstone_ore", "down", (10, 10, 10, 10))
        for hx in (-4013, -4011):
            for hy in (77, 78):
                self.put_cable((hx, hy, 1990), axis="y", mount="ceiling")
        # Lifted steel spreader beam hovering cleanly at Y=76 above staged cargo container below!
        for x in (-4013, -4012, -4011):
            self.put_collapsible((x, 76, 1990), "black_concrete", "up", (6, 6, 6, 6))

        self.features.append("Main Freight Hall: brick-concrete pilasters, battered buttresses, 0/16 sloped roof + clerestory monitor + overhead gantry crane")

    # =========================================================================
    # PHASE 3: 2F MEZZANINE GALLERY & NE BRUTALIST DISPATCH CONTROL TOWER
    # =========================================================================
    def build_mezzanine_and_tower(self):
        # 3A. 2F Interior Mezzanine Gallery (floor at Y=77, walkable at Y=78..81)
        # North gallery deck (X[-4022..-4007], Z[1978..1982]) + East overlook catwalk (X[-4004..-4000], Z[1984..1994])
        for x in range(-4022, -4006):
            for z in range(1978, 1983):
                self.b(x, 77, z, "stone" if z == 1982 else "smooth_stone")
        # Monolithic haunched concrete ceiling girder under mezzanine front edge (Z=1982, Y=76)
        for x in range(-4022, -4006):
            if x == -4022:
                d = (16, 16, 8, 8)
            elif x == -4007:
                d = (8, 8, 16, 16)
            else:
                d = (8, 8, 8, 8)
            self.put_collapsible((x, 76, 1982), "gray_wool", "down", d)
        # Continuous ceiling-mounted raidpack:bunker_cable power tray under mezzanine (Z=1980, Y=76)
        for x in range(-4021, -4006):
            self.put_cable((x, 76, 1980), axis="x", mount="ceiling")
        # Vertical power riser dropping down West wall (-4022, 73..76, 1980) to grounded switchgear
        for y in (73, 74, 75):
            self.put_cable((-4022, y, 1980), axis="y", mount="wall_west")

        # Mezzanine front safety railing along Z=1982 (leaving stair arrival gap X=-4021..-4020 open!)
        for x in range(-4019, -4006):
            self.put_rail_bar(x, 78, 1982, e=(x < -4007), w=(x > -4019))

        # East Overlook Catwalk (X[-4004..-4000], Z[1984..1994], floor Y=77, handrail X=-4004)
        for x in range(-4004, -3999):
            for z in range(1984, 1995):
                self.b(x, 77, z, "stone" if x == -4004 else "smooth_stone")
                if x == -4004:
                    self.put_rail_bar(x, 78, z, n=(z > 1984), s=(z < 1994))
        for x in range(-4003, -3999):
            self.put_rail_bar(x, 78, 1994, e=(x < -4000), w=(x > -4004))
        # Supporting concrete wall column under East catwalk corner (-4004, 73..76, 1994)
        for y in range(73, 77):
            self.b(-4004, y, 1994, "gray_wool")
        # Ceiling cable tray under East catwalk (X=-4002, Z=1984..1994, Y=76) + vertical drop to East switchgear
        for z in range(1984, 1995):
            self.put_cable((-4002, 76, z), axis="z", mount="ceiling")
        for y in (73, 74, 75):
            self.put_cable((-4000, y, 1992), axis="y", mount="wall_east")

        # 3B. Walkable 2-Wide Concrete Staircase #1 (1F Y=73 -> 2F Mezzanine Y=78)
        # Climbs North along West inner wall: X=-4021..-4020, Z=1987 (Y=73) .. Z=1983 (Y=77)
        for step in range(5):
            sy = 73 + step
            sz = 1987 - step
            for sx in (-4021, -4020):
                self.b(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
                for under_y in range(73, sy):
                    self.b(sx, under_y, sz, "stone")
                # Guarantee clear headroom (>=3 blocks above every tread!)
                for clr_y in range(sy + 1, sy + 4):
                    if self.cur_name((sx, clr_y, sz)) not in AIR:
                        self.b(sx, clr_y, sz, "air")
            # Outer safety rail post/bar at X=-4019
            self.put_rail_bar(-4019, sy, sz, n=(step < 4), s=(step > 0))
            if step >= 1:
                self.b(-4019, sy - 1, sz, "stone")

        # 3C. Tall Asymmetrical NE Brutalist Dispatch Control Tower (X[-4006..-3998], Z[1975..1983], Y=73..94)
        tx0, tx1, tz0, tz1 = -4006, -3998, 1975, 1983
        # Clear tower interior completely first
        self.fill(tx0 + 1, tx1 - 1, 73, 87, tz0 + 1, tz1 - 1, "air")
        # Tower concrete shaft walls (Y=73..83)
        for x in range(tx0, tx1 + 1):
            for z in range(tz0, tz1 + 1):
                if x not in (tx0, tx1) and z not in (tz0, tz1):
                    continue
                is_corner = (x in (tx0, tx1) and z in (tz0, tz1))
                for y in range(73, 84):
                    if is_corner:
                        mat = "stone_bricks" if y == 73 else "gray_wool"
                    elif y == 73:
                        mat = "magenta_wool"
                    elif y in (77, 83):
                        mat = "stone"  # Floor slab stringcourses
                    elif 78 <= y <= 81 and (x == tx0 or z == tz1):
                        mat = "quartz_block"
                    else:
                        mat = "quartz_block" if (y % 2 == 0) else "gray_wool"
                    self.b(x, y, z, mat)

        # Tower 1F Floor (Y=72 already stone) + 2F Floor (Y=77 purpur_block Soviet tiles) + 3F Deck (Y=83 smooth_stone)
        for x in range(tx0 + 1, tx1):
            for z in range(tz0 + 1, tz1):
                self.b(x, 77, z, "purpur_block")
                self.b(x, 83, z, "smooth_stone")

        # Tower Doorways:
        # 1F South doorway into Main Hall (Z=1983, X=-4003..-4002, Y=73..75)
        self.fill(-4003, -4002, 73, 75, tz1, tz1, "air")
        # 1F West doorway into Main Hall North bay (X=-4006, Z=1979..1980, Y=73..75)
        self.fill(tx0, tx0, 73, 75, 1979, 1980, "air")
        # 1F East exterior service entrance (X=-3998, Z=1979..1980, Y=73..75) + small sloped steel awning!
        self.fill(tx1, tx1, 73, 75, 1979, 1980, "air")
        for z in range(1978, 1982):
            self.put_collapsible((-3997, 76, z), "nether_bricks", "up", (7, 7, 3, 3))
        # 2F West doorway onto North Mezzanine Gallery (X=-4006, Z=1979..1980, Y=78..80)
        self.fill(tx0, tx0, 78, 80, 1979, 1980, "air")
        # 2F South doorway onto East Overlook Catwalk (Z=1983, X=-4003..-4002, Y=78..80)
        self.fill(-4003, -4002, 78, 80, tz1, tz1, "air")

        # Tower Shaft Small Industrial Windows (East & North faces on 1F & 2F)
        for wy in (75, 79, 80):
            for wz in (1977, 1981):
                self.put_pane(tx1, wy, wz, "z", "glass_pane")
            for wx in (-4003, -4001):
                self.put_pane(wx, wy, tz0, "x", "glass_pane")

        # Walkable Interior Staircase #2 (2F Y=78 -> 3F Dispatch Observation Deck Y=84)
        # Climbs East along Tower North inner wall (Z=1976, X=-4005..X=-4000, Y=78..83)
        # Carve stairwell ceiling opening in Y=83 floor slab along Z=1976, X=-4005..-4000
        self.fill(-4005, -4000, 83, 83, 1976, 1976, "air")
        for step in range(6):
            sx = -4005 + step
            sy = 78 + step
            self.b(sx, sy, 1976, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            if step >= 1:
                self.b(sx, sy - 1, 1976, "stone")
            # Clear headroom above stairs
            for clr_y in range(sy + 1, min(87, sy + 4)):
                self.b(sx, clr_y, 1976, "air")
        # Solid landing at top of stairs (-3999, 83, 1976) + safety rail on 3F stairwell edge (Z=1977, X=-4005..-4000)
        self.b(-3999, 83, 1976, "smooth_stone")
        for x in range(-4005, -4000):
            self.put_rail_bar(x, 84, 1977, e=(x < -4001), w=(x > -4005))

        # 3D. 3F Cantilevered Panoramic Observation Cabin (Y=84..88) + Exterior Catwalk + Radio Mast
        # Cantilevered deck at Y=83 extending 1 block beyond tower shaft on all 4 sides: X[-4007..-3997], Z[1974..1984]
        for x in range(tx0 - 1, tx1 + 2):
            for z in range(tz0 - 1, tz1 + 2):
                on_rim = (x in (tx0 - 1, tx1 + 1) or z in (tz0 - 1, tz1 + 1))
                if on_rim:
                    # Tapered FramedBlocks concrete cantilever slab & perimeter iron catwalk handrail!
                    self.put_collapsible((x, 83, z), "stone", "down", (10, 10, 10, 10))
                    n_conn = (z > tz0 - 1 and x in (tx0 - 1, tx1 + 1))
                    s_conn = (z < tz1 + 1 and x in (tx0 - 1, tx1 + 1))
                    e_conn = (x < tx1 + 1 and z in (tz0 - 1, tz1 + 1))
                    w_conn = (x > tx0 - 1 and z in (tz0 - 1, tz1 + 1))
                    self.put_rail_bar(x, 84, z, n=n_conn, s=s_conn, e=e_conn, w=w_conn)

        # Observation Cabin Walls (X[-4006..-3998], Z[1975..1983], Y=84..87)
        for x in range(tx0, tx1 + 1):
            for z in range(tz0, tz1 + 1):
                if x not in (tx0, tx1) and z not in (tz0, tz1):
                    continue
                is_corner = (x in (tx0, tx1) and z in (tz0, tz1))
                # Solid waist wall at Y=84 (with console panels inside!), panoramic glass at Y=85..86, fascia at Y=87
                if is_corner:
                    for y in range(84, 88):
                        self.b(x, y, z, "black_concrete" if y in (85, 86) else "gray_wool")
                else:
                    self.b(x, 84, z, "gray_wool")
                    axis = "x" if z in (tz0, tz1) else "z"
                    for y in (85, 86):
                        # Occasional weathered broken pane on SW observation window
                        if x == -4004 and z == tz1 and y == 85:
                            self.b(x, y, z, "air")
                        else:
                            self.put_pane(x, y, z, axis, "iron_bars" if (x + z) % 3 == 0 else "glass_pane")
                    self.b(x, 87, z, "cyan_terracotta")

        # Built-in Soviet Dispatch Control Console along South Observation Window (Z=1982, X=-4004..-4001, Y=84)
        for cx in (-4004, -4003, -4002):
            self.b(cx, 84, 1982, "orange_glazed_terracotta", facing="north")

        # Sloped FramedBlocks Concrete & Rusted-Metal Overhanging Tower Roof (X[-4007..-3997], Z[1974..1984], Y=88)
        for x in range(tx0 - 1, tx1 + 2):
            for z in range(tz0 - 1, tz1 + 2):
                on_rim = (x in (tx0 - 1, tx1 + 1) or z in (tz0 - 1, tz1 + 1))
                self.b(x, 87, z, "stone" if not on_rim else "cyan_terracotta")
                if on_rim:
                    self.put_collapsible((x, 88, z), "cyan_terracotta", "up", (3, 3, 3, 3))
                else:
                    self.put_collapsible((x, 88, z), "nether_bricks", "up", (6, 6, 6, 6))

        # Tall Soviet Steel Lattice Radio Antenna Mast on Tower Roof (X=-4002, Z=1979, Y=89..94)
        self.b(-4002, 88, 1979, "black_concrete")
        for y in range(89, 95):
            self.put_rail_bar(-4002, y, 1979, n=(y == 91), s=(y == 91), e=(y in (91, 93)), w=(y in (91, 93)))
        for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            self.put_rail_bar(-4002 + dx, 91, 1979 + dz, n=(dz == 1), s=(dz == -1), e=(dx == -1), w=(dx == 1))
        # External armored raidpack:bunker_cable bundles running down the South & West shaft of the Dispatch Tower
        for y in range(78, 84):
            self.put_cable((-4001, y, 1984), axis="y", mount="wall_north")
        for y in range(89, 93):
            self.put_cable((-4001, y, 1979), axis="y", mount="wall_west")

        self.features.append("2F Mezzanine Control Gallery + walkable 2-wide stairs + NE Brutalist Dispatch Control Tower (Y=94 radio mast)")

    # =========================================================================
    # PHASE 4: CANTILEVERED WEST LOADING CANOPY, DOCK & SOVIET FREIGHT FLATCAR
    # =========================================================================
    def build_loading_canopy_and_flatcar(self):
        # 4A. Elevated Concrete Loading Platform / Dock (X[-4030..-4024], Z[1978..2000], Y=73)
        for x in range(-4030, -4023):
            for z in range(1978, 2001):
                mat = "chiseled_stone_bricks" if x == -4030 else (
                    "smooth_stone" if det_hash(x, z, 515) < 0.72 else "andesite"
                )
                self.b(x, 73, z, mat)
        # Walkable concrete dock end-stairs (South Z=2001 & North Z=1977, 3 blocks wide)
        for sx in (-4028, -4027, -4026):
            self.b(sx, 73, 2001, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            self.b(sx, 73, 1977, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
        # Black rubber dock bumpers along West platform face (X=-4031, Y=73)
        for bz in (1980, 1984, 1988, 1992, 1996, 1999):
            self.put_collapsible((-4031, 73, bz), "black_concrete", "west", (6, 6, 6, 6))

        # 4B. Cantilevered Slanted Corrugated Sheet-Metal Canopy (X[-4032..-4024], Z[1978..2000], Y=77..79)
        canopy_cols = (1980, 1986, 1992, 1998)
        for cz in canopy_cols:
            # Heavy steel-and-concrete stanchion on dock edge (X=-4030, Y=74..76) + tapered corbel on Hall wall!
            self.b(-4030, 74, cz, "black_concrete")
            self.b(-4030, 75, cz, "gray_wool")
            self.b(-4030, 76, cz, "black_concrete")
            # Tapered FramedBlocks concrete wall bracket at X=-4024, Y=76..77
            self.put_collapsible((-4024, 76, cz), "gray_wool", "west", (16, 2, 2, 16))
            self.put_collapsible((-4024, 77, cz), "gray_wool", "west", (16, 10, 10, 16))
            # Underside steel purlin beam spanning X=-4029..-4025 at Y=77
            for px in range(-4029, -4024):
                self.put_collapsible((px, 77, cz), "cyan_terracotta", "down", (6, 6, 6, 6))

        # Sloped FramedBlocks sheet-metal canopy roof planes (0/16 seamless!)
        canopy_slope = {
            -4032: (None, 77, (2, 6)),
            -4031: (None, 77, (6, 12)),
            -4030: (None, 77, (12, 16)),
            -4029: (None, 78, (0, 4)),
            -4028: (None, 78, (4, 8)),
            -4027: (None, 78, (8, 12)),
            -4026: (None, 78, (12, 16)),
            -4025: (78, 79, (0, 4)),
            -4024: (78, 79, (4, 8)),
        }
        for z in range(1978, 2001):
            for x, (sy, fy, (dw, de)) in canopy_slope.items():
                if sy is not None and z in canopy_cols:
                    self.b(x, sy, z, "cyan_terracotta")
                mat = "cyan_terracotta" if x in (-4032, -4024) else (
                    "brown_wool" if det_hash(x, z, 520) < 0.35 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dw, dw, de, de))
        # Under-canopy wall-mounted raidpack:bunker_cable conduit running along West Hall facade (Y=78 against solid lintel/wall!)
        for z in range(1979, 2000):
            if z not in canopy_cols:
                self.put_cable((-4024, 78, z), axis="z", mount="wall_east")

        # 4C. Embedded N-S Rail Spur & Bespoke Rusted 4-Axle Soviet Freight Flatcar (X[-4036..-4032], Z[1971..2006])
        for z in range(1971, 2007):
            # Twin parallel steel rails at X=-4035 & X=-4033 (skip directly beneath flatcar bogies)
            if not (1982 <= z <= 1996):
                self.b(-4035, 73, z, "rail", shape="north_south", waterlogged="false")
                self.b(-4033, 73, z, "rail", shape="north_south", waterlogged="false")

        # Rusted Soviet 4-Axle Freight Flatcar parked cleanly alongside the loading dock (Z=1982..1996)
        # Bogie wheel trucks at Z=1984..1986 & Z=1992..1994
        for z in (1984, 1986, 1992, 1994):
            self.b(-4035, 73, z, "black_concrete")
            self.b(-4033, 73, z, "black_concrete")
            self.put_rail_bar(-4034, 73, z, e=True, w=True)
        for z in (1985, 1993):
            self.put_collapsible((-4035, 73, z), "nether_bricks", "up", (10, 10, 10, 10))
            self.put_collapsible((-4033, 73, z), "nether_bricks", "up", (10, 10, 10, 10))
            self.b(-4034, 73, z, "black_concrete")
        # Steel buffer beams & couplers at North (Z=1982) & South (Z=1996) ends
        for ez in (1982, 1996):
            for x in (-4035, -4034, -4033):
                self.put_collapsible((x, 74, ez), "nether_bricks", "down", (8, 8, 8, 8))
            self.b(-4034, 73, ez, "black_concrete")
        # Solid timber flatbed deck (Y=74, X[-4035..-4033], Z[1983..1995]) — supports grounded cargo props at Y=75!
        for z in range(1983, 1996):
            for x in (-4035, -4034, -4033):
                self.b(x, 74, z, "spruce_wood", axis="z")
            # Low rusted steel drop-side board along outer West rail (X=-4036, Y=74)
            self.put_collapsible((-4036, 74, z), "brown_wool" if z % 3 == 0 else "nether_bricks", "west", (5, 5, 5, 5))
        # Short vertical wooden end-stanchion bulkhead at North end of flatcar (Z=1983, Y=75)
        for x in (-4035, -4034, -4033):
            self.put_collapsible((x, 75, 1983), "nether_bricks", "up", (12, 12, 12, 12))

        self.features.append("Cantilevered sloped West loading canopy, elevated dock + stairs, embedded rail spur & rusted Soviet 4-axle freight flatcar")

    # =========================================================================
    # PHASE 5: SOUTHERN BRICK BOILER & TRANSFORMER ANNEX + SMOKESTACK + PIPE BRIDGE
    # =========================================================================
    def build_boiler_annex_and_pipe_bridge(self):
        bx0, bx1 = -4059, -4048
        bz0, bz1 = 2009, 2022

        # 5A. Red-Brick & Concrete Boiler / Transformer Wing (Y=73..77)
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                if x not in (bx0, bx1) and z not in (bz0, bz1):
                    continue
                is_pil = (x in (bx0, -4054, bx1) and z in (bz0, 2015, bz1)) or (x in (bx0, bx1) and z in (bz0, bz1))
                for y in range(73, 78):
                    if y == 77:
                        mat = "stone"
                    elif is_pil:
                        mat = "stone_bricks" if y == 73 else "gray_wool"
                    elif y == 73:
                        mat = "magenta_wool"
                    else:
                        mat = "cracked_stone_bricks" if (y == 74 and det_hash(x, z, 601) < 0.25) else "bricks"
                    self.b(x, y, z, mat)

        # Doorways: East wide double doorway toward trucks (X=-4048, Z=2013..2015, Y=73..75) & North service door (Z=2009, X=-4053..-4052)
        self.fill(bx1, bx1, 73, 75, 2013, 2015, "air")
        for z in range(2012, 2017):
            self.b(bx1, 76, z, "black_concrete")
        self.fill(-4053, -4052, 73, 75, bz0, bz0, "air")
        for x in range(-4054, -4050):
            self.b(x, 76, bz0, "black_concrete")

        # Industrial Windows & Exhaust Louvers (dropper)
        for z in (2011, 2017, 2018, 2020):
            self.put_pane(bx1, 75, z, "z", "iron_bars" if z == 2018 else "glass_pane")
        for x in (-4057, -4056, -4050):
            self.put_pane(x, 75, bz0, "x", "glass_pane")
        for x in (-4053, -4051):
            self.b(x, 76, bz1, "dropper", facing="south", triggered="false")
        # Interior ceiling raidpack:bunker_cable run inside Boiler Annex (Y=77 under sloped roof!)
        for z in range(2011, 2021):
            self.put_cable((-4051, 77, z), axis="z", mount="ceiling")
        for y in (73, 74, 75, 76):
            self.put_cable((-4050, y, 2011), axis="y", mount="wall_north")

        # Pitched FramedBlocks Corrugated Steel Roof over Boiler Annex (E-W ridge at Z=2015..2016, Y=78..79)
        boiler_roof_z = {
            2008: (None, 78, (2, 7)),
            2009: (None, 78, (7, 12)),
            2010: (None, 78, (12, 16)),
            2011: (78, 79, (0, 4)),
            2012: (78, 79, (4, 8)),
            2013: (78, 79, (8, 12)),
            2014: (78, 79, (12, 15)),
            2015: (78, 79, (15, 15)),
            2016: (78, 79, (15, 15)),
            2017: (78, 79, (15, 12)),
            2018: (78, 79, (12, 8)),
            2019: (78, 79, (8, 4)),
            2020: (78, 79, (4, 0)),
            2021: (None, 78, (16, 12)),
            2022: (None, 78, (12, 7)),
            2023: (None, 78, (7, 2)),
        }
        for z, (sy, fy, (dn, ds)) in boiler_roof_z.items():
            for x in range(bx0 - 1, bx1 + 2):
                # Smokestack rises through SW corner X[-4059..-4056], Z[2019..2022]
                if x <= -4056 and z >= 2019:
                    continue
                if sy is not None and bx0 <= x <= bx1:
                    self.b(x, sy, z, "bricks" if x in (bx0, bx1) else "cyan_terracotta")
                mat = "cyan_terracotta" if z in (2008, 2015, 2016, 2023) else (
                    "brown_wool" if det_hash(x, z, 608) < 0.35 else "nether_bricks"
                )
                self.put_collapsible((x, fy, z), mat, "up", (dn, ds, ds, dn))

        # 5B. Iconic Tapered Soviet Red-Brick Smokestack Chimney (SW corner X[-4059..-4056], Z[2019..2022], Y=73..90)
        # Solid 4x4 concrete/brick plinth Y=73..78
        for y in range(73, 79):
            for x in range(-4059, -4055):
                for z in range(2019, 2023):
                    mat = "stone_bricks" if y in (73, 78) else "bricks"
                    self.b(x, y, z, mat)
        # Tapered 2x2 brick core (X[-4058..-4057], Z[2020..2021], Y=79..90) with horizontal concrete bands
        for y in range(79, 91):
            for x in (-4058, -4057):
                for z in (2020, 2021):
                    if y in (81, 85, 88):
                        mat = "stone_bricks"
                    elif y == 90:
                        mat = "nether_bricks"
                    else:
                        mat = "cracked_stone_bricks" if (y % 3 == 0 and (x + z) % 2 == 0) else "bricks"
                    self.b(x, y, z, mat)
            # Tapered FramedBlocks outer brick collar cladding on lower shaft (Y=79..82)
            if y in (79, 80, 81, 82):
                d_bot = max(2, 14 - (y - 79) * 3)
                d_top = max(1, d_bot - 3)
                for cx in (-4058, -4057):
                    self.put_collapsible((cx, y, 2019), "bricks", "north", (d_top, d_bot, d_bot, d_top))
                    self.put_collapsible((cx, y, 2022), "bricks", "south", (d_top, d_bot, d_bot, d_top))
                for cz in (2020, 2021):
                    self.put_collapsible((-4059, y, cz), "bricks", "west", (d_top, d_bot, d_bot, d_top))
                    self.put_collapsible((-4056, y, cz), "bricks", "east", (d_top, d_bot, d_bot, d_top))
        # Iron climbing ladder up East face of smokestack (X=-4056, Z=2020, Y=83..89)
        for y in range(83, 90):
            self.b(-4056, y, 2020, "ladder", facing="east", waterlogged="false")

        # 5C. Overhead Steel Pipe & raidpack:bunker_cable Bridge (Y=77..78, full 4m truck clearance below!)
        # North run from Boiler Annex (X=-4050, Z=2009 -> Z=2004), cable hung directly under pipe at Y=77!
        for z in range(2004, 2010):
            self.put_collapsible((-4050, 78, z), "cyan_terracotta", "down", (10, 10, 10, 10))
            if z > 2004:
                self.put_cable((-4050, 77, z), axis="z", mount="ceiling")
        # East span across courtyard into Main Hall SW facade (Z=2004, X=-4050..-4022)
        for x in range(-4050, -4022):
            self.put_collapsible((x, 78, 2004), "cyan_terracotta", "down", (10, 10, 10, 10))
            self.put_collapsible((x, 78, 2003), "nether_bricks", "down", (7, 7, 7, 7))
            self.put_cable((x, 77, 2004), axis="x", mount="ceiling")
            if x % 2 == 0:
                self.put_rail_bar(x, 77, 2003, e=(x < -4024), w=(x > -4050))
        # Turn North into Main Hall SW wall (-4022, Z=2003 -> 2001)
        for z in (2002, 2003):
            self.put_collapsible((-4022, 78, z), "cyan_terracotta", "down", (10, 10, 10, 10))
            self.put_cable((-4022, 77, z), axis="z", mount="ceiling")
        # 3 Tapered Concrete/Steel H-Frame Support Stanchions along Z=2004 (well clear of trucks at Z>=2010!)
        for sx in (-4050, -4038, -4026):
            for y in range(73, 78):
                self.b(sx, y, 2004, "stone_bricks" if y == 73 else "black_concrete")
            self.put_collapsible((sx, 77, 2003), "gray_wool", "north", (16, 4, 4, 16))

        self.features.append("Southern Brick Boiler & Transformer Annex, Y=90 banded red-brick smokestack, and 4m-clearance overhead pipe & bunker_cable bridge")

    # =========================================================================
    # PHASE 6: AUTHENTIC 3D SOVIET PO-2 PERIMETER FENCE & KPP WEIGHBRIDGE BOOTH
    # =========================================================================
    def build_perimeter_fence_and_kpp(self):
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

        # North perimeter (Z=1971, X=-4056..-3995), rail-spur gap X[-4037..-4031]
        north_skip = set(range(-4037, -4030))
        north_piers = {-4056, -4047, -4038, -4030, -4022, -4013, -4004, -3995}
        for x in range(-4056, -3994):
            if x in north_skip:
                continue
            if x in north_piers:
                place_pier(x, 1971)
            else:
                place_panel(x, 1971, "x")

        # East perimeter (X=-3995, Z=1972..2010)
        east_piers = {1979, 1987, 1995, 2003, 2010}
        for z in range(1972, 2011):
            if z in east_piers:
                place_pier(-3995, z)
            else:
                place_panel(-3995, z, "z")

        # South-East flank (Z=2010, X=-4014..-3996) — wide South exit lane X[-4032..-4015] open!
        se_piers = {-4014, -4005}
        for x in range(-4014, -3995):
            if x in se_piers:
                place_pier(x, 2010)
            else:
                place_panel(x, 2010, "x")

        # West perimeter (X=-4056, Z=1972..1981 & Z=1993..2008) — wide 11m West Vehicle Gate Z[1982..1992]!
        west_piers = {1981, 1993, 2001, 2008}
        for z in list(range(1972, 1982)) + list(range(1993, 2009)):
            if z in west_piers:
                place_pier(-4056, z)
            else:
                place_panel(-4056, z, "z")
        # Heavy battered gate buttresses flanking the Main West Vehicle Entry (Z=1981 & Z=1993)
        self.put_collapsible((-4057, 73, 1981), "stone_bricks", "west", (8, 14, 14, 8))
        self.put_collapsible((-4057, 73, 1993), "stone_bricks", "west", (8, 14, 14, 8))
        self.b(-4056, 74, 1981, "emerald_ore")
        self.b(-4056, 74, 1993, "emerald_ore")

        # KPP Gate Check & Weighbridge Booth (X[-4062..-4057], Z[1993..1999], Y=73..77)
        kx0, kx1, kz0, kz1 = -4062, -4057, 1993, 1999
        for x in range(kx0, kx1 + 1):
            for z in range(kz0, kz1 + 1):
                if x not in (kx0, kx1) and z not in (kz0, kz1):
                    continue
                is_c = (x in (kx0, kx1) and z in (kz0, kz1))
                for y in range(73, 77):
                    if is_c:
                        mat = "gray_wool"
                    elif y == 73:
                        mat = "magenta_wool"
                    elif y == 76:
                        mat = "stone"
                    else:
                        mat = "bricks"
                    self.b(x, y, z, mat)
        # KPP Doorway opening East into gate lane (X=-4057, Z=1995..1996? Wait: X=-4056 has fence at Z=1993..2008!
        # Put KPP doorway on North-East / North face Z=1993, X=-4059..-4058 opening straight to the West Gate!)
        self.fill(-4059, -4058, 73, 75, kz0, kz0, "air")
        # Wide observation window facing the approaching road (West X=-4062, Z=1995..1997, Y=74..75) & North (Z=1993, X=-4061..-4060)
        for z in (1995, 1996, 1997):
            for y in (74, 75):
                self.put_pane(kx0, y, z, "z", "glass_pane")
        for x in (-4061, -4060):
            self.put_pane(x, 75, kz0, "x", "glass_pane")
        # Sloped FramedBlocks rusted steel roof over KPP booth (Y=77, sloping down toward West)
        for x in range(kx0 - 1, kx1 + 1):
            d_w = max(2, 2 + (x - (kx0 - 1)) * 2)
            d_e = min(14, d_w + 2)
            for z in range(kz0 - 1, kz1 + 2):
                self.put_collapsible((x, 77, z), "nether_bricks" if x > kx0 - 1 else "cyan_terracotta", "up", (d_w, d_w, d_e, d_e))

        self.features.append("3D Soviet PO-2 concrete perimeter fence with barbed wire & beveled piers + West KPP weighbridge gatehouse")

    # =========================================================================
    # PHASE 7: GROUNDED ROLE-LINKED ZCRAFT PROPS (~56 PROPS, 0 SKIPPED)
    # =========================================================================
    def place_props(self):
        props: list[tuple[str, int, int, int, str, str, str]] = [
            # --- 1. MAIN FREIGHT SORTING HALL (1F, Y=73) ---
            # Electrical & maintenance workshop along East Wall under vertical bunker_cable riser
            ("dian_xiang_5", -4000, 73, 1993, "west", "hall_1f", "Главный электрощит цеха у кабельного стояка"),
            ("dian_xiang_8", -4000, 73, 1996, "west", "hall_1f", "Низкий распредшкаф питания крана"),
            ("gong_zuo_tai_2", -4001, 73, 1986, "west", "hall_1f", "Слесарный верстак ремонта тары"),
            ("sfz_peijianxiang", -4001, 73, 1989, "west", "hall_1f", "Кейс запчастей рядом с верстаком"),
            ("sfz_gongjuxiang", -4002, 73, 1992, "south", "hall_1f", "Переносной инструмент механика"),
            # Electrical corner under NW vertical cable riser
            ("dian_xiang_1", -4022, 73, 1979, "east", "hall_1f", "Щиток освещения и лебёдки у стояка"),
            # Central Gantry Crane Staging Bay (directly beneath hoist cables & clear 3-4m aisles!)
            ("sfz_jizhuangx_1", -4012, 73, 1990, "south", "hall_1f", "Оливковый грузовой контейнер под траверсой мостового крана"),
            ("di_niu_1", -4017, 73, 1993, "east", "hall_1f", "Рохля с поддоном на маршруте разгрузки"),
            ("sfz_diancangbandui", -4021, 73, 1995, "east", "hall_1f", "Штабель поддонов у юго-западной стены"),
            ("huo_jia_3", -4010, 73, 1979, "south", "hall_1f", "Складской стеллаж северного отсека"),
            ("tie_jia_1", -4019, 73, 1979, "south", "hall_1f", "Металлический стеллаж под мезонином"),
            ("wu_zi_xiang_1", -4008, 73, 1995, "north", "hall_1f", "Деревянный транспортный ящик в пролёте"),
            ("sfz_duidiepeijianxiang", -4005, 73, 1996, "west", "hall_1f", "Стопка ящиков с деталями у восточного пролёта"),
            ("sfz_gangjingdui", -4017, 73, 1997, "north", "hall_1f", "Штабель стальных двутавров на сортировке"),
            ("you_tong_1", -4004, 73, 1980, "south", "hall_1f", "Бочки со смазкой у тамбура башни"),
            ("sfz_youtong", -4022, 73, 1998, "east", "hall_1f", "Ржавая бочка в юго-западном углу цеха"),
            # Hall 1F Floor Debris (linked to crane bay, workbench, pallets — aisles completely clear!)
            ("sfz_laji_4", -4003, 73, 1988, "west", "hall_1f_debris", "Технический мусор и обрывки бумаги у верстака"),
            ("sfz_laji_5", -4015, 73, 1991, "south", "hall_1f_debris", "Смятая упаковка в зоне разгрузки крана"),
            ("sfz_dishangsanluodezhuantou", -4021, 73, 1999, "north", "hall_1f_debris", "Осыпавшаяся кирпичная крошка у южного портала"),
            ("sfz_dishangsanluodemuban", -4019, 73, 1994, "east", "hall_1f_debris", "Обломки поддонов у западной погрузки"),
            ("sfz_shuipinglaji", -4003, 73, 1993, "south", "hall_1f_debris", "Брошенная бутылка у электрощитов"),

            # --- 2. 2F MEZZANINE & DISPATCH OFFICE (Y=78) ---
            ("sfz_zhuozi_5", -4001, 78, 1980, "west", "dispatch_2f", "Стол дежурного диспетчера смены"),
            ("sfz_dengzi", -4003, 78, 1980, "east", "dispatch_2f", "Стул диспетчера лицом к столу"),
            ("sfz_wenjiangui", -4005, 78, 1982, "north", "dispatch_2f", "Архивный шкаф накладных в диспетчерской"),
            ("tie_gui_2", -4000, 78, 1982, "north", "dispatch_2f", "Металлический шкафчик персонала"),
            ("sfz_baoxiangui", -4004, 78, 1982, "north", "dispatch_2f", "Сейф путевых документов"),
            ("sfz_zhixiang", -4014, 78, 1979, "south", "mezzanine_2f", "Архивная коробка на северном мезонине"),
            ("sfz_sanluodebaozhi", -4011, 78, 1980, "east", "mezzanine_2f", "Рассыпанные ведомости на галерее"),
            ("sfz_laji_4", -4003, 78, 1981, "south", "dispatch_2f", "Бытовой сор и бумаги у стола диспетчера"),

            # --- 3. 3F DISPATCH CONTROL TOWER OBSERVATION DECK (Y=84) ---
            ("sfz_zhuozi_5", -4003, 84, 1980, "south", "tower_3f", "Рабочий стол оператора пульта"),
            ("sfz_dengzi", -4003, 84, 1979, "south", "tower_3f", "Стул оператора к панорамному окну"),
            ("sfz_laoshishouyinji", -4000, 84, 1981, "west", "tower_3f", "Станционный радиоприёмник связи"),
            ("sfz_xiaowenjiangui", -4005, 84, 1981, "east", "tower_3f", "Журнальная тумба наблюдателя"),
            ("sfz_laji", -4001, 84, 1979, "west", "tower_3f", "Упаковка пайка на посту наблюдения"),

            # --- 4. WEST ELEVATED LOADING PLATFORM (Y=74) & FLATCAR CARGO (Y=75) ---
            ("sfz_daxinggongjuxiang", -4026, 74, 1981, "west", "west_dock", "Крупный грузовой ящик на северном крыле рампы"),
            ("sfz_diancangbandui", -4028, 74, 1984, "west", "west_dock", "Поддоны на краю погрузочной рампы"),
            ("sfz_huowujia", -4025, 74, 1995, "west", "west_dock", "Стеллаж приёмки на южном крыле рампы"),
            ("sfz_zhixiang", -4025, 74, 1985, "west", "west_dock", "Картонная тара у ворот погрузки"),
            ("sfz_youtong", -4029, 74, 1998, "south", "west_dock", "Бочка ГСМ на южном краю платформы"),
            ("sfz_laji_3", -4027, 74, 1993, "west", "west_dock", "Обрывки упаковки на рампе"),
            ("sfz_dishangsanluodemuban", -4026, 74, 1997, "north", "west_dock", "Щепки сломанного поддона на рампе"),
            # Cargo strapped solidly onto the rusted Soviet flatcar timber deck (Y=75 on Y=74 spruce_wood!)
            ("wu_zi_xiang_1", -4034, 75, 1987, "east", "flatcar", "Крупный груз на железнодорожной платформе"),
            ("sfz_gangguandui", -4034, 75, 1992, "east", "flatcar", "Стальные трубы на железнодорожной платформе"),

            # --- 5. BOILER & TRANSFORMER ANNEX (Y=73) ---
            ("sfz_fadianji", -4055, 73, 2012, "east", "boiler_annex", "Резервный дизель-генератор станции"),
            ("dian_xiang_5", -4050, 73, 2010, "south", "boiler_annex", "Силовой распредшкаф у кабельного стояка"),
            ("dian_xiang_3", -4057, 73, 2016, "east", "boiler_annex", "Трансформаторная панель котельной"),
            ("gong_zuo_tai_3", -4053, 73, 2020, "north", "boiler_annex", "Стол электрика у южной стены"),
            ("sfz_gongjuxiang", -4050, 73, 2019, "west", "boiler_annex", "Инструмент обслуживания генератора"),
            ("you_tong_1", -4050, 73, 2021, "north", "boiler_annex", "Запас дизельного топлива котельной"),
            ("sfz_peijianxiang", -4055, 73, 2018, "north", "boiler_annex", "Кейс прокладок и предохранителей"),
            ("sfz_laji_3", -4053, 73, 2015, "east", "boiler_annex", "Ветошь и упаковка запчастей в котельной"),
            ("sfz_laji", -4051, 73, 2018, "west", "boiler_annex", "Пустая тара у рабочего стола"),

            # --- 6. KPP GATE BOOTH & COURTYARD / PERIMETER DEFENSE (Y=73) ---
            ("sfz_zhuozi_5", -4060, 73, 1997, "north", "kpp_booth", "Стол дежурного на КПП весовой"),
            ("sfz_dengzi", -4060, 73, 1998, "north", "kpp_booth", "Стул дежурного лицом к окну проезда"),
            ("sfz_xiaowenjiangui", -4058, 73, 1998, "west", "kpp_booth", "Тумба журналов въезда на КПП"),
            ("sfz_laji_4", -4059, 73, 1995, "south", "kpp_booth", "Бумажный сор у входа КПП"),
            # Courtyard & Vehicle Entry Checkpoints (wide drive-in lanes kept clean!)
            ("conwallblocker_2", -4062, 73, 1986, "east", "west_gate", "Бетонный блок-шикана западного въезда"),
            ("conwallblocker_2", -4019, 73, 2011, "south", "south_gate", "Бетонный отбойник южного выезда к цистернам"),
            ("lu_zhang_2", -4054, 73, 1991, "east", "west_gate", "Дорожное заграждение у южной створки въезда"),
            ("lu_zhang_2", -4029, 73, 2009, "south", "courtyard", "Дорожное заграждение у южной площадки"),
            ("sfz_shuiniguan", -4046, 73, 1978, "east", "courtyard", "Сложенные бетонные трубы в северо-западном углу двора"),
            ("sfz_luntai_2", -4046, 73, 2006, "south", "courtyard", "Покрышка у опоры трубопровода"),
            ("sfz_laji_5", -4045, 73, 2016, "east", "courtyard", "Раздавленная тара между грузовиками и котельной"),
        ]
        for pid, px, py, pz, fac, zone, role in props:
            self.place_zcraft(pid, px, py, pz, fac, zone=zone, role=role)

    # =========================================================================
    # BUILT-IN STATIC WALKABILITY & INTEGRITY CHECK
    # =========================================================================
    def validate_walkability(self):
        PASSABLE = AIR | PLANTS | {"minecraft:rail"}

        def can_stand(q: tuple[int, int, int]) -> bool:
            x, y, z = q
            if not (EDIT_X0 <= x <= EDIT_X1 and 72 <= y <= 88 and EDIT_Z0 <= z <= EDIT_Z1):
                return False
            # Headroom: y and y+1 must be passable (or y is bottom stairs and y+1, y+2 are passable)
            n0 = self.cur_name((x, y, z))
            n1 = self.cur_name((x, y + 1, z))
            below = self.cur_name((x, y - 1, z))
            if n0.endswith("_stairs"):
                return n1 in PASSABLE and self.cur_name((x, y + 2, z)) in PASSABLE
            if n0 not in PASSABLE or n1 not in PASSABLE:
                return False
            return below not in AIR | PLANTS

        start = (-4065, 73, 1986)  # West approach road outside main gate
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
            "west_gate_entry": (-4056, 73, 1986),
            "courtyard_center": (-4042, 73, 1990),
            "west_loading_dock": (-4027, 74, 1989),
            "main_hall_1f_center": (-4012, 73, 1995),
            "mezzanine_2f": (-4015, 78, 1980),
            "dispatch_office_2f": (-4003, 78, 1979),
            "tower_observation_3f": (-4002, 84, 1979),
            "boiler_annex": (-4052, 73, 2014),
            "kpp_booth": (-4059, 73, 1996),
            "south_exit_lane": (-4025, 73, 2016),
        }
        missing = {k: v for k, v in targets.items() if v not in seen}
        assert not missing, f"Unreachable station targets: {missing}"
        self.stats["walkable_stand_cells"] = len(seen)

    def build(self):
        self.clear_old_structures()
        self.build_ground_and_paving()
        self.build_main_hall()
        self.build_mezzanine_and_tower()
        self.build_loading_canopy_and_flatcar()
        self.build_boiler_annex_and_pipe_bridge()
        self.build_perimeter_fence_and_kpp()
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
            plan = NorthStationPlan(view).build()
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
                "location": "Северная станция «Свалка-Север» (X[-4074..-3994], Z[1970..2024])",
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
            with tempfile.TemporaryDirectory(prefix="svalka-north-station-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-north-station-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".ns-", suffix=".tmp", dir=p.parent)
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
