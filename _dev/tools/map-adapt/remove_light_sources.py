"""Remove every vanilla light-emitting block from saves/projecty-world.

The scan (scan_light_sources) found placed lamps вЂ” lanterns, sea lanterns,
glowstone, redstone lamps and torches, jack o'lanterns and invisible light
blocks вЂ” that clash with the mod's visual language. This script deletes them:
free-standing lamps become air; lamps flush with a surface are patched with the
surrounding material so no hole is left behind. FramedBlocks camouflaged as a
light block keep their shape but get a surrounding-material camouflage.

Dry-run by default; --apply holds session.lock, stages regions, keeps a
SHA-256 backup and an exact journal, and verifies the result. It never starts
Minecraft; ZCraft lighting props (deng_*, tan_zhao_deng_*, sfz_taideng*) and
natural/worldgen light (lava, fire, glow lichen) are not touched.
"""
from __future__ import annotations

import argparse
import array
import ast
import copy
import gzip
import hashlib
import json
import os
import shutil
import struct
import tempfile
from collections import Counter, defaultdict
from datetime import datetime
from multiprocessing import Pool
from pathlib import Path

from dress_agroprom import (AIR, INSTANCE, PLANTS, WorldView,
                            digest, stage_plan)
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from scan_light_sources import REMOVE, REPORT, bits_for, read_region_chunks, unpack

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path.home() / 'Documents/Project Y Backups'

# Materials that must never be copied as a patch: dynamic or authored blocks
# whose state alone is not the whole story.
NO_PATCH_PREFIX = ('framedblocks:', 'zcraft_decorations:')
NO_PATCH_EXACT = {'minecraft:lava', 'minecraft:water', 'minecraft:light'}
NO_PATCH_SUFFIX = ('_torch', '_wall_torch', '_sign', '_banner', 'candle',
                   'lantern', 'glowstone', 'sea_lantern', 'shroomlight',
                   'jack_o_lantern', '_door', 'trapdoor', '_button',
                   '_pressure_plate', 'collision_proxy', '_head', '_skull')

AIR_STATE = {'Name': (8, 'minecraft:air')}
NEIGHBOURS = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))


def section_hits(chunk):
    """Yield (x_in_chunk, y, z_in_chunk, name) for REMOVE palette entries."""
    r = Reader(chunk)
    tag = chunk[r.i]
    r.i += 1
    if tag != 10:
        return
    r.name()
    root = r.compound()
    sections = root.get('sections')
    if not isinstance(sections, list):
        return
    for sec in sections:
        if not isinstance(sec, dict) or 'block_states' not in sec:
            continue
        sy = sec.get('Y', 0)
        sy = sy - 256 if sy > 127 else sy
        bs = sec['block_states']
        if not isinstance(bs, dict):
            continue
        palette = bs.get('palette')
        if not isinstance(palette, list):
            continue
        names = [e.get('Name') if isinstance(e, dict) else None for e in palette]
        wanted = {i for i, n in enumerate(names) if n in REMOVE}
        if not wanted:
            continue
        data = bs.get('data')
        ids = unpack(data, bits_for(len(palette))) if data else [0] * 4096
        for i in range(4096):
            if ids[i] in wanted:
                yield sy * 16 + (i >> 8), (i >> 4) & 15, i & 15, names[ids[i]]


def be_camo_hits(chunk):
    """Yield (x_in_chunk, y, z_in_chunk, camo_name) for framed light camo."""
    r = Reader(chunk)
    tag = chunk[r.i]
    r.i += 1
    if tag != 10:
        return
    r.name()
    root = r.compound()
    bes = root.get('block_entities')
    if not isinstance(bes, list):
        return
    for be in bes:
        if not isinstance(be, dict):
            continue
        camo = be.get('camo')
        if not isinstance(camo, dict):
            continue
        state = camo.get('state')
        name = state.get('Name') if isinstance(state, dict) else None
        if name in REMOVE:
            yield be.get('y', 0), be.get('z', 0), be.get('x', 0), name


