"""Move NII desks to the north wall and clear both staircase fronts.

Offline selective revision of the exact previous furniture cells, dry-run by
default. Preserves all architecture and unrelated world edits, with the existing
locked/staged transaction, cell journal and checksummed region backup.
"""
from __future__ import annotations

import argparse
import copy
import itertools
import json
import math
from collections import deque
from functools import lru_cache

from add_bunker_loot import run
from dress_agroprom import AIR, HORIZONTAL, packed_position, state, unpacked_position
from dress_nii_offices import intersects
from furnish_nii_staff_office import StaffOffice, EPS
from nbtlib import get
from rework_military_bunker import BACKUPS

PREFIX='projecty-nii-stair-lobby-'
PREVIOUS=BACKUPS/'projecty-nii-staff-office-20261027T110238Z/report.json'


class StairLobby(StaffOffice):
    def __init__(self,view):
        super().__init__(view)
        previous=json.loads(PREVIOUS.read_text(encoding='utf-8'))
        self.old_cards=previous['furniture_cards']
        self.expected={}
        # Every removed proxy must belong to its recorded anchor; no region restore.
        for c in self.old_cards:
            p=tuple(c['pos'])
            assert view.block(p)==state('zcraft_decorations:'+c['id'],facing=c['facing']), ('Source anchor changed',p)
            shape=self.shapes[f"{c['id']}|{HORIZONTAL[c['facing']]}|FULL"]
            for d in {unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}:
                q=tuple(p[i]+d[i] for i in range(3))
                b=view.block(q);be=view.entities.get(q)
                if q!=p:
                    assert get(b,'Name')=='zcraft_decorations:collision_proxy'
                    assert get(be,'Origin')==packed_position(p) and get(be,'BlockName')==c['id'], ('Foreign proxy',q)
                assert q not in self.expected, ('Shared legacy cell',q)
                self.expected[q]=(copy.deepcopy(b),copy.deepcopy(be))
        self.relocations={
            # Back edge to north wall, seat facing keyboard from the south.
            (-5066,74,2373):((-5066,74,2370),'south',(2,2370,'min')),
            (-5064,74,2373):((-5066,74,2372),'north',None),
            (-5070,78,2373):((-5068,78,2370),'south',(2,2370,'min')),
            (-5068,78,2373):((-5068,78,2372),'north',None),
            (-5065,78,2373):((-5063,78,2370),'south',(2,2370,'min')),
            (-5063,78,2373):((-5063,78,2372),'north',None),
            # Bins beside east-wall workstations, never on a staircase axis.
            (-5062,74,2374):((-5054,74,2376),'north',(0,-5053,'max')),
            (-5061,78,2373):((-5054,78,2375),'north',(0,-5053,'max')),
            # Floor dressing belongs at desk edges or beside its relocated bin.
            (-5068,74,2375):((-5068,74,2370),'north',None),
            (-5067,74,2375):((-5069,74,2370),'north',None),
            (-5062,74,2373):((-5054,74,2377),'north',None),
            (-5054,74,2377):((-5054,74,2379),'north',None),
            (-5071,78,2372):((-5066,78,2370),'north',None),
            (-5067,78,2375):((-5061,78,2370),'north',None),
            (-5066,78,2374):((-5054,78,2377),'north',None),
            (-5061,78,2374):((-5054,78,2376),'north',None),
        }
        for room in self.rooms.values():
            room['clean_areas']='Свободный лестничный фронт и распределяющий холл; рабочие места вдоль стен'

    def existing_geometry(self,p):
        return state('air') if p in self.expected else self.view.block(p)

    def put(self,p,block,entity=None):
        x,y,z=p
        assert -5071<=x<=-5054 and 2370<=z<=2381 and y in (74,75,78,79), ('Outside furniture scope',p)
        old=self.view.block(p);be=self.view.entities.get(p)
        if get(old,'Name') not in AIR or be:
            assert p in self.expected and (old,be)==self.expected[p], ('Unrecorded occupied cell',p)
        if old==block and be==entity:
            self.edits.pop(p,None);self.bes.pop(p,None);return
        self.edits[p]=block;self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def build(self):
        for p in self.expected:self.put(p,state('air'))
        for c in self.old_cards:
            old=tuple(c['pos']);p,f,wall=self.relocations.get(old,(old,c['facing'],c.get('wall')))
            use=tuple(c['use']) if c.get('use') else None
            group=c['group'];role=c['role']
            if old in self.relocations:
                if c['id']=='sfz_dengzi':use=(p[0]+1.5,p[1],p[2]+.5)
                if c['id']=='sfz_lajitong':group=f'{1 if p[1]==74 else 2} этаж: урна у восточного рабочего места'
                if c['id'].startswith('sfz_wenjian_') or c['id']=='sfz_laji_4':
                    group=f'{1 if p[1]==74 else 2} этаж: локальные следы у пристенных рабочих мест'
            self.item(c['id'],p,f,role=role,group=group,use=use,wall=wall,tabletop=c['tabletop'])
        self.validate()
        self.features.update(workstations=6,meeting_seats=4,waiting_seats=2,floor_litter=14,
                             moved_desks=3,moved_chairs=3,moved_bins=2,stair_lobby_clear=True,
                             technical_basement_preserved=True,existing_chest_preserved=True)
        return self

    def validate(self):
        # Clear a whole distribution area in front of each stair, including
        # visible parts: a narrow path snaking between furniture is insufficient.
        lobbies={74:[(-5068,74,2373,-5061,76,2376)],
                 78:[(-5068,78,2373,-5061,80,2375),(-5068,78,2374,-5066,80,2376)]}
        for floor,areas in lobbies.items():
            for area in areas:
                assert not any(intersects(area,b) for b,_,_ in self.boxes), ('Furniture in staircase front',area)
                assert not any(intersects(area,b) for parts in self.collision.values() for b in parts), ('Collision in staircase front',area)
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
            start=(-5070*2+1,2371*2)
            targets=[(label,p) for label,p in self.targets if p[1]==floor]
            targets.append(('Лестничная площадка',(-5063.5,74,2375)) if floor==74
                           else ('Выход с лестницы',(-5067.5,78,2374.5)))
            goals={tuple(round(v*2) for v in (p[0],p[2])):label for label,p in targets}
            assert clear(start), ('West entry obstructed',floor)
            seen={start};parents={};queue=deque([start])
            while queue:
                q=queue.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    n=q[0]+dx,q[1]+dz
                    if -5071*2<n[0]<-5053*2 and 2370*2<=n[1]<2382*2 and n not in seen and clear(n):
                        seen.add(n);parents[n]=q;queue.append(n)
            assert goals.keys()<=seen, ('No access',floor,[(goals[q],q) for q in goals.keys()-seen])
            # Preserve two metres of distribution width immediately before stairs.
            for x in range(-5068,-5061):
                for z in (2373.5,2374,2374.5):
                    assert clear((x*2+1,round(z*2))), ('Stair distribution area obstructed',floor,x,z)
            for q,label in goals.items():
                path=[q]
                while path[-1]!=start:path.append(parents[path[-1]])
                self.routes.append(dict(target=label,prism=[.8,1.9],points=[(x/2,floor,z/2) for x,z in reversed(path)]))
        self.rooms['stair_lobbies']=dict(areas=lobbies,role='Свободный выход и распределение движения, без мебели и мусора')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=StairLobby,backup_prefix=PREFIX)
