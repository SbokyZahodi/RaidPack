"""Revise both depot locomotives and give every room authored equipment.

User revision of 2026-10-28. Offline, dry-run by default, --apply publishes only
under session.lock. Exact survey guard, staged MCA checks, light halo, full-file
manifest, cell journal, atomic publication and rollback. Never launches a game.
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
from rework_svalka_depot import Depot, WORLD, BACKUPS, ROOMS
from rebuild_agroprom_tractor import add_light_halo
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
from svalka_smooth_transaction import locked, manifest, atomic_copy

SURVEY_SHA = 'c84305c6614cae341a563103c2e85fddb247ad067e2e79bde28fb4d5018594fa'
CAB_SURVEY_SHA = 'f38104a3da418da472c13de0609278e1ae073a5443fe75e0c6c9d3fc15353a96'
FIRST_BACKUP = BACKUPS / 'svalka-depot-20261028-075555'
BOUNDS = [(-4310,-4227,72,89,2209,2270),(-4336,-4317,73,80,2224,2230)]
FACES = dict(down=0,up=1,north=2,south=3,west=4,east=5)


class Revision(Depot):
    def __init__(self,view):
        super().__init__(view)
        self.retained=set()
        self.route_visual={}
        self.removable=set()
        self.removed_props=[]
        self.owners={}
        self.part='survey'
        self.objects=[]
        self.train_geometry=[]
        self.new_targets=[]
        self.cab_standing=[]

    def put(self,p,block,entity=None):
        x,y,z=p
        assert any(a<=x<=b and c<=y<=d and e<=z<=f for a,b,c,d,e,f in BOUNDS),('Scope',p)
        old=self.view.block(p);old_be=self.view.entities.get(p);name=get(old,'Name')
        assert not any(s in name for s in ('_log','_wood','_leaves')),('Tree protected',p)
        assert not name.startswith('zcraft_decorations:') or p in self.removable,('Unplanned prop',p,name)
        assert (not old_be or get(old_be,'id').startswith('framedblocks:') or p in self.removable
                or p in {(-4252,74,2231),(-4274,75,2269)}),('Protected entity',p)
        if old==block and old_be==entity:
            self.edits.pop(p,None);self.bes.pop(p,None)
        else:
            self.edits[p]=copy.deepcopy(block);self.bes.pop(p,None)
            if entity is not None:self.bes[p]=copy.deepcopy(entity)

    def piece(self,p,material,collapse_face=None,depths=(16,16,16,16),**props):
        current=self.name(p)
        assert current in AIR or self.owners.get(p)==self.part,('Object overlaps architecture or another group',self.part,p,current,self.owners.get(p))
        b=state(material,**props);be=None
        if collapse_face:
            assert all(isinstance(v,int) and 0<=v<=16 for v in depths) and max(depths)>0
            be=framed_be(*p,get(b,'Name'))
            get(be,'camo')['state']=(10,b)
            be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,FACES[collapse_face]),
                      offsets=(3,sum((16-v)<<(5*i) for i,v in enumerate(depths))))
            b=state('framedblocks:framed_collapsible_block',face=collapse_face,waterlogged='false',solid='true',rot_split_line='false')
        self.put(p,b,be);self.owners[p]=self.part

    def box(self,a,b,material,**props):
        for p in itertools.product(*(range(a[i],b[i]+1) for i in range(3))):self.piece(p,material,**props)

    def flat(self,p,material,depth=4,face='up'):
        self.piece(p,material,face,(depth,)*4)

    def bars(self,p,along=None):
        dirs=dict(north='false',south='false',east='false',west='false')
        if along=='x':dirs.update(east='true',west='true')
        if along=='z':dirs.update(north='true',south='true')
        self.piece(p,'iron_bars',waterlogged='false',**dirs)

    def object(self,room,label,action,approach):
        self.room_id=room;self.part=label
        self.objects.append(dict(room=room,label=label,action=action,approach=approach))
        self.new_targets.append(tuple(approach))

    def remove_props(self):
        cards=json.loads((FIRST_BACKUP/'furniture-plan.json').read_text(encoding='utf-8'))['items']
        for card in cards:
            remove=(card['id']=='sfz_huojiaman' or
                    (card['room']=='yard' and card['id'] in {'sfz_zhixiang','sfz_youtong'}) or
                    (card['room']=='spares' and card['id']=='sfz_zhixiang') or
                    (card['room']=='workshop' and card['id']=='sfz_luntai_2') or
                    (card['room']=='crew' and card['id']=='sfz_wenjiangui') or
                    tuple(card['pos']) in {(-4293,73,2241),(-4268,73,2217),(-4285,73,2265),(-4290,73,2265)})
            if not remove:continue
            p=tuple(card['pos']);assert self.name(p)=='zcraft_decorations:'+card['id'],('Prop changed',p)
            positions=[tuple(p[i]+d[i] for i in range(3)) for d in card['collision_cells']]
            self.removable.update(positions)
            for q in positions:self.put(q,state('air'))
            self.removed_props.append(dict(pos=p,id=card['id'],room=card['room']))

    def locomotive(self,x0,zc,paint,label,inside=False):
        self.part=label
        lo,hi=(x0-2,x0+22) if inside else (x0-2,x0+17)
        zs=range(zc-2,zc+4) if inside else range(zc-3,zc+4)
        for x,y,z in itertools.product(range(lo,hi+1),range(73,81),zs):
            self.put((x,y,z),state('air'))
        if inside:
            for x,z in itertools.product(range(lo,hi+1),zs):self.put((x,72,z),state('smooth_stone'))
        # Retain alignment with the approach. Rails hidden by wheels/underframe
        # are replaced only where actual rolling-stock geometry occupies them.
        for x in range(lo,hi+1):
            for z in (zc-1,zc,zc+1):
                self.put((x,73,z),state('powered_rail' if z==zc else 'detector_rail',shape='east_west',powered='false',waterlogged='false'))
        # Author over the prepared rail row; wheels and fuel tank replace it.
        def at(u,y,v):return (x0+u,y,zc+v)
        for u in range(16):
            for v in (-1,0,1):self.piece(at(u,74,v),'iron_block')
        # Two distinct bogies, each with two axles, bearings and a spring beam.
        for u in (2,4,11,13):
            for v in (-1,1):
                p=at(u,73,v);self.put(p,state('air'))
                # The ceiling-mounted wheel's hanger is integrated into the
                # supported underframe above. Axis is Z; both faces are visible.
                self.piece(p,'grindstone',face='ceiling',facing='east')
            self.put(at(u,73,0),state('air'))
            self.piece(at(u,73,0),'chain',axis='z',waterlogged='false')
        for u in (3,12):
            for v in (-1,1):
                self.put(at(u,73,v),state('air'))
                self.piece(at(u,73,v),'chain',axis='x',waterlogged='false')
        for u in range(6,10):
            self.put(at(u,73,0),state('air'));self.flat(at(u,73,0),'black_wool',8,'down')
        # Hood body is 2 m across; 0.5 m side running boards remain on the frame.
        for u in list(range(1,3))+list(range(6,14)):
            self.piece(at(u,75,0),paint)
            self.flat(at(u,75,-1),paint,8,'north')
            self.flat(at(u,75,1),paint,8,'south')
            self.flat(at(u,76,0),paint,4)
        for u in (7,9,12,13):
            for v,f in ((-1,'north'),(1,'south')):
                self.piece(at(u,75,v),'iron_trapdoor',facing=f,half='bottom',open='true',powered='false',waterlogged='false')
        # Raised cab: narrow pillars, side doors, forward/rear glazing and a
        # shallow metal crown. The low hood and tall cab are separate volumes.
        for u in range(2,6):
            for v in (-1,0,1):
                self.piece(at(u,75,v),'air' if u in (3,4) and v==0 else paint)
                self.piece(at(u,76,v),'gray_stained_glass' if u in (2,5) or v else 'air')
                ds=(4,8,8,4) if v<0 else (8,4,4,8) if v>0 else (8,8,8,8)
                self.piece(at(u,77,v),'iron_block','up',ds)
        self.piece(at(4,75,0),'stone_brick_stairs',facing='east',half='bottom',shape='straight',waterlogged='false')
        for v,f in ((-1,'north'),(1,'south')):
            for y,h in ((75,'lower'),(76,'upper')):
                self.piece(at(3,y,v),'iron_door',facing=f,half=h,hinge='left',open='false',powered='false')
            self.piece(at(3,74,v*2),'stone_brick_stairs',facing='south' if v<0 else 'north',half='bottom',shape='straight',waterlogged='false')
            self.piece(at(2,75,v*2),'lever',face='wall',facing=f,powered='false')
        self.cab_standing.append(at(3,75,0))
        # End platforms, safety rails, buffer plates and separate central drawbars.
        for u in (0,15):
            for v in (-1,1):self.bars(at(u,75,v),'z')
        for u,face in ((-1,'west'),(16,'east')):
            for v in (-1,1):self.flat(at(u,74,v),'black_wool',4,face)
            self.piece(at(u,74,0),'chain',axis='x',waterlogged='false')
        for u,f in ((0,'west'),(14,'east')):
            self.piece(at(u,75,0),'birch_button',face='wall',facing=f,powered='false')
        self.piece(at(8,76,0),'chain',axis='y',waterlogged='false')
        self.train_geometry.append(dict(label=label,origin=[x0,73,zc],body_length=16,
            body_width=3,hood_width=2,cab_roof_y=77.5,axles=[2,4,11,13],
            bogies=[[2,4],[11,13]],paint=paint,reference='CZ LOKO hood-unit raised-cab arrangement; authored aged adaptation, not an exact replica',
            wheel_geometry='Installed vanilla grindstone wheel/hanger, Z axis, ceiling variant; lower 1/8 intersects the rail plane. Hanger meets the supported frame.'))

    def rack(self,x1,x2,z,label,room,loads=True):
        self.object(room,label,'Получить и вернуть детали в устойчивые секции хранения',(x1+2,73,z+3))
        posts={x1,x2,(x1+x2)//2}
        for x in range(x1,x2+1):
            for zz in (z,z+1):
                if x in posts:
                    for y in range(73,77):self.bars((x,y,zz))
                else:
                    for y in (73,75):self.piece((x,y,zz),'iron_trapdoor',facing='north',half='top',open='false',powered='false',waterlogged='false')
                    if loads and x%2==0:
                        self.flat((x,74,zz),'iron_block',4)
                        if zz==z:self.flat((x,76,zz),'brown_wool',6)

    def wheel_bogie(self,x,z,label):
        self.object('yard',label,'Снятая тележка ожидает ревизии рядом с подъёмным участком',(x,73,z-2))
        for xx in (x-1,x+1):
            for zz in (z-1,z+1):self.piece((xx,73,zz),'grindstone',face='ceiling',facing='east')
            self.piece((xx,73,z),'chain',axis='z',waterlogged='false')
        for xx in range(x-1,x+2):
            for zz in range(z-1,z+2):self.flat((xx,74,zz),'iron_block',6)

    def equipment(self):
        self.rack(-4306,-4293,2211,'Секционный стеллаж тяжёлых запчастей','spares')
        self.object('workshop','Токарный станок','Закрепить вал между бабками и обработать у суппорта',(-4284,73,2215))
        for x in range(-4288,-4281):
            self.piece((x,73,2217),'iron_trapdoor',facing='north',half='top',open='false',powered='false',waterlogged='false')
        for x in (-4288,-4282):self.piece((x,74,2217),'cyan_wool')
        for x in range(-4287,-4282):self.piece((x,74,2217),'chain',axis='x',waterlogged='false')
        self.piece((-4284,73,2216),'iron_block')
        self.piece((-4284,74,2216),'anvil',facing='east')
        self.object('electric','Шкафы распределения и стенд электрики','Обслужить аппаратуру перед щитами',(-4266,73,2215))
        self.box((-4268,73,2217),(-4265,74,2217),'cyan_wool')
        for x in range(-4268,-4264):self.piece((x,74,2216),'lever',face='wall',facing='north',powered='false')
        self.object('dispatch','Диспетчерское табло','Сверить состояние путей и записать в существующий журнал',(-4242,73,2213))
        self.box((-4240,73,2212),(-4240,74,2214),'light_blue_wool')
        for z in (2212,2213,2214):self.piece((-4241,74,z),'stone_button',face='wall',facing='west',powered='false')
        self.object('tools','Гидравлический пресс','Установить деталь на стол и обслужить пресс спереди',(-4293,73,2243))
        self.box((-4295,73,2241),(-4292,73,2242),'iron_block')
        for x in (-4295,-4292):self.box((x,74,2242),(x,77,2242),'cyan_wool')
        self.box((-4295,77,2242),(-4292,77,2242),'iron_block')
        self.flat((-4294,74,2242),'iron_block',4)
        self.flat((-4293,74,2242),'iron_block',4)
        for x in (-4294,-4293):
            self.piece((x,76,2242),'chain',axis='y',waterlogged='false')
            self.flat((x,75,2242),'iron_block',4,'down')
        self.object('tools','Шкафы инструмента','Взять инструмент из пристенного ряда',(-4302,73,2242))
        self.box((-4306,73,2240),(-4299,74,2240),'light_blue_wool')
        for x in (-4305,-4303,-4301,-4299):self.piece((x,74,2241),'polished_blackstone_button',face='wall',facing='south',powered='false')
        self.object('crew','Личные шкафчики смены','Переодеться и убрать вещи рядом с местами отдыха',(-4274,73,2245))
        self.box((-4274,73,2247),(-4271,74,2247),'cyan_wool')
        for x in (-4274,-4273,-4272,-4271):self.piece((x,74,2246),'polished_blackstone_button',face='wall',facing='north',powered='false')
        self.object('canteen','Кухонная линия с мойкой','Приготовить еду рядом с холодильником и помыть посуду',(-4260,73,2246))
        p=(-4260,73,2247)
        self.piece(p,'smoker',facing='north',lit='false')
        self.bes[p]=dict(id=(8,'minecraft:smoker'),x=(3,p[0]),y=(3,p[1]),z=(3,p[2]),Items=(9,(10,[])),BurnTime=(2,0),CookTime=(2,0),CookTimeTotal=(2,200))
        self.piece((-4261,73,2247),'water_cauldron',level='1')
        self.object('office','План ремонта и выдача заданий','Сверить график на стене и оформить за существующим столом',(-4250,73,2242))
        for z,lines in ((2241,['ПЛАН РЕМОНТА','Путь 1 — ревизия','Путь 2 — сборка']),
                        (2243,['СМЕННОЕ ЗАДАНИЕ','Слесарная → валы','Электрика → стенд'])):
            self.sign_at((-4252,75,z),'east',lines)
        # Outside: substantial assemblies, lifting plant, metal stock and reels.
        self.wheel_bogie(-4303,2264,'Снятая тележка №1')
        self.wheel_bogie(-4297,2264,'Снятая тележка №2')
        self.object('yard','Козловой ремонтный подъёмник','Переместить тяжёлую деталь над монтажным местом',(-4286,73,2261))
        for x in (-4290,-4282):self.box((x,73,2264),(x,78,2264),'iron_block')
        self.box((-4290,78,2264),(-4282,78,2264),'brown_wool')
        for y in range(75,78):self.piece((-4286,y,2264),'chain',axis='y',waterlogged='false')
        self.object('yard','Пакеты листового металла','Подать заготовку под подъёмник из зоны хранения',(-4286,73,2267))
        for x in range(-4289,-4282):
            for z in (2265,2266):self.flat((x,73,z),'iron_block',8)
        self.object('yard','Кабельный барабан','Запас кабеля для электромастерской на деревянных щеках',(-4274,73,2262))
        for x in range(-4276,-4268):
            p=(x,73,2264)
            assert self.name(p)=='minecraft:smooth_stone_slab',('Old fuel bund',p)
            self.put(p,state('air'))
        for x in (-4276,-4275):
            left=x==-4276
            for z in (2264,2265,2266):
                mat='oak_planks' if z in (2264,2266) else 'black_wool'
                lower=(8,8,16,16) if left else (16,16,8,8)
                upper=(8,8,16,16) if left else (16,16,8,8)
                self.piece((x,73,z),mat,'down',lower)
                self.piece((x,74,z),mat,'up',upper)
        for x,f in ((-4277,'east'),(-4274,'west')):
            for z in (2264,2266):
                self.piece((x,73,z),'spruce_stairs',facing=f,half='bottom',shape='straight',waterlogged='false')
        self.sign_at((-4274,75,2269),'north',['Кабель и металл','Ремонтный запас'])

    def validate_revision(self):
        for p in self.cab_standing:assert self.clear_person(*p),('Cab standing headroom',p)
        for z in (2222,2223,2235,2236):
            for x in range(-4310,-4226):assert self.clear_person(x,73,z),('Nave route',x,z)
        for key,(_,a,b,z1,z2,door) in ROOMS.items():
            for x in (door,door+1):assert self.clear_person(x,73,2219 if z1<2230 else 2239),('Room portal',key,x)
        # All authored object approaches must connect to the hall on the level
        # floor. Tall equipment is checked conservatively as occupied cells.
        walk=set()
        for x,z in itertools.product(range(-4310,-4226),range(2209,2271)):
            floor=self.name((x,72,z))
            if floor in AIR or floor.endswith('_slab') or floor.startswith('framedblocks:'):continue
            if self.clear_person(x,73,z):walk.add((x,z))
        seen={(-4228,2223)};q=deque(seen)
        while q:
            x,z=q.popleft()
            for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if p in walk and p not in seen:seen.add(p);q.append(p)
        assert all((x,z) in seen for x,y,z in self.new_targets),('Equipment approach',[(x,y,z) for x,y,z in self.new_targets if (x,z) not in seen])
        return dict(ground_cells_connected=len(seen),equipment_approaches=len(self.new_targets),
                    rooms=8,main_routes='two parallel lanes on each nave side',game_tested=False)

    def build(self):
        self.view.block((-4252,74,2231))
        chest=copy.deepcopy(self.view.entities.get((-4252,74,2231)))
        assert chest and get(chest,'id')=='minecraft:trapped_chest'
        self.remove_props()
        self.locomotive(-4271,2231,'cyan_wool','Тепловоз в ремонтном пролёте',True)
        self.locomotive(-4334,2227,'light_blue_wool','Тепловоз перед западными воротами')
        self.part='Хранение выданного инструмента'
        p=(-4292,73,2244)
        self.piece(p,'trapped_chest',facing='west',type='single',waterlogged='false')
        for k,v in zip(('x','y','z'),p):chest[k]=(3,v)
        self.bes[p]=chest
        self.equipment()
        self.validation=self.validate_revision()
        return self


def run(apply=False,cab_access=False):
    with locked(WORLD):
        source=WORLD/'region/r.-9.4.mca'
        assert digest(source)==(CAB_SURVEY_SHA if cab_access else SURVEY_SHA),'World differs from surveyed depot revision; resurvey before applying'
        before=manifest(WORLD)
        if cab_access:
            plan=Revision(WorldView(WORLD))
            plan.locomotive(-4271,2231,'cyan_wool','Тепловоз в ремонтном пролёте',True)
            plan.locomotive(-4334,2227,'light_blue_wool','Тепловоз перед западными воротами')
            plan.validation=plan.validate_revision()
        else:
            plan=Revision(WorldView(WORLD)).build()
        for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
        with tempfile.TemporaryDirectory(prefix='depot-revision-stage-',dir=BACKUPS) as tmp:
            stage=Path(tmp);paths,chunks=stage_plan(plan,stage)
            halo=add_light_halo(plan,stage,paths,chunks)
            original={p:digest(Path(p)) for p in paths};staged={p:digest(stage/Path(p).name) for p in paths}
            report=dict(world=str(WORLD),cells=len(plan.edits),block_chunks=len(chunks),light_only_chunks=len(halo),
                        removed_props=plan.removed_props,objects=plan.objects,trains=plan.train_geometry,
                        validation=plan.validation,applied=False,game_tested=False,template_updated=False,
                        phase='cab-access-finish' if cab_access else 'objects-and-trains')
            assert manifest(WORLD)==before
            print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in report.items() if k not in ('objects','removed_props')},ensure_ascii=True),flush=True)
            if not apply:return
            backup=BACKUPS/datetime.now().strftime('svalka-depot-objects-%Y%m%d-%H%M%S')
            backup.mkdir();(backup/'region').mkdir()
            for p in paths:
                assert digest(Path(p))==hashlib.sha256(plan.view.regions[Path(p)]).hexdigest()
                shutil.copy2(p,backup/'region'/Path(p).name)
                assert digest(backup/'region'/Path(p).name)==original[p]
            journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            report.update(backup=str(backup),original_sha256=original,final_sha256=staged,world_files_before=before)
            path=backup/'report.json';path.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
            replaced=[]
            try:
                assert manifest(WORLD)==before
                for p in paths:atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                assert all(digest(Path(p))==sha for p,sha in staged.items())
                live=WorldView(WORLD)
                for p,b in plan.edits.items():
                    assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),('Live mismatch',p)
                expected=dict(before);expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in staged.items()})
                assert manifest(WORLD)==expected
                report.update(applied=True,unchanged_world_files_verified=len(before)-len(paths))
                path.write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding='utf-8')
            except BaseException:
                for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD)==before
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in report.items() if k not in ('world_files_before','objects','removed_props')},ensure_ascii=True),flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    parser.add_argument('--cab-access',action='store_true',help='Guarded final cab clearance pass')
    args=parser.parse_args();run(args.apply,args.cab_access)
