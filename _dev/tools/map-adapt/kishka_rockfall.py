"""Northern Zone Gut rockfall. Dry-run by default; transactional apply below."""
import argparse
import gzip
import hashlib
import json
import math
import shutil
import tempfile
from collections import deque
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from dress_agroprom import WorldView, INSTANCE, BACKUPS, AIR, PLANTS, digest, stage_plan, state
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

WORLD=INSTANCE/'saves/projecty-world'

def plan(view):
    p=SimpleNamespace(view=view,edits={},bes={})
    # The road runs east-west at Y57; banks rise above Y80 to the north/south.
    # A rock ledge at the pile's eastern face prevents walking up its talus.
    tops={}
    for x in range(-2952,-2905):
        for z in range(3177,3274):
            ground,name=view.surface(x,z)
            dx=x+2929
            ridge=85+int(2*math.sin(z*.23)+math.cos(z*.51))
            top=ridge-max(0,abs(dx)-5)*2
            if top<=ground: continue
            tops[x,z]=top
            for y in range(max(55,ground),top+1):
                q=x,y,z;old=view.block(q);n=get(old,'Name')
                assert q not in view.entities, ('Protected block entity',q)
                # Retain the bank trees; rock fills around their existing trunks/crowns.
                if any(t in n for t in ('_wood','_log','leaves')):continue
                assert n in AIR|PLANTS or n in {'minecraft:stone','minecraft:dirt','minecraft:grass_block','minecraft:cobblestone','minecraft:gravel','minecraft:andesite','minecraft:rail'}, ('Unexpected before',q,n)
                # Gravel only on supported upper terraces, solid stone at the steep face.
                name='stone' if y<top-2 else ('andesite' if (x*7+z*11+y)%7<3 else 'cobblestone')
                if y==top and abs(dx)>10 and (x*3+z)%5==0:name='gravel'
                b=state(name)
                if old!=b:p.edits[q]=b
    assert len(p.edits)>1000, 'Rockfall already applied or terrain changed'
    # Conservative 1-block-step walking test over full-block surfaces. No west-east
    # route through the pass, including shoulders; game collision remains user tested.
    heights={(x,z):tops.get((x,z),view.surface(x,z)[0]) for x in range(-2955,-2902) for z in range(3182,3268)}
    seen={q for q in heights if q[0]==-2955 and heights[q]<70};todo=deque(seen)
    while todo:
        x,z=todo.popleft()
        for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
            q=x+dx,z+dz
            if q in heights and q not in seen and heights[q]<=heights[x,z]+1:
                seen.add(q);todo.append(q)
    assert not any(x==-2903 for x,z in seen), 'Pass still walkable in static surface test'
    return p

def run(apply=False):
    with locked(WORLD):
        v=WorldView(WORLD);p=plan(v)
        for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root, 'NBT round-trip'
        BACKUPS.mkdir(parents=True,exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='kishka-rockfall-stage-',dir=BACKUPS) as folder:
            stage=Path(folder);paths,chunks=stage_plan(p,stage);halo=add_light_halo(p,stage,paths,chunks)
            summary=dict(world=str(WORLD),cells=len(p.edits),geometry_chunks=len(chunks),light_only_chunks=len(halo),regions=sorted(paths),centre=[-2929,70,3223],applied=False,game_tested=False,template_updated=False,static_pass_blocked=True)
            print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
            if not apply:return summary
            before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
            backup=BACKUPS/('kishka-rockfall-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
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
                summary.update(applied=True,template_unchanged=True)
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before, 'Rollback mismatch'
                raise
            print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
