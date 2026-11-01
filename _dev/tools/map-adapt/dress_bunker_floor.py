"""Dress the interior floors of the «Гранит» military bunker with litter and props.

Offline only, dry-run unless --apply. Keeps rooms, furniture, loot containers,
routes and architecture; adds floor-level ZCraft litter with its cached
collision proxies. Never starts the game and never changes gameplay.

Story the layout follows (see `MILITARY_BUNKER.md`): the column was due out at
04:30, the reserve diesel was shut down overheating at 03:12, the radio set went
dead at 03:17. The shift rose in a hurry, the fitters worked the engine, the
signalmen pulled paperwork out of the desks and the stores were loaded by hand.
The floor keeps what the people left behind, in the places where they left it.
"""
from __future__ import annotations
import argparse
import json
import math
from collections import Counter, deque

from rework_military_bunker import BACKUPS, ROOMS, WORLD, Bunker
from add_bunker_loot import run
from dress_agroprom import AIR, HORIZONTAL, state, unpacked_position
from dress_nii_offices import intersects
from nbtlib import get

PREVIOUS = BACKUPS / 'smooth-bunker-urals-20261016T050302Z/report.json'
PREFIX = 'smooth-bunker-litter-'
EPS = 1e-5
STEP = .5                       # lower than this a prop is walked over, not around
PAINTED = {'minecraft:yellow_concrete', 'minecraft:polished_blackstone'}
FLAT_SUPPORT = {'minecraft:smooth_stone', 'minecraft:iron_block'}
CORRIDOR = (-5479, -5469, 2080, 2113)
# Door swings, loading lanes and the ramp approach stay clear of new props.
DOORS = [
    (-5482, -5478, 2087, 2091),   # shift-room door and its corridor landing
    (-5467, -5467, 2098, 2105),   # garage doorway
    (-5467, -5465, 2108, 2112),   # radio doorway
    (-5461, -5457, 2079, 2083),   # garage <-> generator doorway
    (-5477, -5469, 2111, 2113),   # stair landing before the ramp
]
FACINGS = ('north', 'south', 'east', 'west')


