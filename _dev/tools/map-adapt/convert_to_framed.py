"""Convert carpenter blocks to FramedBlocks in the upgraded 1.20.1 world. v4.

CB 3.x uses ONE universal tile entity for every block; the legacy TE name
"TileEntityCarpentersSlope" in this world covers all of them. The BLOCK ID
therefore selects the block type (per the pack config):
  2401 Slope    2402 Stairs   2403 Barrier  2404 Gate
  2405 Block    2406 Button   2407 Lever    2408 PressurePlate
  2409 DaylightSensor  2410 Hatch  2411 Door  2412 Bed  2413 Ladder
and the TE "data" is that block type's own parameter (Slope.java id etc.).

Conversion:
  2401 -> framed corner/half slopes (exact table from Slope.java)
  2402 -> framed_sloped_stairs (facing + top)
  2403 -> framed_fence          2404 -> framed_gate
  2405 -> plain vanilla block of the cover material (walls!)
  2413 -> framed_ladder
  buttons/levers/plates/sensors/hatches/doors/beds -> air (no faithful analog)

The script is idempotent: it rewrites every carpenter position (replacing the
previous conversion result) and keeps exactly one framed_tile block entity per
FramedBlocks position.
"""
import os, sys, json, gzip, struct, zlib, collections
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from nbtlib import read_nbt, write_nbt, get, get_list, set_value

WORLD = os.path.expanduser(r'~\AppData\Roaming\PrismLauncher\instances\Project Y - TaCZ\minecraft\saves\STALCRAFT-Zone-1.20.1')
CARP = os.path.expanduser(r'~\AppData\Local\Temp\opencode\carp_map.json.gz')
COVERS = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'cover_map.json')

AIR = 'minecraft:air'


def slope_state(idx):
    """CB slope id (Slope.java) -> (fb block name, facing, type or None)."""
    if idx <= 3:
        # corner ramps: descent corner SE/NW/NE/SW -> facing north/south/west/east
        return 'framedblocks:framed_corner_slope', ['north', 'south', 'west', 'east'][idx], 'horizontal_bottom_left'
    if idx <= 7:
        # upper-half steep wedges descending N/S/W/E -> high side opposite
        return 'framedblocks:framed_slope', ['south', 'north', 'east', 'west'][idx - 4], 'top'
    if idx <= 11:
        # lower-half steep wedges
        return 'framedblocks:framed_slope', ['south', 'north', 'east', 'west'][idx - 8], 'bottom'
    if idx <= 19:
        # inner corners, NEG upper (12-15: SE,NW,NE,SW), POS lower (16-19)
        return 'framedblocks:framed_inner_corner_slope', ['north', 'south', 'west', 'east'][idx % 4], ('top' if idx <= 15 else 'bottom')
    if idx <= 27:
        # outer corners, NEG (20-23), POS (24-27)
        return 'framedblocks:framed_corner_slope', ['north', 'south', 'west', 'east'][idx % 4], ('top' if idx <= 23 else 'bottom')
    if idx <= 35:
        # oblique inner corners
        return 'framedblocks:framed_inner_corner_slope', ['north', 'south', 'west', 'east'][idx % 4], ('top' if idx <= 31 else 'bottom')
    if idx <= 43:
        # oblique outer corners
        return 'framedblocks:framed_corner_slope', ['north', 'south', 'west', 'east'][idx % 4], ('top' if idx <= 39 else 'bottom')
    if idx == 44:
        return 'framedblocks:framed_slope', 'north', 'top'
    if idx == 45:
        return 'framedblocks:framed_slope', 'north', 'bottom'
    if idx <= 49:
        # prism 1P: N/S/W/E -> high side opposite
        return 'framedblocks:framed_slope', ['south', 'north', 'east', 'west'][idx - 46], 'bottom'
    if idx == 50:
        return 'framedblocks:framed_double_half_slope', 'north', None
    if idx == 51:
        return 'framedblocks:framed_double_half_slope', 'east', None
    if idx <= 55:
        # 2P corners SE/NW/NE/SW
        return 'framedblocks:framed_corner_slope', ['north', 'south', 'west', 'east'][idx - 52], 'bottom'
    if idx <= 60:
        return 'framedblocks:framed_pyramid', 'north', None
    if idx <= 64:
        # prism wedge N/S/W/E
        return 'framedblocks:framed_slope', ['south', 'north', 'east', 'west'][idx - 61], 'bottom'
    return 'framedblocks:framed_slope', 'north', None