class Reader:
    """Minimal NBT reader over plain dicts (scan only; writes use nbtlib)."""

    __slots__ = ('d', 'i')

    def __init__(self, data):
        self.d = data
        self.i = 0

    def name(self):
        n = struct.unpack_from('>H', self.d, self.i)[0]
        self.i += 2 + n
        return n

    def compound(self):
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
                out[key] = ([self.compound() for _ in range(n)] if et == 10
                            else [self.value(et) for _ in range(n)])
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
        if t == 8:
            n = struct.unpack_from('>H', d, self.i)[0]
            self.i += 2 + n
            return d[self.i - n:self.i].decode('utf-8', 'replace')
        if t == 7:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = bytes(d[self.i:self.i + n])
            self.i += n
            return v
        if t == 11:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = list(struct.unpack_from(f'>{n}i', d, self.i)) if n else []
            self.i += 4 * n
            return v
        if t == 12:
            n = struct.unpack_from('>i', d, self.i)[0]
            self.i += 4
            v = list(struct.unpack_from(f'>{n}q', d, self.i)) if n else []
            self.i += 8 * n
            return v
        raise ValueError(f'unexpected list element {t}')


def worker(path):
    out, camos, failures = [], [], []
    for (cx, cz), chunk in read_region_chunks(path):
        try:
            for y, z_in, x_in, name in section_hits(chunk):
                out.append((cx * 16 + x_in, y, cz * 16 + z_in, name))
            for y, z_in, x_in, name in be_camo_hits(chunk):
                camos.append((cx * 16 + x_in, y, cz * 16 + z_in, name))
        except Exception as exc:
            failures.append(((cx, cz), repr(exc)))
            continue
    return out, camos, failures


def load_scope():
    """Raid location contours and the mod's own anomaly light positions."""
    zones = json.loads((WORLD / 'project_y_zones.json').read_text(encoding='utf-8'))
    contours = [o for o in zones['objects'] if o.get('type') == 'raid'
                and o.get('points')]
    assert len(contours) == 4, ('Expected four raid contours', len(contours))
    data = gzip.open(WORLD / 'data/project_y_anomaly_lights.dat', 'rb').read()
    _, root = read_nbt(data)
    owned = set()
    for value in get(get(root, 'data', {}), 'positions', []):
        value &= (1 << 64) - 1

        def sign(val, bits):
            return val - (1 << bits) if val >= (1 << (bits - 1)) else val

        owned.add((sign(value >> 38, 26), sign(value & 0xfff, 12),
                   sign((value >> 12) & 0x3ffffff, 26)))
    return contours, owned


def inside(x, z, points):
    odd = False
    for a, b in zip(points, points[1:] + points[:1]):
        if (a['z'] > z) != (b['z'] > z) and x < ((b['x'] - a['x']) * (z - a['z'])
                                                / (b['z'] - a['z']) + a['x']):
            odd = not odd
    return odd


def scan_live():
    contours, owned = load_scope()
    regions = sorted((WORLD / 'region').glob('r.*.*.mca'))
    blocks, camos, failures, skipped = [], [], [], Counter()
    with Pool(8) as pool:
        results = pool.map(worker, regions)
    for chunk_hits, chunk_camos, chunk_failures in results:
        failures.extend(chunk_failures)
        for x, y, z, name in chunk_hits:
            if (x, y, z) in owned:
                skipped['anomaly_owned'] += 1
                continue
            zone = None
            for o in contours:
                lo, hi = o['min'], o['max']
                if lo['x'] <= x <= hi['x'] and lo['z'] <= z <= hi['z'] \
                        and inside(x + .5, z + .5, o['points']):
                    zone = o['id']
                    break
            if zone is None:
                skipped['outside_raid_zones'] += 1
                continue
            blocks.append((x, y, z, name, zone))
        for x, y, z, name in chunk_camos:
            zone = None
            for o in contours:
                lo, hi = o['min'], o['max']
                if lo['x'] <= x <= hi['x'] and lo['z'] <= z <= hi['z'] \
                        and inside(x + .5, z + .5, o['points']):
                    zone = o['id']
                    break
            if zone is None:
                skipped['outside_raid_zones'] += 1
                continue
            camos.append((x, y, z, name, zone))
    assert not failures, ('Chunk parse failures; plan would be incomplete',
                          failures[:10])
    return blocks, camos, dict(skipped)


