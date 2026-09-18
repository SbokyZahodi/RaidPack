"""12x12 collapsible surface experiment; dry-run unless --apply.

FramedBlocks 9.4.3: UP offsets order NW,SW,SE,NE; 5 bits per offset.
The perimeter is preserved; constrained relaxation smooths the interior.
"""
import argparse
import copy
import json
import math
import shutil
from pathlib import Path
from datetime import datetime
import smooth_surface as s
from nbtlib import get, get_list, set_value

X, Z, SIZE = -4966, 2790, 12
CORNERS = ((0,0),(0,1),(1,1),(1,0))
WORLD = Path(r'C:\Users\sboky\AppData\Roaming\PrismLauncher\instances\Project Y - TaCZ\minecraft\saves\STALCRAFT Zone')
BACKUPS = Path(r'C:\Users\sboky\Documents\Project Y Backups')
BASE = BACKUPS/'STALCRAFT Zone-20260916-143659'
REPORT = BACKUPS/'STALCRAFT Zone-20260916-174039-before-shared-surface-report.json'
PREVIOUS = BACKUPS/'STALCRAFT Zone-20260916-175413-before-collapsible-patch-report.json'


def read_state(chunks, pos):
    _, _, pal, ids, idx = s.state_at(chunks,pos)
    return copy.deepcopy(pal[ids[idx]])


def initial_fit(ground):
    desired = {}
    for vx in range(X,X+SIZE+1):
        for vz in range(Z,Z+SIZE+1):
            desired[vx,vz] = sum(ground[vx+dx,vz+dz]+1
                                 for dx in (-2,-1,0,1) for dz in (-2,-1,0,1))/16
    layers = {(x,z): math.floor(sum(desired[x+dx,z+dz] for dx,dz in CORNERS)/4)
              for x in range(X,X+SIZE) for z in range(Z,Z+SIZE)}
    vertices = {}
    for (vx,vz), target in desired.items():
        adjoining = [layers[vx+dx,vz+dz] for dx in (-1,0) for dz in (-1,0)
                     if (vx+dx,vz+dz) in layers]
        low, high = max(adjoining), min(adjoining)+1
        if low > high:
            raise ValueError('Terrain too steep for single-layer patch')
        vertices[vx,vz] = max(low*16,min(high*16,round(target*16)))
    return layers,vertices


def roughness(vertices):
    return sum((vertices[x-1,z]-2*v+vertices[x+1,z])**2 +
               (vertices[x,z-1]-2*v+vertices[x,z+1])**2
               for (x,z),v in vertices.items()
               if X<x<X+SIZE and Z<z<Z+SIZE)


def fit(ground):
    layers, original = initial_fit(ground)
    vertices = dict(original)
    # Coordinate descent on squared second differences, retaining the complete
    # existing perimeter and valid single-block height intervals. Work directly
    # on the 1/16 grid so rounding cannot reintroduce the optimized kinks.
    for iteration in range(80):
        changed = False
        for x,z in sorted(vertices):
            if x in (X,X+SIZE) or z in (Z,Z+SIZE): continue
            adjacent = [layers[x+dx,z+dz] for dx in (-1,0) for dz in (-1,0)]
            low,high = 16*max(adjacent),16*(min(adjacent)+1)
            def cost(value):
                old = vertices[x,z]
                vertices[x,z] = value
                total = 0
                for dx,dz in ((1,0),(0,1)):
                    for shift in (-1,0,1):
                        cx,cz = x+shift*dx,z+shift*dz
                        pts = [(cx+i*dx,cz+i*dz) for i in (-1,0,1)]
                        if all(p in vertices for p in pts):
                            a,b,c = (vertices[p] for p in pts)
                            total += (a-2*b+c)**2
                vertices[x,z] = old
                return total + 0.05*(value-original[x,z])**2
            current=vertices[x,z]
            best=min(range(low,high+1),key=lambda v:(cost(v),abs(v-current)))
            if cost(best)<cost(current):
                vertices[x,z]=best
                changed=True
        if not changed: break
    print('roughness_before',roughness(original),'after',roughness(vertices),flush=True)
    assert roughness(vertices)<roughness(original)
    assert all(vertices[p]==v for p,v in original.items()
               if p[0] in (X,X+SIZE) or p[1] in (Z,Z+SIZE))
    return layers,vertices


def deform(pos, camo, heights):
    x,y,z = pos
    offsets = [16*(y+1)-h for h in heights]
    if not all(0<=v<=16 for v in offsets):
        raise ValueError('Invalid collapsible range')
    state = {'Name':(8,'framedblocks:framed_collapsible_block'),
             'Properties':(10,{'face':(8,'up'),'waterlogged':(8,'false')})}
    be = s.old.framed_be(x,y,z,s.old.name(camo))
    be['id'] = (8,'framedblocks:framed_collapsible_block')
    be['face'] = (3,1)
    be['offsets'] = (3,sum(v<<(5*i) for i,v in enumerate(offsets)))
    get(be,'camo')['state'] = (10,copy.deepcopy(camo))
    return state,be


