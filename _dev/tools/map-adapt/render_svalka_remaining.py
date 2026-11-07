"""Refresh BlueMap data with temporary offline lighting, preserving configuration."""
from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
from pathlib import Path

from dress_agroprom import INSTANCE

LOCAL = Path(__file__).resolve().parents[1] / 'bluemap/.local'


def render(backup):
    config = LOCAL / 'config/maps/smooth-agroprom.conf'
    original = config.read_bytes()
    settings = json.loads(original)
    world = Path(settings['world'])
    assert world.resolve() == (INSTANCE/'saves/projecty-world').resolve()
    # A separate CLI and watcher must never write the same render cache.
    processes = subprocess.run(['powershell','-NoProfile','-Command',
        "Get-CimInstance Win32_Process | Where-Object { $_.Name -eq 'java.exe' -and $_.CommandLine -match 'bluemap-.*-cli.jar' } | Select-Object -ExpandProperty ProcessId"],
        capture_output=True,text=True,check=True)
    assert not processes.stdout.strip(), ('Stop the existing BlueMap service first', processes.stdout)
    distribution = json.loads((LOCAL.parent/'distribution.json').read_text(encoding='utf8'))
    java = LOCAL/'java'/distribution['java']['directory']/'bin/java.exe'
    settings['ignore-missing-light-data'] = True
    try:
        config.write_text(json.dumps(settings,ensure_ascii=False,indent=2),encoding='utf8')
        print('BLUEMAP_RENDER_BEGIN: original full render-mask preserved; temporary approximate offline light',flush=True)
        result = subprocess.run([str(java),'-Xmx4G','-jar',str(LOCAL/distribution['bluemap']['file']),
                                 '-c','config','-v','1.20.1','-n',str(INSTANCE/'mods'),
                                 '-m','smooth_agroprom','-r'],cwd=LOCAL,capture_output=True,text=True,
                                encoding='utf8',errors='replace')
        output = result.stdout + '\n' + result.stderr
        errors = [line for line in output.splitlines() if 'ERROR' in line or 'Exception' in line]
        receipt = dict(exit_code=result.returncode,error_lines=errors,
                       output_tail=output.splitlines()[-18:],approximate_lighting=True,
                       original_config_sha256=hashlib.sha256(original).hexdigest(),
                       full_render_mask_preserved=True,game_tested=False)
        assert result.returncode == 0, receipt
    finally:
        config.write_bytes(original)
        assert config.read_bytes() == original
    receipt['original_configuration_restored'] = True
    (backup/'render-verification.json').write_text(json.dumps(receipt,indent=2),encoding='utf8')
    print(json.dumps(receipt),flush=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--backup',type=Path,required=True)
    render(parser.parse_args().backup)
