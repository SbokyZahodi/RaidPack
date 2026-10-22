"""Rebuild the two Ural-style trucks in smooth's military bunker, offline.

Dry-run by default. --apply uses the established bunker transaction writer:
world lock, staged MCA/NBT verification, SHA-256 backup, cell journal, atomic
replacement and reread. Furniture, loot, bunker architecture and template stay.
"""
from __future__ import annotations

import argparse
import copy
import hashlib
import itertools
import json
import os
import zipfile
from collections import deque
from pathlib import Path

from add_bunker_loot import run
from rework_military_bunker import Bunker, BACKUPS, FACES
from dress_agroprom import AIR, INSTANCE, state
from dress_nii_offices import rotate, intersects
from nbtlib import get
from smooth_terrain import framed_be

PREVIOUS = BACKUPS / 'smooth-bunker-diesel-20261016T013630Z/report.json'
PREFIX = 'smooth-bunker-urals-'
SURVEY = {
    -5460: '674c469bac8f8d45075ba2be07fb2dd42128599cf7c8364b316657ea395f6299',
    -5453: '3a60018d41a934c3e748f085bd262568008fb56c8dfdc8c07b1cfbf1c6690ff2',
}
PAINT, BOARD, RUBBER, STEEL = 'green_wool', 'green_terracotta', 'black_wool', 'cyan_terracotta'


def cells(cx):
    return itertools.product(range(cx-2,cx+3),range(67,73),range(2085,2097))


