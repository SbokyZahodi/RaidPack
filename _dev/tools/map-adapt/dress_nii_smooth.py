"""Furnish the NII office building in the smooth world, offline.

Same plan as dress_nii_offices.py (79 ZCraft items, 88 collision proxies,
167 block positions), but against the working world saves/projecty-world. The old
STALCRAFT Zone world stays untouched. Heightmaps are optional here: smooth
chunks staged by the housekeeping pipeline legitimately have no heightmap
data, so the check is skipped when the map is absent.

Dry-run is the default; --apply edits only saves/projecty-world. Existing
architecture, lighting, heightmaps and entities are preserved. Installed
ZCraft models and collision shapes determine the occupied cells. A checked
region backup and block journal are retained for rollback. Minecraft is
never launched.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import os
import shutil
import struct
import tempfile
import time
import zlib
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import smooth_terrain as terrain
import dress_agroprom
from dress_agroprom import AIR, HORIZONTAL, Plan, WorldView, digest
from dress_nii_offices import OfficePlan, stage, verify_chunk
from nbtlib import get, write_nbt

INSTANCE = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft'
WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
HISTORICAL_BACKUP_PREFIX = 'nii-offices-'


def validate(plan):
    """dress_nii_offices validation; heightmap check runs only when present."""
    for x, y, z in plan.edits:
        root = plan.view.root(x, z)
        hm = get(root, 'Heightmaps')
        if not hm:
            continue
        index = (z & 15) * 16 + (x & 15)
        for kind, (_, values) in hm.items():
            # 1.20.1 overworld: -64..319, heightmaps use 9-bit entries.
            height = terrain.unpack(values, 9)[index] - 64
            if y >= height:
                raise ValueError(f'Furniture changes {kind} heightmap at {(x,y,z)}: {height}')
    # Explicit two-cell routes through both annexes and stair entry strips.
    routes = [(x, y, z) for y, xs, zs in (
        (71, range(-5064, -5062), range(2350, 2359)),
        (71, range(-5064, -5062), range(2394, 2400)),
        (74, range(-5071, -5054), range(2370, 2371)),
        (78, range(-5071, -5054), range(2370, 2371)))
        for x in xs for z in zs]
    for x, y, z in routes:
        if (x, y, z) in plan.edits or (x, y + 1, z) in plan.edits:
            raise ValueError(f'Blocked reserved passage: {(x,y,z)}')


def staged_summary(plan, staged, chunks):
    return {'world': str(WORLD), 'applied': False, 'game_tested': False,
            'visible_furniture': len(plan.anchors), 'collision_proxies': len(plan.bes),
            'block_cells': len(plan.edits), 'chunks': len(chunks),
            'rooms': dict(plan.rooms), 'palette': dict(Counter(a['id'] for a in plan.anchors)),
            'regions': [str(p) for p in staged],
            'validation': 'Models, support, reserved passages, collision cache, every edited cell, '
                          'all unchanged chunks, entities, heightmaps (when present) and light arrays verified.'}


def run(apply=False):
    import msvcrt
    already = [p for p in BACKUPS.glob(HISTORICAL_BACKUP_PREFIX + '*/report.json')
               if json.loads(p.read_text(encoding='utf-8')).get('world') == str(WORLD)
               and json.loads(p.read_text(encoding='utf-8')).get('applied')]
    if already:
        raise RuntimeError(f'NII furnishing already applied to {WORLD}; inspect {already[0]}. '
                           'Revise selectively instead of re-running.')
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = OfficePlan(WorldView(WORLD))
            try:
                plan.furnish()
                validate(plan)
                staged, chunks = stage(plan)
                summary = staged_summary(plan, staged, chunks)
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return
                backup = BACKUPS / (HISTORICAL_BACKUP_PREFIX + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir(parents=True)
                original = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
                for path in staged:
                    assert original[path] == hashlib.sha256(plan.view.regions[path]).hexdigest(), 'World changed'
                    shutil.copy2(path, backup / path.name)
                    assert digest(backup / path.name) == original[path]
                summary.update(backup=str(backup), original_sha256={str(p): original[p] for p in staged},
                               final_sha256={str(p): hashlib.sha256(data).hexdigest() for p, data in staged.items()},
                               anchors=plan.anchors)
                journal = [{'pos': p, 'before': plan.view.block(p), 'after': b,
                            'after_entity': plan.bes.get(p)} for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal, ensure_ascii=False).encode('utf-8')))
                receipt = backup / 'report.json'
                receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                pending = []
                replaced = []
                try:
                    for path, data in staged.items():
                        assert digest(path) == original[path]
                        fd, name = tempfile.mkstemp(prefix='.nii-smooth-', suffix='.tmp', dir=path.parent)
                        pending.append(Path(name))
                        with os.fdopen(fd, 'wb') as stream:
                            stream.write(data)
                            stream.flush()
                            os.fsync(stream.fileno())
                        assert digest(Path(name)) == summary['final_sha256'][str(path)]
                        os.replace(name, path)
                        replaced.append(path)
                    final = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
                    assert final.keys() == original.keys(), 'Added/removed world files'
                    assert all(final[p] == sha for p, sha in original.items() if p not in staged), 'Other world files changed'
                    assert all(final[p] == summary['final_sha256'][str(p)] for p in staged)
                    summary['applied'] = True
                    summary['unchanged_world_files_verified'] = len(original) - len(staged)
                    receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == original[path]
                    raise
                finally:
                    for path in pending:
                        if path.exists():
                            path.unlink()
                print('APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items() if k != 'anchors'}, ensure_ascii=False), flush=True)
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
