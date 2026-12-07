"""Verify the retained terrain journal and exposed BlueMap slope triangles."""
import argparse
import gzip
import json
import math
from collections import defaultdict
from pathlib import Path

from dress_agroprom import WorldView
from nbtlib import get, read_nbt, write_nbt
from rebuild_svalka_gornilo import WORLD, CANONICAL, ZONE_ID, BOUNDS
import verify_vehicle_cemetery as mesh
from verify_rookie_village import material_vertices


def verify(backup,revision=None):
    live=WorldView(WORLD)
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    if revision:
        by_position={tuple(row['pos']):row for row in rows}
        for folder in revision:
            for row in json.loads(gzip.decompress((folder/'block-journal.json.gz').read_bytes())):
                p=tuple(row['pos'])
                assert p in by_position and by_position[p]['after']==row['before']
                assert by_position[p]['after_entity']==row['before_entity']
                by_position[p]=row
        rows=list(by_position.values())
    expected=[]
    for row in rows:
        p=tuple(row['pos']);block=read_nbt(write_nbt('',row['after']))[1]
        entity=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert live.block(p)==block and live.entities.get(p)==entity,('Journal differs',p)
        if not entity or get(entity,'id')!='framedblocks:framed_collapsible_block':continue
        if get(live.block((p[0],p[1]+1,p[2])),'Name')!='minecraft:air':continue
        offsets=get(entity,'offsets');depths=[16-((offsets>>(i*5))&31) for i in range(4)]
        if not all(depths) or len(set(depths))==1:continue
        material=get(get(get(entity,'camo'),'state'),'Name').split(':')[1]
        texture='minecraft:block/'+material+('_top' if material in ('basalt','blackstone','grass_block') else '')
        corners=[(p[0]+dx,p[1]+d/16,p[2]+dz) for d,(dx,dz) in zip(depths,((0,0),(0,1),(1,1),(1,0)))]
        expected.append((p,texture,corners))
    mesh.ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps/svalka'
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    triangles=defaultdict(set);tile_count=0
    for tx in range((BOUNDS[0]-2)//32,(BOUNDS[1]-2)//32+2):
        for tz in range((BOUNDS[2]-2)//32,(BOUNDS[3]-2)//32+2):
            if not mesh.tile_path(tx,tz).exists():continue
            tile_count+=1
            for name,parts in material_vertices(tx,tz,textures,settings,triangles=True).items():
                triangles[name].update(parts)
    matched=[];missing=[]
    for p,texture,corners in expected:
        def tri(indices):return tuple(sorted(corners[i] for i in indices))
        if any(all(tri(ids) in triangles[texture] for ids in pair) for pair in
               (((0,1,2),(0,2,3)),((0,1,3),(1,2,3)))):matched.append(p)
        else:missing.append((p,texture,corners))
    assert expected,'No exposed slope geometry in the journal'
    # Verify the complete set selected by geometry, rather than assume how
    # many caps have all four corners above their block's bottom plane.
    assert max(p[0] for p,_,_ in expected)-min(p[0] for p,_,_ in expected)>20
    assert max(p[2] for p,_,_ in expected)-min(p[2] for p,_,_ in expected)>20
    assert not missing,('Authored slope triangles missing',len(missing),missing[:8])
    assert triangles['minecraft:block/magma'],'Thermal windows missing'
    zones=json.loads(CANONICAL.read_text('utf8'))
    assert CANONICAL.read_bytes()==(WORLD/'project_y_zones.json').read_bytes()
    zone=next(o for o in zones['objects'] if o['id']==ZONE_ID)
    assert zone['type']=='anomaly_zone_lighter_dense_t2'
    report=dict(cells_reread=len(rows),exposed_slope_quads=len(matched),render_tiles=tile_count,
                magma_triangles=len(triangles['minecraft:block/magma']),zones_identical=True,
                approximate_offline_light=True,game_tested=False)
    (backup/'geometry-verification.json').write_text(json.dumps(report,indent=2),encoding='utf8')
    print(json.dumps(report),flush=True)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--backup',type=Path,required=True)
    p.add_argument('--revision',type=Path,action='append')
    args=p.parse_args()
    verify(args.backup,args.revision)
