"""Import authored STALCRAFT 2019 mutants. Python 3.13, sc-file==6.1.0, Pillow.

Usage: python import_mutants.py <stalcraft/modassets/assets/stalkermobs>
       [--kind boar | --models-only]
Runtime format: gzip, big-endian PYMT v1, skeleton, meshes, animation clips.
sc-file (MIT): https://github.com/onejeuu/sc-file
"""
import argparse
import gzip
import hashlib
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

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'mods/05-project-y-content/src/main/resources/assets/projecty_mutants'
MODELS = {'boar': 'boar', 'flesh': 'flesh', 'dog': 'dog',
          'pseudodog': 'pseudodog', 'snork': 'snork', 'krovosos': 'krovosos',
          'chimera': 'chimera', 'pseudogigant': 'pseudogigant', 'tushkan': 'tushkan', 'cat': 'cat'}
NAMES = {'boar': 'Кабан', 'flesh': 'Плоть', 'dog': 'Слепой пёс', 'pseudodog': 'Псевдособака',
         'snork': 'Снорк', 'krovosos': 'Кровосос', 'chimera': 'Химера',
         'pseudogigant': 'Псевдогигант', 'tushkan': 'Тушкан', 'cat': 'Кот'}
ARCHIVE = Path(__file__).resolve().parent / 'entities/stalcraft-2019-mutants'


def load_scene(folder, filename):
    with formats.mcsa.McsaDecoder(folder / (filename + '.mcsa'),
                                  options=Options(skeleton=True, animation=True)) as decoder:
        scene = T.skeleton_to_local(decoder.decode().scene)
    # All selected gameplay clips use delta-local positions, including the root.
    # Inspect these clips only: unused injured clips move many non-root bones.
    # Do not apply the old build's passive-quaternion or procedural pose fixes.
    selected = select_clips(scene, filename)
    if not all(np.median(np.linalg.norm(clip.translations[:, 1:], axis=-1)) < 1e-6
               for clip in selected.values()):
        raise ValueError(f'{filename}: expected STALCRAFT 2019 delta-local animation keys')
    offsets = np.array([bone.position for bone in scene.skeleton.bones])
    for clip in scene.animation.clips:
        clip.translations = clip.translations + offsets
    return scene


def load_materials(folder, kind, filename):
    material_file = {'dog': 'brown', 'cat': 'gray'}.get(kind, filename)
    material_path = folder / (material_file + '.mcxd')
    material_text = subprocess.check_output([
        'node', str(ROOT / '_dev/tools/decode-stalcraft-2019.cjs'),
        str(material_path)]).decode('utf-8')
    material_text = re.sub(r'^.*?(?=newmtl\s)', '', material_text, count=1, flags=re.S)
    materials = {}
    for line in material_text.splitlines():
        line = line.strip()
        if line.startswith('newmtl '):
            material = line[7:]
        elif line.startswith('diffuse map '):
            materials[material] = Path(line[12:]).stem
    return material_path, materials


def locomotion_stride(scene, kind, clip):
    """Estimate a full loop's travel from low, backward-moving source contacts.

    Keep the source keys intact. This affects only runtime playback against
    distance travelled, in unscaled model units. Long clips include all steps.
    """
    from verify_mutants import world_positions
    bones = scene.skeleton.bones
    names = ('bip01_l_foot', 'bip01_r_foot', 'bip01_l_hand', 'bip01_r_hand')
    if kind == 'snork':
        names = ('bip01_l_hand', 'bip01_r_hand')
    elif kind == 'krovosos':
        names = ('bip01_l_toe1', 'bip01_r_toe1')
    elif kind == 'pseudogigant':
        names = ('bip01_l_foot', 'bip01_r_foot')
    contacts = [b.id for b in bones if b.name in names]
    parents = [b.parent_id for b in bones]
    poses = np.array([world_positions(parents, np.concatenate((t, r), axis=-1))
                      for t, r in zip(clip.translations, clip.rotations)])
    strides = []
    for bone in contacts:
        height = poses[:, bone, 1]
        dz = np.diff(poses[:, bone, 2])
        planted = dz[(height[:-1] <= np.percentile(height, 35)) & (dz < -.001)]
        if len(planted):
            strides.append(float(-np.median(planted) * (clip.frames - 1)))
    if not strides:
        raise ValueError(f'{kind}/{clip.name}: no forward support contacts')
    return round(float(np.median(strides)), 6)


