"""External BlueMap render of the village only; restore config exactly."""
import argparse
import json
import subprocess
from pathlib import Path
from render_cordon import LOCAL
from dress_agroprom import INSTANCE

def render(backup):
    active=subprocess.run(['powershell','-NoProfile','-Command',
        "Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^javaw?\\.exe$' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],capture_output=True,text=True,check=True)
    assert not active.stdout.strip(), 'Stop the BlueMap service before rendering'
    cfg=LOCAL/'config/maps/cordon.conf';original=cfg.read_bytes()
    distribution=json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    settings=json.loads(original.decode('utf-8-sig'))
    assert Path(settings['world']).resolve()==(INSTANCE/'saves/projecty-world').resolve()
    settings['ignore-missing-light-data']=True
    settings['render-mask']=[{'type':'box','min-x':-4450,'max-x':-4345,'min-z':3784,'max-z':3852}]
    try:
        cfg.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
        result=subprocess.run([str(LOCAL/'java'/distribution['java']['directory']/'bin/java.exe'),
            '-Xmx4G','-jar',str(LOCAL/distribution['bluemap']['file']),'-c','config',
            '-v','1.20.1','-n',str(INSTANCE/'mods'),'-m','cordon','-r','-f'],
            cwd=LOCAL,capture_output=True,text=True,encoding='utf8',errors='replace')
        output=(result.stdout+'\n'+result.stderr).splitlines()
        errors=[s for s in output if 'ERROR' in s or 'Exception' in s]
        receipt=dict(exit_code=result.returncode,error_lines=errors,output_tail=output[-20:],
                     approximate_lighting=True,game_tested=False)
        (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
        assert result.returncode==0 and not errors,receipt
    finally:
        cfg.write_bytes(original)
        assert cfg.read_bytes()==original
    print(json.dumps(receipt),flush=True)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--backup',type=Path,required=True)
    render(p.parse_args().backup)
