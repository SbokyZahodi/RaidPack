"""Cordon southern checkpoint: surveyed offline reconstruction and raid expansion.

Dry-run first. Sample is the finished ammunition store and a short perimeter bay.
The second pass extends the inspected construction to the remaining compound.
All writes use an exclusive world lock, staged MCA verification and rollback.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import math
import subprocess
import tempfile
import tomllib
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, inside, stage_plan, state
from dress_nii_offices import OfficePlan, intersects
from upgrade_svalka_west import West
from smooth_terrain import framed_be
from nbtlib import get, get_list, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy
from raid_infill import bump_stamps

ROOT = Path(__file__).resolve().parents[3]
WORLD = INSTANCE / 'saves/projecty-world'
TEMPLATE = INSTANCE / 'projecty/projecty-world'
BACKUPS = ROOT / '_dev/backups'
LOCAL = ROOT / '_dev/tools/bluemap/.local'
BOUNDS = (-4394, -4276, 74, 91, 4164, 4278)
FACES = dict(down=0, up=1, north=2, south=3, west=4, east=5)


class Checkpoint(West):
    def __init__(self, view):
        OfficePlan.__init__(self, view)
        self.group = ''
        self.features = Counter()
        self.routes = []
        self.support_cards = []
        self.roofs = []
        self.containers = []
        self.bounds = [BOUNDS]
        self.protected = {}
        for x, z in itertools.product(range(-4394, -4275, 16), range(4164, 4279, 16)):
            view.root(x, z)
        # The two original inventories and their supporting blocks remain exact.
        for q, be in list(view.entities.items()):
            if get(be, 'id') == 'minecraft:chest' and self.in_bounds(q):
                for p in (q, (q[0], q[1]-1, q[2])):
                    self.protected[p] = (copy.deepcopy(view.block(p)), copy.deepcopy(view.entities.get(p)))
        cfg = tomllib.loads((INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8-sig'))
        self.allowed_loot = {n if ':' in n else 'zcraft_decorations:'+n for n in cfg['decorCrateBlocks']}

    def in_bounds(self, q):
        a,b,c,d,e,f = BOUNDS
        return a <= q[0] <= b and c <= q[1] <= d and e <= q[2] <= f

    def put(self, q, block, entity=None):
        assert self.in_bounds(q), ('outside checkpoint', q)
        old = self.view.block(q)
        assert not any(get(old,'Name').endswith(s) for s in ('_wood','_log','_leaves')), ('retain trees', q)
        if q in self.protected:
            assert block == self.protected[q][0] and entity == self.protected[q][1], ('retain inventory/support', q)
        be = self.view.entities.get(q)
        assert not be or get(be,'id').startswith(('framedblocks:', 'minecraft:sign', 'minecraft:bed')) or q in self.protected, ('unexpected BE', q)
        self.edits.pop(q, None)
        self.bes.pop(q, None)
        if old == block and be == entity:
            return
        self.edits[q] = copy.deepcopy(block)
        if entity is not None:
            self.bes[q] = copy.deepcopy(entity)

    def b(self, x,y,z,name,**props):
        q = x,y,z
        if q in self.protected:
            # Architecture conforms around the retained inventory plinths.
            return
        self.put(q, state(name,**props))

    def fill(self, box, name, **props):
        a,b,c,d,e,f = box
        assert a <= b and c <= d and e <= f
        for x,y,z in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
            self.b(x,y,z,name,**props)

    def clear(self, box):
        self.fill(box, 'air')

    def shape(self, q, material, face='up', depths=(4,4,4,4)):
        assert all(0 <= n <= 16 for n in depths) and max(depths) > 0
        be = framed_be(*q, 'minecraft:'+material)
        be.update(id=(8,'framedblocks:framed_collapsible_block'), face=(3,FACES[face]),
                  offsets=(3,sum((16-n) << (5*i) for i,n in enumerate(depths))))
        self.put(q,state('framedblocks:framed_collapsible_block',face=face,solid='true',
                         waterlogged='false',rot_split_line='false'),be)

    def post(self,x,y,z,axis='y'):
        be = framed_be(x,y,z,'minecraft:gray_terracotta')
        self.put((x,y,z),state('framedblocks:framed_post',axis=axis,solid='true',waterlogged='false'),be)

    def shell(self, label, box, top, material='bricks'):
        a,b,c,d=box
        self.group=label
        self.clear((a,b,75,90,c,d))
        self.fill((a,b,74,74,c,d),'smooth_stone')
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            if x not in (a,b) and z not in (c,d):continue
            for y in range(75,top+1):
                n = 'gray_terracotta' if y in (75,top) else material
                # Rain damage follows the bottom of the north-facing masonry.
                if y==75 and z==c and x in (a+1,a+2): n='cracked_stone_bricks'
                self.b(x,y,z,n)
        self.features[label]=1

    def window(self,x,y,z,axis='x',width=2):
        for i in range(width):
            xx,zz=(x+i,z) if axis=='x' else (x,z+i)
            for yy in (y,y+1):
                self.b(xx,yy,zz,'glass_pane',north=str(axis=='z').lower(),south=str(axis=='z').lower(),
                       east=str(axis=='x').lower(),west=str(axis=='x').lower(),waterlogged='false')
            self.b(xx,y-1,zz,'gray_terracotta')

    def doorway(self,x,z,side,width=2,height=3):
        for i in range(width):
            xx,zz=(x+i,z) if side in ('north','south') else (x,z+i)
            for y in range(75,75+height):self.b(xx,y,zz,'air')

    def roof(self,label,box,eave,material='cyan_terracotta',axis='z'):
        a,b,c,d=box
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            lo,hi,t=(a,b+1,x) if axis=='z' else (c,d+1,z)
            h0=16*eave+4+4*min(t-lo,hi-t)
            h1=16*eave+4+4*min(t+1-lo,hi-t-1)
            hs=(h0,h0,h1,h1) if axis=='z' else (h0,h1,h1,h0)
            for y in range(eave,math.ceil(max(hs)/16)):
                ds=tuple(max(0,min(16,h-16*y)) for h in hs)
                if min(ds)==16:self.b(x,y,z,material)
                elif max(ds)>0:self.shape((x,y,z),material,depths=ds)
        self.roofs.append(dict(label=label,box=box,eave=eave,material=material,axis=axis))

    def canopy(self,box,y):
        a,b,c,d=box
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            self.shape((x,y,z),'cyan_terracotta',depths=(3,)*4)
        for x,z in ((a,c),(b,c),(a,d),(b,d)):
            for yy in range(75,y):self.post(x,yy,z)

    def prop(self,n,p,facing='south',**kwargs):
        self.decor(n,p,facing,**kwargs)

    def loot(self,n,p,facing,category,use):
        assert 'zcraft_decorations:'+n in self.allowed_loot, ('disabled loot container',n)
        self.prop(n,p,facing)
        self.containers.append(dict(id=n,pos=p,facing=facing,category=category,use=use,group=self.group))

    def clutter(self,points):
        for i,p in enumerate(points):
            self.prop(('sfz_laji_4','sfz_shuipinglaji','sfz_laji_5','sfz_laji_3')[i%4],p,'south')

    def fence(self,axis,fixed,start,end):
        for t in range(start,end+1):
            x,z=(t,fixed) if axis=='x' else (fixed,t)
            for y in range(75,91):self.b(x,y,z,'air')
            # Keep the old continuous foundation. Panel mesh is 1m per module.
            self.b(x,74,z,'gray_terracotta')
            corner=t in (start,end)
            for y in range(75,78):
                if corner:
                    self.shape((x,y,z),'gray_terracotta',face='north' if axis=='x' else 'west',depths=(6,)*4)
                else:
                    self.b(x,y,z,'zcraft_decorations:'+('sovitwalltop' if y==77 else 'sovitwallbot'),facing='north' if axis=='x' else 'east')
        self.features['perimeter_modules']+=end-start+1

    def sample(self):
        self.shell('ammunition store',(-4371,-4356,4186,4200),78)
        # Reinforced blank west wall; a vent and modest barred windows at the rear.
        self.doorway(-4356,4192,'east',3)
        self.window(-4368,76,4200,'x',2)
        self.window(-4363,76,4186,'x',2)
        self.roof('ammunition store',(-4372,-4355,4185,4201),79)
        self.fill((-4355,-4351,74,74,4190,4197),'smooth_stone')
        self.canopy((-4355,-4351,4190,4197),78)
        self.group='ammunition store: north/south stock rows and west issue bench'
        for x in (-4368,-4364,-4360):
            self.loot('sfz_csdanyaoxiang',(x,75,4188),'south','ammo',(x,4189))
        for x in (-4368,-4364):
            self.loot('sfz_csdanyaoxiang',(x,75,4198),'north','ammo',(x,4197))
        self.loot('sfz_qiangguizi',(-4370,75,4190),'east','weapon',(-4368,4190))
        self.loot('sfz_cangkuxiangzi',(-4370,75,4195),'east','supply',(-4368,4195))
        self.prop('sfz_zhuozi_4',(-4361,75,4197),'south')
        self.loot('sfz_gongjuxiang',(-4358,75,4188),'south','tool',(-4358,4189))
        self.clutter([(-4369,75,4189),(-4366,75,4189),(-4369,75,4197),(-4368,75,4193),(-4357,75,4188)])
        self.group='loading apron: dispatch stock at the edge, clear doorway and truck approach'
        self.loot('sfz_cangkuxiangzi',(-4353,75,4196),'north','supply',(-4353,4195))
        self.clutter([(-4354,75,4190),(-4352,75,4191)])
        self.route('ammunition store: door to each stock row',75,(-4370,-4351,4187,4199),(-4354,4193),
                   [c['use'] for c in self.containers])
        self.fence('z',-4393,4190,4202)
        return self

    def build(self):
        self.group='perimeter: retained footprint, thinner worn precast panels'
        for axis,fixed,start,end in [('z',-4393,4167,4277),('z',-4277,4167,4277),('x',4277,-4393,-4277)]:
            self.fence(axis,fixed,start,end)
        # Open the obsolete yellow placeholder gate, leaving the approach usable.
        self.clear((-4338,-4330,75,89,4164,4166))
        # Main brick service building: original long footprint and roof identity.
        self.shell('service barrack',(-4318,-4305,4196,4228),78)
        self.doorway(-4318,4207,'west',3)
        self.doorway(-4311,4196,'north',2)
        for z in (4202,4213,4222):
            self.window(-4318,76,z,'z',2)
            self.window(-4305,76,z,'z',2)
        self.roof('service barrack',(-4319,-4304,4195,4229),79,'nether_bricks')
        self.fill((-4317,-4306,75,78,4216,4216),'bricks')
        self.fill((-4313,-4311,75,77,4216,4216),'air')
        self.group='service barrack: repair along east wall, reception and medical stock at entry'
        for z in (4204,4210):
            self.prop('sfz_zhuozi_4',(-4307,75,z),'west')
            self.loot('sfz_gongjuxiang',(-4307,75,z+3),'west','tool',(-4309,z+3))
        self.loot('sfz_yiliaoxiangzi',(-4316,75,4198),'east','medical',(-4314,4198))
        self.loot('sfz_peijianxiang',(-4316,75,4214),'east','tool',(-4314,4214))
        self.prop('sfz_huojia',(-4306,75,4219),'west')
        self.loot('sfz_cangkuxiangzi',(-4307,75,4226),'north','supply',(-4307,4224))
        self.prop('sfz_zhuozi_4',(-4315,75,4224),'south')
        self.prop('sfz_dengzi',(-4315,75,4226),'north')
        self.clutter([(-4316,75,4201),(-4310,75,4205),(-4310,75,4213),(-4316,75,4227),(-4313,75,4219),(-4308,75,4220)])
        self.route('service barrack: entry to work and stores',75,(-4319,-4306,4197,4227),(-4319,4208),
                   [(-4314,4198),(-4309,4206),(-4309,4212),(-4314,4214),(-4307,4224),(-4315,4222)])
        # Former flat box: two roof volumes, a narrower rear sleeping wing.
        self.shell('garrison block',(-4388,-4357,4222,4245),78,'bricks')
        self.doorway(-4357,4226,'east',3)
        self.doorway(-4379,4222,'north',3)
        for x in (-4385,-4378,-4371,-4364):self.window(x,76,4222,'x',2)
        for z in (4226,4234,4240):self.window(-4388,76,z,'z',2)
        for x in (-4384,-4376,-4368,-4361):self.window(x,76,4245,'x',2)
        self.roof('garrison main',(-4389,-4374,4221,4246),79,axis='z')
        self.roof('garrison sleeping wing',(-4373,-4356,4221,4246),79,axis='z')
        self.fill((-4374,-4374,75,78,4223,4244),'bricks')
        self.fill((-4374,-4374,75,77,4226,4228),'air')
        self.fill((-4373,-4358,75,78,4235,4235),'bricks')
        self.fill((-4362,-4360,75,77,4235,4235),'air')
        self.group='garrison: briefing west, quartermaster front east, rest in rear east wing'
        for z in (4228,4236):
            self.prop('sfz_zhuozi_4',(-4382,75,z),'south')
            self.prop('sfz_dengzi',(-4382,75,z+2),'north')
        self.prop('sfz_huojia',(-4387,75,4243),'east')
        self.loot('zi_liao_xiang_1',(-4386,75,4224),'south','archive',(-4386,4226))
        self.loot('sfz_yiliaoxiangzi',(-4376,75,4224),'south','medical',(-4376,4226))
        for x in (-4371,-4367,-4363):
            self.prop('sfz_mubanchuang',(x,75,4237),'south')
            self.loot('sfz_xlx_1',(x,75,4243),'north','personal',(x,4241))
        self.loot('sfz_cangkuxiangzi',(-4371,75,4224),'south','supply',(-4371,4226))
        self.prop('sfz_huojia',(-4366,75,4223),'south')
        self.prop('sfz_zhuozi_4',(-4365,75,4231),'south')
        self.clutter([(-4387,75,4225),(-4385,75,4239),(-4376,75,4243),(-4370,75,4228),(-4363,75,4233),(-4359,75,4237),(-4369,75,4241)])
        self.route('garrison: east entrance to briefing, issue and sleeping',75,(-4387,-4357,4223,4244),(-4357,4227),
                   [(-4386,4226),(-4382,4226),(-4376,4226),(-4371,4226),(-4363,4239),(-4367,4241),(-4371,4241),(-4359,4232)])
        # Two recognisable gate houses in place of gold-edged block towers.
        self.shell('west guardroom',(-4353,-4344,4169,4179),78)
        self.doorway(-4344,4175,'east',2)
        self.window(-4351,76,4169,'x',3)
        self.window(-4344,76,4170,'z',2)
        self.roof('west guardroom',(-4354,-4343,4168,4180),79)
        self.group='west guardroom: observe road, desk and emergency kit'
        self.prop('sfz_zhuozi_4',(-4350,75,4171),'north')
        self.prop('sfz_dengzi',(-4350,75,4173),'north')
        self.loot('sfz_yiliaoxiangzi',(-4352,75,4177),'east','medical',(-4350,4177))
        self.clutter([(-4352,75,4170),(-4352,75,4174),(-4346,75,4177)])
        self.route('west guardroom: door to observation and first aid',75,(-4352,-4344,4170,4178),(-4344,4175),[(-4350,4174),(-4350,4177)])
        self.shell('east guardhouse',(-4329,-4312,4175,4188),78)
        self.fill((-4330,-4311,79,90,4174,4189),'air')
        self.doorway(-4329,4182,'west',2)
        self.doorway(-4326,4175,'north',2)
        for z in (4178,4185):self.window(-4312,76,z,'z',2)
        self.window(-4329,76,4177,'z',2)
        # Raised observation room keeps the original chest untouched on its loft.
        for x,z in itertools.product(range(-4328,-4317),range(4175,4189)):
            self.b(x,78,z,'smooth_stone')
            for y in range(79,83):
                if x in (-4328,-4318) or z in (4175,4188):self.b(x,y,z,'bricks' if y<82 else 'gray_terracotta')
        for x in (-4326,-4322):self.window(x,79,4175,'x',2)
        self.window(-4328,79,4182,'z',3)
        self.roof('east observation room',(-4330,-4317,4174,4189),83)
        self.roof('east service annex',(-4316,-4311,4174,4189),79)
        for i in range(4):
            z=4177+i
            for x in (-4326,-4325):
                for y in range(75,75+i):self.b(x,y,z,'smooth_stone')
                self.b(x,75+i,z,'stone_brick_stairs',facing='south',half='bottom',shape='straight',waterlogged='false')
                for y in range(76+i,81):self.b(x,y,z,'air')
        self.group='east guardhouse: registers, supplies and preserved observation-loft chest'
        self.prop('sfz_zhuozi_4',(-4315,75,4178),'west')
        self.prop('sfz_dengzi',(-4317,75,4178),'east')
        self.loot('zi_liao_xiang_1',(-4314,75,4186),'north','archive',(-4314,4184))
        self.clutter([(-4327,75,4186),(-4314,75,4181),(-4327,79,4186)])
        self.route('east guardhouse: west entry to registers',75,(-4329,-4313,4176,4187),(-4329,4182),[(-4314,4184),(-4317,4180)])
        # A separate repair shelter fills the previously empty eastern strip.
        self.group='vehicle repair shelter: west-facing open work bays, clear central motor yard'
        self.clear((-4299,-4282,75,80,4200,4223))
        self.fill((-4299,-4282,74,74,4200,4223),'smooth_stone')
        self.fill((-4282,-4282,75,78,4200,4223),'bricks')
        self.canopy((-4298,-4283,4201,4222),79)
        # Extra bents keep the 22m shelter from reading as an unsupported span.
        for z in (4208,4215):
            for x in (-4298,-4293,-4288,-4283):
                for y in range(75,79):self.post(x,y,z)
        for z in (4205,4212,4219):
            self.prop('sfz_zhuozi_4',(-4284,75,z),'west')
            self.loot('sfz_gongjuxiang',(-4284,75,z+3),'west','tool',(-4286,z+3))
        self.loot('sfz_peijianxiang',(-4294,75,4220),'north','tool',(-4294,4218))
        self.clutter([(-4286,75,4201),(-4284,75,4209),(-4296,75,4221),(-4285,75,4216)])
        self.route('repair shelter: open west approach to tool stations',75,(-4300,-4283,4200,4223),(-4299,4211),[(-4286,4207),(-4286,4214),(-4286,4221),(-4294,4218)])
        # Retain the authored bus/vehicle and the southwest obstacle course.
        # Concentrated debris at walls and unloading, no uniform scatter in roads.
        self.group='yard: unloading spill and abandoned bivouac at margins'
        for x,z in [(-4352,4210),(-4347,4224),(-4325,4233),(-4301,4235),(-4388,4209),(-4385,4211)]:
            if get(self.current((x,75,z)),'Name') in AIR and self.full_support((x,74,z)):
                self.clutter([(x,75,z)])
        for x,y,z in [(-4311,79,4205),(-4311,79,4222),(-4381,79,4228),(-4381,79,4239),
                      (-4365,79,4227),(-4365,79,4240),(-4349,79,4175),(-4323,83,4184),(-4314,79,4182)]:
            self.b(x,y,z,'sea_lantern')
        self.route('main checkpoint gate: three metre corridor',75,(-4337,-4331,4164,4172),(-4334,4164),[(-4334,4172)])
        return self

    def refine(self):
        # The close eye-level view exposed the old wall's upper two courses
        # above the new panels. Remove that obsolete floating band completely.
        perimeter={(x,4277) for x in range(-4393,-4276)}|{(x,z) for x in (-4393,-4277) for z in range(4167,4278)}
        for x,z in perimeter:
            for y in range(78,91):
                n=get(self.current((x,y,z)),'Name')
                assert n in AIR|{'minecraft:coal_ore'},('unexpected object above fence',x,y,z,n)
                self.b(x,y,z,'air')
        self.features['obsolete_upper_perimeter_courses_removed']=len(perimeter)
        # Visual review: the old horizontal post occupied the column's top cell
        # and left a small disconnected joint. Continuous columns touch the roof.
        for x in range(-4355,-4350):
            for z in (4190,4197):self.b(x,77,z,'air')
        for x,z in ((-4355,4190),(-4351,4190),(-4355,4197),(-4351,4197)):
            for y in range(75,78):self.post(x,y,z)
        for x,z in ((-4364,4193),(-4368,4193)):self.b(x,79,z,'sea_lantern')
        self.features['loading_roof_column_joints_corrected']=4
        self.features['ammunition_ceiling_lights']=2
        return self

    def cleanup(self):
        owned=set()
        roofs=[]
        for path in BACKUPS.glob('cordon-checkpoint-*/report.json'):
            report=json.loads(path.read_text(encoding='utf8'))
            if not report.get('applied'):continue
            roofs.extend(report['roofs'])
            journal=json.loads(gzip.decompress((path.parent/'block-journal.json.gz').read_bytes()))
            owned.update(tuple(r['pos']) for r in journal)
        removed=[]
        for roof in roofs:
            a,b,c,d=roof['box']
            for x,y,z in itertools.product(range(a,b+1),range(78,91),range(c,d+1)):
                q=x,y,z
                if q in owned or q in self.protected:continue
                n=get(self.current(q),'Name')
                obsolete=n.startswith('framedblocks:') or n in {'minecraft:nether_brick_fence','minecraft:oak_fence','minecraft:glowstone'} or n.endswith(('_wool','_slab','_stairs'))
                if obsolete:self.b(x,y,z,'air');removed.append(q)
        self.features['obsolete_roof_fringe_cells_removed']=len(removed)
        return self

    def dress(self):
        # Complete the working groups after the eye-level interior review.
        # Existing model parts participate in support/overlap checks too.
        sill_cells=set()
        for path in BACKUPS.glob('cordon-checkpoint-*/report.json'):
            report=json.loads(path.read_text(encoding='utf8'))
            if not report.get('applied'):continue
            for row in json.loads(gzip.decompress((path.parent/'block-journal.json.gz').read_bytes())):
                q=tuple(row['pos']);be=self.view.entities.get(q)
                if be and q[1] in (75,78) and get(be,'id')=='framedblocks:framed_collapsible_block' and get(be,'face')==1 and get(be,'offsets')==sum(12 << (5*i) for i in range(4)):
                    sill_cells.add(q)
            for anchor in report['decor']:
                self.boxes.extend((b,anchor['id'],anchor['pos']) for b in self.visual_boxes(anchor['id'],tuple(anchor['pos']),anchor['facing']))
        # Corrected first-pass plans already have full plinths; the recorded
        # original transaction has exactly 56 older low sills to repair.
        if sill_cells:assert len(sill_cells)==56,('window plinth survey changed',len(sill_cells))
        for q in sill_cells:self.b(*q,'gray_terracotta')
        self.features['window_plinth_gaps_closed']=len(sill_cells)
        self.group='garrison briefing: opposing seats at both meeting tables'
        for z in (4228,4236):
            for x in (-4382,-4381):self.prop('sfz_dengzi',(x,75,z-2),'south')
            self.prop('sfz_dengzi',(-4381,75,z+2),'north')
        self.group='quartermaster issue: work seat and ammunition on the issue surface'
        self.prop('sfz_dengzi',(-4365,75,4233),'north')
        assert 'zcraft_decorations:sfz_csdanyaoxiang' in self.allowed_loot
        self.prop('sfz_csdanyaoxiang',(-4365,76,4231),'south',tabletop=True)
        self.containers.append(dict(id='sfz_csdanyaoxiang',pos=(-4365,76,4231),facing='south',category='ammo',use=(-4363,4231),group=self.group))
        self.group='loading dispatch: paired supply stock beside the apron'
        for x in (-4352,-4349):self.loot('sfz_cangkuxiangzi',(x,75,4200),'north','supply',(x,4198))
        self.group='garrison floor: paperwork and discarded packing near the working groups'
        self.prop('sfz_sanluodebaozhi',(-4379,75,4241),'south')
        self.clutter([(-4386,75,4232),(-4376,75,4236),(-4360,75,4229)])
        self.route('garrison final working groups',75,(-4387,-4357,4223,4244),(-4357,4227),[(-4384,4228),(-4384,4236),(-4363,4231),(-4367,4241),(-4359,4232)])
        self.route('loading stock and store entry',75,(-4355,-4347,4191,4202),(-4354,4193),[(-4352,4198),(-4349,4198)])
        self.features.update(briefing_seats_added=6,issue_seat_added=1,tabletop_ammunition_box=1,dispatch_supply_crates=2)
        return self

    def validate(self):
        reports=[]
        for r in self.routes:
            y=r['y'];a,b,c,d=r['bounds']
            def clear(p):
                x,z=p
                if not self.full_support((x,y-1,z)):return False
                body=(x+.15,y,z+.15,x+.85,y+1.9,z+.85)
                return all(get(self.current((x,yy,z)),'Name') in AIR for yy in (y,y+1)) and not any(intersects(body,bb) for bb,_,_ in self.boxes)
            assert clear(r['start']),('route start',r['label'],r['start'])
            seen={r['start']};queue=deque(seen)
            while queue:
                x,z=queue.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    q=x+dx,z+dz
                    if a<=q[0]<=b and c<=q[1]<=d and q not in seen and clear(q):seen.add(q);queue.append(q)
            assert set(r['targets'])<=seen,('unreachable use point',r['label'],set(r['targets'])-seen)
            reports.append(dict(label=r['label'],standing_volume=[.7,1.9],reachable_cells=len(seen),targets=r['targets']))
        for q,(s,be) in self.protected.items():
            assert self.current(q)==s and self.bes.get(q,self.view.entities.get(q))==be,('retained chest changed',q)
        for c in self.containers:
            assert get(self.current(tuple(c['pos'])),'Name')=='zcraft_decorations:'+c['id']
        self.edits={q:b for q,b in self.edits.items() if b!=self.view.block(q) or self.bes.get(q)!=self.view.entities.get(q)}
        self.bes={q:b for q,b in self.bes.items() if q in self.edits}
        self.validation=dict(routes=reports,model_supports=self.support_cards,retained_inventory_cells=list(self.protected),
                             loot_categories=dict(Counter(c['category'] for c in self.containers)))
        return self


def zone_changes():
    """Preserve stable IDs and exact unrelated entries; update native store too."""
    from cordon_location import native
    canonical=ROOT/'maps/stalwar-1.20.1/zones/project_y_zones.json'
    original=canonical.read_bytes()
    assert original==(WORLD/canonical.name).read_bytes(),'Canonical/world zones diverged'
    data=json.loads(original)
    boundary=next(o for o in data['objects'] if o['id']=='cordon_boundary')
    old=copy.deepcopy(boundary)
    assert old['max']['z']==4176,'Checkpoint boundary already extended or changed'
    pts=boundary['points']
    # Replace only the three old southern vertices, retaining every northern edge.
    i=next(i for i,p in enumerate(pts) if p['x']==-4199 and p['z']==4166)
    assert [(p['x'],p['z']) for p in pts[i:i+3]]==[(-4199,4166),(-4299,4176),(-4425,4166)]
    extension=[(-4199,4166),(-4258,4194),(-4260,4292),(-4408,4292),(-4425,4166)]
    boundary['points']=pts[:i]+[dict(x=x,y=-64,z=z) for x,z in extension]+pts[i+3:]
    boundary['max']['z']=4292
    for x,z in itertools.product(range(-4393,-4276),range(4167,4278)):
        assert inside(x+.5,z+.5,boundary['points']),('compound outside raid',x,z)
    old_text=json.dumps(old,ensure_ascii=False,indent=2)
    new_text=json.dumps(boundary,ensure_ascii=False,indent=2)
    # Existing JSON uses four spaces before object records.
    old_text='\n'.join('    '+s for s in old_text.splitlines())
    new_text='\n'.join('    '+s for s in new_text.splitlines())
    text=original.decode('utf-8');assert text.count(old_text)==1
    text=text.replace(old_text,new_text)
    assert json.loads(text)==data
    changes={canonical:text.encode('utf-8'),WORLD/canonical.name:text.encode('utf-8')}
    path=WORLD/'data/project_y_regions.dat'
    rn,root=read_nbt(gzip.decompress(path.read_bytes()))
    regions=get_list(get(root,'data'),'regions')
    indexes=[i for i,r in enumerate(regions) if get(r,'id')=='cordon_boundary'];assert len(indexes)==1
    before=copy.deepcopy(regions);regions[indexes[0]]=native(boundary)
    assert [r for r in regions if get(r,'id')!='cordon_boundary']==[r for r in before if get(r,'id')!='cordon_boundary']
    blob=write_nbt(rn,root);assert read_nbt(blob)[1]==root
    changes[path]=gzip.compress(blob,mtime=0)
    return changes,dict(id=boundary['id'],old_max_z=4176,new_max_z=4292,whole_compound_included=True,exits_unchanged=True)


def run(phase,apply=False):
    prefix='cordon-checkpoint-'+phase+'-'
    with locked(WORLD):
        assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
        assert not any(json.loads(p.read_text(encoding='utf8')).get('applied') for p in BACKUPS.glob(prefix+'*/report.json')), 'This pass was already applied; use a selective revision'
        before=manifest(WORLD);template=manifest(TEMPLATE)
        v=WorldView(WORLD);p=Checkpoint(v)
        try:
            getattr(p,phase)();p.validate()
            changes,zones=zone_changes() if phase=='sample' else ({},None)
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='checkpoint-stage-',dir=BACKUPS) as tmp:
                stage=Path(tmp);paths,chunks=stage_plan(p,stage)
                halo=add_light_halo(p,stage,paths,chunks)
                for raw in paths:
                    rx,rz=map(int,Path(raw).name.split('.')[1:3])
                    affected={k for k in set(chunks)|set(halo) if k[0]//32==rx and k[1]//32==rz}
                    bump_stamps(stage/Path(raw).name,affected)
                summary=dict(world=str(WORLD),phase=phase,cells=len(p.edits),geometry_chunks=len(chunks),
                    light_only_chunks=len(halo),props=len(p.anchors),containers=p.containers,features=dict(p.features),
                    roofs=p.roofs,validation=p.validation,zones=zones,applied=False,game_tested=False,template_updated=False)
                assert manifest(WORLD)==before,'Concurrent world change'
                print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('containers','validation','roofs')},ensure_ascii=False),flush=True)
                if not apply:return summary
                backup=BACKUPS/(prefix+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));(backup/'region').mkdir(parents=True)
                originals={Path(raw):v.regions[Path(raw)] for raw in paths}
                outputs={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths}
                for path,blob in changes.items():originals[path]=path.read_bytes();outputs[path]=blob
                files=[]
                for i,(path,blob) in enumerate(originals.items()):
                    assert path.read_bytes()==blob,('source changed',path)
                    dest=backup/'region'/path.name if path.suffix=='.mca' else backup/str(i)
                    dest.write_bytes(blob)
                    assert digest(dest)==hashlib.sha256(blob).hexdigest()
                    files.append(dict(path=str(path),backup=str(dest.relative_to(backup)),before_sha256=hashlib.sha256(blob).hexdigest(),after_sha256=hashlib.sha256(outputs[path]).hexdigest()))
                journal=[dict(pos=q,before=v.block(q),after=b,before_entity=v.entities.get(q),after_entity=p.bes.get(q)) for q,b in sorted(p.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                from verify_cordon import capture
                (backup/'bluemap-before.json').write_text(json.dumps(capture(journal),indent=2),encoding='utf8')
                (backup/'world-before-sha256.json').write_text(json.dumps(before,indent=2),encoding='utf8')
                (backup/'template-before-sha256.json').write_text(json.dumps(template,indent=2),encoding='utf8')
                summary.update(backup=str(backup),files=files,decor=p.anchors)
                report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert manifest(WORLD)==before and manifest(TEMPLATE)==template
                    for path,blob in outputs.items():
                        assert path.read_bytes()==originals[path]
                        staging=stage/(path.name+'.publish');staging.write_bytes(blob);atomic_copy(staging,path);replaced.append(path)
                    live=WorldView(WORLD)
                    for q,b in p.edits.items():
                        assert live.block(q)==b,('live block',q)
                        assert live.entities.get(q)==p.bes.get(q),('live entity',q)
                    for path,blob in outputs.items():assert path.read_bytes()==blob
                    expected=dict(before)
                    expected.update({path.relative_to(WORLD).as_posix():hashlib.sha256(blob).hexdigest() for path,blob in outputs.items() if path.is_relative_to(WORLD)})
                    assert manifest(WORLD)==expected,'Unrelated world data changed'
                    assert manifest(TEMPLATE)==template,'Protected template changed'
                    summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-sum(path.is_relative_to(WORLD) for path in outputs))
                    report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                except BaseException:
                    for path in reversed(replaced):
                        rollback=stage/(path.name+'.rollback');rollback.write_bytes(originals[path]);atomic_copy(rollback,path)
                    assert manifest(WORLD)==before,'Rollback failed'
                    raise
                print('APPLIED_AND_VERIFIED',str(backup),flush=True)
                return summary
        finally:p.jar.close()


def render(backup):
    # Render only full 32m tiles with context; restore normal map config exactly.
    assert backup.is_dir() and (backup/'report.json').is_file(),('Expected transaction backup',backup)
    active=subprocess.run(['powershell','-NoProfile','-Command',"Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^javaw?\\.exe$' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],capture_output=True,text=True,check=True)
    assert not active.stdout.strip(),'Stop BlueMap before offline render'
    cfg=LOCAL/'config/maps/cordon.conf';original=cfg.read_bytes();settings=json.loads(original.decode('utf-8-sig'))
    assert Path(settings['world']).resolve()==WORLD.resolve()
    settings['ignore-missing-light-data']=True
    settings['render-mask']=[{'type':'box','min-x':-4414,'max-x':-4255,'min-z':4130,'max-z':4321}]
    dist=json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    try:
        cfg.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
        result=subprocess.run([str(LOCAL/'java'/dist['java']['directory']/'bin/java.exe'),'-Xmx4G','-jar',str(LOCAL/dist['bluemap']['file']),'-c','config','-v','1.20.1','-n',str(INSTANCE/'mods'),'-m','cordon','-r','-f'],cwd=LOCAL,capture_output=True,text=True,encoding='utf8',errors='replace')
        lines=(result.stdout+'\n'+result.stderr).splitlines();errors=[s for s in lines if 'ERROR' in s or 'Exception' in s]
        receipt=dict(exit_code=result.returncode,error_lines=errors,output_tail=lines[-16:],approximate_offline_lighting=True,game_tested=False)
        assert result.returncode==0 and not errors,receipt
    finally:cfg.write_bytes(original)
    receipt['config_restored']=cfg.read_bytes()==original
    (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print('RENDER_VERIFIED',json.dumps(receipt),flush=True)


if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('--phase',choices=['sample','build','refine','cleanup','dress'],default='sample');a.add_argument('--apply',action='store_true');a.add_argument('--render',type=Path)
    args=a.parse_args()
    if args.render:render(args.render)
    else:run(args.phase,args.apply)
