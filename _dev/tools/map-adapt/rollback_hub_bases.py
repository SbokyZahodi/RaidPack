"""Reverse the three map-dressing transactions of the 2026-11-02 hub pass.

Dry-run by default. ``--apply`` restores the before-state of the X-18 mercenary
base, the scientist workstations and the stalker field kitchen/campfire, with a
fresh backup and SHA-256 receipt. The earlier rollback of the northern factory
is intentionally not reversed: that factory stays in its original abandoned
state. Catalogs and Java code are not touched here.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import shutil
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

import sys
sys.path.insert(0, str(Path(__file__).resolve().parent))

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan
from nbtlib import read_nbt, write_nbt
from svalka_smooth_transaction import atomic_copy, locked, manifest

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
# Applied order: scientist, X-18 merc, stalker. Reverse it.
TRANSACTIONS = (
    'stalker-hub-npcs-20261102T015405Z',
    'x18-merc-20261102T015341Z',
    'scientist-hub-npcs-20261102T014315Z',
)


def nbt(value):
    return read_nbt(write_nbt('', value))[1]


def build_plan(view):
    edits, bes, skipped, checked = {}, {}, [], 0
    for folder in TRANSACTIONS:
        path = BACKUPS / folder / 'block-journal.json.gz'
        rows = json.loads(gzip.decompress(path.read_bytes()))
        for row in rows:
            pos = tuple(row['pos'])
            before = nbt(row['before'])
            after = nbt(row['after'])
            before_entity = nbt(row['before_entity']) if row['before_entity'] else None
            after_entity = nbt(row['after_entity']) if row['after_entity'] else None
            checked += 1
            if pos in edits:
                skipped.append({'pos': list(pos), 'reason': 'duplicate cell across transactions'})
                continue
            if view.block(pos) != after or view.entities.get(pos) != after_entity:
                skipped.append({'pos': list(pos), 'reason': 'cell changed after the hub pass'})
                continue
            edits[pos] = before
            if before_entity is not None:
                bes[pos] = before_entity
    return SimpleNamespace(view=view, edits=edits, bes=bes), skipped, checked


def run(apply=False):
    assert WORLD.name == 'projecty-world' and WORLD.parent.name == 'saves'
    with locked(WORLD):
        view = WorldView(WORLD)
        plan, skipped, checked = build_plan(view)
        if not plan.edits:
            raise RuntimeError('No matching hub-pass cells to restore')
        with tempfile.TemporaryDirectory(prefix='hub-rollback-stage-', dir=BACKUPS) as folder:
            stage = Path(folder)
            paths, chunks = stage_plan(plan, stage)
            summary = {
                'world': str(WORLD),
                'checked_journal_cells': checked,
                'restored_cells': len(plan.edits),
                'skipped_cells': skipped,
                'block_entities': len(plan.bes),
                'geometry_chunks': len(chunks),
                'regions': sorted(paths),
                'applied': False,
                'game_tested': False,
                'template_updated': False,
            }
            print('DRY_RUN_VERIFIED', json.dumps(
                {k: v for k, v in summary.items() if k != 'skipped_cells'}, ensure_ascii=False), flush=True)
            if skipped:
                print('SKIPPED', json.dumps(skipped, ensure_ascii=False), flush=True)
            if not apply:
                return summary
            before = manifest(WORLD)
            template = manifest(INSTANCE / 'projecty/projecty-world')
            backup = BACKUPS / ('hub-bases-rollback-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup / 'region').mkdir(parents=True)
            originals = {p: hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
            final = {p: digest(stage / Path(p).name) for p in paths}
            for path in sorted(paths):
                assert digest(Path(path)) == originals[path], ('Source changed', path)
                shutil.copy2(path, backup / 'region' / Path(path).name)
                assert digest(backup / 'region' / Path(path).name) == originals[path]
            journal = [{
                'pos': list(pos),
                'before': view.block(pos),
                'after': block,
                'before_entity': view.entities.get(pos),
                'after_entity': plan.bes.get(pos),
            } for pos, block in sorted(plan.edits.items())]
            (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            summary.update(backup=str(backup), original_sha256=originals, final_sha256=final,
                           world_files_before=before, template_files_before=template)
            report = backup / 'report.json'
            report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
            replaced = []
            try:
                assert manifest(WORLD) == before, 'World changed before publication'
                assert manifest(INSTANCE / 'projecty/projecty-world') == template
                for path in sorted(paths):
                    atomic_copy(stage / Path(path).name, Path(path))
                    replaced.append(path)
                live = WorldView(WORLD)
                for pos, block in plan.edits.items():
                    assert live.block(pos) == block, ('Live block mismatch', pos)
                    assert live.entities.get(pos) == plan.bes.get(pos), ('Live BE mismatch', pos)
                expected = dict(before)
                expected.update({Path(p).relative_to(WORLD).as_posix(): sha for p, sha in final.items()})
                assert manifest(WORLD) == expected, 'Unexpected world file changed'
                assert manifest(INSTANCE / 'projecty/projecty-world') == template, 'Template changed'
                summary.update(applied=True, template_unchanged=True,
                               unchanged_world_files_verified=len(before) - len(paths))
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
            except BaseException:
                for path in reversed(replaced):
                    atomic_copy(backup / 'region' / Path(path).name, Path(path))
                assert manifest(WORLD) == before, 'Rollback mismatch'
                raise
            print('APPLIED_AND_VERIFIED', json.dumps(
                {k: v for k, v in summary.items()
                 if k not in ('skipped_cells', 'world_files_before', 'template_files_before')},
                ensure_ascii=False), flush=True)
            return summary


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply)
