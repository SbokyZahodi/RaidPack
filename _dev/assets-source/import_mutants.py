"""Import STALCRAFT legacy mutants. Python 3.13, sc-file==6.1.0, Pillow.

Usage: python import_mutants.py <stalcraft/modassets/assets/stalkermobs>
Runtime format: gzip, big-endian PYMT v1, skeleton, meshes, animation clips.
sc-file (MIT): https://github.com/onejeuu/sc-file
"""
import gzip
import io
import json
from pathlib import Path
import shutil
import struct
import sys

import numpy as np
from PIL import Image
from scfile import Options, formats
from scfile.content.models import transforms as T

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants'
MODELS = {'boar': 'boar', 'flesh': 'flesh', 'dog': 'dog',
          'pseudodog': 'pseudodog', 'snork': 'snork', 'krovosos': 'krovosos',
          'chimera': 'chimera', 'pseudogigant': 'pseudogigant', 'tushkan': 'tushkan', 'cat': 'cat'}


def import_model(source, kind, filename):
    folder = source / 'models' / kind
    with formats.mcsa.McsaDecoder(folder / (filename + '.mcsa'),
                                  options=Options(skeleton=True, animation=True)) as decoder:
        # These v7 clips store absolute LOCAL translations (the calf's translation
        # equals its bind offset), unlike newer MCSA clips marked DELTA by sc-file.
        scene = T.skeleton_to_local(decoder.decode().scene)
    bones = scene.skeleton.bones
    assert bones and all(b.parent_id < b.id for b in bones)
    materials = {}
    material_file = {'dog': 'brown', 'cat': 'gray'}.get(kind, filename)
    for line in (folder / (material_file + '.mcmtl')).read_text().splitlines():
        if line.startswith('newmtl '):
            material = line[7:]
        if line.startswith('diffuse map '):
            materials[material] = Path(line[12:]).stem
    output = io.BytesIO()
    def pack(fmt, *values):
        output.write(struct.pack('>' + fmt, *values))
    def string(value):
        raw = value.encode('utf-8'); pack('H', len(raw)); output.write(raw)
    def floats(values):
        assert np.isfinite(values).all()
        output.write(np.asarray(values, dtype='>f4').tobytes())
    output.write(b'PYMT'); pack('i', 1); pack('i', len(bones))
    inverse = T.inverse_bind_matrices(scene.skeleton, transpose=True)
    for bone, matrix in zip(bones, inverse):
        pack('i', bone.parent_id); floats(matrix)
    pack('i', len(scene.meshes))
    for mesh in scene.meshes:
        texture = materials[mesh.material]
        texture_path = OUT / 'textures' / kind / (texture + '.png')
        texture_path.parent.mkdir(parents=True, exist_ok=True)
        with formats.ol.OlDecoder(folder / (texture + '.ol')) as decoder:
            dds = decoder.convert(formats.dds.DdsEncoder)
        with Image.open(io.BytesIO(dds)) as image:
            image.convert('RGBA').save(texture_path)
        string(f'projecty_mutants:textures/{kind}/{texture}.png')
        count = len(mesh.vertices)
        assert mesh.links_ids.shape == (count, 4)
        assert np.all(mesh.links_ids < len(bones))
        assert np.all(mesh.polygons < count)
        weights = mesh.links_weights
        assert np.all(weights.sum(axis=1) > 0)
        weights = weights / weights.sum(axis=1, keepdims=True)
        pack('i', count)
        for i in range(count):
            floats(mesh.vertices[i]); floats(mesh.normals[i]); floats(mesh.uv1[i])
            for bone_id, weight in zip(mesh.links_ids[i], weights[i]):
                pack('i', int(bone_id)); pack('f', float(weight))
        indices = mesh.polygons.flatten()
        pack('i', len(indices)); output.write(indices.astype('>i4').tobytes())
    clips = {clip.name: clip for clip in scene.animation.clips}
    selected = {}
    for state, candidates in {
        'idle': ['idle_stand', 'idle', 'stand_idle'],
        'walk': ['walk', 'run', 'walk_fwd'],
        'attack': ['attack_stand', 'attack_run', 'attack'],
        'death': ['die_stand', 'death_init', 'death'],
    }.items():
        selected[state] = next((clips[n] for n in candidates if n in clips), None)
        if selected[state] is None and state == 'death':
            del selected[state]
            continue
        if selected[state] is None:
            raise ValueError(f'{kind}: missing {state}; available: {list(clips)}')
    pack('i', len(selected))
    for state, clip in selected.items():
        string(state); pack('i', clip.frames); pack('f', clip.rate)
        for frame in range(clip.frames):
            for bone in bones:
                floats(clip.translations[frame, bone.id]); floats(clip.rotations[frame, bone.id])
    path = OUT / 'models' / (kind + '.pymt')
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(gzip.compress(output.getvalue(), mtime=0))
    print(kind, len(bones), 'bones', sum(len(m.vertices) for m in scene.meshes),
          'vertices', {s: c.name for s, c in selected.items()})


if __name__ == '__main__':
    source = Path(sys.argv[1]).resolve()
    names = ['Кабан', 'Плоть', 'Слепой пёс', 'Псевдособака', 'Снорк', 'Кровосос',
             'Химера', 'Псевдогигант', 'Тушкан', 'Кот']
    russian, english = {}, {}
    sounds = {}
    for kind, filename in MODELS.items():
        import_model(source, kind, filename)
    for kind, name in zip(MODELS, names):
        for state in ['idle', 'pain', 'death', 'attack']:
            files = sorted((source / 'sound' / kind).glob(state + '*.ogg'))
            sounds[kind + '.' + state] = {'sounds': []}
            for file in files:
                target = OUT / 'sounds' / kind / file.name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(file, target)
                sounds[kind + '.' + state]['sounds'].append(f'projecty_mutants:{kind}/{file.stem}')
        russian[f'entity.examplemod.mutant_{kind}'] = name
        russian[f'item.examplemod.mutant_{kind}_spawn_egg'] = f'Яйцо призыва: {name}'
        english[f'entity.examplemod.mutant_{kind}'] = kind.replace('_', ' ').title()
        english[f'item.examplemod.mutant_{kind}_spawn_egg'] = kind.title() + ' Spawn Egg'
        item = OUT / 'models/item' / f'mutant_{kind}_spawn_egg.json'
        # Item IDs live in Core's namespace; resource files follow those IDs.
        item = OUT.parent / 'examplemod/models/item' / item.name
        item.parent.mkdir(parents=True, exist_ok=True)
        item.write_text('{"parent":"minecraft:item/template_spawn_egg"}\n')
    for locale, data in [('ru_ru', russian), ('en_us', english)]:
        path = OUT / 'lang' / (locale + '.json')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (OUT / 'sounds.json').write_text(json.dumps(sounds, indent=2) + '\n')
