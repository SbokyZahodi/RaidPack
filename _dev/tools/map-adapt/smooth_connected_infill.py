"""Polygon-wide, masked, shared-vertex terrain infill. No excavation or tile rejection.

Only empty blocks immediately above exposed natural terrain may be written.
Existing framed surfaces, plants, structures, water and gameplay exclusions
are fixed boundaries. One-layer cliffs and incompatible fixed corners remain
explicitly unmodified. World writes are staged, verified and backed up first.
"""
import argparse
import copy
import json
import os
import shutil
import tempfile
from collections import Counter, defaultdict, deque
from datetime import datetime
from pathlib import Path

import audit_agroprom as audit
import smooth_patch as p
import smooth_profile as profile
from nbtlib import get, get_list, set_value

CORNERS=p.CORNERS
INCIDENT=tuple((-dx,-dz,i) for i,(dx,dz) in enumerate(CORNERS))
EDGES = ((1, 0, (3, 2), (0, 1)), (0, 1, (1, 2), (0, 3)),
         (-1, 0, (0, 1), (3, 2)), (0, -1, (0, 3), (1, 2)))
FRAME_NAMES={'framedblocks:'+n for n in ('framed_collapsible_block','framed_slope',
                                        'framed_corner_slope','framed_inner_corner_slope')}


def section_y(sec):
    y=get(sec,'Y')
    return y-256 if y>=128 else y


