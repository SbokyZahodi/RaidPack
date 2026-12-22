"""Pass A targeted architectural & corridor rework for the NII Agroprom Underground Laboratory
in saves/projecty-world.

Scope (strictly preserves Part 1 and Strelok's Stash):
  1. Entrance #3 stairs & vestibule approach (-5160..-5154, Z=2445..2452, Y=62..73):
     - Eliminates the 1-block pit & cobblestone stair drop at Z=2450..2451 so the lower flight
       lands flush onto the Y=63 vestibule floor with zero threshold jump.
     - Replaces all legacy rusty/wooden/cobblestone/raw-stone patches in the stairwell walls
       and mid-landing with unified bunker concrete + adds a centered mid-landing lamp.
  2. Eliminates ALL 1-block-wide passages & wall stubs across the entire lower level (Y=48..53):
     - East Link Tunnel stub at (-5170..-5169, Z=2456..2457) -> 3-block wide corridor.
     - Medbay West Corridor slit at (-5276..-5271, Z=2537) -> 3-block wide corridor (Z=2536..2538).
     - North Tunnel -> Substation 4A slit at (-5260..-5255, Z=2386) -> 3-block wide (Z=2385..2387).
     - Medbay East Exit slit at (-5250..-5246, Z=2541) -> 3-block wide (Z=2540..2542).
     - North Tunnel Mid-Bulkhead slit at (-5229, Z=2385) -> 3-block wide (Z=2384..2386) + stub trim.
  3. Ceiling FramedBlocks overhaul across the entire lower level (Y=52..53) + gallery fix:
     - Removes all conflicting depth=6 longitudinal perimeter haunches that caused 161 missing
       inner-corner pockets, 162 step mismatches (6 vs 8), and 6 floating haunches over air
       (including (-5162, 52, 2456) and (-5150, 67, 2454)).
     - Rebuilds clean wall-to-wall monolithic transverse girders (depth=8, 0/16 step, both
       ends anchored into real solid walls) and ensures solid stone_bricks slab directly above
       every ceiling and wall cell (0 bright/legacy blocks peeking through).
  4. Complete purge of raidpack:bunker_cable stubs (<4 blocks), column scraps, and dangling
     doorway/outer-corner tails across the entire lab (outside Part 1 & Strelok's Stash), while
     plugging clean surviving corridor runs cleanly into perpendicular walls where possible.
  5. Wall & floor cleanliness across the lower level + Entrance #3 vestibule & drainage gallery:
     - Removes foreign green_wool/white_concrete bleed facing the concrete East Corridor around
       (-5263, 50, 2473) and stray green_wool / legacy blue_wool / raw stone / dirt floor patches.
     - Eliminates checkerboard 1x1 clay/netherrack floor noise (Y=48 lower level & Y=63 vestibule/
       gallery Z>=2379) and replaces it with clean smooth_stone + rare, purposeful coherent
       2-4 block damp/oil stains under generators, barrels, grates, and shaft landings.
  6. Warehouse 4C entrance clearance around (-5271, 50, 2469):
     - Relocates sfz_huojiaman (-5274, 49, 2466) and you_tong_1 (-5276, 49, 2466) blocking the
       warehouse entrance cleanly inside Warehouse 4C along real walls with proper facades, and
       fixes wall-facing sfz_tiejiazi at (-5276, 49, 2483).

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive
session.lock, SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp update, and full
read-back verification + automated geometry assertions.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from datetime import datetime, timezone
import gzip
import json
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


def is_in_stash(x: int, y: int, z: int) -> bool:
    return -5236 <= x <= -5206 and 2512 <= z <= 2529 and y >= 48


def is_walkable_interior(name: str) -> bool:
    if name in AIR or name in ("raidpack:bunker_cable", "minecraft:ladder", "minecraft:iron_bars", "minecraft:water"):
        return True
    if name.startswith("zcraft_decorations:"):
        return True
    return False


def is_solid_full_wall(name: str) -> bool:
    if name in NON_WALL_BLOCKS:
        return False
    if name.startswith("zcraft_decorations:"):
        return False
    if "slab" in name or "stairs" in name or "door" in name or "trapdoor" in name:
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


class PassAFixPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.stats: dict[str, int] = Counter()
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
        if is_in_stash(x, y, z):
            raise ValueError(f"Attempted to edit protected Strelok's Stash cell {pos}")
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
        sh = self.shapes.get(f"{pid}|{HORIZONTAL.get(fac, 2)}|FULL")
        cells = {unpacked_position(int(k)) for k in sh["shapes"]} if sh else set()
        cells.add((0, 0, 0))
        origin_packed = packed_position(pos)
        # Also sweep a 5x4x5 neighborhood for any proxy pointing to this anchor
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

    def place_decor(self, name: str, pos: tuple[int, int, int], facing: str = "north", strict: bool = True) -> bool:
        variants = json.loads(self.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        sh = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if sh is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = {unpacked_position(int(k)) for k in sh["shapes"]}
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            self._assert_safe(q)
            cur = self.cur_name(q)
            if cur not in AIR:
                if strict:
                    raise ValueError(f"Decor collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
                return False
        if name != "deng_1":
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below = self.cur_name((pos[0] + dx, pos[1] - 1, pos[2] + dz))
                if not is_solid_full_wall(below):
                    if strict:
                        raise ValueError(f"No solid floor under {name} at {(pos[0]+dx, pos[1]-1, pos[2]+dz)}: {below}")
                    return False
        else:
            above = self.cur_name((pos[0], pos[1] + 1, pos[2]))
            if not is_solid_full_wall(above):
                if strict:
                    raise ValueError(f"No solid ceiling above deng_1 at {pos}: {above}")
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
        return True

    # =========================================================================
    # 1. ENTRANCE #3 STAIRS & PORTAL (-5160..-5154, Z=2445..2452, Y=62..73)
    # =========================================================================
    def fix_entrance3_stairs(self):
        self.part = "1_entrance3_stairs"

        # 1A. Lower flight (X=-5156..-5155, Z=2448..2451): continuous descent from mid-landing Y=65
        #     flush onto vestibule floor Y=63 (ZERO pit at Z=2451, ZERO cobblestone stairs at Z=2450!)
        for x in (-5156, -5155):
            # Z=2448: top step of lower flight (Y=65 stairs facing north -> steps down from Y=66 to Y=65)
            self.put_solid((x, 63, 2448), "stone_bricks")
            self.put_solid((x, 64, 2448), "stone_bricks")
            self.put_solid((x, 65, 2448), "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for y in (66, 67, 68):
                self.put_air((x, y, 2448))
            self.put_solid((x, 69, 2448), "stone_bricks")

            # Z=2449: bottom step of lower flight (Y=64 stairs facing north -> lands flush on Y=63 floor!)
            self.put_solid((x, 62, 2449), "stone_bricks")
            self.put_solid((x, 63, 2449), "stone_bricks")
            self.put_solid((x, 64, 2449), "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for y in (65, 66, 67, 68):
                self.put_air((x, y, 2449))
            self.put_solid((x, 69, 2449), "stone_bricks")

            # Z=2450: FLUSH floor Y=63 (was cobblestone_stairs descending into pit!)
            self.put_solid((x, 62, 2450), "stone_bricks")
            self.put_solid((x, 63, 2450), "smooth_stone")
            for y in (64, 65, 66, 67):
                self.put_air((x, y, 2450))
            self.put_solid((x, 68, 2450), "stone_brick_stairs", facing="south", half="top", shape="straight", waterlogged="false")

            # Z=2451: FLUSH floor Y=63 (was 1-block AIR pit!)
            self.put_solid((x, 62, 2451), "stone_bricks")
            self.put_solid((x, 63, 2451), "smooth_stone")
            for y in (64, 65, 66):
                self.put_air((x, y, 2451))
            self.put_solid((x, 67, 2451), "stone_brick_stairs", facing="south", half="top", shape="straight", waterlogged="false")
            self.put_solid((x, 68, 2451), "stone_bricks")

        # 1B. Mid-landing floor & ceiling (X=-5159..-5155, Z=2446..2447, Y=65..69)
        for z in (2446, 2447):
            for x in range(-5159, -5154):
                self.put_solid((x, 65, z), "smooth_stone")
                for y in (66, 67, 68):
                    self.put_air((x, y, z))
                if x >= -5157:
                    self.put_solid((x, 69, z), "stone_bricks")

        # 1C. Clean ALL stairwell walls (remove blue_wool, cobblestone, raw stone patches!)
        # North wall of mid-landing (Z=2445, X=-5160..-5154, Y=65..69)
        for x in range(-5160, -5153):
            self.put_solid((x, 65, 2445), "stone_bricks")
            self.put_solid((x, 66, 2445), "magenta_wool")
            self.put_solid((x, 67, 2445), "stone_bricks")
            self.put_solid((x, 68, 2445), "chiseled_quartz_block")
            self.put_solid((x, 69, 2445), "stone_bricks")

        # West wall of mid-landing & upper flight (X=-5160, Z=2446..2452)
        for z in range(2446, 2453):
            if z in (2446, 2447):
                self.put_solid((-5160, 65, z), "stone_bricks")
                self.put_solid((-5160, 66, z), "magenta_wool")
                self.put_solid((-5160, 67, z), "stone_bricks")
                self.put_solid((-5160, 68, z), "chiseled_quartz_block")
                self.put_solid((-5160, 69, z), "stone_bricks")
            else:
                # Upper flight west wall: step height = 66 + (z - 2448)
                step_y = 66 + (z - 2448)
                for y in range(step_y, min(73, step_y + 4)):
                    on = self.orig_name((-5160, y, z))
                    if on in ("minecraft:grass_block", "minecraft:dirt") and y >= 70:
                        continue
                    if y >= 71:
                        self.put_solid((-5160, y, z), "chiseled_stone_bricks")
                    elif y == step_y and z <= 2451:
                        self.put_solid((-5160, y, z), "magenta_wool")
                    else:
                        self.put_solid((-5160, y, z), "stone_bricks")
                # Clean backing stone directly under upper stairs
                self.put_solid((-5160, step_y - 1, z), "stone_bricks")

        # Center divider wall between upper & lower flights (X=-5157, Z=2448..2451)
        for z in range(2448, 2452):
            self.put_solid((-5157, 63, z), "stone_bricks")
            self.put_solid((-5157, 64, z), "magenta_wool" if z >= 2449 else "stone_bricks")
            self.put_solid((-5157, 65, z), "magenta_wool" if z == 2448 else "stone_bricks")
            for y in range(66, 70):
                self.put_solid((-5157, y, z), "stone_bricks")
            for y in range(70, 73):
                on = self.orig_name((-5157, y, z))
                if on in ("minecraft:stone", "minecraft:cobblestone", "minecraft:blue_wool", "minecraft:stone_bricks"):
                    self.put_solid((-5157, y, z), "chiseled_stone_bricks")

        # Also clean exposed raw stone on upper portal jambs at Z=2452 (X=-5160, -5157, Y=69..72)
        for wx in (-5160, -5157):
            for y in (69, 70, 71, 72):
                if self.orig_name((wx, y, 2452)) in ("minecraft:stone", "minecraft:cobblestone"):
                    self.put_solid((wx, y, 2452), "chiseled_stone_bricks" if y >= 70 else "stone_bricks")
        # Clean backing stone under upper flight steps (X=-5159..-5158, Z=2448..2452)
        for z in range(2448, 2453):
            step_y = 66 + (z - 2448)
            for x in (-5159, -5158):
                self.put_solid((x, step_y - 1, z), "stone_bricks")

        # East wall of mid-landing & lower flight (X=-5154, Z=2446..2451)
        for z in range(2446, 2452):
            if z in (2446, 2447):
                self.put_solid((-5154, 65, z), "stone_bricks")
                self.put_solid((-5154, 66, z), "magenta_wool")
                self.put_solid((-5154, 67, z), "stone_bricks")
                self.put_solid((-5154, 68, z), "chiseled_quartz_block")
                self.put_solid((-5154, 69, z), "stone_bricks")
            else:
                self.put_solid((-5154, 63, z), "stone_bricks")
                self.put_solid((-5154, 64, z), "magenta_wool" if z >= 2449 else "stone_bricks")
                self.put_solid((-5154, 65, z), "magenta_wool" if z == 2448 else "stone_bricks")
                self.put_solid((-5154, 66, z), "stone_bricks")
                self.put_solid((-5154, 67, z), "chiseled_quartz_block" if z >= 2450 else "stone_bricks")
                self.put_solid((-5154, 68, z), "chiseled_quartz_block" if z <= 2449 else "stone_bricks")
                self.put_solid((-5154, 69, z), "stone_bricks")

        # Mid-landing duty lamp centered above stairs (-5156, 68, 2447) under solid Y=69 stone_bricks
        self.place_decor("deng_1", (-5156, 68, 2447), "east", strict=True)

    # =========================================================================
    # 2. WIDEN ALL 5 1-BLOCK PASSAGES / SLITS & REMOVE WALL STUBS (Y=48..53)
    # =========================================================================
    def _build_tech_wall_col(self, x: int, z: int, y_top: int = 52):
        is_pil = (x % 6 == 0) or (z % 6 == 0)
        self.put_solid((x, 48, z), "stone_bricks")
        self.put_solid((x, 49, z), "magenta_wool")
        self.put_solid((x, 50, z), "gray_wool" if is_pil else "stone_bricks")
        self.put_solid((x, 51, z), "gray_wool" if is_pil else "stone_bricks")
        self.put_solid((x, y_top, z), "gray_wool" if is_pil else "chiseled_quartz_block")
        self.put_solid((x, y_top + 1, z), "stone_bricks")

    def _carve_corridor_box(self, x0: int, x1: int, z0: int, z1: int, y_top: int = 52):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                # Clean any old props/lamps inside the carved volume
                for y in range(49, y_top + 1):
                    if self.cur_name((x, y, z)).startswith("zcraft_decorations:"):
                        if self.cur_name((x, y, z)) != "zcraft_decorations:collision_proxy":
                            self.remove_decor((x, y, z))
                self.put_solid((x, 48, z), "smooth_stone")
                for y in range(49, y_top + 1):
                    self.put_air((x, y, z))
                self.put_solid((x, y_top + 1, z), "stone_bricks")

    def widen_all_narrow_passages(self):
        self.part = "2_widen_passages"

        # 2A. East Link Tunnel stub at (-5165, 50, 2455): remove 2x2 stub (-5170..-5169, Z=2456..2457)
        self._carve_corridor_box(-5170, -5169, 2455, 2457, y_top=52)
        for x in (-5170, -5169):
            self._build_tech_wall_col(x, 2458, y_top=52)
        # Also fix dirt floor at SE Shaft threshold (-5161, 48, 2456..2458) & move cramped corner lamp (-5162, 52, 2455)
        for z in (2456, 2457, 2458):
            self.put_solid((-5161, 48, z), "smooth_stone")
        self.remove_decor((-5162, 52, 2455))
        # Also remove cable at (-5168, 51, 2456) which was glued onto the removed stub!
        self.put_air((-5168, 51, 2456))

        # 2B. Medbay West Corridor slit (-5281, 51, 2537 -> X=-5276..-5271, Z=2537): widen to 3 blocks (Z=2536..2538)
        self._carve_corridor_box(-5276, -5271, 2536, 2538, y_top=52)
        for x in range(-5276, -5270):
            self._build_tech_wall_col(x, 2535, y_top=52)
            self._build_tech_wall_col(x, 2539, y_top=52)
        # Clear dangling cable at Medbay west wall Z=2538 (now open doorway!)
        self.put_air((-5270, 51, 2538))

        # 2C. North Tunnel -> Substation 4A slit (X=-5260..-5255, Z=2386): widen to 3 blocks (Z=2385..2387)
        self._carve_corridor_box(-5260, -5255, 2385, 2387, y_top=52)
        for x in range(-5260, -5254):
            self._build_tech_wall_col(x, 2384, y_top=52)
            self._build_tech_wall_col(x, 2388, y_top=52)

        # 2D. Medbay East Exit slit (X=-5250..-5246, Z=2541): widen to 3 blocks (Z=2540..2542)
        self._carve_corridor_box(-5250, -5246, 2540, 2542, y_top=52)
        for x in range(-5250, -5245):
            self._build_tech_wall_col(x, 2539, y_top=52)
            self._build_tech_wall_col(x, 2543, y_top=52)
        # Clear cable at (-5245, 51, 2540) which now faces the widened doorway
        self.put_air((-5245, 51, 2540))

        # 2E. North Tunnel Mid-Bulkhead slit (X=-5229, Z=2385): widen doorway to 3 blocks (Z=2384..2386) + trim stub (-5228, 2387)
        self._carve_corridor_box(-5229, -5229, 2384, 2386, y_top=52)
        self._carve_corridor_box(-5228, -5228, 2387, 2387, y_top=52)

    # =========================================================================
    # HELPER: DISCOVER CURRENT LOWER-LEVEL OPEN INTERIOR COLUMNS
    # =========================================================================
    def discover_lower_open(self) -> dict[tuple[int, int], int]:
        """Return {(x, z): y_top} for every lower-level interior column (excluding shafts & Stash)."""
        cols: dict[tuple[int, int], int] = {}
        for x in range(-5318, -5154):
            for z in range(2334, 2608):
                if is_in_stash(x, 50, z):
                    continue
                if -5199 <= x <= -5193 and 2353 <= z <= 2359:
                    continue
                if -5161 <= x <= -5153 and 2453 <= z <= 2461:
                    continue
                if -5224 <= x <= -5214 and 2605 <= z <= 2615:
                    continue
                n49, n50 = self.cur_name((x, 49, z)), self.cur_name((x, 50, z))
                if is_walkable_interior(n49) and is_walkable_interior(n50):
                    # Must have solid floor at Y=48
                    if self.cur_name((x, 48, z)) not in AIR:
                        y_top = 53 if (-5315 <= x <= -5263 and 2382 <= z <= 2494) else 52
                        cols[(x, z)] = y_top
        return cols

    # =========================================================================
    # 3. CEILING FRAMEDBLOCKS OVERHAUL (0 CORNER GAPS, 0 MISMATCHES, 0 FLOATING)
    # =========================================================================
    def rebuild_lower_ceilings(self, lower_cols: dict[tuple[int, int], int]):
        self.part = "3_ceiling_girders"

        # 3A. Fix floating haunch in South Drainage Gallery at Entrance #3 doorway (-5150, 67, 2454)
        #     (West edge was 16/16 hanging over open air into the vestibule at -5151, 67, 2454!)
        if self.cur_name((-5150, 67, 2454)) == "framedblocks:framed_collapsible_block":
            self.put_frame((-5150, 67, 2454), "chiseled_quartz_block", "down", (8, 8, 8, 8))

        # 3B. Wipe ALL old framed_collapsible_block in lower level (Y=52..53, outside Part 1 & Stash)
        wiped = 0
        for x in range(-5318, -5154):
            for z in range(2334, 2608):
                if is_in_stash(x, 52, z):
                    continue
                for y in (52, 53):
                    if self.cur_name((x, y, z)) == "framedblocks:framed_collapsible_block":
                        self.put_air((x, y, z))
                        wiped += 1
        self.stats["old_lower_frames_wiped"] = wiped

        # 3C. Ensure solid dark concrete ceiling cap (stone_bricks) directly above EVERY interior cell
        #     AND above every adjacent wall cell at y_top + 1 so ZERO bright/legacy blocks can peek through!
        for (x, z), y_top in lower_cols.items():
            self.put_solid((x, y_top + 1, z), "stone_bricks")
            # At Main Hall Y=53 <-> corridor Y=52 transitions, ensure solid bulkhead header at Y=53
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nb = (x + dx, z + dz)
                if nb not in lower_cols and not is_in_stash(nb[0], y_top + 1, nb[1]):
                    # Don't overwrite shaft interiors!
                    if (-5199 <= nb[0] <= -5193 and 2353 <= nb[1] <= 2359) or \
                       (-5161 <= nb[0] <= -5153 and 2453 <= nb[1] <= 2461) or \
                       (-5224 <= nb[0] <= -5214 and 2605 <= nb[1] <= 2615):
                        continue
                    if self.cur_name((nb[0], y_top + 1, nb[1])) not in ("minecraft:stone_bricks",):
                        if is_solid_full_wall(self.cur_name((nb[0], y_top + 1, nb[1]))):
                            self.put_solid((nb[0], y_top + 1, nb[1]), "stone_bricks")

        # 3D. Build clean wall-to-wall monolithic transverse girders (depth=8, 0/16 step, NO perpendicular haunches!)
        # Collect candidate girder lines:
        #   - EW tunnels/passages: girder along Z (fixed x), spanning wall-to-wall
        #   - NS corridors & Main Hall: girder along X (fixed z), spanning wall-to-wall
        def is_ew_zone(x: int, z: int) -> bool:
            if -5258 <= x <= -5162 and 2450 <= z <= 2475:
                return True
            if -5260 <= x <= -5224 and 2580 <= z <= 2594:
                return True
            if -5276 <= x <= -5271 and 2536 <= z <= 2538:
                return True
            if -5260 <= x <= -5255 and 2385 <= z <= 2387:
                return True
            if -5250 <= x <= -5246 and 2540 <= z <= 2542:
                return True
            return False

        # Find contiguous wall-to-wall segments for EW girders (along Z at fixed x)
        ew_x_set = sorted({x for (x, z) in lower_cols if is_ew_zone(x, z) and (x % 7 == 0 or x in (-5274, -5258, -5248))})
        girder_cells: set[tuple[int, int, int]] = set()

        for x in ew_x_set:
            zs = sorted(z for (cx, z) in lower_cols if cx == x and is_ew_zone(cx, z))
            # Split into contiguous z runs with uniform y_top
            i = 0
            while i < len(zs):
                j = i
                yt = lower_cols[(x, zs[i])]
                while j + 1 < len(zs) and zs[j + 1] == zs[j] + 1 and lower_cols[(x, zs[j + 1])] == yt:
                    j += 1
                seg = zs[i : j + 1]
                i = j + 1
                if len(seg) < 2 or len(seg) > 14:
                    continue
                # Both ends MUST touch real solid full walls at y=yt!
                z_lo, z_hi = seg[0], seg[-1]
                if not is_solid_full_wall(self.cur_name((x, yt, z_lo - 1))):
                    continue
                if not is_solid_full_wall(self.cur_name((x, yt, z_hi + 1))):
                    continue
                # Skip if any cell is occupied by a deng_1 lamp (we'll relocate conflicting lamps in widened zones, skip elsewhere)
                if any(self.cur_name((x, yt, z)) == "zcraft_decorations:deng_1" for z in seg):
                    continue
                for z in seg:
                    if z == z_lo:
                        depths = (8, 16, 16, 8)
                    elif z == z_hi:
                        depths = (16, 8, 8, 16)
                    else:
                        depths = (8, 8, 8, 8)
                    self.put_frame((x, yt, z), "chiseled_quartz_block", "down", depths)
                    girder_cells.add((x, yt, z))

        # Find contiguous wall-to-wall segments for NS/Main Hall girders (along X at fixed z % 8 == 0)
        ns_z_set = sorted({z for (x, z) in lower_cols if not is_ew_zone(x, z) and z % 8 == 0})
        for z in ns_z_set:
            xs = sorted(x for (x, cz) in lower_cols if cz == z and not is_ew_zone(x, cz))
            i = 0
            while i < len(xs):
                j = i
                yt = lower_cols[(xs[i], z)]
                while j + 1 < len(xs) and xs[j + 1] == xs[j] + 1 and lower_cols[(xs[j + 1], z)] == yt:
                    j += 1
                seg = xs[i : j + 1]
                i = j + 1
                if len(seg) < 2:
                    continue
                x_lo, x_hi = seg[0], seg[-1]
                if not is_solid_full_wall(self.cur_name((x_lo - 1, yt, z))):
                    continue
                if not is_solid_full_wall(self.cur_name((x_hi + 1, yt, z))):
                    continue
                if any(self.cur_name((x, yt, z)) == "zcraft_decorations:deng_1" for x in seg):
                    continue
                # Ensure no perpendicular girder cell touches this segment (zero corner clash!)
                if any(
                    (x + dx, yt, z + dz) in girder_cells
                    for x in seg
                    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                ):
                    continue
                for x in seg:
                    if x == x_lo:
                        depths = (16, 16, 8, 8)
                    elif x == x_hi:
                        depths = (8, 8, 16, 16)
                    else:
                        depths = (8, 8, 8, 8)
                    self.put_frame((x, yt, z), "chiseled_quartz_block", "down", depths)
                    girder_cells.add((x, yt, z))

        self.stats["new_clean_girder_cells"] = len(girder_cells)

        # 3E. Place clean centered deng_1 lamps in all widened passages (well clear of girders!)
        for lx, ly, lz in [
            (-5169, 52, 2456),  # East Link Tunnel (widened stub area)
            (-5163, 52, 2456),  # East Link Tunnel (centered before SE Shaft, replacing corner lamp)
            (-5273, 52, 2537),  # Medbay West Corridor (widened to 3 wide, 1 block east of -5274 girder)
            (-5257, 52, 2386),  # North Tunnel -> Substation 4A (widened to 3 wide, 1 block east of -5258 girder)
            (-5247, 52, 2541),  # Medbay East Exit (widened to 3 wide, 1 block east of -5248 girder)
        ]:
            if self.cur_name((lx, ly, lz)) in AIR and is_solid_full_wall(self.cur_name((lx, ly + 1, lz))):
                self.place_decor("deng_1", (lx, ly, lz), "east", strict=True)

    # =========================================================================
    # 4. COMPLETE PURGE OF raidpack:bunker_cable STUBS & CORNER TAILS
    # =========================================================================
    def purge_cable_stubs(self):
        self.part = "4_purge_cable_stubs"

        def wall_offset(mount: str) -> tuple[int, int, int]:
            return {
                "ceiling": (0, 1, 0),
                "wall_north": (0, 0, -1),
                "wall_south": (0, 0, 1),
                "wall_west": (-1, 0, 0),
                "wall_east": (1, 0, 0),
            }[mount]

        def has_backing(pos: tuple[int, int, int], mount: str) -> bool:
            dx, dy, dz = wall_offset(mount)
            return is_solid_full_wall(self.cur_name((pos[0] + dx, pos[1] + dy, pos[2] + dz)))

        # Gather ALL raidpack:bunker_cable outside Part 1 & Stash
        cables: dict[tuple[int, int, int], tuple[str, str]] = {}
        for x in range(-5322, -5144):
            for z in range(2330, 2618):
                for y in range(47, 78):
                    if is_in_part1(x, y, z) or is_in_stash(x, y, z):
                        continue
                    if self.cur_name((x, y, z)) == "raidpack:bunker_cable":
                        pr = self.cur_props((x, y, z))
                        cables[(x, y, z)] = (get(pr, "axis", "x"), get(pr, "mount", "wall_north"))

        # First delete any floating cable (no backing wall)
        for pos, (axis, mount) in list(cables.items()):
            if not has_backing(pos, mount):
                self.put_air(pos)
                del cables[pos]
                self.stats["cables_deleted_floating"] += 1

        # Group into maximal straight runs by (axis, mount)
        visited: set[tuple[int, int, int]] = set()
        runs: list[tuple[str, str, list[tuple[int, int, int]]]] = []
        for pos, (axis, mount) in sorted(cables.items()):
            if pos in visited:
                continue
            step = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}[axis]
            cur = pos
            while (cur[0] - step[0], cur[1] - step[1], cur[2] - step[2]) in cables and \
                  cables[(cur[0] - step[0], cur[1] - step[1], cur[2] - step[2])] == (axis, mount):
                cur = (cur[0] - step[0], cur[1] - step[1], cur[2] - step[2])
            run = []
            while cur in cables and cables[cur] == (axis, mount):
                visited.add(cur)
                run.append(cur)
                cur = (cur[0] + step[0], cur[1] + step[1], cur[2] + step[2])
            runs.append((axis, mount, run))

        deleted_runs = 0
        deleted_blocks = 0
        extended_blocks = 0
        trimmed_blocks = 0

        for axis, mount, run in runs:
            # Always keep valid vertical shaft risers (axis == "y", len >= 4)
            if axis == "y":
                if len(run) < 4:
                    for p in run:
                        self.put_air(p)
                        deleted_blocks += 1
                    deleted_runs += 1
                continue

            # Keep upper gallery / vestibule runs (Y == 66) if len >= 4
            if run[0][1] >= 64:
                if len(run) < 4:
                    for p in run:
                        self.put_air(p)
                        deleted_blocks += 1
                    deleted_runs += 1
                continue

            step = {"x": (1, 0, 0), "z": (0, 0, 1)}[axis]

            # 1. Immediately DELETE any stub shorter than 4 blocks!
            if len(run) < 4:
                for p in run:
                    self.put_air(p)
                    deleted_blocks += 1
                deleted_runs += 1
                continue

            # 2. Try to extend each end by 1 block into an INNER corner (so it plugs cleanly into the perpendicular wall!)
            for side in (0, 1):
                end_p = run[0] if side == 0 else run[-1]
                sgn = -1 if side == 0 else 1
                nxt = (end_p[0] + sgn * step[0], end_p[1], end_p[2] + sgn * step[2])
                beyond = (nxt[0] + sgn * step[0], nxt[1], nxt[2] + sgn * step[2])
                if not is_in_part1(*nxt) and not is_in_stash(*nxt):
                    if self.cur_name(nxt) in AIR and has_backing(nxt, mount) and is_solid_full_wall(self.cur_name(beyond)):
                        self.put_cable(nxt, axis=axis, mount=mount)
                        if side == 0:
                            run.insert(0, nxt)
                        else:
                            run.append(nxt)
                        extended_blocks += 1

            # 3. Trim any OUTER-CORNER / DOORWAY / COLUMN-EDGE overhanging tail!
            #    An endpoint is a hanging outer-corner tail if the cell past it along the axis is AIR
            #    AND the backing wall does NOT continue past it (i.e. wall abruptly ends in air/doorway).
            changed = True
            while run and changed:
                changed = False
                for side in (0, 1):
                    if not run:
                        break
                    end_p = run[0] if side == 0 else run[-1]
                    sgn = -1 if side == 0 else 1
                    nxt = (end_p[0] + sgn * step[0], end_p[1], end_p[2] + sgn * step[2])
                    if self.cur_name(nxt) in AIR and not has_backing(nxt, mount):
                        # Outer corner / doorway edge! Trim this cell off.
                        self.put_air(end_p)
                        if side == 0:
                            run.pop(0)
                        else:
                            run.pop()
                        trimmed_blocks += 1
                        changed = True

            # 4. Check surviving run length & termination:
            #    - Must be >= 4 blocks after trimming!
            #    - If length <= 5 and BOTH ends still float in air (not touching any perpendicular wall),
            #      it's a short disconnected patch on a diagonal wall -> delete it too!
            if len(run) < 4:
                for p in run:
                    self.put_air(p)
                    deleted_blocks += 1
                deleted_runs += 1
                continue

            p_before = (run[0][0] - step[0], run[0][1], run[0][2] - step[2])
            p_after = (run[-1][0] + step[0], run[-1][1], run[-1][2] + step[2])
            end0_solid = is_solid_full_wall(self.cur_name(p_before))
            end1_solid = is_solid_full_wall(self.cur_name(p_after))
            if len(run) <= 5 and (not end0_solid) and (not end1_solid):
                for p in run:
                    self.put_air(p)
                    deleted_blocks += 1
                deleted_runs += 1
                continue

        self.stats["cable_runs_deleted"] = deleted_runs
        self.stats["cable_blocks_deleted"] = deleted_blocks
        self.stats["cable_blocks_trimmed"] = trimmed_blocks
        self.stats["cable_blocks_extended_to_wall"] = extended_blocks

    # =========================================================================
    # 5. REMOVE FOREIGN WALL STRIPES & CHECKERBOARD FLOOR NOISE
    # =========================================================================
    def fix_walls_and_floors(self, lower_cols: dict[tuple[int, int], int]):
        self.part = "5_walls_and_floors"

        # 5A. Remove foreign green_wool / white_concrete bleed facing the concrete East Corridor
        #     around (-5263, 50, 2473), Warehouse 4C boundary (Z>=2461), and stray blocks in East Tunnel!
        foreign_fixed = 0
        for x in range(-5318, -5154):
            for z in range(2334, 2608):
                if is_in_stash(x, 50, z):
                    continue
                for y in range(49, 54):
                    n = self.cur_name((x, y, z))
                    if n in ("minecraft:green_wool", "minecraft:white_concrete"):
                        # Keep Lab 4B interior walls (X <= -5267, 2425 <= Z <= 2460), EXCEPT if facing East Corridor/Warehouse!
                        in_clean_lab4b = (-5315 <= x <= -5267 and 2425 <= z <= 2460)
                        faces_east_corridor = (x >= -5266) or (z >= 2461)
                        if (not in_clean_lab4b) or faces_east_corridor:
                            is_pil = (x % 6 == 0) or (z % 6 == 0)
                            self.put_solid((x, y, z), "gray_wool" if is_pil else "stone_bricks")
                            foreign_fixed += 1
        self.stats["foreign_green_white_fixed"] = foreign_fixed

        # 5B. Clean legacy blue_wool / raw stone patches exposed inside SE Shaft & West Tower lower margins
        #     (strictly outside Part 1!)
        legacy_fixed = 0
        for x in range(-5161, -5152):
            for z in range(2452, 2462):
                for y in range(49, 54):
                    n = self.cur_name((x, y, z))
                    if n in ("minecraft:blue_wool", "minecraft:stone", "minecraft:cobblestone"):
                        adj_air = any(self.cur_name((x + dx, y, z + dz)) in AIR for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                        if adj_air:
                            self.put_solid((x, y, z), "chiseled_quartz_block" if y == 53 else "stone_bricks")
                            legacy_fixed += 1
        # West Spiral Tower lower floor dirt -> smooth_stone (strictly X <= -5194, never touching Part 1 X=-5193!)
        for x in range(-5199, -5193):
            for z in range(2353, 2360):
                if self.cur_name((x, 48, z)) == "minecraft:dirt":
                    self.put_solid((x, 48, z), "smooth_stone")
                    legacy_fixed += 1
        # South Spiral Shaft floor dirt -> smooth_stone
        for x in range(-5224, -5213):
            for z in range(2605, 2616):
                if self.cur_name((x, 48, z)) == "minecraft:dirt":
                    self.put_solid((x, 48, z), "smooth_stone")
                    legacy_fixed += 1
        self.stats["legacy_shaft_wall_floor_fixed"] = legacy_fixed

        # 5C. Eliminate floor checkerboard noise across ENTIRE lower level (Y=48)
        #     + Entrance #3 Vestibule & South Drainage Gallery (Y=63, Z>=2379)!
        reset_floor = 0
        for (x, z) in lower_cols:
            fl = self.cur_name((x, 48, z))
            if fl in ("minecraft:clay", "minecraft:netherrack", "minecraft:dirt", "minecraft:cobblestone"):
                self.put_solid((x, 48, z), "smooth_stone")
                reset_floor += 1

        # Vestibule Y=63 & South Drainage Gallery Y=63 (Z>=2379 — strictly outside Part 1 Z<=2378!)
        for x in range(-5160, -5147):
            for z in range(2379, 2464):
                if is_in_part1(x, 63, z):
                    continue
                if self.cur_name((x, 63, z)) == "minecraft:clay":
                    self.put_solid((x, 63, z), "smooth_stone")
                    reset_floor += 1
        self.stats["floor_checkerboard_reset"] = reset_floor

        # 5D. Add rare, purposeful, COHERENT 2-4 block damp/oil patches (NEVER isolated 1x1 speckles!)
        #     Anchored strictly at physical sources: generators, oil/rad/bio barrels, drainage grates, shaft landings.
        stain_sources: list[tuple[int, int]] = []
        source_props = {
            "zcraft_decorations:sfz_fadianji",
            "zcraft_decorations:sfz_youtong",
            "zcraft_decorations:you_tong_1",
            "zcraft_decorations:sfz_fushetong",
            "zcraft_decorations:du_yao_tong_1",
        }
        for (x, z) in sorted(lower_cols):
            if self.cur_name((x, 49, z)) in source_props:
                stain_sources.append((x, z))
        # Also add a few deliberate damp spots near drainage grate & shaft thresholds
        stain_sources.extend([
            (-5290, 2443),  # next to central grate in 4B
            (-5282, 2446),  # next to central grate in 4B
            (-5162, 2456),  # SE Shaft bottom threshold
            (-5225, 2594),  # South Spiral Shaft threshold
        ])

        placed_stains: set[tuple[int, int]] = set()
        patch_count = 0
        for sx, sz in stain_sources:
            # Space patches apart so they don't merge into huge messy blobs or noise
            if any(abs(sx - px) + abs(sz - pz) <= 4 for px, pz in placed_stains):
                continue
            # Build a small coherent 3-cell L-shape or 2x2 damp stain strictly on smooth_stone lower_cols
            h = ((sx * 374761393) ^ (sz * 668265263)) & 0xFF
            pattern = [
                [(0, 0), (1, 0), (0, 1)],
                [(0, 0), (-1, 0), (0, 1)],
                [(0, 0), (1, 0), (0, -1)],
                [(0, 0), (1, 0), (1, 1), (0, 1)],
            ][h % 4]
            cells = [
                (sx + dx, sz + dz)
                for dx, dz in pattern
                if (sx + dx, sz + dz) in lower_cols and self.cur_name((sx + dx, 48, sz + dz)) == "minecraft:smooth_stone"
            ]
            # Guarantee patch is contiguous and size >= 2 (NEVER an isolated 1x1 block!)
            if len(cells) >= 2:
                # Filter to connected component of cells[0]
                comp = [cells[0]]
                rem = set(cells[1:])
                q = deque([cells[0]])
                while q:
                    cx, cz = q.popleft()
                    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                        nb = (cx + dx, cz + dz)
                        if nb in rem:
                            rem.remove(nb)
                            comp.append(nb)
                            q.append(nb)
                if len(comp) >= 2:
                    for cx, cz in comp:
                        self.put_solid((cx, 48, cz), "clay")
                        placed_stains.add((cx, cz))
                    patch_count += 1

        # Rare coherent 2-block damp strips next to the drainage grate in South Drainage Gallery (X=-5148, Y=63)
        for z in (2394, 2418, 2436, 2458):
            if self.cur_name((-5148, 63, z)) == "minecraft:smooth_stone" and self.cur_name((-5148, 63, z + 1)) == "minecraft:smooth_stone":
                self.put_solid((-5148, 63, z), "clay")
                self.put_solid((-5148, 63, z + 1), "clay")
                patch_count += 1

        self.stats["coherent_damp_patches"] = patch_count
        self.stats["coherent_damp_blocks"] = len(placed_stains) + 8

    # =========================================================================
    # 6. CLEAR WAREHOUSE 4C ENTRANCE (-5271, 50, 2469) & FIX PROP FACADES
    # =========================================================================
    def fix_warehouse_entrance_props(self):
        self.part = "6_warehouse_entrance_props"

        # 6A. Remove sfz_huojiaman blocking the Warehouse 4C entrance at (-5274, 49, 2466)
        #     and relocate it flush against the solid east wall inside Warehouse 4C at (-5274, 49, 2464) facing west!
        if self.cur_name((-5274, 49, 2466)) == "zcraft_decorations:sfz_huojiaman":
            self.remove_decor((-5274, 49, 2466))
            self.place_decor("sfz_huojiaman", (-5274, 49, 2464), "west", strict=True)
            self.stats["relocated_entrance_racks"] += 1

        # 6B. Remove you_tong_1 (3-block wide barrels) blocking the Warehouse 4C entrance at (-5276, 49, 2466)
        #     and relocate cleanly inside Warehouse 4C at (-5293, 49, 2484) facing north!
        if self.cur_name((-5276, 49, 2466)) == "zcraft_decorations:you_tong_1":
            self.remove_decor((-5276, 49, 2466))
            self.place_decor("you_tong_1", (-5293, 49, 2484), "north", strict=True)
            self.stats["relocated_entrance_barrels"] += 1

        # 6C. Fix sfz_tiejiazi at (-5276, 49, 2483) which was facing west directly into solid wall (-5277, 49, 2483)!
        if self.cur_name((-5276, 49, 2483)) == "zcraft_decorations:sfz_tiejiazi":
            if get(self.cur_props((-5276, 49, 2483)), "facing", "") == "west":
                self.remove_decor((-5276, 49, 2483))
                self.place_decor("sfz_tiejiazi", (-5276, 49, 2483), "east", strict=True)
                self.stats["fixed_wall_facing_racks"] += 1

    # =========================================================================
    # AUTOMATED GEOMETRY ASSERTIONS (WORKS ON PLAN OR READ-BACK WORLDVIEW!)
    # =========================================================================
    def build(self):
        self.fix_entrance3_stairs()
        self.widen_all_narrow_passages()
        lower_cols = self.discover_lower_open()
        self.rebuild_lower_ceilings(lower_cols)
        self.purge_cable_stubs()
        self.fix_walls_and_floors(lower_cols)
        self.fix_warehouse_entrance_props()
        return self


def run_geometry_assertions(view_or_plan, label: str = "CHECK") -> dict:
    """Run all mandatory Pass A static geometry audits against either a PassAFixPlan or a read-back WorldView."""
    is_plan = isinstance(view_or_plan, PassAFixPlan)

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    def bprops(pos):
        return view_or_plan.cur_props(pos) if is_plan else get(view_or_plan.block(pos), "Properties", {})

    def bbe(pos):
        return view_or_plan.cur_be(pos) if is_plan else view_or_plan.entities.get(pos)

    report = {}

    # 1. Protected Part 1 blocks (6/6)
    p1_ok = 0
    for pos, expected in PART1_PROTECTED_DOORS_AND_SAFES.items():
        actual = bname(pos)
        assert actual == expected, f"[{label}] Protected Part 1 block {pos}: expected {expected}, got {actual}"
        p1_ok += 1
    report["part1_protected_intact"] = f"{p1_ok}/6"

    # 2. Entrance #3 stair continuity & zero pit / zero legacy patches
    for x in (-5156, -5155):
        assert bname((x, 65, 2448)) == "minecraft:stone_brick_stairs", f"[{label}] Missing step at {(x,65,2448)}"
        assert bname((x, 64, 2449)) == "minecraft:stone_brick_stairs", f"[{label}] Missing step at {(x,64,2449)}"
        assert bname((x, 63, 2450)) == "minecraft:smooth_stone", f"[{label}] Pit/step at {(x,63,2450)}: {bname((x,63,2450))}"
        assert bname((x, 63, 2451)) == "minecraft:smooth_stone", f"[{label}] Pit at {(x,63,2451)}: {bname((x,63,2451))}"
        assert bname((x, 64, 2450)) in AIR and bname((x, 65, 2450)) in AIR
        assert bname((x, 64, 2451)) in AIR and bname((x, 65, 2451)) in AIR
    e3_legacy = []
    for x in range(-5160, -5153):
        for z in range(2445, 2452):
            for y in range(63, 70):
                n = bname((x, y, z))
                if n in ("minecraft:blue_wool", "minecraft:cobblestone", "minecraft:cobblestone_stairs"):
                    e3_legacy.append(((x, y, z), n))
    assert not e3_legacy, f"[{label}] Legacy blocks remain in Entrance #3 stairwell: {e3_legacy[:10]}"
    report["entrance3_pit_and_legacy"] = "0 pits, 0 legacy patches"

    # 3. Lower-level passage width audit (0 1-block slits!)
    lower_open = set()
    for x in range(-5318, -5154):
        for z in range(2334, 2608):
            if is_in_stash(x, 50, z):
                continue
            if (-5199 <= x <= -5193 and 2353 <= z <= 2359) or \
               (-5161 <= x <= -5153 and 2453 <= z <= 2461) or \
               (-5224 <= x <= -5214 and 2605 <= z <= 2615):
                continue
            if is_walkable_interior(bname((x, 49, z))) and is_walkable_interior(bname((x, 50, z))) and bname((x, 48, z)) not in AIR:
                lower_open.add((x, z))

    slits = []
    for (x, z) in lower_open:
        w = (x - 1, z) in lower_open
        e = (x + 1, z) in lower_open
        n = (x, z - 1) in lower_open
        s = (x, z + 1) in lower_open
        if (w and e and not n and not s) or (n and s and not w and not e):
            slits.append((x, z))
    assert not slits, f"[{label}] 1-block slits still exist: {slits[:15]}"

    # Explicitly verify all 5 widened nodes have >=3 clear width and >=3 clear height (Y=49..51 air, Y=52 air/lamp/girder)
    widened_checks = [
        ("East Link Tunnel (-5170..-5169)", range(-5170, -5168), range(2455, 2458)),
        ("Medbay West (-5276..-5271)", range(-5276, -5270), range(2536, 2539)),
        ("North Tunnel->4A (-5260..-5255)", range(-5260, -5254), range(2385, 2388)),
        ("Medbay East (-5250..-5246)", range(-5250, -5245), range(2540, 2543)),
        ("North Bulkhead (-5229)", range(-5229, -5228), range(2384, 2387)),
    ]
    for name, xr, zr in widened_checks:
        for x in xr:
            for z in zr:
                assert bname((x, 48, z)) in ("minecraft:smooth_stone", "minecraft:clay"), f"[{label}] Bad floor in {name} at {(x,48,z)}"
                for y in (49, 50, 51):
                    assert bname((x, y, z)) in AIR, f"[{label}] Blocked cell in {name} at {(x,y,z)}: {bname((x,y,z))}"
    report["lower_1block_slits"] = 0
    report["widened_nodes_verified"] = "5/5 (>=3 blocks wide, >=3 blocks high)"

    # 4. raidpack:bunker_cable stub audit (outside Part 1 & Stash)
    cables = {}
    for x in range(-5322, -5144):
        for z in range(2330, 2618):
            for y in range(47, 78):
                if is_in_part1(x, y, z) or is_in_stash(x, y, z):
                    continue
                if bname((x, y, z)) == "raidpack:bunker_cable":
                    pr = bprops((x, y, z))
                    cables[(x, y, z)] = (get(pr, "axis", "?"), get(pr, "mount", "?"))

    visited = set()
    short_stubs = []
    outer_tails = []
    floating_cables = []
    valid_runs = 0
    for pos, (axis, mount) in sorted(cables.items()):
        dx, dy, dz = {"ceiling": (0, 1, 0), "wall_north": (0, 0, -1), "wall_south": (0, 0, 1), "wall_west": (-1, 0, 0), "wall_east": (1, 0, 0)}[mount]
        if not is_solid_full_wall(bname((pos[0] + dx, pos[1] + dy, pos[2] + dz))):
            floating_cables.append(pos)
        if pos in visited:
            continue
        step = {"x": (1, 0, 0), "y": (0, 1, 0), "z": (0, 0, 1)}[axis]
        cur = pos
        while (cur[0] - step[0], cur[1] - step[1], cur[2] - step[2]) in cables and \
              cables[(cur[0] - step[0], cur[1] - step[1], cur[2] - step[2])] == (axis, mount):
            cur = (cur[0] - step[0], cur[1] - step[1], cur[2] - step[2])
        run = []
        while cur in cables and cables[cur] == (axis, mount):
            visited.add(cur)
            run.append(cur)
            cur = (cur[0] + step[0], cur[1] + step[1], cur[2] + step[2])
        if len(run) < 4:
            short_stubs.append((len(run), axis, mount, run[0], run[-1]))
        else:
            valid_runs += 1
            if axis in ("x", "z") and run[0][1] < 64:
                for side in (0, 1):
                    end_p = run[0] if side == 0 else run[-1]
                    sgn = -1 if side == 0 else 1
                    nxt = (end_p[0] + sgn * step[0], end_p[1], end_p[2] + sgn * step[2])
                    if bname(nxt) in AIR and not is_solid_full_wall(bname((nxt[0] + dx, nxt[1] + dy, nxt[2] + dz))):
                        outer_tails.append((end_p, axis, mount))
    assert not floating_cables, f"[{label}] Floating cables: {floating_cables[:10]}"
    assert not short_stubs, f"[{label}] Short cable stubs (<4) remain: {short_stubs[:10]}"
    assert not outer_tails, f"[{label}] Outer-corner cable tails remain: {outer_tails[:10]}"
    report["cables_total_surviving"] = f"{len(cables)} blocks across {valid_runs} clean runs"
    report["cable_stubs_lt4"] = 0
    report["cable_outer_tails"] = 0

    # 5. Ceiling FramedBlocks audit (outside Part 1 & Stash, Y=47..69)
    frames = {}
    for x in range(-5322, -5144):
        for z in range(2330, 2618):
            for y in range(47, 70):
                if is_in_part1(x, y, z) or is_in_stash(x, y, z):
                    continue
                if bname((x, y, z)) == "framedblocks:framed_collapsible_block":
                    be = bbe((x, y, z))
                    off = get(be, "offsets", 0) if be else 0
                    ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
                    f = get(be, "face", -1) if be else -1
                    frames[(x, y, z)] = (f, ds)

    floating_h = []
    mismatches = []
    bad_above = []
    corner_pockets = []
    for (x, y, z), (f, ds) in frames.items():
        if f != 0:
            continue
        ab = bname((x, y + 1, z))
        if not is_solid_full_wall(ab) or ab in ("minecraft:stone", "minecraft:dirt", "minecraft:blue_wool", "minecraft:cobblestone"):
            bad_above.append(((x, y, z), ab))
        sw, nw, ne, se = ds
        for side, edge_ds, (dx, dz) in [("W", (sw, nw), (-1, 0)), ("E", (ne, se), (1, 0)), ("N", (nw, ne), (0, -1)), ("S", (sw, se), (0, 1))]:
            nb = (x + dx, y, z + dz)
            if edge_ds == (16, 16) and bname(nb) in AIR:
                floating_h.append(((x, y, z), side, ds))
            if nb in frames and frames[nb][0] == 0:
                nds = frames[nb][1]
                if side == "W" and (sw, nw) != (nds[3], nds[2]):
                    mismatches.append(((x, y, z), nb, ds, nds))
                elif side == "N" and (nw, ne) != (nds[0], nds[3]):
                    mismatches.append(((x, y, z), nb, ds, nds))

    for (x, z) in lower_open:
        for y in (52, 53):
            if bname((x, y, z)) in AIR:
                adj = [s for s, (dx, dz) in [("N", (0, -1)), ("S", (0, 1)), ("W", (-1, 0)), ("E", (1, 0))] if (x + dx, y, z + dz) in frames]
                if (("N" in adj or "S" in adj) and ("W" in adj or "E" in adj)):
                    corner_pockets.append((x, y, z))

    assert not bad_above, f"[{label}] Ceiling frames with bad above block: {bad_above[:10]}"
    assert not floating_h, f"[{label}] Floating haunches over air: {floating_h[:10]}"
    assert not mismatches, f"[{label}] Frame depth mismatches: {mismatches[:10]}"
    assert not corner_pockets, f"[{label}] Corner air pockets between perpendicular frames: {corner_pockets[:10]}"
    report["ceiling_frames_total"] = len(frames)
    report["ceiling_corner_gaps_mismatches_floating"] = "0 gaps, 0 mismatches, 0 floating, 0 bad-above"

    # 6. Foreign wall stripes & floor checkerboard audit
    foreign_bleed = []
    for x in range(-5266, -5154):
        for z in range(2334, 2608):
            if is_in_stash(x, 50, z):
                continue
            for y in range(49, 54):
                if bname((x, y, z)) in ("minecraft:green_wool", "minecraft:white_concrete"):
                    foreign_bleed.append((x, y, z))
    assert not foreign_bleed, f"[{label}] Foreign green/white bleed remains: {foreign_bleed[:10]}"

    isolated_clay = []
    clay_total = 0
    for (x, z) in lower_open:
        fl = bname((x, 48, z))
        assert fl != "minecraft:netherrack", f"[{label}] Netherrack checkerboard remains at {(x,48,z)}"
        assert fl != "minecraft:dirt", f"[{label}] Dirt floor remains at {(x,48,z)}"
        if fl == "minecraft:clay":
            clay_total += 1
            has_nb_clay = any(bname((x + dx, 48, z + dz)) == "minecraft:clay" for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if not has_nb_clay:
                isolated_clay.append((x, 48, z))
    assert not isolated_clay, f"[{label}] Isolated 1x1 clay floor speckles remain: {isolated_clay[:15]}"
    report["foreign_east_corridor_stripes"] = 0
    report["floor_isolated_checkerboard_tiles"] = 0
    report["floor_coherent_damp_tiles"] = f"{clay_total}/{len(lower_open)} ({100.0 * clay_total / max(1, len(lower_open)):.1f}%)"

    # 7. Warehouse 4C entrance clearance (-5277..-5271, Z=2466..2469)
    for x in range(-5277, -5271):
        for z in (2466, 2467):
            assert bname((x, 49, z)) in AIR, f"[{label}] Warehouse 4C entrance still blocked at {(x,49,z)}: {bname((x,49,z))}"
    assert bname((-5274, 49, 2464)) == "zcraft_decorations:sfz_huojiaman"
    assert bname((-5293, 49, 2484)) == "zcraft_decorations:you_tong_1"
    report["warehouse_4c_entrance"] = "CLEAR (>=4 blocks wide, racks/barrels cleanly relocated)"

    # 8. Every deng_1 lamp in modified/lower region has solid stone_bricks above it
    bad_lamps = []
    for x in range(-5318, -5145):
        for z in range(2334, 2616):
            for y in range(49, 70):
                if is_in_part1(x, y, z) or is_in_stash(x, y, z):
                    continue
                if bname((x, y, z)) == "zcraft_decorations:deng_1":
                    if not is_solid_full_wall(bname((x, y + 1, z))):
                        bad_lamps.append(((x, y, z), bname((x, y + 1, z))))
    assert not bad_lamps, f"[{label}] Floating deng_1 lamps: {bad_lamps[:10]}"
    report["floating_lamps"] = 0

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
    parser.add_argument("--apply", action="store_true", help="Safely write Pass A fixes to saves/projecty-world")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = PassAFixPlan(view).build()

    report = run_geometry_assertions(plan, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Corridors Pass A ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Stats: {dict(plan.stats)}")
    print("  Automated Geometry Assertions (PLAN):")
    for k, v in report.items():
        print(f"    - {k}: {v}")

    if not args.apply:
        print("\nDry-run passed ALL geometry assertions! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-lab-pass-a-{ts}"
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
        readback_report = run_geometry_assertions(verify_view, label="READ-BACK")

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

        print(f"\nAPPLIED & READ-BACK VERIFIED!")
        print(f"  Backup: {bdir}")
        for k, v in readback_report.items():
            print(f"    - {k}: {v}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
