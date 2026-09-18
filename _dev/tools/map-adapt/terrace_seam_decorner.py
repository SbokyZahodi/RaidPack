"""Follow-up seam revision: corner pieces become plain framed slopes.

User-approved style change for the applied Agroprom terrace seam: every
framed_corner_slope and framed_inner_corner_slope from the verified
2026-09-18 report is replaced by one plain framed_slope. The facing is
chosen to keep the shared edge heights of the adjacent straight ramps
where possible. Straight ramps are untouched, the camouflage block
entities are preserved, and the same staged, journal-based, atomically
verified machinery as the original migration is used.

Dry run by default; use --apply only with Minecraft closed.
"""
import copy
import json
import msvcrt
import shutil
import tempfile
from collections import Counter, defaultdict
from pathlib import Path

import smooth_patch as p
import terrace_seam_agroprom as ts
import terrace_seam_trial as trial
from nbtlib import get, set_value

REPORT = p.BACKUPS / 'STALCRAFT Zone-20260918-102026-before-agroprom-terrace-seam-report.json'

CORNER = 'framedblocks:framed_corner_slope'
INNER_CORNER = 'framedblocks:framed_inner_corner_slope'
RAMP = 'framedblocks:framed_slope'
SEAM_SHAPES = (CORNER, INNER_CORNER, RAMP)

PAIRS = (frozenset((0, 1)), frozenset((1, 2)), frozenset((2, 3)), frozenset((3, 0)))
FACING_FOR_PAIR = dict(zip(PAIRS, ('north', 'east', 'south', 'west')))
PAIR_FOR_FACING = {facing: pair for pair, facing in FACING_FOR_PAIR.items()}
CORNER_HIGH = {'north': 0, 'east': 1, 'south': 2, 'west': 3}
INNER_LOW = {'south': 0, 'west': 1, 'north': 2, 'east': 3}
EDGES = ((1, 0), (-1, 0), (0, 1), (0, -1))
EDGE_CORNERS = {(1, 0): frozenset((1, 2)), (-1, 0): frozenset((0, 3)),
                (0, 1): frozenset((2, 3)), (0, -1): frozenset((0, 1))}


def ramp_state(facing):
    state = p.s.old.palette_entry(RAMP, facing, 'bottom')
    get(state, 'Properties').update(yslope=(8, 'true'), waterlogged=(8, 'false'))
    return state


def bits_of(seam_state):
    """Corner mask (NW,NE,SE,SW) inverted back from the placed corner block."""
    facing = get(get(seam_state, 'Properties'), 'facing')
    if get(seam_state, 'Name') == CORNER:
        high = CORNER_HIGH[facing]
        return tuple(int(i == high) for i in range(4))
    low = INNER_LOW[facing]
    return tuple(int(i != low) for i in range(4))


def candidates_for(bits):
    high = frozenset(i for i, v in enumerate(bits) if v)
    if len(high) == 1:
        i = next(iter(high))
        return (frozenset((i, (i + 1) % 4)), frozenset((i, (i - 1) % 4)))
    low = next(iter(set(range(4)) - high))
    return (frozenset(((low + 1) % 4, (low + 2) % 4)),
            frozenset(((low + 2) % 4, (low + 3) % 4)))


def plain_facing(bits, neighbour_pairs):
    """Facing for the plain slope replacing one corner piece.

    neighbour_pairs maps edge directions to the high-pair of the adjacent
    straight slope. The candidate that preserves the most shared edge
    heights wins; ties fall back to a deterministic order.
    """
    high = {i for i, v in enumerate(bits) if v}

    def score(pair):
        return sum(all((t in pair) == (t in high) for t in EDGE_CORNERS[e])
                   for e in neighbour_pairs)

    best = max(candidates_for(bits), key=score)
    return FACING_FOR_PAIR[best]


def canonical(state):
    """Journal vs world comparison that ignores in-game default properties.

    Minecraft re-saves placed FramedBlocks with full block-state
    normalisation, adding default-valued keys such as solid:true.
    """
    state = trial.canonical(state)
    props = get(state, 'Properties', {})
    if get(props, 'solid') == 'true':
        props.pop('solid')
    return state


