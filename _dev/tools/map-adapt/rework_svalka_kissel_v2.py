"""Rotten Bowl: Kissel (svalka_forest_kissel) v2.2 — Authorial Chemical Arch-Anomaly Overhaul.

Transforms the 13-meter forested sinkhole in Svalka (`saves/projecty-world`,
center ~ -3607 / 57 / 2064) into a dramatic ruptured Soviet chemical disposal
bowl ("Химмогильник / Прорванный коллектор") framed beneath the re-textured
ancient deadwood Y-arch:
  1. Giant Y-Arch Texture Overhaul (ALL 875 `oak_log`/`spruce_log` blocks):
     Replaces every exposed cut-log end-grain block in the overhead Y-arch with
     `minecraft:spruce_wood` (bark on all 6 faces, branch-aligned axes, ZERO
     pale log rings!), draped with organic macro-clusters of damp `moss_carpet`
     / `moss_block` along the top spine and hanging `minecraft:vine` curtains
     underneath. All exterior living spruce trees + leaves remain 100% intact.
  2. Macro-Cluster Single-Layer FramedBlocks 9.4.3 Terrain (`rot_split_line="false"`):
     - Natural wild forested western rim (no artificial camp/pad/props on the rim)
       with a gentle earthen descent path into the crater and sparse wild grass/fern.
     - Breaks up the artificial concentric "amphitheater" 1-block rings along
       the northern/NW wall with three large asymmetric landslides, an eroded
       gully under the north arch root, and jagged rock/clay outcrops blended
       smoothly via single-layer 1/16th-block FramedBlocks slopes.
     - Eliminates ALL 1x1 checkerboard/speckle noise using low-frequency
       2D value noise (wavelength 7-9 blocks) + 2-pass 3x3 majority/speckle
       filtering -> cohesive macro-patches (>= 4-6 blocks) of wet earth, dark
       mud, exposed rock strata, and wide continuous acid-green `moss_block`
       runoff rivers spilling from the collector & cistern into the bottom bowl.
  3. Monumental Ruptured Soviet Concrete Collector (`X[-3592..-3581], Z[2046..2059]`):
     Large 14m-wide concrete portal headwall with bold sloped wing buttresses,
     two huge 5x5-outer / 3x3-hollow-bore cylindrical concrete/steel discharge
     pipes jutting 4 blocks out of the NE cliff into deep coal-dark culvert
     chambers, shattered crown rebar, wall-mounted `raidpack:bunker_cable`,
     and three wide breached concrete retaining terraces pouring vivid green
     acid cascades into the central basin.
  4. Enlarged Smooth Tilted Soviet Chemical Cistern (`X[-3592..-3582], Z[2060..2064]`):
     10-block-long, 5x5-diameter rounded cylindrical rusted tank (smoothly
     chamfered with FramedBlocks, zero blocky stubbiness) with 3 steel bands
     (`black_concrete`), hazard stripe (`emerald_ore`), top inspection hatch
     (`iron_trapdoor`), and a breached hollow lower nose spilling acid sludge.
  5. Clean Forklift Wreck & Chemical Island (`X[-3604..-3597], Z[2064..2069], Y=58`):
     Half-submerged corroded Soviet forklift (peeling faded blue-gray steel
     `cyan_wool` + rust, closed U-frame lift mast without stray vertical black
     sticks) paired cleanly with an IBC tank (`shui_xiang_1`), biohazard drums
     (`du_yao_tong_1`, `du_yao_tong_2`), and concrete terrace rubble.

Strict safety guarantees:
  - Dry-run by default; pass `--apply` for transactional write.
  - Hard boundaries: NEVER touches `Z >= 2093` (`svalka_exfil_east` 100% clear)
    or `X >= -3553` (Dark Valley). All edits stay within `X[-3637..-3578], Z[2039..2090]`.
  - Zero forbidden blocks (blackstone, polished_blackstone, coal_block, barrel,
    green_terracotta, bone_block, lava, fire, vanilla lights, vanilla signs,
    vanilla chains) in both BlockStates and FramedBlocks camo states.
  - Exclusive `session.lock` on `--apply`, lossless NBT round-trip check, staged
    writes, `refresh_chunk_timestamps`, `Heightmaps` & lighting reset (`isLightOn=0`,
    `SkyLight`/`BlockLight` removed), SHA-256 backup + exact block/BE journal,
    post-write `verify_changed`, and SHA-256 verification of all untouched world
    files + protected template `minecraft/projecty/projecty-world`.
  - Never edits `raidpack_zones.json`.
"""
from __future__ import annotations

import argparse
import contextlib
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

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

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
import audit_floating_props as prop_audit  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
NAME = "svalka-kissel-v2"
FRAME = "framedblocks:framed_collapsible_block"

# Strict working bounds (well inside allowed X[-3638..-3577], Z[2037..2092],
# leaving >= 3-block buffer before Z=2093 / svalka_exfil_east and >= 25m before X=-3553)
BOUNDS = (-3637, -3578, 2039, 2090)  # x0, x1, z0, z1 inclusive
Y_MIN, Y_MAX = 51, 82  # Raised to 82 to cover full overhead Y-arch (Y=66..80) + moss caps

# Exact cells of the 3 small v1 snags from rework_svalka_kissel.py (safe to replace)
OLD_V1_SNAG_CELLS = (
    {(-3624, y, 2060) for y in range(63, 69)}
    | {(-3623, 67, 2060), (-3622, 67, 2060)}
    | {(-3590, y, 2067) for y in range(66, 70)}
    | {(-3589, 68, 2067), (-3588, 68, 2067)}
    | {(-3607, y, 2080) for y in range(64, 69)}
    | {(-3606, 67, 2080), (-3605, 67, 2080)}
)

SOIL_MATS = {
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:rooted_dirt",
    "minecraft:moss_block",
    "minecraft:mud",
    "minecraft:gravel",
    "minecraft:clay",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
}

CLEARABLE_SURFACE = PLANTS | {
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:allium",
    "minecraft:azure_bluet",
    "minecraft:oxeye_daisy",
    "minecraft:moss_carpet",
    "minecraft:vine",
    "minecraft:snow",
    "minecraft:brown_mushroom",
    "minecraft:red_mushroom",
}

FORBIDDEN_BLOCKS = {
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
    "minecraft:coal_block",
    "minecraft:barrel",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:chain",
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
    "minecraft:magma_block",
}

FACE_INDEX = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}


def smoothstep(t: float) -> float:
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def det_hash(x: int, y: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + y * 668265263 + z * 2147483647 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def value_noise_2d(x: float, z: float, scale: float, salt: int = 0) -> float:
    """Smooth low-frequency 2D value noise in [0, 1] with wavelength `scale` blocks."""
    sx = x / scale
    sz = z / scale
    x0 = math.floor(sx)
    z0 = math.floor(sz)
    tx = smoothstep(sx - x0)
    tz = smoothstep(sz - z0)
    v00 = det_hash(x0, 0, z0, salt)
    v10 = det_hash(x0 + 1, 0, z0, salt)
    v01 = det_hash(x0, 0, z0 + 1, salt)
    v11 = det_hash(x0 + 1, 0, z0 + 1, salt)
    a = v00 * (1.0 - tx) + v10 * tx
    b = v01 * (1.0 - tx) + v11 * tx
    return a * (1.0 - tz) + b * tz


def fbm_2d(x: float, z: float, scale: float = 8.0, salt: int = 0) -> float:
    """Two-octave smooth low-frequency noise (strictly macro-clusters, zero 1x1 noise)."""
    return 0.72 * value_noise_2d(x, z, scale, salt) + 0.28 * value_noise_2d(x, z, scale * 0.55, salt + 31)


def dist_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> tuple[float, float]:
    dx, dz = bx - ax, bz - az
    denom = dx * dx + dz * dz
    if denom <= 1e-9:
        return math.hypot(px - ax, pz - az), 0.0
    t = max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / denom))
    return math.hypot(px - (ax + t * dx), pz - (az + t * dz)), t


def polyline_dist_and_height(px: float, pz: float, pts: list[tuple[float, float, float]]) -> tuple[float, float]:
    best_d = 1e9
    best_h = pts[0][2]
    for a, b in zip(pts, pts[1:]):
        d, t = dist_to_segment(px, pz, a[0], a[1], b[0], b[1])
        if d < best_d:
            best_d = d
            best_h = a[2] + t * (b[2] - a[2])
    return best_d, best_h


def make_framed_be(pos: tuple[int, int, int], camo_state: dict, face: str, depths: tuple[int, int, int, int]) -> dict:
    """Create a FramedBlocks 9.4.3 collapsible block entity with rot_split_line=0."""
    assert len(depths) == 4 and all(0 <= d <= 16 for d in depths) and max(depths) > 0, (pos, depths)
    offsets = sum((16 - d) << (5 * i) for i, d in enumerate(depths))
    return {
        "id": (8, FRAME),
        "keepPacked": (1, 0),
        "x": (3, pos[0]),
        "y": (3, pos[1]),
        "z": (3, pos[2]),
        "camo": (
            10,
            {
                "type": (8, "framedblocks:block"),
                "state": (10, copy.deepcopy(camo_state)),
            },
        ),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 0),
        "face": (3, FACE_INDEX[face]),
        "offsets": (3, offsets),
    }


def make_framed_block(face: str = "up") -> dict:
    return state(
        FRAME,
        face=face,
        solid="true",
        waterlogged="false",
        rot_split_line="false",
    )


def decode_framed_corner_heights(by: int, be: dict) -> tuple[int, int, int, int]:
    """Return 1/16-block heights (NW, SW, SE, NE) for an UP collapsible block."""
    if not be or get(be, "face", 1) != 1 or "offsets" not in be:
        top = (by + 1) * 16
        return (top, top, top, top)
    off = get(be, "offsets", 0)
    return tuple((by + 1) * 16 - ((off >> (5 * i)) & 31) for i in range(4))


class PlanWorldAdapter:
    """Adapter presenting post-edit plan state to `audit_floating_props` for dry-run verification."""

    def __init__(self, plan: "KisselV2Plan"):
        self.plan = plan
        self.entities = _PlanEntityMap(plan)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self.plan.current(pos)


class _PlanEntityMap:
    def __init__(self, plan: "KisselV2Plan"):
        self.plan = plan

    def get(self, pos: tuple[int, int, int], default=None):
        if pos in self.plan.edits:
            return self.plan.bes.get(pos, default)
        return self.plan.view.entities.get(pos, default)


