"""Rich architectural & environmental storytelling rebuild for NII Agroprom Underground:
Main Lower Hall — Substation 4A (Z=2392..2424) + Central Test & Dispatch Hall 4B (Z=2425..2462).

Strict 3D bounding box (zero edits allowed outside):
  X = -5315 .. -5266
  Z =  2392 ..  2462
  Y =    46 ..    54

Design overview ("Storytelling without signs or text"):
  1. Substation 4A (Z=2392..2424):
     - Two massive turbine-generator units on deepslate podiums (North unit #1 running on
       emergency load with lit blast furnaces & warm exhaust; South unit #2 shut down for
       maintenance with open copper rotor, tools, battery, stepladder & oil stains).
     - Recessed lit cable-and-oil trench (Y=47..48) between the two turbines covered with
       industrial grating (orange_concrete + top iron_trapdoor), warm shroomlight glow,
       copper conduits, and two 2-block-wide concrete service bridges.
     - High-voltage transformer cage (SW 4A) behind iron_bars with a 2x3 maintenance doorway,
       heavy 3-phase copper/deepslate/anvil transformer core, 3 lightning-rod insulators, and
       amber/red emergency warning beacon.
     - Mechanic's repair station along the NW west wall: vise workbench (sfz_lantugongjutai),
       red tool chest (wu_zi_xiang_3), stepladder (ti_zi_1), tool wall, spare parts, oil drums,
       fuel canister, and localized work debris.
     - Industrial dividing bulkhead on Z=2424 (under existing Y=53 FramedBlocks girder) with
       a 5-block central framed steel portal, observation windows, continuous >=7-block
       raidpack:bunker_cable runs, and switchgear banks (dian_xiang_*) facing the turbines.

  2. Central Test & Dispatch Hall 4B (Z=2425..2462):
     - Glazed Dispatch Cabin (West 4B, Z=2430..2443, east wall X=-5293 integrating pillar
       (-5293,2432)): concrete parapet Y=49, reinforced gray_stained_glass Y=50..51, header
       Y=52, two wide 3x3 doorways (north & south). Inside: dual monitoring consoles facing
       east through the window toward the containment chamber (north intact console + south
       abandoned PC desk with overturned chair sfz_daoxiadehongdengzi, dropped briefcase,
       scattered folders), filing cabinets, and a recessed concrete safe niche.
     - Visual Dominant — Central Containment / Test Chamber (X=-5287..-5275, Z=2431..2443):
       chamfered octagonal bunker-steel corners, yellow-black hazard floor border (emerald_ore),
       3x3 south service entrance, recessed lit cooling basin (Y=46..48: dark_prismarine,
       water + 8 sea_lanterns under cyan_stained_glass & iron_trapdoor), and a 3x3 experimental
       core column (sea_lantern + end_rod inside light_blue_stained_glass, copper/oxidized_copper
       rings, hoppers, lightning rods, overhead cooling pipes).
       Wordless Accident Story: eastern armor-glass bay (X=-5275, Z=2436..2438) is breached
       from within (jagged glass panes & cracked parapet), yellow radiation barrels
       (sfz_fushetong / sfz_fushetonglan) displaced across the breach with damp spill patches,
       rubble shards, warning beacon, and external analyzer racks (yao_xiang_*) facing the rig.
     - Southern technical inspection trench (Z=2446..2447, Y=46..48) with grating & bridges,
       southern switchgear/monitoring partition (Z=2453) with 13-block continuous wall cable
       + 7-block ceiling cable tray (Y=53 between girders Z=2448 and Z=2456), and clean wide
       circulation corridors linking all boundary portals (North tunnel, East wing, South 4C).

Dry-run by default; pass --apply (only with Minecraft closed) to write safely with exclusive
session.lock, SHA-256 backup in _dev/backups/, isLightOn=0, halo MCA timestamps, and full
read-back verification.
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
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from audit_floating_props import (  # noqa: E402
    CEILING_FIXTURES,
    FENCE_TOP_FIXTURES,
    WALL_FIXTURE_KEYWORDS,
    find_support_below,
    get_prop_boxes,
    load_shape_cache,
)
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
)
from fix_nii_lab_strelok_pass_b import (  # noqa: E402
    BANNED_MATERIALS,
    PART1_PROTECTED_DOORS_AND_SAFES,
    PROTECTED_SPECIAL_POS,
    ZCraftGeometryDB,
    acquire_session_lock,
    is_in_part1,
    is_solid_arch_for_overlap,
    is_solid_full_wall,
    make_collapsible_be,
    make_collapsible_state,
    patch_mca_timestamps,
    release_session_lock,
)
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"

# Strict 3D zone boundaries (inclusive)
ZONE_X0, ZONE_X1 = -5315, -5266
ZONE_Z0, ZONE_Z1 = 2392, 2462
ZONE_Y0, ZONE_Y1 = 46, 54

# Existing Y=53 FramedBlocks transverse girder Z lines
GIRDER_ZS = {2392, 2400, 2408, 2416, 2424, 2432, 2440, 2448, 2456}

# Boundary columns & structural columns we preserve (others inside interior are cleared/rebuilt cleanly)
KEEP_PILLARS = {
    (-5280, 2407), (-5279, 2407), (-5280, 2408), (-5279, 2408),  # 4A central double column under Z=2408 girder
    (-5293, 2432),  # Integrated into Dispatch Cabin east wall under Z=2432 girder
    (-5288, 2448),  # 4B southern support column under Z=2448 girder
    (-5300, 2456),  # 4B SW column under Z=2456 girder
    (-5300, 2462),  # 4B/4C boundary column — untouched
}

# Freestanding non-girder interior pillar stubs to clear so turbines/chamber sit cleanly
REMOVE_PILLARS = {
    (-5282, 2399), (-5274, 2399),
    (-5280, 2401), (-5280, 2402), (-5279, 2402), (-5280, 2403),
    (-5285, 2409), (-5277, 2410),
    (-5289, 2419), (-5280, 2421),
    (-5284, 2435),
    (-5297, 2445),
    (-5292, 2458),
}


def in_zone(pos: tuple[int, int, int]) -> bool:
    x, y, z = pos
    return ZONE_X0 <= x <= ZONE_X1 and ZONE_Y0 <= y <= ZONE_Y1 and ZONE_Z0 <= z <= ZONE_Z1


def is_floor_walkable_support(blk: dict) -> bool:
    """True if block at Y=48 forms a flat, safe walking floor (top surface == Y+1.0)."""
    n = get(blk, "Name")
    if n in AIR or n in ("minecraft:water", "minecraft:lava"):
        return False
    if n.startswith("zcraft_decorations:") or n == "raidpack:bunker_cable":
        return False
    if n.endswith("_trapdoor"):
        p = get(blk, "Properties", {})
        return get(p, "open", "false") == "false" and get(p, "half", "bottom") == "top"
    if n.endswith("_slab"):
        p = get(blk, "Properties", {})
        return get(p, "type", "bottom") in ("top", "double")
    if "bars" in n or "pane" in n or "fence" in n or "wall" in n:
        return False
    return True


def is_cell_passable(blk: dict) -> bool:
    """True if a player can walk through this air/non-colliding cell (Y=49..51)."""
    n = get(blk, "Name")
    if n in AIR or n == "raidpack:bunker_cable":
        return True
    return False


class HallABEnrichPlan:
    def __init__(self, view: WorldView, geom: ZCraftGeometryDB):
        self.view = view
        self.geom = geom
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.stats: Counter = Counter()
        self.west_open: dict[int, int] = {}
        self.east_open: dict[int, int] = {}
        self._scan_wall_contours()

    def _scan_wall_contours(self):
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            wx = next(
                (
                    x
                    for x in range(ZONE_X0, ZONE_X1 + 1)
                    if self.orig_name((x, 50, z)) in AIR
                    or self.orig_name((x, 50, z)).startswith("zcraft_decorations:")
                ),
                ZONE_X0,
            )
            ex = next(
                (
                    x
                    for x in range(ZONE_X1, ZONE_X0 - 1, -1)
                    if self.orig_name((x, 50, z)) in AIR
                    or self.orig_name((x, 50, z)).startswith("zcraft_decorations:")
                ),
                ZONE_X1,
            )
            self.west_open[z] = wx
            self.east_open[z] = ex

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
        if not in_zone(pos):
            raise ValueError(
                f"Edit strictly outside Hall 4A/4B zone ({ZONE_X0}..{ZONE_X1}, {ZONE_Y0}..{ZONE_Y1}, {ZONE_Z0}..{ZONE_Z1}): {pos}"
            )

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS or full.endswith("_sign") or "hanging_sign" in full:
            raise ValueError(f"Banned block/sign: {full}")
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
        self.edits[pos] = state("minecraft:air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos)
        new_st = state("raidpack:bunker_cable", axis=axis, mount=mount)
        if pos not in self.edits and self.orig_block(pos) == new_st and pos not in self.view.entities:
            return
        self.edits[pos] = new_st
        self.bes.pop(pos, None)
        self.parts[self.part] += 1
        self.stats["cables_placed"] += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        rot_split: bool = False,
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths)
        self.parts[self.part] += 1
        self.stats["frames_placed"] += 1

    def put_iron_bars(self, pos: tuple[int, int, int], n=False, s=False, w=False, e=False):
        self.put_solid(
            pos,
            "iron_bars",
            north="true" if n else "false",
            south="true" if s else "false",
            west="true" if w else "false",
            east="true" if e else "false",
            waterlogged="false",
        )

    def put_glass_pane(self, pos: tuple[int, int, int], material="gray_stained_glass_pane", n=False, s=False, w=False, e=False):
        self.put_solid(
            pos,
            material,
            north="true" if n else "false",
            south="true" if s else "false",
            west="true" if w else "false",
            east="true" if e else "false",
            waterlogged="false",
        )

    def place_decor(
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        allow_tabletop: bool = False,
    ):
        bs_path = f"assets/zcraft_decorations/blockstates/{name}.json"
        if bs_path not in self.geom.jar_names:
            raise ValueError(f"Unknown ZCraft block id: {name}")
        variants = json.loads(self.geom.jar.read(bs_path))["variants"]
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
                below_pos = (pos[0] + dx, pos[1] - 1, pos[2] + dz)
                below = self.cur_name(below_pos)
                if allow_tabletop and below.startswith("zcraft_decorations:") and below != "zcraft_decorations:collision_proxy":
                    continue
                if not is_floor_walkable_support(self.cur_block(below_pos)):
                    raise ValueError(f"No solid floor/table anchor under {name} at {below_pos}: {below}")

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
        self.stats["zcraft_anchors_placed"] += 1

    # =========================================================================
    # 0. CLEANUP: Strip old cluttered props, stray redstone, & non-girder stubs
    # =========================================================================
    def phase_0_prepare_shell(self):
        self.part = "0_prepare_shell"

        # 0A. Clear all existing ZCraft props & proxies inside our strict interior (Y=49..53)
        #     (We will place fresh coherent lights deng_1 & curated industrial/lab groups cleanly.)
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            wx, ex = self.west_open[z], self.east_open[z]
            for x in range(wx, ex + 1):
                for y in range(49, 54):
                    n = self.cur_name((x, y, z))
                    if n.startswith("zcraft_decorations:") or n == "raidpack:bunker_cable":
                        self.put_air((x, y, z))
                        self.stats["old_props_cleared"] += 1

        # 0B. Replace stray redstone_blocks inside our box
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            for x in range(ZONE_X0, ZONE_X1 + 1):
                for y in range(ZONE_Y0, ZONE_Y1 + 1):
                    if self.cur_name((x, y, z)) == "minecraft:redstone_block":
                        mat = "chiseled_quartz_block" if y >= 52 else "stone_bricks"
                        self.put_solid((x, y, z), mat)
                        self.stats["redstone_cleaned"] += 1

        # 0C. Remove freestanding non-girder pillar stubs so our machinery & chamber fit cleanly
        for px, pz in REMOVE_PILLARS:
            for y in range(49, 54):
                if self.cur_name((px, y, pz)) not in AIR:
                    self.put_air((px, y, pz))
            # Restore flat smooth_stone floor under removed pillar
            self.put_solid((px, 48, pz), "smooth_stone")
            # Ensure Y=54 ceiling slab above is solid stone_bricks
            if not is_solid_full_wall(self.cur_name((px, 54, pz))):
                self.put_solid((px, 54, pz), "stone_bricks")
            self.stats["old_stubs_removed"] += 1

        # 0D. Normalize floor inside open hall (Y=48) to clean smooth_stone before laying purposeful zones
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            wx, ex = self.west_open[z], self.east_open[z]
            for x in range(wx, ex + 1):
                if (x, z) in KEEP_PILLARS:
                    continue
                cur = self.cur_name((x, 48, z))
                if cur in ("minecraft:clay", "minecraft:orange_concrete", "minecraft:dirt", "minecraft:cobblestone"):
                    self.put_solid((x, 48, z), "smooth_stone")
                # Ensure Y=54 ceiling over entire open interior is continuous solid stone_bricks
                if not is_solid_full_wall(self.cur_name((x, 54, z))):
                    self.put_solid((x, 54, z), "stone_bricks")

        # 0E. Unify andesite spots on west perimeter wall plinth (Y=49) to magenta_wool (bunker concrete plinth)
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            wall_x = self.west_open[z] - 1
            if ZONE_X0 <= wall_x <= ZONE_X1 and self.cur_name((wall_x, 49, z)) == "minecraft:andesite":
                self.put_solid((wall_x, 49, z), "magenta_wool")

        # 0F. Ensure kept central double column (-5280..-5279, 2407..2408) is clean armored bunker support
        for cx in (-5280, -5279):
            for cz in (2407, 2408):
                self.put_solid((cx, 48, cz), "polished_deepslate")
                self.put_solid((cx, 49, cz), "black_concrete")
                self.put_solid((cx, 50, cz), "gray_wool")
                self.put_solid((cx, 51, cz), "gray_wool")
                self.put_solid((cx, 52, cz), "gray_wool")

    # =========================================================================
    # 1. SUBSTATION 4A (Z=2392..2424)
    # =========================================================================
    def _build_turbine_unit(self, z0: int, running: bool):
        """Build a massive 11x6 turbine-generator unit on X=-5283..-5273, Z=z0..z0+5."""
        # Floor podium pad Y=48 (deepslate_tiles + hazard edge at north/south ends)
        for x in range(-5283, -5272):
            for z in range(z0, z0 + 6):
                if (x, z) in KEEP_PILLARS:
                    continue
                is_edge = x in (-5283, -5273) or z in (z0, z0 + 5)
                self.put_solid((x, 48, z), "emerald_ore" if is_edge and (x + z) % 2 == 0 else "deepslate_tiles")

        # Heavy concrete/deepslate machine base at Y=49 (X=-5282..-5274, Z=z0+1..z0+4)
        for x in range(-5282, -5273):
            for z in range(z0 + 1, z0 + 5):
                if (x, z) in KEEP_PILLARS:
                    continue
                if x in (-5282, -5274) and z in (z0 + 1, z0 + 4):
                    # Corner oil/coolant tanks
                    self.put_solid((x, 49, z), "water_cauldron", level="3")
                elif x in (-5282, -5274):
                    self.put_solid((x, 49, z), "black_concrete")
                elif z in (z0 + 1, z0 + 4):
                    self.put_solid((x, 49, z), "polished_deepslate")
                else:
                    self.put_solid((x, 49, z), "deepslate_tiles")

        # Main cylindrical-profile turbine & generator core at Y=50..51 (X=-5281..-5275, Z=z0+2..z0+3)
        lit_str = "true" if running else "false"
        for z_idx, z in enumerate((z0 + 2, z0 + 3)):
            bf_face = "north" if z_idx == 0 else "south"
            # West turbine firebox / intake housing (X=-5281..-5279)
            for x in (-5281, -5280, -5279):
                self.put_solid((x, 50, z), "blast_furnace", facing=bf_face, lit=lit_str)
                self.put_solid((x, 51, z), "polished_deepslate" if x == -5280 else "deepslate_tiles")
            # Copper stator windings (X=-5278..-5277) — Unit #2 has exposed open copper stator panel on south side!
            for x in (-5278, -5277):
                self.put_solid((x, 50, z), "copper_block" if x == -5278 else "oxidized_copper")
                if not running and z_idx == 1 and x == -5277:
                    # Open inspection bay on Unit #2 showing inner rotor rod
                    self.put_solid((x, 51, z), "lightning_rod", facing="east", powered="false", waterlogged="false")
                else:
                    self.put_solid((x, 51, z), "oxidized_copper" if x == -5278 else "copper_block")
            # East exhaust/collector manifold (X=-5276..-5275)
            self.put_solid((-5276, 50, z), "hopper", enabled="true", facing="down")
            self.put_solid((-5275, 50, z), "polished_deepslate")
            self.put_solid((-5276, 51, z), "anvil", facing="north" if z_idx == 0 else "south")
            self.put_solid((-5275, 51, z), "black_concrete")

        # Heavy iron trapdoor inspection hatches & cooling fins along Y=50 sides (Z=z0+1 and Z=z0+4)
        for x in (-5280, -5278, -5276):
            if (x, z0 + 1) not in KEEP_PILLARS:
                self.put_solid((x, 50, z0 + 1), "iron_trapdoor", facing="north", half="bottom", open="true", waterlogged="false")
            if (x, z0 + 4) not in KEEP_PILLARS:
                # Leave south hatch of Unit #2 folded down open for maintenance story!
                is_open = "false" if (not running and x == -5278) else "true"
                self.put_solid((x, 50, z0 + 4), "iron_trapdoor", facing="south", half="bottom", open=is_open, waterlogged="false")

        # Control levers on west & east end caps (Y=50)
        self.put_solid((-5282, 50, z0 + 2), "lever", face="floor", facing="west", powered="true" if running else "false")
        self.put_solid((-5282, 50, z0 + 3), "lever", face="floor", facing="west", powered="false")
        self.put_solid((-5274, 50, z0 + 2), "anvil", facing="east")
        self.put_solid((-5274, 50, z0 + 3), "hopper", enabled="true", facing="west")

        # High-voltage insulators & top collector piping at Y=52
        self.put_solid((-5275, 52, z0 + 2), "lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5275, 52, z0 + 3), "lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5278, 52, z0 + 2), "iron_trapdoor", facing="north", half="bottom", open="false", waterlogged="false")
        self.put_solid((-5278, 52, z0 + 3), "iron_trapdoor", facing="south", half="bottom", open="false", waterlogged="false")

        # Exhaust stack rising from west turbine section to Y=53 + overhead exhaust duct to west wall at Y=52
        duct_z = z0 + 2
        self.put_solid((-5281, 52, duct_z), "polished_deepslate")
        if duct_z not in GIRDER_ZS:
            self.put_solid((-5281, 53, duct_z), "oxidized_copper")
        # Overhead exhaust pipe running west at Y=52 into wall exhaust vent (keeps Y=49..51 100% clear!)
        w_edge = self.west_open[duct_z]
        for x in range(w_edge, -5281):
            self.put_solid((x, 52, duct_z), "oxidized_copper" if x % 2 == 0 else "polished_deepslate")
        # Vent grille embedded in west wall at Y=52
        if ZONE_X0 <= w_edge - 1 <= ZONE_X1:
            self.put_solid((w_edge - 1, 52, duct_z), "dispenser", facing="east", triggered="false")

        # Protective corner iron_bars railings on outer perimeter (leaving wide access gaps!)
        for rx, rz in [(-5283, z0), (-5273, z0), (-5283, z0 + 5), (-5273, z0 + 5)]:
            if (rx, rz) not in KEEP_PILLARS:
                self.put_iron_bars((rx, 49, rz))
        # East protective rail along X=-5273 (Z=z0+1..z0+4)
        for rz in range(z0 + 1, z0 + 5):
            self.put_iron_bars((-5273, 49, rz), n=(rz > z0 + 1), s=(rz < z0 + 4))

    def phase_1_substation_4a(self):
        self.part = "1_substation_4a"

        # 1A. Two massive turbine-generator units
        self._build_turbine_unit(z0=2396, running=True)   # Unit #1: Z=2396..2401 (Emergency active)
        self._build_turbine_unit(z0=2408, running=False)  # Unit #2: Z=2408..2413 (Under repair)

        # Overhead coolant cross-pipes connecting Unit #1 and Unit #2 at Y=52 (leaving Y=49..51 clear!)
        for px in (-5281, -5276):
            for pz in range(2402, 2408):
                if (px, pz) in KEEP_PILLARS:
                    continue
                self.put_solid((px, 52, pz), "oxidized_copper" if pz % 2 == 0 else "copper_block")

        # 1B. Recessed lit cable-and-oil trench between the turbines (X=-5284..-5273, Z=2403..2406, Y=46..48)
        for x in range(-5284, -5272):
            for z in range(2403, 2407):
                self.put_solid((x, 46, z), "polished_deepslate")
                if z in (2403, 2406):
                    self.put_solid((x, 47, z), "deepslate_tiles")
                    self.put_solid((x, 48, z), "polished_deepslate")
                else:
                    # Inside trench Y=47: copper pipe, warm amber glow, dark oil/cable bed
                    if x in (-5283, -5279, -5275) and z == 2405:
                        self.put_solid((x, 47, z), "shroomlight")
                    elif z == 2404:
                        self.put_solid((x, 47, z), "oxidized_copper" if x % 2 == 0 else "copper_block")
                    else:
                        self.put_solid((x, 47, z), "black_concrete")

                    # Flush walking surface Y=48: two 2-wide concrete bridges + grating/trapdoors
                    if x in (-5282, -5281, -5275, -5274):
                        self.put_solid((x, 48, z), "smooth_stone")
                    elif z == 2405 and x in (-5283, -5279, -5277, -5273):
                        self.put_solid(
                            (x, 48, z),
                            "iron_trapdoor",
                            facing="south",
                            half="top",
                            open="false",
                            waterlogged="false",
                        )
                    else:
                        self.put_solid((x, 48, z), "orange_concrete")

        # 1C. High-Voltage Transformer Cage (SW 4A: X=west_open..(-5288), Z=2413..2420)
        for z in range(2413, 2421):
            wx = self.west_open[z]
            for x in range(wx, -5287):
                is_border = x == -5288 or z in (2413, 2420)
                self.put_solid((x, 48, z), "emerald_ore" if is_border and (x + z) % 2 == 0 else "polished_deepslate")

        # Cage walls & steel corner posts (Y=49..52), with clean 2x3 doorway at X=-5288, Z=2416..2417!
        for z in range(2413, 2421):
            if z in (2413, 2420):
                # Corner steel columns at east edge
                for y in range(49, 53):
                    self.put_solid((-5288, y, z), "black_concrete")
                # North & South cage fences from west wall to X=-5289
                wx = self.west_open[z]
                for x in range(wx, -5288):
                    for y in (49, 50, 51):
                        self.put_iron_bars((x, y, z), w=True, e=True)
                    self.put_solid((x, 52, z), "black_concrete")
            else:
                # East cage fence on X=-5288; leave Z=2416..2417 Y=49..51 open as 2x3 maintenance entrance!
                if z in (2416, 2417):
                    self.put_solid((-5288, 52, z), "black_concrete")
                else:
                    for y in (49, 50, 51):
                        self.put_iron_bars(
                            (-5288, y, z),
                            n=(z not in (2418,)),
                            s=(z not in (2415,)),
                        )
                    self.put_solid((-5288, 52, z), "black_concrete")

        # Massive 3-phase Transformer Core inside cage (X=-5293..-5291, Z=2415..2418)
        # Leaves 2-block-wide service walkway at X=-5290..-5289 inside the cage!
        for x in (-5293, -5292, -5291):
            for z in range(2415, 2419):
                if x < self.west_open[z]:
                    continue
                if x == -5291 and z in (2415, 2418):
                    self.put_solid((x, 49, z), "anvil", facing="east")
                    self.put_iron_bars((x, 50, z), w=True)
                elif x == -5292:
                    self.put_solid((x, 49, z), "deepslate_tiles")
                    self.put_solid((x, 50, z), "copper_block" if z in (2415, 2417) else "oxidized_copper")
                    self.put_solid((x, 51, z), "oxidized_copper" if z in (2415, 2417) else "copper_block")
                    if z in (2415, 2416, 2418):
                        self.put_solid((x, 52, z), "lightning_rod", facing="up", powered="false", waterlogged="false")
                else:
                    self.put_solid((x, 49, z), "polished_deepslate")
                    self.put_solid((x, 50, z), "black_concrete")
                    self.put_solid((x, 51, z), "polished_deepslate")
        # Emergency warm/red glow inside transformer cage
        self.put_solid((-5293, 52, 2417), "shroomlight")
        self.put_solid((-5291, 51, 2416), "redstone_wall_torch", facing="east", lit="true")
        # Warning beacon perched on floor corner inside cage entrance
        self.place_decor("sfz_jingdeng", (-5289, 49, 2414), "east")

        # 1D. Mechanic's Repair Station (NW 4A along west wall Z=2395..2410)
        # Wall toolboard embedded in west wall at Z=2403..2404
        for wz in (2403, 2404):
            wall_x = self.west_open[wz] - 1
            if ZONE_X0 <= wall_x <= ZONE_X1:
                self.put_solid((wall_x, 50, wz), "crafting_table")
        # Coherent oil/grease work floor patches under workbench & oil drums
        for fx, fz in [(-5289, 2398), (-5289, 2399), (-5289, 2400), (-5291, 2403), (-5291, 2404), (-5292, 2409), (-5292, 2410)]:
            self.put_solid((fx, 48, fz), "clay")

        # Workbench with vise flush to west wall X=-5290 (Z=2398..2400)
        self.place_decor("sfz_lantugongjutai", (-5289, 49, 2399), "south")
        # Red mechanics tool cabinet flush to west wall X=-5292 (under toolboard Z=2403..2404)
        self.place_decor("wu_zi_xiang_3", (-5291, 49, 2403), "east")
        # Portable tool case & spare parts stack right next to workbench/tool chest
        self.place_decor("sfz_gongjuxiang", (-5290, 49, 2401), "east")
        self.place_decor("sfz_duidiepeijianxiang", (-5290, 49, 2405), "east")
        # Stepladder folded/standing beside maintenance wall (Z=2406..2408, X=-5292)
        self.place_decor("ti_zi_1", (-5292, 49, 2407), "east")
        # Oil drums, red fuel canister & battery along Z=2409..2411
        self.place_decor("sfz_youtong", (-5292, 49, 2409), "east")
        self.place_decor("sfz_dishangdeqiyoutong", (-5293, 49, 2410), "east")
        self.place_decor("sfz_dianping", (-5293, 49, 2411), "east")
        # Spare steel pipes flush to north-west wall (Z=2394..2396)
        self.place_decor("sfz_gangguandui", (-5288, 49, 2395), "east")
        # Maintenance scene south of Unit #2 (Z=2415..2416, X=-5281..-5276) — open turbine repair!
        for fx, fz in [(-5279, 2414), (-5278, 2414), (-5278, 2415), (-5277, 2415)]:
            self.put_solid((fx, 48, fz), "clay")
        self.place_decor("sfz_gongjuxiang", (-5279, 49, 2415), "north")
        self.place_decor("sfz_peijianxiang", (-5277, 49, 2415), "north")
        self.place_decor("sfz_dianping", (-5281, 49, 2415), "north")
        # Coherent workshop debris & floor litter along west wall & Unit #2 repair spot
        self.place_decor("sfz_lajidai", (-5288, 49, 2397), "east")
        self.place_decor("sfz_laji_4", (-5290, 49, 2402), "east")
        self.place_decor("sfz_shuipinglaji", (-5291, 49, 2404), "east")
        self.place_decor("sfz_laji_5", (-5276, 49, 2415), "south")

        # 1E. Dividing Bulkhead 4A <-> 4B along Z=2424 (monolithic up to Y=54 ceiling slab!)
        #     Leaves 6-block west passage (X=-5297..-5292), 5-block central portal (X=-5284..-5280),
        #     and 7-block east main passage (X=-5272..-5266)!
        for x in range(-5291, -5272):
            if -5284 <= x <= -5280:
                # Central 5-block armored portal: Y=49..51 clear, Y=48 hazard threshold,
                # Y=53 solid black_concrete header to ceiling, Y=52 FramedBlocks chamfered lintel!
                self.put_solid((x, 48, 2424), "emerald_ore" if x % 2 == 0 else "polished_deepslate")
                self.put_solid((x, 53, 2424), "black_concrete")
                if x == -5284:
                    self.put_frame((x, 52, 2424), "black_concrete", "down", (16, 16, 8, 8))
                elif x == -5280:
                    self.put_frame((x, 52, 2424), "black_concrete", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 52, 2424), "black_concrete", "down", (8, 8, 8, 8))
            else:
                is_post = x in (-5291, -5285, -5279, -5273)
                is_win = x in (-5289, -5288, -5287, -5277, -5276, -5275)
                self.put_solid((x, 48, 2424), "polished_deepslate")
                if is_post:
                    for y in range(49, 54):
                        self.put_solid((x, y, 2424), "black_concrete")
                elif is_win:
                    self.put_solid((x, 49, 2424), "magenta_wool")
                    self.put_solid((x, 50, 2424), "gray_stained_glass")
                    self.put_solid((x, 51, 2424), "gray_stained_glass")
                    self.put_solid((x, 52, 2424), "chiseled_quartz_block")
                    self.put_solid((x, 53, 2424), "chiseled_quartz_block")
                else:
                    self.put_solid((x, 49, 2424), "magenta_wool")
                    self.put_solid((x, 50, 2424), "stone_bricks")
                    self.put_solid((x, 51, 2424), "stone_bricks")
                    self.put_solid((x, 52, 2424), "chiseled_quartz_block")
                    self.put_solid((x, 53, 2424), "chiseled_quartz_block")
        # Smooth FramedBlocks haunches where existing Y=53 girder meets the bulkhead ends (0/16 step!)
        self.put_frame((-5292, 53, 2424), "chiseled_quartz_block", "down", (8, 8, 16, 16))
        self.put_frame((-5272, 53, 2424), "chiseled_quartz_block", "down", (16, 16, 8, 8))

        # Continuous >=7-block raidpack:bunker_cable runs along north face of bulkhead (Y=52, Z=2423)
        # (Mounted at Y=52 on solid chiseled_quartz_block/black_concrete header — completely above cabinets!)
        for x in range(-5291, -5284):
            self.put_cable((x, 52, 2423), axis="x", mount="wall_south")
        for x in range(-5279, -5272):
            self.put_cable((x, 52, 2423), axis="x", mount="wall_south")

        # Switchgear banks flush against north face of bulkhead (Z=2423, facing north toward turbines!)
        self.place_decor("dian_xiang_5", (-5290, 49, 2423), "north")
        self.place_decor("dian_xiang_1", (-5286, 49, 2423), "north")
        self.place_decor("dian_xiang_6", (-5276, 49, 2423), "north")
        self.place_decor("sfz_laji_3", (-5273, 49, 2423), "north")

    # =========================================================================
    # 2. CENTRAL TEST & DISPATCH HALL 4B (Z=2425..2462)
    # =========================================================================
    def phase_2_dispatch_cabin_4b(self):
        self.part = "2_dispatch_cabin_4b"

        # Glazed Dispatch Cabin: Z=2430..2443, X=west_open[z]..-5293
        # Integrates structural pillar (-5293, 2432) seamlessly into its east wall!
        for z in range(2430, 2444):
            wx = self.west_open[z]
            for x in range(wx, -5292):
                # Clean concrete-tile dispatch floor inside
                is_wall = z in (2430, 2443) or x == -5293
                self.put_solid((x, 48, z), "polished_deepslate" if is_wall else "polished_andesite")

        # East panoramic observation wall (X=-5293, Z=2430..2443) sealed monolithically to Y=54 ceiling!
        for z in range(2430, 2444):
            if z in (2430, 2432, 2437, 2443):
                for y in range(49, 54):
                    self.put_solid((-5293, y, z), "black_concrete" if y == 49 else "gray_wool")
            elif z in (2433, 2434, 2435, 2436, 2438, 2439, 2440, 2441):
                self.put_solid((-5293, 49, z), "magenta_wool")
                self.put_solid((-5293, 50, z), "gray_stained_glass")
                self.put_solid((-5293, 51, z), "gray_stained_glass")
                self.put_solid((-5293, 52, z), "chiseled_quartz_block")
                self.put_solid((-5293, 53, z), "chiseled_quartz_block")
            else:
                self.put_solid((-5293, 49, z), "magenta_wool")
                self.put_solid((-5293, 50, z), "stone_bricks")
                self.put_solid((-5293, 51, z), "stone_bricks")
                self.put_solid((-5293, 52, z), "chiseled_quartz_block")
                self.put_solid((-5293, 53, z), "chiseled_quartz_block")

        # North & South cabin walls (Z=2430 & Z=2443) sealed to Y=54 ceiling with clean 3x3 doorways at X=-5297..-5295!
        for wz in (2430, 2443):
            wx = self.west_open[wz]
            for x in range(wx, -5293):
                if -5297 <= x <= -5295:
                    # 3-block wide, 3-block high doorway (Y=49..51 clear!)
                    self.put_solid((x, 48, wz), "smooth_stone")
                    self.put_solid((x, 52, wz), "black_concrete")
                    self.put_solid((x, 53, wz), "chiseled_quartz_block")
                elif x in (-5298, -5294):
                    for y in range(49, 54):
                        self.put_solid((x, y, wz), "black_concrete" if y <= 52 else "chiseled_quartz_block")
                else:
                    self.put_solid((x, 49, wz), "magenta_wool")
                    self.put_solid((x, 50, wz), "stone_bricks")
                    self.put_solid((x, 51, wz), "stone_bricks")
                    self.put_solid((x, 52, wz), "chiseled_quartz_block")
                    self.put_solid((x, 53, wz), "chiseled_quartz_block")

        # Smooth FramedBlocks haunches where Y=53 girders (Z=2432, Z=2440) meet the cabin's east wall X=-5293
        for gz in (2432, 2440):
            self.put_frame((-5292, 53, gz), "chiseled_quartz_block", "down", (16, 16, 8, 8))
            self.put_frame((-5294, 53, gz), "chiseled_quartz_block", "down", (8, 8, 16, 16))

        # Recessed concrete safe niche pilasters in SW corner of cabin
        for y in range(49, 53):
            self.put_solid((-5302, y, 2438), "gray_wool")
            self.put_solid((-5303, y, 2442), "gray_wool")

        # Continuous 12-block cable run on exterior east header of Dispatch Cabin (X=-5292, Y=52, Z=2431..2442)
        for z in range(2431, 2443):
            self.put_cable((-5292, 52, z), axis="z", mount="wall_west")

        # Continuous 6-block cable run on exterior south wall of Dispatch Cabin (Z=2444, Y=51, X=-5303..-5298)
        for x in range(-5303, -5297):
            self.put_cable((x, 51, 2444), axis="x", mount="wall_north")

        # Interior Dispatch Consoles facing WEST (so seated operator at X=-5295 faces EAST through window!)
        # Tabletop props sit STRICTLY on real desk anchor blocks (NEVER on collision_proxy!).
        # Post #1 (North — intact monitoring & radio station)
        self.place_decor("sfz_zmzhuozi", (-5294, 49, 2433), "west")
        self.place_decor("bi_ji_ben", (-5294, 50, 2433), "west", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5295, 49, 2433), "east")
        self.place_decor("sfz_zhuozi", (-5294, 49, 2436), "west")
        self.place_decor("sfz_laoshishouyinji", (-5294, 50, 2436), "west", allow_tabletop=True)

        # Post #2 (South — hastily abandoned shift during breach!)
        self.place_decor("dian_nao_zhuo", (-5294, 49, 2439), "west")
        # Overturned chair right in front of the PC desk (facing east into desk -> passes chair audit!)
        self.place_decor("sfz_daoxiadehongdengzi", (-5295, 49, 2439), "east")
        # Dropped briefcase & scattered shift logs trailing toward the south exit
        self.place_decor("sfz_gongwenbao", (-5296, 49, 2439), "south")
        self.place_decor("sfz_wenjian_33", (-5296, 49, 2440), "south")
        self.place_decor("sfz_wenjian_36", (-5295, 49, 2441), "east")

        # West-wall archive & recessed safe niche (facing east into cabin)
        # Z=2431..2433 has west_open=-5300 -> wide filing cabinet zi_liao_gui_2 flush at X=-5300
        self.place_decor("zi_liao_gui_2", (-5300, 49, 2432), "east")
        # Z=2435..2437 has west_open=-5301 -> tall cabinet + low cabinet + trash bin
        self.place_decor("sfz_wenjiangui", (-5301, 49, 2435), "east")
        self.place_decor("sfz_xiaowenjiangui", (-5301, 49, 2436), "east")
        self.place_decor("sfz_lajitong", (-5301, 49, 2437), "east")
        self.place_decor("sfz_laji_4", (-5300, 49, 2437), "east")
        # Safe inside SW concrete niche (Z=2439..2441 has west_open=-5302..-5303)
        self.place_decor("sfz_baoxiangui", (-5302, 49, 2440), "east")
        self.place_decor("sfz_wenjian_34", (-5301, 49, 2441), "east")
        self.place_decor("sfz_shuipinglaji", (-5300, 49, 2434), "south")

    def phase_3_containment_chamber_4b(self):
        self.part = "3_containment_chamber_4b"

        # Central Containment / Test Chamber: X=-5287..-5275, Z=2431..2443 (center -5281, 2437)
        cx, cz = -5281, 2437

        # 3A. Flush hazard warning border around exterior perimeter (Y=48, X=-5288..-5274, Z=2430..2444)
        for x in range(-5288, -5273):
            for z in (2430, 2444):
                self.put_solid((x, 48, z), "emerald_ore" if (x + z) % 2 == 0 else "polished_deepslate")
        for z in range(2431, 2444):
            for x in (-5288, -5274):
                self.put_solid((x, 48, z), "emerald_ore" if (x + z) % 2 == 0 else "polished_deepslate")

        # 3B. Chamber walls & chamfered armored steel corners — sealed monolithically up to Y=54 ceiling!
        chamfer_solid = set()
        for sx in (-1, 1):
            for sz in (-1, 1):
                chamfer_solid.add((cx + 6 * sx, cz + 6 * sz))
                chamfer_solid.add((cx + 5 * sx, cz + 6 * sz))
                chamfer_solid.add((cx + 6 * sx, cz + 5 * sz))

        for x in range(-5287, -5274):
            for z in range(2431, 2444):
                on_perim = x in (-5287, -5275) or z in (2431, 2443)
                if not on_perim:
                    continue
                self.put_solid((x, 48, z), "polished_deepslate")
                self.put_solid((x, 53, z), "black_concrete")

                # Chamfered outer corner pillars
                if abs(x - cx) == 6 and abs(z - cz) == 6:
                    for y in range(49, 54):
                        self.put_solid((x, y, z), "black_concrete")
                    continue

                if (x, z) in chamfer_solid:
                    for y in range(49, 54):
                        self.put_solid((x, y, z), "black_concrete" if y in (49, 52, 53) else "gray_wool")
                    continue

                # South service entrance: Z=2443, X=-5282..-5280 (3-wide x 3-high clear!)
                if z == 2443 and -5282 <= x <= -5280:
                    self.put_solid((x, 48, z), "orange_concrete")
                    self.put_solid((x, 52, z), "black_concrete")
                    continue
                if z == 2443 and x in (-5283, -5279):
                    for y in range(49, 54):
                        self.put_solid((x, y, z), "black_concrete")
                    continue

                # BREACHED EAST BAY (Story of Accident Without Words!): X=-5275, Z=2436..2438
                if x == -5275 and 2436 <= z <= 2438:
                    if z == 2437:
                        self.put_solid((x, 49, z), "cracked_stone_bricks")
                        self.put_air((x, 50, z))
                        self.put_air((x, 51, z))
                    else:
                        self.put_solid((x, 49, z), "polished_deepslate")
                        self.put_air((x, 50, z))
                        self.put_glass_pane(
                            (x, 51, z),
                            "gray_stained_glass_pane",
                            n=(z == 2436),
                            s=(z == 2438),
                        )
                    self.put_solid((x, 52, z), "black_concrete")
                    continue

                # Standard armored observation wall bay (parapet Y=49, gray glass Y=50..51, steel header Y=52..53)
                if (x in (-5287, -5275) and z == cz) or (z == 2431 and x == cx):
                    self.put_solid((x, 49, z), "black_concrete")
                    self.put_iron_bars((x, 50, z), n=(x in (-5287, -5275)), s=(x in (-5287, -5275)), w=(z == 2431), e=(z == 2431))
                    self.put_iron_bars((x, 51, z), n=(x in (-5287, -5275)), s=(x in (-5287, -5275)), w=(z == 2431), e=(z == 2431))
                    self.put_solid((x, 52, z), "black_concrete")
                else:
                    self.put_solid((x, 49, z), "polished_deepslate")
                    self.put_solid((x, 50, z), "gray_stained_glass")
                    self.put_solid((x, 51, z), "gray_stained_glass")
                    self.put_solid((x, 52, z), "black_concrete")

        # Smooth FramedBlocks haunches where Y=53 girders (Z=2432, Z=2440) meet chamber walls X=-5287 & X=-5275
        for gz in (2432, 2440):
            self.put_frame((-5288, 53, gz), "chiseled_quartz_block", "down", (8, 8, 16, 16))
            self.put_frame((-5286, 53, gz), "chiseled_quartz_block", "down", (16, 16, 8, 8))
            self.put_frame((-5276, 53, gz), "chiseled_quartz_block", "down", (8, 8, 16, 16))
            self.put_frame((-5274, 53, gz), "chiseled_quartz_block", "down", (16, 16, 8, 8))

        # 3C. Interior Service Walkway (ring X=-5286..-5276, Z=2432..2442) + Recessed Lit Cooling Basin (7x7: X=-5284..-5278, Z=2434..2440)
        for x in range(-5286, -5275):
            for z in range(2432, 2443):
                dx, dz = abs(x - cx), abs(z - cz)
                if dx <= 3 and dz <= 3:
                    # Deep cooling basin (Y=46 dark_prismarine, Y=47 water + 8 sea_lanterns, Y=48 glowing cyan glass + trapdoors)
                    self.put_solid((x, 46, z), "dark_prismarine")
                    is_lantern = (dx == 2 and dz == 0) or (dx == 0 and dz == 2) or (dx == 2 and dz == 2)
                    if is_lantern:
                        self.put_solid((x, 47, z), "sea_lantern")
                    elif dx == 3 or dz == 3:
                        self.put_solid((x, 47, z), "dark_prismarine")
                    else:
                        self.put_solid((x, 47, z), "water", level="0")

                    # Walking surface Y=48 over basin
                    if dx <= 2 and dz <= 2:
                        self.put_solid((x, 48, z), "cyan_stained_glass")
                    else:
                        # Perimeter of basin: top-mounted iron_trapdoor grating flush with floor
                        self.put_solid(
                            (x, 48, z),
                            "iron_trapdoor",
                            facing="south",
                            half="top",
                            open="false",
                            waterlogged="false",
                        )
                else:
                    # Outer service walkway inside chamber (flush Y=48)
                    self.put_solid((x, 46, z), "polished_deepslate")
                    self.put_solid((x, 47, z), "dark_prismarine")
                    self.put_solid((x, 48, z), "orange_concrete" if (dx == 4 or dz == 4) else "polished_deepslate")

        # 3D. Experimental Core Column at center (-5281, 2437), 3x3 footprint X=-5282..-5280, Z=2436..2438
        # Base & intake hoppers at Y=48..49
        for x in range(cx - 1, cx + 2):
            for z in range(cz - 1, cz + 2):
                dx, dz = abs(x - cx), abs(z - cz)
                self.put_solid((x, 47, z), "polished_deepslate")
                if dx == 0 and dz == 0:
                    # Luminous plasma/anomalous core column!
                    self.put_solid((x, 48, z), "sea_lantern")
                    self.put_solid((x, 49, z), "sea_lantern")
                    self.put_solid((x, 50, z), "end_rod", facing="up")
                    self.put_solid((x, 51, z), "end_rod", facing="down")
                    self.put_solid((x, 52, z), "sea_lantern")
                    self.put_solid((x, 53, z), "copper_block")
                elif dx + dz == 1:
                    # Cardinal glass containment cylinder + copper collars + intake hoppers
                    self.put_solid((x, 48, z), "copper_block")
                    self.put_solid((x, 49, z), "hopper", enabled="true", facing="down")
                    self.put_solid((x, 50, z), "light_blue_stained_glass")
                    self.put_solid((x, 51, z), "light_blue_stained_glass")
                    self.put_solid((x, 52, z), "oxidized_copper")
                    self.put_solid((x, 53, z), "polished_deepslate")
                else:
                    # 4 Diagonal structural ribs (anvil + iron_bars + lightning_rod insulators)
                    self.put_solid((x, 48, z), "polished_deepslate")
                    self.put_solid((x, 49, z), "anvil", facing="north" if z < cz else "south")
                    self.put_iron_bars((x, 50, z))
                    self.put_iron_bars((x, 51, z))
                    self.put_solid((x, 52, z), "copper_block")
                    self.put_solid((x, 53, z), "lightning_rod", facing="down", powered="false", waterlogged="false")

        # 4 Overhead feed/cooling conduits radiating from core top (Y=52) to chamber walls (leaves Y=49..51 completely clear!)
        for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            for step in range(2, 6):
                px, pz = cx + dx * step, cz + dz * step
                self.put_solid((px, 52, pz), "oxidized_copper" if step % 2 == 0 else "copper_block")

        # 3E. Breach & Radiation Spill Props (inside & right outside breached east bay X=-5275, Z=2436..2438)
        # Damp contamination spill floor stain under breached barrels
        for fx, fz in [(-5274, 2436), (-5274, 2437), (-5274, 2438), (-5273, 2437), (-5273, 2438)]:
            self.put_solid((fx, 48, fz), "mossy_cobblestone" if fz == 2437 else "clay")
        # Displaced yellow radiation barrels inside chamber & outside breach
        self.place_decor("sfz_fushetong", (-5276, 49, 2435), "west")
        self.place_decor("sfz_fushetonglan", (-5276, 49, 2439), "west")
        self.place_decor("sfz_fushetong", (-5274, 49, 2436), "east")
        self.place_decor("sfz_fushetong", (-5274, 49, 2438), "south")
        # Shattered debris & emergency warning beacon by breach
        self.place_decor("sfz_dishangsanluodezhuantou", (-5273, 49, 2437), "east")
        self.place_decor("sfz_jingdeng", (-5274, 49, 2435), "east")
        self.place_decor("sfz_laji_3", (-5273, 49, 2439), "east")

        # 3F. Monitoring Instrument Racks stationed around the Containment Chamber
        # North observation front (Z=2430, backed against chamber parapet Z=2431, facing north into vestibule!)
        self.place_decor("yao_xiang_2", (-5285, 49, 2430), "north")
        self.place_decor("yao_xiang_4", (-5281, 49, 2430), "north")
        self.place_decor("yao_xiang_3", (-5277, 49, 2430), "north")
        # West gallery monitoring racks (X=-5288, flanking the central sightline Z=2435..2439 kept 100% open!)
        self.place_decor("yao_xiang_2", (-5288, 49, 2434), "west")
        self.place_decor("yao_xiang_3", (-5288, 49, 2440), "west")

    def phase_4_south_trench_and_monitoring_4b(self):
        self.part = "4_south_trench_and_4b"

        # 4A. Technical Inspection Trench across South 4B (X=-5298..-5274, Z=2446..2447, Y=46..48)
        for x in range(-5298, -5273):
            for z in (2446, 2447):
                self.put_solid((x, 46, z), "polished_deepslate")
                if x in (-5298, -5274):
                    self.put_solid((x, 47, z), "deepslate_tiles")
                    self.put_solid((x, 48, z), "polished_deepslate")
                    continue
                # Interior conduits & warm inspection glow at Y=47
                if z == 2446:
                    self.put_solid((x, 47, z), "oxidized_copper" if x % 2 == 0 else "iron_block")
                else:
                    if x in (-5295, -5291, -5286, -5281, -5277):
                        self.put_solid((x, 47, z), "shroomlight")
                    else:
                        self.put_solid((x, 47, z), "black_concrete")
                # Flush grating & bridges aligned with Dispatch & Chamber exits!
                if x in (-5297, -5296, -5295, -5282, -5281, -5280):
                    self.put_solid((x, 48, z), "smooth_stone")
                elif z == 2447 and x in (-5291, -5286, -5277):
                    self.put_solid(
                        (x, 48, z),
                        "iron_trapdoor",
                        facing="south",
                        half="top",
                        open="false",
                        waterlogged="false",
                    )
                else:
                    self.put_solid((x, 48, z), "orange_concrete")

        # 4B. Southern Monitoring & Switchgear Partition (Z=2453, X=-5297..-5283, 15 blocks wide)
        #     Leaves huge 9-block west passage & 13-block east passage toward Warehouse 4C!
        for x in range(-5297, -5282):
            self.put_solid((x, 48, 2453), "polished_deepslate")
            if x in (-5297, -5293, -5287, -5283):
                for y in range(49, 53):
                    self.put_solid((x, y, 2453), "black_concrete")
            elif -5292 <= x <= -5288:
                # Central grated observation window through partition
                self.put_solid((x, 49, 2453), "magenta_wool")
                self.put_solid((x, 50, 2453), "gray_stained_glass")
                self.put_solid((x, 51, 2453), "gray_stained_glass")
                self.put_solid((x, 52, 2453), "chiseled_quartz_block")
            else:
                self.put_solid((x, 49, 2453), "magenta_wool")
                self.put_solid((x, 50, 2453), "stone_bricks")
                self.put_solid((x, 51, 2453), "stone_bricks")
                self.put_solid((x, 52, 2453), "chiseled_quartz_block")

        # Continuous 13-block horizontal cable trunk along north face of partition (Z=2452, Y=52, X=-5296..-5284)
        for x in range(-5296, -5283):
            self.put_cable((x, 52, 2452), axis="x", mount="wall_south")

        # Continuous 7-block overhead ceiling cable tray on Y=53 between girders Z=2448 and Z=2456!
        # Mounted directly under solid stone_bricks Y=54, spanning cleanly from girder to girder!
        for z in range(2449, 2456):
            self.put_cable((-5289, 53, z), axis="z", mount="ceiling")
        # Second parallel 7-block ceiling tray in 4A between girders Z=2416 and Z=2424!
        for z in range(2417, 2424):
            self.put_cable((-5282, 53, z), axis="z", mount="ceiling")

        # North face of partition (Z=2452, facing north toward trench & chamber): switchgear + analyzer console
        self.place_decor("dian_xiang_6", (-5295, 49, 2452), "north")
        self.place_decor("yao_xiang_1", (-5290, 49, 2452), "north")
        self.place_decor("dian_xiang_6", (-5285, 49, 2452), "north")

        # South face of partition (Z=2454, facing south toward Warehouse 4C transition zone)
        self.place_decor("sfz_tiejiazi", (-5295, 49, 2454), "south")
        self.place_decor("sfz_cangkuxiangzi", (-5290, 49, 2454), "south")
        self.place_decor("sfz_gongjuxiang", (-5286, 49, 2454), "south")
        self.place_decor("sfz_lajidai", (-5284, 49, 2454), "south")

        # 4C. SW & SE Wall-Backed Technical Alcoves (keeping main corridors wide & clear!)
        # West wall Z=2448..2458 (west_open = -5305 at 2448..2450, -5306 at 2451..2453, -5307 at 2454..2457)
        self.place_decor("yao_xiang_4", (-5305, 49, 2449), "east")
        self.place_decor("sfz_wenjiangui", (-5306, 49, 2452), "east")
        self.place_decor("shui_guan_1", (-5307, 49, 2456), "north")
        self.place_decor("sfz_laji_4", (-5306, 49, 2454), "east")
        self.place_decor("sfz_shuipinglaji", (-5307, 49, 2458), "east")

        # East wall Z=2448..2458 (east_open = -5267 at 2448..2449, -5268 at 2450..2452, -5269 at 2453..2455, -5270 at 2456..2457)
        self.place_decor("dian_xiang_5", (-5268, 49, 2451), "west")
        self.place_decor("yao_xiang_3", (-5269, 49, 2454), "west")
        self.place_decor("sfz_gongjuxiang", (-5270, 49, 2456), "west")
        self.place_decor("sfz_lajidai", (-5270, 49, 2457), "west")
        self.place_decor("sfz_laji_5", (-5269, 49, 2453), "west")

    def phase_5_ceiling_lighting(self):
        self.part = "5_ceiling_lighting"

        # Place clean industrial ceiling fixtures deng_1 on Y=53 strictly off girder Zs and under solid Y=54
        light_spots = [
            # 4A Substation main aisles & repair bay
            (-5284, 2394), (-5272, 2394),
            (-5287, 2399), (-5269, 2399),
            (-5286, 2405), (-5270, 2405),
            (-5286, 2411), (-5270, 2411),
            (-5285, 2418), (-5271, 2418),
            (-5293, 2422), (-5278, 2422), (-5269, 2422),
            # 4B North vestibule
            (-5295, 2427), (-5282, 2427), (-5270, 2427),
            # 4B Dispatch Cabin interior (warm/focused operational lighting)
            (-5297, 2434), (-5297, 2439),
            # 4B Galleries flanking Containment Chamber
            (-5290, 2434), (-5290, 2441),
            (-5270, 2435), (-5270, 2441),
            # 4B South inspection trench & pre-4C buffer
            (-5298, 2446), (-5284, 2446), (-5272, 2446),
            (-5302, 2451), (-5276, 2451),
            (-5303, 2458), (-5289, 2458), (-5276, 2458),
            (-5295, 2461), (-5282, 2461),
        ]
        for lx, lz in light_spots:
            if lz in GIRDER_ZS:
                continue
            pos = (lx, 53, lz)
            if self.cur_name(pos) in AIR and is_solid_full_wall(self.cur_name((lx, 54, lz))):
                self.place_decor("deng_1", pos, "east")
                self.stats["lights_placed"] += 1

    def build(self):
        self.phase_0_prepare_shell()
        self.phase_1_substation_4a()
        self.phase_2_dispatch_cabin_4b()
        self.phase_3_containment_chamber_4b()
        self.phase_4_south_trench_and_monitoring_4b()
        self.phase_5_ceiling_lighting()
        return self


class _PlanWorldAdapter:
    """Adapter exposing HallABEnrichPlan with WorldView interface (.block / .entities)."""

    def __init__(self, plan: HallABEnrichPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


class _PlanEntitiesView:
    def __init__(self, plan: HallABEnrichPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "PLAN") -> dict:
    is_plan = isinstance(view_or_plan, HallABEnrichPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan
    cache = load_shape_cache()

    def bblock(pos):
        return adapter.block(pos)

    def bname(pos):
        return get(adapter.block(pos), "Name")

    def bprops(pos):
        return get(adapter.block(pos), "Properties", {})

    def bbe(pos):
        return adapter.entities.get(pos)

    report: dict[str, object] = {}

    # 1. Strict 3D bounding box assert (if plan)
    if is_plan:
        out_edits = [p for p in view_or_plan.edits if not in_zone(p)]
        out_bes = [p for p in view_or_plan.bes if not in_zone(p)]
        assert not out_edits, f"[{label}] Edits outside strict 3D zone: {out_edits[:10]}"
        assert not out_bes, f"[{label}] BlockEntities outside strict 3D zone: {out_bes[:10]}"
        report["strict_3d_bounds"] = f"PASS (0 outside X={ZONE_X0}..{ZONE_X1}, Z={ZONE_Z0}..{ZONE_Z1}, Y={ZONE_Y0}..{ZONE_Y1})"

    # 2. Zero signs, zero banned materials, zero stray redstone_blocks
    bad_blocks = []
    cable_cells: set[tuple[int, int, int]] = set()
    props: list[tuple[int, int, int, str, str]] = []
    proxies: dict[tuple[int, int, int], dict | None] = {}

    for z in range(ZONE_Z0, ZONE_Z1 + 1):
        for x in range(ZONE_X0, ZONE_X1 + 1):
            for y in range(ZONE_Y0, ZONE_Y1 + 1):
                n = bname((x, y, z))
                if n.endswith("_sign") or "hanging_sign" in n or n in BANNED_MATERIALS or n == "minecraft:redstone_block":
                    bad_blocks.append(((x, y, z), n))
                if n == "raidpack:bunker_cable":
                    cable_cells.add((x, y, z))
                elif n == "zcraft_decorations:collision_proxy":
                    proxies[(x, y, z)] = bbe((x, y, z))
                elif n.startswith("zcraft_decorations:"):
                    pid = n.split(":", 1)[1]
                    fac = get(bprops((x, y, z)), "facing", "north")
                    props.append((x, y, z, pid, fac))

    assert not bad_blocks, f"[{label}] Banned/sign/redstone blocks found: {bad_blocks[:10]}"
    report["zero_signs_and_banned"] = "PASS (0 signs, 0 coal_block, 0 barrel, 0 redstone_block)"

    # 3. Cable continuity (>=5 blocks per connected run) & physical mount support
    visited_cables: set[tuple[int, int, int]] = set()
    short_runs = []
    detached_cables = []
    run_lengths = []
    mount_offset = {
        "wall_north": (0, 0, -1),
        "wall_south": (0, 0, 1),
        "wall_west": (-1, 0, 0),
        "wall_east": (1, 0, 0),
        "ceiling": (0, 1, 0),
    }
    for cpos in sorted(cable_cells):
        m = get(bprops(cpos), "mount", "")
        off = mount_offset.get(m)
        if not off or not is_solid_full_wall(bname((cpos[0] + off[0], cpos[1] + off[1], cpos[2] + off[2]))):
            detached_cables.append((cpos, m, bname((cpos[0] + off[0], cpos[1] + off[1], cpos[2] + off[2])) if off else "bad_mount"))
        if cpos in visited_cables:
            continue
        comp = []
        dq = deque([cpos])
        visited_cables.add(cpos)
        while dq:
            u = dq.popleft()
            comp.append(u)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                v = (u[0] + dx, u[1] + dy, u[2] + dz)
                if v in cable_cells and v not in visited_cables:
                    visited_cables.add(v)
                    dq.append(v)
        run_lengths.append(len(comp))
        if len(comp) < 5:
            short_runs.append((len(comp), comp))

    assert not short_runs, f"[{label}] Short bunker_cable runs (<5 blocks): {short_runs}"
    assert not detached_cables, f"[{label}] Detached bunker_cables without solid mount: {detached_cables[:10]}"
    report["cable_continuity"] = f"PASS ({len(run_lengths)} runs, lengths={sorted(run_lengths)}, 0 short <5, 0 detached)"

    # 4. Full 3D ZCraft visual-model, collision-proxy, tabletop, floating, chair & cabinet audit!
    EPS = 0.08
    expected_proxies: set[tuple[int, int, int]] = set()
    missing_proxies = []
    wall_overlaps = []
    prop_world_boxes = []
    bad_chairs = []
    bad_cabinets = []
    floating_defects = []
    rack_kw = ("huojia", "tiejiazi", "yaojiazi", "wenjiangui", "zi_liao_gui", "yi_liao_gui", "baoxian", "dian_xiang")
    chair_kw = ("dengzi", "yizi", "yi_zi", "shafa")

    for ax, ay, az, pid, fac in props:
        # 4a. Collision proxy completeness
        cells = geom.shape_cells(pid, fac)
        for dx, dy, dz in cells:
            if (dx, dy, dz) != (0, 0, 0):
                q = (ax + dx, ay + dy, az + dz)
                expected_proxies.add(q)
                if bname(q) != "zcraft_decorations:collision_proxy":
                    missing_proxies.append(((ax, ay, az), pid, fac, q, bname(q)))

        # 4b. Exact visual boxes vs architecture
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
                                continue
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

        # 4c. Chair check
        if any(k in pid for k in chair_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            below_blk = bblock((ax, ay - 1, az))
            if not is_floor_walkable_support(below_blk):
                bad_chairs.append(((ax, ay, az), pid, fac, f"bad_floor={get(below_blk, 'Name')}"))
            if not any(t in front for t in ("zhuo", "collision_proxy")):
                bad_chairs.append(((ax, ay, az), pid, fac, f"not_facing_desk={front}"))

        # 4d. Cabinet/rack/panel front-unblocked check
        if any(k in pid for k in rack_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            if front not in AIR:
                bad_cabinets.append(((ax, ay, az), pid, fac, f"front_blocked={front}"))

        # 4e. Exact audit_floating_props in-memory support / tabletop / ceiling check!
        boxes = get_prop_boxes(cache, pid, fac)
        if boxes:
            min_x = min(b[0] for b in boxes)
            min_y = min(b[1] for b in boxes)
            min_z = min(b[2] for b in boxes)
            max_x = max(b[3] for b in boxes)
            max_y = max(b[4] for b in boxes)
            max_z = max(b[5] for b in boxes)
            is_ceiling = pid in CEILING_FIXTURES or (min_y >= 0.55 and max_y >= 0.88)
            if is_ceiling:
                ceil_by = ay + math.floor(max_y + 0.08)
                if ceil_by == ay:
                    ceil_by = ay + 1
                if not is_solid_full_wall(bname((ax, ceil_by, az))):
                    floating_defects.append(("CEILING_DETACHED", (ax, ay, az), pid, fac))
            else:
                foot_boxes = [b for b in boxes if b[1] <= min_y + 0.08]
                tol = 0.22 if pid in FENCE_TOP_FIXTURES else 0.14
                gaps = []
                for x0b, y0b, z0b, x1b, y1b, z1b in foot_boxes:
                    sx = ax + (x0b + x1b) * 0.5
                    sz = az + (z0b + z1b) * 0.5
                    sy = ay + y0b
                    sup = find_support_below(adapter, cache, sx, sy, sz)
                    gaps.append((sy - sup) if sup is not None else 9.9)
                min_gap = min(gaps)
                max_gap = max(gaps)
                sup_ratio = sum(1 for g in gaps if g <= tol) / max(len(gaps), 1)
                if min_gap > tol or (sup_ratio < 0.60 and max_gap > 0.25):
                    # Also ensure wall-mounted fixtures aren't falsely flagged if attached to wall,
                    # though in our design all floor/table props must stand cleanly on support!
                    is_wall = any(k in pid.lower() for k in WALL_FIXTURE_KEYWORDS)
                    if not is_wall:
                        floating_defects.append(("FLOATING_OR_OVERHANG", (ax, ay, az), pid, fac, round(min_gap, 3), round(max_gap, 3)))

    # 4f. Orphan proxies check
    orphan_proxies = [q for q in proxies if q not in expected_proxies]

    # 4g. Exact prop-vs-prop 3D visual overlap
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
    assert not orphan_proxies, f"[{label}] Orphan collision proxies: {orphan_proxies[:10]}"
    assert not wall_overlaps, f"[{label}] 3D visual-vs-wall overlaps: {wall_overlaps[:10]}"
    assert not prop_overlaps, f"[{label}] 3D visual prop-vs-prop overlaps: {prop_overlaps[:10]}"
    assert not bad_chairs, f"[{label}] Bad chairs: {bad_chairs[:10]}"
    assert not bad_cabinets, f"[{label}] Blocked-front cabinets: {bad_cabinets[:10]}"
    assert not floating_defects, f"[{label}] Floating/detached props: {floating_defects[:10]}"

    report["zcraft_anchors"] = len(props)
    report["3d_collisions"] = "PASS (0 wall overlaps, 0 prop overlaps, 0 missing/orphan proxies)"
    report["floating_and_orientation"] = "PASS (0 floating/overhang, 0 bad chairs, 0 blocked cabinets)"

    # 4h. FramedBlocks ceiling girder & lintel integrity (solid support above, 0 floating haunches)
    fb_checked = 0
    fb_issues = []
    for z in range(ZONE_Z0, ZONE_Z1 + 1):
        for x in range(ZONE_X0, ZONE_X1 + 1):
            for y in (52, 53):
                if bname((x, y, z)) == "framedblocks:framed_collapsible_block":
                    fb_checked += 1
                    above_n = bname((x, y + 1, z))
                    if not is_solid_full_wall(above_n):
                        fb_issues.append(((x, y, z), f"no_solid_above={above_n}"))
                    be = bbe((x, y, z))
                    off = get(be, "offsets", 0) if be else 0
                    ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
                    sw, nw, ne, se = ds
                    for edge_ds, (dx, dz) in [
                        ((sw, nw), (-1, 0)),
                        ((ne, se), (1, 0)),
                        ((nw, ne), (0, -1)),
                        ((sw, se), (0, 1)),
                    ]:
                        if edge_ds == (16, 16) and bname((x + dx, y, z + dz)) in AIR:
                            fb_issues.append(((x, y, z), f"floating_haunch={ds} dir={(dx,dz)}"))
    assert not fb_issues, f"[{label}] FramedBlocks integrity issues: {fb_issues[:10]}"
    report["framedblocks_integrity"] = f"PASS ({fb_checked} blocks checked, 0 unsupported/floating)"

    # 5. Strict 2-wide x 3-high (Y=49..51) BFS across all boundary portals and every accessible compartment!
    def cell_clear_1x3(x: int, z: int) -> bool:
        if not (ZONE_X0 <= x <= ZONE_X1 and ZONE_Z0 <= z <= ZONE_Z1):
            return False
        if not is_floor_walkable_support(bblock((x, 48, z))):
            return False
        return all(is_cell_passable(bblock((x, y, z))) for y in (49, 50, 51))

    def win_clear_2x2(x: int, z: int) -> bool:
        return (
            cell_clear_1x3(x, z)
            and cell_clear_1x3(x + 1, z)
            and cell_clear_1x3(x, z + 1)
            and cell_clear_1x3(x + 1, z + 1)
        )

    # BFS over 2x2 windows (guarantees continuous >=2-wide x 3-high corridors & doorways!)
    # Window key (x, z) covers {x, x+1} x {z, z+1}.
    start_win = (-5272, 2392)
    assert win_clear_2x2(*start_win), f"[{label}] BFS start window {start_win} not clear!"
    vis_win = {start_win}
    dq = deque([start_win])
    while dq:
        wx, wz = dq.popleft()
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = wx + dx, wz + dz
            if (nx, nz) not in vis_win and win_clear_2x2(nx, nz):
                vis_win.add((nx, nz))
                dq.append((nx, nz))

    # A point (x, z) is 2-wide-reachable if any 2x2 window covering it was reached
    def is_2wide_reached(x: int, z: int) -> bool:
        return any((x - ox, z - oz) in vis_win for ox in (0, 1) for oz in (0, 1))

    waypoints = {
        "north_tunnel_portal": (-5275, 2392),
        "east_wing_4a_border": (-5267, 2405),
        "mechanic_repair_bay": (-5286, 2399),
        "trench_4a_bridge_west": (-5282, 2404),
        "trench_4a_bridge_east": (-5275, 2404),
        "transformer_cage_interior": (-5289, 2417),
        "portal_4a_4b_west": (-5294, 2424),
        "portal_4a_4b_center": (-5282, 2424),
        "portal_4a_4b_east": (-5268, 2424),
        "dispatch_cabin_north_entry": (-5296, 2430),
        "dispatch_cabin_interior": (-5297, 2437),
        "dispatch_cabin_south_entry": (-5296, 2443),
        "containment_chamber_interior": (-5281, 2441),
        "breach_accident_viewing": (-5271, 2437),
        "east_wing_4b_border": (-5267, 2438),
        "trench_4b_bridge_west": (-5296, 2446),
        "trench_4b_bridge_east": (-5281, 2446),
        "south_4c_portal_west": (-5303, 2461),
        "south_4c_portal_center": (-5285, 2461),
        "south_4c_portal_east": (-5275, 2461),
    }
    unreachable = {k: v for k, v in waypoints.items() if not is_2wide_reached(*v)}
    assert not unreachable, f"[{label}] Waypoints unreachable by >=2-wide x 3-high BFS: {unreachable}"
    report["bfs_2wide_3high"] = f"PASS ({len(waypoints)}/{len(waypoints)} waypoints & boundary portals reached; {len(vis_win)} 2x2 windows)"

    return report


def print_ascii_plan(plan: HallABEnrichPlan):
    print("\n=== RESULTING ASCII MAP Y=49 (X=-5315..-5266, Z=2392..2462) ===")
    print("Legend: .=air  #=wall/concrete  B=steel/deepslate  G=glass  +=bars  C=copper/machine  Z=ZCraft  p=proxy  o=trench-floor")
    print("     " + "".join(str(abs(x) // 10 % 10) for x in range(ZONE_X0, ZONE_X1 + 1)))
    print("     " + "".join(str(abs(x) % 10) for x in range(ZONE_X0, ZONE_X1 + 1)))
    for z in range(ZONE_Z0, ZONE_Z1 + 1):
        chars = []
        for x in range(ZONE_X0, ZONE_X1 + 1):
            n = plan.cur_name((x, 49, z))
            n48 = plan.cur_name((x, 48, z))
            if n in AIR:
                if n48 in ("minecraft:orange_concrete", "minecraft:iron_trapdoor", "minecraft:cyan_stained_glass"):
                    chars.append("o")
                elif n48 == "minecraft:emerald_ore":
                    chars.append("!")
                else:
                    chars.append(".")
            elif n == "zcraft_decorations:collision_proxy":
                chars.append("p")
            elif n.startswith("zcraft_decorations:"):
                chars.append("Z")
            elif n == "minecraft:iron_bars":
                chars.append("+")
            elif "glass" in n:
                chars.append("G")
            elif any(k in n for k in ("copper", "blast_furnace", "hopper", "anvil", "cauldron", "sea_lantern", "end_rod")):
                chars.append("C")
            elif n in ("minecraft:black_concrete", "minecraft:polished_deepslate", "minecraft:deepslate_tiles"):
                chars.append("B")
            else:
                chars.append("#")
        mark = "*" if z in (2392, 2424, 2462) else " "
        print(f"{z}{mark}{''.join(chars)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Safely write changes to saves/projecty-world")
    parser.add_argument("--ascii", action="store_true", help="Print full Y=49 ASCII layout map")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = HallABEnrichPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Main Lower Hall 4A+4B Enrichment ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Strict 3D Zone: X={ZONE_X0}..{ZONE_X1}, Z={ZONE_Z0}..{ZONE_Z1}, Y={ZONE_Y0}..{ZONE_Y1}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Stats: {dict(plan.stats)}")
    print("  Automated Assertions (PLAN):")
    for k, v in report.items():
        print(f"    - {k}: {v}")

    if args.ascii:
        print_ascii_plan(plan)

    if not args.apply:
        print("\nDry-run passed ALL assertions! (World untouched; coordinator will invoke --apply sequentially.)")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-lab-hall-ab-{ts}"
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

        verify_view = WorldView(WORLD)
        for pos, expected_blk in plan.edits.items():
            actual_blk = verify_view.block(pos)
            assert actual_blk == expected_blk, f"Read-back mismatch at {pos}: expected {expected_blk}, got {actual_blk}"
        readback_report = run_all_assertions(verify_view, geom, label="READ-BACK")

        meta = {
            "timestamp_utc": ts,
            "world": str(WORLD),
            "backup_dir": str(bdir),
            "strict_zone": {"x": [ZONE_X0, ZONE_X1], "y": [ZONE_Y0, ZONE_Y1], "z": [ZONE_Z0, ZONE_Z1]},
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
