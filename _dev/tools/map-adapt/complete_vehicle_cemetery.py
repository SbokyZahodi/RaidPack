"""Finish the four missed gold-palette trucks and seven small cars, offline.

Dry-run by default; --apply uses the locked, staged, journalled cemetery writer.
Exact survey includes all states and BlockEntity. Original terrain and the
fifteen vehicles rebuilt in the first pass are protected.
"""
from __future__ import annotations

import argparse
import hashlib
import json

from rebuild_vehicle_cemetery import Cemetery, WORLD, WorldView, cells, run, state, AIR
from nbtlib import get

TRUCKS=[(-4348,69,2536),(-4327,69,2511),(-4269,69,2542),(-4235,69,2529)]
CARS=[(-4326,69,2545),(-4307,69,2486),(-4298,69,2561),(-4277,69,2503),
      (-4257,69,2550),(-4245,70,2550),(-4217,69,2544)]
SURVEY='86c7c9d7e681992ef1c6a64048c8aaf61afda6cb9be2649528129209e57e133d'
AUDIT_BOUNDS=(-4400,-4081,66,83,2430,2689)


def specifications():
    return [dict(kind='truck',origin=p,axis='x',length=12,variant=i,
                 bounds=(p[0],p[0]+11,p[1],p[1]+4,p[2],p[2]+4)) for i,p in enumerate(TRUCKS)]+[
        dict(kind='car',origin=p,axis='z',length=7,variant=i,
             bounds=(p[0],p[0]+2,p[1]-1,p[1]+2,p[2],p[2]+6)) for i,p in enumerate(CARS)]


def survey(view):
    points=sorted({p for s in specifications() for p in cells(s['bounds'])})
    return hashlib.sha256(json.dumps([[p,view.block(p),view.entities.get(p)] for p in points],sort_keys=True).encode()).hexdigest()


def legacy_audit(view, edits=None):
    edits={} if edits is None else edits
    markers=[];gold=[]
    for p in cells(AUDIT_BOUNDS):
        name=get(edits.get(p,view.block(p)),'Name')
        if name=='minecraft:melon':markers.append(p)
        if name=='minecraft:gold_block':gold.append(p)
    return dict(bounds=AUDIT_BOUNDS,legacy_wheel_positions=markers,legacy_gold_body_positions=gold)


class Completion(Cemetery):
    def __init__(self,view):
        super().__init__(view)
        self.allowed={p for s in specifications() for p in cells(s['bounds'])}

    def small_car(self,index):
        paint=('green_wool','cyan_wool','brown_wool','gray_terracotta')[index%4]
        for u in range(7):
            self.top(u,0,1,'gray_wool',(6,)*4,down=True,role='small car chassis')
            for v in range(3):
                if u in (0,6):self.top(u,1,v,'iron_block',(3,)*4,role='thin car bumper')
                elif u in (1,5):self.top(u,1,v,paint,(9,9,12,12) if u==1 else (12,12,9,9),role='sloping hood and trunk')
                elif v in (0,2):
                    if u in (2,4):self.panel(u,1,v,paint,'left' if v==0 else 'right',3,'remaining car window pillar')
                    else:self.top(u,1,v,paint,(5,)*4,role='low door below missing window')
                elif u in (2,4):
                    face='south' if u==2 else 'north'
                    self.part(u,1,v,'gray_stained_glass',face,(8,16,16,8),'inclined car windshield')
                else:self.top(u,1,v,'brown_wool',(4,)*4,role='exposed passenger seat')
                if u in (2,3,4):
                    ds=(2,7,7,2) if v==0 else (7,2,2,7) if v==2 else (7,)*4
                    self.top(u,2,v,paint,ds,role='cambered thin car roof')
            if u in (1,5):
                for v in (0,2):
                    self.top(u,0,v,'black_wool',(12,12,16,16),role='bevelled tire')
                    p=self.pos(u,-1,v)
                    assert get(self.current(p),'Name') not in AIR
        self.vehicles.append(dict(**self.spec,wheels=4,broken_side_windows=True))

    def build(self):
        assert survey(self.view)==SURVEY,'Remaining vehicles differ from the exact survey, or already rebuilt'
        self.removed=set()
        materials={'minecraft:'+n for n in ('gold_block','nether_bricks','netherrack','nether_brick_stairs',
            'light_gray_wool','hay_block','melon','orange_terracotta','glass','light_blue_wool','black_wool','lever')}
        shapes={'framedblocks:framed_sloped_stairs','framedblocks:framed_gate','framedblocks:framed_slope'}
        for s in specifications():
            for p in cells(s['bounds']):
                if get(self.view.block(p),'Name') in materials|shapes:self.removed.add(p)
        for p in self.removed:self.put(p,state('air'))
        for s in specifications():
            self.spec=s
            if s['kind']=='truck':
                self.truck(s['variant'])
            else:
                # One legacy body block protrudes below the yard surface. Fill
                # its exact cell with soil; no existing natural cell is edited.
                for p in cells(s['bounds']):
                    if p[1]==s['origin'][1]-1 and p in self.removed:
                        self.put(p,state('dirt'))
                self.small_car(s['variant'])
        super().validate(specifications(),11)
        self.audit_before=legacy_audit(self.view)
        self.audit_after=legacy_audit(self.view,self.edits)
        assert len(self.audit_before['legacy_wheel_positions'])==38
        assert not self.audit_after['legacy_wheel_positions'],'Unrebuilt wheel template remains in the yard'
        assert not self.audit_after['legacy_gold_body_positions'],'Unrebuilt gold body template remains in the yard'
        for p in list(self.edits):
            if self.edits[p]==self.view.block(p) and self.bes.get(p)==self.view.entities.get(p):
                self.edits.pop(p);self.bes.pop(p,None)
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=Completion,
        backup_prefix='vehicle-cemetery-completion-',survey_sha=SURVEY)
