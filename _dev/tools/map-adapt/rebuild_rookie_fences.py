"""Replace the rookie village's floating plank cubes with grounded fences.

Thin three-metre rusty ZCraft panels, worn masonry piers, deliberate gates.
Existing roofs, homes, trees, furniture and loot are outside this plan.
"""
import copy
import itertools
from collections import Counter
from dress_agroprom import AIR, PLANTS, state
from dress_nii_offices import OfficePlan
from upgrade_svalka_west import West
from nbtlib import get

# axis, fixed coordinate, interval, gates / broad broken sections
LINES=[
 ('x',3791,-4424,-4354,[(-4406,-4404),(-4390,-4388)]),
 ('z',-4424,3792,3809,[(3805,3808)]),
 ('x',3809,-4423,-4415,[]),
 ('z',-4354,3792,3811,[]),
 ('x',3811,-4394,-4355,[(-4385,-4381),(-4368,-4364)]),
 ('z',-4378,3792,3810,[(3803,3805)]),
 ('z',-4401,3792,3796,[]),
 ('x',3825,-4421,-4363,[(-4417,-4414),(-4402,-4400),(-4389,-4384),(-4364,-4363)]),
 ('z',-4421,3826,3843,[(3832,3834)]),
 ('z',-4363,3826,3843,[(3827,3829),(3834,3837)]),
 ('x',3843,-4420,-4365,[(-4399,-4397)]),
 ('x',3837,-4439,-4422,[]),
]
PLANTS=PLANTS|{"minecraft:pumpkin_stem"}
BOUNDS=[(-4440,-4353,69,72,3790,3844)]

class Fences(West):
    def __init__(self,v):
        OfficePlan.__init__(self,v)
        self.bounds=BOUNDS;self.group='';self.support_cards=[];self.features=Counter()
        self.posts=set();self.panels=[];self.openings=[]
        self.source={(x,71,z) for x,z in itertools.product(range(-4455,-4344),range(3780,3861))
                     if get(v.block((x,71,z)),'Name')=='minecraft:oak_planks'}
        assert len(self.source)==311,('fence survey changed',len(self.source))
        assert all(get(v.block((x,70,z)),'Name') in AIR|PLANTS for x,y,z in self.source)

    def put(self,q,b,entity=None):
        x,y,z=q
        assert -4440<=x<=-4353 and 69<=y<=72 and 3790<=z<=3844,('bounds',q)
        old=self.view.block(q);n=get(old,'Name')
        assert q not in self.view.entities,('existing BE',q)
        assert q in self.source or n in AIR|PLANTS,('preserve architecture and terrain',q,n)
        self.edits.pop(q,None);self.bes.pop(q,None)
        if old==b and not entity:return
        self.edits[q]=copy.deepcopy(b)
        if entity:self.bes[q]=copy.deepcopy(entity)

    def post(self,x,z):
        if (x,z) in self.posts:return
        for y in (70,71):self.put((x,y,z),state('cracked_stone_bricks' if y==70 else 'stone_bricks'))
        self.posts.add((x,z))

    def build(self):
        for q in self.source:self.put(q,state('air'))
        for axis,fixed,lo,hi,gates in LINES:
            def point(t):return (t,fixed) if axis=='x' else (fixed,t)
            allowed=[t for t in range(lo,hi+1) if not any(a<=t<=b for a,b in gates)]
            segments=[]
            for t in allowed:
                if not segments or t>segments[-1][-1]+1:segments.append([])
                segments[-1].append(t)
            self.openings.extend(dict(axis=axis,fixed=fixed,interval=[a,b]) for a,b in gates)
            for segment in segments:
                if len(segment)<4:continue
                start,end=segment[0],segment[-1]
                self.post(*point(start));cursor=start+1
                while cursor+3<=end:
                    x,z=point(cursor+1)
                    self.group=('perimeter' if fixed in (3791,3843,-4354,-4424) else 'yard divider')+': rusted sheet between grounded masonry piers'
                    self.decor('sfz_lantiepiweilan',(x,70,z),'north' if axis=='x' else 'east')
                    self.panels.append(dict(axis=axis,anchor=[x,70,z],span=[cursor,cursor+2],fixed=fixed))
                    self.post(*point(cursor+3));cursor+=4
        # Clear vegetation directly under the new piers/panels, without changing soil.
        # Decor placement already insists on an empty volume; clear old garden weeds first.

    def validate(self):
        assert len(self.panels)>35 and len(self.posts)>35
        for x,z in self.posts:
            assert self.full_support((x,69,z)),('pier floats',x,z)
            assert self.current((x,70,z))==state('cracked_stone_bricks')
        for panel in self.panels:
            lo,hi=panel['span'];f=panel['fixed'];axis=panel['axis']
            for t in range(lo,hi+1):
                x,z=(t,f) if axis=='x' else (f,t)
                assert self.full_support((x,69,z)),('sheet floats',x,z)
            for t in (lo-1,hi+1):
                assert ((t,f) if axis=='x' else (f,t)) in self.posts,('sheet has no end pier',panel)
        for opening in self.openings:
            a,b=opening['interval']
            # The five-wide porch opening has retained timber uprights at
            # its edges; its three-wide walkable centre must remain empty.
            if opening['axis']=='x' and opening['fixed']==3811 and a==-4385:
                a+=1;b-=1
            # Keep the existing well at x=-4389..-4386; passage runs east
            # of it, rather than through its framed masonry/collision.
            if opening['axis']=='x' and opening['fixed']==3825 and a==-4389:
                a=-4385
            for t in range(a,b+1):
                x,z=(t,opening['fixed']) if opening['axis']=='x' else (opening['fixed'],t)
                for y in (70,71):
                    assert get(self.current((x,y,z)),'Name') in AIR|PLANTS,('gate blocked',x,y,z)
        assert all(get(self.current(q),'Name')!='minecraft:oak_planks' for q in self.source)
        self.summary=dict(floating_cubes_removed=len(self.source),panels=len(self.panels),grounded_piers=len(self.posts),gates=self.openings,
                          duplicate_divider_removed=True,cells=len(self.edits))
        self.validation=dict(panel_ground_contact=self.support_cards,all_panels_between_piers=True,all_piers_on_ground=True,
                             open_gates=self.openings,game_tested=False)

def build(view):
    p=Fences(view)
    try:
        # Remove only low plants inside the surveyed new fence volume.
        for axis,fixed,lo,hi,gates in LINES:
            for t in range(lo,hi+1):
                if any(a<=t<=b for a,b in gates):continue
                x,z=(t,fixed) if axis=='x' else (fixed,t)
                for y in (70,71):
                    q=x,y,z
                    if get(view.block(q),'Name') in PLANTS:p.put(q,state('air'))
        p.build();p.validate();return p
    except BaseException:p.jar.close();raise

if __name__=='__main__':
    import argparse
    from apply_rookie_village import run
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('--apply',action='store_true')
    run(a.parse_args().apply,('rebuild_rookie_fences',),prefix='rookie-fences-')
