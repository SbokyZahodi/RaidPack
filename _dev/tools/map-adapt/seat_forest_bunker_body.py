"""Seat B-12's slumped corpse against the radio-room side wall, offline.

Dry-run unless --apply. Exact old anchor/proxies, staged MCA checks, locked
world, selective journal and SHA-256 backup. No game or mod code changes.
"""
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
from dress_agroprom import AIR, HORIZONTAL, DIRECTION, WorldView, state, stage_plan, digest, packed_position, unpacked_position
from dress_nii_offices import intersects
from dress_forest_bunker_horror import HorrorPlan
from rework_military_bunker import Bunker, WORLD, world_hashes
from relocate_forest_bunker import BACKUPS
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import framed_be, read_chunk_from_region
from nbtlib import get, read_nbt, write_nbt

BASE=BACKUPS/'forest-bunker-horror-20261019T082555Z'
OLD=(-5547,65,2785)
NEW=(-5542,65,2782)
SURVEY='1c607c095eb714dc81ff5db79ab2310a8f45e490f9cdc25723810356307127e4'


class SeatPlan(HorrorPlan):
    def __init__(self,view):
        Bunker.__init__(self,view)
        self.layout=json.loads((BASE/'layout.json').read_text())
        self.cards=copy.deepcopy(self.layout['furniture'])
        self.rooms=copy.deepcopy(self.layout['rooms'])
        self.decals=copy.deepcopy(self.layout['decals'])
        for a in self.decals:a['pos']=tuple(a['pos'])
        self.targets=[(r['target'],tuple(r['points'][-1])) for r in self.layout['routes']]
        self.allowed_existing=set();self.skipped_proxies=[]
        for a in self.cards:
            p=tuple(a['pos'])
            assert view.block(p)==state('zcraft_decorations:'+a['id'],facing=a['facing']),p
            if p!=OLD:self.boxes.extend((b,a['id'],p) for b in self.visual_boxes(a['id'],p,a['facing']))

    def put(self,p,b,entity=None):
        assert -5554<=p[0]<=-5541 and 65<=p[1]<=68 and 2779<=p[2]<=2791,p
        if get(self.view.block(p),'Name') not in AIR or p in self.view.entities:
            assert p in self.allowed_existing,('Unexpected occupied cell',p)
        self.edits[p]=copy.deepcopy(b);self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def build(self):
        old=next(a for a in self.cards if tuple(a['pos'])==OLD)
        assert old['id']=='sfz_siren_3'
        for d in old['collision_cells']:
            q=tuple(OLD[i]+d[i] for i in range(3))
            if q[1]<65:continue
            if q!=OLD:
                be=self.view.entities[q]
                assert get(be,'Origin')==packed_position(OLD) and get(be,'BlockName')==old['id'],q
            self.allowed_existing.add(q);self.put(q,state('air'))
        self.cards.remove(old)
        # A 1/16-deep, two-block-high recess fits the native tilted head. Keep
        # the same wall camouflages and the warning sign above it.
        for y in (65,66):
            q=(-5541,y,2782);camo=self.view.block(q)
            assert get(camo,'Name') in {'minecraft:stone_bricks','minecraft:gray_terracotta'}
            self.allowed_existing.add(q)
            be=framed_be(*q,get(camo,'Name'))
            get(be,'camo')['state']=(10,copy.deepcopy(camo))
            be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,4),offsets=(3,sum(1<<(5*i) for i in range(4))))
            self.put(q,state('framedblocks:framed_collapsible_block',face='west',waterlogged='false',solid='true',rot_split_line='false'),be)
            self.special[q]=[(q[0]+1/16,q[1],q[2],q[0]+1,q[1]+1,q[2]+1)]
        visible=self.visual_boxes(old['id'],NEW,'west')
        for b in visible:
            for q in itertools.product(*(range(math.floor(b[i]+1e-5),math.ceil(b[i+3]-1e-5)) for i in range(3))):
                n=self.name(q)
                if n in AIR:continue
                solids=self.special.get(q,[(*q,q[0]+1,q[1]+1,q[2]+1)])
                assert not any(intersects(b,s) for s in solids),('Body/wall intersection',q,b)
            assert not any(intersects(b,s) for s,_,_ in self.boxes),('Body/furniture intersection',b)
        # The backmost non-planar part sits 6.8 mm off the recessed wall plane.
        rear=max(b[3] for b in visible);gap=(-5541+1/16)-rear
        assert 0<=gap<.01,('Body not against wall',gap)
        shape=self.shapes[f"{old['id']}|{HORIZONTAL['west']}|FULL"]
        offsets={unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}
        for d in sorted(offsets):
            q=tuple(NEW[i]+d[i] for i in range(3))
            if q[1]<65:
                assert self.name(q)=='minecraft:smooth_stone';continue
            if self.name(q) not in AIR:
                # The original cached silhouette includes blood-plane segments
                # inside the wall. Retain the solid wall instead of a redundant
                # invisible proxy; the shallow recess cannot admit a player.
                assert q[0]==-5541 and 2781<=q[2]<=2783 and q[1] in (65,66),('Occupied destination proxy',q,self.name(q))
                assert self.name(q) in {'minecraft:stone_bricks','minecraft:gray_terracotta','framedblocks:framed_collapsible_block'}
                assert not any(intersects(b,s) for b in visible for s in self.special.get(q,[(*q,q[0]+1,q[1]+1,q[2]+1)]))
                self.special.setdefault(q,[(*q,q[0]+1,q[1]+1,q[2]+1)])
                self.skipped_proxies.append(q);continue
            if q==NEW:self.put(q,state('zcraft_decorations:'+old['id'],facing='west'))
            else:self.put(q,state('zcraft_decorations:collision_proxy'),dict(id=(8,'zcraft_decorations:collision_proxy'),
                x=(3,q[0]),y=(3,q[1]),z=(3,q[2]),Origin=(4,packed_position(NEW)),BlockName=(8,old['id']),Facing=(1,DIRECTION['west'])))
        a=copy.deepcopy(old);a.update(pos=NEW,facing='west',role='Slumped body with back against side wall under the radio warning',
            visible_bounds=[min(b[i] for b in visible) for i in range(3)]+[max(b[i+3] for b in visible) for i in range(3)],
            wall=[0,-5541+1/16,'max'],wall_gap=gap,collision_cells=sorted(offsets),
            wall_occluded_proxy_cells=self.skipped_proxies,fingerprint=shape['fingerprint'])
        a['support']=sorted({(x,64,z) for b in visible if abs(b[1]-65)<.024
            for x in range(math.floor(b[0]+1e-5),math.ceil(b[3]-1e-5))
            for z in range(math.floor(b[2]+1e-5),math.ceil(b[5]-1e-5))})
        assert a['support'] and all(self.name(p)=='minecraft:smooth_stone' for p in a['support'])
        self.cards.append(a);self.boxes.extend((b,a['id'],NEW) for b in visible)
        # Move the associated separate floor stain out of the room centre too.
        stain=next(d for d in self.decals if tuple(d['pos'])==(-5546,65,2786))
        p=tuple(stain['pos']);self.allowed_existing.add(p);self.put(p,state('air'))
        q=(-5544,65,2782);assert self.name(q) in AIR and self.name((q[0],64,q[2]))=='minecraft:smooth_stone'
        self.put(q,state('zcraft_decorations:'+stain['id'],facing=stain['facing']))
        stain.update(pos=q,support=(q[0],64,q[2]))
        self.validate_access()
        self.layout.update(furniture=self.cards,decals=self.decals,routes=self.routes,previous_layout=str(BASE),
            seated_body=NEW,wall_gap=gap,wall_occluded_proxy_cells=self.skipped_proxies)
        self.layout['added_objects']=[a if tuple(item['pos'])==OLD else item for item in self.layout['added_objects']]
        surveyed=[[p,self.view.block(p),self.view.entities.get(p)] for p in sorted(self.edits)]
        fingerprint=hashlib.sha256(json.dumps(surveyed,sort_keys=True).encode()).hexdigest()
        assert fingerprint==SURVEY,('Survey',fingerprint)
        return self


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            before=world_hashes(WORLD);plan=SeatPlan(WorldView(WORLD)).build()
            for key in plan.view.roots:
                raw=read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])],*key)[0]
                assert write_nbt(*read_nbt(raw))==raw
            with tempfile.TemporaryDirectory(prefix='b12-seat-stage-',dir=BACKUPS) as folder:
                stage=Path(folder);paths,chunks=stage_plan(plan,stage);halo=add_light_halo(plan,stage,paths,chunks)
                summary=dict(world=str(WORLD),old=OLD,new=NEW,cells=len(plan.edits),wall_gap=plan.layout['wall_gap'],
                    routes=len(plan.routes),block_chunks=len(chunks),light_only_chunks=len(halo),applied=False,game_tested=False)
                assert world_hashes(WORLD)==before
                if not apply:print('SEAT_DRY_RUN_VERIFIED',json.dumps(summary));return
                backup=BACKUPS/('forest-bunker-seat-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                old_sha={p:digest(Path(p)) for p in paths};new_sha={p:digest(stage/Path(p).name) for p in paths}
                for p in paths:
                    path=Path(p);assert path.read_bytes()==plan.view.regions[path]
                    target=backup/'region'/path.name;target.parent.mkdir(exist_ok=True);shutil.copy2(path,target);assert digest(target)==old_sha[p]
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p),operation='destination') for p,b in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                (backup/'layout.json').write_text(json.dumps(plan.layout,indent=2),encoding='utf-8')
                summary.update(backup=str(backup),original_sha256=old_sha,final_sha256=new_sha,world_files_before=before)
                report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                replaced=[]
                try:
                    assert world_hashes(WORLD)==before
                    for p in sorted(paths):assert digest(Path(p))==old_sha[p];os.replace(stage/Path(p).name,p);replaced.append(p)
                    live=WorldView(WORLD)
                    for p,b in plan.edits.items():assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),p
                    after=world_hashes(WORLD);changed={str(Path(p).relative_to(WORLD)) for p in paths}
                    assert after.keys()==before.keys() and all(after[k]==s for k,s in before.items() if k not in changed)
                    summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed));report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                except BaseException:
                    for p in replaced:
                        path=Path(p);fd,tmp=tempfile.mkstemp(prefix='.b12-seat-rollback-',dir=path.parent);os.close(fd)
                        try:shutil.copy2(backup/'region'/path.name,tmp);os.replace(tmp,path)
                        finally:
                            if Path(tmp).exists():Path(tmp).unlink()
                        assert digest(path)==old_sha[p]
                    raise
                print('SEAT_APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='world_files_before'}))
        finally:lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--apply',action='store_true');run(p.parse_args().apply)
