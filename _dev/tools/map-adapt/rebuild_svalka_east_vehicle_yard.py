"""Authorial architectural rebuild of East Vehicle Yard ("Восточный технопарк / Пункт дезактивации")
on Svalka (`X[-3836..-3726], Z[2350..2516]`) in `saves/projecty-world`.

Eliminates all legacy garish/pitch-black cubic placeholder vehicles and hangar blocks
(`redstone_block`, `blue_terracotta`, `magenta_terracotta`, `nether_bricks`, `light_blue_wool`,
`green_terracotta`, `emerald_block`, etc.) and replaces them with a cohesive Chernobyl-style
Soviet Military-Industrial Motor Pool & Decontamination Scrapyard:

  1. Half-Collapsed Brick-and-Concrete Vehicle Servicing Hangar ("Ремонтный бокс №2")
     at X[-3827..-3807], Z[2428..2476]:
     - Red brick buttress pilasters, precast concrete curtain walls, damp dark plinth, tall
       industrial mullioned windows with broken panes, cantilevered east & south awnings.
     - Continuous curved `FramedBlocks` corrugated metal arched roof over the intact south bays
       and north portal cap, with a dramatic caved-in mid-north bay exposing broken steel roof
       trusses, tilted corrugated sheets, and masonry rubble.
     - Recessed concrete inspection pit with steel drainage grates, wall/ceiling
       `raidpack:bunker_cable` wiring, and grounded mechanic workbenches & tool clutter.
  2. Concrete Decontamination & Washdown Ramp ("Эстакада дезактивации")
     at X[-3768..-3745], Z[2394..2416]:
     - Smooth sloped `FramedBlocks` concrete drive-up and drive-down ramps, elevated wheel tracks,
       recessed central steel drainage grate trough, overhead rusted steel washdown gantry arch
       with spray nozzles and `raidpack:bunker_cable`, horizontal oxidized cylindrical water cistern
       on concrete saddles, and an adjacent brick pump house with radiation hazard drums.
  3. 8 Rebuilt Realistic Weathered Soviet Vehicles (Big Vehicle Cemetery visual bar):
     - Built with `FramedBlocks` sloped hoods/windshields/roofs and grounded rounded `black_wool`
       wheels in muted oxidized `STALKER_X256` tones (ZERO forbidden blocks):
       2 KamAZ/ZIL trucks (canvas & flatbed), 1 KamAZ decon utility kung truck, 1 armored 8-wheeled
       BTR-70 hull with conical turret, 1 weathered PAZ/LAZ bus wreck, 1 oxidized Lada sedan wreck,
       1 stripped Moskvich on axle stands, and 1 rusted UAZ-469 military jeep wreck.
  4. Perimeter, Infrastructure & Grounded Tactical Props:
     - Broken 3D Soviet PO-2 concrete perimeter fence sections (`sovitwallbot` + `sovitwalltop` +
       `brown_terracotta` piers + `sfz_tiesiwang` with collapsed rubble breaches), 3 tall Soviet
       floodlight masts (ZERO vanilla lights), cracked PAG-14 concrete/asphalt yard pads, smooth
       single-layer `FramedBlocks` embankment transitions, clean road access & open
       `svalka_poi_vehicles (-3777, 2431)` central plaza, and ~65 grounded ZCraft props verified
       against `shape_cache_v1.json.gz` with `props_skipped == 0`.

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
from collections import Counter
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

# Strict allowed edit BBOX (inclusive)
X0, X1 = -3836, -3726
Z0, Z1 = 2350, 2516
Y_MIN, Y_MAX = 56, 102

# Canonical POI coordinate that must remain cleanly accessible in open central plaza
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
    "sovitwallbot",
    "sovitwalltop",
    "sfz_tiesiwang",
    "sfz_cstiesiwang",
    "sfz_lantiepiweilan",
    "sfz_luntai_2",
    "conwallblocker_2",
    "lu_zhang_2",
    "sfz_tieluzhang",
    "sfz_jizhuangx_1",
    "sfz_jizhuangx_2",
    "sfz_youtong",
    "you_tong_1",
    "sfz_fushetong",
    "sfz_fushetonglan",
    "sfz_csganranbiaozhi",
    "sfz_dishangdeqiyoutong",
    "sfz_dishangmeiqiguan",
    "sfz_dianping",
    "gong_zuo_tai_2",
    "sfz_lantugongjutai",
    "wu_zi_xiang_3",
    "wu_zi_xiang_1",
    "sfz_gongjuxiang",
    "sfz_peijianxiang",
    "sfz_duidiepeijianxiang",
    "sfz_fadianji",
    "shui_xiang_1",
    "qi_guan_1",
    "dian_xiang_1",
    "dian_xiang_2",
    "sfz_shuiniguan",
    "sfz_gangguandui",
    "sfz_gangjingdui",
    "sfz_diancangbandui",
    "sfz_mubandui",
    "tie_jia_1",
    "ti_zi_1",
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

LEGACY_PLACEHOLDER_BLOCKS = {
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
    "minecraft:black_wool",
    "minecraft:gray_stained_glass_pane",
    "minecraft:glass_pane",
    "minecraft:oak_fence",
    "minecraft:jungle_stairs",
    "minecraft:jungle_slab",
    "minecraft:stone_brick_stairs",
    "minecraft:stone_brick_slab",
    "minecraft:smooth_stone_slab",
    "minecraft:cobblestone_slab",
    "minecraft:coal_ore",
    "minecraft:nether_quartz_ore",
    "minecraft:sponge",
    "minecraft:cobweb",
    "minecraft:white_terracotta",
    "minecraft:light_gray_terracotta",
    "framedblocks:framed_corner_slope",
    "framedblocks:framed_slope",
    "framedblocks:framed_post",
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


def is_motor_yard_protected(x: int, z: int) -> bool:
    """Strictly protect South Motor Yard's eastern wall & generator (X <= -3830, Z >= 2470)."""
    return x <= -3830 and z >= 2470


def road_center_x(z: float) -> float:
    """Smooth centerline of the north-south haul road through East Vehicle Yard."""
    if z <= 2385.0:
        t = max(0.0, min(1.0, (z - 2350.0) / 35.0))
        s = t * t * (3.0 - 2.0 * t)
        return -3808.5 + 12.5 * s  # -3808.5 -> -3796.0
    if z <= 2465.0:
        return -3796.0
    t = max(0.0, min(1.0, (z - 2465.0) / 50.0))
    s = t * t * (3.0 - 2.0 * t)
    return -3796.0 - 11.5 * s  # -3796.0 -> -3807.5


def in_yard_basin(x: float, z: float) -> bool:
    """Main terraced industrial yard apron (leveled cleanly to Y=62)."""
    if is_motor_yard_protected(int(math.floor(x)), int(math.floor(z))):
        return False
    if not (-3829.0 <= x <= -3739.0 and 2368.0 <= z <= 2490.0):
        return False
    # Round off outer NE/SE/SW/NW basin corners softly so hills wrap naturally
    if x > -3747.0 and z < 2376.0 and math.hypot(x + 3747.0, z - 2376.0) > 8.5:
        return False
    if x > -3747.0 and z > 2482.0 and math.hypot(x + 3747.0, z - 2482.0) > 8.5:
        return False
    if x < -3822.0 and z > 2474.0:
        return False
    return True


def in_blend_ring(x: int, z: int) -> bool:
    """Editable terrain region: basin + 9-block smooth embankment transition + road ramps."""
    if not (X0 + 1 <= x <= X1 - 1 and Z0 + 1 <= z <= Z1 - 1):
        return False
    if is_motor_yard_protected(x, z):
        return False
    if -3834 <= x <= -3732 and 2355 <= z <= 2505:
        return True
    # Road approaches to exact BBOX edge
    if abs(x - road_center_x(float(z))) <= 6.5 and 2351 <= z <= 2515:
        return True
    return False


class EastVehicleYardPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.vehicle_log: list[dict] = []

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
                    if n in LEGACY_PLACEHOLDER_BLOCKS:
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
                    # Preserve natural hillside trees well outside the yard apron & outer placeholder footprints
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
        if bn.startswith("zcraft_decorations:"):
            pid = bn.split(":", 1)[1]
            assert pid not in FORBIDDEN_ZCRAFT_IDS, f"Forbidden ZCraft prop {pid} at {pos}"
        if entity is not None and bn == FRAME:
            camo_n = get(get(get(entity, "camo", {}), "state", {}), "Name", "")
            assert camo_n not in FORBIDDEN_BLOCKS, f"Forbidden FramedBlocks camo {camo_n} at {pos}"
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

    def place_cable(self, x: int, y: int, z: int, axis: str, mount: str):
        self.put((x, y, z), state("raidpack:bunker_cable", axis=axis, mount=mount))
        self.cables_placed.append((x, y, z, mount))
        self.features["bunker_cables"] += 1

    # ------------------------------------------------------------------
    # PHASE 1: LEGACY ERADICATION + WATERPROOF SINGLE-LAYER TERRAIN
    # ------------------------------------------------------------------
    def build_terrain_and_cleanup(self):
        # 1. Sweep EVERY legacy ugly placeholder block across the ENTIRE BBOX (except Motor Yard)
        #    so ZERO blue_terracotta / magenta_terracotta / redstone_block / nether_bricks /
        #    green_terracotta / light_blue_wool remain even on outer hills!
        outer_cleared_cols: set[tuple[int, int]] = set()
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if is_motor_yard_protected(x, z):
                    continue
                for y in range(60, 92):
                    pos = (x, y, z)
                    n = get(self.view.block(pos), "Name")
                    is_bad = n in LEGACY_PLACEHOLDER_BLOCKS or n in FORBIDDEN_BLOCKS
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
                            self.put(pos, state("dirt" if y < gy else "grass_block", **({"snowy": "false"} if y == gy else {})))
                        else:
                            self.put(pos, state("air"))
                        outer_cleared_cols.add((x, z))
                        self.features["legacy_blocks_cleared"] += 1

        # 2. Define editable terrain region (basin + embankment blend + road approaches + any outer cleared cols)
        for x in range(X0 + 1, X1):
            for z in range(Z0 + 1, Z1):
                if is_motor_yard_protected(x, z):
                    continue
                if (x, z) in self.outer_tree_cols:
                    continue
                if in_blend_ring(x, z):
                    self.editable.add((x, z))

        # Clear above-ground blocks inside editable footprint (including legacy oaks inside the yard)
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
                # Dead-flat Y=62 industrial concrete apron across the entire yard basin
                v_fixed[(vx, vz)] = basin_h16
                v_target[(vx, vz)] = basin_h16
            else:
                v_target[(vx, vz)] = local_base_h16(vx, vz)

        # Smooth embankment transition between flat basin and surrounding hills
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

        # Clamp max edge jump <= 8/16 for strictly single-layer watertight slopes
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

        # 4. Materialize single-layer terrain + cohesive Soviet PAG-14 concrete yard slabs & haul road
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

            # Solid subterranean fill below surface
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
                    mat = "andesite" if n_macro < 0.35 else ("cobblestone" if n_macro < 0.68 else "stone")
                else:
                    mat = "gravel" if n_macro < 0.55 else "coarse_dirt"
            elif in_basin:
                # Natural weathered Soviet concrete yard apron (organic cracked slabs & dirt patches — zero rigid waffle grid!)
                edge_dist = min(x - (-3829), (-3739) - x, z - 2368, 2490 - z)
                n_patch = fbm(x * 0.055, z * 0.055, 421)
                n_crack = fbm(x * 0.19, z * 0.19, 433)
                if edge_dist <= 2:
                    mat = "coarse_dirt" if n_macro < 0.52 else ("gravel" if n_macro < 0.80 else "podzol")
                elif n_oil > 0.74:
                    mat = "clay"  # damp oil/water stain on concrete
                elif n_patch < 0.22 and n_crack < 0.48:
                    mat = "gravel" if n_macro < 0.6 else "coarse_dirt"
                elif n_patch < 0.52:
                    mat = "andesite" if n_crack < 0.72 else "cobblestone"
                elif n_patch < 0.82:
                    mat = "stone" if n_crack < 0.78 else "andesite"
                else:
                    mat = "smooth_stone" if n_crack < 0.75 else "stone"
            else:
                # Surrounding embankments: natural Svalka grass, weathered gravel & exposed earth on steeper cuts
                if slope_16 >= 7 and n_macro < 0.55:
                    mat = "gravel" if n_oil < 0.5 else "coarse_dirt"
                elif n_macro < 0.24 and z > 2492:
                    mat = "gravel"
                elif n_macro < 0.32 and x > -3742:
                    mat = "coarse_dirt"
                else:
                    mat = "grass_block"

            # Guarantee full non-framed solid concrete across flat basin floor (offsets == 0)
            if in_basin and all(o == 0 for o in offsets):
                self.put((x, top_y, z), state(mat))
            else:
                self.emit_framed_up(x, top_y, z, offsets, mat)

        self.features["editable_terrain_cols"] = len(self.editable)

    # ------------------------------------------------------------------
    # PHASE 2: HALF-COLLAPSED VEHICLE SERVICING HANGAR
    # ------------------------------------------------------------------
    def build_servicing_hangar(self):
        """Half-collapsed Soviet brick-and-concrete vehicle servicing hangar ("Ремонтный бокс №2")
        at X[-3827..-3807], Z[2428..2476], floor Y=62, roof crown Y=75.
        - South bays (Z=2449..2476) & North portal cap (Z=2428..2435): intact arched corrugated roof
          built with FramedBlocks (ZERO stair-stepping!), steel portal trusses with haunches, tall
          broken industrial windows, cantilevered south & east awnings, recessed inspection pit.
        - Mid-north bay (Z=2436..2448): dramatic cave-in with exposed jagged steel trusses, breached
          east masonry, and tilted corrugated roof sheets resting on a grounded rubble mound.
        """
        hx0, hx1 = -3827, -3807
        hz0, hz1 = 2428, 2476
        y0 = YARD_Y  # 62

        # 1. Floor slab & recessed concrete inspection pit (X[-3819..-3815], Z[2452..2466])
        for x in range(hx0 - 1, hx1 + 5):
            for z in range(hz0 - 1, hz1 + 4):
                if is_motor_yard_protected(x, z):
                    continue
                if hx0 <= x <= hx1 and hz0 <= z <= hz1:
                    self.hangar_cols.add((x, z))
                    self.struct_cols.add((x, z))
                    # Concrete workshop floor
                    oil = fbm(x * 0.28, z * 0.28, 701)
                    fmat = "clay" if oil > 0.64 else ("smooth_stone" if (x + z) % 3 != 0 else "stone")
                    self.put((x, y0, z), state(fmat))
                    self.final_y[(x, z)] = y0
                elif (x > hx1 and 2448 <= z <= 2470) or (z > hz1 and hx0 + 3 <= x <= hx1 - 3):
                    # Apron concrete under cantilevered east & south awnings
                    self.put((x, y0, z), state("stone" if (x + z) % 2 == 0 else "smooth_stone"))
                    self.final_y[(x, z)] = y0

        # Carve recessed concrete inspection pit (Y=60 floor, Y=61 walls, orange_concrete drain grates)
        pit_x0, pit_x1 = -3819, -3815
        pit_z0, pit_z1 = 2452, 2466
        for x in range(pit_x0 - 1, pit_x1 + 2):
            for z in range(pit_z0 - 1, pit_z1 + 2):
                if pit_x0 <= x <= pit_x1 and pit_z0 <= z <= pit_z1:
                    self.put((x, y0 - 3, z), state("stone"))
                    self.put((x, y0 - 2, z), state("orange_concrete" if x == -3817 else "andesite"))
                    self.put((x, y0 - 1, z), state("air"))
                    self.put((x, y0, z), state("air"))
                    # Concrete steps down at north end of pit
                    if z == pit_z0:
                        self.put((x, y0 - 1, z), state("smooth_stone"))
                    elif z == pit_z0 + 1:
                        self.emit_framed_part(x, y0 - 1, z, "up", (8, 8, 8, 8), "smooth_stone")
                    # Hazard kerb along pit rim
                else:
                    self.put((x, y0 - 2, z), state("andesite"))
                    self.put((x, y0 - 1, z), state("stone_bricks"))
                    if (x in (pit_x0 - 1, pit_x1 + 1)) and pit_z0 <= z <= pit_z1 and z % 3 == 0:
                        self.put((x, y0, z), state("emerald_ore"))
                    else:
                        self.put((x, y0, z), state("smooth_stone"))

        # 2. Structural brick buttress pilasters, precast concrete panels & industrial windows
        pier_zs = {2428, 2434, 2440, 2446, 2452, 2458, 2464, 2470, 2476}
        collapsed_z = range(2436, 2449)

        def brick_var(x: int, y: int, z: int) -> str:
            h = det_hash(x * 7 + y, z * 11 + y, 503)
            return "cracked_stone_bricks" if h < 0.24 else "bricks"

        # West & East longitudinal walls (X = hx0, hx1)
        for side_x in (hx0, hx1):
            is_east = side_x == hx1
            for z in range(hz0, hz1 + 1):
                is_pier = z in pier_zs
                in_breach = is_east and (2437 <= z <= 2445)
                in_west_dmg = (not is_east) and (2439 <= z <= 2444)

                # Calculate jagged wall top in collapsed bay
                if in_breach:
                    dist_mid = abs(z - 2441)
                    max_y = y0 + 2 + min(4, dist_mid)  # dramatic breach open to the yard!
                elif in_west_dmg:
                    max_y = y0 + 6 + (1 if z in (2439, 2444) else 0)
                else:
                    max_y = y0 + 8  # Y=70 eave height

                for y in range(y0 + 1, max_y + 1):
                    if is_pier:
                        mat = "andesite" if y <= y0 + 2 else brick_var(side_x, y, z)
                        self.put((side_x, y, z), state(mat))
                        # Projecting outer brick pilaster rib (1 block proud on exterior)
                        px = side_x + (1 if is_east else -1)
                        if not is_motor_yard_protected(px, z) and y <= y0 + 8:
                            self.put((px, y, z), state(mat))
                            self.struct_cols.add((px, z))
                    else:
                        if y <= y0 + 2:
                            # Damp dark masonry plinth
                            self.put((side_x, y, z), state("andesite" if y == y0 + 1 else "black_terracotta"))
                        elif y == y0 + 3:
                            # Precast concrete sill band
                            self.put((side_x, y, z), state("gray_wool"))
                        elif y0 + 4 <= y <= y0 + 7:
                            # Tall industrial mullioned windows in bays, with realistic broken gaps
                            local_z = (z - hz0) % 6
                            if local_z in (2, 3, 4):
                                broken = det_hash(side_x + y * 5, z, 613) < 0.28 or (z in collapsed_z)
                                if broken:
                                    if y == y0 + 4 and det_hash(side_x, z, 617) < 0.45:
                                        self.put((side_x, y, z), state("iron_bars", waterlogged="false"))
                                    else:
                                        self.put((side_x, y, z), state("air"))
                                else:
                                    # Vertical mullion bar on center pane
                                    if local_z == 3 and y in (y0 + 5, y0 + 6):
                                        self.put((side_x, y, z), state("iron_bars", waterlogged="false"))
                                    else:
                                        self.put((side_x, y, z), state("gray_stained_glass"))
                            else:
                                self.put((side_x, y, z), state("quartz_block" if y >= y0 + 6 else "gray_wool"))
                        else:
                            # Top precast concrete lintel / frieze beam (Y=70)
                            self.put((side_x, y, z), state("quartz_block"))

        # South (Z=hz1) & North (Z=hz0) brick gable walls with wide drive-through portals
        for end_z in (hz0, hz1):
            for x in range(hx0 + 1, hx1):
                in_portal = (-3821 <= x <= -3813)
                # Compute curved arch crown Y at this x (center -3817, half-span 10)
                dx = abs(x - (-3817))
                arch_top = int(round(74.8 - 0.042 * dx * dx))  # 75 at center -> 71 at eaves
                for y in range(y0 + 1, arch_top + 1):
                    if in_portal and y <= y0 + 6:
                        # Portal jamb hazard stripes + open drive-in bay
                        if x in (-3821, -3813) and y <= y0 + 5:
                            self.put((x, y, end_z), state("emerald_ore" if y % 2 == 1 else "black_concrete"))
                        else:
                            self.put((x, y, end_z), state("air"))
                    elif in_portal and y == y0 + 7:
                        # Heavy steel I-beam header above portal
                        self.put((x, y, end_z), state("black_concrete"))
                    elif y <= y0 + 2:
                        self.put((x, y, end_z), state("andesite" if y == y0 + 1 else "black_terracotta"))
                    elif y <= y0 + 6:
                        # Precast concrete bay flanked by brick corners
                        if x <= hx0 + 3 or x >= hx1 - 3:
                            self.put((x, y, end_z), state(brick_var(x, y, end_z)))
                        else:
                            self.put((x, y, end_z), state("quartz_block" if y >= y0 + 5 else "gray_wool"))
                    else:
                        # Iconic curved Soviet red brick gable parapet (just like the concept art!)
                        self.put((x, y, end_z), state(brick_var(x, y, end_z)))

                # Smooth curved brick parapet coping using FramedBlocks!
                h_l = 74.8 - 0.042 * ((x - (-3817.0)) ** 2)
                h_r = 74.8 - 0.042 * (((x + 1) - (-3817.0)) ** 2)
                y_cap = arch_top + 1
                dl = max(1, min(16, int(round((h_l - arch_top) * 16)) + 8))
                dr = max(1, min(16, int(round((h_r - arch_top) * 16)) + 8))
                if y_cap <= 76:
                    self.emit_framed_part(x, y_cap, end_z, "up", (dl, dl, dr, dr), "bricks")

        # 3. Continuous Curved FramedBlocks Corrugated Metal Arched Roof + Exposed Collapsed Steel Trusses
        # Profile: center X=-3817, smooth parabolic barrel vault Y = 71.0 + 4.0 * (1 - ((x+0.5+3817)/10.5)^2)
        def roof_y_float(xf: float) -> float:
            u = (xf - (-3816.5)) / 10.6
            return 70.6 + 4.35 * max(0.0, 1.0 - u * u)

        for z in range(hz0 + 1, hz1):
            is_collapsed_bay = z in collapsed_z
            is_truss_z = z in pier_zs
            for x in range(hx0, hx1 + 1):
                # Continuous thin curved roof shell on intact bays (south Z=2449..2475 & north cap Z=2429..2435)
                y_w = roof_y_float(float(x))
                y_e = roof_y_float(float(x + 1))
                y_mid = 0.5 * (y_w + y_e)
                by = int(math.floor(y_mid))

                # Determine if this roof cell survived or caved in
                survived = not is_collapsed_bay
                if is_collapsed_bay:
                    # Jagged tear boundary matching the concept art: west eaves partly survive near Z=2436/2448
                    dist_center_collapse = math.hypot((x - (-3813.0)) / 9.5, (z - 2442.0) / 6.8)
                    if dist_center_collapse > 1.05 and x < -3817:
                        survived = True

                if survived:
                    # Thin corrugated metal shell using FramedBlocks (smooth slope across every column!)
                    dw = max(2, min(16, int(round((y_w - by) * 16))))
                    de = max(2, min(16, int(round((y_e - by) * 16))))
                    rust_n = fbm(x * 0.25, z * 0.25, 811)
                    rmat = "brown_wool" if rust_n > 0.66 else ("cyan_terracotta" if rust_n > 0.36 else "cyan_concrete")
                    self.emit_framed_part(x, by, z, "up", (dw, dw, de, de), rmat)
                    # Add solid backing purlin under center crown & cable line so ceiling bunker_cable is 100% supported!
                    if x == -3817 and z >= 2449:
                        self.put((x, by - 1, z), state("black_concrete"))
                elif is_truss_z and x <= -3821:
                    # Strictly continuous 6-connected broken steel stub cantilevered from the intact west pier
                    self.put((x, by, z), state("black_concrete"))
                    if x > hx0:
                        prev_by = int(math.floor(0.5 * (roof_y_float(float(x - 1)) + roof_y_float(float(x)))))
                        if prev_by < by:
                            self.put((x, prev_by, z), state("black_concrete"))
                        elif prev_by > by:
                            self.put((x - 1, by, z), state("black_concrete"))
                    # Diagonal knee-brace tied to the west pier
                    if x == hx0 + 1:
                        self.emit_framed_part(x, 70, z, "down", (16, 16, 6, 6), "black_concrete")

                # Internal steel portal trusses at bay intervals (monolithic haunches + bottom chord)
                if is_truss_z and (not is_collapsed_bay):
                    if hx0 + 1 <= x <= hx1 - 1:
                        # Bottom horizontal tie-chord at Y=71
                        self.put((x, 71, z), state("black_concrete" if x in (hx0 + 1, hx1 - 1, -3817) else "iron_bars", **({} if x in (hx0 + 1, hx1 - 1, -3817) else {"waterlogged": "false"})))
                        # Vertical web struts up to curved roof
                        if x in (-3823, -3820, -3817, -3814, -3811):
                            for ty in range(72, by):
                                self.put((x, ty, z), state("iron_bars", waterlogged="false"))
                    # Monolithic FramedBlocks haunch brackets at west & east piers (Y=70)
                    if x == hx0 + 1:
                        self.emit_framed_part(x, 70, z, "down", (16, 16, 6, 6), "black_concrete")
                    elif x == hx1 - 1:
                        self.emit_framed_part(x, 70, z, "down", (6, 6, 16, 16), "black_concrete")

        # 4. Grounded Rubble & Tilted Collapsed Roof Sheets inside the Cave-In Bay (X[-3816..-3808], Z[2438..2446])
        for x in range(-3816, -3807):
            for z in range(2438, 2447):
                d = math.hypot((x - (-3811.5)) / 4.2, (z - 2442.0) / 3.8)
                if d < 1.1:
                    h_rubble = max(0.0, (1.1 - d) * 2.4 + 0.4 * fbm(x * 0.6, z * 0.6, 853))
                    top_ry = y0 + int(math.floor(h_rubble))
                    for ry in range(y0 + 1, top_ry + 1):
                        rm = "bricks" if det_hash(x + ry, z, 857) < 0.45 else ("cobblestone" if det_hash(x, z + ry, 859) < 0.78 else "andesite")
                        self.put((x, ry, z), state(rm))
                    # Sloped collapsed steel roof sheet resting right atop the rubble mound!
                    if -3814 <= x <= -3810 and 2440 <= z <= 2444:
                        self.emit_framed_part(x, top_ry + 1, z, "up", (3, 5, 11, 9), "brown_wool" if (x + z) % 2 == 0 else "cyan_terracotta")
                    elif top_ry > y0:
                        d_r = max(4, min(14, int(round((h_rubble - math.floor(h_rubble)) * 14)) + 3))
                        self.emit_framed_part(x, top_ry + 1, z, "up", (d_r, max(2, d_r - 3), max(2, d_r - 2), d_r), "cobblestone")
                    self.final_y[(x, z)] = top_ry + 1

        # 5. Cantilevered Corrugated Side Awning (East facade) & Portal Awning (South facade)
        # East repair apron awning: X[-3806..-3803], Z[2450..2468], sloping gently down from Y=68 to Y=67
        for z in range(2450, 2469):
            self.emit_framed_part(-3806, 68, z, "up", (10, 10, 7, 7), "cyan_terracotta" if z % 3 else "brown_wool")
            self.emit_framed_part(-3805, 68, z, "up", (7, 7, 4, 4), "cyan_concrete" if z % 4 else "brown_wool")
            self.emit_framed_part(-3804, 68, z, "up", (4, 4, 1, 1), "cyan_terracotta")
            if z in (2452, 2458, 2464):
                # Diagonal steel tension rods + slim steel support posts
                self.put((-3806, 69, z), state("iron_bars", waterlogged="false"))
                for py in range(y0 + 1, 68):
                    self.put((-3804, py, z), state("iron_bars", waterlogged="false"))
                self.struct_cols.add((-3804, z))

        # South drive-in portal awning: X[-3823..-3811], Z[2477..2479], sloping gently south
        for x in range(-3823, -3810):
            self.emit_framed_part(x, 69, 2477, "up", (11, 7, 7, 11), "brown_wool" if x % 3 == 0 else "cyan_terracotta")
            self.emit_framed_part(x, 69, 2478, "up", (7, 3, 3, 7), "cyan_concrete" if x % 2 == 0 else "brown_wool")
            if x in (-3822, -3812):
                self.put((x, 70, 2477), state("iron_bars", waterlogged="false"))

        # 6. Overhead & Exterior Wall-Mounted `raidpack:bunker_cable` (ZERO vanilla chains!)
        # Exterior east frieze power line (mounted flush against solid quartz_block at X=-3807, Y=70)
        for z in range(2447, 2476):
            if z not in pier_zs:
                self.place_cable(-3806, 70, z, axis="z", mount="wall_west")
        # Interior ceiling cable tray bolted flush under solid center purlin at X=-3817, Y=73 (south bays)
        for z in range(2449, 2475):
            if self.name((-3817, 73, z)) == "minecraft:air" and self.name((-3817, 74, z)) not in AIR:
                self.place_cable(-3817, 73, z, axis="z", mount="ceiling")
        # Interior west wall cable run feeding mechanic's workbenches (mounted against solid wall at X=-3827, Y=65)
        for z in range(2453, 2474):
            if self.name((-3826, 65, z)) == "minecraft:air" and self.name((-3827, 65, z)) not in AIR:
                self.place_cable(-3826, 65, z, axis="z", mount="wall_west")

        self.features["servicing_hangar"] = 1

    # ------------------------------------------------------------------
    # PHASE 3: CONCRETE DECONTAMINATION & WASHDOWN RAMP ("ЭСТАКАДА")
    # ------------------------------------------------------------------
    def build_decon_ramp_and_pump_station(self):
        """Instantly recognizable classic Soviet Twin-Track Vehicle Inspection Overpass (эстакада)
        at X[-3768..-3745], Z[2403..2410] with TWO separate parallel concrete wheel-tracks & open
        walk-under pit between them (NO red stripe, NO rollercoaster arch), plus a cohesive weathered
        steel horizontal fuel/water cistern at Z[2395..2399] and brick pump/dispatch shed at Z[2412..2416].
        """
        y0 = YARD_Y  # 62
        rx0, rx1 = -3768, -3745
        rz0, rz1 = 2403, 2410

        # 1. Weathered concrete apron pad around the overpass & fuel tank
        for x in range(rx0 - 2, rx1 + 3):
            for z in range(2393, 2419):
                h = det_hash(x, z, 901)
                self.put((x, y0, z), state("andesite" if h < 0.45 else ("stone" if h < 0.85 else "clay")))
                self.final_y[(x, z)] = y0
                if rx0 <= x <= rx1 and rz0 <= z <= rz1:
                    self.struct_cols.add((x, z))
                # Ensure clean air above previous gantry/ramp footprint (up to Y=72)
                for cy in range(y0 + 1, 73):
                    self.put((x, cy, z), state("air"))

        # 2. Classic Soviet Twin-Track Vehicle Overpass (Эстакада)
        #    Two parallel elevated wheel tracks: North track Z=2404..2405, South track Z=2408..2409!
        #    Center gap Z=2406..2407 stays 100% OPEN down to yard floor Y=62 so players can walk right under/between!
        #    West drive-up ramp X[-3767..-3762] (rises Y=63 -> Y=65), flat bridge X[-3761..-3752] (Y=65),
        #    East drive-down ramp X[-3751..-3746] (drops Y=65 -> Y=63).
        def track_height(xf: float) -> float:
            if xf <= -3767.0:
                return 63.0
            if xf < -3761.0:
                return 63.0 + 2.0 * ((xf - (-3767.0)) / 6.0)
            if xf <= -3752.0:
                return 65.0
            if xf < -3746.0:
                return 65.0 - 2.0 * ((xf - (-3752.0)) / 6.0)
            return 63.0

        track_zs = (2404, 2405, 2408, 2409)
        for x in range(-3767, -3745):
            hw = track_height(float(x))
            he = track_height(float(x + 1))
            on_deck = -3761 <= x <= -3752

            for z in track_zs:
                outer_edge = z in (2404, 2409)
                if on_deck:
                    # Concrete T-pier supports at ends & center (leaving clean open walk-through bays underneath!)
                    if x in (-3761, -3757, -3756, -3752):
                        self.put((x, y0 + 1, z), state("stone_bricks"))
                        self.put((x, y0 + 2, z), state("gray_wool"))
                    # Elevated steel/concrete wheel runner deck at Y=65 (half-thick slab on top so under-bay looks open!)
                    self.emit_framed_part(x, y0 + 2, z, "down", (8, 8, 8, 8), "black_concrete" if outer_edge else "gray_wool")
                    # Low steel wheel-guide curb along outer edges (black_concrete thin lip)
                    if outer_edge:
                        self.emit_framed_part(x, y0 + 3, z, "up", (3, 3, 3, 3), "black_concrete")
                else:
                    # Solid concrete sloped approach/exit ramps under each wheel track!
                    h_max = max(hw, he)
                    top_by = int(math.ceil(h_max)) - 1
                    for py in range(y0 + 1, top_by):
                        self.put((x, py, z), state("stone_bricks" if outer_edge else "stone"))
                    dw = max(1, min(16, int(round((hw - top_by) * 16))))
                    de = max(1, min(16, int(round((he - top_by) * 16))))
                    self.emit_framed_part(x, top_by, z, "up", (dw, dw, de, de), "gray_wool" if outer_edge else "smooth_stone")

        # Concrete cross-tie bumper sills at both ends of the open central bay + dark oil drip stain under overpass
        for x in range(-3761, -3751):
            for z in (2406, 2407):
                self.put((x, y0, z), state("clay" if det_hash(x, z, 913) < 0.6 else "cobblestone"))
        # Low steel inspection catwalk step & ladder access at east pier
        self.put((-3756, y0 + 1, 2403), state("stone_bricks"))
        self.put((-3756, y0 + 2, 2403), state("stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false"))

        # 3. Clean Cohesive Weathered Olive-Grey Cylindrical Fuel/Water Cistern (X[-3765..-3755], Z[2395..2399], Y[63..67])
        for x in range(-3765, -3754):
            for z in range(2395, 2400):
                self.struct_cols.add((x, z))
                # Concrete saddle cradles at X = -3764, -3760, -3756
                if x in (-3764, -3760, -3756) and 2396 <= z <= 2398:
                    self.put((x, y0 + 1, z), state("stone_bricks"))
                # Cohesive weathered steel tank body (NO random orange tiger stripes!)
                is_end = x in (-3765, -3755)
                is_seam = x in (-3762, -3758)
                rm = "gray_wool" if is_end else ("black_concrete" if is_seam else "cyan_terracotta")
                if z == 2395:
                    self.emit_framed_part(x, 64, z, "down", (4, 16, 16, 4), rm)
                    self.put((x, 65, z), state(rm))
                    self.emit_framed_part(x, 66, z, "up", (4, 16, 16, 4), rm)
                elif z == 2399:
                    self.emit_framed_part(x, 64, z, "down", (16, 4, 4, 16), rm)
                    self.put((x, 65, z), state(rm))
                    self.emit_framed_part(x, 66, z, "up", (16, 4, 4, 16), rm)
                else:
                    self.put((x, 64, z), state(rm))
                    self.put((x, 65, z), state(rm))
                    self.put((x, 66, z), state(rm))
                    if z == 2397:
                        self.emit_framed_part(x, 67, z, "up", (5, 5, 5, 5), "black_concrete" if x == -3760 else rm)
        # Compact vertical steel maintenance ladder on cistern side (-3760, Y=64..66, Z=2394)
        for ly in (64, 65, 66):
            self.put((-3760, ly, 2394), state("ladder", facing="north", waterlogged="false"))
        self.struct_cols.add((-3760, 2394))

        # 4. Compact Brick Pump & Tool Shed beside the overpass (X[-3756..-3750], Z[2412..2416], Y[63..66])
        px0, px1 = -3756, -3750
        pz0, pz1 = 2412, 2416
        for x in range(px0, px1 + 1):
            for z in range(pz0, pz1 + 1):
                self.struct_cols.add((x, z))
                is_wall = x in (px0, px1) or z in (pz0, pz1)
                is_door = (x == px0 and z == 2414)
                is_win = (z == pz1 and x in (-3754, -3752))
                for y in range(y0 + 1, y0 + 5):
                    if is_wall:
                        if is_door and y <= y0 + 2:
                            self.put((x, y, z), state("air"))
                        elif is_win and y == y0 + 2:
                            self.put((x, y, z), state("iron_bars", waterlogged="false"))
                        elif y == y0 + 1:
                            self.put((x, y, z), state("andesite"))
                        else:
                            self.put((x, y, z), state("cracked_stone_bricks" if (x + y + z) % 4 == 0 else "bricks"))
                    else:
                        self.put((x, y, z), state("air"))
                # Thin sloped concrete roof slab (FramedBlocks!)
                ds = 10 - (z - pz0)
                self.emit_framed_part(x, y0 + 5, z, "up", (ds, ds - 1, ds - 1, ds), "gray_wool")
        # Power feed cable along pump house north wall
        for x in range(px0, px1 + 1):
            self.place_cable(x, y0 + 4, pz0 - 1, axis="x", mount="wall_south")

        self.features["decon_washdown_ramp"] = 1

    # ------------------------------------------------------------------
    # PHASE 4: 8 REBUILT REALISTIC WEATHERED SOVIET VEHICLES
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
        a, b, c, d = heights  # local (u0v0, u0v1, u1v1, u1v0)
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
        """Ensure solid full concrete/asphalt blocks underneath every wheel/stand at oy-1."""
        ox, oy, oz = origin
        for u in range(-1, length + 1):
            for v in range(-1, width + 1):
                x, _, z = self._v_pos(origin, axis, u, 0, v)
                if 0 <= u < length and 0 <= v < width:
                    self.put((x, oy - 1, z), state("clay" if (u + v) % 4 == 0 else "andesite"))
                    self.final_y[(x, z)] = oy - 1
                    self.struct_cols.add((x, z))
                elif (x, z) in self.final_y and (x, z) not in self.struct_cols:
                    self.put((x, oy - 1, z), state("stone" if (x + z) % 2 == 0 else "cobblestone"))
                    self.final_y[(x, z)] = oy - 1

    def _v_wheels(self, origin: tuple[int, int, int], axis: str, axles: tuple[int, ...], width: int = 4):
        for u in axles:
            for v in (0, width - 1):
                for du, heights in ((0, (7, 7, 16, 16)), (1, (16, 16, 7, 7))):
                    self._v_top(origin, axis, u + du, 0, v, "black_wool", heights, down=True)
                    self._v_top(origin, axis, u + du, 1, v, "black_wool", heights)

    def build_truck(self, origin: tuple[int, int, int], axis: str, paint: str, body_kind: str):
        """Soviet KamAZ / ZIL-131 truck (length 12, width 4) in canvas, flatbed, or decon kung variant."""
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
        elif body_kind == "kung":
            box = "light_gray_concrete"
            for u in range(7):
                for v in (0, 3):
                    if u in (2, 4):
                        self._v_panel(origin, axis, u, 3, v, "gray_stained_glass", "left" if v == 0 else "right", 3)
                    else:
                        self._v_panel(origin, axis, u, 3, v, box, "left" if v == 0 else "right", 4)
                for v in range(4):
                    ds = (5, 11, 11, 5) if v == 0 else ((11, 5, 5, 11) if v == 3 else (11, 11, 11, 11))
                    self._v_top(origin, axis, u, 4, v, "cyan_terracotta" if u % 3 == 0 else box, ds)
                if u in (0, 6):
                    for v in (1, 2):
                        self._v_panel(origin, axis, u, 3, v, box, "rear" if u == 0 else "front", 4)
        else:
            # Open flatbed with timber stakes (`spruce_wood`) & salvaged steel sheets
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

        # Sloped hood, radiator & bumper (u = 10..11)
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
        """Iconic Soviet 8-wheeled armored BTR-70 APC hull (length 11, width 4) with beveled glacis,
        tumblehome armored sides, 4 axles of rounded black_wool tires, and low conical turret.
        """
        self._v_pad(origin, axis, 11, 4)
        armor = "green_wool"
        trim = "gray_concrete"
        dark = "andesite"

        # Lower hull boat-shaped belly & chassis (u = 0..10)
        for u in range(11):
            for v in (1, 2):
                self._v_top(origin, axis, u, 0, v, dark, (7, 7, 7, 7), down=True)
                self._v_part(origin, axis, u, 1, v, armor)

        # Sloped amphibious front glacis (u = 9..10) & rear engine deck (u = 0..2)
        for v in range(4):
            # Sharp boat-nose bow at u=10
            self._v_top(origin, axis, 10, 1, v, armor, (16, 16, 5, 5), down=True)
            self._v_top(origin, axis, 10, 2, v, armor, (9, 9, 2, 2))
            # Upper front glacis plate at u=9
            self._v_top(origin, axis, 9, 2, v, "gray_stained_glass" if v in (1, 2) else armor, (15, 15, 9, 9))
            # Rear sloped hull at u=0
            self._v_top(origin, axis, 0, 1, v, dark, (6, 6, 16, 16), down=True)
            self._v_top(origin, axis, 0, 2, v, trim if v in (1, 2) else armor, (4, 4, 14, 14))

        # Main tumblehome armored hull body (u = 1..8)
        for u in range(1, 9):
            for v in range(4):
                if v in (0, 3):
                    # Upper beveled tumblehome armor sides
                    ds = (5, 16, 16, 5) if v == 0 else (16, 5, 5, 16)
                    self._v_top(origin, axis, u, 2, v, armor, ds)
                    # Wheel arch fender cutouts above non-wheel gaps
                    if u in (0, 3, 7):
                        self._v_top(origin, axis, u, 1, v, trim, (10, 10, 10, 10), down=True)
                else:
                    # Roof armor deck + engine louvres at u=1..2
                    self._v_top(origin, axis, u, 2, v, trim if u in (1, 2) else armor, (15, 15, 15, 15))

        # Low beveled conical BTR-70 turret (u = 5..7, v = 1..2, h = 3)
        for u in (5, 6, 7):
            for v in (1, 2):
                if u == 5:
                    ds = (4, 11, 14, 7) if v == 1 else (11, 4, 7, 14)
                elif u == 7:
                    ds = (7, 14, 11, 4) if v == 1 else (14, 7, 4, 11)
                else:
                    ds = (10, 14, 14, 10) if v == 1 else (14, 10, 10, 14)
                self._v_top(origin, axis, u, 3, v, armor if u != 6 else trim, ds)

        # KPVT heavy machine gun barrel jutting forward from turret (u = 8..9, h = 3, v = 1)
        bx1, by1, bz1 = self._v_pos(origin, axis, 8, 3, 1)
        bx2, by2, bz2 = self._v_pos(origin, axis, 9, 3, 1)
        self.put((bx1, by1, bz1), state("andesite_wall", up="false", west="low", east="low", waterlogged="false"))
        self.put((bx2, by2, bz2), state("iron_bars", west="true", east="true", waterlogged="false"))

        # 4 axles (8 wheels!) — paired front & rear bogies like real BTR-70!
        self._v_wheels(origin, axis, (1, 3, 6, 8), width=4)
        self.vehicle_log.append({"kind": "btr70_apc", "origin": list(origin), "axis": axis, "paint": armor})
        self.features["vehicles_rebuilt"] += 1

    def build_bus(self, origin: tuple[int, int, int], axis: str):
        """Weathered Soviet PAZ / LAZ bus wreck (length 14, width 4) with rounded roof & broken windows."""
        self._v_pad(origin, axis, 14, 4)
        paint = "cyan_wool"
        roof = "light_gray_concrete"
        for u in range(14):
            for v in range(4):
                if v in (1, 2):
                    self._v_top(origin, axis, u, 0, v, "gray_concrete", (6, 6, 6, 6), down=True)
                    self._v_part(origin, axis, u, 1, v, "gray_wool")
                else:
                    self._v_panel(origin, axis, u, 1, v, paint, "left" if v == 0 else "right", 5)
                    broken = u in (5, 7, 8, 11)
                    if not broken:
                        self._v_panel(origin, axis, u, 2, v, "gray_stained_glass", "left" if v == 0 else "right", 3)
                ds = (4, 12, 12, 4) if v == 0 else ((12, 4, 4, 12) if v == 3 else (12, 12, 12, 12))
                if u == 0:
                    ds = (max(1, ds[0] - 5), max(1, ds[1] - 5), ds[2], ds[3])
                if u == 13:
                    ds = (ds[0], ds[1], max(1, ds[2] - 5), max(1, ds[3] - 5))
                rmat = "brown_wool" if det_hash(u, v, 977) < 0.22 else roof
                self._v_top(origin, axis, u, 3, v, rmat, ds)
            if u in (0, 3, 6, 9, 12, 13):
                for v in (0, 3):
                    self._v_panel(origin, axis, u, 2, v, paint, "left" if v == 0 else "right", 3)
            if u in (0, 13):
                for v in (1, 2):
                    self._v_panel(origin, axis, u, 1, v, paint, "rear" if u == 0 else "front", 7)
                    self._v_panel(origin, axis, u, 2, v, "gray_stained_glass", "rear" if u == 0 else "front", 5)
            elif u % 3 == 1:
                for v in (1, 2):
                    self._v_top(origin, axis, u, 2, v, "brown_wool", (4, 4, 4, 4))
        self._v_wheels(origin, axis, (2, 10), width=4)
        self.vehicle_log.append({"kind": "paz_bus", "origin": list(origin), "axis": axis, "paint": paint})
        self.features["vehicles_rebuilt"] += 1

    def build_car(self, origin: tuple[int, int, int], axis: str, length: int, paint: str, with_wheels: bool = True):
        """Oxidized Lada/Moskvich sedan wreck (width 3) — wheeled or stripped on axle stands."""
        self._v_pad(origin, axis, length, 3)
        for u in range(length):
            for v in range(3):
                self._v_top(origin, axis, u, 0, v, "gray_concrete", (7, 7, 7, 7), down=True)
                if u in (0, length - 1):
                    self._v_top(origin, axis, u, 1, v, paint, (5, 5, 12, 12) if u == 0 else (12, 12, 5, 5))
                elif u in (1, length - 2):
                    self._v_top(origin, axis, u, 1, v, paint, (12, 12, 12, 12))
                elif v in (0, 2):
                    if u in (2, length - 3):
                        self._v_panel(origin, axis, u, 1, v, paint, "left" if v == 0 else "right", 3)
                    else:
                        self._v_top(origin, axis, u, 1, v, paint, (6, 6, 6, 6))
                elif u in (2, length - 3):
                    self._v_panel(origin, axis, u, 1, v, "gray_stained_glass", "rear" if u == 2 else "front", 3)
                else:
                    self._v_top(origin, axis, u, 1, v, "gray_wool", (3, 3, 3, 3))
                if 2 <= u <= length - 3:
                    ds = (3, 8, 8, 3) if v == 0 else ((8, 3, 3, 8) if v == 2 else (8, 8, 8, 8))
                    self._v_top(origin, axis, u, 2, v, paint, ds)
        for u in (1, length - 2):
            for v in (0, 2):
                if with_wheels:
                    self._v_top(origin, axis, u, 0, v, "black_wool", (12, 12, 12, 12), down=True)
                else:
                    self._v_part(origin, axis, u, 0, v, "gray_wool")  # axle stands
        self.vehicle_log.append({"kind": "sedan" if with_wheels else "stripped_shell", "origin": list(origin), "axis": axis, "paint": paint})
        self.features["vehicles_rebuilt"] += 1

    def build_uaz(self, origin: tuple[int, int, int], axis: str):
        """Rusted Soviet UAZ-469 military utility jeep wreck (length 6, width 3)."""
        self._v_pad(origin, axis, 6, 3)
        paint = "cyan_terracotta"
        top = "brown_wool"
        for u in range(6):
            for v in range(3):
                self._v_top(origin, axis, u, 0, v, "gray_concrete", (7, 7, 7, 7), down=True)
                if u == 5:
                    # Sloped jeep hood & front grille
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
        y = YARD_Y + 1  # 63 (tires grounded on Y=62 solid concrete pads)
        # 1. KamAZ-4310 Canvas Cargo Truck (NW apron)
        self.build_truck((-3824, y, 2386), "x", "green_wool", "canvas")
        # 2. ZIL-130 Open Flatbed Truck (queued north of Hangar)
        self.build_truck((-3825, y, 2406), "x", "terracotta", "flatbed")
        # 3. KamAZ Decon Utility Kung Truck (north staging near washdown ramp)
        self.build_truck((-3774, y, 2376), "x", "cyan_terracotta", "kung")
        # 4. Armored BTR-70 8-Wheeled APC Hull (centerpiece south of central POI plaza)
        self.build_btr70((-3784, y, 2450), "x")
        # 5. Weathered PAZ/LAZ Soviet Bus Wreck (eastern apron landmark)
        self.build_bus((-3756, y, 2442), "z")
        # 6. Oxidized Lada / Zhiguli Sedan Wreck (north edge of central POI plaza)
        self.build_car((-3781, y, 2418), "x", 7, "terracotta", with_wheels=True)
        # 7. Stripped Moskvich Shell on Axle Stands (southern scrap row)
        self.build_car((-3772, y, 2472), "x", 7, "light_gray_concrete", with_wheels=False)
        # 8. Rusted UAZ-469 Military Jeep Wreck (east exit of decon ramp)
        self.build_uaz((-3750, y, 2423), "z")

    # ------------------------------------------------------------------
    # PHASE 5: PO-2 PERIMETER FENCE, 3 FLOODLIGHT MASTS & GROUNDED ZCRAFT PROPS
    # ------------------------------------------------------------------
    def _build_floodlight_mast(self, bx: int, bz: int, height: int = 12):
        """Tall weathered Soviet concrete-and-steel floodlight mast (ZERO vanilla light blocks!)."""
        if (bx, bz) not in self.final_y or (bx, bz) in self.struct_cols:
            return
        y0 = self.final_y[(bx, bz)]
        # Concrete foundation plinth
        self.put((bx, y0, bz), state("gray_wool"))
        self.put((bx, y0 + 1, bz), state("andesite"))
        for dy in range(2, 6):
            self.put((bx, y0 + dy, bz), state("andesite_wall", up="true", waterlogged="false"))
        for dy in range(6, height + 1):
            self.put((bx, y0 + dy, bz), state("iron_bars", waterlogged="false"))
        # Top dead floodlight rack (FramedBlocks thin black_concrete + gray_stained_glass, NO light!)
        top_y = y0 + height + 1
        for dx in (-1, 0, 1):
            self.emit_framed_part(bx + dx, top_y, bz, "up", (6, 6, 6, 6), "black_concrete" if dx == 0 else "gray_stained_glass")
        # Vertical armored power cable mounted flush along concrete base
        self.place_cable(bx + 1, y0 + 1, bz, axis="y", mount="wall_west")
        self.struct_cols.add((bx, bz))
        self.features["floodlight_masts"] += 1

    def _build_po2_fence_segment(self, x0: int, z0: int, axis: str, length: int, facing: str, broken_ends: bool = True):
        """Volumetric 3D Soviet PO-2 perimeter fence run using solid concrete curb at Y=62,
        `sovitwallbot` (Y=63), `sovitwalltop` (Y=64), alternating `brown_terracotta` concrete pillar posts
        with `sfz_tiesiwang` barbed wire on solid piers, and crumbled rubble end breaches.
        """
        for i in range(length):
            cx = x0 + (i if axis == "x" else 0)
            cz = z0 + (i if axis == "z" else 0)
            if is_motor_yard_protected(cx, cz) or (cx, cz) in self.struct_cols or (cx, cz) in self.road_cols:
                continue
            gy = YARD_Y
            # Solid full concrete footing at gy
            self.put((cx, gy, cz), state("gray_wool"))
            self.final_y[(cx, cz)] = gy
            self.struct_cols.add((cx, cz))

            if broken_ends and i == 0:
                # Crumbled concrete breach stub
                self.emit_framed_part(cx, gy + 1, cz, "up", (6, 6, 13, 13), "brown_terracotta")
                continue
            if broken_ends and i == length - 1:
                self.emit_framed_part(cx, gy + 1, cz, "up", (12, 12, 5, 5), "brown_terracotta")
                continue

            if i % 4 == 1:
                # Solid PO-2 concrete pier post topped with barbed wire (`sfz_tiesiwang` grounded on solid full block!)
                self.put((cx, gy + 1, cz), state("brown_terracotta"))
                self.put((cx, gy + 2, cz), state("brown_terracotta"))
                self.put((cx, gy + 3, cz), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
                self.prop_log.append({
                    "id": "sfz_tiesiwang",
                    "pos": [cx, gy + 3, cz],
                    "facing": facing,
                    "site": "po2_fence_wire",
                    "proxy_cells": 0,
                    "stacked_on_solid": True,
                })
                # Add proxy cell at dy=+1 for sfz_tiesiwang (shape has dy=0..1)
                self._add_prop_proxies("sfz_tiesiwang", (cx, gy + 3, cz), facing)
                self.features["zcraft_props_placed"] += 1
            else:
                # Volumetric ZCraft PO-2 wall panels (bot grounded on solid gray_wool at gy; top flush on bot)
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
        allow_in_hangar: bool = False,
    ) -> bool:
        """Place a verified ZCraft prop with full `collision_proxy` blocks/BEs and guaranteed
        solid full non-framed block at `py - 1` under EVERY base cell (0 floating props!).
        """
        assert pid in ALLOWED_ZCRAFT_IDS and pid not in FORBIDDEN_ZCRAFT_IDS, f"Unapproved ZCraft ID: {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Missing FULL collision shape in ZCraft cache: {sk}"
        shape = self.shapes[sk]
        rel_cells = {unpacked_position(k) for k in shape["shapes"]} | {(0, 0, 0)}

        if (x, z) not in self.final_y or is_motor_yard_protected(x, z):
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "anchor_not_editable"})
            return False

        base_cols = {(x + dx, z + dz) for dx, dy, dz in rel_cells if dy == 0}
        for c in base_cols:
            if c not in self.final_y or is_motor_yard_protected(*c):
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "base_out_of_bounds"})
                return False
            if c in self.road_cols:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "hits_road"})
                return False
            if c in self.struct_cols and not (allow_in_hangar and c in self.hangar_cols):
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "hits_structure"})
                return False

        ys = [self.final_y[c] for c in base_cols]
        if max(ys) - min(ys) > 1:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"steep_slope:{min(ys)}..{max(ys)}"})
            return False

        ground_y = max(ys)
        anchor_y = ground_y + 1
        anchor = (x, anchor_y, z)

        # Verify every 3D occupied cell (anchor + all collision_proxy cells) is free air/plant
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

        # Guarantee EVERY base column has a solid full non-framed block at ground_y (py - 1)
        for bx, bz in sorted(base_cols):
            if self.final_y[(bx, bz)] < ground_y:
                self.put((bx, ground_y - 1, bz), state("stone"))
            if not (allow_in_hangar and (bx, bz) in self.hangar_cols):
                self.put((bx, ground_y, bz), state(pad_mat))
            elif self.name((bx, ground_y, bz)) == FRAME or self.name((bx, ground_y, bz)) in AIR:
                self.put((bx, ground_y, bz), state(pad_mat))
            self.final_y[(bx, bz)] = ground_y
            self.struct_cols.add((bx, bz))

        # Place anchor + authentic collision_proxy BlockEntities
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
        allow_in_hangar: bool = False,
    ) -> bool:
        offsets = sorted(
            ((dx, dz) for dx in range(-search_r, search_r + 1) for dz in range(-search_r, search_r + 1)),
            key=lambda d: (d[0] * d[0] + d[1] * d[1], abs(d[0]), abs(d[1])),
        )
        saved_len = len(self.skipped_props)
        for dx, dz in offsets:
            del self.skipped_props[saved_len:]
            if self.place_zcraft_prop(
                pid, x + dx, z + dz, facing, pad_mat=pad_mat, site=site, allow_in_hangar=allow_in_hangar
            ):
                return True
        del self.skipped_props[saved_len:]
        self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"no_valid_slot_r{search_r}"})
        return False

    def build_perimeter_masts_and_props(self):
        # 1. 3 Soviet Industrial Floodlight Masts (vertical silhouettes matching concept art)
        self._build_floodlight_mast(-3827, 2373, height=12)
        self._build_floodlight_mast(-3744, 2374, height=13)
        self._build_floodlight_mast(-3743, 2483, height=12)

        # 2. Broken 3D Volumetric PO-2 Perimeter Fence Sections (north, east & south rims with tactical breaches!)
        # North perimeter (Z=2370): west of north haul road + east of north haul road with central breach
        self._build_po2_fence_segment(-3826, 2370, "x", 13, "north", broken_ends=True)
        self._build_po2_fence_segment(-3788, 2370, "x", 17, "north", broken_ends=True)
        self._build_po2_fence_segment(-3763, 2370, "x", 15, "north", broken_ends=True)
        # East perimeter (X=-3741): north & south segments separated by a wide eastern hillside breach
        self._build_po2_fence_segment(-3741, 2379, "z", 22, "east", broken_ends=True)
        self._build_po2_fence_segment(-3741, 2425, "z", 21, "east", broken_ends=True)
        self._build_po2_fence_segment(-3741, 2457, "z", 22, "east", broken_ends=True)
        # South perimeter (Z=2488): east of south haul road with a wide dramatic breach (like concept art foreground!)
        self._build_po2_fence_segment(-3790, 2488, "x", 15, "south", broken_ends=True)
        self._build_po2_fence_segment(-3766, 2488, "x", 18, "south", broken_ends=True)

        # 3. Grounded ZCraft Props (~66 rich industrial, workshop, decon & yard-clutter props; 0 skipped!)
        # (a) Hangar interior mechanic & maintenance zone (west wall & south bay; clear walkways & inspection pit!)
        hangar_props = [
            ("gong_zuo_tai_2", -3825, 2457, "east", "smooth_stone", "hangar_workshop"),
            ("wu_zi_xiang_3", -3824, 2461, "east", "smooth_stone", "hangar_workshop"),
            ("sfz_lantugongjutai", -3825, 2465, "east", "smooth_stone", "hangar_workshop"),
            ("sfz_duidiepeijianxiang", -3825, 2470, "east", "smooth_stone", "hangar_workshop"),
            ("sfz_peijianxiang", -3823, 2472, "north", "smooth_stone", "hangar_workshop"),
            ("sfz_gongjuxiang", -3822, 2456, "south", "smooth_stone", "hangar_workshop"),
            ("sfz_dianping", -3824, 2454, "east", "smooth_stone", "hangar_workshop"),
            ("sfz_youtong", -3810, 2472, "west", "smooth_stone", "hangar_east_bay"),
            ("sfz_fadianji", -3810, 2466, "west", "smooth_stone", "hangar_east_bay"),
            ("ti_zi_1", -3810, 2456, "west", "smooth_stone", "hangar_east_bay"),
            ("sfz_laji", -3823, 2458, "north", "smooth_stone", "hangar_clutter"),
            ("sfz_laji_3", -3824, 2468, "east", "smooth_stone", "hangar_clutter"),
            ("sfz_laji_4", -3812, 2469, "south", "smooth_stone", "hangar_clutter"),
            ("sfz_dishangsanluodezhuantou", -3818, 2445, "north", "stone", "hangar_collapse"),
            ("sfz_dishangsanluodezhuantou", -3816, 2448, "east", "stone", "hangar_collapse"),
            ("sfz_laji_5", -3821, 2442, "south", "stone", "hangar_collapse"),
        ]
        for pid, px, pz, facing, pad_mat, site in hangar_props:
            self.place_prop_near(pid, px, pz, facing, pad_mat=pad_mat, site=site, search_r=2, allow_in_hangar=True)

        # (b) Yard exterior clusters: Decon Ramp, Pump House, Hangar Apron, Vehicle Bays & Perimeter
        yard_props = [
            # --- Hangar exterior east repair apron & south portal ---
            ("conwallblocker_2", -3803, 2474, "east", "stone", "hangar_apron"),
            ("sfz_luntai_2", -3804, 2462, "north", "stone", "hangar_apron"),
            ("sfz_luntai_2", -3804, 2460, "east", "stone", "hangar_apron"),
            ("you_tong_1", -3805, 2454, "east", "stone", "hangar_apron"),
            ("sfz_dishangdeqiyoutong", -3804, 2456, "south", "stone", "hangar_apron"),
            ("sfz_diancangbandui", -3804, 2449, "east", "stone", "hangar_apron"),
            ("sfz_laji_3", -3805, 2465, "north", "stone", "hangar_apron"),
            ("sfz_dishangsanluodezhuantou", -3805, 2442, "west", "cobblestone", "hangar_breach"),

            # --- Decontamination & Washdown Ramp + Pump House + Cistern ---
            ("sfz_fushetong", -3758, 2413, "north", "smooth_stone", "decon_pump"),
            ("sfz_fushetong", -3758, 2415, "east", "smooth_stone", "decon_pump"),
            ("sfz_fushetonglan", -3757, 2417, "south", "smooth_stone", "decon_pump"),
            ("sfz_fushetong", -3766, 2401, "west", "smooth_stone", "decon_cistern"),
            ("sfz_csganranbiaozhi", -3770, 2402, "west", "stone", "decon_entry"),
            ("shui_xiang_1", -3752, 2414, "west", "smooth_stone", "decon_pump_interior"),
            ("dian_xiang_1", -3754, 2413, "south", "smooth_stone", "decon_pump_interior"),
            ("dian_xiang_2", -3748, 2414, "east", "stone", "decon_pump"),
            ("sfz_fadianji", -3753, 2396, "north", "stone", "decon_cistern"),
            ("qi_guan_1", -3748, 2397, "north", "stone", "decon_cistern"),
            ("sfz_gangguandui", -3746, 2418, "west", "stone", "decon_pipes"),
            ("sfz_laji_4", -3759, 2416, "north", "stone", "decon_pump"),
            ("sfz_lajidai", -3748, 2416, "west", "stone", "decon_pump"),

            # --- Rusted Shipping Containers (2 grounded authentic ZCraft containers at yard edges!) ---
            ("sfz_jizhuangx_1", -3821, 2483, "north", "stone", "sw_staging"),
            ("sfz_jizhuangx_2", -3746, 2466, "west", "stone", "se_staging"),

            # --- Tactical Yard Clusters: BTR-70, PAZ Bus, Trucks, Lada, Moskvich, UAZ ---
            # Around NW trucks (-3824, 2386) & (-3825, 2406)
            ("sfz_luntai_2", -3811, 2388, "north", "stone", "nw_trucks"),
            ("sfz_luntai_2", -3811, 2390, "east", "stone", "nw_trucks"),
            ("sfz_youtong", -3819, 2394, "south", "stone", "nw_trucks"),
            ("sfz_dishangdeqiyoutong", -3818, 2394, "west", "stone", "nw_trucks"),
            ("sfz_gongjuxiang", -3816, 2402, "north", "stone", "nw_trucks"),
            ("sfz_mubandui", -3823, 2398, "east", "stone", "nw_trucks"),
            ("sfz_laji_5", -3815, 2395, "south", "stone", "nw_trucks"),

            # North decon staging around KamAZ Kung (-3774, 2376)
            ("conwallblocker_2", -3784, 2381, "north", "stone", "north_gate"),
            ("sfz_shuiniguan", -3757, 2382, "east", "stone", "ne_yard"),
            ("sfz_gangjingdui", -3755, 2385, "north", "stone", "ne_yard"),
            ("sfz_luntai_2", -3760, 2378, "west", "stone", "ne_yard"),
            ("you_tong_1", -3750, 2384, "south", "stone", "ne_yard"),
            ("sfz_laji", -3761, 2381, "north", "stone", "ne_yard"),

            # Central / BTR-70 & PAZ Bus staging (leaving POI (-3777, 2431) wide open!)
            ("conwallblocker_2", -3765, 2441, "north", "stone", "central_cover"),
            ("sfz_luntai_2", -3785, 2457, "north", "stone", "btr_bay"),
            ("sfz_luntai_2", -3784, 2459, "east", "stone", "btr_bay"),
            ("sfz_dishangmeiqiguan", -3771, 2453, "west", "stone", "btr_bay"),
            ("sfz_peijianxiang", -3770, 2451, "north", "stone", "btr_bay"),
            ("sfz_laji_4", -3773, 2456, "south", "stone", "btr_bay"),
            ("sfz_youtong", -3750, 2457, "west", "stone", "bus_bay"),
            ("sfz_dianping", -3751, 2455, "north", "stone", "bus_bay"),
            ("sfz_shuipinglaji", -3759, 2448, "east", "stone", "bus_bay"),
            ("sfz_zawudui", -3747, 2439, "south", "stone", "east_bay"),

            # South scrap row & breach foreground (Z=2470..2486)
            ("lu_zhang_2", -3789, 2483, "north", "stone", "south_gate"),
            ("sfz_cstiesiwang", -3773, 2485, "north", "coarse_dirt", "south_breach"),
            ("sfz_luntai_2", -3782, 2483, "east", "coarse_dirt", "south_breach"),
            ("sfz_luntai_2", -3762, 2475, "north", "stone", "south_scrap"),
            ("wu_zi_xiang_1", -3762, 2480, "west", "stone", "south_scrap"),
            ("sfz_dishangsanluodemuban", -3775, 2477, "north", "stone", "south_scrap"),
            ("sfz_dishangsanluodezhuantou", -3770, 2487, "south", "coarse_dirt", "south_breach"),
            ("sfz_laji_3", -3764, 2472, "east", "stone", "south_scrap"),
            ("sfz_changcao", -3756, 2484, "north", "coarse_dirt", "south_edge"),
            ("sfz_changcao", -3745, 2477, "west", "coarse_dirt", "se_edge"),
        ]
        # Note: pump house interior cells (-3752, 2414) & (-3754, 2413) are inside struct_cols -> temporarily allow them
        pump_interior = {(-3752, 2414), (-3754, 2413)}
        for pc in pump_interior:
            self.struct_cols.discard(pc)

        for pid, px, pz, facing, pad_mat, site in yard_props:
            self.place_prop_near(pid, px, pz, facing, pad_mat=pad_mat, site=site, search_r=3)

        for pc in pump_interior:
            self.struct_cols.add(pc)

    def build_flora(self):
        """Sparse weeds, ferns & dry tufts sprouting organically along concrete seams, fence bases & embankments."""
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

            slope = self.cell_slope16.get((x, z), 0)
            if slope >= 5:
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
    # PHASE 6: STRICT SELF-AUDIT
    # ------------------------------------------------------------------
    def self_audit(self) -> dict:
        # 1. Strict BBOX, Motor Yard protection, forbidden blocks, wood & FramedBlocks checks
        forbidden_hits = []
        non_spruce_wood = []
        rot_split_bad = 0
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

        # 2. Verify ZERO legacy forbidden blocks remain ANYWHERE inside the yard (excluding Motor Yard)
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
                    elif n == FRAME:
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

        # 4. Every ZCraft prop MUST be grounded on a solid full block at py-1 (checked via shape_cache_v1!)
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
                if below in AIR | PLANTS or below == FRAME or below.startswith("zcraft_decorations:"):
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

        # 6. Verify svalka_poi_vehicles (-3777, 2431) central plaza is solid & cleanly accessible
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                floor_n = self.name((POI_X + dx, YARD_Y, POI_Z + dz))
                assert floor_n not in AIR | PLANTS, f"POI floor hole at {(POI_X + dx, YARD_Y, POI_Z + dz)}: {floor_n}"
                for py in range(YARD_Y + 1, YARD_Y + 5):
                    air_n = self.name((POI_X + dx, py, POI_Z + dz))
                    assert air_n in AIR, f"POI plaza obstructed at {(POI_X + dx, py, POI_Z + dz)}: {air_n}"

        return {
            "forbidden_blocks_written": 0,
            "forbidden_blocks_remaining": 0,
            "non_spruce_wood": 0,
            "rot_split_line_nonzero": 0,
            "stacked_soil_framed_cols": 0,
            "floating_zcraft_props": 0,
            "floating_bunker_cables": 0,
            "motor_yard_untouched": True,
            "poi_plaza_clear": True,
        }

    def build(self) -> dict:
        self.build_terrain_and_cleanup()
        self.build_servicing_hangar()
        self.build_decon_ramp_and_pump_station()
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
        plan = EastVehicleYardPlan(view)
        audit = plan.build()

        # Omit no-op edits so journal is exact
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
            "site_id": "svalka_east_vehicle_yard",
            "poi": [POI_X, YARD_Y + 1, POI_Z],
            "bbox": [X0, X1, Z0, Z1],
            "applied": False,
            "game_tested": False,
            "cells_changed": len(journal),
            "framed_bes": sum(1 for be in plan.bes.values() if get(be, "id", "").startswith("framedblocks:")),
            "geometry_chunks": len(geometry),
            "lighting_halo_chunks": len(halo - geometry),
            "vehicles_rebuilt": len(plan.vehicle_log),
            "vehicles": plan.vehicle_log,
            "features": dict(plan.features),
            "props_placed": len(plan.prop_log),
            "yard_and_hangar_props": sum(1 for p in plan.prop_log if p.get("site") != "po2_fence_wire"),
            "fence_wire_props": sum(1 for p in plan.prop_log if p.get("site") == "po2_fence_wire"),
            "props_skipped": len(plan.skipped_props),
            "skipped_details": plan.skipped_props,
            "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            "audit": audit,
        }

        backups_dir.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="svalka-east-yard-stage-", dir=backups_dir) as folder:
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
            backup = backups_dir / ("svalka-east-vehicle-yard-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                    fd, tmp_name = tempfile.mkstemp(prefix=".sevy-", suffix=".tmp", dir=p.parent)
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
