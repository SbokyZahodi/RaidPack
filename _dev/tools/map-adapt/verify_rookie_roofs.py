"""Match roof-top triangles against live world geometry and authored collapses."""
import gzip
import itertools
import json
import math
from collections import defaultdict
from pathlib import Path
from dress_agroprom import INSTANCE, WorldView
from nbtlib import get
from rebuild_rookie_village import HOUSES
from verify_rookie_village import material_vertices
import verify_cordon
import verify_vehicle_cemetery as mesh

def verify(backup):
    v=WorldView(INSTANCE/'saves/projecty-world')
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    triangles=defaultdict(set)
    for tx in range((-4434-2)//32,(-4355-2)//32+2):
        for tz in range((3794-2)//32,(3842-2)//32+2):
            if mesh.tile_path(tx,tz).exists():
                for material,parts in material_vertices(tx,tz,textures,settings,triangles=True).items():triangles[material].update(parts)
    checked=[];collapses=[];chimneys=[]
    for label,(a,b,c,d),material,hole in HOUSES:
        along_x=b-a>=d-c
        def h(x,z):return min(z-c,d+1-z)*8 if along_x else min(x-a,b+1-x)*8
        count=0
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            heights=[h(x,z),h(x,z+1),h(x+1,z+1),h(x+1,z)]
            base=min(heights)//16
            if min(heights)==max(heights) and min(heights)%16==0:base-=1
            q=x,73+base,z;s=v.block(q);be=v.entities.get(q)
            if hole and hole[0]<=x<=hole[1] and hole[2]<=z<=hole[3]:
                assert get(s,'Name')!='framedblocks:framed_collapsible_block',('authored collapse filled',q)
                collapses.append(q);continue
            if get(s,'Name')!='framedblocks:framed_collapsible_block':
                assert get(s,'Name') in {'minecraft:bricks','minecraft:stone_brick_slab','minecraft:chiseled_quartz_block'},('unplanned roof hole',label,q,s)
                chimneys.append(q);continue
            assert be and get(be,'face')==1
            offsets=get(be,'offsets')
            corners=[(x+dx,q[1]+(16-((offsets>>(i*5))&31))/16,z+dz)
                     for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0)))]
            def tri(ids):return tuple(sorted(corners[i] for i in ids))
            actual=triangles['minecraft:block/'+material]
            assert any(all(tri(t) in actual for t in pair) for pair in [((0,1,2),(0,2,3)),((0,1,3),(1,2,3))]),('roof top absent from render',label,q)
            count+=1
        checked.append(dict(house=label,complete_roof_quads=count))
    assert len(collapses)==20,('collapse cells changed',len(collapses))
    for y in range(73,79):assert get(v.block((-4390,y,3806)),'Name')=='minecraft:chiseled_quartz_block',('grey flue gap',y)
    # The normal masonry block must also retain its side faces beside a
    # partial roof. Correct roof-top triangles alone do not prove this.
    all_triangles=set().union(*triangles.values())
    chimney_sides=[
        [(-4390,74,3806),(-4390,75,3806),(-4390,75,3807),(-4390,74,3807)],
        [(-4390,74,3806),(-4390,75,3806),(-4389,75,3806),(-4389,74,3806)],
    ]
    for side in chimney_sides:
        def face(ids):return tuple(sorted(side[i] for i in ids))
        assert any(all(face(t) in all_triangles for t in pair) for pair in [((0,1,2),(0,2,3)),((0,1,3),(1,2,3))]),('chimney side culled beside partial roof',side)
    result=dict(houses=checked,authored_collapses=4,collapse_cells=20,chimney_cells=chimneys,
                grey_chimney_continuous=True,chimney_sides_verified=2,
                roof_surface_quads_verified=sum(s['complete_roof_quads'] for s in checked),game_tested=False)
    (backup/'roof-surface-verification.json').write_text(json.dumps(result,indent=2),encoding='utf8')
    print(json.dumps(result),flush=True)

if __name__=='__main__':
    import argparse
    p=argparse.ArgumentParser();p.add_argument('--backup',type=Path,required=True)
    verify(p.parse_args().backup)
