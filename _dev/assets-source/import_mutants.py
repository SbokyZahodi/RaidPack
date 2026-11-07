"""Import STALCRAFT legacy mutants. Python 3.13, sc-file==6.1.0, Pillow.

Usage: python import_mutants.py <stalcraft/modassets/assets/stalkermobs>
       [--kind boar] [--locomotion-only | --animations-only]
Runtime format: gzip, big-endian PYMT v1, skeleton, meshes, animation clips.
sc-file (MIT): https://github.com/onejeuu/sc-file
"""
import argparse
import gzip
import io
import json
import re
from pathlib import Path
import shutil
import struct
import subprocess
import sys

import numpy as np
from PIL import Image
from scfile import Options, formats
from scfile.content.models import transforms as T
from krovosos_pose import carry_arms as krovosos_carry_arms

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants'
MODELS = {'boar': 'boar', 'flesh': 'flesh', 'dog': 'dog',
          'pseudodog': 'pseudodog', 'snork': 'snork', 'krovosos': 'krovosos',
          'chimera': 'chimera', 'pseudogigant': 'pseudogigant', 'tushkan': 'tushkan', 'cat': 'cat'}


def select_clips(scene, kind):
    clips = {clip.name: clip for clip in scene.animation.clips}
    selected = {}
    for state, candidates in {
        'idle': ['idle_stand', 'idle', 'stand_idle'],
        'walk': ['walk', 'walk_fwd', 'run'],
        'run': ['run', 'run_fwd'],
        'attack': ['attack_stand', 'attack_run', 'attack'],
        'attack_move': ['attack_run'],
        'death': ['die_stand', 'death_init', 'death'],
    }.items():
        clip = next((clips[n] for n in candidates if n in clips), None)
        if clip is None:
            if state in ('death', 'attack_move'): continue
            raise ValueError(f'{kind}: missing {state}; available: {list(clips)}')
        selected[state] = clip
    return selected


def write_clip(output, state, clip, bones, kind):
    raw = state.encode('utf-8')
    output.write(struct.pack('>H', len(raw)) + raw)
    output.write(struct.pack('>if', clip.frames, clip.rate))
    translations, rotations = clip.translations, clip.rotations
    if kind in ('boar', 'krovosos'):
        # These legacy keys use passive rotations. JOML composes active local
        # rotations: invert each quaternion, not just the pelvis orientation.
        # Keep the original root: a separate 180-degree fix reverses the face
        # and makes idle/walk disagree with run and moving attacks.
        rotations = rotations.copy()
        rotations[..., :3] *= -1
    if kind == 'krovosos':
        rotations = krovosos_carry_arms(translations, rotations, bones, state)
    for frame in range(clip.frames):
        for bone in bones:
            values = np.concatenate((translations[frame, bone.id], rotations[frame, bone.id]))
            assert np.isfinite(values).all()
            output.write(np.asarray(values, dtype='>f4').tobytes())


def update_locomotion(kind, scene, all_clips=False):
    """Update clips without rewriting existing meshes or textures; rebuild the corpse rig after all_clips."""
    path = OUT / 'models' / (kind + '.pymt')
    raw = gzip.decompress(path.read_bytes())
    data = io.BytesIO(raw)
    def integer(): return struct.unpack('>i', data.read(4))[0]
    def string(): return data.read(struct.unpack('>H', data.read(2))[0]).decode('utf-8')
    assert data.read(4) == b'PYMT' and integer() == 1
    count = integer()
    assert count == len(scene.skeleton.bones), f'{kind}: skeleton count changed'
    inverse = T.inverse_bind_matrices(scene.skeleton, transpose=True)
    for bone, matrix in zip(scene.skeleton.bones, inverse):
        assert integer() == bone.parent_id, f'{kind}: skeleton parent changed'
        original = np.frombuffer(data.read(64), dtype='>f4').reshape(np.asarray(matrix).shape)
        assert np.allclose(original, matrix, atol=1e-5), f'{kind}: bind pose changed'
    for _ in range(integer()):
        string()
        data.seek(integer() * 64, 1)
        data.seek(integer() * 4, 1)
    prefix = raw[:data.tell()]
    existing = {}
    for _ in range(integer()):
        start = data.tell()
        state = string()
        frames = integer()
        data.read(4)
        data.seek(frames * count * 28, 1)
        existing[state] = raw[start:data.tell()]
    assert data.tell() == len(raw)
    selected = select_clips(scene, kind)
    added = {state: clip for state, clip in selected.items()
             if all_clips or state in ('run', 'attack_move')}
    for state, clip in added.items():
        output = io.BytesIO()
        write_clip(output, state, clip, scene.skeleton.bones, kind)
        existing[state] = output.getvalue()
    path.write_bytes(gzip.compress(prefix + struct.pack('>i', len(existing))
                                   + b''.join(existing.values()), mtime=0))
    print(kind, 'updated clips:', {s: c.name for s, c in added.items()})


