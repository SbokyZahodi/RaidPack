"""Cordon raid zones, native saved stores and population; no terrain edits.

Dry-run default, --apply holds the target world lock, backs up each file,
publishes atomically per file, verifies unrelated data, and rolls back on error.
"""
import argparse
import copy
import gzip
import hashlib
import itertools
import json
import os
from datetime import datetime, timezone
from pathlib import Path
from dress_agroprom import INSTANCE, WorldView, AIR, inside
from nbtlib import get, get_list, read_nbt, write_nbt
from svalka_smooth_transaction import locked, manifest

ROOT=Path(__file__).resolve().parents[3]
WORLD=INSTANCE/'saves/projecty-world'
# User's red contour, registered using the village and industrial yard landmarks.
# 2 blocks per screenshot pixel; village anchor (795,683) = (-4385,3828).
PIXELS=[(762,292),(783,266),(826,250),(878,250),(924,265),(954,297),(970,332),
        (945,375),(975,347),(1018,334),(1067,333),(1101,345),(1123,373),(1145,419),
        (1167,450),(1178,478),(1171,515),(1157,548),(1137,586),(1114,617),
        (1074,634),(1040,647),(1013,659),(1003,676),(1014,695),(1013,704),
        (976,703),(943,724),(922,761),(903,809),(888,852),(838,857),(775,852),
        (768,815),(770,774),(757,728),(751,686),(752,642),(761,602),(761,565),
        (754,548),(761,534),(773,515),(770,474),(763,435),(764,395)]
POINTS=[dict(x=2*x-5975,y=-64,z=2*z+2462) for x,z in PIXELS]
ENTRIES=[('west','Западный подход',-4400,3450),('east','Восточный подход',-3715,3380),
         ('south','Южная дорога',-4335,3970)]
EXITS=[('north','Северная дорога',-4285,2995),('south','Южный кордон',-4335,4120)]
POIS=[('village','Деревня новичков',-4385,3820),('mill','Мельница',-4150,3500),
      ('farm','Старая ферма',-3995,3660),('factory','Северный двор',-4300,3100),
      ('crossroads','Развилка',-4220,3470)]

def objects(view):
    result=[dict(kind='region',id='cordon_boundary',type='raid',label='Рейд: Кордон',
        dimensionId='minecraft:overworld',shape='polygon',points=POINTS,
        min=dict(x=min(p['x'] for p in POINTS),y=-64,z=min(p['z'] for p in POINTS)),
        max=dict(x=max(p['x'] for p in POINTS),y=320,z=max(p['z'] for p in POINTS)),chunks=[])]
    def ground(x,z,pad=False):
        y,n=view.surface(x,z)
        assert n in {'minecraft:grass_block','minecraft:dirt','minecraft:stone','minecraft:gravel','minecraft:cobblestone'},('ground',x,z,n)
        for dx,dz in itertools.product(range(-1,2) if pad else [0],repeat=2):
            yy,nn=view.surface(x+dx,z+dz)
            assert abs(yy-y)<=1 and nn in {'minecraft:grass_block','minecraft:dirt','minecraft:stone','minecraft:gravel','minecraft:cobblestone'}
            for dy in (1,2):assert get(view.block((x+dx,yy+dy,z+dz)),'Name') in AIR,('headroom',x+dx,z+dz)
        return y+1
    for direction,label,x,z in ENTRIES:
        assert inside(x,z,POINTS)
        y=ground(x,z,True);p=dict(x=x,y=y,z=z)
        result.append(dict(kind='point',id='cordon_spawn_'+direction,type='spawn',label='Кордон — '+label,
                           dimensionId='minecraft:overworld',position=p,radius=0))
        result.append(dict(kind='marker',id='cordon_spawn_'+direction+'_marker',type='spawn',label='Кордон — '+label,
                           dimensionId='minecraft:overworld',position=p))
    for direction,label,x,z in EXITS:
        y=ground(x,z,True)
        for dx,dz in itertools.product((-8,8),repeat=2):assert inside(x+dx,z+dz,POINTS),('exit outside',direction)
        result.append(dict(kind='region',id='cordon_exfil_'+direction,type='extraction',label='Кордон — '+label,
            dimensionId='minecraft:overworld',shape='box',min=dict(x=x-8,y=y-8,z=z-8),max=dict(x=x+8,y=y+12,z=z+8),chunks=[]))
        result.append(dict(kind='marker',id='cordon_exfil_'+direction+'_marker',type='extraction',label='Кордон — '+label,
            dimensionId='minecraft:overworld',position=dict(x=x,y=y,z=z)))
    for key,label,x,z in POIS:
        assert inside(x,z,POINTS)
        result.append(dict(kind='point',id='cordon_poi_'+key,type='poi',label='Кордон — '+label,
            dimensionId='minecraft:overworld',position=dict(x=x,y=ground(x,z),z=z),radius=12))
    return result

def population():
    def group(id,template,size,pois,faction=None):
        g=dict(id='cordon_'+id,template=template,size=size,behavior='project_y:roam',blocksPerTick=.08,
               pois=['cordon_poi_'+p for p in pois])
        if faction:g['faction']=faction
        return g
    return dict(schemaVersion=2,dimension='minecraft:overworld',maxGroupsPerTick=2,
        activationRadius=192,releaseRadius=288,spawnMinDistance=128,poiHoldSeconds=90,maxActive=24,
        pois=['cordon_poi_'+p[0] for p in POIS],groups=[
        group('stalkers','project_y_novice',3,['village','mill'],'stalker'),
        group('bandits','project_y_novice',3,['farm','crossroads'],'bandit'),
        group('guards','project_y_skilled',3,['factory','crossroads'],'military'),
        group('dogs','mutant_dog',4,['mill','farm']),
        group('flesh','mutant_flesh',3,['village','crossroads'])])

