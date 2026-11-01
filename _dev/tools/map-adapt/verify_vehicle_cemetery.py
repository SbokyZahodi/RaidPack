"""Verify the applied cemetery journal and actual BlueMap fractional vertices.

No game launch or UI automation. Usage: py -3.13 verify_vehicle_cemetery.py
--backup <the retained vehicle-cemetery recovery directory>.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import struct
from pathlib import Path

from nbtlib import get
from rebuild_vehicle_cemetery import WORLD, WorldView, specifications

ROOT = Path(__file__).resolve().parents[1] / 'bluemap/.local/web/maps/smooth_agroprom'


def tile_path(tx,tz):
    xs,zs=str(abs(tx)),str(abs(tz))
    path=ROOT/'tiles/0'/('x'+('-' if tx<0 else '')+xs[0])
    for digit in xs[1:]:path/=digit
    path/='z'+('-' if tz<0 else '')+zs[0]
    for digit in zs[1:-1]:path/=digit
    return path/(zs[-1]+'.prbm.gz') if len(zs)>1 else Path(str(path)+'.prbm.gz')


def positions(tx,tz):
    data=gzip.decompress(tile_path(tx,tz).read_bytes())
    flags=data[1]
    assert data[0]==1 and not flags&32,'Unsupported mesh encoding'
    count=int.from_bytes(data[2:5],'little');offset=8
    widths={1:4,3:1,4:2,6:4,7:1,8:2,10:4}
    vertices=set()
    settings=json.loads((ROOT/'settings.json').read_text())['hires']
    for _ in range(flags&31):
        end=data.index(0,offset);name=data[offset:end].decode();tag=data[end+1]
        width,cardinality=widths[tag&15],((tag>>4)&3)+1
        offset=(end+5)//4*4
        if name=='position':
            assert tag&15==1 and cardinality==3
            for i in range(count):
                x,y,z=struct.unpack_from('<fff',data,offset+i*12)
                vertices.add((round(x*settings['scale'][0]+tx*32+settings['translate'][0],5),
                              round(y,5),round(z*settings['scale'][1]+tz*32+settings['translate'][1],5)))
        offset+=count*width*cardinality
    return vertices


def verify(backup):
    rows=json.loads(gzip.decompress((backup/'block-journal.json.gz').read_bytes()))
    live=WorldView(WORLD)
    expected=set()
    for row in rows:
        p=tuple(row['pos']);block=row['after'];entity=row['after_entity']
        # JSON arrays -> NBT tuples through the project's existing codec.
        from nbtlib import read_nbt, write_nbt
        block=read_nbt(write_nbt('',block))[1]
        entity=read_nbt(write_nbt('',entity))[1] if entity else None
        assert live.block(p)==block and live.entities.get(p)==entity,('Saved cell differs',p)
        if not entity or get(entity,'id')!='framedblocks:framed_collapsible_block' or get(entity,'face')!=1:continue
        x,y,z=p;offsets=get(entity,'offsets')
        for i,(dx,dz) in enumerate(((0,0),(0,1),(1,1),(1,0))):
            depth=16-((offsets>>(i*5))&31)
            if depth%16:expected.add((x+dx,y+depth/16,z+dz))
    vertices=set();tiles=set()
    for x,y,z in expected:
        tx,tz=math.floor((x-2)/32),math.floor((z-2)/32)
        tiles.update((tx+dx,tz+dz) for dx in (-1,0) for dz in (-1,0))
    for key in tiles:
        if tile_path(*key).exists():vertices.update(positions(*key))
    matched=expected&vertices
    assert expected==matched,('Missing authored fractional corners',len(expected-matched),sorted(expected-matched)[:10])
    before=json.loads((backup/'bluemap-before.json').read_text())
    for record in before:
        path=ROOT/record['tile']
        record['after_sha256']=hashlib.sha256(path.read_bytes()).hexdigest()
        assert record['after_sha256']!=record['sha256'],('Stale rendered tile',record)
    groups=[]
    applied=json.loads((backup/'report.json').read_text(encoding='utf-8'))
    for s in applied.get('vehicles',specifications()):
        a,b,c,d,e,f=s['bounds']
        count=sum(a<=x<=b+1 and c<=y<=d+1 and e<=z<=f+1 for x,y,z in matched)
        assert count>0,('Missing object geometry',s)
        groups.append(dict(kind=s['kind'],origin=s['origin'],matched_fractional_corners=count))
    report=dict(cells_reread=len(rows),origin_tiles_changed=len({r['tile'] for r in before}),
                authored_fractional_corners=len(expected),matched_fractional_corners=len(matched),
                tiles=before,objects=groups,approximate_lighting=True,game_tested=False)
    (backup/'bluemap-verification.json').write_text(json.dumps(report,indent=2),encoding='utf-8')
    print(json.dumps({k:v for k,v in report.items() if k not in ('tiles','objects')}))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--backup',type=Path,required=True)
    verify(parser.parse_args().backup)
