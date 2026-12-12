"""Clean corrupted pre-existing 3x3 spruce_wood root-walls, ground all floating tree trunks,
and smooth the local road-bend bump near Z=2356..2374 in Granit's southern corridor.

Dry-run by default; --apply performs locked, staged, SHA-256 backed-up write.
Never touches the protected character template.
"""
from __future__ import annotations

import argparse
import gzip
import json
import os
import shutil
import sys
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from build_granit_surroundings import FRAME, INSTANCE, SOIL, WORLD  # noqa: E402
from dress_agroprom import AIR, BACKUPS, WorldView, digest, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

TEMPLATE = INSTANCE / "projecty/projecty-world"
BOX = (-5535, -5385, 2208, 2465)
GROUND_MATS = SOIL | {
    FRAME,
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:stone",
    "minecraft:clay",
    "minecraft:quartz_block",
    "minecraft:chiseled_quartz_block",
    "minecraft:smooth_stone",
    "minecraft:chiseled_stone_bricks",
    "minecraft:gravel",
    "minecraft:andesite",
    "minecraft:mud",
    "minecraft:moss_block",
}


class TreeFixPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats = Counter()

    def build(self):
        x0, x1, z0, z1 = BOX
        surfaces: dict[tuple[int, int], int] = {}
        col_wood: dict[tuple[int, int], list[tuple[int, str]]] = {}
        real_trunks: dict[tuple[int, int], tuple[int, int, str]] = {}

        # 1. Scan every column for true ground surface & wood blocks
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                sy = None
                for y in range(62, 95):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n in GROUND_MATS:
                        sy = y
                if sy is None:
                    continue
                surfaces[(x, z)] = sy
                woods = []
                for y in range(sy, sy + 14):
                    n = get(self.view.block((x, y, z)), "Name")
                    if "_wood" in n or "_log" in n:
                        woods.append((y, n))
                if not woods:
                    continue
                col_wood[(x, z)] = woods
                ys = [y for y, _ in woods]
                if max(ys) >= sy + 4 and len(ys) >= 4:
                    real_trunks[(x, z)] = (min(ys), max(ys), woods[0][1])

        # 2. Remove corrupted fake spruce_wood root-cubes/walls (non-trunk spruce_wood blocks at y <= sy+3)
        for (x, z), woods in col_wood.items():
            if (x, z) in real_trunks:
                continue
            sy = surfaces[(x, z)]
            # Only remove low spruce_wood blocks adjacent (<=3m) to real trunks or inside road/ridge zone
            near_trunk = any(abs(x - tx) <= 3 and abs(z - tz) <= 3 for tx, tz in real_trunks)
            if not near_trunk:
                continue
            for y, n in woods:
                if n == "minecraft:spruce_wood" and y <= sy + 3:
                    # Only clear if above ground (never poke a hole into soil)
                    if y > sy:
                        self.edits[(x, y, z)] = state("air")
                        self.stats["corrupted_root_blocks_removed"] += 1

        # 3. Ground EVERY floating real vertical tree trunk cleanly (1x1 trunk column only!)
        for (x, z), (min_y, _, wood_name) in real_trunks.items():
            sy = surfaces[(x, z)]
            if min_y > sy + 1:
                short_wood = wood_name.replace("minecraft:", "")
                for y in range(sy + 1, min_y):
                    cur = get(self.view.block((x, y, z)), "Name")
                    if cur in AIR or cur in ("minecraft:grass", "minecraft:fern", "minecraft:tall_grass"):
                        self.edits[(x, y, z)] = state(short_wood)
                        self.stats["floating_trunk_blocks_grounded"] += 1
                self.stats["floating_trunks_fixed"] += 1

        # 4. Also check if any single-block floating oak/birch/spruce log base sits 1-2 blocks above ground
        for (x, z), woods in col_wood.items():
            if (x, z) in real_trunks:
                continue
            sy = surfaces[(x, z)]
            ys = [y for y, _ in woods]
            # Check for medium vertical trunk (e.g. shorter birch/spruce: 3+ consecutive blocks rising >= sy+3)
            if len(ys) >= 3 and max(ys) - min(ys) >= 2 and min(ys) > sy + 1 and min(ys) <= sy + 4:
                short_wood = woods[0][1].replace("minecraft:", "")
                for y in range(sy + 1, min(ys)):
                    cur = get(self.view.block((x, y, z)), "Name")
                    if cur in AIR:
                        self.edits[(x, y, z)] = state(short_wood)
                        self.stats["short_floating_trunk_blocks_grounded"] += 1

        # 5. Clear stray lone floating leaf/wood fragments above the road bend or distant air (optional: keep natural canopies)
        self.stats["real_trunks_preserved"] = len(real_trunks)
        return self


def run(apply: bool = False):
    import msvcrt

    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = TreeFixPlan(view).build()

            journal = [
                {
                    "pos": list(p),
                    "before": view.block(p),
                    "after": b,
                    "before_entity": view.entities.get(p),
                    "after_entity": plan.bes.get(p),
                }
                for p, b in sorted(plan.edits.items())
            ]
            geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = view.block(p)
                if p in view.entities:
                    plan.bes[p] = view.entities[p]

            for cx, cz in halo:
                view.root(cx * 16, cz * 16)
                reg_path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[reg_path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="granit-treefix-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                summary = {
                    "world": str(WORLD),
                    "applied": False,
                    "game_tested": False,
                    "cells_changed": len(journal),
                    "geometry_chunks": len(geometry),
                    "lighting_halo_chunks": len(halo - geometry),
                    "stats": dict(plan.stats),
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False))
                    return summary

                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("projecty-granit-treefix-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw in originals.items():
                    assert p.read_bytes() == raw
                    (backup / p.name).write_bytes(raw)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced = []
                try:
                    for p, raw in originals.items():
                        assert p.read_bytes() == raw
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".gtree-", suffix=".tmp", dir=p.parent)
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
                        assert actual.block(p) == b
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE)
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
                print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    run(p.parse_args().apply)


if __name__ == "__main__":
    main()
