"""Offline composition preview. Reads real project art/models and Java layout; never starts Minecraft."""
from pathlib import Path
import base64
import json
import os
import re
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'


def image_url(path):
    return 'data:image/png;base64,' + base64.b64encode(path.read_bytes()).decode('ascii')


def armor_mesh():
    vertices, uvs, normals, data = [], [], [], []
    for line in (ASSETS / 'models/armor/sc2019_25075/sc2019_25075.obj').read_text().splitlines():
        fields = line.split()
        if not fields:
            continue
        if fields[0] == 'v':
            vertices.append(list(map(float, fields[1:4])))
        elif fields[0] == 'vt':
            uvs.append(list(map(float, fields[1:3])))
        elif fields[0] == 'vn':
            normals.append(list(map(float, fields[1:4])))
        elif fields[0] == 'f':
            face = [tuple(map(int, p.split('/'))) for p in fields[1:]]
            for i in range(1, len(face) - 1):
                for vi, ti, ni in (face[0], face[i], face[i + 1]):
                    uv = uvs[ti - 1]
                    data.extend(vertices[vi - 1] + [uv[0], 1 - uv[1]] + normals[ni - 1])
    return data


layout = (ROOT / 'mods/10-project-y-hideout/src/main/java/com/example/examplemod/hideout/client/WorkshopLayout.java').read_text(encoding='utf-8')
constants = {key: int(value) for key, value in re.findall(r'public static final int (\w+) = (\d+);', layout)}
old = HERE.parent / 'workshop-progression-2026-11-14'
gun_html = (old / 'weapon-mockup.html').read_text(encoding='utf-8')
models = json.loads(re.search(r'const MODELS=(.*?);\nconst ICONS=', gun_html, re.S).group(1))
icons = json.loads(re.search(r'const ICONS=(.*?);\nfor\(', gun_html, re.S).group(1))
gun_engine = (old / 'weapon-template.html').read_text(encoding='utf-8')
gun_engine = gun_engine[gun_engine.index('const rad='):gun_engine.index('render().catch')]
gun_engine = gun_engine.replace("async function render(){const canvas=document.getElementById('gun'),gl=", "async function renderGun(canvas,models){const gl=")
gun_engine = gun_engine.replace('MODELS', 'models')
gun_engine = gun_engine.replace("console.log('TaCZ preview rendered',models.length,'models')", "console.log('Offline TaCZ model rendered',models.length,'models')")
pack = Path(os.environ['APPDATA']) / 'PrismLauncher/instances/Project Y - TaCZ/minecraft/tacz/tacz_default_gun/assets/tacz'
variants = [{'name': 'HK416D', 'place': 'Основное', 'models': models}]
for ident, name, place in [('mk23', 'MK23', 'Второе'), ('ak47', 'АК-47', 'Рюкзак')]:
    file = pack / f'display/guns/{ident}_display.json'
    if not file.exists():
        continue
    def read_json(path):
        source = path.read_text(encoding='utf-8')
        source = re.sub(r'("(?:\\.|[^"\\])*")|//[^\r\n]*|/\*.*?\*/', lambda m: m.group(1) or '', source, flags=re.S)
        return json.loads(re.sub(r',\s*([}\]])', r'\1', source))
    display = read_json(file)
    geometry = read_json(pack / ('geo_models/' + display['model'].split(':', 1)[1] + '.json'))['minecraft:geometry'][0]
    texture = image_url(pack / ('textures/' + display['texture'].split(':', 1)[1] + '.png'))
    variants.append({'name': name, 'place': place, 'models': [{'geometry': geometry, 'texture': texture, 'offset': [0, 0, 0], 'rotation': [0, 0, 0], 'gun': True}]})

source = (HERE / 'preview-template.html').read_text(encoding='utf-8')
values = {
    '__LAYOUT__': json.dumps(constants),
    '__ATLAS__': image_url(HERE / 'node-atlas.png'),
    '__MATERIAL__': image_url(ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/inventory/field_panel.png'),
    '__BACKDROP__': image_url(old / 'armor-workshop.png'),
    '__ARMOR_MESH__': json.dumps(armor_mesh(), separators=(',', ':')),
    '__ARMOR_TEXTURE__': image_url(ASSETS / 'textures/models/armor/sc2019_25075/texture.png'),
    '__GUN_VARIANTS__': json.dumps(variants, separators=(',', ':')),
    '__ICONS__': json.dumps(icons, separators=(',', ':')),
    '__GUN_ENGINE__': gun_engine,
}
for key, value in values.items():
    source = source.replace(key, value)
if '--weapon' in sys.argv:
    source = source.replace('drawTree();updateStats();renderArmor().catch(console.error);', 'drawTree();updateStats();renderArmor().catch(console.error);showView(true);')
target = HERE / 'preview.html'
target.write_text(source, encoding='utf-8')
print(f'{target}: {target.stat().st_size:,} bytes; weapon fixtures: {[v["name"] for v in variants]}')
