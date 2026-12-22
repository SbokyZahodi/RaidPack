"""Relocate the second locked NII Agroprom special room (`nii_lab` — "Закрытый хим/био отсек НИИ")
from upper Part 1 (24 blocks from `nii_archive`) deep into the underground laboratory, and open the
former upper room into a normal accessible laboratory utility room.

Part A — New hermetically sealed `nii_lab` vault deep in the lab (west of South Quarantine Corridor,
opposite Medbay 6A entrance):
  - Outer concrete shell: X=-5297..-5285, Z=2536..2546, Y=46..54 (preserves corridor corner cell
    (-5285, 48..53, 2536) and surface/rock Y>=55!).
  - Interior (10x7x4): X=-5295..-5286, Z=2538..2544, Y=49..52.
  - Sole isolated 1x2 security vault door opening:
      (-5285, 49, 2541) -> raidpack:security_vault_door[facing=east,half=lower,lock=nii_lab,sealed=true]
      (-5285, 50, 2541) -> raidpack:security_vault_door[facing=east,half=upper,lock=nii_lab,sealed=true]
    Framed on the corridor face (X=-5285, Z=2540..2542, Y=48..52) with black_concrete steel jambs and
    emerald_ore yellow-black industrial threshold & lintel; corridor cable at (-5284, 51, 2538..2546)
    and approach X=-5284..-5282, Z=2539..2543 remain 100% intact and clear.
  - Main gold safe: (-5295, 49, 2541) -> raidpack:granit_gold_safe[facing=east].
  - Strictly 256x256 HD STALKER_X256_PACK materials, 0 vanilla glow/lanterns, 0 signs, FramedBlocks
    monolithic beams (0/16 steps), 2 ceiling deng_1 under solid 16/16 slab, continuous 8-block
    raidpack:bunker_cable run along north wall, verified ZCraft chem/bio props with 0 clipping and
    0 tabletops on collision_proxy.

Part B — Open and convert former `nii_lab` room on the upper level (Part 1):
  - Remove old security_vault_door at (-5170, 62..63, 2368) and emergency portal jambs/lintel;
    widen doorway to a clean open 2x3 passage at (-5171..-5170, 62..64, 2368) -> air with flush
    smooth_stone threshold and matching wall blocks at (-5169, 62..64, 2368).
  - Remove old granit_gold_safe at (-5166, 62, 2376) and place a standard filing cabinet
    zcraft_decorations:sfz_wenjiangui[facing=north] with 0 collisions.
  - Leaves `nii_archive` ((-5171, 62..63, 2344) and (-5175, 62, 2336)) and `b12_storage` 100% untouched.

Dry-run by default; pass --apply (with Minecraft closed) for transactional write with session.lock,
SHA-256 backup in _dev/backups/, stage_plan(..., compact_palette=True) (isLightOn=0), MCA timestamps
with halo, and full read-back verification.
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
    PROTECTED_SPECIAL_POS,
    ZCraftGeometryDB,
    acquire_session_lock,
    is_solid_full_wall,
    make_collapsible_be,
    make_collapsible_state,
    patch_mca_timestamps,
    release_session_lock,
)
from nbtlib import get  # noqa: E402
from purge_nii_lab_lowres_and_glow import BANNED_GLOW, BANNED_LOWRES  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"

STRICTLY_UNTOUCHED = {
    # nii_archive (must remain 100% untouched)
    (-5171, 62, 2344): ("raidpack:security_vault_door", {"facing": "south", "half": "lower", "lock": "nii_archive", "sealed": "true"}),
    (-5171, 63, 2344): ("raidpack:security_vault_door", {"facing": "south", "half": "upper", "lock": "nii_archive", "sealed": "true"}),
    (-5175, 62, 2336): ("raidpack:granit_gold_safe", {"facing": "south"}),
    # b12_storage (must remain 100% untouched)
    (-5538, 65, 2766): ("raidpack:security_vault_door", {"facing": "south", "half": "lower", "lock": "b12_storage", "sealed": "true"}),
    (-5538, 66, 2766): ("raidpack:security_vault_door", {"facing": "south", "half": "upper", "lock": "b12_storage", "sealed": "true"}),
    (-5534, 65, 2757): ("raidpack:granit_gold_safe", {"facing": "west"}),
}

NEW_DOOR_LOWER = (-5285, 49, 2541)
NEW_DOOR_UPPER = (-5285, 50, 2541)
NEW_SAFE_POS = (-5295, 49, 2541)

OLD_DOOR_LOWER = (-5170, 62, 2368)
OLD_DOOR_UPPER = (-5170, 63, 2368)
OLD_SAFE_POS = (-5166, 62, 2376)

BANNED_TEXT_PROPS = (
    "biaozhi",
    "gao_shi_pai",
    "gao_shipai",
    "guang_gao",
    "guanggao",
    "qiang_zhi",
    "di_tie_pai",
    "heibanbao",
    "sfz_exit",
    "sfz_cshaibao",
    "sfz_cslupai",
    "xin_xi_1",
)


def in_part_a_scope(x: int, y: int, z: int) -> bool:
    if not (-5297 <= x <= -5285 and 2536 <= z <= 2546 and 46 <= y <= 54):
        return False
    # Never overwrite the open corridor corner & wall cable at (-5285, 48..53, 2536)
    if x == -5285 and z == 2536 and y >= 48:
        return False
    return True


def in_part_b_scope(x: int, y: int, z: int) -> bool:
    # Old nii_lab doorway framing & threshold
    if -5171 <= x <= -5169 and 61 <= y <= 65 and z == 2368:
        return True
    # Old nii_lab safe replacement cell (+ upper proxy cell)
    if x == -5166 and y in (62, 63) and z == 2376:
        return True
    return False


def is_solid_arch_for_overlap(name: str) -> bool:
    if name in AIR or name in (
        "raidpack:bunker_cable",
        "minecraft:ladder",
        "minecraft:water",
        "zcraft_decorations:collision_proxy",
    ):
        return False
    if name.startswith("zcraft_decorations:"):
        return False
    return True


def prop_dict(blk: dict) -> dict[str, str]:
    raw = get(blk, "Properties", {})
    if not isinstance(raw, dict):
        return {}
    return {k: str(get(raw, k)) for k in raw}


class RelocateNiiLabPlan:
    def __init__(self, view: WorldView, geom: ZCraftGeometryDB) -> None:
        self.view = view
        self.geom = geom
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.stats: Counter = Counter()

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

    def _assert_safe(self, pos: tuple[int, int, int]) -> None:
        if pos in STRICTLY_UNTOUCHED or pos in PROTECTED_SPECIAL_POS:
            raise ValueError(f"Attempted to modify strictly protected coordinate: {pos}")
        if not (in_part_a_scope(*pos) or in_part_b_scope(*pos)):
            raise ValueError(f"Edit outside strict Part A / Part B scope: {pos}")

    def _check_material(self, full: str) -> None:
        if (
            full in BANNED_MATERIALS
            or full in BANNED_LOWRES
            or full in BANNED_GLOW
            or full.endswith("_sign")
            or "hanging_sign" in full
        ):
            raise ValueError(f"Forbidden block material: {full}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props) -> None:
        full = material if ":" in material else "minecraft:" + material
        self._check_material(full)
        self._assert_safe(pos)
        new_st = state(full, **props)
        if pos not in self.edits and self.orig_block(pos) == new_st and pos not in self.view.entities:
            return
        self.edits[pos] = new_st
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]) -> None:
        self._assert_safe(pos)
        if pos not in self.edits and self.orig_name(pos) in AIR and pos not in self.view.entities:
            return
        self.edits[pos] = state("minecraft:air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str) -> None:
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
    ) -> None:
        full = material if ":" in material else "minecraft:" + material
        self._check_material(full)
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, full, face, depths)
        self.parts[self.part] += 1

    def place_decor(
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        allow_anchor_tabletop: bool = False,
    ) -> None:
        if any(k in name for k in BANNED_TEXT_PROPS):
            raise ValueError(f"Banned sign/poster prop: {name}")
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
                raise ValueError(f"No solid 16/16 ceiling above deng_1 at {pos}: {above}")
        else:
            for dx, dy, dz in cells:
                if dy != 0:
                    continue
                below_pos = (pos[0] + dx, pos[1] - 1, pos[2] + dz)
                below = self.cur_name(below_pos)
                if below == "zcraft_decorations:collision_proxy":
                    raise ValueError(f"Tabletop {name} at {pos} would sit on collision_proxy at {below_pos}!")
                if allow_anchor_tabletop and below.startswith("zcraft_decorations:"):
                    continue
                if not is_solid_full_wall(below):
                    raise ValueError(f"No solid support under {name} at {below_pos}: {below}")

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
    # PART A: New hermetically sealed `nii_lab` vault deep in the lab
    # =========================================================================
    def build_part_a_new_vault(self) -> None:
        self.part = "A_shell_and_arch"

        # 1. Outer hermetically sealed concrete shell (X=-5297..-5285, Z=2536..2546, Y=46..54)
        #    Preserves corridor corner cell (-5285, 48..53, 2536) and never touches Y>=55!
        for x in range(-5297, -5284):
            for z in range(2536, 2547):
                for y in range(46, 55):
                    if not in_part_a_scope(x, y, z):
                        continue
                    in_interior = (-5295 <= x <= -5286) and (2538 <= z <= 2544) and (49 <= y <= 52)
                    if in_interior:
                        self.put_air((x, y, z))
                    elif y == 46:
                        # Sealed concrete sub-foundation
                        self.put_solid((x, y, z), "minecraft:stone_bricks")
                    elif y == 47:
                        # Sub-floor slab (dark andesite directly under drain grates, stone_bricks elsewhere)
                        if -5292 <= x <= -5290 and z == 2539:
                            self.put_solid((x, y, z), "minecraft:andesite")
                        else:
                            self.put_solid((x, y, z), "minecraft:stone_bricks")
                    elif y == 48:
                        if -5295 <= x <= -5286 and 2538 <= z <= 2544:
                            if -5292 <= x <= -5290 and z == 2539:
                                # Grated chemical floor drain over dark andesite sump (no glow!)
                                self.put_solid((x, y, z), "minecraft:orange_concrete")
                            elif (-5293 <= x <= -5289 and z == 2538) or (x == -5287 and z == 2543):
                                # Coherent damp concrete patches adjacent to drain & biohazard containers
                                self.put_solid((x, y, z), "minecraft:clay")
                            else:
                                self.put_solid((x, y, z), "minecraft:smooth_stone")
                        else:
                            self.put_solid((x, y, z), "minecraft:stone_bricks")
                    elif y == 53:
                        if -5296 <= x <= -5285 and 2537 <= z <= 2545:
                            self.put_solid((x, y, z), "minecraft:chiseled_quartz_block")
                        else:
                            self.put_solid((x, y, z), "minecraft:stone_bricks")
                    elif y == 54:
                        # Sealed upper concrete roof cap
                        self.put_solid((x, y, z), "minecraft:stone_bricks")
                    else:
                        # Outer shell backing (X=-5297, Z=2536, Z=2546) -> solid stone_bricks
                        self.put_solid((x, y, z), "minecraft:stone_bricks")

        # 2. Inner architectural wall finishes (Y=49..52)
        pilaster_xs = {-5292, -5289}

        #    North chem-lab tiled wall (Z=2537, X=-5296..-5286)
        for x in range(-5296, -5285):
            self.put_solid((x, 49, 2537), "minecraft:magenta_wool")
            if x in pilaster_xs:
                for y in (50, 51, 52):
                    self.put_solid((x, y, 2537), "minecraft:gray_wool")
            else:
                self.put_solid((x, 50, 2537), "minecraft:dark_prismarine")
                if x == -5288:
                    # Soviet electrical breaker panel at the east end of the 8-block cable run
                    self.put_solid((x, 51, 2537), "minecraft:quartz_pillar", axis="z")
                else:
                    self.put_solid((x, 51, 2537), "minecraft:stone_bricks")
                self.put_solid((x, 52, 2537), "minecraft:chiseled_quartz_block")

        #    South concrete wall (Z=2545, X=-5296..-5286)
        for x in range(-5296, -5285):
            self.put_solid((x, 49, 2545), "minecraft:magenta_wool")
            if x in pilaster_xs:
                for y in (50, 51, 52):
                    self.put_solid((x, y, 2545), "minecraft:gray_wool")
            else:
                self.put_solid((x, 50, 2545), "minecraft:stone_bricks")
                self.put_solid((x, 51, 2545), "minecraft:stone_bricks")
                self.put_solid((x, 52, 2545), "minecraft:chiseled_quartz_block")

        #    West concrete wall behind main safe (X=-5296, Z=2538..2544)
        for z in range(2538, 2545):
            self.put_solid((-5296, 49, z), "minecraft:magenta_wool")
            if z in (2540, 2542):
                # Framing pilasters flanking the central gold safe axis Z=2541
                for y in (50, 51, 52):
                    self.put_solid((-5296, y, z), "minecraft:gray_wool")
            else:
                self.put_solid((-5296, 50, z), "minecraft:stone_bricks")
                self.put_solid((-5296, 51, z), "minecraft:stone_bricks")
                self.put_solid((-5296, 52, z), "minecraft:chiseled_quartz_block")

        #    East corridor wall (X=-5285, Z=2537..2546):
        #    Preserve corridor pilasters at Z=2538 & Z=2544 (supports corridor beam Z=2544!)
        #    and frame the sole 1x2 security vault door portal at Z=2540..2542!
        for z in range(2537, 2547):
            self.put_solid((-5285, 49, z), "minecraft:magenta_wool")
            if z in (2538, 2544):
                for y in (50, 51, 52):
                    self.put_solid((-5285, y, z), "minecraft:gray_wool")
            else:
                self.put_solid((-5285, 50, z), "minecraft:stone_bricks")
                self.put_solid((-5285, 51, z), "minecraft:stone_bricks")
                self.put_solid((-5285, 52, z), "minecraft:chiseled_quartz_block")

        # 3. Sole isolated 1x2 Security Vault Door Portal on corridor wall X=-5285, Z=2540..2542
        self.part = "A_vault_door_portal"
        #    Threshold & lintel: yellow-black industrial hazard metal (emerald_ore in STALKER_X256_PACK)
        self.put_solid((-5285, 48, 2541), "minecraft:emerald_ore")
        self.put_solid((-5285, 51, 2541), "minecraft:emerald_ore")
        self.put_solid((-5285, 52, 2541), "minecraft:black_concrete")
        #    Heavy riveted black steel side jambs & top lintel corners
        for z in (2540, 2542):
            self.put_solid((-5285, 48, z), "minecraft:black_concrete")
            for y in (49, 50, 51, 52):
                self.put_solid((-5285, y, z), "minecraft:black_concrete")
        #    Sealed security vault door (facing east into South Quarantine Corridor)
        self.put_solid(
            NEW_DOOR_LOWER,
            "raidpack:security_vault_door",
            facing="east",
            half="lower",
            lock="nii_lab",
            sealed="true",
        )
        self.put_solid(
            NEW_DOOR_UPPER,
            "raidpack:security_vault_door",
            facing="east",
            half="upper",
            lock="nii_lab",
            sealed="true",
        )

        # 4. Monolithic FramedBlocks transverse ceiling beams (Y=52, 0/16 steps, chiseled_quartz_block)
        self.part = "A_ceiling_beams_and_cables"
        for bx in sorted(pilaster_xs):
            for z in range(2538, 2545):
                if z == 2538:
                    depths = (8, 16, 16, 8)  # North wall haunch (NW=16, NE=16)
                elif z == 2544:
                    depths = (16, 8, 8, 16)  # South wall haunch (SW=16, SE=16)
                else:
                    depths = (8, 8, 8, 8)
                self.put_frame((bx, 52, z), "minecraft:chiseled_quartz_block", "down", depths)

        # 5. Two ceiling lamps (zcraft_decorations:deng_1) strictly under solid 16/16 ceiling (Y=53)
        self.place_decor("deng_1", (-5294, 52, 2541), "east")
        self.place_decor("deng_1", (-5287, 52, 2541), "east")

        # 6. Continuous 8-block industrial cable run along north wall (Y=51, X=-5295..-5288, Z=2538)
        #    Runs from west wall X=-5296 cleanly into the breaker panel at (-5288, 51, 2537)!
        for x in range(-5295, -5287):
            self.put_cable((x, 51, 2538), axis="x", mount="wall_north")

        # 7. Main Gold Safe at (-5295, 49, 2541), facing=east
        self.part = "A_interior_props"
        self.put_solid(NEW_SAFE_POS, "raidpack:granit_gold_safe", facing="east")

        # 8. North chem/bio equipment wall (Z=2538, facing=south)
        #    -5295: locked chemical safe-box
        self.place_decor("sfz_baoxianxiang", (-5295, 49, 2538), "south")
        #    -5294: solid metal lab bench block (iron_block) + medical case sfz_yiliaoxiangzi strictly on full block!
        self.put_solid((-5294, 49, 2538), "minecraft:iron_block")
        self.place_decor("sfz_yiliaoxiangzi", (-5294, 50, 2538), "south")
        #    -5293..-5291: diagnostic instrument rack yao_xiang_4 (3x2, anchor -5292)
        self.place_decor("yao_xiang_4", (-5292, 49, 2538), "south")
        #    -5290: chem analyzer rack yao_xiang_2 (1x2)
        self.place_decor("yao_xiang_2", (-5290, 49, 2538), "south")
        #    -5289..-5287: medical laboratory cabinet yi_liao_gui_1 (3x2, anchor -5288)
        self.place_decor("yi_liao_gui_1", (-5288, 49, 2538), "south")
        #    -5286: NE corner waste bag (clear of doorway axis Z=2541)
        self.place_decor("sfz_lajidai", (-5286, 49, 2538), "south")

        # 9. South accounting, pharmacy & biohazard wall (Z=2544, facing=north)
        #    -5295: filing cabinet sfz_wenjiangui (1x2)
        self.place_decor("sfz_wenjiangui", (-5295, 49, 2544), "north")
        #    -5294: instrument/tool case sfz_gongjuxiang (1x1)
        self.place_decor("sfz_gongjuxiang", (-5294, 49, 2544), "north")
        #    -5293: solid metal side stand (iron_block) + desk lamp sfz_taidengai strictly on full block!
        self.put_solid((-5293, 49, 2544), "minecraft:iron_block")
        self.place_decor("sfz_taidengai", (-5293, 50, 2544), "north")
        #    -5292..-5290: accounting desk sfz_zmzhuozi (3x1, anchor -5291) + laptop strictly on anchor cell + chair facing desk
        self.place_decor("sfz_zmzhuozi", (-5291, 49, 2544), "north")
        self.place_decor("bi_ji_ben", (-5291, 50, 2544), "north", allow_anchor_tabletop=True)
        self.place_decor("sfz_dengzi", (-5291, 49, 2543), "south")
        #    -5289..-5288: pharmacy cabinet sfz_yaojiazi (2x2, anchor -5289)
        self.place_decor("sfz_yaojiazi", (-5289, 49, 2544), "north")
        #    -5287: biohazard containment vessel sfz_ganranwuzhi (1x2)
        self.place_decor("sfz_ganranwuzhi", (-5287, 49, 2544), "north")
        #    -5286, Z=2543: bio-sample drum du_yao_tong_1 (0 clipping against east wall & neighbors)
        self.place_decor("du_yao_tong_1", (-5286, 49, 2543), "north")

        # 10. Moderate thematic floor clutter strictly along edges (central spine Z=2540..2542 100% clear!)
        self.place_decor("sfz_wenjian_33", (-5293, 49, 2539), "east")
        self.place_decor("sfz_sanluoyaopin", (-5289, 49, 2539), "south")
        self.place_decor("sfz_dakaideyiliaoxiang", (-5295, 49, 2543), "east")
        self.place_decor("sfz_laji_4", (-5293, 49, 2543), "north")
        self.place_decor("sfz_shuipinglaji", (-5288, 49, 2543), "west")

    # =========================================================================
    # PART B: Open & convert former upper `nii_lab` room in Part 1
    # =========================================================================
    def build_part_b_open_old_room(self) -> None:
        self.part = "B_open_old_nii_lab"

        # 1. Remove old locked security_vault_door & emergency portal framing; open clean 2x3 passage
        #    Passage: (-5171..-5170, 62..64, 2368) -> air, floor Y=61 -> smooth_stone
        #    Right jamb (-5169, 62..64, 2368): replace black_concrete with matching wall finishes
        for x in (-5171, -5170):
            self.put_solid((x, 61, 2368), "minecraft:smooth_stone")
            for y in (62, 63, 64):
                self.put_air((x, y, 2368))
        # Ensure lintel at Y=65 stays chiseled_quartz_block seamlessly
        self.put_solid((-5169, 62, 2368), "minecraft:magenta_wool")
        self.put_solid((-5169, 63, 2368), "minecraft:green_wool")
        self.put_solid((-5169, 64, 2368), "minecraft:white_concrete")

        # 2. Remove old raidpack:granit_gold_safe at (-5166, 62, 2376) and place sfz_wenjiangui[facing=north]
        self.put_air(OLD_SAFE_POS)
        self.put_air((OLD_SAFE_POS[0], OLD_SAFE_POS[1] + 1, OLD_SAFE_POS[2]))
        self.place_decor("sfz_wenjiangui", OLD_SAFE_POS, "north")

    def build(self) -> None:
        self.build_part_a_new_vault()
        self.build_part_b_open_old_room()


# =============================================================================
# VERIFICATION & ASSERTIONS (runs on BOTH PLAN and READ-BACK!)
# =============================================================================

def verify_state(source, geom: ZCraftGeometryDB, label: str = "PLAN") -> dict:
    is_plan = hasattr(source, "cur_name")
    get_blk = source.cur_block if is_plan else source.block
    get_name = source.cur_name if is_plan else (lambda p: get(source.block(p), "Name"))
    get_be = source.cur_be if is_plan else (lambda p: source.entities.get(p))

    # 1. Strictly untouched nii_archive & b12_storage doors + safes
    for pos, (exp_name, exp_props) in STRICTLY_UNTOUCHED.items():
        blk = get_blk(pos)
        act_name = get(blk, "Name")
        act_props = prop_dict(blk)
        if act_name != exp_name:
            raise AssertionError(f"[{label}] Protected block altered at {pos}: {act_name} != {exp_name}")
        for k, v in exp_props.items():
            if act_props.get(k) != v:
                raise AssertionError(f"[{label}] Protected prop altered at {pos} ({k}): {act_props.get(k)} != {v}")

    # 2. Old upper room (Part B) checks
    for x in (-5171, -5170):
        for y in (62, 63, 64):
            n = get_name((x, y, 2368))
            if n not in AIR:
                raise AssertionError(f"[{label}] Part B widened 2x3 doorway blocked at {(x, y, 2368)}: {n}")
        for z_adj in (2367, 2369):
            for y in (62, 63, 64):
                n = get_name((x, y, z_adj))
                if n not in AIR:
                    raise AssertionError(f"[{label}] Part B doorway approach blocked at {(x, y, z_adj)}: {n}")
    for old_door in (OLD_DOOR_LOWER, OLD_DOOR_UPPER):
        if get_name(old_door) == "raidpack:security_vault_door":
            raise AssertionError(f"[{label}] Old security_vault_door still present at {old_door}!")
    old_safe_blk = get_blk(OLD_SAFE_POS)
    if get(old_safe_blk, "Name") != "zcraft_decorations:sfz_wenjiangui":
        raise AssertionError(f"[{label}] Old safe cell {OLD_SAFE_POS} not replaced with sfz_wenjiangui: {old_safe_blk}")
    if get_name((OLD_SAFE_POS[0], OLD_SAFE_POS[1] + 1, OLD_SAFE_POS[2])) != "zcraft_decorations:collision_proxy":
        raise AssertionError(f"[{label}] Missing collision_proxy above sfz_wenjiangui at {OLD_SAFE_POS}")

    # 3. New vault door & gold safe checks (Part A)
    for pos, half in ((NEW_DOOR_LOWER, "lower"), (NEW_DOOR_UPPER, "upper")):
        blk = get_blk(pos)
        p = prop_dict(blk)
        if (
            get(blk, "Name") != "raidpack:security_vault_door"
            or p.get("facing") != "east"
            or p.get("half") != half
            or p.get("lock") != "nii_lab"
            or p.get("sealed") != "true"
        ):
            raise AssertionError(f"[{label}] Invalid new vault door at {pos}: {blk}")

    safe_blk = get_blk(NEW_SAFE_POS)
    if get(safe_blk, "Name") != "raidpack:granit_gold_safe" or prop_dict(safe_blk).get("facing") != "east":
        raise AssertionError(f"[{label}] Invalid new gold safe at {NEW_SAFE_POS}: {safe_blk}")

    # Corridor approach clear (X=-5284..-5282, Z=2539..2543, Y=49..51)
    for x in range(-5284, -5281):
        for z in range(2539, 2544):
            for y in (49, 50, 51):
                n = get_name((x, y, z))
                if y in (49, 50) and n not in AIR:
                    raise AssertionError(f"[{label}] Corridor approach blocked at {(x, y, z)}: {n}")
                if y == 51 and n not in AIR and n != "raidpack:bunker_cable":
                    raise AssertionError(f"[{label}] Corridor headroom blocked at {(x, y, z)}: {n}")

    # Central interior aisle clear (X=-5294..-5286, Z=2541, Y=49..51)
    for x in range(-5294, -5285):
        for y in (49, 50, 51):
            n = get_name((x, y, 2541))
            if n not in AIR:
                raise AssertionError(f"[{label}] New vault central aisle blocked at {(x, y, 2541)}: {n}")

    # 4. Mandatory 3D flood-fill hermeticity check with door closed!
    #    Treat security_vault_door & solid full walls as sealed; anything else is passable.
    def is_sealed_barrier(pos: tuple[int, int, int]) -> bool:
        n = get_name(pos)
        if n == "raidpack:security_vault_door":
            return True
        if is_solid_full_wall(n):
            return True
        return False

    start = (-5286, 49, 2541)
    if is_sealed_barrier(start):
        raise AssertionError(f"[{label}] Flood-fill start {start} is blocked!")
    visited = {start}
    q = deque([start])
    escaped = None
    while q:
        cx, cy, cz = q.popleft()
        if not (-5295 <= cx <= -5286 and 2538 <= cz <= 2544 and 49 <= cy <= 52):
            escaped = (cx, cy, cz)
            break
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (cx + dx, cy + dy, cz + dz)
            if nb in visited:
                continue
            if not is_sealed_barrier(nb):
                visited.add(nb)
                q.append(nb)
    if escaped is not None:
        raise AssertionError(f"[{label}] HERMETICITY BREACH! 3D flood-fill escaped interior to {escaped}")
    if (-5294, 49, 2541) not in visited:
        raise AssertionError(f"[{label}] Safe approach (-5294, 49, 2541) unreachable from doorway inside vault!")

    # 5. Material, glow, sign, cable-length, tabletop-proxy & 3D prop collision audit in both zones
    boxes_to_scan = [
        ("PartA", -5297, -5284, 46, 54, 2536, 2546),
        ("PartB", -5176, -5163, 61, 66, 2366, 2378),
    ]
    bad_lowres = []
    bad_glow = []
    bad_signs = []
    tabletop_on_proxy = []
    cables: set[tuple[int, int, int]] = set()
    zcraft_anchors: list[tuple[tuple[int, int, int], str, str]] = []

    for zname, x0, x1, y0, y1, z0, z1 in boxes_to_scan:
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    pos = (x, y, z)
                    blk = get_blk(pos)
                    n = get(blk, "Name")
                    if n in BANNED_LOWRES or n in BANNED_MATERIALS:
                        bad_lowres.append((pos, n))
                    if n in BANNED_GLOW:
                        bad_glow.append((pos, n))
                    if n.endswith("_sign") or "hanging_sign" in n:
                        bad_signs.append((pos, n))
                    if n == "framedblocks:framed_collapsible_block":
                        be = get_be(pos)
                        if be:
                            cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                            if cn in BANNED_LOWRES or cn in BANNED_GLOW or cn in BANNED_MATERIALS:
                                bad_lowres.append((pos, f"framed_camo:{cn}"))
                    if n == "raidpack:bunker_cable":
                        cables.add(pos)
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        pid = n.split(":", 1)[1]
                        fac = prop_dict(blk).get("facing", "north")
                        zcraft_anchors.append((pos, pid, fac))
                        if zname == "PartA" and pid != "deng_1":
                            below_n = get_name((x, y - 1, z))
                            if below_n == "zcraft_decorations:collision_proxy":
                                tabletop_on_proxy.append((pos, pid))

    if bad_lowres:
        raise AssertionError(f"[{label}] Low-res/banned blocks found ({len(bad_lowres)}): {bad_lowres[:6]}")
    if bad_glow:
        raise AssertionError(f"[{label}] Vanilla glow/lantern blocks found ({len(bad_glow)}): {bad_glow[:6]}")
    if bad_signs:
        raise AssertionError(f"[{label}] Signs found ({len(bad_signs)}): {bad_signs[:6]}")
    if tabletop_on_proxy:
        raise AssertionError(f"[{label}] Tabletops placed on collision_proxy: {tabletop_on_proxy}")

    # Short cable stub check (<5 blocks) in Part A (interior + adjacent corridor wall X=-5284)
    part_a_cables = {p for p in cables if -5297 <= p[0] <= -5284 and 2537 <= p[2] <= 2546}
    seen_c: set[tuple[int, int, int]] = set()
    short_cables = []
    for p in sorted(part_a_cables):
        if p in seen_c:
            continue
        comp = []
        dq = deque([p])
        seen_c.add(p)
        while dq:
            u = dq.popleft()
            comp.append(u)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                v = (u[0] + dx, u[1] + dy, u[2] + dz)
                if v in part_a_cables and v not in seen_c:
                    seen_c.add(v)
                    dq.append(v)
        if len(comp) < 5:
            short_cables.append((len(comp), comp))
    if short_cables:
        raise AssertionError(f"[{label}] Short bunker_cable runs (<5) in Part A: {short_cables}")

    # 3D visual-model collision audit for all Part A props + newly placed Part B cabinet
    audit_props = [
        (pos, pid, fac)
        for pos, pid, fac in zcraft_anchors
        if (-5297 <= pos[0] <= -5285 and 2536 <= pos[2] <= 2546) or pos == OLD_SAFE_POS
    ]
    wall_overlaps = []
    prop_overlaps = []
    world_vboxes: list[tuple[tuple[int, int, int], str, list[tuple[float, float, float, float, float, float]]]] = []
    for pos, pid, fac in audit_props:
        vboxes = geom.visual_boxes(pid, fac)
        if not vboxes:
            continue
        wboxes = [
            (pos[0] + b[0], pos[1] + b[1], pos[2] + b[2], pos[0] + b[3], pos[1] + b[4], pos[2] + b[5])
            for b in vboxes
        ]
        world_vboxes.append((pos, pid, wboxes))
        for x0, y0, z0, x1, y1, z1 in wboxes:
            for bx in range(int(x0 // 1), int((x1 - 1e-4) // 1) + 1):
                for by in range(int(y0 // 1), int((y1 - 1e-4) // 1) + 1):
                    for bz in range(int(z0 // 1), int((z1 - 1e-4) // 1) + 1):
                        if (bx, by, bz) == pos:
                            continue
                        n = get_name((bx, by, bz))
                        if not is_solid_arch_for_overlap(n):
                            continue
                        ox = min(x1, bx + 1.0) - max(x0, float(bx))
                        oy = min(y1, by + 1.0) - max(y0, float(by))
                        oz = min(z1, bz + 1.0) - max(z0, float(bz))
                        if ox > 0.08 and oy > 0.08 and oz > 0.08:
                            wall_overlaps.append((pos, pid, (bx, by, bz), n, round(min(ox, oy, oz), 3)))

    for i in range(len(world_vboxes)):
        p1, id1, wb1 = world_vboxes[i]
        for j in range(i + 1, len(world_vboxes)):
            p2, id2, wb2 = world_vboxes[j]
            if abs(p1[0] - p2[0]) > 4 or abs(p1[1] - p2[1]) > 3 or abs(p1[2] - p2[2]) > 4:
                continue
            hit = False
            for a in wb1:
                for b in wb2:
                    ox = min(a[3], b[3]) - max(a[0], b[0])
                    oy = min(a[4], b[4]) - max(a[1], b[1])
                    oz = min(a[5], b[5]) - max(a[2], b[2])
                    if ox > 0.08 and oy > 0.08 and oz > 0.08:
                        prop_overlaps.append((p1, id1, p2, id2, round(min(ox, oy, oz), 3)))
                        hit = True
                        break
                if hit:
                    break

    if wall_overlaps:
        raise AssertionError(f"[{label}] ZCraft wall 3D overlaps ({len(wall_overlaps)}): {wall_overlaps[:6]}")
    if prop_overlaps:
        raise AssertionError(f"[{label}] ZCraft prop-prop 3D overlaps ({len(prop_overlaps)}): {prop_overlaps[:6]}")

    return {
        "nii_archive_intact": "3/3",
        "b12_storage_intact": "3/3",
        "flood_fill_sealed_cells": len(visited),
        "part_a_props_audited": len(audit_props),
        "wall_overlaps": 0,
        "prop_overlaps": 0,
        "lowres": 0,
        "glow": 0,
        "signs": 0,
        "short_cables": 0,
    }


def backup_regions(world: Path, regions: set[tuple[int, int]], plan: RelocateNiiLabPlan) -> tuple[Path, dict[str, str]]:
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    bdir = BACKUPS_DIR / f"relocate-nii-lab-vault-{stamp}"
    (bdir / "region").mkdir(parents=True, exist_ok=True)
    before_hashes = {}
    for rx, rz in sorted(regions):
        rname = f"r.{rx}.{rz}.mca"
        src = world / "region" / rname
        dst = bdir / "region" / rname
        shutil.copy2(src, dst)
        before_hashes[rname] = digest(dst)
    journal = [
        {"pos": list(p), "old": get(plan.view.block(p), "Name"), "new": get(st, "Name")}
        for p, st in sorted(plan.edits.items())
    ]
    with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as fh:
        json.dump(journal, fh, ensure_ascii=False)
    (bdir / "manifest.json").write_text(
        json.dumps({"created_utc": stamp, "world": str(world), "before_hashes": before_hashes}, indent=2),
        encoding="utf-8",
    )
    return bdir, before_hashes


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true", help="Write changes atomically to saves/projecty-world")
    args = ap.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = RelocateNiiLabPlan(view, geom)
    plan.build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"Relocate `nii_lab` Vault ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    for k, v in sorted(plan.parts.items()):
        print(f"    {k}: {v} cells")
    print(f"  ZCraft props placed: {plan.stats['props_placed']}")

    rep = verify_state(plan, geom, label="PLAN")
    print("  PLAN VERIFY: PASS", json.dumps(rep, ensure_ascii=False))

    if not args.apply:
        print("DRY-RUN complete. Pass --apply (with Minecraft closed) to apply.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        bdir, before_hashes = backup_regions(WORLD, regions, plan)
        with tempfile.TemporaryDirectory(prefix="relocate-nii-lab-") as tmp:
            stage_dir = Path(tmp)
            paths, _changed = stage_plan(plan, stage_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = stage_dir / rname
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
            except BaseException:
                for rname in replaced:
                    shutil.copy2(bdir / "region" / rname, WORLD / "region" / rname)
                raise
    finally:
        release_session_lock(lock_fd)

    # Full read-back verification from disk
    rb_view = WorldView(WORLD)
    mismatches = 0
    for pos, expected in plan.edits.items():
        if rb_view.block(pos) != expected:
            mismatches += 1
    if mismatches:
        raise AssertionError(f"Read-back block mismatches: {mismatches}")
    for pos, expected_be in plan.bes.items():
        actual_be = rb_view.entities.get(pos)
        if actual_be is None or get(actual_be, "id", "") != get(expected_be, "id", ""):
            raise AssertionError(f"Read-back BlockEntity mismatch at {pos}: {actual_be} != {expected_be}")

    rb_rep = verify_state(rb_view, geom, label="READ-BACK")
    print("APPLIED & READ-BACK VERIFIED!")
    print(f"  Backup: {bdir}")
    print("  READ-BACK VERIFY: PASS", json.dumps(rb_rep, ensure_ascii=False))


if __name__ == "__main__":
    main()
