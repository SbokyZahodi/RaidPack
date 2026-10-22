"""Open and furnish the surveyed NII ground floors in saves/projecty-world.

Offline, dry-run by default. --apply requires exclusive session.lock, stages
and verifies regions, retains exact cell journal and SHA-256 rollback copies.
No game, template, zone, entity or loot-rule changes.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import math
import os
import shutil
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, INSTANCE, HORIZONTAL, DIRECTION, Plan, WorldView,
    state, digest, packed_position, unpacked_position, stage_plan)
from dress_nii_offices import OfficePlan, intersects
from fortify_military_warehouse import refresh_chunk_timestamps
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
PREFIX = 'nii-complex-'
EPS = 1e-5
STEP = dict(north=(0,-1), south=(0,1), west=(-1,0), east=(1,0))
OPPOSITE = dict(north='south',south='north',east='west',west='east')
DOUBLE = state('smooth_stone_slab',type='double',waterlogged='false')
PLANTS = {'minecraft:'+n for n in ('grass','tall_grass','fern','dead_bush','dandelion','poppy')}
SHELL = AIR | PLANTS | {'minecraft:'+n for n in ('smooth_stone_slab','chiseled_quartz_block',
    'quartz_block','grass_block','dirt','cobblestone')}

ROOMS = {
    'stores': dict(label='Склад оборудования', bounds=(-5147,-5135,2352,2361),feet=71,
        start=(-5135,71,2355), action='Получить тару со стеллажа, проверить и передать в экспедицию.'),
    'dispatch': dict(label='Экспедиция и учёт поставок',bounds=(-5147,-5135,2363,2371),feet=71,
        start=(-5135,71,2365),action='Принять груз из двора, сверить бумаги за столом, передать на склад.'),
    'metrology': dict(label='Метрологическая мастерская',bounds=(-5117,-5105,2342,2361),feet=70,
        start=(-5115,70,2361),action='Взять прибор из шкафа, проверить на рабочем столе, оформить измерения.'),
    'boiler': dict(label='Котельная',bounds=(-5092,-5083,2339,2351),feet=71,
        start=(-5088,71,2351),action='Обслужить топки у существующей трубы; запчасти и инструмент у рабочего подхода.'),
    'repair': dict(label='Ремонт приборов',bounds=(-5092,-5083,2353,2369),feet=71,
        start=(-5088,71,2369),action='Разобрать прибор на верстаке, взять запчасти с полки, собрать и упаковать.'),
    'medical': dict(label='Медкабинет',bounds=(-5079,-5070,2348,2358),feet=71,
        start=(-5076,71,2358),action='Осмотр на кушетке, перевязка на столе, получение средств из медицинского хранения.'),
    'samples': dict(label='Лаборатория подготовки проб',bounds=(-5068,-5048,2348,2358),feet=71,
        start=(-5053,71,2358),action='Принять пробу, подготовить на рабочей линии, записать результат, убрать в хранение.'),
    'archive': dict(label='Архив',bounds=(-5079,-5070,2394,2406),feet=71,
        start=(-5075,71,2394),action='Получить папку из пристенной картотеки, прочитать за столом и вернуть.'),
    'instruments': dict(label='Приборная и комплектовочная',bounds=(-5068,-5047,2394,2406),feet=71,
        start=(-5053,71,2394),action='Проверить комплект на столе, взять детали из хранения, подготовить экспедиционный набор.'),
}

# The cabinet is reversed relative to its blockstate: drawer handles at z=16.1.
# The chair's back is at z=14.64833; its sitting/work direction is north.
REVERSED = {'sfz_wenjiangui'}
FRONT_EVIDENCE = {
    'sfz_wenjiangui':'Drawers at z=15..16, handles z=16..16.1: native front SOUTH.',
    'sfz_huojiaman':'Solid rear panel z=15..16; open shelves z=5..15: front NORTH.',
    'sfz_huojia':'Rear panel z=15..16, open shelves at smaller z: front NORTH.',
    'sfz_baoxiangui':'Safe lock and handle at z=1.0..2.3, body to z=16: front NORTH.',
    'sfz_dengzi':'Backrest z=13.84833..14.64833; seat projects to z=1.84833: front NORTH.',
    'sfz_diannao':'Keyboard z=0..5, screen z=7..16: user NORTH.',
    'sfz_yiliaoxiangzi':'Top-opening case; reserve standing space beside the lid.',
    'sfz_gongjuxiang':'Latch z=3.7..3.8, hinges at larger z; user NORTH.',
}


class Nii(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.cards=[]
        self.targets=[]
        self.doors=[]
        self.portals=[]
        self.native={}
        self.room_id=''
        self.model_cells={}
        self.route_report=[]
        self.geometry_cards={}
        self.loot=set()
        # Read the live crate configuration as well as the code's defaults.
        cfg=(INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8')
        import re
        value=re.search(r'^decorCrateBlocks\s*=\s*(\[.*?\])',cfg,re.M|re.S)
        assert value, 'Missing live decorCrateBlocks configuration'
        self.crate_ids=set(json.loads(value[1]))

    def name(self,p):
        return get(self.current(p),'Name')

    def put(self,p,block,entity=None):
        x,y,z=p
        assert -5150<=x<=-5044 and 69<=y<=79 and 2338<=z<=2408, ('Bounds',p)
        old=self.view.block(p)
        assert p not in self.view.entities, ('Existing BlockEntity is protected',p)
        assert not any(t in get(old,'Name') for t in ('_wood','_log','leaves')), ('Tree',p)
        if old==block and entity is None:
            self.edits.pop(p,None); self.bes.pop(p,None)
            return
        self.edits[p]=copy.deepcopy(block)
        self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def shell(self,p,block,allowed=SHELL):
        assert self.view.block(p)==block or get(self.view.block(p),'Name') in allowed, ('Survey mismatch',p,self.view.block(p))
        self.put(p,block)

    def volume(self,xs,ys,zs,block,allowed=SHELL):
        for p in itertools.product(xs,ys,zs):self.shell(p,block,allowed)

    def sign(self,p,facing,lines):
        assert self.name(p) in AIR
        dx,dz=STEP[facing]
        assert self.name((p[0]-dx,p[1],p[2]-dz)) not in AIR, ('Sign backing',p)
        messages=[json.dumps({'text':t},ensure_ascii=False) for t in lines]
        messages += ['{"text":""}']*(4-len(messages))
        side=dict(messages=(9,(8,messages)),color=(8,'black'),has_glowing_text=(1,0))
        be=dict(id=(8,'minecraft:sign'),x=(3,p[0]),y=(3,p[1]),z=(3,p[2]),
                front_text=(10,side),back_text=(10,copy.deepcopy(side)),is_waxed=(1,1))
        self.put(p,state('oak_wall_sign',facing=facing,waterlogged='false'),be)
        self.native[p]=[]

    def door_pair(self,points,facing,*,room,outer=None):
        # Two 1x2 operable leaves; two cells immediately on each side remain
        # reserved, including both possible open-leaf collision planes.
        y=points[0][1]
        hinges=('left','right') if facing in ('north','east') else ('right','left')
        for p,hinge in zip(points,hinges):
            for dy,half in ((0,'lower'),(1,'upper')):
                q=(p[0],y+dy,p[2]);self.shell(q,state('oak_door',facing=facing,
                    half=half,hinge=hinge,open='false',powered='false'))
            self.doors.append(p)
        self.portals.append(dict(room=room,leaves=points,facing=facing,outer=outer))

    def courtyard_entry(self,x,z,room,*,south=False,outer_z=None):
        # Open both the facade and its separate raised planter curb. A stone
        # apron bridges the former planting gap at the same height as the floor.
        zs=range(min(z,outer_z)-1,max(z,outer_z)+2)
        for xx in (x,x+1):
            for zz in zs:
                self.shell((xx,70,zz),DOUBLE,SHELL|{'minecraft:stone'})
                for yy in (71,72):self.shell((xx,yy,zz),state('air'))
            self.shell((xx,73,outer_z),state('chiseled_quartz_block'))
        self.shell((x,73,outer_z),state('sea_lantern'))
        self.door_pair([(x,71,z),(x+1,71,z)],'south' if south else 'north',room=room,outer=outer_z)

    def architecture(self):
        # Preserve the upper bridge, its corridor and existing upper-floor props.
        for z in (2355,2365):
            for zz in (z,z+1):
                for x in range(-5134,-5130):
                    self.shell((x,70,zz),DOUBLE)
                    for y in (71,72):self.shell((x,y,zz),state('air'))
                self.shell((-5132,73,zz),state('chiseled_quartz_block'))
            self.shell((-5132,73,z),state('sea_lantern'))
            self.door_pair([(-5134,71,z),(-5134,71,z+1)],'east',room='stores' if z==2355 else 'dispatch')
        # Full-height partition in the tall western volume, only below the
        # existing raised corridor on the east side.
        for x in range(-5147,-5134):
            for y in range(71,80 if x<=-5139 else 75):
                self.shell((x,y,2362),DOUBLE,AIR)
        self.door_pair([(-5142,71,2362),(-5141,71,2362)],'south',room='dispatch/stores')
        # Original laboratory undercroft: 1.5m clearance. Lower only its floor
        # and add a short descending entry, retaining the occupied upper floor.
        for x in range(-5117,-5104):
            for z in range(2342,2362):
                self.shell((x,69,z),DOUBLE,{'minecraft:dirt'})
                self.shell((x,70,z),state('air'),{'minecraft:smooth_stone_slab'})
        for x in (-5115,-5114):
            self.shell((x,69,2362),DOUBLE,{'minecraft:dirt'})
            for y in (70,71):self.shell((x,y,2362),state('air'))
            self.shell((x,69,2363),DOUBLE,{'minecraft:dirt'})
            self.shell((x,70,2363),state('air'))
            self.shell((x,70,2364),state('stone_brick_stairs',facing='south',half='bottom',shape='straight',waterlogged='false'))
            for z in (2363,2364):
                for y in (71,72):self.shell((x,y,z),state('air'))
        self.door_pair([(-5115,70,2362),(-5114,70,2362)],'south',room='metrology')
        # The room with the chimney becomes two connected service rooms.
        self.volume(range(-5092,-5082),range(71,75),[2352],DOUBLE,AIR)
        self.door_pair([(-5088,71,2352),(-5087,71,2352)],'south',room='boiler/repair')
        for x in (-5088,-5087):
            self.shell((x,70,2370),DOUBLE)
            self.shell((x,70,2371),DOUBLE)
        self.door_pair([(-5088,71,2370),(-5087,71,2370)],'south',room='repair')
        # North and south wings each had an inaccessible lower floor behind
        # two separate walls. Their outer envelopes and roofs remain in place.
        self.courtyard_entry(-5076,2359,'medical',south=True,outer_z=2361)
        self.courtyard_entry(-5053,2359,'samples',south=True,outer_z=2361)
        self.courtyard_entry(-5075,2393,'archive',outer_z=2391)
        self.courtyard_entry(-5053,2393,'instruments',outer_z=2391)
        self.door_pair([(-5069,71,2352),(-5069,71,2353)],'east',room='medical/samples')
        # Close the old one-cell bypasses, so the room division is legible.
        self.volume([-5069],range(71,75),[2348],DOUBLE,AIR)
        self.volume([-5069],range(71,75),[2405,2406],DOUBLE,AIR)
        self.door_pair([(-5069,71,2398),(-5069,71,2399)],'east',room='archive/instruments')
        # Existing chimney, flue, stairs, furniture and command-block machinery
        # are left intact. The furnace bank sits against the existing flue.
        for x in (-5088,-5087,-5086):
            p=(x,71,2344)
            assert self.name(p) in AIR
            self.put(p,state('furnace',facing='south',lit='false'),dict(id=(8,'minecraft:furnace'),
                x=(3,x),y=(3,71),z=(3,2344),Items=(9,(10,[])),BurnTime=(2,0),CookTime=(2,0),CookTimeTotal=(2,200)))
        signs=[((-5131,73,2356),'east',['НИИ','Склад','оборудования']),
            ((-5131,73,2366),'east',['НИИ','Экспедиция','Приём грузов']),
            ((-5116,72,2363),'south',['Метрология','Вход ниже','на одну ступень']),
            ((-5089,73,2371),'south',['Ремонт','приборов','Котельная →']),
            ((-5075,73,2362),'south',['Медкабинет','Перевязочная']),
            ((-5052,73,2362),'south',['Лаборатория','Подготовка проб']),
            ((-5074,73,2390),'north',['Архив НИИ','Выдача документов']),
            ((-5052,73,2390),'north',['Приборная','Комплектовочная'])]
        for p,f,lines in signs:self.sign(p,f,lines)
        # Visible ceiling fixtures replace surveyed roof/ceiling cells. The
        # new metrology room retains 2m under the flush full-block fixtures.
        for x,z,y in [(-5144,2356,79),(-5144,2367,79),(-5114,2346,72),(-5110,2357,72),
                      (-5086,2347,75),(-5086,2362,75),(-5074,2353,75),(-5058,2352,75),
                      (-5051,2353,75),(-5074,2401,75),(-5063,2401,75),(-5052,2401,75)]:
            self.shell((x,y,z),state('sea_lantern'),SHELL|{'minecraft:stone_brick_slab'})

    def start_room(self,room):
        self.room_id=room
        self.current_room=ROOMS[room]['label']

    def collision(self,p,*,walk=False):
        if p in self.model_cells:return self.model_cells[p]
        b=self.current(p);n=get(b,'Name');props=get(b,'Properties',{})
        if n in AIR|PLANTS or n in {'minecraft:light','minecraft:wall_torch','minecraft:torch'} or n.endswith('_wall_sign'):
            return []
        if n.endswith('_door') and walk:return [] # operable opening, not a game test
        if n.startswith('zcraft_decorations:'):
            if n.endswith('collision_proxy'):
                be=self.bes.get(p,self.view.entities.get(p))
                assert be,('Missing proxy',p)
                name=get(be,'BlockName');f={v:k for k,v in DIRECTION.items()}[get(be,'Facing')]
                origin=get(be,'Origin') & ((1<<64)-1)
                ox=origin>>38;oz=(origin>>12)&0x3ffffff;oy=origin&0xfff
                if ox>=1<<25:ox-=1<<26
                if oz>=1<<25:oz-=1<<26
                if oy>=1<<11:oy-=1<<12
                offset=(p[0]-ox,p[1]-oy,p[2]-oz)
                shape=self.shapes[f'{name}|{HORIZONTAL[f]}|FULL']['shapes']
                boxes=next((bs for raw,bs in shape.items() if unpacked_position(raw)==offset),[])
            else:
                name=n.split(':')[1];f=get(props,'facing')
                boxes=self.shapes[f'{name}|{HORIZONTAL[f]}|FULL']['shapes'].get('0',[])
            return [tuple(q[i]+p[i%3] for i in range(6)) for q in boxes]
        x,y,z=p
        if n.endswith('_slab'):
            t=get(props,'type')
            return [(x,y+(.5 if t=='top' else 0),z,x+1,y+(0.5 if t=='bottom' else 1),z+1)]
        if n.endswith('_stairs'):
            # All authored stairs are straight. Existing stairs are conservatively
            # treated as a full cell for furnishing; entry stair checked separately.
            if p not in self.edits:return [(x,y,z,x+1,y+1,z+1)]
            f=get(props,'facing');dx,dz=STEP[f]
            return [(x,y,z,x+1,y+.5,z+1),
                (x+(.5 if dx>0 else 0),y+.5,z+(.5 if dz>0 else 0),
                 x+(0.5 if dx<0 else 1),y+1,z+(0.5 if dz<0 else 1))]
        return [(x,y,z,x+1,y+1,z+1)]

    def target(self,p,role):
        self.targets.append(dict(room=self.room_id,pos=p,role=role))

    def decor(self,name,p,front='north',*,role,group,wall=None,use=None,tabletop=False):
        facing=OPPOSITE[front] if name in REVERSED else front
        boxes=self.visual_boxes(name,p,facing)
        shape=self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        for b in boxes:
            for q in itertools.product(*(range(math.floor(b[i]+EPS),math.ceil(b[i+3]-EPS)) for i in range(3))):
                for arch in self.collision(q):
                    assert not intersects(b,arch), ('Model/architecture intersection',name,p,q,arch)
            for old,other,op in self.boxes:
                assert not intersects(b,old), ('Model overlap',name,p,other,op)
        bottom=min(b[1] for b in boxes)
        # All selected floor models sit within 6mm of the surveyed floor. Props
        # sit on explicit native table surfaces with an exact top at integer Y.
        assert abs(bottom-p[1])<=.006, ('Unsupported bottom',name,p,bottom)
        contacts=[]
        for b in boxes:
            if abs(b[1]-bottom)>.007:continue
            for xx in (b[0]+.001,(b[0]+b[3])/2,b[3]-.001):
                for zz in (b[2]+.001,(b[2]+b[5])/2,b[5]-.001):
                    q=(math.floor(xx),p[1]-1,math.floor(zz))
                    assert any(a[0]-EPS<=xx<=a[3]+EPS and a[2]-EPS<=zz<=a[5]+EPS
                        and abs(a[4]-p[1])<EPS for a in self.collision(q)), ('Missing real support',name,p,q)
                    contacts.append(q)
        assert contacts,('No support',name,p)
        extent=tuple(min(b[i] for b in boxes) for i in range(3))+tuple(max(b[i+3] for b in boxes) for i in range(3))
        wall_gap=None
        if wall:
            # wall = (axis, plane). Front selects the opposite rear extremum.
            axis,plane=wall;i=0 if axis=='x' else 2
            rear=extent[i] if front in ('east','south') else extent[i+3]
            wall_gap=abs(rear-plane)
            assert wall_gap<=.251,('Detached wall furniture',name,p,front,wall,wall_gap)
        # Reserve complete cache cells. Never overwrite an existing model or
        # its proxies even when visual models would fit within the same cell.
        cells={unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}
        for d in sorted(cells):
            q=tuple(p[i]+d[i] for i in range(3))
            assert self.name(q) in AIR,('Occupied model/proxy cell',name,q,self.name(q))
        for d in sorted(cells):
            q=tuple(p[i]+d[i] for i in range(3))
            if q==p:self.put(q,state('zcraft_decorations:'+name,facing=facing))
            else:self.put(q,state('zcraft_decorations:collision_proxy'),dict(
                id=(8,'zcraft_decorations:collision_proxy'),x=(3,q[0]),y=(3,q[1]),z=(3,q[2]),
                Origin=(4,packed_position(p)),BlockName=(8,name),Facing=(1,DIRECTION[facing])))
            raw=next((v for k,v in shape['shapes'].items() if unpacked_position(k)==d),[])
            self.model_cells[q]=[tuple(b[i]+q[i%3] for i in range(6)) for b in raw]
        self.boxes.extend((b,name,p) for b in boxes)
        if name in self.crate_ids or 'zcraft_decorations:'+name in self.crate_ids:self.loot.add(p)
        if use:self.target(use,role)
        self.cards.append(dict(room=self.room_id,id=name,pos=p,state_facing=facing,actual_front=front,
            role=role,group=group,wall=wall,wall_gap=wall_gap,support=sorted(set(contacts)),
            tabletop=tabletop,use=use,model_bounds=extent,collision_cells=sorted(cells),
            fingerprint=shape['fingerprint'],exception=None))
        self.geometry_cards[name]=dict(front_evidence=FRONT_EVIDENCE.get(name,
            'Top-access or loose prop; access assigned to its explicit work group.'),
            source='Installed Zcraft_Decorations-1.0.1.jar JSON elements + installed FULL shape cache',
            bounds_north=self.extent(self.visual_boxes(name,(0,0,0),'north')))

    @staticmethod
    def extent(boxes):
        return tuple(min(b[i] for b in boxes) for i in range(3))+tuple(max(b[i+3] for b in boxes) for i in range(3))

    def counter(self,x,z,length,*,front='north',role='Рабочая поверхность',group='bench'):
        y=ROOMS[self.room_id]['feet']
        for xx in range(x,x+length):
            p=(xx,y,z);assert self.name(p) in AIR,('Counter cell',p)
            self.put(p,DOUBLE if xx in (x,x+length-1) else state('smooth_stone_slab',type='top',waterlogged='false'))
        dx,dz=STEP[front]
        self.target((x+length//2+dx,y,z+dz),role)

    def prop(self,name,x,z,*,front='north',role='Предмет на рабочем столе',group='bench'):
        y=ROOMS[self.room_id]['feet']+1
        self.decor(name,(x,y,z),front,role=role,group=group,tabletop=True)

    def cabinet(self,name,x,z,front,wall,*,role='Хранение',group='wall storage'):
        y=ROOMS[self.room_id]['feet'];dx,dz=STEP[front]
        self.decor(name,(x,y,z),front,role=role,group=group,wall=wall,use=(x+dx,y,z+dz))

    def crate(self,name,x,z,*,front='north',group='supply',role='Тара снабжения'):
        y=ROOMS[self.room_id]['feet'];dx,dz=STEP[front]
        self.decor(name,(x,y,z),front,role=role,group=group,use=(x+dx,y,z+dz))

    def furnish(self):
        self.start_room('stores')
        for z in (2353,2356,2359):
            self.cabinet('sfz_huojiaman',-5147,z,'east',('x',-5147),role='Ряд складских полок',group='west racks')
        for z in (2353,2358):
            self.cabinet('sfz_huojia',-5135,z,'west',('x',-5134),group='east racks')
        for x,z,n in [(-5144,2352,'sfz_cangkuxiangzi'),(-5139,2352,'sfz_csmuxiang'),
                      (-5144,2360,'sfz_cangkuxiangzi'),(-5138,2360,'sfz_zhixiang')]:
            self.crate(n,x,z,front='south' if z==2352 else 'north',group='rack-end cargo')
        self.counter(-5145,2355,3,front='south',role='Проверка комплектности',group='inspection')
        self.prop('sfz_gongjuxiang',-5144,2355,front='south',group='inspection')
        self.prop('sfz_wenjian_34',-5145,2355,group='inspection')

        self.start_room('dispatch')
        self.counter(-5146,2371,4,role='Учёт принятого груза',group='clerk')
        self.prop('sfz_diannao',-5145,2371,group='clerk')
        self.prop('sfz_wenjian_34',-5143,2371,group='clerk')
        self.prop('sfz_taidengai',-5144,2371,group='clerk',role='Лампа над местом работы с накладными')
        self.decor('sfz_dengzi',(-5145,71,2370),'south',role='Место кладовщика за столом',group='clerk')
        self.cabinet('sfz_baoxiangui',-5135,2371,'north',('z',2372),role='Сейф накладных',group='clerk')
        self.cabinet('sfz_huojiaman',-5147,2364,'east',('x',-5147),group='received cargo')
        self.crate('sfz_cangkuxiangzi',-5146,2367,front='east',group='received cargo')
        self.crate('sfz_zhixiang',-5145,2364,front='south',group='received cargo')
        self.crate('sfz_xlx_1',-5143,2370,front='north',group='clerk',role='Личная сумка у рабочего места')

        self.start_room('metrology')
        for z in (2343,2346,2349):self.cabinet('sfz_huojiaman',-5117,z,'east',('x',-5117),group='instrument storage')
        for z in (2354,2356):self.cabinet('sfz_wenjiangui',-5117,z,'east',('x',-5117),role='Журналы поверок',group='records')
        self.counter(-5116,2351,4,front='south',role='Поверка и разбор приборов',group='calibration')
        self.prop('sfz_gongjuxiang',-5114,2351,front='south',group='calibration')
        self.prop('sfz_wenjian_34',-5116,2351,group='calibration')
        self.counter(-5110,2342,4,front='south',role='Регистрация измерений',group='logging')
        self.prop('sfz_diannao',-5109,2342,front='south',group='logging')
        self.prop('sfz_wenjian_35',-5107,2342,group='logging')
        self.decor('sfz_dengzi',(-5109,70,2343),'north',role='Место оператора у экрана',group='logging')
        self.cabinet('sfz_baoxiangui',-5117,2358,'east',('x',-5117),role='Эталонные документы',group='records')
        self.crate('sfz_peijianxiang',-5115,2346,front='east',group='instrument storage')
        self.crate('sfz_zhixiang',-5106,2347,front='west',group='instrument storage')

        self.start_room('boiler')
        self.target((-5087,71,2346),'Обслуживание трёх топок у существующей трубы')
        self.counter(-5092,2348,3,front='south',role='Слесарное обслуживание котельной',group='boiler bench')
        self.prop('sfz_gongjuxiang',-5091,2348,front='south',group='boiler bench')
        self.prop('sfz_wenjian_35',-5092,2348,group='boiler bench')
        self.cabinet('sfz_huojiaman',-5083,2348,'west',('x',-5082),group='boiler spares')
        self.crate('sfz_peijianxiang',-5084,2350,front='west',group='boiler spares')
        self.crate('sfz_zhixiang',-5091,2340,front='south',group='boiler spares')

        self.start_room('repair')
        self.counter(-5092,2367,4,role='Сборочный верстак',group='repair bench')
        self.prop('sfz_gongjuxiang',-5090,2367,group='repair bench')
        self.prop('sfz_wenjian_34',-5092,2367,group='repair bench')
        self.cabinet('sfz_huojiaman',-5092,2354,'east',('x',-5092),group='repair spares')
        self.cabinet('sfz_huojiaman',-5092,2358,'east',('x',-5092),group='repair spares')
        self.cabinet('sfz_huojia',-5083,2356,'west',('x',-5082),group='ready instruments')
        self.counter(-5086,2353,4,front='south',role='Приём и описание неисправностей',group='intake')
        self.prop('sfz_diannao',-5085,2353,front='south',group='intake')
        self.decor('sfz_dengzi',(-5085,71,2354),'north',role='Приёмщик у экрана',group='intake')
        self.crate('sfz_peijianxiang',-5084,2363,front='west',group='repair spares')
        self.crate('sfz_xlx_1',-5083,2368,front='west',group='intake',role='Вещи дежурного мастера у его места')

        self.start_room('medical')
        self.decor('sfz_mubanchuang',(-5078,71,2350),'north',role='Кушетка для осмотра',group='examination',use=(-5077,71,2350))
        self.counter(-5075,2348,4,front='south',role='Подготовка перевязки и запись осмотра',group='medical desk')
        self.prop('sfz_yiliaoxiangzi',-5074,2348,front='south',group='medical desk')
        self.prop('sfz_wenjian_35',-5072,2348,group='medical desk')
        self.prop('sfz_taidengai',-5073,2348,front='south',group='medical desk',role='Лампа подготовки перевязки')
        self.cabinet('sfz_huojiaman',-5070,2349,'west',('x',-5069),role='Медицинское хранение',group='medical storage')
        self.counter(-5073,2356,4,role='Выдача перевязочных средств',group='dispensing')
        self.prop('sfz_yiliaoxiangzi',-5072,2356,group='dispensing')
        self.counter(-5078,2354,1,front='east',role='Прикроватная медицинская тумба',group='examination')
        self.prop('sfz_yiliaoxiangzi',-5078,2354,front='east',group='examination')
        self.crate('sfz_xlx_1',-5078,2357,front='east',group='examination',role='Вещи пациента у кушетки')

        self.start_room('samples')
        self.counter(-5067,2348,6,front='south',role='Приём и первичная подготовка проб',group='sample prep')
        self.prop('sfz_diannao',-5065,2348,front='south',group='sample prep')
        self.prop('sfz_wenjian_34',-5062,2348,group='sample prep')
        self.prop('sfz_taidengai',-5063,2348,front='south',group='sample prep',role='Лампа регистрации и разбора проб')
        self.decor('sfz_dengzi',(-5065,71,2349),'north',role='Регистрация поступления проб',group='sample prep')
        self.counter(-5056,2348,6,front='south',role='Разбор и комплектация лабораторного инструмента',group='lab equipment')
        self.prop('sfz_gongjuxiang',-5054,2348,front='south',group='lab equipment')
        self.prop('sfz_yiliaoxiangzi',-5051,2348,front='south',group='lab equipment')
        for z in (2351,2355):self.cabinet('sfz_huojiaman',-5048,z,'west',('x',-5047),group='sample storage')
        self.cabinet('sfz_baoxiangui',-5068,2356,'east',('x',-5068),role='Хранение журналов и образцов',group='records')
        self.counter(-5066,2356,5,role='Рабочая линия обработки проб',group='sample sorting')
        self.prop('sfz_peijianxiang',-5064,2356,group='sample sorting')
        self.prop('sfz_wenjian_35',-5062,2356,group='sample sorting')
        self.crate('sfz_peijianxiang',-5058,2357,front='north',group='lab equipment')

        self.start_room('archive')
        for z in (2395,2397,2400,2403):self.cabinet('sfz_wenjiangui',-5079,z,'east',('x',-5079),role='Ряд картотек фасадами в проход',group='west filing')
        for z in (2395,2402):self.cabinet('sfz_huojiaman',-5070,z,'west',('x',-5069),role='Папки и архивные коробки',group='east shelving')
        self.counter(-5077,2406,4,role='Чтение и разбор архивных дел',group='reading desk')
        self.prop('sfz_wenjian_34',-5076,2406,group='reading desk')
        self.prop('sfz_wenjian_35',-5074,2406,group='reading desk')
        self.decor('sfz_dengzi',(-5076,71,2405),'south',role='Работа с папкой за столом',group='reading desk')
        self.cabinet('sfz_baoxiangui',-5070,2406,'north',('z',2407),role='Закрытые дела',group='secure records')
        self.crate('sfz_zhixiang',-5078,2405,front='east',group='west filing')
        self.cabinet('sfz_baoxiangui',-5079,2398,'east',('x',-5079),role='Сейф ответственного архивариуса',group='secure records')

        self.start_room('instruments')
        for z in (2396,2400,2404):self.cabinet('sfz_huojiaman',-5047,z,'west',('x',-5046),group='east instrument racks')
        for z in (2395,2403):self.cabinet('sfz_huojia',-5068,z,'east',('x',-5068),group='west instrument racks')
        self.counter(-5066,2405,6,role='Комплектование и маркировка приборов',group='assembly')
        self.prop('sfz_gongjuxiang',-5064,2405,group='assembly')
        self.prop('sfz_wenjian_34',-5066,2405,group='assembly')
        self.prop('sfz_peijianxiang',-5062,2405,group='assembly')
        self.counter(-5053,2406,4,role='Учёт выданных приборов',group='inventory')
        self.prop('sfz_diannao',-5052,2406,group='inventory')
        self.decor('sfz_dengzi',(-5052,71,2405),'south',role='Завхоз за учётным столом',group='inventory')
        self.cabinet('sfz_baoxiangui',-5056,2406,'north',('z',2407),role='Паспорта приборов',group='inventory')
        self.counter(-5059,2400,5,role='Островной стол контрольной сборки с обходом',group='test station')
        self.prop('sfz_gongjuxiang',-5057,2400,group='test station')
        self.prop('sfz_wenjian_35',-5059,2400,group='test station')
        self.prop('sfz_taidengai',-5056,2400,group='test station',role='Освещение контрольной сборки')
        self.crate('sfz_csmuxiang',-5050,2395,front='south',group='east instrument racks')
        self.crate('sfz_xlx_1',-5050,2405,front='north',group='inventory',role='Личные вещи у стола учёта')

    def clear_body(self,x,y,z,radius=.4):
        body=(x+.5-radius,y+.001,z+.5-radius,x+.5+radius,y+1.901,z+.5+radius)
        for q in itertools.product(range(math.floor(body[0]),math.ceil(body[3])),
                range(math.floor(body[1]),math.ceil(body[4])),range(math.floor(body[2]),math.ceil(body[5]))):
            if any(intersects(body,b) for b in self.collision(q,walk=True)):return False
        return True

    def validate(self):
        for rid,room in ROOMS.items():
            x0,x1,z0,z1=room['bounds'];y=room['feet']
            walk={(x,y,z) for x in range(x0,x1+1) for z in range(z0,z1+1) if self.clear_body(x,y,z)
                and any(abs(b[4]-y)<EPS for b in self.collision((x,y-1,z)))}
            start=room['start'];assert start in walk,('Entry blocked',rid,start)
            reached={start};queue=deque([start])
            while queue:
                p=queue.popleft()
                for dx,dz in STEP.values():
                    q=(p[0]+dx,y,p[2]+dz)
                    if q in walk and q not in reached:reached.add(q);queue.append(q)
            wanted=[t for t in self.targets if t['room']==rid]
            for target in wanted:assert target['pos'] in reached,('Inaccessible work/loot approach',rid,target)
            self.route_report.append(dict(room=rid,body=[.8,1.9],entry=start,
                reachable_cells=len(reached),targets=len(wanted),all_targets_reachable=True))
        # Validate both sides of every door and the approach aprons, with doors
        # operable; Minecraft animations/collisions still require user testing.
        for portal in self.portals:
            f=portal['facing'];dx,dz=STEP[f]
            for x,y,z in portal['leaves']:
                for d in (-1,0,1):
                    q=(x+dx*d,y,z+dz*d)
                    assert self.clear_body(*q),('Door approach obstructed',portal,q)
            if portal['outer']:
                for x,y,z in portal['leaves']:
                    for zz in range(min(z,portal['outer'])-1,max(z,portal['outer'])+2):
                        assert self.clear_body(x,y,zz),('Apron headroom',x,y,zz)
        # Descent is outside the low lintel: 71 -> 70.5 -> landing 70 -> door.
        for x in (-5115,-5114):
            assert self.clear_body(x,71,2364) and self.clear_body(x,70.5,2363.5)
            assert self.clear_body(x,70,2363) and self.clear_body(x,70,2362)
        assert self.loot, 'No live-config loot containers'


def hashes(path):
    return {str(p.relative_to(path)):digest(p) for p in path.rglob('*') if p.is_file() and p.name!='session.lock'}


def finish_door_pairs(apply=False):
    """Correct initial south-facing pairs before acceptance, using the same
    original-region backup and updating its final-state cell journal/receipt.
    The first pass used the north-facing hinge order for all pairs.
    """
    import msvcrt
    from dress_nii_offices import stage as stage_transparent
    receipts=[p for p in BACKUPS.glob(PREFIX+'*/report.json')
        if json.loads(p.read_text(encoding='utf-8')).get('applied')]
    assert len(receipts)==1
    report=receipts[0];previous=report.read_bytes();summary=json.loads(previous)
    journal_path=report.parent/'block-journal.json.gz';old_journal=journal_path.read_bytes()
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            plan=Nii(WorldView(WORLD))
            try:
                for portal in summary['portals']:
                    if portal['facing'] not in ('south','west'):continue
                    for raw,old_hinge,new_hinge in zip(portal['leaves'],('left','right'),('right','left')):
                        for dy,half in ((0,'lower'),(1,'upper')):
                            p=(raw[0],raw[1]+dy,raw[2]);old=plan.view.block(p)
                            expected=state('oak_door',facing=portal['facing'],half=half,hinge=old_hinge,open='false',powered='false')
                            after=state('oak_door',facing=portal['facing'],half=half,hinge=new_hinge,open='false',powered='false')
                            if old==after:continue
                            assert old==expected,('Changed door',p,old)
                            plan.put(p,after)
                if not plan.edits:
                    print('DOOR_PAIRS_ALREADY_CORRECT');return
                staged,changes=stage_transparent(plan)
                if not apply:
                    print('DOOR_PAIRS_DRY_RUN',len(plan.edits));return
                original=hashes(WORLD);template=hashes(INSTANCE/'projecty/projecty-world')
                originals={p:p.read_bytes() for p in staged}
                for p,b in originals.items():
                    assert hashlib.sha256(b).hexdigest()==summary['final_sha256'][str(p)],('Concurrent change',p)
                replaced=[]
                try:
                    for p,b in staged.items():
                        fd,name=tempfile.mkstemp(prefix='.nii-pair-',suffix='.tmp',dir=p.parent)
                        try:
                            with os.fdopen(fd,'wb') as stream:stream.write(b);stream.flush();os.fsync(stream.fileno())
                            assert p.read_bytes()==originals[p] and Path(name).read_bytes()==b
                            os.replace(name,p);replaced.append(p)
                        finally:
                            if Path(name).exists():Path(name).unlink()
                    actual=WorldView(WORLD)
                    for p,b in plan.edits.items():assert actual.block(p)==b
                    final=hashes(WORLD);changed={str(p.relative_to(WORLD)) for p in staged}
                    assert original.keys()==final.keys()
                    assert all(final[k]==v for k,v in original.items() if k not in changed)
                    assert hashes(INSTANCE/'projecty/projecty-world')==template
                    entries=json.loads(gzip.decompress(old_journal))
                    found=set()
                    for entry in entries:
                        p=tuple(entry['pos'])
                        if p in plan.edits:entry['after']=plan.edits[p];found.add(p)
                    assert found==set(plan.edits)
                    summary['door_pair_refinement']=dict(cells=len(found),
                        reason='South-facing pairs hinge at the two outside jambs, leaving an open centre.',
                        previous_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in originals.items()})
                    summary['final_sha256'].update({str(p):digest(p) for p in staged})
                    journal_path.write_bytes(gzip.compress(json.dumps(entries).encode()))
                    report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
                except BaseException:
                    for p in reversed(replaced):p.write_bytes(originals[p])
                    journal_path.write_bytes(old_journal);report.write_bytes(previous)
                    raise
                print('DOOR_PAIRS_VERIFIED',len(plan.edits),'cells; original backup retained; final journal updated')
            finally:plan.jar.close()
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


def run(apply=False):
    import msvcrt
    BACKUPS.mkdir(parents=True,exist_ok=True)
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            for p in BACKUPS.glob(PREFIX+'*/report.json'):
                if json.loads(p.read_text(encoding='utf-8')).get('applied'):
                    raise RuntimeError('Already applied; inspect receipt and use selective journal: '+str(p))
            plan=Nii(WorldView(WORLD))
            try:
                plan.architecture();plan.furnish();plan.validate()
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),
                    after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
                geometry={(x//16,z//16) for x,y,z in plan.edits}
                halo={(cx+dx,cz+dz) for cx,cz in geometry for dx in (-1,0,1) for dz in (-1,0,1)}
                for cx,cz in halo-geometry:
                    p=(cx*16,0,cz*16);plan.edits[p]=plan.view.block(p)
                    if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
                for cx,cz in halo:
                    plan.view.root(cx*16,cz*16)
                    raw=terrain.read_chunk_from_region(plan.view.regions[Path(plan.view.originals[cx,cz][0])],cx,cz)[0]
                    assert write_nbt(*read_nbt(raw))==raw,('NBT round trip',cx,cz)
                with tempfile.TemporaryDirectory(prefix='nii-complex-stage-',dir=BACKUPS) as folder:
                    stage=Path(folder);paths,changes=stage_plan(plan,stage)
                    for raw in paths:
                        refresh_chunk_timestamps(stage/Path(raw).name,[c for c in changes if plan.view.originals[c][0]==raw])
                    summary=dict(world=str(WORLD),applied=False,game_tested=False,rooms=ROOMS,
                        cells=len(journal),geometry_chunks=len(geometry),lighting_halo_chunks=len(halo-geometry),
                        regions=sorted(paths),doors=len(plan.portals),visible_decor=len(plan.cards),loot_containers=len(plan.loot),
                        furniture=plan.cards,geometry_cards=plan.geometry_cards,targets=plan.targets,routes=plan.route_report,
                        portals=plan.portals,validation='Exact NBT round-trip; model elements + cached collisions; actual support; '
                        'measured rear-wall gaps; all work/loot approaches reachable with 0.8x1.9 body; '
                        'two-wall entry aprons and descent headroom; unchanged cells/metadata/BE/compressed chunks; '
                        'light/heightmaps invalidated with one-chunk halo; MCA timestamps refreshed.')
                    brief={k:v for k,v in summary.items() if k not in ('furniture','geometry_cards','targets','portals','rooms')}
                    if not apply:
                        print('DRY_RUN_VERIFIED',json.dumps(brief,ensure_ascii=False),flush=True);return
                    original=hashes(WORLD);template=hashes(INSTANCE/'projecty/projecty-world')
                    backup=BACKUPS/(PREFIX+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                    targets={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths}
                    originals={p:plan.view.regions[p] for p in targets}
                    for p,data in originals.items():
                        assert p.read_bytes()==data,('Concurrent edit',p)
                        (backup/p.name).write_bytes(data)
                        assert digest(backup/p.name)==hashlib.sha256(data).hexdigest()
                    summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in originals.items()},
                        final_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in targets.items()})
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
                    replaced=[]
                    try:
                        for p in targets:assert p.read_bytes()==originals[p]
                        for p,data in targets.items():
                            fd,name=tempfile.mkstemp(prefix='.nii-complex-',suffix='.tmp',dir=p.parent)
                            try:
                                with os.fdopen(fd,'wb') as stream:stream.write(data);stream.flush();os.fsync(stream.fileno())
                                assert Path(name).read_bytes()==data
                                os.replace(name,p);replaced.append(p)
                            finally:
                                if Path(name).exists():Path(name).unlink()
                        actual=WorldView(WORLD)
                        for p,b in plan.edits.items():
                            assert actual.block(p)==b,('Saved cell',p)
                            assert actual.entities.get(p)==plan.bes.get(p),('Saved BE',p)
                        final=hashes(WORLD);changed={str(Path(raw).relative_to(WORLD)) for raw in paths}
                        assert final.keys()==original.keys()
                        assert all(final[k]==v for k,v in original.items() if k not in changed)
                        assert all(digest(p)==summary['final_sha256'][str(p)] for p in targets)
                        assert hashes(INSTANCE/'projecty/projecty-world')==template,'Template changed'
                        summary.update(applied=True,unchanged_world_files_verified=len(final)-len(changed),template_unchanged=True)
                        report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup/p.name,p);assert digest(p)==summary['original_sha256'][str(p)]
                        raise
                    print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items()
                        if k not in ('furniture','geometry_cards','targets','portals','rooms')},ensure_ascii=False),flush=True)
            finally:plan.jar.close()
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    parser.add_argument('--finish-door-pairs',action='store_true')
    args=parser.parse_args()
    (finish_door_pairs if args.finish_door_pairs else run)(args.apply)
