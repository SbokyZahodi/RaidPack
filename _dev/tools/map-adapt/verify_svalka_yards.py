"""Reread yard journals and match actual authored vertices in BlueMap's Svalka mesh."""
import argparse,gzip,hashlib,itertools,json,math
from pathlib import Path
from dress_agroprom import INSTANCE,WorldView
from dress_nii_offices import OfficePlan,rotate
from nbtlib import get,read_nbt,write_nbt
import verify_vehicle_cemetery as mesh
ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps'

def capture(rows):
    keys={(math.floor((r['pos'][0]-2)/32),math.floor((r['pos'][2]-2)/32)) for r in rows}
    result=[]
    for name in ('svalka','smooth_agroprom'):
        mesh.ROOT=ROOT/name
        for x,z in sorted(keys):
            p=mesh.tile_path(x,z)
            result.append(dict(map=name,tile=[x,z],path=p.relative_to(mesh.ROOT).as_posix(),sha256=hashlib.sha256(p.read_bytes()).hexdigest() if p.exists() else None))
    return result

def verify(backup):
    report=json.loads((backup/'report.json').read_text(encoding='utf8'));assert report['applied']
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    view=WorldView(INSTANCE/'saves/projecty-world')
    for r in rows:
        q=tuple(r['pos']);b=read_nbt(write_nbt('',r['after']))[1]
        be=read_nbt(write_nbt('',r['after_entity']))[1] if r['after_entity'] else None
        assert view.block(q)==b and view.entities.get(q)==be,('saved cell differs',q)
    before=json.loads((backup/'bluemap-before.json').read_text(encoding='utf8'))
    assert before and all('map' in r for r in before),'Use this module capture() before publication'
    for row in before:
        p=ROOT/row['map']/row['path'];assert p.exists(),('missing tile',p)
        row['after_sha256']=hashlib.sha256(p.read_bytes()).hexdigest()
    mesh.ROOT=ROOT/'svalka';cached={}
    def around(q):
        tx,tz=math.floor((q[0]-2)/32),math.floor((q[2]-2)/32);points=set()
        for dx,dz in itertools.product((-1,0,1),repeat=2):
            key=tx+dx,tz+dz
            if key not in cached:cached[key]=mesh.positions(*key) if mesh.tile_path(*key).exists() else set()
            points.update(cached[key])
        return points
    shaped={}
    for r in rows:
        if not r['after_entity']:continue
        be=read_nbt(write_nbt('',r['after_entity']))[1]
        if get(be,'id')!='framedblocks:framed_collapsible_block' or get(be,'face')!=1:continue
        x,y,z=r['pos'];off=get(be,'offsets')
        for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0))):
            depth=16-((off>>(i*5))&31)
            if depth%16:shaped.setdefault((x//16,z//16),set()).add((x+dx,y+depth/16,z+dz))
    shape_results=[]
    for key,candidates in sorted(shaped.items()):
        actual=around((key[0]*16+8,0,key[1]*16+8));matched=candidates&actual
        assert matched,('authored roof surfaces absent',key)
        shape_results.append(dict(chunk=key,matched_vertices=len(matched)))
    models=[];plan=OfficePlan(view)
    try:
        for a in report.get('props',[]):
            name=a['id'];pos=a['pos'];facing=a['facing']
            variant=json.loads(plan.jar.read('assets/zcraft_decorations/blockstates/'+name+'.json'))['variants']['facing='+facing]
            candidates=set()
            for e in plan.model(variant['model'])['elements']:
                pts=list(itertools.product(*zip(e['from'],e['to'])))
                if 'rotation' in e:
                    r=e['rotation'];pts=[rotate(q,r['axis'],r['angle'],r['origin'],r.get('rescale',False)) for q in pts]
                pts=[rotate([v/16 for v in q],'y',-variant.get('y',0),[.5,.5,.5]) for q in pts]
                for pt in pts:
                    q=tuple(round(pt[i]+pos[i],5) for i in range(3))
                    if any(abs(v-round(v))>1e-4 for v in q):candidates.add(q)
            matches=candidates&around(pos)
            assert matches,('authored prop absent in mesh',name,pos)
            models.append(dict(id=name,pos=pos,matched_vertices=len(matches)))
    finally:plan.jar.close()
    result=dict(cells_reread=len(rows),checked_tiles=len(before),changed_tiles=sum(r['sha256']!=r['after_sha256'] for r in before),
                shaped_chunks_matched=len(shape_results),decor_models_matched=len(models),models=models,shapes=shape_results,tiles=before,
                approximate_lighting=True,game_tested=False)
    (backup/'bluemap-verification.json').write_text(json.dumps(result,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in result.items() if k not in ('models','shapes','tiles')}))

if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('--backup',type=Path,required=True);verify(a.parse_args().backup)
