"""Authored checkpoint rebuild at -4140 / 2625, saves/projecty-world.

Offline only. Exact survey precondition, dry-run default, exclusive world lock,
staged/verified MCA, retained backup + cell journal and guarded repeat refusal.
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
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, DIRECTION, HORIZONTAL, INSTANCE, WorldView,
                           digest, packed_position, stage_plan, state,
                           unpacked_position)
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from rework_nii_complex import hashes

WORLD = INSTANCE / 'saves/projecty-world'
BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-4156, -4120, 72, 86, 2605, 2644)
SURVEY_SHA = '9ebb1a0247059073e8a521838f125f22c9967d956d37402660b5ed4f166aeb72'
EPS = 1e-5


class Checkpoint(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.parts = Counter()
        self.part = ''
        self.existing_decor_removed = []

    def put(self, pos, block, entity=None):
        x, y, z = pos
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('bounds', pos)
        old_be = self.view.entities.get(pos)
        assert not old_be or get(old_be, 'id').startswith('framedblocks:'), ('protected BE', pos)
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity:
            self.bes[pos] = entity
        self.parts[self.part] += 1

    def block(self, x, y, z, name, **props):
        self.put((x, y, z), state(name, **props))

    def decor(self, name, pos, facing='south', *, tabletop=False, group=''):
        boxes = self.visual_boxes(name, pos, facing)
        bottom = min(b[1] for b in boxes)
        if tabletop:
            # Every bottom contact part must rest on an actual model surface.
            feet = [b for b in boxes if b[1] <= bottom + .02]
            for foot in feet:
                assert any(abs(b[4]-bottom) < .025 and
                           b[0]-EPS <= foot[0] and b[3]+EPS >= foot[3] and
                           b[2]-EPS <= foot[2] and b[5]+EPS >= foot[5]
                           for b, _, _ in self.boxes), ('tabletop support', name, pos)
        else:
            assert pos[1]-.065 <= bottom <= pos[1]+.065, ('floor contact', name, bottom)
        for box in boxes:
            for q in itertools.product(*(range(math.floor(box[i]+EPS),
                                                math.ceil(box[i+3]-EPS)) for i in range(3))):
                n = get(self.current(q), 'Name')
                if q[1] < pos[1] and not tabletop:
                    assert q[1] == pos[1]-1 and n not in AIR and not n.startswith('framedblocks:'), ('support', name, q)
                else:
                    assert n in AIR or (tabletop and n == 'zcraft_decorations:collision_proxy'), ('visual/structure', name, q, n)
            for old, old_name, old_pos in self.boxes:
                assert not intersects(box, old), ('model overlap', name, pos, old_name, old_pos)
        if not tabletop:
            for b in boxes:
                if b[1] > bottom + .065:
                    continue
                for x in range(math.floor(b[0]+EPS), math.ceil(b[3]-EPS)):
                    for z in range(math.floor(b[2]+EPS), math.ceil(b[5]-EPS)):
                        n = get(self.current((x, pos[1]-1, z)), 'Name')
                        assert n not in AIR and not n.startswith('framedblocks:'), ('unsupported foot', name, x, z)
        shape = self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        offsets = {unpacked_position(k) for k in shape['shapes']} | {(0, 0, 0)}
        cells = []
        for dx, dy, dz in sorted(offsets):
            q = pos[0]+dx, pos[1]+dy, pos[2]+dz
            if q[1] < pos[1]:
                continue
            assert get(self.current(q), 'Name') in AIR, ('proxy occupied', name, q)
            cells.append(q)
        for q in cells:
            if q == pos:
                self.put(q, state('zcraft_decorations:'+name, facing=facing))
            else:
                self.put(q, state('zcraft_decorations:collision_proxy'), {
                    'id': (8, 'zcraft_decorations:collision_proxy'),
                    'x': (3, q[0]), 'y': (3, q[1]), 'z': (3, q[2]),
                    'Origin': (4, packed_position(pos)), 'BlockName': (8, name),
                    'Facing': (1, DIRECTION[facing])})
        self.anchors.append(dict(id=name, pos=pos, facing=facing, group=group,
                                 bounds=[min(b[i] for b in boxes) for i in range(3)]+
                                        [max(b[i+3] for b in boxes) for i in range(3)],
                                 collision_cells=cells, fingerprint=shape['fingerprint']))
        self.boxes.extend((b, name, pos) for b in boxes)

    def bars(self, x, y, z, axis):
        self.block(x, y, z, 'iron_bars', waterlogged='false',
                   north=str(axis == 'z').lower(), south=str(axis == 'z').lower(),
                   east=str(axis == 'x').lower(), west=str(axis == 'x').lower())

    def sign(self, p, facing, lines):
        self.put(p, state('oak_wall_sign', facing=facing, waterlogged='false'), {
            'id': (8, 'minecraft:sign'), 'x': (3, p[0]), 'y': (3, p[1]), 'z': (3, p[2]),
            'is_waxed': (1, 1),
            'front_text': (10, {'messages': (9, (8, [json.dumps({'text': s}, ensure_ascii=False) for s in lines])),
                               'color': (8, 'black'), 'has_glowing_text': (1, 0)}),
            'back_text': (10, {'messages': (9, (8, ['{"text":""}']*4)),
                              'color': (8, 'black'), 'has_glowing_text': (1, 0)})})

    def build(self):
        a,b,c,d,e,f = BOUNDS
        self.original = {(x,y,z):copy.deepcopy(self.view.block((x,y,z)))
                         for x in range(a,b+1) for y in range(c,d+1) for z in range(e,f+1)}
        survey = [[p, s, self.view.entities.get(p)] for p,s in self.original.items()]
        fingerprint = hashlib.sha256(json.dumps(survey, sort_keys=True).encode()).hexdigest()
        assert fingerprint == SURVEY_SHA, 'Site changed since survey or already rebuilt; refusing overwrite'

        self.part = 'remove scattered old courtyard crates and sandbag islands'
        for p,s in self.original.items():
            x,y,z = p; n=get(s,'Name')
            # The recognisable old vehicle/barricade at 2638..2640 is retained.
            if 2615 <= z <= 2632 and -4144 <= x <= -4131 and 73 <= y <= 74 and (
                    n == 'minecraft:sponge' or n.startswith('framedblocks:')):
                self.existing_decor_removed.append(p)
                self.block(x,y,z,'air')

        self.part = 'retain shells; glazed windows, open ceilings, weathered sill course'
        for cx,cz in [(-4150,2625),(-4128,2609)]:
            for x in range(cx-2,cx+3):
                for z in range(cz-2,cz+3):
                    for y in (76,77):
                        if get(self.current((x,y,z)),'Name') == 'minecraft:iron_bars':
                            self.block(x,y,z,'air')
                    self.block(x,78,z,'stone')  # flat roof deck, top Y=79
            for y in (75,76):
                for dz in (-1,0,1):
                    for x in (cx-3,cx+3):
                        self.block(x,y,cz+dz,'gray_stained_glass_pane', north='true',south='true',east='false',west='false',waterlogged='false')
                for dx in (-1,0,1):
                    self.block(cx+dx,y,cz-3,'gray_stained_glass_pane',north='false',south='false',east='true',west='true',waterlogged='false')
            for x in (cx-2,cx-1,cx+1,cx+2):
                self.block(x,74,cz+3,'stone_bricks')
            self.block(cx,76,cz+3,'stone')
            self.block(cx,77,cz+2,'lantern', hanging='true', waterlogged='false')
            # Doorways, original half-step stairs and their widths stay intact.
        for x in range(-4152,-4147):
            for y in range(74,78):
                for z in range(2623,2628):
                    if get(self.current((x,y,z)),'Name')=='minecraft:black_wool':
                        self.block(x,y,z,'air')  # original isolated black column

        self.part = 'canopied roof lookout and external ladder'
        for x in range(-4153,-4146):
            for z in (2622,2628):
                if x not in (-4153,-4147):
                    self.bars(x,79,z,'x')
        for z in range(2623,2628):
            self.bars(-4153,79,z,'z')
            if z != 2625:self.bars(-4147,79,z,'z')
        for y in range(73,79):
            self.block(-4147,y,2625,'stone')
            self.block(-4146,y,2625,'ladder',facing='east',waterlogged='false')
        self.block(-4153,80,2625,'lantern',hanging='true',waterlogged='false')
        self.part = 'second roof radio mast and ventilation'
        self.block(-4126,79,2607,'iron_block')
        for y in range(80,85):self.bars(-4126,y,2607,'z' if y==83 else '')
        self.block(-4126,85,2607,'lightning_rod',facing='up',powered='false',waterlogged='false')
        self.block(-4129,79,2608,'polished_andesite_slab',type='bottom',waterlogged='false')
        self.block(-4129,79,2609,'polished_andesite_slab',type='bottom',waterlogged='false')
        self.sign((-4151,76,2629),'south',['КПП № 4','ДЕЖУРНЫЙ','ДОСМОТР','ДОКУМЕНТЫ'])
        self.sign((-4129,76,2613),'south',['ПОСТ СМЕНЫ','СНАБЖЕНИЕ','ПОСТОРОННИМ','ВХОД ЗАПРЕЩЁН'])

        self.part = 'registration desk, archive and local paperwork scatter'
        self.decor('sfz_zhuozi_5',(-4151,74,2624),group='registration worktable; rear cable/service gap 0.94m')
        self.decor('sfz_dengzi',(-4151,74,2625),'north',group='chair faces desk; east bypass and south approach')
        self.decor('sfz_wenjiangui',(-4152,74,2626),'west',group='west-wall archive; back touches wall; handles east')
        self.decor('sfz_wenjian_33',(-4151,75,2624),tabletop=True,group='documents on worktop')
        self.decor('sfz_taidengai',(-4150,75,2624),tabletop=True,group='desk lamp on same worktop')
        self.decor('sfz_wenjian_33',(-4152,74,2627),group='papers spilled beside archive')
        self.decor('sfz_shuipinglaji',(-4148,74,2623),group='bottle under observation window')
        self.decor('sfz_laji_4',(-4148,74,2627),'north',group='small packaging beside exit wall, outside central doorway')

        self.part = 'shift bunk, equipment and supply-room litter'
        self.decor('sfz_tiejiachuang',(-4130,74,2609),group='west-wall bunk; use from east; south door clear')
        self.decor('sfz_wenjiangui',(-4126,74,2607),'east',group='east-wall cabinet, handles west')
        self.decor('sfz_zhixiang',(-4129,74,2607),group='sealed supplies at head of bunk')
        self.decor('sfz_gongjuxiang',(-4127,74,2610),group='equipment pickup beside southeast corner')
        self.decor('sfz_wenjian_33',(-4129,74,2610),group='inventory papers by supplies')
        self.decor('sfz_laji_5',(-4130,74,2611),'north',group='discarded packaging at foot of bunk')
        self.decor('sfz_shuipinglaji',(-4130,74,2607),group='shift drinking bottle at head of bunk')

        self.part = 'inspection lane, worn pavement and drainage'
        # Preserve the original sand/gravel look. Subdued full-height repair
        # patches sit flush in the surface; no floating carpet road markings.
        for x in range(-4141,-4136):
            for z in range(2614,2641):
                p=(x,72,z)
                assert get(self.current(p),'Name') in {'minecraft:sand','minecraft:grass_block'}
                if x in (-4140,-4138) or (z*7+x)%11==0:
                    self.block(x,72,z,'stone' if (x+z)%4 else 'gravel')
        for z in range(2620,2641):
            self.block(-4135,72,z,'polished_andesite' if z%4==0 else 'stone_bricks')
        # Dashed pale slabs inset flush mark the dedicated east-side inspection bay.
        for z in (2622,2625,2628,2631):
            self.block(-4132,72,z,'smooth_stone')
            self.block(-4124,72,z,'smooth_stone')
        for x in range(-4132,-4123):
            self.block(x,72,2633,'smooth_stone')

        self.part = 'forward sandbag positions and checkpoint barrier'
        self.decor('sfz_sha_qiang',(-4147,73,2616),'north',group='west sentry cover; rear approach clear')
        self.decor('sfz_wuqimuxiang',(-4151,73,2618),group='west sentry ammunition behind cover')
        self.decor('sfz_sha_qiang',(-4126,73,2618),'north',group='east sentry cover')
        self.decor('sfz_sha_qiang',(-4124,73,2622),'west',group='east flanking return; open rear exit')
        self.decor('sfz_luzhang',(-4132,73,2617),group='road barrier; 5m lane to west remains open')
        self.decor('sfz_wuqimuxiang',(-4127,73,2625),group='east sentry supplies behind cover')

        self.part = 'covered inspection counter and cargo handling'
        for x in (-4131,-4125):
            for y in range(73,77):self.bars(x,y,2633,'')
        for x in range(-4132,-4123):
            for z in range(2631,2635):
                self.block(x,77,z,'nether_brick_slab',type='bottom',waterlogged='false')
        self.decor('sfz_zhuozi_5',(-4128,73,2632),group='inspection bench under canopy; approach from north')
        self.decor('sfz_zhixiang',(-4128,74,2632),tabletop=True,group='parcel being inspected on bench')
        self.decor('sfz_cangkuxiangzi',(-4126,73,2635),group='unloaded cargo beside bay; face south')
        self.decor('sfz_zhixiangdui',(-4131,73,2636),group='opened packing beside bay')
        self.decor('sfz_laji_4',(-4128,73,2635),group='cargo packing fragments')
        self.decor('sfz_laji_5',(-4133,73,2634),group='discarded wrapping outside inspection approach')

        self.part = 'generator pad, fuel, service access and waste'
        for x in range(-4131,-4123):
            for z in range(2638,2643):self.block(x,72,z,'stone')
        self.decor('sfz_fadianji',(-4128,73,2640),group='generator pad; north service face and west access')
        self.decor('sfz_youtong',(-4125,73,2641),group='fuel drum beside generator, off service face')
        self.decor('sfz_gongjuxiang',(-4131,73,2641),group='generator service tools')
        self.decor('sfz_laji_4',(-4126,73,2639),group='oily service packaging')
        self.decor('sfz_shuipinglaji',(-4124,73,2640),group='discarded service container')
        self.decor('sfz_lajitong',(-4149,73,2635),group='duty-room outside waste point')
        self.decor('sfz_dengzi',(-4149,73,2633),'north',group='waiting seat faces duty-room entrance; approach to west')
        self.decor('sfz_dengzi',(-4147,73,2633),'north',group='second waiting seat beside first, off main lane')
        self.decor('sfz_laji_5',(-4151,73,2635),group='waste accumulated beside bin')
        self.decor('sfz_laji_4',(-4150,73,2637),group='windblown packaging beside rear barricade')

        self.part = 'perimeter light poles and masonry coping'
        for x,z in [(-4143,2613),(-4123,2637),(-4151,2640)]:
            self.block(x,73,z,'stone')
            for y in range(74,78):self.bars(x,y,z,'')
            self.block(x,78,z,'lantern',hanging='false',waterlogged='false')
        for z in (2616,2620,2624,2628,2633,2637,2641):
            self.block(-4121,76,z,'stone_brick_slab',type='bottom',waterlogged='false')
        for x in (-4150,-4146,-4142,-4138,-4134,-4130,-4126,-4122):
            self.block(x,76,2644,'stone_brick_slab',type='bottom',waterlogged='false')
        self.edits={p:b for p,b in self.edits.items() if b!=self.original[p] or self.bes.get(p)!=self.view.entities.get(p)}
        self.bes={p:b for p,b in self.bes.items() if p in self.edits}
        self.validate()
        return self

    def validate(self):
        # Walking volume = .8m wide, 1.9m high; integer-floor BFS in the yard.
        # All ZCraft proxy cells are excluded conservatively as full occupied cells,
        # and visual boxes are independently checked. Stairs/ladder are inspected
        # as separate profiles; this does not simulate Minecraft movement.
        def clear(x,z,y=73):
            p=(x,y-1,z); n=get(self.current(p),'Name')
            if n in AIR or n.startswith('framedblocks:'):return False
            if any(get(self.current((x,yy,z)),'Name') not in AIR for yy in (y,y+1)):return False
            body=(x+.1,y,z+.1,x+.9,y+1.9,z+.9)
            return not any(intersects(body,b) for b,_,_ in self.boxes)
        start=(-4139,2613);seen={start};q=deque([start]);assert clear(*start)
        while q:
            x,z=q.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                p=x+dx,z+dz
                if -4152<=p[0]<=-4122 and 2613<=p[1]<=2643 and p not in seen and clear(*p):seen.add(p);q.append(p)
        targets={(-4150,2631),(-4128,2615),(-4145,2625),(-4139,2639),
                 (-4128,2630),(-4128,2638),(-4149,2634),(-4126,2625),(-4122,2630)}
        assert targets<=seen,('unreachable yard targets',targets-seen)
        # Uninterrupted main lane, separate from both combat and work stations.
        assert all(clear(x,z) for x in range(-4140,-4137) for z in range(2614,2640))
        for cx,cz in [(-4150,2625),(-4128,2609)]:
            for z in (cz+2,cz+3,cz+4):
                assert all(get(self.current((cx,y,z)),'Name') in AIR for y in (74,75)),('door profile',cx,z)
            assert get(self.current((cx,73,cz+3)),'Name')=='minecraft:smooth_stone_slab'
            assert get(get(self.current((cx,73,cz+4)),'Properties'),'type')=='double'
            assert get(get(self.current((cx,73,cz+5)),'Properties'),'type')=='bottom'
            # Validate room reachability independently above the retained 1m plinth.
            seed=(cx,cz+2);room={seed};todo=deque([seed]);assert clear(*seed,74)
            while todo:
                x,z=todo.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    p=x+dx,z+dz
                    if cx-2<=p[0]<=cx+2 and cz-2<=p[1]<=cz+2 and p not in room and clear(*p,74):room.add(p);todo.append(p)
            required={(-4150,2626),(-4148,2625),(-4151,2627)} if cx==-4150 else {(-4128,2608),(-4127,2609),(-4127,2607)}
            assert required<=room,('room access',cx,required-room)
        # Original landmarks retained exactly, including the complete patterned canopy.
        for p,s in self.original.items():
            if get(s,'Name') in {'minecraft:red_mushroom_block','minecraft:sandstone','minecraft:coal_ore'}:
                assert self.current(p)==s,('retained landmark',p)
        for y in range(73,79):assert get(self.current((-4146,y,2625)),'Name')=='minecraft:ladder'
        assert clear(-4145,2625)
        assert all(get(self.current((x,y,2625)),'Name') in AIR for x in (-4148,-4147,-4146) for y in (79,80))
        # Check again after the construction pass: later poles/coping must not
        # intersect models that were placed earlier.
        for anchor in self.anchors:
            pos=anchor['pos'];name=anchor['id']
            for box in self.visual_boxes(name,pos,anchor['facing']):
                for q in itertools.product(*(range(math.floor(box[i]+EPS),math.ceil(box[i+3]-EPS)) for i in range(3))):
                    if q[1]<pos[1]:continue
                    n=get(self.current(q),'Name')
                    assert n in AIR or n.startswith('zcraft_decorations:'),('final structure overlap',name,q,n)
        assert len(self.edits)<1500 and len(self.bes)<200
        self.route_count=len(seen)


def run(apply=False):
    import msvcrt
    with (WORLD/'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
        try:
            plan=Checkpoint(WorldView(WORLD))
            try:
                plan.build()
                for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
                BACKUPS.mkdir(exist_ok=True,parents=True)
                with tempfile.TemporaryDirectory(prefix='checkpoint-stage-',dir=BACKUPS) as temp:
                    stage=Path(temp);paths,chunks=stage_plan(plan,stage)
                    halo=add_light_halo(plan,stage,paths,chunks)
                    summary=dict(world=str(WORLD),location=[-4140,73,2625],bounds=BOUNDS,
                                 cells=len(plan.edits),block_entities=len(plan.bes),decor=plan.anchors,
                                 parts=dict(plan.parts),route_cells=plan.route_count,
                                 geometry_chunks=len(chunks),light_only_chunks=len(halo),
                                 regions=sorted(paths),applied=False,game_tested=False)
                    if not apply:
                        print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='decor'}));return
                    before=hashes(WORLD);template=hashes(INSTANCE/'projecty/projecty-world')
                    backup=BACKUPS/('svalka-checkpoint-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
                    targets={Path(p):(stage/Path(p).name).read_bytes() for p in paths}
                    originals={p:plan.view.regions[p] for p in targets}
                    for p,data in originals.items():
                        assert p.read_bytes()==data,('world changed',p)
                        (backup/p.name).write_bytes(data);assert digest(backup/p.name)==hashlib.sha256(data).hexdigest()
                    journal=[dict(pos=p,before=plan.original[p],after=s,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,s in sorted(plan.edits.items())]
                    (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                    summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in originals.items()},
                                   final_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in targets.items()})
                    report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                    replaced=[]
                    try:
                        assert hashes(WORLD)==before,'World changed before replacement'
                        for p,data in targets.items():
                            fd,name=tempfile.mkstemp(prefix='.checkpoint-',suffix='.tmp',dir=p.parent)
                            try:
                                with os.fdopen(fd,'wb') as f:f.write(data);f.flush();os.fsync(f.fileno())
                                assert Path(name).read_bytes()==data
                                os.replace(name,p);replaced.append(p)
                            finally:
                                if Path(name).exists():Path(name).unlink()
                        actual=WorldView(WORLD)
                        for p,s in plan.edits.items():assert actual.block(p)==s and actual.entities.get(p)==plan.bes.get(p),('live data',p)
                        after=hashes(WORLD);changed={str(p.relative_to(WORLD)) for p in targets}
                        assert before.keys()==after.keys() and all(after[k]==v for k,v in before.items() if k not in changed)
                        assert all(digest(p)==summary['final_sha256'][str(p)] for p in targets)
                        assert hashes(INSTANCE/'projecty/projecty-world')==template
                        summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed),template_unchanged=True)
                        report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
                    except BaseException:
                        for p in reversed(replaced):shutil.copyfile(backup/p.name,p);assert digest(p)==summary['original_sha256'][str(p)]
                        raise
                    print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in summary.items() if k!='decor'}))
            finally:plan.jar.close()
        finally:
            lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
