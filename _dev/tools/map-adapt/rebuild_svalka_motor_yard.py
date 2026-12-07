"""Rebuild Svalka's southern motor-repair yard in saves/projecty-world.

Dry-run by default. Sample, full build and selective revisions use fresh reads,
session.lock, staged/verified MCA files, SHA-256 backups and exact block journals.
The character template and gameplay zones are never edited.
"""
import argparse, copy, gzip, hashlib, itertools, json, math, shutil, tempfile, tomllib
from collections import Counter, deque
from datetime import datetime, timezone
from pathlib import Path
from dress_agroprom import WorldView, Plan, INSTANCE, BACKUPS, AIR, NATURAL, PLANTS, state, digest, stage_plan
from dress_nii_offices import OfficePlan, intersects
from smooth_terrain import framed_be
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD=INSTANCE/'saves/projecty-world'
BOUNDS=(-3920,-3831,68,89,2475,2545)
FACES={'down':0,'up':1,'north':2,'south':3,'west':4,'east':5}
MAIN=(-3918,-3896,2480,2529)
ANNEX=(-3895,-3866,2480,2493)
EAST=(-3857,-3833,2512,2537)

class MotorYard(Plan):
    model=OfficePlan.model
    visual_boxes=OfficePlan.visual_boxes
    def __init__(self,v):
        super().__init__(v);self.models={};self.boxes=[];self.routes=[];self.groups=[];self.features=[]
    def put(self,q,b,entity=None):
        x,y,z=q;a,c,d,e,f,g=BOUNDS
        assert a<=x<=c and d<=y<=e and f<=z<=g,('outside yard',q)
        old=self.view.block(q);be=self.view.entities.get(q)
        assert not be or get(be,'id').startswith(('framedblocks:','zcraft_decorations:','minecraft:sign')),('unexpected inventory',q,be)
        assert not be or not any(get(be,key) for key in ('Items','Inventory','ForgeCaps')),('preserve live inventory; use a selective revision',q)
        self.edits[q]=copy.deepcopy(b);self.bes.pop(q,None)
        if entity is not None:self.bes[q]=copy.deepcopy(entity)
    def b(self,x,y,z,name,**p):self.put((x,y,z),state(name,**p))
    def fill(self,box,name,**p):
        a,b,c,d,e,f=box
        for x,y,z in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):self.b(x,y,z,name,**p)
    def shape(self,q,material,face='up',depths=(3,3,3,3)):
        be=framed_be(*q,'minecraft:'+material)
        be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,FACES[face]),offsets=(3,sum((16-n)<<(5*i) for i,n in enumerate(depths))))
        self.put(q,state('framedblocks:framed_collapsible_block',face=face,solid='true',waterlogged='false',rot_split_line='false'),be)
    def post(self,x,y,z,axis='y',material='gray_terracotta'):
        self.put((x,y,z),state('framedblocks:framed_post',axis=axis,solid='true',waterlogged='false'),framed_be(x,y,z,'minecraft:'+material))
    def route(self,label,box):self.routes.append(dict(label=label,box=box))
    def clear_original(self):
        # Remove obsolete buildings/containers/patterned yard; retain the wooded slope.
        # Natural cells are only excavated in the surveyed building footprints.
        for x,z in itertools.product(range(-3920,-3830),range(2475,2546)):
            footprint=any(a<=x<=b and c<=z<=d for a,b,c,d in (MAIN,ANNEX,EAST))
            old_arch=any(a<=x<=b and c<=z<=d for a,b,c,d in ((-3907,-3877,2476,2495),(-3862,-3831,2510,2540),(-3895,-3857,2494,2545)))
            for y in range(73,89):
                q=x,y,z;n=get(self.view.block(q),'Name')
                natural=n in NATURAL|PLANTS or self.view.natural(q) or n.endswith(('_leaves','_log','_wood'))
                camo=get(get(get(self.view.entities.get(q,{}),'camo',{}),'state',{}),'Name',n)
                old_concrete=old_arch and camo in {'minecraft:stone','minecraft:cobblestone','minecraft:mossy_cobblestone','minecraft:stone_slab','minecraft:smooth_stone','minecraft:smooth_stone_slab'}
                if n not in AIR and (footprint or not natural or old_concrete):self.b(x,y,z,'air')
        # Every old proxy owned by a removed anchor must be removed, including marginal cells.
        for q,be in list(self.view.entities.items()):
            if get(be,'id')!='zcraft_decorations:collision_proxy':continue
            if q in self.edits:continue
            raw=get(be,'Origin');raw &= (1<<64)-1
            ox=raw>>38;ox=ox-(1<<26) if ox>=(1<<25) else ox
            oz=(raw>>12)&((1<<26)-1);oz=oz-(1<<26) if oz>=(1<<25) else oz
            oy=raw&4095;oy=oy-4096 if oy>=2048 else oy
            if (ox,oy,oz) in self.edits:self.b(*q,'air')
    def pad(self,box):
        a,b,c,d=box
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            for y in (70,71):
                if get(self.current((x,y,z)),'Name') in AIR|PLANTS:self.b(x,y,z,'stone')
            self.b(x,72,z,'stone')
    def shell(self,box,top,wall='bricks'):
        a,b,c,d=box;self.pad(box)
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            if x not in (a,b) and z not in (c,d):continue
            for y in range(73,top+1):
                n='stone' if y in (73,top) else wall
                # Decay is concentrated at the damp north wall; no checkerboard noise.
                if z==c and x<a+6 and y==74:n='cracked_stone_bricks'
                self.b(x,y,z,n)
    def opening(self,box):self.fill(box,'air')
    def window(self,x,y,z,axis='x',w=3,h=2):
        for i in range(w):
            xx,zz=(x+i,z) if axis=='x' else (x,z+i)
            self.b(xx,y-1,zz,'stone')
            for yy in range(y,y+h):
                self.b(xx,yy,zz,'glass_pane',north=str(axis=='z').lower(),south=str(axis=='z').lower(),east=str(axis=='x').lower(),west=str(axis=='x').lower(),waterlogged='false')
    def roof(self,box,eave,material='nether_bricks',broken=None):
        # A true 3/16 panel has a constant thin fascia, without metre-deep wedge ends.
        a,b,c,d=box
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            if not broken or not broken(x,z):self.shape((x,eave,z),material,depths=(3,)*4)
    def monitor(self,box,y):
        a,b,c,d=box
        self.fill((a+1,b-1,y,y,c+1,d-1),'air')
        for x,z in itertools.product(range(a,b+1),range(c,d+1)):
            edge=x in (a,b) or z in (c,d)
            if edge:
                self.b(x,y,z,'stone')
                self.b(x,y+1,z,'glass_pane',north=str(x in (a,b)).lower(),south=str(x in (a,b)).lower(),east=str(z in (c,d)).lower(),west=str(z in (c,d)).lower(),waterlogged='false')
            self.shape((x,y+2,z),'nether_bricks')
        for x,z in ((a,c),(a,d),(b,c),(b,d)):
            self.b(x,y+1,z,'gray_terracotta')
    def prop(self,name,q,facing='south',role='work and storage'):
        boxes=self.visual_boxes(name,q,facing)
        for box in boxes:
            for cell in itertools.product(*(range(math.floor(box[i]+.045),math.ceil(box[i+3]-.045)) for i in range(3))):
                assert get(self.current(cell),'Name') in AIR,('visual obstruction',name,q,cell,get(self.current(cell),'Name'))
            for other,n,p in self.boxes:assert not intersects(box,other),('props overlap',name,q,n,p)
        bottom=min(b[1] for b in boxes)
        assert abs(bottom-q[1])<.04,('floor contact',name,bottom,q)
        assert get(self.current((q[0],q[1]-1,q[2])),'Name') not in AIR,('unsupported',name,q)
        Plan.decor(self,name,q,facing)
        self.boxes.extend((box,name,q) for box in boxes)
        self.groups.append(dict(id=name,pos=q,facing=facing,role=role,visual_boxes=boxes))
    def sample(self):
        # One six-metre structural bay with human-size door, glazing and thin roof.
        box=(-3918,-3906,2522,2529)
        self.fill((-3919,-3905,73,87,2521,2530),'air');self.shell(box,79)
        self.opening((-3914,-3912,73,75,2529,2529))
        self.window(-3910,75,2529,w=3)
        for y in range(73,80):self.post(-3906,y,2522)
        self.roof((-3919,-3905,2521,2530),80)
        self.monitor((-3914,-3910,2523,2526),80)
        self.prop('wu_zi_xiang_3',(-3915,73,2524),'south','mobile tool chest beside service bay')
        self.prop('sfz_laji',(-3909,73,2526),'north','packaging by work wall')
        return self.finish()
    def build(self):
        self.clear_original()
        # An L-shaped brick motor shop and lower service annex replace the three old boxes.
        self.shell(MAIN,80)
        self.roof((-3919,-3895,2479,2530),81,broken=lambda x,z:-3916<=x<=-3909 and 2484<=z<=2490)
        self.monitor((-3910,-3904,2495,2522),81)
        for z in (2494,2506,2523):
            for x in range(-3917,-3896):self.shape((x,80,z),'stone',face='down',depths=(8,)*4)
        # Two drive-through repair bays, visibly different from a sealed facade.
        for z0 in (2496,2513):
            for x in (-3918,-3896):self.opening((x,x,73,77,z0,z0+5))
            self.route('drive-through repair bay',( -3919,-3894,73,76,z0+1,z0+4))
            for z in (z0-1,z0+6):
                for y in range(73,81):self.b(-3896,y,z,'stone')
        for x in (-3918,-3896):
            for z in (2483,2505,2523):self.window(x,77,z,axis='z',w=3)
        self.opening((-3911,-3909,73,75,2529,2529))
        for x in (-3916,-3906,-3900):self.window(x,77,2529,w=3,h=2)
        self.route('south workshop entrance',(-3911,-3909,73,75,2527,2533))
        # Mezzanine above the old dispatch room, open to the nave; separate normal stairs.
        self.fill((-3917,-3897,77,77,2481,2489),'stone')
        self.fill((-3917,-3897,73,76,2490,2490),'bricks')
        self.opening((-3907,-3905,73,75,2490,2490))
        for i in range(5):
            z=2496-i
            for x in range(-3916,-3913):
                self.b(x,73+i,z,'stone_brick_stairs',facing='north',half='bottom',shape='straight',waterlogged='false')
                for y in range(73,73+i):self.b(x,y,z,'stone')
        self.fill((-3916,-3914,77,77,2490,2491),'stone')
        for x in range(-3917,-3896):
            if -3916<=x<=-3914:continue
            self.b(x,78,2489,'iron_bars',north='false',south='false',east='true',west='true',waterlogged='false')
        # A narrow descent leads below the repair bay into a properly walled inspection pit.
        self.fill((-3908,-3905,69,72,2514,2522),'stone')
        self.fill((-3907,-3906,70,72,2515,2521),'air')
        self.fill((-3907,-3906,70,72,2512,2514),'air')
        for i in range(3):
            for x in (-3907,-3906):self.b(x,72-i,2512+i,'stone_brick_stairs',facing='north',half='bottom',shape='straight',waterlogged='false')
        # The pit's southern exit has an independent ladder, with masonry behind it.
        for y in range(70,74):self.b(-3906,y,2521,'ladder',facing='north',waterlogged='false')
        self.features.append('two through bays, inspection pit with stair/ladder, mezzanine stair')
        self.shell(ANNEX,77,wall='light_gray_terracotta')
        self.fill((-3895,-3866,78,78,2480,2493),'stone')
        # Annex roof parapets and local failure; sheltered records/parts at lower level.
        self.fill((-3895,-3866,79,79,2480,2480),'stone_brick_slab',type='bottom',waterlogged='false')
        self.fill((-3895,-3866,79,79,2493,2493),'stone_brick_slab',type='bottom',waterlogged='false')
        self.opening((-3895,-3895,73,75,2485,2487))
        self.opening((-3896,-3896,73,75,2485,2487))
        self.opening((-3875,-3873,73,75,2493,2493))
        self.opening((-3866,-3866,73,75,2485,2487))
        for x in (-3890,-3883,-3873):self.window(x,75,2480,w=3)
        for x in (-3891,-3883):self.window(x,75,2493,w=3)
        self.fill((-3880,-3880,73,77,2481,2492),'light_gray_terracotta')
        self.opening((-3880,-3880,73,75,2485,2487))
        self.route('annex passage',(-3897,-3864,73,75,2485,2487))
        # Separate stripped-down dismantling canopy: asymmetric roof loss and steel frame.
        self.pad(EAST)
        self.fill((-3833,-3833,73,77,2512,2537),'bricks')
        self.fill((-3857,-3833,73,77,2512,2512),'light_gray_terracotta')
        self.opening((-3848,-3844,73,76,2512,2512))
        self.fill((-3857,-3833,73,75,2537,2537),'bricks')
        self.opening((-3852,-3849,73,75,2537,2537))
        self.roof((-3858,-3832,2511,2538),79,'cyan_terracotta',broken=lambda x,z:(z>=2524 and x<=-3844) or (2520<=z<=2523 and x<=-3850))
        for z in (2513,2521,2529,2536):
            for x in (-3856,-3845,-3834):
                for y in range(73,79):self.post(x,y,z)
            for x in range(-3856,-3833):
                self.b(x,78,z,'iron_bars',north='false',south='false',east=str(x<-3834).lower(),west=str(x>-3856).lower(),waterlogged='false')
        self.route('canopy north entrance',(-3848,-3846,73,76,2509,2517))
        self.route('canopy open west side',(-3860,-3858,73,75,2515,2535))
        # Broken concrete is broad worn surfaces and narrow cracks, no checkerboard lawn.
        for x,z in itertools.product(range(-3918,-3857),range(2494,2543)):
            if MAIN[0]<=x<=MAIN[1] and z<=MAIN[3]:continue
            if get(self.current((x,73,z)),'Name') not in AIR:continue
            edge=x>=-3860 or z>=2540
            crack=(x==-3885 and 2497<=z<=2509) or (z==2527 and -3883<=x<=-3870) or (z==2503 and -3877<=x<=-3870)
            self.b(x,72,z,'gravel' if crack else 'coarse_dirt' if edge else 'stone')
        # Low retaining wall/rail replaces the former tall pipe loops and supports views through.
        for x in range(-3895,-3859):
            if -3894<=x<=-3887:continue
            self.b(x,73,2541,'stone_brick_slab',type='bottom',waterlogged='false')
        # A short screen creates a later camp hidden from the main gate, not a maze.
        self.fill((-3886,-3886,73,75,2511,2520),'bricks')
        self.opening((-3886,-3886,73,75,2517,2519))
        for y in range(73,77):self.post(-3886,y,2511)
        for x,z in itertools.product(range(-3892,-3885),range(2510,2516)):self.shape((x,77,z),'nether_bricks')
        self.route('main yard aisle',(-3883,-3878,73,75,2494,2537))
        self.route('gate cross aisle',(-3893,-3878,73,75,2535,2537))
        self.route('main gate joins existing road',(-3893,-3889,73,75,2538,2544))
        self.dress()
        return self.finish()
    def dress(self):
        # Tool operations have their working side facing a clear approach.
        for n,q,f,r in [
            ('gong_zuo_tai_2',(-3914,73,2506),'east','engine work bench, west wall'),
            ('wu_zi_xiang_3',(-3915,73,2503),'east','mobile tools serving work bench'),
            ('sfz_lantugongjutai',(-3899,73,2525),'west','vise bench in rear service corner'),
            ('sfz_gongjuxiang',(-3899,73,2522),'west','portable tools beside inspection pit'),
            ('sfz_peijianxiang',(-3914,73,2525),'south','issued parts on dry workshop floor'),
            ('sfz_duidiepeijianxiang',(-3914,73,2483),'east','sealed spares behind dispatch'),
            ('huo_jia_3',(-3902,73,2482),'south','shelved technical stock, northern store'),
            ('tie_jia_1',(-3899,73,2482),'south','picked-over adjacent empty shelving'),
            ('sfz_wenjiangui',(-3899,78,2482),'south','records cabinet on mezzanine'),
            ('tie_jia_1',(-3915,78,2481),'south','empty mezzanine technical shelf against north wall'),
            ('huo_jia_3',(-3908,78,2481),'south','retained boxed parts on mezzanine shelf'),
            ('sfz_peijianxiang',(-3909,78,2486),'south','opened issue batch near dispatch desk'),
            ('wu_zi_xiang_11',(-3914,73,2487),'south','long vehicle components in northern dry store'),
            ('sfz_zhuozi_5',(-3904,78,2483),'south','mezzanine dispatch desk'),
            ('sfz_dengzi',(-3904,78,2485),'north','dispatch seat faces desk'),
            ('sfz_gongjuxiang',(-3912,78,2482),'south','later stash below roof opening'),
            ('wu_zi_xiang_11',(-3890,73,2482),'south','long components in dry annex'),
            ('sfz_duidiepeijianxiang',(-3885,73,2482),'south','second parts batch in annex'),
            ('sfz_zhixiang',(-3884,73,2491),'north','opened packing process in dry store'),
            ('gong_zuo_tai_3',(-3870,73,2482),'south','electrical parts counter, annex end'),
            ('wu_zi_xiang_3',(-3868,73,2491),'north','counter tools'),
            ('sfz_fadianji',(-3835,73,2516),'west','isolated generator beside outer wall'),
            ('sfz_gangguandui',(-3836,73,2522),'west','cut pipe awaiting separation under remaining roof'),
            ('sfz_duidiepeijianxiang',(-3836,73,2526),'west','recovered working parts separated from scrap'),
            ('sfz_gangguandui',(-3836,73,2530),'west','second sorted pipe batch beside receiving'),
            ('sfz_peijianxiang',(-3841,73,2515),'south','recovered component case under surviving canopy'),
            ('di_niu_1',(-3840,73,2533),'north','abandoned unloading by southern canopy door'),
            ('sfz_gongjuxiang',(-3854,73,2533),'south','salvagers tools on open canopy edge'),
            ('sfz_zhuozi_5',(-3891,73,2512),'east','later sheltered camp table'),
            ('sfz_dengzi',(-3889,73,2512),'west','camp seat faces table'),
            ('sfz_zhixiang',(-3891,73,2515),'south','dry personal supplies by shelter'),
        ]:self.prop(n,q,f,r)
        # Localised floor traces: dust/packing at shelves, brick fall by the breach,
        # small rubbish around the later camp; quiet driveways remain clear.
        for n,q,f,r in [
            ('sfz_laji_3',(-3912,73,2508),'east','repair offcuts by workbench'),
            ('sfz_laji',(-3913,73,2501),'north','discarded tool packaging'),
            ('sfz_laji_4',(-3900,73,2527),'west','vise work scraps'),
            ('sfz_laji',(-3907,70,2519),'north','debris accumulated in inspection pit'),
            ('sfz_dishangsanluodezhuantou',(-3911,78,2486),'south','roof/wall damage on mezzanine'),
            ('sfz_sanluodebaozhi',(-3907,78,2486),'east','abandoned dispatch paperwork'),
            ('sfz_laji_3',(-3888,73,2483),'east','unpacking by long component crate'),
            ('sfz_laji_4',(-3882,73,2491),'west','empty packing by annex shelf'),
            ('sfz_laji',(-3871,73,2490),'north','counter discards'),
            ('sfz_laji_3',(-3837,73,2519),'west','generator maintenance waste'),
            ('sfz_dishangsanluodezhuantou',(-3842,73,2535),'north','fallen masonry below stripped canopy'),
            ('sfz_laji_4',(-3854,73,2527),'east','scrap sorting trail'),
            ('sfz_laji',(-3888,73,2514),'west','camp packaging beside shelter'),
            ('sfz_shuipinglaji',(-3887,73,2516),'north','single bottle away from main route'),
            ('sfz_laji_3',(-3862,73,2532),'south','outer dismantling apron'),
        ]:self.prop(n,q,f,r)
    def finish(self):
        # Filter identical cells only after constructing the complete final plan.
        self.edits={q:b for q,b in self.edits.items() if b!=self.view.block(q) or self.bes.get(q)!=self.view.entities.get(q)}
        self.bes={q:b for q,b in self.bes.items() if q in self.edits}
        for r in self.routes:
            a,b,c,d,e,f=r['box']
            for q in itertools.product(range(a,b+1),range(c,d+1),range(e,f+1)):
                assert get(self.current(q),'Name') in AIR,('blocked route',r['label'],q,get(self.current(q),'Name'))
        if self.routes:self.validate_access()
        return self
    def validate_access(self):
        def stand(q):
            x,y,z=q
            if not(-3919<=x<=-3832 and 2476<=z<=2544 and 70<=y<=79):return False
            if any(get(self.current((x,yy,z)),'Name') not in AIR for yy in (y,y+1)):return False
            if get(self.current((x,y-1,z)),'Name') in AIR:return False
            body=(x+.2,y,z+.2,x+.8,y+1.8,z+.8)
            return not any(intersects(body,b) for b,_,_ in self.boxes)
        start=(-3891,73,2543);seen={start};todo=deque([start]);assert stand(start),('entrance',start)
        while todo:
            x,y,z=todo.popleft()
            for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
                for dy in (0,1,-1):
                    q=(x+dx,y+dy,z+dz)
                    if q in seen or not stand(q):continue
                    if dy==1 and get(self.current((x,y+2,z)),'Name') not in AIR:continue
                    seen.add(q);todo.append(q)
        targets={'workshop front':(-3909,73,2526),'first service bay':(-3907,73,2498),
                 'mezzanine':(-3912,78,2487),'inspection pit':(-3907,70,2517),
                 'dry annex':(-3885,73,2487),'annex counter':(-3869,73,2487),
                 'dismantling canopy':(-3840,73,2529),'later camp':(-3890,73,2516)}
        for label,q in targets.items():assert q in seen,('unreachable',label,q)
        loot_names={'sfz_gongjuxiang','sfz_peijianxiang','sfz_duidiepeijianxiang','wu_zi_xiang_3','wu_zi_xiang_11','sfz_zhixiang'}
        config=tomllib.loads((INSTANCE/'config/examplemod-common.toml').read_text(encoding='utf-8-sig'))
        allowed={n.split(':')[-1] for n in config['decorCrateBlocks']}
        assert loot_names <= allowed,('loot containers absent from active configuration',loot_names-allowed)
        for a in self.groups:
            if a['id'] not in loot_names:continue
            x,y,z=a['pos']
            assert any((xx,yy,zz) in seen for xx in range(x-2,x+3) for yy in range(y,y+2) for zz in range(z-2,z+3)),('container approach',a['id'],a['pos'])
        self.validation=dict(envelope=[.6,1.8],reachable_stand_cells=len(seen),targets=targets,
                             containers=sum(a['id'] in loot_names for a in self.groups),
                             note='Conservative static traversal, not an in-game physics check')

