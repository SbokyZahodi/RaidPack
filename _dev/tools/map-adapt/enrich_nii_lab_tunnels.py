"""Atmospheric & architectural enrichment for NII Agroprom Underground Tunnels in saves/projecty-world.

Transforms three long underground transition zones into a tense, story-driven sequence of Soviet
laboratory engineering landmarks, emergency evacuation traces, and Strelok's cozy hidden stash —
with ZERO signs/text and strict 3D geometry & passability verification.

Strict 3D Subzones (no edit permitted outside these boxes):
  - D1 (92m Drainage Gallery + Entrance #3 Vestibule & Shaft):
      X = -5162 .. -5145, Z = 2379 .. 2464, Y = 47 .. 74  (STRICTLY Z >= 2379; Part 1 untouched!)
      * Chapter 1 (Z=2392..2404): Recessed pump/valve bay with copper manifold, levers, hopper/cauldron
        sump collector, electrical switchboard, warm work lantern, and floor grated water sump pit.
      * Chapter 2 (Z=2414..2424): Shallow west loading pocket with stalled evacuation pallet jack
        (di_niu_1), lab crate, dropped briefcase, spilled folders, and glowstick (3-wide clear lane).
      * Chapter 3 (Z=2430..2442): Recessed flooded pipe burst basin with waterlogged grated/plank
        2-wide catwalk, overhead ruptured copper/iron pipe assembly, and leak-motivated damp masonry.
      * Chapter 4 (Z=2448..2464): Heavy blast-lock concrete portal frames, vestibule inspection/control
        post, bolted deepslate+iron_bars shaft balustrade with safety lantern, continuous 8-block south
        wall bunker_cable, and sealed gallery end bulkhead (ladder Y=49..63 & surface stairs untouched).

  - D2 (108m Lower East Tunnel):
      X = -5264 .. -5155, Z = 2448 .. 2477, Y = 46 .. 54  (STRICTLY X >= -5264)
      * Scene 1 (X=-5182..-5166): Liquidator quarantine barricade with sandbag breastwork, yellow &
        blue radiation barrels, abandoned dosimetry gear & field battery, overhead heavy arch, and
        warning light beacon (3-wide clear south bypass).
      * Scene 2 (X=-5214..-5198): Dramatic partial ceiling vault collapse along SE flank with jagged
        deepslate/stone_brick debris mound, protruding iron_bars rebar, cracked FramedBlocks girder,
        and 3 engineered timber/stone emergency shoring jacks holding up the surviving beam (3-4 wide
        walkway on NW side).
      * Scene 3 (X=-5238..-5224): Industrial pipe chamber with NE wall copper/iron manifold, valves,
        distribution cabinets, overhead pipe bridge (Y=52), 4x2 recessed grated drainage well with
        deep water sump (Y=47), and warm work lanterns (6-wide clear highway on SW side).
      * Scene 4 (X=-5264..-5246): Monumental stepped concrete airlock portal framing the entry into
        Central Hall 4B, technical flanking niches, recessed floor threshold grates, and a continuous
        15-block overhead bunker_cable tray (mount=ceiling).

  - D3 (Strelok's Stash & Shaft):
      X = -5240 .. -5208, Z = 2515 .. 2530, Y = 48 .. 59  (STRICTLY X >= -5240, Z >= 2515, Y <= 59)
      * Preserves 6-block ladder (-5231, 49..54, 2522) and 2x3 entry tunnel 100% intact.
      * Adds improvised stalker canopy/awning over NW bunk bed, crate nightstand + warm lantern,
        command desk side-table + warm lantern & leather briefcase, recessed east-wall wooden shelf
        niche with rations, toolbox & lantern, SW gun-cleaning bench (pistol + ammo box), SE tactical
        weapon corner & rear supply cubby, plus discreet approach lantern by the ladder shaft.

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp + halo update, and full read-back check.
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

import audit_floating_props as afp  # noqa: E402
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
    run_all_assertions as run_pass_b_assertions,
)
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"

# Strict 3D subzones (inclusive bounds)
SUBZONES = {
    "D1": (-5162, -5145, 47, 74, 2379, 2464),
    "D2": (-5264, -5155, 46, 54, 2448, 2477),
    "D3": (-5240, -5208, 48, 59, 2515, 2530),
}


def in_subzone(pos: tuple[int, int, int]) -> str | None:
    x, y, z = pos
    for name, (x0, x1, y0, y1, z0, z1) in SUBZONES.items():
        if x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1:
            return name
    return None


class TunnelEnrichPlan:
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
        if in_subzone(pos) is None:
            raise ValueError(f"Edit STRICTLY outside allowed D1/D2/D3 subzones: {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block: {full}")
        if "sign" in full:
            raise ValueError(f"Signs are strictly forbidden: {full}")
        self._assert_safe(pos)
        new_st = state(full, **props)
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

    def remove_decor(self, pos: tuple[int, int, int]) -> bool:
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
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        allow_tabletop: bool = False,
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
                if allow_tabletop and below.startswith("zcraft_decorations:") and below != "zcraft_decorations:collision_proxy":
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
        self.stats["props_placed"] += 1

    # =========================================================================
    # D1. 92M DRAINAGE GALLERY & ENTRANCE #3 VESTIBULE (STRICTLY Z >= 2379)
    # =========================================================================
    def build_d1_gallery_and_ent3(self):
        # ---------------------------------------------------------------------
        # D1-1: Pump & Valve Recessed Niche (Z = 2392..2404)
        # ---------------------------------------------------------------------
        self.part = "d1_1_pump_niche"
        for p in [(-5150, 64, 2394), (-5150, 64, 2396)]:
            self.remove_decor(p)

        # Carve recessed pump bay into solid west rock: X=-5152..-5151, Z=2395..2399, Y=64..66
        # Keep Y=68..69 completely untouched!
        for z in range(2394, 2401):
            # Back wall X=-5153
            self.put_solid((-5153, 63, z), "stone_bricks")
            self.put_solid((-5153, 64, z), "magenta_wool")
            self.put_solid((-5153, 65, z), "stone_bricks")
            self.put_solid((-5153, 66, z), "stone_bricks")
            self.put_solid((-5153, 67, z), "chiseled_quartz_block")

        # Niche side cheeks Z=2394 & Z=2400 (pilasters at X=-5151 framed cleanly in gray_wool)
        for wz in (2394, 2400):
            self.put_solid((-5152, 63, wz), "stone_bricks")
            self.put_solid((-5152, 64, wz), "magenta_wool")
            self.put_solid((-5152, 65, wz), "stone_bricks")
            self.put_solid((-5152, 66, wz), "stone_bricks")
            self.put_solid((-5152, 67, wz), "chiseled_quartz_block")
            self.put_solid((-5151, 64, wz), "polished_deepslate")
            self.put_solid((-5151, 65, wz), "gray_wool")
            self.put_solid((-5151, 66, wz), "gray_wool")

        # Niche interior cavity X=-5152..-5151, Z=2395..2399
        for z in range(2395, 2400):
            for x in (-5152, -5151):
                self.put_solid((x, 63, z), "smooth_stone")
                for y in (64, 65, 66):
                    self.put_air((x, y, z))
                self.put_solid((x, 67, z), "stone_bricks")

        # Sump grate pit in front of pump manifold: X=-5151..-5150, Z=2396..2398
        # Basin floor Y=61, water Y=62 (walled on all 4 sides), flush closed iron_trapdoor at Y=63
        for z in range(2395, 2400):
            for x in (-5152, -5151, -5150, -5149):
                if (x in (-5151, -5150)) and (2396 <= z <= 2398):
                    self.put_solid((x, 61, z), "stone_bricks")
                    self.put_solid((x, 62, z), "water", level="0")
                    self.put_solid(
                        (x, 63, z),
                        "iron_trapdoor",
                        facing="east",
                        half="top",
                        open="false",
                        powered="false",
                        waterlogged="false",
                    )
                elif (x in (-5152, -5149) and 2396 <= z <= 2398) or (x in (-5151, -5150) and z in (2395, 2399)):
                    self.put_solid((x, 62, z), "stone_bricks")

        # Coherent damp apron framing the grate pit
        self.put_solid((-5150, 63, 2395), "clay")
        self.put_solid((-5150, 63, 2399), "clay")
        self.put_solid((-5151, 64, 2393), "mossy_stone_bricks")
        self.put_solid((-5151, 64, 2401), "mossy_stone_bricks")

        # Copper & iron pump/valve manifold along back wall X=-5152, Z=2396..2398
        self.put_solid((-5152, 64, 2396), "cauldron")
        self.put_solid((-5152, 65, 2396), "hopper", enabled="true", facing="down")
        self.put_solid((-5152, 66, 2396), "oxidized_copper")
        self.put_solid((-5152, 66, 2397), "weathered_copper")
        self.put_solid((-5152, 65, 2397), "iron_bars", east="false", north="true", south="true", waterlogged="false", west="true")
        self.put_solid((-5152, 64, 2397), "iron_bars", east="false", north="true", south="true", waterlogged="false", west="true")
        self.put_solid((-5152, 66, 2398), "oxidized_copper")
        self.put_solid((-5152, 65, 2398), "oxidized_copper")
        self.put_solid((-5152, 64, 2398), "exposed_copper")
        self.put_solid((-5151, 65, 2398), "lever", face="wall", facing="east", powered="false")

        # Warm hanging work lantern over the valve assembly
        self.put_solid((-5151, 66, 2397), "lantern", hanging="true", waterlogged="false")

        # Electrical pump cabinet & maintenance tools inside niche
        self.place_decor("dian_xiang_5", (-5152, 64, 2395), "east")
        self.place_decor("sfz_gongjuxiang", (-5152, 64, 2399), "east")
        self.place_decor("sfz_laji_4", (-5151, 64, 2399), "east")

        # ---------------------------------------------------------------------
        # D1-2: Abandoned Evacuation Cargo & Stalled Pallet Jack (Z = 2414..2424)
        # ---------------------------------------------------------------------
        self.part = "d1_2_evacuation_cargo"
        self.remove_decor((-5150, 64, 2422))

        # Shallow 1-block recessed loading pocket in West wall: X=-5151, Z=2415..2422, Y=64..66
        # Gives stalled pallet jack di_niu_1 zero wall overlap & preserves full 3-wide lane X=-5149..-5147!
        for z in range(2415, 2423):
            self.put_solid((-5152, 63, z), "stone_bricks")
            self.put_solid((-5152, 64, z), "magenta_wool")
            self.put_solid((-5152, 65, z), "stone_bricks")
            self.put_solid((-5152, 66, z), "stone_bricks")
            self.put_solid((-5152, 67, z), "chiseled_quartz_block")

            self.put_solid((-5151, 63, z), "smooth_stone")
            for y in (64, 65, 66):
                self.put_air((-5151, y, z))
            self.put_solid((-5151, 67, z), "stone_bricks")

        # Frame pocket ends cleanly at Z=2414 & Z=2423
        for wz in (2414, 2423):
            self.put_solid((-5151, 64, wz), "polished_deepslate")
            self.put_solid((-5151, 65, wz), "gray_wool")
            self.put_solid((-5151, 66, wz), "gray_wool")

        # Stalled hydraulic pallet jack loaded with cargo, abandoned mid-flight heading south toward Ent#3
        self.place_decor("di_niu_1", (-5150, 64, 2419), "south")
        # Waiting lab crate & scattered evacuation gear inside pocket + beside jack
        self.place_decor("sfz_cangkuxiangzi", (-5151, 64, 2416), "east")
        self.place_decor("sfz_gongwenbao", (-5151, 64, 2421), "east")
        self.place_decor("sfz_wenjian_33", (-5151, 64, 2422), "east")
        self.place_decor("sfz_wenjian_34", (-5150, 64, 2422), "south")
        self.place_decor("sfz_yingguangbang", (-5150, 64, 2421), "south")
        self.place_decor("sfz_laji_3", (-5150, 64, 2416), "east")
        # Warm hanging lantern over the abandoned cargo bay
        self.put_solid((-5151, 66, 2418), "lantern", hanging="true", waterlogged="false")

        # ---------------------------------------------------------------------
        # D1-3: Flooded Pipe Burst & Raised Grate/Plank Catwalk (Z = 2430..2442)
        # ---------------------------------------------------------------------
        self.part = "d1_3_flooded_pipe_burst"
        for p in [(-5150, 64, 2434), (-5150, 64, 2436)]:
            self.remove_decor(p)

        # Containment curbs at Z=2431 and Z=2441 (dry floor Y=63)
        for cz in (2431, 2441):
            for x in (-5150, -5149, -5148):
                self.put_solid((x, 63, cz), "smooth_stone")
            self.put_solid((-5147, 63, cz), "stone_bricks")
            self.put_solid((-5150, 63, cz), "clay")

        # Recessed flooded drainage trough: X=-5150..-5147, Z=2432..2440, water at Y=63, basin floor Y=62
        for z in range(2432, 2441):
            # Ensure solid waterproof sidewalls at Y=63 (X=-5151 and X=-5146)
            self.put_solid((-5151, 63, z), "mossy_stone_bricks")
            self.put_solid((-5146, 63, z), "mossy_stone_bricks")
            for x in range(-5150, -5146):
                # Waterproof basin bottom Y=62
                mat62 = "mossy_cobblestone" if (x + z) % 2 == 0 else "stone_bricks"
                self.put_solid((x, 62, z), mat62)
                if x in (-5149, -5148):
                    # 2-wide flush catwalk across the flooded trough: alternating rusted grating & emergency oak planks
                    if (z in (2433, 2434, 2438, 2439)) or (z == 2436 and x == -5148):
                        self.put_solid((x, 63, z), "oak_slab", type="top", waterlogged="true")
                    else:
                        self.put_solid(
                            (x, 63, z),
                            "iron_trapdoor",
                            facing="north",
                            half="top",
                            open="false",
                            powered="false",
                            waterlogged="true",
                        )
                else:
                    # Open dark flooded water channels along X=-5150 and X=-5147
                    self.put_solid((x, 63, z), "water", level="0")

        # Overhead ruptured pipe assembly on West flank (X=-5151..-5150, Z=2435..2437, Y=65..67)
        # Leaves 2-wide catwalk X=-5149..-5148 at Y=64..66 100% open!
        self.put_solid((-5151, 66, 2436), "oxidized_copper")
        self.put_solid((-5150, 67, 2436), "oxidized_copper")
        self.put_solid((-5150, 66, 2436), "oxidized_copper")
        self.put_solid((-5150, 66, 2435), "weathered_copper")
        self.put_solid((-5150, 66, 2437), "weathered_copper")
        self.put_solid((-5150, 65, 2436), "iron_bars", east="false", north="false", south="false", waterlogged="false", west="true")
        self.put_solid((-5150, 65, 2437), "lever", face="wall", facing="east", powered="true")
        # Hanging lantern from solid Y=68 chiseled_quartz_block ceiling over the flooded catwalk
        self.put_solid((-5148, 67, 2435), "lantern", hanging="true", waterlogged="false")

        # Leak-motivated wet darkening & mossy seepage on walls (X=-5151 and X=-5146, Z=2432..2440)
        for z in range(2432, 2441):
            dist = abs(z - 2436)
            for wx in (-5151, -5146):
                # Waterline Y=64 soaked dark masonry
                self.put_solid((wx, 64, z), "cobbled_deepslate" if dist <= 2 else "mossy_cobblestone")
                # Y=65..66 cohesive moss/cracked gradient tapering toward dry edges
                if dist <= 1:
                    if not (wx == -5151 and z == 2436):
                        self.put_solid((wx, 65, z), "mossy_stone_bricks")
                        self.put_solid((wx, 66, z), "mossy_stone_bricks")
                    else:
                        self.put_solid((wx, 65, z), "mossy_stone_bricks")
                elif dist <= 3:
                    self.put_solid((wx, 65, z), "mossy_stone_bricks")
                    self.put_solid((wx, 66, z), "cracked_stone_bricks")
                else:
                    self.put_solid((wx, 65, z), "cracked_stone_bricks")

        # Props pushed to dry curb edges of the flooded zone
        self.place_decor("sfz_youtong", (-5150, 64, 2431), "east")
        self.place_decor("sfz_laji_5", (-5150, 64, 2441), "east")

        # ---------------------------------------------------------------------
        # D1-4: Entrance #3 Vestibule, Blast-Lock Frame & Shaft Balustrade (Z = 2448..2464)
        # ---------------------------------------------------------------------
        self.part = "d1_4_ent3_vestibule"

        # 4A. Gallery entry bulkhead at Z=2448
        for wx in (-5151, -5146):
            self.put_solid((wx, 64, 2448), "polished_deepslate")
            self.put_solid((wx, 65, 2448), "gray_wool")
            self.put_solid((wx, 66, 2448), "gray_wool")
        for gx in range(-5150, -5146):
            if gx == -5150:
                ds = (16, 16, 10, 10)
            elif gx == -5147:
                ds = (10, 10, 16, 16)
            else:
                ds = (10, 10, 10, 10)
            self.put_frame((gx, 67, 2448), "polished_deepslate", "down", ds)
        for fx in (-5150, -5149, -5148):
            self.put_solid((fx, 63, 2448), "polished_deepslate")

        # 4B. Vestibule blast-lock portal collar at X=-5151, Z=2452..2457
        for wz in (2452, 2457):
            self.put_solid((-5151, 64, wz), "polished_deepslate")
            self.put_solid((-5151, 65, wz), "chiseled_stone_bricks")
            self.put_solid((-5151, 66, wz), "gray_wool")
        for pz in range(2453, 2457):
            self.put_solid((-5151, 63, pz), "polished_deepslate")
            if pz == 2453:
                ds = (10, 16, 16, 10)
            elif pz == 2456:
                ds = (16, 10, 10, 16)
            else:
                ds = (10, 10, 10, 10)
            self.put_frame((-5151, 67, pz), "polished_deepslate", "down", ds)

        # 4C. Clean up scattered brick debris in front of shaft & upgrade vestibule control post
        self.remove_decor((-5153, 64, 2457))  # brick pile right in shaft approach
        self.remove_decor((-5154, 64, 2454))  # loose aisle trash
        self.remove_decor((-5153, 64, 2459))  # relocate lajidai cleanly to corner
        self.place_decor("sfz_gongwenbao", (-5154, 64, 2453), "south")  # inspection briefcase by control panel
        self.place_decor("sfz_lajidai", (-5154, 64, 2459), "north")
        self.place_decor("sfz_wenjian_35", (-5153, 64, 2459), "north")
        self.place_decor("sfz_laji_4", (-5154, 64, 2458), "east")

        # Continuous 8-block wall cable along solid south vestibule wall Z=2460 (X=-5159..-5152, Y=66, Z=2459)
        for cx in range(-5159, -5151):
            if self.cur_name((cx, 66, 2459)) in AIR and is_solid_full_wall(self.cur_name((cx, 66, 2460))):
                self.put_cable((cx, 66, 2459), axis="x", mount="wall_south")

        # 4D. Upgraded safety balustrade around Entrance #3 ladder shaft (ladder -5156,49..63,2457 UNTOUCHED!)
        # Solid perimeter curb at Y=63 (never touches open shaft air!)
        for cx in range(-5160, -5154):
            if is_solid_full_wall(self.cur_name((cx, 63, 2455))):
                self.put_solid((cx, 63, 2455), "polished_deepslate")
        for cz in range(2455, 2460):
            if is_solid_full_wall(self.cur_name((-5155, 63, cz))):
                self.put_solid((-5155, 63, cz), "polished_deepslate")

        # Bolted deepslate corner stanchions + continuous iron_bars railing (entry Z=2457..2458 stays 100% OPEN!)
        self.put_solid((-5160, 64, 2455), "deepslate_brick_wall", east="low", north="none", south="low", up="true", waterlogged="false", west="none")
        self.put_solid((-5155, 64, 2455), "deepslate_brick_wall", east="none", north="none", south="low", up="true", waterlogged="false", west="low")
        self.put_solid((-5155, 64, 2459), "deepslate_brick_wall", east="none", north="none", south="none", up="true", waterlogged="false", west="none")
        # Safety lantern perched on NE corner stanchion marking the ladder descent
        self.put_solid((-5155, 65, 2455), "lantern", hanging="false", waterlogged="false")

        # 4E. Sealed south bulkhead finish at dead-end wall Z=2464 (X=-5150..-5147)
        for p in [(-5150, 64, 2461), (-5150, 64, 2462)]:
            self.remove_decor(p)
        for x in (-5150, -5147):
            for y in (64, 65, 66):
                self.put_solid((x, y, 2464), "polished_deepslate")
        for x in (-5149, -5148):
            self.put_solid((x, 64, 2464), "chiseled_stone_bricks")
            self.put_solid((x, 65, 2464), "oxidized_copper")
            self.put_solid((x, 66, 2464), "chiseled_stone_bricks")
        self.put_solid((-5148, 65, 2463), "lever", face="wall", facing="north", powered="false")
        self.place_decor("sfz_gongjuxiang", (-5150, 64, 2463), "east")
        self.place_decor("sfz_laji_4", (-5150, 64, 2462), "east")

    # =========================================================================
    # D2. 108M LOWER EAST TUNNEL (STRICTLY X >= -5264)
    # =========================================================================
    def build_d2_east_tunnel(self):
        # Clean up 2 leftover sandstone blocks at (-5233, 51..52, 2477)
        if self.cur_name((-5233, 51, 2477)) == "minecraft:sandstone":
            self.put_solid((-5233, 51, 2477), "stone_bricks")
            self.stats["sandstone_cleaned"] += 1
        if self.cur_name((-5233, 52, 2477)) == "minecraft:sandstone":
            self.put_solid((-5233, 52, 2477), "chiseled_quartz_block")
            self.stats["sandstone_cleaned"] += 1

        # Fix pre-existing floating medkit yi_lao_xiang_1 sitting over collision_proxy at (-5186, 50, 2454)
        if self.cur_name((-5186, 50, 2454)) == "zcraft_decorations:yi_lao_xiang_1":
            self.remove_decor((-5186, 50, 2454))
            self.place_decor("yi_lao_xiang_1", (-5185, 49, 2454), "south")
            self.stats["preexisting_floating_fixed"] += 1

        # ---------------------------------------------------------------------
        # D2-1: Liquidator Quarantine Barricade (X = -5182..-5166, Z = 2452..2459)
        # ---------------------------------------------------------------------
        self.part = "d2_1_barricade"
        # Reorganize existing north-wall props at X=-5178..-5172 into a cohesive quarantine line
        for p in [(-5178, 49, 2452), (-5177, 49, 2452), (-5172, 49, 2452)]:
            self.remove_decor(p)
        # Clean old clay patches under moved barrel
        for p in [(-5178, 48, 2452), (-5177, 48, 2452)]:
            if self.cur_name(p) == "minecraft:clay":
                self.put_solid(p, "smooth_stone")

        # Heavy barricade arch at X=-5175 (jambs at Z=2451 & Z=2459, heavy framed lintel Y=52 across Z=2452..2458)
        for wz in (2451, 2459):
            if is_solid_full_wall(self.cur_name((-5175, 49, wz))):
                self.put_solid((-5175, 49, wz), "polished_deepslate")
                self.put_solid((-5175, 50, wz), "gray_wool")
                self.put_solid((-5175, 51, wz), "gray_wool")
        for bz in range(2452, 2459):
            if bz == 2452:
                ds = (10, 16, 16, 10)
            elif bz == 2458:
                ds = (16, 10, 10, 16)
            else:
                ds = (10, 10, 10, 10)
            self.put_frame((-5175, 52, bz), "polished_deepslate", "down", ds)

        # Ceiling warning beacon flush at (-5174, 53, 2455) powered by buried redstone_block at Y=54 (100% hidden!)
        self.put_solid((-5174, 54, 2455), "redstone_block")
        self.put_solid((-5174, 53, 2455), "redstone_lamp", lit="true")
        # Warm work lantern hanging right behind the sandbags over the instrument gear
        self.put_solid((-5174, 52, 2453), "lantern", hanging="true", waterlogged="false")

        # Sandbag + roadblock breastwork + beacon bollard jutting out from North wall (Z=2452..2454); Z=2455..2457 = 3-WIDE CLEAR!
        self.put_solid((-5175, 49, 2452), "polished_deepslate")
        self.place_decor("sfz_jingdeng", (-5175, 50, 2452), "west")  # glowing beacon on concrete bollard!
        self.place_decor("sfz_luzhang", (-5175, 49, 2454), "west")   # 2-block quarantine barrier Z=2453..2454
        self.place_decor("sfz_xiao_sha_qiang", (-5176, 49, 2453), "west")  # forward sandbag breastwork

        # Radiation & biohazard containment barrels on the west/east flanks
        self.place_decor("sfz_lajidai", (-5178, 49, 2452), "south")
        self.place_decor("sfz_fushetong", (-5177, 49, 2452), "south")      # yellow radiation barrel
        self.place_decor("sfz_fushetonglan", (-5176, 49, 2452), "south")   # blue radiation barrel
        self.place_decor("sfz_ganranwuzhi", (-5171, 49, 2452), "south")    # hazardous material barrel
        self.place_decor("sfz_youtong", (-5171, 49, 2453), "west")         # oil drum flush to east corner wall

        # Abandoned liquidator dosimetry gear & field cases behind the sandbag line (Z=2452..2454)
        self.place_decor("sfz_caidanxiang", (-5173, 49, 2452), "south")    # special containment case (X=-5174,-5172 empty!)
        self.place_decor("sfz_gongjuxiang", (-5174, 49, 2453), "west")     # field instrument/tool box
        self.place_decor("sfz_dianping", (-5173, 49, 2453), "west")        # field battery
        self.place_decor("sfz_wenjian_35", (-5174, 49, 2454), "west")      # dropped radiation logs
        self.place_decor("sfz_laji_4", (-5172, 49, 2454), "south")         # discarded decon wrappers
        self.place_decor("sfz_yingguangbang", (-5176, 49, 2454), "west")   # emergency glowstick at bypass edge

        # Subtle threshold curb across the barricade line
        for tz in range(2455, 2459):
            self.put_solid((-5175, 48, tz), "polished_deepslate")

        # ---------------------------------------------------------------------
        # D2-2: Partial Ceiling Collapse & Emergency Shoring Props (X = -5214..-5198)
        # ---------------------------------------------------------------------
        self.part = "d2_2_collapse"

        # Remove ceiling lamp directly inside the ceiling collapse scar so nothing floats
        self.remove_decor((-5203, 52, 2467))

        # 2A. Jagged ruptured ceiling scar at Y=53 (Y=54 strictly solid stone/deepslate!)
        scar_53 = [
            (-5208, 2469), (-5207, 2468), (-5207, 2469),
            (-5206, 2467), (-5206, 2468), (-5206, 2469),
            (-5205, 2467), (-5205, 2468), (-5204, 2467),
        ]
        for sx, sz in scar_53:
            self.put_solid((sx, 54, sz), "cobbled_deepslate")
            self.put_air((sx, 53, sz))
            # Line scar rim at Y=53 with fractured stone
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = sx + dx, sz + dz
                if (nx, nz) not in scar_53 and is_solid_full_wall(self.cur_name((nx, 53, nz))):
                    self.put_solid((nx, 53, nz), "cracked_stone_bricks")

        # Sagged/cracked FramedBlocks girder segments at X=-5207 (Z=2467..2468, Y=52) & dangling rebar
        self.put_solid((-5207, 53, 2467), "cracked_stone_bricks")
        self.put_frame((-5207, 52, 2467), "cracked_stone_bricks", "down", (14, 10, 8, 12))
        self.put_solid((-5207, 52, 2468), "cobbled_deepslate_stairs", facing="north", half="top", shape="straight", waterlogged="false")
        # Hanging bent rebar from ceiling scar down into the debris zone (NEVER over walkway!)
        for rx, ry, rz in [
            (-5206, 53, 2468), (-5206, 52, 2468),
            (-5205, 53, 2468), (-5205, 52, 2468),
            (-5207, 53, 2469), (-5207, 52, 2469),
            (-5206, 52, 2469),
        ]:
            self.put_solid((rx, ry, rz), "iron_bars", east="false", north="false", south="false", waterlogged="false", west="false")

        # 2B. Sculpted concrete rubble mound tucked strictly against SE wall (X=-5209..-5203, Z=2466..2470)
        # Leaves NW lane (width 3-4 blocks) 100% open and walkable!
        rubble_blocks = [
            # Y=49 base
            ((-5203, 49, 2466), "cobbled_deepslate_slab", {"type": "bottom", "waterlogged": "false"}),
            ((-5204, 49, 2467), "cobbled_deepslate_stairs", {"facing": "south", "half": "bottom", "shape": "straight", "waterlogged": "false"}),
            ((-5205, 49, 2467), "cobbled_deepslate", {}),
            ((-5205, 49, 2468), "cracked_stone_bricks", {}),
            ((-5206, 49, 2467), "stone_brick_stairs", {"facing": "south", "half": "bottom", "shape": "straight", "waterlogged": "false"}),
            ((-5206, 49, 2468), "cobbled_deepslate", {}),
            ((-5206, 49, 2469), "cobbled_deepslate", {}),
            ((-5207, 49, 2468), "cobbled_deepslate", {}),
            ((-5207, 49, 2469), "cracked_stone_bricks", {}),
            ((-5207, 49, 2470), "cobbled_deepslate", {}),
            ((-5208, 49, 2469), "stone_brick_stairs", {"facing": "east", "half": "bottom", "shape": "straight", "waterlogged": "false"}),
            ((-5208, 49, 2470), "cobbled_deepslate", {}),
            ((-5209, 49, 2470), "cobbled_deepslate_slab", {"type": "bottom", "waterlogged": "false"}),
            # Y=50 mid mound against SE wall
            ((-5205, 50, 2468), "cobbled_deepslate_stairs", {"facing": "south", "half": "bottom", "shape": "straight", "waterlogged": "false"}),
            ((-5206, 50, 2468), "cobbled_deepslate", {}),
            ((-5206, 50, 2469), "cracked_stone_bricks", {}),
            ((-5207, 50, 2469), "cobbled_deepslate", {}),
            ((-5207, 50, 2470), "cobbled_deepslate_stairs", {"facing": "east", "half": "bottom", "shape": "straight", "waterlogged": "false"}),
            ((-5208, 50, 2470), "cobbled_deepslate_slab", {"type": "bottom", "waterlogged": "false"}),
            # Y=51 peak & protruding rebar meeting ceiling rebar
            ((-5206, 51, 2469), "cobbled_deepslate_slab", {"type": "bottom", "waterlogged": "false"}),
            ((-5206, 51, 2468), "iron_bars", {"east": "false", "north": "false", "south": "false", "waterlogged": "false", "west": "false"}),
            ((-5207, 51, 2469), "iron_bars", {"east": "false", "north": "false", "south": "false", "waterlogged": "false", "west": "false"}),
        ]
        for pos, mat, kw in rubble_blocks:
            self.put_solid(pos, mat, **kw)

        # Scattered ZCraft rubble/brick/plank props strictly on open floor at the rubble toe
        self.place_decor("sfz_dishanganluodeshitouzuan", (-5204, 49, 2466), "north")
        self.place_decor("sfz_dishangsanluodezhuantou", (-5208, 49, 2468), "west")
        self.place_decor("sfz_dishangsanluodemuban", (-5209, 49, 2469), "north")
        self.place_decor("sfz_laji_4", (-5203, 49, 2465), "north")

        # 2C. 3 Engineered Emergency Shoring Jacks holding up the surviving ceiling!
        shoring_posts = [
            (-5204, 2465),  # East jack holding intact roof edge
            (-5207, 2466),  # Center jack bracing surviving half of cracked girder X=-5207
            (-5210, 2468),  # West jack flanking rubble toe
        ]
        for jx, jz in shoring_posts:
            self.put_solid((jx, 49, jz), "polished_deepslate_wall", east="none", north="none", south="none", up="true", waterlogged="false", west="none")
            self.put_solid((jx, 50, jz), "spruce_fence", east="false", north="false", south="false", waterlogged="false", west="false")
            self.put_solid((jx, 51, jz), "spruce_fence", east="false", north="false", south="false", waterlogged="false", west="false")
            self.put_solid((jx, 52, jz), "spruce_slab", type="top", waterlogged="false")
            self.put_solid((jx, 53, jz), "stone_bricks")  # solid ceiling bearing point above jack!

        # Dramatic lighting on the collapse: work lantern atop solid rubble block + hanging lantern by center jack
        self.put_solid((-5205, 50, 2467), "lantern", hanging="false", waterlogged="false")
        self.put_solid((-5207, 52, 2465), "lantern", hanging="true", waterlogged="false")
        # Repair crew's abandoned toolbox beside the west shoring post
        self.place_decor("sfz_gongjuxiang", (-5210, 49, 2469), "north")

        # ---------------------------------------------------------------------
        # D2-3: Industrial Pipe Chamber & Recessed Drainage Well (X = -5238..-5224)
        # ---------------------------------------------------------------------
        self.part = "d2_3_pipe_chamber"

        # 3A. Deep 4x2 Grated Drainage Sump Well in chamber floor: X=-5235..-5232, Z=2466..2467
        # Basin floor Y=46, enclosed static water Y=47, flush closed top iron_trapdoor at Y=48!
        for x in range(-5236, -5230):
            for z in range(2465, 2469):
                if -5235 <= x <= -5232 and 2466 <= z <= 2467:
                    self.put_solid((x, 46, z), "mossy_cobblestone" if (x + z) % 2 == 0 else "stone_bricks")
                    self.put_solid((x, 47, z), "water", level="0")
                    self.put_solid(
                        (x, 48, z),
                        "iron_trapdoor",
                        facing="north",
                        half="top",
                        open="false",
                        powered="false",
                        waterlogged="false",
                    )
                else:
                    # Solid waterproof sump collar at Y=47 and industrial deepslate rim at Y=48
                    self.put_solid((x, 47, z), "stone_bricks")
                    if self.cur_name((x, 49, z)) in AIR:
                        self.put_solid((x, 48, z), "polished_deepslate")

        # Subtle damp floor transitions near the well
        for sx, sz in [(-5236, 2466), (-5236, 2467), (-5231, 2466), (-5231, 2467)]:
            if self.cur_name((sx, 49, sz)) in AIR:
                self.put_solid((sx, 48, sz), "clay")

        # 3B. Thick Copper & Iron Pipe Risers hugging the NE wall (X=-5235..-5231, Z=2460..2466)
        # Riser group A at (-5235, 2460) & (-5234, 2461)
        for y in (49, 50, 51, 52):
            self.put_solid((-5235, y, 2460), "oxidized_copper" if y != 50 else "iron_block")
        self.put_solid((-5236, 50, 2460), "lever", face="wall", facing="west", powered="false")
        self.put_solid((-5234, 49, 2461), "cauldron")
        self.put_solid((-5234, 50, 2461), "hopper", enabled="true", facing="down")
        self.put_solid((-5234, 51, 2461), "weathered_copper")
        self.put_solid((-5234, 52, 2461), "weathered_copper")

        # Riser group B at (-5232, 2463) & (-5231, 2464) & sump intake (-5231, 2466)
        for y in (49, 50, 51, 52):
            self.put_solid((-5232, y, 2463), "oxidized_copper" if y != 51 else "iron_block")
        self.put_solid((-5233, 50, 2463), "lever", face="wall", facing="west", powered="false")
        self.put_solid((-5231, 49, 2464), "cauldron")
        self.put_solid((-5231, 50, 2464), "hopper", enabled="true", facing="down")
        self.put_solid((-5231, 51, 2464), "weathered_copper")
        self.put_solid((-5231, 52, 2464), "oxidized_copper")
        # Direct vertical drain intake descending straight into the water sump well at (-5231, 47..52, 2466)
        for y in (47, 48, 49, 50, 51, 52):
            self.put_solid((-5231, y, 2466), "oxidized_copper" if y % 2 == 0 else "weathered_copper")

        # 3C. Overhead Pipe Bridge at Y=52 (full 3-block headroom Y=49..51 clear underneath!)
        # Main thick copper conduit spanning Z=2465 from NE wall (-5230) across chamber to SW side (-5239)
        for px in range(-5239, -5229):
            if self.cur_name((px, 52, 2465)) in AIR:
                mat = "iron_block" if px in (-5237, -5234, -5231) else "oxidized_copper"
                self.put_solid((px, 52, 2465), mat)
        # Parallel secondary steel pressure line at Z=2466 (X=-5238..-5232)
        for px in range(-5238, -5231):
            if self.cur_name((px, 52, 2466)) in AIR:
                self.put_solid((px, 52, 2466), "iron_bars", east="true", north="false", south="false", waterlogged="false", west="true")
        # Connect pipe bridge to riser (-5231, 52, 2464..2466)
        self.put_solid((-5231, 52, 2465), "oxidized_copper")

        # 3D. Distribution Cabinets & Maintenance Props flush against NE wall (front = west into wide open chamber!)
        self.place_decor("dian_xiang_5", (-5236, 49, 2459), "west")
        self.place_decor("dian_xiang_5", (-5233, 49, 2462), "west")
        self.place_decor("sfz_gongjuxiang", (-5233, 49, 2463), "west")
        self.place_decor("sfz_youtong", (-5230, 49, 2465), "west")
        self.place_decor("sfz_laji_4", (-5232, 49, 2465), "west")

        # 3E. Concentrated warm work lanterns lighting the pipe chamber & grated well
        for lx, lz in [(-5235, 2467), (-5232, 2467), (-5236, 2461)]:
            if self.cur_name((lx, 52, lz)) in AIR and is_solid_full_wall(self.cur_name((lx, 53, lz))):
                self.put_solid((lx, 52, lz), "lantern", hanging="true", waterlogged="false")

        # ---------------------------------------------------------------------
        # D2-4: Monumental Stepped Airlock Portal to Main Hall (X = -5264..-5246)
        # ---------------------------------------------------------------------
        self.part = "d2_4_west_portal"

        # Clean stray papers right inside portal floor zone if needed
        self.remove_decor((-5260, 49, 2455))  # sfz_laji_4

        # 4A. Heavy Stepped Concrete Bulkhead Frame #1 (West main throat X=-5258, Z=2455..2466)
        # North wall at X=-5258 is Z=2453..2454? Wait: Z=2454 is air, Z=2453 is air; actual north pier anchored at Z=2455?
        # Let's build two solid monumental freestanding bulkhead piers cleanly anchored floor-to-ceiling at X=-5257
        # (North pier Z=2453..2454, South pier Z=2464..2465 anchored into south wall Z=2466!) AND X=-5254
        # (South pier Z=2461..2462 anchored into central concrete core Z=2462..2466)!
        # Clear opening between piers at X=-5257: Z=2455..2463 (9 BLOCKS WIDE x 3 TALL!)
        for px, pz in [(-5257, 2454), (-5257, 2464), (-5254, 2454), (-5254, 2461)]:
            self.put_solid((px, 48, pz), "polished_deepslate")
            self.put_solid((px, 49, pz), "polished_deepslate")
            self.put_solid((px, 50, pz), "chiseled_stone_bricks")
            self.put_solid((px, 51, pz), "gray_wool")
            self.put_solid((px, 52, pz), "polished_deepslate")
            self.put_solid((px, 53, pz), "stone_bricks")
        # Step outer buttress shoulders into existing walls at (-5257, 2465) & (-5254, 2462)
        for px, pz in [(-5257, 2465), (-5254, 2462)]:
            self.put_solid((px, 49, pz), "gray_wool")
            self.put_solid((px, 50, pz), "gray_wool")
            self.put_solid((px, 51, pz), "gray_wool")
            self.put_solid((px, 52, pz), "polished_deepslate")

        # Monolithic overhead bulkhead lintels at Y=52 spanning cleanly between the paired portal piers!
        # Rib 1: X=-5257, Z=2455..2463 (except Z=2455 where the continuous overhead cable tray passes cleanly!)
        for gz in range(2455, 2464):
            if gz == 2455:
                continue  # continuous ceiling cable tray runs cleanly along Z=2455!
            if gz == 2463:
                ds = (16, 10, 10, 16)
            else:
                ds = (10, 10, 10, 10)
            if self.cur_name((-5257, 52, gz)) in AIR:
                self.put_frame((-5257, 52, gz), "polished_deepslate", "down", ds)

        # Rib 2: X=-5254, Z=2456..2460 (leaving Z=2455 clear for the continuous ceiling cable tray!)
        for gz in range(2456, 2461):
            if gz == 2460:
                ds = (16, 10, 10, 16)
            else:
                ds = (10, 10, 10, 10)
            if self.cur_name((-5254, 52, gz)) in AIR:
                self.put_frame((-5254, 52, gz), "polished_deepslate", "down", ds)

        # Flush stepped floor thresholds & technical cable grates across the airlock vestibule (Y=48)
        for tz in range(2455, 2464):
            self.put_solid((-5257, 48, tz), "polished_deepslate")
        for tz in range(2455, 2461):
            self.put_solid((-5254, 48, tz), "polished_deepslate")
        for tz in range(2456, 2461):
            self.put_solid((-5256, 47, tz), "stone_bricks")
            self.put_solid(
                (-5256, 48, tz),
                "iron_trapdoor",
                facing="west",
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )

        # Technical bulkhead wall linking the two north portal piers (X=-5256..-5255, Z=2454)
        # Leaves north branch Z=2448..2453 (6-wide) AND main airlock throat Z=2456..2463 (8-wide) completely open!
        for bx in (-5256, -5255):
            self.put_solid((bx, 48, 2454), "polished_deepslate")
            self.put_solid((bx, 49, 2454), "magenta_wool")
            self.put_solid((bx, 50, 2454), "stone_bricks")
            self.put_solid((bx, 51, 2454), "stone_bricks")
            self.put_solid((bx, 52, 2454), "polished_deepslate")
            self.put_solid((bx, 53, 2454), "stone_bricks")

        # Recessed south technical alcove between south pier (-5257,2464..2465) and central core (-5255,2464..2465)
        self.put_solid((-5256, 48, 2465), "polished_deepslate")
        self.put_solid((-5256, 49, 2465), "magenta_wool")
        self.put_solid((-5256, 50, 2465), "stone_bricks")
        self.put_solid((-5256, 51, 2465), "stone_bricks")
        self.put_solid((-5256, 52, 2465), "polished_deepslate")
        self.put_solid((-5256, 53, 2465), "stone_bricks")

        # Technical niches tucked flush against solid portal bulkhead walls!
        self.put_solid((-5255, 49, 2462), "polished_deepslate")
        self.put_solid((-5255, 50, 2462), "oxidized_copper")
        self.put_solid((-5255, 51, 2462), "oxidized_copper")
        self.put_solid((-5255, 52, 2462), "oxidized_copper")
        self.put_solid((-5255, 50, 2461), "lever", face="wall", facing="north", powered="false")
        self.place_decor("dian_xiang_5", (-5256, 49, 2464), "north")       # flush inside south recessed alcove!
        self.place_decor("dian_xiang_5", (-5256, 49, 2455), "south")       # flush to north bulkhead under cable tray!
        self.place_decor("sfz_gongjuxiang", (-5255, 49, 2455), "south")    # flush beside north control panel
        self.place_decor("sfz_laji_4", (-5255, 49, 2453), "north")         # flush to north face of bulkhead

        # Continuous 15-block overhead ceiling cable tray (X=-5262..-5248, Y=52, Z=2455, mount=ceiling, axis=x)
        # Links the East tunnel power trunk cleanly through the stepped portal toward Central Hall 4B!
        for cx in range(-5262, -5247):
            # Ensure solid ceiling block above every cable tray segment at Y=53
            if not is_solid_full_wall(self.cur_name((cx, 53, 2455))):
                self.put_solid((cx, 53, 2455), "stone_bricks")
            if self.cur_name((cx, 52, 2455)) in AIR or self.cur_name((cx, 52, 2455)) == "framedblocks:framed_collapsible_block":
                self.put_cable((cx, 52, 2455), axis="x", mount="ceiling")

        # Portal threshold warm lanterns
        for lx, lz in [(-5256, 2456), (-5256, 2461), (-5253, 2456)]:
            if self.cur_name((lx, 52, lz)) in AIR and is_solid_full_wall(self.cur_name((lx, 53, lz))):
                self.put_solid((lx, 52, lz), "lantern", hanging="true", waterlogged="false")

    # =========================================================================
    # D3. STRELOK'S STASH & SHAFT APPROACH (STRICTLY X>=-5240, Z>=2515, Y<=59)
    # =========================================================================
    def build_d3_strelok_stash(self):
        self.part = "d3_strelok_stash"

        # 3A. Discreet approach lantern by the lower ladder entrance (ladder -5231,49..54,2522 100% UNTOUCHED!)
        if self.cur_name((-5232, 52, 2522)) in AIR and is_solid_full_wall(self.cur_name((-5232, 53, 2522))):
            self.put_solid((-5232, 52, 2522), "lantern", hanging="true", waterlogged="false")

        # 3B. NW Sleeping Corner — Improvised Sloped Canvas Awning + Crate Nightstand & Warm Lantern
        # Two timber support posts at (-5224, 55..57, 2517) and (-5222, 55..57, 2517) — clear of bed & cans!
        for px in (-5224, -5222):
            for y in (55, 56, 57):
                self.put_solid((px, y, 2517), "spruce_fence", east="false", north="false", south="false", waterlogged="false", west="false")
        # Continuous sloped green/brown canvas canopy at Y=58 (face="up", resting flush at y=58.0 on the posts & walls!)
        # Slopes smoothly from 6/16 against west wall (-5224) -> 4/16 -> 3/16 -> 2/16 at outer edge (-5222)!
        for cz in (2515, 2516, 2517):
            self.put_frame((-5224, 58, cz), "green_wool", "up", (6, 6, 4, 4))
            self.put_frame((-5223, 58, cz), "brown_wool" if cz == 2516 else "green_wool", "up", (4, 4, 3, 3))
            self.put_frame((-5222, 58, cz), "green_wool", "up", (3, 3, 2, 2))
        # Crate nightstand flush against west wall directly south of bunk bed + glowing warm lantern!
        self.put_solid((-5224, 55, 2518), "spruce_planks")
        self.put_solid((-5224, 56, 2518), "lantern", hanging="false", waterlogged="false")

        # 3C. Command Desk — Warm Side-Table Lantern & Strelok's Leather Briefcase
        # Desk is at (-5218..-5216, 55, 2527); chair at (-5217, 55, 2526); bottle at (-5215, 55, 2526)
        self.put_solid((-5215, 55, 2527), "spruce_planks")
        self.put_solid((-5215, 56, 2527), "lantern", hanging="false", waterlogged="false")
        self.place_decor("sfz_gongwenbao", (-5214, 55, 2527), "north")

        # 3D. Recessed East-Wall Wooden Shelf Niche with Rations, Toolbox & Warm Lantern (X=-5209, Z=2518..2520)
        # Solid back wall at X=-5208 stays inside D3 (X <= -5208)!
        for nz in (2518, 2519, 2520):
            # Solid back wall X=-5208
            self.put_solid((-5208, 55, nz), "stone_bricks")
            self.put_solid((-5208, 56, nz), "bricks")
            self.put_solid((-5208, 57, nz), "bricks")
            # Solid spruce shelf sill at (-5209, 55, nz), open niche cavity at Y=56, spruce header slab at Y=57
            self.put_solid((-5209, 55, nz), "spruce_planks")
            self.put_air((-5209, 56, nz))
            self.put_solid((-5209, 57, nz), "spruce_slab", type="top", waterlogged="false")
        # Place rations, toolbox & warm lantern cleanly on the solid Y=55 spruce shelf sill!
        self.place_decor("sfz_dishangguantou_1", (-5209, 56, 2518), "west")
        self.place_decor("sfz_gongjuxiang", (-5209, 56, 2519), "west")
        self.put_solid((-5209, 56, 2520), "lantern", hanging="false", waterlogged="false")
        # Personal cooking/ration gear on floor right below the shelf
        self.place_decor("sfz_sanluodeshiwu", (-5210, 55, 2518), "west")
        self.place_decor("sfz_dishangmeiqiguan", (-5210, 55, 2519), "west")

        # 3E. SW Gun-Cleaning Bench (X=-5224, Z=2524..2525) right beside the heavy weapon case!
        self.put_solid((-5224, 55, 2524), "spruce_planks")
        self.put_solid((-5224, 55, 2525), "crafting_table")
        self.place_decor("sfz_shouqiang", (-5224, 56, 2524), "east")      # disassembled field pistol
        self.place_decor("sfz_csdanyaoxiang", (-5224, 56, 2525), "east")  # ammo box right beside pistol

        # 3F. SE Tactical Weapon & Expedition Corner (X=-5212..-5210, Z=2527) + East Cubby (-5208, Z=2523..2524)
        self.place_decor("sfz_dishangdeqiyoutong", (-5212, 55, 2527), "north")  # red fuel canister
        self.place_decor("sfz_wqx_11", (-5211, 55, 2527), "north")              # dark tactical weapon case
        self.place_decor("sfz_dengshanbao_2", (-5210, 55, 2527), "north")       # field expedition pack
        # Rear hidden supply cubby (-5208, Z=2523..2524)
        self.put_solid((-5208, 55, 2524), "spruce_planks")
        self.place_decor("sfz_dishangguantou_1", (-5208, 56, 2524), "west")
        self.place_decor("sfz_zhixiang", (-5208, 55, 2523), "west")

    def build(self):
        self.build_d1_gallery_and_ent3()
        self.build_d2_east_tunnel()
        self.build_d3_strelok_stash()
        return self


# =============================================================================
# WORLDVIEW ADAPTER FOR DRY-RUN ASSERTIONS
# =============================================================================
class _PlanEntitiesView:
    def __init__(self, plan: TunnelEnrichPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


class _PlanWorldAdapter:
    def __init__(self, plan: TunnelEnrichPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


# =============================================================================
# COMPREHENSIVE 3D GEOMETRY, CABLE, FLOATING & BFS ASSERTIONS
# =============================================================================
def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "CHECK") -> dict:
    is_plan = isinstance(view_or_plan, TunnelEnrichPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    def bprops(pos):
        return view_or_plan.cur_props(pos) if is_plan else get(view_or_plan.block(pos), "Properties", {})

    # 1. Strict subzone boundary check on all edits (PLAN mode)
    if is_plan:
        for pos in view_or_plan.edits:
            assert in_subzone(pos) is not None, f"[{label}] Edit outside D1/D2/D3: {pos}"
            assert not is_in_part1(*pos), f"[{label}] Edit inside Part 1: {pos}"

    # 2. Full Pass B assertions (Part 1 protected 6/6, Strelok ladder & entry, all 4 shafts 3D BFS,
    #    lower+stash 3D visual-vs-wall, prop-vs-prop, proxies, chairs, cabinets)
    report = run_pass_b_assertions(adapter, geom, label=label)

    # 3. Zero signs & zero banned materials anywhere in D1, D2, D3
    bad_blocks = []
    for zname, (x0, x1, y0, y1, z0, z1) in SUBZONES.items():
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    n = bname((x, y, z))
                    if "sign" in n or n in BANNED_MATERIALS:
                        bad_blocks.append((zname, (x, y, z), n))
    assert not bad_blocks, f"[{label}] Forbidden signs or banned materials in D1/D2/D3: {bad_blocks[:10]}"
    report["zero_signs_and_banned"] = "PASS (0 signs, 0 barrel/coal_block)"

    # 4. Cable continuity check: ZERO raidpack:bunker_cable connected components < 5 blocks across D1/D2/D3
    cable_cells = set()
    for _zname, (x0, x1, y0, y1, z0, z1) in SUBZONES.items():
        # Include 1-block border around subzone so continuous cables crossing Z=2378 or X=-5265 are measured whole
        for x in range(x0 - 2, x1 + 3):
            for y in range(y0, y1 + 1):
                for z in range(z0 - 2, z1 + 3):
                    if bname((x, y, z)) == "raidpack:bunker_cable":
                        cable_cells.add((x, y, z))
    visited_c = set()
    short_cables = []
    cable_run_lengths = []
    for c in sorted(cable_cells):
        if c in visited_c:
            continue
        comp = []
        dq = deque([c])
        visited_c.add(c)
        while dq:
            cx, cy, cz = dq.popleft()
            comp.append((cx, cy, cz))
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (cx + dx, cy + dy, cz + dz)
                if nb in cable_cells and nb not in visited_c:
                    visited_c.add(nb)
                    dq.append(nb)
        # Only audit components that intersect D1/D2/D3
        if any(in_subzone(p) is not None for p in comp):
            cable_run_lengths.append(len(comp))
            if len(comp) < 5:
                short_cables.append((len(comp), comp))
    assert not short_cables, f"[{label}] Cable stubs (<5 blocks) found in D1/D2/D3: {short_cables}"
    report["cable_continuity"] = f"PASS ({len(cable_run_lengths)} runs, lengths={sorted(cable_run_lengths)}, min>=5)"

    # 5. Full 3D ZCraft prop audit across ALL of D1, D2, D3 (including Y=64..74 Gallery & Vestibule!)
    #    Checks: missing proxies, visual-vs-wall overlap, prop-vs-prop overlap, blocked cabinet fronts,
    #    AND exact floating/overhang/ceiling-detached support via audit_floating_props logic!
    EPS = 0.08
    all_props = []
    seen_prop_pos = set()
    for _zname, (x0, x1, y0, y1, z0, z1) in SUBZONES.items():
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    if (x, y, z) in seen_prop_pos:
                        continue
                    n = bname((x, y, z))
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        seen_prop_pos.add((x, y, z))
                        pid = n.split(":", 1)[1]
                        fac = get(bprops((x, y, z)), "facing", "north")
                        all_props.append((x, y, z, pid, fac))

    shape_cache = afp.load_shape_cache()
    wall_overlaps = []
    missing_proxies = []
    prop_world_boxes = []
    blocked_fronts = []
    floating_defects = []
    rack_kw = ("huojia", "tiejiazi", "yaojiazi", "wenjiangui", "zi_liao_gui", "yi_liao_gui", "baoxian", "dian_xiang")

    for ax, ay, az, pid, fac in all_props:
        # 5a. Proxies
        for dx, dy, dz in geom.shape_cells(pid, fac):
            if (dx, dy, dz) != (0, 0, 0):
                q = (ax + dx, ay + dy, az + dz)
                if bname(q) != "zcraft_decorations:collision_proxy":
                    missing_proxies.append(((ax, ay, az), pid, fac, q, bname(q)))

        # 5b. Visual boxes vs solid walls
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
                min(b[0] for b in wboxes), min(b[1] for b in wboxes), min(b[2] for b in wboxes),
                max(b[3] for b in wboxes), max(b[4] for b in wboxes), max(b[5] for b in wboxes),
            )
            prop_world_boxes.append((ax, ay, az, pid, fac, wboxes, va))

        # 5c. Cabinet front clearance
        if any(k in pid for k in rack_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            if front not in AIR:
                blocked_fronts.append(((ax, ay, az), pid, fac, front))

        # 5d. Exact floating / ceiling-detached / proxy-tabletop check
        boxes = afp.get_prop_boxes(shape_cache, pid, fac)
        if boxes:
            min_x = min(b[0] for b in boxes)
            min_y = min(b[1] for b in boxes)
            min_z = min(b[2] for b in boxes)
            max_x = max(b[3] for b in boxes)
            max_y = max(b[4] for b in boxes)
            max_z = max(b[5] for b in boxes)
            if pid in afp.CEILING_FIXTURES or (min_y >= 0.55 and max_y >= 0.88):
                ceil_by = ay + math.floor(max_y + 0.08)
                if ceil_by == ay:
                    ceil_by = ay + 1
                if bname((ax, ceil_by, az)) in afp.NON_SOLID:
                    floating_defects.append(("CEILING_DETACHED", (ax, ay, az), pid, fac, bname((ax, ceil_by, az))))
            else:
                # Never allow support solely from collision_proxy!
                below_anchor = bname((ax, ay - 1, az))
                if below_anchor == "zcraft_decorations:collision_proxy":
                    # Must have real ZCraft tabletop surface directly underneath (checked via find_support_below)
                    sup = afp.find_support_below(adapter, shape_cache, ax + 0.5, ay + min_y, az + 0.5)
                    if sup is None or (ay + min_y - sup) > 0.14:
                        floating_defects.append(("PROXY_FLOATING", (ax, ay, az), pid, fac, sup))
                # Check foot sample points
                cx_m = ax + (min_x + max_x) * 0.5
                cz_m = az + (min_z + max_z) * 0.5
                wy_foot = ay + min_y
                sup_c = afp.find_support_below(adapter, shape_cache, cx_m, wy_foot, cz_m)
                if sup_c is None or (wy_foot - sup_c) > 0.14:
                    floating_defects.append(("FLOATING", (ax, ay, az), pid, fac, round(wy_foot - sup_c, 3) if sup_c is not None else None))

    # 5e. Prop-vs-prop 3D visual overlaps across ALL D1/D2/D3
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

    assert not missing_proxies, f"[{label}] Missing proxies in D1/D2/D3: {missing_proxies[:10]}"
    assert not wall_overlaps, f"[{label}] 3D wall overlaps in D1/D2/D3: {wall_overlaps[:10]}"
    assert not prop_overlaps, f"[{label}] 3D prop overlaps in D1/D2/D3: {prop_overlaps[:10]}"
    assert not blocked_fronts, f"[{label}] Blocked cabinet fronts in D1/D2/D3: {blocked_fronts[:10]}"
    assert not floating_defects, f"[{label}] Floating/detached props in D1/D2/D3: {floating_defects[:10]}"
    report["d1_d2_d3_props_3d_audit"] = f"PASS ({len(all_props)} props: 0 wall clips, 0 prop overlaps, 0 missing proxies, 0 floating)"

    # 5f. Structural attachment & static-water containment audit on all placed features
    if is_plan:
        bad_attach = []
        water_leaks = []
        opp = {"north": (0, 1), "south": (0, -1), "west": (1, 0), "east": (-1, 0)}
        for pos, blk in view_or_plan.edits.items():
            x, y, z = pos
            n = get(blk, "Name")
            p = get(blk, "Properties", {})
            if n == "minecraft:lantern":
                if get(p, "hanging", "false") == "true":
                    if not is_solid_full_wall(bname((x, y + 1, z))):
                        bad_attach.append(("hanging_lantern", pos, bname((x, y + 1, z))))
                else:
                    below = bname((x, y - 1, z))
                    if not (is_solid_full_wall(below) or "wall" in below or "fence" in below):
                        bad_attach.append(("standing_lantern", pos, below))
            elif n == "minecraft:lever" and get(p, "face") == "wall":
                dx, dz = opp[get(p, "facing", "north")]
                back = bname((x + dx, y, z + dz))
                if not is_solid_full_wall(back):
                    bad_attach.append(("wall_lever", pos, back))
            elif n == "framedblocks:framed_collapsible_block":
                face = get(p, "face", "down")
                if face == "down" and not is_solid_full_wall(bname((x, y + 1, z))):
                    bad_attach.append(("framed_down_no_ceiling", pos, bname((x, y + 1, z))))
            elif n.startswith("zcraft_decorations:dian_xiang_"):
                dx, dz = opp[get(p, "facing", "north")]
                back = bname((x + dx, y, z + dz))
                if not is_solid_full_wall(back):
                    bad_attach.append(("cabinet_no_wall_back", pos, back))
            elif n == "minecraft:water" or get(p, "waterlogged") == "true":
                if bname((x, y - 1, z)) in AIR:
                    water_leaks.append(("bottom_air", pos))
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nb = bname((x + dx, y, z + dz))
                    if nb in AIR:
                        water_leaks.append(("side_air", pos, (x + dx, y, z + dz)))
        assert not bad_attach, f"[{label}] Structural attachment defects: {bad_attach[:10]}"
        assert not water_leaks, f"[{label}] Uncontained water leaks: {water_leaks[:10]}"
        report["structural_attachments_and_water"] = "PASS (0 detached lanterns/levers/frames/cabinets, 0 water leaks)"

    # 6. Corridor Width >= 2 & Height >= 3 Horizontal BFS Passability Checks!
    def walkable_floor_cell(x: int, fy: int, z: int) -> bool:
        """True if (x, fy, z) is a flat walkable floor (top at fy+1.0) with 3 full clear air blocks fy+1..fy+3."""
        fl = bname((x, fy, z))
        fl_ok = False
        if is_solid_full_wall(fl):
            fl_ok = True
        elif fl.endswith("_trapdoor"):
            p = bprops((x, fy, z))
            fl_ok = get(p, "half", "bottom") == "top" and get(p, "open", "false") == "false"
        elif fl.endswith("_slab"):
            p = bprops((x, fy, z))
            fl_ok = get(p, "type", "bottom") in ("top", "double")
        if not fl_ok:
            return False
        for dy in (1, 2, 3):
            n = bname((x, fy + dy, z))
            if n not in AIR and n != "raidpack:bunker_cable":
                return False
        return True

    def corridor_2x3_bfs(
        name: str,
        fy: int,
        x0: int,
        x1: int,
        z0: int,
        z1: int,
        start_pair: tuple[tuple[int, int], tuple[int, int]],
        goal_cells: set[tuple[int, int]],
    ) -> str:
        """BFS of a 2-block-wide x 3-block-tall corridor envelope (either 2x1 along X or 1x2 along Z)."""
        def state_ok(a: tuple[int, int], b: tuple[int, int]) -> bool:
            return (
                x0 <= a[0] <= x1 and z0 <= a[1] <= z1
                and x0 <= b[0] <= x1 and z0 <= b[1] <= z1
                and walkable_floor_cell(a[0], fy, a[1])
                and walkable_floor_cell(b[0], fy, b[1])
            )

        def canon(a, b):
            return (a, b) if a <= b else (b, a)

        st0 = canon(*start_pair)
        assert state_ok(*st0), f"[{label}] Corridor {name} start {st0} not 2x3 clear!"
        vis = {st0}
        dq = deque([st0])
        reached = False
        while dq:
            a, b = dq.popleft()
            if a in goal_cells or b in goal_cells:
                reached = True
                break
            # Slide both cells together in 4 directions
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                na, nb = (a[0] + dx, a[1] + dz), (b[0] + dx, b[1] + dz)
                nst = canon(na, nb)
                if nst not in vis and state_ok(*nst):
                    vis.add(nst)
                    dq.append(nst)
            # Pivot 90 degrees around either cell (allows turning corners cleanly with >=2 width!)
            for pivot, other in ((a, b), (b, a)):
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    cand = (pivot[0] + dx, pivot[1] + dz)
                    if cand != other:
                        # Require the diagonal corner cell to also be clear so the 2-wide turn doesn't squeeze!
                        diag = (other[0] + dx, other[1] + dz)
                        nst = canon(pivot, cand)
                        if nst not in vis and state_ok(*nst) and walkable_floor_cell(diag[0], fy, diag[1]):
                            vis.add(nst)
                            dq.append(nst)
        assert reached, f"[{label}] Corridor {name} FAILED width>=2 x height>=3 BFS! Visited {len(vis)} states."
        return f"PASS (width>=2, height>=3, {len(vis)} states)"

    bfs_results = {}
    # 6a. Full 92m Drainage Gallery (Z=2379 -> Z=2463)
    bfs_results["gallery_92m_full"] = corridor_2x3_bfs(
        "92m Drainage Gallery", 63, -5150, -5147, 2379, 2463,
        ((-5149, 2379), (-5148, 2379)), {(-5149, 2463), (-5148, 2463)},
    )
    # 6b. Gallery to Entrance #3 Shaft Top (Z=2379 -> (-5155, 2457..2458))
    bfs_results["gallery_to_ent3_shaft"] = corridor_2x3_bfs(
        "Gallery -> Ent#3 Shaft", 63, -5160, -5147, 2379, 2460,
        ((-5149, 2379), (-5148, 2379)), {(-5155, 2457), (-5155, 2458)},
    )
    # 6c. Full 108m Lower East Tunnel: SE Shaft bottom (-5158, 2456..2457) -> Main Hall 4B seam (-5264, 2461..2464)
    bfs_results["east_tunnel_108m_to_4b"] = corridor_2x3_bfs(
        "108m East Tunnel -> Hall 4B", 48, -5264, -5156, 2448, 2477,
        ((-5158, 2456), (-5158, 2457)), {(-5264, 2461), (-5264, 2462), (-5264, 2463)},
    )
    # 6d. East Tunnel -> North Branch (Z=2448) & South Branch (Z=2477)
    bfs_results["east_tunnel_to_north_branch"] = corridor_2x3_bfs(
        "East Tunnel -> North Branch", 48, -5264, -5156, 2448, 2477,
        ((-5158, 2456), (-5158, 2457)), {(-5250, 2448), (-5249, 2448), (-5248, 2448)},
    )
    bfs_results["east_tunnel_to_south_branch"] = corridor_2x3_bfs(
        "East Tunnel -> South Branch", 48, -5264, -5156, 2448, 2477,
        ((-5158, 2456), (-5158, 2457)), {(-5225, 2477), (-5224, 2477), (-5223, 2477)},
    )
    # 6e. Strelok's Stash interior main E-W circulation (width>=2, height>=3)
    bfs_results["strelok_stash_interior"] = corridor_2x3_bfs(
        "Strelok Stash Interior", 54, -5230, -5210, 2515, 2527,
        ((-5229, 2521), (-5229, 2522)), {(-5212, 2521), (-5212, 2522)},
    )
    report["corridor_2x3_bfs"] = bfs_results

    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Safely write tunnel enrichments to saves/projecty-world")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = TunnelEnrichPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Tunnels & Strelok Stash Enrichment ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Stats: {dict(plan.stats)}")
    print("  Automated Assertions (PLAN):")
    for k, v in report.items():
        print(f"    - {k}: {v}")

    if not args.apply:
        print("\nDry-run passed ALL assertions! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-lab-tunnels-enrich-{ts}"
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
