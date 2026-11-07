"""Authored eastern scrapyard and south-eastern brick ruins, plan only.

No world-writing entry point. The shared Svalka runner owns locking, staging,
backups, publication and rereading. Exact surveys refuse stale/repeated plans.
"""
from __future__ import annotations

import hashlib
import itertools
import json
import math
import copy
from collections import Counter, deque

from dress_agroprom import AIR, state
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get
from rebuild_vehicle_cemetery import Cemetery
from rework_svalka_checkpoint import Checkpoint

BOUNDS = [(-3832, -3770, 62, 77, 2384, 2484),
          (-3862, -3833, 72, 84, 2626, 2658)]
SURVEY = 'd6261f13a888c87461ae52c16eb2ba5558680cb3691e3a9146181c8dc0727df5'
EPS = 1e-5


def cells(bounds):
    a,b,c,d,e,f = bounds
    return itertools.product(range(a,b+1), range(c,d+1), range(e,f+1))


def fingerprint(view):
    records = [[p,view.block(p),view.entities.get(p)]
               for b in BOUNDS for p in cells(b)]
    return hashlib.sha256(json.dumps(records,sort_keys=True).encode()).hexdigest()


class EastSouth(Cemetery):
    decor = Checkpoint.decor

    def __init__(self,view):
        OfficePlan.__init__(self,view)
        self.bounds = BOUNDS
        self.geometry = {}
        self.roles = {}
        self.vehicles = []
        self.spec = None
        self.retained_cargo = set()
        self.groups = []
        self.routes = []
        self.parts = Counter()
        self.part_name = ''

    def put(self,p,block,entity=None):
        assert any(a<=p[0]<=b and c<=p[1]<=d and e<=p[2]<=f
                   for a,b,c,d,e,f in BOUNDS), ('outside assigned sites',p)
        old_be = self.view.entities.get(p)
        assert not old_be or get(old_be,'id').startswith('framedblocks:'), ('protected BE',p)
        self.edits[p] = block
        self.bes.pop(p,None)
        if entity:self.bes[p] = entity
        self.parts[self.part_name] += 1

    def block(self,x,y,z,name,**props):
        self.put((x,y,z),state(name,**props))

    def pad(self,x0,x1,z0,z1,y):
        for x in range(x0,x1+1):
            for z in range(z0,z1+1):
                n=get(self.current((x,y,z)),'Name')
                if n=='minecraft:bricks':continue  # retained masonry plinth
                assert n in {'minecraft:grass_block','minecraft:stone','minecraft:dirt',
                             'minecraft:cobblestone','minecraft:gravel','minecraft:sand',
                             'minecraft:coal_ore','minecraft:soul_sand','minecraft:oak_planks',
                             'minecraft:birch_planks'},('existing floor',x,y,z,n)
                self.block(x,y,z,'light_gray_wool')

    def clear_vehicle(self,spec,width=4):
        self.spec=spec
        x,y,z=spec['origin'];axis=spec['axis'];length=spec['length']
        removable={'minecraft:'+s for s in ('blue_wool','brown_wool','gray_wool',
                   'light_blue_wool','black_wool','melon','nether_bricks',
                   'oak_planks','oak_fence','glass','glass_pane','iron_block',
                   'lapis_ore','green_terracotta')}
        for u in range(length):
            for v in range(width):
                for h in range(5):
                    p=self.pos(u,h,v);n=get(self.current(p),'Name')
                    assert n in AIR or n in removable or n.startswith('framedblocks:'), ('vehicle survey extent',p,n)
                    if n not in AIR:self.put(p,state('air'))

    def minibus(self):
        for u in range(9):
            for v in range(4):
                self.top(u,0,v,'gray_wool',(6,)*4,down=True,role='minibus chassis')
                self.part(u,1,v,'gray_wool',role='minibus passenger floor')
                self.panel(u,1,v,'light_gray_wool','left' if v==0 else 'right',5,'lower skin') if v in (0,3) else None
                if v in (0,3):
                    if u in (0,3,6,8):self.panel(u,2,v,'light_gray_wool','left' if v==0 else 'right',4,'window post')
                    elif u!=5:self.panel(u,2,v,'gray_stained_glass','left' if v==0 else 'right',3,'remaining side glass')
                heights=(3,10,10,3) if v==0 else (10,3,3,10) if v==3 else (10,)*4
                self.top(u,3,v,'light_gray_wool',heights,role='rounded minibus roof')
            if u in (0,8):
                for v in (1,2):
                    self.panel(u,2,v,'gray_stained_glass','rear' if u==0 else 'front',4,'end glass')
        self.wheels((1,6),width=4)
        self.vehicles.append(dict(**self.spec,axles=2))

    def build_content(self):
        self.part_name='three original truck silhouettes, chassis and thin skins'
        for i,(x,z) in enumerate([(-3824,2387),(-3829,2411),(-3815,2419)]):
            self.clear_vehicle(dict(kind='truck',origin=(x,63,z),axis='x',length=12,variant=i))
            self.truck(i)
        self.part_name='original minibus, rounded roof and missing glass'
        self.clear_vehicle(dict(kind='minibus',origin=(-3788,63,2399),axis='z',length=9,variant=0))
        self.minibus()
        self.part_name='two stripped green passenger shells'
        for x,z in [(-3784,2420),(-3796,2428)]:
            self.clear_vehicle(dict(kind='car',origin=(x,63,z),axis='x',length=10,
                                    variant=0,paint='green_terracotta'))
            self.car()

        self.part_name='elevated dispatch cabin; floor repair and radio station'
        for x in range(-3815,-3811):
            for z in range(2401,2405):
                p=(x,66,z)
                assert get(self.current(p),'Name')=='minecraft:jungle_slab',('cabin deck',p)
                self.block(*p,'jungle_slab',type='double',waterlogged='false')
        self.put((-3811,66,2402),copy.deepcopy(self.view.block((-3811,65,2402))))
        self.decor('sfz_mutouxiangzi',(-3814,67,2403),'south',group='full wooden crate repurposed as a compact radio surface; operator stands to north')
        self.decor('sfz_laoshishouyinji',(-3814,68,2403),'south',tabletop=True,group='radio receiver on actual tabletop')
        self.decor('sfz_laji',(-3815,67,2402),'south',group='small discarded wrapping below cabin wall')
        self.decor('sfz_laji_5',(-3814,67,2401),'south',group='second small weather-blown rubbish group at rear edge')
        self.groups.append(dict(site='elevated dispatch cabin',
            action='climb original ladder; inspect yard and use radio from north of desk',
            retained='stilts, glazed walls, hipped roof and original east entry',
            floor='original jungle slab deck repaired in place to full blocks for furniture contact'))

        self.part_name='shed window bands; preserve brick columns and roof silhouette'
        for x in (-3824,-3809):
            for z in range(2429,2480):
                for y in range(65,71):
                    p=(x,y,z)
                    if get(self.current(p),'Name')!='minecraft:redstone_block':continue
                    # Retain the lower sill and vertical rhythm of the existing bays.
                    if (z-2429)%9 in (0,4):
                        self.block(x,y,z,'brown_wool')
                    elif (z+y)%17==0:
                        self.block(x,y,z,'air')
                    else:self.block(x,y,z,'gray_stained_glass_pane',north='true',south='true',east='false',west='false',waterlogged='false')

        self.part_name='scrap sorting stations on existing shed floor'
        self.groups.append(dict(site='east shed',action='receive metal; sort fittings; issue tools',
            retained='brick bay frames, stepped roof, original scrap stacks',
            main_route='continuous pedestrian route around preserved scrap piles; station approaches kept clear',
            clutter='three local clusters at sorting, service and packing ends'))
        # Work pads stay at the original ground height; no levelling/terrain fill.
        for b in [(-3823,-3820,2448,2451),(-3823,-3820,2468,2472),
                  (-3814,-3811,2467,2472),(-3823,-3820,2433,2436)]:
            self.pad(*b,62)
        for n,p,f,g in [
            ('sfz_gongjuxiang',(-3822,63,2449),'south','sorting tools beside original scrap'),
            ('sfz_youtong',(-3823,63,2470),'south','service drum at rear maintenance bay'),
            ('sfz_zhixiang',(-3821,63,2469),'south','unpacked spare parts'),
            ('sfz_mutouxiangzi',(-3812,63,2470),'south','issued sorted fittings'),
            ('sfz_laji',(-3823,63,2448),'south','parts wrapping beside sorting tools'),
            ('sfz_laji_4',(-3821,63,2451),'east','sorting discard at pad edge'),
            ('sfz_laji_5',(-3822,63,2472),'south','service wrapping'),
            ('sfz_shuipinglaji',(-3820,63,2471),'north','empty technical container'),
            ('sfz_laji_4',(-3813,63,2472),'north','opened fittings packaging'),
            ('sfz_zhixiang',(-3822,63,2434),'south','small receiving bay at original pile'),
            ('sfz_laji',(-3823,63,2436),'east','receiving wrapping')]:
            self.decor(n,p,f,group=g)

        self.part_name='southern brick ruins, usable storerooms and surviving masonry'
        self.groups.append(dict(site='southeast brick ruins',
            action='recover supplies at ground level; inspect stored crates upstairs; shelter in detached ruin',
            retained='brick ruin profiles, buried corridors, fire, existing beds, chests and dispenser',
            clutter='packing in lower store and upstairs, personal waste in detached shelter'))
        # Western shell: keep the stair shaft and original ladder/fire entirely.
        # Supplies stay on the east/south masonry shelf, outside the shaft edge.
        for n,p,f,g in [
            ('sfz_mutouxiangzi',(-3854,73,2629),'south','recovered supplies on surviving east shelf; approach from west'),
            ('sfz_gongjuxiang',(-3855,73,2634),'south','inspection tools beside access to original buried passage'),
            ('sfz_zhixiang',(-3856,73,2635),'south','opened maintenance packing behind tools'),
            ('sfz_laji',(-3854,73,2635),'south','packing discarded at south wall'),
            ('sfz_laji_5',(-3857,73,2629),'north','weather-blown wrapping at north shelf')]:
            self.decor(n,p,f,group=g)
        # Detached roofless store: repair one small hardstanding inside existing walls.
        self.pad(-3842,-3836,2649,2652,72)
        for n,p,f,g in [
            ('sfz_cangkuxiangzi',(-3841,73,2649),'south','recovered food supplies against north wall'),
            ('sfz_dengshanbao',(-3836,73,2650),'south','personal gear beside supplies'),
            ('sfz_youtong',(-3836,73,2651),'south','water or technical container at eastern edge'),
            ('sfz_laji',(-3841,73,2651),'south','opened supplies wrapping'),
            ('sfz_laji_5',(-3838,73,2649),'south','discard beside receiving crate'),
            ('sfz_shuipinglaji',(-3837,73,2652),'south','empty container beside drum')]:
            self.decor(n,p,f,group=g)

        # Lower east room: keep the original bed, dispenser and existing openings.
        self.pad(-3840,-3836,2632,2633,72)
        for n,p,f,g in [
            ('sfz_gongjuxiang',(-3838,73,2630),'south','repair tools stored near original dispenser'),
            ('sfz_zhixiang',(-3837,73,2632),'west','parts at east wall; use from room'),
            ('sfz_laji',(-3839,73,2633),'south','opened maintenance wrapping'),
            ('sfz_laji_5',(-3841,73,2634),'north','discard behind work area')]:
            self.decor(n,p,f,group=g)

        # The upper room has an existing complete masonry floor in these cells.
        for n,p,f,g in [
            ('sfz_zhixiang',(-3836,79,2632),'west','archive packing against east wall'),
            ('sfz_laji',(-3837,79,2633),'south','discarded packing near preserved chests'),
            ('sfz_laji_4',(-3838,79,2629),'north','paper and wrapping carried from stored supplies')]:
            self.decor(n,p,f,group=g)

        # Local roof patch on the detached ruin, held by its surviving north/east walls.
        self.part_name='small supported weather cover in detached ruin'
        for x in range(-3842,-3834):
            for z in range(2649,2652):
                p=(x,78,z)
                n=get(self.current(p),'Name')
                if n in AIR:self.block(*p,'spruce_slab',type='bottom',waterlogged='false')
        for x,start_y in [(-3842,73),(-3835,75)]:
            assert get(self.current((x,start_y-1,2651)),'Name') not in AIR,('post footing',x)
            for y in range(start_y,78):
                p=(x,y,2651)
                assert get(self.current(p),'Name') in AIR,('cover post',p)
                self.block(*p,'spruce_fence',north='false',south='false',east='false',west='false',waterlogged='false')
        self.validate_content()

    def validate_content(self):
        def route(points,y,label):
            for x,z in points:
                assert get(self.current((x,y-1,z)),'Name') not in AIR,('route floor',label,x,z)
                assert all(get(self.current((x,h,z)),'Name') in AIR for h in (y,y+1)),('route cell',label,x,z)
                body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
                assert not any(intersects(body,b) for b,_,_ in self.boxes),('route/model',label,x,z)
            self.routes.append(dict(label=label,y=y,points=list(points),clearance=[.8,1.9]))
        def shed_clear(x,z):
            if not all(get(self.current((x,h,z)),'Name') in AIR for h in (63,64)):return False
            if get(self.current((x,62,z)),'Name') in AIR:return False
            body=(x+.1,63,z+.1,x+.9,64.9,z+.9)
            return not any(intersects(body,b) for b,_,_ in self.boxes)
        start=(-3819,2425);seen={start};todo=deque([start])
        assert shed_clear(*start)
        while todo:
            x,z=todo.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                q=x+dx,z+dz
                if -3823<=q[0]<=-3810 and 2425<=q[1]<=2483 and q not in seen and shed_clear(*q):
                    seen.add(q);todo.append(q)
        targets={(-3820,2449),(-3823,2434),(-3819,2470),(-3813,2470),(-3811,2482)}
        assert targets<=seen,('shed approach disconnected',targets-seen)
        self.routes.append(dict(label='shed connected approaches around original scrap',
            cells=len(seen),targets=sorted(targets),clearance=[.8,1.9]))
        route([(-3840,z) for z in range(2650,2654)],73,'detached ruin access')
        route([(x,2402) for x in range(-3814,-3811)],67,'dispatch cabin entry and operator standing place')
        route([(x,2632) for x in range(-3842,-3837)],73,'lower room between passage and service area')
        route([(x,2630) for x in range(-3858,-3853)],73,'western ruin surviving masonry shelf; shaft and fire bypass')
        route([(-3839,z) for z in range(2629,2634)],79,'upper room approach to original chests')
        for n,p in [(get(s,'Name'),p) for p,s in self.edits.items() if get(s,'Name').startswith('zcraft_decorations:') and get(s,'Name')!='zcraft_decorations:collision_proxy']:
            assert p not in self.view.entities,('new anchor replaced old BE',p)
        for card in self.anchors:
            for b in self.visual_boxes(card['id'],card['pos'],card['facing']):
                for q in itertools.product(*(range(math.floor(b[i]+EPS),math.ceil(b[i+3]-EPS)) for i in range(3))):
                    if q[1]<card['pos'][1]:continue
                    n=get(self.current(q),'Name')
                    assert n in AIR or n.startswith('zcraft_decorations:'),('final structure overlaps model',card['id'],q,n)
        self.validation=dict(routes=self.routes,decor_models=len(self.anchors),
            full_collision_shapes=True,visual_geometry_and_supports=True,
            original_special_block_entities_preserved=True,
            game_tested=False,southern_junction='no buildings in live world; unchanged')
        self.summary=dict(bounds=self.bounds,edits=len(self.edits),block_entities=len(self.bes),
            decor=len(self.anchors),vehicles=self.vehicles,parts=dict(self.parts),groups=self.groups)


def build(view):
    actual=fingerprint(view)
    assert actual==SURVEY,('east/south source changed; resurvey required',actual)
    p=EastSouth(view)
    try:
        p.build_content()
        for q in list(p.edits):
            if p.edits[q]==view.block(q) and p.bes.get(q)==view.entities.get(q):
                del p.edits[q]
                p.bes.pop(q,None)
        p.summary.update(edits=len(p.edits),block_entities=len(p.bes))
        p.validation['source_sha256']=SURVEY
    except BaseException:
        p.jar.close()
        raise
    return p


if __name__=='__main__':
    from dress_agroprom import WorldView, INSTANCE
    p=build(WorldView(INSTANCE/'saves/projecty-world'))
    try:print(json.dumps(dict(summary=p.summary,validation=p.validation),ensure_ascii=False))
    finally:p.jar.close()
