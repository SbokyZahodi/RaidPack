"""Authored furnishing and restrained architectural repairs for seven Svalka buildings.

Plan only. Publication is owned by upgrade_svalka_remaining.py.
"""
from __future__ import annotations

import hashlib
import itertools
import json
import math
from collections import Counter, deque

from dress_agroprom import AIR, state
from dress_nii_offices import intersects
from nbtlib import get
from rework_svalka_checkpoint import Checkpoint

BOUNDS = [(-4001, -3952, 77, 86, 2228, 2282),
          (-3923, -3835, 72, 85, 2478, 2555)]
SURVEY_SHA = '62355b2d5535f3d5438bd102a5ed670c39d3ac9a336792bd8e1956ae02e1a666'
EPS = 1e-5


def survey(view):
    return [[(x, y, z), view.block((x, y, z)), view.entities.get((x, y, z))]
            for a, b, c, d, e, f in BOUNDS for x in range(a, b+1)
            for y in range(c, d+1) for z in range(e, f+1)]


class Central(Checkpoint):
    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS
        self.groups = []
        self.routes = []
        self.part = ''

    def put(self, pos, block, entity=None):
        x, y, z = pos
        assert any(a <= x <= b and c <= y <= d and e <= z <= f
                   for a, b, c, d, e, f in BOUNDS), ('bounds', pos)
        old_be = self.view.entities.get(pos)
        assert not old_be, ('protected block entity', pos)
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = entity
        self.parts[self.part] += 1

    def prop(self, name, x, y, z, facing='south', role='', tabletop=False):
        self.decor(name, (x, y, z), facing, group=self.part + ': ' + role, tabletop=tabletop)

    def table(self, x, y, z, role, papers=False):
        self.prop('sfz_zhuozi_5', x, y, z, role=role + '; use from south')
        self.prop('sfz_dengzi', x, y, z+1, 'north', role='seat faces worktop; east bypass')
        self.prop('sfz_wenjian_33' if papers else 'sfz_gongjuxiang', x, y+1, z,
                  role='inventory on table' if papers else 'tools on table', tabletop=True)

    def litter(self, slots):
        for n, x, y, z in slots:
            self.prop(n, x, y, z, role='local use or abandoned packing; outside walking lane')

    def village(self):
        self.part = 'northwest timber house: sleeping and household corner'
        self.prop('sfz_tiejiachuang', -3997, 79, 2277, role='west-side sleeping bay; access from east')
        self.prop('sfz_wenjiangui', -3998, 79, 2279, 'west', role='cabinet back along west wall; handles east')
        self.table(-3991, 79, 2275, 'household table', papers=True)
        self.prop('sfz_zhixiang', -3990, 79, 2279, role='household supplies beside rear wall')
        self.litter([('sfz_shuipinglaji', -3997, 79, 2279),
                     ('sfz_laji', -3995, 79, 2279),
                     ('sfz_sanluodebaozhi', -3992, 79, 2278),
                     ('sfz_laji_4', -3988, 79, 2278)])
        self.routes.append(dict(name='timber house', start=(-3997,79,2274),
                                box=(-3998,-3988,2274,2279), targets=[(-3995,2276),(-3993,2275)]))

        self.part = 'north timber house: repair room and parts store'
        self.table(-3983,78,2244,'repair bench')
        self.prop('sfz_huojia', -3972,78,2243, role='parts rack against north wall; south approach')
        self.prop('sfz_cangkuxiangzi', -3976,78,2247, role='outgoing parts along rear wall')
        self.prop('sfz_youtong', -3985,78,2247, role='closed service-fluid drum by workbench')
        self.litter([('sfz_laji_5',-3983,78,2247),('sfz_laji',-3979,78,2247),
                     ('sfz_zhixiang',-3972,78,2247),('sfz_shuipinglaji',-3985,78,2245)])
        self.routes.append(dict(name='repair house',start=(-3983,78,2243),
                                box=(-3986,-3972,2243,2248),targets=[(-3980,2245),(-3973,2245)]))

        self.part = 'small plaster house: temporary rest and field supplies'
        # The old interior has bare stone/earth; an inset timber patch leaves
        # the existing perimeter and low doorway in their original positions.
        for x in range(-3963,-3954):
            for z in range(2231,2237):
                assert get(self.current((x,77,z)),'Name') in {'minecraft:stone','minecraft:dirt','minecraft:grass_block'}
                self.block(x,77,z,'spruce_planks')
        self.prop('sfz_tiejiachuang',-3963,78,2233,role='rest bunk along west wall; east access')
        self.prop('sfz_zhixiang',-3962,78,2236,role='field supplies beside bunk foot')
        self.prop('sfz_gongjuxiang',-3956,78,2231,role='small service kit at north end')
        self.prop('sfz_cangkuxiangzi',-3957,78,2235,role='ration box by east wall; west access')
        self.litter([('sfz_shuipinglaji',-3962,78,2234),('sfz_laji',-3960,78,2236),
                     ('sfz_wenjian_33',-3959,78,2231),('sfz_laji_4',-3955,78,2233)])
        self.routes.append(dict(name='plaster rest house', start=(-3958,78,2237),
                                box=(-3964,-3954,2230,2237),targets=[(-3961,2233),(-3959,2234)]))

        self.part = 'loft shed: hand tool and household store'
        self.prop('sfz_huojia',-3975,78,2272,'west',role='rack back against west wall; east approach')
        self.prop('sfz_zhixiang',-3968,78,2266,role='packing below stair-free eastern bay')
        self.prop('sfz_youtong',-3971,78,2275,role='sealed storage drum at rear wall')
        self.prop('sfz_gongjuxiang',-3974,78,2275,role='tool pickup at south wall')
        self.litter([('sfz_laji',-3973,78,2273),('sfz_wenjian_33',-3969,78,2274),
                     ('sfz_laji_5',-3974,78,2270),('sfz_shuipinglaji',-3970,78,2271)])
        self.routes.append(dict(name='loft store',start=(-3975,78,2274),
                                box=(-3975,-3967,2266,2275),targets=[(-3973,2272),(-3971,2273)]))

        # Window shutters and lintel/porch repairs use the original timber
        # geometry. Glass, roof silhouettes and stairs are retained.
        self.part = 'village lower timber repairs and entrance jamb details'
        # Weathered lower timber course is irregular in small contiguous
        # patches; it does not alter the door, windows or structural posts.
        for a,b,y,z in [(-3995,-3993,79,2280),(-3981,-3978,78,2249),(-3973,-3971,78,2276)]:
            for x in range(a,b+1):
                if get(self.current((x,y,z)),'Name') in {'minecraft:oak_planks','minecraft:birch_planks'}:
                    self.block(x,y,z,'spruce_planks')
        # Thin iron bands at door jambs reinforce each existing entrance.
        for x,y,z,face in [(-3996,79,2272,'north'),(-3984,78,2241,'north'),
                           (-3959,79,2239,'south')]:
            if get(self.current((x,y,z)),'Name') in AIR:
                self.block(x,y,z,'spruce_trapdoor',facing=face,half='bottom',open='true',powered='false',waterlogged='false')

    def industrial(self):
        self.part = 'industrial north hall: reopening central doors'
        gate=[]
        for x in range(-3905,-3884):
            if get(self.current((x,73,2494)),'Name')=='minecraft:blue_terracotta':gate.append(x)
        assert len(gate)==4, ('door survey',gate)
        for x in gate[1:3]:
            for y in range(73,77):
                assert get(self.current((x,y,2494)),'Name')=='minecraft:blue_terracotta'
                self.block(x,y,2494,'air')
        self.part = 'industrial north hall: dispatch and equipment benches'
        self.table(-3890,73,2482,'dispatch inventory desk',papers=True)
        self.prop('sfz_wenjiangui',-3886,73,2487,'east',role='dispatch cabinet back at east wall; face west')
        self.prop('sfz_cangkuxiangzi',-3893,73,2480,role='goods awaiting inspection at north wall')
        self.prop('sfz_huojia',-3901,73,2480,role='north-wall spare parts rack; approach south')
        self.prop('sfz_gongjuxiang',-3898,73,2480,role='hand tools next to rack')
        self.litter([('sfz_sanluodebaozhi',-3896,73,2482),('sfz_laji',-3891,73,2488),
                     ('sfz_laji_5',-3887,73,2490),('sfz_shuipinglaji',-3898,73,2491),
                     ('sfz_zhixiang',-3887,73,2480)])
        self.routes.append(dict(name='dispatch hall',start=(gate[1],73,2493),
                                box=(-3904,-3886,2480,2493),targets=[(-3889,2485),(-3900,2482)]))

        self.part = 'industrial west shed: sorting and storage'
        self.prop('sfz_huojia',-3916,73,2513,'west',role='west-wall first rack, face east')
        self.prop('sfz_huojia',-3916,73,2516,'west',role='west-wall second rack, face east')
        self.prop('sfz_cangkuxiangzi',-3914,73,2527,role='rear bay outgoing sorted goods')
        self.prop('sfz_zhixiangdui',-3914,73,2523,role='opened packing beside rear stock')
        self.prop('sfz_gongjuxiang',-3912,73,2512,role='hand-tool pickup at north wall')
        self.litter([('sfz_laji_4',-3915,73,2519),('sfz_laji',-3910,73,2527),
                     ('sfz_shuipinglaji',-3916,73,2527),('sfz_wenjian_33',-3911,73,2515)])
        self.routes.append(dict(name='sorting shed',start=(-3909,73,2520),
                                box=(-3916,-3909,2512,2528),targets=[(-3914,2515),(-3911,2525)]))

        self.part = 'industrial east hall: service station and loading stock'
        # Preserve the original integral rust-coloured benches along the
        # north/south walls. New independent equipment sits in the open bay.
        self.prop('sfz_fadianji',-3853,73,2517,role='maintenance generator beside north machinery bank; south service access')
        self.prop('sfz_youtong',-3850,73,2517,role='closed service drum beside generator')
        self.table(-3846,73,2521,'maintenance bench')
        self.prop('sfz_cangkuxiangzi',-3839,73,2517,role='incoming parts at eastern loading edge')
        self.prop('sfz_zhixiangdui',-3840,73,2522,role='opened packing next to incoming goods')
        self.prop('sfz_gongjuxiang',-3847,73,2517,role='additional mechanic equipment pickup')
        self.litter([('sfz_laji_5',-3849,73,2522),('sfz_laji',-3853,73,2523),
                     ('sfz_shuipinglaji',-3844,73,2517),('sfz_laji_4',-3838,73,2520),
                     ('sfz_sanluodebaozhi',-3851,73,2521)])
        self.routes.append(dict(name='maintenance hall',start=(-3856,73,2520),
                                box=(-3856,-3837,2516,2530),targets=[(-3853,2519),(-3844,2520),(-3840,2519)]))

        self.part = 'industrial exterior glazing and lower wall repair'
        # Each window keeps its steel edges and some missing panes. Insert
        # glazing in a local subset of the old barred openings.
        for x,y,z in [(-3905,75,2485),(-3905,76,2485),(-3905,75,2489),
                      (-3908,75,2514),(-3908,75,2525),(-3857,75,2517),(-3857,75,2525)]:
            if get(self.current((x,y,z)),'Name')=='minecraft:iron_bars':
                old=get(self.current((x,y,z)),'Properties',{})
                props={k:get(old,k,'false') for k in ('north','south','east','west','waterlogged')}
                self.block(x,y,z,'glass_pane',**props)
        for x in range(-3902,-3897):
            if get(self.current((x,74,2479)),'Name')=='minecraft:light_blue_terracotta':
                self.block(x,74,2479,'green_terracotta')
        for z in range(2524,2528):
            if get(self.current((-3917,74,z)),'Name')=='minecraft:light_blue_terracotta':
                self.block(-3917,74,z,'green_terracotta')

    def validate(self):
        reachable={}
        for route in self.routes:
            a,b,c,d=route['box'];sy=route['start'][1]
            def clear(x,z):
                body=(x+.1,sy,z+.1,x+.9,sy+1.9,z+.9)
                if any(intersects(body,box) for box,_,_ in self.boxes):return False
                return all(get(self.current((x,y,z)),'Name') in AIR
                           for y in (sy,sy+1))
            start=route['start'][0],route['start'][2]
            assert clear(*start),('route start',route['name'],start)
            seen={start};todo=deque([start])
            while todo:
                x,z=todo.popleft()
                for q in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                    if a<=q[0]<=b and c<=q[1]<=d and q not in seen and clear(*q):
                        seen.add(q);todo.append(q)
            assert set(route['targets'])<=seen,('work approach',route['name'],set(route['targets'])-seen)
            reachable[route['name']]=len(seen)
        # Recheck models after all later facade edits; collision proxies are
        # deliberately conservative for the pedestrian cell tests above.
        for anchor in self.anchors:
            p=anchor['pos']
            for box in self.visual_boxes(anchor['id'],p,anchor['facing']):
                for q in itertools.product(*(range(math.floor(box[i]+EPS),math.ceil(box[i+3]-EPS)) for i in range(3))):
                    if q[1]<p[1]:continue
                    n=get(self.current(q),'Name')
                    assert n in AIR or n.startswith('zcraft_decorations:'),('late overlap',p,q,n)
        return dict(connected_route_cells=reachable,person_box=[.8,1.9],
                    models='Installed ZCraft JSON elements and FULL collision proxy footprint; support checked.',
                    limitations='Static data only; in-game appearance, lighting and collisions require user testing.')


def build(view):
    records=survey(view)
    actual=hashlib.sha256(json.dumps(records,sort_keys=True).encode()).hexdigest()
    assert actual==SURVEY_SHA, ('Central survey changed or already applied',actual)
    plan=Central(view)
    try:
        plan.village();plan.industrial()
        plan.edits={p:s for p,s in plan.edits.items() if s!=view.block(p) or plan.bes.get(p)!=view.entities.get(p)}
        plan.bes={p:b for p,b in plan.bes.items() if p in plan.edits}
        plan.validation=plan.validate()
        plan.summary=dict(buildings=7,parts=dict(plan.parts),decor=len(plan.anchors),survey_sha256=actual)
        return plan
    except BaseException:
        plan.jar.close()
        raise
