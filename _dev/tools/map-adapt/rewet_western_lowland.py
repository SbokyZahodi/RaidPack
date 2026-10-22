"""Rewet the western smooth lowland; two static hazards, no anomaly zone.

Offline dry-run by default. --apply holds the world lock, stages and verifies
regions, backs up exact cells/BlockEntities/JSON and atomically replaces files.
The protected character template is never opened for writing.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import math
import os
import shutil
import tempfile
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
ROOT = Path(__file__).resolve().parents[3]
BACKUPS = ROOT / '_dev/backups'
ZONES = ROOT / 'maps/stalwar-1.20.1/zones/project_y_zones.json'
BOUNDS = (-5592, -5514, 2480, 2671)
TOP = {'minecraft:grass_block', 'minecraft:dirt', 'minecraft:coarse_dirt'}
PLANTS = {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern', 'minecraft:large_fern'}
FRAME = 'framedblocks:framed_collapsible_block'
DIRS = ((1, 0), (-1, 0), (0, 1), (0, -1))


def patch(x, z):
    return math.sin(x*.17 + math.sin(z*.095)*1.7) + .75*math.cos(z*.21 + x*.08)


class Marsh:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.rows, self.pools, self.features = {}, set(), Counter()
        self.hazards, self.snags, self.logs = [], [], []

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    @staticmethod
    def allowed(x, z):
        return BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]

    def natural_frame(self, p):
        be = self.view.entities.get(p)
        return (get(self.view.block(p), 'Name') == FRAME and be and
                get(get(get(be, 'camo', {}), 'state', {}), 'Name') in TOP)

    def put(self, p, b, be=None):
        x, y, z = p
        assert self.allowed(x, z) and 62 <= y <= 79, ('Out of bounds', p)
        old = get(self.view.block(p), 'Name')
        assert old in TOP | PLANTS | AIR | {'minecraft:water'} or self.natural_frame(p), ('Protected cell', p, old)
        assert p not in self.view.entities or self.natural_frame(p), ('Protected BE', p)
        if b == self.view.block(p) and be == self.view.entities.get(p):
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = b
        if be is not None:
            self.bes[p] = be
        else:
            self.bes.pop(p, None)

    def in_hazard(self, x, z, margin=0):
        return any(abs(x-h['x']) <= 2+margin and abs(z-h['z']) <= 2+margin for h in self.hazards)

    def survey(self):
        for x in range(BOUNDS[0], BOUNDS[1]+1):
            for z in range(BOUNDS[2], BOUNDS[3]+1):
                y, n = self.view.surface(x, z)
                if not 65 <= y <= 69:
                    continue
                p = x, y, z
                if n not in TOP | {'minecraft:water'} and not self.natural_frame(p):
                    continue
                if any(get(self.view.block((x, h, z)), 'Name') not in AIR | PLANTS
                       for h in range(y+1, y+5)):
                    continue
                self.rows[x, z] = y, n
        assert sum(y == 65 and n == 'minecraft:grass_block' for y, n in self.rows.values()) > 1300, 'Original lowland fingerprint differs'
        # Small local fields on flat muddy ground. No surrounding contamination footprint.
        for kind, tx, tz in [('kissel', -5544, 2612), ('trampoline', -5568, 2547)]:
            candidates = sorted(self.rows, key=lambda p: (p[0]-tx)**2+(p[1]-tz)**2)
            for x, z in candidates:
                if (x-tx)**2+(z-tz)**2 > 144:
                    break
                if all(self.rows.get((x+dx, z+dz)) == (65, 'minecraft:grass_block')
                       for dx in range(-3, 4) for dz in range(-3, 4)):
                    self.hazards.append(dict(type=kind, x=x, y=66, z=z))
                    break
            else:
                raise ValueError('No clear anomaly site')
        assert len(self.hazards) == 2, ('Missing local hazard', self.hazards)
        return self

    def build(self):
        self.survey()
        # The existing water level is Y=65. Expand it through full meadow cells;
        # do not cut smooth bank geometry or create a new outlet into the valley.
        for (x, z), (y, n) in self.rows.items():
            if y != 65 or n not in TOP or self.in_hazard(x, z, 2):
                continue
            center = -5550 + 10*math.sin((z-2500)*.037)
            width = 15 + 5*math.sin(z*.063)
            end = min(1., (z-2480)/12., (2672-z)/10.)
            wet = abs(x-center) < width*end and patch(x, z) > -.35
            existing = any(get(self.view.block((x+dx, 65, z+dz)), 'Name') == 'minecraft:water' for dx, dz in DIRS)
            if not (wet or (existing and patch(x, z) > -.9)):
                continue
            # Boundary cells must be complete cubes, not a collapsible sliver.
            if not all(get(self.view.block((x+dx, 65, z+dz)), 'Name') in TOP | {'minecraft:water'} for dx, dz in DIRS):
                continue
            if get(self.view.block((x, 64, z)), 'Name') not in TOP:
                continue
            self.pools.add((x, z))
        for x, z in sorted(self.pools):
            deep = patch(x+19, z+7) > .6 and all((x+dx, z+dz) in self.pools for dx, dz in DIRS)
            self.put((x, 65, z), state('water', level='0'))
            self.put((x, 64, z), state('water', level='0') if deep else state('mud'))
            if deep:
                self.put((x, 63, z), state('mud'))
            for h in (66, 67):
                if self.name((x, h, z)) in PLANTS:
                    self.put((x, h, z), state('air'))
            self.features['new_water_columns'] += 1
            self.features['two_block_water_columns'] += int(deep)

        # Coherent patches of mud and moss continue across the shaped banks.
        for (x, z), (y, original) in sorted(self.rows.items()):
            if (x, z) in self.pools or y > 68:
                continue
            if original == 'minecraft:water':
                # Dress existing pool beds without changing their water level.
                for h in (64, 63, 62):
                    n = get(self.view.block((x, h, z)), 'Name')
                    if n in TOP:
                        self.put((x, h, z), state('mud'))
                        break
                    if n != 'minecraft:water':
                        break
                continue
            wet = patch(x, z)
            edge = y >= 67
            if edge and wet < .25:
                continue
            near = any(self.name((x+dx, 65, z+dz)) == 'minecraft:water' for dx, dz in DIRS)
            material = 'coarse_dirt' if near else 'moss_block' if wet > .45 else 'mud' if wet < -.15 else 'grass_block'
            if self.in_hazard(x, z):
                material = 'mud' if any(h['type']=='kissel' and abs(x-h['x'])<=2 and abs(z-h['z'])<=2 for h in self.hazards) else 'coarse_dirt'
            b = state(material, **({'snowy':'false'} if material == 'grass_block' else {}))
            p = x, y, z
            if original == FRAME:
                # Preserve offsets, orientation and geometry; change only the camouflage.
                if material == 'mud':
                    b = state('coarse_dirt')
                be = copy.deepcopy(self.view.entities[p])
                be['camo'][1]['state'] = (10, b)
                self.put(p, self.view.block(p), be)
            else:
                self.put(p, b)
            self.features['wet_bank_columns'] += 1
            if original == FRAME or self.in_hazard(x, z, 2):
                continue
            if not all(self.name((x, h, z)) in AIR for h in (y+1, y+2)):
                continue
            # Reeds are clumps along water; fern islands retain open sightlines.
            if near and y == 65 and (x*17+z*11)%7 == 0:
                self.put((x, y, z), state('coarse_dirt'))
                for h in (1, 2):
                    self.put((x, y+h, z), state('sugar_cane', age='0'))
                self.features['reed_clumps'] += 1
            elif (x*13+z*7)%13 == 0 and wet > .1:
                self.put((x, y, z), state('moss_block'))
                self.put((x, y+1, z), state('large_fern', half='lower'))
                self.put((x, y+2, z), state('large_fern', half='upper'))
                self.features['large_ferns'] += 1
            elif (x*7+z*19)%9 == 0:
                self.put((x, y, z), state('moss_block'))
                self.put((x, y+1, z), state('fern'))
                self.features['ferns'] += 1

        allwater = {p for p, (y, n) in self.rows.items() if y == 65 and n == 'minecraft:water'} | self.pools
        for x, z in sorted(allwater):
            if self.in_hazard(x, z, 3) or self.name((x, 66, z)) not in AIR:
                continue
            if patch(x+6, z-9) > .15 and (x*11+z*23)%19 == 0:
                self.put((x, 66, z), state('lily_pad'))
                self.features['lily_pads'] += 1
            elif (x*13+z*17)%23 == 0 and self.name((x, 64, z)) != 'minecraft:water':
                self.put((x, 65, z), state('seagrass'))
                self.features['seagrass'] += 1

        for tx, tz, height in [(-5568,2499,6),(-5539,2508,5),(-5572,2526,7),(-5545,2535,4),
                               (-5560,2557,6),(-5534,2566,7),(-5566,2587,5),(-5547,2595,6),
                               (-5527,2615,7),(-5565,2632,5),(-5540,2643,4),(-5530,2661,6)]:
            self.snag(tx, tz, height)
        for tx, tz, axis in [(-5555,2505,'z'),(-5574,2540,'z'),(-5545,2578,'x'),
                              (-5559,2625,'z'),(-5548,2654,'x')]:
            self.fallen(tx,tz,axis)
        self.validate()
        return self

    def candidates(self, tx, tz, radius=10):
        return sorted((p for p in self.rows if (p[0]-tx)**2+(p[1]-tz)**2 <= radius**2),
                      key=lambda p:(p[0]-tx)**2+(p[1]-tz)**2)

    def snag(self, tx, tz, height):
        for x,z in self.candidates(tx,tz):
            y, original = self.rows[x,z]
            if y>67 or original not in TOP or self.in_hazard(x,z,6) or (x,z) in self.pools:
                continue
            base=y+1
            side=1 if (x+z)%2 else -1
            cells={(x,base+i,z):state('spruce_wood',axis='y') for i in range(height)}
            for i in (1,2):
                cells[x+side*i,base+height-3,z]=state('spruce_wood',axis='x')
            cells[x+side*2,base+height-2,z]=state('spruce_wood',axis='y')
            cells[x,base+height-4,z+1]=state('spruce_wood',axis='z')
            if not all(self.allowed(a,c) and self.name((a,b,c)) in AIR | PLANTS for a,b,c in cells):
                continue
            self.put((x,y,z),state('coarse_dirt'))
            # Clear both halves of any fern occupying the trunk base.
            for h in (base,base+1):
                if self.name((x,h,z)) in PLANTS:
                    self.put((x,h,z),state('air'))
            for p,b in cells.items():
                self.put(p,b)
            for dx,dz,axis in [(1,0,'x'),(-1,0,'x'),(0,-1,'z')]:
                a,c=x+dx,z+dz
                if self.rows.get((a,c))==(y,'minecraft:grass_block') and (a,c) not in self.pools and self.name((a,base,c)) in AIR:
                    self.put((a,y,c),state('coarse_dirt'))
                    self.put((a,base,c),state('spruce_wood',axis=axis))
            self.snags.append((x,base,z,height))
            return
        raise ValueError(('No safe snag position',tx,tz))

    def fallen(self,tx,tz,axis):
        for x,z in self.candidates(tx,tz,12):
            line=[(x+i*(axis=='x'),z+i*(axis=='z')) for i in range(5)]
            if not all(p in self.rows and self.rows[p][1] in TOP and p not in self.pools and not self.in_hazard(*p,5) for p in line):
                continue
            ys={self.rows[p][0] for p in line}
            if len(ys)!=1:continue
            y=ys.pop()
            if y>67 or not all(self.name((a,y+1,c)) in AIR for a,c in line):continue
            for a,c in line:
                self.put((a,y,c),state('coarse_dirt'))
                self.put((a,y+1,c),state('spruce_wood',axis=axis))
            self.logs.append((x,y+1,z,axis))
            return
        raise ValueError(('No supported fallen trunk site',tx,tz))

    def validate(self):
        # Full cubes at the waterline contain all NEW sources. Existing shores
        # remain as authored; no water is raised above its previous level.
        full = TOP | {'minecraft:coarse_dirt','minecraft:moss_block','minecraft:spruce_wood'}
        for x,z in self.pools:
            for dx,dz in DIRS:
                assert self.name((x+dx,65,z+dz)) in full | {'minecraft:water','minecraft:seagrass'}, ('New water outlet',x,z,dx,dz)
            assert self.name((x,64,z)) in {'minecraft:water','minecraft:mud'}, ('No pool bottom',x,z)
        for p,be in self.bes.items():
            old=copy.deepcopy(self.view.entities[p]); new=copy.deepcopy(be)
            old['camo'][1].pop('state');new['camo'][1].pop('state')
            assert old==new, ('Changed bank geometry',p)
        for p,b in self.edits.items():
            n=get(b,'Name')
            x,y,z=p
            if n=='minecraft:sugar_cane' and self.name((x,y-1,z))!='minecraft:sugar_cane':
                assert self.name((x,y-1,z))=='minecraft:coarse_dirt'
                assert any(self.name((x+dx,y-1,z+dz)) in {'minecraft:water','minecraft:seagrass'} for dx,dz in DIRS)
            if n=='minecraft:large_fern':
                half=get(get(b,'Properties'),'half')
                other=(x,y+1 if half=='lower' else y-1,z)
                assert self.name(other)=='minecraft:large_fern', ('Broken fern',p)
        assert len(self.snags)==12 and len(self.logs)==5


def zone_bytes(plan, raw):
    doc=json.loads(raw.decode('utf-8'))
    ids={o['id'] for o in doc['objects']}
    for h in plan.hazards:
        ident='western_marsh_'+h['type']
        assert ident not in ids, 'Already applied: inspect the saved construction journal'
        x,y,z=h['x'],h['y'],h['z']
        doc['objects'].append(dict(kind='region',id=ident,type='anomaly_'+h['type'],
            label=('Болотный Кисель' if h['type']=='kissel' else 'Болотный Батут'),
            dimensionId='minecraft:overworld',shape='box',
            min=dict(x=x-2,y=y-1,z=z-2),max=dict(x=x+2,y=y+2,z=z+2),chunks=[]))
    doc['updatedAt']=datetime.now(timezone.utc).isoformat(timespec='milliseconds').replace('+00:00','Z')
    old=json.loads(raw.decode('utf-8'))
    assert doc['objects'][:-2]==old['objects']
    assert all(not o['type'].startswith('anomaly_zone') for o in doc['objects'][-2:])
    return (json.dumps(doc,ensure_ascii=False,indent=2)+'\n').encode('utf-8')


def world_hashes():
    return {str(p.relative_to(WORLD)):digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name!='session.lock'}


def run(apply=False, *, plan_factory=Marsh, backup_prefix='western-marsh-', update_zones=True):
    import msvcrt
    BACKUPS.mkdir(parents=True,exist_ok=True)
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            if any(json.loads(p.read_text(encoding='utf-8')).get('applied') for p in BACKUPS.glob(backup_prefix+'*/report.json')):
                raise ValueError('Already applied; revise selectively using the journal')
            json_files=[ZONES,WORLD/'project_y_zones.json'] if update_zones else []
            json_originals={p:p.read_bytes() for p in json_files}
            if update_zones:
                assert json.loads(json_originals[ZONES])==json.loads(json_originals[json_files[1]]), 'Canonical/world zones differ'
            plan=plan_factory(WorldView(WORLD)).build()
            updated=zone_bytes(plan,json_originals[ZONES]) if update_zones else None
            journal=[dict(pos=p,before=plan.view.block(p),after=b,
                          before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p))
                     for p,b in sorted(plan.edits.items())]
            geometry={(x//16,z//16) for x,y,z in plan.edits}
            halo={(cx+dx,cz+dz) for cx,cz in geometry for dx in (-1,0,1) for dz in (-1,0,1)}
            for cx,cz in halo-geometry:
                p=cx*16,0,cz*16
                plan.edits[p]=plan.view.block(p)
                if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
            for cx,cz in halo:
                plan.view.root(cx*16,cz*16)
                path=Path(plan.view.originals[cx,cz][0])
                raw=terrain.read_chunk_from_region(plan.view.regions[path],cx,cz)[0]
                assert write_nbt(*read_nbt(raw))==raw, ('NBT round-trip',cx,cz)
            with tempfile.TemporaryDirectory(prefix='western-marsh-stage-',dir=BACKUPS) as folder:
                stage=Path(folder)
                paths,changes=stage_plan(plan,stage)
                for raw in paths:
                    p=stage/Path(raw).name;data=bytearray(p.read_bytes())
                    for cx,cz in changes:
                        if plan.view.originals[cx,cz][0]==raw:
                            i=terrain.chunk_index(cx,cz)
                            data[4096+i*4:4100+i*4]=int(time.time()).to_bytes(4,'big')
                    p.write_bytes(data)
                summary=dict(world=str(WORLD),applied=False,game_tested=False,bounds=list(getattr(plan,'bounds',BOUNDS)),
                    cells=len(journal),geometry_chunks=len(geometry),lighting_halo_chunks=len(halo-geometry),
                    regions=sorted(paths),features=dict(plan.features),snags=plan.snags,fallen_trunks=plan.logs,
                    hazards=plan.hazards,block_entities_added=0,bank_camo_edits=len(plan.bes),
                    polygon=getattr(plan,'polygon',None),zones_updated=update_zones,
                    validation='Exact NBT round-trip; unchanged blocks, metadata, BlockEntities and compressed chunks; new water containment; bank shapes; reed support; paired ferns; flat log support.')
                if not apply:
                    print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
                    return
                hashes=world_hashes()
                backup=BACKUPS/(backup_prefix+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                targets={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths}
                targets.update({p:updated for p in json_files})
                originals={p:(plan.view.regions[p] if str(p) in paths else json_originals[p]) for p in targets}
                backup_names={p:(p.name if p not in json_files else ('canonical-zones.json' if p==ZONES else 'world-zones.json')) for p in targets}
                for p,raw in originals.items():
                    assert p.read_bytes()==raw, ('Concurrent edit',str(p))
                    (backup/backup_names[p]).write_bytes(raw)
                    assert digest(backup/backup_names[p])==hashlib.sha256(raw).hexdigest()
                summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(raw).hexdigest() for p,raw in originals.items()},
                    final_sha256={str(p):hashlib.sha256(raw).hexdigest() for p,raw in targets.items()},
                    backup_files={str(p):name for p,name in backup_names.items()})
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    for p in targets:assert p.read_bytes()==originals[p]
                    for p,raw in targets.items():
                        fd,name=tempfile.mkstemp(prefix='.western-marsh-',suffix='.tmp',dir=p.parent)
                        try:
                            with os.fdopen(fd,'wb') as stream:
                                stream.write(raw);stream.flush();os.fsync(stream.fileno())
                            assert Path(name).read_bytes()==raw
                            os.replace(name,p);replaced.append(p)
                        finally:
                            if Path(name).exists():Path(name).unlink()
                    for p,raw in targets.items():assert p.read_bytes()==raw
                    for raw in paths:
                        data=Path(raw).read_bytes()
                        for key,allowed in changes.items():
                            if plan.view.originals[key][0]==raw:
                                saved=read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1]
                                verify_changed(plan.view.roots[key],saved,key,allowed,plan.edits,plan.bes)
                    final=world_hashes()
                    changed={str(Path(raw).relative_to(WORLD)) for raw in paths}
                    if update_zones:changed.add('project_y_zones.json')
                    assert hashes.keys()==final.keys()
                    assert all(final[k]==v for k,v in hashes.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(final)-len(changed))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup/backup_names[p],p)
                        assert p.read_bytes()==originals[p]
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
