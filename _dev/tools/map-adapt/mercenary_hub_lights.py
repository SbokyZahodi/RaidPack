"""Add five supported indoor lamps to the applied mercenary base; dry-run default."""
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

from dress_agroprom import WorldView, digest, stage_plan, state
from mercenary_hub import WORLD, INSTANCE, BACKUPS
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

WALLS={-3310:'quartz_block',-3301:'quartz_block',-3285:'bricks',-3271:'bricks',-3256:'quartz_block'}


def run(apply=False):
    with locked(WORLD):
        v=WorldView(WORLD);p=SimpleNamespace(view=v,edits={},bes={})
        # Refuse an unbuilt or altered base, and validate each exact before.
        assert v.block((-3289,74,2109))==state('zcraft_decorations:dian_nao_zhuo',facing='south'), 'Command station missing'
        for x,wall in WALLS.items():
            assert v.block((x,76,2107))==state(wall), ('Bracket wall changed',x)
            for y,b in [(76,state('smooth_stone_slab',type='top',waterlogged='false')),
                        (77,state('lantern',hanging='false',waterlogged='false'))]:
                q=(x,y,2108)
                assert v.block(q)==state('air') and q not in v.entities, ('Lamp cell changed or already applied',q)
                p.edits[q]=b
        for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root, 'NBT round-trip'
        BACKUPS.mkdir(parents=True,exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='mercenary-lights-stage-',dir=BACKUPS) as folder:
            stage=Path(folder);paths,chunks=stage_plan(p,stage);halo=add_light_halo(p,stage,paths,chunks)
            summary=dict(world=str(WORLD),cells=len(p.edits),geometry_chunks=len(chunks),light_only_chunks=len(halo),
                         regions=sorted(paths),fixtures=[dict(x=x,y=77,z=2108) for x in WALLS],applied=False,
                         game_tested=False,template_updated=False,
                         validation='Exact air before and full masonry wall; top-slab support; staged NBT/cells/BE/metadata/unchanged chunks')
            print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
            if not apply:return summary
            before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
            backup=BACKUPS/('mercenary-hub-lights-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup/'region').mkdir(parents=True)
            originals={raw:hashlib.sha256(v.regions[Path(raw)]).hexdigest() for raw in paths}
            final={raw:digest(stage/Path(raw).name) for raw in paths}
            for raw in sorted(paths):
                assert digest(Path(raw))==originals[raw], ('Source changed',raw)
                shutil.copy2(raw,backup/'region'/Path(raw).name)
                assert digest(backup/'region'/Path(raw).name)==originals[raw]
            journal=[dict(pos=q,before=v.block(q),after=b,before_entity=None,after_entity=None) for q,b in sorted(p.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            summary.update(backup=str(backup),original_sha256=originals,final_sha256=final)
            report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            replaced=[]
            try:
                assert manifest(WORLD)==before and manifest(INSTANCE/'projecty/projecty-world')==template
                for raw in sorted(paths):atomic_copy(stage/Path(raw).name,Path(raw));replaced.append(raw)
                live=WorldView(WORLD)
                for q,b in p.edits.items():assert live.block(q)==b and q not in live.entities, ('Live mismatch',q)
                expected=dict(before);expected.update({Path(raw).relative_to(WORLD).as_posix():sha for raw,sha in final.items()})
                assert manifest(WORLD)==expected, 'Unexpected world file changed'
                assert manifest(INSTANCE/'projecty/projecty-world')==template, 'Template changed'
                summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-len(paths))
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before, 'Rollback mismatch'
                raise
            print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)
            return summary


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
