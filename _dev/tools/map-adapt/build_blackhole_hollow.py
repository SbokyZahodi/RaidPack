"""Author the "Black funnels" anomaly hollow in saves/projecty-world. Offline, dry-run unless --apply.

Design: the smoothed Agroprom hollow at x-5048..-4968, z2684..2731 becomes the
home ground of the "Чёрная дыра" anomaly (AnomalyType.BLACKHOLE). 24 seeded
collapsed pits (2.7-4.6 radii footprints, 3-8 blocks deep) are punched through
the framed plate fabric and the grass layer; the deeper "eye" pits get a
blackstone bottom, every pit flares into a stepped lip that descends from the
surrounding plate height. Columns carved by a deeper pit are never re-cut by a
shallower neighbour (pits are processed deep-first). Decorations: 7 dead
spruce snags (minecraft:spruce_wood, bark on all faces), 4 stone rubble
clusters, one exhausted stalker camp with an extinguished campfire, and two
broken cobblestone-wall runs along the north lip. The anomaly fields
themselves are spawned by AnomalyZoneSpawner from the authored region
(anomaly_zone_blackhole); existing trees, the pond and everything outside the
hollow stay untouched. No new block entities, no light blocks. The zone
contour is authored separately in maps/stalwar-1.20.1/zones/project_y_zones.json.

Safe-write discipline (same as rework_anomaly_carousel.py): exclusive session
lock, staged regions with byte-verified untouched chunks, atomic replace with
rollback, SHA-256 backups, exact block journal for selective rollback,
lighting invalidation including a one-chunk halo and refreshed MCA timestamps.
Feature fingerprints guard repeat runs.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import os
import shutil
import tempfile
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, INSTANCE, PLANTS, WorldView, digest,
                            stage_plan, state, verify_changed)
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
NAME = 'blackhole-hollow'
BOUNDS = (-5052, -4964, 2680, 2735)

# Seeded pit survey result (from _dev/tmp-design-pits.py):
# cx, cz, rx, rz, depth, eye, mound.
PITS = [
    (-5024, 2693, 2.9, 2.8, 4, 1, 1), (-5000, 2694, 4.0, 3.1, 6, 0, 0),
    (-5008, 2696, 3.6, 2.7, 4, 0, 1), (-4989, 2696, 4.0, 2.8, 7, 1, 1),
    (-5038, 2698, 3.4, 2.8, 5, 1, 1), (-5030, 2699, 4.1, 4.0, 7, 1, 0),
    (-5019, 2699, 3.6, 2.7, 5, 0, 1), (-4981, 2700, 4.3, 4.1, 5, 0, 1),
    (-5003, 2703, 4.1, 3.6, 8, 1, 1), (-4995, 2705, 2.9, 2.8, 4, 1, 0),
    (-5029, 2707, 2.9, 2.8, 5, 0, 0), (-5018, 2707, 3.4, 3.4, 4, 0, 0),
    (-4983, 2707, 2.9, 3.0, 4, 0, 0), (-5010, 2709, 3.6, 2.8, 5, 0, 1),
    (-4976, 2709, 2.9, 4.4, 4, 1, 1), (-5000, 2712, 3.4, 3.3, 8, 1, 0),
    (-4989, 2713, 2.7, 3.7, 8, 1, 1), (-5009, 2718, 3.2, 2.8, 3, 0, 1),
    (-5017, 2719, 2.7, 4.5, 6, 0, 1), (-4985, 2720, 3.3, 2.8, 4, 0, 0),
    (-5003, 2722, 4.5, 4.0, 4, 0, 1), (-4978, 2722, 3.1, 3.2, 6, 0, 1),
    (-4992, 2724, 4.0, 2.8, 6, 1, 0), (-5012, 2725, 3.4, 2.8, 4, 1, 1),
]
PIT_PHASE = 0x0BACC0FE

SNAG_PITS = (0, 3, 5, 8, 11, 15, 20)
RUBBLE_PITS = (1, 6, 12, 19)
CAMP = (-4985, 2690)
WALL_RUNS = ((-5041, 2690, -5033, 2690), (-4977, 2688, -4969, 2688))

TOP = {'minecraft:grass_block', 'minecraft:dirt', 'minecraft:coarse_dirt'}

FLOOR_MIX = ('gravel', 'gravel', 'coarse_dirt', 'coarse_dirt', 'dirt',
             'cobblestone', 'andesite', 'blackstone')
LIP_MIX = ('dirt', 'coarse_dirt', 'gravel')
MOUND_MIX = ('dirt', 'dirt', 'coarse_dirt', 'gravel')


def smoothstep(t):
    t = min(1.0, max(0.0, t))
    return t * t * (3 - 2 * t)


def blob(pit, x, z):
    """<=1 inside the pit bowl, ~2.2 at the outer lip ring edge."""
    cx, cz, rx, rz, *_ = pit
    e = ((x - cx) / rx) ** 2 + ((z - cz) / rz) ** 2
    e *= 1.0 + 0.13 * math.sin(x * 0.9 + PIT_PHASE + pit[0]) * math.cos(z * 0.7)
    return e


def wall_material(index, x, z, layer):
    """Deterministic scorched floor/lip fill for the authored column."""
    h = (x * 341 + z * 173 + index * 97 + layer) & 0xFFFFFF
    return FLOOR_MIX[h % len(FLOOR_MIX)]


class Hollow:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.rows = {}
        self.features = Counter()
        self.carved = {}   # (x, z) -> 'done' for columns already excavated

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    @staticmethod
    def allowed(x, z):
        return BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]

    def put(self, pos, block, below=False):
        x, y, z = pos
        if not self.allowed(x, z):
            raise ValueError('Outside authored area', pos)
        old = get(self.view.block(pos), 'Name')
        if below:
            # Sub-floor columns are legitimately carved through untouched
            # stone, ore and stray plate shells; refuse foreign namespaces
            # and liquids/lights.
            if (not (old.startswith('minecraft:') or
                     old.startswith('framedblocks:')) or
                    pos in self.view.entities and
                    not old.startswith('framedblocks:') or
                    old.startswith(('minecraft:bedrock', 'minecraft:water',
                                    'minecraft:lava', 'minecraft:torch'))):
                raise ValueError('Protected sub-floor cell', pos, old)
        else:
            if old not in TOP | AIR | PLANTS and not old.startswith('framedblocks:'):
                raise ValueError('Protected original cell', pos, old)
        if get(block, 'Name') == old:
            # Same material as the original: removing plate BE still counts as
            # an edit, otherwise the column repeats terrain and is a no-op.
            if old.startswith('framedblocks:'):
                self.edits[pos] = block
            else:
                self.edits.pop(pos, None)
        else:
            self.edits[pos] = block
        if pos in self.view.entities and old.startswith('framedblocks:'):
            assert pos not in self.bes, 'Plate BE must be dropped, not kept'

    def survey(self, repair=False):
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not self.allowed(x, z):
                    continue
                y, n = self.view.surface(x, z)
                editable = n in TOP or n.startswith('framedblocks:')
                for h in range(1, 9):
                    b = self.name((x, y + h, z))
                    if b in AIR or b in PLANTS:
                        if b in AIR:
                            break
                        continue
                    if 'log' in b or 'wood' in b or 'leaves' in b:
                        editable = False
                    break
                self.rows[x, z] = [y, n, editable]
        editable = sum(1 for _, _, e in self.rows.values() if e)
        print('survey cells', len(self.rows), 'editable', editable, flush=True)
        if editable < 1800 and not repair:
            raise ValueError('Survey fingerprint differs; do not apply twice')
        return self

    # ---- pits -----------------------------------------------------------
    def dig_pit(self, index, pit):
        cx, cz, rx, rz, depth, eye, mound = pit
        planned = []
        for x in range(int(cx - rx * 2.4) - 2, int(cx + rx * 2.4) + 3):
            for z in range(int(cz - rz * 2.4) - 2, int(cz + rz * 2.4) + 3):
                if not self.allowed(x, z):
                    continue
                row = self.rows.get((x, z))
                if not row or not row[2] or (x, z) in self.carved:
                    continue
                e = blob(pit, x, z)
                if e > 2.2:
                    continue
                y0 = row[0]
                if e <= 1.0:
                    w = smoothstep((e - 0.55) / 0.45)
                    d_eff = max(1, round(depth * (1 - 0.55 * w)))
                    y_new = y0 + 1 - d_eff
                    profile = 'bowl'
                else:
                    w = smoothstep((e - 1.0) / 1.2)
                    d_lip = min(2, max(1, int(depth * 0.3)))
                    y_new = y0 - int(math.ceil(d_lip * (1 - w)))
                    profile = 'lip'
                planned.append((x, z, y_new, profile, y0))
        carved_bowl = sum(1 for c in planned if c[3] == 'bowl')
        if carved_bowl < 8:
            raise ValueError('Pit bowl too small after survey', pit, carved_bowl)
        for x, z, y_new, profile, y0 in planned:
            top_mix = LIP_MIX[(x * 13 + z * 7 + index) % len(LIP_MIX)] \
                if profile == 'lip' else wall_material(index, x, z, (x + z) % 8)
            if profile == 'bowl' and eye:
                e = blob(pit, x, z)
                if e <= 0.25:
                    top_mix = 'blackstone'
            self.put((x, y_new, z), state(top_mix), below=y_new <= y0)
            for yy in range(y_new - 1, y_new - 4, -1):
                self.put((x, yy, z),
                         state('stone' if yy < y_new - 2 else 'dirt'), below=True)
            for yy in range(y_new + 1, max(y0, y_new) + 4):
                self.put((x, yy, z), state('air'), below=yy <= y0)
            self.carved[x, z] = 'done'
        self.features['pits'] += 1
        self.features['pit_cells'] += len(planned)
        if mound:
            self.place_mound(index, pit)

    def carve_center(self, index, pit):
        """Repair pass: carve a single centre column missed by e<=0.02 skip.

        Only planned by the repair mode; every other cell of the pit was
        carved by the first pass. Uses the same bowl formula as dig_pit
        (at e==0 the depth is the full `depth`, the eye cell is blackstone).
        """
        cx, cz, rx, rz, depth, eye, mound = pit
        assert blob(pit, cx, cz) == 0.0
        row = self.rows.get((cx, cz))
        if not row or not row[2] or not self.allowed(cx, cz):
            raise ValueError('Centre column not editable', (cx, cz), row)
        y0 = row[0]
        y_new = y0 + 1 - depth
        top_mix = 'blackstone' if eye else wall_material(index, cx, cz, (cx + cz) % 8)
        self.put((cx, y_new, cz), state(top_mix), below=True)
        for yy in range(y_new - 1, y_new - 4, -1):
            self.put((cx, yy, cz),
                     state('stone' if yy < y_new - 2 else 'dirt'), below=True)
        for yy in range(y_new + 1, max(y0, y_new) + 4):
            self.put((cx, yy, cz), state('air'), below=yy <= y0)
        self.carved[cx, cz] = 'done'
        self.features['centers'] += 1

    def place_mound(self, index, pit):
        cx, cz, rx, rz, *_ = pit
        ang = (index * 2.399) % (2 * math.pi)
        mx = int(round(cx + math.cos(ang) * (rx + 3.6)))
        mz = int(round(cz + math.sin(ang) * (rz + 3.6)))
        placed = 0
        for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1)):
            x, z = mx + dx, mz + dz
            row = self.rows.get((x, z))
            if not row or not row[2] or not self.allowed(x, z):
                continue
            if any(blob(p, x, z) <= 2.2 for p in PITS):
                continue
            if (x, z) in self.carved:
                continue
            for i, y in enumerate(range(row[0] + 1, row[0] + 3)):
                if self.name((x, y, z)) not in AIR | PLANTS:
                    break
                self.put((x, y, z),
                         state(MOUND_MIX[(x * 3 + z * 5 + index + i) % len(MOUND_MIX)]))
                placed += 1
        if placed:
            self.features['mounds'] += 1

    # ---- decorations ----------------------------------------------------
    def snag(self, index, height):
        pit = PITS[index]
        cx, cz, rx, rz, *_ = pit
        side = 1 if index % 2 else -1
        spots = [(int(round(cx + side * (rx + 2.8))),
                  cz + (2 if index % 3 else -2)),
                 (int(round(cx - side * (rx + 2.8))),
                  cz + (2 if index % 3 else -2)),
                 (cx + (2 if index % 3 else -3),
                  cz + side * int(rz + 3.0))]
        for step in range(8):
            ang = step * math.pi / 4 + (index * 0.7) % (2 * math.pi)
            for dist_mul in (1.0, 1.35, 1.75):
                spots.append((int(round(cx + math.cos(ang) * (rx + 2.4) * dist_mul)),
                              int(round(cz + math.sin(ang) * (rz + 2.4) * dist_mul))))
        cells = None
        for tx, tz in spots:
            row = self.rows.get((tx, tz))
            if not row or not row[2] or not self.allowed(tx, tz):
                continue
            if any(blob(p, tx, tz) <= 2.4 for p in PITS):
                continue
            y0 = row[0]
            cells = {(tx, y0 + 1 + i, tz): state('spruce_wood', axis='y')
                     for i in range(height)}
            lean = 1 if height % 2 else -1
            cells[(tx + lean, y0 + height, tz)] = state('spruce_wood', axis='x')
            cells[(tx, y0 + height, tz + side)] = state('spruce_wood', axis='z')
            if all(self.allowed(p[0], p[2]) and self.name(p) in AIR | PLANTS
                   for p in cells):
                break
            cells = None
        if cells is None:
            raise ValueError('No snag slot', index)
        for p, b in cells.items():
            self.put(p, b)
        self.features['snags'] += 1

    def rubble(self, index):
        pit = PITS[index]
        cx, cz, rx, rz, *_ = pit
        side = 1 if RUBBLE_PITS.index(index) % 2 else -1
        spots = [(int(round(cx + side * (rx + 3.4))), cz)]
        for step in range(8):
            ang = step * math.pi / 4 + (index * 1.1) % (2 * math.pi)
            for dist_mul in (1.0, 1.4, 1.8):
                spots.append((int(round(cx + math.cos(ang) * (rx + 2.4) * dist_mul)),
                              int(round(cz + math.sin(ang) * (rz + 2.4) * dist_mul))))
        for tx, tz in spots:
            row = self.rows.get((tx, tz))
            if not row or not row[2] or not self.allowed(tx, tz):
                continue
            if any(blob(p, tx, tz) <= 2.4 for p in PITS):
                continue
            placed = 0
            for dx in range(-1, 2):
                x, z = tx + dx, tz
                row2 = self.rows.get((x, z))
                if not row2 or not row2[2] or not self.allowed(x, z):
                    continue
                if any(blob(p, x, z) <= 2.4 for p in PITS) or (x, z) in self.carved:
                    continue
                top = self.name((x, row2[0], z))
                if top in ('minecraft:cobblestone', 'minecraft:mossy_cobblestone'):
                    continue
                if top not in TOP and not top.startswith('framedblocks:'):
                    continue
                self.put((x, row2[0], z),
                         state('cobblestone' if (x + z) % 2 else 'mossy_cobblestone'))
                placed += 1
                if (x + z) % 3 == 0 and self.name((x, row2[0] + 1, z)) in AIR | PLANTS:
                    self.put((x, row2[0] + 1, z), state('cobblestone_wall'))
            if placed:
                self.features['rubble'] += 1
                return
        raise ValueError('No rubble slot', index)

    def wall_run(self, run):
        x0, z0, x1, z1 = run
        for x in range(min(x0, x1), max(x0, x1) + 1):
            if x % 5 == 0:
                continue
            row = self.rows.get((x, z0))
            if not row or not row[2] or not self.allowed(x, z0):
                continue
            if any(blob(p, x, z0) <= 2.2 for p in PITS) or (x, z0) in self.carved:
                continue
            if self.name((x, row[0] + 1, z0)) not in AIR | PLANTS:
                continue
            self.put((x, row[0] + 1, z0), state('cobblestone_wall'))
            if x % 3 and self.name((x, row[0] + 2, z0)) in AIR | PLANTS:
                self.put((x, row[0] + 2, z0), state('cobblestone_wall'))
            self.features['wall_posts'] += 1

    def camp(self):
        x, z = CAMP
        spots = ((0, 0), (1, 0), (0, 1), (1, 1))
        cells = []
        for ax, az in spots:
            row = self.rows.get((x + ax, z + az))
            if not row or not row[2] or not self.allowed(x + ax, z + az):
                raise ValueError('Camp spot unavailable', x, z)
            if any(blob(p, x + ax, z + az) <= 2.4 for p in PITS):
                raise ValueError('Camp inside pit zone', x, z)
            cells.append((x + ax, z + az, row[0]))
        mats = {(0, 0): 'gravel', (1, 1): 'coarse_dirt'}
        for cell_x, cell_z, y0 in cells:
            material = mats.get((cell_x - x, cell_z - z), 'dirt')
            self.put((cell_x, y0, cell_z), state(material))
        self.put((x, cells[0][2] + 1, z), state('campfire', lit='false',
                                                waterlogged='false'))
        self.features['camp'] += 1

    # ---- build / validate ---------------------------------------------
    def build(self, repair=False):
        self.survey(repair=repair)
        if repair:
            for index, pit in enumerate(PITS):
                self.carve_center(index, pit)
            if self.features['centers'] != len(PITS):
                raise ValueError('Repair fingerprint differs',
                                 dict(self.features))
            return self
        order = sorted(range(len(PITS)), key=lambda i: -PITS[i][4])
        for index in order:
            self.dig_pit(index, PITS[index])
        for index in SNAG_PITS:
            self.snag(index, 3 + index % 2)
        for index in RUBBLE_PITS:
            self.rubble(index)
        for run in WALL_RUNS:
            self.wall_run(run)
        self.camp()
        if self.features['pits'] != len(PITS) \
                or self.features['snags'] != len(SNAG_PITS) \
                or self.features['rubble'] != len(RUBBLE_PITS) \
                or self.features['camp'] != 1 \
                or self.features['pit_cells'] < 1100:
            raise ValueError('Carving fingerprint differs', dict(self.features))
        return self

    def validate(self):
        for p, block in self.edits.items():
            nm = get(block, 'Name')
            if nm == 'minecraft:light':
                raise ValueError('Light block in edit', p)
            if nm.startswith('framedblocks:'):
                raise ValueError('New plate cell authored', p)
            if p in self.view.entities and p in self.bes:
                raise ValueError('Unexpected kept BE', p)
            if nm != 'minecraft:air':
                below_pos = (p[0], p[1] - 1, p[2])
                if below_pos in self.edits:
                    below = get(self.edits[below_pos], 'Name')
                elif below_pos in self.view.entities:
                    below = 'framedblocks:removed-plate'
                else:
                    below = self.name(below_pos)
                if below in AIR:
                    woody = 'log' in nm or 'wood' in nm
                    sides = [(p[0] + 1, p[1], p[2]), (p[0] - 1, p[1], p[2]),
                             (p[0], p[1], p[2] + 1), (p[0], p[1], p[2] - 1)]
                    if woody and any('wood' in self.name(s) or 'log' in self.name(s)
                                     for s in sides):
                        continue
                    raise ValueError('Floating authored block', p, below)
        print('feature counts:', dict(self.features), flush=True)
        return self


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False, repair=False):
    import msvcrt
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            if not repair and any(
                    json.loads(p.read_text(encoding='utf-8')).get('applied')
                    for p in BACKUPS.glob('blackhole-hollow-*/report.json')):
                raise ValueError('Already applied: use the journal for a deliberate revision')
            plan = Hollow(WorldView(WORLD)).build(repair=repair)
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
            with tempfile.TemporaryDirectory(prefix='hollow-stage-', dir=BACKUPS) as folder:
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
                               mode='center-repair' if repair else 'initial-carve',
                               bounds=list(BOUNDS), pits=len(PITS),
                               blocks=len(journal),
                               block_entities_added=0,
                               geometry_chunks=len(geometry_chunks),
                               lighting_halo_chunks=len(halo - geometry_chunks),
                               region_files=sorted(paths), features=dict(plan.features),
                               validation='All edited states and all unchanged blocks, block '
                                          'entities, metadata and untouched compressed chunk '
                                          'data verified; authored footing checked; lighting and '
                                          'heightmaps invalidated including neighbouring chunks.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                backup = BACKUPS / (NAME + '-' +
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
                        fd, name = tempfile.mkstemp(prefix='.hollow-',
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
                    changed_names = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert originals.keys() == final.keys()
                    assert all(final[k] == v for k, v in originals.items()
                               if k not in changed_names)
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
    parser.add_argument('--repair', action='store_true',
                        help='carve only the pit centre columns missed by the first pass')
    args = parser.parse_args()
    run(args.apply, args.repair)
