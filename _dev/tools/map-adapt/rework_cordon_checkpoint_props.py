"""Recompose checkpoint props as working groups, not perimeter scatter.

The authored buildings/raid boundary are retained. Replaces only the 99 props
and their collision proxies from the five checkpoint construction receipts.
Uses inspected installed ZCraft models, exact supports and functional use bays.
"""
from __future__ import annotations
import argparse
import copy
import gzip
import itertools
import json
import math
from collections import Counter

import rebuild_cordon_checkpoint as checkpoint
from rebuild_cordon_checkpoint import BACKUPS, WORLD, Checkpoint
from dress_agroprom import AIR, DIRECTION, HORIZONTAL, packed_position, unpacked_position, state
from dress_nii_offices import intersects
from nbtlib import get, get_list, read_nbt

BASE_PHASES={'sample','build','refine','cleanup','dress'}


class Props(Checkpoint):
    def __init__(self,view):
        super().__init__(view)
        self.original_anchors=[];self.authorized=set();self.layout=[];self.model_cards=[]
        for path in sorted(BACKUPS.glob('cordon-checkpoint-*/report.json')):
            r=json.loads(path.read_text(encoding='utf8'))
            if r.get('applied') and r.get('phase') in BASE_PHASES:self.original_anchors.extend(r['decor'])
        assert len(self.original_anchors)==99,('original furnishing ledger changed',len(self.original_anchors))

    @staticmethod
    def armory(a):
        x,y,z=a['pos']
        return -4372<=x<=-4347 and 4185<=z<=4202

    def put(self,q,block,entity=None):
        assert self.in_bounds(q),('outside checkpoint',q)
        assert q not in self.protected,('preserve original inventories',q)
        old=self.view.block(q);be=self.view.entities.get(q)
        assert q in self.authorized or get(old,'Name') in AIR,('preserve architecture / unowned props',q,get(old,'Name'))
        assert not be or q in self.authorized,('preserve unowned entity',q)
        self.edits.pop(q,None);self.bes.pop(q,None)
        if old==block and be==entity:return
        self.edits[q]=copy.deepcopy(block)
        if entity is not None:self.bes[q]=copy.deepcopy(entity)

    def remove_original(self,armory):
        selected=[a for a in self.original_anchors if self.armory(a)==armory]
        storage=WORLD/'data/project_y_decor_crates.dat'
        if storage.exists():
            root=read_nbt(gzip.decompress(storage.read_bytes()))[1]
            targets={packed_position(tuple(a['pos'])) for a in selected}
            # No player's stored contents or search state may be discarded.
            assert not any(get(e,'Pos') in targets for e in get_list(get(root,'data'),'Crates')),'A replaced prop has persistent contents/history; migrate it explicitly'
        for a in selected:
            origin=tuple(a['pos'])
            assert self.view.block(origin)==state('zcraft_decorations:'+a['id'],facing=a['facing']),('owned anchor changed',a)
            for raw in a['collision_cells']:
                q=tuple(raw);be=self.view.entities.get(q)
                assert get(self.view.block(q),'Name')==('zcraft_decorations:'+a['id'] if q==origin else 'zcraft_decorations:collision_proxy'),('owned cell changed',q)
                if q!=origin:assert be and get(be,'Origin')==packed_position(origin),('proxy owner differs',q)
                self.authorized.add(q)
        for q in sorted(self.authorized):self.put(q,state('air'))
        self.features['original_props_replaced']=len(selected)
        self.features['original_anchor_and_proxy_cells_removed']=len(self.authorized)

    def group_at(self,label,action,anchor,approach):
        self.group=label
        self.layout.append(dict(group=label,human_action=action,architecture=anchor,approach=approach))

    def prop(self,name,p,facing='south',*,tabletop=False,wall=None):
        boxes=self.visual_boxes(name,p,facing);bottom=min(b[1] for b in boxes)
        assert abs(bottom-p[1])<=.065,('model base offset',name,p,bottom)
        supports=[]
        if wall:
            axis,plane,side=wall
            bound=min(b[axis] for b in boxes) if side=='min' else max(b[axis+3] for b in boxes)
            assert abs(bound-plane)<=.025,('wall attachment gap',name,bound,plane)
            supports=[dict(kind='wall',axis=axis,plane=plane,gap=abs(bound-plane))]
        elif tabletop:
            feet=[b for b in boxes if abs(b[1]-bottom)<.02]
            tops=[(b,n,q) for b,n,q in self.boxes if abs(b[4]-bottom)<.025]
            assert feet and tops,('no supporting surface',name,p,bottom)
            for foot in feet:
                # Sample the actual foot footprint against actual model surfaces.
                points=list(itertools.product([foot[0]+.001,(foot[0]+foot[3])/2,foot[3]-.001],
                                              [foot[2]+.001,(foot[2]+foot[5])/2,foot[5]-.001]))
                contacts=[(x,z) for x,z in points if any(b[0]-.002<=x<=b[3]+.002 and b[2]-.002<=z<=b[5]+.002 for b,_,_ in tops)]
                assert len(contacts)>=7,('unstable tabletop support',name,p,len(contacts),len(points))
            supports=[dict(kind='model surface',id=n,pos=q,top=b[4]) for b,n,q in tops]
        else:
            for b in boxes:
                if abs(b[1]-bottom)>.065:continue
                for x,z in itertools.product(range(math.floor(b[0]+1e-5),math.ceil(b[3]-1e-5)),range(math.floor(b[2]+1e-5),math.ceil(b[5]-1e-5))):
                    assert self.full_support((x,p[1]-1,z)),('unsupported foot',name,p,(x,z))
            supports=[dict(kind='existing floor',y=p[1]-1)]
        for b in boxes:
            for q in itertools.product(*(range(math.floor(b[i]+1e-5),math.ceil(b[i+3]-1e-5)) for i in range(3))):
                if q[1]<p[1]:assert self.full_support(q),('below floor',name,q)
                else:assert get(self.current(q),'Name') in AIR,('model intersects occupied cell',name,p,q,get(self.current(q),'Name'))
            for old,on,op in self.boxes:assert not intersects(b,old),('model intersection',name,p,on,op)
        shape=self.shapes.get(f'{name}|{HORIZONTAL[facing]}|FULL')
        assert shape,('installed collision geometry unavailable',name,facing)
        cells={unpacked_position(k) for k in shape['shapes']}|{(0,0,0)};placed=[]
        for dx,dy,dz in sorted(cells):
            q=p[0]+dx,p[1]+dy,p[2]+dz
            if q[1]<p[1]:
                assert self.full_support(q) or tabletop,('collision below floor',name,q)
                continue
            assert get(self.current(q),'Name') in AIR,('collision proxy overlaps another object',name,p,q)
            if q==p:self.put(q,state('zcraft_decorations:'+name,facing=facing))
            else:self.put(q,state('zcraft_decorations:collision_proxy'),{'id':(8,'zcraft_decorations:collision_proxy'),'x':(3,q[0]),'y':(3,q[1]),'z':(3,q[2]),'Origin':(4,packed_position(p)),'BlockName':(8,name),'Facing':(1,DIRECTION[facing])})
            placed.append(q)
        self.anchors.append(dict(id=name,pos=p,facing=facing,group=self.group,collision_cells=placed,fingerprint=shape['fingerprint']))
        self.boxes.extend((b,name,p) for b in boxes)
        self.support_cards.append(dict(id=name,pos=p,supports=supports))
        self.model_cards.append(dict(id=name,pos=p,facing=facing,group=self.group,bounds=[min(b[i] for b in boxes) for i in range(3)]+[max(b[i+3] for b in boxes) for i in range(3)],support=supports))

    def loot_at(self,name,p,facing,category,use,*,tabletop=False,wall=None):
        assert 'zcraft_decorations:'+name in self.allowed_loot,('container is not enabled',name)
        self.prop(name,p,facing,tabletop=tabletop,wall=wall)
        self.containers.append(dict(id=name,pos=p,facing=facing,category=category,use=use,group=self.group,placement='supported surface' if tabletop else 'wall mounted' if wall else 'heavy floor container'))

    def waste(self,points):
        for name,p in points:self.prop(name,p,'south')

    def props_sample(self):
        self.remove_original(True)
        self.group_at('armory / north stock racks','unpack spare supplies and return them to the rack','continuous north wall','south-facing shelf aisle')
        for x in (-4369,-4367,-4365):self.prop('sfz_tiejiazichang',(x,75,4187),'south')
        self.group_at('armory / secured weapons','receive a weapon at the cabinet, then take it to issue','west wall next to stock racks','east of cabinet')
        self.loot_at('sfz_qiangguizi',(-4370,75,4190),'east','weapon',(-4368,4190))
        self.group_at('armory / transport stock','move sealed heavy cases from unloading into two stock bays','west half of the room','continuous central/east aisle')
        self.loot_at('sfz_duidiewuqimuxiang',(-4368,75,4193),'south','weapon',(-4365,4193))
        self.loot_at('sfz_lvsewuqixiang',(-4368,75,4196),'south','weapon',(-4367,4195))
        self.loot_at('sfz_daxingwuqixiang',(-4364,75,4190),'south','weapon',(-4364,4192))
        self.loot_at('sfz_wqx_11',(-4364,75,4194),'south','weapon',(-4362,4194))
        self.loot_at('sfz_duidiewuqimuxiang',(-4365,75,4197),'north','weapon',(-4363,4197))
        self.prop('sfz_qiangjiazi',(-4368,75,4199),'north')
        self.group_at('armory / issue counter','clerk checks records behind the counter and hands over small ammo boxes','southeast counter with a rear working aisle','visitor from north, clerk from east end')
        self.prop('sfz_zmzhuozi',(-4360,75,4196),'south')
        for x in (-4360,-4359):
            self.loot_at('sfz_csdanyaoxiang',(x,76,4196),'east','ammo',(x,4194),tabletop=True)
        # The inspected file cabinet has a NORTH front in its SOUTH blockstate.
        self.prop('sfz_wenjiangui',(-4358,75,4199),'south')
        self.group_at('armory / loading dispatch','accept palletized freight, set down the next load, stack empty pallets','covered apron either side of the open doorway','door centre remains unobstructed')
        self.prop('sfz_huowujia',(-4353,75,4196),'south')
        self.prop('sfz_diancangbandui',(-4353,75,4190),'south')
        self.loot_at('sfz_cangkuxiangzi',(-4352,75,4200),'north','supply',(-4352,4198))
        self.waste([('sfz_laji_4',(-4358,75,4187)),('sfz_sanluodebaozhi',(-4359,75,4188)),('sfz_shuipinglaji',(-4357,75,4198)),('sfz_laji_5',(-4354,75,4199))])
        self.route('armory: doorway to stock, issue and rear working aisle',75,(-4370,-4349,4187,4202),(-4354,4193),[tuple(c['use']) for c in self.containers])
        self.features.update(stock_rack_modules=3,bulk_weapon_container_types=5,loose_ammo_on_floor=0,issue_counter_length_m=3)
        return self

    def props_full(self):
        self.remove_original(False)
        # The first eye-level view showed an unnecessary isolated case in the
        # middle. Keep that aisle open and put the second wooden stack in the
        # same stock row as the first, with a handling gap between the bays.
        sample_paths=list(BACKUPS.glob('cordon-checkpoint-props_sample-*/report.json'))
        assert len(sample_paths)==1
        sample=json.loads(sample_paths[0].read_text(encoding='utf8'))
        removed={( -4364,75,4194),(-4365,75,4197)}
        for a in sample['decor']:
            p=tuple(a['pos'])
            if p not in removed:
                self.boxes.extend((b,a['id'],p) for b in self.visual_boxes(a['id'],p,a['facing']))
                continue
            for raw in a['collision_cells']:
                q=tuple(raw);self.authorized.add(q);self.put(q,state('air'))
        self.group_at('armory / transport stock revision','pick sealed cases from two adjacent stock bays; leave the centre aisle open','west stock row','north aisle for first stack, east aisle for second')
        self.loot_at('sfz_duidiewuqimuxiang',(-4365,75,4193),'south','weapon',(-4363,4193))
        revised=[]
        for c in sample['containers']:
            if tuple(c['pos']) in removed:continue
            if tuple(c['pos'])==(-4368,75,4193):
                c=copy.deepcopy(c);c['use']=(-4367,4191)
            if tuple(c['pos'])==(-4364,75,4190):
                c=copy.deepcopy(c);c['use']=(-4362,4190)
            revised.append(c)
        self.containers.extend(revised)
        self.route('armory final stock row and issue counter',75,(-4370,-4349,4187,4202),(-4354,4193),[tuple(c['use']) for c in self.containers])
        self.group_at('service workshop / repair island','work at a tool-equipped bench with access to both ends','front half of long service building','west work aisle and north/south approaches')
        self.prop('sfz_zmzhuozi',(-4309,75,4205),'west')
        self.loot_at('sfz_gongjuxiang',(-4309,76,4205),'west','tool',(-4311,4205),tabletop=True)
        self.loot_at('sfz_duidiepeijianxiang',(-4307,75,4212),'west','tool',(-4309,4212))
        self.loot_at('sfz_daxinggongjuxiang',(-4316,75,4202),'south','tool',(-4314,4203))
        for x in (-4316,-4314):self.prop('sfz_tiejiazichang',(x,75,4215),'north')
        self.group_at('service workshop / first aid','wash/inspect and take first aid from the work surface','northwest corner near the entrance','south of treatment cabinet')
        self.prop('sfz_zhuozi_5',(-4315,75,4198),'south')
        self.loot_at('sfz_yiliaoxiangzi',(-4315,76,4198),'south','medical',(-4315,4200),tabletop=True)
        self.prop('sfz_qiangshangyiliaoxiang',(-4316,76,4197),'south',wall=(2,4197,'min'))
        self.waste([('sfz_laji_4',(-4307,75,4200)),('sfz_shuipinglaji',(-4307,75,4209)),('sfz_laji_5',(-4316,75,4210)),('sfz_shuipinglaji',(-4313,75,4198))])
        self.route('service workshop: entrances to repair, medicine and spares',75,(-4319,-4306,4197,4215),(-4319,4208),[(-4311,4205),(-4309,4212),(-4314,4203),(-4315,4200),(-4315,4213)])

        self.group_at('service building / rations store','take field rations from shelves, unpack the next cargo pallet','rear room, backed against south wall','north shelf aisle')
        for x,name in [(-4316,'sfz_huojiaman'),(-4315,'sfz_huo_jia_man_2'),(-4314,'sfz_huojiaman')]:self.prop(name,(x,75,4227),'north')
        self.prop('sfz_huowujia',(-4308,75,4226),'north')
        self.loot_at('sfz_cangkuxiangzi',(-4308,75,4219),'west','supply',(-4310,4219))
        self.loot_at('sfz_csfanbuxiang',(-4316,75,4221),'east','generic',(-4314,4221))
        self.waste([('sfz_laji_4',(-4316,75,4224)),('sfz_shuipinglaji',(-4310,75,4226)),('sfz_laji_5',(-4307,75,4222))])
        self.route('rations store: internal door to shelf aisle and crates',75,(-4317,-4306,4217,4227),(-4312,4217),[(-4310,4219),(-4314,4221),(-4315,4225)])

        self.group_at('garrison / briefing and radio','read the briefing at two ends of the desk; operate radio and records','northwest room window bay','east/west seats, open southern standing area')
        self.prop('sfz_zmzhuozi',(-4382,75,4226),'south')
        self.prop('sfz_dengzi',(-4384,75,4226),'east')
        self.prop('sfz_dengzi',(-4380,75,4226),'west')
        self.prop('sfz_laoshishouyinji',(-4383,76,4226),'east',tabletop=True)
        self.prop('sfz_wenjian_34',(-4381,76,4226),'south',tabletop=True)
        self.prop('sfz_wenjiangui',(-4376,75,4244),'south')
        self.prop('sfz_wenjiangui',(-4377,75,4244),'south')
        for x in (-4386,-4384,-4382):self.prop('sfz_hongsedengzi',(x,75,4244),'north')
        self.prop('sfz_huo_jia_man_2',(-4387,75,4235),'east')
        self.prop('sfz_lvsebeibao',(-4387,75,4242),'south')
        self.waste([('sfz_sanluodebaozhi',(-4378,75,4242)),('sfz_laji_4',(-4386,75,4229)),('sfz_shuipinglaji',(-4385,75,4237))])
        self.route('briefing: passage to both seats, records and waiting row',75,(-4387,-4375,4223,4244),(-4375,4227),[(-4384,4228),(-4380,4228),(-4376,4242),(-4385,4242),(-4385,4234)])

        self.group_at('garrison / quartermaster','prepare equipment sets and issue from a real stock counter','front east room, north wall supply bank','central route between east entrance and briefing')
        for x in (-4372,-4370):self.prop('sfz_huowujia',(x,75,4223),'south')
        self.loot_at('sfz_csfanbuxiang',(-4366,75,4224),'south','generic',(-4366,4226))
        self.prop('sfz_zmzhuozi',(-4366,75,4231),'south')
        self.loot_at('sfz_yiliaoxiangzi',(-4367,76,4231),'south','medical',(-4367,4229),tabletop=True)
        self.prop('sfz_wenjian_35',(-4365,76,4231),'south',tabletop=True)
        self.prop('sfz_dengzi',(-4368,75,4231),'east')
        self.waste([('sfz_laji_4',(-4359,75,4223)),('sfz_laji_5',(-4372,75,4232)),('sfz_shuipinglaji',(-4363,75,4233))])

        self.group_at('garrison / sleeping section','leave personal equipment at the foot of each bunk and use nearby lockers','four steel bunks backed against the south wall','shared aisle in front of bunks, access to their sides')
        for i,x in enumerate((-4372,-4368,-4364,-4360)):
            self.prop('sfz_tiejiachuang' if i%2==0 else 'sfz_tiejiachuang_2',(x,75,4243),'north')
            self.prop('sfz_lvsebeibao' if i%2==0 else 'sfz_heisebeibao',(x+1,75,4241),'south')
        for x in (-4372,-4371,-4368,-4367):self.prop('sfz_huangsetiepigui',(x,75,4236),'south')
        self.waste([('sfz_laji_4',(-4359,75,4237)),('sfz_shuipinglaji',(-4365,75,4238)),('sfz_laji_5',(-4372,75,4240))])
        self.route('garrison: east entrance to stock, issue, preserved chest and sleeping',75,(-4373,-4357,4223,4244),(-4357,4227),[(-4366,4226),(-4367,4229),(-4363,4231),(-4359,4232),(-4371,4239),(-4367,4239),(-4363,4239),(-4359,4239)])

        self.group_at('west guardroom / radio post','guard reads register and operates radio; observation position stays at the north window','desk beneath the observation bay, storage at east wall','two end seats and a clear path to the door/window')
        self.prop('sfz_zmzhuozi',(-4350,75,4172),'south')
        self.prop('sfz_dengzi',(-4352,75,4172),'east')
        self.prop('sfz_laoshishouyinji',(-4351,76,4172),'west',tabletop=True)
        self.prop('sfz_wenjian_33',(-4349,76,4172),'south',tabletop=True)
        self.prop('sfz_wenjiangui',(-4345,75,4177),'east')
        self.loot_at('sfz_yiliaoxiangzi',(-4350,76,4172),'south','medical',(-4350,4174),tabletop=True)
        self.waste([('sfz_sanluodebaozhi',(-4351,75,4176)),('sfz_shuipinglaji',(-4346,75,4177))])
        self.route('west guard: entry to radio, observation and first aid',75,(-4352,-4344,4170,4178),(-4344,4175),[(-4350,4174),(-4351,4170),(-4346,4176)])

        self.group_at('east guardhouse / registration','check the register at the north end of the desk and file it at the south wall','east annex, outside the stair approach','north end seat, open west passage')
        self.prop('sfz_zmzhuozi',(-4314,75,4181),'east')
        self.prop('sfz_dengzi',(-4314,75,4179),'south')
        self.prop('sfz_wenjian_34',(-4314,76,4181),'east',tabletop=True)
        self.prop('sfz_wenjiangui',(-4316,75,4187),'south')
        self.prop('sfz_lvsebeibao',(-4327,75,4186),'east')
        self.waste([('sfz_sanluodebaozhi',(-4314,75,4186)),('sfz_shuipinglaji',(-4327,79,4186))])
        self.route('east guardhouse: entry to desk and stairs',75,(-4329,-4313,4176,4187),(-4329,4182),[(-4316,4179),(-4316,4185),(-4325,4186),(-4324,4176)])

        self.group_at('repair shelter / generator service','inspect generator, then pick matching tools/spares at the maintenance bench','north service bay with an open working front','west approach, unblocked gaps between structural columns')
        self.prop('sfz_fadianji',(-4287,75,4204),'south')
        self.prop('sfz_tiejiazichang',(-4283,75,4205),'west')
        self.loot_at('sfz_duidiepeijianxiang',(-4285,75,4211),'west','tool',(-4287,4211))
        self.prop('sfz_zmzhuozi',(-4286,75,4218),'west')
        self.loot_at('sfz_gongjuxiang',(-4286,76,4218),'west','tool',(-4288,4218),tabletop=True)
        self.loot_at('sfz_daxinggongjuxiang',(-4294,75,4220),'north','tool',(-4294,4218))
        self.prop('sfz_huowujia',(-4293,75,4201),'south')
        self.waste([('sfz_laji_4',(-4285,75,4201)),('sfz_shuipinglaji',(-4290,75,4205)),('sfz_laji_5',(-4284,75,4217))])
        self.route('repair shelter: approach to generator, tool bench and spares',75,(-4300,-4283,4200,4223),(-4299,4211),[(-4289,4204),(-4287,4211),(-4288,4218),(-4294,4218)])
        self.features.update(functional_room_groups=len(self.layout),cloth_tables_remaining=0,steel_bunks=4)
        return self

    def validate(self):
        super().validate()
        self.validation['functional_groups']=self.layout
        self.validation['geometry_cards']=self.model_cards
        self.validation['loose_ammo_on_floor']=sum(c['id']=='sfz_csdanyaoxiang' and not c.get('placement')=='supported surface' for c in self.containers)
        assert self.validation['loose_ammo_on_floor']==0
        return self

    def props_finish(self):
        final={}
        for path in sorted(BACKUPS.glob('cordon-checkpoint-*/report.json')):
            r=json.loads(path.read_text(encoding='utf8'))
            if r.get('applied') and r['phase'] in ('props_sample','props_full'):
                for a in r['decor']:final[tuple(a['pos'])]=a
        final={q:a for q,a in final.items() if self.view.block(q)==state('zcraft_decorations:'+a['id'],facing=a['facing'])}
        assert len(final)==107
        bags={(-4371,75,4241),(-4367,75,4241),(-4363,75,4241),(-4359,75,4241)}
        moved=bags|{(-4368,75,4199)}
        for q,a in final.items():
            if q not in moved:
                self.boxes.extend((b,a['id'],q) for b in self.visual_boxes(a['id'],q,a['facing']))
                continue
            for raw in a['collision_cells']:
                cell=tuple(raw);self.authorized.add(cell);self.put(cell,state('air'))
        self.group_at('armory / rack clear of window','take empty weapon supports from the rack without covering the window','blank part of south wall','north rack aisle')
        self.prop('sfz_qiangjiazi',(-4364,75,4199),'north')
        self.group_at('garrison / equipment at bunk feet','pick up the field pack from the near foot corner of its own bunk','four paired bunk/pack groups','shared northern approach')
        for q in sorted(bags):
            a=final[q];self.prop(a['id'],(q[0],75,4242),a['facing'])
        self.route('final bunk foot approaches',75,(-4373,-4357,4236,4244),(-4361,4236),[(-4371,4240),(-4367,4240),(-4363,4240),(-4359,4240)])
        self.route('weapon rack approach with window clear',75,(-4370,-4357,4187,4199),(-4357,4193),[(-4364,4198)])
        self.features.update(window_obstruction_removed=1,field_packs_moved_to_bunk_feet=4)
        return self

    def props_detail(self):
        final={}
        receipts=[]
        for path in BACKUPS.glob('cordon-checkpoint-*/report.json'):
            r=json.loads(path.read_text(encoding='utf8'))
            if r.get('applied') and r['phase'].startswith('props_'):receipts.append((path.parent.name.rsplit('-',1)[-1],r))
        for _,r in sorted(receipts):
            for a in r['decor']:final[tuple(a['pos'])]=a
        final={q:a for q,a in final.items() if self.view.block(q)==state('zcraft_decorations:'+a['id'],facing=a['facing'])}
        moved={(-4285,75,4211),(-4294,75,4220)}
        for q,a in final.items():
            if q not in moved:
                self.boxes.extend((b,a['id'],q) for b in self.visual_boxes(a['id'],q,a['facing']))
                continue
            for raw in a['collision_cells']:
                cell=tuple(raw);self.authorized.add(cell);self.put(cell,state('air'))
        self.group_at('repair shelter / compact bench stock','take parts from the two ends of the tool-equipped bench','southern repair bay; centre vehicle bay stays empty','west work edge and southern stock approach')
        self.loot_at('sfz_duidiepeijianxiang',(-4284,75,4219),'west','tool',(-4285,4221))
        self.loot_at('sfz_daxinggongjuxiang',(-4289,75,4220),'north','tool',(-4290,4220))
        self.route('repair bay stock at bench ends',75,(-4300,-4283,4200,4223),(-4299,4211),[(-4285,4221),(-4290,4220),(-4288,4218)])
        self.features['repair_stock_bound_to_bench']=2
        return self

    def props_windowfix(self):
        final={};receipts=[]
        for path in BACKUPS.glob('cordon-checkpoint-*/report.json'):
            r=json.loads(path.read_text(encoding='utf8'))
            if r.get('applied') and r['phase'].startswith('props_'):receipts.append((path.parent.name.rsplit('-',1)[-1],r))
        for _,r in sorted(receipts):
            for a in r['decor']:final[tuple(a['pos'])]=a
        final={q:a for q,a in final.items() if self.view.block(q)==state('zcraft_decorations:'+a['id'],facing=a['facing'])}
        moved={(-4316,75,4221),(-4376,75,4244),(-4377,75,4244),(-4386,75,4229)}
        for q,a in final.items():
            if q not in moved:
                self.boxes.extend((b,a['id'],q) for b in self.visual_boxes(a['id'],q,a['facing']))
                continue
            for raw in a['collision_cells']:
                cell=tuple(raw);self.authorized.add(cell);self.put(cell,state('air'))
        self.group_at('rations store / window clearance','unpack the canvas-covered delivery from the inner blank corner','northwest corner at the internal partition','east approach; west window stays clear')
        self.loot_at('sfz_csfanbuxiang',(-4316,75,4218),'east','generic',(-4314,4218))
        self.group_at('briefing / archive at blank wall','file and retrieve records beside the working area','blank west wall between its window groups','east drawer approach')
        for z in (4230,4231):self.prop('sfz_wenjiangui',(-4387,75,z),'west')
        self.prop('sfz_laji_4',(-4386,75,4232),'south')
        self.route('archive drawer and pantry delivery approaches',75,(-4387,-4375,4223,4244),(-4375,4227),[(-4385,4230),(-4385,4231)])
        self.route('pantry clear window and delivery corner',75,(-4317,-4306,4217,4227),(-4312,4217),[(-4314,4218),(-4315,4225)])
        self.features['tall_props_moved_off_windows']=3
        return self


if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('--phase',choices=['props_sample','props_full','props_finish','props_detail','props_windowfix'],default='props_sample');a.add_argument('--apply',action='store_true')
    args=a.parse_args();checkpoint.Checkpoint=Props;checkpoint.run(args.phase,args.apply)
