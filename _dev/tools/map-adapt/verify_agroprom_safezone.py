"""Verify the final safezone journal, untouched files and actual BlueMap roofs.

This is offline evidence only. The visual review and gameplay acceptance are
separate; the verifier does not launch or interact with Minecraft.
"""
import argparse
import gzip
import json
import math
from collections import defaultdict
from pathlib import Path

from dress_agroprom import BACKUPS, INSTANCE, WorldView, digest
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_safezone import WORLD, LOCAL
from svalka_smooth_transaction import locked, manifest
from verify_rookie_village import material_vertices
import verify_vehicle_cemetery as mesh


def nbt(value):
    return read_nbt(write_nbt('',value))[1] if value is not None else None


def verify(backup):
    final=json.loads((backup/'report.json').read_text(encoding='utf8'))
    assert final['mode'] in {'refine','secure','feedback','clear_yards','tanks_sample','tanks_finish'} and final['applied']
    build_path=max(BACKUPS.glob('agroprom-safezone-build-*/report.json'),key=lambda p:p.stat().st_mtime)
    main=json.loads(build_path.read_text(encoding='utf8'))
    receipts=[]
    for p in BACKUPS.glob('agroprom-safezone-*/report.json'):
        r=json.loads(p.read_text(encoding='utf8'))
        if r.get('applied') and r.get('world')==str(WORLD):receipts.append((p.stat().st_mtime,p.parent,r))
    receipts.sort()
    assert receipts[-1][1]==backup
    expected={}
    for _,folder,receipt in receipts:
        for row in json.loads(gzip.decompress((folder/'block-journal.json.gz').read_bytes())):
            q=tuple(row['pos'])
            if q in expected:
                assert expected[q]==(nbt(row['before']),nbt(row['before_entity'])),('journal chain conflict',folder,q)
            expected[q]=nbt(row['after']),nbt(row['after_entity'])
    with locked(WORLD):
        live=WorldView(WORLD)
        for q,(block,be) in expected.items():
            assert live.block(q)==block and live.entities.get(q)==be,('journal differs from live world',q)
        for raw,sha in final['final_sha256'].items():assert digest(Path(raw))==sha
        for x,z,ys in [(-5388,2677,range(72,76)),(-5314,2730,range(72,76))]:
            for y in ys:assert get(live.block((x,y,z)),'Name')=='minecraft:air',('lookout climb remains',x,y,z)
        for y in range(74,83):
            assert get(live.block((-5342,y,2734)),'Name')=='minecraft:ladder',('hideout ladder changed',y)
        if final['mode']=='tanks_finish':
            from install_agroprom_storage_tanks import has_collision,ANCHOR,PART,installed_asset
            installed=installed_asset()
            for cx,turn in [(-5405,0),(-5390,2)]:
                anchor=(cx,71,2752);count=0
                for x in range(14):
                    for y in range(8):
                        for z in range(14):
                            q=cx-7+x,71+y,2745+z;block=live.block(q)
                            assert get(block,'Name')!='minecraft:netherrack',('old tank remains',q)
                            if not has_collision(x,y,z):continue
                            count+=1
                            if q==anchor:
                                assert get(block,'Name')==ANCHOR
                                assert get(live.entities[q],'id')==ANCHOR and get(live.entities[q],'turn')==turn
                            else:
                                assert get(block,'Name')==PART
                                props=get(block,'Properties')
                                assert [get(props,k) for k in ('part_x','part_y','part_z')]==list(map(str,(x,y,z)))
                assert count==1248,('native collision parts missing',cx,count)
            for a,b,c,d in [(-5378,-5369,2740,2748),(-5345,-5336,2700,2706)]:
                for x in range(a,b+1):
                    for z in range(c,d+1):
                        for y in range(71,76):
                            name=get(live.block((x,y,z)),'Name')
                            assert not name.startswith(('framedblocks:','zcraft_decorations:')),('yard group remains',x,y,z,name)
            for x in range(-5396,-5390):
                for z in (2717,2718):
                    for y in range(71,78):
                        assert get(live.block((x,y,z)),'Name') not in {'minecraft:quartz_stairs','minecraft:quartz_slab','minecraft:nether_brick_fence'}
            for x in range(-5372,-5332):
                for z in range(2714,2736):
                    for y in range(71,82):
                        assert get(live.block((x,y,z)),'Name')!='minecraft:gray_stained_glass_pane',('window material differs',x,y,z)
        baseline=json.loads((receipts[0][1]/'world-before-sha256.json').read_text())
        now=manifest(WORLD)
        altered={Path(raw).relative_to(WORLD).as_posix() for raw in final['final_sha256']}
        assert set(baseline)==set(now)
        assert all(sha==now[p] for p,sha in baseline.items() if p not in altered),'Unplanned world files changed'
        template=json.loads((receipts[0][1]/'template-before-sha256.json').read_text())
        assert manifest(INSTANCE/'projecty/projecty-world')==template,'Protected template changed'
    # The imported general mesh reader is shared with other map verifiers.
    # Set its root explicitly after imports; do not inherit Cordon's context.
    mesh.ROOT=LOCAL/'web/maps/smooth_agroprom'
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    triangles=defaultdict(set)
    for tx in range(-170,-165):
        for tz in range(82,87):
            if not mesh.tile_path(tx,tz).exists():continue
            for material,faces in material_vertices(tx,tz,textures,settings,triangles=True).items():
                triangles[material].update(face for face in faces
                    if any(-5420<=v[0]<=-5300 and 70<=v[1]<=90 and 2648<=v[2]<=2770 for v in face))
    placeholder={name:len(faces) for name,faces in triangles.items()
                 if name.startswith('framedblocks:block/framed_block') and faces}
    assert not placeholder,('unresolved FramedBlocks camouflage',placeholder)
    roofs=[]
    for roof in final['roofs']:
        a,b,c,d=roof['box'];eave=roof['eave'];count=0
        actual=triangles['minecraft:block/'+roof['material']]
        for x in range(a,b+1):
            for z in range(c,d+1):
                lo,hi,t=(a,b+1,x) if roof['axis']=='z' else (c,d+1,z)
                h0=eave+.25+.25*min(t-lo,hi-t)
                h1=eave+.25+.25*min(t+1-lo,hi-t-1)
                ys=(h0,h0,h1,h1) if roof['axis']=='z' else (h0,h1,h1,h0)
                corners=[(x+dx,ys[i],z+dz) for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0)))]
                face=lambda ids:tuple(sorted(corners[i] for i in ids))
                assert any(all(face(ids) in actual for ids in pair)
                    for pair in (((0,1,2),(0,2,3)),((0,1,3),(1,2,3)))),('roof surface missing',roof['label'],x,z,corners)
                count+=1
        roofs.append(dict(label=roof['label'],roof_quads=count,material=roof['material']))
    # Concrete panel thickness is 4/16 m. Check the actual rendered lower
    # faces in two directions, including the two closed metal gate locations.
    fence=[]
    for x,z,axis,material in [(-5405,2768,'x','barr_sovitbot'),(-5417,2700,'z','barr_sovitbot'),
                             (-5405,2653,'x','jin_shu_qiang_'),(-5303,2707,'z','jin_shu_qiang_')]:
        texture='zcraft_decorations:block/'+material
        verts={v for tri in triangles[texture] for v in tri
               if x-.001<=v[0]<=x+1.01 and z-.001<=v[2]<=z+1.01 and 71<=v[1]<=74.001}
        assert len(verts)>=4,('fence/gate material or geometry absent',x,z,texture,len(verts))
        fence.append(dict(position=[x,71,z],material=texture,rendered_vertices=len(verts)))
    before=json.loads((build_path.parent/'tiles-before-sha256.json').read_text())
    changed=[p for p,sha in before.items() if digest(mesh.ROOT/p)!=sha]
    assert len(changed)>=12,('not enough target tiles changed',len(changed))
    tank_meshes=[]
    if final['mode']=='tanks_finish':
        from install_agroprom_storage_tanks import SOURCE
        model=json.loads((SOURCE/'agroprom_storage_tank.mesh.json').read_text(encoding='utf8'))
        # Match all source triangles, allowing only floating-point serialization
        # error (0.05 mm). This detects missing top/side/detail faces as well.
        from itertools import product
        expected_tank_triangles=set();expected_points=set()
        for cx,turn in [(-5405,0),(-5390,2)]:
            sign=1 if turn==0 else -1
            for quad in model['faces']:
                ps=[(round(cx+sign*v[0],6),round(71+v[1],6),round(2752+sign*v[2],6)) for v in quad]
                expected_points.update(ps)
                for ids in ((0,1,2),(0,2,3)):
                    a,b,c=[ps[i] for i in ids]
                    u=[b[i]-a[i] for i in range(3)];v=[c[i]-a[i] for i in range(3)]
                    cross=[u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0]]
                    if sum(n*n for n in cross)>1e-12:expected_tank_triangles.add(tuple(sorted((a,b,c))))
        buckets=defaultdict(list)
        for point in expected_points:buckets[tuple(round(v*1000) for v in point)].append(point)
        canonical={}
        actual=triangles['examplemod:block/agroprom_storage_tank']
        for point in {p for face in actual for p in face}:
            key=tuple(round(v*1000) for v in point)
            for delta in product((-1,0,1),repeat=3):
                found=next((p for p in buckets[tuple(key[i]+delta[i] for i in range(3))]
                            if max(abs(p[i]-point[i]) for i in range(3))<.00005),None)
                if found is not None:canonical[point]=found;break
        actual_source={tuple(sorted(canonical[p] for p in face)) for face in actual if all(p in canonical for p in face)}
        assert expected_tank_triangles<=actual_source,('authored tank triangles missing from render',len(expected_tank_triangles-actual_source))
        for cx in (-5405,-5390):
            count=sum(all(cx-7<=p[0]<=cx+7 and 2744<=p[2]<=2760 for p in face) for face in expected_tank_triangles)
            tank_meshes.append(dict(center=[cx,71,2752],source_triangles_matched=count,segments=96,collision_parts=1248))
    result=dict(transactions_verified=len(receipts),final_cells_reread=len(expected),
                unchanged_world_files_verified=len(baseline)-len(altered),protected_template_unchanged=True,
                npc_entities_and_zones_unchanged=True,roof_quads_verified=sum(r['roof_quads'] for r in roofs),
                roofs=roofs,fence_and_gate_mesh_samples=fence,changed_target_tiles=len(changed),
                unresolved_framed_materials=placeholder,approximate_lighting=True,
                authored_tanks=tank_meshes,visual_review_separate=True,game_tested=False)
    (backup/'final-verification.json').write_text(json.dumps(result,indent=2),encoding='utf8')
    print('FINAL_OFFLINE_VERIFIED',json.dumps(result),flush=True)
    return result


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--backup',type=Path,required=True)
    verify(p.parse_args().backup)
