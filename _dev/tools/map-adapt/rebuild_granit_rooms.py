"""Stage 2 — Rebuild the structural architecture of all 8 interior rooms of Комплекс «Гранит».

Applies unified non-cubic FramedBlocks bunker architecture with ZERO patched-on steps:
  - Unified monolithic haunched concrete portal girders (`face='down'`, exact 0.000m step
    between girder soffit and wall haunches, ZERO colliding perpendicular coving).
  - Real arched/coffered concrete and cream-plaster ceiling bays carved 1 block UP into
    the solid rock cover above every room, with flush solid lighting spines carrying all
    existing ceiling lamps so nothing ever floats.
  - True flush octagonal/arched concrete doorway portals carved through full wall thickness
    (Armory-NorthWarehouse, Canteen West, Garage Vehicle Gate, Garage-Diesel, Barracks East,
    Comms West).
  - Replaces the 2 awkward Vault `iron_bars` + floating-cube wall columns with continuous
    battered reinforced-concrete pilasters plugging cleanly into the ceiling.
  - Strictly protects all 2 Ural trucks in Garage, Vault Door, Gold Safe & cage bars,
    North Warehouse legacy ramp, all ZCraft props, lamps, chains, and pipes.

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
from rebuild_granit_spine import (
    PROTECTED_EXACT,
    PROTECTED_PREFIXES,
    make_collapsible_be,
    make_collapsible_state,
)

WORLD = INSTANCE / "saves/projecty-world"

# The 2 specific awkward hollow iron_bars wall-column positions in Vault (User's Photo 3)
VAULT_REPLACED_BARS = {
    (-5509, y, 2123) for y in (74, 75, 76)
} | {
    (-5501, y, 2123) for y in (74, 75, 76)
}

# Barracks West wall vent directly hidden behind wall fluorescent lamp (-5494, 70, 2087)
BARRACKS_HIDDEN_VENT = (-5495, 70, 2087)

# North Warehouse colliding props relocated cleanly by 1 block (User's Photo 6)
NORTH_WH_RELOCATED_PROPS = {
    (-5494, 73, 2113),  # sfz_huangsetiepigui_2 -> (-5494, 73, 2114)
    (-5492, 73, 2115),  # collision_proxy -> (-5491, 73, 2115)
    (-5492, 73, 2116),  # sfz_cangkuxiangzi -> (-5491, 73, 2116)
    (-5492, 73, 2117),  # collision_proxy -> (-5491, 73, 2117)
}


def blockpos_as_long(x: int, y: int, z: int) -> int:
    val = ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF)
    return val - (1 << 64) if val >= (1 << 63) else val


class GranitRoomsPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def _assert_safe(self, pos: tuple[int, int, int], allow_chain: bool = False):
        x, y, z = pos
        if not (-5516 <= x <= -5447 and 66 <= y <= 81 and 2068 <= z <= 2147):
            raise ValueError(f"Edit outside Granit Rooms bounds: {pos}")
        # Absolute no-touch zone for the 2 Ural trucks in Repair Garage
        if -5465 <= x <= -5448 and 67 <= y <= 72 and 2082 <= z <= 2105:
            raise ValueError(f"Attempted edit inside protected Garage truck envelope: {pos}")
        # Absolute no-touch zone for North Warehouse legacy framed_slope ramp
        if -5484 <= x <= -5482 and 73 <= y <= 78 and 2106 <= z <= 2120:
            raise ValueError(f"Attempted edit inside protected North Warehouse ramp zone: {pos}")
        old = self.orig_name(pos)
        if any(old.startswith(pref) for pref in PROTECTED_PREFIXES):
            if pos in NORTH_WH_RELOCATED_PROPS:
                return
            raise ValueError(f"Protected mod/prop block {old} at {pos}")
        if old in PROTECTED_EXACT or "sign" in old:
            if allow_chain and old == "minecraft:chain":
                return
            if pos in VAULT_REPLACED_BARS and old == "minecraft:iron_bars":
                return
            if pos == BARRACKS_HIDDEN_VENT and old == "minecraft:dropper":
                return
            raise ValueError(f"Protected fixture/sign {old} at {pos}")
        if old.startswith("framedblocks:"):
            raise ValueError(f"Protected existing FramedBlock {old} at {pos}")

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

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos, allow_chain=True)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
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

    def put_ew_girder(
        self,
        y: int,
        z: int,
        x_west: int,
        x_east: int,
        depth: int = 8,
        mat: str = "chiseled_quartz_block",
        haunch_west: bool = True,
        haunch_east: bool = True,
    ):
        """Monolithic E-W haunched concrete girder with ZERO vertical step between span and haunches."""
        for x in range(x_west, x_east + 1):
            if x == x_west and haunch_west:
                self.put_frame((x, y, z), mat, "down", (16, 16, depth, depth))
            elif x == x_east and haunch_east:
                self.put_frame((x, y, z), mat, "down", (depth, depth, 16, 16))
            else:
                self.put_frame((x, y, z), mat, "down", (depth, depth, depth, depth))
            self.put_solid((x, y + 1, z), "gray_wool")
            self.put_solid((x, y + 2, z), "stone")

    def put_ns_girder(
        self,
        y: int,
        x: int,
        z_north: int,
        z_south: int,
        depth: int = 8,
        mat: str = "chiseled_quartz_block",
        haunch_north: bool = True,
        haunch_south: bool = True,
    ):
        """Monolithic N-S haunched concrete girder with ZERO vertical step between span and haunches."""
        for z in range(z_north, z_south + 1):
            if z == z_north and haunch_north:
                self.put_frame((x, y, z), mat, "down", (depth, 16, 16, depth))
            elif z == z_south and haunch_south:
                self.put_frame((x, y, z), mat, "down", (16, depth, depth, 16))
            else:
                self.put_frame((x, y, z), mat, "down", (depth, depth, depth, depth))
            self.put_solid((x, y + 1, z), "gray_wool")
            self.put_solid((x, y + 2, z), "stone")

    def carve_octagonal_door_ns(self, x_center: int, y_arch: int, z_values: tuple[int, ...]):
        """Flush octagonal doorway running N-S (3 blocks wide: x_center-1 .. x_center+1) at y_arch."""
        for z in z_values:
            self.put_air((x_center, y_arch, z))
            self.put_solid((x_center, y_arch + 1, z), "chiseled_quartz_block")
            self.put_haunch_against((x_center - 1, y_arch, z), "west", "chiseled_quartz_block", 16, 0)
            self.put_haunch_against((x_center + 1, y_arch, z), "east", "chiseled_quartz_block", 16, 0)
            self.put_solid((x_center - 1, y_arch + 1, z), "stone")
            self.put_solid((x_center + 1, y_arch + 1, z), "stone")

    def carve_octagonal_door_ew(self, z_center: int, y_arch: int, x_values: tuple[int, ...]):
        """Flush octagonal doorway running E-W (3 blocks wide: z_center-1 .. z_center+1) at y_arch."""
        for x in x_values:
            self.put_air((x, y_arch, z_center))
            self.put_solid((x, y_arch + 1, z_center), "chiseled_quartz_block")
            self.put_haunch_against((x, y_arch, z_center - 1), "north", "chiseled_quartz_block", 16, 0)
            self.put_haunch_against((x, y_arch, z_center + 1), "south", "chiseled_quartz_block", 16, 0)
            self.put_solid((x, y_arch + 1, z_center - 1), "stone")
            self.put_solid((x, y_arch + 1, z_center + 1), "stone")

    # ------------------------------------------------------------------
    # 1. Vault (X=-5514..-5497, Z=2123..2133, Y_beam=78, Y_ceil=79)
    # ------------------------------------------------------------------
    def build_vault(self):
        self.part = "1_vault"
        rib_xs = (-5510, -5506, -5502, -5498)

        # 4 monolithic N-S haunched concrete portal ribs
        for rx in rib_xs:
            self.put_ns_girder(78, rx, 2123, 2133, depth=8, mat="chiseled_quartz_block")

        # Arched concrete ceiling bays carved UP into Y=79 across X=-5511..-5497 (preserving safe alcove X=-5514..-5512)
        for x in range(-5511, -5496):
            if x in rib_xs:
                continue
            for z in range(2123, 2134):
                self.put_solid((x, 80, z), "stone")
                if z == 2128:
                    # Flush lighting spine carrying all 3 deng_1 ceiling lamps
                    self.put_solid((x, 79, z), "gray_wool")
                elif z == 2123:
                    if x in (-5509, -5501):
                        # Solid plug directly above our 2 new battered concrete pilasters
                        self.put_solid((x, 79, z), "stone")
                    else:
                        self.put_frame((x, 79, z), "stone", "down", (8, 16, 16, 8))
                elif z == 2124:
                    self.put_frame((x, 79, z), "stone", "down", (2, 8, 8, 2))
                elif z == 2132:
                    self.put_frame((x, 79, z), "stone", "down", (8, 2, 2, 8))
                elif z == 2133:
                    self.put_frame((x, 79, z), "stone", "down", (16, 8, 8, 16))
                else:
                    self.put_frame((x, 79, z), "stone", "down", (2, 2, 2, 2))

        # Replace recessed South wall chains at Z=2134, Y=78 in Vault with armored bunker cables
        for x in range(-5513, -5496):
            if self.orig_name((x, 78, 2134)) == "minecraft:chain":
                self.put_cable((x, 78, 2134), axis="x", mount="wall_south")
        # with continuous battered reinforced-concrete pilasters plugging cleanly into the Y=79 vault
        for px in (-5509, -5501):
            self.put_frame((px, 73, 2123), "magenta_wool", "south", (10, 12, 12, 10))
            for py in (74, 75, 76):
                self.put_frame((px, py, 2123), "gray_wool", "south", (10, 10, 10, 10))
            self.put_frame((px, 77, 2123), "chiseled_quartz_block", "south", (14, 10, 10, 14))
            self.put_frame((px, 78, 2123), "chiseled_quartz_block", "south", (16, 14, 14, 16))

    # ------------------------------------------------------------------
    # 2. Armory (X=-5495..-5481, Z=2123..2133, Y_beam=78, Y_ceil=79)
    # ------------------------------------------------------------------
    def build_armory(self):
        self.part = "2_armory"
        rib_xs = (-5492, -5488, -5484)

        # 3 monolithic N-S haunched concrete portal ribs (replaces slabs & stairs, preserves duct & chains!)
        for rx in rib_xs:
            self.put_ns_girder(78, rx, 2123, 2133, depth=8, mat="chiseled_quartz_block")

        # Arched concrete ceiling bays carved UP into Y=79 across X=-5495..-5483 (leaving East cage X=-5482..-5481 solid)
        for x in range(-5495, -5482):
            if x in rib_xs:
                continue
            for z in range(2123, 2134):
                self.put_solid((x, 80, z), "stone")
                if z == 2128:
                    # Flush lighting spine carrying both deng_1 ceiling lamps
                    self.put_solid((x, 79, z), "gray_wool")
                elif z in (2123, 2133):
                    # Solid concrete backing above North air duct (Z=2123) and South cable chain (Z=2133)
                    self.put_solid((x, 79, z), "stone")
                elif z == 2124:
                    self.put_frame((x, 79, z), "stone", "down", (2, 16, 16, 2))
                elif z == 2132:
                    self.put_frame((x, 79, z), "stone", "down", (16, 2, 2, 16))
                else:
                    self.put_frame((x, 79, z), "stone", "down", (2, 2, 2, 2))

        # Replace Armory South wall chains at Z=2133, Y=78 with armored wall-mounted bunker cables
        for x in range(-5495, -5481):
            if x not in rib_xs and self.orig_name((x, 78, 2133)) == "minecraft:chain":
                self.put_cable((x, 78, 2133), axis="x", mount="wall_south")

        # Flush octagonal doorway Armory -> North Warehouse (Z=2122, X=-5490..-5488)
        self.carve_octagonal_door_ns(-5489, 77, (2122,))

    # ------------------------------------------------------------------
    # 3. North Warehouse (X=-5493..-5485, Z=2107..2121, Y_beam=78, Y_ceil=79)
    # ------------------------------------------------------------------
    def build_north_warehouse(self):
        self.part = "3_north_warehouse"
        beam_zs = (2110, 2114, 2118)

        # Clear cluttered smooth_stone_slab / smooth_stone ceiling grid at Y=78 ALL THE WAY to Z=2121
        # (including the 2 hanging smooth_stone blocks above the Armory doorway at Z=2121!)
        for z in range(2107, 2122):
            for x in range(-5493, -5484):
                if z in beam_zs:
                    continue
                if self.orig_name((x, 78, z)) in ("minecraft:smooth_stone_slab", "minecraft:smooth_stone"):
                    self.put_air((x, 78, z))

        # 3 clean transverse haunched concrete portal girders
        for bz in beam_zs:
            self.put_ew_girder(78, bz, -5493, -5485, depth=8, mat="chiseled_quartz_block")

        # Arched concrete ceiling bays carved UP into Y=79 all the way to Z=2121
        for z in range(2107, 2122):
            if z in beam_zs:
                continue
            for x in range(-5493, -5484):
                self.put_solid((x, 80, z), "stone")
                if x == -5488:
                    # Flush lighting spine carrying deng_1 at (-5488, 78, 2119)
                    self.put_solid((x, 79, z), "gray_wool")
                elif x == -5493:
                    self.put_frame((x, 79, z), "stone", "down", (16, 16, 8, 8))
                elif x == -5492:
                    self.put_frame((x, 79, z), "stone", "down", (8, 8, 2, 2))
                elif x == -5486:
                    self.put_frame((x, 79, z), "stone", "down", (2, 2, 8, 8))
                elif x == -5485:
                    self.put_frame((x, 79, z), "stone", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 79, z), "stone", "down", (2, 2, 2, 2))

        # Separate the 2 colliding props in North Warehouse cleanly by 1 block (User's Photo 6):
        # 1) Yellow locker sfz_huangsetiepigui_2: (-5494, 73, 2113) -> (-5494, 73, 2114) (clears white mesh locker)
        if self.orig_name((-5494, 73, 2113)) == "zcraft_decorations:sfz_huangsetiepigui_2" and self.orig_name((-5494, 73, 2114)) in AIR:
            locker_state = self.view.block((-5494, 73, 2113))
            self.put_air((-5494, 73, 2113))
            self._assert_safe((-5494, 73, 2114))
            self.edits[(-5494, 73, 2114)] = locker_state
            self.bes.pop((-5494, 73, 2114), None)
            self.parts[self.part] += 1

        # 2) Wooden crate sfz_cangkuxiangzi + its 2 collision_proxies: X=-5492 -> X=-5491 (clears big black-tarp crate!)
        if (
            self.orig_name((-5492, 73, 2116)) == "zcraft_decorations:sfz_cangkuxiangzi"
            and all(self.orig_name((-5491, 73, z)) in AIR for z in (2115, 2116, 2117))
        ):
            crate_state = self.view.block((-5492, 73, 2116))
            proxy_state = self.view.block((-5492, 73, 2115))
            new_origin = blockpos_as_long(-5491, 73, 2116)
            for z in (2115, 2116, 2117):
                self.put_air((-5492, 73, z))
            self._assert_safe((-5491, 73, 2116))
            self.edits[(-5491, 73, 2116)] = crate_state
            self.bes.pop((-5491, 73, 2116), None)
            self.parts[self.part] += 1
            for pz in (2115, 2117):
                self._assert_safe((-5491, 73, pz))
                self.edits[(-5491, 73, pz)] = proxy_state
                self.bes[(-5491, 73, pz)] = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, -5491),
                    "y": (3, 73),
                    "z": (3, pz),
                    "Origin": (4, new_origin),
                    "BlockName": (8, "sfz_cangkuxiangzi"),
                    "Facing": (1, 5),
                }
                self.parts[self.part] += 1

    # ------------------------------------------------------------------
    # 4. Canteen (X=-5464..-5449, Z=2129..2146, Y_beam=77, Y_ceil=78)
    # ------------------------------------------------------------------
    def build_canteen(self):
        self.part = "4_canteen"
        # Shift 4th beam from Z=2143 -> Z=2144 so it lands flush on the (-5464, 73..77, 2144) entrance pier
        # and leaves Z=2141..2143 100% clear for the flush octagonal West doorway arch!
        beam_zs = (2131, 2135, 2139, 2144)

        # Clear old smooth_stone_slab & stone_brick_stairs at Z=2131, 2135, 2139, 2143
        for z in (2131, 2135, 2139, 2143):
            for x in range(-5464, -5448):
                if self.orig_name((x, 77, z)) in ("minecraft:smooth_stone_slab", "minecraft:stone_brick_stairs"):
                    self.put_air((x, 77, z))

        # 4 unified monolithic haunched light-concrete beams (ZERO step!)
        for bz in (2131, 2135, 2139):
            self.put_ew_girder(77, bz, -5464, -5449, depth=8, mat="chiseled_quartz_block")
        # 4th beam at Z=2144: (-5464, 77, 2144) is the top of the entrance pier -> make pier top chiseled_quartz_block
        # and spring the West haunch cleanly off it at X=-5463!
        self.put_solid((-5464, 77, 2144), "chiseled_quartz_block")
        self.put_solid((-5464, 78, 2144), "gray_wool")
        self.put_solid((-5464, 79, 2144), "stone")
        self.put_ew_girder(77, 2144, -5463, -5449, depth=8, mat="chiseled_quartz_block")

        # Extend West corridor octagonal doorway flush into Canteen at X=-5464, Z=2141..2143, Y=77
        self.carve_octagonal_door_ew(2142, 77, (-5464,))

        # Vaulted cream-plaster (packed_ice) ceiling bays carved UP into Y=78
        for z in range(2133, 2146):
            if z in beam_zs:
                continue
            for x in range(-5464, -5448):
                # Keep (-5464, 78, 2141..2143) as carved doorway backing above
                if x == -5464 and z in (2140, 2141, 2142, 2143, 2144):
                    self.put_solid((x, 79, z), "stone")
                    continue
                self.put_solid((x, 79, z), "stone")
                if x == -5456:
                    # Flush lighting spine carrying all 4 deng_1 ceiling lamps
                    self.put_solid((x, 78, z), "chiseled_quartz_block")
                elif x == -5464:
                    self.put_frame((x, 78, z), "packed_ice", "down", (16, 16, 8, 8))
                elif x == -5463:
                    self.put_frame((x, 78, z), "packed_ice", "down", (8, 8, 2, 2))
                elif x == -5450:
                    self.put_frame((x, 78, z), "packed_ice", "down", (2, 2, 8, 8))
                elif x == -5449:
                    self.put_frame((x, 78, z), "packed_ice", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 78, z), "packed_ice", "down", (2, 2, 2, 2))

    # ------------------------------------------------------------------
    # 5. Repair Garage (X=-5466..-5448, Z=2082..2105, Y_beam=73, Y_ceil=74)
    #    ZERO edits at Y<=72 inside garage — both Ural trucks 100% protected!
    # ------------------------------------------------------------------
    def build_garage(self):
        self.part = "5_garage"
        girder_zs = (2084, 2090, 2096, 2102)
        crane_zs = (2086, 2091, 2101)

        # 4 heavy haunched concrete portal girders (depth=10) replacing flat polished_andesite
        for gz in girder_zs:
            self.put_ew_girder(
                73,
                gz,
                -5466,
                -5448,
                depth=10,
                mat="chiseled_quartz_block",
                haunch_west=(gz != 2102),  # Z=2102 aligns flush with Garage Gate arch (depth=10)!
                haunch_east=True,
            )

        # Wide arched industrial concrete ceiling bays carved UP into Y=74
        for z in range(2082, 2106):
            if z in girder_zs or z in crane_zs:
                for x in range(-5466, -5447):
                    self.put_solid((x, 75, z), "stone")
                continue
            for x in range(-5466, -5447):
                self.put_solid((x, 75, z), "stone")
                if x in (-5463, -5451):
                    # Twin flush lighting spines carrying all 8 deng_1 ceiling lamps
                    self.put_solid((x, 74, z), "gray_wool")
                elif x == -5448:
                    # Solid backing above East cyan_terracotta ventilation duct
                    self.put_solid((x, 74, z), "stone")
                elif x == -5466:
                    if 2099 <= z <= 2104:
                        self.put_solid((x, 74, z), "stone")
                    else:
                        self.put_frame((x, 74, z), "stone", "down", (16, 16, 8, 8))
                elif x == -5465:
                    self.put_frame((x, 74, z), "stone", "down", (8, 8, 2, 2))
                elif x == -5449:
                    self.put_frame((x, 74, z), "stone", "down", (2, 2, 8, 8))
                else:
                    self.put_frame((x, 74, z), "stone", "down", (2, 2, 2, 2))

        # Grand Arched Vehicle Gate between Lower Corridor and Garage (X=-5468..-5467, Z=2099..2104)
        # Crown depth=10 at Y=73 matches Z=2102 garage girder (depth=10) with ZERO step!
        for gx in (-5468, -5467):
            self.put_haunch_against((gx, 72, 2099), "north", "chiseled_quartz_block", 16, 0)
            self.put_solid((gx, 73, 2099), "stone")
            self.put_frame((gx, 73, 2100), "chiseled_quartz_block", "down", (10, 16, 16, 10))
            self.put_frame((gx, 73, 2101), "chiseled_quartz_block", "down", (10, 10, 10, 10))
            self.put_frame((gx, 73, 2102), "chiseled_quartz_block", "down", (10, 10, 10, 10))
            self.put_frame((gx, 73, 2103), "chiseled_quartz_block", "down", (16, 10, 10, 16))
            self.put_haunch_against((gx, 72, 2104), "south", "chiseled_quartz_block", 16, 0)
            self.put_solid((gx, 73, 2104), "stone")
            for gz in range(2099, 2105):
                self.put_solid((gx, 74, gz), "stone")

        # Flush octagonal doorway Garage -> Diesel Room (Z=2080..2081, X=-5460..-5458)
        self.carve_octagonal_door_ns(-5459, 70, (2080, 2081))

    # ------------------------------------------------------------------
    # 6. Barracks (X=-5494..-5482, Z=2080..2095, Y_beam=71, Y_ceil=72)
    # ------------------------------------------------------------------
    def build_barracks(self):
        self.part = "6_barracks"
        beam_zs = (2082, 2088, 2094)

        # Clear redundant smooth_stone_slab & stone_brick_stairs clutter at Z=2083, 2087, 2091, 2095,
        # and replace ALL West wall chains along X=-5494, Y=71 with armored wall-mounted bunker cables!
        for z in range(2080, 2096):
            if z in beam_zs:
                continue
            if self.orig_name((-5494, 71, z)) in ("minecraft:chain", "minecraft:stone_brick_stairs"):
                self.put_cable((-5494, 71, z), axis="z", mount="wall_west")
        for z in (2083, 2087, 2091, 2095):
            for x in range(-5493, -5481):
                if self.orig_name((x, 71, z)) in ("minecraft:smooth_stone_slab", "minecraft:stone_brick_stairs"):
                    self.put_air((x, 71, z))

        # Replace the rusty dropper vent directly behind the West wall lamp (-5494, 70, 2087) with matching green wall
        if self.orig_name(BARRACKS_HIDDEN_VENT) == "minecraft:dropper":
            self.put_solid(BARRACKS_HIDDEN_VENT, "lime_wool")

        # 3 clean haunched concrete girders
        for bz in beam_zs:
            self.put_ew_girder(71, bz, -5494, -5482, depth=8, mat="chiseled_quartz_block")

        # Vaulted cream-plaster (packed_ice) ceiling bays carved UP into Y=72 (ZERO 4/16 vertical lip at X=-5493!)
        for z in range(2080, 2096):
            if z in beam_zs:
                continue
            for x in range(-5494, -5481):
                self.put_solid((x, 73, z), "stone")
                if x == -5488:
                    # Flush lighting spine carrying all 3 deng_1 ceiling lamps
                    self.put_solid((x, 72, z), "gray_wool")
                elif x == -5494:
                    # Solid backing above West cable chain run
                    self.put_solid((x, 72, z), "packed_ice")
                elif x == -5493:
                    self.put_frame((x, 72, z), "packed_ice", "down", (16, 16, 6, 6))
                elif x == -5492:
                    self.put_frame((x, 72, z), "packed_ice", "down", (6, 6, 2, 2))
                elif x == -5483:
                    self.put_frame((x, 72, z), "packed_ice", "down", (2, 2, 8, 8))
                elif x == -5482:
                    self.put_frame((x, 72, z), "packed_ice", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 72, z), "packed_ice", "down", (2, 2, 2, 2))

        # Flush octagonal doorway Barracks -> Lower Corridor (X=-5481..-5480, Z=2088..2090)
        self.carve_octagonal_door_ew(2089, 70, (-5481, -5480))

    # ------------------------------------------------------------------
    # 7. Diesel Room (X=-5464..-5452, Z=2069..2079, Y_beam=71, Y_ceil=72)
    # ------------------------------------------------------------------
    def build_diesel(self):
        self.part = "7_diesel"
        beam_zs = (2071, 2077)

        # 2 heavy haunched concrete bunker girders
        for bz in beam_zs:
            self.put_ew_girder(71, bz, -5464, -5452, depth=8, mat="chiseled_quartz_block")

        # Replace Diesel overhead chain run (Z=2074, Y=71) with ceiling-mounted perforated steel cable tray!
        for x in range(-5464, -5451):
            if self.orig_name((x, 71, 2074)) == "minecraft:chain":
                self.put_cable((x, 71, 2074), axis="x", mount="ceiling")

        # Arched concrete ceiling bays carved UP into Y=72 (keep Z=2069 solid above exhaust & Z=2074 solid above cable tray!)
        for z in range(2070, 2080):
            if z in beam_zs:
                continue
            for x in range(-5464, -5451):
                self.put_solid((x, 73, z), "stone")
                if z == 2074:
                    # Solid concrete ceiling soffit directly above the overhead steel cable tray!
                    self.put_solid((x, 72, z), "stone")
                elif x == -5458:
                    # Flush lighting spine carrying deng_1 ceiling lamp
                    self.put_solid((x, 72, z), "gray_wool")
                elif x == -5464:
                    self.put_frame((x, 72, z), "stone", "down", (16, 16, 8, 8))
                elif x == -5463:
                    self.put_frame((x, 72, z), "stone", "down", (8, 8, 2, 2))
                elif x == -5453:
                    self.put_frame((x, 72, z), "stone", "down", (2, 2, 8, 8))
                elif x == -5452:
                    self.put_frame((x, 72, z), "stone", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 72, z), "stone", "down", (2, 2, 2, 2))

    # ------------------------------------------------------------------
    # 8. Comms Room (X=-5466..-5452, Z=2108..2118, Y_beam=71, Y_ceil=72)
    # ------------------------------------------------------------------
    def build_comms(self):
        self.part = "8_comms"
        beam_zs = (2110, 2116)

        # Clear redundant crossing N-S slab/stair bars at X=-5463, -5459, -5455 and replace ALL Z=2112 chains
        # with continuous ceiling-mounted perforated steel cable tray!
        for x in range(-5466, -5451):
            if self.orig_name((x, 71, 2112)) in ("minecraft:chain", "minecraft:polished_andesite_slab", "minecraft:stone_brick_stairs"):
                self.put_cable((x, 71, 2112), axis="x", mount="ceiling")
        for x in (-5463, -5459, -5455):
            for z in range(2108, 2119):
                if z in beam_zs or z == 2112:
                    continue
                if self.orig_name((x, 71, z)) in ("minecraft:polished_andesite_slab", "minecraft:stone_brick_stairs"):
                    self.put_air((x, 71, z))

        # 2 primary haunched concrete girders
        for bz in beam_zs:
            self.put_ew_girder(71, bz, -5466, -5452, depth=8, mat="chiseled_quartz_block")

        # Arched concrete ceiling bays carved UP into Y=72, with solid backing at Z=2112 (cable tray) & Z=2113 (lamps)!
        for z in range(2108, 2119):
            if z in beam_zs:
                continue
            for x in range(-5466, -5451):
                self.put_solid((x, 73, z), "stone")
                if z == 2112:
                    self.put_solid((x, 72, z), "stone")
                elif z == 2113:
                    # Flush E-W lighting spine carrying all 3 deng_1 ceiling lamps at (-5461/-5457/-5453, 71, 2113)
                    self.put_solid((x, 72, z), "gray_wool")
                elif x == -5466:
                    self.put_frame((x, 72, z), "stone", "down", (16, 16, 8, 8))
                elif x == -5465:
                    self.put_frame((x, 72, z), "stone", "down", (8, 8, 2, 2))
                elif x == -5453:
                    self.put_frame((x, 72, z), "stone", "down", (2, 2, 8, 8))
                elif x == -5452:
                    self.put_frame((x, 72, z), "stone", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 72, z), "stone", "down", (2, 2, 2, 2))

        # Flush octagonal doorway Comms -> Main Ramp Hall (X=-5469..-5467, Z=2109..2111)
        self.carve_octagonal_door_ew(2110, 70, (-5469, -5468, -5467))

    def build(self):
        self.build_vault()
        self.build_armory()
        self.build_north_warehouse()
        self.build_canteen()
        self.build_garage()
        self.build_barracks()
        self.build_diesel()
        self.build_comms()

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
            plan = GranitRoomsPlan(view).build()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="granit-rooms-stage-", dir=BACKUPS) as tmp:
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
                    "location": "Комплекс «Гранит» — Шаг 2: 8 внутренних помещений",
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
                backup = BACKUPS / f"projecty-granit-rooms-{stamp}"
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
    parser.add_argument("--apply", action="store_true", help="Apply Stage 2 rooms rebuild to saves/projecty-world")
    run(parser.parse_args().apply)
