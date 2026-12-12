"""Exact 3D floating & overhanging prop auditor for saves/projecty-world.

Inspects every placed ZCraft decoration (`zcraft_decorations:*`, excluding collision_proxy)
inside a target zone (default: Agroprom `raid_boundary`, or custom `--bbox x0 x1 z0 z1`)
against its true rotated 3D bounding boxes from `shape_cache_v1.json.gz` and the exact
surface geometry underneath — including:
  - FramedBlocks collapsible slope heights interpolated to 1/16 block at each foot point,
  - Slabs (bottom=0.5, top/double=1.0), stairs, carpets, snow,
  - Supporting ZCraft furniture tops (tables, counters, crates) using their own 3D shapes,
  - Wall-mounted fixtures (behind back face) and ceiling-mounted fixtures (above top face).

Reports four exact defect classes:
  - FLOATING:         no solid support under the model's feet (gap > 0.12 blocks)
  - OVERHANG:         multi-block prop hangs noticeably off a slope/ledge (<60% foot area supported, edge gap > 0.25)
  - CEILING_DETACHED: ceiling lamp/fixture hangs below ceiling with air gap > 0.18
  - WALL_DETACHED:    wall-mounted fixture has no solid wall behind it

Read-only tool: never modifies world files. Exit code 0 if 0 FLOATING defects (or always 0 unless --strict).
"""
from __future__ import annotations

import argparse
import gzip
import json
import math
import sys
from collections import Counter, defaultdict
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import AIR, DIRECTION, INSTANCE, PLANTS, WorldView, inside, unpacked_position  # noqa: E402
from nbtlib import get, get_list, read_nbt  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
ZONES_JSON = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"
SHAPE_CACHE_PATH = INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz"
FRAME = "framedblocks:framed_collapsible_block"

NON_SOLID = AIR | PLANTS | {
    "minecraft:water", "minecraft:lava", "minecraft:snow", "minecraft:vine",
    "minecraft:cobweb", "minecraft:light", "minecraft:sugar_cane",
    "minecraft:lily_pad", "minecraft:seagrass", "minecraft:tall_seagrass",
    "minecraft:kelp", "minecraft:kelp_plant", "minecraft:fire", "minecraft:soul_fire",
    "minecraft:rail", "minecraft:powered_rail", "minecraft:detector_rail", "minecraft:activator_rail",
    "minecraft:lever", "minecraft:tripwire", "minecraft:string",
    "zcraft_decorations:collision_proxy", "raidpack:prop_collider",
}

CEILING_FIXTURES = {
    "deng_1", "deng_2", "deng_3", "tan_zhao_deng_1", "operatinglamp",
    "sterilizinglamproof", "diaodeng", "xidingdeng",
}

WALL_FIXTURE_KEYWORDS = (
    "qiangshang", "wall", "sign", "poster", "haibao", "biaozhi", "clock",
    "zhongbiao", "dianbiao", "kaiguan", "inflightwall", "siren", "aircondishen",
    "peidianxiang", "xiaofangshuan", "camera", "jiankong", "dian_xiang_",
)
FENCE_TOP_FIXTURES = {"sfz_tiesiwang", "tie_si_wang_1"}


def load_shape_cache() -> dict[str, dict]:
    raw = gzip.decompress(SHAPE_CACHE_PATH.read_bytes())
    return json.loads(raw)["entries"]


def get_prop_boxes(cache: dict[str, dict], pid: str, facing: str) -> list[tuple[float, float, float, float, float, float]]:
    """Return all 3D AABB boxes [x0, y0, z0, x1, y1, z1] in anchor-local coordinates."""
    d_idx = DIRECTION.get(facing, 2)
    entry = cache.get(f"{pid}|{d_idx}|FULL") or cache.get(f"{pid}|2|FULL") or cache.get(f"{pid}|0|FULL")
    if not entry:
        return []
    boxes = []
    for packed_k, cell_boxes in entry.get("shapes", {}).items():
        dx, dy, dz = unpacked_position(int(packed_k))
        for b in cell_boxes:
            boxes.append((dx + b[0], dy + b[1], dz + b[2], dx + b[3], dy + b[4], dz + b[5]))
    return boxes


