"""Read actual saved cells and find every thin wooden fence face in BlueMap."""
import argparse
import gzip
import json
import math
from pathlib import Path
from collections import defaultdict
from itertools import combinations
from nbtlib import get, read_nbt, write_nbt
from dress_agroprom import INSTANCE, WorldView
from verify_rookie_village import material_vertices
import verify_cordon
import verify_vehicle_cemetery as mesh

def verify(backup):
    verify_cordon.verify(backup)
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    tiles=set()
    for r in rows:
        x,y,z=r['pos'];tx,tz=math.floor((x-2)/32),math.floor((z-2)/32)
        tiles.update((tx+dx,tz+dz) for dx in (-1,0,1) for dz in (-1,0,1))
    by_material=defaultdict(set)
    by_triangle=defaultdict(set)
    for tx,tz in sorted(tiles):
        if mesh.tile_path(tx,tz).exists():
            for name,triangles in material_vertices(tx,tz,textures,settings,triangles=True).items():
                by_triangle[name].update(triangles)
                for triangle in triangles:by_material[name].update(triangle)
    matched=[]
    ground_checked=0
    view=WorldView(INSTANCE/'saves/projecty-world')
    for r in rows:
        be=r['after_entity']
        if not be:continue
        be=read_nbt(write_nbt('',be))[1]
        assert get(be,'id')=='framedblocks:framed_collapsible_block'
        material=get(get(get(be,'camo'),'state'),'Name').replace(':',':block/')
        x,y,z=r['pos'];face=get(be,'face')
        if face==3:expected={(xx,yy,z+3/16) for xx in (x,x+1) for yy in (y,y+1)}
        elif face==5:expected={(x+3/16,yy,zz) for yy in (y,y+1) for zz in (z,z+1)}
        else:
            assert face==1
            expected={(xx,y+2/16,zz) for xx in (x,x+1) for zz in (z,z+1)}
        found=expected&by_material[material]
        assert len(found)>=2,('fence geometry/material absent',r['pos'],face,material,found)
        if face in (3,5):
            soil=get(view.block((x,69,z)),'Name')
            top=soil.replace(':',':block/')+('_top' if soil=='minecraft:grass_block' else '')
            corners=[(xx,70,zz) for xx in (x,x+1) for zz in (z,z+1)]
            # Every full soil top is two triangles. A cube-shaped occluder
            # previously removed both, exposing the underground/void behind
            # the narrow fence when seen from its opposite side.
            triangles={tuple(sorted(t)) for t in combinations(corners,3)}&by_triangle[top]
            assert len(triangles)>=2,('ground top hidden beneath thin fence',r['pos'],top,len(triangles))
            ground_checked+=1
        matched.append(dict(pos=r['pos'],face=face,material=material,matched_corners=len(found)))
    receipt=dict(wooden_parts_matched=len(matched),standing=sum(r['face']!=1 for r in matched),
                 fallen=sum(r['face']==1 for r in matched),ground_tops_verified=ground_checked,
                 parts=matched,game_tested=False,visual_review_separate=True)
    (backup/'timber-mesh-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in receipt.items() if k!='parts'}),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--backup',type=Path,required=True)
    verify(p.parse_args().backup)
