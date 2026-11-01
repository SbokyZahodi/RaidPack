"""Furnish the south NII wing as a meeting room, with an entrance from the yard.

Dry-run by default. Uses installed ZCraft geometry and the locked region transaction.
"""
from __future__ import annotations

import argparse
import copy
import itertools
import math
from collections import deque
from functools import lru_cache

from add_bunker_loot import run
from dress_agroprom import AIR, state
from dress_nii_offices import intersects
from furnish_nii_staff_office import StaffOffice
from nbtlib import get
from rework_military_bunker import Bunker

PREFIX = 'projecty-nii-meeting-room-20261028-'
EPS = 1e-5
FLOOR = state('smooth_stone_slab',type='double',waterlogged='false')
CURB = state('smooth_stone_slab',type='bottom',waterlogged='false')
WALL = state('chiseled_quartz_block')


class MeetingRoom(StaffOffice):
    def __init__(self, view):
        Bunker.__init__(self,view)
        self.collision = {}
        self.rooms = {'meeting': dict(
            floor=71, bounds=[-5068,71,2394,-5047,74,2406],
            activities=['Совещание за длинным столом', 'Получить папки из картотеки', 'Вернуть материалы'],
            condition='Покинутая переговорная: бумаги возле архивных шкафов и следы собрания',
            clean_areas='Вход, дверные створки, места для сидения и подходы к шкафам')}
        for x in (-5053,-5052):
            assert view.block((x,70,2393)) == FLOOR
            assert view.block((x,70,2394)) == FLOOR

    def put(self,p,block,entity=None):
        x,y,z=p
        assert -5068<=x<=-5047 and 2394<=z<=2406 and 71<=y<=73, ('Outside furnishing area',p)
        assert self.view.block(p)==state('air') and p not in self.view.entities, ('Protected existing cell',p)
        assert p not in self.edits, ('Shared anchor/proxy',p)
        self.edits[p]=copy.deepcopy(block)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def exact(self,p,old,new):
        assert p not in self.edits and p not in self.view.entities, ('Existing data',p)
        assert self.view.block(p)==old, ('Entry mismatch',p,self.view.block(p),old)
        if old!=new:self.edits[p]=new

    def entrance(self):
        # The former lower wing was enclosed. Open two leaves and the matching
        # low garden curb, bridging the narrow planted strip at floor height.
        for x,hinge in ((-5053,'left'),(-5052,'right')):
            for z in (2390,2391):
                assert self.view.block((x,70,z)) in (state('stone'),state('cobblestone'))
                assert self.view.block((x,72,z)) == state('air')
            assert self.view.block((x,71,2390)) == state('air')
            self.exact((x,71,2391),CURB,state('air'))
            self.exact((x,70,2392),state('grass_block',snowy='false'),FLOOR)
            self.exact((x,71,2392),state('grass'),state('air'))
            for y,half in ((71,'lower'),(72,'upper')):
                self.exact((x,y,2393),WALL,state('oak_door',facing='north',half=half,
                           hinge=hinge,open='false',powered='false'))
            assert self.view.block((x,73,2393))==WALL
            assert self.view.block((x,72,2391))==state('air')
            assert self.view.block((x,72,2392))==state('air')
            assert self.view.block((x,71,2394))==state('air')
            assert self.view.block((x,72,2394))==state('air')
        self.features['двойной вход со двора'] += 1

    def lighting(self):
        for x,z in ((-5057,2397),(-5050,2397),(-5057,2403),(-5050,2403)):
            p=(x,74,z);support=(x,75,z)
            old=self.view.block(support)
            assert get(old,'Name')=='minecraft:stone_brick_slab' and get(get(old,'Properties',{}),'type') in ('bottom','double'), ('Ceiling support',support,old)
            assert self.view.block(p)==state('air') and p not in self.view.entities
            self.edits[p]=state('lantern',hanging='true',waterlogged='false')
        self.features['потолочные фонари'] += 4

    def build(self):
        self.entrance()
        # Two matching 3 m sections make a continuous 6 m discussion table.
        for x in (-5059,-5056):
            self.item('sfz_zmzhuozi',(x,71,2400),'north',role='Составная часть длинного стола',group='Совещание')
        for x in (-5059,-5057,-5055):
            self.item('sfz_dengzi',(x,71,2398),'south',role='Место участника, северная сторона',
                      group='Совещание',use=(x+.5,71,2397.0))
            self.item('sfz_dengzi',(x,71,2402),'north',role='Место участника, южная сторона',
                      group='Совещание',use=(x+.5,71,2404.0))
        for x in (-5067,-5065,-5063):
            self.item('sfz_wenjiangui',(x,71,2394),'north',role='Получить или вернуть папку',
                      group='Картотека у северной стены',wall=(2,2394,'min'),use=(x+.5,71,2396.5))
        for x,name in ((-5059,'sfz_wenjian_34'),(-5058,'sfz_wenjian_35'),(-5056,'sfz_wenjian_33'),(-5055,'sfz_gongwenbao')):
            self.item(name,(x,72,2400),'north',role='Материалы совещания',group='Совещание',tabletop=True)
        self.item('sfz_lajitong',(-5048,71,2396),'north',role='Корзина для бумаги',group='Край переговорной')
        # Two local sources: a disturbed file row and refuse by the bin/meeting end.
        litter=[(-5068,2395,'sfz_wenjian_33'),(-5068,2396,'sfz_wenjian_35'),
                (-5068,2398,'sfz_wenjian_34'),(-5067,2399,'sfz_wenjian_33'),
                (-5048,2398,'sfz_laji_4'),(-5048,2399,'sfz_wenjian_35'),
                (-5048,2404,'sfz_wenjian_33'),(-5049,2405,'sfz_wenjian_35'),
                (-5051,2406,'sfz_wenjian_34')]
        for x,z,name in litter:
            self.item(name,(x,71,z),'north',role='Локальный напольный беспорядок',
                      group='Бумаги у картотеки' if x<=-5067 else 'Следы собрания и урна')
        self.lighting()
        self.validate_routes()
        self.features.update(table_sections=2,meeting_seats=6,cabinets=3,floor_litter=len(litter))
        return self

    def validate_routes(self):
        # Exact installed model collision shapes; a 0.8 x 1.9 player prism on
        # a half-block grid. Door-leaf sweep and gameplay are checked by user.
        @lru_cache(None)
        def clear(q):
            x,z=q[0]/2,q[1]/2
            box=(x-.4,71,z-.4,x+.4,72.9,z+.4)
            for xx,zz in itertools.product(range(math.floor(x-.4+EPS),math.ceil(x+.4-EPS)),
                                           range(math.floor(z-.4+EPS),math.ceil(z+.4-EPS))):
                if self.floor_top((xx,70,zz)) != 71:return False
                for yy in (71,72):
                    p=(xx,yy,zz)
                    if p in self.collision:
                        if any(intersects(box,b) for b in self.collision[p]):return False
                    elif get(self.current(p),'Name') not in AIR:return False
            return True
        start=(-5052*2+1,2394*2+1)
        goals={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in self.targets}
        assert clear(start), ('Entry blocked',start)
        seen={start};parents={};queue=deque([start])
        while queue:
            q=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                n=q[0]+dx,q[1]+dz
                if -5068*2<n[0]<-5046*2 and 2394*2<=n[1]<2407*2 and n not in seen and clear(n):
                    seen.add(n);parents[n]=q;queue.append(n)
        assert goals.keys()<=seen, ('Unreachable use positions',[(goals[q],q) for q in goals.keys()-seen])
        for q,label in goals.items():
            path=[q]
            while path[-1]!=start:path.append(parents[path[-1]])
            self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,71,z/2) for x,z in reversed(path)]))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=MeetingRoom,backup_prefix=PREFIX,
        validation='Exact entry states; installed ZCraft model elements, supports, wall faces, collision proxies, 0.8x1.9 approach paths; staged NBT and unchanged metadata/cells/BE/chunks; gameplay untested')