def read_surface(bounds=None):
    polygon,zones=audit.regions()
    excluded=[r for r in zones if get(r,'id')!='raid_boundary']
    if bounds is None:
        bounds=(min(x for x,z in polygon)-4,max(x for x,z in polygon)+4,
                min(z for x,z in polygon)-4,max(z for x,z in polygon)+4)
    cells={}
    digests={}
    stats=Counter()
    for rx in range(bounds[0]//512,bounds[1]//512+1):
        for rz in range(bounds[2]//512,bounds[3]//512+1):
            path=p.WORLD/'region'/f'r.{rx}.{rz}.mca'
            digests[str(path)]=p.s.digest(path)
            blob=path.read_bytes()
            for cx in range(max(rx*32,bounds[0]//16),min(rx*32+31,bounds[1]//16)+1):
                for cz in range(max(rz*32,bounds[2]//16),min(rz*32+31,bounds[3]//16)+1):
                    entry=p.s.old.read_chunk_from_region(blob,cx,cz)
                    if entry is None: continue
                    root=p.s.old.read_nbt(entry[0])[1]
                    entities={tuple(get(b,k) for k in ('x','y','z')):b for b in get_list(root,'block_entities')}
                    found=set()
                    obstruction={}
                    for sec in sorted(get_list(root,'sections'),key=section_y,reverse=True):
                        sy=section_y(sec)
                        if sy<0 or len(found)==256: break
                        bs=get(sec,'block_states')
                        if not bs: continue
                        pal=get_list(bs,'palette')
                        names=[p.s.old.name(v) for v in pal]
                        if all(n in p.s.old.AIR for n in names): continue
                        raw=get(bs,'data')
                        ids=p.s.old.unpack(raw,p.s.old.bits_for(len(pal))) if raw is not None else [0]*4096
                        for i in range(4095,-1,-1):
                            local=(i&15,(i>>4)&15)
                            if local in found: continue
                            name=names[ids[i]]
                            if name in p.s.old.AIR: continue
                            x,z=cx*16+local[0],cz*16+local[1]
                            if not (bounds[0]<=x<=bounds[1] and bounds[2]<=z<=bounds[3]):
                                found.add(local)
                                continue
                            y=sy*16+(i>>8)
                            state=pal[ids[i]]
                            be=entities.get((x,y,z))
                            camo=get(get(be,'camo',{}) if be else {},'state',{})
                            framed=name in FRAME_NAMES and get(camo,'Name') in p.s.NATURAL
                            if name not in p.s.NATURAL and not framed:
                                if not name.endswith('_leaves'):
                                    obstruction[local]=y
                                continue
                            found.add(local)
                            if framed:
                                try: heights=profile.decode(state,be,y)
                                except ValueError: heights=[16*(y+1)]*4
                            else:
                                heights=[16*(y+1)]*4
                            in_raid=audit.inside(x+.5,z+.5,polygon)
                            protected=any(audit.in_region(x+.5,z+.5,r) for r in excluded) if in_raid else True
                            # Even leaves immediately above the surface prevent adding
                            # there: obtain the actual next two block states separately.
                            clear=True
                            for yy in (y+1,y+2):
                                above=next((t for t in get_list(root,'sections') if section_y(t)==yy//16),None)
                                if above is None: continue
                                abs_=get(above,'block_states')
                                if not abs_: continue
                                ap=get_list(abs_,'palette'); ar=get(abs_,'data')
                                index=(yy&15)*256+local[1]*16+local[0]
                                if ar is None: ai=0
                                else:
                                    bits=p.s.old.bits_for(len(ap)); per=64//bits
                                    ai=((ar[index//per]&((1<<64)-1))>>((index%per)*bits))&((1<<bits)-1)
                                if p.s.old.name(ap[ai]) not in p.s.old.AIR: clear=False
                            has_other_be=any(bx==x and bz==z and (bx,by,bz)!=(x,y,z)
                                             for bx,by,bz in entities)
                            editable=in_raid and not protected and not framed and not be and clear and \
                                     local not in obstruction and not has_other_be
                            cells[x,z]={'y':y,'heights':heights,'camo':copy.deepcopy(camo if framed else state),
                                        'editable':editable,'in_raid':in_raid}
                            if in_raid:
                                stats['terrain_columns']+=1
                                stats['existing_framed' if framed else 'natural']+=1
                                stats['eligible' if editable else 'fixed']+=1
            print('SURFACE_REGION',rx,rz,dict(stats),flush=True)
    # Static/dynamic entity columns are excluded as well; do not raise their floor.
    for rx in range(bounds[0]//512,bounds[1]//512+1):
        for rz in range(bounds[2]//512,bounds[3]//512+1):
            path=p.WORLD/'entities'/f'r.{rx}.{rz}.mca'
            if not path.is_file(): continue
            digests[str(path)]=p.s.digest(path)
            blob=path.read_bytes()
            for cx in range(rx*32,rx*32+32):
                for cz in range(rz*32,rz*32+32):
                    entry=p.s.old.read_chunk_from_region(blob,cx,cz)
                    if entry is None: continue
                    root=p.s.old.read_nbt(entry[0])[1]
                    for e in get_list(root,'Entities'):
                        pos=get_list(e,'Pos')
                        if len(pos)!=3: continue
                        import math
                        ex,ez=math.floor(pos[0]),math.floor(pos[2])
                        for dx in (-1,0,1):
                            for dz in (-1,0,1):
                                cell=cells.get((ex+dx,ez+dz))
                                if cell and cell['editable']:
                                    cell['editable']=False
                                    stats['entity_protected']+=1
    return cells,digests,stats


def fit_vertex(layers, heights, editable):
    """Fit the four incident corners in NW, SW, SE, NE order."""
    fitted = list(heights)
    remaining = set(range(4))
    while remaining:
        start = remaining.pop()
        group = [start]
        for i in group:
            for j in ((i - 1) % 4, (i + 1) % 4):
                if j in remaining and abs(layers[i] - layers[j]) <= 1:
                    remaining.remove(j)
                    group.append(j)

        # A fixed surface at the same ground level anchors that part of the
        # join. Never open a new gap where two different fixed profiles meet.
        fixed = {}
        for i in group:
            if not editable[i]:
                fixed.setdefault(layers[i], set()).add(heights[i])
        if any(len(values) > 1 for values in fixed.values()):
            continue
        limits = {}
        for i in group:
            base = 16 * layers[i]
            if not editable[i]:
                limits[i] = heights[i], heights[i]
            elif layers[i] in fixed:
                anchor = next(iter(fixed[layers[i]]))
                anchor = max(base, min(base + 16, anchor))
                limits[i] = anchor, anchor
            else:
                limits[i] = base, base + 16

        low = max(lo for lo, _ in limits.values())
        high = min(hi for _, hi in limits.values())
        if low <= high:
            preferred = round(sum(heights[i] for i in group) / len(group))
            target = max(low, min(high, preferred))
        else:
            # At a diagonal rise the interval can be empty even though
            # each shared edge rises just one block. Split the unavoidable
            # step between the layers instead of dropping an entire cell.
            target = (low + high) // 2
        for i, (lo, hi) in limits.items():
            fitted[i] = max(lo, min(hi, target))
    return fitted


def reconcile_joins(cells, planned, repair=False):
    """Close manufactured steps and fit the nearby one-block transitions."""
    vertices = set()
    patch = set()
    anchors = (q for q, cell in cells.items() if cell.get('existing_infill')) if repair else cells
    for x, z in anchors:
        q = x, z
        cell = cells[q]
        for dx, dz, ours, theirs in (EDGES if repair else EDGES[:2]):
            n = x + dx, z + dz
            neighbor = cells.get(n)
            if neighbor is None or not (cell['editable'] or neighbor['editable']):
                continue
            step = abs(cell['y'] - neighbor['y'])
            if step == 1 and not repair and cell['editable'] and neighbor['editable']:
                vertices.update((x + CORNERS[i][0], z + CORNERS[i][1]) for i in ours)
            if step == 0 and (repair or q in planned or n in planned):
                a = planned.get(q, cell['heights'])
                b = planned.get(n, neighbor['heights'])
                if any(a[i] != b[j] for i, j in zip(ours, theirs)):
                    patch.update((q, n))

    # Include the neighboring transition so removing a notch does not push
    # a full-block triangular face to the next tread of the same slope.
    for x, z in patch:
        for dx, dz in ((0, 0), (1, 0), (0, 1), (-1, 0), (0, -1)):
            q = x + dx, z + dz
            cell = cells.get(q)
            if cell and cell['editable'] and abs(cell['y'] - cells[x, z]['y']) <= 1:
                vertices.update((q[0] + ox, q[1] + oz) for ox, oz in CORNERS)

    result = {}
    for x, z in sorted(vertices):
        positions = [(x - dx, z - dz) for dx, dz in CORNERS]
        if any(q not in cells for q in positions):
            continue
        layers = [cells[q]['y'] + 1 for q in positions]
        heights = [planned.get(q, cells[q]['heights'])[i] for i, q in enumerate(positions)]
        fitted = fit_vertex(layers, heights, [cells[q]['editable'] for q in positions])
        for i, q in enumerate(positions):
            if fitted[i] != heights[i]:
                if q not in result:
                    result[q] = list(planned.get(q, cells[q]['heights']))
                result[q][i] = fitted[i]
    return result


def plan(cells):
    """Add a half-block runout and fit shared corners at changes of layer."""
    floor={}
    for (x,z),cell in cells.items():
        for (dx,dz),h in zip(CORNERS,cell['heights']):
            v=x+dx,z+dz
            floor[v]=max(h,floor.get(v,h))
    target=dict(floor)
    del floor
    # Two grid steps suffice for a one-block stair with a 1:2 ramp.
    for _ in range(2):
        target={q:max(h,*(target.get((q[0]+dx,q[1]+dz),h)-8
                         for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)))) for q,h in target.items()}
    active=set()
    stats=Counter()
    for q,cell in cells.items():
        if not cell['editable']: continue
        base=16*(cell['y']+1)
        hs=[target[q[0]+dx,q[1]+dz] for dx,dz in CORNERS]
        if max(hs)==base: stats['already_flat']+=1
        elif min(hs)<base or max(hs)>base+16: stats['too_steep_for_infill']+=1
        else: active.add(q)

    def heights(q):
        hs=[]
        for dx,dz in CORNERS:
            vx,vz=q[0]+dx,q[1]+dz
            fixed=[]; lower=[]; upper=[]
            for ox,oz,i in INCIDENT:
                c=(vx+ox,vz+oz)
                if c not in cells: return None
                if c not in active:
                    fixed.append(cells[c]['heights'][i])
                else:
                    lower.append(16*(cells[c]['y']+1))
                    upper.append(16*(cells[c]['y']+2))
            low,high=max(lower),min(upper)
            if low>high: return None
            # An unchanged vanilla step has two distinct heights at one vertex.
            # It cannot be a single continuous anchor. Preserve a vertical edge
            # there instead of propagating a rejection along the whole slope.
            requested=max(fixed) if fixed else target[vx,vz]
            hs.append(max(low,min(high,requested)))
        base=16*(cells[q]['y']+1)
        return hs if min(hs)>=base and max(hs)<=base+16 and max(hs)>base else None

    queue=deque(sorted(active))
    while queue:
        q=queue.popleft()
        if q not in active or heights(q) is not None: continue
        active.remove(q)
        stats['fixed_edge_or_no_fill']+=1
        for dx in (-1,0,1):
            for dz in (-1,0,1):
                n=q[0]+dx,q[1]+dz
                if n in active: queue.append(n)
    result={q:heights(q) for q in sorted(active)}
    assert all(h is not None for h in result.values())
    for q, hs in reconcile_joins(cells, result).items():
        if max(hs) == 16 * (cells[q]['y'] + 1):
            result.pop(q, None)
        else:
            result[q] = hs

    # Some genuine one-block or protected steps cannot share both endpoints.
    edges=0
    for (x,z),hs in result.items():
        base = 16 * (cells[x,z]['y'] + 1)
        assert base <= min(hs) <= max(hs) <= base + 16
        for dx,dz,ours,theirs in EDGES:
            q=x+dx,z+dz
            if q not in cells:
                continue
            other=result.get(q,cells[q]['heights'])
            if [hs[i] for i in ours]!=[other[i] for i in theirs]:
                key = 'remaining_layer_step_edges' if q in result else 'fixed_boundary_step_edges'
                stats[key] += 1
            edges+=1
    stats['planned_columns']=len(result)
    stats['checked_directed_edges']=edges
    stats['screenshot_area_columns']=sum(-5470<=x<=-5410 and 2460<=z<=2550 for x,z in result)
    return result,stats


def apply_plan(cells,planned,digests,stats,label='connected-infill'):
    if label not in ('connected-infill', 'exact-seam-repair'):
        raise ValueError('Unsupported backup label')
    stamp=datetime.now().strftime('%Y%m%d-%H%M%S')
    backup=p.BACKUPS/('STALCRAFT Zone-'+stamp+'-before-'+label)
    for path,digest in digests.items():
        if p.s.digest(path)!=digest: raise RuntimeError('World changed after survey')
    shutil.copytree(p.WORLD,backup,ignore=shutil.ignore_patterns('session.lock'))
    files=[f for f in p.WORLD.rglob('*') if f.is_file() and f.name!='session.lock']
    for f in files:
        if p.s.digest(f)!=p.s.digest(backup/f.relative_to(p.WORLD)):
            raise RuntimeError('Backup verification failed')
    print('VERIFIED_BACKUP',str(backup),len(files),flush=True)
    stage=Path(tempfile.mkdtemp(prefix='connected-infill-',dir=p.BACKUPS)).resolve()
    report=p.BACKUPS/(backup.name+'-report.json')
    journal={'backup':str(backup),'status':'preparing','statistics':dict(stats),'edits':[]}
    by_region=defaultdict(list)
    for q in planned: by_region[q[0]//512,q[1]//512].append(q)
    committed=[]
    try:
        for (rx,rz),columns in sorted(by_region.items()):
            source=p.WORLD/'region'/f'r.{rx}.{rz}.mca'
            original=source.read_bytes()
            chunks={}; originals={}; changed=set()
            destination=stage/source.name
            for cx,cz in sorted({(x//16,z//16) for x,z in columns}):
                entry=p.s.old.read_chunk_from_region(original,cx,cz)
                if entry is None: raise RuntimeError('Missing chunk')
                chunks[cx,cz]=p.s.old.read_nbt(entry[0])[1]
                originals[cx,cz]=(str(destination),entry[1])
            sections={}
            for x,z in columns:
                cell=cells[x,z]; y=cell['y']+1; hs=planned[x,z]
                root=chunks[x//16,z//16]
                key=(x//16,z//16,y//16)
                if key not in sections:
                    sec=next(t for t in get_list(root,'sections') if section_y(t)==y//16)
                    bs=get(sec,'block_states'); pal=get_list(bs,'palette'); raw=get(bs,'data')
                    ids=p.s.old.unpack(raw,p.s.old.bits_for(len(pal))) if raw is not None else [0]*4096
                    sections[key]=(bs,pal,ids)
                bs,pal,ids=sections[key]
                index=(y&15)*256+(z&15)*16+(x&15)
                before=pal[ids[index]]
                if p.s.old.name(before) not in p.s.old.AIR: raise RuntimeError('Infill is not empty')
                if any(tuple(get(b,k) for k in ('x','y','z'))==(x,y,z) for b in get_list(root,'block_entities')):
                    raise RuntimeError('Infill has a block entity')
                if min(hs)==max(hs)==16*(y+1):
                    state=copy.deepcopy(cell['camo']); entity=None
                else:
                    state,entity=p.deform((x,y,z),cell['camo'],hs)
                    assert profile.decode(state,entity,y)==hs
                if state not in pal: pal.append(state)
                ids[index]=pal.index(state)
                if entity:
                    bes=get_list(root,'block_entities')
                    bes.append(entity)
                    set_value(root,'block_entities',9,(10,bes))
                journal['edits'].append({'pos':[x,y,z],'before':copy.deepcopy(before),'after':state,'entity':entity})
                p.heightmaps(root,x,z,y-1,y)
                changed.add((x//16,z//16))
            for bs,pal,ids in sections.values():
                set_value(bs,'data',12,p.s.old.pack(ids,p.s.old.bits_for(len(pal))))
            for key,root in chunks.items():
                set_value(root,'isLightOn',1,0)
                for sec in get_list(root,'sections'):
                    sec.pop('BlockLight',None); sec.pop('SkyLight',None)
            p.s.old.rewrite_regions(str(stage),chunks,originals,{str(destination):original},changed)
            staged=destination.read_bytes()
            for key,root in chunks.items():
                assert p.s.old.read_nbt(p.s.old.read_chunk_from_region(staged,*key)[0])[1]==root
            # Chunks outside the plan must retain their exact original payload.
            for cx in range(rx*32,rx*32+32):
                for cz in range(rz*32,rz*32+32):
                    if (cx,cz) not in changed:
                        assert p.s.old.read_chunk_from_region(original,cx,cz)==p.s.old.read_chunk_from_region(staged,cx,cz)
            print('STAGED_VERIFIED',source.name,'columns',len(columns),'chunks',len(changed),flush=True)
        journal['status']='prepared'
        report.write_text(json.dumps(journal,separators=(',',':')),encoding='utf-8')
        for path,digest in digests.items():
            if p.s.digest(path)!=digest: raise RuntimeError('World changed before commit')
        for staged in sorted(stage.glob('*.mca')):
            target=p.WORLD/'region'/staged.name
            expected=p.s.digest(staged)
            os.replace(staged,target)
            committed.append(target)
            if p.s.digest(target)!=expected: raise RuntimeError('Commit hash mismatch')
        journal['status']='applied_verified'
        report.write_text(json.dumps(journal,separators=(',',':')),encoding='utf-8')
        print('APPLIED_VERIFIED',len(planned),'columns',str(report),flush=True)
    except BaseException:
        for target in committed:
            shutil.copy2(backup/'region'/target.name,target)
            assert p.s.digest(target)==p.s.digest(backup/'region'/target.name)
        journal['status']='rolled_back'
        report.write_text(json.dumps(journal,separators=(',',':')),encoding='utf-8')
        raise
    finally:
        # Only this freshly-created staging folder is removed, never a backup.
        assert stage.parent==p.BACKUPS.resolve() and stage.name.startswith('connected-infill-')
        shutil.rmtree(stage)


def run(apply):
    cells,digests,stats=read_surface()
    planned,planning=plan(cells)
    stats.update(planning)
    print('PLAN',json.dumps(dict(stats)),flush=True)
    for path,digest in digests.items():
        if p.s.digest(path)!=digest: raise RuntimeError('World changed during planning')
    if apply and planned: apply_plan(cells,planned,digests,stats)
    else: print('DRY_RUN_ONLY',flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    args=parser.parse_args()
    import msvcrt
    with open(p.WORLD/'session.lock','r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try: run(args.apply)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)
