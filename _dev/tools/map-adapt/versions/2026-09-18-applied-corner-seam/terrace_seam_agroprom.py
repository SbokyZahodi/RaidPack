"""Journal-guarded whole-Agroprom terrace seams, dry-run by default.

Only natural one-block steps receive standard slope / solid corner / inner
corner pieces. Prior experiment edits are reverted only with matching current
state and camouflage. All work is staged before backup and atomic region swaps.
The archived algorithms and user-built example are never modified.
"""
import argparse
import copy
import json
import math
import os
import shutil
import tempfile
from collections import Counter, defaultdict
from datetime import datetime
from pathlib import Path

import audit_agroprom as audit
import smooth_connected_infill as infill
import smooth_patch as p
import terrace_seam_trial as trial
from nbtlib import get, get_list, set_value


def solid_shape(bits):
    result=p.s.shape(bits)
    if result is None: return None
    name,facing=result
    state=p.s.old.palette_entry('framedblocks:'+name,facing,'bottom')
    get(state,'Properties').update(yslope=(8,'true'),waterlogged=(8,'false'))
    return state


class ChunkEditor:
    """Cache each section once; avoid unpacking 4096 entries for every edit."""
    def __init__(self,root):
        self.root=root
        self.sections={}
        self.entities={tuple(get(b,k) for k in ('x','y','z')):b
                       for b in get_list(root,'block_entities')}
        assert len(self.entities)==len(get_list(root,'block_entities'))
        self.changed=False
        self.positions=set()

    def section(self,y):
        sy=y//16
        if sy not in self.sections:
            sec=next(s for s in get_list(self.root,'sections') if infill.section_y(s)==sy)
            bs=get(sec,'block_states'); pal=get_list(bs,'palette'); raw=get(bs,'data')
            ids=p.s.old.unpack(raw,p.s.old.bits_for(len(pal))) if raw is not None else [0]*4096
            self.sections[sy]=(bs,pal,ids)
        return self.sections[sy]

    def state(self,pos):
        x,y,z=pos; bs,pal,ids=self.section(y)
        return pal[ids[(y&15)*256+(z&15)*16+(x&15)]]

    def put(self,pos,state,entity):
        x,y,z=pos; bs,pal,ids=self.section(y)
        if state not in pal: pal.append(copy.deepcopy(state))
        ids[(y&15)*256+(z&15)*16+(x&15)]=pal.index(state)
        self.entities.pop(pos,None)
        if entity is not None: self.entities[pos]=copy.deepcopy(entity)
        self.changed=True
        self.positions.add(pos)

    def finish(self):
        if not self.changed: return
        for bs,pal,ids in self.sections.values():
            set_value(bs,'data',12,p.s.old.pack(ids,p.s.old.bits_for(len(pal))))
        set_value(self.root,'block_entities',9,(10,list(self.entities.values())))
        # Heightmaps are rebuildable metadata. Removing them avoids carrying
        # old terrain heights or approximating canopy / fluid predicates.
        self.root.pop('Heightmaps',None)
        set_value(self.root,'isLightOn',1,0)
        for sec in get_list(self.root,'sections'):
            sec.pop('BlockLight',None); sec.pop('SkyLight',None)


def load_history():
    for report in p.BACKUPS.glob('*-before-agroprom-terrace-seam-report.json'):
        if json.loads(report.read_text(encoding='utf-8')).get('status')=='applied_verified':
            raise RuntimeError('Whole-raid seam already applied; do not replay the old history: '+str(report))
    paths=[p.BACKUPS/'STALCRAFT Zone-20260917-100920-before-agroprom-control-sector-report.json']
    batches=sorted(p.BACKUPS.glob('STALCRAFT Zone-20260917-132705-before-full-zone-smooth-batch-*.json'))
    if len(batches)!=360: raise RuntimeError('Incomplete batch history')
    paths+=batches
    paths += [p.BACKUPS/name for name in (
        'STALCRAFT Zone-20260917-152431-before-connected-infill-report.json',
        'STALCRAFT Zone-20260917-154844-before-exact-seam-repair-report.json',
        'STALCRAFT Zone-20260918-095538-before-terrace-seam-report.json')]
    history={}
    for path in paths:
        doc=json.loads(path.read_text(encoding='utf-8'))
        if doc.get('status') not in (None,'applied_verified'):
            raise RuntimeError('History is not applied: '+str(path))
        for e in doc['edits']:
            pos=tuple(e['pos'])
            if pos not in history:
                bes=e.get('before_entities',[])
                if len(bes)>1: raise RuntimeError('Multiple prior entities')
                history[pos]={'before':trial.from_json(e['before']),
                              'before_entity':trial.from_json(bes[0]) if bes else None}
            history[pos].update(after=trial.from_json(e['after']),
                                entity=trial.from_json(e['entity']) if e.get('entity') else None)
    return history


