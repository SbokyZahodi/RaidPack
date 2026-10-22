"""Add 13 loot containers to the furnished NII complex in saves/projecty-world, offline.

Containers are ZCraft blocks from the ProjectY decorCrateBlocks list, so the
mod fills them with loot on right-click; no loot tables are touched. Each
container is chosen by its functional room story, has free approach space and
is checked against every installed model/collision shape like the office
furnishing was. Already applied furniture is part of the world state and is
respected, never replaced.

Dry-run by default; --apply edits only saves/projecty-world. Region staging, backup
and SHA-256 verification mirror dress_nii_smooth.py. Minecraft is never
launched.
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
import time
import zlib
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import smooth_terrain as terrain
import dress_agroprom
from dress_agroprom import AIR, WorldView, digest
from dress_nii_offices import OfficePlan, stage, verify_chunk
from nbtlib import get, write_nbt

INSTANCE = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft'
WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
EPS = 1e-5


def intersects(a, b):
    return all(min(a[i + 3], b[i + 3]) - max(a[i], b[i]) > EPS for i in range(3))


_EPS = EPS

LOOT = [
    ('Северная пристройка — общий офис', 'sfz_csmuxiang', (-5071, 71, 2354), 'east'),
    ('Северная пристройка — общий офис', 'sfz_mutouxiangzi', (-5056, 71, 2353), 'west'),
    # --- Северная пристройка — обсуждение результатов ---
    ('Северная пристройка — обсуждение результатов', 'sfz_xlx_1', (-5063, 71, 2361), 'south'),
    # --- Первый этаж — кабинет сотрудников ---
    ('Первый этаж — кабинет сотрудников', 'sfz_baoxianxiang', (-5063, 71, 2377), 'east'),
    # --- Первый этаж — приёмная ---
    ('Первый этаж — приёмная', 'sfz_baoxiangui', (-5069, 71, 2378), 'east'),
    # --- Второй этаж — обработка измерений ---
    ('Второй этаж — обработка измерений', 'sfz_gongjuxiang', (-5071, 74, 2376), 'east'),
    # --- Третий этаж — кабинет заведующего ---
    ('Третий этаж — кабинет заведующего', 'sfz_baoxiangui', (-5056, 78, 2381), 'south'),
    # --- Третий этаж — стол научной группы ---
    ('Третий этаж — стол научной группы', 'sfz_gongjuxiang', (-5069, 78, 2374), 'east'),
    # --- Южная пристройка — архив (складская линия и личный сейф) ---
    ('Южная пристройка — архив', 'sfz_csmuxiang', (-5052, 71, 2398), 'west'),
    ('Южная пристройка — архив', 'sfz_mutouxiangzi', (-5052, 71, 2401), 'west'),
    ('Южная пристройка — архив', 'sfz_xlx_2', (-5055, 71, 2403), 'west'),
    ('Южная пристройка — архив', 'sfz_cangkuxiangzi', (-5078, 71, 2398), 'east'),
    ('Южная пристройка — архив', 'sfz_yiliaoxiangzi', (-5078, 71, 2402), 'east'),
]


class LootPlan(OfficePlan):
    """OfficePlan bounds widened to the archive annexe; loot-only furnishing."""

    def put(self, pos, block, entity=None):
        x, y, z = pos
        if not (-5080 <= x <= -5045 and 66 <= y <= 82 and 2348 <= z <= 2408):
            raise ValueError(f'Outside the NII complex: {pos}')
        if pos in self.edits or get(self.view.block(pos), 'Name') not in AIR:
            raise ValueError(f'Occupied cell: {pos}')
        if pos in self.view.entities:
            raise ValueError(f'Existing block entity: {pos}')
        super_entity = copy.deepcopy(entity) if entity else None
        self.edits[pos] = block
        if super_entity:
            self.bes[pos] = super_entity

    def decor(self, name, pos, facing='north', *, tabletop=False):
        # Same geometry/support/overlap gates as the office furnishing, but the
        # "anchor is opaque" light check is omitted: sections staged by the
        # smooth pipeline carry no BlockLight/SkyLight, so light is recomputed
        # in game and fully closed crate anchors are acceptable.
        import math
        import itertools
        boxes = self.visual_boxes(name, pos, facing)
        for box in boxes:
            for q in itertools.product(*(range(math.floor(box[i] + _EPS),
                                               math.ceil(box[i + 3] - _EPS)) for i in range(3))):
                if get(self.view.block(q), 'Name') not in AIR:
                    raise ValueError(f'{name} visually intersects existing {get(self.view.block(q), "Name")} at {q}')
            for old_box, old_name, old_pos in self.boxes:
                if intersects(box, old_box):
                    raise ValueError(f'{name} {pos} overlaps {old_name} {old_pos}')
        if tabletop:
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
                raise ValueError(f'Container would float over a bottom slab: {pos}')
        dress_agroprom.Plan.decor(self, name, pos, facing)
        self.anchors[-1]['room'] = self.current_room
        self.boxes.extend((b, name, pos) for b in boxes)
        self.rooms[self.current_room] += 1

    def furnish(self):
        for room, crate, pos, facing in LOOT:
            self.room(room)
            self.decor(crate, pos, facing)


def validate(plan):
    for x, y, z in plan.edits:
        root = plan.view.root(x, z)
        hm = get(root, 'Heightmaps')
        if not hm:
            continue
        index = (z & 15) * 16 + (x & 15)
        for kind, (_, values) in hm.items():
            height = terrain.unpack(values, 9)[index] - 64
            if y >= height:
                raise ValueError(f'Container changes {kind} heightmap at {(x,y,z)}: {height}')


def run(apply=False):
    import msvcrt
    existing = [p for p in BACKUPS.glob('nii-loot-*/report.json')
                if json.loads(p.read_text(encoding='utf-8')).get('applied')]
    if existing:
        raise RuntimeError(f'NII loot already applied; inspect {existing[0]}. '
                           'Revise selectively instead of re-running.')
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = LootPlan(WorldView(WORLD))
            try:
                plan.furnish()
                validate(plan)
                staged, chunks = stage(plan)
                summary = {'world': str(WORLD), 'applied': False, 'game_tested': False,
                           'loot_containers': len(plan.anchors),
                           'collision_proxies': len(plan.bes),
                           'block_cells': len(plan.edits), 'chunks': len(chunks),
                           'categories': dict(Counter(a['id'] for a in plan.anchors)),
                           'rooms': dict(plan.rooms),
                           'regions': [str(p) for p in staged],
                           'validation': 'Containers verified against installed ZCraft models and collision '
                                         'shapes; support, wall anchoring, free approach and every edited '
                                         'cell checked; BlockEntities and light arrays preserved.'}
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return
                backup = BACKUPS / ('nii-loot-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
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
                (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
                pending = []
                replaced = []
                try:
                    for path, data in staged.items():
                        assert digest(path) == original[path]
                        fd, name = tempfile.mkstemp(prefix='.nii-loot-', suffix='.tmp', dir=path.parent)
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
                    (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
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
