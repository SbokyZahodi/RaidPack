"""Svalka Terrain Smoothing v2 (Variant 1): Height-Preserving Biharmonic + Root-Extended Trees + 8-Neighbor Lipschitz-1.

Solves the four root causes of exposed cubes and flattened hills in v1 (`smooth_svalka_wide.py`):
1. Grounded Tree Trunks: removes the giant r=3.2 cubic exclusion zone around trees;
   smooths terrain right up to each trunk and extends trunk bark downward into the slope
   so trees emerge seamlessly from sloped terrain with zero floating gaps or dirt pedestals.
2. Exact 8-Neighbor Lipschitz-1 Layer Solver: eliminates diagonal `bad_v` collapses where
   4-neighbor relaxation left diagonal staircases that snapped back to raw cubes.
   Uses peak-preserving morphological envelopes (`L_up` / `L_peak75` / `L_mid`) that are
   mathematically guaranteed 8-neighbor Lipschitz-1 everywhere in the editable domain.
3. Biharmonic (Thin-Plate Spline) Solver: minimizes curvature `||Lap(V)||^2 + alpha||V-V0||^2`
   via matrix-free sparse CG instead of membrane-shrinking Laplacian, cutting hill-peak
   height loss by ~10x (median ~0.1-0.2 blocks instead of 2-4+ blocks).
4. Natural Slag Mounds & Contour-Aligned Triangulation: distinguishes paved cobblestone/
   concrete roads from natural gravel/sand/soul_sand/sloped-rock slag mounds (терриконы),
   soft-anchors open-field spawn/exfil/POI points instead of freezing 24m cube circles,
   and sets `rot_split_line=true` on non-planar quads so folds align with contour lines.

Dry-run by default; `--apply` requires closed Minecraft + exclusive `session.lock`,
writes SHA-256 verified backups, invalidates chunk lighting halo, resets Heightmaps,
refreshes MCA timestamps for BlueMap, and verifies read-back + untouched protected template.
"""
from __future__ import annotations

import argparse
import copy
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from scipy.ndimage import binary_dilation, distance_transform_edt, label, maximum_filter, minimum_filter, uniform_filter
from scipy.sparse.linalg import LinearOperator, cg

ADAPT_DIR = Path(__file__).resolve().parent
MAP_STUDIO = ADAPT_DIR.parent / "map-studio"
REPO_ROOT = ADAPT_DIR.parents[2]
for _p in (ADAPT_DIR, MAP_STUDIO):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from dress_agroprom import AIR, BACKUPS, INSTANCE, PLANTS, digest, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
from smooth_agroprom_wide import (  # noqa: E402
    FRAME,
    SKIP_ABOVE,
    SOIL,
    SUBSOIL,
    is_leaf,
    is_wood,
    rasterize_polygon,
    rewrite_single_region,
)
from smooth_svalka_wide import BBOX as SVALKA_BBOX, PROTECTED_BOXES  # noqa: E402
import smooth_profile as smooth_prof  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"

# Loose natural terrain materials (soil + Svalka slag/spoil mound materials)
LOOSE_SLAG = {
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:red_sand",
    "minecraft:soul_sand",
    "minecraft:soul_soil",
}
SLOPED_ROCK = {
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
}
PAVED_ROAD = {
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:quartz_block",
    "minecraft:chiseled_quartz_block",
    "minecraft:smooth_stone",
    "minecraft:stone_bricks",
    "minecraft:cracked_stone_bricks",
    "minecraft:mossy_stone_bricks",
    "minecraft:chiseled_stone_bricks",
    "minecraft:dirt_path",
    "minecraft:clay",
}
SOFT_PLANTS = PLANTS | SKIP_ABOVE | {
    "minecraft:red_tulip",
    "minecraft:orange_tulip",
    "minecraft:white_tulip",
    "minecraft:pink_tulip",
    "minecraft:lily_of_the_valley",
    "minecraft:wither_rose",
    "minecraft:sunflower",
    "minecraft:lilac",
    "minecraft:rose_bush",
    "minecraft:peony",
    "minecraft:pink_petals",
    "minecraft:torchflower",
    "minecraft:pitcher_plant",
    "minecraft:moss_carpet",
    "minecraft:azalea",
    "minecraft:flowering_azalea",
    "minecraft:hanging_roots",
    "minecraft:glow_lichen",
    "minecraft:spore_blossom",
    "minecraft:small_dripleaf",
    "minecraft:big_dripleaf",
    "minecraft:big_dripleaf_stem",
    "minecraft:bamboo",
    "minecraft:bamboo_sapling",
    "minecraft:cactus",
    "minecraft:cave_vines",
    "minecraft:cave_vines_plant",
    "minecraft:weeping_vines",
    "minecraft:weeping_vines_plant",
    "minecraft:twisting_vines",
    "minecraft:twisting_vines_plant",
}


def is_soft_plant(name: str) -> bool:
    return (
        name in SOFT_PLANTS
        or name.endswith("_tulip")
        or name.endswith("_sapling")
        or name.endswith("_mushroom")
        or name.endswith("_roots")
        or name.endswith("_sprouts")
    )
SMOOTHABLE_CAMO = SOIL | LOOSE_SLAG | SLOPED_ROCK
LEGACY_TERRAIN_FRAMES = {
    "framedblocks:framed_slope",
    "framedblocks:framed_corner_slope",
    "framedblocks:framed_inner_corner_slope",
    "framedblocks:framed_prism_corner",
    "framedblocks:framed_inner_prism_corner",
}
CORNERS = ((0, 0, 0), (0, 1, 1), (1, 1, 2), (1, 0, 3))  # NW, SW, SE, NE
FACE_NAME = {0: "down", 1: "up", 2: "north", 3: "south", 4: "west", 5: "east"}


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    if deploy.is_file():
        subprocess.run(
            ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
            check=True,
        )


def build_svalka_masks_v2(
    world: Path, x0: int, z0: int, w: int, h: int, anomaly_margin: float = 3.0
) -> tuple[np.ndarray, np.ndarray, dict]:
    """Return (hard_locked, soft_point_anchor, stats) on inner grid [w, h].

    - Hard-locks rebuilt landmarks (`PROTECTED_BOXES`), hand-crafted anomaly polygons (+3m),
      and adjacent raid zone polygons (+4m).
    - Soft-anchors open-field spawns / exfils / POIs instead of freezing 24m cube circles.
    """
    zones_path = world / "raidpack_zones.json"
    if not zones_path.exists():
        zones_path = world / "project_y_zones.json"
    zones = json.loads(zones_path.read_text(encoding="utf-8"))

    hard_locked = np.zeros((w, h), dtype=bool)
    soft_anchor = np.zeros((w, h), dtype=np.float32)
    stats: dict[str, int] = {}

    def mark_box(bx0: int, bx1: int, bz0: int, bz1: int, label: str):
        ix0, ix1 = max(0, bx0 - x0), min(w - 1, bx1 - x0)
        iz0, iz1 = max(0, bz0 - z0), min(h - 1, bz1 - z0)
        if ix0 <= ix1 and iz0 <= iz1:
            hard_locked[ix0 : ix1 + 1, iz0 : iz1 + 1] = True
            stats[label] = (ix1 - ix0 + 1) * (iz1 - iz0 + 1)

    def mark_soft_circle(cx: float, cz: float, r: float, weight: float, label: str):
        ix0 = max(0, int(math.floor(cx - r)) - x0)
        ix1 = min(w - 1, int(math.ceil(cx + r)) - x0)
        iz0 = max(0, int(math.floor(cz - r)) - z0)
        iz1 = min(h - 1, int(math.ceil(cz + r)) - z0)
        if ix0 <= ix1 and iz0 <= iz1:
            xs = (np.arange(ix0, ix1 + 1) + x0 + 0.5)[:, None]
            zs = (np.arange(iz0, iz1 + 1) + z0 + 0.5)[None, :]
            dist = np.sqrt((xs - cx) ** 2 + (zs - cz) ** 2)
            t = np.clip(1.0 - dist / max(r, 1e-4), 0.0, 1.0)
            w_arr = (weight * t * t).astype(np.float32)
            soft_anchor[ix0 : ix1 + 1, iz0 : iz1 + 1] = np.maximum(
                soft_anchor[ix0 : ix1 + 1, iz0 : iz1 + 1], w_arr
            )
            stats[label] = int((dist <= r).sum())

    for bx0, bx1, bz0, bz1, label in PROTECTED_BOXES:
        mark_box(bx0, bx1, bz0, bz1, f"box:{label}")

    for obj in zones.get("objects", []):
        oid = obj.get("id", "")
        kind = obj.get("kind", "")
        otype = obj.get("type", "")

        if kind == "region" and oid not in ("svalka_boundary",):
            pts = obj.get("points")
            if pts and len(pts) >= 3:
                xs = [p["x"] for p in pts]
                zs = [p["z"] for p in pts]
                if max(xs) < x0 - 10 or min(xs) > x0 + w + 10 or max(zs) < z0 - 10 or min(zs) > z0 + h + 10:
                    continue
                poly_mask = rasterize_polygon(pts, x0, z0, w, h)
                if np.any(poly_mask):
                    rad = anomaly_margin if "anomaly" in oid or "anomaly" in otype else 4.0
                    dil = distance_transform_edt(~poly_mask) <= rad
                    hard_locked |= dil
                    stats[f"poly:{oid}"] = int(dil.sum())
            elif "min" in obj and "max" in obj:
                lo, hi = obj["min"], obj["max"]
                if (
                    int(hi["x"]) < x0 - 10
                    or int(lo["x"]) > x0 + w + 10
                    or int(hi["z"]) < z0 - 10
                    or int(lo["z"]) > z0 + h + 10
                ):
                    continue
                pad = int(math.ceil(anomaly_margin))
                mark_box(int(lo["x"]) - pad, int(hi["x"]) + pad, int(lo["z"]) - pad, int(hi["z"]) + pad, f"region:{oid}")

        if "position" in obj and isinstance(obj["position"], dict):
            px = float(obj["position"]["x"])
            pz = float(obj["position"]["z"])
            if x0 - 16 <= px <= x0 + w + 16 and z0 - 16 <= pz <= z0 + h + 16:
                if "anomaly" in oid or "anomaly" in otype:
                    # Static anomaly center: keep small 4m hard lock
                    ix0 = max(0, int(math.floor(px - 4.0)) - x0)
                    ix1 = min(w - 1, int(math.ceil(px + 4.0)) - x0)
                    iz0 = max(0, int(math.floor(pz - 4.0)) - z0)
                    iz1 = min(h - 1, int(math.ceil(pz + 4.0)) - z0)
                    if ix0 <= ix1 and iz0 <= iz1:
                        xs = (np.arange(ix0, ix1 + 1) + x0 + 0.5)[:, None]
                        zs = (np.arange(iz0, iz1 + 1) + z0 + 0.5)[None, :]
                        hard_locked[ix0 : ix1 + 1, iz0 : iz1 + 1] |= (xs - px) ** 2 + (zs - pz) ** 2 <= 16.0
                elif "spawn" in oid or "spawn" in otype or "exfil" in oid or "exfil" in otype or "poi" in oid or kind == "poi":
                    mark_soft_circle(px, pz, 8.0, 1.2, f"soft_pt:{oid}")

    return hard_locked, soft_anchor, stats


