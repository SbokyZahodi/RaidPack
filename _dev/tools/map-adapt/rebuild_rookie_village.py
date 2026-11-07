"""Authored second pass on Cordon's rookie village; offline plan only.

Installed STALKER pack: red_wool is corrugated slate, cyan_wool is faded
blue plaster, pink_wool is pale brick, and nether_bricks is rusty sheet metal.
The seven existing house footprints, central street, bunker and trees remain.
"""
import copy
import hashlib
import json
import itertools
from collections import Counter
from dress_agroprom import AIR, state
from dress_nii_offices import OfficePlan
from rebuild_cordon import Cordon
from nbtlib import get

BOUNDS=[(-4441,-4355,69,81,3794,3842)]
# label, footprint, roof material, roof failure rectangle (or no failure)
HOUSES=[
 ('west cottage',(-4432,-4424,3818,3830),'red_wool',(-4431,-4430,3826,3828)),
 ('long brick house',(-4416,-4407,3827,3840),'nether_bricks',None),
 ('white cottage',(-4393,-4381,3799,3808),'red_wool',(-4392,-4391,3802,3803)),
 ('blue house',(-4374,-4357,3796,3805),'red_wool',(-4361,-4359,3797,3798)),
 ('pale brick cottage',(-4375,-4367,3828,3836),'red_wool',(-4369,-4368,3833,3834)),
]

