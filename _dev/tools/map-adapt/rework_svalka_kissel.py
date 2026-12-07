"""Svalka forest Kissel hollow; dry run by default. Retains trees and slope.
Uses staged region transactions, exact block/BE journals and SHA256 rollback.
"""
from __future__ import annotations
import argparse,copy,gzip,hashlib,json,math,os,shutil,tempfile,time
from collections import Counter
from datetime import datetime,timezone
from pathlib import Path
from dress_agroprom import AIR,INSTANCE,WorldView,digest,stage_plan,state,verify_changed
from nbtlib import get,read_nbt,write_nbt
import smooth_terrain as terrain
WORLD=INSTANCE/'saves/projecty-world'
BACKUPS=Path(__file__).resolve().parents[2]/'backups'
NAME='svalka-kissel-hollow'
BOUNDS=(-3630,-3584,2045,2085)
POOLS=[(-3613,2059,6.5,5.2,2),(-3600,2065,6,5,2),(-3612,2072,5.5,4,1)]
SOIL={'minecraft:'+n for n in ('grass_block','dirt','coarse_dirt','stone','gravel')}
class KisselHollow:
 def __init__(self,view):
  self.view=view;self.edits={};self.bes={};self.features=Counter();self.tops={}
 def name(self,p):return get(self.edits.get(p,self.view.block(p)),'Name')
 def put(self,p,b,be=None):
  x,y,z=p
  assert BOUNDS[0]<=x<=BOUNDS[1] and BOUNDS[2]<=z<=BOUNDS[3] and 54<=y<=71,p
  old=get(self.view.block(p),'Name')
  assert old in SOIL|AIR or old=='framedblocks:framed_collapsible_block',(p,old)
  if b!=self.view.block(p) or be!=self.view.entities.get(p):
   self.edits[p]=b
   if be is not None:self.bes[p]=be
 def build(self):
  for x in range(BOUNDS[0],BOUNDS[1]+1):
   for z in range(BOUNDS[2],BOUNDS[3]+1):
    d=((x+3607)/22)**2+((z-2064)/19)**2
    if d>1:continue
    # Highest terrain surface, excluding the intact trees crossing the basin.
    for y in range(70,54,-1):
     p=(x,y,z);n=get(self.view.block(p),'Name')
     if n in SOIL or n=='framedblocks:framed_collapsible_block':
      self.tops[x,z]=y;break
  assert len(self.tops)>900,'Unexpected basin fingerprint'
  for (x,z),top in self.tops.items():
   d=((x+3607)/22)**2+((z-2064)/19)**2
   scores=[(((x-a)/rx)**2+((z-b)/rz)**2,depth) for a,b,rx,rz,depth in POOLS]
   q,depth=min(scores)
   wobble=.12*math.sin(x*.8+z*.35)
   cut=depth if q<.48+wobble else 1 if q<1+wobble else 0
   floor=top-cut
   # Preserve logs, leaves, unknown blocks and their supporting columns.
   if any(get(self.view.block((x,y,z)),'Name') not in SOIL|AIR|{'framedblocks:framed_collapsible_block'} for y in range(floor,top+2)):continue
   for y in range(floor+1,top+1):self.put((x,y,z),state('air'))
   wave=math.sin(x*.24+z*.17)+.5*math.cos(z*.43)
   mat=('moss_block' if q<.72+wobble else 'mud' if q<1.7 else
        'coarse_dirt' if d>.72 else 'mud' if wave>.2 else 'coarse_dirt')
   # Smooth perimeter retains its exact authored offsets, only camo changes.
   p=(x,floor,z)
   if get(self.view.block(p),'Name')=='framedblocks:framed_collapsible_block' and not cut:
    be=copy.deepcopy(self.view.entities[p]);camo=get(be,'camo');camo['state']=(10,state(mat))
    self.put(p,self.view.block(p),be)
   else:self.put(p,state(mat))
   self.features[mat]+=1
   if cut:self.features['lowered_columns']+=1
  # Three supported asymmetrical dead snags, avoiding existing canopy trunks.
  for tx,tz,h in [(-3624,2060,6),(-3590,2067,4),(-3607,2080,5)]:
   y=self.tops[tx,tz]+1
   cells={(tx,y+i,tz):state('spruce_wood',axis='y') for i in range(h)}
   cells[tx+1,y+h-2,tz]=state('spruce_wood',axis='x')
   cells[tx+2,y+h-2,tz]=state('spruce_wood',axis='x')
   if y+h-1>71 or not all(get(self.view.block(p),'Name') in AIR for p in cells):continue
   for p,b in cells.items():self.put(p,b)
   self.features['snags']+=1
  return self
 def repair_material(self):
  receipt=BACKUPS/'svalka-kissel-hollow-20261112T003500Z'
  journal=json.loads(gzip.decompress((receipt/'block-journal.json.gz').read_bytes()))
  for a in journal:
   if get(a['after'],'Name')!='minecraft:green_terracotta':continue
   p=tuple(a['pos'])
   assert json.dumps(self.view.block(p),sort_keys=True)==json.dumps(a['after'],sort_keys=True),('Later edit conflict',p)
   assert p not in self.view.entities,p
   self.edits[p]=state('moss_block')
  self.features['material_replacements']=len(self.edits)
  assert len(self.edits)==204
  return self
 def validate(self):
  if self.features['material_replacements']:
   assert all(get(b,'Name')=='minecraft:moss_block' for b in self.edits.values())
   return

  assert self.features['lowered_columns']>180,self.features
  assert self.features['moss_block']>100,self.features
  for p,b in self.edits.items():
   original=get(self.view.block(p),'Name')
   assert 'log' not in original and 'wood' not in original and 'leaves' not in original
   if p in self.bes:assert get(b,'Name').startswith('framedblocks:')
  print('FEATURES',dict(self.features),flush=True)