def archive_sources(source, kind, filename, scene, selected, material_path, materials):
    """Keep the exact import inputs and hashes so the export is reproducible."""
    paths = [source / 'models' / kind / (filename + '.mcsa'), material_path,
             source / 'configs' / ('base_' + kind + '.smm')]
    paths.extend(source / 'models' / kind / (name + '.ol') for name in sorted(set(materials.values())))
    hashes = {}
    for path in paths:
        relative = path.relative_to(source)
        target = ARCHIVE / 'sources' / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        if path.resolve() != target.resolve():
            shutil.copyfile(path, target)
        hashes[relative.as_posix()] = hashlib.sha256(path.read_bytes()).hexdigest()
    manifest_path = ARCHIVE / 'manifest.json'
    manifest = json.loads(manifest_path.read_text(encoding='utf-8')) if manifest_path.exists() else {
        'build': 'STALCRAFT 2019', 'translationSpace': 'delta-local',
        'rotationSpace': 'active-local-xyzw', 'models': {}}
    build_id = source.parents[2] / 'version'
    if build_id.is_file():
        manifest['sourceBuildId'] = build_id.read_text(encoding='utf-8').strip()
    manifest['models'][kind] = {
        'model': f'models/{kind}/{filename}.mcsa',
        'material': material_path.relative_to(source).as_posix(),
        'materials': materials, 'bones': len(scene.skeleton.bones),
        'vertices': sum(len(m.vertices) for m in scene.meshes),
        'clips': {state: {'source': clip.name, 'frames': clip.frames, 'rate': clip.rate}
                  for state, clip in selected.items()},
        'files': hashes,
        'locomotion': json.loads((OUT / 'models' / (kind + '.locomotion.json')).read_text()),
        'runtimeSha256': hashlib.sha256((OUT / 'models' / (kind + '.pymt')).read_bytes()).hexdigest()}
    manifest_path.write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')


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
    if kind == 'pseudogigant':
        selected['slam'] = clips['kick']
    return selected


def write_clip(output, state, clip, bones, kind):
    raw = state.encode('utf-8')
    output.write(struct.pack('>H', len(raw)) + raw)
    output.write(struct.pack('>if', clip.frames, clip.rate))
    translations, rotations = clip.translations, clip.rotations
    for frame in range(clip.frames):
        for bone in bones:
            values = np.concatenate((translations[frame, bone.id], rotations[frame, bone.id]))
            assert np.isfinite(values).all()
            output.write(np.asarray(values, dtype='>f4').tobytes())


def import_model(source, kind, filename):
    folder = source / 'models' / kind
    scene = load_scene(folder, filename)
    bones = scene.skeleton.bones
    assert bones and all(b.parent_id < b.id for b in bones)
    material_path, materials = load_materials(folder, kind, filename)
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
    strides = {state + 'Stride': locomotion_stride(scene, kind, selected[state])
               for state in ('walk', 'run')}
    path.with_suffix('.locomotion.json').write_text(json.dumps(strides, indent=2) + '\n')
    archive_sources(source, kind, filename, scene, selected, material_path, materials)
    print(kind, len(bones), 'bones', sum(len(m.vertices) for m in scene.meshes),
          'vertices', {s: c.name for s, c in selected.items()})


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('--kind', choices=MODELS,
                        help='Import one kind completely: model, clips, sounds, names and egg')
    parser.add_argument('--models-only', action='store_true',
                        help='Import models/textures/clips without changing sounds, eggs or names')
    args = parser.parse_args()
    source = args.source.resolve()
    kinds = [args.kind] if args.kind else list(MODELS)
    for kind in kinds:
        import_model(source, kind, MODELS[kind])
    if args.models_only:
        sys.exit(0)

    sounds_path = OUT / 'sounds.json'
    sounds = json.loads(sounds_path.read_text()) if args.kind and sounds_path.is_file() else {}
    russian, english = {}, {}
    if args.kind:
        for locale, data in [('ru_ru', russian), ('en_us', english)]:
            path = OUT / 'lang' / (locale + '.json')
            if path.is_file():
                data.update(json.loads(path.read_text(encoding='utf-8')))
    for kind in kinds:
        for state in ['idle', 'pain', 'death', 'attack']:
            files = sorted((source / 'sound' / kind).glob(state + '*.ogg'))
            sounds[kind + '.' + state] = {'sounds': []}
            for file in files:
                target = OUT / 'sounds' / kind / file.name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(file, target)
                sounds[kind + '.' + state]['sounds'].append(f'projecty_mutants:{kind}/{file.stem}')
        name = NAMES[kind]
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
    ordered = {}
    for kind in MODELS:
        for state in ['idle', 'pain', 'death', 'attack']:
            key = kind + '.' + state
            if key in sounds:
                ordered[key] = sounds[key]
    sounds_path.write_text(json.dumps(ordered, indent=2) + '\n')
