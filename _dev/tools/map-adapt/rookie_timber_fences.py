"""Replace the rejected iron fence with low village timber fencing.

Source is the exact retained iron-fence journal. Sample first, then full pass.
No houses, loot, terrain or protected-template edits.
"""
import copy
import gzip
import json
from pathlib import Path
from dress_agroprom import AIR, state
from dress_nii_offices import OfficePlan
from nbtlib import get, read_nbt, write_nbt

BACKUPS=Path(__file__).resolve().parents[2]/'backups'
IRON=BACKUPS/'rookie-fences-20261103T055145Z'

def nbt(value):return read_nbt(write_nbt('',value))[1] if value else None

class Timber(OfficePlan):
    def __init__(self,v):
        super().__init__(v)
        self.bounds=[(-4440,-4353,69,72,3790,3844)]
        self.parts=[]
        self.rows=json.loads(gzip.decompress((IRON/'block-journal.json.gz').read_bytes()))
        self.allowed={tuple(r['pos']) for r in self.rows}
        self.footprint={(p[0],p[2]) for p in self.allowed if get(v.block(p),'Name') not in AIR}

    def put(self,p,b,entity=None):
        assert p in self.allowed,('outside old fence journal',p)
        self.edits.pop(p,None);self.bes.pop(p,None)
        if self.view.block(p)==b and self.view.entities.get(p)==entity:return
        self.edits[p]=copy.deepcopy(b)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def board(self,x,z,axis,material='light_gray_terracotta',fallen=False):
        p=x,70,z
        face='up' if fallen else 'south' if axis=='x' else 'east'
        face_id=1 if fallen else 3 if axis=='x' else 5
        self.put(p,state('framedblocks:framed_collapsible_block',face=face,waterlogged='false',solid='true',rot_split_line='false'),{
            'id':(8,'framedblocks:framed_collapsible_block'),'x':(3,x),'y':(3,70),'z':(3,z),
            'face':(3,face_id),'offsets':(3,sum((14 if fallen else 13)<<(i*5) for i in range(4))),
            'camo':(10,{'type':(8,'framedblocks:block'),'state':(10,state(material))}),
            'glowing':(1,0),'intangible':(1,0),'reinforced':(1,0),'updated':(1,0)})
        self.parts.append(dict(pos=p,kind='fallen boards' if fallen else 'thin boards',axis=axis,material=material))

    def fence(self,x,z,cells):
        self.put((x,70,z),state('spruce_fence',waterlogged='false',**{
            n:str((x+dx,z+dz) in cells).lower() for n,dx,dz in [('north',0,-1),('south',0,1),('east',1,0),('west',-1,0)]}))
        self.parts.append(dict(pos=[x,70,z],kind='open timber fence'))

    def check(self):
        for p in self.edits:
            x,y,z=p
            assert y in (70,71),('height',p)
        for part in self.parts:
            x,y,z=part['pos']
            assert get(self.view.block((x,69,z)),'Name') in {'minecraft:grass_block','minecraft:coarse_dirt','minecraft:gravel'},('ground',x,z)
        self.summary=dict(parts=self.parts,cells=len(self.edits),height='1m standing boards, 3/16m thick; fallen boards 2/16m high',iron_panels=False,masonry_piers=False)
        self.validation=dict(all_parts_grounded=True,source='exact prior fence journal',game_tested=False)

def build_sample(view):
    p=Timber(view)
    try:
        selected=[r for r in p.rows if -4424<=r['pos'][0]<=-4408 and r['pos'][2]==3791]
        for r in selected:
            q=tuple(r['pos']);assert view.block(q)==nbt(r['after']) and view.entities.get(q)==nbt(r['after_entity']),('source changed',q)
            p.put(q,state('air'))
        for x in range(-4424,-4417):p.board(x,3791,'x')
        cells={(x,3791) for x in range(-4415,-4407)}
        for x,z in cells:p.fence(x,z,cells)
        p.check();return p
    except BaseException:p.jar.close();raise

def build(view):
    from rebuild_rookie_fences import LINES
    p=Timber(view)
    try:
        sample=json.loads(gzip.decompress((BACKUPS/'rookie-fence-sample-20261103T061126Z/block-journal.json.gz').read_bytes()))
        latest={tuple(r['pos']):r for r in p.rows}
        latest.update({tuple(r['pos']):r for r in sample})
        occupied={(r['pos'][0],r['pos'][2]) for r in p.rows if get(nbt(r['after']),'Name') not in AIR}
        for q,r in latest.items():
            assert view.block(q)==nbt(r['after']) and view.entities.get(q)==nbt(r['after_entity']),('fence changed after sample',q)
            if get(nbt(r['after']),'Name') not in AIR:p.put(q,state('air'))
        authored={}
        for axis,fixed,lo,hi,gates in LINES:
            for t in range(lo,hi+1):
                if any(a<=t<=b for a,b in gates):continue
                x,z=(t,fixed) if axis=='x' else (fixed,t)
                if (x,z) in occupied:authored.setdefault((x,z),axis)
        # Local failures, rather than the same printed damage on every panel.
        breaches={(-4372,3791),(-4371,3791),(-4354,3805),(-4354,3806),
                  (-4377,3843),(-4376,3843),(-4397,3825),(-4396,3825),
                  (-4421,3838),(-4421,3839)}
        fallen={(-4372,3791),(-4354,3805),(-4377,3843),(-4397,3825),(-4421,3838)}
        patches={(x,3837) for x in range(-4435,-4432)}|{(x,3843) for x in range(-4393,-4390)}
        for (x,z),axis in sorted(authored.items()):
            if (x,z) in breaches:
                if (x,z) in fallen:p.board(x,z,axis,fallen=True)
                continue
            p.board(x,z,axis,material='oak_planks' if (x,z) in patches else 'light_gray_terracotta')
        assert len(p.parts)>200
        # No part may remain of the rejected repeated iron panels or wide piers.
        for q in p.allowed:
            assert get(p.current(q),'Name') not in {'minecraft:stone_bricks','minecraft:cracked_stone_bricks','zcraft_decorations:sfz_lantiepiweilan','zcraft_decorations:collision_proxy','minecraft:spruce_fence'},('rejected fence left',q)
        p.check()
        p.summary.update(sample_review='Actual daylight canvas viewed at eye height; standard fence rejected, low weathered boards selected',
                         standing=sum(part['kind']=='thin boards' for part in p.parts),fallen=sum(part['kind']=='fallen boards' for part in p.parts),
                         repair_boards=sum(part['material']=='oak_planks' for part in p.parts),breaches=[list(q) for q in sorted(breaches)])
        return p
    except BaseException:p.jar.close();raise

if __name__=='__main__':
    import argparse
    from apply_rookie_village import run
    a=argparse.ArgumentParser();a.add_argument('--apply',action='store_true')
    run(a.parse_args().apply,('rookie_timber_fences',),prefix='rookie-timber-fences-')
