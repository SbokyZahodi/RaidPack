"""Place pure, non-mixed static anomaly clusters throughout NII Agroprom Underground Lab
in saves/projecty-world/data/project_y_anomaly_placements.dat.

Pure-section assignment (ZERO mixing of anomaly types within any section):
  1. LIGHTER  (Жарка)    — Substation 4A (overheated power/turbine hall) [5]
  2. KISSEL   (Кисель)   — Central Test Hall 4B (breached containment/spills) +
                           South Quarantine Corridor & Medbay 6A          [7]
  3. CAROUSEL (Карусель) — Storage 4C (wide aisles/loading zone) +
                           Far South Control Hall & KPP                   [7]
  4. STEAM    (Пар)      — Part 1 East Pump Hall + 92m Drainage Gallery +
                           108m Lower East Tunnel (pipe/drainage lines)   [10]

Preserves 100% of existing non-lab anomalies in project_y_anomaly_placements.dat.
Dry-run by default; pass --apply with Minecraft closed to write atomically with
session.lock, SHA-256 backup in _dev/backups/, and full NBT read-back verification.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
    AIR,
    INSTANCE,
    WorldView,
    digest,
)
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
import fix_nii_lab_strelok_pass_b as pass_b  # noqa: E402

WORLD = INSTANCE / "saves" / "projecty-world"
PLACEMENTS_PATH = WORLD / "data" / "project_y_anomaly_placements.dat"
ZONES_JSON = Path(__file__).resolve().parents[3] / "maps" / "stalwar-1.20.1" / "zones" / "raidpack_zones.json"
BACKUP_ROOT = Path(__file__).resolve().parents[2] / "backups"

NON_FLOOR = AIR | {
    "minecraft:water",
    "minecraft:iron_bars",
    "minecraft:ladder",
    "raidpack:bunker_cable",
}

# Desired pure-section placements: (id_suffix, anomaly_type, section_tag, target_ground_xyz)
PLANNED_SPOTS: list[tuple[str, str, str, tuple[int, int, int]]] = [
    # --- 1. LIGHTER (Жарка) — Substation 4A ONLY ---
    ("4a_01", "lighter", "substation_4a", (-5286, 48, 2401)),
    ("4a_02", "lighter", "substation_4a", (-5270, 48, 2396)),
    ("4a_03", "lighter", "substation_4a", (-5268, 48, 2413)),
    ("4a_04", "lighter", "substation_4a", (-5286, 48, 2418)),
    ("4a_05", "lighter", "substation_4a", (-5275, 48, 2421)),

    # --- 2. KISSEL (Кисель) — Central Test Hall 4B + Quarantine Corridor & Medbay 6A ---
    ("4b_01", "kissel", "test_hall_4b", (-5271, 48, 2437)),
    ("4b_02", "kissel", "test_hall_4b", (-5289, 48, 2436)),
    ("4b_03", "kissel", "test_hall_4b", (-5296, 48, 2448)),
    ("4b_04", "kissel", "test_hall_4b", (-5276, 48, 2454)),
    ("med_01", "kissel", "quarantine_med", (-5282, 48, 2506)),
    ("med_02", "kissel", "quarantine_med", (-5282, 48, 2530)),
    ("med_03", "kissel", "quarantine_med", (-5259, 48, 2539)),

    # --- 3. CAROUSEL (Карусель) — Storage 4C + Far South Control Hall ---
    ("4c_01", "carousel", "storage_4c", (-5303, 48, 2469)),
    ("4c_02", "carousel", "storage_4c", (-5296, 48, 2483)),
    ("4c_03", "carousel", "storage_4c", (-5272, 48, 2478)),
    ("south_01", "carousel", "far_south", (-5274, 48, 2562)),
    ("south_02", "carousel", "far_south", (-5264, 48, 2584)),
    ("south_03", "carousel", "far_south", (-5241, 48, 2588)),
    ("south_04", "carousel", "far_south", (-5231, 48, 2597)),

    # --- 4. STEAM (Пар) — Part 1 Pump Hall + 92m Drainage Gallery + 108m East Tunnel ---
    ("p1_01", "steam", "part1_pump", (-5161, 61, 2352)),
    ("p1_02", "steam", "part1_pump", (-5159, 61, 2365)),
    ("gal_01", "steam", "drainage_92m", (-5149, 63, 2398)),
    ("gal_02", "steam", "drainage_92m", (-5148, 63, 2421)),
    ("gal_03", "steam", "drainage_92m", (-5149, 63, 2443)),
    ("etun_01", "steam", "east_tunnel", (-5250, 48, 2453)),
    ("etun_02", "steam", "east_tunnel", (-5233, 48, 2463)),
    ("etun_03", "steam", "east_tunnel", (-5213, 48, 2466)),
    ("etun_04", "steam", "east_tunnel", (-5196, 48, 2458)),
    ("etun_05", "steam", "east_tunnel", (-5178, 48, 2456)),
]

# Keep anomalies well clear of vault doors, ladder shafts, and spiral staircases
FORBIDDEN_BOXES = [
    # Locked vault doors & safes
    (-5175, -5167, 60, 65, 2341, 2347),
    (-5174, -5166, 60, 65, 2365, 2372),
    # West Spiral Tower
    (-5200, -5192, 48, 72, 2352, 2360),
    # Strelok Ladder Shaft
    (-5234, -5228, 48, 58, 2519, 2525),
    # Entrance #3 Ladder Shaft
    (-5160, -5152, 48, 74, 2453, 2461),
    # South Spiral Shaft
    (-5225, -5212, 48, 78, 2603, 2616),
    # Decontamination Airlock narrow doors
    (-5286, -5277, 48, 53, 2515, 2525),
    # Far South KPP main airlock arch
    (-5251, -5245, 48, 53, 2582, 2589),
]


def is_forbidden(x: int, y: int, z: int) -> bool:
    for x0, x1, y0, y1, z0, z1 in FORBIDDEN_BOXES:
        if x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1:
            return True
    return False


def load_safe_and_exfil_boxes() -> list[tuple[str, int, int, int, int, int, int]]:
    if not ZONES_JSON.exists():
        return []
    data = json.loads(ZONES_JSON.read_text(encoding="utf-8"))
    out = []
    for obj in data.get("objects", []):
        if obj.get("dimensionId") != "minecraft:overworld":
            continue
        t = str(obj.get("type", "")).lower()
        oid = str(obj.get("id", "")).lower()
        if any(k in t or k in oid for k in ("safe", "exfil", "extract", "spawn")):
            lo, hi = obj.get("min"), obj.get("max")
            if lo and hi:
                out.append((obj["id"], lo["x"], hi["x"], lo["y"], hi["y"], lo["z"], hi["z"]))
    return out


def spot_valid(view: WorldView, gx: int, gy: int, gz: int) -> tuple[bool, int]:
    if is_forbidden(gx, gy, gz):
        return False, 0
    fn = get(view.block((gx, gy, gz)), "Name")
    if fn in NON_FLOOR or fn.startswith("zcraft_decorations:") or "stairs" in fn:
        return False, 0
    for dy in (1, 2):
        if get(view.block((gx, gy + dy, gz)), "Name") not in AIR:
            return False, 0
    air3 = 0
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            if get(view.block((gx + dx, gy + 1, gz + dz)), "Name") in AIR:
                air3 += 1
    return air3 >= 6, air3


def resolve_spot(view: WorldView, target: tuple[int, int, int]) -> tuple[int, int, int]:
    tx, ty, tz = target
    ok, _ = spot_valid(view, tx, ty, tz)
    if ok:
        return target
    # Search nearest valid spot within radius 3 on the same floor level
    best = None
    for r in range(1, 4):
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if abs(dx) != r and abs(dz) != r:
                    continue
                cand = (tx + dx, ty, tz + dz)
                ok2, air3 = spot_valid(view, *cand)
                if ok2:
                    score = (dx * dx + dz * dz, -air3)
                    if best is None or score < best[0]:
                        best = (score, cand)
        if best is not None:
            return best[1]
    raise RuntimeError(f"Could not find valid open floor spot near {target}")


def make_region_tag(anom_id: str, anom_type: str, ground: tuple[int, int, int]) -> dict:
    gx, gy, gz = ground
    return {
        "id": (8, anom_id),
        "type": (8, f"anomaly_{anom_type}"),
        "dimension": (8, "minecraft:overworld"),
        "min": (10, {"x": (3, gx - 1), "y": (3, gy), "z": (3, gz - 1)}),
        "max": (10, {"x": (3, gx + 1), "y": (3, gy + 1), "z": (3, gz + 1)}),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()

    view = WorldView(WORLD)
    safe_exfil = load_safe_and_exfil_boxes()

    resolved: list[tuple[str, str, str, tuple[int, int, int]]] = []
    for suffix, atype, section, target in PLANNED_SPOTS:
        pos = resolve_spot(view, target)
        gx, gy, gz = pos
        # Check no overlap with safe/exfil zones
        for zid, x0, x1, y0, y1, z0, z1 in safe_exfil:
            if (gx + 1 >= x0 and gx - 1 <= x1 and
                    gy + 1 >= y0 and gy <= y1 and
                    gz + 1 >= z0 and gz - 1 <= z1):
                raise AssertionError(f"Anomaly {suffix} at {pos} overlaps zone {zid}")
        resolved.append((f"anomaly_{atype}_nii_lab_{suffix}", atype, section, pos))

    # Assert pure sections (zero mixing within any section tag)
    sec_types: dict[str, set[str]] = {}
    for _, atype, sec, _ in resolved:
        sec_types.setdefault(sec, set()).add(atype)
    for sec, types in sec_types.items():
        if len(types) != 1:
            raise AssertionError(f"Mixed anomaly types in section {sec}: {types}")

    # Assert minimum spacing between any two placed anomalies (>=5 blocks on same Y)
    for i in range(len(resolved)):
        id1, t1, _, (x1, y1, z1) = resolved[i]
        for j in range(i + 1, len(resolved)):
            id2, t2, _, (x2, y2, z2) = resolved[j]
            if abs(y1 - y2) <= 2:
                d2 = (x1 - x2) ** 2 + (z1 - z2) ** 2
                if d2 < 25:
                    raise AssertionError(f"Anomalies too close (<5m): {id1}({x1},{y1},{z1}) & {id2}({x2},{y2},{z2})")

    # Load existing SavedData
    if PLACEMENTS_PATH.exists():
        orig_bytes = PLACEMENTS_PATH.read_bytes()
        root_name, root = read_nbt(gzip.decompress(orig_bytes))
        existing = get_list(get(root, "data"), "anomalies")
    else:
        orig_bytes = None
        root_name = ""
        root = {
            "DataVersion": (3, 3465),
            "data": (10, {"anomalies": (9, (10, []))}),
        }
        existing = []

    kept = [a for a in existing if "_nii_lab_" not in get(a, "id", "")]
    new_tags = [make_region_tag(aid, atype, pos) for aid, atype, _, pos in resolved]
    merged = kept + new_tags

    by_type = Counter(atype for _, atype, _, _ in resolved)
    print(f"NII Lab Static Anomaly Placement ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  Existing preserved: {len(kept)}, New lab anomalies: {len(new_tags)}, Total: {len(merged)}")
    print(f"  By type (pure sections, 0 mixing): {dict(by_type)}")
    for aid, atype, sec, pos in resolved:
        print(f"    {aid:32s} [{sec:15s}] ground={pos}")

    if not args.apply:
        print("DRY-RUN PASS! Run with --apply to write safely.")
        return

    lock_fd = pass_b.acquire_session_lock(WORLD)
    try:
        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUP_ROOT / f"nii-lab-anomalies-{stamp}"
        bdir.mkdir(parents=True, exist_ok=True)
        if orig_bytes is not None:
            dst = bdir / PLACEMENTS_PATH.name
            dst.write_bytes(orig_bytes)
            before_hash = digest(dst)
        else:
            before_hash = None

        root["data"][1]["anomalies"] = (9, (10, merged))
        raw = write_nbt(root_name, root)
        gz_out = gzip.compress(raw)

        PLACEMENTS_PATH.parent.mkdir(parents=True, exist_ok=True)
        tmp_path = PLACEMENTS_PATH.with_suffix(".dat.tmp")
        tmp_path.write_bytes(gz_out)
        os.replace(tmp_path, PLACEMENTS_PATH)
        after_hash = digest(PLACEMENTS_PATH)

        (bdir / "manifest.json").write_text(
            json.dumps(
                {
                    "created_utc": stamp,
                    "file": str(PLACEMENTS_PATH),
                    "before_sha256": before_hash,
                    "after_sha256": after_hash,
                    "kept": len(kept),
                    "added": len(new_tags),
                    "total": len(merged),
                },
                indent=2,
            ),
            encoding="utf-8",
        )
    finally:
        pass_b.release_session_lock(lock_fd)

    # Read-back verification
    rb_name, rb_root = read_nbt(gzip.decompress(PLACEMENTS_PATH.read_bytes()))
    rb_list = get_list(get(rb_root, "data"), "anomalies")
    assert len(rb_list) == len(merged), f"Read-back count mismatch: {len(rb_list)} vs {len(merged)}"
    rb_ids = {get(a, "id") for a in rb_list}
    for aid, _, _, _ in resolved:
        assert aid in rb_ids, f"Missing anomaly after read-back: {aid}"
    print(f"APPLIED & READ-BACK VERIFIED! Total anomalies={len(rb_list)}, Backup={bdir}")


if __name__ == "__main__":
    main()
