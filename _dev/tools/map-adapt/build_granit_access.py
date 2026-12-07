"""Build the entrance approach to Granit in the working world. Dry run by default."""

import argparse
import gzip
import json
from collections import Counter
from copy import deepcopy
from itertools import product
from math import hypot, sin
from pathlib import Path

from add_bunker_loot import run
from dress_agroprom import AIR, PLANTS, Plan, WorldView, digest, state
from dress_granit_marsh_corridor import ensure_closed, polyline_dist
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get


FRAME = 'framedblocks:framed_collapsible_block'
GROUND = {
    'minecraft:grass_block', 'minecraft:dirt', 'minecraft:coarse_dirt',
    'minecraft:gravel', 'minecraft:packed_mud', 'minecraft:mud',
}
ROAD = [(-5473, 2208), (-5472, 2215), (-5469, 2223), (-5464, 2231),
        (-5461, 2241), (-5461, 2251), (-5464, 2264), (-5470, 2277)]
SWALE = [(-5454, 2222), (-5450, 2231), (-5448, 2242), (-5446, 2251),
         (-5448, 2260), (-5452, 2270)]
PROPS = [
    ('sfz_fadianji', -5455, 2239, 'south'),
    ('sfz_gongjuxiang', -5453, 2240, 'west'),
    ('sfz_laji_5', -5453, 2236, 'south'),
]


def name(block):
    return get(block, 'Name')


def neighbors(x, z):
    return [(x - 1, z), (x + 1, z), (x, z - 1), (x, z + 1)]


