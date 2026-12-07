"""Repair only depot yard paving at Y72; dry-run unless --apply.

Keep all props, buildings, road dimensions, drains and surface heights.
Use the installed STALKER pack: stone is worn grey pavement, light grey wool
is concrete. Retain existing litter; no prop placement is part of this repair.
"""
import argparse
import gzip
import json
import shutil
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace

from dress_agroprom import WorldView, INSTANCE, digest, stage_plan, state
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'


def plan_ground(view):
    edits = {}
    for x in range(-4225, -4127):
        for z in range(2219, 2282):
            p = x, 72, z
            old = get(view.block(p), 'Name')
            material = None
            # Replace the featureless black road, retaining its exact footprint.
            if old == 'minecraft:black_wool':
                material = 'stone'
            # Remove full-metre grid seams and repeated moss spots in the court.
            if -4210 <= x <= -4155 and 2235 <= z <= 2274:
                if old in {'minecraft:stone', 'minecraft:mossy_cobblestone'}:
                    material = 'light_gray_wool'
            # Broken shoulders use aggregate rather than high-contrast cobble.
            if old in {'minecraft:cobblestone', 'minecraft:mossy_cobblestone'}:
                material = material or 'gravel'
            if material:
                assert p not in view.entities, ('protected block entity', p)
                new = state(material)
                if new != view.block(p):
                    edits[p] = new
    return SimpleNamespace(view=view, edits=edits, bes={})


def run(apply=False):
    with locked(WORLD):
        before = manifest(WORLD)
        template = manifest(INSTANCE / 'projecty/projecty-world')
        view = WorldView(WORLD)
        plan = plan_ground(view)
        if not plan.edits:
            print('ALREADY_REPAIRED')
            return
        BACKUPS.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='depot-ground-stage-', dir=BACKUPS) as tmp:
            stage = Path(tmp)
            paths, chunks = stage_plan(plan, stage)
            halo = add_light_halo(plan, stage, paths, chunks)
            report = dict(cells=len(plan.edits), geometry_chunks=len(chunks),
                          light_only_chunks=len(halo), applied=False,
                          bounds=[-4225,-4128,72,72,2219,2281],
                          materials=dict(Counter(get(s,'Name') for s in plan.edits.values())))
            assert manifest(WORLD) == before, 'World changed during staging'
            print('DRY_RUN_VERIFIED', json.dumps(report), flush=True)
            if not apply:
                return
            backup = BACKUPS / ('depot-ground-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup / 'region').mkdir(parents=True)
            for p in paths:
                shutil.copy2(p, backup / 'region' / Path(p).name)
                assert digest(backup/'region'/Path(p).name) == before['region/'+Path(p).name]
            journal = [dict(pos=p, before=view.block(p), after=s,
                            before_entity=None, after_entity=None) for p,s in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            expected = dict(before)
            expected.update({'region/'+Path(p).name:digest(stage/Path(p).name) for p in paths})
            report.update(world=str(WORLD), backup=str(backup), before_sha256=before,
                          after_region_sha256={Path(p).name:digest(stage/Path(p).name) for p in paths})
            (backup/'report.json').write_text(json.dumps(report,indent=2),encoding='utf8')
            replaced = []
            try:
                assert manifest(WORLD) == before
                for p in sorted(paths):
                    atomic_copy(stage/Path(p).name, Path(p))
                    replaced.append(p)
                live = WorldView(WORLD)
                for p,s in plan.edits.items():
                    assert live.block(p) == s and p not in live.entities, ('reread',p)
                assert manifest(WORLD) == expected
                assert manifest(INSTANCE/'projecty/projecty-world') == template
                report.update(applied=True,template_unchanged=True,game_tested=False)
                (backup/'report.json').write_text(json.dumps(report,indent=2),encoding='utf8')
            except BaseException:
                for p in reversed(replaced):
                    atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD) == before
                raise
            print('APPLIED_AND_VERIFIED', str(backup), flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
