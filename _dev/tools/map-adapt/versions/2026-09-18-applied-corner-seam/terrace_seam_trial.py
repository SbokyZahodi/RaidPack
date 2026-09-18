"""24x24 additive terrace seam trial. Offline; dry-run unless --apply.

Revert only journal-proven experimental terrain edits inside the trial, then
place ordinary 45-degree FramedBlocks in air at the foot of natural steps.
Never extrapolate an averaged height field. West/east use Prism/Threeway
outer corners respectively so the user can compare them in game.
"""
import argparse
import copy
import json
import math
import os
import shutil
import tempfile
from collections import Counter
from datetime import datetime
from pathlib import Path

import audit_agroprom as audit
import smooth_patch as p
import smooth_connected_infill as infill
from nbtlib import get, get_list, set_value

BOUNDS = (-5296, -5273, 2648, 2671)
CORNERS = ((0,0),(1,0),(1,1),(0,1))


def in_bounds(x,z):
    a,b,c,d = BOUNDS
    return a <= x <= b and c <= z <= d


def from_json(compound):
    result = {}
    for key,(tag,value) in compound.items():
        if tag == 10:
            value = from_json(value)
        elif tag == 9:
            element,items = value
            value = (element, [from_json(i) if element == 10 else i for i in items])
        result[key] = (tag,value)
    return result


def canonical(state):
    state = copy.deepcopy(state)
    props = get(state,'Properties',{})
    for key in ('propagates_skylight','glowing','rot_split_line'):
        if get(props,key) == 'false': props.pop(key)
    return state


