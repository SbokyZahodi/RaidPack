import os, sys, json, zlib, gzip, io, struct, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nbtlib import get, get_list, nibget

WORLD = os.path.expanduser(r'~\Downloads\saves\STALCRAFT MAP v2')
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'scan_result.json')

CARP_IDS = set(range(2401, 2414))

MANMADE = {5, 20, 24, 26, 35, 42, 43, 44, 45, 47, 48, 49, 50, 53, 54, 57, 58, 61, 64, 65, 67, 71, 84, 85, 89, 96,
           98, 101, 102, 104, 105, 107, 108, 109, 112, 113, 114, 116, 117, 118, 123, 128, 130, 133, 134, 135, 136,
           145, 146, 149, 151, 154, 155, 156, 157, 158, 159, 170, 171, 172, 173}

VANILLA_TE = {'Furnace', 'Chest', 'EnderChest', 'RecordPlayer', 'Trap', 'Sign', 'MobSpawner', 'Cauldron',
              'EnchantTable', 'Comparator', 'Hopper', 'Dropper', 'Beacon', 'Skull', 'FlowerPot', 'Music'}


def read_region_chunks(path):
    data = open(path, 'rb').read()
    if len(data) < 8192:
        return
    for idx in range(1024):
        off = struct.unpack_from('>I', b'\x00' + data[idx * 4:idx * 4 + 3])[0]
        if off == 0:
            continue
        pos = off * 4096
        if pos + 5 > len(data):
            continue
        ln = struct.unpack_from('>I', data, pos)[0]
        comp = data[pos + 4]
        raw = data[pos + 5:pos + 4 + ln]
        try:
            if comp == 2:
                chunk = zlib.decompress(raw)
            elif comp == 1:
                chunk = gzip.GzipFile(fileobj=io.BytesIO(raw)).read()
            else:
                chunk = raw
        except Exception:
            continue
        yield idx, chunk


