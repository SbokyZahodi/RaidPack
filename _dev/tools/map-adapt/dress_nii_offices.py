"""Furnish the existing NII office at (-5064, 71, 2375), offline.

Dry-run is the default; --apply edits only STALCRAFT Zone. Existing architecture,
lighting, heightmaps and entities are preserved. Installed ZCraft models and
collision shapes determine the occupied cells. A checked region backup and
block journal are retained for rollback. Minecraft is never launched.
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
import struct
import tempfile
import time
import zlib
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

import smooth_terrain as terrain
from dress_agroprom import AIR, HORIZONTAL, Plan, WorldView, WORLD, digest
from nbtlib import get, get_list, read_nbt, set_value, write_nbt

BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
EPS = 1e-5


def intersects(a, b):
    return all(min(a[i + 3], b[i + 3]) - max(a[i], b[i]) > EPS for i in range(3))


def rotate(point, axis, degrees, origin, rescale=False):
    values = [point[i] - origin[i] for i in range(3)]
    angle = math.radians(degrees)
    co, si = math.cos(angle), math.sin(angle)
    i, j = {'x': (1, 2), 'y': (2, 0), 'z': (0, 1)}[axis]
    values[i], values[j] = co * values[i] - si * values[j], si * values[i] + co * values[j]
    if rescale:
        values[i] /= co
        values[j] /= co
    return [values[k] + origin[k] for k in range(3)]


class OfficePlan(Plan):
    def __init__(self, view):
        super().__init__(view)
        self.boxes = []
        self.rooms = Counter()
        self.current_room = ''
        self.models = {}

    def put(self, pos, block, entity=None):
        x, y, z = pos
        if not (-5072 <= x <= -5053 and 71 <= y <= 80 and 2349 <= z <= 2403):
            raise ValueError(f'Outside the selected building: {pos}')
        if pos in self.edits or get(self.view.block(pos), 'Name') not in AIR:
            raise ValueError(f'Occupied cell: {pos}')
        if pos in self.view.entities:
            raise ValueError(f'Existing block entity: {pos}')
        super_entity = copy.deepcopy(entity) if entity else None
        self.edits[pos] = block
        if super_entity:
            self.bes[pos] = super_entity

    def model(self, identifier):
        if identifier not in self.models:
            ns, path = identifier.split(':', 1)
            model = json.loads(self.jar.read(f'assets/{ns}/models/{path}.json'))
            if 'elements' not in model:
                model = self.model(model['parent'])
            self.models[identifier] = model
        return self.models[identifier]

    def visual_boxes(self, name, pos, facing):
        variant = json.loads(self.jar.read(
            f'assets/zcraft_decorations/blockstates/{name}.json'))['variants']['facing=' + facing]
        if isinstance(variant, list):
            raise ValueError('Random model variant is not supported')
        result = []
        for element in self.model(variant['model'])['elements']:
            corners = list(itertools.product(*zip(element['from'], element['to'])))
            if 'rotation' in element:
                r = element['rotation']
                corners = [rotate(c, r['axis'], r['angle'], r['origin'], r.get('rescale', False))
                           for c in corners]
            corners = [[v / 16 for v in c] for c in corners]
            # Minecraft blockstate Y rotation is clockwise when viewed from above.
            corners = [rotate(c, 'y', -variant.get('y', 0), [.5, .5, .5]) for c in corners]
            box = tuple(min(c[i] for c in corners) + pos[i] for i in range(3)) + tuple(
                max(c[i] for c in corners) + pos[i] for i in range(3))
            if all(box[i + 3] - box[i] > EPS for i in range(3)):
                result.append(box)
        return result

    def decor(self, name, pos, facing='north', *, tabletop=False):
        boxes = self.visual_boxes(name, pos, facing)
        for box in boxes:
            for q in itertools.product(*(range(math.floor(box[i] + EPS),
                                               math.ceil(box[i + 3] - EPS)) for i in range(3))):
                if get(self.view.block(q), 'Name') not in AIR:
                    raise ValueError(f'{name} visually intersects existing {get(self.view.block(q), "Name")} at {q}')
            for old_box, old_name, old_pos in self.boxes:
                if intersects(box, old_box):
                    raise ValueError(f'{name} {pos} overlaps {old_name} {old_pos}')
        if tabletop:
            # Tabletop props must touch an actual previously placed model surface.
            bottom = min(b[1] for b in boxes)
            supported = any(abs(b[4] - bottom) < .02 and
                            any(min(b[3], q[3]) - max(b[0], q[0]) > .1 and
                                min(b[5], q[5]) - max(b[2], q[2]) > .1 for q in boxes)
                            for b, _, _ in self.boxes)
            if not supported:
                raise ValueError(f'Unsupported tabletop prop: {name} {pos}')
        else:
            below = self.view.block((pos[0], pos[1] - 1, pos[2]))
            n = get(below, 'Name')
            if n in AIR or n.endswith('_stairs') or n.endswith('_pane'):
                raise ValueError(f'Unsupported furniture: {name} {pos} above {n}')
            if n.endswith('_slab') and get(get(below, 'Properties', {}), 'type') == 'bottom':
                raise ValueError(f'Furniture would float over a bottom slab: {pos}')
        # Default Block lighting: noOcclusion + a non-full local shape means
        # lightBlock=0; registry properties provide no light emission. Collision
        # proxies explicitly return lightBlock=0 and propagate skylight. Prove an
        # uncovered point in the anchor shape, so preserving light data is valid.
        local = self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']['shapes'].get('0', [])
        coords = [sorted({0., 1.} | {b[i] for b in local} | {b[i + 3] for b in local}) for i in range(3)]
        mid = [[(a + b) / 2 for a, b in zip(c, c[1:])] for c in coords]
        if not any(not any(all(b[i] <= p[i] <= b[i + 3] for i in range(3)) for b in local)
                   for p in itertools.product(*mid)):
            raise ValueError(f'Anchor is opaque; cannot preserve lighting: {name}')
        super().decor(name, pos, facing)
        self.anchors[-1]['room'] = self.current_room
        self.boxes.extend((b, name, pos) for b in boxes)
        self.rooms[self.current_room] += 1

    def room(self, label):
        self.current_room = label

    def desk(self, x, y, z, facing, chair_x, chair_z, *, abandoned=False):
        self.decor('dian_nao_zhuo', (x, y, z), facing)
        opposite = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east'}[facing]
        self.decor('sfz_daoxiadehongdengzi' if abandoned else 'sfz_dengzi',
                   (chair_x, y, chair_z), opposite)

    def furnish(self):
        self.room('Северная пристройка — общий офис')
        for z in (2352, 2356):
            self.desk(-5067, 71, z, 'east', -5065, z)
            self.desk(-5060, 71, z, 'west', -5062, z)
        for x, facing in ((-5067, 'east'), (-5060, 'west')):
            self.decor('sfz_wenjiangui', (x, 71, 2350), facing)

        self.room('Северная пристройка — обсуждение результатов')
        self.decor('sfz_zmzhuozi', (-5064, 71, 2364))
        for x in (-5065, -5063):
            self.decor('sfz_dengzi', (x, 71, 2362), 'south')
            self.decor('sfz_dengzi', (x, 71, 2366), 'north')
        for x, n in ((-5065, 'sfz_wenjian_34'), (-5064, 'sfz_gongwenbao'), (-5063, 'sfz_wenjian_33')):
            self.decor(n, (x, 72, 2364), tabletop=True)
        self.decor('sfz_huojiaman', (-5060, 71, 2363), 'west')
        self.decor('sfz_zhixiang', (-5067, 71, 2363))

        self.room('Первый этаж — кабинет сотрудников')
        for z in (2374, 2379):
            self.desk(-5055, 71, z, 'west', -5057, z)
        self.decor('sfz_wenjiangui', (-5055, 71, 2370), 'west')
        self.decor('sfz_huojiaman', (-5054, 71, 2381), 'west')
        self.decor('sfz_zhixiang', (-5058, 71, 2381))
        self.decor('sfz_daoxiadehongdengzi', (-5057, 71, 2371), 'east')
        self.decor('sfz_wenjian_35', (-5058, 71, 2380), 'south')

        self.room('Первый этаж — малая картотека')
        for z in (2370, 2372, 2374):
            self.decor('sfz_wenjiangui', (-5066, 71, z), 'east')
        self.decor('sfz_xiaowenjiangui', (-5063, 71, 2370), 'west')
        self.decor('sfz_zhixiang', (-5063, 71, 2374))
        self.decor('sfz_wenjian_33', (-5063, 71, 2372), 'east')

        self.room('Первый этаж — приёмная')
        self.decor('sfz_huojia', (-5071, 71, 2381), 'east')
        self.decor('sfz_hongsedengzi', (-5071, 71, 2373), 'east')
        self.decor('sfz_hongsedengzi', (-5071, 71, 2375), 'east')

        self.room('Второй этаж — обработка измерений')
        for z in (2373, 2378):
            self.desk(-5055, 74, z, 'west', -5057, z)
        self.decor('sfz_wenjiangui', (-5055, 74, 2371), 'west')
        self.decor('sfz_huojiaman', (-5055, 74, 2380), 'west')
        self.decor('sfz_zmzhuozi', (-5066, 74, 2373))
        self.decor('sfz_dengzi', (-5066, 74, 2371), 'south')
        self.decor('sfz_wenjian_34', (-5067, 75, 2373), tabletop=True)
        self.decor('sfz_gongwenbao', (-5066, 75, 2373), tabletop=True)
        self.decor('sfz_wenjian_35', (-5065, 75, 2373), tabletop=True)
        self.decor('sfz_wenjiangui', (-5070, 74, 2373), 'east')
        self.decor('sfz_wenjian_35', (-5068, 74, 2374), 'west')

        self.room('Третий этаж — кабинет заведующего')
        self.decor('sfz_zmzhuozi', (-5056, 78, 2374))
        self.decor('sfz_dengzi', (-5056, 78, 2376))
        self.decor('sfz_hongsedengzi', (-5057, 78, 2372), 'south')
        self.decor('sfz_hongsedengzi', (-5055, 78, 2372), 'south')
        self.decor('sfz_diannao', (-5056, 79, 2374), tabletop=True)
        self.decor('sfz_wenjian_34', (-5055, 79, 2374), tabletop=True)
        self.decor('sfz_wenjiangui', (-5055, 78, 2378), 'west')
        self.decor('sfz_xiaowenjiangui', (-5055, 78, 2380), 'west')

        self.room('Третий этаж — стол научной группы')
        self.decor('sfz_zmzhuozi', (-5067, 78, 2373))
        for x in (-5068, -5066):
            self.decor('sfz_dengzi', (x, 78, 2371), 'south')
        self.decor('sfz_wenjian_34', (-5068, 79, 2373), tabletop=True)
        self.decor('sfz_wenjian_35', (-5067, 79, 2373), tabletop=True)
        self.decor('sfz_gongwenbao', (-5066, 79, 2373), tabletop=True)

        self.room('Южная пристройка — архив')
        for z in (2395, 2397, 2399, 2401):
            self.decor('sfz_wenjiangui', (-5060, 71, z), 'west')
        for z in (2395, 2398, 2401):
            self.decor('sfz_huojiaman', (-5067, 71, z), 'east')
        self.decor('sfz_zmzhuozi', (-5064, 71, 2402))
        self.decor('sfz_dengzi', (-5064, 71, 2400), 'south')
        self.decor('sfz_wenjian_34', (-5065, 72, 2402), tabletop=True)
        self.decor('sfz_wenjian_35', (-5064, 72, 2402), tabletop=True)
        self.decor('sfz_gongwenbao', (-5063, 72, 2402), tabletop=True)
        self.decor('sfz_zhixiang', (-5067, 71, 2393))
        self.decor('sfz_wenjian_33', (-5066, 71, 2396), 'west')

    def validate(self):
        for x, y, z in self.edits:
            root = self.view.root(x, z)
            hm = get(root, 'Heightmaps')
            if not hm:
                raise ValueError('Missing original heightmaps')
            index = (z & 15) * 16 + (x & 15)
            for kind, (_, values) in hm.items():
                # 1.20.1 overworld: -64..319, heightmaps use 9-bit entries.
                height = terrain.unpack(values, 9)[index] - 64
                if y >= height:
                    raise ValueError(f'Furniture changes {kind} heightmap at {(x,y,z)}: {height}')
        # Explicit two-cell routes through both annexes and stair entry strips.
        routes = [(x, y, z) for y, xs, zs in (
            (71, range(-5064, -5062), range(2350, 2359)),
            (71, range(-5064, -5062), range(2394, 2400)),
            (74, range(-5071, -5054), range(2370, 2371)),
            (78, range(-5071, -5054), range(2370, 2371)))
            for x in xs for z in zs]
        for x, y, z in routes:
            if (x, y, z) in self.edits or (x, y + 1, z) in self.edits:
                raise ValueError(f'Blocked reserved passage: {(x,y,z)}')


def stage(plan):
    changes = defaultdict(set)
    for pos in plan.edits:
        changes[pos[0] // 16, pos[2] // 16].add(pos)
    roots = {}
    for chunk, positions in changes.items():
        original = plan.view.root(chunk[0] * 16, chunk[1] * 16)
        root = roots[chunk] = copy.deepcopy(original)
        for sec in get_list(root, 'sections'):
            sy = (get(sec, 'Y') + 128) % 256 - 128
            edits = [p for p in positions if p[1] // 16 == sy]
            if not edits:
                continue
            bs = get(sec, 'block_states')
            pal = get_list(bs, 'palette')
            ids = terrain.unpack(get(bs, 'data'), terrain.bits_for(len(pal))) if get(bs, 'data') else [0] * 4096
            for x, y, z in sorted(edits):
                block = plan.edits[x, y, z]
                if block not in pal:
                    pal.append(copy.deepcopy(block))
                ids[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] = pal.index(block)
            set_value(bs, 'data', 12, terrain.pack(ids, terrain.bits_for(len(pal))))
        entities = get_list(root, 'block_entities')
        entities.extend(copy.deepcopy(plan.bes[p]) for p in sorted(positions) if p in plan.bes)
        set_value(root, 'block_entities', 9, (10, entities))
    result = {}
    for path in sorted({Path(plan.view.originals[k][0]) for k in changes}):
        data = bytearray(plan.view.regions[path])
        for chunk in sorted(k for k in changes if Path(plan.view.originals[k][0]) == path):
            i = terrain.chunk_index(*chunk)
            old_entry = terrain.read_chunk_from_region(bytes(data), *chunk)
            rootname, before = read_nbt(old_entry[0])
            assert write_nbt(rootname, before) == old_entry[0], 'NBT is not lossless'
            payload = zlib.compress(write_nbt(rootname, roots[chunk]), 6)
            blob = struct.pack('>I', len(payload) + 1) + b'\x02' + payload
            old_offset = int.from_bytes(data[i * 4:i * 4 + 3], 'big')
            old_sectors = data[i * 4 + 3]
            needed = (len(blob) + 4095) // 4096
            if needed <= old_sectors:
                offset, count = old_offset, old_sectors
            else:
                assert len(data) % 4096 == 0
                offset, count = len(data) // 4096, needed
                data.extend(b'\x00' * (count * 4096))
            assert count <= 255 and offset < 2**24
            data[offset * 4096:(offset + count) * 4096] = blob.ljust(count * 4096, b'\x00')
            data[i * 4:i * 4 + 4] = (offset << 8 | count).to_bytes(4, 'big')
            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
        final = result[path] = bytes(data)
        rx, rz = map(int, path.name.split('.')[1:3])
        for i in range(1024):
            chunk = rx * 32 + (i & 31), rz * 32 + (i >> 5)
            a = terrain.read_chunk_from_region(plan.view.regions[path], *chunk)
            b = terrain.read_chunk_from_region(final, *chunk)
            if chunk in changes:
                verify_chunk(read_nbt(a[0])[1], read_nbt(b[0])[1], chunk, changes[chunk], plan)
            else:
                assert (a is None) == (b is None)
                if a:
                    assert a[1] == b[1], ('Untouched sector changed', chunk)
                assert plan.view.regions[path][i * 4:i * 4 + 4] == final[i * 4:i * 4 + 4]
                assert plan.view.regions[path][4096 + i * 4:4100 + i * 4] == final[4096 + i * 4:4100 + i * 4]
    return result, changes


def verify_chunk(before, after, chunk, positions, plan):
    ignored = {'sections', 'block_entities'}
    assert {k: v for k, v in before.items() if k not in ignored} == {
        k: v for k, v in after.items() if k not in ignored}, 'Chunk metadata changed'
    aa, bb = get_list(before, 'sections'), get_list(after, 'sections')
    assert len(aa) == len(bb)
    for a, b in zip(aa, bb):
        assert {k: v for k, v in a.items() if k != 'block_states'} == {
            k: v for k, v in b.items() if k != 'block_states'}, 'Section metadata/light changed'
        old, new = get(a, 'block_states'), get(b, 'block_states')
        if old == new:
            continue
        ap, bp = get_list(old, 'palette'), get_list(new, 'palette')
        ai = terrain.unpack(get(old, 'data'), terrain.bits_for(len(ap))) if get(old, 'data') else [0] * 4096
        bi = terrain.unpack(get(new, 'data'), terrain.bits_for(len(bp))) if get(new, 'data') else [0] * 4096
        sy = (get(a, 'Y') + 128) % 256 - 128
        for i in range(4096):
            pos = chunk[0] * 16 + (i & 15), sy * 16 + (i >> 8), chunk[1] * 16 + ((i >> 4) & 15)
            assert bp[bi[i]] == (plan.edits[pos] if pos in positions else ap[ai[i]]), ('Unexpected block', pos)
    existing = get_list(before, 'block_entities')
    added = [plan.bes[p] for p in sorted(positions) if p in plan.bes]
    assert get_list(after, 'block_entities') == existing + added, 'Block entities changed'


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = OfficePlan(WorldView(WORLD))
            try:
                plan.furnish()
                plan.validate()
                staged, chunks = stage(plan)
                summary = {'world': str(WORLD), 'applied': False, 'game_tested': False,
                           'visible_furniture': len(plan.anchors), 'collision_proxies': len(plan.bes),
                           'block_cells': len(plan.edits), 'chunks': len(chunks),
                           'rooms': dict(plan.rooms), 'palette': dict(Counter(a['id'] for a in plan.anchors)),
                           'regions': [str(p) for p in staged],
                           'validation': 'Models, support, reserved passages, collision cache, every edited cell, all unchanged chunks, entities, heightmaps and light arrays verified.'}
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return
                backup = BACKUPS / ('nii-offices-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir(parents=True)
                original = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
                for path in staged:
                    assert original[path] == hashlib.sha256(plan.view.regions[path]).hexdigest(), 'World changed'
                    shutil.copy2(path, backup / path.name)
                    assert digest(backup / path.name) == original[path]
                summary.update(backup=str(backup), original_sha256={str(p): original[p] for p in staged},
                               final_sha256={str(p): hashlib.sha256(data).hexdigest() for p, data in staged.items()},
                               anchors=plan.anchors)
                journal = [{'pos': p, 'before': plan.view.block(p), 'after': b,
                            'after_entity': plan.bes.get(p)} for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal, ensure_ascii=False).encode('utf-8')))
                receipt = backup / 'report.json'
                receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                pending = []
                replaced = []
                try:
                    for path, data in staged.items():
                        assert digest(path) == original[path]
                        fd, name = tempfile.mkstemp(prefix='.nii-stage-', suffix='.tmp', dir=path.parent)
                        pending.append(Path(name))
                        with os.fdopen(fd, 'wb') as stream:
                            stream.write(data)
                            stream.flush()
                            os.fsync(stream.fileno())
                        assert digest(Path(name)) == summary['final_sha256'][str(path)]
                        os.replace(name, path)
                        replaced.append(path)
                    final = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
                    assert final.keys() == original.keys(), 'Added/removed world files'
                    assert all(final[p] == sha for p, sha in original.items() if p not in staged), 'Other world files changed'
                    assert all(final[p] == summary['final_sha256'][str(p)] for p in staged)
                    summary['applied'] = True
                    summary['unchanged_world_files_verified'] = len(original) - len(staged)
                    receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == original[path]
                    raise
                finally:
                    for path in pending:
                        if path.exists():
                            path.unlink()
                print('APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items() if k != 'anchors'}, ensure_ascii=False), flush=True)
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
