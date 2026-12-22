"""Authorial architectural rebuild of East Container Docks ("Восточные контейнерные доки /
Заброшенный грузовой терминал «Восточный»") on Svalka (`X[-3836..-3726], Z[2350..2516]`)
in `saves/projecty-world`.

Replaces the sparse concrete yard with a dramatic, S.T.A.L.K.E.R. / Escape from Tarkov-grade
Abandoned Soviet Container Docks & Freight Terminal:

  1. Hero Landmark — Towering Rail-Mounted Soviet A-Frame Gantry Crane (Козловой кран, Y=62..86):
     - Embedded twin steel crane rails (`X=-3780`, `X=-3747`, `Z=2376..2481`) with concrete &
       hazard bumper stops at both ends.
     - Monumental oxidized dark red-oxide & riveted dark-steel A-frame legs straddling 3 parallel
       container lanes, carrying a 47-block tapered space-frame truss bridge girder (`X[-3788..-3742]`).
     - Walkable vertical caged steel access ladder on the West leg -> rusted-grating bridge catwalk
       (`Y=82`) -> glazed Crane Operator's Cabin (`X[-3777..-3773], Z[2423..2427], Y[77..81]`) with
       panoramic observation windows and control console.
     - Suspended 40-ft weathered slate-blue shipping container frozen mid-lift (`Y=72..75`) beneath
       the trolley and spreader beam on 4 strictly 6-connected vertical hoist cables (ZERO floating!).
  2. Dense Tactical Container Yard (32 Weathered 20-ft & 40-ft Shipping Containers):
     - Organized in 3 parallel N-S crane lanes + NW E-W staging block with clear 4–6 block combat
       alleys and an open central cross-avenue around `svalka_poi_vehicles (-3777, 2431)`.
     - Muted oxidized Zone palettes (ZERO garish/banned blocks): rust-brown (`terracotta`/`brown_wool`),
       faded maritime slate-blue (`cyan_wool`/`cyan_terracotta`/`blue_wool`), weathered olive-drab
       (`green_wool`/`lime_wool`/`light_blue_terracotta`), sun-bleached ochre/grey (`yellow_terracotta`/
       `gray_wool`/`light_gray_terracotta`).
     - 9 open / walk-through containers with swung-open double steel doors, spruce plank floors, and
       grounded ZCraft cargo props & clutter inside; 9 two-tier stacks with walkable upper roofs
       accessed via steel ladders, crate steps, and weathered timber catwalk bridges across alleys!
  3. West Freight Hangar & Raised Concrete Loading Dock (`X[-3827..-3802], Z[2428..2476]`):
     - Curved FramedBlocks corrugated-metal arched roof with intact south bays, north portal cap,
       and dramatic caved-in mid-north bay with 6-connected broken truss stubs and grounded rubble.
     - Raised concrete Loading Dock Platform (`X[-3806..-3802], Z[2430..2475], Y=64`) with smooth
       sloped concrete forklift ramps at both ends, black rubber dock bumpers, sloped corrugated dock
       canopy on `framed_post` columns, and 2 wide freight doorways connecting into the hangar.
     - 2 Soviet KamAZ freight trucks backed flush to the loading dock bays + 1 ZIL-130 flatbed truck
       staged under the crane's west cantilever + 1 UAZ-469 patrol jeep at Dispatch + 1 BTR-70 APC
       wreck guarding the south gate.
  4. 2-Story Brick Weighbridge Dispatch Office & Truck Scale (`X[-3813..-3796], Z[2374..2387]`):
     - Recessed steel truck weighbridge scale embedded in the entrance haul road, raised striped boom
       barrier, 2-story Soviet red-brick & concrete dispatch house with interior stairs up to a
       panoramic 2nd-floor observation post, and `raidpack:bunker_cable` power feeds.
  5. Organic Cracked Concrete Apron, 4 Floodlight Masts, Volumetric PO-2 Perimeter & ~105 Grounded Props:
     - Single-layer FramedBlocks embankment transitions, zero waffle grids, zero banned blocks,
       zero vanilla lights, `props_skipped == 0`, `floating_zcraft_props == 0`, and full 3D BFS
       walkability verification.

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
X0, X1 = -3836, -3726
Z0, Z1 = 2350, 2516
Y_MIN, Y_MAX = 56, 102

# Canonical POI coordinate — kept open in the central container cross-avenue right by the crane
POI_X, POI_Z = -3777, 2431
YARD_Y = 62  # Flat terraced industrial basin floor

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
    "minecraft:mycelium",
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
    "minecraft:redstone_block",
    "minecraft:blue_terracotta",
    "minecraft:magenta_terracotta",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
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
    "minecraft:emerald_block",
    "minecraft:nether_bricks",
    "minecraft:nether_brick_slab",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_brick_fence",
}

FORBIDDEN_ZCRAFT_IDS = {
    "sfz_cslupai_2",
    "sfz_cslupai_3",
}

ALLOWED_ZCRAFT_IDS = {
    # Perimeter / barriers
    "sovitwallbot",
    "sovitwalltop",
    "sfz_tiesiwang",
    "sfz_cstiesiwang",
    "sfz_lantiepiweilan",
    "conwallblocker_2",
    "lu_zhang_2",
    "sfz_tieluzhang",
    # Containers & heavy dock cargo
    "sfz_jizhuangx_1",
    "sfz_jizhuangx_2",
    "di_niu_1",
    "sfz_diancangbandui",
    "sfz_diancangbandui_2",
    "mu_tuo_1",
    "jian_zhu_1",
    "shui_ni_dai_1",
    "huo_jia_3",
    "tie_jia_1",
    "wu_zi_xiang_1",
    "wu_zi_xiang_3",
    "wu_zi_xiang_7",
    "wu_zi_xiang_11",
    "sfz_cangkuxiangzi",
    "sfz_mutouxiangzi",
    "sfz_muxiang",
    "sfz_zhixiang",
    "sfz_duidiepeijianxiang",
    "sfz_peijianxiang",
    "sfz_gongjuxiang",
    # Drums, fuel, utilities & industrial stacks
    "sfz_youtong",
    "you_tong_1",
    "sfz_fushetong",
    "sfz_fushetonglan",
    "sfz_csganranbiaozhi",
    "sfz_dishangdeqiyoutong",
    "sfz_dishangmeiqiguan",
    "sfz_dianping",
    "sfz_fadianji",
    "shui_xiang_1",
    "qi_guan_1",
    "dian_xiang_1",
    "dian_xiang_2",
    "dian_xiang_5",
    "dian_xiang_8",
    "sfz_luntai_2",
    "sfz_shuiniguan",
    "sfz_gangguandui",
    "sfz_gangjingdui",
    "sfz_mubandui",
    # Workshop & dispatch office
    "gong_zuo_tai_2",
    "sfz_lantugongjutai",
    "ti_zi_1",
    "sfz_zhuozi_5",
    "sfz_dengzi",
    "sfz_wenjiangui",
    "sfz_laoshishouyinji",
    "sfz_sanluodebaozhi",
    "sfz_lajitong",
    # Floor trash, rubble & yard clutter
    "sfz_laji",
    "sfz_laji_3",
    "sfz_laji_4",
    "sfz_laji_5",
    "sfz_lajidai",
    "sfz_shuipinglaji",
    "sfz_dishangsanluodezhuantou",
    "sfz_dishangsanluodemuban",
    "sfz_zawudui",
    "sfz_changcao",
}

# Artificial blocks to ignore during terrain base_y scan (ensures 100% clean idempotency!)
ARTIFICIAL_SCAN_BLOCKS = {
    "minecraft:blue_terracotta",
    "minecraft:magenta_terracotta",
    "minecraft:redstone_block",
    "minecraft:nether_bricks",
    "minecraft:nether_brick_slab",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_brick_fence",
    "minecraft:light_blue_wool",
    "minecraft:green_terracotta",
    "minecraft:emerald_block",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:brown_wool",
    "minecraft:gray_wool",
    "minecraft:light_gray_wool",
    "minecraft:green_wool",
    "minecraft:lime_wool",
    "minecraft:cyan_wool",
    "minecraft:blue_wool",
    "minecraft:black_wool",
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
    "minecraft:bricks",
    "minecraft:cracked_stone_bricks",
    "minecraft:stone_bricks",
    "minecraft:quartz_block",
    "minecraft:redstone_ore",
    "minecraft:emerald_ore",
    "minecraft:iron_block",
    "minecraft:iron_bars",
    "minecraft:ladder",
    "minecraft:gray_stained_glass",
    "minecraft:gray_stained_glass_pane",
    "minecraft:glass_pane",
    "minecraft:orange_glazed_terracotta",
    "minecraft:spruce_planks",
    "minecraft:spruce_slab",
    "minecraft:spruce_stairs",
    "minecraft:spruce_wood",
    "minecraft:oak_fence",
    "minecraft:jungle_stairs",
    "minecraft:jungle_slab",
    "minecraft:stone_brick_stairs",
    "minecraft:stone_brick_slab",
    "minecraft:smooth_stone_slab",
    "minecraft:cobblestone_slab",
    "minecraft:andesite_wall",
    "minecraft:coal_ore",
    "minecraft:nether_quartz_ore",
    "minecraft:sponge",
    "minecraft:cobweb",
    "raidpack:bunker_cable",
    "framedblocks:framed_corner_slope",
    "framedblocks:framed_slope",
    "framedblocks:framed_post",
}

# Muted weathered STALKER_X256 shipping container color schemes (ZERO banned blocks!)
CONTAINER_PALETTES = {
    "rust": ("terracotta", "brown_wool", "terracotta", "black_concrete"),
    "slate": ("cyan_wool", "cyan_terracotta", "blue_wool", "black_concrete"),
    "olive": ("green_wool", "lime_wool", "light_blue_terracotta", "gray_concrete"),
    "ochre": ("yellow_terracotta", "terracotta", "brown_wool", "gray_concrete"),
    "grey": ("gray_wool", "light_gray_terracotta", "cyan_terracotta", "black_concrete"),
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


def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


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


def is_motor_yard_protected(x: int, z: int) -> bool:
    """Strictly protect South Motor Yard's eastern wall & generator (X <= -3830, Z >= 2470)."""
    return x <= -3830 and z >= 2470


def road_center_x(z: float) -> float:
    """Smooth centerline of the north-south dockyard haul road through weighbridge & main avenue."""
    if z <= 2374.0:
        s = smoothstep((z - 2350.0) / 24.0)
        return -3808.5 + 10.5 * s  # -3808.5 -> -3798.0
    if z <= 2388.0:
        return -3798.0  # Straight through North Gate & Weighbridge scale
    if z <= 2408.0:
        s = smoothstep((z - 2388.0) / 20.0)
        return -3798.0 + 13.0 * s  # -3798.0 -> -3785.0
    if z <= 2472.0:
        return -3785.0  # Main Yard Haul Avenue between Loading Dock trucks & Gantry Crane
    s = smoothstep((z - 2472.0) / 43.0)
    return -3785.0 - 22.5 * s  # -3785.0 -> -3807.5


def in_yard_basin(x: float, z: float) -> bool:
    """Main terraced industrial dockyard apron (leveled cleanly to Y=62)."""
    if is_motor_yard_protected(int(math.floor(x)), int(math.floor(z))):
        return False
    if not (-3829.0 <= x <= -3739.0 and 2368.0 <= z <= 2490.0):
        return False
    if x > -3747.0 and z < 2376.0 and math.hypot(x + 3747.0, z - 2376.0) > 8.5:
        return False
    if x > -3747.0 and z > 2482.0 and math.hypot(x + 3747.0, z - 2482.0) > 8.5:
        return False
    if x < -3822.0 and z > 2474.0:
        return False
    return True


def in_blend_ring(x: int, z: int) -> bool:
    """Editable terrain region: basin + smooth embankment transition + road approaches."""
    if not (X0 + 1 <= x <= X1 - 1 and Z0 + 1 <= z <= Z1 - 1):
        return False
    if is_motor_yard_protected(x, z):
        return False
    if -3834 <= x <= -3732 and 2355 <= z <= 2505:
        return True
    if abs(x - road_center_x(float(z))) <= 6.5 and 2351 <= z <= 2515:
        return True
    return False


class EastContainerDocksPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.vehicle_log: list[dict] = []
        self.container_log: list[dict] = []
        self.open_container_targets: list[tuple[str, tuple[int, int, int]]] = []

        self.shapes = OfficePlan(view).shapes
        self.be_template = self._find_be_template()

        self.base_y: dict[tuple[int, int], int] = {}
        self.base_h16: dict[tuple[int, int], list[int]] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.cell_slope16: dict[tuple[int, int], int] = {}
        self.editable: set[tuple[int, int]] = set()
        self.struct_cols: set[tuple[int, int]] = set()
        self.road_cols: set[tuple[int, int]] = set()
        self.hangar_cols: set[tuple[int, int]] = set()
        self.prop_exempt_cols: set[tuple[int, int]] = set()
        self.outer_tree_cols: set[tuple[int, int]] = set()
        self.cables_placed: list[tuple[int, int, int, str]] = []

        self._scan_existing()

    def _find_be_template(self) -> dict:
        for x in range(X0, X1 + 1, 2):
            for z in range(Z0, Z1 + 1, 2):
                self.view.root(x, z)
                for y in range(60, 88):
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
                has_tree = False
                for y in range(96, 57, -1):
                    b = self.view.block((x, y, z))
                    n = get(b, "Name")
                    if n in AIR or n in PLANTS or n.startswith("zcraft_decorations:"):
                        continue
                    if n.endswith("_leaves") or n in ("minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log"):
                        has_tree = True
                        continue
                    if n in ARTIFICIAL_SCAN_BLOCKS or n in FORBIDDEN_BLOCKS:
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
                if has_tree and not in_yard_basin(x + 0.5, z + 0.5) and not is_motor_yard_protected(x, z):
                    if z <= 2358 or z >= 2502 or x >= -3733 or x <= -3832:
                        self.outer_tree_cols.add((x, z))

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1 and Y_MIN <= y <= Y_MAX, f"Edit out of strict BBOX: {pos}"
        assert not is_motor_yard_protected(x, z), f"Attempted edit inside protected South Motor Yard: {pos}"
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

    # ------------------------------------------------------------------
    # PHASE 1: FULL IDEMPOTENT CLEAR-LOOP + SINGLE-LAYER TERRAIN & APRON
    # ------------------------------------------------------------------
    def build_terrain_and_cleanup(self):
        # 1. Sweep ALL previous artificial blocks, forbidden blocks, ZCraft props & proxies across BBOX
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if is_motor_yard_protected(x, z):
                    continue
                for y in range(60, 92):
                    pos = (x, y, z)
                    n = get(self.view.block(pos), "Name")
                    is_bad = n in ARTIFICIAL_SCAN_BLOCKS or n in FORBIDDEN_BLOCKS
                    if not is_bad and n == FRAME:
                        be = self.view.entities.get(pos, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo not in TERRAIN_BASE_BLOCKS:
                            is_bad = True
                    if not is_bad and n.startswith("zcraft_decorations:"):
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

        # 2. Define editable terrain region
        for x in range(X0 + 1, X1):
            for z in range(Z0 + 1, Z1):
                if is_motor_yard_protected(x, z) or (x, z) in self.outer_tree_cols:
                    continue
                if in_blend_ring(x, z):
                    self.editable.add((x, z))

        # Clean full vertical column air clear inside editable area (Y=59..92) -> 100% idempotent!
        for x, z in self.editable:
            gy = self.base_y.get((x, z), YARD_Y)
            for y in range(max(59, gy - 2), 92):
                if self.name((x, y, z)) != "minecraft:air":
                    self.put((x, y, z), state("air"))

        # 3. Shared-vertex 1/16 heightfield solver anchored to exact outer BBOX & protected neighbors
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
            if touches_outer:
                h = outer_vertex_h16(vx, vz)
                v_fixed[(vx, vz)] = h
                v_target[(vx, vz)] = h
            elif in_yard_basin(float(vx), float(vz)):
                v_fixed[(vx, vz)] = basin_h16
                v_target[(vx, vz)] = basin_h16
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
                nxt[(vx, vz)] = 0.55 * (s_num / max(s_den, 1e-6)) + 0.45 * v_target[(vx, vz)]
            v_target = nxt

        for _ in range(40):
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

        # 4. Materialize single-layer terrain + organic weathered Soviet concrete dockyard apron
        for x, z in sorted(self.editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in CORNERS]
            hi_h, lo_h = max(hs), min(hs)
            top_y = (hi_h - 1) // 16
            if lo_h < 16 * top_y:
                err_up = sum(max(0, 16 * top_y - h) for h in hs)
                err_dn = sum(max(0, h - 16 * top_y) for h in hs)
                if err_dn < err_up and top_y > 59:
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

            for fy in range(59, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else "dirt"))

            rc = road_center_x(float(z))
            d_road = abs(x - rc)
            in_basin = in_yard_basin(x + 0.5, z + 0.5)
            n_macro = fbm(x * 0.16, z * 0.16, 131)
            n_oil = fbm(x * 0.24, z * 0.24, 277)

            if d_road <= 3.3:
                self.road_cols.add((x, z))
                if d_road <= 2.2:
                    mat = "andesite" if n_macro < 0.36 else ("cobblestone" if n_macro < 0.68 else "stone")
                else:
                    mat = "gravel" if n_macro < 0.55 else "coarse_dirt"
            elif in_basin:
                edge_dist = min(x - (-3829), (-3739) - x, z - 2368, 2490 - z)
                n_patch = fbm(x * 0.055, z * 0.055, 421)
                n_crack = fbm(x * 0.19, z * 0.19, 433)
                if edge_dist <= 2:
                    mat = "coarse_dirt" if n_macro < 0.52 else ("gravel" if n_macro < 0.80 else "podzol")
                elif n_oil > 0.74:
                    mat = "clay"  # damp puddle / oil stain on cracked concrete
                elif n_patch < 0.20 and n_crack < 0.46:
                    mat = "gravel" if n_macro < 0.6 else "coarse_dirt"
                elif n_patch < 0.52:
                    mat = "andesite" if n_crack < 0.72 else "cobblestone"
                elif n_patch < 0.82:
                    mat = "stone" if n_crack < 0.78 else "andesite"
                else:
                    mat = "smooth_stone" if n_crack < 0.75 else "stone"
            else:
                if slope_16 >= 7 and n_macro < 0.55:
                    mat = "gravel" if n_oil < 0.5 else "coarse_dirt"
                elif n_macro < 0.24 and z > 2492:
                    mat = "gravel"
                elif n_macro < 0.32 and x > -3742:
                    mat = "coarse_dirt"
                else:
                    mat = "grass_block"

            if in_basin and all(o == 0 for o in offsets):
                self.put((x, top_y, z), state(mat))
            else:
                self.emit_framed_up(x, top_y, z, offsets, mat)

        self.features["editable_terrain_cols"] = len(self.editable)

    # ------------------------------------------------------------------
    # PHASE 2: WEST FREIGHT HANGAR & RAISED CONCRETE LOADING DOCK
    # ------------------------------------------------------------------
    def build_west_hangar_and_loading_dock(self):
        """Half-collapsed Soviet brick-and-concrete West Freight Hangar (`X[-3827..-3807], Z[2428..2476]`)
        with attached Raised Concrete Loading Dock Platform (`X[-3806..-3802], Z[2430..2475], Y=64`),
        smooth forklift ramps at both ends, rubber dock bumpers, corrugated metal canopy, and
        2 wide freight loading doorways connecting straight into the hangar interior.
        """
        hx0, hx1 = -3827, -3807
        hz0, hz1 = 2428, 2476
        y0 = YARD_Y  # 62

        # 1. Hangar floor slab & recessed inspection pit
        for x in range(hx0 - 1, hx1 + 6):
            for z in range(hz0 - 1, hz1 + 3):
                if is_motor_yard_protected(x, z):
                    continue
                if hx0 <= x <= hx1 and hz0 <= z <= hz1:
                    self.hangar_cols.add((x, z))
                    self.struct_cols.add((x, z))
                    oil = fbm(x * 0.28, z * 0.28, 701)
                    fmat = "clay" if oil > 0.64 else ("smooth_stone" if (x + z) % 3 != 0 else "stone")
                    self.put((x, y0, z), state(fmat))
                    self.final_y[(x, z)] = y0
                elif z > hz1 and hx0 + 3 <= x <= hx1 - 3:
                    self.put((x, y0, z), state("stone" if (x + z) % 2 == 0 else "smooth_stone"))
                    self.final_y[(x, z)] = y0

        # Recessed inspection pit in center-south of hangar (X[-3820..-3816], Z[2454..2466])
        pit_x0, pit_x1 = -3820, -3816
        pit_z0, pit_z1 = 2454, 2466
        for x in range(pit_x0 - 1, pit_x1 + 2):
            for z in range(pit_z0 - 1, pit_z1 + 2):
                if pit_x0 <= x <= pit_x1 and pit_z0 <= z <= pit_z1:
                    self.put((x, y0 - 3, z), state("stone"))
                    self.put((x, y0 - 2, z), state("orange_concrete" if x == -3818 else "andesite"))
                    self.put((x, y0 - 1, z), state("air"))
                    self.put((x, y0, z), state("air"))
                    if z == pit_z0:
                        self.put((x, y0 - 1, z), state("smooth_stone"))
                    elif z == pit_z0 + 1:
                        self.emit_framed_part(x, y0 - 1, z, "up", (8, 8, 8, 8), "smooth_stone")
                else:
                    self.put((x, y0 - 2, z), state("andesite"))
                    self.put((x, y0 - 1, z), state("stone_bricks"))
                    if (x in (pit_x0 - 1, pit_x1 + 1)) and pit_z0 <= z <= pit_z1 and z % 3 == 0:
                        self.put((x, y0, z), state("emerald_ore"))
                    else:
                        self.put((x, y0, z), state("smooth_stone"))

        # 2. Brick pilasters, precast concrete walls, broken windows & East freight dock doorways
        pier_zs = {2428, 2434, 2440, 2446, 2452, 2458, 2464, 2470, 2476}
        collapsed_z = range(2436, 2449)
        dock_bay1_z = range(2453, 2458)  # 5-block wide freight loading bay 1
        dock_bay2_z = range(2465, 2470)  # 5-block wide freight loading bay 2

        def brick_var(x: int, y: int, z: int) -> str:
            h = det_hash(x * 7 + y, z * 11 + y, 503)
            return "cracked_stone_bricks" if h < 0.24 else "bricks"

        for side_x in (hx0, hx1):
            is_east = side_x == hx1
            for z in range(hz0, hz1 + 1):
                is_pier = z in pier_zs
                in_breach = is_east and (2437 <= z <= 2445)
                in_west_dmg = (not is_east) and (2439 <= z <= 2444)
                in_dock_door = is_east and (z in dock_bay1_z or z in dock_bay2_z)

                if in_breach:
                    dist_mid = abs(z - 2441)
                    max_y = y0 + 2 + min(4, dist_mid)
                elif in_west_dmg:
                    max_y = y0 + 6 + (1 if z in (2439, 2444) else 0)
                else:
                    max_y = y0 + 8  # Y=70

                for y in range(y0 + 1, max_y + 1):
                    if in_dock_door:
                        if y <= y0 + 2:
                            # Solid concrete dock threshold (Y=63..64, flush with raised loading dock!)
                            self.put((side_x, y, z), state("smooth_stone" if y == y0 + 2 else "stone_bricks"))
                        elif y <= y0 + 5:
                            # Open wide freight doorway (Y=65..67 = 3 blocks headroom above Y=64 dock!)
                            self.put((side_x, y, z), state("air"))
                        elif y == y0 + 6:
                            # Heavy steel doorway lintel + hazard trim
                            self.put((side_x, y, z), state("black_concrete"))
                        else:
                            self.put((side_x, y, z), state("quartz_block"))
                        continue

                    if is_pier:
                        mat = "andesite" if y <= y0 + 2 else brick_var(side_x, y, z)
                        self.put((side_x, y, z), state(mat))
                        if not is_east:
                            px = side_x - 1
                            if not is_motor_yard_protected(px, z) and y <= y0 + 8:
                                self.put((px, y, z), state(mat))
                                self.struct_cols.add((px, z))
                    else:
                        if y <= y0 + 2:
                            self.put((side_x, y, z), state("andesite" if y == y0 + 1 else "black_terracotta"))
                        elif y == y0 + 3:
                            self.put((side_x, y, z), state("gray_wool"))
                        elif y0 + 4 <= y <= y0 + 7:
                            local_z = (z - hz0) % 6
                            if local_z in (2, 3, 4):
                                broken = det_hash(side_x + y * 5, z, 613) < 0.28 or (z in collapsed_z)
                                if broken:
                                    if y == y0 + 4 and det_hash(side_x, z, 617) < 0.45:
                                        self.put((side_x, y, z), state("iron_bars", waterlogged="false"))
                                    else:
                                        self.put((side_x, y, z), state("air"))
                                else:
                                    if local_z == 3 and y in (y0 + 5, y0 + 6):
                                        self.put((side_x, y, z), state("iron_bars", waterlogged="false"))
                                    else:
                                        self.put((side_x, y, z), state("gray_stained_glass"))
                            else:
                                self.put((side_x, y, z), state("quartz_block" if y >= y0 + 6 else "gray_wool"))
                        else:
                            self.put((side_x, y, z), state("quartz_block"))

        # Interior concrete ramp-steps from hangar floor (Y=62) up to the two East Dock Doorways (Y=64)
        for bay_z in (dock_bay1_z, dock_bay2_z):
            for z in bay_z:
                # X=-3808: Y=63..64 top step (flush with doorway at X=-3807, Y=64)
                self.put((-3808, y0 + 1, z), state("stone_bricks"))
                self.put((-3808, y0 + 2, z), state("smooth_stone"))
                # X=-3809: Y=63 middle step
                self.put((-3809, y0 + 1, z), state("smooth_stone"))
                # X=-3810: Y=63 sloped half-ramp
                self.emit_framed_part(-3810, y0 + 1, z, "up", (2, 2, 10, 10), "smooth_stone")
                for rx in (-3810, -3809, -3808):
                    self.final_y[(rx, z)] = y0 + (2 if rx == -3808 else 1)

        # North & South gable walls with wide drive-through portals
        for end_z in (hz0, hz1):
            for x in range(hx0 + 1, hx1):
                in_portal = (-3821 <= x <= -3813)
                dx = abs(x - (-3817))
                arch_top = int(round(74.8 - 0.042 * dx * dx))
                for y in range(y0 + 1, arch_top + 1):
                    if in_portal and y <= y0 + 6:
                        if x in (-3821, -3813) and y <= y0 + 5:
                            self.put((x, y, end_z), state("emerald_ore" if y % 2 == 1 else "black_concrete"))
                        else:
                            self.put((x, y, end_z), state("air"))
                    elif in_portal and y == y0 + 7:
                        self.put((x, y, end_z), state("black_concrete"))
                    elif y <= y0 + 2:
                        self.put((x, y, end_z), state("andesite" if y == y0 + 1 else "black_terracotta"))
                    elif y <= y0 + 6:
                        if x <= hx0 + 3 or x >= hx1 - 3:
                            self.put((x, y, end_z), state(brick_var(x, y, end_z)))
                        else:
                            self.put((x, y, end_z), state("quartz_block" if y >= y0 + 5 else "gray_wool"))
                    else:
                        self.put((x, y, end_z), state(brick_var(x, y, end_z)))

                h_l = 74.8 - 0.042 * ((x - (-3817.0)) ** 2)
                h_r = 74.8 - 0.042 * (((x + 1) - (-3817.0)) ** 2)
                y_cap = arch_top + 1
                dl = max(1, min(16, int(round((h_l - arch_top) * 16)) + 8))
                dr = max(1, min(16, int(round((h_r - arch_top) * 16)) + 8))
                if y_cap <= 76:
                    self.emit_framed_part(x, y_cap, end_z, "up", (dl, dl, dr, dr), "bricks")

        # 3. Continuous curved FramedBlocks barrel-vault corrugated metal roof + 6-connected broken trusses
        def roof_y_float(xf: float) -> float:
            u = (xf - (-3816.5)) / 10.6
            return 70.6 + 4.35 * max(0.0, 1.0 - u * u)

        for z in range(hz0 + 1, hz1):
            is_collapsed_bay = z in collapsed_z
            is_truss_z = z in pier_zs
            for x in range(hx0, hx1 + 1):
                y_w = roof_y_float(float(x))
                y_e = roof_y_float(float(x + 1))
                by = int(math.floor(0.5 * (y_w + y_e)))

                survived = not is_collapsed_bay
                if is_collapsed_bay:
                    dist_c = math.hypot((x - (-3813.0)) / 9.5, (z - 2442.0) / 6.8)
                    if dist_c > 1.05 and x < -3817:
                        survived = True

                if survived:
                    dw = max(2, min(16, int(round((y_w - by) * 16))))
                    de = max(2, min(16, int(round((y_e - by) * 16))))
                    rust_n = fbm(x * 0.25, z * 0.25, 811)
                    rmat = "brown_wool" if rust_n > 0.66 else ("cyan_terracotta" if rust_n > 0.36 else "cyan_concrete")
                    self.emit_framed_part(x, by, z, "up", (dw, dw, de, de), rmat)
                    if x == -3817 and z >= 2449:
                        self.put((x, by - 1, z), state("black_concrete"))
                elif is_truss_z and x <= -3821:
                    # Strictly 6-connected broken steel stub cantilevered from west pier
                    self.put((x, by, z), state("black_concrete"))
                    if x > hx0:
                        prev_by = int(math.floor(0.5 * (roof_y_float(float(x - 1)) + roof_y_float(float(x)))))
                        if prev_by < by:
                            self.put((x, prev_by, z), state("black_concrete"))
                        elif prev_by > by:
                            self.put((x - 1, by, z), state("black_concrete"))
                    if x == hx0 + 1:
                        self.emit_framed_part(x, 70, z, "down", (16, 16, 6, 6), "black_concrete")

                if is_truss_z and (not is_collapsed_bay):
                    if hx0 + 1 <= x <= hx1 - 1:
                        is_ch = x in (hx0 + 1, hx1 - 1, -3817)
                        self.put(
                            (x, 71, z),
                            state("black_concrete" if is_ch else "iron_bars", **({} if is_ch else {"waterlogged": "false"})),
                        )
                        if x in (-3823, -3820, -3817, -3814, -3811):
                            for ty in range(72, by):
                                self.put((x, ty, z), state("iron_bars", waterlogged="false"))
                    if x == hx0 + 1:
                        self.emit_framed_part(x, 70, z, "down", (16, 16, 6, 6), "black_concrete")
                    elif x == hx1 - 1:
                        self.emit_framed_part(x, 70, z, "down", (6, 6, 16, 16), "black_concrete")

        # 4. Grounded rubble mound in collapsed bay
        for x in range(-3816, -3807):
            for z in range(2438, 2447):
                d = math.hypot((x - (-3811.5)) / 4.2, (z - 2442.0) / 3.8)
                if d < 1.1:
                    h_rubble = max(0.0, (1.1 - d) * 2.4 + 0.4 * fbm(x * 0.6, z * 0.6, 853))
                    top_ry = y0 + int(math.floor(h_rubble))
                    for ry in range(y0 + 1, top_ry + 1):
                        rm = "bricks" if det_hash(x + ry, z, 857) < 0.45 else ("cobblestone" if det_hash(x, z + ry, 859) < 0.78 else "andesite")
                        self.put((x, ry, z), state(rm))
                    if -3814 <= x <= -3810 and 2440 <= z <= 2444:
                        self.emit_framed_part(x, top_ry + 1, z, "up", (3, 5, 11, 9), "brown_wool" if (x + z) % 2 == 0 else "cyan_terracotta")
                    elif top_ry > y0:
                        d_r = max(4, min(14, int(round((h_rubble - math.floor(h_rubble)) * 14)) + 3))
                        self.emit_framed_part(x, top_ry + 1, z, "up", (d_r, max(2, d_r - 3), max(2, d_r - 2), d_r), "cobblestone")
                    self.final_y[(x, z)] = top_ry + 1

        # 5. RAISED CONCRETE LOADING DOCK PLATFORM (`X[-3806..-3802], Z[2430..2475]`, top deck Y=64!)
        dx0, dx1 = -3806, -3802
        dz0, dz1 = 2430, 2475
        for x in range(dx0, dx1 + 1):
            for z in range(dz0, dz1 + 1):
                self.struct_cols.add((x, z))
                is_edge = x == dx1
                if z <= 2435:
                    # Smooth north concrete forklift ramp: Z=2430 -> Y=62.3 .. Z=2435 -> Y=64.0
                    h_n = 63.0 + 2.0 * ((z - 2430.0) / 6.0)
                    h_s = 63.0 + 2.0 * ((z + 1 - 2430.0) / 6.0)
                    top_by = int(math.ceil(max(h_n, h_s))) - 1
                    for py in range(y0 + 1, top_by):
                        self.put((x, py, z), state("stone_bricks" if is_edge else "stone"))
                    dn = max(1, min(16, int(round((h_n - top_by) * 16))))
                    ds = max(1, min(16, int(round((h_s - top_by) * 16))))
                    self.emit_framed_part(x, top_by, z, "up", (dn, ds, ds, dn), "gray_wool" if is_edge else "smooth_stone")
                    self.final_y[(x, z)] = top_by
                elif z >= 2470:
                    # Smooth south concrete forklift ramp: Z=2470 -> Y=64.0 .. Z=2475 -> Y=62.3
                    h_n = 65.0 - 2.0 * ((z - 2470.0) / 6.0)
                    h_s = 65.0 - 2.0 * ((z + 1 - 2470.0) / 6.0)
                    top_by = int(math.ceil(max(h_n, h_s))) - 1
                    for py in range(y0 + 1, top_by):
                        self.put((x, py, z), state("stone_bricks" if is_edge else "stone"))
                    dn = max(1, min(16, int(round((h_n - top_by) * 16))))
                    ds = max(1, min(16, int(round((h_s - top_by) * 16))))
                    self.emit_framed_part(x, top_by, z, "up", (dn, ds, ds, dn), "gray_wool" if is_edge else "smooth_stone")
                    self.final_y[(x, z)] = top_by
                else:
                    # Flat elevated solid concrete loading dock deck at Y=64!
                    self.put((x, y0 + 1, z), state("stone_bricks" if is_edge else "stone"))
                    if is_edge and z in (2452, 2457, 2464, 2469):
                        # Hazard stripes flanking the truck docking bays
                        self.put((x, y0 + 2, z), state("emerald_ore"))
                    elif is_edge and z in (2453, 2456, 2465, 2468):
                        # Black rubber dock bumpers along east edge
                        self.put((x, y0 + 2, z), state("black_concrete"))
                    else:
                        dmat = "gray_wool" if is_edge else ("clay" if fbm(x * 0.3, z * 0.3, 733) > 0.72 else "smooth_stone")
                        self.put((x, y0 + 2, z), state(dmat))
                    self.final_y[(x, z)] = y0 + 2
                    # Allow ZCraft dock cargo props on inner/mid flat dock deck (Z=2438..2468)
                    if dx0 <= x <= dx1 - 1 and 2437 <= z <= 2469:
                        self.prop_exempt_cols.add((x, z))

        # Projecting black rubber dock bumpers along the east vertical face (X=-3801, Y=64) at non-truck bays too
        for bz in (2440, 2443, 2446, 2449, 2460, 2462):
            self.emit_framed_part(-3801, y0 + 2, bz, "west", (5, 5, 5, 5), "black_concrete")
            self.struct_cols.add((-3801, bz))

        # Sloped Corrugated Metal Dock Canopy (`X[-3806..-3801], Z[2449..2471], Y=69..68`) on `framed_post` columns!
        for z in range(2449, 2472):
            for i, cx in enumerate(range(-3806, -3800)):
                # Smooth downward slope from Y=69.5 at wall to Y=68.2 at outer overhang
                y_l = 69.5 - 0.22 * i
                y_r = 69.5 - 0.22 * (i + 1)
                cy = int(math.floor(0.5 * (y_l + y_r)))
                dl = max(2, min(16, int(round((y_l - cy) * 16))))
                dr = max(2, min(16, int(round((y_r - cy) * 16))))
                cmat = "brown_wool" if (cx + z) % 4 == 0 else ("cyan_terracotta" if z % 2 == 0 else "cyan_concrete")
                self.emit_framed_part(cx, cy, z, "up", (dl, dl, dr, dr), cmat)
            if z in (2450, 2459, 2470):
                # Solid `framed_post` steel canopy columns resting on dock deck Y=64!
                for py in range(y0 + 3, 68):
                    self.emit_post(-3802, py, z, "black_concrete", axis="y")
                self.put((-3802, 68, z), state("black_concrete"))
                self.prop_exempt_cols.discard((-3802, z))

        # South drive-in portal awning
        for x in range(-3823, -3810):
            self.emit_framed_part(x, 69, 2477, "up", (11, 7, 7, 11), "brown_wool" if x % 3 == 0 else "cyan_terracotta")
            self.emit_framed_part(x, 69, 2478, "up", (7, 3, 3, 7), "cyan_concrete" if x % 2 == 0 else "brown_wool")
            if x in (-3822, -3812):
                self.put((x, 70, 2477), state("iron_bars", waterlogged="false"))

        # 6. Wall & ceiling `raidpack:bunker_cable` power runs (ZERO vanilla chains!)
        for z in range(2449, 2472):
            if self.name((-3806, 70, z)) == "minecraft:air" and self.name((-3807, 70, z)) not in AIR:
                self.place_cable(-3806, 70, z, axis="z", mount="wall_west")
        for z in range(2449, 2475):
            if self.name((-3817, 73, z)) == "minecraft:air" and self.name((-3817, 74, z)) not in AIR:
                self.place_cable(-3817, 73, z, axis="z", mount="ceiling")
        for z in range(2453, 2474):
            if self.name((-3826, 65, z)) == "minecraft:air" and self.name((-3827, 65, z)) not in AIR:
                self.place_cable(-3826, 65, z, axis="z", mount="wall_west")

        self.features["west_freight_hangar"] = 1
        self.features["raised_loading_dock"] = 1

    # ------------------------------------------------------------------
    # PHASE 3: 2-STORY WEIGHBRIDGE DISPATCH OFFICE & TRUCK SCALE
    # ------------------------------------------------------------------
    def build_dispatch_office_and_weighbridge(self):
        """2-story Soviet red-brick & concrete Weighbridge Dispatch House (`X[-3813..-3803], Z[2376..2387]`),
        recessed steel Truck Weighbridge Scale embedded in the entrance road (`X[-3800..-3796], Z[2376..2387]`),
        and angled raised striped boom barrier at `Z=2374`.
        """
        y0 = YARD_Y  # 62
        dx0, dx1 = -3813, -3803
        dz0, dz1 = 2376, 2387

        def brick_m(x: int, y: int, z: int) -> str:
            return "cracked_stone_bricks" if det_hash(x * 5 + y, z * 9 + y, 311) < 0.25 else "bricks"

        # 1. Ground Floor (`Y=63..66`) & Concrete Foundation
        for x in range(dx0, dx1 + 1):
            for z in range(dz0, dz1 + 1):
                self.struct_cols.add((x, z))
                is_wall = x in (dx0, dx1) or z in (dz0, dz1)
                is_corner = x in (dx0, dx1) and z in (dz0, dz1)
                is_door = x == dx1 and z in (2381, 2382)
                is_win = (
                    (x == dx1 and z in (2378, 2385))
                    or (z in (dz0, dz1) and x in (-3810, -3809, -3806, -3805))
                    or (x == dx0 and z in (2379, 2384))
                )
                self.put((x, y0, z), state("smooth_stone" if not is_wall else "andesite"))
                self.final_y[(x, z)] = y0
                if not is_wall:
                    self.prop_exempt_cols.add((x, z))
                for y in range(y0 + 1, y0 + 5):
                    if not is_wall:
                        self.put((x, y, z), state("air"))
                    elif is_door and y <= y0 + 3:
                        self.put((x, y, z), state("air"))
                    elif is_corner:
                        self.put((x, y, z), state("gray_wool" if y == y0 + 1 else "stone_bricks"))
                    elif y == y0 + 1:
                        self.put((x, y, z), state("andesite"))
                    elif is_win and y in (y0 + 2, y0 + 3):
                        self.put((x, y, z), state("gray_stained_glass"))
                    else:
                        self.put((x, y, z), state(brick_m(x, y, z)))
                # Reinforced concrete floor slab for 2nd story at Y=67 (with stair hatch left open!)
                self.put((x, y0 + 5, z), state("quartz_block" if is_wall else "smooth_stone"))

        # Concrete entrance canopy above east door (`X=-3802, Z=2380..2383, Y=66`)
        for z in range(2380, 2384):
            self.emit_framed_part(-3802, y0 + 4, z, "down", (7, 7, 5, 5), "gray_wool")
            self.struct_cols.add((-3802, z))

        # 2. Second-Floor Panoramic Observation Post (`X[-3812..-3803], Z[2377..2386], Y[68..71]`)
        ux0, ux1 = -3812, -3803
        uz0, uz1 = 2377, 2386
        for x in range(ux0, ux1 + 1):
            for z in range(uz0, uz1 + 1):
                is_wall = x in (ux0, ux1) or z in (uz0, uz1)
                is_corner = x in (ux0, ux1) and z in (uz0, uz1)
                for y in range(y0 + 6, y0 + 10):  # Y=68..71
                    if not is_wall:
                        self.put((x, y, z), state("air"))
                    elif is_corner:
                        self.put((x, y, z), state("stone_bricks"))
                    elif y == y0 + 6:
                        # Brick & concrete lower parapet sill (Y=68)
                        self.put((x, y, z), state(brick_m(x, y, z)))
                    elif y in (y0 + 7, y0 + 8):
                        # Continuous panoramic Soviet dispatch observation windows (Y=69..70)!
                        if (x in (ux0, ux1) and (z - uz0) % 3 == 0) or (z in (uz0, uz1) and (x - ux0) % 3 == 0):
                            self.put((x, y, z), state("gray_wool"))
                        else:
                            self.put((x, y, z), state("gray_stained_glass"))
                    else:
                        # Top concrete roof cornice band (Y=71)
                        self.put((x, y, z), state("quartz_block"))
                # Sloped corrugated FramedBlocks roof cap (Y=72) sloping gently west
                d_roof = max(3, min(14, 13 - (ux1 - x)))
                rm = "cyan_terracotta" if (x + z) % 3 != 0 else "brown_wool"
                self.emit_framed_part(x, y0 + 10, z, "up", (max(2, d_roof - 1), max(2, d_roof - 1), d_roof, d_roof), rm)

        # Brick parapet trim along exposed ground-floor west/north/south ledges
        for x in range(dx0, dx1 + 1):
            for z in (dz0, dz1):
                self.emit_framed_part(x, y0 + 6, z, "up", (6, 6, 6, 6), "gray_wool")
        for z in range(dz0 + 1, dz1):
            self.emit_framed_part(dx0, y0 + 6, z, "up", (6, 6, 6, 6), "gray_wool")

        # Interior Concrete & Steel Staircase + Ladder from Ground Floor (Y=63) to 2nd Floor (Y=68)
        # Along north interior wall: X=-3811..-3807, Z=2377 (steps rising east->west, then ladder or full stairs!)
        # Clean walk-up stone_brick_stairs rising from Y=63 at X=-3807 -> Y=67 at X=-3811 (5 steps along Z=2378)!
        for i, sx in enumerate((-3806, -3807, -3808, -3809, -3810)):
            sy = y0 + 1 + i  # 63, 64, 65, 66, 67
            self.put((sx, sy, 2378), state("stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false"))
            if i > 0:
                self.put((sx, sy - 1, 2378), state("stone_bricks"))
            # Open stairwell ceiling hatch above every step so player never bumps head!
            for hy in range(sy + 1, y0 + 9):
                if hy == y0 + 5 or hy == y0 + 6:
                    self.put((sx, hy, 2378), state("air"))
            self.prop_exempt_cols.discard((sx, 2378))
        # Landing at X=-3811, Z=2378, Y=67 (flush with 2nd floor!) + stair rail on south side
        self.put((-3811, y0 + 5, 2378), state("smooth_stone"))
        for rx in (-3809, -3808, -3807):
            self.put((rx, y0 + 6, 2379), state("iron_bars", waterlogged="false"))
            self.prop_exempt_cols.discard((rx, 2379))

        # Upper-floor weighbridge control console against panoramic east window (X=-3804, Z=2381..2383, Y=68)
        for cz in (2381, 2382, 2383):
            self.put((-3804, y0 + 6, cz), state("orange_glazed_terracotta", facing="west"))
        # Roof communications mast & `raidpack:bunker_cable` power run along east facade
        for my in range(y0 + 11, y0 + 15):
            self.put((-3805, my, 2379), state("iron_bars", waterlogged="false"))
        for z in range(dz0 + 1, dz1):
            if self.name((dx1 + 1, y0 + 5, z)) == "minecraft:air" and self.name((dx1, y0 + 5, z)) not in AIR:
                self.place_cable(dx1 + 1, y0 + 5, z, axis="z", mount="wall_west")

        # 3. Recessed Steel Truck Weighbridge Scale (`Автомобильная весовая`) in haul road `X[-3800..-3796], Z[2376..2387]`
        for x in range(-3801, -3794):
            for z in range(2376, 2388):
                if x in (-3801, -3795):
                    # Hazard concrete scale curb edging
                    self.put((x, y0, z), state("emerald_ore" if z % 2 == 0 else "gray_wool"))
                elif z in (2376, 2387):
                    # Steel entry/exit drain grating strips
                    self.put((x, y0, z), state("orange_concrete"))
                else:
                    # Heavy riveted steel weighbridge deck plates
                    self.put((x, y0, z), state("black_concrete" if x in (-3800, -3796) else "cyan_terracotta"))
                self.final_y[(x, z)] = y0

        # 4. Raised/Angled Striped Boom Barrier (`Шлагбаум`) at North Gate (`Z=2374`, cleanly walkable underneath!)
        # Heavy pedestal at (-3802, Y=63..64, Z=2374), counterweight at (-3803, 64, 2374), raised angled arm rising east-up!
        self.put((-3802, y0 + 1, 2374), state("emerald_ore"))
        self.put((-3802, y0 + 2, 2374), state("black_concrete"))
        self.put((-3802, y0 + 3, 2374), state("terracotta"))
        self.emit_post(-3803, y0 + 2, 2374, "black_concrete", axis="x")
        # Raised angled boom arm (Y=65..67 over X=-3801..-3797 — leaves Y=63..64 wide open for walking & trucks!)
        for bx, by, bmat in (
            (-3801, 65, "terracotta"),
            (-3800, 65, "white_concrete"),
            (-3800, 66, "terracotta"),
            (-3799, 66, "white_concrete"),
            (-3798, 66, "terracotta"),
            (-3798, 67, "white_concrete"),
            (-3797, 67, "terracotta"),
        ):
            self.emit_post(bx, by, 2374, bmat, axis="x")
        # Opposite catch-post on east side of gate (`X=-3794, Z=2374`)
        self.put((-3794, y0 + 1, 2374), state("emerald_ore"))
        self.emit_post(-3794, y0 + 2, 2374, "black_concrete", axis="y")
        self.struct_cols.update({(-3803, 2374), (-3802, 2374), (-3794, 2374)})

        self.features["dispatch_weighbridge_office"] = 1

    # ------------------------------------------------------------------
    # PHASE 4: HERO LANDMARK — RAIL-MOUNTED SOVIET GANTRY CRANE (Y=62..86)
    # ------------------------------------------------------------------
    def build_gantry_crane(self):
        """Towering 24m Soviet Rail-Mounted A-Frame Gantry Crane (`Козловой контейнерный кран`):
          - Embedded twin steel rails (`X=-3780` West, `X=-3747` East, `Z=2376..2481`) + end bumpers.
          - Heavy bogie trucks + strictly 6-connected oxidized steel A-frame legs (`Z=2415..2427`, `Y=63..82`).
          - Walkable caged vertical steel ladder on West leg (`X=-3782, Z=2421, Y=63..82`) with rest landing.
          - 47-block tapered space-frame truss bridge girder (`X[-3788..-3742], Z[2419..2423], Y[82..86]`)
            with rusted-grating catwalk deck (`Y=82, Z=2422`) and continuous safety railings.
          - Glazed Crane Operator's Cabin (`X[-3777..-3773], Z[2423..2427], Y[77..81]`) accessed via
            internal ladder hatch from the bridge catwalk.
          - Trolley (`X[-3766..-3761]`) + 4 strictly 6-connected vertical hoist cables (`Y=77..81`) +
            spreader beam (`Y=76`) + suspended 40-ft weathered slate-blue container (`Y=72..75`)!
        """
        y0 = YARD_Y  # 62
        west_x, east_x = -3780, -3747
        rail_z0, rail_z1 = 2376, 2481

        # 1. Embedded Steel Crane Rails & End Bumper Stops
        for rx in (west_x, east_x):
            for z in range(rail_z0, rail_z1 + 1):
                self.put((rx, y0, z), state("black_concrete"))
                self.final_y[(rx, z)] = y0
                self.struct_cols.add((rx, z))
                # Concrete rail sleeper shoulder strips
                for sx in (rx - 1, rx + 1):
                    if (sx, z) not in self.road_cols:
                        self.put((sx, y0, z), state("smooth_stone" if z % 3 != 0 else "andesite"))
                        self.final_y[(sx, z)] = y0
            # Heavy concrete + yellow-black hazard rail bumper stops at both ends
            for bz in (rail_z0 - 1, rail_z1 + 1):
                self.put((rx, y0, bz), state("stone_bricks"))
                self.put((rx, y0 + 1, bz), state("emerald_ore"))
                self.emit_framed_part(rx, y0 + 2, bz, "up", (10, 10, 10, 10), "black_concrete")
                self.struct_cols.add((rx, bz))

        # 2. Heavy Wheel Bogies & Strictly 6-Connected A-Frame Gantry Legs (`Z=2415..2427`, `Y=63..82`)
        leg_z_center = 2421
        for leg_x in (west_x, east_x):
            # Grounded rail wheel bogie beam (`Z=2414..2428, Y=63..64`)
            for z in range(2414, 2429):
                self.struct_cols.add((leg_x, z))
                if z in (2414, 2428):
                    self.put((leg_x, y0 + 1, z), state("emerald_ore"))
                    self.emit_framed_part(leg_x, y0 + 2, z, "up", (8, 8, 8, 8), "black_concrete")
                elif z in (2415, 2417, 2425, 2427):
                    # Bogie wheel housings
                    self.put((leg_x, y0 + 1, z), state("black_concrete"))
                    self.put((leg_x, y0 + 2, z), state("redstone_ore"))
                else:
                    # Heavy horizontal tie-beam bridging bogie axles
                    self.emit_framed_part(leg_x, y0 + 1, z, "down", (8, 8, 8, 8), "black_concrete")
                    self.put((leg_x, y0 + 2, z), state("terracotta" if z % 2 == 0 else "redstone_ore"))

            # Twin inclined A-frame legs rising smoothly from Z=2416 / 2426 (Y=65) -> Z=2419 / 2423 (Y=82)
            # Strictly 6-connected: whenever integer Z steps inward by 1, overlap both Z cells at that Y!
            prev_zn, prev_zs = 2416, 2426
            for y in range(65, 83):
                t = (y - 65) / 17.0
                zn = int(round(2416 + 3.0 * t))  # 2416 -> 2419
                zs = int(round(2426 - 3.0 * t))  # 2426 -> 2423
                mat = "terracotta" if (y % 3 != 0) else "redstone_ore"
                for zz in {zn, prev_zn, zs, prev_zs}:
                    self.put((leg_x, y, zz), state(mat))
                # Heavy steel knee-brace gussets at top & base
                if y in (65, 66, 80, 81, 82):
                    self.put((leg_x, y, zn), state("black_concrete"))
                    self.put((leg_x, y, zs), state("black_concrete"))
                # Horizontal steel portal cross-ties between north & south legs at Y=71, 76, 81
                if y in (71, 76, 81):
                    for mz in range(zn + 1, zs):
                        self.put((leg_x, y, mz), state("black_concrete" if y == 81 else "terracotta"))
                else:
                    # Strictly 6-connected lattice iron_bars web inside A-frame portal
                    if zn < leg_z_center < zs:
                        self.put((leg_x, y, leg_z_center), state("iron_bars", waterlogged="false"))
                    if y in (68, 74, 79):
                        for mz in range(zn + 1, zs):
                            self.put((leg_x, y, mz), state("iron_bars", waterlogged="false"))
                prev_zn, prev_zs = zn, zs

            # Side lateral knee-braces tying legs solidly into the overhead bridge girder at Y=79..81
            for bx_off in (-1, 1):
                for kz in (2419, 2423):
                    self.put((leg_x + bx_off, 81, kz), state("black_concrete"))
                    self.put((leg_x + bx_off, 80, kz), state("terracotta"))
                    self.emit_framed_part(
                        leg_x + bx_off,
                        79,
                        kz,
                        "down",
                        (16, 16, 6, 6) if bx_off > 0 else (6, 6, 16, 16),
                        "terracotta",
                    )

        # 3. Walkable Caged Steel Access Ladder + Intermediate Rest Platform on West Leg (`X=-3780`)
        # Solid steel backing mast at X=-3781, Z=2421, Y=63..82 (connected to West leg at Y=64, 71, 76, 81!)
        self.struct_cols.update({(-3781, 2421), (-3782, 2421), (-3782, 2420), (-3782, 2422)})
        for y in range(63, 83):
            self.put((-3781, y, 2421), state("black_concrete"))
            # Ladder climbs flush on west face of the backing mast (`X=-3782, Z=2421`, facing="west")
            self.put((-3782, y, 2421), state("ladder", facing="west", waterlogged="false"))
            # Anchor mast back into West leg at structural tie elevations
            if y in (64, 71, 76, 81, 82):
                self.put((-3780, y, 2421), state("black_concrete"))
        # Safety cage hoops flanking ladder at Y=67..81 (Z=2420 and Z=2422 — never blocking ladder cell!)
        for y in range(67, 82, 2):
            self.put((-3782, y, 2420), state("iron_bars", waterlogged="false"))
            self.put((-3782, y, 2422), state("iron_bars", waterlogged="false"))
        # Intermediate grated rest landing at Y=72 beside ladder (`X=-3781..-3782, Z=2420, 2422`)
        for lz in (2420, 2422):
            self.put((-3781, 72, lz), state("orange_concrete"))
            self.put((-3782, 72, lz), state("orange_concrete"))
            self.put((-3782, 73, lz), state("iron_bars", waterlogged="false"))
        # Top landing bridge stepping smoothly from ladder (-3782, 82, 2421) onto main bridge catwalk (Z=2422, Y=82)!
        self.put((-3781, 82, 2422), state("orange_concrete"))
        self.put((-3782, 82, 2422), state("orange_concrete"))
        self.put((-3783, 82, 2421), state("orange_concrete"))
        self.put((-3783, 82, 2422), state("orange_concrete"))
        self.put((-3783, 83, 2421), state("iron_bars", waterlogged="false"))

        # 4. 47-Block Tapered Space-Frame Truss Bridge Girder (`X[-3788..-3742], Z[2419..2423], Y[82..86]`)
        bx0, bx1 = -3788, -3742
        for x in range(bx0, bx1 + 1):
            # Taper cantilever tips smoothly downward on far west (X<-3784) and far east (X>-3745)
            west_tip = max(0, (-3784) - x)  # 0..4
            east_tip = max(0, x - (-3745))  # 0..3
            tip = max(west_tip, east_tip)
            top_y = 86 - (tip // 2)  # 86 across main span, tapering to 84 at outer tips

            # Bottom heavy steel girder chords at Y=82 along North (Z=2419) & South (Z=2423)
            self.put((x, 82, 2419), state("black_concrete" if x % 4 == 0 else "terracotta"))
            self.put((x, 82, 2423), state("black_concrete" if x % 4 == 0 else "terracotta"))
            # Cross-beams at every 4 blocks + grated walkable bridge catwalk along Z=2422 (`Y=82`)!
            if bx0 + 2 <= x <= bx1 - 2:
                self.put((x, 82, 2422), state("orange_concrete"))  # Walkable rusted steel catwalk grating!
                self.put((x, 83, 2423), state("iron_bars", waterlogged="false"))  # South safety guardrail
            if x % 4 == 0 or x in (bx0, bx1, west_x, east_x):
                for mz in (2420, 2421):
                    self.put((x, 82, mz), state("black_concrete"))
                # Vertical steel truss posts on both faces
                for ty in range(83, top_y):
                    self.put((x, ty, 2419), state("terracotta"))
                    self.put((x, ty, 2423), state("terracotta"))
                # Top transverse truss tie
                for mz in range(2420, 2423):
                    self.put((x, top_y, mz), state("black_concrete"))
            else:
                # Strictly 6-connected open truss lattice web (`iron_bars` on North & South faces so sky shows through!)
                if x % 2 == 0:
                    for ty in range(83, top_y):
                        self.put((x, ty, 2419), state("iron_bars", waterlogged="false"))
                        if ty >= 84:
                            self.put((x, ty, 2423), state("iron_bars", waterlogged="false"))
                elif top_y >= 85:
                    self.put((x, 84, 2419), state("iron_bars", waterlogged="false"))
                    self.put((x, 85, 2423), state("iron_bars", waterlogged="false"))

            # Top steel girder chords along North & South
            self.put((x, top_y, 2419), state("redstone_ore" if x % 3 == 0 else "terracotta"))
            self.put((x, top_y, 2423), state("redstone_ore" if x % 3 == 0 else "terracotta"))

            # Festoon armored power cable bolted flush under North girder chord (`Y=81, Z=2419`)
            if west_x + 2 <= x <= east_x - 2 and x % 4 != 0:
                if self.name((x, 81, 2419)) == "minecraft:air" and self.name((x, 82, 2419)) not in AIR:
                    self.place_cable(x, 81, 2419, axis="x", mount="ceiling")

        # 5. Glazed Crane Operator's Cabin (`Кабина крановщика`) suspended under bridge (`X[-3777..-3773], Z[2423..2427], Y[77..81]`)
        cx0, cx1 = -3777, -3773
        cz0, cz1 = 2423, 2427
        for x in range(cx0, cx1 + 1):
            for z in range(cz0, cz1 + 1):
                is_wall = x in (cx0, cx1) or z in (cz0, cz1)
                is_corner = x in (cx0, cx1) and z in (cz0, cz1)
                # Cabin floor Y=77, roof Y=81 (bolted directly into bridge chord at Y=82 along Z=2423!)
                self.put((x, 77, z), state("black_concrete" if is_wall else "cyan_terracotta"))
                self.put((x, 81, z), state("black_concrete" if is_wall else "terracotta"))
                # Heavy steel hanger struts bolting cabin roof to main girder at Z=2423, Y=82
                if z == cz0 and x in (cx0, cx1):
                    self.put((x, 82, z), state("black_concrete"))
                for y in (78, 79, 80):
                    if not is_wall:
                        self.put((x, y, z), state("air"))
                    elif is_corner:
                        self.put((x, y, z), state("terracotta"))
                    elif y == 78:
                        self.put((x, y, z), state("cyan_wool"))
                    else:
                        # Panoramic wrap-around glazed windows on East, South, West & North!
                        self.put((x, y, z), state("gray_stained_glass"))

        # Interior Operator's Control Console (`orange_glazed_terracotta` overlooking yard!)
        self.put((-3775, 78, 2426), state("orange_glazed_terracotta", facing="north"))
        self.put((-3774, 78, 2426), state("gray_concrete"))

        # Internal Ladder Hatch connecting Bridge Catwalk (`Y=82, Z=2422`) <-> Operator Cabin (`Y=78, Z=2424`)!
        # Solid steel backing column at X=-3777, Z=2424 (cabin west wall) & ladder at X=-3776, Z=2424, Y=78..82
        # Open passage on catwalk at (-3776, 82..84, 2423) so player steps directly from catwalk Z=2422 onto ladder!
        for y in range(78, 83):
            self.put((-3777, y, 2424), state("black_concrete"))
            self.put((-3776, y, 2424), state("ladder", facing="east", waterlogged="false"))
        self.put((-3776, 81, 2423), state("air"))
        self.put((-3776, 82, 2423), state("orange_concrete"))  # Walkable step platform right beside ladder hatch!
        self.put((-3776, 83, 2423), state("air"))  # Open gap in south guardrail to step onto cabin ladder!
        self.put((-3776, 84, 2423), state("air"))
        self.put((-3776, 83, 2424), state("air"))
        # Guardrails around the external hatch rim at Y=82..83
        for gx in (-3777, -3775):
            self.put((gx, 82, 2424), state("black_concrete"))
            self.put((gx, 83, 2424), state("iron_bars", waterlogged="false"))

        # 6. Overhead Trolley (`X[-3766..-3761], Z[2419..2423], Y[81..85]`), 4 Vertical Hoist Cables (`Y=77..81`),
        #    Spreader Beam (`Y=76`) & Suspended 40-ft Slate-Blue Container (`X[-3765..-3762], Z[2415..2426], Y[72..75]`)!
        # Trolley winch carriage straddling bridge chords (leaving Z=2422 catwalk clear at Y=83..84 for walking!)
        for x in range(-3766, -3760):
            for z in (2419, 2420, 2421):
                self.put((x, 82, z), state("black_concrete"))
                self.put((x, 83, z), state("redstone_ore" if z == 2420 else "black_concrete"))
                self.put((x, 84, z), state("cyan_terracotta" if -3765 <= x <= -3762 else "black_concrete"))
            # Underslung trolley hoist sheaves at Y=81 (strictly connected to Y=82!)
            for z in (2419, 2420, 2421, 2422, 2423):
                if x in (-3765, -3762) or z in (2419, 2423):
                    self.put((x, 81, z), state("black_concrete"))

        # 4 continuous, strictly 6-connected heavy vertical steel hoist cables (`Y=77..80`) from trolley (`Y=81`) to spreader (`Y=76`)
        for hx in (-3765, -3762):
            for hz in (2419, 2423):
                for hy in range(77, 81):
                    self.emit_post(hx, hy, hz, "black_concrete", axis="y")

        # Heavy steel Spreader Beam frame at Y=76 gripping the suspended container roof (`Y=75`)
        for z in range(2415, 2427):
            for x in range(-3765, -3761):
                is_spreader_rail = x in (-3765, -3762) or z in (2415, 2419, 2423, 2426)
                if is_spreader_rail:
                    is_twistlock = x in (-3765, -3762) and z in (2415, 2426)
                    self.put((x, 76, z), state("emerald_ore" if is_twistlock else "black_concrete"))

        # Suspended 40-ft weathered slate-blue shipping container (`X[-3765..-3762], Z[2415..2426], Y[72..75]`)
        self.build_container(
            x0=-3765,
            z0=2415,
            axis="z",
            length=12,
            tier=0,
            palette="slate",
            open_ends="none",
            y_base_override=72,
            suspended=True,
            label="suspended_midlift_40ft",
        )

        self.features["gantry_crane"] = 1
        self.features["gantry_crane_height"] = 86 - y0

    # ------------------------------------------------------------------
    # PHASE 5: DENSE TACTICAL CONTAINER YARD (32 SHIPPING CONTAINERS!)
    # ------------------------------------------------------------------
    def build_container(
        self,
        *,
        x0: int,
        z0: int,
        axis: str,
        length: int,
        tier: int,
        palette: str,
        open_ends: str = "none",
        walkable_roof: bool = False,
        y_base_override: int | None = None,
        suspended: bool = False,
        label: str = "",
    ):
        """Build a realistic weathered 20-ft (len=7) or 40-ft (len=12) ISO shipping container
        (width 4, height 4).
        - Tier 1 ground containers (`tier=1`): floor at `Y=62` (`spruce_planks` for open containers),
          walls `Y=63..65`, roof `Y=66` (flush walk-in, 3-block headroom!).
        - Tier 2 stacked containers (`tier=2`): floor `Y=66`, walls `Y=67..69`, roof `Y=70`.
        - Swung-open double steel doors modeled with thin `FramedBlocks` panels at every open end!
        """
        c_main, c_rib, c_wear, c_trim = CONTAINER_PALETTES[palette]
        if y_base_override is not None:
            y_bot = y_base_override  # bottom layer of container body (e.g., 72 for suspended)
            y_top = y_base_override + 3  # roof layer (75)
            has_floor_layer = True
        else:
            y_bot = YARD_Y + 1 + (tier - 1) * 4  # Tier 1: 63, Tier 2: 67
            y_top = y_bot + 3  # Tier 1: 66, Tier 2: 70
            has_floor_layer = False

        # Local (u in 0..length-1, v in 0..3) -> world (x, z)
        def to_xz(u: int, v: int) -> tuple[int, int]:
            return (x0 + u, z0 + v) if axis == "x" else (x0 + v, z0 + u)

        is_open_start = open_ends in ("both", "start", "north", "west")
        is_open_end = open_ends in ("both", "end", "south", "east")
        is_any_open = is_open_start or is_open_end

        for u in range(length):
            for v in range(4):
                x, z = to_xz(u, v)
                if not suspended:
                    self.struct_cols.add((x, z))
                    # Ground floor deck at Y=62 for Tier 1
                    if tier == 1:
                        if is_any_open and v in (1, 2) and 1 <= u <= length - 2:
                            # Authentic weathered spruce-plank wooden container floor!
                            self.put((x, YARD_Y, z), state("spruce_planks"))
                            self.prop_exempt_cols.add((x, z))
                        elif is_any_open and v in (1, 2) and ((u == 0 and is_open_start) or (u == length - 1 and is_open_end)):
                            self.put((x, YARD_Y, z), state("black_concrete"))  # Steel door threshold sill
                        else:
                            self.put((x, YARD_Y, z), state("andesite"))
                        self.final_y[(x, z)] = YARD_Y

                is_corner_col = u in (0, length - 1) and v in (0, 3)
                is_side_wall = v in (0, 3)
                is_end_wall = u in (0, length - 1) and v in (1, 2)

                # Wall/interior elevation range
                y_start = y_bot + (1 if has_floor_layer else 0)
                if has_floor_layer:
                    # Solid steel underside floor deck for suspended container
                    self.put((x, y_bot, z), state(c_trim if (is_side_wall or u in (0, length - 1)) else c_rib))

                for y in range(y_start, y_top):
                    if is_corner_col:
                        # Heavy vertical steel ISO corner posts
                        self.put((x, y, z), state(c_trim if y in (y_start, y_top - 1) else c_main))
                    elif is_side_wall:
                        # Vertical corrugated steel rib rhythm + organic weathered wear patches
                        wear_h = det_hash(x * 3 + y, z * 5 + y, 719)
                        if u % 2 == 0:
                            mat = c_wear if wear_h < 0.22 else c_rib
                        else:
                            mat = c_wear if wear_h < 0.16 else c_main
                        self.put((x, y, z), state(mat))
                    elif is_end_wall:
                        if (u == 0 and is_open_start) or (u == length - 1 and is_open_end):
                            # Wide open cargo doorway!
                            self.put((x, y, z), state("air"))
                        else:
                            # Closed double steel cargo doors with vertical locking bar accent
                            mat = c_trim if (v == 1 and y == y_start + 1) else c_rib
                            self.put((x, y, z), state(mat))
                    else:
                        # Hollow interior
                        self.put((x, y, z), state("air"))

                # Roof layer (y_top)
                if is_corner_col:
                    self.put((x, y_top, z), state(c_trim))
                elif is_side_wall or is_end_wall:
                    self.put((x, y_top, z), state(c_main if u % 2 == 1 else c_rib))
                else:
                    # Corrugated roof sheet: full 16/16 if walkable or Tier-2 stackable, subtle 14/16 inset ribs otherwise
                    rm = c_wear if det_hash(x, z, 727) < 0.28 else (c_rib if u % 2 == 0 else c_main)
                    if walkable_roof or tier == 1 or suspended:
                        self.put((x, y_top, z), state(rm))
                    else:
                        self.emit_framed_part(x, y_top, z, "up", (14, 14, 14, 14), rm)

        # Model swung-open double steel doors (`FramedBlocks` thin vertical panels flanking the open doorway!)
        if is_open_start:
            door_u = -1
            for dv in (0, 3):
                dx, dz = to_xz(door_u, dv)
                if not suspended and X0 < dx < X1 and Z0 < dz < Z1:
                    face = ("south" if dv == 0 else "north") if axis == "x" else ("east" if dv == 0 else "west")
                    for dy in range(y_bot, y_top):
                        self.emit_framed_part(dx, dy, dz, face, (4, 4, 4, 4), c_main if dy != y_bot else c_trim)
                    self.struct_cols.add((dx, dz))
        if is_open_end:
            door_u = length
            for dv in (0, 3):
                dx, dz = to_xz(door_u, dv)
                if not suspended and X0 < dx < X1 and Z0 < dz < Z1:
                    face = ("south" if dv == 0 else "north") if axis == "x" else ("east" if dv == 0 else "west")
                    for dy in range(y_bot, y_top):
                        self.emit_framed_part(dx, dy, dz, face, (4, 4, 4, 4), c_main if dy != y_bot else c_trim)
                    self.struct_cols.add((dx, dz))

        cx, cz = to_xz(length // 2, 1)
        self.container_log.append({
            "label": label,
            "origin": [x0, y_bot, z0],
            "axis": axis,
            "length": length,
            "tier": tier if not suspended else "suspended",
            "palette": palette,
            "open_ends": open_ends,
        })
        self.features["containers_total"] += 1
        if is_any_open and not suspended:
            self.features["open_containers"] += 1
            self.open_container_targets.append((label, (cx, YARD_Y + 1, cz)))

    def _build_container_ladder(self, x: int, z: int, facing: str, y_top: int):
        """Mount a grounded vertical steel ladder climbing smoothly onto a container roof at y_top."""
        for y in range(YARD_Y + 1, y_top + 1):
            self.put((x, y, z), state("ladder", facing=facing, waterlogged="false"))
        self.struct_cols.add((x, z))
        self.features["container_ladders"] += 1

    def _build_tier2_plank_bridge(self, x0: int, x1: int, z0: int, z1: int, y: int = 70):
        """Weathered timber plank catwalk bridge (`spruce_planks` + `FramedBlocks` side timber guard)
        spanning across a container alley between two adjacent 2nd-tier container roofs!
        """
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                # Solid upper half-thick spruce plank deck (flush with Y=70 roof top!)
                self.emit_framed_part(x, y, z, "down", (6, 6, 6, 6), "spruce_planks")
            # Low rusted pipe handrail on north/south edge for visual silhouette (leaving walkway wide open!)
            self.emit_post(x, y + 1, z0, "black_concrete", axis="x")
        self.features["tier2_catwalk_bridges"] += 1

    def build_container_yard(self):
        """Build 31 grounded & 2-tier stacked shipping containers (+ 1 suspended container = 32 total!)
        organized in 3 parallel N-S crane lanes + NW E-W staging block, with ladders, tilted ramp,
        crate steps, and 2nd-tier plank catwalk bridges!
        """
        specs = [
            # === NORTH BLOCK (Z=2377..2416, inside Gantry Crane span X[-3774..-3752]) ===
            # Row A (X=-3774..-3771)
            dict(x0=-3774, z0=2377, axis="z", length=12, tier=1, palette="rust", open_ends="none", label="NA1_40ft_t1"),
            dict(x0=-3774, z0=2377, axis="z", length=12, tier=2, palette="slate", open_ends="none", walkable_roof=True, label="NA1_40ft_t2"),
            dict(x0=-3774, z0=2391, axis="z", length=12, tier=1, palette="olive", open_ends="both", label="NA2_40ft_open"),
            dict(x0=-3774, z0=2405, axis="z", length=7, tier=1, palette="ochre", open_ends="end", label="NA3_20ft_open"),
            # Row B (X=-3765..-3762)
            dict(x0=-3765, z0=2378, axis="z", length=12, tier=1, palette="slate", open_ends="none", label="NB1_40ft_t1"),
            dict(x0=-3765, z0=2378, axis="z", length=12, tier=2, palette="rust", open_ends="none", walkable_roof=True, label="NB1_40ft_t2"),
            dict(x0=-3765, z0=2392, axis="z", length=7, tier=1, palette="grey", open_ends="start", label="NB2_20ft_open"),
            dict(x0=-3765, z0=2401, axis="z", length=12, tier=1, palette="olive", open_ends="both", label="NB3_40ft_open"),
            # Row C (X=-3755..-3752)
            dict(x0=-3755, z0=2377, axis="z", length=12, tier=1, palette="ochre", open_ends="none", label="NC1_40ft_t1"),
            dict(x0=-3755, z0=2378, axis="z", length=7, tier=2, palette="slate", open_ends="none", label="NC1_20ft_t2"),
            dict(x0=-3755, z0=2391, axis="z", length=12, tier=1, palette="rust", open_ends="none", label="NC2_40ft_t1"),
            dict(x0=-3755, z0=2391, axis="z", length=12, tier=2, palette="olive", open_ends="none", walkable_roof=True, label="NC2_40ft_t2"),
            dict(x0=-3755, z0=2405, axis="z", length=12, tier=1, palette="slate", open_ends="both", label="NC3_40ft_open"),

            # === MID / EAST-CRANE FLANK (Z=2419..2425, leaving central lane under suspended container clear!) ===
            dict(x0=-3755, z0=2419, axis="z", length=7, tier=1, palette="ochre", open_ends="none", label="MC1_20ft_cover"),

            # === SOUTH BLOCK (Z=2437..2478, south of open POI cross-avenue Z[2427..2436]) ===
            # Row A (X=-3774..-3771)
            dict(x0=-3774, z0=2438, axis="z", length=12, tier=1, palette="slate", open_ends="both", label="SA1_40ft_open"),
            dict(x0=-3774, z0=2452, axis="z", length=12, tier=1, palette="rust", open_ends="none", label="SA2_40ft_t1"),
            dict(x0=-3774, z0=2452, axis="z", length=12, tier=2, palette="ochre", open_ends="none", walkable_roof=True, label="SA2_40ft_t2"),
            dict(x0=-3774, z0=2466, axis="z", length=12, tier=1, palette="olive", open_ends="start", label="SA3_40ft_open"),
            # Row B (X=-3765..-3762)
            dict(x0=-3765, z0=2439, axis="z", length=7, tier=1, palette="ochre", open_ends="none", label="SB1_20ft_t1"),
            dict(x0=-3765, z0=2448, axis="z", length=12, tier=1, palette="olive", open_ends="both", label="SB2_40ft_open"),
            dict(x0=-3765, z0=2448, axis="z", length=12, tier=2, palette="slate", open_ends="none", walkable_roof=True, label="SB2_40ft_t2"),
            dict(x0=-3765, z0=2462, axis="z", length=12, tier=1, palette="rust", open_ends="none", label="SB3_40ft_t1"),
            dict(x0=-3765, z0=2464, axis="z", length=7, tier=2, palette="olive", open_ends="none", label="SB3_20ft_t2"),
            # Row C (X=-3755..-3752)
            dict(x0=-3755, z0=2437, axis="z", length=12, tier=1, palette="rust", open_ends="both", label="SC1_40ft_open"),
            dict(x0=-3755, z0=2451, axis="z", length=12, tier=1, palette="slate", open_ends="none", label="SC2_40ft_t1"),
            dict(x0=-3755, z0=2451, axis="z", length=12, tier=2, palette="rust", open_ends="none", walkable_roof=True, label="SC2_40ft_t2"),
            dict(x0=-3755, z0=2465, axis="z", length=12, tier=1, palette="grey", open_ends="end", label="SC3_40ft_open"),

            # === NW CONTAINER STAGING BLOCK (E-W oriented, north of Hangar & south of Dispatch Office!) ===
            dict(x0=-3825, z0=2398, axis="x", length=12, tier=1, palette="olive", open_ends="end", label="NW1_40ft_open"),
            dict(x0=-3825, z0=2404, axis="x", length=12, tier=1, palette="rust", open_ends="none", label="NW2_40ft_t1"),
            dict(x0=-3825, z0=2404, axis="x", length=12, tier=2, palette="slate", open_ends="none", walkable_roof=True, label="NW2_40ft_t2"),
            dict(x0=-3824, z0=2413, axis="x", length=7, tier=1, palette="ochre", open_ends="none", label="NW3_20ft_t1"),
        ]
        for sp in specs:
            self.build_container(**sp)

        # Vertical CQB Access onto 2nd-Tier Container Stacks + Cross-Alley Timber Catwalk Bridges!
        # 1. North Row B Tier-2 ladder (`X=-3766, Z=2384`, facing="west" against NB1_40ft_t1/t2) + plank bridge to Row A Tier-2!
        self._build_container_ladder(-3766, 2384, "west", y_top=70)
        self._build_tier2_plank_bridge(-3770, -3766, 2381, 2382, y=70)

        # 2. North Row C Tier-2 ladder (`X=-3756, Z=2396`, facing="west" against NC2_40ft_t1/t2)
        self._build_container_ladder(-3756, 2396, "west", y_top=70)

        # 3. South Row A Tier-2 ladder (`X=-3775, Z=2457`, facing="west" against SA2_40ft_t1/t2) + plank bridge to Row B Tier-2!
        self._build_container_ladder(-3775, 2457, "west", y_top=70)
        self._build_tier2_plank_bridge(-3770, -3766, 2455, 2456, y=70)

        # 4. South Row C Tier-2 ladder (`X=-3756, Z=2456`, facing="west" against SC2_40ft_t1/t2)
        self._build_container_ladder(-3756, 2456, "west", y_top=70)

        # 5. NW Tier-2 Staging Overlook (`NW2_40ft_t2`, `X[-3825..-3814], Z[2404..2407]`):
        #    Walkable timber-and-steel ramp climbing onto NW3_20ft_t1 (`Y=66`) + steel ladder on NW2 east end (`X=-3813, Z=2405`)!
        self._build_container_ladder(-3813, 2405, "east", y_top=70)
        # Tilted makeshift timber/steel cargo ramp up to South Row A Tier-1 roof (`SA1_40ft_open` south/east side? No: up to `SB1_20ft_t1` at X=-3765..-3762, Z=2439..2445!)
        # Smooth solid ramp rising along X=-3766, Z=2439..2444 (Y=63 -> Y=66 onto SB1 roof, from where players flank into SB2!)
        for i, rz in enumerate(range(2439, 2445)):
            h_n = 63.0 + 4.0 * (i / 6.0)
            h_s = 63.0 + 4.0 * ((i + 1) / 6.0)
            top_by = int(math.ceil(max(h_n, h_s))) - 1
            for py in range(YARD_Y + 1, top_by):
                self.put((-3766, py, rz), state("spruce_wood" if rz % 2 == 0 else "black_concrete"))
            dn = max(1, min(16, int(round((h_n - top_by) * 16))))
            ds = max(1, min(16, int(round((h_s - top_by) * 16))))
            self.emit_framed_part(-3766, top_by, rz, "up", (dn, ds, ds, dn), "spruce_planks")
            self.struct_cols.add((-3766, rz))
        self.features["container_ramps"] = 1

    # ------------------------------------------------------------------
    # PHASE 6: INTEGRATED SOVIET FREIGHT TRUCKS & PATROL VEHICLES
    # ------------------------------------------------------------------
    def _v_pos(self, origin: tuple[int, int, int], axis: str, u: int, h: int, v: int) -> tuple[int, int, int]:
        ox, oy, oz = origin
        return (ox + u, oy + h, oz + v) if axis == "x" else (ox + v, oy + h, oz + u)

    def _v_part(
        self,
        origin: tuple[int, int, int],
        axis: str,
        u: int,
        h: int,
        v: int,
        mat: str,
        face: str | None = None,
        depths: tuple[int, int, int, int] = (16, 16, 16, 16),
    ):
        x, y, z = self._v_pos(origin, axis, u, h, v)
        self.struct_cols.add((x, z))
        if face is None:
            self.put((x, y, z), state(mat))
        else:
            self.emit_framed_part(x, y, z, face, depths, mat)

    def _v_top(
        self,
        origin: tuple[int, int, int],
        axis: str,
        u: int,
        h: int,
        v: int,
        mat: str,
        heights: tuple[int, int, int, int],
        down: bool = False,
    ):
        a, b, c, d = heights
        ds = (a, b, c, d) if axis == "x" else (a, d, c, b)
        if down:
            ds = (ds[1], ds[0], ds[3], ds[2])
        self._v_part(origin, axis, u, h, v, mat, "down" if down else "up", ds)

    def _v_panel(self, origin: tuple[int, int, int], axis: str, u: int, h: int, v: int, mat: str, side: str, thick: int = 3):
        if axis == "x":
            face = {"left": "south", "right": "north", "front": "west", "rear": "east"}[side]
        else:
            face = {"left": "east", "right": "west", "front": "north", "rear": "south"}[side]
        self._v_part(origin, axis, u, h, v, mat, face, (thick, thick, thick, thick))

    def _v_pad(self, origin: tuple[int, int, int], axis: str, length: int, width: int):
        ox, oy, oz = origin
        for u in range(-1, length + 1):
            for v in range(-1, width + 1):
                x, _, z = self._v_pos(origin, axis, u, 0, v)
                if 0 <= u < length and 0 <= v < width:
                    self.put((x, oy - 1, z), state("clay" if (u + v) % 4 == 0 else "andesite"))
                    self.final_y[(x, z)] = oy - 1
                    self.struct_cols.add((x, z))

    def _v_wheels(self, origin: tuple[int, int, int], axis: str, axles: tuple[int, ...], width: int = 4):
        for u in axles:
            for v in (0, width - 1):
                for du, heights in ((0, (7, 7, 16, 16)), (1, (16, 16, 7, 7))):
                    self._v_top(origin, axis, u + du, 0, v, "black_wool", heights, down=True)
                    self._v_top(origin, axis, u + du, 1, v, "black_wool", heights)

    def build_truck(self, origin: tuple[int, int, int], axis: str, paint: str, body_kind: str):
        """Soviet KamAZ / ZIL-130 freight truck (length 12, width 4) in canvas, box van, or flatbed variant."""
        self._v_pad(origin, axis, 12, 4)
        for u in range(12):
            for v in (1, 2):
                self._v_top(origin, axis, u, 0, v, "gray_concrete", (6, 6, 6, 6), down=True)
                self._v_part(origin, axis, u, 1, v, "gray_concrete")

        # Cargo bed (u = 0..6)
        for u in range(7):
            for v in range(4):
                self._v_top(origin, axis, u, 2, v, "gray_wool", (4, 4, 4, 4))
                if v in (0, 3):
                    self._v_panel(origin, axis, u, 2, v, paint, "left" if v == 0 else "right", 4)
            if u in (0, 6):
                for v in (1, 2):
                    self._v_panel(origin, axis, u, 2, v, paint, "rear" if u == 0 else "front", 4)

        if body_kind == "canvas":
            tarp = "cyan_terracotta"
            for u in range(7):
                for v in (0, 3):
                    self._v_panel(origin, axis, u, 3, v, tarp, "left" if v == 0 else "right", 3)
                for v in range(4):
                    ds = (3, 13, 13, 3) if v == 0 else ((13, 3, 3, 13) if v == 3 else (13, 13, 13, 13))
                    self._v_top(origin, axis, u, 4, v, tarp, ds)
                if u == 6:
                    for v in (1, 2):
                        self._v_part(origin, axis, u, 3, v, tarp)
        elif body_kind == "box":
            box = "light_gray_concrete"
            for u in range(7):
                for v in (0, 3):
                    self._v_panel(origin, axis, u, 3, v, box if u % 2 == 0 else "gray_wool", "left" if v == 0 else "right", 4)
                for v in range(4):
                    ds = (6, 12, 12, 6) if v == 0 else ((12, 6, 6, 12) if v == 3 else (12, 12, 12, 12))
                    self._v_top(origin, axis, u, 4, v, "cyan_terracotta" if u % 3 == 0 else box, ds)
                if u == 6:
                    for v in (1, 2):
                        self._v_panel(origin, axis, u, 3, v, box, "front", 4)
        else:
            # Open flatbed with spruce timber stakes & salvaged steel cargo
            for u in (0, 3, 6):
                for v in (0, 3):
                    self._v_panel(origin, axis, u, 3, v, "spruce_wood", "left" if v == 0 else "right", 3)
            self._v_top(origin, axis, 2, 2, 1, "iron_block", (7, 7, 7, 7))
            self._v_top(origin, axis, 3, 2, 1, "cyan_terracotta", (8, 8, 8, 8))
            self._v_top(origin, axis, 4, 2, 2, "brown_wool", (6, 6, 6, 6))

        # Cab (u = 7..9)
        for u in (7, 8, 9):
            for v in range(4):
                if v in (1, 2):
                    self._v_part(origin, axis, u, 1, v, "gray_concrete")
                self._v_part(origin, axis, u, 2, v, paint)
                if u == 7:
                    self._v_part(origin, axis, u, 3, v, paint)
                elif u == 9:
                    wface = "east" if axis == "x" else "south"
                    self._v_part(origin, axis, u, 3, v, "gray_stained_glass", wface, (7, 16, 16, 7))
                elif v in (0, 3):
                    self._v_panel(origin, axis, u, 3, v, "gray_stained_glass", "left" if v == 0 else "right", 4)
                self._v_top(origin, axis, u, 4, v, paint, (3, 3, 0, 0) if u == 9 else (3, 3, 3, 3))

        # Sloped hood & bumper (u = 10..11)
        for u in (10, 11):
            for v in range(4):
                hmat = paint if u == 10 else ("light_gray_concrete" if v in (0, 3) else "gray_concrete")
                self._v_top(origin, axis, u, 2, v, hmat, (13, 13, 8, 8) if u == 10 else (8, 8, 5, 5))
                if u == 11:
                    self._v_top(origin, axis, u, 1, v, "iron_block", (8, 8, 8, 8))

        self._v_wheels(origin, axis, (1, 4, 9), width=4)
        self.vehicle_log.append({"kind": f"truck_{body_kind}", "origin": list(origin), "axis": axis, "paint": paint})
        self.features["vehicles_rebuilt"] += 1

    def build_btr70(self, origin: tuple[int, int, int], axis: str):
        """Soviet 8-wheeled armored BTR-70 APC hull (length 11, width 4) with conical turret."""
        self._v_pad(origin, axis, 11, 4)
        armor, trim, dark = "green_wool", "gray_concrete", "andesite"
        for u in range(11):
            for v in (1, 2):
                self._v_top(origin, axis, u, 0, v, dark, (7, 7, 7, 7), down=True)
                self._v_part(origin, axis, u, 1, v, armor)
        for v in range(4):
            self._v_top(origin, axis, 10, 1, v, armor, (16, 16, 5, 5), down=True)
            self._v_top(origin, axis, 10, 2, v, armor, (9, 9, 2, 2))
            self._v_top(origin, axis, 9, 2, v, "gray_stained_glass" if v in (1, 2) else armor, (15, 15, 9, 9))
            self._v_top(origin, axis, 0, 1, v, dark, (6, 6, 16, 16), down=True)
            self._v_top(origin, axis, 0, 2, v, trim if v in (1, 2) else armor, (4, 4, 14, 14))
        for u in range(1, 9):
            for v in range(4):
                if v in (0, 3):
                    ds = (5, 16, 16, 5) if v == 0 else (16, 5, 5, 16)
                    self._v_top(origin, axis, u, 2, v, armor, ds)
                    if u in (3, 7):
                        self._v_top(origin, axis, u, 1, v, trim, (10, 10, 10, 10), down=True)
                else:
                    self._v_top(origin, axis, u, 2, v, trim if u in (1, 2) else armor, (15, 15, 15, 15))
        for u in (5, 6, 7):
            for v in (1, 2):
                if u == 5:
                    ds = (4, 11, 14, 7) if v == 1 else (11, 4, 7, 14)
                elif u == 7:
                    ds = (7, 14, 11, 4) if v == 1 else (14, 7, 4, 11)
                else:
                    ds = (10, 14, 14, 10) if v == 1 else (14, 10, 10, 14)
                self._v_top(origin, axis, u, 3, v, armor if u != 6 else trim, ds)
        bx1, by1, bz1 = self._v_pos(origin, axis, 8, 3, 1)
        bx2, by2, bz2 = self._v_pos(origin, axis, 9, 3, 1)
        self.put((bx1, by1, bz1), state("andesite_wall", up="false", west="low", east="low", waterlogged="false"))
        self.put((bx2, by2, bz2), state("iron_bars", west="true", east="true", waterlogged="false"))
        self._v_wheels(origin, axis, (1, 3, 6, 8), width=4)
        self.vehicle_log.append({"kind": "btr70_apc", "origin": list(origin), "axis": axis, "paint": armor})
        self.features["vehicles_rebuilt"] += 1

    def build_uaz(self, origin: tuple[int, int, int], axis: str):
        """Rusted Soviet UAZ-469 military utility jeep (length 6, width 3)."""
        self._v_pad(origin, axis, 6, 3)
        paint, top = "cyan_terracotta", "brown_wool"
        for u in range(6):
            for v in range(3):
                self._v_top(origin, axis, u, 0, v, "gray_concrete", (7, 7, 7, 7), down=True)
                if u == 5:
                    self._v_top(origin, axis, u, 1, v, "gray_concrete" if v == 1 else paint, (14, 14, 9, 9))
                elif u == 4:
                    self._v_part(origin, axis, u, 1, v, paint)
                    self._v_panel(origin, axis, u, 2, v, "gray_stained_glass", "front", 3)
                elif v in (0, 2):
                    self._v_top(origin, axis, u, 1, v, paint, (12, 12, 12, 12))
                    if u in (0, 2):
                        self._v_panel(origin, axis, u, 2, v, paint, "left" if v == 0 else "right", 3)
                else:
                    self._v_top(origin, axis, u, 1, v, "gray_wool", (5, 5, 5, 5))
                if 0 <= u <= 3:
                    ds = (4, 10, 10, 4) if v == 0 else ((10, 4, 4, 10) if v == 2 else (10, 10, 10, 10))
                    self._v_top(origin, axis, u, 2, v, top if u in (0, 1) else paint, ds)
        for u in (1, 4):
            for v in (0, 2):
                self._v_top(origin, axis, u, 0, v, "black_wool", (14, 14, 14, 14), down=True)
        self.vehicle_log.append({"kind": "uaz_jeep", "origin": list(origin), "axis": axis, "paint": paint})
        self.features["vehicles_rebuilt"] += 1

    def build_all_vehicles(self):
        y = YARD_Y + 1  # 63
        # 1. KamAZ-5320 Canvas Freight Truck backed flush up to Hangar Loading Dock Bay 1!
        self.build_truck((-3801, y, 2453), "x", "green_wool", "canvas")
        # 2. KamAZ-5320 Box Van Freight Truck backed flush up to Hangar Loading Dock Bay 2!
        self.build_truck((-3801, y, 2465), "x", "terracotta", "box")
        # 3. ZIL-130 Open Flatbed Freight Truck staged in Crane Loading Lane under west cantilever!
        self.build_truck((-3791, y, 2414), "z", "cyan_wool", "flatbed")
        # 4. Weathered UAZ-469 Patrol Jeep parked beside the Weighbridge Dispatch Office!
        self.build_uaz((-3822, y, 2379), "z")
        # 5. Armored BTR-70 Patrol Wreck guarding the South Gate breach!
        self.build_btr70((-3778, y, 2480), "x")

    # ------------------------------------------------------------------
    # PHASE 7: FLOODLIGHT MASTS, PO-2 PERIMETER & ~105 GROUNDED PROPS
    # ------------------------------------------------------------------
    def _build_floodlight_mast(self, bx: int, bz: int, height: int = 13):
        """Tall weathered Soviet concrete-and-steel floodlight mast (ZERO vanilla light blocks!)."""
        if (bx, bz) not in self.final_y or (bx, bz) in self.struct_cols:
            return
        y0 = self.final_y[(bx, bz)]
        self.put((bx, y0, bz), state("gray_wool"))
        self.put((bx, y0 + 1, bz), state("andesite"))
        for dy in range(2, 6):
            self.put((bx, y0 + dy, bz), state("andesite_wall", up="true", waterlogged="false"))
        for dy in range(6, height + 1):
            self.put((bx, y0 + dy, bz), state("iron_bars", waterlogged="false"))
        top_y = y0 + height + 1
        for dx in (-1, 0, 1):
            self.emit_framed_part(bx + dx, top_y, bz, "up", (6, 6, 6, 6), "black_concrete" if dx == 0 else "gray_stained_glass")
        self.place_cable(bx + 1, y0 + 1, bz, axis="y", mount="wall_west")
        self.struct_cols.add((bx, bz))
        self.features["floodlight_masts"] += 1

    def _build_po2_fence_segment(self, x0: int, z0: int, axis: str, length: int, facing: str, broken_ends: bool = True):
        """Volumetric 3D Soviet PO-2 perimeter fence run (`sovitwallbot` + `sovitwalltop` +
        `brown_terracotta` piers + `sfz_tiesiwang` barbed wire on solid piers).
        """
        for i in range(length):
            cx = x0 + (i if axis == "x" else 0)
            cz = z0 + (i if axis == "z" else 0)
            if is_motor_yard_protected(cx, cz) or (cx, cz) in self.struct_cols or (cx, cz) in self.road_cols:
                continue
            gy = YARD_Y
            self.put((cx, gy, cz), state("gray_wool"))
            self.final_y[(cx, cz)] = gy
            self.struct_cols.add((cx, cz))

            if broken_ends and i == 0:
                self.emit_framed_part(cx, gy + 1, cz, "up", (6, 6, 13, 13), "brown_terracotta")
                continue
            if broken_ends and i == length - 1:
                self.emit_framed_part(cx, gy + 1, cz, "up", (12, 12, 5, 5), "brown_terracotta")
                continue

            if i % 4 == 1:
                self.put((cx, gy + 1, cz), state("brown_terracotta"))
                self.put((cx, gy + 2, cz), state("brown_terracotta"))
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
        """Place a verified ZCraft prop with full `collision_proxy` blocks/BEs and guaranteed
        solid full non-framed block at `py - 1` under EVERY base cell (0 floating props!).
        """
        assert pid in ALLOWED_ZCRAFT_IDS and pid not in FORBIDDEN_ZCRAFT_IDS, f"Unapproved ZCraft ID: {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Missing FULL collision shape in ZCraft cache: {sk}"
        rel_cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        if (x, z) not in self.final_y or is_motor_yard_protected(x, z):
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "anchor_not_editable"})
            return False

        base_cols = {(x + dx, z + dz) for dx, dy, dz in rel_cells if dy == 0}
        for c in base_cols:
            if c not in self.final_y or is_motor_yard_protected(*c):
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "base_out_of_bounds"})
                return False
            if c in self.road_cols and floor_y_override is None:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "hits_road"})
                return False
            if c in self.struct_cols:
                if not (allow_exempt and (c in self.hangar_cols or c in self.prop_exempt_cols)):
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

        # Verify every base cell has a solid full non-framed block at ground_y (or can be padded on exterior)
        for bx, bz in base_cols:
            below_n = self.name((bx, ground_y, bz))
            if allow_exempt:
                if below_n in AIR | PLANTS or below_n in (FRAME, POST) or below_n.startswith("zcraft_decorations:") or below_n.endswith("_stairs"):
                    self.skipped_props.append({"id": pid, "pos": [bx, ground_y, bz], "reason": f"bad_exempt_floor:{below_n}"})
                    return False

        # Verify every 3D occupied cell is free air/plant
        for dx, dy, dz in rel_cells:
            if dy < 0:
                continue
            q = (x + dx, anchor_y + dy, z + dz)
            if not (X0 <= q[0] <= X1 and Z0 <= q[2] <= Z1) or is_motor_yard_protected(q[0], q[2]):
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": "out_of_bbox"})
                return False
            qn = self.name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": f"occupied:{qn}"})
                return False

        # Guarantee EVERY base column has a solid full non-framed block at ground_y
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
        search_r: int = 3,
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

    def build_perimeter_masts_and_props(self):
        # 1. 4 Soviet Industrial Floodlight Masts (tall corner silhouettes, ZERO vanilla lights!)
        self._build_floodlight_mast(-3827, 2373, height=13)
        self._build_floodlight_mast(-3743, 2374, height=14)
        self._build_floodlight_mast(-3743, 2484, height=13)
        self._build_floodlight_mast(-3823, 2483, height=12)

        # 2. Broken Volumetric 3D PO-2 Perimeter Fence Segments (north, east & south rims with tactical breaches!)
        self._build_po2_fence_segment(-3826, 2370, "x", 20, "north", broken_ends=True)
        self._build_po2_fence_segment(-3790, 2370, "x", 20, "north", broken_ends=True)
        self._build_po2_fence_segment(-3763, 2370, "x", 16, "north", broken_ends=True)

        self._build_po2_fence_segment(-3741, 2379, "z", 22, "east", broken_ends=True)
        self._build_po2_fence_segment(-3741, 2425, "z", 21, "east", broken_ends=True)
        self._build_po2_fence_segment(-3741, 2457, "z", 22, "east", broken_ends=True)

        self._build_po2_fence_segment(-3788, 2488, "x", 14, "south", broken_ends=True)
        self._build_po2_fence_segment(-3765, 2488, "x", 19, "south", broken_ends=True)

        # 3. Grounded ZCraft Props (~105+ rich dockyard, container, hangar, dispatch & clutter props; 0 skipped!)

        # (a) Inside the 9 Open / Walk-Through Shipping Containers (tucked along side wall v=2 leaving v=1 walkway open!)
        open_container_props = [
            # NA2_40ft_open (X[-3774..-3771], Z[2391..2402], interior X=-3773,-3772)
            ("sfz_mutouxiangzi", -3772, 2394, "west", "open_container_NA2"),
            ("sfz_youtong", -3772, 2397, "west", "open_container_NA2"),
            ("sfz_laji_4", -3772, 2400, "north", "open_container_NA2"),
            # NA3_20ft_open (X[-3774..-3771], Z[2405..2411])
            ("sfz_zhixiang", -3772, 2407, "west", "open_container_NA3"),
            ("sfz_lajidai", -3772, 2409, "south", "open_container_NA3"),
            # NB2_20ft_open (X[-3765..-3762], Z[2392..2398])
            ("sfz_peijianxiang", -3763, 2395, "west", "open_container_NB2"),
            ("sfz_laji_3", -3763, 2396, "north", "open_container_NB2"),
            # NB3_40ft_open (X[-3765..-3762], Z[2401..2412])
            ("sfz_duidiepeijianxiang", -3763, 2405, "west", "open_container_NB3"),
            ("sfz_dishangdeqiyoutong", -3763, 2408, "west", "open_container_NB3"),
            ("sfz_laji_5", -3763, 2410, "south", "open_container_NB3"),
            # NC3_40ft_open (X[-3755..-3752], Z[2405..2416])
            ("wu_zi_xiang_3", -3753, 2408, "west", "open_container_NC3"),
            ("sfz_gongjuxiang", -3753, 2411, "west", "open_container_NC3"),
            ("sfz_dishangsanluodemuban", -3753, 2414, "north", "open_container_NC3"),
            # SA1_40ft_open (X[-3774..-3771], Z[2438..2449])
            ("sfz_mutouxiangzi", -3772, 2441, "west", "open_container_SA1"),
            ("sfz_youtong", -3772, 2444, "west", "open_container_SA1"),
            ("sfz_laji", -3772, 2447, "south", "open_container_SA1"),
            # SA3_40ft_open (X[-3774..-3771], Z[2466..2477])
            ("sfz_zhixiang", -3772, 2471, "west", "open_container_SA3"),
            ("sfz_dianping", -3772, 2474, "west", "open_container_SA3"),
            ("sfz_laji_4", -3772, 2475, "north", "open_container_SA3"),
            # SB2_40ft_open (X[-3765..-3762], Z[2448..2459])
            ("sfz_peijianxiang", -3763, 2451, "west", "open_container_SB2"),
            ("sfz_youtong", -3763, 2454, "west", "open_container_SB2"),
            ("sfz_shuipinglaji", -3763, 2457, "north", "open_container_SB2"),
            # SC1_40ft_open (X[-3755..-3752], Z[2437..2448])
            ("sfz_mutouxiangzi", -3753, 2440, "west", "open_container_SC1"),
            ("sfz_dishangmeiqiguan", -3753, 2443, "west", "open_container_SC1"),
            ("sfz_laji_3", -3753, 2446, "south", "open_container_SC1"),
            # SC3_40ft_open (X[-3755..-3752], Z[2465..2476])
            ("sfz_gongjuxiang", -3753, 2468, "west", "open_container_SC3"),
            ("sfz_zhixiang", -3753, 2471, "west", "open_container_SC3"),
            ("sfz_lajidai", -3753, 2473, "north", "open_container_SC3"),
            # NW1_40ft_open (X[-3825..-3814], Z[2398..2401], interior Z=2399,2400)
            ("sfz_mutouxiangzi", -3822, 2400, "north", "open_container_NW1"),
            ("sfz_youtong", -3819, 2400, "north", "open_container_NW1"),
            ("sfz_laji_5", -3816, 2400, "west", "open_container_NW1"),
        ]
        for pid, px, pz, facing, site in open_container_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        # (b) Raised Concrete Loading Dock Platform (`Y=64` deck, props anchored at `Y=65`!)
        dock_props = [
            ("di_niu_1", -3804, 2446, "north", "loading_dock"),
            ("sfz_diancangbandui", -3804, 2440, "east", "loading_dock"),
            ("sfz_mutouxiangzi", -3805, 2450, "east", "loading_dock"),
            ("sfz_zhixiang", -3804, 2451, "east", "loading_dock"),
            ("sfz_youtong", -3805, 2461, "east", "loading_dock"),
            ("sfz_gongjuxiang", -3804, 2462, "south", "loading_dock"),
            ("sfz_laji_3", -3805, 2443, "east", "loading_dock"),
            ("sfz_lajidai", -3805, 2463, "north", "loading_dock"),
        ]
        for pid, px, pz, facing, site in dock_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y + 2, allow_exempt=True)

        # (c) West Freight Hangar Interior (`Y=62` floor, props anchored at `Y=63`)
        hangar_props = [
            ("gong_zuo_tai_2", -3825, 2457, "east", "hangar_workshop"),
            ("wu_zi_xiang_3", -3824, 2461, "east", "hangar_workshop"),
            ("sfz_lantugongjutai", -3825, 2465, "east", "hangar_workshop"),
            ("sfz_duidiepeijianxiang", -3825, 2470, "east", "hangar_workshop"),
            ("sfz_peijianxiang", -3823, 2472, "north", "hangar_workshop"),
            ("sfz_gongjuxiang", -3822, 2455, "south", "hangar_workshop"),
            ("sfz_dianping", -3824, 2453, "east", "hangar_workshop"),
            ("sfz_youtong", -3811, 2473, "west", "hangar_east_bay"),
            ("sfz_fadianji", -3811, 2462, "west", "hangar_east_bay"),
            ("ti_zi_1", -3811, 2451, "west", "hangar_east_bay"),
            ("sfz_laji", -3823, 2458, "north", "hangar_clutter"),
            ("sfz_laji_3", -3824, 2468, "east", "hangar_clutter"),
            ("sfz_laji_4", -3813, 2472, "south", "hangar_clutter"),
            ("sfz_dishangsanluodezhuantou", -3818, 2445, "north", "hangar_collapse"),
            ("sfz_dishangsanluodezhuantou", -3816, 2448, "east", "hangar_collapse"),
            ("sfz_laji_5", -3821, 2442, "south", "hangar_collapse"),
        ]
        for pid, px, pz, facing, site in hangar_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=2, floor_y_override=YARD_Y, allow_exempt=True)

        # (d) 2-Story Weighbridge Dispatch Office Interior (Ground Y=63 & Upper Observation Y=68!)
        dispatch_ground_props = [
            ("sfz_zhuozi_5", -3810, 2385, "north", "dispatch_ground"),
            ("sfz_dengzi", -3809, 2383, "south", "dispatch_ground"),
            ("sfz_wenjiangui", -3812, 2383, "east", "dispatch_ground"),
            ("dian_xiang_1", -3812, 2380, "east", "dispatch_ground"),
            ("sfz_lajitong", -3806, 2385, "north", "dispatch_ground"),
            ("sfz_laji_4", -3808, 2381, "east", "dispatch_ground"),
        ]
        for pid, px, pz, facing, site in dispatch_ground_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y, allow_exempt=True)

        dispatch_upper_props = [
            ("sfz_zhuozi_5", -3809, 2384, "north", "dispatch_upper"),
            ("sfz_dengzi", -3808, 2382, "south", "dispatch_upper"),
            ("sfz_laoshishouyinji", -3811, 2384, "east", "dispatch_upper"),
            ("sfz_laji_3", -3810, 2381, "east", "dispatch_upper"),
        ]
        for pid, px, pz, facing, site in dispatch_upper_props:
            self.place_prop_near(pid, px, pz, facing, site=site, search_r=1, floor_y_override=YARD_Y + 5, allow_exempt=True)

        # (e) Exterior Dockyard Apron, Crane Lanes, Truck Bays & Perimeter Clutter
        yard_props = [
            # Dispatch & North Gate exterior
            ("conwallblocker_2", -3791, 2376, "north", "stone", "north_gate"),
            ("lu_zhang_2", -3805, 2373, "north", "stone", "north_gate"),
            ("dian_xiang_5", -3804, 2388, "south", "stone", "dispatch_ext"),
            ("sfz_luntai_2", -3816, 2385, "north", "stone", "dispatch_ext"),
            ("sfz_youtong", -3816, 2387, "east", "stone", "dispatch_ext"),
            ("sfz_lajidai", -3814, 2388, "south", "stone", "dispatch_ext"),

            # NW Staging & North Hangar Apron
            ("sfz_diancangbandui", -3810, 2401, "west", "stone", "nw_staging"),
            ("sfz_mubandui", -3811, 2410, "north", "stone", "nw_staging"),
            ("sfz_luntai_2", -3815, 2419, "north", "stone", "nw_staging"),
            ("sfz_luntai_2", -3814, 2419, "east", "stone", "nw_staging"),
            ("sfz_gongjuxiang", -3810, 2421, "south", "stone", "nw_staging"),
            ("sfz_laji_5", -3812, 2417, "east", "stone", "nw_staging"),

            # Loading Dock Truck Apron & West Crane Lane
            ("conwallblocker_2", -3796, 2441, "east", "stone", "dock_apron"),
            ("sfz_diancangbandui", -3799, 2435, "north", "stone", "dock_apron"),
            ("you_tong_1", -3798, 2447, "south", "stone", "dock_apron"),
            ("sfz_dishangdeqiyoutong", -3796, 2459, "east", "stone", "dock_apron"),
            ("sfz_luntai_2", -3797, 2472, "north", "stone", "dock_apron"),
            ("sfz_laji_4", -3799, 2459, "west", "stone", "dock_apron"),
            ("sfz_dishangsanluodezhuantou", -3801, 2441, "west", "cobblestone", "dock_apron"),

            # Container Yard Alleys & Crane Apron (leaving POI (-3777, 2431) & crane lanes cleanly walkable!)
            ("sfz_gangguandui", -3768, 2389, "north", "stone", "north_alley"),
            ("sfz_gangjingdui", -3758, 2385, "east", "stone", "north_alley"),
            ("sfz_shuiniguan", -3744, 2389, "north", "stone", "east_service"),
            ("sfz_fadianji", -3745, 2405, "west", "stone", "east_service"),
            ("shui_xiang_1", -3744, 2410, "west", "stone", "east_service"),
            ("qi_guan_1", -3744, 2421, "west", "stone", "east_crane_power"),
            ("sfz_youtong", -3768, 2408, "east", "stone", "mid_alley"),
            ("sfz_dishangmeiqiguan", -3758, 2412, "west", "stone", "mid_alley"),
            ("sfz_laji", -3768, 2417, "north", "stone", "crane_under"),
            ("sfz_laji_3", -3758, 2421, "south", "stone", "crane_under"),
            ("conwallblocker_2", -3759, 2432, "north", "stone", "central_avenue"),
            ("wu_zi_xiang_1", -3744, 2436, "west", "stone", "east_service"),
            ("jian_zhu_1", -3744, 2446, "west", "stone", "east_service"),
            ("sfz_youtong", -3768, 2444, "east", "stone", "south_alley"),
            ("sfz_luntai_2", -3758, 2446, "north", "stone", "south_alley"),
            ("sfz_luntai_2", -3758, 2448, "east", "stone", "south_alley"),
            ("sfz_peijianxiang", -3768, 2463, "north", "stone", "south_alley"),
            ("sfz_zawudui", -3744, 2457, "west", "stone", "east_service"),
            ("sfz_shuipinglaji", -3758, 2465, "south", "stone", "south_alley"),
            ("sfz_laji_4", -3768, 2471, "east", "stone", "south_alley"),

            # Authentic ZCraft Containers in SW & SE corners + South Gate Breach Clutter
            ("sfz_jizhuangx_1", -3817, 2483, "north", "stone", "sw_staging"),
            ("sfz_jizhuangx_2", -3748, 2482, "west", "stone", "se_staging"),
            ("lu_zhang_2", -3784, 2484, "north", "stone", "south_gate"),
            ("sfz_cstiesiwang", -3770, 2486, "north", "coarse_dirt", "south_breach"),
            ("sfz_luntai_2", -3781, 2484, "east", "stone", "south_gate"),
            ("sfz_dishangsanluodezhuantou", -3767, 2486, "south", "coarse_dirt", "south_breach"),
            ("sfz_changcao", -3757, 2485, "north", "coarse_dirt", "south_edge"),
            ("sfz_changcao", -3744, 2474, "west", "coarse_dirt", "se_edge"),
        ]
        for pid, px, pz, facing, pad_mat, site in yard_props:
            self.place_prop_near(pid, px, pz, facing, pad_mat=pad_mat, site=site, search_r=3)

    def build_flora(self):
        """Sparse weeds, ferns & dry tufts sprouting organically along concrete edges, fences & embankments."""
        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols or (x, z) in self.road_cols or (x, z) in self.hangar_cols:
                continue
            if math.hypot(x - POI_X, z - POI_Z) < 6.0:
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
            clump = 0.65 * value_noise(x * 0.14, z * 0.14, 881) + 0.35 * value_noise(x * 0.31, z * 0.31, 887)
            h = det_hash(x, z, 997)
            if eff == "minecraft:grass_block" and clump > 0.56:
                if h < 0.16:
                    self.put((x, gy + 1, z), state("fern" if det_hash(x, z, 991) < 0.52 else "grass"))
                    self.features["flora"] += 1
                elif h < 0.23 and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:coarse_dirt", "minecraft:podzol") and clump > 0.60 and h < 0.085:
                self.put((x, gy + 1, z), state("dead_bush" if h < 0.045 else "fern"))
                self.features["flora"] += 1

    # ------------------------------------------------------------------
    # PHASE 8: STRICT STRUCTURAL AUDIT + 3D BFS WALKABILITY CHECK
    # ------------------------------------------------------------------
    def _is_passable(self, pos: tuple[int, int, int]) -> bool:
        n = self.name(pos)
        return n in AIR | PLANTS or n == "minecraft:ladder"

    def _is_walkable_floor(self, pos: tuple[int, int, int]) -> bool:
        n = self.name(pos)
        if n in AIR | PLANTS or n == "zcraft_decorations:collision_proxy" or n == "raidpack:bunker_cable":
            return False
        if n in ("minecraft:iron_bars", "minecraft:ladder"):
            return False
        return True

    def _run_3d_walkability_bfs(self) -> dict[str, bool]:
        """Exact 3D walkability BFS from North Gate haul road (`(-3798, 63, 2366)`).
        Supports walking on solid & FramedBlocks surfaces, stairs, 1-block step-up, drops <= 2,
        and vertical climbing on `minecraft:ladder`.
        """
        start_x, start_z = int(round(road_center_x(2362.0))), 2362
        start = (start_x, self.final_y[(start_x, start_z)] + 1, start_z)
        assert self._is_passable(start) and self._is_passable((start[0], start[1] + 1, start[2])), (
            f"BFS start blocked: {start}"
        )
        visited: set[tuple[int, int, int]] = {start}
        q: deque[tuple[int, int, int]] = deque([start])

        while q:
            x, y, z = q.popleft()
            on_ladder = self.name((x, y, z)) == "minecraft:ladder"
            # Vertical ladder climbing up/down
            if on_ladder:
                for dy in (1, -1):
                    ny = y + dy
                    if Y_MIN < ny < Y_MAX - 2:
                        np = (x, ny, z)
                        if np not in visited and self._is_passable(np) and self._is_passable((x, ny + 1, z)):
                            if self.name(np) == "minecraft:ladder" or self._is_walkable_floor((x, ny - 1, z)):
                                visited.add(np)
                                q.append(np)

            # Horizontal + step-up (+1) + step-down (-1, -2) moves
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                if not (X0 + 1 <= nx <= X1 - 1 and Z0 + 1 <= nz <= Z1 - 1):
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
            ("north_gate_weighbridge", (-3798, 63, 2381)),
            ("dispatch_ground_floor", (-3808, 63, 2381)),
            ("dispatch_upper_obs", (-3808, 68, 2381)),
            ("west_hangar_interior", (-3814, 63, 2460)),
            ("west_hangar_inspection_pit", (-3818, 61, 2460)),
            ("loading_dock_platform", (-3804, 65, 2456)),
            ("central_poi_plaza", (POI_X, 63, POI_Z)),
            ("tier2_north_rowB", (-3764, 71, 2383)),
            ("tier2_north_rowA_via_bridge", (-3773, 71, 2383)),
            ("tier2_north_rowC", (-3754, 71, 2396)),
            ("tier2_south_rowA", (-3773, 71, 2457)),
            ("tier2_south_rowB_via_bridge", (-3764, 71, 2454)),
            ("tier2_south_rowC", (-3754, 71, 2456)),
            ("tier2_nw_overlook", (-3820, 71, 2405)),
            ("crane_bridge_catwalk", (-3765, 83, 2422)),
            ("crane_operator_cabin", (-3775, 78, 2425)),
            ("south_gate_exit", (int(round(road_center_x(2492.0))), self.final_y[(int(round(road_center_x(2492.0))), 2492)] + 1, 2492)),
        ]
        for label, pos in self.open_container_targets:
            targets.append((f"open_{label}", pos))

        results: dict[str, bool] = {}
        unreachable = []
        for tname, tpos in targets:
            tx, ty, tz = tpos
            # Allow 1-block tolerance around exact target cell in case a prop sits on the exact center
            ok = any(
                (tx + dx, ty, tz + dz) in visited
                for dx in (0, -1, 1)
                for dz in (0, -1, 1)
            )
            results[tname] = ok
            if not ok:
                unreachable.append((tname, tpos))
        assert not unreachable, f"BFS walkability failed for targets: {unreachable}"
        return results

    def self_audit(self) -> dict:
        # 1. Strict BBOX, Motor Yard protection, forbidden blocks, framed_post BE, wood & FramedBlocks checks
        forbidden_hits = []
        non_spruce_wood = []
        rot_split_bad = 0
        bad_framed_posts = 0
        for pos, blk in self.edits.items():
            x, y, z = pos
            assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Out of BBOX edit: {pos}"
            assert not is_motor_yard_protected(x, z), f"Touched protected Motor Yard: {pos}"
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
        assert not forbidden_hits, f"Forbidden blocks written: {forbidden_hits[:10]}"
        assert not non_spruce_wood, f"Non-spruce wood written: {non_spruce_wood[:10]}"
        assert rot_split_bad == 0, f"FramedBlocks rot_split_line != 0: {rot_split_bad}"
        assert bad_framed_posts == 0, f"Invalid framed_post BEs: {bad_framed_posts}"

        # 2. Verify ZERO forbidden blocks remain anywhere inside BBOX (excluding protected Motor Yard)
        remaining_forbidden = Counter()
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if is_motor_yard_protected(x, z):
                    continue
                for y in range(60, 92):
                    pos = (x, y, z)
                    n = self.name(pos)
                    if n in FORBIDDEN_BLOCKS:
                        remaining_forbidden[n] += 1
                    elif n in (FRAME, POST):
                        be = self.bes.get(pos) or self.view.entities.get(pos)
                        camo_n = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                        if camo_n in FORBIDDEN_BLOCKS:
                            remaining_forbidden[f"FB:{camo_n}"] += 1
        assert not remaining_forbidden, f"Remaining forbidden blocks in yard: {dict(remaining_forbidden)}"

        # 3. Single-layer soil FramedBlocks check across all editable columns
        stacked_soil = 0
        for x, z in self.editable:
            cnt = 0
            for y in range(59, 92):
                pos = (x, y, z)
                if self.name(pos) == FRAME:
                    be = self.bes.get(pos) or self.view.entities.get(pos)
                    camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                    if camo in SOIL_BLOCKS:
                        cnt += 1
            if cnt > 1:
                stacked_soil += 1
        assert stacked_soil == 0, f"Stacked soil FramedBlocks in {stacked_soil} columns!"

        # 4. Every ZCraft prop MUST be grounded on a solid full non-framed block at py-1 (checked via shape_cache_v1!)
        floating_props = []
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
                if below in AIR | PLANTS or below in (FRAME, POST) or below.startswith("zcraft_decorations:"):
                    floating_props.append((pid, (ax + dx, ay, az + dz), below))
        assert not floating_props, f"Ungrounded/floating ZCraft props detected: {floating_props[:10]}"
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

        # 6. Verify 6-connectivity of the entire Gantry Crane + Suspended Container down to the rails!
        crane_cells: set[tuple[int, int, int]] = set()
        for x in range(-3789, -3741):
            for z in range(2414, 2429):
                for y in range(63, 88):
                    n = self.name((x, y, z))
                    if n not in AIR | PLANTS and not n.startswith("zcraft_decorations:"):
                        # Exclude Truck 3 at X[-3791..-3788], Y<=67 and MC1 container at X[-3755..-3752], Y<=66
                        if y <= 67 and x <= -3788:
                            continue
                        if y <= 66 and -3755 <= x <= -3752 and 2419 <= z <= 2425:
                            continue
                        crane_cells.add((x, y, z))
        # Seed from bogie feet at Y=63
        seeds = {p for p in crane_cells if p[1] == 63}
        seen = set(seeds)
        cq = deque(seeds)
        while cq:
            cx, cy, cz = cq.popleft()
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                np = (cx + dx, cy + dy, cz + dz)
                if np in crane_cells and np not in seen:
                    seen.add(np)
                    cq.append(np)
        disconnected_crane = sorted(crane_cells - seen)
        assert not disconnected_crane, f"Floating/disconnected crane or suspended container cells: {disconnected_crane[:15]}"

        # 7. Verify svalka_poi_vehicles (-3777, 2431) open central avenue is solid & cleanly accessible
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                floor_n = self.name((POI_X + dx, YARD_Y, POI_Z + dz))
                assert floor_n not in AIR | PLANTS, f"POI floor hole at {(POI_X + dx, YARD_Y, POI_Z + dz)}: {floor_n}"
                for py in range(YARD_Y + 1, YARD_Y + 5):
                    air_n = self.name((POI_X + dx, py, POI_Z + dz))
                    assert air_n in AIR, f"POI plaza obstructed at {(POI_X + dx, py, POI_Z + dz)}: {air_n}"

        # 8. 3D Walkability BFS confirming every key zone, cabin, catwalk, dock, hangar & open container is reachable!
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
            "crane_6connected_cells": len(seen),
            "crane_disconnected_cells": 0,
            "motor_yard_untouched": True,
            "poi_plaza_clear": True,
            "bfs_targets_verified": len(bfs_results),
            "bfs_all_reachable": all(bfs_results.values()),
            "bfs_targets": bfs_results,
        }

    def build(self) -> dict:
        self.build_terrain_and_cleanup()
        self.build_west_hangar_and_loading_dock()
        self.build_dispatch_office_and_weighbridge()
        self.build_gantry_crane()
        self.build_container_yard()
        self.build_all_vehicles()
        self.build_perimeter_masts_and_props()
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
        plan = EastContainerDocksPlan(view)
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
            "site_id": "svalka_east_container_docks",
            "poi": [POI_X, YARD_Y + 1, POI_Z],
            "bbox": [X0, X1, Z0, Z1],
            "applied": False,
            "game_tested": False,
            "cells_changed": len(journal),
            "framed_bes": sum(1 for be in plan.bes.values() if get(be, "id", "").startswith("framedblocks:")),
            "geometry_chunks": len(geometry),
            "lighting_halo_chunks": len(halo - geometry),
            "containers_built": len(plan.container_log),
            "open_containers": plan.features["open_containers"],
            "vehicles_rebuilt": len(plan.vehicle_log),
            "vehicles": plan.vehicle_log,
            "features": dict(plan.features),
            "props_placed": len(plan.prop_log),
            "yard_and_interior_props": sum(1 for p in plan.prop_log if p.get("site") != "po2_fence_wire"),
            "fence_wire_props": sum(1 for p in plan.prop_log if p.get("site") == "po2_fence_wire"),
            "props_skipped": len(plan.skipped_props),
            "skipped_details": plan.skipped_props,
            "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            "audit": audit,
        }

        backups_dir.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="svalka-east-docks-stage-", dir=backups_dir) as folder:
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
            backup = backups_dir / ("svalka-east-docks-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                    fd, tmp_name = tempfile.mkstemp(prefix=".sedk-", suffix=".tmp", dir=p.parent)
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
