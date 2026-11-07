"""Authored Cordon renovation, offline. Build a guarded plan without writing.

Original gabled roofs, shell footprints, roads, mill, vehicles, bunker and
non-frame block entities are retained. See CORDON_REBUILD.md for site roles.
"""
import copy
import itertools
import math
from collections import Counter
from dress_agroprom import AIR, state
from dress_nii_offices import OfficePlan
from upgrade_svalka_west import West
from nbtlib import get

BOUNDS = [(-4441,-4355,69,80,3794,3842),
          (-4152,-4133,76,85,3504,3528),
          (-4198,-4184,76,82,3531,3551),
          (-3987,-3966,71,79,3628,3655),
          (-4037,-4022,71,77,3617,3639),
          (-4349,-4315,85,92,3047,3153),
          (-4295,-4260,85,97,3047,3153),
          (-4203,-4167,77,83,3308,3348)]

class Cordon(West):
    def __init__(self,view):
        OfficePlan.__init__(self,view)
        self.bounds=BOUNDS; self.group=''; self.routes=[]; self.support_cards=[]
        self.features=Counter(); self.retained={}; self.geometry=[]

    def put(self,p,block,entity=None):
        x,y,z=p
        assert any(a<=x<=b and c<=y<=d and e<=z<=f for a,b,c,d,e,f in BOUNDS),('bounds',p)
        old=self.view.block(p);be=self.view.entities.get(p)
        assert not be or get(be,'id').startswith('framedblocks:'),('protected BE',p)
        assert not any(t in get(old,'Name') for t in ('_log','_wood','leaves')),('tree',p)
        if old==block and not entity:
            self.edits.pop(p,None);self.bes.pop(p,None);return
        self.edits[p]=copy.deepcopy(block);self.bes.pop(p,None)
        if entity:self.bes[p]=copy.deepcopy(entity)

    def block(self,p,name,**props): self.put(p,state(name,**props))
    def name(self,p): return get(self.current(p),'Name').split(':')[-1]
    def full_support(self,p):
        if self.name(p) in {'water','lava','grass','tall_grass','fern','large_fern','snow'}:return False
        return super().full_support(p)
    def fill(self,box,name,**props):
        a,b,c,d,e,f=box
        assert a<=b and c<=d and e<=f,('inverted bounds',box)
        for p in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):self.block(p,name,**props)
    def clear_placeholders(self,box,names):
        a,b,c,d,e,f=box
        for p in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
            if self.name(p) in names and p not in self.view.entities:
                # Retain all supports beneath original machines/beds.
                if (p[0],p[1]+1,p[2]) not in self.view.entities:self.block(p,'air')
    def prop(self,n,p,facing='south'):
        self.decor(n,p,facing)
    def clutter(self,points):
        for i,p in enumerate(points):self.prop(('sfz_laji_3','sfz_laji_4','sfz_laji_5','sfz_shuipinglaji')[i%4],p)
    def shelf(self,p):self.prop('sfz_huojia',p,'south')
    def table(self,p,chair):
        self.prop('sfz_zhuozi_4',p)
        self.prop('sfz_dengzi',chair,'north')
    def route_to(self,label,y,bounds,start,targets):self.route(label,y,bounds,start,targets)

    def village(self):
        self.group='village: preserve footprints and gabled roof profiles; grounded plinths'
        # Colour and roof identities remain; the exposed ground course becomes masonry.
        for a,b,z0,z1 in [(-4432,-4424,3818,3830),(-4393,-4381,3799,3808),
                            (-4374,-4357,3796,3805),(-4375,-4367,3828,3836)]:
            for x,z in itertools.product(range(a,b+1),range(z0,z1+1)):
                p=x,70,z
                if (x in (a,b) or z in (z0,z1)) and self.name(p) in {
                    'light_gray_wool','pink_wool','oak_planks','chiseled_quartz_block'}:
                    self.block(p,'bricks')
        self.features['masonry_plinths']=4

        # Replace abstract blocks posing as furniture with actual usable groups.
        self.group='village white cottage: sleep south, shared work east, food stores north'
        self.clear_placeholders((-4392,-4382,70,72,3800,3807),
                                {'lime_terracotta','pink_terracotta','oak_planks','gray_carpet','white_wool'})
        self.shelf((-4391,70,3800));self.table((-4384,70,3801),(-4384,70,3803))
        self.prop('sfz_dengshanbao',(-4391,70,3806),'south')
        self.clutter([(-4391,70,3802),(-4390,70,3803),(-4384,70,3804),(-4387,70,3805)])
        self.route_to('white cottage: existing south door to table and stores',70,
                      (-4392,-4382,3800,3807),(-4383,3806),[(-4385,3803),(-4390,3801),(-4387,3806)])

        self.group='village blue house: shared sleeping west, dining northeast; original brick partitions'
        self.prop('sfz_mubanchuang',(-4373,70,3797))
        self.shelf((-4370,70,3797));self.table((-4362,70,3798),(-4362,70,3800))
        self.clutter([(-4371,70,3799),(-4373,70,3803),(-4360,70,3799),(-4362,70,3803),(-4359,70,3804)])
        self.route_to('blue house: vestibule to shared dining and sleeping',70,
                      (-4373,-4358,3797,3808),(-4365,3807),[(-4362,3804),(-4363,3800),(-4371,3798)])

        self.group='village west cottage: replace wool partitions with a coherent two-room plan'
        self.clear_placeholders((-4431,-4425,70,72,3819,3829),{'white_wool','green_wool','oak_planks','birch_planks','jack_o_lantern'})
        self.prop('sfz_mubanchuang',(-4431,70,3826));self.shelf((-4431,70,3819))
        self.table((-4426,70,3824),(-4426,70,3826))
        self.clutter([(-4429,70,3823),(-4431,70,3824),(-4425,70,3828),(-4429,70,3828)])
        self.route_to('west cottage: broken north entry to rest and work',70,
                      (-4431,-4425,3819,3829),(-4429,3821),[(-4430,3820),(-4430,3826),(-4428,3824)])

        self.group='village long brick house: existing beds and stove retained; repair and household storage'
        self.clear_placeholders((-4415,-4408,70,71,3828,3839),{'birch_slab','lime_terracotta','pink_terracotta'})
        self.shelf((-4413,70,3828));self.table((-4413,70,3833),(-4413,70,3835))
        self.prop('sfz_zhixiang',(-4411,70,3838))
        self.clutter([(-4415,70,3834),(-4410,70,3830),(-4410,70,3837),(-4413,70,3837)])
        self.route_to('long brick house: west entry to original beds and repair table',70,
                      (-4415,-4408,3828,3839),(-4415,3829),[(-4412,3831),(-4411,3834),(-4413,3838)])

        self.group='village pink cottage: stable floor, twin sleep bays and personal storage'
        self.fill((-4374,-4368,69,69,3829,3835),'spruce_planks')
        self.prop('sfz_mubanchuang',(-4374,70,3829));self.shelf((-4372,70,3829))
        self.prop('sfz_mubanchuang',(-4370,70,3833))
        self.clutter([(-4374,70,3834),(-4373,70,3834),(-4368,70,3829),(-4368,70,3834)])
        self.route_to('pink cottage: west door to both sleeping bays',70,
                      (-4374,-4368,3829,3835),(-4374,3831),[(-4372,3831),(-4369,3831),(-4368,3835)])

        self.group='village roofless brick ruin: salvage bench, stable surviving floor and local rubble'
        self.fill((-4420,-4411,69,69,3797,3802),'spruce_planks')
        self.clear_placeholders((-4420,-4411,70,70,3797,3802),{'oak_slab'})
        self.table((-4418,70,3798),(-4418,70,3800));self.prop('sfz_zhixiang',(-4412,70,3801))
        self.clutter([(-4420,70,3801),(-4412,70,3799),(-4412,70,3797)])
        self.route_to('brick ruin: open south breach to salvage',70,
                      (-4420,-4411,3797,3802),(-4419,3802),[(-4417,3800),(-4413,3800)])

        self.group='village small skeletal ruin: abandoned repair nook; preserve missing roof'
        self.fill((-4396,-4389,69,69,3829,3835),'spruce_planks')
        self.prop('sfz_zhixiang',(-4395,70,3829));self.prop('sfz_gongjuxiang',(-4391,70,3834))
        self.clutter([(-4394,70,3834),(-4395,70,3833),(-4390,70,3829),(-4389,70,3831)])

        # Shallow window sills and restrained entrance lighting. These replace cells,
        # rather than putting full obstructions into the village circulation.
        for p in [(-4393,70,3800),(-4393,70,3805),(-4374,70,3798),(-4357,70,3800),
                  (-4376,70,3834),(-4368,70,3834),(-4432,70,3828)]:
            if self.name(p) in {'bricks','oak_planks','light_gray_wool','pink_wool'}:
                self.block(p,'stone_bricks')
        self.features['village_reworked_interiors']=7

    def barn(self):
        self.group='mill barn: retained tall roof; grounded timber frame, repaired boards and workshops'
        self.fill((-4149,-4136,76,76,3507,3525),'spruce_planks')
        # Four continuous roof-bearing bents; central working aisle stays open.
        for z in (3507,3513,3519,3525):
            for x in (-4149,-4136):
                self.fill((x,x,77,80,z,z),'spruce_wood',axis='y')
            self.fill((-4149,-4136,81,81,z,z),'spruce_wood',axis='x')
        for x in (-4150,-4135):
            for z in range(3506,3527):
                if self.name((x,77,z))=='light_gray_wool':self.block((x,77,z),'stone_bricks')
            for z in (3510,3516,3522):
                for y in (78,79):
                    if self.name((x,y,z))=='light_gray_wool':
                        self.block((x,y,z),'glass_pane',east='false',west='false',north='true',south='true',waterlogged='false')
        self.shelf((-4148,77,3507));self.shelf((-4146,77,3507))
        self.table((-4147,77,3516),(-4147,77,3518))
        self.prop('sfz_gongjuxiang',(-4147,77,3521))
        self.prop('sfz_zhixiang',(-4138,77,3508));self.prop('sfz_zhixiang',(-4138,77,3511))
        self.clutter([(-4148,77,3510),(-4146,77,3511),(-4138,77,3516),(-4137,77,3523),(-4147,77,3524),(-4148,77,3523)])
        self.route_to('mill barn: existing east door to bench, stores and rear work area',77,
                      (-4149,-4135,3507,3525),(-4135,3523),[(-4143,3508),(-4144,3517),(-4144,3524)])
        self.features['mill_barn_structural_bents']=4

    def farm(self):
        self.group='eastern farm long barn: livestock bays become salvage workshop; retain skeletal brick roof'
        # Existing open brick shell and trusses are the recognisable silhouette.
        # Raised walkway was already at y72; use the same level for the serviced floor.
        self.fill((-3985,-3968,72,72,3630,3652),'stone_bricks')
        # Former continuous animal rails need service openings to both bays.
        for x,z,y in itertools.product((-3980,-3973),range(3638,3641),(73,74)):
            q=x,y,z
            if self.name(q)=='framed_fence':self.block(q,'air')
        for z in (3630,3637,3644,3651):
            for x in (-3985,-3968):
                for y in (73,74):
                    if self.name((x,y,z))=='air':self.block((x,y,z),'spruce_wood',axis='y')
        self.shelf((-3984,73,3630));self.shelf((-3982,73,3630))
        self.table((-3983,73,3635),(-3983,73,3637))
        self.prop('sfz_gongjuxiang',(-3983,73,3640))
        self.prop('sfz_zhixiang',(-3970,73,3631));self.prop('sfz_zhixiang',(-3970,73,3641))
        self.clutter([(-3984,73,3641),(-3982,73,3642),(-3970,73,3634),(-3969,73,3647),(-3983,73,3650),(-3984,73,3651)])
        self.route_to('farm barn: south threshold to repair and rear stores',73,
                      (-3985,-3968,3630,3653),(-3976,3653),[(-3976,3631),(-3981,3638),(-3972,3641)])
        self.features['farm_workshop']=1

    def factory(self):
        self.group='north industrial yard: original repeated sheds and military beds retained; masonry footings'
        # Replace only the lowest concrete course of the existing long sheds.
        for a,b,c,d,e,f in BOUNDS[5:7]:
            for x,z in itertools.product(range(a,b+1),range(e,f+1)):
                p=x,86,z
                if self.name(p)=='light_gray_terracotta':self.block(p,'stone_bricks')
        # Four individually placed loading/service groups in original side aisles.
        for z in (3053,3080,3107,3134):
            self.group=f'north west shed {z}: wall-linked stores and packing residue'
            self.prop('sfz_huojia',(-4346,86,z-2),'east');self.prop('sfz_zhixiang',(-4345,86,z))
            self.clutter([(-4346,86,z+2),(-4345,86,z+2),(-4346,86,z+4)])
            self.route_to(f'north west shed {z}: existing side aisle',86,
                          (-4346,-4339,z-3,z+3),(-4341,z-2),[(-4344,z-2),(-4343,z+1)])
        self.features['north_shed_storage_groups']=4

    def exteriors(self):
        self.group='village: stove-aligned brick flues, retained pitched roofs and supported porch'
        # Both flues rise directly from retained cooking fixtures, through the roof.
        for x,z,lo,hi in [(-4408,3835,71,78),(-4389,3800,71,76)]:
            self.fill((x,x,lo,hi,z,z),'bricks')
            self.block((x,hi+1,z),'stone_brick_slab',type='bottom',waterlogged='false')
        # Extend the white cottage's existing south porch. Three clear cells between
        # its posts preserve the approach to the original door at x=-4383.
        self.fill((-4385,-4381,69,69,3809,3811),'spruce_planks')
        for x in (-4385,-4381):
            self.fill((x,x,70,72,3811,3811),'spruce_wood',axis='y')
        self.fill((-4385,-4381,73,73,3808,3811),'oak_slab',type='bottom',waterlogged='false')
        self.block((-4383,72,3810),'lantern',hanging='true',waterlogged='false')
        self.prop('sfz_zhixiang',(-4385,70,3809))
        self.prop('sfz_dengshanbao',(-4381,70,3809))
        self.clutter([(-4384,70,3810),(-4382,70,3809)])
        # An inset lintel and local lower-wall repairs retain the ruin's broken outline.
        for x in (-4420,-4419,-4418):
            if self.name((x,72,3796))=='air':self.block((x,72,3796),'brick_slab',type='bottom',waterlogged='false')
        self.route_to('white cottage: main path across new covered porch',70,
                      (-4384,-4382,3806,3811),(-4383,3811),[(-4383,3806)])
        self.features['stove_aligned_chimneys']=2
        self.features['supported_cottage_porch']=1

        self.group='north industrial west facades: buttresses and continuous supported coping'
        for z0 in (3048,3075,3102,3129):
            for z in (z0+(3 if z0==3102 else 1),z0+22):
                # West facades are solid; no doors or loading lanes are covered.
                assert self.name((-4347,86,z))=='stone_bricks'
                self.block((-4348,85,z),'stone_bricks')
                for y in range(86,90):
                    assert self.name((-4348,y,z))=='air'
                    self.block((-4348,y,z),'stone_bricks')
                self.block((-4348,90,z),'stone_brick_slab',type='bottom',waterlogged='false')
        self.features['north_facade_buttresses']=8

        self.group='farm long barn: repaired window aprons and surviving masonry lintels'
        for x in (-3986,-3967):
            for z in (3632,3641,3648):
                for y in (73,76):
                    if self.name((x,y,z))=='bricks':self.block((x,y,z),'stone_bricks')
        self.features['farm_masonry_repairs']=1

    def validate(self):
        # Reuse the model-aware pedestrian validator without the Svalka tunnel test.
        from collections import deque
        from dress_nii_offices import intersects
        # Architecture is authored after furnishing: check every visible model part
        # again against final architecture, with the same conservative epsilon.
        for box,name,p in self.boxes:
            for q in itertools.product(*(range(math.floor(box[i]+1e-5),math.ceil(box[i+3]-1e-5)) for i in range(3))):
                if q[1]<p[1]:continue  # Model contact tolerance was checked at placement.
                n=get(self.current(q),'Name')
                assert n in AIR or n.startswith('zcraft_decorations:'),('final model/architecture',name,p,q,n)
        reports=[]
        for r in self.routes:
            y=r['y'];a,b,c,d=r['bounds']
            def clear(p):
                x,z=p
                if not self.full_support((x,y-1,z)):return False
                body=(x+.2,y,z+.2,x+.8,y+1.8,z+.8)
                if any(intersects(body,box) for box,_,_ in self.boxes):return False
                for yy in (y,y+1):
                    n=self.name((x,yy,z))
                    # Existing doors are checked as open here; user checks operation.
                    if n not in {'air','cave_air','void_air','oak_door','iron_door'}:return False
                return True
            assert clear(r['start']),('route start',r['label'],r['start'])
            seen={r['start']};todo=deque(seen)
            while todo:
                x,z=todo.popleft()
                for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                    q=x+dx,z+dz
                    if a<=q[0]<=b and c<=q[1]<=d and q not in seen and clear(q):seen.add(q);todo.append(q)
            if not set(r['targets'])<=seen:
                print('ROUTE_DIAGNOSTIC',r['label'],flush=True)
                for z in range(c,d+1):print(z,''.join('o' if (x,z) in seen else '.' if clear((x,z)) else '#' for x in range(a,b+1)),flush=True)
                raise AssertionError(('unreachable',r['label'],set(r['targets'])-seen))
            reports.append(dict(label=r['label'],reachable_cells=len(seen),standing_volume=[.6,1.8],targets=r['targets']))
        self.validation=dict(routes=reports,model_supports=self.support_cards,
                             existing_doors_assumed_open=True,game_tested=False)
        self.summary=dict(location='Cordon',features=dict(self.features),props=len(self.anchors),cells=len(self.edits))

def build(view):
    p=Cordon(view)
    try:
        p.village();p.barn();p.farm();p.factory();p.exteriors();p.validate()
        return p
    except BaseException:p.jar.close();raise