def world_hashes():
    return {str(p.relative_to(WORLD)): digest(p) for p in WORLD.rglob('*')
            if p.is_file() and p.name != 'session.lock'}


def run(apply=False, repair=False):
    import msvcrt
    BACKUPS.mkdir(parents=True, exist_ok=True)
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            if not repair and any(
                    json.loads(p.read_text(encoding='utf-8')).get('applied')
                    for p in BACKUPS.glob(NAME+'-*/report.json')):
                raise ValueError('Already applied: use the journal for a deliberate revision')
            plan = KisselHollow(WorldView(WORLD))
            plan = plan.repair_material() if repair else plan.build()
            plan.validate()
            journal = [dict(pos=p, before=plan.view.block(p), after=b,
                            before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                       for p, b in sorted(plan.edits.items())]
            geometry_chunks = {(x // 16, z // 16) for x, y, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry_chunks
                    for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry_chunks:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = plan.view.block(p)
                if p in plan.view.entities:
                    plan.bes[p] = plan.view.entities[p]
            for cx, cz in halo:
                path = Path(plan.view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(plan.view.regions[path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, 'NBT writer is not lossless'
            with tempfile.TemporaryDirectory(prefix='hollow-stage-', dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    path = stage / Path(raw).name
                    data = bytearray(path.read_bytes())
                    for cx, cz in changes:
                        if plan.view.originals[cx, cz][0] == raw:
                            i = terrain.chunk_index(cx, cz)
                            data[4096 + i * 4:4100 + i * 4] = int(time.time()).to_bytes(4, 'big')
                    path.write_bytes(data)
                summary = dict(world=str(WORLD), applied=False, game_tested=False,
                               mode='kissel-forest-hollow',
                               bounds=list(BOUNDS), pools=len(POOLS),
                               blocks=len(journal),
                               block_entities_added=0,
                               geometry_chunks=len(geometry_chunks),
                               lighting_halo_chunks=len(halo - geometry_chunks),
                               region_files=sorted(paths), features=dict(plan.features),
                               validation='All edited states and all unchanged blocks, block '
                                          'entities, metadata and untouched compressed chunk '
                                          'data verified; authored footing checked; lighting and '
                                          'heightmaps invalidated including neighbouring chunks.')
                if not apply:
                    print('DRY_RUN_VERIFIED', json.dumps(summary), flush=True)
                    return
                originals = world_hashes()
                backup = BACKUPS / (NAME + '-' +
                                    datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                for raw in paths:
                    path = Path(raw)
                    assert digest(path) == hashlib.sha256(plan.view.regions[path]).hexdigest()
                    shutil.copy2(path, backup / path.name)
                    assert digest(backup / path.name) == digest(path)
                summary.update(backup=str(backup),
                               original_sha256={raw: digest(Path(raw)) for raw in paths},
                               final_sha256={raw: digest(stage / Path(raw).name) for raw in paths})
                (backup / 'block-journal.json.gz').write_bytes(
                    gzip.compress(json.dumps(journal).encode()))
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                replaced = []
                try:
                    for raw in paths:
                        assert digest(Path(raw)) == summary['original_sha256'][raw]
                    for raw in sorted(paths):
                        path = Path(raw)
                        fd, name = tempfile.mkstemp(prefix='.hollow-',
                                                    suffix='.tmp', dir=path.parent)
                        try:
                            with os.fdopen(fd, 'wb') as stream:
                                stream.write((stage / path.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(name)) == summary['final_sha256'][raw]
                            os.replace(name, path)
                            replaced.append(path)
                        finally:
                            if Path(name).exists():
                                Path(name).unlink()
                    for raw in paths:
                        assert digest(Path(raw)) == summary['final_sha256'][raw]
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if plan.view.originals[key][0] != raw:
                                continue
                            root = read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1]
                            verify_changed(plan.view.roots[key], root, key, allowed,
                                           plan.edits, plan.bes)
                    final = world_hashes()
                    changed_names = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert originals.keys() == final.keys()
                    assert all(final[k] == v for k, v in originals.items()
                               if k not in changed_names)
                    summary.update(applied=True,
                                   unchanged_world_files_verified=len(final) - len(paths))
                    report.write_text(json.dumps(summary, indent=2), encoding='utf-8')
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / path.name, path)
                        assert digest(path) == summary['original_sha256'][str(path)]
                    raise
                print('APPLIED_AND_VERIFIED', json.dumps(summary), flush=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)



if __name__=='__main__':
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--apply',action='store_true');p.add_argument('--repair-material',action='store_true');args=p.parse_args();run(args.apply,args.repair_material)