def stairs_state(idx):
    """CB stairs id (Stairs.java) -> (facing, top)."""
    if idx <= 3:
        # diagonal stairs SE/NW/NE/SW approximated with cardinal facings
        return ['north', 'south', 'west', 'east'][idx], False
    if idx <= 7:
        # NEG stairs (upper half) descending N/S/W/E
        return ['south', 'north', 'east', 'west'][idx - 4], True
    if idx <= 11:
        # POS stairs (lower half)
        return ['south', 'north', 'east', 'west'][idx - 8], False
    if idx <= 19:
        return ['north', 'south', 'west', 'east'][idx % 4], idx <= 15
    if idx <= 27:
        return ['north', 'south', 'west', 'east'][idx % 4], idx <= 23
    return 'north', False


def target_for(bid, raw, cover, cover_map, cur_name):
    """CB block type + data -> conversion target.

    ('fb', name, props)  place FramedBlocks block (props dict, may be empty)
    ('vanilla', name)    place plain block
    ('air',)             place air
    """
    if bid == 2401:
        name, facing, type_prop = slope_state(raw & 0x7F)
        props = {'facing': facing}
        if type_prop:
            props['type'] = type_prop
        return ('fb', name, props)
    if bid == 2402:
        facing, top = stairs_state(raw & 0x7F)
        props = {'facing': facing}
        if top:
            props['top'] = 'true'
        return ('fb', 'framedblocks:framed_sloped_stairs', props)
    if bid == 2403:
        # Barrier data: bits 0-3 = type (0 vanilla, 4 picket, 5 shadowbox,
        # 6 wall), bit 4 = center post.  Solid wall panels become plain cover
        # blocks; open fence types become FramedBlocks fences.
        btype = raw & 0xF
        if btype == 6:
            camo = cover_map.get(str(cover))
            return ('vanilla', camo['Name'] if camo else 'minecraft:oak_planks')
        return ('fb', 'framedblocks:framed_fence', {})
    if bid == 2404:
        return ('fb', 'framedblocks:framed_gate', {'facing': 'north'})
    if bid == 2405:
        camo = cover_map.get(str(cover))
        return ('vanilla', camo['Name'] if camo else 'minecraft:oak_planks')
    if bid == 2413:
        return ('fb', 'framedblocks:framed_ladder', {})
    return ('air',)


def make_palette_entry(name, props):
    e = {'Name': (8, name)}
    if props:
        e['Properties'] = (10, dict((k, (8, v)) for k, v in props.items()))
    return e


def make_be(x, y, z, camo_name):
    return {
        'id': (8, 'framedblocks:framed_tile'),
        'keepPacked': (1, 0),
        'x': (3, x), 'y': (3, y), 'z': (3, z),
        'camo': (10, {'type': (8, 'framedblocks:block'), 'state': (10, {'Name': (8, camo_name)})}),
        'glowing': (1, 0),
        'intangible': (1, 0),
        'reinforced': (1, 0),
        'updated': (1, 0),
    }


def entry_name(entry):
    return get(entry, 'Name', '')


def entry_props(entry):
    p = get(entry, 'Properties')
    return p if p else {}


def sec_y(s):
    y = get(s, 'Y', 0)
    return y - 256 if y > 127 else y


def bits_for(palette_len):
    if palette_len <= 1:
        return 4
    return max(4, (palette_len - 1).bit_length())


def unpack(data_longs, bits):
    epl = 64 // bits
    mask = (1 << bits) - 1
    out = []
    for v in data_longs:
        for j in range(epl):
            out.append((v >> (j * bits)) & mask)
            if len(out) >= 4096:
                return out
    while len(out) < 4096:
        out.append(0)
    return out


