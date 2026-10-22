"""Author the dead "Carousel" anomaly field in saves/projecty-world. Offline, dry-run unless --apply.

Design: the empty mowed meadow becomes a twisted magnetic sinkhole instead of
scattered sand blotches. A sunken scorched eye with an ash-and-rubble bed, a
terraced suction mound around it, a traction band of gravel and ash, broken
raked sand arcs over the outer rings, podzol scabbing, a ruined low stone
perimeter with gaps, stone monoliths, dead snags with fallen logs, and one
extinguished stalker campfire. Living forest, existing trees, FramedBlocks
grass-camouflaged seams, tree corridors and gameplay zones stay intact. No
block entities, no light blocks.

Safe-write discipline: exclusive session lock, staged regions with byte-verified
untouched chunks, atomic replace with rollback, SHA-256 backups, exact block
journal for selective rollback, lighting invalidation including a one-chunk
halo and refreshed MCA timestamps. Feature fingerprints guard repeat runs.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import os
import random
import shutil
import tempfile
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-4948, -4812, 2512, 2608)
CENTER = (-4890.0, 2558.0)
RX, RZ = 58.0, 38.0
PLANTS = {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern',
          'minecraft:large_fern', 'minecraft:dead_bush', 'minecraft:snow'}
# Cells whose original top may be edited: natural meadow surfaces only.
TOP = {'minecraft:grass_block', 'minecraft:sand', 'minecraft:dirt',
       'minecraft:coarse_dirt', 'minecraft:podzol'}
# FramedBlocks seam band west of the polygon (grass camouflage): untouchable.
SEAMS = [(-4952, 2545, -4944, 2564)]
# Dead-tree corridor in the south-east (from survey); no work there.
CORRIDORS = [(-4890, 2592, -4828, 2606)]

ARC_BANDS = (0.66, 0.78, 0.90)
WALL_R = 0.60
WALL_SEGMENTS = ((0, 52), (82, 162), (208, 288))
SNAGS = [
    (-4921, 2547, 5), (-4916, 2568, 8), (-4893, 2518, 5), (-4860, 2534, 6),
    (-4838, 2556, 7), (-4867, 2578, 4), (-4927, 2585, 5), (-4906, 2526, 7),
    (-4872, 2525, 4), (-4940, 2570, 5),
]
FALLEN = [(-4933, 2531, 'x'), (-4928, 2547, 'z'), (-4907, 2588, 'x')]
CAMP = (-4866, 2590)


def smoothstep(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


class Carousel:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.rows = {}
        self.features = Counter()
        self.snags = []

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    @staticmethod
    def allowed(x, z):
        if not (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]):
            return False
        for ax0, az0, ax1, az1 in CORRIDORS:
            if ax0 <= x <= ax1 and az0 <= z <= az1:
                return False
        return True

    def put(self, pos, block):
        x, y, z = pos
        if not self.allowed(x, z):
            raise ValueError('Outside authored area', pos)
        if (x, y, z) in self.view.entities:
            raise ValueError('Existing block entity', pos)
        old = get(self.view.block(pos), 'Name')
        if old not in TOP | AIR | PLANTS:
            raise ValueError('Protected original cell', pos, old)
        if block != self.view.block(pos):
            self.edits[pos] = block
        else:
            self.edits.pop(pos, None)

    def normalized(self, x, z):
        q = math.hypot((x - CENTER[0]) / RX, (z - CENTER[1]) / RZ)
        return q

    def relief(self, q):
        """Sheared sinkhole profile: eye bowl, suction mound, base, flat."""
        if q <= 0.16:
            return 77 + 5.5 * smoothstep(q / 0.16)
        if q < 0.52:
            return 80 + 4.0 * math.sin(math.pi * (q - 0.16) / 0.36)
        return 80.0

    @staticmethod
    def patch(x, z):
        return (math.sin(x * .21 + math.sin(z * .13)) +
                .8 * math.cos(z * .27 + x * .11)) / 1.8

    def survey(self):
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not self.allowed(x, z):
                    continue
                y, n = self.view.surface(x, z)
                editable = n in TOP
                for h in range(1, 9):
                    b = self.name((x, y + h, z))
                    if b in AIR:
                        break
                    if 'log' in b or 'wood' in b or 'leaves' in b:
                        editable = False
                        break
                    editable = editable and b in PLANTS
                    if not editable:
                        break
                self.rows[x, z] = [y, n, editable]
        protected = {}
        for x, z in list(self.rows):
            y, n, _ = self.rows[x, z]
            if n.startswith('framedblocks:') or n == 'minecraft:cobblestone_wall':
                for dx in range(-2, 3):
                    for dz in range(-2, 3):
                        self.mark_protected(x + dx, z + dz)
        for ax0, az0, ax1, az1 in SEAMS:
            for x in range(ax0, ax1 + 1):
                for z in range(az0, az1 + 1):
                    self.mark_protected(x, z)
                    for dx in (-1, 1):
                        for dz in (0, -1, 1):
                            self.mark_protected(x + dx, z + dz)
        # Columns that survey found with unknown/decorative stack stay whole.
        for (x, z), (_, _, editable) in list(self.rows.items()):
            if not editable:
                self.mark_protected(x, z)
        protected_count = sum(1 for _, _, editable in self.rows.values() if not editable)
        if protected_count < 80:
            raise ValueError('Protected framed seam fingerprint differs')
        return self

    def mark_protected(self, x, z):
        row = self.rows.get((x, z))
        if row:
            row[2] = False

    def regrade(self, x, z, row):
        q = self.normalized(x, z)
        target = int(round(self.relief(q)))
        y_orig = row[0]
        for yy in range(min(target, 80), max(80, target) + 1):
            if yy < target:
                material = 'coarse_dirt'
            elif yy == target:
                material = self.relief_top(x, z, target, q)
            else:
                material = 'air'
            self.put((x, yy, z), state(material))
        for yy in range(target + 1, max(y_orig + 3, target + 2)):
            self.put((x, yy, z), state('air'))
        self.features['regraded_cells'] += 1
        if target <= 78 and self.name((x, target + 1, z)) in AIR \
                and (x * 13 + z * 7) % 19 == 0:
            self.put((x, target + 1, z), state('dead_bush'))
            self.features['dead_bushes'] += 1

    def relief_top(self, x, z, target, q):
        if target <= 78:
            ash = self.patch(x, z)
            return 'blackstone' if ash > .62 else 'soul_soil' if ash < -.62 else 'gravel'
        if target <= 79:
            return 'coarse_dirt'
        if q < 0.64:
            return 'gravel' if self.patch(x, z) > 0 else 'soul_soil'
        if self.patch(x, z) > .52:
            return 'podzol'
        return 'coarse_dirt'

    def dress(self, x, z, row):
        y_orig, n_orig, editable = row
        q = self.normalized(x, z)
        woven = False
        for band in ARC_BANDS:
            ang = math.degrees(math.atan2(z - CENTER[1], x - CENTER[0])) % 360
            arc = band + .014 * math.sin(math.radians(ang) * 3 + band * 29)
            width = .012 + .006 * math.sin(x * .83 + z * .41)
            if abs(q - arc) < width:
                patch = self.patch(x, z)
                material = 'sand' if patch > -.4 else 'soul_soil'
                self.put((x, y_orig, z), state(material))
                if y_orig == 80 and (x + 2 * z) % 4 == 0 \
                        and self.name((x, y_orig + 1, z)) in AIR | PLANTS:
                    self.put((x, y_orig + 1, z), state('dead_bush'))
                    self.features['dead_bushes'] += 1
                woven = True
        if woven:
            return
        if n_orig == 'minecraft:sand':
            self.put((x, y_orig, z), state('podzol' if self.patch(x, z) > .2
                                           else 'coarse_dirt'))
        elif self.patch(x, z) > .95:
            self.put((x, y_orig, z), state('podzol'))

    def monolith(self, x, z):
        row = self.rows.get((x, z))
        if not row or not row[2] or not self.allowed(x, z):
            return False
        y = row[0] + 1
        while self.name((x, y, z)) not in AIR | PLANTS:
            y += 1
            if y > row[0] + 8:
                return False
        height = 3 if (x * 7 + z * 5) % 3 else 2
        cells = {(x, y + i, z): state('mossy_cobblestone' if i == 0 else 'cobblestone')
                 for i in range(height)}
        if not all(self.name(p) in AIR | PLANTS for p in cells):
            return False
        for p, b in cells.items():
            self.put(p, b)
        return True

    def ruined_perimeter(self, start, stop):
        ang = start
        while ang < stop:
            ang += 2.4
            q = WALL_R + .012 * math.sin(math.radians(ang * 5))
            x = int(round(CENTER[0] + math.cos(math.radians(ang)) * q * RX))
            z = int(round(CENTER[1] + math.sin(math.radians(ang)) * q * RZ))
            row = self.rows.get((x, z))
            if not row or not row[2] or not self.allowed(x, z):
                continue
            y = row[0] + 1
            if self.name((x, y, z)) not in AIR | PLANTS:
                continue
            self.put((x, row[0] + 1, z), state('cobblestone_wall'))
            if (x * 5 + z * 9) % 3:
                self.put((x, row[0] + 2, z), state('cobblestone_wall'))
            self.features['wall_posts'] += 1

    def snag(self, tx, tz, height):
        row = self.rows.get((tx, tz))
        if not row or not row[2] or not self.allowed(tx, tz):
            raise ValueError('No snag slot at authored position', tx, tz)
        lean = 1 if height % 2 else -1
        cells = {(tx, row[0] + 1 + i, tz): state('dark_oak_log', axis='y')
                 for i in range(height)}
        cells[tx + lean, row[0] + height, tz] = state('dark_oak_log', axis='x')
        cells[tx + lean, row[0] + height + 1, tz] = state('dark_oak_log', axis='y')
        cells[tx, row[0] + height - 1, tz + 1] = state('dark_oak_log', axis='z')
        cells[tx, row[0] + height - 2, tz - 1] = state('dark_oak_log', axis='z')
        bad = [p for p in cells if self.name(p) not in AIR | PLANTS
               or not self.allowed(p[0], p[2])]
        if bad:
            raise ValueError('Snag collision', bad[:3])
        ground = self.name((tx, row[0], tz))
        if ground not in TOP | {'minecraft:gravel', 'minecraft:soul_soil',
                                'minecraft:blackstone'}:
            raise ValueError('Snag needs soil footing', tx, tz, ground)
        if (tx, row[0], tz) not in self.edits:
            self.put((tx, row[0], tz), state('coarse_dirt'))
        for p, b in cells.items():
            self.put(p, b)
        self.features['snags'] += 1
        self.snags.append((tx, row[0], tz, height))

    def fallen(self, tx, tz, axis):
        spots = [(tx + (i if axis == 'x' else 0),
                  tz + (0 if axis == 'x' else i)) for i in range(5)]
        rows = [self.rows.get(s) for s in spots]
        if len({r[0] for r in rows}) != 1 or not all(r and r[2] for r in rows):
            raise ValueError('Fallen logs need a level shelf', tx, tz)
        y = rows[0][0] + 1
        if any(self.name((x, y + extra, z)) not in AIR | PLANTS
               for x, z in spots for extra in (0, 1)):
            raise ValueError('Fallen logs blocked above', tx, tz)
        for i, (x, z) in enumerate(spots):
            woody = 'stripped_spruce_log' if i in (2, 3) else 'dark_oak_log'
            self.put((x, y, z), state(woody, axis=axis))
        self.features['fallen_logs'] += 1

    def camp(self):
        x, z = CAMP
        spots = ((0, 0), (1, 0), (0, 1), (1, 1))
        cells = []
        for ax, az in spots:
            row = self.rows.get((x + ax, z + az))
            if not row or not row[2] or not self.allowed(x + ax, z + az):
                raise ValueError('Camp spot unavailable', x, z)
            cells.append((x + ax, z + az, row[0]))
        mats = {(0, 0): 'soul_soil', (1, 1): 'gravel'}
        for cell_x, cell_z, y0 in cells:
            material = mats.get((cell_x - x, cell_z - z), 'cobblestone')
            self.put((cell_x, y0, cell_z), state(material))
            self.put((cell_x, y0 + 1, cell_z), state('air'))
            self.put((cell_x, y0 + 2, cell_z), state('air'))
        self.put((x, cells[0][2] + 1, z), state('campfire', lit='false',
                                                waterlogged='false'))
        seat = self.rows.get((x - 1, z + 1))
        if seat and seat[2] and self.name((x - 1, seat[0] + 1, z + 1)) in AIR | PLANTS:
            self.put((x - 1, seat[0] + 1, z + 1),
                     state('spruce_slab', type='bottom', waterlogged='false'))
            self.features['camp_seat'] = 1
        self.features['camp'] = 1

    def build(self):
        self.survey()
        for (x, z), row in sorted(self.rows.items()):
            if not row[2]:
                continue
            q = self.normalized(x, z)
            if q < 0.64 or int(round(self.relief(q))) != 80:
                self.regrade(x, z, row)
            else:
                self.dress(x, z, row)
        self.carvings()
        if self.features['regraded_cells'] < 2400:
            raise ValueError('Relief fingerprint differs; do not apply twice')
        if self.features['snags'] != 10 or self.features['fallen_logs'] != 3 \
                or not 7 <= self.features['monoliths'] <= 8 \
                or self.features['wall_posts'] < 60 or self.features['camp'] != 1:
            raise ValueError('Carving fingerprint differs', dict(self.features))
        return self

    def carvings(self):
        rng = random.Random(0xCD0A4)
        placed = []
        guard = 0
        while len(placed) < 7 and guard < 400:
            guard += 1
            angle = rng.uniform(0, 360)
            q = rng.uniform(.36, .58)
            x = int(round(CENTER[0] + math.cos(math.radians(angle)) * q * RX))
            z = int(round(CENTER[1] + math.sin(math.radians(angle)) * q * RZ))
            if any(abs(x - a) < 9 and abs(z - b) < 9 for a, b in placed):
                continue
            if self.monolith(x, z):
                placed.append((x, z))
        self.features['monoliths'] = len(placed)
        for start, stop in WALL_SEGMENTS:
            self.ruined_perimeter(start, stop)
        for tx, tz, height in SNAGS:
            self.snag(tx, tz, height)
        for tx, tz, axis in FALLEN:
            self.fallen(tx, tz, axis)
        self.camp()

    def validate(self):
        wooden = lambda n: 'log' in n or 'wood' in n
        for p, block in self.edits.items():
            if get(block, 'Name') == 'minecraft:light':
                raise ValueError('Light block in edit', p)
            if p in self.view.entities:
                raise ValueError('Overwrite block entity', p)
        for (x, y, z), block in self.edits.items():
            nm = get(block, 'Name')
            if nm == 'minecraft:air':
                continue
            below = self.name((x, y - 1, z)) if (x, y - 1, z) not in self.edits \
                else get(self.edits[(x, y - 1, z)], 'Name')
            if below not in AIR:
                continue
            if wooden(nm):
                sides = [(x + 1, y, z), (x - 1, y, z), (x, y, z + 1), (x, y, z - 1)]
                if any(wooden(self.name(p)) for p in sides):
                    continue
            raise ValueError('Floating authored block', (x, y, z))
        if self.name((CAMP[0], self.rows[CAMP][0] + 1, CAMP[1])) != 'minecraft:campfire':
            raise ValueError('Campfire missing')
        return self


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            if any(json.loads(p.read_text(encoding='utf-8')).get('applied')
                   for p in BACKUPS.glob('anomaly-carousel-*/report.json')):
                raise ValueError('Already applied: use the journal for a deliberate revision')
            plan = Carousel(WorldView(WORLD)).build()
            plan.validate()
            journal = [dict(pos=p, before=plan.view.block(p), after=b,
                            before_entity=plan.view.entities.get(p), after_entity=None)
                       for p, b in sorted(plan.edits.items())]
            geometry_chunks = {(x // 16, z // 16) for x, y, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry_chunks
                    for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry_chunks:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = plan.view.block(p)
                if p in plan.view.entities:
                    plan.bes[p] = plan.view.entities[p]
            for cx, cz in halo:
                path = Path(plan.view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, 'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='carousel-stage-', dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    path = stage / Path(raw).name
                    data = bytearray(path.read_bytes())
                    for cx, cz in changes:
                        if plan.view.originals[cx, cz][0] == raw:
                            i = terrain.chunk_index(cx, cz)
                            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
                    path.write_bytes(data)
                summary = dict(world=str(WORLD), applied=False, game_tested=False,
                               bounds=list(BOUNDS), center=CENTER, blocks=len(journal),
                               block_entities_added=0, geometry_chunks=len(geometry_chunks),
                               lighting_halo_chunks=len(halo - geometry_chunks),
                               region_files=sorted(paths), features=dict(plan.features),
                               snags=plan.snags,
                               validation='All edited states and all unchanged blocks, block '
                                          'entities, metadata and untouched compressed chunk '
                                          'data verified; authored footing checked; lighting and '
                                          'heightmaps invalidated including neighbouring chunks.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                backup = BACKUPS / ('anomaly-carousel-' +
                                    datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest()
                    shutil.copy2(path, backup / path.name)
                    assert digest(backup / path.name) == digest(path)
                summary.update(backup=str(backup),
                               original_sha256={raw: digest(Path(raw)) for raw in paths},
                               final_sha256={raw: digest(stage / Path(raw).name) for raw in paths})
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps(journal).encode()))
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                replaced = []
                try:
                    for raw in paths:
                        assert digest(Path(raw)) == summary['original_sha256'][raw]
                    for raw in sorted(paths):
                        path = Path(raw)
                        fd, name = tempfile.mkstemp(prefix='.carousel-',
                                                    suffix='.tmp', dir=path.parent)
                        try:
                            with os.fdopen(fd, 'wb') as stream:
                                stream.write((stage / path.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name, path)
                            replaced.append(path)
                        finally:
                            if Path(name).exists():
                                Path(name).unlink()
                    for raw in paths:
                        assert digest(Path(raw)) == summary['final_sha256'][raw]
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if plan.view.originals[key][0] != raw:
                                continue
                            root = read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1]
                            verify_changed(plan.view.roots[key], root, key, allowed,
                                           plan.edits, plan.bes)
                    final = world_hashes()
                    changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert originals.keys() == final.keys()
                    assert all(final[k] == v for k, v in originals.items()
                               if k not in changed)
                    summary.update(applied=True,
                                   unchanged_world_files_verified=len(final) - len(paths))
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == summary['original_sha256'][str(path)]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(summary), flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply)
