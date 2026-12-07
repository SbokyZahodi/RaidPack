"""Inventory every light-emitting vanilla block in saves/projecty-world.

Read-only scan: decompress each region chunk, inspect section palettes and
block entity camo states, and record world coordinates of light sources.
No world file is modified; Minecraft is never started.
"""
from __future__ import annotations

import array
import json
import os
import struct
import sys
import zlib
from collections import Counter, defaultdict
from multiprocessing import Pool
from pathlib import Path

INSTANCE = Path(os.environ['APPDATA']) / \
    'PrismLauncher/instances/Project Y - TaCZ/minecraft'

# Blocks scheduled for removal: placed lamps and light blocks that clash
# with the mod's visual language.
REMOVE = {
    'minecraft:torch', 'minecraft:wall_torch',
    'minecraft:soul_torch', 'minecraft:soul_wall_torch',
    'minecraft:redstone_torch', 'minecraft:redstone_wall_torch',
    'minecraft:redstone_lamp',
    'minecraft:lantern', 'minecraft:soul_lantern',
    'minecraft:sea_lantern', 'minecraft:glowstone',
    'minecraft:shroomlight', 'minecraft:jack_o_lantern',
    'minecraft:light',
    'minecraft:sea_pickle',
    'minecraft:ochre_froglight', 'minecraft:verdant_froglight',
    'minecraft:pearlescent_froglight',
    'minecraft:candle', 'minecraft:white_candle', 'minecraft:orange_candle',
    'minecraft:magenta_candle', 'minecraft:light_blue_candle',
    'minecraft:yellow_candle', 'minecraft:lime_candle', 'minecraft:pink_candle',
    'minecraft:gray_candle', 'minecraft:light_gray_candle', 'minecraft:cyan_candle',
    'minecraft:purple_candle', 'minecraft:blue_candle', 'minecraft:brown_candle',
    'minecraft:green_candle', 'minecraft:red_candle', 'minecraft:black_candle',
}
# Light-emitting but natural/worldgen or functional; report only.
REPORT = {
    'minecraft:lava', 'minecraft:magma_block', 'minecraft:fire',
    'minecraft:soul_fire', 'minecraft:campfire', 'minecraft:soul_campfire',
    'minecraft:glow_lichen', 'minecraft:beacon', 'minecraft:conduit',
    'minecraft:respawn_anchor', 'minecraft:crying_obsidian', 'minecraft:end_rod',
    'minecraft:end_gateway', 'minecraft:nether_portal', 'minecraft:end_portal',
    'minecraft:amethyst_cluster', 'minecraft:large_amethyst_bud',
    'minecraft:medium_amethyst_bud', 'minecraft:small_amethyst_bud',
}
TARGET = REMOVE | REPORT


def bits_for(n: int) -> int:
    return max(4, (n - 1).bit_length())


def unpack(values, bits: int):
    mask = (1 << bits) - 1
    per = 64 // bits
    out = array.array('H')
    for value in values:
        value &= (1 << 64) - 1
        for i in range(per):
            out.append((value >> (i * bits)) & mask)
            if len(out) == 4096:
                return out
    while len(out) < 4096:
        out.append(0)
    return out