def heightmaps(root,x,z,oldtop,newtop):
    # Existing canopy/structure heights above the edited surface stay intact.
    # Overworld uses -64; do not infer it from omitted empty sections.
    min_y = -64
    index = (z&15)*16+(x&15)
    for key,(tag,values) in (get(root,'Heightmaps') or {}).items():
        if tag != 12 or len(values)!=37:
            raise ValueError('Unexpected heightmap encoding')
        slot,shift = index//7,(index%7)*9
        value=values[slot] & ((1<<64)-1)
        current=(value>>shift)&511
        if current+min_y <= oldtop+1:
            value=(value & ~(511<<shift)) | ((newtop+1-min_y)<<shift)
            values[slot]=value if value<(1<<63) else value-(1<<64)


def run(apply, *, area=None, fitter=None, history=None, label='collapsible-patch'):
    start_x,start_z,size=area or (X,Z,SIZE)
    bounds = (start_x-3,start_x+size+2,start_z-3,start_z+size+2)
    initial,_,_=s.old.load_chunks(str(BASE),*bounds)
    chunks, originals, regions=s.old.load_chunks(str(WORLD),*bounds)
    _,cols,_,_,_,_=s.old.build_view(initial,*bounds)
    ground={(x,z):max(y for y,n in col.items() if n in s.NATURAL)
            for (x,z),col in cols.items() if any(n in s.NATURAL for n in col.values())}
    layers,vertices=fitter(ground,chunks) if fitter else fit(ground)
    known={tuple(p['pos']):p for p in json.loads(REPORT.read_text())['positions']}
    previous={}
    for report in history or (PREVIOUS,):
        previous.update({tuple(p['pos']):p for p in json.loads(report.read_text())['edits']})
    previous_tops={}
    for (x,y,z),record in previous.items():
        if record['after']['Name'][1] not in s.old.AIR:
            previous_tops[x,z]=max(y,previous_tops.get((x,z),y))
    edits=[]
    surface=[]
    for (x,z),layer in sorted(layers.items()):
        oldtop=ground[x,z]
        if abs(layer-oldtop)>2:
            raise ValueError('Excessive terrain displacement')
        camo=read_state(initial,(x,oldtop,z))
        heights=[vertices[x+dx,z+dz] for dx,dz in CORNERS]
        newtop=math.ceil(max(heights)/16)-1
        previous_top=previous_tops.get((x,z),oldtop)
        for y in range(min(layer,oldtop)-1,max(layer,oldtop,previous_top)+2):
            pos=(x,y,z)
            cur=read_state(chunks,pos)
            root=chunks[x//16,z//16]
            bes=[be for be in get_list(root,'block_entities')
                 if tuple(get(be,k) for k in ('x','y','z'))==pos]
            prior=previous.get(pos)
            if prior:
                # JSON changes tuples to lists; normalize for exact state checks.
                grass_growth=(prior['after']=={'Name':[8,'minecraft:dirt']} and
                              cur=={'Name':(8,'minecraft:grass_block'),
                                    'Properties':(10,{'snowy':(8,'false')})})
                canonical=copy.deepcopy(cur)
                if s.old.name(cur)=='framedblocks:framed_collapsible_block':
                    props=get(canonical,'Properties')
                    for key in ('propagates_skylight','glowing','rot_split_line'):
                        if get(props,key)=='false': props.pop(key)
                if json.loads(json.dumps(canonical))!=prior['after'] and not grass_growth:
                    raise ValueError(f'User changed previous patch at {pos}')
                expected=prior['entity']
                if expected:
                    if len(bes)!=1:
                        raise ValueError(f'Missing patch entity at {pos}')
                    for key in ('id','face','offsets','camo'):
                        if json.loads(json.dumps(bes[0].get(key)))!=expected.get(key):
                            raise ValueError(f'Changed patch entity {key} at {pos}')
                elif bes:
                    raise ValueError(f'Unexpected entity at {pos}')
            elif s.old.name(cur).startswith('framedblocks:'):
                record=known.get(pos)
                if not record or s.old.name(cur)!=record['state']['Name'][1] or len(bes)!=1:
                    raise ValueError(f'Unknown framed block at {pos}')
                for key,value in record['state']['Properties'][1].items():
                    if get(get(cur,'Properties'),key)!=value[1]:
                        raise ValueError(f'Changed framed state at {pos}')
                if get(get(get(bes[0],'camo'),'state'),'Name')!=record['material']:
                    raise ValueError(f'Changed camo at {pos}')
            elif s.old.name(cur) not in s.NATURAL|s.old.AIR or bes:
                raise ValueError(f'Protected block at {pos}: {s.old.name(cur)}')
            be=None
            if y>newtop:
                state={'Name':(8,'minecraft:air')}
            elif y==layer and min(heights)<16*(layer+1):
                state,be=deform(pos,camo,heights)
                surface.append((pos,heights))
            else:
                state=copy.deepcopy(camo)
                if y<newtop and s.old.name(state)=='minecraft:grass_block':
                    state={'Name':(8,'minecraft:dirt')}
                if y<newtop and s.old.name(cur) in s.NATURAL:
                    state=cur  # Preserve existing subsurface and natural grass growth.
            if cur!=state or bes or be:
                before=s.replace(chunks,pos,state,be)
                edits.append({'pos':pos,'before':before,'before_entities':copy.deepcopy(bes),
                              'after':state,'entity':be})
        heightmaps(chunks[x//16,z//16],x,z,max(oldtop,previous_top),newtop)
    # Decode generated NBT independently, including flat blocks and different layers.
    actual={}
    for x,z in layers:
        root=chunks[x//16,z//16]
        for y in range(max(layers[x,z],ground[x,z],previous_tops.get((x,z),ground[x,z]))+1,
                       min(layers[x,z],ground[x,z])-2,-1):
            state=read_state(chunks,(x,y,z))
            if s.old.name(state) in s.old.AIR: continue
            if s.old.name(state)=='framedblocks:framed_collapsible_block':
                be=next(be for be in get_list(root,'block_entities')
                        if tuple(get(be,k) for k in ('x','y','z'))==(x,y,z))
                assert get(be,'id')=='framedblocks:framed_collapsible_block'
                assert get(be,'face')==1 and get(get(state,'Properties'),'face')=='up'
                packed=get(be,'offsets')
                actual[x,z]=[16*(y+1)-((packed>>(5*i))&31) for i in range(4)]
            else:
                assert s.old.name(state) in s.NATURAL
                actual[x,z]=[16*(y+1)]*4
            break
        assert actual[x,z]==[vertices[x+dx,z+dz] for dx,dz in CORNERS]
    # Validate every interior edge, including flat cells and cells on different Y layers.
    edge_count=0
    for x,z in layers:
        h=actual[x,z]
        for dx,dz,ours,theirs in ((1,0,(3,2),(0,1)),(0,1,(1,2),(0,3))):
            if (x+dx,z+dz) not in layers: continue
            n=actual[x+dx,z+dz]
            assert [h[i] for i in ours]==[n[i] for i in theirs]
            edge_count+=1
    changed={(p['pos'][0]//16,p['pos'][2]//16):True for p in edits}
    for key in changed:
        assert s.old.read_nbt(s.old.write_nbt('',chunks[key]))[1]==chunks[key]
    print('patch',start_x,start_z,size,'deformed',len(surface),'edits',len(edits),'matching_edges',edge_count,flush=True)
    if not apply:
        print('DRY_RUN_ONLY')
        return
    backup=BACKUPS/('STALCRAFT Zone-'+datetime.now().strftime('%Y%m%d-%H%M%S')+'-before-'+label)
    shutil.copytree(WORLD,backup,ignore=shutil.ignore_patterns('session.lock'))
    files=[p for p in WORLD.rglob('*') if p.is_file() and p.name!='session.lock']
    for p in files:
        if s.digest(p)!=s.digest(backup/p.relative_to(WORLD)):
            raise RuntimeError('Backup verification failed')
    print('VERIFIED_BACKUP',backup,len(files),flush=True)
    for path,data in regions.items():
        if Path(path).read_bytes()!=data: raise RuntimeError('World changed')
    journal={'backup':str(backup),'bounds':[start_x,start_x+size-1,start_z,start_z+size-1],
             'edits':edits,'surface':surface,'matching_edges':edge_count,'status':'prepared'}
    report_path=BACKUPS/(backup.name+'-report.json')
    report_path.write_text(json.dumps(journal,indent=2),encoding='utf-8')
    s.old.rewrite_regions(str(WORLD),chunks,originals,regions,changed)
    check,_,_=s.old.load_chunks(str(WORLD),*bounds)
    assert check==chunks
    journal['status']='applied_verified'
    report_path.write_text(json.dumps(journal,indent=2),encoding='utf-8')
    print('APPLIED_VERIFIED',len(changed),'chunks')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    args=parser.parse_args()
    if args.apply:
        import msvcrt
        with open(WORLD/'session.lock','r+b') as lock:
            msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
            try: run(True)
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)
    else:
        run(False)
