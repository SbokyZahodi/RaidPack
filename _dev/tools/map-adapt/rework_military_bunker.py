"""Rebuild the military bunker in saves/projecty-world. Dry-run unless --apply.

Offline only: exact cell journal, installed model/collision checks, staged
regions, exclusive session lock, SHA-256 backups and selective change checks.
The character template, zones, entities and existing upper warehouse are kept.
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

from dress_agroprom import (AIR, INSTANCE, HORIZONTAL, DIRECTION, WorldView,
    state, digest, packed_position, unpacked_position, stage_plan, verify_changed)
from dress_nii_offices import OfficePlan, intersects
from fortify_military_warehouse import refresh_chunk_timestamps
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
PREFIX = 'smooth-military-bunker-'
EPS = 1e-5
FACES = {'down': 0, 'up': 1, 'north': 2, 'south': 3, 'west': 4, 'east': 5}
# All new shells were surveyed as solid stone, with substantial rock cover.
ROOMS = {
    'garage': (-5467, -5447, 2081, 2106, 74),
    'radio': (-5467, -5451, 2107, 2119, 72),
    'quarters': (-5495, -5481, 2079, 2096, 72),
    'power': (-5465, -5451, 2068, 2080, 72),
}


class Bunker(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()
        self.cards, self.routes, self.targets, self.trucks = [], [], [], []
        self.special = {}  # Conservative collision boxes for authored blocks.
        self.rooms = {}

    def name(self, p):
        return get(self.current(p), 'Name')

    def put(self, p, block, entity=None):
        x, y, z = p
        assert -5496 <= x <= -5446 and 66 <= y <= 80 and 2067 <= z <= 2170, p
        original = self.view.block(p)
        oldbe = self.view.entities.get(p)
        # Only the explicitly removed legacy table may lose existing BE data.
        if oldbe:
            assert (-5477 <= x <= -5474 and 67 <= y <= 70 and 2091 <= z <= 2108
                    and get(oldbe, 'id').startswith('framedblocks:')), ('Protected BE', p)
        assert not any(t in get(original, 'Name') for t in ('leaves', '_wood', '_log')), p
        if original == block and oldbe == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        self.bes.pop(p, None)
        if entity:
            self.bes[p] = copy.deepcopy(entity)

    def block(self, x, y, z, material, **props):
        self.put((x, y, z), state(material, **props))

    def box(self, x0, x1, y0, y1, z0, z1, material, **props):
        for p in itertools.product(range(x0, x1+1), range(y0, y1+1), range(z0, z1+1)):
            self.put(p, state(material, **props))

    def frame(self, p, material, face='up', depths=(16, 16, 16, 16)):
        assert len(depths) == 4 and all(0 <= d <= 16 for d in depths)
        be = framed_be(*p, get(state(material), 'Name'))
        be.update(id=(8, 'framedblocks:framed_collapsible_block'), face=(3, FACES[face]),
                  offsets=(3, sum((16-d) << (i*5) for i, d in enumerate(depths))))
        self.put(p, state('framedblocks:framed_collapsible_block', face=face,
                          waterlogged='false', solid='true', rot_split_line='false'), be)
        # Routes use the full occupied cell, a conservative bound.
        self.special[p] = [(*p, p[0]+1, p[1]+1, p[2]+1)]

    def sign(self, p, facing, lines):
        assert len(lines) <= 4
        text = [json.dumps({'text': s}, ensure_ascii=False) for s in lines]
        text += ['{"text":""}'] * (4-len(text))
        side = {'messages': (9, (8, text)), 'color': (8, 'black'), 'has_glowing_text': (1, 0)}
        be = dict(id=(8, 'minecraft:sign'), x=(3, p[0]), y=(3, p[1]), z=(3, p[2]),
                  front_text=(10, side), back_text=(10, copy.deepcopy(side)), is_waxed=(1, 1))
        self.put(p, state('oak_wall_sign', facing=facing, waterlogged='false'), be)
        self.special[p] = []

    def shell(self, label):
        x0, x1, z0, z1, roof = ROOMS[label]
        assert all(self.view.block((x,y,z)) == state('stone')
                   for x in range(x0,x1+1) for y in range(66,roof+1) for z in range(z0,z1+1)), label
        self.rooms[label] = dict(bounds=[x0,66,z0,x1,roof,z1], floor=67,
                                 interior_height=roof-67)
        for x in range(x0,x1+1):
            for z in range(z0,z1+1):
                self.block(x,66,z,'smooth_stone')
                self.block(x,roof,z,'stone_bricks')
                for y in range(67,roof):
                    wall = x in (x0,x1) or z in (z0,z1)
                    material = ('gray_terracotta' if y==68 else 'stone_bricks') if wall else 'air'
                    # Gray terracotta is a painted pale panel in this resource pack.
                    self.block(x,y,z,material)
        for z in range(z0+3,z1,6):
            self.box(x0+1,x1-1,roof-1,roof-1,z,z,'polished_andesite')
            for x in (x0+3,x1-3):
                self.block(x,roof-1,z,'sea_lantern')
        # Confirm at least four unchanged full stone blocks above every ceiling.
        for x in range(x0,x1+1):
            for z in range(z0,z1+1):
                assert all(get(self.view.block((x,y,z)),'Name')=='minecraft:stone'
                           for y in range(roof+1,roof+5)), ('Insufficient rock cover',label,x,z)

    def opening(self, x0,x1,z0,z1,height=3):
        self.box(x0,x1,66,66,z0,z1,'smooth_stone')
        self.box(x0,x1,67,66+height,z0,z1,'air')

    def native_counter(self, x0,x1,z):
        self.box(x0,x1,67,67,z,z,'iron_block')

    def decor(self, name, pos, facing='north', *, role, group, use=None,
              wall=None, tabletop=False, floor_tolerance=.008):
        boxes = self.visual_boxes(name,pos,facing)
        bottom = min(b[1] for b in boxes)
        supports = []
        for b in boxes:
            for q in itertools.product(*(range(math.floor(b[i]+EPS), math.ceil(b[i+3]-EPS)) for i in range(3))):
                n=self.name(q)
                if n in AIR:
                    continue
                # Tiny authored foot/handle overhangs are measured, not ignored wholesale.
                cell=(*q,q[0]+1,q[1]+1,q[2]+1)
                penetration=min(min(b[i+3],cell[i+3])-max(b[i],cell[i]) for i in range(3))
                assert penetration <= floor_tolerance, ('Model/architecture intersection',name,pos,q,n,penetration)
            for old,other,op in self.boxes:
                assert not intersects(b,old), ('Model overlap',name,pos,other,op)
        assert abs(bottom-pos[1]) <= floor_tolerance, ('Unsupported bottom height',name,bottom,pos)
        # Each lowest part has a full cube beneath it. This also verifies the
        # actual table surface instead of the anchor cell of a furniture model.
        for b in boxes:
            if abs(b[1]-bottom) > .01:
                continue
            for x in range(math.floor(b[0]+EPS),math.ceil(b[3]-EPS)):
                for z in range(math.floor(b[2]+EPS),math.ceil(b[5]-EPS)):
                    p=(x,pos[1]-1,z)
                    assert self.name(p) in {'minecraft:smooth_stone','minecraft:iron_block'}, ('No full support',name,p,self.name(p))
                    supports.append(p)
        assert supports, ('No supporting parts',name)
        shape=self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        cells={unpacked_position(k) for k in shape['shapes']} | {(0,0,0)}
        for d in sorted(cells):
            q=tuple(pos[i]+d[i] for i in range(3))
            if q[1]<pos[1]:
                assert pos[1]-q[1]==1 and self.name(q) in {'minecraft:smooth_stone','minecraft:iron_block'}
                continue
            assert self.name(q) in AIR, ('Occupied decor cell',name,q,self.name(q))
            if q==pos:
                self.put(q,state('zcraft_decorations:'+name,facing=facing))
            else:
                self.put(q,state('zcraft_decorations:collision_proxy'),dict(
                    id=(8,'zcraft_decorations:collision_proxy'),x=(3,q[0]),y=(3,q[1]),z=(3,q[2]),
                    Origin=(4,packed_position(pos)),BlockName=(8,name),Facing=(1,DIRECTION[facing])))
        bounds=[min(b[i] for b in boxes) for i in range(3)]+[max(b[i+3] for b in boxes) for i in range(3)]
        gap=None
        if wall:
            axis,plane,side=wall
            back=bounds[axis if side=='min' else axis+3]
            gap=abs(back-plane)
            assert gap<=.075, ('Furniture detached from wall',name,pos,gap)
        card=dict(id=name,pos=pos,facing=facing,role=role,group=group,use=use,
                  visible_bounds=bounds,wall=wall,wall_gap=gap,support=sorted(set(supports)),
                  fingerprint=shape['fingerprint'],collision_cells=sorted(cells),
                  tabletop=tabletop,allowed_model_contact=floor_tolerance,
                  source='Installed ZCraft model elements and FULL shape cache')
        self.cards.append(card)
        self.anchors.append(card)
        self.boxes.extend((b,name,pos) for b in boxes)
        if use:
            self.targets.append((name,tuple(use)))

    def truck(self,cx,tail,covered):
        # 3 m wide, 10 m long, three axles. Nose points south toward the turning apron.
        # All body parts are connected through the chassis to six grounded tires.
        def b(u,y,v,m,**kw):self.block(cx+u,y,tail+v,m,**kw)
        def f(u,y,v,m,face='up',depths=(16,16,16,16)):
            self.frame((cx+u,y,tail+v),m,face,depths)
        for v in range(0,10):
            b(0,67,v,'polished_blackstone')
            # Upper plates touch cargo at Y=69; the continuous central rail
            # connects the cantilevered deck to the axles, without floating loads.
            for u in (-1,1):f(u,68,v,'green_terracotta','down',(3,3,3,3))
            b(0,68,v,'polished_blackstone')
        for v in (1,3,8):
            for u in (-1,1):
                b(u,67,v,'polished_blackstone')
                # Small hubs touch the tire; no oversized full-face wheel plates.
                b(u*2,67,v,'stone_button',facing='west' if u<0 else 'east',face='wall',powered='false')
                self.special[(cx+u*2,67,tail+v)]=[]
        for v in range(0,5):
            for u in (-1,1):f(u,69,v,'green_terracotta','west' if u<0 else 'east',(3,3,3,3))
        # Tailboard, side boards and rear marker lamps.
        for u in (-1,0,1):f(u,69,0,'green_terracotta','north',(3,3,3,3))
        for u in (-1,1):b(u,68,-1,'red_terracotta')
        if covered:
            for v in range(0,5):
                for u in (-1,1):f(u,70,v,'green_terracotta','west' if u<0 else 'east',(3,3,3,3))
                for u in (-1,0,1):
                    ds=(7,7,15,15) if u<0 else (15,15,7,7) if u>0 else (15,15,15,15)
                    f(u,71,v,'green_terracotta',depths=ds)
            # Rear canvas is partially rolled up: the load bed remains visible.
            for u in (-1,0,1):f(u,70,0,'green_terracotta','north',(2,2,2,2))
        else:
            for v in (1,3):
                for u in (-1,0,1):f(u,69,v,'yellow_concrete',depths=(8,8,8,8))
        # Closed rear of cab, side windows, split windscreen, metal roof.
        for u in (-1,0,1):
            b(u,69,5,'green_terracotta')
            b(u,70,5,'green_terracotta')
            for v in (6,7):
                b(u,69,v,'green_terracotta')
                b(u,70,v,'gray_stained_glass')
                f(u,71,v,'green_terracotta',depths=(3,3,3,3))
        # Long hood and upright grille are the defining Ural silhouette.
        for v in (8,9):
            for u in (-1,0,1):
                f(u,69,v,'green_terracotta',depths=(9,7,7,9))
        for u in (-1,0,1):
            f(u,68,10,'polished_blackstone','north',(4,4,4,4))
            f(u,69,10,'iron_block' if u else 'polished_blackstone','north',(2,2,2,2))
        # Running boards, mirrors and a supported exhaust stack.
        for u in (-2,2):
            f(u,68,6,'iron_block',depths=(3,3,3,3))
            f(u,70,7,'polished_blackstone','east' if u<0 else 'west',(2,2,2,2))
        f(1,71,5,'polished_blackstone','east',(3,3,3,3))
        self.trucks.append(dict(center_x=cx,tail_z=tail,nose_z=tail+10,covered=covered,
                                axles=3,bounds=[cx-2,67,tail-1,cx+3,72,tail+11]))

    def build(self):
        for label in ROOMS:self.shell(label)
        # Clear the ad-hoc legacy props from the circulation spine. Keep the
        # north equipment, upper vault ribs, ramp, portal and upper warehouse.
        self.box(-5478,-5470,67,72,2075,2113,'air')
        self.box(-5478,-5470,66,66,2075,2113,'smooth_stone')
        self.opening(-5469,-5466,2099,2104,6)
        self.opening(-5469,-5466,2109,2111)
        self.opening(-5481,-5479,2088,2090)
        self.opening(-5460,-5458,2079,2082)
        # Flush floor markings leave the whole drive and pedestrian aisle usable.
        for z in range(2075,2114):
            if z%4<2:self.block(-5477,66,z,'yellow_concrete')
        for x in (-5463,-5456,-5449):
            for z in range(2086,2098):self.block(x,66,z,'yellow_concrete')
        for x in range(-5465,-5448):
            self.block(x,66,2098,'yellow_concrete' if x%2 else 'polished_blackstone')
        self.truck(-5460,2086,True)
        self.truck(-5453,2086,False)

        # GARAGE: north-wall repair bench, east-wall parts store, two service bays.
        self.native_counter(-5465,-5461,2082)
        self.decor('sfz_gongjuxiang',(-5463,68,2082),'south',role='Tools on repair bench',group='repair bench',tabletop=True)
        self.decor('sfz_wenjian_34',(-5465,68,2082),'south',role='Unfinished vehicle checklist',group='repair bench',tabletop=True)
        for z in (2083,2086):
            self.decor('sfz_huangsetiepigui_2',(-5448,67,z),'west',role='Spare parts locker',group='parts wall',
                       wall=(0,-5447,'max'),use=(-5449.5,67,z+.5))
        for z in (2090,2092):
            self.decor('sfz_youtong',(-5448,67,z),'north',role='Oil beside service bay',group='lubrication store')
        self.decor('sfz_zhixiang',(-5465,67,2085),'north',role='Unpacked replacement parts',group='repair bench')
        self.sign((-5464,69,2082),'south',['ПАРК № 04','Колонна к 04:30','Борт 12: готов','Борт 17: ремонт'])
        self.sign((-5448,69,2094),'west',['СЛИВ МАСЛА','Не курить','Смена не сдана','03:17'])
        self.targets += [('repair bench',(-5463.5,67,2084.5)),('garage apron',(-5458.5,67,2102.5)),
                         ('covered truck side',(-5457.5,67,2091.5)),('open truck side',(-5450.5,67,2091.5))]

        # RADIO: operators face their equipment, archive fronts face the aisle.
        self.native_counter(-5465,-5460,2108)
        self.decor('sfz_diannao',(-5464,68,2108),'south',role='Convoy dispatcher terminal',group='operator A',tabletop=True)
        self.decor('sfz_laoshishouyinji',(-5461,68,2108),'south',role='Emergency receiver',group='operator B',tabletop=True)
        for x in (-5464,-5461):
            self.decor('sfz_dengzi',(x,67,2109),'north',role='Operator seat toward north counter',group='operator '+str(x),
                       use=(x+.5,67,2111.5))
        for z in (2109,2112):
            self.decor('sfz_wenjiangui',(-5452,67,z),'west',role='Evacuation records',group='east archive',
                       wall=(0,-5451,'max'),use=(-5453.5,67,z+.5))
        self.native_counter(-5457,-5455,2117)
        self.decor('sfz_wenjian_34',(-5456,68,2117),'north',role='Unsent movement order',group='dispatch documents',tabletop=True)
        self.decor('sfz_wenjian_33',(-5457,68,2117),'north',role='Route papers',group='dispatch documents',tabletop=True)
        self.box(-5464,-5462,67,67,2114,2115,'iron_block')
        self.decor('sfz_wenjian_34',(-5463,68,2114),'north',role='Convoy briefing papers',group='briefing table',tabletop=True)
        for x in (-5464,-5462):
            self.decor('sfz_dengzi',(x,67,2113),'south',role='Briefing seat toward table',group='briefing table',
                       use=(x+.5,67,2112.0))
        self.sign((-5463,69,2118),'north',['ЖУРНАЛ СВЯЗИ','03:17 — тишина','Колонну задержать','Ждать приказа'])
        self.sign((-5465,70,2108),'south',['УЗЕЛ СВЯЗИ','Сектор «Гранит»','Эвакуация / 04','Резерв: дизель'])
        self.targets.append(('dispatch orders',(-5455.5,67,2115.5)))

        # QUARTERS: four bunks with heads at end walls, lockers and communal table.
        for x in (-5492,-5486):
            self.decor('sfz_tiejiachuang',(x,67,2080),'north',role='North wall bunk',group='sleep north',
                       wall=(2,2080,'min'),use=(x+1.6,67,2082.5))
            self.decor('sfz_tiejiachuang_2',(x,67,2095),'south',role='South wall bunk',group='sleep south',
                       wall=(2,2096,'max'),use=(x-1.0,67,2094.5))
        for z in (2084,2090):
            self.decor('sfz_huangsetiepigui_2',(-5494,67,z),'east',role='Duty shift personal kit',group='west lockers',
                       wall=(0,-5494,'min'),use=(-5492.5,67,z+.5))
        self.native_counter(-5490,-5488,2087)
        self.decor('sfz_laoshishouyinji',(-5488,68,2087),'south',role='Shift mess receiver',group='mess table',tabletop=True)
        for x in (-5490,-5489):
            self.decor('sfz_dengzi',(x,67,2088),'north',role='Mess seat at table',group='mess table',use=(x+.5,67,2090.5))
        self.decor('sfz_dengshanbao',(-5491,67,2081),'south',role='Packed bag beside north bunk',group='sleep north')
        self.decor('sfz_wenjian_34',(-5489,68,2087),'south',role='Interrupted roll call',group='mess table',tabletop=True)
        self.sign((-5482,69,2093),'west',['ДЕЖУРНАЯ СМЕНА','4 койки / 8 мест','Подъём в 04:00','Личные вещи взять'])
        self.targets.append(('quarters centre',(-5484.5,67,2088.5)))

        # POWER: independent generators, a rear service aisle and parts counter.
        for x in (-5462,-5456):
            self.decor('sfz_fadianji',(x,67,2070),'south',role='Standby diesel, isolated',group='diesel '+str(x),
                       use=(x+.5,67,2072.5))
        self.native_counter(-5464,-5462,2077)
        self.decor('sfz_gongjuxiang',(-5463,68,2077),'north',role='Breaker service kit',group='electrical repair',tabletop=True)
        self.sign((-5464,69,2074),'east',['ДИЗЕЛЬНАЯ','03:12 — перегрев','Резерв отключён','Не включать'])
        # Breaker panel and burned contact mark on the east wall, with clear approach.
        self.box(-5452,-5452,68,69,2074,2076,'iron_block')
        self.block(-5452,69,2075,'polished_blackstone')
        self.targets.append(('breaker panel',(-5453.5,67,2075.5)))

        # Direction signs on retained walls, outside the main clear travel band.
        self.sign((-5469,70,2107),'west',['ПАРК / СВЯЗЬ →','← ДЕЖУРНАЯ','ДИЗЕЛЬ: через парк','Выход: по рампе'])
        # Forecourt: shallow dry drainage at the margins, runoff stains and small
        # connected scree toes. No existing props, framed terrain or trees removed.
        for x in (-5492,-5456):
            for z in range(2157,2167):
                p=(x,72,z)
                assert self.name(p)=='minecraft:stone' and self.name((x,73,z)) in AIR, ('Drain conflict',p)
                self.block(x,72,z,'air')
                self.block(x,71,z,'gravel')
                self.features['drain_cells']+=1
                for dx in (-1,1):
                    if self.name((x+dx,72,z))=='minecraft:stone':self.block(x+dx,72,z,'mossy_cobblestone')
        for x,depths in [(-5492,(16,16,6,6)),(-5491,(6,6,0,0)),
                         (-5456,(6,6,16,16)),(-5457,(0,0,6,6))]:
            for z in (2155,2156):
                assert self.name((x,72,z))=='minecraft:stone' and self.name((x,73,z)) in AIR
                self.frame((x,73,z),'cobblestone',depths=depths)
                self.features['scree_cells']+=1
        self.validate_access()
        self.features.update(new_rooms=len(ROOMS),static_trucks=len(self.trucks),bunks=4,
                             furniture=len(self.cards),signs=sum(get(b,'id')=='minecraft:sign' for b in self.bes.values()))
        return self

    def validate_access(self):
        # Full 0.8 x 1.9 m swept prism, half-block sampling. Authored framed shapes
        # and legacy non-air cells are treated as full cubes (conservative).
        collision={}
        for a in self.cards:
            shape=self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for key,boxes in shape['shapes'].items():
                d=unpacked_position(key)
                q=tuple(a['pos'][i]+d[i] for i in range(3))
                collision[q]=[tuple(b[i]+q[i%3] for i in range(6)) for b in boxes]
        collision.update(self.special)
        def clear(q):
            x,z=q[0]/2,q[1]/2
            box=(x-.4,67,z-.4,x+.4,68.9,z+.4)
            for xx in range(math.floor(x-.4+EPS),math.ceil(x+.4-EPS)):
                for zz in range(math.floor(z-.4+EPS),math.ceil(z+.4-EPS)):
                    if self.name((xx,66,zz)) not in {'minecraft:smooth_stone','minecraft:yellow_concrete','minecraft:polished_blackstone'}:return False
                    for yy in (67,68):
                        p=(xx,yy,zz)
                        if p in collision:
                            if any(intersects(box,b) for b in collision[p]):return False
                        elif self.name(p) not in AIR:return False
            return True
        start=(-5474*2+1,2113*2+1)
        targets={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in self.targets}
        assert clear(start),'Lower ramp landing obstructed'
        queue=deque([start]);seen={start};parent={}
        while queue and not targets.keys()<=seen:
            q=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                n=q[0]+dx,q[1]+dz
                if -5495*2<n[0]<-5447*2 and 2068*2<n[1]<2119*2 and n not in seen and clear(n):
                    seen.add(n);parent[n]=q;queue.append(n)
        assert targets.keys()<=seen, ('No swept access',[(targets[q],q) for q in targets.keys()-seen])
        for q,label in targets.items():
            path=[q]
            while path[-1]!=start:path.append(parent[path[-1]])
            self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,67,z/2) for x,z in reversed(path)]))
        # The existing sloped entrance is intentionally unchanged, including its
        # 0.5-block steps. A separate headroom section covers its clear central band.
        for z in range(2114,2134):
            for x in range(-5476,-5471):
                occupied=[y for y in range(66,73) if get(self.view.block((x,y,z)),'Name') not in AIR]
                floor=max(occupied)+1
                assert all(self.current((x,y,z))==self.view.block((x,y,z)) for y in range(66,76)), ('Ramp edited',x,z)
                assert all(self.name((x,y,z)) in AIR for y in range(floor,floor+3)), ('Ramp headroom',x,z,floor)


def world_hashes(root):
    return {str(p.relative_to(root)):digest(p) for p in root.rglob('*') if p.is_file() and p.name!='session.lock'}


def repair_truck_decks(apply=False):
    """Selective correction for the first applied plan, with exact preconditions.

    The current build() already emits these supported decks. This entry point
    preserves the first deployment's receipt and can only touch its 60 deck cells.
    """
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            view=WorldView(WORLD)
            plan=type('ExactDeckPlan',(),{})()
            plan.view,plan.edits,plan.bes=view,{},{}
            for cx in (-5460,-5453):
                for z in range(2086,2096):
                    for dx in (-1,0,1):
                        p=(cx+dx,68,z)
                        expected=state('framedblocks:framed_collapsible_block',face='up',waterlogged='false',solid='true',rot_split_line='false')
                        assert view.block(p)==expected, ('Deck already repaired or differs',p)
                        old=view.entities[p]
                        assert get(old,'face')==1 and get(old,'offsets')==sum(11<<(5*i) for i in range(4))
                        assert get(get(get(old,'camo'),'state'),'Name')=='minecraft:green_terracotta'
                        if dx==0:
                            plan.edits[p]=state('polished_blackstone')
                        else:
                            new=copy.deepcopy(old)
                            new.update(face=(3,0),offsets=(3,sum(13<<(5*i) for i in range(4))))
                            plan.edits[p]=state('framedblocks:framed_collapsible_block',face='down',waterlogged='false',solid='true',rot_split_line='false')
                            plan.bes[p]=new
            # The previous operation invalidated light with a full halo. There
            # must have been no game load between it and this selective correction.
            chunks={(x//16,z//16) for x,y,z in plan.edits}
            for cx,cz in {(cx+dx,cz+dz) for cx,cz in chunks for dx in (-1,0,1) for dz in (-1,0,1)}:
                root=view.root(cx*16,cz*16)
                assert get(root,'isLightOn')==0 and 'Heightmaps' not in root
            journal=[dict(pos=p,before=view.block(p),after=b,before_entity=view.entities.get(p),after_entity=plan.bes.get(p))
                     for p,b in sorted(plan.edits.items())]
            with tempfile.TemporaryDirectory(prefix='bunker-decks-stage-',dir=BACKUPS) as folder:
                stage=Path(folder);paths,changes=stage_plan(plan,stage)
                for raw in paths:
                    refresh_chunk_timestamps(stage/Path(raw).name,[c for c in changes if view.originals[c][0]==raw])
                summary=dict(applied=False,cells=len(journal),game_tested=False,description='Deck tops at Y 69, cargo support and continuous chassis')
                if not apply:
                    print('DECK_REPAIR_DRY_RUN',json.dumps(summary));return
                original=world_hashes(WORLD)
                backup=BACKUPS/('smooth-bunker-decks-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                summary['backup']=str(backup)
                summary['original_sha256']={raw:digest(Path(raw)) for raw in paths}
                summary['final_sha256']={raw:digest(stage/Path(raw).name) for raw in paths}
                for raw in paths:
                    p=Path(raw);assert p.read_bytes()==view.regions[p]
                    shutil.copy2(p,backup/p.name)
                    assert digest(backup/p.name)==summary['original_sha256'][raw]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    for raw in paths:
                        p=Path(raw);assert digest(p)==summary['original_sha256'][raw]
                        fd,name=tempfile.mkstemp(prefix='.bunker-deck-',suffix='.tmp',dir=p.parent)
                        try:
                            with os.fdopen(fd,'wb') as stream:
                                stream.write((stage/p.name).read_bytes());stream.flush();os.fsync(stream.fileno())
                            assert digest(Path(name))==summary['final_sha256'][raw]
                            os.replace(name,p);replaced.append(p)
                        finally:
                            if Path(name).exists():Path(name).unlink()
                    actual=WorldView(WORLD)
                    for p,b in plan.edits.items():
                        assert actual.block(p)==b and actual.entities.get(p)==plan.bes.get(p)
                    final=world_hashes(WORLD);changed={str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert final.keys()==original.keys()
                    assert all(final[k]==v for k,v in original.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(final)-len(changed))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup/p.name,p)
                        assert digest(p)==summary['original_sha256'][str(p)]
                    raise
                print('DECK_REPAIR_VERIFIED',json.dumps(summary))
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


def run(apply=False):
    import msvcrt
    BACKUPS.mkdir(parents=True,exist_ok=True)
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            for receipt in BACKUPS.glob(PREFIX+'*/report.json'):
                if json.loads(receipt.read_text(encoding='utf-8')).get('applied'):
                    raise RuntimeError('Already applied; use the exact journal for selective revision: '+str(receipt))
            plan=Bunker(WorldView(WORLD))
            try:
                plan.build()
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),
                              after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
                geometry={(x//16,z//16) for x,y,z in plan.edits}
                halo={(cx+dx,cz+dz) for cx,cz in geometry for dx in (-1,0,1) for dz in (-1,0,1)}
                for cx,cz in halo-geometry:
                    p=(cx*16,0,cz*16)
                    plan.edits[p]=plan.view.block(p)
                    if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
                for cx,cz in halo:
                    plan.view.root(cx*16,cz*16)
                    raw=terrain.read_chunk_from_region(plan.view.regions[Path(plan.view.originals[cx,cz][0])],cx,cz)[0]
                    assert write_nbt(*read_nbt(raw))==raw, ('NBT round-trip',cx,cz)
                with tempfile.TemporaryDirectory(prefix='bunker-stage-',dir=BACKUPS) as folder:
                    stage=Path(folder)
                    paths,changes=stage_plan(plan,stage)
                    for raw in paths:
                        refresh_chunk_timestamps(stage/Path(raw).name,[c for c in changes if plan.view.originals[c][0]==raw])
                    summary=dict(world=str(WORLD),applied=False,game_tested=False,entrance=[-5474,73,2155],
                                 cells=len(journal),geometry_chunks=len(geometry),lighting_halo_chunks=len(halo-geometry),
                                 regions=sorted(paths),rooms=plan.rooms,features=dict(plan.features),trucks=plan.trucks,
                                 furniture_cards=plan.cards,routes=plan.routes,
                                 validation='Exact NBT round-trip; model elements, cached collisions, full support; wall contacts; '
                                 'swept 0.8x1.9 routes; ramp headroom; rock cover; unchanged cells/metadata/BE/compressed chunks; '
                                 'lighting and heightmaps invalidated with halo; MCA timestamps refreshed.')
                    brief={k:v for k,v in summary.items() if k not in ('furniture_cards','routes')}
                    if not apply:
                        print('DRY_RUN_VERIFIED',json.dumps(brief),flush=True)
                        return
                    original=world_hashes(WORLD)
                    template=world_hashes(INSTANCE/'projecty/projecty-world')
                    backup=BACKUPS/(PREFIX+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                    backup.mkdir()
                    targets={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths}
                    originals={p:plan.view.regions[p] for p in targets}
                    for p,raw in originals.items():
                        assert p.read_bytes()==raw, ('Concurrent edit',p)
                        (backup/p.name).write_bytes(raw)
                        assert digest(backup/p.name)==hashlib.sha256(raw).hexdigest()
                    summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(raw).hexdigest() for p,raw in originals.items()},
                                   final_sha256={str(p):hashlib.sha256(raw).hexdigest() for p,raw in targets.items()})
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    report=backup/'report.json'
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                    replaced=[]
                    try:
                        for p in targets:assert p.read_bytes()==originals[p]
                        for p,raw in targets.items():
                            fd,name=tempfile.mkstemp(prefix='.bunker-',suffix='.tmp',dir=p.parent)
                            try:
                                with os.fdopen(fd,'wb') as stream:
                                    stream.write(raw);stream.flush();os.fsync(stream.fileno())
                                assert Path(name).read_bytes()==raw
                                os.replace(name,p);replaced.append(p)
                            finally:
                                if Path(name).exists():Path(name).unlink()
                        # Re-read the files in their final world locations.
                        actual=WorldView(WORLD)
                        for p,b in plan.edits.items():
                            assert actual.block(p)==b
                            assert actual.entities.get(p)==plan.bes.get(p)
                        for raw in paths:
                            data=Path(raw).read_bytes()
                            for key,allowed in changes.items():
                                if plan.view.originals[key][0]==raw:
                                    saved=read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1]
                                    verify_changed(plan.view.roots[key],saved,key,allowed,plan.edits,plan.bes)
                        final=world_hashes(WORLD)
                        changed={str(p.relative_to(WORLD)) for p in targets}
                        assert final.keys()==original.keys()
                        assert all(final[k]==v for k,v in original.items() if k not in changed)
                        assert world_hashes(INSTANCE/'projecty/projecty-world')==template
                        summary.update(applied=True,unchanged_world_files_verified=len(final)-len(changed),template_unchanged=True)
                        report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup/p.name,p)
                            assert p.read_bytes()==originals[p]
                        raise
                    print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('furniture_cards','routes')}),flush=True)
            finally:
                plan.jar.close()
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    parser.add_argument('--repair-truck-decks',action='store_true')
    args=parser.parse_args()
    (repair_truck_decks if args.repair_truck_decks else run)(args.apply)
