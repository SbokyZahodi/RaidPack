"""Verify the depot-yard cell journal and actual BlueMap roof vertices, offline."""
import argparse
import gzip
import hashlib
import json
import math
import struct
from pathlib import Path

from dress_agroprom import INSTANCE, WorldView
from nbtlib import get, read_nbt, write_nbt
from verify_vehicle_cemetery import ROOT, positions, tile_path


def materials(path,tx,tz):
    """Read actual mesh material batches, rather than inferring from HTTP 200."""
    textures=json.loads(gzip.decompress((ROOT/'textures.json.gz').read_bytes()))
    data=gzip.decompress(path.read_bytes())
    flags=data[1];nv=int.from_bytes(data[2:5],'little');ni=int.from_bytes(data[5:8],'little')
    offset=8;widths={1:4,3:1,4:2,6:4,7:1,8:2,10:4};vertices=[]
    for _ in range(flags&31):
        end=data.index(0,offset);tag=data[end+1];name=data[offset:end].decode()
        offset=(end+5)//4*4
        if name=='position':
            assert tag&15==1 and ((tag>>4)&3)+1==3
            vertices=[struct.unpack_from('<fff',data,offset+i*12) for i in range(nv)]
        offset+=nv*widths[tag&15]*(((tag>>4)&3)+1)
    offset=(offset+3)//4*4
    if flags&128:
        indices=struct.unpack_from('<'+('I' if flags&64 else 'H')*ni,data,offset)
        offset+=ni*(4 if flags&64 else 2)
    else:
        indices=range(nv)
    offset=(offset+3)//4*4
    result={};roof_placeholders=0;other_placeholders=0
    while offset+12<=len(data):
        mat,start,count=struct.unpack_from('<iii',data,offset)
        if mat==-1:
            break
        texture=textures[mat].get('resourcePath','')
        result[texture]=result.get(texture,0)+count
        if texture.startswith('framedblocks:block/framed_block'):
            for index in indices[start:start+count]:
                x,y,z=vertices[index];x+=tx*32+2;z+=tz*32+2
                if -4196<=x<=-4156 and 79<=y<=80 and 2233<=z<=2244:
                    roof_placeholders+=1
                else:
                    other_placeholders+=1
        offset+=12
    return result,roof_placeholders,other_placeholders


def capture(backup):
    records=[]
    tiles=set()
    for x,z in ((-4215,2229),(-4180,2239),(-4163,2239),(-4206,2250),(-4170,2270),(-4150,2263)):
        tx,tz=math.floor((x-2)/32),math.floor((z-2)/32)
        if (tx,tz) in tiles:
            continue
        tiles.add((tx,tz));p=tile_path(tx,tz)
        records.append(dict(pos=[x,z],tile=p.relative_to(ROOT).as_posix(),sha256=hashlib.sha256(p.read_bytes()).hexdigest()))
    (backup/'bluemap-before.json').write_text(json.dumps(records,indent=2),encoding='utf8')


def verify(backup):
    plan=json.loads((backup/'yard-plan.json').read_text(encoding='utf8'))
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    live=WorldView(INSTANCE/'saves/projecty-world')
    for row in rows:
        p=tuple(row['pos'])
        s=read_nbt(write_nbt('',row['after']))[1]
        e=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert live.block(p)==s and live.entities.get(p)==e,('saved state',p)
    # Only exposed UP roof corners are expected; the small DOWN hanging plate
    # uses another face and the deck hides some internal solid geometry.
    expected=set()
    for card in plan['roof']:
        x,y,z=card['pos']
        for dx,dz,h in ((0,0,card['north']),(0,1,card['south']),(1,1,card['south']),(1,0,card['north'])):
            expected.add((x+dx,y+h/16,z+dz))
    tiles={(math.floor((x-2)/32),math.floor((z-2)/32)) for x,y,z in expected}
    tiles |= {(x-1,z) for x,z in list(tiles)} | {(x,z-1) for x,z in list(tiles)}
    actual=set()
    for key in tiles:
        if tile_path(*key).exists():
            actual.update(positions(*key))
    assert expected<=actual,('missing roof vertices',len(expected-actual),sorted(expected-actual)[:10])
    before=json.loads((backup/'bluemap-before.json').read_text())
    for r in before:
        tile=ROOT/r['tile']
        r['after_sha256']=hashlib.sha256(tile.read_bytes()).hexdigest()
        # The watcher may have rendered the world between publication and the
        # capture. Equal forced-render hashes then mean deterministic current
        # data, so require explicit geometry AND the new materials in each tile.
        tx,tz=(math.floor((n-2)/32) for n in r['pos'])
        used,roof_placeholders,retained_placeholders=materials(tile,tx,tz)
        required={'minecraft:block/light_gray_wool','minecraft:block/iron_block'}
        required.add('minecraft:block/chain' if r['pos'][1]>=2242 and r['pos'][0]<-4158 else 'minecraft:block/black_wool')
        assert all(used.get(n,0)>0 for n in required),('missing authored mesh materials',r,required)
        assert roof_placeholders==0,('new roof has uncammouflaged placeholders',r)
        r['retained_surrounding_placeholder_vertices']=retained_placeholders
        r['authored_material_vertices']={n:used[n] for n in sorted(required)}
    receipt=dict(cells_reread=len(rows),verified_tiles=len(before),
                 changed_tiles=sum(r['after_sha256']!=r['sha256'] for r in before),
                 hash_note='Baseline captured after world publication; watcher had already rendered these tiles. Exact new roof vertices and authored materials verified independently.',
                 exposed_roof_vertices=len(expected),
                 matched_roof_vertices=len(expected&actual),tiles=before,approximate_lighting=True,game_tested=False)
    (backup/'bluemap-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps({k:v for k,v in receipt.items() if k!='tiles'}))


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--backup',type=Path,required=True)
    p.add_argument('--capture',action='store_true')
    a=p.parse_args()
    capture(a.backup) if a.capture else verify(a.backup)
