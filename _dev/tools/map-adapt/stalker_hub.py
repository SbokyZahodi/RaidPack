"""Refit the Army Warehouses base as an inhabited stalker hub, offline.

Dry-run by default. Retains the original perimeter, gate, roofs, parade ground,
watch structures, garages and all existing block entities. Only the selected
barrack's low slab platforms are removed to expose its existing full floor.
NPCs and zones are provided separately by the faction-hub runtime catalog.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import itertools
import json
import math
import shutil
import tempfile
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import AIR, INSTANCE, WorldView, digest, stage_plan, state
from dress_nii_offices import intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from rework_svalka_checkpoint import Checkpoint
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = [(-3915, -3892, 82, 89, 655, 682),
          (-3884, -3870, 81, 87, 657, 688),
          (-3962, -3946, 81, 87, 686, 697),
          (-3925, -3917, 82, 86, 590, 612)]
SURVEY_SHA = 'cced2701e227f45c3331c5c8dde6c2f7a3be4197fa234f60731a79f489a2cf5c'
EPS = 1e-5


def survey(view):
    return [[(x, y, z), view.block((x, y, z)), view.entities.get((x, y, z))]
            for a, b, c, d, e, f in BOUNDS for x in range(a, b+1)
            for y in range(c, d+1) for z in range(e, f+1)]


class StalkerHub(Checkpoint):
    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS
        self.routes = []
        self.removed_platforms = []

    def put(self, pos, block, entity=None):
        x, y, z = pos
        assert any(a <= x <= b and c <= y <= d and e <= z <= f
                   for a, b, c, d, e, f in BOUNDS), ('outside hub work envelope', pos)
        assert pos not in self.view.entities, ('protected existing block entity', pos)
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = entity
        self.parts[self.part] += 1

    def prop(self, name, x, y, z, facing='south', role='', tabletop=False):
        self.decor(name, (x, y, z), facing, tabletop=tabletop,
                   group=self.part + ': ' + role)

    def table(self, x, y, z, role, papers=False, equipment=None):
        self.prop('sfz_zhuozi_5', x, y, z, role=role+'; approach from south')
        self.prop('sfz_dengzi', x, y, z+1, 'north', role='seat faces table; side bypass')
        self.prop(equipment or ('sfz_wenjian_33' if papers else 'sfz_gongjuxiang'), x, y+1, z,
                  role='documents on worktop' if papers else 'tools on worktop', tabletop=True)

    def litter(self, entries):
        for name, x, y, z in entries:
            self.prop(name, x, y, z, role='localized traces of use; outside service aisle')

    def refit_barrack(self):
        self.part = 'barrack: remove raised slab platforms; keep full original floor and shell'
        for x in range(-3913, -3893):
            for z in range(657, 681):
                p = x, 83, z
                block = self.current(p)
                if (get(block, 'Name') == 'minecraft:smooth_stone_slab'
                        and get(get(block, 'Properties', {}), 'type') == 'bottom'):
                    assert get(self.current((x, 82, z)), 'Name') not in AIR
                    self.block(x, 83, z, 'air')
                    self.removed_platforms.append(p)

        self.part = 'barrack west wing: four sleeping bays and personal kit'
        for z in (659, 665, 671, 677):
            self.prop('sfz_tiejiachuang', -3912, 83, z, 'south',
                      role='bed along west wall; access from central aisle on east')
        self.prop('sfz_zhixiang', -3912, 83, 663, role='personal kit at foot of first bed')
        self.prop('sfz_gongjuxiang', -3912, 83, 675, role='shared boot and clothing repair kit')
        self.litter([('sfz_shuipinglaji', -3911, 83, 658),
                     ('sfz_laji', -3911, 83, 669),
                     ('sfz_sanluodebaozhi', -3910, 83, 679)])

        self.part = 'barrack northeast room: commander and radio records'
        self.table(-3896, 83, 659, 'dispatch, radio and contract desk', equipment='sfz_laoshishouyinji')
        self.prop('sfz_wenjiangui', -3894, 83, 663, 'east',
                  role='records cabinet back against east wall; west access')
        self.prop('sfz_zhixiang', -3902, 83, 658,
                  role='outgoing expedition paperwork at north wall')
        self.litter([('sfz_wenjian_33', -3902, 83, 664),
                     ('sfz_shuipinglaji', -3895, 83, 665)])

        self.part = 'barrack middle room: first aid and convalescence'
        self.prop('sfz_tiejiachuang', -3896, 83, 669, 'south',
                  role='patient cot against east side; medic approaches from west')
        self.table(-3901, 83, 669, 'medical preparation bench', equipment='sfz_dakaideyiliaoxiang')
        self.prop('sfz_zhixiang', -3894, 83, 674,
                  role='closed bandage and consumable stock beside east wall')
        self.litter([('sfz_sanluodebaozhi', -3902, 83, 674),
                     ('sfz_shuipinglaji', -3895, 83, 673)])

        self.part = 'barrack southeast room: expedition briefing and resting'
        self.table(-3896, 83, 678, 'shared map and route planning', papers=True)
        self.prop('sfz_zhixiang', -3902, 83, 678, role='packed expedition rations by room boundary')
        self.litter([('sfz_laji_4', -3899, 83, 678),
                     ('sfz_shuipinglaji', -3894, 83, 680)])
        self.routes.append(dict(name='barrack main aisle and service bays',
            start=(-3907,83,680), box=(-3913,-3894,657,680),
            targets=[(-3910,660),(-3910,672),(-3898,662),(-3898,672),(-3898,679)]))

    def workshop(self):
        self.part = 'east barrack west hall: weapon repair and spares'
        self.table(-3881, 82, 660, 'technician workbench')
        self.prop('sfz_huojia', -3883, 82, 665, 'west',
                  role='spares rack back against west wall; approach from east')
        self.prop('sfz_gongjuxiang', -3882, 82, 668, role='heavy hand tools beside spares rack')
        self.prop('sfz_youtong', -3873, 82, 659, role='closed lubricant drum by north wall')
        self.litter([('sfz_laji_5', -3882, 82, 663),
                     ('sfz_shuipinglaji', -3873, 82, 662),
                     ('sfz_zhixiang', -3873, 82, 667)])

        self.part = 'east barrack west hall: quartermaster and expedition stock'
        self.prop('sfz_huojia', -3883, 82, 675, 'west',
                  role='ration and equipment rack at west wall; east service face')
        self.prop('sfz_cangkuxiangzi', -3881, 82, 681,
                  role='ready expedition supplies beside south wall; north access')
        self.prop('sfz_wuqimuxiang', -3874, 82, 678,
                  role='secured weapon case along east wall; west access')
        self.prop('sfz_zhixiangdui', -3873, 82, 673,
                  role='opened packaging at incoming-stock end')
        self.litter([('sfz_laji', -3882, 82, 679),
                     ('sfz_laji_4', -3873, 82, 684),
                     ('sfz_sanluodebaozhi', -3882, 82, 672)])
        self.routes.append(dict(name='technician and quartermaster hall',
            start=(-3877,82,685),box=(-3883,-3872,658,686),
            targets=[(-3878,662),(-3880,666),(-3880,676),(-3876,680)]))

    def shelter(self):
        self.part = 'existing south courtyard shelter: eating, planning and rest'
        self.table(-3956,82,689,'shared meal table',papers=True)
        self.prop('sfz_dengzi',-3958,82,689,'east',role='second meal seat faces table from west')
        self.prop('sfz_cangkuxiangzi',-3950,82,689,
                  role='sheltered ration stock by rear edge; south access')
        self.prop('sfz_youtong',-3961,82,689,
                  role='closed clean-water drum at sheltered side; north access')
        self.litter([('sfz_shuipinglaji',-3960,82,686),
                     ('sfz_sanluodebaozhi',-3954,82,687),
                     ('sfz_laji',-3947,82,689),
                     ('sfz_laji_4',-3948,82,687)])
        self.routes.append(dict(name='courtyard meal shelter', start=(-3950,82,685),
            box=(-3962,-3946,685,690),targets=[(-3955,690),(-3950,687),(-3960,688)]))

    def gate(self):
        self.part = 'north entrance: guarded receiving point; central road stays clear'
        self.prop('sfz_gongjuxiang',-3922,83,606,role='guard equipment at west edge of elevated road')
        self.prop('sfz_wenjian_33',-3922,83,610,role='check-in papers by guard position')
        self.routes.append(dict(name='north gate bridge',start=(-3921,83,591),
            box=(-3924,-3918,590,612),targets=[(-3921,611)]))

    def validate(self):
        connectivity = {}
        for route in self.routes:
            a,b,c,d = route['box']; y = route['start'][1]
            def clear(x,z):
                body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
                return (all(get(self.current((x,yy,z)),'Name') in AIR for yy in (y,y+1))
                        and not any(intersects(body,b) for b,_,_ in self.boxes)
                        and get(self.current((x,y-1,z)),'Name') not in AIR)
            start=route['start'][0],route['start'][2]
            assert clear(*start),('route start',route['name'],start)
            seen={start};todo=deque([start])
            while todo:
                x,z=todo.popleft()
                for q in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                    if a<=q[0]<=b and c<=q[1]<=d and q not in seen and clear(*q):
                        seen.add(q);todo.append(q)
            assert set(route['targets'])<=seen,('inaccessible service approach',route['name'],set(route['targets'])-seen)
            connectivity[route['name']]=len(seen)
        catalog=json.loads(Path(__file__).with_name('stalker_hub_catalog.json').read_text(encoding='utf8'))
        destinations=[('arrival',catalog['arrival'])]+[(s['id'],s['position']) for s in catalog['stations']]
        for identifier,position in destinations:
            x,y,z=position['x'],position['y'],position['z']
            body=(x-.4,y,z-.4,x+.4,y+1.9,z+.4)
            assert not any(intersects(body,b) for b,_,_ in self.boxes),('NPC/model collision',identifier)
            for q in itertools.product(*(range(math.floor(body[i]+EPS),
                                               math.ceil(body[i+3]-EPS)) for i in range(3))):
                assert get(self.current(q),'Name') in AIR,('NPC/architecture collision',identifier,q)
            floor=self.current((int(x//1),int(y)-1,int(z//1)))
            name=get(floor,'Name')
            assert name not in AIR,('NPC unsupported',identifier)
            assert not (name.endswith('_slab') and get(get(floor,'Properties',{}),'type')=='bottom'),('NPC floats above slab',identifier)
        return dict(connected_route_cells=connectivity,person_box=[.8,1.9],
                    arrival_and_npc_stations_checked=len(destinations),
                    model_validation='Installed JSON elements, stable floor contacts and FULL collision footprints.',
                    limitations='Static data only. Lighting, game collision and visual quality require user acceptance.')


def build(view):
    actual=hashlib.sha256(json.dumps(survey(view),sort_keys=True).encode()).hexdigest()
    assert actual==SURVEY_SHA, ('Stalker base changed since survey or already applied',actual)
    plan=StalkerHub(view)
    try:
        plan.refit_barrack();plan.workshop();plan.shelter();plan.gate()
        plan.edits={p:s for p,s in plan.edits.items() if s!=view.block(p) or plan.bes.get(p)!=view.entities.get(p)}
        plan.bes={p:b for p,b in plan.bes.items() if p in plan.edits}
        plan.validation=plan.validate()
        plan.summary=dict(parts=dict(plan.parts),decor=len(plan.anchors),
                          removed_low_platform_cells=len(plan.removed_platforms),survey_sha256=actual)
        return plan
    except BaseException:
        plan.jar.close()
        raise


def run(apply=False):
    assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
    with locked(WORLD):
        view=WorldView(WORLD)
        plan=build(view)
        try:
            for root in view.roots.values():
                assert read_nbt(write_nbt('',root))[1]==root,'Lossless NBT round-trip failed'
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='stalker-hub-stage-',dir=BACKUPS) as tmp:
                stage=Path(tmp)
                paths,chunks=stage_plan(plan,stage)
                halo=add_light_halo(plan,stage,paths,chunks)
                summary=dict(world=str(WORLD),cells=len(plan.edits),decor=len(plan.anchors),
                    block_entities=len(plan.bes),geometry_chunks=len(chunks),light_only_chunks=len(halo),
                    regions=sorted(paths),summary=plan.summary,validation=plan.validation,
                    applied=False,game_tested=False,template_updated=False)
                if not apply:
                    print('DRY_RUN_VERIFIED',json.dumps(summary,ensure_ascii=False),flush=True)
                    return summary
                before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
                backup=BACKUPS/('stalker-hub-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup/'region').mkdir(parents=True)
                original={p:hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
                final={p:digest(stage/Path(p).name) for p in paths}
                for p in sorted(paths):
                    assert digest(Path(p))==original[p],('Source changed',p)
                    shutil.copy2(p,backup/'region'/Path(p).name)
                    assert digest(backup/'region'/Path(p).name)==original[p]
                journal=[dict(pos=p,before=view.block(p),after=s,before_entity=view.entities.get(p),
                              after_entity=plan.bes.get(p)) for p,s in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup),original_sha256=original,final_sha256=final,
                               anchors=plan.anchors,world_files_before=before,template_files_before=template)
                report=backup/'report.json'
                report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert manifest(WORLD)==before,'World changed before publication'
                    assert manifest(INSTANCE/'projecty/projecty-world')==template
                    for p in sorted(paths):
                        atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                    live=WorldView(WORLD)
                    for p,s in plan.edits.items():
                        assert live.block(p)==s,('Live block mismatch',p)
                        assert live.entities.get(p)==plan.bes.get(p),('Live block entity mismatch',p)
                    expected=dict(before)
                    expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in final.items()})
                    assert manifest(WORLD)==expected,'Unexpected world file changed'
                    assert manifest(INSTANCE/'projecty/projecty-world')==template,'Template changed'
                    summary.update(applied=True,template_unchanged=True,
                                   unchanged_world_files_verified=len(before)-len(paths))
                    report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                    assert manifest(WORLD)==before,'Rollback mismatch'
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in
                      ('anchors','world_files_before','template_files_before')},ensure_ascii=False),flush=True)
                return summary
        finally:
            plan.jar.close()


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)