class KisselV2Plan(OfficePlan):
    def __init__(self, view: WorldView):
        super().__init__(view)
        self.features = Counter()
        self.prop_log: list[dict] = []
        self.living_tree_cells: set[tuple[int, int, int]] = set()
        self.y_arch_cells: set[tuple[int, int, int]] = set()
        self.locked_cols: set[tuple[int, int]] = set()
        self.surf_y: dict[tuple[int, int], int] = {}
        self.surf_hs: dict[tuple[int, int], tuple[int, int, int, int]] = {}
        self.surf_mat: dict[tuple[int, int], str] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_mat: dict[tuple[int, int], str] = {}
        self.terrain_framed_cols: set[tuple[int, int]] = set()

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def _check_block_allowed(self, pos: tuple[int, int, int], blk: dict, be: dict | None, *, allow_y_arch: bool = False):
        x, y, z = pos
        x0, x1, z0, z1 = BOUNDS
        assert x0 <= x <= x1 and z0 <= z <= z1 and Y_MIN <= y <= Y_MAX, f"Out of strict bounds: {pos}"
        assert z < 2093, f"Violated southern exfil safety boundary Z>=2093: {pos}"
        assert x < -3553, f"Violated eastern Dark Valley boundary X>=-3553: {pos}"

        n = get(blk, "Name")
        assert n not in FORBIDDEN_BLOCKS, f"Forbidden block {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign forbidden at {pos}: {n}"
        if n.endswith("_log") or n.endswith("_wood"):
            assert n == "minecraft:spruce_wood", f"All deadwood/Y-arch wood must be minecraft:spruce_wood, got {n} at {pos}"
        if be is not None and get(be, "id") == FRAME:
            camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
            assert camo_n not in FORBIDDEN_BLOCKS, f"Forbidden FramedBlocks camo {camo_n} at {pos}"
            assert not (camo_n.startswith("minecraft:") and "sign" in camo_n), f"Forbidden sign camo at {pos}"

        orig_n = get(self.view.block(pos), "Name")
        assert not orig_n.startswith("examplemod:"), f"Protected mod block {orig_n} at {pos}"
        assert pos not in self.living_tree_cells, f"Attempted to modify living tree cell {pos} ({orig_n})"
        if not allow_y_arch and pos in self.y_arch_cells:
            raise AssertionError(f"Unexpected overwrite of Y-arch cell {pos} outside Y-arch overhaul")
        if "leaves" in orig_n:
            raise AssertionError(f"Attempted to modify leaves at {pos}: {orig_n}")
        if orig_n == "minecraft:cobblestone_wall":
            raise AssertionError(f"Attempted to modify living tree wall branch at {pos}")

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None, *, allow_y_arch: bool = False):
        self._check_block_allowed(pos, blk, be, allow_y_arch=allow_y_arch)
        orig_b = self.view.block(pos)
        orig_be = self.view.entities.get(pos)
        if blk == orig_b and be == orig_be:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = blk
        if be is None:
            self.bes.pop(pos, None)
        else:
            self.bes[pos] = copy.deepcopy(be)

    def put_mat(self, pos: tuple[int, int, int], mat: str, *, allow_y_arch: bool = False, **props):
        self.put(pos, state(mat, **props), None, allow_y_arch=allow_y_arch)

    def put_air(self, pos: tuple[int, int, int], *, allow_y_arch: bool = False):
        self.put(pos, state("air"), None, allow_y_arch=allow_y_arch)

    def put_framed(
        self,
        pos: tuple[int, int, int],
        camo_mat: str,
        face: str,
        depths: tuple[int, int, int, int],
        **camo_props,
    ):
        if all(d == 16 for d in depths):
            self.put_mat(pos, camo_mat, **camo_props)
            return
        if all(d == 0 for d in depths):
            self.put_air(pos)
            return
        camo_st = state(camo_mat, **camo_props)
        blk = make_framed_block(face=face)
        be = make_framed_be(pos, camo_st, face, depths)
        self.put(pos, blk, be)

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self.put(pos, state("raidpack:bunker_cable", axis=axis, mount=mount), None)
        self.features["bunker_cables"] += 1

    def place_prop(self, pid: str, pos: tuple[int, int, int], facing: str, role: str, group: str):
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft prop shape: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        for dx, dy, dz in cells:
            if dy < 0:
                continue
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            qn = self.cur_name(q)
            assert qn in AIR | CLEARABLE_SURFACE, f"Prop {pid} at {pos} collides with {qn} at {q}"

        foot_cols = {(pos[0] + dx, pos[2] + dz) for dx, dy, dz in cells if dy == 0}
        for fx, fz in foot_cols:
            below = (fx, pos[1] - 1, fz)
            bn = self.cur_name(below)
            assert bn not in AIR | CLEARABLE_SURFACE and bn != FRAME, (
                f"Prop {pid} at {pos} needs full solid block at {below}, found {bn}"
            )

        for dx, dy, dz in sorted(cells):
            if dy < 0:
                continue
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            if q == pos:
                self.put(q, state("zcraft_decorations:" + pid, facing=facing), None)
            else:
                be = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(pos)),
                    "BlockName": (8, pid),
                    "Facing": (1, DIRECTION[facing]),
                }
                self.put(q, state("zcraft_decorations:collision_proxy"), be)

        self.prop_log.append(
            {
                "id": pid,
                "pos": list(pos),
                "facing": facing,
                "role": role,
                "group": group,
                "cells": len([c for c in cells if c[1] >= 0]),
            }
        )
        self.features["zcraft_props"] += 1

    # ------------------------------------------------------------------
    # PHASE 1: SURVEY EXISTING TOPOGRAPHY, GIANT Y-ARCH & LIVING TREES
    # ------------------------------------------------------------------
    def survey(self):
        x0, x1, z0, z1 = BOUNDS
        gx0, gx1, gz0, gz1 = x0 - 2, x1 + 2, z0 - 2, z1 + 2

        living_anchor_cols: set[tuple[int, int]] = set()
        y_arch_foot_cols: set[tuple[int, int]] = set()

        for x in range(gx0, gx1 + 1):
            for z in range(gz0, gz1 + 1):
                col_living_ys: list[int] = []
                col_arch_ys: list[int] = []
                top_y = None
                top_hs = None
                top_mat = "minecraft:grass_block"

                for y in range(96, 48, -1):
                    p = (x, y, z)
                    b = self.view.block(p)
                    n = get(b, "Name")
                    if n in AIR:
                        continue
                    if n in ("minecraft:oak_log", "minecraft:spruce_log"):
                        # Giant Y-arch deadwood logs (explicitly re-textured in Phase 1B)
                        self.y_arch_cells.add(p)
                        col_arch_ys.append(y)
                    elif (n.endswith("_wood") or n.endswith("_log")) and p not in OLD_V1_SNAG_CELLS:
                        # Exterior living spruce trees
                        self.living_tree_cells.add(p)
                        col_living_ys.append(y)
                    elif "leaves" in n or n == "minecraft:cobblestone_wall":
                        self.living_tree_cells.add(p)
                        col_living_ys.append(y)

                    if top_y is None:
                        if n == FRAME:
                            be = self.view.entities.get(p, {})
                            cm = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                            if cm in SOIL_MATS:
                                top_y = y
                                top_hs = decode_framed_corner_heights(y, be)
                                top_mat = cm
                        elif n in SOIL_MATS:
                            top_y = y
                            t16 = (y + 1) * 16
                            top_hs = (t16, t16, t16, t16)
                            top_mat = n

                assert top_y is not None, f"Missing terrain surface at {(x, z)}"
                self.surf_y[(x, z)] = top_y
                self.surf_hs[(x, z)] = top_hs
                self.surf_mat[(x, z)] = top_mat

                if col_living_ys and min(col_living_ys) <= top_y + 4:
                    living_anchor_cols.add((x, z))
                # Lock only exact ground-touching feet of Y-arch (not high overhang over north slope!)
                if col_arch_ys and min(col_arch_ys) <= top_y + 2:
                    y_arch_foot_cols.add((x, z))

        # Build locked columns mask: outer 2-block rim + 2m margin around living trees + 1m around Y-arch feet
        for x in range(gx0, gx1 + 1):
            for z in range(gz0, gz1 + 1):
                if x <= x0 + 1 or x >= x1 - 1 or z <= z0 + 1 or z >= z1 - 1:
                    self.locked_cols.add((x, z))
        for tx, tz in living_anchor_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        self.locked_cols.add((tx + dx, tz + dz))
        for tx, tz in y_arch_foot_cols:
            for dx in range(-1, 2):
                for dz in range(-1, 2):
                    self.locked_cols.add((tx + dx, tz + dz))

        # Remove the 3 old primitive v1 L-shaped snags (21 blocks total) cleanly
        removed_v1 = 0
        for p in sorted(OLD_V1_SNAG_CELLS):
            if get(self.view.block(p), "Name") == "minecraft:spruce_wood":
                self.put_air(p)
                removed_v1 += 1

        self.features["old_v1_snag_blocks_replaced"] = removed_v1
        self.features["y_arch_logs_found"] = len(self.y_arch_cells)
        self.features["living_tree_cells_protected"] = len(self.living_tree_cells)
        self.features["locked_terrain_columns"] = len(self.locked_cols)

    # ------------------------------------------------------------------
    # PHASE 1B: OVERHAUL GIANT Y-ARCH (ZERO CUT-LOG RINGS! BARK + MOSS + VINES)
    # ------------------------------------------------------------------
    def overhaul_y_arch(self):
        """Replace ALL 875 `oak_log`/`spruce_log` blocks in the overhead Y-arch with
        `minecraft:spruce_wood` (bark on all 6 faces, proper branch axes), then drape
        macro-patches of damp moss on top and hanging vine curtains along the underside."""
        for p in sorted(self.y_arch_cells):
            x, y, z = p
            if not (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3] and Y_MIN <= y <= Y_MAX):
                continue
            # Align bark grain naturally along each branch of the Y-arch
            if z <= 2061:
                axis = "z"  # North leg runs N-S
            elif x >= -3608:
                axis = "x"  # East branch runs W-E
            else:
                # SW branch runs diagonally NE->SW: alternate cleanly in macro-segments
                axis = "x" if ((x + z) // 3) % 2 == 0 else "z"
            self.put_mat(p, "spruce_wood", axis=axis, allow_y_arch=True)
            self.features["y_arch_spruce_wood_replaced"] += 1

        # Drape organic macro-patches of moss_carpet & occasional moss_block along the upper spine
        # (smooth low-frequency noise so moss forms cohesive damp blankets, never 1x1 speckle!)
        for p in sorted(self.y_arch_cells):
            x, y, z = p
            above = (x, y + 1, z)
            if above in self.y_arch_cells or above in self.living_tree_cells:
                continue
            if not (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3] and Y_MIN <= above[1] <= Y_MAX):
                continue
            if self.cur_name(above) not in AIR:
                continue
            m_noise = fbm_2d(x, z, scale=5.5, salt=901)
            # Heavier moss toward the central humid junction above the toxic pit
            dist_center = math.hypot((x + 3608.0) / 14.0, (z - 2063.0) / 14.0)
            thresh = 0.44 + 0.18 * min(1.0, dist_center)
            if m_noise > thresh:
                # Occasional thicker moss mound in recessed top hollows (surrounded on >=2 sides by higher arch wood)
                higher_nb = sum(
                    1
                    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                    if (x + dx, y + 1, z + dz) in self.y_arch_cells
                )
                if higher_nb >= 2 and m_noise > thresh + 0.14:
                    self.put_mat(above, "moss_block")
                    self.features["y_arch_moss_blocks"] += 1
                else:
                    self.put_mat(above, "moss_carpet")
                    self.features["y_arch_moss_carpets"] += 1

        # Hang ragged vine curtains from the lower edges of the overhanging arch branches
        vine_anchors = 0
        for p in sorted(self.y_arch_cells):
            x, y, z = p
            if y < 70 or y > 79:
                continue
            # Only hang from underside-edge blocks (air directly below)
            if (x, y - 1, z) in self.y_arch_cells:
                continue
            if det_hash(x, y, z, 717) > 0.20:
                continue
            # Find a horizontal air face adjacent to this wood block
            for vface, (dx, dz) in (("north", (0, 1)), ("south", (0, -1)), ("west", (1, 0)), ("east", (-1, 0))):
                sx, sz = x + dx, z + dz
                if not (BOUNDS[0] <= sx <= BOUNDS[1] and BOUNDS[2] <= sz <= BOUNDS[3]):
                    continue
                top_vp = (sx, y, sz)
                if top_vp in self.y_arch_cells or top_vp in self.living_tree_cells or self.cur_name(top_vp) not in AIR:
                    continue
                vlen = 2 + int(det_hash(sx, y, sz, 733) * 4)  # 2..5 blocks hanging down
                vprops = {d: ("true" if d == vface else "false") for d in ("north", "south", "east", "west", "up")}
                placed_any = False
                for step in range(vlen):
                    vp = (sx, y - step, sz)
                    if vp[1] <= 63 or vp in self.y_arch_cells or vp in self.living_tree_cells or self.cur_name(vp) not in AIR:
                        break
                    self.put_mat(vp, "vine", **vprops)
                    self.features["y_arch_hanging_vines"] += 1
                    placed_any = True
                if placed_any:
                    vine_anchors += 1
                    break
        self.features["y_arch_vine_curtains"] = vine_anchors

    # ------------------------------------------------------------------
    # PHASE 2: SINGLE-LAYER FRAMEDBLOCKS TERRAIN (ANTI-AMPHITHEATER + MACRO-PATCHES)
    # ------------------------------------------------------------------
    def _target_height_and_zone(self, wx: float, wz: float, orig_h: float) -> tuple[float, str]:
        """Compute smooth target surface elevation (in blocks, top of surface) & terrain zone tag.

        Breaks up concentric northern amphitheater rings with asymmetric landslides,
        eroded gullies, and jagged rock outcrops while preserving the 13-14m bowl depth.
        """
        # Asymmetric warped basin radius so perimeter is NEVER a geometric stadium oval
        warp_x = 2.6 * (fbm_2d(wx, wz, scale=11.0, salt=101) - 0.5)
        warp_z = 2.6 * (fbm_2d(wx, wz, scale=11.0, salt=202) - 0.5)
        ex = (wx + 3607.5 + warp_x) / 24.5
        ez = (wz - 2063.5 + warp_z) / 21.5
        r_basin = math.hypot(ex, ez)

        # Low-frequency smooth organic undulation (zero high-frequency chop)
        macro_n = (fbm_2d(wx, wz, scale=9.5, salt=303) - 0.5) * 1.4

        # 1. Lower forklift & chemical drum island: X[-3604.2..-3596.5], Z[2064.2..2069.5] -> flat Y=59.0 (block Y=58)
        if -3604.2 <= wx <= -3596.5 and 2064.2 <= wz <= 2069.5:
            return 59.0, "forklift_island"
        d_isl_x = max(0.0, -3604.2 - wx, wx - (-3596.5))
        d_isl_z = max(0.0, 2064.2 - wz, wz - 2069.5)
        d_isl = math.hypot(d_isl_x, d_isl_z)
        t_isl = (1.0 - smoothstep(d_isl / 3.2)) if d_isl < 3.2 else 0.0

        # 3. Monumental Collector headwall foundation (NE cliff): X[-3591.5..-3580.5], Z[2045.5..2059.5]
        if -3591.5 <= wx <= -3580.5 and 2045.5 <= wz <= 2059.5:
            return max(orig_h, 64.0), "collector_base"

        # 4. Three wide cascading chemical terraces flowing WSW from the 2 giant collector pipes
        # Tier 1: X[-3596.0..-3591.5], Z[2047.5..2058.5] -> top Y=63.2 (block Y=62..63)
        if -3596.0 <= wx < -3591.5 and 2047.5 <= wz <= 2058.5:
            return 63.2, "terrace_1"
        # Tier 2: X[-3600.5..-3596.0], Z[2049.5..2060.5] -> top Y=60.6 (block Y=60)
        if -3600.5 <= wx < -3596.0 and 2049.5 <= wz <= 2060.5:
            return 60.6, "terrace_2"
        # Tier 3: X[-3604.5..-3600.5], Z[2052.0..2062.5] -> top Y=58.5 (block Y=58)
        if -3604.5 <= wx < -3600.5 and 2052.0 <= wz <= 2062.5:
            return 58.5, "terrace_3"

        # 5. Acid spill river from the breached cistern nose (X=-3592, Z=2062) into the central bowl
        d_cist_run, h_cist_run = polyline_dist_and_height(
            wx,
            wz,
            [
                (-3592.0, 2062.0, 62.2),
                (-3596.0, 2062.2, 60.2),
                (-3600.5, 2062.5, 58.3),
                (-3605.5, 2063.0, 56.8),
            ],
        )

        # 6. Walkable western serpentine descent from eco post (south exit Z=2053) down to bowl & forklift island
        path_pts = [
            (-3631.0, 2053.5, 71.8),
            (-3628.0, 2056.5, 68.8),
            (-3625.0, 2060.0, 65.6),
            (-3621.8, 2063.5, 62.6),
            (-3618.5, 2066.5, 60.3),
            (-3614.5, 2068.5, 59.1),
            (-3609.0, 2069.2, 59.0),
            (-3604.0, 2068.5, 59.0),
        ]
        d_path, h_path = polyline_dist_and_height(wx, wz, path_pts)

        # 7. Deep double-lobe central chemical basin ("Rotten Bowl")
        q1 = ((wx + 3612.5) / 7.8) ** 2 + ((wz - 2059.5) / 6.2) ** 2
        q2 = ((wx + 3606.0) / 6.2) ** 2 + ((wz - 2062.5) / 4.8) ** 2
        q3 = ((wx + 3613.0) / 5.6) ** 2 + ((wz - 2069.5) / 4.2) ** 2
        q_min = min(q1, q2, q3 * 1.15)

        h = orig_h
        zone = "rim"
        if r_basin < 1.08:
            basin_w = 1.0 - smoothstep((q_min - 0.35) / 1.2)
            deep_floor = 56.6 + 0.45 * macro_n
            if q1 < 0.58 or q2 < 0.58:
                deep_floor -= 0.75 * (1.0 - smoothstep(min(q1, q2) / 0.58))
            h = orig_h * (1.0 - basin_w) + deep_floor * basin_w
            if q_min < 0.92:
                zone = "acid_pool"
            elif q_min < 1.80:
                zone = "mud_bank"
            else:
                zone = "slope"

        # 8. ANTI-AMPHITHEATER ASYMMETRIC LANDSLIDES & GULLIES ALONG NORTHERN WALL (Z=2043..2056)
        #    Breaks the artificial 1-block concentric stadium rings!
        # 8A. NW Landslide tongue protruding south at (-3620.5, 2049.5): +2.6m slumped earth lobe
        r_ls1 = math.hypot((wx + 3620.5) / 5.2, (wz - 2049.5) / 4.2)
        if r_ls1 < 1.0:
            w_ls1 = (1.0 - smoothstep(r_ls1))
            h += 2.7 * w_ls1
            if r_ls1 < 0.62 and zone not in ("descent_path",):
                zone = "rock_outcrop"

        # 8B. Northern erosion gully cut deeply under the north Y-arch at (-3610.5, 2049.5): -2.3m ravine
        d_gully, _ = polyline_dist_and_height(
            wx,
            wz,
            [(-3610.5, 2044.5, 64.0), (-3611.0, 2049.5, 60.5), (-3611.5, 2055.0, 57.5)],
        )
        if d_gully < 4.0 and 2044.0 <= wz <= 2056.0:
            wg = 1.0 - smoothstep(d_gully / 4.0)
            h -= 2.2 * wg
            if d_gully < 1.9 and zone not in ("acid_pool",):
                zone = "gully_mud"

        # 8C. NNE Rocky promontory / slump jutting out at (-3599.0, 2046.5): +2.4m rugged cliff shoulder
        r_ls2 = math.hypot((wx + 3599.0) / 4.8, (wz - 2046.5) / 3.6)
        if r_ls2 < 1.0:
            w_ls2 = 1.0 - smoothstep(r_ls2)
            h += 2.4 * w_ls2
            if r_ls2 < 0.65:
                zone = "rock_outcrop"

        # 8D. Southern bank asymmetric earth slump at (-3617.0, 2077.5): +1.8m uneven rim overhang
        r_ls3 = math.hypot((wx + 3617.0) / 5.5, (wz - 2077.5) / 3.8)
        if r_ls3 < 1.0:
            h += 1.8 * (1.0 - smoothstep(r_ls3))

        # Subtle macro-undulation across open slopes so no flat concentric ring survives
        if zone in ("slope", "mud_bank", "rim") and r_basin < 0.96:
            h += 0.65 * macro_n * (1.0 - smoothstep((r_basin - 0.55) / 0.42))

        # Blend cistern acid runoff river
        if d_cist_run < 2.8:
            tw = 1.0 - smoothstep(d_cist_run / 2.8)
            h = h * (1.0 - tw) + (h_cist_run - 0.35 * tw) * tw
            if d_cist_run < 1.75:
                zone = "acid_runoff"

        # Blend walkable western serpentine path
        if d_path < 3.2:
            pw = 1.0 - smoothstep((d_path - 1.4) / 1.8)
            h = h * (1.0 - pw) + h_path * pw
            if d_path < 2.0:
                zone = "descent_path"

        # Blend forklift island shoulder
        if t_isl > 0.0:
            h = h * (1.0 - t_isl) + 59.0 * t_isl
            if t_isl > 0.55 and zone not in ("descent_path", "acid_pool"):
                zone = "mud_bank"

        # Outer smooth fade back to exact original terrain near BBOX perimeter
        if r_basin > 0.86:
            fade = smoothstep((r_basin - 0.86) / 0.24)
            h = h * (1.0 - fade) + orig_h * fade

        return h, zone

    def _raw_macro_material(self, x: int, y: int, z: int, ztag: str) -> str:
        """Pure low-frequency macro-cluster material assignment (ZERO per-cell random hash!)."""
        n_big = fbm_2d(x, z, scale=8.5, salt=505)
        n_med = fbm_2d(x, z, scale=5.5, salt=606)

        if ztag == "descent_path":
            # Natural worn earthen foot trail descending from wild forested western rim
            if y >= 69:
                return "coarse_dirt" if n_med > 0.35 else "grass_block"
            return "coarse_dirt" if n_med > 0.38 else "podzol"

        if ztag == "forklift_island":
            # Cohesive wet concrete/mud hardstand under the forklift
            return "clay" if x >= -3601 and z <= 2068 else "mud"

        if ztag in ("terrace_1", "terrace_2", "terrace_3"):
            # Wide continuous acid-green runoff streams flowing from both huge pipes
            in_stream = (
                (ztag == "terrace_1" and (2049 <= z <= 2052 or 2054 <= z <= 2057))
                or (ztag == "terrace_2" and 2050 <= z <= 2059)
                or (ztag == "terrace_3" and 2053 <= z <= 2061)
            )
            if in_stream:
                return "moss_block"
            return "mud" if n_med < 0.55 else "clay"

        if ztag == "acid_runoff":
            return "moss_block"

        if ztag == "acid_pool":
            # Large contiguous toxic green sludge sheets bordered by dark mud
            return "moss_block" if n_med > 0.30 else "mud"

        if ztag == "gully_mud":
            return "moss_block" if y <= 59 else "mud"

        if ztag == "rock_outcrop":
            # Bold stratified stone & damp concrete-like rock faces on northern landslides
            return "stone" if n_med > 0.44 else "clay"

        if ztag == "mud_bank":
            if n_big < 0.48:
                return "mud"
            if n_big < 0.78:
                return "podzol"
            return "coarse_dirt"

        if ztag == "slope":
            if y <= 62:
                return "mud" if n_big < 0.52 else "podzol"
            if y <= 67:
                if n_big < 0.42:
                    return "podzol"
                if n_big < 0.78:
                    return "coarse_dirt"
                return "stone"
            return "grass_block" if n_big > 0.40 else "coarse_dirt"

        # Outer rim blends seamlessly into existing natural ground
        orig_m = self.surf_mat.get((x, z), "minecraft:grass_block").split(":")[-1]
        if orig_m in ("grass_block", "coarse_dirt", "gravel", "podzol", "mud"):
            return orig_m
        return "grass_block"

    def _speckle_filter_materials(self, mat_grid: list[list[str]], edit: np.ndarray, zone_grid: list[list[str]]) -> list[list[str]]:
        """2-pass 3x3 majority filter eliminating isolated 1x1 speckles -> guaranteed macro-patches."""
        w = len(mat_grid)
        h = len(mat_grid[0])
        protected_zones = {"forklift_island", "terrace_1", "terrace_2", "terrace_3", "acid_runoff"}
        cur = [row[:] for row in mat_grid]
        for _ in range(2):
            nxt = [row[:] for row in cur]
            for ix in range(1, w - 1):
                for iz in range(1, h - 1):
                    if not edit[ix, iz] or zone_grid[ix][iz] in protected_zones:
                        continue
                    me = cur[ix][iz]
                    # Count 4-neighbors matching `me`
                    same4 = sum(
                        1
                        for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                        if cur[ix + dx][iz + dz] == me
                    )
                    if same4 <= 1:
                        nb = Counter(
                            cur[ix + dx][iz + dz]
                            for dx in (-1, 0, 1)
                            for dz in (-1, 0, 1)
                            if not (dx == 0 and dz == 0)
                        )
                        best_m, best_c = nb.most_common(1)[0]
                        if best_c >= 4:
                            nxt[ix][iz] = best_m
            cur = nxt
        return cur

    def build_terrain(self):
        x0, x1, z0, z1 = BOUNDS
        gx0, gx1, gz0, gz1 = x0 - 2, x1 + 2, z0 - 2, z1 + 2
        w = gx1 - gx0 + 1
        h = gz1 - gz0 + 1
        vw, vh = w + 1, h + 1

        orig_y = np.zeros((w, h), dtype=np.int32)
        orig_hs = np.zeros((w, h, 4), dtype=np.int32)
        edit = np.ones((w, h), dtype=bool)
        zone_grid = [[""] * h for _ in range(w)]

        for ix in range(w):
            wx = gx0 + ix
            for iz in range(h):
                wz = gz0 + iz
                orig_y[ix, iz] = self.surf_y[(wx, wz)]
                orig_hs[ix, iz, :] = self.surf_hs[(wx, wz)]
                if (wx, wz) in self.locked_cols:
                    edit[ix, iz] = False

        corners = ((0, 0, 0), (0, 1, 1), (1, 1, 2), (1, 0, 3))

        v_sum_orig = np.zeros((vw, vh), dtype=np.float64)
        v_cnt_orig = np.zeros((vw, vh), dtype=np.int32)
        v_sum_lock = np.zeros((vw, vh), dtype=np.float64)
        v_cnt_lock = np.zeros((vw, vh), dtype=np.int32)

        for dx, dz, ci in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            v_sum_orig[sl] += orig_hs[:, :, ci]
            v_cnt_orig[sl] += 1
            lm = ~edit
            v_sum_lock[sl] += np.where(lm, orig_hs[:, :, ci], 0.0)
            v_cnt_lock[sl] += lm.astype(np.int32)

        v_fixed = (v_cnt_orig < 4) | (v_cnt_lock > 0)
        orig_v = np.where(
            v_cnt_lock > 0,
            v_sum_lock / np.maximum(v_cnt_lock, 1),
            v_sum_orig / np.maximum(v_cnt_orig, 1),
        )

        target_v = orig_v.copy()
        hard_flat_v = np.zeros((vw, vh), dtype=bool)
        for vx in range(vw):
            wx = gx0 + vx
            for vz in range(vh):
                wz = gz0 + vz
                if v_fixed[vx, vz]:
                    continue
                th, ztag = self._target_height_and_zone(float(wx), float(wz), orig_v[vx, vz] / 16.0)
                target_v[vx, vz] = th * 16.0
                if ztag == "forklift_island":
                    hard_flat_v[vx, vz] = True

        # Strong 64-iteration Laplacian smoothing pass on free vertices -> melts away all stadium rings!
        t_smooth = target_v.copy()
        free_smooth = (~v_fixed) & (~hard_flat_v)
        free_in = free_smooth[1:-1, 1:-1]
        for _ in range(64):
            avg_nb = (
                2.0 * (t_smooth[:-2, 1:-1] + t_smooth[2:, 1:-1] + t_smooth[1:-1, :-2] + t_smooth[1:-1, 2:])
                + 1.0 * (t_smooth[:-2, :-2] + t_smooth[:-2, 2:] + t_smooth[2:, :-2] + t_smooth[2:, 2:])
            ) / 12.0
            upd = 0.78 * avg_nb + 0.22 * target_v[1:-1, 1:-1]
            t_smooth[1:-1, 1:-1] = np.where(free_in, upd, t_smooth[1:-1, 1:-1])

        for ix in range(w):
            wx = gx0 + ix
            for iz in range(h):
                wz = gz0 + iz
                _, ztag = self._target_height_and_zone(wx + 0.5, wz + 0.5, float(orig_y[ix, iz] + 1))
                zone_grid[ix][iz] = ztag

        # Strict single-layer feasibility solver (|layer[a] - layer[b]| <= 1)
        lo = np.where(edit, Y_MIN + 2, orig_y)
        hi = np.where(edit, Y_MAX - 2, orig_y)
        fixed_int = np.rint(orig_v).astype(np.int32)
        for dx, dz, _ in corners:
            fvm = v_fixed[dx : dx + w, dz : dz + h] & edit
            fh = fixed_int[dx : dx + w, dz : dz + h]
            lo = np.where(fvm, np.maximum(lo, ((fh + 15) // 16) - 1), lo)
            hi = np.where(fvm, np.minimum(hi, fh // 16), hi)

        for _ in range(32):
            old_lo, old_hi = lo.copy(), hi.copy()
            for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                xd = slice(max(0, sx), w + min(0, sx))
                zd = slice(max(0, sz), h + min(0, sz))
                xs = slice(max(0, -sx), w + min(0, -sx))
                zs = slice(max(0, -sz), h + min(0, -sz))
                lo[xd, zd] = np.where(edit[xd, zd], np.maximum(lo[xd, zd], lo[xs, zs] - 1), lo[xd, zd])
                hi[xd, zd] = np.where(edit[xd, zd], np.minimum(hi[xd, zd], hi[xs, zs] + 1), hi[xd, zd])
            inf = edit & (lo > hi)
            if np.any(inf):
                edit &= ~inf
                lo = np.where(edit, lo, orig_y)
                hi = np.where(edit, hi, orig_y)
            if np.array_equal(lo, old_lo) and np.array_equal(hi, old_hi):
                break

        avg_h = 0.25 * (
            t_smooth[0:w, 0:h] + t_smooth[0:w, 1 : h + 1] + t_smooth[1 : w + 1, 1 : h + 1] + t_smooth[1 : w + 1, 0:h]
        )
        pref = np.floor((avg_h - 0.5) / 16.0).astype(np.int32)
        for ix in range(w):
            for iz in range(h):
                if not edit[ix, iz]:
                    continue
                if zone_grid[ix][iz] == "forklift_island":
                    pref[ix, iz] = 58
        layers = np.where(edit, np.clip(pref, lo, hi), orig_y)

        for _ in range(44):
            old_l = layers.copy()
            nb_min = np.full((w, h), 10**9, dtype=np.int32)
            nb_max = np.full((w, h), -(10**9), dtype=np.int32)
            for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                xd = slice(max(0, sx), w + min(0, sx))
                zd = slice(max(0, sz), h + min(0, sz))
                xs = slice(max(0, -sx), w + min(0, -sx))
                zs = slice(max(0, -sz), h + min(0, -sz))
                nb_min[xd, zd] = np.minimum(nb_min[xd, zd], layers[xs, zs])
                nb_max[xd, zd] = np.maximum(nb_max[xd, zd], layers[xs, zs])
            can = edit & ((nb_max - nb_min) <= 2)
            nlo = np.maximum(lo, nb_max - 1)
            nhi = np.minimum(hi, nb_min + 1)
            ok = can & (nlo <= nhi)
            layers = np.where(ok, np.clip(layers, nlo, nhi), layers)
            if np.array_equal(layers, old_l):
                break

        v_lo = np.full((vw, vh), -(10**9), dtype=np.int32)
        v_hi = np.full((vw, vh), 10**9, dtype=np.int32)
        for dx, dz, _ in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            v_lo[sl] = np.maximum(v_lo[sl], 16 * layers)
            v_hi[sl] = np.minimum(v_hi[sl], 16 * (layers + 1))

        bad_v = (~v_fixed) & (v_lo > v_hi)
        if np.any(bad_v):
            for dx, dz, _ in corners:
                edit &= ~bad_v[dx : dx + w, dz : dz + h]
            layers = np.where(edit, layers, orig_y)
            v_sum_lock.fill(0.0)
            v_cnt_lock.fill(0)
            for dx, dz, ci in corners:
                sl = (slice(dx, dx + w), slice(dz, dz + h))
                lm = ~edit
                v_sum_lock[sl] += np.where(lm, orig_hs[:, :, ci], 0.0)
                v_cnt_lock[sl] += lm.astype(np.int32)
            v_fixed = (v_cnt_orig < 4) | (v_cnt_lock > 0)
            fixed_int = np.rint(
                np.where(v_cnt_lock > 0, v_sum_lock / np.maximum(v_cnt_lock, 1), v_sum_orig / np.maximum(v_cnt_orig, 1))
            ).astype(np.int32)
            v_lo.fill(-(10**9))
            v_hi.fill(10**9)
            for dx, dz, _ in corners:
                sl = (slice(dx, dx + w), slice(dz, dz + h))
                v_lo[sl] = np.maximum(v_lo[sl], 16 * layers)
                v_hi[sl] = np.minimum(v_hi[sl], 16 * (layers + 1))

        final_v = np.where(
            v_fixed,
            fixed_int,
            np.where(v_lo <= v_hi, np.clip(np.rint(t_smooth).astype(np.int32), v_lo, v_hi), np.rint(orig_v).astype(np.int32)),
        )

        # Build coherent macro-material grid + apply 2-pass speckle filter (ZERO 1x1 checkerboard!)
        mat_grid = [[""] * h for _ in range(w)]
        for ix in range(w):
            wx = gx0 + ix
            for iz in range(h):
                wz = gz0 + iz
                ny = int(layers[ix, iz])
                mat_grid[ix][iz] = self._raw_macro_material(wx, ny, wz, zone_grid[ix][iz])
        mat_grid = self._speckle_filter_materials(mat_grid, edit, zone_grid)

        # Write sculpted single-layer terrain into plan
        for ix in range(w):
            wx = gx0 + ix
            for iz in range(h):
                wz = gz0 + iz
                if not (x0 <= wx <= x1 and z0 <= wz <= z1):
                    continue
                if not edit[ix, iz]:
                    self.final_y[(wx, wz)] = int(orig_y[ix, iz])
                    self.final_mat[(wx, wz)] = self.surf_mat[(wx, wz)].split(":")[-1]
                    continue

                oy = int(orig_y[ix, iz])
                ny = int(layers[ix, iz])
                ztag = zone_grid[ix][iz]
                hs_c = [
                    int(final_v[ix, iz]),
                    int(final_v[ix, iz + 1]),
                    int(final_v[ix + 1, iz + 1]),
                    int(final_v[ix + 1, iz]),
                ]
                depths = tuple(max(0, min(16, h16 - ny * 16)) for h16 in hs_c)

                if ztag == "forklift_island":
                    depths = (16, 16, 16, 16)
                    ny = 58

                if all(d == 0 for d in depths):
                    ny -= 1
                    depths = (16, 16, 16, 16)

                mat = mat_grid[ix][iz]

                for cy in range(ny + 1, max(oy, ny) + 5):
                    if cy > Y_MAX:
                        break
                    p = (wx, cy, wz)
                    if p in self.living_tree_cells or p in self.y_arch_cells:
                        continue
                    cn = self.cur_name(p)
                    if cn in AIR:
                        continue
                    if cn in SOIL_MATS | CLEARABLE_SURFACE or cn == FRAME:
                        self.put_air(p)

                sub_mat = "clay" if ztag in ("acid_pool", "terrace_1", "terrace_2", "terrace_3", "collector_base", "rock_outcrop") else "dirt"
                for fy in range(min(oy, ny) - 1, ny):
                    if fy < Y_MIN:
                        continue
                    p = (wx, fy, wz)
                    if p in self.living_tree_cells or p in self.y_arch_cells:
                        continue
                    cn = self.cur_name(p)
                    if cn in AIR | CLEARABLE_SURFACE or cn == FRAME or fy >= oy - 1:
                        self.put_mat(p, sub_mat)

                if all(d == 16 for d in depths):
                    self.put_mat((wx, ny, wz), mat)
                else:
                    self.put_framed((wx, ny, wz), mat, "up", depths)
                    self.terrain_framed_cols.add((wx, wz))
                    self.features["single_layer_framed_caps"] += 1

                self.final_y[(wx, wz)] = ny
                self.final_mat[(wx, wz)] = mat
                self.features[f"surf_{mat}"] += 1

                # Thin toxic moss carpets on flat acid pools & terrace spillways
                if ztag in ("acid_pool", "acid_runoff", "terrace_1", "terrace_2", "terrace_3") and all(d == 16 for d in depths):
                    if mat == "moss_block" and fbm_2d(wx, wz, scale=4.5, salt=811) > 0.54:
                        above = (wx, ny + 1, wz)
                        if above not in self.living_tree_cells and above not in self.y_arch_cells and self.cur_name(above) in AIR:
                            self.put_mat(above, "moss_carpet")
                            self.features["moss_carpets"] += 1

                # Sparse wild forest grass / fern along natural grass western rim (only on full grass_block)
                if (
                    -3636 <= wx <= -3628
                    and 2043 <= wz <= 2056
                    and mat == "grass_block"
                    and all(d == 16 for d in depths)
                    and ztag != "descent_path"
                ):
                    above = (wx, ny + 1, wz)
                    if above not in self.living_tree_cells and above not in self.y_arch_cells and self.cur_name(above) in AIR:
                        hv = det_hash(wx, ny, wz, 619)
                        if hv < 0.22:
                            self.put_mat(above, "fern" if hv < 0.08 else "grass")
                            self.features["wild_rim_foliage"] += 1

    # ------------------------------------------------------------------
    # PHASE 3: MONUMENTAL RUPTURED SOVIET CHEMICAL COLLECTOR & TERRACES
    # ------------------------------------------------------------------
    def build_collector_and_retaining_walls(self):
        """Build a bold, unmistakable 14m-wide Soviet concrete drainage collector headwall
        in the NE cliff (X[-3592..-3581], Z[2046..2059], Y=62..72) with TWO large 5x5-outer /
        3x3-hollow-bore cylindrical discharge pipes jutting 4m out of the hillside into deep
        coal-dark chambers, plus 3 breached concrete retaining walls and flanking basin walls."""

        # 3A. Main Reinforced-Concrete Headwall & Deep Culvert Backing: X[-3587..-3581], Z[2046..2059], Y[61..71]
        # Pipe A bore: Z=2049..2051, Y=65..67 (3x3 hollow tunnel!)
        # Pipe B bore: Z=2054..2056, Y=65..67 (3x3 hollow tunnel!)
        for x in range(-3587, -3580):
            for z in range(2046, 2060):
                self.terrain_framed_cols.discard((x, z))
                for y in range(61, 72):
                    p = (x, y, z)
                    if p in self.living_tree_cells or p in self.y_arch_cells:
                        continue
                    in_bore_a = (2049 <= z <= 2051) and (65 <= y <= 67) and (x <= -3582)
                    in_bore_b = (2054 <= z <= 2056) and (65 <= y <= 67) and (x <= -3582)
                    if in_bore_a or in_bore_b:
                        self.put_air(p)
                        continue
                    # Upper parapet cap at Y=71
                    if y == 71:
                        if x == -3587:
                            # Chipped angled concrete brow
                            d_hi = 14 if z in (2046, 2047, 2052, 2053, 2058, 2059) else 10
                            self.put_framed(p, "brown_terracotta", "up", (4, 4, d_hi, d_hi))
                        elif x == -3586:
                            self.put_mat(p, "brown_terracotta")
                        elif x == -3585:
                            self.put_mat(p, "stone_bricks")
                        else:
                            # Seamless earth cap over roof of buried culvert
                            self.put_mat(p, "coarse_dirt" if x == -3584 else "grass_block")
                        continue
                    # Clear above parapet on front edge
                    if x == -3587:
                        # Front headwall facade: stratified Soviet concrete (plinth -> panels -> lintel)
                        if y <= 64:
                            mat = "magenta_wool"
                        elif y == 70:
                            mat = "chiseled_stone_bricks"
                        elif z in (2046, 2047, 2052, 2053, 2058, 2059):
                            mat = "gray_wool"
                        else:
                            mat = "stone_bricks"
                        self.put_mat(p, mat)
                    else:
                        # Deep dark interior lining around the two 3x3 tunnels
                        if (2048 <= z <= 2057) and (64 <= y <= 68):
                            self.put_mat(p, "netherrack" if y == 64 else "clay")
                        else:
                            self.put_mat(p, "stone")

        # 3B. Bold Sloped Wing Buttresses framing the portal on Z=2046..2047 and Z=2058..2059 (X=-3592..-3588)
        for z_outer, z_inner in ((2046, 2047), (2059, 2058)):
            buttress_steps = [
                (-3588, 70, (8, 8, 16, 16)),
                (-3589, 69, (6, 6, 16, 16)),
                (-3590, 67, (6, 6, 16, 16)),
                (-3591, 65, (6, 6, 16, 16)),
                (-3592, 64, (4, 4, 14, 14)),
            ]
            for bx, top_y, depths in buttress_steps:
                for bz in (z_outer, z_inner):
                    self.terrain_framed_cols.discard((bx, bz))
                    eff_top = top_y if bz == z_outer else max(64, top_y - 1)
                    base_y = min(61, self.final_y.get((bx, bz), 62) - 1)
                    for y in range(max(Y_MIN, base_y), eff_top):
                        mat = "magenta_wool" if y <= 63 else ("stone" if bz == z_outer else "clay")
                        self.put_mat((bx, y, bz), mat)
                    self.put_framed((bx, eff_top, bz), "stone_bricks" if bz == z_outer else "clay", "up", depths)
                    for cy in range(eff_top + 1, 73):
                        if (bx, cy, bz) not in self.living_tree_cells and (bx, cy, bz) not in self.y_arch_cells:
                            if self.cur_name((bx, cy, bz)) not in AIR:
                                self.put_air((bx, cy, bz))

        # 3C. TWO HUGE PROTRUDING CYLINDRICAL PIPES (5x5 outer shell, 3x3 hollow dark bore!)
        #     Extending 4 blocks forward: X=-3591..-3588!
        #     Pipe A: Z=2048..2052 (bore 2049..2051, Y=65..67), Pipe B: Z=2053..2057 (bore 2054..2056, Y=65..67)
        for p_idx, z_c in enumerate((2050, 2055)):
            for x in range(-3591, -3587):
                is_band = x in (-3589, -3591)
                shell_mat = "redstone_ore" if is_band else "stone"
                # Solid concrete cradle beneath pipe down to terrace level
                for z in range(z_c - 2, z_c + 3):
                    self.terrain_framed_cols.discard((x, z))
                    for fy in range(61, 64):
                        self.put_mat((x, fy, z), "clay" if abs(z - z_c) <= 1 else "magenta_wool")
                # Bottom invert (Y=64): rounded outer cheeks + wide 3-block acid sludge floor
                self.put_framed((x, 64, z_c - 2), "clay", "south", (10, 10, 10, 10))
                self.put_framed((x, 64, z_c + 2), "clay", "north", (10, 10, 10, 10))
                for zi in (z_c - 1, z_c, z_c + 1):
                    self.put_mat((x, 64, zi), "moss_block")
                # Side walls (Y=65..67) at z_c - 2 and z_c + 2
                for y in (65, 66, 67):
                    if y == 67:
                        # Upper shoulder bevels for true cylindrical silhouette
                        if not (p_idx == 1 and x == -3591):
                            self.put_framed((x, y, z_c - 2), shell_mat, "up", (2, 12, 12, 2))
                            self.put_framed((x, y, z_c + 2), shell_mat, "up", (12, 2, 2, 12))
                        else:
                            self.put_air((x, y, z_c - 2))
                            self.put_air((x, y, z_c + 2))
                    else:
                        self.put_mat((x, y, z_c - 2), shell_mat)
                        self.put_mat((x, y, z_c + 2), shell_mat)
                # Rounded crown arch at Y=68 (Pipe B is asymmetrically ruptured at front lip X=-3591!)
                if not (p_idx == 1 and x == -3591):
                    self.put_framed((x, 68, z_c - 1), shell_mat, "up", (6, 14, 14, 6))
                    self.put_framed((x, 68, z_c), shell_mat, "up", (15, 15, 15, 15))
                    self.put_framed((x, 68, z_c + 1), shell_mat, "up", (14, 6, 6, 14))
                else:
                    # Jagged broken crown edge on Pipe B
                    self.put_framed((x, 68, z_c - 1), "cobblestone", "up", (4, 8, 12, 6))
                    self.put_air((x, 68, z_c))
                    self.put_air((x, 68, z_c + 1))

                # Clear full 3x3 hollow bore inside pipe + air above crown
                for zi in (z_c - 1, z_c, z_c + 1):
                    for yi in (65, 66, 67):
                        self.put_air((x, yi, zi))
                    for cy in range(69, 73):
                        if (x, cy, zi) not in self.living_tree_cells and (x, cy, zi) not in self.y_arch_cells:
                            if self.cur_name((x, cy, zi)) not in AIR:
                                self.put_air((x, cy, zi))

            # Broken rusted iron grate bars hanging in top corners of the 3x3 dark mouth at X=-3588
            self.put_mat((-3588, 67, z_c - 1), "iron_bars", north="true", south="false", east="false", west="false", waterlogged="false")
            self.put_mat((-3588, 67, z_c + 1), "iron_bars", north="false", south="true", east="false", west="false", waterlogged="false")
            # Acid-green slime carpet & waterfall apron spilling from pipe lip (X=-3591..-3592) onto Terrace 1
            for zi in (z_c - 1, z_c, z_c + 1):
                self.put_mat((-3591, 65, zi), "moss_carpet")
                self.put_mat((-3592, 63, zi), "moss_block")
                self.put_mat((-3592, 64, zi), "moss_carpet")

        # 3D. Continuous armored industrial cable across upper headwall face (solid backing at X=-3587)
        for z in range(2047, 2059):
            p = (-3588, 70, z)
            if self.cur_name(p) in AIR:
                self.put_cable(p, axis="z", mount="wall_west")

        # 3E. Three Wide Breached Concrete Retaining Walls across the 3 Cascade Terraces
        retaining_specs = [
            (-3596, 2048, 2059, 62, {2050, 2051, 2055, 2056}),
            (-3600, 2050, 2061, 60, {2052, 2053, 2056, 2057}),
            (-3604, 2052, 2063, 58, {2054, 2055, 2058, 2059}),
        ]
        for wx, zs0, zs1, ty, breaches in retaining_specs:
            for z in range(zs0, zs1 + 1):
                if (wx, ty, z) in self.living_tree_cells or (wx, ty, z) in self.y_arch_cells:
                    continue
                self.terrain_framed_cols.discard((wx, z))
                if z in breaches:
                    base_fy = min(ty - 2, self.final_y.get((wx, z), ty) - 1)
                    for fy in range(max(Y_MIN, base_fy), ty):
                        self.put_mat((wx, fy, z), "mud")
                    self.put_mat((wx, ty, z), "moss_block")
                    if self.cur_name((wx, ty + 1, z)) in AIR:
                        self.put_mat((wx, ty + 1, z), "moss_carpet")
                    for cy in range(ty + 2, ty + 5):
                        if (wx, cy, z) not in self.living_tree_cells and (wx, cy, z) not in self.y_arch_cells:
                            if self.cur_name((wx, cy, z)) in SOIL_MATS | CLEARABLE_SURFACE:
                                self.put_air((wx, cy, z))
                else:
                    base_fy = min(ty - 2, self.final_y.get((wx, z), ty) - 1)
                    for fy in range(max(Y_MIN, base_fy), ty + 1):
                        self.put_mat((wx, fy, z), "magenta_wool" if fy < ty else "clay")
                    d_hi = 13 if z in (zs0, zs1) else 9
                    self.put_framed((wx, ty + 1, z), "stone_bricks" if z % 3 != 0 else "mossy_cobblestone", "up", (4, 4, d_hi, d_hi))

        # 3F. Flanking Broken Soviet Concrete Basin Retaining Segments (North & SW edges)
        flanking_walls = [
            [(-3616, 61, 2052), (-3615, 61, 2052), (-3614, 60, 2052), (-3613, 60, 2053), (-3612, 60, 2053), (-3611, 60, 2053)],
            [(-3618, 60, 2071), (-3617, 60, 2072), (-3616, 60, 2072), (-3615, 60, 2073), (-3614, 60, 2073)],
        ]
        for seg in flanking_walls:
            for idx, (bx, by, bz) in enumerate(seg):
                if any((bx, y, bz) in self.living_tree_cells or (bx, y, bz) in self.y_arch_cells for y in range(by - 2, by + 3)):
                    continue
                base_fy = min(by - 2, self.final_y.get((bx, bz), by) - 1)
                for fy in range(max(Y_MIN, base_fy), by + 1):
                    self.put_mat((bx, fy, bz), "clay" if fy < by else "stone")
                self.terrain_framed_cols.discard((bx, bz))
                self.put_framed((bx, by + 1, bz), "stone_bricks" if idx % 3 != 0 else "mossy_cobblestone", "up", (8, 6, 12, 10))
                self.features["flanking_concrete_segments"] += 1

        self.features["collector_built"] = 1

    # ------------------------------------------------------------------
    # PHASE 4: ENLARGED SMOOTH TILTED SOVIET CHEMICAL CISTERN (10x5x5)
    # ------------------------------------------------------------------
    def build_rusted_cistern(self):
        """Large 10-block-long, 5x5-diameter smooth cylindrical rusted Soviet chemical cistern
        sliding down the ENE slope at X[-3592..-3582], Z[2060..2064], Y=62..71, with 3 steel
        bands, hazard warning ring, top hatch, and breached hollow lower nose spilling acid."""
        # Axis slides WSW->ENE along X from X=-3592 (Y_base=62) to X=-3582 (Y_base=67), centered on Z=2062
        slices = [
            (-3592, 62),
            (-3591, 62),
            (-3590, 63),
            (-3589, 63),
            (-3588, 64),
            (-3587, 64),
            (-3586, 65),
            (-3585, 65),
            (-3584, 66),
            (-3583, 66),
            (-3582, 67),
        ]
        zc = 2062
        for idx, (x, yb) in enumerate(slices):
            is_nose = idx == 0
            is_tail = idx == len(slices) - 1
            is_band = idx in (2, 5, 8)
            is_hazard = idx == 3

            # Solid grounded mud/earth cradle directly under the cylinder (zero floating gap!)
            for z in range(zc - 2, zc + 3):
                self.terrain_framed_cols.discard((x, z))
                for fy in range(max(Y_MIN, yb - 4), yb):
                    if (x, fy, z) not in self.living_tree_cells and (x, fy, z) not in self.y_arch_cells:
                        self.put_mat((x, fy, z), "dirt" if fy < yb - 1 else "mud")

            # Clean unified oxidized rust hull palette (broad weathering bands, zero noisy speckles)
            body_mat = "black_concrete" if is_band else ("terracotta" if idx <= 4 else "nether_bricks")
            accent_mat = "black_concrete" if is_band else ("brown_wool" if idx <= 6 else "terracotta")

            # Row 0 (y = yb): rounded bottom keel (Z=2061..2063 solid, Z=2060/2064 beveled up)
            self.put_framed((x, yb, zc - 2), body_mat, "south", (9, 9, 9, 9))
            self.put_mat((x, yb, zc - 1), body_mat)
            self.put_mat((x, yb, zc), "moss_block" if is_nose else body_mat)
            self.put_mat((x, yb, zc + 1), body_mat)
            self.put_framed((x, yb, zc + 2), body_mat, "north", (9, 9, 9, 9))

            # Row 1 & Row 2 (y = yb + 1, yb + 2): full 5-block cylindrical belly
            for dy in (1, 2):
                y = yb + dy
                for z in range(zc - 2, zc + 3):
                    # Breached dark hollow cavity at the lower front end (idx 0..1, center 3x2!)
                    if idx in (0, 1) and abs(z - zc) <= 1 and (dy == 1 or (dy == 2 and z == zc)):
                        self.put_air((x, y, z))
                        continue
                    if is_tail:
                        self.put_mat((x, y, z), "black_concrete" if abs(z - zc) <= 1 else body_mat)
                    elif is_band:
                        self.put_mat((x, y, z), "black_concrete")
                    elif is_hazard and dy == 2 and abs(z - zc) == 2:
                        self.put_mat((x, y, z), "emerald_ore")
                    else:
                        self.put_mat((x, y, z), accent_mat if dy == 2 else body_mat)

            # Row 3 (y = yb + 3): upper cylindrical shoulders smoothly chamfered with FramedBlocks!
            y3 = yb + 3
            if is_tail:
                self.put_framed((x, y3, zc - 1), "black_concrete", "up", (6, 14, 14, 6))
                self.put_framed((x, y3, zc), "black_concrete", "up", (14, 14, 14, 14))
                self.put_framed((x, y3, zc + 1), "black_concrete", "up", (14, 6, 6, 14))
                self.put_air((x, y3, zc - 2))
                self.put_air((x, y3, zc + 2))
            else:
                self.put_framed((x, y3, zc - 2), accent_mat, "up", (0, 10, 10, 0))
                self.put_mat((x, y3, zc - 1), accent_mat)
                self.put_mat((x, y3, zc), accent_mat)
                self.put_mat((x, y3, zc + 1), accent_mat)
                self.put_framed((x, y3, zc + 2), accent_mat, "up", (10, 0, 0, 10))

            # Row 4 (y = yb + 4): smooth rounded top dome crown (3 blocks wide with sloped shoulders!)
            y4 = yb + 4
            if not is_tail and not is_nose:
                self.put_framed((x, y4, zc - 1), accent_mat, "up", (2, 10, 10, 2))
                self.put_framed((x, y4, zc), accent_mat, "up", (12, 12, 12, 12))
                self.put_framed((x, y4, zc + 1), accent_mat, "up", (10, 2, 2, 10))
            elif is_nose:
                self.put_framed((x, y4, zc), body_mat, "up", (6, 6, 10, 10))

            # Clear air above tank crown
            for z in range(zc - 2, zc + 3):
                for cy in range(y4 + 1, min(Y_MAX, y4 + 4)):
                    if (x, cy, z) not in self.living_tree_cells and (x, cy, z) not in self.y_arch_cells:
                        if self.cur_name((x, cy, z)) in SOIL_MATS | CLEARABLE_SURFACE:
                            self.put_air((x, cy, z))

        # Top steel inspection dome & cast-iron hatch on tank crest at (-3586, 69..70, 2062)
        self.put_mat((-3586, 69, zc), "black_concrete")
        self.put_mat((-3586, 70, zc), "iron_trapdoor", facing="west", half="bottom", open="false", powered="false", waterlogged="false")

        # Wide vivid acid-green spill gushing from the breached lower nose (X=-3593..-3596, Z=2061..2063)
        for sx in range(-3596, -3592):
            for sz in (zc - 1, zc, zc + 1):
                sy = self.final_y.get((sx, sz), 60)
                self.terrain_framed_cols.discard((sx, sz))
                self.put_mat((sx, sy, sz), "moss_block")
                if self.cur_name((sx, sy + 1, sz)) in AIR:
                    self.put_mat((sx, sy + 1, sz), "moss_carpet")

        self.features["rusted_cistern_built"] = 1

    # ------------------------------------------------------------------
    # PHASE 5: CLEAN HALF-SUBMERGED SOVIET FORKLIFT CARCASS (LOWER ISLAND)
    # ------------------------------------------------------------------
    def build_forklift_wreck(self):
        """Compact corroded Soviet industrial forklift wreck on the Y=58 lower island
        (X[-3602..-3598], Z[2066..2068]), forks pointing west into the toxic pool.
        Clean unified silhouette with zero stray black vertical noise sticks."""
        for x in range(-3603, -3597):
            for z in range(2065, 2070):
                for y in range(59, 63):
                    if (x, y, z) not in self.living_tree_cells and (x, y, z) not in self.y_arch_cells:
                        self.put_air((x, y, z))

        # Lower body & integrated wheels at Y=59 (flush on Y=58 solid hardstand)
        self.put_mat((-3601, 59, 2066), "black_concrete")
        self.put_mat((-3601, 59, 2068), "black_concrete")
        self.put_mat((-3601, 59, 2067), "nether_bricks")
        self.put_mat((-3600, 59, 2066), "cyan_wool")
        self.put_mat((-3600, 59, 2067), "nether_bricks")
        self.put_mat((-3600, 59, 2068), "brown_wool")
        self.put_mat((-3599, 59, 2066), "cyan_wool")
        self.put_mat((-3599, 59, 2067), "cyan_wool")
        self.put_mat((-3599, 59, 2068), "cyan_wool")
        # Rear hazard counterweight
        self.put_mat((-3598, 59, 2066), "emerald_ore")
        self.put_mat((-3598, 59, 2067), "black_concrete")
        self.put_mat((-3598, 59, 2068), "emerald_ore")

        # Sloped rear engine counterweight hood at Y=60
        self.put_framed((-3598, 60, 2066), "brown_wool", "up", (10, 12, 6, 6))
        self.put_framed((-3598, 60, 2067), "cyan_wool", "up", (12, 12, 7, 7))
        self.put_framed((-3598, 60, 2068), "cyan_wool", "up", (12, 10, 6, 6))

        # Clean open cab roll-cage stanchions (connected cleanly to overhead guard roof at Y=61)
        for sx in (-3600, -3599):
            for sz in (2066, 2068):
                self.put_mat((sx, 60, sz), "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")
        for x in (-3600, -3599):
            for z in (2066, 2067, 2068):
                self.put_framed((x, 61, z), "nether_bricks" if z == 2068 else "cyan_wool", "down", (4, 4, 5, 5))

        # Closed U-frame front lift mast at X=-3601 (joined top crossbeam so it reads as a forklift mast, not stray sticks!)
        self.put_mat((-3601, 60, 2066), "iron_bars", north="false", south="true", east="false", west="false", waterlogged="false")
        self.put_mat((-3601, 60, 2067), "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
        self.put_mat((-3601, 60, 2068), "iron_bars", north="true", south="false", east="false", west="false", waterlogged="false")
        self.put_framed((-3601, 61, 2066), "nether_bricks", "down", (4, 4, 4, 4))
        self.put_framed((-3601, 61, 2067), "nether_bricks", "down", (4, 4, 4, 4))
        self.put_framed((-3601, 61, 2068), "nether_bricks", "down", (4, 4, 4, 4))

        # Corroded low steel forks reaching west into the acid pool
        self.put_framed((-3602, 59, 2066), "nether_bricks", "up", (2, 2, 4, 4))
        self.put_framed((-3602, 59, 2068), "nether_bricks", "up", (2, 2, 4, 4))

        self.features["forklift_wreck_built"] = 1

    # ------------------------------------------------------------------
    # PHASE 6: TWISTED DEAD SPRUCE SNAGS & EXPOSED ROOTS (NO VERTICAL STICKS!)
    # ------------------------------------------------------------------
    def build_dead_snags_and_vines(self):
        """Place 5 grounded, asymmetrical deadwood snags/fallen logs strictly using
        `minecraft:spruce_wood` (bark on all 6 faces) + hanging vines."""
        snag_blueprints = [
            # 1. Western rim overhanging snag (replaces old v1 (-3624, 2060))
            (
                (-3626, 2063),
                [
                    (0, 0, 0, "y"), (0, 1, 0, "y"), (0, 2, 0, "y"),
                    (1, 2, 0, "x"), (1, 3, 0, "y"), (2, 3, 0, "x"),
                    (2, 3, 1, "z"), (2, 4, 1, "y"), (3, 4, 1, "x"),
                    (0, 0, 1, "z"), (0, 1, -1, "z"),
                ],
                [(4, 4, 1, "west", 3), (3, 3, 0, "west", 2)],
            ),
            # 2. North landslide gnarled dead root gripping the rocky bluff
            (
                (-3616, 2048),
                [
                    (0, 0, 0, "y"), (0, 1, 0, "y"), (0, 1, 1, "z"),
                    (0, 2, 1, "y"), (0, 2, 2, "z"), (1, 2, 2, "x"), (1, 2, 3, "z"),
                    (-1, 1, 1, "x"),
                ],
                [(1, 2, 4, "north", 3), (0, 2, 3, "north", 2)],
            ),
            # 3. South rim broken twisted snag (replaces old v1 (-3607, 2080))
            (
                (-3607, 2079),
                [
                    (0, 0, 0, "y"), (0, 1, 0, "y"), (0, 2, 0, "y"),
                    (0, 2, -1, "z"), (0, 3, -1, "y"), (1, 3, -1, "x"),
                    (1, 3, -2, "z"), (1, 4, -2, "y"),
                    (-1, 2, -1, "x"),
                ],
                [(1, 4, -3, "south", 3), (-1, 2, -2, "south", 2)],
            ),
            # 4. East rim leaning snag overlooking the cistern (replaces old v1 (-3590, 2067))
            (
                (-3590, 2069),
                [
                    (0, 0, 0, "y"), (0, 1, 0, "y"), (-1, 1, 0, "x"),
                    (-1, 2, 0, "y"), (-2, 2, 0, "x"), (-2, 2, -1, "z"), (-3, 2, -1, "x"),
                ],
                [(-4, 2, -1, "east", 3)],
            ),
            # 5. Low fallen drowned log partly embedded in SW mud bank (purely horizontal, no vertical stub)
            (
                (-3618, 2061),
                [
                    (0, 0, 0, "x"), (1, 0, 0, "x"), (1, 0, 1, "z"),
                    (2, 0, 1, "x"), (3, 0, 1, "x"),
                ],
                [],
            ),
        ]

        placed_snags = 0
        for (rx, rz), segs, vines in snag_blueprints:
            base_y = self.final_y.get((rx, rz), self.surf_y.get((rx, rz), 64))
            cells = []
            ok = True
            for dx, dy, dz, ax in segs:
                p = (rx + dx, base_y + 1 + dy, rz + dz)
                if not (BOUNDS[0] <= p[0] <= BOUNDS[1] and BOUNDS[2] <= p[2] <= BOUNDS[3] and Y_MIN <= p[1] <= Y_MAX):
                    ok = False
                    break
                if p in self.living_tree_cells or p in self.y_arch_cells:
                    ok = False
                    break
                cn = self.cur_name(p)
                if cn not in AIR | CLEARABLE_SURFACE:
                    if dy == 0 and (dx != 0 or dz != 0) and cn in SOIL_MATS | {FRAME}:
                        continue
                    ok = False
                    break
                cells.append((p, ax))
            if not ok or not cells:
                continue

            self.put_mat((rx, base_y, rz), "mud" if base_y < 63 else "coarse_dirt")
            for p, ax in cells:
                self.put_mat(p, "spruce_wood", axis=ax)
                self.features["spruce_wood_blocks"] += 1

            for vdx, vdy, vdz, vface, vlen in vines:
                top_vp = (rx + vdx, base_y + 1 + vdy, rz + vdz)
                f_off = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0)}[vface]
                adj = (top_vp[0] + f_off[0], top_vp[1] + f_off[1], top_vp[2] + f_off[2])
                if self.cur_name(adj) != "minecraft:spruce_wood":
                    continue
                vprops = {d: ("true" if d == vface else "false") for d in ("north", "south", "east", "west", "up")}
                for step in range(vlen):
                    vp = (top_vp[0], top_vp[1] - step, top_vp[2])
                    if vp[1] <= Y_MIN or vp in self.living_tree_cells or vp in self.y_arch_cells or self.cur_name(vp) not in AIR:
                        break
                    self.put_mat(vp, "vine", **vprops)
                    self.features["hanging_vines"] += 1

            placed_snags += 1
        self.features["dead_snags"] = placed_snags

    # ------------------------------------------------------------------
    # PHASE 7: BASIN CHEMICAL WASTE PROPS & TERRACE RUBBLE (WILD RIM — ZERO CAMP!)
    # ------------------------------------------------------------------
    def build_basin_props(self):
        """Place focused chemical waste props beside the bottom forklift and concrete
        rubble on cascade terrace ledges. Western rim stays 100% natural wild forest."""
        # Clean, uncluttered chemical waste grouping right beside the forklift on Y=58 hardstand
        basin_props = [
            ("shui_xiang_1", (-3598, 59, 2065), "west", "IBC-куб химотходов в клетке", "Химмогильник (дно)"),
            ("du_yao_tong_1", (-3600, 59, 2069), "north", "Группа бочек с биомаркировкой", "Химмогильник (дно)"),
            ("du_yao_tong_2", (-3601, 59, 2064), "west", "Группа бочек с биомаркировкой", "Химмогильник (дно)"),
            ("sfz_dishanganluodeshitouzuan", (-3602, 59, 2069), "north", "Обломки бетона на островке", "Химмогильник (дно)"),
        ]
        for pid, pos, facing, role, grp in basin_props:
            self.place_prop(pid, pos, facing, role, grp)

        # Concrete rubble on cascade terrace ledges
        terrace_debris = [
            ("sfz_dishanganluodeshitouzuan", (-3598, 2058), "west", "Обломки разрушенной террасы", "Каскад коллектора"),
            ("sfz_dishanganluodeshitouzuan", (-3602, 2054), "west", "Обломки бетона у нижней террасы", "Каскад коллектора"),
        ]
        for pid, (tx, tz), facing, role, grp in terrace_debris:
            ty = self.final_y.get((tx, tz), 60) + 1
            if (tx, ty, tz) in self.living_tree_cells or (tx, ty - 1, tz) in self.living_tree_cells:
                continue
            self.put_mat((tx, ty - 1, tz), "clay")
            for cy in range(ty, ty + 3):
                if (tx, cy, tz) not in self.living_tree_cells and (tx, cy, tz) not in self.y_arch_cells:
                    if self.cur_name((tx, cy, tz)) in CLEARABLE_SURFACE:
                        self.put_air((tx, cy, tz))
            if self.cur_name((tx, ty, tz)) in AIR:
                self.place_prop(pid, (tx, ty, tz), facing, role, grp)

    # ------------------------------------------------------------------
    # PHASE 8: COMPREHENSIVE SELF-VALIDATION
    # ------------------------------------------------------------------
    def validate(self):
        # 1. Re-verify every single edit against forbidden materials, bounds, and wood rules
        framed_soil_per_col: Counter[tuple[int, int]] = Counter()
        for pos, blk in self.edits.items():
            be = self.bes.get(pos)
            self._check_block_allowed(pos, blk, be, allow_y_arch=(pos in self.y_arch_cells))
            n = get(blk, "Name")
            if n == FRAME:
                props = get(blk, "Properties", {})
                assert get(props, "rot_split_line") == "false", f"rot_split_line != false at {pos}"
                assert be is not None and get(be, "id") == FRAME, f"Missing FramedBlocks BE at {pos}"
                camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                if get(props, "face") == "up" and camo_n in SOIL_MATS and (pos[0], pos[2]) in self.terrain_framed_cols:
                    framed_soil_per_col[(pos[0], pos[2])] += 1
            if n == "raidpack:bunker_cable":
                props = get(blk, "Properties", {})
                if get(props, "mount") == "wall_west":
                    sup = (pos[0] + 1, pos[1], pos[2])
                    assert self.cur_name(sup) not in AIR, f"Floating wall_west bunker_cable at {pos}"

        # 2. Verify ZERO cut-log end-grain blocks remain anywhere in the giant Y-arch!
        remaining_logs = [
            p for p in self.y_arch_cells
            if self.cur_name(p) != "minecraft:spruce_wood"
        ]
        assert not remaining_logs, f"Unconverted Y-arch *_log cells remain: {remaining_logs[:5]}"
        self.features["y_arch_remaining_cut_logs"] = 0

        # 3. Single-layer FramedBlocks terrain check (zero stacked soil slopes)
        stacked = [col for col, cnt in framed_soil_per_col.items() if cnt > 1]
        assert not stacked, f"Stacked single-layer FramedBlocks terrain columns found: {stacked[:5]}"

        # 4. Anti-checkerboard / speckle ratio check across edited terrain surface (< 2% isolated 1x1 cells!)
        total_surf = 0
        isolated_1x1 = 0
        for (wx, wz), m in self.final_mat.items():
            if (wx, wz) in self.locked_cols:
                continue
            total_surf += 1
            same4 = sum(
                1
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
                if self.final_mat.get((wx + dx, wz + dz)) == m
            )
            if same4 == 0:
                isolated_1x1 += 1
        speckle_pct = round(100.0 * isolated_1x1 / max(total_surf, 1), 2)
        assert speckle_pct < 2.0, f"Too much 1x1 surface speckle/checkerboard: {speckle_pct}% ({isolated_1x1}/{total_surf})"
        self.features["surface_1x1_speckle_pct"] = speckle_pct

        # 5. Exact 3D ZCraft prop floating / overhang / wall-attached audit (matching audit_floating_props.py)
        cache = prop_audit.load_shape_cache()
        adapter = PlanWorldAdapter(self)
        prop_defects = []
        for item in self.prop_log:
            pid = item["id"]
            pos = tuple(item["pos"])
            facing = item["facing"]
            bx, by, bz = pos
            if any(k in pid.lower() for k in prop_audit.WALL_FIXTURE_KEYWORDS):
                back_off = {"north": (0, 0, 1), "south": (0, 0, -1), "east": (-1, 0, 0), "west": (1, 0, 0)}[facing]
                bp = (bx + back_off[0], by + back_off[1], bz + back_off[2])
                if self.cur_name(bp) in prop_audit.NON_SOLID:
                    prop_defects.append(("WALL_DETACHED", pid, pos, bp))
            boxes = prop_audit.get_prop_boxes(cache, pid, facing)
            if not boxes:
                continue
            min_y = min(b[1] for b in boxes)
            foot_boxes = [b for b in boxes if b[1] <= min_y + 0.08]
            samples = 0
            supported = 0
            max_gap = 0.0
            for x0, y0, z0, x1, y1, z1 in foot_boxes:
                sx_pts = [x0 + 0.1 * (x1 - x0), 0.5 * (x0 + x1), x1 - 0.1 * (x1 - x0)]
                sz_pts = [z0 + 0.1 * (z1 - z0), 0.5 * (z0 + z1), z1 - 0.1 * (z1 - z0)]
                for fx in sx_pts:
                    for fz in sz_pts:
                        samples += 1
                        wy = by + min_y
                        sup_y = prop_audit.find_support_below(adapter, cache, bx + fx, wy, bz + fz, max_drop=2.5)
                        if sup_y is not None:
                            gap = wy - sup_y
                            max_gap = max(max_gap, gap)
                            if gap <= 0.12:
                                supported += 1
                        else:
                            max_gap = 9.9
            ratio = supported / max(samples, 1)
            if max_gap > 0.14 or ratio < 0.85:
                prop_defects.append(("FLOATING_OR_OVERHANG", pid, pos, round(ratio, 2), round(max_gap, 3)))
        assert not prop_defects, f"ZCraft prop support defects detected: {prop_defects}"
        # Verify western rim X[-3637..-3629], Z[2045..2054] has ZERO ZCraft props or camp structures
        rim_props = [
            it for it in self.prop_log
            if -3637 <= it["pos"][0] <= -3629 and 2045 <= it["pos"][2] <= 2054
        ]
        assert not rim_props, f"Western rim must stay wild forest, found props: {rim_props}"
        self.features["prop_audit_defects"] = 0

        # 6. Verify every new dead-snag spruce_wood component (excluding Y-arch) is solidly grounded
        new_snag_wood = {
            p for p, b in self.edits.items()
            if get(b, "Name") == "minecraft:spruce_wood" and p not in self.y_arch_cells
        }
        visited = set()
        for start in new_snag_wood:
            if start in visited:
                continue
            comp = set()
            q = deque([start])
            visited.add(start)
            while q:
                cur = q.popleft()
                comp.add(cur)
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    nb = (cur[0] + dx, cur[1] + dy, cur[2] + dz)
                    if nb in new_snag_wood and nb not in visited:
                        visited.add(nb)
                        q.append(nb)
            grounded = any(
                self.cur_name((p[0], p[1] - 1, p[2])) not in AIR | CLEARABLE_SURFACE | {"minecraft:spruce_wood"}
                for p in comp
            )
            assert grounded, f"Floating spruce_wood snag component: {sorted(comp)[:3]}"

        # 7. Verify walkable BFS descent route from Eco Post trailhead (-3631, 2053) -> Forklift Island (-3603, 2068)
        def standing_y(cx: int, cz: int) -> int | None:
            for y in range(74, 54, -1):
                n = self.cur_name((cx, y, cz))
                if n not in AIR | CLEARABLE_SURFACE and not n.startswith("zcraft_decorations:") and n != "minecraft:iron_bars":
                    if all(self.cur_name((cx, y + dy, cz)) in AIR | CLEARABLE_SURFACE for dy in (1, 2)):
                        return y
                    return None
            return None

        start_col = (-3631, 2053)
        goal_col = (-3603, 2068)
        sy0 = standing_y(*start_col)
        assert sy0 is not None, f"Start rim cell {start_col} not walkable!"
        bfs = deque([(start_col[0], start_col[1], sy0)])
        seen = {start_col}
        while bfs:
            cx, cz, cy = bfs.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = cx + dx, cz + dz
                if (nx, nz) in seen or not (BOUNDS[0] <= nx <= BOUNDS[1] and BOUNDS[2] <= nz <= BOUNDS[3]):
                    continue
                ny = standing_y(nx, nz)
                if ny is not None and abs(ny - cy) <= 1:
                    seen.add((nx, nz))
                    bfs.append((nx, nz, ny))
        assert goal_col in seen, f"Walkable descent from {start_col} to {goal_col} is blocked! Reachable: {len(seen)}"
        self.features["walkable_connected_cells"] = len(seen)

    def build(self) -> "KisselV2Plan":
        self.survey()
        self.overhaul_y_arch()
        self.build_terrain()
        self.build_collector_and_retaining_walls()
        self.build_rusted_cistern()
        self.build_forklift_wreck()
        self.build_dead_snags_and_vines()
        self.build_basin_props()
        self.validate()
        return self


def run(apply: bool = False):
    import msvcrt

    assert WORLD.resolve() == (INSTANCE / "saves/projecty-world").resolve(), f"Unexpected world path: {WORLD}"
    BACKUPS.mkdir(parents=True, exist_ok=True)
    lock_path = WORLD / "session.lock"

    @contextlib.contextmanager
    def maybe_lock():
        if not apply:
            yield
            return
        with lock_path.open("r+b") as lock:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            try:
                yield
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)

    with maybe_lock():
        view = WorldView(WORLD)
        plan = KisselV2Plan(view)
        try:
            plan.build()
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

            geometry_chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo_chunks = {
                (cx + dx, cz + dz)
                for cx, cz in geometry_chunks
                for dx in (-1, 0, 1)
                for dz in (-1, 0, 1)
            }
            for cx, cz in halo_chunks - geometry_chunks:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = plan.view.block(p)
                if p in plan.view.entities:
                    plan.bes[p] = plan.view.entities[p]

            for cx, cz in sorted(halo_chunks):
                plan.view.root(cx * 16, cz * 16)
                rpath = Path(plan.view.originals[(cx, cz)][0])
                raw = terrain.read_chunk_from_region(plan.view.regions[rpath], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, f"Lossy NBT roundtrip on chunk {(cx, cz)}"

            with tempfile.TemporaryDirectory(prefix="kissel-v2-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage, compact_palette=True)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if plan.view.originals[c][0] == raw],
                    )

                summary = {
                    "world": str(WORLD),
                    "location": "Гнилая чаша: Кисель (svalka_forest_kissel) v2.2 — Прорванный химмогильник (дикая западная бровка)",
                    "applied": False,
                    "game_tested": False,
                    "bounds": list(BOUNDS),
                    "cells_changed": len(journal),
                    "block_entities_written": len(plan.bes),
                    "geometry_chunks": len(geometry_chunks),
                    "lighting_halo_chunks": len(halo_chunks - geometry_chunks),
                    "regions_affected": sorted(paths),
                    "props_placed": len(plan.prop_log),
                    "features": dict(plan.features),
                    "validation": (
                        "Y-arch 100% converted to spruce_wood bark + moss/vines (0 cut-log rings), "
                        "wild forested western rim (eco camp fully removed), macro-cluster speckle-filtered terrain (<2% 1x1), "
                        "anti-amphitheater northern landslides, enlarged 2x(3x3 bore) collector & 10x5x5 smooth cistern, "
                        "clean forklift island, single-layer FramedBlocks (rot_split_line=false), 0 forbidden blocks, "
                        "0 prop defects, walkable BFS verified, lossless NBT & Heightmaps/lighting invalidated."
                    ),
                }

                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False), flush=True)
                    return summary

                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / (NAME + "-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)

                originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw_bytes in originals.items():
                    assert p.read_bytes() == raw_bytes, f"Source region mutated externally: {p}"
                    (backup / p.name).write_bytes(raw_bytes)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]

                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                (backup / "props-log.json").write_text(
                    json.dumps({"placed": plan.prop_log}, indent=2, ensure_ascii=False),
                    encoding="utf-8",
                )
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced: list[Path] = []
                try:
                    for p, raw_bytes in originals.items():
                        assert p.read_bytes() == raw_bytes
                    for p in sorted(originals):
                        fd, tmp_name = tempfile.mkstemp(prefix=".kissel-v2-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as stream:
                                stream.write((stage / p.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                            os.replace(tmp_name, p)
                            replaced.append(p)
                        finally:
                            Path(tmp_name).unlink(missing_ok=True)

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
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"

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
        finally:
            plan.jar.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Apply staged transaction to saves/projecty-world")
    args = parser.parse_args()
    run(apply=args.apply)