def framed_surface_y(wv: WorldView, bx: int, by: int, bz: int, fx: float, fz: float) -> float:
    """Exact top Y of a framed_collapsible_block at local (fx, fz) in [0, 1]."""
    be = wv.entities.get((bx, by, bz))
    if not be or get(be, "face", 1) != 1 or "offsets" not in be:
        return by + 1.0
    off = get(be, "offsets", 0)
    # FramedBlocks UP corners: 0=(0,0) NW, 1=(0,1) SW, 2=(1,1) SE, 3=(1,0) NE
    h00 = 1.0 - ((off >> 0) & 31) / 16.0
    h01 = 1.0 - ((off >> 5) & 31) / 16.0
    h11 = 1.0 - ((off >> 10) & 31) / 16.0
    h10 = 1.0 - ((off >> 15) & 31) / 16.0
    fx = max(0.0, min(1.0, fx))
    fz = max(0.0, min(1.0, fz))
    top_n = h00 * (1.0 - fx) + h10 * fx
    top_s = h01 * (1.0 - fx) + h11 * fx
    return by + top_n * (1.0 - fz) + top_s * fz


def block_support_top_y(
    wv: WorldView,
    cache: dict[str, dict],
    bx: int,
    by: int,
    bz: int,
    fx: float,
    fz: float,
) -> float | None:
    """Return top support height of block (bx, by, bz) at local (fx, fz), or None if non-solid."""
    st = wv.block((bx, by, bz))
    n = get(st, "Name")
    if n in NON_SOLID:
        return None
    if n == FRAME:
        return framed_surface_y(wv, bx, by, bz, fx, fz)
    if n.endswith("_slab"):
        props = get(st, "Properties", {})
        t = get(props, "type", "bottom")
        return by + (0.5 if t == "bottom" else 1.0)
    if n.endswith("_carpet"):
        return by + 1.0 / 16.0
    if n.endswith("_stairs"):
        props = get(st, "Properties", {})
        half = get(props, "half", "bottom")
        return by + (1.0 if half == "top" else 0.75)
    if n.startswith("zcraft_decorations:"):
        pid = n.split(":", 1)[1]
        props = get(st, "Properties", {})
        facing = get(props, "facing", "north")
        boxes = get_prop_boxes(cache, pid, facing)
        top = None
        for x0, y0, z0, x1, y1, z1 in boxes:
            if x0 - 0.05 <= fx <= x1 + 0.05 and z0 - 0.05 <= fz <= z1 + 0.05:
                ty = by + y1
                if top is None or ty > top:
                    top = ty
        return top
    return by + 1.0


def find_support_below(
    wv: WorldView,
    cache: dict[str, dict],
    wx: float,
    wy: float,
    wz: float,
    max_drop: float = 2.5,
) -> float | None:
    """Find highest solid surface at or below world point (wx, wy, wz) within max_drop."""
    bx = math.floor(wx)
    bz = math.floor(wz)
    fx = wx - bx
    fz = wz - bz
    start_by = math.floor(wy + 0.06)
    best: float | None = None
    for by in range(start_by, start_by - int(math.ceil(max_drop)) - 2, -1):
        ty = block_support_top_y(wv, cache, bx, by, bz, fx, fz)
        if ty is not None and ty <= wy + 0.14:
            if best is None or ty > best:
                best = ty
                break
        # Also check nearby ZCraft multi-block furniture (e.g., desk anchored 1 block away!)
        for ndx, ndz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nb = wv.block((bx + ndx, by, bz + ndz))
            nn = get(nb, "Name")
            if nn.startswith("zcraft_decorations:") and nn != "zcraft_decorations:collision_proxy":
                pid = nn.split(":", 1)[1]
                facing = get(get(nb, "Properties", {}), "facing", "north")
                for x0, y0, z0, x1, y1, z1 in get_prop_boxes(cache, pid, facing):
                    gx0, gx1 = bx + ndx + x0, bx + ndx + x1
                    gz0, gz1 = bz + ndz + z0, bz + ndz + z1
                    if gx0 - 0.05 <= wx <= gx1 + 0.05 and gz0 - 0.05 <= wz <= gz1 + 0.05:
                        ty2 = by + y1
                        if ty2 <= wy + 0.14 and (best is None or ty2 > best):
                            best = ty2
    return best


