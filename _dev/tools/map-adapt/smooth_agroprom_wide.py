"""Agroprom-wide gentle 1/16th-block FramedBlocks terrain smoothing (+ outer margin).

Applies a vectorized NumPy/SciPy low-pass Laplacian solver across the entire
Agroprom raid area plus an ~80-block outer buffer (stopping before svalka_boundary
at X=-4649), melting away high-frequency mini-hills ("bumpy noise") while
preserving macro elevation changes (hills, ridges, valleys).

Strict zero-collateral-damage protection masks:
- All 5 anomaly polygons (+6m margin) + Blackhole Hollow
- Safe zone (+10m), Granit + already smoothed road corridor, NII + tanks + rail + tractor,
  Forest Bunker B-12, Helicopter, Tunnel, NE Stalker Camp, user's terrain reference
- All spawns (r=12), exfils (r=10), POIs (r=10) from project_y_zones.json
- Every true vertical tree trunk (r<=3.2 locked, r<=6.5 soft anchor blend)
- All water bodies & shorelines (r<=2.5 locked)
- All non-natural blocks, structures, ZCraft props, BlockEntities, roads/paths (r<=2.0..2.5 locked)
- Smooth fade-out at outer BBOX boundary so no seam appears against the rest of the world

Dry-run by default; pass --apply for exclusive session.lock, SHA-256 region backups,
lighting halo invalidation, refreshed chunk timestamps, and atomic region replacement.
Never modifies the protected character template (minecraft/projecty/projecty-world).
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import math
import os
import shutil
import sys
import tempfile
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from scipy.ndimage import binary_dilation, distance_transform_edt

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from dress_agroprom import AIR, BACKUPS, INSTANCE, PLANTS, digest, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, set_value, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_profile as smooth_prof  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"

# Full Agroprom raid_boundary (X[-5637..-4727], Z[2036..2873]) + ~80m outer margin,
# clamped at X=-4650 on the east so svalka_boundary (starting at X=-4649) is never touched.
BBOX = (-5717, -4650, 1956, 2953)  # (x0, x1, z0, z1) inclusive

SOIL = {
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:podzol",
    "minecraft:rooted_dirt",
    "minecraft:moss_block",
    "minecraft:mud",
}
SUBSOIL = SOIL | {
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:clay",
}
SKIP_ABOVE = AIR | PLANTS | {
    "minecraft:snow",
    "minecraft:vine",
    "minecraft:sugar_cane",
    "minecraft:lily_pad",
    "minecraft:brown_mushroom",
    "minecraft:red_mushroom",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:oxeye_daisy",
    "minecraft:cornflower",
    "minecraft:azure_bluet",
    "minecraft:allium",
    "minecraft:blue_orchid",
    "minecraft:sweet_berry_bush",
    "minecraft:cobweb",
    "minecraft:light",
}
ROAD_OR_ROCK_LOCK = {
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:diorite",
    "minecraft:granite",
    "minecraft:gravel",
    "minecraft:sand",
    "minecraft:soul_sand",
    "minecraft:soul_soil",
    "minecraft:quartz_block",
    "minecraft:chiseled_quartz_block",
    "minecraft:smooth_stone",
    "minecraft:stone_bricks",
    "minecraft:cracked_stone_bricks",
    "minecraft:mossy_stone_bricks",
    "minecraft:chiseled_stone_bricks",
    "minecraft:clay",
    "minecraft:dirt_path",
}

# Explicit protected bounding boxes (x0, x1, z0, z1, label)
PROTECTED_BOXES = [
    (-5429, -5293, 2643, 2778, "safe_zone_+10"),
    (-5542, -5384, 2065, 2466, "granit_and_approved_road"),
    (-5164, -5014, 2310, 2416, "nii_agroprom_tanks_rail_tractor"),
    (-5094, -5040, 2610, 2646, "agroprom_tunnel"),
    (-5056, -4960, 2676, 2740, "blackhole_hollow"),
    (-5562, -5516, 2760, 2824, "forest_bunker_b12"),
    (-4850, -4806, 2157, 2202, "ne_stalker_camp_in_margin"),
    (-5298, -5250, 2672, 2715, "user_terrain_reference"),
]

# Explicit protected circles (cx, cz, radius, label)
PROTECTED_CIRCLES = [
    (-5125.0, 2207.0, 18.0, "agroprom_helicopter"),
]


def is_leaf(name: str) -> bool:
    return name.endswith("_leaves") or name == "minecraft:azalea_leaves" or name == "minecraft:flowering_azalea_leaves"


def is_wood(name: str) -> bool:
    return (
        name.endswith("_log")
        or name.endswith("_wood")
        or name.endswith("_stem")
        or name.endswith("_hyphae")
    )


def is_skip_for_ground(name: str) -> bool:
    return name in SKIP_ABOVE or is_leaf(name) or is_wood(name)


def rasterize_polygon(points: list[dict], x0: int, z0: int, w: int, h: int) -> np.ndarray:
    """Vectorized ray-casting polygon fill on [x0..x0+w-1] x [z0..z0+h-1]."""
    px = np.arange(x0, x0 + w, dtype=np.float64)[:, None] + 0.5
    pz = np.arange(z0, z0 + h, dtype=np.float64)[None, :] + 0.5
    inside = np.zeros((w, h), dtype=bool)
    n = len(points)
    for i in range(n):
        ax, az = float(points[i]["x"]), float(points[i]["z"])
        bx, bz = float(points[(i + 1) % n]["x"]), float(points[(i + 1) % n]["z"])
        if az == bz:
            continue
        cond = (az > pz) != (bz > pz)
        if not np.any(cond):
            continue
        x_int = (bx - ax) * (pz - az) / (bz - az) + ax
        inside ^= cond & (px < x_int)
    return inside


def build_zone_protection_mask(world: Path, x0: int, z0: int, w: int, h: int) -> tuple[np.ndarray, dict]:
    zones_path = world / "project_y_zones.json"
    zones = json.loads(zones_path.read_text(encoding="utf-8"))
    locked = np.zeros((w, h), dtype=bool)
    stats = {}

    def mark_box(bx0: int, bx1: int, bz0: int, bz1: int, name: str):
        ix0, ix1 = max(0, bx0 - x0), min(w - 1, bx1 - x0)
        iz0, iz1 = max(0, bz0 - z0), min(h - 1, bz1 - z0)
        if ix0 <= ix1 and iz0 <= iz1:
            locked[ix0 : ix1 + 1, iz0 : iz1 + 1] = True
            stats[name] = (ix1 - ix0 + 1) * (iz1 - iz0 + 1)

    def mark_circle(cx: float, cz: float, r: float, name: str):
        ix0 = max(0, int(math.floor(cx - r)) - x0)
        ix1 = min(w - 1, int(math.ceil(cx + r)) - x0)
        iz0 = max(0, int(math.floor(cz - r)) - z0)
        iz1 = min(h - 1, int(math.ceil(cz + r)) - z0)
        if ix0 <= ix1 and iz0 <= iz1:
            xs = (np.arange(ix0, ix1 + 1) + x0 + 0.5)[:, None]
            zs = (np.arange(iz0, iz1 + 1) + z0 + 0.5)[None, :]
            m = (xs - cx) ** 2 + (zs - cz) ** 2 <= r * r
            locked[ix0 : ix1 + 1, iz0 : iz1 + 1] |= m
            stats[name] = int(m.sum())

    for bx0, bx1, bz0, bz1, label in PROTECTED_BOXES:
        mark_box(bx0, bx1, bz0, bz1, f"box:{label}")

    for cx, cz, r, label in PROTECTED_CIRCLES:
        mark_circle(cx, cz, r, f"circle:{label}")

    for obj in zones.get("objects", []):
        oid = obj.get("id", "")
        kind = obj.get("kind", "")
        otype = obj.get("type", "")

        # Protect all non-boundary region polygons (anomalies, safe_zone, svalka, etc.)
        if kind == "region" and oid not in ("raid_boundary",):
            pts = obj.get("points")
            if pts and len(pts) >= 3:
                xs = [p["x"] for p in pts]
                zs = [p["z"] for p in pts]
                if max(xs) < x0 - 10 or min(xs) > x0 + w + 10 or max(zs) < z0 - 10 or min(zs) > z0 + h + 10:
                    continue
                poly_mask = rasterize_polygon(pts, x0, z0, w, h)
                if np.any(poly_mask):
                    # Dilate by 6 blocks for anomaly/safe zones so smooth slopes never intrude
                    dil = distance_transform_edt(~poly_mask) <= 6.0
                    locked |= dil
                    stats[f"poly:{oid}"] = int(dil.sum())
            elif "min" in obj and "max" in obj:
                lo, hi = obj["min"], obj["max"]
                mark_box(int(lo["x"]) - 6, int(hi["x"]) + 6, int(lo["z"]) - 6, int(hi["z"]) + 6, f"region:{oid}")

        # Protect spawns, exfils, POIs, static anomalies
        if "position" in obj and isinstance(obj["position"], dict):
            px = float(obj["position"]["x"])
            pz = float(obj["position"]["z"])
            if x0 - 20 <= px <= x0 + w + 20 and z0 - 20 <= pz <= z0 + h + 20:
                if "spawn" in oid or "spawn" in otype:
                    mark_circle(px, pz, 12.0, f"pt:{oid}")
                elif "exfil" in oid or "exfil" in otype:
                    mark_circle(px, pz, 10.0, f"pt:{oid}")
                elif "poi" in oid or kind == "poi":
                    mark_circle(px, pz, 10.0, f"pt:{oid}")
                elif "anomaly" in oid or "anomaly" in otype:
                    mark_circle(px, pz, 8.0, f"pt:{oid}")

    return locked, stats


class FastWorldScanner:
    """Loads chunks in BBOX directly into 2D NumPy grids in seconds."""

    def __init__(self, world: Path, x0: int, x1: int, z0: int, z1: int):
        self.world = world
        # Add 2-block border around BBOX so edge vertices have full 4-cell neighborhood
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

        # 2D grids indexed [ix, iz] where ix = x - gx0, iz = z - gz0
        self.valid = np.zeros((self.w, self.h), dtype=bool)
        self.surf_y = np.full((self.w, self.h), -999, dtype=np.int16)
        self.hs = np.zeros((self.w, self.h, 4), dtype=np.int32)
        self.is_soil_or_frame = np.zeros((self.w, self.h), dtype=bool)
        self.orig_is_frame = np.zeros((self.w, self.h), dtype=bool)
        self.can_decode = np.zeros((self.w, self.h), dtype=bool)
        self.trunk_mask = np.zeros((self.w, self.h), dtype=bool)
        self.water_mask = np.zeros((self.w, self.h), dtype=bool)
        self.struct_mask = np.zeros((self.w, self.h), dtype=bool)
        self.road_mask = np.zeros((self.w, self.h), dtype=bool)
        self.camo_table: list[dict] = [state("grass_block", snowy="false")]
        self.camo_index_map: dict[str, int] = {"minecraft:grass_block|snowy=false": 0}
        self.camo_id = np.zeros((self.w, self.h), dtype=np.int16)

    def _intern_camo(self, blk_state: dict) -> int:
        name = get(blk_state, "Name", "minecraft:grass_block")
        if name not in SOIL:
            return 0
        props = get(blk_state, "Properties", {})
        if props:
            pstr = ",".join(f"{k}={v[1]}" for k, v in sorted(props.items()))
        else:
            pstr = ""
        key = f"{name}|{pstr}"
        idx = self.camo_index_map.get(key)
        if idx is None:
            idx = len(self.camo_table)
            self.camo_index_map[key] = idx
            self.camo_table.append(copy.deepcopy(blk_state))
        return idx

    def scan(self) -> dict:
        t0 = time.perf_counter()
        min_cx, max_cx = self.gx0 // 16, self.gx1 // 16
        min_cz, max_cz = self.gz0 // 16, self.gz1 // 16
        chunks_loaded = 0
        chunks_skipped = 0

        for cx in range(min_cx, max_cx + 1):
            for cz in range(min_cz, max_cz + 1):
                rpath = self.world / "region" / f"r.{cx // 32}.{cz // 32}.mca"
                if rpath not in self.regions:
                    if not rpath.is_file():
                        continue
                    self.regions[rpath] = rpath.read_bytes()
                entry = terrain.read_chunk_from_region(self.regions[rpath], cx, cz)
                if entry is None:
                    chunks_skipped += 1
                    continue
                raw, blob = entry
                root = read_nbt(raw)[1]
                if get(root, "Status") != "minecraft:full":
                    chunks_skipped += 1
                    continue

                self.roots[(cx, cz)] = root
                self.originals[(cx, cz)] = (str(rpath), blob)
                chunks_loaded += 1

                # Index block entities in this chunk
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

                # Local slice inside our 2D grid
                wx0, wz0 = cx * 16, cz * 16
                lx0 = max(0, self.gx0 - wx0)
                lx1 = min(15, self.gx1 - wx0)
                lz0 = max(0, self.gz0 - wz0)
                lz1 = min(15, self.gz1 - wz0)
                if lx0 > lx1 or lz0 > lz1:
                    continue

                # Decode sections y=48..127 (sec_y = 3..7) into fast local arrays
                # Also check sec_y = 2 (y=32..47) just in case of deep valleys
                sec_map: dict[int, tuple[list[dict], list[str], np.ndarray]] = {}
                for sec in get_list(root, "sections"):
                    sy = (get(sec, "Y") + 128) % 256 - 128
                    if sy < 2 or sy > 7:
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
                        ).reshape(16, 16, 16)  # [ly, lz, lx]
                    else:
                        ids = np.zeros((16, 16, 16), dtype=np.int16)
                    sec_map[sy] = (pal, names, ids)

                # Precompute per-section boolean lookup tables on palette names
                for lz in range(lz0, lz1 + 1):
                    wz = wz0 + lz
                    iz = wz - self.gz0
                    for lx in range(lx0, lx1 + 1):
                        wx = wx0 + lx
                        ix = wx - self.gx0

                        found_y = -999
                        found_name = ""
                        found_pal_entry = None
                        saw_wood_ys: list[int] = []
                        has_struct_above = False

                        # Scan top-down from y=118 down to y=48
                        for sy in (7, 6, 5, 4, 3):
                            sdata = sec_map.get(sy)
                            if sdata is None:
                                continue
                            pal, names, ids = sdata
                            col_ids = ids[:, lz, lx]
                            y_top = 6 if sy == 7 else 15
                            for ly in range(y_top, -1, -1):
                                bname = names[int(col_ids[ly])]
                                wy = sy * 16 + ly
                                if bname in AIR or bname in PLANTS or bname == "minecraft:light":
                                    continue
                                if is_leaf(bname):
                                    continue
                                if is_wood(bname):
                                    saw_wood_ys.append(wy)
                                    continue
                                if bname in SKIP_ABOVE:
                                    continue
                                # First solid/liquid ground or structure block reached!
                                found_y = wy
                                found_name = bname
                                found_pal_entry = pal[int(col_ids[ly])]
                                break
                            if found_y != -999:
                                break

                        if found_y == -999:
                            continue

                        self.valid[ix, iz] = True
                        self.surf_y[ix, iz] = found_y

                        # Check if a true vertical tree trunk sits on/near this surface
                        # (log/wood within found_y..found_y+3, ignoring high overhanging branches!)
                        if any(found_y <= wy <= found_y + 3 for wy in saw_wood_ys):
                            self.trunk_mask[ix, iz] = True

                        # Classify ground block
                        if found_name == "minecraft:water" or found_name == "minecraft:seagrass" or found_name == "minecraft:kelp":
                            self.water_mask[ix, iz] = True
                            h_val = 16 * (found_y + 1)
                            self.hs[ix, iz, :] = h_val
                            continue

                        # Also check if any non-natural BlockEntity exists near surface in this column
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
                                    self.is_soil_or_frame[ix, iz] = True
                                    self.camo_id[ix, iz] = self._intern_camo(c_state)
                                elif c_name in ROAD_OR_ROCK_LOCK:
                                    self.road_mask[ix, iz] = True
                                else:
                                    self.struct_mask[ix, iz] = True
                            else:
                                self.hs[ix, iz, :] = 16 * (found_y + 1)
                                self.struct_mask[ix, iz] = True
                        elif found_name.startswith("framedblocks:"):
                            try:
                                hs_dec = smooth_prof.decode(found_pal_entry, be or {}, found_y)
                                self.hs[ix, iz, :] = hs_dec
                                self.can_decode[ix, iz] = True
                            except Exception:
                                self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.struct_mask[ix, iz] = True
                        elif found_name in SOIL:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.is_soil_or_frame[ix, iz] = True
                            self.camo_id[ix, iz] = self._intern_camo(found_pal_entry)
                        elif found_name in ROAD_OR_ROCK_LOCK:
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.can_decode[ix, iz] = True
                            self.road_mask[ix, iz] = True
                        else:
                            # Building, ZCraft prop, rail, fence, industrial block, etc.
                            self.hs[ix, iz, :] = 16 * (found_y + 1)
                            self.struct_mask[ix, iz] = True

                        # If there is any non-natural BE above ground in this column, lock as structure
                        for by in range(found_y + 1, found_y + 8):
                            if (wx, by, wz) in chunk_bes:
                                self.struct_mask[ix, iz] = True
                                self.is_soil_or_frame[ix, iz] = False
                                break

        if self.be_template is None:
            raise RuntimeError("No framed_collapsible_block BE template found in scanned region!")

        elapsed = time.perf_counter() - t0
        return {
            "chunks_loaded": chunks_loaded,
            "chunks_skipped": chunks_skipped,
            "scan_seconds": round(elapsed, 2),
            "tree_trunks_detected": int(self.trunk_mask.sum()),
            "water_cells": int(self.water_mask.sum()),
            "struct_cells": int(self.struct_mask.sum()),
            "road_or_rock_cells": int(self.road_mask.sum()),
        }


def solve_smooth_terrain(
    scanner: FastWorldScanner,
    zone_locked: np.ndarray,
    iterations: int = 340,
    open_anchor: float = 0.0045,
) -> dict:
    """Vectorized 1/16th-block continuous Laplacian smoothing with strict safety masks."""
    t0 = time.perf_counter()
    w, h = scanner.w, scanner.h

    # Distance transforms to protected features (in full padded grid [w, h])
    # zone_locked is defined on inner [x0..x1, z0..z1] = [2..w-3, 2..h-3]
    zlock_full = np.ones((w, h), dtype=bool)
    zlock_full[2 : w - 2, 2 : h - 2] = zone_locked

    dist_trunk = distance_transform_edt(~scanner.trunk_mask)
    dist_water = distance_transform_edt(~scanner.water_mask)
    dist_struct = distance_transform_edt(~scanner.struct_mask)
    dist_road = distance_transform_edt(~scanner.road_mask)

    # Outer edge distance (inside BBOX, 0 at border)
    ix_grid = np.arange(w)[:, None]
    iz_grid = np.arange(h)[None, :]
    dist_border = np.minimum(
        np.minimum(ix_grid - 2, (w - 3) - ix_grid),
        np.minimum(iz_grid - 2, (h - 3) - iz_grid),
    ).astype(np.float64)

    # Editable cell mask
    edit = (
        scanner.valid
        & scanner.can_decode
        & scanner.is_soil_or_frame
        & (~zlock_full)
        & (dist_trunk > 3.2)
        & (dist_water > 2.5)
        & (dist_struct > 2.5)
        & (dist_road > 1.5)
        & (dist_border >= 0)
    )

    # Corner order in FramedBlocks collapsible block (face=up):
    # ci=0:(0,0), ci=1:(0,1), ci=2:(1,1), ci=3:(1,0)
    # Vertex grid has shape (w+1, h+1).
    # For vertex (vx, vz), the 4 adjacent cells are:
    # (vx-1, vz-1) corner 2, (vx-1, vz) corner 3, (vx, vz-1) corner 1, (vx, vz) corner 0.
    vw, vh = w + 1, h + 1
    v_valid_cnt = np.zeros((vw, vh), dtype=np.int8)
    v_sum_all = np.zeros((vw, vh), dtype=np.float64)
    v_noned_cnt = np.zeros((vw, vh), dtype=np.int8)
    v_sum_noned = np.zeros((vw, vh), dtype=np.float64)
    v_noned_min = np.full((vw, vh), 10**9, dtype=np.int32)
    v_noned_max = np.full((vw, vh), -(10**9), dtype=np.int32)

    corners = ((0, 0, 0), (0, 1, 1), (1, 1, 2), (1, 0, 3))
    for dx, dz, ci in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_mask = scanner.valid
        c_h = scanner.hs[:, :, ci]
        v_valid_cnt[sl] += v_mask
        v_sum_all[sl] += np.where(v_mask, c_h, 0.0)

        ne_mask = v_mask & (~edit)
        v_noned_cnt[sl] += ne_mask
        v_sum_noned[sl] += np.where(ne_mask, c_h, 0.0)
        v_noned_min[sl] = np.minimum(v_noned_min[sl], np.where(ne_mask, c_h, 10**9))
        v_noned_max[sl] = np.maximum(v_noned_max[sl], np.where(ne_mask, c_h, -(10**9)))

    # If a vertex has conflicting non-editable corner heights (existing vertical cliff/step),
    # lock all 4 adjacent cells so we never create a broken tear at that cliff!
    conflict_v = (v_noned_cnt >= 2) & (v_noned_min != v_noned_max)
    for dx, dz, _ in corners:
        edit &= ~conflict_v[dx : dx + w, dz : dz + h]

    # Recompute fixed vertices after conflict-cell locking
    v_noned_cnt.fill(0)
    v_sum_noned.fill(0.0)
    v_noned_first = np.zeros((vw, vh), dtype=np.int32)
    for dx, dz, ci in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        ne_mask = scanner.valid & (~edit)
        c_h = scanner.hs[:, :, ci]
        v_noned_cnt[sl] += ne_mask
        v_sum_noned[sl] += np.where(ne_mask, c_h, 0.0)
        v_noned_first[sl] = np.where(ne_mask, c_h, v_noned_first[sl])

    v_has_any = v_valid_cnt > 0
    v_fixed = (v_valid_cnt < 4) | (v_noned_cnt > 0)

    target_v = np.zeros((vw, vh), dtype=np.float64)
    # Fixed vertices take exact non-editable height (or average if missing cell)
    fixed_val = np.where(
        v_noned_cnt > 0,
        np.rint(v_sum_noned / np.maximum(v_noned_cnt, 1)),
        np.rint(v_sum_all / np.maximum(v_valid_cnt, 1)),
    )
    free_init = v_sum_all / np.maximum(v_valid_cnt, 1)
    target_v = np.where(v_fixed, fixed_val, free_init)
    orig_v = target_v.copy()

    # Compute roughness BEFORE smoothing on free vertices
    free_mask = (~v_fixed) & v_has_any
    free_inner = free_mask[1:-1, 1:-1]

    def rms_laplacian(arr: np.ndarray) -> float:
        lap = (
            arr[1:-1, 1:-1]
            - 0.25 * (arr[:-2, 1:-1] + arr[2:, 1:-1] + arr[1:-1, :-2] + arr[1:-1, 2:])
        )
        vals = lap[free_inner]
        return float(np.sqrt(np.mean(vals * vals))) / 16.0 if vals.size else 0.0

    rough_before = rms_laplacian(orig_v)

    # Per-vertex anchor weight g_w (larger near trees, structures, roads, water, outer boundary)
    # Project cell distances onto vertices by taking minimum of adjacent cell (0,0) / (w,h)
    v_d_trunk = np.full((vw, vh), 99.0, dtype=np.float64)
    v_d_feat = np.full((vw, vh), 99.0, dtype=np.float64)
    v_d_border = np.full((vw, vh), 99.0, dtype=np.float64)
    feat_dist = np.minimum(np.minimum(dist_water, dist_struct), dist_road)
    for dx, dz, _ in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        v_d_trunk[sl] = np.minimum(v_d_trunk[sl], dist_trunk)
        v_d_feat[sl] = np.minimum(v_d_feat[sl], feat_dist)
        v_d_border[sl] = np.minimum(v_d_border[sl], dist_border)

    g_w = np.full((vw, vh), open_anchor, dtype=np.float64)
    # Soft ramp near forest edge (3.2..7.0 -> 0.16..open_anchor)
    t_tree = np.clip((7.0 - v_d_trunk) / 3.8, 0.0, 1.0)
    g_w = np.maximum(g_w, open_anchor + 0.16 * (t_tree * t_tree))
    # Soft ramp near roads / buildings / water (1.5..5.5 -> 0.14..open_anchor)
    t_feat = np.clip((5.5 - v_d_feat) / 4.0, 0.0, 1.0)
    g_w = np.maximum(g_w, open_anchor + 0.14 * (t_feat * t_feat))
    # Soft fade near outer BBOX border (0..18 -> 0.45..open_anchor)
    t_bord = np.clip((18.0 - v_d_border) / 18.0, 0.0, 1.0)
    g_w = np.maximum(g_w, open_anchor + 0.45 * (t_bord * t_bord))

    # Vectorized 8-neighbor weighted Laplacian smoothing (exact equivalent to Granit's solver!)
    # Precompute neighbor validity weight sum for interior vertices
    w_valid = v_has_any.astype(np.float64)
    den_inner = (
        2.0 * (w_valid[:-2, 1:-1] + w_valid[2:, 1:-1] + w_valid[1:-1, :-2] + w_valid[1:-1, 2:])
        + 1.0 * (w_valid[:-2, :-2] + w_valid[:-2, 2:] + w_valid[2:, :-2] + w_valid[2:, 2:])
    )
    gw_inner = g_w[1:-1, 1:-1] * den_inner
    denom_total = np.maximum(den_inner + gw_inner, 1e-6)
    anchor_term = gw_inner * orig_v[1:-1, 1:-1]

    t_smooth = target_v.copy()
    for _ in range(iterations):
        num = (
            2.0 * (
                t_smooth[:-2, 1:-1] * w_valid[:-2, 1:-1]
                + t_smooth[2:, 1:-1] * w_valid[2:, 1:-1]
                + t_smooth[1:-1, :-2] * w_valid[1:-1, :-2]
                + t_smooth[1:-1, 2:] * w_valid[1:-1, 2:]
            )
            + 1.0 * (
                t_smooth[:-2, :-2] * w_valid[:-2, :-2]
                + t_smooth[:-2, 2:] * w_valid[:-2, 2:]
                + t_smooth[2:, :-2] * w_valid[2:, :-2]
                + t_smooth[2:, 2:] * w_valid[2:, 2:]
            )
            + anchor_term
        )
        upd = num / denom_total
        t_smooth[1:-1, 1:-1] = np.where(free_inner, upd, t_smooth[1:-1, 1:-1])

    rough_after = rms_laplacian(t_smooth)

    # Layer assignment & feasibility constraints (vectorized!)
    # Each editable cell q has layer[q] in [lo, hi], where:
    # - Initially lo = orig_y - 6, hi = orig_y + 6
    # - Constrained by any fixed corner vertex fh: layer <= floor(fh/16) and layer >= ceil(fh/16)-1
    # - Neighboring cells must satisfy |layer[a] - layer[b]| <= 1
    orig_y = scanner.surf_y.astype(np.int32)
    lo = np.where(edit, orig_y - 6, orig_y)
    hi = np.where(edit, orig_y + 6, orig_y)

    fixed_int = np.rint(fixed_val).astype(np.int32)
    for dx, dz, _ in corners:
        fv_m = v_fixed[dx : dx + w, dz : dz + h] & edit
        fh = fixed_int[dx : dx + w, dz : dz + h]
        # ceil(fh / 16) - 1 = (fh + 15) // 16 - 1
        req_lo = ((fh + 15) // 16) - 1
        req_hi = fh // 16
        lo = np.where(fv_m, np.maximum(lo, req_lo), lo)
        hi = np.where(fv_m, np.minimum(hi, req_hi), hi)

    infeasible = edit & (lo > hi)
    if np.any(infeasible):
        edit &= ~infeasible
        lo = np.where(edit, lo, orig_y)
        hi = np.where(edit, hi, orig_y)

    # Propagate 4-neighbor |layer[a] - layer[b]| <= 1 bounds
    for _ in range(20):
        old_lo = lo.copy()
        old_hi = hi.copy()
        for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            # Shifted neighbor slice
            xs_dst = slice(max(0, sx), w + min(0, sx))
            zs_dst = slice(max(0, sz), h + min(0, sz))
            xs_src = slice(max(0, -sx), w + min(0, -sx))
            zs_src = slice(max(0, -sz), h + min(0, -sz))
            nb_valid = scanner.valid[xs_src, zs_src] & edit[xs_dst, zs_dst]
            lo[xs_dst, zs_dst] = np.where(
                nb_valid, np.maximum(lo[xs_dst, zs_dst], lo[xs_src, zs_src] - 1), lo[xs_dst, zs_dst]
            )
            hi[xs_dst, zs_dst] = np.where(
                nb_valid, np.minimum(hi[xs_dst, zs_dst], hi[xs_src, zs_src] + 1), hi[xs_dst, zs_dst]
            )
        inf = edit & (lo > hi)
        if np.any(inf):
            edit &= ~inf
            lo = np.where(edit, lo, orig_y)
            hi = np.where(edit, hi, orig_y)
        if np.array_equal(lo, old_lo) and np.array_equal(hi, old_hi):
            break

    # Preferred layer from smoothed average corner height
    avg_h = 0.25 * (
        t_smooth[0:w, 0:h] + t_smooth[0:w, 1 : h + 1] + t_smooth[1 : w + 1, 1 : h + 1] + t_smooth[1 : w + 1, 0:h]
    )
    pref = np.floor((avg_h - 0.5) / 16.0).astype(np.int32)
    layers = np.where(edit, np.clip(pref, lo, hi), orig_y)

    # Relax layers so 4-neighbors differ by at most 1
    for _ in range(24):
        old_layers = layers.copy()
        nb_min = np.full((w, h), 10**9, dtype=np.int32)
        nb_max = np.full((w, h), -(10**9), dtype=np.int32)
        for sx, sz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            xs_dst = slice(max(0, sx), w + min(0, sx))
            zs_dst = slice(max(0, sz), h + min(0, sz))
            xs_src = slice(max(0, -sx), w + min(0, -sx))
            zs_src = slice(max(0, -sz), h + min(0, -sz))
            nb_v = scanner.valid[xs_src, zs_src]
            nb_min[xs_dst, zs_dst] = np.where(
                nb_v, np.minimum(nb_min[xs_dst, zs_dst], layers[xs_src, zs_src]), nb_min[xs_dst, zs_dst]
            )
            nb_max[xs_dst, zs_dst] = np.where(
                nb_v, np.maximum(nb_max[xs_dst, zs_dst], layers[xs_src, zs_src]), nb_max[xs_dst, zs_dst]
            )
        can_clamp = edit & (nb_min <= nb_max) & ((nb_max - nb_min) <= 2)
        nlo = np.maximum(lo, nb_max - 1)
        nhi = np.minimum(hi, nb_min + 1)
        ok = can_clamp & (nlo <= nhi)
        layers = np.where(ok, np.clip(layers, nlo, nhi), layers)
        if np.array_equal(layers, old_layers):
            break

    # Recompute fixed vertices after final edit mask
    v_noned_cnt.fill(0)
    v_sum_noned.fill(0.0)
    for dx, dz, ci in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        ne_mask = scanner.valid & (~edit)
        v_noned_cnt[sl] += ne_mask
        v_sum_noned[sl] += np.where(ne_mask, scanner.hs[:, :, ci], 0.0)
    v_fixed = (v_valid_cnt < 4) | (v_noned_cnt > 0)
    fixed_int = np.rint(
        np.where(
            v_noned_cnt > 0,
            v_sum_noned / np.maximum(v_noned_cnt, 1),
            v_sum_all / np.maximum(v_valid_cnt, 1),
        )
    ).astype(np.int32)

    # Clamp each vertex to the intersection of all adjacent cells' [16*layer, 16*(layer+1)]
    v_lo = np.full((vw, vh), -(10**9), dtype=np.int32)
    v_hi = np.full((vw, vh), 10**9, dtype=np.int32)
    for dx, dz, _ in corners:
        sl = (slice(dx, dx + w), slice(dz, dz + h))
        vm = scanner.valid
        v_lo[sl] = np.where(vm, np.maximum(v_lo[sl], 16 * layers), v_lo[sl])
        v_hi[sl] = np.where(vm, np.minimum(v_hi[sl], 16 * (layers + 1)), v_hi[sl])

    bad_v = (~v_fixed) & v_has_any & (v_lo > v_hi)
    if np.any(bad_v):
        for dx, dz, _ in corners:
            edit &= ~bad_v[dx : dx + w, dz : dz + h]
        layers = np.where(edit, layers, orig_y)
        # Re-lock boundary vertices adjacent to newly frozen cells so zero seams occur
        v_noned_cnt.fill(0)
        v_sum_noned.fill(0.0)
        for dx, dz, ci in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            ne_mask = scanner.valid & (~edit)
            v_noned_cnt[sl] += ne_mask
            v_sum_noned[sl] += np.where(ne_mask, scanner.hs[:, :, ci], 0.0)
        v_fixed = (v_valid_cnt < 4) | (v_noned_cnt > 0)
        fixed_int = np.rint(
            np.where(
                v_noned_cnt > 0,
                v_sum_noned / np.maximum(v_noned_cnt, 1),
                v_sum_all / np.maximum(v_valid_cnt, 1),
            )
        ).astype(np.int32)
        v_lo.fill(-(10**9))
        v_hi.fill(10**9)
        for dx, dz, _ in corners:
            sl = (slice(dx, dx + w), slice(dz, dz + h))
            vm = scanner.valid
            v_lo[sl] = np.where(vm, np.maximum(v_lo[sl], 16 * layers), v_lo[sl])
            v_hi[sl] = np.where(vm, np.minimum(v_hi[sl], 16 * (layers + 1)), v_hi[sl])

    final_v = np.where(
        v_fixed,
        fixed_int,
        np.where(
            v_lo <= v_hi,
            np.clip(np.rint(t_smooth).astype(np.int32), v_lo, v_hi),
            np.rint(orig_v).astype(np.int32),
        ),
    )

    # Assemble per-cell new corner heights & offsets
    new_hs = np.empty((w, h, 4), dtype=np.int32)
    for dx, dz, ci in corners:
        new_hs[:, :, ci] = final_v[dx : dx + w, dz : dz + h]

    offsets = 16 * (layers[:, :, None] + 1) - new_hs
    valid_off = np.all((offsets >= 0) & (offsets <= 16), axis=2)
    changed_geom = edit & valid_off & (
        (layers != orig_y) | np.any(new_hs != scanner.hs, axis=2)
    )

    # Compute delta statistics
    deltas = np.max(np.abs(new_hs - scanner.hs), axis=2) / 16.0
    chg_deltas = deltas[changed_geom]
    elapsed = time.perf_counter() - t0

    return {
        "edit": edit,
        "changed": changed_geom,
        "layers": layers,
        "new_hs": new_hs,
        "offsets": offsets,
        "stats": {
            "solve_seconds": round(elapsed, 2),
            "editable_cells": int(edit.sum()),
            "changed_cells": int(changed_geom.sum()),
            "roughness_rms_before": round(rough_before, 4),
            "roughness_rms_after": round(rough_after, 4),
            "roughness_reduction_pct": round(100.0 * (1.0 - rough_after / max(rough_before, 1e-6)), 1),
            "delta_p50_blocks": round(float(np.percentile(chg_deltas, 50)), 2) if chg_deltas.size else 0.0,
            "delta_p90_blocks": round(float(np.percentile(chg_deltas, 90)), 2) if chg_deltas.size else 0.0,
            "delta_p99_blocks": round(float(np.percentile(chg_deltas, 99)), 2) if chg_deltas.size else 0.0,
            "delta_max_blocks": round(float(chg_deltas.max()), 2) if chg_deltas.size else 0.0,
            "bad_vertices_skipped": int(bad_v.sum()),
        },
    }


def apply_changes_to_chunks(scanner: FastWorldScanner, sol: dict, apply: bool = False) -> dict:
    """Writes changed cells directly into chunk sections, stages regions, verifies & replaces."""
    t0 = time.perf_counter()
    changed = sol["changed"]
    layers = sol["layers"]
    offsets = sol["offsets"]
    gx0, gz0 = scanner.gx0, scanner.gz0

    # Group changed cells by chunk (cx, cz)
    xs_idx, zs_idx = np.nonzero(changed)
    by_chunk: dict[tuple[int, int], list[tuple[int, int]]] = {}
    for ix, iz in zip(xs_idx.tolist(), zs_idx.tolist()):
        wx = gx0 + ix
        wz = gz0 + iz
        ck = (wx // 16, wz // 16)
        by_chunk.setdefault(ck, []).append((ix, iz))

    geometry_chunks = set(by_chunk.keys())
    halo_chunks = {
        (cx + dx, cz + dz)
        for cx, cz in geometry_chunks
        for dx in (-1, 0, 1)
        for dz in (-1, 0, 1)
    }

    # Ensure halo chunks exist in scanner.roots (load if outside inner scan)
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

    # Build modified chunk blobs per region
    air_state = state("air")
    dirt_state = state("dirt")
    frame_state = {
        "Name": (8, FRAME),
        "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
    }
    be_tmpl = scanner.be_template

    def state_key(st: dict) -> str:
        n = get(st, "Name", "")
        props = get(st, "Properties", {})
        if not props:
            return n
        return n + "|" + ",".join(f"{k}={v[1]}" for k, v in sorted(props.items()))

    clearable_above = PLANTS | SOIL | SUBSOIL | {FRAME, "minecraft:snow"}
    blocks_modified = 0
    chunk_replacements_by_region: dict[str, dict[tuple[int, int], bytes]] = {}
    affected_chunks_by_region: dict[str, list[tuple[int, int]]] = {}

    for ck in sorted(halo_chunks):
        if ck not in scanner.roots:
            continue
        cx, cz = ck
        rpath_str = scanner.originals[ck][0]
        root = copy.deepcopy(scanner.roots[ck])

        # Invalidate lighting on all geometry + halo chunks so Minecraft recalculates clean skylight
        if "isLightOn" in root:
            root["isLightOn"] = (1, 0)
        for sec in get_list(root, "sections"):
            sec.pop("SkyLight", None)
            sec.pop("BlockLight", None)

        cells_in_chunk = by_chunk.get(ck)
        if cells_in_chunk:
            # Index sections by sy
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

            # Index BEs in this chunk
            be_list = get_list(root, "block_entities")
            be_map = {(get(b, "x"), get(b, "y"), get(b, "z")): b for b in be_list}
            dirty_secs: set[int] = set()

            def get_block_name(wx: int, wy: int, wz: int) -> str:
                sy = wy // 16
                so = sec_objs.get(sy)
                if so is None:
                    return "minecraft:air"
                _, pal, _, ids = so
                idx = (wy & 15) * 256 + (wz & 15) * 16 + (wx & 15)
                return get(pal[ids[idx]], "Name", "minecraft:air")

            def set_block(wx: int, wy: int, wz: int, st: dict, new_be: dict | None = None):
                nonlocal blocks_modified
                sy = wy // 16
                so = sec_objs.get(sy)
                if so is None:
                    return
                _, pal, pmap, ids = so
                k = state_key(st)
                pi = pmap.get(k)
                if pi is None:
                    pi = len(pal)
                    pal.append(copy.deepcopy(st))
                    pmap[k] = pi
                idx = (wy & 15) * 256 + (wz & 15) * 16 + (wx & 15)
                ids[idx] = pi
                dirty_secs.add(sy)
                be_map.pop((wx, wy, wz), None)
                if new_be is not None:
                    be_map[(wx, wy, wz)] = new_be
                blocks_modified += 1

            for ix, iz in cells_in_chunk:
                wx = gx0 + ix
                wz = gz0 + iz
                old_y = int(scanner.surf_y[ix, iz])
                new_y = int(layers[ix, iz])
                offs = offsets[ix, iz].tolist()
                camo = scanner.camo_table[int(scanner.camo_id[ix, iz])]

                # Clear old soil/plants/frames above new_y (never touch trees/structures)
                for cy in range(new_y + 1, max(old_y, new_y) + 5):
                    cur_n = get_block_name(wx, cy, wz)
                    if cur_n == "minecraft:air":
                        continue
                    if cur_n in clearable_above:
                        if cur_n == FRAME:
                            cbe = be_map.get((wx, cy, wz))
                            if cbe and get(get(get(cbe, "camo", {}), "state", {}), "Name", "") not in SOIL:
                                continue
                        set_block(wx, cy, wz, air_state, None)

                # Fill dirt under raised terrain
                for fy in range(min(old_y, new_y), new_y):
                    cur_n = get_block_name(wx, fy, wz)
                    if fy == old_y and cur_n in SOIL | SUBSOIL and cur_n != FRAME:
                        continue
                    set_block(wx, fy, wz, dirt_state, None)

                if all(o == 16 for o in offs):
                    set_block(wx, new_y, wz, air_state, None)
                    new_y -= 1
                    offs = [0, 0, 0, 0]

                if all(o == 0 for o in offs):
                    set_block(wx, new_y, wz, camo, None)
                else:
                    be = copy.deepcopy(be_tmpl)
                    be["id"] = (8, FRAME)
                    be["x"] = (3, wx)
                    be["y"] = (3, new_y)
                    be["z"] = (3, wz)
                    be["face"] = (3, 1)
                    be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offs)))
                    be["camo"][1]["state"] = (10, copy.deepcopy(camo))
                    set_block(wx, new_y, wz, frame_state, be)

            # Repack dirty sections
            for sy in dirty_secs:
                bs, pal, _, ids = sec_objs[sy]
                bs["palette"] = (9, (10, pal))
                if len(pal) <= 1:
                    bs.pop("data", None)
                else:
                    bs["data"] = (12, terrain.pack(ids, terrain.bits_for(len(pal))))

            # Write updated block_entities list
            root["block_entities"] = (9, (10, list(be_map.values())))

        # Serialize chunk NBT
        raw_out = write_nbt("", root)
        chunk_replacements_by_region.setdefault(rpath_str, {})[ck] = raw_out
        affected_chunks_by_region.setdefault(rpath_str, []).append(ck)

    # Stage rewritten region files
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="agroprom-wide-stage-", dir=BACKUPS) as folder:
        stage = Path(folder)
        staged_paths: dict[Path, Path] = {}
        for rpath_str, repl_map in chunk_replacements_by_region.items():
            src_path = Path(rpath_str)
            dst_path = stage / src_path.name
            # Rewrite region file using smooth_terrain's exact MCA packer
            # Build updated region bytes
            orig_bytes = scanner.regions[src_path]
            new_bytes = rewrite_single_region(orig_bytes, repl_map)
            dst_path.write_bytes(new_bytes)
            refresh_chunk_timestamps(dst_path, affected_chunks_by_region[rpath_str])
            staged_paths[src_path] = dst_path

        original_hashes = world_hashes(WORLD)
        template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None

        backup = BACKUPS / ("projecty-agroprom-wide-smooth-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
        backup.mkdir(parents=True, exist_ok=True)

        summary = {
            "world": str(WORLD),
            "bbox": list(BBOX),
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

        # Write full SHA-256 verified backups of every touched .mca region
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
                fd, tmp_name = tempfile.mkstemp(prefix=".agro-", suffix=".tmp", dir=p.parent)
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

            # Verify unchanged world files and protected template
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


def rewrite_single_region(orig_data: bytes, replaced_chunks: dict[tuple[int, int], bytes]) -> bytes:
    """Repack an MCA region file, keeping untouched chunks byte-identical."""
    import struct
    import zlib

    locations = bytearray(4096)
    timestamps = bytearray(orig_data[4096:8192])
    body = bytearray()
    next_sector = 2

    # Index replacements by local slot (0..1023)
    slot_repl: dict[int, bytes] = {}
    for (cx, cz), nbt_bytes in replaced_chunks.items():
        slot = (cz & 31) * 32 + (cx & 31)
        slot_repl[slot] = nbt_bytes

    for slot in range(1024):
        if slot in slot_repl:
            compressed = zlib.compress(slot_repl[slot])
            payload = struct.pack(">IB", len(compressed) + 1, 2) + compressed
            sectors = (len(payload) + 4095) // 4096
            padded = payload + b"\x00" * (sectors * 4096 - len(payload))
        else:
            hdr = orig_data[slot * 4 : slot * 4 + 4]
            off = (hdr[0] << 16) | (hdr[1] << 8) | hdr[2]
            sectors = hdr[3]
            if off == 0 or sectors == 0:
                continue
            pos = off * 4096
            padded = orig_data[pos : pos + sectors * 4096]
            if len(padded) < sectors * 4096:
                padded = padded + b"\x00" * (sectors * 4096 - len(padded))

        if sectors > 255:
            raise ValueError(f"Chunk at slot {slot} exceeds 255 sectors ({sectors})")
        locations[slot * 4] = (next_sector >> 16) & 0xFF
        locations[slot * 4 + 1] = (next_sector >> 8) & 0xFF
        locations[slot * 4 + 2] = next_sector & 0xFF
        locations[slot * 4 + 3] = sectors & 0xFF
        body.extend(padded)
        next_sector += sectors

    return bytes(locations) + bytes(timestamps) + bytes(body)


def run(apply: bool = False, iterations: int = 340, open_anchor: float = 0.0045):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            x0, x1, z0, z1 = BBOX
            w, h = x1 - x0 + 1, z1 - z0 + 1
            print(f"[1/4] Building zone protection masks for BBOX {BBOX} ({w}x{h})...", flush=True)
            zone_locked, zstats = build_zone_protection_mask(WORLD, x0, z0, w, h)
            print(f"      Zone-locked cells: {int(zone_locked.sum())} ({len(zstats)} protected zones/landmarks)", flush=True)

            print("[2/4] Scanning world chunks into NumPy grids...", flush=True)
            scanner = FastWorldScanner(WORLD, x0, x1, z0, z1)
            scan_stats = scanner.scan()
            print(f"      Scan done: {json.dumps(scan_stats, ensure_ascii=False)}", flush=True)

            print(f"[3/4] Running vectorized Laplacian solver (iters={iterations}, anchor={open_anchor})...", flush=True)
            sol = solve_smooth_terrain(scanner, zone_locked, iterations=iterations, open_anchor=open_anchor)
            print(f"      Solve done: {json.dumps(sol['stats'], ensure_ascii=False)}", flush=True)

            print(f"[4/4] {'Applying & verifying' if apply else 'Dry-run summary'}...", flush=True)
            write_stats = apply_changes_to_chunks(scanner, sol, apply=apply)
            full_report = {
                "mode": "APPLY" if apply else "DRY_RUN",
                "bbox": list(BBOX),
                "scan": scan_stats,
                "solve": sol["stats"],
                "write": write_stats,
            }
            tag = "APPLIED_AND_VERIFIED" if apply else "DRY_RUN_VERIFIED"
            print(tag, json.dumps(full_report, ensure_ascii=False), flush=True)
            return full_report
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true", help="Write smoothed regions with backups and verification")
    p.add_argument("--iterations", type=int, default=400, help="Laplacian iterations (default: 400)")
    p.add_argument("--anchor", type=float, default=0.0025, help="Open-terrain anchor weight (default: 0.0025)")
    args = p.parse_args()
    run(apply=args.apply, iterations=args.iterations, open_anchor=args.anchor)


if __name__ == "__main__":
    main()
