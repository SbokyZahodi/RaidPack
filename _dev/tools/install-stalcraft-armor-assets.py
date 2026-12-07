"""Install previously staged 2019 armor assets into the content module.

The staging directory must contain a completed conversion for every usable
source definition. Existing project assets are never overwritten.
"""
from __future__ import annotations

import argparse
import io
import json
import shutil
import subprocess
from pathlib import Path

from PIL import Image
from scfile.formats import MicDecoder, PngEncoder

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
# Source IDs removed from the Project Y catalog by design (see
# generate-stalcraft-armor-catalog.py); their assets are not installed.
EXCLUDED = {'25008', '25043', '25301'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Original assets/stalker directory')
    parser.add_argument('stage', type=Path, help='Completed conversion directory')
    args = parser.parse_args()
    catalog = json.loads(subprocess.check_output(
        ['node', str(ROOT / '_dev/tools/extract-stalcraft-armor.cjs'), str(args.source)], encoding='utf8'))
    mapping = json.loads((args.stage / 'catalog/mapping.json').read_text(encoding='utf8'))
    legacy_ids = set(mapping['legacy'].values())
    usable = [entry for entry in catalog
              if entry['materials'] and entry['item_id'] not in EXCLUDED]
    if len(usable) != len(legacy_ids) + len(mapping['additions']):
        raise ValueError('Generated catalog does not match usable source entries')
    baseline_icons = []
    for ident, item in mapping['legacy'].items():
        target = ASSETS / 'models/item' / ('legacy_armor_' + ident + '.json')
        original = target.read_text(encoding='utf8')
        old = 'examplemod:item/armor/' + ident
        new = 'examplemod:item/armor/sc2019_' + item
        if json.loads(original).get('textures', {}).get('layer0') != old or original.count(old) != 1:
            raise ValueError(f'Refusing to overwrite custom item model: {target}')
        baseline_icons.append((target, original.replace(old, new)))
    work = []
    for entry in usable:
        item = entry['item_id']
        asset_id = 'sc2019_' + item
        converted = args.stage / item
        model, texture = converted / 'model.obj', converted / 'texture.png'
        icon = args.source / 'textures/items' / (entry['item_texture'] + '.mic')
        if not all(path.is_file() for path in (model, texture, icon)):
            raise ValueError(f'{item}: incomplete staged model, texture or source icon')
        if not any(line.startswith('f ') for line in model.read_text(encoding='utf8').splitlines()):
            raise ValueError(f'{item}: empty model')
        with Image.open(texture) as image:
            image.verify()
        with MicDecoder(icon) as decoder:
            png = decoder.convert(PngEncoder)
        with Image.open(io.BytesIO(png)) as image:
            image.verify()
        targets = {
            'model': ASSETS / 'models/armor' / asset_id / (asset_id + '.obj'),
            'texture': ASSETS / 'textures/models/armor' / asset_id / 'texture.png',
            'icon': ASSETS / 'textures/item/armor' / (asset_id + '.png'),
        }
        if item not in legacy_ids:
            targets['item_model'] = ASSETS / 'models/item' / ('legacy_armor_' + asset_id + '.json')
        for target in targets.values():
            if target.exists():
                raise FileExistsError(f'Refusing to overwrite {target}')
        work.append((asset_id, model, texture, png, targets))
    for asset_id, model, texture, png, targets in work:
        for target in targets.values():
            target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(model, targets['model'])
        shutil.copyfile(texture, targets['texture'])
        targets['icon'].write_bytes(png)
        if 'item_model' in targets:
            targets['item_model'].write_text(json.dumps({
                'parent': 'item/generated',
                'textures': {'layer0': 'examplemod:item/armor/' + asset_id},
            }, indent=2) + '\n', encoding='utf8')
    for target, contents in baseline_icons:
        target.write_text(contents, encoding='utf8', newline='\n')
    print(f'Installed {len(work)} model/texture/icon sets; added {len(mapping["additions"])} item models.')


if __name__ == '__main__':
    main()