class UralPlan(Bunker):
    def __init__(self, view):
        super().__init__(view)
        previous=json.loads(PREVIOUS.read_text(encoding='utf-8'))
        self.cards=previous['furniture_cards']
        self.rooms=previous['rooms']
        self.trucks=[]
        self.targets=[(r['target'],tuple(r['points'][-1])) for r in previous['routes']]
        for a in self.cards:
            assert view.block(tuple(a['pos']))==state('zcraft_decorations:'+a['id'],facing=a['facing']),('Furniture changed',a['pos'])
            self.boxes.extend((b,a['id'],a['pos']) for b in self.visual_boxes(a['id'],a['pos'],a['facing']))
        self.original={p:copy.deepcopy(view.block(p)) for cx in SURVEY for p in cells(cx)}
        self.shapes_authored={}
        self.roles={}
        self.button_boxes=self.load_buttons()

    @staticmethod
    def load_buttons():
        """Read the installed vanilla geometry, including the resource-pack overrides."""
        base=Path(os.environ['APPDATA'])/'PrismLauncher/libraries/com/mojang/minecraft/1.20.1/minecraft-1.20.1-client.jar'
        archives=[zipfile.ZipFile(base)]
        setup=json.loads((Path(__file__).parents[1]/'bluemap/.local/setup.json').read_text(encoding='utf-8'))
        archives += [zipfile.ZipFile(a['source']) for a in setup['resourcePacks']]
        def load(path):
            for archive in reversed(archives):
                if path in archive.namelist():return json.loads(archive.read(path))
            raise ValueError(('Missing model',path))
        def model(identifier):
            ns,path=identifier.split(':');m=load(f'assets/{ns}/models/{path}.json')
            return m if 'elements' in m else model(m['parent'])
        result={}
        try:
            for block in ['stone_button','polished_blackstone_button']:
                variants=load('assets/minecraft/blockstates/'+block+'.json')['variants']
                for facing in ['north','south','west','east']:
                    variant=variants[f'face=wall,facing={facing},powered=false']
                    elements=model(variant['model'])['elements']
                    assert len(elements)==1 and 'rotation' not in elements[0]
                    points=[tuple(v/16 for v in p) for p in itertools.product(*zip(elements[0]['from'],elements[0]['to']))]
                    points=[rotate(p,'x',-variant.get('x',0),[.5,.5,.5]) for p in points]
                    points=[rotate(p,'y',-variant.get('y',0),[.5,.5,.5]) for p in points]
                    result[block,facing]=tuple(min(p[i] for p in points) for i in range(3))+tuple(max(p[i] for p in points) for i in range(3))
            return result
        finally:
            for archive in archives:archive.close()

    def put(self,p,block,entity=None):
        assert p in self.original,('Outside truck footprint',p)
        assert self.view.block(p)==self.original[p],('Source state changed',p)
        old=self.view.entities.get(p)
        assert old is None or get(old,'id').startswith('framedblocks:'),('Foreign BlockEntity',p)
        self.edits[p]=block
        self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def part(self,cx,u,y,v,material,role,face=None,depths=(16,16,16,16),button_facing=None,post=False):
        p=(cx+u,y,2086+v)
        block=state(material)
        be=None
        shape=('box',(0,0,0,1,1,1))
        if face:
            assert face=='up' or len(set(depths))==1,'Nonuniform deformation is only authored on top faces'
            block=state('framedblocks:framed_collapsible_block',face=face,waterlogged='false',solid='true',rot_split_line='false')
            be=framed_be(*p,'minecraft:'+material)
            be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,FACES[face]),
                      offsets=(3,sum((16-d)<<(i*5) for i,d in enumerate(depths))))
            shape=('frame',face,depths)
        elif post:
            block=state('framedblocks:framed_post',axis='y',solid='true',waterlogged='false')
            be=framed_be(*p,'minecraft:'+material)
            shape=('box',(.375,0,.375,.625,1,.625))
        elif button_facing:
            block=state(material,face='wall',facing=button_facing,powered='false')
            shape=('box',self.button_boxes[material,button_facing])
        self.put(p,block,be)
        self.shapes_authored[p]=shape
        self.roles[p]=role
        # Access checks use the actual extents rather than assuming a thin part
        # fills its cell. Roof bounding boxes are conservative for walking.
        if shape[0]=='box':bounds=shape[1]
        else:
            direction,ds=shape[1:];maximum=max(ds)/16
            bounds={'up':(0,0,0,1,maximum,1),'down':(0,1-maximum,0,1,1,1),
                'east':(0,0,0,maximum,1,1),'west':(1-maximum,0,0,1,1,1),
                'south':(0,0,0,1,1,maximum),'north':(0,0,1-maximum,1,1,1)}[direction]
        self.special[p]=[tuple(bounds[i]+p[i%3] for i in range(6))]

    def truck(self,cx,covered):
        def b(u,y,v,m,role,**kw):self.part(cx,u,y,v,m,role,**kw)
        def panel(u,y,v,m,role,face='up',depth=3):b(u,y,v,m,role,face=face,depths=(depth,)*4)
        # Raised continuous chassis. Only the six tires contact the garage floor.
        for v in range(10):
            panel(0,67,v,RUBBER,'chassis',face='down',depth=6)
            b(0,68,v,BOARD if v<5 else STEEL,'floor and engine mount')
        for v in (1,3,8):
            for u in (-1,1):
                b(u,67,v,RUBBER,'grounded tire')
                b(u*2,67,v,'stone_button','wheel hub',button_facing='west' if u<0 else 'east')
        # Cargo deck, side boards and end posts. The side sheets sit at the
        # OUTER edge; the end posts join both the rear board and side sheets.
        for v in range(5):
            for u in (-1,1):
                panel(u,68,v,BOARD,'cargo deck',face='down',depth=4)
                if v in (0,4):b(u,69,v,BOARD,'cargo end post')
                else:panel(u,69,v,BOARD,'side board',face='east' if u<0 else 'west',depth=3)
        panel(0,69,0,BOARD,'tailboard',face='south',depth=3)
        b(0,69,4,BOARD,'cargo front bulkhead')
        if covered:
            for v in range(5):
                for u in (-1,1):panel(u,70,v,PAINT,'canvas side',face='east' if u<0 else 'west',depth=3)
                for u in (-1,0,1):
                    ds=(5,5,14,14) if u<0 else (14,14,5,5) if u>0 else (14,)*4
                    b(u,71,v,PAINT,'canvas roof',face='up',depths=ds)
            for u in (-1,0,1):b(u,70,4,PAINT,'closed front canvas')
        # Cab has explicit rear pillars, sills and a slim windscreen divider.
        for v in (5,6,7):
            for u in (-1,0,1):
                b(u,68,v,PAINT,'cab sill and step backing')
                b(u,69,v,PAINT if v!=6 or u else RUBBER,'cab body and seat')
                panel(u,71,v,PAINT,'cab roof',depth=3)
        for u in (-1,0,1):b(u,70,5,PAINT,'cab rear pillar')
        for u in (-1,1):
            b(u,70,6,'gray_stained_glass','side window')
            b(u,70,7,'gray_stained_glass','windscreen')
            panel(u*2,68,6,STEEL,'running board',depth=3)
            # Both small fittings touch a full metal body panel directly.
            b(u*2,69,6,'polished_blackstone_button','door handle',button_facing='west' if u<0 else 'east')
            b(u*2,70,5,'polished_blackstone_button','cab side fitting',button_facing='west' if u<0 else 'east')
        b(0,70,7,PAINT,'windscreen divider',post=True)
        # Full engine mounts and a long hood support the radiator, headlights
        # and bumper. The bumper is compressed TOWARD the hood, not away.
        for v in (8,9):
            for u in (-1,0,1):
                b(u,68,v,PAINT if u else STEEL,'engine support and fender')
                b(u,69,v,RUBBER if v==9 and u==0 else PAINT,'radiator' if v==9 and u==0 else 'long hood')
        for u in (-1,0,1):panel(u,68,10,STEEL,'front bumper',face='south',depth=4)
        for u in (-1,1):b(u,69,10,'stone_button','headlight',button_facing='south')
        proof=self.validate_contacts(cx)
        self.trucks.append(dict(center_x=cx,tail_z=2086,nose_z=2096,covered=covered,axles=3,
            bounds=[cx-2,67,2085,cx+3,72,2097],contact_validation=proof))

    def contains(self,p,q):
        shape=self.shapes_authored[p]
        if shape[0]=='box':return all(shape[1][i]-1e-8<=q[i]<=shape[1][i+3]+1e-8 for i in range(3))
        face,ds=shape[1:];x,y,z=q
        if face=='up':
            a,b,c,d=ds;depth=((1-x)*(1-z)*a+(1-x)*z*b+x*z*c+x*(1-z)*d)/16
            return y<=depth+1e-8
        depth=ds[0]/16
        return {'down':y>=1-depth-1e-8,'west':x>=1-depth-1e-8,'east':x<=depth+1e-8,
                'north':z>=1-depth-1e-8,'south':z<=depth+1e-8}[face]

    def validate_contacts(self,cx):
        nodes={p for p in self.shapes_authored if cx-2<=p[0]<=cx+2}
        cache={}
        def mask(p,axis,high):
            key=p,axis,high
            if key not in cache:
                value=0;other=[i for i in range(3) if i!=axis]
                for i in range(16):
                    for j in range(16):
                        q=[0.,0.,0.];q[axis]=float(high)
                        q[other[0]],q[other[1]]=(i+.5)/16,(j+.5)/16
                        if self.contains(p,q):value|=1<<(i*16+j)
                cache[key]=value
            return cache[key]
        ground={p for p in nodes if p[1]==67 and mask(p,1,False)}
        expected={(cx+u,67,2086+v) for u in (-1,1) for v in (1,3,8)}
        assert ground==expected,('Unexpected floor contact',ground^expected)
        for p in ground:assert self.view.block((p[0],66,p[2]))==state('smooth_stone')
        chassis=(cx,67,2086)
        assert chassis in nodes
        queue=deque([chassis]);seen={chassis};links=0
        while queue:
            p=queue.popleft()
            for axis in range(3):
                for sign in (-1,1):
                    q=tuple(p[i]+(sign if i==axis else 0) for i in range(3))
                    if q not in nodes or q in seen:continue
                    if mask(p,axis,sign>0)&mask(q,axis,sign<0):seen.add(q);queue.append(q);links+=1
        assert seen==nodes,('Detached truck parts',[(p,self.roles[p]) for p in sorted(nodes-seen)])
        # Adjacent sloping roof tiles must have identical top vertices along
        # their common edge; a contact graph alone does not prove a neat seam.
        for v in range(5):
            left=self.shapes_authored.get((cx-1,71,2086+v))
            if not left:continue
            middle=self.shapes_authored[cx,71,2086+v][2];right=self.shapes_authored[cx+1,71,2086+v][2]
            assert left[2][2:]==(middle[1],middle[0]) and (middle[3],middle[2])==(right[0],right[1])
        return dict(grounded_wheels=6,connected_parts=len(nodes),detached_parts=0,
                    face_sampling='1/16 block, actual deformed faces and installed button models',links=links)

    def build(self):
        for cx,fingerprint in SURVEY.items():
            surveyed=[[p,self.original[p],self.view.entities.get(p)] for p in cells(cx)]
            assert hashlib.sha256(json.dumps(surveyed,sort_keys=True).encode()).hexdigest()==fingerprint,('Truck differs or already rebuilt',cx)
            for p in cells(cx):self.put(p,state('air'));self.special[p]=[]
            self.truck(cx,cx==-5460)
        # Keep furniture collision and use areas clear, including the previously
        # added service containers and fuel station in the adjacent room.
        for p,boxes in self.special.items():
            for box in boxes:
                assert not any(intersects(box,old) for old,_,_ in self.boxes),('Truck hits furniture',p)
        self.validate_access()
        self.edits={p:b for p,b in self.edits.items() if b!=self.view.block(p) or self.bes.get(p)!=self.view.entities.get(p)}
        self.bes={p:b for p,b in self.bes.items() if p in self.edits}
        self.features.update(rebuilt_trucks=2,grounded_wheels=12,detached_parts=0,
                             existing_furniture_preserved=len(self.cards),source_fingerprint_checked=True)
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=UralPlan,backup_prefix=PREFIX)
