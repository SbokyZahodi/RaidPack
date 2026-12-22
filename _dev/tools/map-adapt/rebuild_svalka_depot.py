"""Authorial architectural rebuild of **Железнодорожное депо Свалки** (Svalka Railway Depot —
the iconic flagship train hangar of Svalka) strictly inside `X[-4346..-4136], Y[67..98], Z[2190..2284]`
(ground datum `Y=72`, walk level `Y=73`) in `saves/projecty-world`.

Architectural Masterplan (Flagship STALKER / Tarkov Post-Soviet Locomotive Depot):
  1. Seamless Twin Broad-Gauge Railway Alignment (`Z=2226..2228` Track 1, `Z=2230..2232` Track 2):
     - Connects with 0-block offset to the West Rail Bridge at `X=-4347` (`detector_rail` + `powered_rail`
       on `Y=72` gravel ballast) and runs continuously through the Depot Hall out to heavy East Railyard
       concrete-and-steel Rail Buffer Stops (`Тупики`, `X=-4153..-4150`).
  2. Monumental Arched Locomotive Depot Hall (`X[-4316..-4224], Z[2206..2254], Y[72..95]`):
     - Classic Soviet red-brick & concrete pier walls with tall arched barred industrial windows,
       sweeping continuous parabolic FramedBlocks corrugated dark steel barrel-vault roof (`cyan_terracotta`,
       `nether_bricks`, `brown_wool`, `gray_wool`), one dramatic weathered SW roof breach exposing strictly
       6-connected steel truss ribs, crowned by a tall glazed clerestory skylight monitor (`Y=90..95`).
     - Twin Monumental Arched Railway Portals on West (`X=-4316`) & East (`X=-4224`) facades with battered
       piers, hazard-striped jambs (`emerald_ore`/`black_concrete`), lunette gable windows, and massive
       swung-open rusted steel hangar doors.
     - Interior Multi-Level Combat Architecture:
       * Two deep walk-in concrete Locomotive Inspection Pits (`Y=69..72`) beneath Track 1 & Track 2
         with concrete end staircases.
       * 2nd-Floor Walkable Galleries (`Y=79` deck, walk `Y=80`) along BOTH North & South interior walls
         with `iron_bars` railings, glazed Dispatcher & Foreman office rooms, and 3 concrete staircases.
       * Elevated Steel Crossover Catwalk Bridge (`X[-4262..-4258], Y=79`) connecting North & South galleries.
       * Overhead Industrial Bridge Crane (`Мостовой кран`, `X[-4280..-4274], Y=84..87`) riding on
         continuous concrete/steel crane-rail corbels with suspended operator cab, trolley, `framed_post`
         hoist cables, and `raidpack:bunker_cable` power festoons.
     - Two Rebuilt Realistic Soviet Rolling Stock Units:
       * Soviet Shunting Diesel Locomotive (`ТЭМ2 / ЧМЭ3`) on Track 1 (`X[-4296..-4272], Z[2226..2228]`)
         straddling Inspection Pit 1 with olive-drab engine hood, panoramic glazed cab, and black bogies.
       * Weathered Soviet Freight Boxcar (`Крытый товарный вагон`) on Track 2 (`X[-4252..-4230], Z[2230..2233]`)
         with oxidized red-oxide siding, pitched FramedBlocks roof, wide open sliding freight doors, timber
         crate boarding steps, and walkable cargo-filled interior.
  3. Attached South Brick Repair Workshop & Lived-In Stalker Refuge (`X[-4306..-4250], Z[2255..2275]`):
     - Directly connected to the Depot's south wall AND opening straight south toward `svalka_poi_hangar`
       (`-4287, 72, 2295`) with sloped watertight FramedBlocks roof, brick chimney stack, barred windows,
       sandbagged approach, Machine/Repair Bay (west), and Stalker Refuge (east) housing the two preserved
       original BlockEntities (`minecraft:trapped_chest` and `minecraft:smoker`) with 100% intact NBT.
  4. West Rail Approach Yard & 2-Story Railway Signal Tower (`Пост ЭЦ`, `X[-4336..-4326], Z[2208..2217]`):
     - Brick ground story, external steel staircase to cantilevered 2nd-floor panoramic glazed control room,
       sloped corrugated FramedBlocks roof, `framed_post` steel radio mast, and `raidpack:bunker_cable` runs.
  5. East Railway Service Yard, Octagonal Brick Water Tower & Freight Siding (`X[-4223..-4140], Z[2196..2278]`):
     - Iconic Soviet Railway Water Tower (`Водонапорная башня`, `X[-4178..-4166], Z[2204..2216], Y[72..96]`)
       with octagonal red-brick pump shaft, cantilevered `spruce_wood` upper tank house, pitched FramedBlocks
       roof & cupola.
     - Weathered Freight Flatcar loaded with `spruce_wood` logs & steel pipes on East Track 2 siding,
       covered concrete coal/parts shed, sandbagged East Gate roadblock, volumetric Soviet PO-2 perimeter
       fence along North (`Z=2194`) & East (`X=-4140`) edges, and ~140 grounded ZCraft props & floor clutter.

Dry-run by default; `--apply` runs transactionally with `ensure_minecraft_closed()`, exclusive
`session.lock`, SHA-256 backup, block journal, `refresh_chunk_timestamps`, `isLightOn=0`,
read-back verification, and protected template SHA-256 verification.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_ADAPT, MAP_STUDIO):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    PLANTS,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from dress_nii_offices import OfficePlan  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
BACKUPS_DEFAULT = BACKUPS

FRAME = "framedblocks:framed_collapsible_block"
POST = "framedblocks:framed_post"

# Strict allowed edit BBOX (inclusive)
X0, X1 = -4346, -4136
Z0, Z1 = 2190, 2284
Y_MIN, Y_MAX = 67, 98

YARD_Y = 72  # Ground datum (walk level = 73)

# Original BlockEntities to preserve with 100% intact NBT contents
ORIG_CHEST_POS = (-4292, 73, 2244)
PREV_CHEST_POS = (-4256, 73, 2260)
ORIG_SMOKER_POS = (-4260, 73, 2247)
PREV_SMOKER_POS = (-4270, 73, 2259)
NEW_CHEST_POS = (-4273, 73, 2274)   # Flush against south wall inside Stalker Command & Stash Nook
NEW_SMOKER_POS = (-4270, 73, 2259)  # Flush in front of brick chimney hearth inside Hearth & Mess Kitchen

FACE_TO_INT = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
CORNERS = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE for face="up"

SOIL_BLOCKS = {
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:mud",
    "minecraft:rooted_dirt",
    "minecraft:soul_sand",
    "minecraft:soul_soil",
    "minecraft:clay",
}

TERRAIN_BASE_BLOCKS = SOIL_BLOCKS | {
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:smooth_stone",
}

# Strict ban list enforced on EVERY written block, FramedBlocks camo, AND post-rebuild yard audit
FORBIDDEN_BLOCKS = {
    "minecraft:diamond_block",
    "minecraft:redstone_block",
    "minecraft:blue_terracotta",
    "minecraft:magenta_terracotta",
    "minecraft:light_blue_wool",
    "minecraft:light_gray_wool",
    "minecraft:mycelium",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:barrel",
    "minecraft:chain",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:redstone_lamp",
    "minecraft:jack_o_lantern",
    "minecraft:ochre_froglight",
    "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight",
    "minecraft:light",
    "minecraft:end_rod",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
}

FORBIDDEN_ZCRAFT_IDS = {
    "sfz_cslupai_2",
    "sfz_cslupai_3",
}

ALLOWED_ZCRAFT_IDS = {
    # Perimeter / barriers / fortifications
    "sovitwallbot",
    "sovitwalltop",
    "sfz_tiesiwang",
    "sfz_cstiesiwang",
    "conwallblocker_2",
    "lu_zhang_2",
    "sfz_tieluzhang",
    "sfz_sha_qiang",
    "sfz_xiao_sha_qiang",
    # Stalker camp & living refuge
    "sfz_tiejiachuang",
    "sfz_tiejiachuang_2",
    "sfz_mubanchuang",
    "sfz_chuangdian_2",
    "sfz_bilu_1",
    "sfz_ranhaodetietong",
    "sfz_laoshishouyinji",
    "sfz_shouyinji",
    "sfz_zhuozi_5",
    "sfz_zhuozi_2",
    "sfz_dengzi",
    "sfz_hongsedengzi",
    "sfz_daoxiadehongdengzi",
    "sfz_wenjiangui",
    "sfz_xiaowenjiangui",
    "sfz_baoxiangui",
    "sfz_tiejiazi_1",
    "sfz_tiejiazi_2",
    "tie_gui_2",
    "sfz_dengshanbao",
    "sfz_dengshanbao_2",
    "sfz_lvsebeibao",
    "sfz_dishangguantou_1",
    "sfz_dishangguantou_2",
    "sfz_sanluodebaozhi",
    "sfz_sanluodeshiwu",
    "sfz_dakaideyiliaoxiang",
    "sfz_dishangyiliaobao",
    "sfz_changshafa",
    "sfz_bingxiang",
    # Workshop, locomotive repair & depot equipment
    "gong_zuo_tai_2",
    "sfz_lantugongjutai",
    "sfz_daxinggongjuxiang",
    "sfz_gongjuxiang",
    "sfz_peijianxiang",
    "sfz_duidiepeijianxiang",
    "sfz_fadianji",
    "sfz_dianping",
    "sfz_youtong",
    "you_tong_1",
    "sfz_dishangdeqiyoutong",
    "sfz_dishangmeiqiguan",
    "qi_guan_1",
    "dian_xiang_1",
    "dian_xiang_2",
    "dian_xiang_5",
    "ti_zi_1",
    "di_niu_1",
    # Freight, cargo crates, rail yard stacks
    "sfz_mutouxiangzi",
    "sfz_muxiang",
    "sfz_zhixiang",
    "sfz_zhixiangdui",
    "sfz_cangkuxiangzi",
    "wu_zi_xiang_1",
    "wu_zi_xiang_3",
    "wu_zi_xiang_7",
    "sfz_wuqimuxiang",
    "sfz_csdanyaoxiang",
    "sfz_diancangbandui",
    "sfz_diancangbandui_2",
    "mu_tuo_1",
    "shui_ni_dai_1",
    "jian_zhu_1",
    "sfz_gangguandui",
    "sfz_gangjingdui",
    "sfz_mubandui",
    "sfz_shuiniguan",
    "sfz_luntai_2",
    "sfz_zawudui",
    # Floor trash, rubble & industrial debris
    "sfz_laji",
    "sfz_laji_3",
    "sfz_laji_4",
    "sfz_laji_5",
    "sfz_lajidai",
    "sfz_shuipinglaji",
    "sfz_lajitong",
    "sfz_dishangsanluodezhuantou",
    "sfz_dishangsanluodemuban",
    "sfz_changcao",
}

# Artificial & legacy blocks to wipe cleanly inside the Depot BBOX
LEGACY_ARTIFICIAL_BLOCKS = {
    "minecraft:bricks",
    "minecraft:brick_slab",
    "minecraft:brick_stairs",
    "minecraft:brick_wall",
    "minecraft:cracked_stone_bricks",
    "minecraft:stone_bricks",
    "minecraft:stone_brick_slab",
    "minecraft:stone_brick_stairs",
    "minecraft:smooth_stone_slab",
    "minecraft:cobblestone_slab",
    "minecraft:cobblestone_stairs",
    "minecraft:nether_bricks",
    "minecraft:nether_brick_slab",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_brick_fence",
    "minecraft:netherrack",
    "minecraft:nether_quartz_ore",
    "minecraft:quartz_block",
    "minecraft:quartz_pillar",
    "minecraft:chiseled_quartz_block",
    "minecraft:gray_wool",
    "minecraft:brown_wool",
    "minecraft:green_wool",
    "minecraft:lime_wool",
    "minecraft:cyan_wool",
    "minecraft:blue_wool",
    "minecraft:black_wool",
    "minecraft:white_wool",
    "minecraft:red_wool",
    "minecraft:orange_wool",
    "minecraft:yellow_wool",
    "minecraft:black_concrete",
    "minecraft:gray_concrete",
    "minecraft:light_gray_concrete",
    "minecraft:cyan_concrete",
    "minecraft:orange_concrete",
    "minecraft:white_concrete",
    "minecraft:terracotta",
    "minecraft:brown_terracotta",
    "minecraft:cyan_terracotta",
    "minecraft:yellow_terracotta",
    "minecraft:light_blue_terracotta",
    "minecraft:black_terracotta",
    "minecraft:white_terracotta",
    "minecraft:light_gray_terracotta",
    "minecraft:gray_terracotta",
    "minecraft:orange_glazed_terracotta",
    "minecraft:light_gray_glazed_terracotta",
    "minecraft:white_glazed_terracotta",
    "minecraft:iron_block",
    "minecraft:iron_bars",
    "minecraft:iron_trapdoor",
    "minecraft:iron_door",
    "minecraft:oak_trapdoor",
    "minecraft:oak_door",
    "minecraft:spruce_trapdoor",
    "minecraft:spruce_door",
    "minecraft:spruce_planks",
    "minecraft:spruce_slab",
    "minecraft:spruce_stairs",
    "minecraft:spruce_wood",
    "minecraft:oak_planks",
    "minecraft:oak_slab",
    "minecraft:oak_stairs",
    "minecraft:oak_fence",
    "minecraft:oak_log",
    "minecraft:birch_log",
    "minecraft:spruce_log",
    "minecraft:dark_oak_planks",
    "minecraft:glass",
    "minecraft:glass_pane",
    "minecraft:gray_stained_glass",
    "minecraft:gray_stained_glass_pane",
    "minecraft:black_stained_glass",
    "minecraft:detector_rail",
    "minecraft:powered_rail",
    "minecraft:rail",
    "minecraft:activator_rail",
    "minecraft:ladder",
    "minecraft:grindstone",
    "minecraft:anvil",
    "minecraft:chipped_anvil",
    "minecraft:damaged_anvil",
    "minecraft:hopper",
    "minecraft:cauldron",
    "minecraft:crafting_table",
    "minecraft:furnace",
    "minecraft:blast_furnace",
    "minecraft:smoker",
    "minecraft:trapped_chest",
    "minecraft:chest",
    "minecraft:redstone_ore",
    "minecraft:emerald_ore",
    "minecraft:emerald_block",
    "minecraft:coal_ore",
    "minecraft:gold_ore",
    "minecraft:lapis_ore",
    "minecraft:sponge",
    "minecraft:cobweb",
    "minecraft:andesite_wall",
    "minecraft:cobblestone_wall",
    "minecraft:dropper",
    "minecraft:dispenser",
    "minecraft:hay_block",
    "raidpack:bunker_cable",
    "framedblocks:framed_slope",
    "framedblocks:framed_corner_slope",
    "framedblocks:framed_post",
    "framedblocks:framed_slab",
    "framedblocks:framed_stairs",
    "framedblocks:framed_panel",
}

PASSABLE_RAILS = {
    "minecraft:detector_rail",
    "minecraft:powered_rail",
    "minecraft:rail",
    "minecraft:activator_rail",
}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1442695041) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    h ^= h >> 16
    return (h & 0xFFFFFF) / float(0x1000000)


def value_noise(x: float, z: float, salt: int = 0) -> float:
    ix, iz = math.floor(x), math.floor(z)
    fx, fz = x - ix, z - iz
    ux = fx * fx * (3.0 - 2.0 * fx)
    uz = fz * fz * (3.0 - 2.0 * fz)
    a = det_hash(ix, iz, salt)
    b = det_hash(ix + 1, iz, salt)
    c = det_hash(ix, iz + 1, salt)
    d = det_hash(ix + 1, iz + 1, salt)
    return (a * (1.0 - ux) + b * ux) * (1.0 - uz) + (c * (1.0 - ux) + d * ux) * uz


def fbm(x: float, z: float, salt: int = 0) -> float:
    return (
        0.55 * value_noise(x * 0.09, z * 0.09, salt)
        + 0.30 * value_noise(x * 0.21, z * 0.21, salt + 17)
        + 0.15 * value_noise(x * 0.45, z * 0.45, salt + 53)
    )


def ensure_minecraft_closed():
    ps = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(ps), "-CheckOnly"],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"Minecraft appears to be running:\n{proc.stdout}\n{proc.stderr}")


def pack_offsets_from_depths(depths: tuple[int, int, int, int]) -> int:
    assert len(depths) == 4 and all(0 <= d <= 16 for d in depths) and max(depths) > 0
    return sum((16 - d) << (5 * i) for i, d in enumerate(depths))


def make_framed_post_be(x: int, y: int, z: int, material: str) -> dict:
    full = material if ":" in material else "minecraft:" + material
    assert full not in FORBIDDEN_BLOCKS, f"Forbidden framed_post camo: {full}"
    return {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, {"Name": (8, full)})}),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def in_depot_basin(x: float, z: float) -> bool:
    """Main flat industrial depot & railyard basin (leveled cleanly to Y=72)."""
    if -4346.0 <= x <= -4340.0 and 2223.0 <= z <= 2235.0:
        return True  # Seamless West rail corridor all the way to X=-4346!
    if -4306.0 <= x <= -4250.0 and 2274.0 <= z <= 2283.0:
        return True  # Flat South Depot entrance plaza facing svalka_poi_hangar!
    if -4146.0 <= x <= -4137.0 and 2240.0 <= z <= 2260.0:
        return True  # Flat East Railyard entry road!
    if -4200.0 <= x <= -4182.0 and 2276.0 <= z <= 2283.0:
        return True  # Flat South-East vehicle/pedestrian gate approach!
    return -4345.0 <= x <= -4140.0 and 2194.0 <= z <= 2278.0


def in_blend_ring(x: int, z: int) -> bool:
    """Editable terrain region inside strict BBOX, preserving Z=2190, Z=2284, X=-4136 seam cells."""
    if x == X0 and 2224 <= z <= 2234:
        return True  # West rail approach flush at X=-4346
    return (X0 + 1 <= x <= X1 - 1) and (Z0 + 1 <= z <= Z1 - 1)


class SvalkaDepotPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.cables_placed: list[tuple[int, int, int, str]] = []
        self.rolling_stock_log: list[dict] = []
        self.buildings_log: list[dict] = []

        self.shapes = OfficePlan(view).shapes
        self.be_template = self._find_be_template()

        # Snapshot the two original BlockEntities BEFORE any clearing (100% idempotent)!
        self.found_chest_pos, self.orig_chest_block, self.orig_chest_be = self._capture_preserved_be(
            [ORIG_CHEST_POS, PREV_CHEST_POS, NEW_CHEST_POS], "minecraft:trapped_chest"
        )
        self.found_smoker_pos, self.orig_smoker_block, self.orig_smoker_be = self._capture_preserved_be(
            [ORIG_SMOKER_POS, PREV_SMOKER_POS, NEW_SMOKER_POS], "minecraft:smoker"
        )

        self.base_y: dict[tuple[int, int], int] = {}
        self.base_h16: dict[tuple[int, int], list[int]] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.cell_slope16: dict[tuple[int, int], int] = {}
        self.editable: set[tuple[int, int]] = set()
        self.struct_cols: set[tuple[int, int]] = set()
        self.rail_cols: set[tuple[int, int]] = set()
        self.prop_exempt_cols: set[tuple[int, int]] = set()

        self._scan_existing()

    def _capture_preserved_be(
        self, candidates: list[tuple[int, int, int]], expected_id: str
    ) -> tuple[tuple[int, int, int], dict, dict]:
        # 1. Fast path: check known candidate positions (original, previous relocated, new target)
        for pos in candidates:
            x, y, z = pos
            self.view.root(x, z)
            blk = self.view.block(pos)
            be = self.view.entities.get(pos)
            if get(blk, "Name") == expected_id and be is not None and get(be, "id", "") == expected_id:
                return pos, copy.deepcopy(blk), copy.deepcopy(be)
        # 2. Fallback: scan all loaded chunks inside Depot BBOX for 100% idempotency
        for cx in range(X0, X1 + 1, 16):
            for cz in range(Z0, Z1 + 1, 16):
                self.view.root(cx, cz)
        for pos, be in self.view.entities.items():
            x, y, z = pos
            if X0 <= x <= X1 and Z0 <= z <= Z1 and get(be, "id", "") == expected_id:
                blk = self.view.block(pos)
                if get(blk, "Name") == expected_id:
                    return pos, copy.deepcopy(blk), copy.deepcopy(be)
        raise AssertionError(f"Could not find preserved BE {expected_id} in Depot BBOX (checked {candidates})")

    def _find_be_template(self) -> dict:
        for x in range(X0, X1 + 1, 4):
            for z in range(Z0, Z1 + 1, 4):
                self.view.root(x, z)
                for y in range(68, 95):
                    if get(self.view.block((x, y, z)), "Name") == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(be, "id", "") == FRAME:
                            tmpl = copy.deepcopy(be)
                            tmpl["rot_split_line"] = (1, 0)
                            return tmpl
        raise RuntimeError("Could not find framed_collapsible_block BlockEntity template in BBOX")

    def _scan_existing(self):
        for x in range(X0 - 2, X1 + 3):
            for z in range(Z0 - 2, Z1 + 3):
                self.view.root(x, z)
                gy = YARD_Y
                ch = [16 * (YARD_Y + 1)] * 4
                for y in range(96, 66, -1):
                    b = self.view.block((x, y, z))
                    n = get(b, "Name")
                    if n in AIR or n in PLANTS or n.startswith("zcraft_decorations:") or n.endswith("_leaves"):
                        continue
                    if n in LEGACY_ARTIFICIAL_BLOCKS or n in FORBIDDEN_BLOCKS:
                        continue
                    if n == FRAME:
                        be = self.view.entities.get((x, y, z), {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo not in TERRAIN_BASE_BLOCKS:
                            continue
                        gy = y
                        if get(be, "face", 1) == 1 and "offsets" in be:
                            off = get(be, "offsets", 0)
                            ch = [16 * (y + 1) - ((off >> (5 * ci)) & 31) for ci in range(4)]
                        else:
                            ch = [16 * (y + 1)] * 4
                        break
                    if n in TERRAIN_BASE_BLOCKS:
                        gy = y
                        ch = [16 * (y + 1)] * 4
                        break
                self.base_y[(x, z)] = gy
                self.base_h16[(x, z)] = ch

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1 and Y_MIN <= y <= Y_MAX, f"Edit out of strict BBOX: {pos}"
        bn = get(block, "Name")
        assert bn not in FORBIDDEN_BLOCKS, f"Forbidden block {bn} at {pos}"
        assert not (bn.startswith("minecraft:") and "sign" in bn), f"Forbidden vanilla sign {bn} at {pos}"
        if (bn.endswith("_log") or bn.endswith("_wood")) and bn != "minecraft:spruce_wood":
            raise AssertionError(f"Non-spruce wood {bn} at {pos}")
        if bn.startswith("zcraft_decorations:"):
            pid = bn.split(":", 1)[1]
            assert pid not in FORBIDDEN_ZCRAFT_IDS, f"Forbidden ZCraft prop {pid} at {pos}"
        if entity is not None and bn in (FRAME, POST):
            camo_n = get(get(get(entity, "camo", {}), "state", {}), "Name", "")
            assert camo_n not in FORBIDDEN_BLOCKS, f"Forbidden FramedBlocks camo {camo_n} at {pos}"
            if (camo_n.endswith("_log") or camo_n.endswith("_wood")) and camo_n != "minecraft:spruce_wood":
                raise AssertionError(f"Non-spruce FramedBlocks camo {camo_n} at {pos}")
        if bn == POST:
            assert entity is not None and get(entity, "id", "") == "framedblocks:framed_tile", (
                f"framed_post MUST use framedblocks:framed_tile BE at {pos}"
            )
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity is not None:
            self.bes[pos] = copy.deepcopy(entity)

    def emit_framed_up(self, x: int, y: int, z: int, offsets: list[int], camo_mat: str):
        assert all(0 <= o <= 16 for o in offsets), f"Bad offsets {offsets} at {(x, y, z)}"
        camo = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
        if all(o == 0 for o in offsets):
            self.put((x, y, z), camo)
            return
        f_state = {
            "Name": (8, FRAME),
            "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
        }
        be = copy.deepcopy(self.be_template)
        be["id"] = (8, FRAME)
        be["x"] = (3, x)
        be["y"] = (3, y)
        be["z"] = (3, z)
        be["face"] = (3, 1)
        be["rot_split_line"] = (1, 0)
        be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
        be["camo"][1]["state"] = (10, camo)
        self.put((x, y, z), f_state, be)

    def emit_framed_part(
        self,
        x: int,
        y: int,
        z: int,
        face: str,
        depths: tuple[int, int, int, int],
        camo_mat: str,
        **camo_props,
    ):
        camo = state(camo_mat, **camo_props)
        if all(d == 16 for d in depths):
            self.put((x, y, z), camo)
            return
        f_state = {
            "Name": (8, FRAME),
            "Properties": (10, {"face": (8, face), "waterlogged": (8, "false")}),
        }
        be = copy.deepcopy(self.be_template)
        be["id"] = (8, FRAME)
        be["x"] = (3, x)
        be["y"] = (3, y)
        be["z"] = (3, z)
        be["face"] = (3, FACE_TO_INT[face])
        be["rot_split_line"] = (1, 0)
        be["offsets"] = (3, pack_offsets_from_depths(depths))
        be["camo"][1]["state"] = (10, camo)
        self.put((x, y, z), f_state, be)

    def emit_post(self, x: int, y: int, z: int, material: str, axis: str = "y"):
        """Strictly valid framed_post using framedblocks:framed_tile BE."""
        self.put(
            (x, y, z),
            state(POST, axis=axis, solid="true", waterlogged="false"),
            make_framed_post_be(x, y, z, material),
        )
        self.features["framed_posts"] += 1

    def place_cable(self, x: int, y: int, z: int, axis: str, mount: str):
        self.put((x, y, z), state("raidpack:bunker_cable", axis=axis, mount=mount))
        self.cables_placed.append((x, y, z, mount))
        self.features["bunker_cables"] += 1

    def _brick(self, x: int, y: int, z: int, salt: int = 503) -> str:
        return "cracked_stone_bricks" if det_hash(x * 7 + y, z * 11 + y, salt) < 0.24 else "bricks"

    def _metal_roof_mat(self, x: int, z: int, salt: int = 811) -> str:
        """Cohesive weathered industrial sheet-metal roof using broad macro fbm streaks (ZERO 1x1 checkerboard!)."""
        n = fbm(x * 0.11, z * 0.11, salt)
        if n > 0.74:
            return "brown_wool"
        if n > 0.56:
            return "nether_bricks"
        if n < 0.24:
            return "gray_wool"
        return "cyan_terracotta"

    # ------------------------------------------------------------------
    # PHASE 1: FULL LEGACY WIPE + SINGLE-LAYER TERRAIN & APRON
    # ------------------------------------------------------------------
    def build_terrain_and_cleanup(self):
        # 1. Eradicate ALL legacy non-natural & forbidden structures across strict BBOX
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                in_inner = Z0 + 1 <= z <= Z1 - 1
                for y in range(69, 98):
                    pos = (x, y, z)
                    n = get(self.view.block(pos), "Name")
                    is_bad = (n in FORBIDDEN_BLOCKS) or (
                        in_inner and (n in LEGACY_ARTIFICIAL_BLOCKS or n.startswith("zcraft_decorations:"))
                    )
                    if not is_bad and in_inner and y >= 73 and (n.endswith("_leaves") or n in PLANTS):
                        is_bad = True
                    if not is_bad and n == FRAME:
                        be = self.view.entities.get(pos, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in FORBIDDEN_BLOCKS or (in_inner and (y >= 73 or camo not in TERRAIN_BASE_BLOCKS)):
                            is_bad = True
                    if is_bad:
                        gy = self.base_y.get((x, z), YARD_Y)
                        if y <= gy:
                            self.put(
                                pos,
                                state("dirt" if y < gy else "grass_block", **({"snowy": "false"} if y == gy else {})),
                            )
                        else:
                            self.put(pos, state("air"))
                        self.features["legacy_blocks_cleared"] += 1

        # 2. Define editable terrain columns
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if in_blend_ring(x, z):
                    self.editable.add((x, z))

        # Clean vertical air clear inside editable basin down below existing ground for 100% single-layer idempotency
        for x, z in self.editable:
            gy = self.base_y.get((x, z), YARD_Y)
            for y in range(max(68, min(gy, YARD_Y) - 2), 98):
                if self.name((x, y, z)) != "minecraft:air":
                    self.put((x, y, z), state("air"))

        # 3. Single-layer shared-vertex 1/16 heightfield solver anchored to exact outer rim
        verts: set[tuple[int, int]] = set()
        for x, z in self.editable:
            for cdx, cdz in CORNERS:
                verts.add((x + cdx, z + cdz))

        def outer_vertex_h16(vx: int, vz: int) -> float:
            vals = []
            for ci, (cdx, cdz) in enumerate(CORNERS):
                cx_i, cz_i = vx - cdx, vz - cdz
                if (cx_i, cz_i) not in self.editable:
                    ch = self.base_h16.get((cx_i, cz_i))
                    if ch is not None:
                        vals.append(float(ch[ci]))
                    else:
                        vals.append(float(16 * (self.base_y.get((cx_i, cz_i), YARD_Y) + 1)))
            return sum(vals) / len(vals) if vals else float(16 * (YARD_Y + 1))

        def local_base_h16(vx: int, vz: int) -> float:
            vals = []
            for ci, (cdx, cdz) in enumerate(CORNERS):
                ch = self.base_h16.get((vx - cdx, vz - cdz))
                if ch is not None:
                    vals.append(float(ch[ci]))
            return sum(vals) / len(vals) if vals else float(16 * (YARD_Y + 1))

        v_fixed: dict[tuple[int, int], float] = {}
        v_target: dict[tuple[int, int], float] = {}
        basin_h16 = float(16 * (YARD_Y + 1))

        for vx, vz in verts:
            touches_outer = any((vx - cdx, vz - cdz) not in self.editable for cdx, cdz in CORNERS)
            if in_depot_basin(float(vx), float(vz)):
                v_fixed[(vx, vz)] = basin_h16
                v_target[(vx, vz)] = basin_h16
            elif touches_outer:
                h = outer_vertex_h16(vx, vz)
                v_fixed[(vx, vz)] = h
                v_target[(vx, vz)] = h
            else:
                v_target[(vx, vz)] = local_base_h16(vx, vz)

        free_v = sorted(v for v in v_target if v not in v_fixed)
        for _ in range(28):
            nxt = dict(v_target)
            for vx, vz in free_v:
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in (
                    (1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                    (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0),
                ):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        s_num += w * v_target[nv]
                        s_den += w
                nxt[(vx, vz)] = 0.60 * (s_num / max(s_den, 1e-6)) + 0.40 * v_target[(vx, vz)]
            v_target = nxt

        for _ in range(36):
            changed = False
            for vx, vz in free_v:
                h = v_target[(vx, vz)]
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        nh = v_target[nv]
                        if h > nh + 8.0:
                            h = nh + 8.0
                            changed = True
                        elif h < nh - 8.0:
                            h = nh - 8.0
                            changed = True
                v_target[(vx, vz)] = h
            if not changed:
                break

        v_int = {v: int(round(h)) for v, h in v_target.items()}

        # 4. Materialize single-layer terrain + organic weathered Soviet concrete/gravel railyard apron
        for x, z in sorted(self.editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in CORNERS]
            hi_h, lo_h = max(hs), min(hs)
            top_y = (hi_h - 1) // 16
            if lo_h < 16 * top_y:
                err_up = sum(max(0, 16 * top_y - h) for h in hs)
                err_dn = sum(max(0, h - 16 * top_y) for h in hs)
                if err_dn < err_up and top_y > 68:
                    top_y -= 1
                    hs = [min(16 * (top_y + 1), max(16 * top_y, h)) for h in hs]
                else:
                    hs = [max(16 * top_y, min(16 * (top_y + 1), h)) for h in hs]
            offsets = [16 * (top_y + 1) - h for h in hs]
            if all(o == 16 for o in offsets):
                top_y -= 1
                offsets = [0, 0, 0, 0]

            slope_16 = max(hs) - min(hs)
            self.final_y[(x, z)] = top_y
            self.cell_slope16[(x, z)] = slope_16

            for fy in range(68, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else "dirt"))

            in_basin = in_depot_basin(x + 0.5, z + 0.5)
            n_macro = fbm(x * 0.14, z * 0.14, 131)
            n_oil = fbm(x * 0.23, z * 0.23, 277)
            n_patch = fbm(x * 0.06, z * 0.06, 421)

            if in_basin:
                near_fence = (x <= -4341) or (x >= -4143) or (z <= 2197) or (z >= 2275)
                if -4304 <= x <= -4252 and 2274 <= z <= 2283:
                    # South entrance concrete & cracked asphalt apron toward svalka_poi_hangar
                    mat = "cobblestone" if n_macro < 0.30 else ("andesite" if n_macro < 0.65 else "stone")
                elif -4146 <= x <= -4137 and 2240 <= z <= 2260:
                    # East haul entry road
                    mat = "andesite" if n_macro < 0.45 else ("cobblestone" if n_macro < 0.78 else "gravel")
                elif -4200 <= x <= -4182 and 2276 <= z <= 2283:
                    # South-East gate vehicle track
                    mat = "cobblestone" if n_macro < 0.42 else ("gravel" if n_macro < 0.76 else "andesite")
                elif near_fence and not (-4305 <= x <= -4251 and z >= 2274) and not (2224 <= z <= 2234 and x <= -4340):
                    # Overgrown dirt/grass/gravel verge hugging all 4 PO-2 fence bases
                    mat = "grass_block" if n_macro > 0.56 else ("coarse_dirt" if n_macro > 0.24 else "podzol")
                elif -4342 <= x <= -4318 and 2258 <= z <= 2273:
                    # SW gravel cargo staging pad
                    mat = "gravel" if n_macro < 0.62 else ("cobblestone" if n_macro < 0.84 else "coarse_dirt")
                elif -4174 <= x <= -4148 and 2254 <= z <= 2272:
                    # Diesel fueling compound stained concrete pad
                    mat = "clay" if n_oil > 0.58 else ("andesite" if n_macro < 0.55 else "cobblestone")
                elif x <= -4317 and (z <= 2204 or z >= 2252):
                    mat = "grass_block" if n_patch > 0.64 else ("coarse_dirt" if n_macro < 0.5 else "gravel")
                elif n_oil > 0.70:
                    mat = "clay"
                elif n_patch < 0.28:
                    mat = "gravel" if n_macro < 0.58 else "coarse_dirt"
                elif n_patch < 0.58:
                    mat = "andesite" if n_macro < 0.68 else "cobblestone"
                elif n_patch < 0.84:
                    mat = "stone" if n_macro < 0.76 else "andesite"
                else:
                    mat = "smooth_stone" if n_macro < 0.72 else "stone"
            else:
                if slope_16 >= 7 and n_macro < 0.55:
                    mat = "gravel" if n_oil < 0.5 else "coarse_dirt"
                elif n_macro < 0.25:
                    mat = "coarse_dirt"
                else:
                    mat = "grass_block"

            if in_basin and all(o == 0 for o in offsets):
                self.put((x, top_y, z), state(mat))
            else:
                self.emit_framed_up(x, top_y, z, offsets, mat)

        self.features["editable_terrain_cols"] = len(self.editable)

    # ------------------------------------------------------------------
    # PHASE 2: TWIN BROAD-GAUGE RAILWAY TRACKS & EAST RAIL BUFFER STOPS
    # ------------------------------------------------------------------
    def build_railway_tracks_and_buffers(self):
        """Seamless twin broad-gauge tracks (`Z=2226..2228` Track 1, `Z=2230..2232` Track 2)
        matching `X=-4347` verbatim (`detector_rail`/`powered_rail` on `Y=72` gravel ballast),
        running straight through the Depot Hall out to heavy East Railyard Buffer Stops (`X=-4153..-4150`).
        """
        y0 = YARD_Y  # 72
        for x in range(X0, -4152):
            in_hall = -4316 <= x <= -4224
            for z in range(2224, 2235):
                self.final_y[(x, z)] = y0
                if z in (2226, 2227, 2228, 2230, 2231, 2232):
                    self.rail_cols.add((x, z))
                if not in_hall:
                    if 2225 <= z <= 2233:
                        bmat = "gravel" if det_hash(x, z, 307) < 0.78 else "cobblestone"
                        self.put((x, y0, z), state(bmat))
                    else:
                        self.put((x, y0, z), state("cobblestone" if (x + z) % 3 == 0 else "coarse_dirt"))
                else:
                    # Inside hall: smooth weathered concrete railbed
                    self.put((x, y0, z), state("smooth_stone" if z in (2225, 2229, 2233) else "andesite"))

            # Twin rails at Y=73 matching X=-4347 exact blockstates!
            for rz in (2226, 2228, 2230, 2232):
                self.put((x, y0 + 1, rz), state("detector_rail", shape="east_west", powered="false", waterlogged="false"))
            for cz in (2227, 2231):
                self.put((x, y0 + 1, cz), state("powered_rail", shape="east_west", powered="false", waterlogged="false"))

        # Heavy Concrete & Steel Rail Buffer Stops (`Тупики`) at East End (`X=-4153..-4150`)
        for track_zs in ((2226, 2227, 2228), (2230, 2231, 2232)):
            for x in range(-4153, -4149):
                for z in track_zs:
                    self.put((x, y0, z), state("stone_bricks"))
                    self.final_y[(x, z)] = y0
                    self.struct_cols.add((x, z))
            # Vertical timber/steel bumper crossbar with yellow-black hazard stripe (`X=-4153, Y=74`)
            for z in track_zs:
                self.put((-4153, y0 + 1, z), state("black_concrete" if z != track_zs[1] else "stone_bricks"))
                self.put((-4153, y0 + 2, z), state("emerald_ore"))
                # Angled back-brace steel struts anchored solidly into concrete sleeper block (`X=-4152..-4150`)
                if z in (track_zs[0], track_zs[2]):
                    self.put((-4152, y0 + 1, z), state("black_concrete"))
                    self.emit_framed_part(-4152, y0 + 2, z, "up", (14, 14, 7, 7), "terracotta")
                    self.emit_framed_part(-4151, y0 + 1, z, "up", (14, 14, 6, 6), "black_concrete")
                    self.put((-4150, y0 + 1, z), state("stone_bricks"))
                else:
                    self.put((-4152, y0 + 1, z), state("andesite"))
                    self.put((-4151, y0 + 1, z), state("cobblestone"))
                    self.put((-4150, y0 + 1, z), state("gravel"))
        self.features["rail_buffer_stops"] = 2

    # ------------------------------------------------------------------
    # PHASE 3: MONUMENTAL ARCHED LOCOMOTIVE DEPOT HALL (X[-4316..-4224], Z[2206..2254])
    # ------------------------------------------------------------------
    def build_depot_hall(self):
        hx0, hx1 = -4316, -4224
        hz0, hz1 = 2206, 2254
        y0 = YARD_Y  # 72
        z_mid = 2230.0
        half_w = 24.0

        # 1. Floor Slab (`Y=72`) & Deep Walk-In Concrete Locomotive Inspection Pits (`Y=69..72`)
        for x in range(hx0, hx1 + 1):
            for z in range(hz0, hz1 + 1):
                self.struct_cols.add((x, z))
                if not (2225 <= z <= 2233):
                    oil = fbm(x * 0.22, z * 0.22, 601)
                    fmat = "clay" if oil > 0.66 else ("smooth_stone" if (x + z) % 3 != 0 else "stone")
                    self.put((x, y0, z), state(fmat))
                    self.final_y[(x, z)] = y0
                    if hx0 + 1 <= x <= hx1 - 1 and hz0 + 1 <= z <= hz1 - 1:
                        self.prop_exempt_cols.add((x, z))

        # Two Deep Walk-In Concrete Inspection Pits (`X[-4302..-4264]`, Track 1 `Z=2227` & Track 2 `Z=2231`)
        pit_x0, pit_x1 = -4302, -4264
        for pit_z in (2227, 2231):
            for x in range(pit_x0, pit_x1 + 1):
                # Pit foundation & side curbs (`pit_z - 1`, `pit_z + 1` carry rails cleanly at Y=73!)
                for cz in (pit_z - 1, pit_z + 1):
                    self.put((x, 69, cz), state("stone"))
                    self.put((x, 70, cz), state("stone_bricks"))
                    self.put((x, 71, cz), state("stone_bricks"))
                    self.put((x, 72, cz), state("emerald_ore" if x % 4 == 0 else "smooth_stone"))
                    self.put((x, 73, cz), state("detector_rail", shape="east_west", powered="false", waterlogged="false"))
                # Open recessed pit channel (`Y=69` solid floor, walk `Y=70`, clear `Y=70..73`!)
                self.put((x, 68, pit_z), state("stone"))
                self.put((x, 69, pit_z), state("orange_concrete" if x % 3 == 0 else "andesite"))
                for py in (70, 71, 72, 73):
                    self.put((x, py, pit_z), state("air"))

            # Concrete access staircases at BOTH ends of each pit (3 steps rising Y=70 -> 71 -> 72 -> 73 floor!)
            # West stairs: X=-4302 (Y=72), X=-4301 (Y=71), X=-4300 (Y=70)
            for i, (sx, sy) in enumerate(((-4302, 72), (-4301, 71), (-4300, 70))):
                self.put((sx, sy, pit_z), state("stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false"))
                for fy in range(69, sy):
                    self.put((sx, fy, pit_z), state("stone_bricks"))
            # East stairs: X=-4264 (Y=72), X=-4265 (Y=71), X=-4266 (Y=70)
            for i, (sx, sy) in enumerate(((-4264, 72), (-4265, 71), (-4266, 70))):
                self.put((sx, sy, pit_z), state("stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false"))
                for fy in range(69, sy):
                    self.put((sx, fy, pit_z), state("stone_bricks"))

        self.features["inspection_pits"] = 2

        # 2. North & South Long Facade Walls (`Z=2206`, `Z=2254`, `Y=73..83`) with Brick Pilasters & Arched Windows
        pier_xs = set(range(hx0, hx1 + 1, 8)) | {hx1}
        for side_z in (hz0, hz1):
            is_south = side_z == hz1
            out_dz = 1 if is_south else -1
            for x in range(hx0, hx1 + 1):
                is_corner = x in (hx0, hx0 + 1, hx1 - 1, hx1)
                is_pier = x in pier_xs
                # South wall doorways into attached Repair Workshop & Stalker Refuge
                in_ws_door = is_south and (-4294 <= x <= -4291)
                in_camp_door = is_south and (-4266 <= x <= -4264)
                # North tactical breach/side service door into North Yard
                in_n_door = (not is_south) and (-4272 <= x <= -4269)
                # Annex roof abutment hides lower south windows behind X[-4306..-4250]
                in_annex = is_south and (-4306 <= x <= -4250)

                local_x = (x - hx0) % 8  # 0=pier, 1..7=bay, 2..6=window opening
                in_win = (2 <= local_x <= 6) and (not is_corner)

                for y in range(73, 84):
                    if in_ws_door and y <= 76:
                        self.put((x, y, side_z), state("air"))
                        continue
                    if in_ws_door and y == 77:
                        self.put((x, y, side_z), state("black_concrete"))
                        continue
                    if (in_camp_door or in_n_door) and y <= 75:
                        self.put((x, y, side_z), state("air"))
                        continue
                    if (in_camp_door or in_n_door) and y == 76:
                        self.put((x, y, side_z), state("black_concrete"))
                        continue

                    if is_corner:
                        # Massive battered Soviet concrete corner piers (concept art!)
                        cmat = "emerald_ore" if (y in (74, 75) and x in (hx0, hx1)) else ("gray_wool" if y <= 75 else "quartz_block")
                        self.put((x, y, side_z), state(cmat))
                        self.put((x, y, side_z + out_dz), state("andesite" if y <= 74 else "gray_wool"))
                        self.struct_cols.add((x, side_z + out_dz))
                    elif is_pier:
                        pmat = "andesite" if y <= 74 else self._brick(x, y, side_z)
                        self.put((x, y, side_z), state(pmat))
                        # Exterior brick pilaster relief (`out_dz`)
                        if not in_annex or y >= 80:
                            self.put((x, y, side_z + out_dz), state("andesite" if y <= 74 else self._brick(x, y, side_z, 509)))
                            self.struct_cols.add((x, side_z + out_dz))
                    else:
                        if y <= 74:
                            self.put((x, y, side_z), state("andesite" if y == 73 else "black_terracotta"))
                        elif y == 75:
                            self.put((x, y, side_z), state("gray_wool" if not in_annex else self._brick(x, y, side_z)))
                        elif y == 83:
                            # Continuous concrete eaves cornice beam
                            self.put((x, y, side_z), state("quartz_block"))
                        elif in_win and ((not in_annex and 76 <= y <= 81) or (in_annex and 80 <= y <= 81)):
                            # Tall arched industrial factory windows (rounded corners at y=81, local_x in (2,6))
                            if y == 81 and local_x in (2, 6):
                                self.put((x, y, side_z), state(self._brick(x, y, side_z)))
                            else:
                                is_mullion = (local_x == 4) or (y == 79)
                                broken = det_hash(x * 3 + y, side_z, 613) < 0.16
                                if is_mullion:
                                    self.put((x, y, side_z), state("iron_bars", waterlogged="false"))
                                elif broken:
                                    self.put((x, y, side_z), state("air"))
                                else:
                                    self.put((x, y, side_z), state("gray_stained_glass"))
                        else:
                            self.put((x, y, side_z), state(self._brick(x, y, side_z)))

        # 3. Parabolic Barrel-Vault Corrugated Steel Roof (`Y=83..90.5`), Roof Breach + 6-Connected Trusses & Clerestory Monitor (`Y=90..95`)
        def vault_y(zf: float) -> float:
            u = (zf - z_mid) / half_w  # -1..+1
            return 83.2 + 7.4 * max(0.0, 1.0 - u * u)

        # Clerestory monitor span: X[-4304..-4236], Z[2225..2235]
        mon_x0, mon_x1 = -4304, -4236
        mon_z0, mon_z1 = 2225, 2235
        # Localized weathered SW roof breach exposing strictly 6-connected steel truss ribs!
        breach_cx, breach_cz = -4284.0, 2241.0

        def in_roof_breach(x: int, z: int) -> bool:
            d = math.hypot((x - breach_cx) / 7.5, (z - breach_cz) / 5.2)
            jitter = 0.16 * (value_noise(x * 0.45, z * 0.45, 751) - 0.5)
            return (d + jitter) < 1.0 and (2236 <= z <= 2249) and (-4293 <= x <= -4275)

        # Continuous interior steel arch truss ribs every 8 blocks (`pier_xs`) + longitudinal purlins inside breach
        for x in range(hx0, hx1 + 1):
            is_end_gable = x in (hx0, hx1)
            is_truss_x = x in pier_xs
            if is_end_gable:
                continue  # Gables built in step 4

            for z in range(hz0, hz1 + 1):
                # Inside clerestory monitor opening -> roof stops at mon_z0 / mon_z1!
                in_mon_opening = (mon_x0 + 1 <= x <= mon_x1 - 1) and (mon_z0 + 1 <= z <= mon_z1 - 1)
                y_n = vault_y(float(z))
                y_s = vault_y(float(z + 1))
                by = int(math.floor(0.5 * (y_n + y_s)))

                if not in_mon_opening:
                    breached = in_roof_breach(x, z)
                    if not breached:
                        dn = max(2, min(16, int(round((y_n - by) * 16))))
                        ds = max(2, min(16, int(round((y_s - by) * 16))))
                        rmat = self._metal_roof_mat(x, z, 811)
                        self.emit_framed_part(x, by, z, "up", (dn, ds, ds, dn), rmat)
                        # Solid underside back-fill when vault steps up by 1 so zero diagonal light slits appear!
                        prev_by = int(math.floor(0.5 * (vault_y(float(z - 1)) + y_n)))
                        if z > hz0 and abs(by - prev_by) >= 1:
                            low_y = min(by, prev_by)
                            if not in_roof_breach(x, z - 1):
                                self.put((x, low_y, z if by > prev_by else z - 1), state("cyan_terracotta"))
                    else:
                        # Inside localized roof breach: strictly 6-connected dark steel truss ribs & purlins!
                        if is_truss_x or x in (-4288, -4280) or z in (2238, 2241, 2244):
                            self.put((x, by, z), state("black_concrete"))
                            # Ensure 6-connected vertical step whenever `by` changes along Z!
                            prev_by = int(math.floor(0.5 * (vault_y(float(z - 1)) + y_n)))
                            if prev_by != by:
                                self.put((x, prev_by, z), state("black_concrete"))

                # Structural steel arch truss ribs under intact roof at every pier bay (`pier_xs`)
                if is_truss_x and (hz0 + 1 <= z <= hz1 - 1):
                    rib_y = by - 1
                    if not in_mon_opening and rib_y >= 83:
                        self.put((x, rib_y, z), state("black_concrete"))
                        if z % 4 == 0 and rib_y > 84:
                            self.emit_post(x, rib_y - 1, z, "black_concrete", axis="y")
                    # Horizontal lower truss tie-chord at Y=88 across the upper vault (`Z=2216..2244`)
                    if 2216 <= z <= 2244:
                        if z % 2 == 0 or z in (2216, 2244):
                            self.put((x, 88, z), state("black_concrete"))
                        else:
                            self.emit_post(x, 88, z, "black_concrete", axis="z")
                        # Vertical web posts connecting Y=88 tie-chord up into vault/monitor frame
                        if z in (2218, 2222, 2225, 2235, 2238, 2242):
                            top_web = 90 if z in (2225, 2235) else max(89, rib_y)
                            for wy in range(89, top_web):
                                self.emit_post(x, wy, z, "black_concrete", axis="y")

        # Glazed Clerestory Skylight Monitor (`X[-4304..-4236], Z[2225..2235], Y[90..95]`)
        for x in range(mon_x0, mon_x1 + 1):
            is_end = x in (mon_x0, mon_x1)
            is_post_x = (x - mon_x0) % 4 == 0
            for z in range(mon_z0, mon_z1 + 1):
                is_side = z in (mon_z0, mon_z1)
                # Anchor base curb cleanly into vault at Y=90
                if is_end or is_side:
                    self.put((x, 90, z), state("black_concrete"))
                    self.put((x, 91, z), state("cyan_terracotta" if is_end else "nether_bricks"))
                    for my in (92, 93):
                        if is_end:
                            self.put((x, my, z), state("nether_bricks" if z % 2 == 0 else "cyan_terracotta"))
                        elif is_post_x:
                            self.put((x, my, z), state("black_concrete"))
                        else:
                            broken = det_hash(x * 5 + my, z, 829) < 0.24
                            if broken:
                                self.put((x, my, z), state("air"))
                            else:
                                self.put((x, my, z), state("gray_stained_glass"))
                    self.put((x, 94, z), state("black_concrete"))
                else:
                    # Open interior clerestory lightwell!
                    for my in (90, 91, 92, 93):
                        self.put((x, my, z), state("air"))

                # Pitched FramedBlocks corrugated skylight monitor roof (`Y=94..95`)
                roof_h_n = 95.8 - 0.28 * abs(z - z_mid)
                roof_h_s = 95.8 - 0.28 * abs((z + 1) - z_mid)
                ry = int(math.floor(0.5 * (roof_h_n + roof_h_s)))
                dn = max(2, min(16, int(round((roof_h_n - ry) * 16))))
                ds = max(2, min(16, int(round((roof_h_s - ry) * 16))))
                mmat = self._metal_roof_mat(x, z, 839)
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), mmat)

        # 4. West (`X=-4316`) & East (`X=-4224`) Monumental Gable Facades, Twin Arched Railway Portals & Swung-Open Steel Doors
        # Portal clear opening: Z=2224..2234 (11 blocks wide, Y=73..83), flanked by hazard jambs at Z=2223 & Z=2235!
        for gx in (hx0, hx1):
            is_west = gx == hx0
            out_dx = -1 if is_west else 1
            for z in range(hz0 + 1, hz1):
                top_f = vault_y(z + 0.5)
                top_y = int(math.floor(top_f))
                # Twin-track monumental portal arch profile (`Z=2223..2235`)
                in_portal_span = 2224 <= z <= 2234
                is_portal_jamb = z in (2223, 2235)
                is_portal_pier = z in (2221, 2222, 2236, 2237)
                # Gentle arched portal top: Y=82 at edges (2224,2234), rising to Y=83 across 2226..2232
                dz_p = abs(z - 2229)
                portal_h = 83 if dz_p <= 3 else (82 if dz_p <= 4 else 81)
                # Twin arched lunette transom windows high in the gable (`Y=85..88`, Z=2216..2222 and Z=2238..2244)
                in_lunette = (2216 <= z <= 2222) or (2238 <= z <= 2244)

                for y in range(73, top_y + 1):
                    if in_portal_span and y <= portal_h:
                        # Subtle central arch divider stub at Z=2229, Y=82..83 (pure architectural accent, high above trains!)
                        if z == 2229 and y >= 82:
                            self.put((gx, y, z), state("black_concrete"))
                        else:
                            self.put((gx, y, z), state("air"))
                        continue
                    if in_portal_span and y == portal_h + 1:
                        # Heavy steel-and-concrete arched portal lintel
                        self.put((gx, y, z), state("black_concrete"))
                        self.put((gx + out_dx, y, z), state("gray_wool"))
                        continue
                    if is_portal_jamb and y <= 82:
                        self.put((gx, y, z), state("emerald_ore" if y % 2 == 0 else "black_concrete"))
                        self.put((gx + out_dx, y, z), state("black_concrete"))
                        self.struct_cols.add((gx + out_dx, z))
                        continue
                    if is_portal_pier and y <= 84:
                        pmat = "andesite" if y <= 75 else "gray_wool"
                        self.put((gx, y, z), state(pmat))
                        if y <= 83:
                            self.put((gx + out_dx, y, z), state("andesite" if y <= 75 else "quartz_block"))
                            self.struct_cols.add((gx + out_dx, z))
                        continue

                    # Upper gable wall & lunette windows
                    if in_lunette and 85 <= y <= min(87, top_y - 1):
                        if y == 87 and z in (2216, 2222, 2238, 2244):
                            self.put((gx, y, z), state("gray_wool"))
                        elif z in (2219, 2241):
                            self.put((gx, y, z), state("iron_bars", waterlogged="false"))
                        elif det_hash(gx + y * 3, z, 677) < 0.22:
                            self.put((gx, y, z), state("air"))
                        else:
                            self.put((gx, y, z), state("gray_stained_glass"))
                    elif y <= 74:
                        self.put((gx, y, z), state("andesite" if y == 73 else "black_terracotta"))
                    elif y <= 82:
                        # Flanking side arched windows on outer bays (Z=2210..2215 & Z=2245..2250)
                        in_side_win = (2211 <= z <= 2215 or 2245 <= z <= 2249) and 76 <= y <= 80
                        if in_side_win:
                            if z in (2213, 2247):
                                self.put((gx, y, z), state("iron_bars", waterlogged="false"))
                            elif det_hash(gx + y, z, 683) < 0.20:
                                self.put((gx, y, z), state("air"))
                            else:
                                self.put((gx, y, z), state("gray_stained_glass"))
                        else:
                            self.put((gx, y, z), state(self._brick(gx, y, z)))
                    else:
                        # Concrete parabolic gable face (`gray_wool` / `quartz_block`) matching concept art!
                        self.put((gx, y, z), state("quartz_block" if y >= top_y - 1 else "gray_wool"))

                # Smooth FramedBlocks parabolic gable parapet coping along exact roof curve!
                y_n = vault_y(float(z))
                y_s = vault_y(float(z + 1))
                cy = int(math.floor(0.5 * (y_n + y_s)))
                dn = max(4, min(16, int(round((y_n - cy) * 16)) + 3))
                ds = max(4, min(16, int(round((y_s - cy) * 16)) + 3))
                if cy + 1 <= Y_MAX:
                    self.emit_framed_part(gx, cy, z, "up", (dn, ds, ds, dn), "gray_wool")

            # Massive Swung-Open Rusted Steel Hangar Doors flanking West & East portals (`Z=2223` & `Z=2235`, 5 blocks deep!)
            for door_z, face in ((2223, "south"), (2235, "north")):
                for step in range(1, 6):
                    dx = gx + out_dx * step
                    self.struct_cols.add((dx, door_z))
                    for dy in range(73, 82):
                        dmat = "black_concrete" if (dy in (73, 77, 81) or step in (1, 5)) else (
                            "redstone_ore" if (dx + dy) % 3 != 0 else "terracotta"
                        )
                        self.emit_framed_part(dx, dy, door_z, face, (5, 5, 5, 5), dmat)

        # 5. Interior 2nd-Floor Walkable Galleries (`Y=79` deck, walk `Y=80`), Office Rooms, 3 Stairs & Crossover Bridge
        # North Gallery: X[-4315..-4225], Z[2207..2214] | South Gallery: X[-4315..-4225], Z[2246..2253]
        for gx in range(hx0 + 1, hx1):
            for gz in range(2207, 2215):
                is_edge = gz == 2214
                dmat = "black_concrete" if is_edge else ("orange_concrete" if gz == 2213 else "smooth_stone")
                self.put((gx, 79, gz), state(dmat))
                if is_edge and not (-4262 <= gx <= -4258):
                    self.put((gx, 80, gz), state("iron_bars", waterlogged="false"))
            for gz in range(2246, 2254):
                is_edge = gz == 2246
                dmat = "black_concrete" if is_edge else ("orange_concrete" if gz == 2247 else "smooth_stone")
                self.put((gx, 79, gz), state(dmat))
                if is_edge and not (-4262 <= gx <= -4258):
                    self.put((gx, 80, gz), state("iron_bars", waterlogged="false"))

            # Gallery structural support columns every 8 blocks (`pier_xs`) + crane-rail wall corbels (`Y=83..84`)!
            if gx in pier_xs:
                for col_z in (2214, 2246):
                    for py in range(73, 79):
                        self.put((gx, py, col_z), state("black_concrete" if py in (73, 78) else "gray_wool"))
                    self.prop_exempt_cols.discard((gx, col_z))
                # Heavy reinforced concrete crane-rail pilasters along North (`Z=2207`) & South (`Z=2253`) walls!
                for cz in (2207, 2253):
                    for py in range(73, 84):
                        self.put((gx, py, cz), state("gray_wool" if py < 83 else "black_concrete"))
                    self.prop_exempt_cols.discard((gx, cz))
                # Cantilevered crane-rail corbels at Z=2208 & Z=2252, Y=83
                self.emit_framed_part(gx, 83, 2208, "down", (16, 6, 6, 16), "gray_wool")
                self.emit_framed_part(gx, 83, 2252, "down", (6, 16, 16, 6), "gray_wool")

        # Continuous Crane-Rail Steel Girders at `Z=2208` & `Z=2252`, `Y=84` (running entire hall length!)
        for gx in range(hx0 + 1, hx1):
            for rail_z in (2208, 2252):
                self.put((gx, 84, rail_z), state("black_concrete"))
            # Bolted ceiling/wall bunker cables along North & South crane girders
            if gx % 2 == 0 and self.name((gx, 83, 2207)) == "minecraft:air":
                self.place_cable(gx, 83, 2207, axis="x", mount="wall_north")
            if gx % 2 == 0 and self.name((gx, 83, 2253)) == "minecraft:air":
                self.place_cable(gx, 83, 2253, axis="x", mount="wall_south")

        # Gallery Office Rooms (North Dispatcher Office `X[-4299..-4285], Z[2207..2212]` & South Foreman Office `X[-4259..-4245], Z[2248..2253]`)
        for ox0, ox1, oz0, oz1, door_x, door_z in (
            (-4299, -4285, 2207, 2212, -4292, 2212),
            (-4259, -4245, 2248, 2253, -4252, 2248),
        ):
            for x in range(ox0, ox1 + 1):
                for z in range(oz0, oz1 + 1):
                    is_w = x in (ox0, ox1) or z == door_z
                    is_door = z == door_z and abs(x - door_x) <= 1
                    is_win = z == door_z and not is_door and x not in (ox0, ox1) and (x - ox0) % 2 == 1
                    self.put((x, 79, z), state("dark_oak_planks" if not is_w else "smooth_stone"))
                    self.put((x, 83, z), state("quartz_block" if is_w else "smooth_stone"))
                    for y in (80, 81, 82):
                        if not is_w:
                            self.put((x, y, z), state("air"))
                        elif is_door and y <= 81:
                            self.put((x, y, z), state("air"))
                        elif is_win and y == 81:
                            self.put((x, y, z), state("gray_stained_glass"))
                        else:
                            self.put((x, y, z), state("green_wool" if y == 80 else self._brick(x, y, z, 521)))

        # 3 Walkable Concrete Staircases connecting Ground Floor (`Y=73`) <-> Galleries (`Y=80`)!
        # Stair 1 (NW): Z=2213, steps rising East->West X=-4306 (Y=73) .. X=-4312 (Y=79), landing X=-4313..-4315
        # Stair 2 (NE): Z=2213, steps rising West->East X=-4234 (Y=73) .. X=-4228 (Y=79), landing X=-4227..-4225
        # Stair 3 (SW): Z=2247, steps rising East->West X=-4306 (Y=73) .. X=-4312 (Y=79), landing X=-4313..-4315
        stair_specs = [
            (2213, (-4306, -4307, -4308, -4309, -4310, -4311, -4312), "west"),
            (2213, (-4234, -4233, -4232, -4231, -4230, -4229, -4228), "east"),
            (2247, (-4306, -4307, -4308, -4309, -4310, -4311, -4312), "west"),
        ]
        for sz, xs_seq, facing in stair_specs:
            for i, sx in enumerate(xs_seq):
                sy = 73 + i  # 73..79
                # Clear vertical hatch through gallery floor Y=79 and headroom above every step!
                for hy in range(sy + 1, 83):
                    self.put((sx, hy, sz), state("air"))
                self.put((sx, sy, sz), state("stone_brick_stairs", facing=facing, half="bottom", shape="straight", waterlogged="false"))
                if i > 0:
                    self.put((sx, sy - 1, sz), state("stone_bricks"))
                self.prop_exempt_cols.discard((sx, sz))
            # Clear approach cell at bottom & landing cell at top
            tail_x = xs_seq[0] + (1 if facing == "west" else -1)
            head_x = xs_seq[-1] + (-1 if facing == "west" else 1)
            self.prop_exempt_cols.discard((tail_x, sz))
            self.prop_exempt_cols.discard((head_x, sz))
            for hy in (80, 81, 82):
                self.put((head_x, hy, sz), state("air"))
            # Remove any gallery railing blocking stair entry at top landing
            rail_z = 2214 if sz == 2213 else 2246
            for sx in xs_seq[:2]:
                self.put((sx, 79, rail_z), state("black_concrete"))
        self.features["gallery_staircases"] = 3

        # Elevated Steel Crossover Catwalk Bridge (`X[-4262..-4258], Z[2214..2246], Y=79` deck, walk `Y=80`)!
        for z in range(2214, 2247):
            for x in range(-4262, -4257):
                is_rail_edge = x in (-4262, -4258)
                self.put((x, 79, z), state("black_concrete" if is_rail_edge else "orange_concrete"))
                if is_rail_edge and 2215 <= z <= 2245:
                    self.put((x, 80, z), state("iron_bars", waterlogged="false"))
                else:
                    for hy in (80, 81, 82):
                        self.put((x, hy, z), state("air"))
            # Steel knee-brace ties at North & South gallery abutments (`Z=2215`, `Z=2245`)
            if z in (2215, 2245):
                for x in (-4262, -4258):
                    self.emit_framed_part(
                        x, 78, z, "down",
                        (16, 6, 6, 16) if z == 2215 else (6, 16, 16, 6),
                        "black_concrete",
                    )
        # Power cable run bolted underneath crossover bridge center chord (`X=-4260, Y=78`)
        for z in range(2216, 2245):
            if self.name((-4260, 78, z)) == "minecraft:air":
                self.place_cable(-4260, 78, z, axis="z", mount="ceiling")
        self.features["crossover_catwalk_bridges"] = 1

        # 6. Overhead Industrial Bridge Crane (`Мостовой кран`, `X[-4280..-4274], Z[2208..2252], Y[84..87]`)
        # Twin heavy box girders resting solidly on Y=84 crane rails at Z=2208 and Z=2252!
        for z in range(2208, 2253):
            for gx in (-4279, -4275):
                self.put((gx, 85, z), state("black_concrete"))
                self.put((gx, 86, z), state("emerald_ore" if z % 6 == 0 else "terracotta"))
                self.put((gx, 87, z), state("black_concrete" if z % 4 == 0 else "redstone_ore"))
            # End trucks resting on crane rails (`Z=2208..2210`, `Z=2250..2252`) & periodic cross-ties
            if z in (2208, 2209, 2210, 2250, 2251, 2252) or z % 6 == 0:
                for mx in (-4278, -4277, -4276):
                    self.put((mx, 85, z), state("black_concrete"))
                    if z in (2208, 2252):
                        self.put((mx, 86, z), state("terracotta"))
            # Bolted `raidpack:bunker_cable` power festoon under East girder (`X=-4275, Y=84`)
            if 2211 <= z <= 2249 and self.name((-4275, 84, z)) == "minecraft:air":
                self.place_cable(-4275, 84, z, axis="z", mount="ceiling")

        # Suspended Glazed Crane Operator Cab (`X[-4279..-4275], Z[2215..2219], Y[82..84]`) bolted cleanly to girder at Y=85 (overhanging train hall aisle, keeping North Gallery 100% clear!)
        for x in range(-4279, -4274):
            for z in range(2215, 2220):
                is_w = x in (-4279, -4275) or z in (2215, 2219)
                is_c = x in (-4279, -4275) and z in (2215, 2219)
                self.put((x, 82, z), state("black_concrete" if is_w else "cyan_terracotta"))
                self.put((x, 84, z), state("black_concrete"))
                if not is_w:
                    self.put((x, 83, z), state("air"))
                elif is_c:
                    self.put((x, 83, z), state("terracotta"))
                else:
                    self.put((x, 83, z), state("gray_stained_glass"))

        # Hoist Trolley (`X[-4278..-4276], Z[2225..2229], Y[85..87]`) + 2 Solid `framed_post` Hoist Cables (`Y=81..84`) + Hook Block (`Y=80`)!
        for x in (-4278, -4277, -4276):
            for z in range(2225, 2230):
                self.put((x, 85, z), state("black_concrete"))
                self.put((x, 86, z), state("redstone_ore" if x == -4277 else "terracotta"))
                if x == -4277 and 2226 <= z <= 2228:
                    self.put((x, 87, z), state("black_concrete"))
        for hz in (2226, 2228):
            for hy in (81, 82, 83, 84):
                self.emit_post(-4277, hy, hz, "black_concrete", axis="y")
        for hz in (2226, 2227, 2228):
            self.put((-4277, 80, hz), state("emerald_ore" if hz == 2227 else "black_concrete"))
        self.features["overhead_bridge_crane"] = 1

        self.buildings_log.append({
            "name": "locomotive_depot_hall",
            "bbox": [hx0, hx1, hz0, hz1],
            "height_range": [y0, 95],
            "features": ["barrel_vault_roof", "roof_truss_breach", "clerestory_monitor", "2f_galleries", "crossover_bridge", "bridge_crane", "2_inspection_pits"],
        })

    # ------------------------------------------------------------------
    # PHASE 4: REALISTIC SOVIET ROLLING STOCK (TEM2/ChME3 LOCOMOTIVE, FREIGHT BOXCAR, EAST FLATCAR)
    # ------------------------------------------------------------------
    def build_rolling_stock(self):
        y0 = YARD_Y  # 72

        # 1. Soviet Shunting Diesel Locomotive (`ТЭМ2 / ЧМЭ3`) on Track 1 (`X[-4296..-4272], Z[2226..2228]`, length 25!)
        # Positioned squarely over Inspection Pit 1 (`X[-4302..-4264]`) leaving pit stairs open at both ends!
        lx0, lx1 = -4296, -4272
        for x in range(lx0, lx1 + 1):
            is_end = x in (lx0, lx1)
            is_cab = -4280 <= x <= -4276
            is_long_hood = -4294 <= x <= -4281
            is_short_hood = -4275 <= x <= -4273
            is_bogie = (-4293 <= x <= -4288) or (-4280 <= x <= -4275)

            # Y=73: Bogie wheels on rails (`Z=2226, 2228`) + open pit headspace at `Z=2227, Y=70..72`!
            # Frame beam at `Z=2227, Y=73` leaves Y=70, 71, 72 completely open (3 blocks!) for pit walking!
            self.put((x, 73, 2227), state("black_concrete"))
            for wz in (2226, 2228):
                if is_end:
                    # Front & rear buffers / steel cowcatcher
                    self.emit_framed_part(x, 73, wz, "down", (8, 8, 8, 8), "black_concrete")
                elif is_bogie and (x % 2 == 0):
                    # Steel spoked wheelsets resting on rails
                    self.put((x, 73, wz), state("black_wool"))
                elif is_bogie:
                    self.emit_framed_part(x, 73, wz, "down", (10, 10, 10, 10), "black_concrete")
                else:
                    # Fuel tank / underframe clearance between bogies
                    self.emit_framed_part(x, 73, wz, "down", (6, 6, 6, 6), "cyan_terracotta")

            # Y=74: Heavy welded locomotive deck & hazard buffer beams at both ends
            for z in (2226, 2227, 2228):
                if is_end:
                    self.put((x, 74, z), state("emerald_ore" if z != 2227 else "black_concrete"))
                elif z == 2227:
                    self.put((x, 74, z), state("black_concrete"))
                else:
                    self.put((x, 74, z), state("orange_concrete" if (is_long_hood or is_short_hood) else "black_concrete"))

            # Y=75..78: Superstructure (sloped olive-drab engine hood, louvers, raised panoramic glazed cab!)
            if is_end:
                # End safety handrails (`framed_post` vertical stanchions)
                self.emit_post(x, 75, 2226, "black_concrete", axis="y")
                self.emit_post(x, 75, 2228, "black_concrete", axis="y")
            elif is_long_hood:
                wear = det_hash(x, 2227, 907)
                hmat = "brown_wool" if wear < 0.14 else ("cyan_terracotta" if wear < 0.32 else ("lime_wool" if x % 3 == 0 else "green_wool"))
                # Centerline engine hood body (`Z=2227`, Y=75..76) + beveled top hood (`Y=77`)
                self.put((x, 75, 2227), state(hmat))
                self.put((x, 76, 2227), state("dropper" if x in (-4292, -4290, -4288, -4286) else hmat, **({"facing": "west"} if x in (-4292, -4290, -4288, -4286) else {})))
                self.emit_framed_part(x, 77, 2227, "up", (8, 8, 8, 8), "cyan_terracotta" if x % 2 == 0 else "green_wool")
                # Side sloped hood skirts & narrow walkways on `Z=2226, 2228`
                for sz, depths in ((2226, (2, 14, 14, 2)), (2228, (14, 2, 2, 14))):
                    self.emit_framed_part(x, 75, sz, "up", depths, hmat)
                    if x in (-4293, -4289, -4285, -4282):
                        self.emit_framed_part(x, 76, sz, "up", (2, 10, 10, 2) if sz == 2226 else (10, 2, 2, 10), "cyan_terracotta")
                # Diesel exhaust stack & radiator fan housing
                if x == -4285:
                    self.put((x, 77, 2227), state("black_concrete"))
                    self.emit_post(x, 78, 2227, "black_concrete", axis="y")
                if x == -4294:
                    # Front nose headlight housing (unlit glass/steel, ZERO vanilla light!)
                    self.put((x, 76, 2227), state("gray_stained_glass"))
            elif is_cab:
                # Raised Panoramic Glazed Locomotive Cab (`X[-4280..-4276], Z[2226..2228], Y[75..78]`)
                is_cab_end = x in (-4280, -4276)
                for z in (2226, 2227, 2228):
                    is_side = z in (2226, 2228)
                    # Lower olive-drab cab armor (`Y=75`)
                    if is_side or is_cab_end:
                        self.put((x, 75, z), state("green_wool" if (x + z) % 2 == 0 else "lime_wool"))
                    else:
                        self.put((x, 75, z), state("orange_glazed_terracotta", facing="west"))
                    # Panoramic cab windows (`Y=76..77`)
                    if is_side or is_cab_end:
                        if (is_cab_end and is_side):
                            self.put((x, 76, z), state("cyan_terracotta"))
                            self.put((x, 77, z), state("cyan_terracotta"))
                        else:
                            self.put((x, 76, z), state("gray_stained_glass"))
                            self.put((x, 77, z), state("gray_stained_glass" if not is_side else "green_wool"))
                    else:
                        self.put((x, 76, z), state("air"))
                        self.put((x, 77, z), state("air"))
                    # Beveled steel cab roof (`Y=78`)
                    ds = (5, 11, 11, 5) if z == 2226 else ((11, 5, 5, 11) if z == 2228 else (12, 12, 12, 12))
                    self.emit_framed_part(x, 78, z, "up", ds, self._metal_roof_mat(x, z, 909))
            elif is_short_hood:
                hmat = "green_wool" if x != -4274 else "cyan_terracotta"
                self.put((x, 75, 2227), state(hmat))
                self.emit_framed_part(x, 76, 2227, "up", (10, 10, 10, 10), hmat)
                for sz, depths in ((2226, (2, 12, 12, 2)), (2228, (12, 2, 2, 12))):
                    self.emit_framed_part(x, 75, sz, "up", depths, hmat)

        self.rolling_stock_log.append({
            "kind": "tem2_shunting_locomotive",
            "track": 1,
            "bbox": [lx0, lx1, 2226, 2228],
            "y_range": [73, 78],
        })

        # 2. Weathered Soviet Freight Boxcar (`Крытый товарный вагон`) on Track 2 (`X[-4252..-4230], Z[2230..2233]`, length 23!)
        # 2-block-wide walkable interior (`Z=2231..2232`, floor `Y=74` spruce_planks, headroom `Y=75..77`), wide open sliding doors!
        bx0, bx1 = -4252, -4230
        door_xs = range(-4243, -4238)  # 5-block wide open freight doorway on BOTH North (2230) & South (2233)!
        for x in range(bx0, bx1 + 1):
            is_end = x in (bx0, bx1)
            is_bogie = (-4250 <= x <= -4246) or (-4236 <= x <= -4232)
            for z in range(2230, 2234):
                self.struct_cols.add((x, z))
                is_wall_z = z in (2230, 2233)
                # Y=73: Bogie wheels on Track 2 rails (`Z=2230, 2232`) + underframe center sill (`Z=2231`)
                if z in (2230, 2232):
                    if is_bogie and (x % 2 == 0):
                        self.put((x, 73, z), state("black_wool"))
                    elif is_bogie:
                        self.put((x, 73, z), state("black_concrete"))
                elif z == 2231:
                    self.emit_framed_part(x, 73, z, "down", (8, 8, 8, 8), "black_concrete")

                # Y=74: Solid weathered spruce-plank freight car floor (`Z=2231..2232`) & heavy steel side sills
                if not is_wall_z and not is_end:
                    self.put((x, 74, z), state("spruce_planks"))
                    self.prop_exempt_cols.add((x, z))
                else:
                    self.put((x, 74, z), state("black_concrete" if (is_end or x in door_xs) else "terracotta"))

                # Y=75..77: Oxidized red-oxide timber-and-steel siding (`terracotta`/`brown_wool`/`spruce_planks`)
                for y in (75, 76, 77):
                    if not is_wall_z and not is_end:
                        self.put((x, y, z), state("air"))
                    elif is_wall_z and x in door_xs:
                        # Wide open sliding freight doorway!
                        self.put((x, y, z), state("air"))
                    elif is_end and z in (2230, 2233):
                        self.put((x, y, z), state("black_concrete"))
                    else:
                        if x % 3 == 0:
                            wmat = "brown_wool" if y == 75 else "terracotta"
                        else:
                            wmat = "spruce_planks" if det_hash(x, y * 7 + z, 919) < 0.34 else "terracotta"
                        self.put((x, y, z), state(wmat))

                # Y=78: Pitched FramedBlocks corrugated boxcar roof (cohesive macro weathering)
                ds = (4, 12, 12, 4) if z == 2230 else ((12, 4, 4, 12) if z == 2233 else (14, 14, 14, 14))
                rmat = self._metal_roof_mat(x, z, 923)
                self.emit_framed_part(x, 78, z, "up", ds, rmat)

        # Slid-back outer steel sliding door panels (`X[-4238..-4234]`) on South face (`Z=2234`) & North face (`Z=2229`)
        for x in range(-4238, -4233):
            for y in (75, 76, 77):
                dmat = "black_concrete" if (x in (-4238, -4234) or y == 77) else "redstone_ore"
                self.emit_framed_part(x, y, 2234, "north", (3, 3, 3, 3), dmat)
                self.struct_cols.add((x, 2234))

        # Walkable Wooden Crate & Plank Boarding Ramp/Steps on South Open Door (`X[-4242..-4240], Z[2234..2235]`)!
        for x in (-4242, -4241, -4240):
            # Step 1 (Z=2235, Y=73): low spruce_stairs rising north
            self.put((x, 73, 2235), state("spruce_stairs", facing="north", half="bottom", shape="straight", waterlogged="false"))
            # Landing (Z=2234, Y=73..74): solid spruce_planks platform flush with Y=74 boxcar floor!
            self.put((x, 73, 2234), state("spruce_wood"))
            self.put((x, 74, 2234), state("spruce_planks"))
            for hy in (75, 76, 77):
                self.put((x, hy, 2234), state("air"))
                self.put((x, hy, 2235), state("air"))
            self.struct_cols.add((x, 2234))
            self.struct_cols.add((x, 2235))

        self.rolling_stock_log.append({
            "kind": "freight_boxcar_open",
            "track": 2,
            "bbox": [bx0, bx1, 2230, 2233],
            "y_range": [73, 78],
        })

        # 3. Weathered Soviet Freight Flatcar / Gondola Wagon on East Track 2 Siding (`X[-4196..-4176], Z[2230..2232]`, length 21!)
        # Loaded with `minecraft:spruce_wood` timber logs (west half) and dark steel pipe bundles (`framed_post` east half)!
        fx0, fx1 = -4196, -4176
        for x in range(fx0, fx1 + 1):
            is_end = x in (fx0, fx1)
            is_bogie = (-4194 <= x <= -4190) or (-4182 <= x <= -4178)
            for z in (2230, 2231, 2232):
                self.struct_cols.add((x, z))
                if z in (2230, 2232):
                    if is_bogie and x % 2 == 0:
                        self.put((x, 73, z), state("black_wool"))
                    elif is_bogie:
                        self.put((x, 73, z), state("black_concrete"))
                else:
                    self.emit_framed_part(x, 73, z, "down", (8, 8, 8, 8), "black_concrete")
                # Flatcar steel-and-plank deck (`Y=74`)
                self.put((x, 74, z), state("black_concrete" if (is_end or z != 2231) else "spruce_planks"))

            # Vertical side steel cargo stakes every 3 blocks (`framed_post` on `Z=2230` & `Z=2232`, `Y=75..76`)
            if (x - fx0) % 3 == 0:
                self.emit_post(x, 75, 2230, "black_concrete", axis="y")
                self.emit_post(x, 75, 2232, "black_concrete", axis="y")
                if -4195 <= x <= -4187:
                    self.emit_post(x, 76, 2230, "terracotta", axis="y")
                    self.emit_post(x, 76, 2232, "terracotta", axis="y")

            # West cargo load (`X=-4195..-4187`): stacked Soviet spruce timber logs (`minecraft:spruce_wood` ONLY!)
            if -4195 <= x <= -4187:
                self.put((x, 75, 2231), state("spruce_wood", axis="x"))
                self.put((x, 76, 2231), state("spruce_wood", axis="x"))
                if -4194 <= x <= -4188 and (x - fx0) % 3 != 0:
                    self.emit_framed_part(x, 75, 2230, "up", (4, 14, 14, 4), "spruce_wood", axis="x")
                    self.emit_framed_part(x, 75, 2232, "up", (14, 4, 4, 14), "spruce_wood", axis="x")
            # East cargo load (`X=-4185..-4177`): bundled industrial steel pipes (`framed_post` `axis="x"`!)
            elif -4185 <= x <= -4177:
                self.emit_post(x, 75, 2231, "cyan_terracotta", axis="x")
                self.emit_post(x, 76, 2231, "terracotta", axis="x")
                if (x - fx0) % 3 != 0:
                    self.emit_post(x, 75, 2230, "nether_bricks", axis="x")
                    self.emit_post(x, 75, 2232, "nether_bricks", axis="x")

        self.rolling_stock_log.append({
            "kind": "freight_flatcar_timber_pipes",
            "track": 2,
            "bbox": [fx0, fx1, 2230, 2232],
            "y_range": [73, 76],
        })
        self.features["rolling_stock_units"] = len(self.rolling_stock_log)

    # ------------------------------------------------------------------
    # PHASE 5: ATTACHED SOUTH BRICK REPAIR WORKSHOP & STALKER REFUGE
    # ------------------------------------------------------------------
    def build_south_workshop_and_refuge(self):
        """Classic Soviet red-brick & concrete annex (`X[-4306..-4250], Z[2255..2275]`) flush against
        the Depot's south wall (`Z=2254`), divided at `X=-4278` into:
          - West: Machine & Locomotive Repair Bay (wide South entrance aligned with `svalka_poi_hangar`)
          - East: Lived-In Stalker Camp / Refuge (housing preserved `trapped_chest` & `smoker`!)
        """
        ax0, ax1 = -4306, -4250
        az0, az1 = 2255, 2275
        y0 = YARD_Y  # 72
        div_x = -4278

        # 1. Floor slab, exterior red-brick walls, internal partition & barred windows
        for x in range(ax0, ax1 + 1):
            for z in range(az0, az1 + 1):
                self.struct_cols.add((x, z))
                is_wall = x in (ax0, ax1) or z == az1
                is_div = x == div_x and z < az1
                is_corner = x in (ax0, ax1) and z == az1
                # Doors
                is_south_main_door = z == az1 and (-4290 <= x <= -4287)  # 4-block wide facing svalka_poi_hangar!
                is_south_camp_door = z == az1 and (-4265 <= x <= -4263)  # 3-block wide camp exit
                is_div_door = is_div and (2263 <= z <= 2265)
                is_east_side_door = x == ax1 and (2264 <= z <= 2266)
                # Windows
                is_win_s = z == az1 and (not is_south_main_door) and (not is_south_camp_door) and ((x - ax0) % 6 in (2, 3, 4))
                is_win_side = x in (ax0, ax1) and (not is_east_side_door) and ((z - az0) % 5 in (2, 3))

                # Floor at Y=72
                if not is_wall and not is_div:
                    if x < div_x:
                        fmat = "clay" if fbm(x * 0.25, z * 0.25, 709) > 0.65 else ("smooth_stone" if (x + z) % 2 == 0 else "stone")
                    else:
                        fmat = "smooth_stone" if (x + z) % 3 != 0 else "andesite"
                    self.put((x, y0, z), state(fmat))
                    self.prop_exempt_cols.add((x, z))
                else:
                    self.put((x, y0, z), state("andesite" if not (is_south_main_door or is_south_camp_door or is_div_door or is_east_side_door) else "smooth_stone"))
                self.final_y[(x, z)] = y0

                # Sloped wall height: Y=79 at Z=2255 sloping gently down to Y=77 at Z=2275
                t = (z - az0) / float(az1 - az0)
                roof_f = 79.8 - 2.3 * t
                wall_top = int(math.floor(roof_f))

                for y in range(73, wall_top + 1):
                    if not (is_wall or is_div):
                        self.put((x, y, z), state("air"))
                    elif (is_south_main_door and y <= 76) or ((is_south_camp_door or is_div_door or is_east_side_door) and y <= 75):
                        self.put((x, y, z), state("air"))
                    elif (is_south_main_door and y == 77) or ((is_south_camp_door or is_div_door or is_east_side_door) and y == 76):
                        self.put((x, y, z), state("black_concrete"))
                    elif is_corner:
                        self.put((x, y, z), state("andesite" if y <= 74 else "gray_wool"))
                    elif y == 73:
                        self.put((x, y, z), state("andesite"))
                    elif (is_win_s or is_win_side) and y in (75, 76):
                        if det_hash(x * 5 + y, z, 727) < 0.25:
                            self.put((x, y, z), state("iron_bars", waterlogged="false"))
                        else:
                            self.put((x, y, z), state("gray_stained_glass"))
                    else:
                        if is_div and y == 74:
                            self.put((x, y, z), state("green_wool"))
                        else:
                            self.put((x, y, z), state(self._brick(x, y, z, 541)))

                # Watertight Sloped Corrugated Steel FramedBlocks Roof (`Y=78..80`) — cohesive macro weathering!
                rn = 79.8 - 2.3 * ((z - az0) / float(az1 - az0))
                rs = 79.8 - 2.3 * ((z + 1 - az0) / float(az1 - az0))
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                rmat = self._metal_roof_mat(x, z, 863)
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), rmat)
                # Seal every roof tier step-down seam 100% watertight (zero diagonal sky slit inside rooms!)
                next_rn = 79.8 - 2.3 * ((z + 1 - az0) / float(az1 - az0))
                next_rs = 79.8 - 2.3 * ((z + 2 - az0) / float(az1 - az0))
                next_ry = int(math.floor(0.5 * (next_rn + next_rs)))
                if next_ry < ry:
                    # Solid structural purlin & roof fascia bridging ry -> next_ry cleanly
                    self.put((x, ry - 1, z), state("spruce_wood" if (x % 4 == 0) else "spruce_planks", **({"axis": "x"} if x % 4 == 0 else {})))
                    self.emit_framed_part(x, ry, z, "up", (max(dn, 6), max(ds, 4), max(ds, 4), max(dn, 6)), rmat)

        # 1b. Internal Brick & Timber Room Partitions inside South Stalker Refuge (`X[-4277..-4251], Z[2256..2274]`):
        # Divides the oversized hall into 3 realistic lived-in rooms with wide 3-block open doorways:
        #   * Room 1 (NW): Hearth & Mess Kitchen (`X[-4277..-4261], Z[2256..2264]`)
        #   * Room 2 (SW): Stalker Command, Radio & Stash Nook (`X[-4277..-4261], Z[2266..2274]`)
        #   * Room 3 (East): Sleeping Quarters (`X[-4259..-4251], Z[2256..2274]`)
        # East-West partition at `X=-4260, Z=2255..2274` with wide 3-block doorway at `Z=2264..2266`!
        for z in range(az0, az1):
            is_door = 2264 <= z <= 2266
            is_win = z in (2259, 2260, 2270, 2271)
            t = (z - az0) / float(az1 - az0)
            wall_top = int(math.floor(79.8 - 2.3 * t)) - 1
            self.prop_exempt_cols.discard((-4260, z))
            for y in range(73, wall_top + 1):
                if is_door and y <= 75:
                    self.put((-4260, y, z), state("air"))
                elif is_door and y == 76:
                    self.put((-4260, y, z), state("spruce_wood", axis="z"))
                elif y == 73:
                    self.put((-4260, y, z), state(self._brick(-4260, y, z, 547)))
                elif is_win and y == 75:
                    self.put((-4260, y, z), state("gray_stained_glass"))
                else:
                    self.put((-4260, y, z), state("spruce_planks" if y >= 75 else "green_wool"))

        # NW/SW partition at `Z=2265, X=-4277..-4266` separating Mess Kitchen (N) from Command/Stash Nook (S),
        # leaving a wide 5-block north-south hall passage at `X=-4265..-4261` connecting all doors cleanly!
        for x in range(-4277, -4265):
            is_pass = x == -4277  # Keep clear access directly beside west workshop doorway (`X=-4278, Z=2263..2265`)!
            is_win = x in (-4273, -4272, -4269)
            wall_top = 77
            if not is_pass:
                self.prop_exempt_cols.discard((x, 2265))
                for y in range(73, wall_top + 1):
                    if y == 73:
                        self.put((x, y, 2265), state(self._brick(x, y, 2265, 551)))
                    elif is_win and y == 75:
                        self.put((x, y, 2265), state("gray_stained_glass"))
                    else:
                        self.put((x, y, 2265), state("spruce_planks" if y >= 75 else "green_wool"))

        # 2. Sloped Corrugated Entrance Awning over Main South Door (`X[-4291..-4286], Z[2276..2277], Y=77`)
        for x in range(-4291, -4285):
            self.emit_framed_part(x, 77, 2276, "up", (11, 7, 7, 11), self._metal_roof_mat(x, 2276, 865))
            self.emit_framed_part(x, 77, 2277, "up", (7, 3, 3, 7), self._metal_roof_mat(x, 2277, 865))
            if x in (-4291, -4286):
                for py in range(73, 77):
                    self.emit_post(x, py, 2277, "black_concrete", axis="y")
                self.struct_cols.add((x, 2277))

        # 3. Weathered Soviet Red-Brick Chimney Stack (`X[-4271..-4269], Z[2256..2258], Y[73..87]`) inside Mess Kitchen!
        for x in range(-4271, -4268):
            for z in range(2256, 2259):
                self.prop_exempt_cols.discard((x, z))
                is_mid = x == -4270 and z == 2257
                for y in range(73, 88):
                    if is_mid and y >= 76:
                        self.put((x, y, z), state("air"))  # Authentic hollow flue shaft!
                    elif y == 87:
                        self.emit_framed_part(x, y, z, "up", (8, 8, 8, 8), "gray_wool")
                    elif y == 86:
                        self.put((x, y, z), state("stone_bricks"))
                    else:
                        self.put((x, y, z), state("andesite" if y == 73 else self._brick(x, y, z, 557)))

        # Stacked spruce firewood tucked neatly beside the brick hearth (`(-4272, 73, 2257..2258)`)!
        for fz in (2257, 2258):
            self.put((-4272, 73, fz), state("spruce_wood", axis="x"))
            self.prop_exempt_cols.discard((-4272, fz))

        # 4. Place the TWO PRESERVED ORIGINAL BLOCK ENTITIES cleanly on solid floors inside the South Stalker Refuge!
        # (a) `minecraft:smoker` flush against the brick chimney hearth at `(-4270, 73, 2259)`!
        sx, sy, sz = NEW_SMOKER_POS
        self.put((sx, sy - 1, sz), state("smooth_stone"))
        smoker_blk = copy.deepcopy(self.orig_smoker_block)
        smoker_blk["Properties"][1]["facing"] = (8, "south")
        smoker_blk["Properties"][1]["lit"] = (8, "false")
        smoker_be = copy.deepcopy(self.orig_smoker_be)
        smoker_be["x"] = (3, sx)
        smoker_be["y"] = (3, sy)
        smoker_be["z"] = (3, sz)
        self.put(NEW_SMOKER_POS, smoker_blk, smoker_be)
        self.prop_exempt_cols.discard((sx, sz))
        self.prop_exempt_cols.discard((sx, sz + 1))  # Keep walk access directly in front clear!

        # (b) `minecraft:trapped_chest` tucked flush against south wall inside Stalker Command & Stash Nook at `(-4273, 73, 2274)`!
        cx, cy, cz = NEW_CHEST_POS
        self.put((cx, cy - 1, cz), state("smooth_stone"))
        chest_blk = copy.deepcopy(self.orig_chest_block)
        chest_blk["Properties"][1]["facing"] = (8, "north")
        chest_blk["Properties"][1]["type"] = (8, "single")
        chest_be = copy.deepcopy(self.orig_chest_be)
        chest_be["x"] = (3, cx)
        chest_be["y"] = (3, cy)
        chest_be["z"] = (3, cz)
        self.put(NEW_CHEST_POS, chest_blk, chest_be)
        self.prop_exempt_cols.discard((cx, cz))
        self.prop_exempt_cols.discard((cx, cz - 1))  # Keep walk access directly in front (north) clear!

        # 5. Sandbagged Defensive Flanks flanking the South Main Entrance (leaving X=-4290..-4287 wide open!)
        for bx, bz in (
            (-4294, 2277), (-4293, 2277), (-4292, 2277), (-4292, 2278),
            (-4285, 2277), (-4284, 2277), (-4283, 2277), (-4285, 2278),
        ):
            self.put((bx, 73, bz), state("sponge"))
            if bz == 2277 and bx in (-4293, -4284):
                self.emit_framed_part(bx, 74, bz, "up", (8, 8, 8, 8), "sponge")
            self.struct_cols.add((bx, bz))

        # Interior `raidpack:bunker_cable` power run along south wall of annex (`Z=2274, Y=76`)
        for x in range(-4304, -4252):
            if self.name((x, 76, 2274)) == "minecraft:air" and self.name((x, 76, 2275)) not in AIR:
                self.place_cable(x, 76, 2274, axis="x", mount="wall_south")

        self.buildings_log.append({
            "name": "south_workshop_and_stalker_refuge",
            "bbox": [ax0, ax1, az0, az1],
            "height_range": [y0, 87],
            "preserved_bes": {"smoker": list(NEW_SMOKER_POS), "trapped_chest": list(NEW_CHEST_POS)},
        })

    # ------------------------------------------------------------------
    # PHASE 6: WEST 2-STORY RAILWAY SIGNAL TOWER (`ПОСТ ЭЦ`, X[-4336..-4326], Z[2208..2217])
    # ------------------------------------------------------------------
    def build_west_signal_tower(self):
        """2-story Soviet brick-and-concrete Railway Signal/Switchman's Tower (`Пост ЭЦ`)
        overlooking the twin west rail tracks with cantilevered 2F panoramic control room,
        external steel staircase along south facade, sloped corrugated roof, and steel radio mast.
        """
        y0 = YARD_Y  # 72
        tx0, tx1 = -4335, -4327
        tz0, tz1 = 2209, 2216

        # 1. Ground Floor (`X[-4335..-4327], Z[2209..2216], Y[73..77]`)
        for x in range(tx0, tx1 + 1):
            for z in range(tz0, tz1 + 1):
                self.struct_cols.add((x, z))
                is_w = x in (tx0, tx1) or z in (tz0, tz1)
                is_c = x in (tx0, tx1) and z in (tz0, tz1)
                is_door = x == tx1 and z in (2212, 2213)
                is_win = (z in (tz0, tz1) and x in (-4333, -4332, -4330, -4329)) or (x == tx0 and z in (2211, 2214))
                self.put((x, y0, z), state("andesite" if is_w else "smooth_stone"))
                self.final_y[(x, z)] = y0
                if not is_w:
                    self.prop_exempt_cols.add((x, z))
                for y in range(73, 78):
                    if not is_w:
                        self.put((x, y, z), state("air"))
                    elif is_door and y <= 75:
                        self.put((x, y, z), state("air"))
                    elif is_door and y == 76:
                        self.put((x, y, z), state("black_concrete"))
                    elif is_c:
                        self.put((x, y, z), state("andesite" if y <= 74 else "gray_wool"))
                    elif y == 73:
                        self.put((x, y, z), state("andesite"))
                    elif is_win and y in (75, 76):
                        self.put((x, y, z), state("gray_stained_glass" if y == 75 else "iron_bars", **({} if y == 75 else {"waterlogged": "false"})))
                    else:
                        self.put((x, y, z), state(self._brick(x, y, z, 569)))

        # 2. Cantilevered 2nd-Floor Panoramic Control Room (`X[-4336..-4326], Z[2208..2217], Y[78..82]`)
        ux0, ux1 = -4336, -4326
        uz0, uz1 = 2208, 2217
        for x in range(ux0, ux1 + 1):
            for z in range(uz0, uz1 + 1):
                self.struct_cols.add((x, z))
                is_w = x in (ux0, ux1) or z in (uz0, uz1)
                is_c = x in (ux0, ux1) and z in (uz0, uz1)
                is_2f_door = z == uz1 and x in (-4328, -4327)
                # Concrete cantilever floor slab at Y=78
                self.put((x, 78, z), state("quartz_block" if is_w else "smooth_stone"))
                # Cantilever underside corbel brackets at Y=77 around perimeter overhang
                if (x in (ux0, ux1) or z in (uz0, uz1)) and not (tx0 <= x <= tx1 and tz0 <= z <= tz1):
                    self.emit_framed_part(x, 77, z, "down", (8, 8, 8, 8), "gray_wool")
                for y in range(79, 83):
                    if not is_w:
                        self.put((x, y, z), state("air"))
                    elif is_2f_door and y <= 81:
                        self.put((x, y, z), state("air"))
                    elif is_c:
                        self.put((x, y, z), state("black_concrete" if y >= 80 else "gray_wool"))
                    elif y == 79:
                        self.put((x, y, z), state("gray_wool" if (x + z) % 2 == 0 else "quartz_block"))
                    elif y in (80, 81):
                        # Wrap-around panoramic glazed signal tower windows!
                        if (x in (ux0, ux1) and (z - uz0) % 3 == 0) or (z in (uz0, uz1) and (x - ux0) % 3 == 0):
                            self.put((x, y, z), state("black_concrete"))
                        else:
                            self.put((x, y, z), state("gray_stained_glass"))
                    else:
                        self.put((x, y, z), state("black_concrete"))

                # Sloped Corrugated Steel FramedBlocks Roof (`Y=83..84`, sloping down north->south — cohesive macro weathering!)
                rn = 84.4 - 0.14 * (z - uz0)
                rs = 84.4 - 0.14 * (z + 1 - uz0)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                rmat = self._metal_roof_mat(x, z, 877)
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), rmat)

        # Interior 2F Signal Control Console (`orange_glazed_terracotta` overlooking south tracks!)
        for cx in (-4334, -4333, -4332, -4331):
            self.put((cx, 79, 2216), state("orange_glazed_terracotta", facing="north"))
        self.put((-4335, 79, 2212), state("light_gray_glazed_terracotta", facing="east"))
        self.put((-4335, 79, 2213), state("white_glazed_terracotta", facing="east"))

        # 3. External Steel & Concrete Staircase along South Facade (`Z=2218`, rising West->East `X=-4335..-4330` -> Landing `X=-4329..-4326`!)
        for i, sx in enumerate(range(-4335, -4329)):
            sy = 73 + i  # 73..78
            self.put((sx, sy, 2218), state("stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false"))
            if i > 0:
                self.put((sx, sy - 1, 2218), state("black_concrete"))
            for hy in range(sy + 1, sy + 4):
                self.put((sx, hy, 2218), state("air"))
            self.struct_cols.add((sx, 2218))
        # Upper Balcony Landing (`X=-4329..-4326, Z=2218, Y=78`) supported by `framed_post` columns + `iron_bars` handrail!
        for lx in range(-4329, -4325):
            self.put((lx, 78, 2218), state("orange_concrete"))
            for hy in (79, 80, 81):
                self.put((lx, hy, 2218), state("air"))
            self.struct_cols.add((lx, 2218))
        # Steel support posts under balcony (`X=-4329` and `X=-4326`, `Z=2218`, `Y=73..77`)
        for px in (-4329, -4326):
            for py in range(73, 78):
                self.emit_post(px, py, 2218, "black_concrete", axis="y")
        # Clear approach at base of stairs (`X=-4336, Z=2218`)
        self.struct_cols.add((-4336, 2218))
        for hy in (73, 74, 75):
            self.put((-4336, hy, 2218), state("air"))

        # 4. Tall Steel Lattice Radio Mast (`X=-4324, Z=2209, Y=73..90`) using `framed_post` (crisp in BlueMap!)
        self.put((-4324, 72, 2209), state("stone_bricks"))
        self.put((-4324, 73, 2209), state("andesite"))
        for my in range(74, 91):
            self.emit_post(-4324, my, 2209, "terracotta" if my % 3 == 0 else "black_concrete", axis="y")
        for ax in (-4325, -4323):
            self.emit_post(ax, 88, 2209, "black_concrete", axis="x")
        for az in (2208, 2210):
            self.emit_post(-4324, 86, az, "black_concrete", axis="z")
        self.struct_cols.add((-4324, 2209))

        # Bolted `raidpack:bunker_cable` power line along East facade of Signal Tower (`X=-4326, Z=2210..2215, Y=76`)
        for z in range(2210, 2216):
            if self.name((-4326, 76, z)) == "minecraft:air" and self.name((-4327, 76, z)) not in AIR:
                self.place_cable(-4326, 76, z, axis="z", mount="wall_west")
        # Allow exterior wall-mounted electrical switchgear flush against 1F East brick wall (`X=-4327`) under 2F overhang
        for sz in (2210, 2214):
            self.put((-4326, y0, sz), state("smooth_stone"))
            self.final_y[(-4326, sz)] = y0
            self.prop_exempt_cols.add((-4326, sz))

        # Concrete cable trough running south from Signal Tower East wall toward the railway switchyard (`X=-4325, Z=2214..2223`)
        for tz in range(2214, 2224):
            self.put((-4325, y0, tz), state("smooth_stone"))
            self.final_y[(-4325, tz)] = y0
            self.struct_cols.add((-4325, tz))
            if tz in (2216, 2220):
                self.emit_framed_part(-4325, 73, tz, "up", (4, 4, 4, 4), "stone_bricks")

        # 5. West Yard Backup Generator Lean-To beside Signal Tower (`X[-4343..-4338], Z[2209..2215]`)
        gx0, gx1, gz0, gz1 = -4343, -4338, 2209, 2215
        for x in range(gx0, gx1 + 1):
            for z in range(gz0, gz1 + 1):
                self.struct_cols.add((x, z))
                is_back = z == gz0 or x == gx0
                is_east = x == gx1 and z <= gz1 - 2
                self.put((x, y0, z), state("andesite" if (is_back or is_east) else "smooth_stone"))
                self.final_y[(x, z)] = y0
                if not (is_back or is_east) and z <= gz1 - 1:
                    self.prop_exempt_cols.add((x, z))
                for y in range(73, 76):
                    if is_back or is_east:
                        self.put((x, y, z), state("andesite" if y == 73 else self._brick(x, y, z, 577)))
                    else:
                        self.put((x, y, z), state("air"))
                if z == gz1 and x in (gx0, gx1):
                    for py in range(73, 76):
                        self.emit_post(x, py, z, "black_concrete", axis="y")
                    self.prop_exempt_cols.discard((x, z))
                # Sloped corrugated metal lean-to roof (`Y=76..77`, sloping north->south)
                rn = 76.9 - 0.14 * (z - gz0)
                rs = 76.9 - 0.14 * (z + 1 - gz0)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), self._metal_roof_mat(x, z, 881))
        for cx in range(gx0 + 1, gx1):
            if self.name((cx, 75, gz0 + 1)) == "minecraft:air":
                self.place_cable(cx, 75, gz0 + 1, axis="x", mount="wall_north")

        # 6. Spare Railway Sleeper & Steel Rail Rack (`X[-4341..-4326], Z[2199..2204]`) — 100% grounded, zero floating posts!
        for x in range(-4341, -4325):
            for z in (2200, 2201, 2203, 2204):
                self.put((x, y0, z), state("gravel" if det_hash(x, z, 311) < 0.7 else "coarse_dirt"))
                self.final_y[(x, z)] = y0
                self.struct_cols.add((x, z))
                for cy in (73, 74):
                    self.put((x, cy, z), state("air"))
            # Stacked spruce railway sleepers (`Z=2200..2201`, grounded flush on gravel pad!)
            if -4341 <= x <= -4332:
                self.put((x, 73, 2200), state("spruce_wood", axis="x"))
                self.put((x, 73, 2201), state("spruce_wood", axis="x"))
                if -4340 <= x <= -4333:
                    self.emit_framed_part(x, 74, 2200, "up", (5, 13, 13, 5), "spruce_wood", axis="x")
                    self.emit_framed_part(x, 74, 2201, "up", (13, 5, 5, 13), "spruce_wood", axis="x")
            # Spare steel rail beams laid flat and solidly grounded on gravel (`Z=2203..2204`, `Y=73`)
            if -4340 <= x <= -4327:
                self.emit_framed_part(x, 73, 2203, "up", (6, 6, 6, 6), "black_concrete")
                self.emit_framed_part(x, 73, 2204, "up", (5, 5, 5, 5), "cyan_terracotta" if x % 5 != 0 else "terracotta")

        # 7. Sandbagged West Railway Gate Watch Post (`X[-4343..-4337], Z[2239..2244]`) with corrugated rain canopy
        for x in range(-4343, -4336):
            for z in range(2239, 2245):
                self.put((x, y0, z), state("andesite" if z in (2239, 2244) else "stone"))
                self.final_y[(x, z)] = y0
                self.struct_cols.add((x, z))
                is_front_sandbag = (z == 2239 and -4342 <= x <= -4338) or (x == -4343 and 2239 <= z <= 2243)
                if is_front_sandbag:
                    self.put((x, 73, z), state("sponge"))
                    if (z == 2239 and x in (-4341, -4340)) or (x == -4343 and z in (2240, 2241)):
                        self.emit_framed_part(x, 74, z, "up", (9, 9, 9, 9), "sponge")
                else:
                    for hy in (73, 74, 75):
                        self.put((x, hy, z), state("air"))
                    if -4342 <= x <= -4338 and 2240 <= z <= 2243:
                        self.prop_exempt_cols.add((x, z))
        # Canopy posts & sloped metal roof (`X[-4342..-4338], Z[2240..2243], Y=76`)
        for px, pz in ((-4342, 2240), (-4338, 2240), (-4342, 2243), (-4338, 2243)):
            for py in range(73, 76):
                self.emit_post(px, py, pz, "black_concrete", axis="y")
            self.prop_exempt_cols.discard((px, pz))
        for x in range(-4342, -4337):
            for z in range(2240, 2244):
                rn = 76.7 - 0.14 * (z - 2240)
                rs = 76.7 - 0.14 * (z + 1 - 2240)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), self._metal_roof_mat(x, z, 883))

        # 8. Parked Weathered Soviet UAZ-469 / Flatbed Rail-Maintenance Truck (`X[-4334..-4325], Z[2246..2249]`)
        self._build_uaz_maintenance_truck(-4334, 2246)

        self.buildings_log.append({
            "name": "west_railway_signal_tower",
            "bbox": [ux0, ux1, uz0, uz1 + 1],
            "height_range": [y0, 90],
        })
        self.buildings_log.append({
            "name": "west_yard_leanto_watchpost_and_uaz",
            "bbox": [-4343, -4325, 2199, 2250],
            "height_range": [y0, 77],
        })

    def _build_uaz_maintenance_truck(self, x0: int, z0: int):
        """Parked weathered Soviet olive-drab rail-maintenance flatbed truck (`10x4`, facing East toward Depot)."""
        y0 = YARD_Y
        for dx in range(10):
            x = x0 + dx
            is_hood = dx >= 8
            is_cab = 5 <= dx <= 7
            is_bed = dx <= 4
            for dz in range(4):
                z = z0 + dz
                is_edge = dz in (0, 3)
                self.put((x, y0, z), state("clay" if (dx in (2, 7) and not is_edge) else "cobblestone"))
                self.final_y[(x, z)] = y0
                self.struct_cols.add((x, z))
                # Y=73: Tires (`dx in (1, 2, 8)` outer edges) & black chassis undercarriage
                if is_edge and dx in (1, 2, 8):
                    self.put((x, 73, z), state("black_wool"))
                elif is_edge and dx in (0, 9):
                    self.emit_framed_part(x, 73, z, "down", (6, 6, 6, 6), "black_concrete")
                elif not is_edge:
                    self.emit_framed_part(x, 73, z, "down", (8, 8, 8, 8), "black_concrete")
                # Y=74: Olive-drab hood/cab lower body + timber flatbed cargo deck
                if is_hood:
                    if dx == 9:
                        self.emit_framed_part(x, 74, z, "up", (10, 10, 10, 10), "cyan_terracotta" if not is_edge else "black_concrete")
                    else:
                        self.put((x, 74, z), state("green_wool" if not is_edge else "cyan_terracotta"))
                elif is_cab:
                    self.put((x, 74, z), state("green_wool" if dx != 6 else "lime_wool"))
                else:
                    self.put((x, 74, z), state("spruce_wood" if is_edge else "spruce_planks"))
                # Y=75..76: Glazed cab, sloped roof & flatbed cargo (spruce sleepers + spare tools crate)
                if is_cab:
                    if dx == 7 or is_edge:
                        self.put((x, 75, z), state("black_concrete" if (dx == 5 and is_edge) else "gray_stained_glass"))
                    else:
                        self.put((x, 75, z), state("black_concrete"))
                    ds = (4, 10, 10, 4) if dz == 0 else ((10, 4, 4, 10) if dz == 3 else (11, 11, 11, 11))
                    self.emit_framed_part(x, 76, z, "up", ds, "cyan_terracotta" if dx != 6 else "green_wool")
                elif is_bed and not is_edge:
                    if dx in (1, 2, 3) and dz == 1:
                        self.put((x, 75, z), state("spruce_wood", axis="x"))
                    elif dx == 3 and dz == 2:
                        self.put((x, 75, z), state("terracotta"))
        self.features["vehicles"] += 1

    # ------------------------------------------------------------------
    # PHASE 7: EAST RAILYARD — OCTAGONAL WATER TOWER, COAL SHED, PO-2 FENCE & ROADBLOCK
    # ------------------------------------------------------------------
    def build_east_railyard_structures(self):
        y0 = YARD_Y  # 72

        # 1. Iconic Soviet Railway Water Tower (`Водонапорная башня депо`, `X[-4178..-4166], Z[2204..2216], Y[72..96]`)
        wcx, wcz = -4172, 2210
        # (a) Octagonal Red-Brick Lower Pump Shaft (`r_box=4`, `|dx|+|dz|<=6`, `Y=73..83`)
        for dx in range(-4, 5):
            for dz in range(-4, 5):
                if abs(dx) + abs(dz) > 6:
                    continue
                x, z = wcx + dx, wcz + dz
                self.struct_cols.add((x, z))
                is_wall = (abs(dx) == 4) or (abs(dz) == 4) or (abs(dx) + abs(dz) == 6)
                is_door = dz == 4 and abs(dx) <= 1
                is_slit = (abs(dx) == 4 and dz == 0) or (abs(dz) == 4 and dx == 0 and dz < 0)
                self.put((x, y0, z), state("andesite" if is_wall else "smooth_stone"))
                self.final_y[(x, z)] = y0
                if not is_wall:
                    self.prop_exempt_cols.add((x, z))
                for y in range(73, 84):
                    if not is_wall:
                        self.put((x, y, z), state("air"))
                    elif is_door and y <= 75:
                        self.put((x, y, z), state("air"))
                    elif is_door and y == 76:
                        self.put((x, y, z), state("black_concrete"))
                    elif y == 73:
                        self.put((x, y, z), state("andesite"))
                    elif is_slit and y in (78, 79, 80):
                        self.put((x, y, z), state("iron_bars", waterlogged="false"))
                    elif y == 83:
                        # Stepped decorative brick/concrete cornice belt
                        self.put((x, y, z), state("stone_bricks"))
                    else:
                        self.put((x, y, z), state(self._brick(x, y, z, 587)))

        # Interior vertical water riser pipe (`framed_post` + `cyan_terracotta` at center `(wcx, Y=73..84, wcz)`)
        for py in range(73, 84):
            self.put((wcx, py, wcz), state("cyan_terracotta" if py % 3 == 0 else "black_concrete"))
        self.prop_exempt_cols.discard((wcx, wcz))

        # (b) Cantilevered Dark Timber & Iron Upper Tank House (`r_box=6`, `|dx|+|dz|<=9`, `Y=84..89`)
        # Uses `minecraft:spruce_wood` ONLY for timber!
        for dx in range(-6, 7):
            for dz in range(-6, 7):
                if abs(dx) + abs(dz) > 9:
                    continue
                x, z = wcx + dx, wcz + dz
                self.struct_cols.add((x, z))
                is_wall = (abs(dx) == 6) or (abs(dz) == 6) or (abs(dx) + abs(dz) == 9)
                in_shaft = (abs(dx) <= 4) and (abs(dz) <= 4) and (abs(dx) + abs(dz) <= 6)
                # Tank house cantilevered base floor at Y=84 + brick corbel bracket at Y=83
                self.put((x, 84, z), state("black_concrete" if is_wall else "spruce_planks"))
                if not in_shaft and (abs(dx) <= 5 and abs(dz) <= 5 and abs(dx) + abs(dz) <= 8):
                    self.emit_framed_part(x, 83, z, "down", (8, 8, 8, 8), "bricks")
                for y in range(85, 90):
                    if not is_wall:
                        self.put((x, y, z), state("air"))
                    elif y in (85, 88):
                        # Continuous iron tension hoops wrapping the wooden tank house (zero checkerboard!)
                        self.put((x, y, z), state("cyan_terracotta"))
                    elif y == 87 and ((abs(dx) == 6 and abs(dz) <= 1) or (abs(dz) == 6 and abs(dx) <= 1)):
                        self.put((x, y, z), state("gray_stained_glass"))
                    else:
                        self.put((x, y, z), state("spruce_wood", axis="y"))

        # (c) Octagonal Pitched FramedBlocks Conical/Hipped Roof (`Y=90..93`) + Lantern Cupola (`Y=93..96`)
        for dx in range(-6, 7):
            for dz in range(-6, 7):
                if abs(dx) + abs(dz) > 9:
                    continue
                x, z = wcx + dx, wcz + dz
                r_nw = max(abs(dx - 0.5), abs(dz - 0.5), 0.72 * (abs(dx - 0.5) + abs(dz - 0.5)))
                r_sw = max(abs(dx - 0.5), abs(dz + 0.5), 0.72 * (abs(dx - 0.5) + abs(dz + 0.5)))
                r_se = max(abs(dx + 0.5), abs(dz + 0.5), 0.72 * (abs(dx + 0.5) + abs(dz + 0.5)))
                r_ne = max(abs(dx + 0.5), abs(dz - 0.5), 0.72 * (abs(dx + 0.5) + abs(dz - 0.5)))
                hs = [94.1 - 0.58 * r for r in (r_nw, r_sw, r_se, r_ne)]
                ry = int(math.floor(sum(hs) / 4.0))
                depths = tuple(max(2, min(16, int(round((h - ry) * 16)))) for h in hs)
                rmat = self._metal_roof_mat(x, z, 887)
                self.emit_framed_part(x, ry, z, "up", depths, rmat)
                # Fill underside layer if sloped roof rises above Y=90 so zero hollow gaps show!
                if ry > 90:
                    self.put((x, ry - 1, z), state("nether_bricks"))

        # Cupola lantern (`X[-4173..-4171], Z[2209..2211], Y=94..95`) + `framed_post` finial (`Y=96..97`)
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                x, z = wcx + dx, wcz + dz
                is_c = abs(dx) == 1 and abs(dz) == 1
                self.put((x, 94, z), state("black_concrete" if is_c else "gray_stained_glass"))
                if dx == 0 and dz == 0:
                    # Full solid cap block at Y=95 so the finial mast at Y=96..97 sits 100% flush with zero air gap!
                    self.put((x, 95, z), state("nether_bricks"))
                else:
                    self.emit_framed_part(x, 95, z, "up", (5, 5, 5, 5), "nether_bricks")
        self.emit_post(wcx, 96, wcz, "black_concrete", axis="y")
        self.emit_post(wcx, 97, wcz, "black_concrete", axis="y")

        self.buildings_log.append({
            "name": "east_octagonal_water_tower",
            "bbox": [wcx - 6, wcx + 6, wcz - 6, wcz + 6],
            "height_range": [y0, 97],
        })

        # 2. Covered Concrete Coal & Spare Parts Shed (`X[-4206..-4184], Z[2200..2210], Y[72..78]`)
        sx0, sx1 = -4206, -4184
        sz0, sz1 = 2200, 2210
        for x in range(sx0, sx1 + 1):
            for z in range(sz0, sz1 + 1):
                self.struct_cols.add((x, z))
                is_back = z == sz0
                is_side = x in (sx0, sx1)
                is_mid_div = x == -4195 and z <= sz1 - 2
                self.put((x, y0, z), state("andesite" if (is_back or is_side) else "stone"))
                self.final_y[(x, z)] = y0
                if not (is_back or is_side or is_mid_div) and z <= sz1 - 1:
                    self.prop_exempt_cols.add((x, z))
                for y in range(73, 77):
                    if is_back or is_side or is_mid_div:
                        self.put((x, y, z), state("gray_wool" if y >= 75 else "stone_bricks"))
                    else:
                        self.put((x, y, z), state("air"))
                # Front `framed_post` steel canopy columns along `Z=2210`
                if z == sz1 and x in (-4202, -4195, -4188):
                    for py in range(73, 77):
                        self.emit_post(x, py, z, "black_concrete", axis="y")
                    self.prop_exempt_cols.discard((x, z))
                # Sloped corrugated metal shed roof (`Y=77..78`, sloping north->south — cohesive macro weathering!)
                rn = 78.2 - 0.14 * (z - sz0)
                rs = 78.2 - 0.14 * (z + 1 - sz0)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), self._metal_roof_mat(x, z, 891))

        # Weathered coal/gravel pile inside west bay of Coal Shed (`X[-4204..-4199], Z[2202..2205]`)
        for x in range(-4204, -4198):
            for z in range(2202, 2206):
                d = math.hypot((x - (-4201.5)) / 3.0, (z - 2203.0) / 2.2)
                if d < 1.0:
                    self.put((x, 73, z), state("cobblestone" if d < 0.6 else "gravel"))
                    if d < 0.55:
                        self.emit_framed_part(x, 74, z, "up", (10, 7, 7, 10), "black_terracotta")
                    self.prop_exempt_cols.discard((x, z))

        self.buildings_log.append({
            "name": "east_concrete_coal_parts_shed",
            "bbox": [sx0, sx1, sz0, sz1],
            "height_range": [y0, 78],
        })

        # 3. East Railyard Cluster 1 — Diesel Fueling & Oil Storage Compound (`X[-4174..-4148], Z[2254..2272]`)
        self._build_east_diesel_fuel_compound()

        # 4. East Railyard Cluster 2 — Shipping Containers, A-Frame Bogie Lifting Hoist & ZIL-130 Utility Truck (`X[-4218..-4186], Z[2248..2268]`)
        self._build_east_container_and_repair_bay()

        # 5. East Railyard Cluster 3 — Fortified East Gate Guardhouse (`КПП`) & Checkpoint Chicane (`X[-4152..-4142], Z[2234..2259]`)
        self._build_east_gate_guardhouse_and_chicane()

        # 6. Complete 4-Sided Volumetric Soviet PO-2 Perimeter Fence (North, East, South, West) + Wide Open West Railway Gate Portal!
        self._build_complete_perimeter_fence()

        # 7. Tall Soviet Railyard Floodlight Masts (`framed_post` + unlit glass/steel heads — ZERO vanilla light!)
        for mx, mz, mh in (
            (-4338, 2254, 13),
            (-4220, 2266, 14),
            (-4154, 2202, 13),
            (-4146, 2273, 13),
        ):
            self._build_floodlight_mast(mx, mz, height=mh)

    def _build_east_diesel_fuel_compound(self):
        """Diesel Fueling & Oil Storage Compound (`X[-4174..-4148], Z[2254..2272]`):
        low concrete containment bund curb, horizontal weathered olive-grey steel fuel cistern
        on 3 reinforced concrete saddles (ZERO tiger stripes!), compact brick fuel-pump booth,
        and `raidpack:bunker_cable` power pole.
        """
        y0 = YARD_Y
        fx0, fx1, fz0, fz1 = -4174, -4148, 2254, 2272
        for x in range(fx0, fx1 + 1):
            for z in range(fz0, fz1 + 1):
                is_curb = (x in (fx0, fx1)) or (z in (fz0, fz1))
                is_entry = (x == fx0 and 2263 <= z <= 2266) or (z == fz0 and -4167 <= x <= -4164)
                if is_curb and not is_entry:
                    self.put((x, y0, z), state("stone_bricks"))
                    self.emit_framed_part(x, 73, z, "up", (10, 10, 10, 10), "stone_bricks" if (x + z) % 3 != 0 else "andesite")
                    self.final_y[(x, z)] = y0
                    self.struct_cols.add((x, z))
                else:
                    oil = fbm(x * 0.25, z * 0.25, 937)
                    self.put((x, y0, z), state("clay" if oil > 0.62 else ("smooth_stone" if oil < 0.35 else "andesite")))
                    self.final_y[(x, z)] = y0
                    if fx0 + 1 <= x <= fx1 - 1 and fz0 + 1 <= z <= fz1 - 1:
                        self.prop_exempt_cols.add((x, z))

        # Horizontal Weathered Olive-Grey Steel Diesel Cistern (`X[-4170..-4154], Z[2257..2261], Y[73..78]`)
        tx0, tx1 = -4170, -4154
        tz0, tz1 = 2257, 2261  # center Z=2259
        for x in range(tx0, tx1 + 1):
            is_end = x in (tx0, tx1)
            is_saddle = x in (-4168, -4162, -4156)
            for z in range(tz0, tz1 + 1):
                self.struct_cols.add((x, z))
                self.prop_exempt_cols.discard((x, z))
                dz = abs(z - 2259)
                # Smooth macro weathered olive-grey steel (NO stripes!)
                tn = fbm(x * 0.14, z * 0.14, 941)
                tmat = "brown_wool" if tn > 0.74 else ("nether_bricks" if tn > 0.60 else ("green_wool" if tn < 0.24 else ("gray_wool" if tn < 0.42 else "cyan_terracotta")))
                # Y=73: Heavy reinforced concrete saddles under tank
                if is_saddle:
                    self.put((x, 73, z), state("stone_bricks" if dz <= 1 else "andesite"))
                elif dz == 0 and not is_end:
                    self.emit_framed_part(x, 73, z, "down", (7, 7, 7, 7), "cyan_terracotta")
                # Y=74: Lower cylindrical curve
                if dz == 2:
                    if not is_end:
                        ds = (2, 13, 13, 2) if z == tz0 else (13, 2, 2, 13)
                        self.emit_framed_part(x, 74, z, "down", ds, tmat)
                elif dz == 1:
                    self.put((x, 74, z), state("black_concrete" if is_end else tmat))
                else:
                    self.put((x, 74, z), state("cyan_terracotta" if is_end else tmat))
                # Y=75..76: Main cylindrical tank belly
                for ty in (75, 76):
                    if is_end and dz == 2:
                        continue
                    self.put((x, ty, z), state("gray_wool" if (is_end and dz == 0) else tmat))
                # Y=77: Upper cylindrical curve
                if dz == 2:
                    if not is_end:
                        ds = (2, 13, 13, 2) if z == tz0 else (13, 2, 2, 13)
                        self.emit_framed_part(x, 77, z, "up", ds, tmat)
                elif dz == 1:
                    self.put((x, 77, z), state("cyan_terracotta" if is_end else tmat))
                else:
                    self.put((x, 77, z), state(tmat))
                # Y=78: Crown bevel along tank spine (`Z=2258..2260`)
                if not is_end and dz <= 1:
                    ds = (3, 11, 11, 3) if z == 2258 else ((11, 3, 3, 11) if z == 2260 else (13, 13, 13, 13))
                    self.emit_framed_part(x, 78, z, "up", ds, tmat)

        # Top inspection hatch, pressure breather & steel fuel manifold pipe into Pump Booth (`X=-4154..-4153, Z=2260..2265`)
        self.put((-4162, 78, 2259), state("black_concrete"))
        self.emit_post(-4166, 79, 2259, "black_concrete", axis="y")
        self.emit_post(-4158, 79, 2259, "black_concrete", axis="y")
        # Steel transfer pipe from tank east-south saddle into Fuel Pump Booth north wall (`X=-4153, Z=2262..2264, Y=74`)
        for pz in (2262, 2263, 2264):
            self.emit_post(-4153, 74, pz, "black_concrete", axis="z")
            self.struct_cols.add((-4153, pz))
            self.prop_exempt_cols.discard((-4153, pz))
        self.emit_post(-4153, 73, 2263, "black_concrete", axis="y")

        # Compact Walkable Brick Fuel-Pump Booth (`X[-4156..-4150], Z[2265..2271], Y[72..76]`)
        bx0, bx1, bz0, bz1 = -4156, -4150, 2265, 2271
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                self.struct_cols.add((x, z))
                is_w = x in (bx0, bx1) or z in (bz0, bz1)
                is_door = x == bx0 and z in (2267, 2268)
                is_win = (z == bz0 and x in (-4154, -4152)) or (x == bx1 and z in (2267, 2269))
                self.put((x, y0, z), state("andesite" if is_w else "smooth_stone"))
                self.final_y[(x, z)] = y0
                if not is_w:
                    self.prop_exempt_cols.add((x, z))
                else:
                    self.prop_exempt_cols.discard((x, z))
                for y in range(73, 76):
                    if not is_w:
                        self.put((x, y, z), state("air"))
                    elif is_door and y <= 74:
                        self.put((x, y, z), state("air"))
                    elif is_door and y == 75:
                        self.put((x, y, z), state("black_concrete"))
                    elif is_win and y == 74:
                        self.put((x, y, z), state("iron_bars", waterlogged="false"))
                    elif y == 73:
                        self.put((x, y, z), state("andesite"))
                    else:
                        self.put((x, y, z), state(self._brick(x, y, z, 593)))
                # Sloped corrugated roof (`Y=76..77`)
                rn = 76.9 - 0.14 * (z - bz0)
                rs = 76.9 - 0.14 * (z + 1 - bz0)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), self._metal_roof_mat(x, z, 895))
        # Interior pump console & exterior power pole + bunker_cable
        self.put((-4151, 73, 2268), state("orange_glazed_terracotta", facing="west"))
        self.prop_exempt_cols.discard((-4151, 2268))
        for cz in (2266, 2267, 2268, 2269):
            if self.name((-4155, 75, cz)) == "minecraft:air" and self.name((-4156, 75, cz)) not in AIR:
                self.place_cable(-4155, 75, cz, axis="z", mount="wall_west")

        # Utility power pole right beside the pump booth (`(-4149, 2264)`)
        self.put((-4149, y0, 2264), state("stone_bricks"))
        self.put((-4149, 73, 2264), state("andesite"))
        for py in range(74, 80):
            self.emit_post(-4149, py, 2264, "spruce_wood", axis="y")
        self.emit_post(-4150, 79, 2264, "black_concrete", axis="x")
        self.emit_post(-4148, 79, 2264, "black_concrete", axis="x")
        self.place_cable(-4149, 73, 2265, axis="y", mount="wall_north")
        self.struct_cols.add((-4149, 2264))
        self.prop_exempt_cols.discard((-4149, 2264))

        self.buildings_log.append({
            "name": "east_diesel_fuel_compound",
            "bbox": [fx0, fx1, fz0, fz1],
            "height_range": [y0, 80],
        })

    def _build_east_container_and_repair_bay(self):
        """Open-Air Bogie/Parts Repair & Container Staging Bay (`X[-4218..-4186], Z[2248..2268]`):
        - Walk-In Open 20-ft Red-Oxide Freight Container (`X[-4216..-4203], Z[2248..2252]`)
        - Closed 20-ft Olive-Drab Shipping Container (`X[-4218..-4205], Z[2259..2263]`)
        - Dark-Steel A-Frame Lifting Gantry Hoist + Spare Locomotive Wheelsets (`X[-4197..-4189], Z[2251..2259]`)
        - Parked Weathered Soviet ZIL-130 Flatbed Utility Truck (`X[-4198..-4186], Z[2264..2268]`)
        """
        y0 = YARD_Y

        # 1. Walk-In Open 20-ft Red-Oxide Shipping Container (`X[-4216..-4203], Z[2248..2252]`, open East end!)
        cx0, cx1, cz0, cz1 = -4216, -4203, 2248, 2252
        for x in range(cx0, cx1 + 1):
            for z in range(cz0, cz1 + 1):
                self.struct_cols.add((x, z))
                is_side = z in (cz0, cz1)
                is_back = x == cx0
                is_open_end = x == cx1 and (cz0 < z < cz1)
                is_corner = x in (cx0, cx1) and z in (cz0, cz1)
                self.put((x, y0, z), state("black_concrete" if (is_side or is_back) else "spruce_planks"))
                self.final_y[(x, z)] = y0
                if not (is_side or is_back) and x < cx1:
                    self.prop_exempt_cols.add((x, z))
                cn = fbm(x * 0.16, z * 0.16, 953)
                cmat = "brown_wool" if cn > 0.68 else ("nether_bricks" if cn < 0.28 else "terracotta")
                for y in range(73, 76):
                    if is_corner:
                        self.put((x, y, z), state("black_concrete"))
                    elif is_side or is_back:
                        self.put((x, y, z), state("black_concrete" if (y == 73 and x % 4 == 0) else cmat))
                    else:
                        self.put((x, y, z), state("air"))
                # Corrugated steel container roof (`Y=76`)
                self.emit_framed_part(x, 76, z, "up", (10, 10, 10, 10), "black_concrete" if is_corner else self._metal_roof_mat(x, z, 955))
        # Swung-open heavy container double doors folded back at `X=-4202` on `Z=2248` and `Z=2252`!
        for dz, face in ((cz0, "south"), (cz1, "north")):
            for dx in (-4202, -4201):
                self.struct_cols.add((dx, dz))
                for y in (73, 74, 75):
                    self.emit_framed_part(dx, y, dz, face, (4, 4, 4, 4), "black_concrete" if y == 73 else "terracotta")

        # 2. Closed 20-ft Weathered Olive-Drab Shipping Container (`X[-4218..-4205], Z[2259..2263]`)
        kx0, kx1, kz0, kz1 = -4218, -4205, 2259, 2263
        for x in range(kx0, kx1 + 1):
            for z in range(kz0, kz1 + 1):
                self.struct_cols.add((x, z))
                is_edge = x in (kx0, kx1) or z in (kz0, kz1)
                is_corner = x in (kx0, kx1) and z in (kz0, kz1)
                self.put((x, y0, z), state("stone_bricks" if is_corner else "andesite"))
                self.final_y[(x, z)] = y0
                kn = fbm(x * 0.16, z * 0.16, 961)
                kmat = "brown_wool" if kn > 0.72 else ("cyan_terracotta" if kn > 0.44 else "green_wool")
                for y in range(73, 76):
                    if is_corner:
                        self.put((x, y, z), state("black_concrete"))
                    elif is_edge:
                        self.put((x, y, z), state(kmat))
                    else:
                        self.put((x, y, z), state("air"))
                self.emit_framed_part(x, 76, z, "up", (10, 10, 10, 10), "black_concrete" if is_corner else self._metal_roof_mat(x, z, 963))
        # Steel vertical door locking bars on East end (`X=-4204, Z=2260, 2262`)
        for lz in (2260, 2262):
            for ly in (73, 74, 75):
                self.emit_post(-4204, ly, lz, "black_concrete", axis="y")
            self.struct_cols.add((-4204, lz))

        # 3. Compact Dark-Steel A-Frame Lifting Gantry Hoist (`X[-4197..-4189], Z[2251..2259], Y[72..79]`)
        # Straddles two spare locomotive wheelsets resting on timber cribbing (100% 6-connected!)
        gx0, gx1 = -4197, -4189
        gz0, gz1 = 2251, 2259
        for x in range(gx0, gx1 + 1):
            for z in range(gz0, gz1 + 1):
                self.put((x, y0, z), state("clay" if fbm(x * 0.25, z * 0.25, 967) > 0.65 else "smooth_stone"))
                self.final_y[(x, z)] = y0
        # Heavy concrete footings & vertical A-frame legs at X=-4197 & X=-4189, Z=2251 & Z=2259
        for lx in (gx0, gx1):
            for lz in (gz0, gz1):
                self.put((lx, 73, lz), state("stone_bricks"))
                for ly in range(74, 79):
                    self.put((lx, ly, lz), state("black_concrete"))
                self.struct_cols.add((lx, lz))
            # Side diagonal cross-braces & top tie beam along Z (`Z=2251..2259`, `Y=78`)
            for lz in range(gz0, gz1 + 1):
                self.put((lx, 78, lz), state("black_concrete"))
                if lz in (2252, 2258):
                    self.put((lx, 77, lz), state("black_concrete"))
        # Top heavy lifting I-beam (`X=-4197..-4189, Z=2255, Y=79` + `Y=78` end ties) + central hoist chain (`Y=76..78`)
        for lx in range(gx0, gx1 + 1):
            self.put((lx, 79, 2255), state("emerald_ore" if lx in (-4195, -4191) else "terracotta"))
            if lx in (gx0, gx1):
                self.put((lx, 78, 2255), state("black_concrete"))
        for hy in (76, 77, 78):
            self.emit_post(-4193, hy, 2255, "black_concrete", axis="y")
        self.put((-4193, 75, 2255), state("black_concrete"))
        # Two realistic Spare Locomotive Wheelsets on spruce timber cribbing (`X=-4194..-4192`, `Z=2253..2257`)
        for wx in (-4195, -4191):
            for wz in (2253, 2257):
                self.put((wx, 73, wz), state("black_wool"))
                self.put((wx, 74, wz), state("black_wool"))
                self.struct_cols.add((wx, wz))
            for wz in (2254, 2255, 2256):
                self.emit_post(wx, 73, wz, "cyan_terracotta", axis="z")
                self.struct_cols.add((wx, wz))

        # 4. Parked Weathered Soviet ZIL-130 Flatbed Utility Truck (`X[-4198..-4186], Z[2264..2268]`, facing East!)
        self._build_zil130_flatbed_truck(-4198, 2264)

        self.buildings_log.append({
            "name": "east_containers_hoist_and_zil130",
            "bbox": [-4218, -4186, 2248, 2268],
            "height_range": [y0, 79],
        })

    def _build_zil130_flatbed_truck(self, x0: int, z0: int):
        """Parked weathered Soviet ZIL-130 flatbed utility truck (`13x5`, facing East toward SE Gate)."""
        y0 = YARD_Y
        for dx in range(13):
            x = x0 + dx
            is_hood = dx >= 10
            is_cab = 7 <= dx <= 9
            is_bed = dx <= 6
            for dz in range(5):
                z = z0 + dz
                is_edge = dz in (0, 4)
                self.put((x, y0, z), state("clay" if (dx in (2, 10) and not is_edge) else "andesite"))
                self.final_y[(x, z)] = y0
                self.struct_cols.add((x, z))
                # Y=73: Heavy truck tires (`dx in (1, 2, 10, 11)` outer edges) & steel frame rails
                if is_edge and dx in (1, 2, 10, 11):
                    self.put((x, 73, z), state("black_wool"))
                elif dx in (0, 12) and not is_edge:
                    self.emit_framed_part(x, 73, z, "down", (7, 7, 7, 7), "black_concrete")
                elif dz in (1, 3):
                    self.emit_framed_part(x, 73, z, "down", (8, 8, 8, 8), "black_concrete")
                # Y=74: Classic Soviet cyan-grey ZIL-130 hood & cab + wooden drop-side flatbed
                if is_hood:
                    if dz in (1, 2, 3):
                        if dx == 12:
                            self.emit_framed_part(x, 74, z, "up", (11, 11, 11, 11), "gray_wool" if dz == 2 else "cyan_terracotta")
                        else:
                            self.put((x, 74, z), state("cyan_terracotta"))
                    elif dx == 10:
                        self.emit_framed_part(x, 74, z, "up", (9, 9, 9, 9), "cyan_terracotta")
                elif is_cab:
                    self.put((x, 74, z), state("cyan_terracotta" if dx != 8 else "gray_wool"))
                else:
                    self.put((x, 74, z), state("spruce_wood" if (is_edge or dx in (0, 6)) else "spruce_planks"))
                # Y=75..76: Glazed ZIL-130 cab & cargo bed load (weathered crates & spare timber!)
                if is_cab:
                    if dx == 9 or is_edge:
                        self.put((x, 75, z), state("cyan_terracotta" if (dx == 7 and is_edge) else "gray_stained_glass"))
                    else:
                        self.put((x, 75, z), state("black_concrete"))
                    ds = (4, 11, 11, 4) if dz == 0 else ((11, 4, 4, 11) if dz == 4 else (13, 13, 13, 13))
                    self.emit_framed_part(x, 76, z, "up", ds, "gray_wool" if dx == 8 else "cyan_terracotta")
                elif is_bed:
                    if is_edge or dx in (0, 6):
                        self.emit_framed_part(x, 75, z, "up", (8, 8, 8, 8), "spruce_planks")
                    elif dx in (2, 3, 4) and dz == 1:
                        self.put((x, 75, z), state("spruce_wood", axis="x"))
                    elif dx in (4, 5) and dz == 3:
                        self.put((x, 75, z), state("terracotta"))
        self.features["vehicles"] += 1

    def _build_east_gate_guardhouse_and_chicane(self):
        """Fortified Brick East Gate Guardhouse (`КПП`, `X[-4148..-4142], Z[2234..2239]`) +
        Sandbagged Checkpoint Chicane (`X[-4152..-4143], Z[2241..2258]`) keeping `Z=2245..2250` open!
        """
        y0 = YARD_Y
        gx0, gx1, gz0, gz1 = -4148, -4142, 2234, 2239
        for x in range(gx0, gx1 + 1):
            for z in range(gz0, gz1 + 1):
                self.struct_cols.add((x, z))
                is_w = x in (gx0, gx1) or z in (gz0, gz1)
                is_door = x == gx0 and z in (2236, 2237)
                is_win = (z == gz1 and -4146 <= x <= -4144) or (x == gx1 and z in (2236, 2237))
                self.put((x, y0, z), state("andesite" if is_w else "smooth_stone"))
                self.final_y[(x, z)] = y0
                if not is_w:
                    self.prop_exempt_cols.add((x, z))
                for y in range(73, 77):
                    if not is_w:
                        self.put((x, y, z), state("air"))
                    elif is_door and y <= 75:
                        self.put((x, y, z), state("air"))
                    elif is_door and y == 76:
                        self.put((x, y, z), state("black_concrete"))
                    elif is_win and y in (74, 75):
                        self.put((x, y, z), state("gray_stained_glass" if y == 74 else "iron_bars", **({} if y == 74 else {"waterlogged": "false"})))
                    elif y == 73:
                        self.put((x, y, z), state("andesite"))
                    else:
                        self.put((x, y, z), state(self._brick(x, y, z, 599)))
                rn = 77.7 - 0.14 * (z - gz0)
                rs = 77.7 - 0.14 * (z + 1 - gz0)
                ry = int(math.floor(0.5 * (rn + rs)))
                dn = max(2, min(16, int(round((rn - ry) * 16))))
                ds = max(2, min(16, int(round((rs - ry) * 16))))
                self.emit_framed_part(x, ry, z, "up", (dn, ds, ds, dn), self._metal_roof_mat(x, z, 899))

        # Sandbagged Firing Bunker flanking South side of East Gate road (`Z=2252..2257`, leaving `Z=2245..2250` wide open!)
        for bz in (2241, 2242, 2243, 2252, 2253, 2254, 2255, 2256):
            self.put((-4148, 73, bz), state("sponge"))
            if bz in (2242, 2253, 2254, 2255):
                self.emit_framed_part(-4148, 74, bz, "up", (9, 9, 9, 9), "sponge")
            self.struct_cols.add((-4148, bz))
        for bx in (-4151, -4150, -4149):
            self.put((bx, 73, 2256), state("sponge"))
            if bx == -4150:
                self.emit_framed_part(bx, 74, 2256, "up", (8, 8, 8, 8), "sponge")
            self.struct_cols.add((bx, 2256))

        self.buildings_log.append({
            "name": "east_gate_guardhouse_kpp",
            "bbox": [gx0, gx1, gz0, gz1],
            "height_range": [y0, 78],
        })

    def _build_fence_pier(self, x: int, z: int, *, tall: bool = False, hazard: bool = False):
        """Beveled reinforced concrete PO-2 corner / gate pier."""
        y0 = YARD_Y
        self.put((x, y0, z), state("stone_bricks"))
        self.final_y[(x, z)] = y0
        self.struct_cols.add((x, z))
        top_y = 77 if tall else 75
        for y in range(73, top_y):
            if hazard and y in (73, 74, 75):
                self.put((x, y, z), state("emerald_ore" if y % 2 == 1 else "black_concrete"))
            else:
                self.put((x, y, z), state("andesite" if y == 73 else "stone_bricks"))
        self.emit_framed_part(x, top_y, z, "up", (8, 8, 8, 8), "gray_wool")

    def _build_complete_perimeter_fence(self):
        """Continuous 4-sided 3D volumetric PO-2 concrete perimeter fence enclosing the ENTIRE depot compound:
        - North (`Z=2194`, `X=-4345..-4140`) with fortified tactical north breach (`X=-4275..-4266`)
        - East  (`X=-4140`, `Z=2194..2278`) with wide East Vehicle Gate (`Z=2241..2253`) & swung-open leaves
        - South (`Z=2278`, `X=-4345..-4140`) connecting seamlessly into BOTH South Workshop corners (`-4306` & `-4250`),
          with fortified SE vehicle/pedestrian gate (`X=-4197..-4185`)
        - West  (`X=-4345`, `Z=2194..2278`) with wide open West Railway Gate Portal (`Z=2223..2235`) flanked by
          heavy hazard-striped piers & swung-open steel gate leaves (leaving BOTH tracks 100% unobstructed!)
        """
        # 1. Four heavy corner piers
        for cx, cz in ((-4345, 2194), (-4140, 2194), (-4140, 2278), (-4345, 2278)):
            self._build_fence_pier(cx, cz, tall=False)

        # 2. NORTH PERIMETER (`Z=2194`, `X=-4344..-4141`, fortified north breach at `X=-4275..-4266`)
        self._build_po2_fence_segment(-4344, 2194, "x", 68, "north", broken_ends=False)   # -4344..-4277
        self._build_fence_pier(-4276, 2194, tall=False)
        self._build_fence_pier(-4265, 2194, tall=False)
        self._build_po2_fence_segment(-4264, 2194, "x", 124, "north", broken_ends=False)  # -4264..-4141

        # 3. EAST PERIMETER (`X=-4140`, `Z=2195..2277`, wide East Vehicle Gate at `Z=2241..2253`)
        self._build_po2_fence_segment(-4140, 2195, "z", 45, "east", broken_ends=False)    # 2195..2239
        self._build_fence_pier(-4140, 2240, tall=True, hazard=True)
        self._build_fence_pier(-4140, 2254, tall=True, hazard=True)
        # Swung-open East Gate steel leaves folded inward along `Z=2240` & `Z=2254` (`X=-4143..-4141`)
        for gz, face in ((2240, "south"), (2254, "north")):
            for gx in (-4143, -4142, -4141):
                self.struct_cols.add((gx, gz))
                for gy in range(73, 77):
                    self.emit_framed_part(gx, gy, gz, face, (4, 4, 4, 4), "black_concrete" if gy in (73, 76) else "redstone_ore")
        self._build_po2_fence_segment(-4140, 2255, "z", 23, "east", broken_ends=False)    # 2255..2277

        # 4. WEST PERIMETER (`X=-4345`, `Z=2195..2277`, wide open West Railway Gate Portal at `Z=2223..2235`)
        self._build_po2_fence_segment(-4345, 2195, "z", 26, "west", broken_ends=False)    # 2195..2220
        # Heavy 2x2 hazard-striped Railway Gate piers (`X=-4345..-4344`, `Z=2221..2222` & `Z=2236..2237`)!
        for px in (-4345, -4344):
            for pz in (2221, 2222, 2236, 2237):
                self._build_fence_pier(px, pz, tall=True, hazard=(pz in (2222, 2236)))
        # Swung-open rusted steel railway gate leaves folded cleanly parallel along `Z=2222` & `Z=2236` (`X=-4343..-4339`)
        # leaving BOTH railway tracks (`Z=2226..2228`, `Z=2230..2232`) and shoulders (`Z=2223..2235`) 100% OPEN!
        for gz, face in ((2222, "south"), (2236, "north")):
            for gx in range(-4343, -4338):
                self.struct_cols.add((gx, gz))
                for gy in range(73, 77):
                    dmat = "black_concrete" if (gy in (73, 76) or gx in (-4343, -4339)) else "redstone_ore"
                    self.emit_framed_part(gx, gy, gz, face, (4, 4, 4, 4), dmat)
        self._build_po2_fence_segment(-4345, 2238, "z", 40, "west", broken_ends=False)    # 2238..2277

        # 5. SOUTH PERIMETER (`Z=2278`, `X=-4344..-4141`), tying seamlessly into BOTH South Workshop corners!
        # (a) SW Wing: `X=-4344..-4307` + corner pier `(-4306, 2278)` + short north wing `X=-4306, Z=2276..2277` -> Workshop SW corner `(-4306, 2275)`!
        self._build_po2_fence_segment(-4344, 2278, "x", 38, "south", broken_ends=False)   # -4344..-4307
        self._build_fence_pier(-4306, 2278, tall=False)
        self._build_po2_fence_segment(-4306, 2276, "z", 2, "west", broken_ends=False)     # ties straight into (-4306, 2275)!
        # (b) SE Wing: short south wing `X=-4250, Z=2276..2277` from Workshop SE corner `(-4250, 2275)` -> pier `(-4250, 2278)` -> east!
        self._build_po2_fence_segment(-4250, 2276, "z", 2, "east", broken_ends=False)     # ties straight into (-4250, 2275)!
        self._build_fence_pier(-4250, 2278, tall=False)
        self._build_po2_fence_segment(-4249, 2278, "x", 51, "south", broken_ends=False)   # -4249..-4199
        # Fortified wide South-East vehicle/pedestrian gate (`X=-4197..-4185`, piers at `-4198` & `-4184`)
        self._build_fence_pier(-4198, 2278, tall=True, hazard=True)
        self._build_fence_pier(-4184, 2278, tall=True, hazard=True)
        self._build_po2_fence_segment(-4183, 2278, "x", 43, "south", broken_ends=False)   # -4183..-4141

    def _build_floodlight_mast(self, bx: int, bz: int, height: int = 13):
        if (bx, bz) in self.struct_cols or (bx, bz) in self.rail_cols:
            return
        y0 = YARD_Y
        self.put((bx, y0, bz), state("gray_wool"))
        self.put((bx, y0 + 1, bz), state("andesite"))
        self.put((bx, y0 + 2, bz), state("stone_bricks"))
        for dy in range(3, height + 1):
            self.emit_post(bx, y0 + dy, bz, "black_concrete" if dy % 3 == 0 else "cyan_terracotta", axis="y")
        top_y = y0 + height + 1
        for dx in (-1, 0, 1):
            self.emit_framed_part(bx + dx, top_y, bz, "up", (6, 6, 6, 6), "black_concrete" if dx == 0 else "gray_stained_glass")
        self.place_cable(bx + 1, y0 + 1, bz, axis="y", mount="wall_west")
        self.struct_cols.add((bx, bz))
        self.features["floodlight_masts"] += 1

    def _build_po2_fence_segment(self, x0: int, z0: int, axis: str, length: int, facing: str, broken_ends: bool = False):
        for i in range(length):
            cx = x0 + (i if axis == "x" else 0)
            cz = z0 + (i if axis == "z" else 0)
            if (cx, cz) in self.struct_cols or (cx, cz) in self.rail_cols:
                continue
            gy = YARD_Y
            self.put((cx, gy, cz), state("stone_bricks" if i % 5 == 0 else "gray_wool"))
            self.final_y[(cx, cz)] = gy
            self.struct_cols.add((cx, cz))
            if broken_ends and i == 0:
                self.emit_framed_part(cx, gy + 1, cz, "up", (6, 6, 13, 13), "stone_bricks")
                continue
            if broken_ends and i == length - 1:
                self.emit_framed_part(cx, gy + 1, cz, "up", (12, 12, 5, 5), "stone_bricks")
                continue
            if i % 5 == 0:
                # Beveled concrete fence pier with barbed wire crown (`sfz_tiesiwang`)
                self.put((cx, gy + 1, cz), state("stone_bricks"))
                self.put((cx, gy + 2, cz), state("stone_bricks"))
                self.put((cx, gy + 3, cz), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
                self.prop_log.append({
                    "id": "sfz_tiesiwang",
                    "pos": [cx, gy + 3, cz],
                    "facing": facing,
                    "site": "po2_fence_wire",
                    "proxy_cells": 1,
                })
                self._add_prop_proxies("sfz_tiesiwang", (cx, gy + 3, cz), facing)
                self.features["zcraft_props_placed"] += 1
            else:
                self.put((cx, gy + 1, cz), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((cx, gy + 2, cz), state("zcraft_decorations:sovitwalltop", facing=facing))
                self.features["po2_fence_panels"] += 1
        self.features["po2_fence_segments"] += 1

    # ------------------------------------------------------------------
    # PHASE 8: GROUNDED ZCRAFT PROPS (~140+ INTERIORS, CAMP, YARD & FLOOR CLUTTER)
    # ------------------------------------------------------------------
    def _add_prop_proxies(self, pid: str, anchor: tuple[int, int, int], facing: str):
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        rel_cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}
        ax, ay, az = anchor
        for dx, dy, dz in sorted(rel_cells):
            if dy < 0 or (dx, dy, dz) == (0, 0, 0):
                continue
            q = (ax + dx, ay + dy, az + dz)
            be = {
                "id": (8, "zcraft_decorations:collision_proxy"),
                "x": (3, q[0]),
                "y": (3, q[1]),
                "z": (3, q[2]),
                "Origin": (4, packed_position(anchor)),
                "BlockName": (8, pid),
                "Facing": (1, DIRECTION[facing]),
            }
            self.put(q, state("zcraft_decorations:collision_proxy"), be)

    def place_zcraft_prop(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "north",
        *,
        pad_mat: str = "stone",
        site: str = "",
        floor_y_override: int | None = None,
        allow_exempt: bool = False,
    ) -> bool:
        assert pid in ALLOWED_ZCRAFT_IDS and pid not in FORBIDDEN_ZCRAFT_IDS, f"Unapproved ZCraft ID: {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Missing FULL collision shape in ZCraft cache: {sk}"
        rel_cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        if (x, z) not in self.final_y:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "anchor_not_editable"})
            return False

        base_cols = {(x + dx, z + dz) for dx, dy, dz in rel_cells if dy == 0}
        for c in base_cols:
            if c not in self.final_y:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "base_out_of_bounds"})
                return False
            if c in self.rail_cols and floor_y_override is None:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "hits_rail"})
                return False
            if c in self.struct_cols:
                if not (allow_exempt and (c in self.prop_exempt_cols or floor_y_override is not None)):
                    self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "hits_structure"})
                    return False

        if floor_y_override is not None:
            ground_y = floor_y_override
        else:
            ys = [self.final_y[c] for c in base_cols]
            if max(ys) - min(ys) > 0:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"uneven_floor:{min(ys)}..{max(ys)}"})
                return False
            ground_y = ys[0]

        anchor_y = ground_y + 1
        anchor = (x, anchor_y, z)

        for bx, bz in base_cols:
            below_n = self.name((bx, ground_y, bz))
            if allow_exempt:
                if (
                    below_n in AIR | PLANTS | PASSABLE_RAILS
                    or below_n in (FRAME, POST)
                    or below_n.startswith("zcraft_decorations:")
                    or below_n.endswith("_stairs")
                ):
                    self.skipped_props.append({"id": pid, "pos": [bx, ground_y, bz], "reason": f"bad_exempt_floor:{below_n}"})
                    return False

        for dx, dy, dz in rel_cells:
            if dy < 0:
                continue
            q = (x + dx, anchor_y + dy, z + dz)
            if not (X0 <= q[0] <= X1 and Z0 <= q[2] <= Z1 and Y_MIN <= q[1] <= Y_MAX):
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": "out_of_bbox"})
                return False
            qn = self.name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": f"occupied:{qn}"})
                return False

        for bx, bz in sorted(base_cols):
            if not allow_exempt:
                self.put((bx, ground_y, bz), state(pad_mat))
                self.final_y[(bx, bz)] = ground_y
                self.struct_cols.add((bx, bz))

        self.put(anchor, state(f"zcraft_decorations:{pid}", facing=facing))
        self._add_prop_proxies(pid, anchor, facing)

        self.prop_log.append({
            "id": pid,
            "pos": list(anchor),
            "facing": facing,
            "site": site,
            "proxy_cells": sum(1 for _, dy, _ in rel_cells if dy >= 0) - 1,
        })
        self.features["zcraft_props_placed"] += 1
        return True

    def place_prop_near(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "north",
        *,
        pad_mat: str = "stone",
        site: str = "",
        search_r: int = 2,
        floor_y_override: int | None = None,
        allow_exempt: bool = False,
    ) -> bool:
        offsets = sorted(
            ((dx, dz) for dx in range(-search_r, search_r + 1) for dz in range(-search_r, search_r + 1)),
            key=lambda d: (d[0] * d[0] + d[1] * d[1], abs(d[0]), abs(d[1])),
        )
        saved_len = len(self.skipped_props)
        for dx, dz in offsets:
            del self.skipped_props[saved_len:]
            if self.place_zcraft_prop(
                pid,
                x + dx,
                z + dz,
                facing,
                pad_mat=pad_mat,
                site=site,
                floor_y_override=floor_y_override,
                allow_exempt=allow_exempt,
            ):
                return True
        del self.skipped_props[saved_len:]
        self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"no_valid_slot_r{search_r}"})
        return False

    def build_props_and_clutter(self):
        # ------------------------------------------------------------------
        # (a) Main Locomotive Depot Hall — Ground Floor (`Y=72` -> `Y=73`)
        # Strictly grouped into wall-backed bay clusters between pilasters (`Z=2207..2211` North,
        # `Z=2249..2253` South) + 2 localized trackside work clusters + roof-breach debris.
        # ZERO isolated mid-aisle props spaced in a row!
        # ------------------------------------------------------------------
        hall_ground = [
            # NORTH WALL BAYS (`Z=2207..2211`, pilasters every 8 blocks at -4308, -4300, -4292, -4284, -4276, -4268, -4260, -4252, -4244, -4236, -4228)
            # Bay NW-1 (`X=-4307..-4301`): Heavy locomotive repair bench cluster
            ("gong_zuo_tai_2", -4304, 2207, "south", "depot_north_bay_1"),
            ("sfz_daxinggongjuxiang", -4301, 2207, "south", "depot_north_bay_1"),
            ("sfz_laji", -4303, 2209, "north", "depot_north_bay_1"),
            # Bay NW-2 (`X=-4299..-4293`): Blueprint & electrical diagnostics bay
            ("sfz_lantugongjutai", -4297, 2208, "south", "depot_north_bay_2"),
            ("dian_xiang_2", -4294, 2207, "south", "depot_north_bay_2"),
            ("sfz_gongjuxiang", -4296, 2209, "south", "depot_north_bay_2"),
            ("sfz_laji_3", -4298, 2209, "east", "depot_north_bay_2"),
            # Bay NW-3 (`X=-4291..-4285`): Metal parts shelving & tool storage bay
            ("sfz_tiejiazi_1", -4290, 2207, "south", "depot_north_bay_3"),
            ("sfz_tiejiazi_2", -4289, 2207, "south", "depot_north_bay_3"),
            ("sfz_duidiepeijianxiang", -4287, 2208, "south", "depot_north_bay_3"),
            ("sfz_peijianxiang", -4286, 2209, "west", "depot_north_bay_3"),
            # Bay N-4 (`X=-4283..-4277`): Generator, gas cylinders & oil supply bay
            ("sfz_fadianji", -4281, 2207, "south", "depot_north_bay_4"),
            ("qi_guan_1", -4278, 2207, "south", "depot_north_bay_4"),
            ("sfz_youtong", -4283, 2209, "south", "depot_north_bay_4"),
            ("sfz_dishangdeqiyoutong", -4282, 2210, "north", "depot_north_bay_4"),
            # (Bay N-5 X=-4275..-4269 kept clear for North tactical exterior door at X=-4272..-4269!)
            # Bay N-6 (`X=-4267..-4261`): Lockers & switchgear beside crossover/door
            ("dian_xiang_1", -4266, 2207, "south", "depot_north_bay_6"),
            ("tie_gui_2", -4264, 2207, "south", "depot_north_bay_6"),
            ("tie_gui_2", -4263, 2207, "south", "depot_north_bay_6"),
            ("sfz_lajitong", -4262, 2207, "south", "depot_north_bay_6"),
            ("sfz_laji_5", -4264, 2209, "west", "depot_north_bay_6"),
            # Bay NE-7 (`X=-4259..-4253`): Crated spare parts staging bay
            ("wu_zi_xiang_1", -4256, 2207, "south", "depot_north_bay_7"),
            ("sfz_cangkuxiangzi", -4256, 2209, "south", "depot_north_bay_7"),
            ("sfz_lajidai", -4253, 2209, "north", "depot_north_bay_7"),
            # Bay NE-8 (`X=-4251..-4245`): Pallet & pallet-jack dispatch bay
            ("sfz_diancangbandui", -4249, 2207, "south", "depot_north_bay_8"),
            ("sfz_mutouxiangzi", -4247, 2207, "south", "depot_north_bay_8"),
            ("di_niu_1", -4246, 2210, "west", "depot_north_bay_8"),
            ("sfz_shuipinglaji", -4248, 2210, "east", "depot_north_bay_8"),
            # Bay NE-9 (`X=-4243..-4237`): Tire & steel rack bay (clear of NE stair at X=-4234..-4228!)
            ("sfz_tiejiazi_1", -4242, 2207, "south", "depot_north_bay_9"),
            ("sfz_luntai_2", -4240, 2207, "south", "depot_north_bay_9"),
            ("sfz_youtong", -4238, 2207, "south", "depot_north_bay_9"),
            ("sfz_laji_4", -4240, 2209, "south", "depot_north_bay_9"),

            # SOUTH WALL BAYS (`Z=2249..2253`, clear of Workshop door X=-4294..-4291 and Refuge door X=-4266..-4264!)
            # Bay SW-1 (`X=-4307..-4301`): Mechanic overhaul bench & tool chest
            ("gong_zuo_tai_2", -4304, 2253, "north", "depot_south_bay_1"),
            ("sfz_daxinggongjuxiang", -4301, 2253, "north", "depot_south_bay_1"),
            ("sfz_laji", -4303, 2251, "south", "depot_south_bay_1"),
            # Bay SW-2 (`X=-4289..-4285`): Blueprint bench & parts rack east of Workshop door
            ("sfz_lantugongjutai", -4287, 2252, "north", "depot_south_bay_2"),
            ("sfz_tiejiazi_1", -4289, 2253, "north", "depot_south_bay_2"),
            ("sfz_tiejiazi_2", -4285, 2253, "north", "depot_south_bay_2"),
            ("sfz_laji_3", -4286, 2251, "north", "depot_south_bay_2"),
            # Bay S-3 (`X=-4283..-4277`): Supply crates & compressed gas bay
            ("wu_zi_xiang_7", -4280, 2253, "north", "depot_south_bay_3"),
            ("sfz_dianping", -4282, 2251, "north", "depot_south_bay_3"),
            ("sfz_dishangmeiqiguan", -4278, 2251, "east", "depot_south_bay_3"),
            # Bay S-4 (`X=-4275..-4269`): Electrical cabinet, lockers & bin west of Refuge door
            ("dian_xiang_5", -4274, 2253, "north", "depot_south_bay_4"),
            ("tie_gui_2", -4272, 2253, "north", "depot_south_bay_4"),
            ("sfz_lajitong", -4271, 2253, "north", "depot_south_bay_4"),
            ("sfz_laji_4", -4272, 2251, "west", "depot_south_bay_4"),
            # Bay SE-5 (`X=-4259..-4253`): Heavy stacked pallets bay
            ("sfz_diancangbandui_2", -4256, 2253, "north", "depot_south_bay_5"),
            ("sfz_mutouxiangzi", -4253, 2253, "north", "depot_south_bay_5"),
            ("sfz_zhixiang", -4254, 2251, "north", "depot_south_bay_5"),
            # Bay SE-6 (`X=-4251..-4245`): Backup generator & oil drums bay
            ("sfz_fadianji", -4248, 2253, "north", "depot_south_bay_6"),
            ("sfz_youtong", -4250, 2253, "north", "depot_south_bay_6"),
            ("sfz_youtong", -4246, 2253, "north", "depot_south_bay_6"),
            ("sfz_lajidai", -4247, 2251, "south", "depot_south_bay_6"),
            # Bay SE-7 (`X=-4243..-4231`): Stepladder, tires & crate cluster near East portal
            ("ti_zi_1", -4240, 2253, "north", "depot_south_bay_7"),
            ("sfz_luntai_2", -4237, 2253, "north", "depot_south_bay_7"),
            ("sfz_cangkuxiangzi", -4233, 2253, "north", "depot_south_bay_7"),
            ("sfz_shuipinglaji", -4238, 2251, "east", "depot_south_bay_7"),

            # TWO LOCALIZED TRACKSIDE ACTIVITY CLUSTERS (physically anchored to locomotive & boxcar!)
            # Cluster A: TEM2 Locomotive Pit-Side Oil & Tool Service Station (right beside locomotive hood!)
            ("sfz_youtong", -4288, 2223, "south", "depot_loco_service"),
            ("sfz_dishangdeqiyoutong", -4287, 2223, "north", "depot_loco_service"),
            ("sfz_gongjuxiang", -4286, 2223, "south", "depot_loco_service"),
            ("sfz_laji_4", -4287, 2222, "east", "depot_loco_service"),
            # Cluster B: Freight Boxcar Unloading Staging Group (right beside boxcar south boarding ramp at X=-4242..-4240!)
            ("sfz_mutouxiangzi", -4245, 2236, "north", "depot_boxcar_unload"),
            ("sfz_zhixiang", -4244, 2236, "north", "depot_boxcar_unload"),
            ("sfz_mutouxiangzi", -4245, 2237, "east", "depot_boxcar_unload"),
            ("sfz_lajidai", -4244, 2237, "south", "depot_boxcar_unload"),
            # Roof Breach Fallen Debris Fan (strictly beneath SW roof breach at X=-4288..-4278, Z=2238..2244!)
            ("sfz_dishangsanluodezhuantou", -4285, 2240, "north", "depot_roof_breach_debris"),
            ("sfz_dishangsanluodemuban", -4282, 2239, "east", "depot_roof_breach_debris"),
            ("sfz_dishangsanluodezhuantou", -4284, 2242, "west", "depot_roof_breach_debris"),
            ("sfz_laji_3", -4281, 2241, "south", "depot_roof_breach_debris"),
        ]
        for pid, px, pz, facing, site in hall_ground:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        # ------------------------------------------------------------------
        # (b) Inside Walkable Freight Boxcar (`Y=74` -> `Y=75`, tucked cleanly along `Z=2232` leaving `Z=2231` open!)
        # ------------------------------------------------------------------
        boxcar_props = [
            ("sfz_mutouxiangzi", -4250, 2232, "north", "freight_boxcar"),
            ("sfz_mutouxiangzi", -4249, 2232, "north", "freight_boxcar"),
            ("sfz_zhixiang", -4247, 2232, "north", "freight_boxcar"),
            ("sfz_youtong", -4245, 2232, "north", "freight_boxcar"),
            ("sfz_peijianxiang", -4236, 2232, "north", "freight_boxcar"),
            ("sfz_gongjuxiang", -4234, 2232, "north", "freight_boxcar"),
            ("sfz_laji_4", -4232, 2232, "west", "freight_boxcar"),
            ("sfz_lajidai", -4248, 2231, "east", "freight_boxcar"),
        ]
        for pid, px, pz, facing, site in boxcar_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=74, allow_exempt=True)

        # ------------------------------------------------------------------
        # (c) 2nd-Floor Galleries & Offices (`Y=79` deck -> `Y=80` props!)
        # Every bay between pilasters along back walls (`Z=2207..2209` North, `Z=2251..2253` South)
        # has a tight wall-backed equipment/storage/firing-perch cluster; 2-block walkable aisle along railing stays 100% open!
        # ------------------------------------------------------------------
        gallery_props = [
            # NORTH DISPATCHER OFFICE (`X[-4298..-4286], Z[2207..2211]`) — flush against North wall `Z=2206`!
            ("sfz_zhuozi_5", -4296, 2207, "south", "north_gallery_office"),
            ("sfz_dengzi", -4296, 2208, "north", "north_gallery_office"),
            ("sfz_laoshishouyinji", -4298, 2207, "south", "north_gallery_office"),
            ("sfz_wenjiangui", -4289, 2207, "south", "north_gallery_office"),
            ("sfz_wenjiangui", -4288, 2207, "south", "north_gallery_office"),
            ("sfz_baoxiangui", -4287, 2207, "south", "north_gallery_office"),
            ("sfz_lajitong", -4290, 2207, "south", "north_gallery_office"),
            ("sfz_sanluodebaozhi", -4293, 2209, "north", "north_gallery_office"),
            # NORTH GALLERY BAYS (`Z=2207..2209`, leaving `Z=2210..2213` wide walkable path!)
            # NW bay (`X=-4307..-4301`): Electrical cabinet & rack flush against North wall
            ("dian_xiang_1", -4306, 2207, "south", "north_gallery_bay1"),
            ("sfz_tiejiazi_1", -4304, 2207, "south", "north_gallery_bay1"),
            ("sfz_mutouxiangzi", -4302, 2207, "south", "north_gallery_bay1"),
            ("sfz_laji_3", -4303, 2209, "east", "north_gallery_bay1"),
            # Mid-West bay (`X=-4283..-4277`): Parts shelves & toolbox bay
            ("sfz_tiejiazi_1", -4282, 2207, "south", "north_gallery_bay2"),
            ("sfz_tiejiazi_2", -4281, 2207, "south", "north_gallery_bay2"),
            ("sfz_gongjuxiang", -4279, 2207, "south", "north_gallery_bay2"),
            ("sfz_peijianxiang", -4278, 2207, "south", "north_gallery_bay2"),
            ("sfz_laji", -4280, 2209, "north", "north_gallery_bay2"),
            # Center-West bay (`X=-4275..-4269`): Sandbagged firing perch overlooking TEM2 locomotive!
            ("sfz_xiao_sha_qiang", -4273, 2212, "south", "north_gallery_perch"),
            ("sfz_xiao_sha_qiang", -4271, 2212, "south", "north_gallery_perch"),
            ("sfz_csdanyaoxiang", -4273, 2207, "south", "north_gallery_perch"),
            ("sfz_mutouxiangzi", -4271, 2207, "south", "north_gallery_perch"),
            ("sfz_laji_4", -4272, 2209, "west", "north_gallery_perch"),
            # Center-East bay (`X=-4259..-4253`): Switchgear & oil drum cluster
            ("dian_xiang_5", -4258, 2207, "south", "north_gallery_bay4"),
            ("sfz_youtong", -4256, 2207, "south", "north_gallery_bay4"),
            ("sfz_zhixiang", -4254, 2207, "south", "north_gallery_bay4"),
            ("sfz_lajidai", -4255, 2209, "west", "north_gallery_bay4"),
            # East-Mid bay (`X=-4251..-4245`): Crew lockers & crate bay
            ("tie_gui_2", -4250, 2207, "south", "north_gallery_bay5"),
            ("tie_gui_2", -4249, 2207, "south", "north_gallery_bay5"),
            ("sfz_cangkuxiangzi", -4246, 2207, "south", "north_gallery_bay5"),
            ("sfz_laji_5", -4248, 2209, "north", "north_gallery_bay5"),
            # East bay (`X=-4243..-4237`): Pallet & spare cargo bay overlooking Freight Boxcar
            ("sfz_diancangbandui", -4241, 2207, "south", "north_gallery_bay6"),
            ("sfz_mutouxiangzi", -4238, 2207, "south", "north_gallery_bay6"),
            ("sfz_shuipinglaji", -4240, 2209, "east", "north_gallery_bay6"),

            # SOUTH FOREMAN OFFICE (`X[-4258..-4246], Z[2249..2253]`) — flush against South wall `Z=2254`!
            ("sfz_zhuozi_5", -4255, 2253, "north", "south_gallery_office"),
            ("sfz_dengzi", -4255, 2252, "south", "south_gallery_office"),
            ("sfz_shouyinji", -4258, 2253, "north", "south_gallery_office"),
            ("sfz_wenjiangui", -4249, 2253, "north", "south_gallery_office"),
            ("sfz_xiaowenjiangui", -4248, 2253, "north", "south_gallery_office"),
            ("sfz_baoxiangui", -4247, 2253, "north", "south_gallery_office"),
            ("sfz_lajitong", -4250, 2253, "north", "south_gallery_office"),
            ("sfz_sanluodebaozhi", -4252, 2251, "south", "south_gallery_office"),
            # SOUTH GALLERY BAYS (`Z=2251..2253`, leaving `Z=2247..2250` wide walkable path!)
            # SW bay (`X=-4307..-4301`): Crew lockers & toolbox bay
            ("tie_gui_2", -4306, 2253, "north", "south_gallery_bay1"),
            ("tie_gui_2", -4305, 2253, "north", "south_gallery_bay1"),
            ("sfz_gongjuxiang", -4303, 2253, "north", "south_gallery_bay1"),
            ("sfz_laji", -4304, 2251, "south", "south_gallery_bay1"),
            # Mid-West bay (`X=-4299..-4293`): Storage racks & crates
            ("sfz_tiejiazi_1", -4298, 2253, "north", "south_gallery_bay2"),
            ("sfz_tiejiazi_2", -4297, 2253, "north", "south_gallery_bay2"),
            ("sfz_mutouxiangzi", -4295, 2253, "north", "south_gallery_bay2"),
            ("sfz_zhixiang", -4294, 2253, "north", "south_gallery_bay2"),
            ("sfz_laji_3", -4296, 2251, "west", "south_gallery_bay2"),
            # Roof-Breach bay (`X=-4291..-4277`): Firing perch & fallen rubble under roof breach
            ("sfz_xiao_sha_qiang", -4288, 2248, "north", "south_gallery_perch"),
            ("sfz_xiao_sha_qiang", -4286, 2248, "north", "south_gallery_perch"),
            ("sfz_csdanyaoxiang", -4288, 2253, "north", "south_gallery_perch"),
            ("sfz_dishangsanluodezhuantou", -4282, 2251, "north", "south_gallery_perch"),
            ("sfz_dishangsanluodemuban", -4280, 2252, "east", "south_gallery_perch"),
            # Center-West bay (`X=-4275..-4269`): Electrical cabinet, drums & bin
            ("dian_xiang_5", -4274, 2253, "north", "south_gallery_bay4"),
            ("sfz_youtong", -4272, 2253, "north", "south_gallery_bay4"),
            ("sfz_youtong", -4271, 2253, "north", "south_gallery_bay4"),
            ("sfz_lajitong", -4270, 2253, "north", "south_gallery_bay4"),
            ("sfz_laji_4", -4272, 2251, "west", "south_gallery_bay4"),
            # East bay 1 (`X=-4243..-4237`): Crates & parts storage
            ("sfz_cangkuxiangzi", -4241, 2253, "north", "south_gallery_bay5"),
            ("sfz_peijianxiang", -4238, 2253, "north", "south_gallery_bay5"),
            ("sfz_lajidai", -4240, 2251, "north", "south_gallery_bay5"),
            # East bay 2 (`X=-4235..-4229`): Shelving & drum cluster
            ("sfz_tiejiazi_1", -4234, 2253, "north", "south_gallery_bay6"),
            ("sfz_youtong", -4232, 2253, "north", "south_gallery_bay6"),
            ("sfz_mutouxiangzi", -4230, 2253, "north", "south_gallery_bay6"),
            ("sfz_shuipinglaji", -4232, 2251, "east", "south_gallery_bay6"),
        ]
        for pid, px, pz, facing, site in gallery_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=79, allow_exempt=True)

        # ------------------------------------------------------------------
        # (d) South Repair Workshop (West Half: `X[-4305..-4279], Z[2256..2274]`, `Y=72` -> `Y=73`)
        # Central drive-through corridor `X=-4295..-4286` stays wide open; tight mechanic bays flush to West, North & East walls!
        # ------------------------------------------------------------------
        workshop_props = [
            # West Mechanic Wall (`X=-4305`, flush to West brick wall!)
            ("gong_zuo_tai_2", -4305, 2259, "east", "south_workshop_west_bay"),
            ("sfz_daxinggongjuxiang", -4305, 2262, "east", "south_workshop_west_bay"),
            ("sfz_lantugongjutai", -4305, 2265, "east", "south_workshop_west_bay"),
            ("dian_xiang_2", -4305, 2269, "east", "south_workshop_west_bay"),
            ("sfz_fadianji", -4303, 2274, "north", "south_workshop_sw_power"),
            ("sfz_youtong", -4305, 2273, "east", "south_workshop_sw_power"),
            ("sfz_dishangdeqiyoutong", -4305, 2272, "east", "south_workshop_sw_power"),
            ("sfz_laji", -4302, 2261, "north", "south_workshop_trash"),
            ("sfz_dishangsanluodemuban", -4302, 2268, "east", "south_workshop_trash"),
            # North-West Wall Parts Rack (`Z=2255`, flush to solid North brick wall `Z=2254`!)
            ("sfz_tiejiazi_1", -4302, 2255, "south", "south_workshop_nw_rack"),
            ("sfz_tiejiazi_2", -4301, 2255, "south", "south_workshop_nw_rack"),
            ("sfz_peijianxiang", -4299, 2255, "south", "south_workshop_nw_rack"),
            # North-East Wall Spare Parts & Tool Bay (`X=-4284..-4279, Z=2255..2261`, flush to North & East walls!)
            ("sfz_duidiepeijianxiang", -4283, 2256, "south", "south_workshop_ne_bay"),
            ("wu_zi_xiang_3", -4281, 2255, "south", "south_workshop_ne_bay"),
            ("sfz_tiejiazi_1", -4279, 2257, "west", "south_workshop_ne_bay"),
            ("sfz_tiejiazi_2", -4279, 2258, "west", "south_workshop_ne_bay"),
            ("sfz_gongjuxiang", -4279, 2260, "west", "south_workshop_ne_bay"),
            ("sfz_laji_3", -4281, 2259, "south", "south_workshop_trash"),
            # South-East Tire, Oil & Pallet-Jack Bay (`X=-4284..-4279, Z=2268..2274`)
            ("sfz_luntai_2", -4279, 2268, "west", "south_workshop_se_bay"),
            ("sfz_luntai_2", -4279, 2270, "west", "south_workshop_se_bay"),
            ("sfz_youtong", -4279, 2272, "west", "south_workshop_se_bay"),
            ("you_tong_1", -4282, 2274, "north", "south_workshop_se_bay"),
            ("sfz_dianping", -4284, 2274, "north", "south_workshop_se_bay"),
            ("di_niu_1", -4297, 2272, "east", "south_workshop_se_bay"),
            ("sfz_laji_5", -4282, 2271, "west", "south_workshop_trash"),
            ("sfz_lajidai", -4294, 2273, "north", "south_workshop_trash"),
        ]
        for pid, px, pz, facing, site in workshop_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        # ------------------------------------------------------------------
        # (e) South Lived-In Stalker Refuge — 3 Cohesive Partitioned Rooms (`X[-4277..-4251], Z[2256..2274]`):
        #   * Room 1 (NW): Hearth & Mess Kitchen (`X[-4277..-4261], Z[2256..2264]`, around preserved `smoker`)
        #   * Room 2 (SW): Stalker Command, Radio & Stash Nook (`X[-4277..-4261], Z[2266..2274]`, around preserved `trapped_chest`)
        #   * Room 3 (East): Sleeping Quarters (`X[-4259..-4251], Z[2256..2274]`)
        # ------------------------------------------------------------------
        camp_props = [
            # ROOM 1: HEARTH & MESS KITCHEN (NW) — fridge + supply shelves + bin flush to West wall; dining table + chairs facing it!
            ("sfz_bingxiang", -4277, 2256, "east", "refuge_mess_kitchen"),
            ("sfz_tiejiazi_1", -4277, 2258, "east", "refuge_mess_kitchen"),
            ("sfz_tiejiazi_2", -4277, 2259, "east", "refuge_mess_kitchen"),
            ("sfz_lajitong", -4277, 2260, "east", "refuge_mess_kitchen"),
            ("sfz_zhuozi_5", -4272, 2262, "south", "refuge_mess_kitchen"),       # occupies (-4272,2262) & (-4271,2262)
            ("sfz_dengzi", -4272, 2263, "north", "refuge_mess_kitchen"),         # faces table north
            ("sfz_hongsedengzi", -4271, 2263, "north", "refuge_mess_kitchen"),   # faces table north
            ("sfz_dengzi", -4271, 2261, "south", "refuge_mess_kitchen"),         # faces table south (leaves -4270,2260 open in front of smoker!)
            ("sfz_dishangguantou_1", -4275, 2260, "north", "refuge_kitchen_clutter"),
            ("sfz_dishangguantou_2", -4270, 2263, "south", "refuge_kitchen_clutter"),
            ("sfz_sanluodeshiwu", -4273, 2262, "east", "refuge_kitchen_clutter"),

            # ROOM 2: STALKER COMMAND, RADIO & STASH NOOK (SW) — wall-backed command desk + radio + safe + preserved chest + weapon crates!
            ("sfz_zhuozi_5", -4277, 2269, "east", "refuge_command_nook"),        # flush to West wall `X=-4278`, Z=2268..2269, faces East!
            ("sfz_dengzi", -4276, 2268, "west", "refuge_command_nook"),          # faces desk west
            ("sfz_laoshishouyinji", -4277, 2267, "east", "refuge_command_nook"), # beside desk on West wall
            ("sfz_wenjiangui", -4277, 2270, "east", "refuge_command_nook"),      # flush to West wall
            ("sfz_lajitong", -4277, 2272, "east", "refuge_command_nook"),        # beside desk/filing
            # South wall stash group flanking preserved `minecraft:trapped_chest` at `(-4273, 73, 2274)`!
            ("sfz_baoxiangui", -4274, 2274, "north", "refuge_stash_wall"),       # safe flush against South wall beside chest
            ("sfz_wuqimuxiang", -4272, 2274, "north", "refuge_stash_wall"),      # weapon crate (-4272..-4271, 2274) flush to South wall
            ("sfz_csdanyaoxiang", -4270, 2274, "north", "refuge_stash_wall"),    # ammo box flush to South wall
            ("sfz_dakaideyiliaoxiang", -4269, 2274, "north", "refuge_stash_wall"),
            ("sfz_sanluodebaozhi", -4275, 2271, "north", "refuge_command_clutter"),
            ("sfz_laji_4", -4270, 2272, "west", "refuge_command_clutter"),

            # ROOM 3: SLEEPING QUARTERS (East: `X=-4259..-4251, Z=2255..2274`, central doorway corridor `Z=2264..2266` wide open!)
            # North sleeping bay (`Z=2255..2261`) — flush against North wall `Z=2254`!
            ("sfz_tiejiachuang", -4251, 2255, "north", "refuge_sleeping_north"),   # flush to East & North walls (Z=2255..2256)
            ("sfz_tiejiachuang_2", -4259, 2255, "north", "refuge_sleeping_north"), # flush to Partition & North walls (Z=2255..2256)
            ("tie_gui_2", -4256, 2255, "south", "refuge_sleeping_north"),          # metal locker flush to North wall `Z=2254`
            ("tie_gui_2", -4255, 2255, "south", "refuge_sleeping_north"),          # metal locker flush to North wall `Z=2254`
            ("sfz_dengshanbao", -4251, 2257, "west", "refuge_sleeping_north"),     # backpack right beside East bunk
            ("sfz_lvsebeibao", -4259, 2257, "east", "refuge_sleeping_north"),      # backpack right beside West bunk
            ("sfz_laji_5", -4254, 2257, "north", "refuge_sleeping_clutter"),
            ("sfz_shuipinglaji", -4251, 2260, "west", "refuge_sleeping_clutter"),
            # South sleeping & rest bay (`Z=2269..2274`)
            ("sfz_tiejiachuang", -4251, 2274, "south", "refuge_sleeping_south"),   # flush to East & South walls (Z=2273..2274)
            ("sfz_changshafa", -4259, 2272, "east", "refuge_sleeping_south"),      # sofa flush to West partition (Z=2271..2273)
            ("tie_gui_2", -4255, 2274, "north", "refuge_sleeping_south"),          # locker flush to South wall
            ("tie_gui_2", -4254, 2274, "north", "refuge_sleeping_south"),          # locker flush to South wall
            ("sfz_dengshanbao_2", -4251, 2272, "west", "refuge_sleeping_south"),   # backpack right beside South bunk
            ("sfz_lvsebeibao", -4257, 2274, "north", "refuge_sleeping_south"),     # backpack beside sofa/lockers
            ("sfz_daoxiadehongdengzi", -4256, 2271, "east", "refuge_sleeping_clutter"),
            ("sfz_laji_3", -4253, 2272, "south", "refuge_sleeping_clutter"),
        ]
        for pid, px, pz, facing, site in camp_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        # ------------------------------------------------------------------
        # (f) West Signal Tower 1F & 2F + West Generator Lean-To + West Watch Post
        # ------------------------------------------------------------------
        tower_1f = [
            ("dian_xiang_1", -4334, 2210, "east", "signal_tower_1f"),
            ("dian_xiang_5", -4334, 2214, "east", "signal_tower_1f"),
            ("dian_xiang_1", -4326, 2210, "east", "west_signal_switchgear"),
            ("dian_xiang_5", -4326, 2214, "east", "west_signal_switchgear"),
            ("sfz_wenjiangui", -4329, 2210, "south", "signal_tower_1f"),
            ("sfz_tiejiazi_1", -4330, 2210, "south", "signal_tower_1f"),
            ("sfz_gongjuxiang", -4331, 2214, "north", "signal_tower_1f"),
            ("sfz_laji_3", -4331, 2211, "west", "signal_tower_1f"),
            # West Generator Lean-To (`X[-4343..-4338], Z[2209..2215]`) — generator + wall-mounted cabinet + fuel drums!
            ("sfz_fadianji", -4341, 2211, "south", "west_generator_leanto"),
            ("dian_xiang_5", -4339, 2210, "south", "west_generator_leanto"),
            ("sfz_youtong", -4342, 2213, "east", "west_generator_leanto"),
            ("sfz_dishangdeqiyoutong", -4341, 2213, "north", "west_generator_leanto"),
            ("sfz_laji", -4339, 2213, "west", "west_generator_leanto"),
            # West Railway Gate Watch Post (`X[-4342..-4338], Z[2240..2243]`)
            ("sfz_csdanyaoxiang", -4341, 2240, "south", "west_watch_post"),
            ("sfz_mutouxiangzi", -4339, 2241, "west", "west_watch_post"),
            ("sfz_dishangguantou_1", -4340, 2242, "north", "west_watch_post"),
            ("sfz_laji_4", -4341, 2242, "east", "west_watch_post"),
        ]
        for pid, px, pz, facing, site in tower_1f:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        tower_2f = [
            ("sfz_zhuozi_5", -4330, 2211, "south", "signal_tower_2f"),
            ("sfz_dengzi", -4332, 2214, "south", "signal_tower_2f"),
            ("sfz_shouyinji", -4334, 2210, "south", "signal_tower_2f"),
            ("sfz_xiaowenjiangui", -4328, 2210, "west", "signal_tower_2f"),
            ("sfz_lajitong", -4329, 2210, "south", "signal_tower_2f"),
            ("sfz_laji_5", -4330, 2213, "east", "signal_tower_2f"),
        ]
        for pid, px, pz, facing, site in tower_2f:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=78, allow_exempt=True)

        # ------------------------------------------------------------------
        # (g) East Interiors: Water Tower, Coal Shed, Open Shipping Container, Fuel-Pump Booth & East Gate Guardhouse `КПП`!
        # ------------------------------------------------------------------
        east_interiors = [
            # Water Tower Pump Base
            ("sfz_youtong", -4174, 2208, "east", "water_tower_base"),
            ("sfz_gongjuxiang", -4170, 2208, "west", "water_tower_base"),
            ("sfz_laji", -4170, 2211, "north", "water_tower_base"),
            # Coal & Spare Parts Shed
            ("sfz_gangguandui", -4190, 2203, "south", "coal_parts_shed"),
            ("sfz_mubandui", -4188, 2206, "south", "coal_parts_shed"),
            ("sfz_diancangbandui", -4192, 2207, "south", "coal_parts_shed"),
            ("sfz_youtong", -4197, 2207, "south", "coal_parts_shed"),
            ("sfz_lajidai", -4202, 2208, "east", "coal_parts_shed"),
            # Walk-In Open Red-Oxide Shipping Container (`X[-4215..-4204], Z[2249..2251]` — shelves/crates along `Z=2249` leaving `Z=2250..2251` walkable!)
            ("sfz_tiejiazi_1", -4214, 2249, "south", "east_open_container"),
            ("sfz_tiejiazi_2", -4213, 2249, "south", "east_open_container"),
            ("sfz_mutouxiangzi", -4211, 2249, "south", "east_open_container"),
            ("sfz_peijianxiang", -4209, 2249, "south", "east_open_container"),
            ("sfz_gongjuxiang", -4207, 2249, "south", "east_open_container"),
            ("sfz_laji_4", -4214, 2251, "east", "east_open_container"),
            ("sfz_zhixiang", -4215, 2251, "east", "east_open_container"),
            # East Diesel Fueling Compound interior (`X[-4173..-4149], Z[2255..2271]`, drums & oil gear around cistern!)
            ("you_tong_1", -4168, 2266, "north", "east_fuel_compound"),
            ("sfz_youtong", -4171, 2268, "east", "east_fuel_compound"),
            ("sfz_youtong", -4170, 2269, "east", "east_fuel_compound"),
            ("sfz_dishangdeqiyoutong", -4166, 2269, "north", "east_fuel_compound"),
            ("sfz_youtong", -4161, 2268, "west", "east_fuel_compound"),
            ("sfz_laji_5", -4164, 2266, "south", "east_fuel_compound"),
            # East Brick Fuel-Pump Booth interior (`X[-4155..-4151], Z[2266..2270]`)
            ("dian_xiang_5", -4151, 2266, "west", "east_fuel_pump_booth"),
            ("sfz_gongjuxiang", -4152, 2270, "north", "east_fuel_pump_booth"),
            ("sfz_laji", -4153, 2269, "east", "east_fuel_pump_booth"),
            # East Gate Guardhouse `КПП` interior (`X[-4147..-4143], Z[2235..2238]`)
            ("sfz_zhuozi_5", -4145, 2235, "south", "east_gate_guardhouse"),
            ("sfz_dengzi", -4145, 2236, "north", "east_gate_guardhouse"),
            ("sfz_laoshishouyinji", -4143, 2235, "west", "east_gate_guardhouse"),
            ("dian_xiang_5", -4143, 2238, "west", "east_gate_guardhouse"),
            ("sfz_lajitong", -4146, 2238, "north", "east_gate_guardhouse"),
            ("sfz_laji_3", -4144, 2237, "east", "east_gate_guardhouse"),
        ]
        for pid, px, pz, facing, site in east_interiors:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        # ------------------------------------------------------------------
        # (h) Exterior Yard Functional Clusters (ZERO lone mid-yard electrical cabinets!)
        # ------------------------------------------------------------------
        exterior_props = [
            # WEST YARD — North-West Spare Sleeper & Rail Rack cluster
            ("sfz_mubandui", -4324, 2201, "south", "coarse_dirt", "west_rail_rack"),
            ("sfz_gangguandui", -4322, 2204, "south", "coarse_dirt", "west_rail_rack"),
            ("sfz_changcao", -4341, 2196, "north", "coarse_dirt", "west_yard_verge"),
            ("sfz_changcao", -4330, 2196, "east", "coarse_dirt", "west_yard_verge"),
            # WEST YARD — South-West Gravel Cargo Staging Pad (`X[-4342..-4318], Z[2258..2273]`)
            ("sfz_cangkuxiangzi", -4336, 2261, "south", "gravel", "west_sw_staging"),
            ("sfz_mutouxiangzi", -4334, 2263, "east", "gravel", "west_sw_staging"),
            ("wu_zi_xiang_1", -4327, 2262, "south", "gravel", "west_sw_staging"),
            ("sfz_diancangbandui", -4324, 2265, "north", "gravel", "west_sw_staging"),
            ("sfz_shuiniguan", -4337, 2268, "east", "gravel", "west_sw_staging"),
            ("sfz_shuiniguan", -4335, 2268, "east", "gravel", "west_sw_staging"),
            ("sfz_luntai_2", -4331, 2269, "north", "coarse_dirt", "west_sw_staging"),
            ("sfz_youtong", -4322, 2260, "west", "gravel", "west_sw_staging"),
            ("sfz_zawudui", -4321, 2270, "north", "coarse_dirt", "west_sw_staging"),
            ("sfz_dishangsanluodemuban", -4329, 2266, "east", "gravel", "west_sw_staging"),
            ("sfz_laji_4", -4333, 2265, "south", "gravel", "west_sw_staging"),
            ("sfz_changcao", -4342, 2274, "north", "coarse_dirt", "west_yard_verge"),
            ("sfz_changcao", -4316, 2274, "west", "coarse_dirt", "west_yard_verge"),
            # SOUTH PLAZA & WORKSHOP FLANKS
            ("sfz_ranhaodetietong", -4270, 2277, "south", "stone", "south_plaza"),
            ("sfz_xiao_sha_qiang", -4295, 2277, "south", "stone", "south_plaza"),
            ("sfz_xiao_sha_qiang", -4282, 2277, "south", "stone", "south_plaza"),
            ("sfz_luntai_2", -4309, 2266, "west", "stone", "south_west_flank"),
            ("sfz_youtong", -4309, 2268, "west", "stone", "south_west_flank"),
            ("sfz_laji_3", -4298, 2279, "north", "stone", "south_plaza"),
            ("sfz_dishangsanluodezhuantou", -4275, 2278, "east", "stone", "south_plaza"),
            # SOUTH-EAST ANNEX LOADING DOCK (`X=-4247..-4234, Z=2256..2274`)
            ("sfz_cangkuxiangzi", -4246, 2260, "east", "stone", "se_annex_dock"),
            ("sfz_diancangbandui", -4244, 2268, "south", "stone", "se_annex_dock"),
            ("sfz_youtong", -4246, 2273, "south", "stone", "se_annex_dock"),
            ("sfz_mutouxiangzi", -4242, 2272, "east", "stone", "se_annex_dock"),
            ("sfz_lajidai", -4240, 2266, "west", "stone", "se_annex_dock"),
            # EAST RAILYARD — Bogie Repair, Container Staging & Sleeper Apron (`X=-4222..-4176, Z=2237..2275`)
            ("sfz_gangguandui", -4214, 2241, "north", "stone", "east_repair_apron"),
            ("sfz_mubandui", -4204, 2241, "north", "stone", "east_repair_apron"),
            ("mu_tuo_1", -4194, 2244, "east", "stone", "east_repair_apron"),
            ("shui_ni_dai_1", -4184, 2246, "north", "stone", "east_repair_apron"),
            ("wu_zi_xiang_1", -4201, 2257, "west", "stone", "east_repair_apron"),
            ("sfz_zhixiangdui", -4182, 2258, "north", "stone", "east_repair_apron"),
            ("sfz_luntai_2", -4201, 2262, "east", "stone", "east_repair_apron"),
            ("sfz_zawudui", -4212, 2270, "north", "coarse_dirt", "east_repair_apron"),
            ("sfz_dishangsanluodemuban", -4203, 2268, "east", "coarse_dirt", "east_repair_apron"),
            ("sfz_laji", -4208, 2245, "north", "stone", "east_yard_trash"),
            ("sfz_laji_4", -4192, 2247, "east", "stone", "east_yard_trash"),
            ("sfz_shuipinglaji", -4181, 2264, "north", "coarse_dirt", "east_yard_trash"),
            # SOUTH-EAST GATE CHICANE (`X=-4197..-4185, Z=2274..2278`)
            ("conwallblocker_2", -4201, 2274, "north", "stone", "se_gate_chicane"),
            ("lu_zhang_2", -4182, 2274, "north", "stone", "se_gate_chicane"),
            # EAST RAILYARD NORTH SIDING (Coal Shed & Water Tower surround)
            ("jian_zhu_1", -4212, 2216, "south", "stone", "east_north_siding"),
            ("you_tong_1", -4198, 2216, "south", "stone", "east_north_siding"),
            ("sfz_shuiniguan", -4186, 2217, "east", "stone", "east_north_siding"),
            ("sfz_gangjingdui", -4164, 2221, "south", "stone", "east_north_siding"),
            ("sfz_laji_5", -4170, 2238, "south", "stone", "east_yard_trash"),
            # EAST GATE CHECKPOINT CHICANE (`X=-4153..-4143, Z=2241..2258`, keeping `Z=2245..2250` open!)
            ("sfz_sha_qiang", -4152, 2241, "east", "stone", "east_roadblock"),
            ("sfz_csdanyaoxiang", -4150, 2254, "east", "stone", "east_roadblock"),
            ("lu_zhang_2", -4146, 2243, "east", "stone", "east_roadblock"),
            ("conwallblocker_2", -4152, 2251, "north", "stone", "east_roadblock"),
            ("sfz_tieluzhang", -4145, 2254, "east", "stone", "east_roadblock"),
            ("sfz_lajidai", -4155, 2246, "west", "stone", "east_yard_trash"),
            ("sfz_changcao", -4158, 2218, "north", "coarse_dirt", "east_yard_verge"),
            ("sfz_changcao", -4144, 2274, "west", "coarse_dirt", "east_yard_verge"),
            ("sfz_changcao", -4230, 2274, "north", "coarse_dirt", "east_yard_verge"),
            # NORTH PERIMETER STRIP CLUTTER & FORTIFIED NORTH BREACH (`X=-4275..-4266`)
            ("lu_zhang_2", -4274, 2196, "north", "coarse_dirt", "north_breach"),
            ("sfz_luntai_2", -4295, 2200, "north", "coarse_dirt", "north_strip"),
            ("sfz_shuiniguan", -4262, 2200, "east", "coarse_dirt", "north_strip"),
            ("sfz_lajidai", -4240, 2201, "south", "coarse_dirt", "north_strip"),
            ("sfz_changcao", -4225, 2197, "north", "coarse_dirt", "north_strip"),
            ("sfz_changcao", -4160, 2197, "east", "coarse_dirt", "north_strip"),
        ]
        for pid, px, pz, facing, pad_mat, site in exterior_props:
            self.place_prop_near(pid, px, pz, facing, pad_mat=pad_mat, site=site, search_r=2)

    def build_flora(self):
        """Natural weeds, ferns, tall grass & dry brush sprouting along all 4 PO-2 fence bases,
        sleeper piles, outer concrete cracks, and embankments."""
        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols or (x, z) in self.rail_cols or (x, z) in self.prop_exempt_cols:
                continue
            if self.name((x, gy + 1, z)) != "minecraft:air":
                continue
            b = self.current((x, gy, z))
            bn = get(b, "Name")
            eff = bn
            if bn == FRAME:
                be = self.bes.get((x, gy, z)) or self.view.entities.get((x, gy, z))
                if be:
                    eff = get(get(get(be, "camo", {}), "state", {}), "Name", bn)
            if self.cell_slope16.get((x, z), 0) >= 5:
                continue
            near_fence = (x <= -4340) or (x >= -4144) or (z <= 2198) or (z >= 2274)
            clump = 0.65 * value_noise(x * 0.14, z * 0.14, 881) + 0.35 * value_noise(x * 0.31, z * 0.31, 887)
            h = det_hash(x, z, 997)
            if eff == "minecraft:grass_block" and (clump > 0.48 or (near_fence and clump > 0.34)):
                if h < (0.28 if near_fence else 0.16):
                    self.put((x, gy + 1, z), state("fern" if det_hash(x, z, 991) < 0.54 else "grass"))
                    self.features["flora"] += 1
                elif h < (0.40 if near_fence else 0.23) and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:coarse_dirt", "minecraft:podzol") and (clump > 0.52 or near_fence) and h < (0.18 if near_fence else 0.09):
                self.put((x, gy + 1, z), state("dead_bush" if h < 0.08 else "fern"))
                self.features["flora"] += 1
            elif eff == "minecraft:gravel" and near_fence and clump > 0.55 and h < 0.09:
                self.put((x, gy + 1, z), state("dead_bush"))
                self.features["flora"] += 1

    # ------------------------------------------------------------------
    # PHASE 9: STRICT STRUCTURAL AUDIT + 3D BFS WALKABILITY CHECK
    # ------------------------------------------------------------------
    def _is_passable(self, pos: tuple[int, int, int]) -> bool:
        n = self.name(pos)
        return n in AIR | PLANTS | PASSABLE_RAILS or n == "minecraft:ladder"

    def _is_walkable_floor(self, pos: tuple[int, int, int]) -> bool:
        n = self.name(pos)
        if (
            n in AIR | PLANTS | PASSABLE_RAILS
            or n in ("zcraft_decorations:collision_proxy", "raidpack:bunker_cable", "minecraft:iron_bars", "minecraft:ladder")
        ):
            return False
        return True

    def _run_3d_walkability_bfs(self) -> dict[str, bool]:
        """Exact 3D walkability BFS starting from South Depot Entrance Plaza (`(-4288, 73, 2281)`),
        verifying full connectivity across West/East/South entrances, Depot Hall, BOTH inspection pits,
        BOTH 2nd-floor galleries & offices, crossover catwalk bridge, freight boxcar interior,
        South Workshop & Stalker Refuge (including both preserved BEs), Signal Tower 1F & 2F,
        East Railyard buffers, Coal Shed, and Water Tower base!
        """
        start = (-4288, 73, 2281)
        assert self._is_passable(start) and self._is_passable((start[0], start[1] + 1, start[2])), (
            f"BFS start blocked: {start}"
        )
        visited: set[tuple[int, int, int]] = {start}
        q: deque[tuple[int, int, int]] = deque([start])

        while q:
            x, y, z = q.popleft()
            if self.name((x, y, z)) == "minecraft:ladder":
                for dy in (1, -1):
                    ny = y + dy
                    if Y_MIN < ny < Y_MAX - 2:
                        np = (x, ny, z)
                        if np not in visited and self._is_passable(np) and self._is_passable((x, ny + 1, z)):
                            if self.name(np) == "minecraft:ladder" or self._is_walkable_floor((x, ny - 1, z)):
                                visited.add(np)
                                q.append(np)

            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                if not (X0 <= nx <= X1 and Z0 <= nz <= Z1):
                    continue
                for dy in (0, 1, -1, -2):
                    ny = y + dy
                    if not (Y_MIN < ny < Y_MAX - 2):
                        continue
                    np = (nx, ny, nz)
                    if np in visited:
                        continue
                    if not (self._is_passable(np) and self._is_passable((nx, ny + 1, nz))):
                        continue
                    if dy == 1 and not self._is_passable((x, y + 2, z)):
                        continue
                    if self.name(np) == "minecraft:ladder" or self._is_walkable_floor((nx, ny - 1, nz)):
                        visited.add(np)
                        q.append(np)

        targets: list[tuple[str, tuple[int, int, int]]] = [
            ("south_entrance_to_poi_hangar", (-4288, 73, 2281)),
            ("west_rail_approach_entry", (-4345, 73, 2229)),
            ("west_generator_leanto", (-4340, 73, 2212)),
            ("west_watch_post", (-4340, 73, 2241)),
            ("east_railyard_entry", (-4144, 73, 2248)),
            ("south_east_fence_gate", (-4191, 73, 2278)),
            ("main_depot_hall_west", (-4308, 73, 2229)),
            ("main_depot_hall_center", (-4262, 73, 2229)),
            ("main_depot_hall_east", (-4227, 73, 2229)),
            ("inspection_pit_track1", (-4284, 70, 2227)),
            ("inspection_pit_track2", (-4284, 70, 2231)),
            ("north_gallery_2f", (-4276, 80, 2211)),
            ("north_gallery_office", (-4292, 80, 2210)),
            ("south_gallery_2f", (-4280, 80, 2249)),
            ("south_gallery_office", (-4252, 80, 2250)),
            ("crossover_catwalk_bridge", (-4260, 80, 2230)),
            ("freight_boxcar_interior", (-4241, 75, 2231)),
            ("south_repair_workshop", (-4290, 73, 2265)),
            ("south_refuge_kitchen", (-4270, 73, 2260)),
            ("south_refuge_command_stash", (-4273, 73, 2273)),
            ("south_refuge_sleeping_quarters", (-4255, 73, 2261)),
            ("preserved_smoker_access", (NEW_SMOKER_POS[0], NEW_SMOKER_POS[1], NEW_SMOKER_POS[2] + 1)),
            ("preserved_trapped_chest_access", (NEW_CHEST_POS[0], NEW_CHEST_POS[1], NEW_CHEST_POS[2] - 1)),
            ("west_signal_tower_1f", (-4331, 73, 2212)),
            ("west_signal_tower_2f", (-4331, 79, 2212)),
            ("east_railyard_buffers", (-4156, 73, 2229)),
            ("east_coal_shed", (-4195, 73, 2206)),
            ("east_water_tower_base", (-4172, 73, 2212)),
            ("east_open_container_interior", (-4209, 73, 2250)),
            ("east_diesel_fuel_compound", (-4164, 73, 2265)),
            ("east_fuel_pump_booth", (-4153, 73, 2268)),
            ("east_gate_guardhouse_kpp", (-4145, 73, 2237)),
        ]

        results: dict[str, bool] = {}
        unreachable = []
        for tname, tpos in targets:
            tx, ty, tz = tpos
            ok = any((tx + dx, ty, tz + dz) in visited for dx in (0, -1, 1) for dz in (0, -1, 1))
            results[tname] = ok
            if not ok:
                unreachable.append((tname, tpos))
        assert not unreachable, f"BFS walkability failed for targets: {unreachable}"
        return results

    def self_audit(self) -> dict:
        # 1. Strict BBOX, forbidden blocks, framed_post BE, wood & FramedBlocks checks
        forbidden_hits = []
        non_spruce_wood = []
        rot_split_bad = 0
        bad_framed_posts = 0
        for pos, blk in self.edits.items():
            x, y, z = pos
            assert X0 <= x <= X1 and Z0 <= z <= Z1 and Y_MIN <= y <= Y_MAX, f"Out of BBOX edit: {pos}"
            n = get(blk, "Name")
            if n in FORBIDDEN_BLOCKS or (n.startswith("minecraft:") and "sign" in n):
                forbidden_hits.append((pos, n))
            if n.startswith("zcraft_decorations:") and n.split(":", 1)[1] in FORBIDDEN_ZCRAFT_IDS:
                forbidden_hits.append((pos, n))
            if (n.endswith("_log") or n.endswith("_wood")) and n != "minecraft:spruce_wood":
                non_spruce_wood.append((pos, n))
            if n == POST:
                be = self.bes.get(pos)
                if be is None or get(be, "id", "") != "framedblocks:framed_tile":
                    bad_framed_posts += 1
            if n == FRAME:
                be = self.bes.get(pos)
                assert be is not None, f"Missing FramedBlocks BE at {pos}"
                if get(be, "rot_split_line", 0) != 0:
                    rot_split_bad += 1
                camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                if camo_n in FORBIDDEN_BLOCKS:
                    forbidden_hits.append((pos, f"camo:{camo_n}"))
                if (camo_n.endswith("_log") or camo_n.endswith("_wood")) and camo_n != "minecraft:spruce_wood":
                    non_spruce_wood.append((pos, f"camo:{camo_n}"))
        assert not forbidden_hits, f"Forbidden blocks written: {forbidden_hits[:10]}"
        assert not non_spruce_wood, f"Non-spruce wood written: {non_spruce_wood[:10]}"
        assert rot_split_bad == 0, f"FramedBlocks rot_split_line != 0: {rot_split_bad}"
        assert bad_framed_posts == 0, f"Invalid framed_post BEs: {bad_framed_posts}"

        # 2. Verify ZERO forbidden blocks remain anywhere inside BBOX
        remaining_forbidden = Counter()
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                for y in range(69, 98):
                    pos = (x, y, z)
                    n = self.name(pos)
                    if n in FORBIDDEN_BLOCKS:
                        remaining_forbidden[n] += 1
                    elif n in (FRAME, POST):
                        be = self.bes.get(pos) or self.view.entities.get(pos)
                        camo_n = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                        if camo_n in FORBIDDEN_BLOCKS:
                            remaining_forbidden[f"FB:{camo_n}"] += 1
        assert not remaining_forbidden, f"Remaining forbidden blocks in depot BBOX: {dict(remaining_forbidden)}"

        # 3. Single-layer soil FramedBlocks check across all editable columns
        stacked_soil = 0
        for x, z in self.editable:
            cnt = 0
            for y in range(68, 98):
                pos = (x, y, z)
                if self.name(pos) == FRAME:
                    be = self.bes.get(pos) or self.view.entities.get(pos)
                    camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                    if camo in SOIL_BLOCKS:
                        cnt += 1
            if cnt > 1:
                stacked_soil += 1
        assert stacked_soil == 0, f"Stacked soil FramedBlocks in {stacked_soil} columns!"

        # 4. Every ZCraft prop MUST be grounded on a solid full non-framed block at py-1,
        # and every electrical cabinet (`dian_xiang_*`) MUST sit flush against a solid wall!
        floating_props = []
        detached_cabinets = []
        for entry in self.prop_log:
            ax, ay, az = entry["pos"]
            pid = entry["id"]
            facing = entry["facing"]
            sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
            rel_cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}
            for dx, dy, dz in rel_cells:
                if dy != 0:
                    continue
                below = self.name((ax + dx, ay - 1, az + dz))
                if below in AIR | PLANTS | PASSABLE_RAILS or below in (FRAME, POST) or below.startswith("zcraft_decorations:"):
                    floating_props.append((pid, (ax + dx, ay, az + dz), below))
            if pid.startswith("dian_xiang_"):
                # Back direction is opposite of facing; verify solid non-prop wall directly behind!
                back_d = {"north": (0, 1), "south": (0, -1), "east": (-1, 0), "west": (1, 0)}[facing]
                back_n = self.name((ax + back_d[0], ay, az + back_d[1]))
                if back_n in AIR | PLANTS | PASSABLE_RAILS or back_n.startswith("zcraft_decorations:"):
                    detached_cabinets.append((pid, (ax, ay, az), facing, back_n))
        assert not floating_props, f"Ungrounded/floating ZCraft props detected: {floating_props[:10]}"
        assert not detached_cabinets, f"Wall-detached electrical cabinets detected: {detached_cabinets}"
        assert len(self.skipped_props) == 0, f"Props skipped: {self.skipped_props}"

        # 5. Every raidpack:bunker_cable MUST have solid physical support on its mounted face
        floating_cables = []
        mount_delta = {
            "ceiling": (0, 1, 0),
            "wall_north": (0, 0, -1),
            "wall_south": (0, 0, 1),
            "wall_west": (-1, 0, 0),
            "wall_east": (1, 0, 0),
        }
        for cx, cy, cz, mount in self.cables_placed:
            dx, dy, dz = mount_delta[mount]
            sup = self.name((cx + dx, cy + dy, cz + dz))
            if sup in AIR | PLANTS:
                floating_cables.append(((cx, cy, cz), mount, sup))
        assert not floating_cables, f"Floating bunker_cable detected: {floating_cables[:10]}"

        # 6. Verify BOTH preserved original BlockEntities survived with 100% intact NBT inventories & solid floors!
        chest_be = self.bes.get(NEW_CHEST_POS)
        smoker_be = self.bes.get(NEW_SMOKER_POS)
        assert self.name(NEW_CHEST_POS) == "minecraft:trapped_chest" and chest_be is not None
        assert self.name(NEW_SMOKER_POS) == "minecraft:smoker" and smoker_be is not None
        assert chest_be.get("Items") == self.orig_chest_be.get("Items"), "trapped_chest Items NBT altered!"
        assert smoker_be.get("Items") == self.orig_smoker_be.get("Items"), "smoker Items NBT altered!"
        assert self.name((NEW_CHEST_POS[0], NEW_CHEST_POS[1] - 1, NEW_CHEST_POS[2])) == "minecraft:smooth_stone"
        assert self.name((NEW_SMOKER_POS[0], NEW_SMOKER_POS[1] - 1, NEW_SMOKER_POS[2])) == "minecraft:smooth_stone"

        # 7. Verify West Rail Seam at X=-4346 matches X=-4347 (`Z=2226..2228`, `Z=2230..2232`)!
        for rz in (2226, 2228, 2230, 2232):
            assert self.name((X0, 73, rz)) == "minecraft:detector_rail", f"West rail seam mismatch at Z={rz}"
            assert self.name((X0, 72, rz)) in ("minecraft:gravel", "minecraft:cobblestone")
        for cz in (2227, 2231):
            assert self.name((X0, 73, cz)) == "minecraft:powered_rail", f"West rail seam mismatch at Z={cz}"

        # 8. Verify 6-connectivity of Roof Breach steel trusses & Overhead Bridge Crane!
        crane_cells: set[tuple[int, int, int]] = set()
        for x in range(-4279, -4274):
            for z in range(2208, 2253):
                for y in range(80, 88):
                    # Exclude gallery railings/props on Y=80 outside hook block (Z=2226..2228) & operator cab (Y>=82, Z=2215..2219)
                    if y == 80 and not (2226 <= z <= 2228):
                        continue
                    if y <= 83 and not ((2215 <= z <= 2219 and y >= 82) or (2226 <= z <= 2228)):
                        continue
                    n = self.name((x, y, z))
                    if n not in AIR | PLANTS and not n.startswith("zcraft_decorations:"):
                        crane_cells.add((x, y, z))
        crane_seeds = {p for p in crane_cells if p[1] == 85 and p[2] in (2208, 2252)}
        seen = set(crane_seeds)
        cq = deque(crane_seeds)
        while cq:
            cx, cy, cz = cq.popleft()
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                np = (cx + dx, cy + dy, cz + dz)
                if np in crane_cells and np not in seen:
                    seen.add(np)
                    cq.append(np)
        disconnected_crane = sorted(crane_cells - seen)
        assert not disconnected_crane, f"Disconnected bridge crane cells: {disconnected_crane[:12]}"

        # Verify zero floating isolated blocks in the roof breach zone (every block in X[-4294..-4274], Z[2235..2250], Y[83..92] is 6-connected to perimeter!)
        breach_cells: set[tuple[int, int, int]] = set()
        for x in range(-4294, -4273):
            for z in range(2235, 2251):
                for y in range(83, 92):
                    if self.name((x, y, z)) not in AIR | PLANTS:
                        breach_cells.add((x, y, z))
        b_seeds = {p for p in breach_cells if p[0] in (-4294, -4274) or p[2] in (2235, 2250)}
        b_seen = set(b_seeds)
        bq = deque(b_seeds)
        while bq:
            bx, by, bz = bq.popleft()
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                np = (bx + dx, by + dy, bz + dz)
                if np in breach_cells and np not in b_seen:
                    b_seen.add(np)
                    bq.append(np)
        disconnected_breach = sorted(breach_cells - b_seen)
        assert not disconnected_breach, f"Floating roof breach truss cells: {disconnected_breach[:12]}"

        # 9. Full 3D BFS Walkability Verification!
        bfs_results = self._run_3d_walkability_bfs()

        return {
            "forbidden_blocks_written": 0,
            "forbidden_blocks_remaining": 0,
            "non_spruce_wood": 0,
            "rot_split_line_nonzero": 0,
            "invalid_framed_posts": 0,
            "stacked_soil_framed_cols": 0,
            "floating_zcraft_props": 0,
            "floating_bunker_cables": 0,
            "preserved_bes_intact": True,
            "west_rail_seam_verified": True,
            "bridge_crane_6connected_cells": len(seen),
            "bridge_crane_disconnected_cells": 0,
            "roof_breach_truss_disconnected": 0,
            "bfs_targets_verified": len(bfs_results),
            "bfs_all_reachable": all(bfs_results.values()),
            "bfs_targets": bfs_results,
        }

    def build(self) -> dict:
        self.build_terrain_and_cleanup()
        self.build_railway_tracks_and_buffers()
        self.build_depot_hall()
        self.build_rolling_stock()
        self.build_south_workshop_and_refuge()
        self.build_west_signal_tower()
        self.build_east_railyard_structures()
        self.build_props_and_clutter()
        self.build_flora()
        return self.self_audit()


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    world_path = WORLD_DEFAULT
    template_path = TEMPLATE_DEFAULT
    backups_dir = BACKUPS_DEFAULT
    lock_path = world_path / "session.lock"

    lock = lock_path.open("r+b") if apply else None
    if lock is not None:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
    try:
        view = WorldView(world_path)
        plan = SvalkaDepotPlan(view)
        audit = plan.build()

        for p in list(plan.edits):
            if plan.edits[p] == plan.view.block(p) and plan.bes.get(p) == plan.view.entities.get(p):
                plan.edits.pop(p)
                plan.bes.pop(p, None)

        journal = [
            {
                "pos": list(p),
                "before": plan.view.block(p),
                "after": b,
                "before_entity": plan.view.entities.get(p),
                "after_entity": plan.bes.get(p),
            }
            for p, b in sorted(plan.edits.items())
        ]
        geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
        halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
        for cx, cz in halo - geometry:
            p = (cx * 16, 0, cz * 16)
            plan.edits[p] = plan.view.block(p)
            if p in plan.view.entities:
                plan.bes[p] = plan.view.entities[p]

        for cx, cz in halo:
            plan.view.root(cx * 16, cz * 16)
            reg_path = Path(plan.view.originals[cx, cz][0])
            raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
            assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

        summary = {
            "world": str(world_path),
            "site_id": "svalka_railway_depot",
            "bbox": [X0, X1, Z0, Z1],
            "y_bounds": [Y_MIN, Y_MAX],
            "applied": False,
            "game_tested": False,
            "cells_changed": len(journal),
            "framed_collapsible_blocks": sum(1 for be in plan.bes.values() if get(be, "id", "") == FRAME),
            "framed_posts": plan.features["framed_posts"],
            "bunker_cables": plan.features["bunker_cables"],
            "geometry_chunks": len(geometry),
            "lighting_halo_chunks": len(halo - geometry),
            "buildings": plan.buildings_log,
            "rolling_stock": plan.rolling_stock_log,
            "preserved_bes": {
                "trapped_chest": {"from": list(plan.found_chest_pos), "to": list(NEW_CHEST_POS)},
                "smoker": {"from": list(plan.found_smoker_pos), "to": list(NEW_SMOKER_POS)},
            },
            "features": dict(plan.features),
            "props_placed": len(plan.prop_log),
            "interior_and_yard_props": sum(1 for p in plan.prop_log if p.get("site") != "po2_fence_wire"),
            "fence_wire_props": sum(1 for p in plan.prop_log if p.get("site") == "po2_fence_wire"),
            "props_skipped": len(plan.skipped_props),
            "skipped_details": plan.skipped_props,
            "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            "audit": audit,
        }

        backups_dir.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="svalka-depot-stage-", dir=backups_dir) as folder:
            stage = Path(folder)
            paths, changes = stage_plan(plan, stage)
            for raw in paths:
                refresh_chunk_timestamps(
                    stage / Path(raw).name,
                    [c for c in changes if plan.view.originals[c][0] == raw],
                )
            summary["regions"] = sorted(Path(r).name for r in paths)
            if not apply:
                print("DRY_RUN_VERIFIED")
                print(json.dumps(summary, ensure_ascii=False, indent=2))
                return summary

            assert len(plan.skipped_props) == 0, f"Refusing apply with skipped props: {plan.skipped_props}"
            original_hashes = world_hashes(world_path)
            template_hashes = world_hashes(template_path) if template_path.exists() else None
            backup = backups_dir / ("svalka-depot-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
            backup.mkdir(parents=True, exist_ok=True)
            originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
            summary.update(
                backup=str(backup),
                original_sha256={str(p): digest(p) for p in originals},
                final_sha256={str(p): digest(stage / p.name) for p in originals},
            )
            for p, raw in originals.items():
                assert p.read_bytes() == raw
                (backup / p.name).write_bytes(raw)
                assert digest(backup / p.name) == summary["original_sha256"][str(p)]
            (backup / "block-journal.json.gz").write_bytes(
                gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
            )
            (backup / "props-log.json").write_text(
                json.dumps(plan.prop_log, indent=2, ensure_ascii=False), encoding="utf-8"
            )

            replaced: list[Path] = []
            try:
                for p in originals:
                    fd, tmp_name = tempfile.mkstemp(prefix=".sdep-", suffix=".tmp", dir=p.parent)
                    try:
                        with os.fdopen(fd, "wb") as stream:
                            stream.write((stage / p.name).read_bytes())
                            stream.flush()
                            os.fsync(stream.fileno())
                        assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                        os.replace(tmp_name, p)
                        replaced.append(p)
                    finally:
                        if Path(tmp_name).exists():
                            Path(tmp_name).unlink()

                actual = WorldView(world_path)
                for p, b in plan.edits.items():
                    assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                    assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                for raw in paths:
                    data = Path(raw).read_bytes()
                    for key, allowed in changes.items():
                        if plan.view.originals[key][0] == raw:
                            verify_changed(
                                plan.view.roots[key],
                                read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                key,
                                allowed,
                                plan.edits,
                                plan.bes,
                            )

                final_hashes = world_hashes(world_path)
                allowed_rel = {str(p.relative_to(world_path)) for p in originals}
                assert final_hashes.keys() == original_hashes.keys()
                assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in allowed_rel)
                if template_hashes is not None:
                    assert template_hashes == world_hashes(template_path), "Protected template changed!"
                summary.update(
                    applied=True,
                    template_unchanged=True,
                    unchanged_world_files_verified=len(final_hashes) - len(allowed_rel),
                )
                (backup / "report.json").write_text(
                    json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8"
                )
            except BaseException:
                for p in reversed(replaced):
                    shutil.copyfile(backup / p.name, p)
                raise
            print("APPLIED_AND_VERIFIED")
            print(json.dumps(summary, ensure_ascii=False, indent=2))
            return summary
    finally:
        if lock is not None:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
            lock.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write regions transactionally with backups & verification")
    args = parser.parse_args()
    run(apply=args.apply)


if __name__ == "__main__":
    main()
