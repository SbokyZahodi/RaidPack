"""Dress the abandoned warehouse approach in saves/projecty-world, offline.

Dry-run by default; --apply requires an exclusive world lock. No game is
started. Retains a checked region backup and block journal for rollback.
Only empty cells above the existing apron are written; the facade, terrain,
zones, entities and protected character template are never edited.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import itertools
import json
import math
import os
import shutil
import tempfile
import time
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (
    AIR, DIRECTION, HORIZONTAL, INSTANCE, WorldView, digest, packed_position,
    stage_plan, state, unpacked_position,
)
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-5497, -5448, 2162, 2209)
EPS = 1e-5
WALK_THROUGH = AIR | {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern',
                      'minecraft:large_fern', 'minecraft:dead_bush'}


class WarehousePlan(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()

    def put(self, pos, block, entity=None):
        x, y, z = pos
        if not (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]
                and 73 <= y <= 79):
            raise ValueError(f'Outside warehouse approach: {pos}')
        if pos in self.edits or get(self.view.block(pos), 'Name') not in AIR:
            raise ValueError(f'Occupied cell: {pos}')
        if pos in self.view.entities:
            raise ValueError(f'Existing block entity: {pos}')
        self.edits[pos] = block
        if entity:
            self.bes[pos] = entity

    def decor(self, name, pos, facing='south'):
        """Validate visible geometry and install the exact cached collision cells.

        Some existing decorative models protrude < 1/16 block into their
        supporting floor. That small contact is permitted; existing full floor
        blocks already supply the below-ground collision. No terrain is removed.
        """
        boxes = self.visual_boxes(name, pos, facing)
        bottom = min(b[1] for b in boxes)
        if not (72.935 <= bottom <= 73.065):
            raise ValueError(f'Model is not on the apron: {name} {pos} {bottom}')
        grounded = False
        for box in boxes:
            for q in itertools.product(*(range(math.floor(box[i] + EPS),
                                                math.ceil(box[i + 3] - EPS)) for i in range(3))):
                n = get(self.current(q), 'Name')
                if q[1] == 72:
                    if n in AIR or n.startswith('framedblocks:'):
                        raise ValueError(f'Unsupported model foot: {name} {q}')
                    continue
                if n not in AIR:
                    raise ValueError(f'Model intersects {n}: {name} {q}')
            if abs(box[1] - bottom) < .065:
                for x in range(math.floor(box[0] + EPS), math.ceil(box[3] - EPS)):
                    for z in range(math.floor(box[2] + EPS), math.ceil(box[5] - EPS)):
                        n = get(self.view.block((x, 72, z)), 'Name')
                        if n in AIR or n.startswith('framedblocks:'):
                            raise ValueError(f'Unsupported model: {name} {(x,z)}')
                        grounded = True
            for old, old_name, old_pos in self.boxes:
                if intersects(box, old):
                    raise ValueError(f'{name} {pos} overlaps {old_name} {old_pos}')
        if not grounded:
            raise ValueError(f'No ground contact: {name} {pos}')
        # Read the actual installed state variant and collision fingerprint.
        variants = json.loads(self.jar.read(
            f'assets/zcraft_decorations/blockstates/{name}.json'))['variants']
        if f'facing={facing}' not in variants:
            raise ValueError(f'Unsupported facing: {name} {facing}')
        shape = self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        cells = {unpacked_position(k) for k in shape['shapes']} | {(0, 0, 0)}
        positions = []
        for dx, dy, dz in sorted(cells):
            q = pos[0] + dx, pos[1] + dy, pos[2] + dz
            if q[1] < 73:
                n = get(self.view.block(q), 'Name')
                if q[1] != 72 or n in AIR or n.startswith('framedblocks:'):
                    raise ValueError(f'Unsupported below-ground collision: {name} {q}')
                continue
            positions.append(q)
            if q == pos:
                self.put(q, state('zcraft_decorations:' + name, facing=facing))
            else:
                self.put(q, state('zcraft_decorations:collision_proxy'), {
                    'id': (8, 'zcraft_decorations:collision_proxy'),
                    'x': (3, q[0]), 'y': (3, q[1]), 'z': (3, q[2]),
                    'Origin': (4, packed_position(pos)), 'BlockName': (8, name),
                    'Facing': (1, DIRECTION[facing]),
                })
        self.anchors.append(dict(id=name, pos=pos, facing=facing,
                                 collision_cells=positions, fingerprint=shape['fingerprint']))
        self.boxes.extend((b, name, pos) for b in boxes)

    def masonry(self, x, y, z):
        n = ('mossy_stone_bricks' if (x * 7 + z * 3 + y) % 9 == 0 else
             'cracked_stone_bricks' if (x * 3 + z + y) % 5 == 0 else 'stone_bricks')
        self.put((x, y, z), state(n))

    def guardhouse(self):
        # Small concrete guard room, west doorway, open south/east embrasures.
        for x in range(-5461, -5455):
            for z in range(2189, 2196):
                if self.view.surface(x, z)[0] != 72:
                    raise ValueError('Guardhouse footprint is not level')
                outer = x in (-5461, -5456) or z in (2189, 2195)
                if outer:
                    for y in range(73, 77):
                        door = x == -5461 and z in (2191, 2192) and y <= 75
                        window = ((z == 2195 and x in (-5459, -5458)) or
                                  (x == -5456 and z in (2191, 2192))) and y in (74, 75)
                        broken = x >= -5457 and z >= 2194 and y >= 75
                        if not (door or window or broken):
                            self.masonry(x, y, z)
                # Missing southeast roof corner; weathered overhang survives.
                if not (x >= -5458 and z >= 2193):
                    self.put((x, 77, z), state('stone_slab', type='bottom', waterlogged='false'))
        self.features['ruined_guardhouse'] += 1
        self.decor('sfz_dengzi', (-5457, 73, 2190), 'west')
        self.decor('sfz_wenjian_33', (-5458, 73, 2193), 'south')

    def fighting_position(self, x, z):
        # Three bag sections face the approach; short wings leave a rear exit.
        for dx in (0, 3, 6):
            self.decor('sfz_sha_qiang', (x + dx, 73, z), 'south')
        for dx in (0, 6):
            self.decor('sfz_sha_qiang', (x + dx, 73, z - 3), 'east' if dx == 0 else 'west')
        self.decor('sfz_wuqimuxiang', (x + 10, 73, z - 3), 'south')
        self.features['sandbag_fighting_position'] += 1

    def fence(self, x, runs):
        for lo, hi in runs:
            for z in range(lo, hi + 1):
                if self.view.surface(x, z)[0] != 72:
                    raise ValueError(f'Uneven fence footing: {(x,z)}')
                post = z in (lo, hi) or (z - lo) % 6 == 0
                if post:
                    for y in range(73, 76):
                        self.masonry(x, y, z)
                    self.put((x, 76, z), state('stone_brick_slab', type='bottom', waterlogged='false'))
                else:
                    for y in (73, 74):
                        self.put((x, y, z), state('iron_bars', north=str(z > lo).lower(),
                            south=str(z < hi).lower(), east='false', west='false', waterlogged='false'))
        self.features['broken_fence_side'] += 1

    def build(self):
        self.guardhouse()
        self.fighting_position(-5490, 2175)
        self.fighting_position(-5466, 2172)
        self.fence(-5494, [(2185, 2193), (2198, 2205)])
        self.fence(-5450, [(2180, 2186), (2198, 2205)])

        # Outer row has an east opening. Inner row has a west opening: no
        # uninterrupted vehicle approach, but a broad pedestrian route remains.
        for x in (-5491, -5488, -5485, -5482, -5479, -5476, -5473, -5470, -5467,
                  -5455, -5452):
            self.decor('sfz_shitouluzhang', (x, 73, 2201), 'south')
        for x in (-5478, -5475, -5472, -5469, -5466, -5463, -5460, -5457, -5454):
            self.decor('sfz_luzhang', (x, 73, 2181), 'south')
        self.features['staggered_concrete_barrier_row'] = 2

        for x, z, facing in [(-5490, 2195, 'south'), (-5484, 2206, 'east'),
                             (-5464, 2205, 'west'), (-5455, 2206, 'south'),
                             (-5489, 2181, 'east'), (-5457, 2179, 'west')]:
            self.decor('sfz_tieluzhang', (x, 73, z), facing)
        self.features['steel_hedgehog'] = 6
        self.decor('sfz_stopbiaozhi', (-5468, 74, 2202), 'south')

        # Empty supplies and a spilled fuel can; these are decorative blocks.
        for x, z in [(-5484, 2166), (-5458, 2164), (-5454, 2192)]:
            self.decor('sfz_youtong', (x, 73, z), 'south')
        self.decor('sfz_dishangdeqiyoutong', (-5453, 73, 2194), 'west')
        self.decor('sfz_csfanbuxiang', (-5487, 73, 2165), 'east')
        self.decor('sfz_wuqimuxiang', (-5460, 73, 2177), 'east')

    def validate_routes(self):
        # Ground-level 2x2 footprints with two blocks of headroom: conservative
        # static reachability, including collision proxies and model overhangs.
        def clear(x, z):
            for dx, dz in itertools.product((0, 1), repeat=2):
                floor = get(self.view.block((x + dx, 72, z + dz)), 'Name')
                if floor not in {'minecraft:grass_block', 'minecraft:stone', 'minecraft:cobblestone',
                                 'minecraft:mossy_cobblestone', 'minecraft:chiseled_stone_bricks',
                                 'minecraft:obsidian'}:
                    return False
                for y in (73, 74):
                    if get(self.current((x + dx, y, z + dz)), 'Name') not in WALK_THROUGH:
                        return False
                cell = (x + dx, 73, z + dz, x + dx + 1, 75, z + dz + 1)
                if any(intersects(cell, b) for b, _, _ in self.boxes):
                    return False
            return True
        start, end = (-5474, 2208), (-5475, 2157)
        targets = {end, (-5488, 2172), (-5464, 2169), (-5460, 2192)}
        queue, visited = deque([start]), {start}
        parent = {}
        assert clear(*start) and clear(*end), 'Approach or entrance obstructed'
        while queue:
            p = queue.popleft()
            if targets <= visited:
                break
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                q = p[0] + dx, p[1] + dz
                if (-5496 <= q[0] <= -5450 and 2157 <= q[1] <= 2208
                        and q not in visited and clear(*q)):
                    visited.add(q)
                    parent[q] = p
                    queue.append(q)
        assert targets <= visited, f'No two-block-wide access to {targets - visited}'
        self.route = [end]
        while self.route[-1] != start:
            self.route.append(parent[self.route[-1]])

    def validate(self):
        self.validate_routes()
        # New full blocks must be supported; no floating barrier/fence/roof.
        for (x, y, z), block in self.edits.items():
            if get(block, 'Name').startswith('minecraft:') and y == 73:
                assert get(self.view.block((x, 72, z)), 'Name') not in AIR
        assert all(get(self.view.block(p), 'Name') in AIR for p in self.edits)


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def refresh_chunk_timestamps(path, chunks):
    """Refresh only edited chunk timestamps, so incremental map readers see them."""
    before = path.read_bytes()
    data = bytearray(before)
    stamp = int(time.time()).to_bytes(4, 'big')
    indices = {terrain.chunk_index(cx, cz) for cx, cz in chunks}
    for i in indices:
        data[4096 + i * 4:4100 + i * 4] = stamp
    assert data[:4096] == before[:4096] and data[8192:] == before[8192:]
    for i in set(range(1024)) - indices:
        assert data[4096 + i * 4:4100 + i * 4] == before[4096 + i * 4:4100 + i * 4]
    path.write_bytes(data)


def run(apply=False):
    import msvcrt
    # Lock exactly the Java session.lock byte range; a live game must refuse us.
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = WarehousePlan(WorldView(WORLD))
            try:
                plan.build()
                plan.validate()
                for cx, cz in {(x // 16, z // 16) for x, _, z in plan.edits}:
                    path = Path(plan.view.originals[cx, cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, 'Original chunk NBT is not lossless'
                BACKUPS.mkdir(exist_ok=True, parents=True)
                with tempfile.TemporaryDirectory(prefix='warehouse-stage-', dir=BACKUPS) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage)
                    for raw in paths:
                        chunks = [c for c in changes if plan.view.originals[c][0] == raw]
                        refresh_chunk_timestamps(stage / Path(raw).name, chunks)
                    summary = dict(world=str(WORLD), applied=False, game_tested=False,
                        blocks=len(plan.edits), decor=len(plan.anchors),
                        collision_proxies=len(plan.bes), chunks=len(changes),
                        features=dict(plan.features), palette=dict(Counter(a['id'] for a in plan.anchors)),
                        region_files=sorted(paths), route_width=2, route_steps=len(plan.route),
                        validation='Every edited cell, untouched chunks, original block entities, '
                        'metadata, model intersections, ground support and a 2x2 route verified. '
                        'Changed chunk heightmaps and lighting invalidated for regeneration.')
                    if not apply:
                        print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                        return
                    original = world_hashes()
                    backup = BACKUPS / ('warehouse-defenses-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                    backup.mkdir()
                    for raw in paths:
                        path = Path(raw)
                        assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest(), 'World changed'
                        shutil.copy2(path, backup / path.name)
                        assert digest(backup / path.name) == digest(path)
                    summary.update(backup=str(backup),
                        original_sha256={raw: digest(Path(raw)) for raw in paths},
                        final_sha256={raw: digest(stage / Path(raw).name) for raw in paths},
                        anchors=plan.anchors, route=plan.route)
                    journal = [dict(pos=p, before=plan.view.block(p), after=b,
                                    after_entity=plan.bes.get(p)) for p, b in sorted(plan.edits.items())]
                    (backup / 'block-journal.json.gz').write_bytes(gzip.compress(
                        json.dumps(journal, ensure_ascii=False).encode('utf-8')))
                    receipt = backup / 'report.json'
                    receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                    replaced, pending = [], []
                    try:
                        for raw in sorted(paths):
                            path = Path(raw)
                            assert digest(path) == summary['original_sha256'][raw]
                            fd, name = tempfile.mkstemp(prefix='.warehouse-', suffix='.tmp', dir=path.parent)
                            pending.append(Path(name))
                            with os.fdopen(fd, 'wb') as stream:
                                stream.write((stage / path.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name, path)
                            replaced.append(path)
                        final = world_hashes()
                        changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                        assert original.keys() == final.keys(), 'World file list changed'
                        assert all(final[k] == v for k, v in original.items() if k not in changed)
                        assert all(digest(Path(raw)) == sha for raw, sha in summary['final_sha256'].items())
                        summary.update(applied=True, unchanged_world_files_verified=len(final) - len(paths))
                        receipt.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                    except BaseException:
                        for path in replaced:
                            shutil.copy2(backup / path.name, path)
                            assert digest(path) == summary['original_sha256'][str(path)]
                        raise
                    finally:
                        for path in pending:
                            if path.exists():
                                path.unlink()
                    print('APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items()
                        if k not in ('anchors', 'route')}, ensure_ascii=False), flush=True)
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
