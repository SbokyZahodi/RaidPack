"""Authored western Svalka additions. Returns a plan; never writes the world."""
from __future__ import annotations

import copy
import hashlib
import itertools
import json
import math
from collections import Counter, deque

from dress_agroprom import AIR, DIRECTION, HORIZONTAL, state, packed_position, unpacked_position
from dress_nii_offices import OfficePlan, intersects
from nbtlib import get

BOUNDS = [(-4521,-4505,68,78,2440,2466),(-4521,-4505,68,76,2424,2438),
          (-4391,-4381,68,76,2097,2113),(-4182,-4170,65,71,1998,2011),
          (-4140,-4100,71,79,2120,2177)]
SURVEY_SHA = '82de217330be6b7bb3961a713fd794b3ef6d61be539f2b3d97967dc744716ee9'


def fingerprint(view):
    h = hashlib.sha256()
    for a,b,c,d,e,f in BOUNDS:
        for p in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
            s = view.block(p)
            h.update(json.dumps([p,s,view.entities.get(p)],sort_keys=True,separators=(',',':')).encode())
    return h.hexdigest()


class West(OfficePlan):
    def __init__(self, view):
        super().__init__(view)
        self.bounds = BOUNDS
        self.group = ''
        self.features = Counter()
        self.routes = []
        self.support_cards = []
        self.original_fingerprint = fingerprint(view)
        assert self.original_fingerprint == SURVEY_SHA, 'Western sites changed since survey or already upgraded'

    def put(self, p, block, entity=None):
        x,y,z = p
        assert any(a<=x<=b and c<=y<=d and e<=z<=f for a,b,c,d,e,f in BOUNDS), ('Bounds',p)
        old = self.view.block(p)
        assert p not in self.view.entities, ('Protected existing entity',p)
        assert not any(q in get(old,'Name') for q in ('_log','_wood','_leaves')), ('Existing timber/tree retained',p)
        assert p not in self.edits, ('Double write',p)
        if old == block and entity is None:
            return
        self.edits[p] = copy.deepcopy(block)
        if entity is not None:
            self.bes[p] = copy.deepcopy(entity)

    def add(self,p,name,**props):
        assert get(self.current(p),'Name') in AIR, ('Expected empty',p,self.current(p))
        self.put(p,state(name,**props))

    def replace(self,p,name,expected,**props):
        assert get(self.current(p),'Name') in {'minecraft:'+s for s in expected}, ('Survey mismatch',p,self.current(p))
        self.put(p,state(name,**props))

    def full_support(self,p):
        b = self.current(p); n = get(b,'Name')
        if n in AIR or n.startswith(('framedblocks:','zcraft_decorations:')):
            return False
        if n.endswith('_slab'):
            return get(get(b,'Properties',{}),'type') in ('top','double')
        return not any(t in n for t in ('_stairs','_pane','fence','bars','ladder','leaves','lantern'))

    def decor(self,name,p,facing='south',*,tabletop=False):
        boxes = self.visual_boxes(name,p,facing)
        bottom = min(b[1] for b in boxes)
        assert abs(bottom-p[1]) <= .065, ('Unexpected model floor',name,p,bottom)
        if tabletop:
            feet = [b for b in boxes if abs(b[1]-bottom)<.02]
            top = [b for b,_,_ in self.boxes if abs(b[4]-bottom)<.02]
            assert feet and all(any(t[0]-.01<=b[0] and t[3]+.01>=b[3] and t[2]-.01<=b[2] and t[5]+.01>=b[5] for t in top) for b in feet), ('Table support',name,p)
        else:
            for b in boxes:
                if abs(b[1]-bottom)>.065:
                    continue
                for x,z in itertools.product(range(math.floor(b[0]+1e-5),math.ceil(b[3]-1e-5)),range(math.floor(b[2]+1e-5),math.ceil(b[5]-1e-5))):
                    assert self.full_support((x,p[1]-1,z)), ('Unsupported foot',name,p,(x,z))
        for b in boxes:
            for q in itertools.product(*(range(math.floor(b[i]+1e-5),math.ceil(b[i+3]-1e-5)) for i in range(3))):
                if q[1] < p[1]:
                    assert self.full_support(q), ('Below floor',name,q)
                else:
                    assert get(self.current(q),'Name') in AIR, ('Visible intersection',name,p,q,self.current(q))
            for old,on,op in self.boxes:
                assert not intersects(b,old), ('Model overlap',name,p,on,op)
        shape = self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']
        cells = {unpacked_position(k) for k in shape['shapes']} | {(0,0,0)}
        placed=[]
        for dx,dy,dz in sorted(cells):
            q=p[0]+dx,p[1]+dy,p[2]+dz
            if q[1]<p[1]:
                assert self.full_support(q) or tabletop, ('Collision below floor',name,q)
                continue
            assert get(self.current(q),'Name') in AIR, ('Collision occupied',name,q)
            if q==p:
                self.put(q,state('zcraft_decorations:'+name,facing=facing))
            else:
                self.put(q,state('zcraft_decorations:collision_proxy'),{
                    'id':(8,'zcraft_decorations:collision_proxy'),'x':(3,q[0]),'y':(3,q[1]),'z':(3,q[2]),
                    'Origin':(4,packed_position(p)),'BlockName':(8,name),'Facing':(1,DIRECTION[facing])})
            placed.append(q)
        self.anchors.append(dict(id=name,pos=p,facing=facing,group=self.group,collision_cells=placed,fingerprint=shape['fingerprint']))
        self.support_cards.append(dict(id=name,pos=p,kind='model tabletop' if tabletop else 'full supporting floor',bottom=bottom))
        self.boxes.extend((b,name,p) for b in boxes)

    def route(self,label,y,bounds,start,targets):
        self.routes.append(dict(label=label,y=y,bounds=bounds,start=start,targets=targets))

    def architecture(self):
        # Existing silhouettes remain: whole cottage, roofless brick ruin and dugout.
        self.group = 'wooden cottage: entrance and repaired lower facade'
        for x in range(-4516,-4508):
            self.replace((x,70,2443),'spruce_planks',{'birch_planks','spruce_planks','birch_slab'})
        self.add((-4514,71,2454),'glass_pane',north='true',south='true',east='false',west='false',waterlogged='false')
        self.add((-4511,72,2454),'lantern',hanging='true',waterlogged='false')
        for z in (2454,2455):
            self.replace((-4511,69,z),'oak_slab',{'oak_slab'},type='double',waterlogged='false')
        self.features['cottage_facade_sill_window_light'] += 1

        self.group = 'western brick roof ruin: retained broken roof ribs'
        for x in (-4517,-4516,-4515,-4511,-4510):
            self.add((x,72,2427),'brick_slab',type='bottom',waterlogged='false')
        self.replace((-4510,69,2432),'air',{'smooth_stone_slab'})
        self.features['ruin_broken_wall_capping'] += 1

        self.group = 'small brick ruin: remaining lintel and rain-damaged sills'
        for x in range(-4388,-4383):
            self.add((x,72,2099),'spruce_slab',type='bottom',waterlogged='false')
        for z in (2102,2103):
            self.replace((-4383,70,z),'cracked_stone_bricks',{'brick_slab'})
        self.replace((-4386,70,2111),'air',{'brick_slab'})
        self.features['brick_ruin_partial_lintel_sills'] += 1

        self.group = 'dugout: timber portal, central entrance retained'
        for x in (-4178,-4174):
            self.replace((x,67,2005),'spruce_wood',{'spruce_slab'},axis='y')
            self.add((x,68,2005),'spruce_wood',axis='y')
        for x in range(-4178,-4173):
            self.replace((x,69,2005),'spruce_wood',{'dirt','grass_block','air'},axis='x')
        self.features['dugout_supported_portal'] += 1

        self.group = 'road tunnel: inset wall luminaires and lower masonry repairs'
        for z in (2127,2142,2157,2167):
            walls=[x for x in range(-4140,-4099) if get(self.current((x,75,z)),'Name')=='minecraft:quartz_block']
            assert len(walls)>=2, ('Tunnel walls',z,walls)
            for x in (min(walls),max(walls)):
                self.replace((x,76,z),'sea_lantern',{'quartz_block'})
                self.replace((x,73,z),'cracked_stone_bricks',{'quartz_block'})
        self.features['tunnel_inset_lights'] = 8

    def furnish(self):
        self.group = 'cottage: sleep west, stores north, work table northeast'
        self.decor('sfz_mubanchuang',(-4516,70,2445),'south')
        self.decor('sfz_huojia',(-4514,70,2444),'south')
        self.decor('sfz_zhuozi_4',(-4511,70,2445),'south')
        self.decor('sfz_dengzi',(-4511,70,2447),'north')
        self.decor('sfz_gongjuxiang',(-4511,71,2445),'south',tabletop=True)
        self.decor('sfz_dengshanbao',(-4516,70,2448),'north')
        for n,p in [('sfz_laji_4',(-4514,70,2446)),('sfz_laji_5',(-4516,70,2450)),('sfz_shuipinglaji',(-4510,70,2451)),('sfz_sanluodebaozhi',(-4514,70,2451))]:
            self.decor(n,p)
        self.route('cottage entrance to work/sleep',70,(-4516,-4509,2444,2455),(-4511,2455),[(-4511,2448),(-4515,2447),(-4513,2445)])

        self.group = 'roofless western workshop: tools and small salvaged packages'
        self.decor('sfz_gongjuxiang',(-4516,69,2430),'south')
        self.decor('sfz_zhixiang',(-4510,69,2428),'south')
        self.decor('sfz_laji_4',(-4516,69,2428))
        self.decor('sfz_laji_5',(-4515,69,2429))
        self.decor('sfz_shuipinglaji',(-4517,69,2431))
        self.route('roof ruin: south opening to work',69,(-4517,-4509,2428,2434),(-4510,2433),[(-4515,2430),(-4510,2430)])

        self.group = 'brick ruin: covered-end bench and rear salvage'
        self.decor('sfz_zhuozi_4',(-4386,70,2101),'south')
        self.decor('sfz_gongjuxiang',(-4386,71,2101),'south',tabletop=True)
        self.decor('sfz_zhixiang',(-4388,70,2108),'south')
        self.decor('sfz_laji_4',(-4388,70,2102))
        self.decor('sfz_laji_5',(-4388,70,2109))
        self.decor('sfz_sanluodebaozhi',(-4385,70,2109))
        self.route('brick ruin: south break to work table',70,(-4388,-4384,2100,2112),(-4386,2112),[(-4386,2103),(-4387,2108)])

        self.group = 'dugout: low bed, pack and personal stores at side walls'
        self.decor('sfz_mubanchuang',(-4178,67,2001),'south')
        self.decor('sfz_zhixiang',(-4174,67,2001),'south')
        self.decor('sfz_dengshanbao',(-4178,67,2003),'north')
        self.decor('sfz_laji_4',(-4174,67,2003))
        self.decor('sfz_laji_3',(-4177,67,2004))
        self.decor('sfz_shuipinglaji',(-4174,67,2004))
        self.route('dugout: interior passage',67,(-4178,-4174,2001,2004),(-4176,2004),[(-4176,2001),(-4177,2002),(-4175,2002)])

        self.group = 'tunnel: small discarded packing only at wall-side portal margins'
        for z in (2128,2166):
            walls=[x for x in range(-4140,-4099) if get(self.view.block((x,75,z)),'Name')=='minecraft:quartz_block']
            x=min(walls)+2
            self.decor('sfz_laji_4',(x,73,z))
            self.decor('sfz_shuipinglaji',(x,73,z+2))

    def validate(self):
        reports=[]
        for r in self.routes:
            y=r['y'];a,b,c,d=r['bounds']
            def clear(p):
                x,z=p
                if not self.full_support((x,y-1,z)):
                    return False
                body=(x+.2,y,z+.2,x+.8,y+1.8,z+.8)
                if any(intersects(body,box) for box,_,_ in self.boxes):
                    return False
                return all(get(self.current((x,yy,z)),'Name') in AIR for yy in (y,y+1))
            assert clear(r['start']), ('Route start',r['label'],r['start'])
            seen={r['start']};q=deque(seen)
            while q:
                x,z=q.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    p=x+dx,z+dz
                    if a<=p[0]<=b and c<=p[1]<=d and p not in seen and clear(p):
                        seen.add(p);q.append(p)
            assert set(r['targets'])<=seen, ('Unreachable',r['label'],set(r['targets'])-seen)
            reports.append(dict(label=r['label'],reachable_cells=len(seen),standing_volume=[.6,1.8],targets=r['targets']))
        # Through-road test follows its surveyed diagonal centre at width 2.
        tunnel=[]
        for z in range(2125,2170):
            walls=[x for x in range(-4140,-4099) if get(self.view.block((x,75,z)),'Name') in {'minecraft:quartz_block','framedblocks:framed_corner_slope'}]
            centre=(min(walls)+max(walls))//2
            for x in (centre,centre+1):
                assert self.full_support((x,72,z)), ('Tunnel floor',x,z)
                for y in (73,74,75):
                    assert get(self.current((x,y,z)),'Name') in AIR, ('Tunnel vehicle route',x,y,z)
            tunnel.append((centre,z))
        self.validation=dict(routes=reports,tunnel_clear_width=2,tunnel_clear_height=3,tunnel_rows=len(tunnel),model_supports=self.support_cards)
        self.summary=dict(group='west',cells=len(self.edits),props=len(self.anchors),features=dict(self.features),survey_sha=self.original_fingerprint,sites=5)
        return self.validation


def build(view):
    p=West(view)
    try:
        p.architecture()
        p.furnish()
        p.validate()
        return p
    except BaseException:
        p.jar.close()
        raise
