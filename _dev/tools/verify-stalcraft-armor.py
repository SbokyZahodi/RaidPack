"""Check every staged/imported suit against its original mesh, without Minecraft."""
from __future__ import annotations

import argparse
import collections
import hashlib
import json
import subprocess
from pathlib import Path

import numpy as np
from PIL import Image
from scfile.formats import McsaDecoder, MicDecoder, PngEncoder
from scfile.options import Options

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
PARTS = {'body', 'head', 'arm_l', 'arm_r', 'leg_l', 'leg_r'}


def digest(path: Path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').digest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path)
    parser.add_argument('stage', type=Path)
    parser.add_argument('--installed', action='store_true')
    args = parser.parse_args()
    catalog = json.loads(subprocess.check_output(
        ['node', str(ROOT / '_dev/tools/extract-stalcraft-armor.cjs'), str(args.source)], encoding='utf8'))
    mapping = json.loads((args.stage / 'catalog/mapping.json').read_text(encoding='utf8'))
    expected = set(mapping['legacy'].values()) | {item['id'] for item in mapping['additions']}
    actual = {item['item_id'] for item in catalog if item['materials']}
    if expected != actual:
        raise ValueError(f'Catalog mismatch: missing {actual - expected}; extra {expected - actual}')

    cache = {}
    checked_faces = 0
    for entry in catalog:
        item = entry['item_id']
        if item not in expected:
            continue
        source = args.source / 'models/armor' / entry['model']
        if source not in cache:
            with McsaDecoder(source, Options(skeleton=True)) as decoder:
                cache[source] = decoder.decode().scene
        scene = cache[source]
        vertices = np.concatenate([m.vertices for m in scene.meshes])
        normals = np.concatenate([m.normals for m in scene.meshes])
        source_faces = collections.Counter()
        offset = 1
        for mesh in scene.meshes:
            source_faces.update(tuple(int(i) + offset for i in face) for face in mesh.polygons)
            offset += len(mesh.vertices)

        model = args.stage / item / 'model.obj'
        texture = args.stage / item / 'texture.png'
        found_vertices, found_normals, found_uv, faces = [], [], [], collections.Counter()
        current_part = None
        with model.open(encoding='utf8') as stream:
            for line in stream:
                fields = line.split()
                if not fields:
                    continue
                if fields[0] == 'v': found_vertices.append([float(v) for v in fields[1:4]])
                elif fields[0] == 'vn': found_normals.append([float(v) for v in fields[1:4]])
                elif fields[0] == 'vt': found_uv.append([float(v) for v in fields[1:3]])
                elif fields[0] == 'o': current_part = fields[1]
                elif fields[0] == 'f':
                    if current_part not in PARTS or len(fields) != 4:
                        raise ValueError(f'{item}: unsupported face group or polygon')
                    corners = [tuple(map(int, value.split('/'))) for value in fields[1:]]
                    if any(len(corner) != 3 or corner[0] != corner[1] or corner[0] != corner[2]
                           or not 1 <= corner[0] <= len(vertices) for corner in corners):
                        raise ValueError(f'{item}: invalid face indices')
                    faces[tuple(corner[0] for corner in corners)] += 1
        if faces != source_faces:
            raise ValueError(f'{item}: original and converted faces differ')
        if len(found_vertices) != len(vertices) or not np.allclose(found_vertices, vertices, atol=1e-6):
            raise ValueError(f'{item}: converted vertex positions differ')
        if len(found_normals) != len(normals) or not np.allclose(found_normals, normals, atol=1e-6):
            raise ValueError(f'{item}: converted normals differ')
        if len(found_uv) != len(vertices) or not np.isfinite(found_uv).all() or np.min(found_uv) < 0 or np.max(found_uv) > 1:
            raise ValueError(f'{item}: invalid atlas UVs')
        with Image.open(texture) as image:
            if image.width > 8192 or image.height > 8192:
                raise ValueError(f'{item}: unusually large texture atlas {image.size}')
            image.verify()
        if args.installed:
            asset_id = 'sc2019_' + item
            for staged, installed in ((model, ASSETS / 'models/armor' / asset_id / (asset_id + '.obj')),
                                      (texture, ASSETS / 'textures/models/armor' / asset_id / 'texture.png')):
                if not installed.is_file() or digest(staged) != digest(installed):
                    raise ValueError(f'{item}: installed resource differs: {installed}')
            icon = ASSETS / 'textures/item/armor' / (asset_id + '.png')
            original_icon = args.source / 'textures/items' / (entry['item_texture'] + '.mic')
            with MicDecoder(original_icon) as decoder:
                png = decoder.convert(PngEncoder)
            if not icon.is_file() or icon.read_bytes() != png:
                raise ValueError(f'{item}: item icon differs from source')
            if item not in mapping['legacy'].values():
                item_model = ASSETS / 'models/item' / ('legacy_armor_' + asset_id + '.json')
                if not item_model.is_file() or json.loads(item_model.read_text(encoding='utf8'))['textures']['layer0'] != 'examplemod:item/armor/' + asset_id:
                    raise ValueError(f'{item}: inventory model missing or uses wrong icon')
            for legacy_id, original_id in mapping['legacy'].items():
                if item == original_id:
                    path = ASSETS / 'models/item' / ('legacy_armor_' + legacy_id + '.json')
                    if json.loads(path.read_text(encoding='utf8'))['textures']['layer0'] != 'examplemod:item/armor/' + asset_id:
                        raise ValueError(f'{item}: old item points at the wrong icon')
        checked_faces += sum(faces.values())
    print(f'Verified {len(expected)} suits, {len(cache)} source meshes and {checked_faces} faces; installed={args.installed}.')


if __name__ == '__main__':
    main()
