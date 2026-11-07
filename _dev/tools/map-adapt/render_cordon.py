"""Render Cordon externally; no game or browser automation, no server launch."""
import argparse
import hashlib
import json
import subprocess
from pathlib import Path
from dress_agroprom import INSTANCE

LOCAL=Path(__file__).resolve().parents[1]/'bluemap/.local'

def render(backup):
    running=subprocess.run(['powershell','-NoProfile','-Command',
        "Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^javaw?\\.exe$' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],capture_output=True,text=True,check=True)
    assert not running.stdout.strip(),('BlueMap already active; do not run concurrent render',running.stdout)
    distribution=json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    java=LOCAL/'java'/distribution['java']['directory']/'bin/java.exe'
    # Dedicated persistent map: the existing Agroprom/Svalka mask remains unchanged.
    config=LOCAL/'config/maps/cordon.conf'
    settings=dict(world=str(INSTANCE/'saves/projecty-world'),dimension='minecraft:overworld',
                  name='Кордон',storage='file')
    settings.update({'start-pos':{'x':-4385,'z':3828},'sky-color':'#7dabff','void-color':'#22252b',
        'sky-light':1,'ambient-light':.15,'remove-caves-below-y':-10000,'min-inhabited-time':0,
        'render-edges':False,'enable-perspective-view':True,'enable-flat-view':True,
        'enable-free-flight-view':True,'enable-hires':True,'ignore-missing-light-data':False,
        'render-mask':[{'type':'box','min-x':a,'max-x':b,'min-z':c,'max-z':d} for a,b,c,d in
                       [(-4480,-4310,3750,3880),(-4220,-4100,3470,3590),
                        (-4080,-3920,3590,3730),(-4390,-4190,2980,3185)]]})
    zones=json.loads((INSTANCE/'saves/projecty-world/project_y_zones.json').read_text(encoding='utf8'))
    cordon=[o for o in zones['objects'] if o['id'].startswith('cordon_')]
    boundary=next((o for o in cordon if o['id']=='cordon_boundary'),None)
    if boundary:
        settings['render-mask']=[{'type':'box','min-x':boundary['min']['x']-64,
            'max-x':boundary['max']['x']+64,'min-z':boundary['min']['z']-64,'max-z':boundary['max']['z']+64}]
        source="import {buildZoneMarkerSets} from './zone-markers.mjs'; let s=''; for await (const b of process.stdin) s+=b; process.stdout.write(JSON.stringify(buildZoneMarkerSets(JSON.parse(s))));"
        markers=subprocess.run(['node','--input-type=module','-e',source],input=json.dumps(cordon),
            cwd=LOCAL.parent,capture_output=True,text=True,encoding='utf8',check=True)
        settings['marker-sets']=json.loads(markers.stdout)
    config.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
    original=config.read_bytes()
    try:
        settings['ignore-missing-light-data']=True
        config.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
        print('CORDON_RENDER_BEGIN: temporary approximate offline lighting',flush=True)
        result=subprocess.run([str(java),'-Xmx4G','-jar',str(LOCAL/distribution['bluemap']['file']),
             '-c','config','-v','1.20.1','-n',str(INSTANCE/'mods'),'-m','cordon','-r','-f'],
             cwd=LOCAL,capture_output=True,text=True,encoding='utf8',errors='replace')
        output=result.stdout+'\n'+result.stderr
        errors=[line for line in output.splitlines() if 'ERROR' in line or 'Exception' in line]
        receipt=dict(exit_code=result.returncode,error_lines=errors,output_tail=output.splitlines()[-20:],
                     approximate_lighting=True,game_tested=False)
        assert result.returncode==0 and not errors,receipt
    finally:
        config.write_bytes(original)
        assert hashlib.sha256(config.read_bytes()).digest()==hashlib.sha256(original).digest()
    receipt['offline_light_setting_restored']=True
    (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps(receipt),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--backup',type=Path,required=True)
    render(p.parse_args().backup)
