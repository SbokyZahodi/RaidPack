"""Author the Kissel swamp in saves/projecty-world. Offline, dry-run unless --apply.

Retains anomaly light blocks, extraction area, road, existing BlockEntities and
the protected template. Writes staged regions under an exclusive session lock.
Backups and the exact journal are intentionally retained for selective rollback.
"""
from __future__ import annotations

import argparse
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
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-5358, -5255, 2388, 2453)
SOIL = {'minecraft:soul_sand', 'minecraft:sand'}


class Swamp:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.tops, self.features, self.pools, self.trees = {}, Counter(), set(), []
        self.part = 'soil'

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    def allowed(self, x, z):
        # Keep a margin along the northern extraction footprint.
        return (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]
                and not (x <= -5318 and z >= 2426))

    def put(self, p, block):
        x, y, z = p
        if not self.allowed(x, z) or not 65 <= y <= 79:
            raise ValueError(('Outside authored area', p))
        old = get(self.view.block(p), 'Name')
        if old not in SOIL | AIR or p in self.view.entities:
            raise ValueError(('Protected original cell', p, old))
        if block != self.view.block(p):
            self.edits[p] = block
        else:
            self.edits.pop(p, None)

    @staticmethod
    def patch(x, z):
        return math.sin(x * .19 + math.sin(z * .11)) + .7 * math.cos(z * .27 + x * .08)

    def build(self):
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not self.allowed(x, z):
                    continue
                for y in range(70, 66, -1):
                    n = get(self.view.block((x, y, z)), 'Name')
                    if n not in AIR | {'minecraft:light', 'minecraft:grass', 'minecraft:fern'}:
                        if n in SOIL:
                            self.tops[x, z] = y
                        break
        if sum(y == 68 for y in self.tops.values()) < 1500:
            raise ValueError('Original swamp fingerprint differs; do not apply twice')
        # Low water stays one block below the former flat bed. High original
        # islands remain dry; the water cannot escape through the intact rim.
        basins = [(-5336, 2416, 13, 7), (-5314, 2405, 12, 6),
                  (-5306, 2425, 15, 7), (-5281, 2433, 11, 5), (-5284, 2412, 10, 7)]
        for (x, z), y in self.tops.items():
            if y != 68 or not all(get(self.view.block((x+dx,68,z+dz)), 'Name') in SOIL
                                 for dx, dz in ((0,0), (1,0),(-1,0),(0,1),(0,-1))):
                continue
            distance = min(((x-cx)/rx)**2 + ((z-cz)/rz)**2 for cx,cz,rx,rz in basins)
            wobble = .1 * math.sin(x*.63+z*.31) + .06*math.cos(z*.9)
            # A winding narrow connection between the middle and eastern pools.
            channel = (-5305 <= x <= -5282 and
                       abs(z - (2424 + 3*math.sin((x+5305)*.17))) < 1.8)
            if distance < .84 + wobble or channel:
                if any(get(self.view.block((x,h,z)), 'Name') not in SOIL for h in (65,66,67)):
                    continue
                self.pools.add((x,z))
        self.part = 'shallow backwaters'
        for x,z in sorted(self.pools):
            self.put((x,68,z), state('air'))
            self.put((x,67,z), state('water', level='0'))
            # Uneven bottom, depth one or two blocks, without trapping pits.
            deep = self.patch(x,z) > .55 and all((x+dx,z+dz) in self.pools
                                                  for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)))
            self.put((x,66,z), state('water', level='0') if deep else
                     state('green_terracotta' if self.patch(x,z) < -.7 else 'mud'))
            if deep:
                self.put((x,65,z),state('mud'))
        self.features['water_columns'] = len(self.pools)
        # Coherent wet silt and moss bands, instead of a per-block noise pattern.
        for (x,z), y in sorted(self.tops.items()):
            if (x,z) in self.pools:
                continue
            near = min((abs(x-px)+abs(z-pz) for px,pz in self.pools), default=999)
            patch = self.patch(x,z)
            mat = ('mud' if near <= 2 else 'moss_block' if patch > 1.05 else
                   'coarse_dirt' if patch < -.9 else 'soul_sand')
            # Preserve some bleached mineral crust at the outer perimeter.
            if near > 5 and patch < -.9 and y >= 69:
                mat = 'sand'
            self.put((x,y,z),state(mat))
            if near in (1,2) and (x*13+z*7)%19 == 0 and self.name((x,y+1,z)) in AIR:
                self.put((x,y,z),state('coarse_dirt'))
                self.put((x,y+1,z),state('dead_bush'))
                self.features['dead_bushes'] += 1
            if mat == 'moss_block' and (x*7+z*11)%31 == 0 and self.name((x,y+1,z)) in AIR:
                self.put((x,y,z),state('podzol',snowy='false'))
                self.put((x,y+1,z),state('brown_mushroom'))
                self.features['fungal_clumps'] += 1
        for x,z in sorted(self.pools):
            if self.patch(x,z) > .65 and (x*17+z*5)%23 == 0:
                self.put((x,68,z),state('lily_pad'))
                self.features['lily_pads'] += 1

        # Bare asymmetric snags create an identifiable silhouette at eye level.
        for tx,tz,height in [(-5344,2409,7),(-5329,2402,5),(-5314,2414,7),
                             (-5321,2422,4),(-5290,2428,6),(-5274,2424,7),
                             (-5272,2437,4),(-5297,2400,5)]:
            self.tree_near(tx,tz,height)
        # Fallen trunks rest on a continuous, dry, level strip.
        for tx,tz,axis in [(-5332,2422,'x'),(-5304,2419,'z'),(-5287,2438,'x')]:
            for dx,dz in self.candidates(6):
                x,z=tx+dx,tz+dz
                line=[(x+i*(axis=='x'),z+i*(axis=='z')) for i in range(5)]
                if not all(p in self.tops and p not in self.pools for p in line):
                    continue
                ys={self.tops[p] for p in line}
                if len(ys)!=1:
                    continue
                y=ys.pop()+1
                if not all(self.name((a,y,b)) in AIR for a,b in line):
                    continue
                for a,b in line:
                    self.put((a,y-1,b),state('coarse_dirt'))
                    self.put((a,y,b),state('spruce_wood',axis=axis))
                self.features['fallen_trunks']+=1
                break

        # Abandoned concrete discharge mouth, built as a hollow culvert.
        # It occupies a dry shelf entirely inside the old bed, away from the road.
        self.culvert()
        for (x,y,z),b in list(self.edits.items()):
            if get(b,'Name')=='minecraft:spruce_wood' and self.name((x,y-1,z))=='minecraft:soul_sand':
                self.put((x,y-1,z),state('coarse_dirt'))
        self.features['dead_trees']=len(self.trees)
        return self

    @staticmethod
    def candidates(radius):
        return sorted(((dx,dz) for dx in range(-radius,radius+1) for dz in range(-radius,radius+1)),
                      key=lambda p:p[0]**2+p[1]**2)

    def tree_near(self, tx, tz, height):
        for dx,dz in self.candidates(5):
            x,z=tx+dx,tz+dz
            if (x,z) not in self.tops or (x,z) in self.pools or not self.allowed(x,z):
                continue
            y=self.tops[x,z]+1
            cells={(x,y+i,z):state('spruce_wood',axis='y') for i in range(height)}
            side=1 if height%2 else -1
            for i in (1,2):
                cells[x+side*i,y+height-3,z]=state('spruce_wood',axis='x')
            cells[x+side*2,y+height-2,z]=state('spruce_wood',axis='y')
            cells[x,y+height-4,z+1]=state('spruce_wood',axis='z')
            if not all(self.allowed(a,c) and b<=79 and self.name((a,b,c)) in AIR for a,b,c in cells):
                continue
            if any((a,c) in self.pools for a,b,c in cells if b<=y):
                continue
            self.put((x,y-1,z),state('coarse_dirt'))
            for p,b in cells.items():self.put(p,b)
            # Short roots connect to the trunk and sit on the existing ground.
            for ox,oz,axis in [(1,0,'x'),(-1,0,'x'),(0,-1,'z')]:
                p=x+ox,z+oz
                if self.tops.get(p)==y-1 and p not in self.pools and self.name((p[0],y,p[1])) in AIR:
                    self.put((p[0],y-1,p[1]),state('coarse_dirt'))
                    self.put((p[0],y,p[1]),state('spruce_wood',axis=axis))
            self.trees.append((x,y,z,height))
            return
        raise ValueError(('No safe snag position',tx,tz))

    def culvert(self):
        for dx,dz in self.candidates(10):
            x,z=-5304+dx,2398+dz
            footprint=[(x+a,z+b) for a in range(5) for b in range(3)]
            if not all(p in self.tops and p not in self.pools and self.allowed(*p) for p in footprint):
                continue
            ys={self.tops[p] for p in footprint}
            if len(ys)!=1:continue
            y=ys.pop()+1
            cells={}
            for a in range(5):
                for b in range(3):
                    cells[x+a,y,z+b]=state('mossy_stone_bricks' if (a+b)%4==0 else 'stone_bricks')
                    if a in (0,4):
                        cells[x+a,y+1,z+b]=state('cracked_stone_bricks')
                    cells[x+a,y+2,z+b]=state('stone_brick_slab',type='bottom',waterlogged='false')
            # Dark recessed back wall and a rusty, broken lip at the opening.
            for a in (1,2,3):cells[x+a,y+1,z]=state('polished_basalt',axis='y')
            for a in (0,4):cells[x+a,y+1,z+2]=state('waxed_exposed_cut_copper')
            if not all(self.name(p) in AIR for p in cells):continue
            for a,b in footprint:
                self.put((a,y-1,b),state('coarse_dirt'))
            for p,b in cells.items():self.put(p,b)
            mouth=(x+2,z+3)
            target=min(self.pools,key=lambda p:(p[0]-mouth[0])**2+(p[1]-mouth[1])**2)
            steps=max(abs(target[0]-mouth[0]),abs(target[1]-mouth[1]))
            for i in range(steps+1):
                a=round(mouth[0]+(target[0]-mouth[0])*i/max(steps,1))
                b=round(mouth[1]+(target[1]-mouth[1])*i/max(steps,1))
                for ox in (-1,0,1):
                    p=(a+ox,b)
                    if p in self.tops and p not in self.pools:
                        self.put((p[0],self.tops[p],p[1]),state('green_terracotta' if i<3 else 'mud'))
            self.features['abandoned_discharge_culvert']=1
            self.culvert_position=(x,y,z)
            return
        raise ValueError('No unobstructed discharge shelf')

    def validate(self):
        for x,z in self.pools:
            assert self.name((x,67,z))=='minecraft:water'
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                assert self.name((x+dx,67,z+dz)) not in AIR, ('Leaking water',x,z)
        for p in self.edits:
            assert p not in self.view.entities
            assert get(self.view.block(p),'Name')!='minecraft:light'
        assert len(self.trees)==8 and self.features['fallen_trunks']==3
        x,y,z=self.culvert_position
        assert all(self.name((x+a,y-1,z+b))=='minecraft:coarse_dirt'
                   for a in range(5) for b in range(3)), 'Culvert footing gap'
        for (x,y,z),b in self.edits.items():
            if get(b,'Name')=='minecraft:spruce_wood':
                assert self.name((x,y-1,z))!='minecraft:soul_sand', ('Log footing gap',x,y,z)