class FloorPlan(Bunker):
    def __init__(self, view):
        super().__init__(view)
        previous = json.loads(PREVIOUS.read_text(encoding='utf-8'))
        self.rooms = previous['rooms']
        self.trucks = previous['trucks']
        self.targets = [(r['target'], tuple(r['points'][-1])) for r in previous['routes']]
        self.features = Counter()
        self.groups = Counter()
        self.receipt_cards = {tuple(c['pos']): c for c in previous['furniture_cards']}
        self.missing_cards = []
        self.skips = []
        self._load_furniture()

    def name(self, p):
        # Painted bay floors are walkable supports too, but `decor` only accepts
        # full cubes. Both materials are the only extra non-air floor states.
        n = get(self.current(p), 'Name')
        return 'minecraft:smooth_stone' if n in PAINTED else n

    # ---------------------------------------------------------------- survey
    def _load_furniture(self):
        seen = set()
        for z in range(2068, 2120):
            for x in range(-5496, -5446):
                for y in range(66, 72):
                    block = self.view.block((x, y, z))
                    name = get(block, 'Name')
                    if not name.startswith('zcraft_decorations:') or name.endswith(':collision_proxy'):
                        continue
                    decor = name.split(':')[1]
                    props = get(block, 'Properties')
                    facing = str(get(props, 'facing', 'north')) if props else 'north'
                    card = self.receipt_cards.get((x, y, z))
                    if card is None or card.get('id') != decor:
                        card = dict(id=decor, pos=[x, y, z], facing=facing, role='Existing furniture',
                                    group='existing furniture', use=None, wall=None, tabletop=False,
                                    source='Live world scan')
                    self.cards.append(card)
                    seen.add((x, y, z))
                    self.boxes.extend((b, card['id'], (x, y, z))
                                      for b in self.visual_boxes(decor, (x, y, z), facing))
        self.missing_cards = [c for pos, c in self.receipt_cards.items() if pos not in seen]

    # ------------------------------------------------------------- placement
    def allowed(self, p):
        x, y, z = p
        if not 67 <= y <= 70:
            return False
        room = any(x0 < x < x1 and z0 < z < z1 for x0, x1, z0, z1, _ in ROOMS.values())
        corridor = CORRIDOR[0] <= x <= CORRIDOR[1] and CORRIDOR[2] <= z <= CORRIDOR[3]
        if not (room or corridor):
            return False
        return not any(x0 <= x <= x1 and z0 <= z <= z1 for x0, x1, z0, z1 in DOORS)

    def put(self, p, block, entity=None):
        assert self.allowed(p), ('Outside the authored litter area', p)
        old = self.view.block(p)
        assert get(old, 'Name') in AIR, ('Occupied cell', p, get(old, 'Name'))
        assert p not in self.view.entities, ('Existing BlockEntity', p)
        assert p not in self.edits, ('Overlapping authored cells', p)
        self.edits[p] = block
        if entity:
            self.bes[p] = entity

    def litter(self, name, x, z, facing, *, role, group):
        pos = (x, 67, z)
        reason = None
        for face in (facing,) + tuple(f for f in FACINGS if f != facing):
            snapshot = (dict(self.edits), dict(self.bes), len(self.cards),
                        len(self.anchors), len(self.boxes))
            try:
                if not self.visual_boxes(name, pos, face):
                    self.flat(name, pos, face, role=role, group=group)
                else:
                    self.decor(name, pos, face, role=role, group=group)
                    card = self.cards[-1]
                    card['steppable'] = card['visible_bounds'][4] - pos[1] <= STEP
                self.groups[group] += 1
                return True
            except AssertionError as error:
                reason = str(error.args[0]) if error.args else ''
                self.edits, self.bes = snapshot[0], snapshot[1]
                del self.cards[snapshot[2]:]
                del self.anchors[snapshot[3]:]
                del self.boxes[snapshot[4]:]
        self.features['skipped'] += 1
        self.skips.append({'id': name, 'x': x, 'z': z, 'group': group, 'reason': reason})
        return False
    def flat(self, name, pos, facing, *, role, group):
        """Zero-thickness decals (dropped uniform) render from the anchor only."""
        shape = self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        cells = sorted({unpacked_position(k) for k in shape['shapes']} | {(0, 0, 0)})
        boxes = []
        for key, parts in shape['shapes'].items():
            d = unpacked_position(key)
            q = tuple(pos[i] + d[i] for i in range(3))
            boxes.extend(tuple(part[i] + q[i % 3] for i in range(6)) for part in parts)
        for d in cells:
            q = tuple(pos[i] + d[i] for i in range(3))
            assert self.name(q) in AIR, ('Occupied decal cell', name, q)
        for box in boxes:
            for old, other, op in self.boxes:
                assert not intersects(box, old), ('Decal overlap', name, other, op)
        support = (pos[0], pos[1] - 1, pos[2])
        assert self.name(support) in FLAT_SUPPORT, ('No floor under decal', name, support)
        self.put(pos, state('zcraft_decorations:' + name, facing=facing))
        bounds = [min(b[i] for b in boxes) for i in range(3)] + [max(b[i + 3] for b in boxes) for i in range(3)]
        card = dict(id=name, pos=pos, facing=facing, role=role, group=group, use=None, wall=None,
                    wall_gap=None, support=[support], visible_bounds=bounds, tabletop=False,
                    allowed_model_contact=.008, steppable=True, fingerprint=shape['fingerprint'],
                    collision_cells=cells, source='Flat ZCraft decal: anchor only, no proxy')
        self.cards.append(card)
        self.anchors.append(card)
        self.boxes.extend((b, name, pos) for b in boxes)

    def plant(self, group, items):
        placed = 0
        for name, x, z, facing, role in items:
            if self.litter(name, x, z, facing, role=role, group=group):
                placed += 1
        self.features[group] = placed

    # -------------------------------------------------------------- clusters
    def quarters(self):
        """Shift room: four bunks, personal cases; the men dressed fast and left."""
        self.plant('Дежурка', [
            ('sfz_wenjian_34', -5488, 2083, 'south', 'Папка, выпавшая из рук у коек'),
            ('sfz_wenjian_33', -5485, 2085, 'south', 'Лист бумаги на полу'),
            ('sfz_wenjian_35', -5490, 2094, 'south', 'Обрывок под столом'),
            ('sfz_sanluodebaozhi', -5491, 2092, 'south', 'Бумаги, разлетевшиеся у шкафчиков'),
            ('sfz_dishangguantou_1', -5491, 2086, 'south', 'Пустая банка из сухпайка'),
            ('sfz_dishangguantou_2', -5487, 2084, 'south', 'Банка, сбитая со стола'),
            ('sfz_sanluoyaopin', -5487, 2089, 'south', 'Раздавленный блистер у скамьи'),
            ('sfz_dimiandeyifu', -5484, 2092, 'south', 'Форма, сброшенная при подъёме'),
            ('sfz_lajitong', -5482, 2082, 'south', 'Мусорное ведро у выхода'),
            ('sfz_laji_4', -5482, 2083, 'south', 'Мусор рядом с ведром'),
            ('sfz_lajidai', -5493, 2092, 'south', 'Мешок со сменным мусором у стены'),
            ('sfz_shuipinglaji', -5486, 2083, 'south', 'Раздавленная банка'),
            ('sfz_laji_5', -5494, 2094, 'south', 'Куча под последней койкой'),
            ('sfz_laji_6', -5493, 2083, 'south', 'Хлам за шкафчиками'),
            ('sfz_daoxiadehongdengzi', -5483, 2088, 'south', 'Опрокинутая табуретка на выходе'),
            ('sfz_dishangsanluodemuban', -5486, 2090, 'south', 'Доски от подремонтированной койки'),
        ])

    def power(self):
        """Diesel bay: the reserve unit was stopped hot and worked over by hand."""
        self.plant('Дизельная', [
            ('sfz_dimiandeyifu', -5463, 2071, 'south', 'Промасленная ветошь у генератора'),
            ('sfz_suliaop', -5464, 2069, 'north', 'Ведро под сливом масла'),
            ('sfz_dishangguantou_1', -5458, 2072, 'south', 'Банка на рабочем полу'),
            ('sfz_sanluodeshiwu', -5453, 2071, 'south', 'Просыпанная мелочёвка'),
            ('sfz_sanluoyaopin', -5459, 2073, 'south', 'Блистер у бочек'),
            ('sfz_laji_5', -5457, 2079, 'south', 'Ветошь и мусор у стены'),
            ('sfz_dishangdeqiyoutong', -5464, 2076, 'east', 'Канистра, сбитая со стола'),
            ('sfz_tieban', -5453, 2072, 'north', 'Стальной лист, оставленный на полу'),
            ('sfz_wenjian_35', -5460, 2078, 'south', 'Лист топливного журнала под столом'),
        ])

    def garage(self):
        """Vehicle bay: the column was loaded by hand and one truck repaired in place."""
        self.plant('Гараж', [
            ('sfz_luntai_2', -5464, 2084, 'north', 'Запасное колесо у носа машины'),
            ('sfz_luntai_2', -5453, 2097, 'north', 'Колесо, откаченное при ремонте'),
            ('sfz_mubandui', -5462, 2100, 'south', 'Раскатанные доски настила'),
            ('sfz_suliaop', -5449, 2102, 'north', 'Ведро у верстака'),
            ('sfz_dimiandeyifu', -5465, 2098, 'south', 'Спецовка, брошенная после ремонта'),
            ('sfz_wenjian_34', -5450, 2104, 'south', 'Погрузочная ведомость на полу'),
            ('sfz_sanluodebaozhi', -5465, 2096, 'south', 'Бумаги, сдутые с верстака'),
            ('sfz_dishangguantou_1', -5463, 2103, 'south', 'Пустая банка у машины'),
            ('sfz_daoxiadehongdengzi', -5459, 2097, 'south', 'Табуретка, опрокинутая у борта'),
            ('sfz_laji_5', -5465, 2102, 'south', 'Сметённый мусор у стены'),
            ('sfz_dishangsanluodemuban', -5461, 2096, 'south', 'Обрезки от ремонта ящика'),
            ('sfz_dian_cang_ban', -5453, 2099, 'south', 'Пустой поддон в проезде'),
            ('sfz_tieban', -5465, 2105, 'north', 'Лист у ворот'),
            ('sfz_zawudui', -5452, 2104, 'south', 'Куча хлама у верстака'),
            ('sfz_wenjian_33', -5462, 2104, 'south', 'Лист на полу бокса'),
            ('sfz_fanshuibu', -5466, 2083, 'east', 'Брезент, сдёрнутый с груза'),
        ])

    def radio(self):
        """Signals post: the set went dead, the desk was swept clean in a hurry."""
        self.plant('Радиорубка', [
            ('zhi_zhang', -5458, 2112, 'south', 'Бумажный разлёт под пультом'),
            ('sfz_sanluodebaozhi', -5461, 2116, 'south', 'Листы, слетевшие со стола'),
            ('sfz_wenjian_33', -5455, 2110, 'south', 'Лист у карты'),
            ('sfz_wenjian_35', -5454, 2114, 'south', 'Страница, вырванная из журнала'),
            ('sfz_gongwenbao', -5459, 2110, 'south', 'Портфель, оставленный открытым'),
            ('sfz_dishangguantou_1', -5460, 2117, 'south', 'Банка у стула'),
            ('sfz_sanluoyaopin', -5453, 2117, 'south', 'Блистер у архива'),
            ('sfz_laji_4', -5465, 2112, 'south', 'Мусор в углу'),
            ('sfz_daoxiadehongdengzi', -5466, 2114, 'south', 'Стул, опрокинутый при потере связи'),
            ('sfz_laji_5', -5452, 2111, 'south', 'Мусор под шкафами'),
            ('sfz_wenjian_34', -5456, 2116, 'south', 'Папка, выроненная у пульта'),
        ])

    def corridor(self):
        """Passage: the draught from the stairwell drags paper and tins along."""
        self.plant('Коридор', [
            ('sfz_wenjian_33', -5478, 2093, 'south', 'Лист, прибитый к стене'),
            ('sfz_sanluodebaozhi', -5470, 2096, 'south', 'Бумаги, протянутые по проходу'),
            ('sfz_dishangguantou_1', -5478, 2106, 'south', 'Банка под стеной'),
            ('sfz_caidanxiang', -5470, 2101, 'south', 'Раздавленная коробка'),
            ('sfz_laji_5', -5479, 2084, 'south', 'Сметённый мусор в углу'),
            ('sfz_wenjian_35', -5471, 2110, 'south', 'Лист под лампой'),
            ('sfz_sanluoyaopin', -5478, 2099, 'south', 'Блистер, оброненный на ходу'),
            ('sfz_lajidai', -5479, 2107, 'south', 'Мешок, оставленный у стены'),
            ('sfz_daoxiadehongdengzi', -5470, 2086, 'south', 'Табуретка на боку'),
            ('sfz_shuipinglaji', -5471, 2104, 'south', 'Раздавленная банка'),
            ('sfz_laji_4', -5478, 2091, 'south', 'Мусор у двери дежурки'),
            ('sfz_wenjian_34', -5472, 2085, 'south', 'Папка, оброненная посреди прохода'),
        ])

    # ---------------------------------------------------------------- checks
    def validate_access(self):
        # Low debris is walked over; only props taller than STEP count as obstacles.
        # Cells of walked-over litter are marked so they are not read as solid blocks.
        collision, walked = {}, set()
        for a in self.cards:
            shape = self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for key, boxes in shape['shapes'].items():
                d = unpacked_position(key)
                q = tuple(a['pos'][i] + d[i] for i in range(3))
                if a.get('steppable'):
                    walked.add(q)
                    continue
                collision[q] = [tuple(b[i] + q[i % 3] for i in range(6)) for b in boxes]
        collision.update(self.special)

        def clear(q):
            x, z = q[0] / 2, q[1] / 2
            box = (x - .4, 67, z - .4, x + .4, 68.9, z + .4)
            for xx in range(math.floor(x - .4 + EPS), math.ceil(x + .4 - EPS)):
                for zz in range(math.floor(z - .4 + EPS), math.ceil(z + .4 - EPS)):
                    if self.name((xx, 66, zz)) not in {'minecraft:smooth_stone', 'minecraft:yellow_concrete',
                                                       'minecraft:polished_blackstone'}:
                        return False
                    for yy in (67, 68):
                        p = (xx, yy, zz)
                        if p in collision:
                            if any(intersects(box, b) for b in collision[p]):
                                return False
                        elif p in walked:
                            continue
                        elif self.name(p) not in AIR:
                            return False
            return True

        start = (-5474 * 2 + 1, 2113 * 2 + 1)
        targets = {tuple(round(v * 2) for v in (p[0], p[2])): label for label, p in self.targets}
        assert clear(start), 'Lower ramp landing obstructed'
        queue = deque([start])
        seen = {start}
        parent = {}
        while queue and not targets.keys() <= seen:
            q = queue.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = q[0] + dx, q[1] + dz
                if -5495 * 2 < n[0] < -5447 * 2 and 2068 * 2 < n[1] < 2119 * 2 and n not in seen and clear(n):
                    seen.add(n)
                    parent[n] = q
                    queue.append(n)
        assert targets.keys() <= seen, ('No swept access', [(targets[q], q) for q in targets.keys() - seen])
        for q, label in targets.items():
            path = [q]
            while path[-1] != start:
                path.append(parent[path[-1]])
            self.routes.append(dict(target=label, prism=[.8, 1.9],
                                    points=[(x / 2, 67, z / 2) for x, z in reversed(path)]))
        for z in range(2114, 2134):
            for x in range(-5476, -5471):
                occupied = [y for y in range(66, 73) if get(self.view.block((x, y, z)), 'Name') not in AIR]
                floor = max(occupied) + 1
                assert all(self.current((x, y, z)) == self.view.block((x, y, z)) for y in range(66, 76)), ('Ramp edited', x, z)
                assert all(self.name((x, y, z)) in AIR for y in range(floor, floor + 3)), ('Ramp headroom', x, z, floor)

    def build(self):
        self.quarters()
        self.power()
        self.garage()
        self.radio()
        self.corridor()
        self.features.update(existing_furniture=len(self.cards) - len(self.anchors),
                             steppable_litter=sum(1 for a in self.anchors if a.get('steppable')),
                             blocking_litter=sum(1 for a in self.anchors if not a.get('steppable')),
                             removed_since_receipt=len(self.missing_cards),
                             skipped_items=self.skips)
        self.validate_access()
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply, plan_factory=FloorPlan, backup_prefix=PREFIX)