class FastReader:
    """NBT reader that skips Entities payloads without allocating."""
    __slots__ = ('d', 'i', 'skip')

    def __init__(self, data, skip=()):
        self.d = data
        self.i = 0
        self.skip = set(skip)

    def u1(self):
        v = self.d[self.i]
        self.i += 1
        return v

    def i2(self):
        v = struct.unpack_from('>h', self.d, self.i)[0]
        self.i += 2
        return v

    def i4(self):
        v = struct.unpack_from('>i', self.d, self.i)[0]
        self.i += 4
        return v

    def i8(self):
        v = struct.unpack_from('>q', self.d, self.i)[0]
        self.i += 8
        return v

    def s(self, n):
        v = self.d[self.i:self.i + n]
        self.i += n
        return v.decode('utf-8', 'replace')

    def buf(self, n):
        v = self.d[self.i:self.i + n]
        self.i += n
        return v

    def payload(self, t):
        d = self.d
        if t == 1:
            v = d[self.i]; self.i += 1; return v
        if t == 2:
            v = struct.unpack_from('>h', d, self.i)[0]; self.i += 2; return v
        if t == 3:
            v = struct.unpack_from('>i', d, self.i)[0]; self.i += 4; return v
        if t == 4:
            v = struct.unpack_from('>q', d, self.i)[0]; self.i += 8; return v
        if t == 5:
            v = struct.unpack_from('>f', d, self.i)[0]; self.i += 4; return v
        if t == 6:
            v = struct.unpack_from('>d', d, self.i)[0]; self.i += 8; return v
        if t == 7:
            n = struct.unpack_from('>i', d, self.i)[0]; self.i += 4
            v = bytes(d[self.i:self.i + n])
            self.i += n
            return v
        if t == 8:
            n = struct.unpack_from('>h', d, self.i)[0]; self.i += 2
            v = d[self.i:self.i + n].decode('utf-8', 'replace')
            self.i += n
            return v
        if t == 9:
            et = d[self.i]; self.i += 1
            n = struct.unpack_from('>i', d, self.i)[0]; self.i += 4
            return (et, [self.payload(et) for _ in range(n)])
        if t == 10:
            out = {}
            while True:
                tt = d[self.i]; self.i += 1
                if tt == 0:
                    break
                n = struct.unpack_from('>h', d, self.i)[0]; self.i += 2
                name = d[self.i:self.i + n].decode('utf-8', 'replace'); self.i += n
                if name in self.skip:
                    self.skip_payload(tt)
                else:
                    out[name] = (tt, self.payload(tt))
            return out
        if t == 11:
            n = struct.unpack_from('>i', d, self.i)[0]; self.i += 4
            v = list(struct.unpack_from('>%di' % n, d, self.i)) if n else []
            self.i += 4 * n
            return v
        if t == 12:
            n = struct.unpack_from('>i', d, self.i)[0]; self.i += 4
            self.i += 8 * n
            return []
        raise ValueError('bad tag %d @%d' % (t, self.i))

    def skip_payload(self, t):
        d = self.d
        if t == 1:
            self.i += 1
        elif t == 2:
            self.i += 2
        elif t == 3:
            self.i += 4
        elif t == 4:
            self.i += 8
        elif t == 5:
            self.i += 4
        elif t == 6:
            self.i += 8
        elif t == 7 or t == 11:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4 + n * (4 if t == 11 else 1)
        elif t == 12:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4 + 8 * n
        elif t == 8:
            n = struct.unpack_from('>h', d, self.i)[0]
            self.i += 2 + n
        elif t == 9:
            et = d[self.i]; self.i += 1
            n = struct.unpack_from('>i', d, self.i)[0]; self.i += 4
            if et == 10:
                for _ in range(n):
                    while True:
                        tt = d[self.i]; self.i += 1
                        if tt == 0:
                            break
                        nn = struct.unpack_from('>h', d, self.i)[0]; self.i += 2
                        self.i += nn
                        self.skip_payload(tt)
            else:
                for _ in range(n):
                    self.skip_payload(et)
        elif t == 10:
            while True:
                tt = d[self.i]; self.i += 1
                if tt == 0:
                    break
                nn = struct.unpack_from('>h', d, self.i)[0]; self.i += 2
                self.i += nn
                self.skip_payload(tt)
        else:
            raise ValueError('bad skip tag %d' % t)


