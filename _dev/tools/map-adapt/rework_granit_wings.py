"""Rework Granit's upper side rooms and their approaches, offline.

Dry-run unless --apply. Reuses the locked, staged, journalled bunker writer.
The north part of the old left store and the entire lower complex are kept.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from functools import lru_cache
import itertools
import math
import tomllib

from add_bunker_loot import run
from dress_agroprom import AIR, HORIZONTAL, INSTANCE, inside, unpacked_position
from dress_nii_offices import intersects
from nbtlib import get
from rework_military_bunker import Bunker

PREFIX = 'projecty-granit-wings-'
SHELLS = {
    'armory': (-5496, -5480, 2122, 2134, 79),
    'mess': (-5465, -5447, 2127, 2147, 78),
}
# Outer corridor shells followed by their union of unobstructed inner strips.
CORRIDORS = [(-5487, -5483, 2134, 2144), (-5486, -5478, 2140, 2144),
             (-5470, -5464, 2140, 2144),
             (-5487, -5483, 2143, 2151), (-5486, -5478, 2147, 2151),
             (-5463, -5459, 2146, 2151), (-5470, -5460, 2147, 2151)]
PASSAGES = [(-5486, -5484, 2133, 2143), (-5486, -5478, 2141, 2143),
            (-5470, -5464, 2141, 2143),
            (-5486, -5484, 2143, 2150), (-5486, -5478, 2148, 2150),
            (-5462, -5460, 2146, 2150), (-5470, -5460, 2148, 2150),
            (-5477, -5471, 2148, 2150)]
OLD_TAILS = [(-5486,-5482,2151,2154),(-5462,-5460,2151,2154)]
EPS = 1e-5


def in_rect(p, rect):
    return rect[0] <= p[0] <= rect[1] and rect[2] <= p[2] <= rect[3]


class Wings(Bunker):
    def __init__(self, view):
        super().__init__(view)
        assert self.name((-5493, 73, 2123)) == 'zcraft_decorations:sfz_csfanbuxiang', 'Unexpected armory source'
        view.block((-5457,75,2134))  # Load the right chunk's BlockEntity index.
        assert get(view.entities.get((-5457, 75, 2134), {}), 'id') == 'minecraft:sign', 'Unexpected mess source'
        self.removed = set()
        self.retained = []
        self.original_anchors = []
        cfg = tomllib.loads((INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8-sig'))
        self.loot_allow = {n.split(':')[-1] for n in cfg['decorCrateBlocks']}
        for x, y, z in itertools.product(range(-5500, -5443), range(73, 81), range(2104, 2155)):
            p = (x, y, z)
            block = view.block(p)
            name = get(block, 'Name')
            if not name.startswith('zcraft_decorations:') or name.endswith(':collision_proxy'):
                continue
            name = name.split(':')[1]
            facing = get(get(block, 'Properties', {}), 'facing', 'north')
            self.original_anchors.append(dict(id=name, pos=p, facing=facing))
            if any(in_rect(p, s) and 72 <= y <= s[4] for s in SHELLS.values()):
                self.removed.add(p)
                continue
            boxes = self.visual_boxes(name, p, facing)
            self.boxes.extend((b, name, p) for b in boxes)
            self.retained.append(dict(id=name, pos=p, facing=facing))
        self.features = Counter()

    def allowed(self, p):
        if any(in_rect(p, s) and 72 <= p[1] <= s[4] for s in SHELLS.values()):
            return True
        if any(in_rect(p, s) and 72 <= p[1] <= 77 for s in CORRIDORS):
            return True
        if any(in_rect(p, s) and 72 <= p[1] <= 76 for s in PASSAGES+OLD_TAILS):
            return True
        # The existing north store is reached through a new broad doorway.
        if -5490 <= p[0] <= -5488 and 2120 <= p[2] <= 2123 and 72 <= p[1] <= 76:
            return True
        return p in {(-5480,75,2140), (-5468,75,2140)}

    def put(self, p, block, entity=None):
        assert self.allowed(p), ('Outside wing edit boundary', p)
        original = self.view.block(p)
        name = get(original, 'Name')
        oldbe = self.view.entities.get(p)
        assert not any(t in name for t in ('leaves', '_wood', '_log')), ('Protected vegetation', p)
        if name.startswith('zcraft_decorations:') and not name.endswith(':collision_proxy'):
            assert p in self.removed, ('Retained decor', p)
        if oldbe:
            identifier = get(oldbe, 'id')
            assert identifier.startswith('framedblocks:') or identifier == 'minecraft:sign', ('Protected BE', p, identifier)
        if original == block and oldbe == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        self.bes.pop(p, None)
        if entity:
            self.bes[p] = entity

    def shell(self, label):
        x0,x1,z0,z1,roof = SHELLS[label]
        self.rooms[label] = dict(bounds=[x0,72,z0,x1,roof,z1], floor=73, clear_height=roof-73)
        assert all(get(self.view.block((x,y,z)), 'Name') == 'minecraft:stone'
                   for x in range(x0,x1+1) for z in range(z0,z1+1)
                   for y in range(roof+1,roof+5)), ('Rock cover', label)
        for x,z in itertools.product(range(x0,x1+1),range(z0,z1+1)):
            self.block(x,72,z,'smooth_stone')
            self.block(x,roof,z,'stone_bricks')
            for y in range(73,roof):
                wall = x in (x0,x1) or z in (z0,z1)
                self.block(x,y,z,('gray_terracotta' if y==74 else 'stone_bricks') if wall else 'air')
        for x,z in itertools.product(range(x0+3,x1,5),range(z0+3,z1,5)):
            self.block(x,roof,z,'sea_lantern')

    def approaches(self):
        for x0,x1,z0,z1 in CORRIDORS:
            for x,z in itertools.product(range(x0,x1+1),range(z0,z1+1)):
                self.block(x,72,z,'smooth_stone')
                self.block(x,77,z,'stone_bricks')
                for y in range(73,77):
                    self.block(x,y,z,'stone_bricks')
        # Close the unused ends of the old crawling passages, then connect
        # their useful sections to both the near entrance and upper lobby.
        for rect in OLD_TAILS:
            for x,z in itertools.product(range(rect[0],rect[1]+1),range(rect[2],rect[3]+1)):
                for y in range(72,77): self.block(x,y,z,'stone_bricks')
        for rect in PASSAGES:
            for x,z in itertools.product(range(rect[0],rect[1]+1),range(rect[2],rect[3]+1)):
                self.block(x,72,z,'smooth_stone')
                for y in range(73,77): self.block(x,y,z,'air')
        for x,z in [(-5485,2137),(-5482,2142),(-5467,2142),(-5485,2148),(-5463,2148)]:
            self.block(x,77,z,'sea_lantern')
        # Keep the retained north storeroom connected on the same floor level.
        for x,z in itertools.product(range(-5490,-5487),range(2120,2124)):
            self.block(x,72,z,'smooth_stone')
            for y in range(73,77): self.block(x,y,z,'air')
        self.sign((-5480,75,2140),'east',['ОРУЖЕЙНАЯ','Выдача и хранение','←', 'ГРАНИТ'])
        self.sign((-5468,75,2140),'west',['СТОЛОВАЯ','Кухня и запас','→', 'ГРАНИТ'])

    def item(self, name, p, facing, *, role, group, use=None, wall=None, category=None, tolerance=.008):
        if category:
            assert name in self.loot_allow, ('Not lootable in installed configuration', name)
            assert p not in {a['pos'] for a in self.original_anchors}, ('Do not reuse an old loot history position',p)
            assert inside(p[0]+.5,p[2]+.5,self.view.boundary['points']), ('Outside raid boundary',p)
            for zone in self.view.zones['objects']:
                if zone.get('type')=='safe' and 'min' in zone:
                    a,b=zone['min'],zone['max']
                    assert not (a['x']<=p[0]<=b['x'] and a['y']<=p[1]<=b['y'] and a['z']<=p[2]<=b['z']), ('Inside safe zone',p)
        self.decor(name,p,facing,role=role,group=group,use=use,wall=wall,floor_tolerance=tolerance)
        if category: self.anchors[-1]['loot_category'] = category

    def armory(self):
        for z in (2124,2127,2130):
            self.item('sfz_qiangguizi',(-5495,73,z),'east',role='Получить и вернуть оружие',
                      group='Оружейная: пристенный оружейный ряд',use=(-5493.5,73,z+.5),
                      wall=(0,-5495,'min'),category='weapon')
        self.item('sfz_qiangguizi',(-5484,73,2123),'south',role='Резервное оружие',
                  group='Оружейная: северный резерв',use=(-5483.5,73,2125),
                  wall=(2,2123,'min'),category='weapon')
        self.item('sfz_baoxiangui',(-5481,73,2123),'west',role='Документы выдачи и ключи',
                  group='Оружейная: учёт',use=(-5482.5,73,2123.5),wall=(0,-5480,'max'),category='safe')
        self.box(-5481,-5481,73,73,2126,2132,'iron_block')
        for z in (2126,2128,2130):
            self.item('sfz_csdanyaoxiang',(-5481,74,z),'west',role='Выдать боеприпасы с прилавка',
                      group='Оружейная: выдача боеприпасов',use=(-5482.5,73,z+.5),category='ammo')
        self.item('sfz_yiliaoxiangzi',(-5481,74,2132),'west',role='Аптечка поста выдачи',
                  group='Оружейная: выдача боеприпасов',use=(-5482.5,73,2132.5),category='medical')
        for x in (-5492,-5489):
            self.item('sfz_wuqimuxiang',(x,73,2133),'north',role='Оружейные комплекты у стены хранения',
                      group='Оружейная: резерв в транспортной таре',use=(x+.5,73,2131.5),
                      wall=(2,2134,'max'),category='weapon')
        self.box(-5491,-5488,73,73,2126,2126,'iron_block')
        self.item('sfz_gongjuxiang',(-5490,74,2126),'north',role='Осмотреть и обслужить выданное оружие',
                  group='Оружейная: стол осмотра',use=(-5489.5,73,2124.5),category='tool')
        self.item('sfz_wenjian_34',(-5488,74,2126),'south',role='Ведомость на поверхности стола',
                  group='Оружейная: стол осмотра')

    def mess(self):
        # Kitchen work line, sink, cold storage and an island stove. A working
        # aisle separates the island from the back counter and dining tables.
        for x in (-5462,-5461,-5459,-5458,-5457): self.block(x,73,2128,'iron_block')
        self.item('shui_chi',(-5460,73,2128),'south',role='Помыть посуду у кухонной линии',
                  group='Столовая: кухня',use=(-5459.5,73,2129.4),wall=(2,2128,'min'))
        self.item('chu_fang_2',(-5459,73,2130),'south',role='Приготовить и выдать еду с кухонного острова',
                  group='Столовая: кухня',use=(-5458.5,73,2132.0),tolerance=.02)
        # Four model feet extend exactly 0.01875 m into the full supporting
        # floor; the measured 0.02 tolerance applies only to this model.
        for x in (-5454,-5451):
            self.item('sfz_bingxiang',(x,73,2128),'south',role='Холодное хранение возле кухни',
                      group='Столовая: кухня',use=(x+.5,73,2130),wall=(2,2128,'min'))
        for x,facing,plane,side in [(-5464,'east',-5464,'min'),(-5448,'west',-5447,'max')]:
            for z in (2129,2132,2135):
                self.item('sfz_cangkuxiangzi',(x,73,z),facing,role='Получить сухой паёк из запаса столовой',
                          group='Столовая: продовольственный запас',use=(x+(1.5 if facing=='east' else -1.5),73,z+.5),
                          wall=(0,plane,side),category='supply')
        self.item('sfz_daxingshipingui',(-5448,73,2139),'west',role='Хранение столовой посуды',
                  group='Столовая: посудный шкаф',use=(-5449.5,73,2139.5),wall=(0,-5447,'max'))
        for i,(x,z) in enumerate(itertools.product((-5459,-5453),(2135,2139,2143))):
            self.item('can_zhuo_'+str(i%4+1),(x,73,z),'south',role='Сесть за стол с встроенными сиденьями',
                      group='Столовая: обеденная группа '+str(i+1),use=(x-1,73,z+.5))
        self.item('sfz_lajitong',(-5462,73,2130),'south',role='Сбор отходов рядом с мойкой',group='Столовая: кухня')

    def validate(self):
        # Ensure new architecture has not cut a retained model from the old
        # store, including model parts outside the anchor cell.
        retained_positions = {tuple(c['pos']) for c in self.retained}
        for b,name,p in self.boxes:
            if tuple(p) not in retained_positions: continue
            for q in itertools.product(*(range(math.floor(b[i]+EPS),math.ceil(b[i+3]-EPS)) for i in range(3))):
                if q in self.edits and get(self.edits[q],'Name') not in AIR:
                    assert not intersects(b,(*q,q[0]+1,q[1]+1,q[2]+1)), ('Retained model cut by architecture',name,p,q)
        # Full corridor strips must remain flat, three blocks wide and four
        # blocks high. Check all their cells, not just a central route line.
        for rect in PASSAGES:
            for x,z in itertools.product(range(rect[0],rect[1]+1),range(rect[2],rect[3]+1)):
                assert self.name((x,72,z))=='minecraft:smooth_stone'
                for y in range(73,77): assert self.name((x,y,z)) in AIR, ('Passage obstructed',x,y,z)
        collision = {}
        for a in self.retained+self.cards:
            for key,parts in self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]['shapes'].items():
                d = unpacked_position(key)
                q = tuple(a['pos'][i]+d[i] for i in range(3))
                collision.setdefault(q,[]).extend(tuple(b[i]+q[i%3] for i in range(6)) for b in parts)
        @lru_cache(None)
        def clear(q):
            x,z = q[0]/2,q[1]/2
            box = (x-.4,73,z-.4,x+.4,74.9,z+.4)
            for xx,zz in itertools.product(range(math.floor(x-.4+EPS),math.ceil(x+.4-EPS)),
                                           range(math.floor(z-.4+EPS),math.ceil(z+.4-EPS))):
                floor = self.name((xx,72,zz))
                if floor not in {'minecraft:smooth_stone','minecraft:stone','minecraft:gravel',
                                 'minecraft:gold_ore','minecraft:green_wool','minecraft:white_wool',
                                 'minecraft:magenta_wool','minecraft:chiseled_stone_bricks',
                                 'minecraft:cobblestone','minecraft:light_gray_wool'}: return False
                for yy in (73,74):
                    p = (xx,yy,zz)
                    if p in collision:
                        if any(intersects(box,b) for b in collision[p]): return False
                    elif self.name(p) not in AIR: return False
            return True
        start = (-5474*2+1,2142*2+1)
        targets = self.targets+[('Сохранённый северный склад',(-5488.5,73,2120.5)),
                                ('Основной вход',(-5473.5,73,2155.5)),
                                ('Начало прежнего спуска',(-5473.5,73,2133.5))]
        goals = {tuple(round(v*2) for v in (p[0],p[2])):label for label,p in targets}
        assert clear(start), 'Lobby start obstructed'
        queue,seen,parent = deque([start]),{start},{}
        while queue and not goals.keys() <= seen:
            q=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                n=q[0]+dx,q[1]+dz
                if -5496*2<n[0]<-5447*2 and 2119*2<n[1]<2157*2 and n not in seen and clear(n):
                    seen.add(n);parent[n]=q;queue.append(n)
        assert goals.keys()<=seen, ('No standing access',[(goals[q],q) for q in goals.keys()-seen])
        for q,label in goals.items():
            path=[q]
            while path[-1]!=start:path.append(parent[path[-1]])
            self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,73,z/2) for x,z in reversed(path)]))

    def build(self):
        self.shell('armory')
        self.shell('mess')
        self.approaches()
        self.armory()
        self.mess()
        self.validate()
        self.features.update(removed_old_anchors=len(self.removed),retained_nearby_anchors=len(self.retained),
                             passage_width=3,passage_height=4)
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=Wings,backup_prefix=PREFIX)
