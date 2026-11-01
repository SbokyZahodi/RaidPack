"""Authored rebuild of the surveyed Svalka railway depot, offline.

Dry-run by default; --apply holds the world lock, stages and verifies all chunks,
retains SHA-256 rollback copies and an exact cell/entity journal. No game launch.
Only saves/projecty-world is writable. The locomotive and its chest are retained.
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
from datetime import datetime
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, state, stage_plan, digest
from rework_nii_complex import Nii, STEP
from rebuild_agroprom_tractor import add_light_halo
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
SURVEY_SHA = '167d4558cb30e249fd4969bb2709194d1c3318ed0faa2b78a3fd71909a32cfc6'
FIRST_PASS_SHA = 'fe5b3ff639db8c3077663dba6fd75f5d27e96f0cdc3ec7ac98bcff5d262f8005'
SHELTER_FINISHED_SHA = 'eddc74036aaa45ee756c25aef8ec9c1551c9361790b1afed7b2fe29383985d6b'
BOUNDS = [(-4310, -4227, 70, 100, 2209, 2256),
          (-4307, -4263, 72, 85, 2258, 2270)]
ROOMS = {
    'spares': ('Склад запчастей', -4307, -4291, 2211, 2218, -4298),
    'workshop': ('Слесарная мастерская', -4289, -4271, 2211, 2218, -4280),
    'electric': ('Электромастерская', -4269, -4254, 2211, 2218, -4261),
    'dispatch': ('Диспетчерская', -4252, -4240, 2211, 2218, -4247),
    'tools': ('Инструментальная', -4307, -4291, 2240, 2247, -4298),
    'crew': ('Комната бригады', -4289, -4271, 2240, 2247, -4280),
    'canteen': ('Бытовой уголок', -4269, -4254, 2240, 2247, -4261),
    'office': ('Кабинет мастера', -4252, -4240, 2240, 2247, -4247),
}
# Vertex heights in sixteenths. Adjacent roof cells share exactly the same edge.
ROOF = [90, 91, 92, 93, 93.5, 94, 94.5, 95, 95.25, 95.5,
        95.5, 95.5, 95.5, 95.5, 95.5, 95.25, 95, 94.5, 94,
        93.5, 93, 92, 91, 90]
ROOF = [int(h * 16) for h in ROOF]
DOUBLE = state('smooth_stone_slab', type='double', waterlogged='false')


class Depot(Nii):
    def __init__(self, view):
        super().__init__(view)
        self.retained = {(x, y, z) for x in range(-4272, -4248)
                         for y in range(72, 80) for z in range(2229, 2235)}
        self.room_id = 'shell'
        self.roof_cards = []
        self.reserved_routes = []

    def put(self, p, block, entity=None):
        x, y, z = p
        assert any(a <= x <= b and c <= y <= d and e <= z <= f
                   for a, b, c, d, e, f in BOUNDS), ('Outside depot scope', p)
        old = self.view.block(p)
        old_entity = self.view.entities.get(p)
        assert p not in self.retained or (old == block and old_entity == entity), ('Locomotive protected', p)
        name = get(old, 'Name')
        assert not any(s in name for s in ('_log', '_wood', '_leaves', 'zcraft_decorations:')), ('Protected scenery', p, name)
        assert not old_entity or get(old_entity, 'id').startswith('framedblocks:'), ('Protected entity', p)
        if block == old and entity == old_entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
        else:
            self.edits[p] = copy.deepcopy(block)
            self.bes.pop(p, None)
            if entity is not None:
                self.bes[p] = copy.deepcopy(entity)

    def set(self, x, y, z, material, **properties):
        self.put((x, y, z), state(material, **properties))

    def fill(self, x1, x2, y1, y2, z1, z2, material, **properties):
        for x, y, z in itertools.product(range(x1, x2 + 1), range(y1, y2 + 1), range(z1, z2 + 1)):
            p = (x, y, z)
            if p not in self.retained:
                self.put(p, state(material, **properties))

    def roof_panel(self, x, z, north, south, material):
        y = math.ceil(max(north, south) / 16) - 1
        a, b = north - y * 16, south - y * 16
        assert 0 <= a <= 16 and 0 <= b <= 16 and max(a, b) > 0
        depths = (a, b, b, a)  # UP: NW, SW, SE, NE.
        p = (x, y, z)
        entity = framed_be(*p, 'minecraft:' + material)
        entity.update(id=(8, 'framedblocks:framed_collapsible_block'), face=(3, 1),
                      offsets=(3, sum((16 - h) << (5 * i) for i, h in enumerate(depths))))
        self.put(p, state('framedblocks:framed_collapsible_block', face='up', solid='true',
                         waterlogged='false', rot_split_line='false'), entity)
        self.roof_cards.append(dict(pos=p, north=north, south=south, material=material))

    def sign_at(self, p, facing, lines):
        lines = (lines + [''] * 4)[:4]
        text = dict(messages=(9, (8, [json.dumps({'text': s}, ensure_ascii=False) for s in lines])),
                    color=(8, 'black'), has_glowing_text=(1, 0))
        self.put(p, state('spruce_wall_sign', facing=facing, waterlogged='false'),
                 dict(id=(8, 'minecraft:sign'), x=(3, p[0]), y=(3, p[1]), z=(3, p[2]),
                      front_text=(10, text), back_text=(10, copy.deepcopy(text)), is_waxed=(1, 0)))

    def shell(self):
        # Clear only the building, its loading canopy, and the old southern shed.
        self.fill(-4310, -4238, 73, 100, 2209, 2249, 'air')
        self.fill(-4237, -4227, 73, 82, 2220, 2238, 'air')
        self.fill(-4237, -4237, 73, 100, 2209, 2219, 'air')
        self.fill(-4237, -4237, 73, 100, 2239, 2249, 'air')
        self.fill(-4307, -4263, 73, 85, 2258, 2270, 'air')
        # Continuous floor; tracks and wear interrupt broad concrete surfaces.
        self.fill(-4308, -4239, 72, 72, 2210, 2248, 'smooth_stone')
        for x in range(-4307, -4239):
            for z in (2225, 2229, 2233):
                if (x, 72, z) not in self.retained:
                    self.set(x, 72, z, 'gray_wool' if x % 7 else 'smooth_stone')
        # Two brick side wings, framed by reinforced concrete piers and cornices.
        piers = list(range(-4308, -4238, 9)) + [-4239]
        for z in (2210, 2248):
            self.fill(-4308, -4239, 73, 82, z, z, 'bricks')
            self.fill(-4309, -4238, 83, 83, z, z, 'light_gray_wool')
            for x in piers:
                self.fill(x, x, 73, 82, z, z, 'gray_wool')
            for start in range(-4305, -4241, 9):
                for x in range(start, min(start + 5, -4239)):
                    self.set(x, 75, z, 'light_gray_wool')
                    for y in range(76, 81):
                        damaged = z == 2248 and start == -4305 and (x + y) % 3
                        self.set(x, y, z, 'air' if damaged else ('gray_wool' if x == start + 2 else 'glass'))
            for x in range(-4307, -4240):
                if x % 11 in (0, 1):
                    self.set(x, 73, z, 'cracked_stone_bricks')
        # Tall nave: piers, high clerestory, and accessible service-room portals.
        for z in (2219, 2239):
            self.fill(-4308, -4239, 73, 84, z, z, 'bricks')
            self.fill(-4308, -4239, 85, 89, z, z, 'glass')
            self.fill(-4308, -4239, 90, 90, z, z, 'light_gray_wool')
            for x in piers:
                self.fill(x, x, 73, 90, z, z, 'gray_wool')
        for x in (-4290, -4270, -4253):
            self.fill(x, x, 73, 83, 2211, 2218, 'bricks')
            self.fill(x, x, 73, 83, 2240, 2247, 'bricks')
        for key, (label, a, b, z1, z2, door) in ROOMS.items():
            wall_z = 2219 if z1 < 2230 else 2239
            self.fill(door, door + 1, 73, 76, wall_z, wall_z, 'air')
            self.sign_at((door - 1, 75, wall_z + (1 if wall_z == 2219 else -1)),
                         'south' if wall_z == 2219 else 'north', [label])
        # End walls follow the vaulted envelope, leaving two wide vehicle portals.
        for x in (-4308, -4239):
            self.fill(x, x, 73, 83, 2211, 2247, 'bricks')
            for z in range(2219, 2240):
                top = min(ROOF[z - 2218], ROOF[z - 2218 + 1]) // 16 - 1
                self.fill(x, x, 84, top, z, z, 'light_gray_wool' if z in (2219, 2239) else 'bricks')
            for z in (2221, 2229, 2237):
                self.fill(x, x, 73, 88, z, z, 'gray_wool')
            self.fill(x, x, 73, 80, 2222, 2228, 'air')
            self.fill(x, x, 73, 80, 2230, 2236, 'air')
            self.fill(x, x, 81, 82, 2221, 2237, 'light_gray_wool')
            self.fill(x, x, 84, 89, 2223, 2235, 'glass')
            for z in (2226, 2229, 2232):
                self.fill(x, x, 84, 89, z, z, 'gray_wool')
            for z in (2220, 2238):
                self.fill(x, x, 73, 79, z, z, 'cyan_wool')
        # Side-wing roofs retain the lower spreading profile of the original depot.
        for x in range(-4309, -4237):
            for z in list(range(2209, 2219)) + list(range(2240, 2250)):
                if -4306 <= x <= -4297 and 2244 <= z <= 2249:
                    continue  # One local collapse, with rubble directly below.
                inner = 2218 - z if z < 2220 else z - 2240
                self.roof_panel(x, z, 85 * 16 - inner, 85 * 16 - inner + (1 if z < 2220 else -1),
                                'brown_wool' if -4267 <= x <= -4261 and z >= 2240 else 'light_gray_wool')
        # The smooth barrel crown is interrupted by two raised industrial skylights.
        for x in range(-4309, -4237):
            for i, z in enumerate(range(2218, 2241)):
                skylight = (x in range(-4286, -4278) or x in range(-4259, -4251)) and 2227 <= z <= 2231
                if skylight:
                    edge = x in (-4286, -4279, -4259, -4252) or z in (2227, 2231)
                    self.set(x, 95, z, 'brown_wool' if edge else 'glass')
                else:
                    self.roof_panel(x, z, ROOF[i], ROOF[i + 1], 'light_gray_wool')
        # Repeated arches and the crane runway are supported by the same piers.
        for x in piers:
            for z in range(2220, 2239):
                top = min(ROOF[z - 2218], ROOF[z - 2218 + 1]) // 16 - 1
                self.set(x, top, z, 'brown_wool')
            self.fill(x, x, 73, 86, 2220, 2220, 'gray_wool')
            # South runway brackets bear on the nave wall, leaving the gallery
            # stair two lanes wide below. The 1 m cantilever is tied at Y86.
            self.fill(x, x, 73, 86, 2239, 2239, 'gray_wool')
            self.fill(x, x, 86, 86, 2238, 2239, 'brown_wool')
        for z in (2220, 2238):
            self.fill(-4307, -4240, 86, 86, z, z, 'brown_wool')
        self.fill(-4286, -4285, 87, 87, 2220, 2238, 'brown_wool')
        self.fill(-4286, -4285, 87, 87, 2220, 2221, 'yellow_terracotta')
        self.fill(-4286, -4285, 87, 87, 2237, 2238, 'yellow_terracotta')
        self.fill(-4286, -4285, 85, 86, 2227, 2229, 'iron_block')
        self.fill(-4286, -4286, 80, 84, 2228, 2228, 'chain', axis='y', waterlogged='false')
        # Keep the old six decorative rail rows aligned with the approach tracks.
        for x in range(-4310, -4238):
            for z in (2226, 2227, 2228, 2230, 2231, 2232):
                if (x, 73, z) not in self.retained:
                    self.set(x, 73, z, 'powered_rail' if z in (2227, 2231) else 'detector_rail',
                             shape='east_west', powered='false', waterlogged='false')
        # Narrow inspection trench between the supporting rails, with a ladder.
        self.fill(-4296, -4283, 71, 73, 2227, 2227, 'air')
        self.fill(-4296, -4283, 70, 70, 2227, 2227, 'smooth_stone')
        for y in (71, 72):
            self.set(-4296, y, 2227, 'ladder', facing='east', waterlogged='false')
        # Ten two-wide steps lead to the head-end observation/control gallery.
        for step in range(10):
            self.fill(-4258 + step, -4258 + step, 73, 72 + step, 2237, 2238, 'gray_wool')
            self.fill(-4258 + step, -4258 + step, 73 + step, 73 + step, 2237, 2238,
                      'stone_brick_stairs', facing='east', half='bottom', shape='straight', waterlogged='false')
        self.fill(-4248, -4240, 82, 82, 2220, 2238, 'gray_wool')
        for z in range(2220, 2237):
            self.set(-4249, 83, z, 'iron_bars', north=str(z > 2220).lower(),
                     south=str(z < 2236).lower(), east='false', west='false', waterlogged='false')
        # Dedicated side entrances link the rooms directly to the yard.
        self.fill(-4280, -4279, 73, 76, 2210, 2210, 'air')
        self.fill(-4259, -4258, 73, 76, 2248, 2248, 'air')
        for x in (-4280, -4279):
            self.set(x, 72, 2209, 'smooth_stone')
        self.sign_at((-4238, 83, 2229), 'east', ['РЕМОНТНОЕ', 'ДЕПО', 'СВАЛКА'])
        # Purposeful industrial lighting; actual light caches are invalidated later.
        for x in (-4303, -4294, -4276, -4267, -4257, -4243):
            for z in (2222, 2236):
                self.set(x, 88, z, 'sea_lantern')
                for y in range(89,93):
                    self.set(x, y, z, 'chain', axis='y', waterlogged='false')
        for label, a, b, z1, z2, door in ROOMS.values():
            self.set((a + b) // 2, 83, (z1 + z2) // 2, 'sea_lantern')

    def yard(self):
        # Broad quiet concrete apron replaces the former checkerboard paving.
        self.fill(-4309, -4227, 72, 72, 2250, 2256, 'smooth_stone')
        self.fill(-4238, -4227, 72, 72, 2219, 2239, 'smooth_stone')
        for x in range(-4309, -4226):
            if x % 13 in (0, 1):
                self.set(x, 72, 2255, 'gravel')
        # New entrance canopy: thin roof, real supported crossbeams, clear portals.
        for x in (-4237, -4227):
            for z in (2221, 2237):
                self.fill(x, x, 73, 80, z, z, 'gray_wool')
            self.fill(x, x, 80, 80, 2221, 2237, 'brown_wool')
        for x in range(-4238, -4226):
            for z in range(2220, 2239):
                self.roof_panel(x, z, 81 * 16 + 8, 81 * 16 + 8, 'brown_wool' if x > -4232 else 'light_gray_wool')
        # Southern storage shelter is lower, open, and organised into working bays.
        self.fill(-4307, -4265, 72, 72, 2258, 2270, 'smooth_stone')
        self.fill(-4264, -4263, 72, 72, 2258, 2270, 'smooth_stone')
        self.fill(-4307, -4265, 73, 76, 2270, 2270, 'bricks')
        for x in (-4307, -4293, -4279, -4265):
            for z in (2259, 2269):
                self.fill(x, x, 73, 80, z, z, 'brown_wool')
            self.fill(x, x, 80, 80, 2259, 2269, 'brown_wool')
        for x in range(-4307, -4264):
            for z in range(2258, 2271):
                self.roof_panel(x, z, 82 * 16 - (z - 2258) // 2,
                                82 * 16 - (z - 2258 + 1) // 2,
                                'brown_wool' if x < -4297 or x > -4272 else 'light_gray_wool')
        # Small fuel bund: heavy drums stay away from doors and the pedestrian apron.
        self.fill(-4276, -4269, 73, 73, 2264, 2264, 'smooth_stone_slab', type='bottom', waterlogged='false')
        self.sign_at((-4274, 75, 2269), 'north', ['ГСМ', 'Не курить'])

    def room(self, name):
        self.room_id = name

    def item(self, name, x, z, front='north', *, y=73, group, role='Предмет рабочей группы', wall=None, use=None):
        self.decor(name, (x, y, z), front, role=role, group=group, wall=wall, use=use)

    def bench(self, x, z, length, front='north', *, y=73, group, seated=False):
        for xx in range(x, x + length):
            assert self.name((xx,y,z)) in AIR, ('Workbench would replace architecture',xx,y,z)
            self.put((xx, y, z), DOUBLE if xx in (x, x + length - 1) else
                     state('smooth_stone_slab', type='top', waterlogged='false'))
        dx, dz = STEP[front]
        distance=2 if seated else 1
        self.target((x + length // 2 + dx*distance, y, z + dz*distance), 'Подход к рабочему месту ' + group)

    def furnish(self):
        self.room('spares')
        for x in (-4305, -4302, -4299, -4296):
            self.item('sfz_huojiaman', x, 2211, 'south', group='Пристенный ряд запчастей', wall=('z', 2211), use=(x, 73, 2213))
        self.bench(-4305, 2216, 4, 'north', group='Выдача запчастей')
        self.item('sfz_peijianxiang', -4303, 2216, y=74, group='Выдача запчастей')
        self.item('sfz_zhixiang', -4293, 2212, group='Приём поставки', use=(-4293, 73, 2214))
        self.item('sfz_zhixiang', -4293, 2215, group='Приём поставки')
        self.room('workshop')
        self.bench(-4287, 2212, 7, 'south', group='Слесарная линия')
        self.item('sfz_gongjuxiang', -4285, 2212, y=74, group='Слесарная линия')
        self.item('sfz_peijianxiang', -4282, 2212, y=74, group='Слесарная линия')
        self.item('sfz_huojia', -4272, 2214, 'west', group='Стеллаж инструмента', wall=('x', -4271), use=(-4274, 73, 2214))
        self.item('sfz_luntai_2', -4286, 2217, group='Разобранный колёсный узел')
        self.item('sfz_luntai_2', -4284, 2217, group='Разобранный колёсный узел')
        self.room('electric')
        self.item('sfz_fadianji', -4267, 2212, 'south', group='Резервный генератор', use=(-4266, 73, 2214))
        self.bench(-4262, 2212, 5, 'south', group='Ремонт электрики')
        self.item('sfz_gongjuxiang', -4260, 2212, y=74, group='Ремонт электрики')
        self.item('sfz_huojiaman', -4255, 2215, 'west', group='Электрические запчасти', wall=('x', -4254), use=(-4257, 73, 2215))
        self.room('dispatch')
        self.bench(-4249, 2212, 6, 'south', group='Диспетчерский журнал', seated=True)
        self.item('sfz_diannao', -4247, 2212, 'south', y=74, group='Диспетчерский журнал')
        self.item('sfz_taidengai', -4244, 2212, y=74, group='Диспетчерский журнал')
        self.item('sfz_dengzi', -4247, 2213, 'north', group='Диспетчерский журнал')
        self.item('sfz_wenjiangui', -4240, 2216, 'west', group='Путевые документы', wall=('x', -4239), use=(-4242, 73, 2216))
        self.room('tools')
        for x in (-4305, -4302, -4299):
            self.item('sfz_huojiaman', x, 2240, 'south', group='Инструментальный ряд', wall=('z', 2240), use=(x, 73, 2242))
        self.bench(-4297, 2245, 4, 'north', group='Выдача инструмента')
        self.item('sfz_gongjuxiang', -4295, 2245, y=74, group='Выдача инструмента')
        self.room('crew')
        self.item('sfz_tiejiachuang', -4287, 2242, 'north', group='Отдых смены', use=(-4285, 73, 2242))
        self.item('sfz_tiejiachuang', -4287, 2245, 'north', group='Отдых смены', use=(-4285, 73, 2245))
        self.bench(-4280, 2245, 4, 'north', group='Сменный журнал', seated=True)
        self.item('sfz_wenjian_34', -4279, 2245, y=74, group='Сменный журнал')
        self.item('sfz_dengzi', -4279, 2244, 'south', group='Сменный журнал')
        self.item('sfz_wenjiangui', -4272, 2242, 'west', group='Личные шкафчики', wall=('x', -4271), use=(-4274, 73, 2242))
        self.room('canteen')
        self.item('sfz_bingxiang', -4268, 2247, 'north', group='Приготовление еды', wall=('z', 2248), use=(-4268, 73, 2245))
        self.bench(-4265, 2247, 4, 'north', group='Приготовление еды')
        self.item('sfz_zhuangmanshuilanzi', -4263, 2247, y=74, group='Приготовление еды')
        self.bench(-4267, 2241, 4, 'south', group='Обед смены', seated=True)
        for x in (-4266, -4264):
            self.item('sfz_dengzi', x, 2242, 'north', group='Обед смены')
        self.item('sfz_zhixiang', -4255, 2241, group='Продовольственный запас', use=(-4256, 73, 2242))
        self.room('office')
        self.bench(-4249, 2246, 6, 'north', group='Рабочее место мастера', seated=True)
        self.item('sfz_diannao', -4247, 2246, 'north', y=74, group='Рабочее место мастера')
        self.item('sfz_wenjian_34', -4244, 2246, y=74, group='Рабочее место мастера')
        self.item('sfz_dengzi', -4247, 2245, 'south', group='Рабочее место мастера')
        self.item('sfz_wenjiangui', -4240, 2242, 'west', group='Журналы ремонта', wall=('x', -4239), use=(-4242, 73, 2242))
        self.room('gallery')
        self.bench(-4246, 2224, 5, 'south', y=83, group='Пульт старшего смены', seated=True)
        self.item('sfz_diannao', -4244, 2224, 'south', y=84, group='Пульт старшего смены')
        self.item('sfz_dengzi', -4244, 2225, 'north', y=83, group='Пульт старшего смены')
        self.item('sfz_huojia', -4240, 2233, 'west', y=83, group='Схемы оборудования', wall=('x', -4239), use=(-4242, 83, 2233))
        self.room('hall')
        self.bench(-4278, 2220, 5, 'south', group='Текущий ремонт локомотива')
        self.item('sfz_gongjuxiang', -4276, 2220, y=74, group='Текущий ремонт локомотива')
        self.bench(-4288, 2238, 5, 'north', group='Разборка агрегатов')
        self.item('sfz_peijianxiang', -4286, 2238, y=74, group='Разборка агрегатов')
        self.item('sfz_youtong', -4304, 2234, group='Смазка у ремонтного поста', use=(-4303, 73, 2234))
        self.room('yard')
        for x in (-4303, -4300, -4297, -4291, -4288):
            self.item('sfz_huojiaman', x, 2269, 'north', group='Запас материалов под навесом', wall=('z', 2270), use=(x, 73, 2267))
        for x, z in ((-4303, 2262), (-4301, 2262), (-4288, 2262), (-4285, 2262)):
            self.item('sfz_zhixiang', x, z, group='Разгрузка', use=(x, 73, z - 1))
        for x in (-4275, -4273, -4270):
            self.item('sfz_youtong', x, 2267, group='ГСМ в ограждённом участке', use=(x, 73, 2266))

    def debris(self):
        # Multiple local sources in every room; movement/work zones remain clear.
        entries = {
            'spares': [(-4306,2214,'sfz_laji'),(-4306,2217,'sfz_lajidai'),(-4294,2217,'sfz_dishangsanluodemuban')],
            'workshop': [(-4288,2215,'sfz_laji_4'),(-4276,2212,'sfz_laji'),(-4274,2217,'sfz_dishangsanluodemuban')],
            'electric': [(-4268,2217,'sfz_laji_4'),(-4265,2216,'sfz_dishangsanluodemuban'),(-4256,2212,'sfz_laji')],
            'dispatch': [(-4251,2212,'sfz_wenjian_34'),(-4251,2216,'sfz_laji'),(-4241,2213,'sfz_laji_4')],
            'tools': [(-4305,2245,'sfz_yiduizhuantou'),(-4303,2246,'sfz_yiduizhuantou'),(-4300,2246,'sfz_dishangsanluodemuban'),(-4293,2241,'sfz_laji')],
            'crew': [(-4283,2246,'sfz_laji_5'),(-4282,2241,'sfz_laji'),(-4273,2246,'sfz_lajidai')],
            'canteen': [(-4267,2244,'sfz_laji_5'),(-4264,2244,'sfz_laji'),(-4255,2246,'sfz_lajidai')],
            'office': [(-4251,2242,'sfz_wenjian_34'),(-4250,2244,'sfz_laji_4'),(-4241,2246,'sfz_laji')],
            'hall': [(-4304,2221,'sfz_yiduizhuantou'),(-4302,2221,'sfz_yiduizhuantou'),(-4293,2234,'sfz_laji_4'),(-4287,2234,'sfz_dishangsanluodemuban'),(-4272,2224,'sfz_laji'),(-4268,2224,'sfz_laji_4'),(-4256,2221,'sfz_dishangsanluodemuban'),(-4244,2221,'sfz_yiduizhuantou')],
            'yard': [(-4305,2265,'sfz_laji'),(-4301,2265,'sfz_dishangsanluodemuban'),(-4290,2265,'sfz_laji_4'),(-4285,2265,'sfz_laji'),(-4267,2268,'sfz_lajidai'),(-4303,2251,'sfz_yiduizhuantou'),(-4299,2251,'sfz_dishangsanluodemuban'),(-4277,2255,'sfz_laji_4'),(-4243,2255,'sfz_laji')],
        }
        for room, placements in entries.items():
            self.room(room)
            for x, z, prop in placements:
                self.item(prop, x, z, group='Следы использования / ' + room,
                          role='Напольные следы у рабочего места, хранения или повреждения')
        self.room('gallery')
        self.item('sfz_wenjian_34', -4241, 2227, y=83, group='Покинутый пульт')
        self.item('sfz_laji', -4246, 2235, y=83, group='Уборка у стены галереи')

    def collision(self, p, *, walk=False):
        n = self.name(p)
        if n.endswith('_rail') or n == 'minecraft:rail':
            return [(p[0], p[1], p[2], p[0]+1, p[1]+.125, p[2]+1)]
        return super().collision(p, walk=walk)

    def clear_person(self, x, y, z):
        from dress_nii_offices import intersects
        body = (x+.2, y+.15, z+.2, x+.8, y+1.95, z+.8)
        if any(intersects(body,b) for yy in range(y,y+2)
               for b in self.route_visual.get((x,yy,z),[])):
            return False
        return not any(intersects(body, b) for xx in range(x-1,x+2) for zz in range(z-1,z+2)
                       for yy in range(y,y+2) for b in self.collision((xx,yy,zz), walk=True))

    def validate_depot(self):
        self.route_visual={}
        for box,_,_ in self.boxes:
            for p in itertools.product(*(range(math.floor(box[i]+1e-5),math.ceil(box[i+3]-1e-5)) for i in range(3))):
                self.route_visual.setdefault(p,[]).append(box)
        # Shared top edges are continuous in both axes, including the lower
        # roofs. Skylight curbs and the authored collapse are explicit gaps.
        roof={}
        for r in self.roof_cards:
            x,_,z=r['pos']
            group=('vault' if r['north']>=90*16 else 'shed' if z>=2258 else
                   'wing' if min(r['north'],r['south'])>=84*16 else 'canopy')
            roof[group,x,z]=r
        seams=0
        for (group,x,z),r in roof.items():
            other=roof.get((group,x,z+1))
            if other:
                assert r['south']==other['north'], ('Roof Z seam',group,x,z)
                seams+=1
            other=roof.get((group,x+1,z))
            if other:
                assert (r['north'],r['south'])==(other['north'],other['south']), ('Roof X seam',group,x,z)
                seams+=1
        # Exact full-height routes on the fixed floor; two parallel lanes are
        # reserved along both nave sides and through every service-room doorway.
        for z in (2222, 2223, 2235, 2236):
            for x in range(-4310, -4226):
                assert self.clear_person(x,73,z), ('Main route obstructed',x,z)
        for key, (_, a, b, z1, z2, door) in ROOMS.items():
            wall_z = 2219 if z1 < 2230 else 2239
            for x in (door, door+1):
                assert self.clear_person(x,73,wall_z), ('Room portal obstructed',key,x)
        walkable = set()
        for x in range(-4310,-4226):
            for z in range(2209,2271):
                # Never use the trench, unsupported terrain, stairs or low props
                # as regular fixed-floor support.
                floor = self.name((x,72,z))
                if floor in AIR or floor.endswith('_slab') or floor.startswith('framedblocks:'):
                    continue
                if self.clear_person(x,73,z):walkable.add((x,z))
        start=(-4228,2223);seen={start};queue=deque([start])
        while queue:
            x,z=queue.popleft()
            for q in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if q in walkable and q not in seen:seen.add(q);queue.append(q)
        inaccessible=[]
        for t in self.targets:
            x,y,z=t['pos']
            if y==73 and (x,z) not in seen:inaccessible.append(t)
        assert not inaccessible, ('Unreachable work/loot approach',inaccessible)
        # Upper landing, deck corridor and target approaches have separate 3D checks.
        for x in range(-4248,-4239):
            assert self.clear_person(x,83,2237), ('Gallery landing',x)
        upper={(x,z) for x in range(-4248,-4239) for z in range(2220,2239) if self.clear_person(x,83,z)}
        deck={(-4248,2237)};queue=deque(deck)
        while queue:
            x,z=queue.popleft()
            for q in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if q in upper and q not in deck:deck.add(q);queue.append(q)
        for t in self.targets:
            if t['pos'][1]==83:assert (t['pos'][0],t['pos'][2]) in deck, ('Gallery target',t)
        for i in range(10):
            x=-4258+i;y=73+i
            for z in (2237,2238):
                assert get(get(self.current((x,y,z)),'Properties'),'facing')=='east'
                assert self.name((x,y+1,z)) in AIR and self.name((x,y+2,z)) in AIR, ('Stair headroom',x,z)
        for p in self.retained:
            assert self.current(p)==self.view.block(p)
            assert p not in self.edits and p not in self.bes
        assert self.view.entities.get((-4252,74,2231)), 'Retained chest missing'
        return dict(person_box=[.6,1.8], connected_ground_cells=len(seen),
                    connected_gallery_cells=len(deck),roof_shared_edges=seams,
                    work_approaches=len(self.targets), main_routes='2 parallel lanes at each nave side',
                    stair_steps=10, retained_cells=len(self.retained),
                    limitations='Static geometry only; game collision, stepping and visual acceptance remain manual.')

    def build(self):
        self.shell()
        self.yard()
        self.furnish()
        self.debris()
        self.validation=self.validate_depot()
        return self


def run(apply=False, finish_shelter=False, finish_rims=False):
    assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
    assert not (finish_shelter and finish_rims)
    with locked(WORLD):
        source=WORLD/'region/r.-9.4.mca'
        expected=SHELTER_FINISHED_SHA if finish_rims else FIRST_PASS_SHA if finish_shelter else SURVEY_SHA
        if digest(source)!=expected:
            raise RuntimeError('Surveyed region has changed or this rebuild is already applied; resurvey before editing.')
        before=manifest(WORLD)
        view=WorldView(WORLD)
        if finish_rims:
            plan=Depot(view)
            plan.fill(-4310,-4310,74,100,2209,2249,'air')
            plan.fill(-4237,-4237,73,100,2209,2219,'air')
            plan.fill(-4237,-4237,73,100,2239,2249,'air')
            assert Counter(get(view.block(p),'Name') for p in plan.edits)=={
                'minecraft:nether_bricks':25,'minecraft:nether_brick_slab':26,
                'minecraft:nether_brick_fence':45}, 'Unexpected old cornice remnants'
            plan.validation=dict(old_detached_cornices_removed=True,exact_shelter_finished_sha256=expected)
        elif finish_shelter:
            # The first applied pass stopped two columns short of the surveyed
            # old canopy. Remove only that remainder; the main build above now
            # includes the correct full clearance for future original replays.
            plan=Depot(view)
            plan.fill(-4264,-4263,73,85,2258,2270,'air')
            plan.fill(-4264,-4263,72,72,2258,2270,'smooth_stone')
            assert all(plan.name((x,y,z)) in AIR for x in (-4264,-4263)
                       for y in range(73,86) for z in range(2258,2271))
            plan.validation=dict(old_canopy_remainder_removed=True, service_strip_width=2,
                                 exact_first_pass_sha256=FIRST_PASS_SHA)
        else:
            plan=Depot(view).build()
        for root in view.roots.values():
            assert read_nbt(write_nbt('',root))[1]==root, 'NBT round-trip failed'
        BACKUPS.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='depot-stage-',dir=BACKUPS) as tmp:
            directory=Path(tmp)
            paths,chunks=stage_plan(plan,directory)
            halo=add_light_halo(plan,directory,paths,chunks)
            original={p:digest(Path(p)) for p in paths}
            staged={p:digest(directory/Path(p).name) for p in paths}
            report=dict(world=str(WORLD),location=[-4273,73,2229],edit_bounds=BOUNDS,
                        block_cells=len(plan.edits),block_chunks=len(chunks),light_only_chunks=len(halo),
                        regions=sorted(paths),zcraft_props=len(plan.cards),
                        props_by_room=dict(Counter(c['room'] for c in plan.cards)),
                        framed_roof_cells=len(plan.roof_cards),validation=plan.validation,
                        applied=False,game_tested=False,template_updated=False,
                        phase='outer-cornice-finish' if finish_rims else 'shelter-boundary-finish' if finish_shelter else 'full-rebuild')
            assert manifest(WORLD)==before, 'World changed during planning'
            print('DRY_RUN_VERIFIED',json.dumps(report,ensure_ascii=True),flush=True)
            if not apply:return report
            backup=BACKUPS/(datetime.now().strftime('svalka-depot-%Y%m%d-%H%M%S'))
            backup.mkdir()
            (backup/'region').mkdir()
            for p in paths:
                assert digest(Path(p))==hashlib.sha256(view.regions[Path(p)]).hexdigest()
                shutil.copy2(p,backup/'region'/Path(p).name)
                assert digest(backup/'region'/Path(p).name)==original[p]
            journal=[dict(pos=p,before=view.block(p),after=b,before_entity=view.entities.get(p),
                          after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            (backup/'furniture-plan.json').write_text(json.dumps(dict(items=plan.cards,
                geometry=plan.geometry_cards,work_approaches=plan.targets,roof=plan.roof_cards),
                ensure_ascii=False,indent=2),encoding='utf-8')
            report.update(backup=str(backup),original_sha256=original,staged_sha256=staged,
                          world_files_before=before)
            report_path=backup/'report.json'
            report_path.write_text(json.dumps(report,indent=2),encoding='utf-8')
            replaced=[]
            try:
                assert manifest(WORLD)==before
                for p in sorted(paths):
                    atomic_copy(directory/Path(p).name,Path(p));replaced.append(p)
                assert all(digest(Path(p))==sha for p,sha in staged.items())
                live=WorldView(WORLD)
                for p,b in plan.edits.items():
                    assert live.block(p)==b, ('Live block differs',p)
                    assert live.entities.get(p)==plan.bes.get(p), ('Live entity differs',p)
                for p in plan.retained:
                    assert live.block(p)==view.block(p) and live.entities.get(p)==view.entities.get(p)
                expected=dict(before)
                expected.update({str(Path(p).relative_to(WORLD)).replace('\\','/'):sha for p,sha in staged.items()})
                assert manifest(WORLD)==expected, 'Unexpected world file changed'
                report.update(applied=True,final_sha256=staged,
                              unchanged_world_files_verified=len(before)-len(paths))
                report_path.write_text(json.dumps(report,indent=2),encoding='utf-8')
            except BaseException:
                for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD)==before, 'Rollback verification failed'
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in report.items() if k!='world_files_before'}),flush=True)
            return report


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    parser.add_argument('--finish-shelter',action='store_true',help='Exact guarded cleanup of the first applied pass only')
    parser.add_argument('--finish-rims',action='store_true',help='Exact guarded removal of detached old end cornices')
    args=parser.parse_args()
    run(args.apply,args.finish_shelter,args.finish_rims)
