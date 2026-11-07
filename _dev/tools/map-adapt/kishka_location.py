"""Author the Zone Gut raid sidecar and population. Does not edit terrain."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
PIXELS = [(990,371),(1001,342),(1020,330),(1046,325),(1074,334),(1115,347),(1133,362),(1140,384),(1140,414),(1125,450),(1123,474),(1134,514),(1143,552),(1154,577),(1155,615),(1150,656),(1138,693),(1120,722),(1100,740),(1063,760),(1036,768),(1017,751),(991,735),(952,722),(907,709),(864,701),(824,687),(785,676),(751,666),(724,656),(706,645),(701,631),(702,608),(708,582),(722,559),(734,531),(747,510),(772,493),(797,480),(821,474),(865,474),(908,474),(950,474),(987,472),(1020,468),(1037,460),(1048,447),(1049,430),(1041,412),(1023,397),(1008,383)]
# SIFT registration against JourneyMap day tiles: 2 blocks/pixel; hundreds of inliers.
POINTS = [dict(x=round(2*x-4887.3),y=-64,z=round(2*z+2528.7)) for x,z in PIXELS]

def objects(view):
    result=[dict(kind='region',id='kishka_boundary',type='raid',label='Рейд: Кишка зоны',dimensionId='minecraft:overworld',shape='polygon',points=POINTS,min=dict(x=min(p['x'] for p in POINTS),y=-64,z=min(p['z'] for p in POINTS)),max=dict(x=max(p['x'] for p in POINTS),y=320,z=max(p['z'] for p in POINTS)),chunks=[])]
    def point(id,label,x,z,type='poi'):
        y,_=view.surface(x,z)
        result.append(dict(kind='point',id=id,type=type,label=label,dimensionId='minecraft:overworld',position=dict(x=x,y=y+1,z=z),radius=0 if type=='spawn' else 12))
    point('kishka_spawn_west','Кишка зоны — западный вход',-3400,3780,'spawn')
    point('kishka_spawn_south','Кишка зоны — южный вход',-2790,3960,'spawn')
    for direction,label,x,z in [('west','Западный проход',-3430,3765),('south','Южная дорога',-2780,3975)]:
        y,_=view.surface(x,z)
        result.append(dict(kind='region',id='kishka_exfil_'+direction,shape='box',type='extraction',label=label,dimensionId='minecraft:overworld',min=dict(x=x-6,y=y-6,z=z-6),max=dict(x=x+6,y=y+12,z=z+6),chunks=[]))
        result.append(dict(kind='marker',id='kishka_exfil_'+direction+'_marker',type='extraction',label=label,dimensionId='minecraft:overworld',position=dict(x=x,y=y+1,z=z)))
    for id,label,x,z in [('west','Западная низина',-3280,3620),('hollow','Заросшая котловина',-2940,3660),('north','Северный поворот',-2730,3435),('south','Южная петля',-2800,3800)]:
        point('kishka_poi_'+id,'Кишка зоны — '+label,x,z)
    return result

def population():
    return dict(schemaVersion=2,dimension='minecraft:overworld',maxGroupsPerTick=2,activationRadius=192,releaseRadius=288,spawnMinDistance=128,poiHoldSeconds=90,maxActive=24,pois=['kishka_poi_'+id for id in ['west','hollow','north','south']],groups=[
        dict(id='kishka_bandits',faction='bandit',template='project_y_skilled',behavior='project_y:roam',blocksPerTick=.08,size=3),
        dict(id='kishka_stalkers',faction='stalker',template='project_y_skilled',behavior='project_y:roam',blocksPerTick=.08,size=3),
        dict(id='kishka_dogs',template='mutant_dog',behavior='project_y:roam',blocksPerTick=.09,size=4)])

def localize():
    ru=dict(name='КИШКА ЗОНЫ',subtitle='Извилистый овраг',description='Узкий овраг между лесистыми склонами. Дорога огибает заросшую низину, северный проход перекрыт каменным обвалом.',territory='Повышенная угроза. Крутые склоны и простреливаемые повороты дороги.',briefing='Выходы — на западном и южном подходах. Северный проход завален; держитесь дороги внутри оврага.',threat='Повышенная')
    en=dict(name='ZONE GUT',subtitle='Winding ravine',description='A narrow ravine between wooded slopes. A rockfall blocks the northern passage.',territory='Elevated threat. Steep slopes and exposed bends in the road.',briefing='Extract on the western and southern approaches. The northern passage is blocked by a rockfall.',threat='Elevated')
    for lang,strings in [('ru_ru',ru),('en_us',en)]:
        path=ROOT/'mods/01-project-y-core/src/main/resources/assets/examplemod/lang'/f'{lang}.json'
        text=path.read_text(encoding='utf8');idx=text.rfind('}')
        assert 'pda.examplemod.raid.kishka.name' not in text
        text=text[:idx].rstrip()+',\n'+',\n'.join('  '+json.dumps('pda.examplemod.raid.kishka.'+k)+': '+json.dumps(v,ensure_ascii=False) for k,v in strings.items())+'\n}\n'
        json.loads(text);path.write_text(text,encoding='utf8')

if __name__=='__main__':
    import shutil
    from datetime import datetime
    from dress_agroprom import WorldView, INSTANCE, BACKUPS
    from svalka_smooth_transaction import locked
    world=INSTANCE/'saves/projecty-world'
    with locked(world):
        path=ROOT/'maps/stalwar-1.20.1/zones/project_y_zones.json'
        raw=path.read_bytes();assert raw==(world/path.name).read_bytes()
        before=json.loads(raw);assert not any(o['id'].startswith('kishka_') for o in before['objects'])
        additions=objects(WorldView(world))
        text=raw.decode('utf8');idx=text.rfind('\n  ]')
        assert idx>0
        text=text[:idx].rstrip()+',\n'+',\n'.join('\n'.join('    '+line for line in json.dumps(o,ensure_ascii=False,indent=2).splitlines()) for o in additions)+text[idx:]
        after=json.loads(text);assert after['objects']==before['objects']+additions
        backup=BACKUPS/('kishka-zones-'+datetime.now().strftime('%Y%m%d-%H%M%S'));backup.mkdir(parents=True)
        shutil.copy2(world/path.name,backup/path.name)
        path.write_bytes(text.encode('utf8'));shutil.copy2(path,world/path.name)
        profile=json.dumps(population(),indent=2,ensure_ascii=False)+'\n'
        (ROOT/'maps/stalwar-1.20.1/simulation/raid-life-kishka.json').write_text(profile,encoding='utf8')
        (ROOT/'mods/01-project-y-core/src/main/resources/project_y_raid_life_kishka.json').write_text(profile,encoding='utf8')
        localize()
        print('Added',len(additions),'objects; backup:',backup)
