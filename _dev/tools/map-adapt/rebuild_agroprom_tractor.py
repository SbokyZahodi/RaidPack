"""Replace the old tractor at -5049, 72, 2335 in saves/projecty-world.

Dry-run unless --apply. Holds session.lock, validates the exact surveyed input,
stages and verifies MCA files, saves a recovery journal, and verifies live output.
No game processes, protected templates, zones, or new mod resources are used.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import os
import shutil
import struct
import tempfile
import time
from collections import Counter
from datetime import datetime
from pathlib import Path

from dress_agroprom import AIR, WorldView, digest, stage_plan, state, verify_changed
from nbtlib import get, get_list, read_nbt, set_value, write_nbt
from smooth_terrain import framed_be, read_chunk_from_region, rewrite_regions

WORLD = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft/saves/projecty-world'
BACKUPS = Path.home() / 'Documents/Project Y Backups'
ORIGIN = (-5049, 2333)
BOUNDS = (-5052, -5046, 71, 76, 2331, 2340)
SURVEY_SHA256 = '6c632271ce0cc491a3e4e9d9d949a6dfd3bae387761dcecd3ffae94e1c9e8791'
FACES = {'down': 0, 'up': 1, 'north': 2, 'south': 3, 'west': 4, 'east': 5}
PAINT = 'cyan_wool'  # Installed resource pack: worn blue painted steel.
RUBBER = 'black_wool'  # Installed resource pack: dark rubber, no masonry pattern.
METAL = 'iron_block'


def cells():
    a, b, c, d, e, f = BOUNDS
    return [(x, y, z) for x in range(a, b + 1) for y in range(c, d + 1)
            for z in range(e, f + 1)]


class Tractor:
    def __init__(self, view):
        self.view = view
        self.edits = {}
        self.bes = {}
        self.parts = Counter()
        self.part = 'remove old tractor'
        self.geometry = {}

    def put(self, x, y, z, material, collapse_face=None, depths=(16, 16, 16, 16), **props):
        p = ORIGIN[0] + x, y, ORIGIN[1] + z
        assert p in self.original, ('Outside surveyed edit bounds', p)
        assert p not in self.view.entities, ('Existing block entity', p)
        self.bes.pop(p, None)
        self.geometry.pop(p, None)
        block = state(material, **props)
        if collapse_face:
            assert all(isinstance(v, int) and 0 <= v <= 16 for v in depths)
            assert max(depths) > 0
            camo = block
            block = state('framedblocks:framed_collapsible_block', face=collapse_face,
                          waterlogged='false', solid='true', rot_split_line='false')
            be = framed_be(*p, get(camo, 'Name'))
            set_value(get(be, 'camo'), 'state', 10, camo)
            be.update(id=(8, 'framedblocks:framed_collapsible_block'),
                      face=(3, FACES[collapse_face]),
                      offsets=(3, sum((16 - v) << (5 * i) for i, v in enumerate(depths))))
            self.bes[p] = be
            self.geometry[p] = collapse_face, depths
        self.edits[p] = block
        self.parts[self.part] += 1

    def panel(self, x, y, z, material, face='up', thickness=4):
        self.put(x, y, z, material, face, (thickness,) * 4)

    def build(self):
        self.original = {p: copy.deepcopy(self.view.block(p)) for p in cells()}
        surveyed = [[p, b, self.view.entities.get(p)] for p, b in self.original.items()]
        fingerprint = hashlib.sha256(json.dumps(surveyed, sort_keys=True).encode()).hexdigest()
        if fingerprint != SURVEY_SHA256:
            raise ValueError('Tractor area differs from survey (or already rebuilt); refusing to overwrite')
        for p, block in self.original.items():
            if get(block, 'Name') not in AIR:
                self.put(p[0] - ORIGIN[0], p[1], p[2] - ORIGIN[1], 'air')

        self.part = 'chassis, axles, sump and rear hitch'
        for z in range(-1, 6):
            self.panel(0, 71, z, METAL, 'down', 8)
            self.panel(0, 72, z, 'black_wool', thickness=8)
        for x in (-1, 1):
            self.panel(x, 72, 0, METAL, thickness=10)
        self.panel(0, 72, -2, METAL, thickness=4)

        self.part = 'large octagonal rear tires and steel rims'
        for x in (-2, 2):
            for z in (-1, 0, 1):
                self.put(x, 72, z, METAL if z == 0 else RUBBER)
                if z == 0:
                    self.put(x, 71, z, RUBBER)
                    self.put(x, 73, z, RUBBER)
                else:
                    bottom = (16, 8, 8, 16) if z < 0 else (8, 16, 16, 8)
                    top = (8, 16, 16, 8) if z < 0 else (16, 8, 8, 16)
                    self.put(x, 71, z, RUBBER, 'down', bottom)
                    self.put(x, 73, z, RUBBER, 'up', top)
            # A button is a small axle cap attached to the outer rim face.
            side = 'west' if x < 0 else 'east'
            self.put(x + (-1 if x < 0 else 1), 72, 0, 'polished_blackstone_button',
                     face='wall', facing=side, powered='false')

        self.part = 'smaller octagonal front tires and front axle'
        for x in (-1, 1):
            for z in (4, 5):
                bottom = (16, 8, 8, 16) if z == 4 else (8, 16, 16, 8)
                top = (8, 16, 16, 8) if z == 4 else (16, 8, 8, 16)
                self.put(x, 71, z, RUBBER, 'down', bottom)
                self.put(x, 72, z, RUBBER, 'up', top)
        # Rear tires: 3 m diameter; front tires: 2 m. Both contact the Y=71 yard.

        self.part = 'rear fenders, running boards and entrance steps'
        for x in (-2, 2):
            for z in (-1, 0, 1):
                self.panel(x, 74, z, PAINT, thickness=3)
            self.panel(x, 72, 2, METAL, thickness=4)
            self.panel(x, 71, 2, METAL, face='down', thickness=4)
        for x in (-1, 0, 1):
            for z in (0, 1, 2):
                self.put(x, 72, z, PAINT)

        self.part = 'glazed cab, door sills, sloping windshield and thin roof'
        for x in (-1, 0, 1):
            for z in (0, 1, 2):
                if x == 0 and z == 1:
                    continue
                # The borders in the installed glass texture form the window seals.
                self.put(x, 73, z, PAINT if z == 0 or (abs(x) == 1 and z == 2)
                         else 'gray_stained_glass')
                self.put(x, 74, z, 'gray_stained_glass')
                self.panel(x, 75, z, PAINT, thickness=3)
        # The front roof and windshield taper together, without an unsupported lip.
        for x in (-1, 0, 1):
            self.put(x, 74, 2, 'gray_stained_glass', 'south', (10, 16, 16, 10))
            self.put(x, 75, 2, PAINT, 'up', (3, 0, 0, 3))
        # Side door handles on the forward lower panels.
        for side in (-1, 1):
            self.put(side * 2, 73, 2, 'stone_button', face='wall',
                     facing='west' if side < 0 else 'east', powered='false')
        self.put(0, 73, 1, 'polished_blackstone_stairs', facing='south', half='bottom',
                 shape='straight', waterlogged='false')
        self.put(0, 73, 2, METAL)

        self.part = 'long rounded engine hood, radiator, bumper and headlights'
        for z in (3, 4, 5):
            self.put(0, 72, z, METAL)
            self.put(0, 73, z, PAINT, 'up', (13, 13, 13, 13))
            for x in (-1, 1):
                # Sloping shoulders keep the engine narrower than the cab.
                ds = (0, 0, 13, 13) if x < 0 else (13, 13, 0, 0)
                self.put(x, 73, z, PAINT, 'up', ds)
        self.put(0, 73, 6, 'black_wool')
        self.put(0, 72, 6, METAL)
        for x in (-1, 0, 1):
            self.panel(x, 72, 7, METAL, thickness=4)
        # Headlights use small pale button models rather than one-metre luminous cubes.
        for x in (-1, 1):
            self.put(x, 73, 6, PAINT)
            self.put(x, 73, 7, 'stone_button', face='wall', facing='south', powered='false')

        self.part = 'exhaust stack and air intake'
        # Exhaust and intake bases meet the thin posts at the exact Y=74 plane.
        for x in (-1, 1):
            self.put(x, 73, 3, PAINT)
        # Thin vanilla wall posts provide real 2/16-wide tubes.
        for y in (74, 75):
            self.put(-1, y, 3, 'iron_bars', north='false', south='false',
                     east='false', west='false', waterlogged='false')
        self.put(1, 74, 3, 'iron_bars', north='false', south='false',
                 east='false', west='false', waterlogged='false')

        self.edits = {p: b for p, b in self.edits.items()
                      if b != self.original[p] or self.bes.get(p) != self.view.entities.get(p)}
        self.bes = {p: be for p, be in self.bes.items() if p in self.edits}
        self.validate()
        return self

    def validate(self):
        assert len(self.edits) < 220 and len(self.bes) < 120
        # Yard, adjacent road and buildings remain outside the permitted edit volume.
        for x in range(-3, 4):
            for z in range(-2, 8):
                assert get(self.view.block((ORIGIN[0] + x, 70, ORIGIN[1] + z)), 'Name') in {
                    'minecraft:stone', 'minecraft:cobblestone'}
        # Exact geometric support of the wheels: lowest central rear faces and
        # lowest front inner edges are at 71, touching the full-block paved yard.
        for x in (-2, 2):
            assert self.edits[(ORIGIN[0] + x, 71, ORIGIN[1])] == state(RUBBER)
        # Check contact of the actual deformed faces on a 1/16 grid, rather than
        # counting adjacent occupied cells as a geometric connection.
        solid = {p for p, b in self.edits.items() if get(b, 'Name') not in AIR
                 and not get(b, 'Name').endswith('_button')}
        face_masks = {}
        def contains(p, point):
            block = self.edits[p]
            if get(block, 'Name') == 'minecraft:iron_bars':
                return 7/16 <= point[0] <= 9/16 and 7/16 <= point[2] <= 9/16
            if p not in self.geometry:
                return True
            face, ds = self.geometry[p]
            x, y, z = point
            if face == 'up':
                a, b, c, d = ds
                depth = ((1-x)*(1-z)*a + (1-x)*z*b + x*z*c + x*(1-z)*d)/16
                return y <= depth + 1e-8
            if face == 'down':
                a, b, c, d = ds
                depth = ((1-x)*z*a + (1-x)*(1-z)*b + x*(1-z)*c + x*z*d)/16
                return y >= 1-depth-1e-8
            assert face == 'south', face
            a, b, c, d = ds
            depth = ((1-x)*y*a + (1-x)*(1-y)*b + x*(1-y)*c + x*y*d)/16
            return z <= depth + 1e-8
        def mask(p, axis, high):
            key = p, axis, high
            if key not in face_masks:
                value = 0
                other = [i for i in range(3) if i != axis]
                for i in range(16):
                    for j in range(16):
                        point = [0., 0., 0.]
                        point[axis] = float(high)
                        point[other[0]], point[other[1]] = (i+.5)/16, (j+.5)/16
                        if contains(p, point):
                            value |= 1 << (i*16+j)
                face_masks[key] = value
            return face_masks[key]
        seen = {next(iter(solid))}
        todo = list(seen)
        while todo:
            p = todo.pop()
            for delta in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                q = tuple(a + b for a, b in zip(p, delta))
                if q in solid and q not in seen:
                    axis = next(i for i, d in enumerate(delta) if d)
                    high = delta[axis] > 0
                    if mask(p, axis, high) & mask(q, axis, not high):
                        seen.add(q)
                        todo.append(q)
        assert seen == solid, ('Detached assembly', solid - seen)
        for p, b in self.edits.items():
            if not get(b, 'Name').endswith('_button'):
                continue
            facing = get(get(b, 'Properties'), 'facing')
            delta = {'west': (1, 0, 0), 'east': (-1, 0, 0), 'south': (0, 0, -1)}[facing]
            q = tuple(a + b for a, b in zip(p, delta))
            assert q in solid and q not in self.geometry, ('Unsupported detail', p, q)
        # Every FramedBlocks shape has its matching state, direction and material.
        for p, be in self.bes.items():
            face, ds = self.geometry[p]
            assert get(self.edits[p], 'Name') == 'framedblocks:framed_collapsible_block'
            assert get(be, 'face') == FACES[face]
            assert tuple(get(be, k) for k in ('x', 'y', 'z')) == p
            assert get(be, 'offsets') == sum((16 - d) << (5 * i) for i, d in enumerate(ds))


def stamp_regions(directory, paths, changed):
    now = int(time.time())
    for path in paths:
        target = directory / Path(path).name
        data = bytearray(target.read_bytes())
        rx, rz = map(int, target.name.split('.')[1:3])
        for cx, cz in changed:
            if (cx // 32, cz // 32) == (rx, rz):
                index = (cz % 32) * 32 + cx % 32
                struct.pack_into('>I', data, 4096 + index * 4, now)
        target.write_bytes(data)


def add_light_halo(plan, directory, paths, chunks):
    """Invalidate cached light in the eight neighbours, without touching blocks."""
    halo = {(cx + dx, cz + dz) for cx, cz in chunks
            for dx in (-1, 0, 1) for dz in (-1, 0, 1)} - set(chunks)
    roots, originals, region_data = {}, {}, {}
    for key in sorted(halo):
        cx, cz = key
        before = copy.deepcopy(plan.view.root(cx * 16, cz * 16))
        root = copy.deepcopy(before)
        set_value(root, 'isLightOn', 1, 0)
        for sec in get_list(root, 'sections'):
            sec.pop('BlockLight', None)
            sec.pop('SkyLight', None)
        roots[key] = root
        source = plan.view.originals[key][0]
        target = directory / Path(source).name
        if not target.exists():
            target.write_bytes(plan.view.regions[Path(source)])
        blob = target.read_bytes()
        region_data[str(target)] = blob
        originals[key] = str(target), read_chunk_from_region(blob, cx, cz)[1]
        paths.add(source)
    rewrite_regions(str(directory), roots, originals, region_data, {k: set() for k in roots})
    all_chunks = set(chunks) | halo
    stamp_regions(directory, paths, all_chunks)
    # Recheck every chunk in every staged region against the original world.
    for source in paths:
        data = (directory / Path(source).name).read_bytes()
        rx, rz = map(int, Path(source).name.split('.')[1:3])
        for cx in range(rx * 32, rx * 32 + 32):
            for cz in range(rz * 32, rz * 32 + 32):
                key = cx, cz
                a = read_chunk_from_region(plan.view.regions[Path(source)], *key)
                b = read_chunk_from_region(data, *key)
                if key in all_chunks:
                    after = read_nbt(b[0])[1]
                    verify_changed(plan.view.roots[key], after, key, chunks.get(key, set()),
                                   plan.edits, plan.bes)
                    assert get(after, 'isLightOn') == 0
                    if key in halo:
                        assert after.get('Heightmaps') == plan.view.roots[key].get('Heightmaps')
                    assert all('BlockLight' not in sec and 'SkyLight' not in sec
                               for sec in get_list(after, 'sections'))
                else:
                    assert a == b, ('Unchanged chunk bytes differ', key)
    return halo


def inventory():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = Tractor(WorldView(WORLD)).build()
            for root in plan.view.roots.values():
                assert read_nbt(write_nbt('', root))[1] == root, 'NBT round-trip failed'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='tractor-stage-', dir=BACKUPS) as temporary:
                directory = Path(temporary)
                paths, chunks = stage_plan(plan, directory)
                halo = add_light_halo(plan, directory, paths, chunks)
                staged_sha = {p: digest(directory / Path(p).name) for p in paths}
                summary = dict(world=str(WORLD), position=[-5049, 72, 2335], nose='south',
                               edit_bounds=BOUNDS, block_cells=len(plan.edits),
                               framed_shapes=len(plan.bes), block_chunks=len(chunks),
                               light_only_chunks=len(halo), regions=sorted(paths),
                               parts=dict(plan.parts), applied=False, game_tested=False)
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return summary
                before_files = inventory()
                backup = BACKUPS / (datetime.now().strftime('smooth-%Y%m%d-%H%M%S') + '-before-tractor-rebuild')
                backup.mkdir()
                originals = {}
                for path in sorted(paths):
                    source = Path(path)
                    originals[path] = digest(source)
                    assert originals[path] == hashlib.sha256(plan.view.regions[source]).hexdigest()
                    target = backup / 'region' / source.name
                    target.parent.mkdir(exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == originals[path]
                journal = [dict(pos=p, before=plan.original[p], after=b,
                                before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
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
                        assert live.entities.get(p) == plan.bes.get(p)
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
                print('APPLIED_AND_VERIFIED', json.dumps({k: v for k, v in summary.items()
                                                        if k != 'world_files_before'}), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
