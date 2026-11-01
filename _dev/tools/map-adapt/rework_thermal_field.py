"""Sculpt the screenshot's grey scree into a baked, fractured thermal field.

The screenshot site is anomaly_zone_steam, not a registered lighter zone.
Only scenery in saves/projecty-world changes; zones and SavedData stay intact.
Dry-run by default. Never launches Minecraft. Uses the verified map writer,
exclusive world lock, exact cell journal, staged verification and SHA-256 backup.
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

from dress_agroprom import (AIR, INSTANCE, PLANTS, WorldView, digest, inside,
                            stage_plan, state, verify_changed)
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
NAME = 'thermal-scree'
BOUNDS = (-5177, -5087, 2556, 2641)
SURFACE = {'minecraft:' + n for n in ('sand', 'soul_sand', 'grass_block',
                                     'dirt', 'coarse_dirt')}
GROUND = SURFACE | {'minecraft:stone', 'minecraft:gravel', 'minecraft:andesite'}
# cx, cz, long radius, short radius; three different scales, no perfect rings.
EYES = ((-5148, 2614, 8.5, 6.5), (-5130, 2594, 11.0, 8.0),
        (-5107, 2575, 7.0, 5.5))
CRACKS = (
    ((-5148, 2614), (-5142, 2608), (-5141, 2600), (-5130, 2594)),
    ((-5130, 2594), (-5120, 2591), (-5116, 2581), (-5107, 2575)),
    ((-5148, 2614), (-5157, 2611), (-5163, 2603)),
    ((-5148, 2614), (-5145, 2621), (-5138, 2628)),
    ((-5130, 2594), (-5138, 2589), (-5140, 2580)),
    ((-5130, 2594), (-5124, 2603), (-5118, 2608)),
    ((-5107, 2575), (-5114, 2570), (-5119, 2563)),
    ((-5107, 2575), (-5100, 2580), (-5094, 2587)),
)
SNAGS = ((-5163, 2616, 5, 1), (-5140, 2579, 6, -1),
         (-5116, 2609, 4, 1), (-5099, 2587, 5, -1))
RIBS = ((-5141,2615,3), (-5155,2615,4), (-5126,2589,4),
        (-5137,2595,3), (-5103,2570,4), (-5111,2579,3))


def noise(x, z):
    return (math.sin(x * .23 + math.cos(z * .19)) +
            .6 * math.sin(z * .37 - x * .13)) / 1.6


def distance_segment(x, z, a, b):
    dx, dz = b[0] - a[0], b[1] - a[1]
    t = max(0., min(1., ((x-a[0])*dx + (z-a[1])*dz)/(dx*dx+dz*dz)))
    return math.hypot(x-a[0]-t*dx, z-a[1]-t*dz)


class ThermalField:
    def __init__(self, view):
        self.view, self.edits, self.bes = view, {}, {}
        self.rows, self.tops = {}, {}
        self.features = Counter()
        self.zone = next(o for o in view.zones['objects'] if o['id'] == 'anomaly_zone_steam')

    def current(self, p):
        return self.edits.get(p, self.view.block(p))

    def name(self, p):
        return get(self.current(p), 'Name')

    def put(self, p, block):
        x, y, z = p
        assert BOUNDS[0] <= x <= BOUNDS[1] and BOUNDS[2] <= z <= BOUNDS[3]
        assert 60 <= y <= 81 and (x, z) in self.rows, ('Outside surveyed mask', p)
        assert p not in self.view.entities, ('Protected block entity', p)
        old = get(self.view.block(p), 'Name')
        assert old in GROUND | AIR | PLANTS, ('Protected original block', p, old)
        if block != self.view.block(p):
            self.edits[p] = block
        else:
            self.edits.pop(p, None)

    def survey(self):
        original = {}
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not inside(x+.5, z+.5, self.zone['points']):
                    continue
                y, n = self.view.surface(x, z)
                if 65 <= y <= 73 and n in SURFACE:
                    original[x, z] = (y, n)
        scree = {p for p, (_, n) in original.items()
                 if n in {'minecraft:sand', 'minecraft:soul_sand'}}
        assert 2700 < len(scree) < 3600, ('Wrong site / already applied', len(scree))
        for (x, z), (y, n) in original.items():
            # Grass in the existing scatter is retextured, distant meadow is preserved.
            if n == 'minecraft:grass_block' and not any(
                    (x+dx, z+dz) in scree for dx, dz in ((1,0),(-1,0),(0,1),(0,-1))):
                continue
            # Keep existing trunks, canopy, lights, decorated cells and framed seams.
            blocked = False
            for dx in range(-1, 2):
                for dz in range(-1, 2):
                    for yy in range(y-2, y+8):
                        p = (x+dx, yy, z+dz)
                        nm = get(self.view.block(p), 'Name')
                        if p in self.view.entities or nm == 'minecraft:light' or \
                                any(k in nm for k in ('wood', '_log', '_leaves')):
                            blocked = True
                            break
            if not blocked and all(get(self.view.block((x, yy, z)), 'Name') in GROUND
                                   for yy in range(y-2, y+1)) and all(
                                   get(self.view.block((x, yy, z)), 'Name') in AIR | PLANTS
                                   for yy in range(y+1, y+8)):
                self.rows[x, z] = (y, n)
        self.features['surveyed_columns'] = len(self.rows)

    def shape(self, x, z):
        def metric(e):
            cx, cz, rx, rz = e
            a = math.atan2((z-cz)/rz, (x-cx)/rx)
            q = math.hypot((x-cx)/rx, (z-cz)/rz)
            return q / (1 + .10*math.sin(a*3+cx) + .06*math.cos(a*5+cz)), a
        q, a = min((metric(e) for e in EYES), key=lambda v: v[0])
        crack = min(distance_segment(x, z, a, b)
                    for line in CRACKS for a, b in zip(line, line[1:]))
        return q, a, crack

    def ground(self):
        for (x, z), (y, original) in self.rows.items():
            q, a, crack = self.shape(x, z)
            n = noise(x, z)
            depth = 2 if q < .38 else 1 if q < .69 or crack < .61 else 0
            top = y - depth
            if depth:
                for yy in range(top+1, y+1):
                    self.put((x, yy, z), state('air'))
            # Broad fused crust, ash in sheltered pockets, grass lost gradually at edges.
            if q < .70:
                material = 'obsidian' if n > -.4 else 'basalt'
            elif q < 1.18 or crack < 1.6:
                material = 'obsidian' if n > -.25 else 'soul_soil'
            elif original == 'minecraft:grass_block':
                material = 'coarse_dirt' if n > -.1 else 'grass_block'
            elif n > .40:
                material = 'gravel'
            elif n < -.30:
                material = 'coarse_dirt'
            else:
                material = 'soul_soil'
            # Connected red fractures with sparse, recessed glowing windows.
            if crack < .61 or q < .30:
                material = 'red_terracotta'
                if (q < .29 and (x*7+z*11) % 5 < 3) or \
                        (crack < .54 and (x*13+z*7) % 13 == 0):
                    material = 'magma_block'
            props = {'axis': 'y'} if material == 'basalt' else {}
            block = self.view.block((x, y, z)) if material == 'grass_block' else state(material, **props)
            self.put((x, top, z), block)
            # The new surface always has continuous solid support.
            if get(self.view.block((x, top-1, z)), 'Name') in AIR:
                raise ValueError('Existing void below authored floor', x, top, z)
            self.tops[x, z] = top
            self.features['recessed_columns' if depth else 'surface_columns'] += 1
        # Broken wave crests: short raised plates on one side of each eye.
        for (x, z), top in self.tops.items():
            q, a, crack = self.shape(x, z)
            if .86 < q < 1.19 and crack > 2.1 and \
                    math.sin(a*2.0 + .6) > .24 and noise(x, z) > -.38:
                height = 2 if q > 1.0 and math.sin(a*2+.6) > .8 else 1
                for h in range(1, height+1):
                    mat = 'basalt' if h == 1 else 'blackstone'
                    self.put((x, top+h, z), state(mat, **({'axis':'y'} if mat == 'basalt' else {})))
                self.tops[x, z] += height
                self.features['raised_crust_columns'] += 1

    def ribs(self):
        # Tapered, grounded remnants of fused crust, grouped around the eyes.
        for x,z,height in RIBS:
            foot = [(x,z),(x+1,z),(x-1,z),(x,z+1),(x,z-1)]
            assert all(p in self.tops for p in foot), ('Crust rib outside surveyed ground',x,z)
            base=max(self.tops[p] for p in foot)
            for xx,zz in foot:
                for yy in range(self.tops[xx,zz]+1,base+1):
                    self.put((xx,yy,zz),state('obsidian'))
            for yy in range(base+1,base+height):
                assert self.name((x,yy,z)) in AIR | PLANTS
                self.put((x,yy,z),state('basalt',axis='y'))
            # Narrow cap visually tapers the remnant without floating blocks.
            self.put((x,base+height,z),state('blackstone_wall',east='none',north='none',
                                           south='none',west='none',up='true',waterlogged='false'))
            self.features['fused_crust_ribs'] += 1

    def deadwood(self):
        for x, z, height, direction in SNAGS:
            # Tree forms must fit completely; no automatic nearby-site fallback.
            cells = {(x, self.tops.get((x,z), 0)+h, z): 'y' for h in range(1, height+1)}
            y = self.tops.get((x,z), 0)
            cells[x+direction, y+height-1, z] = 'x'
            cells[x+direction, y+height, z] = 'y'
            cells[x, y+height-2, z+1] = 'z'
            if not y or any((p[0],p[2]) not in self.rows or self.name(p) not in AIR | PLANTS
                            for p in cells):
                raise ValueError('Deadwood conflicts with preserved geometry', x,z)
            for p, axis in cells.items():
                self.put(p, state('spruce_wood', axis=axis))
            self.features['spruce_snags'] += 1
        # A fallen trunk with a grounded broken root: away from the glowing seams.
        x, z = -5159, 2625
        positions = [(x+i, z) for i in range(6)]
        assert all(p in self.tops for p in positions), 'Fallen trunk outside surveyed floor'
        y = max(self.tops[p] for p in positions)+1
        for xx, zz in positions:
            # Small dark earth footing where the existing slope drops under the log.
            for yy in range(self.tops[xx,zz]+1, y):
                self.put((xx,yy,zz), state('soul_soil'))
            assert self.name((xx,y,zz)) in AIR | PLANTS
            self.put((xx,y,zz), state('spruce_wood', axis='x'))
        self.features['fallen_trunks'] += 1

    def validate(self):
        hot = [p for p,b in self.edits.items() if get(b,'Name') == 'minecraft:magma_block']
        assert 30 <= len(hot) <= 150, ('Thermal accents outside intended density', len(hot))
        self.features['recessed_magma_blocks'] = len(hot)
        for p in hot:
            x,y,z = p
            assert y < self.rows[x,z][0], ('Hot accent must be recessed', p)
        for p,b in self.edits.items():
            n = get(b,'Name')
            if n in AIR: continue
            x,y,z=p
            below=self.name((x,y-1,z))
            if below in AIR:
                assert n == 'minecraft:spruce_wood' and any(
                    self.name(q) == 'minecraft:spruce_wood'
                    for q in ((x-1,y,z),(x+1,y,z),(x,y,z-1),(x,y,z+1))), ('Floating block',p)
            assert n not in {'minecraft:lava', 'minecraft:fire', 'minecraft:light'}
        assert self.features['spruce_snags'] == 4
        return self

    def build(self):
        self.survey()
        self.ground()
        self.ribs()
        self.deadwood()
        return self.validate()


def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            if any(json.loads(p.read_text('utf-8')).get('applied')
                   for p in BACKUPS.glob(NAME+'-*/report.json')):
                raise ValueError('Already applied; use the selective block journal for revisions')
            plan = ThermalField(WorldView(WORLD)).build()
            journal = [dict(pos=p, before=plan.view.block(p), after=b,
                            before_entity=None, after_entity=None)
                       for p,b in sorted(plan.edits.items())]
            geometry = {(x//16,z//16) for x,y,z in plan.edits}
            halo = {(cx+dx,cz+dz) for cx,cz in geometry
                    for dx in (-1,0,1) for dz in (-1,0,1)}
            for cx,cz in halo-geometry:
                p=(cx*16,0,cz*16)
                plan.edits[p]=plan.view.block(p)
                if p in plan.view.entities: plan.bes[p]=plan.view.entities[p]
            for cx,cz in halo:
                path=Path(plan.view.originals[cx,cz][0])
                raw=terrain.read_chunk_from_region(plan.view.regions[path],cx,cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, 'NBT round trip is not lossless'
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix=NAME+'-stage-',dir=BACKUPS) as folder:
                stage=Path(folder)
                paths,changes=stage_plan(plan,stage)
                for raw in paths:
                    p=stage/Path(raw).name
                    data=bytearray(p.read_bytes())
                    for cx,cz in changes:
                        if plan.view.originals[cx,cz][0] == raw:
                            i=terrain.chunk_index(cx,cz)
                            data[4096+i*4:4100+i*4]=int(time.time()).to_bytes(4,'big')
                    p.write_bytes(data)
                summary=dict(world=str(WORLD),applied=False,game_tested=False,
                             bounds=BOUNDS,eyes=EYES,blocks=len(journal),
                             block_entities_added=0,geometry_chunks=len(geometry),
                             lighting_halo_chunks=len(halo-geometry),region_files=sorted(paths),
                             features=dict(plan.features),
                             validation='Exact blocks, preserved metadata and BlockEntities, '
                             'untouched compressed chunks, grounded scenery, recessed hot '
                             'accents; heightmaps and light invalidated with neighbour halo.')
                print('STAGED_AND_VERIFIED',json.dumps(summary),flush=True)
                if not apply: return
                originals=world_hashes()
                backup=BACKUPS/(NAME+'-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                for raw in paths:
                    p=Path(raw)
                    assert digest(p) == hashlib.sha256(plan.view.regions[p]).hexdigest()
                    shutil.copy2(p,backup/p.name)
                    assert digest(backup/p.name) == digest(p)
                summary.update(backup=str(backup),
                               original_sha256={p:digest(Path(p)) for p in paths},
                               final_sha256={p:digest(stage/Path(p).name) for p in paths})
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                report=backup/'report.json'
                report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    assert all(digest(Path(p)) == summary['original_sha256'][p] for p in paths)
                    for raw in sorted(paths):
                        p=Path(raw)
                        fd,name=tempfile.mkstemp(prefix='.'+NAME+'-',suffix='.tmp',dir=p.parent)
                        try:
                            with os.fdopen(fd,'wb') as stream:
                                stream.write((stage/p.name).read_bytes());stream.flush();os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name,p)
                            replaced.append(p)
                        finally:
                            if Path(name).exists(): Path(name).unlink()
                    for raw in paths:
                        assert digest(Path(raw)) == summary['final_sha256'][raw]
                        data=Path(raw).read_bytes()
                        for key,allowed in changes.items():
                            if plan.view.originals[key][0] == raw:
                                root=read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1]
                                verify_changed(plan.view.roots[key],root,key,allowed,plan.edits,plan.bes)
                    final=world_hashes()
                    changed={str(Path(p).relative_to(WORLD)) for p in paths}
                    assert final.keys() == originals.keys()
                    assert all(final[k] == v for k,v in originals.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(final)-len(paths))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for p in replaced:
                        shutil.copy2(backup/p.name,p)
                        assert digest(p) == summary['original_sha256'][str(p)]
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
