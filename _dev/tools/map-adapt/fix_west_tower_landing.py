"""Fix the 2 visual stop-defects caught by the independent critic on the West Spiral Tower
upper landing (-5196..-5194, Y=61..66, Z=2354..2357):
  1. Remove the dangling vertical raidpack:bunker_cable stub at (-5196, 62..66, 2354).
  2. Remove the 3-block iron_bars box in the middle of the landing (-5196,62,2355),
     (-5195,62,2355), (-5195,62,2356) that pinched the staircase entrance into a 1-block slit.
  3. Close the unsafe open drop on the south edge (Z=2357, X=-5196..-5195) with top slabs
     at Y=61 and a connected safety railing of iron_bars at Y=62 from east wall (-5194)
     to the central pillar (-5196, 62, 2356).
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shutil
import tempfile

from build_b12_locked_storage import (
    BACKUPS_DIR,
    WORLD,
    acquire_session_lock,
    patch_mca_timestamps,
    release_session_lock,
)
from dress_agroprom import AIR, WorldView, digest, stage_plan, state
from nbtlib import get


class MiniPlan:
    def __init__(self, view: WorldView) -> None:
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.cleared_bes: set[tuple[int, int, int]] = set()
        self.chunks_touched: set[tuple[int, int]] = set()

    def set(self, pos: tuple[int, int, int], blk: dict) -> None:
        self.edits[pos] = blk
        self.chunks_touched.add((pos[0] // 16, pos[2] // 16))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = MiniPlan(view)

    air_block = state("minecraft:air")
    # 1. Remove dangling vertical cable stub above stairs
    for y in range(62, 67):
        pos = (-5196, y, 2354)
        if get(view.block(pos), "Name") == "raidpack:bunker_cable":
            plan.set(pos, air_block)

    # 2. Remove obstructing center railing box on Y=62
    for pos in [(-5196, 62, 2355), (-5195, 62, 2355), (-5195, 62, 2356)]:
        if get(view.block(pos), "Name") == "minecraft:iron_bars":
            plan.set(pos, air_block)

    # 3. Protect south edge drop (Z=2357, X=-5196..-5195) cleanly without narrowing the stairs
    slab_top = state("minecraft:stone_brick_slab", type="top", waterlogged="false")
    plan.set((-5195, 61, 2357), slab_top)
    plan.set((-5196, 61, 2357), slab_top)
    plan.set((-5195, 62, 2357), state("minecraft:iron_bars", north="false", south="false", east="true", west="true", waterlogged="false"))
    plan.set((-5196, 62, 2357), state("minecraft:iron_bars", north="true", south="false", east="true", west="false", waterlogged="false"))

    print(f"Planned {len(plan.edits)} edits across chunks {sorted(plan.chunks_touched)}")
    if not args.apply:
        print("DRY-RUN complete.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"fix-west-tower-{ts}"
        (bdir / "region").mkdir(parents=True, exist_ok=True)
        regions = {(cx // 32, cz // 32) for cx, cz in plan.chunks_touched}
        before_hashes = {}
        for rx, rz in sorted(regions):
            rname = f"r.{rx}.{rz}.mca"
            src = WORLD / "region" / rname
            shutil.copy2(src, bdir / "region" / rname)
            before_hashes[rname] = digest(src)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            paths, _ = stage_plan(plan, tmp_dir, compact_palette=True)
            after_hashes = {}
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = tmp_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in plan.chunks_touched if cx // 32 == rx and cz // 32 == rz}
                patch_mca_timestamps(staged_file, r_chunks)
                target = WORLD / "region" / rname
                if digest(target) != before_hashes[rname]:
                    raise RuntimeError(f"Region {rname} changed externally!")
                tmp_target = target.with_suffix(".mca.tmp")
                shutil.copy2(staged_file, tmp_target)
                os.replace(tmp_target, target)
                after_hashes[rname] = digest(target)

        verify = WorldView(WORLD)
        for pos, expected in plan.edits.items():
            assert verify.block(pos) == expected, f"Mismatch at {pos}"
        (bdir / "report.json").write_text(json.dumps({
            "timestamp_utc": ts,
            "edited_cells": len(plan.edits),
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
        }, indent=2), encoding="utf-8")
        print(f"APPLIED & VERIFIED {len(plan.edits)} blocks. Backup: {bdir}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
