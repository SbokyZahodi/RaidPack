"""Offline integration check of packaged mutant meshes, clips and resource references.

Run with Python 3: python _dev/assets-source/verify_mutants.py
Does not load Minecraft. Uses only the standard library.
"""
import gzip
import io
import json
import math
from pathlib import Path
import struct

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets'
BASE = ASSETS / 'projecty_mutants'


def verify(path):
    data = io.BytesIO(gzip.decompress(path.read_bytes()))
    def read(fmt):
        return struct.unpack('>' + fmt, data.read(struct.calcsize('>' + fmt)))
    def integer():
        return read('i')[0]
    def string():
        return data.read(read('H')[0]).decode()
    assert data.read(4) == b'PYMT' and integer() == 1
    bones = integer()
    parents, bind = [], []
    for i in range(bones):
        parent = integer(); assert -1 <= parent < i
        matrix = read('16f')
        parents.append(parent)
        bind.append(tuple(-v for v in matrix[12:15]))
    for _ in range(integer()):
        namespace, texture = string().split(':')
        assert (ASSETS / namespace / texture).read_bytes()[:8] == b'\x89PNG\r\n\x1a\n'
        vertices = integer()
        for _ in range(vertices):
            assert all(math.isfinite(x) for x in read('8f'))
            total = 0
            for _ in range(4):
                bone, weight = read('if'); assert 0 <= bone < bones and 0 <= weight <= 1
                total += weight
            assert abs(total - 1) < .001
        indices = integer(); assert indices % 3 == 0
        assert all(0 <= index < vertices for index in read(str(indices) + 'i'))
    clips = set()
    for _ in range(integer()):
        name = string(); clips.add(name)
        frames, rate = read('if'); assert frames > 0 and 0 < rate < 1
        matching, tested = 0, 0
        for frame in range(frames):
            for bone in range(bones):
                values = read('7f'); assert all(math.isfinite(x) for x in values)
                assert abs(sum(x*x for x in values[3:]) - 1) < .01
                if frame == 0 and parents[bone] >= 0:
                    rest = [bind[bone][j] - bind[parents[bone]][j] for j in range(3)]
                    tested += 1
                    matching += math.dist(rest, values[:3]) < .03
        # Most non-root bones retain their local rest offsets. Adding the bind
        # positions a second time breaks this regression check on legacy clips.
        assert matching > tested * .6, (path.name, name, matching, tested)
    assert {'idle', 'walk', 'attack'} <= clips
    assert not data.read()


if __name__ == '__main__':
    models = sorted((BASE / 'models').glob('*.pymt'))
    assert len(models) == 10
    for model in models:
        verify(model)
        egg = ASSETS / 'examplemod/models/item' / f'mutant_{model.stem}_spawn_egg.json'
        assert json.loads(egg.read_text())['parent'] == 'minecraft:item/template_spawn_egg'
    for event in json.loads((BASE / 'sounds.json').read_text()).values():
        for sound in event['sounds']:
            namespace, name = sound.split(':')
            assert (ASSETS / namespace / 'sounds' / (name + '.ogg')).read_bytes()[:4] == b'OggS'
    print('Verified 10 mutant models: bone offsets, weights, clips, textures, eggs and sounds.')
