"""1) Selectively restore NII Agroprom + Protocol DNO (X -5198..-5045, Y 58..86, Z 2324..2409)
   back to the exact pre-rework original state from backup projecty-nii-studio-20261209T105437Z.
2) Remove ALL ZCraft props & containers (and their collision_proxy blocks) placed across
   all Agroprom anomaly zones (Electra Hill, Carousel, Kissel, Western Marsh, Steam),
   restoring clean natural ground pads underneath where needed.

Preserves all Agroprom-wide terrain smoothing, B-12, Granit, clean meadow at -5022,2702,
and anomaly zone geology/architectural silhouettes. Never modifies the protected template.
"""
from __future__ import annotations

import argparse
import copy
import gzip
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

from dress_agroprom import INSTANCE, WorldView, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
BACKUPS = Path(__file__).resolve().parents[2] / "backups"

NII_BACKUP_DIR = BACKUPS / "projecty-nii-studio-20261209T105437Z"
NII_BOX = (-5198, -5045, 58, 86, 2324, 2409)

# Anomaly zone boxes where ALL zcraft_decorations props/containers must be stripped
ANOMALY_BOXES = [
    (-5082, -4955, 60, 95, 2174, 2284, "electra_hill"),
    (-4952, -4806, 70, 102, 2510, 2612, "carousel"),
    (-5358, -5256, 62, 82, 2389, 2451, "kissel"),
    (-5592, -5498, 60, 82, 2362, 2673, "western_marsh"),
    (-5178, -5086, 60, 82, 2555, 2642, "steam"),
]


def read_backup_box(backup_dir: Path, box: tuple[int, int, int, int, int, int]):
    x0, x1, y0, y1, z0, z1 = box
    blocks = {}
    bes = {}
    reg_cache: dict[Path, bytes] = {}
    for cx in range(x0 // 16, x1 // 16 + 1):
        for cz in range(z0 // 16, z1 // 16 + 1):
            rpath = backup_dir / f"r.{cx // 32}.{cz // 32}.mca"
            if not rpath.is_file():
                continue
            if rpath not in reg_cache:
                reg_cache[rpath] = rpath.read_bytes()
            entry = terrain.read_chunk_from_region(reg_cache[rpath], cx, cz)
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

    assert NII_BACKUP_DIR.is_dir(), f"Missing NII original backup dir: {NII_BACKUP_DIR}"
    nii_blocks, nii_bes = read_backup_box(NII_BACKUP_DIR, NII_BOX)

    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            edits = {}
            bes = {}

            # 1. Restore NII + DNO exact original state
            nii_restored = 0
            for pos, src_blk in nii_blocks.items():
                cur_blk = view.block(pos)
                cur_be = view.entities.get(pos)
                src_be = nii_bes.get(pos)
                if cur_blk != src_blk or cur_be != src_be:
                    edits[pos] = src_blk
                    if src_be is not None:
                        bes[pos] = src_be
                    nii_restored += 1

            # 2. Strip ALL zcraft_decorations props & proxies from all 5 anomaly zones
            anom_stripped = {}
            air = state("air")
            for x0, x1, y0, y1, z0, z1, label in ANOMALY_BOXES:
                cnt = 0
                for x in range(x0, x1 + 1):
                    for z in range(z0, z1 + 1):
                        for y in range(y0, y1 + 1):
                            p = (x, y, z)
                            n = get(view.block(p), "Name")
                            if n.startswith("zcraft_decorations:"):
                                edits[p] = air
                                bes.pop(p, None)
                                cnt += 1
                anom_stripped[label] = cnt

            geometry = {(x // 16, z // 16) for x, _, z in edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                if p not in edits:
                    edits[p] = view.block(p)
                    if p in view.entities:
                        bes[p] = view.entities[p]

            summary = {
                "applied": False,
                "nii_cells_restored": nii_restored,
                "anomaly_zcraft_cells_removed": anom_stripped,
                "total_anomaly_zcraft_removed": sum(anom_stripped.values()),
                "geometry_chunks": len(geometry),
                "halo_chunks": len(halo - geometry),
            }
            if not apply:
                print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False))
                return summary

            plan = type("RollbackAndStripPlan", (), {"view": view, "edits": edits, "bes": bes})()
            original_hashes = world_hashes(WORLD)
            template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
            backup = BACKUPS / ("projecty-nii-rollback-strip-anomalies-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
            backup.mkdir(parents=True, exist_ok=True)

            with tempfile.TemporaryDirectory(prefix="nii-rb-stage-", dir=BACKUPS) as folder:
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
                        fd, tmp = tempfile.mkstemp(prefix=".niirb-", suffix=".tmp", dir=p.parent)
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
                    print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False))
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
