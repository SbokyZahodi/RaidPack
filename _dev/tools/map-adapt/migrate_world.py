import os, sys, json, zlib, struct, shutil, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nbtlib import get, get_list, nibget
from scan_world import FastReader, read_region_chunks
from migrate_rules import MAPPING, CARP_IDS, CARP_EXT_AIR, CARP_DEFAULT, CHEST_IDS, VANILLA_TE

WORLD = os.path.expanduser(r'~\Downloads\saves\STALCRAFT MAP v2')
OUT_WORLD = os.path.expanduser(r'~\AppData\Local\Temp\opencode\map_adapt\output\STALCRAFT-Zone-1.20.1')

AIR = (0, 0)

COPY_SKIP_DIRS = {'players'}
COPY_SKIP_FILES = {'level.dat_old', 'level.dat_mcr', 'session.lock'}


def cover_to_block(v):
    if v is None:
        return CARP_DEFAULT
    v &= 0xFFFF
    meta = v >> 12
    bid = v & 0xFFF
    if bid in MAPPING:
        nid, nm = MAPPING[bid]
        return (nid, meta if nm == -1 else nm)
    return (bid, meta)


class Writer:
    def __init__(self):
        self.b = bytearray()

    def _s(self, s):
        e = s.encode('utf-8')
        self.b += struct.pack('>H', len(e)) + e

    def payload(self, t, v):
        b = self.b
        if t == 1:
            b.append(v & 0xFF)
        elif t == 2:
            b += struct.pack('>h', v)
        elif t == 3:
            b += struct.pack('>i', v)
        elif t == 4:
            b += struct.pack('>q', v)
        elif t == 5:
            b += struct.pack('>f', v)
        elif t == 6:
            b += struct.pack('>d', v)
        elif t == 7:
            b += struct.pack('>i', len(v)) + bytes(v)
        elif t == 8:
            self._s(v)
        elif t == 9:
            et, items = v
            b += struct.pack('>Bi', et, len(items))
            for it in items:
                self.payload(et, it)
        elif t == 10:
            for name, (tt, vv) in v.items():
                b.append(tt)
                self._s(name)
                self.payload(tt, vv)
            b.append(0)
        elif t == 11:
            b += struct.pack('>i', len(v))
            if v:
                b += struct.pack('>%di' % len(v), *v)
        elif t == 12:
            b += struct.pack('>i', len(v))
            if v:
                b += struct.pack('>%dq' % len(v), *v)
        else:
            raise ValueError('bad tag %d' % t)


def write_nbt_root(name, compound):
    w = Writer()
    w.b.append(10)
    w._s(name)
    w.payload(10, compound)
    return bytes(w.b)


def make_chest_te(x, y, z):
    return {'id': (8, 'Chest'), 'x': (3, x), 'y': (3, y), 'z': (3, z)}


def migrate_chunk(chunk):
    """Migrate one decompressed chunk. Returns (new_bytes, replaced_count) or (None, 0) on parse error."""
    fr = FastReader(chunk)
    try:
        rt = fr.u1()
        rn = fr.i2()
        root_name = fr.s(rn)
        root = fr.payload(rt)
    except Exception:
        return None, 0

    level = get(root, 'Level')
    if level is None:
        top = root.get('')
        if top and top[0] == 10:
            level = get(top[1], 'Level')
    if not level:
        return None, 0

    cx = get(level, 'xPos')
    cz = get(level, 'zPos')
    if cx is None or cz is None:
        return None, 0

    sections = get_list(level, 'Sections')

    # carpenter covers by world position
    carp = {}
    keep_tes = []
    for te in get_list(level, 'TileEntities'):
        tid = get(te, 'id', '')
        if tid.startswith('TileEntityCarpenters'):
            x, y, z = get(te, 'x', 0), get(te, 'y', 0), get(te, 'z', 0)
            carp[(x, y, z)] = get(te, 'cover_6')
            continue
        if tid in VANILLA_TE:
            keep_tes.append(te)

    chest_positions = []
    replaced = 0
    for sec in sections:
        blocks = get(sec, 'Blocks')
        if blocks is None:
            continue
        sec_y = get(sec, 'Y', 0)
        add = get(sec, 'Add')
        data_arr = get(sec, 'Data')
        ba = bytearray(blocks)
        da = bytearray(data_arr) if data_arr is not None else None
        aa = bytearray(add) if add is not None else None
        for i in range(len(ba)):
            b = ba[i]
            if aa is not None:
                b |= nibget(aa, i) << 8
            if b == 0:
                continue
            if b in CARP_IDS:
                lx = i & 15
                lz = (i >> 4) & 15
                ly = (i >> 8) & 15
                pos = (cx * 16 + lx, sec_y * 16 + ly, cz * 16 + lz)
                if b in CARP_EXT_AIR:
                    new = AIR
                else:
                    new = cover_to_block(carp.get(pos))
            elif b in MAPPING:
                new = MAPPING[b]
            else:
                continue
            meta = nibget(da, i) if da is not None else 0
            nid, nm = new
            if nm == -1:
                nm = meta
            if nid == b and nm == meta:
                continue
            ba[i] = nid & 0xFF
            if aa is not None:
                j = i >> 1
                if i & 1:
                    aa[j] = aa[j] & 0x0F
                else:
                    aa[j] = aa[j] & 0xF0
            if da is not None:
                nibset_local(da, i, nm)
            if b in CHEST_IDS:
                chest_positions.append((cx * 16 + (i & 15), sec_y * 16 + ((i >> 8) & 15), cz * 16 + ((i >> 4) & 15)))
            replaced += 1
        sec['Blocks'] = (7, bytes(ba))
        if da is not None:
            sec['Data'] = (7, bytes(da))
        if aa is not None:
            # drop Add if fully zero
            if not any(aa):
                sec.pop('Add', None)
            else:
                sec['Add'] = (7, bytes(aa))

    if chest_positions:
        for (x, y, z) in chest_positions:
            keep_tes.append(make_chest_te(x, y, z))
    level['TileEntities'] = (9, (10, keep_tes))

    out = write_nbt_root(root_name, root)
    return out, replaced


