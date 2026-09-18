"""Conservative local trial: fill only holes with unanimous existing corner anchors.

No refitting, excavation, vegetation removal or gameplay-zone edits. Every
new edge must match the unchanged surface exactly, including diagonal anchors.
Dry-run by default. The intentionally small bounds target the reported hill.
"""
import argparse
from collections import Counter
import msvcrt

import smooth_connected_infill as m

BOUNDS = (-5350, -5300, 2370, 2420)


def plan(cells, bounds=BOUNDS):
    result = {}
    stats = Counter()
    for (x, z), cell in sorted(cells.items()):
        if not cell['editable'] or not (bounds[0] <= x <= bounds[1] and
                                       bounds[2] <= z <= bounds[3]):
            continue
        heights = []
        for dx, dz in m.CORNERS:
            anchors = []
            for ox, oz, i in m.INCIDENT:
                q = (x + dx + ox, z + dz + oz)
                if q == (x, z):
                    continue
                if q in cells:
                    anchors.append(cells[q]['heights'][i])
            if len(anchors) != 3 or len(set(anchors)) != 1:
                break
            heights.append(anchors[0])
        base = 16 * (cell['y'] + 1)
        if len(heights) == 4 and min(heights) >= base and base < max(heights) <= base + 16:
            result[x, z] = heights
    # Recheck against the final simultaneous plan, not only the old neighbors.
    for (x, z), hs in result.items():
        for dx, dz, ours, theirs in ((1,0,(3,2),(0,1)), (-1,0,(0,1),(3,2)),
                                     (0,1,(1,2),(0,3)), (0,-1,(0,3),(1,2))):
            q = x + dx, z + dz
            other = result.get(q, cells[q]['heights'])
            assert [hs[i] for i in ours] == [other[i] for i in theirs]
            old = cells[x,z]['heights']
            if [old[i] for i in ours] != [other[i] for i in theirs]:
                stats['repaired_directed_edges'] += 1
            stats['verified_directed_edges'] += 1
    stats['planned_columns'] = len(result)
    return result, stats


def run(apply=False):
    with open(m.p.WORLD/'session.lock', 'r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            a,b,c,d = BOUNDS
            cells, hashes, stats = m.read_surface((a-2,b+2,c-2,d+2))
            planned, diagnostics = plan(cells)
            stats.update(diagnostics)
            print('EXACT_SEAM_PLAN', dict(stats), flush=True)
            for path, digest in hashes.items():
                if m.p.s.digest(path) != digest:
                    raise RuntimeError('World changed during planning')
            if apply and planned:
                m.apply_plan(cells, planned, hashes, stats, label='exact-seam-repair')
            else:
                print('DRY_RUN_ONLY', flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
