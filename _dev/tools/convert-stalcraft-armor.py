"""Convert a 2019 armor mesh into the existing six-part Project Y OBJ format.

The stock sc-file OBJ exporter drops skinning. This importer assigns every
triangle to the humanoid part with the largest combined bone influence and
retains the original geometry, normals and UVs. It reads the catalog produced by
extract-stalcraft-armor.cjs and writes to a caller-supplied staging directory;
it never overwrites the game's resources. Requires sc-file, numpy and Pillow.
"""
from __future__ import annotations

import argparse
import io
import json
import math
import subprocess
from pathlib import Path

import numpy as np
from PIL import Image
from scfile.formats import DdsEncoder, McsaDecoder, OlDecoder
from scfile.options import Options

ROOT = Path(__file__).resolve().parents[2]
BONES = {
    'outer': 'body', 'torso': 'body', 'body': 'body', 'breast': 'body',
    'pelvic': 'body', 'neck': 'head', 'head': 'head',
    'left_shoulder': 'arm_l', 'left_arm': 'arm_l', 'left_arm_scaler': 'arm_l',
    'right_shoulder': 'arm_r', 'right_arm': 'arm_r', 'right_arm_scaler': 'arm_r',
    'left_leg': 'leg_l', 'left_leg_scaler': 'leg_l',
    'right_leg': 'leg_r', 'right_leg_scaler': 'leg_r',
}
PARTS = ('body', 'head', 'arm_l', 'arm_r', 'leg_l', 'leg_r')


def read_ol(path: Path) -> Image.Image:
    with OlDecoder(path) as decoder:
        data = decoder.convert(DdsEncoder)
    with Image.open(io.BytesIO(data)) as image:
        return image.convert('RGBA')


