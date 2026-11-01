"""Rework the Svalka watch post in projecty-world; dry-run by default."""
import math,itertools,json
from fortify_military_warehouse import WarehousePlan
from dress_agroprom import WorldView,INSTANCE,AIR,state,DIRECTION,HORIZONTAL,unpacked_position,packed_position
from dress_nii_offices import intersects
from nbtlib import get
class P(WarehousePlan):
 def put(self,p,b,entity=None):
  if p in self.edits or get(self.view.block(p),'Name') not in AIR: raise ValueError(('occupied',p,get(self.view.block(p),'Name')))
  self.edits[p]=b
  if entity:self.bes[p]=entity
 def decor(self,name,pos,facing='north'):
  boxes=self.visual_boxes(name,pos,facing); bottom=min(b[1] for b in boxes)
  if not pos[1]-.065<=bottom<=pos[1]+.065: raise ValueError(('bottom',bottom))
  for b in boxes:
   for q in itertools.product(*(range(math.floor(b[i]+1e-5),math.ceil(b[i+3]-1e-5)) for i in range(3))):
    n=get(self.current(q),'Name')
    if q[1]<pos[1]:
     if n in AIR or n.startswith('framedblocks:'): raise ValueError(('unsupported',q,n))
    elif n not in AIR:raise ValueError(('visual',q,n))
   for old,_,_ in self.boxes:
    if intersects(b,old):raise ValueError('overlap')
  shape=self.shapes[f'{name}|{HORIZONTAL[facing]}|FULL']; cells={unpacked_position(k) for k in shape['shapes']}|{(0,0,0)}
  positions=[]
  for dx,dy,dz in sorted(cells):
   q=(pos[0]+dx,pos[1]+dy,pos[2]+dz)
   if q[1]<pos[1]:continue
   if get(self.current(q),'Name') not in AIR:raise ValueError(('collision',q,get(self.current(q),'Name')))
   positions.append(q)
  for q in positions:
   if q==pos:self.put(q,state('zcraft_decorations:'+name,facing=facing))
   else:self.put(q,state('zcraft_decorations:collision_proxy'),{'id':(8,'zcraft_decorations:collision_proxy'),'x':(3,q[0]),'y':(3,q[1]),'z':(3,q[2]),'Origin':(4,packed_position(pos)),'BlockName':(8,name),'Facing':(1,DIRECTION[facing])})
  self.anchors.append(dict(id=name,pos=pos,facing=facing,collision_cells=positions));self.boxes.extend((b,name,pos) for b in boxes)


import argparse,copy,gzip,hashlib,os,shutil,tempfile
from collections import deque
from datetime import datetime, timezone
from pathlib import Path
from dress_agroprom import stage_plan,digest
from fortify_military_warehouse import refresh_chunk_timestamps
from nbtlib import read_nbt,write_nbt
import smooth_terrain as terrain
from rework_nii_complex import hashes
WORLD=INSTANCE/'saves/projecty-world'
BACKUPS=Path(__file__).resolve().parents[2]/'backups'
PREFIX='svalka-watch-post-'

class Post(P):
 def put(self,p,b,entity=None):
  x,y,z=p
  assert -4501<=x<=-4475 and 69<=y<=80 and 2439<=z<=2463,('bounds',p)
  super().put(p,b,entity)
 def build(self):
  # Open a two-block-high passage through the original internal divider.
  p=(-4487,69,2448); old=self.view.block(p)
  assert get(old,'Name')=='minecraft:chiseled_quartz_block' and p not in self.view.entities
  self.edits[p]=state('air')
  assert get(self.view.block((-4487,70,2448)),'Name') in AIR
  for y in (69,70):
   p=(-4487,y,2451); assert get(self.view.block(p),'Name')=='minecraft:white_wool' and p not in self.view.entities; self.edits[p]=state('air')
  ladder=self.view.block((-4486,75,2442)); assert get(ladder,'Name')=='minecraft:ladder'
  self.put((-4486,76,2442),copy.deepcopy(ladder))
  # Raised shelter above the existing stone tower: four posts on the rim,
  # slim rails and a light roof, with the ladder approach left open.
  for x in (-4488,-4484):
   for z in (2443,2447):
    assert get(self.view.block((x,77,z)),'Name')=='minecraft:stone'
    for y in (78,79):self.put((x,y,z),state('spruce_fence',north='false',south='false',east='false',west='false',waterlogged='false'))
  for x in range(-4489,-4482):
   for z in range(2442,2449):self.put((x,80,z),state('spruce_slab',type='bottom',waterlogged='false'))
  for x,z in [(-4487,2447),(-4486,2447),(-4485,2447),(-4488,2444),(-4488,2445),(-4488,2446),(-4484,2444),(-4484,2445),(-4484,2446)]:
   self.put((x,78,z),state('iron_bars',north=str(x in (-4488,-4484)).lower(),south=str(x in (-4488,-4484)).lower(),east=str(z==2447).lower(),west=str(z==2447).lower(),waterlogged='false'))
  # Sheltered supplies and field litter: the central walking lanes are reserved.
  for name,pos,facing in [
   ('sfz_gongjuxiang',(-4483,69,2445),'south'),
   ('sfz_zhixiang',(-4484,69,2446),'south'),
   ('sfz_sanluodebaozhi',(-4488,69,2446),'south'),
   ('sfz_cangkuxiangzi',(-4485,69,2459),'south'),
   ('sfz_zhixiangdui',(-4481,69,2459),'south'),
   ('sfz_laji_4',(-4486,69,2457),'south'),
   ('sfz_laji_5',(-4478,69,2462),'south'),
   ('sfz_shuipinglaji',(-4497,69,2459),'south')]:self.decor(name,pos,facing)
 def validate(self):
  # Axis-aligned 0.8 x 1.9 standing volume; conservative block checks.
  # For decor use actual model boxes and exact cached collision proxy shapes.
  def clear(x,z):
   floor=get(self.current((x,68,z)),'Name')
   if floor in AIR or floor.startswith('framedblocks:'):return False
   body=(x+.1,69,z+.1,x+.9,70.9,z+.9)
   for y in (69,70):
    n=get(self.current((x,y,z)),'Name')
    if n not in AIR:return False
   return not any(intersects(body,b) for b,_,_ in self.boxes)
  start=(-4487,2442); targets={(-4487,2447),(-4487,2449),(-4488,2452),(-4483,2457),(-4482,2457),(-4483,2446),(-4484,2447)}
  assert clear(*start),('start',start)
  seen={start};q=deque([start])
  while q:
   x,z=q.popleft()
   for dx,dz in ((1,0),(-1,0),(0,1),(0,-1)):
    a=(x+dx,z+dz)
    if -4500<=a[0]<=-4476 and 2440<=a[1]<=2463 and a not in seen and clear(*a):seen.add(a);q.append(a)
  assert targets<=seen,('unreachable',targets-seen)
  self.route_count=len(seen)

