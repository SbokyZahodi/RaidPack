"""Design four tiled entrances for the NII complex in saves/projecty-world, offline.

Entrances carved from the existing smooth-stone/chiseled-quartz facades:

1. Main south door (reception, z 2385): double oak door on the existing
   opening, chiseled-quartz jambs, light blocks under the quartz canopy.
2. North annex door (common office, z 2349): double oak door in the existing
   open strip, chiseled-quartz jambs, porch slabs and light.
3. Archive north door (z 2391): double oak door with jamb wall band, porch
   slabs and light.
4. Archive south door (z 2407): double oak door, smooth-stone threshold and
   stone-brick steps from the yard.

Dry-run by default; --apply edits only saves/projecty-world. Every edited cell must
match the surveyed source material (or be air/plant) or the plan aborts,
existing BlockEntities are never replaced, and the region/backup machinery
mirrors dress_nii_smooth.py. Minecraft is never launched.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import os
import shutil
import struct
import tempfile
import time
import zlib
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import smooth_terrain as terrain
import dress_agroprom
from dress_agroprom import AIR, WorldView, state, digest
from nbtlib import get, get_list, write_nbt, set_value

INSTANCE = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft'
WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'

PLANTS = {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern', 'minecraft:dead_bush', 'minecraft:snow'}


def door(facing, hinge, half):
    return state('minecraft:oak_door', facing=facing, half=half, hinge=hinge,
                 open='false', powered='false', waterlogged='false')


LIGHT = state('minecraft:light', level=15)
CHIS = 'minecraft:chiseled_quartz_block'
SMOO = 'minecraft:smooth_stone'
SLAB = 'minecraft:smooth_stone_slab'

EDITS = [
    # ---- В1: главный южный вход (приёмная), стена z=2385 ----
    ((-5071, 71, 2385), 'door', 'smooth_stone_slab', door('north', 'left', 'lower')),
    ((-5071, 72, 2385), 'door', 'air', door('north', 'left', 'upper')),
    ((-5070, 71, 2385), 'door', 'smooth_stone_slab', door('north', 'right', 'lower')),
    ((-5070, 72, 2385), 'door', 'air', door('north', 'right', 'upper')),
    ((-5069, 72, 2385), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5069, 73, 2385), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5072, 72, 2385), 'jamb', 'air', CHIS),
    ((-5072, 73, 2385), 'jamb', 'air', CHIS),
    ((-5069, 74, 2386), 'light', 'quartz_block', LIGHT),
    ((-5068, 74, 2386), 'light', 'quartz_block', LIGHT),

    # ---- В2: вход в северную пристройку (общий офис), стена z=2349 ----
    ((-5065, 71, 2349), 'jamb', 'air', CHIS),
    ((-5065, 72, 2349), 'jamb', 'air', CHIS),
    ((-5065, 73, 2349), 'jamb', 'air', CHIS),
    ((-5062, 71, 2349), 'jamb', 'air', CHIS),
    ((-5062, 72, 2349), 'jamb', 'air', CHIS),
    ((-5062, 73, 2349), 'jamb', 'air', CHIS),
    ((-5064, 71, 2349), 'door', 'air', door('north', 'left', 'lower')),
    ((-5064, 72, 2349), 'door', 'air', door('north', 'left', 'upper')),
    ((-5063, 71, 2349), 'door', 'air', door('north', 'right', 'lower')),
    ((-5063, 72, 2349), 'door', 'air', door('north', 'right', 'upper')),
    ((-5064, 71, 2348), 'porch', 'air', SLAB),
    ((-5063, 71, 2348), 'porch', 'air', SLAB),
    ((-5064, 73, 2348), 'light', 'air', LIGHT),
    ((-5063, 73, 2348), 'light', 'air', LIGHT),

    # ---- В3: северный вход в архив, стена z=2391 ----
    ((-5067, 71, 2391), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5067, 72, 2391), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5067, 73, 2391), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5066, 71, 2391), 'door', 'smooth_stone_slab', door('north', 'left', 'lower')),
    ((-5066, 72, 2391), 'door', 'smooth_stone_slab', door('north', 'left', 'upper')),
    ((-5065, 71, 2391), 'door', 'smooth_stone_slab', door('north', 'right', 'lower')),
    ((-5065, 72, 2391), 'door', 'smooth_stone_slab', door('north', 'right', 'upper')),
    ((-5066, 73, 2391), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5065, 73, 2391), 'jamb', 'smooth_stone_slab', CHIS),
    ((-5066, 71, 2390), 'porch', 'air', SLAB),
    ((-5065, 71, 2390), 'porch', 'air', SLAB),
    ((-5066, 73, 2390), 'light', 'air', LIGHT),
    ((-5065, 73, 2390), 'light', 'air', LIGHT),

    # ---- В4: южный вход в архив, стена z=2407 ----
    ((-5064, 71, 2407), 'door', 'chiseled_quartz_block', door('south', 'left', 'lower')),
    ((-5064, 72, 2407), 'door', 'chiseled_quartz_block', door('south', 'left', 'upper')),
    ((-5063, 71, 2407), 'door', 'chiseled_quartz_block', door('south', 'right', 'lower')),
    ((-5063, 72, 2407), 'door', 'chiseled_quartz_block', door('south', 'right', 'upper')),
    ((-5064, 71, 2408), 'porch', 'minecraft:grass', SLAB),
    ((-5063, 71, 2408), 'porch', 'air', SLAB),
    ((-5064, 70, 2408), 'step', 'grass_block', state(
        'minecraft:stone_brick_stairs', facing='north', half='bottom', shape='straight', waterlogged='false')),
    ((-5063, 70, 2408), 'step', 'grass_block', state(
        'minecraft:stone_brick_stairs', facing='north', half='bottom', shape='straight', waterlogged='false')),
    ((-5064, 73, 2408), 'light', 'air', LIGHT),
    ((-5063, 73, 2408), 'light', 'air', LIGHT),
]


def plan_edits(view):
    plan = {}
    for pos, role, before, after in EDITS:
        entry = view.block(pos)
        actual = get(entry, 'Name')
        if before == 'air':
            ok = actual in AIR
        elif before in PLANTS:
            ok = actual == before or actual in PLANTS
        else:
            ok = actual == (('minecraft:' + before) if ':' not in before else before)
        if not ok:
            raise ValueError(f'{role} cell {pos} expected {before} but found {actual}')
        if pos in plan:
            raise ValueError(f'cell planned twice: {pos}')
        if view.entities.get(pos):
            raise ValueError(f'cell has existing BlockEntity: {pos}')
        plan[pos] = after
    return plan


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
            if pos in positions:
                assert bp[bi[i]] == plan[pos], ('Unexpected block', pos)
            else:
                assert ap[ai[i]] == bp[bi[i]], ('Unexpected edit', pos)
    assert get_list(before, 'block_entities') == get_list(after, 'block_entities'), 'Block entities changed'


def build_staged(view, plan):
    chunks = sorted({(x // 16, z // 16) for x, y, z in plan})
    staged = {}
    for chunk in chunks:
        root = copy.deepcopy(view.root(chunk[0] * 16, chunk[1] * 16))
        positions = [p for p in plan if (p[0] // 16, p[2] // 16) == chunk]
        for sec in get_list(root, 'sections'):
            sy = (get(sec, 'Y') + 128) % 256 - 128
            edits = [p for p in positions if p[1] // 16 == sy]
            if not edits:
                continue
            bs = get(sec, 'block_states')
            pal = get_list(bs, 'palette')
            ids = terrain.unpack(get(bs, 'data'), terrain.bits_for(len(pal))) if get(bs, 'data') else [0] * 4096
            for x, y, z in sorted(edits):
                block = plan[x, y, z]
                if isinstance(block, str):
                    block = plan[x, y, z] = dress_agroprom.state(block)
                if block not in pal:
                    pal.append(copy.deepcopy(block))
                ids[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] = pal.index(block)
            set_value(bs, 'data', 12, terrain.pack(ids, terrain.bits_for(len(pal))))
        verify_chunk(view.roots[chunk], root, chunk, positions, plan)
        staged[chunk] = root
    return chunks, staged


def run(apply=False):
    import msvcrt
    existing = [p for p in BACKUPS.glob('nii-entrances-*/report.json')
                if json.loads(p.read_text(encoding='utf-8')).get('applied')]
    if existing:
        raise RuntimeError(f'NII entrances already applied; inspect {existing[0]}. '
                           'Revise selectively instead of re-running.')
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = plan_edits(view)
            chunks, staged = build_staged(view, plan)
            now = int(time.time())
            regions = []
            for path in sorted({Path(view.originals[k][0]) for k in chunks}):
                data = bytearray(view.regions[path])
                for chunk in chunks:
                    if Path(view.originals[chunk][0]) != path:
                        continue
                    i = terrain.chunk_index(*chunk)
                    payload = zlib.compress(write_nbt('', staged[chunk]), 6)
                    blob = struct.pack('>I', len(payload) + 1) + b'\x02' + payload
                    old_offset = int.from_bytes(data[i * 4:i * 4 + 3], 'big')
                    old_sectors = data[i * 4 + 3]
                    needed = (len(blob) + 4095) // 4096
                    if needed <= old_sectors:
                        offset, count = old_offset, old_sectors
                    else:
                        offset, count = len(data) // 4096, needed
                        data.extend(b'\x00' * (count * 4096))
                    data[offset * 4096:(offset + count) * 4096] = blob.ljust(count * 4096, b'\x00')
                    data[i * 4:i * 4 + 4] = (offset << 8 | count).to_bytes(4, 'big')
                    data[4096 + i * 4:4100 + i * 4] = now.to_bytes(4, 'big')
                regions.append((path, bytes(data)))
            summary = {'world': str(WORLD), 'applied': False, 'game_tested': False,
                       'entrance_cells': len(plan), 'chunks': len(chunks),
                       'regions': [str(p) for p, _ in regions],
                       'categories': dict(Counter(role for _, role, _, _ in EDITS)),
                       'validation': 'Every cell matched the surveyed material; chunk metadata and '
                                     'untouched cells byte-verified; doors are vanilla oak_door states.'}
            if not apply:
                print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                return
            backup = BACKUPS / ('nii-entrances-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            backup.mkdir(parents=True)
            original = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
            final_hashes = {}
            for path, data in regions:
                assert digest(path) == hashlib.sha256(view.regions[path]).hexdigest(), 'World changed'
                (backup / path.name).write_bytes(view.regions[path])
                summary.setdefault('original_sha256', {})[str(path)] = original[path]
                final_hashes[str(path)] = hashlib.sha256(data).hexdigest()
            summary['final_sha256'] = final_hashes
            journal = [{'pos': p, 'before': view.block(p), 'after': plan[p]} for p in sorted(plan)]
            (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal, ensure_ascii=False).encode('utf-8')))
            (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
            replaced = []
            try:
                for path, data in regions:
                    fd, name = tempfile.mkstemp(prefix='.nii-entrance-', suffix='.tmp', dir=path.parent)
                    with os.fdopen(fd, 'wb') as stream:
                        stream.write(data)
                        stream.flush()
                        os.fsync(stream.fileno())
                    assert digest(Path(name)) == summary['final_sha256'][str(path)]
                    os.replace(name, path)
                    replaced.append(path)
                final = {p: digest(p) for p in WORLD.rglob('*') if p.is_file() and p.name != 'session.lock'}
                assert final.keys() == original.keys(), 'Added/removed world files'
                assert all(final[p] == sha for p, sha in original.items()
                           if p not in {r for r, _ in regions}), 'Other world files changed'
                assert all(final[p] == summary['final_sha256'][str(p)] for p, _ in regions)
                summary['applied'] = True
                (backup / 'report.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf-8')
            except BaseException:
                for path in replaced:
                    shutil.copy2(backup / path.name, path)
                    assert digest(path) == original[path]
                raise
            print('APPLIED_AND_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
