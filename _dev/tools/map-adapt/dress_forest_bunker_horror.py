"""Dress relocated B-12 with 'The Fifth Voice': static bodies, clues and books.

Offline only. Dry-run unless --apply; exclusive world lock, staged verification,
exact rollback journal and SHA-256 backups. No game launch or mod changes.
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

from dress_agroprom import AIR, HORIZONTAL, WorldView, state, stage_plan, digest, unpacked_position
from dress_nii_offices import intersects
from rework_military_bunker import Bunker, WORLD, world_hashes
from relocate_forest_bunker import point, geom, OPPOSITE, BACKUPS
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import read_chunk_from_region
from nbtlib import get, read_nbt, write_nbt

BASE = BACKUPS/'forest-bunker-move-20261019T081256Z'
SURVEY_SHA256 = 'a49622be4b356a1c6a200f76a73806743858104af69c0f102e330eeb7e0233d0'
BOOKS = [
    dict(id='radio',title='Б-12. Журнал связи',author='Радист В. Круглов',pages=[
        'РЕЗЕРВНЫЙ УЗЕЛ Б-12\nЖурнал дежурного радиста\n\n03:06. В смене четверо: Лебедев, Грач, Савин и я. Проверка связи штатная.\n\n03:11. На резервном канале кто-то вызывает наш позывной. Голос мой. Передатчик в этот момент выключен.',
        '03:14. Голос перечислил нас по фамилиям. Потом назвал пятую. Лебедев вырвал страницу из списка.\n\n03:17. Савин велел не отвечать. Мы молчим. Из приёмника слышно, как я прошу открыть запасной люк.\n\nЯ ещё не подходил к люку.',
        '03:17. Отключили антенну.\n\n03:17. Сняли питание.\n\n03:17. Он всё равно отвечает.\n\nЕсли найдёте журнал — не называйте себя. Не подтверждайте приём.\n\nНас было четверо.'
    ]),
    dict(id='power',title='Б-12. Дизельная',author='Техник по прозвищу Грач',pages=[
        '03:12. Обрывов нет. Топливо чистое. Генератор остановлен вручную по приказу старшего.\n\nРазъединил питание аппаратной. Положил аккумулятор на верстак. Круглов говорит, что голос стал ближе.\n\nНа кабеле напряжения нет.',
        '03:16. Три удара в вентиляционной шахте. Потом ещё три.\n\nСверху звал Лебедев. Но Лебедев стоял у двери дизельной и слушал вместе со мной.\n\nЯ закрыл заслонку. Ничего не изменилось.',
        '03:17. Свет погас. Аварийные лампы ещё держатся.\n\nНа пульте снова мой голос. Он говорит, что я уже открыл люк.\n\nЯ не открывал.\n\nНЕ ОТКРЫВАЙТЕ ПО ГОЛОСУ.'
    ]),
    dict(id='medical',title='Б-12. Записи Савина',author='Фельдшер А. Савин',pages=[
        '03:15. У Круглова кровь из носа и ушей. Грач слышит стук даже в наушниках. Запаха гари нет. Фильтры исправны.\n\nПеревёл Круглова к койкам. Он просил выключить голос у него в голове.\n\nДал перевязочный пакет. Не помогло.',
        '03:17. Круглов умер. Лебедев ушёл проверять люк и не вернулся. Его рюкзак остался в коридоре.\n\nНашёл Грача у генератора.\n\nЯ снова услышал Круглова из аппаратной. Он просил не оставлять его одного.',
        '03:17. Я один.\n\nВ комнате связи кто-то сидит спиной ко мне.\n\nДверь не открывалась.\n\nЕсли это читает новая смена: списки не проверять вслух. На перекличку не отвечать.\n\nПусть думает, что здесь пусто.'
    ]),
]


class HorrorPlan(Bunker):
    def __init__(self,view):
        super().__init__(view)
        self.layout=json.loads((BASE/'layout.json').read_text())
        self.cards=copy.deepcopy(self.layout['furniture'])
        self.rooms=copy.deepcopy(self.layout['rooms'])
        self.targets=[(r['target'],tuple(r['points'][-1])) for r in self.layout['routes']]
        self.native=[];self.decals=[];self.lights=[];self.removed=[]
        for a in self.cards:
            p=tuple(a['pos'])
            assert view.block(p)==state('zcraft_decorations:'+a['id'],facing=a['facing']),('Furniture changed',p)
            self.boxes.extend((b,a['id'],p) for b in self.visual_boxes(a['id'],p,a['facing']))

    def put(self,p,b,entity=None):
        x,y,z=p
        assert -5554<=x<=-5522 and 65<=y<=69 and 2766<=z<=2793,('Outside bunker interior',p)
        old=self.view.block(p);oldbe=self.view.entities.get(p)
        # Existing changes must be one of the explicitly inventoried chair,
        # sign or ceiling lamp edits; new objects otherwise occupy empty cells.
        if get(old,'Name') not in AIR:
            assert p in self.allowed_existing,('Protected existing cell',p,get(old,'Name'))
        if oldbe:assert p in self.allowed_existing,('Protected existing entity',p)
        self.edits[p]=copy.deepcopy(b);self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def local(self,x,y,z,name,**props):
        self.put(point((x,y,z)),state(name,**props))

    def object(self,name,p,facing='north',**kw):
        self.decor(name,point(p),OPPOSITE[facing],**kw)

    def note(self,p,facing,lines):
        q=point(p);self.sign(q,OPPOSITE[facing],lines)
        be=self.bes[q]
        for side in ('front_text','back_text'):get(be,side)['color']=(8,'red')

    def remove_chair(self,p):
        p=point(p);a=next(a for a in self.cards if tuple(a['pos'])==p)
        assert a['id']=='sfz_dengzi'
        for d in a['collision_cells']:
            q=tuple(p[i]+d[i] for i in range(3))
            if q[1]<65:continue
            self.allowed_existing.add(q);self.put(q,state('air'))
        self.cards.remove(a)
        self.boxes=[v for v in self.boxes if v[2]!=p]
        self.removed.append(a)

    def archive(self,p,facing,index,use):
        p=point(p);facing=OPPOSITE[facing];book=BOOKS[index]
        assert self.name((p[0],p[1]-1,p[2]))=='minecraft:smooth_stone'
        tag=dict(title=(8,book['title']),author=(8,book['author']),resolved=(1,1),generation=(3,0),
                 pages=(9,(8,[json.dumps({'text':v},ensure_ascii=False) for v in book['pages']])))
        item=dict(Slot=(1,0),id=(8,'minecraft:written_book'),Count=(1,1),tag=(10,tag))
        be=dict(id=(8,'minecraft:barrel'),x=(3,p[0]),y=(3,p[1]),z=(3,p[2]),
                CustomName=(8,json.dumps({'text':book['title']},ensure_ascii=False)),Items=(9,(10,[item])))
        self.put(p,state('barrel',facing=facing,open='false'),be)
        self.native.append(dict(id='minecraft:barrel',pos=p,role='Readable '+book['id']+' log',title=book['title']))
        self.targets.append((book['title'],geom(use)))

    def decal(self,name,p,facing='north'):
        p=point(p);facing=OPPOSITE[facing]
        variant=json.loads(self.jar.read('assets/zcraft_decorations/blockstates/'+name+'.json'))['variants']['facing='+facing]
        model=self.model(variant['model'])
        assert len(model['elements'])==1
        e=model['elements'][0]
        assert e['from']==[0,.1,0] and e['to']==[16,.1,16],('Unknown decal geometry',name)
        assert self.name((p[0],p[1]-1,p[2]))=='minecraft:smooth_stone'
        shape=self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        assert set(shape['shapes'])=={'0'}
        self.put(p,state('zcraft_decorations:'+name,facing=facing))
        self.decals.append(dict(id=name,pos=p,facing=facing,visual_y=p[1]+.1/16,
                               support=(p[0],p[1]-1,p[2]),source='Installed planar model at 0.1/16 above floor'))

    def build(self):
        self.allowed_existing=set()
        self.remove_chair((-5206,57,2411))
        # Replace three generic wall captions with fragments of the last shift.
        for p in [(-5208,59,2418),(-5223,59,2425),(-5197,59,2423)]:self.allowed_existing.add(point(p))
        self.note((-5208,59,2418),'east',['03:17 / ПРИЁМ','АНТЕННА СНЯТА','ОН ВСЁ ЕЩЁ','ОТВЕЧАЕТ'])
        self.note((-5223,59,2425),'west',['ПИТАНИЕ СНЯТО','КАБЕЛЬ РАЗОМКНУТ','НЕ ОТКРЫВАТЬ','ПО ГОЛОСУ'])
        self.note((-5197,59,2423),'west',['В СМЕНЕ ЧЕТВЕРО','В ЭФИРЕ ПЯТЫЙ','НЕ НАЗЫВАЙТЕ','СВОЁ ИМЯ'])
        self.note((-5214,59,2410),'east',['НЕ ОТВЕЧАЙТЕ','ЕСЛИ ЗОВУТ','ВАШИМ ГОЛОСОМ','Б-12 / 03:17'])
        # A displaced operator chair and bodies belong to distinct final actions.
        self.object('sfz_daoxiadehongdengzi',(-5206,57,2412),'west',role='Operator stood up abruptly',
                    group='abandoned radio seat',floor_tolerance=.016)
        # Native models have authored 1.25 cm/2.27 cm floor clearances; preserve
        # those known offsets explicitly rather than using clipping floor poses.
        self.object('sfz_siren_8',(-5225,57,2415),'north',role='Dead radioman moved to sleeping area for first aid',
                    group='failed treatment',floor_tolerance=.013)
        self.object('sfz_dishangyiliaobao',(-5222,57,2416),'west',role='Opened treatment kit beside the radioman',group='failed treatment')
        self.object('sfz_siren_9',(-5225,57,2427),'east',role='Technician collapsed while checking the disconnected generator',
                    group='generator shutdown',floor_tolerance=.013)
        self.object('sfz_siren_3',(-5203,57,2415),'south',role='Third body in the place described by the medic',
                    group='unknown listener at radio post',floor_tolerance=.023)
        self.object('sfz_dengshanbao',(-5214,57,2418),'north',role='Missing shift leader left his evacuation bag',group='missing fourth man')
        self.object('sfz_dianping',(-5227,58,2432),'north',role='Disconnected battery beside the technician tools',group='generator shutdown',tabletop=True)
        self.object('sfz_wenjian_34',(-5203,58,2410),'south',role='Torn shift list left on the console',group='radio evidence',tabletop=True)
        # Three finite written records can be opened and taken through vanilla NBT.
        self.archive((-5197,57,2413),'west',0,(-5198.5,57,2413.5))
        self.archive((-5223,57,2432),'north',1,(-5223.5,57,2430.5))
        self.archive((-5197,57,2426),'west',2,(-5198.5,57,2426.5))
        # Local, restrained blood traces, tied to the failed medical intervention.
        self.decal('sfz_dishangxueye',(-5223,57,2414))
        self.decal('sfz_dishangxueye_2',(-5204,57,2414),'east')
        self.decal('sfz_dishangxueye_4',(-5224,57,2429),'south')
        # Dark ceiling panels signify the shut-down supply. Retain route lights.
        for label,room in self.rooms.items():
            x0,_,z0,x1,_,z1=room['bounds']
            lights=[(x,68,z) for x in range(x0,x1+1) for z in range(z0,z1+1)
                    if self.name((x,68,z))=='minecraft:sea_lantern']
            for i,p in enumerate(sorted(lights)):
                if i%3!=0:
                    self.allowed_existing.add(p);self.put(p,state('polished_andesite'));self.lights.append(p)
        for p,facing in [((-5210,59,2419),'west'),((-5214,59,2429),'east'),((-5223,59,2429),'west'),((-5208,59,2424),'east')]:
            q=point(p);self.put(q,state('redstone_wall_torch',facing=OPPOSITE[facing],lit='true'))
        self.validate_access()
        surveyed=[[p,self.view.block(p),self.view.entities.get(p)] for p in sorted(self.edits)]
        fingerprint=hashlib.sha256(json.dumps(surveyed,sort_keys=True).encode()).hexdigest()
        assert fingerprint==SURVEY_SHA256,('Survey fingerprint',fingerprint)
        return self

    def validate_access(self):
        collision={}
        for a in self.cards:
            shape=self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            for k,boxes in shape['shapes'].items():
                d=unpacked_position(k);q=tuple(a['pos'][i]+d[i] for i in range(3))
                collision[q]=[tuple(b[i]+q[i%3] for i in range(6)) for b in boxes]
        for a in self.decals:
            shape=self.shapes[f"{a['id']}|{HORIZONTAL[a['facing']]}|FULL"]
            q=a['pos'];collision[q]=[tuple(b[i]+q[i%3] for i in range(6)) for b in shape['shapes']['0']]
        # Wall fixtures are shallow, at head height outside the clear centreline.
        collision.update(self.special)
        def clear(q):
            x,z=q[0]/2,q[1]/2;box=(x-.4,65,z-.4,x+.4,66.9,z+.4)
            for xx in range(math.floor(x-.4+1e-5),math.ceil(x+.4-1e-5)):
                for zz in range(math.floor(z-.4+1e-5),math.ceil(z+.4-1e-5)):
                    if self.name((xx,64,zz))!='minecraft:smooth_stone':return False
                    for yy in (65,66):
                        p=(xx,yy,zz)
                        if p in collision:
                            if any(intersects(box,b) for b in collision[p]):return False
                        elif self.name(p) not in AIR:return False
            return True
        start=geom((-5211.5,57,2409.5));start=(round(start[0]*2),round(start[2]*2))
        targets={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in self.targets}
        assert clear(start),'Lower entry landing obstructed'
        todo=deque([start]);seen={start};parent={}
        while todo and not targets.keys()<=seen:
            q=todo.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                n=q[0]+dx,q[1]+dz
                if -5554*2<n[0]<-5522*2 and 2766*2<n[1]<2794*2 and n not in seen and clear(n):
                    seen.add(n);parent[n]=q;todo.append(n)
        assert targets.keys()<=seen,('Obstructed approach',[(targets[q],q) for q in targets.keys()-seen])
        self.routes=[]
        for q,label in targets.items():
            path=[q]
            while path[-1]!=start:path.append(parent[path[-1]])
            self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,65,z/2) for x,z in reversed(path)]))
        behind={'north':(0,0,1),'south':(0,0,-1),'east':(-1,0,0),'west':(1,0,0)}
        for p,b in self.edits.items():
            if not (get(b,'Name').endswith('_wall_sign') or get(b,'Name')=='minecraft:redstone_wall_torch'):continue
            d=behind[get(get(b,'Properties'),'facing')];q=tuple(p[i]+d[i] for i in range(3))
            assert self.name(q) in {'minecraft:stone_bricks','minecraft:gray_terracotta'},('Unsupported fixture',p,q,self.name(q))


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            original=world_hashes(WORLD)
            base=json.loads((BASE/'report.json').read_text())
            assert all(digest(Path(p))==s for p,s in base['final_sha256'].items()),'World differs from relocated bunker receipt; resurvey first'
            plan=HorrorPlan(WorldView(WORLD)).build()
            for key in plan.view.roots:
                raw=read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])],*key)[0]
                assert write_nbt(*read_nbt(raw))==raw
            with tempfile.TemporaryDirectory(prefix='forest-horror-stage-',dir=BACKUPS) as folder:
                stage=Path(folder);paths,chunks=stage_plan(plan,stage);halo=add_light_halo(plan,stage,paths,chunks)
                summary=dict(world=str(WORLD),story='Пятый голос',entrance=[-5538,80,2810],cells=len(plan.edits),
                    bodies=3,readable_books=len(BOOKS),added_props=len(plan.anchors),blood_decals=len(plan.decals),
                    disabled_ceiling_lights=len(plan.lights),routes=len(plan.routes),block_chunks=len(chunks),
                    light_only_chunks=len(halo),regions=sorted(paths),applied=False,game_tested=False)
                assert world_hashes(WORLD)==original
                if not apply:print('HORROR_DRY_RUN_VERIFIED',json.dumps(summary));return summary
                backup=BACKUPS/('forest-bunker-horror-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                old_sha={p:digest(Path(p)) for p in paths};new_sha={p:digest(stage/Path(p).name) for p in paths}
                for p in paths:
                    path=Path(p);assert path.read_bytes()==plan.view.regions[path]
                    target=backup/'region'/path.name;target.parent.mkdir(exist_ok=True);shutil.copy2(path,target);assert digest(target)==old_sha[p]
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p),operation='destination') for p,b in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                layout=dict(plan.layout,furniture=plan.cards,routes=plan.routes,story='Пятый голос',books=BOOKS,construction_backup=str(BASE),
                            added_objects=plan.anchors,decals=plan.decals,native=plan.native,removed=plan.removed)
                (backup/'layout.json').write_text(json.dumps(layout,indent=2),encoding='utf-8')
                summary.update(backup=str(backup),original_sha256=old_sha,final_sha256=new_sha,world_files_before=original)
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    assert world_hashes(WORLD)==original
                    for p in sorted(paths):
                        assert digest(Path(p))==old_sha[p];os.replace(stage/Path(p).name,p);replaced.append(p)
                    live=WorldView(WORLD)
                    for p,b in plan.edits.items():assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),p
                    after=world_hashes(WORLD);changed={str(Path(p).relative_to(WORLD)) for p in paths}
                    assert after.keys()==original.keys() and all(after[k]==s for k,s in original.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for p in replaced:
                        path=Path(p);fd,tmp=tempfile.mkstemp(prefix='.forest-horror-rollback-',dir=path.parent);os.close(fd)
                        try:shutil.copy2(backup/'region'/path.name,tmp);os.replace(tmp,path)
                        finally:
                            if Path(tmp).exists():Path(tmp).unlink()
                        assert digest(path)==old_sha[p]
                    raise
                print('HORROR_APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='world_files_before'}));return summary
        finally:lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--apply',action='store_true');run(p.parse_args().apply)
