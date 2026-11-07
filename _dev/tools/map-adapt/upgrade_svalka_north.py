"""Authored northern Svalka plans. Offline/read-only entry point; no publisher.

The root runner owns locking, staging, backup, publication and reread. This
module refuses a changed survey and only returns an OfficePlan-compatible plan.
"""
from __future__ import annotations

import copy
import hashlib
import itertools
import json
import math
from collections import Counter

from dress_agroprom import (AIR, NATURAL, HORIZONTAL, INSTANCE, WorldView,
                           state, unpacked_position)
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get
from rebuild_vehicle_cemetery import Cemetery
from rework_svalka_checkpoint import Checkpoint
from smooth_terrain import framed_be

WORLD = INSTANCE / 'saves/projecty-world'
BOUNDS = [(-4467, -4417, 70, 82, 1937, 2000),
          (-4070, -4015, 73, 92, 2045, 2078),
          (-4075, -3992, 70, 89, 1965, 2026),
          (-4388,-4350,69,76,1928,1957),
          (-4315,-4290,69,76,1918,1938),
          (-4271,-4256,69,76,1901,1923),
          (-4348,-4340,69,76,1921,1938),
          (-4325,-4317,69,76,1977,1994),
          (-4255,-4247,69,76,1906,1923),
          (-4293,-4274,69,76,1973,1982),
          (-4378,-4359,69,76,2052,2061),
          (-4345,-4330,69,76,2031,2039),
          (-4342,-4327,69,76,1985,1993),
          (-4278,-4263,69,76,1954,1962),
          (-4134,-4090,70,83,1897,1947),
          (-4022,-4012,72,80,1906,1923),
          (-3836,-3821,69,78,1996,2017),
          (-3703,-3695,71,79,2110,2127)]
SURVEY_SHA = 'e0f610d640260968f40a362ed0b336c3e0fa78c3e278c303a409ddcb84e40d72'
BUSES = [(-4450, 73, 1962), (-4443, 73, 1962),
         (-4436, 73, 1962), (-4424, 73, 1980)]
EXTRA_BUSES = [(-4386,70,1942),(-4378,70,1942),(-4370,70,1942),
               (-4313,70,1923),(-4269,70,1908),(-4262,70,1903),
               (-4346,70,1923),(-4323,70,1979),(-4253,70,1908)]
EXTRA_GOLD_TRUCKS = [(-4364,70,1930),(-4364,70,1936),(-4363,70,1943),
                     (-4305,70,1932),(-4343,71,2033),(-4340,70,1987),(-4276,70,1956)]
EXTRA_BLUE_TRUCKS = [(-4307,70,1921),(-4290,70,1976),(-4375,70,2055)]


def cells(bounds):
    a, b, c, d, e, f = bounds
    return itertools.product(range(a, b+1), range(c, d+1), range(e, f+1))


def survey(view):
    h = hashlib.sha256()
    for bound in BOUNDS:
        for p in cells(bound):
            h.update(json.dumps([p, view.block(p), view.entities.get(p)],
                                sort_keys=True).encode())
    return h.hexdigest()