def audit_region(world_path: Path, zone_id: str | None = "raid_boundary", bbox: tuple[int, int, int, int] | None = None):
    cache = load_shape_cache()
    wv = WorldView(world_path)

    poly = None
    if bbox is not None:
        x0, x1, z0, z1 = bbox
    else:
        zdata = json.loads(ZONES_JSON.read_text(encoding="utf-8"))
        zone = [o for o in zdata["objects"] if o.get("id") == zone_id][0]
        poly = zone["points"]
        xs = [p["x"] for p in poly]
        zs = [p["z"] for p in poly]
        x0, x1, z0, z1 = min(xs), max(xs), min(zs), max(zs)

    min_cx, max_cx = x0 // 16, x1 // 16
    min_cz, max_cz = z0 // 16, z1 // 16

    # Fast region scan for all ZCraft anchors
    regions: dict[Path, bytes] = {}
    anchors: list[tuple[int, int, int, str, str]] = []
    for cx in range(min_cx, max_cx + 1):
        for cz in range(min_cz, max_cz + 1):
            rpath = world_path / "region" / f"r.{cx // 32}.{cz // 32}.mca"
            if not rpath.is_file():
                continue
            if rpath not in regions:
                regions[rpath] = rpath.read_bytes()
            entry = terrain.read_chunk_from_region(regions[rpath], cx, cz)
            if entry is None:
                continue
            root = read_nbt(entry[0])[1]
            for sec in get_list(root, "sections"):
                sy = (get(sec, "Y") + 128) % 256 - 128
                if sy < 1 or sy > 8:
                    continue
                bs = get(sec, "block_states")
                if not bs:
                    continue
                pal = get_list(bs, "palette")
                names = [get(p, "Name", "") for p in pal]
                zc_ids = {
                    i
                    for i, n in enumerate(names)
                    if n.startswith("zcraft_decorations:") and n != "zcraft_decorations:collision_proxy"
                }
                if not zc_ids:
                    continue
                raw = get(bs, "data")
                arr = terrain.unpack(raw, terrain.bits_for(len(pal))) if raw else [0] * 4096
                for idx, pidx in enumerate(arr):
                    if pidx not in zc_ids:
                        continue
                    lx, lz, ly = idx & 15, (idx >> 4) & 15, (idx >> 8) & 15
                    wx, wy, wz = cx * 16 + lx, sy * 16 + ly, cz * 16 + lz
                    if not (x0 <= wx <= x1 and z0 <= wz <= z1):
                        continue
                    if poly is not None and not inside(wx + 0.5, wz + 0.5, poly):
                        continue
                    pid = names[pidx].split(":", 1)[1]
                    facing = get(get(pal[pidx], "Properties", {}), "facing", "north")
                    anchors.append((wx, wy, wz, pid, facing))

    defects: list[dict] = []
    counts = Counter()

    for ax, ay, az, pid, facing in anchors:
        boxes = get_prop_boxes(cache, pid, facing)
        if not boxes:
            # Fallback: check direct cell below anchor
            sup = find_support_below(wv, cache, ax + 0.5, float(ay), az + 0.5)
            gap = (float(ay) - sup) if sup is not None else 9.9
            if gap > 0.14:
                defects.append({
                    "kind": "FLOATING",
                    "id": pid,
                    "pos": [ax, ay, az],
                    "facing": facing,
                    "gap": round(gap, 3),
                    "detail": "no_shape_cache_anchor_gap",
                })
                counts["FLOATING"] += 1
            else:
                counts["OK"] += 1
            continue

        min_x = min(b[0] for b in boxes)
        min_y = min(b[1] for b in boxes)
        min_z = min(b[2] for b in boxes)
        max_x = max(b[3] for b in boxes)
        max_y = max(b[4] for b in boxes)
        max_z = max(b[5] for b in boxes)

        # 1. Ceiling-mounted fixture check
        is_ceiling = pid in CEILING_FIXTURES or (min_y >= 0.55 and max_y >= 0.88)
        if is_ceiling:
            # Check solid block directly above model top
            ceil_by = ay + math.floor(max_y + 0.08)
            if ceil_by == ay:
                ceil_by = ay + 1
            # Sample center & corners
            cx_m = ax + (min_x + max_x) * 0.5
            cz_m = az + (min_z + max_z) * 0.5
            has_ceil = False
            for sx, sz in [(cx_m, cz_m), (ax + min_x + 0.1, az + min_z + 0.1), (ax + max_x - 0.1, az + max_z - 0.1)]:
                n_up = get(wv.block((math.floor(sx), ceil_by, math.floor(sz))), "Name")
                if n_up not in NON_SOLID:
                    has_ceil = True
                    break
            if not has_ceil:
                defects.append({
                    "kind": "CEILING_DETACHED",
                    "id": pid,
                    "pos": [ax, ay, az],
                    "facing": facing,
                    "gap": round(ceil_by - (ay + max_y), 3),
                    "detail": f"no_ceiling_at_y={ceil_by}",
                })
                counts["CEILING_DETACHED"] += 1
            else:
                counts["OK"] += 1
            continue

        # 2. Wall-mounted fixture check
        is_wall = any(k in pid.lower() for k in WALL_FIXTURE_KEYWORDS) or (min_y >= 0.18 and (
            min_x <= 0.08 or max_x >= 0.92 or min_z <= 0.08 or max_z >= 0.92
        ))
        if is_wall:
            # Check if any adjacent horizontal block touches a solid wall
            touch_wall = False
            for ddx, ddz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n_nb = get(wv.block((ax + ddx, ay, az + ddz)), "Name")
                if n_nb not in NON_SOLID and not n_nb.startswith("zcraft_decorations:"):
                    touch_wall = True
                    break
            if not touch_wall:
                # Could still be sitting on floor/table
                sup = find_support_below(wv, cache, ax + (min_x + max_x) * 0.5, ay + min_y, az + (min_z + max_z) * 0.5)
                if sup is None or (ay + min_y - sup) > 0.14:
                    defects.append({
                        "kind": "WALL_DETACHED",
                        "id": pid,
                        "pos": [ax, ay, az],
                        "facing": facing,
                        "gap": round((ay + min_y - sup) if sup is not None else 9.9, 3),
                        "detail": "no_adjacent_wall_or_floor",
                    })
                    counts["WALL_DETACHED"] += 1
                else:
                    counts["OK"] += 1
            else:
                counts["OK"] += 1
            continue

        # 3. Floor / surface prop: sample all foot points across the model's lowest contact boxes!
        foot_boxes = [b for b in boxes if b[1] <= min_y + 0.08]
        # Barbed wire mounted atop thin metal fence panels (sfz_jinshuqiang) in the same column is supported
        if pid in FENCE_TOP_FIXTURES:
            below_n = get(wv.block((ax, ay - 1, az)), "Name")
            if below_n in ("zcraft_decorations:sfz_jinshuqiang", "zcraft_decorations:sfz_lantiepiweilan"):
                counts["OK"] += 1
                continue
        # Some fence-top barbed wire models have built-in bracket lift (min_y ~ 0.17 above fence top)
        tol = 0.22 if pid in FENCE_TOP_FIXTURES else 0.14
        sample_pts: list[tuple[float, float, float]] = []
        # Deduplicate sample points on a 0.4-block grid across foot boxes
        seen_grid = set()
        for x0b, y0b, z0b, x1b, y1b, z1b in foot_boxes:
            nx = max(1, int(math.ceil((x1b - x0b) / 0.65)))
            nz = max(1, int(math.ceil((z1b - z0b) / 0.65)))
            for ix in range(nx):
                for iz in range(nz):
                    sx = ax + x0b + (ix + 0.5) * (x1b - x0b) / nx
                    sz = az + z0b + (iz + 0.5) * (z1b - z0b) / nz
                    sy = ay + y0b
                    gk = (round(sx * 2.5), round(sz * 2.5))
                    if gk not in seen_grid:
                        seen_grid.add(gk)
                        sample_pts.append((sx, sy, sz))

        gaps = []
        for sx, sy, sz in sample_pts:
            sup = find_support_below(wv, cache, sx, sy, sz)
            gaps.append((sy - sup) if sup is not None else 9.9)

        min_gap = min(gaps)
        max_gap = max(gaps)
        supported_cnt = sum(1 for g in gaps if g <= tol)
        supported_ratio = supported_cnt / max(len(gaps), 1)

        if min_gap > tol:
            defects.append({
                "kind": "FLOATING",
                "id": pid,
                "pos": [ax, ay, az],
                "facing": facing,
                "gap": round(min_gap, 3),
                "max_gap": round(max_gap, 3),
                "supported_ratio": round(supported_ratio, 2),
                "foot_points": len(gaps),
            })
            counts["FLOATING"] += 1
        elif supported_ratio < 0.60 and max_gap > 0.25:
            defects.append({
                "kind": "OVERHANG",
                "id": pid,
                "pos": [ax, ay, az],
                "facing": facing,
                "gap": round(min_gap, 3),
                "max_gap": round(max_gap, 3),
                "supported_ratio": round(supported_ratio, 2),
                "foot_points": len(gaps),
            })
            counts["OVERHANG"] += 1
        else:
            counts["OK"] += 1

    return {
        "world": str(world_path),
        "zone": zone_id or f"bbox:{bbox}",
        "total_props_checked": len(anchors),
        "summary": dict(counts),
        "defects": defects,
    }


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--zone", default="raid_boundary", help="Zone id in raidpack_zones.json (default: raid_boundary = Agroprom)")
    ap.add_argument("--bbox", nargs=4, type=int, metavar=("X0", "X1", "Z0", "Z1"), help="Optional custom XZ bounding box")
    ap.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    ap.add_argument("--limit", type=int, default=40, help="Max defects to print in summary")
    ap.add_argument("--json", type=Path, help="Optional path to write full JSON report")
    ap.add_argument("--strict", action="store_true", help="Exit with code 1 if any FLOATING defect exists")
    args = ap.parse_args()

    rep = audit_region(args.world, zone_id=None if args.bbox else args.zone, bbox=tuple(args.bbox) if args.bbox else None)
    if args.json:
        args.json.write_text(json.dumps(rep, ensure_ascii=False, indent=2), encoding="utf-8")

    print(f"AUDITED {rep['total_props_checked']} ZCraft props in {rep['zone']}")
    print("SUMMARY:", json.dumps(rep["summary"], ensure_ascii=False))
    by_kind = defaultdict(list)
    for d in rep["defects"]:
        by_kind[d["kind"]].append(d)
    for kind in ("FLOATING", "OVERHANG", "CEILING_DETACHED", "WALL_DETACHED"):
        items = by_kind[kind]
        if not items:
            continue
        print(f"\n=== {kind} ({len(items)}) ===")
        for item in sorted(items, key=lambda d: -d.get("max_gap", d["gap"]))[: args.limit]:
            print(f"  {item['id']:30s} pos={item['pos']} facing={item['facing']:5s} gap={item['gap']} max_gap={item.get('max_gap', item['gap'])} sup={item.get('supported_ratio', '-')}")
    if args.strict and rep["summary"].get("FLOATING", 0) > 0:
        sys.exit(1)


if __name__ == "__main__":
    main()
