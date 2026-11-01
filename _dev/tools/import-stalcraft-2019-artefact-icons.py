"""Import 2019 icons using source definition IDs, never guessed ordering."""
import argparse
import json
from pathlib import Path

from scfile.formats import MicDecoder, PngEncoder

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MANIFEST = ROOT / '_dev/assets-source/items/stalcraft-2019-artefacts.json'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='2019 modassets/assets/stalker directory')
    args = parser.parse_args()
    rows = json.loads(MANIFEST.read_text(encoding='utf8'))
    for row in rows:
        source = args.source / 'textures/items' / (row['icon'] + '.mic')
        with MicDecoder(source) as decoder:
            png = decoder.convert(PngEncoder)
        icon = ASSETS / 'textures/item/artefact' / (row['id'] + '.png')
        icon.parent.mkdir(parents=True, exist_ok=True)
        icon.write_bytes(png)
        item = ASSETS / 'models/item' / ('artefact_' + row['id'] + '.json')
        item.write_text(json.dumps({'parent': 'minecraft:item/generated', 'textures': {
            'layer0': 'examplemod:item/artefact/' + row['id']}}, indent=2) + '\n', encoding='utf8')
    print(f'Imported {len(rows)} icons from source definitions.')


if __name__ == '__main__':
    main()