def blocked_columns(world,polygon,zones):
    a,b=min(x for x,z in polygon)-4,max(x for x,z in polygon)+4
    c,d=min(z for x,z in polygon)-4,max(z for x,z in polygon)+4
    excluded=[r for r in zones if get(r,'id')!='raid_boundary']
    blocked=set()
    for x in range(a,b+1):
        for z in range(c,d+1):
            if not audit.inside(x+.5,z+.5,polygon) or any(audit.in_region(x+.5,z+.5,r) for r in excluded):
                blocked.add((x,z))
    # Preserve the user's reference sample plus a two-block margin.
    blocked.update((x,z) for x in range(-5292,-5257) for z in range(2678,2708))
    for path in (world/'entities').glob('*.mca'):
        rx,rz=map(int,path.name.split('.')[1:3])
        if rx*512>b or (rx+1)*512<=a or rz*512>d or (rz+1)*512<=c: continue
        blob=path.read_bytes()
        for cx in range(rx*32,rx*32+32):
            for cz in range(rz*32,rz*32+32):
                entry=p.s.old.read_chunk_from_region(blob,cx,cz)
                if entry is None: continue
                root=p.s.old.read_nbt(entry[0])[1]
                for entity in get_list(root,'Entities'):
                    pos=get_list(entity,'Pos')
                    if len(pos)!=3: continue
                    x,z=math.floor(pos[0]),math.floor(pos[2])
                    blocked.update((x+dx,z+dz) for dx in (-1,0,1) for dz in (-1,0,1))
    return blocked,(a,b,c,d)


