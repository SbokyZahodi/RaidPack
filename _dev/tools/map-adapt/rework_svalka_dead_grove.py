"""Authored overhaul of the Svalka arch-anomaly "Dead Grove: Carousel" (svalka_dead_grove_carousel_dense).

Concept: "The Twisted Grove / Gravitational Crown" (Скрученный лес / Гравитационная корона)
Transforms the flat gravel/old-oak-wood hollow (X -3942..-3826, Z 1918..2022) into an
atmospheric S.T.A.L.K.E.R. gravitational arch-anomaly on seamless single-layer FramedBlocks
(rot_split_line=0):
  1. Seamless organic sunken forest ravine & 4 spiral earth-and-root ridges: Laplace-interpolated
     natural baseline + wavy organic fade (ZERO straight/rectangular BBOX grass seams!), deep
     organic central chasm (down to Y~62.5) with 2 asymmetric winding stress cracks (NO artificial
     X-cross!), exposed granite strictly on steep inner pit walls, and 4 wide bolt-throw gullies.
  2. "The Gravitational Crown" (100% minecraft:spruce_wood): 10 monumental bent dead spruce giants
     (13..18m tall) with 2x2 flared root buttresses, thick 6-connected vertically overlapping curved
     trunks (ZERO thin 1-block diagonal spider legs!), and 5..7 sculpted broken spruce_wood boughs
     each, plus 12 outer leaning branched dead spruces and 5 clean straight grounded fallen trunks.
     All legacy oak_wood, oak_log, and cobblestone_wall dead trees inside the polygon are removed.
  3. Bold ascending spiral levitation vortex (Y=73..87): ONLY large, sculptural, immediately
     readable floating masses — 3 whole uprooted branched dead spruce trees with root balls,
     4 large granite-and-humus boulders, and 1 cohesive torn-off rusted watchtower roof section
     (ZERO tiny light/brown confetti clumps).
  4. Buckled Soviet forestry fire watchtower (пожарная вышка лесхоза) on the NE/east ridge with
     6m horizontal tree clearance: clean uniform Soviet blue-grey cabin (cyan_wool upper walls over
     solid cyan_terracotta rust sill), cohesive rusted nether_bricks roof with jagged western tear
     (ZERO 1x1 checkerboards!), and snapped raidpack:bunker_cable lines.
  5. Crisp 11x3 Soviet Ural/ZIL-131 logging truck (лесовоз) on a level terrace cut into the west
     ravine slope: clean 3-axle black_concrete wheels, uniform cyan_wool hood & cab, recessed glass
     windshield, dark steel stanchions carrying a 3-2-1 pyramid of long spruce_wood logs, plus
     3 parallel spilled logs tumbling into the ravine.
  6. Cold camouflaged stalker artifact-hunter lookout at the SW edge behind a clean straight fallen
     spruce trunk, furnished with verified ZCraft props (exact collision_proxy blocks + dual-checked
     solid flat pads guaranteeing 0 FLOATING and 0 OVERHANG in audit_floating_props.py).

Hard material bans enforced by runtime assertions & pre-stage audit:
  - ZERO blackstone / polished_blackstone (any variant), coal_block, barrel, green_terracotta,
    bone_block, vanilla light sources, vanilla signs, lava, fire, chain, or legacy oak_wood/oak_log.
  - Strictly dry-run by default; `--apply` uses exclusive session.lock, staging to temp dir,
    SHA-256 backup in BACKUPS, read-back verification, refresh_chunk_timestamps, Heightmaps &
    light reset (isLightOn=0, strip SkyLight/BlockLight), and unchanged-world + protected-template
    SHA-256 verification. Never edits raidpack_zones.json or project_y_regions.dat.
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
import zipfile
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
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
ZCRAFT_JAR = next((INSTANCE / "mods").glob("*ZCraft*.jar"))
SHAPE_CACHE_PATH = INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz"
FRAME = "framedblocks:framed_collapsible_block"

# Zone: svalka_dead_grove_carousel_dense (9-vertex polygon)
POLY: list[tuple[int, int]] = [
    (-3930, 1930),
    (-3904, 1930),
    (-3864, 1940),
    (-3844, 1954),
    (-3838, 1966),
    (-3842, 2006),
    (-3854, 2010),
    (-3878, 2004),
    (-3928, 1992),
]

# Allowed work BBOX (inclusive)
X0, X1 = -3942, -3826
Z0, Z1 = 1918, 2022
Y_MIN, Y_MAX = 56, 114

# Vortex gravitational center & nominal semi-axes
CX, CZ = -3884.0, 1970.0
RX, RZ = 44.0, 38.0

# Hard exclusion zones around hero landmarks so trees never grow into structures
WATCHTOWER_CLEAR_BOX = (-3869, -3851, 1953, 1971)  # (x0, x1, z0, z1)
TRUCK_CLEAR_BOX = (-3916, -3894, 1962, 1972)
CAMP_CLEAR_BOX = (-3922, -3907, 1984, 1995)

# Hard-banned block names (zero tolerance)
FORBIDDEN_EXACT = {
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
    "minecraft:cracked_polished_blackstone_bricks",
    "minecraft:chiseled_polished_blackstone",
    "minecraft:gilded_blackstone",
    "minecraft:blackstone_slab",
    "minecraft:blackstone_stairs",
    "minecraft:blackstone_wall",
    "minecraft:polished_blackstone_slab",
    "minecraft:polished_blackstone_stairs",
    "minecraft:polished_blackstone_wall",
    "minecraft:polished_blackstone_brick_slab",
    "minecraft:polished_blackstone_brick_stairs",
    "minecraft:polished_blackstone_brick_wall",
    "minecraft:coal_block",
    "minecraft:barrel",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:redstone_torch",
    "minecraft:redstone_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:jack_o_lantern",
    "minecraft:ochre_froglight",
    "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight",
    "minecraft:light",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:magma_block",
    "minecraft:end_rod",
    "minecraft:beacon",
    "minecraft:crying_obsidian",
    "minecraft:respawn_anchor",
    "minecraft:chain",
    "minecraft:oak_wood",
    "minecraft:oak_log",
    "minecraft:stripped_oak_wood",
    "minecraft:stripped_oak_log",
}

NATURAL_OUTSIDE = {
    "minecraft:air",
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:gravel",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
    "minecraft:sand",
    "minecraft:clay",
    "minecraft:water",
    "minecraft:bedrock",
    "minecraft:deepslate",
    "minecraft:tuff",
    "minecraft:coal_ore",
    "minecraft:iron_ore",
    "minecraft:copper_ore",
    "minecraft:spruce_wood",
    "minecraft:spruce_log",
    "minecraft:spruce_leaves",
    "minecraft:oak_wood",
    "minecraft:oak_log",
    "minecraft:oak_leaves",
    "minecraft:birch_log",
    "minecraft:birch_wood",
    "minecraft:birch_leaves",
    "minecraft:cobblestone_wall",
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:dead_bush",
    "minecraft:red_tulip",
    "minecraft:orange_tulip",
    "minecraft:pink_tulip",
    "minecraft:white_tulip",
    "minecraft:oxeye_daisy",
    "minecraft:cornflower",
    "minecraft:azure_bluet",
    "minecraft:red_mushroom",
    "minecraft:brown_mushroom",
    FRAME,
}

NON_SOLID_SUPPORT = AIR | PLANTS | {
    "minecraft:water",
    "minecraft:snow",
    "minecraft:vine",
    "minecraft:cobweb",
    "minecraft:dead_bush",
    "zcraft_decorations:collision_proxy",
    "raidpack:prop_collider",
}


def in_box(x: int, z: int, box: tuple[int, int, int, int]) -> bool:
    return box[0] <= x <= box[1] and box[2] <= z <= box[3]


def point_in_poly(x: float, z: float) -> bool:
    inside_flag = False
    n = len(POLY)
    for i in range(n):
        ax, az = POLY[i]
        bx, bz = POLY[(i + 1) % n]
        if ((az > z) != (bz > z)) and (x < (bx - ax) * (z - az) / (bz - az) + ax):
            inside_flag = not inside_flag
    return inside_flag


def dist_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> float:
    vx, vz = bx - ax, bz - az
    wx, wz = px - ax, pz - az
    len2 = vx * vx + vz * vz
    if len2 <= 1e-9:
        return math.hypot(px - ax, pz - az)
    t = max(0.0, min(1.0, (wx * vx + wz * vz) / len2))
    return math.hypot(px - (ax + t * vx), pz - (az + t * vz))


def signed_dist_poly(x: float, z: float) -> float:
    """Negative inside POLY, positive outside POLY."""
    d_min = min(
        dist_to_segment(x, z, POLY[i][0], POLY[i][1], POLY[(i + 1) % len(POLY)][0], POLY[(i + 1) % len(POLY)][1])
        for i in range(len(POLY))
    )
    return -d_min if point_in_poly(x, z) else d_min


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
        0.55 * value_noise(x * 0.08, z * 0.08, salt)
        + 0.30 * value_noise(x * 0.19, z * 0.19, salt + 17)
        + 0.15 * value_noise(x * 0.42, z * 0.42, salt + 53)
    )


def warped_radius(x: float, z: float) -> tuple[float, float]:
    """Organic noise-warped normalized radius r and angle around (CX, CZ)."""
    dx = (x - CX) / RX
    dz = (z - CZ) / RZ
    ang = math.atan2(dz, dx)
    warp = (
        1.0
        + 0.12 * math.cos(2.0 * ang - 0.35)
        + 0.09 * math.sin(3.0 * ang + 0.70)
        + 0.09 * (fbm(x * 0.7, z * 0.7, 19) - 0.5)
    )
    return math.hypot(dx, dz) / max(warp, 0.72), ang


def check_block_allowed(name: str, pos: tuple[int, int, int]):
    if name in FORBIDDEN_EXACT:
        raise AssertionError(f"Forbidden block {name} at {pos}")
    low = name.lower()
    if "blackstone" in low:
        raise AssertionError(f"Forbidden blackstone variant {name} at {pos}")
    if name.startswith("minecraft:") and "sign" in low:
        raise AssertionError(f"Forbidden vanilla sign {name} at {pos}")
    if "lava" in low or "fire" in low:
        raise AssertionError(f"Forbidden lava/fire block {name} at {pos}")


def ensure_minecraft_closed():
    ps = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(ps), "-CheckOnly"],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"Minecraft appears to be running:\n{proc.stdout}\n{proc.stderr}")


class DeadGrovePlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.jar = zipfile.ZipFile(ZCRAFT_JAR, "r")
        self.shapes: dict[str, dict] = json.loads(gzip.decompress(SHAPE_CACHE_PATH.read_bytes()))["entries"]
        self.be_template = self._find_be_template()
        self.living_tree_cols: set[tuple[int, int]] = set()
        self.protected_cols: set[tuple[int, int]] = set()
        self.struct_cols: set[tuple[int, int]] = set()
        self.base_y: dict[tuple[int, int], int] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_h16: dict[tuple[int, int], float] = {}
        self._scan_existing()

    def _find_be_template(self) -> dict:
        for x in range(X0, X0 + 16):
            for z in range(Z0, Z0 + 30):
                for y in range(67, 76):
                    if get(self.view.block((x, y, z)), "Name") == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(be, "id", "") == FRAME:
                            tmpl = copy.deepcopy(be)
                            tmpl["rot_split_line"] = (1, 0)
                            return tmpl
        raise RuntimeError("Could not find framed_collapsible_block BE template near Dead Grove BBOX")

    def _scan_existing(self):
        # 1. Explicitly protect SE neighboring bus wreck / fortified outpost outside polygon
        for x in range(-3837, X1 + 5):
            for z in range(1988, Z1 + 5):
                self.protected_cols.add((x, z))

        # 2. Detect living trees (leaves), non-natural structures outside poly, and non-framed BEs
        non_nat_outside: set[tuple[int, int]] = set()
        for x in range(X0 - 4, X1 + 5):
            for z in range(Z0 - 4, Z1 + 5):
                in_p = point_in_poly(x + 0.5, z + 0.5)
                has_leaves = False
                for y in range(64, 110):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n.endswith("_leaves"):
                        has_leaves = True
                    be = self.view.entities.get((x, y, z))
                    if be and get(be, "id", "") != FRAME:
                        self.protected_cols.add((x, z))
                        if not in_p:
                            non_nat_outside.add((x, z))
                    if not in_p and y >= 66 and n not in NATURAL_OUTSIDE:
                        non_nat_outside.add((x, z))
                if has_leaves:
                    self.living_tree_cols.add((x, z))

        # Protect 2-block margin around living trees and 3-block margin around outside structures
        for x, z in list(self.living_tree_cols):
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        self.protected_cols.add((x + dx, z + dz))
        for x, z in non_nat_outside:
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    if dx * dx + dz * dz <= 10:
                        self.protected_cols.add((x + dx, z + dz))

        # 3. Record existing ground heights (ignoring plants, leaves, and legacy dead-tree wood/walls)
        skip_ground = AIR | PLANTS | {
            "minecraft:oak_wood",
            "minecraft:oak_log",
            "minecraft:spruce_wood",
            "minecraft:spruce_log",
            "minecraft:birch_log",
            "minecraft:birch_wood",
            "minecraft:cobblestone_wall",
            "minecraft:cobweb",
        }
        for x in range(X0 - 3, X1 + 4):
            for z in range(Z0 - 3, Z1 + 4):
                for y in range(95, 58, -1):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n in skip_ground or n.endswith("_leaves"):
                        continue
                    self.base_y[(x, z)] = y
                    break
                if (x, z) not in self.base_y:
                    self.base_y[(x, z)] = 68

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Out of BBOX bounds: {pos}"
        assert Y_MIN <= y <= Y_MAX, f"Y out of bounds: {pos}"
        assert (x, z) not in self.protected_cols, f"Protected column touched: {pos}"
        new_n = get(block, "Name")
        check_block_allowed(new_n, pos)
        orig = self.view.block(pos)
        orig_n = get(orig, "Name")
        assert not orig_n.startswith("raidpack:") and not orig_n.startswith("examplemod:"), f"Mod block protected at {pos}"
        assert not orig_n.endswith("_leaves"), f"Living leaves protected at {pos}"
        old_be = self.view.entities.get(pos)
        if old_be is not None and get(old_be, "id", "") != FRAME:
            raise AssertionError(f"Protected BE {get(old_be, 'id', '')} at {pos}")
        if orig == block and old_be == entity:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity is not None:
            self.bes[pos] = copy.deepcopy(entity)

    def emit_framed(self, x: int, y: int, z: int, offsets: list[int], camo_mat: str):
        assert all(0 <= o <= 16 for o in offsets), f"Bad offsets {offsets} at {(x, y, z)}"
        check_block_allowed(f"minecraft:{camo_mat}", (x, y, z))
        camo = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
        if all(o == 16 for o in offsets):
            self.put((x, y, z), state("air"))
            self.put((x, y - 1, z), camo)
            return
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

    # ------------------------------------------------------------------
    # PHASE 1: SEAMLESS ORGANIC RAVINE & 4 SPIRAL RIDGES (SINGLE-LAYER FRAMEDBLOCKS)
    # ------------------------------------------------------------------
    def _ravine_delta(self, vx: float, vz: float) -> float:
        """Continuous target height delta (blocks) added ON TOP of natural Laplace-interpolated ground.
        Fades smoothly to 0 well inside the wavy organic editable boundary so ZERO seam appears on grass!
        """
        r, ang = warped_radius(vx, vz)
        sd = signed_dist_poly(vx, vz)
        if r >= 0.98 or sd >= 2.0:
            return 0.0

        # Smooth double-feathered organic fade (both radial and polygon-interior) -> 0 well before boundary!
        r_fade = 1.0 if r < 0.64 else max(0.0, 0.5 * (1.0 + math.cos(math.pi * (r - 0.64) / 0.34)))
        sd_fade = 1.0 if sd < -5.5 else max(0.0, 0.5 * (1.0 + math.cos(math.pi * (sd + 5.5) / 7.5)))
        fade = r_fade * sd_fade
        if fade <= 1e-4:
            return 0.0

        # 1. Deep natural bowl-shaped gravitational chasm at the center (-6.2m below natural floor -> Y~62.5)
        eye = -6.2 * math.exp(-((r / 0.28) ** 2.1))

        # 2. 4 asymmetric uplifted earth-and-root ridges around r ~ 0.50 separated by 4 wide bolt-throw gullies:
        #    SW hunter gully (+2.28), NW logging trail (-2.42), NE ridge gap (-0.55), SE exit (+0.78)
        gully_angles = (2.28, -2.42, -0.55, 0.78)
        gully_cut = 1.0
        for ga in gully_angles:
            da = math.atan2(math.sin(ang - ga), math.cos(ang - ga))
            gully_cut *= 1.0 - 0.88 * math.exp(-((da / 0.34) ** 2))

        ridge_band = math.exp(-(((r - 0.50) / 0.15) ** 2))
        ridge_var = 0.84 + 0.28 * math.sin(2.0 * ang + 0.65) + 0.20 * (fbm(vx * 1.3, vz * 1.3, 41) - 0.5)
        ridge = 4.6 * ridge_band * gully_cut * max(0.50, ridge_var)

        # 3. Gentle clockwise spiral drag troughs through r ~ 0.38..0.82
        spiral_phase = 3.0 * ang - 5.2 * r + 0.4
        scar = -0.60 * (0.5 + 0.5 * math.cos(spiral_phase)) * math.exp(-(((r - 0.60) / 0.20) ** 2))

        # 4. Walkable SW entry ramp into the ravine
        da_sw = math.atan2(math.sin(ang - 2.28), math.cos(ang - 2.28))
        sw_ramp = 1.35 * math.exp(-((da_sw / 0.30) ** 2)) * math.exp(-(((r - 0.28) / 0.14) ** 2))

        # 5. Subtle organic forest-floor undulation
        micro = 0.45 * (fbm(vx * 1.15, vz * 1.15, 83) - 0.5) * (1.0 - 0.4 * min(r, 1.0))

        return (eye + ridge + scar + sw_ramp + micro) * fade

    def build_ravine_terrain(self):
        # 1. Wavy organic editable footprint: strictly inside POLY plus wavy 2..5.5m organic feather,
        #    NEVER reaching the straight BBOX lines (X0..X1, Z0..Z1)!
        editable: set[tuple[int, int]] = set()
        for x in range(X0 + 3, X1 - 2):
            for z in range(Z0 + 3, Z1 - 2):
                if (x, z) in self.protected_cols:
                    continue
                sd = signed_dist_poly(x + 0.5, z + 0.5)
                wavy_margin = 3.6 + 2.4 * (fbm(x * 0.45, z * 0.45, 505) - 0.5)
                if sd <= wavy_margin:
                    editable.add((x, z))

        # 2. Wipe all legacy oak_wood, oak_log, cobblestone_wall, plants & flat gravel inside editable
        for x, z in editable:
            for y in range(60, 100):
                n = self.name((x, y, z))
                if n != "minecraft:air":
                    self.put((x, y, z), state("air"))

        # Sweep any overhanging old dead-tree oak_wood/cobblestone_wall just outside editable (NOT living trees!)
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if (x, z) in editable or (x, z) in self.protected_cols or (x, z) in self.living_tree_cols:
                    continue
                if signed_dist_poly(x + 0.5, z + 0.5) > 9.0:
                    continue
                for y in range(69, 98):
                    n = self.name((x, y, z))
                    if n in ("minecraft:oak_wood", "minecraft:oak_log", "minecraft:cobblestone_wall"):
                        self.put((x, y, z), state("air"))
                        self.features["outer_legacy_deadwood_removed"] += 1

        # 3. Shared-vertex 1/16 heightfield solver anchored seamlessly to outer FramedBlocks terrain
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE
        verts: set[tuple[int, int]] = set()
        for x, z in editable:
            for cdx, cdz in corners:
                verts.add((x + cdx, z + cdz))

        v_fixed: dict[tuple[int, int], float] = {}

        def outer_vertex_h16(vx: int, vz: int) -> float:
            vals = []
            for cdx, cdz in corners:
                cx_i, cz_i = vx - cdx, vz - cdz
                if (cx_i, cz_i) not in editable:
                    gy = self.base_y.get((cx_i, cz_i), 70)
                    b = self.view.block((cx_i, gy, cz_i))
                    if get(b, "Name") == FRAME:
                        be = self.view.entities.get((cx_i, gy, cz_i), {})
                        if get(be, "face", 1) == 1 and "offsets" in be:
                            off = get(be, "offsets", 0)
                            ci = corners.index((cdx, cdz))
                            vals.append(float(16 * (gy + 1) - ((off >> (5 * ci)) & 31)))
                            continue
                    vals.append(float(16 * (gy + 1)))
            return sum(vals) / len(vals) if vals else 16.0 * 71.0

        # Initialize natural baseline height from existing ground, then Laplace-relax so outer seam is 100% seamless!
        v_natural: dict[tuple[int, int], float] = {}
        for vx, vz in verts:
            touches_outer = any((vx - cdx, vz - cdz) not in editable for cdx, cdz in corners)
            if touches_outer:
                h = outer_vertex_h16(vx, vz)
                v_fixed[(vx, vz)] = h
                v_natural[(vx, vz)] = h
            else:
                gy = self.base_y.get((vx, vz), 68)
                v_natural[(vx, vz)] = float(16 * (gy + 1))

        free_v = sorted(v for v in v_natural if v not in v_fixed)
        # Smooth natural baseline across the hollow (eliminates any stepped shelf between Y=68 hollow & Y=71 rim!)
        for _ in range(32):
            nxt = dict(v_natural)
            for vx, vz in free_v:
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in (
                    (1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                    (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0),
                ):
                    nv = (vx + dx, vz + dz)
                    if nv in v_natural:
                        s_num += w * v_natural[nv]
                        s_den += w
                nxt[(vx, vz)] = s_num / max(s_den, 1e-6)
            v_natural = nxt

        # Add our sculpted ravine delta smoothly ON TOP of the natural baseline
        v_target: dict[tuple[int, int], float] = {}
        for vx, vz in verts:
            if (vx, vz) in v_fixed:
                v_target[(vx, vz)] = v_fixed[(vx, vz)]
            else:
                v_target[(vx, vz)] = v_natural[(vx, vz)] + 16.0 * self._ravine_delta(float(vx), float(vz))

        # Gentle interior smoothing for silky single-layer FramedBlocks slopes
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

        # Strict max edge jump <= 8/16 so every cell fits cleanly in a single FramedBlocks layer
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

        # 4. Macro-scale cohesive geology map:
        #    - Organic deep pit with 2 asymmetric curved fracture creases (NO artificial X-cross!)
        #    - Exposed grey stone/andesite ONLY on steep INNER pit walls (r < 0.48), NOT on outer SW rim!
        #    - Non-grass soil strictly inside wavy organic radial mask (r < 0.78) so ZERO rectangular seam on grass!
        raw_mat: dict[tuple[int, int], str] = {}
        cell_geom: dict[tuple[int, int], tuple[int, list[int], float]] = {}

        for x, z in sorted(editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in corners]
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
            avg_y = sum(hs) / (4.0 * 16.0) - 1.0
            cell_geom[(x, z)] = (top_y, offsets, avg_y)

            r, ang = warped_radius(float(x), float(z))
            slope_16 = max(hs) - min(hs)
            n_macro = fbm(x * 0.36, z * 0.36, 131)
            n_band = fbm(x * 0.22, z * 0.22, 313)
            spiral_val = 0.5 + 0.5 * math.cos(3.0 * ang - 4.8 * r + 0.5)

            # 2 organic, asymmetric winding dark rock crevices ONLY at the very bottom of the chasm (avg_y < 65.0)
            crack_noise = 0.28 * (fbm(x * 0.85, z * 0.85, 617) - 0.5)
            crevice_hit = False
            if r < 0.24 and avg_y < 65.2:
                # Single sinuous S-shaped geological fault curving WNW -> ESE + one short NNE spur
                d1 = abs(math.sin(ang - (0.35 + 1.4 * r + crack_noise))) * max(r, 0.04)
                d2 = abs(math.atan2(math.sin(ang - (-1.35 + 1.1 * r + crack_noise)), math.cos(ang - (-1.35 + 1.1 * r + crack_noise)))) * max(r, 0.04)
                if d1 < 0.015 or (r > 0.06 and r < 0.19 and d2 < 0.014):
                    crevice_hit = True

            if crevice_hit:
                mat = "obsidian" if n_macro < 0.58 else "netherrack"
            elif avg_y < 65.6 and r < 0.34:
                # Deep torn wet slate & dark forest mud pit bowl
                if n_macro < 0.45:
                    mat = "andesite"
                elif n_band < 0.62:
                    mat = "clay"
                else:
                    mat = "podzol"
            elif r < 0.48 and slope_16 >= 6 and avg_y < 69.8:
                # Exposed fractured granite ONLY on steep INNER pit cliffs (never on outer SW rim!)
                mat = "andesite" if n_macro < 0.58 else "podzol"
            elif r < 0.54:
                # Walkable inner ravine gullies & damp humus
                mat = "podzol" if n_macro < 0.58 else ("coarse_dirt" if n_band < 0.78 else "gravel")
            elif r < 0.74 and (spiral_val > 0.68 or avg_y > 71.2):
                # Natural organic forest-floor humus tongues fading smoothly into grass (ZERO straight border!)
                mat = "podzol" if n_band < 0.58 else "coarse_dirt"
            else:
                mat = "grass_block"
            raw_mat[(x, z)] = mat

        # 2-pass 3x3 majority speckle cleaner
        clean_mat = dict(raw_mat)
        for _ in range(2):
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
                same = sum(1 for nm in nbs if nm == m)
                if same <= 2:
                    nxt_mat[(x, z)] = Counter(nbs).most_common(1)[0][0]
            clean_mat = nxt_mat

        # Emit single-layer FramedBlocks terrain + solid subterranean fill
        for x, z in sorted(editable):
            top_y, offsets, _ = cell_geom[(x, z)]
            for fy in range(60, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else "dirt"))
            self.emit_framed(x, top_y, z, offsets, clean_mat[(x, z)])
            eff_y = top_y - 1 if all(o == 16 for o in offsets) else top_y
            self.final_y[(x, z)] = eff_y
            self.final_h16[(x, z)] = 16.0 * (top_y + 1) - sum(offsets) / 4.0
            self.features["terrain_cells"] += 1

        self.features["ravine_sculpted"] = 1

    # ------------------------------------------------------------------
    # PHASE 2: MONUMENTAL TWISTED DEAD SPRUCE TREES (THICK 6-CONNECTED + REAL BOUGHS!)
    # ------------------------------------------------------------------
    def _can_place_tree_voxel(self, x: int, y: int, z: int) -> bool:
        if not (X0 + 2 <= x <= X1 - 2 and Z0 + 2 <= z <= Z1 - 2 and Y_MIN <= y <= Y_MAX - 2):
            return False
        if (x, z) in self.protected_cols:
            return False
        # Strictly keep all tree trunks & branches clear of watchtower, logging truck, and SW camp!
        if in_box(x, z, WATCHTOWER_CLEAR_BOX) or in_box(x, z, TRUCK_CLEAR_BOX) or in_box(x, z, CAMP_CLEAR_BOX):
            return False
        return True

    def _place_bough(
        self,
        ox: int,
        oy: int,
        oz: int,
        dir_x: float,
        dir_z: float,
        length: int,
        droop: float,
        rng: random.Random,
    ):
        """Place a sturdy, unmistakable 6-connected broken spruce_wood branch angling slightly
        outward/downward like a real dead spruce bough (NO thin invisible 1-block fence dots!).
        """
        mag = max(math.hypot(dir_x, dir_z), 1e-4)
        ux, uz = dir_x / mag, dir_z / mag
        prev = (ox, oy, oz)
        axis_main = "x" if abs(ux) >= abs(uz) else "z"
        for step in range(1, length + 1):
            bx = int(round(ox + ux * step))
            bz = int(round(oz + uz * step))
            by = int(round(oy + droop * step))
            # 6-connected step bridge so branch never detaches diagonally
            if abs(bx - prev[0]) + abs(by - prev[1]) + abs(bz - prev[2]) > 1:
                bridge = (bx, prev[1], prev[2])
                if self._can_place_tree_voxel(*bridge):
                    self.put(bridge, state("spruce_wood", axis="x"))
                if abs(by - prev[1]) + abs(bz - prev[2]) > 1:
                    bridge2 = (bx, prev[1], bz)
                    if self._can_place_tree_voxel(*bridge2):
                        self.put(bridge2, state("spruce_wood", axis="z"))
            if not self._can_place_tree_voxel(bx, by, bz):
                break
            self.put((bx, by, bz), state("spruce_wood", axis=axis_main))
            # Secondary fork twig on longer boughs
            if step == 2 and length >= 3 and rng.random() < 0.70:
                tx_i = bx + (0 if abs(ux) >= abs(uz) else (1 if rng.random() < 0.5 else -1))
                tz_i = bz + ((1 if rng.random() < 0.5 else -1) if abs(ux) >= abs(uz) else 0)
                if self._can_place_tree_voxel(tx_i, by, tz_i):
                    self.put((tx_i, by, tz_i), state("spruce_wood", axis="z" if axis_main == "x" else "x"))
            prev = (bx, by, bz)
        # Optional snapped twig tip
        tip_x = int(round(ox + ux * (length + 1)))
        tip_z = int(round(oz + uz * (length + 1)))
        tip_y = int(round(oy + droop * (length + 1)))
        if rng.random() < 0.55 and self._can_place_tree_voxel(tip_x, tip_y, tip_z):
            if abs(tip_x - prev[0]) + abs(tip_y - prev[1]) + abs(tip_z - prev[2]) == 1:
                self.put((tip_x, tip_y, tip_z), state("spruce_fence", waterlogged="false"))

    def _place_spruce_tree(
        self,
        bx: int,
        bz: int,
        height: float,
        inward_lean: float,
        swirl_lean: float,
        is_giant: bool,
        seed: int,
    ) -> bool:
        """Build a monumental, thick, vertically overlapping 6-connected bent dead spruce tree
        (100% minecraft:spruce_wood) with flared root buttresses and 4..7 broken spruce boughs.
        """
        if (bx, bz) not in self.final_y or not self._can_place_tree_voxel(bx, 72, bz):
            return False
        if (bx, bz) in self.struct_cols:
            return False
        rng = random.Random(seed)
        y0 = self.final_y[(bx, bz)]

        # Inward radial unit vector toward (CX, CZ) & clockwise tangential unit vector
        vx, vz = CX - bx, CZ - bz
        mag = max(math.hypot(vx, vz), 1.0)
        ux, uz = vx / mag, vz / mag
        tx, tz = -uz, ux

        # 1. Grounded 2x2 root core + 4-way flaring root claws embedded cleanly into the slope
        base_core = [(0, 0), (1, 0), (0, 1), (1, 1)] if is_giant else [(0, 0), (1, 0), (0, 1)]
        for rdx, rdz in base_core:
            rx, rz = bx + rdx, bz + rdz
            if (rx, rz) in self.final_y and self._can_place_tree_voxel(rx, y0, rz):
                ry = self.final_y[(rx, rz)]
                for fy in range(min(ry, y0) - 2, max(ry, y0) + 1):
                    self.put((rx, fy, rz), state("spruce_wood", axis="y"))
                self.struct_cols.add((rx, rz))

        # Radial surface root claws gripping the earth around the trunk
        root_dirs = [(-1, 0), (2, 0), (0, -1), (1, 2), (-1, 1), (2, 1)] if is_giant else [(-1, 0), (1, 1), (0, -1)]
        for rdx, rdz in root_dirs:
            rx, rz = bx + rdx, bz + rdz
            if (rx, rz) in self.final_y and self._can_place_tree_voxel(rx, y0, rz) and (rx, rz) not in self.struct_cols:
                ry = self.final_y[(rx, rz)]
                if abs(ry - y0) <= 2:
                    self.put((rx, ry, rz), state("spruce_wood", axis="y"))
                    self.put((rx, ry - 1, rz), state("dirt"))
                    if rng.random() < 0.70:
                        self.put((rx, ry + 1, rz), state("spruce_wood", axis="y"))
                    self.struct_cols.add((rx, rz))

        # 2. Layer-by-layer vertically overlapping curved trunk (Y rises monotonically by +1 every slice!)
        #    Guarantees 100% solid 6-connected continuity — ZERO corner-only diagonal gaps or spider legs!
        h_int = int(round(height))
        prev_cx, prev_cz = bx, bz
        branch_nodes: list[tuple[int, int, int, float]] = []

        for dy in range(1, h_int + 1):
            t = dy / float(h_int)
            # Graceful, believable wind-bent curve: upright lower half, moderate progressive bend upward
            bend = (t ** 2.0) * inward_lean
            swirl = (t ** 1.8) * swirl_lean
            cx_i = int(round(bx + ux * bend + tx * swirl))
            cz_i = int(round(bz + uz * bend + tz * swirl))
            # Clamp single-layer lateral shift to <= 1 block in X and Z so trunk stays thick & continuous!
            cx_i = max(prev_cx - 1, min(prev_cx + 1, cx_i))
            cz_i = max(prev_cz - 1, min(prev_cz + 1, cz_i))
            sy = y0 + dy
            if not self._can_place_tree_voxel(cx_i, sy, cz_i):
                break

            # Cross-section radius tapers naturally with height
            if is_giant:
                if t < 0.25:
                    ring = [(0, 0), (1, 0), (0, 1), (1, 1)]
                elif t < 0.58:
                    ring = [(0, 0), (1, 0), (0, 1)]
                elif t < 0.84:
                    # 2-block overlapping spine aligned with lean direction
                    ox_2 = 1 if ux >= 0 else -1
                    ring = [(0, 0), (ox_2, 0)] if abs(ux) >= abs(uz) else [(0, 0), (0, 1 if uz >= 0 else -1)]
                else:
                    ring = [(0, 0)]
            else:
                if t < 0.35:
                    ring = [(0, 0), (1, 0), (0, 1)]
                elif t < 0.72:
                    ring = [(0, 0), (1 if ux >= 0 else -1, 0)]
                else:
                    ring = [(0, 0)]

            # Always overlap the previous layer's center column when shifting laterally!
            if (cx_i != prev_cx or cz_i != prev_cz) and (prev_cx - cx_i, prev_cz - cz_i) not in ring:
                if self._can_place_tree_voxel(prev_cx, sy, prev_cz):
                    self.put((prev_cx, sy, prev_cz), state("spruce_wood", axis="y"))
                if self._can_place_tree_voxel(cx_i, sy - 1, cz_i) and dy > 1:
                    self.put((cx_i, sy - 1, cz_i), state("spruce_wood", axis="y"))

            for ox_r, oz_r in ring:
                qx, qz = cx_i + ox_r, cz_i + oz_r
                if self._can_place_tree_voxel(qx, sy, qz):
                    self.put((qx, sy, qz), state("spruce_wood", axis="y"))
                    self.struct_cols.add((qx, qz))

            if 0.32 <= t <= 0.88:
                branch_nodes.append((cx_i, sy, cz_i, t))
            prev_cx, prev_cz = cx_i, cz_i

        # 3. Sculpted asymmetric broken spruce boughs (5..7 on giants, 3..5 on outer spruces!)
        target_boughs = rng.randint(5, 7) if is_giant else rng.randint(3, 5)
        if branch_nodes:
            stride = max(1, len(branch_nodes) // target_boughs)
            base_ang = rng.uniform(0.0, math.tau)
            placed_b = 0
            for idx_b in range(0, len(branch_nodes), stride):
                if placed_b >= target_boughs:
                    break
                nx, ny, nz, tb = branch_nodes[idx_b]
                # Golden-angle azimuthal spread biased gently toward inward/clockwise wind sweep
                ang_b = base_ang + placed_b * 2.39996 + rng.uniform(-0.35, 0.35)
                bdx = math.cos(ang_b) + 0.38 * ux + 0.25 * tx
                bdz = math.sin(ang_b) + 0.38 * uz + 0.25 * tz
                # Spruce boughs are longer lower down (3..4m) and shorter near crown tip (2m), drooping gently!
                b_len = (4 if tb < 0.55 else (3 if tb < 0.76 else 2)) if is_giant else (3 if tb < 0.62 else 2)
                droop = -0.35 if tb < 0.68 else 0.10
                self._place_bough(nx, ny, nz, bdx, bdz, b_len, droop, rng)
                placed_b += 1

        return True

    def build_gravitational_crown(self):
        # 1. 10 Monumental Overarching Crown Giants (strictly clear of watchtower, truck, camp, gullies!)
        crown_giants = [
            # North ridge arc
            (-3898, 1948, 16.5, 5.8, 3.0, 101),
            (-3884, 1945, 18.0, 6.4, 3.4, 102),
            (-3870, 1946, 15.5, 5.4, 2.8, 103),
            # SE/South ridge arc (well clear of watchtower at -3861..-3857, 1960..1964!)
            (-3860, 1980, 16.8, 5.8, 3.0, 105),
            (-3870, 1990, 15.8, 5.4, 2.8, 106),
            (-3883, 1994, 17.5, 6.2, 3.2, 107),
            (-3896, 1991, 15.0, 5.2, 2.6, 108),
            # West/NW ridge flanking the logging truck (leaving W slope & SW camp wide open!)
            (-3908, 1978, 16.0, 5.6, 2.8, 109),
            (-3908, 1955, 17.0, 6.0, 3.0, 110),
            (-3878, 1949, 13.5, 4.8, 2.4, 112),
        ]
        for bx, bz, h, in_l, sw_l, sd in crown_giants:
            if self._place_spruce_tree(bx, bz, h, in_l, sw_l, True, sd):
                self.features["crown_giant_spruces"] += 1

        # 2. 12 Outer Twisted Branched Dead Spruces (8..13m tall) framing the Dead Grove hollow
        outer_spruces = [
            (-3922, 1944, 10.5, 3.2, 1.6, 201),
            (-3912, 1938, 11.5, 3.6, 1.8, 202),
            (-3896, 1936, 12.0, 3.8, 2.0, 203),
            (-3880, 1938, 9.8, 3.0, 1.5, 204),
            (-3862, 1944, 11.2, 3.5, 1.8, 205),
            (-3847, 1975, 12.2, 3.8, 2.0, 207),
            (-3849, 1988, 10.0, 3.2, 1.6, 208),
            (-3860, 2001, 11.0, 3.4, 1.8, 209),
            (-3875, 2001, 10.2, 3.2, 1.6, 210),
            (-3892, 1999, 11.8, 3.6, 1.9, 211),
            (-3923, 1976, 11.0, 3.4, 1.8, 213),
            (-3923, 1958, 10.4, 3.2, 1.6, 214),
        ]
        for bx, bz, h, in_l, sw_l, sd in outer_spruces:
            if self._place_spruce_tree(bx, bz, h, in_l, sw_l, False, sd):
                self.features["outer_dead_spruces"] += 1

        # 3. 5 Clean Straight Axis-Aligned Grounded Fallen Dead Spruce Trunks (ZERO jagged diagonal stubs!)
        fallen_specs = [
            # Clean straight cover log shielding north side of SW hunter camp (X=-3915..-3910, Z=1985)
            (-3915, 1985, 1, 0, 6, True),
            # NW logging trail windthrow
            (-3917, 1950, 1, 0, 5, True),
            # North ridge windthrow
            (-3891, 1941, 1, 0, 6, False),
            # East ravine slope windthrow (well south of watchtower!)
            (-3853, 1980, 0, 1, 6, True),
            # South ridge windthrow
            (-3887, 1997, 1, 0, 6, False),
        ]
        for fx, fz, step_x, step_z, length, has_roots in fallen_specs:
            cols = [(fx + i * step_x, fz + i * step_z) for i in range(length)]
            if any(c not in self.final_y or c in self.protected_cols or c in self.struct_cols for c in cols):
                continue
            ys = [self.final_y[c] for c in cols]
            if max(ys) - min(ys) > 2:
                continue
            axis = "x" if step_x != 0 else "z"
            for i, (cx_i, cz_i) in enumerate(cols):
                ly = self.final_y[(cx_i, cz_i)] + 1
                self.put((cx_i, ly - 1, cz_i), state("podzol" if i % 2 == 0 else "coarse_dirt"))
                self.put((cx_i, ly, cz_i), state("spruce_wood", axis=axis))
                self.struct_cols.add((cx_i, cz_i))
            if has_roots:
                rx, rz = cols[0]
                ry = self.final_y[(rx, rz)] + 1
                for rdx, rdy, rdz in ((0, 1, 0), (0, 1, 1 if axis == "x" else 0), (1 if axis == "z" else 0, 0, 1 if axis == "x" else 0)):
                    qx, qy, qz = rx + rdx, ry + rdy, rz + rdz
                    if (qx, qz) not in self.protected_cols and X0 + 1 <= qx <= X1 - 1 and Z0 + 1 <= qz <= Z1 - 1:
                        self.put((qx, qy, qz), state("spruce_wood", axis="y"))
            self.features["fallen_spruce_trunks"] += 1

    # ------------------------------------------------------------------
    # PHASE 3: BOLD ASCENDING SPIRAL LEVITATION VORTEX (ZERO TINY CONFETTI CLUMPS!)
    # ------------------------------------------------------------------
    def build_levitation_vortex(self):
        # 1. 4 Large, Sculptural Floating Granite-and-Humus Boulders (Y=73..86, 18..26 blocks each)
        boulder_centers = [
            (-3893, 73, 1966, 2.3, 1.6, 701),
            (-3876, 77, 1963, 2.4, 1.7, 702),
            (-3878, 81, 1978, 2.2, 1.6, 703),
            (-3891, 85, 1974, 2.1, 1.5, 704),
        ]
        for idx, (icx, icy, icz, rx, ry, seed) in enumerate(boulder_centers):
            rng = random.Random(seed)
            for dx in range(-3, 4):
                for dy in range(-2, 3):
                    for dz in range(-3, 4):
                        qx, qy, qz = icx + dx, icy + dy, icz + dz
                        if (qx, qz) in self.protected_cols:
                            continue
                        d = math.hypot(math.hypot(dx / rx, dz / rx), dy / ry)
                        jitter = 0.22 * (det_hash(qx, qz, 730 + dy * 13 + idx) - 0.5)
                        if d + jitter > 1.0:
                            continue
                        if dy >= 1:
                            # Forest humus cap on top of floating rock chunk
                            self.put((qx, qy, qz), state("podzol" if (dx + dz) % 3 != 0 else "coarse_dirt"))
                        elif dy == -2:
                            self.put((qx, qy, qz), state("andesite_wall", up="true", waterlogged="false"))
                        else:
                            self.put((qx, qy, qz), state("andesite" if det_hash(qx, qz, 760 + idx) < 0.72 else "stone"))
                            if dy == -1 and abs(dx) <= 1 and abs(dz) <= 1 and rng.random() < 0.35:
                                self.put((qx, qy - 1, qz), state("spruce_fence", waterlogged="false"))
            self.features["floating_earth_boulders"] += 1

        # 2. 3 Whole Uprooted Branched Dead Spruce Trees hovering diagonally in the spiral (Y=75..87)
        uprooted_trees = [
            # (start_x, start_y, start_z, dx, dy, dz, length, seed) — thick root ball at start!
            (-3892, 75, 1974, 0.90, 0.35, -0.50, 9, 801),
            (-3876, 79, 1966, -0.82, 0.36, 0.65, 9, 802),
            (-3888, 84, 1976, 0.68, 0.30, -0.78, 8, 803),
        ]
        for idx, (sx, sy, sz, vx, vy, vz, length, seed) in enumerate(uprooted_trees):
            rng = random.Random(seed)
            # Thick 3D gnarled root ball with clinging humus & hanging roots
            for rdx in (-1, 0, 1):
                for rdy in (-1, 0, 1):
                    for rdz in (-1, 0, 1):
                        if abs(rdx) + abs(rdy) + abs(rdz) > 2:
                            continue
                        rx, ry, rz = sx + rdx, sy + rdy, sz + rdz
                        if (rx, rz) in self.protected_cols:
                            continue
                        if rdy == 1 and (rdx == 0 or rdz == 0):
                            self.put((rx, ry, rz), state("podzol"))
                        elif rdy == -1 and abs(rdx) + abs(rdz) == 1:
                            self.put((rx, ry, rz), state("spruce_fence", waterlogged="false"))
                        else:
                            self.put((rx, ry, rz), state("spruce_wood", axis="y"))

            # Continuous 6-connected floating spruce trunk with visible broken boughs!
            axis = "x" if abs(vx) >= abs(vz) else "z"
            prev = (sx, sy, sz)
            for i in range(1, length + 1):
                tx_i = int(round(sx + vx * i))
                ty_i = int(round(sy + vy * i))
                tz_i = int(round(sz + vz * i))
                if (tx_i, tz_i) in self.protected_cols:
                    continue
                # Full 6-connected Manhattan bridge from prev -> (tx_i, ty_i, tz_i)
                cx_b, cy_b, cz_b = prev
                while (cx_b, cy_b, cz_b) != (tx_i, ty_i, tz_i):
                    if cx_b != tx_i:
                        cx_b += 1 if tx_i > cx_b else -1
                    elif cz_b != tz_i:
                        cz_b += 1 if tz_i > cz_b else -1
                    elif cy_b != ty_i:
                        cy_b += 1 if ty_i > cy_b else -1
                    if (cx_b, cz_b) not in self.protected_cols:
                        self.put((cx_b, cy_b, cz_b), state("spruce_wood", axis=axis))
                # 2-block 6-connected broken spruce_wood boughs so floating trees read unmistakably as uprooted spruces!
                if i in (3, 5, 7):
                    side = 1 if (i + idx) % 2 == 0 else -1
                    bx_d = 0 if axis == "x" else side
                    bz_d = side if axis == "x" else 0
                    b_axis = "z" if axis == "x" else "x"
                    q1 = (tx_i + bx_d, ty_i, tz_i + bz_d)
                    if (q1[0], q1[2]) not in self.protected_cols:
                        self.put(q1, state("spruce_wood", axis=b_axis))
                    q2 = (tx_i + bx_d * 2, ty_i, tz_i + bz_d * 2)
                    if (q2[0], q2[2]) not in self.protected_cols:
                        self.put(q2, state("spruce_wood", axis=b_axis))
                        if rng.random() < 0.55:
                            self.put((q2[0], q2[1] + 1, q2[2]), state("spruce_wood", axis="y"))
                prev = (tx_i, ty_i, tz_i)
            self.features["floating_uprooted_trees"] += 1

        # 3. 1 Cohesive Torn-Off Watchtower Rusted Roof Section hovering just west of watchtower (Y=82)
        #    Solid rusted nether_bricks panel + spruce_wood rafters underneath — ZERO light/dark checkerboard!
        rx0, ry0, rz0 = -3870, 82, 1964
        for dx in range(4):
            for dz in range(3):
                if dx == 0 and dz == 0:
                    continue
                qx, qy, qz = rx0 + dx, ry0 + (1 if dx >= 2 else 0), rz0 + dz
                if (qx, qz) in self.protected_cols:
                    continue
                self.put((qx, qy, qz), state("nether_bricks"))
                if dz in (0, 2) and dx in (1, 2):
                    self.put((qx, qy - 1, qz), state("spruce_wood", axis="x"))
        self.features["floating_roof_section"] += 1

    # ------------------------------------------------------------------
    # PHASE 4: BUCKLED SOVIET FORESTRY WATCHTOWER (UNIFIED PALETTE, ZERO CHECKERBOARD!)
    # ------------------------------------------------------------------
    def build_forestry_watchtower(self):
        """Dilapidated Soviet timber-and-steel forestry fire watchtower leaning WSW into the vortex.
        Strict cohesive palette:
          - Footings: stone / gray_wool / andesite
          - Lattice legs: spruce_wood + redstone_ore corner brackets + iron_bars X-bracing
          - Catwalk deck: uniform cyan_terracotta + nether_bricks rim + broken iron_bars railing
          - Cabin: solid cyan_terracotta lower rust sill + uniform cyan_wool Soviet blue-grey walls
            + broken glass_pane windows (ZERO 1x1 checkerboard speckle!)
          - Roof: uniform dark rusted metal nether_bricks + stone_brick_slab ridge cap with jagged
            western tear facing the vortex (ZERO 1x1 brown/white checkerboard!)
          - Snapped power cables: raidpack:bunker_cable (ZERO minecraft:chain!)
        """
        bx0, bz0 = -3861, 1960  # 5x5 base footprint: X[-3861..-3857], Z[1960..1964]
        for x in range(bx0 - 1, bx0 + 6):
            for z in range(bz0 - 1, bz0 + 6):
                if (x, z) in self.protected_cols:
                    return

        corner_ys = [self.final_y.get((bx0 + dx, bz0 + dz), 71) for dx in (0, 4) for dz in (0, 4)]
        y_base = min(corner_ys) + 1

        # 1. Concrete foundation footings & compacted gravel pad under tower
        for dx in range(5):
            for dz in range(5):
                x, z = bx0 + dx, bz0 + dz
                is_corner = dx in (0, 4) and dz in (0, 4)
                for fy in range(y_base - 4, y_base):
                    self.put((x, fy, z), state("andesite" if is_corner else "dirt"))
                for cy in range(y_base, y_base + 16):
                    self.put((x, cy, z), state("air"))
                if is_corner:
                    self.put((x, y_base, z), state("gray_wool"))
                    self.put((x, y_base + 1, z), state("stone"))
                else:
                    self.put((x, y_base - 1, z), state("gravel"))
                self.final_y[(x, z)] = y_base - 1
                self.struct_cols.add((x, z))

        # 2. 4 Leaning Timber-and-Steel Lattice Legs (leaning WSW: -2 in X, +1 in Z over 8m)
        def lean_shift(h: int) -> tuple[int, int]:
            sx = -1 if h >= 3 else 0
            if h >= 6:
                sx = -2
            sz = 1 if h >= 5 else 0
            return sx, sz

        leg_offsets = [(0, 0), (4, 0), (0, 4), (4, 4)]
        for h in range(1, 9):
            sx, sz = lean_shift(h)
            y = y_base + h
            for ldx, ldz in leg_offsets:
                lx, lz = bx0 + ldx + sx, bz0 + ldz + sz
                mat = "redstone_ore" if h in (4, 8) else "spruce_wood"
                props = {"axis": "y"} if mat == "spruce_wood" else {}
                self.put((lx, y, lz), state(mat, **props))
                self.struct_cols.add((lx, lz))
                if h in (3, 6):
                    self.put((lx + 1, y, lz), state("spruce_wood", axis="x"))
                if h == 5:
                    self.put((lx, y, lz - 1), state("spruce_wood", axis="z"))

            if h == 4:
                for i in range(1, 4):
                    self.put((bx0 + i + sx, y, bz0 + sz), state("spruce_wood", axis="x"))
                    self.put((bx0 + i + sx, y, bz0 + 4 + sz), state("spruce_wood", axis="x"))
                    self.put((bx0 + sx, y, bz0 + i + sz), state("spruce_wood", axis="z"))
                    self.put((bx0 + 4 + sx, y, bz0 + i + sz), state("spruce_wood", axis="z"))
            elif h in (2, 3, 5, 6, 7):
                k = ((h - 1) % 3) + 1
                self.put((bx0 + k + sx, y, bz0 + sz), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
                self.put((bx0 + (4 - k) + sx, y, bz0 + 4 + sz), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
                self.put((bx0 + sx, y, bz0 + k + sz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
                self.put((bx0 + 4 + sx, y, bz0 + (4 - k) + sz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))

            if h <= 7:
                self.put((bx0 + 2 + sx, y, bz0 + 2 + sz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))

        # 3. Observation Cabin & Catwalk Deck at y_deck = y_base + 8 (unified Soviet palette!)
        csx, csz = lean_shift(8)
        cx0, cz0 = bx0 + csx, bz0 + csz
        y_deck = y_base + 8

        # Catwalk platform: uniform cyan_terracotta deck with solid nether_bricks edge beam
        for dx in range(-1, 6):
            for dz in range(-1, 6):
                x, z = cx0 + dx, cz0 + dz
                if (x, z) in self.protected_cols:
                    continue
                is_rim = dx in (-1, 5) or dz in (-1, 5)
                if dx == -1 and dz in (1, 2):
                    continue
                self.put((x, y_deck, z), state("nether_bricks" if is_rim else "cyan_terracotta"))
                self.struct_cols.add((x, z))
                if is_rim and not (dx == -1 and dz in (0, 1, 2, 3)):
                    self.put((x, y_deck + 1, z), state("iron_bars", waterlogged="false"))

        # Cabin walls (5x5): solid cyan_terracotta rust sill + uniform cyan_wool Soviet blue-grey walls!
        for dx in range(5):
            for dz in range(5):
                if not (dx in (0, 4) or dz in (0, 4)):
                    continue
                x, z = cx0 + dx, cz0 + dz
                is_corner = dx in (0, 4) and dz in (0, 4)
                if is_corner:
                    self.put((x, y_deck + 1, z), state("redstone_ore"))
                    self.put((x, y_deck + 2, z), state("cyan_terracotta"))
                    self.put((x, y_deck + 3, z), state("cyan_terracotta"))
                else:
                    if dx == 4 and dz == 2:
                        continue  # east doorway
                    # Uniform lower rust sill (y_deck+1)
                    self.put((x, y_deck + 1, z), state("cyan_terracotta"))
                    # Window band (y_deck+2): clear broken glass panes (west side blown out toward vortex)
                    if dx == 0 and dz in (1, 2):
                        pass
                    elif dz in (1, 2, 3) or dx in (1, 2, 3):
                        if not (dx == 0 and dz == 3):
                            self.put((x, y_deck + 2, z), state("glass_pane", waterlogged="false"))
                    # Uniform upper painted fascia in cyan_wool (torn off on NW vortex corner)
                    if not (dx == 0 and dz in (0, 1, 2)):
                        self.put((x, y_deck + 3, z), state("cyan_wool"))

        # Interior observation console
        self.put((cx0 + 1, y_deck + 1, cz0 + 3), state("iron_block"))
        self.put((cx0 + 2, y_deck + 1, cz0 + 3), state("orange_glazed_terracotta", facing="north"))

        # 4. Cohesive Dark Rusted Metal Roof (100% uniform nether_bricks — ZERO 1x1 checkerboard!)
        y_roof = y_deck + 4
        for dx in range(0, 6):
            for dz in range(-1, 6):
                # Overhang 1 block on E/N/S, cleanly ripped off along western vortex side (dx <= 1, dz <= 3)
                if dx == 0 or (dx == 1 and dz in (-1, 0, 1, 2, 3)):
                    continue
                if dz in (-1, 5) and dx == 5:
                    continue
                x, z = cx0 + dx, cz0 + dz
                if (x, z) in self.protected_cols:
                    continue
                if dx == 5 or dz in (-1, 5):
                    self.put((x, y_roof, z), state("nether_brick_slab", type="bottom", waterlogged="false"))
                else:
                    self.put((x, y_roof, z), state("nether_bricks"))
        # Clean pitched upper roof ridge on intact east half
        for dx in (2, 3, 4):
            for dz in (1, 2, 3):
                if dx == 2 and dz == 1:
                    continue
                self.put((cx0 + dx, y_roof + 1, cz0 + dz), state("nether_brick_slab", type="bottom", waterlogged="false"))
        self.put((cx0 + 3, y_roof + 1, cz0 + 2), state("nether_bricks"))
        self.put((cx0 + 3, y_roof + 2, cz0 + 2), state("iron_bars", waterlogged="false"))
        self.put((cx0 + 2, y_roof + 3, cz0 + 2), state("iron_bars", waterlogged="false"))

        # 5. Snapped Power/Telephone Cables using raidpack:bunker_cable (ZERO minecraft:chain!)
        for dy in range(1, 8):
            sy = y_base + dy
            sx_c, sz_c = lean_shift(dy)
            cx_c, cz_c = bx0 + sx_c - 1, bz0 + 4 + sz_c
            if (cx_c, cz_c) not in self.protected_cols and self.name((cx_c, sy, cz_c)) in AIR:
                self.put((cx_c, sy, cz_c), state("raidpack:bunker_cable", axis="y", mount="wall_east"))
        for k in range(1, 4):
            cx_c, cy_c, cz_c = cx0 - k, y_deck - (k // 2), cz0 + 3
            if (cx_c, cz_c) not in self.protected_cols and self.name((cx_c, cy_c, cz_c)) in AIR:
                self.put((cx_c, cy_c, cz_c), state("raidpack:bunker_cable", axis="x", mount="ceiling"))

        self.features["forestry_watchtower"] += 1

    # ------------------------------------------------------------------
    # PHASE 5: CRISP 11x3 SOVIET URAL/ZIL-131 LOGGING TRUCK ON LEVEL WEST TERRACE
    # ------------------------------------------------------------------
    def build_logging_truck(self):
        """Immediately readable 11x3 Soviet Ural/ZIL-131 logging truck (лесовоз) on a clean level
        muddy terrace cut into the west ravine slope (X=-3912..-3902, Z=1965..1967):
          - 3 axles / 6 solid black_concrete tires with clear wheel wells
          - Uniform Soviet blue-grey cyan_wool hood (2m) & cab (2m) + recessed glass_pane windshield
          - Clean cyan_terracotta steel flatbed & cab roof + iron_bars log stanchions
          - Bold 3-2-1 pyramid of long parallel minecraft:spruce_wood logs extending off the rear
            + 3 parallel spilled spruce_wood logs sliding down the ravine slope!
        Strict 4-material discipline (ZERO multicolor pile, ZERO green_terracotta!).
        """
        tx0, tz0 = -3912, 1965  # 11 blocks long (dx=0..10), 3 wide (dz=0..2), nose facing west
        for dx in range(-2, 14):
            for dz in range(-2, 5):
                if (tx0 + dx, tz0 + dz) in self.protected_cols:
                    return

        # Clean level muddy terrace at y_floor = 68 so the entire chassis sits crisp & horizontal!
        y_floor = 68
        yb = y_floor + 1  # Y=69 wheel axle level

        # Level terrace pad (13x5 apron around truck) with smooth dirt fill underneath
        for dx in range(-1, 12):
            for dz in range(-1, 4):
                x, z = tx0 + dx, tz0 + dz
                for fy in range(y_floor - 4, y_floor):
                    self.put((x, fy, z), state("dirt"))
                mat = "gravel" if (0 <= dx <= 10 and dz == 1) else ("podzol" if 0 <= dx <= 10 and 0 <= dz <= 2 else "coarse_dirt")
                self.put((x, y_floor, z), state(mat))
                for cy in range(yb, yb + 7):
                    self.put((x, cy, z), state("air"))
                self.final_y[(x, z)] = y_floor
                self.struct_cols.add((x, z))

        # Build crisp 11x3 Soviet logging truck silhouette
        for dx in range(11):
            x = tx0 + dx
            # Continuous dark steel frame spine at yb
            if 1 <= dx <= 9:
                self.put((x, yb, tz0 + 1), state("cyan_terracotta"))

            # 3 axles (6 solid black_concrete tires at dx=1, 6, 8) with crisp air wheel-wells between!
            if dx in (1, 6, 8):
                self.put((x, yb, tz0), state("black_concrete"))
                self.put((x, yb, tz0 + 2), state("black_concrete"))

            # dx=0: Heavy front bumper + radiator grille
            if dx == 0:
                for dz in range(3):
                    self.put((x, yb, tz0 + dz), state("black_concrete"))
                self.put((x, yb + 1, tz0), state("cyan_wool"))
                self.put((x, yb + 1, tz0 + 1), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
                self.put((x, yb + 1, tz0 + 2), state("cyan_wool"))

            # dx=1..2: Long Soviet ZIL/Ural engine hood (uniform cyan_wool + black fender over front wheel)
            elif dx in (1, 2):
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("cyan_wool"))
                if dx == 2:
                    self.put((x, yb + 2, tz0 + 1), state("stone_brick_slab", type="bottom", waterlogged="false"))

            # dx=3..4: Cab (uniform cyan_wool doors/back wall, glass_pane windshield, flat steel roof)
            elif dx == 3:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("cyan_wool"))
                    self.put((x, yb + 2, tz0 + dz), state("glass_pane", waterlogged="false"))
                    self.put((x, yb + 3, tz0 + dz), state("stone_brick_slab", type="bottom", waterlogged="false"))
            elif dx == 4:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("cyan_wool"))
                    self.put((x, yb + 2, tz0 + dz), state("cyan_wool"))
                    self.put((x, yb + 3, tz0 + dz), state("stone_brick_slab", type="bottom", waterlogged="false"))

            # dx=5..10: Rear logging flatbed + iron stanchions + stacked spruce_wood logs!
            else:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("cyan_terracotta"))
                if dx in (6, 9):
                    self.put((x, yb + 2, tz0), state("iron_bars", waterlogged="false"))
                    self.put((x, yb + 2, tz0 + 2), state("iron_bars", waterlogged="false"))
                    self.put((x, yb + 3, tz0), state("iron_bars", waterlogged="false"))
                    self.put((x, yb + 3, tz0 + 2), state("iron_bars", waterlogged="false"))

        # Stacked 3-2-1 pyramid of long unbroken minecraft:spruce_wood logs on the flatbed (dx=5..11)
        for dx in range(5, 12):
            x = tx0 + dx
            if (x, tz0 + 1) in self.protected_cols:
                continue
            # Lower row (3 wide where not occupied by iron stanchions; center always solid)
            self.put((x, yb + 2, tz0 + 1), state("spruce_wood", axis="x"))
            if dx not in (6, 9) and dx <= 10:
                self.put((x, yb + 2, tz0), state("spruce_wood", axis="x"))
                self.put((x, yb + 2, tz0 + 2), state("spruce_wood", axis="x"))
            # Upper ridge log (dx=5..10)
            if dx <= 10:
                self.put((x, yb + 3, tz0 + 1), state("spruce_wood", axis="x"))

        # 3 Clean Parallel Spilled Spruce Logs sliding directly off the rear bunk down into the ravine!
        for z_off, x_start, length in ((0, 11, 5), (1, 11, 6), (2, 10, 5)):
            cz_i = tz0 + z_off
            for i in range(length):
                cx_i = tx0 + x_start + i
                if (cx_i, cz_i) not in self.final_y or (cx_i, cz_i) in self.protected_cols:
                    continue
                ly = self.final_y[(cx_i, cz_i)] + 1
                self.put((cx_i, ly - 1, cz_i), state("coarse_dirt"))
                self.put((cx_i, ly, cz_i), state("spruce_wood", axis="x"))
                self.struct_cols.add((cx_i, cz_i))

        # Subtle muddy tire tracks uphill behind/west of the truck
        for rx, rz in [
            (tx0 - 2, tz0), (tx0 - 3, tz0), (tx0 - 4, tz0),
            (tx0 - 2, tz0 + 2), (tx0 - 3, tz0 + 2), (tx0 - 4, tz0 + 2),
        ]:
            if (rx, rz) in self.final_y and (rx, rz) not in self.protected_cols:
                gy = self.final_y[(rx, rz)]
                self.put((rx, gy, rz), state("podzol" if (rx + rz) % 2 == 0 else "coarse_dirt"))

        self.features["logging_truck"] += 1

    # ------------------------------------------------------------------
    # PHASE 6: WATERTIGHT SOLID FRAMEDBLOCKS GRANITE OUTCROPS
    # ------------------------------------------------------------------
    def place_framed_boulder(self, cx: int, cz: int, radius: float, seed: int) -> bool:
        rng = random.Random(seed)
        rx = radius * (0.90 if seed % 2 == 0 else 1.12)
        rz = radius * (1.12 if seed % 2 == 0 else 0.90)
        r_int = int(math.ceil(max(rx, rz))) + 1
        fp = []
        ys = []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                if math.hypot(dx / rx, dz / rz) > 1.18:
                    continue
                if (qx, qz) not in self.final_y or (qx, qz) in self.protected_cols or (qx, qz) in self.struct_cols:
                    return False
                if in_box(qx, qz, WATCHTOWER_CLEAR_BOX) or in_box(qx, qz, TRUCK_CLEAR_BOX) or in_box(qx, qz, CAMP_CLEAR_BOX):
                    return False
                fp.append((qx, qz))
                ys.append(self.final_y[(qx, qz)])
        if len(fp) < 9 or max(ys) - min(ys) > 2:
            return False
        base_y = min(ys)
        tier1_y = base_y + 1
        fp_set = set(fp)
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))
        verts = {(qx + cdx, qz + cdz) for qx, qz in fp_set for cdx, cdz in corners}
        v_t1: dict[tuple[int, int], int] = {}
        cx_f, cz_f = cx + 0.5, cz + 0.5
        a1 = rng.uniform(0, math.tau)
        for vx, vz in verts:
            if not all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in corners):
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
            hs = [v_t1[(qx + cdx, qz + cdz)] for cdx, cdz in corners]
            if max(hs) == 0:
                continue
            self.put((qx, base_y, qz), state(mat))
            self.emit_framed(qx, tier1_y, qz, [16 - h for h in hs], mat)
            self.struct_cols.add((qx, qz))
        self.features["framed_boulders"] += 1
        return True

    def build_boulders(self):
        # Placed strictly inside inner/mid ravine slopes (avoiding SW outer edge!)
        spots = [
            (-3895, 1958, 1.9, 51),
            (-3874, 1954, 2.0, 52),
            (-3870, 1982, 2.0, 53),
            (-3894, 1981, 1.9, 54),
            (-3884, 1953, 1.8, 55),
        ]
        for cx, cz, rad, seed in spots:
            self.place_framed_boulder(cx, cz, rad, seed)

    # ------------------------------------------------------------------
    # PHASE 7: SW HUNTER LOOKOUT & VERIFIED ZCRAFT PROPS (0 FLOATING / 0 OVERHANG!)
    # ------------------------------------------------------------------
    def _audit_shape_entry(self, pid: str, facing: str) -> dict | None:
        """Exact same shape lookup used by audit_floating_props.py (DIRECTION with fallback to 2/0)."""
        d_idx = DIRECTION.get(facing, 2)
        return (
            self.shapes.get(f"{pid}|{d_idx}|FULL")
            or self.shapes.get(f"{pid}|2|FULL")
            or self.shapes.get(f"{pid}|0|FULL")
        )

    def place_zcraft(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "north",
        *,
        pad_mat: str = "coarse_dirt",
        site: str = "",
    ) -> bool:
        """Place a verified ZCraft prop with FULL collision_proxy expansion and 100% solid flat
        support under EVERY cell of BOTH its HORIZONTAL[facing] runtime shape AND its
        audit_floating_props.py DIRECTION[facing] shape (guarantees 0 FLOATING and 0 OVERHANG!).
        """
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape cache key: {sk}"
        shape = self.shapes[sk]
        rel_cells = {unpacked_position(int(k)) for k in shape["shapes"]} | {(0, 0, 0)}

        # Collect foot columns from BOTH runtime HORIZONTAL shape AND auditor DIRECTION shape!
        foot_cols_set = {(x + dx, z + dz) for dx, dy, dz in rel_cells if dy == 0}
        for sh_check in (shape, self._audit_shape_entry(pid, facing)):
            if not sh_check:
                continue
            boxes = []
            for pk, cell_boxes in sh_check["shapes"].items():
                dx_b, dy_b, dz_b = unpacked_position(int(pk))
                for b in cell_boxes:
                    boxes.append((dx_b + b[0], dy_b + b[1], dz_b + b[2], dx_b + b[3], dy_b + b[4], dz_b + b[5]))
            if boxes:
                min_y_b = min(b[1] for b in boxes)
                for x0b, y0b, z0b, x1b, y1b, z1b in boxes:
                    if y0b <= min_y_b + 0.08:
                        for bx_i in range(math.floor(x + x0b + 1e-4), math.floor(x + x1b - 1e-4) + 1):
                            for bz_i in range(math.floor(z + z0b + 1e-4), math.floor(z + z1b - 1e-4) + 1):
                                foot_cols_set.add((bx_i, bz_i))

        base_cols = sorted(foot_cols_set)
        all_cols = sorted(foot_cols_set | {(x + dx, z + dz) for dx, _, dz in rel_cells})

        for cx_i, cz_i in all_cols:
            if (cx_i, cz_i) not in self.final_y or (cx_i, cz_i) in self.protected_cols or (cx_i, cz_i) in self.struct_cols:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"blocked_col:{(cx_i, cz_i)}"})
                return False

        ys = [self.final_y[c] for c in base_cols]
        if max(ys) - min(ys) > 2:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"steep_slope:{min(ys)}..{max(ys)}"})
            return False

        y0 = max(ys)
        anchor = (x, y0 + 1, z)

        positions = [(x + dx, y0 + 1 + dy, z + dz) for dx, dy, dz in sorted(rel_cells)]
        for q in positions:
            if not (X0 <= q[0] <= X1 and Y_MIN <= q[1] <= Y_MAX and Z0 <= q[2] <= Z1):
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": "oob"})
                return False
            if self.name(q) not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": list(q), "reason": f"occupied:{self.name(q)}"})
                return False

        # Ground every base column firmly with solid full blocks (and clear air above raised pad cells)
        for cx_i, cz_i in base_cols:
            old_gy = self.final_y[(cx_i, cz_i)]
            for fy in range(min(old_gy, y0 - 2), y0):
                self.put((cx_i, fy, cz_i), state("dirt"))
            self.put((cx_i, y0, cz_i), state(pad_mat))
            if (cx_i, y0 + 1, cz_i) not in positions and self.name((cx_i, y0 + 1, cz_i)) in PLANTS:
                self.put((cx_i, y0 + 1, cz_i), state("air"))
            self.final_y[(cx_i, cz_i)] = y0
            self.struct_cols.add((cx_i, cz_i))

        proxy_count = 0
        for q in positions:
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
                proxy_count += 1

        self.prop_log.append({
            "id": pid,
            "pos": list(anchor),
            "facing": facing,
            "site": site,
            "collision_proxies": proxy_count,
        })
        self.features["zcraft_props"] += 1
        self.features["zcraft_collision_proxies"] += proxy_count
        return True

    def build_camp_and_props(self):
        # 1. Cold Camouflaged Stalker Artifact-Hunter Lookout at SW edge (-3916, 1989)
        #    Tucked cleanly behind the straight fallen spruce trunk (X=-3915..-3910, Z=1985), zero fire/light!
        camp_y = 69
        for x in range(-3921, -3911):
            for z in range(1986, 1994):
                if (x, z) in self.protected_cols or (x, z) in self.struct_cols:
                    continue
                d_camp = math.hypot((x - (-3916.0)) / 4.2, (z - 1990.0) / 3.4)
                if d_camp > 1.05:
                    continue
                for fy in range(camp_y - 3, camp_y):
                    self.put((x, fy, z), state("dirt"))
                mat = "coarse_dirt" if d_camp < 0.72 else ("podzol" if d_camp < 0.90 else "grass_block")
                self.put((x, camp_y, z), state(mat, **({"snowy": "false"} if mat == "grass_block" else {})))
                for cy in range(camp_y + 1, camp_y + 6):
                    self.put((x, cy, z), state("air"))
                self.final_y[(x, z)] = camp_y

        # Cold unlit stone camp spot (zero fire, zero light!)
        self.put((-3915, camp_y, 1990), state("podzol"))
        self.put((-3915, camp_y + 1, 1990), state("cobblestone_slab", type="bottom", waterlogged="false"))
        self.struct_cols.add((-3915, 1990))

        # 2. Grounded ZCraft Props (strictly verified shapes + exact collision_proxy + dual-checked solid pads)
        placements = [
            # SW Stalker Artifact-Hunter Lookout (cold camp, overlooking SW gully & Gravitational Crown)
            ("sfz_fanshuibu", -3918, 1989, "east", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_lvsebeibao", -3916, 1988, "south", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_dengshanbao", -3918, 1992, "east", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_shouyinji", -3916, 1990, "east", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_dishangguantou_2", -3915, 1989, "north", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_dishangguantou_3", -3916, 1991, "west", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_sanluodeshiwu", -3914, 1990, "north", "coarse_dirt", "sw_hunter_camp"),
            ("sfz_shuipinglaji", -3917, 1992, "south", "podzol", "sw_hunter_camp"),
            ("sfz_laji_5", -3914, 1991, "east", "podzol", "sw_hunter_camp"),
            # Wrecked Soviet Logging Truck spilled gear & timber debris (west slope)
            ("sfz_youtong", -3913, 1970, "south", "podzol", "logging_truck"),
            ("sfz_dishangdeqiyoutong", -3910, 1970, "east", "podzol", "logging_truck"),
            ("sfz_gongjuxiang", -3912, 1963, "east", "coarse_dirt", "logging_truck"),
            ("sfz_mubandui", -3905, 1972, "east", "podzol", "logging_truck"),
            ("sfz_dishangsanluodemuban", -3906, 1962, "south", "podzol", "logging_truck"),
            ("sfz_dishangsanluodemuban", -3899, 1970, "west", "podzol", "logging_truck"),
            # Buckled Forestry Watchtower fallen collapse debris (NE/east ridge foot)
            ("sfz_dishangsanluodemuban", -3864, 1963, "east", "coarse_dirt", "watchtower_debris"),
            ("sfz_gangjingdui", -3863, 1958, "north", "gravel", "watchtower_debris"),
            ("sfz_dishangsanluodezhuantou", -3857, 1966, "west", "gravel", "watchtower_debris"),
            ("sfz_laji_6", -3855, 1961, "south", "coarse_dirt", "watchtower_debris"),
            # NW Logging Trail warning & barbed wire on flat solid 3x3 leveled pads (0 overhang!)
            ("lu_zhang_2", -3919, 1941, "east", "coarse_dirt", "nw_logging_entry"),
            ("sfz_cstiesiwang", -3915, 1945, "north", "coarse_dirt", "nw_logging_entry"),
            # Sparse ravine rubble
            ("sfz_youtong", -3874, 1986, "north", "podzol", "ravine_rim"),
            ("sfz_dishangsanluodemuban", -3883, 1957, "east", "podzol", "ravine_rim"),
            ("sfz_dishangsanluodezhuantou", -3872, 1958, "south", "gravel", "ravine_rim"),
        ]
        for pid, px, pz, facing, pad_mat, site in placements:
            self.place_zcraft(pid, px, pz, facing, pad_mat=pad_mat, site=site)

    # ------------------------------------------------------------------
    # PHASE 8: SPARSE WINDSWEPT FLORA (ORGANIC FEATHERED DENSITY — ZERO SHARP CUTOFF!)
    # ------------------------------------------------------------------
    def build_flora(self):
        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols or (x, z) in self.protected_cols:
                continue
            if self.name((x, gy + 1, z)) != "minecraft:air":
                continue
            r, _ = warped_radius(float(x), float(z))
            b = self.current((x, gy, z))
            bn = get(b, "Name")
            eff = bn
            if bn == FRAME:
                be = self.bes.get((x, gy, z)) or self.view.entities.get((x, gy, z))
                if be:
                    eff = get(get(get(be, "camo", {}), "state", {}), "Name", bn)
            h = det_hash(x, z, 997)
            # Taper grass flora smoothly to zero before outer boundary so ZERO sharp edge appears!
            if eff == "minecraft:grass_block" and 0.56 < r < 0.84:
                taper = max(0.0, 1.0 - max(0.0, (r - 0.72) / 0.12))
                if h < 0.06 * taper:
                    self.put((x, gy + 1, z), state("fern"))
                    self.features["flora"] += 1
                elif h < 0.10 * taper and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:podzol", "minecraft:coarse_dirt") and 0.36 < r < 0.76:
                if h < 0.020:
                    self.put((x, gy + 1, z), state("dead_bush"))
                    self.features["flora"] += 1

    # ------------------------------------------------------------------
    # SELF-AUDIT: HARD BANS + ZERO LEGACY OAK + DUAL-CHECKED 0 FLOATING/OVERHANG PROPS
    # ------------------------------------------------------------------
    def self_audit(self) -> dict:
        # 1. Verify zero banned blocks anywhere in edits & zero legacy oak_wood/oak_log left inside POLY
        for pos, blk in self.edits.items():
            check_block_allowed(get(blk, "Name"), pos)
            if get(blk, "Name") == FRAME:
                be = self.bes.get(pos)
                assert be is not None, f"Missing BE for FramedBlock at {pos}"
                assert get(be, "rot_split_line", 0) == 0, f"rot_split_line != 0 at {pos}"
                camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                check_block_allowed(camo_n, pos)

        legacy_oak_left = 0
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if not point_in_poly(x + 0.5, z + 0.5):
                    continue
                for y in range(60, 100):
                    n = self.name((x, y, z))
                    if n in ("minecraft:oak_wood", "minecraft:oak_log"):
                        legacy_oak_left += 1
        assert legacy_oak_left == 0, f"Legacy oak_wood/oak_log remaining inside POLY: {legacy_oak_left}"

        # 2. Verify EVERY placed ZCraft prop has 100% solid full support under BOTH runtime HORIZONTAL
        #    and audit_floating_props.py DIRECTION orientations (guarantees 0 FLOATING & 0 OVERHANG!)
        floating_defects = []
        for entry in self.prop_log:
            pid = entry["id"]
            ax, ay, az = entry["pos"]
            facing = entry["facing"]
            for mode, sh in (
                ("HORIZONTAL", self.shapes[f"{pid}|{HORIZONTAL[facing]}|FULL"]),
                ("AUDITOR_DIR", self._audit_shape_entry(pid, facing)),
            ):
                if not sh:
                    continue
                boxes = []
                for pk, cell_boxes in sh["shapes"].items():
                    dx, dy, dz = unpacked_position(int(pk))
                    for b in cell_boxes:
                        boxes.append((dx + b[0], dy + b[1], dz + b[2], dx + b[3], dy + b[4], dz + b[5]))
                min_y = min(b[1] for b in boxes)
                foot_boxes = [b for b in boxes if b[1] <= min_y + 0.08]
                for x0b, y0b, z0b, x1b, y1b, z1b in foot_boxes:
                    mx = (x0b + x1b) * 0.5
                    mz = (z0b + z1b) * 0.5
                    xs_s = (ax + min(x0b + 0.05, mx), ax + mx, ax + max(x1b - 0.05, mx))
                    zs_s = (az + min(z0b + 0.05, mz), az + mz, az + max(z1b - 0.05, mz))
                    for sx in xs_s:
                        for sz in zs_s:
                            bx_i, bz_i = math.floor(sx), math.floor(sz)
                            below_n = self.name((bx_i, ay - 1, bz_i))
                            if below_n in NON_SOLID_SUPPORT or below_n == FRAME:
                                floating_defects.append({
                                    "id": pid,
                                    "mode": mode,
                                    "pos": [ax, ay, az],
                                    "foot_col": [bx_i, ay - 1, bz_i],
                                    "below": below_n,
                                })
                                break
        assert len(floating_defects) == 0, f"Prop support defects detected: {floating_defects[:5]}"
        return {
            "banned_blocks_in_edits": 0,
            "legacy_oak_inside_poly": legacy_oak_left,
            "prop_support_defects": len(floating_defects),
        }

    def build(self) -> dict:
        self.build_ravine_terrain()
        self.build_gravitational_crown()
        self.build_levitation_vortex()
        self.build_forestry_watchtower()
        self.build_logging_truck()
        self.build_boulders()
        self.build_camp_and_props()
        self.build_flora()
        return self.self_audit()


def run(apply: bool = False):
    import msvcrt
    from contextlib import nullcontext

    if apply:
        ensure_minecraft_closed()

    world_path = WORLD_DEFAULT
    template_path = TEMPLATE_DEFAULT
    backups_dir = BACKUPS
    lock_path = world_path / "session.lock"

    lock_cm = lock_path.open("r+b") if apply else nullcontext(None)
    with lock_cm as lock:
        if lock is not None:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(world_path)
            plan = DeadGrovePlan(view)
            try:
                audit_info = plan.build()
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
                halo = {
                    (cx + dx, cz + dz)
                    for cx, cz in geometry
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                }
                for cx, cz in halo - geometry:
                    p = (cx * 16, 0, cz * 16)
                    plan.edits[p] = plan.view.block(p)
                    if p in plan.view.entities:
                        plan.bes[p] = plan.view.entities[p]

                # Exact NBT round-trip check on every geometry + lighting halo chunk
                for cx, cz in halo:
                    plan.view.root(cx * 16, cz * 16)
                    reg_path = Path(plan.view.originals[cx, cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

                summary = {
                    "world": str(world_path),
                    "zone_id": "svalka_dead_grove_carousel_dense",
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
                    "audit": audit_info,
                }

                backups_dir.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix="deadgrove-stage-", dir=backups_dir) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage, compact_palette=True)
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
                    backup = backups_dir / (
                        "svalka-dead-grove-carousel-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                    )
                    backup.mkdir(parents=True, exist_ok=True)
                    originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                    summary.update(
                        backup=str(backup),
                        original_sha256={str(p): digest(p) for p in originals},
                        final_sha256={str(p): digest(stage / p.name) for p in originals},
                    )
                    for p, raw in originals.items():
                        assert p.read_bytes() == raw, f"Region mutated externally before backup: {p}"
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
                            fd, tmp_name = tempfile.mkstemp(prefix=".dgr-", suffix=".tmp", dir=p.parent)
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

                        # Re-read and verify every modified block, BlockEntity, and chunk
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

                        # Verify all untouched world files and protected template remain byte-identical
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
                plan.jar.close()
        finally:
            if lock is not None:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument(
        "--apply",
        action="store_true",
        help="Apply Dead Grove Carousel arch-anomaly overhaul to saves/projecty-world",
    )
    args = ap.parse_args()
    run(apply=args.apply)
