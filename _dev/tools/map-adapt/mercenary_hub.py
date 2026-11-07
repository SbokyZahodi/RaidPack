"""Refit the existing Dark Valley factory as a mercenary base, offline.

Dry-run by default. --apply publishes a locked, backed-up, staged transaction.
Only the working projecty-world is editable; entities and zones belong to the
parent integration. Existing factory masonry, roofs, machinery and roads remain.
"""
from __future__ import annotations

import argparse
import copy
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
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest
from upgrade_svalka_west import West

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
# This is the fenced northern factory, north of the preserved X-18 complex.
HUB_BOUNDS = (-3348, -3238, 70, 104, 2099, 2248)
BOUNDS = [(-3345, -3250, 73, 81, 2107, 2158)]
SURVEY_SHA = 'cdc14b97a88c0bf61f161e0770512a51b40778cfc5c867ac6b7e8b63e83f22df'
ARRIVAL = (-3331.5, 74., 2155.5, -90.)
STATIONS = [
    dict(id='commander', name='Коршун', role='commander', pos=(-3288.5,74.,2111.5), yaw=0.),
    dict(id='technician', name='Штифт', role='technician', pos=(-3276.5,74.,2132.5), yaw=180.),
    dict(id='medic', name='Пластырь', role='medic', pos=(-3257.5,74.,2118.5), yaw=90.),
    dict(id='quartermaster', name='Кладовщик', role='quartermaster', pos=(-3272.5,74.,2123.5), yaw=180.),
    dict(id='gate_guard', name='Рубеж', role='guard', pos=(-3340.5,74.,2155.5), yaw=90.),
    dict(id='yard_guard', name='Ворон', role='guard', pos=(-3269.5,74.,2148.5), yaw=90.),
    dict(id='radio_operator', name='Эфир', role='resident', pos=(-3280.5,74.,2111.5), yaw=0.),
    dict(id='resident', name='Беркут', role='resident', pos=(-3306.5,74.,2116.5), yaw=-90.),
]


def fingerprint(view):
    h=hashlib.sha256()
    for a,b,c,d,e,f in BOUNDS:
        for p in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
            block=view.block(p)
            h.update(json.dumps([p,block,view.entities.get(p)],sort_keys=True,separators=(',',':')).encode())
    return h.hexdigest()


