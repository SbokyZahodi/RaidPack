"""Rebuild the small southern Svalka compound as an electrical salvage yard.

Dry-run is the default. A sample bay can be published before the complete plan.
The transaction always reads current MCA files under the world session lock,
stages and verifies every changed cell, preserves inventory NBT through explicit
relocations, backs up originals, and checks the protected template unchanged.
Minecraft and BlueMap are never started or stopped by this script.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import math
import tempfile
import tomllib
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state
from dress_nii_offices import OfficePlan, intersects
from upgrade_svalka_west import West
from smooth_terrain import framed_be
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy
from raid_infill import bump_stamps

ROOT = Path(__file__).resolve().parents[3]
WORLD = INSTANCE / 'saves/projecty-world'
TEMPLATE = INSTANCE / 'projecty/projecty-world'
BACKUPS = ROOT / '_dev/backups'
BOUNDS = (-3866, -3818, 68, 86, 2618, 2665)
SITE = (-3864, -3821, 2620, 2663)
SAMPLE = (-3862, -3852, 71, 84, 2623, 2634)
FACES = dict(down=0, up=1, north=2, south=3, west=4, east=5)
PREFIX = 'svalka-electrical-yard-'


def within(q, box=BOUNDS):
    a,b,c,d,e,f=box
    return a<=q[0]<=b and c<=q[1]<=d and e<=q[2]<=f


class ElectricalYard(West):
    def __init__(self, view):
        OfficePlan.__init__(self, view)
        self.group = ''
        self.bounds = [BOUNDS]
        self.support_cards = []
        self.features = Counter()
        self.roofs = []
        self.containers = []
        self.relocations = []
        self.inventory_sources = {}
        for x,z in itertools.product(range(-3872,-3807,16),range(2608,2689,16)):
            view.root(x,z)
        for q,be in list(view.entities.items()):
            if within(q) and get(be,'id') in ('minecraft:chest','minecraft:dispenser'):
                self.inventory_sources[q]=(copy.deepcopy(view.block(q)),copy.deepcopy(be))
        cfg=tomllib.loads((INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8-sig'))
        self.allowed_loot={n if ':' in n else 'zcraft_decorations:'+n for n in cfg['decorCrateBlocks']}

    def put(self,q,b,entity=None):
        assert within(q), ('outside electrical compound',q)
        old=get(self.view.block(q),'Name')
        assert not old.endswith(('_log','_wood','_leaves')),('retain surrounding trees',q,old)
        be=self.view.entities.get(q)
        assert not be or get(be,'id').startswith(('framedblocks:','zcraft_decorations:')) or get(be,'id')=='minecraft:bed' or q in self.inventory_sources,('unexpected original BE',q)
        self.edits.pop(q,None);self.bes.pop(q,None)
        if self.view.block(q)==b and be==entity:return
        self.edits[q]=copy.deepcopy(b)
        if entity is not None:self.bes[q]=copy.deepcopy(entity)

    def b(self,x,y,z,n,**p):self.put((x,y,z),state(n,**p))

    def fill(self,box,n,**p):
        a,b,c,d,e,f=box
        for x,y,z in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
            self.b(x,y,z,n,**p)

    def shape(self,q,material,face='up',depths=(4,)*4):
        assert 0<=min(depths)<=max(depths)<=16 and max(depths)>0
        be=framed_be(*q,'minecraft:'+material)
        be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,FACES[face]),
                  offsets=(3,sum((16-n)<<(5*i) for i,n in enumerate(depths))))
        self.put(q,state('framedblocks:framed_collapsible_block',face=face,solid='true',
                         waterlogged='false',rot_split_line='false'),be)

    def post(self,x,y,z,axis='y'):
        be=framed_be(x,y,z,'minecraft:gray_terracotta')
        self.put((x,y,z),state('framedblocks:framed_post',axis=axis,solid='true',waterlogged='false'),be)

    def shell(self,label,box,eave,material='bricks'):
        a,b,c,d=box
        self.fill((a,b,72,73,c,d),'smooth_stone')
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            if x not in (a,b) and z not in (c,d):continue
            for y in range(74,eave):
                self.b(x,y,z,'gray_terracotta' if y==74 else material)
        self.features[label]+=1

    def door(self,x,z,axis='x',width=2,height=3):
        for t in range(width):
            xx,zz=(x+t,z) if axis=='x' else (x,z+t)
            for yy in range(74,74+height):self.b(xx,yy,zz,'air')

    def window(self,x,y,z,axis='x',width=3):
        for t in range(width):
            xx,zz=(x+t,z) if axis=='x' else (x,z+t)
            self.shape((xx,y-1,zz),'gray_terracotta',depths=(3,)*4)
            for yy in (y,y+1):
                self.b(xx,yy,zz,'glass_pane',north=str(axis=='z').lower(),south=str(axis=='z').lower(),
                       east=str(axis=='x').lower(),west=str(axis=='x').lower(),waterlogged='false')

    def flat_roof(self,label,box,eave,material='gray_terracotta',holes=(),lights=()):
        """A constant 3/16 sheet, with flush rooflights instead of solid wedges."""
        a,b,c,d=box
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            if any(h[0]<=x<=h[1] and h[2]<=z<=h[3] for h in holes):continue
            light=any(h[0]<=x<=h[1] and h[2]<=z<=h[3] for h in lights)
            self.shape((x,eave,z),'gray_stained_glass' if light else material,depths=(3,)*4)
        self.roofs.append(dict(label=label,box=box,eave=eave,thickness=3/16,holes=holes,flush_rooflights=lights))

    def full_support(self,p):
        b=self.current(p)
        if get(b,'Name')=='framedblocks:framed_collapsible_block':
            be=self.bes.get(p) if p in self.edits else self.view.entities.get(p)
            if not be or get(be,'face')!=0 or get(get(b,'Properties',{}),'face')!='down':return False
            depths=[16-((get(be,'offsets')>>(5*i))&31) for i in range(4)]
            # A constant downward plate has a complete, horizontal upper face
            # exactly at p.y+1. Test that actual supporting plane, not a name.
            return 0<min(depths)==max(depths)<=16
        return West.full_support(self,p)

    def prop(self,n,p,facing='south',**kwargs):self.decor(n,p,facing,**kwargs)

    def loot(self,n,p,facing='south',role='spare components'):
        assert 'zcraft_decorations:'+n in self.allowed_loot,('inactive loot prop',n)
        self.prop(n,p,facing)
        self.containers.append(dict(id=n,pos=p,facing=facing,role=role,group=self.group))

    def relocate(self,old,new):
        assert old in self.inventory_sources,('inventory donor missing',old)
        b,be=copy.deepcopy(self.inventory_sources[old])
        assert get(self.current(new),'Name') in AIR,('inventory destination blocked',new)
        # Demolition already removed the donor; do not erase new architecture at its old position.
        for k,n in zip(('x','y','z'),new):be[k]=(3,n)
        self.put(new,b,be)
        self.relocations.append(dict(before=old,after=new,state=b,entity_before=self.inventory_sources[old][1],entity_after=be))

    def demolition(self):
        # Existing architecture and low perimeter are entirely replaced; trees are outside.
        self.fill((-3864,-3821,74,85,2620,2663),'air')
        for x,z in itertools.product(range(-3864,-3820),range(2620,2664)):
            # A deliberately graded industrial site; green margins remain around paved routes.
            for y in (71,72):
                if get(self.current((x,y,z)),'Name') in AIR:self.b(x,y,z,'dirt')
            self.b(x,73,z,'grass_block',snowy='false')
        # Remove any previous architecture/inventory/props below the new finished surface.
        for q in self.inventory_sources:
            if q[1]<=73:self.b(*q,'smooth_stone')

    def architecture(self):
        self.shell('rewinding and salvage hall',(-3861,-3846,2624,2645),79)
        self.door(-3846,2632,'z',4,4)
        self.door(-3858,2645,'x',2)
        self.door(-3861,2638,'z',2)
        for z in (2629,2636,2641):self.window(-3861,76,z,'z',2)
        self.window(-3856,76,2645,'x',4)
        self.window(-3846,76,2626,'z',3)
        self.flat_roof('repair hall',(-3862,-3845,2623,2646),79,
                       holes=[(-3850,-3848,2640,2643)],
                       lights=[(-3857,-3855,2631,2633),(-3857,-3855,2638,2640)])
        # Shallow transverse beams touch the underside of the roof. Centred
        # framed_post beams would leave a 6/16 gap below a sheet at integer Y.
        for z in (2635,2643):
            for x in range(-3860,-3846):self.shape((x,78,z),'gray_terracotta',face='down',depths=(4,)*4)
        for x,z in ((-3860,2625),(-3847,2625),(-3860,2644),(-3847,2644)):
            for y in range(74,79):self.post(x,y,z)

        self.shell('instrument room and dry store',(-3840,-3825,2624,2636),78,'light_gray_concrete')
        self.door(-3834,2636,'x',2)
        self.door(-3825,2630,'z',2)
        self.window(-3838,75,2624,'x',4)
        self.window(-3825,75,2626,'z',2)
        # Single shallow roof with a staggered failed corner, rather than a box-like cube.
        for x,z in itertools.product(range(-3841,-3823),range(2623,2638)):
            if x>=-3826 and z<=2625:continue
            self.shape((x,78,z),'gray_terracotta',depths=(5,5,3,3))
        self.fill((-3840,-3825,77,77,2624,2624),'gray_terracotta')
        self.fill((-3840,-3840,77,77,2625,2636),'gray_terracotta')
        # A secure smaller parts store opens off the instrument room, away from receiving.
        self.fill((-3832,-3832,74,77,2625,2635),'light_gray_concrete')
        self.door(-3832,2631,'z',2)
        self.features['small parts store with original inventories']+=1

        # Small late timber sleeping platform, reached by a supported stair at the north end.
        # The old full-block deck looked like a metre-deep timber beam at eye
        # level. A 4/16 deck retains the exact Y77 upper surface for the bed.
        for x,z in itertools.product(range(-3860,-3850),range(2625,2630)):
            self.shape((x,76,z),'spruce_planks',face='down',depths=(4,)*4)
        for x,z in ((-3860,2629),(-3855,2629),(-3851,2629)):
            for y in range(74,76):self.post(x,y,z)
            # The narrow steel post supports a cap that reaches the adjacent
            # deck edges. A centred post alone cannot contact a top-quarter slab.
            self.b(x,76,z,'iron_bars',north='true',south='false',
                   east=str(x!=-3851).lower(),west=str(x!=-3860).lower(),waterlogged='false')
        for x in range(-3858,-3850):
            self.b(x,77,2629,'iron_bars',north='false',south='false',
                   east='true',west='true',waterlogged='false')
        for step in range(3):
            zz=2632-step
            for xx in (-3860,-3859):
                self.fill((xx,xx,74,74+step,zz,zz),'gray_terracotta')
                self.b(xx,74+step,zz,'stone_brick_stairs',facing='north',half='bottom',shape='straight',waterlogged='false')
                for yy in range(75+step,78):self.b(xx,yy,zz,'air')
        self.features['sleeping mezzanine reached by stairs']+=1

        # South-west open receiving shed: weathered corrugated sheet roof on narrow steel posts.
        self.fill((-3860,-3848,72,73,2650,2660),'smooth_stone')
        for x,z in ((-3860,2650),(-3848,2650),(-3860,2660),(-3848,2660)):
            for y in range(74,78):self.post(x,y,z)
        for z in (2650,2660):
            for x in range(-3860,-3847):
                self.b(x,77,z,'iron_bars',north='false',south='false',east=str(x<-3848).lower(),west=str(x>-3860).lower(),waterlogged='false')
        for x,z in itertools.product(range(-3861,-3846),range(2649,2662)):
            self.b(x,78,z,'zcraft_decorations:sfz_jinshuwuding',facing='south')
        for x in range(-3860,-3847):
            for y in (74,75):self.b(x,y,2660,'zcraft_decorations:sfz_jinshuqiang',facing='south')
        self.features['covered cable and scrap receiving shed']+=1

    def yard(self):
        # A clear loop joins the gate, receiving shed and workshop entrances.
        paths=[(-3845,-3821,2639,2645),(-3845,-3838,2634,2658),(-3863,-3862,2635,2646),
               (-3861,-3840,2646,2649),(-3847,-3842,2621,2639),(-3835,-3832,2637,2640),
               (-3846,-3843,2658,2663),(-3824,-3822,2630,2659)]
        for a,b,c,d in paths:
            for x,z in itertools.product(range(a,b+1),range(c,d+1)):
                self.b(x,73,z,'gravel' if (x*5+z)%13<3 else 'smooth_stone')
        # Rectangular cable gallery: three metres wide, two entrances and a footbridge.
        self.fill((-3837,-3831,69,73,2647,2658),'smooth_stone')
        self.fill((-3836,-3832,70,73,2647,2658),'air')
        self.fill((-3836,-3832,69,69,2647,2658),'bricks')
        # Three wide stairs descend from opposite short ends to the cable inspection floor.
        for z,height in [(2647,73),(2648,72),(2649,71),(2650,70),(2655,70),(2656,71),(2657,72),(2658,73)]:
            for x in range(-3835,-3832):
                self.fill((x,x,70,height,z,z),'smooth_stone')
                self.b(x,height,z,'stone_brick_stairs',facing='north' if z>=2655 else 'south',half='bottom',shape='straight',waterlogged='false')
        # The walking surface meets the yard at Y74. An upward 3/16 sheet at
        # Y73 would sink the bridge 13/16 below both approaches. The shallow
        # slab is embedded in the full-height side walls at its two ends.
        for x in range(-3836,-3831):
            self.shape((x,73,2653),'gray_terracotta',face='down',depths=(6,)*4)
        # Waist rails stop at the stairs. Recessed supports carry the bridge.
        for z in (2651,2652,2654):
            for x in (-3837,-3831):
                self.b(x,74,z,'iron_bars',north='true',south='true',east='false',west='false',waterlogged='false')
        for x in (-3837,-3831):
            self.b(x,74,2653,'iron_bars',north='true',south='true',east='false',west='false',waterlogged='false')
        self.features['walkable cable gallery with two stairs and cross bridge']+=1

        # A two-metre precast perimeter, replacing the old block-thick wall and cobweb rail.
        for x,z in itertools.product(range(-3864,-3820),range(2620,2664)):
            if x not in (-3864,-3821) and z not in (2620,2663):continue
            if x==-3821 and 2639<=z<=2645:continue
            if z==2663 and -3846<=x<=-3843:continue
            if x==-3864 and 2637<=z<=2640:continue
            facing='south' if z in (2620,2663) else 'east'
            for y in (74,75):
                if x in (-3864,-3821) and z in (2620,2663):
                    # A centred 4/16 post would leave 6/16 gaps to neighbouring
                    # wall panels. The two connected angle-frame arms reach the
                    # cell boundaries and physically meet both panel ends.
                    self.b(x,y,z,'iron_bars',north=str(z==2663).lower(),
                           south=str(z==2620).lower(),east=str(x==-3864).lower(),
                           west=str(x==-3821).lower(),waterlogged='false')
                else:self.b(x,y,z,'zcraft_decorations:'+('sovitwalltop' if y==75 else 'sovitwallbot'),facing=facing)
        # Worn exits meet existing ground; no tree or road outside the footprint is replaced.
        for x,z in itertools.product(range(-3820,-3817),range(2639,2646)):
            for y in range(74,77):self.b(x,y,z,'air')
            self.b(x,73,z,'gravel')
        for x,z in itertools.product(range(-3846,-3842),range(2664,2666)):
            self.b(x,74,z,'gravel')
            self.b(x,75,z,'air');self.b(x,76,z,'air')
        self.features['main gate, western break and southern escape']+=1

    def furnish(self):
        self.group='rewinding hall: south wall repair benches, north machinery strip'
        self.prop('gong_zuo_tai_1',(-3856,74,2643),'north')
        self.loot('wu_zi_xiang_3',(-3852,74,2643),'north','workbench tool drawers')
        self.prop('dian_xiang_8',(-3856,74,2633),'south')
        self.prop('dian_xiang_6',(-3856,74,2637),'south')
        self.prop('dian_xiang_9',(-3848,74,2626),'west')
        self.loot('sfz_gongjuxiang',(-3848,74,2630),'west','portable test tools')
        self.prop('sfz_gangguandui',(-3859,74,2641),'east')
        self.prop('sfz_laji_4',(-3858,74,2643))
        self.prop('sfz_dishangsanluodemuban',(-3852,74,2637))
        self.prop('sfz_laji_3',(-3848,74,2640))
        self.prop('sfz_laji_5',(-3858,74,2630))
        self.prop('sfz_dianping',(-3850,74,2638),'west')

        self.group='instrument room: recovered apparatus and clean parts desk'
        self.prop('gong_zuo_tai_2',(-3837,74,2627),'south')
        self.prop('guang_bo_3',(-3837,74,2632),'east')
        self.prop('sfz_laji_4',(-3838,74,2634))
        self.prop('sfz_dishangsanluodemuban',(-3834,74,2627))
        self.group='dry store: few closed parts cases with reach from the doorway'
        self.prop('sfz_tiejiazi',(-3827,74,2633),'north')
        self.loot('sfz_peijianxiang',(-3827,74,2626),'south','small recovered components')
        self.loot('sfz_cangkuxiangzi',(-3829,74,2634),'north','electrical spare stock')
        self.prop('sfz_laji_3',(-3830,74,2625))

        self.group='covered receiving: metal and cable stock, distinct from repair desks'
        self.prop('shi_ti_jia_7',(-3857,74,2657),'north')
        self.prop('tie_ban',(-3852,74,2654),'south')
        self.prop('sfz_gangjingdui',(-3858,74,2652),'east')
        self.loot('sfz_mutouxiangzi',(-3849,74,2658),'north','received donor parts')
        self.prop('sfz_dishangsanluodemuban',(-3855,74,2650))
        self.prop('sfz_laji_5',(-3849,74,2652))
        self.prop('sfz_laji_3',(-3854,74,2658))

        self.group='yard receiving: rejected devices and accumulators'
        self.prop('dian_xiang_5',(-3827,74,2648),'west')
        self.prop('dian_xiang_8',(-3825,74,2654),'west')
        self.prop('sfz_dianping',(-3828,74,2651),'west')
        self.prop('sfz_dianping',(-3826,74,2659),'west')
        self.prop('sfz_gangguandui',(-3839,74,2660),'south')
        self.prop('sfz_laji_4',(-3826,74,2646))
        self.prop('sfz_laji_5',(-3830,74,2660))
        self.group='gallery: discarded packaging at the inspection recess'
        self.loot('sfz_gongjuxiang',(-3836,70,2651),'east','cable inspection tools')
        self.prop('sfz_laji_4',(-3832,70,2654))

        # Each old block inventory is moved with its complete unchanged item payload.
        self.group='late sleeping platform: recovered wooden cot, personal bag and packing traces'
        moves={(-3842,79,2633):(-3830,74,2628),(-3841,79,2633):(-3829,74,2628),
               (-3838,74,2628):(-3839,74,2625)}
        assert set(moves)==set(self.inventory_sources),('unexpected inventory census',set(self.inventory_sources))
        for old,new in moves.items():self.relocate(old,new)
        self.prop('sfz_mubanchuang_2',(-3857,77,2626),'south')
        self.prop('sfz_dengshanbao',(-3853,77,2626),'south')
        self.prop('sfz_laji_3',(-3852,77,2628))
        self.features['functional decor search containers']=len(self.containers)

    def validate(self):
        for a in self.anchors:
            p=tuple(a['pos'])
            assert get(self.current(p),'Name')=='zcraft_decorations:'+a['id']
            for q in a['collision_cells']:
                if q!=p:assert get(self.current(tuple(q)),'Name')=='zcraft_decorations:collision_proxy',(a['id'],p,q,self.current(tuple(q)))
        for row in self.relocations:
            before=row['entity_before'];after=row['entity_after']
            assert {k:v for k,v in before.items() if k not in ('x','y','z')}=={k:v for k,v in after.items() if k not in ('x','y','z')}
            assert self.bes[tuple(row['after'])]==after
        # Standing envelope 0.6 x 1.8 m, conservative full-cell architecture and actual prop boxes.
        def stand(p):
            x,y,z=p
            if not(-3863<=x<=-3821 and 2621<=z<=2662 and 70<=y<=78):return False
            if any(get(self.current((x,yy,z)),'Name') not in AIR for yy in (y,y+1)):return False
            floor=get(self.current((x,y-1,z)),'Name')
            if floor in AIR:return False
            body=(x+.2,y,z+.2,x+.8,y+1.8,z+.8)
            return not any(intersects(body,b) for b,_,_ in self.boxes)
        start=(-3821,74,2642);seen={start};todo=deque([start]);assert stand(start)
        while todo:
            x,y,z=todo.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                for dy in (0,1,-1):
                    q=x+dx,y+dy,z+dz
                    if q in seen or not stand(q):continue
                    # Prevent the conservative graph from jumping through the underside of an overhang.
                    if dy==1 and get(self.current((x,y+2,z)),'Name') not in AIR:continue
                    seen.add(q);todo.append(q)
        targets={'workshop interior':(-3854,74,2639),'workshop west escape':(-3862,74,2638),
                 'instrument room':(-3835,74,2630),'dry store':(-3830,74,2631),
                 'receiving shed':(-3854,74,2655),'gallery floor':(-3834,70,2652),
                 'south exit':(-3844,74,2662),'sleeping platform':(-3854,77,2627)}
        for label,q in targets.items():assert q in seen,('unreachable survey route',label,q)
        self.validation=dict(envelope=[.6,1.8],reachable_stand_cells=len(seen),targets=targets,
                             note='Static conservative graph; game collision, stair movement and interactions require user testing')
        self.edits={q:b for q,b in self.edits.items() if b!=self.view.block(q) or self.bes.get(q)!=self.view.entities.get(q)}

    def refine(self):
        # The preserved red vanilla bed conflicts with the requested realistic style.
        # Its complete former block/BE data remains in this revision's journal.
        for q in ((-3857,77,2626),(-3856,77,2626)):
            assert get(self.view.block(q),'Name').endswith('_bed'),('expected old bed',q)
            assert get(self.view.entities.get(q,{}),'id')=='minecraft:bed',('expected bed entity',q)
            self.b(*q,'air')
        self.group='late sleeping platform: recovered wooden cot'
        self.prop('sfz_mubanchuang_2',(-3857,77,2626),'south')
        # A full-height narrow lattice girder connects both the columns below
        # and the 0.09m corrugated sheets above, with no centred-post gap.
        for z in (2650,2660):
            for x in range(-3860,-3847):
                self.b(x,77,z,'iron_bars',north='false',south='false',east=str(x<-3848).lower(),west=str(x>-3860).lower(),waterlogged='false')
        self.features['realistic low cot replacing vanilla bed']+=1
        self.features['receiving canopy joints connected']+=1
        self.validate()
        return self

    def build(self):
        self.demolition();self.architecture();self.yard();self.furnish();self.validate()
        return self


def run(phase='build',apply=False):
    with locked(WORLD):
        assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
        assert phase=='refine' or not any(json.loads(p.read_text(encoding='utf8')).get('applied') for p in BACKUPS.glob(PREFIX+'build-*/report.json')), 'Already rebuilt; use a selective journal revision'
        before=manifest(WORLD);template=manifest(TEMPLATE)
        v=WorldView(WORLD);p=ElectricalYard(v)
        try:
            if phase=='refine':
                p.refine()
                base=json.loads(sorted(BACKUPS.glob(PREFIX+'build-*/report.json'))[-1].read_text(encoding='utf8'))
                p.anchors=copy.deepcopy(base['props'])+p.anchors
                p.containers=copy.deepcopy(base['containers'])
                p.roofs=copy.deepcopy(base['roofs']);p.features.update(base['features'])
            else:p.build()
            if phase=='sample':
                # The sample never clones inventories whose original donors lie outside it.
                for row in p.relocations:
                    q=tuple(row['after'])
                    if within(q,SAMPLE):p.edits[q]=state('air');p.bes.pop(q,None)
                for a in p.anchors:
                    if not all(within(tuple(q),SAMPLE) for q in a['collision_cells']):
                        for cell in a['collision_cells']:
                            q=tuple(cell)
                            if within(q,SAMPLE):p.edits[q]=state('air');p.bes.pop(q,None)
                p.edits={q:b for q,b in p.edits.items() if within(q,SAMPLE)}
                p.bes={q:b for q,b in p.bes.items() if q in p.edits}
                p.anchors=[a for a in p.anchors if all(within(tuple(q),SAMPLE) for q in a['collision_cells'])]
            for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root,'NBT round trip'
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix=PREFIX+'stage-',dir=BACKUPS) as tmp:
                stage=Path(tmp);paths,chunks=stage_plan(p,stage,compact_palette=True)
                halo=add_light_halo(p,stage,paths,chunks)
                for raw in paths:
                    rx,rz=map(int,Path(raw).name.split('.')[1:3])
                    affected={k for k in set(chunks)|set(halo) if k[0]//32==rx and k[1]//32==rz}
                    bump_stamps(stage/Path(raw).name,affected)
                summary=dict(world=str(WORLD),phase=phase,bounds=BOUNDS,cells=len(p.edits),geometry_chunks=len(chunks),
                             light_only_chunks=len(halo),props=p.anchors,containers=p.containers,
                             relocations=p.relocations,features=dict(p.features),roofs=p.roofs,validation=p.validation,
                             applied=False,game_tested=False,template_updated=False)
                if phase=='sample':
                    summary['validation_scope']='Full plan verified before sample crop; only journal cells are published'
                    summary['containers']=[a for a in p.containers if within(tuple(a['pos']),SAMPLE)]
                    summary['relocations']=[]
                    summary['planned_full_features']=summary.pop('features')
                    summary['features']={'material and scale sample':1}
                assert manifest(WORLD)==before,'Concurrent world change during planning'
                print('DRY_RUN_VERIFIED',json.dumps({k:value for k,value in summary.items() if k not in ('props','containers','relocations','roofs','validation')},ensure_ascii=False),flush=True)
                if not apply:return summary
                backup=BACKUPS/(PREFIX+phase+'-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup/'region').mkdir(parents=True)
                originals={Path(raw):v.regions[Path(raw)] for raw in paths}
                outputs={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths}
                files=[]
                for path,blob in originals.items():
                    assert path.read_bytes()==blob,('source changed',path)
                    target=backup/'region'/path.name;target.write_bytes(blob)
                    assert digest(target)==hashlib.sha256(blob).hexdigest()
                    files.append(dict(path=str(path),backup=str(target.relative_to(backup)),before_sha256=hashlib.sha256(blob).hexdigest(),after_sha256=hashlib.sha256(outputs[path]).hexdigest()))
                journal=[dict(pos=q,before=v.block(q),after=b,before_entity=v.entities.get(q),after_entity=p.bes.get(q)) for q,b in sorted(p.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                from verify_svalka_yards import capture
                (backup/'bluemap-before.json').write_text(json.dumps(capture(journal),indent=2),encoding='utf8')
                (backup/'world-before-sha256.json').write_text(json.dumps(before,indent=2),encoding='utf8')
                (backup/'template-before-sha256.json').write_text(json.dumps(template,indent=2),encoding='utf8')
                summary.update(backup=str(backup),files=files)
                report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert manifest(WORLD)==before and manifest(TEMPLATE)==template
                    for path,blob in outputs.items():
                        assert path.read_bytes()==originals[path]
                        publish=stage/(path.name+'.publish');publish.write_bytes(blob);atomic_copy(publish,path);replaced.append(path)
                    live=WorldView(WORLD)
                    for q,b in p.edits.items():
                        assert live.block(q)==b,('live block',q)
                        assert live.entities.get(q)==p.bes.get(q),('live BE',q)
                    expected=dict(before)
                    expected.update({path.relative_to(WORLD).as_posix():hashlib.sha256(blob).hexdigest() for path,blob in outputs.items()})
                    assert manifest(WORLD)==expected,'Unrelated world data changed'
                    assert manifest(TEMPLATE)==template,'Protected template changed'
                    summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-len(outputs))
                    report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                except BaseException:
                    for path in reversed(replaced):
                        rollback=stage/(path.name+'.rollback');rollback.write_bytes(originals[path]);atomic_copy(rollback,path)
                    assert manifest(WORLD)==before,'Rollback failed'
                    raise
                print('APPLIED_AND_VERIFIED',str(backup),flush=True)
                return summary
        finally:p.jar.close()


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--phase',choices=['sample','build','refine'],default='build')
    parser.add_argument('--apply',action='store_true')
    args=parser.parse_args();run(args.phase,args.apply)
