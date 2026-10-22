"""Build the forest reserve bunker in saves/projecty-world, offline only.

Dry-run by default. --apply requires the exact surveyed cells, an exclusive
session.lock, staged MCA validation, SHA-256 backups and a selective journal.
Never launches Minecraft or changes the protected character template.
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
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, HORIZONTAL, WorldView, digest, state, stage_plan, unpacked_position
from dress_nii_offices import intersects
from rework_military_bunker import Bunker, WORLD, world_hashes
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import read_chunk_from_region
from nbtlib import get, read_nbt, write_nbt

BACKUPS = Path.home() / 'Documents/Project Y Backups'
BOUNDS = (-5228, -5196, 56, 78, 2388, 2434)
SURVEY_SHA256 = '4a3e8bb113d85f31243b564feb7e39716e23d77ff57a6e5d053e15a7e2befee9'
ROOMS = {
    'spine': (-5215, -5209, 2407, 2434),
    'quarters': (-5228, -5215, 2409, 2420),
    'radio': (-5209, -5196, 2409, 2421),
    'power_store': (-5228, -5215, 2420, 2434),
    'mess_medical': (-5209, -5196, 2421, 2434),
}
NATURAL = {'minecraft:' + n for n in ('stone', 'cobblestone', 'mossy_cobblestone',
           'dirt', 'grass_block', 'grass', 'fern', 'tall_grass', 'large_fern')}


class ForestBunker(Bunker):
    def put(self, p, block, entity=None):
        x, y, z = p
        a,b,c,d,e,f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('Outside bounds', p)
        original = self.view.block(p)
        oldbe = self.view.entities.get(p)
        n = get(original, 'Name')
        natural_frame = (n == 'framedblocks:framed_collapsible_block' and oldbe
            and get(get(get(oldbe, 'camo', {}), 'state', {}), 'Name') in NATURAL)
        assert n in AIR | NATURAL or natural_frame, ('Protected original block', p, n)
        assert not oldbe or natural_frame, ('Protected block entity', p)
        if original == block and oldbe == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        self.bes.pop(p, None)
        if entity:
            self.bes[p] = copy.deepcopy(entity)

    def shell_room(self, label):
        x0,x1,z0,z1 = ROOMS[label]
        # Every original room cell is solid rock; no existing cave/structure lost.
        for x,y,z in itertools.product(range(x0,x1+1),range(56,62),range(z0,z1+1)):
            assert get(self.view.block((x,y,z)), 'Name') in {
                'minecraft:stone','minecraft:cobblestone','minecraft:mossy_cobblestone'}
            wall = x in (x0,x1) or z in (z0,z1)
            material = ('smooth_stone' if y == 56 else 'stone_bricks' if y == 61 else
                        ('gray_terracotta' if y == 58 else 'stone_bricks') if wall else 'air')
            self.block(x,y,z,material)
        for z in range(z0+3,z1,5):
            self.box(x0+1,x1-1,60,60,z,z,'polished_andesite')
            for x in (x0+2,x1-2):
                self.block(x,60,z,'sea_lantern')
        self.rooms[label] = dict(bounds=[x0,56,z0,x1,61,z1],feet_y=57)

    def passage(self,x0,x1,z0,z1):
        self.box(x0,x1,56,56,z0,z1,'smooth_stone')
        self.box(x0,x1,57,59,z0,z1,'air')

    def counter(self,x0,x1,z):
        self.box(x0,x1,57,57,z,z,'iron_block')

    def entrance(self):
        # North-facing five-metre portal tucked into the existing rising bank.
        self.box(-5214,-5210,71,71,2389,2392,'smooth_stone')
        for z in range(2390,2393):
            for x in (-5214,-5210):
                self.box(x,x,72,74,z,z,'mossy_stone_bricks' if z==2390 else 'stone_bricks')
            self.box(-5213,-5211,72,74,z,z,'air')
            self.box(-5214,-5210,75,75,z,z,'stone_bricks')
        self.box(-5213,-5211,74,74,2390,2390,'polished_andesite')
        # A half-step ties the pad into the unchanged Y=70 forest floor.
        for x in range(-5213,-5210):
            self.block(x,71,2388,'stone_brick_stairs',facing='south',half='bottom',shape='straight',waterlogged='false')
        # Two manually operated doors use the standard 1.20.1 block contract.
        for x,hinge in [(-5213,'left'),(-5212,'right')]:
            for y,half in [(72,'lower'),(73,'upper')]:
                self.block(x,y,2392,'spruce_door',facing='north',half=half,hinge=hinge,open='false',powered='false')
        self.box(-5211,-5211,72,74,2392,2392,'stone_bricks')
        for z in range(2393,2408):
            sy = 72-(z-2392)
            for x in range(-5214,-5209):
                self.block(x,sy-1,z,'stone_bricks')
                self.box(x,x,sy,sy+4,z,z,'stone_bricks' if x in (-5214,-5210) else 'air')
                self.block(x,sy+4,z,'stone_bricks')
                if -5213 <= x <= -5211:
                    self.block(x,sy,z,'stone_brick_stairs',facing='north',half='bottom',shape='straight',waterlogged='false')
            if z in (2396,2400,2404):
                self.block(-5212,sy+4,z,'sea_lantern')
        # The last stair and the lower vestibule meet at Y=57 without a jump.
        self.passage(-5213,-5211,2408,2409)
        for x in (-5214,-5210):
            self.box(x,x,57,59,2407,2409,'stone_bricks')
        self.sign((-5211,73,2391),'north',['РЕЗЕРВНЫЙ УЗЕЛ','Б-12','Пост связи','Вход по лестнице'])

    def build(self):
        for label in ROOMS:
            self.shell_room(label)
        self.passage(-5215,-5214,2413,2415)
        self.passage(-5210,-5209,2414,2416)
        self.passage(-5215,-5214,2426,2428)
        self.passage(-5210,-5209,2426,2428)
        self.entrance()
        # A separate technical compartment keeps fuel away from sleeping space.
        self.box(-5222,-5222,57,60,2421,2433,'stone_bricks')
        self.passage(-5222,-5222,2426,2428)
        # Dormitory: four beds with heads against the north wall and clear aisles.
        for x in (-5226,-5223,-5220,-5217):
            self.decor('sfz_tiejiachuang',(x,57,2410),'north',role='Duty bunk, head at north wall',
                       group='sleeping row',wall=(2,2410,'min'),use=(x+.5,57,2413.5))
        for x in (-5226,-5223,-5220):
            self.decor('sfz_huangsetiepigui_2',(x,57,2419),'north',role='Personal kit opposite bunks',
                       group='personal storage',wall=(2,2420,'max'),use=(x+.5,57,2417.5))
        self.sign((-5227,59,2415),'east',['ДЕЖУРНАЯ СМЕНА','4 койки / 8 мест','Личные вещи','Хранить в шкафах'])
        # Radio post: north wall console, operator chairs and an accessible archive.
        self.counter(-5207,-5201,2410)
        self.decor('sfz_diannao',(-5206,58,2410),'south',role='Communications terminal',group='radio console',tabletop=True)
        self.decor('sfz_laoshishouyinji',(-5202,58,2410),'south',role='Reserve receiver',group='radio console',tabletop=True)
        for x in (-5206,-5202):
            self.decor('sfz_dengzi',(x,57,2411),'north',role='Operator seat toward console',
                       group='radio console',use=(x+.5,57,2413.5))
        for z in (2416,2419):
            self.decor('sfz_wenjiangui',(-5197,57,z),'west',role='Duty logs, back to east wall',
                       group='radio archive',wall=(0,-5196,'max'),use=(-5198.5,57,z+.5))
        self.counter(-5206,-5203,2419)
        self.decor('sfz_wenjian_34',(-5205,58,2419),'north',role='Unfinished watch report',group='briefing counter',tabletop=True)
        self.sign((-5208,59,2418),'east',['УЗЕЛ Б-12','Основной канал: 4','Резерв: 12','Смена не сдана'])
        self.targets.append(('briefing papers',(-5204.5,57,2417.5)))
        # Power room and separate stores: generator, service counter and fuel bay.
        self.decor('sfz_fadianji',(-5226,57,2422),'south',role='Standby diesel generator',
                   group='generator bay',use=(-5225.5,57,2424.5))
        self.counter(-5227,-5224,2432)
        self.decor('sfz_gongjuxiang',(-5225,58,2432),'north',role='Diesel service tools',group='service bench',tabletop=True)
        for z in (2429,2431):
            self.decor('sfz_youtong',(-5227,57,z),'north',role='Bundled reserve fuel against west wall',group='fuel bay')
        for z in (2422,2431):
            self.decor('sfz_huojiaman',(-5216,57,z),'west',role='Supply shelving, front toward aisle',
                       group='supplies',wall=(0,-5215,'max'),use=(-5218.5,57,z+.5))
        self.decor('sfz_zhixiang',(-5220,57,2432),'north',role='Unpacked stores beside shelving',group='supplies')
        self.sign((-5223,59,2425),'west',['ДИЗЕЛЬНАЯ','Вентиляцию открыть','Топливо у стены','Не курить'])
        # Mess: kitchen along south wall, a dining table with chairs and fridge.
        self.counter(-5206,-5201,2433)
        self.decor('sfz_laoshishouyinji',(-5202,58,2433),'north',role='Mess receiver',group='kitchen counter',tabletop=True)
        self.decor('sfz_bingxiang',(-5197,57,2433),'north',role='Kitchen fridge at south wall',
                   group='kitchen counter',wall=(2,2434,'max'),use=(-5197.5,57,2431.5))
        self.box(-5206,-5204,57,57,2429,2429,'iron_block')
        for x in (-5206,-5204):
            self.decor('sfz_dengzi',(x,57,2428),'south',role='Dining seat toward table',
                       group='dining table',use=(x+.5,57,2426.5))
        self.decor('sfz_wenjian_33',(-5205,58,2429),'south',role='Abandoned shift note',group='dining table',tabletop=True)
        # Medical supplies occupy a wall counter, clear of the kitchen and route.
        self.counter(-5200,-5197,2422)
        self.decor('sfz_dakaideyiliaoxiang',(-5199,58,2422),'south',role='First aid station on counter',group='first aid',tabletop=True)
        self.sign((-5197,59,2423),'west',['ПЕРВАЯ ПОМОЩЬ','Перевязочный набор','Воду кипятить','Запас в шкафу'])
        self.targets += [('first aid',(-5199.5,57,2424.5)),('service tools',(-5225.5,57,2430.5)),
                         ('stores',(-5220.5,57,2425.5)),('kitchen',(-5202.5,57,2431.5))]
        # Escape ladder has a backed shaft, a hand-operated hatch and clear rim.
        for y in range(57,77):
            self.block(-5197,y,2412,'stone_bricks')
            self.block(-5198,y,2412,'ladder',facing='west',waterlogged='false')
        self.block(-5198,76,2412,'spruce_trapdoor',facing='west',half='bottom',open='false',powered='false',waterlogged='false')
        self.box(-5199,-5197,75,75,2411,2411,'mossy_stone_bricks')
        self.box(-5199,-5197,75,75,2413,2413,'mossy_stone_bricks')
        self.block(-5199,75,2412,'mossy_stone_bricks')
        self.sign((-5198,59,2410),'south',['АВАРИЙНЫЙ ВЫХОД','Вверх по лестнице','Люк открывается','вручную'])
        self.targets.append(('escape ladder',(-5198.5,57,2413.5)))
        # A narrow rising ventilation pipe; the existing forest canopy is kept.
        for y in range(61,74):
            self.block(-5225,y,2431,'iron_bars',north='false',south='false',east='false',west='false',waterlogged='false')
        self.block(-5225,74,2431,'stone_brick_slab',type='bottom',waterlogged='false')
        self.sign((-5210,59,2411),'west',['← ЖИЛОЙ ОТСЕК','СВЯЗЬ →','СКЛАД / ДИЗЕЛЬ ↓','БЫТ / АПТЕЧКА ↓'])
        self.sign((-5214,59,2431),'east',['ОСНОВНОЙ ВЫХОД','По коридору','и вверх по лестнице','Аварийный: связь'])
        self.validate_access()
        self.original = {p:copy.deepcopy(self.view.block(p)) for p in self.edits}
        surveyed = [[p,self.original[p],self.view.entities.get(p)] for p in sorted(self.edits)]
        fingerprint = hashlib.sha256(json.dumps(surveyed,sort_keys=True).encode()).hexdigest()
        if fingerprint != SURVEY_SHA256:
            raise ValueError('Survey fingerprint differs: '+fingerprint)
        return self

    def validate_access(self):
        collision = {}
        for a in self.cards:
            shape=self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for key,boxes in shape['shapes'].items():
                d=unpacked_position(key)
                q=tuple(a['pos'][i]+d[i] for i in range(3))
                collision[q]=[tuple(b[i]+q[i%3] for i in range(6)) for b in boxes]
        collision.update(self.special)
        def clear(q):
            x,z=q[0]/2,q[1]/2
            box=(x-.4,57,z-.4,x+.4,58.9,z+.4)
            for xx in range(math.floor(x-.4+1e-5),math.ceil(x+.4-1e-5)):
                for zz in range(math.floor(z-.4+1e-5),math.ceil(z+.4-1e-5)):
                    if self.name((xx,56,zz))!='minecraft:smooth_stone':return False
                    for yy in (57,58):
                        p=(xx,yy,zz)
                        if p in collision:
                            if any(intersects(box,b) for b in collision[p]):return False
                        elif self.name(p) not in AIR:return False
            return True
        start=(-5212*2+1,2409*2+1)
        targets={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in self.targets}
        queue=deque([start]);seen={start};parent={}
        assert clear(start)
        while queue and not targets.keys()<=seen:
            q=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                n=q[0]+dx,q[1]+dz
                if -5228*2<n[0]<-5196*2 and 2407*2<n[1]<2434*2 and n not in seen and clear(n):
                    seen.add(n);parent[n]=q;queue.append(n)
        assert targets.keys()<=seen, ('No swept access',[(targets[q],q) for q in targets.keys()-seen])
        for q,label in targets.items():
            path=[q]
            while path[-1]!=start:path.append(parent[path[-1]])
            self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,57,z/2) for x,z in reversed(path)]))
        # Stairs: exact half-step geometry; two metres above each upper tread.
        for z in range(2393,2408):
            sy=72-(z-2392)
            for x in range(-5213,-5210):
                assert self.name((x,sy,z))=='minecraft:stone_brick_stairs'
                assert all(self.name((x,y,z)) in AIR for y in range(sy+1,sy+4))
        assert all(self.name((-5212,y,2408)) in AIR for y in (57,58,59))
        # Check stair surface continuity from forest pad through both landings.
        profile=[71,71.5,72,72]
        for z in range(2393,2408):
            sy=72-(z-2392)
            profile += [sy+1,sy+.5]
        profile.append(57)
        assert all(abs(a-b)<=.5 for a,b in zip(profile,profile[1:])), profile
        # All wall signs attach to a real full wall, rather than floating in air.
        backs={'north':(0,0,1),'south':(0,0,-1),'east':(-1,0,0),'west':(1,0,0)}
        for p,be in self.bes.items():
            if get(be,'id')!='minecraft:sign':continue
            facing=get(get(self.edits[p],'Properties'),'facing')
            q=tuple(p[i]+backs[facing][i] for i in range(3))
            assert self.name(q) in {'minecraft:stone_bricks','minecraft:gray_terracotta','minecraft:mossy_stone_bricks'},('Unsupported sign',p,q)
        # Four metres of solid original cover, except the two intentional shafts.
        shafts={(-5198,2412),(-5197,2412),(-5225,2431)}
        for x0,x1,z0,z1 in ROOMS.values():
            for x,z in itertools.product(range(x0,x1+1),range(z0,z1+1)):
                if (x,z) in shafts:continue
                assert all(get(self.view.block((x,y,z)),'Name') in NATURAL for y in range(62,66)), ('Rock cover',x,z)


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            before_files=world_hashes(WORLD)
            plan=ForestBunker(WorldView(WORLD)).build()
            for key,root in plan.view.roots.items():
                assert read_nbt(write_nbt('',root))[1]==root,'NBT round-trip failed'
                raw=read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])],*key)[0]
                assert write_nbt(*read_nbt(raw))==raw,'NBT byte round-trip failed'
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='forest-bunker-stage-',dir=BACKUPS) as temporary:
                directory=Path(temporary)
                paths,chunks=stage_plan(plan,directory)
                halo=add_light_halo(plan,directory,paths,chunks)
                staged_sha={p:digest(directory/Path(p).name) for p in paths}
                summary=dict(world=str(WORLD),entrance=[-5212,72,2390],lower_floor=57,
                    bounds=BOUNDS,block_cells=len(plan.edits),block_entities=len(plan.bes),
                    block_chunks=len(chunks),light_only_chunks=len(halo),regions=sorted(paths),
                    furniture=len(plan.cards),routes=len(plan.routes),applied=False,game_tested=False)
                assert world_hashes(WORLD)==before_files,'World changed during planning'
                if not apply:
                    print('DRY_RUN_VERIFIED',json.dumps(summary));return summary
                backup=BACKUPS/('forest-bunker-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                originals={}
                for path in sorted(paths):
                    source=Path(path)
                    originals[path]=digest(source)
                    assert originals[path]==hashlib.sha256(plan.view.regions[source]).hexdigest()
                    target=backup/'region'/source.name
                    target.parent.mkdir(exist_ok=True)
                    shutil.copy2(source,target)
                    assert digest(target)==originals[path]
                journal=[dict(pos=p,before=plan.original[p],after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p))
                         for p,b in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                (backup/'layout.json').write_text(json.dumps(dict(rooms=plan.rooms,furniture=plan.cards,routes=plan.routes),indent=2),encoding='utf-8')
                summary.update(backup=str(backup),original_sha256=originals,world_files_before=before_files)
                report=backup/'report.json'
                report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    assert world_hashes(WORLD)==before_files,'World changed before replacement'
                    for path in sorted(paths):
                        assert digest(Path(path))==originals[path]
                        os.replace(directory/Path(path).name,path);replaced.append(path)
                    assert all(digest(Path(p))==sha for p,sha in staged_sha.items())
                    live=WorldView(WORLD)
                    for p,block in plan.edits.items():
                        assert live.block(p)==block and live.entities.get(p)==plan.bes.get(p),p
                    after_files=world_hashes(WORLD)
                    changed={str(Path(p).relative_to(WORLD)) for p in paths}
                    assert before_files.keys()==after_files.keys()
                    assert all(before_files[p]==sha for p,sha in after_files.items() if p not in changed)
                    summary.update(applied=True,final_sha256=staged_sha,unchanged_world_files_verified=len(after_files)-len(paths))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        target=Path(path)
                        fd,tmp=tempfile.mkstemp(prefix=target.name+'.rollback-',dir=target.parent)
                        os.close(fd)
                        try:
                            shutil.copy2(backup/'region'/target.name,tmp);os.replace(tmp,target)
                        finally:
                            if Path(tmp).exists():Path(tmp).unlink()
                        assert digest(target)==originals[path]
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='world_files_before'}))
                return summary
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
