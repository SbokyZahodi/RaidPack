"""Apply the surveyed Cordon plan into one guarded offline transaction.

Dry-run by default; --apply requires an unloaded target world and exclusive session.lock.
No game process is launched. Other loaded worlds are outside the transaction.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import importlib
import json
import shutil
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan
from nbtlib import read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
MODULES = ('rebuild_rookie_village',)


def run(apply=False, modules=MODULES, prefix='rookie-village-'):
    assert WORLD.name == 'projecty-world' and WORLD.parent.name == 'saves'
    with locked(WORLD):
        for receipt in BACKUPS.glob(prefix+'*/report.json'):
            prior = json.loads(receipt.read_text(encoding='utf8'))
            if prior.get('applied') and any(digest(Path(p)) != sha for p,sha in prior['original_sha256'].items()):
                raise RuntimeError(f'Rookie village renovation already applied; inspect {receipt} before any repeat.')
        view = WorldView(WORLD)
        plans = []
        try:
            combined = SimpleNamespace(view=view, edits={}, bes={})
            sites = {}
            for module_name in modules:
                plan = importlib.import_module(module_name).build(view)
                plans.append(plan)
                assert plan.edits, ('empty plan', module_name)
                assert isinstance(plan.validation, dict) and plan.validation
                for p, block in plan.edits.items():
                    assert p not in combined.edits, ('overlapping plans', module_name, p)
                    combined.edits[p] = block
                    if p in plan.bes:
                        combined.bes[p] = plan.bes[p]
                sites[module_name] = dict(bounds=plan.bounds, summary=plan.summary,
                                          validation=plan.validation, cells=len(plan.edits),
                                          decor=getattr(plan, 'anchors', []))
                print('PLAN_VERIFIED', module_name, len(plan.edits), flush=True)
            for root in view.roots.values():
                assert read_nbt(write_nbt('', root))[1] == root, 'NBT round-trip failed'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='rookie-stage-', dir=BACKUPS) as tmp:
                stage = Path(tmp)
                paths, chunks = stage_plan(combined, stage)
                halo = add_light_halo(combined, stage, paths, chunks)
                from raid_infill import bump_stamps
                for original in paths:
                    affected = {k for k in set(chunks) | set(halo) if k[0] // 32 == int(Path(original).name.split(".")[1]) and k[1] // 32 == int(Path(original).name.split(".")[2])}
                    bump_stamps(stage / Path(original).name, affected)
                summary = dict(world=str(WORLD), sites=sites, cells=len(combined.edits),
                               block_entities=len(combined.bes), geometry_chunks=len(chunks),
                               light_only_chunks=len(halo), regions=sorted(paths),
                               applied=False, game_tested=False,
                               template_updated=False)
                print('DRY_RUN_VERIFIED', json.dumps({k: v for k, v in summary.items()
                                                    if k != 'sites'}), flush=True)
                if not apply:
                    return summary
                before = manifest(WORLD)
                template = manifest(INSTANCE / 'projecty/projecty-world')
                backup = BACKUPS / (prefix + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup / 'region').mkdir(parents=True)
                originals = {p: hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
                final = {p: digest(stage / Path(p).name) for p in paths}
                for p in sorted(paths):
                    assert digest(Path(p)) == originals[p], ('source changed', p)
                    shutil.copy2(p, backup / 'region' / Path(p).name)
                    assert digest(backup / 'region' / Path(p).name) == originals[p]
                journal = [dict(pos=p, before=view.block(p), after=s,
                                before_entity=view.entities.get(p), after_entity=combined.bes.get(p))
                           for p, s in sorted(combined.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                from verify_cordon import capture
                (backup / 'bluemap-before.json').write_text(json.dumps(capture(journal), indent=2), encoding='utf8')
                summary.update(backup=str(backup), original_sha256=originals, final_sha256=final,
                               world_files_before=before, template_files_before=template)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
                replaced = []
                try:
                    assert manifest(WORLD) == before, 'World changed before publication'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template
                    for p in sorted(paths):
                        atomic_copy(stage / Path(p).name, Path(p))
                        replaced.append(p)
                    live = WorldView(WORLD)
                    for p, s in combined.edits.items():
                        assert live.block(p) == s, ('live block mismatch', p)
                        assert live.entities.get(p) == combined.bes.get(p), ('live BE mismatch', p)
                    expected = dict(before)
                    expected.update({Path(p).relative_to(WORLD).as_posix(): sha for p, sha in final.items()})
                    assert manifest(WORLD) == expected, 'Unexpected world file changed'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template, 'Template changed'
                    summary.update(applied=True, template_unchanged=True,
                                   unchanged_world_files_verified=len(before)-len(paths))
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):
                        atomic_copy(backup / 'region' / Path(p).name, Path(p))
                    assert manifest(WORLD) == before, 'Rollback mismatch'
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items()
                      if k not in ('sites', 'world_files_before', 'template_files_before')}), flush=True)
                return summary
        finally:
            for plan in plans:
                plan.jar.close()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--module', action='append', choices=MODULES)
    args = parser.parse_args()
    run(args.apply, tuple(args.module) if args.module else MODULES)