class MercenaryBase(OfficePlan):
    full_support = West.full_support
    decor = West.decor

    def __init__(self, view):
        super().__init__(view)
        self.bounds=BOUNDS
        self.group=''
        self.features=Counter()
        self.support_cards=[]
        self.original_fingerprint=fingerprint(view)
        if SURVEY_SHA:
            assert self.original_fingerprint==SURVEY_SHA, 'Factory changed since survey or already refitted'
        # Existing models are included even if their anchor is outside an edit.
        a,b,c,d,e,f=BOUNDS[0]
        for p in itertools.product(range(a-3,b+4),range(c,d+3),range(e-3,f+4)):
            block=view.block(p);name=get(block,'Name')
            if name.startswith('zcraft_decorations:') and not name.endswith(':collision_proxy'):
                facing=get(get(block,'Properties',{}),'facing','north')
                self.boxes.extend((box,name,p) for box in self.visual_boxes(name.split(':')[1],p,facing))

    def put(self,p,block,entity=None):
        assert any(a<=p[0]<=b and c<=p[1]<=d and e<=p[2]<=f for a,b,c,d,e,f in BOUNDS), ('Bounds',p)
        assert p not in self.view.entities, ('Existing block entity',p)
        assert p not in self.edits, ('Double write',p)
        assert get(self.view.block(p),'Name') in AIR, ('Existing geometry retained',p,self.view.block(p))
        self.edits[p]=copy.deepcopy(block)
        if entity is not None:self.bes[p]=copy.deepcopy(entity)

    def item(self,name,p,facing='north',*,tabletop=False):
        self.decor(name,p,facing,tabletop=tabletop)
        self.features[self.group]+=1

    def furnish(self):
        # Warehouse west bay: six real sleeping places, equipment and mess.
        self.group='north warehouse: barracks and personal kit'
        for x in (-3313,-3309,-3305,-3301):
            self.item('sfz_mubanchuang',(x,74,2126),'north')
            self.item('sfz_dengshanbao',(x,74,2123),'north')
        for x in (-3313,-3309):
            self.item('sfz_mubanchuang',(x,74,2109),'south')
        for x in (-3305,-3302,-3299):
            self.item('sfz_huojiaman',(x,74,2108),'south')
        self.item('sfz_zhuozi_4',(-3312,74,2116),'south')
        self.item('sfz_dengzi',(-3312,74,2118),'north')
        self.item('sfz_dengzi',(-3310,74,2116),'east')
        self.item('sfz_yiliaoxiangzi',(-3312,75,2116),'south',tabletop=True)

        # Central brick bay: a formal commander desk, radio desk and briefing.
        self.group='north warehouse: command and communications'
        self.item('dian_nao_zhuo',(-3289,74,2109),'south')
        self.item('sfz_wenjiangui',(-3293,74,2108),'north')
        self.item('sfz_baoxiangui',(-3293,74,2111),'east')
        self.item('dian_nao_zhuo',(-3281,74,2109),'south')
        self.item('sfz_wenjiangui',(-3277,74,2108),'north')
        self.item('sfz_zmzhuozi',(-3286,74,2123),'north')
        for x in (-3287,-3285):
            self.item('sfz_dengzi',(x,74,2121),'south')
            self.item('sfz_dengzi',(x,74,2125),'north')
        self.item('sfz_wenjian_34',(-3286,75,2123),'north',tabletop=True)

        # South wall supply row fronts the unobstructed centre of the bay.
        self.group='north warehouse: armoury and supplies'
        self.item('sfz_qiangguizi',(-3275,74,2126),'north')
        self.item('sfz_huojiaman',(-3270,74,2126),'north')
        self.item('sfz_csdanyaoxiang',(-3272,74,2125),'north')
        self.item('sfz_cangkuxiangzi',(-3271,74,2109),'south')
        self.item('sfz_peijianxiang',(-3274,74,2109),'south')

        # East bay: two screened treatment places with clean use strip.
        self.group='north warehouse: clinic'
        self.item('sfz_mubanchuang',(-3262,74,2109),'south')
        self.item('sfz_mubanchuang',(-3258,74,2109),'south')
        self.item('sfz_zhuozi_4',(-3254,74,2124),'south')
        self.item('sfz_yiliaoxiangzi',(-3254,75,2124),'south',tabletop=True)
        self.item('sfz_huojia',(-3251,74,2110),'west')
        self.item('sfz_yiliaoxiangzi',(-3251,74,2112),'west')
        self.item('sfz_zhixiang',(-3263,74,2124),'north')
        self.item('sfz_dengzi',(-3261,74,2114),'south')

        # Yard workshop. The north warehouse wall is its rear architectural tie.
        self.group='yard: workshop and repair stock'
        self.item('sfz_zhuozi_4',(-3279,74,2129),'south')
        self.item('sfz_zhuozi_4',(-3275,74,2129),'south')
        self.item('sfz_gongjuxiang',(-3279,75,2129),'south',tabletop=True)
        self.item('sfz_peijianxiang',(-3275,75,2129),'south',tabletop=True)
        self.item('sfz_cangkuxiangzi',(-3283,74,2129),'south')
        self.item('sfz_huojia',(-3286,74,2129),'south')
        self.item('sfz_zhixiang',(-3286,74,2132),'south')

        # West entrance remains four blocks wide; watch post sits beside it.
        self.group='west gate: controlled entrance and watch'
        self.item('sfz_zhuozi_4',(-3337,74,2150),'east')
        self.item('sfz_dengzi',(-3335,74,2150),'west')
        self.item('sfz_csdanyaoxiang',(-3338,74,2148),'south')
        self.item('sfz_zhixiang',(-3335,74,2148),'south')

        # Litter is clustered by use; the clinic's central strip remains clean.
        litter=[
            ('barracks kit', 'sfz_laji_4',(-3314,74,2122)),
            ('barracks kit', 'sfz_laji_5',(-3311,74,2124)),
            ('barracks kit', 'sfz_shuipinglaji',(-3307,74,2124)),
            ('barracks kit', 'sfz_laji_4',(-3303,74,2122)),
            ('barracks mess','sfz_laji_5',(-3299,74,2110)),
            ('barracks mess','sfz_shuipinglaji',(-3303,74,2110)),
            ('command paperwork','sfz_sanluodebaozhi',(-3292,74,2113)),
            ('command paperwork','sfz_laji_4',(-3287,74,2109)),
            ('radio paperwork','sfz_sanluodebaozhi',(-3279,74,2111)),
            ('radio paperwork','sfz_laji_5',(-3277,74,2110)),
            ('supply wrappers','sfz_laji_4',(-3273,74,2124)),
            ('supply wrappers','sfz_laji_5',(-3271,74,2124)),
            ('clinic receiving packages','sfz_laji_4',(-3258,74,2124)),
            ('clinic receiving packages','sfz_laji_5',(-3252,74,2122)),
            ('workshop loose parts','sfz_laji_4',(-3284,74,2132)),
            ('workshop loose parts','sfz_laji_5',(-3282,74,2131)),
            ('workshop loose parts','sfz_shuipinglaji',(-3274,74,2132)),
            ('workshop loose parts','sfz_laji_4',(-3273,74,2129)),
            ('gate packaging','sfz_laji_4',(-3333,74,2149)),
            ('gate packaging','sfz_shuipinglaji',(-3333,74,2151)),
        ]
        for group,n,p in litter:
            self.group='floor traces: '+group
            self.item(n,p)

    def architecture(self):
        # Steel-grey / muted blue affiliation markers are mounted in the yard.
        # Their new poles are self-supported, not attached to unverified models.
        self.group='yard: base lighting and affiliation'
        for x,z in [(-3330,2152),(-3318,2132),(-3290,2132),(-3254,2132)]:
            assert self.full_support((x,73,z)), ('Light footing',x,z)
            for y in range(74,78):self.put((x,y,z),state('cobblestone_wall',up='true',north='none',south='none',east='none',west='none',waterlogged='false'))
            self.put((x,78,z),state('lantern',hanging='false',waterlogged='false'))
        # A small grounded pennant by the arrival, clear of the historic gate.
        assert self.full_support((-3330,73,2158)), 'Pennant footing'
        for y in range(74,80):self.put((-3330,y,2158),state('iron_bars',north='false',south='false',east='true' if y>=78 else 'false',west='false',waterlogged='false'))
        for x in (-3329,-3328):
            for y in (78,79):self.put((x,y,2158),state('blue_wool' if x==-3329 else 'gray_wool'))
        # Workshop weather cover attaches to the existing warehouse south wall.
        # Two full-footing steel-toned posts support its front beam; the back
        # roof edge bears on the original warehouse wall at Z=2127.
        for x in (-3288,-3272):
            assert self.full_support((x,73,2135)), ('Workshop footing',x)
            for y in range(74,78):
                self.put((x,y,2135),state('cobblestone_wall',up='true',north='none',south='none',east='none',west='none',waterlogged='false'))
        for x,z in itertools.product(range(-3288,-3271),range(2128,2136)):
            assert get(self.current((x,78,2127)),'Name')=='minecraft:bricks', ('Workshop rear roof contact',x)
            self.put((x,78,z),state('stone_brick_slab',type='bottom',waterlogged='false'))
        self.features['yard: supported workshop weather cover']=1

    def clear(self,x,z):
        if not self.full_support((x,73,z)):return False
        if any(get(self.current((x,y,z)),'Name') not in AIR for y in (74,75)):return False
        prism=(x+.1,74,z+.1,x+.9,75.9,z+.9)
        return not any(intersects(prism,b) for b,_,_ in self.boxes)

    def validate(self):
        a,b,c,d=-3344,-3250,2108,2158
        start=(-3332,2155)
        targets={s['id']:(math.floor(s['pos'][0]),math.floor(s['pos'][2])) for s in STATIONS}
        assert self.clear(*start), ('Arrival not clear',start)
        queue=deque([start]);seen={start};parent={}
        while queue:
            p=queue.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                q=p[0]+dx,p[1]+dz
                if a<=q[0]<=b and c<=q[1]<=d and q not in seen and self.clear(*q):
                    seen.add(q);parent[q]=p;queue.append(q)
        assert all(p in seen for p in targets.values()), ('NPC unreachable',[(k,p) for k,p in targets.items() if p not in seen])
        routes=[]
        for name,target in targets.items():
            route=[target]
            while route[-1]!=start:route.append(parent[route[-1]])
            routes.append(dict(target=name,prism=[.8,1.9],points=[(x,74,z) for x,z in reversed(route)]))
        # Explicit gate reserve and common warehouse cross-aisle.
        for x,z in itertools.product(range(-3344,-3320),range(2153,2157)):
            assert self.clear(x,z), ('Gate corridor',x,z)
        self.validation=dict(routes=routes,gate_clear_width=4,model_supports=self.support_cards,
                             clinic_clean_strip='The treatment access and NPC use strip are deliberately kept free of litter',
                             retained='Factory buildings, roofs, machinery, fence, road, underground and block entities')
        self.summary=dict(cells=len(self.edits),props=len(self.anchors),features=dict(self.features),
                          survey_sha=self.original_fingerprint,bounds=HUB_BOUNDS,arrival=ARRIVAL,npc_stations=STATIONS)
        return self.validation


