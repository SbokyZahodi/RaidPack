"""Pass B targeted rework for NII Agroprom Underground Laboratory in saves/projecty-world:
Strelok's Stash shaft & interior rebuild, all 4 shafts/stairwells 3D reachability verification & fixes,
and full 3D visual-model + collision-proxy furniture audit & remediation across the entire lower level.

Scope (strictly preserves Part 1, 6 protected Part 1 blocks, and all Pass A corridor fixes):
  1. Strelok's Stash ladder shaft & approach (-5236..-5225, Z=2519..2525, Y=48..58):
     - Removes blocking stone_bricks slab at (-5231, 54, 2522) and invalid floating ladder at (-5231, 55, 2522).
     - Builds a continuous 6-block ladder at (-5231, 49..54, 2522) [facing=west] backed by solid wall at
       (-5230, 49..54, 2522) on every Y, with enclosed concrete shaft back wall at X=-5232 (zero fall pit!).
     - Replaces legacy jungle_planks/jungle_stairs shaft lining with clean bunker concrete & widens the
       top entry passage (-5230..-5225, Z=2521..2522, Y=55..57) to 2x3 with flush smooth_stone floor at Y=54.
     - Cleans the approach room (-5236..-5230, Z=2520..2524, Y=48..53): removes checkerboard clay, purges the
       1-block cable stub at (-5231, 51, 2523), extends the north wall cable into the east wall, and replaces
       conflicting depth=6 perimeter ceiling haunches with a clean wall-to-wall depth=8 girder at X=-5234.
  2. West Spiral Tower blockage fix (-5199..-5194, Z=2354..2358, Y=55..62, strictly X <= -5194 outside Part 1):
     - Removes two mid-staircase floating lamp+block obstructions at (-5195, 55..56, 2357) and
       (-5197, 61..62, 2355) that blocked the spiral ascent from Y=54 to the Y=62 landing.
     - Verifies ALL 4 lab shafts (Strelok's Stash, West Spiral Tower, SE Shaft/Entrance #3, South Spiral
       Shaft/Entrance #4) via full 3D 1x2x1 player reachability BFS!
  3. Complete Strelok's Stash architecture & interior rebuild (-5225..-5208, Z=2514..2528, Y=54..60):
     - Removes the asymmetric stray brick pillar (-5223, 55..59, 2516) that collided with the NW corner,
       patches raw stone wall holes, adds proper wall-anchored end haunches on the Y=59 ceiling girders
       (Z=2520, Z=2524), ensures solid stone_bricks slab at Y=60, and replaces 1x1 floor clay checkerboard
       with smooth_stone + 2 small coherent damp patches.
     - Rebuilds interior around a wide clear E-W circulation spine (Z=2520..2523):
       * NW sleeping corner: bunk bed sfz_tiejiachuang (facing=north) at (-5224, 55, 2515) with 0% wall/pillar
         overlap + green stalker backpack (-5223, 55, 2515) + ration cans (-5223, 55, 2517).
       * Center-South command desk: 3-block desk sfz_zmzhuozi (facing=north) at (-5217, 55, 2527) against south
         wall with desk lamp (-5218, 56, 2527), laptop bi_ji_ben (-5217, 56, 2527, screen facing north), and
         radio sfz_laoshishouyinji (-5216, 56, 2527) — all 3 100% supported (0 floating in audit_floating_props!).
         Chair sfz_dengzi (facing=south) placed cleanly at (-5217, 55, 2526) directly facing the desk on clean
         floor (zero ammo crate under legs!), plus papers & bottle beside the desk.
       * Center-North armory/storage wall: safe sfz_baoxiangui (-5220, 55, 2515), supply shelf sfz_huojiaman
         (-5219, 55, 2515), ammo crate sfz_csdanyaoxiang (-5217, 55, 2515), black backpack (-5216, 55, 2515),
         supply shelf (-5215, 55, 2515), and floor debris (-5214, 55, 2516).
       * SW alcove weapon crate: sfz_daxingwuqixiang (facing=north) at (-5223, 55, 2527) fitting cleanly inside
         the 3x2 SW alcove with 0% wall clipping.
       * East storage & clutter: water crate (-5212, 55, 2515), supply rack (-5210, 55, 2516, facing=west),
         and coherent SE trash cluster (-5210..-5211, 55, 2525).
  4. Full 3D visual-model + proxy furniture audit & fixes across the entire lower level (Y=49..60):
     - Fixes all wall-clipping props (>0.08 blocks penetration): Medbay north beds (-5266/-5261, 49, 2533 -> 2534),
       Medbay south cabinets shifted flush to south wall Z=2545, East Link large weapon crate (-5188, 49, 2454 -> 2455),
       Substation 4A peijianxiang (-5289 -> -5288, 49, 2398), dian_xiang_6 (-5281, 49, 2398 flipped east),
       gong_zuo_tai_2 (-5281 -> -5282, 49, 2403), Warehouse 4C diancangbandui (-5304 -> -5303, 49, 2487) and
       prop-on-prop overlap (-5304, 49, 2465 -> 2464).
     - Fixes all wall-facing / front-blocked cabinets & panels: Lab 4B wenjiangui (-5298, 49, 2445 -> west),
       Checkpoint wenjiangui (-5263, 49, 2573 -> north), Warehouse 4C huojiaman (-5299, 49, 2464 -> south) &
       tiejiazi (-5276, 49, 2483 -> south), and Substation 4A generator-facing dian_xiang_6 panels
       ((-5282, 49, 2410), (-5275, 49, 2404), (-5275, 49, 2416) -> east).

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp update, and full read-back verification.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict, deque
from datetime import datetime, timezone
import gzip
import json
import math
import os
from pathlib import Path
import shutil
import struct
import sys
import tempfile
import time
import zipfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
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
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"
JAR_PATH = INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar"
SHAPES_PATH = INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz"

FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
BANNED_MATERIALS = {"minecraft:coal_block", "minecraft:barrel"}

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

NON_WALL_BLOCKS = AIR | {
    "raidpack:bunker_cable",
    "minecraft:ladder",
    "minecraft:iron_bars",
    "minecraft:water",
    "framedblocks:framed_collapsible_block",
}


def is_in_part1(x: int, y: int, z: int) -> bool:
    return -5193 <= x <= -5145 and 55 <= y <= 69 and 2323 <= z <= 2378


def is_solid_full_wall(name: str) -> bool:
    if name in NON_WALL_BLOCKS:
        return False
    if name.startswith("zcraft_decorations:"):
        return False
    if "slab" in name or "stairs" in name or "door" in name or "trapdoor" in name:
        return False
    return True


def is_solid_arch_for_overlap(name: str) -> bool:
    if name in AIR or name in (
        "raidpack:bunker_cable",
        "minecraft:ladder",
        "minecraft:iron_bars",
        "minecraft:water",
        "zcraft_decorations:collision_proxy",
    ):
        return False
    if name.startswith("zcraft_decorations:"):
        return False
    return True


def make_collapsible_state(face: str, rot_split: bool = False) -> dict:
    return state(
        "framedblocks:framed_collapsible_block",
        face=face,
        glowing="false",
        propagates_skylight="false",
        rot_split_line="true" if rot_split else "false",
        waterlogged="false",
    )


def make_collapsible_be(
    x: int, y: int, z: int, material: str, face: str, depths: tuple[int, int, int, int]
) -> dict:
    full = material if ":" in material else "minecraft:" + material
    if full in BANNED_MATERIALS:
        raise ValueError(f"Banned camo material: {full}")
    if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths) or max(depths) == 0:
        raise ValueError(f"Invalid depths {depths} at {(x, y, z)}")
    offsets = sum((16 - d) << (5 * i) for i, d in enumerate(depths))
    return {
        "id": (8, "framedblocks:framed_collapsible_block"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, {"Name": (8, full)})}),
        "face": (3, FACES[face]),
        "offsets": (3, offsets),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


class ZCraftGeometryDB:
    """Exact visual-element (following parent JSONs) and collision-shape geometry database."""

    def __init__(self):
        self.jar = zipfile.ZipFile(JAR_PATH)
        self.jar_names = set(self.jar.namelist())
        self.shapes = json.loads(gzip.decompress(SHAPES_PATH.read_bytes()))["entries"]
        self._vis_cache: dict[tuple[str, str], list[tuple[float, float, float, float, float, float]]] = {}

    def _load_elements(self, model_ref: str) -> list[dict]:
        ref = model_ref.split(":", 1)[-1]
        for candidate in (
            f"assets/zcraft_decorations/models/{ref}.json",
            f"assets/zcraft_decorations/models/block/{ref}.json",
        ):
            if candidate in self.jar_names:
                m = json.loads(self.jar.read(candidate))
                if "elements" in m:
                    return m["elements"]
                if "parent" in m:
                    return self._load_elements(m["parent"])
        return []

    @staticmethod
    def _rot_mc(x: float, z: float, deg: int) -> tuple[float, float]:
        d = deg % 360
        if d == 0:
            return x, z
        if d == 90:
            return 16.0 - z, x
        if d == 180:
            return 16.0 - x, 16.0 - z
        if d == 270:
            return z, 16.0 - x
        return x, z

    def visual_boxes(self, pid: str, facing: str) -> list[tuple[float, float, float, float, float, float]]:
        key = (pid, facing)
        if key in self._vis_cache:
            return self._vis_cache[key]
        bs_path = f"assets/zcraft_decorations/blockstates/{pid}.json"
        if bs_path not in self.jar_names:
            self._vis_cache[key] = []
            return []
        bs = json.loads(self.jar.read(bs_path))
        vars_ = bs.get("variants", {})
        var = vars_.get(f"facing={facing}") or vars_.get("") or next(iter(vars_.values()))
        if isinstance(var, list):
            var = var[0]
        y_rot = var.get("y", 0)
        elems = self._load_elements(var["model"])
        boxes = []
        for el in elems:
            f, t = el["from"], el["to"]
            corners = [(x, y, z) for x in (f[0], t[0]) for y in (f[1], t[1]) for z in (f[2], t[2])]
            erot = el.get("rotation")
            if erot:
                ox, oy, oz = erot["origin"]
                ang = math.radians(erot["angle"])
                ax = erot["axis"]
                c, s = math.cos(ang), math.sin(ang)
                nc = []
                for x, y, z in corners:
                    dx, dy, dz = x - ox, y - oy, z - oz
                    if ax == "x":
                        nx, ny, nz = dx, dy * c - dz * s, dy * s + dz * c
                    elif ax == "y":
                        nx, ny, nz = dx * c + dz * s, dy, -dx * s + dz * c
                    else:
                        nx, ny, nz = dx * c - dy * s, dx * s + dy * c, dz
                    nc.append((ox + nx, oy + ny, oz + nz))
                corners = nc
            xs, ys, zs = [], [], []
            for x, y, z in corners:
                rx, rz = self._rot_mc(x, z, y_rot)
                xs.append(rx / 16.0)
                ys.append(y / 16.0)
                zs.append(rz / 16.0)
            boxes.append((min(xs), min(ys), min(zs), max(xs), max(ys), max(zs)))
        self._vis_cache[key] = boxes
        return boxes

    def shape_cells(self, pid: str, facing: str) -> set[tuple[int, int, int]]:
        h = HORIZONTAL.get(facing, 0)
        sh = self.shapes.get(f"{pid}|{h}|FULL")
        if not sh:
            return {(0, 0, 0)}
        return {(0, 0, 0)} | {unpacked_position(int(k)) for k in sh["shapes"]}


class PassBFixPlan:
    def __init__(self, view: WorldView, geom: ZCraftGeometryDB):
        self.view = view
        self.geom = geom
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.stats: dict[str, int] = Counter()

    def orig_block(self, pos: tuple[int, int, int]) -> dict:
        return self.view.block(pos)

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def cur_props(self, pos: tuple[int, int, int]) -> dict:
        return get(self.cur_block(pos), "Properties", {})

    def cur_be(self, pos: tuple[int, int, int]) -> dict | None:
        if pos in self.edits:
            return self.bes.get(pos)
        return self.view.entities.get(pos)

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
        new_st = state(material, **props)
        if pos not in self.edits and self.orig_block(pos) == new_st and pos not in self.view.entities:
            return
        self.edits[pos] = new_st
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        if pos not in self.edits and self.orig_name(pos) in AIR and pos not in self.view.entities:
            return
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos)
        new_st = state("raidpack:bunker_cable", axis=axis, mount=mount)
        if pos not in self.edits and self.orig_block(pos) == new_st:
            return
        self.edits[pos] = new_st
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_frame(
        self, pos: tuple[int, int, int], material: str, face: str, depths: tuple[int, int, int, int], rot_split: bool = False
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths)
        self.parts[self.part] += 1

    def remove_decor(self, pos: tuple[int, int, int]) -> bool:
        """Remove a ZCraft decoration anchor AND all its collision_proxy cells."""
        n = self.cur_name(pos)
        if not n.startswith("zcraft_decorations:") or n == "zcraft_decorations:collision_proxy":
            return False
        pid = n.split(":", 1)[1]
        fac = get(self.cur_props(pos), "facing", "north")
        cells = self.geom.shape_cells(pid, fac)
        origin_packed = packed_position(pos)
        to_clear = {(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells}
        for dx in range(-3, 4):
            for dy in range(-1, 4):
                for dz in range(-3, 4):
                    q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
                    if self.cur_name(q) == "zcraft_decorations:collision_proxy":
                        be = self.cur_be(q)
                        if be and get(be, "Origin", None) == origin_packed:
                            to_clear.add(q)
        for q in to_clear:
            self.put_air(q)
        return True

    def place_decor(
        self, name: str, pos: tuple[int, int, int], facing: str = "north", allow_tabletop: bool = False
    ):
        variants = json.loads(self.geom.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        sh = self.geom.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if sh is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = self.geom.shape_cells(name, facing)
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            self._assert_safe(q)
            cur = self.cur_name(q)
            if cur not in AIR:
                raise ValueError(f"Decor collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
        if name == "deng_1":
            above = self.cur_name((pos[0], pos[1] + 1, pos[2]))
            if not is_solid_full_wall(above):
                raise ValueError(f"No solid ceiling above deng_1 at {pos}: {above}")
        else:
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below = self.cur_name((pos[0] + dx, pos[1] - 1, pos[2] + dz))
                if allow_tabletop and below.startswith("zcraft_decorations:"):
                    continue
                if not is_solid_full_wall(below):
                    raise ValueError(f"No solid floor under {name} at {(pos[0]+dx, pos[1]-1, pos[2]+dz)}: {below}")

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

    # =========================================================================
    # 1. STRELOK'S STASH LADDER SHAFT & APPROACH (-5236..-5225, Z=2519..2525)
    # =========================================================================
    def fix_strelok_shaft_and_approach(self):
        self.part = "1_strelok_shaft"

        # 1A. Clean lower approach room floor (Y=48), stray cable stub, and conflicting depth=6 ceiling frames (Y=52)
        for x in range(-5236, -5229):
            for z in range(2520, 2525):
                # Keep east backing pillar (-5230, 48, 2522) solid stone_bricks; clean interior floor to smooth_stone
                if (x, z) == (-5230, 2522):
                    self.put_solid((x, 48, z), "stone_bricks")
                elif self.cur_name((x, 48, z)) in ("minecraft:clay", "minecraft:smooth_stone", "minecraft:dirt"):
                    self.put_solid((x, 48, z), "smooth_stone")
                # Wipe ALL old conflicting framed_collapsible_block at Y=52 in approach room
                if self.cur_name((x, 52, z)) == "framedblocks:framed_collapsible_block":
                    self.put_air((x, 52, z))
                # Ensure solid stone_bricks ceiling at Y=53 everywhere EXCEPT the vertical ladder chute (-5231, 53, 2522)
                if (x, z) not in {(-5231, 2522), (-5230, 2522)}:
                    self.put_solid((x, 53, z), "stone_bricks")

        # Add one purposeful coherent 2x2 damp stain in the NE corner of the approach room (-5232..-5231, 48, 2520..2521)
        for sx in (-5232, -5231):
            for sz in (2520, 2521):
                self.put_solid((sx, 48, sz), "clay")

        # Purge stray 1-block cable stub at (-5231, 51, 2523)
        if self.cur_name((-5231, 51, 2523)) == "raidpack:bunker_cable":
            self.put_air((-5231, 51, 2523))
            self.stats["stash_approach_cable_stub_removed"] += 1

        # Extend north wall cable run (-5236..-5231, 51, 2520) by 1 block to (-5230, 51, 2520) so it plugs cleanly into east wall (-5229)
        if self.cur_name((-5230, 51, 2520)) in AIR and is_solid_full_wall(self.cur_name((-5230, 51, 2519))) and is_solid_full_wall(self.cur_name((-5229, 51, 2520))):
            self.put_cable((-5230, 51, 2520), axis="x", mount="wall_north")

        # Clean wall-to-wall monolithic depth=8 girder at X=-5234 (Z=2520..2524, Y=52), anchored into N/S walls Z=2519 & Z=2525
        for z in range(2520, 2525):
            if z == 2520:
                depths = (8, 16, 16, 8)
            elif z == 2524:
                depths = (16, 8, 8, 16)
            else:
                depths = (8, 8, 8, 8)
            self.put_frame((-5234, 52, z), "chiseled_quartz_block", "down", depths)

        # 1B. Vertical ladder shaft (-5231, 49..54, 2522) with continuous solid backing at (-5230, 49..54, 2522)
        #     and enclosed concrete back wall at X=-5232, Y=53..57 (ZERO fall pit, ZERO jungle_planks!)
        # Replace ALL legacy jungle_planks / jungle_stairs in the shaft envelope (-5233..-5227, Z=2520..2524, Y=54..58)
        for x in range(-5233, -5226):
            for z in range(2520, 2525):
                for y in range(54, 59):
                    if self.cur_name((x, y, z)) in ("minecraft:jungle_planks", "minecraft:jungle_stairs"):
                        self.put_solid((x, y, z), "stone_bricks")

        # Solid backing wall for the ladder at (-5230, 49..54, 2522)
        for y in range(49, 54):
            self.put_solid((-5230, y, 2522), "gray_wool")
        self.put_solid((-5230, 54, 2522), "smooth_stone")  # flush entry floor & top ladder backing!

        # Continuous 6-block ladder at (-5231, 49..54, 2522) facing west (removes blocking stone_bricks at Y=54!)
        for y in range(49, 55):
            self.put_solid((-5231, y, 2522), "ladder", facing="west", waterlogged="false")

        # Clear floating invalid ladder at (-5231, 55, 2522) and ensure 3 full blocks headroom (Y=55..57) above ladder!
        for y in (55, 56, 57):
            self.put_air((-5231, y, 2522))
        self.put_solid((-5231, 58, 2522), "stone_bricks")

        # Enclose the ladder chute at Y=53..54 around (-5231, 53..54, 2522) so there are ZERO open pits around the shaft!
        self.put_solid((-5232, 53, 2522), "stone_bricks")
        self.put_solid((-5232, 54, 2522), "stone_bricks")
        self.put_solid((-5232, 54, 2521), "stone_bricks")
        self.put_solid((-5232, 54, 2523), "stone_bricks")
        self.put_solid((-5231, 54, 2523), "stone_bricks")
        # Solid safe landing floor directly north of the ladder at (-5231, 54, 2521)
        self.put_solid((-5231, 54, 2521), "smooth_stone")

        # Build clean enclosed west wall behind top of ladder (X=-5232, Z=2521..2522, Y=55..58)
        for z in (2521, 2522):
            self.put_solid((-5232, 55, z), "magenta_wool")
            self.put_solid((-5232, 56, z), "stone_bricks")
            self.put_solid((-5232, 57, z), "chiseled_quartz_block")
            self.put_solid((-5232, 58, z), "stone_bricks")

        # 1C. Clean 2-wide x 3-tall entry tunnel from ladder top into Strelok's Stash (X=-5231..-5225, Z=2521..2522, Y=55..57)
        for x in range(-5231, -5224):
            # North wall (Z=2520) & South wall (Z=2523) of entry tunnel
            for wz in (2520, 2523):
                self.put_solid((x, 54, wz), "stone_bricks")
                self.put_solid((x, 55, wz), "magenta_wool")
                self.put_solid((x, 56, wz), "stone_bricks")
                self.put_solid((x, 57, wz), "chiseled_quartz_block")
                self.put_solid((x, 58, wz), "stone_bricks")
            # Tunnel interior Z=2521..2522
            for z in (2521, 2522):
                if (x, z) != (-5231, 2522):
                    self.put_solid((x, 54, z), "smooth_stone")
                for y in (55, 56, 57):
                    self.put_air((x, y, z))
                self.put_solid((x, 58, z), "stone_bricks")
        # Also ensure smooth ceiling transition inside Stash wall X=-5225 at Y=58..59
        for z in (2521, 2522):
            self.put_solid((-5225, 58, z), "chiseled_quartz_block")
            self.put_solid((-5225, 59, z), "chiseled_quartz_block")

        # Add a ceiling duty lamp inside the entry tunnel at (-5228, 57, 2522) under solid Y=58 stone_bricks
        self.place_decor("deng_1", (-5228, 57, 2522), "east")

        self.stats["strelok_shaft_rebuilt"] = 1

    # =========================================================================
    # 2. WEST SPIRAL TOWER MID-STAIRCASE BLOCKAGE FIX (STRICTLY X <= -5194)
    # =========================================================================
    def fix_west_spiral_tower(self):
        self.part = "2_west_spiral_tower"
        # Two floating ceiling lamps + their solid chiseled_quartz_block caps sat directly at head-height
        # on the spiral stairs at (-5195, 55..56, 2357) and (-5197, 61..62, 2355), blocking ascent to Y=62!
        for lx, ly, lz in [(-5195, 55, 2357), (-5197, 61, 2355)]:
            if self.cur_name((lx, ly, lz)) == "zcraft_decorations:deng_1":
                self.remove_decor((lx, ly, lz))
                self.stats["west_tower_blocking_lamps_removed"] += 1
            if self.cur_name((lx, ly + 1, lz)) == "minecraft:chiseled_quartz_block":
                self.put_air((lx, ly + 1, lz))
                self.stats["west_tower_blocking_caps_removed"] += 1

    # =========================================================================
    # 3. STRELOK'S STASH ARCHITECTURE & INTERIOR REBUILD
    # =========================================================================
    def rebuild_strelok_stash(self):
        self.part = "3_strelok_stash"

        # 3A. Remove ALL existing non-lamp ZCraft props inside Strelok's Stash (Y=55..57)
        removed_props = 0
        for x in range(-5225, -5208):
            for z in range(2514, 2529):
                for y in range(55, 58):
                    n = self.cur_name((x, y, z))
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        self.remove_decor((x, y, z))
                        removed_props += 1
        # Sweep any leftover collision_proxy in Stash interior
        for x in range(-5225, -5208):
            for z in range(2514, 2529):
                for y in range(55, 59):
                    if self.cur_name((x, y, z)) == "zcraft_decorations:collision_proxy":
                        self.put_air((x, y, z))
        self.stats["stash_old_props_cleared"] = removed_props

        # 3B. Remove the stray asymmetric interior brick pillar at (-5223, 55..59, 2516)
        #     (which collided with the NW bunk bed & blocked the safe!)
        for y in range(55, 60):
            self.put_air((-5223, y, 2516))
        self.put_solid((-5223, 54, 2516), "smooth_stone")
        self.put_solid((-5223, 60, 2516), "stone_bricks")

        # 3C. Patch raw exposed stone wall spots & clean Stash perimeter walls (Y=55..59)
        for pos_x, pos_z in [(-5220, 2514), (-5213, 2528)]:
            self.put_solid((pos_x, 55, pos_z), "magenta_wool")
            self.put_solid((pos_x, 56, pos_z), "bricks")
            self.put_solid((pos_x, 57, pos_z), "bricks")
            self.put_solid((pos_x, 58, pos_z), "chiseled_quartz_block")
            self.put_solid((pos_x, 59, pos_z), "chiseled_quartz_block")
        # Clean stray raw stone blocks inside the east niche wall (-5209, 55..59, 2521..2522)
        for ez in (2521, 2522):
            for ey in range(55, 60):
                if self.cur_name((-5209, ey, ez)) == "minecraft:stone":
                    mat = "magenta_wool" if ey == 55 else ("bricks" if ey in (56, 57) else "chiseled_quartz_block")
                    self.put_solid((-5209, ey, ez), mat)

        # Ensure solid stone_bricks ceiling cap at Y=60 above ALL interior cells of Stash
        for x in range(-5225, -5208):
            for z in range(2514, 2529):
                if self.cur_name((x, 59, z)) in AIR or self.cur_name((x, 59, z)) in (
                    "framedblocks:framed_collapsible_block",
                    "zcraft_decorations:deng_1",
                ):
                    self.put_solid((x, 60, z), "stone_bricks")

        # 3D. Upgrade Stash Y=59 ceiling girders (Z=2520 and Z=2524, X=-5224..-5210) with proper wall-anchored
        #     end haunches (0/16 step mismatch, both ends anchored into real solid walls at X=-5225 & X=-5209!)
        for gz in (2520, 2524):
            # Ensure solid wall backing at X=-5225 and X=-5209 at Y=59
            self.put_solid((-5225, 59, gz), "gray_wool")
            self.put_solid((-5209, 59, gz), "gray_wool")
            for gx in range(-5224, -5209):
                if gx == -5224:
                    depths = (16, 16, 8, 8)
                elif gx == -5210:
                    depths = (8, 8, 16, 16)
                else:
                    depths = (8, 8, 8, 8)
                self.put_frame((gx, 59, gz), "chiseled_quartz_block", "down", depths)

        # 3E. Clean Stash floor Y=54: eliminate 1x1 clay checkerboard -> smooth_stone + 2 purposeful coherent damp patches
        floor_cleaned = 0
        for x in range(-5225, -5208):
            for z in range(2514, 2529):
                if self.cur_name((x, 55, z)) in AIR:
                    fl = self.cur_name((x, 54, z))
                    if fl in ("minecraft:clay", "minecraft:dirt", "minecraft:stone", "minecraft:stone_bricks"):
                        self.put_solid((x, 54, z), "smooth_stone")
                        floor_cleaned += 1
        # Patch 1: subtle damp stain right inside the shaft entrance threshold (-5224..-5223, 54, 2521..2522)
        for sx in (-5224, -5223):
            for sz in (2521, 2522):
                self.put_solid((sx, 54, sz), "clay")
        # Patch 2: small damp/grime patch under the SE trash corner (-5211..-5210, 54, 2525..2526)
        for sx in (-5211, -5210):
            for sz in (2525, 2526):
                if self.cur_name((sx, 55, sz)) in AIR:
                    self.put_solid((sx, 54, sz), "clay")
        self.stats["stash_floor_checkerboard_cleaned"] = floor_cleaned

        # 3F. Place clean, lived-in, zero-collision Strelok's Stash interior!
        # Group 1: NW Sleeping & Personal Corner (-5224..-5222, Z=2515..2518)
        self.place_decor("sfz_tiejiachuang", (-5224, 55, 2515), "north")          # bunk bed flush to W & N walls, 0 pillar clash!
        self.place_decor("sfz_lvsebeibao", (-5223, 55, 2515), "south")            # stalker green backpack by bed head
        self.place_decor("sfz_dishangguantou_1", (-5223, 55, 2517), "south")      # ration cans by foot of bed

        # Group 2: Center-South Command / Planning Desk (-5219..-5215, Z=2526..2527)
        #   3-block desk sfz_zmzhuozi(facing=north) against south wall Z=2528 -> ALL 3 tabletop cells supported in
        #   both real Minecraft HORIZONTAL physics AND audit_floating_props.py!
        self.place_decor("sfz_zmzhuozi", (-5217, 55, 2527), "north")
        self.place_decor("sfz_taidengai", (-5218, 56, 2527), "north", allow_tabletop=True)       # desk lamp (left)
        self.place_decor("bi_ji_ben", (-5217, 56, 2527), "north", allow_tabletop=True)           # laptop screen facing north!
        self.place_decor("sfz_laoshishouyinji", (-5216, 56, 2527), "north", allow_tabletop=True) # stalker radio (right)
        #   Chair strictly in front of the desk, seat facing SOUTH toward the desk, clean floor underneath!
        self.place_decor("sfz_dengzi", (-5217, 55, 2526), "south")
        #   Small lived-in clutter beside the desk (NOT under chair legs!)
        self.place_decor("sfz_wenjian_33", (-5219, 55, 2527), "north")
        self.place_decor("sfz_shuipinglaji", (-5215, 55, 2526), "north")

        # Group 3: Center-North Armory & Supply Wall (-5220..-5214, Z=2515..2516)
        self.place_decor("sfz_baoxiangui", (-5220, 55, 2515), "south")            # Strelok's safe, facing open room!
        self.place_decor("sfz_huojiaman", (-5219, 55, 2515), "south")             # full supply shelf
        self.place_decor("sfz_csdanyaoxiang", (-5217, 55, 2515), "south")         # ammo box in its own clean cell!
        self.place_decor("sfz_heisebeibao", (-5216, 55, 2515), "south")           # black tactical backpack
        self.place_decor("sfz_tiejiazi", (-5215, 55, 2515), "south")              # metal utility rack (varied silhouette)
        self.place_decor("sfz_laji_4", (-5214, 55, 2516), "south")                # floor clutter near supplies

        # Group 4: SW Alcove Heavy Weapon Case (-5224..-5222, Z=2527)
        #   Fits inside the 3x2 SW alcove (Z=2527..2528) with 0.12m clearance on W/E and 0.79m on S -> 0 wall clip!
        self.place_decor("sfz_daxingwuqixiang", (-5223, 55, 2527), "north")

        # Group 5: East Storage & SE Trash Corner (-5212..-5210, Z=2515..2526)
        self.place_decor("sfz_zhuangmanshuilanzi", (-5212, 55, 2515), "south")    # water bottles crate
        self.place_decor("sfz_wenjiangui", (-5210, 55, 2516), "west")             # metal cabinet flush to east wall
        self.place_decor("sfz_lajidai", (-5210, 55, 2525), "west")                # trash bag in SE corner
        self.place_decor("sfz_laji_4", (-5211, 55, 2525), "south")                # trash beside bag

        self.stats["stash_new_props_placed"] = 18

    # =========================================================================
    # 4. LOWER-LEVEL 3D FURNITURE CONFLICT FIXES (ALL WALL CLIPS & BACKWARDS FACADES)
    # =========================================================================
    def fix_lower_level_furniture_conflicts(self):
        self.part = "4_lower_furniture_3d_fixes"

        def relocate(old_pos, expected_pid, new_pos, new_facing):
            if self.cur_name(old_pos) == f"zcraft_decorations:{expected_pid}":
                self.remove_decor(old_pos)
                self.place_decor(expected_pid, new_pos, new_facing)
                self.stats["lower_furniture_fixed"] += 1

        # 4A. Lab 4B: filing cabinet facing straight into solid pillar (-5297, 49, 2445) -> flip west!
        relocate((-5298, 49, 2445), "sfz_wenjiangui", (-5298, 49, 2445), "west")

        # 4B. Checkpoint / Far South Hall: filing cabinet facing straight into south wall (-5263, 49, 2574) -> flip north!
        relocate((-5263, 49, 2573), "sfz_wenjiangui", (-5263, 49, 2573), "north")

        # 4C. Substation 4A:
        #     - peijianxiang (-5289, 49, 2398) clipping west wall (-5290) -> shift 1 block east to (-5288, 49, 2398)
        relocate((-5289, 49, 2398), "sfz_peijianxiang", (-5288, 49, 2398), "south")
        #     - dian_xiang_6 (-5281, 49, 2398) clipping pillar (-5282, 49, 2399) -> flip east (back aligned, front east!)
        relocate((-5281, 49, 2398), "dian_xiang_6", (-5281, 49, 2398), "east")
        #     - 3 generator-facing dian_xiang_6 panels facing west straight into sfz_fadianji -> flip east into open aisle!
        relocate((-5282, 49, 2410), "dian_xiang_6", (-5282, 49, 2410), "east")
        relocate((-5275, 49, 2404), "dian_xiang_6", (-5275, 49, 2404), "east")
        relocate((-5275, 49, 2416), "dian_xiang_6", (-5275, 49, 2416), "east")
        #     - gong_zuo_tai_2 (-5281, 49, 2403) clipping east wall (-5280, 50, 2402) -> shift 1 block west to (-5282, 49, 2403)
        relocate((-5281, 49, 2403), "gong_zuo_tai_2", (-5282, 49, 2403), "west")

        # 4D. Warehouse 4C:
        #     - sfz_huojiaman (-5299, 49, 2464) facing east directly into huo_jia_3 -> rotate south against north wall!
        relocate((-5299, 49, 2464), "sfz_huojiaman", (-5299, 49, 2464), "south")
        #     - sfz_tiejiazi (-5276, 49, 2483) facing east directly into huo_jia_3 proxy -> rotate south against north wall!
        relocate((-5276, 49, 2483), "sfz_tiejiazi", (-5276, 49, 2483), "south")
        #     - sfz_diancangbandui (-5304, 49, 2487) clipping wall (-5305, 49, 2488) -> shift 1 block east to (-5303, 49, 2487)
        relocate((-5304, 49, 2487), "sfz_diancangbandui", (-5303, 49, 2487), "south")
        #     - sfz_diancangbandui (-5304, 49, 2465) overlapping sfz_cangkuxiangzi (-5304, 49, 2466) -> shift 1 block north!
        relocate((-5304, 49, 2465), "sfz_diancangbandui", (-5304, 49, 2464), "south")

        # 4E. Medbay (Z=2532..2546):
        #     - North beds (-5266, 49, 2533) & (-5261, 49, 2533) clip 0.152 blocks into north wall Z=2532!
        #       Shift both 1 block south to Z=2534 (0 wall clip, keeps Z=2536..2537 2-wide aisle clear!).
        #       First clear any clutter at (-5266..-5263, 49, 2535) that could touch the bed overhang, and place cleanly in corners!
        med_clutter_moved = []
        for cx in (-5266, -5265, -5264, -5263):
            cn = self.cur_name((cx, 49, 2535))
            if cn.startswith("zcraft_decorations:") and cn != "zcraft_decorations:collision_proxy":
                med_clutter_moved.append((cn.split(":", 1)[1], get(self.cur_props((cx, 49, 2535)), "facing", "south")))
                self.remove_decor((cx, 49, 2535))
        relocate((-5266, 49, 2533), "yi_hu_chuang_1", (-5266, 49, 2534), "south")
        relocate((-5261, 49, 2533), "yi_hu_chuang_1", (-5261, 49, 2534), "south")
        # Place moved medbay clutter cleanly near the NW corner & between beds without touching beds or aisle
        clean_med_spots = [(-5269, 49, 2534), (-5269, 49, 2535), (-5258, 49, 2534), (-5258, 49, 2535)]
        for (pid, fac), dst in zip(med_clutter_moved, clean_med_spots):
            if self.cur_name(dst) in AIR:
                self.place_decor(pid, dst, fac)
        #     - South Medbay cabinets: move flush to south wall Z=2545 (eliminates awkward 1-block gap behind cabinets!)
        relocate((-5255, 49, 2544), "yi_liao_gui_1", (-5255, 49, 2545), "north")
        relocate((-5252, 49, 2544), "sfz_yaojiazi", (-5252, 49, 2545), "north")

        # 4F. East Link Tunnel post: sfz_daxingwuqixiang (-5188, 49, 2454) clips 0.207 blocks into north wall Z=2453!
        #     Shift 1 block south to (-5188, 49, 2455) (0 wall clip, still leaves 4-block wide corridor Z=2456..2459!).
        relocate((-5188, 49, 2454), "sfz_daxingwuqixiang", (-5188, 49, 2455), "south")

    def build(self):
        self.fix_strelok_shaft_and_approach()
        self.fix_west_spiral_tower()
        self.rebuild_strelok_stash()
        self.fix_lower_level_furniture_conflicts()
        return self


# =============================================================================
# AUTOMATED FULL 3D ASSERTIONS (WORKS ON PLAN OR READ-BACK WORLDVIEW!)
# =============================================================================
def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "CHECK") -> dict:
    is_plan = isinstance(view_or_plan, PassBFixPlan)

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    def bprops(pos):
        return view_or_plan.cur_props(pos) if is_plan else get(view_or_plan.block(pos), "Properties", {})

    def bbe(pos):
        return view_or_plan.cur_be(pos) if is_plan else view_or_plan.entities.get(pos)

    report: dict[str, object] = {}

    # 1. Protected Part 1 blocks (6/6)
    p1_ok = 0
    for pos, expected in PART1_PROTECTED_DOORS_AND_SAFES.items():
        actual = bname(pos)
        assert actual == expected, f"[{label}] Protected Part 1 block {pos}: expected {expected}, got {actual}"
        p1_ok += 1
    report["part1_protected_intact"] = f"{p1_ok}/6"

    # 2. Strelok's Stash ladder continuity & backing wall
    for y in range(49, 55):
        assert bname((-5231, y, 2522)) == "minecraft:ladder", f"[{label}] Missing ladder at (-5231,{y},2522)"
        assert get(bprops((-5231, y, 2522)), "facing") == "west"
        assert is_solid_full_wall(bname((-5230, y, 2522))), f"[{label}] No solid backing at (-5230,{y},2522)"
    for y in (55, 56, 57):
        assert bname((-5231, y, 2522)) in AIR, f"[{label}] Blocked top of ladder at (-5231,{y},2522)"
        for x in range(-5230, -5224):
            for z in (2521, 2522):
                n = bname((x, y, z))
                assert n in AIR or (y == 57 and n == "zcraft_decorations:deng_1"), f"[{label}] Blocked Stash entry at {(x,y,z)}: {n}"
    for x in range(-5230, -5224):
        for z in (2521, 2522):
            assert bname((x, 54, z)) == "minecraft:smooth_stone", f"[{label}] Bad entry floor at {(x,54,z)}"
    report["strelok_ladder_and_entry"] = "6-block continuous ladder Y=49..54 + 2x3 clear entry tunnel Y=55..57"

    # 3. 3D 1x2x1 player reachability BFS on ALL 4 underground shafts!
    def stand_height(pos):
        n = bname(pos)
        if n in AIR or n in ("raidpack:bunker_cable", "minecraft:water"):
            return None
        if n == "minecraft:ladder":
            return 0.0
        if n.endswith("_slab"):
            return 0.5 if get(bprops(pos), "type", "bottom") == "bottom" else 1.0
        if n.endswith("_stairs"):
            return 1.0 if get(bprops(pos), "half", "bottom") == "top" else 0.75
        if n.endswith("_trapdoor"):
            if get(bprops(pos), "open", "false") == "true":
                return None
            return 1.0 if get(bprops(pos), "half", "bottom") == "top" else 0.1875
        if n.startswith("zcraft_decorations:"):
            return None
        return 1.0

    def verify_shaft_bfs(name, x0, x1, z0, z1, y_min, y_max, start_y, goal_y):
        def can_stand(x, yh, z):
            fy = yh / 2.0
            by = math.floor(fy - 0.01)
            if bname((x, math.floor(fy), z)) != "minecraft:ladder":
                sh = stand_height((x, by, z))
                if sh is None or abs((by + sh) - fy) > 0.3:
                    return False
            y_lo = math.floor(fy + 0.05)
            y_hi = math.floor(fy + 1.79)
            for cy in range(y_lo, y_hi + 1):
                n = bname((x, cy, z))
                if n in AIR or n in ("raidpack:bunker_cable", "minecraft:ladder", "minecraft:water"):
                    continue
                if n.endswith("_trapdoor") and get(bprops((x, cy, z)), "open", "false") == "true":
                    continue
                if n.endswith("_slab"):
                    t = get(bprops((x, cy, z)), "type", "bottom")
                    if t == "bottom" and fy >= cy + 0.49:
                        continue
                    if t == "top" and fy + 1.80 <= cy + 0.51:
                        continue
                    return False
                if n.endswith("_stairs"):
                    h = get(bprops((x, cy, z)), "half", "bottom")
                    if h == "bottom" and fy >= cy + 0.49:
                        continue
                    if h == "top" and fy + 1.80 <= cy + 0.51:
                        continue
                    return False
                return False
            return True

        starts = [
            (x, yh, z)
            for x in range(x0, x1 + 1)
            for z in range(z0, z1 + 1)
            for yh in (start_y * 2, start_y * 2 + 1)
            if can_stand(x, yh, z)
        ]
        vis = set(starts)
        q = deque(starts)
        max_yh = max((s[1] for s in starts), default=0)
        while q:
            x, yh, z = q.popleft()
            if yh > max_yh:
                max_yh = yh
            if bname((x, yh // 2, z)) == "minecraft:ladder":
                for dyh in (2, -2, 1, -1):
                    nyh = yh + dyh
                    if y_min * 2 <= nyh <= (y_max + 1) * 2 and (x, nyh, z) not in vis and can_stand(x, nyh, z):
                        vis.add((x, nyh, z))
                        q.append((x, nyh, z))
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                if not (x0 <= nx <= x1 and z0 <= nz <= z1):
                    continue
                for dyh in (-2, -1, 0, 1, 2):
                    nyh = yh + dyh
                    if y_min * 2 <= nyh <= (y_max + 1) * 2 and (nx, nyh, nz) not in vis and can_stand(nx, nyh, nz):
                        if dyh > 0:
                            fy_hi = nyh / 2.0
                            top_check = math.floor(fy_hi + 1.79)
                            n_top = bname((x, top_check, z))
                            if n_top not in AIR and n_top not in ("minecraft:ladder", "raidpack:bunker_cable"):
                                if not (
                                    (n_top.endswith("_trapdoor") and get(bprops((x, top_check, z)), "open") == "true")
                                    or (
                                        n_top.endswith("_slab")
                                        and get(bprops((x, top_check, z)), "type") == "top"
                                        and fy_hi + 1.80 <= top_check + 0.51
                                    )
                                ):
                                    continue
                        vis.add((nx, nyh, nz))
                        q.append((nx, nyh, nz))
        assert max_yh >= goal_y * 2, f"[{label}] Shaft {name} BLOCKED! max_Y={max_yh/2.0}, goal={goal_y}"
        return f"PASS (Y={start_y}->{max_yh/2.0})"

    shaft_results = {
        "strelok_shaft": verify_shaft_bfs("Strelok's Stash", -5235, -5224, 2519, 2525, 48, 59, 49, 55),
        "west_spiral_tower": verify_shaft_bfs("West Spiral Tower", -5200, -5193, 2353, 2360, 48, 67, 49, 62),
        "se_shaft_ent3": verify_shaft_bfs("SE Shaft / Ent#3", -5161, -5148, 2445, 2462, 48, 74, 49, 71),
        "south_spiral_ent4": verify_shaft_bfs("South Spiral / Ent#4", -5224, -5213, 2605, 2616, 48, 78, 49, 75),
    }
    report["all_4_shafts_bfs"] = shaft_results

    # 4. Full 3D visual-model + proxy collision audit across ENTIRE lower level & Stash!
    EPS = 0.08
    props = []
    for x in range(-5320, -5145):
        for z in range(2334, 2617):
            for y in range(48, 61):
                if is_in_part1(x, y, z):
                    continue
                n = bname((x, y, z))
                if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                    pid = n.split(":", 1)[1]
                    fac = get(bprops((x, y, z)), "facing", "north")
                    props.append((x, y, z, pid, fac))

    wall_overlaps = []
    missing_proxies = []
    prop_world_boxes = []
    bad_chairs = []
    bad_cabinets = []
    rack_kw = ("huojia", "tiejiazi", "yaojiazi", "wenjiangui", "zi_liao_gui", "yi_liao_gui", "baoxian", "dian_xiang")
    chair_kw = ("dengzi", "yizi", "yi_zi", "shafa")

    for ax, ay, az, pid, fac in props:
        # 4a. Check every shape_cell proxy exists
        cells = geom.shape_cells(pid, fac)
        for dx, dy, dz in cells:
            if (dx, dy, dz) != (0, 0, 0):
                q = (ax + dx, ay + dy, az + dz)
                if bname(q) != "zcraft_decorations:collision_proxy":
                    missing_proxies.append(((ax, ay, az), pid, fac, q, bname(q)))

        # 4b. Check exact visual boxes against solid walls/pillars (ignoring floor Y=ay-1 for tiny floor-scatter assets whose JSON min_y<0)
        vb = geom.visual_boxes(pid, fac)
        if vb:
            wboxes = []
            for x0, y0, z0, x1, y1, z1 in vb:
                wx0, wy0, wz0 = ax + x0, ay + y0, az + z0
                wx1, wy1, wz1 = ax + x1, ay + y1, az + z1
                wboxes.append((wx0, wy0, wz0, wx1, wy1, wz1))
                for bx in range(math.floor(wx0 + EPS), math.ceil(wx1 - EPS)):
                    for by in range(math.floor(wy0 + EPS), math.ceil(wy1 - EPS)):
                        for bz in range(math.floor(wz0 + EPS), math.ceil(wz1 - EPS)):
                            if by < ay:
                                continue  # ignore minor model negative-Y floor embed (e.g. sfz_sanluoyaopin_2)
                            bn = bname((bx, by, bz))
                            if is_solid_arch_for_overlap(bn):
                                ox = min(wx1, bx + 1) - max(wx0, bx)
                                oy = min(wy1, by + 1) - max(wy0, by)
                                oz = min(wz1, bz + 1) - max(wz0, bz)
                                if ox > EPS and oy > EPS and oz > EPS:
                                    wall_overlaps.append(((ax, ay, az), pid, fac, (bx, by, bz), bn, round(min(ox, oy, oz), 3)))
            va = (
                min(b[0] for b in wboxes),
                min(b[1] for b in wboxes),
                min(b[2] for b in wboxes),
                max(b[3] for b in wboxes),
                max(b[4] for b in wboxes),
                max(b[5] for b in wboxes),
            )
            prop_world_boxes.append((ax, ay, az, pid, fac, wboxes, va))

        # 4c. Check every chair faces a desk/table and stands on solid floor (never on a crate!)
        if any(k in pid for k in chair_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            below = bname((ax, ay - 1, az))
            if not is_solid_full_wall(below):
                bad_chairs.append(((ax, ay, az), pid, fac, f"bad_floor={below}"))
            if not any(t in front for t in ("zhuo", "collision_proxy")):
                bad_chairs.append(((ax, ay, az), pid, fac, f"not_facing_desk={front}"))

        # 4d. Check every cabinet/rack/panel front is NOT blocked by a solid wall or non-air furniture
        if any(k in pid for k in rack_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            if front not in AIR:
                bad_cabinets.append(((ax, ay, az), pid, fac, f"front_blocked={front}"))

    # 4e. Exact prop-vs-prop 3D visual overlap (>0.08 in all 3 axes)
    prop_overlaps = []
    for i in range(len(prop_world_boxes)):
        a = prop_world_boxes[i]
        aa = a[6]
        for j in range(i + 1, len(prop_world_boxes)):
            b = prop_world_boxes[j]
            ba = b[6]
            if aa[3] - EPS <= ba[0] or ba[3] - EPS <= aa[0]:
                continue
            if aa[4] - EPS <= ba[1] or ba[4] - EPS <= aa[1]:
                continue
            if aa[5] - EPS <= ba[2] or ba[5] - EPS <= aa[2]:
                continue
            max_pen = 0.0
            for bx1 in a[5]:
                for bx2 in b[5]:
                    ox = min(bx1[3], bx2[3]) - max(bx1[0], bx2[0])
                    oy = min(bx1[4], bx2[4]) - max(bx1[1], bx2[1])
                    oz = min(bx1[5], bx2[5]) - max(bx1[2], bx2[2])
                    if ox > EPS and oy > EPS and oz > EPS:
                        max_pen = max(max_pen, min(ox, oy, oz))
            if max_pen > EPS:
                prop_overlaps.append((a[:5], b[:5], round(max_pen, 3)))

    assert not missing_proxies, f"[{label}] Missing collision proxies: {missing_proxies[:10]}"
    assert not wall_overlaps, f"[{label}] 3D visual-vs-wall overlaps remain: {wall_overlaps[:10]}"
    assert not prop_overlaps, f"[{label}] 3D visual prop-vs-prop overlaps remain: {prop_overlaps[:10]}"
    assert not bad_chairs, f"[{label}] Bad chairs remain: {bad_chairs[:10]}"
    assert not bad_cabinets, f"[{label}] Blocked-front cabinets/racks remain: {bad_cabinets[:10]}"

    report["total_lower_and_stash_props_audited"] = len(props)
    report["3d_wall_overlaps"] = 0
    report["3d_prop_overlaps"] = 0
    report["missing_collision_proxies"] = 0
    report["bad_chairs"] = 0
    report["blocked_front_cabinets"] = 0

    # 5. Stash cleanliness: 0 isolated 1x1 clay floor tiles, 0 cable stubs, 0 bad ceiling frames, 0 jungle planks
    isolated_stash_clay = []
    for x in range(-5235, -5209):
        for z in range(2514, 2529):
            for fy in (48, 54):
                if bname((x, fy, z)) == "minecraft:clay" and bname((x, fy + 1, z)) in AIR:
                    if not any(bname((x + dx, fy, z + dz)) == "minecraft:clay" for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                        isolated_stash_clay.append((x, fy, z))
    assert not isolated_stash_clay, f"[{label}] Isolated clay tiles in Stash/approach: {isolated_stash_clay}"

    stash_jungle = [
        (x, y, z)
        for x in range(-5234, -5226)
        for z in range(2519, 2526)
        for y in range(53, 59)
        if "jungle" in bname((x, y, z))
    ]
    assert not stash_jungle, f"[{label}] Legacy jungle blocks remain in Stash shaft: {stash_jungle[:10]}"
    assert bname((-5231, 51, 2523)) in AIR, f"[{label}] Stray cable stub at (-5231,51,2523)"

    # Verify Stash ceiling frames have 0 floating haunches & solid stone_bricks above
    for x in range(-5236, -5209):
        for z in range(2514, 2529):
            for y in (52, 59):
                if bname((x, y, z)) == "framedblocks:framed_collapsible_block":
                    be = bbe((x, y, z))
                    off = get(be, "offsets", 0) if be else 0
                    ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
                    assert is_solid_full_wall(bname((x, y + 1, z))), f"[{label}] Bad above Stash frame {(x,y,z)}"
                    sw, nw, ne, se = ds
                    for edge_ds, (dx, dz) in [
                        ((sw, nw), (-1, 0)),
                        ((ne, se), (1, 0)),
                        ((nw, ne), (0, -1)),
                        ((sw, se), (0, 1)),
                    ]:
                        if edge_ds == (16, 16):
                            assert bname((x + dx, y, z + dz)) not in AIR, f"[{label}] Floating haunch at {(x,y,z)} ds={ds}"

    report["stash_cleanliness"] = "0 isolated clay, 0 jungle blocks, 0 cable stubs, 0 floating ceiling frames"
    return report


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
    parser.add_argument("--apply", action="store_true", help="Safely write Pass B fixes to saves/projecty-world")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = PassBFixPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Strelok & 3D Furniture Audit Pass B ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Stats: {dict(plan.stats)}")
    print("  Automated 3D Geometry & Reachability Assertions (PLAN):")
    for k, v in report.items():
        print(f"    - {k}: {v}")

    if not args.apply:
        print("\nDry-run passed ALL assertions! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-lab-pass-b-{ts}"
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
                halo = {
                    (cx + dx, cz + dz)
                    for cx, cz in r_chunks
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz
                }
                patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            journal = [
                {
                    "pos": list(pos),
                    "before": get(view.block(pos), "Name"),
                    "after": get(blk, "Name"),
                    "has_be_after": pos in plan.bes,
                }
                for pos, blk in sorted(plan.edits.items())
            ]
            with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as jf:
                json.dump(journal, jf)

            after_hashes = {}
            replaced: list[str] = []
            try:
                for rname, staged_file in staged_files:
                    target = WORLD / "region" / rname
                    if digest(target) != before_hashes[rname]:
                        raise RuntimeError(f"Region {rname} changed externally!")
                    tmp_target = target.with_suffix(".mca.tmp")
                    shutil.copy2(staged_file, tmp_target)
                    os.replace(tmp_target, target)
                    replaced.append(rname)
                    after_hashes[rname] = digest(target)
            except BaseException:
                for rname in replaced:
                    shutil.copy2(bdir / "region" / rname, WORLD / "region" / rname)
                raise

        # Full read-back verification against actual written world!
        verify_view = WorldView(WORLD)
        for pos, expected_blk in plan.edits.items():
            actual_blk = verify_view.block(pos)
            assert actual_blk == expected_blk, f"Read-back mismatch at {pos}: expected {expected_blk}, got {actual_blk}"
        readback_report = run_all_assertions(verify_view, geom, label="READ-BACK")

        meta = {
            "timestamp_utc": ts,
            "world": str(WORLD),
            "backup_dir": str(bdir),
            "edited_cells": len(plan.edits),
            "block_entities": len(plan.bes),
            "chunks": len(chunks),
            "regions": sorted(list(r) for r in regions),
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
            "stats": dict(plan.stats),
            "readback_assertions": readback_report,
        }
        (bdir / "manifest.json").write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")

        print("\nAPPLIED & READ-BACK VERIFIED!")
        print(f"  Backup: {bdir}")
        for k, v in readback_report.items():
            print(f"    - {k}: {v}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
