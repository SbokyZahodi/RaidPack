"""Architectural & interior enrichment for NII Agroprom Underground Laboratory:
South Supply Warehouse 4C, South Quarantine Corridor & Decontamination Airlock,
and South Quarantine Medbay 6A in saves/projecty-world.

STRICT 3D WORKING ZONE (never writes a single block outside):
  - Subzone B1 (Warehouse 4C + E/S link): X = -5315..-5266, Z = 2463..2494, Y = 46..54
  - Subzone B2 (South Corridor + Airlock + Medbay 6A): X = -5315..-5244, Z = 2495..2546, Y = 46..54

Environmental storytelling WITHOUT any signs or text:
  1. Warehouse 4C (X=-5315..-5266, Z=2463..2494):
     - Multi-aisle paired warehouse racking (rows A, B, C, D) integrating the two structural columns
       (-5306, 2473) and (-5299, 2474) with wide >=3-4 block tactical aisles & ceiling cable tray.
     - Wire-mesh (iron_bars) Special Storage Cage / Quartermaster Booth (X=-5289..-5279, Z=2467..2475)
       with concrete parapet, glazed issue window, accounting desk + radio + ledger + chair, safe,
       filing cabinets, high-value cases, and a breached 2-block entry section on the north face.
     - Industrial Loading Ramp (X=-5309..-5286, Z=2480..2487) framed with yellow-dark curb markings,
       pallet jack (di_niu_1), stacked pallets, tarped cargo (sfz_csfanbuxiang, yun_shu), and an
       overhead steel monorail I-beam (Y=53) with hoist carriage & load chain (Y=52..51, NOT wiring!).
     - Bunded Fuel/Oil Drum Containment Bay in the south alcove (Z=2489..2494) with a low 5/16
       FramedBlocks concrete containment curb, grated floor drain (iron_trapdoor over recessed sump),
       oil drums, fuel canisters, battery, and floor seepage.
  2. South Corridor & Quarantine Airlock (Z=2495..2535):
     - Semi-enclosed Locker / Changing Alcove on the east side (Z=2503..2510) with metal lockers
       (tie_gui_1/2, sfz_lansedeguizi), wooden bench (mu_deng_zi), discarded clothes, backpack & case.
     - Two-part Dosimetry & Decontamination Airlock (Z=2516..2524):
       * West lane: stepped concrete decontamination arch portals (3x3 clear opening) with recessed
         water sump (Y=47 sealed concrete basin + water) under level floor drain grates (Y=48
         iron_trapdoor half=top) and overhead spray nozzles/piping (Y=52 hopper + end_rod + iron_bars).
       * East lane: glazed Dosimetry Control Booth overlooking the shower chamber through glass,
         with operator desk, laptop, logbooks, chair, analyzer rack, and power cabinet.
     - Continuous raidpack:bunker_cable routing (all <5-block stubs eliminated).
  3. South Quarantine Medbay 6A (X=-5270..-5251, Z=2533..2545):
     - Three North Procedure Boxes separated by a glazed medical partition and a movable medical
       screen (ping_zhang_1), housing yi_liao_chuang & yi_hu_chuang_1 beds, IV drips (sfz_diaozhen_1),
       washbasin, and diagnostic racks (yao_xiang_2, yao_xiang_4), while preserving a 3-block-wide
       central spine (Z=2538..2540) linking west and east doorways.
     - Glazed Duty Doctor Post in the SW corner (X=-5270..-5264, Z=2541..2545) with 2-block entrance,
       exam desk + medical charts + medcase + lamp, slightly shifted chair, pharmacy rack, safe, and
       wall-mounted first-aid cabinet (sfz_qiangshangyiliaoxiang).
     - Evacuation Traces along the south prep stations (yi_liao_gui_1/2): open first-aid kit
       (sfz_dakaideyiliaoxiang), dropped medical bag (sfz_dishangyiliaobao), scattered medicines,
       and an abandoned medical stool in Box 2.
     - SE Biohazard Waste Alcove (X=-5255..-5251, Z=2543..2545) bounded by yellow-dark industrial
       floor striping and low iron-bar bumper rail, with biohazard drums (du_yao_tong_1/2, sfz_ganranwuzhi).

Dry-run by default; pass --apply (only when Minecraft is closed) for atomic write with session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamps + halo, and full read-back verification.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict, deque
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


def in_strict_zone(x: int, y: int, z: int) -> bool:
    if not (46 <= y <= 54):
        return False
    if 2463 <= z <= 2494:
        return -5315 <= x <= -5266
    if 2495 <= z <= 2546:
        return -5315 <= x <= -5244
    return False


def is_solid_arch_strict(name: str) -> bool:
    """Blocks that count as solid architecture/partitions for 3D visual prop overlap checking."""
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


def is_floor_walkable(name: str, props: dict) -> bool:
    if is_solid_full_wall(name):
        return True
    if name == "minecraft:iron_trapdoor" and get(props, "half", "") == "top" and get(props, "open", "") == "false":
        return True
    return False


def is_headroom_passable(name: str, y: int) -> bool:
    if name in AIR:
        return True
    if name == "raidpack:bunker_cable" and y >= 51:
        return True
    return False


class StorageMedPlan:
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
        if not in_strict_zone(x, y, z):
            raise ValueError(f"STRICT ZONE VIOLATION: attempted edit at {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS or full.endswith("_sign") or "hanging_sign" in full:
            raise ValueError(f"Banned block: {full}")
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
                    if not in_strict_zone(*q):
                        continue
                    if self.cur_name(q) == "zcraft_decorations:collision_proxy":
                        be = self.cur_be(q)
                        if be and get(be, "Origin", None) == origin_packed:
                            to_clear.add(q)
        for q in to_clear:
            self.put_air(q)
        self.stats["old_props_removed"] += 1
        return True

    def clear_decor_box(self, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, keep_lamps: bool = True):
        # First pass: remove anchors (top-down so tabletops go before desks)
        for y in range(y1, y0 - 1, -1):
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    n = self.cur_name((x, y, z))
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy":
                        if keep_lamps and n == "zcraft_decorations:deng_1":
                            continue
                        self.remove_decor((x, y, z))
        # Second pass: clean any lingering orphan collision_proxy inside box
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    if self.cur_name((x, y, z)) == "zcraft_decorations:collision_proxy":
                        self.put_air((x, y, z))

    def place_decor(
        self,
        name: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        allow_tabletop: bool = False,
        wall_mounted: bool = False,
    ):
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
                raise ValueError(f"No solid ceiling above deng_1 at {pos}: {above}")
        elif wall_mounted:
            bvec = {"north": (0, 1), "south": (0, -1), "west": (1, 0), "east": (-1, 0)}[facing]
            behind = self.cur_name((pos[0] + bvec[0], pos[1], pos[2] + bvec[1]))
            if not is_solid_full_wall(behind):
                raise ValueError(f"No solid wall behind wall-mounted {name}({facing}) at {pos}: {behind}")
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

    def _put_iron_bars_wall(self, coords: list[tuple[int, int, int]]):
        """Place iron_bars with proper connected cardinal properties."""
        cset = set(coords)
        for x, y, z in coords:
            props = {"waterlogged": "false"}
            for dname, (dx, dz) in (("north", (0, -1)), ("south", (0, 1)), ("west", (-1, 0)), ("east", (1, 0))):
                nb_pos = (x + dx, y, z + dz)
                nb = self.cur_name(nb_pos)
                connected = (
                    nb_pos in cset
                    or nb == "minecraft:iron_bars"
                    or "glass_pane" in nb
                    or is_solid_full_wall(nb)
                )
                props[dname] = "true" if connected else "false"
            self.put_solid((x, y, z), "minecraft:iron_bars", **props)

    def _put_glass_panes(self, coords: list[tuple[int, int, int]], block_id: str = "minecraft:light_gray_stained_glass_pane"):
        cset = set(coords)
        for x, y, z in coords:
            props = {"waterlogged": "false"}
            for dname, (dx, dz) in (("north", (0, -1)), ("south", (0, 1)), ("west", (-1, 0)), ("east", (1, 0))):
                nb_pos = (x + dx, y, z + dz)
                nb = self.cur_name(nb_pos)
                connected = (
                    nb_pos in cset
                    or "glass_pane" in nb
                    or nb == "minecraft:iron_bars"
                    or is_solid_full_wall(nb)
                )
                props[dname] = "true" if connected else "false"
            self.put_solid((x, y, z), block_id, **props)

    # =========================================================================
    # 1. WAREHOUSE 4C (X=-5315..-5266, Z=2463..2494)
    # =========================================================================
    def build_warehouse_4c(self):
        self.part = "1_warehouse_4c"

        # 1A. Clear ALL old scattered floor props in Warehouse 4C main hall (keep Y=53 ceiling lamps!)
        #     Carefully exclude the East-South corridor (X >= -5275 for Z >= 2475, handled separately below).
        for z in range(2463, 2495):
            if z <= 2469:
                x_hi = -5271
            elif z <= 2477:
                x_hi = -5278
            else:
                x_hi = -5282
            self.clear_decor_box(-5314, x_hi, 49, 50, z, z, keep_lamps=True)

        # Clean stray clay floor stains in Warehouse 4C main hall -> smooth_stone
        for z in range(2463, 2495):
            for x in range(-5314, -5272):
                if self.cur_name((x, 48, z)) == "minecraft:clay":
                    self.put_solid((x, 48, z), "minecraft:smooth_stone")

        # 1B. Floor zoning in Warehouse 4C (level Y=48, zero tripping curbs in aisles!)
        #     Dark structural rack-bay strips under paired rows B, C, D
        for x in (-5307, -5306, -5300, -5299, -5294, -5293):
            for z in range(2467, 2476):
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:polished_deepslate")

        #     Special Storage Cage floor (X=-5289..-5279, Z=2467..2475) -> polished_andesite
        for x in range(-5289, -5278):
            for z in range(2467, 2476):
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")

        #     Loading Ramp floor (X=-5309..-5286, Z=2480..2487)
        for z in range(2480, 2488):
            for x in range(-5310, -5284):
                if self.cur_name((x, 48, z)) != "minecraft:smooth_stone":
                    continue
                if z == 2480 and -5308 <= x <= -5286:
                    # Industrial yellow-dark hazard edge marking (no text!)
                    mat = "minecraft:yellow_terracotta" if (x % 2 == 0) else "minecraft:polished_deepslate"
                    self.put_solid((x, 48, z), mat)
                elif 2481 <= z <= 2487:
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")

        # 1C. MULTI-AISLE PAIRED RACKING (Rows A, B, C, D) — wide 3-5 block aisles, integrating both columns!
        #     Row A (West wall-backed racks, facing east into Aisle 1 X=-5311..-5308)
        row_a = [
            ("sfz_huojiaman", (-5311, 49, 2467), "east"),
            ("sfz_tiejiazi", (-5311, 49, 2468), "east"),
            ("sfz_huo_jia_man_2", (-5311, 49, 2469), "east"),
            ("sfz_tiejiazi", (-5312, 49, 2470), "east"),
            ("sfz_huojiaman", (-5312, 49, 2471), "east"),
            ("sfz_tiejiazi", (-5312, 49, 2472), "east"),
            ("huo_jia_3", (-5313, 49, 2474), "east"),  # Z=2473..2475 against west wall X=-5314
            ("sfz_mutouxiangzi", (-5313, 49, 2476), "east"),
            ("sfz_gongjuxiang", (-5313, 49, 2477), "east"),
            ("sfz_lajidai", (-5312, 49, 2477), "east"),
        ]
        #     Row B (Paired island row X=-5307..-5306, integrates structural pillar (-5306, 2473))
        row_b = [
            ("huo_jia_3", (-5307, 49, 2468), "west"),
            ("huo_jia_4", (-5306, 49, 2468), "east"),
            ("sfz_huojiaman", (-5307, 49, 2470), "west"),
            ("sfz_tiejiazi", (-5306, 49, 2470), "east"),
            ("sfz_tiejiazi", (-5307, 49, 2471), "west"),
            ("sfz_huo_jia_man_2", (-5306, 49, 2471), "east"),
            ("sfz_tiejiazi", (-5307, 49, 2473), "west"),
            ("sfz_huojiaman", (-5307, 49, 2474), "west"),
            ("sfz_tiejiazi", (-5306, 49, 2474), "east"),
            ("sfz_tiejiazi_1", (-5307, 49, 2475), "west"),
            ("sfz_huojiaman", (-5306, 49, 2475), "east"),
            ("zhi_xiang_1", (-5307, 49, 2476), "south"),
            ("sfz_laji_4", (-5306, 49, 2476), "south"),
        ]
        #     Row C (Paired island row X=-5300..-5299, integrates structural pillar (-5299, 2474))
        row_c = [
            ("huo_jia_5", (-5300, 49, 2468), "west"),
            ("huo_jia_3", (-5299, 49, 2468), "east"),
            ("huojia_2", (-5300, 49, 2471), "west"),
            ("huo_jia_4", (-5299, 49, 2471), "east"),
            ("sfz_tiejiazi", (-5300, 49, 2474), "west"),
            ("sfz_huojiaman", (-5300, 49, 2475), "west"),
            ("sfz_huo_jia_man_2", (-5299, 49, 2475), "east"),
            ("sfz_peijianxiang", (-5300, 49, 2476), "south"),
            ("sfz_shuipinglaji", (-5299, 49, 2476), "south"),
        ]
        #     Row D (Paired island row X=-5294..-5293, facing Aisle 3 and Cage issue window Aisle 4)
        row_d = [
            ("huo_jia_4", (-5294, 49, 2468), "west"),
            ("huo_jia_3", (-5293, 49, 2468), "east"),
            ("sfz_huojiaman", (-5294, 49, 2470), "west"),
            ("sfz_tiejiazi", (-5293, 49, 2470), "east"),
            ("sfz_tiejiazi", (-5294, 49, 2471), "west"),
            ("sfz_huo_jia_man_2", (-5293, 49, 2471), "east"),
            ("huo_jia_3", (-5294, 49, 2474), "west"),
            ("huojia_2", (-5293, 49, 2474), "east"),
            ("sfz_laji_3", (-5294, 49, 2476), "south"),
        ]
        for pid, pos, fac in row_a + row_b + row_c + row_d:
            self.place_decor(pid, pos, fac)

        #     Overhead continuous ceiling cable tray along central Aisle 2 (X=-5303, Z=2465..2479, 15 blocks!)
        #     Remove any conflicting lamp on that line first (none exist at X=-5303), ensure solid ceiling above.
        for z in range(2465, 2480):
            if z == 2472:
                # Passes through transverse beam Z=2472? Skip splitting — stop at 2471 (7 blocks) & resume 2473..2479 (7 blocks)
                continue
            if self.cur_name((-5303, 53, z)) in AIR and is_solid_full_wall(self.cur_name((-5303, 54, z))):
                self.put_cable((-5303, 53, z), axis="z", mount="ceiling")

        # 1D. SPECIAL STORAGE CAGE / QUARTERMASTER BOOTH (X=-5289..-5279, Z=2467..2475)
        #     Corner posts (full height Y=49..52)
        for cx, cz in [(-5289, 2467), (-5289, 2475), (-5278, 2467), (-5280, 2475)]:
            for y in range(49, 53):
                if self.cur_name((cx, y, cz)) in AIR:
                    self.put_solid((cx, y, cz), "minecraft:polished_deepslate")

        #     West wall X=-5289 (Z=2468..2474): concrete parapet Y=49, glazed issue window Z=2470..2472, mesh Z=2468..2469 & 2473..2474
        for z in range(2468, 2475):
            self.put_solid((-5289, 49, z), "minecraft:polished_andesite")
            self.put_solid((-5289, 52, z), "minecraft:polished_deepslate")
        cage_bars: list[tuple[int, int, int]] = []
        cage_panes: list[tuple[int, int, int]] = []
        for z in (2468, 2469, 2473, 2474):
            cage_bars.append((-5289, 50, z))
            cage_bars.append((-5289, 51, z))
        #     Glazed issue window: open pass-through slot at (-5289, 50, 2471), glass panes flanking & above
        cage_panes.extend([(-5289, 50, 2470), (-5289, 50, 2472), (-5289, 51, 2470), (-5289, 51, 2471), (-5289, 51, 2472)])

        #     North wall Z=2467 (X=-5288..-5279): breached 2-block entry at X=-5287..-5286 (Y=49..51 AIR!), mesh X=-5285..-5279
        for x in range(-5288, -5278):
            self.put_solid((x, 52, 2467), "minecraft:polished_deepslate")
        #     Short anchor jamb at X=-5288 (Y=49 parapet, Y=50..51 iron_bars)
        self.put_solid((-5288, 49, 2467), "minecraft:polished_andesite")
        cage_bars.extend([(-5288, 50, 2467), (-5288, 51, 2467)])
        for x in range(-5285, -5278):
            self.put_solid((x, 49, 2467), "minecraft:polished_andesite")
            cage_bars.extend([(x, 50, 2467), (x, 51, 2467)])
        #     Close east wall of cage cleanly at X=-5278 (Z=2468..2469, meeting east diagonal wall at Z=2470)
        for z in (2468, 2469):
            if self.cur_name((-5278, 49, z)) in AIR:
                self.put_solid((-5278, 49, z), "minecraft:polished_andesite")
                self.put_solid((-5278, 52, z), "minecraft:polished_deepslate")
                cage_bars.extend([(-5278, 50, z), (-5278, 51, z)])

        #     South wall Z=2475 (X=-5288..-5281, meets east diagonal wall at X=-5280)
        for x in range(-5288, -5280):
            self.put_solid((x, 49, 2475), "minecraft:polished_andesite")
            self.put_solid((x, 52, 2475), "minecraft:polished_deepslate")
            cage_bars.extend([(x, 50, 2475), (x, 51, 2475)])

        self._put_iron_bars_wall(cage_bars)
        self._put_glass_panes(cage_panes)

        #     Breach storytelling outside north opening (toolcase + broken rubble beside open mesh)
        self.place_decor("sfz_gongjuxiang", (-5288, 49, 2466), "north")
        self.place_decor("sfz_dishangsanluodezhuantou", (-5285, 49, 2466), "north")

        #     Interior of Quartermaster Booth / Special Storage Cage (X=-5288..-5280, Z=2468..2474)
        #     Accounting desk facing the glazed issue window (east-facing desk at X=-5288, chair facing west!)
        self.place_decor("sfz_zmzhuozi", (-5288, 49, 2471), "east")
        self.place_decor("sfz_taidengai", (-5288, 50, 2470), "east", allow_tabletop=True)
        self.place_decor("sfz_wenjian_34", (-5288, 50, 2471), "east", allow_tabletop=True)
        self.place_decor("sfz_laoshishouyinji", (-5288, 50, 2472), "east", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5287, 49, 2471), "west")

        #     East wall of cage: safe, filing cabinets & high-value locked cases (facing west into booth)
        self.place_decor("sfz_wenjiangui", (-5280, 49, 2470), "west")
        self.place_decor("sfz_baoxiangui", (-5280, 49, 2471), "west")
        self.place_decor("sfz_wenjiangui", (-5280, 49, 2472), "west")
        self.place_decor("sfz_caidanxiang", (-5280, 49, 2469), "west")
        self.place_decor("wu_zi_xiang_5", (-5281, 49, 2468), "south")
        self.place_decor("sfz_cangkuxiangzi", (-5283, 49, 2474), "north")
        self.place_decor("sfz_wenjian_33", (-5285, 49, 2473), "east")
        self.place_decor("sfz_lajidai", (-5288, 49, 2474), "east")

        # 1E. LOADING RAMP ZONE (X=-5309..-5286, Z=2480..2487) + OVERHEAD MONORAIL HOIST (Y=53..51)
        #     West edge pallets
        self.place_decor("sfz_diancangbanli", (-5309, 49, 2481), "east")
        self.place_decor("sfz_diancangbandui", (-5307, 49, 2482), "east")  # occupies Z=2482..2483
        #     Hydraulic pallet jack (di_niu_1) positioned on the loading deck moving toward the tarped pallet!
        self.place_decor("di_niu_1", (-5303, 49, 2483), "east")  # occupies X=-5304..-5302, Z=2483
        #     Heavy tarped cargo stacks (sfz_csfanbuxiang 2x2x2 + yun_shu 2x2x2) with >=2-3 block wraparound aisles
        self.place_decor("sfz_csfanbuxiang", (-5298, 49, 2483), "south")  # occupies X=-5298..-5297, Z=2482..2483
        self.place_decor("yun_shu", (-5292, 49, 2482), "north")  # occupies X=-5293..-5292, Z=2481..2482 -> verify!
        #     Unpacking cardboard & pallets along south-west edge of ramp
        self.place_decor("sfz_diancangbandui", (-5304, 49, 2486), "north")  # occupies X=-5304..-5303, Z=2486
        self.place_decor("zhi_xiang_2", (-5295, 49, 2486), "north")
        self.place_decor("sfz_zhixiang", (-5291, 49, 2486), "north")
        self.place_decor("sfz_laji_5", (-5301, 49, 2486), "south")
        self.place_decor("sfz_laji_4", (-5294, 49, 2485), "north")
        self.place_decor("sfz_dishangsanluodezhuantou", (-5305, 49, 2485), "east")

        #     OVERHEAD STEEL MONORAIL I-BEAM & HOIST over Loading Ramp (Z=2483, X=-5309..-5286, Y=53)
        #     Spans cleanly from west wall X=-5310 to east wall X=-5285 with wall-anchored end haunches!
        for x in range(-5309, -5285):
            if self.cur_name((x, 53, 2483)) == "zcraft_decorations:deng_1":
                self.remove_decor((x, 53, 2483))
            if self.cur_name((x, 53, 2483)) in AIR:
                if x == -5309:
                    ds = (16, 16, 10, 10)  # west wall haunch
                elif x == -5286:
                    ds = (10, 10, 16, 16)  # east wall haunch
                else:
                    ds = (10, 10, 10, 10)
                self.put_frame((x, 53, 2483), "minecraft:polished_deepslate", "down", ds)
        #     Hoist carriage & load chain directly above tarped cargo sfz_csfanbuxiang (-5298, 49..50, 2483)
        #     (chain is explicitly for mechanical hoist/hook, NOT electrical wiring!)
        self.put_solid((-5298, 52, 2483), "minecraft:hopper", facing="down", enabled="true")
        self.put_solid((-5298, 51, 2483), "minecraft:chain", axis="y", waterlogged="false")

        # 1F. BUNDED FUEL/OIL DRUM CONTAINMENT BAY (South alcove X=-5303..-5291, Z=2488..2494)
        #     Low concrete containment curb (5/16 high) along Z=2489 with a 4-block center entry (-5299..-5296)
        for x in (-5302, -5301, -5300, -5295, -5294, -5293, -5292):
            if self.cur_name((x, 49, 2489)) in AIR:
                self.put_frame((x, 49, 2489), "minecraft:polished_andesite", "up", (5, 5, 5, 5))
        #     Recessed grated emergency drain sump in floor (X=-5298..-5296, Z=2490)
        for x in range(-5299, -5295):
            for z in range(2489, 2492):
                self.put_solid((x, 46, z), "minecraft:stone_bricks")
                self.put_solid((x, 47, z), "minecraft:polished_deepslate")
        for x in (-5298, -5297, -5296):
            self.put_solid(
                (x, 48, 2490),
                "minecraft:iron_trapdoor",
                facing="north",
                half="top",
                open="false",
                powered="false",
                waterlogged="false",
            )
        #     Coherent oil-seepage clay tiles around drums inside bund
        for x in range(-5300, -5294):
            for z in (2491, 2492):
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:clay")
        #     Fuel drums, red jerrycan & battery inside bund
        self.place_decor("you_tong_1", (-5297, 49, 2492), "north")
        self.place_decor("sfz_youtong", (-5301, 49, 2490), "east")
        self.place_decor("sfz_youtong", (-5294, 49, 2491), "west")
        self.place_decor("sfz_dishangdeqiyoutong", (-5299, 49, 2491), "north")
        self.place_decor("sfz_dianping", (-5295, 49, 2491), "north")
        self.place_decor("sfz_lajidai", (-5297, 49, 2493), "north")
        self.place_decor("sfz_laji_3", (-5300, 49, 2491), "east")

        # 1G. Clean stray props in the East-South corridor within B1 (X=-5280..-5266, Z=2475..2494)
        #     Keep existing dispatch desk (-5274,49,2480) + chair + radio + electrical cabinet (-5279,49,2492),
        #     add one neat supply shelf beside electrical cabinet and clear loose litter.
        if self.cur_name((-5279, 49, 2490)) == "zcraft_decorations:sfz_laji_3":
            self.remove_decor((-5279, 49, 2490))
        self.place_decor("sfz_lajitong", (-5279, 49, 2490), "east")

    # =========================================================================
    # 2. SOUTH CORRIDOR & QUARANTINE AIRLOCK (B2: X=-5286..-5271, Z=2495..2535)
    # =========================================================================
    def build_south_corridor_airlock(self):
        self.part = "2_quarantine_airlock"

        # 2A. Purge old isolated floor props in corridor (Z=2495..2535)
        self.clear_decor_box(-5285, -5271, 49, 50, 2495, 2535, keep_lamps=True)

        #     Clean stray clay patches in corridor floor Z=2495..2500
        for p in [(-5280, 48, 2495), (-5280, 48, 2496)]:
            if self.cur_name(p) == "minecraft:clay":
                self.put_solid(p, "minecraft:smooth_stone")

        #     Fix dangling <5-block bunker_cable stub on west wall (-5281, 51, 2496..2499 is only 4 blocks!)
        for z in range(2496, 2501):
            if self.cur_name((-5281, 51, z)) == "raidpack:bunker_cable":
                self.put_air((-5281, 51, z))
                self.stats["cable_stubs_purged"] += 1

        #     Also check East Corridor strip inside B2 (X=-5248..-5244, Z=2510..2535):
        #     Remove stray redstone_block (-5247,51,2526) & dark_prismarine (-5246,50,2531)
        if self.cur_name((-5247, 51, 2526)) == "minecraft:redstone_block":
            self.put_solid((-5247, 51, 2526), "minecraft:stone_bricks")
        if self.cur_name((-5246, 50, 2531)) == "minecraft:dark_prismarine":
            self.put_solid((-5246, 50, 2531), "minecraft:stone_bricks")

        # 2B. LOCKER / CHANGING ALCOVE (East side of corridor: X=-5278..-5274, Z=2503..2510)
        #     Floor strip for locker bay
        for x in range(-5278, -5273):
            for z in range(2504, 2510):
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")

        #     Short framing wing-walls at Z=2503 (X=-5274) and Z=2509 (X=-5276..-5275)
        wing_bars: list[tuple[int, int, int]] = []
        for pos_xy in [(-5274, 2503), (-5275, 2509), (-5276, 2509)]:
            x, z = pos_xy
            if self.cur_name((x, 49, z)) in AIR:
                self.put_solid((x, 49, z), "minecraft:polished_andesite")
                wing_bars.extend([(x, 50, z), (x, 51, z)])
                if self.cur_name((x, 52, z)) in AIR:
                    self.put_solid((x, 52, z), "minecraft:polished_deepslate")
        self._put_iron_bars_wall(wing_bars)

        #     Row of metal lockers flush against east wall X=-5273 (Z=2504..2508), facing west!
        self.place_decor("tie_gui_1", (-5274, 49, 2504), "west")
        self.place_decor("tie_gui_2", (-5274, 49, 2505), "west")
        self.place_decor("tie_gui_1", (-5274, 49, 2506), "west")
        self.place_decor("sfz_lansedeguizi", (-5274, 49, 2507), "west")
        self.place_decor("tie_gui_2", (-5274, 49, 2508), "west")

        #     Wooden changing bench (mu_deng_zi, 3 blocks Z=2505..2507) facing lockers, 2-block aisle between!
        self.place_decor("mu_deng_zi", (-5277, 49, 2506), "east")

        #     Evacuation gear left behind in changing alcove (keeping north 2x2 approach X=-5276..-5275, Z=2504..2507 clear!)
        self.place_decor("sfz_dimiandeyifu", (-5276, 49, 2508), "west")
        self.place_decor("sfz_laji_4", (-5276, 49, 2510), "west")
        self.place_decor("wu_zi_xiang_5", (-5277, 49, 2508), "east")
        self.place_decor("sfz_lvsebeibao", (-5278, 49, 2507), "west")
        self.place_decor("sfz_lajitong", (-5275, 49, 2510), "west")

        # 2C. TWO-PART DOSIMETRY & DECONTAMINATION AIRLOCK (X=-5285..-5276, Z=2516..2524)
        #     Clear any ceiling lamp colliding with new airlock portals/partitions at Z=2516..2524
        for z in range(2516, 2525):
            for x in range(-5285, -5276):
                if self.cur_name((x, 52, z)) == "zcraft_decorations:deng_1":
                    self.remove_decor((x, 52, z))

        #     --- WEST LANE: STEPPED CONCRETE DECONTAMINATION ARCH & SHOWER CHAMBER (X=-5285..-5281, Z=2516..2524) ---
        #     North & South stepped portals at Z=2516 & Z=2524 (clear 3x3 opening X=-5284..-5282, Y=49..51!)
        for pz in (2516, 2524):
            # Side piers at X=-5285 (against west wall, respecting Y=51 bunker_cable!) and X=-5281 (central divider)
            self.put_solid((-5285, 49, pz), "minecraft:polished_deepslate")
            self.put_solid((-5285, 50, pz), "minecraft:yellow_terracotta")
            # Keep (-5285, 51, pz) as continuous raidpack:bunker_cable!
            self.put_solid((-5285, 52, pz), "minecraft:polished_deepslate")

            self.put_solid((-5281, 49, pz), "minecraft:polished_deepslate")
            self.put_solid((-5281, 50, pz), "minecraft:yellow_terracotta")
            self.put_solid((-5281, 51, pz), "minecraft:polished_deepslate")
            self.put_solid((-5281, 52, pz), "minecraft:polished_deepslate")

            # Stepped monolithic lintel arch across X=-5284..-5282 at Y=52 (0/16 steps with haunches!)
            self.put_frame((-5284, 52, pz), "minecraft:polished_deepslate", "down", (16, 16, 8, 8))
            self.put_frame((-5283, 52, pz), "minecraft:polished_deepslate", "down", (8, 8, 8, 8))
            self.put_frame((-5282, 52, pz), "minecraft:polished_deepslate", "down", (8, 8, 16, 16))

        #     Sanitary tiled west wall lining (inside existing wall X=-5286, Y=49..50)
        for z in range(2517, 2524):
            self.put_solid((-5286, 49, z), "minecraft:polished_andesite")
            self.put_solid((-5286, 50, z), "minecraft:prismarine_bricks")

        #     Glazed divider wall between Shower Chamber & Dosimetry Booth at X=-5281 (Z=2517..2523)
        for z in range(2517, 2524):
            self.put_solid((-5281, 49, z), "minecraft:polished_andesite")
            self.put_solid((-5281, 50, z), "minecraft:light_gray_stained_glass")
            self.put_solid((-5281, 51, z), "minecraft:light_gray_stained_glass")
            if z != 2520:  # Z=2520 already has Y=52 transverse beam; unify to solid beam cap
                self.put_solid((-5281, 52, z), "minecraft:polished_deepslate")
            else:
                self.put_solid((-5281, 52, z), "minecraft:polished_deepslate")

        #     Chamber floor curb (Y=48 polished_deepslate around recessed drain)
        for x in range(-5285, -5281):
            for z in range(2516, 2525):
                self.put_solid((x, 48, z), "minecraft:polished_deepslate")

        #     Sealed waterproof concrete sump basin (Y=46 bottom, Y=47 perimeter walls & water inside!)
        for x in range(-5285, -5280):
            for z in range(2517, 2524):
                self.put_solid((x, 46, z), "minecraft:stone_bricks")
                if -5284 <= x <= -5282 and 2518 <= z <= 2522:
                    self.put_solid((x, 47, z), "minecraft:water", level="0")
                else:
                    self.put_solid((x, 47, z), "minecraft:polished_deepslate")

        #     Level floor drain grates on Y=48 over water sump (iron_trapdoor half=top, walkable!)
        for x in (-5284, -5283, -5282):
            for z in range(2518, 2523):
                self.put_solid(
                    (x, 48, z),
                    "minecraft:iron_trapdoor",
                    facing="north",
                    half="top",
                    open="false",
                    powered="false",
                    waterlogged="false",
                )

        #     Overhead decontamination spray nozzles & manifold piping at Y=52 (leaves Y=49..51 100% open!)
        for sz in (2518, 2522):
            self.put_solid((-5283, 52, sz), "minecraft:hopper", facing="down", enabled="true")
            self.put_solid((-5284, 52, sz), "minecraft:end_rod", facing="down")
            self.put_solid((-5282, 52, sz), "minecraft:end_rod", facing="down")
        manifold_bars = [
            (x, 52, z)
            for x in (-5284, -5283, -5282)
            for z in (2519, 2521)
        ]
        self._put_iron_bars_wall(manifold_bars)

        #     --- EAST LANE: GLAZED DOSIMETRY CONTROL BOOTH (X=-5280..-5277, Z=2516..2524) ---
        for x in range(-5280, -5276):
            for z in range(2516, 2525):
                if self.cur_name((x, 48, z)) == "minecraft:smooth_stone":
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")

        #     North glazed wall of booth (Z=2516, X=-5280..-5276)
        for x in range(-5280, -5275):
            if self.cur_name((x, 49, 2516)) in AIR:
                self.put_solid((x, 49, 2516), "minecraft:polished_andesite")
                self.put_solid((x, 50, 2516), "minecraft:light_gray_stained_glass")
                self.put_solid((x, 51, 2516), "minecraft:light_gray_stained_glass")
                self.put_solid((x, 52, 2516), "minecraft:polished_deepslate")

        #     South booth wall Z=2524: jamb at X=-5280, open 2-block entrance at X=-5279..-5278 (Y=49..51 AIR!), jamb X=-5277
        self.put_solid((-5280, 49, 2524), "minecraft:polished_andesite")
        self.put_solid((-5280, 50, 2524), "minecraft:light_gray_stained_glass")
        self.put_solid((-5280, 51, 2524), "minecraft:light_gray_stained_glass")
        self.put_solid((-5280, 52, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5279, 52, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5278, 52, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5277, 49, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5277, 50, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5277, 51, 2524), "minecraft:polished_deepslate")
        self.put_solid((-5277, 52, 2524), "minecraft:polished_deepslate")

        #     Booth ceiling lamp (under solid stone_bricks Y=53)
        self.place_decor("deng_1", (-5279, 52, 2518), "east")

        #     Booth interior: desk against glass facing west into shower chamber!
        #     Wait: sfz_zhuozi_2(east) at (-5280,49,2520) spans Z=2520..2521; chair at (-5279,49,2520, west) faces desk & glass!
        self.place_decor("sfz_zhuozi_2", (-5280, 49, 2520), "east")
        self.place_decor("bi_ji_ben", (-5280, 50, 2520), "east", allow_tabletop=True)
        self.place_decor("sfz_wenjian_34", (-5280, 50, 2521), "east", allow_tabletop=True)
        self.place_decor("sfz_dengzi", (-5279, 49, 2520), "west")

        #     East wall equipment inside booth (flush against wall X=-5276 at Z=2521..2523, X=-5275 at Z=2517..2520)
        self.place_decor("yao_xiang_2", (-5277, 49, 2518), "west")
        self.place_decor("dian_xiang_5", (-5277, 49, 2522), "west")
        self.place_decor("sfz_lajidai", (-5280, 49, 2517), "east")

        # 2D. SOUTH VESTIBULE BEFORE MEDBAY (Z=2526..2534, east wall X=-5276, interior edge X=-5277)
        self.place_decor("sfz_dishangyiliaobao", (-5277, 49, 2528), "west")
        self.place_decor("sfz_yiliaoxiangzi", (-5277, 49, 2529), "west")
        self.place_decor("sfz_qiangshangyiliaoxiang", (-5277, 50, 2530), "west", wall_mounted=True)
        self.place_decor("sfz_lajidai", (-5277, 49, 2531), "west")
        self.place_decor("du_yao_tong_2", (-5277, 49, 2532), "west")

    # =========================================================================
    # 3. SOUTH QUARANTINE MEDBAY 6A (B2: X=-5270..-5251, Z=2533..2545)
    # =========================================================================
    def build_medbay_6a(self):
        self.part = "3_medbay_6a"

        # 3A. Clear all old floor props inside Medbay 6A (keep ceiling deng_1 on Y=52 and north bunker_cable on Y=51!)
        self.clear_decor_box(-5270, -5251, 49, 50, 2533, 2545, keep_lamps=True)

        #     Remove any ceiling lamp colliding with new internal partitions (Z=2541 X=-5270..-5266, X=-5264 Z=2534..2536, X=-5264 Z=2543..2545)
        for p in [(-5264, 52, 2535), (-5264, 52, 2543)]:
            if self.cur_name(p) == "zcraft_decorations:deng_1":
                self.remove_decor(p)
        #     Re-center relocated lamps cleanly inside Box 1 & Box 2 under solid stone_bricks Y=53
        if self.cur_name((-5267, 52, 2535)) in AIR:
            self.place_decor("deng_1", (-5267, 52, 2535), "east")
        if self.cur_name((-5261, 52, 2535)) in AIR:
            self.place_decor("deng_1", (-5261, 52, 2535), "east")

        # 3B. Medbay floor zoning (Y=48):
        #     Clean central corridor Z=2538..2540 -> smooth_stone
        #     Procedure boxes (Z=2533..2537) & Doctor Post (X=-5270..-5264, Z=2541..2545) -> polished_andesite
        #     SE Biohazard alcove (X=-5255..-5251, Z=2543..2545) -> yellow-dark hazard edge + clay spill under drums
        for x in range(-5270, -5250):
            for z in range(2533, 2546):
                if 2538 <= z <= 2540:
                    self.put_solid((x, 48, z), "minecraft:smooth_stone")
                elif 2533 <= z <= 2537:
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")
                elif -5270 <= x <= -5264 and 2541 <= z <= 2545:
                    self.put_solid((x, 48, z), "minecraft:polished_andesite")
                elif -5255 <= x <= -5251 and z == 2543:
                    mat = "minecraft:yellow_terracotta" if (x % 2 == 0) else "minecraft:polished_deepslate"
                    self.put_solid((x, 48, z), mat)
                elif -5254 <= x <= -5251 and z in (2544, 2545):
                    self.put_solid((x, 48, z), "minecraft:clay")
                else:
                    self.put_solid((x, 48, z), "minecraft:smooth_stone")

        # 3C. NORTH PROCEDURE BOXES (Z=2533..2537)
        #     Glazed partition between Box 1 & Box 2 at X=-5264 (Z=2533..2536):
        #     At Z=2533, keep Y=51 raidpack:bunker_cable unbroken!
        self.put_solid((-5264, 49, 2533), "minecraft:polished_andesite")
        self.put_solid((-5264, 50, 2533), "minecraft:polished_andesite")
        self.put_solid((-5264, 52, 2533), "minecraft:polished_andesite")
        for z in (2534, 2535, 2536):
            self.put_solid((-5264, 49, z), "minecraft:polished_andesite")
            self.put_solid((-5264, 50, z), "minecraft:light_gray_stained_glass")
            self.put_solid((-5264, 51, z), "minecraft:light_gray_stained_glass")
            self.put_solid((-5264, 52, z), "minecraft:polished_deepslate")

        #     --- BOX 1 (NW: X=-5270..-5265, Z=2533..2537) ---
        self.place_decor("yi_liao_chuang", (-5268, 49, 2534), "south")  # X=-5268, Z=2533..2535
        self.place_decor("sfz_diaozhen_1", (-5266, 49, 2534), "south")
        self.place_decor("yao_xiang_2", (-5270, 49, 2534), "east")
        self.place_decor("sfz_lajitong", (-5270, 49, 2533), "south")

        #     --- MOVABLE MEDICAL SCREEN between Box 2 & Box 3 ---
        #     ping_zhang_1(south) at (-5258,49,2534) places screen visually at X=-5257.4..-5256.6, Z=2533.1..2536.1
        self.place_decor("ping_zhang_1", (-5258, 49, 2534), "south")

        #     --- BOX 2 (North-Center: X=-5263..-5259, Z=2533..2537) ---
        self.place_decor("yi_hu_chuang_1", (-5261, 49, 2534), "south")  # X=-5262..-5260, Z=2534
        self.place_decor("sfz_xishouchi", (-5263, 49, 2533), "south")
        self.place_decor("sfz_diaozhen_1", (-5263, 49, 2535), "east")
        #     Evacuation trace in Box 2: abandoned medical stool + scattered pills
        self.place_decor("sfz_dentistchair", (-5261, 49, 2536), "north")
        self.place_decor("sfz_sanluoyaopin", (-5262, 49, 2536), "south")
        self.place_decor("sfz_sanluoyaopin_2", (-5260, 49, 2536), "south")

        #     --- BOX 3 (NE: X=-5256..-5251, Z=2533..2538) ---
        self.place_decor("yi_hu_chuang_1", (-5254, 49, 2534), "south")  # X=-5255..-5253, Z=2534
        self.place_decor("sfz_diaozhen_1", (-5252, 49, 2534), "south")
        self.place_decor("yao_xiang_4", (-5251, 49, 2536), "west")  # flush to east wall X=-5250, Z=2535..2537
        self.place_decor("sfz_lajidai", (-5252, 49, 2533), "south")

        # 3D. GLAZED DUTY DOCTOR POST (SW corner: X=-5270..-5264, Z=2541..2545)
        #     North glazed wall Z=2541 (X=-5270..-5267) — leaves straight 2-block entry at X=-5266..-5265, Z=2541!
        #     Preserve continuous west-wall bunker_cable at (-5270, 51, 2541) (6-block run Z=2540..2545)!
        for x in range(-5270, -5266):
            self.put_solid((x, 49, 2541), "minecraft:polished_andesite")
            self.put_solid((x, 50, 2541), "minecraft:polished_andesite" if x == -5270 else "minecraft:light_gray_stained_glass")
            if x != -5270:
                self.put_solid((x, 51, 2541), "minecraft:light_gray_stained_glass")
            self.put_solid((x, 52, 2541), "minecraft:polished_deepslate")
        #     East glazed wall X=-5264 (Z=2542..2545), preserving existing Y=52 transverse beam at Z=2544
        for z in (2542, 2543, 2544, 2545):
            self.put_solid((-5264, 49, z), "minecraft:polished_andesite")
            self.put_solid((-5264, 50, z), "minecraft:light_gray_stained_glass")
            self.put_solid((-5264, 51, z), "minecraft:light_gray_stained_glass")
            if z != 2544:
                self.put_solid((-5264, 52, z), "minecraft:polished_deepslate")

        #     Doctor Post interior:
        #     Desk against west wall X=-5271, medical charts + medcase + desk lamp on top
        self.place_decor("sfz_zmzhuozi", (-5270, 49, 2543), "east")
        self.place_decor("sfz_wenjian_35", (-5270, 50, 2542), "east", allow_tabletop=True)
        self.place_decor("sfz_yiliaoxiangzi", (-5270, 50, 2543), "east", allow_tabletop=True)
        self.place_decor("sfz_taidengai", (-5270, 50, 2544), "east", allow_tabletop=True)
        #     Slightly off-center chair (shifted south to Z=2544, still facing desk cell (-5270,49,2544)!)
        self.place_decor("sfz_dengzi", (-5269, 49, 2544), "west")
        #     Pharmacy rack, safe, and wall-mounted first-aid cabinet along south wall Z=2546
        self.place_decor("sfz_yaojiazi", (-5267, 49, 2545), "north")  # occupies X=-5267..-5266
        self.place_decor("sfz_baoxiangui", (-5265, 49, 2545), "north")
        self.place_decor("sfz_qiangshangyiliaoxiang", (-5269, 50, 2545), "north", wall_mounted=True)
        #     Scattered papers & pills inside post
        self.place_decor("sfz_wenjian_33", (-5268, 49, 2543), "east")
        self.place_decor("sfz_sanluoyaopin_3", (-5268, 49, 2542), "north")

        # 3E. SOUTH PREP COUNTERS & SUDDEN EVACUATION TRACES (X=-5263..-5256, Z=2542..2545)
        self.place_decor("yi_liao_gui_1", (-5261, 49, 2545), "north")  # X=-5262..-5260
        self.place_decor("yi_liao_gui_2", (-5258, 49, 2545), "north")  # X=-5259..-5257
        #     Evacuation traces in front of prep counters (keeping Z=2538..2540 main spine 100% clear!)
        self.place_decor("sfz_dishangyiliaobao", (-5262, 49, 2543), "east")
        self.place_decor("sfz_dakaideyiliaoxiang", (-5260, 49, 2543), "north")
        self.place_decor("sfz_sanluoyaopin", (-5259, 49, 2543), "north")
        self.place_decor("sfz_sanluoyaopin_2", (-5258, 49, 2543), "north")
        self.place_decor("sfz_laji_4", (-5263, 49, 2545), "north")
        self.place_decor("sfz_laji_3", (-5256, 49, 2545), "north")

        # 3F. SE BIOHAZARD WASTE ALCOVE (X=-5255..-5251, Z=2543..2545) — yellow-dark hazard bumper + drums
        self.put_solid((-5255, 49, 2545), "minecraft:yellow_terracotta")
        self.put_solid((-5255, 49, 2544), "minecraft:polished_deepslate")
        self._put_iron_bars_wall([(-5255, 50, 2545), (-5255, 50, 2544)])

        self.place_decor("du_yao_tong_1", (-5254, 49, 2544), "north")
        self.place_decor("sfz_lajidai", (-5254, 49, 2545), "north")
        self.place_decor("du_yao_tong_2", (-5252, 49, 2545), "north")
        self.place_decor("sfz_ganranwuzhi", (-5251, 49, 2545), "north")

    def build(self):
        self.build_warehouse_4c()
        self.build_south_corridor_airlock()
        self.build_medbay_6a()
        return self


class _PlanWorldAdapter:
    def __init__(self, plan: StorageMedPlan):
        self._plan = plan
        self.entities = _PlanEntitiesView(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self._plan.cur_block(pos)


class _PlanEntitiesView:
    def __init__(self, plan: StorageMedPlan):
        self._plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        be = self._plan.cur_be(pos)
        return default if be is None else be


def run_all_assertions(
    view_or_plan,
    geom: ZCraftGeometryDB,
    orig_view: WorldView | None = None,
    label: str = "CHECK",
) -> dict:
    is_plan = isinstance(view_or_plan, StorageMedPlan)
    adapter = _PlanWorldAdapter(view_or_plan) if is_plan else view_or_plan
    cache = load_shape_cache()

    def blk(pos):
        return view_or_plan.cur_block(pos) if is_plan else view_or_plan.block(pos)

    def bname(pos):
        return get(blk(pos), "Name")

    def bprops(pos):
        return get(blk(pos), "Properties", {})

    def bbe(pos):
        return view_or_plan.cur_be(pos) if is_plan else view_or_plan.entities.get(pos)

    report: dict[str, object] = {}

    # 1. STRICT 3D ZONE BOUNDARY CHECK (if plan)
    if is_plan:
        out_of_zone = [pos for pos in view_or_plan.edits if not in_strict_zone(*pos)]
        assert not out_of_zone, f"[{label}] Edits outside strict B1/B2 bounds: {out_of_zone[:10]}"
        report["strict_3d_zone"] = f"PASS (0/{len(view_or_plan.edits)} out-of-bounds)"

    # 2. ZERO SIGNS / TEXT POSTERS CHECK
    bad_signs = []
    for z in range(2463, 2547):
        x_max = -5266 if z <= 2494 else -5244
        for x in range(-5315, x_max + 1):
            for y in range(46, 55):
                n = bname((x, y, z))
                if n.endswith("_sign") or "hanging_sign" in n or any(k in n for k in BANNED_TEXT_PROPS):
                    bad_signs.append(((x, y, z), n))
    assert not bad_signs, f"[{label}] Forbidden signs/posters found: {bad_signs[:10]}"
    report["zero_signs_and_posters"] = "PASS (0 signs, 0 text posters)"

    # 3. CONTINUOUS BUNKER CABLES CHECK (NO STUBS < 5 BLOCKS)
    cable_cells: set[tuple[int, int, int]] = set()
    for z in range(2463, 2547):
        x_max = -5266 if z <= 2494 else -5244
        for x in range(-5315, x_max + 1):
            for y in range(46, 55):
                if bname((x, y, z)) == "raidpack:bunker_cable":
                    cable_cells.add((x, y, z))
    # Expand 1-block beyond zone only to recognize boundary continuations (read-only)
    ext_cables = set(cable_cells)
    for x, y, z in list(cable_cells):
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            q = (x + dx, y + dy, z + dz)
            if not in_strict_zone(*q) and bname(q) == "raidpack:bunker_cable":
                ext_cables.add(q)
                # walk up to 5 blocks outside to confirm continuation
                cur = q
                for _ in range(5):
                    nxt = (cur[0] + dx, cur[1] + dy, cur[2] + dz)
                    if bname(nxt) == "raidpack:bunker_cable":
                        ext_cables.add(nxt)
                        cur = nxt
                    else:
                        break
    visited_c: set[tuple[int, int, int]] = set()
    cable_runs: list[int] = []
    short_stubs = []
    for c in sorted(cable_cells):
        if c in visited_c:
            continue
        comp = []
        dq = deque([c])
        visited_c.add(c)
        while dq:
            u = dq.popleft()
            comp.append(u)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                v = (u[0] + dx, u[1] + dy, u[2] + dz)
                if v in ext_cables and v not in visited_c:
                    visited_c.add(v)
                    dq.append(v)
        cable_runs.append(len(comp))
        if len(comp) < 5:
            short_stubs.append((len(comp), comp))
    assert not short_stubs, f"[{label}] Bunker cable stubs < 5 blocks found: {short_stubs}"
    report["bunker_cables"] = f"PASS ({len(cable_runs)} continuous runs, lengths={sorted(cable_runs)}, 0 stubs <5)"

    # 4. FULL 3D VISUAL-MODEL + PROXY + FLOATING/TABLETOP + CHAIR/CABINET AUDIT FOR ALL ZCRAFT PROPS IN ZONE
    EPS = 0.08
    props = []
    orphan_proxies = []
    for z in range(2463, 2547):
        x_max = -5266 if z <= 2494 else -5244
        for x in range(-5315, x_max + 1):
            for y in range(46, 55):
                n = bname((x, y, z))
                if n == "zcraft_decorations:collision_proxy":
                    be = bbe((x, y, z))
                    orig_packed = get(be, "Origin", None) if be else None
                    # Check if any anchor nearby matches this origin
                    found = False
                    if orig_packed is not None:
                        for ox in range(x - 3, x + 4):
                            for oy in range(y - 3, y + 4):
                                for oz in range(z - 3, z + 4):
                                    if packed_position((ox, oy, oz)) == orig_packed:
                                        on = bname((ox, oy, oz))
                                        if on.startswith("zcraft_decorations:") and on != "zcraft_decorations:collision_proxy":
                                            found = True
                                        break
                                if found:
                                    break
                            if found:
                                break
                    if not found:
                        orphan_proxies.append((x, y, z))
                elif n.startswith("zcraft_decorations:"):
                    pid = n.split(":", 1)[1]
                    fac = get(bprops((x, y, z)), "facing", "north")
                    props.append((x, y, z, pid, fac))

    wall_overlaps = []
    missing_proxies = []
    prop_world_boxes = []
    floating_props = []
    bad_chairs = []
    bad_cabinets = []
    rack_kw = ("huojia", "tiejiazi", "yaojiazi", "wenjiangui", "zi_liao_gui", "yi_liao_gui", "baoxian", "dian_xiang", "tie_gui")
    chair_kw = ("dengzi", "yizi", "yi_zi", "shafa")

    for ax, ay, az, pid, fac in props:
        # 4a. Check every shape_cell proxy exists
        cells = geom.shape_cells(pid, fac)
        for dx, dy, dz in cells:
            if (dx, dy, dz) != (0, 0, 0):
                q = (ax + dx, ay + dy, az + dz)
                if bname(q) != "zcraft_decorations:collision_proxy":
                    missing_proxies.append(((ax, ay, az), pid, fac, q, bname(q)))

        # 4b. Check exact visual boxes against solid walls/partitions (including glass & iron_bars!)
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
                            if is_solid_arch_strict(bn):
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

        # 4c. Floating / tabletop / ceiling / wall support verification (exact real surface height!)
        if pid in CEILING_FIXTURES:
            if not is_solid_full_wall(bname((ax, ay + 1, az))):
                floating_props.append(((ax, ay, az), pid, fac, "ceiling_detached"))
        elif any(k in pid for k in WALL_FIXTURE_KEYWORDS) and ay >= 50:
            bvec = {"north": (0, 1), "south": (0, -1), "west": (1, 0), "east": (-1, 0)}[fac]
            if not is_solid_full_wall(bname((ax + bvec[0], ay, az + bvec[1]))):
                floating_props.append(((ax, ay, az), pid, fac, "wall_detached"))
        else:
            # Verify support under anchor center and every dy==0 cell (real surface top_y, NOT empty collision_proxy!)
            cx_w, cz_w = ax + 0.5, az + 0.5
            below_name = bname((ax, ay - 1, az))
            if below_name == "zcraft_decorations:collision_proxy":
                # Must be backed by a real table/surface top from its Origin anchor!
                be = bbe((ax, ay - 1, az))
                orig_packed = get(be, "Origin", None) if be else None
                sup_y = None
                if orig_packed is not None:
                    for ndx in range(-2, 3):
                        for ndz in range(-2, 3):
                            cand = (ax + ndx, ay - 1, az + ndz)
                            if packed_position(cand) == orig_packed:
                                cn = bname(cand)
                                if cn.startswith("zcraft_decorations:") and cn != "zcraft_decorations:collision_proxy":
                                    cpid = cn.split(":", 1)[1]
                                    cfac = get(bprops(cand), "facing", "north")
                                    for bx0, by0, bz0, bx1, by1, bz1 in geom.visual_boxes(cpid, cfac):
                                        gx0, gx1 = cand[0] + bx0, cand[0] + bx1
                                        gz0, gz1 = cand[2] + bz0, cand[2] + bz1
                                        if gx0 - 0.05 <= cx_w <= gx1 + 0.05 and gz0 - 0.05 <= cz_w <= gz1 + 0.05:
                                            ty = cand[1] + by1
                                            if sup_y is None or ty > sup_y:
                                                sup_y = ty
                if sup_y is None or (ay - sup_y) > 0.12:
                    floating_props.append(((ax, ay, az), pid, fac, f"floating_over_proxy(sup_y={sup_y})"))
            elif below_name.startswith("zcraft_decorations:"):
                cpid = below_name.split(":", 1)[1]
                cfac = get(bprops((ax, ay - 1, az)), "facing", "north")
                sup_y = None
                for bx0, by0, bz0, bx1, by1, bz1 in geom.visual_boxes(cpid, cfac):
                    if bx0 - 0.05 <= 0.5 <= bx1 + 0.05 and bz0 - 0.05 <= 0.5 <= bz1 + 0.05:
                        ty = (ay - 1) + by1
                        if sup_y is None or ty > sup_y:
                            sup_y = ty
                if sup_y is None or (ay - sup_y) > 0.12:
                    floating_props.append(((ax, ay, az), pid, fac, f"floating_over_prop({below_name}, sup_y={sup_y})"))
            else:
                ty = block_support_top_y(adapter, cache, ax, ay - 1, az, 0.5, 0.5)
                if ty is None or (ay - ty) > 0.12:
                    floating_props.append(((ax, ay, az), pid, fac, f"floating_over_block({below_name}, ty={ty})"))

        # 4d. Chairs must stand on solid floor and face desk
        if any(k in pid for k in chair_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            below = bname((ax, ay - 1, az))
            if not is_solid_full_wall(below):
                bad_chairs.append(((ax, ay, az), pid, fac, f"bad_floor={below}"))
            if not any(t in front for t in ("zhuo", "collision_proxy")):
                bad_chairs.append(((ax, ay, az), pid, fac, f"not_facing_desk={front}"))

        # 4e. Cabinets / racks / lockers / safes / panels must have clear front cell
        if any(k in pid for k in rack_kw):
            fvec = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}[fac]
            front = bname((ax + fvec[0], ay, az + fvec[1]))
            if front not in AIR:
                bad_cabinets.append(((ax, ay, az), pid, fac, f"front_blocked={front}"))

    # 4f. Exact 3D prop-vs-prop visual overlap (>EPS in all 3 axes)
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

    assert not orphan_proxies, f"[{label}] Orphan collision_proxy cells: {orphan_proxies[:10]}"
    assert not missing_proxies, f"[{label}] Missing collision proxies: {missing_proxies[:10]}"
    assert not wall_overlaps, f"[{label}] 3D visual-vs-wall/partition overlaps: {wall_overlaps[:10]}"
    assert not prop_overlaps, f"[{label}] 3D visual prop-vs-prop overlaps: {prop_overlaps[:10]}"
    assert not floating_props, f"[{label}] Floating/detached props: {floating_props[:10]}"
    assert not bad_chairs, f"[{label}] Bad chairs: {bad_chairs[:10]}"
    assert not bad_cabinets, f"[{label}] Blocked-front cabinets/racks: {bad_cabinets[:10]}"

    report["zcraft_3d_audit"] = (
        f"PASS ({len(props)} anchors: 0 wall/partition overlaps, 0 prop overlaps, "
        f"0 missing/orphan proxies, 0 floating, 0 bad chairs, 0 blocked cabinets)"
    )

    # 5. BOUNDARY OPENINGS INTEGRITY (no boundary opening narrowed!)
    if orig_view is not None:
        narrowed = []
        # North boundary Z=2463 (X=-5310..-5273), East B1 X=-5266 (Z=2465..2483),
        # East B2 X=-5244 (Z=2511..2542), South B2 Z=2546 (X=-5284..-5276)
        boundary_checks = (
            [(x, y, 2463) for x in range(-5310, -5272) for y in (49, 50, 51)]
            + [(-5266, y, z) for z in range(2465, 2484) for y in (49, 50, 51)]
            + [(-5244, y, z) for z in range(2511, 2543) for y in (49, 50, 51)]
            + [(x, y, 2546) for x in range(-5284, -5275) for y in (49, 50, 51)]
        )
        for p in boundary_checks:
            was_air = get(orig_view.block(p), "Name") in AIR
            now_air = is_headroom_passable(bname(p), p[1])
            if was_air and not now_air:
                narrowed.append((p, bname(p)))
        assert not narrowed, f"[{label}] Boundary openings narrowed: {narrowed[:10]}"
        report["boundary_openings"] = "PASS (all 4 boundary seams 100% open & preserved)"

    # 6. WIDE-CORRIDOR 2x2x3 BFS WALKABILITY CHECK (width >= 2, height >= 3)
    def cell_clear_3h(x: int, z: int) -> bool:
        if not in_strict_zone(x, 49, z):
            return False
        if not is_floor_walkable(bname((x, 48, z)), bprops((x, 48, z))):
            return False
        return all(is_headroom_passable(bname((x, y, z)), y) for y in (49, 50, 51))

    def box2x2_clear(x: int, z: int) -> bool:
        return (
            cell_clear_3h(x, z)
            and cell_clear_3h(x + 1, z)
            and cell_clear_3h(x, z + 1)
            and cell_clear_3h(x + 1, z + 1)
        )

    def bfs_2x2(start: tuple[int, int]) -> set[tuple[int, int]]:
        assert box2x2_clear(*start), f"[{label}] BFS start 2x2x3 not clear at {start}"
        vis = {start}
        dq = deque([start])
        while dq:
            x, z = dq.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                if (nx, nz) not in vis and box2x2_clear(nx, nz):
                    vis.add((nx, nz))
                    dq.append((nx, nz))
        return vis

    # 6a. Warehouse 4C 2x2x3 connectivity (all aisles, north entries, loading ramp, cage interior, bund approach)
    vis_4c = bfs_2x2((-5304, 2464))
    targets_4c = {
        "4C_north_west_entry": (-5306, 2463),
        "4C_north_east_entry": (-5286, 2463),
        "4C_aisle_1_west": (-5310, 2470),
        "4C_aisle_2_center": (-5303, 2471),
        "4C_aisle_3": (-5297, 2471),
        "4C_aisle_4_window": (-5291, 2471),
        "4C_cage_breach_entry": (-5287, 2467),
        "4C_cage_interior": (-5285, 2470),
        "4C_loading_ramp_west": (-5307, 2479),
        "4C_loading_ramp_south": (-5297, 2484),
        "4C_fuel_bund_entry": (-5298, 2489),
    }
    missing_4c = {k: v for k, v in targets_4c.items() if v not in vis_4c}
    assert not missing_4c, f"[{label}] Warehouse 4C 2x2x3 BFS unreachable targets: {missing_4c}"

    # 6b. Corridor + Airlock + Medbay 6A 2x2x3 connectivity (East B1 seam -> Airlock -> Medbay -> East B2 & South B2)
    vis_b2 = bfs_2x2((-5270, 2476))
    targets_b2 = {
        "B1_east_tunnel_seam": (-5267, 2476),
        "corridor_north_entry": (-5277, 2495),
        "locker_alcove_approach": (-5276, 2505),
        "corridor_west_of_lockers": (-5282, 2506),
        "decon_north_portal": (-5284, 2516),
        "decon_shower_grate": (-5284, 2520),
        "decon_south_portal": (-5284, 2524),
        "dosimetry_booth_entry": (-5279, 2523),
        "dosimetry_booth_interior": (-5279, 2521),
        "medbay_west_entry": (-5272, 2536),
        "medbay_box1_approach": (-5268, 2536),
        "medbay_box2_approach": (-5262, 2537),
        "medbay_box3_approach": (-5255, 2537),
        "medbay_central_spine": (-5260, 2538),
        "medbay_doctor_post_entry": (-5266, 2541),
        "medbay_doctor_post_interior": (-5267, 2542),
        "medbay_east_exit_strelok": (-5246, 2540),
        "south_far_hall_seam": (-5281, 2545),
    }
    missing_b2 = {k: v for k, v in targets_b2.items() if v not in vis_b2}
    assert not missing_b2, f"[{label}] Corridor/Airlock/Medbay 2x2x3 BFS unreachable targets: {missing_b2}"

    report["bfs_2x2x3_walkability"] = (
        f"PASS (4C: {len(targets_4c)}/{len(targets_4c)} targets, {len(vis_4c)} 2x2 nodes; "
        f"Corridor+Airlock+6A: {len(targets_b2)}/{len(targets_b2)} targets, {len(vis_b2)} 2x2 nodes)"
    )

    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--apply",
        action="store_true",
        help="Safely write enrichment to saves/projecty-world with session.lock, backup, isLightOn=0, MCA timestamps, read-back",
    )
    args = parser.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = StorageMedPlan(view, geom).build()

    report = run_all_assertions(plan, geom, orig_view=view, label="PLAN")

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Warehouse 4C + Airlock + Medbay 6A Enrichment ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Parts: {dict(plan.parts)}")
    print(f"  Stats: {dict(plan.stats)}")
    print("  Automated Assertions (PLAN):")
    for k, v in report.items():
        print(f"    - {k}: {v}")

    if not args.apply:
        print("\nDry-run passed ALL assertions! (World was NOT modified.)")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-lab-storage-med-{ts}"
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
        readback_report = run_all_assertions(verify_view, geom, orig_view=None, label="READ-BACK")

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
