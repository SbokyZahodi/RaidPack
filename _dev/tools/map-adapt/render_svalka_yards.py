"""Refresh both BlueMap views of the yards; restore offline-light options."""
import argparse,hashlib,json,subprocess,time
from contextlib import ExitStack
from pathlib import Path
from dress_agroprom import INSTANCE
from svalka_smooth_transaction import locked
LOCAL=Path(__file__).resolve().parents[1]/'bluemap/.local'
def render(backup):
    check=subprocess.run(['powershell','-NoProfile','-Command',"Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],capture_output=True,text=True,check=True)
    assert not check.stdout.strip(),('BlueMap still running',check.stdout)
    configs=[LOCAL/'config/maps'/n for n in ('smooth-agroprom.conf','svalka.conf')]
    originals={p:p.read_bytes() for p in configs}
    dist=json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    java=LOCAL/'java'/dist['java']['directory']/'bin/java.exe'
    try:
        for p,raw in originals.items():
            cfg=json.loads(raw);assert Path(cfg['world']).resolve()==(INSTANCE/'saves/projecty-world').resolve()
            cfg['ignore-missing-light-data']=True
            p.write_text(json.dumps(cfg,ensure_ascii=False,indent=2),encoding='utf8')
        print('RENDER_BEGIN approximate offline light; full render masks preserved',flush=True)
        r=subprocess.run([str(java),'-Xmx4G','-jar',str(LOCAL/dist['bluemap']['file']),'-c','config','-v','1.20.1','-n',str(INSTANCE/'mods'),'-m','smooth_agroprom,svalka','-r','-g'],cwd=LOCAL,capture_output=True,text=True,encoding='utf8',errors='replace')
        out=(r.stdout+'\n'+r.stderr).splitlines()
        receipt=dict(exit_code=r.returncode,errors=[s for s in out if 'ERROR' in s or 'Exception' in s],output_tail=out[-22:],approximate_lighting=True,original_config_sha256={p.name:hashlib.sha256(raw).hexdigest() for p,raw in originals.items()})
        assert r.returncode==0,receipt
    finally:
        for p,raw in originals.items():p.write_bytes(raw);assert p.read_bytes()==raw
    receipt['original_configuration_restored']=True
    (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps(receipt),flush=True)
if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__);p.add_argument('--backup',type=Path,required=True);a=p.parse_args()
    with ExitStack() as stack:
        while True:
            try:stack.enter_context(locked(INSTANCE/'saves/projecty-world'));break
            except PermissionError:print('Waiting for the active world writer to release session.lock',flush=True);time.sleep(5)
        render(a.backup)
