"""Stage 1 — Rebuild the structural spine of Комплекс «Гранит» with true non-cubic FramedBlocks architecture.

Re-engineers the actual structural shells, barrel vaults, octagonal portals, and smooth ramp
instead of gluing wedges onto cubic walls:
  A. Upper Side Corridors & Wall Portals (Z=2148..2150, Z=2141..2143, X=-5486..-5484,
     X=-5463..-5461): carved 1 block UP into solid rock (Y=77) to form true flush
     octagonal vaulted tunnels starting directly at the Main Hall portal wall faces!
  B. Entrance Vestibule (Z=2145..2154, 7 blocks wide) & Main Ramp Hall (Z=2109..2144,
     11 blocks wide): removes legacy hanging wool boxes & uneven ceiling steps; carves
     continuous watertight curved concrete barrel vaults continuing the exterior arch
     indoors, with flush concrete tunnel ribs every 6 blocks.
  C. Smooth 18-block Concrete Vehicle Ramp (Z=2114..2131, Y=67..73) with seamless sloped
     wheel-guard curbs on both sides and a sleek cantilevered concrete viewing balcony.
  D. Lower Main Corridor to Bulkhead (Z=2069..2108, 11 blocks wide): carved 1 block UP
     into rock (Y=74) to form a true curved concrete barrel vault cleanly ABOVE the Y=72
     west air duct & east cable run, with a central concrete lighting beam supporting all
     4 existing ceiling lamps, clean transverse vault ribs, floor wheel-guard curbs (with
     prop clearance), arched transition portal at Z=2108, and splayed bulkhead framing.

Dry-run by default; --apply writes safely with exclusive session.lock, staged MCA
verification, MCA chunk timestamp update, read-back verification, and SHA-256 backup.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state
from nbtlib import get

WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}

PROTECTED_PREFIXES = ("zcraft_decorations:", "raidpack:", "examplemod:")
PROTECTED_EXACT = {
    "minecraft:light",
    "minecraft:redstone_lamp",
    "minecraft:sea_lantern",
    "minecraft:glowstone",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:chain",
    "minecraft:iron_bars",
    "minecraft:iron_door",
    "minecraft:iron_trapdoor",
    "minecraft:oak_trapdoor",
    "minecraft:spruce_trapdoor",
    "minecraft:dispenser",
    "minecraft:dropper",
    "minecraft:furnace",
    "minecraft:crafting_table",
    "minecraft:orange_glazed_terracotta",
    "minecraft:light_gray_glazed_terracotta",
    "minecraft:white_glazed_terracotta",
    "minecraft:hay_block",
    "minecraft:green_stained_glass",
    "minecraft:polished_blackstone_button",
    "minecraft:oak_leaves",
    "minecraft:spruce_leaves",
    "minecraft:spruce_wood",
    "minecraft:bookshelf",
    "minecraft:anvil",
    "minecraft:quartz_pillar",
    "minecraft:nether_quartz_ore",
    "minecraft:ice",
}

RAMP_FLOOR_MATS = {
    "minecraft:stone",
    "minecraft:stone_brick_slab",
    "minecraft:stone_bricks",
    "minecraft:smooth_stone",
    "minecraft:obsidian",
    "minecraft:netherrack",
    "minecraft:clay",
    "minecraft:chiseled_stone_bricks",
    "minecraft:cobblestone",
    "minecraft:sand",
}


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
    full_name = material if ":" in material else "minecraft:" + material
    st = {"Name": (8, full_name)}
    if props:
        st["Properties"] = (10, {k: (8, str(v)) for k, v in props.items()})
    return (10, {"type": (8, "framedblocks:block"), "state": (10, st)})


def make_collapsible_be(
    x: int,
    y: int,
    z: int,
    material: str,
    face: str,
    depths: tuple[int, int, int, int],
    props: dict[str, str] | None = None,
) -> dict:
    if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths):
        raise ValueError(f"Invalid depths {depths} at {(x, y, z)}")
    if max(depths) == 0:
        raise ValueError(f"Zero-volume collapsible block at {(x, y, z)}")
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


class GranitSpinePlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.edits.get(pos, self.view.block(pos)), "Name")

    def is_air_orig(self, pos: tuple[int, int, int]) -> bool:
        return self.orig_name(pos) in AIR

    def is_solid_wall_orig(self, pos: tuple[int, int, int]) -> bool:
        n = self.orig_name(pos)
        if n in AIR or any(n.startswith(p) for p in PROTECTED_PREFIXES):
            return False
        if n in PROTECTED_EXACT or n.startswith("framedblocks:"):
            return False
        if n.endswith("_slab") or n.endswith("_stairs") or n.endswith("_door") or n.endswith("_bars"):
            return False
        return True

    def has_nearby_prop(self, pos: tuple[int, int, int], radius: int = 1) -> bool:
        x, y, z = pos
        for dx in range(-radius, radius + 1):
            for dz in range(-radius, radius + 1):
                n = self.orig_name((x + dx, y, z + dz))
                if any(n.startswith(p) for p in PROTECTED_PREFIXES) or n in (
                    "minecraft:iron_bars",
                    "minecraft:emerald_block",
                    "minecraft:iron_block",
                ):
                    return True
        return False

    def _assert_safe(self, pos: tuple[int, int, int], allow_old_framed: bool = True, allow_chain: bool = False):
        x, y, z = pos
        if not (-5488 <= x <= -5459 and 66 <= y <= 81 and 2068 <= z <= 2154):
            raise ValueError(f"Edit outside Granit Spine bounds: {pos}")
        # Never touch exterior portal at Z>=2155 or North Warehouse / Armory / Canteen interiors
        old = self.orig_name(pos)
        if any(old.startswith(pref) for pref in PROTECTED_PREFIXES):
            raise ValueError(f"Protected mod/prop block {old} at {pos}")
        if old in PROTECTED_EXACT or "sign" in old:
            if allow_chain and old == "minecraft:chain":
                return
            raise ValueError(f"Protected fixture/sign {old} at {pos}")
        if old.startswith("framedblocks:") and not allow_old_framed:
            raise ValueError(f"Protected FramedBlock {old} at {pos}")

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos, allow_chain=True)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_solid(self, pos: tuple[int, int, int], material: str):
        self._assert_safe(pos)
        self.edits[pos] = state(material)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths)
        self.parts[self.part] += 1

    def put_haunch_against(
        self,
        pos: tuple[int, int, int],
        wall_side: str,
        material: str,
        top_depth: int = 16,
        bot_depth: int = 0,
    ):
        if wall_side == "north":
            self.put_frame(pos, material, "south", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "south":
            self.put_frame(pos, material, "north", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "west":
            self.put_frame(pos, material, "east", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "east":
            self.put_frame(pos, material, "west", (top_depth, bot_depth, bot_depth, top_depth))
        else:
            raise ValueError(wall_side)

    # ------------------------------------------------------------------
    # A. Upper Side Corridors & True Flush Octagonal Portals (Carved UP into Y=77 rock!)
    # ------------------------------------------------------------------
    def build_upper_side_corridors(self):
        self.part = "A_upper_side_corridors"

        # Helper to carve one E-W vaulted octagonal slice at X across Z in [z_n, z_c, z_s]
        # Y=73..76 stay full 3-blocks wide; Y=77 is carved UP into rock with 45-deg slopes
        # at z_n and z_s meeting the flat Y=78 ceiling crown cleanly with ZERO step!
        def carve_ew_slice(x: int, z_n: int, is_rib: bool = False):
            z_c, z_s = z_n + 1, z_n + 2
            mat = "chiseled_quartz_block" if is_rib else "stone"
            # Center Y=77 carved open to ceiling Y=78
            self.put_air((x, 77, z_c))
            self.put_solid((x, 78, z_c), mat)
            # North & South shoulders at Y=77: true 45-deg vault slopes flush from wall Y=77.0 to crown Y=78.0!
            self.put_haunch_against((x, 77, z_n), "north", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((x, 77, z_s), "south", mat, top_depth=16, bot_depth=0)
            self.put_solid((x, 78, z_n), "stone")
            self.put_solid((x, 78, z_s), "stone")

        def carve_ns_slice(z: int, x_w: int, is_rib: bool = False):
            x_c, x_e = x_w + 1, x_w + 2
            mat = "chiseled_quartz_block" if is_rib else "stone"
            self.put_air((x_c, 77, z))
            self.put_solid((x_c, 78, z), mat)
            self.put_haunch_against((x_w, 77, z), "west", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((x_e, 77, z), "east", mat, top_depth=16, bot_depth=0)
            self.put_solid((x_w, 78, z), "stone")
            self.put_solid((x_e, 78, z), "stone")

        def carve_junction_coffer(x0: int, z0: int):
            """Clean 3x3 raised ceiling node at Y=77 (flat ceiling at Y=78) where two corridors meet."""
            for x in range(x0, x0 + 3):
                for z in range(z0, z0 + 3):
                    self.put_air((x, 77, z))
                    is_border = x in (x0, x0 + 2) or z in (z0, z0 + 2)
                    self.put_solid((x, 78, z), "chiseled_quartz_block" if is_border else "stone")

        # 1. South Cross-Corridor (Z=2148..2150):
        #    West arm: X=-5483..-5478 (starts RIGHT AT the Main Hall West wall X=-5478!)
        for x in range(-5483, -5477):
            carve_ew_slice(x, 2148, is_rib=(x in (-5478, -5483)))
        #    East arm: X=-5470..-5463 (starts RIGHT AT the Main Hall East wall X=-5470!)
        for x in range(-5470, -5462):
            carve_ew_slice(x, 2148, is_rib=(x in (-5470, -5463)))

        # 2. North Cross-Corridor (Z=2141..2143):
        #    Start cleanly INSIDE the 11-wide hall walls X=-5480 (West) and X=-5468 (East) so ZERO
        #    corridor wedge ever protrudes beneath the Main Hall's continuous Y=77/Y=78 barrel vault!
        for x in range(-5483, -5479):
            carve_ew_slice(x, 2141, is_rib=(x in (-5480, -5483)))
        for x in range(-5468, -5464):
            carve_ew_slice(x, 2141, is_rib=(x in (-5468, -5465)))

        # 3. West N-S Corridor to Armory (X=-5486..-5484, Z=2134..2147):
        #    Skip the two 3x3 junction nodes at Z=2141..2143 and Z=2148..2150!
        for z in range(2134, 2141):
            carve_ns_slice(z, -5486, is_rib=(z in (2134, 2137, 2140)))
        for z in range(2144, 2148):
            carve_ns_slice(z, -5486, is_rib=(z in (2144, 2147)))

        # 4. East N-S Connector to Canteen (actual doorway is X=-5462..-5460, Z=2146..2147!):
        for z in (2146, 2147):
            carve_ns_slice(z, -5462, is_rib=(z == 2146))

        # 5. Clean 3x3 Junction Coffer Nodes (ZERO messy corner wedges!):
        carve_junction_coffer(-5486, 2148)  # SW L-corner
        carve_junction_coffer(-5486, 2141)  # West T-junction
        carve_junction_coffer(-5462, 2148)  # SE L-corner to Canteen

        # 6. Clean up the outer West/East wall faces of the Main Hall at Z=2148..2150 and Z=2141..2143
        #    Ensure the doorway wall face at X=-5478/-5470 (Z=2148..2150) has clean solid concrete surround at Y=78
        for x in (-5478, -5470):
            for z in (2148, 2149, 2150):
                self.put_solid((x, 78, z), "stone")

    # ------------------------------------------------------------------
    # B. Entrance Vestibule (Z=2145..2154, 7-wide) & Main Ramp Hall (Z=2109..2144, 11-wide)
    #    True watertight curved concrete barrel vaults continuing the exterior arch indoors!
    # ------------------------------------------------------------------
    def build_main_hall_barrel_vaults(self):
        self.part = "B_main_hall_barrel_vaults"

        # 1. Entrance Vestibule Barrel Vault (Z=2145..2154, 7 blocks wide X=-5477..-5471)
        #    Watertight curve: 45 deg (Y=78) -> 32 deg (Y=79: 16->6) -> 14 deg (Y=79: 6->2) -> crown (Y=79: 2)
        for z in range(2145, 2155):
            is_rib = z in (2154, 2151, 2147, 2145)
            mat = "chiseled_quartz_block" if is_rib else "stone"

            # Ensure clean vertical concrete side walls at X=-5478 & X=-5470 up to Y=78 (except portal openings Z=2148..2150)
            if z not in (2148, 2149, 2150):
                for wx in (-5478, -5470):
                    for wy in (76, 77, 78):
                        if self.is_air_orig((wx, wy, z)):
                            self.put_solid((wx, wy, z), "stone")

            # Clear interior air at Y=77..78 inside X=-5476..-5472 (no stray stepping ceiling blocks!)
            for x in range(-5476, -5471):
                if self.orig_name((x, 78, z)) in ("minecraft:stone", "minecraft:chiseled_quartz_block"):
                    self.put_air((x, 78, z))
            # Outer vault springers at Y=78 (X=-5477 West, X=-5471 East): 45-deg continuous curve!
            self.put_haunch_against((-5477, 78, z), "west", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((-5471, 78, z), "east", mat, top_depth=16, bot_depth=0)
            # Solid backing behind springers at Y=79
            self.put_solid((-5477, 79, z), "stone")
            self.put_solid((-5471, 79, z), "stone")

            # Upper curved concrete vault at Y=79 across X=-5476..-5472 (face='down': SW, NW, NE, SE)
            self.put_frame((-5476, 79, z), mat, "down", (16, 16, 6, 6))
            self.put_frame((-5475, 79, z), mat, "down", (6, 6, 2, 2))
            self.put_frame((-5474, 79, z), mat, "down", (2, 2, 2, 2))
            self.put_frame((-5473, 79, z), mat, "down", (2, 2, 6, 6))
            self.put_frame((-5472, 79, z), mat, "down", (6, 6, 16, 16))

            # Solid protective roof slab at Y=80 across X=-5477..-5471
            for x in range(-5477, -5470):
                self.put_solid((x, 80, z), "stone")

        # Remove stray floating black_wool cube cantilevered off the vestibule crate at (-5473, 74, 2151)
        if self.orig_name((-5473, 74, 2151)) == "minecraft:black_wool" and self.is_air_orig((-5473, 73, 2151)):
            self.put_air((-5473, 74, 2151))

        # 2. Clean Arched Transition Portal Wall at Z=2144 (separating 7-wide Vestibule from 11-wide Ramp Hall)
        #    Flanking monolithic concrete piers at X=-5479..-5478 and X=-5470..-5469 (Y=73..79) cleanly frame the 7-wide arch!
        for x in (-5479, -5478, -5470, -5469):
            for y in range(73, 80):
                if self.is_air_orig((x, y, 2144)) or self.orig_name((x, y, 2144)) in (
                    "minecraft:stone",
                    "minecraft:stone_bricks",
                    "minecraft:magenta_wool",
                    "minecraft:quartz_block",
                ):
                    mat = "magenta_wool" if y == 73 else ("chiseled_quartz_block" if x in (-5478, -5470) else "stone")
                    self.put_solid((x, y, 2144), mat)
        # Remove protruding 2-block stub piers at Z=2140 (X=-5479..-5478 & -5470..-5469) that exposed flat shelves under the vault,
        # clear the leftover floating stone_bricks bars at (-5478/-5470, 77, 2141..2143) under the barrel vault,
        # and close the two tiny 1x1 hidden wall pockets behind them at (-5480, 75, 2140) and (-5468, 75, 2140)!
        for wx in (-5479, -5478, -5470, -5469):
            for wy in range(73, 78):
                if self.orig_name((wx, wy, 2140)) in ("minecraft:stone_bricks", "minecraft:stone", "minecraft:magenta_wool"):
                    self.put_air((wx, wy, 2140))
        for wx in (-5478, -5470):
            for wz in (2141, 2142, 2143):
                if self.orig_name((wx, 77, wz)) in ("minecraft:stone_bricks", "minecraft:stone"):
                    self.put_air((wx, 77, wz))
        for wx in (-5480, -5468):
            if self.is_air_orig((wx, 75, 2140)):
                self.put_solid((wx, 75, 2140), "gray_wool")
        # Match the exact 7-wide vestibule arch at Z=2144 (X=-5477..-5471)
        self.put_haunch_against((-5477, 78, 2144), "west", "chiseled_quartz_block", top_depth=16, bot_depth=0)
        self.put_haunch_against((-5471, 78, 2144), "east", "chiseled_quartz_block", top_depth=16, bot_depth=0)
        self.put_solid((-5477, 79, 2144), "stone")
        self.put_solid((-5471, 79, 2144), "stone")
        self.put_frame((-5476, 79, 2144), "chiseled_quartz_block", "down", (16, 16, 6, 6))
        self.put_frame((-5475, 79, 2144), "chiseled_quartz_block", "down", (6, 6, 2, 2))
        self.put_frame((-5474, 79, 2144), "chiseled_quartz_block", "down", (2, 2, 2, 2))
        self.put_frame((-5473, 79, 2144), "chiseled_quartz_block", "down", (2, 2, 6, 6))
        self.put_frame((-5472, 79, 2144), "chiseled_quartz_block", "down", (6, 6, 16, 16))
        for x in range(-5479, -5468):
            self.put_solid((x, 80, 2144), "stone")

        # 3. Grand 11-Block-Wide Concrete Barrel Vault over Main Ramp Hall (Z=2109..2143, X=-5479..-5469)
        #    Remove ALL legacy hanging magenta_wool boxes along the upper walls (Z=2109..2144, Y=76..78)!
        for z in range(2109, 2145):
            for x in (-5479, -5478, -5470, -5469):
                for y in (76, 77, 78):
                    if self.orig_name((x, y, z)) == "minecraft:magenta_wool":
                        self.put_air((x, y, z))

        for z in range(2109, 2144):
            is_rib = z in (2139, 2133, 2127, 2121, 2115, 2109)
            mat = "chiseled_quartz_block" if is_rib else "stone"

            # Clear old blocky transverse beams & legacy framed_sloped_stairs inside the vault envelope (Y=78..79)
            for x in range(-5477, -5470):
                for y in (78, 79):
                    old = self.orig_name((x, y, z))
                    if old in ("minecraft:stone", "minecraft:chiseled_quartz_block", "framedblocks:framed_sloped_stairs"):
                        self.put_air((x, y, z))
            for x in (-5479, -5478, -5470, -5469):
                for y in (78, 79):
                    if self.orig_name((x, y, z)) == "framedblocks:framed_sloped_stairs":
                        self.put_air((x, y, z))

            # Clean 11-wide continuous watertight barrel vault cross-section:
            # X=-5479 / -5469: Y=77 45-deg springer (77.0 -> 78.0), 100% CONTINUOUS across Z=2109..2143
            # (cleanly passes ABOVE the 4-block-tall North Cross-Corridor opening Y=73..76 with ZERO flat shelf!)
            self.put_haunch_against((-5479, 77, z), "west", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((-5469, 77, z), "east", mat, top_depth=16, bot_depth=0)
            self.put_solid((-5479, 78, z), "stone")
            self.put_solid((-5469, 78, z), "stone")
            self.put_solid((-5479, 79, z), "stone")
            self.put_solid((-5469, 79, z), "stone")

            # X=-5478 / -5470: Y=78 45-deg mid-vault (78.0 -> 79.0), solid backing at Y=79
            self.put_haunch_against((-5478, 78, z), "west", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((-5470, 78, z), "east", mat, top_depth=16, bot_depth=0)
            self.put_solid((-5478, 79, z), "stone")
            self.put_solid((-5470, 79, z), "stone")

            # X=-5477..-5471: Y=79 smooth curved concrete upper vault (79.0 -> 79.625 -> 79.94 -> crown!)
            self.put_frame((-5477, 79, z), mat, "down", (16, 16, 6, 6))
            self.put_frame((-5476, 79, z), mat, "down", (6, 6, 1, 1))
            self.put_frame((-5475, 79, z), mat, "down", (1, 1, 1, 1))
            self.put_frame((-5474, 79, z), mat, "down", (1, 1, 1, 1))
            self.put_frame((-5473, 79, z), mat, "down", (1, 1, 1, 1))
            self.put_frame((-5472, 79, z), mat, "down", (1, 1, 6, 6))
            self.put_frame((-5471, 79, z), mat, "down", (6, 6, 16, 16))

            # Solid roof cap at Y=80 across entire width
            for x in range(-5479, -5468):
                self.put_solid((x, 80, z), "stone")

    # ------------------------------------------------------------------
    # C. Smooth 18-Block Concrete Vehicle Ramp + Seamless Curbs + Sleek Balcony (Z=2114..2131)
    # ------------------------------------------------------------------
    def build_smooth_ramp(self):
        self.part = "C_smooth_vehicle_ramp"
        step_depths = [(0, 5), (5, 11), (11, 16)]

        for idx, z in enumerate(range(2114, 2132)):
            y = 67 + (idx // 3)
            dn, ds = step_depths[idx % 3]
            for x in range(-5478, -5469):
                old = self.orig_name((x, y, z))
                if old not in (AIR | RAMP_FLOOR_MATS | {"minecraft:black_wool"}):
                    continue
                if self.orig_name((x, y - 1, z)) in (AIR | {"minecraft:stone_brick_slab"}):
                    self.put_solid((x, y - 1, z), "stone")
                if self.orig_name((x, y + 1, z)) == "minecraft:stone_brick_slab":
                    self.put_air((x, y + 1, z))
                if x in (-5478, -5470):
                    mat = "chiseled_stone_bricks"
                elif x in (-5476, -5472):
                    mat = "clay"
                else:
                    mat = "smooth_stone"
                self.put_frame((x, y, z), mat, "up", (dn, ds, ds, dn))

            # Seamless continuous sloped concrete wheel-guard curbs on BOTH sides of the ramp
            # Use unified monolithic concrete (`stone_bricks`) for both curb base & sloped top so there are ZERO alternating color triangles!
            for cx in (-5479, -5469):
                if cx == -5479 and z >= 2126:
                    continue
                y_curb = y + 1
                if self.orig_name((cx, y, z)) in (AIR | RAMP_FLOOR_MATS | {"minecraft:black_wool"}):
                    self.put_solid((cx, y, z), "stone_bricks")
                cur_up = self.orig_name((cx, y_curb, z))
                if cur_up in (AIR | {"minecraft:stone", "minecraft:stone_brick_slab", "framedblocks:framed_slope", "minecraft:black_wool"}):
                    self.put_frame((cx, y_curb, z), "stone_bricks", "up", (dn, ds, ds, dn))
                if self.orig_name((cx, y_curb + 1, z)) == "minecraft:stone":
                    self.put_air((cx, y_curb + 1, z))

        # Sleek cantilevered reinforced-concrete viewing balcony & thin 4/16 rail on West side (Z=2119..2131)
        for z in range(2119, 2132):
            if self.orig_name((-5479, 72, z)) == "minecraft:black_wool":
                self.put_frame((-5479, 72, z), "stone_bricks", "down", (10, 10, 10, 10))
            if self.orig_name((-5478, 72, z)) == "minecraft:black_wool":
                self.put_frame((-5478, 72, z), "stone_bricks", "down", (10, 10, 6, 6))
            if self.orig_name((-5477, 73, z)) == "minecraft:black_wool":
                self.put_frame((-5477, 73, z), "gray_wool", "east", (4, 4, 4, 4))
            for ex in (-5479, -5478):
                if self.orig_name((ex, 73, z)) == "minecraft:black_wool":
                    self.put_frame((ex, 73, z), "gray_wool", "south", (4, 4, 4, 4))

    # ------------------------------------------------------------------
    # D. Lower Main Corridor Monolithic Barrel Vault & Arched Portal (Z=2069..2108)
    # ------------------------------------------------------------------
    def build_lower_corridor_barrel_vault(self):
        self.part = "D_lower_corridor_barrel_vault"
        west_open = set(range(2087, 2092))   # Barracks doorway
        east_open = set(range(2098, 2106))   # Garage doorway

        # 1. Clean out ALL old floating horizontal half-slab beams & stair corbels along the Lower Corridor at Y=72
        #    (keeping the West metal ventilation duct at X=-5479, Y=72 and East cable chain at X=-5469, Y=72 intact!)
        for z in range(2069, 2109):
            for x in range(-5478, -5469):
                if self.orig_name((x, 72, z)) == "minecraft:polished_andesite_slab":
                    self.put_air((x, 72, z))
            for x in (-5479, -5469):
                if self.orig_name((x, 72, z)) == "minecraft:stone_brick_stairs":
                    self.put_air((x, 72, z))

        # 2. Monolithic Curved Concrete Barrel Vault along Z=2069..2107 (carved UP into Y=74 rock!)
        #    Cleanly clears the Y=72 duct (West) & Y=72 cable chain (East), AND includes a sleek
        #    central concrete lighting beam at X=-5474, Y=74 carrying all 4 existing deng_1 lamps!
        for z in range(2069, 2108):
            is_rib = z in (2069, 2076, 2084, 2092, 2100, 2107)
            mat = "chiseled_quartz_block" if is_rib else "stone"

            # Clear old flat Y=73 stone cross-beams & legacy framed_sloped_stairs inside the open vault
            for x in range(-5478, -5469):
                old = self.orig_name((x, 73, z))
                if old in ("minecraft:stone", "framedblocks:framed_sloped_stairs"):
                    self.put_air((x, 73, z))
            for x in (-5479, -5469):
                if self.orig_name((x, 73, z)) == "framedblocks:framed_sloped_stairs":
                    self.put_air((x, 73, z))

            # Vault cross-section (100% watertight shared vertices!):
            # X=-5479 / -5469: Y=73 45-deg springer (73.0 -> 74.0, cleanly ABOVE Y=72 duct & chains!)
            self.put_haunch_against((-5479, 73, z), "west", mat, top_depth=16, bot_depth=0)
            self.put_haunch_against((-5469, 73, z), "east", mat, top_depth=16, bot_depth=0)
            self.put_solid((-5479, 74, z), "stone")
            self.put_solid((-5469, 74, z), "stone")

            # X=-5478 / -5470: Y=74 smooth 32-deg upper vault shoulder (74.0 -> 74.625)
            self.put_frame((-5478, 74, z), mat, "down", (16, 16, 6, 6))
            self.put_frame((-5470, 74, z), mat, "down", (6, 6, 16, 16))

            # X=-5477 / -5471: Y=74 smooth 18-deg arch curve (74.625 -> 74.94)
            self.put_frame((-5477, 74, z), mat, "down", (6, 6, 1, 1))
            self.put_frame((-5471, 74, z), mat, "down", (1, 1, 6, 6))

            # X=-5476 / -5475 / -5473 / -5472: Y=74 high curved concrete coffer (74.94)
            for x in (-5476, -5475, -5473, -5472):
                self.put_frame((x, 74, z), mat, "down", (1, 1, 1, 1))

            # X=-5474 (center): continuous concrete lighting utility beam at Y=74 (bottom flush at Y=74.0!)
            # so all 4 existing deng_1 ceiling lamps at (-5474, 73, 2075/2085/2095/2105) stay 100% mounted!
            self.put_solid((-5474, 74, z), "chiseled_quartz_block" if is_rib else "gray_wool")

            # Solid roof slab at Y=75 across entire corridor width
            for x in range(-5479, -5468):
                self.put_solid((x, 75, z), "stone")

            # Replace bulky full-cube stone wall piers at Z=2076, 2084, 2092, 2100 with sleek tapered pilasters
            # that feather smoothly to 0/16 at Y=72.0 (ZERO flat top shelf under the Y=73 barrel vault!),
            # AND run the Y=72 West air duct & East cable chain continuously through the old pier/stair gaps!
            if z in range(2070, 2108):
                # West Y=72 metal air duct continuity (replace old stone pier & stair-gap air)
                old_w72 = self.orig_name((-5479, 72, z))
                if old_w72 in ("minecraft:stone", "minecraft:stone_brick_stairs"):
                    self.put_solid((-5479, 72, z), "cyan_terracotta")
                # East Y=72 horizontal bunker power cable run (replaces ALL medieval iron chains + old pier/stair gaps!)
                old_e72 = self.orig_name((-5469, 72, z))
                if old_e72 in ("minecraft:chain", "minecraft:stone", "minecraft:stone_brick_stairs"):
                    self.put_cable((-5469, 72, z), axis="z", mount="wall_east")

            if z in (2076, 2084, 2092, 2100):
                for wx, side, open_set in ((-5479, "west", west_open), (-5469, "east", east_open)):
                    if z in open_set:
                        continue
                    for py, pmat, dt, db in (
                        (71, "gray_wool", 0, 5),
                        (70, "gray_wool", 5, 6),
                        (69, "gray_wool", 6, 7),
                        (68, "gray_wool", 7, 8),
                        (67, "magenta_wool", 8, 10),
                    ):
                        old_p = self.orig_name((wx, py, z))
                        if old_p in ("minecraft:air", "minecraft:stone") and (
                            old_p == "minecraft:stone" or not self.has_nearby_prop((wx, py, z), radius=1)
                        ):
                            self.put_haunch_against((wx, py, z), side, pmat, top_depth=dt, bot_depth=db)

        # 3. True Arched Concrete Transition Portal at Z=2108 (separating tall Ramp Hall Y=80 from Lower Corridor Y=75)
        #    Uniform monolithic `stone` tympanum above a clean, unbroken semicircular `chiseled_quartz_block` portal arch!
        for x in range(-5479, -5468):
            for y in range(74, 80):
                if self.orig_name((x, y, 2108)) in (AIR | {"framedblocks:framed_slope", "framedblocks:framed_sloped_stairs", "minecraft:nether_bricks", "minecraft:stone", "minecraft:chiseled_quartz_block", "minecraft:smooth_stone", "minecraft:stone_bricks"}):
                    self.put_solid((x, y, 2108), "stone")
        # Carve the exact Lower Corridor barrel-vault profile right through Z=2108 with an unbroken smooth arch crown!
        for x in range(-5478, -5469):
            if self.orig_name((x, 73, 2108)) in ("minecraft:stone", "minecraft:nether_bricks", "framedblocks:framed_sloped_stairs"):
                self.put_air((x, 73, 2108))
        self.put_haunch_against((-5479, 73, 2108), "west", "chiseled_quartz_block", top_depth=16, bot_depth=0)
        self.put_haunch_against((-5469, 73, 2108), "east", "chiseled_quartz_block", top_depth=16, bot_depth=0)
        self.put_frame((-5478, 74, 2108), "chiseled_quartz_block", "down", (16, 16, 6, 6))
        self.put_frame((-5477, 74, 2108), "chiseled_quartz_block", "down", (6, 6, 1, 1))
        for x in (-5476, -5475, -5474, -5473, -5472):
            self.put_frame((x, 74, 2108), "chiseled_quartz_block", "down", (1, 1, 1, 1))
        self.put_frame((-5471, 74, 2108), "chiseled_quartz_block", "down", (1, 1, 6, 6))
        self.put_frame((-5470, 74, 2108), "chiseled_quartz_block", "down", (6, 6, 16, 16))

        # 4. Battered Floor Wheel-Guard Curbs on bare Lower Corridor walls (Y=67, strict 1-block prop clearance!)
        for z in range(2070, 2107):
            if z not in west_open and (-5479, 67, z) not in self.edits and self.is_air_orig((-5479, 67, z)) and not self.has_nearby_prop((-5479, 67, z), radius=1):
                if self.is_solid_wall_orig((-5480, 67, z)) and self.is_air_orig((-5479, 68, z)):
                    self.put_frame((-5479, 67, z), "magenta_wool", "up", (6, 6, 0, 0))
            if z not in east_open and (-5469, 67, z) not in self.edits and self.is_air_orig((-5469, 67, z)) and not self.has_nearby_prop((-5469, 67, z), radius=1):
                if self.is_solid_wall_orig((-5468, 67, z)) and self.is_air_orig((-5469, 68, z)):
                    self.put_frame((-5469, 67, z), "magenta_wool", "up", (0, 0, 6, 6))

        # Replace stray chain segment at (-5469, 72, 2109) near Main Hall transition with bunker cable
        if self.orig_name((-5469, 72, 2109)) == "minecraft:chain":
            self.put_cable((-5469, 72, 2109), axis="z", mount="wall_east")

        # 5. Splayed Blast-Door Jambs Framing the Steel Bulkhead at Z=2069 (preserving backpack & lights at Y=71!)
        for y in range(67, 72):
            mat = "magenta_wool" if y == 67 else "gray_wool"
            if (-5479, y, 2069) not in self.edits and self.is_air_orig((-5479, y, 2069)):
                self.put_frame((-5479, y, 2069), mat, "east", (8, 8, 14, 14))
            if (-5469, y, 2069) not in self.edits and self.is_air_orig((-5469, y, 2069)):
                self.put_frame((-5469, y, 2069), mat, "west", (14, 14, 8, 8))

    def verify_walkways(self):
        checks = [
            *[(-5474, y, z) for z in range(2133, 2155) for y in (73, 74, 75, 76)],
            *[(-5474, y, z) for z in range(2069, 2113) for y in (67, 68, 69, 70)],
            *[(x, y, 2149) for x in range(-5486, -5460) for y in (73, 74, 75, 76)],
            *[(x, y, 2142) for x in range(-5486, -5464) for y in (73, 74, 75, 76)],
            *[(-5485, y, z) for z in range(2134, 2150) for y in (73, 74, 75, 76)],
            *[(-5462, y, z) for z in (2146, 2147, 2148, 2149) for y in (73, 74, 75, 76)],
        ]
        for pos in checks:
            if pos in self.edits and self.cur_name(pos) not in AIR:
                raise AssertionError(f"Walkway blocked at {pos}: {self.cur_name(pos)}")

    def build(self):
        self.build_upper_side_corridors()
        self.build_main_hall_barrel_vaults()
        self.build_smooth_ramp()
        self.build_lower_corridor_barrel_vault()
        self.verify_walkways()

        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply: bool = False):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = GranitSpinePlan(view).build()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="granit-spine-stage-", dir=BACKUPS) as tmp:
                paths, chunks = stage_plan(plan, Path(tmp), compact_palette=True)
                now_ts = int(time.time())
                for path in sorted(paths):
                    staged_file = Path(tmp) / Path(path).name
                    raw = bytearray(staged_file.read_bytes())
                    for cx, cz in chunks:
                        idx = (cx & 31) + (cz & 31) * 32
                        if struct.unpack_from(">I", raw, idx * 4)[0] != 0:
                            struct.pack_into(">I", raw, 4096 + idx * 4, now_ts)
                    staged_file.write_bytes(raw)
                staged = {p: digest(Path(tmp) / Path(p).name) for p in paths}
                summary = {
                    "world": str(WORLD),
                    "location": "Комплекс «Гранит» — Шаг 1: Хребет (Зал, Рампа, Боковые и Нижний коридоры)",
                    "block_cells": len(plan.edits),
                    "framed_entities": len(plan.bes),
                    "chunks": len(chunks),
                    "parts": dict(plan.parts),
                    "applied": False,
                    "game_tested": False,
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                    return summary

                stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                backup = BACKUPS / f"projecty-granit-spine-{stamp}"
                backup.mkdir(parents=True, exist_ok=False)
                originals = {}
                for path in sorted(paths):
                    source = Path(path)
                    originals[path] = digest(source)
                    assert originals[path] == hashlib.sha256(view.regions[source]).hexdigest()
                    target = backup / "region" / source.name
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == originals[path]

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
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal).encode("utf-8"))
                )
                summary.update(backup=str(backup), original_sha256=originals)
                report = backup / "report.json"
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")

                try:
                    for path in sorted(paths):
                        assert digest(Path(path)) == originals[path], "World changed during staging"
                    for path in sorted(paths):
                        os.replace(Path(tmp) / Path(path).name, path)
                    assert all(digest(Path(p)) == sha for p, sha in staged.items())
                    verify_view = WorldView(WORLD)
                    for pos, expected_block in plan.edits.items():
                        assert verify_view.block(pos) == expected_block, f"Block mismatch at {pos}"
                        assert verify_view.entities.get(pos) == plan.bes.get(pos), f"BE mismatch at {pos}"
                    summary.update(applied=True, final_sha256=staged, readback_verified=True)
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / "region" / Path(path).name, path)
                        assert digest(Path(path)) == originals[path]
                    raise

                print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Apply Stage 1 spine rebuild to saves/projecty-world")
    run(parser.parse_args().apply)
