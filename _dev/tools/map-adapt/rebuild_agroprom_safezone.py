"""Agroprom working-world renovation. Offline, transactional, dry-run by default.

The protected character template, gameplay zones, entities and hideout stations
are never written. Backups and exact NBT cell journals are retained for rollback.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import math
import shutil
import subprocess
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, PLANTS, INSTANCE, BACKUPS, Plan, WorldView, digest, stage_plan, state
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
LOCAL = Path(__file__).resolve().parents[1] / 'bluemap/.local'
FACES = dict(down=0, up=1, north=2, south=3, west=4, east=5)


class Safezone(Plan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()
        self.panels = []
        self.routes = set()
        self.roofs = []
        self.preserved = {}

    def put(self, q, block, entity=None):
        x, y, z = q
        assert -5419 <= x <= -5302 and 70 <= y <= 89 and 2648 <= z <= 2769, ('outside renovation', q)
        old = self.view.block(q)
        be = self.view.entities.get(q)
        # All existing furniture, its proxies and containers are protected.
        assert not get(old, 'Name').startswith('zcraft_decorations:') or q in SAMPLE_CELLS, ('preserve furniture', q)
        assert not be or get(be, 'id').startswith('framedblocks:') or q in SAMPLE_CELLS, ('preserve block entity', q)
        assert not any(get(old, 'Name').endswith(n) for n in ('_wood', '_log', '_leaves')), ('preserve tree', q)
        self.edits.pop(q, None)
        self.bes.pop(q, None)
        if old == block and be == entity:
            return
        self.edits[q] = copy.deepcopy(block)
        if entity:
            self.bes[q] = copy.deepcopy(entity)

    def b(self, x, y, z, name, **props):
        self.put((x, y, z), state(name, **props))

    def post(self, x, y, z, material='gray_terracotta', axis='y'):
        q = x, y, z
        be = framed_be(*q, get(state(material), 'Name'))
        # Ordinary FramedBlocks share the registered framed_tile entity type.
        self.put(q, state('framedblocks:framed_post', axis=axis, waterlogged='false', solid='true'), be)

    def shape(self, q, material, face='up', depths=(4, 4, 4, 4)):
        assert len(depths) == 4 and all(isinstance(d, int) and 0 <= d <= 16 for d in depths) and max(depths) > 0
        be = framed_be(*q, get(state(material), 'Name'))
        be.update(id=(8, 'framedblocks:framed_collapsible_block'), face=(3, FACES[face]),
                  offsets=(3, sum((16-d) << (5*i) for i, d in enumerate(depths))))
        self.put(q, state('framedblocks:framed_collapsible_block', face=face, waterlogged='false',
                          solid='true', rot_split_line='false'), be)

    def slab(self, q, material, thickness=3, face='up'):
        self.shape(q, material, face, (thickness,)*4)

    def fence_cell(self, x, z, axis, pier=False, gate=False):
        facing = 'north' if axis == 'x' else 'east'
        assert get(self.current((x,70,z)), 'Name') not in AIR, ('fence unsupported', x, z)
        for y in range(71,74):
            if pier:
                self.b(x,y,z,'stone_bricks')
            else:
                self.b(x,y,z,'zcraft_decorations:' + ('sfz_jinshuqiang' if gate else 'sovitwalltop' if y == 73 else 'sovitwallbot'), facing=facing)
        if pier:
            self.slab((x,74,z),'stone_bricks',3)
        else:
            self.decor('sfz_tiesiwang',(x,74,z),facing)
        self.panels.append(dict(x=x,z=z,axis=axis,pier=pier,gate=gate))

    def sample(self):
        # Three bays and a turn, in the same context and scale as the final fence.
        for x in range(-5391,-5378):
            for y in range(71,76):
                self.b(x,y,2768,'air')
            self.fence_cell(x,2768,'x')
        self.features['sample_bays'] = 3
        return self.finish()

    def perimeter(self):
        # Follow the old compound, with two small jogs around the guardhouses.
        segments = [('x',2653,-5417,-5399),('z',-5399,2649,2653),
                    ('x',2649,-5399,-5390),('z',-5390,2649,2653),
                    ('x',2653,-5390,-5303),('z',-5303,2653,2728),
                    ('x',2728,-5311,-5303),('z',-5311,2728,2768),
                    ('x',2768,-5417,-5311),('z',-5417,2653,2768)]
        points = {}
        corners = set()
        for axis,fixed,a,b in segments:
            for t in range(a,b+1):
                x,z = (t,fixed) if axis=='x' else (fixed,t)
                points.setdefault((x,z),axis)
                if t in (a,b):corners.add((x,z))
        # Remove the former fence's redundant return behind the eastern guardhouse.
        for x in range(-5311,-5302):
            for y in range(71,74):
                if get(self.view.block((x,y,2721)),'Name')=='minecraft:smooth_stone_slab':
                    self.b(x,y,2721,'air')
        # Wooden corner platforms and their ladders would provide a way over.
        for a,b,c,d in [(-5416,-5410,2654,2661),(-5309,-5304,2654,2661),
                        (-5416,-5410,2759,2766),(-5316,-5312,2759,2767),
                        (-5390,-5386,2676,2681),(-5316,-5312,2729,2734)]:
            for x in range(a,b+1):
                for z in range(c,d+1):
                    for y in range(71,80):
                        if get(self.view.block((x,y,z)),'Name') in {
                            'minecraft:oak_fence','minecraft:oak_planks','minecraft:oak_slab','minecraft:ladder'}:
                            self.b(x,y,z,'air')
        for x,z in points:
            for y in range(71,76):self.b(x,y,z,'air')
        for (x,z),axis in points.items():
            gate = (x==-5303 and 2704<=z<=2710) or (z==2653 and -5410<=x<=-5400)
            self.fence_cell(x,z,axis,pier=(x,z) in corners,gate=gate)
        self.features.update(closed_gate_openings=2,continuous_perimeter_cells=len(points),removed_climbable_timber_platforms=6)

    def roof_rect(self, label, box, eave, material, along='z', rise=4, clear_top=89):
        a,b,c,d = box
        # Work only over this building; preserve all of its lower rooms and props.
        roof_names = {'minecraft:air','minecraft:quartz_block','minecraft:iron_bars','minecraft:glass_pane',
                      'minecraft:stone_brick_slab','minecraft:smooth_stone_slab','minecraft:nether_brick_fence',
                      'minecraft:nether_brick_slab','minecraft:nether_brick_stairs','minecraft:nether_bricks',
                      'minecraft:jungle_planks','minecraft:ladder','minecraft:oak_button',
                      'minecraft:spruce_planks','minecraft:dark_oak_planks','minecraft:cracked_stone_bricks',
                      'minecraft:quartz_stairs','minecraft:quartz_slab'}
        for x in range(a,b+1):
            for z in range(c,d+1):
                for y in range(eave,clear_top+1):
                    n=get(self.view.block((x,y,z)),'Name')
                    assert n in roof_names,('unexpected roof object',label,(x,y,z),n)
                    if n not in AIR:self.b(x,y,z,'air')
                # Symmetric low pitch, sampled at the shared grid vertices.
                lo,hi,t = (a,b+1,x) if along=='z' else (c,d+1,z)
                h0=16*eave+4+rise*min(t-lo,hi-t)
                h1=16*eave+4+rise*min(t+1-lo,hi-t-1)
                vertices=(h0,h0,h1,h1) if along=='z' else (h0,h1,h1,h0)
                for y in range(eave,math.ceil(max(vertices)/16)):
                    ds=tuple(max(0,min(16,h-16*y)) for h in vertices)
                    if min(ds)==16:self.b(x,y,z,material)
                    elif max(ds)>0:self.shape((x,y,z),material,depths=ds)
        self.roofs.append(dict(label=label,box=box,eave=eave,axis=along,rise_sixteenths=rise,material=material))
        self.features['rebuilt_low_pitched_roofs']+=1

    def shells(self):
        # Three-storey brick administration block. Every interior floor, station,
        # staircase, trader and spawn remains at its original coordinate.
        a,b,c,d=-5372,-5333,2714,2735
        original=sum(get(self.view.block((x,y,z)),'Name')=='minecraft:quartz_block'
                     for x in range(a,b+1) for z in range(c,d+1) for y in range(71,82))
        assert original>1300,('administration survey changed / already renovated',original)
        for x in range(a,b+1):
            for z in range(c,d+1):
                if x not in (a,b) and z not in (c,d):continue
                for y in range(71,82):
                    old=get(self.view.block((x,y,z)),'Name')
                    if old=='minecraft:quartz_block' or old.startswith('minecraft:') and old.endswith('_terracotta'):
                        material='stone_bricks' if y==71 else 'gray_terracotta' if y in (74,78) else 'bricks'
                        self.b(x,y,z,material)
        # The formerly blank end walls get two-metre windows at all three floors.
        for x in (a,b):
            for first in (2717,2721,2727,2731):
                for z in (first,first+1):
                    for y in (72,73,76,77,80,81):
                        old=get(self.view.block((x,y,z)),'Name')
                        assert old=='minecraft:quartz_block' or old.startswith('minecraft:') and old.endswith('_terracotta'),('window survey',x,y,z,old)
                        self.b(x,y,z,'glass_pane',north='true',south='true',east='false',west='false',waterlogged='false')
        self.roof_rect('administration / hideout',(-5373,-5332,2713,2736),83,'cyan_terracotta',along='x',clear_top=88)
        # Remove decorative cubes above the front parapet, which were outside the old wall.
        for x in range(a,b+1):
            for y in range(82,86):
                q=x,y,2713
                if get(self.view.block(q),'Name') in {'minecraft:quartz_block','minecraft:iron_bars'}:
                    if q not in self.edits:self.b(*q,'air')
        # Existing masonry barrack gets a shallow metal roof in place of its railing.
        self.roof_rect('barrack / first aid / mess',(-5402,-5382,2688,2717),76,'cyan_terracotta',along='z',clear_top=78)
        # Two connected former service offices: retain the authored interiors.
        for box in [(-5379,-5360,2668,2677),(-5371,-5360,2681,2703)]:
            xa,xb,za,zb=box
            for x in range(xa,xb+1):
                for z in range(za,zb+1):
                    for y in range(72,75):
                        if get(self.view.block((x,y,z)),'Name')=='minecraft:sandstone':
                            self.b(x,y,z,'bricks' if y==72 else 'white_terracotta')
            self.roof_rect('service office '+str(za),(xa-1,xb+1,za-1,zb+1),75,'nether_bricks',along='x' if za==2668 else 'z',clear_top=78)
        # Garages retain their firing stalls, containers, props and fence NPC.
        for xa,xb in [(-5339,-5328),(-5324,-5313)]:
            for x in range(xa,xb+1):
                for z in range(2671,2698):
                    for y in range(71,75):
                        if get(self.view.block((x,y,z)),'Name')=='minecraft:jungle_planks':
                            self.b(x,y,z,'bricks' if y<74 else 'gray_terracotta')
            self.roof_rect('garage '+str(xa),(xa-1,xb+1,2670,2698),75,'cyan_terracotta',along='z',clear_top=78)
        self.features.update(administration_window_pairs=24,retained_functional_buildings=6)

    def canopy(self,box,y=75):
        a,b,c,d=box
        mid=(a+b)//2
        for x,z in ((a,c),(b,c),(a,d),(b,d),(mid,c),(mid,d)):
            for yy in range(71,y):
                assert get(self.current((x,yy,z)),'Name') in AIR|PLANTS,('canopy post conflict',x,yy,z)
                self.post(x,yy,z,'green_terracotta')
        for x in range(a,b+1):
            for z in range(c,d+1):
                assert get(self.current((x,y,z)),'Name') in AIR,('canopy roof conflict',x,y,z)
                self.slab((x,y,z),'cyan_terracotta',2)
        self.features['supported_canopies']+=1

    def yard(self):
        # A small sheltered mess, outside all through-routes and upgrade sites.
        for x,z in [(-5376,2743),(-5372,2743)]:
            self.decor('sfz_zhuozi',(x,71,z),'north')
            self.decor('sfz_dengzi',(x,71,z+2),'north')
            self.decor('sfz_dengzi',(x,71,z-2),'south')
        self.decor('sfz_lajitong',(-5377,71,2747),'north')
        # Generator/fuel service area behind the garages; service side faces south.
        for x in range(-5345,-5335):
            for z in range(2700,2707):
                n=get(self.current((x,71,z)),'Name')
                assert n in AIR|PLANTS|{'minecraft:smooth_stone_slab'},('service apron conflict',x,z,n)
                if n not in AIR:self.b(x,71,z,'air')
                self.b(x,70,z,'smooth_stone')
        self.decor('sfz_fadianji',(-5343,71,2701),'north')
        self.decor('sfz_youtong',(-5343,71,2704),'north')
        self.decor('sfz_dianping',(-5340,71,2704),'north')
        self.decor('sfz_gongjuxiang',(-5338,71,2704),'north')
        # New clutter belongs to meal preparation, fuel service and unpacking.
        groups=[('sfz_laji_3',(-5375,71,2747),'east'),('sfz_laji_5',(-5374,71,2747),'north'),
                ('sfz_laji_3',(-5372,71,2746),'south'),('sfz_laji_5',(-5370,71,2741),'east'),
                ('sfz_laji_3',(-5342,71,2705),'south'),('sfz_laji_5',(-5341,71,2705),'east'),
                ('sfz_laji_3',(-5337,71,2703),'north'),('sfz_laji_5',(-5337,71,2705),'south'),
                ('sfz_laji_3',(-5400,71,2719),'east'),('sfz_laji_5',(-5398,71,2719),'north'),
                ('sfz_laji_3',(-5376,71,2703),'south'),('sfz_laji_5',(-5376,71,2704),'north'),
                ('sfz_laji_3',(-5332,71,2699),'north'),('sfz_laji_5',(-5330,71,2699),'east')]
        for name,q,facing in groups:
            n=get(self.current(q),'Name')
            if n in PLANTS:self.b(*q,'air')
            assert get(self.current((q[0],70,q[2])),'Name') not in AIR,('clutter unsupported',q)
            self.decor(name,q,facing)
        self.features.update(floor_clutter_groups=5,additional_litter_models=len(groups),mess_tables=2,generator_service_group=1)

    def validate(self):
        # Existing building routes, rather than newly invented paths through furniture.
        for x,z in [(x,z) for x in range(-5355,-5349) for z in range(2708,2714)]+[
                (x,z) for x in range(-5355,-5350) for z in range(2719,2733)]+[
                (x,z) for x in range(-5381,-5373) for z in range(2719,2735)]:
            for y in (71,72):
                q=x,y,z
                if get(self.view.block(q),'Name') in AIR:
                    assert get(self.current(q),'Name') in AIR,('newly blocked existing approach',q)
                    self.routes.add(q)
        # All upgrade rooms and their contents are byte-equivalent at cell level.
        sites=[(-5364,-5341,71,81,2718,2734)]
        for a,b,lo,hi,c,d in sites:
            for x in range(a,b+1):
                for z in range(c,d+1):
                    for y in range(lo,hi+1):
                        q=x,y,z
                        assert q not in self.edits,('hideout interior touched',q)
        # NPC standing cells and the original world spawn are kept clear.
        for x,z in [(-5360,2720),(-5331,2694),(-5353,2725)]:
            for y in (71,72):assert (x,y,z) not in self.edits,('NPC/spawn touched',x,y,z)
        # Every wall cell has an uninterrupted 3 m sheet reaching solid ground.
        for panel in self.panels:
            x,z=panel['x'],panel['z']
            for y in range(71,74):
                n=get(self.current((x,y,z)),'Name')
                assert n in {'minecraft:stone_bricks','zcraft_decorations:sovitwallbot',
                             'zcraft_decorations:sovitwalltop','zcraft_decorations:sfz_jinshuqiang'},('wall gap',x,y,z,n)
        # Verify support at each newly placed furniture's actual floor cells.
        for anchor in self.anchors:
            if anchor['id']=='sfz_tiesiwang':continue
            x,y,z=anchor['pos']
            floor=self.current((x,70,z));name=get(floor,'Name')
            assert y==71 and name not in AIR
            if name.endswith('_slab'):
                assert get(get(floor,'Properties',{}),'type') in {'top','double'},('floor too low for furniture',anchor,floor)
            assert not name.startswith('framedblocks:'),('partial floor requires geometric survey',anchor)
        # Installed collision caches prove the sheets cover the full span of
        # every cell. This is a static wall check, not a claim about gameplay.
        for block in ('sovitwallbot','sovitwalltop','sfz_jinshuqiang'):
            for turn in (0,1):
                shapes=self.shapes[f'{block}|{turn}|FULL']['shapes']
                assert set(shapes)=={'0'},('unexpected multi-cell sheet',block,turn)
                boxes=shapes['0'];axis=0 if turn==0 else 2
                intervals=sorted((box[axis],box[axis+3]) for box in boxes
                                 if box[1]<=1e-8 and box[4]>=1-1e-8)
                cursor=0
                for lo,hi in intervals:
                    assert lo<=cursor+1e-7,('gap in sheet collision',block,turn,lo,cursor)
                    cursor=max(cursor,hi)
                assert cursor>=1-1e-7,('short sheet collision',block,turn,cursor)
        self.features['installed_sheet_collision_profiles_verified']=6
        return self

    def build(self):
        self.shells()
        self.perimeter()
        self.yard()
        self.finish()
        return self.validate()

    def check_revision(self):
        receipts=list(BACKUPS.glob('agroprom-safezone-*/report.json'))
        receipt=json.loads(max(receipts,key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))
        assert receipt['applied'] and receipt['world']==str(WORLD)
        for raw,sha in receipt['final_sha256'].items():
            assert digest(Path(raw))==sha,('Working region changed since the last transaction',raw)
        return receipt

    def rematerialize(self,q,material):
        block=self.view.block(q)
        be=self.view.entities.get(q)
        if be:
            assert get(be,'id') in {'framedblocks:framed_tile','framedblocks:framed_collapsible_block'}
            be=copy.deepcopy(be)
            be['camo']=(10,{'type':(8,'framedblocks:block'),'state':(10,state(material))})
            self.put(q,block,be)
        else:self.put(q,state(material))

    def canopy_material(self,box):
        a,b,c,d=box
        for x in range(a,b+1):
            for z in range(c,d+1):self.shape((x,75,z),'cyan_terracotta',depths=(2,)*4)
        mid=(a+b)//2
        for x,z in ((a,c),(b,c),(a,d),(b,d),(mid,c),(mid,d)):
            for y in range(71,75):
                old=get(self.view.block((x,y,z)),'Name')
                assert old in AIR|{'framedblocks:framed_post'},('extra canopy pier conflict',x,y,z,old)
                self.post(x,y,z,'green_terracotta')

    def material_sample(self):
        self.check_revision()
        self.canopy_material((-5345,-5336,2700,2706))
        self.features['galvanized_canopy_material_sample']=1
        return self.finish()

    def refine(self):
        self.check_revision()
        original=json.loads(max(BACKUPS.glob('agroprom-safezone-build-*/report.json'),
                                key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))
        # Reconstruct only the six roofs. A quarter-metre offset puts every
        # crossing of an integer height at a grid edge, preserving one plane.
        for roof in original['roofs']:
            a,b,c,d=roof['box'];eave=roof['eave']
            for x in range(a,b+1):
                for z in range(c,d+1):
                    for y in range(eave,89):
                        n=get(self.view.block((x,y,z)),'Name')
                        assert n in AIR|{'minecraft:gray_terracotta','minecraft:cyan_terracotta','minecraft:nether_bricks',
                                         'framedblocks:framed_collapsible_block'},('unexpected roof revision',x,y,z,n)
                        if n not in AIR:self.b(x,y,z,'air')
                    lo,hi,t=(a,b+1,x) if roof['axis']=='z' else (c,d+1,z)
                    h0=16*eave+4+4*min(t-lo,hi-t)
                    h1=16*eave+4+4*min(t+1-lo,hi-t-1)
                    hs=(h0,h0,h1,h1) if roof['axis']=='z' else (h0,h1,h1,h0)
                    material='nether_bricks' if roof['material']=='nether_bricks' else 'cyan_terracotta'
                    for y in range(eave,math.ceil(max(hs)/16)):
                        ds=tuple(max(0,min(16,h-16*y)) for h in hs)
                        if min(ds)==16:self.b(x,y,z,material)
                        elif max(ds)>0:self.shape((x,y,z),material,depths=ds)
            self.roofs.append({**roof,'offset_sixteenths':4,'material':material})
        self.canopy_material((-5345,-5336,2700,2706))
        self.canopy_material((-5378,-5369,2740,2748))
        # Neutral concrete lintel belts, avoiding the pack's timber-like texture.
        for x in range(-5372,-5332):
            for z in range(2714,2736):
                if x not in (-5372,-5333) and z not in (2714,2735):continue
                for y in (74,78):
                    if get(self.view.block((x,y,z)),'Name')=='minecraft:light_gray_terracotta':
                        self.b(x,y,z,'gray_terracotta')
        self.features.update(continuous_roof_planes_refined=6,galvanized_roofs=4,rust_sheet_roofs=2,painted_steel_canopies=2)
        return self.finish()

    def secure(self):
        self.check_revision()
        allowed={'minecraft:oak_planks','minecraft:oak_fence','minecraft:oak_slab','minecraft:ladder'}
        # These two small timber lookout platforms were inside the old corner
        # bounds. One directly adjoins the eastern fence and provides a climb.
        for box in [(-5390,-5386,2676,2681),(-5316,-5312,2729,2734)]:
            a,b,c,d=box
            for x in range(a,b+1):
                for z in range(c,d+1):
                    for y in range(71,80):
                        if get(self.view.block((x,y,z)),'Name') in allowed:self.b(x,y,z,'air')
        assert len(self.edits)>70, 'Expected the two surveyed remaining timber platforms'
        self.features['additional_timber_lookouts_removed']=2
        for y in range(74,83):
            q=-5342,y,2734
            assert q not in self.edits and get(self.view.block(q),'Name')=='minecraft:ladder',('preserve hideout ladder',q)
        latest=json.loads(max(BACKUPS.glob('agroprom-safezone-refine-*/report.json'),
                              key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))
        self.roofs=latest['roofs']
        return self.finish()

    def feedback(self):
        self.check_revision()
        # Remove only the two identified canopy shells. Furniture and service
        # equipment remain, as requested; no ground or proxy cells are removed.
        for a,b,c,d in [(-5378,-5369,2740,2748),(-5345,-5336,2700,2706)]:
            for x in range(a,b+1):
                for z in range(c,d+1):
                    q=x,75,z
                    assert get(self.view.block(q),'Name')=='framedblocks:framed_collapsible_block',('canopy survey changed',q)
                    assert get(get(get(self.view.entities[q],'camo'),'state'),'Name')=='minecraft:cyan_terracotta'
                    self.b(*q,'air')
            mid=(a+b)//2
            for x,z in ((a,c),(b,c),(a,d),(b,d),(mid,c),(mid,d)):
                for y in range(71,75):
                    q=x,y,z
                    assert get(self.view.block(q),'Name')=='framedblocks:framed_post',('canopy support survey changed',q)
                    self.b(*q,'air')
        # Exterior stair on the south wall of the barrack, now meeting its roof.
        stair_names={'minecraft:quartz_stairs','minecraft:quartz_slab','minecraft:nether_brick_fence'}
        stairs=[]
        for x in range(-5396,-5390):
            for z in (2717,2718):
                for y in range(71,78):
                    q=x,y,z
                    if get(self.view.block(q),'Name') in stair_names:
                        self.b(*q,'air');stairs.append(q)
        assert len(stairs)==15,('exterior stair footprint changed',stairs)
        windows=[]
        for x in range(-5372,-5332):
            for z in range(2714,2736):
                for y in range(71,82):
                    q=x,y,z;s=self.view.block(q)
                    if get(s,'Name')=='minecraft:gray_stained_glass_pane':
                        replacement=copy.deepcopy(s);replacement['Name']=(8,'minecraft:glass_pane')
                        self.put(q,replacement);windows.append(q)
        assert len(windows)==96,('window replacement survey changed',len(windows))
        self.features.update(canopies_removed=2,exterior_stair_cells_removed=len(stairs),windows_unified=len(windows))
        self.roofs=json.loads(max(BACKUPS.glob('agroprom-safezone-refine-*/report.json'),
                                  key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))['roofs']
        return self.finish()

    def clear_yards(self):
        self.check_revision()
        previous=max(BACKUPS.glob('agroprom-safezone-build-*/report.json'),key=lambda p:p.stat().st_mtime)
        record=json.loads(previous.read_text(encoding='utf8'))
        boxes=[(-5378,-5369,2740,2748),(-5345,-5336,2700,2706)]
        owned=set();anchors=[]
        for anchor in record['decor']:
            x,y,z=anchor['pos']
            if y!=71 or not any(a<=x<=b and c<=z<=d for a,b,c,d in boxes):continue
            origin=tuple(anchor['pos']);anchors.append(origin)
            for raw in anchor['collision_cells']:
                q=tuple(raw);s=self.view.block(q);be=self.view.entities.get(q)
                name='zcraft_decorations:'+anchor['id'] if q==origin else 'zcraft_decorations:collision_proxy'
                assert get(s,'Name')==name,('Owned yard prop changed',q,s)
                assert not be or not get(be,'Items'),('Yard container has contents',q)
                # This explicit ownership list authorizes removal; the general
                # put() guard continues to protect all unrelated ZCraft objects.
                self.edits[q]=state('air');self.bes.pop(q,None);owned.add(q)
        assert len(anchors)==19,('Expected the two complete authored yard groups',len(anchors))
        # Restore only the generator apron cells changed by its construction,
        # using the exact before states rather than repainting the surrounding yard.
        restored=0
        from nbtlib import write_nbt
        shell_removal=max(BACKUPS.glob('agroprom-safezone-feedback-*/block-journal.json.gz'),key=lambda p:p.stat().st_mtime)
        removed_shell={tuple(r['pos']):r for r in json.loads(gzip.decompress(shell_removal.read_bytes()))}
        for row in json.loads(gzip.decompress((previous.parent/'block-journal.json.gz').read_bytes())):
            q=tuple(row['pos']);x,y,z=q
            if not (-5345<=x<=-5336 and 2700<=z<=2706 and y in (70,71)):continue
            after=read_nbt(write_nbt('',row['after']))[1]
            if q not in owned and self.view.block(q)!=after:
                removed=removed_shell.get(q)
                assert removed and get(read_nbt(write_nbt('',removed['before']))[1],'Name')=='framedblocks:framed_post'
                assert self.view.block(q)==read_nbt(write_nbt('',removed['after']))[1],('Apron source changed',q)
            assert row['before_entity'] is None
            self.edits[q]=read_nbt(write_nbt('',row['before']))[1];self.bes.pop(q,None);restored+=1
        self.features.update(complete_yard_groups_removed=2,owned_props_removed=len(anchors),
                             prop_and_proxy_cells_removed=len(owned),original_apron_cells_restored=restored)
        self.roofs=json.loads(max(BACKUPS.glob('agroprom-safezone-refine-*/report.json'),
                                  key=lambda p:p.stat().st_mtime).read_text(encoding='utf8'))['roofs']
        return self.finish()

    def finish(self):
        self.edits = {q:b for q,b in self.edits.items()
                      if b != self.view.block(q) or self.bes.get(q) != self.view.entities.get(q)}
        self.bes = {q:b for q,b in self.bes.items() if q in self.edits}
        return self


# Only this deliberately installed sample may be replaced during the full pass.
SAMPLE_CELLS = {(x,y,2768) for x in range(-5391,-5378) for y in range(71,76)}


def run(mode, apply=False):
    with locked(WORLD):
        before = manifest(WORLD)
        template = manifest(INSTANCE / 'projecty/projecty-world')
        view = WorldView(WORLD)
        plan = getattr(Safezone(view), mode)()
        assert plan.edits, 'Nothing to apply'
        for root in view.roots.values():
            assert read_nbt(write_nbt('',root))[1] == root, 'NBT round-trip failed'
        BACKUPS.mkdir(parents=True,exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='agroprom-safezone-stage-',dir=BACKUPS) as folder:
            stage = Path(folder)
            paths,chunks = stage_plan(plan,stage)
            halo = add_light_halo(plan,stage,paths,chunks)
            summary = dict(world=str(WORLD),mode=mode,cells=len(plan.edits),block_entities=len(plan.bes),
                           geometry_chunks=len(chunks),light_only_chunks=len(halo),features=dict(plan.features),
                           fence_cells=len(plan.panels),reserved_route_cells=len(plan.routes),roofs=plan.roofs,
                           applied=False,game_tested=False,template_updated=False)
            assert manifest(WORLD)==before, 'World changed while preparing'
            print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
            if not apply:
                return summary
            backup = BACKUPS / ('agroprom-safezone-'+mode+'-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup/'region').mkdir(parents=True)
            originals = {raw:hashlib.sha256(view.regions[Path(raw)]).hexdigest() for raw in paths}
            final = {raw:digest(stage/Path(raw).name) for raw in paths}
            for raw in sorted(paths):
                assert digest(Path(raw))==originals[raw], ('Source changed',raw)
                shutil.copy2(raw,backup/'region'/Path(raw).name)
                assert digest(backup/'region'/Path(raw).name)==originals[raw]
            journal = [dict(pos=q,before=view.block(q),after=b,before_entity=view.entities.get(q),after_entity=plan.bes.get(q))
                       for q,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            (backup/'world-before-sha256.json').write_text(json.dumps(before,indent=2),encoding='utf8')
            (backup/'template-before-sha256.json').write_text(json.dumps(template,indent=2),encoding='utf8')
            summary.update(backup=str(backup),original_sha256=originals,final_sha256=final,decor=plan.anchors)
            report = backup/'report.json'
            report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            replaced = []
            try:
                assert manifest(WORLD)==before and manifest(INSTANCE/'projecty/projecty-world')==template
                for raw in sorted(paths):
                    atomic_copy(stage/Path(raw).name,Path(raw))
                    replaced.append(raw)
                live = WorldView(WORLD)
                for q,b in plan.edits.items():
                    assert live.block(q)==b, ('Live block mismatch',q)
                    assert live.entities.get(q)==plan.bes.get(q), ('Live BE mismatch',q)
                expected = dict(before)
                expected.update({Path(raw).relative_to(WORLD).as_posix():sha for raw,sha in final.items()})
                assert manifest(WORLD)==expected, 'Unexpected world file changed'
                assert manifest(INSTANCE/'projecty/projecty-world')==template, 'Template changed'
                summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-len(paths))
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):
                    atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before, 'Rollback failed'
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='decor'}),flush=True)
            return summary


def render(backup,whole_map=False):
    assert backup.is_dir(),('Expected an existing transaction backup',backup)
    active=subprocess.run(['powershell','-NoProfile','-Command',
        "Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^javaw?\\.exe$' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],capture_output=True,text=True,check=True)
    assert not active.stdout.strip(), 'Stop BlueMap before a separate CLI render'
    cfg=LOCAL/'config/maps/smooth-agroprom.conf'
    original=cfg.read_bytes()
    settings=json.loads(original.decode('utf-8-sig'))
    assert Path(settings['world']).resolve()==WORLD.resolve()
    distribution=json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    settings['ignore-missing-light-data']=True
    # Include the lighting halo and enough intact forest for the visual review.
    # Align to complete 32 m tiles (BlueMap translate = 2) instead of clipping
    # geometry at a narrow crop immediately outside the perimeter.
    if not whole_map:
        settings['render-mask']=[{'type':'box','min-x':-5470,'max-x':-5247,'min-z':2594,'max-z':2817}]
    try:
        cfg.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
        result=subprocess.run([str(LOCAL/'java'/distribution['java']['directory']/'bin/java.exe'),
            '-Xmx4G','-jar',str(LOCAL/distribution['bluemap']['file']),'-c','config','-v','1.20.1',
            '-n',str(INSTANCE/'mods'),'-m','smooth_agroprom','-r','-f'],
            cwd=LOCAL,capture_output=True,text=True,encoding='utf8',errors='replace')
        output=(result.stdout+'\n'+result.stderr).splitlines()
        errors=[s for s in output if 'ERROR' in s or 'Exception' in s]
        receipt=dict(exit_code=result.returncode,error_lines=errors,output_tail=output[-14:],whole_map=whole_map,
                     approximate_lighting=True,game_tested=False)
        (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
        assert result.returncode==0 and not errors,receipt
    finally:
        cfg.write_bytes(original)
        assert cfg.read_bytes()==original
    print('RENDER_VERIFIED',json.dumps(receipt),flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode',choices=['sample','build','material_sample','refine','secure','feedback','clear_yards'],default='build')
    parser.add_argument('--apply',action='store_true')
    parser.add_argument('--render',type=Path)
    parser.add_argument('--whole-map',action='store_true')
    args=parser.parse_args()
    if args.render:
        render(args.render,args.whole_map)
    else:
        run(args.mode,args.apply)