def build(view):
    p=MercenaryBase(view)
    try:
        p.furnish();p.architecture();p.validate();return p
    except BaseException:
        p.jar.close();raise


def run(apply=False):
    assert WORLD.name=='projecty-world' and WORLD.parent.name=='saves'
    with locked(WORLD):
        view=WorldView(WORLD);plan=build(view)
        try:
            for root in view.roots.values():assert read_nbt(write_nbt('',root))[1]==root, 'NBT round-trip'
            BACKUPS.mkdir(parents=True,exist_ok=True)
            with tempfile.TemporaryDirectory(prefix='mercenary-hub-stage-',dir=BACKUPS) as folder:
                stage=Path(folder);paths,chunks=stage_plan(plan,stage)
                halo=add_light_halo(plan,stage,paths,chunks)
                summary=dict(world=str(WORLD),summary=plan.summary,validation=plan.validation,
                             cells=len(plan.edits),block_entities=len(plan.bes),geometry_chunks=len(chunks),
                             light_only_chunks=len(halo),regions=sorted(paths),applied=False,game_tested=False,
                             template_updated=False)
                brief={k:v for k,v in summary.items() if k not in ('summary','validation')}
                print('DRY_RUN_VERIFIED',json.dumps(brief),flush=True)
                print('BASE_SUMMARY',json.dumps(plan.summary,ensure_ascii=False),flush=True)
                if not apply:return summary
                before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
                backup=BACKUPS/('mercenary-hub-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                (backup/'region').mkdir(parents=True)
                originals={p:hashlib.sha256(view.regions[Path(p)]).hexdigest() for p in paths}
                final={p:digest(stage/Path(p).name) for p in paths}
                for p in sorted(paths):
                    assert digest(Path(p))==originals[p], ('Source changed',p)
                    shutil.copy2(p,backup/'region'/Path(p).name)
                    assert digest(backup/'region'/Path(p).name)==originals[p]
                journal=[dict(pos=p,before=view.block(p),after=s,before_entity=view.entities.get(p),after_entity=plan.bes.get(p)) for p,s in sorted(plan.edits.items())]
                (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                summary.update(backup=str(backup),original_sha256=originals,final_sha256=final,world_files_before=before,template_files_before=template)
                report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                replaced=[]
                try:
                    assert manifest(WORLD)==before, 'World changed before publication'
                    assert manifest(INSTANCE/'projecty/projecty-world')==template
                    for p in sorted(paths):atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                    live=WorldView(WORLD)
                    for p,s in plan.edits.items():
                        assert live.block(p)==s, ('Live block mismatch',p)
                        assert live.entities.get(p)==plan.bes.get(p), ('Live BE mismatch',p)
                    expected=dict(before);expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in final.items()})
                    assert manifest(WORLD)==expected, 'Unexpected world file changed'
                    assert manifest(INSTANCE/'projecty/projecty-world')==template, 'Template changed'
                    summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-len(paths))
                    report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                except BaseException:
                    for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                    assert manifest(WORLD)==before, 'Rollback mismatch'
                    raise
                print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k not in ('summary','validation','world_files_before','template_files_before')}),flush=True)
                return summary
        finally:plan.jar.close()


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    args=parser.parse_args();run(args.apply)
