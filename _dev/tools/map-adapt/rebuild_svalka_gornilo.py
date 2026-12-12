"""Sculpt the screenshot's rock pile into the Gornilo thermal arch-anomaly.

Only terrain and the matching lighter zone in saves/projecty-world are authored.
No Minecraft, derived SavedData or protected character template is touched.
Dry-run by default; exclusive lock, lossless NBT, staged verification, SHA-256
backups and exact block/BlockEntity journal are mandatory before --apply.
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
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, PLANTS, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
import smooth_terrain as terrain

PLANTS = PLANTS | {'minecraft:' + n for n in ('allium','white_tulip','poppy','red_tulip','dandelion')}

ROOT = Path(__file__).resolve().parents[3]
WORLD = INSTANCE / 'saves/projecty-world'
CANONICAL = ROOT / 'maps/stalwar-1.20.1/zones/raidpack_zones.json'
BACKUPS = Path.home() / 'Documents/Project Y Backups'
NAME = 'svalka-gornilo'
CENTER = (-4495, 2099)
BOUNDS = (-4519, -4471, 2077, 2121)
ZONE_ID = 'svalka_gornilo'
GROUND = {'minecraft:' + n for n in ('grass_block', 'dirt', 'coarse_dirt', 'stone',
    'andesite', 'gravel', 'obsidian', 'soul_sand', 'soul_soil', 'basalt', 'blackstone',
    'red_terracotta', 'brown_terracotta', 'magma_block', 'coal_ore', 'iron_ore')}
CRACKS = (
    ((-4497,2098),(-4502,2093),(-4510,2090),(-4515,2085)),
    ((-4497,2098),(-4491,2093),(-4487,2087),(-4480,2084)),
    ((-4494,2101),(-4500,2106),(-4506,2109),(-4510,2116)),
    ((-4493,2101),(-4487,2106),(-4479,2109)),
    ((-4497,2098),(-4502,2093),(-4500,2086)),
)


def smooth(t):
    t = max(0., min(1., t))
    return t*t*(3-2*t)


def segment(x,z,a,b):
    dx,dz=b[0]-a[0],b[1]-a[1]
    t=max(0.,min(1.,((x-a[0])*dx+(z-a[1])*dz)/(dx*dx+dz*dz)))
    return math.hypot(x-a[0]-t*dx,z-a[1]-t*dz)


def fracture(x,z):
    return min(segment(x,z,a,b) for line in CRACKS for a,b in zip(line,line[1:]))


def noise(x,z):
    return .58*math.sin(x*.41+z*.17)+.27*math.cos(x*.23-z*.51)


class Gornilo:
    def __init__(self,view):
        self.view,self.edits,self.bes=view,{},{}
        self.rows,self.tops={},{}
        self.features=Counter()
        self.protected=set()

    def current(self,p):
        return self.edits.get(p,self.view.block(p))

    def material(self,p):
        b=self.current(p)
        if get(b,'Name').startswith('framedblocks:'):
            be=self.bes.get(p,self.view.entities.get(p,{}))
            return get(get(get(be,'camo',{}),'state',{}),'Name')
        return get(b,'Name')

    def put(self,p,block,be=None):
        x,y,z=p
        assert BOUNDS[0]<=x<=BOUNDS[1] and BOUNDS[2]<=z<=BOUNDS[3] and 63<=y<=79,p
        assert (x,z) in self.rows,('Outside surveyed terrain',p)
        old=get(self.view.block(p),'Name')
        oldbe=self.view.entities.get(p)
        if old.startswith('framedblocks:'):
            assert get(oldbe or {},'id')=='framedblocks:framed_collapsible_block',p
            old=get(get(get(oldbe,'camo',{}),'state',{}),'Name')
        else:
            assert oldbe is None,('Protected entity',p)
        assert old in GROUND|AIR|PLANTS,('Protected original',p,old)
        if block==self.view.block(p) and be==oldbe:
            self.edits.pop(p,None);self.bes.pop(p,None)
        else:
            self.edits[p]=block
            if be is None:self.bes.pop(p,None)
            else:self.bes[p]=be

    def block(self,p,material):
        self.put(p,state(material,**({'axis':'y'} if material=='basalt' else {})))

    def cap(self,x,z,heights,material):
        """Continuous terrain surface, with NW/SW/SE/NE corner sampling."""
        for y in range(math.floor(min(heights)),math.ceil(max(heights))):
            depths=[max(0,min(16,round((h-y)*16))) for h in heights]
            if max(depths)==0:continue
            if min(depths)==16:
                self.block((x,y,z),material)
            else:
                p=(x,y,z)
                b=state('framedblocks:framed_collapsible_block',face='up',
                        waterlogged='false',solid='true',rot_split_line='false')
                be=framed_be(*p,'minecraft:'+material)
                if material=='basalt':
                    be['camo'][1]['state']=(10,state('basalt',axis='y'))
                be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,1),
                          offsets=(3,sum((16-d)<<(5*i) for i,d in enumerate(depths))))
                self.put(p,b,be)

    def survey(self):
        raw={};mound=[];trunks=[]
        for x in range(BOUNDS[0],BOUNDS[1]+1):
            for z in range(BOUNDS[2],BOUNDS[3]+1):
                for y in range(69,80):
                    n=get(self.view.block((x,y,z)),'Name')
                    if n.endswith(('_wood','_log')):trunks.append((x,z))
                # Read the terrain separately from tall trunks and vegetation.
                for y in range(79,63,-1):
                    p=(x,y,z);n=self.material(p)
                    if n in GROUND:
                        raw[x,z]=(y,n);break
        self.protected={(x+dx,z+dz) for x,z in trunks
                        for dx in range(-2,3) for dz in range(-2,3)}
        for (x,z),(y,n) in raw.items():
            if n in {'minecraft:obsidian','minecraft:soul_sand'}:mound.append((x,y,z))
            if (x,z) in self.protected:continue
            if self.radius(x+.5,z+.5)[0]>1.75:continue
            # A three-block walking track and all surrounding terrain are retained.
            if n=='minecraft:gravel' and self.radius(x+.5,z+.5)[0]>1.08:continue
            if all(self.material((x,yy,z)) in GROUND|AIR|PLANTS for yy in range(63,80)):
                self.rows[x,z]=(y,n)
        assert 330<=len(mound)<=700,('Wrong site / already applied',len(mound))
        assert max(p[1] for p in mound)==79,('Original mound fingerprint',mound)
        assert len(self.rows)>1100,len(self.rows)
        self.features.update(surveyed_columns=len(self.rows),tree_root_columns_preserved=len(self.protected))

    @staticmethod
    def radius(x,z):
        u,v=(x-CENTER[0])/13.5,(z-CENTER[1])/12.3
        a=math.atan2(v,u)
        return math.hypot(u,v)/(1+.07*math.sin(3*a+.9)+.035*math.cos(5*a)),a

    def height(self,x,z,original=69):
        q,a=self.radius(x,z)
        # Grounded crescent ridges surround a collapsed bowl, with unequal crests.
        bowl=69.9-3.7*(1-smooth((q-.26)/.66))
        crest=(4.8+2.2*math.sin(a-1.1)+.7*math.cos(a*3+.6))
        ring=crest*math.exp(-((q-1.00)/.23)**2)
        # Eastern mouth lets a person descend into the exposed core.
        mouth=1-smooth((abs(a)-.13)/.18)
        ring*=1-mouth
        h=bowl+ring
        h=69.9+(h-69.9)*(1-smooth((q-1.15)/.42))
        # A 3.5m dry shelf crosses the thermal veins on the east side.
        if x>CENTER[0]+1 and abs(z-(CENTER[1]-.5))<2:
            route=66.7+min(3.3,max(0.,x-CENTER[0]-2)*.19)
            h=min(h,route)
        d=fracture(x,z)
        if d<1.1 and q<1.48 and not (x>CENTER[0]+1 and abs(z-(CENTER[1]-.5))<2):
            h-=.7*(1-smooth(d/1.1))
        if q>1.48:
            h=69.9+(original+1-69.9)*smooth((q-1.48)/.23)
        return h

    def build(self):
        self.survey()
        for (x,z),(oldtop,oldmat) in self.rows.items():
            q,a=self.radius(x+.5,z+.5)
            h=self.height(x+.5,z+.5,oldtop)
            # Preserve meadow contours outside the fused rim; only retexture there.
            if q>1.5:h=oldtop+1
            d=fracture(x+.5,z+.5);n=noise(x,z)
            route=x>CENTER[0]+1 and abs(z+.5-(CENTER[1]-.5))<2
            hot=d<.65 and q<1.48 and not route
            corners=[self.height(x+dx,z+dz,oldtop) for dx,dz in ((0,0),(0,1),(1,1),(1,0))]
            top=math.ceil(max(corners) if not hot and q<=1.5 else h)-1
            bottom=math.floor(min(corners)) if not hot and q<=1.5 else top
            for y in range(top+1,max(oldtop,top)+1):self.block((x,y,z),'air')
            if hot:
                mat='magma_block' if d<.4 and q<1.25 else 'red_terracotta'
            elif d<1.4 and q<1.48 and not route:mat='brown_terracotta'
            elif q<.46:mat='obsidian' if n>.0 else 'basalt'
            elif q<1.2:mat='basalt' if n>-.35 else 'blackstone'
            elif q<1.45:mat='soul_soil' if n<.35 else 'gravel'
            else:mat='coarse_dirt' if n>-.30 else 'grass_block'
            # Final palette accepted by offline visual review: the raised
            # crust is fused and dark; exposed basalt remains in the bowl.
            if mat=='basalt' and q>.47:mat='obsidian'
            # The ground is continuous down to original bedrock-bearing strata.
            for y in range(63,bottom):
                if y>=oldtop-2 or self.material((x,y,z)) in AIR:
                    self.block((x,y,z),'blackstone' if q<1.25 else 'dirt')
            if hot or q>1.5:
                self.block((x,top,z),mat)
            else:
                self.cap(x,z,corners,mat)
            self.tops[x,z]=(top,mat)
        self.features.update(removed_old_mound_blocks=sum(1 for p,b in self.edits.items()
            if get(b,'Name') in AIR and self.material_before(p) in {'minecraft:soul_sand','minecraft:obsidian'}),
            magma_windows=sum(1 for y,m in self.tops.values() if m=='magma_block'),
            sloped_terrain_caps=len(self.bes))
        self.validate()
        return self

    def material_before(self,p):
        b=self.view.block(p)
        if get(b,'Name').startswith('framedblocks:'):
            return get(get(get(self.view.entities.get(p,{}),'camo',{}),'state',{}),'Name')
        return get(b,'Name')

    def validate(self):
        assert 25<=self.features['magma_windows']<=140,self.features
        assert self.features['removed_old_mound_blocks']>500,self.features
        for p,b in self.edits.items():
            n=get(b,'Name')
            assert n not in {'minecraft:lava','minecraft:fire','minecraft:light'}
            if n not in AIR:
                assert get(self.current((p[0],p[1]-1,p[2])),'Name') not in AIR,('Unsupported terrain',p)
        # Every low-level log and all cells outside the exact plan remain original.
        assert not any((x,z) in self.protected for x,y,z in self.edits)
        # Conservative route: integer foot cells, at most a one-block rise, 2m headroom.
        start=(CENTER[0]+20,CENTER[1]-1);target=(CENTER[0]+2,CENTER[1]-1)
        queue=deque([start]);seen={start}
        while queue:
            x,z=queue.popleft()
            for p in ((x+1,z),(x-1,z),(x,z+1),(x,z-1)):
                if p in seen or p not in self.tops:continue
                yy,mat=self.tops[p];oy=self.tops[x,z][0]
                if abs(yy-oy)>1 or mat=='magma_block':continue
                if any(get(self.current((p[0],y,p[1])),'Name') not in AIR|PLANTS for y in (yy+1,yy+2)):continue
                seen.add(p);queue.append(p)
        assert target in seen,('Eastern approach is blocked',target)
        self.features['connected_dry_approach_cells']=len(seen)


def authored_zones():
    original=CANONICAL.read_bytes()
    assert (WORLD/'project_y_zones.json').read_bytes()==original,'Canonical/working zones differ; resolve first'
    zones=json.loads(original);before=copy.deepcopy(zones)
    assert not any(o['id']==ZONE_ID for o in zones['objects']),'Zone already exists'
    outline=[(-4517,2088),(-4510,2080),(-4497,2078),(-4481,2082),(-4473,2093),
             (-4474,2108),(-4486,2119),(-4502,2119),(-4516,2110)]
    points=[dict(x=x,y=-64,z=z) for x,z in outline]
    zone=dict(kind='region',id=ZONE_ID,type='anomaly_zone_lighter_dense_t2',
              label='Архианомалия: Горнило',dimensionId='minecraft:overworld',shape='polygon',
              min=dict(x=min(x for x,z in outline),y=-64,z=min(z for x,z in outline)),
              max=dict(x=max(x for x,z in outline),y=320,z=max(z for x,z in outline)),
              chunks=[],points=points)
    zones['objects'].append(zone)
    zones['updatedAt']=datetime.now(timezone.utc).isoformat(timespec='milliseconds').replace('+00:00','Z')
    assert zones['objects'][:-1]==before['objects']
    area=abs(sum(x*z2-x2*z for (x,z),(x2,z2) in zip(outline,outline[1:]+outline[:1])))/2
    return original,(json.dumps(zones,ensure_ascii=False,indent=2)+'\n').encode('utf8'),zone,area


def hashes():
    return {str(p.relative_to(WORLD)):digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name!='session.lock'}


def atomic(path,data):
    fd,name=tempfile.mkstemp(prefix='.'+NAME+'-',suffix='.tmp',dir=path.parent)
    try:
        with os.fdopen(fd,'wb') as f:f.write(data);f.flush();os.fsync(f.fileno())
        assert digest(Path(name))==hashlib.sha256(data).hexdigest()
        os.replace(name,path)
    finally:
        Path(name).unlink(missing_ok=True)


def basalt_revision(view):
    """Repair only our recorded camouflage states, never resculpt live terrain."""
    original=next(p for p in sorted(BACKUPS.glob(NAME+'-*/block-journal.json.gz'))
                  if 'basalt' not in p.parent.name)
    plan=Gornilo(view)
    for row in json.loads(gzip.decompress(original.read_bytes())):
        p=tuple(row['pos']);be=row['after_entity']
        if not be:continue
        be=read_nbt(write_nbt('',be))[1]
        if get(be,'id')!='framedblocks:framed_collapsible_block':continue
        camo=get(be,'camo',{})
        if get(get(camo,'state',{}),'Name')!='minecraft:basalt':continue
        block=read_nbt(write_nbt('',row['after']))[1]
        assert view.block(p)==block and view.entities.get(p)==be,('Our terrain changed since apply',p)
        updated=copy.deepcopy(be)
        updated['camo'][1]['state']=(10,state('basalt',axis='y'))
        plan.edits[p]=block;plan.bes[p]=updated
    assert plan.edits,'No authored basalt to repair'
    plan.features['basalt_axis_states_repaired']=len(plan.edits)
    return plan


def crust_revision(view):
    """Reduce the bright striped basalt on the raised rim after visual review."""
    rows={}
    for pattern in (NAME+'-20*/block-journal.json.gz',NAME+'-basalt-*/block-journal.json.gz'):
        for path in sorted(BACKUPS.glob(pattern)):
            for row in json.loads(gzip.decompress(path.read_bytes())):rows[tuple(row['pos'])]=row
    assert rows,'No applied terrain journal'
    plan=Gornilo(view)
    for p,row in rows.items():
        block=read_nbt(write_nbt('',row['after']))[1]
        be=read_nbt(write_nbt('',row['after_entity']))[1] if row['after_entity'] else None
        assert view.block(p)==block and view.entities.get(p)==be,('Authored terrain changed since review',p)
        if Gornilo.radius(p[0]+.5,p[2]+.5)[0]<=.47:continue
        if be and get(get(get(be,'camo',{}),'state',{}),'Name')=='minecraft:basalt':
            updated=copy.deepcopy(be);updated['camo'][1]['state']=(10,state('obsidian'))
            plan.edits[p]=block;plan.bes[p]=updated
        elif get(block,'Name')=='minecraft:basalt':
            plan.edits[p]=state('obsidian')
    assert plan.edits,'No bright rim to revise'
    plan.features['darkened_crust_cells']=len(plan.edits)
    return plan


def run(apply=False,fix_basalt=False,darken_crust=False):
    import msvcrt
    assert WORLD.resolve()==(INSTANCE/'saves/projecty-world').resolve()
    assert not os.environ.get('RAIDPACK_PRISM_INSTANCE') and not os.environ.get('PROJECT_Y_PRISM_INSTANCE'),'Verify overridden instance before editing'
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            if fix_basalt or darken_crust:
                oldzones=CANONICAL.read_bytes();newzones=oldzones
                assert (WORLD/'project_y_zones.json').read_bytes()==oldzones
                zone=next(o for o in json.loads(oldzones)['objects'] if o['id']==ZONE_ID)
                area=1473.5
                plan=crust_revision(WorldView(WORLD)) if darken_crust else basalt_revision(WorldView(WORLD))
            else:
                oldzones,newzones,zone,area=authored_zones()
                plan=Gornilo(WorldView(WORLD)).build()
            operation=NAME+('-basalt' if fix_basalt else '-crust' if darken_crust else '')
            journal=[dict(pos=p,before=plan.view.block(p),after=b,
                          before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p))
                     for p,b in sorted(plan.edits.items())]
            geometry={(x//16,z//16) for x,y,z in plan.edits}
            halo={(cx+dx,cz+dz) for cx,cz in geometry for dx in (-1,0,1) for dz in (-1,0,1)}
            for cx,cz in halo-geometry:
                p=(cx*16,0,cz*16);plan.edits[p]=plan.view.block(p)
                if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
            for cx,cz in halo:
                raw=terrain.read_chunk_from_region(plan.view.regions[Path(plan.view.originals[cx,cz][0])],cx,cz)[0]
                assert write_nbt(*read_nbt(raw))==raw,'Lossy NBT writer'
            with tempfile.TemporaryDirectory(prefix=NAME+'-stage-') as folder:
                stage=Path(folder);paths,changes=stage_plan(plan,stage,compact_palette=True)
                for raw in paths:
                    p=stage/Path(raw).name;data=bytearray(p.read_bytes())
                    for cx,cz in changes:
                        if plan.view.originals[cx,cz][0]==raw:
                            i=terrain.chunk_index(cx,cz);data[4096+i*4:4100+i*4]=int(time.time()).to_bytes(4,'big')
                    p.write_bytes(data)
                summary=dict(world=str(WORLD),applied=False,game_tested=False,center=CENTER,bounds=BOUNDS,
                    blocks=len(journal),geometry_chunks=len(geometry),light_halo_chunks=len(halo-geometry),
                    features=dict(plan.features),zone=zone,zone_area=area,target_lighter_fields=max(24,min(96,int(area/110))),
                    regions=sorted(paths),validation='Exact block/entity journal, metadata, compressed untouched chunks, '
                    'lossless NBT, continuous supported terrain and 2m dry approach; light/heightmaps invalidated.')
                print('STAGED_AND_VERIFIED',json.dumps(summary,ensure_ascii=True),flush=True)
                if not apply:return summary
                assert not any(json.loads(p.read_text('utf8')).get('applied') for p in BACKUPS.glob(operation+'-*/report.json')),'Already applied; revise selectively'
                originals=hashes();backup=BACKUPS/(operation+'-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir(parents=True)
                for raw in paths:
                    assert digest(Path(raw))==hashlib.sha256(plan.view.regions[Path(raw)]).hexdigest(),'Region changed during survey'
                    shutil.copy2(raw,backup/Path(raw).name)
                    assert digest(backup/Path(raw).name)==digest(Path(raw))
                (backup/'project_y_zones.json').write_bytes(oldzones)
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup),original_sha256={p:digest(Path(p)) for p in paths},
                    final_sha256={p:digest(stage/Path(p).name) for p in paths},
                    zones_before_sha256=hashlib.sha256(oldzones).hexdigest(),zones_after_sha256=hashlib.sha256(newzones).hexdigest())
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert all(digest(Path(p))==summary['original_sha256'][p] for p in paths)
                    assert CANONICAL.read_bytes()==oldzones and (WORLD/'project_y_zones.json').read_bytes()==oldzones
                    for raw in sorted(paths):atomic(Path(raw),(stage/Path(raw).name).read_bytes());replaced.append(Path(raw))
                    atomic(CANONICAL,newzones);atomic(WORLD/'project_y_zones.json',newzones)
                    for raw in paths:
                        assert digest(Path(raw))==summary['final_sha256'][raw]
                        data=Path(raw).read_bytes()
                        for key,allowed in changes.items():
                            if plan.view.originals[key][0]==raw:
                                root=read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1]
                                verify_changed(plan.view.roots[key],root,key,allowed,plan.edits,plan.bes)
                    assert CANONICAL.read_bytes()==(WORLD/'project_y_zones.json').read_bytes()==newzones
                    final=hashes();changed={str(Path(p).relative_to(WORLD)) for p in paths}|{'project_y_zones.json'}
                    assert final.keys()==originals.keys()
                    assert all(final[k]==v for k,v in originals.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(final)-len(changed))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf8')
                except BaseException:
                    for p in replaced:atomic(p,(backup/p.name).read_bytes());assert digest(p)==summary['original_sha256'][str(p)]
                    if CANONICAL.read_bytes()==newzones:atomic(CANONICAL,oldzones)
                    if (WORLD/'project_y_zones.json').read_bytes()==newzones:atomic(WORLD/'project_y_zones.json',oldzones)
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps(summary,ensure_ascii=True),flush=True)
                return summary
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    revisions=parser.add_mutually_exclusive_group()
    revisions.add_argument('--fix-basalt',action='store_true',help='Selectively repair the first applied version\'s basalt camouflage axis')
    revisions.add_argument('--darken-crust',action='store_true',help='Apply the visually reviewed darker fused rim, preserving geometry')
    args=parser.parse_args()
    run(args.apply,args.fix_basalt,args.darken_crust)