def by_region(items):
    grouped=defaultdict(dict)
    for pos,value in items.items(): grouped[pos[0]//512,pos[2]//512][pos]=value
    return grouped


def read_editors(blob,positions):
    editors={}; originals={}
    for cx,cz in sorted({(x//16,z//16) for x,y,z in positions}):
        entry=p.s.old.read_chunk_from_region(blob,cx,cz)
        if entry is None: raise RuntimeError('Missing target chunk')
        editors[cx,cz]=ChunkEditor(p.s.old.read_nbt(entry[0])[1])
        originals[cx,cz]=entry[1]
    return editors,originals


def write_verified(path,blob,editors,originals):
    changed={q for q,e in editors.items() if e.changed}
    if not changed: return
    for e in editors.values(): e.finish()
    chunks={q:e.root for q,e in editors.items()}
    p.s.old.rewrite_regions(str(path.parent),chunks,
                           {q:(str(path),data) for q,data in originals.items()},
                           {str(path):blob},changed)
    after=path.read_bytes()
    rx,rz=map(int,path.name.split('.')[1:3])
    for cx in range(rx*32,rx*32+32):
        for cz in range(rz*32,rz*32+32):
            q=cx,cz; entry=p.s.old.read_chunk_from_region(after,*q)
            if q in changed:
                assert p.s.old.read_nbt(entry[0])[1]==chunks[q]
                before=p.s.old.read_nbt(p.s.old.read_chunk_from_region(blob,*q)[0])[1]
                verify_only_allowed(before,chunks[q],q,editors[q].positions)
            else: assert entry==p.s.old.read_chunk_from_region(blob,*q)


def verify_only_allowed(before,after,chunk,allowed):
    """Block-level preservation, in addition to whole-chunk NBT round-trips."""
    ignored={'sections','block_entities','Heightmaps','isLightOn'}
    assert {k:v for k,v in before.items() if k not in ignored}=={
        k:v for k,v in after.items() if k not in ignored}
    bs={infill.section_y(s):s for s in get_list(before,'sections')}
    ats={infill.section_y(s):s for s in get_list(after,'sections')}
    assert bs.keys()==ats.keys()
    for sy,section in bs.items():
        other=ats[sy]
        skip={'block_states','BlockLight','SkyLight'}
        assert {k:v for k,v in section.items() if k not in skip}=={
            k:v for k,v in other.items() if k not in skip}
        original=get(section,'block_states'); final=get(other,'block_states')
        if original==final: continue
        assert original and final
        pal=get_list(original,'palette'); npal=get_list(final,'palette')
        raw=get(original,'data'); nraw=get(final,'data')
        ids=p.s.old.unpack(raw,p.s.old.bits_for(len(pal))) if raw is not None else [0]*4096
        nids=p.s.old.unpack(nraw,p.s.old.bits_for(len(npal))) if nraw is not None else [0]*4096
        for i in range(4096):
            if pal[ids[i]]!=npal[nids[i]]:
                pos=chunk[0]*16+(i&15),sy*16+(i>>8),chunk[1]*16+((i>>4)&15)
                assert pos in allowed,('Unexpected block change',pos)
    def untouched_entities(root):
        return {tuple(get(b,k) for k in ('x','y','z')):b for b in get_list(root,'block_entities')
                if tuple(get(b,k) for k in ('x','y','z')) not in allowed}
    assert untouched_entities(before)==untouched_entities(after)


def journal_edit(pos,before,before_entity,after,entity):
    return {'pos':pos,'before':copy.deepcopy(before),
            'before_entities':[copy.deepcopy(before_entity)] if before_entity else [],
            'after':copy.deepcopy(after),'entity':copy.deepcopy(entity)}


def stage_plan(world,stage):
    polygon,zones=audit.regions()
    blocked,bounds=blocked_columns(world,polygon,zones)
    history=load_history()
    groups=by_region(history)
    conflicts=set()
    stats=Counter()
    # All conflicts are found before any restoration, including at region edges.
    for (rx,rz),entries in sorted(groups.items()):
        blob=(world/'region'/f'r.{rx}.{rz}.mca').read_bytes()
        editors,_=read_editors(blob,entries)
        for pos,e in entries.items():
            editor=editors[pos[0]//16,pos[2]//16]
            be=editor.entities.get(pos)
            if trial.canonical(editor.state(pos))!=trial.canonical(e['after']) or \
                    not trial.known_entity([be] if be else [],e['entity']):
                conflicts.add((pos[0],pos[2]))
        for editor in editors.values():
            for pos in editor.entities:
                if pos not in history: blocked.add((pos[0],pos[2]))
        print('AUDIT_HISTORY_REGION',rx,rz,'conflicts',len(conflicts),flush=True)
    blocked.update((x+dx,z+dz) for x,z in conflicts for dx in (-1,0,1) for dz in (-1,0,1))
    stats['conflicted_columns']=len(conflicts)
    stats['blocked_columns']=len(blocked)
    # Minimal staging world, used only by the offline surface reader.
    (stage/'region').mkdir(); (stage/'data').mkdir()
    for name in ('project_y_regions.dat',): shutil.copy2(world/'data'/name,stage/'data'/name)
    shutil.copy2(world/'project_y_zones.json',stage/'project_y_zones.json')
    if (world/'entities').exists(): shutil.copytree(world/'entities',stage/'entities')
    a,b,c,d=bounds
    for rx in range(a//512,b//512+1):
        for rz in range(c//512,d//512+1):
            name=f'r.{rx}.{rz}.mca'
            shutil.copy2(world/'region'/name,stage/'region'/name)
    journal=[]
    for (rx,rz),entries in sorted(groups.items()):
        path=stage/'region'/f'r.{rx}.{rz}.mca'
        if not path.exists(): continue
        blob=path.read_bytes(); editors,originals=read_editors(blob,entries)
        for pos,e in entries.items():
            if (pos[0],pos[2]) in blocked:
                stats['protected_history_positions']+=1; continue
            editor=editors[pos[0]//16,pos[2]//16]
            before=editor.state(pos); be=editor.entities.get(pos)
            if before==e['before'] and be==e['before_entity']: continue
            journal.append(journal_edit(pos,before,be,e['before'],e['before_entity']))
            editor.put(pos,e['before'],e['before_entity'])
            stats['restored_positions']+=1
        write_verified(path,blob,editors,originals)
        print('STAGED_RESTORE_REGION',rx,rz,stats['restored_positions'],flush=True)
    p.WORLD=stage
    try: cells,_,surface_stats=infill.read_surface()
    finally: p.WORLD=world
    surfaces={q:c['y'] for q,c in cells.items() if c['editable']}
    proposals={}
    for (x,z),y in sorted(surfaces.items()):
        if (x,z) in blocked: continue
        neighbors={(dx,dz):surfaces[x+dx,z+dz] for dx in (-1,0,1) for dz in (-1,0,1)
                   if (x+dx,z+dz) in surfaces}
        bits=trial.corner_mask(neighbors)
        if bits is None:
            stats['flat_steep_or_incomplete_neighborhood']+=1; continue
        state=solid_shape(bits)
        if state is None:
            stats['full_or_saddle_mask']+=1; continue
        proposals[x,y+1,z]=(state,bits)
    for (x,y,z),(state,bits) in proposals.items():
        for dx,dz,ours,theirs in ((1,0,(1,2),(0,3)),(0,1,(3,2),(0,1))):
            q=x+dx,z+dz
            ny=surfaces.get(q)
            other=proposals.get((q[0],ny+1,q[1])) if ny is not None else None
            if other is not None:
                assert [y+bits[i] for i in ours]==[ny+1+other[1][i] for i in theirs]
                stats['matching_seam_edges']+=1
            elif ny is None or [y+bits[i] for i in ours]!=[ny+1]*2:
                stats['untouched_boundary_terminations']+=1
    stats['seam_blocks']=len(proposals)
    if not proposals: raise RuntimeError('No seam blocks: refusing restoration-only result')
    for (rx,rz),entries in sorted(by_region(proposals).items()):
        path=stage/'region'/f'r.{rx}.{rz}.mca'
        blob=path.read_bytes(); editors,originals=read_editors(blob,entries)
        for pos,(state,bits) in entries.items():
            editor=editors[pos[0]//16,pos[2]//16]
            before=editor.state(pos)
            assert p.s.old.name(before) in p.s.old.AIR and pos not in editor.entities
            material=editor.state((pos[0],pos[1]-1,pos[2]))
            assert get(material,'Name') in p.s.NATURAL
            be=p.s.old.framed_be(*pos,get(material,'Name'))
            set_value(get(be,'camo'),'state',10,copy.deepcopy(material))
            journal.append(journal_edit(pos,before,None,state,be))
            editor.put(pos,state,be)
            stats[get(state,'Name')]+=1
        write_verified(path,blob,editors,originals)
        print('STAGED_SEAM_REGION',rx,rz,'blocks',len(entries),flush=True)
    # Check the final state for every journal position (some were restored then filled).
    expected={tuple(e['pos']):e for e in journal}
    for (rx,rz),entries in sorted(by_region(expected).items()):
        blob=(stage/'region'/f'r.{rx}.{rz}.mca').read_bytes()
        editors,_=read_editors(blob,entries)
        for pos,e in entries.items():
            editor=editors[pos[0]//16,pos[2]//16]
            assert editor.state(pos)==e['after'] and editor.entities.get(pos)==e['entity']
            assert (pos[0],pos[2]) not in blocked
    stats['verified_final_positions']=len(expected)
    return journal,dict(stats)


def snapshot_hashes(world):
    return {str(f.relative_to(world)):p.s.digest(f) for f in world.rglob('*')
            if f.is_file() and f.name!='session.lock'}


def commit(world,stage,journal,stats,hashes):
    if snapshot_hashes(world)!=hashes: raise RuntimeError('World changed while staging')
    backup=p.BACKUPS/('STALCRAFT Zone-'+datetime.now().strftime('%Y%m%d-%H%M%S')+'-before-agroprom-terrace-seam')
    shutil.copytree(world,backup,ignore=shutil.ignore_patterns('session.lock'))
    if snapshot_hashes(backup)!=hashes: raise RuntimeError('Backup verification failed')
    print('VERIFIED_BACKUP',backup,len(hashes),flush=True)
    report=backup.with_name(backup.name+'-report.json')
    doc={'backup':str(backup),'status':'prepared','statistics':stats,'edits':journal}
    report.write_text(json.dumps(doc,separators=(',',':')),encoding='utf-8')
    committed=[]
    try:
        if snapshot_hashes(world)!=hashes: raise RuntimeError('World changed before commit')
        for f in sorted((stage/'region').glob('*.mca')):
            target=world/'region'/f.name
            wanted=p.s.digest(f)
            if wanted==p.s.digest(target): continue
            os.replace(f,target); committed.append(target)
            assert p.s.digest(target)==wanted
        after=snapshot_hashes(world)
        changed={str(t.relative_to(world)) for t in committed}
        assert set(after)==set(hashes)
        assert all(after[k]==v for k,v in hashes.items() if k not in changed)
        doc['status']='applied_verified'
        doc['changed_files']=sorted(changed)
        doc['unchanged_files']=len(hashes)-len(changed)
        report.write_text(json.dumps(doc,separators=(',',':')),encoding='utf-8')
        print('APPLIED_VERIFIED',report,'regions',len(changed),'unchanged',doc['unchanged_files'],flush=True)
    except BaseException:
        for target in committed:
            shutil.copy2(backup/target.relative_to(world),target)
            assert p.s.digest(target)==hashes[str(target.relative_to(world))]
        doc['status']='rolled_back'
        report.write_text(json.dumps(doc,separators=(',',':')),encoding='utf-8')
        raise


def run(apply=False):
    import msvcrt
    world=p.WORLD
    with open(world/'session.lock','r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        stage=Path(tempfile.mkdtemp(prefix='agroprom-seam-stage-',dir=p.BACKUPS)).resolve()
        try:
            hashes=snapshot_hashes(world)
            journal,stats=stage_plan(world,stage)
            print('WHOLE_RAID_PLAN',json.dumps(stats),flush=True)
            if snapshot_hashes(world)!=hashes: raise RuntimeError('World changed during plan')
            if apply: commit(world,stage,journal,stats,hashes)
            else: print('DRY_RUN_ONLY',flush=True)
        finally:
            p.WORLD=world
            assert stage.parent==p.BACKUPS.resolve() and stage.name.startswith('agroprom-seam-stage-')
            shutil.rmtree(stage)
            lock.seek(0); msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