def world_hashes():
    return {str(p.relative_to(WORLD)):digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name!='session.lock'}


def run(apply=False, revision=None, wood_only=False):
    import msvcrt
    BACKUPS.mkdir(parents=True,exist_ok=True)
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            if not revision and any(json.loads(p.read_text(encoding='utf-8')).get('applied')
                   for p in BACKUPS.glob('toxic-swamp-*/report.json')):
                raise ValueError('Already applied: use the journal for a deliberate revision')
            base=WorldView(WORLD)
            previous={}
            if revision:
                receipt=json.loads(revision[0].read_text(encoding='utf-8'))
                assert receipt['applied'] and Path(receipt['world']).resolve()==WORLD.resolve()
                for raw,sha in receipt['original_sha256'].items():
                    source=revision[0].parent/Path(raw).name
                    assert digest(source)==sha,'Invalid baseline backup'
                    base.regions[Path(raw)]=source.read_bytes()
                for report_path in revision:
                    receipt=json.loads(report_path.read_text(encoding='utf-8'))
                    assert receipt['applied'] and Path(receipt['world']).resolve()==WORLD.resolve()
                    for a in json.loads(gzip.decompress((report_path.parent/'block-journal.json.gz').read_bytes())):
                        p=tuple(a['pos'])
                        if p in previous:
                            assert json.dumps(previous[p]['after'],sort_keys=True)==json.dumps(a['before'],sort_keys=True),('Broken revision chain',p)
                        previous[p]=a
            if wood_only:
                assert revision, 'Wood replacement requires the original construction journal'
                plan=Swamp(WorldView(WORLD))
                plan.trees=receipt.get('trees',[])
                plan.culvert_position=receipt.get('culvert')
                for p,a in previous.items():
                    if get(a['after'],'Name') not in ('minecraft:dark_oak_log','minecraft:spruce_wood'):
                        continue
                    current=plan.view.block(p)
                    if get(current,'Name')=='minecraft:spruce_wood':
                        continue
                    if get(current,'Name')!='minecraft:dark_oak_log':
                        plan.features['preserved_later_tree_edits']+=1
                        continue
                    x,y,z=p
                    assert plan.allowed(x,z) and 65<=y<=79 and p not in plan.view.entities
                    axis=get(get(current,'Properties',{}),'axis')
                    assert axis in ('x','y','z'), ('Unexpected log axis',p,current)
                    plan.edits[p]=state('spruce_wood',axis=axis)
                plan.features['spruce_wood_replacements']=len(plan.edits)
            else:
                plan=Swamp(base).build()
                plan.validate()
            if revision and not wood_only:
                live=WorldView(WORLD)
                delta={}
                for p in previous.keys()|plan.edits.keys():
                    expected=previous[p]['after'] if p in previous else base.block(p)
                    assert json.dumps(live.block(p),sort_keys=True)==json.dumps(expected,sort_keys=True), ('Later edit conflicts with revision',p)
                    expected_be=previous[p].get('after_entity') if p in previous else base.entities.get(p)
                    assert json.dumps(live.entities.get(p),sort_keys=True)==json.dumps(expected_be,sort_keys=True)
                    target=plan.edits.get(p,base.block(p))
                    if target!=live.block(p):delta[p]=target
                plan.view,plan.edits=live,delta
            if not plan.edits:
                print('NO_CHANGES_REQUIRED',flush=True)
                return
            journal=[dict(pos=p,before=plan.view.block(p),after=b,
                          before_entity=plan.view.entities.get(p),after_entity=None)
                     for p,b in sorted(plan.edits.items())]
            geometry_chunks={(x//16,z//16) for x,y,z in plan.edits}
            # Invalidate lighting in the one-chunk halo as well. No block state
            # changes there: stage_plan accepts a preserved sentinel cell.
            halo={(cx+dx,cz+dz) for cx,cz in geometry_chunks for dx in (-1,0,1) for dz in (-1,0,1)}
            for cx,cz in halo-geometry_chunks:
                p=(cx*16,0,cz*16)
                plan.edits[p]=plan.view.block(p)
                if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
            for cx,cz in halo:
                path=Path(plan.view.originals[cx,cz][0])
                raw=terrain.read_chunk_from_region(plan.view.regions[path],cx,cz)[0]
                assert write_nbt(*read_nbt(raw))==raw,'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='swamp-stage-',dir=BACKUPS) as folder:
                stage=Path(folder)
                paths,changes=stage_plan(plan,stage)
                for raw in paths:
                    path=stage/Path(raw).name
                    data=bytearray(path.read_bytes())
                    for cx,cz in changes:
                        if plan.view.originals[cx,cz][0]==raw:
                            i=terrain.chunk_index(cx,cz)
                            data[4096+i*4:4100+i*4]=int(time.time()).to_bytes(4,'big')
                    path.write_bytes(data)
                summary=dict(world=str(WORLD),applied=False,game_tested=False,
                    bounds=list(BOUNDS),blocks=len(journal),block_entities_added=0,
                    geometry_chunks=len(geometry_chunks),lighting_halo_chunks=len(halo-geometry_chunks),
                    region_files=sorted(paths),features=dict(plan.features),trees=plan.trees,
                    culvert=plan.culvert_position,
                    validation='All edited states and all unchanged blocks, block entities, metadata '
                    'and untouched compressed chunk data verified; water containment and log support '
                    'checked; lighting and heightmaps invalidated including neighboring chunks.')
                if revision:summary['revision_from']=[str(p.resolve()) for p in revision]
                if wood_only:
                    summary['operation']='replace_dark_oak_log_with_spruce_wood'
                    summary['validation']='Only journaled remaining dark oak logs replaced; axes, geometry, later edits, block entities and all other block states preserved. Staged region round-trip verified.'
                if not apply:
                    print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
                    return
                originals=world_hashes()
                backup=BACKUPS/('toxic-swamp-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                for raw in paths:
                    path=Path(raw)
                    assert digest(path)==hashlib.sha256(plan.view.regions[path]).hexdigest()
                    shutil.copy2(path,backup/path.name)
                    assert digest(backup/path.name)==digest(path)
                summary.update(backup=str(backup),
                    original_sha256={raw:digest(Path(raw)) for raw in paths},
                    final_sha256={raw:digest(stage/Path(raw).name) for raw in paths})
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                report=backup/'report.json'
                report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    for raw in paths:
                        assert digest(Path(raw))==summary['original_sha256'][raw]
                    for raw in sorted(paths):
                        path=Path(raw)
                        fd,name=tempfile.mkstemp(prefix='.swamp-',suffix='.tmp',dir=path.parent)
                        try:
                            with os.fdopen(fd,'wb') as stream:
                                stream.write((stage/path.name).read_bytes());stream.flush();os.fsync(stream.fileno())
                            assert digest(Path(name))==summary['final_sha256'][raw]
                            os.replace(name,path);replaced.append(path)
                        finally:
                            if Path(name).exists():Path(name).unlink()
                    # Read the actual world, not just the staged copies.
                    for raw in paths:
                        assert digest(Path(raw))==summary['final_sha256'][raw]
                        data=Path(raw).read_bytes()
                        for key,allowed in changes.items():
                            if plan.view.originals[key][0]!=raw:continue
                            root=read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1]
                            verify_changed(plan.view.roots[key],root,key,allowed,plan.edits,plan.bes)
                    final=world_hashes()
                    changed={str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert originals.keys()==final.keys()
                    assert all(final[k]==v for k,v in originals.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(final)-len(paths))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup/path.name,path)
                        assert digest(path)==summary['original_sha256'][str(path)]
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    parser.add_argument('--revise-from',type=Path,action='append',help='Original report, then each later revision in order; repeat option for the chain')
    parser.add_argument('--wood-only',action='store_true',help='Replace remaining journaled dark oak logs with spruce wood, preserving later edits')
    args=parser.parse_args()
    run(args.apply,args.revise_from,args.wood_only)
