"""Add 25 functional loot containers to the existing military bunker, offline.

Dry-run by default. Never changes loot rolls/configuration or starts Minecraft.
"""
from __future__ import annotations
import argparse
import gzip
import hashlib
import json
import os
import shutil
import tempfile
import tomllib
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from rework_military_bunker import Bunker, WORLD, BACKUPS, ROOMS, world_hashes
from dress_agroprom import AIR, INSTANCE, WorldView, inside, stage_plan, digest, verify_changed, state
from fortify_military_warehouse import refresh_chunk_timestamps
from nbtlib import get, read_nbt, write_nbt
import smooth_terrain as terrain

BASE_RECEIPT=BACKUPS/'smooth-military-bunker-20261016T003257Z/report.json'
PREFIX='smooth-bunker-loot-'


class LootPlan(Bunker):
    def __init__(self, view):
        super().__init__(view)
        base=json.loads(BASE_RECEIPT.read_text(encoding='utf-8'))
        self.cards=base['furniture_cards'].copy()
        self.trucks=base['trucks']
        self.rooms=base['rooms']
        self.targets=[(r['target'],tuple(r['points'][-1])) for r in base['routes']]
        for a in self.cards:
            assert view.block(tuple(a['pos']))==state('zcraft_decorations:'+a['id'],facing=a['facing']), ('Existing furniture differs',a['pos'])
            self.boxes.extend((b,a['id'],a['pos']) for b in self.visual_boxes(a['id'],a['pos'],a['facing']))
        config=tomllib.loads((INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8-sig'))
        self.allow={s if ':' in s else 'zcraft_decorations:'+s for s in config['decorCrateBlocks']}

    def put(self,p,block,entity=None):
        x,y,z=p
        assert any(x0<x<x1 and z0<z<z1 and 67<=y<roof
                   for x0,x1,z0,z1,roof in ROOMS.values()), ('Outside room interior',p)
        assert get(self.view.block(p),'Name') in AIR and p not in self.view.entities, ('Existing data would be replaced',p)
        assert p not in self.edits, ('New containers share a cell',p)
        self.edits[p]=block
        if entity:self.bes[p]=entity

    def loot(self,name,p,facing,category,group,use,wall=None,tabletop=False):
        assert 'zcraft_decorations:'+name in self.allow, ('Not enabled in installed config',name)
        assert inside(p[0]+.5,p[2]+.5,self.view.boundary['points']), ('Outside raid boundary',p)
        for zone in self.view.zones['objects']:
            if zone.get('type')=='safe' and 'min' in zone:
                a,b=zone['min'],zone['max']
                assert not (a['x']<=p[0]<=b['x'] and a['y']<=p[1]<=b['y'] and a['z']<=p[2]<=b['z']), ('Inside safe zone',p)
        super().decor(name,p,facing,role=category,group=group,use=use,wall=wall,tabletop=tabletop)
        self.anchors[-1]['loot_category']=category

    def build(self):
        # Garage loading store: a coherent wall row outside vehicle manoeuvring.
        for z in (2087,2090,2093):
            self.loot('sfz_cangkuxiangzi',(-5466,67,z),'east','supply','garage loading store',(-5464.5,67,z+.5),wall=(0,-5466,'min'))
        self.loot('sfz_qiangguizi',(-5454,67,2082),'south','weapon','garage arms issue',(-5454,67,2084.5),wall=(2,2082,'min'))
        for x in (-5453,-5450):
            self.loot('sfz_csdanyaoxiang',(x,67,2084),'north','ammo','garage arms issue',(x+.5,67,2083.5))
        for z in (2096,2099):
            self.loot('sfz_gongjuxiang',(-5448,67,z),'west','tool','garage service kit',(-5449.5,67,z+.5))
        self.loot('sfz_yiliaoxiangzi',(-5449,67,2105),'north','medical','garage first aid',(-5448.5,67,2104.5))
        self.loot('sfz_peijianxiang',(-5458,67,2082),'south','tool','garage repair bench',(-5457.5,67,2084.0))
        # Communications: classified records and evacuation luggage.
        for x in (-5463,-5459):
            self.loot('zi_liao_xiang_1',(x,67,2118),'north','safe','communications document archive',(x+.5,67,2116.5),wall=(2,2119,'max'))
        self.loot('sfz_baoxiangui',(-5452,67,2115),'west','safe','communications east archive',(-5453.5,67,2115.5),wall=(0,-5451,'max'))
        self.loot('sfz_baoxiangui',(-5466,67,2108),'south','safe','dispatcher secure storage',(-5465.5,67,2110.5),wall=(2,2108,'min'))
        self.loot('sfz_xlx_1',(-5466,67,2116),'east','personal','briefing evacuation luggage',(-5464.5,67,2116.5))
        # Shift room: one personal case per bunk, communal rations and first aid.
        for x,z,use in [(-5490,2080,(-5489.5,67,2082.5)),(-5485,2080,(-5484.5,67,2082.5)),
                        (-5493,2095,(-5492.5,67,2093.5)),(-5487,2095,(-5486.5,67,2093.5))]:
            self.loot('sfz_xlx_1',(x,67,z),'north','personal','bunk personal effects',use)
        self.loot('sfz_cangkuxiangzi',(-5494,67,2087),'east','supply','shift mess provisions',(-5492.5,67,2087.5),wall=(0,-5494,'min'))
        self.loot('sfz_yiliaoxiangzi',(-5490,68,2087),'south','medical','shift mess first aid',(-5490.5,67,2086.5),tabletop=True)
        # Generator service stock; the breaker panel and rear service aisle stay clear.
        for x,z,facing,use in [(-5464,2072,'east',(-5462.5,67,2072.5)),(-5452,2071,'west',(-5453.5,67,2072.5))]:
            self.loot('sfz_peijianxiang',(x,67,z),facing,'tool','diesel spares',use)
        for x,z,facing,use in [(-5464,2075,'east',(-5462.5,67,2075.5)),(-5452,2078,'west',(-5453.5,67,2078.5))]:
            self.loot('sfz_gongjuxiang',(x,67,z),facing,'tool','diesel service kit',use)
        assert len(self.anchors)==25
        self.validate_access()
        return self


def run(apply=False, *, plan_factory=LootPlan, backup_prefix=PREFIX,
        validation='Plan-specific placement checks; model elements, support, wall contacts, '
                   'cached collisions; 0.8x1.9 routes to existing/new targets; exact NBT; unchanged metadata/cells/BE/chunks'):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            assert not any(json.loads(p.read_text()).get('applied') for p in BACKUPS.glob(backup_prefix+'*/report.json')), 'Already applied: revise selectively'
            plan=plan_factory(WorldView(WORLD))
            try:
                plan.build()
                journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
                geometry={(x//16,z//16) for x,y,z in plan.edits}
                halo={(cx+dx,cz+dz) for cx,cz in geometry for dx in (-1,0,1) for dz in (-1,0,1)}
                for cx,cz in halo-geometry:
                    p=(cx*16,0,cz*16);plan.edits[p]=plan.view.block(p)
                    if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
                for cx,cz in halo:
                    plan.view.root(cx*16,cz*16)
                    raw=terrain.read_chunk_from_region(plan.view.regions[Path(plan.view.originals[cx,cz][0])],cx,cz)[0]
                    assert write_nbt(*read_nbt(raw))==raw
                with tempfile.TemporaryDirectory(prefix='bunker-loot-stage-',dir=BACKUPS) as folder:
                    stage=Path(folder);paths,changes=stage_plan(plan,stage)
                    for raw in paths:refresh_chunk_timestamps(stage/Path(raw).name,[c for c in changes if plan.view.originals[c][0]==raw])
                    summary=dict(world=str(WORLD),applied=False,game_tested=False,added_objects=len(plan.anchors),
                                 added_containers=sum('loot_category' in a for a in plan.anchors),
                                 categories=dict(Counter(a['loot_category'] for a in plan.anchors if 'loot_category' in a)),
                                 features=dict(plan.features),cells=len(journal),
                                 geometry_chunks=len(geometry),lighting_halo_chunks=len(halo-geometry),
                                 furniture_cards=plan.cards,routes=plan.routes,rooms=plan.rooms,trucks=plan.trucks,
                                 validation=validation)
                    brief={k:v for k,v in summary.items() if k not in ('furniture_cards','routes','rooms','trucks')}
                    if not apply:print('DRY_RUN_VERIFIED',json.dumps(brief));return
                    original=world_hashes(WORLD);template=world_hashes(INSTANCE/'projecty/projecty-world')
                    backup=BACKUPS/(backup_prefix+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                    originals={Path(raw):plan.view.regions[Path(raw)] for raw in paths}
                    summary.update(backup=str(backup),original_sha256={str(p):digest(p) for p in originals},
                                   final_sha256={str(p):digest(stage/p.name) for p in originals})
                    for p,raw in originals.items():
                        assert p.read_bytes()==raw
                        (backup/p.name).write_bytes(raw)
                        assert digest(backup/p.name)==summary['original_sha256'][str(p)]
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                    replaced=[]
                    try:
                        for p,raw in originals.items():assert p.read_bytes()==raw
                        for p in originals:
                            fd,name=tempfile.mkstemp(prefix='.bunker-loot-',suffix='.tmp',dir=p.parent)
                            try:
                                with os.fdopen(fd,'wb') as stream:
                                    stream.write((stage/p.name).read_bytes());stream.flush();os.fsync(stream.fileno())
                                assert digest(Path(name))==summary['final_sha256'][str(p)]
                                os.replace(name,p);replaced.append(p)
                            finally:
                                if Path(name).exists():Path(name).unlink()
                        actual=WorldView(WORLD)
                        for p,b in plan.edits.items():assert actual.block(p)==b and actual.entities.get(p)==plan.bes.get(p)
                        for raw in paths:
                            data=Path(raw).read_bytes()
                            for key,allowed in changes.items():
                                if plan.view.originals[key][0]==raw:
                                    verify_changed(plan.view.roots[key],read_nbt(terrain.read_chunk_from_region(data,*key)[0])[1],key,allowed,plan.edits,plan.bes)
                        final=world_hashes(WORLD);changed={str(p.relative_to(WORLD)) for p in originals}
                        assert final.keys()==original.keys() and all(final[k]==v for k,v in original.items() if k not in changed)
                        assert template==world_hashes(INSTANCE/'projecty/projecty-world')
                        summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(final)-len(changed))
                        report.write_text(json.dumps(summary,indent=2),encoding='utf-8')
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup/p.name,p)
                            assert p.read_bytes()==originals[p]
                        raise
                    print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('furniture_cards','routes','rooms','trucks')}))
            finally:plan.jar.close()
        finally:lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
