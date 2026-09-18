"""Shared-corner terrain pilot. Dry run by default; Windows offline apply only.

Each corner uses the minimum of the four neighbouring surface heights.
One high corner = outer corner, three = inner corner, two adjacent = ramp.
Unsupported cliffs, saddles, plants and structures remain intact.
"""
import argparse
import copy
import hashlib
import json
import os
from pathlib import Path
import shutil
from datetime import datetime
from collections import Counter

import smooth_terrain as old
from nbtlib import get, get_list, set_value

BOUNDS = (-5000, -4937, 2750, 2813)
CORNERS = ((0, 0), (1, 0), (1, 1), (0, 1))  # NW NE SE SW
NATURAL = {'minecraft:' + n for n in old.NATURAL}


def shape(bits):
    high = frozenset(i for i, v in enumerate(bits) if v)
    if len(high) == 1:
        return 'framed_corner_slope', ('north', 'east', 'south', 'west')[next(iter(high))]
    if len(high) == 3:
        low = next(iter(set(range(4)) - high))
        return 'framed_inner_corner_slope', ('south', 'west', 'north', 'east')[low]
    ramps = {frozenset((0, 1)): 'north', frozenset((1, 2)): 'east',
             frozenset((2, 3)): 'south', frozenset((3, 0)): 'west'}
    if high in ramps:
        return 'framed_slope', ramps[high]
    return None