def scan_region(arg):
    path, dim = arg
    ids = collections.Counter()
    id_meta = collections.Counter()
    te_map = collections.defaultdict(collections.Counter)
    carp_te = collections.defaultdict(collections.Counter)
    carp_cover = collections.defaultdict(collections.Counter)
    density = {}
    chunks = 0
    for idx, chunk in read_region_chunks(path):
        try:
            fr = FastReader(chunk, skip=('Entities',))
            rt = fr.u1()
            rn = fr.i2()
            fr.s(rn)
            root = fr.payload(rt)
        except Exception:
            continue
        level = get(root, 'Level')
        if level is None:
            top = root.get('')
            if top and top[0] == 10:
                level = get(top[1], 'Level')
                if level is None:
                    level = top[1]
        if level is None:
            continue
        cx = get(level, 'xPos')
        cz = get(level, 'zPos')
        chunks += 1
        score = 0
        sections = get_list(level, 'Sections')
        for sec in sections:
            blocks = get(sec, 'Blocks')
            if blocks is None:
                continue
            add = get(sec, 'Add')
            data_arr = get(sec, 'Data')
            n = len(blocks)
            for i in range(n):
                b = blocks[i]
                if add is not None:
                    b |= nibget(add, i) << 8
                if b > 255:
                    ids[b] += 1
                    score += 1
                    if b == 2600 and data_arr is not None:
                        id_meta[(b, (data_arr[i >> 1] >> ((i & 1) * 4)) & 0xF)] += 1
                elif b in MANMADE:
                    score += 1
        for te in get_list(level, 'TileEntities'):
            tid = get(te, 'id', '')
            if not tid:
                continue
            x, y, z = get(te, 'x', 0), get(te, 'y', 0), get(te, 'z', 0)
            bid = -1
            sec = None
            for s2 in sections:
                if get(s2, 'Y') == (y >> 4):
                    sec = s2
                    break
            if sec is not None and get(sec, 'Blocks') is not None:
                lx, ly, lz = x & 15, y & 15, z & 15
                i2 = ly * 256 + lz * 16 + lx
                sblocks = get(sec, 'Blocks')
                if i2 < len(sblocks):
                    bid = sblocks[i2]
                    ad = get(sec, 'Add')
                    if ad is not None:
                        bid |= nibget(ad, i2) << 8
            if tid.startswith('TileEntityCarpenters'):
                carp_te[bid][tid] += 1
                c6 = get(te, 'cover_6')
                if c6 is not None:
                    carp_cover[bid][c6] += 1
            else:
                te_map[tid][bid] += 1
            score += 40 if tid in VANILLA_TE else 200
        if score:
            density[(cx, cz)] = score
    return {'ids': dict(ids), 'id_meta': {str(k): v for k, v in id_meta.items()},
            'te_map': {k: dict(v) for k, v in te_map.items()},
            'carp_te': {str(k): dict(v) for k, v in carp_te.items()},
            'carp_cover': {str(k): dict(v) for k, v in carp_cover.items()},
            'density': {'%d,%d' % k: v for k, v in density.items()},
            'chunks': chunks}


def main():
    region_dirs = []
    for sub, dim in (('region', 0), ('DIM-1/region', -1)):
        d = os.path.join(WORLD, sub)
        if os.path.isdir(d):
            for n in os.listdir(d):
                if n.startswith('r.') and not n.endswith('.mcr'):
                    region_dirs.append((os.path.join(d, n), dim))
    print('regions to scan:', len(region_dirs))
    from multiprocessing import Pool
    results = []
    with Pool(processes=8) as pool:
        for i, (path, dim) in enumerate(region_dirs):
            res = pool.apply_async(scan_region, ((path, dim),))
            results.append(((path, dim), res))
        merged = {'ids': collections.Counter(), 'id_meta': collections.Counter(),
                  'te_map': collections.defaultdict(collections.Counter),
                  'carp_te': collections.defaultdict(collections.Counter),
                  'carp_cover': collections.defaultdict(collections.Counter),
                  'density': {}, 'chunks': 0, 'dim0_density': {}}
        done = 0
        for (path, dim), res in results:
            r = res.get()
            done += 1
            if done % 100 == 0:
                print('done', done, '/', len(region_dirs))
            merged['ids'].update(r['ids'])
            for k, v in r['id_meta'].items():
                merged['id_meta'][k] += v
            for k, v in r['te_map'].items():
                merged['te_map'][k].update(v)
            for k, v in r['carp_te'].items():
                merged['carp_te'][k].update(v)
            for k, v in r['carp_cover'].items():
                merged['carp_cover'][k].update(v)
            for k, v in r['density'].items():
                merged['density'][k] = merged['density'].get(k, 0) + v
            merged['chunks'] += r['chunks']
    out = {'chunks': merged['chunks'],
           'ids': dict(merged['ids']),
           'id_meta': dict(merged['id_meta']),
           'te_map': {k: dict(v) for k, v in merged['te_map'].items()},
           'carp_te': {k: dict(v) for k, v in merged['carp_te'].items()},
           'carp_cover': {k: dict(v) for k, v in merged['carp_cover'].items()},
           'density': merged['density']}
    with open(OUT, 'w', encoding='utf-8') as f:
        json.dump(out, f, ensure_ascii=False)
    print('chunks:', out['chunks'])
    print('saved', OUT)


if __name__ == '__main__':
    main()
