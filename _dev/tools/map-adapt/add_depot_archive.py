"""Obvious upper-gallery breach into the locked ground-floor depot archive.

Offline; dry-run by default. --apply requires the surveyed MCA SHA and exclusive
session.lock, stages and verifies regions, saves a rollback journal and checks
the live result. No Minecraft, game simulation or character-template updates.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import math
import shutil
import tempfile
from collections import Counter, deque
from datetime import datetime
from pathlib import Path

from dress_agroprom import AIR, WorldView, state, stage_plan, digest
from rework_svalka_depot import Depot, WORLD, BACKUPS
from rebuild_agroprom_tractor import add_light_halo
from nbtlib import get, read_nbt, write_nbt
from svalka_smooth_transaction import locked, manifest, atomic_copy

SURVEY_SHA='245fcdbc45786efa8feda74c52af9a4e90485216b51bff4cbed3c2001d50ff61'
BOUNDS=(-4253,-4239,73,86,2210,2221)
DOORS=((-4247,73,2219),(-4246,73,2219))
BUTTON=(-4248,75,2218)
LADDER=(-4252,2217)


class Archive(Depot):
    def __init__(self,view):
        super().__init__(view)
        self.room_id='depot_archive'
        self.retained=set()
        self.route_visual={}
        self.cleared={(x,y,z) for x in range(-4252,-4239) for y in range(73,82)
                      for z in range(2211,2219)}
        self.removed_props=[]
        for p in sorted(self.cleared):
            n=get(view.block(p),'Name')
            if n.startswith('zcraft_decorations:') and not n.endswith('collision_proxy'):
                self.removed_props.append(dict(pos=p,id=n))

    def put(self,p,block,entity=None):
        x,y,z=p;a,b,c,d,e,f=BOUNDS
        assert a<=x<=b and c<=y<=d and e<=z<=f,('Archive scope',p)
        old=self.view.block(p);be=self.view.entities.get(p);n=get(old,'Name')
        assert not any(s in n for s in ('_wood','_log','_leaves')),('Tree protected',p)
        assert not n.startswith('zcraft_decorations:') or p in self.cleared,('Unrelated prop',p)
        assert not be or p in self.cleared or get(be,'id').startswith('framedblocks:') or p==(-4248,75,2220),('Unrelated entity',p)
        if old==block and be==entity:
            self.edits.pop(p,None);self.bes.pop(p,None)
        else:
            self.edits[p]=copy.deepcopy(block);self.bes.pop(p,None)
            if entity is not None:self.bes[p]=copy.deepcopy(entity)

    def bars(self,p,axis):
        self.put(p,state('iron_bars',waterlogged='false',north=str(axis=='z').lower(),
                         south=str(axis=='z').lower(),east=str(axis=='x').lower(),west=str(axis=='x').lower()))

    def architecture(self):
        # Reuse the existing room and its floor, outer shell, windows and piers.
        for p in sorted(self.cleared):self.put(p,state('air'))
        # Close the former tall opening around the two standard-height doors.
        for x in (-4247,-4246):
            for y in (75,76):self.set(x,y,2219,'bricks')
        for i,(x,y,z) in enumerate(DOORS):
            for dy,half in ((0,'lower'),(1,'upper')):
                self.set(x,y+dy,z,'iron_door',facing='south',half=half,
                         hinge='right' if i==0 else 'left',open='false',powered='false')
        # One inside-only momentary button strongly powers its lintel block;
        # the supported wire on top feeds both door lintels from above.
        for x in (-4248,-4247,-4246):
            self.set(x,75,2219,'bricks')
            self.set(x,76,2219,'redstone_wire',power='0',north='none',south='none',east='side',west='side')
            self.set(x,77,2219,'bricks')
        self.put(BUTTON,state('stone_button',face='wall',facing='north',powered='false'))
        self.sign_at((-4249,75,2218),'north',['Выход','Нажать кнопку →'])
        self.sign_at((-4248,75,2220),'south',['АРХИВ ДЕПО','Служебное хранение'])
        # Ragged masonry opening, next to (not through) the concrete pier X-4245.
        for x in range(-4248,-4245):
            for y in range(83,86):self.set(x,y,2219,'air')
        for y in (83,84):self.set(-4249,y,2219,'air')
        self.set(-4246,85,2219,'bricks')
        self.roof_panel(-4248,2219,85*16+4,86*16,'bricks')
        self.bars((-4249,85,2219),'z')
        # Remove only the low side-roof patch above the access landing. The nave
        # vault above Y90 and the concrete pier remain untouched.
        for x,y,z in itertools.product(range(-4252,-4245),range(84,86),range(2216,2219)):
            self.set(x,y,z,'air')
        # Flush steel landing, two clear lanes, protected north/east edges.
        for x,z in itertools.product(range(-4251,-4245),range(2216,2219)):
            self.set(x,82,z,'iron_trapdoor',facing='north',half='top',open='false',powered='false',waterlogged='false')
        for x in range(-4248,-4245):
            self.set(x,82,2219,'iron_trapdoor',facing='north',half='top',open='false',powered='false',waterlogged='false')
        for x in range(-4251,-4245):self.bars((x,83,2216),'x')
        for z in (2217,2218):self.bars((-4246,83,z),'z')
        self.bars((-4251,83,2218),'z')
        # A ladder against the existing west wall avoids a ten-block forced fall.
        for y in range(73,83):
            assert self.name((-4253,y,2217))=='minecraft:bricks',('Ladder backing',y)
            self.set(-4252,y,2217,'ladder',facing='east',waterlogged='false')
        self.sign_at((-4252,80,2216),'east',['АРХИВ','Лестница вниз ↓'])

    def furniture(self):
        for z in (2212,2214,2216):
            self.decor('sfz_wenjiangui',(-4252,73,z),'east',role='Картотека у западной стены',
                       group='west files',wall=('x',-4252),use=(-4250,73,z))
        for x in range(-4250,-4240):
            self.decor('sfz_wenjiangui',(x,73,2211),'south',role='Пристенный ряд дел депо',
                       group='north files',wall=('z',2211),use=(x,73,2213))
        for z in (2213,2215):
            self.decor('sfz_wenjiangui',(-4240,73,z),'west',role='Восточный ряд картотек',
                       group='east files',wall=('x',-4239),use=(-4242,73,z))
        for x in range(-4248,-4243):
            for z,front,approach in ((2214,'north',2213),(2215,'south',2217)):
                self.decor('sfz_wenjiangui',(x,73,z),front,role='Двусторонний архивный ряд',
                           group='central back-to-back files',use=(x,73,approach))
        self.decor('sfz_baoxiangui',(-4240,73,2217),'west',role='Сейф ценных дел',
                   group='secure files',wall=('x',-4239),use=(-4242,73,2217))
        # Several local paper sources and rubble directly below the upper breach.
        for p,name,group in [((-4240,73,2211),'sfz_wenjian_34','north file spill'),
                             ((-4251,73,2212),'sfz_wenjian_35','west file spill'),
                             ((-4251,73,2218),'sfz_wenjian_34','evacuation papers'),
                             ((-4243,73,2215),'sfz_wenjian_35','central file spill'),
                             ((-4250,73,2215),'sfz_yiduizhuantou','breach rubble')]:
            self.decor(name,p,'north',role='Напольные следы у картотек или под повреждением',group=group)

    def collision(self,p,*,walk=False):
        n=self.name(p);props=get(self.current(p),'Properties',{})
        if n=='minecraft:ladder':
            return [(p[0],p[1],p[2],p[0]+.1875,p[1]+1,p[2]+1)]
        if n=='minecraft:iron_trapdoor' and get(props,'open')=='false':
            top=get(props,'half')=='top';bottom=p[1]+(.8125 if top else 0)
            return [(p[0],bottom,p[2],p[0]+1,bottom+.1875,p[2]+1)]
        if n in {'minecraft:redstone_wire','minecraft:stone_button'}:return []
        return super().collision(p,walk=walk)

    def validate_archive(self):
        self.route_visual={}
        for b,_,_ in self.boxes:
            for p in itertools.product(*(range(math.floor(b[i]+1e-5),math.ceil(b[i+3]-1e-5)) for i in range(3))):
                self.route_visual.setdefault(p,[]).append(b)
        cells={(x,z) for x in range(-4252,-4239) for z in range(2211,2219) if self.clear_person(x,73,z)}
        seen={(-4251,2217)};q=deque(seen)
        while q:
            x,z=q.popleft()
            for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if p in cells and p not in seen:seen.add(p);q.append(p)
        assert all((t['pos'][0],t['pos'][2]) in seen for t in self.targets),('Archive approach blocked',self.targets)
        assert (-4248,2217) in seen and (-4247,2218) in seen and (-4246,2218) in seen
        # The landing is a connected upper route from the gallery to the ladder.
        upper={(x,z) for x in range(-4251,-4245) for z in range(2216,2221)
               if self.name((x,82,z)) not in AIR and self.clear_person(x,83,z)}
        start=(-4247,2220);deck={start};q=deque(deck)
        while q:
            x,z=q.popleft()
            for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if p in upper and p not in deck:deck.add(p);q.append(p)
        assert (-4251,2217) in deck,('Upper approach disconnected',deck)
        for y in range(73,83):
            assert self.name((-4252,y,2217))=='minecraft:ladder'
            assert self.name((-4253,y,2217))=='minecraft:bricks'
            assert self.clear_person(-4252,y,2217),('Ladder shaft obstructed',y)
        # Ground enclosure and initial door states; no exterior control is added.
        for x in range(-4252,-4239):
            for y in (73,74):
                assert self.name((x,y,2210)) not in AIR
                if x not in (-4247,-4246):assert self.name((x,y,2219)) not in AIR
        for x,y,z in DOORS:
            for dy,half in ((0,'lower'),(1,'upper')):
                p=(x,y+dy,z);b=self.current(p);pr=get(b,'Properties')
                assert get(b,'Name')=='minecraft:iron_door' and get(pr,'half')==half
                assert get(pr,'open')=='false' and get(pr,'powered')=='false'
        assert get(get(self.current(BUTTON),'Properties'),'facing')=='north'
        assert all(self.name((x,75,2219))=='minecraft:bricks' and
                   self.name((x,76,2219))=='minecraft:redstone_wire' for x in (-4248,-4247,-4246))
        assert self.name((-4245,83,2219))=='minecraft:gray_wool','Load-bearing pier changed'
        return dict(cabinets=25,safes=1,floor_clutter=5,furniture_approaches=len(self.targets),
                    connected_ground_cells=len(seen),connected_upper_cells=len(deck),ladder_blocks=10,
                    closed_doors=2,inside_controls=[BUTTON],person_box=[.6,1.8],
                    redstone_check='Static supported button/wire/lintel topology only; game actuation remains manual.',
                    game_tested=False)

    def build(self):
        self.architecture();self.furniture();self.validation=self.validate_archive();return self


def run(apply=False):
    with locked(WORLD):
        assert digest(WORLD/'region/r.-9.4.mca')==SURVEY_SHA,'Survey changed; resurvey archive before applying'
        before=manifest(WORLD);plan=Archive(WorldView(WORLD)).build()
        for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
        with tempfile.TemporaryDirectory(prefix='depot-archive-stage-',dir=BACKUPS) as temp:
            stage=Path(temp);paths,chunks=stage_plan(plan,stage)
            halo=add_light_halo(plan,stage,paths,chunks)
            original={p:digest(Path(p)) for p in paths};staged={p:digest(stage/Path(p).name) for p in paths}
            report=dict(world=str(WORLD),bounds=BOUNDS,cells=len(plan.edits),chunks=len(chunks),light_only_chunks=len(halo),
                        validation=plan.validation,applied=False,game_tested=False,template_updated=False)
            assert manifest(WORLD)==before
            print('DRY_RUN_VERIFIED',json.dumps(report),flush=True)
            if not apply:return
            backup=BACKUPS/datetime.now().strftime('svalka-depot-archive-%Y%m%d-%H%M%S')
            backup.mkdir();(backup/'region').mkdir()
            for p in paths:
                assert digest(Path(p))==hashlib.sha256(plan.view.regions[Path(p)]).hexdigest()
                shutil.copy2(p,backup/'region'/Path(p).name)
                assert digest(backup/'region'/Path(p).name)==original[p]
            journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            (backup/'furniture-plan.json').write_text(json.dumps(dict(items=plan.cards,geometry=plan.geometry_cards,
                targets=plan.targets,removed_props=plan.removed_props),ensure_ascii=False,indent=2),encoding='utf-8')
            report.update(backup=str(backup),original_sha256=original,final_sha256=staged,world_files_before=before)
            report_file=backup/'report.json';report_file.write_text(json.dumps(report,indent=2),encoding='utf-8')
            replaced=[]
            try:
                assert manifest(WORLD)==before
                for p in paths:atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                assert all(digest(Path(p))==sha for p,sha in staged.items())
                live=WorldView(WORLD)
                for p,b in plan.edits.items():assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),('Readback',p)
                expected=dict(before);expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in staged.items()})
                assert manifest(WORLD)==expected
                report.update(applied=True,unchanged_world_files_verified=len(before)-len(paths))
                report_file.write_text(json.dumps(report,indent=2),encoding='utf-8')
            except BaseException:
                for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD)==before
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in report.items() if k!='world_files_before'}),flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
