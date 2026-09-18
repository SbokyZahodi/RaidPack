"""Read-only terrain survey of the saved Agroprom polygon; never writes world data."""
import gzip
import json
from collections import Counter
import smooth_patch as p
from nbtlib import get, get_list, read_nbt


def inside(x,z,points):
    odd=False
    for a,b in zip(points,points[1:]+points[:1]):
        if (a[1]>z)!=(b[1]>z) and x<(b[0]-a[0])*(z-a[1])/(b[1]-a[1])+a[0]:
            odd=not odd
    return odd


def regions():
    root=read_nbt(gzip.decompress((p.WORLD/'data/project_y_regions.dat').read_bytes()))[1]
    saved=get_list(get(root,'data'),'regions')
    raid=next(r for r in saved if get(r,'id')=='raid_boundary')
    assert get(raid,'shape')=='polygon' and get(raid,'dimension')=='minecraft:overworld'
    points=[(get(v,'x'),get(v,'z')) for v in get_list(raid,'polygon')]
    document=json.loads((p.WORLD/'project_y_zones.json').read_text(encoding='utf-8'))
    exported=next(r for r in document['objects'] if r['id']=='raid_boundary')
    assert points==[(v['x'],v['z']) for v in exported['points']], 'Saved/exported zone mismatch'
    return points,saved


def in_region(x,z,r):
    if get(r,'shape')=='polygon':
        return inside(x,z,[(get(v,'x'),get(v,'z')) for v in get_list(r,'polygon')])
    lo,hi=get(r,'min'),get(r,'max')
    return get(lo,'x')<=x<=get(hi,'x') and get(lo,'z')<=z<=get(hi,'z')


def scan():
    points,saved=regions()
    xmin,xmax=min(x for x,z in points),max(x for x,z in points)
    zmin,zmax=min(z for x,z in points),max(z for x,z in points)
    excluded=[r for r in saved if get(r,'id')!='raid_boundary']
    surface={}
    counts=Counter()
    materials=Counter()
    chunk_count=0
    # One region at a time: do not retain hundreds of millions of underground blocks.
    for rx in range(xmin//512,xmax//512+1):
        for rz in range(zmin//512,zmax//512+1):
            path=p.WORLD/'region'/f'r.{rx}.{rz}.mca'
            data=path.read_bytes()
            for cx in range(max(xmin//16,rx*32),min(xmax//16,rx*32+31)+1):
                for cz in range(max(zmin//16,rz*32),min(zmax//16,rz*32+31)+1):
                    entry=p.s.old.read_chunk_from_region(data,cx,cz)
                    if entry is None: continue
                    root=read_nbt(entry[0])[1]
                    chunk_count+=1
                    top={}
                    blocked={(get(b,'x')&15,get(b,'z')&15) for b in get_list(root,'block_entities')}
                    for sec in sorted(get_list(root,'sections'),key=lambda s:get(s,'Y')%256,reverse=True):
                        sy=get(sec,'Y'); sy=sy-256 if sy>=128 else sy
                        if sy<0: continue
                        bs=get(sec,'block_states')
                        if not bs: continue
                        pal=get_list(bs,'palette')
                        names=[p.s.old.name(v) for v in pal]
                        if all(n in p.s.old.AIR or n.endswith('_leaves') for n in names): continue
                        raw=get(bs,'data')
                        ids=p.s.old.unpack(raw,p.s.old.bits_for(len(pal))) if raw else [0]*4096
                        for i in range(4095,-1,-1):
                            q=(i&15,(i>>4)&15)
                            if q in top: continue
                            name=names[ids[i]]
                            if name in p.s.old.AIR or name.endswith('_leaves'): continue
                            top[q]=(sy*16+(i>>8),name)
                    for (lx,lz),(y,name) in top.items():
                        x,z=cx*16+lx,cz*16+lz
                        if not inside(x+.5,z+.5,points): continue
                        counts['polygon_columns']+=1
                        materials[name]+=1
                        if any(in_region(x+.5,z+.5,r) for r in excluded):
                            counts['gameplay_exclusion']+=1
                        elif (lx,lz) in blocked:
                            counts['block_entity_column']+=1
                        elif name not in p.s.NATURAL:
                            counts['non_natural_surface']+=1
                        else:
                            surface[x,z]=(y,name)
            print('survey_region',rx,rz,'columns',counts['polygon_columns'],flush=True)
    # Require a two-block natural buffer; leaves are not edited and trunks exclude nearby terrain.
    safe={q:v for q,v in surface.items()
          if all((q[0]+dx,q[1]+dz) in surface for dx in range(-2,3) for dz in range(-2,3))}
    slopes={q:v for q,v in safe.items()
            if 0<max(surface[q[0]+dx,q[1]+dz][0] for dx in range(-2,3) for dz in range(-2,3))-
                 min(surface[q[0]+dx,q[1]+dz][0] for dx in range(-2,3) for dz in range(-2,3))<=3}
    report={'bounds':[xmin,xmax,zmin,zmax],'counts':dict(counts),'read_chunks':chunk_count,
            'natural_surface':len(surface),'buffered_natural':len(safe),'gentle_slope_columns':len(slopes),
            'materials':dict(materials.most_common(20)),
            'pilot_inside_raid':inside(-4960,2790,points)}
    print(json.dumps(report,ensure_ascii=True,indent=2),flush=True)
    return report,surface,safe,slopes


if __name__=='__main__':
    scan()