class North(OfficePlan):
    # Same measured rounded buses/truck as the earlier cemetery, used only in
    # their own independently surveyed northern parking spaces.
    pos = Cemetery.pos
    part = Cemetery.part
    top = Cemetery.top
    panel = Cemetery.panel
    wheels = Cemetery.wheels
    bus = Cemetery.bus
    truck = Cemetery.truck
    car = Cemetery.car
    decor = Checkpoint.decor

    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS
        self.geometry, self.roles = {}, {}
        self.vehicles, self.groups = [], []
        self.retained_cargo = set()
        self.section = ''
        self.parts = Counter()
        self.walks = []
        self.summary = {}
        self.validation = {}

    def put(self, p, block, entity=None):
        assert any(a <= p[0] <= b and c <= p[1] <= d and e <= p[2] <= f
                   for a,b,c,d,e,f in BOUNDS), ('outside northern bounds', p)
        be = self.view.entities.get(p)
        assert not be or get(be, 'id').startswith('framedblocks:'), ('protected BE', p)
        old = get(self.view.block(p), 'Name')
        assert not old.startswith('zcraft_decorations:'), ('existing decor', p)
        self.edits[p] = block
        self.bes.pop(p, None)
        self.geometry.pop(p,None)
        self.roles.pop(p,None)
        if entity:
            self.bes[p] = entity
        self.parts[self.section] += 1

    def block(self, x, y, z, material, **props):
        self.put((x,y,z), state(material, **props))

    def shape(self, p, material, heights=(4,4,4,4), face='up'):
        entity = framed_be(*p, 'minecraft:'+material)
        entity.update(id=(8,'framedblocks:framed_collapsible_block'),
                      face=(3,1 if face == 'up' else 0),
                      offsets=(3,sum((16-v) << (5*i) for i,v in enumerate(heights))))
        self.put(p, state('framedblocks:framed_collapsible_block', face=face,
                          solid='true', waterlogged='false', rot_split_line='false'), entity)

    def group(self, label, action, approach, **extra):
        self.groups.append(dict(label=label, action=action, approach=approach, **extra))

    def route(self, label, points, y):
        # Check 0.8 x 1.9 m body against full blocks and actual decor parts.
        # Terrain/support is checked separately at each route point.
        boxes = []
        for x,z in points:
            body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
            for yy in (y,y+1):
                n=get(self.current((x,yy,z)), 'Name')
                assert n in AIR or n=='zcraft_decorations:collision_proxy', ('route block',label,(x,yy,z),n)
            below=self.current((x,y-1,z))
            n=get(below,'Name')
            assert n not in AIR and not n.startswith('framedblocks:'), ('route unsupported',label,(x,y,z),n)
            assert not (n.endswith('_slab') and get(get(below,'Properties',{}),'type')=='bottom'), ('route low slab',label,(x,y,z))
            for b,name,pos in self.boxes:
                assert not intersects(body,b), ('route model',label,name,pos)
            for card in self.anchors:
                shape=self.shapes[f"{card['id']}|{HORIZONTAL[card['facing']]}|FULL"]
                for raw_offset,local_boxes in shape['shapes'].items():
                    off=unpacked_position(raw_offset)
                    for b in local_boxes:
                        collision=tuple(card['pos'][i]+off[i]+b[i] for i in range(3))+tuple(
                            card['pos'][i]+off[i]+b[i+3] for i in range(3))
                        assert not intersects(body,collision), ('route collision',label,card['id'],card['pos'])
            boxes.append(body)
        self.walks.append(dict(label=label, points=len(points), y=y, clearance=[.8,1.9]))

    def vehicles_north(self):
        self.section='Four northern buses and the repair truck'
        for index,origin in enumerate(BUSES):
            x,y,z=origin
            for p in cells((x,x+4,y,y+5,z,z+13)):
                n=get(self.view.block(p),'Name')
                assert n in AIR or n.startswith('framedblocks:') or n in {
                    'minecraft:yellow_terracotta','minecraft:melon','minecraft:bedrock',
                    'minecraft:coal_ore','minecraft:nether_bricks','minecraft:sponge'}, ('bus survey material',p,n)
                if n not in AIR:self.put(p,state('air'))
            self.spec=dict(kind='bus',origin=origin,axis='z',length=14,
                           bounds=(x,x+4,y,y+5,z,z+13),variant=index)
            self.bus(index)
        # Existing horizontal light-blue repair truck, preserve its orientation
        # and location; all yard/fence/ground cells lie outside this volume.
        for p in cells((-4447,-4432,73,77,1986,1991)):
            n=get(self.view.block(p),'Name')
            if n=='minecraft:oak_wall_sign':
                continue  # Original number plates, including their text/NBT.
            assert n in AIR or n.startswith('framedblocks:') or n in {
                'minecraft:light_blue_wool','minecraft:gray_wool','minecraft:nether_bricks',
                'minecraft:melon','minecraft:bedrock','minecraft:coal_ore','minecraft:diamond_block',
                'minecraft:cyan_terracotta','minecraft:glass','minecraft:black_wool','minecraft:blue_wool',
                'minecraft:oak_wall_sign','minecraft:nether_brick_slab','minecraft:lever'}, ('truck survey material',p,n)
            if n not in AIR:self.put(p,state('air'))
        self.spec=dict(kind='truck',origin=(-4446,73,1987),axis='x',length=12,
                       bounds=(-4447,-4432,73,77,1986,1991),variant=1)
        self.truck(1)
        for x in (-4446,-4433):
            for z in range(1987,1991):
                self.block(x,73,z,'iron_block')
        self.group('Северная стоянка', 'Осмотреть и разбирать машины со свободных полос между стоянками',
                   (-4428,73,1976), retained='Four bus parking spaces and horizontal truck remain')
        self.section='Vehicle stripping litter'
        for name,p,facing in [
            ('sfz_gongjuxiang',(-4448,73,1977),'east'),
            ('sfz_laji',(-4447,73,1976),'south'),
            ('sfz_laji_4',(-4442,73,1977),'east'),
            ('sfz_laji',(-4434,73,1977),'west'),
            ('sfz_zhixiang',(-4421,73,1995),'north'),
            ('sfz_laji_4',(-4418,73,1995),'west'),
            ('sfz_laji',(-4435,73,1993),'south')]:
            self.decor(name,p,facing,group='Разборка транспорта')

    def west_house(self):
        self.section='Retained northern office, weathered plinth and window frames'
        # Retain volumes, roof, openings, internal floor, sign and old stored
        # emerald-block cargo. Local plinth course explains weathering.
        for x in range(-4466,-4456):
            for z in range(1975,1996):
                for y in (74,):
                    p=(x,y,z)
                    if get(self.view.block(p),'Name')=='minecraft:light_gray_wool':
                        self.block(*p,'stone' if z%7 in (0,1) else 'gray_wool')
        # Timber lintels align with actual east windows, kept open at doorway.
        for za,zb in [(1977,1979),(1987,1989)]:
            for z in range(za,zb+1):
                p=(-4457,77,z)
                assert get(self.view.block(p),'Name')=='minecraft:light_gray_wool'
                self.block(*p,'spruce_wood',axis='z')
        # A shallow fixed awning on the intact east facade: brackets attach to
        # the wall and clear the existing sign at Y76/Z1983.
        for z in range(1981,1986):
            for x in (-4456,-4455):
                p=(x,77,z)
                assert get(self.view.block(p),'Name') in AIR
                self.shape(p,'brown_wool',(3,3,2,2) if x==-4455 else (5,5,3,3))
        for z in (1981,1985):
            self.block(-4456,76,z,'spruce_fence',north='false',south='false',east='false',west='true',waterlogged='false')
        self.section='Northern office functional groups'
        # The old eleven-block plank counter bisected this four-block room.
        # Replace that surveyed furniture row with accessible wall storage.
        for z in range(1976,1991):
            for x in range(-4461,-4457):
                p=(x,74,z)
                if get(self.view.block(p),'Name')=='minecraft:birch_planks' or p==(-4460,74,1989):
                    self.block(*p,'air')
        self.decor('sfz_huojia',(-4461,74,1976),'east',group='Запчасти вдоль северо-западной стены')
        self.decor('sfz_zhixiang',(-4461,74,1978),'east',group='Приёмка упаковки у хранения')
        self.decor('sfz_gongjuxiang',(-4458,74,1977),'east',group='Инструмент у окна')
        self.decor('sfz_xiaowenjiangui',(-4461,74,1985),'east',group='Накладные у служебной части')
        self.decor('sfz_laji',(-4461,74,1980),'south',group='Упаковка у хранения')
        self.decor('sfz_laji_4',(-4458,74,1988),'south',group='Старые бумаги у картотеки')
        self.decor('sfz_laji',(-4464,74,1988),'north',group='Бытовые следы в западной пристройке')
        self.group('Контора автобусной стоянки', 'Получить инструмент и запчасти; накладные хранятся у стены',
                   (-4460,74,1983), retained='Roof, old cargo, doorways and sign')
        self.route('Office longitudinal passage', [(-4460,z) for z in range(1977,1991)],74)

    def ruined_shed(self):
        self.section='Northern ruined shed roof and grounded timber supports'
        # Keep the irregular roof outline and missing southern/western bays.
        # Replace inconsistent planks by a restrained weathered wood palette.
        for p in cells((-4445,-4433,73,78,1941,1951)):
            s=self.view.block(p);n=get(s,'Name')
            if n in {'minecraft:birch_slab','minecraft:oak_slab'}:
                self.put(p,state('spruce_slab',type=get(get(s,'Properties',{}),'type','bottom'),waterlogged='false'))
            elif n in {'minecraft:oak_fence','minecraft:nether_brick_fence'}:
                props=copy.deepcopy(get(s,'Properties',{}))
                props.setdefault('waterlogged',(8,'false'))
                self.put(p,{'Name':(8,'minecraft:spruce_fence'),'Properties':(10,props)})
        # Four continuous posts meet the retained roof; each has a ground
        # footing, rather than leaving the old isolated fence fragments.
        for x,z in [(-4443,1943),(-4435,1943),(-4443,1949),(-4435,1949)]:
            assert get(self.view.block((x,72,z)),'Name') not in AIR
            for y in range(73,77):
                n=get(self.current((x,y,z)),'Name')
                if n in {'minecraft:bricks','minecraft:nether_bricks'}:
                    continue  # Existing masonry is the post footing.
                assert n in AIR or n in {'minecraft:sponge','minecraft:spruce_fence','minecraft:spruce_slab','minecraft:birch_planks'} or n.startswith('framedblocks:'), ('shed post conflict',x,y,z,n)
                self.block(x,y,z,'spruce_wood',axis='y')
        self.section='Ruined shed sorting bay and floor clutter'
        self.decor('sfz_gongjuxiang',(-4439,73,1945),'east',group='Рабочий инструмент под уцелевшей кровлей')
        self.decor('sfz_zhixiang',(-4439,73,1948),'south',group='Разобранные детали под навесом')
        self.decor('sfz_laji',(-4437,73,1948),'east',group='Упаковка у сортировки')
        self.decor('sfz_laji_4',(-4441,73,1946),'east',group='Наносной сор у сломанной стены')
        self.group('Разрушенный сортировочный навес', 'Пройти через открытый западный край к месту разбора деталей',
                   (-4442,73,1947), retained='Broken outline, partial roof, old masonry')
        # The compact yellow/melon relic at the north edge is a separate car,
        # caught in the ruined shed; retain its spot, remove its blocky roof.
        self.section='Compact shell at the northern ruined shed'
        self.clear_vehicle((-4440,-4437,73,76,1939,1942))
        self.spec=dict(kind='car',origin=(-4440,73,1939),axis='z',length=4,
                       paint='brown_wool',bounds=(-4440,-4437,73,76,1939,1942),variant=0)
        self.car()

    def tanks(self):
        self.section='Two retained fuel tanks, metal shell and restrained rust seams'
        for cx in (-4055,-4030):
            for x in range(cx-11,cx+12):
                for z in range(2050,2073):
                    for y in range(75,89):
                        p=(x,y,z);s=self.view.block(p);n=get(s,'Name')
                        if n=='minecraft:nether_bricks':
                            # Only exposed cylinder skin and top deck; the old
                            # filled mass remains untouched behind this skin.
                            exposed=any(get(self.view.block((x+dx,y,z+dz)),'Name') in AIR
                                        or get(self.view.block((x+dx,y,z+dz)),'Name').startswith('framedblocks:')
                                        for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)))
                            if exposed or y==88:
                                mat='gray_wool' if y in (75,81,87) else 'brown_wool'
                                if (x==cx-7 and z<2061) or (x==cx+6 and z>2061):mat='brown_wool'
                                self.block(*p,mat)
                        elif n.startswith('framedblocks:'):
                            be=self.view.entities.get(p)
                            if not be:continue
                            camo=get(get(be,'camo',{}),'state',{})
                            if get(camo,'Name')=='minecraft:nether_bricks':
                                changed=copy.deepcopy(be)
                                changed['camo'][1]['state']=(10,state('gray_wool' if y in (75,81,87) else 'brown_wool'))
                                self.put(p,copy.deepcopy(s),changed)
            # Cambered steel cap replaces the incongruous perimeter cage.
            # Every cap cell sits on a retained full roof block at Y88.
            for x in range(cx-10,cx+11):
                for z in range(2051,2072):
                    if get(self.view.block((x,88,z)),'Name') in AIR:continue
                    p=(x,89,z);n=get(self.view.block(p),'Name')
                    assert n in AIR or n=='minecraft:iron_bars'
                    heights=tuple(max(1,min(8,round(8-math.hypot(x+dx-cx-.5,z+dz-2061.5)*.65)))
                                  for dx,dz in ((0,0),(0,1),(1,1),(1,0)))
                    self.shape(p,'gray_wool',heights)
            # Full-height attached ladder, with free ground approach and top
            # landing. The support plane is the original south cylinder wall.
            for y in range(75,89):
                p=(cx,y,2072)
                assert get(self.current(p),'Name') in AIR
                assert get(self.current((cx,y,2071)),'Name') not in AIR
                self.block(*p,'ladder',facing='south',waterlogged='false')
            for x in range(cx-1,cx+2):
                for z in (2070,2071):
                    self.block(x,89,z,'iron_block')
            self.block(cx,89,2072,'ladder',facing='south',waterlogged='false')
            for x in (cx-1,cx+1):
                self.block(x,90,2071,'iron_bars',north='false',south='false',east='true',west='true',waterlogged='false')
            self.block(cx,90,2070,'iron_trapdoor',facing='south',half='bottom',open='false',powered='false',waterlogged='false')
            self.group('Цистерна '+str(cx), 'Обслуживать люк с южной приставной лестницы; подход оставлен свободным',
                       (cx,75,2074), retained='Original cylinder, height and rounded circumference')
            for y in range(75,90):
                assert get(self.current((cx,y,2072)),'Name')=='minecraft:ladder'
                assert get(self.current((cx,y,2071)),'Name') in {
                    'minecraft:brown_wool','minecraft:gray_wool','minecraft:iron_block','minecraft:stone'}
            assert get(self.current((cx,90,2071)),'Name') in AIR
            assert get(self.current((cx,91,2071)),'Name') in AIR
        self.section='Tank maintenance aprons, valve service and localized debris'
        for cx in (-4055,-4030):
            for x in range(cx-3,cx+4):
                for z in range(2072,2077):
                    p=(x,74,z)
                    n=get(self.view.block(p),'Name')
                    assert n in {'minecraft:grass_block','minecraft:dirt','minecraft:stone','minecraft:gravel'} or n.startswith('framedblocks:'), ('tank apron',p,n)
                    self.block(*p,'stone' if z==2076 else 'light_gray_wool')
            self.decor('sfz_gongjuxiang',(cx-2,75,2074),'east',group='Ремонт люка и арматуры')
            self.decor('sfz_zhixiang',(cx+2,75,2075),'north',group='Запасные прокладки у обслуживания')
            self.decor('sfz_laji',(cx-2,75,2076),'north',group='Ветошь и упаковка у ремонта')
            self.decor('sfz_laji_4',(cx+3,75,2074),'west',group='Наносной сор у края площадки')
            self.route('Tank '+str(cx)+' ladder approach',[(cx,z) for z in range(2073,2077)],75)

    def station(self):
        self.section='Retained skeletal station, structural weathering and open working bay'
        # Preserve its recognisable incomplete concrete frame, stepped ruin
        # and old metal staircase. Rust/water staining occurs at beam joints,
        # not as uniform noise across the whole facade.
        for p in cells((-4040,-4001,73,87,1971,2005)):
            x,y,z=p
            if get(self.view.block(p),'Name')=='minecraft:quartz_block':
                if y in (73,77,81,85) and (x%5==4 or z in (1978,1998)):
                    self.block(*p,'light_gray_wool' if y!=73 else 'gray_wool')
        # Shelter is inserted into the western service yard only, below and
        # apart from the surviving tall frame. Four grounded posts and beams.
        for x in range(-4040,-4031):
            for z in range(1995,2004):
                p=(x,72,z);n=get(self.view.block(p),'Name')
                assert n in {'minecraft:stone','minecraft:cobblestone','minecraft:mossy_cobblestone','minecraft:grass_block','minecraft:gravel','minecraft:dirt'} or n.startswith('framedblocks:')
                self.block(*p,'stone' if x==-4040 or z==2003 else 'light_gray_wool')
                # Level only old paving slabs inside this new service pad.
                if get(self.view.block((x,73,z)),'Name')=='minecraft:smooth_stone_slab':
                    self.block(x,73,z,'air')
        for x in (-4040,-4032):
            for z in (1995,2003):
                for y in range(73,77):
                    assert get(self.current((x,y,z)),'Name') in AIR
                    self.block(x,y,z,'spruce_wood',axis='y')
        for x in range(-4040,-4031):
            for z in range(1995,2004):
                assert get(self.current((x,77,z)),'Name') in AIR
                self.shape((x,77,z),'brown_wool',(3,5,5,3) if z<=1998 else (5,3,3,5))
        for x in range(-4040,-4031):
            for z in (1995,2003):
                self.block(x,76,z,'spruce_wood',axis='x')
        self.section='Station salvage work, stores and floor clutter'
        for name,p,f in [
            ('sfz_huojiaman',(-4039,73,1996),'east'),
            ('sfz_gongjuxiang',(-4037,73,1996),'south'),
            ('sfz_zhixiang',(-4034,73,2001),'west'),
            ('sfz_zhixiang',(-4039,73,2001),'east'),
            ('sfz_laji',(-4037,73,2002),'north'),
            ('sfz_laji_4',(-4034,73,1996),'west'),
            ('sfz_laji',(-4039,73,1998),'south'),
        ]:
            self.decor(name,p,f,group='Сортировка снятого металла под навесом станции')
        self.group('Руины станции', 'Снять пригодную деталь с каркаса → сортировать под навесом → убрать в пристенный ряд',
                   (-4036,73,1999), retained='Tall concrete skeleton, broken floor bays and old stairs')
        self.route('Station shelter through route',[(-4036,z) for z in range(1996,2004)],73)

        self.section='Station southern trucks and preserved cage outbuilding'
        for index,x in enumerate((-4044,-4037)):
            bounds=(x,x+3,73,77,2010,2021)
            self.clear_vehicle(bounds)
            self.spec=dict(kind='truck',origin=(x,73,2010),axis='z',length=12,
                           bounds=bounds,variant=index)
            self.truck(index)
        # This is a barred utility enclosure, not an intact residential hut.
        # Keep its cage, two original entrances and irregular masonry outline;
        # give the surviving cap one coherent metal material.
        for p in cells((-4057,-4050,73,77,2010,2023)):
            s=self.view.block(p);n=get(s,'Name')
            if n=='minecraft:nether_bricks' and p[1]>=75:
                self.block(*p,'brown_wool')
            elif n.startswith('framedblocks:'):
                be=self.view.entities.get(p)
                if be and get(get(get(be,'camo',{}),'state',{}),'Name')=='minecraft:nether_bricks':
                    changed=copy.deepcopy(be)
                    changed['camo'][1]['state']=(10,state('brown_wool'))
                    self.put(p,copy.deepcopy(s),changed)
        for n,p,f in [('sfz_gongjuxiang',(-4055,73,2012),'east'),
                      ('sfz_zhixiang',(-4052,73,2017),'east'),
                      ('sfz_laji',(-4055,73,2015),'south'),
                      ('sfz_laji_4',(-4053,73,2022),'east'),
                      ('sfz_laji',(-4039,73,2023),'east')]:
            self.decor(n,p,f,group='Разбор и хранение у южной ограды станции')
        self.group('Южный двор станции', 'Разбирать два старых грузовика и хранить инструмент в уцелевшей сетчатой будке',
                   (-4046,73,2017),retained='Old service enclosure and both vehicle slots')

    def clear_vehicle(self,bounds):
        materials={'minecraft:'+n for n in (
            'gold_block','nether_bricks','netherrack','nether_brick_stairs',
            'light_gray_wool','hay_block','melon','orange_terracotta','glass',
            'light_blue_wool','black_wool','lever','diamond_block','cyan_terracotta',
            'blue_wool','yellow_terracotta','bedrock','coal_ore','gray_wool','brown_wool',
            'oak_planks','nether_brick_slab')}
        for p in cells(bounds):
            n=get(self.view.block(p),'Name')
            if n in materials or (n.startswith('framedblocks:') and n!='framedblocks:framed_collapsible_block'):
                self.put(p,state('air'))

    def scattered_vehicles(self):
        self.section='Remaining northern vehicle groups'
        for index,origin in enumerate(EXTRA_BUSES):
            x,y,z=origin;bounds=(x,x+4,y,y+4,z,z+13)
            self.clear_vehicle(bounds)
            self.spec=dict(kind='bus',origin=origin,axis='z',length=14,
                           bounds=bounds,variant=index+4)
            self.bus(index%4)
        for index,origin in enumerate(EXTRA_GOLD_TRUCKS):
            x,y,z=origin;bounds=(x,x+11,y,y+4,z,z+4)
            self.clear_vehicle(bounds)
            self.spec=dict(kind='truck',origin=origin,axis='x',length=12,
                           bounds=bounds,variant=index+3)
            self.truck(index%6)
        for index,origin in enumerate(EXTRA_BLUE_TRUCKS):
            x,y,z=origin;bounds=(x-1,x+14,y,y+4,z-1,z+4)
            self.clear_vehicle(bounds)
            self.spec=dict(kind='truck',origin=origin,axis='x',length=12,
                           bounds=bounds,variant=index+10)
            self.truck(index%6)
            # Preserve original number-plate signs. New bumper supports them.
            for p in cells(bounds):
                if get(self.view.block(p),'Name')=='minecraft:oak_wall_sign':
                    prop=get(get(self.view.block(p),'Properties',{}),'facing')
                    dx,dz={'west':(1,0),'east':(-1,0),'north':(0,1),'south':(0,-1)}[prop]
                    self.block(p[0]+dx,p[1],p[2]+dz,'iron_block')
        self.section='Localized stripping traces among northern parking groups'
        for n,p,f in [('sfz_laji',(-4384,70,1956),'east'),
                      ('sfz_zhixiang',(-4377,70,1957),'south'),
                      ('sfz_laji_4',(-4372,70,1957),'east'),
                      ('sfz_laji',(-4345,70,1938),'east'),
                      ('sfz_gongjuxiang',(-4322,71,1994),'south'),
                      ('sfz_laji',(-4320,71,1994),'east'),
                      ('sfz_laji_4',(-4268,70,1923),'east')]:
            self.decor(n,p,f,group='Разборка северных стоянок')
        self.group('Разрозненные северные стоянки', 'Обойти сохранённые места автобусов и грузовиков; разобранные детали остаются у кромок стоянок',
                   (-4346,70,1938),retained='All nineteen further vehicle positions, yard terrain and roads')

    def northern_exit(self):
        self.section='Northern exit shelter and road-side structure'
        # The green object is a narrow cargo cabin, not a truck. Keep its floor,
        # emerald cargo, glazing, doors and thin original footprint. Only roof
        # thickness and a weathered sill course are corrected.
        for p in cells((-4108,-4092,73,77,1921,1927)):
            s=self.view.block(p);n=get(s,'Name')
            if n=='minecraft:blue_wool' and p[1]==76:
                self.shape(p,'blue_wool',(3,3,3,3))
            elif n=='minecraft:green_terracotta' and p[1]==73:
                self.block(*p,'brown_wool')
        for n,p,f in [('sfz_gongjuxiang',(-4104,73,1928),'east'),
                      ('sfz_zhixiang',(-4101,73,1928),'south'),
                      ('sfz_laji',(-4099,73,1928),'north'),
                      ('sfz_laji_4',(-4106,73,1930),'east')]:
            self.decor(n,p,f,group='Обслуживание северного выхода у грузовой бытовки')
        self.group('Северный выход', 'Пройти по старой дороге к выходу; инструмент и упаковка у грузовой бытовки за пределами проезда',
                   (-4103,73,1927),retained='Road, barrier, exit zone, cargo and shelter openings')

    def yellow_machine(self):
        self.section='Yellow excavator retained, thinner tracks and cab details'
        # The yellow structure is an excavator: its curved boom and bucket are
        # deliberately retained. Narrower track plates and dark cab glazing
        # refine the original machine without replacing it by a generic hut.
        for p in cells((-4020,-4015,73,78,1908,1921)):
            s=self.view.block(p);n=get(s,'Name')
            if n=='minecraft:smooth_stone_slab' and p[1]==73:
                self.shape(p,'gray_wool',(8,8,8,8))
            elif n=='minecraft:glass':
                self.block(*p,'gray_stained_glass')
        for n,p,f in [('sfz_gongjuxiang',(-4021,73,1915),'east'),
                      ('sfz_laji',(-4021,73,1918),'south'),
                      ('sfz_laji_4',(-4013,73,1914),'east')]:
            self.decor(n,p,f,group='Обслуживание оставленного экскаватора')
        self.group('Жёлтый экскаватор', 'Осмотреть кабину и ходовую с боковой площадки, обойти старый ковш',
                   (-4021,73,1917),retained='Yellow body, articulated boom, bucket and machine position')

    def eastern_bus_shells(self):
        self.section='Two isolated eastern bus shells'
        for i,origin in enumerate([(-3827,71,1999),(-3701,73,2112)]):
            x,y,z=origin;bounds=(x,x+4,y,y+4,z,z+13)
            self.clear_vehicle(bounds)
            self.spec=dict(kind='bus',origin=origin,axis='z',length=14,
                           bounds=bounds,variant=i+20)
            self.bus(2+i)
            self.group('Отдельный остов автобуса '+str(x), 'Обойти старый кузов с боковой стороны; разобранная тара остаётся у заднего края',
                       (x+2,y,z+15),retained='Separate old parking space, neighbouring fence and vegetation')
        for n,p,f in [('sfz_zhixiang',(-3825,71,2015),'south'),
                      ('sfz_laji',(-3827,71,2015),'east'),
                      ('sfz_laji_4',(-3700,73,2127),'east'),
                      ('sfz_laji',(-3697,73,2127),'east')]:
            self.decor(n,p,f,group='Упаковка и остатки разборки отдельных кузовов')

    def build(self):
        actual=survey(self.view)
        assert actual==SURVEY_SHA, ('Northern source differs, resurvey required',actual)
        self.vehicles_north()
        self.west_house()
        self.ruined_shed()
        self.tanks()
        self.station()
        self.scattered_vehicles()
        self.northern_exit()
        self.yellow_machine()
        self.eastern_bus_shells()
        # The authored vehicle cells cannot consume adjacent natural ground.
        # Netherrack here is a confirmed legacy load-bed/roof material.
        for spec in self.vehicles:
            for p in cells(spec['bounds']):
                old=get(self.view.block(p),'Name')
                if p in self.edits and old in NATURAL-{'minecraft:netherrack'}:
                    raise AssertionError(('vehicle modifies terrain',spec['origin'],p,old))
        Cemetery.validate(self,self.vehicles,len(self.vehicles))
        # Keep only effective changes; this also makes the publisher's journal
        # and changed-chunk statistics correspond exactly to the actual patch.
        for p in list(self.edits):
            if self.edits[p]==self.view.block(p) and self.bes.get(p)==self.view.entities.get(p):
                del self.edits[p]
                self.bes.pop(p,None)
        self.validation=dict(routes=self.walks,decor_models=len(self.anchors),
                             decor_geometry='installed visual elements and FULL collision cache',
                             expected_buses=len(BUSES)+len(EXTRA_BUSES)+2,
                             expected_trucks=3+len(EXTRA_GOLD_TRUCKS)+len(EXTRA_BLUE_TRUCKS),
                             vehicles_geometrically_connected=len(self.vehicles),
                             protected_template_changed=False,game_tested=False)
        self.summary=dict(label='Север Свалки: автобусная стоянка, контора, разрушенный навес, цистерны и станция',
                          cells=len(self.edits),block_entities=len(self.bes),
                          parts=dict(self.parts),groups=self.groups,validation=self.validation)
        return self


def build(view):
    plan=North(view)
    try:
        return plan.build()
    except BaseException:
        plan.jar.close()
        raise


if __name__=='__main__':
    plan=build(WorldView(WORLD))
    try:
        print(json.dumps(plan.summary,ensure_ascii=False,indent=2))
    finally:
        plan.jar.close()