def read_region_chunks(path: Path):
    data = path.read_bytes()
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
                import gzip, io
                chunk = gzip.GzipFile(fileobj=io.BytesIO(raw)).read()
            else:
                chunk = raw
        except Exception:
            continue
        rx = int(path.name.split('.')[1])
        rz = int(path.name.split('.')[2])
        yield (rx * 32 + idx % 32, rz * 32 + idx // 32), chunk


class Reader:
    """Minimal NBT reader; keeps long-array contents for block_states.data."""

    __slots__ = ('d', 'i')

    def __init__(self, data):
        self.d = data
        self.i = 0

    def name(self):
        n = struct.unpack_from('>H', self.d, self.i)[0]
        self.i += 2 + n
        return n

    def compound(self):
        """Parse a compound body; long arrays become (start, count) spans."""
        d = self.d
        out = {}
        while True:
            t = d[self.i]
            self.i += 1
            if t == 0:
                return out
            n = struct.unpack_from('>H', d, self.i)[0]
            self.i += 2
            key = d[self.i:self.i + n].decode('utf-8', 'replace')
            self.i += n
            if t == 1:
                out[key] = d[self.i]
                self.i += 1
            elif t == 2:
                out[key] = struct.unpack_from('>H', d, self.i)[0]
                self.i += 2
            elif t == 3:
                out[key] = struct.unpack_from('>i', d, self.i)[0]
                self.i += 4
            elif t == 4:
                out[key] = struct.unpack_from('>q', d, self.i)[0]
                self.i += 8
            elif t == 5:
                out[key] = struct.unpack_from('>f', d, self.i)[0]
                self.i += 4
            elif t == 6:
                out[key] = struct.unpack_from('>d', d, self.i)[0]
                self.i += 8
            elif t == 7:
                n = struct.unpack_from('>i', d, self.i)[0]
                self.i += 4
                out[key] = bytes(d[self.i:self.i + n])
                self.i += n
            elif t == 8:
                n = struct.unpack_from('>H', d, self.i)[0]
                self.i += 2
                out[key] = d[self.i:self.i + n].decode('utf-8', 'replace')
                self.i += n
            elif t == 9:
                et = d[self.i]
                self.i += 1
                n = struct.unpack_from('>i', d, self.i)[0]
                self.i += 4
                if et == 10:
                    out[key] = [self.compound() for _ in range(n)]
                else:
                    out[key] = [self.value(et) for _ in range(n)]
            elif t == 10:
                out[key] = self.compound()
            elif t == 11:
                n = struct.unpack_from('>i', d, self.i)[0]
                self.i += 4
                out[key] = list(struct.unpack_from(f'>{n}i', d, self.i)) if n else []
                self.i += 4 * n
            elif t == 12:
                n = struct.unpack_from('>i', d, self.i)[0]
                self.i += 4
                out[key] = list(struct.unpack_from(f'>{n}q', d, self.i)) if n else []
                self.i += 8 * n
            else:
                raise ValueError(f'bad tag {t} at {self.i}')

    def value(self, t):
        d = self.d
        if t == 9:
            et = d[self.i]
            self.i += 1
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            if et == 10:
                return [self.compound() for _ in range(n)]
            return [self.value(et) for _ in range(n)]
        if t == 1:
            v = d[self.i]
            self.i += 1
            return v
        if t == 2:
            v = struct.unpack_from('>H', d, self.i)[0]
            self.i += 2
            return v
        if t == 3:
            v = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            return v
        if t == 4:
            v = struct.unpack_from('>q', d, self.i)[0]
            self.i += 8
            return v
        if t == 5:
            v = struct.unpack_from('>f', d, self.i)[0]
            self.i += 4
            return v
        if t == 6:
            v = struct.unpack_from('>d', d, self.i)[0]
            self.i += 8
            return v
        if t == 7:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = bytes(d[self.i:self.i + n])
            self.i += n
            return v
        if t == 8:
            n = struct.unpack_from('>H', d, self.i)[0]
            self.i += 2 + n
            return d[self.i - n:self.i].decode('utf-8', 'replace')
        if t == 11:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = array.array('i', d[self.i:self.i + 4 * n])
            self.i += 4 * n
            return v
        if t == 12:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = array.array('q', d[self.i:self.i + 8 * n])
            self.i += 8 * n
            return v
        raise ValueError(f'unexpected list element {t}')


def scan_chunk(cx, cz, chunk):
    """Return ((remove_hits, report_hits, framed_hits), chunk_key)."""
    remove_hits = []
    report_hits = []
    framed_hits = []
    r = Reader(chunk)
    tag = chunk[r.i]
    r.i += 1
    if tag != 10:
        return (remove_hits, report_hits, framed_hits)
    r.name()  # root name
    root = r.compound()
    sections = root.get('sections')
    if isinstance(sections, list):
        for sec in sections:
            if not isinstance(sec, dict) or 'block_states' not in sec:
                continue
            sy = sec.get('Y', 0)
            if sy > 127 or sy < -128:
                sy = sy - 256 if sy > 127 else sy
            bs = sec['block_states']
            if not isinstance(bs, dict):
                continue
            palette = bs.get('palette')
            if not isinstance(palette, list):
                continue
            names = [e.get('Name') if isinstance(e, dict) else None for e in palette]
            hit_ids = [i for i, n in enumerate(names) if n in TARGET]
            if not hit_ids:
                continue
            data = bs.get('data')
            indices = unpack(data, bits_for(len(palette))) if data else \
                array.array('H', [0]) * 1
            if not data:
                indices = array.array('H', [0] * 4096)
            for i in range(4096):
                pid = indices[i]
                if pid in hit_ids:
                    x = cx * 16 + (i & 15)
                    y = sy * 16 + (i >> 8)
                    z = cz * 16 + ((i >> 4) & 15)
                    entry = palette[pid]
                    props = entry.get('Properties') or {}
                    bucket = remove_hits if names[pid] in REMOVE else report_hits
                    bucket.append((x, y, z, names[pid], json.dumps(props, sort_keys=True)))
    bes = root.get('block_entities')
    if isinstance(bes, list):
        for be in bes:
            if not isinstance(be, dict):
                continue
            bid = be.get('id')
            camo = be.get('camo')
            camo_name = None
            if isinstance(camo, dict):
                st = camo.get('state')
                if isinstance(st, dict):
                    camo_name = st.get('Name')
            if camo_name and camo_name in TARGET:
                framed_hits.append((be.get('x'), be.get('y'), be.get('z'), bid, camo_name))
    return (remove_hits, report_hits, framed_hits)


def scan_region(path: Path):
    remove_hits, report_hits, framed_hits = [], [], []
    chunks = 0
    failures = []
    for key, chunk in read_region_chunks(path):
        chunks += 1
        try:
            a, b, c = scan_chunk(key[0], key[1], chunk)
        except Exception as exc:
            failures.append((key, repr(exc)))
            continue
        remove_hits.extend(a)
        report_hits.extend(b)
        framed_hits.extend(c)
    return str(path), chunks, failures, remove_hits, report_hits, framed_hits


def main():
    world = INSTANCE / 'saves/projecty-world'
    out = Path(sys.argv[1]) if len(sys.argv) > 1 else Path('light_scan.json')
    regions = sorted((world / 'region').glob('r.*.*.mca'))
    remove, report, framed = [], [], []
    chunk_total = 0
    failures = []
    region_meta = []
    with Pool(8) as pool:
        for path, chunks, chunk_failures, a, b, c in pool.map(scan_region, regions):
            remove.extend(a)
            report.extend(b)
            framed.extend(c)
            chunk_total += chunks
            failures.extend((path,) + f for f in chunk_failures)
            if a or b or c:
                region_meta.append({'region': path, 'chunks': chunks,
                                    'remove': len(a), 'report': len(b), 'framed': len(c)})
    counts = Counter(h[3] for h in remove)
    report_counts = Counter(h[3] for h in report)
    framed_counts = Counter(h[4] for h in framed)
    # Cluster cells into 64x64 footprints for readability.
    clusters = defaultdict(Counter)
    for x, y, z, name, props in remove:
        clusters[(x // 64 * 64, z // 64 * 64)][name] += 1
    report_clusters = defaultdict(Counter)
    for x, y, z, name, props in report:
        report_clusters[(x // 64 * 64, z // 64 * 64)][name] += 1
    result = {
        'world': str(world),
        'regions_scanned': len(regions),
        'chunks_scanned': chunk_total,
        'parse_failures': len(failures),
        'failure_samples': [list(f) for f in failures[:20]],
        'remove_total': len(remove),
        'remove_counts': dict(counts.most_common()),
        'report_total': len(report),
        'report_counts': dict(report_counts.most_common()),
        'framed_total': len(framed),
        'framed_counts': dict(framed_counts.most_common()),
        'clusters_64x64': {f'{k[0]},{k[1]}': dict(v) for k, v in sorted(clusters.items())},
        'report_clusters_64x64': {f'{k[0]},{k[1]}': dict(v)
                                  for k, v in sorted(report_clusters.items())},
        'regions_with_hits': region_meta,
        'positions': [[h[0], h[1], h[2], h[3], h[4]] for h in remove],
        'report_positions': [[h[0], h[1], h[2], h[3], h[4]] for h in report],
        'framed_positions': [list(map(str, h)) for h in framed],
    }
    out.write_text(json.dumps(result), encoding='utf-8')
    print(json.dumps({k: v for k, v in result.items()
                      if k not in ('positions', 'report_positions', 'framed_positions')},
                     indent=2))


if __name__ == '__main__':
    main()
