#!/usr/bin/env python3
"""Import the original StalCraft knife, retaining a documented handle anchor.

Usage: py -3 _dev/tools/bake-skinning-knife.py --reference <stalcraft_pre folder>
Requires the same sc-file/Pillow dependencies as bake-artefact-obj.py.
"""
import argparse
import importlib.util
import json
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--reference', type=Path, required=True)
    args = parser.parse_args()
    source = args.reference / 'stalcraft/modassets/assets/stalker/models'
    spec = importlib.util.spec_from_file_location('artefact_baker', Path(__file__).with_name('bake-artefact-obj.py'))
    baker = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(baker)
    # The imported blade points +Y, thickness is X. The grip is at source (0,-.15,0).
    # Keep the source's metre scale: 0.509 m long before the renderer's .70 scale.
    baker.TARGET_SIZE = .509171
    mesh = RES / 'models/item/tools/skinning_knife.obj'
    texture = RES / 'textures/models/tools/skinning_knife.png'
    with tempfile.TemporaryDirectory(prefix='projecty-knife-') as temp:
        stage = Path(temp)
        baker.run_scfile([source/'knife.mcsa', source/'knife.ol'], stage)
        stats = baker.bake_obj(next(stage.rglob('*.obj')), mesh)
        if stats['materials'] != ['Material']:
            raise ValueError(f'Unexpected knife materials/UVs: {stats}')
        baker.write_mtl(mesh.with_suffix('.mtl'), ['Material'], 'examplemod:models/tools/skinning_knife')
        texture.parent.mkdir(parents=True, exist_ok=True)
        baker.dds_to_png(next(stage.rglob('*.dds')), texture, tiles=stats['texture_tiles'])
    mesh.with_suffix('.json').write_text(json.dumps({
        'loader': 'forge:obj', 'model': 'examplemod:models/item/tools/skinning_knife.obj',
        'flip_v': True, 'automatic_culling': False, 'render_type': 'minecraft:cutout',
        'textures': {'particle': 'examplemod:models/tools/skinning_knife'}
    }, indent=2)+'\n', encoding='utf-8')
    print(f'Imported StalCraft knife: {stats["verts"]} vertices, {stats["tris_out"]} triangles')


if __name__ == '__main__':
    main()
