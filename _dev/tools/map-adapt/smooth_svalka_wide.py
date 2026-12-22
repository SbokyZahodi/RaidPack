"""Svalka-wide gentle 1/16th-block FramedBlocks terrain smoothing (+ outer margin).

Applies the same vectorized NumPy/SciPy low-pass Laplacian solver used on Agroprom
(`smooth_agroprom_wide.py`) across the entire Svalka raid area plus an ~80-block
north/south outer buffer, stopping cleanly before Agroprom (X=-4650) on the west
and Dark Valley (X=-3552) on the east.

Strict zero-collateral-damage protection masks:
- All 5 Svalka anomaly polygons (+6m margin) + adjacent raid zones
- All rebuilt & surveyed Svalka structures/landmarks (Depot & Yard, Motor Yard,
  Electrical Yard & SE Ruins, Big Vehicle Cemetery, East Vehicle Yard, South KPP,
  West Watch Post & Sheds, North Office & Bus Park, North Station, Two Tanks,
  Central Village, North Road Tunnel, Central Pit, Lattice Mast, Rail Bridge,
  West Overpass, North Exfil Cabin & Excavator, West Brick Ruins, North Dugout,
  and the two eastern bus wrecks)
- All spawns (r=12), exfils (r=10), POIs (r=10) from raidpack_zones.json
- Every true vertical tree trunk (r<=3.2 locked, r<=7.0 soft anchor blend)
- All water bodies & shorelines (r<=2.5 locked)
- All non-natural blocks, structures, ZCraft props, BlockEntities, roads/paths
- Smooth fade-out at outer BBOX boundary so zero seams appear against Agroprom / world

Dry-run by default; pass --apply for exclusive session.lock, SHA-256 region backups,
lighting halo invalidation (isLightOn=0), Heightmaps reset, refreshed chunk timestamps,
and atomic region replacement.
Never modifies the protected character template (minecraft/projecty/projecty-world).
"""
from __future__ import annotations

import argparse
import copy
import json
import math
import os
import shutil
import sys
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

import numpy as np
from scipy.ndimage import distance_transform_edt

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from dress_agroprom import AIR, BACKUPS, INSTANCE, PLANTS, digest, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
from smooth_agroprom_wide import (  # noqa: E402
    FRAME,
    FastWorldScanner,
    SOIL,
    SUBSOIL,
    rasterize_polygon,
    rewrite_single_region,
    solve_smooth_terrain,
)
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"

# Full Svalka boundary: X[-4649..-3559], Z[1855..2705].
# West clamped at -4649 so Agroprom's smoothed X<=-4650 is never touched;
# East clamped at -3553 so dark_valley_boundary (starting at X=-3552) is never touched;
# North/South include an 80-block smooth margin (Cordon starts at Z=2962).
BBOX = (-4649, -3553, 1775, 2785)  # (x0, x1, z0, z1) inclusive

# Explicit protected bounding boxes (x0, x1, z0, z1, label) with modest margins
PROTECTED_BOXES = [
    (-4345, -4120, 2200, 2288, "depot_south_canopy_and_east_yard"),
    (-4526, -4468, 2420, 2472, "west_watch_post_and_sheds"),
    (-4162, -4114, 2600, 2650, "south_kpp"),
    (-4405, -4078, 2425, 2692, "big_vehicle_cemetery"),
    (-4475, -4244, 1898, 2065, "north_office_canopy_and_bus_park"),
    (-4080, -3988, 1962, 2030, "north_station"),
    (-4072, -4014, 2045, 2078, "two_tanks"),
    (-4006, -3948, 2224, 2288, "central_village"),
    (-3928, -3826, 2470, 2556, "south_motor_yard"),
    (-3870, -3794, 2614, 2668, "electrical_yard_and_se_ruins"),
    (-3838, -3722, 2348, 2518, "east_vehicle_yard"),
    (-4142, -4098, 2118, 2178, "north_road_tunnel"),
    (-4148, -4106, 2286, 2348, "central_pit"),
    (-4228, -4208, 2350, 2372, "lattice_mast"),
    (-4098, -4014, 2408, 2436, "rail_bridge"),
    (-4622, -4474, 2200, 2228, "west_overpass"),
    (-4112, -4088, 1916, 1932, "north_exfil_cabin"),
    (-4026, -4008, 1902, 1927, "north_excavator"),
    (-4185, -4167, 1994, 2014, "north_dugout"),
    (-4395, -4377, 2093, 2117, "west_brick_ruins"),
    (-3835, -3819, 1991, 2007, "east_bus_wreck_north"),
    (-3709, -3693, 2104, 2120, "east_bus_wreck_east"),
]