class Approach(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()
        self.routes = []
        self.rooms = {}
        self.trucks = []

    def soil(self, pos):
        old = name(self.view.block(pos))
        entity = self.view.entities.get(pos)
        if old == FRAME and entity:
            return (get(entity, 'id') == FRAME and get(entity, 'face') == 1
                    and name(get(get(entity, 'camo', {}), 'state', {})) in GROUND)
        return old in GROUND and entity is None

    def put(self, pos, block, entity=None):
        x, y, z = pos
        if not (-5490 <= x <= -5439 and 2209 <= z <= 2278 and 69 <= y <= 77):
            raise ValueError(f'Outside Granit approach: {pos}')
        before = self.view.block(pos)
        if not self.soil(pos) and (name(before) not in AIR | PLANTS or pos in self.view.entities):
            raise ValueError(f'Protected {name(before)} at {pos}')
        if self.current(pos) != block or self.bes.get(pos, self.view.entities.get(pos)) != entity:
            Plan.put(self, pos, block, entity)

    def clear_plants(self, x, y, z):
        for dy in (1, 2):
            pos = x, y + dy, z
            if name(self.current(pos)) in PLANTS:
                self.put(pos, state('air'))

    def supported_material(self, x, y, z, material):
        if material == 'gravel':
            below = x, y - 1, z
            if name(self.current(below)) in AIR | PLANTS | {'minecraft:water', FRAME}:
                return 'andesite'
        return material

    def dress_ground(self, x, z, material, *, clear=False):
        y, old = self.view.surface(x, z)
        pos = x, y, z
        if not self.soil(pos):
            return
        if clear:
            self.clear_plants(x, y, z)
        block = state(material)
        if old == FRAME:
            entity = deepcopy(self.view.entities[pos])
            entity['camo'][1]['state'] = (10, block)
            self.put(pos, self.view.block(pos), entity)
        else:
            self.put(pos, state(self.supported_material(x, y, z, material)))

    def road_and_swale(self):
        for z in range(2209, 2278):
            for x in range(-5481, -5439):
                d, t = polyline_dist(x + .5, z + .5, ROAD)
                wave = sin(x * .81 + z * .51) + .55 * sin(x * 1.41 - z * .79)
                plate = ((2210 <= z <= 2217 and x <= -5470)
                         or (2225 <= z <= 2231 and x >= -5468)
                         or (2238 <= z <= 2242 and x <= -5460)
                         or (2251 <= z <= 2255 and x >= -5462))
                width = 2.45 + .22 * wave - max(0, t - .83) * 9.0
                worn_end = t > .79 and (d < .5 + .17 * wave or t > .97 or wave < -.24)
                if worn_end:
                    if d < width + .4 and wave > .25:
                        self.dress_ground(x, z, 'coarse_dirt')
                elif d < width:
                    if plate and d < 1.65 + wave * .19:
                        material = 'andesite' if wave < -.5 else 'light_gray_concrete'
                    elif wave > .94 or (d > 1.7 and wave > .03):
                        material = 'coarse_dirt'
                    else:
                        material = 'gravel'
                    self.dress_ground(x, z, material, clear=True)
                    self.features['road_columns'] += 1
                elif d < width + .85 and wave > -.17:
                    self.dress_ground(x, z, 'coarse_dirt', clear=wave > .53)
                else:
                    ditch, along = polyline_dist(x + .5, z + .5, SWALE)
                    damp = sin(along * 32) + .42 * wave
                    if .04 < along < .92 and ditch < .9 + .55 * damp and damp > .18:
                        self.dress_ground(x, z, 'coarse_dirt')

    def pool(self, cells, water_y):
        rim = {q for x, z in cells for q in neighbors(x, z)} - cells
        for x, z in sorted(cells | rim):
            y, _ = self.view.surface(x, z)
            if abs(y - water_y) > 1 or not self.soil((x, y, z)):
                raise ValueError(f'No suitable bank at {(x, y, z)}')
            self.clear_plants(x, y, z)
            if (x, z) in cells:
                for yy in range(water_y + 1, y + 1):
                    self.put((x, yy, z), state('air'))
                self.put((x, water_y - 1, z), state('mud'))
                self.put((x, water_y, z), state('water', level=0))
            else:
                material = 'coarse_dirt' if (x + 3 * z) % 4 == 0 else 'grass_block'
                block = state(material, snowy='false') if material == 'grass_block' else state(material)
                self.put((x, water_y, z), block)
                if y > water_y:
                    if material == 'coarse_dirt':
                        self.dress_ground(x, z, material)
        for x, z in cells:
            for xx, zz in neighbors(x, z):
                if name(self.current((xx, water_y, zz))) not in {
                    'minecraft:water', 'minecraft:coarse_dirt', 'minecraft:grass_block',
                }:
                    raise ValueError(f'Open bank beside {(x, water_y, z)}')
        self.features['water_cells'] += len(cells)

    def service_pullout(self):
        for z in range(2234, 2246):
            for x in range(-5459, -5449):
                d = hypot((x + 5454.8) / 4.8, (z - 2239.5) / 5.2)
                if d > 1:
                    continue
                material = 'gravel' if d < .77 and (x + 3 * z) % 7 else 'coarse_dirt'
                self.dress_ground(x, z, material, clear=d < .86)
        occupied = []
        for prop, x, z, facing in PROPS:
            pos = x, 73, z
            boxes = self.visual_boxes(prop, pos, facing)
            footprint = set()
            for box in boxes:
                if any(intersects(box, other) for other in occupied):
                    raise ValueError(f'Model overlap at {pos}')
                footprint.update(product(box_axis(box, 0), box_axis(box, 2)))
            for xx, zz in footprint:
                ground_y, _ = self.view.surface(xx, zz)
                self.clear_plants(xx, ground_y, zz)
                if ground_y == 73:
                    self.put((xx, 73, zz), state('air'))
                elif ground_y != 72:
                    raise ValueError(f'Unexpected generator pad height at {(xx, zz)}')
                self.put((xx, 72, zz), state(self.supported_material(xx, 72, zz, 'gravel')))
            for box in boxes:
                if any(name(self.current(q)) not in AIR for q in product(
                        *(box_axis(box, axis) for axis in range(3)))):
                    raise ValueError(f'Obstructed model at {pos}')
            occupied.extend(boxes)
            # Use installed cached collision proxies, after checking visual envelopes.
            Plan.decor(self, prop, pos, facing)
        self.cards = self.anchors

    def build(self):
        self.road_and_swale()
        self.pool({(-5451, 2229), (-5450, 2229), (-5450, 2230), (-5450, 2231),
                   (-5449, 2230), (-5449, 2231), (-5449, 2232)}, 72)
        self.pool({(-5447, 2243), (-5446, 2243), (-5447, 2244), (-5446, 2244), (-5445, 2244),
                   (-5447, 2245), (-5446, 2245), (-5445, 2245), (-5445, 2246)}, 71)
        self.pool({(-5447, 2259), (-5448, 2260), (-5447, 2260), (-5447, 2261),
                   (-5448, 2261), (-5448, 2262)}, 71)
        self.service_pullout()
        points = []
        for (xa, za), (xb, zb) in zip(ROAD, ROAD[1:]):
            for z in range(max(2209, za), zb):
                x = round(xa + (xb - xa) * (z - za) / (zb - za))
                for xx in (x - 1, x, x + 1):
                    y, material = self.view.surface(xx, z)
                    if (not self.soil((xx, y, z))
                            and not (z <= 2211 and material == 'minecraft:cobblestone')) or any(
                        name(self.current((xx, y + dy, z))) not in AIR | PLANTS
                        for dy in (1, 2)
                    ):
                        raise ValueError(f'Blocked road at {(xx, y, z)}')
                points.append((x, self.view.surface(x, z)[0] + 1, z))
        if any(abs(a[1] - b[1]) > 1 for a, b in zip(points, points[1:])):
            raise ValueError('Road has a step higher than one block')
        self.routes.append({'target': 'Granit apron', 'points': points})


def box_axis(box, axis):
    return range(int((box[axis] + 1e-5) // 1), int((box[axis + 3] - 1e-5) // 1) + 1)


class ApproachRevision(Approach):
    def __init__(self, view, backups):
        super().__init__(view)
        self.backups = backups

    def build(self):
        baseline = WorldView(self.view.world)
        region = self.view.world / 'region/r.-11.4.mca'
        source = self.backups[0] / region.name
        baseline.regions[region] = source.read_bytes()
        previous = {}
        expected_hashes = {str(region): digest(source)}
        for folder in self.backups:
            report = json.loads((folder / 'report.json').read_text(encoding='utf-8'))
            if (not report.get('applied') or Path(report['world']) != self.view.world
                    or report['original_sha256'] != expected_hashes):
                raise ValueError('Expected consecutive verified Granit approach receipts')
            expected_hashes = report['final_sha256']
            previous.update((tuple(e['pos']), e) for e in json.loads(gzip.decompress(
                (folder / 'block-journal.json.gz').read_bytes())))
        desired = Approach(baseline)
        try:
            desired.build()
            for pos in sorted(previous.keys() | desired.edits.keys()):
                self.revise_cell(pos, desired, previous.get(pos))
            self.cards, self.anchors = desired.cards, desired.anchors
            self.features, self.routes = desired.features, desired.routes
        finally:
            desired.jar.close()

    def revise_cell(self, pos, desired, entry):
        old = desired.view.block(pos), desired.view.entities.get(pos)
        actual = self.view.block(pos), self.view.entities.get(pos)
        expected = (entry['after'], entry['after_entity']) if entry else old
        if json.loads(json.dumps(actual)) != json.loads(json.dumps(expected)):
            raise ValueError(f'Another edit overlaps the revision at {pos}')
        target = (desired.edits[pos], desired.bes.get(pos)) if pos in desired.edits else old
        if target != actual:
            Plan.put(self, pos, *target)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--revise-from', type=Path, nargs='+')
    args = parser.parse_args()
    if args.apply:
        ensure_closed()
    def build_revision(view):
        return ApproachRevision(view, args.revise_from)

    run(args.apply, plan_factory=build_revision if args.revise_from else Approach,
        backup_prefix=f'granit-access-revision-{len(args.revise_from)}-' if args.revise_from else 'granit-access-',
        validation='Exact block/BE journal; protected surfaces, staged NBT and full reread; '
                   'three-cell approach, contained pools and installed prop models.')
