"""Verify the packaged snork against the supplied Stalcraft 2019 assets.

Usage: py -3 _dev/assets-source/verify_snork_source.py <stalkermobs folder>
Requires sc-file, numpy and Pillow, as does import_mutants.py. Offline only.
"""
import gzip
import io
from pathlib import Path
import struct
import sys

import numpy as np
from PIL import Image
from scfile import Options, formats
from scfile.content.models import transforms as T

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants'


def verify(source):
    folder = source / 'models/snork'
    with formats.mcsa.McsaDecoder(folder / 'snork.mcsa',
                                 options=Options(skeleton=True, animation=True)) as decoder:
        scene = T.skeleton_to_local(decoder.decode().scene)
    stream = io.BytesIO(gzip.decompress((OUT / 'models/snork.pymt').read_bytes()))

    def read(fmt):
        return struct.unpack('>' + fmt, stream.read(struct.calcsize('>' + fmt)))

    def integer():
        return read('i')[0]

    def string():
        return stream.read(read('H')[0]).decode()

    def floats(count):
        return np.frombuffer(stream.read(count * 4), dtype='>f4')

    assert read('ii') == (0x50594D54, 1)
    bones = scene.skeleton.bones
    assert integer() == len(bones) == 60
    for bone, inverse in zip(bones, T.inverse_bind_matrices(scene.skeleton, transpose=True)):
        assert integer() == bone.parent_id
        np.testing.assert_allclose(floats(16), np.asarray(inverse).flatten(), atol=1e-7)
    assert integer() == len(scene.meshes)
    for mesh in scene.meshes:
        assert string() == 'projecty_mutants:textures/snork/snork.png'
        assert integer() == len(mesh.vertices)
        data = np.array([read('8f' + 'if' * 4) for _ in mesh.vertices])
        np.testing.assert_array_equal(data[:, :3], mesh.vertices)
        np.testing.assert_array_equal(data[:, 3:6], mesh.normals)
        np.testing.assert_array_equal(data[:, 6:8], mesh.uv1)
        np.testing.assert_array_equal(data[:, 8::2], mesh.links_ids)
        weights = mesh.links_weights / mesh.links_weights.sum(axis=1, keepdims=True)
        np.testing.assert_allclose(data[:, 9::2], weights, atol=1e-7)
        assert integer() == mesh.polygons.size
        np.testing.assert_array_equal(read(str(mesh.polygons.size) + 'i'), mesh.polygons.flatten())
    mapping = dict(idle='idle_stand', walk='walk', run='run',
                   attack='attack_stand', attack_move='attack_run')
    clips = {c.name: c for c in scene.animation.clips}
    assert integer() == len(mapping)
    seen = set()
    offsets = np.array([b.position for b in bones])
    for _ in mapping:
        state = string()
        assert state not in seen
        seen.add(state)
        clip = clips[mapping[state]]
        assert read('if') == (clip.frames, clip.rate)
        actual = floats(clip.frames * len(bones) * 7).reshape(clip.frames, len(bones), 7)
        # Source is delta-local: bind offset + authored translation. No IK,
        # quaternion inversion, pose replacement or retiming is allowed.
        np.testing.assert_array_equal(actual[..., :3], clip.translations + offsets)
        np.testing.assert_array_equal(actual[..., 3:], clip.rotations)
    assert not stream.read()
    with formats.ol.OlDecoder(folder / 'snork.ol') as decoder:
        dds = decoder.convert(formats.dds.DdsEncoder)
    with Image.open(io.BytesIO(dds)) as original, Image.open(OUT / 'textures/snork/snork.png') as packaged:
        np.testing.assert_array_equal(np.array(original.convert('RGBA')), np.array(packaged))
    print('Snork source fidelity passed: skeleton, geometry, normals, UVs, weights, indices, texture and every frame of 5 clips.')


if __name__ == '__main__':
    verify(Path(sys.argv[1]))