def state_at(chunks, pos):
    x, y, z = pos
    root = chunks[(x // 16, z // 16)]
    sec = next(s for s in get_list(root, 'sections') if get(s, 'Y') == y // 16)
    bs = get(sec, 'block_states')
    pal = get_list(bs, 'palette')
    dat = get(bs, 'data')
    ids = old.unpack(dat, old.bits_for(len(pal))) if dat is not None else [0]*4096
    idx = (y & 15)*256 + (z & 15)*16 + (x & 15)
    return root, bs, pal, ids, idx


def replace(chunks, pos, state, entity=None):
    root, bs, pal, ids, idx = state_at(chunks, pos)
    before = copy.deepcopy(pal[ids[idx]])
    if state not in pal:
        pal.append(copy.deepcopy(state))
    ids[idx] = pal.index(state)
    set_value(bs, 'data', 12, old.pack(ids, old.bits_for(len(pal))))
    bes = [b for b in get_list(root, 'block_entities')
           if tuple(get(b, k) for k in ('x', 'y', 'z')) != pos]
    if entity is not None:
        bes.append(entity)
    set_value(root, 'block_entities', 9, (10, bes))
    set_value(root, 'isLightOn', 1, 0)
    for sec in get_list(root, 'sections'):
        sec.pop('BlockLight', None)
        sec.pop('SkyLight', None)
    return before


def plan(chunks):
    a, b, c, d = BOUNDS
    blocks, columns, framed, entities, _, _ = old.build_view(chunks, a-1, b+1, c-1, d+1)
    surfaces = {}
    for (x, z), col in columns.items():
        ground = [y for y, n in col.items() if n in NATURAL]
        if not ground:
            continue
        y = max(ground)
        # Canopies separated by air are fine; don't sink plants or tree trunks.
        if any(col.get(y+dy, 'minecraft:air') not in old.AIR for dy in (1, 2)):
            continue
        if (x, y, z) in entities or col.get(y-1) not in NATURAL:
            continue
        surfaces[x, z] = (y, col[y])
    vertices = {}
    for x, z in surfaces:
        for dx, dz in CORNERS:
            vx, vz = x+dx, z+dz
            touching = [surfaces.get((vx+ox, vz+oz)) for ox in (-1, 0) for oz in (-1, 0)]
            if all(touching):
                heights = [p[0]+1 for p in touching]
                if max(heights)-min(heights) <= 1:
                    vertices[vx, vz] = min(heights)
    result = []
    skipped = Counter()
    for (x, z), (y, material) in sorted(surfaces.items()):
        if not (a < x < b and c < z < d):
            continue
        heights = [vertices.get((x+dx, z+dz)) for dx, dz in CORNERS]
        if any(v is None or v not in (y, y+1) for v in heights):
            skipped['protected_or_cliff'] += 1
            continue
        bits = tuple(v-y for v in heights)
        target = shape(bits)
        if target is None:
            skipped['flat_or_unsupported'] += 1
            continue
        block, facing = target
        state = old.palette_entry('framedblocks:'+block, facing, 'bottom')
        get(state, 'Properties')['yslope'] = (8, 'true')
        get(state, 'Properties')['waterlogged'] = (8, 'false')
        result.append(((x, y, z), state, material, heights))
    return result, skipped


def digest(path):
    with open(path, 'rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def run(args):
    world = Path(args.world).resolve()
    a, b, c, d = BOUNDS
    chunks, originals, regions = old.load_chunks(str(world), a-1, b+1, c-1, d+1)
    # Recognize only the previous 54-block gravel pilot; refuse other edits.
    initial, _, _ = old.load_chunks(args.baseline, a-1, b+1, c-1, d+1)
    _, cols, fr, _, bec, _ = old.build_view(initial, a-1, b+1, c-1, d+1)
    expected, _, _ = old.find_candidates(cols, fr, bec, a, b, c, d, 64)
    if len(expected) != 54:
        raise RuntimeError('Unexpected baseline pilot')
    edits = []
    for _, x, z, y, material, facing in expected:
        pos = (x, y, z)
        root, _, pal, ids, idx = state_at(chunks, pos)
        state = pal[ids[idx]]
        bes = [be for be in get_list(root, 'block_entities') if tuple(get(be,k) for k in ('x','y','z')) == pos]
        if old.name(state) != 'framedblocks:framed_slope' or len(bes) != 1:
            raise RuntimeError(f'Previous pilot changed at {pos}')
        if get(get(state, 'Properties'), 'facing') != facing:
            raise RuntimeError(f'Previous orientation changed at {pos}')
        if get(get(get(bes[0], 'camo'), 'state'), 'Name') != material:
            raise RuntimeError(f'Previous camouflage changed at {pos}')
        _, _, op, oi, ix = state_at(initial, pos)
        replace(chunks, pos, op[oi[ix]])
        edits.append(pos)
    planned, skipped = plan(chunks)
    print('new_blocks', len(planned), 'shapes', dict(Counter(old.name(s) for _,s,_,_ in planned)))
    print('materials', dict(Counter(m for _,_,m,_ in planned)), 'skipped', dict(skipped))
    if not planned:
        raise RuntimeError('Empty plan')
    shared = {}
    for (x, y, z), _, _, heights in planned:
        for (dx, dz), height in zip(CORNERS, heights):
            vertex = x+dx, z+dz
            if vertex in shared:
                assert shared[vertex] == height, 'Neighbouring corner mismatch'
            shared[vertex] = height
    for pos, state, material, heights in planned:
        _, _, pal, ids, idx = state_at(chunks, pos)
        camo = copy.deepcopy(pal[ids[idx]])
        if old.name(camo) != material:
            raise RuntimeError(f'Unexpected source {pos}')
        be = old.framed_be(*pos, material)
        get(be, 'camo')['state'] = (10, camo)
        replace(chunks, pos, state, be)
        edits.append(pos)
    changed = {(x//16,z//16): True for x,y,z in edits}
    # NBT serialization round-trip before any write.
    for key in changed:
        assert old.read_nbt(old.write_nbt('', chunks[key]))[1] == chunks[key]
    if not args.apply:
        print('DRY_RUN: no files changed')
        return
    stamp = datetime.now().strftime('%Y%m%d-%H%M%S')
    backup = (Path(args.resume_backup) if args.resume_backup else
              Path(args.backups) / ('STALCRAFT Zone-'+stamp+'-before-shared-surface'))
    # session.lock is a transient OS lock, not saved world content.
    if not args.resume_backup:
        shutil.copytree(world, backup, ignore=shutil.ignore_patterns('session.lock'))
    files = [p for p in world.rglob('*') if p.is_file() and p.name != 'session.lock']
    for p in files:
        if digest(p) != digest(backup / p.relative_to(world)):
            raise RuntimeError(f'Backup mismatch: {p}')
    print('VERIFIED_BACKUP', backup, 'files', len(files), flush=True)
    for path, data in regions.items():
        if Path(path).read_bytes() != data:
            raise RuntimeError('World changed during preparation')
    old.rewrite_regions(str(world), chunks, originals, regions, changed)
    check, _, _ = old.load_chunks(str(world), a-1, b+1, c-1, d+1)
    assert check == chunks, 'Written chunk verification failed'
    report = {'backup': str(backup), 'bounds': BOUNDS, 'restored': 54,
              'placed': len(planned), 'chunks': len(changed),
              'positions': [{'pos': p, 'state': s, 'material': m, 'corners': h}
                            for p,s,m,h in planned]}
    (backup.parent / (backup.name+'-report.json')).write_text(json.dumps(report, indent=2), encoding='utf-8')
    print('APPLIED_AND_VERIFIED', len(planned), 'blocks;', len(changed), 'chunks')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--world', required=True)
    parser.add_argument('--baseline', required=True)
    parser.add_argument('--backups', required=True)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--resume-backup', help='verify an existing backup instead of copying again')
    args = parser.parse_args()
    if args.apply:
        import msvcrt
        # Minecraft locks session.lock; hold the same byte throughout backup/write.
        with open(Path(args.world)/'session.lock', 'r+b') as lock:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            try:
                run(args)
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    else:
        run(args)
