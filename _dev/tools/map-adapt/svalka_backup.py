"""Create a verified backup of the working world before the Svalka rebuild.

Copies the whole ``saves/projecty-world`` folder (the rollback point and the
reference state for the smooth fitter) plus a SHA-256 manifest of every copied
file and a targeted copy of the region files that the Svalka build touches.

Usage:
    py -3.13 svalka_backup.py --world <path> --out <backup dir>
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import time
from datetime import datetime
from pathlib import Path


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--regions", default="",
                        help="comma separated region file names for the targeted copy")
    args = parser.parse_args()

    world = Path(args.world).resolve()
    out = Path(args.out).resolve()
    if out.exists():
        raise SystemExit(f"Backup target already exists: {out}")
    out.mkdir(parents=True)
    snapshot = out / "world-snapshot"
    started = datetime.now().isoformat(timespec="seconds")
    shutil.copytree(world, snapshot, ignore=shutil.ignore_patterns("session.lock"))
    files = [p for p in snapshot.rglob("*") if p.is_file()]
    manifest = []
    for path in files:
        manifest.append({
            "path": str(path.relative_to(snapshot)).replace("\\", "/"),
            "bytes": path.stat().st_size,
            "sha256": digest(path),
        })
    total = sum(item["bytes"] for item in manifest)
    (out / "SHA256SUMS.json").write_text(json.dumps(manifest, indent=1), encoding="utf-8")
    (out / "SHA256SUMS.txt").write_text(
        "".join(f"{item['sha256']}  {item['path']}\n" for item in manifest), encoding="utf-8")

    targeted = []
    if args.regions:
        region_dir = out / "region"
        region_dir.mkdir(exist_ok=True)
        for name in args.regions.split(","):
            name = name.strip()
            if not name:
                continue
            source = world / "region" / name
            if not source.is_file():
                raise SystemExit(f"Missing region file: {source}")
            shutil.copy2(source, region_dir / name)
            targeted.append({
                "name": name,
                "bytes": source.stat().st_size,
                "sha256": digest(source),
            })
    report = {
        "world": str(world),
        "backup": str(out),
        "snapshot": str(snapshot),
        "started": started,
        "finished": datetime.now().isoformat(timespec="seconds"),
        "files": len(manifest),
        "bytes": total,
        "targeted_regions": targeted,
        "note": "session.lock is a transient OS lock and is intentionally not copied.",
    }
    (out / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(json.dumps({k: v for k, v in report.items() if k != "targeted_regions"},
                     ensure_ascii=False, indent=2))
    print("targeted regions:", len(targeted))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
