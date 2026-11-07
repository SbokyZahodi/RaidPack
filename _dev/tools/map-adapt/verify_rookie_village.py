"""Read back journal, then check authored roof vertices AND slate materials."""
import argparse
import gzip
import json
import math
import struct
from pathlib import Path
from collections import defaultdict
import verify_cordon
import verify_vehicle_cemetery as mesh
from rebuild_rookie_village import HOUSES

def material_vertices(tx,tz,textures,settings,triangles=False):
    data=gzip.decompress(mesh.tile_path(tx,tz).read_bytes());flags=data[1]
    assert data[0]==1 and not flags&32
    count=int.from_bytes(data[2:5],'little');ni=int.from_bytes(data[5:8],'little')
    widths={1:4,3:1,4:2,6:4,7:1,8:2,10:4};offset=8;points=[]
    for _ in range(flags&31):
        end=data.index(0,offset);name=data[offset:end].decode();tag=data[end+1]
        width=widths[tag&15];card=((tag>>4)&3)+1;offset=(end+5)//4*4
        if name=='position':
            assert width==4 and card==3
            for i in range(count):
                x,y,z=struct.unpack_from('<fff',data,offset+i*12)
                points.append((round(x*settings['scale'][0]+tx*32+settings['translate'][0],5),round(y,5),round(z*settings['scale'][1]+tz*32+settings['translate'][1],5)))
        offset+=count*width*card
    offset=(offset+3)//4*4
    indices=None
    if flags&128:
        size=4 if flags&64 else 2
        indices=struct.unpack_from('<'+('I' if size==4 else 'H')*ni,data,offset)
        offset+=ni*size
    offset=(offset+3)//4*4
    result=defaultdict(set)
    while offset+12<=len(data):
        material,start,length=struct.unpack_from('<iii',data,offset);offset+=12
        if material==-1:break
        name=textures[material]['resourcePath']
        selected=indices[start:start+length] if indices else range(start,start+length)
        if triangles:
            for i in range(0,len(selected),3):
                result[name].add(tuple(sorted(points[v] for v in selected[i:i+3])))
        else:
            for i in selected:result[name].add(points[i])
    return result

def verify(backup):
    verify_cordon.verify(backup)
    textures=json.loads(gzip.decompress((mesh.ROOT/'textures.json.gz').read_bytes()))
    settings=json.loads((mesh.ROOT/'settings.json').read_text())['hires']
    by_material=defaultdict(set)
    for tx in range(math.floor((-4442-2)/32),math.floor((-4354-2)/32)+2):
        for tz in range(math.floor((3793-2)/32),math.floor((3843-2)/32)+2):
            if mesh.tile_path(tx,tz).exists():
                for material,vertices in material_vertices(tx,tz,textures,settings).items():
                    by_material[material].update(vertices)
    results=[]
    for label,(a,b,c,d),material,hole in HOUSES:
        expected='minecraft:block/'+material
        matched={q for name,vs in by_material.items() if name==expected for q in vs if a<=q[0]<=b+1 and c<=q[2]<=d+1 and 73<=q[1]<=79}
        placeholders={q for name,vs in by_material.items() if name.startswith('framedblocks:block/framed_block') for q in vs if a+.01<q[0]<b+.99 and c+.01<q[2]<d+.99 and 73.01<q[1]<79}
        assert len(matched)>=8,('missing roof material',label,expected,len(matched))
        assert not placeholders,('scaffold roof material',label,len(placeholders))
        results.append(dict(house=label,texture=expected,matched_vertices=len(matched),placeholder_vertices=len(placeholders)))
    receipt=dict(roofs=results,game_tested=False,approximate_lighting=True)
    (backup/'roof-material-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps(receipt),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--backup',type=Path,required=True)
    verify(p.parse_args().backup)
