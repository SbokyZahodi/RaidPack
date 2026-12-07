"""Package a standalone UI sketch with the installed TaCZ model, without starting the game."""
from pathlib import Path
import base64
import json
import os
import re

HERE = Path(__file__).resolve().parent
ASSETS = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft/tacz/tacz_default_gun/assets/tacz'


def resource(path, kind):
    namespace, name = path.split(':', 1)
    if namespace != 'tacz':
        raise ValueError(path)
    return ASSETS / kind / (name + ('.json' if kind != 'textures' else '.png'))


def data_url(path):
    return 'data:image/png;base64,' + base64.b64encode(path.read_bytes()).decode('ascii')


def read_json(path):
    text = path.read_text(encoding='utf-8')
    # TaCZ display files permit comments; retain quoted strings verbatim.
    text = re.sub(r'("(?:\\.|[^"\\])*")|//[^\r\n]*|/\*.*?\*/', lambda match: match.group(1) or '', text, flags=re.S)
    text = re.sub(r',\s*([}\]])', r'\1', text)
    return json.loads(text)


display = read_json(ASSETS / 'display/guns/hk416d_display.json')
gun_geometry = read_json(resource(display['model'], 'geo_models'))['minecraft:geometry'][0]
models = [{'geometry': gun_geometry, 'texture': data_url(resource(display['texture'], 'textures')), 'offset': [0, 0, 0], 'rotation': [0, 0, 0], 'gun': True}]
icons = {}
for part, anchor in [('scope_acog_ta31', 'scope_pos'), ('grip_vertical_military', 'grip_pos'), ('stock_moe', 'stock_pos'), ('laser_compact', 'laser_pos'), ('muzzle_brake_pioneer', 'muzzle_pos')]:
    attachment_display_path = ASSETS / f'display/attachments/{part}_display.json'
    if not attachment_display_path.exists():
        continue
    attachment = read_json(attachment_display_path)
    pivot = next(b for b in gun_geometry['bones'] if b['name'] == anchor)
    models.append({'geometry': read_json(resource(attachment['model'], 'geo_models'))['minecraft:geometry'][0], 'texture': data_url(resource(attachment['texture'], 'textures')), 'offset': pivot['pivot'], 'rotation': pivot.get('rotation', [0, 0, 0]), 'gun': False})
    icons[part] = data_url(resource(attachment['slot'], 'textures'))
for i in (1, 2, 3):
    icons[f'extended_mag_{i}'] = data_url(ASSETS / f'textures/attachment/slot/extended_mag_{i}.png')

source = (HERE / 'weapon-template.html').read_text(encoding='utf-8')
source = source.replace('__MODEL_DATA__', json.dumps(models, separators=(',', ':')))
source = source.replace('__ICON_DATA__', json.dumps(icons, separators=(',', ':')))
source = source.replace('__BACKDROP__', data_url(HERE / 'armor-workshop.png'))
(HERE / 'weapon-mockup.html').write_text(source, encoding='utf-8')
print(f'Packaged {len(models)} models; {len(icons)} icons; output: {HERE / "weapon-mockup.html"}')
