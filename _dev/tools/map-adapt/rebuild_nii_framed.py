"""Comprehensive non-cubic FramedBlocks + raidpack:bunker_cable architectural overhaul
of НИИ «Агропром» (NII Research Institute Complex) in saves/projecty-world.

Transforms both exterior Soviet late-modernist/brutalist architecture and accessible
interiors while strictly preserving all props, lamps, doors, windows, stairs, ladders,
trees, storage tanks, railway, tractor, command blocks, legacy chest, and existing
smooth terrain:

Exterior (Soviet Late-Modernist / Brutalist):
  1. All 9 rooftop HVAC/ventilation plants & exhaust penthouses: replaces all 70 blocky
     polished_andesite_stairs with watertight low-pitched FramedBlocks sheet-metal/concrete
     penthouse hoods, sloped duct cowls, and continuous 45-deg battered plinth skirts.
  2. All 6 exterior cantilevered cornices & entrance canopies: replaces flat slab shelves
     and blocky cube brackets with tapered concrete corbels and continuous rain-shedding
     beveled brise-soleil cornices (North Wing, South Wing, Central-West, West Bldg,
     South Wing North Entrance, Central-West East Entrance).
  3. Monumental roof parapet copings across Central Admin, Central-West, N-S Upper Spine
     Gallery, North Wing, South Wing, and Boiler Wing (automatically skipping all roof
     ladders, fences, plants, and roof accents).
  4. Iconic Skybridge Gallery sculpture: replaces all 30 upside-down cobblestone_stairs
     underside teeth with continuous tapered concrete box-girder haunches, crowns the
     gallery with a watertight low-pitched gabled sheet-metal roof, and adds interior
     structural rib haunches + continuous ceiling bunker_cable tray.
  5. East KPP Guardhouse, Main East Vehicle Gate piers, all 94 PO-2 perimeter post caps,
     Courtyard Electrical Substation, and Elevated Pipe Racks (replaces all 27 outdoor
     pipe-rack chains with wall-mounted raidpack:bunker_cable + steel stanchion corbels).
  6. Ground Arcade / Breezeway portico: splayed concrete portal jambs, continuous
     wall-to-ceiling haunches, and overhead ceiling bunker_cable tray.

Interior (Multi-Story Safe — Zero Upward Carves Into Occupied Floors Above):
  7. South Wing 1F & Double-Height Atrium: replaces all 30 chains with ceiling-mounted
     raidpack:bunker_cable supported across the double-height atrium by a sleek 6/16
     prestressed concrete cable-bridge beam (ZERO floating cables!), adds monolithic
     haunched concrete girders in the atrium (Y=78) and low bays (Y=74), and frames the
     internal partition portal.
  8. Central Admin 2F & 1F: replaces all 17 2F chains with ceiling raidpack:bunker_cable,
     carves authentic coffered concrete ceiling bays into the 2-layer 2F ceiling (Y=81,
     keeping Y=82 watertight roof intact and keeping solid 16/16 strips above every lamp
     and cable tray!), and adds unified monolithic haunched girders on 2F (Y=80) & 1F (Y=76).
  9. Central-West 1F & 2F, West Building Upper Balcony, and Boiler Wing 2F Terrace:
     monolithic haunched concrete girders on 1F (Y=75), 2F (Y=79), and Boiler 2F Terrace
     (Y=78); chamfered Central-West East entrance portal; and carves the double-thick
     West Balcony ceiling (Y=78 under solid Y=79) into a vaulted brutalist gallery!

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive
session.lock, staged MCA verification, MCA chunk timestamp update, read-back
verification, and SHA-256 backup. Never touches minecraft/projecty/projecty-world.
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

# Exact NII Complex bounding box (strictly Y >= 70; zero underground edits!)
NII_BOUNDS = (-5161, -5022, 70, 88, 2313, 2412)

# Absolute no-touch regions inside NII
COMMAND_REDSTONE_BOX = (-5070, -5060, 70, 73, 2368, 2384)
LEGACY_CHEST_POS = (-5063, 74, 2377)
TANKS_BOX = (-5159, -5135, 71, 80, 2314, 2337)
TRACTOR_BOX = (-5053, -5045, 71, 75, 2330, 2341)
RAILWAY_BOX = (-5121, -5015, 70, 78, 2317, 2324)

PROTECTED_PREFIXES = ("zcraft_decorations:", "raidpack:", "examplemod:", "framedblocks:")
PROTECTED_EXACT = {
    "minecraft:light",
    "minecraft:redstone_lamp",
    "minecraft:sea_lantern",
    "minecraft:glowstone",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:command_block",
    "minecraft:repeating_command_block",
    "minecraft:chain_command_block",
    "minecraft:chest",
    "minecraft:trapped_chest",
    "minecraft:redstone_wire",
    "minecraft:repeater",
    "minecraft:comparator",
    "minecraft:ladder",
    "minecraft:iron_bars",
    "minecraft:ice",
    "minecraft:glass_pane",
    "minecraft:light_gray_stained_glass",
    "minecraft:gray_stained_glass",
    "minecraft:bricks",
    "minecraft:nether_brick_fence",
    "minecraft:dropper",
    "minecraft:dispenser",
    "minecraft:furnace",
    "minecraft:crafting_table",
    "minecraft:orange_glazed_terracotta",
    "minecraft:light_gray_glazed_terracotta",
    "minecraft:white_glazed_terracotta",
    "minecraft:quartz_pillar",
    "minecraft:detector_rail",
    "minecraft:rail",
    "minecraft:powered_rail",
}
FORBIDDEN_OUTPUTS = {"minecraft:coal_block", "minecraft:barrel", "minecraft:chain"}


def in_box(pos: tuple[int, int, int], box: tuple[int, int, int, int, int, int]) -> bool:
    x, y, z = pos
    return box[0] <= x <= box[1] and box[2] <= y <= box[3] and box[4] <= z <= box[5]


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
    if full_name in FORBIDDEN_OUTPUTS:
        raise ValueError(f"Forbidden camo material: {full_name}")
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


class NiiFramedPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.chains_replaced = 0
        self.new_cables_added = 0
        self.stairs_replaced = 0
        self.ladders: set[tuple[int, int, int]] = set()
        self.deng_lamps: set[tuple[int, int, int]] = set()
        self._scan_protected_fixtures()

    def _scan_protected_fixtures(self):
        x0, x1, y0, y1, z0, z1 = NII_BOUNDS
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    n = self.orig_name((x, y, z))
                    if n == "minecraft:ladder":
                        self.ladders.add((x, y, z))
                    elif n == "zcraft_decorations:deng_1":
                        self.deng_lamps.add((x, y, z))

    def orig_block(self, pos: tuple[int, int, int]) -> dict:
        return self.view.block(pos)

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def orig_prop(self, pos: tuple[int, int, int], key: str, default: str = "") -> str:
        return get(get(self.view.block(pos), "Properties", {}), key, default)

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.edits.get(pos, self.view.block(pos)), "Name")

    def is_air_orig(self, pos: tuple[int, int, int]) -> bool:
        return self.orig_name(pos) in AIR

    def is_air_cur(self, pos: tuple[int, int, int]) -> bool:
        return self.cur_name(pos) in AIR

    def near_ladder_exit(self, pos: tuple[int, int, int]) -> bool:
        """True if pos sits directly adjacent (horizontally) to a roof ladder exit at y-1 or y."""
        x, y, z = pos
        for dy in (-1, 0):
            for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                if (x + dx, y + dy, z + dz) in self.ladders:
                    return True
        return False

    def is_above_lamp(self, pos: tuple[int, int, int]) -> bool:
        x, y, z = pos
        return (x, y - 1, z) in self.deng_lamps

    def is_safe(
        self,
        pos: tuple[int, int, int],
        *,
        allow_chain: bool = False,
        allow_own_framed: bool = False,
        allow_own_cable: bool = False,
    ) -> bool:
        if not in_box(pos, NII_BOUNDS):
            return False
        if pos == LEGACY_CHEST_POS or in_box(pos, COMMAND_REDSTONE_BOX):
            return False
        if in_box(pos, TANKS_BOX) or in_box(pos, TRACTOR_BOX) or in_box(pos, RAILWAY_BOX):
            return False
        old = self.orig_name(pos)
        if old == "minecraft:chain":
            return allow_chain
        if old == "framedblocks:framed_collapsible_block" and allow_own_framed:
            return True
        if old == "raidpack:bunker_cable" and allow_own_cable:
            return True
        if any(old.startswith(pref) for pref in PROTECTED_PREFIXES):
            return False
        if old in PROTECTED_EXACT:
            return False
        if any(tok in old for tok in ("_door", "sign", "_wood", "_log", "leaves")):
            return False
        if pos in self.view.entities:
            return False
        return True

    def _assert_safe(
        self,
        pos: tuple[int, int, int],
        *,
        allow_chain: bool = False,
        allow_own_framed: bool = False,
        allow_own_cable: bool = False,
    ):
        if not self.is_safe(
            pos,
            allow_chain=allow_chain,
            allow_own_framed=allow_own_framed,
            allow_own_cable=allow_own_cable,
        ):
            raise ValueError(f"Protected or out-of-bounds cell {pos} ({self.orig_name(pos)})")

    def put_solid(self, pos: tuple[int, int, int], material: str, *, allow_own_framed: bool = False, **props):
        self._assert_safe(pos, allow_own_framed=allow_own_framed)
        full = material if ":" in material else "minecraft:" + material
        if full in FORBIDDEN_OUTPUTS:
            raise ValueError(f"Forbidden block {full}")
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int], *, allow_own_framed: bool = False, allow_own_cable: bool = False):
        self._assert_safe(pos, allow_own_framed=allow_own_framed, allow_own_cable=allow_own_cable)
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str, *, allow_own_framed: bool = False):
        was_chain = self.orig_name(pos) == "minecraft:chain"
        self._assert_safe(pos, allow_chain=True, allow_own_framed=allow_own_framed)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1
        if was_chain:
            self.chains_replaced += 1
        else:
            self.new_cables_added += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
        allow_own_framed: bool = False,
    ):
        self._assert_safe(pos, allow_own_framed=allow_own_framed)
        if self.orig_name(pos).endswith("_stairs"):
            self.stairs_replaced += 1
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths, props=props)
        self.parts[self.part] += 1

    def put_haunch_against(
        self,
        pos: tuple[int, int, int],
        wall_side: str,
        material: str,
        top_depth: int = 16,
        bot_depth: int = 0,
    ):
        """45-deg or tapered haunch attached to wall_side ('north'|'south'|'west'|'east')."""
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

    def put_ew_girder_safe(
        self,
        y: int,
        z: int,
        x_west: int,
        x_east: int,
        *,
        depth: int = 6,
        mat: str = "chiseled_quartz_block",
        haunch_west: bool = True,
        haunch_east: bool = True,
        allowed_orig: set[str] | None = None,
    ):
        """Monolithic E-W haunched concrete girder (face='down', ZERO vertical step!)."""
        allowed = allowed_orig if allowed_orig is not None else AIR
        allow_fb = "framedblocks:framed_collapsible_block" in allowed
        for x in range(x_west, x_east + 1):
            p = (x, y, z)
            if self.orig_name(p) not in allowed or not self.is_safe(p, allow_own_framed=allow_fb):
                continue
            solid_w = self.orig_name((x - 1, y, z)) not in AIR
            solid_e = self.orig_name((x + 1, y, z)) not in AIR
            if x == x_west and haunch_west and solid_w:
                self.put_frame(p, mat, "down", (16, 16, depth, depth), allow_own_framed=allow_fb)
            elif x == x_east and haunch_east and solid_e:
                self.put_frame(p, mat, "down", (depth, depth, 16, 16), allow_own_framed=allow_fb)
            else:
                self.put_frame(p, mat, "down", (depth, depth, depth, depth), allow_own_framed=allow_fb)

    def put_ns_girder_safe(
        self,
        y: int,
        x: int,
        z_north: int,
        z_south: int,
        *,
        depth: int = 6,
        mat: str = "chiseled_quartz_block",
        haunch_north: bool = True,
        haunch_south: bool = True,
        allowed_orig: set[str] | None = None,
    ):
        """Monolithic N-S haunched concrete girder (face='down', ZERO vertical step!)."""
        allowed = allowed_orig if allowed_orig is not None else AIR
        for z in range(z_north, z_south + 1):
            p = (x, y, z)
            if self.orig_name(p) not in allowed or not self.is_safe(p):
                continue
            solid_n = self.orig_name((x, y, z - 1)) not in AIR
            solid_s = self.orig_name((x, y, z + 1)) not in AIR
            if z == z_north and haunch_north and solid_n:
                self.put_frame(p, mat, "down", (depth, 16, 16, depth))
            elif z == z_south and haunch_south and solid_s:
                self.put_frame(p, mat, "down", (16, depth, depth, 16))
            else:
                self.put_frame(p, mat, "down", (depth, depth, depth, depth))

    # =========================================================================
    # PART 1: ALL 9 ROOFTOP VENTILATION PLANTS & EXHAUST PENTHOUSES
    # =========================================================================
    def build_roof_plants(self):
        self.part = "1_roof_plants"

        # 1A. Seven chamber HVAC plants (from rework_nii_roofs.py):
        # Replace clunky polished_andesite_stairs + smooth_stone_slab top caps at roof+3
        # with sleek low-pitched gabled sheet-metal hoods (cyan_terracotta) and beveled
        # horizontal duct cowls at roof+2!
        chambers = [
            (-5146, 2353, 80, 4, 4, 4, True),   # West supply plant
            (-5117, 2351, 80, 4, 4, 5, True),   # Lab extraction plant
            (-5071, 2370, 82, 3, 3, 3, False),  # Office ventilation plant
            (-5078, 2350, 75, 3, 3, 3, False),  # North wing intake
            (-5055, 2352, 75, 3, 3, 3, True),   # North wing exhaust
            (-5078, 2397, 75, 3, 3, 3, True),   # South wing intake
            (-5052, 2395, 75, 3, 3, 1, False),  # South wing exhaust
        ]
        for x0, z0, roof, length, width, duct_len, has_stack in chambers:
            x1 = x0 + length - 1
            z1 = z0 + width - 1
            y_cap = roof + 3
            stack_pos = (x1, z0 + width // 2) if has_stack else None

            # Watertight gabled penthouse roof profile running E-W (ridge along center X):
            # length=4 -> vx offsets 0..4: heights [4, 10, 12, 10, 4]
            # length=3 -> vx offsets 0..3: heights [4, 11, 11, 4]
            hx = [4, 10, 12, 10, 4] if length == 4 else [4, 11, 11, 4]
            for ix, x in enumerate(range(x0, x1 + 1)):
                dw, de = hx[ix], hx[ix + 1]
                for z in range(z0, z1 + 1):
                    if stack_pos and (x, z) == stack_pos:
                        # Exhaust stack rises solidly through roof; bevel its top cap at roof+5!
                        cap_top = (x, roof + 5, z)
                        if self.orig_name(cap_top) == "minecraft:smooth_stone_slab":
                            self.put_frame(cap_top, "cyan_terracotta", "up", (5, 5, 8, 8))
                        continue
                    p = (x, y_cap, z)
                    old = self.orig_name(p)
                    if old in ("minecraft:polished_andesite_stairs", "minecraft:smooth_stone_slab"):
                        # Slight rain-drip chamfer on N/S eaves too
                        dn_w = max(3, dw - (1 if z == z0 else 0))
                        ds_w = max(3, dw - (1 if z == z1 else 0))
                        dn_e = max(3, de - (1 if z == z0 else 0))
                        ds_e = max(3, de - (1 if z == z1 else 0))
                        self.put_frame(p, "cyan_terracotta", "up", (dn_w, ds_w, ds_e, dn_e))

            # Beveled sheet-metal cowl on horizontal roof duct (roof+2)
            mid_z = z0 + width // 2
            for x in range(x0 + length, x0 + length + duct_len):
                p = (x, roof + 2, mid_z)
                if self.orig_name(p) == "minecraft:smooth_stone_slab":
                    # Pitched top shedding rain N/S, tapering cleanly at the free east end
                    de_drop = 2 if x == x0 + length + duct_len - 1 else 0
                    self.put_frame(p, "chiseled_quartz_block", "up", (7, 7, 7 - de_drop, 7 - de_drop))

        # 1B. Office Roof Bank (X=-5066..-5060, Z=2374..2377, Y=83..87):
        # Replace all 14 base-skirt polished_andesite_stairs (Z=2374 & Z=2377, Y=83)
        # with continuous 45-deg battered concrete skirts (0->16 cleanly into polished_andesite core!)
        for x in range(-5066, -5059):
            if self.orig_name((x, 83, 2374)) == "minecraft:polished_andesite_stairs":
                self.put_frame((x, 83, 2374), "polished_andesite", "up", (0, 16, 16, 0))
            if self.orig_name((x, 83, 2377)) == "minecraft:polished_andesite_stairs":
                self.put_frame((x, 83, 2377), "polished_andesite", "up", (16, 0, 0, 16))
            # Beveled pitched roof cap at Y=85 (Z=2375..2376) sloping outward from ridge!
            if self.orig_name((x, 85, 2375)) == "minecraft:smooth_stone_slab":
                self.put_frame((x, 85, 2375), "cyan_terracotta", "up", (4, 10, 10, 4))
            if self.orig_name((x, 85, 2376)) == "minecraft:smooth_stone_slab":
                self.put_frame((x, 85, 2376), "cyan_terracotta", "up", (10, 4, 4, 10))
        # Twin upper exhaust stack caps at Y=87
        for sx in (-5065, -5061):
            if self.orig_name((sx, 87, 2376)) == "minecraft:smooth_stone_slab":
                self.put_frame((sx, 87, 2376), "chiseled_quartz_block", "up", (8, 4, 4, 8))

        # 1C. West Twin Exhaust Bank (X=-5143..-5140, Z=2359..2365, Y=81..84):
        # Replace all 14 base-skirt polished_andesite_stairs (X=-5143 & X=-5140, Y=81)
        # with continuous 45-deg battered concrete skirts!
        for z in range(2359, 2366):
            if self.orig_name((-5143, 81, z)) == "minecraft:polished_andesite_stairs":
                self.put_frame((-5143, 81, z), "polished_andesite", "up", (0, 0, 16, 16))
            if self.orig_name((-5140, 81, z)) == "minecraft:polished_andesite_stairs":
                self.put_frame((-5140, 81, z), "polished_andesite", "up", (16, 16, 0, 0))
            # Beveled pitched roof cap at Y=83 (X=-5142..-5141)
            if self.orig_name((-5142, 83, z)) == "minecraft:smooth_stone_slab":
                self.put_frame((-5142, 83, z), "cyan_terracotta", "up", (4, 4, 10, 10))
            if self.orig_name((-5141, 83, z)) == "minecraft:smooth_stone_slab":
                self.put_frame((-5141, 83, z), "cyan_terracotta", "up", (10, 10, 4, 4))
        # Twin upper exhaust stack caps at Y=84
        for sz in (2360, 2364):
            if self.orig_name((-5142, 84, sz)) == "minecraft:smooth_stone_slab":
                self.put_frame((-5142, 84, sz), "chiseled_quartz_block", "up", (4, 4, 9, 9))
            if self.orig_name((-5141, 84, sz)) == "minecraft:smooth_stone_slab":
                self.put_frame((-5141, 84, sz), "chiseled_quartz_block", "up", (9, 9, 4, 4))

    # =========================================================================
    # PART 2: ALL 6 EXTERIOR CANTILEVERED CORNICES & ENTRANCE CANOPIES
    # =========================================================================
    def build_facade_cornices(self):
        self.part = "2_facade_cornices"

        # 2A. North Wing North Cornice (Z=2346 inner, Z=2345 outer, Y=74 brackets / Y=75 canopy)
        for first, last in ((-5078, -5070), (-5064, -5049)):
            for x in range(first, last + 1):
                if self.orig_name((x, 74, 2346)) == "minecraft:polished_andesite":
                    # Tapered concrete corbel attached to south facade wall Z=2347: face='north' (TE,BE,BW,TW)
                    self.put_frame((x, 74, 2346), "gray_wool", "north", (16, 2, 2, 16))
                if self.orig_name((x, 75, 2346)) == "minecraft:smooth_stone_slab":
                    # Inner rain-shed canopy sloping down toward North: (N=7, S=11)
                    self.put_frame((x, 75, 2346), "chiseled_quartz_block", "up", (7, 11, 11, 7))
                if self.orig_name((x, 75, 2345)) == "minecraft:smooth_stone_slab":
                    # Outer knife-edge canopy sloping down toward North: (N=3, S=7)
                    self.put_frame((x, 75, 2345), "chiseled_quartz_block", "up", (3, 7, 7, 3))

        # 2B. Three South-Facing Facade Cornices (South Wing, Central-West, West Bldg)
        # Note: Central-West cornice sits at Y=81 (same level as Y=81 parapet whose S edge is 6/16),
        # so its rain-shed profile continues seamlessly 10->6 (parapet) -> 6->4 (inner) -> 4->2 (outer),
        # and extends across the FULL building width X=-5118..-5104 with ZERO jagged corner notch!
        south_cornices = [
            (-5078, -5050, 2407, 74, (11, 7), (7, 3), False),  # South Wing South facade
            (-5118, -5104, 2362, 80, (6, 4), (4, 2), True),    # Central-West South facade (full width!)
            (-5146, -5136, 2372, 79, (11, 7), (7, 3), False),  # West Bldg South facade
        ]
        for x0, x1, wall_z, y_br, (in_n, in_s), (out_n, out_s), extend_air in south_cornices:
            z_in, z_out = wall_z + 1, wall_z + 2
            y_cap = y_br + 1
            for x in range(x0, x1 + 1):
                br_orig = self.orig_name((x, y_br, z_in))
                if br_orig == "minecraft:polished_andesite" or (
                    extend_air and x in (x0, x1) and br_orig in AIR and self.is_safe((x, y_br, z_in))
                ):
                    # Tapered concrete corbel attached to north facade wall_z: face='south' (TW,BW,BE,TE)
                    self.put_frame((x, y_br, z_in), "gray_wool", "south", (16, 2, 2, 16))
                in_orig = self.orig_name((x, y_cap, z_in))
                if in_orig == "minecraft:smooth_stone_slab" or (
                    extend_air and in_orig in AIR and self.is_safe((x, y_cap, z_in))
                ):
                    self.put_frame((x, y_cap, z_in), "chiseled_quartz_block", "up", (in_n, in_s, in_s, in_n))
                out_orig = self.orig_name((x, y_cap, z_out))
                if out_orig == "minecraft:smooth_stone_slab" or (
                    extend_air and out_orig in AIR and self.is_safe((x, y_cap, z_out))
                ):
                    self.put_frame((x, y_cap, z_out), "chiseled_quartz_block", "up", (out_n, out_s, out_s, out_n))

        # 2C. South Wing North Main Entrance Canopy (X=-5054..-5051, Z=2392, Y=74 + corbels Y=73)
        for x in range(-5054, -5050):
            if self.orig_name((x, 74, 2392)) == "minecraft:polished_andesite_slab":
                # Slopes from 11/16 against South Wing North wall Z=2393 down to 4/16 at drip edge Z=2392
                self.put_frame((x, 74, 2392), "chiseled_quartz_block", "up", (4, 11, 11, 4))
        for cx in (-5054, -5051):
            if self.is_air_orig((cx, 73, 2392)) and self.is_safe((cx, 73, 2392)):
                self.put_frame((cx, 73, 2392), "gray_wool", "north", (14, 2, 2, 14))

        # 2D. Central-West East Entrance Canopy (X=-5103, Z=2349..2353, Y=76 + corbels Y=75)
        for z in range(2349, 2354):
            p = (-5103, 76, z)
            if self.is_air_orig(p) and self.is_safe(p) and not self.near_ladder_exit(p):
                # Slopes from 10/16 against West wall X=-5104 down to 4/16 at East drip edge
                self.put_frame(p, "chiseled_quartz_block", "up", (10, 10, 4, 4))
        for cz in (2349, 2353):
            p = (-5103, 75, cz)
            if self.is_air_orig(p) and self.is_safe(p) and not self.near_ladder_exit(p):
                self.put_frame(p, "gray_wool", "east", (14, 2, 2, 14))

    # =========================================================================
    # PART 3: MONUMENTAL ROOF PARAPET COPINGS ACROSS ALL INSTITUTE WINGS
    # =========================================================================
    def _cap_rect_parapet(
        self,
        x0: int,
        x1: int,
        z0: int,
        z1: int,
        y_cap: int,
        *,
        d_out: int = 5,
        d_in: int = 9,
        mat: str = "chiseled_quartz_block",
        replace_slab: bool = False,
        skip_sides: set[str] = frozenset(),
    ):
        """Place watertight inward-sloping beveled concrete parapet coping around a rectangle.
        Automatically skips any cell adjacent to ladders, plants, or non-solid parapet backing.
        """
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_w = x == x0
                on_e = x == x1
                on_n = z == z0
                on_s = z == z1
                if not (on_w or on_e or on_n or on_s):
                    continue
                if (on_w and "west" in skip_sides) or (on_e and "east" in skip_sides):
                    if not (on_n or on_s):
                        continue
                if (on_n and "north" in skip_sides) or (on_s and "south" in skip_sides):
                    if not (on_w or on_e):
                        continue

                p = (x, y_cap, z)
                if not self.is_safe(p) or self.near_ladder_exit(p):
                    continue
                old = self.orig_name(p)
                if replace_slab:
                    if old != "minecraft:smooth_stone_slab":
                        continue
                else:
                    if old not in AIR:
                        continue
                # Backing block at y_cap - 1 must be solid full block (check planned edits too!)
                below_pos = (x, y_cap - 1, z)
                below_blk = self.edits.get(below_pos, self.view.block(below_pos))
                below = get(below_blk, "Name")
                if below in AIR or below in ("minecraft:brown_wool", "minecraft:glass_pane", "minecraft:ice"):
                    continue
                if below.endswith("_slab") and get(get(below_blk, "Properties", {}), "type", "") == "bottom":
                    continue

                # Mitered heights at the 4 corners (NW, SW, SE, NE): outer edges = d_out, inner edges = d_in
                nw = d_out if (on_w or on_n) else d_in
                sw = d_out if (on_w or on_s) else d_in
                se = d_out if (on_e or on_s) else d_in
                ne = d_out if (on_e or on_n) else d_in
                self.put_frame(p, mat, "up", (nw, sw, se, ne))

    def build_roof_parapets(self):
        self.part = "3_roof_parapets"

        # 3A. Central Admin main roof parapet (exact roof footprint X=-5073..-5053, Z=2368..2383!)
        # Upgrade East roof parapet edge (X=-5053, Y=82, Z=2369..2382) from bottom slab to solid double
        # slab matching the N/S/W parapet walls so the Y=83 beveled coping wraps cleanly all 4 sides!
        for z in range(2369, 2383):
            p82 = (-5053, 82, z)
            if self.orig_name(p82) == "minecraft:stone_brick_slab" and self.is_safe(p82):
                self.put_solid(p82, "smooth_stone_slab", type="double", waterlogged="false")
        self._cap_rect_parapet(-5073, -5053, 2368, 2383, 83, d_out=5, d_in=9)

        # 3B. Central-West roof parapet (replaces flat smooth_stone_slab[bottom] at Y=81,
        # including West edge -5118, 2351..2354 beside Lab Plant; leaves only 1-block ladder exits!)
        self._cap_rect_parapet(-5118, -5104, 2341, 2362, 81, d_out=6, d_in=10, replace_slab=True)

        # 3C. Iconic N-S Upper Spine Gallery roof parapet (Y=80 atop solid Y=79 perimeter)
        self._cap_rect_parapet(-5069, -5058, 2349, 2367, 80, d_out=5, d_in=8, skip_sides={"south"})
        self._cap_rect_parapet(-5069, -5058, 2384, 2405, 80, d_out=5, d_in=8, skip_sides={"north"})

        # 3D. North Wing, South Wing & Boiler Wing roof parapets (Y=76 atop solid Y=75 perimeter)
        self._cap_rect_parapet(-5080, -5047, 2347, 2359, 76, d_out=4, d_in=8)
        self._cap_rect_parapet(-5080, -5046, 2393, 2407, 76, d_out=4, d_in=8)
        self._cap_rect_parapet(-5093, -5082, 2338, 2370, 76, d_out=4, d_in=8)

        # 3E. Boiler 2F Utility Stall terrace roof parapet (X=-5095..-5089, Z=2345..2359, Y=80)
        # Upgrade West edge (X=-5095, Y=79, Z=2346..2358) from bottom slab to solid double slab
        # matching N/S/E edges so the Y=80 parapet coping wraps cleanly all 4 sides!
        for z in range(2346, 2359):
            p79 = (-5095, 79, z)
            if self.orig_name(p79) == "minecraft:stone_brick_slab" and self.is_safe(p79):
                self.put_solid(p79, "smooth_stone_slab", type="double", waterlogged="false")
        self._cap_rect_parapet(-5095, -5089, 2345, 2359, 80, d_out=4, d_in=7)

    # =========================================================================
    # PART 4: ICONIC SKYBRIDGE GALLERY SCULPTURE (EXTERIOR + INTERIOR)
    # =========================================================================
    def build_skybridge(self):
        self.part = "4_skybridge_sculpture"

        # 4A. Underside Cantilevered Box-Girder Haunches (Y=74, Z=2352 & Z=2357, X=-5133..-5119)
        # Replaces all 30 jagged upside-down cobblestone_stairs with smooth concrete haunches,
        # AND removes all 17 ragged leftover cobblestone_slab ledges sticking out at Z=2351 & Z=2358!
        for x in range(-5133, -5118):
            is_rib = (x + 5133) % 3 == 0
            mat = "chiseled_quartz_block" if is_rib else "stone_bricks"
            for z_ledge in (2351, 2358):
                if self.orig_name((x, 74, z_ledge)) == "minecraft:cobblestone_slab" and self.is_safe((x, 74, z_ledge)):
                    self.put_air((x, 74, z_ledge))
            if self.orig_name((x, 74, 2352)) == "minecraft:cobblestone_stairs":
                # Attached to solid deck to the SOUTH (Z=2353): face='north' (TE,BE,BW,TW)
                self.put_frame((x, 74, 2352), mat, "north", (16, 2, 2, 16))
            if self.orig_name((x, 74, 2357)) == "minecraft:cobblestone_stairs":
                # Attached to solid deck to the NORTH (Z=2356): face='south' (TW,BW,BE,TE)
                self.put_frame((x, 74, 2357), mat, "south", (16, 2, 2, 16))

        # 4B. Low-Pitched Watertight Gabled Sheet-Metal Skybridge Roof (Y=79, Z=2352..2357)
        # Watertight profile across Z=2352..2357: 2 -> 6 -> 11 -> 14 -> 11 -> 6 -> 2
        gable_z = [
            (2352, 2, 6),
            (2353, 6, 11),
            (2354, 11, 14),
            (2355, 14, 11),
            (2356, 11, 6),
            (2357, 6, 2),
        ]
        for x in range(-5133, -5118):
            is_rib = (x + 5133) % 3 == 0
            mat = "nether_bricks" if is_rib else "cyan_terracotta"
            for z, dn, ds in gable_z:
                p = (x, 79, z)
                old = self.orig_name(p)
                if old in (AIR | {"minecraft:nether_brick_slab", "minecraft:nether_brick_stairs"}) and self.is_safe(p):
                    self.put_frame(p, mat, "up", (dn, ds, ds, dn))

        # Remove lone stray nether_brick_slab / nether_bricks block sitting atop the Skybridge ridge (-5119, 80, 2354)
        if self.orig_name((-5119, 80, 2354)) in ("minecraft:nether_brick_slab", "minecraft:nether_bricks"):
            self.put_air((-5119, 80, 2354))

        # 4C. Skybridge Interior: Continuous ceiling bunker_cable tray (Z=2354, Y=77)
        # + crisp structural rib haunches at rib bays along Z=2353 & Z=2356 (Y=77)
        for x in range(-5133, -5118):
            p_cab = (x, 77, 2354)
            if self.is_air_orig(p_cab) and self.is_safe(p_cab):
                self.put_cable(p_cab, axis="x", mount="ceiling")
            if (x + 5133) % 3 == 0:
                if self.is_air_orig((x, 77, 2353)) and self.is_safe((x, 77, 2353)):
                    self.put_haunch_against((x, 77, 2353), "north", "chiseled_quartz_block", 10, 0)
                if self.is_air_orig((x, 77, 2356)) and self.is_safe((x, 77, 2356)):
                    self.put_haunch_against((x, 77, 2356), "south", "chiseled_quartz_block", 10, 0)

    # =========================================================================
    # PART 5: EAST KPP GUARDHOUSE, GATE PIERS, PO-2 POST CAPS, SUBSTATION & PIPE RACKS
    # =========================================================================
    def build_kpp_gates_perimeter(self):
        self.part = "5_kpp_gates_perimeter"

        # 5A. East KPP Guardhouse (X=-5032..-5028, Z=2345..2352, Y=71..75)
        # Low-pitched watertight hipped sheet-metal roof at Y=75 (preserving exhaust stub at -5029,75,2351!)
        def kpp_roof_h(vx: int, vz: int) -> int:
            # Outer vertices: vx in -5032..-5027 (width 5), vz in 2345..2353 (length 8)
            d = min(vx - (-5032), (-5027) - vx, vz - 2345, 2353 - vz)
            return {0: 4, 1: 10, 2: 14}.get(d, 15)

        for x in range(-5032, -5027):
            for z in range(2345, 2353):
                if (x, z) == (-5029, 2351):
                    # Preserve solid roof exhaust stub!
                    continue
                p = (x, 75, z)
                if self.orig_name(p) in ("minecraft:polished_andesite_slab", "minecraft:stone_brick_slab"):
                    nw = kpp_roof_h(x, z)
                    sw = kpp_roof_h(x, z + 1)
                    se = kpp_roof_h(x + 1, z + 1)
                    ne = kpp_roof_h(x + 1, z)
                    self.put_frame(p, "cyan_terracotta", "up", (nw, sw, se, ne))

        # Tapered cantilevered rain awnings at Y=74 (North Z=2344 facing gate, West X=-5033 facing yard)
        # Uses face='down' (SW, NW, NE, SE): top flush at Y=75.0 meeting roof eaves, bottom tapers 10/16 -> 4/16!
        for x in range(-5032, -5027):
            p = (x, 74, 2344)
            if self.orig_name(p) == "minecraft:polished_andesite_slab":
                # North awning: South edge against wall = 10, North outer drip = 4
                self.put_frame(p, "chiseled_quartz_block", "down", (10, 4, 4, 10))
        for z in range(2345, 2353):
            p = (-5033, 74, z)
            if self.orig_name(p) == "minecraft:polished_andesite_slab":
                # West awning: East edge against wall = 10, West outer drip = 4
                self.put_frame(p, "chiseled_quartz_block", "down", (4, 4, 10, 10))

        # Vertical chamfered exterior corners on KPP (Y=71..73, zero interior intrusion!)
        kpp_corners = [
            ((-5032, 2345), "west", (12, 12, 16, 16)),  # NW corner beveled on N edge
            ((-5032, 2352), "west", (16, 16, 12, 12)),  # SW corner beveled on S edge
            ((-5028, 2345), "east", (16, 16, 12, 12)),  # NE corner beveled on N edge
            ((-5028, 2352), "east", (12, 12, 16, 16)),  # SE corner beveled on S edge
        ]
        for (cx, cz), face, depths in kpp_corners:
            for y in (71, 72, 73):
                p = (cx, y, cz)
                old = self.orig_name(p)
                if old in ("minecraft:magenta_wool", "minecraft:gray_wool") and self.is_safe(p):
                    self.put_frame(p, old, face, depths)

        # 5B. Main East Vehicle Gate Piers (X=-5031, Z=2334 North & Z=2342 South — symmetrical 4-tall piers!)
        # North heavy gate pier (-5031, 71..74, 2334): south face battered toward vehicle lane
        if self.orig_name((-5031, 72, 2334)) == "minecraft:gray_wool":
            self.put_frame((-5031, 72, 2334), "gray_wool", "south", (14, 16, 16, 14))
        if self.orig_name((-5031, 73, 2334)) == "minecraft:gray_wool":
            self.put_frame((-5031, 73, 2334), "gray_wool", "south", (12, 14, 14, 12))
        if self.orig_name((-5031, 74, 2334)) == "minecraft:chiseled_stone_bricks":
            self.put_frame((-5031, 74, 2334), "chiseled_quartz_block", "up", (10, 5, 5, 10))
        # Remove awkward extra square wing pier sticking out in front of North pier (-5032, 71..73, 2334)
        for y in (71, 72, 73):
            if self.orig_name((-5032, y, 2334)) in (
                "minecraft:magenta_wool", "minecraft:cyan_concrete", "minecraft:stone_brick_slab",
                "framedblocks:framed_collapsible_block",
            ):
                self.put_air((-5032, y, 2334), allow_own_framed=True)
        # Patch 1-block green grass hole in the road right next to North gate pier base (-5030, 70, 2335)
        if self.orig_name((-5030, 70, 2335)) == "minecraft:grass_block":
            self.put_solid((-5030, 70, 2335), "cobblestone")
        # Close 1-panel PO-2 top iron_bars gaps north of North gate pier (-5031, 74, 2327 & 2329)
        for gz in (2327, 2329):
            if self.is_air_orig((-5031, 74, gz)) and self.is_safe((-5031, 74, gz)):
                self.put_solid(
                    (-5031, 74, gz), "iron_bars",
                    north="true", south="true", east="false", west="false", waterlogged="false",
                )
        # Relocate stubby South gate pier from lawn interior (-5031, 71..73, 2343) cleanly onto
        # the curb/gate line (-5031, 71..74, 2342) symmetrically matching the North gate pier!
        for y in (71, 72, 73):
            if self.orig_name((-5031, y, 2343)) in (
                "minecraft:emerald_ore", "minecraft:cyan_concrete", "minecraft:stone_brick_slab",
                "framedblocks:framed_collapsible_block",
            ):
                self.put_air((-5031, y, 2343), allow_own_framed=True)
        if self.orig_name((-5031, 70, 2343)) == "minecraft:chiseled_stone_bricks":
            self.put_solid((-5031, 70, 2343), "grass_block", snowy="false")
        if self.orig_name((-5031, 70, 2342)) in ("minecraft:cobblestone", "minecraft:stone", "minecraft:grass_block"):
            self.put_solid((-5031, 70, 2342), "chiseled_stone_bricks")
        if self.orig_name((-5031, 71, 2342)) in (AIR | {"minecraft:smooth_stone_slab", "minecraft:emerald_ore"}):
            self.put_solid((-5031, 71, 2342), "emerald_ore")
        if self.orig_name((-5031, 72, 2342)) in (AIR | {"framedblocks:framed_collapsible_block"}):
            self.put_frame((-5031, 72, 2342), "gray_wool", "north", (14, 16, 16, 14), allow_own_framed=True)
        if self.orig_name((-5031, 73, 2342)) in (AIR | {"framedblocks:framed_collapsible_block"}):
            self.put_frame((-5031, 73, 2342), "gray_wool", "north", (12, 14, 14, 12), allow_own_framed=True)
        if self.orig_name((-5031, 74, 2342)) in (AIR | {"framedblocks:framed_collapsible_block"}):
            self.put_frame((-5031, 74, 2342), "chiseled_quartz_block", "up", (5, 10, 10, 5), allow_own_framed=True)

        # 5C. All 94 PO-2 Perimeter Fence Post Caps (Y=74 stone_brick_slab atop gray_wool/cyan_concrete)
        # Replace flat slab with crisp rain-shedding sloped concrete capstones oriented by fence axis!
        x0, x1, _, _, z0, z1 = NII_BOUNDS
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, 74, z)
                if self.orig_name(p) != "minecraft:stone_brick_slab" or not self.is_safe(p):
                    continue
                below = self.orig_name((x, 73, z))
                if below not in ("minecraft:gray_wool", "minecraft:cyan_concrete"):
                    continue
                # Detect fence orientation from neighboring brown_terracotta/post blocks at Y=72
                ew_nb = any(
                    self.orig_name((x + dx, 72, z)) in ("minecraft:brown_terracotta", "minecraft:gray_wool", "minecraft:cyan_concrete")
                    for dx in (-1, 1)
                )
                ns_nb = any(
                    self.orig_name((x, 72, z + dz)) in ("minecraft:brown_terracotta", "minecraft:gray_wool", "minecraft:cyan_concrete")
                    for dz in (-1, 1)
                )
                if ns_nb and not ew_nb:
                    # N-S fence run: shed outward (west for x < -5090, east for x >= -5090)
                    ds = (4, 4, 8, 8) if x < -5090 else (8, 8, 4, 4)
                elif ew_nb and not ns_nb:
                    # E-W fence run: shed outward (north for z < 2360, south for z >= 2360)
                    ds = (4, 8, 8, 4) if z < 2360 else (8, 4, 4, 8)
                else:
                    # Corner/endpoint post: gentle pyramid-like diagonal cap
                    ds = (5, 7, 9, 7)
                self.put_frame(p, "chiseled_quartz_block", "up", ds)

        # 5D. BOTH Courtyard Electrical Substation boxes (West X=-5117..-5113 & East X=-5109..-5105, Z=2378..2382, Y=74)
        # Unified watertight gabled sheet-metal roofs (4->10->16->16->10->4) with solid 16/16 ridge at Z=2380
        # supporting the 2 iron_bars insulators at (-5117/-5116, 75, 2380) with ZERO gap!
        sub_profile = {
            2378: (4, 10, 10, 4),
            2379: (10, 16, 16, 10),
            2381: (16, 10, 10, 16),
            2382: (10, 4, 4, 10),
        }
        sub_xs = list(range(-5117, -5112)) + list(range(-5109, -5104))
        for x in sub_xs:
            for z, ds in sub_profile.items():
                p = (x, 74, z)
                if self.orig_name(p) in (
                    "minecraft:polished_andesite_slab",
                    "minecraft:smooth_stone_slab",
                    "framedblocks:framed_collapsible_block",
                ):
                    self.put_frame(p, "cyan_terracotta", "up", ds, allow_own_framed=True)
            p_ridge = (x, 74, 2380)
            if self.orig_name(p_ridge) in (
                "minecraft:polished_andesite_slab",
                "minecraft:smooth_stone_slab",
                "minecraft:cyan_terracotta",
                "framedblocks:framed_collapsible_block",
            ):
                self.put_solid(p_ridge, "cyan_terracotta", allow_own_framed=True)

        # 5E. Elevated Industrial Pipe Racks: replace ALL 27 outdoor chains with wall-mounted bunker_cable
        # + add angled steel support corbels flanking the 3 pipe-rack stanchions at Y=74!
        for x in range(-5135, -5118):
            if self.orig_name((x, 75, 2334)) == "minecraft:chain":
                self.put_cable((x, 75, 2334), axis="x", mount="wall_north")
        for x in range(-5104, -5092):
            if self.orig_name((x, 76, 2347)) == "minecraft:chain":
                self.put_cable((x, 76, 2347), axis="x", mount="wall_north")
        # Angled steel stanchion brackets at Y=74 beside (-5134/-5126/-5119, 74, 2333)
        for sx in (-5134, -5126, -5119):
            for dx, side in ((-1, "east"), (1, "west")):
                p = (sx + dx, 74, 2333)
                if self.is_air_orig(p) and self.is_safe(p):
                    self.put_haunch_against(p, side, "redstone_ore", 12, 0)

    # =========================================================================
    # PART 6: GROUND ARCADE / BREEZEWAY PORTICO (Z=2385..2391, X=-5069..-5058)
    # =========================================================================
    def build_ground_arcade(self):
        self.part = "6_ground_arcade"

        # 6A. Continuous ceiling-mounted bunker_cable tray down center of Arcade (Z=2388, Y=73)
        for x in range(-5069, -5057):
            p = (x, 73, 2388)
            if self.is_air_orig(p) and self.is_safe(p):
                self.put_cable(p, axis="x", mount="ceiling")

        # 6B. Continuous wall-to-ceiling concrete haunches along North (Z=2386) & South (Z=2390) at Y=73
        # Leaves central 3-block span Z=2387..2389 at full 3.0m headroom with zero cable collision!
        for x in range(-5069, -5057):
            is_rib = x in (-5069, -5065, -5062, -5058)
            mat = "chiseled_quartz_block" if is_rib else "gray_wool"
            top_d = 14 if is_rib else 8
            if self.is_air_orig((x, 73, 2386)) and self.is_safe((x, 73, 2386)):
                self.put_haunch_against((x, 73, 2386), "north", mat, top_d, 0)
            if self.is_air_orig((x, 73, 2390)) and self.is_safe((x, 73, 2390)):
                self.put_haunch_against((x, 73, 2390), "south", mat, top_d, 0)

        # 6C. Splayed concrete portal entrance jambs framing both West (X=-5069) & East (X=-5058) ends!
        for y in (71, 72, 73):
            mat = "magenta_wool" if y == 71 else "gray_wool"
            # West portal corners (-5069, y, 2385 & 2391): bevel outer west face toward passage
            # face='west' (TN, BN, BS, TS):
            if self.orig_name((-5069, y, 2385)) in ("minecraft:magenta_wool", "minecraft:gray_wool"):
                self.put_frame((-5069, y, 2385), mat, "west", (16, 16, 10, 10))
            if self.orig_name((-5069, y, 2391)) in ("minecraft:magenta_wool", "minecraft:gray_wool"):
                self.put_frame((-5069, y, 2391), mat, "west", (10, 10, 16, 16))
            # East portal corners (-5058, y, 2385 & 2391): face='east' (TS, BS, BN, TN):
            if self.orig_name((-5058, y, 2385)) in ("minecraft:magenta_wool", "minecraft:gray_wool"):
                self.put_frame((-5058, y, 2385), mat, "east", (10, 10, 16, 16))
            if self.orig_name((-5058, y, 2391)) in ("minecraft:magenta_wool", "minecraft:gray_wool"):
                self.put_frame((-5058, y, 2391), mat, "east", (16, 16, 10, 10))

        # 6D. Replace clunky dark-brown magenta_wool exterior curb stubs flanking both West & East ends
        # of the Ground Arcade with clean low smooth_stone_slab[bottom] curbs matching the lawn borders!
        arcade_curb_pts = (
            [(x, 71, 2385) for x in range(-5073, -5069)]
            + [(x, 71, 2391) for x in range(-5074, -5069)]
            + [(x, 71, 2385) for x in (-5057, -5056)]
            + [(x, 71, 2391) for x in (-5057, -5056)]
        )
        for p in arcade_curb_pts:
            if self.orig_name(p) == "minecraft:magenta_wool" and self.is_safe(p):
                self.put_solid(p, "smooth_stone_slab", type="bottom", waterlogged="false")

    # =========================================================================
    # PART 7: SOUTH WING 1F INTERIOR & DOUBLE-HEIGHT ATRIUM
    # =========================================================================
    def build_south_wing_interior(self):
        self.part = "7_south_wing_interior"

        # 7A. Low-ceiling 1F sections (West Archive X=-5079..-5070 & East Low Bay X=-5057..-5047):
        # Replace chains at Y=74, Z=2400 with ceiling-mounted raidpack:bunker_cable bolted flush
        # beneath the real Y=75 roof slab (and tie East end cleanly into East wall X=-5046!).
        for x in list(range(-5079, -5069)) + list(range(-5057, -5046)):
            p = (x, 74, 2400)
            if self.orig_name(p) == "minecraft:chain" or (x == -5047 and self.is_air_orig(p) and self.is_safe(p)):
                self.put_cable(p, axis="x", mount="ceiling")

        # 7B. Inside the open Double-Height Atrium (X=-5068..-5059):
        # Remove the 10 floating midair chains (or pass-1 cables/bridge) at Y=74..75, Z=2400
        # and route the Atrium's bunker_cable cleanly along the REAL Atrium ceiling at Y=78, Z=2400
        # bolted flush beneath the solid Y=79 roof slab!
        for x in range(-5068, -5058):
            p_old = (x, 74, 2400)
            old74 = self.orig_name(p_old)
            if old74 == "minecraft:chain":
                self._assert_safe(p_old, allow_chain=True)
                self.edits[p_old] = state("air")
                self.bes.pop(p_old, None)
                self.parts[self.part] += 1
                self.chains_replaced += 1
            elif old74 == "raidpack:bunker_cable":
                self.put_air(p_old, allow_own_cable=True)
            if self.orig_name((x, 75, 2400)) == "framedblocks:framed_collapsible_block":
                self.put_air((x, 75, 2400), allow_own_framed=True)
            if self.orig_name((x, 78, 2396)) == "framedblocks:framed_collapsible_block":
                self.put_air((x, 78, 2396), allow_own_framed=True)
            p_hi = (x, 78, 2400)
            if self.orig_name(p_hi) in (AIR | {"framedblocks:framed_collapsible_block"}) and self.is_safe(p_hi, allow_own_framed=True):
                self.put_cable(p_hi, axis="x", mount="ceiling", allow_own_framed=True)

        # 7C. Double-Height Atrium Monolithic Haunched Concrete Ceiling Girders (Y=78 under Y=79 roof)
        # Spans 100% wall-to-wall X=-5068..-5059 between solid Atrium walls X=-5069 and X=-5058,
        # symmetrically flanking the Z=2400 ceiling cable tray with ZERO collisions!
        for bz in (2395, 2398, 2402, 2404):
            self.put_ew_girder_safe(
                78, bz, -5068, -5059, depth=8, mat="chiseled_quartz_block",
                allowed_orig=AIR | {"framedblocks:framed_collapsible_block"},
            )

        # 7D. West Archive Alcove (X=-5079..-5070) & East Low Bay (X=-5057..-5047) clean soffit ribs (Y=74):
        # Shallow uniform depth=5 wall-to-wall soffit beams with NO dangling 16/16 wall triangles!
        for bz in (2395, 2404):
            self.put_ew_girder_safe(
                74, bz, -5079, -5070, depth=5, mat="chiseled_quartz_block",
                haunch_west=False, haunch_east=False,
                allowed_orig=AIR | {"framedblocks:framed_collapsible_block"},
            )
            self.put_ew_girder_safe(
                74, bz, -5057, -5047, depth=5, mat="chiseled_quartz_block",
                haunch_west=False, haunch_east=False,
                allowed_orig=AIR | {"framedblocks:framed_collapsible_block"},
            )

        # 7E. Partition Portal Arch Haunches at X=-5069, Z=2405..2406, Y=73 (framing passage cleanly)
        if self.orig_name((-5069, 73, 2405)) == "minecraft:redstone_ore":
            self.put_frame((-5069, 73, 2405), "redstone_ore", "down", (8, 16, 16, 8))
        if self.orig_name((-5069, 73, 2406)) == "minecraft:redstone_ore":
            self.put_frame((-5069, 73, 2406), "redstone_ore", "down", (16, 8, 8, 16))

        # 7F. Clean up South Wing Atrium North/back wall (Photo 10):
        # Remove the 4 stray leftover smooth_stone_slab[double] floor cubes at Z=2392, Y=71
        # behind the 3 beige filing cabinets (keeping cabinets at Z=2394 & corner columns intact),
        # and cap the stark stepped concrete ledge at Z=2391, Y=74 with a sleek beveled sill (16->4)!
        for x in (-5068, -5065, -5062, -5059):
            p_cube = (x, 71, 2392)
            if self.orig_name(p_cube) == "minecraft:smooth_stone_slab" and self.is_safe(p_cube):
                self.put_air(p_cube)
        for x in range(-5068, -5058):
            p_sill = (x, 74, 2391)
            if self.is_air_orig(p_sill) and self.is_safe(p_sill):
                # Flush 16/16 at North edge meeting Z=2390 Arcade ceiling, sloping cleanly to 4/16 South!
                self.put_frame(p_sill, "chiseled_quartz_block", "up", (16, 4, 4, 16))

    # =========================================================================
    # PART 8: CENTRAL ADMIN 2F & 1F INTERIORS (COFFERED 2F CEILING + WALL-TO-WALL GIRDERS)
    # =========================================================================
    def build_central_admin_interior(self):
        self.part = "8_central_admin_interior"

        # 8A. Replace ALL 17 Central Admin 2F chains (Y=80, Z=2374) with ceiling bunker_cable
        # and extend 1 block to X=-5054 so the tray connects cleanly wall-to-wall (-5072 to -5053)!
        for x in range(-5071, -5053):
            p = (x, 80, 2374)
            if self.orig_name(p) == "minecraft:chain" or (x == -5054 and self.is_air_orig(p) and self.is_safe(p)):
                self.put_cable(p, axis="x", mount="ceiling")

        # 8B. Coffered Modernist Concrete Ceiling Bays carved cleanly into Y=81 (2-layer roof: Y=82 slab stays watertight!)
        # Strictly preserves 16/16 solid ceiling above ALL lamps (Z=2373, 2378), cable tray (Z=2374),
        # ALL continuous E-W girders (Z=2371, 2375, 2380), gray_wool ribs, and damaged tuff patch!
        protected_zs = {2371, 2373, 2374, 2375, 2378, 2380}
        bays = [
            (-5069, -5068, -5067),
            (-5065, -5064, -5063),
            (-5061, -5060, -5059),
            (-5057, -5056, -5055),
        ]
        # Restore solid purple_glazed_terracotta on protected girder rows if a prior pass carved them
        for z in (2371, 2375, 2380):
            for x_w, x_c, x_e in bays:
                for bx in (x_w, x_c, x_e):
                    if self.orig_name((bx, 81, z)) == "framedblocks:framed_collapsible_block":
                        self.put_solid((bx, 81, z), "purple_glazed_terracotta", allow_own_framed=True)
        for z in range(2370, 2382):
            if z in protected_zs:
                continue
            for x_w, x_c, x_e in bays:
                if not all(
                    self.orig_name((bx, 81, z)) == "minecraft:purple_glazed_terracotta"
                    and self.orig_name((bx, 82, z)) == "minecraft:stone_brick_slab"
                    and self.is_safe((bx, 81, z))
                    and not self.is_above_lamp((bx, 81, z))
                    for bx in (x_w, x_c, x_e)
                ):
                    continue
                self.put_frame((x_w, 81, z), "purple_glazed_terracotta", "down", (16, 16, 4, 4))
                self.put_frame((x_c, 81, z), "purple_glazed_terracotta", "down", (4, 4, 4, 4))
                self.put_frame((x_e, 81, z), "purple_glazed_terracotta", "down", (4, 4, 16, 16))

        # Clear any old pass-1 N-S girder stubs on 2F (Y=80) & 1F (Y=76) before placing E-W wall-to-wall girders
        for sx in (-5066, -5062, -5058):
            for sz in range(2370, 2382):
                if sz not in (2371, 2375, 2380):
                    if self.orig_name((sx, 80, sz)) == "framedblocks:framed_collapsible_block":
                        self.put_air((sx, 80, sz), allow_own_framed=True)
                    if self.orig_name((sx, 76, sz)) == "framedblocks:framed_collapsible_block":
                        self.put_air((sx, 76, sz), allow_own_framed=True)

        # 8C. Central Admin 2F Continuous Wall-to-Wall E-W Haunched Concrete Girders (Y=80)
        # EVERY girder spans 100% wall-to-wall with ZERO midair cut-off stubs and ZERO lamp/cable conflicts!
        ew_allow = AIR | {"framedblocks:framed_collapsible_block"}
        self.put_ew_girder_safe(80, 2371, -5071, -5054, depth=6, mat="chiseled_quartz_block", allowed_orig=ew_allow)
        self.put_ew_girder_safe(80, 2375, -5071, -5054, depth=6, mat="chiseled_quartz_block", allowed_orig=ew_allow)
        self.put_ew_girder_safe(80, 2380, -5060, -5054, depth=6, mat="chiseled_quartz_block", allowed_orig=ew_allow)

        # 8D. Central Admin 1F Continuous Wall-to-Wall E-W Haunched Concrete Girders (Y=76)
        # NEVER carves Y=77 2F floor; omit Z=2375 girder at Y=76 so Central Admin stairwell (Z=2376)
        # keeps full 2.0-block headroom above Step 1 (no head-bumping!).
        self.put_ew_girder_safe(76, 2371, -5071, -5054, depth=5, mat="chiseled_quartz_block", allowed_orig=ew_allow)
        self.put_ew_girder_safe(76, 2380, -5060, -5054, depth=5, mat="chiseled_quartz_block", allowed_orig=ew_allow)

        # 8E. Replace the 4 low-res vanilla pixel-art `tuff` blocks on Central Admin 2F wall (Photo 14)
        for z in (2377, 2378):
            if self.orig_name((-5061, 79, z)) == "minecraft:tuff":
                self.put_solid((-5061, 79, z), "white_concrete")
            if self.orig_name((-5061, 80, z)) == "minecraft:tuff":
                self.put_solid((-5061, 80, z), "quartz_block")

        # 8F. Central Admin Stairwell clean Soviet precast concrete rebuild (full headroom, zero jumps,
        # flush 0.5-step progression 74.0 -> 78.0, legacy chest (-5063, 74, 2377) preserved 100%):
        for sx in (-5064, -5063):
            self.put_solid((sx, 74, 2376), "stone_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
            self.put_solid((sx, 75, 2377), "stone_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
        self.put_solid((-5064, 74, 2377), "stone")
        for sx in range(-5067, -5062):
            for sz in (2378, 2379):
                self.put_solid((sx, 76, sz), "stone_slab", type="bottom", waterlogged="false")
        for sx in (-5067, -5066):
            self.put_solid((sx, 76, 2377), "stone_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            self.put_solid((sx, 77, 2376), "stone_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            self.put_frame((sx, 76, 2376), "stone", "north", (16, 0, 0, 16))
            if self.orig_name((sx, 75, 2377)) == "framedblocks:framed_collapsible_block":
                self.put_air((sx, 75, 2377), allow_own_framed=True)
            if self.is_air_orig((sx, 75, 2378)) and self.is_safe((sx, 75, 2378)):
                self.put_solid((sx, 75, 2378), "white_concrete")
            if self.is_air_orig((sx, 74, 2378)) and self.is_safe((sx, 74, 2378)):
                self.put_solid((sx, 74, 2378), "green_wool")
        if self.is_air_orig((-5065, 80, 2378)) and self.is_safe((-5065, 80, 2378)):
            self.put_solid((-5065, 80, 2378), "zcraft_decorations:deng_1", facing="south")
        # Replace the 2 clashing bright-green wool blocks on the concrete stairwell wall (X=-5068, Y=77)
        for gz in (2377, 2380):
            if self.orig_name((-5068, 77, gz)) in ("minecraft:green_wool", "minecraft:green_terracotta"):
                self.put_solid((-5068, 77, gz), "quartz_block")

    # =========================================================================
    # PART 9: CENTRAL-WEST 1F/2F, WEST BALCONY VAULT & BOILER 2F TERRACE
    # =========================================================================
    def build_central_west_balcony_and_boiler(self):
        self.part = "9_central_west_balcony_boiler"

        # Clear any old pass-1 Central-West 1F Z=2351 open-entrance girder stub
        for x in range(-5116, -5105):
            if self.orig_name((x, 75, 2351)) == "framedblocks:framed_collapsible_block":
                self.put_air((x, 75, 2351), allow_own_framed=True)

        # 9A. Central-West 1F (Y=75, NEVER carves Y=76 2F floor!): 100% wall-to-wall E-W haunched girders
        # Clear of lamps (Z=2345, 2349, 2358), stairwell (Z=2353..2356), and open East entrance (Z=2350..2352)!
        self.put_ew_girder_safe(75, 2343, -5116, -5106, depth=5, mat="chiseled_quartz_block")
        self.put_ew_girder_safe(75, 2347, -5116, -5108, depth=5, mat="chiseled_quartz_block")
        self.put_ew_girder_safe(75, 2360, -5116, -5108, depth=5, mat="chiseled_quartz_block")

        # 9A2. Solidify recessed type=top ceiling slabs in Central-West 1F (Y=76) & 2F (Y=80)
        # so fluorescent lamps (deng_1) and concrete girders seat 100% flush with zero floating gap,
        # while keeping 2F floor surface (Y=77.0) and roof top surface (Y=81.0) pixel-identical!
        top_slab_to_solid = {
            "minecraft:stone_brick_slab": "stone_bricks",
            "minecraft:cobblestone_slab": "cobblestone",
            "minecraft:mossy_cobblestone_slab": "mossy_cobblestone",
            "minecraft:mossy_stone_brick_slab": "mossy_stone_bricks",
        }
        for cy in (76, 80):
            for x in range(-5117, -5104):
                for z in range(2343, 2361):
                    p = (x, cy, z)
                    blk = self.view.block(p)
                    name = get(blk, "Name")
                    solid_mat = top_slab_to_solid.get(name)
                    if solid_mat and self.is_safe(p):
                        props = blk.get("Properties", (10, {}))[1] if "Properties" in blk else {}
                        if props.get("type", (8, ""))[1] == "top":
                            self.put_solid(p, solid_mat)
        # Seal the 1x2 pitfall hole in CW 1F ceiling / 2F office floor (-5109, 76, 2344..2345)
        for z in (2344, 2345):
            p = (-5109, 76, z)
            if self.is_air_orig(p) and self.is_safe(p):
                self.put_solid(p, "cobblestone")

        # Flush chamfered concrete portal haunches at Central-West East entrance (X=-5104, Z=2350 & 2352, Y=75)
        if self.is_air_orig((-5104, 75, 2350)) and self.is_safe((-5104, 75, 2350)):
            self.put_haunch_against((-5104, 75, 2350), "north", "chiseled_quartz_block", 12, 0)
        if self.is_air_orig((-5104, 75, 2352)) and self.is_safe((-5104, 75, 2352)):
            self.put_haunch_against((-5104, 75, 2352), "south", "chiseled_quartz_block", 12, 0)

        # 9B. Central-West 2F (Y=79, below Y=80 top-slab ceiling): monolithic E-W haunched girders
        # Clear of lamps (Z=2345, 2349, 2358) and stairwell (Z=2353..2356)!
        for bz in (2343, 2347, 2351, 2360):
            self.put_ew_girder_safe(79, bz, -5117, -5105, depth=5, mat="chiseled_quartz_block")

        # 9B2. Ground ALL 3 floating top-slab wooden desks in Central-West 2F (Y=77, Photos 7 & 8):
        # Convert outer desk ends (X=-5112 West leg, X=-5110 East leg) into upside-down stairs[half=top]
        # facing outward (full 16x16 tabletop support at Y=78.0 + sleek vertical leg panels touching Y=77.0!),
        # keeping center X=-5111 as open knee-space top slab and preserving every Y=78 prop untouched!
        for z in (2343, 2348, 2349, 2356, 2357):
            for x, leg_facing in ((-5112, "west"), (-5110, "east")):
                p = (x, 77, z)
                old = self.orig_name(p)
                if old == "minecraft:spruce_slab" and self.is_safe(p):
                    self.put_solid(
                        p, "spruce_stairs",
                        facing=leg_facing, half="top", shape="straight", waterlogged="false",
                    )
                elif old == "minecraft:dark_oak_slab" and self.is_safe(p):
                    self.put_solid(
                        p, "dark_oak_stairs",
                        facing=leg_facing, half="top", shape="straight", waterlogged="false",
                    )

        # 9C. West Building Upper Balcony Vaulted Concrete Ceiling (X=-5137..-5135, Z=2353..2371, Y=78)
        # Y=78 AND Y=79 are BOTH solid stone_bricks above a cramped 2-block-tall balcony (Y=76..77)!
        # Carving Y=78 upward into a continuous brutalist vaulted ceiling opens headroom to 2.75m
        # while keeping Y=79 solid & Y=80 roof watertight (preserving damage hole at Z=2369!).
        for z in range(2353, 2372):
            if not all(
                self.orig_name((bx, 78, z)) == "minecraft:stone_bricks"
                and self.orig_name((bx, 79, z)) == "minecraft:stone_bricks"
                and self.is_safe((bx, 78, z))
                for bx in (-5137, -5136, -5135)
            ):
                continue
            is_rib = z in (2356, 2360, 2364, 2368)
            mat = "chiseled_quartz_block" if is_rib else "stone_bricks"
            if is_rib:
                # Monolithic haunched concrete gallery rib (depth=8 at crown, 16 at walls — ZERO step!)
                self.put_frame((-5137, 78, z), mat, "down", (16, 16, 8, 8))
                self.put_frame((-5136, 78, z), mat, "down", (8, 8, 8, 8))
                self.put_frame((-5135, 78, z), mat, "down", (8, 8, 16, 16))
            else:
                # Vaulted concrete ceiling: 45-deg side haunches + 4/16 raised center coffer!
                self.put_haunch_against((-5137, 78, z), "west", mat, 16, 0)
                self.put_frame((-5136, 78, z), mat, "down", (4, 4, 4, 4))
                self.put_haunch_against((-5135, 78, z), "east", mat, 16, 0)

        # 9D. Boiler Wing 2F Terrace Monolithic Haunched Girders (X=-5095..-5091, Z=2349 & 2353, Y=78)
        # Replaces the 2 flat boxy quartz_block beams with sleek haunched concrete girders!
        for bz in (2349, 2353):
            self.put_ew_girder_safe(
                78,
                bz,
                -5095,
                -5091,
                depth=7,
                mat="chiseled_quartz_block",
                allowed_orig={"minecraft:quartz_block"},
            )

    # =========================================================================
    # AUTOMATED STRUCTURAL, CABLE, LAMP & WALKABILITY VERIFICATION
    # =========================================================================
    def verify_plan(self):
        x0, x1, y0, y1, z0, z1 = NII_BOUNDS

        # 1. Assert ZERO remaining minecraft:chain inside NII bounds!
        rem_chains = []
        rem_roof_stairs = []
        rem_bridge_stairs = []
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    n = self.cur_name((x, y, z))
                    if n == "minecraft:chain":
                        rem_chains.append((x, y, z))
                    elif n == "minecraft:polished_andesite_stairs" and y >= 78:
                        rem_roof_stairs.append((x, y, z))
                    elif (
                        n == "minecraft:cobblestone_stairs"
                        and y == 74
                        and -5133 <= x <= -5119
                        and z in (2352, 2357)
                    ):
                        rem_bridge_stairs.append((x, y, z))
                    if n in FORBIDDEN_OUTPUTS:
                        raise AssertionError(f"Forbidden block {n} placed at {(x, y, z)}")
        assert not rem_chains, f"Unreplaced minecraft:chain remain: {rem_chains[:10]}"
        assert not rem_roof_stairs, f"Unreplaced roof polished_andesite_stairs remain: {rem_roof_stairs[:10]}"
        assert not rem_bridge_stairs, f"Unreplaced skybridge underside stairs remain: {rem_bridge_stairs[:10]}"

        # 2. Assert EVERY deng_1 ceiling lamp retains solid 16/16 backing directly above (y+1)!
        for lx, ly, lz in sorted(self.deng_lamps):
            above = (lx, ly + 1, lz)
            an = self.cur_name(above)
            assert an not in AIR, f"Floating deng_1 lamp at {(lx, ly, lz)}: air above"
            if an == "framedblocks:framed_collapsible_block":
                raise AssertionError(f"deng_1 lamp at {(lx, ly, lz)} has carved FramedBlock directly above!")

        # 3. Assert EVERY raidpack:bunker_cable has solid physical support on its mounted face!
        for pos, blk in self.edits.items():
            if get(blk, "Name") != "raidpack:bunker_cable":
                continue
            mount = get(get(blk, "Properties", {}), "mount", "")
            x, y, z = pos
            if mount == "ceiling":
                sup = (x, y + 1, z)
                sn = self.cur_name(sup)
                assert sn not in AIR, f"Floating ceiling bunker_cable at {pos} (air above at {sup})"
                if sn == "framedblocks:framed_collapsible_block":
                    # Must be face='up' (flat bottom at y+1.0) so cable attaches with 0.000m gap!
                    be = self.bes.get(sup, self.view.entities.get(sup))
                    assert be and get(be, "face") == 1, f"Ceiling bunker_cable at {pos} under non-flat bottom {sup}"
            elif mount == "wall_north":
                sup = (x, y, z - 1)
                assert self.cur_name(sup) not in AIR, f"Floating wall_north bunker_cable at {pos} (air at {sup})"

        # 3b. Assert ZERO leftover ragged Skybridge cobblestone_slab ledges at Y=74, Z=2351 & Z=2358!
        for x in range(-5133, -5118):
            for z_ledge in (2351, 2358):
                assert self.cur_name((x, 74, z_ledge)) != "minecraft:cobblestone_slab", (
                    f"Leftover Skybridge cobblestone_slab ledge at {(x, 74, z_ledge)}"
                )

        # 3c. Assert EVERY interior ceiling girder (face='down', non-coffer/non-awning) connects
        # solidly at BOTH ends (ZERO midair cut-off stubs!) and has solid 16/16 backing above!
        for pos, be in self.bes.items():
            if get(be, "face") != 0:
                continue
            x, y, z = pos
            # Skip KPP awnings (y=74, x<=-5028, z>=2344) and carved Y=81 coffers and West Balcony Y=78 vault
            if x >= -5034 or y == 81 or (y == 78 and -5137 <= x <= -5135):
                continue
            # Skip South Wing partition portal lintel at X=-5069, Y=73
            if x == -5069 and y == 73:
                continue
            above = (x, y + 1, z)
            an = self.cur_name(above)
            assert an not in AIR, f"Interior ceiling girder {pos} has air above at {above}"
            assert an != "framedblocks:framed_collapsible_block", (
                f"Interior ceiling girder {pos} sits under carved FramedBlock at {above}"
            )
            # Check E-W connectivity: must have non-air neighbor on BOTH West and East!
            assert self.cur_name((x - 1, y, z)) not in AIR, f"Girder stub open to West air at {pos}"
            assert self.cur_name((x + 1, y, z)) not in AIR, f"Girder stub open to East air at {pos}"

        # 4. Assert ALL critical walkways, doors, arcade, skybridge & interiors remain 100% unobstructed (2m tall)!
        walk_checks = [
            # Ground Arcade center walk (Y=71..72)
            *[(x, y, z) for x in range(-5070, -5057) for z in (2387, 2388, 2389) for y in (71, 72)],
            # South Wing main walk & partition portal (Y=71..72)
            *[(-5069, y, z) for z in (2405, 2406) for y in (71, 72)],
            *[(-5053, y, z) for z in (2391, 2392, 2394, 2395) for y in (71, 72)],
            *[(-5052, y, z) for z in (2391, 2392, 2394, 2395) for y in (71, 72)],
            # Skybridge center walkway (Y=75..76)
            *[(x, y, z) for x in range(-5132, -5119) for z in (2354, 2355) for y in (75, 76)],
            # West Building Upper Balcony walk (Y=76..77)
            *[(-5136, y, z) for z in range(2353, 2372) for y in (76, 77)],
            # Central-West East entrance (Y=73..74)
            *[(-5104, y, z) for z in (2350, 2351, 2352) for y in (73, 74)],
            # Main East Vehicle Gate road lane (Z=2335..2341, 7-wide clear between N pier Z=2334 & S pier Z=2342!)
            *[(-5031, y, z) for z in range(2335, 2342) for y in (71, 72, 73, 74)],
            # Central Admin Stairwell East flight headroom & under-stair legacy chest approach
            *[(-5064, y, 2376) for y in (75, 76, 77)],
            *[(-5063, y, 2376) for y in (75, 76, 77)],
            *[(-5065, y, z) for z in (2376, 2377, 2378) for y in (74, 75)],
            # East KPP entrance approach (Y=71..72)
            *[(-5033, y, 2347) for y in (71, 72)],
        ]
        for pos in walk_checks:
            if pos in self.edits and self.cur_name(pos) not in AIR:
                raise AssertionError(f"Walkway blocked at {pos}: {self.cur_name(pos)}")

        # 5. Assert all 9 user-flagged visual fixes hold in the final state!
        assert self.cur_name((-5119, 80, 2354)) in AIR, "Stray block atop Skybridge roof still present"
        for z in (2377, 2378):
            assert self.cur_name((-5061, 79, z)) != "minecraft:tuff", f"Leftover tuff at (-5061, 79, {z})"
            assert self.cur_name((-5061, 80, z)) != "minecraft:tuff", f"Leftover tuff at (-5061, 80, {z})"
        for gz in (2377, 2380):
            assert self.cur_name((-5068, 77, gz)) == "minecraft:quartz_block", f"Green stairwell block at (-5068, 77, {gz})"
        for z in (2343, 2348, 2349, 2356, 2357):
            for x in (-5112, -5110):
                assert self.cur_name((x, 77, z)).endswith("_stairs"), f"Floating desk end at {(x, 77, z)}"

    def build(self):
        self.build_roof_plants()
        self.build_facade_cornices()
        self.build_roof_parapets()
        self.build_skybridge()
        self.build_kpp_gates_perimeter()
        self.build_ground_arcade()
        self.build_south_wing_interior()
        self.build_central_admin_interior()
        self.build_central_west_balcony_and_boiler()
        self.verify_plan()

        # Keep only actual diffs from the live world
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
            plan = NiiFramedPlan(view).build()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="nii-framed-stage-", dir=BACKUPS) as tmp:
                paths, chunks = stage_plan(plan, Path(tmp), compact_palette=True)
                # Refresh 4-byte MCA header timestamps (bytes 4096..8191) per region for BlueMap!
                now_ts = int(time.time())
                for path in sorted(paths):
                    staged_file = Path(tmp) / Path(path).name
                    raw = bytearray(staged_file.read_bytes())
                    for cx, cz in chunks:
                        if view.originals[(cx, cz)][0] != path:
                            continue
                        idx = (cx & 31) + (cz & 31) * 32
                        if struct.unpack_from(">I", raw, idx * 4)[0] != 0:
                            struct.pack_into(">I", raw, 4096 + idx * 4, now_ts)
                    staged_file.write_bytes(raw)
                staged = {p: digest(Path(tmp) / Path(p).name) for p in paths}
                summary = {
                    "world": str(WORLD),
                    "location": "НИИ «Агропром» (X -5161..-5022, Y 70..88, Z 2313..2412)",
                    "regions": [Path(p).name for p in sorted(paths)],
                    "block_cells": len(plan.edits),
                    "framed_entities": len(plan.bes),
                    "chains_replaced": plan.chains_replaced,
                    "new_cables_added": plan.new_cables_added,
                    "total_bunker_cables": plan.chains_replaced + plan.new_cables_added,
                    "stairs_replaced": plan.stairs_replaced,
                    "chunks": len(chunks),
                    "parts": dict(plan.parts),
                    "applied": False,
                    "game_tested": False,
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                    return summary

                stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                backup = BACKUPS / f"projecty-nii-framed-{stamp}"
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
                        actual_block = verify_view.block(pos)
                        assert actual_block == expected_block, f"Block mismatch at {pos}: {actual_block} != {expected_block}"
                        expected_be = plan.bes.get(pos)
                        actual_be = verify_view.entities.get(pos)
                        assert actual_be == expected_be, f"BE mismatch at {pos}: {actual_be} != {expected_be}"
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
    parser.add_argument("--apply", action="store_true", help="Apply NII FramedBlocks overhaul to saves/projecty-world")
    run(parser.parse_args().apply)
