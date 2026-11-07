"""Abandoned farm in the southern Kishka bowl. Dry run first; --apply publishes safely."""
import argparse, math, itertools, json, gzip, hashlib, shutil, tempfile
from datetime import datetime, timezone
from pathlib import Path
from dress_agroprom import BACKUPS, digest, stage_plan
from nbtlib import read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest
from collections import Counter
from dress_agroprom import WorldView, INSTANCE, Plan, AIR, PLANTS, NATURAL, state, HORIZONTAL, unpacked_position
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get
WORLD=INSTANCE/'saves/projecty-world'
BOUNDS=(-2900,-2700,53,80,3835,3940)

class Farm(Plan):
    model=OfficePlan.model
    visual_boxes=OfficePlan.visual_boxes
    def __init__(self,v):
        super().__init__(v); self.models={};self.boxes=[];self.routes=[];self.groups=[];self.buildings=[]
    def put(self,q,b,entity=None):
        x,y,z=q;a,c,d,e,f,g=BOUNDS
        assert a<=x<=c and d<=y<=e and f<=z<=g, ('outside',q)
        old=get(self.view.block(q),'Name')
        assert q not in self.view.entities or (old.startswith('framedblocks:') and self.view.natural(q)), ('existing BE',q)
        # Existing roads, shelters and terrain sculpture are preserved.
        assert old in NATURAL|AIR|PLANTS or (old.startswith('framedblocks:') and self.view.natural(q)) or old.endswith(('_wood','_log','_leaves')),('protected source',q,old)
        self.edits[q]=b;self.bes.pop(q,None)
        if entity:self.bes[q]=entity
    def block(self,x,y,z,n,**p):self.put((x,y,z),state(n,**p))
    def pad(self,x,z,w,d,y):
        for xx in range(x,x+w):
            for zz in range(z,z+d):
                ground=self.view.surface(xx,zz)[0]
                assert ground<=y+2,('pad terrain',xx,zz,ground,y)
                for yy in range(ground+1,y):self.block(xx,yy,zz,'cobblestone')
                self.block(xx,y,zz,'mossy_cobblestone' if (xx+zz)%11==0 else 'stone_bricks')
                for yy in range(y+1,y+12):
                    n=get(self.view.block((xx,yy,zz)),'Name')
                    assert n in AIR|PLANTS, ('preserve trees and architecture',xx,yy,zz,n)
                    if n not in AIR:self.block(xx,yy,zz,'air')
    def building(self,label,x,z,w,d,y,h,wood=False,barn=False):
        self.pad(x,z,w,d,y)
        wall='spruce_planks' if wood else 'bricks'
        for xx in range(x,x+w):
            for zz in range(z,z+d):
                if xx in (x,x+w-1) or zz in (z,z+d-1):
                    for yy in range(y+1,y+h+1):
                        n=wall
                        if yy==y+1:n='mossy_stone_bricks'
                        elif not wood and (xx*7+zz*11+yy)%23==0:n='cracked_stone_bricks'
                        self.block(xx,yy,zz,n)
        mid=x+w//2
        for zz in (z,z+d-1):
            for xx in range(mid-1,mid+2):
                for yy in range(y+1,y+(5 if barn else 4)):self.block(xx,yy,zz,'air')
        # Long side windows; missing panes and board repairs make the decay legible.
        for xx in range(x+3,x+w-2,5):
            for zz in (z,z+d-1):
                if abs(xx-mid)<3:continue
                for yy in (y+2,y+3):self.block(xx,yy,zz,'air' if (xx+yy)%3 else 'glass')
        # Roof ridge runs along X; slab half steps, continuous gable infill.
        for xx in range(x-1,x+w+1):
            for zz in range(z-1,z+d+1):
                step=max(0,min(zz-z,z+d-1-zz));ry=y+h+1+step//2
                broken=barn and x+3<=xx<=x+7 and z+2<=zz<=z+5
                if not broken:self.block(xx,ry,zz,'deepslate_tile_slab',type='top' if step%2 else 'bottom',waterlogged='false')
                if xx in (x,x+w-1):
                    for yy in range(y+h+1,ry):self.block(xx,yy,zz,wall)
        for xx in range(x+2,x+w-1,5):
            for zz in range(z+1,z+d-1):self.block(xx,y+h,zz,'spruce_wood',axis='z')
        # Ground-level approaches: three blocks of clear working width.
        for zz in list(range(z-4,z))+list(range(z+d,z+d+4)):
            for xx in range(mid-1,mid+2):
                ground=self.view.surface(xx,zz)[0]
                assert abs(ground-y)<=2,('entrance gradient',label,ground,y)
                for yy in range(min(ground,y),y):self.block(xx,yy,zz,'cobblestone')
                self.block(xx,y,zz,'gravel')
                for yy in (y+1,y+2,y+3):self.block(xx,yy,zz,'air')
        self.routes.append((label,y+1,[(xx,zz) for xx in range(mid-1,mid+2) for zz in range(z-3,z+d+3)]))
        self.buildings.append(dict(label=label,bounds=[x,x+w-1,y,y+h+1+d//4,z,z+d-1],entrances=[[mid,y+1,z],[mid,y+1,z+d-1]],action='enter from yard, work along sides, leave central aisle clear'))
    def prop(self,name,q,facing='north',role='floor traces'):
        boxes=self.visual_boxes(name,q,facing)
        for box in boxes:
            for cell in itertools.product(*(range(math.floor(box[i]+1e-5),math.ceil(box[i+3]-1e-5)) for i in range(3))):
                assert get(self.current(cell),'Name') in AIR,('visual obstruction',name,q,cell,get(self.current(cell),'Name'))
            for b,n,p in self.boxes:assert not intersects(box,b),('props intersect',name,n,q,p)
        bottom=min(b[1] for b in boxes)
        assert abs(bottom-q[1])<.03,('model ground contact',name,bottom,q)
        assert get(self.current((q[0],q[1]-1,q[2])),'Name') not in AIR,('unsupported',name,q)
        Plan.decor(self,name,q,facing)
        self.boxes.extend((b,name,q) for b in boxes)
        self.groups.append(dict(id=name,pos=q,facing=facing,role=role,visual_bounds=boxes,source='installed model and shape_cache_v1'))
    def fence(self,x,z,w,d,y):
        # Precomputed connections; leave a four-wide gate in the south side.
        mid=x+w//2
        cells={(xx,zz) for xx in range(x,x+w) for zz in range(z,z+d) if (xx in (x,x+w-1) or zz in (z,z+d-1)) and not(zz==z+d-1 and abs(xx-mid)<3)}
        for xx,zz in cells:
            ground=self.view.surface(xx,zz)[0]
            if abs(ground-y)>1 or get(self.current((xx,ground+1,zz)),'Name') not in AIR:continue
            self.block(xx,ground+1,zz,'spruce_fence',waterlogged='false',**{n:str((xx+dx,zz+dz) in cells).lower() for n,dx,dz in [('north',0,-1),('south',0,1),('east',1,0),('west',-1,0)]})
    def build(self):
        self.building('Коровник и сеновал',-2895,3870,31,15,58,5,barn=True)
        self.building('Дом управляющего / привал',-2756,3851,17,13,57,4,wood=True)
        self.building('Склад кормов',-2735,3881,21,13,57,4,barn=True)
        self.building('Ремонтная мастерская',-2848,3920,19,11,58,4)
        # Stall bays on both sides of the cowhouse's 3m longitudinal cross aisle.
        for xx in (-2892,-2887,-2875,-2870):
            for zz in range(3873,3882):
                if zz in (3877,3878):continue
                self.block(xx,59,zz,'spruce_fence',north='true',south='true',east='false',west='false',waterlogged='false')
        for xx in range(-2891,-2885):
            for zz in (3872,3882):self.block(xx,59,zz,'hay_block',axis='y')
        for xx in range(-2873,-2868):
            self.block(xx,59,3872,'hay_block',axis='y')
            if xx%2:self.block(xx,60,3872,'hay_block',axis='y')
        # Dedicated hay loft at one end, supported by beams; ladder from the side bay.
        for xx in range(-2893,-2885):
            for zz in range(3872,3883):self.block(xx,62,zz,'spruce_planks')
        for yy in range(59,62):self.block(-2886,yy,3881,'spruce_wood',axis='y')
        for yy in range(59,63):self.block(-2885,yy,3881,'ladder',facing='east',waterlogged='false')
        self.block(-2891,63,3873,'hay_block',axis='y')
        # Storage follows walls, not the receiving aisle.
        for xx in (-2732,-2729,-2719,-2716):
            for zz in (3883,3891):self.block(xx,58,zz,'hay_block',axis='y')
        for xx in range(-2732,-2728):self.block(xx,59,3883,'hay_block',axis='y')
        # Farmhouse: stove/chimney, sleeping alcove, simple work surface and benches.
        for yy in range(58,66):self.block(-2753,yy,3854,'bricks')
        for xx in range(-2753,-2750):self.block(xx,58,3860,'spruce_planks')
        for xx in range(-2745,-2742):self.block(xx,58,3854,'spruce_slab',type='bottom',waterlogged='false')
        # Yard well, curb fully supported, dry stone opening (no new fluid simulation).
        for xx in range(-2771,-2766):
            for zz in range(3884,3889):
                ground=self.view.surface(xx,zz)[0]
                if xx in (-2771,-2767) or zz in (3884,3888):self.block(xx,ground+1,zz,'mossy_cobblestone')
        for xx in (-2771,-2767):
            for yy in range(59,62):self.block(xx,yy,3886,'spruce_wood',axis='y')
        for xx in range(-2772,-2765):self.block(xx,62,3886,'spruce_slab',type='bottom',waterlogged='false')
        self.fence(-2844,3864,30,23,57)
        # Four remnant rows; dead soil alternates with sparse, overgrown ridges.
        for xx in range(-2830,-2805):
            for zz in range(3839,3855):
                if xx%4<2:
                    ground,n=self.view.surface(xx,zz)
                    if n=='minecraft:grass_block':
                        self.block(xx,ground,zz,'coarse_dirt')
                        if (xx*7+zz)%9==0 and get(self.current((xx,ground+1,zz)),'Name') in AIR:self.block(xx,ground+1,zz,'dead_bush')
        # Clustered debris: packing, discarded bottles and repair waste, kept away from aisles.
        groups=[('cowhouse',59,[(-2890,3875),(-2889,3880),(-2871,3881),(-2869,3875)]),('home',58,[(-2753,3857),(-2751,3861),(-2742,3860),(-2743,3857)]),('feed',58,[(-2731,3886),(-2730,3889),(-2717,3885),(-2718,3889)]),('repair',59,[(-2845,3923),(-2844,3927),(-2832,3923),(-2832,3927)])]
        names=['sfz_laji','sfz_shuipinglaji','sfz_laji_4','sfz_sanluodebaozhi']
        for label,y,coords in groups:
            for i,(xx,zz) in enumerate(coords):self.prop(names[i],(xx,y,zz),role=label+': packaging and work remnants along walls')
        for name,q,role in [('sfz_zhixiang',(-2730,58,3885),'feed receiving packaging'),('sfz_youtong',(-2845,59,3925),'repair fluids by west wall'),('sfz_zhixiang',(-2832,59,3925),'spare parts by east wall'),('sfz_zhixiang',(-2753,58,3862),'household supplies by stove')]:self.prop(name,q,role=role)
        # Repair canopy is joined to the workshop eave, with posts at its outer edge.
        for xx in range(-2848,-2842):
            for zz in range(3931,3936):self.block(xx,62,zz,'spruce_slab',type='bottom',waterlogged='false')
        for xx in (-2848,-2843):
            ground=self.view.surface(xx,3935)[0]
            for yy in range(ground+1,62):self.block(xx,yy,3935,'spruce_wood',axis='y')
        # Worn approaches follow original ground; no road or existing prop is overwritten.
        lines=[(-2880,3889,-2880,3904),(-2748,3868,-2748,3902),(-2748,3902,-2725,3902),(-2725,3898,-2725,3902),(-2839,3910,-2839,3916)]
        for x1,z1,x2,z2 in lines:
            for t in range(max(abs(x2-x1),abs(z2-z1))+1):
                xx=x1+(1 if x2>x1 else -1 if x2<x1 else 0)*t
                zz=z1+(1 if z2>z1 else -1 if z2<z1 else 0)*t
                for dx,dz in ((0,0),(1,0),(0,1)):
                    ground,n=self.view.surface(xx+dx,zz+dz);q=(xx+dx,ground,zz+dz)
                    if n=='minecraft:grass_block' and get(self.current((q[0],q[1]+1,q[2])),'Name') in AIR and q not in self.edits:self.put(q,state('coarse_dirt' if (xx+zz)%5 else 'gravel'))
        self.validate_farm()
        self.jar.close()
        return self
    def validate_farm(self):
        for label,y,points in self.routes:
            for x,z in points:
                body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
                for yy in (y,y+1):assert get(self.current((x,yy,z)),'Name') in AIR,('route blocked',label,x,yy,z)
                assert get(self.current((x,y-1,z)),'Name') not in AIR,('route unsupported',label,x,z)
                for b,n,p in self.boxes:assert not intersects(body,b),('route decor',label,n,p)
        # Conservative exact-source snapshot for every replaced block; BE are refused by put.
        self.edits={q:b for q,b in self.edits.items() if b!=self.view.block(q) or q in self.bes}


def run(apply=False):
    with locked(WORLD):
        for receipt in BACKUPS.glob('kishka-south-farm-*/report.json'):
            prior=json.loads(receipt.read_text(encoding='utf8'))
            if prior.get('applied') and not all(digest(Path(raw))==sha for raw,sha in prior['original_sha256'].items()):
                raise RuntimeError('Farm already applied; use its journal for selective revision: '+str(receipt))
        v=WorldView(WORLD);p=Farm(v).build()
        for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root, 'NBT round-trip'
        BACKUPS.mkdir(parents=True,exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='kishka-south-farm-stage-',dir=BACKUPS) as folder:
            stage=Path(folder);paths,chunks=stage_plan(p,stage);halo=add_light_halo(p,stage,paths,chunks)
            summary=dict(world=str(WORLD),cells=len(p.edits),geometry_chunks=len(chunks),light_only_chunks=len(halo),regions=sorted(paths),centre=[-2790,58,3910],applied=False,game_tested=False,template_updated=False,buildings=p.buildings, props=p.groups, checked_routes=len(p.routes), bounds=BOUNDS)
            print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in {'props','buildings'}}),flush=True)
            if not apply:return summary
            before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
            backup=BACKUPS/('kishka-south-farm-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup/'region').mkdir(parents=True)
            originals={raw:hashlib.sha256(v.regions[Path(raw)]).hexdigest() for raw in paths}
            final={raw:digest(stage/Path(raw).name) for raw in paths}
            for raw in sorted(paths):
                assert digest(Path(raw))==originals[raw], ('Source changed',raw)
                shutil.copy2(raw,backup/'region'/Path(raw).name)
                assert digest(backup/'region'/Path(raw).name)==originals[raw]
            journal=[dict(pos=q,before=v.block(q),after=b,before_entity=v.entities.get(q),after_entity=p.bes.get(q)) for q,b in sorted(p.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            summary.update(backup=str(backup),original_sha256=originals,final_sha256=final)
            report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            replaced=[]
            try:
                assert manifest(WORLD)==before and manifest(INSTANCE/'projecty/projecty-world')==template
                for raw in sorted(paths):atomic_copy(stage/Path(raw).name,Path(raw));replaced.append(raw)
                live=WorldView(WORLD)
                for q,b in p.edits.items():assert live.block(q)==b and live.entities.get(q)==p.bes.get(q), ('Live mismatch',q)
                expected=dict(before);expected.update({Path(raw).relative_to(WORLD).as_posix():sha for raw,sha in final.items()})
                assert manifest(WORLD)==expected, 'Unexpected world file changed'
                assert manifest(INSTANCE/'projecty/projecty-world')==template, 'Template changed'
                summary.update(applied=True,template_unchanged=True)
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before, 'Rollback mismatch'
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in {'props','buildings'}}),flush=True)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--apply',action='store_true');run(p.parse_args().apply)




