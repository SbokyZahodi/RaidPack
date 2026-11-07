"""Furnish the surveyed Yantar scientist bunker and its existing fenced yard.

Offline only: default is a fully staged dry-run; --apply locks the working
world, journals exact cells, retains region backups and verifies replacement.
The protected character template, zones and entities are never edited here.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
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
BOUNDS = (-5201, -5151, 66, 74, 1648, 1688)
SURVEY_SHA = '00b05b094f56390a607f18d5a463e507d068b81834136c87e0514860c7ba3397'
SPAWN = (-5176.5, 67, 1684.5, 180)
STATIONS = [
    dict(id='sakharov', name='Профессор Сахаров', role='commander', x=-5178.5, y=68, z=1671.5, yaw=270),
    dict(id='lab_assistant', name='Лаборант Лебедев', role='resident', x=-5174.5, y=68, z=1662.5, yaw=180),
    dict(id='researcher', name='Доктор Круглов', role='resident', x=-5178.5, y=67, z=1653.5, yaw=180),
    dict(id='medic', name='Доктор Орлова', role='medic', x=-5194.5, y=68, z=1671.5, yaw=90),
    dict(id='technician', name='Инженер Семёнов', role='technician', x=-5193.5, y=67, z=1683.5, yaw=180),
    dict(id='quartermaster', name='Снабженец Громов', role='quartermaster', x=-5156.5, y=67, z=1667.5, yaw=90),
    dict(id='guard_west', name='Охранник Рубеж', role='guard', x=-5182.5, y=67, z=1683.5, yaw=0),
    dict(id='guard_east', name='Охранник Спектр', role='guard', x=-5170.5, y=67, z=1683.5, yaw=0),
]


def survey(view):
    a,b,c,d,e,f=BOUNDS
    return [[(x,y,z),view.block((x,y,z)),view.entities.get((x,y,z))]
            for x in range(a,b+1) for y in range(c,d+1) for z in range(e,f+1)]


class Science(Checkpoint):
    def put(self, pos, block, entity=None):
        x,y,z=pos;a,b,c,d,e,f=BOUNDS
        assert a<=x<=b and c<=y<=d and e<=z<=f,('bounds',pos)
        assert pos not in self.view.entities,('protected block entity',pos)
        self.edits[pos]=copy.deepcopy(block)
        self.bes.pop(pos,None)
        if entity:self.bes[pos]=copy.deepcopy(entity)
        self.parts[self.part]+=1

    def prop(self,name,x,y,z,facing='south',role='',tabletop=False):
        self.decor(name,(x,y,z),facing,group=self.part+': '+role,tabletop=tabletop)

    def floor(self,xs,zs,y=66):
        for x,z in itertools.product(xs,zs):
            n=get(self.current((x,y,z)),'Name')
            assert n in {'minecraft:grass_block','minecraft:dirt','minecraft:stone','minecraft:smooth_stone','minecraft:gravel'},('floor survey',x,y,z,n)
            self.block(x,y,z,'smooth_stone')

    def canopy(self,x0,x1,z0,z1):
        for x,z in itertools.product((x0,x1),(z0,z1)):
            for y in range(67,72):
                assert get(self.current((x,y,z)),'Name') in AIR,('post',x,y,z)
                self.bars(x,y,z,'')
        for x,z in itertools.product(range(x0,x1+1),range(z0,z1+1)):
            assert get(self.current((x,72,z)),'Name') in AIR,('canopy',x,z)
            self.block(x,72,z,'light_gray_concrete')
        for x,z in ((x0+2,z0+1),(x1-2,z1-1)):
            self.block(x,71,z,'lantern',hanging='true',waterlogged='false')

    def build(self):
        cells=survey(self.view)
        fingerprint=hashlib.sha256(json.dumps(cells,sort_keys=True).encode()).hexdigest()
        assert fingerprint==SURVEY_SHA,('site changed since survey or already applied',fingerprint)
        self.original={tuple(p):copy.deepcopy(s) for p,s,_ in cells}
        self.part='northern receiving and field-data canopy'
        self.floor(range(-5183,-5168),range(1649,1655))
        self.canopy(-5183,-5169,1649,1654)
        for x in (-5181,-5177):
            self.prop('sfz_zhuozi_5',x,67,1651,role='data desk; equipment operates from south')
            self.prop('sfz_diannao',x,68,1651,role='computer for field measurements',tabletop=True)
            self.prop('sfz_dengzi',x,67,1652,'north',role='seat at data desk')
        self.prop('sfz_huojia',-5171,67,1650,role='north-wall instrument rack; south approach')
        self.prop('sfz_yiliaoxiangzi',-5173,67,1650,role='sealed sample case awaiting laboratory intake')
        self.prop('sfz_wenjian_33',-5173,67,1653,role='one dropped expedition form at receiving desk')
        self.prop('sfz_zhixiang',-5182,67,1653,role='instrument packaging at station edge')
        self.prop('sfz_laji_4',-5170,67,1653,role='unpacking scraps outside workstation approach')

        self.part='stone service house: expedition rest and medical corner'
        # These emerald cubes were the old map's abstract supply crates.
        # Retain the masonry, doorway, roof, all original BlockEntities and bunker's beds.
        for p,s in self.original.items():
            x,y,z=p
            if -5198<=x<=-5194 and 68<=y<=69 and 1662<=z<=1672 and get(s,'Name')=='minecraft:emerald_block':
                self.block(x,y,z,'air')
        self.prop('sfz_tiejiachuang',-5198,68,1664,role='first rest bunk against west wall; east approach')
        self.prop('sfz_tiejiachuang',-5198,68,1668,role='second rest bunk against west wall; east approach')
        self.prop('sfz_huojia',-5195,68,1662,role='northern linen and expedition supplies')
        self.prop('sfz_zhuozi_5',-5197,68,1670,role='medical preparation table; south approach')
        self.prop('sfz_yiliaoxiangzi',-5197,69,1670,role='medical kit on treatment surface',tabletop=True)
        self.prop('sfz_taidengai',-5196,69,1670,role='task light on treatment surface',tabletop=True)
        self.prop('sfz_shuipinglaji',-5198,68,1672,role='empty water bottle at rest bay edge')
        self.prop('sfz_wenjian_33',-5194,68,1666,role='discarded packaging label beside stores')

        self.part='southwest engineering and expedition equipment'
        self.floor(range(-5199,-5189),range(1680,1687))
        self.canopy(-5199,-5190,1680,1686)
        self.prop('sfz_zhuozi_5',-5197,67,1681,role='instrument repair bench; south service approach')
        self.prop('sfz_gongjuxiang',-5197,68,1681,role='tools on repair surface',tabletop=True)
        self.prop('sfz_huojia',-5198,67,1684,'west',role='parts rack along west edge; east-facing working side')
        self.prop('sfz_cangkuxiangzi',-5191,67,1684,role='field equipment at outgoing side of canopy')
        self.prop('sfz_laji_5',-5196,67,1685,role='service packing and offcuts outside standing area')
        self.prop('sfz_shuipinglaji',-5198,67,1682,role='used bottle beside repair work')
        self.prop('sfz_wenjian_33',-5192,67,1681,role='discarded shipping slip by outgoing equipment')

        self.part='eastern expedition supply and decontamination shelter'
        self.floor(range(-5162,-5153),range(1663,1671))
        self.canopy(-5162,-5154,1663,1670)
        self.prop('sfz_huojia',-5155,67,1664,'east',role='supply rack at east wall; west-facing shelves')
        self.prop('sfz_zhuozi_5',-5160,67,1664,role='sample packing and outgoing expedition kits')
        self.prop('sfz_yiliaoxiangzi',-5160,68,1664,role='sealed sample kit on bench',tabletop=True)
        self.prop('sfz_zhixiang',-5155,67,1668,role='sealed clean expendables beside rack')
        self.prop('sfz_cangkuxiangzi',-5161,67,1668,role='expedition equipment by shelter return')
        self.prop('sfz_lajitong',-5153,67,1671,role='exterior segregated packing waste point')
        self.prop('sfz_laji_4',-5155,67,1672,role='packing next to waste point')
        self.prop('sfz_laji_5',-5153,67,1673,role='windblown packing beside bin, away from route')

        self.part='bunker approach and safe central circulation'
        self.floor(range(-5178,-5172),range(1679,1689))
        self.floor(range(-5190,-5162),range(1679,1681))
        self.floor(range(-5190,-5186),range(1655,1681))
        self.floor(range(-5164,-5162),range(1655,1681))
        # One original doorway is retained. A stair meets its one-metre plinth.
        assert get(self.current((-5175,67,1678)),'Name')=='minecraft:nether_brick_stairs'
        # The old map expected a scripted intercom teleport and left a solid
        # two-block interior plug behind the entrance. Open only that plug.
        for y in (68,69):
            assert get(self.current((-5175,y,1674)),'Name')=='minecraft:brown_terracotta'
            self.block(-5175,y,1674,'air')
        # The inherited north laboratory was enclosed by full-height counters.
        # Open its western counter end and two interior access passages, keeping
        # both original brewing stations, benches, bunks and curved walls.
        for x,z in ((-5176,1664),(-5176,1665),(-5173,1667),(-5172,1669)):
            for y in (68,69):
                n=get(self.current((x,y,z)),'Name')
                assert n in AIR|{'minecraft:oak_planks','minecraft:brown_terracotta'},('interior opening',x,y,z,n)
                if n not in AIR:self.block(x,y,z,'air')
        for x,z in ((-5183,1686),(-5171,1686)):
            self.prop('sfz_sha_qiang',x,67,z,'south',role='sentry cover facing gate; main entry stays open')
        self.prop('sfz_wuqimuxiang',-5187,67,1686,role='security equipment behind western sentry')
        self.prop('sfz_laji_4',-5186,67,1684,role='security ration packaging by perimeter')

        self.edits={p:s for p,s in self.edits.items() if s!=self.original[p] or self.bes.get(p)!=self.view.entities.get(p)}
        self.bes={p:b for p,b in self.bes.items() if p in self.edits}
        self.validate()
        return self

    def clear(self,x,z,y=67):
        if get(self.current((x,y-1,z)),'Name') in AIR:return False
        if any(get(self.current((x,yy,z)),'Name') not in AIR for yy in (y,y+1)):return False
        body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
        return not any(intersects(body,b) for b,_,_ in self.boxes)

    def validate(self):
        seed=(-5177,1684);seen={seed};todo=deque([seed]);assert self.clear(*seed)
        while todo:
            x,z=todo.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                p=x+dx,z+dz
                if -5200<=p[0]<=-5152 and 1649<=p[1]<=1687 and p not in seen and self.clear(*p):
                    seen.add(p);todo.append(p)
        targets={(-5175,1679),(-5180,1653),(-5174,1653),(-5194,1683),(-5157,1667),(-5183,1683),(-5171,1683)}
        assert targets<=seen,('yard route targets',targets-seen)
        for npc in STATIONS:
            x,z=math.floor(npc['x']),math.floor(npc['z']);y=npc['y']
            assert self.clear(x,z,y),('NPC station obstructed',npc)
            if y==67:assert (x,z) in seen,('NPC unreachable in yard',npc)
        # Existing bunker and medical-house internal doors are retained; test
        # one-cell profile access conservatively at the real raised floor.
        for x,z in ((-5175,1675),(-5175,1676),(-5175,1677),(-5196,1673)):
            assert self.clear(x,z,68),('original entrance obstructed',x,z)
        for seed,box,required in [((-5175,1674),(-5184,-5166,1658,1677),
                                  {(-5179,1671),(-5175,1662),(-5170,1671)}),
                                 ((-5196,1673),(-5198,-5194,1662,1673),
                                  {(-5195,1671),(-5196,1663),(-5196,1667)})]:
            reached={seed};pending=deque([seed])
            while pending:
                x,z=pending.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    p=x+dx,z+dz
                    if box[0]<=p[0]<=box[1] and box[2]<=p[1]<=box[3] and p not in reached and self.clear(*p,68):
                        reached.add(p);pending.append(p)
            assert required<=reached,('interior route targets',required-reached)
        # Original curved shell, roof, partitions, lighting, labs and old tents
        # are protected by construction: all new geometry stays outside them.
        for p,be in self.view.entities.items():
            if p in self.original:assert p not in self.edits,('existing BE changed',p)
        for anchor in self.anchors:
            for box in self.visual_boxes(anchor['id'],anchor['pos'],anchor['facing']):
                for q in itertools.product(*(range(math.floor(box[i]+1e-5),math.ceil(box[i+3]-1e-5)) for i in range(3))):
                    if q[1]<anchor['pos'][1]:continue
                    n=get(self.current(q),'Name')
                    assert n in AIR or n.startswith('zcraft_decorations:'),('final model/structure overlap',anchor['id'],q,n)
        self.route_count=len(seen)


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            plan=Science(WorldView(WORLD))
            try:
                plan.build()
                for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
                BACKUPS.mkdir(exist_ok=True,parents=True)
                with tempfile.TemporaryDirectory(prefix='scientist-hub-stage-',dir=BACKUPS) as temp:
                    stage=Path(temp);paths,chunks=stage_plan(plan,stage)
                    halo=add_light_halo(plan,stage,paths,chunks)
                    summary=dict(world=str(WORLD),bounds=BOUNDS,spawn=SPAWN,stations=STATIONS,cells=len(plan.edits),block_entities=len(plan.bes),decor=plan.anchors,parts=dict(plan.parts),route_cells=plan.route_count,geometry_chunks=len(chunks),light_only_chunks=len(halo),regions=sorted(paths),applied=False,game_tested=False)
                    if not apply:
                        print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('decor','stations')},ensure_ascii=True));return
                    before=hashes(WORLD);template=hashes(INSTANCE/'projecty/projecty-world')
                    backup=BACKUPS/('scientist-hub-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                    targets={Path(p):(stage/Path(p).name).read_bytes() for p in paths}
                    originals={p:plan.view.regions[p] for p in targets}
                    for p,data in originals.items():
                        assert p.read_bytes()==data,('world changed',p)
                        (backup/p.name).write_bytes(data);assert digest(backup/p.name)==hashlib.sha256(data).hexdigest()
                    journal=[dict(pos=p,before=plan.original.get(p,plan.view.block(p)),after=s,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,s in sorted(plan.edits.items())]
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in originals.items()},final_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in targets.items()})
                    report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                    replaced=[]
                    try:
                        assert hashes(WORLD)==before,'World changed before replacement'
                        for p,data in targets.items():
                            fd,name=tempfile.mkstemp(prefix='.scientist-hub-',suffix='.tmp',dir=p.parent)
                            try:
                                with os.fdopen(fd,'wb') as f:f.write(data);f.flush();os.fsync(f.fileno())
                                assert Path(name).read_bytes()==data
                                os.replace(name,p);replaced.append(p)
                            finally:
                                if Path(name).exists():Path(name).unlink()
                        actual=WorldView(WORLD)
                        for p,s in plan.edits.items():assert actual.block(p)==s and actual.entities.get(p)==plan.bes.get(p),('live data',p)
                        after=hashes(WORLD);changed={str(p.relative_to(WORLD)) for p in targets}
                        assert before.keys()==after.keys() and all(after[k]==v for k,v in before.items() if k not in changed)
                        assert all(digest(p)==summary['final_sha256'][str(p)] for p in targets)
                        assert hashes(INSTANCE/'projecty/projecty-world')==template
                        summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed),template_unchanged=True)
                        report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                    except BaseException:
                        for p in reversed(replaced):shutil.copyfile(backup/p.name,p);assert digest(p)==summary['original_sha256'][str(p)]
                        raise
                    print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('decor','stations')},ensure_ascii=True))
            finally:plan.jar.close()
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
