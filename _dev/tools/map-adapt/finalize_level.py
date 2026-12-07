import os, sys, json, gzip, struct, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nbtlib import read_nbt, write_nbt, get, get_list, nibget
from scan_world import FastReader, read_region_chunks

OUT_WORLD = os.path.expanduser(r'~\AppData\Local\Temp\opencode\map_adapt\output\STALCRAFT-Zone-1.20.1')
SCAN = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'scan_result.json')

WATER = {8, 9}
LEAVES = {18}
PASSABLE = {0, 31, 32, 37, 38, 39, 40, 50, 51, 55, 59, 63, 65, 66, 68, 70, 72, 75, 76, 78, 83, 93, 94, 104, 105, 111, 115, 119, 141, 142, 144, 149, 154, 157, 171, 175}


def load_chunk_at(cx, cz):
    rx = cx >> 5
    rz = cz >> 5
    path = os.path.join(OUT_WORLD, 'region', 'r.%d.%d.mca' % (rx, rz))
    if not os.path.isfile(path):
        return None
    for idx, chunk in read_region_chunks(path):
        fr = FastReader(chunk, skip=('Entities',))
        rt = fr.u1(); rn = fr.i2(); fr.s(rn)
        try:
            root = fr.payload(rt)
        except Exception:
            continue
        level = get(root, 'Level')
        if get(level, 'xPos') == cx and get(level, 'zPos') == cz:
            return level
    return None


def surface_pos(level, lx, lz):
    """Find standing position at local column. Returns (wx, wy, wz) or None."""
    hm = get(level, 'HeightMap')
    secs = {}
    for s in get_list(level, 'Sections'):
        b = get(s, 'Blocks')
        if b is not None:
            secs[get(s, 'Y', 0)] = b
    def block_at(x, y, z):
        s = secs.get(y >> 4)
        if s is None:
            return 0
        return s[(y & 15) * 256 + z * 16 + x]
    cx = get(level, 'xPos')
    cz = get(level, 'zPos')
    ytop = 255
    if hm:
        ytop = hm[lz * 16 + lx]
    for y in range(min(ytop + 1, 255), 1, -1):
        b = block_at(lx, y, lz)
        if b == 0 or b in WATER or b in LEAVES:
            continue
        above1 = block_at(lx, y + 1, lz)
        above2 = block_at(lx, y + 2, lz)
        if above1 in PASSABLE and above2 in PASSABLE and y + 2 <= 255:
            return (cx * 16 + lx, y + 1, cz * 16 + lz)
        return None
    return None


def main():
    d = json.load(open(SCAN, encoding='utf-8'))
    density = {}
    for k, v in d['density'].items():
        cx, cz = k.split(',')
        density[(int(cx), int(cz))] = v
    # neighborhood score
    cand = []
    for (cx, cz), v in density.items():
        s = v
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                s += density.get((cx + dx, cz + dz), 0)
        cand.append((s, cx, cz))
    cand.sort(reverse=True)
    print('top candidates:')
    for s, cx, cz in cand[:8]:
        print('  chunk', cx, cz, 'score', s)
    spawn = None
    for s, cx, cz in cand[:60]:
        level = load_chunk_at(cx, cz)
        if not level:
            continue
        for lx, lz in ((8, 8), (7, 7), (9, 9), (8, 7), (7, 8), (9, 8), (8, 9), (5, 5), (10, 10), (5, 10), (10, 5)):
            pos = surface_pos(level, lx, lz)
            if pos:
                spawn = pos
                break
        if spawn:
            print('chosen chunk', cx, cz, 'score', s, '-> spawn', spawn)
            break
    if not spawn:
        print('ERROR: no spawn found')
        sys.exit(1)

    # patch level.dat
    src = os.path.join(os.path.expanduser(r'~\Downloads\saves\STALCRAFT MAP v2'), 'level.dat')
    root_name, root = read_nbt(gzip.open(src, 'rb').read())
    data = get(root, 'Data')
    data['SpawnX'] = (3, spawn[0])
    data['SpawnY'] = (3, spawn[1])
    data['SpawnZ'] = (3, spawn[2])
    data.pop('Player', None)
    data['LevelName'] = (8, 'STALCRAFT Zone')
    out = write_nbt(root_name, root)
    dst = os.path.join(OUT_WORLD, 'level.dat')
    with gzip.open(dst, 'wb') as f:
        f.write(out)
    print('level.dat written, spawn =', spawn)


if __name__ == '__main__':
    main()