class RemovalPlan:
    def __init__(self, view):
        self.view = view
        self.edits = {}
        self.bes = {}
        self.original = {}
        self.parts = Counter()
        self.camo_fixes = {}
        self.zones = {}
        self.details = {}

    def patch_choice(self, pos):
        kinds = [self.classify((pos[0] + dx, pos[1] + dy, pos[2] + dz))
                 for dx, dy, dz in NEIGHBOURS]
        solid = [b for kind, b in kinds if kind == 'solid']
        if len(solid) >= 3:
            return self.mode(solid), len(solid)
        if any(kind == 'air' for kind, _ in kinds):
            return AIR_STATE, len(solid)
        # Buried between authored or light blocks with too few solid faces:
        # adopt a decided neighbouring patch, else the solid faces, else air.
        near = [self.edits.get((pos[0] + dx, pos[1] + dy, pos[2] + dz))
                for dx, dy, dz in NEIGHBOURS]
        near = [p for p in near if p is not None]
        if solid:
            return self.mode(solid), len(solid)
        if near:
            return self.mode(near), len(solid)
        return AIR_STATE, len(solid)

    def mode(self, states):
        counts = Counter(repr(s) for s in states)
        return ast.literal_eval(counts.most_common(1)[0][0])

    def classify(self, pos):
        """('air'|'solid'|'light'|'other'|'unknown', state) for one neighbour."""
        try:
            block = self.view.block(pos)
            name = get(block, 'Name')
        except Exception:
            return 'unknown', None
        if name is None:
            return 'unknown', None
        if name in AIR or name in PLANTS:
            return 'air', block
        if name in REMOVE:
            return 'light', block
        if name in REPORT:
            return 'other', block
        if name.startswith(NO_PATCH_PREFIX) or any(s in name for s in NO_PATCH_SUFFIX):
            return 'other', block
        if pos in self.view.entities:
            return 'other', block
        return 'solid', block

    def build(self, hits, camos):
        for x, y, z, name, zone in sorted(hits):
            pos = (x, y, z)
            old = self.view.block(pos)
            assert get(old, 'Name') == name, \
                ('Scan and world disagree', pos, get(old, 'Name'), name)
            patch, solid_count = self.patch_choice(pos)
            self.original[pos] = copy.deepcopy(old)
            self.edits[pos] = patch
            self.parts[name] += 1
            self.zones[pos] = zone
            self.details[pos] = dict(solid=solid_count, zone=zone,
                                     after=get(patch, 'Name'))
        # FramedBlocks camouflaged as a light block: keep the shape, replace
        # the camouflage with the surrounding material.
        for x, y, z, camo_name, zone in sorted(camos):
            pos = (x, y, z)
            if pos in self.edits:
                raise ValueError('Framed camo hit on a light-block cell', pos)
            be = self.view.entities.get(pos)
            if be is None:
                raise ValueError('Framed camo hit without block entity', pos)
            camo = get(be, 'camo', {})
            state = get(camo, 'state', {})
            assert get(state, 'Name') == camo_name, ('Camo changed', pos, camo_name)
            block = self.view.block(pos)
            patch, solid_count = self.patch_choice(pos)
            assert get(patch, 'Name') != 'minecraft:air' or solid_count < 3, \
                ('No camouflage material for framed lamp', pos)
            new_be = copy.deepcopy(be)
            new_camo = get(new_be, 'camo', {})
            new_camo['state'] = (10, copy.deepcopy(patch))
            self.original[pos] = copy.deepcopy(block)
            self.edits[pos] = copy.deepcopy(block)  # block state itself unchanged
            self.bes[pos] = new_be
            self.camo_fixes[pos] = camo_name
            self.zones[pos] = zone
            self.details[pos] = dict(solid=solid_count, zone=zone,
                                     after='camo->' + get(patch, 'Name'))
        assert self.edits, 'No light sources found'

    def validate(self):
        for pos, patch in self.edits.items():
            assert pos in self.original
            if pos in self.bes:
                # Camo fix: block state unchanged, block entity camo replaced.
                before_be = self.view.entities.get(pos)
                assert get(get(get(before_be, 'camo', {}), 'state', {}), 'Name') \
                    in REMOVE
                assert get(get(get(self.bes[pos], 'camo', {}), 'state', {}),
                           'Name') not in REMOVE
                continue
            assert get(self.view.block(pos), 'Name') in REMOVE
            assert get(patch, 'Name') not in REMOVE