def texture_atlas(root: Path, entry: dict, meshes: list, destination: Path,
                  max_texture_size: int = 2048):
    """Create material tiles and return each material's atlas rectangle."""
    materials = entry['materials']
    names = list(dict.fromkeys(mesh.material for mesh in meshes))
    for name in names:
        if name not in materials or not materials[name]['diffuse']:
            raise ValueError(f"{entry['item_id']}: no diffuse map for material {name!r}")

    # Materials with identical rendering rules can share one atlas tile.
    material_keys = {
        name: (materials[name]['diffuse'], materials[name]['skin_mask'],
               materials[name]['alpha_transparency'], materials[name]['skin_multiplier'],
               materials[name]['base_grayscale']) for name in names
    }
    keys = list(dict.fromkeys(material_keys.values()))

    images = []
    source_root = root / 'models' / 'armor'
    skin_name = entry.get('default_skin')
    skin_path = root / 'textures' / 'armor' / f'skin_{skin_name}.ol'
    skin = read_ol(skin_path) if skin_name and skin_name != 'none' and skin_path.is_file() else None
    if skin_name and skin_name != 'none' and skin is None:
        raise ValueError(f"{entry['item_id']}: missing skin {skin_name!r}")

    for diffuse, skin_mask, alpha_transparency, multiplier, grayscale in keys:
        image = read_ol(source_root / diffuse)
        pixels = np.array(image, dtype=np.uint8)
        if skin_mask and skin is not None:
            # Match the original shader: alpha selects a mix between grayscale
            # base and the tiled skin texture, and is not body transparency.
            scale = entry.get('skin_spec', {'scale_u': 1, 'scale_v': 1})
            su, sv = scale['scale_u'], scale['scale_v']
            if su <= 0 or sv <= 0:
                raise ValueError(f"{entry['item_id']}: invalid skin scale {scale}")
            # The source shader samples fract(UV * tile_scale), so retain the
            # source's camouflage repeat instead of stretching one swatch.
            tile = skin.resize((max(1, round(image.width / su)),
                                max(1, round(image.height / sv))), Image.Resampling.BILINEAR)
            tiled = Image.new('RGBA', image.size)
            for yy in range(0, image.height, tile.height):
                for xx in range(0, image.width, tile.width):
                    tiled.paste(tile, (xx, yy))
            overlay = np.asarray(tiled, dtype=np.float32)
            rgb = pixels[:, :, :3].astype(np.float32)
            weight = pixels[:, :, 3:4].astype(np.float32) / 255.0
            gray = (rgb * np.array([0.299, 0.587, 0.114], dtype=np.float32)).sum(axis=2, keepdims=True)
            base = rgb * (1 - np.where(weight > 0, grayscale, 0)) + gray * np.where(weight > 0, grayscale, 0)
            pixels[:, :, :3] = np.clip(base * (1 - weight) + overlay[:, :, :3] * multiplier * weight,
                                      0, 255).astype(np.uint8)
        if not alpha_transparency:
            pixels[:, :, 3] = 255
        images.append(Image.fromarray(pixels))

    # All tiles are equal size; this preserves UV scale across materials.
    width = max(image.width for image in images)
    height = max(image.height for image in images)
    columns = math.ceil(math.sqrt(len(images)))
    rows = math.ceil(len(images) / columns)
    atlas = Image.new('RGBA', (width * columns, height * rows))
    rects = {}
    for index, (key, image) in enumerate(zip(keys, images)):
        x, y = index % columns, index // columns
        if image.size != (width, height):
            image = image.resize((width, height), Image.Resampling.LANCZOS)
        atlas.paste(image, (x * width, y * height))
        # Sample half a texel inside the tile to avoid atlas bleeding.
        rects[key] = ((x * width + .5) / (width * columns),
                      (y * height + .5) / (height * rows),
                      (width - 1) / (width * columns),
                      (height - 1) / (height * rows))
    if max_texture_size and max(atlas.size) > max_texture_size:
        # UVs and the normalized atlas rectangles are already final, so a
        # uniform resize keeps them valid. The half-texel inset shrinks with
        # the image but stays positive at the supported sizes.
        scale = max_texture_size / max(atlas.size)
        atlas = atlas.convert('RGBa').resize(
            (max(1, round(atlas.width * scale)), max(1, round(atlas.height * scale))),
            Image.Resampling.LANCZOS).convert('RGBA')
    atlas.save(destination, optimize=True)
    return {name: rects[key] for name, key in material_keys.items()}