class Village(Cordon):
    def __init__(self,v):
        OfficePlan.__init__(self,v)
        self.bounds=BOUNDS;self.group='';self.routes=[];self.support_cards=[]
        self.features=Counter();self.retained={};self.geometry=[];self.loot=[]

    def put(self,p,b,entity=None):
        x,y,z=p
        assert -4441<=x<=-4355 and 69<=y<=81 and 3794<=z<=3842,('bounds',p)
        old=self.view.block(p);be=self.view.entities.get(p)
        assert not be or get(be,'id').startswith('framedblocks:'),('protected BE',p)
        assert not get(old,'Name').startswith('zcraft_decorations:'),('protected prop',p)
        assert not any(t in get(old,'Name') for t in ('_log','_wood','leaves')),('tree/timber',p)
        self.edits.pop(p,None);self.bes.pop(p,None)
        if old==b and be==entity:return
        self.edits[p]=copy.deepcopy(b)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def roof_cell(self,p,material,heights):
        assert all(0<=d<=16 for d in heights) and max(heights)>0
        be={'id':(8,'framedblocks:framed_collapsible_block'),
            'x':(3,p[0]),'y':(3,p[1]),'z':(3,p[2]),'face':(3,1),
            'offsets':(3,sum((16-d)<<(i*5) for i,d in enumerate(heights))),
            'camo':(10,{'type':(8,'framedblocks:block'),'state':(10,state(material))}),
            'glowing':(1,0),'intangible':(1,0),'reinforced':(1,0),'updated':(1,0)}
        self.put(p,state('framedblocks:framed_collapsible_block',face='up',waterlogged='false',solid='true',rot_split_line='false'),be)

    def shells(self):
        self.group='weathering: lower-wall damp, exposed brick at corners and window reveals'
        for label,(a,b,c,d),material,hole in HOUSES:
            for x,z in itertools.product(range(a,b+1),range(c,d+1)):
                edge=x in (a,b) or z in (c,d)
                if not edge:continue
                for y in (70,71,72):
                    p=x,y,z;n=self.name(p)
                    if p in self.view.entities:continue
                    if n in {'light_gray_wool','white_wool','cyan_wool','pink_wool','chiseled_quartz_block','bricks','quartz_block'}:
                        corner=min(abs(x-a),abs(x-b))+min(abs(z-c),abs(z-d))
                        # Patches follow ground moisture/corners, not a random checkerboard.
                        if y==70: self.block(p,'cracked_stone_bricks' if (x+z)%7<3 else 'bricks')
                        elif corner<=1 and ((x+z)%9<4):self.block(p,'bricks')
                        elif n=='chiseled_quartz_block':self.block(p,'light_gray_wool')
            self.features['weathered_house_shells']+=1

        # Replace unsupported roof forms with continuous, lower pitched slate.
        # Original household equipment/chimneys remain, and roofless ruins stay open.
        for label,(a,b,c,d),material,hole in HOUSES:
            self.group=label+': pitched roof, exposed purlins and a local rain collapse'
            for x,z,y in itertools.product(range(a-1,b+2),range(c-1,d+2),range(73,80)):
                p=x,y,z;n=self.name(p)
                if p in self.view.entities and not get(self.view.entities[p],'id').startswith('framedblocks:'):continue
                if n.startswith(('framed_','oak_','nether_brick_')) or n in {'red_wool','lime_terracotta','pink_terracotta','cobblestone_slab'}:
                    self.block(p,'air')
            along_x=(b-a)>=(d-c)
            def height(x,z):
                return min(z-c,d+1-z)*8 if along_x else min(x-a,b+1-x)*8
            for x,z in itertools.product(range(a,b+1),range(c,d+1)):
                hs=[height(x,z),height(x,z+1),height(x+1,z+1),height(x+1,z)]
                base=min(hs)//16
                # At an integer boundary use the lower cell for a full upper face.
                if min(hs)==max(hs) and min(hs)%16==0:base-=1
                depths=[h-base*16 for h in hs]
                p=x,73+base,z
                assert max(depths)<=16,(label,p,depths)
                missing=hole and hole[0]<=x<=hole[1] and hole[2]<=z<=hole[3]
                if not missing and self.name(p) not in {'bricks','stone_brick_slab'}:
                    self.roof_cell(p,material,depths)
                # Close gable ends down to the top of the existing wall.
                gable=(x in (a,b)) if along_x else (z in (c,d))
                if gable:
                    for y in range(73,p[1]):
                        if self.name((x,y,z))=='air':self.block((x,y,z),'light_gray_wool' if label!='long brick house' else 'bricks')
            # Eave tie and regular purlins directly meet surviving walls.
            if along_x:
                for z in (c,d):
                    for x in range(a+1,b):
                        if self.name((x,73,z))=='air':self.block((x,73,z),'spruce_slab',type='bottom',waterlogged='false')
                for x in range(a+2,b,4):
                    for z in range(c+1,d):
                        if self.name((x,73,z))=='air':self.block((x,73,z),'spruce_slab',type='bottom',waterlogged='false')
            else:
                for z in range(c+2,d,4):
                    for x in range(a+1,b):
                        if self.name((x,73,z))=='air':self.block((x,73,z),'spruce_slab',type='bottom',waterlogged='false')
            self.features['rebuilt_pitched_roofs']+=1
            if hole:self.features['local_roof_collapses']+=1

        # Roofless north ruin: replace bright quartz remnants with aged lime plaster.
        for x,z,y in itertools.product(range(-4421,-4409),range(3796,3804),range(70,74)):
            p=x,y,z
            if self.name(p)=='quartz_block' and p not in self.view.entities:self.block(p,'light_gray_wool')
        # The ruined roof retains two supported broken ties, rather than a grid
        # of bright unsupported procedural frame models in the external map.
        for x,z,y in itertools.product(range(-4421,-4409),range(3796,3804),range(73,78)):
            p=x,y,z
            if self.name(p) in {'framed_slope','framed_corner_slope','framed_inner_corner_slope'}:
                self.block(p,'air')
        for z in (3797,3802):
            for x in range(-4420,-4410):
                if self.name((x,73,z))=='air':self.block((x,73,z),'spruce_slab',type='bottom',waterlogged='false')
        # Skeletal south ruin: retain masonry, turn toy-like fence trusses into weathered beams.
        for x,z,y in itertools.product(range(-4397,-4387),range(3828,3837),range(72,77)):
            p=x,y,z
            if self.name(p)=='oak_fence':self.block(p,'spruce_fence',north='true',south='true',east='false',west='false',waterlogged='false')

    def windows(self):
        self.group='broken windows: masonry reveals, surviving dirty panes, one boarded opening'
        # Openings are two high and never replace doors or retained furniture.
        for x,z,along_x in [(-4432,3824,False),(-4393,3803,False),(-4387,3799,True),
                            (-4370,3796,True),(-4360,3805,True),(-4367,3831,False)]:
            for y in (71,72):
                p=x,y,z
                assert p not in self.view.entities,('window BE',p)
                self.block(p,'glass_pane' if y==71 else 'air',**(dict(north=str(not along_x).lower(),south=str(not along_x).lower(),east=str(along_x).lower(),west=str(along_x).lower(),waterlogged='false') if y==71 else {}))
            self.features['broken_window_openings']+=1

    def loot_prop(self,n,p,facing,role,approach):
        self.group=role
        self.prop(n,p,facing)
        self.loot.append(dict(id=n,pos=p,role=role,approach=approach))

    def dressing(self):
        # Fixed, authored service corners with clear standing space at each facade.
        self.loot_prop('sfz_gongjuxiang',(-4425,70,3819),'south','west cottage: tools below north wall',(-4426,3820))
        self.loot_prop('sfz_yiliaoxiangzi',(-4382,70,3805),'west','white cottage: abandoned first aid corner',(-4383,3805))
        self.loot_prop('sfz_csdanyaoxiang',(-4365,70,3797),'south','blue house: ammunition by old sleeping room',(-4365,3799))
        self.loot_prop('sfz_dengshanbao',(-4372,70,3835),'south','pale cottage: forgotten personal kit by south wall',(-4369,3834))
        self.loot_prop('sfz_gongjuxiang',(-4414,70,3797),'south','north ruin: salvage tools at broken wall',(-4413,3798))
        self.loot_prop('sfz_zhixiang',(-4394,70,3829),'south','south ruin: abandoned household supplies',(-4394,3830))
        self.loot_prop('sfz_dengshanbao',(-4409,70,3828),'north','brick house: belongings at north sleeping bay',(-4410,3829))
        # Rain ingress and collapse residue; existing richer household clutter stays.
        self.group='windblown litter under broken roofs and beside fences'
        self.clutter([(-4430,70,3828),(-4388,70,3804),(-4360,70,3803),(-4369,70,3829),(-4392,70,3830)])

    def yards(self):
        self.group='abandoned gardens: unworked beds and low weeds at wall bases'
        # Remove abandoned crop placeholders, keep paths and their width.
        for x,z in itertools.product(range(-4440,-4355),range(3795,3842)):
            p=x,70,z;n=self.name(p)
            if n=='pumpkin_stem':
                self.block(p,'dead_bush' if (x+z)%3==0 else 'air')
                self.features['abandoned_crop_cells']+=1
        for x,z in [(-4433,3820),(-4433,3829),(-4394,3800),(-4394,3806),(-4376,3829),(-4366,3835),(-4356,3799),(-4356,3804),(-4398,3835),(-4422,3801)]:
            if self.name((x,70,z))=='air' and self.name((x,69,z)) in {'grass_block','dirt'}:
                self.block((x,70,z),'fern');self.features['wall_base_weeds']+=1
        # Grounded masonry fragments at damaged facades, outside the village street.
        for x,z in [(-4434,3827),(-4434,3828),(-4394,3802),(-4356,3797),(-4366,3834)]:
            if self.name((x,70,z))=='air' and self.full_support((x,69,z)):
                self.block((x,70,z),'stone_slab',type='bottom',waterlogged='false')
                self.features['fallen_masonry_fragments']+=1

    def access(self):
        # Door-to-room routes are the previous surveyed circulation, extended to loot.
        for label,bounds,start,targets in [
          ('west cottage',(-4431,-4425,3819,3829),(-4429,3821),[(-4426,3820)]),
          ('white cottage',(-4392,-4382,3800,3807),(-4383,3806),[(-4383,3805)]),
          ('blue house',(-4373,-4358,3797,3808),(-4365,3807),[(-4365,3799)]),
          ('pale cottage',(-4374,-4368,3829,3835),(-4374,3831),[(-4369,3834)]),
          ('brick house',(-4415,-4408,3828,3839),(-4415,3829),[(-4410,3829)]),
          ('north ruin',(-4420,-4411,3797,3802),(-4419,3802),[(-4413,3798)]),
          ('south ruin',(-4396,-4389,3829,3835),(-4396,3830),[(-4394,3830)])]:
            self.route_to(label+': entry to loot',70,bounds,start,targets)
        self.validate()
        self.summary.update(location='Cordon rookie village',loot_objects=self.loot,roof_profiles='continuous half-rise slate; four local collapses',protected_template_updated=False)

def build(view):
    h=hashlib.sha256()
    for x,z,y in itertools.product(range(-4441,-4354),range(3794,3843),range(69,82)):
        q=x,y,z;s=view.block(q)
        h.update(json.dumps([q,s,view.entities.get(q)],sort_keys=True,separators=(",",":")).encode())
    assert h.hexdigest()=="a88c36a6d1b47598a223861a4f14fb9b93a35c7faa6b76eb8b965ba46a0f4639", "Village changed since survey; inspect before applying"
    p=Village(view)
    try:
        p.shells();p.windows();p.dressing();p.yards();p.access()
        return p
    except BaseException:p.jar.close();raise









