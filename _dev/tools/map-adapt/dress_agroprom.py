"""Build six authored Agroprom service buildings offline, with ZCraft dressing.

Dry-run by default. Uses the existing world geometry, OS session lock, exact
installed ZCraft collision cache, staged region files and a recoverable backup.
Never starts Minecraft. Existing roads, trees, buildings and gameplay zones
are excluded; only the selected footprints and their small yards are edited.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import os
import shutil
import tempfile
import zipfile
from collections import Counter, defaultdict
from datetime import datetime
from pathlib import Path

import smooth_terrain as terrain
from nbtlib import get, get_list, read_nbt, set_value

INSTANCE = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft'
WORLD = INSTANCE / 'saves/STALCRAFT Zone'
BACKUPS = Path.home() / 'Documents/Project Y Backups'
AIR = {'minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'}
PLANTS = {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern',
          'minecraft:large_fern', 'minecraft:dead_bush', 'minecraft:snow'}
NATURAL = {'minecraft:' + n for n in terrain.NATURAL}
HORIZONTAL = {'north': 0, 'east': 1, 'south': 2, 'west': 3}
DIRECTION = {'north': 2, 'south': 3, 'west': 4, 'east': 5}
SPECS = [
    ('workshop', 'Ремонтная мастерская НИИ', -5225, 2284, 21, 15),
    ('warehouse', 'Склад снабжения совхоза', -5320, 2260, 17, 13),
    ('pump', 'Заброшенная насосная', -5521, 2569, 11, 9),
    ('medical', 'Полевой медпункт', -5406, 2530, 15, 11),
    ('bunkhouse', 'Бытовка сталкеров', -5008, 2690, 17, 11),
    ('farm', 'Хозяйственный двор старой фермы', -5441, 2265, 19, 13),
]


def state(name, **properties):
    if ':' not in name:
        name = 'minecraft:' + name
    result = {'Name': (8, name)}
    if properties:
        result['Properties'] = (10, {k: (8, str(v)) for k, v in properties.items()})
    return result


def packed_position(pos):
    x, y, z = pos
    value = ((x & 0x3ffffff) << 38) | ((z & 0x3ffffff) << 12) | (y & 0xfff)
    return value if value < 2**63 else value - 2**64


def unpacked_position(value):
    """ZCraft ModelShapeCache.packOffset uses three signed 21-bit fields."""
    value = int(value) & (2**64 - 1)
    values = ((value >> 42) & 0x1fffff, (value >> 21) & 0x1fffff, value & 0x1fffff)
    return tuple(v - 2**21 if v >= 2**20 else v for v in values)


def inside(x, z, points):
    odd = False
    for a, b in zip(points, points[1:] + points[:1]):
        if (a['z'] > z) != (b['z'] > z) and x < (
                (b['x'] - a['x']) * (z - a['z']) / (b['z'] - a['z']) + a['x']):
            odd = not odd
    return odd


class WorldView:
    def __init__(self, world):
        self.world = world
        self.regions = {}
        self.roots = {}
        self.originals = {}
        self.sections = {}
        self.entities = {}
        self.surfaces = {}
        self.zones = json.loads((world / 'project_y_zones.json').read_text(encoding='utf-8'))
        self.boundary = next(o for o in self.zones['objects'] if o['id'] == 'raid_boundary')
        self.exclusions = [o for o in self.zones['objects'] if o.get('kind') == 'region'
                           and o['id'] != 'raid_boundary']
        self.spawn = next(o['position'] for o in self.zones['objects']
                          if o['id'] == 'raid_spawn_north')

    def root(self, x, z):
        key = (x // 16, z // 16)
        if key not in self.roots:
            path = self.world / 'region' / f'r.{x // 512}.{z // 512}.mca'
            if path not in self.regions:
                self.regions[path] = path.read_bytes()
            entry = terrain.read_chunk_from_region(self.regions[path], *key)
            if entry is None:
                raise ValueError(f'Missing chunk {key}')
            root = read_nbt(entry[0])[1]
            if get(root, 'Status') != 'minecraft:full':
                raise ValueError(f'Chunk is not fully generated: {key}')
            self.roots[key] = root
            self.originals[key] = (str(path), entry[1])
            for be in get_list(root, 'block_entities'):
                self.entities[tuple(get(be, k) for k in ('x', 'y', 'z'))] = be
        return self.roots[key]

    def section(self, x, y, z):
        key = x // 16, y // 16, z // 16
        if key not in self.sections:
            root = self.root(x, z)
            sec = next((s for s in get_list(root, 'sections')
                        if (get(s, 'Y') + 128) % 256 - 128 == y // 16), None)
            if sec is None:
                raise ValueError(f'Missing section {key}')
            bs = get(sec, 'block_states')
            if bs is None:
                raise ValueError(f'Missing block states {key}')
            pal = get_list(bs, 'palette')
            raw = get(bs, 'data')
            ids = terrain.unpack(raw, terrain.bits_for(len(pal))) if raw else [0] * 4096
            self.sections[key] = sec, bs, pal, ids
        return self.sections[key]

    def block(self, pos):
        x, y, z = pos
        _, _, pal, ids = self.section(x, y, z)
        return pal[ids[(y & 15) * 256 + (z & 15) * 16 + (x & 15)]]

    def natural(self, pos):
        n = get(self.block(pos), 'Name')
        if n in NATURAL:
            return True
        if n.startswith('framedblocks:'):
            be = self.entities.get(pos, {})
            camo = get(be, 'camo', {})
            return get(get(camo, 'state', {}), 'Name') in NATURAL
        return False

    def surface(self, x, z):
        key = x // 16, z // 16
        if (x, z) not in self.surfaces:
            root = self.root(x, z)
            tops = {}
            for sec in sorted(get_list(root, 'sections'),
                              key=lambda s: (get(s, 'Y') + 128) % 256 - 128, reverse=True):
                sy = (get(sec, 'Y') + 128) % 256 - 128
                if sy < 0:
                    continue
                _, _, pal, ids = self.section(x, sy * 16, z)
                names = [get(v, 'Name') for v in pal]
                if all(n in AIR or n in PLANTS or n.endswith('_leaves') for n in names):
                    continue
                for i in range(4095, -1, -1):
                    q = key[0] * 16 + (i & 15), key[1] * 16 + ((i >> 4) & 15)
                    if q in tops:
                        continue
                    n = names[ids[i]]
                    if n in AIR or n in PLANTS or n.endswith('_leaves'):
                        continue
                    tops[q] = (sy * 16 + (i >> 8), n)
            self.surfaces.update(tops)
        return self.surfaces.get((x, z), (-999, 'missing'))

    def allowed(self, x, z):
        if not inside(x + .5, z + .5, self.boundary['points']):
            return False
        if abs(x - self.spawn['x']) <= 20 and abs(z - self.spawn['z']) <= 20:
            return False
        # Preserve the user-authored terrain reference and its surrounding space.
        if -5295 <= x <= -5254 and 2675 <= z <= 2711:
            return False
        for o in self.exclusions:
            lo, hi = o['min'], o['max']
            if lo['x'] - 8 <= x <= hi['x'] + 8 and lo['z'] - 8 <= z <= hi['z'] + 8:
                return False
        return True

    def find_site(self, spec):
        kind, label, tx, tz, width, depth = spec
        candidates = sorted(((dx, dz) for dx in range(-30, 31, 3)
                             for dz in range(-30, 31, 3)),
                            key=lambda q: q[0]**2 + q[1]**2)
        for dx, dz in candidates:
            x, z = tx + dx, tz + dz
            heights = []
            valid = True
            # Clear perimeter for model overhang, a service apron and entry stairs.
            for xx in range(x - 3, x + width + 3):
                for zz in range(z - 3, z + depth + 6):
                    if not self.allowed(xx, zz):
                        valid = False
                        break
                    y, n = self.surface(xx, zz)
                    if n not in NATURAL and not n.startswith('framedblocks:'):
                        valid = False
                        break
                    if not self.natural((xx, y, zz)):
                        valid = False
                        break
                    heights.append(y)
                if not valid:
                    break
            if not valid or max(heights) - min(heights) > 3:
                continue
            floor = max(self.surface(xx, zz)[0] for xx in range(x, x + width)
                        for zz in range(z, z + depth))
            # Canopy/branches must not be cut. Surface scan intentionally ignores leaves.
            for xx in range(x - 1, x + width + 1):
                for zz in range(z - 1, z + depth + 1):
                    for yy in range(self.surface(xx, zz)[0] + 1, floor + 10):
                        if get(self.block((xx, yy, zz)), 'Name') not in AIR | PLANTS:
                            valid = False
                            break
                    if not valid:
                        break
                if not valid:
                    break
            if valid:
                return dict(id=kind, label=label, x=x, y=floor, z=z,
                            width=width, depth=depth, ground_min=min(heights),
                            ground_max=max(heights))
        raise ValueError(f'No unobstructed gentle site near {label} ({tx}, {tz})')


class Plan:
    def __init__(self, view):
        self.view = view
        self.edits = {}
        self.bes = {}
        self.anchors = []
        self.sites = []
        self.jar = zipfile.ZipFile(INSTANCE / 'mods/Zcraft_Decorations-1.0.1.jar')
        self.shapes = json.loads(gzip.decompress(
            (INSTANCE / 'zcraft_decorations/shape_cache_v1.json.gz').read_bytes()))['entries']

    def put(self, pos, block, entity=None):
        if not self.view.allowed(pos[0], pos[2]):
            raise ValueError(f'Protected coordinate {pos}')
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = entity

    def current(self, pos):
        return self.edits.get(pos, self.view.block(pos))

    def decor(self, name, pos, facing='north'):
        variants = json.loads(self.jar.read(
            f'assets/zcraft_decorations/blockstates/{name}.json'))['variants']
        if f'facing={facing}' not in variants:
            raise ValueError(f'Invalid ZCraft facing for {name}')
        shape = self.shapes.get(f'{name}|{HORIZONTAL[facing]}|FULL')
        if shape is None:
            raise ValueError(f'No verified installed collision shape for {name}')
        cells = {unpacked_position(k) for k in shape['shapes']}
        # Also reserve the anchor even for a shape consisting entirely of overhang.
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            if get(self.current(q), 'Name') not in AIR:
                raise ValueError(f'Decor collision {name} at {q}: {get(self.current(q), "Name")}')
        for q in positions:
            if q == pos:
                self.put(q, state('zcraft_decorations:' + name, facing=facing))
            else:
                self.put(q, state('zcraft_decorations:collision_proxy'), {
                    'id': (8, 'zcraft_decorations:collision_proxy'),
                    'x': (3, q[0]), 'y': (3, q[1]), 'z': (3, q[2]),
                    'Origin': (4, packed_position(pos)), 'BlockName': (8, name),
                    'Facing': (1, DIRECTION[facing]),
                })
        self.anchors.append({'pos': pos, 'id': name, 'facing': facing,
                             'collision_cells': positions, 'fingerprint': shape['fingerprint']})

    def building(self, site):
        self.sites.append(site)
        x, y, z, w, d = (site[k] for k in ('x', 'y', 'z', 'width', 'depth'))
        kind = site['id']
        wooden = kind in {'bunkhouse', 'farm'}
        brick = kind in {'workshop', 'warehouse', 'farm'}
        wall = 'bricks' if brick else 'white_terracotta'
        if kind == 'bunkhouse':
            wall = 'spruce_planks'
        floor = 'spruce_planks' if wooden else 'smooth_stone'
        height = 5 if kind in {'workshop', 'warehouse'} else 4
        for a in range(w):
            for b in range(d):
                xx, zz = x + a, z + b
                ground = self.view.surface(xx, zz)[0]
                for yy in range(ground, y):
                    self.put((xx, yy, zz), state('mossy_cobblestone' if (a + b) % 7 == 0 else 'cobblestone'))
                self.put((xx, y, zz), state(floor if (a * 7 + b * 3) % 19 else
                                           ('oak_planks' if wooden else 'cracked_stone_bricks')))
                for h in range(1, height + 1):
                    outer = a in (0, w - 1) or b in (0, d - 1)
                    material = wall if outer else 'air'
                    if outer and h == 1:
                        material = 'mossy_stone_bricks'
                    elif outer and (a * 13 + b * 7 + h * 3) % 29 == 0:
                        material = 'cracked_stone_bricks'
                    self.put((xx, y + h, zz), state(material))
        # Low windows: irregular missing panes and open frames.
        for a in range(3, w - 2, 5):
            for b in (0, d - 1):
                for aa in (a, a + 1):
                    for h in (2, 3):
                        material = 'glass' if (aa + b + h) % 4 == 0 else 'air'
                        self.put((x + aa, y + h, z + b), state(material))
        for b in range(3, d - 2, 5):
            for a in (0, w - 1):
                for h in (2, 3):
                    self.put((x + a, y + h, z + b), state('air'))
        # Open double entrance; keep a 3-wide central route free of furniture.
        entry = w // 2
        for a in (entry, entry + 1):
            for h in (1, 2, 3):
                self.put((x + a, y + h, z + d - 1), state('air'))
        # Brick sheds have a concrete roof; rural buildings have pitched roofs.
        pitched = kind in {'warehouse', 'farm', 'bunkhouse'}
        for a in range(-1, w + 1):
            for b in range(-1, d + 1):
                roof_step = max(0, min(b, d - 1 - b)) if pitched else 0
                yy = y + height + 1 + roof_step // 2
                # A small broken corner exposes rafters rather than a repeated random grid.
                broken = kind in {'warehouse', 'farm'} and a < 4 and b < 3
                if not broken:
                    self.put((x + a, yy, z + b), state(
                        'stone_brick_slab' if pitched else 'stone_slab',
                        type='top' if roof_step % 2 else 'bottom', waterlogged='false'))
                if pitched and a in (0, w - 1):
                    for fill_y in range(y + height + 1, yy):
                        self.put((x + a, fill_y, z + b), state(wall))
        # Ceiling joists and a rain-stained chimney give each silhouette some age.
        for a in range(2, w - 1, 5):
            for b in range(1, d - 1):
                self.put((x + a, y + height, z + b), state('spruce_log', axis='z'))
        for h in range(height, height + 4):
            self.put((x + w - 3, y + h, z + 2), state('bricks'))
        self.put((x + w - 3, y + height + 4, z + 2), state('stone_brick_slab', type='bottom', waterlogged='false'))
        if kind in {'warehouse', 'workshop'}:
            # Loading canopy over the side of the apron, away from the entrance.
            for a in range(2, 7):
                for b in range(d, d + 4):
                    self.put((x + a, y + 4, z + b), state('spruce_slab', type='bottom', waterlogged='false'))
            for a in (2, 6):
                xx, zz = x + a, z + d + 3
                ground = self.view.surface(xx, zz)[0]
                for yy in range(ground + 1, y + 4):
                    self.put((xx, yy, zz), state('spruce_log', axis='y'))
        # Entry steps are fitted column by column to the preserved surrounding ground.
        for a in range(entry - 1, entry + 3):
            for b in range(d, d + 4):
                xx, zz = x + a, z + b
                ground = self.view.surface(xx, zz)[0]
                top = max(ground, y - (b - d))
                for yy in range(ground, top):
                    self.put((xx, yy, zz), state('cobblestone'))
                self.put((xx, top, zz), state('stone_brick_stairs', facing='north',
                         half='bottom', shape='straight', waterlogged='false'))
                for yy in range(top + 1, max(y + 3, ground + 3)):
                    self.put((xx, yy, zz), state('air'))
        self.dress(site)

    def dress(self, site):
        x, y, z, w, d = (site[k] for k in ('x', 'y', 'z', 'width', 'depth'))
        f = y + 1
        def prop(n, a, b, h=0, facing='north'):
            self.decor(n, (x + a, f + h, z + b), facing)
        def table(a, b, papers=True, supplies='sfz_dishangguantou_1'):
            prop('sfz_zhuozi', a, b)
            prop('sfz_dengzi', a, b + 2, facing='south')
            prop('sfz_wenjian_33' if papers else 'sfz_shouyinji', a, b, 1)
            prop(supplies, a + 1, b, 1)
        # The same materials recur, while furnishing clusters tell different stories.
        kind = site['id']
        if kind == 'workshop':
            table(3, 3)
            prop('sfz_gongjuxiang', 3, 6)
            prop('sfz_dianping', 4, 6)
            prop('sfz_fadianji', w - 5, 3)
            prop('sfz_youtong', w - 4, 5)
            prop('sfz_luntai', w - 6, 6)
            prop('sfz_huojia', w - 3, d - 4, facing='west')
            prop('sfz_zhixiang', w - 5, d - 3)
            # A vehicle bay/service trench suggested by different floor material.
            for a in range(8, 11):
                for b in range(2, 9):
                    self.put((x + a, y, z + b), state('polished_andesite'))
        elif kind == 'warehouse':
            table(3, 3)
            for a, b in [(w - 4, 3), (w - 4, 7), (3, d - 4)]:
                prop('sfz_huojia', a, b, facing='west')
            prop('sfz_muxiang', w - 7, 4)
            prop('sfz_zhixiang', w - 6, 7)
            prop('sfz_gongjuxiang', 3, d - 2)
        elif kind == 'pump':
            prop('sfz_fadianji', 3, 2)
            prop('sfz_dianping', 5, 4)
            prop('sfz_youtong', w - 3, 2)
            prop('sfz_gongjuxiang', 2, 5)
            # Masonry pump housing and pipework, tucked against the back wall.
            for a in range(3, w - 2):
                self.put((x + a, f + 2, z + 1), state('polished_andesite'))
        elif kind == 'medical':
            prop('sfz_tiejiachuang', 3, 2)
            prop('sfz_diaozhen', 5, 2)
            prop('sfz_yiliaoxiangzi', 2, 5)
            prop('sfz_sanluoyaopin', 3, 5)
            prop('sfz_yaojiazi', w - 4, 2)
            table(w - 5, d - 4, supplies='sfz_dakaideyiliaoxiang')
            # Faded medical cross above the entrance.
            for a, h in [(1, 2), (0, 3), (1, 3), (2, 3), (1, 4)]:
                self.put((x + w // 2 - 4 + a, y + h, z + d - 1), state('red_terracotta'))
        elif kind == 'bunkhouse':
            prop('sfz_tiejiachuang', 3, 2)
            prop('sfz_chuandian_1', 3, 6)
            prop('sfz_dengshanbao', 2, 4)
            prop('sfz_dimiandeyifu', 4, 8)
            table(w - 5, 3, False)
            prop('sfz_bingxiang', w - 3, d - 3, facing='west')
            prop('sfz_dishangguantou_1', w - 5, d - 3)
        elif kind == 'farm':
            table(3, 3)
            prop('sfz_huojia', w - 4, 2, facing='west')
            prop('sfz_muxiang', w - 7, 4)
            prop('sfz_gongjuxiang', w - 4, 6)
            prop('sfz_luntai', w - 6, d - 4)
            prop('sfz_youtong', w - 3, d - 3)
        prop('sfz_daoxiadehongdengzi', 2, d - 5)
        prop('sfz_laji_4', 1, d - 5)
        if kind in {'warehouse', 'farm'}:
            prop('sfz_yiduizhuantou', 2, 2)
        # Trash accumulates at the wall; the entrance and central route stay clear.
        for n, a, b in [('sfz_laji', 1, d - 3), ('sfz_lajidai', 2, d - 3),
                        ('sfz_dishangsanluodemuban', 1, d - 2),
                        ('sfz_dishangsanluodezhuantou', w - 2, d - 2)]:
            prop(n, a, b)
        # Outdoor maintenance cluster on its own low foundation.
        for a in (1, 2, 3):
            xx, zz = x + a, z + d + 1
            yy = self.view.surface(xx, zz)[0]
            self.put((xx, yy, zz), state('coarse_dirt'))
            for h in range(yy + 1, yy + 3):
                self.put((xx, h, zz), state('air'))
            self.decor(['sfz_youtong', 'sfz_lajidai', 'sfz_luntai'][a - 1], (xx, yy + 1, zz))

    def validate(self):
        # Original world changes are restricted to vegetation, air and natural ground.
        for pos, block in self.edits.items():
            old = get(self.view.block(pos), 'Name')
            if old not in AIR | PLANTS and not self.view.natural(pos):
                raise ValueError(f'Would replace existing structure/tree at {pos}: {old}')
            oldbe = self.view.entities.get(pos)
            if oldbe and not self.view.natural(pos):
                raise ValueError(f'Would remove existing block entity at {pos}')
        for a in self.anchors:
            anchor = tuple(a['pos'])
            assert get(self.edits[anchor], 'Name') == 'zcraft_decorations:' + a['id']
            for pos in a['collision_cells']:
                if pos != anchor:
                    assert get(self.edits[pos], 'Name') == 'zcraft_decorations:collision_proxy'
                    assert get(self.bes[pos], 'Origin') == packed_position(anchor)
        # Ensure all open doorways retain 2-block clearance across both columns.
        for s in self.sites:
            for a in (s['width'] // 2, s['width'] // 2 + 1):
                for h in (1, 2):
                    assert get(self.current((s['x'] + a, s['y'] + h,
                                             s['z'] + s['depth'] - 1)), 'Name') in AIR


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def verify_changed(before, after, chunk, allowed, expected, bes):
    ignore = {'sections', 'block_entities', 'Heightmaps', 'isLightOn'}
    assert {k: v for k, v in before.items() if k not in ignore} == {
        k: v for k, v in after.items() if k not in ignore}
    old = {get(s, 'Y'): s for s in get_list(before, 'sections')}
    new = {get(s, 'Y'): s for s in get_list(after, 'sections')}
    assert old.keys() == new.keys()
    for sy, a in old.items():
        b = new[sy]
        skip = {'block_states', 'BlockLight', 'SkyLight'}
        assert {k: v for k, v in a.items() if k not in skip} == {
            k: v for k, v in b.items() if k not in skip}
        aa, bb = get(a, 'block_states'), get(b, 'block_states')
        if aa == bb:
            continue
        ap, bp = get_list(aa, 'palette'), get_list(bb, 'palette')
        ai = terrain.unpack(get(aa, 'data'), terrain.bits_for(len(ap))) if get(aa, 'data') else [0] * 4096
        bi = terrain.unpack(get(bb, 'data'), terrain.bits_for(len(bp))) if get(bb, 'data') else [0] * 4096
        signed_y = (sy + 128) % 256 - 128
        for i in range(4096):
            pos = chunk[0] * 16 + (i & 15), signed_y * 16 + (i >> 8), chunk[1] * 16 + ((i >> 4) & 15)
            if pos in allowed:
                assert bp[bi[i]] == expected[pos], ('Incorrect saved block', pos)
            else:
                assert ap[ai[i]] == bp[bi[i]], ('Unexpected edit', pos)
    def entities(root):
        return {tuple(get(be, k) for k in ('x', 'y', 'z')): be
                for be in get_list(root, 'block_entities')}
    ae, be = entities(before), entities(after)
    assert {p: v for p, v in ae.items() if p not in allowed} == {
        p: v for p, v in be.items() if p not in allowed}
    assert {p: v for p, v in be.items() if p in allowed} == {
        p: v for p, v in bes.items() if p in allowed}


def stage_plan(plan, stage, compact_palette=False):
    v = plan.view
    changed = defaultdict(set)
    roots = {}
    for pos, block in plan.edits.items():
        x, y, z = pos
        key = x // 16, z // 16
        if key not in roots:
            roots[key] = copy.deepcopy(v.root(x, z))
        root = roots[key]
        changed[key].add(pos)
    for key, root in roots.items():
        section_edits = defaultdict(list)
        for pos in changed[key]:
            section_edits[pos[1] // 16].append(pos)
        for sec in get_list(root, 'sections'):
            sy = (get(sec, 'Y') + 128) % 256 - 128
            if sy not in section_edits:
                continue
            bs = get(sec, 'block_states')
            pal = get_list(bs, 'palette')
            ids = terrain.unpack(get(bs, 'data'), terrain.bits_for(len(pal))) if get(bs, 'data') else [0] * 4096
            for pos in section_edits[sy]:
                block = plan.edits[pos]
                if block not in pal:
                    pal.append(copy.deepcopy(block))
                x, y, z = pos
                ids[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] = pal.index(block)
            if compact_palette:
                # Drop unused states after replacements. Besides keeping NBT
                # small, this avoids ambiguous 11-bit storage inference in
                # readers which infer width from the long-array length.
                used=sorted(set(ids));remap={old:new for new,old in enumerate(used)}
                pal[:]=[pal[index] for index in used]
                ids=[remap[index] for index in ids]
            set_value(bs, 'data', 12, terrain.pack(ids, terrain.bits_for(len(pal))))
        entities = [be for be in get_list(root, 'block_entities')
                    if tuple(get(be, k) for k in ('x', 'y', 'z')) not in changed[key]]
        entities.extend(copy.deepcopy(plan.bes[p]) for p in changed[key] if p in plan.bes)
        set_value(root, 'block_entities', 9, (10, entities))
        root.pop('Heightmaps', None)
        set_value(root, 'isLightOn', 1, 0)
        for sec in get_list(root, 'sections'):
            sec.pop('BlockLight', None)
            sec.pop('SkyLight', None)
    paths = {v.originals[k][0] for k in changed}
    for original in paths:
        staged = stage / Path(original).name
        staged.write_bytes(v.regions[Path(original)])
    originals = {k: (str(stage / Path(v.originals[k][0]).name), v.originals[k][1]) for k in changed}
    data = {str(stage / Path(p).name): v.regions[Path(p)] for p in paths}
    terrain.rewrite_regions(str(stage), roots, originals, data, changed)
    # Validate every chunk, including byte preservation of all unedited chunks.
    for original in sorted(paths):
        staged_data = (stage / Path(original).name).read_bytes()
        rx, rz = map(int, Path(original).name.split('.')[1:3])
        for cx in range(rx * 32, rx * 32 + 32):
            for cz in range(rz * 32, rz * 32 + 32):
                a = terrain.read_chunk_from_region(v.regions[Path(original)], cx, cz)
                b = terrain.read_chunk_from_region(staged_data, cx, cz)
                if (cx, cz) in changed:
                    verify_changed(v.roots[cx, cz], read_nbt(b[0])[1], (cx, cz),
                                   changed[cx, cz], plan.edits, plan.bes)
                else:
                    assert (a is None) == (b is None)
                    if a:
                        assert a[1] == b[1], ('Unedited chunk bytes changed', cx, cz)
    return paths, changed


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            # Do not silently choose adjacent empty sites on a second invocation.
            # Rebuilding is permitted only after restoring all original regions.
            for receipt in BACKUPS.glob('*-before-agroprom-build/report.json'):
                previous = json.loads(receipt.read_text(encoding='utf-8'))
                if previous.get('world') != str(WORLD) or not previous.get('applied'):
                    continue
                restored = all(digest(Path(p)) == sha
                               for p, sha in previous['original_sha256'].items())
                if not restored:
                    raise RuntimeError(f'Agroprom build already applied; inspect {receipt}. '
                                       'Restore the original region files before rebuilding.')
            view = WorldView(WORLD)
            plan = Plan(view)
            for spec in SPECS:
                site = view.find_site(spec)
                print('SITE', json.dumps(site, ensure_ascii=False), flush=True)
                plan.building(site)
            plan.validate()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='agroprom-stage-', dir=BACKUPS) as temp:
                paths, chunks = stage_plan(plan, Path(temp))
                staged_hashes = {p: digest(Path(temp) / Path(p).name) for p in paths}
                summary = {'world': str(WORLD), 'sites': plan.sites,
                           'planned_block_positions': len(plan.edits),
                           'zcraft_anchors': len(plan.anchors), 'zcraft_collision_proxies': len(plan.bes),
                           'zcraft_palette': dict(Counter(a['id'] for a in plan.anchors)),
                           'chunks': len(chunks), 'region_files': sorted(paths),
                           'validation': 'All planned blocks, collision proxies, chunk metadata and untouched chunk bytes checked.',
                           'game_tested': False, 'applied': False}
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return summary
                stamp = datetime.now().strftime('%Y%m%d-%H%M%S')
                backup = BACKUPS / f'STALCRAFT Zone-{stamp}-before-agroprom-build'
                backup.mkdir()
                hashes = {str(p): digest(p) for p in WORLD.rglob('*')
                          if p.is_file() and p.name != 'session.lock'}
                for path in paths:
                    source = Path(path)
                    assert digest(source) == hashlib.sha256(view.regions[source]).hexdigest()
                    target = backup / source.relative_to(WORLD)
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == hashes[path]
                for name in ['level.dat', 'project_y_zones.json']:
                    shutil.copy2(WORLD / name, backup / name)
                journal = [{'pos': p, 'before': view.block(p), 'after': b,
                            'before_entity': view.entities.get(p), 'after_entity': plan.bes.get(p)}
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(
                    json.dumps(journal, ensure_ascii=False).encode('utf-8')))
                summary.update(backup=str(backup), original_sha256={p: hashes[p] for p in sorted(paths)})
                (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                try:
                    for path in sorted(paths):
                        assert digest(Path(path)) == hashes[path], 'World changed during staging'
                        os.replace(Path(temp) / Path(path).name, path)
                    final_hashes = {str(p): digest(p) for p in WORLD.rglob('*')
                                    if p.is_file() and p.name != 'session.lock'}
                    assert final_hashes.keys() == hashes.keys(), 'Unexpected added/removed world files'
                    assert all(final_hashes[p] == sha for p, sha in hashes.items() if p not in paths)
                    assert all(final_hashes[p] == sha for p, sha in staged_hashes.items())
                    summary.update(applied=True, final_sha256={p: final_hashes[p] for p in sorted(paths)})
                    (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / Path(path).relative_to(WORLD), path)
                        assert digest(Path(path)) == hashes[path]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply)