def native(o):
    n={k:(8,o[k]) for k in ('id','type')};n['dimension']=(8,o['dimensionId'])
    if o['kind']=='region':
        for k in ('min','max'):n[k]=(10,{axis:(3,v) for axis,v in o[k].items()})
        n['shape']=(8,o.get('shape','box'));n['chunks']=(12,[])
        if o.get('shape')=='polygon':n['polygon']=(9,(10,[{a:(3,v) for a,v in p.items()} for p in o['points']]))
    else:
        n.update({a:(3,v) for a,v in o['position'].items()})
        if o['kind']=='point':n['radius']=(3,o.get('radius',0))
        else:n['label']=(8,o['label'])
    return n

def run(apply=False):
    with locked(WORLD):
        canonical=ROOT/'maps/stalwar-1.20.1/zones/project_y_zones.json'
        raw=canonical.read_bytes();assert raw==(WORLD/canonical.name).read_bytes(),'Source/world zones diverged; do not overwrite'
        before=json.loads(raw);assert not any(o['id'].startswith('cordon_') for o in before['objects']),'Cordon already configured'
        additions=objects(WorldView(WORLD))
        text=raw.decode('utf8');idx=text.rfind('\n  ]');assert idx>0
        text=text[:idx].rstrip()+',\n'+',\n'.join('\n'.join('    '+line for line in json.dumps(o,ensure_ascii=False,indent=2).splitlines()) for o in additions)+text[idx:]
        assert json.loads(text)['objects']==before['objects']+additions
        profile=(json.dumps(population(),ensure_ascii=False,indent=2)+'\n').encode()
        changes={canonical:text.encode(),WORLD/canonical.name:text.encode(),
                 ROOT/'maps/stalwar-1.20.1/simulation/raid-life-cordon.json':profile,
                 ROOT/'mods/01-project-y-core/src/main/resources/project_y_raid_life_cordon.json':profile,
                 WORLD/'project_y_raid_life_cordon.json':profile}
        for name,keys in [('project_y_regions.dat',['regions']),('project_y_zone_annotations.dat',['points','markers'])]:
            path=WORLD/'data'/name;rootname,root=read_nbt(gzip.decompress(path.read_bytes()))
            assert read_nbt(write_nbt(rootname,root))[1]==root
            old=copy.deepcopy(root);data=get(root,'data')
            for key in keys:
                kind={'regions':'region','points':'point','markers':'marker'}[key]
                rows=get_list(data,key);assert not any(get(r,'id').startswith('cordon_') for r in rows)
                rows.extend(native(o) for o in additions if o['kind']==kind)
                assert rows[:len(get_list(get(old,'data'),key))]==get_list(get(old,'data'),key)
            output=write_nbt(rootname,root);assert read_nbt(output)[1]==root
            changes[path]=gzip.compress(output,mtime=0)
        print('CORDON_PLAN_VERIFIED',len(additions),'objects, 3 entries, 2 exits, 5 POIs, 16 population members',flush=True)
        if not apply:return
        original={p:p.read_bytes() if p.exists() else None for p in changes}
        world_before=manifest(WORLD);template_before=manifest(INSTANCE/'projecty/projecty-world')
        backup=ROOT/'_dev/backups'/('cordon-raid-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'));backup.mkdir(parents=True)
        receipts=[]
        for i,(p,blob) in enumerate(original.items()):
            if blob is not None:(backup/str(i)).write_bytes(blob)
            receipts.append(dict(path=str(p),backup=str(i) if blob is not None else None,
                before_sha256=hashlib.sha256(blob).hexdigest() if blob is not None else None,
                after_sha256=hashlib.sha256(changes[p]).hexdigest()))
        (backup/'files.json').write_text(json.dumps(receipts,indent=2),encoding='utf8')
        replaced=[]
        try:
            assert manifest(WORLD)==world_before
            for p,data in changes.items():
                assert (p.read_bytes() if p.exists() else None)==original[p],('concurrent change',p)
                tmp=p.with_name(p.name+'.cordon-stage');tmp.write_bytes(data);os.replace(tmp,p);replaced.append(p)
            for p,data in changes.items():assert p.read_bytes()==data
            expected=dict(world_before)
            for p,data in changes.items():
                if p.is_relative_to(WORLD):expected[p.relative_to(WORLD).as_posix()]=hashlib.sha256(data).hexdigest()
            assert manifest(WORLD)==expected,'Unrelated world file changed'
            assert manifest(INSTANCE/'projecty/projecty-world')==template_before
        except BaseException:
            for p in reversed(replaced):
                if original[p] is None:p.unlink()
                else:p.write_bytes(original[p])
            raise
        (backup/'report.json').write_text(json.dumps(dict(applied=True,objects=additions,entries=3,exits=2,
            template_unchanged=True,terrain_unchanged=True,world_files_before=world_before),ensure_ascii=False,indent=2),encoding='utf8')
        print('APPLIED_AND_VERIFIED',str(backup),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--apply',action='store_true');run(p.parse_args().apply)
