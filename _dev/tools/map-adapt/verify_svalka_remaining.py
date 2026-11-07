"""Check saved cells and authored fractional model vertices in BlueMap meshes."""
from __future__ import annotations

import argparse
import gzip
import hashlib
import itertools
import json
import math
from pathlib import Path

from dress_agroprom import INSTANCE, WorldView
from dress_nii_offices import OfficePlan, rotate
from nbtlib import get, read_nbt, write_nbt
from verify_vehicle_cemetery import ROOT, positions, tile_path


def capture(rows):
    keys={(math.floor((r['pos'][0]-2)/32),math.floor((r['pos'][2]-2)/32)) for r in rows}
    return [dict(tile=[x,z],path=tile_path(x,z).relative_to(ROOT).as_posix(),
                 sha256=hashlib.sha256(tile_path(x,z).read_bytes()).hexdigest()
                 if tile_path(x,z).exists() else None) for x,z in sorted(keys)]


def verify(backup):
    report=json.loads((backup/'report.json').read_text(encoding='utf8'))
    assert report['applied']
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    view=WorldView(INSTANCE/'saves/projecty-world')
    for row in rows:
        p=tuple(row['pos'])
        state=read_nbt(write_nbt('',row['after']))[1]
        be=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert view.block(p)==state and view.entities.get(p)==be,('live data mismatch',p)
    before=json.loads((backup/'bluemap-before.json').read_text())
    for tile in before:
        path=ROOT/tile['path']
        assert path.exists(),('missing tile',path)
        tile['after_sha256']=hashlib.sha256(path.read_bytes()).hexdigest()
    meshes={}
    def points(tx,tz):
        if (tx,tz) not in meshes:
            meshes[tx,tz]=positions(tx,tz) if tile_path(tx,tz).exists() else set()
        return meshes[tx,tz]
    model=OfficePlan(view)
    results=[]
    shaped={}
    for row in rows:
        entity=row['after_entity']
        if not entity:continue
        entity=read_nbt(write_nbt('',entity))[1]
        if get(entity,'id')!='framedblocks:framed_collapsible_block' or get(entity,'face')!=1:continue
        x,y,z=row['pos'];offsets=get(entity,'offsets')
        for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0))):
            depth=16-((offsets>>(i*5))&31)
            if depth%16:
                shaped.setdefault((x//16,z//16),set()).add((x+dx,y+depth/16,z+dz))
    shape_results=[]
    for chunk,candidates in sorted(shaped.items()):
        actual=set()
        keys=set()
        for x,y,z in candidates:
            tx,tz=math.floor((x-2)/32),math.floor((z-2)/32)
            keys.update((tx+dx,tz+dz) for dx,dz in itertools.product((-1,0,1),repeat=2))
        for key in keys:actual.update(points(*key))
        matched=candidates&actual
        # Internal covered faces need not be emitted; every modified chunk
        # containing authored fractional UP shapes must expose some of them.
        assert matched,('authored shaped geometry absent',chunk)
        shape_results.append(dict(chunk=chunk,candidate_vertices=len(candidates),matched_vertices=len(matched)))
    try:
        for module,site in report['sites'].items():
            for anchor in site['decor']:
                p=anchor['pos']
                variant=json.loads(model.jar.read('assets/zcraft_decorations/blockstates/'+anchor['id']+'.json'))['variants']['facing='+anchor['facing']]
                candidates=set()
                for element in model.model(variant['model'])['elements']:
                    corners=list(itertools.product(*zip(element['from'],element['to'])))
                    if 'rotation' in element:
                        r=element['rotation']
                        corners=[rotate(q,r['axis'],r['angle'],r['origin'],r.get('rescale',False)) for q in corners]
                    corners=[rotate([v/16 for v in q],'y',-variant.get('y',0),[.5,.5,.5]) for q in corners]
                    for corner in corners:
                        q=tuple(corner[i]+p[i] for i in range(3))
                        if any(abs(v-round(v))>1e-4 for v in q):
                            candidates.add(tuple(round(v,5) for v in q))
                actual=set()
                tx,tz=math.floor((p[0]-2)/32),math.floor((p[2]-2)/32)
                for dx,dz in itertools.product((-1,0,1),repeat=2):
                    actual.update(points(tx+dx,tz+dz))
                matches=candidates&actual
                assert matches,('authored model absent in external mesh',module,anchor['id'],p)
                results.append(dict(module=module,id=anchor['id'],pos=p,matched_fractional_vertices=len(matches)))
    finally:
        model.jar.close()
    result=dict(cells_reread=len(rows),checked_tiles=len(before),
                changed_tiles=sum(t['sha256']!=t['after_sha256'] for t in before),
                decor_models_matched=len(results),models=results,tiles=before,
                shaped_chunks_matched=len(shape_results),shaped_geometry=shape_results,
                approximate_lighting=True,game_tested=False)
    (backup/'bluemap-verification.json').write_text(json.dumps(result,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in result.items() if k not in ('tiles','models','shaped_geometry')}))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--backup',type=Path,required=True)
    verify(parser.parse_args().backup)
