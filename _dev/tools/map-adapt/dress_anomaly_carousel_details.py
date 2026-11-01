"""Child revision: detail pass over the accepted "Carousel" anomaly field.

Adds spectacle on top of the accepted build (anomaly-carousel-20261015T101513Z,
spruce revise applied) without touching terrain heights, zones or gameplay:

- **Магнитный вихрь (levitation halo)** — a broken elliptical ring of dark
  stone hovering over the sunken eye (intentional floating: magnetic
  suspension of the anomaly, no support by design), with 3 gaps and a
  wobble so it reads as damaged machinery, not geometry.
- **Орбитальные обломки** — 14 small stone shard clusters hovering in two
  orbit bands over the field, gravity none, verified placement in air only.
- **Спиральный рубец** — one-turn scorched spiral painted over the mound
  surface from the eye to the rim (replaces gravel/soul_soil tops).
- **Лучи выжженного выхлопа** — six short black rays from the eye.
- **Магнитные зубцы** — broken stone teeth along the existing sand arcs
  plus a new fourth band, reading as torn magnetic ripples.
- **Чёрные обелиски** — three taller blackstone spires contrasting the old
  cobblestone monoliths.
- **Развалившаяся вышка** — a 2-leg spruce observation rig with a broken
  platform, collapsed plank ramp and cobwebs, northwest of the field.
- **Кости у костра** — bone_block scatter near the extinguished campfire.
- **Паутина** — cobwebs over old monoliths and perimeter wall posts.

No terrain regrade, no block entities, no light sources. Dry-run by default;
`--apply` writes with the same safe-write discipline (session lock, staged
regions with byte-verified untouched chunks, atomic replace with rollback,
SHA-256 backup, exact block journal, restrained lighting defaults).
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
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
ACCEPTED = BACKUPS / 'anomaly-carousel-20261015T101513Z'
SPRUCE_JOURNAL = BACKUPS / 'carousel-spruce-20261016T015208Z' / 'block-journal.json.gz'
BOUNDS = (-4948, -4812, 2512, 2608)
CENTER = (-4890.0, 2558.0)
RX, RZ = 58.0, 38.0
AIR = {'minecraft:air', 'minecraft:cave_air', 'minecraft:void_air'}
PLANTS = {'minecraft:grass', 'minecraft:tall_grass', 'minecraft:fern',
          'minecraft:large_fern', 'minecraft:dead_bush', 'minecraft:snow'}
EDITABLE_TOP = {'minecraft:grass_block', 'minecraft:sand', 'minecraft:dirt',
                'minecraft:coarse_dirt', 'minecraft:podzol', 'minecraft:gravel',
                'minecraft:soul_soil', 'minecraft:blackstone'}
HALO_GAPS = ((55, 80), (158, 186), (246, 272))
BONE_AXIS = ['y', 'x', 'z']

# Levitation is by design (magnetic suspension of the anomaly field).
ALLOWED_FLOAT = True


def in_gap(ang):
    for a, b in HALO_GAPS:
        if a <= ang <= b:
            return True
    return False


class Details:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.rows = {}
        self.claims = set()
        self.features = {}
        self.web_hooks = []          # top cells for cobweb hooks
        self.snag_tops = []

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    def put(self, pos, block, mode='free'):
        """mode free: empty cell; paint: replaces an editable natural surface."""
        x, y, z = pos
        if not (BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]):
            raise ValueError('Outside authored area', pos)
        def corridor(x, z):
            return -4890 <= x <= -4828 and 2592 <= z <= 2606
        if corridor(x, z):
            raise ValueError('Dead-tree corridor is protected', pos)
        if (x, y, z) in self.view.entities:
            raise ValueError('Existing block entity', pos)
        old = self.view.block(pos)
        old_name = get(old, 'Name')
        if mode == 'free':
            if old_name not in AIR | PLANTS:
                raise ValueError('Placement needs an empty cell', pos, old_name)
        elif mode == 'paint':
            if pos in self.claims:
                return                       # already painted by a prior feature
            row = self.rows.get((x, z))
            if not row or not row[2]:
                raise ValueError('Painting a protected column', pos, old_name)
            if self.name((x, y, z)) not in EDITABLE_TOP:
                raise ValueError('Painting a non-editable top', pos, old_name)
        else:
            raise ValueError('Unknown put mode', mode)
        if old != block:
            self.edits[pos] = block
            self.claims.add(pos)

    def survey(self):
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if -4890 <= x <= -4828 and 2592 <= z <= 2606:
                    continue                      # dead-tree corridor, no work
                y, n = self.view.surface(x, z)
                if n not in EDITABLE_TOP:
                    self.rows[x, z] = [y, n, False]
                    continue
                editable = True
                for h in range(1, 12):
                    b = self.name((x, y + h, z))
                    if b in AIR | PLANTS:
                        break
                    if any(t in b for t in ('log', 'wood', 'leaves', 'wall',
                                            'fence', 'framedblocks', 'campfire',
                                            'spruce_slab', 'cobblestone')):
                        editable = False
                        break
                    editable = False
                    break
                self.rows[x, z] = [y, n, editable]
        # collect old monolith tops and wall post tops for cobwebs
        for (x, z), (y, n, _) in self.rows.items():
            if n == 'minecraft:mossy_cobblestone' or n == 'minecraft:cobblestone':
                if self.name((x, y + 1, z)) in AIR | PLANTS:
                    self.web_hooks.append((x, y + 1, z))
            if n == 'minecraft:cobblestone_wall':
                if self.name((x, y + 1, z)) in AIR | PLANTS:
                    self.web_hooks.append((x, y + 1, z))
            if n == 'minecraft:spruce_wood':
                self.snag_tops.append((x, y, z))
        hooks = len(self.web_hooks)
        if hooks < 24 or not self.snag_tops:
            raise ValueError('Accepted-build fingerprint differs', hooks,
                             len(self.snag_tops))
        return self

    # ------------------------------------------------------------------ halo
    def halo(self):
        rng = random.Random(0x48414C)
        placed = 0
        layer = {}
        for step in range(0, 360):
            ang = step
            if in_gap(ang):
                continue
            # hand and radius wobble for a broken, sagging ring
            q_h = (10.5 + 1.4 * math.sin(math.radians(ang * 2 + 14)) +
                   0.7 * math.sin(math.radians(ang * 3 + 40)))
            y = 90 + round(2.2 * math.sin(math.radians(ang * 2)) -
                           1.2 * math.sin(math.radians(ang * 3 + 58)))
            x = int(round(CENTER[0] + math.cos(math.radians(ang)) * q_h))
            z = int(round(CENTER[1] + math.sin(math.radians(ang)) * q_h * 0.75))
            layer.setdefault((x, y, z), ang)
            layer.setdefault((x, y - 1, z), ang)
        for p, ang in sorted(layer.items(), key=lambda kv: kv[1]):
            if p in self.claims:
                continue
            self.put(p, state(rng.choice(('blackstone', 'blackstone_bricks',
                                          'polished_blackstone_bricks',
                                          'cracked_polished_blackstone_bricks',
                                          'chiseled_polished_blackstone'))))
            placed += 1
        self.features['halo_cells'] = placed

    def shards(self):
        rng = random.Random(0x53484152)
        count = 0
        slots = []
        for i in range(14):
            ang = (i * 360 / 14.0 + rng.uniform(-12, 12)) % 360
            band = .28 + .58 * (i % 2)
            qq = band + rng.uniform(-.05, .05)
            x = int(round(CENTER[0] + math.cos(math.radians(ang)) * qq * RX))
            z = int(round(CENTER[1] + math.sin(math.radians(ang)) * qq * RZ))
            slots.append((x, z))
        for x, z in slots:
            rows = self.rows.get((x, z))
            if not rows:
                continue
            base = rows[0] + rng.randint(7, 14)
            h = 1 if rng.random() < .6 else 2
            for k in range(h):
                p = (x, base + k, z)
                if self.name(p) not in AIR:
                    break
                self.put(p, state(rng.choice(('gravel', 'cobbled_deepslate',
                                              'deepslate', 'stone'))))
                count += 1
        self.features['shard_cells'] = count

    # secteur: surface paint works -------------------------------------------
    def scar(self):
        rng = random.Random(0x5E211A)
        cells = 0
        steps = 340
        for i in range(steps):
            t = i / steps
            theta = 505 * t
            qv = .20 + .40 * t
            x = CENTER[0] + math.cos(math.radians(theta)) * qv * RX
            z = CENTER[1] + math.sin(math.radians(theta)) * qv * RZ
            for off in ((0, 0), (1, 0)):
                cx_ = int(round(x)) + off[0]
                cz_ = int(round(z)) + off[1]
                row = self.rows.get((cx_, cz_))
                if not row or not row[2] or (cx_, row[0], cz_) in self.claims:
                    continue
                mat = 'blackstone' if rng.random() > .22 else 'cobbled_deepslate'
                self.put((cx_, row[0], cz_), state(mat), mode='paint')
                cells += 1
        self.features['scar_cells'] = cells

    def rays(self):
        rng = random.Random(0x21A9)
        cells = 0
        for bearing in (35, 95, 150, 215, 275, 330):
            for k in range(9):
                qv = .17 + .016 * k
                x = int(round(CENTER[0] + math.cos(math.radians(bearing)) * qv * RX))
                z = int(round(CENTER[1] + math.sin(math.radians(bearing)) * qv * RZ))
                row = self.rows.get((x, z))
                if not row or not row[2]:
                    continue
                self.put((x, row[0], z), state('blackstone'), mode='paint')
                cells += 1
        self.features['ray_cells'] = cells

    def teeth(self):
        rng = random.Random(0xD337A)
        spikes = 0
        for band in (.54, .66, .78, .90):
            for ang in range(0, 360, 13):
                j = ang + rng.uniform(-4, 4)
                if in_gap(j) or band == .54 and j % 360 > 200:
                    continue
                qv = band + .015 * math.sin(math.radians(j * 3 + band * 29))
                x = int(round(CENTER[0] + math.cos(math.radians(j)) * qv * RX))
                z = int(round(CENTER[1] + math.sin(math.radians(j)) * qv * RZ))
                row = self.rows.get((x, z))
                if not row or not row[2]:
                    continue
                h = 2 if rng.random() < .55 else 1
                ok = all(self.name((x, row[0] + 1 + i, z)) in AIR | PLANTS
                         for i in range(h))
                if not ok:
                    continue
                for i in range(h):
                    self.put((x, row[0] + 1 + i, z),
                             state('cobbled_deepslate' if i == 0 else
                                   'cracked_deepslate_bricks'))
                spikes += 1
        self.features['teeth'] = spikes

    def spires(self):
        plan = ((100, .44, 5), (205, .47, 6), (320, .42, 4))
        cells = 0
        for bearing, qv, h in plan:
            x = int(round(CENTER[0] + math.cos(math.radians(bearing)) * qv * RX))
            z = int(round(CENTER[1] + math.sin(math.radians(bearing)) * qv * RZ))
            row = self.rows.get((x, z))
            if not row or not row[2]:
                raise ValueError('Spires slot is a protected column', x, z)
            if not all(self.name((x, row[0] + 1 + i, z)) in AIR | PLANTS
                       for i in range(h)):
                raise ValueError('Spires slot is obstructed', x, z)
            for i in range(h):
                top = i == h - 1
                self.put((x, row[0] + 1 + i, z),
                         state('gilded_blackstone' if top and h % 2 else
                               'polished_blackstone_bricks' if top else
                               'blackstone'))
            cells += h
        self.features['spire_cells'] = cells

    def bones(self):
        x0, z0 = -4866, 2590
        count = 0
        for dx, dz in ((0, -3), (2, -2), (-1, -4), (-3, -2), (1, -5), (-2, -1)):
            row = self.rows.get((x0 + dx, z0 + dz))
            if not row or not row[2]:
                continue
            if self.name((x0 + dx, row[0] + 1, z0 + dz)) not in AIR | PLANTS:
                continue
            self.put((x0 + dx, row[0] + 1, z0 + dz),
                     state('bone_block', axis=BONE_AXIS[count % 3]))
            count += 1
        if count < 5:
            raise ValueError('Bone scatter fingerprint differs', count)
        self.features['bones'] = count

    def watchtower(self):
        x, z = -4924, 2598
        legs = [(x, z), (x + 1, z)]
        rows = [self.rows.get(p) for p in legs]
        if not all(r and r[2] for r in rows):
            raise ValueError('Tower legs need editable ground', x, z)
        if len({r[0] for r in rows}) != 1:
            raise ValueError('Tower legs need level ground', x, z)
        g = rows[0][0]
        free = [(xx, yy, zz) for xx in range(x - 1, x + 6)
                for zz in range(z - 1, z + 3)
                for yy in range(g + 1, g + 9) if (xx, yy, zz) not in legs]
        bad = [p for p in free if self.name(p) not in AIR | PLANTS]
        if bad:
            raise ValueError('Tower volume obstructed', bad[:3])
        # two spruce legs, the second snapped three cells short
        for h in range(7):
            self.put((legs[0][0], g + 1 + h, legs[0][1]),
                     state('spruce_wood', axis='y'))
        for h in range(4):
            self.put((legs[1][0], g + 1 + h, legs[1][1]),
                     state('spruce_wood', axis='y'))
        # broken 4x3 platform at the top: 8 surviving planks, 4 missing
        plank_at = [(x - 1, g + 7, z - 1), (x, g + 7, z - 1), (x + 2, g + 7, z - 1),
                    (x - 1, g + 7, z), (x + 2, g + 7, z), (x - 1, g + 7, z + 1),
                    (x, g + 7, z + 1), (x + 2, g + 7, z + 1)]
        for p in plank_at:
            self.put(p, state('spruce_planks'))
        # sawn beam across each leg top
        self.put((x + 2, g + 7, z), state('spruce_wood'))
        # leaning railing leftovers
        self.put((x - 1, g + 8, z - 1), state('spruce_fence'))
        self.put((x + 2, g + 8, z + 1), state('spruce_fence'))
        # collapsed debris arc spilling north-east, plus ground splinters
        self.put((x + 2, g + 6, z + 2), state('spruce_planks'))
        self.put((x + 3, g + 5, z + 2), state('spruce_planks'))
        self.put((x + 4, g + 4, z + 1), state('spruce_planks'))
        self.put((x + 3, g + 1, z + 2), state('spruce_planks'))
        self.put((x + 2, g + 1, z + 3), state('spruce_planks'))
        # holding cobwebs
        self.put((x, g + 8, z), state('cobweb'))
        self.put((x + 2, g + 8, z), state('cobweb'))
        self.put((x + 4, g + 5, z + 1), state('cobweb'))
        count = sum(1 for p in self.edits if abs(p[0] - x) <= 6 and abs(p[2] - z) <= 6)
        self.features['tower_cells'] = count

    def cobwebs(self):
        rng = random.Random(0xC08)
        picked = rng.sample(self.web_hooks, min(9, len(self.web_hooks)))
        done = 0
        for p in picked:
            if p in self.claims or self.name(p) not in AIR | PLANTS:
                continue
            self.put(p, state('cobweb'))
            done += 1
        self.features['cobwebs'] = done

    def build(self):
        self.survey()
        self.halo()
        self.shards()
        self.scar()
        self.rays()
        self.teeth()
        self.spires()
        self.bones()
        self.watchtower()
        self.cobwebs()
        if self.features['halo_cells'] < 110 or self.features['shard_cells'] < 10 \
                or self.features['scar_cells'] < 150 or self.features['ray_cells'] < 50 \
                or self.features['teeth'] < 40 or self.features['spire_cells'] < 14 \
                or self.features['cobwebs'] < 6:
            raise ValueError('Detail fingerprint differs', dict(self.features))
        return self

    def validate(self):
        for pos, block in self.edits.items():
            if get(block, 'Name') in ('minecraft:light', 'minecraft:magma_block',
                                      'minecraft:torch', 'minecraft:lantern',
                                      'minecraft:soul_lantern',
                                      'minecraft:soul_torch'):
                raise ValueError('Light-emitting block in edit', pos)
            if pos in self.view.entities:
                raise ValueError('Overwrite block entity', pos)
        return self


def accepted_fingerprint():
    journal = json.loads(gzip.decompress(
        (SPRUCE_JOURNAL).read_bytes()).decode())
    assert len(journal) == 111, ('spruce revise fingerprint differs', len(journal))


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            done = sorted(BACKUPS.glob('carousel-details-*/report.json'))
            if done:
                raise ValueError(f'Already applied: {done[-1]}')
            accepted_fingerprint()
            gun = Details(WorldView(WORLD)).build()
            gun.validate()
            journal = [dict(pos=p, before=gun.view.block(p), after=b,
                            before_entity=gun.view.entities.get(p), after_entity=None)
                       for p, b in sorted(gun.edits.items())]
            geometry_chunks = {(x // 16, z // 16) for x, y, z in gun.edits}
            halo_chunks = {(cx + dx, cz + dz) for cx, cz in geometry_chunks
                           for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo_chunks - geometry_chunks:
                p = (cx * 16, 0, cz * 16)
                gun.edits[p] = gun.view.block(p)
                if p in gun.view.entities:
                    gun.bes[p] = gun.view.entities[p]
            for cx, cz in halo_chunks:
                path = Path(gun.view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(gun.view.regions[path], cx, cz)[0]
                from nbtlib import read_nbt as rn, write_nbt as wn
                assert wn(*rn(raw)) == raw, 'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='carousel-details-', dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(gun, stage)
                for raw in paths:
                    path = stage / Path(raw).name
                    data = bytearray(path.read_bytes())
                    for cx, cz in changes:
                        if gun.view.originals[cx, cz][0] == raw:
                            i = terrain.chunk_index(cx, cz)
                            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
                    path.write_bytes(data)
                summary = dict(world=str(WORLD), applied=False, game_tested=False,
                               bounds=list(BOUNDS), center=CENTER, blocks=len(journal),
                               block_entities_added=0,
                               geometry_chunks=len(geometry_chunks),
                               lighting_halo_chunks=len(halo_chunks - geometry_chunks),
                               region_files=sorted(paths),
                               features=gun.features,
                               design_notes=['halo and shards intentionally float '
                                             '(magnetic suspension of the anomaly)',
                                             'no terrain heights, zones or block '
                                             'entities changed',
                                             'wood per guideline: spruce_wood with bark'],
                               validation='All placed cells verified against the live '
                                          'world (air-only for free blocks, editable '
                                          'natural tops for paint); unchanged blocks, '
                                          'entities, metadata untouched; light maps '
                                          'and heightmaps invalidated incl. halo ring.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
                backup = BACKUPS / ('carousel-details-' + stamp)
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(gun.view.regions[path]).hexdigest()
                    shutil.copy2(path, backup / path.name)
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
                        fd, name = tempfile.mkstemp(prefix='.details-',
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
                            if gun.view.originals[key][0] != raw:
                                continue
                            from nbtlib import read_nbt
                            root = read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1]
                            verify_changed(gun.view.roots[key], root, key, allowed,
                                           gun.edits, gun.bes)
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
