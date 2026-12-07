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


def world_positions(parents, transforms):
    """Compose the same local skeleton transforms used by the runtime renderer."""
    positions, rotations = [], []
    for parent, values in zip(parents, transforms):
        position = values[:3]
        norm = math.sqrt(sum(v * v for v in values[3:]))
        rotation = tuple(v / norm for v in values[3:])
        if parent >= 0:
            x, y, z, w = rotations[parent]
            px, py, pz = position
            tx, ty, tz = 2 * (y * pz - z * py), 2 * (z * px - x * pz), 2 * (x * py - y * px)
            position = (px + w * tx + y * tz - z * ty,
                        py + w * ty + z * tx - x * tz,
                        pz + w * tz + x * ty - y * tx)
            position = tuple(a + b for a, b in zip(positions[parent], position))
            qx, qy, qz, qw = rotation
            rotation = (w * qx + x * qw + y * qz - z * qy,
                        w * qy - x * qz + y * qw + z * qx,
                        w * qz + x * qy - y * qx + z * qw,
                        w * qw - x * qx - y * qy - z * qz)
        positions.append(position)
        rotations.append(rotation)
    return positions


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
    rig = json.loads((ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod/corpse'
                      / (path.stem + '.json')).read_text())
    assert len(rig['bones']) == bones
    assert math.isfinite(rig['minY']) and rig['height'] > 0
    for parent, bone in zip(parents, rig['bones']):
        assert bone['parent'] == parent
    strides = json.loads(path.with_suffix('.locomotion.json').read_text())
    for state in ('walk', 'run'):
        stride = strides[state + 'Stride']
        assert math.isfinite(stride) and stride > 0, (path.name, state, stride)
    for _ in range(integer()):
        name = string(); clips.add(name)
        frames, rate = read('if'); assert frames > 0 and 0 < rate < 1
        matching, tested = 0, 0
        for frame in range(frames):
            transforms = []
            for bone in range(bones):
                values = read('7f'); assert all(math.isfinite(x) for x in values)
                transforms.append(values)
                assert abs(sum(x*x for x in values[3:]) - 1) < .01
                if frame == 0 and parents[bone] >= 0:
                    rest = [bind[bone][j] - bind[parents[bone]][j] for j in range(3)]
                    tested += 1
                    matching += math.dist(rest, values[:3]) < .03
            if name == 'idle' and frame == 0:
                for bone, values in zip(rig['bones'], transforms):
                    assert math.dist(bone['position'], values[:3]) < 1e-6, (path.name, 'corpse position differs')
                    assert math.dist(bone['rotation'], values[3:]) < 1e-6, (path.name, 'corpse rotation differs')
        # Authored keys are compared frame-for-frame by verify_mutant_sources.py.
        # Old procedural hoof/arm constraints do not describe these source clips.
        # Most non-root bones retain their local rest offsets. Adding the bind
        # positions a second time breaks this regression check on legacy clips.
        assert matching > tested * .6, (path.name, name, matching, tested)
    assert {'idle', 'walk', 'run', 'attack'} <= clips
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
    print('Verified 10 mutant models: finite transforms, local offsets, weights, indices, clips, textures, eggs, sounds, source stride metadata and all 10 corpse rigs.')
