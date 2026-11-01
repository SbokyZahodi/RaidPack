"""Furnish only the two inhabited NII floors, Y=74/78, in projecty-world.

Offline, dry-run by default. Reuses the locked, staged region transaction;
never launches Minecraft. Technical basement and character template are kept.
"""
from __future__ import annotations

import argparse
import copy
import itertools
import math
from collections import deque
from functools import lru_cache

from add_bunker_loot import run
from dress_agroprom import AIR, HORIZONTAL, DIRECTION, state, packed_position, unpacked_position
from dress_nii_offices import intersects
from rework_military_bunker import Bunker
from nbtlib import get

PREFIX = 'projecty-nii-staff-office-'
EPS = 1e-5


class StaffOffice(Bunker):
    def __init__(self, view):
        super().__init__(view)
        self.collision = {}
        self.rooms = {
            'first': dict(floor=74, bounds=[-5071,74,2370,-5053,77,2382],
                          activities=['Приём посетителей', 'Обработка документов', 'Картотека'],
                          condition='Поспешный уход: бумаги у хранения и рабочих мест',
                          clean_areas='Двухметровый северный маршрут, площадки лестницы и места человека'),
            'second': dict(floor=78, bounds=[-5071,78,2370,-5053,81,2382],
                           activities=['Работа научной группы', 'Руководитель', 'Обсуждение отчётов'],
                           condition='Покинутое бюро: папки, портфель и локальный бумажный беспорядок',
                           clean_areas='Вход, подход к лестнице, проход вдоль восточной стороны лестницы'),
        }
        # Identity checks distinguish the inhabited floors from the old basement plan.
        for y in (74,78):
            assert view.block((-5072,y,2373)) == state('green_wool')
            assert view.block((-5067,y-1,2371)) == state('smooth_stone_slab',type='top',waterlogged='false')
        assert get(view.block((-5064,71,2369)), 'Name') == 'minecraft:command_block'
        # Existing chest and stair structure are retained as data and obstacles.
        assert get(view.block((-5063,74,2377)), 'Name') == 'minecraft:chest'

    def put(self, p, block, entity=None):
        x,y,z=p
        assert -5071<=x<=-5054 and 2370<=z<=2381 and y in (74,75,76,78,79,80), ('Outside office',p)
        assert get(self.view.block(p),'Name') in AIR and p not in self.view.entities, ('Protected existing cell',p)
        assert p not in self.edits, ('Shared anchor/proxy cell',p)
        self.edits[p]=block
        if entity:self.bes[p]=copy.deepcopy(entity)

    def floor_top(self, p):
        b=self.current(p); n=get(b,'Name')
        if n in {'minecraft:quartz_block','minecraft:green_wool','minecraft:cobblestone',
                 'minecraft:stone','minecraft:andesite','minecraft:cracked_stone_bricks'}:return p[1]+1
        if n=='minecraft:smooth_stone_slab':
            return p[1]+(.5 if get(get(b,'Properties',{}),'type')=='bottom' else 1)
        return None

    def existing_geometry(self, p):
        """Architecture snapshot; selective revisions may mask removed decor."""
        return self.view.block(p)

    def item(self, name, p, facing='north', *, role, group, use=None, wall=None, tabletop=False):
        boxes=self.visual_boxes(name,p,facing)
        bottom=min(b[1] for b in boxes)
        tolerance=.008
        supports=[]
        # Existing architecture is conservatively treated as full occupied cells.
        # Planned decor is checked by individual visible parts and cached collision parts.
        for b in boxes:
            for q in itertools.product(*(range(math.floor(b[i]+EPS),math.ceil(b[i+3]-EPS)) for i in range(3))):
                if get(self.existing_geometry(q),'Name') in AIR:continue
                cell=(*q,q[0]+1,q[1]+1,q[2]+1)
                penetration=min(min(b[i+3],cell[i+3])-max(b[i],cell[i]) for i in range(3))
                assert penetration<=tolerance, ('Existing architecture overlap',name,p,q,penetration)
            for other,on,op in self.boxes:
                assert not intersects(b,other), ('Visible overlap',name,p,on,op)
        assert abs(bottom-p[1])<=tolerance, ('Unsupported model height',name,p,bottom)
        lowest=[b for b in boxes if abs(b[1]-bottom)<.01]
        for b in lowest:
            if tabletop:
                # Require one actual horizontal tabletop element to cover each base part.
                support=[(o,on,op) for o,on,op in self.boxes if abs(o[4]-bottom)<.008
                         and o[0]<=b[0]+EPS and o[3]>=b[3]-EPS and o[2]<=b[2]+EPS and o[5]>=b[5]-EPS]
                assert support, ('No tabletop under base',name,p,b)
                supports.extend(op for _,_,op in support)
            else:
                for x,z in itertools.product(range(math.floor(b[0]+EPS),math.ceil(b[3]-EPS)),
                                             range(math.floor(b[2]+EPS),math.ceil(b[5]-EPS))):
                    q=(x,p[1]-1,z)
                    assert self.floor_top(q)==p[1], ('No full floor contact',name,p,q)
                    supports.append(q)
        shape=self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        cells={unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}
        # Furniture does not change light opacity: installed non-full anchor shapes
        # and transparent proxies. The transaction nevertheless invalidates light/heightmaps.
        for d in cells:
            q=tuple(p[i]+d[i] for i in range(3))
            assert get(self.current(q),'Name') in AIR, ('Occupied required cell',name,p,q)
            if q==p:self.put(q,state('zcraft_decorations:'+name,facing=facing))
            else:self.put(q,state('zcraft_decorations:collision_proxy'),dict(
                id=(8,'zcraft_decorations:collision_proxy'),x=(3,q[0]),y=(3,q[1]),z=(3,q[2]),
                Origin=(4,packed_position(p)),BlockName=(8,name),Facing=(1,DIRECTION[facing])))
        for k,parts in shape['shapes'].items():
            d=unpacked_position(k);q=tuple(p[i]+d[i] for i in range(3))
            actual=[tuple(b[i]+q[i%3] for i in range(6)) for b in parts]
            for b in actual:
                for other in self.collision.get(q,[]):
                    assert not intersects(b,other), ('Collision shape overlap',name,p,q)
            self.collision.setdefault(q,[]).extend(actual)
        bounds=[min(b[i] for b in boxes) for i in range(3)]+[max(b[i+3] for b in boxes) for i in range(3)]
        gap=None
        if wall:
            axis,plane,side=wall
            gap=abs(bounds[axis if side=='min' else axis+3]-plane)
            assert gap<=.18 if name=='sfz_hongsedengzi' else gap<=.008, ('Wall gap',name,p,gap)
        # Front directions are measured from handles, keyboards and chair backs.
        front=({'north':'south','south':'north','east':'west','west':'east'}[facing]
               if name=='sfz_wenjiangui' else facing)
        card=dict(id=name,pos=p,facing=facing,front=front,role=role,group=group,use=use,
                  visible_bounds=bounds,wall=wall,wall_gap=gap,support=sorted(set(supports)),
                  collision_cells=sorted(cells),fingerprint=shape['fingerprint'],tabletop=tabletop,
                  source='Installed model parts, keyboard/handle/back geometry and FULL shape cache',
                  precision='Element AABBs; rotated elements conservative; game interactions untested')
        self.cards.append(card);self.anchors.append(card)
        self.boxes.extend((b,name,p) for b in boxes)
        if use:self.targets.append((group+' / '+role,use))

    def desk(self,x,y,z,facing,group):
        dx=2 if facing=='east' else -2
        chair=(x+dx,y,z)
        self.item('dian_nao_zhuo',(x,y,z),facing,role='Стол с компьютером и бумагами',group=group)
        self.item('sfz_dengzi',chair,'west' if facing=='east' else 'east',
                  role='Сесть к клавиатуре',group=group,use=(chair[0]+.5,y,z-1))

    def build(self):
        # First floor: visitors enter from the west, distribute along the north
        # strip, and approach reception without entering an employee chair space.
        self.desk(-5066,74,2373,'east','1 этаж: приёмная')
        for z in (2373,2375):
            self.item('sfz_hongsedengzi',(-5071,74,z),'east',role='Ожидать приёма',group='1 этаж: ожидание',
                      wall=(0,-5071,'min'),use=(-5069.5,74,z+.5))
        self.item('sfz_wenjiangui',(-5069,74,2375),'south',role='Журналы регистрации',group='1 этаж: приёмная',
                  wall=(2,2376,'max'),use=(-5068.5,74,2374))
        for z in (2373,2378):self.desk(-5055,74,z,'west','1 этаж: сотрудник '+str(z))
        for x in (-5059,-5058):
            self.item('sfz_wenjiangui',(x,74,2381),'south',role='Получить папку из картотеки',group='1 этаж: архив отдела',
                      wall=(2,2382,'max'),use=(x+.5,74,2380))
        self.item('sfz_huojiaman',(-5054,74,2381),'west',role='Коробки и текущие дела',group='1 этаж: архив отдела',
                  wall=(0,-5053,'max'),use=(-5055,74,2381.5))
        self.item('sfz_wenjiangui',(-5054,74,2375),'east',role='Документы сотрудников',group='1 этаж: рабочее хранение',
                  wall=(0,-5053,'max'),use=(-5055.5,74,2375.5))
        self.item('sfz_lajitong',(-5062,74,2374),role='Урна общего бюро',group='1 этаж: приёмная')

        # Second floor: two researcher desks, director's workstation and a
        # report table with four chairs, approached from the west of the table.
        for x in (-5070,-5065):self.desk(x,78,2373,'east','2 этаж: научная группа '+str(x))
        self.item('sfz_wenjiangui',(-5071,78,2375),'west',role='Рабочие материалы группы',group='2 этаж: научная группа',
                  wall=(0,-5071,'min'),use=(-5069.5,78,2375.5))
        self.desk(-5055,78,2373,'west','2 этаж: руководитель')
        self.item('sfz_wenjiangui',(-5054,78,2370),'east',role='Документы руководителя',group='2 этаж: руководитель',
                  wall=(0,-5053,'max'),use=(-5055.5,78,2370.5))
        self.item('sfz_zmzhuozi',(-5056,78,2378),role='Разложить отчёты для обсуждения',group='2 этаж: совещание',use=(-5058,78,2378.5))
        for x,z,f in [(-5057,2376,'south'),(-5055,2376,'south'),(-5057,2380,'north'),(-5055,2380,'north')]:
            self.item('sfz_dengzi',(x,78,z),f,role='Обсудить результаты за столом',group='2 этаж: совещание',
                      use=(x-.5,78,z+.5))
        for x,n in [(-5057,'sfz_wenjian_34'),(-5056,'sfz_gongwenbao'),(-5055,'sfz_wenjian_35')]:
            self.item(n,(x,79,2378),role='Материалы на столе совещаний',group='2 этаж: совещание',tabletop=True)
        for x in (-5060,-5059):
            self.item('sfz_wenjiangui',(x,78,2381),'south',role='Хранение отчётов группы',group='2 этаж: архив отчётов',
                      wall=(2,2382,'max'),use=(x+.5,78,2380))
        self.item('sfz_lajitong',(-5061,78,2373),role='Урна научного бюро',group='2 этаж: научная группа')

        # Floor dressing: several sourced clusters on each floor. Their density
        # is deliberately local; circulation and working positions stay clean.
        litter=[
            (74,-5068,2375,'sfz_wenjian_33','Приёмная: листы рядом с журналами'),
            (74,-5067,2375,'sfz_wenjian_35','Приёмная: бумаги у рабочего стола'),
            (74,-5062,2373,'sfz_laji_4','Приёмная: упаковка возле урны'),
            (74,-5054,2374,'sfz_wenjian_33','Сотрудники: бумаги у торца стола'),
            (74,-5054,2377,'sfz_wenjian_35','Сотрудники: черновик у рабочего места'),
            (74,-5060,2381,'sfz_wenjian_34','Архив: разобранные папки сбоку от ряда'),
            (74,-5060,2380,'sfz_wenjian_33','Архив: след разбора папок'),
            (78,-5071,2372,'sfz_wenjian_35','Научная группа: листы у стены рабочего бюро'),
            (78,-5067,2375,'sfz_wenjian_33','Научная группа: край разбора дел'),
            (78,-5066,2374,'sfz_wenjian_33','Научная группа: черновики сбоку от стола'),
            (78,-5061,2374,'sfz_laji_4','Научная группа: упаковка у урны'),
            (78,-5054,2374,'sfz_wenjian_35','Руководитель: листы у края стола'),
            (78,-5054,2381,'sfz_wenjian_33','Совещание: оставленные черновики'),
            (78,-5058,2381,'sfz_wenjian_35','Архив отчётов: листы сбоку от ряда'),
        ]
        for y,x,z,n,g in litter:self.item(n,(x,y,z),role='Локальный напольный беспорядок',group=g)
        self.sign((-5069,76,2370),'south',['НИИ / ПРИЁМНАЯ','Регистрация','Рабочие кабинеты →','Этаж 1'])
        self.sign((-5069,80,2370),'south',['НИИ / НАУЧНОЕ БЮРО','Сотрудники','Совещания →','Этаж 2'])
        self.validate()
        self.features.update(workstations=6,meeting_seats=4,waiting_seats=2,floor_litter=len(litter),
                             technical_basement_preserved=True,existing_chest_preserved=True,
                             north_route_width=2,game_tested=False)
        return self

    def validate(self):
        # Check a swept 0.8 x 1.9 prism at half-block intervals on each flat
        # floor. Stair flights are retained, their approach endpoints checked.
        for floor in (74,78):
            @lru_cache(None)
            def clear(q):
                x,z=q[0]/2,q[1]/2
                box=(x-.4,floor,z-.4,x+.4,floor+1.9,z+.4)
                for xx,zz in itertools.product(range(math.floor(x-.4+EPS),math.ceil(x+.4-EPS)),
                                               range(math.floor(z-.4+EPS),math.ceil(z+.4-EPS))):
                    if self.floor_top((xx,floor-1,zz))!=floor:return False
                    for yy in (floor,floor+1):
                        p=(xx,yy,zz)
                        if p in self.collision:
                            if any(intersects(box,b) for b in self.collision[p]):return False
                        elif get(self.current(p),'Name') not in AIR:return False
                return True
            # Two metres across the north lobby, including the west doorway.
            for x in range(-5070,-5058):
                for z in (2370.5,2371,2371.5):
                    assert clear((round((x+.5)*2),round(z*2))), ('North route narrowed',floor,x,z)
            start=(-5070*2+1,2371*2)
            targets=[(label,p) for label,p in self.targets if p[1]==floor]
            targets += [('Подход к лестнице',(-5063.5,74,2375))] if floor==74 else [('Выход с лестницы',(-5067.5,78,2374.5))]
            goals={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in targets}
            assert clear(start)
            seen={start};parents={};queue=deque([start])
            while queue:
                q=queue.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    n=q[0]+dx,q[1]+dz
                    if -5071*2<n[0]<-5053*2 and 2370*2<=n[1]<2382*2 and n not in seen and clear(n):
                        seen.add(n);parents[n]=q;queue.append(n)
            assert goals.keys()<=seen, ('No access',floor,[(goals[q],q) for q in goals.keys()-seen])
            for q,label in goals.items():
                path=[q]
                while path[-1]!=start:path.append(parents[path[-1]])
                self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,floor,z/2) for x,z in reversed(path)]))


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=StaffOffice,backup_prefix=PREFIX)
