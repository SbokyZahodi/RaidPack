"""Verify the complete checkpoint journal chain, loot and rendered geometry."""
import gzip
import hashlib
import itertools
import json
import math
from collections import Counter, defaultdict
from pathlib import Path

from rebuild_cordon_checkpoint import BACKUPS, LOCAL, ROOT, WORLD, TEMPLATE, Checkpoint
from dress_agroprom import WorldView, inside, state
from dress_nii_offices import OfficePlan, rotate
from nbtlib import get, get_list, read_nbt, write_nbt
from svalka_smooth_transaction import locked, manifest
import verify_vehicle_cemetery as mesh
from verify_rookie_village import material_vertices


def nbt(v):
    return read_nbt(write_nbt('',v))[1] if v is not None else None


def verify():
    receipts=[]
    for path in BACKUPS.glob('cordon-checkpoint-*/report.json'):
        data=json.loads(path.read_text(encoding='utf8'))
        if data.get('applied'):receipts.append((path.parent,data))
    receipts.sort(key=lambda r:r[0].name.rsplit('-',1)[-1])
    assert [r['phase'] for _,r in receipts]==['sample','build','refine','cleanup','dress','props_sample','props_full','props_finish','props_detail','props_windowfix']
    expected={};anchors=[];containers=[];roofs=[];files={};original_tiles={}
    for folder,report in receipts:
        for row in json.loads(gzip.decompress((folder/'block-journal.json.gz').read_bytes())):
            q=tuple(row['pos']);old=nbt(row['before']),nbt(row['before_entity'])
            if q in expected:assert expected[q]==old,('broken journal chain',q)
            expected[q]=nbt(row['after']),nbt(row['after_entity'])
        for f in report['files']:
            backup=folder/f['backup']
            assert hashlib.sha256(backup.read_bytes()).hexdigest()==f['before_sha256']
            files[f['path']]=f['after_sha256']
        for t in json.loads((folder/'bluemap-before.json').read_text()):original_tiles.setdefault(t['path'],t['sha256'])
        anchors.extend(report['decor']);containers.extend(report['containers']);roofs.extend(report['roofs'])
    with locked(WORLD):
        live=WorldView(WORLD)
        for q,(block,be) in expected.items():
            assert live.block(q)==block and live.entities.get(q)==be,('live journal mismatch',q)
        windows=[q for q,(b,_) in expected.items() if q[1] in (76,79) and get(b,'Name')=='minecraft:glass_pane']
        assert len(windows)==56,('window layout changed',len(windows))
        for x,y,z in windows:
            assert get(live.block((x,y-1,z)),'Name')=='minecraft:gray_terracotta',('gap below glazing',x,y,z)
        for raw,sha in files.items():assert hashlib.sha256(Path(raw).read_bytes()).hexdigest()==sha,('file changed',raw)
        baseline=json.loads((receipts[0][0]/'world-before-sha256.json').read_text())
        changed={Path(raw).relative_to(WORLD).as_posix() for raw in files if Path(raw).is_relative_to(WORLD)}
        now=manifest(WORLD)
        assert set(now)==set(baseline)
        assert all(now[p]==sha for p,sha in baseline.items() if p not in changed),'Unrelated world file changed'
        assert manifest(TEMPLATE)==json.loads((receipts[0][0]/'template-before-sha256.json').read_text()),'Template changed'
        canonical=ROOT/'maps/stalwar-1.20.1/zones/project_y_zones.json'
        assert canonical.read_bytes()==(WORLD/canonical.name).read_bytes()
        zones=json.loads(canonical.read_bytes());boundary=next(o for o in zones['objects'] if o['id']=='cordon_boundary')
        from cordon_location import native
        regiondata=read_nbt(gzip.decompress((WORLD/'data/project_y_regions.dat').read_bytes()))[1]
        assert next(r for r in get_list(get(regiondata,'data'),'regions') if get(r,'id')=='cordon_boundary')==native(boundary)
        for x,z in itertools.product(range(-4393,-4276),range(4167,4278)):
            assert inside(x+.5,z+.5,boundary['points']),('outside raid',x,z)
        p=Checkpoint(live)
        assert len(p.protected)==4,'Expected two retained inventories and supports'
        for q,(s,be) in p.protected.items():
            assert q not in expected and live.block(q)==s and live.entities.get(q)==be
        p.jar.close()
        for c in containers:
            assert inside(c['pos'][0]+.5,c['pos'][2]+.5,boundary['points'])
            for safe in (o for o in zones['objects'] if o.get('type')=='safe' and 'min' in o):
                assert not all(safe['min'][k]<=c['pos'][i]<=safe['max'][k] for i,k in enumerate(('x','y','z'))),('loot in safezone',c)
        # Later furnishing passes replace or move earlier anchors. Validate the
        # final ledger, rather than claiming that removed models still exist.
        anchor_by_pos={tuple(a['pos']):a for a in anchors}
        anchors=[a for q,a in anchor_by_pos.items() if live.block(q)==state('zcraft_decorations:'+a['id'],facing=a['facing'])]
        container_by_pos={tuple(c['pos']):c for c in containers}
        containers=[c for q,c in container_by_pos.items() if live.block(q)==state('zcraft_decorations:'+c['id'],facing=c['facing'])]
        assert not any(a['id']=='sfz_zhuozi_4' for a in anchors),'Domestic cloth table remains'
        assert not any(a['id']=='sfz_csdanyaoxiang' and a['pos'][1]==75 for a in anchors),'Small ammo box remains on floor'
        assert sum(a['id'].startswith('sfz_tiejiachuang') for a in anchors)==4,'Steel sleeping group differs'
        for _,r in receipts:
            if r['phase'].startswith('props_'):
                assert r['validation']['functional_groups'] and r['validation']['loose_ammo_on_floor']==0
    mesh.ROOT=LOCAL/'web/maps/cordon'
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    meshes={};materials=defaultdict(set)
    for tx,tz in itertools.product(range(-139,-132),range(129,136)):
        if mesh.tile_path(tx,tz).exists():
            meshes[tx,tz]=mesh.positions(tx,tz)
            for name,ps in material_vertices(tx,tz,textures,settings).items():materials[name].update(ps)
    model=OfficePlan(live);model_matches=[]
    try:
        for anchor in anchors:
            p=anchor['pos'];v=json.loads(model.jar.read('assets/zcraft_decorations/blockstates/'+anchor['id']+'.json'))['variants']['facing='+anchor['facing']]
            candidates=set()
            for e in model.model(v['model'])['elements']:
                corners=list(itertools.product(*zip(e['from'],e['to'])))
                if 'rotation' in e:
                    r=e['rotation'];corners=[rotate(c,r['axis'],r['angle'],r['origin'],r.get('rescale',False)) for c in corners]
                for c in corners:
                    c=rotate([a/16 for a in c],'y',-v.get('y',0),[.5,.5,.5])
                    candidates.add(tuple(round(c[i]+p[i],5) for i in range(3)))
            tx,tz=math.floor((p[0]-2)/32),math.floor((p[2]-2)/32)
            actual=set().union(*(meshes.get((tx+dx,tz+dz),set()) for dx,dz in itertools.product((-1,0,1),repeat=2)))
            matches=candidates&actual
            assert matches,('model absent in BlueMap',anchor['id'],p)
            model_matches.append(dict(id=anchor['id'],pos=p,vertices=len(matches)))
    finally:model.jar.close()
    roof_checks=[]
    for roof in roofs:
        a,b,c,d=roof['box'];expected_material='minecraft:block/'+roof['material']
        vertices=materials[expected_material];wanted=set()
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            lo,hi,t=(a,b+1,x) if roof['axis']=='z' else (c,d+1,z)
            h0=roof['eave']+.25+.25*min(t-lo,hi-t);h1=roof['eave']+.25+.25*min(t+1-lo,hi-t-1)
            hs=(h0,h0,h1,h1) if roof['axis']=='z' else (h0,h1,h1,h0)
            wanted.update((x+dx,hs[i],z+dz) for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0))))
        matched=wanted&vertices
        # Roof intersections and inset lights intentionally hide a few corners.
        assert len(matched)>.8*len(wanted),('roof material/plane incomplete',roof['label'],len(matched),len(wanted))
        unresolved={q for n,ps in materials.items() if n.startswith('framedblocks:block/framed_block') for q in ps if a<q[0]<b+1 and c<q[2]<d+1 and q[1]>=roof['eave']}
        assert not unresolved,('unresolved roof camouflage',roof['label'])
        roof_checks.append(dict(label=roof['label'],material=expected_material,matched_vertices=len(matched),candidate_vertices=len(wanted)))
    # Regression exposed by the eye-level view: a quarter-width post in the
    # neighboring cell used to hide a complete metre of the shelter's brick wall.
    wall_triangles=set()
    for tx,tz in itertools.product(range(-135,-132),range(130,133)):
        if mesh.tile_path(tx,tz).exists():
            wall_triangles.update(material_vertices(tx,tz,textures,settings,triangles=True).get('minecraft:block/bricks',set()))
    wall_faces=0
    for z,y in itertools.product((4201,4208,4215,4222),range(75,79)):
        corners=[(-4282,y,z),(-4282,y+1,z),(-4282,y+1,z+1),(-4282,y,z+1)]
        face=lambda ids:tuple(sorted(corners[i] for i in ids))
        assert any(all(face(ids) in wall_triangles for ids in pair) for pair in (((0,1,2),(0,2,3)),((0,1,3),(1,2,3)))),('brick wall face hidden behind thin post',y,z)
        wall_faces+=1
    tiles=[]
    for path,sha in original_tiles.items():
        current=hashlib.sha256((mesh.ROOT/path).read_bytes()).hexdigest()
        tiles.append(dict(path=path,changed=current!=sha))
    assert all(t['changed'] for t in tiles),'Stale edited tile'
    result=dict(transactions=len(receipts),final_cells_reread=len(expected),backups_verified=True,
        unchanged_world_files=len(baseline)-len(changed),template_unchanged=True,whole_compound_in_raid=True,
        containers=len(containers),loot_categories=dict(Counter('archive' if c['id']=='zi_liao_xiang_1' else 'generic' if c['id']=='sfz_csfanbuxiang' else c['category'] for c in containers)),
        matched_models=len(model_matches),models=model_matches,roofs=roof_checks,tiles=tiles,wall_faces_behind_posts=wall_faces,
        cloth_tables_remaining=0,small_ammo_boxes_on_floor=0,final_prop_types=len({a['id'] for a in anchors}),
        approximate_offline_lighting=True,game_tested=False)
    (receipts[-1][0]/'checkpoint-verification.json').write_text(json.dumps(result,ensure_ascii=False,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in result.items() if k not in ('models','roofs','tiles')},ensure_ascii=False),flush=True)


if __name__=='__main__':verify()
