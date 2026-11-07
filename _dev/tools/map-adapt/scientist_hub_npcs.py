"""Dress the Yantar scientist bunker for its persistent NPC stations.

Offline map work only: the default run stages the edit and verifies it without
touching the world. --apply locks the working world, keeps exact region
backups and a cell journal, then re-reads the result. The protected character
template, zones, entities and Java catalog are never edited here.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import math
import os
import shutil
import tempfile
from collections import deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state
from dress_nii_offices import intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from rework_nii_complex import hashes
from rework_svalka_checkpoint import Checkpoint

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
CATALOG = Path(__file__).with_name('scientist_hub_catalog.json')
# Working envelope requested for this task. New geometry goes only into air.
BOUNDS = (-5205, -5145, 66, 75, 1644, 1692)
# Captured from the live world after the base furnishing transaction.
SURVEY_SHA = 'd85120de45f0725ca6baf7aef120d810391904c70a5109973636e552bbe2b39b'
ARRIVAL = (-5176.5, 67, 1684.5, 180)

# All furniture stays in cells that were empty before this transaction.
DECOR = [
    ('commander post in the south hall', 'sci_commander_desk', 'sfz_zhuozi_5',
     (-5170, 68, 1671), 'south', False),
    ('commander post in the south hall', 'sci_commander_chair', 'sfz_dengzi',
     (-5170, 68, 1672), 'north', False),
    ('commander post in the south hall', 'sci_commander_lamp', 'sfz_taidengai',
     (-5169, 69, 1671), 'south', True),
    ('commander post in the south hall', 'sci_commander_papers', 'sfz_wenjian_33',
     (-5170, 69, 1671), 'south', True),
    ('workshop generator', 'sci_technician_generator', 'sfz_fadianji',
     (-5194, 67, 1682), 'south', False),
    ('laboratory bench notes', 'sci_lab_notes', 'sfz_wenjian_33',
     (-5175, 69, 1660), 'south', False),
    ('medical trace', 'sci_medical_pills', 'sfz_sanluoyaopin',
     (-5195, 68, 1672), 'south', False),
    ('quartermaster intake trace', 'sci_supply_papers', 'sfz_wenjian_33',
     (-5159, 68, 1664), 'south', False),
    ('technician working trace', 'sci_workshop_cup', 'sfz_shuipinglaji',
     (-5196, 68, 1681), 'south', False),
    ('resident trace at the northeast bunk', 'sci_bunk_bottle', 'sfz_shuipinglaji',
     (-5168, 68, 1667), 'south', False),
    ('commander post in the south hall', 'sci_hall_dropped_page', 'sfz_wenjian_33',
     (-5172, 68, 1672), 'west', False),
]
LIGHTS = [(-5179, 70, 1671), (-5169, 70, 1671)]


def catalog_stations():
    hub = json.loads(CATALOG.read_text(encoding='utf8'))
    stations = []
    for station in hub['stations']:
        p = station['position']
        stations.append(dict(id=station['id'], name=station['name'],
                             role=station['role'], suit=station['suit'],
                             x=float(p['x']), y=float(p['y']),
                             z=float(p['z']), yaw=float(p['yaw'])))
    return hub, stations


def survey(view):
    a, b, c, d, e, f = BOUNDS
    return [[(x, y, z), view.block((x, y, z)), view.entities.get((x, y, z))]
            for x in range(a, b + 1) for y in range(c, d + 1)
            for z in range(e, f + 1)]


def body(x, y, z):
    return x - .4, y, z - .4, x + .4, y + 1.9, z + .4


class NpcDressing(Checkpoint):
    def put(self, pos, block, entity=None):
        x, y, z = pos
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('bounds', pos)
        current = get(self.current(pos), 'Name')
        assert current in AIR, ('occupied cell', pos, current)
        assert pos not in self.view.entities, ('protected block entity', pos)
        self.edits[pos] = copy.deepcopy(block)
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = copy.deepcopy(entity)
        self.parts[self.part] += 1

    def block(self, x, y, z, name, **props):
        self.put((x, y, z), state(name, **props))

    def collect_existing_models(self):
        boxes = []
        for p, s in self.original.items():
            name = get(s, 'Name')
            if not name.startswith('zcraft_decorations:'):
                continue
            short = name.split(':', 1)[1]
            if short == 'collision_proxy':
                continue
            props = get(s, 'Properties')
            facing = dict(props).get('facing', 'north') if props else 'north'
            if isinstance(facing, tuple):
                facing = facing[1]
            for box in self.visual_boxes(short, p, facing):
                boxes.append((box, short, p))
        return boxes

    def build(self):
        cells = survey(self.view)
        fingerprint = hashlib.sha256(
            json.dumps(cells, sort_keys=True).encode()).hexdigest()
        assert fingerprint == SURVEY_SHA, (
            'site changed since survey or already dressed', fingerprint)
        self.original = {tuple(p): copy.deepcopy(s) for p, s, _ in cells}
        self.existing_boxes = self.collect_existing_models()

        for part, label, name, pos, facing, tabletop in DECOR:
            self.part = f'{part}: {label}'
            self.decor(name, pos, facing, tabletop=tabletop)

        self.part = 'south hall hanging lamps'
        for x, y, z in LIGHTS:
            assert get(self.current((x, y + 1, z)), 'Name') not in AIR, (
                'lantern needs a solid ceiling', (x, y, z))
            self.block(x, y, z, 'lantern', hanging='true', waterlogged='false')

        self.edits = {p: s for p, s in self.edits.items()
                      if s != self.original[p]
                      or self.bes.get(p) != self.view.entities.get(p)}
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        self.validate()
        return self

    def clear(self, x, z, y):
        if get(self.current((x, y - 1, z)), 'Name') in AIR:
            return False
        if any(get(self.current((x, yy, z)), 'Name') not in AIR
               for yy in (y, y + 1)):
            return False
        return not any(intersects(body(x + .5, y, z + .5), box)
                       for box, _, _ in self.existing_boxes + [
                           (b, a['id'], a['pos']) for a in self.anchors
                           for b in self.visual_boxes(a['id'], a['pos'], a['facing'])])

    def walk_clear(self, x, z, y):
        if get(self.current((x, y - 1, z)), 'Name') in AIR:
            return False
        return all(get(self.current((x, yy, z)), 'Name') in AIR
                   for yy in (y, y + 1))

    def validate(self):
        hub, stations = catalog_stations()
        for station in stations:
            p = (station['x'], station['y'], station['z'])
            a, b, c, d, e, f = BOUNDS
            assert a <= p[0] < b + 1 and c <= p[1] < d + 1 and e <= p[2] < f + 1, (
                'station outside working envelope', station)
            assert hub['bounds']['minX'] <= p[0] <= hub['bounds']['maxX'] + 1
            assert hub['bounds']['minY'] <= p[1] <= hub['bounds']['maxY'] + 1
            assert hub['bounds']['minZ'] <= p[2] <= hub['bounds']['maxZ'] + 1

        # Body prisms must stay clear of every existing and new decoration.
        models = self.existing_boxes + [
            (b, a['id'], a['pos']) for a in self.anchors
            for b in self.visual_boxes(a['id'], a['pos'], a['facing'])]
        for station in stations:
            bb = body(station['x'], station['y'], station['z'])
            for box, name, pos in models:
                assert not intersects(bb, box), (
                    'station body overlaps model', station['id'], name, pos)
        for i, first in enumerate(stations):
            for second in stations[i + 1:]:
                assert not intersects(body(first['x'], first['y'], first['z']),
                                      body(second['x'], second['y'], second['z'])), (
                    'station bodies overlap', first['id'], second['id'])

        # Walkable route with a 0.8 x 1.9 body and one-block step changes.
        start = (math.floor(ARRIVAL[0]), int(ARRIVAL[1]), math.floor(ARRIVAL[2]))
        assert self.walk_clear(start[0], start[2], start[1]), 'arrival blocked'
        seen = {start}
        todo = deque([start])
        while todo:
            x, y, z = todo.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, nz = x + dx, z + dz
                for ny in (y - 1, y, y + 1):
                    if not (66 <= ny <= 70):
                        continue
                    node = (nx, ny, nz)
                    if node not in seen and self.walk_clear(nx, nz, ny):
                        seen.add(node)
                        todo.append(node)
        self.route_count = len(seen)
        for station in stations:
            node = (math.floor(station['x']), int(station['y']),
                    math.floor(station['z']))
            assert node in seen, ('station unreachable', station['id'], node)
            x, z = node[0], node[2]
            assert self.clear(x, z, int(station['y'])), (
                'station cell obstructed', station['id'], node)

        # Existing block entities, including the preserved lab and beds.
        for p, be in self.view.entities.items():
            if p in self.original:
                assert p not in self.edits, ('existing block entity changed', p)
        # Every new decoration must sit in the requested envelope and be lit
        # through its anchor; the staged light halo is generated afterwards.
        for anchor in self.anchors:
            x, y, z = anchor['pos']
            a, b, c, d, e, f = BOUNDS
            assert a <= x <= b and c <= y <= d and e <= z <= f, (
                'decoration outside envelope', anchor)
        self.station_count = len(stations)
        self.decor_count = len(self.anchors)


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            plan = NpcDressing(WorldView(WORLD))
            try:
                plan.build()
                for root in plan.view.roots.values():
                    assert read_nbt(write_nbt('', root))[1] == root
                BACKUPS.mkdir(exist_ok=True, parents=True)
                with tempfile.TemporaryDirectory(
                        prefix='scientist-hub-npcs-stage-', dir=BACKUPS) as temp:
                    stage = Path(temp)
                    paths, chunks = stage_plan(plan, stage)
                    halo = add_light_halo(plan, stage, paths, chunks)
                    hub, stations = catalog_stations()
                    summary = dict(
                        world=str(WORLD), bounds=BOUNDS, arrival=ARRIVAL,
                        catalog=str(CATALOG), hub=hub['id'],
                        stations=stations, station_count=len(stations),
                        cells=len(plan.edits), block_entities=len(plan.bes),
                        decor=plan.anchors, parts=dict(plan.parts),
                        route_cells=plan.route_count,
                        geometry_chunks=len(chunks), light_only_chunks=len(halo),
                        regions=sorted(paths), applied=False, game_tested=False)
                    if not apply:
                        print('DRY_RUN_VERIFIED', json.dumps(
                            {k: v for k, v in summary.items()
                             if k not in ('decor', 'stations')},
                            ensure_ascii=True))
                        return
                    before = hashes(WORLD)
                    template = hashes(INSTANCE / 'projecty/projecty-world')
                    backup = BACKUPS / ('scientist-hub-npcs-' + datetime.now(
                        timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                    backup.mkdir()
                    targets = {Path(p): (stage / Path(p).name).read_bytes()
                               for p in paths}
                    originals = {p: plan.view.regions[p] for p in targets}
                    for p, data in originals.items():
                        assert p.read_bytes() == data, ('world changed', p)
                        (backup / p.name).write_bytes(data)
                        assert digest(backup / p.name) == hashlib.sha256(data).hexdigest()
                    journal = [dict(pos=p, before=plan.original.get(p, plan.view.block(p)),
                                    after=s,
                                    before_entity=plan.view.entities.get(p),
                                    after_entity=plan.bes.get(p))
                               for p, s in sorted(plan.edits.items())]
                    (backup / 'block-journal.json.gz').write_bytes(
                        gzip.compress(json.dumps(journal).encode()))
                    summary.update(
                        backup=str(backup),
                        original_sha256={str(p): hashlib.sha256(b).hexdigest()
                                         for p, b in originals.items()},
                        final_sha256={str(p): hashlib.sha256(b).hexdigest()
                                      for p, b in targets.items()})
                    report = backup / 'report.json'
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2),
                                      encoding='utf8')
                    replaced = []
                    try:
                        assert hashes(WORLD) == before, 'World changed before replacement'
                        for p, data in targets.items():
                            fd, name = tempfile.mkstemp(
                                prefix='.scientist-hub-npcs-', suffix='.tmp',
                                dir=p.parent)
                            try:
                                with os.fdopen(fd, 'wb') as f:
                                    f.write(data)
                                    f.flush()
                                    os.fsync(f.fileno())
                                assert Path(name).read_bytes() == data
                                os.replace(name, p)
                                replaced.append(p)
                            finally:
                                if Path(name).exists():
                                    Path(name).unlink()
                        actual = WorldView(WORLD)
                        for p, s in plan.edits.items():
                            assert actual.block(p) == s
                            assert actual.entities.get(p) == plan.bes.get(p), ('live data', p)
                        after = hashes(WORLD)
                        changed = {str(p.relative_to(WORLD)) for p in targets}
                        assert before.keys() == after.keys()
                        assert all(after[k] == v for k, v in before.items()
                                   if k not in changed)
                        assert all(digest(p) == summary['final_sha256'][str(p)]
                                   for p in targets)
                        assert hashes(INSTANCE / 'projecty/projecty-world') == template
                        summary.update(applied=True,
                                       unchanged_world_files_verified=len(after) - len(changed),
                                       template_unchanged=True)
                        report.write_text(json.dumps(summary, ensure_ascii=False, indent=2),
                                          encoding='utf8')
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup / p.name, p)
                            assert digest(p) == summary['original_sha256'][str(p)]
                        raise
                    print('APPLIED_AND_VERIFIED', json.dumps(
                        {k: v for k, v in summary.items()
                         if k not in ('decor', 'stations')}, ensure_ascii=True))
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply)