def pack(indices, bits):
    epl = 64 // bits
    longs = []
    for i in range(0, 4096, epl):
        v = 0
        for j, idx in enumerate(indices[i:i + epl]):
            v |= (idx & ((1 << bits) - 1)) << (j * bits)
        if v >= (1 << 63):
            v -= (1 << 64)
        longs.append(v)
    return longs


def find_palette_index(pal, name, props):
    for k, e in enumerate(pal):
        if entry_name(e) != name:
            continue
        ep = entry_props(e)
        f = get(ep, 'facing') if ep else None
        t = get(ep, 'type') if ep else None
        tp = get(ep, 'top') if ep else None
        if f == props.get('facing') and t == props.get('type') and tp == props.get('top'):
            return k
    return None


def chunk_has_content(root):
    for sec in get_list(root, 'sections'):
        bs = get(sec, 'block_states')
        if not bs:
            continue
        pal = get_list(bs, 'palette')
        if len(pal) > 1:
            return True
    if get(root, 'blending_data') is not None:
        return True
    if get(root, 'TerrainPopulated') is not None:
        return True
    return False


def convert_chunk(root, positions, cover_map, stats):
    """Returns True if the chunk was modified."""
    changed = False
    status = get(root, 'Status')
    if status is not None and status != 'minecraft:full' and chunk_has_content(root):
        set_value(root, 'Status', 8, 'minecraft:full')
        stats['status_forced'] += 1
        changed = True

    pos_by_sec = collections.defaultdict(list)
    for (x, y, z, bid, raw, cover) in positions:
        pos_by_sec[y >> 4].append((x, y, z, bid, raw, cover))

    bes = get_list(root, 'block_entities')
    be_at = {}
    for k, b in enumerate(bes):
        if get(b, 'id') == 'framedblocks:framed_tile':
            be_at[(get(b, 'x'), get(b, 'y'), get(b, 'z'))] = k
    removed = set()
    bes_changed = False

    def drop_be(key):
        k = be_at.get(key)
        if k is not None and k not in removed:
            bes[k] = None
            removed.add(key)
            return True
        return False

    for sec in get_list(root, 'sections'):
        sy = sec_y(sec)
        if sy not in pos_by_sec:
            continue
        bs = get(sec, 'block_states')
        if bs is None:
            continue
        pal = get_list(bs, 'palette')
        if not pal:
            continue
        dat = get(bs, 'data')
        if dat is None:
            indices = [0] * 4096
        else:
            indices = unpack(dat, bits_for(len(pal)))

        dirty = False
        for (x, y, z, bid, raw, cover) in pos_by_sec[sy]:
            i = (y & 15) * 256 + (z & 15) * 16 + (x & 15)
            cur = pal[indices[i]] if indices[i] < len(pal) else pal[0]
            cur_name = entry_name(cur)
            target = target_for(bid, raw, cover, cover_map, cur_name)
            key = (x, y, z)
            if target[0] == 'air':
                if cur_name != AIR:
                    zero = find_palette_index(pal, AIR, {})
                    if zero is None:
                        pal.append(make_palette_entry(AIR, {}))
                        zero = len(pal) - 1
                    indices[i] = zero
                    dirty = True
                if drop_be(key):
                    bes_changed = True
                stats['air'] += 1
            elif target[0] == 'vanilla':
                name = target[1]
                if cur_name != name:
                    pidx = find_palette_index(pal, name, {})
                    if pidx is None:
                        pal.append(make_palette_entry(name, {}))
                        pidx = len(pal) - 1
                    indices[i] = pidx
                    dirty = True
                if drop_be(key):
                    bes_changed = True
                stats['vanilla'] += 1
            else:
                _, name, props = target
                pidx = find_palette_index(pal, name, props)
                if pidx is None:
                    pal.append(make_palette_entry(name, props))
                    pidx = len(pal) - 1
                if indices[i] != pidx:
                    indices[i] = pidx
                    dirty = True
                camo_entry = cover_map.get(str(cover))
                camo_name = camo_entry['Name'] if camo_entry else (cur_name if cur_name.startswith('minecraft:') else 'minecraft:oak_planks')
                k = be_at.get(key)
                if k is not None and k not in removed:
                    b = bes[k]
                    camo = get(b, 'camo')
                    if camo is not None:
                        st = get(camo, 'state')
                        if st is not None and get(st, 'Name') != camo_name:
                            st['Name'] = (8, camo_name)
                            bes_changed = True
                else:
                    bes.append(make_be(x, y, z, camo_name))
                    be_at[key] = len(bes) - 1
                    bes_changed = True
                stats['fb'] += 1
            stats['positions'] += 1

        if dirty:
            set_value(bs, 'data', 12, pack(indices, bits_for(len(pal))))
            changed = True

    if bes_changed:
        bes = [b for b in bes if b is not None]
        root['block_entities'] = (9, (10, bes))
    return changed


