"""Rebuild the abandoned helicopter near -5126, 2207 in saves/projecty-world.

Offline, dry-run by default. Uses only vanilla materials and installed
FramedBlocks 9.4.3 collapsible geometry. Retains terrain, ZCraft props, zones,
entities and the protected character template. --apply requires a free world
session lock; saves a region backup and exact block journal for recovery.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import os
import shutil
import tempfile
from collections import Counter
from datetime import datetime
from pathlib import Path

from dress_agroprom import AIR, WorldView, digest, stage_plan, state
from nbtlib import get
from smooth_terrain import framed_be

WORLD = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft/saves/projecty-world'
BACKUPS = Path.home() / 'Documents/Project Y Backups'
ORIGIN = (-5125, 2207)
OLD_MATERIALS = {'green_terracotta', 'gray_terracotta', 'cyan_terracotta',
                 'white_terracotta', 'red_terracotta', 'gray_stained_glass',
                 'polished_basalt', 'iron_block', 'iron_bars', 'andesite',
                 'cracked_stone_bricks', 'polished_blackstone',
                 'polished_blackstone_slab', 'dark_oak_stairs', 'stone_brick_stairs',
                 'mossy_cobblestone'}
OLD_MATERIALS = {'minecraft:' + n for n in OLD_MATERIALS}
FACES = {'down': 0, 'up': 1, 'north': 2, 'south': 3, 'west': 4, 'east': 5}


class Helicopter:
    def __init__(self, view):
        self.view = view
        self.edits = {}
        self.bes = {}
        self.parts = Counter()
        self.part = 'remove original aircraft'

    def pos(self, u, y, v):
        return ORIGIN[0] + u, y, ORIGIN[1] + v

    def put(self, u, y, v, material, face=None, depths=(16, 16, 16, 16)):
        p = self.pos(u, y, v)
        if not (-5143 <= p[0] <= -5116 and 65 <= y <= 74 and 2198 <= p[2] <= 2216):
            raise ValueError(('Outside aircraft bounds', p))
        old = get(self.view.block(p), 'Name')
        # Existing scenery and natural ground may never be overwritten.
        if old not in AIR | OLD_MATERIALS:
            raise ValueError(('Would overwrite terrain or scenery', p, old))
        if p in self.view.entities:
            raise ValueError(('Would overwrite existing block entity', p))
        block = state(material)
        self.bes.pop(p, None)
        if face:
            if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths):
                raise ValueError(('Invalid collapse depths', p, depths))
            if max(depths) == 0:
                raise ValueError(('Empty geometry', p))
            block = state('framedblocks:framed_collapsible_block', face=face,
                          waterlogged='false', solid='true', rot_split_line='false')
            be = framed_be(*p, get(state(material), 'Name'))
            be.update(id=(8, 'framedblocks:framed_collapsible_block'),
                      face=(3, FACES[face]),
                      offsets=(3, sum((16 - d) << (5 * i) for i, d in enumerate(depths))))
            self.bes[p] = be
        self.edits[p] = block
        self.parts[self.part] += 1

    def panel(self, u, y, v, material, face='up', thickness=2):
        self.put(u, y, v, material, face, (thickness,) * 4)

    def build(self):
        # This small whitelist includes the original rotor and detached blade.
        # It excludes every natural block and all ZCraft decorations.
        original = Counter()
        for u in range(-11, 7):
            for y in range(65, 72):
                for v in range(-5, 6):
                    n = get(self.view.block(self.pos(u, y, v)), 'Name')
                    if n in OLD_MATERIALS:
                        original[n] += 1
                        self.put(u, y, v, 'air')
        if original['minecraft:green_terracotta'] != 82 or original['minecraft:iron_block'] != 2:
            raise ValueError(('Original helicopter fingerprint differs; do not apply twice', original))

        self.part = 'rounded fuselage and cargo cabin'
        for u in range(-4, 4):
            for v in (-1, 0, 1):
                self.put(u, 65, v, 'gray_terracotta')
            for side in (-1, 1):
                v = side * 2
                # Bottom face corner order SW,NW,NE,SE. Sides taper to belly.
                depths = (16, 5, 5, 16) if side < 0 else (5, 16, 16, 5)
                self.put(u, 66, v, 'green_terracotta', 'down', depths)
                self.put(u, 67, v, 'green_terracotta')
                self.put(u, 68, v, 'gray_stained_glass' if u in (-3, 0, 2, 3) else 'green_terracotta')
                roof = (3, 13, 13, 3) if side < 0 else (13, 3, 3, 13)
                self.put(u, 69, v, 'green_terracotta', 'up', roof)
            for v in (-1, 0, 1):
                self.put(u, 69, v, 'green_terracotta')
        # Two-block side opening connects to the original cabin and its props.
        for u in (-3, -2):
            for y in (66, 67, 68):
                self.put(u, y, 2, 'air')
        for u in (-3, -2):
            self.panel(u, 65, 2, 'gray_terracotta', thickness=8)
        # Rear bulkhead and a tapered shoulder into the tail boom.
        for v in (-1, 0, 1):
            for y in (66, 67, 68):
                self.put(-5, y, v, 'green_terracotta')
            self.put(-5, 69, v, 'green_terracotta', 'up', (6, 6, 16, 16))

        self.part = 'sloping glazed cockpit and nose'
        for u in (4, 5):
            for v in (-1, 0, 1):
                self.put(u, 65, v, 'gray_terracotta', 'down', (13, 13, 5, 5))
            for side in (-1, 1):
                self.put(u, 66, side * 2, 'green_terracotta', 'up', (12, 12, 12, 12))
                self.put(u, 67, side * 2, 'gray_stained_glass')
                # Upper greenhouse slopes down towards the nose.
                self.put(u, 68, side * 2, 'gray_stained_glass', 'up',
                         (16, 16, 8, 8) if u == 4 else (8, 8, 2, 2))
            for v in (-1, 0, 1):
                self.put(u, 68, v, 'green_terracotta' if v == 0 else 'gray_stained_glass',
                         'up', (16, 16, 8, 8) if u == 4 else (8, 8, 2, 2))
        # Carry the cabin roof into a continuous sloping canopy, without a
        # one-block vertical step between the roof and windshield.
        for u in (4, 5):
            for v in range(-2, 3):
                self.put(u, 68, v, 'green_terracotta' if v == 0 else 'gray_stained_glass')
                self.put(u, 69, v, 'green_terracotta' if v == 0 else 'gray_stained_glass',
                         'up', (13, 13, 7, 7) if u == 4 else (7, 7, 0, 0))
        for v in (-1, 0, 1):
            self.put(6, 66, v, 'green_terracotta')
            self.put(6, 67, v, 'green_terracotta' if v == 0 else 'gray_stained_glass',
                     'up', (16, 16, 16, 16))
            self.put(6, 68, v, 'green_terracotta' if v == 0 else 'gray_stained_glass',
                     'up', (16, 16, 0, 0))
        self.put(7, 66, 0, 'green_terracotta', 'up', (12, 12, 3, 3))

        self.part = 'twin turbine housings, intakes and exhausts'
        for side in (-1, 1):
            for u in (-2, -1, 0, 1):
                ds = (4, 4, 11, 11) if u == -2 else (11, 11, 4, 4) if u == 1 else (11,) * 4
                self.put(u, 70, side, 'gray_terracotta' if u == -2 else 'green_terracotta', 'up', ds)
            self.panel(2, 70, side, 'black_concrete', face='east', thickness=3)
            self.panel(-3, 70, side, 'black_concrete', face='west', thickness=8)

        self.part = 'narrow raised tail boom and stabilizers'
        for u in range(-15, -5):
            y = 68 if u >= -10 else 69
            self.put(u, y, 0, 'green_terracotta', 'up', (16 if y == 68 else 12,) * 4)
        # Continuous upper ramp into the raised rear half of the boom.
        self.put(-10, 69, 0, 'green_terracotta', 'up', (8, 8, 0, 0))
        self.put(-11, 69, 0, 'green_terracotta', 'up', (12, 12, 8, 8))
        for u in (-15, -14):
            self.put(u, 69, 0, 'green_terracotta')
            for y in (70, 71):
                self.panel(u, y, 0, 'green_terracotta', 'south', 4)
        self.panel(-14, 72, 0, 'green_terracotta', 'south', 4)
        for side in (-1, 1):
            for v in (side, side * 2):
                self.panel(-12, 69, v, 'green_terracotta', thickness=3)
        self.panel(-15, 70, -1, 'iron_block', 'north', 6)
        for du, dy in ((-1, 0), (-2, 0), (1, 0), (2, 0)):
            self.panel(-15 + du, 70 + dy, -1, 'black_concrete', thickness=2)
        for dy in (-1, 1, 2):
            self.panel(-15, 70 + dy, -1, 'black_concrete', 'east', 2)

        self.part = 'landing gear and rubber wheels'
        # Main gear remains within the old footprint, away from the fallen door.
        for side in (-1, 1):
            v = side * 2
            self.put(1, 65, v, 'black_concrete')
            self.panel(1, 66, v, 'polished_basalt', 'east', 4)
            self.panel(0, 66, v, 'gray_terracotta', thickness=3)
        self.put(-10, 65, 0, 'black_concrete')
        for y in (66, 67):
            self.panel(-10, y, 0, 'polished_basalt', 'east', 3)

        self.part = 'thin main rotor with one snapped blade'
        self.put(0, 70, 0, 'polished_basalt')
        self.panel(0, 71, 0, 'polished_basalt', 'east', 6)
        self.panel(0, 72, 0, 'iron_block', thickness=5)
        for du, dv, length in ((1, 0, 9), (-1, 0, 9), (0, -1, 9), (0, 1, 5)):
            for distance in range(1, length + 1):
                mat = 'gray_terracotta' if distance == 1 else 'black_concrete'
                if distance == length and length == 9:
                    mat = 'yellow_terracotta'
                self.panel(du * distance, 72, dv * distance, mat, thickness=2)
        # Replace the original rubble blade with a thin, recognizable fragment.
        for u in range(-8, -4):
            self.panel(u, 65, 5, 'black_concrete', thickness=2)

        # Keep only actual state/BE differences, retaining all original decor.
        self.edits = {p: b for p, b in self.edits.items()
                      if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)}
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = Helicopter(WorldView(WORLD)).build()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='helicopter-stage-', dir=BACKUPS) as temporary:
                paths, chunks = stage_plan(plan, Path(temporary))
                staged = {p: digest(Path(temporary) / Path(p).name) for p in paths}
                summary = dict(world=str(WORLD), position=[-5125, 67, 2207],
                               block_cells=len(plan.edits), framed_shapes=len(plan.bes),
                               chunks=len(chunks), parts=dict(plan.parts), applied=False,
                               validation='All planned blocks and block entities round-tripped; '
                               'unchanged chunk bytes and all blocks outside the edit journal verified.',
                               game_tested=False)
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return summary
                backup = BACKUPS / (datetime.now().strftime('smooth-%Y%m%d-%H%M%S') + '-before-helicopter-rebuild')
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
                journal = [dict(pos=p, before=plan.view.block(p), after=b,
                                before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup), original_sha256=originals)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                try:
                    for path in sorted(paths):
                        assert digest(Path(path)) == originals[path], 'World changed during staging'
                    for path in sorted(paths):
                        os.replace(Path(temporary) / Path(path).name, path)
                    assert all(digest(Path(p)) == sha for p, sha in staged.items())
                    summary.update(applied=True, final_sha256=staged)
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / 'region' / Path(path).name, path)
                        assert digest(Path(path)) == originals[path]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(summary), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