def plan(world, stage):
    doc = json.loads(REPORT.read_text(encoding='utf-8'))
    assert doc['status'] == 'applied_verified', doc['status']
    seam = {}
    stats = Counter()
    for e in doc['edits']:
        pos = tuple(e['pos'])
        state = trial.from_json(e['after'])
        name = p.s.old.name(state)
        if name not in SEAM_SHAPES:
            continue
        stats[name] += 1
        entity = e.get('entity')
        seam[pos] = {'name': name, 'state': state,
                     'entity': trial.from_json(entity) if entity else None}
    groups = defaultdict(dict)
    for pos, info in seam.items():
        groups[pos[0] // 512, pos[2] // 512][pos] = info
    conflicted = set()
    staged = {}
    (stage / 'region').mkdir(exist_ok=True)
    for (rx, rz), entries in sorted(groups.items()):
        name = f'r.{rx}.{rz}.mca'
        src = world / 'region' / name
        assert src.exists(), 'Missing seam region: ' + name
        path = stage / 'region' / name
        shutil.copy2(src, path)
        data = path.read_bytes()
        editors, originals = ts.read_editors(data, entries)
        for pos, info in entries.items():
            editor = editors[pos[0] // 16, pos[2] // 16]
            be = editor.entities.get(pos)
            if canonical(editor.state(pos)) != canonical(info['state']) or \
                    not trial.known_entity([be] if be else [], info['entity']):
                conflicted.add(pos)
        print('DECORNER_AUDIT_REGION', rx, rz, 'conflicts_total', len(conflicted), flush=True)
    stats['conflicted_positions'] = len(conflicted)
    # Facing decision needs the complete neighbourhood, including conflicts.
    facings = {}
    ramps_keep = {}
    for pos, info in sorted(seam.items()):
        if pos in conflicted:
            continue
        if info['name'] == RAMP:
            ramps_keep[pos] = PAIR_FOR_FACING[get(get(info['state'], 'Properties'), 'facing')]
            continue
        x, y, z = pos
        neighbours = {}
        for dx, dz in EDGES:
            other = seam.get((x + dx, y, z + dz))
            if other is None or (x + dx, y, z + dz) in conflicted or \
                    other['name'] != RAMP:
                continue
            neighbours[(dx, dz)] = PAIR_FOR_FACING[
                get(get(other['state'], 'Properties'), 'facing')]
        facing = plain_facing(bits_of(info['state']), neighbours)
        facings[pos] = facing
    journal = []
    for (rx, rz), entries in sorted(groups.items()):
        path = stage / 'region' / f'r.{rx}.{rz}.mca'
        if not facings:
            continue
        data = path.read_bytes()
        editors, originals = ts.read_editors(data, entries)
        touched = {}
        count = 0
        for pos, facing in facings.items():
            if pos[0] // 512 != rx or pos[2] // 512 != rz:
                continue
            editor = editors[pos[0] // 16, pos[2] // 16]
            before = editor.state(pos)
            assert canonical(before) == canonical(seam[pos]['state'])
            be = editor.entities.get(pos)
            assert trial.known_entity([be] if be else [], seam[pos]['entity'])
            new_state = ramp_state(facing)
            new_be = copy.deepcopy(be)
            editor.put(pos, new_state, new_be)
            touched[pos[0] // 16, pos[2] // 16] = editor
            if editor.changed:
                count += 1
            journal.append(ts.journal_edit(pos, before, be, new_state, new_be))
            stats['replaced_' + seam[pos]['name']] += 1
        if not touched:
            continue
        ts.write_verified(path, data, touched, originals)
        print('DECORNER_REGION', rx, rz, 'blocks', count, flush=True)
    for (rx, rz), entries in sorted(groups.items()):
        redone = {pos: facings[pos] for pos in facings
                  if pos[0] // 512 == rx and pos[2] // 512 == rz}
        if not redone:
            continue
        check, _ = ts.read_editors((stage / 'region' / f'r.{rx}.{rz}.mca').read_bytes(), redone)
        for pos, facing in redone.items():
            editor = check[pos[0] // 16, pos[2] // 16]
            assert editor.state(pos) == ramp_state(facing)
    final_pairs = {}
    for pos, info in seam.items():
        if pos not in facings and pos not in ramps_keep:
            continue
        if pos not in conflicted:
            final_pairs[pos] = PAIR_FOR_FACING[facings[pos]] if pos in facings else ramps_keep[pos]
            # Height of each of the four seam corners of a plain slope: the
            # surface below stays at pos[1]-1 and raised corners reach pos[1].
    mismatches = 0
    matched = 0
    for pos, pair in sorted(final_pairs.items()):
        for dx, dz in EDGES:
            q = (pos[0] + dx, pos[1], pos[2] + dz)
            other_pair = final_pairs.get(q)
            if other_pair is None:
                continue
            i1, i2 = EDGE_CORNERS[(dx, dz)]
            ours = [pos[1] - 1 + int(i in pair) for i in (i1, i2)]
            theirs = [q[1] - 1 + int(i in other_pair) for i in EDGE_CORNERS[(-dx, -dz)]]
            if ours == theirs:
                matched += 1
            else:
                mismatches += 1
    stats['slope_joint_edges_matched'] = matched
    stats['slope_joint_edges_mismatched'] = mismatches
    if not journal:
        raise RuntimeError('Corner pieces already replaced; nothing to do')
    stats['net_edits'] = len(journal)
    return journal, dict(stats)


def run(apply=False):
    world = p.WORLD
    with open(world / 'session.lock', 'r+b') as lock:
        import msvcrt as _m
        _m.locking(lock.fileno(), _m.LK_NBLCK, 1)
        stage = Path(tempfile.mkdtemp(prefix='agroprom-decorner-stage-', dir=p.BACKUPS)).resolve()
        try:
            hashes = ts.snapshot_hashes(world)
            journal, stats = plan(world, stage)
            print('DECORNER_PLAN', stats, flush=True)
            if ts.snapshot_hashes(world) != hashes:
                raise RuntimeError('World changed while planning')
            if apply:
                ts.commit(world, stage, journal, stats, hashes)
            else:
                print('DRY_RUN_ONLY', flush=True)
        finally:
            p.WORLD = world
            assert stage.parent == p.BACKUPS.resolve() and stage.name.startswith('agroprom-decorner-stage-')
            shutil.rmtree(stage)
            lock.seek(0)
            import msvcrt as _m
            _m.locking(lock.fileno(), _m.LK_UNLCK, 1)


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
