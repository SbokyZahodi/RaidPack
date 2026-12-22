"""Authoritative v4 monumental overhaul of "Gornilo" (svalka_gornilo) across the entire 145m Svalka lowland.

Scales the approved v3 "Crown of Gornilo" volcanic-anomalous style across the entire ~145x80m
natural depression (X[-4536..-4402], Z[2008..2178], spanning r.-9.3.mca and r.-9.4.mca):

  1. WESTERN / NW MAIN "CROWN OF GORNILO" (X[-4520..-4468], Z[2076..2124]):
     - Monumental crown of 7 colossal inward-curving volcanic obsidian fangs (peaks Y=83..90,
       +14..+21m above the eastern meadow!) with glowing magma/terracotta roots and beveled
       FramedBlocks facets.
     - Main overarching obsidian stone arch (crest Y=82) spanning the deep glowing chasm (Y=61..62)
       above a wide natural black-stone causeway.
  2. SE MAIN GLOWING CANYON & CHARRED TRUCK (X[-4490..-4428], Z[2104..2166]):
     - Continuous deep fractured volcanic valley extending south-east all the way to the road edge.
     - Second monumental cluster of 5 inward-curving obsidian fangs (peaks Y=79..85) and a second
       rugged natural obsidian stone arch (crest Y=79.5) framing the southern fiery basin.
     - Complete in-place rebuild of the legacy melon/yellow-wool truck at X[-4446..-4443], Z[2152..2160]
       into a dramatic, heat-warped charred Soviet truck wreck (`nether_bricks`, `terracotta`,
       `obsidian`, `spruce_wood`, `iron_bars` radiator grille, FramedBlocks cab roof & hood —
       ZERO `melon`, ZERO `black_concrete`, ZERO ZCraft props!) perched on the cracked road lip
       while keeping the road south of Z=2168 intact.
  3. NE "FIERY PLUME / RIFT TONGUE" (X[-4470..-4414], Z[2020..2095]):
     - Long 75m scorched volcanic fissure running along the narrow NE valley floor up to Z=2022
       (strictly south of Z=2006 North Office/Buses and west/south of the old ruins at X>=-4416, Z<=2021).
     - Pulsing central magma vein flanked by 3 pairs (6 total) of dramatic leaning obsidian fangs
       (+7..+11m) and 2 navigable stone causeway crossings.
  4. WILD SURROUNDINGS, 6-CONNECTED INTEGRITY & CHARRED SPRUCES:
     - ZERO buildings, canopies, monitoring posts, or ZCraft props anywhere in the BBOX.
     - Every fang and every stone arch passes a strict 6-connected BFS connectivity filter from its
       grounded base/piers so ZERO diagonally detached 1x1 tips exist in BlueMap.
     - Six tall, sleek, naturally swept charred spruce silhouettes (12-16m, tiered tapering boughs
       without 90-degree hooks) + three fallen charred logs strictly from `minecraft:spruce_wood`,
       with 100% preservation of surrounding live forests.
     - Single-layer FramedBlocks ground (`rot_split_line="false"`, 8-neighbor `|dL| <= 1`),
       low-frequency `macro_noise` + 2-pass 3x3 speckle filter, 100% removal of `blackstone`,
       `polished_blackstone`, `basalt`, `soul_soil`, `brown_terracotta`, `black_concrete`, `melon`,
       `coal_block`, `green_terracotta`, `bone_block`, lava, fire, vanilla lights, and signs.

Dry-run by default (never mutates world files or raidpack_zones.json).
With --apply: exclusive session.lock, temp-dir staging, SHA-256 backups in _dev/backups,
Heightmaps/light invalidation (isLightOn=0, SkyLight/BlockLight stripped on geometry + 1-chunk halo),
refresh_chunk_timestamps, atomic multi-region replace with rollback, full re-read & verify_changed,
and SHA-256 verification of all untouched world files plus the protected character template.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import shutil
import sys
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from scipy.ndimage import distance_transform_edt

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    INSTANCE,
    PLANTS,
    WorldView,
    digest,
    stage_plan,
    state,
    verify_changed,
)
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
from smooth_terrain import framed_be  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"

NAME = "svalka-gornilo-v4"
BBOX = (-4536, -4402, 2008, 2178)  # (x0, x1, z0, z1) inclusive; spans r.-9.3.mca and r.-9.4.mca
Y_MIN, Y_MAX = 54, 96

# Hard exclusion zones: North Office/Buses (Z<=2006), NE cobblestone ruins (X>=-4418, Z<=2022),
# Brick Shed (X>=-4400), and intact road south of Z>=2168
NORTH_LIMIT_Z = 2014
EAST_LIMIT_X = -4405
SOUTH_ROAD_INTACT_Z = 2168

# New authoritative ~145x80m lowland zone polygon for raidpack_zones.json (17 vertices, ~7,700 m^2)
ZONE_POLYGON = [
    (-4518, 2088),
    (-4507, 2077),
    (-4484, 2076),
    (-4471, 2060),
    (-4467, 2036),
    (-4452, 2021),
    (-4420, 2021),
    (-4415, 2034),
    (-4435, 2051),
    (-4441, 2082),
    (-4434, 2116),
    (-4432, 2152),
    (-4445, 2166),
    (-4468, 2162),
    (-4478, 2144),
    (-4489, 2124),
    (-4514, 2114),
]

FRAME = "framedblocks:framed_collapsible_block"

ALL_PLANTS = PLANTS | {
    "minecraft:allium",
    "minecraft:white_tulip",
    "minecraft:poppy",
    "minecraft:red_tulip",
    "minecraft:dandelion",
    "minecraft:azure_bluet",
    "minecraft:oxeye_daisy",
    "minecraft:cornflower",
    "minecraft:lily_of_the_valley",
    "minecraft:orange_tulip",
    "minecraft:pink_tulip",
    "minecraft:blue_orchid",
    "minecraft:peony",
    "minecraft:rose_bush",
    "minecraft:lilac",
    "minecraft:sunflower",
    "minecraft:sweet_berry_bush",
    "minecraft:snow",
}

NATURAL_GROUND = {
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:clay",
    "minecraft:obsidian",
    "minecraft:soul_sand",
    "minecraft:soul_soil",
    "minecraft:basalt",
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:red_terracotta",
    "minecraft:brown_terracotta",
    "minecraft:terracotta",
    "minecraft:magma_block",
    "minecraft:netherrack",
    "minecraft:coal_ore",
    "minecraft:iron_ore",
    "minecraft:copper_ore",
    "minecraft:cobblestone",
}

# Strict ban list checked across ALL modified & core anomaly areas (plus full BBOX blackstone/melon scrub)
FORBIDDEN_MATERIALS = {
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
    "minecraft:cracked_polished_blackstone_bricks",
    "minecraft:chiseled_polished_blackstone",
    "minecraft:gilded_blackstone",
    "minecraft:basalt",
    "minecraft:polished_basalt",
    "minecraft:smooth_basalt",
    "minecraft:soul_soil",
    "minecraft:coal_block",
    "minecraft:barrel",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:black_concrete",
    "minecraft:brown_terracotta",
    "minecraft:melon",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:sea_lantern",
    "minecraft:glowstone",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:shroomlight",
    "minecraft:jack_o_lantern",
    "minecraft:ochre_froglight",
    "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight",
    "minecraft:light",
    "minecraft:end_rod",
}

# Glowing magma vein polylines spanning all 3 connected regions of the 145m lowland rift:
MAGMA_VEINS = (
    # --- Part 1: West/NW Main Crown ---
    ((-4510, 2099), (-4503, 2099), (-4496, 2099), (-4486, 2103), (-4475, 2105)),
    ((-4506, 2088), (-4501, 2093), (-4496, 2098)),
    ((-4494, 2085), (-4494, 2092), (-4495, 2098)),
    ((-4506, 2110), (-4501, 2105), (-4496, 2100)),
    ((-4484, 2090), (-4488, 2094), (-4494, 2097)),
    ((-4484, 2107), (-4490, 2104), (-4495, 2101)),
    # --- Part 2: SE Main Glowing Canyon (Central Junction -> Southern Basin -> Charred Truck lip) ---
    ((-4475, 2105), (-4465, 2115), (-4457, 2128), (-4454, 2140), (-4450, 2152)),
    ((-4465, 2124), (-4457, 2131), (-4445, 2138), (-4439, 2143)),
    ((-4442, 2121), (-4449, 2128), (-4455, 2134)),
    ((-4464, 2147), (-4457, 2142), (-4452, 2136)),
    ((-4455, 2154), (-4450, 2151), (-4446, 2148)),
    # --- Part 3: NE Fiery Plume / Rift Tongue (Central Junction -> NE valley up to Z=2024) ---
    ((-4475, 2105), (-4464, 2090), (-4456, 2072), (-4452, 2052), (-4442, 2036), (-4424, 2028)),
    ((-4466, 2075), (-4457, 2073), (-4447, 2073)),
    ((-4461, 2052), (-4452, 2052), (-4444, 2050)),
    ((-4447, 2033), (-4440, 2035), (-4429, 2029)),
)

# Navigable dry obsidian causeway segments (each: (ax, az, bx, bz, half_width, deck_y_a, deck_y_b))
# These guarantee safe, dramatic hunter traversal across all 3 sectors without stepping on magma!
CAUSEWAYS = (
    # 1. Main East-to-West Crown entry causeway (under Main Arch into West Crown heart)
    (-4492.5, 2099.0, -4468.0, 2099.0, 2.3, 66.4, 69.2),
    # 2. Central Valley Spine linking Main Crown Junction -> SE Southern Basin -> East road
    (-4474.0, 2099.0, -4458.0, 2116.0, 2.5, 68.5, 67.2),
    (-4458.0, 2116.0, -4454.0, 2133.0, 2.4, 67.2, 66.6),
    (-4454.0, 2133.0, -4434.0, 2133.0, 2.4, 66.6, 69.5),
    # 3. Southern Approach from Charred Truck / South Road into SE Southern Basin
    (-4443.0, 2166.0, -4448.0, 2149.0, 2.5, 69.8, 68.0),
    (-4448.0, 2149.0, -4454.0, 2134.0, 2.4, 68.0, 66.6),
    # 4. Two NE Fiery Plume causeway crossings (Z~2062 and Z~2041) + east-edge walk
    (-4467.0, 2063.0, -4440.0, 2062.0, 2.2, 69.2, 69.2),
    (-4458.0, 2041.0, -4432.0, 2041.0, 2.2, 69.0, 69.2),
)

FACE_TO_INT = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}


def polygon_area(pts: list[tuple[int, int]]) -> float:
    return abs(sum(x1 * z2 - x2 * z1 for (x1, z1), (x2, z2) in zip(pts, pts[1:] + pts[:1]))) * 0.5


def rasterize_poly(pts: list[tuple[int, int]], xs: np.ndarray, zs: np.ndarray) -> np.ndarray:
    """Vectorized ray-casting point-in-polygon for 2D grids xs, zs."""
    inside = np.zeros(xs.shape, dtype=bool)
    n = len(pts)
    for i in range(n):
        x1, z1 = pts[i]
        x2, z2 = pts[(i + 1) % n]
        cond = (z1 > zs) != (z2 > zs)
        x_int = x1 + (zs - z1) * (x2 - x1) / (z2 - z1 + 1e-12)
        inside ^= cond & (xs < x_int)
    return inside


def seg_dist_grid(xs: np.ndarray, zs: np.ndarray, ax: float, az: float, bx: float, bz: float) -> tuple[np.ndarray, np.ndarray]:
    """Vectorized distance and normalized parameter t in [0,1] from grid (xs, zs) to segment AB."""
    dx, dz = bx - ax, bz - az
    l2 = dx * dx + dz * dz
    if l2 < 1e-9:
        return np.hypot(xs - ax, zs - az), np.zeros_like(xs)
    t = np.clip(((xs - ax) * dx + (zs - az) * dz) / l2, 0.0, 1.0)
    return np.hypot(xs - (ax + t * dx), zs - (az + t * dz)), t


def smoothstep_np(t: np.ndarray) -> np.ndarray:
    c = np.clip(t, 0.0, 1.0)
    return c * c * (3.0 - 2.0 * c)


def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def macro_noise_np(x: np.ndarray, z: np.ndarray, phase: float = 0.0) -> np.ndarray:
    return (
        0.55 * np.sin(x * 0.16 + z * 0.11 + phase)
        + 0.30 * np.cos(x * 0.11 - z * 0.19 + phase * 1.7)
        + 0.15 * np.sin(x * 0.25 - z * 0.22 - phase * 0.9)
    )


def camo_state(material: str) -> dict:
    if material in ("grass_block", "minecraft:grass_block"):
        return state("grass_block", snowy="false")
    if material.startswith("minecraft:"):
        return state(material.split(":", 1)[1])
    return state(material)


def make_collapsible(
    pos: tuple[int, int, int],
    material: str,
    face: str,
    depths: tuple[int, int, int, int],
) -> tuple[dict, dict | None]:
    assert face in FACE_TO_INT
    clamped = tuple(max(0, min(16, int(d))) for d in depths)
    assert max(clamped) > 0, f"All-zero depths at {pos}"
    if min(clamped) == 16:
        return camo_state(material), None
    blk = state(
        FRAME,
        face=face,
        waterlogged="false",
        solid="true",
        rot_split_line="false",
    )
    be = framed_be(*pos, "minecraft:" + material if ":" not in material else material)
    be["camo"][1]["state"] = (10, camo_state(material))
    be["id"] = (8, FRAME)
    be["face"] = (3, FACE_TO_INT[face])
    be["offsets"] = (3, sum((16 - d) << (5 * i) for i, d in enumerate(clamped)))
    return blk, be


def decode_top_corners_16(view: WorldView, x: int, y: int, z: int) -> tuple[int, int, int, int]:
    b = view.block((x, y, z))
    n = get(b, "Name")
    if n == FRAME:
        be = view.entities.get((x, y, z))
        if be and get(be, "face", 1) == 1 and "offsets" in be:
            off = get(be, "offsets", 0)
            return tuple(y * 16 + (16 - ((off >> (5 * i)) & 31)) for i in range(4))
    return (y * 16 + 16,) * 4


def filter_6_connected(cells: dict[tuple[int, int, int], str], seed_fn) -> dict[tuple[int, int, int], str]:
    """Keep strictly the 6-connected component reachable from grounded seed cells (zero detached 1x1 tips!)."""
    seeds = [p for p in cells if seed_fn(p)]
    if not seeds:
        return {}
    kept: set[tuple[int, int, int]] = set(seeds)
    q = deque(seeds)
    while q:
        x, y, z = q.popleft()
        for nb in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z), (x, y - 1, z), (x, y, z + 1), (x, y, z - 1)):
            if nb in cells and nb not in kept:
                kept.add(nb)
                q.append(nb)
    return {p: cells[p] for p in kept}


class GorniloV4Plan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features = Counter()
        self.tree_protected: set[tuple[int, int]] = set()
        self.ruin_protected: set[tuple[int, int]] = set()
        self.interior_tree_blocks: set[tuple[int, int, int]] = set()
        self.interior_leaf_blocks: set[tuple[int, int, int]] = set()
        self.zone_poly_mask: np.ndarray | None = None
        self.surface_y: dict[tuple[int, int], int] = {}
        self.surface_mat: dict[tuple[int, int], str] = {}
        self.structure_cols: set[tuple[int, int]] = set()
        self.fang_cells: set[tuple[int, int, int]] = set()
        self.arch_cells: set[tuple[int, int, int]] = set()
        self.truck_cells: set[tuple[int, int, int]] = set()
        self.new_wood_cells: list[tuple[int, int, int]] = []
        self.scrubbed_tree_apron_cells: set[tuple[int, int, int]] = set()
        self.causeway_mask_2d: np.ndarray | None = None

    def current(self, p: tuple[int, int, int]) -> dict:
        return self.edits.get(p, self.view.block(p))

    def current_be(self, p: tuple[int, int, int]) -> dict | None:
        if p in self.edits:
            return self.bes.get(p)
        return self.view.entities.get(p)

    def name(self, p: tuple[int, int, int]) -> str:
        return get(self.current(p), "Name")

    def effective_material(self, p: tuple[int, int, int]) -> str:
        b = self.current(p)
        n = get(b, "Name")
        if n.startswith("framedblocks:"):
            be = self.current_be(p)
            if be:
                return get(get(get(be, "camo", {}), "state", {}), "Name", n)
        return n

    def orig_effective_material(self, p: tuple[int, int, int]) -> str:
        b = self.view.block(p)
        n = get(b, "Name")
        if n.startswith("framedblocks:"):
            be = self.view.entities.get(p)
            if be:
                return get(get(get(be, "camo", {}), "state", {}), "Name", n)
        return n

    def in_bounds(self, p: tuple[int, int, int]) -> bool:
        x, y, z = p
        return BBOX[0] <= x <= BBOX[1] and BBOX[2] <= z <= BBOX[3] and Y_MIN <= y <= Y_MAX

    def is_on_causeway(self, x: float, z: float) -> bool:
        if self.causeway_mask_2d is None:
            return False
        ix = int(round(x)) - self.gx0
        iz = int(round(z)) - self.gz0
        if 0 <= ix < self.w and 0 <= iz < self.h:
            return bool(self.causeway_mask_2d[ix, iz])
        return False

    def put(self, p: tuple[int, int, int], block: dict, be: dict | None = None, *, allow_tree_air: bool = False):
        assert self.in_bounds(p), f"Edit outside BBOX: {p}"
        assert p[2] > 2006 and p[0] < -4400, f"Edit violated outer structure exclusion buffer: {p}"
        assert (p[0], p[2]) not in self.ruin_protected, f"Edit inside NE cobblestone ruin buffer: {p}"
        if not allow_tree_air:
            assert (p[0], p[2]) not in self.tree_protected, f"Edit inside protected live tree column: {p}"

        new_name = get(block, "Name")
        assert new_name not in FORBIDDEN_MATERIALS, f"Forbidden material {new_name} at {p}"
        assert not (new_name.startswith("minecraft:") and "sign" in new_name), f"Vanilla sign forbidden at {p}"
        assert not new_name.startswith("zcraft_decorations:"), f"No ZCraft props allowed in wild Gornilo v4: {new_name}"
        if be and new_name.startswith("framedblocks:"):
            cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
            assert cn not in FORBIDDEN_MATERIALS, f"Forbidden FramedBlocks camo {cn} at {p}"

        orig = self.view.block(p)
        orig_be = self.view.entities.get(p)
        if orig == block and orig_be == be:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        if be is None:
            self.bes.pop(p, None)
        else:
            self.bes[p] = be

    def set_block(self, x: int, y: int, z: int, material: str, **props):
        if material == "grass_block" and "snowy" not in props:
            props["snowy"] = "false"
        self.put((x, y, z), state(material, **props))

    def set_collapsible(
        self,
        x: int,
        y: int,
        z: int,
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
    ):
        blk, be = make_collapsible((x, y, z), material, face, depths)
        self.put((x, y, z), blk, be)

    # ------------------------------------------------------------------
    # PHASE 1: Fast Survey of Live Terrain, Trees, Old Truck & Legacy Blackstone
    # ------------------------------------------------------------------
    def survey(self):
        x0, x1, z0, z1 = BBOX
        w, h = x1 - x0 + 1, z1 - z0 + 1
        self.gx0, self.gz0 = x0, z0
        self.w, self.h = w, h

        self.orig_surf_y = np.full((w, h), 69, dtype=np.int32)
        self.orig_hs = np.zeros((w, h, 4), dtype=np.int32)
        self.orig_top_mat: list[list[str]] = [["minecraft:grass_block"] * h for _ in range(w)]
        self.orig_banned_positions: list[tuple[int, int, int, str]] = []
        self.blackstone_before = 0

        # Compute exact polygon mask & signed distance so we ONLY protect live trees OUTSIDE the fiery zone!
        cxs = (np.arange(w) + x0 + 0.5)[:, None] * np.ones((1, h))
        czs = np.ones((w, 1)) * (np.arange(h) + z0 + 0.5)[None, :]
        poly_c = rasterize_poly(ZONE_POLYGON, cxs, czs)
        sdf_c = np.where(poly_c, distance_transform_edt(poly_c), -distance_transform_edt(~poly_c))
        self.zone_poly_mask = poly_c
        self.zone_sdf_c = sdf_c

        # Protect the old NE cobblestone ruins at X[-4418..-4402], Z[2008..2022]
        for rx in range(-4418, -4401):
            for rz in range(2008, 2023):
                self.ruin_protected.add((rx, rz))

        outer_trunks: list[tuple[int, int]] = []
        interior_wood_seeds: list[tuple[int, int, int]] = []
        all_tree_blocks: dict[tuple[int, int, int], str] = {}

        for x in range(x0, x1 + 1):
            ix = x - x0
            for z in range(z0, z1 + 1):
                iz = z - z0
                found_surf = False
                in_poly = bool(poly_c[ix, iz])
                s_val = float(sdf_c[ix, iz])
                for y in range(Y_MAX, Y_MIN - 1, -1):
                    p = (x, y, z)
                    b = self.view.block(p)
                    n = get(b, "Name")
                    if n in AIR:
                        continue
                    eff = self.orig_effective_material(p)
                    if eff in (
                        "minecraft:blackstone",
                        "minecraft:polished_blackstone",
                        "minecraft:basalt",
                        "minecraft:soul_soil",
                        "minecraft:brown_terracotta",
                        "minecraft:melon",
                    ):
                        self.orig_banned_positions.append((x, y, z, eff))
                        if eff in ("minecraft:blackstone", "minecraft:polished_blackstone"):
                            self.blackstone_before += 1
                    is_wood = n.endswith(("_log", "_wood")) or (n == "minecraft:cobblestone_wall" and y >= 80)
                    is_leaf = n.endswith("_leaves")
                    if is_wood or is_leaf:
                        all_tree_blocks[p] = n
                    if is_wood:
                        if s_val >= 2.0:
                            interior_wood_seeds.append(p)
                        else:
                            outer_trunks.append((x, z))
                    if is_leaf and in_poly:
                        self.interior_leaf_blocks.add(p)
                    if not found_surf and (n == FRAME or n in NATURAL_GROUND):
                        self.orig_surf_y[ix, iz] = y
                        self.orig_hs[ix, iz] = decode_top_corners_16(self.view, x, y, z)
                        self.orig_top_mat[ix][iz] = eff
                        found_surf = True

        # Flood-fill 26-connected interior dead/burned trees (trunks + full crowns) whose roots sit INSIDE the zone
        q_int = deque(interior_wood_seeds)
        seen_int = set(interior_wood_seeds)
        while q_int:
            cx, cy, cz = q_int.popleft()
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        if dx == 0 and dy == 0 and dz == 0:
                            continue
                        nb = (cx + dx, cy + dy, cz + dz)
                        if nb in all_tree_blocks and nb not in seen_int:
                            # Never eat across into an exterior tree trunk (sdf < 0.0)!
                            nb_ix, nb_iz = nb[0] - x0, nb[2] - z0
                            if all_tree_blocks[nb].endswith(("_log", "_wood")) and float(sdf_c[nb_ix, nb_iz]) < 1.0:
                                continue
                            seen_int.add(nb)
                            q_int.append(nb)
        self.interior_tree_blocks = seen_int | self.interior_leaf_blocks

        # Protect a 3-block root apron ONLY around exterior live tree trunks (outside the fiery zone!)
        for tx, tz in set(outer_trunks):
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    if dx * dx + dz * dz <= 10:
                        px, pz = tx + dx, tz + dz
                        if x0 <= px <= x1 and z0 <= pz <= z1:
                            # Do not let an exterior tree's root apron create a green island deep inside the zone!
                            if float(sdf_c[px - x0, pz - z0]) < 1.5:
                                self.tree_protected.add((px, pz))

        self.features["blackstone_blocks_before"] = self.blackstone_before
        self.features["protected_live_tree_columns"] = len(self.tree_protected)
        self.features["interior_trees_burned_blocks"] = len(self.interior_tree_blocks)
        self.features["new_zone_polygon_area_m2"] = round(polygon_area(ZONE_POLYGON), 1)

    # ------------------------------------------------------------------
    # PHASE 2: Vectorized 145m Multi-Sector Glowing Rift + Single-Layer Framed Terrain
    # ------------------------------------------------------------------
    def build_lowland_rift_terrain(self):
        x0, x1, z0, z1 = BBOX
        w, h = self.w, self.h
        vw, vh = w + 1, h + 1
        corners = ((0, 0, 0), (0, 1, 1), (1, 1, 2), (1, 0, 3))

        # Cell centers grid (w, h) and vertex grid (vw, vh)
        cxs = (np.arange(w) + x0 + 0.5)[:, None] * np.ones((1, h))
        czs = np.ones((w, 1)) * (np.arange(h) + z0 + 0.5)[None, :]
        vxs = (np.arange(vw) + x0).astype(np.float64)[:, None] * np.ones((1, vh))
        vzs = np.ones((vw, 1)) * (np.arange(vh) + z0).astype(np.float64)[None, :]

        # 1. Signed distance field to the 145m lowland polygon (positive inside, negative outside)
        poly_c = rasterize_poly(ZONE_POLYGON, cxs, czs)
        dist_in_c = distance_transform_edt(poly_c)
        dist_out_c = distance_transform_edt(~poly_c)
        sdf_c = np.where(poly_c, dist_in_c, -dist_out_c)  # >0 inside, <0 outside

        poly_v = rasterize_poly(ZONE_POLYGON, vxs, vzs)
        sdf_v = np.where(poly_v, distance_transform_edt(poly_v), -distance_transform_edt(~poly_v))

        # Organic two-frequency wobble (±6.5m) on the outer scorched transition edge so the scorched
        # collar fans into natural ragged lobes instead of a uniform diagonal strip!
        wobble_c = (
            4.4 * macro_noise_np(cxs * 0.65, czs * 0.65, phase=1.1)
            + 2.3 * macro_noise_np(cxs * 1.55, czs * 1.55, phase=3.7)
        )
        wobble_v = (
            4.4 * macro_noise_np(vxs * 0.65, vzs * 0.65, phase=1.1)
            + 2.3 * macro_noise_np(vxs * 1.55, vzs * 1.55, phase=3.7)
        )
        eff_sdf_c = sdf_c + wobble_c
        eff_sdf_v = sdf_v + wobble_v

        # Burn away every interior tree trunk & leaf block inside the fiery zone BEFORE sculpting
        for p in sorted(self.interior_tree_blocks):
            if (p[0], p[2]) in self.ruin_protected or p[2] <= 2006 or p[0] >= -4400:
                continue
            in_apron = (p[0], p[2]) in self.tree_protected
            self.put(p, state("air"), None, allow_tree_air=in_apron)
            if in_apron:
                self.scrubbed_tree_apron_cells.add(p)

        # Edit mask: inside polygon + ragged scorched apron, respecting hard borders & exterior live trees
        edit = (eff_sdf_c >= -9.0) & (cxs >= x0 + 2) & (cxs <= EAST_LIMIT_X - 1) & (czs >= NORTH_LIMIT_Z + 1) & (czs <= SOUTH_ROAD_INTACT_Z - 1)
        for tx, tz in self.tree_protected | self.ruin_protected:
            if x0 <= tx <= x1 and z0 <= tz <= z1:
                edit[tx - x0, tz - z0] = False

        # Compute vertex original heights (1/16 block units)
        v_cnt = np.zeros((vw, vh), dtype=np.int8)
        v_sum = np.zeros((vw, vh), dtype=np.float64)
        v_ne_cnt = np.zeros((vw, vh), dtype=np.int8)
        v_ne_sum = np.zeros((vw, vh), dtype=np.float64)
        for dx, dz, ci in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            ch = self.orig_hs[:, :, ci]
            v_cnt[sl] += 1
            v_sum[sl] += ch
            ne = ~edit
            v_ne_cnt[sl] += ne
            v_ne_sum[sl] += np.where(ne, ch, 0.0)

        v_fixed = (v_cnt < 4) | (v_ne_cnt > 0)
        orig_v = np.where(
            v_ne_cnt > 0,
            np.rint(v_ne_sum / np.maximum(v_ne_cnt, 1)),
            v_sum / np.maximum(v_cnt, 1),
        )

        # 2. Vectorized distance to all magma veins & navigable causeways (on both cell and vertex grids)
        vd_v = np.full((vw, vh), 999.0, dtype=np.float64)
        vd_c = np.full((w, h), 999.0, dtype=np.float64)
        for line in MAGMA_VEINS:
            for (ax, az), (bx, bz) in zip(line, line[1:]):
                d_v, _ = seg_dist_grid(vxs, vzs, ax, az, bx, bz)
                vd_v = np.minimum(vd_v, d_v)
                d_c, _ = seg_dist_grid(cxs, czs, ax, az, bx, bz)
                vd_c = np.minimum(vd_c, d_c)

        # Causeway deck weight & height field
        cw_w_v = np.zeros((vw, vh), dtype=np.float64)
        cw_h_v = np.full((vw, vh), 69.0, dtype=np.float64)
        cw_mask_c = np.zeros((w, h), dtype=bool)
        for ax, az, bx, bz, hw, ya, yb in CAUSEWAYS:
            dv, tv = seg_dist_grid(vxs, vzs, ax, az, bx, bz)
            w_seg = 1.0 - smoothstep_np((dv - (hw - 0.5)) / 1.8)
            h_seg = ya + (yb - ya) * tv
            better = w_seg > cw_w_v
            cw_h_v = np.where(better, h_seg, cw_h_v)
            cw_w_v = np.maximum(cw_w_v, w_seg)

            dc, _ = seg_dist_grid(cxs, czs, ax, az, bx, bz)
            cw_mask_c |= dc <= hw
        self.causeway_mask_2d = cw_mask_c

        # 3. Sculpt continuous target surface height across all 3 connected lowland sectors
        #    Base lowland elevation ~69.8 (top of Y=68..69) smoothly following the natural hills at edges.
        orig_yf = orig_v / 16.0
        # Three deep focal basins (West Crown @ -4496,2099; SE Canyon Basin @ -4455,2134; NE Plume spine)
        d_west = np.hypot((vxs - (-4496.0)) / 14.5, (vzs - 2099.0) / 13.0)
        d_se = np.hypot((vxs - (-4455.0)) / 17.5, (vzs - 2134.0) / 18.5)
        d_ne_plume, _ = seg_dist_grid(vxs, vzs, -4465.0, 2090.0, -4452.0, 2052.0)
        d_ne_tip, _ = seg_dist_grid(vxs, vzs, -4452.0, 2052.0, -4422.0, 2027.0)
        d_ne = np.minimum(d_ne_plume, d_ne_tip) / 11.0

        # Natural baseline (clamped to ~69.5 inside the lowland so old Nov-2026 mound doesn't distort west bowl)
        in_old_mound = np.hypot((vxs - (-4495.0)) / 16.0, (vzs - 2099.0) / 15.0) < 1.35
        west_plane = 70.0 + np.clip((-4484.0 - vxs) * 0.14, 0.0, 6.0)
        base_y = np.where(in_old_mound, west_plane, orig_yf)

        # Two-tier West Crown abyss (down to Y=61.2)
        west_drop = 4.6 * (1.0 - smoothstep_np((d_west - 0.60) / 0.36)) + 4.3 * (1.0 - smoothstep_np((d_west - 0.30) / 0.28))
        # Raised volcanic rim collar around West Crown (open toward east junction)
        ang_w = np.arctan2((vzs - 2099.0) / 13.0, (vxs - (-4496.0)) / 14.5)
        west_gate = 1.0 - smoothstep_np((np.abs(ang_w) - 0.22) / 0.28)
        west_rim = (3.4 + 0.9 * np.cos(ang_w - math.pi)) * np.exp(-((d_west - 1.00) / 0.25) ** 2) * (1.0 - west_gate)

        # Deep SE Main Canyon Basin (down to Y=62.2) + dramatic raised fractured shoulder
        se_drop = 4.2 * (1.0 - smoothstep_np((d_se - 0.62) / 0.38)) + 3.4 * (1.0 - smoothstep_np((d_se - 0.32) / 0.30))
        se_rim = 2.0 * np.exp(-((d_se - 1.02) / 0.26) ** 2) * (1.0 - smoothstep_np((1.0 - d_west) / 0.4))

        # Sunken NE Fiery Plume channel (down to Y=64.0..65.0) with low scorched shoulders
        ne_drop = 4.8 * (1.0 - smoothstep_np((d_ne - 0.32) / 0.55)) * smoothstep_np((2096.0 - vzs) / 10.0)
        ne_rim = 1.5 * np.exp(-((d_ne - 0.95) / 0.28) ** 2) * smoothstep_np((2092.0 - vzs) / 12.0)

        # Continuous connecting rift trough along every magma vein across the whole 145m depression
        vein_trough = 3.2 * (1.0 - smoothstep_np((vd_v - 1.2) / 4.2)) * smoothstep_np((eff_sdf_v + 2.0) / 5.0)
        vein_crack = 1.2 * (1.0 - smoothstep_np(vd_v / 1.8)) * smoothstep_np((eff_sdf_v + 1.0) / 4.0)

        total_drop = np.maximum.reduce([west_drop, se_drop, ne_drop, vein_trough]) + vein_crack
        total_rim = np.maximum.reduce([west_rim, se_rim, ne_rim]) * smoothstep_np((eff_sdf_v + 5.0) / 5.0)

        # Blend smoothly back to exact untouched terrain outside the polygon edge
        outer_fade = smoothstep_np((-eff_sdf_v - 1.0) / 6.5)
        h_raw = base_y - total_drop + total_rim + 0.35 * macro_noise_np(vxs, vzs) * (1.0 - outer_fade)

        # Apply elevated navigable obsidian causeways smoothly over the abyss
        h_cw = h_raw * (1.0 - cw_w_v) + cw_h_v * cw_w_v

        # Flat cracked pad for the charred Soviet truck wreck at X[-4447..-4442], Z[2151..2161]
        in_truck_v = (vxs >= -4447.0) & (vxs <= -4442.0) & (vzs >= 2151.0) & (vzs <= 2161.0)
        h_cw = np.where(in_truck_v, 70.0, h_cw)

        h_final = h_cw * (1.0 - outer_fade) + orig_yf * outer_fade
        target_v = np.where(v_fixed, orig_v, np.maximum(60.8, h_final) * 16.0)

        # Light 8-pass smoothing on free vertices
        free_v = (~v_fixed) & (~in_truck_v)
        for _ in range(8):
            nxt = target_v.copy()
            avg = 0.25 * (
                target_v[:-2, 1:-1] + target_v[2:, 1:-1] + target_v[1:-1, :-2] + target_v[1:-1, 2:]
            )
            nxt[1:-1, 1:-1] = np.where(free_v[1:-1, 1:-1], 0.78 * target_v[1:-1, 1:-1] + 0.22 * avg, target_v[1:-1, 1:-1])
            target_v = nxt

        # Outer smooth FramedBlocks ring (everything near/outside polygon rim + all causeways)
        # vs steep rugged inner obsidian canyon walls & floor (where full volcanic rock steps shine!)
        d_west_c = np.hypot((cxs - (-4496.0)) / 14.5, (czs - 2099.0) / 13.0)
        d_se_c = np.hypot((cxs - (-4455.0)) / 17.5, (czs - 2134.0) / 18.5)
        d_ne_c = np.minimum(
            seg_dist_grid(cxs, czs, -4465.0, 2090.0, -4452.0, 2052.0)[0],
            seg_dist_grid(cxs, czs, -4452.0, 2052.0, -4422.0, 2027.0)[0],
        ) / 11.0
        deep_inner_c = ((d_west_c < 0.76) | (d_se_c < 0.74) | ((d_ne_c < 0.58) & (czs < 2094.0)) | (vd_c < 2.2)) & (~cw_mask_c)
        outer_smooth = edit & (~deep_inner_c)

        # 4. Single-layer FramedBlocks solver on outer_smooth (exact 8-neighbor |dL| <= 1)
        orig_y = self.orig_surf_y.copy()
        lo = np.where(outer_smooth, orig_y - 10, orig_y)
        hi = np.where(outer_smooth, orig_y + 10, orig_y)

        # Lock exact Y=69 under the charred truck footprint
        in_truck_c = (cxs >= -4447.0) & (cxs <= -4442.0) & (czs >= 2151.0) & (czs <= 2161.0) & outer_smooth
        lo = np.where(in_truck_c, 69, lo)
        hi = np.where(in_truck_c, 69, hi)

        fixed_int = np.rint(orig_v).astype(np.int32)
        for dx, dz, _ in corners:
            fv_m = v_fixed[dx : dx + w, dz : dz + h] & outer_smooth
            fh = fixed_int[dx : dx + w, dz : dz + h]
            req_lo = ((fh + 15) // 16) - 1
            req_hi = fh // 16
            lo = np.where(fv_m, np.maximum(lo, req_lo), lo)
            hi = np.where(fv_m, np.minimum(hi, req_hi), hi)

        inf = outer_smooth & (lo > hi)
        if np.any(inf):
            outer_smooth &= ~inf
            lo = np.where(outer_smooth, lo, orig_y)
            hi = np.where(outer_smooth, hi, orig_y)

        nbr8 = ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1))
        for _ in range(40):
            old_lo, old_hi = lo.copy(), hi.copy()
            for sx, sz in nbr8:
                xs_d, zs_d = slice(max(0, sx), w + min(0, sx)), slice(max(0, sz), h + min(0, sz))
                xs_s, zs_s = slice(max(0, -sx), w + min(0, -sx)), slice(max(0, -sz), h + min(0, -sz))
                nb_src = outer_smooth[xs_s, zs_s] | (~edit[xs_s, zs_s])
                m = outer_smooth[xs_d, zs_d] & nb_src
                lo[xs_d, zs_d] = np.where(m, np.maximum(lo[xs_d, zs_d], lo[xs_s, zs_s] - 1), lo[xs_d, zs_d])
                hi[xs_d, zs_d] = np.where(m, np.minimum(hi[xs_d, zs_d], hi[xs_s, zs_s] + 1), hi[xs_d, zs_d])
            inf = outer_smooth & (lo > hi)
            if np.any(inf):
                outer_smooth &= ~inf
                lo = np.where(outer_smooth, lo, orig_y)
                hi = np.where(outer_smooth, hi, orig_y)
            if np.array_equal(lo, old_lo) and np.array_equal(hi, old_hi):
                break

        avg_h = 0.25 * (
            target_v[0:w, 0:h] + target_v[0:w, 1 : h + 1] + target_v[1 : w + 1, 1 : h + 1] + target_v[1 : w + 1, 0:h]
        )
        pref = np.floor((avg_h - 0.5) / 16.0).astype(np.int32)
        layers = np.where(outer_smooth, np.clip(pref, lo, hi), np.where(edit, np.clip(pref, 60, 82), orig_y))

        for _ in range(48):
            old_l = layers.copy()
            nb_min = np.full((w, h), 10**9, dtype=np.int32)
            nb_max = np.full((w, h), -(10**9), dtype=np.int32)
            for sx, sz in nbr8:
                xs_d, zs_d = slice(max(0, sx), w + min(0, sx)), slice(max(0, sz), h + min(0, sz))
                xs_s, zs_s = slice(max(0, -sx), w + min(0, -sx)), slice(max(0, -sz), h + min(0, -sz))
                nb_src = outer_smooth[xs_s, zs_s] | (~edit[xs_s, zs_s])
                nb_min[xs_d, zs_d] = np.where(nb_src, np.minimum(nb_min[xs_d, zs_d], layers[xs_s, zs_s]), nb_min[xs_d, zs_d])
                nb_max[xs_d, zs_d] = np.where(nb_src, np.maximum(nb_max[xs_d, zs_d], layers[xs_s, zs_s]), nb_max[xs_d, zs_d])
            can = outer_smooth & (nb_min <= nb_max) & ((nb_max - nb_min) <= 2)
            nlo = np.maximum(lo, nb_max - 1)
            nhi = np.minimum(hi, nb_min + 1)
            ok = can & (nlo <= nhi)
            layers = np.where(ok, np.clip(layers, nlo, nhi), layers)
            if np.array_equal(layers, old_l):
                break

        v_lo = np.full((vw, vh), -(10**9), dtype=np.int32)
        v_hi = np.full((vw, vh), 10**9, dtype=np.int32)
        smooth_or_fixed = outer_smooth | (~edit)
        for dx, dz, _ in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            v_lo[sl] = np.where(smooth_or_fixed, np.maximum(v_lo[sl], 16 * layers), v_lo[sl])
            v_hi[sl] = np.where(smooth_or_fixed, np.minimum(v_hi[sl], 16 * (layers + 1)), v_hi[sl])

        feasible_v = v_lo <= v_hi
        v_lo = np.where(feasible_v, v_lo, 16 * 69)
        v_hi = np.where(feasible_v, v_hi, 16 * 70)
        final_v = np.where(v_fixed, fixed_int, np.clip(np.rint(target_v).astype(np.int32), v_lo, v_hi))

        # 5A. High-contrast volcanic material map (vectorized macro-noise, ZERO 1x1 checkerboard!)
        n1_grid = macro_noise_np(cxs, czs, phase=0.0)
        n2_grid = macro_noise_np(cxs, czs, phase=2.2)

        mat_grid: list[list[str | None]] = [[None] * h for _ in range(w)]
        locked_mat = np.zeros((w, h), dtype=bool)

        for ix in range(w):
            wx = x0 + ix
            for iz in range(h):
                wz = z0 + iz
                if not edit[ix, iz]:
                    continue

                esdf = float(eff_sdf_c[ix, iz])
                vd = float(vd_c[ix, iz])
                n1 = float(n1_grid[ix, iz])
                n2 = float(n2_grid[ix, iz])
                on_cw = bool(cw_mask_c[ix, iz])
                dw = float(d_west_c[ix, iz])
                ds = float(d_se_c[ix, iz])

                if -4447 <= wx <= -4442 and 2151 <= wz <= 2161:
                    # Cracked scorched road edge beneath the charred Soviet truck
                    mat = "netherrack" if wz >= 2156 else "terracotta"
                    locked_mat[ix, iz] = True
                elif on_cw:
                    # Clean walkable obsidian/terracotta causeways (zero magma on path!)
                    if esdf > 3.0:
                        mat = "obsidian" if n1 > -0.35 else "terracotta"
                    elif esdf > -2.5:
                        mat = "netherrack" if n1 > -0.1 else "coarse_dirt"
                    else:
                        mat = "coarse_dirt" if esdf > -5.5 else "grass_block"
                    locked_mat[ix, iz] = True
                elif esdf >= 0.5 and (vd < 1.05 or dw < 0.30 or ds < 0.25):
                    # Broad glowing magma rivers & fiery pit hearts across all 3 sectors!
                    mat = "magma_block"
                    locked_mat[ix, iz] = True
                elif esdf >= 0.0 and (vd < 1.95 or dw < 0.42 or ds < 0.36):
                    # Crimson-red baked margin hugging every magma vein
                    mat = "red_terracotta"
                    locked_mat[ix, iz] = True
                elif esdf >= -0.5 and vd < 3.1:
                    mat = "terracotta"
                elif esdf >= 2.5:
                    # Pure velvety volcanic obsidian body with broad cohesive terracotta shelves
                    mat = "obsidian" if n1 > -0.45 else "terracotta"
                elif esdf >= -2.2:
                    # Scorched rim transition: dark ash / baked earth / obsidian lip
                    if n2 < -0.44:
                        mat = "soul_sand"
                    elif n1 > -0.05:
                        mat = "terracotta"
                    else:
                        mat = "netherrack"
                elif esdf >= -6.2:
                    # Organic ragged scorched soil lobes fading naturally into wild Svalka grass
                    mat = "coarse_dirt" if (esdf + 2.2 * n1 + 1.1 * n2) > -4.6 else "grass_block"
                else:
                    mat = "grass_block"

                mat_grid[ix][iz] = mat

        # 5B. Two-pass 3x3 majority speckle filter (eliminates any isolated 1x1 noise dots)
        speckles_cleaned = 0
        for _ in range(2):
            nxt_grid = [row[:] for row in mat_grid]
            for ix in range(1, w - 1):
                for iz in range(1, h - 1):
                    cur_m = mat_grid[ix][iz]
                    if cur_m is None or locked_mat[ix, iz]:
                        continue
                    nb_counts = Counter()
                    for dx_n in (-1, 0, 1):
                        for dz_n in (-1, 0, 1):
                            if dx_n == 0 and dz_n == 0:
                                continue
                            nm = mat_grid[ix + dx_n][iz + dz_n]
                            if nm is not None and nm not in ("magma_block", "red_terracotta"):
                                nb_counts[nm] += 1
                    if not nb_counts:
                        continue
                    best_m, best_c = nb_counts.most_common(1)[0]
                    if best_m != cur_m and nb_counts[cur_m] <= 2 and best_c >= 4:
                        nxt_grid[ix][iz] = best_m
                        speckles_cleaned += 1
            mat_grid = nxt_grid

        # 5C. Emit terrain columns
        magma_count = 0
        framed_ground_count = 0
        for ix in range(w):
            wx = x0 + ix
            for iz in range(h):
                wz = z0 + iz
                if not edit[ix, iz]:
                    self.surface_y[(wx, wz)] = int(orig_y[ix, iz])
                    self.surface_mat[(wx, wz)] = self.orig_top_mat[ix][iz]
                    continue

                ny = int(layers[ix, iz])
                oy = int(orig_y[ix, iz])
                mat = mat_grid[ix][iz] or "obsidian"
                esdf = float(eff_sdf_c[ix, iz])

                if outer_smooth[ix, iz] and mat != "magma_block" and not (-4447 <= wx <= -4442 and 2151 <= wz <= 2161):
                    c_vals = [int(final_v[ix + dx, iz + dz]) for dx, dz, _ in corners]
                    depths = tuple(max(0, min(16, cv - ny * 16)) for cv in c_vals)
                    if max(depths) == 0:
                        ny -= 1
                        depths = (16, 16, 16, 16)
                else:
                    depths = (16, 16, 16, 16)
                    if -4447 <= wx <= -4442 and 2151 <= wz <= 2161:
                        ny = 69

                # Clear old blocks above carved surface (including legacy old Gornilo mound & old truck)
                clear_top = max(oy, ny, 80 if (-4518 <= wx <= -4472 and 2078 <= wz <= 2120) else ny + 4)
                for cy in range(ny + 1, min(Y_MAX, clear_top + 2)):
                    cur_n = self.name((wx, cy, wz))
                    if cur_n in AIR:
                        continue
                    eff_cur = self.orig_effective_material((wx, cy, wz))
                    if cur_n in ALL_PLANTS or cur_n == FRAME or eff_cur in NATURAL_GROUND:
                        self.set_block(wx, cy, wz, "air")

                # Solid continuous volcanic rock / subsoil down to Y=58 (zero blackstone!)
                sub_mat = "obsidian" if esdf >= 0.0 else ("terracotta" if esdf >= -3.0 else "dirt")
                for fy in range(58, ny):
                    cur_n = self.name((wx, fy, wz))
                    eff_f = self.orig_effective_material((wx, fy, wz))
                    if (
                        cur_n in AIR
                        or cur_n == FRAME
                        or eff_f in (
                            "minecraft:blackstone",
                            "minecraft:polished_blackstone",
                            "minecraft:basalt",
                            "minecraft:soul_soil",
                            "minecraft:brown_terracotta",
                        )
                        or fy >= oy - 3
                    ):
                        self.set_block(wx, fy, wz, sub_mat)

                if mat == "magma_block":
                    self.set_block(wx, ny, wz, "magma_block")
                    magma_count += 1
                elif min(depths) == 16:
                    self.set_block(wx, ny, wz, mat)
                else:
                    self.set_collapsible(wx, ny, wz, mat, "up", depths)
                    framed_ground_count += 1

                self.surface_y[(wx, wz)] = ny
                self.surface_mat[(wx, wz)] = "minecraft:" + mat

        # Sweep all original banned positions (blackstone, basalt, soul_soil, brown_terracotta, melon)
        # including material-only scrub inside live tree aprons (never modifying trunks/leaves/heights!)
        stray_scrubbed = 0
        for x, y, z, orig_eff in self.orig_banned_positions:
            p = (x, y, z)
            if (x, z) in self.ruin_protected or z <= 2006 or x >= -4400:
                continue
            eff = self.effective_material(p)
            if eff not in (
                "minecraft:blackstone",
                "minecraft:polished_blackstone",
                "minecraft:basalt",
                "minecraft:soul_soil",
                "minecraft:brown_terracotta",
            ):
                continue
            cur = self.current(p)
            repl = "netherrack" if eff == "minecraft:soul_soil" else ("terracotta" if eff == "minecraft:brown_terracotta" else "obsidian")
            in_apron = (x, z) in self.tree_protected
            if get(cur, "Name") == FRAME:
                be = copy.deepcopy(self.current_be(p))
                be["camo"][1]["state"] = (10, camo_state(repl))
                props = dict(get(cur, "Properties", {}))
                face_val = props.get("face", (8, "up"))[1]
                new_blk = state(FRAME, face=face_val, waterlogged="false", solid="true", rot_split_line="false")
                self.put(p, new_blk, be, allow_tree_air=in_apron)
            else:
                self.put(p, state(repl), None, allow_tree_air=in_apron)
            if in_apron:
                self.scrubbed_tree_apron_cells.add(p)
            stray_scrubbed += 1

        # Collapse any legacy stacked ground framed_collapsible_blocks in the old crater footprint
        ground_camos = {
            "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:gravel",
            "minecraft:obsidian", "minecraft:netherrack", "minecraft:terracotta", "minecraft:red_terracotta",
            "minecraft:soul_sand",
        }
        legacy_stacked_fixed = 0
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if (x, z) in self.ruin_protected or z <= 2006 or x >= -4400:
                    continue
                up_ys = []
                for y in range(62, 84):
                    p = (x, y, z)
                    if self.name(p) == FRAME:
                        be = self.current_be(p)
                        if be and get(be, "face") == 1:
                            cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                            if cn in ground_camos:
                                up_ys.append((y, cn))
                if len(up_ys) > 1:
                    in_apron = (x, z) in self.tree_protected
                    for y_low, cn in up_ys[:-1]:
                        solid_mat = "dirt" if cn in ("minecraft:grass_block", "minecraft:coarse_dirt", "minecraft:dirt", "minecraft:gravel") else "obsidian"
                        self.put((x, y_low, z), state(solid_mat), None, allow_tree_air=in_apron)
                        if in_apron:
                            self.scrubbed_tree_apron_cells.add((x, y_low, z))
                        legacy_stacked_fixed += 1

        self.features["magma_vein_blocks"] = magma_count
        self.features["framed_ground_cells"] = framed_ground_count
        self.features["speckles_cleaned"] = speckles_cleaned
        self.features["stray_banned_scrubbed"] = stray_scrubbed
        self.features["legacy_stacked_framed_fixed"] = legacy_stacked_fixed

    # ------------------------------------------------------------------
    # PHASE 3: 18 Sculpted Curved Obsidian Fangs (strictly 6-connected!)
    # ------------------------------------------------------------------
    def _build_single_fang(
        self,
        base_xz: tuple[float, float],
        target_xz: tuple[float, float],
        height: float,
        inward_curve: float,
        r_rad0: float,
        r_tan0: float,
        twist_rad: float = 0.0,
    ) -> tuple[int, int, int, int]:
        """Sculpt one sweeping volcanic obsidian fang with glowing roots & strict 6-connected BFS filter."""
        bx, bz = base_xz
        sy = self.surface_y.get((int(round(bx)), int(round(bz))), 69)
        by = float(sy) - 2.0

        in_x, in_z = target_xz[0] - bx, target_xz[1] - bz
        in_len = max(1e-6, math.hypot(in_x, in_z))
        ux, uz = in_x / in_len, in_z / in_len
        c_tw, s_tw = math.cos(twist_rad), math.sin(twist_rad)
        ux, uz = ux * c_tw - uz * s_tw, ux * s_tw + uz * c_tw
        tx, tz = -uz, ux

        p0 = np.array([bx, by, bz], dtype=float)
        p1 = np.array([bx + ux * (inward_curve * 0.25), by + height * 0.62, bz + uz * (inward_curve * 0.25)], dtype=float)
        p2 = np.array([bx + ux * inward_curve, by + height, bz + uz * inward_curve], dtype=float)

        ts = np.linspace(0.0, 1.0, 64)
        spine = np.array([(1 - t) ** 2 * p0 + 2 * (1 - t) * t * p1 + t ** 2 * p2 for t in ts])

        x0 = max(BBOX[0] + 2, int(math.floor(spine[:, 0].min() - r_rad0 - 2)))
        x1 = min(EAST_LIMIT_X - 1, int(math.ceil(spine[:, 0].max() + r_rad0 + 2)))
        z0 = max(NORTH_LIMIT_Z + 1, int(math.floor(spine[:, 2].min() - r_rad0 - 2)))
        z1 = min(SOUTH_ROAD_INTACT_Z - 2, int(math.ceil(spine[:, 2].max() + r_rad0 + 2)))
        y0 = max(60, int(math.floor(by)))
        y1 = min(Y_MAX - 1, int(math.ceil(by + height + 1)))

        raw_cells: dict[tuple[int, int, int], str] = {}
        raw_t: dict[tuple[int, int, int], float] = {}

        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if (x, z) in self.tree_protected or (x, z) in self.ruin_protected:
                    continue
                if self.is_on_causeway(x + 0.5, z + 0.5):
                    continue
                if -4448 <= x <= -4441 and 2150 <= z <= 2162:
                    continue  # keep charred truck footprint clean
                for y in range(y0, y1 + 1):
                    pt = np.array([x + 0.5, y + 0.5, z + 0.5], dtype=float)
                    diffs = spine - pt
                    d2 = np.einsum("ij,ij->i", diffs, diffs)
                    idx = int(np.argmin(d2))
                    t = float(ts[idx])
                    cp = spine[idx]
                    rel = pt - cp

                    taper = (1.0 - t) ** 0.78
                    rr = max(0.58, r_rad0 * taper)
                    rt = max(0.55, r_tan0 * taper)

                    d_rad = float(rel[0] * ux + rel[2] * uz)
                    d_tan = float(rel[0] * tx + rel[2] * tz)
                    d_v = float(rel[1])

                    norm_d = (abs(d_rad) / rr) ** 1.65 + (abs(d_tan) / rt) ** 1.65 + (abs(d_v) / max(0.95, rr * 0.65)) ** 2.0
                    if norm_d > 1.0:
                        continue

                    inward_face = d_rad > 0.10 * rr and abs(d_tan) < 0.48 * rt
                    side_crack = d_rad > -0.18 * rr and abs(d_tan - 0.35 * rt * math.sin(t * 14.0)) < 0.34
                    if t < 0.28 and norm_d > 0.44 and (inward_face or side_crack):
                        mat = "magma_block" if (t < 0.20 and abs(d_tan) < 0.38 * rt) else "red_terracotta"
                    elif t < 0.34 and d_rad > -0.25 * rr and (inward_face or norm_d > 0.68):
                        mat = "terracotta"
                    else:
                        mat = "obsidian"

                    raw_cells[(x, y, z)] = mat
                    raw_t[(x, y, z)] = t

        # Strict 6-connected BFS filter from grounded base (y <= sy + 2) — eliminates ALL detached diagonal tips!
        kept = filter_6_connected(raw_cells, lambda p: p[1] <= sy + 2)
        pruned = len(raw_cells) - len(kept)

        blocks_placed = 0
        bevels_placed = 0
        root_magma = 0
        col_top: dict[tuple[int, int], tuple[int, str, float]] = {}

        for (x, y, z), mat in kept.items():
            self.set_block(x, y, z, mat)
            self.fang_cells.add((x, y, z))
            self.structure_cols.add((x, z))
            blocks_placed += 1
            if mat == "magma_block":
                root_magma += 1
            prev = col_top.get((x, z))
            if prev is None or y > prev[0]:
                col_top[(x, z)] = (y, mat, raw_t[(x, y, z)])

        # Ground base columns solidly into rim below
        for (x, z), (top_y, _, _) in col_top.items():
            low_y = min(y for y in range(y0, top_y + 1) if (x, y, z) in kept)
            if low_y <= sy + 3:
                cy = low_y - 1
                while cy >= 60 and self.name((x, cy, z)) in AIR:
                    self.set_block(x, cy, z, "obsidian")
                    self.fang_cells.add((x, cy, z))
                    cy -= 1

        # Crisp FramedBlocks volcanic beveling on sloped upper fang facets
        for (x, z), (top_y, mat, t) in col_top.items():
            if mat == "magma_block" or t < 0.18:
                continue
            nb_tops = [col_top.get((x + ox, z + oz), (top_y - 2,))[0] for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1))]
            if min(nb_tops) < top_y and max(nb_tops) >= top_y:
                c_depths = []
                for dx_c, dz_c in ((-1, -1), (-1, 1), (1, 1), (1, -1)):
                    h_x = col_top.get((x + dx_c, z), (top_y - 1,))[0]
                    h_z = col_top.get((x, z + dz_c), (top_y - 1,))[0]
                    h_d = col_top.get((x + dx_c, z + dz_c), (top_y - 1,))[0]
                    higher = sum(1 for hh in (h_x, h_z, h_d) if hh >= top_y)
                    c_depths.append(16 if higher >= 2 else (11 if higher == 1 else 5))
                if min(c_depths) < 16 and max(c_depths) >= 11:
                    self.set_collapsible(x, top_y, z, mat, "up", tuple(c_depths))
                    bevels_placed += 1

        return blocks_placed, bevels_placed, root_magma, pruned

    def build_all_obsidian_fangs(self):
        """Construct 18 towering curved obsidian fangs across all 3 connected lowland sectors."""
        # (base_xz, target_xz, height, inward_curve, r_rad0, r_tan0, twist_rad)
        fang_specs = [
            # === SECTOR 1: West/NW Main "Crown of Gornilo" (7 colossal fangs, peaks Y=83..90) ===
            ((-4510.5, 2099.0), (-4495.0, 2099.0), 16.5, 5.8, 3.9, 2.7, 0.05),   # West Titan (Y~90!)
            ((-4505.5, 2088.0), (-4495.0, 2099.0), 15.0, 5.2, 3.6, 2.4, -0.08),  # NW Giant
            ((-4505.5, 2110.0), (-4495.0, 2099.0), 15.0, 5.2, 3.6, 2.4, 0.08),   # SW Giant
            ((-4493.5, 2085.0), (-4495.0, 2099.0), 13.8, 4.4, 3.2, 2.2, 0.04),   # North Ridge Fang
            ((-4497.5, 2111.0), (-4495.0, 2099.0), 13.2, 4.2, 3.1, 2.1, -0.06),  # South Ridge Fang
            ((-4483.5, 2090.5), (-4495.0, 2099.0), 14.5, 4.8, 3.4, 2.3, 0.12),   # NE Gate Sentinel
            ((-4483.5, 2107.0), (-4495.0, 2099.0), 13.0, 4.2, 3.1, 2.1, -0.10),  # SE Gate Sentinel

            # === SECTOR 2: SE Main Glowing Canyon (5 massive fangs around Southern Basin, peaks Y=79..85) ===
            ((-4467.0, 2123.5), (-4455.0, 2134.0), 14.2, 4.8, 3.4, 2.3, 0.06),   # SE-West Giant
            ((-4441.5, 2121.0), (-4455.0, 2134.0), 13.5, 4.5, 3.2, 2.2, -0.08),  # SE-NE Fang
            ((-4442.0, 2142.0), (-4455.0, 2134.0), 14.5, 4.8, 3.4, 2.3, 0.07),   # SE-East Titan (cleanly tucked into basin!)
            ((-4465.0, 2146.5), (-4455.0, 2134.0), 13.0, 4.4, 3.1, 2.1, -0.05),  # SE-SW Fang
            ((-4455.5, 2156.5), (-4454.0, 2138.0), 11.8, 4.0, 3.0, 2.0, 0.04),   # South Truck-Edge Sentinel

            # === SECTOR 3: NE "Fiery Plume / Rift Tongue" (3 pairs = 6 leaning fangs, peaks Y=76..81) ===
            ((-4467.0, 2074.5), (-4455.0, 2073.0), 11.2, 3.8, 2.8, 1.9, 0.05),   # Plume Pair 1 West
            ((-4446.5, 2073.0), (-4456.0, 2073.0), 10.5, 3.5, 2.7, 1.9, -0.06),  # Plume Pair 1 East
            ((-4462.0, 2052.5), (-4452.0, 2052.0), 10.2, 3.4, 2.6, 1.8, 0.06),   # Plume Pair 2 West
            ((-4443.5, 2050.5), (-4452.0, 2052.0), 9.6, 3.2, 2.6, 1.8, -0.05),   # Plume Pair 2 East
            ((-4447.0, 2033.5), (-4438.0, 2031.0), 8.8, 3.0, 2.4, 1.7, 0.04),    # Plume Pair 3 West
            ((-4428.5, 2028.5), (-4437.0, 2031.0), 8.2, 2.8, 2.3, 1.6, -0.05),   # Plume Pair 3 East
        ]

        tot_b = tot_bev = tot_m = tot_pruned = 0
        for spec in fang_specs:
            b, bev, m, pr = self._build_single_fang(*spec)
            tot_b += b
            tot_bev += bev
            tot_m += m
            tot_pruned += pr

        self.features["crown_fangs_count"] = len(fang_specs)
        self.features["crown_fang_blocks"] = tot_b
        self.features["crown_fang_bevels"] = tot_bev
        self.features["fang_root_magma_blocks"] = tot_m
        self.features["fang_disconnected_tips_pruned"] = tot_pruned

    # ------------------------------------------------------------------
    # PHASE 4: Two Monumental Natural Obsidian Stone Arches (6-connected!)
    # ------------------------------------------------------------------
    def _build_single_arch(
        self,
        a0: np.ndarray,
        a_ctrl: np.ndarray,
        a1: np.ndarray,
        half_w_base: float,
        half_th_base: float,
    ) -> tuple[int, int, int]:
        """Sculpt one sweeping natural obsidian stone arch with double FramedBlocks bevels & 6-connected filter."""
        span_h = np.array([a1[0] - a0[0], 0.0, a1[2] - a0[2]], dtype=float)
        span_h /= np.linalg.norm(span_h)
        perp = np.array([-span_h[2], 0.0, span_h[0]], dtype=float)

        ts = np.linspace(0.0, 1.0, 96)
        spine = np.array([(1 - t) ** 2 * a0 + 2 * (1 - t) * t * a_ctrl + t ** 2 * a1 for t in ts])

        x0 = max(BBOX[0] + 2, int(math.floor(spine[:, 0].min() - 4)))
        x1 = min(EAST_LIMIT_X - 1, int(math.ceil(spine[:, 0].max() + 4)))
        z0 = max(NORTH_LIMIT_Z + 1, int(math.floor(spine[:, 2].min() - 4)))
        z1 = min(SOUTH_ROAD_INTACT_Z - 2, int(math.ceil(spine[:, 2].max() + 4)))
        y0 = 64
        y1 = min(Y_MAX - 1, int(math.ceil(spine[:, 1].max() + 3)))

        raw_cells: dict[tuple[int, int, int], str] = {}
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if (x, z) in self.tree_protected or (x, z) in self.ruin_protected:
                    continue
                for y in range(y0, y1 + 1):
                    if self.is_on_causeway(x + 0.5, z + 0.5) and y <= 73:
                        continue
                    pt = np.array([x + 0.5, y + 0.5, z + 0.5], dtype=float)
                    diffs = spine - pt
                    d2 = np.einsum("ij,ij->i", diffs, diffs)
                    idx = int(np.argmin(d2))
                    t = float(ts[idx])
                    cp = spine[idx]
                    rel = pt - cp

                    mid_factor = 4.0 * t * (1.0 - t)
                    half_w = half_w_base - 0.55 * mid_factor + 0.22 * math.sin(t * 11.0)
                    half_th = half_th_base - 0.70 * mid_factor

                    dw = abs(float(np.dot(rel, perp)))
                    dv = abs(float(rel[1]))
                    d_along = abs(float(rel[0] * span_h[0] + rel[2] * span_h[2]))

                    if (dw / half_w) ** 2 + (dv / half_th) ** 2 + (d_along / 1.85) ** 2 <= 1.0:
                        mat = "terracotta" if (rel[1] < -half_th * 0.45 and mid_factor > 0.35) else "obsidian"
                        raw_cells[(x, y, z)] = mat

        # Strict 6-connected BFS filter from grounded springing piers (y <= 71)
        kept = filter_6_connected(raw_cells, lambda p: p[1] <= 71)
        pruned = len(raw_cells) - len(kept)

        arch_blocks = 0
        arch_bevels = 0
        col_bounds: dict[tuple[int, int], list[int]] = {}

        for (x, y, z), mat in kept.items():
            self.set_block(x, y, z, mat)
            self.arch_cells.add((x, y, z))
            self.structure_cols.add((x, z))
            arch_blocks += 1
            if (x, z) not in col_bounds:
                col_bounds[(x, z)] = [y, y]
            else:
                col_bounds[(x, z)][0] = min(col_bounds[(x, z)][0], y)
                col_bounds[(x, z)][1] = max(col_bounds[(x, z)][1], y)

        # Ground both arch springing piers into bedrock
        for (x, z), (ly, _) in col_bounds.items():
            if ly <= 71:
                cy = ly - 1
                while cy >= 60 and self.name((x, cy, z)) in AIR:
                    self.set_block(x, cy, z, "obsidian")
                    self.arch_cells.add((x, cy, z))
                    cy -= 1

        # Smooth top extrados (up) & bottom intrados (down) with FramedBlocks bevels
        for (x, z), (ly, hy) in col_bounds.items():
            nb_hi = [col_bounds.get((x + ox, z + oz), [ly, hy - 1])[1] for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1))]
            if min(nb_hi) < hy and max(nb_hi) >= hy and (x, hy, z) not in self.fang_cells:
                c_d = []
                for dx_c, dz_c in ((-1, -1), (-1, 1), (1, 1), (1, -1)):
                    h_x = col_bounds.get((x + dx_c, z), [0, hy - 1])[1]
                    h_z = col_bounds.get((x, z + dz_c), [0, hy - 1])[1]
                    higher = int(h_x >= hy) + int(h_z >= hy)
                    c_d.append(16 if higher == 2 else (11 if higher == 1 else 6))
                if min(c_d) < 16:
                    self.set_collapsible(x, hy, z, "obsidian", "up", tuple(c_d))
                    arch_bevels += 1

            if ly >= 72 and self.name((x, ly - 1, z)) in AIR and (x, ly, z) not in self.fang_cells:
                nb_lo = [col_bounds.get((x + ox, z + oz), [ly + 1, hy])[0] for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1))]
                if max(nb_lo) > ly and min(nb_lo) <= ly:
                    c_d = []
                    for dx_c, dz_c in ((-1, 1), (-1, -1), (1, -1), (1, 1)):
                        l_x = col_bounds.get((x + dx_c, z), [ly + 1, 0])[0]
                        l_z = col_bounds.get((x, z + dz_c), [ly + 1, 0])[0]
                        lower = int(l_x <= ly) + int(l_z <= ly)
                        c_d.append(16 if lower == 2 else (11 if lower == 1 else 6))
                    if min(c_d) < 16:
                        mat_bot = self.effective_material((x, ly, z)).split(":")[-1]
                        self.set_collapsible(x, ly, z, mat_bot, "down", tuple(c_d))
                        arch_bevels += 1

        return arch_blocks, arch_bevels, pruned

    def build_stone_arches(self):
        """Build 2 sweeping volcanic obsidian stone arches: Main Crown Arch & SE Valley Arch."""
        arch_specs = [
            # 1. Main Western Crown Arch (crest Y ~ 82, spanning NE -> SW over the main fiery abyss)
            (np.array([-4485.0, 67.5, 2090.0]), np.array([-4495.0, 94.5, 2099.0]), np.array([-4505.0, 68.5, 2108.0]), 2.6, 2.4),
            # 2. SE Canyon Valley Arch (crest Y ~ 79.5, framing the southern basin & causeway)
            (np.array([-4466.0, 67.5, 2125.0]), np.array([-4454.0, 90.0, 2134.0]), np.array([-4441.0, 67.5, 2142.0]), 2.4, 2.2),
        ]
        tot_b = tot_bev = tot_pr = 0
        for spec in arch_specs:
            b, bev, pr = self._build_single_arch(*spec)
            tot_b += b
            tot_bev += bev
            tot_pr += pr

        self.features["stone_arches_count"] = len(arch_specs)
        self.features["stone_arch_blocks"] = tot_b
        self.features["stone_arch_bevels"] = tot_bev
        self.features["arch_disconnected_pruned"] = tot_pr

    # ------------------------------------------------------------------
    # PHASE 5: Rebuild Legacy Melon Truck -> Heat-Warped Charred Soviet Truck Wreck
    # ------------------------------------------------------------------
    def build_charred_truck_wreck(self):
        """Replace the old melon/yellow-wool truck at X[-4446..-4443], Z[2152..2160] with a dramatic
        charred, heat-warped Soviet truck wreck perched on the cracked road lip facing north into the rift.

        Materials: strictly STALKER_X256 `nether_bricks`, `terracotta`, `obsidian`, `spruce_wood`,
        `iron_bars` (radiator grille & broken cab pillar) + FramedBlocks bevels. ZERO `melon`,
        ZERO `black_concrete`, ZERO `yellow_wool`, ZERO ZCraft props.
        """
        # 1. Clear old melon/wool/glass/lever/framed_sloped_stairs cleanly
        for x in range(-4447, -4442):
            for z in range(2151, 2162):
                for y in range(70, 75):
                    self.set_block(x, y, z, "air")

        # 2. Organic scorched-earth & cracked road track under the truck (NO bright rectangular cobblestone pad!)
        for x in range(-4447, -4442):
            for z in range(2151, 2162):
                # Rounded organic contour under the wreck so rear wheels blend smoothly into the dark road/ash
                dx_t = (x + 0.5 - (-4444.5)) / 2.6
                dz_t = (z + 0.5 - 2156.0) / 5.4
                if dx_t * dx_t + dz_t * dz_t > 1.05:
                    continue
                if (x, z) in ((-4446, 2152), (-4446, 2153), (-4445, 2151)):
                    self.set_block(x, 69, z, "red_terracotta")
                elif z <= 2155:
                    self.set_block(x, 69, z, "terracotta" if x <= -4445 else "obsidian")
                elif z <= 2159:
                    self.set_block(x, 69, z, "terracotta" if x in (-4446, -4443) else "netherrack")
                else:
                    self.set_block(x, 69, z, "coarse_dirt" if x in (-4447, -4442) else "netherrack")
                self.surface_y[(x, z)] = 69

        # 3. Chassis & 4 charred obsidian tires at Y=70 (nose north Z=2152, cargo bed south Z=2156..2160)
        # Wheels on outer sides X=-4446 and X=-4443 at Z=2153 (front) and Z=2158..2159 (rear duals)
        for wx in (-4446, -4443):
            for wz in (2153, 2158, 2159):
                self.set_block(wx, 70, wz, "obsidian")
                self.truck_cells.add((wx, 70, wz))

        # Main steel frame rails X=-4445..-4444, Z=2152..2160
        for x in (-4445, -4444):
            for z in range(2152, 2161):
                self.set_block(x, 70, z, "terracotta" if z <= 2155 else "nether_bricks")
                self.truck_cells.add((x, 70, z))

        # Front charred steel bumper & radiator grille at Z=2152
        for x in (-4445, -4444):
            self.set_collapsible(x, 71, 2152, "nether_bricks", "up", (10, 14, 14, 10))
            self.truck_cells.add((x, 71, 2152))
        self.set_block(-4446, 70, 2152, "nether_bricks")
        self.set_block(-4443, 70, 2152, "nether_bricks")
        self.truck_cells.update({(-4446, 70, 2152), (-4443, 70, 2152)})

        # Hood Z=2153 (sloped heat-warped rusted hood)
        for x in (-4445, -4444):
            self.set_collapsible(x, 71, 2153, "terracotta", "up", (13, 16, 16, 13))
            self.truck_cells.add((x, 71, 2153))

        # Burned-out cab Z=2154..2155, Y=71..73 (hollow empty window frame, tilted warped roof!)
        for x in (-4446, -4445, -4444, -4443):
            self.set_block(x, 71, 2154, "nether_bricks" if x in (-4445, -4444) else "terracotta")
            self.set_block(x, 71, 2155, "nether_bricks")
            self.truck_cells.update({(x, 71, 2154), (x, 71, 2155)})
        # Cab back wall solid & corner window pillars (Y=72) — broken empty windshield on Z=2154!
        for x in (-4445, -4444):
            self.set_block(x, 72, 2155, "terracotta")
            self.truck_cells.add((x, 72, 2155))
        self.set_block(-4446, 72, 2155, "nether_bricks")
        self.set_block(-4443, 72, 2155, "nether_bricks")
        self.set_block(-4446, 72, 2154, "iron_bars", north="false", south="true", east="true", west="false", waterlogged="false")
        self.set_block(-4443, 72, 2154, "iron_bars", north="false", south="true", east="false", west="true", waterlogged="false")
        self.truck_cells.update({(-4446, 72, 2155), (-4443, 72, 2155), (-4446, 72, 2154), (-4443, 72, 2154)})
        # Warped thin charred cab roof (Y=73) sloped slightly downward to the west (toward the rift!)
        for x in (-4446, -4445, -4444, -4443):
            for z in (2154, 2155):
                d_w = 5 if x <= -4445 else 8
                d_e = 7 if x <= -4445 else 10
                self.set_collapsible(x, 73, z, "terracotta", "up", (d_w, d_w, d_e, d_e))
                self.truck_cells.add((x, 73, z))

        # Charred wooden/steel cargo bed Z=2156..2160 (Y=71 deck + broken sideboards Y=72)
        for z in range(2156, 2161):
            for x in (-4446, -4445, -4444, -4443):
                if x in (-4445, -4444):
                    self.set_block(x, 71, z, "spruce_wood", axis="z")
                    self.new_wood_cells.append((x, 71, z))
                else:
                    self.set_block(x, 71, z, "nether_bricks")
                self.truck_cells.add((x, 71, z))

        # Broken sideboards (west side partly collapsed/melted, east side intact low rail, tailgate snapped)
        for z in (2156, 2157, 2158, 2160):
            self.set_collapsible(-4443, 72, z, "nether_bricks", "up", (10, 10, 12, 12))
            self.truck_cells.add((-4443, 72, z))
        for z in (2156, 2159, 2160):
            self.set_collapsible(-4446, 72, z, "terracotta", "up", (8, 8, 10, 10))
            self.truck_cells.add((-4446, 72, z))
        # Scorched volcanic slag chunks dumped inside the burned cargo bed
        self.set_block(-4445, 72, 2157, "obsidian")
        self.set_collapsible(-4444, 72, 2158, "obsidian", "up", (10, 6, 8, 12))
        self.truck_cells.update({(-4445, 72, 2157), (-4444, 72, 2158)})

        for x, _, z in self.truck_cells:
            self.structure_cols.add((x, z))
        self.features["charred_truck_blocks"] = len(self.truck_cells)

    # ------------------------------------------------------------------
    # PHASE 6: Sleek, Natural Charred Spruce Silhouettes & Fallen Logs (NO 90-deg hooks!)
    # ------------------------------------------------------------------
    def _place_spruce(self, x: int, y: int, z: int, axis: str = "y") -> bool:
        if not self.in_bounds((x, y, z)) or (x, z) in self.tree_protected or (x, z) in self.ruin_protected:
            return False
        if z <= NORTH_LIMIT_Z or x >= EAST_LIMIT_X:
            return False
        self.set_block(x, y, z, "spruce_wood", axis=axis)
        self.new_wood_cells.append((x, y, z))
        return True

    def _build_sleek_charred_spruce(
        self,
        bx: int,
        bz: int,
        height: int,
        lean_x: float,
        lean_z: float,
        seed: int,
    ) -> bool:
        """Build an organic, asymmetric heat-bent charred spruce (ZERO telegraph-pole crossbars!).

        Each height level emits at most ONE broken limb in a single spiral-offset direction (varying
        lengths & irregular vertical spacing) + natural trunk lean so no 90-deg cross silhouette forms.
        """
        if any((bx + dx, bz + dz) in (self.tree_protected | self.ruin_protected) for dx in range(-3, 4) for dz in range(-3, 4)):
            return False
        sy = self.surface_y.get((bx, bz))
        if sy is None:
            return False

        # Asymmetric root buttress (only 2 roots)
        self._place_spruce(bx, sy, bz, "y")
        root_dirs = ((1, 0), (-1, 0), (0, 1), (0, -1))
        for k_r in (0, 1):
            rx, rz = root_dirs[(seed + k_r * 2 + (seed % 2)) % 4]
            rsy = self.surface_y.get((bx + rx, bz + rz), sy)
            self._place_spruce(bx + rx, rsy, bz + rz, "x" if rx else "z")
            self._place_spruce(bx + rx, rsy + 1, bz + rz, "y")

        # Natural continuous heat-swept lean (2-3 blocks total curve over 10-16m, 6-connected)
        trunk_pts: list[tuple[int, int, int]] = []
        cx, cz = bx, bz
        for h_i in range(1, height + 1):
            t = h_i / float(height)
            tx = bx + int(round(lean_x * (t ** 1.55)))
            tz = bz + int(round(lean_z * (t ** 1.55)))
            cy = sy + h_i
            while cx != tx:
                cx += 1 if tx > cx else -1
                self._place_spruce(cx, cy - 1, cz, "x")
            while cz != tz:
                cz += 1 if tz > cz else -1
                self._place_spruce(cx, cy - 1, cz, "z")
            self._place_spruce(cx, cy, cz, "y")
            trunk_pts.append((cx, cy, cz))

        # Strictly ONE asymmetric broken limb per irregular height step (never opposing crossbars!)
        dirs = ((1, 0), (0, 1), (-1, 0), (0, -1))
        h_cur = 4 + (seed % 2)
        limb_idx = 0
        while h_cur <= height - 2:
            tx, ty, tz = trunk_pts[h_cur - 1]
            frac = (h_cur - 4) / max(1.0, float(height - 5))
            dx, dz = dirs[(seed + limb_idx * 3 + (limb_idx // 2)) % 4]
            ax = "x" if dx != 0 else "z"
            bough_len = (3 if (limb_idx % 2 == 0) else 2) if frac < 0.45 else (2 if frac < 0.78 else 1)
            for step_i in range(1, bough_len + 1):
                self._place_spruce(tx + dx * step_i, ty, tz + dz * step_i, ax)
            # Slight upward snapped snag tip on only the lowest main limb for organic broken silhouette
            if limb_idx == 0 and bough_len >= 2:
                self._place_spruce(tx + dx * bough_len, ty + 1, tz + dz * bough_len, "y")
            h_cur += 2 if (limb_idx + seed) % 3 != 0 else 3
            limb_idx += 1
        return True

    def build_charred_forest_perimeter(self):
        """Place 6 varied asymmetric charred spruces, 2 interior burned stumps & 3 fallen logs."""
        tree_specs = [
            # 1. West hill crest overlooking Main Crown (14m, swept W)
            (-4520, 2103, 14, -2.4, 0.8, 1),
            # 2. North-central shoulder between Main Crown and NE Plume (16m, tall sentinel swept NW)
            (-4475, 2068, 16, -2.0, -2.2, 2),
            # 3. NE Plume western ridge (11m, shorter snapped spire)
            (-4471, 2039, 11, -2.2, -1.2, 3),
            # 4. East shoulder overlooking Central Junction (15m, swept E)
            (-4432, 2106, 15, 2.6, 0.9, 4),
            # 5. SE meadow flank overlooking Southern Canyon (13m, swept SE)
            (-4424, 2140, 13, 2.3, 1.5, 5),
            # 6. Southern outer rim west of truck (10m, low crooked veteran)
            (-4462, 2166, 10, -1.6, 2.0, 6),
        ]
        trees_built = 0
        for spec in tree_specs:
            if self._build_sleek_charred_spruce(*spec):
                trees_built += 1

        # 2 short charred split stumps (4-5m tall) marking where former interior trees burned down
        # inside the rift (kept low so they never obscure the two obsidian stone arches!)
        stumps_built = 0
        for sx, sz, sh in ((-4488, 2116, 4), (-4475, 2132, 5)):
            if (sx, sz) in self.tree_protected or (sx, sz) in self.ruin_protected:
                continue
            sy = self.surface_y.get((sx, sz))
            if sy is None:
                continue
            for h_i in range(0, sh + 1):
                self._place_spruce(sx, sy + h_i, sz, "y")
            self._place_spruce(sx + 1, sy + sh - 1, sz, "x")
            stumps_built += 1

        fallen_specs = [
            # Fallen trunk 1: East meadow outside Central Junction (9m)
            [(-4435, 2096), (-4434, 2096), (-4433, 2096), (-4432, 2096), (-4431, 2096),
             (-4430, 2097), (-4429, 2097), (-4428, 2097), (-4427, 2097)],
            # Fallen trunk 2: SE meadow east of Southern Basin (8m)
            [(-4430, 2149), (-4429, 2149), (-4428, 2149), (-4427, 2150),
             (-4426, 2150), (-4425, 2150), (-4424, 2151), (-4423, 2151)],
            # Fallen trunk 3: NE Plume north-western apron (8m)
            [(-4461, 2030), (-4460, 2029), (-4459, 2029), (-4458, 2028),
             (-4457, 2028), (-4456, 2027), (-4455, 2027), (-4454, 2027)],
        ]
        logs_built = 0
        for log_pts in fallen_specs:
            if any((lx, lz) in (self.tree_protected | self.ruin_protected) for lx, lz in log_pts):
                continue
            prev_y = None
            for i, (lx, lz) in enumerate(log_pts):
                sy = self.surface_y.get((lx, lz), 69)
                ly = sy + 1
                ax = "z" if (i + 1 < len(log_pts) and log_pts[i + 1][1] != lz and log_pts[i + 1][0] == lx) else "x"
                if prev_y is not None and abs(ly - prev_y) >= 1:
                    self._place_spruce(lx, prev_y, lz, ax)
                self._place_spruce(lx, ly, lz, ax)
                if i < 2:
                    self._place_spruce(lx, ly + 1, lz, ax)
                if self.name((lx, sy, lz)) == FRAME:
                    self.set_block(lx, sy, lz, "grass_block")
                prev_y = ly
            logs_built += 1

        self.features["charred_spruce_trees"] = trees_built
        self.features["interior_burned_stumps"] = stumps_built
        self.features["fallen_charred_logs"] = logs_built
        self.features["spruce_wood_blocks"] = len(self.new_wood_cells)

    # ------------------------------------------------------------------
    # PHASE 7: Strict Self-Validation (runs on BOTH dry-run and apply!)
    # ------------------------------------------------------------------
    def validate(self):
        x0, x1, z0, z1 = BBOX

        # 1. Verify ZERO forbidden blocks, ZERO ZCraft props, ZERO vanilla signs across ALL edits AND original banned spots!
        banned_found = []
        zcraft_found = []
        for p, blk in self.edits.items():
            n = get(blk, "Name")
            if n in FORBIDDEN_MATERIALS:
                banned_found.append((p, n))
            if n.startswith("minecraft:") and "sign" in n:
                banned_found.append((p, f"sign:{n}"))
            if n.startswith("zcraft_decorations:"):
                zcraft_found.append((p, n))
            if n.startswith("framedblocks:"):
                be = self.bes.get(p)
                cn = get(get(get(be or {}, "camo", {}), "state", {}), "Name", "")
                if cn in FORBIDDEN_MATERIALS:
                    banned_found.append((p, f"camo:{cn}"))
                rsl = get(get(blk, "Properties", {}), "rot_split_line", None)
                assert rsl == "false", f"Missing rot_split_line=false at {p}: {blk}"

        # Also re-check every single originally-banned position in the whole BBOX!
        for x, y, z, _ in self.orig_banned_positions:
            p = (x, y, z)
            if (x, z) in self.ruin_protected or z <= 2006 or x >= -4400:
                continue
            eff = self.effective_material(p)
            if eff in FORBIDDEN_MATERIALS:
                banned_found.append((p, f"residual:{eff}"))

        assert not banned_found, f"Forbidden blocks remain ({len(banned_found)}): {banned_found[:10]}"
        assert not zcraft_found, f"ZCraft props found in wild Gornilo v4: {zcraft_found[:5]}"

        # 2. All newly placed wood is strictly minecraft:spruce_wood
        for p in self.new_wood_cells:
            assert self.name(p) == "minecraft:spruce_wood", f"Non-spruce_wood at {p}: {self.name(p)}"

        # 3. Single-layer FramedBlocks ground check across all edited non-structure columns
        ground_camos = {
            "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:gravel",
            "minecraft:obsidian", "minecraft:netherrack", "minecraft:terracotta", "minecraft:red_terracotta",
            "minecraft:soul_sand",
        }
        edited_cols = {(x, z) for x, _, z in self.edits}
        for x, z in edited_cols:
            if (x, z) in self.structure_cols:
                continue
            up_ground_ys = []
            for y in range(60, 86):
                p = (x, y, z)
                if self.name(p) == FRAME:
                    be = self.current_be(p)
                    if be and get(be, "face") == 1:
                        cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if cn in ground_camos:
                            up_ground_ys.append(y)
            assert len(up_ground_ys) <= 1, f"Stacked ground framed blocks at ({x},{z}): ys={up_ground_ys}"

        # 4. Protected exterior live trees & NE ruins remain untouched (except material scrub & overhanging leaves inside zone!)
        for p in self.edits:
            assert (p[0], p[2]) not in self.ruin_protected, f"NE ruin touched at {p}"
            if (p[0], p[2]) in self.tree_protected:
                assert p in self.scrubbed_tree_apron_cells, f"Exterior live tree column mutated at {p}"
                orig_n = get(self.view.block(p), "Name")
                if orig_n.endswith("_leaves"):
                    assert p in self.interior_leaf_blocks, f"Exterior leaf touched outside polygon at {p}"
                else:
                    assert not orig_n.endswith(("_log", "_wood")), f"Exterior tree trunk touched at {p}: {orig_n}"

        # 4B. HARD CHECK: ZERO live leaves (*_leaves) and ZERO oak_log remain ANYWHERE inside ZONE_POLYGON!
        leaves_inside = []
        oak_inside = []
        for ix in range(self.w):
            wx = x0 + ix
            for iz in range(self.h):
                if not self.zone_poly_mask[ix, iz]:
                    continue
                wz = z0 + iz
                for y in range(60, Y_MAX + 1):
                    n = self.name((wx, y, wz))
                    if n.endswith("_leaves"):
                        leaves_inside.append((wx, y, wz, n))
                    elif n == "minecraft:oak_log" and float(self.zone_sdf_c[ix, iz]) >= 2.0:
                        oak_inside.append((wx, y, wz))
        assert not leaves_inside, f"Live leaves remain inside ZONE_POLYGON ({len(leaves_inside)}): {leaves_inside[:8]}"
        assert not oak_inside, f"Live oak_log trunks remain inside ZONE_POLYGON ({len(oak_inside)}): {oak_inside[:8]}"
        self.features["leaves_inside_polygon_after"] = 0

        # 5. Multi-point dry navigable BFS from the South Road edge (-4440, 2166) across ALL 3 sectors:
        #    -> SE Southern Basin Causeway (-4454, 2133)
        #    -> Central Junction (-4474, 2099)
        #    -> West Main Crown Causeway Heart (-4491, 2099)
        #    -> NE Plume Crossing (-4450, 2062)
        start = (-4440, 2166)
        targets = {
            "se_basin_heart": (-4454, 2133),
            "central_junction": (-4474, 2099),
            "west_crown_heart": (-4491, 2099),
            "ne_plume_crossing": (-4450, 2062),
        }
        q_bfs = deque([start])
        seen = {start}
        while q_bfs:
            cx, cz = q_bfs.popleft()
            cy = self.surface_y[(cx, cz)]
            for nx, nz in ((cx + 1, cz), (cx - 1, cz), (cx, cz + 1), (cx, cz - 1)):
                if (nx, nz) in seen or (nx, nz) not in self.surface_y:
                    continue
                ny = self.surface_y[(nx, nz)]
                if abs(ny - cy) > 1:
                    continue
                if self.name((nx, ny, nz)) == "minecraft:magma_block":
                    continue
                if any(self.name((nx, ny + h_off, nz)) not in AIR | ALL_PLANTS for h_off in (1, 2)):
                    continue
                seen.add((nx, nz))
                q_bfs.append((nx, nz))
        for label, tgt in targets.items():
            assert tgt in seen, f"Navigable dry path blocked to {label} {tgt}! Reachable={len(seen)}"

        # 6. Verify monumental scale across the full lowland
        max_fang_y = max(y for _, y, _ in self.fang_cells)
        min_chasm_y = min(self.surface_y.values())
        total_magma = self.features["magma_vein_blocks"] + self.features["fang_root_magma_blocks"]
        assert max_fang_y >= 86, f"Main crown too low: {max_fang_y}"
        assert min_chasm_y <= 62, f"Chasm too shallow: {min_chasm_y}"
        assert total_magma >= 400, f"Too few magma veins for 145m rift: {total_magma}"

        self.features["max_crown_y"] = max_fang_y
        self.features["min_chasm_y"] = min_chasm_y
        self.features["total_relief_meters"] = max_fang_y - min_chasm_y
        self.features["total_magma_veins"] = total_magma
        self.features["navigable_reachable_cells"] = len(seen)
        self.features["validation_passed"] = 1

    def build_all(self) -> "GorniloV4Plan":
        self.survey()
        self.build_lowland_rift_terrain()
        self.build_all_obsidian_fangs()
        self.build_stone_arches()
        self.build_charred_truck_wreck()
        self.build_charred_forest_perimeter()
        self.validate()
        return self


def _execute_plan(apply: bool) -> dict:
    view = WorldView(WORLD)
    plan = GorniloV4Plan(view).build_all()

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
        reg_path = Path(plan.view.originals[(cx, cz)][0])
        raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
        assert write_nbt(*read_nbt(raw)) == raw, f"Lossy NBT roundtrip on chunk {(cx, cz)}"

    BACKUPS.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=f"{NAME}-stage-", dir=BACKUPS) as folder:
        stage = Path(folder)
        paths, changes = stage_plan(plan, stage, compact_palette=True)
        for raw in paths:
            refresh_chunk_timestamps(
                stage / Path(raw).name,
                [c for c in changes if plan.view.originals[c][0] == raw],
            )

        summary = {
            "world": str(WORLD),
            "zone_id": "svalka_gornilo",
            "bbox": list(BBOX),
            "applied": False,
            "game_tested": False,
            "cells_changed": len(journal),
            "geometry_chunks": len(geometry),
            "lighting_halo_chunks": len(halo - geometry),
            "regions_affected": sorted(Path(p).name for p in paths),
            "zone_polygon": ZONE_POLYGON,
            "zone_area_m2": round(polygon_area(ZONE_POLYGON), 1),
            "features": dict(plan.features),
            "constraints_verified": {
                "zero_manmade_structures_or_props": True,
                "zero_blackstone_or_banned": True,
                "zero_black_concrete_brown_terracotta_melon": True,
                "zero_lava_fire_vanilla_lights_signs": True,
                "all_fangs_and_arches_6_connected": True,
                "zero_leaves_inside_zone_polygon": True,
                "spruce_wood_only_new_trees": True,
                "single_layer_framed_ground_rot_split_false": True,
                "multi_sector_navigable_bfs": True,
            },
        }

        if not apply:
            print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False), flush=True)
            return summary

        original_hashes = world_hashes(WORLD)
        template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None

        backup = BACKUPS / f"{NAME}-{datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')}"
        backup.mkdir(parents=True, exist_ok=True)
        originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
        summary.update(
            backup=str(backup),
            original_sha256={str(p): digest(p) for p in originals},
            final_sha256={str(p): digest(stage / p.name) for p in originals},
        )
        for p, raw in originals.items():
            assert p.read_bytes() == raw, f"Region modified externally during staging: {p}"
            (backup / p.name).write_bytes(raw)
            assert digest(backup / p.name) == summary["original_sha256"][str(p)]

        (backup / "block-journal.json.gz").write_bytes(
            gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
        )
        report_path = backup / "report.json"
        report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

        replaced: list[Path] = []
        try:
            for p, raw in originals.items():
                assert p.read_bytes() == raw
            for p in sorted(originals):
                fd, tmp_name = tempfile.mkstemp(prefix=f".{NAME}-", suffix=".tmp", dir=p.parent)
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

            actual = WorldView(WORLD)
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

            final_hashes = world_hashes(WORLD)
            changed_rel = {str(p.relative_to(WORLD)) for p in originals}
            assert final_hashes.keys() == original_hashes.keys()
            assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
            if template_hashes is not None:
                assert template_hashes == world_hashes(TEMPLATE), "Protected character template mutated!"

            summary.update(
                applied=True,
                template_unchanged=True,
                unchanged_world_files_verified=len(final_hashes) - len(changed_rel),
            )
            report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
        except BaseException:
            for p in reversed(replaced):
                shutil.copyfile(backup / p.name, p)
                assert p.read_bytes() == originals[p]
            raise

        print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False), flush=True)
        return summary


def run(apply: bool = False) -> dict:
    assert WORLD.resolve() == (INSTANCE / "saves/projecty-world").resolve()
    if not apply:
        return _execute_plan(apply=False)

    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            return _execute_plan(apply=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write verified region changes to saves/projecty-world")
    args = parser.parse_args()
    run(apply=args.apply)


if __name__ == "__main__":
    main()
