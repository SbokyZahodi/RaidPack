"""Architectural & storytelling enrichment of the Far South Exit Control Hall & South Spiral Shaft base
under NII Agroprom in saves/projecty-world.

Strictly scoped 3D zone (NO block modified outside):
  X = -5280 .. -5213
  Z =  2547 ..  2616
  Y =    46 ..    78

Design ("story without signs or text"):
  1. West Dispatch Booth & Comms Hub (X=-5278..-5258, Z=2571..2589):
     - Full glazed dispatch booth (X=-5271..-5263, Z=2572..2580) integrated with existing structural columns:
       polished_deepslate plinth, gray_stained_glass panoramic windows onto the north approach & south checkpoint,
       2x3 open doorway on the west wall, FramedBlocks sloped outer canopy eaves, recessed ceiling worklight,
       PC workstation (dian_nao_zhuo + chair facing the south window), side comms desk with lamp, radio rack
       (guang_bo_2), filing cabinets (sfz_wenjiangui + sfz_xiaowenjiangui with tabletop radio), reinforced concrete
       safe niche cut into the north wall (sfz_baoxiangui), and abandoned folders/briefcase/litter.
     - Recessed west-wall technical niche (X=-5278, Z=2573..2577) with flush breaker panel (dian_xiang_2),
       vertical copper/steel riser pipes, secondary panel, and a continuous recessed drainage grate trench
       (Y=48 iron_trapdoor over dark water & submerged pipe blocks in a sealed Y=47 concrete channel).
     - Auxiliary east-side power pocket and wall-backed supply racks along south wall Z=2588.

  2. Central Airlock Bulkhead & Two-Echelon Guard Checkpoint (X=-5257..-5225, Z=2581..2599):
     - Inspection booth along north wall (X=-5256..-5251, Z=2582..2584) with glass/iron_bars partition, 2x3 east
       entry, guard desk with tabletop radio, first-aid kit on cabinet, and floor guiding strips.
     - Massive 3-block-deep concrete airlock bulkhead (X=-5249..-5247, Z=2581..2590) with 4-block-wide portal
       (Z=2584..2587), FramedBlocks chamfered beams/haunches (0/16 step), raised recessed gate slot (Y=53 iron_bars),
       and non-text red/amber indicator lights (shroomlight behind red/orange stained glass).
     - Continuous overhead/wall industrial cable runs (raidpack:bunker_cable, >=12 blocks each, terminated cleanly
       at solid walls/bulkheads, zero <5-block stubs).
     - Last-stand / aborted-evacuation scene just east of the airlock: abandoned pallet jack (di_niu_1) near the
       south wall, pried-open red weapon case (sfz_wuqibaoxianxiang), dropped toolbox & broken pistol, scattered
       meds, and chipped/cracked south wall cladding with rubble directly underneath.
     - Two-echelon defensive firing line creating a tactical >=3-block-wide zigzag:
       * Echelon 1 (north flank X=-5241..-5235, Z=2583..2585): sandbag & concrete-slab parapet facing west with
         ammo box, wooden weapon crate, gun locker, backpack, and combat litter BEHIND cover.
       * Echelon 2 (south-east flank X=-5235..-5229, Z=2589..2594): angled sandbag/concrete firing position covering
         the shaft approach with ammo crate, supply barrels, open field medkit, and debris BEHIND cover.
     - Transverse floor drainage grates (iron_trapdoor over sealed water channel) across the pre-shaft hall (Z=2595)
       and shaft tunnel threshold (Z=2604), plus amber beacon lights flanking the shaft tunnel portal (Z=2599).

  3. South Spiral Shaft Base (X=-5224..-5213, Z=2605..2616, Y=48..52):
     - Preserves 100% of the working 2-block-wide spiral staircase from Y=49 to surface Y=75..76 (verified by 3D BFS).
     - Replaces chaotic floor clay patches with unified smooth_stone + polished_deepslate column collar.
     - Adds a recessed engineering utility inlet along the unused west shaft wall (X=-5223, Z=2609..2611, Y=49..51):
       vertical copper/steel riser pipes, valve niche with cauldron collector & wall lever, and grounded low-level
       lighting behind iron_bars.

Dry-run by default; pass --apply (with Minecraft closed) to write safely with exclusive session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp halo update, and full read-back verification.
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
    NON_SOLID as AUDIT_NON_SOLID,
    WALL_FIXTURE_KEYWORDS,
    block_support_top_y,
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

# Strict 3D bounding box for this builder
ZONE_X0, ZONE_X1 = -5280, -5213
ZONE_Z0, ZONE_Z1 = 2547, 2616
ZONE_Y0, ZONE_Y1 = 46, 78

BANNED_TEXT_ZCRAFT_PREFIXES = (
    "di_tie_pai_",
    "gao_shi_pai_",
    "gao_shipai_",
    "guang_gao_",
    "guanggao_",
    "qiang_zhi_",
    "sfz_biaozhi",
    "sfz_cesuobiaozhi",
    "sfz_cshaibao",
    "sfz_cslupai",
    "sfz_exit",
    "sfz_heibanbao",
    "sfz_stopbiaozhi",
    "xin_xi_",
)

PASSABLE_NON_SOLID = AIR | {
    "raidpack:bunker_cable",
    "minecraft:lever",
}


class SouthHallPlan:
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
        if not (ZONE_X0 <= x <= ZONE_X1 and ZONE_Y0 <= y <= ZONE_Y1 and ZONE_Z0 <= z <= ZONE_Z1):
            raise ValueError(f"Edit outside strict South Hall zone ({ZONE_X0}..{ZONE_X1}, {ZONE_Y0}..{ZONE_Y1}, {ZONE_Z0}..{ZONE_Z1}): {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block: {full}")
        if full.endswith("_sign") or full.endswith("_hanging_sign"):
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
        self.stats["old_props_cleared"] += 1
        return True

    def place_decor(
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        allow_tabletop: bool = False,
    ):
        if any(name.startswith(pref) for pref in BANNED_TEXT_ZCRAFT_PREFIXES):
            raise ValueError(f"Text/sign ZCraft prop forbidden: {name}")
        bs_path = f"assets/zcraft_decorations/blockstates/{name}.json"
        if bs_path not in self.geom.jar_names:
            raise ValueError(f"Unknown ZCraft blockstate: {name}")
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
        if name in CEILING_FIXTURES:
            above = self.cur_name((pos[0], pos[1] + 1, pos[2]))
            if not is_solid_full_wall(above):
                raise ValueError(f"No solid ceiling above {name} at {pos}: {above}")
        else:
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below_pos = (pos[0] + dx, pos[1] - 1, pos[2] + dz)
                below = self.cur_name(below_pos)
                if allow_tabletop:
                    if below == "zcraft_decorations:collision_proxy":
                        raise ValueError(f"Tabletop prop {name} at {pos} MUST NOT rest on collision_proxy at {below_pos}")
                    if below.startswith("zcraft_decorations:"):
                        continue
                if not is_solid_full_wall(below):
                    raise ValueError(f"No solid floor under {name} at {below_pos}: {below}")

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

    def put_drain_trench(
        self,
        cells: list[tuple[int, int]],
        trapdoor_facing: str = "east",
        pipe_cells: set[tuple[int, int]] | None = None,
    ):
        """Build a sealed Y=47 water trench with submerged pipes and flush Y=48 iron_trapdoor grating."""
        pipe_cells = pipe_cells or set()
        cell_set = set(cells)
        # Seal floor (Y=46) and perimeter walls (Y=47) around the trench
        for x, z in cells:
            self.put_solid((x, 46, z), "minecraft:deepslate_bricks")
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                if (nx, nz) not in cell_set:
                    if self.cur_name((nx, 47, nz)) in AIR or self.cur_name((nx, 47, nz)) == "minecraft:water":
                        self.put_solid((nx, 47, nz), "minecraft:deepslate_bricks")
                    elif self.cur_name((nx, 47, nz)) == "minecraft:stone":
                        self.put_solid((nx, 47, nz), "minecraft:deepslate_bricks")
        for x, z in cells:
            if (x, z) in pipe_cells:
                self.put_solid((x, 47, z), "minecraft:oxidized_copper")
            else:
                self.put_solid((x, 47, z), "minecraft:water", level="0")
            self.put_solid(
                (x, 48, z),
                "minecraft:iron_trapdoor",
                facing=trapdoor_facing,
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )
            self.stats["drain_grates"] += 1

    # =========================================================================
    # 0. CLEANUP LEGACY PROPS, STUB CABLES, CLAY PATCHES, REDSTONE BLOCKS
    # =========================================================================
    def step0_cleanup_legacy(self):
        self.part = "0_cleanup"

        # 0A. Clear existing floor/tabletop ZCraft props in Far South Hall (Y=49..50, Z=2570..2596)
        #     so we build a completely cohesive, conflict-free checkpoint & dispatch layout.
        #     Keep ceiling deng_1 on Y=52 (relocating only the few that clash with new walls/bulkhead).
        for y in (50, 49):
            for x in range(-5278, -5224):
                for z in range(2570, 2597):
                    n = self.cur_name((x, y, z))
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        self.remove_decor((x, y, z))
        # Clean any stray orphan proxies in Y=49..51 inside that cleared hall footprint
        for y in (49, 50, 51):
            for x in range(-5278, -5224):
                for z in range(2570, 2597):
                    if self.cur_name((x, y, z)) == "zcraft_decorations:collision_proxy":
                        self.put_air((x, y, z))

        # 0B. Remove legacy 5-block open-ended cable stub on west approach wall (-5279, 51, 2563..2567)
        for z in range(2563, 2568):
            if self.cur_name((-5279, 51, z)) == "raidpack:bunker_cable":
                self.put_air((-5279, 51, z))
                self.stats["legacy_cables_removed"] += 1

        # 0C. Replace 3 stray legacy redstone_block patches embedded in walls
        for pos in [(-5272, 51, 2566), (-5268, 51, 2570), (-5233, 51, 2581)]:
            if self.cur_name(pos) == "minecraft:redstone_block":
                self.put_solid(pos, "minecraft:stone_bricks")
                self.stats["legacy_patches_cleaned"] += 1

        # 0D. Replace chaotic random clay spots on Y=48 floor (hall + shaft base) with clean smooth_stone
        for x in range(ZONE_X0, ZONE_X1 + 1):
            for z in range(ZONE_Z0, ZONE_Z1 + 1):
                if self.cur_name((x, 48, z)) == "minecraft:clay":
                    self.put_solid((x, 48, z), "minecraft:smooth_stone")
                    self.stats["clay_tiles_cleaned"] += 1

    # =========================================================================
    # 1. WEST DISPATCH BOOTH, TECH NICHE & FLOOR DRAINAGE (X=-5279..-5258)
    # =========================================================================
    def step1_west_dispatch_and_comms(self):
        self.part = "1_west_dispatch"

        # 1A. Clear ceiling lamps & frames that intersect the new booth walls (X=-5271..-5263, Z=2572..2581)
        for pos in [
            (-5272, 52, 2580),
            (-5269, 52, 2574),
            (-5263, 52, 2577),
            (-5266, 52, 2582),
        ]:
            if self.cur_name(pos) == "zcraft_decorations:deng_1":
                self.remove_decor(pos)

        # Clear existing ceiling cross-beam at Z=2576 inside the booth footprint & canopy edge
        for x in range(-5272, -5263):
            if self.cur_name((x, 52, 2576)) == "framedblocks:framed_collapsible_block":
                self.put_air((x, 52, 2576))

        # 1B. Booth floor (Y=48): dark polished_deepslate perimeter + smooth_stone center
        for x in range(-5271, -5262):
            for z in range(2572, 2581):
                if (x, z) in {(-5271, 2580), (-5270, 2580)} or (-5263 <= x <= -5261 and 2574 <= z <= 2576):
                    continue  # existing columns
                is_edge = x in (-5271, -5270, -5264, -5263) or z in (2572, 2579, 2580)
                self.put_solid((x, 48, z), "minecraft:polished_deepslate" if is_edge else "minecraft:smooth_stone")

        # 1C. West wall of dispatch booth (X=-5271, Z=2572..2579)
        #     Z=2572: corner pylon; Z=2573..2575: viewing window; Z=2576: middle pylon;
        #     Z=2577..2578: 2x3 open doorway; Z=2579: pylon into 2x2 column
        for z in (2572, 2576, 2579):
            self.put_solid((-5271, 49, z), "minecraft:polished_deepslate")
            self.put_solid((-5271, 50, z), "minecraft:gray_concrete")
            self.put_solid((-5271, 51, z), "minecraft:gray_concrete")
            self.put_solid((-5271, 52, z), "minecraft:chiseled_quartz_block")

        for z in (2573, 2574, 2575):
            self.put_solid((-5271, 49, z), "minecraft:polished_deepslate")
            self.put_solid((-5271, 50, z), "minecraft:gray_stained_glass")
            self.put_solid((-5271, 51, z), "minecraft:gray_stained_glass")
            self.put_solid((-5271, 52, z), "minecraft:gray_concrete")

        # 2x3 doorway into booth at X=-5271, Z=2577..2578
        for z in (2577, 2578):
            self.put_solid((-5271, 48, z), "minecraft:polished_deepslate")
            for y in (49, 50, 51):
                self.put_air((-5271, y, z))
            self.put_solid((-5271, 52, z), "minecraft:polished_deepslate")

        # 1D. South panoramic window wall of booth (Z=2580, X=-5269..-5263)
        for x in range(-5269, -5263):
            self.put_solid((x, 49, 2580), "minecraft:polished_deepslate")
            if x == -5266:
                self.put_solid((x, 50, 2580), "minecraft:iron_bars", east="true", west="true")
                self.put_solid((x, 51, 2580), "minecraft:iron_bars", east="true", west="true")
            else:
                self.put_solid((x, 50, 2580), "minecraft:gray_stained_glass")
                self.put_solid((x, 51, 2580), "minecraft:gray_stained_glass")
            self.put_solid((x, 52, 2580), "minecraft:gray_concrete")
        # SE corner pylon (-5263, 49..52, 2580)
        self.put_solid((-5263, 49, 2580), "minecraft:polished_deepslate")
        self.put_solid((-5263, 50, 2580), "minecraft:gray_concrete")
        self.put_solid((-5263, 51, 2580), "minecraft:gray_concrete")
        self.put_solid((-5263, 52, 2580), "minecraft:chiseled_quartz_block")

        # 1E. East wall of booth (X=-5263, Z=2572..2573 solid, Z=2574..2576 existing 3x3 column, Z=2577..2579 window)
        for z in (2572, 2573):
            self.put_solid((-5263, 49, z), "minecraft:polished_deepslate")
            self.put_solid((-5263, 50, z), "minecraft:stone_bricks")
            self.put_solid((-5263, 51, z), "minecraft:stone_bricks")
            self.put_solid((-5263, 52, z), "minecraft:chiseled_quartz_block")
        for z in (2577, 2578, 2579):
            self.put_solid((-5263, 49, z), "minecraft:polished_deepslate")
            self.put_solid((-5263, 50, z), "minecraft:gray_stained_glass")
            self.put_solid((-5263, 51, z), "minecraft:gray_stained_glass")
            self.put_solid((-5263, 52, z), "minecraft:gray_concrete")

        # 1F. FramedBlocks sloped outer eaves / ceiling canopy around the dispatch booth (Y=52)
        #     West eave (X=-5272, Z=2572..2580): East edge flush 16/16 to booth wall, West edge 8/16
        #     Wait: Z=2576 connects to existing west cross-beam (depths=(8,8,8,8) on X=-5276..-5273),
        #     so on X=-5272, Z=2576 use (8,8,16,16) which smoothly joins the 8/16 beam on West & 16/16 wall on East!
        for z in range(2572, 2581):
            self.put_solid((-5272, 53, z), "minecraft:stone_bricks")
            self.put_frame((-5272, 52, z), "minecraft:gray_concrete", "down", (8, 8, 16, 16))
        #     South eave (Z=2581, X=-5269..-5263): North edge flush 16/16 to booth wall, South edge 8/16
        for x in range(-5269, -5262):
            self.put_solid((x, 53, 2581), "minecraft:stone_bricks")
            self.put_frame((x, 52, 2581), "minecraft:gray_concrete", "down", (8, 16, 16, 8))

        # 1G. Reinforced concrete safe niche cut into north wall Z=2571 at X=-5269
        for x in range(-5270, -5267):
            for y in range(48, 53):
                self.put_solid((x, y, 2570), "minecraft:deepslate_bricks")
        for x in (-5270, -5268):
            for y in range(49, 53):
                self.put_solid((x, y, 2571), "minecraft:polished_deepslate")
        self.put_solid((-5269, 48, 2571), "minecraft:polished_deepslate")
        self.put_air((-5269, 49, 2571))
        self.put_air((-5269, 50, 2571))
        self.put_solid((-5269, 51, 2571), "minecraft:iron_bars", east="true", west="true")
        self.put_solid((-5269, 52, 2571), "minecraft:polished_deepslate")

        # 1H. Recessed warm worklight in booth ceiling directly over the main dispatch desk + standard deng_1
        #     Coffer at (-5267, 53, 2579) backed by stone_bricks at Y=54
        self.put_solid((-5267, 54, 2579), "minecraft:stone_bricks")
        self.put_solid((-5267, 53, 2579), "minecraft:shroomlight")
        self.put_solid((-5267, 52, 2579), "minecraft:gray_stained_glass")
        self.place_decor("deng_1", (-5267, 52, 2575), "east")

        # 1I. Booth interior props (checked for 0 wall/prop overlap, tabletops strictly on anchor top!)
        # Safe in concrete niche
        self.place_decor("sfz_baoxiangui", (-5269, 49, 2571), "south")
        # Radio comms rack along north wall (occupies X=-5267..-5266, Z=2572, Y=49..50)
        self.place_decor("guang_bo_2", (-5266, 49, 2572), "south")
        # Low filing cabinet + tabletop vintage radio strictly on its anchor (not collision_proxy!)
        self.place_decor("sfz_xiaowenjiangui", (-5265, 49, 2572), "south")
        self.place_decor("sfz_laoshishouyinji", (-5265, 50, 2572), "south", allow_tabletop=True)
        # Tall filing cabinet in NE corner
        self.place_decor("sfz_wenjiangui", (-5264, 49, 2572), "south")
        # Main dispatch PC workstation facing south panoramic window (dian_nao_zhuo occupies X=-5268..-5266, Z=2579)
        self.place_decor("dian_nao_zhuo", (-5267, 49, 2579), "north")
        self.place_decor("sfz_dengzi", (-5267, 49, 2578), "south")
        # Side duty desk under west window (sfz_zhuozi_2 east occupies Z=2573..2574) + desk lamp on anchor + chair
        self.place_decor("sfz_zhuozi_2", (-5270, 49, 2574), "east")
        self.place_decor("sfz_taidengai", (-5270, 50, 2574), "east", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5269, 49, 2574), "west")
        # Trash bin in SE booth corner
        self.place_decor("sfz_lajitong", (-5264, 49, 2579), "north")
        # Storytelling clutter: abandoned folders by safe/archive, briefcase by chair, subtle paper litter
        self.place_decor("sfz_wenjian_33", (-5268, 49, 2572), "south")
        self.place_decor("sfz_wenjian_36", (-5265, 49, 2574), "west")
        self.place_decor("sfz_gongwenbao", (-5268, 49, 2578), "east")
        self.place_decor("sfz_laji_4", (-5265, 49, 2578), "north")
        self.place_decor("sfz_shuipinglaji", (-5264, 49, 2577), "west")

        # 1J. Recessed technical niche in west wall opposite the booth (X=-5278, Z=2573..2577)
        #     Solid deepslate_bricks backing at X=-5279
        for z in range(2572, 2579):
            for y in range(48, 53):
                self.put_solid((-5279, y, z), "minecraft:deepslate_bricks")
        for z in range(2573, 2578):
            self.put_solid((-5278, 48, z), "minecraft:polished_deepslate")
            self.put_solid((-5278, 52, z), "minecraft:polished_deepslate")
            for y in (49, 50, 51):
                self.put_air((-5278, y, z))
        # Vertical copper riser pipe #1 (north end of niche, Z=2573)
        self.put_solid((-5278, 49, 2573), "minecraft:copper_block")
        self.put_solid((-5278, 50, 2573), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5278, 51, 2573), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5278, 52, 2573), "minecraft:exposed_copper")
        # Vertical steel/copper riser pipe #2 (south end of niche, Z=2577)
        self.put_solid((-5278, 49, 2577), "minecraft:exposed_copper")
        self.put_solid((-5278, 50, 2577), "minecraft:iron_bars")
        self.put_solid((-5278, 51, 2577), "minecraft:iron_bars")
        self.put_solid((-5278, 52, 2577), "minecraft:oxidized_copper")
        # Flush breaker panel dian_xiang_2 inside niche (occupies X=-5278, Z=2574..2576, Y=49..50, backed by X=-5279)
        self.place_decor("dian_xiang_2", (-5278, 49, 2575), "east")
        # Wall-mounted maintenance panel + fuel can + toolbox in adjacent SW niche angle (Z=2578..2581)
        self.place_decor("dian_xiang_5", (-5276, 49, 2579), "east")
        self.place_decor("sfz_dishangdeqiyoutong", (-5276, 49, 2578), "east")
        self.place_decor("sfz_gongjuxiang", (-5276, 49, 2581), "east")

        # 1K. Floor drainage grate trench (Y=48) along west tech niche & front of dispatch booth
        west_trench = [(-5275, z) for z in range(2572, 2583)] + [(-5277, 2573), (-5276, 2573), (-5277, 2577), (-5276, 2577)]
        west_pipes = {(-5275, 2574), (-5275, 2577), (-5275, 2580), (-5277, 2573)}
        self.put_drain_trench(west_trench, trapdoor_facing="east", pipe_cells=west_pipes)

        # 1L. Auxiliary backup-power pocket behind east 3x3 column (X=-5259, Z=2573..2579)
        self.place_decor("dian_xiang_5", (-5259, 49, 2574), "west")
        self.place_decor("sfz_dianping", (-5259, 49, 2576), "west")
        self.place_decor("sfz_youtong", (-5259, 49, 2578), "west")
        self.place_decor("sfz_laji_3", (-5260, 49, 2579), "west")

        # 1M. South wall storage & litter along Z=2588 in west hall (keeping Z=2582..2587 wide open!)
        self.place_decor("sfz_cangkuxiangzi", (-5269, 49, 2588), "north")
        self.place_decor("huo_jia_3", (-5264, 49, 2588), "north")
        self.place_decor("sfz_laji_5", (-5272, 49, 2588), "east")
        self.place_decor("sfz_laji_4", (-5266, 49, 2588), "north")
        self.place_decor("sfz_shuipinglaji", (-5261, 49, 2588), "north")

    # =========================================================================
    # 2. CENTRAL AIRLOCK BULKHEAD & TWO-ECHELON GUARD CHECKPOINT (X=-5257..-5225)
    # =========================================================================
    def step2_central_airlock_and_checkpoint(self):
        self.part = "2_airlock_checkpoint"

        # 2A. Clear legacy ceiling beams/lamps that conflict with the inspection booth, bulkhead, or cables
        for x in (-5258, -5257, -5250, -5249, -5248, -5247):
            for z in range(2582, 2591):
                if self.cur_name((x, 52, z)) == "framedblocks:framed_collapsible_block":
                    self.put_air((x, 52, z))
        for pos in [
            (-5256, 52, 2583),
            (-5252, 52, 2587),
            (-5248, 52, 2583),
            (-5245, 52, 2588),
        ]:
            if self.cur_name(pos) == "zcraft_decorations:deng_1":
                self.remove_decor(pos)

        # 2B. Inspection Booth along north wall Z=2581 (X=-5257..-5252, Z=2582..2584)
        #     Leaves a full 2-block-wide (X=-5251..-5250) entry vestibule between booth & bulkhead X=-5249!
        for x in range(-5257, -5251):
            for z in range(2582, 2585):
                self.put_solid((x, 48, z), "minecraft:polished_deepslate")
        # West wall of inspection booth (X=-5257, Z=2582..2584)
        for z in (2582, 2584):
            self.put_solid((-5257, 49, z), "minecraft:polished_deepslate")
            self.put_solid((-5257, 50, z), "minecraft:gray_concrete")
            self.put_solid((-5257, 51, z), "minecraft:gray_concrete")
            self.put_solid((-5257, 52, z), "minecraft:chiseled_quartz_block")
        self.put_solid((-5257, 49, 2583), "minecraft:polished_deepslate")
        self.put_solid((-5257, 50, 2583), "minecraft:gray_stained_glass")
        self.put_solid((-5257, 51, 2583), "minecraft:gray_stained_glass")
        self.put_solid((-5257, 52, 2583), "minecraft:gray_concrete")

        # South screening partition of inspection booth (Z=2584, X=-5256..-5252)
        for x in range(-5256, -5252):
            self.put_solid((x, 49, 2584), "minecraft:polished_deepslate")
            if x in (-5255, -5254):
                self.put_solid((x, 50, 2584), "minecraft:iron_bars", east="true", west="true")
                self.put_solid((x, 51, 2584), "minecraft:iron_bars", east="true", west="true")
            else:
                self.put_solid((x, 50, 2584), "minecraft:gray_stained_glass")
                self.put_solid((x, 51, 2584), "minecraft:gray_stained_glass")
            self.put_solid((x, 52, 2584), "minecraft:gray_concrete")
        # SE corner pylon (-5252, 49..52, 2584) leaving X=-5252, Z=2582..2583 open as 2x3 doorway!
        self.put_solid((-5252, 49, 2584), "minecraft:polished_deepslate")
        self.put_solid((-5252, 50, 2584), "minecraft:gray_concrete")
        self.put_solid((-5252, 51, 2584), "minecraft:gray_concrete")
        self.put_solid((-5252, 52, 2584), "minecraft:chiseled_quartz_block")
        for z in (2582, 2583):
            self.put_solid((-5252, 52, z), "minecraft:polished_deepslate")
        # Framed canopy over inspection window (Z=2585, X=-5257..-5252, Y=52)
        for x in range(-5257, -5251):
            self.put_solid((x, 53, 2585), "minecraft:stone_bricks")
            self.put_frame((x, 52, 2585), "minecraft:gray_concrete", "down", (8, 16, 16, 8))

        # Inspection booth interior props & light
        self.place_decor("deng_1", (-5254, 52, 2583), "east")
        self.place_decor("sfz_zhuozi_2", (-5254, 49, 2582), "south")
        self.place_decor("sfz_laoshishouyinji", (-5254, 50, 2582), "south", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5254, 49, 2583), "north")
        self.place_decor("sfz_xiaowenjiangui", (-5256, 49, 2582), "south")
        self.place_decor("yi_lao_xiang_1", (-5256, 50, 2582), "south", allow_tabletop=True)
        self.place_decor("sfz_wenjian_35", (-5255, 49, 2583), "south")

        # Screening lane floor strips & south-wall sandbag/concrete curb (keeping Z=2585..2587 3-block clear!)
        for x in range(-5257, -5249):
            self.put_solid((x, 48, 2585), "minecraft:polished_deepslate")
        self.place_decor("sfz_xiao_sha_qiang", (-5255, 49, 2588), "west")
        self.put_solid((-5254, 49, 2588), "minecraft:polished_deepslate")
        self.place_decor("sfz_laji_4", (-5253, 49, 2588), "north")
        self.place_decor("deng_1", (-5253, 52, 2587), "east")

        # 2C. MASSIVE 3-BLOCK AIRLOCK BULKHEAD ARCH (X=-5249..-5247, Z=2582..2589)
        #     Clear 4-block-wide portal: Z=2584..2587, Y=49..52 (with raised Y=53 gate slot at X=-5248)
        #     Solid roof backing at Y=54 above the raised arch coffer
        for x in range(-5250, -5245):
            for z in range(2582, 2590):
                self.put_solid((x, 54, z), "minecraft:stone_bricks")

        # Threshold track on floor Y=48 across portal Z=2584..2587
        for z in range(2584, 2588):
            self.put_solid((-5249, 48, z), "minecraft:polished_deepslate")
            self.put_solid((-5248, 48, z), "minecraft:deepslate_tiles")
            self.put_solid((-5247, 48, z), "minecraft:polished_deepslate")

        # North abutment (Z=2582..2583) & South abutment (Z=2588..2589)
        for z in (2582, 2583, 2588, 2589):
            for x in (-5249, -5248, -5247):
                self.put_solid((x, 48, z), "minecraft:polished_deepslate")
                self.put_solid((x, 49, z), "minecraft:polished_deepslate")
                self.put_solid((x, 50, z), "minecraft:deepslate_bricks" if x != -5248 else "minecraft:deepslate_tiles")
                self.put_solid((x, 51, z), "minecraft:deepslate_bricks" if x != -5248 else "minecraft:deepslate_tiles")
                self.put_solid((x, 52, z), "minecraft:polished_deepslate")
                self.put_solid((x, 53, z), "minecraft:stone_bricks")

        # Built-in signal indicator lights in the abutments at Y=51 (NO TEXT!):
        #   North abutment Z=2583: red_stained_glass on both faces + shroomlight core at X=-5248
        #   South abutment Z=2588: orange_stained_glass on both faces + shroomlight core at X=-5248
        self.put_solid((-5248, 51, 2583), "minecraft:shroomlight")
        self.put_solid((-5249, 51, 2583), "minecraft:red_stained_glass")
        self.put_solid((-5247, 51, 2583), "minecraft:red_stained_glass")
        self.put_solid((-5248, 51, 2588), "minecraft:shroomlight")
        self.put_solid((-5249, 51, 2588), "minecraft:orange_stained_glass")
        self.put_solid((-5247, 51, 2588), "minecraft:orange_stained_glass")

        # Stepped concrete bulkhead ribs with FramedBlocks haunches (0/16 step!) at X=-5249 and X=-5247, Y=52
        for x in (-5249, -5247):
            for z in range(2584, 2588):
                self.put_solid((x, 53, z), "minecraft:polished_deepslate")
            # North haunch at Z=2584 (NW=16, NE=16 flush to Z=2583 abutment; SW=10, SE=10 to beam)
            self.put_frame((x, 52, 2584), "minecraft:polished_deepslate", "down", (10, 16, 16, 10))
            # Center beam span at Z=2585..2586
            self.put_frame((x, 52, 2585), "minecraft:polished_deepslate", "down", (10, 10, 10, 10))
            self.put_frame((x, 52, 2586), "minecraft:polished_deepslate", "down", (10, 10, 10, 10))
            # South haunch at Z=2587 (SW=16, SE=16 flush to Z=2588 abutment; NW=10, NE=10 to beam)
            self.put_frame((x, 52, 2587), "minecraft:polished_deepslate", "down", (16, 10, 10, 16))

        # Central bulkhead slot (X=-5248, Z=2584..2587): clear Y=49..52, raised steel blast-gate edge at Y=53
        for z in range(2584, 2588):
            for y in (49, 50, 51, 52):
                self.put_air((-5248, y, z))
            self.put_solid((-5248, 53, z), "minecraft:iron_bars", north="true", south="true")

        # 2D. Continuous industrial cable runs (raidpack:bunker_cable, >=12 blocks, anchored at both ends!)
        #     Run 1: East side of bulkhead X=-5246..-5231 along north wall Z=2582 (on Z=2583, Y=51, 16 blocks!)
        #            West end touches bulkhead (-5247, 51, 2583); East end touches NE diagonal wall (-5230, 51, 2583)
        for x in range(-5246, -5230):
            self.put_cable((x, 51, 2583), axis="x", mount="wall_north")
        #     Run 2: West side of bulkhead X=-5262..-5250 overhead along Z=2582, Y=52 (13 blocks!)
        #            West end touches dispatch booth/column wall (-5263, 52, 2582? wait check (-5263,52,2582) -> air!).
        #            Better: Run 2 along north wall Z=2581 (on Z=2582, Y=51) from X=-5255..-5250? That's only 6 blocks inside booth!
        #            Even better: along south wall Z=2589 (on Z=2588, Y=51) from X=-5273..-5250 (24 blocks!!):
        #            West end (-5274, 51, 2588) is solid wall; East end (-5249, 51, 2588) is solid bulkhead!
        for x in range(-5273, -5249):
            self.put_cable((x, 51, 2588), axis="x", mount="wall_south")

        # 2E. Last-stand / aborted-evacuation scene just east of airlock (X=-5246..-5240, Z=2587..2590)
        #     Abandoned pallet jack di_niu_1 at (-5244, 49, 2588, west) -> occupies X=-5245..-5243, Z=2588
        self.place_decor("di_niu_1", (-5244, 49, 2588), "west")
        #     Dropped toolbox by bulkhead abutment
        self.place_decor("sfz_gongjuxiang", (-5246, 49, 2589), "north")
        #     Pried-open red weapon case + scattered meds + broken pistol
        self.place_decor("sfz_wuqibaoxianxiang", (-5242, 49, 2589), "north")
        self.place_decor("sfz_sanluoyaopin", (-5241, 49, 2589), "north")
        self.place_decor("sfz_shouqiang", (-5241, 49, 2588), "west")
        #     Damaged cladding on south wall Z=2590 (X=-5242..-5239, backed by deepslate_bricks on Z=2591!)
        for x in range(-5242, -5238):
            for y in (49, 50, 51):
                self.put_solid((x, y, 2591), "minecraft:deepslate_bricks")
        self.put_solid((-5241, 50, 2590), "minecraft:cracked_stone_bricks")
        self.put_solid((-5240, 50, 2590), "minecraft:cobblestone")
        self.put_solid((-5240, 51, 2590), "minecraft:cracked_stone_bricks")
        self.put_solid((-5239, 50, 2590), "minecraft:stone_brick_stairs", facing="south", half="bottom", shape="straight")
        #     Rubble strictly underneath the wall damage (outside di_niu_1 Z=2588 overhang)
        self.place_decor("sfz_dishangsanluodezhuantou", (-5240, 49, 2589), "north")
        self.place_decor("sfz_laji_5", (-5246, 49, 2588), "east")

        # 2F. TWO-ECHELON DEFENSIVE LINE (tactical zigzag, >=3-4 blocks wide everywhere!)
        #     Echelon 1: North flank firing position (X=-5241..-5234, Z=2583..2585)
        #                Alternating sandbags & concrete parapet blocks with firing embrasure!
        #                Clear pass to the south: Z=2586..2588 (3-4 blocks wide!)
        self.place_decor("sfz_xiao_sha_qiang", (-5241, 49, 2583), "west")
        self.put_solid((-5241, 49, 2584), "minecraft:polished_deepslate")
        self.put_solid((-5241, 50, 2584), "minecraft:polished_deepslate_slab", type="bottom", waterlogged="false")
        self.place_decor("sfz_xiao_sha_qiang", (-5241, 49, 2585), "west")
        self.put_solid((-5240, 49, 2585), "minecraft:polished_deepslate")
        self.place_decor("sfz_xiao_sha_qiang", (-5239, 49, 2585), "south")
        #     Supply & weapons BEHIND Echelon 1 cover (flush to north wall Z=2582 -> on Z=2583)
        self.place_decor("sfz_csdanyaoxiang", (-5239, 49, 2583), "south")
        self.place_decor("sfz_wuqimuxiang", (-5237, 49, 2583), "south")  # occupies X=-5238..-5237
        self.place_decor("sfz_qiangguizi", (-5235, 49, 2583), "south")   # occupies X=-5236..-5235, Y=49..50
        self.place_decor("sfz_heisebeibao", (-5234, 49, 2583), "south")
        self.place_decor("sfz_tiejiazi", (-5232, 49, 2583), "south")
        #     Combat litter inside firing bay
        self.place_decor("sfz_laji_4", (-5240, 49, 2584), "west")
        self.place_decor("sfz_dishangguantou_1", (-5239, 49, 2584), "south")
        self.place_decor("sfz_shuipinglaji", (-5236, 49, 2584), "south")

        #     Echelon 2: South-east firing position covering shaft turn (X=-5235..-5229, Z=2589..2594)
        #                Clear pass to the north/east: Z=2584..2588 & X=-5231..-5226 (4-5 blocks wide!)
        self.place_decor("sfz_xiao_sha_qiang", (-5235, 49, 2591), "west")
        self.put_solid((-5235, 49, 2590), "minecraft:polished_deepslate")
        self.put_solid((-5235, 50, 2590), "minecraft:polished_deepslate_slab", type="bottom", waterlogged="false")
        self.put_solid((-5235, 49, 2589), "minecraft:polished_deepslate")
        self.place_decor("sfz_xiao_sha_qiang", (-5234, 49, 2589), "north")
        self.put_solid((-5233, 49, 2589), "minecraft:polished_deepslate")
        #     Supply, ammo & barrels BEHIND Echelon 2 cover
        self.place_decor("sfz_dakaideyiliaoxiang", (-5234, 49, 2591), "east")
        self.place_decor("sfz_csdanyaoxiang", (-5232, 49, 2591), "west")
        self.place_decor("sfz_csmuxiang", (-5233, 49, 2592), "north")  # occupies X=-5233..-5232
        self.place_decor("sfz_youtong", (-5231, 49, 2593), "north")
        self.place_decor("sfz_youtong", (-5230, 49, 2593), "west")
        self.place_decor("sfz_laji_5", (-5234, 49, 2592), "north")
        self.place_decor("sfz_lajidai", (-5232, 49, 2593), "north")
        #     Subtle edge litter near NE curve (off the main path)
        self.place_decor("sfz_laji_3", (-5227, 49, 2589), "west")

        # 2G. Transverse floor drainage grates before the South Spiral Shaft
        #     Main pre-shaft cross drain at Z=2595 (X=-5231..-5226) + recessed wall grate intakes
        pre_shaft_trench = [(x, 2595) for x in range(-5231, -5225)]
        self.put_drain_trench(pre_shaft_trench, trapdoor_facing="north", pipe_cells={(-5230, 2595), (-5227, 2595)})
        for wx, back_x in ((-5232, -5233), (-5225, -5224)):
            self.put_solid((back_x, 48, 2595), "minecraft:deepslate_bricks")
            self.put_solid((wx, 48, 2595), "minecraft:iron_bars")

        #     Shaft portal amber beacons flanking tunnel entry at Z=2599 (no text!)
        self.put_solid((-5226, 51, 2599), "minecraft:shroomlight")
        self.put_solid((-5225, 51, 2599), "minecraft:orange_stained_glass")
        self.put_solid((-5220, 51, 2599), "minecraft:shroomlight")
        self.put_solid((-5221, 51, 2599), "minecraft:orange_stained_glass")

        #     Threshold cross drain right before entering the spiral shaft cylinder (Z=2604, X=-5219..-5217)
        threshold_trench = [(x, 2604) for x in range(-5219, -5216)]
        self.put_drain_trench(threshold_trench, trapdoor_facing="north", pipe_cells={(-5218, 2604)})
        #     Trim raw overhanging stone lip at the shaft throat ceiling (Z=2606, X=-5217..-5216, Y=51..52)
        #     so the tunnel enters the shaft cleanly at full 3-block headroom!
        for x in (-5217, -5216):
            self.put_air((x, 51, 2606))
        self.put_air((-5217, 52, 2606))

    # =========================================================================
    # 3. SOUTH SPIRAL SHAFT BASE ENGINEERING INLET (X=-5224..-5213, Z=2605..2616)
    # =========================================================================
    def step3_south_shaft_base(self):
        self.part = "3_south_shaft_base"

        # 3A. Clean polished_deepslate floor collar around the central 2x2 column (X=-5219..-5218, Z=2610..2611)
        for x in range(-5220, -5216):
            for z in range(2609, 2613):
                if -5219 <= x <= -5218 and 2610 <= z <= 2611:
                    continue
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:polished_deepslate")

        # 3B. Recessed engineering utility inlet along the unused west shaft wall (X=-5223, Z=2609..2611, Y=49..51)
        #     Strictly preserves ALL spiral staircase treads (Y=49..76)!
        #     Hermetic backing at X=-5224 (within ZONE_X0=-5280..ZONE_X1=-5213!)
        for z in range(2608, 2613):
            for y in range(48, 53):
                self.put_solid((-5224, y, z), "minecraft:deepslate_bricks")

        # Carve valve/riser niche at X=-5223, Z=2609..2611, Y=49..51
        for z in (2609, 2610, 2611):
            self.put_solid((-5223, 48, z), "minecraft:polished_deepslate")
            self.put_solid((-5223, 52, z), "minecraft:polished_deepslate")
            for y in (49, 50, 51):
                self.put_air((-5223, y, z))

        # Z=2609: Vertical copper riser pipe inside niche
        self.put_solid((-5223, 49, 2609), "minecraft:exposed_copper")
        self.put_solid((-5223, 50, 2609), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5223, 51, 2609), "minecraft:copper_block")
        self.put_solid((-5223, 52, 2609), "minecraft:exposed_copper")

        # Z=2610: Valve collector niche (cauldron sump Y=49, wall-mounted valve lever Y=50, iron_bars Y=51)
        self.put_solid((-5223, 49, 2610), "minecraft:cauldron")
        self.put_solid((-5223, 50, 2610), "minecraft:lever", face="wall", facing="east", powered="false")
        self.put_solid((-5223, 51, 2610), "minecraft:iron_bars")

        # Z=2611: Grounded low-level engineering light (shroomlight in X=-5224 behind iron_bars at Y=49) + riser above
        self.put_solid((-5224, 49, 2611), "minecraft:shroomlight")
        self.put_solid((-5223, 49, 2611), "minecraft:iron_bars")
        self.put_solid((-5223, 50, 2611), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5223, 51, 2611), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5223, 52, 2611), "minecraft:oxidized_copper")

        # 3C. Companion outer vertical riser pipe along unused NW wall corner (-5222, 49..52, 2608)
        #     (No staircase tread passes here at Y=49..53!)
        self.put_solid((-5222, 48, 2608), "minecraft:polished_deepslate")
        self.put_solid((-5222, 49, 2608), "minecraft:copper_block")
        self.put_solid((-5222, 50, 2608), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5222, 51, 2608), "minecraft:lightning_rod", facing="up", powered="false", waterlogged="false")
        self.put_solid((-5222, 52, 2608), "minecraft:exposed_copper")

        # 3D. Second grounded low-level light recessed at NW entry wall (-5222, 49, 2607 backed by -5223)
        self.put_solid((-5223, 49, 2607), "minecraft:shroomlight")
        self.put_solid((-5222, 49, 2607), "minecraft:iron_bars")

    def build(self):
        self.step0_cleanup_legacy()
        self.step1_west_dispatch_and_comms()
        self.step2_central_airlock_and_checkpoint()
        self.step3_south_shaft_base()
        return self


class _PlanWorldAdapter:
    def __init__(self, plan: SouthHallPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


class _PlanEntitiesView:
    def __init__(self, plan: SouthHallPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


def run_all_assertions(view_or_plan, geom: ZCraftGeometryDB, label: str = "CHECK") -> dict:
    is_plan = isinstance(view_or_plan, SouthHallPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan
    cache = load_shape_cache()

    def bname(pos):
        return view_or_plan.cur_name(pos) if is_plan else get(view_or_plan.block(pos), "Name")

    def bprops(pos):
        return view_or_plan.cur_props(pos) if is_plan else get(view_or_plan.block(pos), "Properties", {})

    def bbe(pos):
        return view_or_plan.cur_be(pos) if is_plan else view_or_plan.entities.get(pos)

    report: dict[str, object] = {}

    # 1. Strict 3D boundary check (when running on plan)
    if is_plan:
        for x, y, z in view_or_plan.edits:
            assert ZONE_X0 <= x <= ZONE_X1 and ZONE_Y0 <= y <= ZONE_Y1 and ZONE_Z0 <= z <= ZONE_Z1, (
                f"[{label}] Out-of-bounds edit at {(x, y, z)}"
            )
        report["strict_3d_bounds"] = f"PASS (0 out-of-bounds among {len(view_or_plan.edits)} edits)"

    # 2. Zero signs (*_sign), zero text ZCraft props, zero redstone_block in zone
    bad_signs = []
    bad_redstone = []
    for x in range(ZONE_X0, ZONE_X1 + 1):
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            for y in range(ZONE_Y0, ZONE_Y1 + 1):
                n = bname((x, y, z))
                if n.endswith("_sign") or n.endswith("_hanging_sign"):
                    bad_signs.append((x, y, z, n))
                elif n.startswith("zcraft_decorations:"):
                    pid = n.split(":", 1)[1]
                    if any(pid.startswith(p) for p in BANNED_TEXT_ZCRAFT_PREFIXES):
                        bad_signs.append((x, y, z, n))
                elif n == "minecraft:redstone_block":
                    bad_redstone.append((x, y, z))
    assert not bad_signs, f"[{label}] Forbidden signs/text props found: {bad_signs[:10]}"
    assert not bad_redstone, f"[{label}] Stray redstone_block found: {bad_redstone[:10]}"
    report["zero_signs_and_text"] = "PASS (0 signs, 0 text props, 0 redstone_blocks)"

    # 3. Cable continuity check: ZERO cable stubs < 5 blocks, all endpoints terminated against solid blocks
    cable_cells = {
        (x, y, z)
        for x in range(ZONE_X0, ZONE_X1 + 1)
        for z in range(ZONE_Z0, ZONE_Z1 + 1)
        for y in range(ZONE_Y0, ZONE_Y1 + 1)
        if bname((x, y, z)) == "raidpack:bunker_cable"
    }
    visited_c: set[tuple[int, int, int]] = set()
    cable_runs = []
    for c in sorted(cable_cells):
        if c in visited_c:
            continue
        comp = []
        q = deque([c])
        visited_c.add(c)
        while q:
            u = q.popleft()
            comp.append(u)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                v = (u[0] + dx, u[1] + dy, u[2] + dz)
                if v in cable_cells and v not in visited_c:
                    visited_c.add(v)
                    q.append(v)
        assert len(comp) >= 5, f"[{label}] Short cable stub (<5 blocks) found: len={len(comp)} {comp}"
        # Check open ends terminate into solid wall/bulkhead along their axis
        for u in comp:
            axis = get(bprops(u), "axis", "x")
            dirs = {"x": ((1, 0, 0), (-1, 0, 0)), "y": ((0, 1, 0), (0, -1, 0)), "z": ((0, 0, 1), (0, 0, -1))}[axis]
            for d in dirs:
                nb = (u[0] + d[0], u[1] + d[1], u[2] + d[2])
                if nb not in cable_cells:
                    assert is_solid_full_wall(bname(nb)), f"[{label}] Open-ended cable at {u} facing {nb} ({bname(nb)})"
        cable_runs.append(len(comp))
    report["cable_continuity"] = f"PASS ({len(cable_runs)} continuous runs, lengths={cable_runs}, 0 stubs <5)"

    # 4. Full 3D ZCraft prop audit across the ENTIRE zone (Y=47..78)
    EPS = 0.08
    props = []
    for x in range(ZONE_X0, ZONE_X1 + 1):
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            for y in range(47, 62):
                n = bname((x, y, z))
                if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                    pid = n.split(":", 1)[1]
                    fac = get(bprops((x, y, z)), "facing", "north")
                    props.append((x, y, z, pid, fac))

    missing_proxies = []
    wall_overlaps = []
    floating_defects = []
    tabletop_defects = []
    bad_chairs = []
    bad_cabinets = []
    prop_world_boxes = []

    rack_kw = ("huojia", "tiejiazi", "yaojiazi", "wenjiangui", "zi_liao_gui", "yi_liao_gui", "baoxian", "dian_xiang", "qiangguizi")
    chair_kw = ("dengzi", "yizi", "yi_zi", "shafa")

    for ax, ay, az, pid, fac in props:
        # 4a. Every shape_cell proxy must exist
        cells = geom.shape_cells(pid, fac)
        for dx, dy, dz in cells:
            if (dx, dy, dz) != (0, 0, 0):
                q = (ax + dx, ay + dy, az + dz)
                if bname(q) != "zcraft_decorations:collision_proxy":
                    missing_proxies.append(((ax, ay, az), pid, fac, q, bname(q)))

        # 4b. Exact visual boxes vs solid architecture (walls, glass, bulkheads, pillars)
        vb = geom.visual_boxes(pid, fac)
        assert vb, f"[{label}] Empty visual_boxes for {pid}({fac}) at {(ax, ay, az)}"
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

        # 4c. Support / floating / tabletop / wall-mount / ceiling-mount check
        if pid in CEILING_FIXTURES:
            above = bname((ax, ay + 1, az))
            if not is_solid_full_wall(above):
                floating_defects.append(("CEILING_DETACHED", (ax, ay, az), pid, above))
        else:
            below_name = bname((ax, ay - 1, az))
            if below_name == "zcraft_decorations:collision_proxy":
                tabletop_defects.append(("ON_COLLISION_PROXY", (ax, ay, az), pid, fac))
            elif below_name.startswith("zcraft_decorations:"):
                # Verify real tabletop box underneath in support prop's visual_boxes!
                sup_pid = below_name.split(":", 1)[1]
                sup_fac = get(bprops((ax, ay - 1, az)), "facing", "north")
                sup_vb = geom.visual_boxes(sup_pid, sup_fac)
                p_area = max(1e-4, (va[3] - va[0]) * (va[5] - va[2]))
                sup_area = 0.0
                for sb in sup_vb:
                    s_top = (ay - 1) + sb[4]
                    if abs(s_top - va[1]) <= 0.14:
                        ox = max(0.0, min(va[3], ax + sb[3]) - max(va[0], ax + sb[0]))
                        oz = max(0.0, min(va[5], az + sb[5]) - max(va[2], az + sb[2]))
                        sup_area = max(sup_area, ox * oz)
                if sup_area / p_area < 0.60:
                    tabletop_defects.append(("WEAK_TABLETOP_SUPPORT", (ax, ay, az), pid, sup_pid, round(sup_area / p_area, 2)))
            else:
                # Floor support check via audit_floating_props exact surface sampling
                sboxes = get_prop_boxes(cache, pid, fac) or vb
                min_ly = min(b[1] for b in sboxes)
                # Sample foot points across the model footprint
                fx_lo, fx_hi = min(b[0] for b in sboxes), max(b[3] for b in sboxes)
                fz_lo, fz_hi = min(b[2] for b in sboxes), max(b[5] for b in sboxes)
                sample_pts = [
                    (ax + fx_lo + (fx_hi - fx_lo) * t, az + fz_lo + (fz_hi - fz_lo) * u)
                    for t in (0.2, 0.5, 0.8)
                    for u in (0.2, 0.5, 0.8)
                ]
                supported = 0
                for wx, wz in sample_pts:
                    bx, bz = math.floor(wx), math.floor(wz)
                    top_y = block_support_top_y(adapter, cache, bx, ay - 1, bz, wx - bx, wz - bz)
                    if top_y is not None and abs((ay + min_ly) - top_y) <= 0.14:
                        supported += 1
                if supported / len(sample_pts) < 0.60:
                    floating_defects.append(("FLOATING_OR_OVERHANG", (ax, ay, az), pid, f"{supported}/{len(sample_pts)}"))

            # Wall-mounted fixture backing check (e.g. dian_xiang_*)
            if any(kw in pid for kw in WALL_FIXTURE_KEYWORDS):
                back_vec = {"north": (0, 1), "south": (0, -1), "west": (1, 0), "east": (-1, 0)}[fac]
                back_pos = (ax + back_vec[0], ay, az + back_vec[1])
                if not is_solid_full_wall(bname(back_pos)):
                    floating_defects.append(("WALL_DETACHED", (ax, ay, az), pid, fac, back_pos, bname(back_pos)))

        # 4d. Chairs must stand on solid floor and face a desk
        if any(k in pid for k in chair_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            below = bname((ax, ay - 1, az))
            if not is_solid_full_wall(below):
                bad_chairs.append(((ax, ay, az), pid, fac, f"bad_floor={below}"))
            if not any(t in front for t in ("zhuo", "collision_proxy")):
                bad_chairs.append(((ax, ay, az), pid, fac, f"not_facing_desk={front}"))

        # 4e. Cabinet/safe/rack/panel fronts must be clear AIR
        if any(k in pid for k in rack_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            if front not in AIR:
                bad_cabinets.append(((ax, ay, az), pid, fac, f"front_blocked={front}"))

    # 4f. Exact 3D prop-vs-prop visual overlap (>0.08 in all 3 axes)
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
    assert not wall_overlaps, f"[{label}] 3D visual-vs-wall overlaps: {wall_overlaps[:10]}"
    assert not prop_overlaps, f"[{label}] 3D visual prop-vs-prop overlaps: {prop_overlaps[:10]}"
    assert not floating_defects, f"[{label}] Floating/detached props: {floating_defects[:10]}"
    assert not tabletop_defects, f"[{label}] Tabletop/proxy support defects: {tabletop_defects[:10]}"
    assert not bad_chairs, f"[{label}] Bad chairs: {bad_chairs[:10]}"
    assert not bad_cabinets, f"[{label}] Blocked-front cabinets/racks: {bad_cabinets[:10]}"

    report["zcraft_3d_audit"] = (
        f"PASS ({len(props)} props audited: 0 wall overlaps, 0 prop overlaps, "
        f"0 missing proxies, 0 floating/detached, 0 proxy-tabletops, 0 bad chairs, 0 blocked fronts)"
    )

    # 5. FramedBlocks integrity check (solid ceiling above every face=down frame, 0 floating haunches)
    frame_count = 0
    for x in range(ZONE_X0, ZONE_X1 + 1):
        for z in range(ZONE_Z0, ZONE_Z1 + 1):
            for y in range(48, 56):
                if bname((x, y, z)) == "framedblocks:framed_collapsible_block":
                    frame_count += 1
                    be = bbe((x, y, z))
                    assert be is not None, f"[{label}] Missing BlockEntity on frame at {(x, y, z)}"
                    if get(bprops((x, y, z)), "face", "down") == "down":
                        assert is_solid_full_wall(bname((x, y + 1, z))), f"[{label}] Non-solid above frame {(x, y, z)}: {bname((x, y+1, z))}"
                        off = get(be, "offsets", 0)
                        ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
                        sw, nw, ne, se = ds
                        for edge_ds, (dx, dz) in [
                            ((sw, nw), (-1, 0)),
                            ((ne, se), (1, 0)),
                            ((nw, ne), (0, -1)),
                            ((sw, se), (0, 1)),
                        ]:
                            if edge_ds == (16, 16):
                                assert bname((x + dx, y, z + dz)) not in AIR, f"[{label}] Floating haunch at {(x, y, z)} ds={ds}"
    report["framedblocks_integrity"] = f"PASS ({frame_count} frames verified, 0 floating haunches)"

    # 6. Full 2-wide x 3-tall horizontal BFS across the entire hall, booth, inspection booth, airlock, zigzag & drains!
    def is_walkable_floor(x: int, z: int) -> bool:
        fn = bname((x, 48, z))
        if fn in AIR or fn == "minecraft:water" or fn.startswith("zcraft_decorations:"):
            return False
        if fn.endswith("_trapdoor"):
            p = bprops((x, 48, z))
            return get(p, "half") == "top" and get(p, "open") == "false"
        return is_solid_full_wall(fn)

    def is_cell_clear_3h(x: int, z: int) -> bool:
        if not is_walkable_floor(x, z):
            return False
        for y in (49, 50, 51):
            if bname((x, y, z)) not in PASSABLE_NON_SOLID:
                return False
        return True

    def is_2x2_clear_3h(x: int, z: int) -> bool:
        return (
            is_cell_clear_3h(x, z)
            and is_cell_clear_3h(x + 1, z)
            and is_cell_clear_3h(x, z + 1)
            and is_cell_clear_3h(x + 1, z + 1)
        )

    # Start at north seam Z=2547 (X=-5280..-5279 -> top-left anchor (-5280, 2547))
    start_2x2 = (-5280, 2547)
    assert is_2x2_clear_3h(*start_2x2), f"[{label}] North seam start {start_2x2} not 2x2x3 clear!"
    vis2 = {start_2x2}
    q2 = deque([start_2x2])
    while q2:
        cx, cz = q2.popleft()
        # Orthogonal steps (exact 2x2x3 corridor) + diagonal glide (exact >=2.8-wide 3-block diagonal tunnel)
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)):
            nx, nz = cx + dx, cz + dz
            if ZONE_X0 <= nx <= ZONE_X1 - 1 and ZONE_Z0 <= nz <= ZONE_Z1 - 1 and (nx, nz) not in vis2:
                if is_2x2_clear_3h(nx, nz):
                    if dx != 0 and dz != 0:
                        # Ensure diagonal glide passes through full 2-wide overlap (never corner-cutting through walls!)
                        # Two adjacent 2x2 footprints shifted by (+1,+1) share cell (cx+1, cz+1) and also require
                        # the two flanking cells forming the diagonal cross-section to be clear.
                        flank1 = (cx + (2 if dx > 0 else -1), cz + (1 if dz > 0 else 0))
                        flank2 = (cx + (1 if dx > 0 else 0), cz + (2 if dz > 0 else -1))
                        if not (is_cell_clear_3h(*flank1) and is_cell_clear_3h(*flank2)):
                            continue
                    vis2.add((nx, nz))
                    q2.append((nx, nz))

    waypoints_2x3 = {
        "north_seam": (-5280, 2547),
        "west_drain_corridor": (-5275, 2575),
        "inside_dispatch_booth": (-5270, 2577),
        "before_airlock": (-5253, 2585),
        "inside_inspection_booth": (-5253, 2582),
        "through_airlock": (-5248, 2585),
        "past_echelon1_south": (-5241, 2586),
        "past_echelon2_north": (-5235, 2586),
        "over_preshaf_drain": (-5229, 2595),
        "shaft_tunnel_entry": (-5224, 2598),
        "over_threshold_drain": (-5218, 2604),
        "south_shaft_base": (-5218, 2606),
    }
    for wname, wp in waypoints_2x3.items():
        assert wp in vis2, f"[{label}] 2-wide x 3-tall BFS FAILED to reach waypoint '{wname}' at {wp}!"
    report["hall_2x3_bfs"] = f"PASS ({len(waypoints_2x3)}/{len(waypoints_2x3)} waypoints connected with >=2x3 clearance, {len(vis2)} 2x2 states)"

    # 7. Exact 3D player reachability BFS up the South Spiral Shaft from Y=49 to surface Y=75..76
    def stand_height(pos):
        n = bname(pos)
        if n in AIR or n in ("raidpack:bunker_cable", "minecraft:water", "minecraft:lever"):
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
            if n in AIR or n in ("raidpack:bunker_cable", "minecraft:ladder", "minecraft:water", "minecraft:lever"):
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

    # Start strictly from our 2x3 hall BFS arrival cell (-5218, 49, 2606)!
    shaft_start = (-5218, 49 * 2, 2606)
    assert can_stand(*shaft_start), f"[{label}] Shaft start {shaft_start} not standable!"
    s_vis = {shaft_start}
    sq = deque([shaft_start])
    max_yh = shaft_start[1]
    while sq:
        x, yh, z = sq.popleft()
        if yh > max_yh:
            max_yh = yh
        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, nz = x + dx, z + dz
            if not (-5224 <= nx <= -5213 and 2605 <= nz <= 2616):
                continue
            for dyh in (-2, -1, 0, 1, 2):
                nyh = yh + dyh
                if 48 * 2 <= nyh <= 77 * 2 and (nx, nyh, nz) not in s_vis and can_stand(nx, nyh, nz):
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
                    s_vis.add((nx, nyh, nz))
                    sq.append((nx, nyh, nz))

    assert max_yh >= 75 * 2, f"[{label}] South Spiral Shaft BLOCKED! max_Y={max_yh / 2.0}, goal>=75.0"
    report["south_spiral_shaft_3d_bfs"] = f"PASS (Y=49.0 -> Y={max_yh / 2.0:.1f} surface, {len(s_vis)} reachable 3D states)"

    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Safely write enrichment to saves/projecty-world")
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = SouthHallPlan(view, geom).build()

    report = run_all_assertions(plan, geom, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab South Hall & Shaft Base Enrichment ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Strict zone: X={ZONE_X0}..{ZONE_X1}, Z={ZONE_Z0}..{ZONE_Z1}, Y={ZONE_Y0}..{ZONE_Y1}")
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
        bdir = BACKUPS_DIR / f"nii-lab-south-hall-{ts}"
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
