"""Re-texture pass for the Carousel detail layer: swap vanilla-looking
blackstone/deepslate blocks (missing from the user's STALKER texture packs)
for retextured, atmosphere-appropriate materials (black_concrete,
gray/brown_terracotta, gray_concrete), reusing the applied detail journal.

Dry-run default; --apply uses the same safe-write discipline.
"""
from __future__ import annotations

import gzip
import hashlib
import json
import os
import random
import shutil
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'

# journal of the applied detail pass
PREV_JOURNAL = (sorted(BACKUPS.glob('carousel-details-*/report.json')) or [None])[-1]
RETEX = {
    'minecraft:blackstone': (
        .55, 'black_concrete', .30, 'gray_terracotta', .15, 'brown_terracotta'),
    'minecraft:blackstone_bricks': (1.0, 'black_concrete'),
    'minecraft:polished_blackstone_bricks': (1.0, 'gray_concrete'),
    'minecraft:cracked_polished_blackstone_bricks': (1.0, 'gray_terracotta'),
    'minecraft:chiseled_polished_blackstone': (1.0, 'black_concrete'),
    'minecraft:gilded_blackstone': (1.0, 'black_concrete'),
    'minecraft:cobbled_deepslate': (.7, 'gray_terracotta', .3, 'brown_terracotta'),
    'minecraft:cracked_deepslate_bricks': (1.0, 'gray_concrete'),
    'minecraft:deepslate': (1.0, 'gray_concrete'),
    'minecraft:stone': (.5, 'gray_concrete', .5, 'gray_terracotta'),
}


def pick(src, pos, rng=random.Random(0x52455431)):
    weights, mats = [], []
    it = iter(RETEX[src])
    for w, m in zip(it, it):
        weights.append(w)
        mats.append(m)
    rng.seed(hash(pos) ^ 0xA11)
    try:
        return mats[rng.choices(range(len(mats)), weights)[0]] if False else rng.choices(mats, weights)[0]
    except Exception:
        return mats[0]


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt as ms
    if not PREV_JOURNAL:
        raise ValueError('No applied carousel-details journal found')
    prev = json.loads(PREV_JOURNAL.read_text(encoding='utf-8'))
    assert prev.get('applied') is True, 'Previous pass was not applied'
    journal = json.loads(gzip.decompress(
        Path(prev['backup'], 'block-journal.json.gz').read_bytes()).decode())
    with (WORLD / 'session.lock').open('r+b') as lock:
        ms.locking(lock.fileno(), ms.LK_NBLCK, 1)
        try:
            done = sorted(BACKUPS.glob('carousel-retexture-*/report.json'))
            if done:
                raise ValueError(f'Already applied: {done[-1]}')
            view = WorldView(WORLD)
            edits = {}
            skipped = 0
            for item in journal:
                x, y, z = item['pos']
                pos = (x, y, z)
                src = get(item['after'], 'Name')
                if src not in RETEX:
                    skipped += 1
                    continue
                live = get(view.block(pos), 'Name')
                assert live == src, ('Live world differs from journal', pos, live)
                edits[pos] = state(pick(src, pos))
            assert edits, 'Nothing to retexture'
            geometry_chunks = {(x // 16, z // 16) for x, y, z in edits}
            halo_chunks = {(cx + dx, cz + dz) for cx, cz in geometry_chunks
                           for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo_chunks - geometry_chunks:
                p = (cx * 16, 0, cz * 16)
                if p not in edits and p not in view.entities:
                    edits[p] = view.block(p)
            for cx, cz in halo_chunks:
                path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[path], cx, cz)[0]
                from nbtlib import read_nbt as rn, write_nbt as wn
                assert wn(*rn(raw)) == raw, 'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='carousel-retexture-',
                                             dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(type('G', (), {
                    'edits': edits, 'bes': view.entities, 'view': view})(), stage)
                for raw in paths:
                    path = stage / Path(raw).name
                    data = bytearray(path.read_bytes())
                    for cx, cz in changes:
                        if view.originals[cx, cz][0] == raw:
                            i = terrain.chunk_index(cx, cz)
                            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
                    path.write_bytes(data)
                summary = dict(world=str(WORLD), applied=False, game_tested=False,
                               source_journal=str(Path(prev['backup'], 'block-journal.json.gz')),
                               blocks=len(edits),
                               journal_cells=len(journal),
                               skipped_cells=skipped,
                               region_files=sorted(paths))
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
                backup = BACKUPS / ('carousel-retexture-' + stamp)
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(view.regions[path]).hexdigest()
                    shutil.copy2(path, backup / path.name)
                summary.update(backup=str(backup),
                               original_sha256={raw: digest(Path(raw)) for raw in paths},
                               final_sha256={raw: digest(stage / Path(raw).name) for raw in paths})
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps([
                        dict(pos=list(p), before=view.block(p), after=b,
                             before_entity=view.entities.get(p), after_entity=None)
                        for p, b in sorted(edits.items())]).encode()))
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                replaced = []
                try:
                    for raw in paths:
                        assert digest(Path(raw)) == summary['original_sha256'][raw]
                    for raw in sorted(paths):
                        path = Path(raw)
                        fd, name = tempfile.mkstemp(prefix='.retexture-',
                                                    suffix='.tmp', dir=path.parent)
                        try:
                            with os.fdopen(fd, 'wb') as stream:
                                stream.write((stage / path.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name, path)
                            replaced.append(path)
                        finally:
                            if Path(name).exists():
                                Path(name).unlink()
                    for raw in paths:
                        assert digest(Path(raw)) == summary['final_sha256'][raw]
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if view.originals[key][0] != raw:
                                continue
                            from nbtlib import read_nbt
                            root = read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1]
                            verify_changed(view.roots[key], root, key, allowed,
                                           edits, {})
                    final = world_hashes()
                    changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert originals.keys() == final.keys()
                    assert all(final[k] == v for k, v in originals.items()
                               if k not in changed)
                    summary.update(applied=True,
                                   unchanged_world_files_verified=len(final) - len(paths))
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == summary['original_sha256'][str(path)]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(summary), flush=True)
        finally:
            lock.seek(0)
            ms.locking(lock.fileno(), ms.LK_UNLCK, 1)


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply)