def convert_model(source: Path, entry: dict, output: Path, max_texture_size: int = 2048):
    with McsaDecoder(source / 'models' / 'armor' / entry['model'], Options(skeleton=True)) as decoder:
        scene = decoder.decode().scene
    if not scene.skeleton.bones:
        raise ValueError(f"{entry['item_id']}: model has no skeleton")
    output.mkdir(parents=True, exist_ok=True)
    rects = texture_atlas(source, entry, scene.meshes, output / 'texture.png', max_texture_size)
    groups = {part: [] for part in PARTS}
    lines = [f"# Source: {entry['model']}; ID {entry['item_id']}\n"]
    offset = 1
    source_faces = 0
    for mesh in scene.meshes:
        if len(mesh.vertices) != len(mesh.links_weights) or len(mesh.uv1) != len(mesh.vertices):
            raise ValueError(f"{entry['item_id']}: missing vertex weights or UVs in {mesh.name}")
        if len(mesh.normals) != len(mesh.vertices):
            raise ValueError(f"{entry['item_id']}: missing normals in {mesh.name}")
        part_index = np.zeros((len(mesh.vertices), len(PARTS)), dtype=np.float32)
        for vertex, (ids, weights) in enumerate(zip(mesh.links_ids, mesh.links_weights)):
            for bone_id, weight in zip(ids, weights):
                if weight <= 0:
                    continue
                bone = scene.skeleton.bones[int(bone_id)].name
                if bone not in BONES:
                    raise ValueError(f"{entry['item_id']}: unmapped bone {bone!r}")
                part_index[vertex, PARTS.index(BONES[bone])] += weight
        # A handful of original meshes contain an unweighted vertex. Infer its
        # part from its adjacent triangles instead of dropping the geometry.
        pending = set(np.flatnonzero(part_index.sum(axis=1) <= 0).tolist())
        while pending:
            resolved = []
            for vertex in sorted(pending):
                adjacent = mesh.polygons[np.any(mesh.polygons == vertex, axis=1)].ravel()
                influence = part_index[adjacent].sum(axis=0)
                if influence.any():
                    part_index[vertex] = influence / influence.sum()
                    resolved.append(vertex)
            pending.difference_update(resolved)
            if pending and not resolved:
                # A disconnected wire can have no weights on its entire
                # component. Use the nearest weighted point of this mesh;
                # unreferenced vertices can safely use the torso group.
                known = np.flatnonzero(part_index.sum(axis=1) > 0)
                for vertex in sorted(pending):
                    if known.size:
                        nearest = known[np.argmin(np.sum((mesh.vertices[known] - mesh.vertices[vertex]) ** 2, axis=1))]
                        part_index[vertex] = part_index[nearest]
                    elif not np.any(mesh.polygons == vertex):
                        part_index[vertex, PARTS.index('body')] = 1
                    else:
                        raise ValueError(f"{entry['item_id']}: mesh has no weighted vertices")
                pending.clear()
        x, y, w, h = rects[mesh.material]
        lines.extend(f"v {a:.6f} {b:.6f} {c:.6f}\n" for a, b, c in mesh.vertices)
        # OBJ V is bottom-origin. The existing Project Y parser flips it.
        # A few source UVs overshoot by less than one percent. Clamp those to
        # their tile; larger repeating UVs require a different atlas strategy.
        if mesh.uv1.min() < -.01 or mesh.uv1.max() > 1.01:
            raise ValueError(f"{entry['item_id']}: repeating UVs in {mesh.name}")
        lines.extend(f"vt {x + min(1, max(0, u))*w:.6f} {1 - (y + min(1, max(0, v))*h):.6f}\n"
                     for u, v in mesh.uv1)
        lines.extend(f"vn {a:.6f} {b:.6f} {c:.6f}\n" for a, b, c in mesh.normals)
        for face in mesh.polygons:
            part = PARTS[int(part_index[face].sum(axis=0).argmax())]
            indices = [int(i) + offset for i in face]
            groups[part].append('f ' + ' '.join(f'{i}/{i}/{i}' for i in indices) + '\n')
            source_faces += 1
        offset += len(mesh.vertices)
    for part, faces in groups.items():
        if faces:
            lines.append(f'o {part}\n')
            lines.extend(faces)
    if sum(map(len, groups.values())) != source_faces or not source_faces:
        raise ValueError(f"{entry['item_id']}: incomplete mesh conversion")
    (output / 'model.obj').write_text(''.join(lines), encoding='utf8', newline='\n')
    return {part: len(faces) for part, faces in groups.items() if faces}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Original assets/stalker directory')
    parser.add_argument('output', type=Path, help='Staging output directory')
    parser.add_argument('ids', nargs='+', help='Original numeric item IDs')
    parser.add_argument('--max-texture-size', type=int, default=2048,
                        help='Cap the staged atlas at N px on the longest side (0 disables).')
    args = parser.parse_args()
    catalog = json.loads(subprocess.check_output(
        ['node', str(ROOT / '_dev/tools/extract-stalcraft-armor.cjs'), str(args.source)],
        encoding='utf8'))
    entries = {entry['item_id']: entry for entry in catalog}
    for item_id in args.ids:
        if item_id not in entries:
            raise SystemExit(f'Unknown original item ID: {item_id}')
        entry = entries[item_id]
        if not entry['materials']:
            raise SystemExit(f"Missing material library: {entry['material_source']}")
        groups = convert_model(args.source, entry, args.output / item_id, args.max_texture_size)
        print(f"{item_id}: {entry['name']}: {groups}")


if __name__ == '__main__':
    main()
