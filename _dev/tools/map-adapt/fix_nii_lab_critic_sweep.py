"""Surgical critic-sweep remediation for NII Agroprom Underground Laboratory in saves/projecty-world.

Resolves ALL 8 findings reported by the independent browser critic across the underground complex,
while strictly preserving approved Part 1 (-5193..-5145, Z=2323..2378, Y=55..69), all 6 protected
Part 1 doors/safes, Pass A corridor fixes, Pass B Strelok's Stash & 3D furniture fixes, and
West Spiral Tower Y=62 landing fixes:

  1. Far South Control Hall (-5278..-5224, Y=48..52, Z=2547..2605):
     - Relocates lone aisle safe sfz_baoxiangui (-5274,49,2574) flush to west wall (-5277,49,2573, east).
     - Relocates island desk dian_nao_zhuo (-5272,49,2576) + chair (-5272,49,2577) + papers (-5270,49,2577)
       into a proper wall-backed workstation along north wall Z=2571: desk (-5266,49,2572, south),
       chair (-5266,49,2573, north), papers (-5268,49,2572, south).
     - Moves open-floor shelf huo_jia_3 (-5260,49,2584) back against solid south wall (-5262,49,2588, north)
       and shifts aisle litter (-5260,49,2582) beside it (-5264,49,2588, north).
     - Adds proper chair sfz_dengzi (-5274,49,2582, south) facing the west-wall desk (-5274,49,2583).
     - Clears entire east checkpoint corridor center aisle (Z=2585..2587):
       * sfz_cangkuxiangzi (-5248,49,2585) -> flush to south wall (-5248,49,2589, north)
       * sfz_daxingwuqixiang (-5246,49,2586) -> behind north checkpoint line (-5250,49,2583, south)
       * dian_xiang_6 (-5242,49,2584) -> flush to north wall (-5241,49,2583, south)
       * sfz_tiejiazi (-5236,49,2584) -> flush to north wall (-5236,49,2583, south)
       * sfz_gongjuxiang (-5238,49,2586) -> flush to north wall (-5238,49,2583, south)
       * sfz_youtong (-5234,49,2588) -> flush to north wall (-5234,49,2583, south) + cleans clay stain under old spot
       * sfz_laji_5 (-5246,49,2584) -> beside desk at north wall (-5247,49,2583, south)
     - Purges ALL dangling/open-ended raidpack:bunker_cable runs in the Far South Control Hall.

  2. South Quarantine Medbay (-5270..-5244, Y=48..52, Z=2532..2546):
     - Relocates center-aisle exam desk sfz_zmzhuozi (-5262,49,2538) + red medical bag sfz_yiliaoxiangzi
       (-5263,50,2538) + clipboard sfz_wenjian_35 (-5262,50,2538) flush to west wall SW corner:
       desk (-5270,49,2542, east), bag (-5270,50,2542, east), clipboard (-5270,50,2541, east).
     - Clears all 6 aisle litter/trash props along Z=2540 (-5267..-5262) into coherent wall/corner clusters
       around the SW corner and between bed heads, leaving central aisle Z=2536..2542 100% open.
     - Relocates cryo/analyzer unit yao_xiang_2 (-5251,49,2538) away from east doorway to north wall
       (-5253,49,2533, south), moving barrel du_yao_tong_1 (-5253,49,2533) cleanly to (-5258,49,2545, north).
     - Removes redundant double girder at east doorway X=-5250 (Z=2540..2542), keeping single centered girder
       at X=-5248; removes contrasting andesite plinth patches & exterior dark_prismarine bleed around
       south wall / east opening (-5245..-5246, -5258, -5266, -5269, -5271).

  3. Warehouse 4C (-5313..-5271, Y=48..53, Z=2463..2494):
     - Relocates all lone aisle crates/cases flush to walls/racks:
       * sfz_cangkuxiangzi (-5294,49,2470) -> west wall (-5311,49,2470, east)
       * sfz_cangkuxiangzi (-5280,49,2472) -> north rack line (-5283,49,2464, south)
       * sfz_cangkuxiangzi (-5300,49,2480) -> SW wall (-5309,49,2481, east)
       * sfz_cangkuxiangzi (-5286,49,2480) -> SE wall (-5287,49,2487, west)
       * sfz_gongjuxiang (-5282,49,2476) -> rack line (-5286,49,2476, north)
     - Moves 3-barrel stack you_tong_1 (-5293,49,2484) out of south aisle to SE corner (-5291,49,2490, north).
     - Cleans stray redstone_block patches & west wall green_wool/white_concrete bleed at 4B/4C seam.

  4. Central Hall 4B (-5313..-5266, Y=48..53, Z=2425..2462):
     - Removes dangling 4-block west-wall bunker_cable (-5305,51,2446..2449).
     - Moves tall cabinet sfz_wenjiangui (-5298,49,2445) away from central pillar to solid west wall
       (-5305,49,2447, east).
     - Moves white pipe stack shui_guan_1 (-5292,49,2447) from open floor beside grate to west wall
       (-5307,49,2456, north).
     - Moves island laptop desk sfz_zmzhuozi (-5295,49,2439) + bi_ji_ben + sfz_wenjian_35 + chair
       to solid west wall (-5300,49,2433, east) with chair (-5299,49,2433, west) facing desk.
     - Replaces ALL mint green_wool / white_concrete stripes across 4B perimeter walls & internal columns
       with unified bunker concrete (stone_bricks on walls, gray_wool on columns).
     - Replaces stray clay floor patches under yellow radiation barrels & center 4B floor with smooth_stone.

  5. Lower East Tunnel & Checkpoint (-5263..-5155, Y=48..52, Z=2448..2477):
     - Relocates lone aisle ammo box sfz_csdanyaoxiang (-5210,49,2463) to north checkpoint wall
       (-5202,49,2459, south) right beside barricade sfz_xiao_sha_qiang.
     - Replaces all 24 beige sandstone wall blocks (-5249..-5241, Y=51..52, Z=2454..2469), raw stone
       patch (-5246,51..52,2457), stray redstone_block, and legacy blue_wool patches with bunker concrete.

  6. 92m Drainage Gallery & Entrance #3 Vestibule (-5160..-5145, Y=63..68, Z=2379..2463, STRICTLY Z >= 2379):
     - Removes dangling 4-block vestibule cable (-5154..-5151, 66, 2453).
     - Replaces all 8 yellow-blue white_glazed_terracotta patches (X=-5151, Y=65, Z=2379..2463) and
       blue_wool (-5153,64,2461) with stone_bricks.
     - Replaces all mint green_wool (Y=65) & white_concrete (Y=66) stripes along X=-5151 and X=-5146
       (strictly Z >= 2379, outside Part 1) with raw drainage bunker concrete (stone_bricks).

  7. Strelok's Stash Shaft (-5236..-5225, Y=48..59, Z=2518..2525):
     - Removes dangling cable run (-5236..-5230, 51, 2520) in the upper corner of the shaft approach.
     - Replaces stray legacy jungle_planks (-5226, 57, 2524) with stone_bricks.

  8. West Spiral Tower (-5200..-5193, Y=48..72, Z=2353..2359, strictly avoiding Part 1 Y=55..69 X>=-5193):
     - Top (Y=68..71): removes dead walled-off surface hatch stubs at (-5195..-5193, 70..71, 2356..2358),
       removes buried Y=69 chiseled_quartz_block ring -> dirt, unifies Y=68 ceiling -> solid stone_bricks,
       removes 4 floating iron_bars over bottom slabs at Y=54 & Y=58 (-5196..-5195, 54/58, 2355), and
       replaces hidden redstone_block (-5200,63,2356) -> stone.
     - Base (Y=48..53): strips all legacy outer-ring cobblestone_slab & nether_brick_fence clutter
       (X=-5199, Z=2353, Z=2359), removes water puddles (-5196..-5194,49,2358..2359), replaces Y=48
       dirt (-5193,48,2353..2359) -> stone_bricks, removes stray half-slab stubs (-5194,51,2358) &
       (-5198,52,2358), relocates under-stair trash (-5195,49,2357) -> (-5198,49,2355), seals the
       1-block crawl slit under the lower treads (-5196..-5194, 49, 2356..2358 & -5196, 50, 2357..2358)
       with clean concrete support (magenta_wool Y=49, stone_bricks Y=50), and squares off the Y=53
       shaft ceiling collar cleanly while preserving full 3D spiral BFS reachability (Y=49 -> 62).

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp update, and full read-back verification.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile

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
)
from fix_nii_lab_strelok_pass_b import (  # noqa: E402
    BANNED_MATERIALS,
    PART1_PROTECTED_DOORS_AND_SAFES,
    PROTECTED_SPECIAL_POS,
    ZCraftGeometryDB,
    acquire_session_lock,
    is_in_part1,
    is_solid_full_wall,
    patch_mca_timestamps,
    release_session_lock,
    run_all_assertions as run_pass_b_assertions,
)
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"


class CriticSweepPlan:
    def __init__(self, view: WorldView, geom: ZCraftGeometryDB):
        self.view = view
        self.geom = geom
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.stats: dict[str, int] = Counter()
        self.relocations: list[str] = []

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

    def move_decor(
        self,
        old_pos: tuple[int, int, int],
        expected_pid: str,
        new_pos: tuple[int, int, int],
        new_facing: str,
        allow_tabletop: bool = False,
    ):
        cur = self.cur_name(old_pos)
        if cur != f"zcraft_decorations:{expected_pid}":
            raise ValueError(f"Expected zcraft_decorations:{expected_pid} at {old_pos}, found {cur}")
        self.remove_decor(old_pos)
        self.place_decor(expected_pid, new_pos, new_facing, allow_tabletop=allow_tabletop)
        self.stats["props_relocated"] += 1
        self.relocations.append(f"{expected_pid}: {old_pos} -> {new_pos} ({new_facing})")

    # =========================================================================
    # 1. FAR SOUTH CONTROL HALL (-5278..-5224, Y=48..52, Z=2547..2605)
    # =========================================================================
    def fix_far_south_control_hall(self):
        self.part = "1_far_south_hall"

        # 1A. Safe out of main aisle -> flush to west wall corner, facing east into dispatch room
        self.move_decor((-5274, 49, 2574), "sfz_baoxiangui", (-5277, 49, 2573), "east")

        # 1B. Island computer desk + chair + papers -> clean workstation flush against north wall Z=2571
        self.remove_decor((-5272, 49, 2577))  # sfz_dengzi
        self.remove_decor((-5272, 49, 2576))  # dian_nao_zhuo
        self.remove_decor((-5270, 49, 2577))  # sfz_wenjian_33
        self.place_decor("dian_nao_zhuo", (-5266, 49, 2572), "south")
        self.place_decor("sfz_dengzi", (-5266, 49, 2573), "north")
        self.place_decor("sfz_wenjian_33", (-5268, 49, 2572), "south")
        self.stats["props_relocated"] += 3

        # 1C. Open-floor shelf huo_jia_3 -> flush against solid south wall Z=2589, facing north into hall
        self.move_decor((-5260, 49, 2584), "huo_jia_3", (-5262, 49, 2588), "north")
        self.move_decor((-5260, 49, 2582), "sfz_laji_4", (-5264, 49, 2588), "north")

        # 1D. Add proper chair facing the west-wall desk (-5274, 49, 2583, facing=north)
        self.place_decor("sfz_dengzi", (-5274, 49, 2582), "south")
        self.stats["props_added"] += 1

        # 1E. Clear entire East Checkpoint Corridor center aisle (Z=2585..2587) -> flush to N/S walls!
        self.move_decor((-5248, 49, 2585), "sfz_cangkuxiangzi", (-5248, 49, 2589), "north")
        self.move_decor((-5246, 49, 2586), "sfz_daxingwuqixiang", (-5250, 49, 2583), "south")
        self.move_decor((-5242, 49, 2584), "dian_xiang_6", (-5241, 49, 2583), "south")
        self.move_decor((-5236, 49, 2584), "sfz_tiejiazi", (-5236, 49, 2583), "south")
        self.move_decor((-5238, 49, 2586), "sfz_gongjuxiang", (-5238, 49, 2583), "south")
        self.move_decor((-5234, 49, 2588), "sfz_youtong", (-5234, 49, 2583), "south")
        # Move litter away from under guard desk/chair legs to wall beside desk
        self.move_decor((-5246, 49, 2584), "sfz_laji_5", (-5247, 49, 2583), "south")

        # Clean clay oil stain in center aisle where the old barrel stood (-5234..-5233, 48, 2587..2588)
        for p in [(-5234, 48, 2587), (-5234, 48, 2588), (-5233, 48, 2588)]:
            if self.cur_name(p) == "minecraft:clay":
                self.put_solid(p, "smooth_stone")
                self.stats["floor_stains_cleaned"] += 1

        # 1F. Purge ALL open-ended / dangling raidpack:bunker_cable stubs in Far South Control Hall
        for x in range(-5278, -5224):
            for z in range(2570, 2595):
                for y in (50, 51):
                    if self.cur_name((x, y, z)) == "raidpack:bunker_cable":
                        self.put_air((x, y, z))
                        self.stats["cables_purged"] += 1

    # =========================================================================
    # 2. SOUTH QUARANTINE MEDBAY (-5270..-5244, Y=48..52, Z=2532..2546)
    # =========================================================================
    def fix_medbay(self):
        self.part = "2_medbay"

        # 2A. Relocate center-aisle exam desk + red medical bag + clipboard -> flush to SW west wall X=-5271
        self.remove_decor((-5263, 50, 2538))  # sfz_yiliaoxiangzi
        self.remove_decor((-5262, 50, 2538))  # sfz_wenjian_35
        self.remove_decor((-5262, 49, 2538))  # sfz_zmzhuozi
        self.place_decor("sfz_zmzhuozi", (-5270, 49, 2542), "east")
        self.place_decor("sfz_yiliaoxiangzi", (-5270, 50, 2542), "east", allow_tabletop=True)
        self.place_decor("sfz_wenjian_35", (-5270, 50, 2541), "east", allow_tabletop=True)
        self.stats["props_relocated"] += 3

        # 2B. Clear ALL 6 aisle litter/trash props along Z=2540 -> coherent wall/corner clusters
        self.move_decor((-5263, 49, 2540), "sfz_lajidai", (-5270, 49, 2544), "east")
        self.move_decor((-5265, 49, 2540), "sfz_laji_4", (-5269, 49, 2545), "north")
        self.move_decor((-5262, 49, 2540), "sfz_wenjian_33", (-5270, 49, 2545), "east")
        self.move_decor((-5267, 49, 2540), "sfz_sanluoyaopin", (-5264, 49, 2545), "north")
        self.move_decor((-5266, 49, 2540), "sfz_sanluoyaopin_2", (-5263, 49, 2545), "north")
        self.move_decor((-5264, 49, 2540), "sfz_laji_3", (-5264, 49, 2533), "south")

        # 2C. Move blue cryo/analyzer unit yao_xiang_2 away from east doorway -> north wall Z=2532
        self.move_decor((-5253, 49, 2533), "du_yao_tong_1", (-5258, 49, 2544), "north")
        self.move_decor((-5251, 49, 2538), "yao_xiang_2", (-5253, 49, 2533), "south")

        # 2D. Remove redundant double girder at X=-5250 (Z=2540..2542), leaving single clean centered
        #     girder at X=-5248 across the widened 3-block east doorway!
        for z in (2540, 2541, 2542):
            if self.cur_name((-5250, 52, z)) == "framedblocks:framed_collapsible_block":
                self.put_air((-5250, 52, z))
                self.stats["redundant_frames_removed"] += 1

        # 2E. Fix contrasting andesite plinth patches & exterior dark_prismarine bleed on south wall / east opening
        for p in [
            (-5271, 49, 2540),
            (-5269, 49, 2546),
            (-5266, 49, 2546),
            (-5258, 49, 2546),
            (-5246, 49, 2536),
            (-5245, 49, 2543),
        ]:
            if self.cur_name(p) == "minecraft:andesite":
                self.put_solid(p, "magenta_wool")
                self.stats["wall_patches_fixed"] += 1

        # Clean dark_prismarine bleed facing the concrete east corridor (outside Medbay)
        for p in [(-5245, 50, 2543)] + [(-5246, 50, z) for z in range(2533, 2538)]:
            if self.cur_name(p) == "minecraft:dark_prismarine":
                self.put_solid(p, "stone_bricks")
                self.stats["wall_patches_fixed"] += 1

    # =========================================================================
    # 3. WAREHOUSE 4C (-5313..-5271, Y=48..53, Z=2463..2494)
    # =========================================================================
    def fix_warehouse_4c(self):
        self.part = "3_warehouse_4c"

        # 3A. Move ALL lone aisle crates & cases flush against racks or solid walls
        self.move_decor((-5294, 49, 2470), "sfz_cangkuxiangzi", (-5311, 49, 2470), "east")
        self.move_decor((-5280, 49, 2472), "sfz_cangkuxiangzi", (-5283, 49, 2464), "south")
        self.move_decor((-5300, 49, 2480), "sfz_cangkuxiangzi", (-5309, 49, 2481), "east")
        self.move_decor((-5286, 49, 2480), "sfz_cangkuxiangzi", (-5284, 49, 2480), "west")
        self.move_decor((-5282, 49, 2476), "sfz_gongjuxiang", (-5285, 49, 2476), "north")

        # 3B. Move 3-barrel stack you_tong_1 out of south aisle into SE corner flush against wall
        self.move_decor((-5293, 49, 2484), "you_tong_1", (-5294, 49, 2490), "north")

        # 3C. Clean stray redstone_block patches in Warehouse 4C walls
        for p, mat in [((-5307, 52, 2487), "chiseled_quartz_block"), ((-5275, 51, 2470), "stone_bricks")]:
            if self.cur_name(p) == "minecraft:redstone_block":
                self.put_solid(p, mat)
                self.stats["wall_patches_fixed"] += 1

    # =========================================================================
    # 4. CENTRAL HALL 4B (-5313..-5266, Y=48..53, Z=2425..2462)
    # =========================================================================
    def fix_central_hall_4b(self):
        self.part = "4_central_hall_4b"

        # 4A. Remove dangling 4-block west-wall bunker_cable (-5305, 51, 2446..2449)
        for z in range(2446, 2450):
            if self.cur_name((-5305, 51, z)) == "raidpack:bunker_cable":
                self.put_air((-5305, 51, z))
                self.stats["cables_purged"] += 1

        # 4B. Move tall cabinet sfz_wenjiangui off central pillar -> solid west wall X=-5306
        self.move_decor((-5298, 49, 2445), "sfz_wenjiangui", (-5305, 49, 2447), "east")

        # 4C. Move white pipe stack shui_guan_1 from open floor beside grate -> solid west wall X=-5308
        self.move_decor((-5292, 49, 2447), "shui_guan_1", (-5307, 49, 2456), "north")

        # 4D. Move island dark laptop desk + laptop + papers + chair -> solid west wall X=-5301
        self.remove_decor((-5296, 50, 2439))  # bi_ji_ben
        self.remove_decor((-5295, 50, 2439))  # sfz_wenjian_35
        self.remove_decor((-5295, 49, 2440))  # sfz_dengzi
        self.remove_decor((-5295, 49, 2439))  # sfz_zmzhuozi
        self.place_decor("sfz_zmzhuozi", (-5300, 49, 2433), "east")
        self.place_decor("bi_ji_ben", (-5300, 50, 2433), "east", allow_tabletop=True)
        self.place_decor("sfz_wenjian_35", (-5300, 50, 2432), "east", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5299, 49, 2433), "west")
        self.stats["props_relocated"] += 4

        # 4E. Replace ALL mint green_wool / white_concrete stripes across 4B walls & internal columns
        #     with unified bunker concrete (gray_wool on freestanding columns, stone_bricks on walls)!
        internal_columns = {(-5300, 2456), (-5297, 2445), (-5293, 2432), (-5284, 2435)}
        for x in range(-5315, -5264):
            for z in range(2424, 2494):
                for y in (50, 51):
                    n = self.cur_name((x, y, z))
                    if n in ("minecraft:green_wool", "minecraft:white_concrete"):
                        mat = "gray_wool" if (x, z) in internal_columns else "stone_bricks"
                        self.put_solid((x, y, z), mat)
                        self.stats["mint_white_stripes_cleaned"] += 1
        # Also unify Y=52 cap of those 4 freestanding columns to gray_wool (matching other pilasters)
        for cx, cz in internal_columns:
            if self.cur_name((cx, 52, cz)) == "minecraft:chiseled_quartz_block":
                self.put_solid((cx, 52, cz), "gray_wool")
        # Also clean stray andesite plinth spots on 4B west wall -> magenta_wool
        for x in range(-5314, -5304):
            for z in range(2445, 2472):
                if self.cur_name((x, 49, z)) == "minecraft:andesite":
                    self.put_solid((x, 49, z), "magenta_wool")
                    self.stats["wall_patches_fixed"] += 1

        # 4F. Replace stray clay floor tiles under yellow radiation barrels & center 4B floor -> smooth_stone
        for p in [
            (-5298, 48, 2454), (-5298, 48, 2455), (-5297, 48, 2454),
            (-5282, 48, 2454), (-5282, 48, 2455), (-5281, 48, 2454),
            (-5290, 48, 2443), (-5289, 48, 2443),
            (-5282, 48, 2446), (-5282, 48, 2447), (-5281, 48, 2446),
        ]:
            if self.cur_name(p) == "minecraft:clay":
                self.put_solid(p, "smooth_stone")
                self.stats["floor_stains_cleaned"] += 1

    # =========================================================================
    # 5. LOWER EAST TUNNEL & CHECKPOINT (-5263..-5155, Y=48..52, Z=2448..2477)
    # =========================================================================
    def fix_east_tunnel(self):
        self.part = "5_east_tunnel"

        # 5A. Move lone green ammo box from center of wide tunnel -> north checkpoint wall by barricade
        self.move_decor((-5210, 49, 2463), "sfz_csdanyaoxiang", (-5202, 49, 2459), "south")

        # 5B. Replace ALL 24 beige sandstone wall blocks + raw stone patch (-5246,51..52,2457) + redstone_block + blue_wool
        for x in range(-5255, -5235):
            for z in range(2450, 2472):
                for y in (51, 52):
                    if self.cur_name((x, y, z)) == "minecraft:sandstone":
                        below50 = self.cur_name((x, 50, z))
                        if below50 == "minecraft:gray_wool":
                            mat = "gray_wool"
                        else:
                            mat = "stone_bricks" if y == 51 else "chiseled_quartz_block"
                        self.put_solid((x, y, z), mat)
                        self.stats["sandstone_patches_fixed"] += 1

        # Raw stone patch right behind column at (-5246, 51..52, 2457)
        if self.cur_name((-5246, 51, 2457)) == "minecraft:stone":
            self.put_solid((-5246, 51, 2457), "stone_bricks")
            self.stats["wall_patches_fixed"] += 1
        if self.cur_name((-5246, 52, 2457)) == "minecraft:stone":
            self.put_solid((-5246, 52, 2457), "chiseled_quartz_block")
            self.stats["wall_patches_fixed"] += 1

        # Stray redstone_block & legacy blue_wool around East Tunnel / SE Shaft
        for p in [(-5223, 51, 2471), (-5193, 51, 2453)]:
            if self.cur_name(p) == "minecraft:redstone_block":
                self.put_solid(p, "stone_bricks")
                self.stats["wall_patches_fixed"] += 1
        for x in range(-5162, -5152):
            for z in range(2448, 2463):
                for y in range(49, 62):
                    if self.cur_name((x, y, z)) == "minecraft:blue_wool":
                        self.put_solid((x, y, z), "stone_bricks")
                        self.stats["wall_patches_fixed"] += 1

    # =========================================================================
    # 6. 92M DRAINAGE GALLERY & ENTRANCE #3 VESTIBULE (STRICTLY Z >= 2379!)
    # =========================================================================
    def fix_drainage_gallery_and_ent3(self):
        self.part = "6_drainage_gallery"

        # 6A. Remove dangling 4-block cable over vestibule machines (-5154..-5151, 66, 2453)
        for x in range(-5154, -5150):
            if self.cur_name((x, 66, 2453)) == "raidpack:bunker_cable":
                self.put_air((x, 66, 2453))
                self.stats["cables_purged"] += 1

        # 6B. Replace all 8 yellow-blue white_glazed_terracotta patches, blue_wool, and mint green_wool /
        #     white_concrete wall stripes along the drainage gallery (STRICTLY Z >= 2379 outside Part 1!)
        for z in range(2379, 2464):
            for x in (-5153, -5151, -5146):
                for y in (64, 65, 66):
                    n = self.cur_name((x, y, z))
                    if n in (
                        "minecraft:white_glazed_terracotta",
                        "minecraft:green_wool",
                        "minecraft:white_concrete",
                        "minecraft:blue_wool",
                    ):
                        self.put_solid((x, y, z), "stone_bricks")
                        self.stats["gallery_wall_cleaned"] += 1

    # =========================================================================
    # 7. STRELOK'S STASH SHAFT (-5236..-5225, Y=48..59, Z=2518..2525)
    # =========================================================================
    def fix_strelok_shaft(self):
        self.part = "7_strelok_shaft"

        # 7A. Remove dangling cable stub run (-5236..-5230, 51, 2520) in upper corner of shaft approach
        for x in range(-5236, -5229):
            if self.cur_name((x, 51, 2520)) == "raidpack:bunker_cable":
                self.put_air((x, 51, 2520))
                self.stats["cables_purged"] += 1

        # 7B. Replace stray legacy jungle_planks (-5226, 57, 2524) -> stone_bricks
        if self.cur_name((-5226, 57, 2524)) == "minecraft:jungle_planks":
            self.put_solid((-5226, 57, 2524), "stone_bricks")
            self.stats["wall_patches_fixed"] += 1

    # =========================================================================
    # 8. WEST SPIRAL TOWER (-5200..-5193, Y=48..72, Z=2353..2359)
    # =========================================================================
    def fix_west_spiral_tower(self):
        self.part = "8_west_spiral_tower"

        # 8A. Top of tower (Y=68..71):
        #     - Remove dead walled-off surface hatch stubs at Y=70..71 (-5195..-5193, Z=2356..2358; strictly Y>=70 outside Part 1!)
        for x, z in [(-5195, 2357), (-5194, 2356), (-5194, 2357), (-5194, 2358), (-5193, 2357)]:
            self.put_solid((x, 70, z), "grass_block", snowy="false")
            self.put_air((x, 71, z))
            self.stats["tower_top_stubs_removed"] += 2

        #     - Remove buried Y=69 chiseled_quartz_block ring above tower ceiling -> clean dirt
        for x in range(-5199, -5193):
            for z in range(2353, 2360):
                if self.cur_name((x, 69, z)) in ("minecraft:chiseled_quartz_block", "minecraft:stone"):
                    self.put_solid((x, 69, z), "dirt")
                    self.stats["tower_top_stubs_removed"] += 1

        #     - Unify Y=68 tower ceiling inside shaft (-5198..-5194, Z=2354..2358) -> solid stone_bricks
        for x in range(-5198, -5193):
            for z in range(2354, 2359):
                if self.cur_name((x, 68, z)) in ("minecraft:stone", "minecraft:chiseled_quartz_block"):
                    self.put_solid((x, 68, z), "stone_bricks")
                    self.stats["tower_top_stubs_removed"] += 1

        #     - Remove 4 floating iron_bars perched over bottom slabs at Y=54 & Y=58 (-5196..-5195, 54/58, 2355)
        for p in [(-5196, 54, 2355), (-5195, 54, 2355), (-5196, 58, 2355), (-5195, 58, 2355)]:
            if self.cur_name(p) == "minecraft:iron_bars":
                self.put_air(p)
                self.stats["tower_floating_bars_removed"] += 1

        #     - Replace hidden redstone_block at (-5200, 63, 2356) -> stone
        if self.cur_name((-5200, 63, 2356)) == "minecraft:redstone_block":
            self.put_solid((-5200, 63, 2356), "stone")

        # 8B. Base of tower (Y=48..53):
        #     - Replace exposed Y=48 dirt under east shaft wall (-5193, 48, 2353..2359; strictly Y=48 outside Part 1!)
        for z in range(2353, 2360):
            if self.cur_name((-5193, 48, z)) == "minecraft:dirt":
                self.put_solid((-5193, 48, z), "stone_bricks")
                self.stats["tower_base_fixed"] += 1

        #     - Remove water puddles at base (-5196..-5194, 49, 2358..2359)
        for p in [(-5196, 49, 2358), (-5195, 49, 2358), (-5195, 49, 2359), (-5194, 49, 2359)]:
            if self.cur_name(p) == "minecraft:water":
                self.put_air(p)
                self.stats["tower_base_fixed"] += 1

        #     - Strip ALL legacy outer-ring cobblestone_slab & nether_brick_fence clutter (Y=49..53)
        for y in range(49, 54):
            for x in range(-5199, -5193):
                for z in range(2353, 2360):
                    if self.cur_name((x, y, z)) in ("minecraft:cobblestone_slab", "minecraft:nether_brick_fence"):
                        self.put_air((x, y, z))
                        self.stats["tower_base_fixed"] += 1

        #     - Remove 2 stray protruding slab stubs outside spiral tread path
        for p in [(-5194, 51, 2358), (-5198, 52, 2358)]:
            if self.cur_name(p) == "minecraft:stone_brick_slab":
                self.put_air(p)
                self.stats["tower_base_fixed"] += 1

        #     - Relocate under-stair trash (-5195, 49, 2357) before sealing the 1-block crawl slit
        if self.cur_name((-5195, 49, 2357)) == "zcraft_decorations:sfz_shuipinglaji":
            self.move_decor((-5195, 49, 2357), "sfz_shuipinglaji", (-5198, 49, 2355), "east")

        #     - Seal the 1-block crawl slit under lower spiral treads with monolithic concrete support!
        #       Supports Y=50 treads (-5195..-5194, 50, 2356..2358) and Y=51 treads (-5196, 51, 2357..2358)
        for x, z in [
            (-5195, 2356), (-5194, 2356),
            (-5195, 2357), (-5194, 2357),
            (-5195, 2358), (-5194, 2358),
            (-5196, 2357), (-5196, 2358),
        ]:
            self.put_solid((x, 49, z), "magenta_wool")
            self.stats["tower_base_fixed"] += 1
        for x, z in [(-5196, 2357), (-5196, 2358)]:
            self.put_solid((x, 50, z), "stone_bricks")
            self.stats["tower_base_fixed"] += 1

        #     - Square off the Y=53 ceiling collar around the shaft opening cleanly (where Y=54 is solid shaft wall,
        #       leaving Y=53 tread path & headroom completely clear!)
        for x in range(-5199, -5193):
            for z in range(2353, 2360):
                # Fill outer shaft wall footprint at Y=53 so ceiling slab meets the Y=54 cylinder flush
                dx, dz = x - (-5196), z - 2356
                dist2 = dx * dx + dz * dz
                if dist2 >= 8 and self.cur_name((x, 53, z)) in AIR:
                    self.put_solid((x, 53, z), "stone_bricks")
                    self.stats["tower_base_fixed"] += 1

    def build(self):
        self.fix_far_south_control_hall()
        self.fix_medbay()
        self.fix_warehouse_4c()
        self.fix_central_hall_4b()
        self.fix_east_tunnel()
        self.fix_drainage_gallery_and_ent3()
        self.fix_strelok_shaft()
        self.fix_west_spiral_tower()
        return self


class _PlanWorldAdapter:
    """Adapter exposing a CriticSweepPlan with the WorldView interface (.block / .entities)."""

    def __init__(self, plan: CriticSweepPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


class _PlanEntitiesView:
    def __init__(self, plan: CriticSweepPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "CHECK") -> dict:
    is_plan = isinstance(view_or_plan, CriticSweepPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan

    # 1. Run full Pass B assertions (6/6 Part 1 protected, all 4 shafts 3D BFS, full lower+stash 3D collision & chair/cabinet audit!)
    report = run_pass_b_assertions(adapter, geom, label=label)

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    # 2. Critic-sweep specific zero-regression assertions
    # 2a. Zero mint/white stripes in 4B/4C
    bad_4b = [
        (x, y, z, bname((x, y, z)))
        for x in range(-5315, -5264)
        for z in range(2424, 2494)
        for y in (50, 51)
        if bname((x, y, z)) in ("minecraft:green_wool", "minecraft:white_concrete")
    ]
    assert not bad_4b, f"[{label}] Mint/white blocks remain in 4B/4C: {bad_4b[:10]}"

    # 2b. Zero sandstone in East Tunnel wall
    bad_sand = [
        (x, y, z)
        for x in range(-5255, -5235)
        for z in range(2450, 2472)
        for y in (51, 52)
        if bname((x, y, z)) == "minecraft:sandstone"
    ]
    assert not bad_sand, f"[{label}] Sandstone remains in East Tunnel: {bad_sand}"

    # 2c. Zero glazed terracotta / mint / white stripes in Drainage Gallery Z >= 2379
    bad_gal = [
        (x, y, z, bname((x, y, z)))
        for z in range(2379, 2464)
        for x in (-5153, -5151, -5146)
        for y in (64, 65, 66)
        if bname((x, y, z)) in (
            "minecraft:white_glazed_terracotta",
            "minecraft:green_wool",
            "minecraft:white_concrete",
            "minecraft:blue_wool",
        )
    ]
    assert not bad_gal, f"[{label}] Colored/glazed blocks remain in Drainage Gallery: {bad_gal[:10]}"

    # 2d. Zero purged cables remaining in Far South, 4B west wall, Vestibule Ent#3, Strelok approach
    purged_cable_zones = [
        ("far_south", -5278, -5224, 50, 51, 2570, 2594),
        ("hall_4b", -5306, -5304, 50, 52, 2445, 2450),
        ("ent3_vestibule", -5154, -5151, 66, 66, 2453, 2453),
        ("strelok_approach", -5236, -5230, 51, 51, 2520, 2520),
    ]
    for zname, x0, x1, y0, y1, z0, z1 in purged_cable_zones:
        rem = [
            (x, y, z)
            for x in range(x0, x1 + 1)
            for y in range(y0, y1 + 1)
            for z in range(z0, z1 + 1)
            if bname((x, y, z)) == "raidpack:bunker_cable"
        ]
        assert not rem, f"[{label}] Dangling cables remain in {zname}: {rem}"

    # 2e. West Spiral Tower cleanliness (no cobblestone_slab, nether_brick_fence, water, top hatch stubs)
    bad_tower = [
        (x, y, z, bname((x, y, z)))
        for y in range(49, 54)
        for x in range(-5199, -5193)
        for z in range(2353, 2360)
        if bname((x, y, z)) in ("minecraft:cobblestone_slab", "minecraft:nether_brick_fence", "minecraft:water")
    ]
    assert not bad_tower, f"[{label}] Legacy clutter remains at West Tower base: {bad_tower[:10]}"
    for x, z in [(-5195, 2357), (-5194, 2356), (-5194, 2357), (-5194, 2358), (-5193, 2357)]:
        assert bname((x, 71, z)) in AIR, f"[{label}] Top hatch stub remains at {(x, 71, z)}: {bname((x, 71, z))}"

    # 2f. Key aisles verified clear (Far South, Medbay, Warehouse 4C, Hall 4B, East Tunnel)
    cleared_aisle_spots = [
        (-5274, 49, 2574),  # Far South safe
        (-5272, 49, 2576),  # Far South island desk
        (-5260, 49, 2584),  # Far South open shelf
        (-5248, 49, 2585),  # Far South aisle crate
        (-5246, 49, 2586),  # Far South aisle weapon crate
        (-5238, 49, 2586),  # Far South aisle toolcase
        (-5234, 49, 2588),  # Far South aisle barrel
        (-5262, 49, 2538),  # Medbay aisle desk
        (-5263, 49, 2540),  # Medbay aisle trash
        (-5251, 49, 2538),  # Medbay east doorway cryo
        (-5294, 49, 2470),  # 4C aisle crate
        (-5280, 49, 2472),  # 4C aisle crate
        (-5300, 49, 2480),  # 4C aisle crate
        (-5286, 49, 2480),  # 4C aisle crate
        (-5293, 49, 2484),  # 4C south barrels
        (-5298, 49, 2445),  # 4B pillar cabinet
        (-5292, 49, 2447),  # 4B open pipes
        (-5295, 49, 2439),  # 4B island laptop desk
        (-5210, 49, 2463),  # East Tunnel ammo crate
    ]
    for pos in cleared_aisle_spots:
        assert bname(pos) in AIR, f"[{label}] Expected cleared aisle cell {pos}, got {bname(pos)}"

    report["critic_sweep_assertions"] = "ALL PASS (0 stripes, 0 sandstone, 0 glazed, 0 dangling cables, 0 tower clutter, 19/19 aisle spots cleared)"
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Safely write critic-sweep fixes to saves/projecty-world")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = CriticSweepPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Critic Sweep ({'APPLY' if args.apply else 'DRY-RUN'})")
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
        bdir = BACKUPS_DIR / f"nii-lab-critic-sweep-{ts}"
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
            "relocations": plan.relocations,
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
