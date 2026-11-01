"""Rebuild the east depot yard in saves/projecty-world, offline only.

Dry-run default. Exact surveyed source hashes, world lock, staged MCA verification,
cell journal, SHA-256 backup and atomic publication with rollback. No game launch.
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

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state
from dress_nii_offices import intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from rework_svalka_checkpoint import Checkpoint
from smooth_terrain import framed_be
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-4225, -4128, 72, 82, 2219, 2281)
SOURCE_SHA = {
    # Resurvey after the independent cemetery completion: its changed chunks
    # are Z2480…2559; the complete depot-yard survey is unchanged.
    'r.-9.4.mca': '7bf967da97ef13314103ef4527996d6c337c1df89034c708bf080c81f8d4170c',
    'r.-8.4.mca': 'f0966f68caf743d38dd3aaf9e7527013b4e34d76e4ebb06e971a042e52dc78d5',
}
EPS = 1e-5


class Yard(Checkpoint):
    def __init__(self, view):
        super().__init__(view)
        self.original = {}
        self.roof_cards = []
        self.groups = []
        self.targets = []
        self.stairs = []

    def put(self, pos, block, entity=None):
        x, y, z = pos
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('bounds', pos)
        old = self.view.block(pos)
        if get(block,'Name')=='minecraft:grass_block':
            block=state('grass_block',snowy='false')
        old_be = self.view.entities.get(pos)
        assert not old_be or get(old_be, 'id').startswith('framedblocks:'), ('protected BE', pos)
        assert not any(s in get(old, 'Name') for s in ('_wood', '_log', 'zcraft_decorations:')), ('protected scenery', pos)
        self.original.setdefault(pos, copy.deepcopy(old))
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity is not None:
            self.bes[pos] = entity
        self.parts[self.part] += 1

    def fill(self, a, b, c, d, e, f, name, **props):
        for x, y, z in itertools.product(range(a, b+1), range(c, d+1), range(e, f+1)):
            self.block(x, y, z, name, **props)

    def shape(self, pos, material, heights=(8, 8, 8, 8), face='up'):
        assert all(0 <= h <= 16 for h in heights) and max(heights) > 0
        entity = framed_be(*pos, 'minecraft:'+material)
        entity.update(id=(8, 'framedblocks:framed_collapsible_block'), face=(3, 1 if face=='up' else 0),
                      offsets=(3, sum((16-h) << (5*i) for i, h in enumerate(heights))))
        self.put(pos, state('framedblocks:framed_collapsible_block', face=face, solid='true',
                            waterlogged='false', rot_split_line='false'), entity)

    def group(self, label, action, approach, **extra):
        self.groups.append(dict(label=label, action=action, approach=approach, **extra))
        self.targets.append(tuple(approach))

    def slab(self, x, y, z, material='smooth_stone', kind='bottom'):
        self.block(x, y, z, material+'_slab', type=kind, waterlogged='false')

    def paving(self):
        self.part = 'remove old container blocks, cage and bulky concrete canopy'
        # Only the surveyed former cargo enclosure is cleared above ground.
        # The depot, brick boundary wall, gate leaves and northern watch post stay.
        for x, y, z in itertools.product(range(-4211, -4150), range(73, 82), range(2231, 2276)):
            n = get(self.view.block((x, y, z)), 'Name')
            if n not in AIR and n != 'minecraft:oak_leaves':
                self.block(x, y, z, 'air')
        self.part = 'large concrete panels, access road and irregular worn shoulders'
        for x in range(-4225, -4127):
            for z in range(2219, 2282):
                # Preserve the old masonry wall footing and all terrain outside
                # the explicit paving footprint. All authored surfaces are Y72.
                main = 2225 <= z <= 2232 and x <= -4135
                link = -4154 <= x <= -4134 and 2230 <= z <= 2247
                court = -4210 <= x <= -4155 and 2235 <= z <= 2274
                west_walk = -4218 <= x <= -4214 and 2233 <= z <= 2275
                south = -4190 <= x <= -4184 and 2274 <= z <= 2279
                old_scatter = -4211 <= x <= -4155 and 2233 <= z <= 2277
                shoulder = ((2222 <= z <= 2235 and -4222 <= x <= -4155)
                            or (-4157 <= x <= -4132 and 2230 <= z <= 2250))
                if not (main or link or court or west_walk or south or shoulder or old_scatter):
                    continue
                p = x, 72, z
                assert get(self.view.block(p), 'Name') in {
                    'minecraft:grass_block', 'minecraft:cobblestone', 'minecraft:mossy_cobblestone',
                    'minecraft:stone', 'minecraft:gravel', 'minecraft:smooth_stone',
                    'minecraft:dirt'}, ('ground changed', p)
                if main or link:
                    # Continuous asphalt mass: large repairs, no checkerboard.
                    mat = 'black_wool'
                    if (-4190 <= x <= -4182 and 2226 <= z <= 2229) or (-4146 <= x <= -4140 and 2238 <= z <= 2244):
                        mat = 'stone'
                    if z == 2232 and x % 18 in (0, 1, 2):
                        mat = 'gravel'
                elif court:
                    # 6x6 poured slabs separated by narrow aggregate seams.
                    joint = (x+4210) % 7 == 0 or (z-2235) % 7 == 0
                    mat = 'stone' if joint else 'light_gray_wool'
                    if (x+4210) % 7 == 0 and (z-2235) % 7 in (1, 2):
                        mat = 'mossy_cobblestone'
                    # Broad dirt intrusion confined to southern/eastern edges.
                    if z >= 2270 and x >= -4176 and x+z > -1900:
                        mat = 'coarse_dirt'
                elif west_walk:
                    mat = 'smooth_stone' if z % 6 else 'stone'
                elif south:
                    mat = 'gravel'
                else:
                    # A broken edge several cells deep, rather than random holes
                    # across the entire yard. Deterministic variation is local.
                    mat = 'coarse_dirt' if (x//4+z//3) % 3 else 'gravel'
                    if z <= 2223 or z >= 2277:
                        mat = 'grass_block' if (x//5+z//4) % 3 else 'coarse_dirt'
                self.block(*p, mat)
        # Drainage grate stays flush with the road; top-half trapdoors occupy
        # Y72 only and rest on the retained stone beneath.
        for x in range(-4219, -4156):
            self.block(x, 72, 2233, 'iron_trapdoor', facing='north', half='top',
                       open='false', powered='false', waterlogged='false')
        # Faded road margins are short strips; central gate and turning area clear.
        for x in range(-4218, -4160):
            if (x+4218) % 12 < 5:
                self.block(x, 72, 2225, 'light_gray_wool')
        self.group('Сквозной проезд', 'Въехать через старые ворота → проехать вдоль рампы → выйти на восточную дорогу',
                   (-4200, 73, 2229), clear_reason='Проезд и разворот оставлены свободными по назначению')

    def canopy(self):
        self.part = 'loading platform, paired columns and thin pitched metal roof'
        self.fill(-4194, -4159, 73, 73, 2236, 2242, 'smooth_stone')
        for x in range(-4194, -4158):
            if (x+4194) % 8 == 0:
                for z in range(2236, 2243):
                    self.block(x, 73, z, 'stone')
            self.block(x, 73, 2236, 'gray_wool' if x % 4 < 2 else 'light_gray_wool')
        for a, b in ((-4193, -4189), (-4165, -4161)):
            for x in range(a, b+1):
                self.slab(x, 73, 2235)
            self.stairs.append(dict(x=[a,b], z=2235, lower_top=73.5, upper_top=74., approach=[a+1,73,2234]))
            self.targets.append((a+1,73,2234))
        for x in range(-4183, -4178):
            self.slab(x, 73, 2243)
        self.stairs.append(dict(x=[-4183,-4179], z=2243, lower_top=73.5, upper_top=74., approach=[-4181,73,2244]))
        self.targets.append((-4181,73,2244))
        for x in (-4193, -4182, -4171, -4160):
            for z in (2237, 2241):
                self.fill(x,x,74,77,z,z,'brown_wool')
                self.block(x,74,z,'gray_wool')
            self.fill(x,x,78,78,2234,2244,'brown_wool')
        for z in (2237,2241):
            self.fill(-4195,-4158,78,78,z,z,'brown_wool')
        heights = [4,5,6,7,8,9,10,9,8,7,6,5]
        for x in range(-4196,-4156):
            for i,z in enumerate(range(2233,2244)):
                # One lost roof panel over the rear service edge; matching
                # fragments lie below, away from the ramp and its stairs.
                if -4169 <= x <= -4167 and z >= 2242:
                    continue
                h0,h1=heights[i:i+2]
                mat='iron_block' if (x+4196)%11 else 'brown_wool'
                self.shape((x,79,z),mat,(h0,h1,h1,h0))
                self.roof_cards.append(dict(pos=[x,79,z],north=h0,south=h1))
        for x in (-4188,-4177,-4166):
            self.block(x,77,2237,'lantern',hanging='true',waterlogged='false')
        self.sign((-4193,76,2236),'north',['ПОГРУЗОЧНЫЙ','УЧАСТОК','ДЕПО • 02',''])
        self.group('Погрузочная рампа', 'Подняться по двум пологим ступеням → принять груз под навесом → вынести в открытый двор',
                   (-4187,74,2239), rear_gap='Два ряда стоек, главный проход между ними Z2238…2240')

    def fence(self):
        self.part='low weathered yard boundary with broad openings'
        for z in range(2242,2276):
            if z in range(2255,2260):
                continue
            if (z-2242)%7==0 or z==2275:
                self.fill(-4211,-4211,73,75,z,z,'gray_wool')
                self.slab(-4211,76,z,kind='bottom')
            else:
                self.bars(-4211,73,z,'z');self.bars(-4211,74,z,'z')
        for x in range(-4210,-4154):
            if -4191<=x<=-4183 or -4165<=x<=-4162:
                continue
            if (x+4211)%7==0:
                self.fill(x,x,73,75,2275,2275,'gray_wool')
                self.slab(x,76,2275)
            else:
                self.bars(x,73,2275,'x');self.bars(x,74,2275,'x')
        for z in range(2249,2275):
            if 2258<=z<=2267:
                continue
            if z%7==0:
                self.fill(-4155,-4155,73,75,z,z,'gray_wool')
            else:
                self.bars(-4155,73,z,'z');self.bars(-4155,74,z,'z')
        # Vehicle exit from the court to the existing eastern road.
        for x in range(-4154,-4134):
            for z in range(2259,2266):
                self.block(x,72,z,'black_wool' if x<=-4144 else 'gravel')
        self.group('Восточные ворота двора','Вывезти груз из двора на существующую дорогу',(-4153,73,2263))
        self.group('Южняя калитка','Пройти от двора к южной тропе',(-4187,73,2278))

    def stocks(self):
        self.part='railway materials grouped at dedicated storage pads'
        # Two long bundles of rail on three sleepers, with room at both ends.
        for x0,z0 in ((-4207,2247),(-4207,2262)):
            for z in (z0,z0+4,z0+8):
                for x in (x0+1,x0+3):
                    # Fence posts rise 1.5m; their tops meet the long metal
                    # members at Y74.5, rather than leaving rods above slabs.
                    self.block(x,73,z,'spruce_fence',north='false',south='false',
                               east='false',west='false',waterlogged='false')
            for x in (x0+1,x0+3):
                for z in range(z0,z0+9):
                    self.block(x,74,z,'chain',axis='z',waterlogged='false')
            self.group('Пакет рельсов '+str(z0),'Взять длинномер со стороны свободного продольного подхода',
                       (x0+6,73,z0+4), supports='Три поперечные опоры, концы рельсов над опорами')
        # Sleeper stacks: short, low and staggered; no crates of unrelated loot.
        for a,b,z in ((-4199,-4195,2267),(-4198,-4194,2271)):
            for x in range(a,b+1):
                for zz in (z,z+1):
                    self.slab(x,73,zz,'spruce')
            for x in range(a+1,b):
                self.slab(x,74,z,'spruce')
                self.block(x,73,z,'spruce_planks')
        self.group('Шпалы','Подобрать шпалу с края двух невысоких пакетов',(-4192,73,2268))
        # Fabrication pad, with a small supported gantry and a suspended chain.
        for x in (-4175,-4167):
            self.fill(x,x,73,73,2269,2271,'smooth_stone')
            self.fill(x,x,74,78,2270,2270,'brown_wool')
        self.fill(-4175,-4167,78,78,2270,2270,'brown_wool')
        for y in (76,77):
            self.block(-4171,y,2270,'chain',axis='y',waterlogged='false')
        self.shape((-4171,75,2270),'iron_block',(4,4,4,4),face='down')
        for x in range(-4175,-4167):
            for z in (2265,2266):
                self.shape((x,73,z),'iron_block',(4,4,4,4))
        self.group('Место строповки','Осмотреть листовой металл → подготовить стропы под козловым подъёмником',(-4171,73,2268))
        # A short retained-use cargo cluster on the rear half of the platform.
        self.decor('sfz_cangkuxiangzi',(-4189,74,2241),'south',group='railway spares received on platform; use from north')
        self.decor('sfz_gongjuxiang',(-4186,74,2241),'south',group='inspection tools beside received spares')
        self.decor('sfz_zhixiangdui',(-4176,74,2241),'south',group='opened wrapping at rear loading bay')
        self.decor('sfz_youtong',(-4163,74,2241),'south',group='single technical drum, separate from pedestrian landing')
        self.group('Приёмка запчастей','Распаковать привезённую деталь → проверить инструментом → передать в мастерскую',(-4188,74,2239))
        self.part='service station at western edge, facing open court'
        self.decor('sfz_fadianji',(-4207,73,2238),'east',group='service generator; clear approach along south/east side')
        self.decor('sfz_youtong',(-4209,73,2241),'south',group='technical drum beside generator')
        self.decor('sfz_gongjuxiang',(-4205,73,2240),'south',group='generator servicing tools')
        self.group('Обслуживание','Подойти к агрегату → обслужить с инструментом → убрать техническую тару',(-4204,73,2239))

    def details(self):
        self.part='lighting, edge vegetation and function-linked litter'
        for x,z in ((-4217,2222),(-4151,2235),(-4180,2273)):
            self.block(x,72,z,'smooth_stone')
            self.block(x,73,z,'gray_wool')
            for y in range(74,79):
                self.bars(x,y,z,'z')
            self.block(x,79,z,'brown_wool')
            self.block(x+1,79,z,'brown_wool')
            self.block(x+1,78,z,'lantern',hanging='true',waterlogged='false')
        litter = [
            ('sfz_laji_4',(-4209,73,2237),'east','discarded generator parts wrapping'),
            ('sfz_laji_5',(-4204,73,2242),'south','oily service packaging beside technical supplies'),
            ('sfz_shuipinglaji',(-4208,73,2242),'north','empty technical container'),
            ('sfz_laji_4',(-4209,73,2250),'north','rail bundle ties beside western rack'),
            ('sfz_laji_5',(-4203,73,2257),'east','unpacked rail fittings, outside approach'),
            ('sfz_laji_4',(-4208,73,2265),'south','rail stock packing'),
            ('sfz_laji_5',(-4196,73,2273),'south','sleeper delivery wrapping behind the stack'),
            ('sfz_laji_4',(-4193,73,2271),'east','discarded straps at end of sleeper stack'),
            ('sfz_laji_4',(-4177,73,2271),'north','sheet metal delivery wrapping'),
            ('sfz_laji_5',(-4164,73,2268),'west','service cloths outside lifting area'),
            ('sfz_laji_4',(-4190,74,2240),'north','packing at received spare crate'),
            ('sfz_laji_5',(-4179,74,2241),'east','scattered packing beside opened cartons'),
            ('sfz_laji_4',(-4174,74,2242),'north','wrapping carried toward rear platform edge'),
            ('sfz_shuipinglaji',(-4162,74,2240),'south','empty container by technical drum, behind walking band'),
            ('sfz_laji_5',(-4168,73,2246),'south','small roof debris below missing panel'),
            ('sfz_laji_4',(-4166,73,2245),'west','debris close to damaged roof edge'),
        ]
        for name,pos,facing,group in litter:
            self.decor(name,pos,facing,group=group)
        # Two bent sheet fragments under the lost roof panel, not in the steps.
        self.shape((-4168,73,2245),'iron_block',(2,4,3,1))
        self.shape((-4167,73,2246),'brown_wool',(1,2,3,2))
        # Waste collects at one perimeter point, not uniformly on every slab.
        self.decor('sfz_lajitong',(-4191,73,2273),'south',group='packing collection beside southern fence')
        self.decor('sfz_laji_5',(-4189,73,2273),'west',group='overflow beside yard waste bin')
        # Low volunteer shrubs grow at the broken paving edge. No existing tree
        # is edited. The only new woody stems use spruce_wood, bark on all faces.
        for x,z in ((-4200,2222),(-4180,2221),(-4162,2222),(-4218,2278),(-4158,2278)):
            self.block(x,72,z,'grass_block')
            self.block(x,73,z,'spruce_wood',axis='y')
            self.block(x,74,z,'spruce_leaves',distance='1',persistent='true',waterlogged='false')
            for dx,dz in ((-1,0),(1,0),(0,1)):
                self.block(x+dx,72,z+dz,'grass_block')
                self.block(x+dx,73,z+dz,'spruce_leaves',distance='1',persistent='true',waterlogged='false')
        for x,z in ((-4214,2223),(-4206,2222),(-4194,2222),(-4184,2222),(-4173,2223),(-4166,2222),
                    (-4216,2278),(-4208,2277),(-4198,2278),(-4178,2278),(-4160,2279)):
            self.block(x,72,z,'grass_block')
            self.block(x,73,z,'grass')
        self.sign((-4207,75,2274),'north',['СКЛАД ПУТИ','РЕЛЬСЫ / ШПАЛЫ','',''])
        # A physical post backs the sign, along the fence line.
        self.fill(-4207,-4207,73,75,2275,2275,'gray_wool')

    def validate(self):
        # Conservative integer-cell paths: 0.8x1.9m. Collision proxies are treated
        # as occupied cells, and model visual bounds are checked separately.
        def clear(x,y,z):
            if get(self.current((x,y-1,z)),'Name') in AIR:
                return False
            if any(get(self.current((x,yy,z)),'Name') not in AIR for yy in (y,y+1)):
                return False
            body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
            return not any(intersects(body,b) for b,_,_ in self.boxes)
        seed=(-4224,73,2229)
        assert clear(*seed)
        seen={seed};queue=deque(seen)
        while queue:
            x,y,z=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                p=x+dx,y,z+dz
                if -4225<=p[0]<=-4128 and 2219<=p[2]<=2281 and p not in seen and clear(*p):
                    seen.add(p);queue.append(p)
        for p in self.targets:
            if p[1]==73:
                assert p in seen,('unreachable approach',p)
        for x in range(-4225,-4134):
            # The retained open gate leaf narrows the entrance to three metres;
            # beyond its tip the clear lane widens to four metres.
            for z in ((2228,2229,2230) if x<=-4218 else (2228,2229,2230,2231)):
                assert clear(x,73,z),('main lane obstruction',x,z)
        # The raised deck's 3m longitudinal walking band remains continuous.
        for x in range(-4192,-4159):
            for z in (2238,2239):
                assert clear(x,74,z),('platform route',x,z)
        for s in self.stairs:
            for x in range(s['x'][0],s['x'][1]+1):
                p=x,73,s['z']
                assert get(self.current(p),'Name')=='minecraft:smooth_stone_slab'
                assert get(get(self.current(p),'Properties'),'type')=='bottom'
                assert all(get(self.current((x,y,s['z'])),'Name') in AIR for y in (74,75,76))
        # Check all decor again after construction, not just at placement time.
        for card in self.anchors:
            for box in self.visual_boxes(card['id'],card['pos'],card['facing']):
                for q in itertools.product(*(range(math.floor(box[i]+EPS),math.ceil(box[i+3]-EPS)) for i in range(3))):
                    if q[1]<card['pos'][1]:
                        continue
                    assert get(self.current(q),'Name') in AIR or get(self.current(q),'Name').startswith('zcraft_decorations:'),('final model obstruction',card['id'],q)
        roof={tuple(c['pos']):c for c in self.roof_cards}
        seams=0
        for p,c in roof.items():
            if (p[0]+1,p[1],p[2]) in roof:
                n=roof[p[0]+1,p[1],p[2]]
                assert (c['north'],c['south'])==(n['north'],n['south']);seams+=1
            if (p[0],p[1],p[2]+1) in roof:
                assert c['south']==roof[p[0],p[1],p[2]+1]['north'];seams+=1
        assert not any(p[0]<-4222 and p[1]>72 for p in self.edits), 'Gate or depot wall changed'
        return dict(connected_ground_cells=len(seen),work_approaches=len(self.targets),
                    main_lane_min_width=3,main_lane_width_beyond_gate=4,platform_lane_width=2,step_height=.5,roof_shared_edges=seams,
                    person_box=[.8,1.9],limitations='Static data only. Minecraft stepping, collisions, lighting and appearance require user testing.')

    def build(self):
        self.paving();self.canopy();self.fence();self.stocks();self.details()
        self.edits={p:s for p,s in self.edits.items() if s!=self.original[p] or self.bes.get(p)!=self.view.entities.get(p)}
        self.bes={p:b for p,b in self.bes.items() if p in self.edits}
        self.validation=self.validate()
        return self


def run(apply=False):
    assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
    with locked(WORLD):
        for name,sha in SOURCE_SHA.items():
            assert digest(WORLD/'region'/name)==sha, 'Site changed or already rebuilt; resurvey before modifying'
        view=WorldView(WORLD)
        plan=Yard(view)
        try:
            plan.build()
            for root in view.roots.values():
                assert read_nbt(write_nbt('',root))[1]==root,'NBT round-trip'
            BACKUPS.mkdir(exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='depot-yard-stage-',dir=BACKUPS) as tmp:
                stage=Path(tmp)
                paths,chunks=stage_plan(plan,stage)
                halo=add_light_halo(plan,stage,paths,chunks)
                summary=dict(world=str(WORLD),location=[-4180,73,2250],bounds=BOUNDS,
                             cells=len(plan.edits),block_entities=len(plan.bes),decor=len(plan.anchors),
                             parts=dict(plan.parts),validation=plan.validation,geometry_chunks=len(chunks),
                             light_only_chunks=len(halo),regions=sorted(paths),applied=False,
                             game_tested=False,template_updated=False)
                print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
                if not apply:
                    return summary
                before=manifest(WORLD)
                template=manifest(INSTANCE/'projecty/projecty-world')
                backup=BACKUPS/('depot-surroundings-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup/'region').mkdir(parents=True)
                original={str(p):hashlib.sha256(b).hexdigest() for p,b in view.regions.items() if str(p) in paths}
                final={p:digest(stage/Path(p).name) for p in paths}
                for p in paths:
                    assert digest(Path(p))==original[p],('world changed',p)
                    shutil.copy2(p,backup/'region'/Path(p).name)
                    assert digest(backup/'region'/Path(p).name)==original[p]
                journal=[dict(pos=p,before=view.block(p),after=s,before_entity=view.entities.get(p),after_entity=plan.bes.get(p)) for p,s in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                geometry=[]
                for card in plan.anchors:
                    name,pos,facing=card['id'],card['pos'],card['facing']
                    geometry.append(dict(item=card,visual_boxes=plan.visual_boxes(name,pos,facing)))
                (backup/'yard-plan.json').write_text(json.dumps(dict(groups=plan.groups,items=geometry,stairs=plan.stairs,roof=plan.roof_cards),ensure_ascii=False,indent=2),encoding='utf8')
                summary.update(backup=str(backup),original_sha256=original,final_sha256=final,world_files_before=before)
                report=backup/'report.json'
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert manifest(WORLD)==before,'World changed before publication'
                    for p in sorted(paths):
                        atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                    live=WorldView(WORLD)
                    for p,s in plan.edits.items():
                        assert live.block(p)==s and live.entities.get(p)==plan.bes.get(p),('live state',p)
                    after=manifest(WORLD)
                    expected=dict(before)
                    expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in final.items()})
                    assert after==expected,'Unexpected world file changed'
                    assert manifest(INSTANCE/'projecty/projecty-world')==template,'Protected template changed'
                    summary.update(applied=True,unchanged_world_files_verified=len(before)-len(paths),template_unchanged=True)
                    report.write_text(json.dumps(summary,indent=2),encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):
                        atomic_copy(backup/'region'/Path(p).name,Path(p))
                    assert manifest(WORLD)==before,'Rollback failed'
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='world_files_before'}),flush=True)
                return summary
        finally:
            plan.jar.close()


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
