"""Relocate B-12 to the user's X=-5538, Z=2810, restoring its former site.

Offline only. Dry-run by default; --apply stages and verifies both regions,
holds session.lock and retains exact cell journals and SHA-256 backups.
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
from datetime import datetime, timezone
from pathlib import Path

from build_forest_bunker import ForestBunker, BACKUPS, NATURAL, ROOMS
from dress_agroprom import AIR, WorldView, state, stage_plan, digest, inside, packed_position, unpacked_position
from rework_military_bunker import WORLD, world_hashes
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import read_chunk_from_region, framed_be
from nbtlib import get, read_nbt, write_nbt

SOURCE = BACKUPS/'forest-bunker-20261019T075614Z'
OLD = (-5212,72,2390)
NEW = (-5538,80,2810)
SURVEY_SHA256 = 'PENDING'
OPPOSITE = {'north':'south','south':'north','east':'west','west':'east'}


def canonical(value):
    return json.loads(json.dumps(value))


def nbt_compound(value):
    if value is None:return None
    def payload(t,v):
        if t==10:return nbt_compound(v)
        if t==9:
            et,items=v
            return et,[payload(et,item) for item in items]
        if t==7:return bytes(v)
        return v
    return {k:(t,payload(t,v)) for k,(t,v) in value.items()}


def point(p):
    """Map block anchors by a half-turn; preserves occupied voxel indices."""
    return NEW[0]-(p[0]-OLD[0]),p[1]+8,NEW[2]-(p[2]-OLD[2])


def geom(p):
    """World points rotate around block centres, rather than voxel corners."""
    return NEW[0]+OLD[0]+1-p[0],p[1]+8,NEW[2]+OLD[2]+1-p[2]


def bounds(b):
    a,c=geom(b[:3]),geom(b[3:])
    return [min(a[i],c[i]) for i in range(3)]+[max(a[i],c[i]) for i in range(3)]


def moved_block(b):
    b=copy.deepcopy(b)
    props=get(b,'Properties',{})
    for k in ('facing','horizontal_facing'):
        if k in props:props[k]=(8,OPPOSITE.get(get(props,k),get(props,k)))
    for a,c in (('north','south'),('east','west')):
        if a in props and c in props:props[a],props[c]=props[c],props[a]
    return b


def moved_entity(be):
    if be is None:return None
    be=copy.deepcopy(be)
    p=point(tuple(get(be,k) for k in ('x','y','z')))
    for k,v in zip(('x','y','z'),p):be[k]=(3,v)
    if 'Origin' in be:
        v=get(be,'Origin') & ((1<<64)-1)
        x,z,y=(v>>38)&0x3ffffff,(v>>12)&0x3ffffff,v&0xfff
        x=x-(1<<26) if x>=1<<25 else x
        z=z-(1<<26) if z>=1<<25 else z
        y=y-4096 if y>=2048 else y
        be['Origin']=(4,packed_position(point((x,y,z))))
    if 'Facing' in be:be['Facing']=(1,{2:3,3:2,4:5,5:4}[get(be,'Facing')])
    return be


class CompleteSource(ForestBunker):
    def __init__(self,view):
        super().__init__(view)
        self.authored={}

    def put(self,p,b,entity=None):
        super().put(p,b,entity)
        self.authored[p]=(copy.deepcopy(b),copy.deepcopy(entity))


class MovePlan:
    def __init__(self,view):
        self.view=view
        self.edits={};self.bes={};self.operations={}

    def put(self,p,b,be=None,operation='destination'):
        old=self.view.block(p);oldbe=self.view.entities.get(p)
        if operation=='destination':
            x,y,z=p
            assert -5555<=x<=-5521 and 64<=y<=86 and 2765<=z<=2814,p
            n=get(old,'Name')
            frame=n=='framedblocks:framed_collapsible_block' and oldbe and get(get(get(oldbe,'camo',{}),'state',{}),'Name') in NATURAL
            assert n in NATURAL|AIR or frame,('Protected destination block',p,n)
            assert oldbe is None or frame,('Protected destination entity',p)
            assert inside(x+.5,z+.5,self.view.boundary['points']),('Outside raid',p)
            # Extraction geometry cannot accidentally include the new rooms.
            for o in self.view.exclusions:
                lo,hi=o['min'],o['max']
                assert not (lo['x']<=x<=hi['x'] and lo['z']<=z<=hi['z']),('Gameplay region',p,o['id'])
        if old==b and oldbe==be:
            self.edits.pop(p,None);self.bes.pop(p,None);self.operations.pop(p,None);return
        self.edits[p]=copy.deepcopy(b)
        self.bes.pop(p,None)
        if be:self.bes[p]=copy.deepcopy(be)
        self.operations[p]=operation

    def block(self,p,name,**props):
        self.put(p,state(name,**props))

    def current(self,p):
        return self.edits.get(p,self.view.block(p))

    def build(self):
        old_journal=json.loads(gzip.decompress((SOURCE/'block-journal.json.gz').read_bytes()))
        # Selective rollback: every authored old cell must still match its receipt.
        for c in old_journal:
            p=tuple(c['pos']);actual=self.view.block(p)
            assert canonical(actual)==c['after'],('Former bunker changed; selective conflict',p)
            assert canonical(self.view.entities.get(p))==c['after_entity'],('Former entity changed',p)
            self.put(p,nbt_compound(c['before']),nbt_compound(c['before_entity']),'restore former site')
        archived=WorldView(WORLD)
        region=WORLD/'region/r.-11.4.mca'
        archived.regions[region]=(SOURCE/'region'/region.name).read_bytes()
        self.source=CompleteSource(archived).build()
        # Preserve the complete authored volume, including air that was not a
        # change at the old site but must be explicitly surveyed at the new one.
        for p,(b,be) in self.source.authored.items():
            # Shafts are fitted to measured new ground, instead of floating.
            if p[1]>=62 and ((p[0] in (-5199,-5198,-5197) and p[2] in (2411,2412,2413))
                             or (p[0]==-5225 and p[2]==2431)):
                continue
            self.put(point(p),moved_block(b),moved_entity(be))
        # Approach from the slightly higher ground south of the new portal.
        for x in range(-5539,-5536):
            self.block((x,79,2812),'smooth_stone')
            self.block((x,80,2813),'stone_brick_stairs',facing='south',half='bottom',shape='straight',waterlogged='false')
            for y in (81,82,83):self.block((x,y,2813),'air')
        # Backed escape shaft, hatch one metre above the surveyed ground rim.
        for y in range(65,79):
            self.block((-5553,y,2788),'stone_bricks')
            self.block((-5552,y,2788),'ladder',facing='east',waterlogged='false')
        self.block((-5553,79,2788),'stone_bricks')
        self.block((-5552,79,2788),'spruce_trapdoor',facing='east',half='bottom',open='false',powered='false',waterlogged='false')
        for x,z in itertools.product(range(-5553,-5550),range(2787,2790)):
            if (x,z)!=(-5552,2788):self.block((x,78,z),'mossy_stone_bricks')
        for y in range(70,77):
            self.block((-5525,y,2769),'iron_bars',north='false',south='false',east='false',west='false',waterlogged='false')
        self.block((-5525,77,2769),'stone_brick_slab',type='bottom',waterlogged='false')
        self.earth_cover()
        self.validate()
        surveyed=[[p,self.view.block(p),self.view.entities.get(p)] for p in sorted(self.edits)]
        fingerprint=hashlib.sha256(json.dumps(surveyed,sort_keys=True).encode()).hexdigest()
        assert fingerprint==SURVEY_SHA256,('Survey fingerprint',fingerprint)
        return self

    def earth_cover(self):
        # This site is flatter than the old bank: cover the exposed upper stair
        # enclosure with a continuous grassy berm, leaving the south facade clear.
        def height(x,z):
            centre=max(80.,min(84.5,80.5+(z-2803)))
            shoulder=max(0.,abs(x+5537.5)-2.5)
            return max(80.,centre-shoulder*1.5)
        for x,z in itertools.product(range(-5544,-5531),range(2802,2809)):
            hs=[height(x,z),height(x,z+1),height(x+1,z+1),height(x+1,z)]
            for y in range(78,math.ceil(max(hs))):
                p=(x,y,z);n=get(self.current(p),'Name')
                if n not in NATURAL|AIR and not n.startswith('framedblocks:'):continue
                original=get(self.view.block(p),'Name')
                # Never lower the original terrain or modify a tree/canopy.
                if original not in AIR and y<min(hs)-1:continue
                ds=tuple(max(0,min(16,round((h-y)*16))) for h in hs)
                if not max(ds):continue
                if min(ds)==16:
                    self.block(p,'dirt')
                else:
                    be=framed_be(*p,'minecraft:grass_block')
                    get(be,'camo')['state']=(10,state('grass_block',snowy='false'))
                    be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,1),
                              offsets=(3,sum((16-d)<<(5*i) for i,d in enumerate(ds))))
                    self.put(p,state('framedblocks:framed_collapsible_block',face='up',waterlogged='false',solid='true',rot_split_line='false'),be)

    def validate(self):
        # Rigidly transferred interior retains the source's checked model shapes,
        # 23 swept-prism routes, wall contacts and supports. Compare every interior
        # authored cell: the only changes are higher up in the two exterior shafts.
        for p,(b,be) in self.source.authored.items():
            if 56<=p[1]<=61 and p[2]>=2408:
                q=point(p)
                assert self.current(q)==moved_block(b),('Interior changed during fitting',p,q)
        for x,z in itertools.product(range(-5554,-5521),range(2766,2792)):
            if (x,z) in {(-5552,2788),(-5553,2788),(-5525,2769)}:continue
            assert all(get(self.current((x,y,z)),'Name') in NATURAL for y in range(70,74)),('Insufficient cover',x,z)
        # Exterior stair treads connect feet Y=81 to the portal at feet Y=80.
        for x in range(-5539,-5536):
            assert get(self.current((x,79,2812)),'Name')=='minecraft:smooth_stone'
            assert get(self.current((x,80,2813)),'Name')=='minecraft:stone_brick_stairs'
            assert get(self.view.block((x,80,2814)),'Name') in NATURAL|{'framedblocks:framed_collapsible_block'}
        for y in range(65,79):
            assert get(self.current((-5552,y,2788)),'Name')=='minecraft:ladder'
            assert get(self.current((-5553,y,2788)),'Name') in {'minecraft:stone_bricks','minecraft:mossy_stone_bricks'}
        for y in (80,81):assert get(self.current((-5552,y,2788)),'Name') in AIR
        self.layout=dict(location=dict(entrance=NEW,lower_floor=65,escape=[-5552,79,2788]),
                         transform=dict(old=OLD,new=NEW,rotation=180),rooms={},furniture=[],routes=[])
        for k,r in self.source.rooms.items():
            self.layout['rooms'][k]=dict(bounds=bounds(r['bounds']),feet_y=65)
        for card in self.source.cards:
            a=copy.deepcopy(card);a['pos']=point(a['pos']);a['facing']=OPPOSITE[a['facing']]
            a['visible_bounds']=bounds(a['visible_bounds'])
            a['support']=[point(p) for p in a['support']]
            if a['use']:a['use']=geom(a['use'])
            if a['wall']:
                axis,plane,side=a['wall']
                a['wall']=[axis,(NEW[0]+OLD[0]+1 if axis==0 else NEW[2]+OLD[2]+1)-plane,'max' if side=='min' else 'min']
            a['collision_cells']=[(-p[0],p[1],-p[2]) for p in a['collision_cells']]
            a['source']='Installed ZCraft geometry; rigid 180-degree transform of verified B-12 layout'
            self.layout['furniture'].append(a)
        for r in self.source.routes:
            a=copy.deepcopy(r);a['points']=[geom(p) for p in a['points']];self.layout['routes'].append(a)


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            before=world_hashes(WORLD)
            plan=MovePlan(WorldView(WORLD)).build()
            for key in plan.view.roots:
                raw=read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])],*key)[0]
                assert write_nbt(*read_nbt(raw))==raw,('NBT byte round-trip',key)
            with tempfile.TemporaryDirectory(prefix='forest-move-stage-',dir=BACKUPS) as folder:
                stage=Path(folder);paths,chunks=stage_plan(plan,stage)
                halo=add_light_halo(plan,stage,paths,chunks)
                final_sha={raw:digest(stage/Path(raw).name) for raw in paths}
                summary=dict(world=str(WORLD),entrance=NEW,lower_floor=65,escape=[-5552,79,2788],
                    restored_cells=sum(v=='restore former site' for v in plan.operations.values()),
                    destination_cells=sum(v=='destination' for v in plan.operations.values()),
                    block_entities=len(plan.bes),block_chunks=len(chunks),light_only_chunks=len(halo),
                    regions=sorted(paths),furniture=len(plan.layout['furniture']),routes=len(plan.layout['routes']),
                    original_bunker_backup=str(SOURCE),applied=False,game_tested=False)
                assert world_hashes(WORLD)==before,'World changed during staging'
                if not apply:
                    print('MOVE_DRY_RUN_VERIFIED',json.dumps(summary));return summary
                backup=BACKUPS/('forest-bunker-move-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                original_sha={}
                for raw in paths:
                    path=Path(raw);original_sha[raw]=digest(path)
                    assert path.read_bytes()==plan.view.regions[path]
                    target=backup/'region'/path.name;target.parent.mkdir(exist_ok=True)
                    shutil.copy2(path,target);assert digest(target)==original_sha[raw]
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),
                              after_entity=plan.bes.get(p),operation=plan.operations[p]) for p,b in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                (backup/'layout.json').write_text(json.dumps(plan.layout,indent=2),encoding='utf-8')
                summary.update(backup=str(backup),original_sha256=original_sha,final_sha256=final_sha,world_files_before=before)
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    assert world_hashes(WORLD)==before,'World changed before replacement'
                    for raw in sorted(paths):
                        assert digest(Path(raw))==original_sha[raw]
                        os.replace(stage/Path(raw).name,raw);replaced.append(raw)
                    live=WorldView(WORLD)
                    for p,b in plan.edits.items():
                        assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),p
                    after=world_hashes(WORLD);changed={str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert before.keys()==after.keys()
                    assert all(before[k]==v for k,v in after.items() if k not in changed)
                    assert all(digest(Path(raw))==sha for raw,sha in final_sha.items())
                    summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed))
                    report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for raw in replaced:
                        path=Path(raw);fd,tmp=tempfile.mkstemp(prefix='.forest-move-rollback-',dir=path.parent)
                        os.close(fd)
                        try:shutil.copy2(backup/'region'/path.name,tmp);os.replace(tmp,path)
                        finally:
                            if Path(tmp).exists():Path(tmp).unlink()
                        assert digest(path)==original_sha[raw]
                    raise
                print('MOVE_APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='world_files_before'}))
                return summary
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--apply',action='store_true')
    run(p.parse_args().apply)