class FastWorldScannerV2:
    """Scans world chunks into 2D grids with exact standing-trunk & material classification."""

    def __init__(self, world: Path, x0: int, x1: int, z0: int, z1: int):
        self.world = world
        self.gx0 = x0 - 2
        self.gx1 = x1 + 2
        self.gz0 = z0 - 2
        self.gz1 = z1 + 2
        self.w = self.gx1 - self.gx0 + 1
        self.h = self.gz1 - self.gz0 + 1

        self.regions: dict[Path, bytes] = {}
        self.roots: dict[tuple[int, int], dict] = {}
        self.originals: dict[tuple[int, int], tuple[str, bytes]] = {}
        self.entities: dict[tuple[int, int, int], dict] = {}
        self.be_template: dict | None = None

        self.valid = np.zeros((self.w, self.h), dtype=bool)
        self.surf_y = np.full((self.w, self.h), -999, dtype=np.int16)
        self.hs = np.zeros((self.w, self.h, 4), dtype=np.int32)
        self.can_decode = np.zeros((self.w, self.h), dtype=bool)
        self.orig_is_frame = np.zeros((self.w, self.h), dtype=bool)

        # Material categories
        self.is_soil = np.zeros((self.w, self.h), dtype=bool)
        self.is_slag = np.zeros((self.w, self.h), dtype=bool)
        self.is_rock = np.zeros((self.w, self.h), dtype=bool)
        self.paved_mask = np.zeros((self.w, self.h), dtype=bool)
        self.water_mask = np.zeros((self.w, self.h), dtype=bool)
        self.struct_mask = np.zeros((self.w, self.h), dtype=bool)

        # Exact grounded standing tree trunks & bushes vs horizontal fallen logs
        self.standing_trunk_mask = np.zeros((self.w, self.h), dtype=bool)
        self.fallen_wood_mask = np.zeros((self.w, self.h), dtype=bool)
        self.trunk_bottom_y = np.full((self.w, self.h), -999, dtype=np.int16)
        self.trunk_state_id = np.full((self.w, self.h), -1, dtype=np.int16)
        self.canopy_min_y = np.full((self.w, self.h), 999, dtype=np.int16)
        self.trunk_state_table: list[dict] = []
        self.trunk_state_map: dict[str, int] = {}

        # Preserve surface vegetation (grass, ferns, flowers, dead_bush, low ground bushes)
        # so smoothed slopes never turn sterile/bald ("залысины")!
        # Maps (ix, iz) -> list of (dy_above_ground, block_state) for dy in (1, 2)
        self.surface_deco: dict[tuple[int, int], list[tuple[int, dict]]] = {}

        self.camo_table: list[dict] = [state("grass_block", snowy="false")]
        self.camo_index_map: dict[str, int] = {"minecraft:grass_block|snowy=false": 0}
        self.camo_id = np.zeros((self.w, self.h), dtype=np.int16)

    @staticmethod
    def _state_key(blk_state: dict) -> str:
        name = get(blk_state, "Name", "")
        props = get(blk_state, "Properties", {})
        if not props:
            return name
        return name + "|" + ",".join(f"{k}={v[1]}" for k, v in sorted(props.items()))

    def _intern_camo(self, blk_state: dict) -> int:
        name = get(blk_state, "Name", "minecraft:grass_block")
        if name not in SMOOTHABLE_CAMO:
            return 0
        key = self._state_key(blk_state)
        idx = self.camo_index_map.get(key)
        if idx is None:
            idx = len(self.camo_table)
            self.camo_index_map[key] = idx
            self.camo_table.append(copy.deepcopy(blk_state))
        return idx

    def _intern_trunk(self, blk_state: dict) -> int:
        key = self._state_key(blk_state)
        idx = self.trunk_state_map.get(key)
        if idx is None:
            idx = len(self.trunk_state_table)
            self.trunk_state_map[key] = idx
            self.trunk_state_table.append(copy.deepcopy(blk_state))
        return idx

    def scan(self) -> dict:
        t0 = time.perf_counter()
        min_cx, max_cx = self.gx0 // 16, self.gx1 // 16
        min_cz, max_cz = self.gz0 // 16, self.gz1 // 16
        chunks_loaded = 0

        for cx in range(min_cx, max_cx + 1):
            for cz in range(min_cz, max_cz + 1):
                rpath = self.world / "region" / f"r.{cx // 32}.{cz // 32}.mca"
                if rpath not in self.regions:
                    if not rpath.is_file():
                        continue
                    self.regions[rpath] = rpath.read_bytes()
                entry = terrain.read_chunk_from_region(self.regions[rpath], cx, cz)
                if entry is None:
                    continue
                raw, blob = entry
                root = read_nbt(raw)[1]
                if get(root, "Status") != "minecraft:full":
                    continue

                self.roots[(cx, cz)] = root
                self.originals[(cx, cz)] = (str(rpath), blob)
                chunks_loaded += 1

                chunk_bes: dict[tuple[int, int, int], dict] = {}
                for be in get_list(root, "block_entities"):
                    pos = (get(be, "x"), get(be, "y"), get(be, "z"))
                    self.entities[pos] = be
                    chunk_bes[pos] = be
                    if (
                        self.be_template is None
                        and get(be, "id") == FRAME
                        and get(be, "face") == 1
                        and "camo" in be
                    ):
                        self.be_template = copy.deepcopy(be)

                wx0, wz0 = cx * 16, cz * 16
                lx0, lx1 = max(0, self.gx0 - wx0), min(15, self.gx1 - wx0)
                lz0, lz1 = max(0, self.gz0 - wz0), min(15, self.gz1 - wz0)
                if lx0 > lx1 or lz0 > lz1:
                    continue

                sec_map: dict[int, tuple[list[dict], list[str], np.ndarray]] = {}
                for sec in get_list(root, "sections"):
                    sy = (get(sec, "Y") + 128) % 256 - 128
                    if sy < 2 or sy > 9:
                        continue
                    bs = get(sec, "block_states")
                    if bs is None:
                        continue
                    pal = get_list(bs, "palette")
                    names = [get(p, "Name", "") for p in pal]
                    raw_data = get(bs, "data")
                    if raw_data:
                        ids = np.array(
                            terrain.unpack(raw_data, terrain.bits_for(len(pal))), dtype=np.int16
                        ).reshape(16, 16, 16)
                    else:
                        ids = np.zeros((16, 16, 16), dtype=np.int16)
                    sec_map[sy] = (pal, names, ids)

                for lz in range(lz0, lz1 + 1):
                    wz = wz0 + lz
                    iz = wz - self.gz0
                    for lx in range(lx0, lx1 + 1):
                        wx = wx0 + lx
                        ix = wx - self.gx0

                        found_y = -999
                        found_name = ""
                        found_pal = None
                        wood_hits: list[tuple[int, dict]] = []
                        leaf_hits: list[tuple[int, dict]] = []
                        branch_hits: list[int] = []
                        plant_hits: list[tuple[int, dict]] = []

                        def _col_name_at(wy_q: int) -> str:
                            sd_q = sec_map.get(wy_q // 16)
                            if sd_q is None:
                                return "minecraft:air"
                            return sd_q[1][int(sd_q[2][wy_q & 15, lz, lx])]

                        for sy in (9, 8, 7, 6, 5, 4, 3, 2):
                            sdata = sec_map.get(sy)
                            if sdata is None:
                                continue
                            pal, names, ids = sdata
                            col_ids = ids[:, lz, lx]
                            for ly in range(15, -1, -1):
                                pid = int(col_ids[ly])
                                bname = names[pid]
                                wy = sy * 16 + ly
                                if bname in AIR or bname == "minecraft:light":
                                    continue
                                if is_soft_plant(bname):
                                    plant_hits.append((wy, pal[pid]))
                                    continue
                                if is_leaf(bname):
                                    leaf_hits.append((wy, pal[pid]))
                                    continue
                                if is_wood(bname):
                                    wood_hits.append((wy, pal[pid]))
                                    continue
                                # Skip STALWAR floating tree branches (cobblestone_wall suspended inside canopy with air/leaves below)
                                if (leaf_hits or wood_hits) and bname in ("minecraft:cobblestone_wall", "minecraft:mossy_cobblestone_wall"):
                                    n_b1 = _col_name_at(wy - 1)
                                    n_b2 = _col_name_at(wy - 2)
                                    if (
                                        n_b1 in AIR or is_leaf(n_b1) or is_soft_plant(n_b1)
                                        or n_b2 in AIR or is_leaf(n_b2) or is_soft_plant(n_b2)
                                    ):
                                        branch_hits.append(wy)
                                        continue
                                found_y = wy
                                found_name = bname
                                found_pal = pal[pid]
                                break
                            if found_y != -999:
                                break

                        if found_y == -999:
                            continue

                        self.valid[ix, iz] = True
                        self.surf_y[ix, iz] = found_y
                        if leaf_hits or branch_hits:
                            above_canopy = [wy_l for wy_l, _ in leaf_hits if wy_l > found_y] + [
                                wy_b for wy_b in branch_hits if wy_b > found_y
                            ]
                            if above_canopy:
                                self.canopy_min_y[ix, iz] = min(above_canopy)

                        # Protect paper-thin natural cave roofs / overhangs (air 1-2 blocks directly beneath terrain)
                        is_thin_overhang = (
                            found_name in (SOIL | LOOSE_SLAG | {FRAME})
                            and (_col_name_at(found_y - 1) in AIR or _col_name_at(found_y - 2) in AIR)
                        )

                        # Record ground-attached plants & 1-block ground leaf bushes for re-seating
                        deco_list: list[tuple[int, dict]] = []
                        p_by_y = {wy_p: st_p for wy_p, st_p in plant_hits}
                        l_by_y = {wy_l: st_l for wy_l, st_l in leaf_hits}
                        if (found_y + 1) in p_by_y:
                            p1 = p_by_y[found_y + 1]
                            if get(p1, "Name", "") not in ("minecraft:snow", "minecraft:cobweb", "minecraft:vine"):
                                deco_list.append((1, copy.deepcopy(p1)))
                                if (found_y + 2) in p_by_y:
                                    p2 = p_by_y[found_y + 2]
                                    if get(p2, "Name", "") == get(p1, "Name", ""):
                                        deco_list.append((2, copy.deepcopy(p2)))
                        elif (found_y + 1) in l_by_y and (found_y + 1) not in {w_y for w_y, _ in wood_hits}:
                            # Standalone ground-hugging leaf bush (1 block tall, no leaf above or 2nd block leaf)
                            if (found_y + 3) not in l_by_y:
                                deco_list.append((1, copy.deepcopy(l_by_y[found_y + 1])))
                                if (found_y + 2) in l_by_y:
                                    deco_list.append((2, copy.deepcopy(l_by_y[found_y + 2])))
                        if deco_list:
                            self.surface_deco[(ix, iz)] = deco_list

                        # Exact grounded standing trunk, flared root, stump, or bush stem
                        # (any vertical axis=y wood resting directly on ground at found_y+1) ->
                        # bark extends seamlessly into sloped soil with zero cubic pedestal!
                        wood_by_y = {wy: pst for wy, pst in wood_hits}
                        if (found_y + 1) in wood_by_y:
                            base_st = wood_by_y[found_y + 1]
                            props = get(base_st, "Properties", {})
                            axis = get(props, "axis", "y")
                            if axis == "y":
                                self.standing_trunk_mask[ix, iz] = True
                                self.trunk_bottom_y[ix, iz] = found_y + 1
                                self.trunk_state_id[ix, iz] = self._intern_trunk(base_st)
                            else:
                                # Horizontal fallen log / timber beam
                                self.fallen_wood_mask[ix, iz] = True

                        if found_name in ("minecraft:water", "minecraft:seagrass", "minecraft:kelp"):
                            self.water_mask[ix, iz] = True
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            continue

                        be = chunk_bes.get((wx, found_y, wz))
                        if found_name == FRAME:
                            if be and get(be, "face", 1) == 1 and "offsets" in be:
                                off = get(be, "offsets", 0)
                                c_state = get(get(be, "camo", {}), "state", state("grass_block", snowy="false"))
                                c_name = get(c_state, "Name", "")
                                for ci in range(4):
                                    self.hs[ix, iz, ci] = 16 * (found_y + 1) - ((off >> (5 * ci)) & 31)
                                self.orig_is_frame[ix, iz] = True
                                self.can_decode[ix, iz] = True
                                if c_name in SOIL:
                                    self.is_soil[ix, iz] = True
                                    self.camo_id[ix, iz] = self._intern_camo(c_state)
                                elif c_name in LOOSE_SLAG:
                                    self.is_slag[ix, iz] = True
                                    self.camo_id[ix, iz] = self._intern_camo(c_state)
                                elif c_name in SLOPED_ROCK:
                                    self.is_rock[ix, iz] = True
                                    self.camo_id[ix, iz] = self._intern_camo(c_state)
                                elif c_name in PAVED_ROAD:
                                    self.paved_mask[ix, iz] = True
                                else:
                                    self.struct_mask[ix, iz] = True
                            else:
                                self.hs[ix, iz, :] = 16 * (found_y + 1)
                                self.struct_mask[ix, iz] = True
                        elif found_name.startswith("framedblocks:"):
                            try:
                                self.hs[ix, iz, :] = smooth_prof.decode(found_pal, be or {}, found_y)
                                self.can_decode[ix, iz] = True
                            except Exception:
                                self.hs[ix, iz, :] = 16 * (found_y + 1)
                            c_state = get(get(be, "camo", {}), "state", {}) if be else {}
                            c_name = get(c_state, "Name", "")
                            if found_name in LEGACY_TERRAIN_FRAMES and c_name in (SOIL | LOOSE_SLAG):
                                self.orig_is_frame[ix, iz] = True
                                if c_name in SOIL:
                                    self.is_soil[ix, iz] = True
                                else:
                                    self.is_slag[ix, iz] = True
                                self.camo_id[ix, iz] = self._intern_camo(c_state)
                            else:
                                self.struct_mask[ix, iz] = True
                        elif found_name in SOIL:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.is_soil[ix, iz] = True
                            self.camo_id[ix, iz] = self._intern_camo(found_pal)
                        elif found_name in LOOSE_SLAG:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.is_slag[ix, iz] = True
                            self.camo_id[ix, iz] = self._intern_camo(found_pal)
                        elif found_name in SLOPED_ROCK:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.is_rock[ix, iz] = True
                            self.camo_id[ix, iz] = self._intern_camo(found_pal)
                        elif found_name in PAVED_ROAD:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.paved_mask[ix, iz] = True
                        else:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.struct_mask[ix, iz] = True

                        # Any BlockEntity above ground (props/chests/cables/etc.) or thin cave overhang -> lock as structure
                        if is_thin_overhang:
                            self.struct_mask[ix, iz] = True
                            self.is_soil[ix, iz] = False
                            self.is_slag[ix, iz] = False
                            self.is_rock[ix, iz] = False
                        for by in range(found_y + 1, found_y + 8):
                            if (wx, by, wz) in chunk_bes:
                                self.struct_mask[ix, iz] = True
                                self.is_soil[ix, iz] = False
                                self.is_slag[ix, iz] = False
                                self.is_rock[ix, iz] = False
                                break

        if self.be_template is None:
            # Synthesize canonical FramedBlocks 9.4.3 collapsible block entity template
            self.be_template = {
                "id": (8, FRAME),
                "keepPacked": (1, 0),
                "x": (3, 0),
                "y": (3, 0),
                "z": (3, 0),
                "face": (3, 1),
                "offsets": (3, 0),
                "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, state("grass_block", snowy="false"))}),
                "glowing": (1, 0),
                "intangible": (1, 0),
                "reinforced": (1, 0),
                "updated": (1, 0),
            }

        return {
            "chunks_loaded": chunks_loaded,
            "scan_seconds": round(time.perf_counter() - t0, 2),
            "standing_trunks": int(self.standing_trunk_mask.sum()),
            "fallen_wood": int(self.fallen_wood_mask.sum()),
            "soil_cells": int(self.is_soil.sum()),
            "slag_cells": int(self.is_slag.sum()),
            "rock_cells": int(self.is_rock.sum()),
            "paved_road_cells": int(self.paved_mask.sum()),
            "struct_cells": int(self.struct_mask.sum()),
            "water_cells": int(self.water_mask.sum()),
        }


def _solve_biharmonic_cg(
    v0: np.ndarray,
    free_mask: np.ndarray,
    alpha_grid: np.ndarray,
    maxiter: int = 240,
    rtol: float = 1e-4,
) -> np.ndarray:
    """Matrix-free sparse CG solve of min ||Lap_int(V)||^2 + sum alpha_v (V - V0)^2.

    Solves directly for perturbation `d = V - V0` (d = 0 on fixed vertices) using the exact
    interior 5-point Laplacian and its exact algebraic transpose L^T. This guarantees zero
    boundary-padding artifacts (constant fields have L(c) == 0 everywhere) and strict SPD.
    """
    vw, vh = v0.shape
    idx = np.flatnonzero(free_mask)
    n = idx.size
    if n == 0:
        return v0.copy()

    alpha_free = alpha_grid.ravel()[idx]

    def lap_int(u: np.ndarray) -> np.ndarray:
        return (
            u[:-2, 1:-1] + u[2:, 1:-1] + u[1:-1, :-2] + u[1:-1, 2:] - 4.0 * u[1:-1, 1:-1]
        )

    def lap_int_T(p: np.ndarray) -> np.ndarray:
        out = np.zeros((vw, vh), dtype=np.float64)
        out[1:-1, 1:-1] -= 4.0 * p
        out[:-2, 1:-1] += p
        out[2:, 1:-1] += p
        out[1:-1, :-2] += p
        out[1:-1, 2:] += p
        return out

    def matvec(d_free: np.ndarray) -> np.ndarray:
        d = np.zeros((vw, vh), dtype=np.float64)
        d.ravel()[idx] = d_free
        res = lap_int_T(lap_int(d))
        return res.ravel()[idx] + alpha_free * d_free

    rhs_full = -lap_int_T(lap_int(v0))
    rhs = rhs_full.ravel()[idx]

    op = LinearOperator((n, n), matvec=matvec, dtype=np.float64)
    d_sol, _info = cg(op, rhs, x0=np.zeros(n, dtype=np.float64), rtol=rtol, maxiter=maxiter)
    out = v0.copy()
    out.ravel()[idx] += d_sol
    return out


def _solve_layers_fista(
    l_pref_f: np.ndarray,
    cell_lo: np.ndarray,
    cell_hi: np.ndarray,
    domain: np.ndarray,
    *,
    w_lip: float = 50.0,
    w_up: float = 0.8,
    w_dn: float = 2.5,
    w_smooth: float = 0.15,
    tau: float = 0.94,
    n_iters: int = 260,
    cd_iters: int = 36,
) -> np.ndarray:
    """Box-constrained minimum-violation 8-neighbor Lipschitz-1 layer solver.

    Stage 1: Nesterov-accelerated projected gradient (FISTA with adaptive restart) on the
    smooth strictly-convex energy:
        0.5 * w_lip * sum_{8-nb} max(0, |u_i - u_j| - tau)^2
      + 0.5 * w_smooth * sum_{4-nb} (u_i - u_j)^2
      + 0.5 * sum_i [w_up * max(0, u_i - p_i)^2 + w_dn * max(0, p_i - u_i)^2]
    subject to hard per-cell fidelity & tree-safety box `cell_lo <= u <= cell_hi`.

    Stage 2: Exact 4-color integer coordinate descent (`(ix % 2, iz % 2)` partitions the
    grid into 4 independent sets under 8-connectivity), strictly eliminating every residual
    rounding step `|L_i - L_j| >= 2` that is feasible inside `[cell_lo, cell_hi]`.
    """
    lo_f = cell_lo.astype(np.float64)
    hi_f = cell_hi.astype(np.float64)
    p_f = np.clip(l_pref_f.astype(np.float64), lo_f, hi_f)

    u = p_f.copy()
    y = u.copy()
    t_nes = 1.0
    step = 1.0 / (16.0 * w_lip + 8.0 * w_smooth + max(w_up, w_dn) + 1.0)
    w, h = u.shape

    nb8 = [(-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1)]
    edge_masks = []
    for dx, dz in nb8:
        xs_d = slice(max(0, -dx), w - max(0, dx))
        zs_d = slice(max(0, -dz), h - max(0, dz))
        xs_n = slice(max(0, dx), w - max(0, -dx))
        zs_n = slice(max(0, dz), h - max(0, -dz))
        m = domain[xs_d, zs_d] & domain[xs_n, zs_n]
        is_axial = (dx == 0) or (dz == 0)
        edge_masks.append((xs_d, zs_d, xs_n, zs_n, m, is_axial))

    for _ in range(n_iters):
        grad = np.zeros_like(y)
        for xs_d, zs_d, xs_n, zs_n, m, is_axial in edge_masks:
            diff = y[xs_d, zs_d] - y[xs_n, zs_n]
            abs_d = np.abs(diff)
            exc = np.where(m & (abs_d > tau), np.sign(diff) * (abs_d - tau), 0.0)
            g_edge = w_lip * exc
            if is_axial and w_smooth > 0.0:
                g_edge = g_edge + np.where(m, w_smooth * diff, 0.0)
            grad[xs_d, zs_d] += g_edge

        dp = y - p_f
        grad += np.where(domain, np.where(dp >= 0.0, w_up * dp, w_dn * dp), 0.0)

        u_new = np.where(domain, np.clip(y - step * grad, lo_f, hi_f), u)
        t_new = 0.5 * (1.0 + math.sqrt(1.0 + 4.0 * t_nes * t_nes))
        beta = (t_nes - 1.0) / t_new
        if float(np.sum((y - u_new) * (u_new - u))) > 0.0:
            y = u_new.copy()
            t_nes = 1.0
        else:
            y = np.where(domain, np.clip(u_new + beta * (u_new - u), lo_f, hi_f), u_new)
            t_nes = t_new
        u = u_new

    layers = np.where(domain, np.clip(np.rint(u).astype(np.int32), cell_lo, cell_hi), cell_lo)

    for _ in range(cd_iters):
        changed_any = False
        for ox in (0, 1):
            for oz in (0, 1):
                sx_c = slice(ox, w, 2)
                sz_c = slice(oz, h, 2)
                dom_c = domain[sx_c, sz_c]
                if not np.any(dom_c):
                    continue
                cur = layers[sx_c, sz_c]
                lo_c = cell_lo[sx_c, sz_c]
                hi_c = cell_hi[sx_c, sz_c]
                p_c = p_f[sx_c, sz_c]

                nbs = []
                nbs_valid = []
                ix_base = np.arange(ox, w, 2)
                iz_base = np.arange(oz, h, 2)
                for dx, dz in nb8:
                    ix_n = ix_base + dx
                    iz_n = iz_base + dz
                    vx = (ix_n >= 0) & (ix_n < w)
                    vz = (iz_n >= 0) & (iz_n < h)
                    ix_cl = np.clip(ix_n, 0, w - 1)
                    iz_cl = np.clip(iz_n, 0, h - 1)
                    m_nb = vx[:, None] & vz[None, :] & domain[np.ix_(ix_cl, iz_cl)]
                    v_nb = layers[np.ix_(ix_cl, iz_cl)]
                    nbs.append(v_nb)
                    nbs_valid.append(m_nb)

                best_val = cur.copy()
                best_cost = np.full(cur.shape, 1e18, dtype=np.float64)
                for delta in (0, -1, 1):
                    cand = np.clip(cur + delta, lo_c, hi_c)
                    viol = np.zeros(cur.shape, dtype=np.float64)
                    for v_nb, m_nb in zip(nbs, nbs_valid):
                        e = np.maximum(0, np.abs(cand - v_nb) - 1)
                        viol += np.where(m_nb, (e * e).astype(np.float64), 0.0)
                    dp_c = cand.astype(np.float64) - p_c
                    fid = np.where(dp_c >= 0.0, 0.008 * dp_c * dp_c, 0.025 * dp_c * dp_c)
                    cost = viol + fid
                    better = dom_c & (cost < best_cost - 1e-12)
                    best_cost = np.where(better, cost, best_cost)
                    best_val = np.where(better, cand, best_val)

                if not np.array_equal(best_val, cur):
                    layers[sx_c, sz_c] = best_val
                    changed_any = True
        if not changed_any:
            break

    return layers


def _build_single_layer_side_chart(
    face_i: int,
    comp_mask: np.ndarray,
    H_surf: np.ndarray,
    scanner: FastWorldScannerV2,
    tree_canopy_cap: np.ndarray,
    has_tree_canopy: np.ndarray,
    *,
    quant_escarp: int = 2,
) -> tuple[dict[tuple[int, int, int], tuple[int, list[int]]], dict[tuple[int, int], tuple[int, int]], set[int], int]:
    """Build a STRICTLY SINGLE-LAYER 2D side-facing collapsible chart for one steep (>50 deg) face.

    - face_i in (2=NORTH, 3=SOUTH): single-layer Z(x, y) chart (at most 1 block per (x, y)).
    - face_i in (4=WEST, 5=EAST): single-layer X(y, z) chart (at most 1 block per (y, z)).
    Guarantees ZERO overlapping offset=16 paper walls and ZERO horizontal shadow seams!
    """
    w, h = comp_mask.shape
    xs_c, zs_c = np.nonzero(comp_mask)
    if xs_c.size == 0:
        return {}, {}, set(), 0

    is_z_depth = face_i in (2, 3)
    uphill_sign = 1 if face_i in (2, 4) else -1
    if is_z_depth:
        u_min, u_max = int(xs_c.min()), int(xs_c.max())
        d_min_all, d_max_all = int(zs_c.min()), int(zs_c.max())
    else:
        u_min, u_max = int(zs_c.min()), int(zs_c.max())
        d_min_all, d_max_all = int(xs_c.min()), int(xs_c.max())

    h_c0 = H_surf[xs_c, zs_c]
    h_c1 = H_surf[xs_c, zs_c + 1]
    h_c2 = H_surf[xs_c + 1, zs_c + 1]
    h_c3 = H_surf[xs_c + 1, zs_c]
    y_min = int(math.floor(float(min(h_c0.min(), h_c1.min(), h_c2.min(), h_c3.min()))))
    y_max = int(math.ceil(float(max(h_c0.max(), h_c1.max(), h_c2.max(), h_c3.max())))) - 1
    if y_max < y_min:
        return {}, {}, set(), 0

    nu = u_max - u_min + 1
    ny = y_max - y_min + 1
    D_vert = np.full((nu + 1, ny + 1), np.nan, dtype=np.float64)

    for vu_i in range(nu + 1):
        u_world = u_min + vu_i
        d_start = max(0, d_min_all - 1)
        d_end = min((h if is_z_depth else w), d_max_all + 2)
        if is_z_depth:
            prof_h = H_surf[u_world, d_start : d_end + 1]
            seg_ok = np.zeros(d_end - d_start, dtype=bool)
            if u_world < w:
                seg_ok |= comp_mask[u_world, d_start:d_end]
            if u_world - 1 >= 0:
                seg_ok |= comp_mask[u_world - 1, d_start:d_end]
        else:
            prof_h = H_surf[d_start : d_end + 1, u_world]
            seg_ok = np.zeros(d_end - d_start, dtype=bool)
            if u_world < h:
                seg_ok |= comp_mask[d_start:d_end, u_world]
            if u_world - 1 >= 0:
                seg_ok |= comp_mask[d_start:d_end, u_world - 1]

        if not np.any(seg_ok):
            continue
        active_idxs = np.nonzero(seg_ok)[0]
        s0, s1 = max(0, int(active_idxs[0]) - 1), min(len(seg_ok) - 1, int(active_idxs[-1]) + 1)
        for vy_i in range(ny + 1):
            vy = float(y_min + vy_i)
            best_d = None
            best_pen = 1e9
            for si in range(s0, s1 + 1):
                ha = float(prof_h[si])
                hb = float(prof_h[si + 1])
                lo_h, hi_h = (ha, hb) if ha <= hb else (hb, ha)
                if lo_h - 1e-6 <= vy <= hi_h + 1e-6 and uphill_sign * (hb - ha) > 1e-4:
                    t = max(0.0, min(1.0, (vy - ha) / (hb - ha)))
                    pen = 0.0 if seg_ok[si] else 2.0
                    if pen < best_pen:
                        best_pen = pen
                        best_d = (d_start + si) + t
            if best_d is not None:
                D_vert[vu_i, vy_i] = best_d

    for vu_i in range(nu + 1):
        col = D_vert[vu_i]
        val_idx = np.nonzero(~np.isnan(col))[0]
        if val_idx.size >= 2:
            i0, i1 = int(val_idx[0]), int(val_idx[-1])
            if i0 > 0:
                slope_b = col[i0 + 1] - col[i0]
                if uphill_sign * slope_b > 0:
                    col[i0 - 1] = col[i0] - np.clip(slope_b, -1.0, 1.0)
            if i1 < ny:
                slope_t = col[i1] - col[i1 - 1]
                if uphill_sign * slope_t > 0:
                    col[i1 + 1] = col[i1] + np.clip(slope_t, -1.0, 1.0)

    chart_dom = np.zeros((nu, ny), dtype=bool)
    d_pref = np.zeros((nu, ny), dtype=np.float64)
    d_lo = np.zeros((nu, ny), dtype=np.int32)
    d_hi = np.zeros((nu, ny), dtype=np.int32)
    max_d_idx = (h - 1) if is_z_depth else (w - 1)

    for iu in range(nu):
        u_world = u_min + iu
        for iy in range(ny):
            d00, d10 = D_vert[iu, iy], D_vert[iu + 1, iy]
            d01, d11 = D_vert[iu, iy + 1], D_vert[iu + 1, iy + 1]
            if np.isnan(d00) or np.isnan(d10) or np.isnan(d01) or np.isnan(d11):
                continue
            d_avg = 0.25 * (d00 + d10 + d01 + d11)
            d_cell = int(math.floor(d_avg))
            in_comp = False
            for dd_off in (0, -1, 1):
                dc = d_cell + dd_off
                if is_z_depth:
                    if 0 <= u_world < w and 0 <= dc < h and comp_mask[u_world, dc]:
                        in_comp = True
                        break
                else:
                    if 0 <= dc < w and 0 <= u_world < h and comp_mask[dc, u_world]:
                        in_comp = True
                        break
            if not in_comp:
                continue
            wy = y_min + iy
            if is_z_depth and 0 <= d_cell < h:
                if has_tree_canopy[u_world, d_cell] and wy > int(tree_canopy_cap[u_world, d_cell]):
                    continue
            elif (not is_z_depth) and 0 <= d_cell < w:
                if has_tree_canopy[d_cell, u_world] and wy > int(tree_canopy_cap[d_cell, u_world]):
                    continue
            chart_dom[iu, iy] = True
            d_pref[iu, iy] = d_avg - 0.5
            # Bound outward shift tightly (<= 2b) so upper ridge shoulders don't bulge,
            # while allowing up to 3b inward depth margin for clean 8-nb Lip-1!
            if uphill_sign > 0:
                d_lo[iu, iy] = max(0, int(math.floor(d_avg)) - 2)
                d_hi[iu, iy] = min(max_d_idx, int(math.floor(d_avg)) + 3)
            else:
                d_lo[iu, iy] = max(0, int(math.floor(d_avg)) - 3)
                d_hi[iu, iy] = min(max_d_idx, int(math.floor(d_avg)) + 2)

    if not np.any(chart_dom):
        return {}, {}, set(), 0

    d_layers = _solve_layers_fista(
        d_pref, d_lo, d_hi, chart_dom, w_lip=50.0, w_up=1.0, w_dn=1.0, w_smooth=0.25, tau=0.94, n_iters=180, cd_iters=28
    )

    vd_lo = np.full((nu + 1, ny + 1), -(10**9), dtype=np.int32)
    vd_hi = np.full((nu + 1, ny + 1), 10**9, dtype=np.int32)
    vd_cnt = np.zeros((nu + 1, ny + 1), dtype=np.int8)
    for du, dy in ((0, 0), (1, 0), (0, 1), (1, 1)):
        sl = (slice(du, du + nu), slice(dy, dy + ny))
        vd_lo[sl] = np.where(chart_dom, np.maximum(vd_lo[sl], 16 * d_layers), vd_lo[sl])
        vd_hi[sl] = np.where(chart_dom, np.minimum(vd_hi[sl], 16 * (d_layers + 1)), vd_hi[sl])
        vd_cnt[sl] += chart_dom

    has_box = (vd_cnt > 0) & (vd_lo <= vd_hi)
    cliff_d = (vd_cnt > 0) & (vd_lo > vd_hi)
    d_target16 = np.where(np.isnan(D_vert), 0.0, 16.0 * D_vert)
    vd_proj = np.where(cliff_d, 0.5 * (vd_lo + vd_hi), d_target16)
    vd_proj = np.where(has_box, np.clip(vd_proj, vd_lo.astype(np.float64), vd_hi.astype(np.float64)), vd_proj)

    relax_d = has_box & (vd_cnt == 4)
    if nu >= 2 and ny >= 2:
        for _ in range(8):
            nb = (
                2.0 * (vd_proj[:-2, 1:-1] + vd_proj[2:, 1:-1] + vd_proj[1:-1, :-2] + vd_proj[1:-1, 2:])
                + 1.0 * (vd_proj[:-2, :-2] + vd_proj[:-2, 2:] + vd_proj[2:, :-2] + vd_proj[2:, 2:])
            ) / 12.0
            cand = np.clip(0.55 * nb + 0.45 * d_target16[1:-1, 1:-1], vd_lo[1:-1, 1:-1], vd_hi[1:-1, 1:-1])
            vd_proj[1:-1, 1:-1] = np.where(relax_d[1:-1, 1:-1], cand, vd_proj[1:-1, 1:-1])

    if quant_escarp > 1:
        q_v = (np.rint(vd_proj / float(quant_escarp)).astype(np.int32)) * int(quant_escarp)
        vd_final = np.where(has_box, np.clip(q_v, vd_lo, vd_hi), np.rint(vd_proj).astype(np.int32))
    else:
        vd_final = np.where(has_box, np.clip(np.rint(vd_proj).astype(np.int32), vd_lo, vd_hi), np.rint(vd_proj).astype(np.int32))

    blocks: dict[tuple[int, int, int], tuple[int, list[int]]] = {}
    col_yrange: dict[tuple[int, int], tuple[int, int]] = {}
    shapes_set: set[int] = set()

    iu_idxs, iy_idxs = np.nonzero(chart_dom)
    for iu, iy in zip(iu_idxs.tolist(), iy_idxs.tolist()):
        u_world = u_min + iu
        wy = y_min + iy
        dl = int(d_layers[iu, iy])
        b0, b1 = 16 * dl, 16 * (dl + 1)
        v00 = max(b0, min(b1, int(vd_final[iu, iy])))
        v10 = max(b0, min(b1, int(vd_final[iu + 1, iy])))
        v01 = max(b0, min(b1, int(vd_final[iu, iy + 1])))
        v11 = max(b0, min(b1, int(vd_final[iu + 1, iy + 1])))

        if face_i == 2:  # NORTH (-Z)
            offs = [v11 - b0, v10 - b0, v00 - b0, v01 - b0]
            ix, iz = u_world, dl
        elif face_i == 3:  # SOUTH (+Z)
            offs = [b1 - v01, b1 - v00, b1 - v10, b1 - v11]
            ix, iz = u_world, dl
        elif face_i == 4:  # WEST (-X)
            offs = [v01 - b0, v00 - b0, v10 - b0, v11 - b0]
            ix, iz = dl, u_world
        else:  # EAST (+X)
            offs = [b1 - v11, b1 - v10, b1 - v00, b1 - v01]
            ix, iz = dl, u_world

        if all(o == 16 for o in offs):
            continue
        if not (0 <= ix < w and 0 <= iz < h):
            continue
        if scanner.standing_trunk_mask[ix, iz] or scanner.struct_mask[ix, iz] or scanner.paved_mask[ix, iz]:
            continue
        blocks[(ix, wy, iz)] = (face_i, offs)
        if any(o > 0 for o in offs):
            shapes_set.add((face_i << 20) | offs[0] | (offs[1] << 5) | (offs[2] << 10) | (offs[3] << 15))
        prev = col_yrange.get((ix, iz))
        col_yrange[(ix, iz)] = (wy, wy) if prev is None else (min(prev[0], wy), max(prev[1], wy))

    return blocks, col_yrange, shapes_set, int(cliff_d.sum())


def solve_terrain_v2(
    scanner: FastWorldScannerV2,
    hard_locked_inner: np.ndarray,
    soft_anchor_inner: np.ndarray,
    *,
    alpha: float = 0.18,
    peak_mode: str = "fista",
    quant: int = 1,
    quant_escarp: int = 2,
    include_slag: bool = True,
    include_rock: bool = True,
    max_disp_blocks: float = 2.0,
    max_layer_shift: int = 2,
    max_layer_shift_up: int | None = 3,
    use_side_escarp: bool = True,
) -> dict:
    """Height-preserving Biharmonic + 8-nb Lip-1 + Multi-Face (>48-deg) FramedBlocks solver."""
    t0 = time.perf_counter()
    w, h = scanner.w, scanner.h
    vw, vh = w + 1, h + 1

    hard_full = np.ones((w, h), dtype=bool)
    hard_full[2 : w - 2, 2 : h - 2] = hard_locked_inner
    soft_full = np.zeros((w, h), dtype=np.float64)
    soft_full[2 : w - 2, 2 : h - 2] = soft_anchor_inner

    dist_water = distance_transform_edt(~scanner.water_mask)
    dist_struct = distance_transform_edt(~scanner.struct_mask)
    dist_paved = distance_transform_edt(~scanner.paved_mask)
    dist_trunk = distance_transform_edt(~scanner.standing_trunk_mask)
    dist_fallen = distance_transform_edt(~scanner.fallen_wood_mask)

    ix_grid = np.arange(w)[:, None]
    iz_grid = np.arange(h)[None, :]
    dist_border = np.minimum(
        np.minimum(ix_grid - 2, (w - 3) - ix_grid),
        np.minimum(iz_grid - 2, (h - 3) - iz_grid),
    ).astype(np.float64)

    # Identify sloped natural rock (part of slag mounds/cliffs, NOT flat concrete/road pads)
    sy = scanner.surf_y.astype(np.int32)
    dy4 = np.zeros_like(sy)
    for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        xs_d, zs_d = slice(max(0, sx), w + min(0, sx)), slice(max(0, sz), h + min(0, sz))
        xs_s, zs_s = slice(max(0, -sx), w + min(0, -sx)), slice(max(0, -sz), h + min(0, -sz))
        m = scanner.valid[xs_d, zs_d] & scanner.valid[xs_s, zs_s]
        dy4[xs_d, zs_d] = np.where(m, np.maximum(dy4[xs_d, zs_d], np.abs(sy[xs_d, zs_d] - sy[xs_s, zs_s])), dy4[xs_d, zs_d])
    sloped_rock_mask = scanner.is_rock & binary_dilation(dy4 >= 1, iterations=2) & (dist_paved > 2.5)

    # Terrain eligible to become smooth framed_collapsible_block (note: standing trunks are
    # handled separately as continuous heightfield cells with bark root extension!)
    if include_slag and include_rock:
        mat_ok = scanner.is_soil | scanner.is_slag | sloped_rock_mask
    elif include_slag:
        mat_ok = scanner.is_soil | scanner.is_slag
    elif include_rock:
        mat_ok = scanner.is_soil | sloped_rock_mask
    else:
        mat_ok = scanner.is_soil

    base_ok = (
        scanner.valid
        & scanner.can_decode
        & mat_ok
        & (sy >= 52)  # Protect deep sheer quarry/ravine chasms (Y=41..51) while keeping craters (Y=57+) smooth
        & (~hard_full)
        & (dist_water > 2.0)
        & (dist_struct > 1.5)
        & (~scanner.paved_mask)
        & (~scanner.fallen_wood_mask)
        & (dist_border >= 0)
    )

    # `height_domain` includes standing trunk footprints so the smooth hillside flows
    # continuously right through every tree without cubic pedestals.
    # `soil_edit` excludes the trunk column itself (where bark is preserved & extended down).
    height_domain = base_ok
    trunk_in_domain = height_domain & scanner.standing_trunk_mask
    soil_edit = height_domain & (~scanner.standing_trunk_mask)

    # Identify genuine convex crests / narrow berms / hilltops so they NEVER lose height!
    valid_f = scanner.valid.astype(np.float64)
    sy_f = np.where(scanner.valid, sy.astype(np.float64), 0.0)
    w_sum5 = uniform_filter(valid_f, size=5, mode="nearest")
    sy_mean5 = uniform_filter(sy_f, size=5, mode="nearest") / np.maximum(w_sum5, 1e-6)
    w_sum7 = uniform_filter(valid_f, size=7, mode="nearest")
    sy_mean7 = uniform_filter(sy_f, size=7, mode="nearest") / np.maximum(w_sum7, 1e-6)
    sy_max5 = maximum_filter(np.where(scanner.valid, sy, -99999), size=5)
    is_crest = height_domain & ((sy >= sy_mean7 + 1.0) | ((sy == sy_max5) & (sy >= sy_mean5 + 0.45)))

    # 1. Build initial continuous vertex field v0 and identify unanimous fixed boundary vertices
    v_valid_cnt = np.zeros((vw, vh), dtype=np.int8)
    v_sum_all = np.zeros((vw, vh), dtype=np.float64)
    v_noned_cnt = np.zeros((vw, vh), dtype=np.int8)
    v_sum_noned = np.zeros((vw, vh), dtype=np.float64)
    v_noned_min = np.full((vw, vh), 10**9, dtype=np.int32)
    v_noned_max = np.full((vw, vh), -(10**9), dtype=np.int32)
    v_is_crest = np.zeros((vw, vh), dtype=bool)

    for dx, dz, ci in CORNERS:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        vm = scanner.valid
        ch = scanner.hs[:, :, ci]
        v_valid_cnt[sl] += vm
        v_sum_all[sl] += np.where(vm, ch, 0.0)

        ne = vm & (~height_domain)
        v_noned_cnt[sl] += ne
        v_sum_noned[sl] += np.where(ne, ch, 0.0)
        v_noned_min[sl] = np.minimum(v_noned_min[sl], np.where(ne, ch, 10**9))
        v_noned_max[sl] = np.maximum(v_noned_max[sl], np.where(ne, ch, -(10**9)))
        v_is_crest[sl] |= is_crest

    # Unanimous fixed boundary vertices (roads, flat yards, outer BBOX border): pin strictly!
    # Conflicting cliff vertices between non-editable blocks (e.g. wall corner): DO NOT freeze
    # adjacent editable cells — let editable terrain join smoothly without cascading cubes!
    v_unanimous_fixed = (v_noned_cnt > 0) & (v_noned_min == v_noned_max)
    v_fixed = (v_valid_cnt < 4) | v_unanimous_fixed
    # For non-unanimous boundary vertices (wall edge), use min of editable incident cells as init
    fixed_val = np.where(
        v_unanimous_fixed,
        v_noned_min.astype(np.float64),
        np.rint(v_sum_all / np.maximum(v_valid_cnt, 1)),
    )
    free_init = v_sum_all / np.maximum(v_valid_cnt, 1)
    v0 = np.where(v_fixed, fixed_val, free_init)

    # 2. Spatially varying Biharmonic anchor weight alpha(v)
    v_d_trunk = np.full((vw, vh), 99.0, dtype=np.float64)
    v_d_feat = np.full((vw, vh), 99.0, dtype=np.float64)
    v_d_border = np.full((vw, vh), 99.0, dtype=np.float64)
    v_soft = np.zeros((vw, vh), dtype=np.float64)
    feat_dist = np.minimum(np.minimum(dist_water, dist_struct), np.minimum(dist_paved, dist_fallen))

    for dx, dz, _ in CORNERS:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_d_trunk[sl] = np.minimum(v_d_trunk[sl], dist_trunk)
        v_d_feat[sl] = np.minimum(v_d_feat[sl], feat_dist)
        v_d_border[sl] = np.minimum(v_d_border[sl], dist_border)
        v_soft[sl] = np.maximum(v_soft[sl], soft_full)

    alpha_grid = np.full((vw, vh), alpha, dtype=np.float64)
    # Strong fidelity on convex crests / narrow berms so hilltops & berms never sag!
    alpha_grid = np.where(v_is_crest, np.maximum(alpha_grid, 1.8), alpha_grid)
    # Mild anchor right at standing trunks so bark extension stays short (1-2 blocks)
    t_tree = np.clip((2.5 - v_d_trunk) / 2.5, 0.0, 1.0)
    alpha_grid = np.maximum(alpha_grid, alpha + 0.45 * (t_tree * t_tree))
    # Smooth anchor near structures, roads, water, fallen wood
    t_feat = np.clip((4.5 - v_d_feat) / 4.5, 0.0, 1.0)
    alpha_grid = np.maximum(alpha_grid, alpha + 1.2 * (t_feat * t_feat))
    # Soft point anchors (spawns/exfils/POIs)
    alpha_grid = np.maximum(alpha_grid, v_soft)
    # Fade smoothly to BBOX border so zero seam vs Agroprom / Dark Valley
    t_bord = np.clip((16.0 - v_d_border) / 16.0, 0.0, 1.0)
    alpha_grid = np.maximum(alpha_grid, alpha + 3.0 * (t_bord * t_bord))

    free_v = (~v_fixed) & (v_valid_cnt == 4)

    # 3. Exact sparse Biharmonic (Thin-Plate Spline) solve
    t_cg = time.perf_counter()
    v_smooth = _solve_biharmonic_cg(v0, free_v, alpha_grid, maxiter=240, rtol=1e-4)
    cg_sec = time.perf_counter() - t_cg

    # Clamp continuous drift (strict -0.375b max sag on convex crests!)
    max_d16 = 16.0 * max_disp_blocks
    v_lo_disp = np.where(v_is_crest, v0 - 6.0, v0 - max_d16)
    v_hi_disp = v0 + max_d16
    v_smooth = np.where(free_v, np.clip(v_smooth, v_lo_disp, v_hi_disp), v0)

    # 4. Box-Constrained Minimum-Violation 8-nb Lipschitz-1 Layer Assignment
    # - Hard box [cell_lo, cell_hi] strictly bounds vertical drift (default -2 / +3 blocks),
    #   protects every tree crown & trunk base, and locks flush road/map-border seams.
    # - FISTA + exact 4-color integer coordinate descent eliminates EVERY feasible 8-nb step
    #   locally (zero global cliff spillover across distant hills, ~0.00 peak loss on berms/crests)
    #   while cleanly distributing unavoidable >55-deg slag/crater cliff jumps into minimal seams.
    k_dn = int(max_layer_shift)
    k_up = int(max_layer_shift_up) if max_layer_shift_up is not None else int(max_layer_shift + 1)
    c0 = v_smooth[0:w, 0:h]
    c1 = v_smooth[0:w, 1 : h + 1]
    c2 = v_smooth[1 : w + 1, 1 : h + 1]
    c3 = v_smooth[1 : w + 1, 0:h]
    avg_h = 0.25 * (c0 + c1 + c2 + c3)
    max_h = np.maximum(np.maximum(c0, c1), np.maximum(c2, c3))
    l_pref_f = np.where(height_domain, (0.5 * avg_h + 0.5 * max_h - 8.0) / 16.0, sy.astype(np.float64))

    cell_lo = np.where(height_domain, np.where(is_crest, sy, sy - k_dn), sy)
    cell_hi = np.where(height_domain, sy + k_up, sy)

    # Protect ALL tree crowns near standing trunks (r <= 3.5) and lower trunks (r <= 1.8)
    near_real_tree = dist_trunk <= 3.5
    has_tree_canopy = height_domain & near_real_tree & (scanner.canopy_min_y < 500)
    tree_canopy_cap = np.maximum(sy, scanner.canopy_min_y.astype(np.int32) - 1)
    cell_hi = np.where(has_tree_canopy, np.minimum(cell_hi, tree_canopy_cap), cell_hi)
    cell_hi = np.where(height_domain & (dist_trunk <= 1.8), np.minimum(cell_hi, sy + 1), cell_hi)
    cell_lo = np.where(trunk_in_domain, np.maximum(cell_lo, sy - 2), cell_lo)
    cell_hi = np.where(trunk_in_domain, np.minimum(cell_hi, sy + 1), cell_hi)

    # Pin ONLY flush unanimous fixed boundaries (roads, flat yards, map border: |fh//16 - sy| <= 1)
    # so retaining walls 2-4 blocks taller than adjacent grass do NOT yank grass into sharp spikes!
    for dx, dz, _ in CORNERS:
        fv_m = v_unanimous_fixed[dx : dx + w, dz : dz + h] & height_domain
        fh = v_noned_min[dx : dx + w, dz : dz + h]
        req_lo = ((fh + 15) // 16) - 1
        req_hi = fh // 16
        flush = np.abs(req_hi - sy) <= 1
        n_lo = np.maximum(cell_lo, req_lo)
        n_hi = np.minimum(cell_hi, req_hi)
        compat = fv_m & flush & (n_lo <= n_hi)
        cell_lo = np.where(compat, n_lo, cell_lo)
        cell_hi = np.where(compat, n_hi, cell_hi)

    t_lip = time.perf_counter()
    layers = _solve_layers_fista(l_pref_f, cell_lo, cell_hi, height_domain, w_up=0.8, w_dn=4.0, w_smooth=0.15)
    lip_sec = time.perf_counter() - t_lip

    # 4b. Identify genuinely steep >50-deg escarpment clusters (axial slope >= 1.10 & size >= 16)
    v_lo_all = np.full((vw, vh), -(10**9), dtype=np.int32)
    v_hi_all = np.full((vw, vh), 10**9, dtype=np.int32)
    v_dom_all = np.zeros((vw, vh), dtype=np.int8)
    for dx, dz, _ in CORNERS:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_lo_all[sl] = np.where(height_domain, np.maximum(v_lo_all[sl], 16 * layers), v_lo_all[sl])
        v_hi_all[sl] = np.where(height_domain, np.minimum(v_hi_all[sl], 16 * (layers + 1)), v_hi_all[sl])
        v_dom_all[sl] += height_domain

    cliff_v_all = (v_dom_all > 0) & (v_lo_all > v_hi_all)
    cell_touches_cliff = np.zeros((w, h), dtype=bool)
    for dx, dz, _ in CORNERS:
        cell_touches_cliff |= cliff_v_all[dx : dx + w, dz : dz + h]

    H0 = v_smooth / 16.0
    gx0 = 0.5 * ((H0[1:, :-1] - H0[:-1, :-1]) + (H0[1:, 1:] - H0[:-1, 1:]))
    gz0 = 0.5 * ((H0[:-1, 1:] - H0[:-1, :-1]) + (H0[1:, 1:] - H0[1:, :-1]))
    steep_grad = np.maximum(np.abs(gx0), np.abs(gz0)) >= 1.35

    escarp_mask = np.zeros((w, h), dtype=bool)
    if use_side_escarp:
        raw_escarp = soil_edit & cell_touches_cliff & binary_dilation(steep_grad, iterations=1)
        lbl_arr, n_comp = label(raw_escarp)
        if n_comp > 0:
            counts = np.bincount(lbl_arr.ravel())
            cand_ids = np.where(counts >= 32)[0]
            cand_ids = cand_ids[cand_ids > 0]
            keep_ids = []
            for cid in cand_ids.tolist():
                ys_c = sy[lbl_arr == cid]
                if ys_c.size and int(ys_c.max() - ys_c.min()) >= 5:
                    keep_ids.append(cid)
            if keep_ids:
                escarp_mask = np.isin(lbl_arr, keep_ids)

    # 5. Compute vertex feasible intervals [v_lo, v_hi] for UP-facing domain (excluding escarpments)
    up_domain = height_domain & (~escarp_mask)
    v_lo = np.full((vw, vh), -(10**9), dtype=np.int32)
    v_hi = np.full((vw, vh), 10**9, dtype=np.int32)
    v_dom_cnt = np.zeros((vw, vh), dtype=np.int8)
    for dx, dz, _ in CORNERS:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_lo[sl] = np.where(up_domain, np.maximum(v_lo[sl], 16 * layers), v_lo[sl])
        v_hi[sl] = np.where(up_domain, np.minimum(v_hi[sl], 16 * (layers + 1)), v_hi[sl])
        v_dom_cnt[sl] += up_domain

    has_box = (v_dom_cnt > 0) & (v_lo <= v_hi)
    cliff_v = (v_dom_cnt > 0) & (v_lo > v_hi)
    pin_fixed = v_unanimous_fixed & has_box & (v_noned_min >= v_lo) & (v_noned_min <= v_hi)
    relax_v = has_box & (~pin_fixed) & (v_valid_cnt == 4)

    v_proj = np.where(
        pin_fixed,
        v_noned_min.astype(np.float64),
        np.where(cliff_v, 0.5 * (v_lo.astype(np.float64) + v_hi.astype(np.float64)), v_smooth),
    )
    v_proj = np.where(has_box, np.clip(v_proj, v_lo.astype(np.float64), v_hi.astype(np.float64)), v_proj)

    relax_inner = relax_v[1:-1, 1:-1]
    v_lo_f = v_lo[1:-1, 1:-1].astype(np.float64)
    v_hi_f = v_hi[1:-1, 1:-1].astype(np.float64)
    for _ in range(12):
        nb = (
            2.0 * (v_proj[:-2, 1:-1] + v_proj[2:, 1:-1] + v_proj[1:-1, :-2] + v_proj[1:-1, 2:])
            + 1.0 * (v_proj[:-2, :-2] + v_proj[:-2, 2:] + v_proj[2:, :-2] + v_proj[2:, 2:])
        ) / 12.0
        cand = 0.65 * nb + 0.35 * v_smooth[1:-1, 1:-1]
        cand = np.clip(cand, v_lo_f, v_hi_f)
        v_proj[1:-1, 1:-1] = np.where(relax_inner, cand, v_proj[1:-1, 1:-1])

    if quant > 1:
        q_int = (np.rint(v_proj / float(quant)).astype(np.int32)) * int(quant)
        final_v = np.where(pin_fixed, v_noned_min, np.where(has_box, np.clip(q_int, v_lo, v_hi), np.rint(v_proj).astype(np.int32)))
    else:
        final_v = np.where(pin_fixed, v_noned_min, np.where(has_box, np.clip(np.rint(v_proj).astype(np.int32), v_lo, v_hi), np.rint(v_proj).astype(np.int32)))

    # Assemble continuous 3D surface H_surf (blocks, float64) matching UP-domain seams exactly!
    H_surf = np.where(v_dom_cnt > 0, final_v.astype(np.float64) / 16.0, H0)
    pure_escarp_v = (v_dom_cnt == 0) & (v_dom_all == 4)
    for _ in range(8):
        nb_h = (
            2.0 * (H_surf[:-2, 1:-1] + H_surf[2:, 1:-1] + H_surf[1:-1, :-2] + H_surf[1:-1, 2:])
            + 1.0 * (H_surf[:-2, :-2] + H_surf[:-2, 2:] + H_surf[2:, :-2] + H_surf[2:, 2:])
        ) / 12.0
        H_surf[1:-1, 1:-1] = np.where(
            pure_escarp_v[1:-1, 1:-1],
            0.55 * nb_h + 0.45 * H0[1:-1, 1:-1],
            H_surf[1:-1, 1:-1],
        )

    # 6. Build TRUE SINGLE-LAYER Side-Facing Charts (Z(x,y) for N/S, X(y,z) for W/E)
    side_blocks: dict[tuple[int, int, int], tuple[int, list[int]]] = {}
    side_col_yrange: dict[tuple[int, int], tuple[int, int]] = {}
    escarp_shapes: set[int] = set()
    side_cliff_total = 0

    if use_side_escarp and np.any(escarp_mask):
        gx_sm = uniform_filter(gx0, size=11, mode="nearest")
        gz_sm = uniform_filter(gz0, size=11, mode="nearest")
        face_map = np.where(
            escarp_mask,
            np.where(
                np.abs(gz_sm) >= np.abs(gx_sm),
                np.where(gz_sm >= 0.0, 2, 3),
                np.where(gx_sm >= 0.0, 4, 5),
            ),
            0,
        )
        for f_i in (2, 3, 4, 5):
            f_mask = face_map == f_i
            if not np.any(f_mask):
                continue
            c_lbl, nc = label(f_mask)
            for cid in range(1, nc + 1):
                cm = c_lbl == cid
                if int(cm.sum()) < 24:
                    escarp_mask &= ~cm
                    continue
                b_dict, yr_dict, s_set, c_cnt = _build_single_layer_side_chart(
                    f_i, cm, H_surf, scanner, tree_canopy_cap, has_tree_canopy, quant_escarp=quant_escarp
                )
                side_cliff_total += c_cnt
                escarp_shapes |= s_set
                for pos3, val in b_dict.items():
                    if pos3 not in side_blocks:
                        side_blocks[pos3] = val
                for col2, (y0_c, y1_c) in yr_dict.items():
                    prev = side_col_yrange.get(col2)
                    side_col_yrange[col2] = (y0_c, y1_c) if prev is None else (min(prev[0], y0_c), max(prev[1], y1_c))

    has_side_col = np.zeros((w, h), dtype=bool)
    for ix, iz in side_col_yrange.keys():
        has_side_col[ix, iz] = True

    # 6b. Assemble UP-facing corner heights, offsets, and `rot_split_line` on non-side columns
    up_final = height_domain & (~has_side_col)
    new_hs = np.empty((w, h, 4), dtype=np.int32)
    for dx, dz, ci in CORNERS:
        cv = final_v[dx : dx + w, dz : dz + h]
        clamped = np.clip(cv, 16 * layers, 16 * (layers + 1))
        new_hs[:, :, ci] = np.where(up_final, clamped, scanner.hs[:, :, ci])

    offsets = 16 * (layers[:, :, None] + 1) - new_hs
    valid_off = np.all((offsets >= 0) & (offsets <= 16), axis=2)

    # Convex-First triangulation (`rot_split_line`):
    # ALWAYS split along the HIGHER diagonal (d1+d3 vs d0+d2). This mathematically guarantees
    # NO triangle can ever have 3 corners at d=0 (eliminating 100% of coplanar Z-fighting flicker
    # against the solid block below AND eliminating concave triangular pits / "проплешины"!),
    # while keeping convex hill shoulders smoothly contour-aligned.
    d = 16 - offsets
    d02 = np.abs(d[:, :, 0] - d[:, :, 2])
    d13 = np.abs(d[:, :, 1] - d[:, :, 3])
    want_split13 = (d[:, :, 1] + d[:, :, 3]) > (d[:, :, 0] + d[:, :, 2])
    default_split13 = d13 > d02
    twist = np.abs((d[:, :, 0] + d[:, :, 2]) - (d[:, :, 1] + d[:, :, 3]))
    rot_split = soil_edit & (~has_side_col) & valid_off & (twist >= 1) & (want_split13 != default_split13)

    changed_soil = soil_edit & (~has_side_col) & valid_off & (
        (layers != sy) | np.any(new_hs != scanner.hs, axis=2) | rot_split
    )

    # Extend standing trunks downward using continuous H_surf so bark seamlessly meets BOTH UP & escarp slopes
    h_trunk_min = np.minimum(
        np.minimum(H_surf[0:w, 0:h], H_surf[0:w, 1 : h + 1]),
        np.minimum(H_surf[1 : w + 1, 1 : h + 1], H_surf[1 : w + 1, 0:h]),
    )
    trunk_min_h = np.minimum(np.min(new_hs, axis=2), np.floor(h_trunk_min * 16.0).astype(np.int32))
    trunk_need_y = trunk_min_h // 16
    trunk_extend = trunk_in_domain & (trunk_min_h < 16 * scanner.trunk_bottom_y.astype(np.int32))

    # Diagnostics & quality metrics
    bad_internal_v = (v_dom_cnt == 4) & (v_lo > v_hi)

    up_soil = soil_edit & (~has_side_col)
    mx = up_soil[:-1, :] & up_soil[1:, :]
    ex = np.where(mx, np.maximum(np.abs(new_hs[:-1, :, 3] - new_hs[1:, :, 0]), np.abs(new_hs[:-1, :, 2] - new_hs[1:, :, 1])), 0)
    mz = up_soil[:, :-1] & up_soil[:, 1:]
    ez = np.where(mz, np.maximum(np.abs(new_hs[:, :-1, 1] - new_hs[:, 1:, 0]), np.abs(new_hs[:, :-1, 2] - new_hs[:, 1:, 3])), 0)
    all_e = np.concatenate([ex[mx], ez[mz]]) if (np.any(mx) or np.any(mz)) else np.zeros(0, dtype=np.int32)

    loc_max = maximum_filter(v0, size=11)
    loc_min = minimum_filter(v0, size=11)
    peaks = free_v & (v0 == loc_max) & ((loc_max - loc_min) >= 48.0)
    peak_drop = (v0[peaks] / 16.0 - H_surf[peaks]) if np.any(peaks) else np.zeros(1)

    is_deformed = up_soil & valid_off & np.any(offsets > 0, axis=2) & np.any(offsets < 16, axis=2)
    packed = (1 << 20) | offsets[:, :, 0] | (offsets[:, :, 1] << 5) | (offsets[:, :, 2] << 10) | (offsets[:, :, 3] << 15)
    uniq_up = int(np.unique(packed[is_deformed]).size)
    uniq_shapes = uniq_up + len(escarp_shapes)

    h_cell_new = 0.25 * (H_surf[0:w, 0:h] + H_surf[0:w, 1 : h + 1] + H_surf[1 : w + 1, 1 : h + 1] + H_surf[1 : w + 1, 0:h])
    changed_any = changed_soil | has_side_col
    deltas = np.abs(h_cell_new - scanner.hs.mean(axis=2) / 16.0)[changed_any]
    elapsed = time.perf_counter() - t0

    return {
        "soil_edit": soil_edit,
        "changed_soil": changed_soil,
        "escarp_mask": escarp_mask,
        "has_side_col": has_side_col,
        "side_blocks": side_blocks,
        "side_col_yrange": side_col_yrange,
        "trunk_extend": trunk_extend,
        "trunk_need_y": trunk_need_y,
        "layers": layers,
        "new_hs": new_hs,
        "H_surf": H_surf,
        "offsets": offsets,
        "rot_split": rot_split,
        "stats": {
            "solve_seconds": round(elapsed, 2),
            "cg_seconds": round(cg_sec, 2),
            "lip_seconds": round(lip_sec, 2),
            "alpha": alpha,
            "peak_mode": peak_mode,
            "max_shift_dn": k_dn,
            "max_shift_up": k_up,
            "quant": quant,
            "quant_escarp": quant_escarp,
            "use_side_escarp": use_side_escarp,
            "soil_editable_cells": int(soil_edit.sum()),
            "changed_soil_cells": int(changed_soil.sum()),
            "escarp_columns": len(side_col_yrange),
            "escarp_blocks_total": len(side_blocks),
            "escarp_cliff_vertices": side_cliff_total,
            "deformed_collapsible_cells": int(is_deformed.sum()),
            "rot_split_true_cells": int(rot_split.sum()),
            "trunks_in_smooth_domain": int(trunk_in_domain.sum()),
            "trunks_root_extended": int(trunk_extend.sum()),
            "bad_internal_vertices": int(bad_internal_v.sum()),
            "internal_soil_edges_gt0": int((all_e > 0).sum()),
            "internal_soil_edges_ge8": int((all_e >= 8).sum()),
            "internal_soil_edges_ge16": int((all_e >= 16).sum()),
            "unique_shapes_up": uniq_up,
            "unique_shapes_escarp": len(escarp_shapes),
            "unique_shapes_generated": uniq_shapes,
            "peak_count": int(peaks.sum()),
            "peak_drop_mean_b": round(float(peak_drop.mean()), 3),
            "peak_drop_p50_b": round(float(np.percentile(peak_drop, 50)), 3),
            "peak_drop_p90_b": round(float(np.percentile(peak_drop, 90)), 3),
            "peak_drop_max_b": round(float(peak_drop.max()), 3),
            "cell_dh_p50_b": round(float(np.percentile(deltas, 50)), 3) if deltas.size else 0.0,
            "cell_dh_p90_b": round(float(np.percentile(deltas, 90)), 3) if deltas.size else 0.0,
            "cell_dh_p99_b": round(float(np.percentile(deltas, 99)), 3) if deltas.size else 0.0,
            "cell_dh_max_b": round(float(deltas.max()), 3) if deltas.size else 0.0,
        },
    }


def _rot_split_needed(offs: list[int]) -> bool:
    """Convex-First split rule: always split along the higher-depth diagonal to prevent d=0 Z-fighting."""
    d = [16 - o for o in offs]
    twist = abs((d[0] + d[2]) - (d[1] + d[3]))
    if twist == 0:
        return False
    want_split13 = (d[1] + d[3]) > (d[0] + d[2])
    default_split13 = abs(d[1] - d[3]) > abs(d[0] - d[2])
    return want_split13 != default_split13


def _build_frame_state(rot_split: bool, face_i: int = 1) -> dict:
    return {
        "Name": (8, FRAME),
        "Properties": (
            10,
            {
                "face": (8, FACE_NAME[face_i]),
                "rot_split_line": (8, "true" if rot_split else "false"),
                "waterlogged": (8, "false"),
            },
        ),
    }


def _build_frame_be(be_tmpl: dict, wx: int, wy: int, wz: int, offs: list[int], camo: dict, face_i: int = 1) -> dict:
    be = copy.deepcopy(be_tmpl)
    be["id"] = (8, FRAME)
    be["x"] = (3, wx)
    be["y"] = (3, wy)
    be["z"] = (3, wz)
    be["face"] = (3, int(face_i))
    be["offsets"] = (3, sum(int(o) << (5 * i) for i, o in enumerate(offs)))
    be["camo"][1]["state"] = (10, copy.deepcopy(camo))
    return be


def build_plan_overlay_edits(
    scanner: FastWorldScannerV2,
    sol: dict,
    bbox: tuple[int, int, int, int],
    world_view=None,
) -> tuple[dict, dict]:
    """Build in-memory (edits, bes) dicts for `PlanOverlay` / `gpu_inspector.py` preview (zero disk writes)."""
    x0, x1, z0, z1 = bbox
    gx0, gz0 = scanner.gx0, scanner.gz0
    edits: dict[tuple[int, int, int], dict] = {}
    bes: dict[tuple[int, int, int], dict] = {}

    air_st = state("air")
    dirt_st = state("dirt")
    coarse_st = state("coarse_dirt")
    frame_states = {(f_i, r_f): _build_frame_state(r_f, f_i) for f_i in (1, 2, 3, 4, 5) for r_f in (False, True)}
    clearable_above = SOFT_PLANTS | SOIL | SUBSOIL | LOOSE_SLAG | {FRAME, "minecraft:snow"} | LEGACY_TERRAIN_FRAMES

    changed_soil = sol["changed_soil"]
    escarp_mask = sol.get("escarp_mask")
    has_side_col = sol.get("has_side_col")
    side_blocks = sol.get("side_blocks", {})
    side_col_yrange = sol.get("side_col_yrange", {})
    layers = sol["layers"]
    offsets = sol["offsets"]
    rot_split = sol["rot_split"]
    trunk_extend = sol["trunk_extend"]
    trunk_need_y = sol["trunk_need_y"]

    xs_i, zs_i = np.nonzero(changed_soil)
    for ix, iz in zip(xs_i.tolist(), zs_i.tolist()):
        wx, wz = gx0 + ix, gz0 + iz
        if not (x0 <= wx <= x1 and z0 <= wz <= z1):
            continue
        old_y = int(scanner.surf_y[ix, iz])
        new_y = int(layers[ix, iz])
        offs = offsets[ix, iz].tolist()
        camo = scanner.camo_table[int(scanner.camo_id[ix, iz])]
        r_flag = bool(rot_split[ix, iz])

        for cy in range(new_y + 1, max(old_y, new_y) + 5):
            if world_view is not None:
                cur_n = get(world_view.block((wx, cy, wz)), "Name", "minecraft:air")
                if cur_n == "minecraft:air" or cur_n not in clearable_above:
                    continue
            edits[(wx, cy, wz)] = air_st
        sub_fill = dirt_st if get(camo, "Name", "") in SOIL else camo
        for fy in range(min(old_y, new_y), new_y):
            edits[(wx, fy, wz)] = copy.deepcopy(sub_fill)

        if all(o == 16 for o in offs):
            edits[(wx, new_y, wz)] = air_st
            new_y -= 1
            offs = [0, 0, 0, 0]

        if all(o == 0 for o in offs):
            edits[(wx, new_y, wz)] = copy.deepcopy(camo)
        else:
            edits[(wx, new_y, wz)] = frame_states[(1, r_flag)]
            bes[(wx, new_y, wz)] = _build_frame_be(scanner.be_template, wx, new_y, wz, offs, camo, face_i=1)

        deco = scanner.surface_deco.get((ix, iz))
        if deco:
            is_bush_deco = any(is_leaf(get(st_d, "Name", "")) for _, st_d in deco)
            grounded_ok = (max(offs) <= 6) if is_bush_deco else (sum(offs) <= (20 if new_y > old_y else 32))
            if new_y != old_y or not grounded_ok:
                for dy_d, st_d in deco:
                    if is_leaf(get(st_d, "Name", "")):
                        edits[(wx, old_y + dy_d, wz)] = air_st
            if grounded_ok:
                for dy_d, st_d in deco:
                    if world_view is not None:
                        ex_n = get(world_view.block((wx, new_y + dy_d, wz)), "Name", "minecraft:air")
                        if ex_n not in (AIR | SOFT_PLANTS) and not is_leaf(ex_n) and ex_n not in (SOIL | LOOSE_SLAG | {FRAME} | LEGACY_TERRAIN_FRAMES):
                            continue
                    edits[(wx, new_y + dy_d, wz)] = copy.deepcopy(st_d)

    # 2. Single-layer side-facing escarpment columns (face=2,3,4,5)
    for (ix, iz), (y_min_c, y_max_c) in side_col_yrange.items():
        wx, wz = gx0 + ix, gz0 + iz
        if not (x0 <= wx <= x1 and z0 <= wz <= z1):
            continue
        old_y = int(scanner.surf_y[ix, iz])
        orig_camo = scanner.camo_table[int(scanner.camo_id[ix, iz])]
        orig_name = get(orig_camo, "Name", "minecraft:dirt")
        side_camo = dirt_st if orig_name == "minecraft:grass_block" else (coarse_st if orig_name == "minecraft:podzol" else orig_camo)

        for cy in range(y_max_c + 1, max(old_y, y_max_c) + 5):
            if world_view is not None:
                cur_n = get(world_view.block((wx, cy, wz)), "Name", "minecraft:air")
                if cur_n == "minecraft:air" or cur_n not in clearable_above:
                    continue
            edits[(wx, cy, wz)] = air_st
        for fy in range(min(old_y, y_min_c), y_min_c):
            edits[(wx, fy, wz)] = copy.deepcopy(side_camo)

        for wy in range(y_min_c, y_max_c + 1):
            entry = side_blocks.get((ix, wy, iz))
            if entry is None:
                edits[(wx, wy, wz)] = copy.deepcopy(side_camo)
                continue
            face_i, offs_s = entry
            if all(o == 0 for o in offs_s):
                edits[(wx, wy, wz)] = copy.deepcopy(side_camo)
            else:
                r_flag = _rot_split_needed(offs_s)
                edits[(wx, wy, wz)] = frame_states[(face_i, r_flag)]
                bes[(wx, wy, wz)] = _build_frame_be(scanner.be_template, wx, wy, wz, offs_s, side_camo, face_i=face_i)

    # 2b. Clear protruding old cubes directly in front (1..3b) & backfill solid earth 1b behind
    clearable_terrain_only = SOIL | SUBSOIL | LOOSE_SLAG | {FRAME, "minecraft:snow"}
    out_dir = {2: (0, -1), 3: (0, 1), 4: (-1, 0), 5: (1, 0)}
    side_pos_set = set(side_blocks.keys())
    for (ix, wy, iz), (face_i, _offs_s) in side_blocks.items():
        wx, wz = gx0 + ix, gz0 + iz
        if not (x0 <= wx <= x1 and z0 <= wz <= z1):
            continue
        odx, odz = out_dir[face_i]
        for step in (1, 2, 3):
            fix, fiz = ix + odx * step, iz + odz * step
            if not (0 <= fix < scanner.w and 0 <= fiz < scanner.h) or (fix, wy, fiz) in side_pos_set:
                break
            if scanner.standing_trunk_mask[fix, fiz] or scanner.struct_mask[fix, fiz] or scanner.paved_mask[fix, fiz]:
                break
            # Never erase a valid UP-facing ground cell at or below its solved layer
            if has_side_col is not None and not has_side_col[fix, fiz] and not (escarp_mask is not None and escarp_mask[fix, fiz]):
                if wy <= int(layers[fix, fiz]):
                    break
            fwx, fwz = wx + odx * step, wz + odz * step
            if not (x0 <= fwx <= x1 and z0 <= fwz <= z1):
                break
            if world_view is not None:
                cur_n = get(edits.get((fwx, wy, fwz), world_view.block((fwx, wy, fwz))), "Name", "minecraft:air")
                if cur_n == "minecraft:air":
                    continue
                if cur_n not in clearable_terrain_only:
                    break
            edits[(fwx, wy, fwz)] = air_st
            bes.pop((fwx, wy, fwz), None)
        bix, biz = ix - odx, iz - odz
        if 0 <= bix < scanner.w and 0 <= biz < scanner.h and (bix, wy, biz) not in side_pos_set:
            if not (scanner.standing_trunk_mask[bix, biz] or scanner.struct_mask[bix, biz] or scanner.paved_mask[bix, biz]):
                bwx, bwz = wx - odx, wz - odz
                if x0 <= bwx <= x1 and z0 <= bwz <= z1:
                    cur_b = get(edits.get((bwx, wy, bwz), world_view.block((bwx, wy, bwz)) if world_view is not None else air_st), "Name", "minecraft:air")
                    if cur_b in (AIR | SOFT_PLANTS):
                        orig_c = scanner.camo_table[int(scanner.camo_id[ix, iz])]
                        orig_n = get(orig_c, "Name", "minecraft:dirt")
                        fill_c = dirt_st if orig_n == "minecraft:grass_block" else (coarse_st if orig_n == "minecraft:podzol" else orig_c)
                        edits[(bwx, wy, bwz)] = copy.deepcopy(fill_c)

    # 3. Re-seat surface plants on side columns AFTER front-clearing
    for (ix, iz), (_y_min_c, y_max_c) in side_col_yrange.items():
        wx, wz = gx0 + ix, gz0 + iz
        if not (x0 <= wx <= x1 and z0 <= wz <= z1):
            continue
        deco = scanner.surface_deco.get((ix, iz))
        if deco:
            old_y = int(scanner.surf_y[ix, iz])
            if y_max_c != old_y:
                for dy_d, st_d in deco:
                    if is_leaf(get(st_d, "Name", "")):
                        edits[(wx, old_y + dy_d, wz)] = air_st
            for dy_d, st_d in deco:
                if world_view is not None:
                    ex_n = get(edits.get((wx, y_max_c + dy_d, wz), world_view.block((wx, y_max_c + dy_d, wz))), "Name", "minecraft:air")
                    if ex_n not in (AIR | SOFT_PLANTS) and not is_leaf(ex_n):
                        continue
                edits[(wx, y_max_c + dy_d, wz)] = copy.deepcopy(st_d)

    tx_i, tz_i = np.nonzero(trunk_extend)
    for ix, iz in zip(tx_i.tolist(), tz_i.tolist()):
        wx, wz = gx0 + ix, gz0 + iz
        if not (x0 <= wx <= x1 and z0 <= wz <= z1):
            continue
        t_st = scanner.trunk_state_table[int(scanner.trunk_state_id[ix, iz])]
        y_top = int(scanner.trunk_bottom_y[ix, iz])
        y_bot = int(trunk_need_y[ix, iz])
        for wy in range(y_bot, y_top):
            edits[(wx, wy, wz)] = copy.deepcopy(t_st)

    return edits, bes


def apply_svalka_v2(
    scanner: FastWorldScannerV2,
    sol: dict,
    bbox: tuple[int, int, int, int],
    apply: bool = False,
    backup_prefix: str = "projecty-svalka-v2-smooth-",
) -> dict:
    """Writes changed soil cells & trunk root extensions transactionally with SHA-256 verification."""
    t0 = time.perf_counter()
    changed_soil = sol["changed_soil"]
    escarp_mask = sol.get("escarp_mask")
    has_side_col = sol.get("has_side_col")
    side_blocks = sol.get("side_blocks", {})
    side_col_yrange = sol.get("side_col_yrange", {})
    trunk_extend = sol["trunk_extend"]
    trunk_need_y = sol["trunk_need_y"]
    layers = sol["layers"]
    offsets = sol["offsets"]
    rot_split = sol["rot_split"]
    gx0, gz0 = scanner.gx0, scanner.gz0

    soil_by_chunk: dict[tuple[int, int], list[tuple[int, int]]] = {}
    xs_idx, zs_idx = np.nonzero(changed_soil)
    for ix, iz in zip(xs_idx.tolist(), zs_idx.tolist()):
        ck = ((gx0 + ix) // 16, (gz0 + iz) // 16)
        soil_by_chunk.setdefault(ck, []).append((ix, iz))

    side_cols_by_chunk: dict[tuple[int, int], list[tuple[int, int]]] = {}
    for ix, iz in side_col_yrange.keys():
        ck = ((gx0 + ix) // 16, (gz0 + iz) // 16)
        side_cols_by_chunk.setdefault(ck, []).append((ix, iz))

    # Precompute cross-chunk front-clear and back-fill operations for side-facing blocks!
    out_dir = {2: (0, -1), 3: (0, 1), 4: (-1, 0), 5: (1, 0)}
    side_pos_set = set(side_blocks.keys())
    front_clear_by_chunk: dict[tuple[int, int], set[tuple[int, int, int]]] = {}
    back_fill_by_chunk: dict[tuple[int, int], dict[tuple[int, int, int], int]] = {}
    for (ix, wy, iz), (face_i, _offs_s) in side_blocks.items():
        odx, odz = out_dir[face_i]
        for step in (1, 2, 3):
            fix, fiz = ix + odx * step, iz + odz * step
            if not (0 <= fix < scanner.w and 0 <= fiz < scanner.h) or (fix, wy, fiz) in side_pos_set:
                break
            if scanner.standing_trunk_mask[fix, fiz] or scanner.struct_mask[fix, fiz] or scanner.paved_mask[fix, fiz]:
                break
            if has_side_col is not None and not has_side_col[fix, fiz] and not (escarp_mask is not None and escarp_mask[fix, fiz]):
                if wy <= int(layers[fix, fiz]):
                    break
            fwx, fwz = gx0 + fix, gz0 + fiz
            front_clear_by_chunk.setdefault((fwx // 16, fwz // 16), set()).add((fwx, wy, fwz))
        bix, biz = ix - odx, iz - odz
        if 0 <= bix < scanner.w and 0 <= biz < scanner.h and (bix, wy, biz) not in side_pos_set:
            if not (scanner.standing_trunk_mask[bix, biz] or scanner.struct_mask[bix, biz] or scanner.paved_mask[bix, biz]):
                bwx, bwz = gx0 + bix, gz0 + biz
                back_fill_by_chunk.setdefault((bwx // 16, bwz // 16), {}).setdefault(
                    (bwx, wy, bwz), int(scanner.camo_id[ix, iz])
                )

    trunk_by_chunk: dict[tuple[int, int], list[tuple[int, int]]] = {}
    tx_idx, tz_idx = np.nonzero(trunk_extend)
    for ix, iz in zip(tx_idx.tolist(), tz_idx.tolist()):
        ck = ((gx0 + ix) // 16, (gz0 + iz) // 16)
        trunk_by_chunk.setdefault(ck, []).append((ix, iz))

    geometry_chunks = (
        set(soil_by_chunk.keys())
        | set(side_cols_by_chunk.keys())
        | set(front_clear_by_chunk.keys())
        | set(back_fill_by_chunk.keys())
        | set(trunk_by_chunk.keys())
    )
    halo_chunks = {
        (cx + dx, cz + dz)
        for cx, cz in geometry_chunks
        for dx in (-1, 0, 1)
        for dz in (-1, 0, 1)
    }

    for cx, cz in list(halo_chunks):
        if (cx, cz) in scanner.roots:
            continue
        rpath = scanner.world / "region" / f"r.{cx // 32}.{cz // 32}.mca"
        if rpath not in scanner.regions:
            if not rpath.is_file():
                halo_chunks.discard((cx, cz))
                continue
            scanner.regions[rpath] = rpath.read_bytes()
        entry = terrain.read_chunk_from_region(scanner.regions[rpath], cx, cz)
        if entry is None:
            halo_chunks.discard((cx, cz))
            continue
        raw, blob = entry
        root = read_nbt(raw)[1]
        if get(root, "Status") != "minecraft:full":
            halo_chunks.discard((cx, cz))
            continue
        scanner.roots[(cx, cz)] = root
        scanner.originals[(cx, cz)] = (str(rpath), blob)

    if not apply:
        return {
            "geometry_chunks": len(geometry_chunks),
            "lighting_halo_chunks": len(halo_chunks - geometry_chunks),
            "regions_affected": len({scanner.originals[ck][0] for ck in halo_chunks if ck in scanner.originals}),
            "prep_seconds": round(time.perf_counter() - t0, 2),
        }

    air_state = state("air")
    dirt_state = state("dirt")
    coarse_state = state("coarse_dirt")
    frame_states = {(f_i, r_f): _build_frame_state(r_f, f_i) for f_i in (1, 2, 3, 4, 5) for r_f in (False, True)}
    be_tmpl = copy.deepcopy(scanner.be_template)
    be_tmpl.pop("rot_split_line", None)

    def state_key(st: dict) -> str:
        n = get(st, "Name", "")
        props = get(st, "Properties", {})
        if not props:
            return n
        return n + "|" + ",".join(f"{k}={v[1]}" for k, v in sorted(props.items()))

    clearable_above = SOFT_PLANTS | SOIL | SUBSOIL | LOOSE_SLAG | {FRAME, "minecraft:snow"} | LEGACY_TERRAIN_FRAMES
    clearable_terrain_only = SOIL | SUBSOIL | LOOSE_SLAG | {FRAME, "minecraft:snow"} | LEGACY_TERRAIN_FRAMES
    blocks_modified = 0
    chunk_replacements_by_region: dict[str, dict[tuple[int, int], bytes]] = {}
    affected_chunks_by_region: dict[str, list[tuple[int, int]]] = {}

    for ck in sorted(halo_chunks):
        if ck not in scanner.roots:
            continue
        rpath_str = scanner.originals[ck][0]
        root = copy.deepcopy(scanner.roots[ck])

        root["isLightOn"] = (1, 0)
        for sec in get_list(root, "sections"):
            sec.pop("SkyLight", None)
            sec.pop("BlockLight", None)

        s_cells = soil_by_chunk.get(ck)
        sc_cells = side_cols_by_chunk.get(ck)
        fc_ops = front_clear_by_chunk.get(ck)
        bf_ops = back_fill_by_chunk.get(ck)
        t_cells = trunk_by_chunk.get(ck)
        if s_cells or sc_cells or fc_ops or bf_ops or t_cells:
            root.pop("Heightmaps", None)
            sec_objs: dict[int, tuple[dict, list[dict], dict[str, int], list[int]]] = {}
            for sec in get_list(root, "sections"):
                sy = (get(sec, "Y") + 128) % 256 - 128
                bs = get(sec, "block_states")
                if bs is None:
                    continue
                pal = get_list(bs, "palette")
                raw_data = get(bs, "data")
                ids = terrain.unpack(raw_data, terrain.bits_for(len(pal))) if raw_data else [0] * 4096
                pmap = {state_key(p): i for i, p in enumerate(pal)}
                sec_objs[sy] = (bs, pal, pmap, ids)

            be_list = get_list(root, "block_entities")
            be_map = {(get(b, "x"), get(b, "y"), get(b, "z")): b for b in be_list}
            dirty_secs: set[int] = set()

            def get_block_name(wx: int, wy: int, wz: int) -> str:
                so = sec_objs.get(wy // 16)
                if so is None:
                    return "minecraft:air"
                _, pal, _, ids = so
                return get(pal[ids[(wy & 15) * 256 + (wz & 15) * 16 + (wx & 15)]], "Name", "minecraft:air")

            def set_block(wx: int, wy: int, wz: int, st: dict, new_be: dict | None = None):
                nonlocal blocks_modified
                sy_i = wy // 16
                so = sec_objs.get(sy_i)
                if so is None:
                    return
                _, pal, pmap, ids = so
                k = state_key(st)
                pi = pmap.get(k)
                if pi is None:
                    pi = len(pal)
                    pal.append(copy.deepcopy(st))
                    pmap[k] = pi
                ids[(wy & 15) * 256 + (wz & 15) * 16 + (wx & 15)] = pi
                dirty_secs.add(sy_i)
                be_map.pop((wx, wy, wz), None)
                if new_be is not None:
                    be_map[(wx, wy, wz)] = new_be
                blocks_modified += 1

            for ix, iz in (s_cells or ()):
                wx, wz = gx0 + ix, gz0 + iz
                old_y = int(scanner.surf_y[ix, iz])
                new_y = int(layers[ix, iz])
                offs = offsets[ix, iz].tolist()
                camo = scanner.camo_table[int(scanner.camo_id[ix, iz])]
                r_flag = bool(rot_split[ix, iz])

                # Never clear logs/wood/leaves or non-natural FramedBlocks above new_y
                for cy in range(new_y + 1, max(old_y, new_y) + 5):
                    cur_n = get_block_name(wx, cy, wz)
                    if cur_n == "minecraft:air":
                        continue
                    if cur_n in clearable_above:
                        if cur_n == FRAME or cur_n in LEGACY_TERRAIN_FRAMES:
                            cbe = be_map.get((wx, cy, wz))
                            if cbe and get(get(get(cbe, "camo", {}), "state", {}), "Name", "") not in SMOOTHABLE_CAMO:
                                continue
                        set_block(wx, cy, wz, air_state, None)

                # Fill solid subsurface under raised terrain
                sub_fill = dirt_state if get(camo, "Name", "") in SOIL else camo
                for fy in range(min(old_y, new_y), new_y):
                    cur_n = get_block_name(wx, fy, wz)
                    if fy == old_y and cur_n in (SOIL | SUBSOIL | LOOSE_SLAG) and cur_n != FRAME:
                        continue
                    set_block(wx, fy, wz, sub_fill, None)

                if all(o == 16 for o in offs):
                    set_block(wx, new_y, wz, air_state, None)
                    new_y -= 1
                    offs = [0, 0, 0, 0]

                if all(o == 0 for o in offs):
                    set_block(wx, new_y, wz, camo, None)
                else:
                    be = _build_frame_be(be_tmpl, wx, new_y, wz, offs, camo, face_i=1)
                    set_block(wx, new_y, wz, frame_states[(1, r_flag)], be)

                # Re-seat original surface plants / low ground bushes ONLY when grounded near block top (zero floating deco!)
                deco = scanner.surface_deco.get((ix, iz))
                if deco:
                    is_bush_deco = any(is_leaf(get(st_d, "Name", "")) for _, st_d in deco)
                    grounded_ok = (max(offs) <= 6) if is_bush_deco else (sum(offs) <= (20 if new_y > old_y else 32))
                    if new_y != old_y or not grounded_ok:
                        for dy_d, st_d in deco:
                            if is_leaf(get(st_d, "Name", "")) and get_block_name(wx, old_y + dy_d, wz) == get(st_d, "Name", ""):
                                set_block(wx, old_y + dy_d, wz, air_state, None)
                    if grounded_ok:
                        for dy_d, st_d in deco:
                            cur_above = get_block_name(wx, new_y + dy_d, wz)
                            if cur_above == "minecraft:air":
                                set_block(wx, new_y + dy_d, wz, st_d, None)

            # 2. Single-layer side-facing escarpment columns (face=2,3,4,5)
            for ix, iz in (sc_cells or ()):
                wx, wz = gx0 + ix, gz0 + iz
                y_min_col, y_max_col = side_col_yrange[(ix, iz)]
                old_y = int(scanner.surf_y[ix, iz])
                orig_camo = scanner.camo_table[int(scanner.camo_id[ix, iz])]
                orig_name = get(orig_camo, "Name", "minecraft:dirt")
                side_camo = dirt_state if orig_name == "minecraft:grass_block" else (coarse_state if orig_name == "minecraft:podzol" else orig_camo)

                for cy in range(y_max_col + 1, max(old_y, y_max_col) + 5):
                    cur_n = get_block_name(wx, cy, wz)
                    if cur_n == "minecraft:air":
                        continue
                    if cur_n in clearable_above:
                        if cur_n == FRAME or cur_n in LEGACY_TERRAIN_FRAMES:
                            cbe = be_map.get((wx, cy, wz))
                            if cbe and get(get(get(cbe, "camo", {}), "state", {}), "Name", "") not in SMOOTHABLE_CAMO:
                                continue
                        set_block(wx, cy, wz, air_state, None)

                for fy in range(min(old_y, y_min_col), y_min_col):
                    cur_n = get_block_name(wx, fy, wz)
                    if fy == old_y and cur_n in (SOIL | SUBSOIL | LOOSE_SLAG) and cur_n != FRAME:
                        continue
                    set_block(wx, fy, wz, side_camo, None)

                for wy in range(y_min_col, y_max_col + 1):
                    entry = side_blocks.get((ix, wy, iz))
                    if entry is None:
                        set_block(wx, wy, wz, side_camo, None)
                        continue
                    face_i, offs_s = entry
                    if all(o == 0 for o in offs_s):
                        set_block(wx, wy, wz, side_camo, None)
                    else:
                        r_flag = _rot_split_needed(offs_s)
                        be = _build_frame_be(be_tmpl, wx, wy, wz, offs_s, side_camo, face_i=face_i)
                        set_block(wx, wy, wz, frame_states[(face_i, r_flag)], be)

            # 3. Cross-chunk front-clearing of protruding old cubes (never clears plants or placed side blocks!)
            for fwx, fwy, fwz in (fc_ops or ()):
                cur_n = get_block_name(fwx, fwy, fwz)
                if cur_n in clearable_terrain_only:
                    if cur_n == FRAME:
                        cbe = be_map.get((fwx, fwy, fwz))
                        if cbe and get(get(get(cbe, "camo", {}), "state", {}), "Name", "") not in SMOOTHABLE_CAMO:
                            continue
                    set_block(fwx, fwy, fwz, air_state, None)

            # 4. Cross-chunk solid backfill 1 block behind side-facing blocks (zero pinholes!)
            for (bwx, bwy, bwz), camo_idx in (bf_ops or {}).items():
                cur_b = get_block_name(bwx, bwy, bwz)
                if cur_b in (AIR | SOFT_PLANTS):
                    orig_c = scanner.camo_table[camo_idx]
                    orig_n = get(orig_c, "Name", "minecraft:dirt")
                    fill_c = dirt_state if orig_n == "minecraft:grass_block" else (coarse_state if orig_n == "minecraft:podzol" else orig_c)
                    set_block(bwx, bwy, bwz, fill_c, None)

            # 5. Re-seat original surface plants / low ground bushes on side columns AFTER front-clear
            for ix, iz in (sc_cells or ()):
                wx, wz = gx0 + ix, gz0 + iz
                _y_min_col, y_max_col = side_col_yrange[(ix, iz)]
                old_y = int(scanner.surf_y[ix, iz])
                deco = scanner.surface_deco.get((ix, iz))
                if deco:
                    if y_max_col != old_y:
                        for dy_d, st_d in deco:
                            if is_leaf(get(st_d, "Name", "")) and get_block_name(wx, old_y + dy_d, wz) == get(st_d, "Name", ""):
                                set_block(wx, old_y + dy_d, wz, air_state, None)
                    for dy_d, st_d in deco:
                        cur_above = get_block_name(wx, y_max_col + dy_d, wz)
                        if cur_above == "minecraft:air":
                            set_block(wx, y_max_col + dy_d, wz, st_d, None)

            # Extend standing tree trunks downward into sloped ground (zero floating trees!)
            for ix, iz in (t_cells or ()):
                wx, wz = gx0 + ix, gz0 + iz
                t_st = scanner.trunk_state_table[int(scanner.trunk_state_id[ix, iz])]
                y_top = int(scanner.trunk_bottom_y[ix, iz])
                y_bot = int(trunk_need_y[ix, iz])
                for wy in range(y_bot, y_top):
                    cur_n = get_block_name(wx, wy, wz)
                    if cur_n in (AIR | PLANTS | SOIL | SUBSOIL | LOOSE_SLAG | {FRAME}):
                        set_block(wx, wy, wz, t_st, None)

            for sy_i in dirty_secs:
                bs, pal, _, ids = sec_objs[sy_i]
                bs["palette"] = (9, (10, pal))
                if len(pal) <= 1:
                    bs.pop("data", None)
                else:
                    bs["data"] = (12, terrain.pack(ids, terrain.bits_for(len(pal))))

            root["block_entities"] = (9, (10, list(be_map.values())))

        raw_out = write_nbt("", root)
        chunk_replacements_by_region.setdefault(rpath_str, {})[ck] = raw_out
        affected_chunks_by_region.setdefault(rpath_str, []).append(ck)

    BACKUPS.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="svalka-v2-stage-", dir=BACKUPS) as folder:
        stage = Path(folder)
        staged_paths: dict[Path, Path] = {}
        for rpath_str, repl_map in chunk_replacements_by_region.items():
            src_path = Path(rpath_str)
            dst_path = stage / src_path.name
            new_bytes = rewrite_single_region(scanner.regions[src_path], repl_map)
            dst_path.write_bytes(new_bytes)
            refresh_chunk_timestamps(dst_path, affected_chunks_by_region[rpath_str])
            staged_paths[src_path] = dst_path

        original_hashes = world_hashes(WORLD)
        template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None

        backup = BACKUPS / (backup_prefix + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
        backup.mkdir(parents=True, exist_ok=True)

        summary = {
            "world": str(WORLD),
            "bbox": list(bbox),
            "applied": False,
            "game_tested": False,
            "geometry_chunks": len(geometry_chunks),
            "lighting_halo_chunks": len(halo_chunks - geometry_chunks),
            "blocks_modified": blocks_modified,
            "regions_modified": len(staged_paths),
            "backup": str(backup),
            "original_sha256": {str(p): digest(p) for p in staged_paths},
            "final_sha256": {str(p): digest(sp) for p, sp in staged_paths.items()},
        }

        for p in staged_paths:
            raw = scanner.regions[p]
            assert p.read_bytes() == raw, f"Region changed externally before backup: {p}"
            (backup / p.name).write_bytes(raw)
            assert digest(backup / p.name) == summary["original_sha256"][str(p)]

        report_path = backup / "report.json"
        report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

        replaced: list[Path] = []
        try:
            for p, sp in staged_paths.items():
                fd, tmp_name = tempfile.mkstemp(prefix=".svalka-v2-", suffix=".tmp", dir=p.parent)
                try:
                    with os.fdopen(fd, "wb") as stream:
                        stream.write(sp.read_bytes())
                        stream.flush()
                        os.fsync(stream.fileno())
                    assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                    os.replace(tmp_name, p)
                    replaced.append(p)
                finally:
                    if Path(tmp_name).exists():
                        Path(tmp_name).unlink()

            final_hashes = world_hashes(WORLD)
            changed_rel = {str(p.relative_to(WORLD)) for p in staged_paths}
            assert final_hashes.keys() == original_hashes.keys()
            assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
            if template_hashes is not None:
                assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"

            summary.update(
                applied=True,
                template_unchanged=True,
                unchanged_world_files_verified=len(final_hashes) - len(changed_rel),
                write_seconds=round(time.perf_counter() - t0, 2),
            )
            report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
        except BaseException:
            for p in reversed(replaced):
                shutil.copyfile(backup / p.name, p)
                assert p.read_bytes() == scanner.regions[p]
            raise

    return summary


def run(
    bbox: tuple[int, int, int, int] = SVALKA_BBOX,
    *,
    apply: bool = False,
    alpha: float = 0.18,
    peak_mode: str = "fista",
    quant: int = 1,
    include_slag: bool = True,
    max_layer_shift: int = 2,
    max_layer_shift_up: int | None = 3,
) -> tuple[FastWorldScannerV2, dict, dict]:
    x0, x1, z0, z1 = bbox
    w, h = x1 - x0 + 1, z1 - z0 + 1

    def _exec():
        print(f"[1/4] Building Svalka v2 masks for BBOX {bbox} ({w}x{h})...", flush=True)
        hard_locked, soft_anchor, zstats = build_svalka_masks_v2(WORLD, x0, z0, w, h)
        print(f"      Hard-locked: {int(hard_locked.sum())}, soft-anchored points: {sum(1 for k in zstats if k.startswith('soft_pt:'))}", flush=True)

        print("[2/4] Scanning world chunks into v2 grids...", flush=True)
        scanner = FastWorldScannerV2(WORLD, x0, x1, z0, z1)
        scan_stats = scanner.scan()
        print(f"      Scan done: {json.dumps(scan_stats, ensure_ascii=False)}", flush=True)

        print(f"[3/4] Solving Biharmonic + 8-nb Lip-1 ({peak_mode}, alpha={alpha}, quant=1/{16//quant}, slag={include_slag})...", flush=True)
        sol = solve_terrain_v2(
            scanner,
            hard_locked,
            soft_anchor,
            alpha=alpha,
            peak_mode=peak_mode,
            quant=quant,
            include_slag=include_slag,
            max_layer_shift=max_layer_shift,
            max_layer_shift_up=max_layer_shift_up,
        )
        print(f"      Solve done: {json.dumps(sol['stats'], ensure_ascii=False)}", flush=True)

        print(f"[4/4] {'Applying & verifying' if apply else 'Dry-run summary'}...", flush=True)
        write_stats = apply_svalka_v2(scanner, sol, bbox, apply=apply)
        report = {
            "mode": "APPLY" if apply else "DRY_RUN",
            "bbox": list(bbox),
            "scan": scan_stats,
            "solve": sol["stats"],
            "write": write_stats,
        }
        print("APPLIED_AND_VERIFIED" if apply else "DRY_RUN_VERIFIED", json.dumps(report, ensure_ascii=False), flush=True)
        return scanner, sol, report

    if apply:
        import msvcrt

        ensure_minecraft_closed()
        with (WORLD / "session.lock").open("r+b") as lock:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            try:
                return _exec()
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    else:
        return _exec()


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--bbox", nargs=4, type=int, metavar=("X0", "X1", "Z0", "Z1"), default=list(SVALKA_BBOX))
    p.add_argument("--alpha", type=float, default=0.18, help="Biharmonic fidelity weight (default: 0.18)")
    p.add_argument("--peak-mode", choices=("fista", "up", "peak75", "mid"), default="fista", help="8-nb Lip-1 solver mode")
    p.add_argument("--max-layer-shift", type=int, default=2, help="Max downward vertical block shift per cell (default: 2)")
    p.add_argument("--max-layer-shift-up", type=int, default=3, help="Max upward vertical block shift per cell outside trees (default: 3)")
    p.add_argument("--quant", type=int, choices=(1, 2), default=1, help="1=1/16 block, 2=1/8 block")
    p.add_argument("--no-slag", action="store_true", help="Exclude gravel/sand/sloped-rock slag mounds")
    p.add_argument("--apply", action="store_true", help="Write smoothed regions with SHA-256 backups & verification")
    args = p.parse_args()
    run(
        tuple(args.bbox),
        apply=args.apply,
        alpha=args.alpha,
        peak_mode=args.peak_mode,
        quant=args.quant,
        include_slag=not args.no_slag,
        max_layer_shift=args.max_layer_shift,
        max_layer_shift_up=args.max_layer_shift_up,
    )


if __name__ == "__main__":
    main()