def run(apply=False):
 import msvcrt
 BACKUPS.mkdir(exist_ok=True,parents=True)
 with (WORLD/'session.lock').open('r+b') as lock:
  msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
  try:
   if any(json.loads(p.read_text(encoding='utf8')).get('applied') for p in BACKUPS.glob(PREFIX+'*/report.json')):raise RuntimeError('Already applied')
   plan=Post(WorldView(WORLD))
   try:
    plan.build();plan.validate()
    journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
    geo={(x//16,z//16) for x,y,z in plan.edits};halo={(x+dx,z+dz) for x,z in geo for dx in (-1,0,1) for dz in (-1,0,1)}
    for cx,cz in halo-geo:
     p=(cx*16,0,cz*16);plan.edits[p]=plan.view.block(p)
     if p in plan.view.entities:plan.bes[p]=plan.view.entities[p]
    for cx,cz in halo:
     plan.view.root(cx*16,cz*16); path=Path(plan.view.originals[cx,cz][0]);raw=terrain.read_chunk_from_region(plan.view.regions[path],cx,cz)[0]
     assert write_nbt(*read_nbt(raw))==raw,('NBT roundtrip',cx,cz)
    with tempfile.TemporaryDirectory(prefix='post-stage-',dir=BACKUPS) as tmp:
     stage=Path(tmp);paths,changes=stage_plan(plan,stage)
     for raw in paths:refresh_chunk_timestamps(stage/Path(raw).name,[c for c in changes if plan.view.originals[c][0]==raw])
     summary=dict(world=str(WORLD),applied=False,game_tested=False,cells=len(journal),decor=plan.anchors,geometry_chunks=len(geo),halo_chunks=len(halo-geo),regions=sorted(paths),route_cells=plan.route_count)
     if not apply:print('DRY_RUN_VERIFIED',json.dumps(summary,ensure_ascii=False));return
     before=hashes(WORLD);template=hashes(INSTANCE/'projecty/projecty-world')
     backup=BACKUPS/(PREFIX+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir()
     targets={Path(raw):(stage/Path(raw).name).read_bytes() for raw in paths};originals={p:plan.view.regions[p] for p in targets}
     for p,data in originals.items():
      assert p.read_bytes()==data,('World changed',p);(backup/p.name).write_bytes(data);assert digest(backup/p.name)==hashlib.sha256(data).hexdigest()
     summary.update(backup=str(backup),original_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in originals.items()},final_sha256={str(p):hashlib.sha256(b).hexdigest() for p,b in targets.items()})
     (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
     report=backup/'report.json';report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8');replaced=[]
     try:
      for p in targets:assert p.read_bytes()==originals[p]
      for p,data in targets.items():
       fd,name=tempfile.mkstemp(prefix='.post-',suffix='.tmp',dir=p.parent)
       try:
        with os.fdopen(fd,'wb') as f:f.write(data);f.flush();os.fsync(f.fileno())
        assert Path(name).read_bytes()==data;os.replace(name,p);replaced.append(p)
       finally:
        if Path(name).exists():Path(name).unlink()
      actual=WorldView(WORLD)
      for p,b in plan.edits.items():assert actual.block(p)==b and actual.entities.get(p)==plan.bes.get(p),('saved',p)
      after=hashes(WORLD);changed={str(p.relative_to(WORLD)) for p in targets}
      assert before.keys()==after.keys() and all(after[k]==v for k,v in before.items() if k not in changed)
      assert all(digest(p)==summary['final_sha256'][str(p)] for p in targets)
      assert hashes(INSTANCE/'projecty/projecty-world')==template
      summary.update(applied=True,unchanged_world_files_verified=len(after)-len(changed),template_unchanged=True)
      report.write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf8')
     except BaseException:
      for p in reversed(replaced):shutil.copyfile(backup/p.name,p);assert digest(p)==summary['original_sha256'][str(p)]
      raise
     print('APPLIED_AND_VERIFIED',json.dumps(summary,ensure_ascii=False))
   finally:plan.jar.close()
  finally:
   lock.seek(0);msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)
if __name__=='__main__':
 parser=argparse.ArgumentParser();parser.add_argument('--apply',action='store_true');run(parser.parse_args().apply)



