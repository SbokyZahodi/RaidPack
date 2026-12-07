"""Compare all packaged mutants with STALCRAFT 2019, independently of the importer.

Usage: py -3 -B _dev/assets-source/verify_mutant_sources.py [stalkermobs folder]
Without an argument, use the archived original inputs. Offline; no game launch.
"""
import gzip
import hashlib
import io
import json
from pathlib import Path
import re
import struct
import subprocess
import sys

import numpy as np
from PIL import Image
from scfile import Options, formats
from scfile.content.models import transforms as T

ROOT = Path(__file__).resolve().parents[2]
ARCHIVE = Path(__file__).resolve().parent / 'entities/stalcraft-2019-mutants'
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants'
from import_mutants import MODELS


def verify(source):
    manifest = json.loads((ARCHIVE / 'manifest.json').read_text(encoding='utf-8'))
    assert set(manifest['models']) == set(MODELS)
    total_frames = 0
    for kind, filename in MODELS.items():
        entry = manifest['models'][kind]
        assert entry['model'] == f'models/{kind}/{filename}.mcsa'
        for relative, digest in entry['files'].items():
            assert hashlib.sha256((source / relative).read_bytes()).hexdigest() == digest, relative
        folder = source / 'models' / kind
        with formats.mcsa.McsaDecoder(folder / (filename + '.mcsa'),
                                     options=Options(skeleton=True, animation=True)) as decoder:
            scene = T.skeleton_to_local(decoder.decode().scene)
        bones = scene.skeleton.bones
        assert len(bones) == entry['bones']
        assert sum(len(m.vertices) for m in scene.meshes) == entry['vertices']

        # Resolve the actual packed materials too; manifest strings alone must
        # not be able to bless the wrong texture or a legacy material override.
        text = subprocess.check_output(['node', str(ROOT / '_dev/tools/decode-stalcraft-2019.cjs'),
                                        str(source / entry['material'])]).decode('utf-8')
        materials = dict(re.findall(r'newmtl ([^\r\n]+).*?diffuse map ([^\s]+)', text, re.S))
        materials = {name: Path(texture).stem for name, texture in materials.items()}
        assert materials == entry['materials']
        runtime = OUT / 'models' / (kind + '.pymt')
        assert hashlib.sha256(runtime.read_bytes()).hexdigest() == entry['runtimeSha256']
        assert json.loads(runtime.with_suffix('.locomotion.json').read_text()) == entry['locomotion']
        stream = io.BytesIO(gzip.decompress(runtime.read_bytes()))

        def read(fmt):
            return struct.unpack('>' + fmt, stream.read(struct.calcsize('>' + fmt)))

        def integer():
            return read('i')[0]

        def string():
            return stream.read(read('H')[0]).decode()

        def floats(count):
            return np.frombuffer(stream.read(count * 4), dtype='>f4')

        assert read('ii') == (0x50594D54, 1)
        assert integer() == len(bones)
        for bone, inverse in zip(bones, T.inverse_bind_matrices(scene.skeleton, transpose=True)):
            assert integer() == bone.parent_id
            np.testing.assert_array_equal(floats(16), np.asarray(inverse).flatten())
        assert integer() == len(scene.meshes)
        for mesh in scene.meshes:
            texture = materials[mesh.material]
            assert string() == f'projecty_mutants:textures/{kind}/{texture}.png'
            assert integer() == len(mesh.vertices)
            data = np.array([read('8f' + 'if' * 4) for _ in mesh.vertices])
            np.testing.assert_array_equal(data[:, :3], mesh.vertices)
            np.testing.assert_array_equal(data[:, 3:6], mesh.normals)
            np.testing.assert_array_equal(data[:, 6:8], mesh.uv1)
            np.testing.assert_array_equal(data[:, 8::2], mesh.links_ids)
            weights = mesh.links_weights / mesh.links_weights.sum(axis=1, keepdims=True)
            np.testing.assert_array_equal(data[:, 9::2], weights)
            assert integer() == mesh.polygons.size
            np.testing.assert_array_equal(read(str(mesh.polygons.size) + 'i'), mesh.polygons.flatten())
        mapping = dict(idle='idle_stand', walk='walk', run='run', attack='attack_stand')
        if kind != 'pseudodog':
            mapping['attack_move'] = 'attack_run'
        if kind == 'boar':
            mapping['death'] = 'die_stand'
        if kind == 'pseudogigant':
            mapping['slam'] = 'kick'
        assert {state: clip['source'] for state, clip in entry['clips'].items()} == mapping
        clips = {clip.name: clip for clip in scene.animation.clips}
        assert integer() == len(mapping)
        offsets = np.array([bone.position for bone in bones])
        seen = set()
        for _ in mapping:
            state = string()
            assert state in mapping and state not in seen
            seen.add(state)
            clip = clips[mapping[state]]
            assert read('if') == (clip.frames, clip.rate)
            assert entry['clips'][state] == dict(source=clip.name, frames=clip.frames, rate=clip.rate)
            actual = floats(clip.frames * len(bones) * 7).reshape(clip.frames, len(bones), 7)
            # Exactly one addition of the local bind offset. All source keys,
            # quaternion signs, frames and rates survive without pose edits.
            np.testing.assert_array_equal(actual[..., :3], clip.translations + offsets)
            np.testing.assert_array_equal(actual[..., 3:], clip.rotations)
            total_frames += clip.frames
        assert not stream.read()
        for texture in set(materials.values()):
            with formats.ol.OlDecoder(folder / (texture + '.ol')) as decoder:
                dds = decoder.convert(formats.dds.DdsEncoder)
            with Image.open(io.BytesIO(dds)) as original, Image.open(OUT / 'textures' / kind / (texture + '.png')) as packaged:
                np.testing.assert_array_equal(np.array(original.convert('RGBA')), np.array(packaged))
        print(f'{kind}: source fidelity passed, {len(bones)} bones, {entry["vertices"]} vertices, {len(mapping)} clips')
    print(f'All 10 mutants match STALCRAFT 2019: geometry, bind, UV, normals, weights, indices, textures, {total_frames} animation frames and source hashes.')


if __name__ == '__main__':
    verify(Path(sys.argv[1]) if len(sys.argv) > 1 else ARCHIVE / 'sources')
