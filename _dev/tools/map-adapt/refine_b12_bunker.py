"""Authored B-12 hatch, salvage and aftermath, in saves/projecty-world only.

Dry-run by default. Installed model geometry, FULL collision shapes, swept
routes, exact survey fingerprint, locked/staged/verified MCA transaction.
No game launch, template update, loot-rule edits or random furniture scatter.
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
import re
import shutil
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, HORIZONTAL, INSTANCE, WorldView, digest,
                            state, stage_plan, unpacked_position)
from dress_nii_offices import intersects
from rework_military_bunker import Bunker, WORLD, world_hashes
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import read_chunk_from_region
from nbtlib import get, read_nbt, write_nbt

BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BASE = Path.home() / 'Documents/Project Y Backups/forest-bunker-seat-20261019T083559Z'
BOUNDS = (-5554, -5522, 64, 89, 2766, 2818)
EXPECTED_SURVEY = '790a84edafccbddc7925cd2daba94eaadc313f019c11963f0c98b7e9a496c476'
EPS = 1e-5
X0, X1 = -5540, -5536
STEPS = range(2793, 2808)
HOLE = range(2801, 2808)
REMOVABLE = {'minecraft:' + n for n in (
    'stone', 'dirt', 'grass_block', 'coarse_dirt', 'gravel', 'grass', 'fern',
    'tall_grass', 'large_fern', 'stone_bricks', 'mossy_stone_bricks',
    'cracked_stone_bricks', 'stone_brick_stairs', 'stone_brick_slab',
    'smooth_stone', 'polished_andesite', 'gray_terracotta', 'iron_block',
    'sea_lantern', 'oak_wall_sign', 'oak_sign', 'spruce_door', 'oak_door')}
NATURAL_CAMO = {'minecraft:' + n for n in ('grass_block', 'dirt', 'stone',
                                         'cobblestone', 'mossy_cobblestone')}


class Refinement(Bunker):
    def __init__(self, view):
        super().__init__(view)
        self.layout = json.loads((BASE / 'layout.json').read_text(encoding='utf-8'))
        self.cards = copy.deepcopy(self.layout['furniture'])
        self.targets = [(r['target'], tuple(r['points'][-1])) for r in self.layout['routes']]
        self.original_cards = len(self.cards)
        self.existing_allowed = set()
        self.features = Counter()
        self.removed_signs = []
        cfg = (INSTANCE / 'config/examplemod-common.toml').read_text(encoding='utf-8')
        self.loot_ids = set(json.loads(re.search(r'^decorCrateBlocks\s*=\s*(\[.*?\])', cfg, re.M | re.S)[1]))
        for a in self.cards:
            p = tuple(a['pos'])
            assert view.block(p) == state('zcraft_decorations:' + a['id'], facing=a['facing']), ('Changed original furniture', p)
            self.boxes.extend((b, a['id'], p) for b in self.visual_boxes(a['id'], p, a['facing']))

    def put(self, p, block, entity=None):
        x, y, z = p
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('Outside bounds', p)
        old = self.view.block(p)
        be = self.view.entities.get(p)
        n = get(old, 'Name')
        assert not any(t in n for t in ('_wood', '_log', 'leaves')), ('Tree protected', p)
        natural_frame = n == 'framedblocks:framed_collapsible_block' and be and get(
            get(get(be, 'camo', {}), 'state', {}), 'Name') in NATURAL_CAMO
        entrance = -5543 <= x <= -5533 and 2791 <= z <= 2818
        assert n in AIR or (entrance and (n in REMOVABLE or natural_frame)) or p in self.existing_allowed, ('Protected cell', p, n)
        assert not be or natural_frame or 'sign' in n or p in self.existing_allowed, ('Protected BE', p)
        if old == block and be == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = copy.deepcopy(block)
        self.bes.pop(p, None)
        if entity is not None:
            self.bes[p] = copy.deepcopy(entity)

    def panel(self, p, material, face, depths):
        self.frame(p, material, face, depths)
        # Exact uniform panels. For the two tapered actuator segments below,
        # record conservative bounds from their deformed corner vertices.
        vertices = self.frame_vertices(p, face, depths)
        self.special[p] = [tuple(min(v[i] for v in vertices) for i in range(3)) +
                           tuple(max(v[i] for v in vertices) for i in range(3))]

    @staticmethod
    def frame_vertices(p, face, depths):
        result = []
        for x, y, z in itertools.product((0, 1), repeat=3):
            v = [x, y, z]
            if face == 'up' and y == 1:
                i = (0 if z == 0 else 1) if x == 0 else (3 if z == 0 else 2)
                v[1] = depths[i] / 16
            elif face == 'down' and y == 0:
                i = (0 if z == 1 else 1) if x == 0 else (3 if z == 1 else 2)
                v[1] = 1 - depths[i] / 16
            elif face == 'north' and z == 0:
                i = (0 if x == 1 else 3) if y == 1 else (1 if x == 1 else 2)
                v[2] = 1 - depths[i] / 16
            elif face == 'south' and z == 1:
                i = (0 if x == 0 else 3) if y == 1 else (1 if x == 0 else 2)
                v[2] = depths[i] / 16
            elif face == 'east' and x == 1:
                i = (0 if z == 1 else 3) if y == 1 else (1 if z == 1 else 2)
                v[0] = depths[i] / 16
            elif face == 'west' and x == 0:
                i = (0 if z == 0 else 3) if y == 1 else (1 if z == 0 else 2)
                v[0] = 1 - depths[i] / 16
            result.append(tuple(v[i] + p[i] for i in range(3)))
        return result

    def entrance(self):
        # Remove only the old portal/berm and the narrow stair tube, never trees.
        self.box(-5542, -5534, 80, 86, 2799, 2818, 'air')
        self.box(X0, X1, 65, 68, 2791, 2792, 'air')
        self.box(X0, X1, 64, 64, 2791, 2792, 'smooth_stone')
        for z in STEPS:
            sy = z - 2728
            self.box(X0, X1, 64, sy - 1, z, z, 'stone_bricks')
            self.box(X0, X1, sy, 89 if z in HOLE else sy + 4, z, z, 'air')
            for x in range(X0, X1 + 1):
                self.block(x, sy, z, 'stone_brick_stairs', facing='south', half='bottom', shape='straight', waterlogged='false')
            for x in (X0 - 1, X1 + 1):
                self.box(x, x, 64, 79 if z in HOLE else sy + 5, z, z, 'stone_bricks')
                self.block(x, sy + 2, z, 'gray_terracotta')
            if z not in HOLE:
                self.box(X0, X1, sy + 5, sy + 5, z, z, 'stone_bricks')
            if z in (2795, 2799, 2803, 2806):
                for x in (X0 - 1, X1 + 1):
                    self.block(x, sy + 2, z, 'sea_lantern')
        # Restore closed roof over the lower landing, with four metres clearance.
        self.box(X0, X1, 69, 69, 2791, 2792, 'stone_bricks')
        # Compact supported apron; its south edge meets untouched Y=80 ground.
        self.box(-5542, -5534, 78, 79, 2808, 2814, 'smooth_stone')
        for x in (X0 - 1, X1 + 1):
            self.box(x, x, 78, 79, 2800, 2807, 'iron_block')
        self.box(X0, X1, 79, 79, 2800, 2800, 'iron_block')
        for x in range(X0, X1 + 1):
            self.block(x, 79, 2808, 'yellow_concrete' if x % 2 else 'black_concrete')
        for z in (2811, 2814):
            self.box(-5542, -5534, 79, 79, z, z, 'gray_terracotta')
        # Shoulders touch both concrete and original grass; no floating apron.
        for x in range(-5542, -5533):
            self.block(x, 79, 2815, 'gravel' if x % 3 == 0 else 'coarse_dirt')
        # Hatch cover: 7 x 9 metres, 3/8 m plate with thicker integral stiffeners.
        # SOUTH collapse keeps the north face at z=2800, moving only its front.
        for x in range(X0 - 1, X1 + 2):
            for y in range(80, 89):
                border = x in (X0 - 1, X1 + 1) or y in (80, 88)
                rib = y in (83, 86)
                material = 'iron_block' if border and y == 80 else (
                    'red_terracotta' if (x, y) in {(-5540, 87), (-5536, 81), (-5535, 85)} else 'red_concrete')
                self.panel((x, y, 2800), material, 'south', (10 if border or rib else 6,) * 4)
        # Through hinge blocks connect the thin plate to the concrete north rim.
        for x in (-5541, -5538, -5535):
            self.block(x, 80, 2800, 'iron_block')
            self.block(x, 80, 2799, 'stone_button', facing='north', face='wall', powered='false')
        # Two buttresses are rooted on the side cheeks. Their stepped faces
        # physically meet each other and the lid, unlike disconnected posts.
        for x, face in ((-5542, 'west'), (-5534, 'east')):
            for z in range(2800, 2804):
                height = 84 - (z - 2800)
                self.box(x, x, 79, height - 1, z, z, 'iron_block')
                self.panel((x, height, z), 'iron_block', 'up', (16, 4, 4, 16))
        # Low red side cheeks guard the drop. There is no raised front threshold.
        for x in (X0 - 1, X1 + 1):
            for z in HOLE:
                self.block(x, 80, z, 'red_concrete')
                if z >= 2803:
                    self.block(x, 81, z, 'iron_bars', north='true', south='true', east='false', west='false', waterlogged='false')
        # Recessed industrial lights have concrete backing, outside the route.
        for x in (-5542, -5534):
            self.block(x, 80, 2808, 'iron_block')
            self.block(x, 81, 2808, 'redstone_lamp', lit='false')
        self.features['open_hatch_metres'] = [5, 7]
        self.features['lid_metres'] = [7, 9, .625]

    def remove_signs_and_correct_archive(self):
        for z in range(2766, 2813):
            for x in range(-5554, -5521):
                for y in range(65, 85):
                    p = (x, y, z)
                    if 'sign' in self.name(p):
                        self.removed_signs.append(dict(pos=p, block=self.view.block(p), entity=self.view.entities.get(p)))
                        self.existing_allowed.add(p)
                        self.put(p, state('air'))
        # Native cabinet handles are on SOUTH. facing=west exposes them EAST,
        # into the room; the old facing=east put the handles against the wall.
        for pos in ((-5553, 65, 2781), (-5553, 65, 2784)):
            card = next(a for a in self.cards if tuple(a['pos']) == pos)
            for off in card['collision_cells']:
                q = tuple(pos[i] + off[i] for i in range(3))
                if q[1] < 65:
                    continue
                self.existing_allowed.add(q)
                self.put(q, state('air'))
            self.cards.remove(card)
            self.boxes = [b for b in self.boxes if b[2] != pos]
            self.decor('sfz_wenjiangui', pos, 'west', role='Archive drawers face the room', group='radio archive',
                       use=(pos[0] + 2.5, 65, pos[2] + .5), wall=(0, -5553, 'min'))
        self.features['archive_cabinets_corrected'] = 2

    def item(self, name, x, z, *, group, role, facing='north', y=65, use=None, tolerance=.008):
        self.decor(name, (x, y, z), facing, role=role, group=group, use=use,
                   tabletop=y == 66, floor_tolerance=tolerance)
        self.cards[-1]['loot_registered'] = name in self.loot_ids
        self.cards[-1]['event'] = {
            'archive spill': 'Drawers searched; papers trail from the archive toward the briefing counter.',
            'abandoned meal': 'Meal interrupted; tins and packaging remain beside the mess counter and bin.',
            'failed treatment': 'Treatment supplies opened beside the existing casualty and first-aid station.',
            'diesel repair': 'Emergency shutdown; spares and tools remain beside the isolated generator.',
            'issued stores': 'Evacuation cargo unpacked beside the wall racks, leaving a clear issue aisle.',
            'personal kit': 'Owners left kit by lockers and bunks during evacuation.',
            'spalled wall': 'A local damaged lining sheds masonry at its base, away from the main aisle.',
            'apron service': 'Hatch service tools and packaging stay in the side bay of the entrance apron.',
            'silent receiver': 'An additional disconnected receiver and a tipped seat reinforce the existing Fifth Voice story.'
        }[group]
        self.features[group] += 1

    def dressing(self):
        def add(n, x, z, g, r, **kw):
            self.item(n, x, z, group=g, role=r, **kw)
        # Archive: coherent paper fan and a portable document case at the drawers.
        add('sfz_wenjian_35', -5552, 2781, 'archive spill', 'Pulled files directly below the archive handles', facing='east')
        add('sfz_wenjian_34', -5551, 2782, 'archive spill', 'Open folder between archive and briefing counter')
        add('sfz_wenjian_33', -5550, 2782, 'archive spill', 'Loose shift list at the end of the search trail', facing='west')
        add('sfz_wenjian_35', -5552, 2785, 'archive spill', 'Second stack pulled from the lower drawers', facing='south')
        add('sfz_shoutibao', -5553, 2783, 'archive spill', 'Abandoned courier case between the two cabinets',
            use=(-5551.5, 65, 2783.5), facing='east')
        # Additional salvage placed next to existing consoles, supported by them.
        add('sfz_shouyintai', -5546, 2790, 'silent receiver', 'Disconnected field receiver on the operator console', y=66)
        add('sfz_taidengai', -5549, 2790, 'silent receiver', 'Dark desk lamp at the abandoned operator seat', y=66)
        add('sfz_peijianxiang', -5551, 2790, 'silent receiver', 'Radio service case at the end of the console',
            use=(-5550.5, 65, 2789.5))
        add('sfz_buliangdeyingguangbang', -5546, 2788, 'silent receiver', 'Spent light beside the tipped operator chair', facing='east')
        add('sfz_laji', -5549, 2788, 'silent receiver', 'Discarded wrappings by the abandoned operator seat')
        add('sfz_wenjian_35', -5543, 2784, 'silent receiver', 'Dropped report near the slumped listener', facing='west')
        # Mess: trash concentrated at the counter/bin; dining seat approaches stay.
        add('sfz_lajitong', -5550, 2767, 'abandoned meal', 'Bin at the end of the kitchen counter')
        add('sfz_lajidai', -5551, 2768, 'abandoned meal', 'Tied rubbish bag beside the kitchen bin')
        add('sfz_laji_5', -5550, 2769, 'abandoned meal', 'Overflow from the bin onto the kitchen floor')
        add('sfz_dishangguantou_1', -5549, 2768, 'abandoned meal', 'Opened ration can below the counter', tolerance=.003)
        add('sfz_sanluodeshiwu', -5547, 2768, 'abandoned meal', 'Spilled meal under the kitchen work edge', tolerance=.003)
        add('sfz_zhixiang', -5543, 2767, 'abandoned meal', 'Ration carton beside the kitchen counter',
            use=(-5543.5, 65, 2768.5), facing='south')
        add('sfz_laji_4', -5543, 2769, 'abandoned meal', 'Torn ration packaging beside its carton', facing='east')
        add('sfz_dishangguantou_1', -5547, 2773, 'abandoned meal', 'Tin fallen beside the dining group', tolerance=.003)
        add('sfz_laji', -5545, 2773, 'abandoned meal', 'Meal wrappers beside the dining seats', facing='south')
        # Medical supplies belong to the first aid counter and the existing body.
        add('sfz_yiliaoxiangzi', -5553, 2776, 'failed treatment', 'Sealed medical case at the first aid station',
            use=(-5551.5, 65, 2776.5), facing='east')
        add('sfz_sanluoyaopin', -5552, 2777, 'failed treatment', 'Spilled pills directly below the medical counter')
        add('sfz_laji_3', -5553, 2775, 'failed treatment', 'Torn first aid packaging beside the supply case', tolerance=.004)
        add('sfz_yiliaoxiangzi', -5530, 2785, 'failed treatment', 'Second treatment case beside the existing casualty',
            use=(-5529.5, 65, 2786.5), facing='east')
        add('sfz_sanluoyaopin', -5529, 2784, 'failed treatment', 'Opened medicines adjacent to the failed treatment kit', facing='west')
        add('sfz_laji_4', -5531, 2786, 'failed treatment', 'Bandage wrappers at the treatment site', facing='south')
        # Personal kit stays by the storage/bunk ends, clear of their approaches.
        add('sfz_heisebeibao', -5534, 2781, 'personal kit', 'Duty pack at the end of the locker row', facing='east')
        add('sfz_xlx_1', -5532, 2782, 'personal kit', 'Personal suitcase beside the first locker',
            use=(-5531.5, 65, 2783.5))
        add('sfz_zhixiang', -5523, 2782, 'personal kit', 'Half-packed personal carton at the far locker',
            use=(-5523.5, 65, 2783.5), facing='west')
        add('sfz_laji', -5529, 2789, 'personal kit', 'Packing paper at the end of an abandoned bunk')
        add('sfz_wenjian_34', -5532, 2790, 'personal kit', 'Left-behind papers between the bunk frames', facing='east')
        # Supply row: functional loot props from the installed crate allow-list.
        add('sfz_mutouxiangzi', -5533, 2767, 'issued stores', 'Transit crate against the north store wall',
            use=(-5532.5, 65, 2768.5), facing='south')
        add('sfz_csdanyaoxiang', -5531, 2767, 'issued stores', 'Ammunition case at the cargo receiving end',
            use=(-5530.5, 65, 2768.5), facing='south')
        add('sfz_lvsewuqixiang', -5530, 2778, 'issued stores', 'Locked equipment case by the south supply rack',
            use=(-5529.5, 65, 2777.5), tolerance=.005)
        add('sfz_peijianxiang', -5532, 2777, 'issued stores', 'Radio spares laid out at the supply rack',
            use=(-5530.5, 65, 2777.5), facing='east')
        add('sfz_zhixiang', -5534, 2772, 'issued stores', 'Opened carton beside the first storage rack',
            use=(-5532.5, 65, 2772.5), facing='east')
        add('sfz_laji_5', -5533, 2771, 'issued stores', 'Packing debris beside the opened store carton')
        add('sfz_dishangsanluodemuban', -5532, 2779, 'issued stores', 'Split shipping board below the equipment case', facing='east')
        add('sfz_laji_3', -5533, 2776, 'issued stores', 'Discarded packing at the end of the second rack', tolerance=.004)
        # Diesel: tool case, parts and leaked fuel instead of generic weapon spam.
        add('sfz_gongjuxiang', -5527, 2777, 'diesel repair', 'Openable service case next to the generator',
            use=(-5526.5, 65, 2776.5), facing='east')
        add('sfz_zhixiang', -5524, 2768, 'diesel repair', 'Parts carton between the bench tools and disconnected battery',
            use=(-5523.5, 65, 2770.5), facing='east', y=66)
        add('sfz_peijianxiang', -5525, 2775, 'diesel repair', 'Spare parts case at the generator service edge',
            use=(-5524.5, 65, 2776.5), facing='south')
        add('sfz_dishangdeqiyoutong', -5527, 2768, 'diesel repair', 'Portable fuel can below the service bench', facing='east')
        add('sfz_laji_4', -5526, 2769, 'diesel repair', 'Used packaging from the service bench')
        add('sfz_dishanganluodeshitouzuan', -5523, 2776, 'diesel repair', 'Small grit at the generator footing')
        add('sfz_lajidai', -5523, 2779, 'diesel repair', 'Bag of used maintenance rags by the generator')
        # A single damaged patch explains masonry debris. It remains solid.
        for p, material in [((-5554, 65, 2770), 'cracked_stone_bricks'),
                            ((-5554, 66, 2770), 'mossy_stone_bricks'),
                            ((-5554, 67, 2770), 'cracked_stone_bricks')]:
            assert self.name(p) in {'minecraft:stone_bricks', 'minecraft:gray_terracotta'}
            self.existing_allowed.add(p)
            self.put(p, state(material))
        add('sfz_dishangsanluodezhuantou', -5553, 2770, 'spalled wall', 'Masonry directly below the damaged lining', tolerance=.002)
        add('sfz_dishanganluodeshitouzuan', -5552, 2771, 'spalled wall', 'Small spall fan from the damaged wall', facing='east')
        add('sfz_dishangsanluodezhuantou', -5553, 2772, 'spalled wall', 'Second fragment below the same lining', facing='south', tolerance=.002)
        # Exterior side bay for service/salvage; approach centre is left empty.
        add('sfz_gongjuxiang', -5541, 2812, 'apron service', 'Hatch maintenance case in the west apron bay', y=80,
            use=(-5540.5, 80, 2810.5))
        add('sfz_mutouxiangzi', -5534, 2813, 'apron service', 'Unloaded supply crate at the east apron edge', y=80,
            use=(-5534.5, 80, 2813.5))
        add('sfz_laji_5', -5542, 2813, 'apron service', 'Maintenance packaging beside the tool case', y=80)
        add('sfz_dishanganluodeshitouzuan', -5534, 2810, 'apron service', 'Grit collected at the hatch lip', y=80)

    def collision(self, pos):
        if pos in self.special:
            return self.special[pos]
        block = self.current(pos)
        n = get(block, 'Name')
        if n in AIR:
            return []
        if n == 'minecraft:stone_brick_stairs':
            props = get(block, 'Properties')
            assert get(props, 'facing') == 'south' and get(props, 'half') == 'bottom' and get(props, 'shape') == 'straight'
            x, y, z = pos
            return [(x, y, z, x + 1, y + .5, z + 1),
                    (x, y + .5, z + .5, x + 1, y + 1, z + 1)]
        if n.startswith('zcraft_decorations:'):
            be = self.bes.get(pos, self.view.entities.get(pos))
            if n.endswith('collision_proxy'):
                assert be, ('Proxy without entity', pos)
                name = get(be, 'BlockName')
                face = {2: 'north', 3: 'south', 4: 'west', 5: 'east'}[get(be, 'Facing')]
                origin = get(be, 'Origin') & ((1 << 64) - 1)
                ox, oz, oy = origin >> 38, (origin >> 12) & 0x3ffffff, origin & 0xfff
                origin = (ox - (1 << 26) if ox >= 1 << 25 else ox,
                          oy - 4096 if oy >= 2048 else oy,
                          oz - (1 << 26) if oz >= 1 << 25 else oz)
                off = tuple(pos[i] - origin[i] for i in range(3))
            else:
                name = n.split(':')[1]
                face = get(get(block, 'Properties'), 'facing')
                off = (0, 0, 0)
            shapes = self.shapes[f'{name}|{HORIZONTAL[face]}|FULL']['shapes']
            local = next((boxes for k, boxes in shapes.items() if unpacked_position(k) == off), [])
            return [tuple(b[i] + pos[i % 3] for i in range(6)) for b in local]
        # Route calculations intentionally overestimate fixtures/unknown blocks.
        return [(*pos, pos[0] + 1, pos[1] + 1, pos[2] + 1)]

    def clear(self, x, y, z, width=.8):
        box = (x - width / 2, y + .001, z - width / 2, x + width / 2, y + 1.9, z + width / 2)
        for q in itertools.product(*(range(math.floor(box[i] + EPS), math.ceil(box[i + 3] - EPS)) for i in range(3))):
            if any(intersects(box, b) for b in self.collision(q)):
                return False
        return True

    def validate(self):
        # Entire straight flight, every half-block tread and an extra-wide spine.
        stair_samples = []
        def walking_height(z):
            # Highest tread under the complete horizontal body footprint.
            tops = [65]
            for cell_z in STEPS:
                sy = cell_z - 2728
                if z + .4 > cell_z and z - .4 < cell_z + .5:
                    tops.append(sy + .5)
                if z + .4 > cell_z + .5 and z - .4 < cell_z + 1:
                    tops.append(sy + 1)
            if z + .4 > 2808:
                tops.append(80)
            return max(tops)
        for z in STEPS:
            sy = z - 2728
            for zz, feet in ((z + .25, sy + .5), (z + .75, sy + 1)):
                for x in (X0 + .5, -5537.5, X1 + .5):
                    assert self.clear(x, walking_height(zz), zz), ('Stair headroom/collision', x, feet, zz)
                    stair_samples.append((x, feet, zz))
            for x in range(X0, X1 + 1):
                assert self.current((x, sy, z)) == state('stone_brick_stairs', facing='south', half='bottom', shape='straight', waterlogged='false')
        # Exact swept clearance over stair edges is tested at the higher of the
        # two surfaces, with 0.8 m horizontal footprint, including both landings.
        for step in range(1, 65):
            z = 2792 + step / 4
            feet = walking_height(z)
            # Conservative upward-rounded body prism clears all tread risers.
            assert self.clear(-5537.5, min(80, math.ceil(feet * 2) / 2), z), ('Swept stair centreline', feet, z)
        for z in range(2768, 2792):
            assert self.clear(-5537.5, 65, z + .5, width=2), ('Spine narrowed', z)
        for z in HOLE:
            assert all(self.name((x, y, z)) in AIR for x in range(X0, X1 + 1) for y in range(80, 89)), ('Covered hatch', z)
        # All original approaches plus each new loot case. Half-metre grid,
        # actual ZCraft FULL colliders, floor support, no jumping through clutter.
        start = (-5537.5, 65, 2792.5)
        targets = [(label, p) for label, p in self.targets if p[1] == 65]
        def clear(q):
            x, z = q[0] / 2, q[1] / 2
            return all(self.name((xx, 64, zz)) == 'minecraft:smooth_stone'
                       for xx in range(math.floor(x - .4 + EPS), math.ceil(x + .4 - EPS))
                       for zz in range(math.floor(z - .4 + EPS), math.ceil(z + .4 - EPS))) and self.clear(x, 65, z)
        origin = (round(start[0] * 2), round(start[2] * 2))
        assert clear(origin)
        parent = {}
        seen = {origin}
        todo = deque([origin])
        while todo:
            q = todo.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = q[0] + dx, q[1] + dz
                if -5554 * 2 < n[0] < -5522 * 2 and 2766 * 2 < n[1] <= 2792.5 * 2 and n not in seen and clear(n):
                    seen.add(n)
                    parent[n] = q
                    todo.append(n)
        self.routes = []
        for label, p in targets:
            q = round(p[0] * 2), round(p[2] * 2)
            assert q in seen, ('Approach blocked', label, p)
            path = [q]
            while path[-1] != origin:
                path.append(parent[path[-1]])
            self.routes.append(dict(target=label, prism=[.8, 1.9], points=[(x / 2, 65, z / 2) for x, z in reversed(path)]))
        # New exterior cases are connected to the south approach across the pad.
        for label, p in self.targets:
            if p[1] == 80:
                assert self.clear(*p), ('Apron case access', label, p)
        self.features['stair_samples'] = len(stair_samples)
        self.features['verified_interior_approaches'] = len(self.routes)
        self.features['new_registered_loot_props'] = sum(a.get('loot_registered', False) for a in self.cards)
        surveyed = [[p, self.view.block(p), self.view.entities.get(p)] for p in sorted(self.edits)]
        self.survey = hashlib.sha256(json.dumps(surveyed, sort_keys=True).encode()).hexdigest()
        if EXPECTED_SURVEY:
            assert self.survey == EXPECTED_SURVEY, ('World changed/already applied: resurvey', self.survey)
        self.layout.update(furniture=self.cards, routes=self.routes, changes=dict(self.features),
                           previous_layout=str(BASE), removed_signs=self.removed_signs,
                           hatch=dict(position=[-5538, 80, 2808], open=[5, 7], lid=[7, 9], stairs_width=5),
                           survey_sha256=self.survey, game_tested=False, acceptance='pending')
        return self

    def build(self):
        self.entrance()
        self.remove_signs_and_correct_archive()
        self.dressing()
        return self.validate()


def run(apply=False, *, plan_factory=Refinement, backup_prefix='b12-refinement-',
        expected_survey=EXPECTED_SURVEY, bounds=BOUNDS, entrance=(-5538, 80, 2808)):
    import msvcrt
    assert WORLD.resolve() == (INSTANCE / 'saves/projecty-world').resolve()
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            before = world_hashes(WORLD)
            template = INSTANCE / 'projecty/projecty-world'
            template_before = world_hashes(template)
            plan = plan_factory(WorldView(WORLD)).build()
            if expected_survey:
                assert plan.survey == expected_survey, ('Survey differs from reviewed plan', plan.survey)
            for key, root in plan.view.roots.items():
                raw = read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])], *key)[0]
                assert write_nbt(*read_nbt(raw)) == raw, ('NBT byte round-trip', key)
            BACKUPS.mkdir(exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='b12-refinement-stage-', dir=BACKUPS) as tmp:
                stage = Path(tmp)
                paths, chunks = stage_plan(plan, stage)
                halo = add_light_halo(plan, stage, paths, chunks)
                final_sha = {raw: digest(stage / Path(raw).name) for raw in paths}
                summary = dict(world=str(WORLD), bounds=bounds, entrance=entrance,
                               cells=len(plan.edits), block_entities=len(plan.bes), block_chunks=len(chunks),
                               light_only_chunks=len(halo), regions=sorted(paths), features=dict(plan.features),
                               survey_sha256=plan.survey, applied=False, game_tested=False)
                assert world_hashes(WORLD) == before, 'World changed while staging'
                assert world_hashes(template) == template_before, 'Character template changed externally'
                summary['unchanged_template_files_verified'] = len(template_before)
                if not apply:
                    print('B12_DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return summary
                assert expected_survey, 'Freeze and review the survey before applying'
                backup = BACKUPS / (backup_prefix + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                originals = {}
                for raw in sorted(paths):
                    path = Path(raw)
                    originals[raw] = digest(path)
                    assert path.read_bytes() == plan.view.regions[path]
                    target = backup / 'region' / path.name
                    target.parent.mkdir(exist_ok=True)
                    shutil.copy2(path, target)
                    assert digest(target) == originals[raw]
                journal = [dict(pos=p, before=plan.view.block(p), after=b,
                                before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                (backup / 'layout.json').write_text(json.dumps(plan.layout, indent=2, ensure_ascii=False), encoding='utf-8')
                summary.update(backup=str(backup), original_sha256=originals,
                               final_sha256=final_sha, world_files_before=before)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding='utf-8')
                replaced = []
                try:
                    assert world_hashes(WORLD) == before
                    for raw in sorted(paths):
                        assert digest(Path(raw)) == originals[raw]
                        # stage and world can live on different drives; prepare
                        # a same-directory file before each atomic replacement.
                        fd, local = tempfile.mkstemp(prefix='.b12-refinement-', suffix='.tmp', dir=Path(raw).parent)
                        os.close(fd)
                        try:
                            shutil.copy2(stage / Path(raw).name, local)
                            assert digest(Path(local)) == final_sha[raw]
                            os.replace(local, raw)
                            replaced.append(raw)
                        finally:
                            if Path(local).exists():
                                Path(local).unlink()
                    live = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert live.block(p) == b and live.entities.get(p) == plan.bes.get(p), ('Live verification', p)
                    after = world_hashes(WORLD)
                    changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert before.keys() == after.keys()
                    assert all(before[k] == v for k, v in after.items() if k not in changed)
                    assert all(digest(Path(raw)) == sha for raw, sha in final_sha.items())
                    assert world_hashes(template) == template_before, 'Character template changed externally'
                    summary.update(applied=True, unchanged_world_files_verified=len(after) - len(changed))
                    report.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding='utf-8')
                except BaseException:
                    for raw in replaced:
                        fd, local = tempfile.mkstemp(prefix='.b12-restore-', dir=Path(raw).parent)
                        os.close(fd)
                        try:
                            shutil.copy2(backup / 'region' / Path(raw).name, local)
                            os.replace(local, raw)
                        finally:
                            if Path(local).exists():
                                Path(local).unlink()
                        assert digest(Path(raw)) == originals[raw]
                    raise
                print('B12_APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items() if k != 'world_files_before'}, ensure_ascii=False), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