def nibset_local(arr, i, v):
    if i & 1:
        arr[i >> 1] = (arr[i >> 1] & 0x0F) | ((v & 0xF) << 4)
    else:
        arr[i >> 1] = (arr[i >> 1] & 0xF0) | (v & 0xF)


def migrate_region(args):
    src, dst = args
    data = open(src, 'rb').read()
    if len(data) < 8192:
        shutil.copyfile(src, dst)
        return 0, 0
    out = bytearray(b'\x00' * 8192)
    sector = 2
    total_replaced = 0
    total_chunks = 0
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
                import gzip, io
                chunk = gzip.GzipFile(fileobj=io.BytesIO(raw)).read()
            else:
                chunk = raw
        except Exception:
            continue
        total_chunks += 1
        new_chunk, rep = migrate_chunk(chunk)
        if new_chunk is None:
            new_chunk = chunk
        total_replaced += rep
        comp_data = zlib.compress(new_chunk, 1)
        n = len(comp_data) + 5
        sectors = (n + 4095) // 4096
        if sectors > 255:
            continue
        entry = struct.pack('>I', sector) [1:] + bytes([sectors])
        out[idx * 4:idx * 4 + 4] = entry
        ts = struct.unpack_from('>I', data, 1024 + idx * 4)[0]
        out[1024 + idx * 4:1028 + idx * 4] = struct.pack('>I', ts)
        hdr = struct.pack('>I', len(comp_data) + 1) + bytes([2])
        blob = hdr + comp_data
        blob += b'\x00' * (sectors * 4096 - len(blob))
        out.extend(blob)
        sector += sectors
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    open(dst, 'wb').write(bytes(out))
    return total_chunks, total_replaced


def copy_tree():
    for root, dirs, files in os.walk(WORLD):
        rel = os.path.relpath(root, WORLD)
        if rel == '.':
            dirs[:] = [d for d in dirs if d not in COPY_SKIP_DIRS and d not in ('region', 'DIM-1', 'DIM1')]
            for f in files:
                if f in COPY_SKIP_FILES:
                    continue
                src = os.path.join(root, f)
                dst = os.path.join(OUT_WORLD, f)
                shutil.copy2(src, dst)
        else:
            # data, customnpcs, NEI etc.
            for f in files:
                src = os.path.join(root, f)
                dst = os.path.join(OUT_WORLD, rel, f)
                os.makedirs(os.path.dirname(dst), exist_ok=True)
                shutil.copy2(src, dst)


def collect_regions():
    import collections
    bycoord = collections.defaultdict(list)
    for sub in ('region', os.path.join('DIM-1', 'region'), os.path.join('DIM1', 'region')):
        d = os.path.join(WORLD, sub)
        if not os.path.isdir(d):
            continue
        for n in os.listdir(d):
            if not n.startswith('r.'):
                continue
            try:
                body = n[2:]
                ext = body.rsplit('.', 1)[-1]
                coords = body[:body.rfind('.')]
                rx, rz = coords.split('.')
                rx = int(rx)
                rz = int(rz)
            except Exception:
                continue
            src = os.path.join(d, n)
            bycoord[(sub, rx, rz)].append(src)
    tasks = []
    for (sub, rx, rz), srcs in bycoord.items():
        # prefer .mca (the extension the game actually reads), then newest, then largest
        def rank(p):
            mca = p.lower().endswith('.mca')
            return (0 if mca else 1, -os.path.getmtime(p), -os.path.getsize(p))
        src = sorted(srcs, key=rank)[0]
        dst = os.path.join(OUT_WORLD, sub, 'r.%d.%d.mca' % (rx, rz))
        tasks.append((src, dst))
    return tasks


def main():
    tasks = collect_regions()
    print('regions to migrate:', len(tasks))
    from multiprocessing import Pool
    total_chunks = 0
    total_replaced = 0
    with Pool(processes=8) as pool:
        for i, (c, r) in enumerate(pool.imap_unordered(migrate_region, tasks, chunksize=4)):
            total_chunks += c
            total_replaced += r
            if (i + 1) % 100 == 0:
                print('done', i + 1, '/', len(tasks))
    print('chunks:', total_chunks, 'blocks replaced:', total_replaced)


if __name__ == '__main__':
    main()