_CARP_BY_CHUNK = None
_COVER_MAP = None


def _init_worker():
    global _CARP_BY_CHUNK, _COVER_MAP
    cover_map = json.load(open(COVERS, encoding='utf-8'))
    carp = json.load(gzip.open(CARP, 'rt', encoding='utf-8'))
    by_chunk = collections.defaultdict(list)
    for (x, y, z, bid, raw, cover) in carp.get('0', []):
        by_chunk[(x >> 4, z >> 4)].append((x, y, z, bid, raw, cover))
    _CARP_BY_CHUNK = dict(by_chunk)
    _COVER_MAP = cover_map


def process_region(path):
    stats = collections.Counter()
    data = open(path, 'rb').read()
    if len(data) < 8192:
        return stats
    out = bytearray(b'\x00' * 8192)
    sector = 2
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
            chunk = zlib.decompress(raw) if comp == 2 else raw
        except Exception:
            continue
        try:
            rn, root = read_nbt(chunk)
        except Exception:
            stats['parse_fail'] += 1
            continue
        new_chunk = chunk
        if 'Level' not in root and get(root, 'Status') is not None:
            cx = get(root, 'xPos')
            cz = get(root, 'zPos')
            positions = _CARP_BY_CHUNK.get((cx, cz)) if cx is not None and cz is not None else None
            try:
                if convert_chunk(root, positions or [], _COVER_MAP, stats):
                    new_chunk = write_nbt(rn, root)
            except Exception:
                stats['convert_fail'] += 1
                if stats['convert_fail'] <= 3:
                    import traceback
                    traceback.print_exc()
                    print('chunk', cx, cz, 'positions', len(positions) if positions else 0)
        comp_data = zlib.compress(new_chunk, 1)
        n = len(comp_data) + 5
        sectors = (n + 4095) // 4096
        if sectors > 255:
            stats['too_big'] += 1
            continue
        out[idx * 4:idx * 4 + 4] = struct.pack('>I', sector)[1:] + bytes([sectors])
        ts = struct.unpack_from('>I', data, 1024 + idx * 4)[0]
        out[1024 + idx * 4:1028 + idx * 4] = struct.pack('>I', ts)
        blob = struct.pack('>I', len(comp_data) + 1) + bytes([2]) + comp_data
        blob += b'\x00' * (sectors * 4096 - len(blob))
        out.extend(blob)
        sector += sectors
    open(path, 'wb').write(bytes(out))
    return stats


def main():
    carp = json.load(gzip.open(CARP, 'rt', encoding='utf-8'))
    print('carpenter positions:', len(carp.get('0', [])))
    rdir = os.path.join(WORLD, 'region')
    tasks = [os.path.join(rdir, n) for n in sorted(os.listdir(rdir))]
    print('regions to process:', len(tasks))

    from multiprocessing import Pool
    total = collections.Counter()
    with Pool(processes=8, initializer=_init_worker) as pool:
        for i, stats in enumerate(pool.imap_unordered(process_region, tasks, chunksize=2)):
            total.update(stats)
            if (i + 1) % 100 == 0:
                print('done', i + 1, '/', len(tasks))
    print(dict(total))


if __name__ == '__main__':
    main()