def run(phase='build',apply=False):
    with locked(WORLD):
        v=WorldView(WORLD);p=getattr(MotorYard(v),'build' if phase=='refine' else phase)()
        assert p.edits,'nothing to change'
        for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root,'NBT round trip'
        BACKUPS.mkdir(exist_ok=True,parents=True)
        with tempfile.TemporaryDirectory(prefix='motor-yard-stage-',dir=BACKUPS) as folder:
            stage=Path(folder);paths,chunks=stage_plan(p,stage,compact_palette=True);halo=add_light_halo(p,stage,paths,chunks)
            summary=dict(world=str(WORLD),phase=phase,bounds=BOUNDS,cells=len(p.edits),geometry_chunks=len(chunks),light_only_chunks=len(halo),props=p.groups,routes=p.routes,features=p.features,validation=getattr(p,'validation',{}),applied=False,game_tested=False,template_updated=False)
            brief={k:v for k,v in summary.items() if k!='props'}
            print('DRY_RUN_VERIFIED',json.dumps(brief),flush=True)
            if not apply:return summary
            before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
            backup=BACKUPS/('svalka-motor-yard-'+phase+'-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup/'region').mkdir(parents=True)
            original={raw:hashlib.sha256(v.regions[Path(raw)]).hexdigest() for raw in paths}
            final={raw:digest(stage/Path(raw).name) for raw in paths}
            for raw in paths:
                assert digest(Path(raw))==original[raw],('source changed',raw)
                shutil.copy2(raw,backup/'region'/Path(raw).name)
                assert digest(backup/'region'/Path(raw).name)==original[raw]
            journal=[dict(pos=q,before=v.block(q),after=b,before_entity=v.entities.get(q),after_entity=p.bes.get(q)) for q,b in sorted(p.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            from verify_svalka_yards import capture
            (backup/'bluemap-before.json').write_text(json.dumps(capture(journal),indent=2),encoding='utf8')
            summary.update(backup=str(backup),original_sha256=original,final_sha256=final,props_by_id=dict(Counter(a['id'] for a in p.groups)))
            report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf8');replaced=[]
            try:
                assert manifest(WORLD)==before
                for raw in sorted(paths):atomic_copy(stage/Path(raw).name,Path(raw));replaced.append(raw)
                live=WorldView(WORLD)
                for q,b in p.edits.items():assert live.block(q)==b and live.entities.get(q)==p.bes.get(q),('reread mismatch',q)
                expected=dict(before);expected.update({Path(raw).relative_to(WORLD).as_posix():sha for raw,sha in final.items()})
                assert manifest(WORLD)==expected,'unplanned world file changed'
                assert manifest(INSTANCE/'projecty/projecty-world')==template,'template changed'
                summary.update(applied=True,template_unchanged=True);report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before,'rollback mismatch'
                raise
            print('APPLIED_AND_VERIFIED',str(backup),flush=True)

if __name__=='__main__':
    a=argparse.ArgumentParser(description=__doc__);a.add_argument('--phase',choices=['sample','build','refine'],default='build');a.add_argument('--apply',action='store_true');o=a.parse_args();run(o.phase,o.apply)
