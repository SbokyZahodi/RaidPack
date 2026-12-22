"""Final visual polish pass for NII Agroprom Underground Laboratory in saves/projecty-world.

Addresses all 5 visual defects and 4 under-detailed pockets identified by the independent browser
critic, using strictly verified STALKER_X256_PACK textures and 3D ZCraft collision geometry while
preserving approved Part 1 (X=-5193..-5145, Z=2323..2378, Y=55..75) and all 6 protected blocks:

  1. Purge ALL vanilla copper (*copper*, 155 blocks) & white enamel cauldrons (*cauldron*, 12 blocks)
     across the rebuilt underground (X=-5315..-5145, Z=2379..2616, Y=46..74, strictly outside Part 1):
     - copper_block / exposed_copper  -> nether_bricks (dark rusted industrial steel in STALKER_X256_PACK)
     - weathered_copper               -> cyan_terracotta (weathered galvanized sheet metal with rusty seams)
     - oxidized_copper                -> black_concrete (dark riveted scratched industrial steel)
     - 4A turbine end-cap water_cauldron (8) -> hopper[facing=down] (dark steel flange/oil-sump)
     - pipe/pump collector cauldron (4)      -> black_concrete (dark riveted steel collector housing)

  2. Warehouse 4C (-5292, 49, 2482):
     - Removes ugly melted-looking cargo heap `yun_shu` (2x2x2) blocking the south aisle.
     - Places a clean, readable pallet & crate/barrel cluster flush against the SE wall / loading ramp edge
       (X=-5290..-5286, Z=2483..2488), keeping the central road completely clear.

  3. 92m Drainage Gallery (X=-5155..-5145, Z=2379..2464, Y=62..67, strictly Z >= 2379):
     - Replaces all bright orange-ochre `mossy_stone_bricks` (39), red-brick `cracked_stone_bricks` (12),
       and un-overridden `cobbled_deepslate` (10) wall patches at the pipe breach (Z=2432..2440) and
       pump niche (Z=2393, 2401) with harmonious damp concrete/stone (`stone_bricks` Y=63/65/66,
       `andesite` wet plinth Y=64 at breach, `magenta_wool` Y=64 at pump niche).
     - Enlivens the bare north tail (Z=2379..2395, strictly Z >= 2379) with a flush west-wall technical
       service point (`dian_xiang_5`, `sfz_gongjuxiang`, `sfz_youtong`, recessed steel pipe fitting
       `cyan_terracotta` + wall valve `lever`, and warm ceiling `lantern` at (-5149, 67, 2387)),
       preserving a clean 3-block wide walkway (X=-5149..-5147).

  4. Fill 3 under-detailed pockets in large halls (keeping >=2-3+ block walkways & 0 clipping):
     - 4A East Substation Wing (X=-5272..-5258, Z=2392..2424): installs a complete RU-0.4kV switchgear &
       battery service bay along the east wall (`dian_xiang_6` x2, `dian_xiang_5` x2, `yao_xiang_3`,
       `sfz_fadianji`, electrician workbench `sfz_zmzhuozi` + tabletop lamp/toolcase/parts + chair
       `sfz_dengzi`, parts rack `huo_jia_3`, oil drums & battery), a flush floor cable trench
       (`iron_trapdoor[half=top]` over `black_concrete` + recessed warm lights), and two symmetric
       `iron_bars` safety screens with warm post lanterns, keeping a 6-7 block wide main aisle!
     - 4B SE Approach (X=-5272..-5265, Z=2444..2456): adds a dosimetry & control post flush to the
       bare upper diagonal wall (`yao_xiang_2`, `sfz_baoxiangui`, `sfz_dianping`, `sfz_peijianxiang`,
       `sfz_laji_4`) with a flush warning floor cable trench (`X=-5269, Z=2444..2450`), zero aisle narrowing.
     - Far South Control Hall West Plaza (X=-5268..-5260, Z=2581..2586): installs a flush walkable
       T-shaped grated cable/drainage trench (`Y=48` `iron_trapdoor[half=top]` over `Y=47` `black_concrete`
       with subtle recessed warm light) linking the dispatch booth to the south wall & east airlock.

  5. South Quarantine Medbay 6A SW Cable Termination (~-5271, 51, 2545):
     - Frames both ends of the west-wall `raidpack:bunker_cable` bundle (`Z=2540..2545`) with recessed
       dark steel junction boxes (`black_concrete` in walls at (-5271,51,2540), (-5271,51,2545),
       (-5270,51,2546)) and places a flush distribution cabinet `dian_xiang_5` directly below the
       SW cable entry at (-5270, 49, 2545, facing=east).

Dry-run by default; pass --apply with Minecraft closed to write safely with exclusive session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp + halo update, and full read-back verification.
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

# Verified STALKER_X256_PACK industrial metal replacements for un-overridden vanilla copper blocks
COPPER_REPLACEMENTS = {
    "minecraft:copper_block": "nether_bricks",            # solid dark rusted steel (no brick lines)
    "minecraft:exposed_copper": "nether_bricks",          # solid dark rusted steel
    "minecraft:weathered_copper": "cyan_terracotta",      # weathered grey galvanized sheet metal w/ rusty seams
    "minecraft:oxidized_copper": "black_concrete",        # dark riveted/scratched industrial steel
    "minecraft:cut_copper": "nether_bricks",
    "minecraft:exposed_cut_copper": "nether_bricks",
    "minecraft:weathered_cut_copper": "cyan_terracotta",
    "minecraft:oxidized_cut_copper": "black_concrete",
}


class VisualPolishPlan:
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
        if not (-5315 <= x <= -5145 and 46 <= y <= 74 and 2379 <= z <= 2616):
            raise ValueError(f"Edit outside rebuilt underground bounds (Z>=2379): {pos}")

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
        self.edits[pos] = state("minecraft:air")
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
        self.stats["props_placed"] += 1

    # =========================================================================
    # 1. PURGE ALL VANILLA COPPER & WHITE CAULDRONS (Z >= 2379, outside Part 1)
    # =========================================================================
    def fix_copper_and_cauldrons(self):
        self.part = "1_copper_and_cauldrons"
        for x in range(-5315, -5144):
            for z in range(2379, 2617):
                for y in range(46, 75):
                    if is_in_part1(x, y, z):
                        continue
                    pos = (x, y, z)
                    n = self.cur_name(pos)
                    if "copper" in n:
                        mat = COPPER_REPLACEMENTS.get(n)
                        if mat is None:
                            # Fallback for any other copper variant (slabs/stairs/etc.)
                            mat = "black_concrete" if "oxidized" in n else (
                                "cyan_terracotta" if "weathered" in n else "nether_bricks"
                            )
                        self.put_solid(pos, mat)
                        self.stats["copper_replaced"] += 1
                    elif n == "minecraft:water_cauldron":
                        # 8 turbine end-caps in 4A -> dark steel industrial hopper/sump flange
                        self.put_solid(pos, "hopper", facing="down", enabled="true")
                        self.stats["cauldron_replaced"] += 1
                    elif n == "minecraft:cauldron":
                        # 4 pipe/pump collector bases -> dark riveted industrial steel housing
                        self.put_solid(pos, "black_concrete")
                        self.stats["cauldron_replaced"] += 1

    # =========================================================================
    # 2. WAREHOUSE 4C — REMOVE MELTED `yun_shu` HEAP, ADD CLEAN PALLET GROUP
    # =========================================================================
    def fix_warehouse_4c_heap(self):
        self.part = "2_warehouse_4c"
        # Remove the ugly 2x2x2 brown tarped heap blocking the south aisle at (-5292, 49, 2482)
        if self.cur_name((-5292, 49, 2482)) == "zcraft_decorations:yun_shu":
            self.remove_decor((-5292, 49, 2482))
            self.stats["yun_shu_removed"] += 1

        # Place a clean, readable crate/barrel cluster tucked strictly along the SE wall / ramp edge
        # (central drive X=-5296..-5291 stays 100% open all the way to the loading ramp at Z=2489!)
        self.place_decor("sfz_youtong", (-5286, 49, 2483), "west")
        self.place_decor("sfz_zhixiang", (-5287, 49, 2484), "west")
        self.place_decor("sfz_youtong", (-5288, 49, 2485), "west")
        self.place_decor("sfz_zhixiang", (-5289, 49, 2486), "north")
        self.place_decor("sfz_youtong", (-5290, 49, 2487), "west")
        self.place_decor("sfz_gongjuxiang", (-5290, 49, 2488), "north")

    # =========================================================================
    # 3. 92M DRAINAGE GALLERY — CLEAN WALL PATCHES + ENLIVEN NORTH TAIL (Z>=2379)
    # =========================================================================
    def fix_drainage_gallery(self):
        self.part = "3_drainage_gallery"

        # 3A. Replace all ochre mossy_stone_bricks, red-brick cracked_stone_bricks & un-overridden
        #     cobbled_deepslate patches across X=-5155..-5145, Z=2379..2464, Y=62..67
        for x in range(-5155, -5144):
            for z in range(2379, 2465):
                for y in range(62, 68):
                    pos = (x, y, z)
                    n = self.cur_name(pos)
                    if n == "minecraft:mossy_stone_bricks":
                        # Plinth at pump niche (Z=2393, 2401, Y=64) matches magenta_wool; breach walls -> damp stone_bricks
                        mat = "magenta_wool" if (y == 64 and z in (2393, 2401)) else "stone_bricks"
                        self.put_solid(pos, mat)
                        self.stats["gallery_patches_cleaned"] += 1
                    elif n == "minecraft:cracked_stone_bricks":
                        self.put_solid(pos, "stone_bricks")
                        self.stats["gallery_patches_cleaned"] += 1
                    elif n == "minecraft:cobbled_deepslate":
                        # Dark damp stone plinth at pipe breach Y=64 (andesite = damp dark masonry in STALKER_X256_PACK)
                        self.put_solid(pos, "andesite")
                        self.stats["gallery_patches_cleaned"] += 1

        # 3B. Enliven bare north tail (Z=2379..2395, strictly Z >= 2379) with flush west-wall service node
        #     Keeps X=-5149..-5147 (3 full blocks wide!) completely clear.
        self.place_decor("sfz_gongjuxiang", (-5150, 64, 2387), "east")
        self.place_decor("dian_xiang_5", (-5150, 64, 2388), "east")
        self.place_decor("sfz_youtong", (-5150, 64, 2389), "east")
        # Recessed steel pipe fitting in west wall + wall valve above barrel
        self.put_solid((-5151, 65, 2389), "cyan_terracotta")
        self.put_solid((-5150, 65, 2389), "lever", face="wall", facing="east", powered="false")
        # Warm orientation lantern suspended cleanly from solid ceiling chiseled_quartz_block at Y=68
        self.put_solid((-5149, 67, 2387), "lantern", hanging="true", waterlogged="false")
        self.stats["gallery_north_tail_details"] += 6

    # =========================================================================
    # 4. FILL 3 UNDER-DETAILED POCKETS IN LARGE HALLS
    # =========================================================================
    def fix_empty_pockets(self):
        # ---------------------------------------------------------------------
        # 4A. Substation 4A East Wing (X=-5272..-5258, Z=2392..2424, Y=47..53)
        #     Switchgear & battery service post + floor cable trench + safety screen
        # ---------------------------------------------------------------------
        self.part = "4a_substation_east"

        # 1) Switchgear line flush against recessed east wall X=-5258 (Z=2396..2414)
        self.place_decor("dian_xiang_6", (-5259, 49, 2398), "west")    # Z=2397..2399, Y=49..50
        self.place_decor("dian_xiang_5", (-5259, 49, 2401), "west")    # Z=2401, Y=49..50
        self.place_decor("dian_xiang_6", (-5259, 49, 2404), "west")    # Z=2403..2405, Y=49..50
        self.place_decor("dian_xiang_5", (-5259, 49, 2407), "west")    # Z=2407, Y=49..50
        self.place_decor("yao_xiang_3", (-5259, 49, 2410), "west")     # Z=2410, Y=49..50 telemetry rack
        self.place_decor("sfz_fadianji", (-5259, 49, 2413), "west")    # Z=2412..2413, Y=49 rectifier/starter

        # 2) North corner drums & battery flush to east wall X=-5259 (Z=2392..2395)
        self.place_decor("sfz_laji_4", (-5260, 49, 2392), "west")
        self.place_decor("sfz_youtong", (-5260, 49, 2393), "west")
        self.place_decor("sfz_youtong", (-5260, 49, 2394), "west")
        self.place_decor("sfz_dianping", (-5260, 49, 2395), "west")

        # 3) Electrician service workbench + tabletop tools + chair + spare-parts rack (Z=2416..2423)
        self.place_decor("sfz_zmzhuozi", (-5260, 49, 2417), "west")    # Z=2416..2418
        self.place_decor("sfz_wenjian_35", (-5260, 50, 2416), "west", allow_tabletop=True)
        self.place_decor("sfz_gongjuxiang", (-5260, 50, 2417), "west", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5261, 49, 2417), "east")      # faces desk cleanly
        self.place_decor("huo_jia_3", (-5260, 49, 2421), "west")       # Z=2420..2422, Y=49..50
        self.place_decor("sfz_lajidai", (-5260, 49, 2423), "west")
        self.place_decor("sfz_laji_4", (-5260, 49, 2414), "west")

        # 4) Walkable grated cable trench in floor Y=48 (over sealed black_concrete + subtle recessed light Y=47)
        trench_4a = [(-5263, z) for z in range(2396, 2423)] + [(x, 2404) for x in range(-5272, -5263)]
        trench_4a_lights = {(-5263, 2398), (-5263, 2404), (-5263, 2410), (-5263, 2417), (-5268, 2404)}
        for tx, tz in trench_4a:
            self.put_solid((tx, 47, tz), "shroomlight" if (tx, tz) in trench_4a_lights else "black_concrete")
            self.put_solid(
                (tx, 48, tz),
                "iron_trapdoor",
                facing="west",
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )
            self.stats["trench_cells_added"] += 1

        # 5) Two symmetric HV safety mesh screens at X=-5265 (leaving wide 6-block center entry Z=2402..2407
        #    and 7-block main corridor X=-5272..-5266 between turbines and switchgear bay!)
        for z_post in (2397, 2401, 2408, 2412):
            self.put_solid((-5265, 49, z_post), "black_concrete")
            self.put_solid((-5265, 50, z_post), "black_concrete")
        for z_bar in (2398, 2399, 2400, 2409, 2410, 2411):
            for y_bar in (49, 50):
                self.put_solid(
                    (-5265, y_bar, z_bar),
                    "iron_bars",
                    north="true",
                    south="true",
                    east="false",
                    west="false",
                    waterlogged="false",
                )
        # Warm gateway lanterns perched cleanly on the two inner screen posts
        self.put_solid((-5265, 51, 2401), "lantern", hanging="false", waterlogged="false")
        self.put_solid((-5265, 51, 2408), "lantern", hanging="false", waterlogged="false")

        # ---------------------------------------------------------------------
        # 4B. Central Hall 4B SE Approach (X=-5272..-5265, Z=2444..2456)
        #     Dosimetry/control post flush to bare upper diagonal wall + floor trench
        # ---------------------------------------------------------------------
        self.part = "4b_central_se_approach"
        self.place_decor("yao_xiang_2", (-5266, 49, 2445), "west")       # flush to wall X=-5265
        self.place_decor("sfz_laji_4", (-5266, 49, 2446), "west")
        self.place_decor("sfz_dianping", (-5267, 49, 2447), "west")      # flush to wall X=-5266
        self.place_decor("sfz_baoxiangui", (-5267, 49, 2448), "west")
        self.place_decor("sfz_gongjuxiang", (-5267, 49, 2449), "north")

        # Subtle flush warning/cable trench along X=-5269, Z=2444..2450
        for tz in range(2444, 2451):
            self.put_solid((-5269, 47, tz), "shroomlight" if tz == 2447 else "black_concrete")
            self.put_solid(
                (-5269, 48, tz),
                "iron_trapdoor",
                facing="west",
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )
            self.stats["trench_cells_added"] += 1

        # ---------------------------------------------------------------------
        # 4C. Far South Control Hall West Plaza (X=-5268..-5260, Z=2581..2587)
        #     Walkable grated cable/drainage trench linking dispatch booth to south wall & east airlock
        # ---------------------------------------------------------------------
        self.part = "4c_far_south_plaza"
        trench_south = (
            [(-5266, z) for z in range(2581, 2588)]           # south from dispatch window to south wall (stops before Z=2588 props)
            + [(x, 2584) for x in range(-5265, -5259)]        # east branch across plaza toward dispatch entry / airlock
            + [(-5260, z) for z in range(2581, 2584)]         # north stub to dispatch doorway
        )
        trench_south_lights = {(-5266, 2583), (-5263, 2584), (-5260, 2582)}
        for tx, tz in trench_south:
            self.put_solid((tx, 47, tz), "shroomlight" if (tx, tz) in trench_south_lights else "black_concrete")
            self.put_solid(
                (tx, 48, tz),
                "iron_trapdoor",
                facing="north",
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )
            self.stats["trench_cells_added"] += 1

    # =========================================================================
    # 5. MEDBAY 6A SW CORNER — PROPER CABLE JUNCTION BOXES & DISTRIBUTION CABINET
    # =========================================================================
    def fix_medbay_cable_termination(self):
        self.part = "5_medbay_cable_box"
        # Recessed dark steel junction boxes in walls at both ends of west-wall cable (-5270, 51, 2540..2545)
        self.put_solid((-5271, 51, 2540), "black_concrete")   # north termination wall collar
        self.put_solid((-5271, 51, 2545), "black_concrete")   # SW corner west-wall junction box
        self.put_solid((-5270, 51, 2546), "black_concrete")   # SW corner south-wall entry collar
        # Distribution cabinet directly below the SW cable entry (-5270, 49..50, 2545), facing east into room
        self.place_decor("dian_xiang_5", (-5270, 49, 2545), "east")
        self.stats["medbay_cable_box_fixed"] += 4

    def build(self):
        self.fix_copper_and_cauldrons()
        self.fix_warehouse_4c_heap()
        self.fix_drainage_gallery()
        self.fix_empty_pockets()
        self.fix_medbay_cable_termination()
        return self


class _PlanWorldAdapter:
    def __init__(self, plan: VisualPolishPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


class _PlanEntitiesView:
    def __init__(self, plan: VisualPolishPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "CHECK") -> dict:
    is_plan = isinstance(view_or_plan, VisualPolishPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan

    # 1. Full Pass B assertions (6/6 Part 1 protected, all 4 shafts 3D BFS, full 3D prop collision & chair/cabinet audit)
    report = run_pass_b_assertions(adapter, geom, label=label)

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    # 3. ZERO copper & ZERO cauldrons in rebuilt underground (X=-5315..-5145, Z=2379..2616, Y=46..74, outside Part 1)
    rem_copper = []
    rem_cauldron = []
    for x in range(-5315, -5144):
        for z in range(2379, 2617):
            for y in range(46, 75):
                if is_in_part1(x, y, z):
                    continue
                n = bname((x, y, z))
                if "copper" in n:
                    rem_copper.append((x, y, z, n))
                if "cauldron" in n:
                    rem_cauldron.append((x, y, z, n))
    assert not rem_copper, f"[{label}] Copper blocks remain in Z>=2379: {rem_copper[:10]}"
    assert not rem_cauldron, f"[{label}] Cauldron blocks remain in Z>=2379: {rem_cauldron[:10]}"

    # 4. ZERO signs & ZERO short bunker_cable stubs (<5 connected blocks) across entire rebuilt underground
    rem_signs = []
    cables = set()
    for x in range(-5320, -5144):
        for z in range(2334, 2617):
            for y in range(46, 75):
                if is_in_part1(x, y, z):
                    continue
                n = bname((x, y, z))
                if n.endswith("_sign") or "_wall_sign" in n or "_hanging_sign" in n:
                    rem_signs.append((x, y, z, n))
                if n == "raidpack:bunker_cable":
                    cables.add((x, y, z))
    assert not rem_signs, f"[{label}] Sign blocks remain outside Part 1: {rem_signs[:10]}"

    vis = set()
    short_cables = []
    for p in cables:
        if p in vis:
            continue
        comp = []
        q = [p]
        vis.add(p)
        while q:
            cur = q.pop()
            comp.append(cur)
            cx, cy, cz = cur
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (cx + dx, cy + dy, cz + dz)
                if nb in cables and nb not in vis:
                    vis.add(nb)
                    q.append(nb)
        if len(comp) < 5:
            short_cables.append(comp)
    assert not short_cables, f"[{label}] Short bunker_cable stubs (<5) remain: {short_cables[:5]}"

    # 5. Warehouse 4C heap removed & south aisle clear
    for x in (-5293, -5292):
        for y in (49, 50):
            for z in (2481, 2482):
                assert bname((x, y, z)) in AIR, f"[{label}] 4C aisle still blocked at {(x,y,z)}: {bname((x,y,z))}"

    # 6. Drainage gallery: zero ochre/red/cobbled_deepslate patches + north tail 3-block walkway open
    bad_gal_patches = [
        (x, y, z, bname((x, y, z)))
        for x in range(-5155, -5144)
        for z in range(2379, 2465)
        for y in range(62, 68)
        if bname((x, y, z)) in ("minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks", "minecraft:cobbled_deepslate")
    ]
    assert not bad_gal_patches, f"[{label}] Gallery wall patches remain: {bad_gal_patches[:10]}"
    for z in range(2379, 2396):
        for x in (-5149, -5148, -5147):
            for y in (64, 65):
                assert bname((x, y, z)) in AIR, f"[{label}] Gallery north walkway blocked at {(x,y,z)}: {bname((x,y,z))}"

    # 7. 4A East main walkway clear (X=-5272..-5266, Z=2392..2424, Y=49..50)
    for x in range(-5272, -5265):
        for z in range(2392, 2424):
            for y in (49, 50):
                assert bname((x, y, z)) in AIR, f"[{label}] 4A East main walkway blocked at {(x,y,z)}: {bname((x,y,z))}"

    # 8. Far South West Plaza floor flush & walkway 100% open
    for x in range(-5268, -5259):
        for z in range(2581, 2587):
            assert bname((x, 49, z)) in AIR and bname((x, 50, z)) in AIR, f"[{label}] Far South plaza blocked at {(x,49,z)}"

    # 9. Medbay 6A SW cable termination cabinet & junction box intact
    assert bname((-5270, 49, 2545)) == "zcraft_decorations:dian_xiang_5", f"[{label}] Medbay SW cabinet missing"
    assert bname((-5270, 51, 2546)) == "minecraft:black_concrete", f"[{label}] Medbay SW wall collar missing"

    report["visual_polish_assertions"] = (
        f"ALL PASS (0 copper, 0 cauldrons, 0 signs, 0 short cables <5 [{len(cables)} cable blocks], "
        f"0 gallery patches, 4C heap removed, 4A/4B/FarSouth walkways clear, Medbay SW junction done)"
    )
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Safely write visual polish fixes to saves/projecty-world")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = VisualPolishPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Final Visual Polish ({'APPLY' if args.apply else 'DRY-RUN'})")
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
        bdir = BACKUPS_DIR / f"nii-lab-visual-polish-{ts}"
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