def build_svalka_zone_protection_mask(world: Path, x0: int, z0: int, w: int, h: int) -> tuple[np.ndarray, dict]:
    zones_path = world / "raidpack_zones.json"
    if not zones_path.exists():
        zones_path = world / "project_y_zones.json"
    zones = json.loads(zones_path.read_text(encoding="utf-8"))
    locked = np.zeros((w, h), dtype=bool)
    stats: dict[str, int] = {}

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

    for obj in zones.get("objects", []):
        oid = obj.get("id", "")
        kind = obj.get("kind", "")
        otype = obj.get("type", "")

        # Protect all non-Svalka-boundary region polygons (anomalies, exfils, neighboring raid zones)
        if kind == "region" and oid not in ("svalka_boundary",):
            pts = obj.get("points")
            if pts and len(pts) >= 3:
                xs = [p["x"] for p in pts]
                zs = [p["z"] for p in pts]
                if max(xs) < x0 - 10 or min(xs) > x0 + w + 10 or max(zs) < z0 - 10 or min(zs) > z0 + h + 10:
                    continue
                poly_mask = rasterize_polygon(pts, x0, z0, w, h)
                if np.any(poly_mask):
                    dil = distance_transform_edt(~poly_mask) <= 6.0
                    locked |= dil
                    stats[f"poly:{oid}"] = int(dil.sum())
            elif "min" in obj and "max" in obj:
                lo, hi = obj["min"], obj["max"]
                if int(hi["x"]) < x0 - 10 or int(lo["x"]) > x0 + w + 10 or int(hi["z"]) < z0 - 10 or int(lo["z"]) > z0 + h + 10:
                    continue
                mark_box(int(lo["x"]) - 6, int(hi["x"]) + 6, int(lo["z"]) - 6, int(hi["z"]) + 6, f"region:{oid}")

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


def apply_svalka_changes(scanner: FastWorldScanner, sol: dict, apply: bool = False) -> dict:
    """Writes changed cells into chunk sections, resets Heightmaps & lighting, stages, verifies & replaces."""
    t0 = time.perf_counter()
    changed = sol["changed"]
    layers = sol["layers"]
    offsets = sol["offsets"]
    gx0, gz0 = scanner.gx0, scanner.gz0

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
    frame_state = {
        "Name": (8, FRAME),
        "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
    }
    be_tmpl = copy.deepcopy(scanner.be_template)
    if "rot_split_line" in be_tmpl:
        be_tmpl["rot_split_line"] = (1, 0)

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
        rpath_str = scanner.originals[ck][0]
        root = copy.deepcopy(scanner.roots[ck])

        # Clear lighting on geometry + halo chunks (isLightOn=0 so Minecraft computes native light)
        root["isLightOn"] = (1, 0)
        for sec in get_list(root, "sections"):
            sec.pop("SkyLight", None)
            sec.pop("BlockLight", None)

        cells_in_chunk = by_chunk.get(ck)
        if cells_in_chunk:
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

            for sy in dirty_secs:
                bs, pal, _, ids = sec_objs[sy]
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
    with tempfile.TemporaryDirectory(prefix="svalka-wide-stage-", dir=BACKUPS) as folder:
        stage = Path(folder)
        staged_paths: dict[Path, Path] = {}
        for rpath_str, repl_map in chunk_replacements_by_region.items():
            src_path = Path(rpath_str)
            dst_path = stage / src_path.name
            orig_bytes = scanner.regions[src_path]
            new_bytes = rewrite_single_region(orig_bytes, repl_map)
            dst_path.write_bytes(new_bytes)
            refresh_chunk_timestamps(dst_path, affected_chunks_by_region[rpath_str])
            staged_paths[src_path] = dst_path

        original_hashes = world_hashes(WORLD)
        template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None

        backup = BACKUPS / ("projecty-svalka-wide-smooth-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                fd, tmp_name = tempfile.mkstemp(prefix=".svalka-", suffix=".tmp", dir=p.parent)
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


def run(apply: bool = False, iterations: int = 400, open_anchor: float = 0.0025):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            x0, x1, z0, z1 = BBOX
            w, h = x1 - x0 + 1, z1 - z0 + 1
            print(f"[1/4] Building zone protection masks for BBOX {BBOX} ({w}x{h})...", flush=True)
            zone_locked, zstats = build_svalka_zone_protection_mask(WORLD, x0, z0, w, h)
            print(f"      Zone-locked cells: {int(zone_locked.sum())} ({len(zstats)} protected zones/landmarks)", flush=True)

            print("[2/4] Scanning world chunks into NumPy grids...", flush=True)
            scanner = FastWorldScanner(WORLD, x0, x1, z0, z1)
            scan_stats = scanner.scan()
            print(f"      Scan done: {json.dumps(scan_stats, ensure_ascii=False)}", flush=True)

            print(f"[3/4] Running vectorized Laplacian solver (iters={iterations}, anchor={open_anchor})...", flush=True)
            sol = solve_smooth_terrain(scanner, zone_locked, iterations=iterations, open_anchor=open_anchor)
            print(f"      Solve done: {json.dumps(sol['stats'], ensure_ascii=False)}", flush=True)

            print(f"[4/4] {'Applying & verifying' if apply else 'Dry-run summary'}...", flush=True)
            write_stats = apply_svalka_changes(scanner, sol, apply=apply)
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
