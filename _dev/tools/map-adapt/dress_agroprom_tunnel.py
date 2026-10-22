"""Furnish the existing low tunnel in saves/projecty-world as a stalker refuge.

Dry-run by default; --apply holds session.lock, stages and verifies regions,
and retains the original region plus an exact journal. Never starts Minecraft.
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
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, DIRECTION, HORIZONTAL, INSTANCE, WorldView,
    digest, packed_position, stage_plan, state, unpacked_position)
from dress_nii_offices import OfficePlan, intersects
from fortify_military_warehouse import refresh_chunk_timestamps
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path.home() / 'Documents/Project Y Backups'
EPS = 1e-5


class TunnelPlan(OfficePlan):
    def put(self, pos, block, entity=None):
        x, y, z = pos
        if not (-5074 <= x <= -5050 and 64 <= y <= 66 and 2622 <= z <= 2635):
            raise ValueError(('Outside tunnel bounds', pos))
        if pos in self.edits or get(self.view.block(pos), 'Name') not in AIR:
            raise ValueError(('Occupied cell', pos))
        if pos in self.view.entities:
            raise ValueError(('Existing block entity', pos))
        self.edits[pos] = block
        if entity:
            self.bes[pos] = entity

    def decor(self, name, pos, facing='south'):
        """Validate visible geometry and install the exact cached collision cells.

        The mattress fabric protrudes 0.076 block into its supporting floor.
        This model contact is permitted; existing full floor
        blocks already supply the below-ground collision. No terrain is removed.
        """
        boxes = self.visual_boxes(name, pos, facing)
        bottom = min(b[1] for b in boxes)
        if not (63.91 <= bottom <= 64.065):
            raise ValueError(f'Model is not on the tunnel floor: {name} {pos} {bottom}')
        grounded = False
        for box in boxes:
            for q in itertools.product(*(range(math.floor(box[i] + EPS),
                                                math.ceil(box[i + 3] - EPS)) for i in range(3))):
                n = get(self.current(q), 'Name')
                if q[1] == 63:
                    if n in AIR or n.startswith('framedblocks:'):
                        raise ValueError(f'Unsupported model foot: {name} {q}')
                    continue
                if n not in AIR:
                    raise ValueError(f'Model intersects {n}: {name} {q}')
            if abs(box[1] - bottom) < .065:
                for x in range(math.floor(box[0] + EPS), math.ceil(box[3] - EPS)):
                    for z in range(math.floor(box[2] + EPS), math.ceil(box[5] - EPS)):
                        n = get(self.view.block((x, 63, z)), 'Name')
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
            if q[1] < 64:
                n = get(self.view.block(q), 'Name')
                if q[1] != 63 or n in AIR or n.startswith('framedblocks:'):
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

    def build(self):
        # The three sleeping places face the main aisle, with belongings beside
        # the heads. The low natural stone roof and both passage walls remain.
        for x, pack in [(-5073, 'sfz_lvsebeibao'),
                        (-5069, 'sfz_heisebeibao'),
                        (-5065, 'sfz_dengshanbao')]:
            self.decor('sfz_chuangdian_2', (x, 64, 2623), 'south')
            self.decor(pack, (x + 1, 64, 2622), 'north')
        # Communal corner, away from the entrance and the sleeping gear.
        self.decor('sfz_gouhuo', (-5061, 64, 2622), 'north')
        self.decor('sfz_dengzi', (-5063, 64, 2623), 'east')
        self.decor('sfz_dishangguantou_1', (-5060, 64, 2623), 'north')
        self.decor('sfz_shuipinglaji', (-5062, 64, 2622), 'east')
        self.decor('sfz_zhuangmanshuilanzi', (-5059, 64, 2622), 'north')
        # Supplies are stowed against the rear wall; the centre stays clear.
        self.decor('sfz_dishangyiliaobao', (-5073, 64, 2626), 'north')
        self.decor('sfz_dianping', (-5069, 64, 2626), 'north')
        self.decor('sfz_dishangguantou_2', (-5065, 64, 2626), 'north')
        self.decor('sfz_shuipinglaji', (-5071, 64, 2626), 'south')
        self.decor('sfz_sanluodebaozhi', (-5067, 64, 2625), 'east')
        # A hastily dropped pack just inside the concrete mouth is visible
        # from outside; it occupies the edge rather than the diagonal aisle.
        self.decor('sfz_heisebeibao', (-5053, 64, 2633), 'south')
        for p in [(-5070, 66, 2622), (-5059, 66, 2624)]:
            assert get(self.view.block((p[0], 67, p[2])), 'Name') in {
                'minecraft:stone', 'minecraft:cobblestone', 'minecraft:mossy_cobblestone'}
            self.put(p, state('lantern', hanging='true', waterlogged='false'))
            self.boxes.append(((p[0]+.3125, p[1]+.4375, p[2]+.3125,
                                p[0]+.6875, p[1]+1, p[2]+.6875), 'lantern', p))
        self.validate_routes()
        # Confirm the unchanged solid ceiling above the living aisle.
        self.roof_columns = []
        for x in range(-5073, -5058):
            for z in (2624, 2625):
                assert get(self.view.block((x, 67, z)), 'Name') in {
                    'minecraft:stone', 'minecraft:cobblestone', 'minecraft:mossy_cobblestone',
                    'minecraft:quartz_block'}
                self.roof_columns.append((x, 67, z))

    def validate_routes(self):
        # Swept .8 x 1.9 m player prism, sampled every .25 m; diagonal corridor
        # geometry and installed collision boxes are included. This is an
        # offline geometry check, not a claim about live physics or blowouts.
        collision = []
        for a in self.anchors:
            shape = self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for packed, boxes in shape['shapes'].items():
                offset = unpacked_position(packed)
                for box in boxes:
                    collision.append(tuple(box[i] + a['pos'][i % 3] + offset[i % 3]
                                           for i in range(6)))
        collision += [b for b, _, _ in self.boxes]

        def clear(q):
            x, z = q[0] / 4, q[1] / 4
            box = (x-.4, 64, z-.4, x+.4, 65.9, z+.4)
            for xx in range(math.floor(x-.4+EPS), math.ceil(x+.4-EPS)):
                for zz in range(math.floor(z-.4+EPS), math.ceil(z+.4-EPS)):
                    if get(self.view.block((xx, 63, zz)), 'Name') not in {
                        'minecraft:stone', 'minecraft:cobblestone', 'minecraft:mossy_cobblestone'}:
                        return False
                    for yy in (64, 65):
                        if get(self.view.block((xx, yy, zz)), 'Name') not in AIR:
                            return False
            return not any(intersects(box, b) for b in collision)

        start = (-5052 * 4, 2633 * 4)
        targets = {(-5072*4, 2625*4), (-5068*4, 2625*4), (-5064*4, 2625*4),
                   (-5060*4, 2625*4)}
        queue, visited, parent = deque([start]), {start}, {}
        assert clear(start), 'Entrance is obstructed'
        while queue and not targets <= visited:
            p = queue.popleft()
            for dx, dz in ((1,0),(-1,0),(0,1),(0,-1)):
                q = p[0]+dx, p[1]+dz
                if (-5074*4 <= q[0] <= -5050*4 and 2622*4 <= q[1] <= 2635*4
                        and q not in visited and clear(q)):
                    visited.add(q)
                    parent[q] = p
                    queue.append(q)
        assert targets <= visited, ('No access to living area', targets-visited)
        self.routes = []
        for target in sorted(targets):
            route = [target]
            while route[-1] != start:
                route.append(parent[route[-1]])
            self.routes.append([(x/4, 64, z/4) for x,z in reversed(route)])


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = TunnelPlan(WorldView(WORLD))
            try:
                plan.build()
                for cx, cz in {(x//16,z//16) for x,_,z in plan.edits}:
                    path = Path(plan.view.originals[cx,cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, 'NBT roundtrip is not lossless'
                BACKUPS.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix='tunnel-stage-', dir=BACKUPS) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage)
                    for raw in paths:
                        refresh_chunk_timestamps(stage/Path(raw).name,
                            [c for c in changes if plan.view.originals[c][0] == raw])
                    summary = dict(world=str(WORLD), applied=False, game_tested=False,
                        entrance=[-5052,64,2633], living_area=[-5066,64,2624],
                        blocks=len(plan.edits), decor=len(plan.anchors),
                        block_entities=len(plan.bes), chunks=len(changes),
                        palette=dict(Counter(a['id'] for a in plan.anchors)),
                        route_prism=[.8,1.9], roof_columns=len(plan.roof_columns),
                        validation='Model bounds, contact with floor, cached collisions, routes, '
                        'ceiling, NBT, unchanged cells and untouched chunk bytes verified; '
                        'heightmaps and lighting invalidated for recalculation.')
                    if not apply:
                        print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                        return summary
                    original = world_hashes()
                    backup = BACKUPS / ('smooth-tunnel-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                    backup.mkdir()
                    for raw in paths:
                        path = Path(raw)
                        assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest(), 'World changed'
                        shutil.copy2(path, backup/path.name)
                        assert digest(backup/path.name) == digest(path)
                    summary.update(backup=str(backup),
                        original_sha256={raw:digest(Path(raw)) for raw in paths},
                        final_sha256={raw:digest(stage/Path(raw).name) for raw in paths},
                        anchors=plan.anchors, routes=plan.routes)
                    journal = [dict(pos=p, before=plan.view.block(p), after=b,
                        before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                        for p,b in sorted(plan.edits.items())]
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    receipt = backup/'report.json'
                    receipt.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                    replaced, pending = [], []
                    try:
                        for raw in sorted(paths):
                            path = Path(raw)
                            assert digest(path) == summary['original_sha256'][raw]
                            fd, name = tempfile.mkstemp(prefix='.tunnel-', suffix='.tmp', dir=path.parent)
                            pending.append(Path(name))
                            with os.fdopen(fd,'wb') as stream:
                                stream.write((stage/path.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name,path)
                            replaced.append(path)
                        actual = WorldView(WORLD)
                        for p,b in plan.edits.items():
                            assert actual.block(p) == b
                            assert actual.entities.get(p) == plan.bes.get(p)
                        final = world_hashes()
                        changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                        assert final.keys() == original.keys()
                        assert all(final[k] == v for k,v in original.items() if k not in changed)
                        assert all(digest(Path(raw)) == sha for raw,sha in summary['final_sha256'].items())
                        summary.update(applied=True, unchanged_world_files_verified=len(final)-len(paths))
                        receipt.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                    except BaseException:
                        for path in replaced:
                            shutil.copy2(backup/path.name,path)
                            assert digest(path) == summary['original_sha256'][str(path)]
                        raise
                    finally:
                        for path in pending:
                            if path.exists(): path.unlink()
                    print('APPLIED_AND_VERIFIED', json.dumps({k:v for k,v in summary.items()
                        if k not in ('anchors','routes')}), flush=True)
                    return summary
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
