"""Restore the Blackhole Hollow area (X -5054..-4962, Z 2678..2737) back to a clean,
unmodified smooth grass meadow with zero pits, zero props, and zero structures.

Selectively copies blocks & BlockEntities inside the exact meadow box from the
pre-anomaly backup of r.-10.5.mca (post-Agroprom-wide-smoothing), leaving Carousel,
Steam, and all other Agroprom changes 100% untouched.
"""
from __future__ import annotations

import argparse
import copy
import json
import os
import shutil
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
BACKUPS = Path(__file__).resolve().parents[2] / "backups"
SRC_REGION = BACKUPS / "projecty-agroprom-anomalies-20261209T105742Z/r.-10.5.mca"
BOX = (-5054, -4962, 52, 98, 2678, 2737)


def read_backup_blocks(region_path: Path, box: tuple[int, int, int, int, int, int]):
    x0, x1, y0, y1, z0, z1 = box
    raw_reg = region_path.read_bytes()
    blocks = {}
    bes = {}
    for cx in range(x0 // 16, x1 // 16 + 1):
        for cz in range(z0 // 16, z1 // 16 + 1):
            entry = terrain.read_chunk_from_region(raw_reg, cx, cz)
            if not entry:
                continue
            root = read_nbt(entry[0])[1]
            for be in get_list(root, "block_entities"):
                pos = (get(be, "x"), get(be, "y"), get(be, "z"))
                if x0 <= pos[0] <= x1 and y0 <= pos[1] <= y1 and z0 <= pos[2] <= z1:
                    bes[pos] = copy.deepcopy(be)
            for sec in get_list(root, "sections"):
                sy = (get(sec, "Y") + 128) % 256 - 128
                if sy * 16 + 15 < y0 or sy * 16 > y1:
                    continue
                bs = get(sec, "block_states")
                if not bs:
                    continue
                pal = get_list(bs, "palette")
                raw = get(bs, "data")
                ids = terrain.unpack(raw, terrain.bits_for(len(pal))) if raw else [0] * 4096
                for ly in range(16):
                    wy = sy * 16 + ly
                    if not (y0 <= wy <= y1):
                        continue
                    for lz in range(16):
                        wz = cz * 16 + lz
                        if not (z0 <= wz <= z1):
                            continue
                        for lx in range(16):
                            wx = cx * 16 + lx
                            if not (x0 <= wx <= x1):
                                continue
                            blocks[(wx, wy, wz)] = copy.deepcopy(pal[ids[ly * 256 + lz * 16 + lx]])
    return blocks, bes


def run(apply: bool = False):
    import msvcrt

    assert SRC_REGION.is_file(), f"Missing backup region: {SRC_REGION}"
    src_blocks, src_bes = read_backup_blocks(SRC_REGION, BOX)

    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            edits = {}
            bes = {}
            for pos, src_blk in src_blocks.items():
                cur_blk = view.block(pos)
                cur_be = view.entities.get(pos)
                src_be = src_bes.get(pos)
                if cur_blk != src_blk or cur_be != src_be:
                    edits[pos] = src_blk
                    if src_be is not None:
                        bes[pos] = src_be

            geometry = {(x // 16, z // 16) for x, _, z in edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                edits[p] = view.block(p)
                if p in view.entities:
                    bes[p] = view.entities[p]

            summary = {
                "applied": False,
                "cells_restored": len(edits),
                "be_restored": len(bes),
                "geometry_chunks": len(geometry),
                "halo_chunks": len(halo - geometry),
            }
            if not apply:
                print("DRY_RUN_VERIFIED", json.dumps(summary))
                return summary

            plan = type("RestorePlan", (), {"view": view, "edits": edits, "bes": bes})()
            original_hashes = world_hashes(WORLD)
            template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
            backup = BACKUPS / ("projecty-restore-meadow-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
            backup.mkdir(parents=True, exist_ok=True)

            with tempfile.TemporaryDirectory(prefix="restore-meadow-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                for p, raw in originals.items():
                    (backup / p.name).write_bytes(raw)
                replaced = []
                try:
                    for p in originals:
                        fd, tmp = tempfile.mkstemp(prefix=".meadow-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as f:
                                f.write((stage / p.name).read_bytes())
                                f.flush()
                                os.fsync(f.fileno())
                            os.replace(tmp, p)
                            replaced.append(p)
                        finally:
                            if Path(tmp).exists():
                                Path(tmp).unlink()
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, template_unchanged=True, backup=str(backup))
                    print("APPLIED_AND_VERIFIED", json.dumps(summary))
                    return summary
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup / p.name, p)
                    raise
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    run(p.parse_args().apply)
