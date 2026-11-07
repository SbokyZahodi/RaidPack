"""Read-only architectural survey; reports exact shells, materials and entrances."""
from collections import Counter, defaultdict
import argparse
from dress_agroprom import INSTANCE, WorldView, AIR
import smooth_terrain as st
from nbtlib import get, get_list
from svalka_survey import cluster

def survey(bounds):
    chunks, _, _ = st.load_chunks(str(INSTANCE/'saves/projecty-world'), *bounds)
    blocks = {}
    for (cx,cz),root in chunks.items():
        for sec in get_list(root,'sections'):
            sy=get(sec,'Y'); bs=get(sec,'block_states')
            if not bs or sy<3 or sy>8: continue
            pal=get_list(bs,'palette'); names=[get(s,'Name') for s in pal]
            wanted={i for i,n in enumerate(names) if any(t in n for t in ('planks','bricks','quartz','glass','terracotta','concrete','sandstone','iron_block','_stairs','_slab','chest','zcraft'))}
            if not wanted: continue
            raw=get(bs,'data'); ids=st.unpack(raw,st.bits_for(len(pal))) if raw else [0]*4096
            for i,k in enumerate(ids):
                if k not in wanted: continue
                x=cx*16+(i&15);z=cz*16+((i>>4)&15);y=sy*16+(i>>8)
                if bounds[0]<=x<=bounds[1] and bounds[2]<=z<=bounds[3]: blocks[x,y,z]=names[k]
    columns={(x,z) for x,y,z in blocks}
    for group in sorted(cluster(list(columns),3),key=len,reverse=True):
        if len(group)<8: continue
        cells=set(group); selected={p:n for p,n in blocks.items() if (p[0],p[2]) in cells}
        print('SITE',len(group),'XYZ',[(min(p[i] for p in selected),max(p[i] for p in selected)) for i in range(3)],Counter(selected.values()).most_common(9),flush=True)
    return blocks

if __name__=='__main__':
    a=argparse.ArgumentParser();a.add_argument('bounds',nargs=4,type=int)
    a.add_argument('--layers',nargs='+',type=int)
    args=a.parse_args(); bounds=tuple(args.bounds)
    if not args.layers: survey(bounds)
    else:
        view=WorldView(INSTANCE/'saves/projecty-world'); legend={};symbols='0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz'
        for y in args.layers:
            print('LAYER',y,'X',bounds[:2])
            for z in range(bounds[2],bounds[3]+1):
                row=''
                for x in range(bounds[0],bounds[1]+1):
                    n=get(view.block((x,y,z)),'Name').split(':')[-1]
                    if n in ('air','cave_air','void_air'): s=' '
                    elif n in st.NATURAL: s='.'
                    elif any(q in n for q in ('leaves','_wood','_log','grass','fern')): s='*'
                    else:
                        if n not in legend: legend[n]=symbols[len(legend)%len(symbols)]
                        s=legend[n]
                    row+=s
                print(z,row)
        print('LEGEND',legend)
        print('ENTITIES',[(p,get(b,'id')) for p,b in view.entities.items() if bounds[0]<=p[0]<=bounds[1] and bounds[2]<=p[2]<=bounds[3] and not get(b,'id').startswith('framedblocks:')])
