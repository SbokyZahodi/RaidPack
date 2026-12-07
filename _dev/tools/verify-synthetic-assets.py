"""Focused, offline validation of the bottle, cap and the five timed foley cues."""
from pathlib import Path
import hashlib
import json
import math
import re
import subprocess
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
SOURCE = ROOT / '_dev/assets-source/audio/synthetic'
CODE = ROOT / 'mods/05-project-y-content/src/main/java/com/example/examplemod/content/food'


def main():
    textures = set()
    for line in (MODELS / 'synthetic.mtl').read_text().splitlines():
        if line.startswith('map_Kd '):
            namespace, texture = line.split()[1].split(':')
            assert namespace == 'examplemod'
            path = ASSETS / f'textures/{texture}.png'
            with Image.open(path) as im:
                assert im.size == (256, 256) and im.mode == 'RGB'
            textures.add(texture.split('/')[-1])
    meshes = {}
    for name in ('synthetic', 'synthetic_open', 'synthetic_lid'):
        vertices, uvs, normals, faces = [], [], [], 0
        config = json.loads((MODELS / f'{name}.json').read_text())
        assert config['loader'] == 'forge:obj' and config['model'].endswith(f'/{name}.obj')
        for line in (MODELS / f'{name}.obj').read_text().splitlines():
            p = line.split()
            if not p:
                continue
            if p[0] in ('v', 'vt', 'vn'):
                values = list(map(float, p[1:]))
                assert all(math.isfinite(x) for x in values)
                {'v': vertices, 'vt': uvs, 'vn': normals}[p[0]].append(values)
            elif p[0] == 'usemtl':
                assert p[1] in textures
            elif p[0] == 'f':
                refs = [list(map(lambda x: int(x)-1, ref.split('/'))) for ref in p[1:]]
                points = np.array([vertices[v] for v, uv, n in refs])
                cross = np.cross(points[1]-points[0], points[2]-points[0])
                assert np.linalg.norm(cross) > 1e-8, (name, 'degenerate face')
                for v, uv, n in refs:
                    assert all(0 <= x <= 1 for x in uvs[uv])
                    assert abs(np.linalg.norm(normals[n])-1) < 1e-5
                    assert cross @ normals[n] > 0, (name, 'inverted face')
                faces += 1
        assert faces > 100
        meshes[name] = np.array(vertices)-.5
    assert 'usemtl synthetic_cap' not in (MODELS / 'synthetic_open.obj').read_text()
    cap, bottle = meshes['synthetic_lid'], meshes['synthetic_open']
    assert abs(cap[:, 1].min()) < 1e-6 and abs(cap[:, 1].max()-.041) < 1e-6
    assert abs(bottle[:, 1].max()-.240) < 1e-6 and abs(bottle[:, 1].min()+.140) < 1e-6
    assert abs(np.abs(bottle[:, [0, 2]]).max()-.079) < 1e-6
    with Image.open(ASSETS / 'textures/item/synthetic.png') as icon:
        assert icon.size == (256, 256) and icon.mode == 'RGBA'
        assert icon.getchannel('A').getextrema() == (0, 255)

    manifest = json.loads((SOURCE / 'sources.json').read_text())
    assert hashlib.sha256((SOURCE / 'sources/new_drink_flask.ogg').read_bytes()).hexdigest() == manifest['sha256']
    sounds = json.loads((ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds.json').read_text(encoding='utf-8'))
    code = (CODE / 'SyntheticUseSequence.java').read_text(encoding='utf-8')
    for (name, cue), constant in zip(manifest['cues'].items(),
                                    ('TWIST_ONE_TICK', 'TWIST_TWO_TICK', 'LIFT_TICK', 'SIP_ONE_TICK', 'SIP_TWO_TICK')):
        assert re.search(rf'\b{constant}\s*=\s*{cue["tick"]}\b', code)
        sound = sounds[f'synthetic_{name}']['sounds'][0]
        assert sound['name'] == f'examplemod:food/synthetic_{name}' and sound['attenuation_distance'] == 6
        clip = ASSETS / f'sounds/food/synthetic_{name}.ogg'
        metadata = json.loads(subprocess.run(['ffprobe', '-v', 'error', '-show_entries',
                                             'stream=sample_rate,channels:format=duration', '-of', 'json', str(clip)],
                                            check=True, capture_output=True, text=True).stdout)
        assert metadata['streams'][0] == {'sample_rate': '44100', 'channels': 1}
        assert abs(float(metadata['format']['duration'])-cue['duration']) < .003
        pcm = np.frombuffer(subprocess.run(['ffmpeg', '-v', 'error', '-i', str(clip),
                                            '-f', 'f32le', '-'], check=True, capture_output=True).stdout, dtype='<f4')
        assert np.isfinite(pcm).all() and .001 < np.max(np.abs(pcm)) < .9
    print('Synthetic assets OK: 3 meshes, cap/lip anchors, 4 maps, inventory icon, 5 mono cues and matching tick markers. No game started.')


if __name__ == '__main__':
    main()