def import_model(source, kind, filename, locomotion_only=False, animations_only=False):
    folder = source / 'models' / kind
    with formats.mcsa.McsaDecoder(folder / (filename + '.mcsa'),
                                  options=Options(skeleton=True, animation=True)) as decoder:
        # Convert the bind skeleton to local coordinates. The earlier export
        # uses absolute local keys; the 2019 snork uses deltas (handled below).
        scene = T.skeleton_to_local(decoder.decode().scene)
    if kind == 'snork' and all(np.median(np.linalg.norm(c.translations[:, 1:], axis=-1)) < 1e-6
                               for c in scene.animation.clips):
        # The 2019 snork stores translation DELTAS, including the pelvis.
        # The older export stored absolute local offsets. Restore the bind
        # offsets once; keep the source rotations and authored motion intact.
        offsets = np.array([b.position for b in scene.skeleton.bones])
        for clip in scene.animation.clips:
            clip.translations = clip.translations + offsets
    if locomotion_only or animations_only:
        update_locomotion(kind, scene, all_clips=animations_only)
        return
    bones = scene.skeleton.bones
    assert bones and all(b.parent_id < b.id for b in bones)
    materials = {}
    material_file = {'dog': 'brown', 'cat': 'gray'}.get(kind, filename)
    material_path = folder / (material_file + '.mcmtl')
    if material_path.exists():
        material_text = material_path.read_text(encoding='utf-8')
    else:
        material_text = subprocess.check_output([
            'node', str(ROOT / '_dev/tools/decode-stalcraft-2019.cjs'),
            str(folder / (material_file + '.mcxd'))]).decode('utf-8')
        material_text = re.sub(r'^.*?(?=newmtl\s)', '', material_text, count=1, flags=re.S)
    for line in material_text.splitlines():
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
    selected = select_clips(scene, kind)
    pack('i', len(selected))
    for state, clip in selected.items():
        write_clip(output, state, clip, bones, kind)
    path = OUT / 'models' / (kind + '.pymt')
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(gzip.compress(output.getvalue(), mtime=0))
    print(kind, len(bones), 'bones', sum(len(m.vertices) for m in scene.meshes),
          'vertices', {s: c.name for s, c in selected.items()})


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('--kind', choices=MODELS)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--locomotion-only', action='store_true')
    mode.add_argument('--animations-only', action='store_true')
    args = parser.parse_args()
    source = args.source.resolve()
    models = {args.kind: MODELS[args.kind]} if args.kind else MODELS
    if args.kind or args.locomotion_only or args.animations_only:
        for kind, filename in models.items():
            import_model(source, kind, filename, locomotion_only=args.locomotion_only,
                         animations_only=args.animations_only)
        sys.exit(0)
    names = ['Кабан', 'Плоть', 'Слепой пёс', 'Псевдособака', 'Снорк', 'Кровосос',
             'Химера', 'Псевдогигант', 'Тушкан', 'Кот']
    russian, english = {}, {}
    sounds = {}
    for kind, filename in models.items():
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
