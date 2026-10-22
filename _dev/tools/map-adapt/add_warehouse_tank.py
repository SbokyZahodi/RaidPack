"""Add a burnt-out tank beside the smooth warehouse, without launching Minecraft.

Dry-run by default. --apply requires an exclusive session lock and retains a
checked region backup plus an exact block journal. Terrain and earlier defenses
are preserved. Only air and small, non-solid plants may be replaced.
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
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, WorldView, digest, stage_plan, state
from fortify_military_warehouse import (
    BACKUPS, WORLD, WALK_THROUGH, WarehousePlan, refresh_chunk_timestamps, world_hashes,
)
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be, read_chunk_from_region

ORIGIN = (-5485, 2190)
FACES = {'down': 0, 'up': 1, 'north': 2, 'south': 3, 'west': 4, 'east': 5}


class Tank:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.parts = Counter()
        self.part = ''

    def pos(self, u, y, v):
        return ORIGIN[0] + u, y, ORIGIN[1] + v

    def put(self, u, y, v, material, *, collapse=None, depths=(16, 16, 16, 16), **props):
        p = self.pos(u, y, v)
        if not (-5491 <= p[0] <= -5478 and 73 <= y <= 77 and 2187 <= p[2] <= 2194):
            raise ValueError(('Outside tank bounds', p))
        old = get(self.view.block(p), 'Name')
        if old not in WALK_THROUGH or p in self.view.entities:
            raise ValueError(('Existing terrain, defenses or entity', p, old))
        if p in self.edits:
            raise ValueError(('Duplicate authored cell', p))
        block = state(material, **props)
        if collapse:
            assert len(depths) == 4 and all(isinstance(d, int) and 0 <= d <= 16 for d in depths)
            assert max(depths) > 0
            block = state('framedblocks:framed_collapsible_block', face=collapse,
                          waterlogged='false', solid='true', rot_split_line='false')
            be = framed_be(*p, get(state(material), 'Name'))
            be.update(id=(8, 'framedblocks:framed_collapsible_block'), face=(3, FACES[collapse]),
                      offsets=(3, sum((16 - d) << (5 * i) for i, d in enumerate(depths))))
            self.bes[p] = be
        elif material == 'framedblocks:framed_post':
            self.bes[p] = framed_be(*p, 'minecraft:gray_terracotta')
        self.edits[p] = block
        self.parts[self.part] += 1

    def panel(self, u, y, v, material, thickness=3):
        self.put(u, y, v, material, collapse='up', depths=(thickness,) * 4)

    def build(self):
        self.part = 'tracks, roadwheel hubs and broken right track'
        for side in (-1, 1):
            for u in range(-4, 5):
                # Right track severed behind the front idler; no intact belt
                # is drawn through the missing section.
                if side == 1 and u in (2, 3):
                    continue
                if abs(u) == 4:
                    self.put(u, 73, side * 2, 'black_concrete', face='up',
                             depths=(4, 4, 16, 16) if u < 0 else (16, 16, 4, 4))
                else:
                    self.put(u, 73, side * 2, 'black_concrete')
                    self.put(u, 73, side * 3, 'polished_blackstone_button',
                             **{'facing': 'north' if side < 0 else 'south',
                                'powered': 'false', 'face': 'wall'})
                if abs(u) < 4 and not (side == 1 and u in (1, 2, 3)):
                    self.panel(u, 74, side * 2, 'gray_terracotta' if u < 0 else 'green_terracotta', 3)

        self.part = 'low hull and sloped armored glacis'
        for u in range(-3, 4):
            for v in (-1, 0, 1):
                self.put(u, 73, v, 'gray_terracotta')
        for u in range(-4, 5):
            for v in (-1, 0, 1):
                if u >= 3:
                    ds = (14, 14, 8, 8) if u == 3 else (8, 8, 2, 2)
                elif u == -4:
                    ds = (4, 4, 14, 14)
                elif v == -1:
                    ds = (9, 16, 16, 9)
                elif v == 1:
                    ds = (16, 9, 9, 16)
                else:
                    ds = (16,) * 4
                burnt = (u <= -2 and v >= 0) or (u == -1 and v == 1)
                self.put(u, 74, v, 'black_terracotta' if burnt else 'green_terracotta',
                         collapse='up', depths=ds)

        self.part = 'beveled turret with open burnt hatch'
        for u in range(-2, 2):
            for v in (-1, 0, 1):
                if v == -1:
                    ds = (5, 13, 13, 5)
                elif v == 1:
                    ds = (13, 5, 5, 13)
                else:
                    ds = (16,) * 4
                if u == 1:
                    ds = tuple(max(3, d - (5 if i in (2, 3) else 0)) for i, d in enumerate(ds))
                self.put(u, 75, v, 'black_terracotta' if u == -2 else 'green_terracotta',
                         collapse='up', depths=ds)
        # Thin roof ring around a dark, open hatch and a raised hatch lid.
        self.panel(-1, 76, 0, 'black_concrete', 2)
        self.panel(0, 76, 0, 'green_terracotta', 3)
        self.put(-2, 76, 0, 'green_terracotta', collapse='west', depths=(3,) * 4)
        self.panel(-3, 75, 0, 'polished_blackstone', 2)

        self.part = 'shortened rusted gun tube'
        for u in (2, 3, 4, 5):
            self.put(u, 75, 0, 'framedblocks:framed_post', axis='x', solid='true', waterlogged='false')

        self.part = 'scattered track shoes and scorched armor fragments'
        for u, v, mat, thickness in [(2, 3, 'black_concrete', 2), (3, 4, 'black_concrete', 3),
                                      (1, 4, 'gray_terracotta', 2), (-3, 4, 'black_terracotta', 2),
                                      (6, 2, 'green_terracotta', 3)]:
            self.panel(u, 73, v, mat, thickness)
        return self

    def validate(self):
        # Do not put a flat vehicle on partial FramedBlocks terrain.
        for (x, y, z), block in self.edits.items():
            if y == 73:
                floor = get(self.view.block((x, 72, z)), 'Name')
                if floor not in {'minecraft:grass_block', 'minecraft:stone', 'minecraft:cobblestone'}:
                    raise ValueError(('Tank does not rest on solid apron', x, z, floor))
        # Reuse the static 2x2 route check against the CURRENT world, including
        # all previously installed barriers/proxies. Never rerun their builder.
        probe = WarehousePlan(self.view)
        try:
            probe.edits, probe.bes = self.edits, self.bes
            probe.validate_routes()
            self.route = probe.route
        finally:
            probe.jar.close()


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = Tank(WorldView(WORLD)).build()
            plan.validate()
            for cx, cz in {(x // 16, z // 16) for x, _, z in plan.edits}:
                path = Path(plan.view.originals[cx, cz][0])
                raw = read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, 'Source NBT not lossless'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='tank-stage-', dir=BACKUPS) as temp:
                stage = Path(temp)
                paths, chunks = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(stage / Path(raw).name,
                        [c for c in chunks if plan.view.originals[c][0] == raw])
                summary = dict(world=str(WORLD), position=[ORIGIN[0], 73, ORIGIN[1]],
                    blocks=len(plan.edits), framed_shapes=len(plan.bes), chunks=len(chunks),
                    parts=dict(plan.parts), route_width=2, route_steps=len(plan.route),
                    applied=False, game_tested=False)
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                before = world_hashes()
                backup = BACKUPS / ('warehouse-tank-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest(), 'World changed'
                    shutil.copy2(path, backup / path.name)
                    assert digest(backup / path.name) == digest(path)
                summary.update(backup=str(backup),
                    original_sha256={raw: digest(Path(raw)) for raw in paths},
                    final_sha256={raw: digest(stage / Path(raw).name) for raw in paths})
                journal = [dict(pos=p, before=plan.view.block(p), after=b,
                                after_entity=plan.bes.get(p)) for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                replaced, pending = [], []
                try:
                    for raw in sorted(paths):
                        path = Path(raw)
                        assert digest(path) == summary['original_sha256'][raw]
                        fd, name = tempfile.mkstemp(prefix='.tank-', suffix='.tmp', dir=path.parent)
                        pending.append(Path(name))
                        with os.fdopen(fd, 'wb') as stream:
                            stream.write((stage / path.name).read_bytes())
                            stream.flush()
                            os.fsync(stream.fileno())
                        os.replace(name, path)
                        replaced.append(path)
                    after = world_hashes()
                    changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert before.keys() == after.keys()
                    assert all(after[k] == sha for k, sha in before.items() if k not in changed)
                    assert all(digest(Path(raw)) == sha for raw, sha in summary['final_sha256'].items())
                    # Re-read every written block and its actual block entity.
                    saved = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert saved.block(p) == b
                        if p in plan.bes:
                            assert saved.entities[p] == plan.bes[p]
                    summary.update(applied=True, unchanged_world_files_verified=len(after) - len(paths))
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == summary['original_sha256'][str(path)]
                    raise
                finally:
                    for path in pending:
                        if path.exists():
                            path.unlink()
                print('APPLIED_AND_VERIFIED', json.dumps(summary), flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
