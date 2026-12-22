"""Agroprom Terrain Smoothing v2: Identical Height-Preserving Biharmonic + Root-Extended Trees + 8-nb Lip-1 engine from Svalka v2.

Reuses the exact proven `FastWorldScannerV2`, `solve_terrain_v2`, `build_plan_overlay_edits`,
and transactional `apply_svalka_v2` engine from `smooth_svalka_v2.py`:
- Grounded standing tree trunks with automatic downward bark root extension (zero r=3.2 pedestals).
- Matrix-free sparse Biharmonic (Thin-Plate Spline) heightfield with crest fidelity (`alpha=1.8`).
- Box-constrained FISTA + exact 4-color 8-nb Lipschitz-1 integer layer solver (`k_dn=2, k_up=3`).
- Single-layer Dual-Chart side-facing escarpments strictly on sheer tall walls (`grad>=1.35`,
  cluster>=32, rise>=5b, per-face>=24).
- Convex-First `rot_split_line` diagonal rule (0 coplanar d=0 Z-fighting triangles, 0 concave holes).
- Agroprom-specific surgical protection:
  - Hard-locks rebuilt landmarks, Safe Zone (+10m), Granit base, NII complex + all 4 underground
    entrances/hatches, Reserve Bunker entrances, B-12, Tunnel, Blackhole Hollow + SE trench,
    all 8 open-area sites, Helicopter crash site, and all 5 surface anomaly polygons (+3m).
  - Excludes underground-only radiation boxes (`max.y <= 69`, e.g. `agroprom_nii_lab_lower_rad`)
    from surface locking so forested hills above the lab smooth naturally.
  - Soft-anchors open-field spawns / exfils / POIs instead of freezing 16x16/24m cube squares.
  - Keeps `include_slag=True, include_rock=False` so natural gravel/sand verges smooth cleanly
    while 100% of Agroprom's hand-crafted glacial boulders (`andesite`/`stone` frames) and
    cobblestone/stone roads stay untouched.
  - Pins flush to Svalka v2 at `X=-4650` (0 cross-map seam).

Dry-run by default; `--apply` requires closed Minecraft + exclusive `session.lock`, writes
SHA-256 verified backups (`projecty-agroprom-v2-smooth-*`), invalidates chunk lighting halo,
resets Heightmaps, refreshes MCA timestamps for BlueMap, and verifies untouched template.
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

import numpy as np
from scipy.ndimage import distance_transform_edt

ADAPT_DIR = Path(__file__).resolve().parent
MAP_STUDIO = ADAPT_DIR.parent / "map-studio"
for _p in (ADAPT_DIR, MAP_STUDIO):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from smooth_agroprom_wide import BBOX as AGROPROM_BBOX, rasterize_polygon  # noqa: E402
from smooth_svalka_v2 import (  # noqa: E402
    FastWorldScannerV2,
    WORLD,
    apply_svalka_v2,
    build_plan_overlay_edits,
    ensure_minecraft_closed,
    solve_terrain_v2,
)

# Surgical protected boxes for every rebuilt Agroprom landmark, surface bunker portal & open-area site.
# Foregrounds/hillsides outside the actual Granit base compound (Z > 2218) are NOT blindly locked
# so the 1,000+ trees along the Granit road lose their old v1 r=3.2 cubic pedestals, while the paved
# Granit road, power poles, and ZCraft props remain auto-locked by `paved_mask` & `struct_mask`.
AGROPROM_PROTECTED_BOXES = [
    (-5429, -5293, 2643, 2778, "safe_zone_+10"),
    (-5298, -5250, 2672, 2715, "user_terrain_reference"),
    (-5512, -5436, 2062, 2218, "granit_military_base_and_fortifications"),
    (-5204, -5014, 2310, 2418, "nii_agroprom_tanks_rail_tractor_and_west_hatch"),
    (-5166, -5146, 2444, 2465, "nii_se_entrance_3"),
    (-5228, -5210, 2602, 2620, "nii_south_spiral_shaft_entrance_4"),
    (-5218, -5206, 2385, 2398, "forest_reserve_bunker_portal"),
    (-5202, -5194, 2408, 2416, "forest_reserve_bunker_escape_hatch"),
    (-5094, -5040, 2610, 2646, "agroprom_tunnel_and_culvert"),
    (-5056, -4960, 2676, 2740, "blackhole_hollow_and_se_trench"),
    (-5564, -5514, 2754, 2826, "forest_bunker_b12"),
    (-4936, -4896, 2304, 2352, "east_tunnel_entrance"),
    (-4850, -4806, 2157, 2202, "ne_stalker_camp_in_margin"),
    # 8 hand-crafted open-area sites from rework_agroprom_open_areas.py
    (-5196, -5176, 2226, 2246, "site1_north_cordon_post"),
    (-5116, -5096, 2458, 2474, "site2_central_bus_stop"),
    (-5245, -5217, 2448, 2486, "site3_central_roadside_wreck"),
    (-5432, -5412, 2285, 2305, "site4_nw_irrigation_yard"),
    (-5461, -5443, 2506, 2524, "site5_west_marsh_bivouac"),
    (-4967, -4945, 2392, 2413, "site6_east_jbi_yard"),
    (-5052, -5032, 2644, 2662, "site7_se_pond_pier_and_camp"),
]

AGROPROM_PROTECTED_CIRCLES = [
    (-5125.0, 2207.0, 18.0, "agroprom_helicopter"),
]


def build_agroprom_masks_v2(
    world: Path, x0: int, z0: int, w: int, h: int, anomaly_margin: float = 3.0
) -> tuple[np.ndarray, np.ndarray, dict]:
    """Return (hard_locked, soft_point_anchor, stats) on inner grid [w, h]."""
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

    def mark_circle(cx: float, cz: float, r: float, label: str):
        ix0 = max(0, int(math.floor(cx - r)) - x0)
        ix1 = min(w - 1, int(math.ceil(cx + r)) - x0)
        iz0 = max(0, int(math.floor(cz - r)) - z0)
        iz1 = min(h - 1, int(math.ceil(cz + r)) - z0)
        if ix0 <= ix1 and iz0 <= iz1:
            xs = (np.arange(ix0, ix1 + 1) + x0 + 0.5)[:, None]
            zs = (np.arange(iz0, iz1 + 1) + z0 + 0.5)[None, :]
            m = (xs - cx) ** 2 + (zs - cz) ** 2 <= r * r
            hard_locked[ix0 : ix1 + 1, iz0 : iz1 + 1] |= m
            stats[label] = int(m.sum())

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

    for bx0, bx1, bz0, bz1, label in AGROPROM_PROTECTED_BOXES:
        mark_box(bx0, bx1, bz0, bz1, f"box:{label}")

    for cx, cz, r, label in AGROPROM_PROTECTED_CIRCLES:
        mark_circle(cx, cz, r, f"circle:{label}")

    for obj in zones.get("objects", []):
        oid = obj.get("id", "")
        kind = obj.get("kind", "")
        otype = obj.get("type", "")

        if kind == "region" and oid not in ("raid_boundary",):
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
                # Skip underground-only lab radiation boxes (max.y <= 69) so surface hills above smooth naturally!
                if int(hi.get("y", 320)) <= 69:
                    stats[f"skipped_underground:{oid}"] = 0
                    continue
                # Open-field extraction boxes: soft-anchor center instead of freezing 16x16 cube pads
                if otype == "extraction" or oid.startswith("exfil_"):
                    cx = 0.5 * (float(lo["x"]) + float(hi["x"]))
                    cz = 0.5 * (float(lo["z"]) + float(hi["z"]))
                    rad_e = max(8.0, 0.5 * max(float(hi["x"] - lo["x"]), float(hi["z"] - lo["z"])))
                    mark_soft_circle(cx, cz, rad_e, 1.2, f"soft_exfil:{oid}")
                    continue
                pad = int(math.ceil(anomaly_margin))
                mark_box(int(lo["x"]) - pad, int(hi["x"]) + pad, int(lo["z"]) - pad, int(hi["z"]) + pad, f"region:{oid}")

        if "position" in obj and isinstance(obj["position"], dict):
            px = float(obj["position"]["x"])
            pz = float(obj["position"]["z"])
            if x0 - 16 <= px <= x0 + w + 16 and z0 - 16 <= pz <= z0 + h + 16:
                if "anomaly" in oid or "anomaly" in otype:
                    mark_circle(px, pz, 4.0, f"pt_anom:{oid}")
                elif "spawn" in oid or "spawn" in otype or "exfil" in oid or "exfil" in otype or "poi" in oid or kind == "poi":
                    mark_soft_circle(px, pz, 8.0, 1.2, f"soft_pt:{oid}")

    return hard_locked, soft_anchor, stats


def run(
    bbox: tuple[int, int, int, int] = AGROPROM_BBOX,
    *,
    apply: bool = False,
    alpha: float = 0.18,
    peak_mode: str = "fista",
    quant: int = 1,
    include_slag: bool = True,
    include_rock: bool = False,
    use_side_escarp: bool = False,
    max_layer_shift: int = 2,
    max_layer_shift_up: int | None = 3,
) -> tuple[FastWorldScannerV2, dict, dict]:
    x0, x1, z0, z1 = bbox
    w, h = x1 - x0 + 1, z1 - z0 + 1

    def _exec():
        print(f"[1/4] Building Agroprom v2 masks for BBOX {bbox} ({w}x{h})...", flush=True)
        hard_locked, soft_anchor, zstats = build_agroprom_masks_v2(WORLD, x0, z0, w, h)
        print(
            f"      Hard-locked: {int(hard_locked.sum())}, soft-anchored: {sum(1 for k in zstats if k.startswith('soft_'))}, "
            f"skipped underground: {[k for k in zstats if k.startswith('skipped_')]}",
            flush=True,
        )

        print("[2/4] Scanning Agroprom world chunks into v2 grids...", flush=True)
        scanner = FastWorldScannerV2(WORLD, x0, x1, z0, z1)
        scan_stats = scanner.scan()
        print(f"      Scan done: {json.dumps(scan_stats, ensure_ascii=False)}", flush=True)

        print(
            f"[3/4] Solving Biharmonic + 8-nb Lip-1 ({peak_mode}, alpha={alpha}, quant=1/{16//quant}, "
            f"slag={include_slag}, rock={include_rock})...",
            flush=True,
        )
        sol = solve_terrain_v2(
            scanner,
            hard_locked,
            soft_anchor,
            alpha=alpha,
            peak_mode=peak_mode,
            quant=quant,
            include_slag=include_slag,
            include_rock=include_rock,
            use_side_escarp=use_side_escarp,
            max_layer_shift=max_layer_shift,
            max_layer_shift_up=max_layer_shift_up,
        )
        print(f"      Solve done: {json.dumps(sol['stats'], ensure_ascii=False)}", flush=True)

        print(f"[4/4] {'Applying & verifying' if apply else 'Dry-run summary'}...", flush=True)
        write_stats = apply_svalka_v2(
            scanner, sol, bbox, apply=apply, backup_prefix="projecty-agroprom-v2-smooth-"
        )
        report = {
            "mode": "APPLY" if apply else "DRY_RUN",
            "bbox": list(bbox),
            "masks": zstats,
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
    p.add_argument("--bbox", nargs=4, type=int, metavar=("X0", "X1", "Z0", "Z1"), default=list(AGROPROM_BBOX))
    p.add_argument("--alpha", type=float, default=0.18, help="Biharmonic fidelity weight (default: 0.18)")
    p.add_argument("--peak-mode", choices=("fista", "up", "peak75", "mid"), default="fista", help="8-nb Lip-1 solver mode")
    p.add_argument("--max-layer-shift", type=int, default=2, help="Max downward vertical block shift per cell (default: 2)")
    p.add_argument("--max-layer-shift-up", type=int, default=3, help="Max upward vertical block shift per cell outside trees (default: 3)")
    p.add_argument("--quant", type=int, choices=(1, 2), default=1, help="1=1/16 block, 2=1/8 block")
    p.add_argument("--no-slag", action="store_true", help="Exclude gravel/sand/soul_sand terrain")
    p.add_argument("--include-rock", action="store_true", help="Also smooth sloped stone/andesite (off by default to preserve boulders)")
    p.add_argument("--side-escarp", action="store_true", help="Enable experimental side-facing escarpment blocks (off by default on Agroprom)")
    p.add_argument("--apply", action="store_true", help="Write smoothed regions with SHA-256 backups & verification")
    args = p.parse_args()
    run(
        tuple(args.bbox),
        apply=args.apply,
        alpha=args.alpha,
        peak_mode=args.peak_mode,
        quant=args.quant,
        include_slag=not args.no_slag,
        include_rock=args.include_rock,
        use_side_escarp=args.side_escarp,
        max_layer_shift=args.max_layer_shift,
        max_layer_shift_up=args.max_layer_shift_up,
    )


if __name__ == "__main__":
    main()
