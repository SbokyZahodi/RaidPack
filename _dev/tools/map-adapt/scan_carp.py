"""Collect carpenter slope positions from the original 1.6.4 STALCRAFT world.

Output: JSON {dim: [[x, y, z, slopeIdx, cover], ...]} where cover is the raw
cover_6 value (0 if missing). Only blocks that have a carpenter tile entity are
collected - the rest stay as vanilla placeholders.
"""
import os, sys, json, gzip, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nbtlib import get, get_list, nibget
from scan_world import FastReader, read_region_chunks

WORLD = os.path.expanduser(r'~\Downloads\saves\STALCRAFT MAP v2')
OUT = os.path.expanduser(r'~\AppData\Local\Temp\opencode\carp_map.json.gz')

CARP_IDS = set(range(2401, 2414))


def scan_region(arg):
    path, dim = arg
    found = []
    for idx, chunk in read_region_chunks(path):
        fr = FastReader(chunk, skip=('Entities',))
        try:
            rt = fr.u1()
            rn = fr.i2()
            fr.s(rn)
            root = fr.payload(rt)
        except Exception:
            continue
        level = get(root, 'Level')
        if level is None:
            continue
        cx = get(level, 'xPos')
        cz = get(level, 'zPos')
        if cx is None or cz is None:
            continue
        secs = {}
        for s in get_list(level, 'Sections'):
            b = get(s, 'Blocks')
            if b is not None:
                secs[get(s, 'Y', 0)] = (b, get(s, 'Add'))
        for te in get_list(level, 'TileEntities'):
            tid = get(te, 'id', '')
            if not tid.startswith('TileEntityCarpenters'):
                continue
            x, y, z = get(te, 'x', 0), get(te, 'y', 0), get(te, 'z', 0)
            # block id at position (to distinguish shape families)
            bid = -1
            e = secs.get(y >> 4)
            if e:
                i2 = (y & 15) * 256 + (z & 15) * 16 + (x & 15)
                bid = e[0][i2]
                ad = e[1]
                if ad is not None:
                    bid |= nibget(ad, i2) << 8
            cover = get(te, 'cover_6')
            data = get(te, 'data', 0)
            found.append([x, y, z, bid, data & 63, cover if cover is not None else 0])
    return dim, found


def main():
    tasks = []
    for sub, dim in (('region', 0), (os.path.join('DIM-1', 'region'), -1)):
        d = os.path.join(WORLD, sub)
        if not os.path.isdir(d):
            continue
        for n in os.listdir(d):
            if n.startswith('r.') and not n.endswith('.mcr'):
                tasks.append((os.path.join(d, n), dim))
    print('regions:', len(tasks))
    from multiprocessing import Pool
    merged = {0: [], -1: []}
    with Pool(processes=8) as pool:
        for i, (dim, found) in enumerate(pool.imap_unordered(scan_region, tasks, chunksize=4)):
            merged[dim].extend(found)
            if (i + 1) % 200 == 0:
                print('done', i + 1, '/', len(tasks))
    for dim in merged:
        merged[dim].sort(key=lambda e: (e[0], e[1], e[2]))
    with gzip.open(OUT, 'wt', encoding='utf-8') as f:
        json.dump(merged, f)
    print('dim0 slopes:', len(merged[0]), 'dim-1:', len(merged[-1]))
    ids = collections.Counter(e[3] for e in merged[0])
    types = collections.Counter(e[4] for e in merged[0])
    print('block ids:', dict(sorted(ids.items())))
    print('slope types:', dict(sorted(types.items())))


if __name__ == '__main__':
    main()
