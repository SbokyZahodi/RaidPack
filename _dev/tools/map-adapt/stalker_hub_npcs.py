"""Dress the stalker hub workstations at the Army Warehouses base, offline.

The base itself was refitted earlier by ``stalker_hub.py``.  This pass adds the
missing field kitchen and night fire, then verifies every authored NPC station
from ``stalker_hub_catalog.json``: real floor, two blocks of headroom, no
furniture/wall collision, and a bounded 3D route from the arrival point.
Dry-run by default; ``--apply`` locks the world, stages MCA files, keeps a
region backup and a cell journal, and verifies the published result.
``--verify`` is read-only: it checks the published props and every station.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import itertools
import json
import math
import shutil
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, INSTANCE, WorldView, digest, stage_plan, state)
from dress_nii_offices import intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from rework_svalka_checkpoint import Checkpoint
from svalka_smooth_transaction import atomic_copy, locked, manifest

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
CATALOG = Path(__file__).with_name('stalker_hub_catalog.json')
BOUNDS = (-4016, -3834, 68, 110, 566, 720)
ROUTE_BOUNDS = (-4016, -3834, 566, 720, 81, 97)
EPS = 1e-5
NON_SOLID = {
    'minecraft:torch', 'minecraft:wall_torch', 'minecraft:lantern', 'minecraft:rail',
    'minecraft:heavy_weighted_pressure_plate', 'minecraft:light_weighted_pressure_plate',
    'minecraft:stone_pressure_plate', 'minecraft:grass', 'minecraft:tall_grass',
    'minecraft:fern', 'minecraft:large_fern', 'minecraft:snow', 'minecraft:dead_bush',
    'minecraft:oak_sapling', 'minecraft:spruce_sapling',
}


def passable(block):
    name = get(block, 'Name')
    if name in AIR or name in NON_SOLID:
        return True
    if name.endswith(('_door', '_fence_gate', '_carpet', '_button', '_pressure_plate')):
        return True
    return False


def solid(block):
    name = get(block, 'Name')
    return name not in AIR and name not in NON_SOLID


class StalkerNpcs(Checkpoint):
    EXPECTED_ANCHORS = (
        ((-3952, 82, 689), 'zcraft_decorations:sfz_zaotai', {'facing': 'south'}),
        ((-3954, 85, 689), 'minecraft:lantern', {'hanging': 'true'}),
        ((-3964, 82, 685), 'minecraft:campfire', {'lit': 'true'}),
        ((-3963, 82, 685), 'zcraft_decorations:sfz_dengzi', {'facing': 'west'}),
        ((-3965, 82, 685), 'zcraft_decorations:sfz_dengzi', {'facing': 'east'}),
        ((-3966, 82, 686), 'zcraft_decorations:sfz_zhixiang', {'facing': 'south'}),
        ((-3962, 82, 686), 'zcraft_decorations:sfz_shuipinglaji', {'facing': 'south'}),
        ((-3961, 82, 684), 'zcraft_decorations:sfz_sanluodebaozhi', {'facing': 'south'}),
        ((-3966, 82, 684), 'zcraft_decorations:sfz_laji_4', {'facing': 'south'}),
    )

    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS
        catalog = json.loads(CATALOG.read_text(encoding='utf8'))
        self.stations = catalog['stations']
        self.arrival = catalog['arrival']
        self.station_paths = {}
        self.route_cells = 0
        self.route_ymax = 0

    def put(self, pos, block, entity=None):
        x, y, z = pos
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('outside hub envelope', pos)
        assert pos not in self.view.entities, ('protected existing block entity', pos)
        assert pos not in self.edits, ('duplicate edit', pos)
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = entity
        self.parts[self.part] += 1

    def prop(self, name, x, y, z, facing='south', role='', tabletop=False):
        self.decor(name, (x, y, z), facing, tabletop=tabletop,
                   group=self.part + ': ' + role)

    def litter(self, entries):
        for name, x, y, z in entries:
            self.prop(name, x, y, z,
                      role='localized traces of use; outside the service aisle')

    def collect_existing(self):
        """Reserve every installed ZCraft model so new props cannot overlap it."""
        for x in range(-4016, -3833):
            for z in range(566, 721):
                for y in range(78, 96):
                    name = get(self.view.block((x, y, z)), 'Name')
                    if name.startswith('zcraft_decorations:') and name != \
                            'zcraft_decorations:collision_proxy':
                        props = get(self.view.block((x, y, z)), 'Properties', {})
                        facing = get(props, 'facing') or 'south'
                        for box in self.visual_boxes(name.split(':')[1], (x, y, z), facing):
                            self.boxes.append((box, name, (x, y, z)))

    def kitchen(self):
        self.part = 'south shelter: field stove and hanging work light'
        assert get(self.current((-3952, 82, 689)), 'Name') in AIR
        assert get(self.current((-3952, 81, 689)), 'Name') not in AIR
        self.prop('sfz_zaotai', -3952, 82, 689, 'south',
                  role='field stove; cook works from the north, serving to the south')
        assert get(self.current((-3954, 85, 689)), 'Name') in AIR
        assert get(self.current((-3954, 86, 689)), 'Name').endswith('_slab'), \
            'hanging lantern needs the shelter canopy above'
        self.put((-3954, 85, 689), state('lantern', hanging='true', waterlogged='false'))

        self.part = 'shelter forecourt: night fire, seating and dry kindling'
        assert get(self.current((-3964, 82, 685)), 'Name') in AIR
        assert get(self.current((-3964, 81, 685)), 'Name') not in AIR
        self.put((-3964, 82, 685), state('campfire', lit='true', signal_fire='false',
                                        facing='south', waterlogged='false'))
        self.prop('sfz_dengzi', -3963, 82, 685, 'west', role='seat facing the fire from the east')
        self.prop('sfz_dengzi', -3965, 82, 685, 'east', role='seat facing the fire from the west')
        self.prop('sfz_zhixiang', -3966, 82, 686, 'south',
                  role='dry kindling and firewood kept clear of the fire')
        self.litter([
            ('sfz_shuipinglaji', -3962, 82, 686),
            ('sfz_sanluodebaozhi', -3961, 82, 684),
            ('sfz_laji_4', -3966, 82, 684),
        ])

    def standable(self, pos, furniture):
        x, y, z = pos
        x0, x1, z0, z1, y0, y1 = ROUTE_BOUNDS
        if not (x0 <= x <= x1 and z0 <= z <= z1 and y0 <= y <= y1):
            return False
        if not solid(self.current((x, y - 1, z))):
            return False
        if not passable(self.current((x, y, z))) or not passable(self.current((x, y + 1, z))):
            return False
        return (x, y, z) not in furniture and (x, y + 1, z) not in furniture

    def validate(self):
        furniture = set()
        for box, _, _ in self.boxes:
            for cell in itertools.product(*(range(math.floor(box[i] + EPS),
                                                  math.ceil(box[i + 3] - EPS))
                                            for i in range(3))):
                furniture.add(cell)

        start = (math.floor(self.arrival['x']), int(self.arrival['y']),
                 math.floor(self.arrival['z']))
        assert self.standable(start, furniture), ('arrival obstructed', start)
        distance = {start: 0}
        todo = deque([start])
        while todo:
            x, y, z = todo.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                for dy in (0, 1, -1):
                    q = (x + dx, y + dy, z + dz)
                    if q not in distance and self.standable(q, furniture):
                        distance[q] = distance[(x, y, z)] + 1
                        todo.append(q)
        self.route_cells = len(distance)
        self.route_ymax = max(y for _, y, _ in distance)

        for station in self.stations:
            p = station['position']
            x, y, z = p['x'], p['y'], p['z']
            cell = (math.floor(x), int(y), math.floor(z))
            assert self.standable(cell, furniture), ('station obstructed', station['id'], cell)
            assert cell in distance, ('station unreachable', station['id'], cell)
            body = (x - .4, y, z - .4, x + .4, y + 1.9, z + .4)
            for box, name, pos in self.boxes:
                assert not intersects(body, box), ('NPC/model collision', station['id'], name, pos)
            floor = self.current((cell[0], cell[1] - 1, cell[2]))
            floor_name = get(floor, 'Name')
            if floor_name.endswith('_slab'):
                assert get(get(floor, 'Properties', {}), 'type') != 'bottom', \
                    ('station floats over bottom slab', station['id'], cell)
            self.station_paths[station['id']] = distance[cell]

        return dict(
            route_cells=self.route_cells,
            route_ymax=self.route_ymax,
            person_box=[.8, 1.9],
            stations_checked=len(self.stations),
            station_steps=self.station_paths,
            furniture_cells=len(furniture),
            limitation='Static data and 3D cell BFS only; lighting, collisions and looks need the game test.',
        )


def build(view):
    plan = StalkerNpcs(view)
    try:
        plan.collect_existing()
        plan.kitchen()
        plan.edits = {p: b for p, b in plan.edits.items()
                      if b != view.block(p) or plan.bes.get(p) != view.entities.get(p)}
        plan.bes = {p: b for p, b in plan.bes.items() if p in plan.edits}
        plan.validation = plan.validate()
        plan.summary = dict(parts=dict(plan.parts), decor=len(plan.anchors),
                            stations=len(plan.stations),
                            route_cells=plan.route_cells, route_ymax=plan.route_ymax)
        return plan
    except BaseException:
        plan.jar.close()
        raise


def verify_applied(view):
    """Read-only check of the published kitchen/fire and all NPC stations."""
    plan = StalkerNpcs(view)
    try:
        plan.collect_existing()
        for pos, name, props in plan.EXPECTED_ANCHORS:
            block = view.block(pos)
            assert get(block, 'Name') == name, ('missing applied prop', pos, name,
                                                get(block, 'Name'))
            for key, value in props.items():
                actual = get(get(block, 'Properties', {}), key)
                assert actual == value, ('applied prop state', pos, key, actual, value)
        validation = plan.validate()
        summary = dict(applied=True, anchors_checked=len(plan.EXPECTED_ANCHORS),
                       validation=validation, game_tested=False)
        print('APPLIED_STATE_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
        return summary
    finally:
        plan.jar.close()


def run(apply=False, verify=False):
    assert WORLD.name == 'projecty-world' and WORLD.parent.name == 'saves'
    with locked(WORLD):
        view = WorldView(WORLD)
        applied = all(get(view.block(pos), 'Name') == name
                      for pos, name, _ in StalkerNpcs.EXPECTED_ANCHORS)
        if verify or applied:
            if apply and applied:
                print('ALREADY_APPLIED: world already contains this pass; '
                      'use --verify for the read-only check', flush=True)
            return verify_applied(view)
        plan = build(view)
        try:
            for root in view.roots.values():
                assert read_nbt(write_nbt('', root))[1] == root, 'Lossless NBT round-trip failed'
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='stalker-hub-npcs-', dir=BACKUPS) as tmp:
                stage = Path(tmp)
                paths, chunks = stage_plan(plan, stage)
                halo = add_light_halo(plan, stage, paths, chunks)
                summary = dict(world=str(WORLD), cells=len(plan.edits), decor=len(plan.anchors),
                               block_entities=len(plan.bes), geometry_chunks=len(chunks),
                               light_only_chunks=len(halo), regions=sorted(paths),
                               summary=plan.summary, validation=plan.validation,
                               applied=False, game_tested=False, template_updated=False)
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False), flush=True)
                    return summary
                before = manifest(WORLD)
                template = manifest(INSTANCE / 'projecty/projecty-world')
                backup = BACKUPS / ('stalker-hub-npcs-' +
                                    datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup / 'region').mkdir(parents=True)
                original = {p: hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
                final = {p: digest(stage / Path(p).name) for p in paths}
                for p in sorted(paths):
                    assert digest(Path(p)) == original[p], ('source changed', p)
                    shutil.copy2(p, backup / 'region' / Path(p).name)
                    assert digest(backup / 'region' / Path(p).name) == original[p]
                journal = [dict(pos=p, before=view.block(p), after=b,
                                before_entity=view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup), original_sha256=original, final_sha256=final,
                               anchors=plan.anchors, world_files_before=before,
                               template_files_before=template)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding='utf8')
                replaced = []
                try:
                    assert manifest(WORLD) == before, 'World changed before publication'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template
                    for p in sorted(paths):
                        atomic_copy(stage / Path(p).name, Path(p))
                        replaced.append(p)
                    live = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert live.block(p) == b, ('live block mismatch', p)
                        assert live.entities.get(p) == plan.bes.get(p), ('live BE mismatch', p)
                    expected = dict(before)
                    expected.update({Path(p).relative_to(WORLD).as_posix(): sha
                                     for p, sha in final.items()})
                    assert manifest(WORLD) == expected, 'Unexpected world file changed'
                    assert manifest(INSTANCE / 'projecty/projecty-world') == template, 'Template changed'
                    summary.update(applied=True, template_unchanged=True,
                                   unchanged_world_files_verified=len(before) - len(paths))
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2),
                                      encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):
                        atomic_copy(backup / 'region' / Path(p).name, Path(p))
                    assert manifest(WORLD) == before, 'Rollback mismatch'
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(
                    {k: v for k, v in summary.items()
                     if k not in ('anchors', 'world_files_before', 'template_files_before')},
                    ensure_ascii=False), flush=True)
                return summary
        finally:
            plan.jar.close()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group()
    group.add_argument('--apply', action='store_true')
    group.add_argument('--verify', action='store_true',
                       help='read-only check of the already applied props and stations')
    arguments = parser.parse_args()
    run(arguments.apply, arguments.verify)