def entity_at(chunks,pos):
    return [b for b in get_list(chunks[pos[0]//16,pos[2]//16],'block_entities')
            if tuple(get(b,k) for k in ('x','y','z')) == pos]


def known_entity(actual, expected):
    if expected is None: return not actual
    if len(actual) != 1: return False
    keys = ('id','camo','face','offsets','glowing','intangible','reinforced')
    return all(get(actual[0],k) == get(expected,k) for k in keys)


def choose(bits, outer):
    if outer not in ('prism','threeway'):
        raise ValueError('Unsupported outer corner')
    shape = p.s.shape(bits)
    if shape is None: return None
    name,facing = shape
    if sum(bits) == 1: name = 'framed_'+outer+'_corner'
    props = {'facing':(8,facing),'waterlogged':(8,'false'),'yslope':(8,'true')}
    if name in ('framed_prism_corner','framed_threeway_corner'):
        props['top'] = (8,'false')
        if name == 'framed_prism_corner': props['offset'] = (8,'false')
    else:
        props['type'] = (8,'bottom')
    return {'Name':(8,'framedblocks:'+name),'Properties':(10,props)}


def corner_mask(heights):
    """Binary seam at the foot of a one-block step, never an averaged ramp."""
    if any((dx,dz) not in heights for dx in (-1,0,1) for dz in (-1,0,1)):
        return None
    y=heights[0,0]
    if max(heights.values())-min(heights.values())>1 or max(heights.values())!=y+1:
        return None
    return tuple(int(any(heights[dx+ox,dz+oz]>y for ox in (-1,0) for oz in (-1,0)))
                 for dx,dz in CORNERS)


def prepare():
    a,b,c,d = BOUNDS
    bounds = (a-2,b+2,c-2,d+2)
    chunks,originals,regions = p.s.old.load_chunks(str(p.WORLD),*bounds)
    initial = copy.deepcopy(chunks)
    polygon,zones = audit.regions()
    protected = {(x,z) for x in range(a-2,b+3) for z in range(c-2,d+3)
                 if not audit.inside(x+.5,z+.5,polygon) or
                 any(get(r,'id') != 'raid_boundary' and audit.in_region(x+.5,z+.5,r) for r in zones)}
    entity_regions={}
    for cx,cz in chunks:
        path=p.WORLD/'entities'/f'r.{cx//32}.{cz//32}.mca'
        if not path.exists(): continue
        if path not in entity_regions: entity_regions[path]=path.read_bytes()
        entry=p.s.old.read_chunk_from_region(entity_regions[path],cx,cz)
        if entry is None: continue
        root=p.s.old.read_nbt(entry[0])[1]
        for entity in get_list(root,'Entities'):
            pos=get_list(entity,'Pos')
            if len(pos)!=3: continue
            x,z=math.floor(pos[0]),math.floor(pos[2])
            protected.update((x+dx,z+dz) for dx in (-1,0,1) for dz in (-1,0,1))
    # Use only known previous experiments, not arbitrary backups or user files.
    paths = list(p.BACKUPS.glob('STALCRAFT Zone-20260917-132705-before-full-zone-smooth-batch-*.json'))
    paths += list(p.BACKUPS.glob('STALCRAFT Zone-20260917-152431-before-connected-infill-report.json'))
    paths += list(p.BACKUPS.glob('STALCRAFT Zone-20260917-154844-before-exact-seam-repair-report.json'))
    history = {}
    for path in sorted(paths):
        doc = json.loads(path.read_text(encoding='utf-8'))
        if doc.get('status') in ('prepared','preparing','rolled_back'): continue
        for e in doc.get('edits',[]):
            pos = tuple(e['pos'])
            if not in_bounds(pos[0],pos[2]): continue
            if pos not in history:
                history[pos] = {'before':from_json(e['before']),
                                'before_entities':[from_json(i) for i in e.get('before_entities',[])]}
            history[pos].update(after=from_json(e['after']),
                                entity=from_json(e['entity']) if e.get('entity') else None)
    conflicted = set()
    for pos,e in history.items():
        if canonical(p.read_state(chunks,pos)) != canonical(e['after']) or \
                not known_entity(entity_at(chunks,pos),e['entity']):
            conflicted.add((pos[0],pos[2]))
    # Preserve user edits and their immediate joins as a whole column.
    protected.update((x+dx,z+dz) for x,z in conflicted for dx in (-1,0,1) for dz in (-1,0,1))
    restored = 0
    for pos,e in history.items():
        if (pos[0],pos[2]) in protected: continue
        bes=e['before_entities']
        if len(bes)>1: raise ValueError('Multiple original block entities')
        p.s.replace(chunks,pos,e['before'],bes[0] if bes else None)
        restored += 1
    # Read the restored geometry; negative sections are irrelevant to this trial.
    _,columns,_,_,be_columns,_ = p.s.old.build_view(chunks,*bounds)
    surfaces = {}
    for q,col in columns.items():
        ys = [y for y,n in col.items() if 0 <= y < 200 and n in p.s.NATURAL]
        if not ys: continue
        y = max(ys)
        if any(yy>y and yy<200 and not n.endswith('_leaves') for yy,n in col.items()): continue
        if any(col.get(y+dy,'minecraft:air') not in p.s.old.AIR for dy in (1,2)): continue
        if q in be_columns: continue
        surfaces[q] = y
    proposals = {}
    for (x,z),y in sorted(surfaces.items()):
        if not in_bounds(x,z) or (x,z) in protected: continue
        neighbors = {(dx,dz):surfaces[x+dx,z+dz] for dx in (-1,0,1) for dz in (-1,0,1)
                     if (x+dx,z+dz) in surfaces}
        bits = corner_mask(neighbors)
        if bits is None: continue
        state = choose(bits,'prism' if x < (a+b+1)//2 else 'threeway')
        if state is not None: proposals[x,z] = (y+1,state,bits)
    # Adjacent seam pieces must agree. At the bounded trial edge and at trees
    # the seam ends against untouched terrain; report these terminations.
    edges=((1,0,(1,2),(0,3)),(-1,0,(0,3),(1,2)),(0,1,(3,2),(0,1)),(0,-1,(0,1),(3,2)))
    terminations=0
    matching=0
    for (x,z),(y,state,bits) in proposals.items():
        for dx,dz,ours,theirs in edges:
            q=x+dx,z+dz
            hs=[y+bits[i] for i in ours]
            if q in proposals:
                ny,_,nb=proposals[q]; other=[ny+nb[i] for i in theirs]
                assert hs==other, ('Seam mismatch',(x,z),q)
                matching+=1
            elif q not in surfaces or hs != [surfaces[q]+1]*2:
                terminations+=1
    for (x,z),(y,state,bits) in proposals.items():
        pos=x,y,z
        assert p.s.old.name(p.read_state(chunks,pos)) in p.s.old.AIR
        material=p.read_state(chunks,(x,y-1,z))
        be=p.s.old.framed_be(x,y,z,get(material,'Name'))
        set_value(get(be,'camo'),'state',10,material)
        p.s.replace(chunks,pos,state,be)
    affected=set(history)|{(x,v[0],z) for (x,z),v in proposals.items()}
    edits=[]
    for pos in sorted(affected):
        before=p.read_state(initial,pos); after=p.read_state(chunks,pos)
        oldbe=entity_at(initial,pos); newbe=entity_at(chunks,pos)
        if before==after and oldbe==newbe: continue
        edits.append({'pos':pos,'before':before,'before_entities':oldbe,
                      'after':after,'entity':newbe[0] if newbe else None})
    for x,z in {(e['pos'][0],e['pos'][2]) for e in edits}:
        oldys=[yy for yy in range(50,130) if p.s.old.name(p.read_state(initial,(x,yy,z))) not in p.s.old.AIR]
        newys=[yy for yy in range(50,130) if p.s.old.name(p.read_state(chunks,(x,yy,z))) not in p.s.old.AIR]
        p.heightmaps(chunks[x//16,z//16],x,z,max(oldys),max(newys))
    stats={'restored_positions':restored,'conflicted_columns':len(conflicted),
           'seam_blocks':len(proposals),'net_edits':len(edits),
           'matching_directed_seam_edges':matching,'untouched_boundary_terminations':terminations,
           'shapes':dict(Counter(get(s,'Name') for y,s,bits in proposals.values()))}
    return chunks,originals,regions,edits,stats


def apply(chunks,originals,regions,edits,stats):
    if not stats['seam_blocks']: raise RuntimeError('No seam produced: refusing restoration-only apply')
    backup=p.BACKUPS/('STALCRAFT Zone-'+datetime.now().strftime('%Y%m%d-%H%M%S')+'-before-terrace-seam')
    shutil.copytree(p.WORLD,backup,ignore=shutil.ignore_patterns('session.lock'))
    for f in p.WORLD.rglob('*'):
        if f.is_file() and f.name!='session.lock':
            assert p.s.digest(f)==p.s.digest(backup/f.relative_to(p.WORLD))
    print('VERIFIED_BACKUP',backup,flush=True)
    stage=Path(tempfile.mkdtemp(prefix='terrace-seam-',dir=p.BACKUPS)).resolve()
    committed=[]
    report=backup.with_name(backup.name+'-report.json')
    journal={'backup':str(backup),'bounds':BOUNDS,'statistics':stats,'edits':edits,'status':'prepared'}
    try:
        changed={(e['pos'][0]//16,e['pos'][2]//16) for e in edits}
        remapped={k:(str(stage/Path(path).name),blob) for k,(path,blob) in originals.items()}
        staged_regions={str(stage/Path(path).name):blob for path,blob in regions.items()}
        p.s.old.rewrite_regions(str(stage),chunks,remapped,staged_regions,changed)
        for path,blob in regions.items():
            staged=stage/Path(path).name
            if not staged.exists(): continue
            data=staged.read_bytes()
            rx,rz=map(int,staged.name.split('.')[1:3])
            for cx in range(rx*32,rx*32+32):
                for cz in range(rz*32,rz*32+32):
                    entry=p.s.old.read_chunk_from_region(data,cx,cz)
                    if (cx,cz) in changed:
                        assert p.s.old.read_nbt(entry[0])[1]==chunks[cx,cz]
                    else: assert entry==p.s.old.read_chunk_from_region(blob,cx,cz)
        report.write_text(json.dumps(journal,indent=2),encoding='utf-8')
        for path,blob in regions.items():
            assert Path(path).read_bytes()==blob,'World changed during staging'
        for staged in stage.glob('*.mca'):
            target=p.WORLD/'region'/staged.name
            digest=p.s.digest(staged)
            os.replace(staged,target); committed.append(target)
            assert p.s.digest(target)==digest
        journal['status']='applied_verified'
        report.write_text(json.dumps(journal,indent=2),encoding='utf-8')
        print('APPLIED_VERIFIED',report,flush=True)
    except BaseException:
        for target in committed:
            shutil.copy2(backup/'region'/target.name,target)
            assert p.s.digest(target)==p.s.digest(backup/'region'/target.name)
        journal['status']='rolled_back'
        report.write_text(json.dumps(journal,indent=2),encoding='utf-8')
        raise
    finally:
        assert stage.parent==p.BACKUPS.resolve() and stage.name.startswith('terrace-seam-')
        shutil.rmtree(stage)


def run(write=False):
    import msvcrt
    with open(p.WORLD/'session.lock','r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            result=prepare()
            print('TERRACE_SEAM_PLAN',result[-1],flush=True)
            if write: apply(*result)
            else: print('DRY_RUN_ONLY')
        finally:
            lock.seek(0); msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