def inventory():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            hits, camos, skipped = scan_live()
            plan = RemovalPlan(WorldView(WORLD))
            plan.build(hits, camos)
            plan.validate()
            for root in plan.view.roots.values():
                assert read_nbt(write_nbt('', root))[1] == root, 'NBT round-trip failed'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='light-removal-stage-',
                                             dir=BACKUPS) as temporary:
                directory = Path(temporary)
                paths, chunks = stage_plan(plan, directory)
                halo = add_light_halo(plan, directory, paths, chunks)
                staged_sha = {p: digest(directory / Path(p).name) for p in paths}
                by_zone = Counter(plan.zones.values())
                summary = dict(
                    world=str(WORLD), cells=len(plan.edits), chunks=len(chunks),
                    light_only_chunks=len(halo), regions=sorted(paths),
                    removed=dict(plan.parts),
                    framed_camo_fixed=len(plan.camo_fixes),
                    by_zone=dict(by_zone), skipped=skipped,
                    patched_cells=sum(1 for d in plan.details.values()
                                      if d['after'] != 'minecraft:air'),
                    applied=False, game_tested=False)
                if not apply:
                    clusters = defaultdict(int)
                    for pos in plan.edits:
                        clusters[(plan.zones[pos], pos[0] // 64 * 64,
                                  pos[2] // 64 * 64)] += 1
                    summary['clusters_64x64'] = {
                        f'{k[0]}@{k[1]},{k[2]}': v
                        for k, v in sorted(clusters.items())}
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return summary
                before_files = inventory()
                backup = BACKUPS / (datetime.now().strftime('light-%Y%m%d-%H%M%S')
                                    + '-remove-light-sources')
                backup.mkdir()
                originals = {}
                for path in sorted(paths):
                    source = Path(path)
                    originals[path] = digest(source)
                    assert originals[path] == hashlib.sha256(
                        plan.view.regions[source]).hexdigest()
                    target = backup / 'region' / source.name
                    target.parent.mkdir(exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == originals[path]
                journal = [dict(pos=p, before=plan.original[p], after=b,
                                before_entity=plan.view.entities.get(p),
                                after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup), original_sha256=originals,
                               world_files_before=before_files)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                try:
                    assert inventory() == before_files, 'World changed during staging'
                    for path in sorted(paths):
                        os.replace(directory / Path(path).name, path)
                    assert all(digest(Path(p)) == sha for p, sha in staged_sha.items())
                    live = WorldView(WORLD)
                    for p, block in plan.edits.items():
                        assert live.block(p) == block
                        if p in plan.bes:
                            assert live.entities.get(p) == plan.bes[p]
                    after_files = inventory()
                    changed_files = {str(Path(p).relative_to(WORLD)) for p in paths}
                    assert before_files.keys() == after_files.keys()
                    assert all(before_files[p] == sha for p, sha in after_files.items()
                               if p not in changed_files), 'Unplanned world file changed'
                    summary.update(applied=True, final_sha256=staged_sha,
                                   unchanged_world_files_verified=len(after_files) - len(paths))
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / 'region' / Path(path).name, path)
                        assert digest(Path(path)) == originals[path]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(
                    {k: v for k, v in summary.items() if k != 'world_files_before'}),
                    flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
