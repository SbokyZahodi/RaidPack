"""Verify the saved NII cells and BlueMap geometry, without game/UI access."""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import struct
from pathlib import Path

from rework_nii_complex import BACKUPS, WORLD, Nii, WorldView
from nbtlib import get

ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps/smooth_agroprom'


def tile_path(x,z):
    # BlueMap's file storage splits the signed coordinate into path digits.
    raw='x'+str(x)
    p=ROOT/'tiles/0'/raw[:3]
    for d in raw[3:]:p/=d
    raw='z'+str(z)
    p/=raw[:2]
    for d in raw[2:-1]:p/=d
    return p/(raw[-1]+'.prbm.gz')


def mesh(x,z,textures):
    data=gzip.decompress(tile_path(x,z).read_bytes())
    assert data[0]==1 and not data[1]&32
    flags=data[1];vertices=int.from_bytes(data[2:5],'little');indices=int.from_bytes(data[5:8],'little')
    offset=8;positions=None
    for _ in range(flags&31):
        end=data.index(0,offset);name=data[offset:end].decode();kind=data[end+1]
        width={1:4,3:1,4:2,6:4,7:1,8:2,10:4}[kind&15];card=((kind>>4)&3)+1
        offset=(end+5)//4*4
        if name=='position':
            assert kind&15==1
            positions=[struct.unpack_from('<fff',data,offset+i*card*width) for i in range(vertices)]
        offset+=vertices*card*width
    assert positions
    positions=[(p[0]+x*32+2,p[1],p[2]+z*32+2) for p in positions]
    offset=(offset+3)//4*4
    ix=None
    if flags&128:
        fmt='I' if flags&64 else 'H'
        ix=struct.unpack_from('<'+fmt*indices,data,offset)
        offset+=indices*(4 if flags&64 else 2)
    offset=(offset+3)//4*4;groups={}
    while offset+12<=len(data):
        material,start,count=struct.unpack_from('<iii',data,offset)
        if material==-1:break
        name=textures[material]['resourcePath']
        ps=[positions[i] for i in ix[start:start+count]] if ix else positions[start:start+count]
        groups.setdefault(name,[]).extend(ps)
        offset+=12
    return groups


def verify(receipt,write_report=False):
    data=json.loads(receipt.read_text(encoding='utf-8'));assert data['applied']
    for raw,sha in data['final_sha256'].items():
        assert hashlib.sha256(Path(raw).read_bytes()).hexdigest()==sha,('Region changed',raw)
    journal=json.loads(gzip.decompress((receipt.parent/'block-journal.json.gz').read_bytes()))
    view=WorldView(WORLD)
    for entry in journal:
        p=tuple(entry['pos']);assert json.loads(json.dumps(view.block(p)))==entry['after'],('Saved block mismatch',p)
        assert json.loads(json.dumps(view.entities.get(p)))==entry['after_entity'],('Saved BE mismatch',p)
    textures=json.loads(gzip.decompress((ROOT/'textures.json.gz').read_bytes()))
    meshes={};model=Nii(view)
    def points(p):
        key=(math.floor((p[0]-2)/32),math.floor((p[2]-2)/32))
        if key not in meshes:meshes[key]=mesh(*key,textures)
        return meshes[key]
    def hits(p,bounds,accept):
        return sum(all(bounds[i]-.0001<=v[i]<=bounds[i+3]+.0001 for i in range(3))
            for name,vertices in points(p).items() if accept(name) for v in vertices)
    furniture=[]
    def material_names(identifier):
        ns,path=identifier.split(':',1)
        raw=json.loads(model.jar.read(f'assets/{ns}/models/{path}.json'))
        merged={}
        if raw.get('parent') and ':' in raw['parent']:
            merged.update(material_names(raw['parent'])[0])
        merged.update(raw.get('textures',{}))
        names=set()
        for value in merged.values():
            seen=set()
            while value.startswith('#'):
                assert value not in seen
                seen.add(value);value=merged[value[1:]]
            names.add(value)
        return merged,names
    try:
        for card in data['furniture']:
            variant=json.loads(model.jar.read('assets/zcraft_decorations/blockstates/'+card['id']+'.json'))['variants']['facing='+card['state_facing']]
            names=material_names(variant['model'])[1]
            count=hits(card['pos'],card['model_bounds'],lambda n:n in names)
            assert count>=4,('Furniture missing from render',card['id'],card['pos'],count,names)
            furniture.append(dict(id=card['id'],pos=card['pos'],matching_vertices=count))
        doors=lights=0
        for entry in journal:
            n=get(entry['after'],'Name');p=entry['pos']
            if n not in ('minecraft:oak_door','minecraft:sea_lantern'):continue
            texture='minecraft:block/sea_lantern' if n.endswith('sea_lantern') else 'minecraft:block/oak_door_'+get(get(entry['after'],'Properties'),'half').replace('lower','bottom').replace('upper','top')
            count=hits(p,[*p,p[0]+1,p[1]+1,p[2]+1],lambda n:n==texture)
            assert count>=4,('Door/light missing from render',p,texture,count)
            if n.endswith('sea_lantern'):lights+=1
            else:doors+=1
        summary=dict(world=str(WORLD),game_tested=False,saved_cells_verified=len(journal),
            rendered_furniture=len(furniture),rendered_door_halves=doors,rendered_lights=lights,
            mesh_tiles_verified=len(meshes),furniture=furniture,
            lighting='BlueMap generated with temporary ignore-missing-light-data=true; approximate lighting only; original config restored.')
        if write_report:
            (receipt.parent/'render-verification.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
        print(json.dumps({k:v for k,v in summary.items() if k!='furniture'},ensure_ascii=False))
    finally:model.jar.close()


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--receipt',type=Path,required=True)
    parser.add_argument('--write-report',action='store_true')
    args=parser.parse_args();verify(args.receipt,args.write_report)
