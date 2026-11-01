"""Rebuild the vehicles shown at -4284, 2552, in saves/projecty-world.

Offline only. Dry-run by default; --apply locks the world, verifies staged MCA,
keeps SHA-256 backups and an exact block/entity journal, and rereads publication.
The protected character template, zones, terrain and existing yard props stay.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import itertools
import json
import math
import shutil
import tempfile
from collections import Counter
from datetime import datetime
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, Plan, WorldView, digest, stage_plan, state
from dress_nii_offices import OfficePlan
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import framed_be
from nbtlib import get, read_nbt, write_nbt
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
FACES = dict(down=0, up=1, north=2, south=3, west=4, east=5)
TRUCKS = [(-4344,69,2521),(-4306,69,2550),(-4302,69,2522),
          (-4270,71,2518),(-4249,69,2575),(-4224,69,2562)]
BUSES = [(-4339,69,2488),(-4321,69,2528),(-4283,69,2547),(-4232,69,2564)]
# The terracotta cuboids are loose, stripped passenger-car shells. The pair
# near 2488 had another tilted shell on top; dismantle it into grounded panels.
CARS = [(-4327,69,2487,'x',6,'blue_terracotta'),
        (-4320,69,2484,'z',7,'magenta_terracotta'),
        (-4310,69,2505,'x',7,'blue_terracotta'),
        (-4210,69,2553,'z',6,'blue_terracotta'),
        (-4208,69,2548,'x',7,'magenta_terracotta')]


def specifications():
    result = []
    for i,(x,y,z) in enumerate(TRUCKS):
        result.append(dict(kind='truck',origin=(x,y,z),axis='x',length=12,
                           bounds=(x,x+11,y,y+4,z,z+3),variant=i))
    for i,(x,y,z) in enumerate(BUSES):
        result.append(dict(kind='bus',origin=(x,y,z),axis='z',length=14,
                           bounds=(x-1,x+4,y,y+4,z-1,z+13),variant=i))
    for i,(x,y,z,axis,length,paint) in enumerate(CARS):
        result.append(dict(kind='car',origin=(x,y,z),axis=axis,length=length,paint=paint,
            bounds=(x,x+(length-1 if axis=='x' else 2),y,y+2,
                    z,z+(length-1 if axis=='z' else 2)),variant=i))
    result.append(dict(kind='scrap',origin=(-4323,69,2485),axis='x',length=3,
                       bounds=(-4323,-4318,69,74,2485,2490),variant=0))
    return result


def cells(bounds):
    a,b,c,d,e,f = bounds
    return itertools.product(range(a,b+1),range(c,d+1),range(e,f+1))


def survey(view):
    records = [[p,view.block(p),view.entities.get(p)]
               for p in sorted({p for s in specifications() for p in cells(s['bounds'])})]
    return hashlib.sha256(json.dumps(records,sort_keys=True).encode()).hexdigest()


# Exact blockstate + BlockEntity survey, including empty cells and old shapes.
SURVEY = '8a3866366bba0e00b163be27d13d6b42f67f283653ecad830c364b8c83a158cb'


class Cemetery(OfficePlan):
    def __init__(self,view):
        super().__init__(view)
        self.geometry = {}
        self.roles = {}
        self.vehicles = []
        self.spec = None
        self.allowed = {p for s in specifications() for p in cells(s['bounds'])}
        self.props = []
        self.retained_cargo = set()

    def current(self,p):
        return self.edits.get(p,self.view.block(p))

    def put(self,p,block,entity=None):
        assert p in self.allowed, ('Outside authored footprint',p)
        old = self.view.block(p)
        be = self.view.entities.get(p)
        assert get(old,'Name') in AIR or p in self.removed, ('Protected yard/terrain',p,old)
        assert not be or p in self.removed, ('Protected BlockEntity',p)
        self.edits[p] = block
        self.bes.pop(p,None)
        self.geometry.pop(p,None)
        if entity:self.bes[p] = entity

    def pos(self,u,h,v):
        x,y,z = self.spec['origin']
        return (x+u,y+h,z+v) if self.spec['axis']=='x' else (x+v,y+h,z+u)

    def part(self,u,h,v,material,face=None,depths=(16,16,16,16),role='body'):
        p = self.pos(u,h,v)
        if p in self.retained_cargo:
            self.geometry[p] = (None,(16,)*4)
            self.roles[p] = 'retained original cargo'
            return
        block = state(material)
        entity = None
        if face:
            assert all(isinstance(d,int) and 0<=d<=16 for d in depths) and max(depths)>0
            entity = framed_be(*p,get(block,'Name'))
            entity.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,FACES[face]),
                          offsets=(3,sum((16-d)<<(i*5) for i,d in enumerate(depths))))
            block = state('framedblocks:framed_collapsible_block',face=face,
                          waterlogged='false',solid='true',rot_split_line='false')
        self.put(p,block,entity)
        self.geometry[p] = (face,depths)
        self.roles[p] = role

    def top(self,u,h,v,material,heights,down=False,role='shaped panel'):
        # Heights are local (u0v0,u0v1,u1v1,u1v0). Map to world corners.
        a,b,c,d = heights
        ds = (a,b,c,d) if self.spec['axis']=='x' else (a,d,c,b)
        if down:ds=(ds[1],ds[0],ds[3],ds[2])  # DOWN: SW,NW,NE,SE
        self.part(u,h,v,material,'down' if down else 'up',ds,role)

    def panel(self,u,h,v,material,side,thickness=3,role='thin panel'):
        face = dict(left='south',right='north',front='west',rear='east')[side] if self.spec['axis']=='x' else dict(left='east',right='west',front='north',rear='south')[side]
        self.part(u,h,v,material,face,(thickness,)*4,role)

    def wheels(self,axles,width=4):
        for u in axles:
            for v in (0,width-1):
                for d,heights in ((0,(7,7,16,16)),(1,(16,16,7,7))):
                    self.top(u+d,0,v,'black_wool',heights,down=True,role='grounded rounded tire')
                    self.top(u+d,1,v,'black_wool',heights,role='rounded tire crown')
                    # Actual supporting pavement at the tangent of both halves.
                    p = self.pos(u+d,-1,v)
                    assert get(self.view.block(p),'Name') not in AIR
                    assert not get(self.view.block(p),'Name').startswith('framedblocks:')

    def truck(self,index):
        paint = 'green_wool' if index%2 else 'brown_wool'
        cover = index not in (1,4)
        for u in range(12):
            for v in (1,2):
                self.top(u,0,v,'gray_wool',(6,)*4,down=True,role='chassis rail')
                self.part(u,1,v,'gray_wool',role='continuous deck and engine mount')
        # The cargo floor is one thin steel plate, rather than a solid box.
        for u in range(7):
            for v in range(4):
                self.top(u,2,v,'gray_wool',(4,)*4,role='cargo floor')
                if v in (0,3):self.panel(u,2,v,paint,'left' if v==0 else 'right',4,'cargo side board')
            for v in (1,2):self.panel(u,2,v,paint,'rear' if u==0 else 'front',4,'tailboard') if u in (0,6) else None
        if cover:
            for u in range(7):
                for v in (0,3):self.panel(u,3,v,'light_blue_wool','left' if v==0 else 'right',3,'canvas side')
                for v in range(4):
                    ds = (3,13,13,3) if v==0 else (13,3,3,13) if v==3 else (13,)*4
                    self.top(u,4,v,'light_blue_wool',ds,role='cambered canvas roof')
                if u==6:
                    for v in (1,2):self.part(u,3,v,'light_blue_wool',role='canvas front bulkhead')
        else:
            # Exposed ribs and a small load of disassembled metal.
            for u in (0,3,6):
                for v in (0,3):self.panel(u,3,v,'brown_wool','left' if v==0 else 'right',3,'exposed load-bed stake')
            self.top(2,2,1,'iron_block',(7,)*4,role='salvaged sheet metal on cargo floor')
            self.top(3,2,1,'iron_block',(7,)*4,role='salvaged sheet metal on cargo floor')
        for u in (7,8,9):
            for v in range(4):
                if v in (1,2):self.part(u,1,v,'gray_wool',role='cab floor')
                self.part(u,2,v,paint,role='cab sill and seat backing')
                if u==7:self.part(u,3,v,paint,role='rear cab wall')
                elif u==9:self.part(u,3,v,'gray_stained_glass','east',(7,16,16,7),'inclined windscreen')
                elif v in (0,3):self.panel(u,3,v,'gray_stained_glass','left' if v==0 else 'right',4,'door window')
                self.top(u,4,v,paint,(3,3,0,0) if u==9 else (3,)*4,role='thin cab roof')
        for u in (10,11):
            for v in range(4):
                self.top(u,2,v,paint if u==10 else ('light_gray_concrete' if v in (0,3) else 'gray_wool'),
                         (13,13,8,8) if u==10 else (8,8,5,5),role='sloped hood and radiator')
                if u==11:self.top(u,1,v,'iron_block',(8,)*4,role='front bumper')
        self.wheels((1,4,9))
        self.vehicles.append(dict(**self.spec,covered=cover,axles=3))

    def bus(self,index):
        paint='cyan_wool'
        for u in range(14):
            for v in range(4):
                if v in (1,2):
                    self.top(u,0,v,'gray_wool',(6,)*4,down=True,role='bus chassis')
                    self.part(u,1,v,'gray_wool',role='passenger floor')
                else:
                    self.panel(u,1,v,paint,'left' if v==0 else 'right',5,'lower bus skin')
                    missing=(index==2 and u in (7,8)) or (index==3 and u==5)
                    if not missing:self.panel(u,2,v,'gray_stained_glass','left' if v==0 else 'right',3,'window strip')
                ds=(4,12,12,4) if v==0 else (12,4,4,12) if v==3 else (12,)*4
                if u==0:ds=(max(1,ds[0]-5),max(1,ds[1]-5),ds[2],ds[3])
                if u==13:ds=(ds[0],ds[1],max(1,ds[2]-5),max(1,ds[3]-5))
                self.top(u,3,v,'light_gray_wool',ds,role='rounded bus roof')
            # Narrow window pillars divide the window band at realistic intervals.
            if u in (0,3,6,9,12,13):
                for v in (0,3):self.panel(u,2,v,paint,'left' if v==0 else 'right',3,'window pillar')
            if u in (0,13):
                for v in (1,2):
                    self.panel(u,1,v,paint,'rear' if u==0 else 'front',7,'rounded end panel')
                    self.panel(u,2,v,'gray_stained_glass','rear' if u==0 else 'front',5,'end window')
            elif u%3==1:
                for v in (1,2):self.top(u,2,v,'brown_wool',(4,)*4,role='remaining passenger seats')
        self.wheels((2,10))
        self.vehicles.append(dict(**self.spec,axles=2,broken_windows=index>=2))

    def car(self):
        length=self.spec['length'];paint=self.spec['paint']
        for u in range(length):
            for v in range(3):
                self.top(u,0,v,'gray_wool',(7,)*4,down=True,role='stripped car floor')
                if u in (0,length-1):
                    self.top(u,1,v,paint,(5,5,12,12) if u==0 else (12,12,5,5),role='sloping trunk or hood')
                elif u in (1,length-2):self.top(u,1,v,paint,(12,)*4,role='hood shoulder')
                elif v in (0,2):
                    if u in (2,length-3):self.panel(u,1,v,paint,'left' if v==0 else 'right',3,'car window pillar')
                    else:self.top(u,1,v,paint,(6,)*4,role='lower stripped door below open window')
                elif u in (2,length-3):
                    self.panel(u,1,v,'gray_stained_glass','rear' if u==2 else 'front',3,'remaining car windscreen')
                else:self.top(u,1,v,'gray_wool',(3,)*4,role='exposed interior floor')
                if 2<=u<=length-3:
                    ds=(3,8,8,3) if v==0 else (8,3,3,8) if v==2 else (8,)*4
                    self.top(u,2,v,paint,ds,role='low cambered passenger roof')
        # These are stripped shells on workshop stands, not intact vehicles.
        for u in (1,length-2):
            for v in (0,2):self.part(u,0,v,'gray_wool',role='axle stand under stripped shell')
        self.vehicles.append(dict(**self.spec,missing_wheels=True))

    def build(self):
        assert survey(self.view)==SURVEY, 'Vehicle footprints differ from exact survey, or already rebuilt'
        self.removed=set()
        self.retained_cargo={p for p in self.allowed if get(self.view.block(p),'Name')=='minecraft:emerald_block'}
        # Only vehicle materials inside the measured volumes. Yard fences,
        # terrace FramedBlocks, roads, litter, vegetation and loot are excluded.
        removable={'minecraft:'+n for n in ('light_blue_wool','gray_wool','blue_wool','brown_wool',
            'cyan_wool','light_gray_wool','blue_terracotta','magenta_terracotta','melon','glass','oak_planks','nether_bricks')}
        old_shapes={'framedblocks:framed_sloped_stairs','framedblocks:framed_fence','framedblocks:framed_gate','framedblocks:framed_corner_slope'}
        for s in specifications():
            for p in cells(s['bounds']):
                if get(self.view.block(p),'Name') in removable|old_shapes:
                    self.removed.add(p)
        for p in self.removed:self.put(p,state('air'))
        for s in specifications():
            self.spec=s
            if s['kind']=='truck':self.truck(s['variant'])
            elif s['kind']=='bus':self.bus(s['variant'])
            elif s['kind']=='car':self.car()
            else:
                # Dismantle the old floating pile into a grounded crushed roof
                # beside the lower shells, with no unsupported upper volume.
                for u in range(3):
                    for v in range(2):self.top(u,0,v,'blue_terracotta',(3,6,9,5),role='grounded crushed roof')
                self.vehicles.append(dict(**s,flattened=True))
        self.litter()
        self.validate()
        # Omit no-op air edits to keep the recovery journal precise.
        for p in list(self.edits):
            if self.edits[p]==self.view.block(p) and self.bes.get(p)==self.view.entities.get(p):
                self.edits.pop(p);self.bes.pop(p,None)
        return self

    def litter(self):
        # Authored clusters at the rear/service sides of parked vehicles.
        # Main longitudinal lanes between parking pads remain clear.
        for name,p in [('sfz_laji_4',(-4345,69,2522)),('sfz_laji',(-4345,69,2524)),
                       ('sfz_laji_4',(-4307,69,2551)),('sfz_laji',(-4307,69,2553)),
                       ('sfz_laji',(-4284,69,2549)),('sfz_laji_4',(-4284,69,2554)),
                       ('sfz_laji',(-4225,69,2563)),('sfz_laji_4',(-4225,69,2565))]:
            boxes=self.visual_boxes(name,p,'north')
            bottom=min(b[1] for b in boxes)
            assert abs(bottom-p[1])<.006,('Floating litter model',name,bottom,p)
            # Selected small models must fit their cell and have a full support.
            assert all(p[0]-.004<=b[0]<=b[3]<=p[0]+1.004 and p[2]-.004<=b[2]<=b[5]<=p[2]+1.004 for b in boxes)
            for box in boxes:
                for x,z in itertools.product((box[0]+.0001,box[3]-.0001),(box[2]+.0001,box[5]-.0001)):
                    below=(math.floor(x),p[1]-1,math.floor(z))
                    assert get(self.view.block(below),'Name') in {'minecraft:dirt','minecraft:grass_block','minecraft:gravel','minecraft:sand','minecraft:soul_sand'},('Litter support',below)
                    assert get(self.current((below[0],p[1],below[2])),'Name') in AIR,('Litter overlaps scenery',name,p,below)
            self.allowed.add(p)
            Plan.decor(self,name,p,'north')
            self.props.append(dict(id=name,pos=p,model_bounds=boxes,role='refuse from stripping the adjacent vehicle'))

    def validate(self, specs=None, expected_groups=16):
        specs = specifications() if specs is None else specs
        for p,(face,depths) in self.geometry.items():
            if face:
                be=self.bes[p]
                assert get(be,'face')==FACES[face]
                assert get(be,'offsets')==sum((16-d)<<(i*5) for i,d in enumerate(depths))
                assert tuple(get(be,k) for k in ('x','y','z'))==p
        # Check the intersection of actual deformed faces on a 1/16 grid.
        cache={}
        def contains(p,point):
            face,ds=self.geometry[p]
            if face is None:return True
            x,y,z=point;a,b,c,d=ds
            if face=='up':return y<=((1-x)*(1-z)*a+(1-x)*z*b+x*z*c+x*(1-z)*d)/16+1e-8
            if face=='down':return y>=1-((1-x)*z*a+(1-x)*(1-z)*b+x*(1-z)*c+x*z*d)/16-1e-8
            if len(set(ds))==1:
                depth=a/16
                return dict(west=x>=1-depth-1e-8,east=x<=depth+1e-8,north=z>=1-depth-1e-8,south=z<=depth+1e-8)[face]
            assert face in ('east','west','north','south') and a==d and b==c
            depth=((1-y)*b+y*a)/16
            return dict(east=x<=depth+1e-8,west=x>=1-depth-1e-8,
                        south=z<=depth+1e-8,north=z>=1-depth-1e-8)[face]
        def mask(p,axis,high):
            key=p,axis,high
            if key not in cache:
                value=0;other=[i for i in range(3) if i!=axis]
                for i,j in itertools.product(range(16),repeat=2):
                    point=[0.,0.,0.];point[axis]=float(high)
                    point[other[0]],point[other[1]]=(i+.5)/16,(j+.5)/16
                    if contains(p,point):value|=1<<(16*i+j)
                cache[key]=value
            return cache[key]
        for s in specs:
            if s['kind']=='scrap':continue  # The crushed panels lie beside two separate cars.
            bounds=set(cells(s['bounds']))
            nodes={p for p in self.geometry if p in bounds}
            seen={next(iter(nodes))};todo=list(seen)
            while todo:
                p=todo.pop()
                for delta in ((1,0,0),(-1,0,0),(0,1,0),(0,-1,0),(0,0,1),(0,0,-1)):
                    q=tuple(a+b for a,b in zip(p,delta))
                    if q in nodes and q not in seen:
                        axis=next(i for i,d in enumerate(delta) if d)
                        if mask(p,axis,delta[axis]>0)&mask(q,axis,delta[axis]<0):
                            seen.add(q);todo.append(q)
            assert seen==nodes,('Detached vehicle geometry',s,[(p,self.roles[p]) for p in sorted(nodes-seen)])
        assert len(self.vehicles)==expected_groups


def run(apply=False, *, plan_factory=Cemetery, backup_prefix='vehicle-cemetery-', survey_sha=SURVEY):
    with locked(WORLD):
        before=manifest(WORLD)
        plan=plan_factory(WorldView(WORLD)).build()
        for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
        BACKUPS.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='vehicle-cemetery-stage-',dir=BACKUPS) as tmp:
            stage=Path(tmp);paths,chunks=stage_plan(plan,stage)
            halo=add_light_halo(plan,stage,paths,chunks)
            original={p:digest(Path(p)) for p in paths}
            staged={p:digest(stage/Path(p).name) for p in paths}
            report=dict(world=str(WORLD),cells=len(plan.edits),framed_shapes=len(plan.bes),
                block_chunks=len(chunks),light_only_chunks=len(halo),vehicles=plan.vehicles,
                litter=plan.props,roles=dict(Counter(plan.roles.values())),survey_sha256=survey_sha,
                validation='NBT round-trip, every block and entity, all data outside journal, untouched chunk bytes, full-world file manifest',
                applied=False,game_tested=False,template_updated=False)
            if hasattr(plan,'audit_before'):
                report.update(whole_yard_audit_before=plan.audit_before,whole_yard_audit_after=plan.audit_after)
            assert manifest(WORLD)==before
            brief=lambda: {k:v for k,v in report.items() if k not in ('world_files_before','vehicles','litter','whole_yard_audit_before')}
            print('DRY_RUN_VERIFIED',json.dumps(brief()),flush=True)
            if not apply:return report
            backup=BACKUPS/datetime.now().strftime(backup_prefix+'%Y%m%d-%H%M%S')
            backup.mkdir();(backup/'region').mkdir()
            for p in paths:
                assert digest(Path(p))==hashlib.sha256(plan.view.regions[Path(p)]).hexdigest()
                shutil.copy2(p,backup/'region'/Path(p).name)
                assert digest(backup/'region'/Path(p).name)==original[p]
            journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            report.update(backup=str(backup),original_sha256=original,final_sha256=staged,world_files_before=before)
            receipt=backup/'report.json';receipt.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
            replaced=[]
            try:
                assert manifest(WORLD)==before
                for p in sorted(paths):atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                assert all(digest(Path(p))==sha for p,sha in staged.items())
                live=WorldView(WORLD)
                for p,b in plan.edits.items():assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),('Live mismatch',p)
                expected=dict(before);expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in staged.items()})
                assert manifest(WORLD)==expected
                report.update(applied=True,unchanged_world_files_verified=len(before)-len(paths))
                receipt.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
            except BaseException:
                for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD)==before
                raise
            print('APPLIED_AND_VERIFIED',json.dumps(brief()),flush=True)
            return report


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
