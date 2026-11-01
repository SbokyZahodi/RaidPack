"""Dress Granit's rooms and entrance apron in projecty-world, offline.

Dry-run by default. Uses the existing locked, staged, journalled map writer.
Only previously empty cells are eligible; the character template is protected.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from functools import lru_cache
import itertools

from add_bunker_loot import run
from dress_agroprom import AIR
from dress_bunker_floor import FloorPlan
from dress_nii_offices import intersects
from fortify_military_warehouse import WALK_THROUGH
from rework_military_bunker import Bunker
from nbtlib import get

PREFIX = 'projecty-granit-dressing-'
APRON_FLOOR = {'minecraft:grass_block', 'minecraft:stone', 'minecraft:cobblestone',
               'minecraft:mossy_cobblestone', 'minecraft:chiseled_stone_bricks',
               'minecraft:obsidian'}


class GranitPlan(FloorPlan):
    def __init__(self, view):
        super().__init__(view)
        # Scan existing exterior anchors too: model overhangs matter even when
        # a candidate anchor cell is empty. Keep their exact installed geometry.
        for z in range(2153, 2210):
            for x in range(-5497, -5446):
                for y in range(73, 78):
                    p = (x, y, z)
                    block = view.block(p)
                    name = get(block, 'Name')
                    if not name.startswith('zcraft_decorations:') or name.endswith(':collision_proxy'):
                        continue
                    facing = get(get(block, 'Properties', {}), 'facing', 'north')
                    name = name.split(':')[1]
                    self.boxes.extend((b, name, p) for b in self.visual_boxes(name, p, facing))
        self.features = Counter()
        self.exterior_reserve = set()
        self.exterior_routes = self.apron_routes()
        for route in self.exterior_routes:
            for x, _, z in route['points']:
                self.exterior_reserve.update((x+dx, z+dz) for dx, dz in itertools.product((0, 1), repeat=2))

    def apron_routes(self):
        """Conservative 2x2x2 passages, including existing model overhangs."""
        @lru_cache(None)
        def clear(x, z):
            for dx, dz in itertools.product((0, 1), repeat=2):
                q = (x+dx, z+dz)
                if get(self.view.block((q[0], 72, q[1])), 'Name') not in APRON_FLOOR:
                    return False
                if any(get(self.current((q[0], y, q[1])), 'Name') not in WALK_THROUGH for y in (73, 74)):
                    return False
            box = (x, 73, z, x+2, 75, z+2)
            return not any(intersects(box, b) for b, _, _ in self.boxes)
        start = (-5474, 2208)
        targets = {(-5475, 2157), (-5488, 2172), (-5464, 2169), (-5460, 2192)}
        assert clear(*start)
        queue, seen, parent = deque([start]), {start}, {}
        while queue and not targets <= seen:
            x, z = queue.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                q = x+dx, z+dz
                if (-5496 <= q[0] <= -5450 and 2157 <= q[1] <= 2208
                        and q not in seen and clear(*q)):
                    parent[q] = (x, z)
                    seen.add(q)
                    queue.append(q)
        assert targets <= seen, ('No two-block exterior route', targets-seen)
        routes = []
        for target in sorted(targets):
            path = [target]
            while path[-1] != start:
                path.append(parent[path[-1]])
            routes.append(dict(target=f'Двор: {target}', prism=[2, 2],
                               points=[(x, 73, z) for x, z in reversed(path)]))
        return routes

    def name(self, p):
        name = super().name(p)
        # These surveyed full cubes provide the same flat support at Y=73.
        if p[1] == 72 and name in APRON_FLOOR:
            return 'minecraft:smooth_stone'
        return name

    def allowed(self, p):
        x, y, z = p
        if 73 <= y <= 76:
            # Keep the central portal apron entirely free of new objects.
            return (-5493 <= x <= -5451 and 2157 <= z <= 2206
                    and not (-5479 <= x <= -5469 and z <= 2170)
                    and (x, z) not in self.exterior_reserve)
        return super().allowed(p)

    def litter(self, name, x, z, facing, *, role, group):
        # Retain a completely clear standing footprint at every existing use
        # target. This is in addition to the final swept collision route check.
        for _, p in self.targets:
            if abs(x + .5 - p[0]) < 1.25 and abs(z + .5 - p[2]) < 1.25:
                self.skips.append(dict(id=name, x=x, z=z, group=group,
                                       reason='Reserved existing standing/use footprint'))
                return False
        return super().litter(name, x, z, facing, role=role, group=group)

    def outside(self, group, items):
        for name, x, z, facing, role in items:
            # Fixed authored anchors. A conflict is reported, never displaced
            # into an arbitrary free patch elsewhere in the scene.
            snapshot = (dict(self.edits), dict(self.bes), len(self.cards),
                        len(self.anchors), len(self.boxes))
            try:
                for box in self.visual_boxes(name, (x, 73, z), facing):
                    assert not any(intersects(box, (xx, 73, zz, xx+1, 75, zz+1))
                                   for xx, zz in self.exterior_reserve), 'Reserved exterior passage'
                self.decor(name, (x, 73, z), facing, role=role, group=group)
                self.features[group] += 1
            except AssertionError as error:
                self.edits, self.bes = snapshot[:2]
                del self.cards[snapshot[2]:]
                del self.anchors[snapshot[3]:]
                del self.boxes[snapshot[4]:]
                self.skips.append(dict(id=name, x=x, z=z, group=group, reason=str(error)))

    def build(self):
        self.quarters()
        self.power()
        self.garage()
        self.radio()
        self.corridor()
        self.outside('Двор — распаковка снабжения слева', [
            ('sfz_dian_cang_ban', -5485, 2168, 'south', 'Пустой поддон рядом с существующей грузовой тарой'),
            ('sfz_dishangsanluodemuban', -5488, 2167, 'east', 'Обрезки вскрытого ящика у брезентовой тары'),
            ('sfz_laji_5', -5485, 2165, 'north', 'Упаковочный мусор между тарой и бочкой'),
            ('sfz_laji_4', -5487, 2169, 'west', 'Обрывки упаковки у места разгрузки'),
            ('sfz_lajidai', -5490, 2164, 'south', 'Собранный мусор у края погрузочной площадки'),
            ('sfz_dishangguantou_1', -5483, 2167, 'east', 'Банки у бочки после привала грузчиков'),
        ])
        self.outside('Двор — снабжение правого поста', [
            ('sfz_dian_cang_ban', -5457, 2174, 'west', 'Пустой поддон у оружейного ящика за укреплением'),
            ('sfz_dishangsanluodemuban', -5461, 2175, 'north', 'Обломки упаковки позади поста'),
            ('sfz_laji_5', -5454, 2166, 'east', 'Мусор у правой бочки и склона'),
            ('sfz_laji_4', -5458, 2167, 'south', 'Обёртки возле топливного запаса'),
            ('sfz_dishangguantou_2', -5462, 2173, 'north', 'Пустая консервная банка за мешками'),
            ('sfz_lajidai', -5452, 2176, 'west', 'Мешок отходов с края поста'),
        ])
        self.outside('Двор — оставленный караульный пост', [
            ('sfz_dishangguantou_1', -5458, 2191, 'north', 'Остатки пайка рядом с караульной будкой'),
            ('sfz_laji_4', -5461, 2194, 'east', 'Обрывки возле будки'),
            ('sfz_lajidai', -5456, 2196, 'west', 'Отходы у задней стены караулки'),
            ('sfz_laji_5', -5452, 2191, 'south', 'Мусор у запаса топлива'),
            ('sfz_dishangsanluodemuban', -5455, 2197, 'east', 'Обрезки ремонтной доски у караулки'),
        ])
        self.outside('Двор — следы у оборонительного рубежа', [
            ('sfz_laji_4', -5488, 2177, 'west', 'Обёртки позади левого огневого поста'),
            ('sfz_dishangguantou_2', -5485, 2178, 'east', 'Банка из пайка за мешками'),
            ('sfz_laji_5', -5492, 2183, 'south', 'Наносимый ветром мусор у ограды'),
            ('sfz_dishangsanluodemuban', -5491, 2190, 'south', 'Щепки вдоль боковой ограды'),
            ('sfz_laji_4', -5488, 2199, 'north', 'Мелкий сор за бетонным барьером'),
            ('sfz_laji_5', -5470, 2203, 'west', 'Мусор у основания внешнего заграждения'),
        ])
        self.routes = []
        # Unlike the historical litter check, use actual low-prop collisions:
        # every route must work without assuming the player steps over litter.
        Bunker.validate_access(self)
        self.routes.extend(self.apron_routes())
        self.features['existing_furniture'] = len(self.cards)-len(self.anchors)
        self.features['skipped'] = len(self.skips)
        self.features['placement_conflicts'] = self.skips
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply, plan_factory=GranitPlan, backup_prefix=PREFIX)
