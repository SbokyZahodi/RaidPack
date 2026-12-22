"""Complete authorial overhaul of the Svalka "Big Carousel" arch-anomaly (`svalka_carousel_dense`).

Transforms the flat legacy Vehicle Cemetery clearing (X -4385..-4185, Z 2465..2600) into a
cinematic S.T.A.L.K.E.R.-style industrial gravitational maelstrom while strictly preserving all
26 rebuilt FramedBlocks vehicles and all 8 existing ZCraft ground-clutter props:

  1. Strict Vehicle & Prop Protection:
     - Auto-detects all 956 columns of the 26 rebuilt FramedBlocks vehicles (plus the 13 cargo
       crates inside the flatbed truck) and all 8 existing ZCraft props (`sfz_laji*`).
     - Locks vehicle cells & BlockEntities 100% untouched; locks a 2-block terrain-elevation halo
       around every vehicle so every tire retains its exact solid ground support.
     - Cleans legacy artifacts (`soul_sand`, `nether_brick_*`, outdoor `emerald_block`, legacy
       oak trees inside the polygon, and the obsolete southern nether-brick/wool shed).
  2. Seamless Single-Layer FramedBlocks Terrain (`rot_split_line=0`):
     - Deep asymmetric central gravitational eye ("The Eye") at (-4279, 2533) descending -5.4m
       into cracked dark andesite/obsidian stress veins, framed by torn uplifted ramparts and
       3 wide bolt-throwable access gullies between the parked vehicle rows.
     - Secondary satellite vortex pit at (-4268, 2569) (-3.1m) linked by a curved drag trench.
     - NE hillside landslide gouge at (-4246, 2520) (-1.9m) where the vortex bites into the ridge.
     - Clockwise spiral drag scars & cracked wet Soviet asphalt/concrete between vehicle bays,
       watertightly stitched to both the 2-block vehicle halos and the surrounding smoothed terrain.
  3. Colossal Ascending Levitation Spiral (+6..+24m, Y=74..92) above (-4279, 2533):
     - Lower tier: root-bound earth/granite chunks, broken PO-2 concrete fence slabs with rebar,
       and a detached FramedBlocks truck tire hovering in mid-air.
     - Mid tier: a sculpted, tilted, torn-in-half FramedBlocks Soviet truck cab & chassis (+12m)
       with drooping `raidpack:bunker_cable` wiring, an entire uprooted dead spruce tree
       (`minecraft:spruce_wood`, bark on all 6 faces), and a tilted shattered PO-2 slab.
     - Crown tier: a flipped rusted Soviet sedan shell (+19m, FramedBlocks) and shattered PO-2 /
       rock fragments crowning the vortex, plus a smaller satellite debris arc over (-4268, 2569).
  4. Industrial Perimeter Landmarks:
     - 3 inward-leaning Soviet concrete-and-steel floodlight masts with `raidpack:bunker_cable`
       (ZERO `minecraft:chain`, ZERO vanilla light emitters).
     - 4 tilted/snapped PO-2 concrete perimeter fence sections, 7 monolithic FramedBlocks granite
       boulders, 11 wind-bent dead spruce snags & 4 fallen trunks (100% `minecraft:spruce_wood`).
  5. Safe Southern Stalker Observation Camp (-4290, 2582):
     - Elevated southern rim vantage overlooking both pits and the levitation spiral, outfitted
       with verified atlas ZCraft props (`conwallblocker_2`, `sfz_micaizhangpeng`, `sfz_gouhuo`,
       `sfz_heisebeibao`, `sfz_gongjuxiang`, `sfz_youtong`, `sfz_cstiesiwang`, etc.) placed with
       full `zcraft_decorations:collision_proxy` blocks & BlockEntities and solid full-block pads.

Dry-run by default; `--apply` writes transactionally with exclusive `session.lock`, staging in a
temporary directory, SHA-256 backups, NBT round-trip & read-back verification, refreshed MCA chunk
timestamps, cleared Heightmaps/light (`isLightOn=0`), and unchanged-world + protected-template
SHA-256 verification. Does NOT edit `raidpack_zones.json`.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import random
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

# Canonical 21-vertex polygon for `svalka_carousel_dense`
ZONE_POLY: list[tuple[int, int]] = [
    (-4353, 2479), (-4321, 2479), (-4317, 2493), (-4296, 2495), (-4277, 2504),
    (-4251, 2511), (-4231, 2523), (-4212, 2535), (-4200, 2553), (-4199, 2572),
    (-4206, 2581), (-4224, 2584), (-4252, 2583), (-4280, 2579), (-4304, 2572),
    (-4321, 2560), (-4352, 2556), (-4352, 2540), (-4369, 2528), (-4367, 2518),
    (-4356, 2512),
]

# Allowed work BBOX (inclusive)
X0, X1 = -4385, -4185
Z0, Z1 = 2465, 2600
Y_MIN, Y_MAX = 54, 112

# Primary gravitational eye, secondary southern pit, and NE landslide gouge
CX, CZ = -4279.0, 2533.0
CX2, CZ2 = -4268.0, 2569.0
CX3, CZ3 = -4246.0, 2520.0

# Southern elevated stalker observation camp center
CAMP_X, CAMP_Z = -4290, 2582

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

LEGACY_ARTIFACTS = {
    "minecraft:soul_sand",
    "minecraft:nether_brick_fence",
    "minecraft:nether_brick_slab",
    "minecraft:nether_brick_stairs",
    "minecraft:nether_bricks",
    "minecraft:emerald_block",
}

# Strict ban list enforced on every written block AND every FramedBlocks camo
FORBIDDEN_BLOCKS = {
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
    "minecraft:coal_block",
    "minecraft:barrel",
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
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:emerald_block",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:chain",
    "minecraft:moss_block",
}

# Verified ZCraft palette IDs (cross-checked against zcraft-catalog.md, ZCraft JAR models & FULL collision cache)
ALLOWED_ZCRAFT_IDS = {
    "conwallblocker_2",
    "lu_zhang_2",
    "sfz_tieluzhang",
    "sfz_cslupai_2",
    "sfz_cslupai_3",
    "sfz_cstiesiwang",
    "sfz_lantiepiweilan",
    "sfz_shuiniguan",
    "sfz_gangjingdui",
    "sfz_gangguandui",
    "sfz_shizuandui",
    "sfz_youtong",
    "you_tong_1",
    "sfz_dishangdeqiyoutong",
    "sfz_dishangmeiqiguan",
    "sfz_dianping",
    "sfz_luntai_2",
    "sfz_micaizhangpeng",
    "wu_zi_xiang_1",
    "sfz_gongjuxiang",
    "sfz_duidiepeijianxiang",
    "sfz_peijianxiang",
    "sfz_mutouxiangzi",
    "sfz_mubandui",
    "sfz_diancangbandui",
    "sfz_gouhuo",
    "sfz_heisebeibao",
    "sfz_dishangguantou_1",
    "sfz_dishangsanluodezhuantou",
    "sfz_dishangsanluodemuban",
    "sfz_zawudui",
    "sfz_laji",
    "sfz_laji_3",
    "sfz_laji_4",
    "sfz_laji_5",
    "sfz_lajidai",
    "sfz_shuipinglaji",
    "sfz_xiao_sha_qiang",
    "sfz_changcao",
}

FACE_TO_INT = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
CORNERS = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE for face="up"


def point_in_poly(x: float, z: float, poly: list[tuple[int, int]] = ZONE_POLY) -> bool:
    inside = False
    n = len(poly)
    j = n - 1
    for i in range(n):
        xi, zi = poly[i]
        xj, zj = poly[j]
        if ((zi > z) != (zj > z)) and (x < (xj - xi) * (z - zi) / (zj - zi + 1e-12) + xi):
            inside = not inside
        j = i
    return inside


def dist_to_poly_edge(x: float, z: float, poly: list[tuple[int, int]] = ZONE_POLY) -> float:
    best = 1e9
    n = len(poly)
    for i in range(n):
        ax, az = poly[i]
        bx, bz = poly[(i + 1) % n]
        dx, dz = bx - ax, bz - az
        l2 = dx * dx + dz * dz
        t = 0.0 if l2 < 1e-9 else max(0.0, min(1.0, ((x - ax) * dx + (z - az) * dz) / l2))
        px, pz = ax + t * dx, az + t * dz
        d = math.hypot(x - px, z - pz)
        if d < best:
            best = d
    return best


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


class SvalkaCarouselPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []

        # ZCraft FULL collision shapes cache (for authentic collision_proxy placement)
        self.shapes = OfficePlan(view).shapes

        # Protection & survey maps
        self.be_template = self._find_be_template()
        self.vehicle_core_cols: set[tuple[int, int]] = set()
        self.vehicle_min_y: dict[tuple[int, int], int] = {}
        self.vehicle_cells: set[tuple[int, int, int]] = set()
        self.existing_zcraft_cols: set[tuple[int, int]] = set()
        self.existing_zcraft_cells: set[tuple[int, int, int]] = set()
        self.vehicle_halo_cols: set[tuple[int, int]] = set()
        self.outer_tree_cols: set[tuple[int, int]] = set()
        self.outer_tree_protected: set[tuple[int, int]] = set()
        self.other_protected_cols: set[tuple[int, int]] = set()

        # Terrain tracking
        self.base_y: dict[tuple[int, int], int] = {}
        self.base_h16: dict[tuple[int, int], list[int]] = {}  # per-cell 4 corner heights in 1/16
        self.editable: set[tuple[int, int]] = set()
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_h16: dict[tuple[int, int], float] = {}
        self.struct_cols: set[tuple[int, int]] = set()
        self.vortex_air_cols: set[tuple[int, int]] = set()

        self._scan_existing()

    def _find_be_template(self) -> dict:
        for x in range(X0, X1 + 1, 2):
            for z in range(Z0, Z1 + 1, 2):
                self.view.root(x, z)
                for y in range(66, 86):
                    if get(self.view.block((x, y, z)), "Name") == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(be, "id", "") == FRAME:
                            tmpl = copy.deepcopy(be)
                            tmpl["rot_split_line"] = (1, 0)
                            return tmpl
        raise RuntimeError("Could not find framed_collapsible_block BlockEntity template in BBOX")

    def _scan_existing(self):
        # Pass 1: Detect all 26 rebuilt FramedBlocks vehicles, 8 existing ZCraft props,
        # outer living trees, and non-framed BlockEntities across BBOX + 3-block border.
        for x in range(X0 - 3, X1 + 4):
            for z in range(Z0 - 3, Z1 + 4):
                self.view.root(x, z)
                in_p = point_in_poly(x + 0.5, z + 0.5)
                has_leaves = False
                for y in range(64, 102):
                    pos = (x, y, z)
                    b = self.view.block(pos)
                    n = get(b, "Name")
                    if n in AIR:
                        continue
                    if n.startswith("zcraft_decorations:"):
                        self.existing_zcraft_cols.add((x, z))
                        self.existing_zcraft_cells.add(pos)
                    if n.endswith("_leaves"):
                        has_leaves = True
                    be = self.view.entities.get(pos)
                    if be is not None:
                        bid = get(be, "id", "")
                        if bid.startswith("framedblocks:"):
                            camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                            if camo not in SOIL_BLOCKS and camo != "":
                                self.vehicle_core_cols.add((x, z))
                                prev = self.vehicle_min_y.get((x, z), 999)
                                if y < prev:
                                    self.vehicle_min_y[(x, z)] = y
                        elif not bid.startswith("zcraft_decorations:"):
                            self.other_protected_cols.add((x, z))

                # Protect living trees outside the anomaly polygon (legacy oaks inside polygon are cleared)
                if has_leaves and not in_p:
                    self.outer_tree_cols.add((x, z))

        # Record EVERY non-air cell belonging to the 26 rebuilt vehicles (including the 13 cargo crates
        # inside the flatbed truck!) for strict zero-edit assertion.
        for x, z in self.vehicle_core_cols:
            miny = self.vehicle_min_y[(x, z)]
            for y in range(miny, 82):
                pos = (x, y, z)
                n = get(self.view.block(pos), "Name")
                if n not in AIR:
                    self.vehicle_cells.add(pos)
            # Also record the direct wheel-support block at miny-1? Wait: we only allow replacing
            # soul_sand -> coarse_dirt below miny, NEVER changing elevation or non-soil support!

        # 2-block halo around every vehicle column and every existing ZCraft prop column
        for x, z in self.vehicle_core_cols | self.existing_zcraft_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        q = (x + dx, z + dz)
                        if q not in self.vehicle_core_cols and q not in self.existing_zcraft_cols:
                            self.vehicle_halo_cols.add(q)

        # 2-block margin around living trees outside the polygon
        for x, z in self.outer_tree_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        self.outer_tree_protected.add((x + dx, z + dz))

        # Pass 2: Record baseline ground height & exact FramedBlocks corner heights across BBOX + 2
        ignore_surf = (
            AIR
            | PLANTS
            | LEGACY_ARTIFACTS - {"minecraft:soul_sand"}
            | {
                "minecraft:oak_log",
                "minecraft:birch_log",
                "minecraft:spruce_log",
                "minecraft:spruce_wood",
                "minecraft:light_blue_wool",
                "minecraft:gray_wool",
                "minecraft:brown_wool",
                "minecraft:green_wool",
                "minecraft:black_wool",
                "minecraft:light_gray_wool",
                "minecraft:cyan_wool",
            }
        )
        for x in range(X0 - 2, X1 + 3):
            for z in range(Z0 - 2, Z1 + 3):
                gy = 68
                ch = [16 * 69] * 4
                for y in range(94, 60, -1):
                    b = self.view.block((x, y, z))
                    n = get(b, "Name")
                    if n in ignore_surf or n.endswith("_leaves") or n.startswith("zcraft_decorations:"):
                        continue
                    if n == FRAME:
                        be = self.view.entities.get((x, y, z), {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo not in SOIL_BLOCKS and camo != "":
                            continue
                        gy = y
                        if get(be, "face", 1) == 1 and "offsets" in be:
                            off = get(be, "offsets", 0)
                            ch = [16 * (y + 1) - ((off >> (5 * ci)) & 31) for ci in range(4)]
                        else:
                            ch = [16 * (y + 1)] * 4
                        break
                    if n in SOIL_BLOCKS or n in ("minecraft:stone", "minecraft:andesite", "minecraft:cobblestone"):
                        gy = y
                        ch = [16 * (y + 1)] * 4
                        break
                self.base_y[(x, z)] = gy
                self.base_h16[(x, z)] = ch

        self.features["vehicles_detected_cols"] = len(self.vehicle_core_cols)
        self.features["vehicles_protected_cells"] = len(self.vehicle_cells)
        self.features["existing_zcraft_protected"] = len(self.existing_zcraft_cells)

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None, *, allow_air_above_halo: bool = False):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Out of BBOX: {pos}"
        assert Y_MIN <= y <= Y_MAX, f"Y out of bounds: {pos}"
        assert pos not in self.vehicle_cells, f"Attempted to modify protected vehicle cell: {pos}"
        assert pos not in self.existing_zcraft_cells, f"Attempted to modify existing ZCraft prop: {pos}"
        assert (x, z) not in self.other_protected_cols, f"Attempted to modify protected BE column: {pos}"
        assert (x, z) not in self.outer_tree_cols, f"Attempted to modify outer living tree: {pos}"

        if not allow_air_above_halo and (x, z) in self.vehicle_core_cols:
            assert y < self.vehicle_min_y[(x, z)], f"Cannot edit inside/above vehicle core at {pos}"

        new_n = get(block, "Name")
        assert new_n not in FORBIDDEN_BLOCKS, f"Forbidden block {new_n} at {pos}"
        assert not (new_n.startswith("minecraft:") and "sign" in new_n), f"Vanilla sign banned: {new_n}"
        if new_n == FRAME and entity is not None:
            camo_n = get(get(get(entity, "camo", {}), "state", {}), "Name", "")
            assert camo_n not in FORBIDDEN_BLOCKS, f"Forbidden FramedBlocks camo {camo_n} at {pos}"

        orig = self.view.block(pos)
        orig_n = get(orig, "Name")
        assert not orig_n.startswith("raidpack:") and not orig_n.startswith("examplemod:"), f"Mod block protected: {pos}"
        old_be = self.view.entities.get(pos)
        if old_be is not None:
            bid = get(old_be, "id", "")
            assert bid == FRAME, f"Protected BlockEntity {bid} at {pos}"
            old_camo = get(get(get(old_be, "camo", {}), "state", {}), "Name", "")
            assert old_camo in SOIL_BLOCKS or old_camo == "", f"Refusing to overwrite non-soil FramedBlock ({old_camo}) at {pos}"

        if orig == block and old_be == entity:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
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

    def emit_framed_part(self, x: int, y: int, z: int, face: str, depths: tuple[int, int, int, int], camo_mat: str, **camo_props):
        """Place a sculpted FramedBlocks collapsible block with any face orientation (for floating wrecks/slabs)."""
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

    # ------------------------------------------------------------------
    # PHASE 1: LEGACY CLEANUP + SINGLE-LAYER FRAMEDBLOCKS TERRAIN
    # ------------------------------------------------------------------
    def _terrain_delta(self, vx: float, vz: float) -> float:
        """Continuous target height offset (in blocks relative to natural base) for the gravitational craters & scars."""
        # 1. Primary central gravitational crater ("The Eye") at (-4279, 2533)
        dx1, dz1 = (vx - CX) / 15.5, (vz - CZ) / 14.5
        ang1 = math.atan2(dz1, dx1)
        warp1 = 1.0 + 0.12 * math.cos(2.0 * ang1 + 0.4) + 0.08 * math.sin(3.0 * ang1 - 0.8)
        r1 = math.hypot(dx1, dz1) / max(warp1, 0.72)

        eye1 = -5.4 * math.exp(-((r1 / 0.52) ** 2.3))

        # Three torn ramparts around r1 ~ 0.82 separated by 3 wide bolt-throwable gullies
        # Gullies: South (+1.48 toward pit2/camp), West (-3.05), NE (-0.65)
        gully_cut = 1.0
        for ga in (1.48, -3.05, -0.65):
            da = math.atan2(math.sin(ang1 - ga), math.cos(ang1 - ga))
            gully_cut *= 1.0 - 0.86 * math.exp(-((da / 0.42) ** 2))
        rampart1 = 2.4 * math.exp(-(((r1 - 0.82) / 0.24) ** 2)) * gully_cut

        # 2. Secondary satellite pit at (-4268, 2569) (-3.1m) + curved connecting drag trench
        dx2, dz2 = (vx - CX2) / 11.5, (vz - CZ2) / 9.5
        ang2 = math.atan2(dz2, dx2)
        warp2 = 1.0 + 0.11 * math.cos(2.0 * ang2 - 0.5)
        r2 = math.hypot(dx2, dz2) / max(warp2, 0.75)
        pit2 = -3.1 * math.exp(-((r2 / 0.56) ** 2.2))
        rim2 = 1.45 * math.exp(-(((r2 - 0.88) / 0.25) ** 2)) * (0.7 + 0.3 * math.sin(ang2 + 0.6))

        # 3. NE hillside gravitational gouge at (-4246, 2520)
        r3 = math.hypot((vx - CX3) / 9.5, (vz - CZ3) / 8.5)
        gouge3 = -1.9 * math.exp(-((r3 / 0.65) ** 2.2))

        # 4. Wide clockwise spiral drag scars rippling across the cemetery floor
        d_global = math.hypot((vx - CX) / 62.0, (vz - CZ) / 46.0)
        ang_g = math.atan2(vz - CZ, vx - CX)
        spiral_wave = 0.5 + 0.5 * math.cos(4.0 * ang_g + 9.0 * d_global + 0.4)
        spiral_fade = math.exp(-(((d_global - 0.55) / 0.42) ** 2))
        scars = -0.58 * spiral_wave * spiral_fade

        # 5. Subtle organic micro-undulation
        micro = 0.42 * (fbm(vx * 1.15, vz * 1.15, 73) - 0.5) * max(0.0, 1.0 - d_global)

        # Fade gently near polygon edge so transitions stay silky
        in_p = point_in_poly(vx, vz)
        de = dist_to_poly_edge(vx, vz)
        edge_w = min(1.0, de / 7.5) if in_p else 0.0

        return (eye1 + rampart1 + pit2 + rim2 + gouge3 + scars + micro) * edge_w

    def build_terrain_and_cleanup(self):
        # 1. Clean soul_sand AND eliminate 1x1 checkerboard gravel/sand/grass patches directly underneath
        #    the 26 vehicles & 8 existing ZCraft props (strictly below them, preserving exact Y elevation!)
        checker_mats = {"minecraft:soul_sand", "minecraft:gravel", "minecraft:sand", "minecraft:grass_block"}
        for x, z in sorted(self.vehicle_core_cols):
            miny = self.vehicle_min_y[(x, z)]
            n_patch = fbm(x * 0.14, z * 0.14, 211)
            de = dist_to_poly_edge(x + 0.5, z + 0.5)
            for y in range(63, miny):
                orig_n = get(self.view.block((x, y, z)), "Name")
                if orig_n == "minecraft:soul_sand" or (orig_n in checker_mats and y == miny - 1 and de > 2.0):
                    mat = "coarse_dirt" if n_patch < 0.56 else "podzol"
                    self.put((x, y, z), state(mat))
                    self.features["vehicle_under_soul_sand_cleaned"] += 1
        for x, z in sorted(self.existing_zcraft_cols):
            z_miny = min(y for (px, y, pz) in self.existing_zcraft_cells if px == x and pz == z)
            for y in range(63, z_miny):
                orig_n = get(self.view.block((x, y, z)), "Name")
                if orig_n in ("minecraft:soul_sand", "minecraft:gravel", "minecraft:sand"):
                    self.put((x, y, z), state("coarse_dirt"))
                    self.features["vehicle_under_soul_sand_cleaned"] += 1

        # 2. Clean legacy artifacts in the 2-block vehicle/ZCraft halo WITHOUT altering terrain elevation
        #    and unify surface soil into smooth macro patches (eliminates 1x1 gray gravel & grass checkerboard!)
        for x, z in sorted(self.vehicle_halo_cols):
            if not (X0 <= x <= X1 and Z0 <= z <= Z1):
                continue
            if (x, z) in self.outer_tree_cols or (x, z) in self.other_protected_cols:
                continue
            gy = self.base_y.get((x, z), 68)
            n_patch = fbm(x * 0.14, z * 0.14, 211)
            de = dist_to_poly_edge(x + 0.5, z + 0.5)
            in_p = point_in_poly(x + 0.5, z + 0.5)
            # Remove legacy nether_brick_* & outdoor emerald_block above ground inside halo
            for y in range(gy, 85):
                n = get(self.view.block((x, y, z)), "Name")
                if n in (
                    "minecraft:nether_brick_fence",
                    "minecraft:nether_brick_slab",
                    "minecraft:nether_brick_stairs",
                    "minecraft:nether_bricks",
                    "minecraft:emerald_block",
                ):
                    self.put((x, y, z), state("air"))
                    self.features["halo_legacy_removed"] += 1
            # Replace soul_sand & 1x1 checkerboard gravel/sand/grass inside halo at identical Y
            for y in range(63, gy + 2):
                orig_n = get(self.view.block((x, y, z)), "Name")
                if orig_n == "minecraft:soul_sand":
                    mat = "coarse_dirt" if n_patch < 0.56 else "podzol"
                    self.put((x, y, z), state(mat))
                    self.features["halo_soul_sand_cleaned"] += 1
                elif orig_n in ("minecraft:gravel", "minecraft:sand") and y == gy:
                    mat = "coarse_dirt" if n_patch < 0.56 else "podzol"
                    self.put((x, y, z), state(mat))
                    self.features["halo_checkerboard_smoothed"] += 1
                elif orig_n == "minecraft:grass_block" and y == gy and in_p and de > 4.0:
                    mat = "coarse_dirt" if n_patch < 0.56 else "podzol"
                    self.put((x, y, z), state(mat))
                    self.features["halo_checkerboard_smoothed"] += 1

        # 3. Determine editable terrain footprint (polygon interior + 3m soft rim + southern camp + legacy shed)
        for x in range(X0 + 2, X1 - 1):
            for z in range(Z0 + 2, Z1 - 1):
                if (
                    (x, z) in self.vehicle_core_cols
                    or (x, z) in self.vehicle_halo_cols
                    or (x, z) in self.existing_zcraft_cols
                    or (x, z) in self.outer_tree_protected
                    or (x, z) in self.other_protected_cols
                ):
                    continue
                in_p = point_in_poly(x + 0.5, z + 0.5)
                in_camp = math.hypot((x - CAMP_X) / 8.5, (z - CAMP_Z) / 5.5) <= 1.05
                in_old_shed = (-4263 <= x <= -4256 and 2582 <= z <= 2588)
                near_rim = (not in_p) and dist_to_poly_edge(x + 0.5, z + 0.5) <= 3.5
                if in_p or in_camp or in_old_shed or near_rim:
                    self.editable.add((x, z))

        # 4. Also clean any stray legacy nether_brick/soul_sand outside editable inside BBOX
        for x in range(X0 + 1, X1):
            for z in range(Z0 + 1, Z1):
                if (
                    (x, z) in self.editable
                    or (x, z) in self.vehicle_core_cols
                    or (x, z) in self.vehicle_halo_cols
                    or (x, z) in self.existing_zcraft_cols
                    or (x, z) in self.outer_tree_cols
                    or (x, z) in self.other_protected_cols
                ):
                    continue
                for y in range(66, 86):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n in (
                        "minecraft:nether_brick_fence",
                        "minecraft:nether_brick_slab",
                        "minecraft:nether_brick_stairs",
                        "minecraft:nether_bricks",
                    ):
                        self.put((x, y, z), state("air"))
                        self.features["outer_nether_cleaned"] += 1
                    elif n == "minecraft:soul_sand":
                        self.put((x, y, z), state("coarse_dirt"))
                        self.features["outer_soul_sand_cleaned"] += 1

        # 5. Clear all old surface/above-ground clutter inside editable footprint (soul_sand, nether_brick,
        #    emerald_block, legacy oak trees, obsolete shed wool, old grass/flowers)
        for x, z in self.editable:
            gy = self.base_y.get((x, z), 68)
            for y in range(min(gy - 1, 61), 98):
                n = self.name((x, y, z))
                if n != "minecraft:air":
                    # Only clear above y=58; subterranean bedrock/stone stays intact
                    if y >= 59:
                        self.put((x, y, z), state("air"))

        # 6. Build shared-vertex 1/16 heightfield anchored seamlessly to ALL non-editable neighbors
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
                        vals.append(float(16 * (self.base_y.get((cx_i, cz_i), 68) + 1)))
            return sum(vals) / len(vals) if vals else 16.0 * 69.0

        def local_base_h16(vx: int, vz: int) -> float:
            vals = []
            for ci, (cdx, cdz) in enumerate(CORNERS):
                ch = self.base_h16.get((vx - cdx, vz - cdz))
                if ch is not None:
                    vals.append(float(ch[ci]))
            return sum(vals) / len(vals) if vals else 16.0 * 69.0

        v_fixed: dict[tuple[int, int], float] = {}
        v_target: dict[tuple[int, int], float] = {}

        # Camp plateau target height: match natural ridge height around (-4290, 2582)
        camp_base_y = self.base_y.get((CAMP_X, CAMP_Z), 71)
        camp_h16 = float(16 * (camp_base_y + 1))

        for vx, vz in verts:
            touches_outer = any((vx - cdx, vz - cdz) not in self.editable for cdx, cdz in CORNERS)
            if touches_outer:
                h = outer_vertex_h16(vx, vz)
                v_fixed[(vx, vz)] = h
                v_target[(vx, vz)] = h
            else:
                base_h = local_base_h16(vx, vz)
                delta_h = 16.0 * self._terrain_delta(float(vx), float(vz))
                h = base_h + delta_h
                # Smoothly level the southern hunter camp pad so every tent/barrier sits flush
                dc = math.hypot((vx - (CAMP_X + 0.5)) / 5.5, (vz - (CAMP_Z + 0.5)) / 3.8)
                if dc < 1.15:
                    w_camp = 1.0 if dc < 0.65 else 0.5 * (1.0 + math.cos(math.pi * (dc - 0.65) / 0.50))
                    h = (1.0 - w_camp) * h + w_camp * camp_h16
                v_target[(vx, vz)] = h

        # Relax near fixed boundaries (vehicle halos, outer trees, BBOX seam) for silky zero-step blend
        free_v = sorted(v for v in v_target if v not in v_fixed)
        near_fixed_set = {
            (vx, vz)
            for vx, vz in free_v
            if any((vx + dx, vz + dz) in v_fixed for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2))
        }
        for _ in range(16):
            nxt = dict(v_target)
            for vx, vz in near_fixed_set:
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in (
                    (1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                    (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0),
                ):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        s_num += w * v_target[nv]
                        s_den += w
                nxt[(vx, vz)] = 0.62 * (s_num / max(s_den, 1e-6)) + 0.38 * v_target[(vx, vz)]
            v_target = nxt

        # Global gentle Laplacian smooth (eliminates voxel choppiness across craters & scars)
        for _ in range(10):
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
                nxt[(vx, vz)] = 0.42 * (s_num / max(s_den, 1e-6)) + 0.58 * v_target[(vx, vz)]
            v_target = nxt

        # Clamp max edge jump <= 8/16 everywhere -> guarantees strictly single-layer watertight slopes!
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

        # 7. Compute cohesive macro-scale post-Soviet geology (NO 1x1 salt-and-pepper confetti!)
        raw_mat: dict[tuple[int, int], str] = {}
        cell_geom: dict[tuple[int, int], tuple[int, list[int], float]] = {}
        for x, z in sorted(self.editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in CORNERS]
            hi_h, lo_h = max(hs), min(hs)
            top_y = (hi_h - 1) // 16
            if lo_h < 16 * top_y:
                err_up = sum(max(0, 16 * top_y - h) for h in hs)
                err_dn = sum(max(0, h - 16 * top_y) for h in hs)
                if err_dn < err_up and top_y > 60:
                    top_y -= 1
                    hs = [min(16 * (top_y + 1), max(16 * top_y, h)) for h in hs]
                else:
                    hs = [max(16 * top_y, min(16 * (top_y + 1), h)) for h in hs]
            offsets = [16 * (top_y + 1) - h for h in hs]
            if all(o == 16 for o in offsets):
                top_y -= 1
                offsets = [0, 0, 0, 0]
            avg_y = sum(hs) / (4.0 * 16.0) - 1.0
            cell_geom[(x, z)] = (top_y, offsets, avg_y)

            r1 = math.hypot((x - CX) / 16.0, (z - CZ) / 15.0)
            r2 = math.hypot((x - CX2) / 11.5, (z - CZ2) / 9.5)
            r3 = math.hypot((x - CX3) / 10.0, (z - CZ3) / 9.0)
            ang1 = math.atan2(z - CZ, x - CX)
            d_g = math.hypot((x - CX) / 62.0, (z - CZ) / 46.0)
            spiral_val = 0.5 + 0.5 * math.cos(4.0 * ang1 + 9.0 * d_g + 0.4)
            slope_16 = max(hs) - min(hs)
            n_macro = fbm(x * 0.36, z * 0.36, 109)
            n_band = fbm(x * 0.22, z * 0.22, 313)

            # 3 dark branching gravitational fracture veins radiating from Eye center
            vein_hit = False
            if r1 < 0.72:
                for va in (0.35, 2.45, -1.65):
                    da = math.atan2(math.sin(ang1 - va - 1.5 * r1), math.cos(ang1 - va - 1.5 * r1))
                    if abs(da) * max(r1, 0.08) < 0.048:
                        vein_hit = True
                        break

            in_p = point_in_poly(x + 0.5, z + 0.5)
            de = dist_to_poly_edge(x + 0.5, z + 0.5)
            dc_camp = math.hypot((x - CAMP_X) / 5.2, (z - CAMP_Z) / 3.4)
            # Organic warped edge distance (breaks straight voxel polygon boundary into soft natural lobes!)
            edge_warp = (fbm(x * 0.12, z * 0.12, 401) - 0.5) * 14.0 + (fbm(x * 0.28, z * 0.28, 419) - 0.5) * 5.0
            eff_de = (de if in_p else -de) + edge_warp

            if vein_hit and avg_y < 67.2:
                mat = "obsidian"
            elif r1 < 0.65 or avg_y < 65.8:
                # Deep gravitational cauldron floor: wet dark earth & exposed dark granite/andesite
                mat = "andesite" if n_macro < 0.46 else ("podzol" if n_band < 0.58 else "coarse_dirt")
            elif r2 < 0.72 or r3 < 0.75:
                # Secondary vortex pit & NE landslide gouge
                mat = "andesite" if (slope_16 >= 6 or n_macro < 0.40) else ("podzol" if n_band < 0.60 else "coarse_dirt")
            elif r1 < 1.15 and (slope_16 >= 6 or avg_y > 69.5):
                # Steep torn ramparts around the Eye
                mat = "andesite" if (slope_16 >= 7 or n_macro < 0.48) else ("podzol" if n_band < 0.55 else "coarse_dirt")
            elif dc_camp < 1.0:
                # Southern hunter camp clearing
                mat = "coarse_dirt" if dc_camp < 0.72 else "podzol"
            elif eff_de > 10.0:
                # Vehicle Cemetery interior bays: broken Soviet PAG-14 concrete pad slabs, spiral drag ruts & cracked asphalt!
                # Check for rectangular 6x4 Soviet concrete apron slabs with 1-block soil/crack joints between them
                slab_ix, slab_iz = x // 7, z // 5
                in_slab_body = (x % 7 != 0) and (z % 5 != 0)
                slab_keep = det_hash(slab_ix, slab_iz, 557) < 0.44 and fbm(x * 0.11, z * 0.11, 563) > 0.42
                if spiral_val > 0.74:
                    # Distinct dark spiral drag ruts & churned mud tracks pulled toward the vortex
                    mat = "podzol" if n_band < 0.52 else "netherrack"
                elif in_slab_body and slab_keep and r1 > 0.85 and r2 > 0.85:
                    # Intact/cracked Soviet concrete parking pad slabs (`smooth_stone` / `stone` / `clay` / `cobblestone`)
                    slab_var = det_hash(slab_ix, slab_iz, 571)
                    if slab_var < 0.38:
                        mat = "smooth_stone" if n_macro > 0.35 else "cobblestone"
                    elif slab_var < 0.72:
                        mat = "stone" if n_macro > 0.40 else "clay"
                    else:
                        mat = "clay" if n_band < 0.55 else "cobblestone"
                elif n_macro < 0.30:
                    mat = "clay"  # Wet stained dark concrete
                elif n_macro < 0.44:
                    mat = "cobblestone" if n_band < 0.55 else "netherrack"  # Broken asphalt patches
                elif n_macro < 0.78:
                    mat = "coarse_dirt" if n_band < 0.65 else "podzol"
                else:
                    mat = "podzol"
            elif eff_de > 3.5:
                # Wide organic transition apron: broad gravel/coarse_dirt tongues melting softly into grass
                if n_band < 0.48:
                    mat = "coarse_dirt"
                elif n_band < 0.64:
                    mat = "gravel" if n_macro < 0.52 else "podzol"
                else:
                    mat = "grass_block"
            else:
                mat = "grass_block"
            raw_mat[(x, z)] = mat

        # 3-pass 3x3 majority speckle-cleaner -> 0 isolated 1x1 pixels (preserves obsidian veins & concrete slabs!)
        clean_mat = dict(raw_mat)
        slab_mats = {"smooth_stone", "stone", "clay", "cobblestone"}
        for _ in range(3):
            nxt_mat = dict(clean_mat)
            for (x, z), m in clean_mat.items():
                if m == "obsidian":
                    continue
                nbs = [
                    clean_mat.get((x + dx, z + dz), "grass_block")
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if dx or dz
                ]
                same = sum(1 for nm in nbs if nm == m or (m in slab_mats and nm in slab_mats))
                if same <= 2:
                    nxt_mat[(x, z)] = Counter(nbs).most_common(1)[0][0]
            clean_mat = nxt_mat

        # Emit single-layer watertight FramedBlocks terrain + solid subterranean fill
        self.cell_slope16: dict[tuple[int, int], int] = {}
        for x, z in sorted(self.editable):
            top_y, offsets, _ = cell_geom[(x, z)]
            for fy in range(59, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else "dirt"))
            self.emit_framed_up(x, top_y, z, offsets, clean_mat[(x, z)])
            self.final_y[(x, z)] = top_y
            self.final_h16[(x, z)] = 16.0 * (top_y + 1) - sum(offsets) / 4.0
            self.cell_slope16[(x, z)] = max(offsets) - min(offsets)
            self.features["terrain_cells"] += 1

    # ------------------------------------------------------------------
    # PHASE 2: SPACIOUS HIGH-CONTRAST ASCENDING LEVITATION SPIRAL (Y=75..90)
    # ------------------------------------------------------------------
    def _place_floating_po2_slab(self, cx: int, cy: int, cz: int, tilt: str = "x", size: tuple[int, int] = (4, 3)):
        """Solid, high-contrast shattered Soviet PO-2 concrete fence slab (`quartz_block` + `gray_wool` +
        `brown_terracotta`) sculpted with FramedBlocks bevels — ZERO detached 1x1 hanging clutter!
        """
        lx, lz = size
        for i in range(lx):
            for j in range(lz):
                # Clean broken corner for realistic fractured silhouette while keeping 100% connected mass
                if i == lx - 1 and j == lz - 1:
                    continue
                qx = cx + i - lx // 2
                qz = cz + j - lz // 2
                if tilt == "x":
                    qy = cy + (1 if i >= lx // 2 else 0)
                elif tilt == "z":
                    qy = cy + (1 if j >= lz // 2 else 0)
                else:
                    qy = cy + (1 if (i + j) >= (lx + lz) // 2 else 0)
                if (qx, qz) in self.vehicle_core_cols:
                    continue
                # High-contrast light concrete border + PO-2 ribbed center so it pops against the dark pit
                is_edge = (i == 0 or j == 0 or i == lx - 1 or j == lz - 1)
                mat = "quartz_block" if is_edge and (i + j) % 2 == 0 else ("gray_wool" if is_edge else "brown_terracotta")
                if i == 0:
                    self.emit_framed_part(qx, qy, qz, "up", (8, 8, 14, 14), mat)
                elif i == lx - 1:
                    self.emit_framed_part(qx, qy, qz, "up", (14, 14, 8, 8), mat)
                elif j == 0:
                    self.emit_framed_part(qx, qy, qz, "up", (8, 14, 14, 8), mat)
                else:
                    self.put((qx, qy, qz), state(mat))
                # Solid underside bevel on center core so the slab reads thick & sculptural from below
                if not is_edge:
                    self.emit_framed_part(qx, qy - 1, qz, "down", (7, 7, 7, 7), "gray_wool")
                self.vortex_air_cols.add((qx, qz))
        self.features["floating_po2_slabs"] += 1

    def _place_floating_rock_mass(self, cx: int, cy: int, cz: int):
        """Large monolithic 4x4x2 uprooted light-granite & concrete boulder mass sculpted with top/bottom
        FramedBlocks bevels (bright enough to read clearly over the dark crater; ZERO detached 1x1 cubes!).
        """
        for dx in range(-1, 3):
            for dz in range(-1, 3):
                # Round off corners for natural chunk silhouette
                if (dx in (-1, 2)) and (dz in (-1, 2)):
                    continue
                qx, qz = cx + dx, cz + dz
                if (qx, qz) in self.vehicle_core_cols:
                    continue
                is_core = (0 <= dx <= 1) and (0 <= dz <= 1)
                h = det_hash(qx, qz, 707)
                mat = "chiseled_quartz_block" if (is_core and h < 0.45) else ("stone" if h < 0.78 else "andesite")
                # Main chunky body at cy
                self.put((qx, cy, qz), state(mat))
                # Tapered upper crown at cy+1
                if is_core:
                    self.emit_framed_part(qx, cy + 1, qz, "up", (10, 12, 13, 9), "stone" if h < 0.6 else "cobblestone")
                    # Tapered rocky underside keel at cy-1 (monolithic, NO dangling 1x1 fence sticks!)
                    self.emit_framed_part(qx, cy - 1, qz, "down", (10, 8, 11, 9), "andesite")
                else:
                    self.emit_framed_part(qx, cy + 1, qz, "up", (5, 7, 6, 4), "cobblestone")
                self.vortex_air_cols.add((qx, qz))
        self.features["floating_earth_chunks"] += 1

    def _place_floating_truck_wreck(self):
        """Hero centerpiece #1 (SW quadrant, Y=80..84, X=-4289..-4280, Z=2535..2537):
        Cohesive, unmistakable Soviet ZIL/Ural truck lifted whole on a single continuous chassis plane
        (matching `rebuild_vehicle_cemetery.py` geometry) in high-contrast faded Soviet blue/gray paint
        so it reads crisp & sculptural against the dark pit below.
        """
        tx0, yb, tz0 = -4289, 80, 2535
        cab_paint = "light_blue_wool"
        trim_paint = "cyan_wool"
        bed_paint = "light_gray_wool"

        for dx in range(10):
            x = tx0 + dx
            # Continuous steel chassis beam (single plane yb -> zero jagged step breaks!)
            self.emit_framed_part(x, yb, tz0 + 1, "down", (9, 9, 9, 9), "gray_wool")
            self.put((x, yb + 1, tz0 + 1), state("gray_wool"))

            # Front bumper (dx=0)
            if dx == 0:
                for dz in range(3):
                    self.emit_framed_part(x, yb + 1, tz0 + dz, "up", (7, 7, 7, 7), "iron_block" if dz != 1 else "black_concrete")
            # Engine hood + front axle tires (dx=1..2)
            elif dx in (1, 2):
                for dz in range(3):
                    hood_h = (10, 10, 13, 13) if dx == 1 else (13, 13, 15, 15)
                    self.emit_framed_part(x, yb + 1, tz0 + dz, "up", hood_h, cab_paint if dz != 1 else trim_paint)
                if dx == 1:
                    self.put((x, yb + 1, tz0 + 1), state("iron_bars", waterlogged="false"))
                    # Rounded front wheels
                    self.emit_framed_part(x, yb, tz0, "down", (13, 13, 16, 16), "black_wool")
                    self.emit_framed_part(x, yb, tz0 + 2, "down", (16, 16, 13, 13), "black_wool")
            # Cab with sloped windshield & cambered roof (dx=3..4)
            elif dx == 3:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state(cab_paint))
                    self.emit_framed_part(x, yb + 2, tz0 + dz, "east", (8, 16, 16, 8), "gray_stained_glass")
                    ds_r = (3, 9, 9, 3) if dz == 0 else ((9, 3, 3, 9) if dz == 2 else (9, 9, 9, 9))
                    self.emit_framed_part(x, yb + 3, tz0 + dz, "up", ds_r, cab_paint)
            elif dx == 4:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state(cab_paint))
                    if dz in (0, 2):
                        self.emit_framed_part(x, yb + 2, tz0 + dz, "south" if dz == 0 else "north", (14, 14, 14, 14), cab_paint)
                    else:
                        self.put((x, yb + 2, tz0 + dz), state(trim_paint))
                    ds_r = (3, 9, 9, 3) if dz == 0 else ((9, 3, 3, 9) if dz == 2 else (9, 9, 9, 9))
                    self.emit_framed_part(x, yb + 3, tz0 + dz, "up", ds_r, cab_paint)
            # Cargo bed (dx=5..9): thin floor + high-contrast side boards + partial olive tarp + rear tandem wheels
            else:
                for dz in range(3):
                    self.emit_framed_part(x, yb + 1, tz0 + dz, "up", (14, 14, 14, 14), bed_paint if dz in (0, 2) else "gray_wool")
                if dx in (5, 6, 7):
                    # Front half of cargo canopy (olive military tarp `lapis_ore` + bright top ridge)
                    self.emit_framed_part(x, yb + 2, tz0, "south", (4, 4, 4, 4), "lapis_ore")
                    self.emit_framed_part(x, yb + 2, tz0 + 2, "north", (4, 4, 4, 4), "lapis_ore")
                    if dx == 5:
                        self.put((x, yb + 2, tz0 + 1), state("lapis_ore"))
                    for dz in range(3):
                        ds_t = (3, 12, 12, 3) if dz == 0 else ((12, 3, 3, 12) if dz == 2 else (12, 12, 12, 12))
                        self.emit_framed_part(x, yb + 3, tz0 + dz, "up", ds_t, "light_gray_wool" if dx == 6 else "lapis_ore")
                if dx in (7, 8):
                    # Rear tandem axle tires
                    self.emit_framed_part(x, yb, tz0, "down", (13, 13, 16, 16), "black_wool")
                    self.emit_framed_part(x, yb, tz0 + 2, "down", (16, 16, 13, 13), "black_wool")
                if dx == 9:
                    # Rear bumper bar
                    self.emit_framed_part(x, yb, tz0 + 1, "down", (6, 6, 6, 6), "iron_block")

            for dz in range(3):
                self.vortex_air_cols.add((x, tz0 + dz))

        # Two clean armored power cables hanging directly from the solid chassis underside (6-connected!)
        self.put((tx0 + 3, yb - 1, tz0 + 1), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
        self.put((tx0 + 3, yb - 2, tz0 + 1), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
        self.put((tx0 + 7, yb - 1, tz0 + 1), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
        self.features["floating_truck_wreck"] += 1

    def _place_floating_flipped_car(self):
        """Hero centerpiece #2 (North crown, Y=87..89, X=-4277..-4275, Z=2523..2529):
        Crisp, cohesive, unmistakable UPSIDE-DOWN Soviet sedan (`small_car` geometry from
        `complete_vehicle_cemetery.py`, cleanly inverted wheels-up on a single flat plane)
        in high-contrast light-gray & dusty-blue paint (ZERO loose orange cubes!).
        """
        cx0, cy0, cz0 = -4277, 87, 2523
        paint = "light_gray_wool"
        roof_paint = "light_blue_wool"

        for u in range(7):
            z = cz0 + u
            # Continuous inverted underbody chassis along center (y=cy0+2, wheels-up plane)
            self.emit_framed_part(cx0 + 1, cy0 + 2, z, "up", (6, 6, 6, 6), "gray_wool")
            for v in range(3):
                x = cx0 + v
                self.vortex_air_cols.add((x, z))
                if u in (0, 6):
                    # Crisp thin metal front & rear bumpers
                    self.emit_framed_part(x, cy0 + 1, z, "down", (4, 4, 4, 4), "iron_block")
                elif u in (1, 5):
                    # Continuous sloped hood & trunk (inverted downward)
                    ds_ht = (9, 12, 12, 9) if u == 1 else (12, 9, 9, 12)
                    self.emit_framed_part(x, cy0 + 1, z, "down", ds_ht, paint)
                elif v in (0, 2):
                    # Cabin side window pillars (u=2,4) & inverted door sill (u=3)
                    if u in (2, 4):
                        self.emit_framed_part(x, cy0 + 1, z, "east" if v == 0 else "west", (4, 4, 4, 4), paint)
                    else:
                        self.emit_framed_part(x, cy0 + 1, z, "down", (6, 6, 6, 6), paint)
                elif u in (2, 4):
                    # Inclined front windshield & rear glass connecting roof (cy0) cleanly to hood/trunk (cy0+1)
                    face = "south" if u == 2 else "north"
                    self.emit_framed_part(x, cy0 + 1, z, face, (16, 8, 8, 16), "gray_stained_glass")
                else:
                    # Cabin floor/interior deck
                    self.emit_framed_part(x, cy0 + 1, z, "down", (7, 7, 7, 7), "gray_wool")

                # Inverted cambered cabin roof directly below cabin (y=cy0, u=2..4)
                if u in (2, 3, 4):
                    ds_roof = (7, 2, 2, 7) if v == 0 else ((2, 7, 7, 2) if v == 2 else (7, 7, 7, 7))
                    self.emit_framed_part(x, cy0, z, "down", ds_roof, roof_paint)

            # 4 rounded tires seated flush on top of the inverted wheel wells (y=cy0+2, u=1,5)
            if u in (1, 5):
                self.emit_framed_part(cx0, cy0 + 2, z, "up", (12, 12, 16, 16), "black_wool")
                self.emit_framed_part(cx0 + 2, cy0 + 2, z, "up", (16, 16, 12, 12), "black_wool")

        self.features["floating_car_wreck"] += 1

    def _place_floating_uprooted_spruce(self):
        """Whole uprooted dead spruce spiraling cleanly on the east side of the vortex (Y=82..86, 100% spruce_wood)."""
        pts = [
            (-4271, 82, 2533, "z"),
            (-4271, 82, 2532, "z"),
            (-4270, 83, 2532, "z"),
            (-4270, 83, 2531, "z"),
            (-4270, 84, 2530, "z"),
            (-4269, 84, 2530, "z"),
            (-4269, 85, 2529, "z"),
            (-4269, 85, 2528, "z"),
            (-4268, 86, 2528, "z"),
            (-4268, 86, 2527, "z"),
        ]
        for x, y, z, ax in pts:
            self.put((x, y, z), state("spruce_wood", axis=ax))
            self.vortex_air_cols.add((x, z))
        # Cohesive 6-connected root ball at lower end (-4271, 82, 2533)
        for rx, ry, rz, mat, props in [
            (-4272, 82, 2533, "spruce_wood", {"axis": "x"}),
            (-4271, 82, 2534, "spruce_wood", {"axis": "z"}),
            (-4271, 81, 2533, "coarse_dirt", {}),
            (-4272, 81, 2533, "podzol", {}),
            (-4271, 81, 2534, "spruce_wood", {"axis": "y"}),
            (-4270, 82, 2533, "spruce_wood", {"axis": "x"}),
        ]:
            self.put((rx, ry, rz), state(mat, **props))
            self.vortex_air_cols.add((rx, rz))
        # Two solid dead spruce branch stubs attached directly to trunk
        for bx, by, bz, ax in [
            (-4269, 84, 2531, "x"),
            (-4270, 85, 2529, "x"),
            (-4268, 85, 2528, "y"),
        ]:
            self.put((bx, by, bz), state("spruce_wood", axis=ax))
        self.features["floating_uprooted_spruces"] += 1

    def build_levitation_vortex(self):
        """8 spacious, high-contrast sculpted hero pieces along a clear ground->air ascending arc
        around The Eye (-4279, 2533) with clean open air between every element + 2 clean satellite pieces.
        """
        # 0a & 0b. Low rim-launch PAG-14 concrete fragments lifting off directly from the crater edges
        # (bridges ground drag scars -> airborne spiral at one glance!)
        self._place_floating_po2_slab(-4275, 71, 2541, tilt="x", size=(4, 3))
        self._place_floating_po2_slab(-4273, 72, 2525, tilt="z", size=(4, 3))

        # 1. SE lower arc (Y=73..74): large light-concrete PO-2 fence slab
        self._place_floating_po2_slab(-4269, 73, 2537, tilt="x", size=(4, 4))

        # 2. NW lower arc (Y=76..78): monolithic light-granite uprooted boulder mass
        self._place_floating_rock_mass(-4287, 76, 2527)

        # 3. SW mid arc (Y=80..84): Hero Soviet ZIL/Ural truck in faded blue/gray paint
        self._place_floating_truck_wreck()

        # 4. East mid arc (Y=82..86): Whole uprooted dead spruce (`100% spruce_wood`)
        self._place_floating_uprooted_spruce()

        # 5. North crown (Y=87..89): Hero upside-down Soviet sedan in crisp light-gray/blue paint
        self._place_floating_flipped_car()

        # 6. W-NW crown (Y=88..89): High-contrast shattered PO-2 slab
        self._place_floating_po2_slab(-4284, 88, 2528, tilt="z", size=(4, 3))

        # SATELLITE VORTEX over secondary southern pit (-4268, 2569): 2 clean solid sculptures (ZERO 1x1 debris!)
        self._place_floating_po2_slab(-4270, 75, 2567, tilt="x", size=(4, 3))
        # Continuous 12-block uprooted spruce trunk + root cluster arcing north toward main Eye
        sat_trunk = [
            (-4265, 78, 2571, "z"),
            (-4265, 78, 2570, "z"),
            (-4264, 79, 2570, "z"),
            (-4264, 79, 2569, "z"),
            (-4264, 79, 2568, "z"),
            (-4263, 80, 2568, "z"),
            (-4263, 80, 2567, "z"),
            (-4263, 80, 2566, "z"),
            (-4265, 78, 2572, "y"),
            (-4266, 78, 2571, "x"),
            (-4265, 77, 2571, "y"),
            (-4264, 78, 2571, "x"),
        ]
        for sx, sy, sz, ax in sat_trunk:
            self.put((sx, sy, sz), state("spruce_wood", axis=ax))
            self.vortex_air_cols.add((sx, sz))
        self.features["satellite_vortex"] += 1

    # ------------------------------------------------------------------
    # PHASE 3: 3 SLENDER BENT SOVIET FLOODLIGHT MASTS & BROKEN PO-2 FENCE SECTIONS
    # ------------------------------------------------------------------
    def _build_floodlight_mast(self, bx: int, bz: int, height: int = 11):
        """Slender Soviet concrete-and-steel floodlight mast with a single subtle continuous bend toward
        The Eye (NO sharp stepped L-shaped kink!), thin FramedBlocks floodlight rack (NO light!), and
        one drooping `raidpack:bunker_cable`.
        """
        if (bx, bz) not in self.final_y or (bx, bz) in self.struct_cols:
            return
        y0 = self.final_y[(bx, bz)]
        vx, vz = CX - bx, CZ - bz
        mag = max(math.hypot(vx, vz), 1.0)
        ux, uz = vx / mag, vz / mag
        step_x = 1 if ux > 0.45 else (-1 if ux < -0.45 else 0)
        step_z = 1 if uz > 0.45 else (-1 if uz < -0.45 else 0)
        if step_x != 0 and step_z != 0:
            # Prefer cleaner cardinal lean to avoid diagonal stair-stepping
            if abs(ux) >= abs(uz):
                step_z = 0
            else:
                step_x = 0

        # Tapered concrete foundation plinth (y0..y0+3)
        self.put((bx, y0, bz), state("gray_wool"))
        self.put((bx, y0 + 1, bz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((bx, y0 + 2, bz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((bx, y0 + 3, bz), state("andesite_wall", up="true", waterlogged="false"))
        self.struct_cols.add((bx, bz))

        # Lower shaft vertical (y0+4..y0+6), smooth bridged 1-block lean at y0+6..y0+7, upper slender shaft (y0+7..y0+height)
        cx_i, cz_i = bx, bz
        for dy in range(4, height + 1):
            if dy == 7:
                # Continuous metal knee-joint collar bridging the 1-block bend so there is zero gap/L-hook
                self.put((cx_i, y0 + dy - 1, cz_i), state("cyan_terracotta"))
                nx, nz = cx_i + step_x, cz_i + step_z
                if (nx, nz) not in self.vehicle_core_cols and (nx, nz) not in self.outer_tree_cols:
                    cx_i, cz_i = nx, nz
                self.put((cx_i, y0 + dy - 1, cz_i), state("iron_bars", waterlogged="false"))
                self.put((cx_i, y0 + dy, cz_i), state("andesite_wall", up="true", waterlogged="false"))
            else:
                mat = "andesite_wall" if dy < 9 else "iron_bars"
                props = {"up": "true", "waterlogged": "false"} if mat == "andesite_wall" else {"waterlogged": "false"}
                self.put((cx_i, y0 + dy, cz_i), state(mat, **props))
            self.struct_cols.add((cx_i, cz_i))

        # Sleek compact FramedBlocks floodlight rack at top (thin 6/16 housing + 4/16 dead glass, NO light!)
        top_y = y0 + height + 1
        perp_x, perp_z = (-1, 0) if abs(uz) > abs(ux) else (0, -1)
        for s in (-1, 0, 1):
            rx, rz = cx_i + s * perp_x, cz_i + s * perp_z
            if (rx, rz) in self.vehicle_core_cols or (rx, rz) in self.outer_tree_cols:
                continue
            self.emit_framed_part(rx, top_y, rz, "up", (6, 6, 6, 6), "black_concrete" if s == 0 else "gray_stained_glass")
        # Single drooping armored power cable on one end (`raidpack:bunker_cable`, ZERO vanilla chain!)
        kx, kz = cx_i + perp_x, cz_i + perp_z
        if (kx, kz) not in self.vehicle_core_cols and (kx, kz) not in self.outer_tree_cols:
            for drop in (1, 2):
                if self.name((kx, top_y - drop, kz)) == "minecraft:air":
                    self.put((kx, top_y - drop, kz), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
        self.features["floodlight_masts"] += 1

    def _build_tilted_po2_fence(self, x0: int, z0: int, axis: str, length: int):
        """Collapsed/leaning Soviet PO-2 concrete perimeter slab section grounded into the crater rim."""
        cols = [(x0 + (i if axis == "x" else 0), z0 + (i if axis == "z" else 0)) for i in range(length)]
        if any(c not in self.final_y or c in self.struct_cols for c in cols):
            return
        for i, (cx_i, cz_i) in enumerate(cols):
            gy = self.final_y[(cx_i, cz_i)]
            # Ground foundation
            self.put((cx_i, gy, cz_i), state("gray_wool"))
            self.put((cx_i, gy + 1, cz_i), state("brown_terracotta"))
            if i < length - 1:
                if i == 0:
                    self.emit_framed_part(cx_i, gy + 2, cz_i, "up", (10, 10, 14, 14), "brown_terracotta")
                else:
                    self.put((cx_i, gy + 2, cz_i), state("brown_terracotta"))
                    if i % 2 == 1:
                        self.put((cx_i, gy + 3, cz_i), state("iron_bars", waterlogged="false"))
            else:
                self.put((cx_i, gy + 2, cz_i), state("iron_bars", waterlogged="false"))
            self.struct_cols.add((cx_i, cz_i))
        self.features["broken_po2_fences"] += 1

    def _build_ground_scrap_pile(self, cx: int, cz: int, kind: str):
        """Grounded half-buried Soviet vehicle scrap / shattered PAG-14 slab / axle wreck in wide open bays."""
        fp = [(cx + dx, cz + dz) for dx in range(-2, 3) for dz in range(-2, 3)]
        if any(c not in self.final_y or c in self.struct_cols for c in fp):
            return
        ys = [self.final_y[c] for c in fp]
        if max(ys) - min(ys) > 1:
            return
        gy = min(ys)
        # Level subtle rubble pad underneath
        for qx, qz in fp:
            if abs(qx - cx) <= 1 and abs(qz - cz) <= 1:
                self.put((qx, gy, qz), state("cobblestone" if (qx + qz) % 2 == 0 else "coarse_dirt"))
                self.final_y[(qx, qz)] = gy
                self.struct_cols.add((qx, qz))

        if kind == "rusted_axle_frame":
            # Overturned rusted truck chassis rail + rear axle + 2 bevelled black tires + canted concrete slab
            for dx in (-2, -1, 0, 1, 2):
                self.put((cx + dx, gy, cz), state("coarse_dirt"))
                self.emit_framed_part(cx + dx, gy + 1, cz, "up", (8, 8, 8, 8), "cyan_terracotta")
                self.struct_cols.add((cx + dx, cz))
            for dz in (-1, 1):
                self.emit_framed_part(cx - 1, gy + 1, cz + dz, "up", (14, 14, 16, 16), "black_wool")
                self.emit_framed_part(cx + 1, gy + 1, cz + dz, "up", (13, 13, 15, 15), "black_wool")
                self.struct_cols.add((cx - 1, cz + dz))
                self.struct_cols.add((cx + 1, cz + dz))
            # Twisted sheet metal & rebar propped against axle
            self.emit_framed_part(cx, gy + 2, cz, "up", (5, 10, 12, 6), "brown_wool")
            self.put((cx + 1, gy + 2, cz), state("iron_bars", waterlogged="false"))
        elif kind == "shattered_pag_gate":
            # Upheaved concrete PAG-14 slab + twisted steel fence/gate leaf on SE entrance bay
            for dx in (-1, 0, 1):
                for dz in (-1, 0):
                    mat = "quartz_block" if (dx + dz) % 2 == 0 else "gray_wool"
                    h_d = (12, 12, 16, 16) if dx == 1 else ((6, 6, 12, 12) if dx == 0 else (3, 3, 6, 6))
                    self.emit_framed_part(cx + dx, gy + 1, cz + dz, "up", h_d, mat)
                    self.struct_cols.add((cx + dx, cz + dz))
            self.put((cx + 1, gy + 2, cz), state("cyan_terracotta"))
            self.put((cx + 1, gy + 2, cz - 1), state("iron_bars", waterlogged="false"))
            self.put((cx + 1, gy + 3, cz), state("iron_bars", waterlogged="false"))
            self.emit_framed_part(cx, gy + 2, cz, "east", (5, 5, 5, 5), "brown_wool")
        elif kind == "collapsed_ramp":
            # Broken Soviet concrete vehicle inspection ramp / curb with exposed rebar
            for dx in (-2, -1, 0, 1):
                self.put((cx + dx, gy, cz), state("gray_wool"))
                self.put((cx + dx, gy, cz + 1), state("gray_wool"))
                self.struct_cols.add((cx + dx, cz))
                self.struct_cols.add((cx + dx, cz + 1))
                if dx in (-2, -1):
                    self.emit_framed_part(cx + dx, gy + 1, cz, "up", (6, 6, 14, 14) if dx == -2 else (14, 14, 16, 16), "stone")
                    self.emit_framed_part(cx + dx, gy + 1, cz + 1, "up", (6, 6, 14, 14) if dx == -2 else (14, 14, 16, 16), "stone")
                else:
                    self.put((cx + dx, gy + 1, cz), state("brown_terracotta"))
                    self.put((cx + dx, gy + 1, cz + 1), state("gray_wool"))
            self.put((cx + 1, gy + 2, cz), state("iron_bars", waterlogged="false"))
        else:
            # Twisted steel beam + rusted sheet pile + concrete curb
            for dz in (-1, 0, 1):
                self.put((cx, gy + 1, cz + dz), state("cyan_terracotta" if dz == 0 else "gray_wool"))
                self.struct_cols.add((cx, cz + dz))
            self.emit_framed_part(cx + 1, gy + 1, cz, "up", (4, 12, 12, 4), "brown_wool")
            self.emit_framed_part(cx - 1, gy + 1, cz, "up", (10, 10, 4, 4), "quartz_block")
            self.put((cx, gy + 2, cz), state("iron_bars", waterlogged="false"))
        self.features["ground_scrap_piles"] += 1

    def build_masts_and_fences(self):
        # 3 slender floodlight masts framing The Eye (-4279, 2533) well clear of floating vortex sculptures
        for mx, mz, mh in [
            (-4292, 2534, 11),  # West-NW rim mast leaning East into the Eye
            (-4264, 2529, 10),  # East-NE rim mast leaning West into the Eye
            (-4275, 2545, 10),  # South-SE rim mast leaning North into the Eye
        ]:
            self._build_floodlight_mast(mx, mz, mh)

        # 4 shattered PO-2 perimeter fence remnants on NE landslide & outer rims
        for fx, fz, ax, ln in [
            (-4249, 2517, "x", 5),  # NE landslide ridge
            (-4241, 2524, "z", 4),  # East ridge break
            (-4275, 2576, "x", 4),  # South rim of satellite pit
            (-4305, 2501, "x", 4),  # NW perimeter break
        ]:
            self._build_tilted_po2_fence(fx, fz, ax, ln)

        # 4 grounded Soviet scrap / shattered concrete pad focal clusters in wide open bays
        for sx, sz, kind in [
            (-4236, 2549, "rusted_axle_frame"),  # Eastern open bay (foreground of user screenshot!)
            (-4220, 2573, "shattered_pag_gate"), # SE yard entrance (foreground left!)
            (-4249, 2530, "collapsed_ramp"),     # NE yard bay
            (-4312, 2534, "steel_scrap"),        # West yard bay
        ]:
            self._build_ground_scrap_pile(sx, sz, kind)

    # ------------------------------------------------------------------
    # PHASE 4: TALL BRANCHING DEAD SPRUCES (OUTER RIM ONLY!), FALLEN TRUNKS & BOULDERS
    # ------------------------------------------------------------------
    def _build_tall_dead_spruce(self, sx: int, sz: int, height: int, seed: int):
        """Full 11-12m gnarled dead Chernobyl spruce (`100% minecraft:spruce_wood`, bark on all 6 faces)
        with flared root buttresses, gentle inward wind-lean, and multi-tiered broken dry branches —
        placed STRICTLY on the outer grassy perimeter (ZERO ugly short 3-block stumps inside the yard!).
        """
        if (sx, sz) not in self.final_y or (sx, sz) in self.struct_cols:
            return
        y0 = self.final_y[(sx, sz)]
        vx, vz = CX - sx, CZ - sz
        mag = max(math.hypot(vx, vz), 1.0)
        ux, uz = vx / mag, vz / mag
        lean_x = 1 if ux > 0.45 else (-1 if ux < -0.45 else 0)
        lean_z = 1 if uz > 0.45 else (-1 if uz < -0.45 else 0)

        self.put((sx, y0, sz), state("coarse_dirt"))
        # Flared root buttresses gripping the ground
        for rdx, rdz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            rx, rz = sx + rdx, sz + rdz
            if (rx, rz) in self.final_y and (rx, rz) not in self.struct_cols and det_hash(rx, rz, seed) < 0.72:
                ry = self.final_y[(rx, rz)]
                if abs(ry - y0) <= 1:
                    self.put((rx, ry, rz), state("coarse_dirt"))
                    self.put((rx, ry + 1, rz), state("spruce_wood", axis="x" if rdx != 0 else "z"))
                    self.struct_cols.add((rx, rz))

        # Tall continuous trunk with subtle 2-step inward lean (bridged so 6-connected!)
        cx_i, cz_i = sx, sz
        trunk_pts = []
        for dy in range(1, height + 1):
            if dy in (5, 9):
                nx, nz = cx_i + lean_x, cz_i + lean_z
                if (nx, nz) not in self.vehicle_core_cols and (nx, nz) not in self.outer_tree_cols:
                    # Overlap previous height so bend is seamless
                    self.put((cx_i, y0 + dy, cz_i), state("spruce_wood", axis="y"))
                    cx_i, cz_i = nx, nz
            if (cx_i, cz_i) in self.vehicle_core_cols or (cx_i, cz_i) in self.outer_tree_cols:
                break
            self.put((cx_i, y0 + dy, cz_i), state("spruce_wood", axis="y"))
            self.struct_cols.add((cx_i, cz_i))
            trunk_pts.append((cx_i, y0 + dy, cz_i, dy))

        # Multi-tiered asymmetric broken spruce branches (length 1..3 decreasing upward -> unmistakable tree!)
        branch_dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)]
        for tx, ty, tz, dy in trunk_pts:
            if dy not in (4, 6, 8, 10):
                continue
            max_len = 3 if dy <= 4 else (2 if dy <= 8 else 1)
            for bi, (bdx, bdz) in enumerate(branch_dirs):
                if det_hash(tx + bi * 7, tz + dy * 13, seed) > 0.65:
                    continue
                blen = 1 + (int(det_hash(tx + dy, tz + bi, seed + 3) * 10) % max_len)
                ax = "x" if bdx != 0 else "z"
                for step in range(1, blen + 1):
                    bx, bz = tx + bdx * step, tz + bdz * step
                    by = ty + (1 if step == 3 else 0)
                    if not (X0 <= bx <= X1 and Z0 <= bz <= Z1):
                        break
                    if (bx, bz) in self.vehicle_core_cols or (bx, bz) in self.outer_tree_cols:
                        break
                    if self.name((bx, by, bz)) == "minecraft:air":
                        self.put((bx, by, bz), state("spruce_wood", axis=ax))
        self.features["dead_spruces"] += 1

    def build_spruces_and_boulders(self):
        # 6 tall branching Chernobyl dead spruces STRICTLY on the outer grassy perimeter (ZERO short stumps!)
        outer_spruces = [
            (-4356, 2518, 12, 81),  # West perimeter
            (-4314, 2494, 11, 82),  # NW ridge
            (-4254, 2512, 12, 83),  # NE slope
            (-4216, 2534, 11, 84),  # East perimeter
            (-4228, 2580, 11, 85),  # SE outer edge
            (-4335, 2555, 12, 86),  # SW outer edge
        ]
        for sx, sz, h, sd in outer_spruces:
            self._build_tall_dead_spruce(sx, sz, h, sd)

        # 4 full fallen dead spruce trunks (5-6m with root buttress & broken stub) resting cleanly on ground
        fallen = [
            (-4307, 2536, "z", 5),
            (-4250, 2534, "x", 5),
            (-4262, 2562, "x", 5),
            (-4331, 2547, "z", 5),
        ]
        for fx, fz, axis, length in fallen:
            cols = [(fx + (i if axis == "x" else 0), fz + (i if axis == "z" else 0)) for i in range(length)]
            if any(c not in self.final_y or c in self.struct_cols for c in cols):
                continue
            ys = [self.final_y[c] for c in cols]
            if max(ys) - min(ys) > 1:
                continue
            ly = max(ys) + 1
            for i, (cx_i, cz_i) in enumerate(cols):
                self.put((cx_i, ly - 1, cz_i), state("coarse_dirt"))
                self.put((cx_i, ly, cz_i), state("spruce_wood", axis=axis))
                if i == 0:
                    # Root flare at base
                    self.put((cx_i, ly + 1, cz_i), state("spruce_wood", axis="y"))
                self.struct_cols.add((cx_i, cz_i))
            self.features["fallen_trunks"] += 1

        # 7 watertight solid FramedBlocks granite boulders (`andesite`/`stone`)
        boulder_spots = [
            (-4292, 2513, 2.0, 51),
            (-4253, 2516, 1.9, 52),
            (-4235, 2541, 1.9, 53),
            (-4255, 2569, 2.0, 54),
            (-4305, 2566, 2.0, 55),
            (-4346, 2512, 2.1, 56),
            (-4321, 2501, 1.9, 57),
        ]
        for cx, cz, rad, seed in boulder_spots:
            self._place_framed_boulder(cx, cz, rad, seed)

    def _place_framed_boulder(self, cx: int, cz: int, radius: float, seed: int) -> bool:
        rng = random.Random(seed)
        rx = radius * (0.92 if seed % 2 == 0 else 1.10)
        rz = radius * (1.10 if seed % 2 == 0 else 0.92)
        r_int = int(math.ceil(max(rx, rz))) + 1
        fp, ys = [], []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                if math.hypot(dx / rx, dz / rz) > 1.2:
                    continue
                if (qx, qz) not in self.final_y or (qx, qz) in self.struct_cols:
                    return False
                fp.append((qx, qz))
                ys.append(self.final_y[(qx, qz)])
        if len(fp) < 9 or max(ys) - min(ys) > 1:
            return False
        base_y = min(ys)
        tier1_y = base_y + 1
        fp_set = set(fp)
        verts = {(qx + cdx, qz + cdz) for qx, qz in fp_set for cdx, cdz in CORNERS}
        v_t1: dict[tuple[int, int], int] = {}
        cx_f, cz_f = cx + 0.5, cz + 0.5
        a1 = rng.uniform(0, math.tau)
        for vx, vz in verts:
            if not all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in CORNERS):
                v_t1[(vx, vz)] = 0
                continue
            dx_f, dz_f = (vx - cx_f) / (rx * 0.88), (vz - cz_f) / (rz * 0.88)
            ang = math.atan2(dz_f, dx_f)
            d = math.hypot(dx_f, dz_f) / (1.0 + 0.14 * math.cos(2 * ang + a1))
            if d < 0.96:
                dome = (1.0 - (d / 0.96) ** 2.2) ** 0.55
                v_t1[(vx, vz)] = max(5, min(15, int(round((11.5 + 3.5 * dome) * dome + rng.uniform(-1, 1)))))
            else:
                v_t1[(vx, vz)] = 0
        lifted = [(vx, vz) for (vx, vz), h in v_t1.items() if h > 0]
        if len(lifted) < 4 or len({vx for vx, _ in lifted}) < 2 or len({vz for _, vz in lifted}) < 2:
            return False
        mat = "andesite" if seed % 3 != 0 else "stone"
        for qx, qz in sorted(fp_set):
            hs = [v_t1[(qx + cdx, qz + cdz)] for cdx, cdz in CORNERS]
            if max(hs) == 0:
                continue
            self.put((qx, base_y, qz), state(mat))
            self.emit_framed_up(qx, tier1_y, qz, [16 - h for h in hs], mat)
            self.struct_cols.add((qx, qz))
        self.features["boulders"] += 1
        return True

    # ------------------------------------------------------------------
    # PHASE 5: SOUTHERN STALKER CAMP & ZCRAFT PROPS (WITH FULL collision_proxy!)
    # ------------------------------------------------------------------
    def place_zcraft_prop(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "north",
        *,
        pad_mat: str = "coarse_dirt",
        site: str = "",
    ) -> bool:
        """Place a verified atlas ZCraft prop with full `collision_proxy` blocks/BEs and
        guaranteed full-block solid ground pads under EVERY base footprint cell (0 floating props!).
        """
        assert pid in ALLOWED_ZCRAFT_IDS, f"Unapproved ZCraft prop ID: {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Missing FULL collision shape in ZCraft cache: {sk}"
        shape = self.shapes[sk]
        rel_cells = {unpacked_position(k) for k in shape["shapes"]} | {(0, 0, 0)}

        if (x, z) not in self.final_y:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "anchor_not_editable"})
            return False

        # Base footprint (lowest dy cells, usually dy==0)
        base_cols = {(x + dx, z + dz) for dx, dy, dz in rel_cells if dy == 0}
        if any(c not in self.final_y or c in self.struct_cols for c in base_cols):
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "base_blocked_or_protected"})
            return False

        # Ensure flat ground across the entire multi-cell base footprint (level <= 1 block diff)
        ys = [self.final_y[c] for c in base_cols]
        if max(ys) - min(ys) > 1:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"steep_slope:{min(ys)}..{max(ys)}"})
            return False

        ground_y = max(ys)
        anchor_y = ground_y + 1
        anchor = (x, anchor_y, z)

        # Verify every occupied 3D cell (anchor + all collision_proxy cells) is free air/plant
        for dx, dy, dz in rel_cells:
            if dy < 0:
                continue
            q = (x + dx, anchor_y + dy, z + dz)
            if not (X0 <= q[0] <= X1 and Z0 <= q[2] <= Z1):
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": "out_of_bbox"})
                return False
            if (q[0], q[2]) in self.vehicle_core_cols or (q[0], q[2]) in self.outer_tree_cols:
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": "hits_protected"})
                return False
            qn = self.name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": f"occupied:{qn}"})
                return False

        # Pad EVERY base column with a full solid non-framed block at ground_y (eliminating any hover gap!)
        for bx, bz in sorted(base_cols):
            if self.final_y[(bx, bz)] < ground_y:
                self.put((bx, ground_y - 1, bz), state("dirt"))
            self.put((bx, ground_y, bz), state(pad_mat))
            self.final_y[(bx, bz)] = ground_y
            self.struct_cols.add((bx, bz))

        # Place anchor + all collision_proxy blocks with authentic BlockEntities
        for dx, dy, dz in sorted(rel_cells):
            if dy < 0:
                continue
            q = (x + dx, anchor_y + dy, z + dz)
            if q == anchor:
                self.put(q, state(f"zcraft_decorations:{pid}", facing=facing))
            else:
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
        pad_mat: str = "coarse_dirt",
        site: str = "",
        search_r: int = 3,
    ) -> bool:
        """Try placing a ZCraft prop at (x, z); if blocked by vehicle halo/slope, nudge to nearest
        valid flat cell within `search_r` blocks so thematic clusters stay intact with ZERO skipped/floating props.
        """
        offsets = sorted(
            ((dx, dz) for dx in range(-search_r, search_r + 1) for dz in range(-search_r, search_r + 1)),
            key=lambda d: (d[0] * d[0] + d[1] * d[1], abs(d[0]), abs(d[1])),
        )
        saved_len = len(self.skipped_props)
        for dx, dz in offsets:
            del self.skipped_props[saved_len:]
            if self.place_zcraft_prop(pid, x + dx, z + dz, facing, pad_mat=pad_mat, site=site):
                return True
        del self.skipped_props[saved_len:]
        self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"no_flat_slot_within_r{search_r}"})
        return False

    def build_hunter_camp_and_props(self):
        # 1. Woven sandbag parapet (`minecraft:sponge` = Soviet sandbags in STALKER_X256) facing north toward the pits
        camp_y = self.final_y.get((CAMP_X, CAMP_Z), 71)
        for sx in (CAMP_X - 2, CAMP_X - 1, CAMP_X):
            sz = CAMP_Z - 3
            if (sx, sz) in self.final_y and (sx, sz) not in self.struct_cols:
                self.put((sx, camp_y, sz), state("coarse_dirt"))
                self.put((sx, camp_y + 1, sz), state("sponge"))
                self.final_y[(sx, sz)] = camp_y
                self.struct_cols.add((sx, sz))

        # 2. Rich thematic automotive/industrial ZCraft clusters across the ENTIRE Vehicle Cemetery
        #    (95+ verified props with full collision_proxy & flat full-block pads; open driving lanes preserved!)
        placements = [
            # --- A. SOUTHERN STALKER OBSERVATION CAMP (-4290, 2582) ---
            ("conwallblocker_2", CAMP_X + 3, CAMP_Z - 3, "north", "coarse_dirt", "south_camp"),
            ("sfz_micaizhangpeng", CAMP_X - 4, CAMP_Z + 1, "east", "coarse_dirt", "south_camp"),
            ("sfz_gouhuo", CAMP_X, CAMP_Z, "north", "podzol", "south_camp"),
            ("sfz_heisebeibao", CAMP_X - 2, CAMP_Z - 1, "east", "coarse_dirt", "south_camp"),
            ("sfz_gongjuxiang", CAMP_X + 1, CAMP_Z - 1, "west", "coarse_dirt", "south_camp"),
            ("sfz_dishangguantou_1", CAMP_X - 1, CAMP_Z + 1, "north", "coarse_dirt", "south_camp"),
            ("sfz_shuipinglaji", CAMP_X + 1, CAMP_Z + 1, "west", "coarse_dirt", "south_camp"),
            ("sfz_laji_4", CAMP_X + 2, CAMP_Z, "south", "coarse_dirt", "south_camp"),
            ("sfz_youtong", CAMP_X + 4, CAMP_Z - 1, "north", "coarse_dirt", "south_camp"),
            ("sfz_dishangdeqiyoutong", CAMP_X + 3, CAMP_Z, "west", "coarse_dirt", "south_camp"),
            ("sfz_cstiesiwang", CAMP_X - 5, CAMP_Z - 2, "north", "coarse_dirt", "south_camp"),

            # --- B. EAST & SE SECTOR (FOREGROUND OF USER SCREENSHOT: X -4255..-4204, Z 2532..2580) ---
            # Tire & maintenance cluster near SE green-blue truck (-4224..-4213, 2562..2565) & SE bus (-4232, 2564)
            ("sfz_luntai_2", -4212, 2568, "north", "coarse_dirt", "se_yard"),
            ("sfz_luntai_2", -4211, 2569, "east", "coarse_dirt", "se_yard"),
            ("sfz_luntai_2", -4226, 2571, "south", "coarse_dirt", "se_yard"),
            ("sfz_luntai_2", -4226, 2573, "west", "coarse_dirt", "se_yard"),
            ("sfz_youtong", -4215, 2570, "north", "coarse_dirt", "se_yard"),
            ("sfz_dishangdeqiyoutong", -4214, 2570, "east", "coarse_dirt", "se_yard"),
            ("sfz_dianping", -4225, 2569, "south", "coarse_dirt", "se_yard"),
            ("sfz_gongjuxiang", -4224, 2571, "west", "coarse_dirt", "se_yard"),
            ("conwallblocker_2", -4209, 2573, "west", "coarse_dirt", "se_yard"),
            ("sfz_laji_5", -4217, 2570, "north", "coarse_dirt", "se_yard"),
            ("sfz_lajidai", -4223, 2575, "south", "coarse_dirt", "se_yard"),
            ("sfz_changcao", -4210, 2570, "north", "coarse_dirt", "se_yard"),

            # Eastern open bay around overturned rusted axle frame (-4236, 2549)
            ("sfz_luntai_2", -4233, 2551, "north", "coarse_dirt", "east_bay"),
            ("sfz_luntai_2", -4232, 2550, "east", "coarse_dirt", "east_bay"),
            ("sfz_luntai_2", -4239, 2547, "south", "coarse_dirt", "east_bay"),
            ("you_tong_1", -4232, 2545, "west", "coarse_dirt", "east_bay"),
            ("sfz_dishangdeqiyoutong", -4234, 2546, "north", "coarse_dirt", "east_bay"),
            ("sfz_dishangmeiqiguan", -4238, 2552, "east", "coarse_dirt", "east_bay"),
            ("sfz_duidiepeijianxiang", -4239, 2551, "north", "coarse_dirt", "east_bay"),
            ("sfz_peijianxiang", -4233, 2553, "west", "coarse_dirt", "east_bay"),
            ("sfz_zawudui", -4230, 2553, "south", "coarse_dirt", "east_bay"),
            ("sfz_gangguandui", -4227, 2549, "east", "coarse_dirt", "east_bay"),
            ("sfz_mubandui", -4226, 2543, "north", "coarse_dirt", "east_bay"),
            ("sfz_dishangsanluodemuban", -4235, 2554, "east", "coarse_dirt", "east_bay"),
            ("sfz_laji_3", -4231, 2548, "north", "coarse_dirt", "east_bay"),
            ("sfz_changcao", -4237, 2553, "south", "coarse_dirt", "east_bay"),

            # East cars & NE truck service bay (-4235..-4215, 2534..2559)
            ("sfz_luntai_2", -4222, 2538, "north", "coarse_dirt", "east_cars"),
            ("sfz_luntai_2", -4221, 2539, "west", "coarse_dirt", "east_cars"),
            ("sfz_youtong", -4224, 2537, "south", "coarse_dirt", "east_cars"),
            ("sfz_dianping", -4220, 2542, "east", "coarse_dirt", "east_cars"),
            ("sfz_tieluzhang", -4214, 2559, "west", "coarse_dirt", "east_cars"),
            ("sfz_diancangbandui", -4223, 2555, "north", "coarse_dirt", "east_cars"),
            ("sfz_laji", -4220, 2556, "south", "coarse_dirt", "east_cars"),
            ("sfz_changcao", -4225, 2536, "east", "coarse_dirt", "east_cars"),

            # Between mid-east cars (-4245, 2550) & south truck (-4249, 2575)
            ("sfz_luntai_2", -4242, 2562, "north", "coarse_dirt", "mid_se"),
            ("sfz_luntai_2", -4241, 2563, "east", "coarse_dirt", "mid_se"),
            ("sfz_youtong", -4245, 2563, "south", "coarse_dirt", "mid_se"),
            ("sfz_dishangdeqiyoutong", -4244, 2564, "west", "coarse_dirt", "mid_se"),
            ("wu_zi_xiang_1", -4248, 2565, "north", "coarse_dirt", "mid_se"),
            ("sfz_gongjuxiang", -4240, 2566, "east", "coarse_dirt", "mid_se"),
            ("sfz_laji_4", -4243, 2567, "south", "coarse_dirt", "mid_se"),
            ("sfz_changcao", -4246, 2561, "north", "coarse_dirt", "mid_se"),

            # --- C. NE & NORTH SERVICE BAY (-4265..-4238, 2514..2538) ---
            ("sfz_luntai_2", -4254, 2534, "north", "coarse_dirt", "ne_bay"),
            ("sfz_luntai_2", -4253, 2535, "south", "coarse_dirt", "ne_bay"),
            ("sfz_youtong", -4255, 2531, "west", "coarse_dirt", "ne_bay"),
            ("wu_zi_xiang_1", -4251, 2527, "south", "coarse_dirt", "ne_bay"),
            ("sfz_duidiepeijianxiang", -4245, 2527, "east", "coarse_dirt", "ne_bay"),
            ("sfz_shuiniguan", -4244, 2533, "north", "gravel", "ne_bay"),
            ("sfz_dishangmeiqiguan", -4253, 2525, "west", "coarse_dirt", "ne_bay"),
            ("sfz_laji_5", -4247, 2535, "south", "coarse_dirt", "ne_bay"),
            ("sfz_changcao", -4246, 2523, "north", "coarse_dirt", "ne_bay"),

            # --- D. CENTRAL CRATER RIMS & SOUTH SATELLITE PIT (-4298..-4254, 2518..2579) ---
            ("conwallblocker_2", -4289, 2550, "north", "coarse_dirt", "rim_debris"),
            ("lu_zhang_2", -4262, 2578, "north", "coarse_dirt", "south_approach"),
            ("sfz_cstiesiwang", -4254, 2576, "north", "coarse_dirt", "south_approach"),
            ("sfz_shuiniguan", -4290, 2529, "east", "gravel", "eye_rim"),
            ("sfz_shuiniguan", -4267, 2534, "south", "gravel", "eye_rim"),
            ("sfz_shuiniguan", -4274, 2564, "west", "gravel", "pit2_rim"),
            ("sfz_gangjingdui", -4283, 2544, "north", "gravel", "eye_rim"),
            ("sfz_gangjingdui", -4265, 2525, "west", "gravel", "eye_rim"),
            ("sfz_youtong", -4288, 2519, "south", "podzol", "eye_rim"),
            ("sfz_youtong", -4279, 2565, "north", "podzol", "pit2_rim"),
            ("sfz_luntai_2", -4286, 2545, "east", "podzol", "eye_rim"),
            ("sfz_luntai_2", -4261, 2568, "north", "podzol", "pit2_rim"),
            ("sfz_dianping", -4287, 2539, "east", "podzol", "eye_rim"),
            ("sfz_dishangsanluodemuban", -4296, 2535, "west", "coarse_dirt", "eye_rim"),
            ("sfz_dishangsanluodemuban", -4259, 2572, "north", "coarse_dirt", "pit2_rim"),
            ("sfz_laji_4", -4283, 2572, "east", "coarse_dirt", "pit2_rim"),
            ("sfz_zawudui", -4263, 2557, "south", "coarse_dirt", "pit2_rim"),
            ("sfz_changcao", -4287, 2548, "north", "coarse_dirt", "eye_rim"),

            # --- E. WEST & NORTH-WEST SECTOR (-4358..-4290, 2486..2565) ---
            ("lu_zhang_2", -4295, 2499, "south", "coarse_dirt", "nw_yard"),
            ("sfz_lantiepiweilan", -4344, 2508, "east", "coarse_dirt", "nw_yard"),
            ("sfz_luntai_2", -4308, 2513, "north", "coarse_dirt", "nw_yard"),
            ("sfz_luntai_2", -4307, 2514, "west", "coarse_dirt", "nw_yard"),
            ("sfz_luntai_2", -4333, 2504, "south", "coarse_dirt", "nw_yard"),
            ("sfz_luntai_2", -4334, 2530, "east", "coarse_dirt", "west_yard"),
            ("sfz_luntai_2", -4311, 2544, "north", "coarse_dirt", "west_yard"),
            ("sfz_youtong", -4314, 2502, "south", "coarse_dirt", "nw_yard"),
            ("you_tong_1", -4331, 2527, "north", "coarse_dirt", "west_yard"),
            ("sfz_dishangdeqiyoutong", -4312, 2538, "east", "coarse_dirt", "west_yard"),
            ("sfz_dianping", -4335, 2532, "west", "coarse_dirt", "west_yard"),
            ("sfz_gongjuxiang", -4314, 2528, "north", "coarse_dirt", "west_yard"),
            ("sfz_mutouxiangzi", -4309, 2529, "south", "coarse_dirt", "west_yard"),
            ("sfz_mubandui", -4306, 2543, "east", "coarse_dirt", "west_yard"),
            ("sfz_diancangbandui", -4336, 2544, "north", "coarse_dirt", "west_yard"),
            ("sfz_zawudui", -4314, 2557, "west", "coarse_dirt", "sw_yard"),
            ("sfz_peijianxiang", -4339, 2529, "south", "coarse_dirt", "west_yard"),
            ("sfz_laji_3", -4318, 2505, "east", "coarse_dirt", "nw_yard"),
            ("sfz_laji_5", -4333, 2541, "north", "coarse_dirt", "west_yard"),
            ("sfz_lajidai", -4311, 2558, "south", "coarse_dirt", "sw_yard"),
            ("sfz_cstiesiwang", -4348, 2515, "east", "coarse_dirt", "nw_yard"),
            ("sfz_changcao", -4332, 2536, "west", "coarse_dirt", "west_yard"),
            ("sfz_changcao", -4310, 2510, "north", "coarse_dirt", "nw_yard"),
        ]
        for pid, px, pz, facing, pad_mat, site in placements:
            self.place_prop_near(pid, px, pz, facing, pad_mat=pad_mat, site=site, search_r=3)

    def build_flora(self):
        """Natural weeds, ferns & tufts sprouting organically around vehicles, tires, concrete slabs & props,
        plus clumped meadow grass on gentle outer slopes (ZERO terrace rows on the northern hill!).
        """
        # Build quick lookup of obstacle-adjacent columns (vehicles, props, scrap piles, boulders)
        prop_cols = {(p["pos"][0], p["pos"][2]) for p in self.prop_log}
        anchor_cols = self.vehicle_halo_cols | prop_cols | self.struct_cols
        near_obstacle: set[tuple[int, int]] = set()
        for ox, oz in anchor_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        near_obstacle.add((ox + dx, oz + dz))

        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols:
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

            clump = 0.65 * value_noise(x * 0.14, z * 0.14, 881) + 0.35 * value_noise(x * 0.31, z * 0.31, 887)
            h = det_hash(x, z, 997)
            r1 = math.hypot((x - CX) / 16.0, (z - CZ) / 15.0)
            slope = self.cell_slope16.get((x, z), 0)

            # 1. Organic weed & dry-tuft clumps hugging vehicles, tires, concrete cracks & crater rims!
            if (x, z) in near_obstacle and r1 > 0.80 and slope <= 5:
                if eff in ("minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:podzol"):
                    if clump > 0.46 and h < 0.20:
                        if eff == "minecraft:grass_block":
                            plant = "fern" if det_hash(x, z, 983) < 0.50 else "grass"
                        else:
                            plant = "dead_bush" if det_hash(x, z, 983) < 0.48 else ("fern" if eff == "minecraft:podzol" else "dead_bush")
                        # Vanilla grass/fern require grass_block/dirt/coarse_dirt/podzol (all valid!)
                        self.put((x, gy + 1, z), state(plant))
                        self.features["flora"] += 1
                        continue
                    elif eff in ("minecraft:grass_block", "minecraft:podzol") and clump > 0.56 and h < 0.28 and self.name((x, gy + 2, z)) == "minecraft:air":
                        self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                        self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                        self.features["flora"] += 1
                        continue

            # 2. Gentle outer grassy meadow clumps (strictly slope < 5 so ZERO northern-hill terrace rows!)
            if slope >= 5:
                continue
            if eff == "minecraft:grass_block" and r1 > 1.20 and clump > 0.60:
                density = (clump - 0.60) / 0.40
                if h < 0.24 * density:
                    self.put((x, gy + 1, z), state("fern" if det_hash(x, z, 991) < 0.55 else "grass"))
                    self.features["flora"] += 1
                elif h < 0.36 * density and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:coarse_dirt", "minecraft:podzol") and r1 > 0.90 and clump > 0.64:
                if h < 0.065:
                    self.put((x, gy + 1, z), state("dead_bush" if h < 0.035 else "fern"))
                    self.features["flora"] += 1

    # ------------------------------------------------------------------
    # PHASE 6: STRICT SELF-AUDIT
    # ------------------------------------------------------------------
    def self_audit(self) -> dict:
        # 1. Zero forbidden blocks or forbidden FramedBlocks camos in all edits
        forbidden_hits = []
        non_spruce_wood_hits = []
        rot_split_bad = 0
        for pos, blk in self.edits.items():
            n = get(blk, "Name")
            if n in FORBIDDEN_BLOCKS or (n.startswith("minecraft:") and "sign" in n):
                forbidden_hits.append((pos, n))
            if (n.endswith("_log") or n.endswith("_wood")) and n != "minecraft:spruce_wood":
                non_spruce_wood_hits.append((pos, n))
            if n == FRAME:
                be = self.bes.get(pos)
                assert be is not None, f"Missing FramedBlocks BE at {pos}"
                if get(be, "rot_split_line", 0) != 0:
                    rot_split_bad += 1
                camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                if camo_n in FORBIDDEN_BLOCKS:
                    forbidden_hits.append((pos, f"camo:{camo_n}"))
        assert not forbidden_hits, f"Forbidden blocks placed: {forbidden_hits[:10]}"
        assert not non_spruce_wood_hits, f"Non-spruce wood placed: {non_spruce_wood_hits[:10]}"
        assert rot_split_bad == 0, f"FramedBlocks with rot_split_line != 0: {rot_split_bad}"

        # 2. Zero edits on any protected vehicle cell or existing ZCraft prop cell
        veh_touched = [p for p in self.vehicle_cells if p in self.edits]
        zc_touched = [p for p in self.existing_zcraft_cells if p in self.edits]
        assert not veh_touched, f"Protected vehicle cells modified: {veh_touched[:10]}"
        assert not zc_touched, f"Existing ZCraft props modified: {zc_touched[:10]}"

        # 3. Single-layer soil FramedBlocks check across all editable columns (entire terrain band)
        stacked_soil_framed = 0
        for x, z in self.editable:
            soil_frames = 0
            for y in range(59, 96):
                pos = (x, y, z)
                if self.name(pos) == FRAME:
                    be = self.bes.get(pos) or self.view.entities.get(pos)
                    camo = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                    if camo in SOIL_BLOCKS:
                        soil_frames += 1
            if soil_frames > 1:
                stacked_soil_framed += 1
        assert stacked_soil_framed == 0, f"Stacked soil FramedBlocks detected in {stacked_soil_framed} columns!"

        # 4. Zero floating new ZCraft props (solid full non-framed block under every base cell)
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
                if below in AIR | PLANTS or below == FRAME:
                    floating_props.append((pid, (ax + dx, ay, az + dz), below))
        assert not floating_props, f"Floating ZCraft props detected: {floating_props}"

        # 5. Count any remaining legacy artifacts inside the polygon (excluding protected cargo crates)
        remaining_legacy = Counter()
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if not point_in_poly(x + 0.5, z + 0.5):
                    continue
                for y in range(64, 90):
                    pos = (x, y, z)
                    if pos in self.vehicle_cells:
                        continue
                    n = self.name(pos)
                    if n in LEGACY_ARTIFACTS:
                        remaining_legacy[n] += 1

        # 6. Verify ZERO stray 1x1 / tiny floating debris blocks in mid-air above the editable terrain
        air_blocks = set()
        for (x, y, z), blk in self.edits.items():
            n = get(blk, "Name")
            if n in AIR | PLANTS:
                continue
            gy = self.final_y.get((x, z), self.base_y.get((x, z), 68))
            if y >= gy + 2 and (x, z) in self.vortex_air_cols:
                air_blocks.add((x, y, z))
        seen_air = set()
        air_comp_sizes = []
        for p in sorted(air_blocks):
            if p in seen_air:
                continue
            stack = [p]
            seen_air.add(p)
            cnt = 0
            while stack:
                cx_a, cy_a, cz_a = stack.pop()
                cnt += 1
                for dx in (-1, 0, 1):
                    for dy in (-1, 0, 1):
                        for dz in (-1, 0, 1):
                            q = (cx_a + dx, cy_a + dy, cz_a + dz)
                            if q in air_blocks and q not in seen_air:
                                seen_air.add(q)
                                stack.append(q)
            air_comp_sizes.append(cnt)
        tiny_floating = [s for s in air_comp_sizes if s < 10]
        assert not tiny_floating, f"Detached tiny floating debris clusters detected: {sorted(air_comp_sizes)}"

        return {
            "forbidden_blocks": 0,
            "non_spruce_wood": 0,
            "rot_split_line_nonzero": 0,
            "vehicles_cells_touched": 0,
            "existing_zcraft_touched": 0,
            "stacked_soil_framed_cols": 0,
            "floating_new_zcraft_props": 0,
            "air_vortex_components": len(air_comp_sizes),
            "air_vortex_min_component_blocks": min(air_comp_sizes) if air_comp_sizes else 0,
            "air_vortex_component_sizes": sorted(air_comp_sizes),
            "remaining_legacy_in_poly_non_cargo": dict(remaining_legacy),
        }

    def build(self) -> dict:
        self.build_terrain_and_cleanup()
        self.build_levitation_vortex()
        self.build_masts_and_fences()
        self.build_spruces_and_boulders()
        self.build_hunter_camp_and_props()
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
        plan = SvalkaCarouselPlan(view)
        audit = plan.build()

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
            "zone_id": "svalka_carousel_dense",
            "bbox": [X0, X1, Z0, Z1],
            "applied": False,
            "game_tested": False,
            "cells_changed": len(journal),
            "geometry_chunks": len(geometry),
            "lighting_halo_chunks": len(halo - geometry),
            "features": dict(plan.features),
            "props_placed": len(plan.prop_log),
            "props_skipped": len(plan.skipped_props),
            "skipped_details": plan.skipped_props,
            "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            "audit": audit,
        }

        backups_dir.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="svalka-carousel-stage-", dir=backups_dir) as folder:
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
            backup = backups_dir / ("svalka-carousel-overhaul-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                    fd, tmp_name = tempfile.mkstemp(prefix=".scar-", suffix=".tmp", dir=p.parent)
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
