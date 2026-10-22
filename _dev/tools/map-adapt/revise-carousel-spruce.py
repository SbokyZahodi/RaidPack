"""Child revision: zone wood per AGENTS.md — spruce_wood with bark on all faces.

Replaces every wooden cell authored by the accepted Carousel build
(`_dev/backups/anomaly-carousel-20261015T101513Z`, 111 cells: ten dark-oak
snags, three fallen trunks including the pale split piece) with
`minecraft:spruce_wood`, keeping the original axis. Only guideline wood is
allowed for dead trees, snags and fallen trunks.

Every cell is re-verified against the live world before editing: the build
must still be exactly as accepted (the game may have recomputed light and
rewritten regions in between). Dry-run by default; `--apply` writes with the
same safe-write discipline as the parent tool. No block entities, no light,
no terrain, no gameplay data changes.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import os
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
ACCEPTED = BACKUPS / 'anomaly-carousel-20261015T101513Z'
SOURCE_WOOD = {'minecraft:dark_oak_log', 'minecraft:stripped_spruce_log'}
EXPECTED_CELLS = 111


def prop(block, key):
    props = get(block, 'Properties', {}) or {}
    return get(props, key)

def journal_wood_cells():
    journal = json.loads(gzip.decompress(
        (ACCEPTED / 'block-journal.json.gz').read_bytes()).decode())
    cells = {}
    for entry in journal:
        name = get(entry['after'], 'Name')
        if not (name.endswith('_log') or name.endswith('_wood')):
            continue
        axis = str(prop(entry['after'], 'axis') if prop(entry['after'], 'axis') else 'y')
        cells[tuple(entry['pos'])] = axis
    assert len(cells) == EXPECTED_CELLS, ('Accepted wood fingerprint differs', len(cells))
    return cells


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            done = sorted(BACKUPS.glob('carousel-spruce-*/report.json'))
            if done:
                receipt = json.loads(done[-1].read_text(encoding='utf-8'))
                assert receipt['applied'], (done[-1])
                live = WorldView(WORLD)
                for p in receipt['revised_cells']:
                    assert get(live.block(tuple(p)), 'Name') == 'minecraft:spruce_wood', \
                        ('World no longer matches the applied revision', p)
                raise ValueError(f'Already applied: {done[-1]}')
            view = WorldView(WORLD)
            plan_edits, plan_bes = {}, {}
            for pos, axis in sorted(journal_wood_cells().items()):
                live = view.block(pos)
                name = get(live, 'Name')
                assert name in SOURCE_WOOD, ('Live cell differs from accepted build', pos, name)
                live_axis = str(prop(live, 'axis') if prop(live, 'axis') else 'y')
                assert live_axis == axis, ('Live axis differs from accepted build', pos)
                plan_edits[pos] = state('spruce_wood', axis=axis)
            plan = type('Plan', (), {'view': view, 'edits': plan_edits,
                                     'bes': plan_bes})
            entry = [dict(pos=p, before=plan.view.block(p), after=b,
                          before_entity=plan.view.entities.get(p), after_entity=None)
                     for p, b in sorted(plan.edits.items())]
            chunks = {(x // 16, z // 16) for x, y, z in plan.edits}
            for cx, cz in chunks:
                path = Path(plan.view.originals[cx, cz][0])
                import smooth_terrain as t
                from nbtlib import read_nbt as rn, write_nbt as wn
                raw = t.read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                assert wn(*rn(raw)) == raw, 'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='carousel-spruce-', dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    path = stage / Path(raw).name
                    data = bytearray(path.read_bytes())
                    for cx, cz in changes:
                        if plan.view.originals[cx, cz][0] == raw:
                            i = terrain.chunk_index(cx, cz)
                            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
                    path.write_bytes(data)
                summary = dict(world=str(WORLD), applied=False, game_tested=False,
                               revised_cells=sorted(list(p) for p in plan.edits),
                               guideline='minecraft:spruce_wood (bark on all faces), axes preserved',
                               source_journal=str(ACCEPTED / 'block-journal.json.gz'),
                               blocks=len(entry), chunk_count=len(chunks),
                               region_files=sorted(paths),
                               validation='Every revised cell re-verified against the live world '
                                          'and the accepted build journal; all states, entities, '
                                          'metadata and untouched chunk data preserved; MCA '
                                          'timestamps refreshed.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
                backup = BACKUPS / ('carousel-spruce-' + stamp)
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest()
                    shutil.copy2(path, backup / path.name)
                summary.update(backup=str(backup),
                               original_sha256={raw: digest(Path(raw)) for raw in paths},
                               final_sha256={raw: digest(stage / Path(raw).name) for raw in paths})
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps(entry).encode()))
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                replaced = []
                try:
                    for raw in paths:
                        assert digest(Path(raw)) == summary['original_sha256'][raw]
                    for raw in sorted(paths):
                        path = Path(raw)
                        fd, name = tempfile.mkstemp(prefix='.spruce-',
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
                            if plan.view.originals[key][0] != raw:
                                continue
                            from nbtlib import read_nbt
                            root = read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1]
                            verify_changed(plan.view.roots[key], root, key, allowed,
                                           plan.edits, plan.bes)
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
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply)
