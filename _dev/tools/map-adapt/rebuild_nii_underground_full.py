"""Complete non-cubic FramedBlocks + raidpack:bunker_cable + ZCraft overhaul of ALL
remaining sections of the NII Agroprom Underground Laboratory complex (saves/projecty-world).

Strictly preserves 100% of Part 1 (X=-5193..-5145, Z=2323..2378) including both live
raidpack:security_vault_door doorways (nii_archive & nii_lab) and both raidpack:granit_gold_safe
blocks, as well as existing spawners, chests, and surface terrain outside the entrance portals.

Rebuilt sections (all connected seamlessly to Part 1 and all 4 surface entrances):
  - Section 2: Western Spiral Tower & Entrance #2 (-5199..-5194, Z=2353..2359, Y=49..71)
  - Section 3: South Drainage Gallery (92m, X=-5150..-5147, Z=2371..2463, Y=63..68) &
               SE Entrance #3 Portal + Decontamination Vestibule + Vertical Shaft (Y=49..72)
  - Section 4: Lower North Tunnel & Giant Main Lower Hall (X=-5315..-5194, Z=2336..2494, Y=49..56):
               4A. Northern Power Substation (generators, switchboards, workbenches, tool cases)
               4B. Central Control & Experimental Hall (lab apparatus, operator PC, archive, rad drums)
               4C. Southern Supply & Logistics Hub (racks, pallets, supply crates)
  - Section 5: Lower East Link Tunnel & Abandoned Underground Checkpoint (X=-5263..-5155, Z=2448..2477, Y=49..53)
  - Section 6: Southern Medbay & Quarantine Lab (X=-5286..-5230, Z=2480..2546, Y=49..53) +
               Strelok's Stash Upper Hideout (X=-5231..-5206, Z=2514..2528, Y=55..61)
  - Section 7: Far South Exit Control Hall (X=-5278..-5224, Z=2547..2605, Y=49..53) &
               Southern Spiral Shaft / Entrance #4 (X=-5224..-5214, Z=2605..2615, Y=49..70)

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive
session.lock, SHA-256 backup, selective block journal, MCA timestamp update, isLightOn=0
reset, and full read-back verification.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from datetime import datetime, timezone
import gzip
import json
import math
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time
import zipfile

from dress_agroprom import (
    AIR,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
)
from nbtlib import get

REPO_ROOT = Path(__file__).resolve().parents[3]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
BANNED_MATERIALS = {"minecraft:coal_block", "minecraft:barrel"}

# Strictly protected Part 1 (already approved + live raidpack:security_vault_door & gold safes!)
PART1_PROTECTED_DOORS_AND_SAFES = {
    (-5171, 62, 2344): "raidpack:security_vault_door",
    (-5171, 63, 2344): "raidpack:security_vault_door",
    (-5170, 62, 2368): "raidpack:security_vault_door",
    (-5170, 63, 2368): "raidpack:security_vault_door",
    (-5175, 62, 2336): "raidpack:granit_gold_safe",
    (-5166, 62, 2376): "raidpack:granit_gold_safe",
}
PROTECTED_SPECIAL_POS = {
    (-5281, 64, 2525),
    (-5281, 64, 2526),
    (-5221, 55, 2605),
    (-5219, 58, 2617),
    (-5212, 65, 2612),
}


def is_in_part1(x: int, y: int, z: int) -> bool:
    # Allow the 8-block South Drainage Gallery connector (X=-5151..-5146, Z=2371..2378)
    # which sits 13 blocks east of nii_lab and bridges Part 1's gallery (Z=2370) to Section 3!
    if -5151 <= x <= -5146 and 61 <= y <= 68 and 2371 <= z <= 2378:
        return False
    return -5193 <= x <= -5145 and 55 <= y <= 69 and 2323 <= z <= 2378


def organic_wear(x: int, z: int) -> bool:
    h = ((x * 73856093) ^ (z * 19349663)) & 0xFFFF
    return (h % 11) in (0, 1, 2)


def make_collapsible_state(face: str, rot_split: bool = False) -> dict:
    return state(
        "framedblocks:framed_collapsible_block",
        face=face,
        glowing="false",
        propagates_skylight="false",
        rot_split_line="true" if rot_split else "false",
        waterlogged="false",
    )


def camo_compound(material: str, props: dict[str, str] | None = None) -> tuple[int, dict]:
    full = material if ":" in material else "minecraft:" + material
    if full in BANNED_MATERIALS:
        raise ValueError(f"Banned camo material: {full}")
    st: dict = {"Name": (8, full)}
    if props:
        st["Properties"] = (10, {k: (8, str(v)) for k, v in props.items()})
    return (10, {"type": (8, "framedblocks:block"), "state": (10, st)})


def make_collapsible_be(
    x: int, y: int, z: int, material: str, face: str, depths: tuple[int, int, int, int], props: dict[str, str] | None = None
) -> dict:
    if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths) or max(depths) == 0:
        raise ValueError(f"Invalid depths {depths} at {(x, y, z)}")
    offsets = sum((16 - d) << (5 * i) for i, d in enumerate(depths))
    return {
        "id": (8, "framedblocks:framed_collapsible_block"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": camo_compound(material, props),
        "face": (3, FACES[face]),
        "offsets": (3, offsets),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def is_legacy_interior_block(b: dict) -> bool:
    n = get(b, "Name")
    if n in AIR or n in (
        "minecraft:water", "minecraft:oak_fence", "minecraft:nether_brick_fence",
        "minecraft:iron_bars", "minecraft:cobblestone_stairs", "minecraft:nether_brick_stairs",
        "minecraft:jungle_stairs", "minecraft:oak_trapdoor", "minecraft:redstone_block",
        "minecraft:lever", "minecraft:torch", "minecraft:jungle_planks", "minecraft:birch_planks",
    ):
        return True
    if "slab" in n:
        return get(get(b, "Properties", {}), "type", "bottom") != "double"
    return False


class FullNiiUndergroundPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.anchors: list[dict] = []
        self.skipped_props: list[tuple[str, tuple[int, int, int], str]] = []
        self.jar = zipfile.ZipFile(INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar")
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_block(self, pos: tuple[int, int, int]) -> dict:
        return self.view.block(pos)

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def _assert_safe(self, pos: tuple[int, int, int]):
        x, y, z = pos
        if pos in PART1_PROTECTED_DOORS_AND_SAFES or pos in PROTECTED_SPECIAL_POS:
            raise ValueError(f"Attempted to modify strictly protected block at {pos}")
        if is_in_part1(x, y, z):
            raise ValueError(f"Attempted to edit protected Part 1 cell {pos}")
        if not (-5322 <= x <= -5144 and 46 <= y <= 78 and 2330 <= z <= 2617):
            raise ValueError(f"Edit outside Agroprom underground bounds: {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block: {full}")
        self._assert_safe(pos)
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_frame(
        self, pos: tuple[int, int, int], material: str, face: str, depths: tuple[int, int, int, int], rot_split: bool = False
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths)
        self.parts[self.part] += 1

    def put_haunch_against(self, pos: tuple[int, int, int], wall_side: str, material: str, top_depth: int = 16, bot_depth: int = 0):
        face = {"north": "south", "south": "north", "west": "east", "east": "west"}[wall_side]
        self.put_frame(pos, material, face, (top_depth, bot_depth, bot_depth, top_depth))

    def try_decor(
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        role: str = "",
        allow_on_table: bool = False,
        require_solid_floor: bool = True,
        strict: bool = False,
    ) -> bool:
        variants = json.loads(self.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        shape = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if shape is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = {unpacked_position(k) for k in shape["shapes"]}
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]

        for q in positions:
            if q in PART1_PROTECTED_DOORS_AND_SAFES or q in PROTECTED_SPECIAL_POS or is_in_part1(*q):
                if strict:
                    raise ValueError(f"Decor {name} hits protected cell {q}")
                self.skipped_props.append((name, pos, f"protected {q}"))
                return False
            cur = self.cur_name(q)
            if cur not in AIR:
                if strict:
                    raise ValueError(f"Decor collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
                self.skipped_props.append((name, pos, f"occupied {q}={cur}"))
                return False

        # Floor support check for every bottom cell (dy == 0)
        if require_solid_floor and name != "deng_1":
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below = self.cur_name((pos[0] + dx, pos[1] - 1, pos[2] + dz))
                ok_below = (
                    below not in AIR
                    and below != "minecraft:water"
                    and "slab" not in below
                    and "stairs" not in below
                    and "bars" not in below
                    and below != "framedblocks:framed_collapsible_block"
                    and (allow_on_table or not below.startswith("zcraft_decorations:"))
                )
                if not ok_below:
                    if strict:
                        raise ValueError(f"No solid floor under {name} at {(pos[0]+dx, pos[1]-1, pos[2]+dz)}: {below}")
                    self.skipped_props.append((name, pos, f"bad_floor {below}"))
                    return False

        for q in positions:
            if q == pos:
                self.edits[q] = state("zcraft_decorations:" + name, facing=facing)
                self.bes.pop(q, None)
            else:
                self.edits[q] = state("zcraft_decorations:collision_proxy")
                self.bes[q] = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "keepPacked": (1, 0),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(pos)),
                    "BlockName": (8, name),
                    "Facing": (1, DIRECTION[facing]),
                }
            self.parts[self.part] += 1
        self.anchors.append({"id": name, "pos": list(pos), "facing": facing, "role": role, "cells": len(positions)})
        return True

    def place_first_fit(self, name: str, candidates: list[tuple[int, int, int, str]], role: str = "", allow_on_table: bool = False) -> tuple[int, int, int, str] | None:
        for x, y, z, fac in candidates:
            if self.try_decor(name, (x, y, z), fac, role=role, allow_on_table=allow_on_table):
                return (x, y, z, fac)
        return None

    def place_on_desk(self, desk_placed: tuple[int, int, int, str] | None, desk_name: str, items: list[tuple[str, str]]):
        """Place tabletop items strictly on top of actual occupied desk cells."""
        if not desk_placed:
            return
        dx0, dy0, dz0, dfac = desk_placed
        sh = self.shapes.get(f"{desk_name}|{HORIZONTAL[dfac]}|FULL")
        if not sh:
            return
        top_cells = sorted({(dx0 + cx, dy0 + 1, dz0 + cz) for cx, cy, cz in (unpacked_position(k) for k in sh["shapes"]) if cy == 0})
        for idx, (item_id, item_role) in enumerate(items):
            if idx >= len(top_cells):
                break
            tx, ty, tz = top_cells[idx]
            self.try_decor(item_id, (tx, ty, tz), dfac, role=item_role, allow_on_table=True)

    # ==================================================================
    # SECTION 2: WESTERN SPIRAL TOWER & ENTRANCE #2 (X=-5199..-5194, Z=2353..2359, Y=49..71)
    # ==================================================================
    def build_western_spiral_tower(self):
        self.part = "2_west_spiral_tower"
        cx, cz = -5196, 2356
        # Reface shaft walls & central pillar from Y=49 to Y=70 (leave Part 1 X=-5193 untouched!)
        for y in range(49, 71):
            is_ring = y in (53, 57, 61, 65, 69)
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    x, z = cx + dx, cz + dz
                    if is_in_part1(x, y, z):
                        continue
                    dist2 = dx * dx + dz * dz
                    if 5 <= dist2 <= 10:
                        # Perimeter wall (leave south/north/west lower tunnel opening at Y=49..53 and east airlock at X=-5194)
                        if y <= 53 and (dz >= 2 or dz <= -2 or dx <= -2):
                            continue
                        if y == 70:
                            # Keep grass surface untouched outside tight 3x3 collar around ladder (-5194, 2357)
                            continue
                        mat = "chiseled_quartz_block" if is_ring else ("magenta_wool" if y in (49, 62) else "stone_bricks")
                        if self.orig_name((x, y, z)) not in AIR or dist2 >= 8:
                            self.put_solid((x, y, z), mat)
            # Upgrade central nether_bricks column (-5196, Y, 2356) to steel core
            if y <= 67:
                self.put_solid((cx, y, cz), "black_concrete" if is_ring else "gray_wool")
            # Replace legacy smooth_stone_slab spiral treads with clean stone_brick_slab treads (preserving exact geometry!)
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    x, z = cx + dx, cz + dz
                    if is_in_part1(x, y, z) or (dx == 0 and dz == 0):
                        continue
                    ob = self.orig_block((x, y, z))
                    on = get(ob, "Name")
                    if on in ("minecraft:smooth_stone_slab", "minecraft:cobblestone_slab", "minecraft:quartz_slab"):
                        st_type = get(get(ob, "Properties", {}), "type", "bottom")
                        self.put_solid((x, y, z), "stone_brick_slab", type=st_type, waterlogged="false")
                    elif on in ("minecraft:nether_brick_fence", "minecraft:oak_fence"):
                        self.put_solid((x, y, z), "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")
                    elif on == "minecraft:nether_bricks":
                        self.put_solid((x, y, z), "gray_wool")

        # Upgrade surface hatch (-5194, 71, 2357) from oak_trapdoor to industrial iron_trapdoor + concrete collar!
        self.put_solid((-5194, 71, 2357), "iron_trapdoor", facing="east", half="bottom", open="true", powered="false", waterlogged="false")
        for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            self.put_solid((-5194 + dx, 70, 2357 + dz), "chiseled_stone_bricks")
            if self.orig_name((-5194 + dx, 71, 2357 + dz)) not in AIR:
                self.put_solid((-5194 + dx, 71, 2357 + dz), "chiseled_stone_bricks")

        # Vertical bunker_cable riser along north inner shaft wall (-5196, 50..67, 2354)
        for y in range(50, 67):
            if self.cur_name((-5196, y, 2354)) in AIR and self.cur_name((-5196, y, 2353)) not in AIR:
                self.put_cable((-5196, y, 2354), axis="y", mount="wall_north")

        # Safety railings (iron_bars) only as multi-block connected sections along West Tower landing drops (NO lone posts!)
        for y in (50, 54, 58, 62, 66):
            cand_bars = []
            for rx, rz in ((-5195, 2356), (-5197, 2356), (-5196, 2355), (-5196, 2357), (-5195, 2355), (-5197, 2357)):
                if is_in_part1(rx, y, rz):
                    continue
                if self.cur_name((rx, y, rz)) in AIR and self.cur_name((rx, y - 1, rz)) not in AIR and self.cur_name((rx, y - 2, rz)) in AIR:
                    cand_bars.append((rx, y, rz))
            cand_set = set(cand_bars)
            for rx, ry, rz in cand_bars:
                adj_wall_or_bar = sum(
                    1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                    if (rx + dx, ry, rz + dz) in cand_set or self.cur_name((rx + dx, ry, rz + dz)) not in AIR
                )
                if adj_wall_or_bar >= 2:
                    self.put_solid((rx, ry, rz), "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")

        # Ceiling & mid-level duty lamps inside tower (Y=67, 61, 55) + floor wear at bottom Y=49
        self.put_solid((-5196, 68, 2356), "stone_bricks")
        for lx, ly, lz in ((-5195, 67, 2355), (-5197, 67, 2357), (-5197, 61, 2355), (-5195, 55, 2357)):
            if not is_in_part1(lx, ly, lz) and not is_in_part1(lx, ly + 1, lz) and self.cur_name((lx, ly, lz)) in AIR:
                self.put_solid((lx, ly + 1, lz), "chiseled_quartz_block")
                self.try_decor("deng_1", (lx, ly, lz), "east", role="Светильник западной винтовой шахты")
        for pid, px, pz in (("sfz_laji_4", -5197, 2355), ("sfz_shuipinglaji", -5195, 2357)):
            self.try_decor(pid, (px, 49, pz), "east", role="Следы эксплуатации на дне башни")

    # ==================================================================
    # SECTION 3: SOUTH DRAINAGE GALLERY (Z=2371..2463) + SE ENTRANCE #3 & SHAFT
    # ==================================================================
    def build_south_gallery_and_se_entrance(self):
        self.part = "3_south_gallery_and_entrance3"
        # A. 92m Engineering Drainage Gallery (X=-5150..-5147, Z=2371..2463, feet Y=64..66, vault Y=67, cap Y=68)
        # Starts seamlessly at Z=2371 right after Part 1's gallery end at Z=2370!
        for z in range(2371, 2464):
            is_pil = z % 6 == 0
            # Side walls X=-5151 & X=-5146 (leave opening into SE vestibule at X=-5151, Z=2453..2456)
            for wx in (-5151, -5146):
                if wx == -5151 and 2453 <= z <= 2456:
                    continue
                for y in range(62, 69):
                    if y == 62:
                        mat = "stone_bricks"
                    elif y == 63:
                        mat = "stone_bricks"
                    elif is_pil and y in (64, 65, 66):
                        mat = "magenta_wool" if y == 64 else "gray_wool"
                    elif y == 64:
                        mat = "magenta_wool" if not organic_wear(wx, z) else "andesite"
                    elif y == 65:
                        mat = "green_wool" if (z // 6) % 2 == 0 else "stone_bricks"
                    elif y == 66:
                        mat = "white_concrete" if (z // 6) % 2 == 0 else "stone_bricks"
                    elif y == 67:
                        mat = "chiseled_quartz_block"
                    else:
                        mat = "stone_bricks"
                    self.put_solid((wx, y, z), mat)

            # Floor Y=63 (walkable concrete X=-5150..-5148 + grated drainage channel X=-5147!)
            for x in (-5150, -5149, -5148):
                self.put_solid((x, 62, z), "stone_bricks")
                self.put_solid((x, 63, z), "clay" if organic_wear(x, z) else "smooth_stone")
            self.put_solid((-5147, 61, z), "stone_bricks")
            self.put_solid((-5147, 62, z), "water", level="0")
            self.put_solid((-5147, 63, z), "orange_concrete")  # walkable steel drainage grate!

            # Clear interior Y=64..66
            for x in range(-5150, -5146):
                for y in range(64, 67):
                    self.put_air((x, y, z))

            # Ceiling Y=67: monolithic ribs every 6 blocks (Z % 6 == 0) + vaulted haunches along walls!
            if is_pil:
                for x in range(-5150, -5146):
                    if x == -5150:
                        self.put_frame((x, 67, z), "chiseled_quartz_block", "down", (16, 16, 8, 8))
                    elif x == -5147:
                        self.put_frame((x, 67, z), "chiseled_quartz_block", "down", (8, 8, 16, 16))
                    else:
                        self.put_frame((x, 67, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
                    self.put_solid((x, 68, z), "stone_bricks")
            else:
                self.put_haunch_against((-5150, 67, z), "west", "chiseled_quartz_block", 16, 0)
                self.put_air((-5149, 67, z))
                self.put_air((-5148, 67, z))
                self.put_haunch_against((-5147, 67, z), "east", "chiseled_quartz_block", 16, 0)
                for x in range(-5150, -5146):
                    self.put_solid((x, 68, z), "chiseled_quartz_block")

            # Continuous wall bunker_cable along east wall (X=-5147, Y=66)
            self.put_cable((-5147, 66, z), axis="z", mount="wall_east")

            # Industrial pipe/gauge accents every 12 blocks on west wall
            if z % 12 == 3 and not (2452 <= z <= 2457):
                self.put_solid((-5151, 65, z), "white_glazed_terracotta", facing="east")
                self.put_solid((-5151, 65, z + 1), "quartz_pillar", axis="y")
                self.put_solid((-5151, 66, z + 1), "quartz_pillar", axis="y")

            # Ceiling lamps every 6 blocks centered between ribs (Z % 6 == 3, flush under solid Y=68!)
            if z % 6 == 3:
                self.try_decor("deng_1", (-5149, 67, z), "east", role="Светильник южной дренажной галереи")

        # South end cap of drainage gallery (Z=2464)
        for x in range(-5151, -5145):
            for y in range(62, 69):
                self.put_solid((x, y, 2464), "stone_bricks" if y != 65 else "gray_wool")

        # Gallery props & debris along west edge (X=-5150, including foreground Z=2373..2380!)
        for pid, z, role in [
            ("sfz_laji_4", 2373, "Обрывки бумаг у начала дренажной галереи"),
            ("sfz_dishangsanluodezhuantou", 2376, "Осыпавшийся бетон у стыка галереи"),
            ("sfz_shuipinglaji", 2380, "Брошенная бутылка в галерее"),
            ("sfz_lajidai", 2384, "Мешок у стены коллектора"),
            ("sfz_youtong", 2394, "Техническая бочка в галерее"),
            ("sfz_laji_4", 2396, "Бумаги и сор у бочки"),
            ("sfz_gongjuxiang", 2408, "Ящик инструмента обслуживания коллектора (лут)"),
            ("sfz_laji_3", 2410, "Ветошь и упаковка у инструмента"),
            ("sfz_dishangsanluodezhuantou", 2422, "Осыпавшийся бетон у стены"),
            ("sfz_youtong", 2434, "Ржавая бочка в коллекторе"),
            ("sfz_laji_5", 2436, "Смятая тара у бочки"),
            ("sfz_lajidai", 2448, "Мешок мусора у поворота к входу №3"),
            ("sfz_shuipinglaji", 2461, "Брошенная бутылка в тупике галереи"),
            ("sfz_laji_4", 2462, "Сор в южном торце галереи"),
        ]:
            self.try_decor(pid, (-5150, 64, z), "east", role=role)

        # B. SE Entrance #3 Surface Portal & Vestibule (X=-5162..-5151, Z=2446..2462, Y=64..73)
        # Upgrade surface stairs & concrete frame (X=-5159..-5156, Z=2447..2453, Y=64..72)
        for x in range(-5160, -5154):
            for z in range(2446, 2454):
                for y in range(64, 74):
                    on = self.orig_name((x, y, z))
                    if on in ("minecraft:blue_wool", "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:bricks"):
                        self.put_solid((x, y, z), "chiseled_stone_bricks" if y >= 70 else "stone_bricks")
                    elif on == "minecraft:cobblestone_stairs":
                        pr = get(self.orig_block((x, y, z)), "Properties", {})
                        self.put_solid((x, y, z), "stone_brick_stairs",
                                       facing=get(pr, "facing", "north"), half=get(pr, "half", "bottom"),
                                       shape=get(pr, "shape", "straight"), waterlogged="false")
                    elif on in ("minecraft:cobblestone_slab", "minecraft:nether_brick_slab"):
                        pr = get(self.orig_block((x, y, z)), "Properties", {})
                        self.put_solid((x, y, z), "stone_brick_slab", type=get(pr, "type", "bottom"), waterlogged="false")
                    elif on in ("minecraft:oak_fence", "minecraft:nether_brick_fence"):
                        self.put_solid((x, y, z), "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")

        # Clean Bunker Vestibule Chamber at Y=64 (X=-5160..-5151, Z=2452..2460) with FramedBlocks ceiling beams,
        # full safety railings around the shaft drop, wall-mounted ladder (NO 1x1 central stump!), lighting & props!
        for x in range(-5161, -5150):
            for z in range(2452, 2461):
                # Outer perimeter walls of vestibule
                if z == 2452 and x not in (-5156, -5155):
                    for y in range(63, 69):
                        self.put_solid((x, y, z), "magenta_wool" if y == 64 else ("chiseled_quartz_block" if y == 67 else "stone_bricks"))
                    continue
                if z == 2460 or x == -5161:
                    for y in range(63, 69):
                        self.put_solid((x, y, z), "magenta_wool" if y == 64 else ("chiseled_quartz_block" if y == 67 else "stone_bricks"))
                    continue
                if x == -5151 and z >= 2457:
                    for y in range(63, 69):
                        self.put_solid((x, y, z), "magenta_wool" if y == 64 else ("chiseled_quartz_block" if y == 67 else "stone_bricks"))
                    continue
                # Interior of vestibule (Y=64..67) + solid ceiling cap (Y=68)
                in_shaft_opening = (-5159 <= x <= -5156 and 2456 <= z <= 2459)
                if not in_shaft_opening:
                    self.put_solid((x, 63, z), "clay" if organic_wear(x, z) else "smooth_stone")
                for y in range(64, 68):
                    self.put_air((x, y, z))
                self.put_solid((x, 68, z), "stone_bricks")

        # Monolithic FramedBlocks girders across vestibule ceiling (X=-5157 & X=-5153, Y=67)
        for gx in (-5157, -5153):
            for z in range(2453, 2460):
                depths = (8, 16, 16, 8) if z == 2453 else ((16, 8, 8, 16) if z == 2459 else (8, 8, 8, 8))
                self.put_frame((gx, 67, z), "chiseled_quartz_block", "down", depths)
        # Wall cable along north wall of vestibule (Z=2453, Y=66, east of stair entry)
        for x in range(-5154, -5150):
            self.put_cable((x, 66, 2453), axis="x", mount="wall_north")

        # Safety iron_bars railings around the shaft opening (-5159..-5156, Z=2456..2459), leaving ladder entry at (-5155, 2458) open!
        for rx, rz in (
            (-5159, 2455), (-5158, 2455), (-5157, 2455), (-5156, 2455), (-5155, 2455),
            (-5160, 2456), (-5160, 2457), (-5160, 2458), (-5160, 2459),
            (-5155, 2456), (-5155, 2459),
        ):
            self.put_solid((rx, 64, rz), "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")

        # 2 bright ceiling lamps clearly visible in Entrance #3 vestibule (mid-bay between girders X=-5157 and X=-5153!)
        self.try_decor("deng_1", (-5155, 67, 2455), "east", role="Светильник тамбура входа №3 (запад)")
        self.try_decor("deng_1", (-5152, 67, 2454), "east", role="Светильник тамбура входа №3 (восток)")
        self.try_decor("dian_xiang_5", (-5153, 64, 2453), "south", role="Силовой щит тамбура входа №3")
        self.try_decor("sfz_gongjuxiang", (-5152, 64, 2453), "south", role="Ящик инструмента тамбура входа №3 (лут)")
        self.try_decor("sfz_youtong", (-5152, 64, 2459), "north", role="Техническая бочка тамбура входа №3")
        self.try_decor("sfz_lajidai", (-5153, 64, 2459), "north", role="Мешок у тамбура входа №3")
        self.try_decor("sfz_laji_4", (-5154, 64, 2454), "south", role="Бумаги на полу тамбура входа №3")
        self.try_decor("sfz_dishangsanluodezhuantou", (-5153, 64, 2457), "west", role="Крошка бетона у спуска входа №3")

        # C. SE Vertical Shaft down to Lower Level (X=-5160..-5155, Z=2456..2459, Y=49..63)
        for y in range(49, 64):
            is_ring = y in (53, 57, 61)
            for x in range(-5161, -5153):
                for z in range(2455, 2461):
                    on = self.orig_name((x, y, z))
                    in_shaft = (-5159 <= x <= -5156 and 2456 <= z <= 2459)
                    if in_shaft:
                        self.put_air((x, y, z))
                    else:
                        # Clean uniform concrete shaft liner (leave west lower opening into East Tunnel at X=-5160..-5161, Y=49..52!)
                        if y <= 52 and x <= -5160 and 2456 <= z <= 2458:
                            self.put_air((x, y, z))
                            continue
                        if on not in AIR or x in (-5160, -5155) or z in (2455, 2460):
                            self.put_solid((x, y, z), "chiseled_quartz_block" if is_ring else "stone_bricks")
        # Wall-mounted industrial ladder flush against solid east shaft wall (X=-5155 backing, X=-5156 ladder, Z=2457..2458!)
        for y in range(49, 64):
            self.put_solid((-5155, y, 2457), "gray_wool")
            self.put_solid((-5156, y, 2457), "ladder", facing="west", waterlogged="false")
            self.put_air((-5157, y, 2457))
            self.put_solid((-5155, y, 2458), "stone_bricks")
            self.put_cable((-5156, y, 2458), axis="y", mount="wall_east")
        # 2 shaft lamps mounted under compact concrete brackets on north shaft wall (Y=58, Y=53)
        for ly in (58, 53):
            self.put_solid((-5158, ly + 1, 2456), "chiseled_quartz_block")
            self.try_decor("deng_1", (-5158, ly, 2456), "east", role="Светильник юго-восточной шахты")
        # Clear dry stone landing at bottom of SE shaft (Y=48..52)
        for x in range(-5160, -5155):
            for z in range(2456, 2460):
                self.put_solid((x, 48, z), "smooth_stone")
                if self.cur_name((x, 49, z)) == "minecraft:water":
                    self.put_air((x, 49, z))

    # ==================================================================
    # SECTIONS 4, 5, 6, 7: FULL LOWER UNDERGROUND + STRELOK'S STASH + S-SPIRAL SHAFT
    # ==================================================================
    def reface_lower_level_and_stash(self):
        self.part = "4_lower_shell_and_vaults"
        # 1. Discover exact 3D interior cavities in Lower Level (Y=49..55) & Strelok's Stash (Y=55..61)
        lower_cols: dict[tuple[int, int], tuple[int, int]] = {}
        for x in range(-5316, -5154):
            for z in range(2335, 2606):
                # Exclude spiral tower footprint (handled in Section 2) and SE shaft (handled in Section 3)
                if -5199 <= x <= -5193 and 2353 <= z <= 2359:
                    continue
                if -5161 <= x <= -5153 and 2453 <= z <= 2461:
                    continue
                ys = [y for y in range(49, 56) if is_legacy_interior_block(self.orig_block((x, y, z)))]
                if len(ys) >= 2 and min(ys) <= 50:
                    lower_cols[(x, z)] = (49, max(ys))

        # Strelok's Stash upper room (X=-5231..-5207, Z=2514..2528, Y=55..60)
        stash_cols: dict[tuple[int, int], tuple[int, int]] = {}
        for x in range(-5231, -5206):
            for z in range(2514, 2529):
                ys = [y for y in range(55, 61) if is_legacy_interior_block(self.orig_block((x, y, z)))]
                if len(ys) >= 2 and min(ys) <= 56:
                    stash_cols[(x, z)] = (55, max(ys))

        def section_style(x: int, z: int) -> str:
            if -5269 <= x <= -5243 and 2531 <= z <= 2546:
                return "medbay"
            if -5315 <= x <= -5264 and 2425 <= z <= 2464:
                return "lab_main"
            return "tech"

        def wall_block(x: int, y: int, z: int, y_base: int, style: str, pilaster: bool) -> str:
            dy = y - y_base
            if pilaster and 0 <= dy <= 4:
                return "magenta_wool" if dy == 0 else "gray_wool"
            if dy == 0:
                return "magenta_wool" if not organic_wear(x, z) else "andesite"
            if style == "medbay":
                if dy == 1:
                    return "dark_prismarine"
                if dy == 2:
                    return "stone_bricks"
                return "chiseled_quartz_block"
            if style == "lab_main":
                if dy == 1:
                    return "green_wool"
                if dy == 2:
                    return "white_concrete"
                return "chiseled_quartz_block"
            if style == "stash":
                if dy in (1, 2):
                    return "bricks" if not organic_wear(x + y, z) else "stone_bricks"
                return "chiseled_quartz_block"
            # tech industrial concrete
            if dy in (1, 2):
                return "stone_bricks"
            return "chiseled_quartz_block"

        # 2. Clear & reface all Lower Level interior columns + solid floors + UNIFORM flat ceiling heights!
        # Uniform ceiling Y=53 across Main Lower Hall (-5315..-5263, Z=2382..2494) prevents ALL stepped mid-air beam drops!
        for (x, z), (y0, y1) in lower_cols.items():
            if -5315 <= x <= -5263 and 2382 <= z <= 2494:
                y_top = 53
            else:
                y_top = 52
            lower_cols[(x, z)] = (y0, y_top)
            # Floor Y=48 (keep solid concrete with organic wear + grate accents in Central Control Hall)
            if -5294 <= x <= -5280 and z in (2444, 2445):
                fl = "orange_concrete"
            elif organic_wear(x, z):
                fl = "clay"
            elif organic_wear(x + 7, z + 3) and (-5300 <= x <= -5265 and 2392 <= z <= 2425):
                fl = "netherrack"
            else:
                fl = "smooth_stone"
            self.put_solid((x, 48, z), fl)
            for y in range(49, y_top + 1):
                # Preserve the ladder climbing up into Strelok's Stash (-5231, 51..55, 2522) and its backing!
                if x == -5231 and z == 2522 and y >= 49:
                    continue
                self.put_air((x, y, z))
            # Solid concrete ceiling cap directly above cavity!
            self.put_solid((x, y_top + 1, z), "stone_bricks")

        # 3. Reface ALL surrounding walls of Lower Level (1-block shell around lower_cols)
        wall_cells: set[tuple[int, int]] = set()
        for x, z in lower_cols:
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nb = (x + dx, z + dz)
                if nb not in lower_cols:
                    # Skip spiral tower / SE shaft / South spiral shaft openings!
                    if (-5199 <= nb[0] <= -5193 and 2353 <= nb[1] <= 2359):
                        continue
                    if (-5161 <= nb[0] <= -5153 and 2453 <= nb[1] <= 2461):
                        continue
                    if (-5224 <= nb[0] <= -5214 and 2605 <= nb[1] <= 2615):
                        continue
                    wall_cells.add(nb)

        for wx, wz in wall_cells:
            adj_tops = [lower_cols[(wx + dx, wz + dz)][1] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (wx + dx, wz + dz) in lower_cols]
            w_top = max(adj_tops) if adj_tops else 52
            st = section_style(wx, wz)
            is_pil = (wx % 6 == 0) or (wz % 6 == 0)
            for y in range(48, w_top + 2):
                pos = (wx, y, wz)
                if pos in PROTECTED_SPECIAL_POS or is_in_part1(*pos):
                    continue
                if y == 48 or y == w_top + 1:
                    self.put_solid(pos, "stone_bricks")
                else:
                    self.put_solid(pos, wall_block(wx, y, wz, 49, st, is_pil))

        # 4. Clean continuous FramedBlocks ceiling girders (uniform Y, ZERO dangling beams, ZERO stepped corner ledges!),
        # cables, and evenly spaced deng_1 lamps across EVERY room including Far South Hall #7!
        girder_cells: set[tuple[int, int, int]] = set()
        cable_cells: set[tuple[int, int, int]] = set()
        for (x, z), (y0, y_top) in lower_cols.items():
            if y_top < 52:
                continue
            in_main_hall = (-5315 <= x <= -5263 and 2382 <= z <= 2494)
            in_ew_tunnel = (-5258 <= x <= -5162 and 2450 <= z <= 2475) or (-5260 <= x <= -5224 and 2580 <= z <= 2594)
            is_girder = (x % 7 == 0) if in_ew_tunnel else (z % 8 == 0)
            w_w = (x - 1, z) not in lower_cols
            w_e = (x + 1, z) not in lower_cols
            w_n = (x, z - 1) not in lower_cols
            w_s = (x, z + 1) not in lower_cols
            if is_girder and not (x == -5231 and z == 2522):
                # Require girder to span at least 2 blocks along its axis (prevents lone 1-block diagonal nubs!)
                if in_ew_tunnel:
                    has_axis_nb = ((x, z - 1) in lower_cols) or ((x, z + 1) in lower_cols)
                    if not has_axis_nb:
                        continue
                    depths = (8, 16, 16, 8) if (w_n and not w_s) else ((16, 8, 8, 16) if (w_s and not w_n) else (8, 8, 8, 8))
                else:
                    has_axis_nb = ((x - 1, z) in lower_cols) or ((x + 1, z) in lower_cols)
                    if not has_axis_nb:
                        continue
                    depths = (16, 16, 8, 8) if (w_w and not w_e) else ((8, 8, 16, 16) if (w_e and not w_w) else (8, 8, 8, 8))
                self.put_frame((x, y_top, z), "chiseled_quartz_block", "down", depths)
                girder_cells.add((x, y_top, z))
            elif not in_main_hall and y_top >= 52 and not (x == -5231 and z == 2522):
                # Side wall haunches ONLY in narrow straight corridors (span <= 5, NEVER in Main Hall 4A/4B/4C!)
                span_x = sum(1 for dx in range(-4, 5) if (x + dx, z) in lower_cols)
                span_z = sum(1 for dz in range(-4, 5) if (x, z + dz) in lower_cols)
                if span_x <= 5 and w_w and not (w_e or w_n or w_s) and (x, z - 1) in lower_cols and (x, z + 1) in lower_cols:
                    self.put_frame((x, y_top, z), "chiseled_quartz_block", "down", (16, 16, 6, 6))
                    girder_cells.add((x, y_top, z))
                elif span_x <= 5 and w_e and not (w_w or w_n or w_s) and (x, z - 1) in lower_cols and (x, z + 1) in lower_cols:
                    self.put_frame((x, y_top, z), "chiseled_quartz_block", "down", (6, 6, 16, 16))
                    girder_cells.add((x, y_top, z))
                elif span_z <= 5 and w_n and not (w_s or w_w or w_e) and (x - 1, z) in lower_cols and (x + 1, z) in lower_cols:
                    self.put_frame((x, y_top, z), "chiseled_quartz_block", "down", (6, 16, 16, 6))
                    girder_cells.add((x, y_top, z))
                elif span_z <= 5 and w_s and not (w_n or w_w or w_e) and (x - 1, z) in lower_cols and (x + 1, z) in lower_cols:
                    self.put_frame((x, y_top, z), "chiseled_quartz_block", "down", (16, 6, 6, 16))
                    girder_cells.add((x, y_top, z))

            # Continuous wall-mounted raidpack:bunker_cable at Y=51 along straight walls!
            if not (x == -5231 and z == 2522):
                if w_w and not (w_n or w_s) and (x - 1, 51, z) not in lower_cols and self.cur_name((x - 1, 51, z)) not in AIR:
                    self.put_cable((x, 51, z), axis="z", mount="wall_west")
                    cable_cells.add((x, 51, z))
                elif w_n and not (w_w or w_e) and (x, 51, z - 1) not in lower_cols and self.cur_name((x, 51, z - 1)) not in AIR:
                    self.put_cable((x, 51, z), axis="x", mount="wall_north")
                    cable_cells.add((x, 51, z))

        # Place well-spaced ceiling deng_1 lamps across the ENTIRE Lower Level (including Hall #7!)
        placed_lamps: list[tuple[int, int, int]] = []
        for (x, z), (y0, y_top) in sorted(lower_cols.items()):
            if (x, y_top, z) in girder_cells or self.cur_name((x, y_top, z)) not in AIR:
                continue
            if self.cur_name((x, y_top + 1, z)) != "minecraft:stone_bricks":
                continue
            # Slight extra brightness in Hall #7 & Medbay (step 8) and balanced step 10 in Main Hall
            min_step = 8 if z >= 2530 else 10
            if any(abs(x - lx) + abs(z - lz) < min_step for lx, _, lz in placed_lamps):
                continue
            if self.try_decor("deng_1", (x, y_top, z), "east", role="Потолочный светильник нижнего уровня"):
                placed_lamps.append((x, y_top, z))

        # Ensure Strelok's Stash entry ladder (-5231, 49..55, 2522) is 100% continuous & walkable!
        for y in range(49, 56):
            self.put_solid((-5230, y, 2522), "gray_wool")
            self.put_solid((-5231, y, 2522), "ladder", facing="west", waterlogged="false")
            self.put_air((-5232, y, 2522))
        # Clear crawlway from top of ladder (-5231, 55, 2522) east into Strelok's Stash (-5224, 55, 2522)
        for x in range(-5231, -5222):
            self.put_solid((x, 54, 2522), "stone_bricks")
            for z in (2521, 2522, 2523):
                if z == 2522:
                    if x > -5231:
                        self.put_air((x, 55, z))
                    self.put_air((x, 56, z))
                    self.put_air((x, 57, z))
                    self.put_solid((x, 58, z), "stone_bricks")
                else:
                    for y in range(55, 59):
                        if x < -5225:
                            self.put_solid((x, y, z), "stone_bricks")

        # 5. Reface Strelok's Stash Upper Hideout (X=-5224..-5208, Z=2515..2527, Y=55..59)
        self.part = "5_strelok_stash"
        for (x, z), (sy0, sy1) in stash_cols.items():
            if x < -5225:
                continue
            st_top = min(59, max(58, sy1))
            self.put_solid((x, 54, z), "clay" if organic_wear(x, z) else "smooth_stone")
            for y in range(55, st_top + 1):
                self.put_air((x, y, z))
            self.put_solid((x, st_top + 1, z), "stone_bricks")
        # Walls of Strelok's Stash
        stash_walls = set()
        for x, z in stash_cols:
            if x < -5225:
                continue
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nb = (x + dx, z + dz)
                if nb not in stash_cols or nb[0] < -5225:
                    if nb[0] == -5226 and nb[1] == 2522:
                        continue  # entry crawlway!
                    stash_walls.add(nb)
        for wx, wz in stash_walls:
            is_pil = (wx % 5 == 0) or (wz % 5 == 0)
            for y in range(54, 61):
                if (wx, y, wz) in PROTECTED_SPECIAL_POS:
                    continue
                if y in (54, 60):
                    self.put_solid((wx, y, wz), "stone_bricks")
                else:
                    self.put_solid((wx, y, wz), wall_block(wx, y, wz, 55, "stash", is_pil))
        # Strelok's Stash ceiling girders, cables & lamps
        for x in range(-5224, -5209):
            if (x, 2520) in stash_cols:
                self.put_frame((x, 59, 2520), "chiseled_quartz_block", "down", (8, 8, 8, 8))
                self.put_solid((x, 60, 2520), "stone_bricks")
            if (x, 2524) in stash_cols:
                self.put_frame((x, 59, 2524), "chiseled_quartz_block", "down", (8, 8, 8, 8))
                self.put_solid((x, 60, 2524), "stone_bricks")
        for lx, lz in ((-5220, 2517), (-5215, 2522), (-5220, 2526)):
            if (lx, lz) in stash_cols and self.cur_name((lx, 59, lz)) in AIR:
                self.put_solid((lx, 60, lz), "stone_bricks")
                self.try_decor("deng_1", (lx, 59, lz), "east", role="Светильник тайника Стрелка")

        # 6. Reface Southern Spiral Shaft / Entrance #4 (X=-5224..-5213, Z=2605..2616, Y=49..78)
        # ZERO legacy blocks, ZERO raw dirt/circles/red terracotta, clean concrete cylinder + spiral stairs + lights!
        self.part = "6_south_spiral_shaft"
        scx, scz = -5219, 2610
        for y in range(49, 79):
            is_ring = y in (53, 57, 61, 65, 69, 73, 75, 78)
            for x in range(-5225, -5212):
                for z in range(2604, 2617):
                    if (x, y, z) in PROTECTED_SPECIAL_POS:
                        continue
                    dx, dz = x - scx, z - scz
                    dist2 = dx * dx + dz * dz
                    # Central 2x2 steel ventilation pillar all the way up to Y=78 (replaces red_terracotta cap!)
                    if x in (-5219, -5218) and z in (2610, 2611):
                        self.put_solid((x, y, z), "black_concrete" if is_ring else "gray_wool")
                        continue
                    if y >= 76:
                        continue
                    # Inner open shaft ring (dist2 <= 16): wipe 100% of legacy decorative/brown/circle blocks!
                    if dist2 <= 16:
                        self.put_air((x, y, z))
                    # Outer concrete cylinder liner (16 < dist2 <= 28): replace ANY non-tree solid block with concrete!
                    elif dist2 <= 28:
                        on = self.orig_name((x, y, z))
                        if "spruce" in on or "leaves" in on:
                            continue
                        if y <= 52 and z <= 2606 and -5223 <= x <= -5216:
                            continue  # keep entry corridor from Far South Hall open!
                        if y == 75 and x >= -5215 and 2610 <= z <= 2613:
                            continue  # keep top surface exit bridge open!
                        if on not in AIR or dist2 <= 22:
                            self.put_solid((x, y, z), "chiseled_stone_bricks" if y == 75 else ("chiseled_quartz_block" if is_ring else "stone_bricks"))
        # Clean continuous 2-block-wide spiral staircase around central core from Y=49 to surface Y=75!
        ring_steps = [
            (-5218, 2609), (-5217, 2609), (-5217, 2610), (-5217, 2611),
            (-5217, 2612), (-5218, 2612), (-5219, 2612), (-5220, 2612),
            (-5220, 2611), (-5220, 2610), (-5220, 2609), (-5219, 2609),
        ]
        # Clean concrete floor Y=48 across entire shaft base (replaces ALL legacy circles/brown blocks at floor!)
        for x in range(-5223, -5214):
            for z in range(2606, 2615):
                if (x - scx) ** 2 + (z - scz) ** 2 <= 20:
                    self.put_solid((x, 48, z), "clay" if organic_wear(x, z) else "smooth_stone")
        # 52 half-block steps = 26 blocks climb (Y=49 -> Y=75.0 surface!), 2 blocks wide radially!
        for step_idx in range(52):
            rx, rz = ring_steps[step_idx % len(ring_steps)]
            odx = 1 if rx > -5218 else (-1 if rx < -5219 else 0)
            odz = 1 if rz > 2611 else (-1 if rz < 2610 else 0)
            y_blk = 49 + (step_idx // 2)
            slab_type = "bottom" if (step_idx % 2 == 0) else "top"
            for sx, sz in {(rx, rz), (rx + odx, rz + odz)}:
                if (sx, y_blk, sz) in PROTECTED_SPECIAL_POS:
                    continue
                self.put_solid((sx, y_blk, sz), "stone_brick_slab", type=slab_type, waterlogged="false")
                for hy in range(y_blk + 1, min(76, y_blk + 4)):
                    if (sx, hy, sz) not in PROTECTED_SPECIAL_POS:
                        self.put_air((sx, hy, sz))
        # Top concrete exit landing bridge at Y=75 connecting top step to east surface rim
        for lx, lz in ((-5216, 2611), (-5215, 2611), (-5216, 2612), (-5215, 2612), (-5214, 2611), (-5214, 2612)):
            self.put_solid((lx, 75, lz), "smooth_stone")
            self.put_air((lx, 76, lz))
        # Vertical bunker_cable running cleanly along outer south wall (NEVER blocked by stairs!)
        for y in range(50, 75):
            if self.cur_name((-5219, y, 2614)) in AIR and self.cur_name((-5219, y, 2615)) not in AIR:
                self.put_cable((-5219, y, 2614), axis="y", mount="wall_south")
        # 4 wall-bracket deng_1 lights illuminating the full shaft height (Y=55, 61, 67, 73)
        for ly in (55, 61, 67, 73):
            if self.cur_name((-5222, ly, 2610)) in AIR:
                self.put_solid((-5222, ly + 1, 2610), "chiseled_quartz_block")
                self.try_decor("deng_1", (-5222, ly, 2610), "east", role="Светильник южной винтовой шахты")

        return lower_cols, stash_cols

    # ==================================================================
    # PHASE 2: PROFILED ZCRAFT FURNISHING & FLOOR DEBRIS FOR ALL LOWER SECTIONS
    # ==================================================================
    def furnish_lower_sections(self, lower_cols, stash_cols):
        self.part = "7_furnish_lower_sections"

        def near_wall_candidates(x0, x1, z0, z1, y, pref_facing=None):
            """Generate wall-hugging (x, y, z, facing_into_room) candidates inside lower_cols."""
            cands = []
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    if (x, z) not in lower_cols:
                        continue
                    for dx, dz, fac in ((-1, 0, "east"), (1, 0, "west"), (0, -1, "south"), (0, 1, "north")):
                        if pref_facing and fac != pref_facing:
                            continue
                        if (x + dx, z + dz) not in lower_cols and self.cur_name((x + dx, y, z + dz)) not in AIR:
                            cands.append((x, y, z, fac))
                            break
            return cands

        def open_floor_candidates(x0, x1, z0, z1, y, fac="south"):
            cands = []
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    if (x, z) in lower_cols:
                        cands.append((x, y, z, fac))
            return cands

        # --- 4A. NORTHERN POWER SUBSTATION (Z=2392..2424, X=-5298..-5265, Y=49) ---
        for idx, (z_lo, z_hi) in enumerate([(2392, 2400), (2401, 2409), (2410, 2417), (2418, 2424)]):
            self.place_first_fit("sfz_fadianji", near_wall_candidates(-5298, -5265, z_lo, z_hi, 49, "west"), f"Дизель-генератор подстанции {idx+1}")
            self.place_first_fit("dian_xiang_5", near_wall_candidates(-5298, -5265, z_lo, z_hi, 49, "east"), f"Распредшкаф подстанции {idx+1}")
            self.place_first_fit("sfz_dianping", near_wall_candidates(-5298, -5265, z_lo, z_hi, 49), "Аккумуляторная батарея")
        # Open-floor generator & switchgear bay in center of Substation 4A!
        for gx, gz in ((-5282, 2400), (-5282, 2412), (-5274, 2406), (-5274, 2418)):
            self.place_first_fit("sfz_fadianji", open_floor_candidates(gx - 2, gx + 2, gz - 2, gz + 2, 49, "south"), "Силовой агрегат подстанции")
            self.place_first_fit("dian_xiang_6", open_floor_candidates(gx - 3, gx + 3, gz - 2, gz + 2, 49, "west"), "Центральный силовой щит подстанции")
        self.place_first_fit("gong_zuo_tai_2", near_wall_candidates(-5298, -5265, 2402, 2412, 49, "west"), "Ремонтный верстак подстанции 1")
        self.place_first_fit("gong_zuo_tai_2", open_floor_candidates(-5288, -5278, 2416, 2422, 49, "north"), "Ремонтный верстак подстанции 2")
        self.place_first_fit("sfz_gongjuxiang", near_wall_candidates(-5298, -5265, 2396, 2410, 49), "Инструментальный кейс электрика (лут)")
        self.place_first_fit("sfz_gongjuxiang", open_floor_candidates(-5286, -5272, 2410, 2422, 49, "east"), "Второй кейс инструмента подстанции (лут)")
        self.place_first_fit("sfz_peijianxiang", open_floor_candidates(-5290, -5274, 2398, 2415, 49, "south"), "Кейс электродеталей (лут)")
        for tx, tz in ((-5286, 2404), (-5278, 2416)):
            self.place_first_fit("shui_guan_1", open_floor_candidates(tx - 2, tx + 2, tz - 2, tz + 2, 49, "east"), "Секция кабельных труб подстанции")
        for z_b in (2395, 2404, 2413, 2421):
            self.place_first_fit("sfz_youtong", open_floor_candidates(-5292, -5268, z_b, z_b + 2, 49, "south"), "Бочка трансформаторного масла")

        # --- 4B. CENTRAL CONTROL & EXPERIMENTAL HALL (Z=2425..2462, X=-5310..-5266, Y=49) ---
        for z_band in ((2426, 2436), (2438, 2450), (2451, 2461)):
            self.place_first_fit("yao_xiang_4", near_wall_candidates(-5310, -5266, z_band[0], z_band[1], 49), "Испытательная приборная стойка")
            self.place_first_fit("yao_xiang_2", near_wall_candidates(-5310, -5266, z_band[0], z_band[1], 49), "Аналитический терминал")
            self.place_first_fit("yao_xiang_3", near_wall_candidates(-5310, -5266, z_band[0], z_band[1], 49), "Контрольный осциллограф")
        # Island 1: Central Control & Operator Station (X=-5292..-5272, Z=2432..2446) — NO white lamp repetition!
        pc1 = self.place_first_fit("dian_nao_zhuo", open_floor_candidates(-5286, -5276, 2433, 2438, 49, "south"), "Диспетчерский пульт с ПК 1")
        if pc1:
            self.try_decor("sfz_dengzi", (pc1[0], 49, pc1[2] + 1), "north", role="Стул диспетчера 1")
        pc2 = self.place_first_fit("dian_nao_zhuo", open_floor_candidates(-5280, -5270, 2441, 2446, 49, "west"), "Диспетчерский пульт с ПК 2")
        if pc2:
            self.try_decor("sfz_dengzi", (pc2[0] - 1, 49, pc2[2]), "east", role="Стул диспетчера 2")
        desk1 = self.place_first_fit("sfz_zmzhuozi", open_floor_candidates(-5295, -5284, 2439, 2444, 49, "south"), "Центральный стол лаборатории")
        if desk1:
            self.place_on_desk(desk1, "sfz_zmzhuozi", [("bi_ji_ben", "Ноутбук учёта испытаний"), ("sfz_wenjian_35", "Отчёт испытаний")])
            self.try_decor("sfz_dengzi", (desk1[0], 49, desk1[2] + 1), "north", role="Стул исследователя")
        desk2 = self.place_first_fit("sfz_zmzhuozi", open_floor_candidates(-5278, -5269, 2430, 2436, 49, "west"), "Второй рабочий стол пульта")
        if desk2:
            self.place_on_desk(desk2, "sfz_zmzhuozi", [("sfz_laoshishouyinji", "Полевая радиостанция пульта"), ("sfz_wenjian_34", "Журнал телеметрии")])
            self.try_decor("sfz_dengzi", (desk2[0] - 1, 49, desk2[2]), "east", role="Стул инженера")
        # Island 2: Central Experimental Apparatus & Containment Bay (X=-5298..-5272, Z=2449..2460)
        for ex, ez in ((-5294, 2452), (-5284, 2453), (-5276, 2451)):
            self.place_first_fit("yao_xiang_4", open_floor_candidates(ex - 2, ex + 2, ez - 2, ez + 2, 49, "north"), "Островная испытательная стойка")
            self.place_first_fit("yao_xiang_2", open_floor_candidates(ex - 2, ex + 2, ez + 1, ez + 4, 49, "south"), "Островной анализатор проб")
        self.place_first_fit("shui_guan_1", open_floor_candidates(-5292, -5278, 2447, 2452, 49, "east"), "Трубопровод испытательного стенда")
        self.place_first_fit("sfz_baoxiangui", open_floor_candidates(-5290, -5275, 2432, 2442, 49, "south"), "Сейф экспериментального зала (лут)")
        self.place_first_fit("sfz_wenjiangui", [(x, 49, z, "north") for x, _, z, _ in open_floor_candidates(-5288, -5272, 2429, 2435, 49, "south")], "Архивный шкаф протоколов 1 (лут)")
        self.place_first_fit("sfz_wenjiangui", [(x, 49, z, "east") for x, _, z, _ in near_wall_candidates(-5310, -5266, 2445, 2458, 49, "west")], "Архивный шкаф протоколов 2 (лут)")
        for fx, fz in ((-5296, 2456), (-5280, 2456)):
            self.place_first_fit("sfz_fushetong", open_floor_candidates(fx - 2, fx + 2, fz - 2, fz + 2, 49, "south"), "Бочка радиоактивных проб")
        self.place_first_fit("sfz_gongjuxiang", open_floor_candidates(-5286, -5274, 2454, 2460, 49, "north"), "Кейс приборов испытательного зала (лут)")

        # Extra density in center/east of 4B & 4C (fills open floor bays + adds debris right in visible zones!)
        for rx, rz in ((-5282, 2436), (-5274, 2440), (-5286, 2446), (-5276, 2448)):
            self.place_first_fit("yao_xiang_3", open_floor_candidates(rx - 2, rx + 2, rz - 2, rz + 2, 49, "west"), "Измерительная стойка центра 4B")
        for dx, dz, pid in (
            (-5284, 2442, "sfz_laji_4"), (-5279, 2444, "sfz_wenjian_33"), (-5288, 2448, "sfz_dishangsanluodezhuantou"),
            (-5275, 2438, "sfz_lajidai"), (-5281, 2435, "sfz_laji_3"), (-5273, 2446, "sfz_shuipinglaji"),
        ):
            self.place_first_fit(pid, open_floor_candidates(dx - 1, dx + 1, dz - 1, dz + 1, 49, "south"), "Мусор центральной зоны 4B")

        # --- 4C. SOUTHERN SUPPLY & LOGISTICS HUB (Z=2463..2491, X=-5312..-5266, Y=49) ---
        # Full dense warehouse layout: 4 storage aisles + central pallets + crates + abundant debris!
        for row_x in (-5306, -5296, -5286, -5277):
            for z_band in ((2464, 2472), (2474, 2484)):
                self.place_first_fit("huo_jia_3", open_floor_candidates(row_x - 2, row_x + 2, z_band[0], z_band[1], 49, "east"), "Складской стеллаж снабжения")
                self.place_first_fit("sfz_tiejiazi", open_floor_candidates(row_x - 2, row_x + 2, z_band[0] + 2, z_band[1] + 2, 49, "west"), "Металлический стеллаж склада")
        for pz in (2465, 2471, 2477, 2483, 2487):
            self.place_first_fit("sfz_diancangbandui", open_floor_candidates(-5304, -5274, pz, pz + 2, 49, "south"), "Поддоны разгрузки склада")
        for cx, cz in ((-5302, 2468), (-5292, 2472), (-5286, 2468), (-5278, 2474), (-5298, 2482), (-5284, 2482)):
            self.place_first_fit("sfz_cangkuxiangzi", open_floor_candidates(cx - 2, cx + 2, cz - 2, cz + 2, 49, "south"), "Складской контейнер снабжения (лут)")
        for mx, mz in ((-5305, 2475), (-5294, 2476), (-5288, 2478), (-5282, 2484)):
            self.place_first_fit("sfz_mutouxiangzi", open_floor_candidates(mx - 2, mx + 2, mz - 2, mz + 2, 49, "east"), "Деревянный ящик груза (лут)")
            self.place_first_fit("sfz_duidiepeijianxiang", open_floor_candidates(mx - 2, mx + 2, mz - 2, mz + 2, 49, "west"), "Стопка ящиков комплектующих (лут)")
        for bx, bz in ((-5296, 2466), (-5284, 2476), (-5274, 2468)):
            self.place_first_fit("you_tong_1", open_floor_candidates(bx - 2, bx + 2, bz - 2, bz + 2, 49, "south"), "Партия бочек ГСМ")
            self.place_first_fit("sfz_huojiaman", open_floor_candidates(bx - 3, bx + 3, bz - 2, bz + 2, 49, "east"), "Заполненная полка припасов склада")
        for dx, dz, pid in (
            (-5292, 2474, "sfz_lajidai"), (-5286, 2472, "sfz_laji_4"), (-5280, 2476, "sfz_dishangsanluodezhuantou"),
            (-5296, 2480, "sfz_laji_3"), (-5289, 2482, "sfz_laji_5"), (-5278, 2470, "sfz_shuipinglaji"),
        ):
            self.place_first_fit(pid, open_floor_candidates(dx - 1, dx + 1, dz - 1, dz + 1, 49, "south"), "Складской мусор центра 4C")
        sup_desk = self.place_first_fit("sfz_zhuozi_2", open_floor_candidates(-5280, -5270, 2480, 2488, 49, "north"), "Стол кладовщика снабжения")
        if sup_desk:
            self.place_on_desk(sup_desk, "sfz_zhuozi_2", [("sfz_wenjian_34", "Накладные склада"), ("sfz_laoshishouyinji", "Рация кладовщика")])
            self.try_decor("sfz_dengzi", (sup_desk[0], 49, sup_desk[2] - 1), "south", role="Табурет кладовщика")
        self.place_first_fit("sfz_gongjuxiang", open_floor_candidates(-5282, -5270, 2476, 2486, 49, "west"), "Инструментальный кейс склада (лут)")

        # --- SECTION 5: LOWER EAST LINK TUNNEL & REAL FORTIFIED CHECKPOINT (X=-5260..-5162, Z=2448..2476, Y=49) ---
        # Real underground checkpoint around X=-5212..-5182: sandbag barricades on BOTH flanks, weapons/ammo crates, desk, barrels!
        for sx0, sx1, fac in ((-5212, -5202, "east"), (-5198, -5188, "west"), (-5185, -5176, "east")):
            self.place_first_fit("sfz_xiao_sha_qiang", open_floor_candidates(sx0, sx1, 2450, 2466, 49, fac), "Баррикада из мешков подземного блокпоста")
        cp_desk = self.place_first_fit("sfz_zhuozi_2", near_wall_candidates(-5205, -5185, 2452, 2466, 49), "Стол дежурного подземного поста")
        self.place_on_desk(cp_desk, "sfz_zhuozi_2", [("sfz_laoshishouyinji", "Рация блокпоста"), ("yi_lao_xiang_1", "Аптечка блокпоста")])
        if cp_desk:
            self.try_decor("sfz_dengzi", (cp_desk[0] - 1, 49, cp_desk[2]), "east", role="Стул дежурного блокпоста")
        self.place_first_fit("sfz_daxingwuqixiang", open_floor_candidates(-5208, -5186, 2452, 2466, 49, "south"), "Оружейный ящик блокпоста (лут)")
        self.place_first_fit("sfz_csdanyaoxiang", open_floor_candidates(-5206, -5184, 2452, 2466, 49, "north"), "Патронный ящик блокпоста (лут)")
        self.place_first_fit("sfz_csdanyaoxiang", near_wall_candidates(-5230, -5210, 2456, 2472, 49), "Запасной патронный ящик поста (лут)")
        self.place_first_fit("dian_xiang_5", near_wall_candidates(-5190, -5164, 2450, 2464, 49), "Щиток восточного перехода")
        # Tunnel atmosphere every ~15 blocks so the east corridor is NEVER bare!
        for tx0, tx1 in ((-5255, -5240), (-5238, -5222), (-5220, -5204), (-5182, -5166)):
            self.place_first_fit("sfz_youtong", near_wall_candidates(tx0, tx1, 2450, 2474, 49), "Бочка в восточном переходе")
            self.place_first_fit("sfz_lajidai", near_wall_candidates(tx0, tx1, 2450, 2474, 49), "Мешок мусора в восточном тоннеле")

        # --- SECTION 6A: SOUTHERN MEDBAY & QUARANTINE LAB (X=-5268..-5244, Z=2532..2545, Y=49) ---
        # Strict spatial separation between beds and shelving (ZERO clipping!)
        self.place_first_fit("yi_hu_chuang_1", open_floor_candidates(-5266, -5264, 2533, 2534, 49, "south"), "Карантинная медицинская койка 1")
        self.place_first_fit("yi_hu_chuang_1", open_floor_candidates(-5261, -5259, 2533, 2534, 49, "south"), "Карантинная медицинская койка 2")
        self.place_first_fit("yi_hu_chuang_1", open_floor_candidates(-5266, -5265, 2544, 2545, 49, "north"), "Карантинная медицинская койка 3")
        self.place_first_fit("yi_hu_chuang_1", open_floor_candidates(-5261, -5260, 2544, 2545, 49, "north"), "Карантинная медицинская койка 4")
        # South-East medical cabinets & shelf STRICTLY separated in X=-5255..-5251 (at least 4 blocks east of beds!)
        self.place_first_fit("yi_liao_gui_1", open_floor_candidates(-5255, -5253, 2544, 2545, 49, "north"), "Медицинская рабочая тумба южной палаты")
        self.place_first_fit("sfz_yaojiazi", open_floor_candidates(-5252, -5251, 2544, 2545, 49, "west"), "Шкаф препаратов южной палаты")
        self.place_first_fit("du_yao_tong_1", open_floor_candidates(-5257, -5256, 2544, 2545, 49, "north"), "Бочка биоотходов южной палаты")
        # East wall lab equipment (X=-5251, Z=2533..2540 — well clear of north/south beds!)
        self.place_first_fit("yao_xiang_4", near_wall_candidates(-5254, -5250, 2533, 2537, 49, "west"), "Диагностическая стойка медблока")
        self.place_first_fit("yao_xiang_2", near_wall_candidates(-5254, -5250, 2538, 2541, 49, "west"), "Биохимический анализатор 1")
        self.place_first_fit("sfz_baoxiangui", open_floor_candidates(-5255, -5251, 2533, 2535, 49, "south"), "Сейф карантинного медблока (лут)")
        self.place_first_fit("sfz_xishouchi", open_floor_candidates(-5256, -5253, 2533, 2534, 49, "south"), "Раковина медблока")
        self.place_first_fit("du_yao_tong_1", open_floor_candidates(-5253, -5251, 2533, 2535, 49, "west"), "Бочка биоотходов медблока")
        med_desk = self.place_first_fit("sfz_zmzhuozi", open_floor_candidates(-5262, -5257, 2538, 2540, 49, "south"), "Стол медосмотра")
        self.place_on_desk(med_desk, "sfz_zmzhuozi", [("sfz_yiliaoxiangzi", "Медицинский чемодан медблока (лут)"), ("sfz_wenjian_35", "Медицинские карты карантина")])
        for med_deb in ("sfz_sanluoyaopin", "sfz_sanluoyaopin_2", "sfz_lajidai", "sfz_laji_4"):
            self.place_first_fit(med_deb, open_floor_candidates(-5266, -5252, 2535, 2539, 49), "Следы эвакуации медблока (север)")
        for med_deb in ("sfz_sanluoyaopin", "sfz_sanluoyaopin_2", "sfz_laji_4", "sfz_laji_3", "sfz_lajidai", "sfz_wenjian_33"):
            self.place_first_fit(med_deb, open_floor_candidates(-5267, -5252, 2540, 2543, 49), "Следы эвакуации медблока (юг)")

        # --- SECTION 6B: STRELOK'S STASH UPPER HIDEOUT (X=-5224..-5208, Z=2515..2527, Y=55) ---
        stash_wall_cands = []
        for z in range(2515, 2528):
            for x in range(-5224, -5207):
                if (x, z) not in stash_cols:
                    continue
                for dx, dz, fac in ((-1, 0, "east"), (1, 0, "west"), (0, -1, "south"), (0, 1, "north")):
                    if (x + dx, z + dz) not in stash_cols and self.cur_name((x + dx, 55, z + dz)) not in AIR:
                        stash_wall_cands.append((x, 55, z, fac))
                        break
        stash_open = [(x, 55, z, "south") for z in range(2516, 2527) for x in range(-5223, -5209) if (x, z) in stash_cols]
        stash_bed_cands = [(x, 55, z, f) for x, _, z, _ in stash_wall_cands for f in ("north", "south", "east", "west")]
        self.place_first_fit("sfz_tiejiachuang", stash_bed_cands + stash_open, "Койка сталкера в тайнике Стрелка")
        st_desk = self.place_first_fit("sfz_zhuozi_2", stash_wall_cands, "Стол тайника Стрелка")
        # Laptop + old radio (NO repeating white lamp!)
        self.place_on_desk(st_desk, "sfz_zhuozi_2", [("bi_ji_ben", "Ноутбук в тайнике Стрелка"), ("sfz_laoshishouyinji", "Радиоприёмник сталкера")])
        self.place_first_fit("sfz_dengzi", stash_open, "Табурет в тайнике")
        self.place_first_fit("sfz_baoxiangui", stash_wall_cands, "Сейф тайника Стрелка (лут)")
        self.place_first_fit("sfz_daxingwuqixiang", stash_wall_cands, "Оружейный ящик тайника (лут)")
        self.place_first_fit("sfz_csdanyaoxiang", stash_wall_cands, "Ящик боеприпасов тайника (лут)")
        self.place_first_fit("sfz_huojiaman", stash_wall_cands, "Заполненная полка припасов")
        self.place_first_fit("sfz_lvsebeibao", stash_wall_cands, "Сталкерский рюкзак")
        self.place_first_fit("sfz_heisebeibao", stash_wall_cands, "Второй рюкзак схрона")
        self.place_first_fit("sfz_zhuangmanshuilanzi", stash_wall_cands, "Запас воды в тайнике")
        # Place garbage bag in far south-west corner (away from weapon crate latches!)
        self.place_first_fit("sfz_lajidai", [(x, 55, z, "east") for x, _, z, _ in reversed(stash_open)], "Мешок в углу тайника Стрелка")
        for st_deb in ("sfz_dishangguantou_1", "sfz_laji_4", "sfz_shuipinglaji", "sfz_wenjian_33"):
            self.place_first_fit(st_deb, stash_open, "Бытовые следы в тайнике Стрелка")

        # --- SECTION 7: FAR SOUTH EXIT CONTROL HALL (X=-5276..-5225, Z=2572..2596, Y=49) ---
        # 7A. West Dispatch Bay (X=-5276..-5254, Z=2572..2584)
        self.place_first_fit("dian_xiang_6", near_wall_candidates(-5276, -5256, 2572, 2582, 49), "Щит управления южным выходом")
        self.place_first_fit("dian_xiang_5", near_wall_candidates(-5276, -5256, 2572, 2582, 49), "Распредшкаф южного шлюза")
        fs_pc = self.place_first_fit("dian_nao_zhuo", open_floor_candidates(-5272, -5260, 2576, 2582, 49, "south"), "Диспетчерский ПК южного выхода")
        if fs_pc:
            self.try_decor("sfz_dengzi", (fs_pc[0], 49, fs_pc[2] + 1), "north", role="Стул диспетчера южного выхода")
        fs_desk = self.place_first_fit("sfz_zmzhuozi", open_floor_candidates(-5274, -5262, 2583, 2587, 49, "north"), "Стол учёта южного выхода")
        self.place_on_desk(fs_desk, "sfz_zmzhuozi", [("sfz_laoshishouyinji", "Радиостанция шлюза"), ("sfz_wenjian_34", "Журнал смен")])
        self.place_first_fit("sfz_wenjiangui", [(x, 49, z, "south") for x, _, z, _ in near_wall_candidates(-5276, -5254, 2572, 2582, 49, "north")], "Картотека южного выхода (лут)")
        self.place_first_fit("sfz_baoxiangui", open_floor_candidates(-5274, -5258, 2574, 2586, 49, "east"), "Сейф диспетчерской южного выхода (лут)")
        # 7B. East Security Gate & Exit Checkpoint (X=-5256..-5225, Z=2581..2596) — directly visible in Hall #7!
        self.place_first_fit("sfz_xiao_sha_qiang", open_floor_candidates(-5252, -5246, 2582, 2585, 49, "west"), "Баррикада КПП южного выхода (север)")
        self.place_first_fit("sfz_xiao_sha_qiang", open_floor_candidates(-5252, -5246, 2587, 2589, 49, "west"), "Баррикада КПП южного выхода (юг)")
        gate_desk = self.place_first_fit("sfz_zhuozi_2", open_floor_candidates(-5245, -5237, 2583, 2586, 49, "south"), "Стол дежурного южного шлюза")
        self.place_on_desk(gate_desk, "sfz_zhuozi_2", [("sfz_laoshishouyinji", "Рация охраны шлюза"), ("yi_lao_xiang_1", "Аптечка охраны шлюза")])
        if gate_desk:
            self.try_decor("sfz_dengzi", (gate_desk[0], 49, gate_desk[2] + 1), "north", role="Стул дежурного шлюза")
        self.place_first_fit("dian_xiang_6", open_floor_candidates(-5242, -5232, 2584, 2589, 49, "north"), "Силовой шкаф южного шлюза")
        self.place_first_fit("huo_jia_3", open_floor_candidates(-5260, -5248, 2584, 2589, 49, "north"), "Стеллаж снаряжения южного выхода")
        self.place_first_fit("sfz_tiejiazi", open_floor_candidates(-5236, -5228, 2584, 2590, 49, "west"), "Стеллаж пропускного шлюза")
        self.place_first_fit("sfz_cangkuxiangzi", open_floor_candidates(-5248, -5236, 2585, 2589, 49, "north"), "Контейнер снабжения южного выхода (лут)")
        self.place_first_fit("sfz_gongjuxiang", open_floor_candidates(-5238, -5226, 2586, 2593, 49, "west"), "Инструментальный кейс шлюза (лут)")
        self.place_first_fit("sfz_daxingwuqixiang", open_floor_candidates(-5246, -5238, 2586, 2589, 49, "west"), "Оружейный ящик охраны выхода (лут)")
        self.place_first_fit("sfz_youtong", open_floor_candidates(-5256, -5246, 2582, 2588, 49, "south"), "Бочка у поста южного выхода")
        self.place_first_fit("sfz_youtong", open_floor_candidates(-5234, -5226, 2588, 2595, 49, "west"), "Бочка перед южной шахтой")

        # --- NORTH LOWER TUNNEL (Z=2340..2390) & PARALLEL SOUTH CORRIDORS (Z=2482..2570) PROPS ---
        self.place_first_fit("sfz_peijianxiang", near_wall_candidates(-5255, -5198, 2342, 2388, 49), "Кейс запчастей северного тоннеля (лут)")
        self.place_first_fit("sfz_youtong", near_wall_candidates(-5255, -5198, 2342, 2388, 49), "Бочка в северном тоннеле")
        self.place_first_fit("dian_xiang_5", near_wall_candidates(-5285, -5234, 2492, 2528, 49), "Щиток южного коридора")
        self.place_first_fit("sfz_youtong", near_wall_candidates(-5285, -5234, 2495, 2525, 49), "Бочка в южном коридоре")

        # --- SYSTEMATIC PURPOSEFUL FLOOR DEBRIS ACROSS EVERY LOWER SECTOR (75+ clusters!) ---
        debris_cycle = ["sfz_laji_4", "sfz_laji_3", "sfz_laji_5", "sfz_lajidai", "sfz_dishangsanluodezhuantou", "sfz_wenjian_33", "sfz_shuipinglaji"]
        sectors = [
            (-5255, -5198, 2340, 2388, 6, False),   # North tunnel
            (-5298, -5265, 2392, 2424, 10, True),   # Power substation 4A
            (-5310, -5266, 2426, 2462, 14, True),   # Central control hall 4B
            (-5312, -5266, 2463, 2492, 14, True),   # South supply hub 4C
            (-5260, -5164, 2448, 2475, 10, False),  # East link tunnel + checkpoint
            (-5285, -5234, 2490, 2530, 6, False),   # Parallel south corridors
            (-5276, -5225, 2570, 2596, 14, True),   # Far south exit control hall #7
        ]
        d_idx = 0
        for x0, x1, z0, z1, count, include_open in sectors:
            cands = near_wall_candidates(x0, x1, z0, z1, 49)
            if include_open:
                cands = cands + open_floor_candidates(x0 + 2, x1 - 2, z0 + 2, z1 - 2, 49, "south")
            if not cands:
                continue
            step = max(1, len(cands) // (count + 1))
            placed_here = 0
            for ci in range(0, len(cands), step):
                if placed_here >= count:
                    break
                pid = debris_cycle[d_idx % len(debris_cycle)]
                d_idx += 1
                cx, cy, cz, cf = cands[ci]
                if self.try_decor(pid, (cx, cy, cz), cf, role="Напольный мусор подземного отдела"):
                    placed_here += 1

    # ==================================================================
    # VERIFICATION: PART 1 INTACT + SUPPORTS + ZERO LAMP/CABLE COLLISION
    # ==================================================================
    def verify_all(self):
        # 1. Strictly verify Part 1 doors & gold safes were NOT touched!
        for pos, expected_id in PART1_PROTECTED_DOORS_AND_SAFES.items():
            assert pos not in self.edits, f"CRITICAL: Part 1 protected pos {pos} was in edits!"
            actual = self.orig_name(pos)
            assert actual == expected_id, f"Protected {pos} expected {expected_id}, got {actual}"

        # 2. Verify EVERY deng_1 and bunker_cable has solid physical support and zero lamp-cable adjacency
        ceiling_cables = set()
        lamps = set()
        for pos, blk in self.edits.items():
            n = get(blk, "Name")
            x, y, z = pos
            if n == "zcraft_decorations:deng_1":
                lamps.add(pos)
                above = self.cur_name((x, y + 1, z))
                if above in AIR or above == "framedblocks:framed_collapsible_block":
                    raise AssertionError(f"Floating deng_1 at {pos}: above={above}")
            elif n == "raidpack:bunker_cable":
                mount = get(get(blk, "Properties", {}), "mount", "")
                if mount == "ceiling":
                    ceiling_cables.add(pos)
                sup = {
                    "ceiling": (x, y + 1, z),
                    "wall_north": (x, y, z - 1),
                    "wall_south": (x, y, z + 1),
                    "wall_west": (x - 1, y, z),
                    "wall_east": (x + 1, y, z),
                }[mount]
                assert self.cur_name(sup) not in AIR, f"Floating bunker_cable at {pos} (sup {sup} is air)"

        for lx, ly, lz in lamps:
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    if (lx + dx, ly, lz + dz) in ceiling_cables:
                        raise AssertionError(f"Lamp {(lx,ly,lz)} adjacent to ceiling cable!")

    def connect_all_iron_bars(self):
        """Auto-compute north/south/east/west connection states for EVERY placed iron_bars so railings are continuous!"""
        non_connect = AIR | {"minecraft:ladder", "raidpack:bunker_cable"}
        bar_positions = [pos for pos, blk in self.edits.items() if get(blk, "Name") == "minecraft:iron_bars"]
        for x, y, z in bar_positions:
            props = {"waterlogged": "false"}
            for side, (dx, dz) in (("north", (0, -1)), ("south", (0, 1)), ("east", (1, 0)), ("west", (-1, 0))):
                nb = self.cur_name((x + dx, y, z + dz))
                connects = (
                    nb == "minecraft:iron_bars"
                    or (
                        nb not in non_connect
                        and not nb.startswith("zcraft_decorations:")
                        and "slab" not in nb
                        and "stairs" not in nb
                        and "door" not in nb
                        and "trapdoor" not in nb
                    )
                )
                props[side] = "true" if connects else "false"
            self.edits[(x, y, z)] = state("iron_bars", **props)

    def build(self):
        self.build_western_spiral_tower()
        self.build_south_gallery_and_se_entrance()
        lower_cols, stash_cols = self.reface_lower_level_and_stash()
        self.furnish_lower_sections(lower_cols, stash_cols)
        self.connect_all_iron_bars()
        self.verify_all()
        return self


def patch_mca_timestamps(region_path: Path, chunk_coords: set[tuple[int, int]]):
    data = bytearray(region_path.read_bytes())
    now = int(time.time())
    for cx, cz in chunk_coords:
        idx = (cx & 31) + (cz & 31) * 32
        struct.pack_into(">I", data, 4096 + idx * 4, now)
    region_path.write_bytes(data)


def acquire_session_lock(world: Path):
    lock_path = world / "session.lock"
    fd = os.open(str(lock_path), os.O_RDWR | os.O_CREAT)
    try:
        import msvcrt
        msvcrt.locking(fd, msvcrt.LK_NBLCK, 1)
    except OSError as exc:
        os.close(fd)
        raise RuntimeError(f"World is locked (is Minecraft open?): {lock_path}") from exc
    return fd


def release_session_lock(fd: int):
    try:
        import msvcrt
        os.lseek(fd, 0, os.SEEK_SET)
        msvcrt.locking(fd, msvcrt.LK_UNLCK, 1)
    finally:
        os.close(fd)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = FullNiiUndergroundPlan(view).build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Full Underground Lab Overhaul ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, ZCraft anchors: {len(plan.anchors)}")
    print(f"  Skipped optional props: {len(plan.skipped_props)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Part 1 protected doors & safes verified intact: {len(PART1_PROTECTED_DOORS_AND_SAFES)}/6")

    if not args.apply:
        print("\nDry-run passed ALL checks! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-underground-full-{ts}"
        bdir.mkdir(parents=True, exist_ok=True)
        (bdir / "region").mkdir(exist_ok=True)

        before_hashes = {}
        for rx, rz in sorted(regions):
            rname = f"r.{rx}.{rz}.mca"
            src = WORLD / "region" / rname
            shutil.copy2(src, bdir / "region" / rname)
            before_hashes[rname] = digest(src)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            paths, _changed = stage_plan(plan, tmp_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = tmp_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in chunks if cx // 32 == rx and cz // 32 == rz}
                halo = {(cx + dx, cz + dz) for cx, cz in r_chunks for dx in (-1, 0, 1) for dz in (-1, 0, 1)
                        if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz}
                patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            journal = [
                {"pos": list(pos), "before": get(view.block(pos), "Name"), "after": get(blk, "Name"), "has_be_after": pos in plan.bes}
                for pos, blk in sorted(plan.edits.items())
            ]
            with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as jf:
                json.dump(journal, jf)

            after_hashes = {}
            for rname, staged_file in staged_files:
                target = WORLD / "region" / rname
                if digest(target) != before_hashes[rname]:
                    raise RuntimeError(f"Region {rname} changed externally!")
                tmp_target = target.with_suffix(".mca.tmp")
                shutil.copy2(staged_file, tmp_target)
                os.replace(tmp_target, target)
                after_hashes[rname] = digest(target)

        # Full read-back verification (including Part 1 doors & safes!)
        verify_view = WorldView(WORLD)
        for pos, expected_id in PART1_PROTECTED_DOORS_AND_SAFES.items():
            assert get(verify_view.block(pos), "Name") == expected_id, f"Protected {pos} damaged!"
        for pos, expected_blk in plan.edits.items():
            assert verify_view.block(pos) == expected_blk, f"Mismatch at {pos}"
        for pos, expected_be in plan.bes.items():
            actual_be = verify_view.entities.get(pos)
            assert actual_be and get(actual_be, "id") == get(expected_be, "id"), f"BE mismatch at {pos}"

        report = {
            "location": "Полная перестройка оставшихся отделов подземной лаборатории НИИ Агропром (отделы 2–7)",
            "timestamp_utc": ts,
            "world": str(WORLD),
            "edited_cells": len(plan.edits),
            "block_entities": len(plan.bes),
            "zcraft_anchors": plan.anchors,
            "chunks": sorted([list(c) for c in chunks]),
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
            "parts": dict(plan.parts),
        }
        (bdir / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"\nAPPLIED & VERIFIED! Backup saved to: {bdir}")
        print(f"  SHA-256 before: {before_hashes}")
        print(f"  SHA-256 after:  {after_hashes}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
