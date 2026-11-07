"""Refit the X-18 complex in the Dark Valley as the mercenary base, offline.

Dry-run by default; ``--apply`` publishes a locked, staged, backed-up
transaction. Only ``saves/projecty-world`` is editable. Existing factory
masonry, red roof, laboratory hatch, underworld rooms and historical decor are
retained. No FramedBlocks are added. The protected character snapshot, zones,
entities and Java code are never edited here.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import math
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
from svalka_smooth_transaction import atomic_copy, locked, manifest

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
# Exact survey/documentation envelope. The protected snapshot and every file
# outside the staged regions must stay byte-identical.
BOUNDS = (-3195, -3135, 74, 82, 2410, 2466)
SURVEY_SHA = '5fc8aed3934d96152e4bdeeb40df00bf47419aba8065e7cc3dc2e25d18d2d1a9'
ARRIVAL = (-3182.5, 74.0, 2438.5, -90.0)
# Deliberately untouched: the X-18 hatch memorial and its below-grade void.
HATCH_EXCLUSION = (-3178, -3170, 2444, 2454)
STATIONS = [
    dict(id='merc_commander', name='Коршун', role='commander', suit='sc2019_25105', x=-3162.5, y=74, z=2446.0, yaw=-90),
    dict(id='merc_deputy', name='Сокол', role='deputy', suit='sc2019_25106', x=-3153.5, y=74, z=2420.5, yaw=90),
    dict(id='merc_radio', name='Эфир', role='radio', suit='sc2019_25104', x=-3166.0, y=74, z=2447.0, yaw=90),
    dict(id='merc_medic', name='Пластырь', role='medic', suit='sc2019_25104', x=-3148.0, y=74, z=2452.5, yaw=90),
    dict(id='merc_technician', name='Штифт', role='technician', suit='sc2019_25107', x=-3165.0, y=74, z=2457.5, yaw=180),
    dict(id='merc_quartermaster', name='Барс', role='quartermaster', suit='sc2019_25103', x=-3150.5, y=74, z=2446.0, yaw=0),
    dict(id='merc_armorer', name='Кузнец', role='armorer', suit='sc2019_25106', x=-3161.5, y=74, z=2422.0, yaw=-90),
    dict(id='merc_barrack_1', name='Беркут', role='resident', suit='sc2019_25100', x=-3157.5, y=74, z=2417.0, yaw=180),
    dict(id='merc_barrack_2', name='Сосна', role='resident', suit='sc2019_25101', x=-3155.5, y=74, z=2417.0, yaw=180),
    dict(id='merc_barrack_3', name='Тайга', role='resident', suit='sc2019_25102', x=-3153.5, y=74, z=2417.0, yaw=180),
    dict(id='merc_cook', name='Кашевар', role='resident', suit='sc2019_25100', x=-3149.5, y=74, z=2419.5, yaw=-90),
    dict(id='merc_gate_guard', name='Рубеж', role='guard', suit='sc2019_25103', x=-3184.5, y=74, z=2437.0, yaw=90),
    dict(id='merc_yard_guard', name='Ворон', role='guard', suit='sc2019_25100', x=-3155.5, y=74, z=2436.5, yaw=0),
    dict(id='merc_hatch_guard', name='Штык', role='guard', suit='sc2019_25137', x=-3178.5, y=74, z=2444.5, yaw=-90),
    dict(id='merc_patrol', name='Дозор', role='guard', suit='sc2019_25102', x=-3160.5, y=74, z=2439.5, yaw=90),
    dict(id='merc_scout', name='Ласка', role='scout', suit='sc2019_25134', x=-3186.5, y=74, z=2442.5, yaw=0),
]
ROLES = {'commander', 'deputy', 'medic', 'technician', 'quartermaster',
         'armorer', 'radio', 'guard', 'resident', 'scout'}
SUITS = {'sc2019_25105', 'sc2019_25106', 'sc2019_25107', 'sc2019_25104',
         'sc2019_25103', 'sc2019_25100', 'sc2019_25101', 'sc2019_25102',
         'sc2019_25137', 'sc2019_25134'}


def check_catalog():
    """Keep the authored catalog and the validated station table in lockstep."""
    catalog = json.loads(Path(__file__).with_name('mercenary_hub_catalog.json')
                         .read_text(encoding='utf8'))
    assert catalog['id'] == 'mercnet' and catalog['faction'] == 2
    bounds = catalog['bounds']
    assert (bounds['minX'], bounds['minY'], bounds['minZ'],
            bounds['maxX'], bounds['maxY'], bounds['maxZ']) == (-3215, 72, 2395, -3105, 101, 2475)
    arrival = catalog['arrival']
    assert (arrival['x'], arrival['y'], arrival['z'], arrival['yaw']) == ARRIVAL
    assert 14 <= len(STATIONS) <= 18
    assert len({s['id'] for s in STATIONS}) == len(STATIONS)
    assert len({s['name'] for s in STATIONS}) == len(STATIONS)
    assert all(s['id'].startswith('merc_') and s['role'] in ROLES and s['suit'] in SUITS
               for s in STATIONS)
    assert len({s['suit'] for s in STATIONS}) >= 8
    assert max(Counter(s['suit'] for s in STATIONS).values()) <= 3
    by_id = {s['id']: s for s in STATIONS}
    assert len(catalog['stations']) == len(STATIONS)
    for station in catalog['stations']:
        expected = by_id[station['id']]
        pos = station['position']
        assert (station['name'], station['role'], station['suit'],
                pos['x'], pos['y'], pos['z'], pos['yaw']) == (
                    expected['name'], expected['role'], expected['suit'],
                    expected['x'], expected['y'], expected['z'], expected['yaw']), station['id']
        assert bounds['minX'] <= pos['x'] <= bounds['maxX']
        assert bounds['minY'] <= pos['y'] <= bounds['maxY']
        assert bounds['minZ'] <= pos['z'] <= bounds['maxZ']


def fingerprint(view):
    h = hashlib.sha256()
    a, b, c, d, e, f = BOUNDS
    for x in range(a, b + 1):
        for y in range(c, d + 1):
            for z in range(e, f + 1):
                h.update(json.dumps([(x, y, z), view.block((x, y, z)),
                                     view.entities.get((x, y, z))],
                                    sort_keys=True, separators=(',', ':')).encode())
    return h.hexdigest()


class X18Mercenary(Checkpoint):
    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS

    def put(self, pos, block, entity=None):
        x, y, z = pos
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('outside X-18 envelope', pos)
        assert not (HATCH_EXCLUSION[0] <= x <= HATCH_EXCLUSION[1]
                    and HATCH_EXCLUSION[2] <= z <= HATCH_EXCLUSION[3]), ('hatch exclusion', pos)
        assert get(self.view.block(pos), 'Name') in AIR, ('non-empty cell', pos, get(self.view.block(pos), 'Name'))
        assert pos not in self.view.entities, ('existing block entity', pos)
        assert pos not in self.edits, ('double write', pos)
        self.edits[pos] = copy.deepcopy(block)
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = copy.deepcopy(entity)
        self.parts[self.part] += 1

    def prop(self, name, x, y, z, facing='south', role='', tabletop=False):
        self.decor(name, (x, y, z), facing, tabletop=tabletop,
                   group=self.part + ': ' + role)

    def litter(self, entries):
        for name, x, y, z in entries:
            self.prop(name, x, y, z,
                      role='localized trace of everyday use; kept off the service aisle')

    def torch(self, x, y, z):
        """Floor torch: needs a solid support below and an empty cell."""
        assert get(self.view.block((x, y, z)), 'Name') in AIR, ('torch cell occupied', (x, y, z))
        below = self.view.block((x, y - 1, z))
        name = get(below, 'Name')
        solid_slab = (name.endswith('_slab')
                      and get(get(below, 'Properties', {}), 'type') == 'double')
        assert name not in AIR and (solid_slab or not (
            name.endswith('_slab') or name.endswith('_stairs'))), (
            'torch unsupported', (x, y, z), name)
        self.put((x, y, z), state('torch'))

    def wall_torch(self, x, y, z, facing):
        """Wall torch: the block opposite its facing direction must be solid."""
        opposite = {'north': (0, 0, 1), 'south': (0, 0, -1),
                    'east': (-1, 0, 0), 'west': (1, 0, 0)}[facing]
        support = (x + opposite[0], y + opposite[1], z + opposite[2])
        n = get(self.view.block(support), 'Name')
        assert n not in AIR and not n.endswith('_pane') and not n.endswith('_stairs'), (
            'wall torch unsupported', (x, y, z), facing, support, n)
        assert get(self.view.block((x, y, z)), 'Name') in AIR, ('wall torch cell occupied', (x, y, z))
        self.put((x, y, z), state('wall_torch', facing=facing))

    def standing_sign(self, pos, rotation, lines):
        assert get(self.view.block(pos), 'Name') in AIR, ('standing sign occupied', pos)
        assert get(self.view.block((pos[0], pos[1] - 1, pos[2])), 'Name') not in AIR
        self.put(pos, state('oak_sign', rotation=str(rotation), waterlogged='false'), {
            'id': (8, 'minecraft:sign'), 'x': (3, pos[0]), 'y': (3, pos[1]), 'z': (3, pos[2]),
            'is_waxed': (1, 1),
            'front_text': (10, {'messages': (9, (8, [json.dumps({'text': s}, ensure_ascii=False) for s in lines])),
                               'color': (8, 'black'), 'has_glowing_text': (1, 0)}),
            'back_text': (10, {'messages': (9, (8, ['{"text":""}'] * 4)),
                              'color': (8, 'black'), 'has_glowing_text': (1, 0)})})

    def build(self):
        a, b, c, d, e, f = BOUNDS
        self.original = {(x, y, z): copy.deepcopy(self.view.block((x, y, z)))
                         for x in range(a, b + 1) for y in range(c, d + 1)
                         for z in range(e, f + 1)}
        demo = [[p, s, self.view.entities.get(p)] for p, s in self.original.items()]
        actual = fingerprint(self.view)
        if SURVEY_SHA != 'PENDING':
            assert actual == SURVEY_SHA, ('X-18 changed since survey or already fitted', actual)
        self.survey = actual

        # The existing block entities (FramedBlocks roof details, signs, chest)
        # are outside every write and are asserted below.
        self.existing_bes = {p: copy.deepcopy(be) for p, be in self.view.entities.items()
                             if a <= p[0] <= b and c <= p[1] <= d and e <= p[2] <= f}
        self.part = 'approach yard and checkpoint'

        # West checkpoint uses the existing two-high stone counter; the guard
        # stands on its courtyard side, facing the approach.
        self.prop('sfz_wenjian_33', -3186, 76, 2438, role='duty log on the existing checkpoint counter')
        self.prop('sfz_gongjuxiang', -3185, 74, 2440, role='guard kit beside the checkpoint')
        self.torch(-3185, 74, 2436)
        self.litter([('sfz_laji_4', -3187, 74, 2441),
                     ('sfz_shuipinglaji', -3185, 74, 2442),
                     ('sfz_sanluodebaozhi', -3182, 74, 2441)])

        self.part = 'courtyard: receiving yard and hatch approach'
        self.prop('sfz_cangkuxiangzi', -3167, 74, 2432, 'east',
                  role='incoming supplies by the hall south wall; central lane clear')
        self.prop('sfz_zhixiang', -3164, 74, 2432, role='sealed ration box beside the receiving stack')
        self.prop('sfz_zhixiangdui', -3161, 74, 2432, role='opened delivery at the hall entrance edge')
        self.prop('sfz_lajitong', -3143, 74, 2438, role='yard waste point east of the door')
        self.litter([('sfz_laji_4', -3142, 74, 2439),
                     ('sfz_shuipinglaji', -3163, 74, 2439),
                     ('sfz_dishangguantou_1', -3166, 74, 2437),
                     ('sfz_dishangsanluodemuban', -3179, 74, 2439)])

        # Main hall bay A (x -3162..-3160): secure armory.
        self.part = 'main hall west bay: secure armory'
        self.prop('sfz_qiangguizi', -3160, 74, 2416, 'west',
                  role='weapon locker back to east wall; west service face')
        self.prop('sfz_qiangguizi', -3160, 74, 2420, 'west',
                  role='second weapon locker; west service face')
        self.prop('sfz_qiangguizi', -3160, 74, 2424, 'west',
                  role='third weapon locker; west service face')
        self.prop('sfz_yaojiazi', -3160, 74, 2427, 'west',
                  role='ammunition rack at the south end; west service face')
        self.prop('sfz_wuqimuxiang', -3161, 74, 2414, 'north',
                  role='ready weapons case beneath the north window')
        self.litter([('sfz_laji_5', -3161, 74, 2427),
                     ('sfz_shuipinglaji', -3161, 74, 2418),
                     ('sfz_dishangguantou_1', -3162, 74, 2421)])

        # Main hall bay B: squad barracks around the existing emerald counters.
        self.part = 'main hall centre bay: squad barracks'
        for x in (-3158, -3156, -3154):
            self.prop('sfz_tiejiachuang', x, 74, 2414, 'north',
                      role='issued bunk against the north wall; foot access from south')
        self.prop('sfz_wenjian_34', -3156, 76, 2419, 'north',
                  role='squad map on the existing emerald table')
        self.prop('sfz_wenjian_33', -3155, 76, 2420, 'north',
                  role='duty roster on the existing emerald table')
        self.prop('sfz_dengzi', -3157, 74, 2419, 'east',
                  role='seat at the squad table; east side clear')
        self.prop('sfz_gongjuxiang', -3157, 74, 2425,
                  role='cleaning kit in front of the south counter; aisle east of it')
        self.prop('sfz_zhixiang', -3156, 74, 2428, role='stored kit beside the south counter')
        self.litter([('sfz_laji', -3158, 74, 2429),
                     ('sfz_shuipinglaji', -3153, 74, 2424),
                     ('sfz_sanluodebaozhi', -3154, 74, 2427)])

        # Main hall bay C: field canteen around the existing red stove.
        self.part = 'main hall east bay: field canteen and rest'
        self.prop('sfz_bingxiang', -3151, 74, 2414, 'south',
                  role='ration cooler at the north window; south door clear')
        self.prop('sfz_zmzhuozi', -3149, 74, 2422, 'east',
                  role='canteen table; west and east benches')
        for z in (2421, 2423):
            self.prop('sfz_dengzi', -3150, 74, z, 'east',
                      role='bench seat facing the canteen table')
        self.prop('sfz_dengzi', -3148, 74, 2422, 'west',
                  role='third seat at the canteen table')
        self.prop('sfz_cangkuxiangzi', -3151, 74, 2426, 'east',
                  role='dry ration stack along the bay edge; aisle east of it')
        self.prop('sfz_zhixiang', -3151, 74, 2429, role='opened ration box at the bay end')
        self.litter([('sfz_dishangguantou_1', -3148, 74, 2424),
                     ('sfz_shuipinglaji', -3147, 74, 2423),
                     ('sfz_sanluodebaozhi', -3149, 74, 2427),
                     ('sfz_laji_4', -3147, 74, 2428)])

        # Brick hall north: command post.
        self.part = 'brick hall north: command post'
        self.prop('dian_nao_zhuo', -3161, 74, 2446, 'west',
                  role='commander desk against the east wall; approach from west')
        self.prop('sfz_huojia', -3169, 74, 2442, 'east',
                  role='operations files and maps on the west wall; east-facing front')
        self.prop('sfz_baoxiangui', -3169, 74, 2443, 'east',
                  role='base strongbox beside the files')
        self.block(-3169, 74, 2447, 'smooth_stone')
        self.block(-3168, 74, 2447, 'smooth_stone')
        self.prop('sfz_laoshishouyinji', -3168, 75, 2447, 'east',
                  role='long-range set on the solid radio counter')
        self.prop('sfz_zmzhuozi', -3165, 74, 2449, 'east',
                  role='briefing and map table; both long sides usable')
        self.prop('sfz_huojia', -3169, 74, 2451, 'east',
                  role='signal spares and maps on the west wall')
        self.litter([('sfz_wenjian_33', -3163, 74, 2448),
                     ('sfz_shuipinglaji', -3160, 74, 2444),
                     ('sfz_sanluodebaozhi', -3166, 74, 2451)])

        # Brick hall south: workshop and secondary arms bench.
        self.part = 'brick hall south: workshop'
        self.prop('sfz_zhuozi', -3165, 74, 2456, 'south',
                  role='repair bench west of the existing low arms cage; north-facing working edge')
        self.prop('sfz_gongjuxiang', -3165, 74, 2455, role='tools at the bench end')
        self.prop('sfz_qiangjiazi', -3168, 74, 2460, 'north',
                  role='long weapon rack along the south wall; north-facing front')
        self.prop('sfz_wuqimuxiang', -3165, 74, 2459, 'north',
                  role='bench stock case beside the south wall')
        self.prop('sfz_daxinggongjuxiang', -3167, 74, 2454, 'north',
                  role='heavy tool chest by the west wall')
        self.prop('sfz_youtong', -3169, 74, 2459, role='closed oil drum in the south-west corner')
        self.litter([('sfz_laji_5', -3166, 74, 2458),
                     ('sfz_shuipinglaji', -3164, 74, 2453),
                     ('sfz_dishangsanluodemuban', -3168, 74, 2457)])

        # South quartz hall: infirmary (south) and stores (north).
        self.part = 'south quartz hall: infirmary'
        self.prop('sfz_zhuozi', -3150, 74, 2452, 'east',
                  role='treatment bench; medic works from the west side')
        self.prop('sfz_yiliaoxiangzi', -3150, 74, 2454, role='sealed medical case at the bench end')
        self.prop('sfz_taidengai', -3149, 74, 2451, role='task light beside the treatment bench')
        self.prop('sfz_huojia', -3148, 74, 2450, 'west',
                  role='medical stores on the east wall; west-facing front')
        for z in (2456, 2459):
            self.prop('sfz_tiejiachuang', -3148, 74, z, 'north',
                      role='patient cot along the east wall; west approach')
        self.prop('sfz_sanluoyaopin', -3147, 74, 2453, role='spilled dressing pack beside the cot row')
        self.litter([('sfz_laji_4', -3158, 74, 2461),
                     ('sfz_shuipinglaji', -3149, 74, 2458),
                     ('sfz_wenjian_33', -3152, 74, 2460)])

        self.part = 'south quartz hall: quartermaster stores'
        for z in (2443, 2445, 2447):
            self.prop('sfz_huojia', -3158, 74, z, 'east',
                      role='supply shelf on the west wall; east-facing front')
        self.prop('sfz_zhuozi', -3151, 74, 2448, 'south',
                  role='issue counter across the store aisle')
        self.prop('sfz_cangkuxiangzi', -3154, 74, 2443, 'east',
                  role='sealed stock row behind the counter')
        self.prop('sfz_zhixiang', -3148, 74, 2447, role='opened delivery at the store return')
        self.prop('sfz_zhixiang', -3148, 74, 2444, role='ready kit at the east wall')
        self.prop('sfz_wenjian_33', -3154, 74, 2448, role='issue ledger on the counter')
        self.litter([('sfz_laji', -3157, 74, 2449),
                     ('sfz_shuipinglaji', -3153, 74, 2442),
                     ('sfz_sanluodebaozhi', -3149, 74, 2446)])

        # Lights: wall torches on real masonry/quartz faces and floor torches
        # at the open hall corners (no collision, safe headroom).
        self.part = 'lighting and signs'
        for x, z, facing in [(-3169, 2444, 'east'), (-3169, 2456, 'east'),
                             (-3160, 2444, 'west'), (-3160, 2456, 'west'),
                             (-3158, 2445, 'east'), (-3158, 2455, 'east'),
                             (-3147, 2450, 'west'), (-3147, 2452, 'west'),
                             (-3147, 2456, 'west')]:
            self.wall_torch(x, 76, z, facing)
        for x, z in [(-3166, 2431)]:
            self.wall_torch(x, 76, z, 'south')
        for x, z in [(-3165, 2414), (-3150, 2414), (-3165, 2429), (-3148, 2429)]:
            self.torch(x, 74, z)

        self.sign((-3155, 76, 2431), 'south', ['БАЗА «КОРШУН»', 'Х-18 · НАЁМНИКИ'])
        self.standing_sign((-3187, 74, 2436), 12, ['Х-18', 'ПОСТ ОХРАНЫ'])
        self.sign((-3169, 76, 2443), 'east', ['ШТАБ', 'КОМАНДИР'])
        self.sign((-3169, 76, 2452), 'east', ['МАСТЕРСКАЯ', 'ОРУЖЕЙНАЯ'])
        self.sign((-3156, 76, 2464), 'south', ['МЕДПУНКТ', 'СКЛАД'])

        # Remove no-op writes and verify the protected hatch cells untouched.
        self.edits = {p: s for p, s in self.edits.items()
                      if s != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)}
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        assert not any(HATCH_EXCLUSION[0] <= p[0] <= HATCH_EXCLUSION[1]
                       and HATCH_EXCLUSION[2] <= p[2] <= HATCH_EXCLUSION[3]
                       for p in self.edits), 'hatch exclusion violated'
        self.validate()
        return self

    def clear(self, x, z, y=74):
        if self.view.block((x, y - 1, z)) is None:
            return False
        floor = get(self.current((x, y - 1, z)), 'Name')
        if floor in AIR:
            return False
        # A closed iron door is a normal player-openable door, not a wall.
        def passable(q):
            n = get(self.current(q), 'Name')
            return n in AIR or n == 'minecraft:iron_door'
        if not (passable((x, y, z)) and passable((x, y + 1, z))):
            return False
        body = (x + .1, y, z + .1, x + .9, y + 1.9, z + .9)
        return not any(intersects(body, b) for b, _, _ in self.boxes)

    def validate(self):
        seed = (math.floor(ARRIVAL[0]), math.floor(ARRIVAL[2]))
        assert self.clear(*seed), ('arrival obstructed', seed)
        seen = {seed}
        todo = deque([seed])
        while todo:
            x, z = todo.popleft()
            for q in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
                if (-3194 <= q[0] <= -3136 and 2411 <= q[1] <= 2465
                        and q not in seen and self.clear(*q)):
                    seen.add(q)
                    todo.append(q)
        for station in STATIONS:
            x, z = math.floor(station['x']), math.floor(station['z'])
            assert self.clear(x, z, station['y']), ('NPC station obstructed', station)
            assert (x, z) in seen, ('NPC station unreachable', station['id'], (x, z))
        # All existing block entities are preserved exactly.
        for p, be in self.existing_bes.items():
            assert p not in self.edits, ('existing block entity edited', p)
            assert self.view.entities.get(p) == be
        # Every visual model element is clear of existing masonry.
        for anchor in self.anchors:
            for box in self.visual_boxes(anchor['id'], anchor['pos'], anchor['facing']):
                for q in itertools.product(*(range(math.floor(box[i] + 1e-5),
                                                   math.ceil(box[i + 3] - 1e-5)) for i in range(3))):
                    if q[1] < anchor['pos'][1]:
                        continue
                    n = get(self.current(q), 'Name')
                    assert n in AIR or n.startswith('zcraft_decorations:'), (
                        'final model/structure overlap', anchor['id'], q, n)
        self.route_count = len(seen)
        self.route_targets = len(STATIONS)


def run(apply=False, survey_only=False):
    assert WORLD.name == 'projecty-world' and WORLD.parent.name == 'saves'
    check_catalog()
    with locked(WORLD):
        view = WorldView(WORLD)
        if survey_only:
            print('SURVEY_SHA', fingerprint(view), flush=True)
            view.roots.clear()
            return
        plan = X18Mercenary(view)
        try:
            plan.build()
            for root in view.roots.values():
                assert read_nbt(write_nbt('', root))[1] == root, 'Lossless NBT round-trip failed'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='x18-merc-stage-', dir=BACKUPS) as tmp:
                stage = Path(tmp)
                paths, chunks = stage_plan(plan, stage)
                halo = add_light_halo(plan, stage, paths, chunks)
                summary = dict(
                    world=str(WORLD), bounds=BOUNDS, arrival=ARRIVAL,
                    cells=len(plan.edits), decor=len(plan.anchors),
                    litter=sum(1 for a in plan.anchors if 'trace of everyday use' in a.get('group', '')),
                    block_entities=len(plan.bes), preserved_existing_block_entities=len(plan.existing_bes),
                    stations=len(STATIONS), parts=dict(plan.parts), route_cells=plan.route_count,
                    route_targets=plan.route_targets, geometry_chunks=len(chunks),
                    light_only_chunks=len(halo), regions=sorted(paths),
                    survey_sha256=plan.survey, applied=False, game_tested=False,
                    template_updated=False,
                    validation='Exact empty cells, installed ZCraft model/collision cache, '
                               'supports, no visual overlap, 0.8x1.9 BFS from arrival to all '
                               'stations through openable iron doors, NBT round-trip, staged regions, '
                               'unchanged protected snapshot and unchanged out-of-plan world files.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return summary
                before = manifest(WORLD)
                template = manifest(INSTANCE / 'projecty/projecty-world')
                backup = BACKUPS / ('x18-merc-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup / 'region').mkdir(parents=True)
                original = {p: hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
                final = {p: digest(stage / Path(p).name) for p in paths}
                for p in sorted(paths):
                    assert digest(Path(p)) == original[p], ('source changed', p)
                    shutil.copy2(p, backup / 'region' / Path(p).name)
                    assert digest(backup / 'region' / Path(p).name) == original[p]
                journal = [dict(pos=p, before=view.block(p), after=s,
                                before_entity=view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, s in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup), original_sha256=original, final_sha256=final,
                               anchors=plan.anchors, world_files_before=before,
                               template_files_before=template)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
                replaced = []
                try:
                    assert manifest(WORLD) == before, 'world changed before publication'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template
                    for p in sorted(paths):
                        atomic_copy(stage / Path(p).name, Path(p))
                        replaced.append(p)
                    live = WorldView(WORLD)
                    for p, s in plan.edits.items():
                        assert live.block(p) == s, ('live block mismatch', p)
                        assert live.entities.get(p) == plan.bes.get(p), ('live block entity mismatch', p)
                    expected = dict(before)
                    expected.update({Path(p).relative_to(WORLD).as_posix(): sha for p, sha in final.items()})
                    assert manifest(WORLD) == expected, 'unexpected world file changed'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template, 'template changed'
                    summary.update(applied=True, template_unchanged=True,
                                   unchanged_world_files_verified=len(before) - len(paths))
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):
                        atomic_copy(backup / 'region' / Path(p).name, Path(p))
                    assert manifest(WORLD) == before, 'rollback mismatch'
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(
                    {k: v for k, v in summary.items()
                     if k not in ('anchors', 'world_files_before', 'template_files_before')},
                    ensure_ascii=False), flush=True)
                return summary
        finally:
            plan.jar.close()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--survey', action='store_true', help='print the exact survey SHA and exit')
    args = parser.parse_args()
    run(args.apply, args.survey)
