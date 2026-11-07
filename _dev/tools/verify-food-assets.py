"""Offline resource validation; never starts Minecraft or renders game UI."""
from pathlib import Path
import json
import math
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
EXPECTED = {'bread', 'bread_bite1', 'bread_bite2', 'sausage', 'sausage_bite1', 'sausage_bite2',
            'stew', 'stew_open', 'stew_lid', 'stew_spoon', 'stew_spoon_full', 'energy', 'energy_open', 'energy_lid',
            'corn', 'corn_open', 'corn_lid', 'corn_spoon', 'corn_spoon_full',
            'chocolate', 'chocolate_bite1', 'chocolate_bite2',
            'protein_bar', 'protein_bar_bite1', 'protein_bar_bite2',
            'hearty', 'hearty_spoon', 'hearty_spoon_full', 'porridge', 'porridge_spoon', 'porridge_spoon_full', 'tea',
            'synthetic', 'synthetic_open', 'synthetic_lid'}
assert {p.stem for p in MODELS.glob('*.json')} == EXPECTED
materials = set()
for line in '\n'.join(path.read_text() for path in MODELS.glob('*.mtl')).splitlines():
    if line.startswith('newmtl '): materials.add(line.split()[1])
    if line.startswith('map_Kd '):
        namespace, resource = line.split()[1].split(':')
        assert namespace == 'examplemod'
        with Image.open(ASSETS / 'textures' / (resource + '.png')) as texture:
            assert texture.size == (256, 256)
            assert texture.mode == 'RGB'
            texture.verify()

faces = 0
for name in sorted(EXPECTED):
    config = json.loads((MODELS / (name + '.json')).read_text())
    assert config['loader'] == 'forge:obj'
    assert config['model'] == f'examplemod:models/item/food/{name}.obj'
    vertices, uvs, normals = [], [], []
    for line in (MODELS / (name + '.obj')).read_text().splitlines():
        parts = line.split()
        if not parts: continue
        kind = parts[0]
        if kind in ('v', 'vt', 'vn'):
            value = tuple(float(x) for x in parts[1:])
            assert all(math.isfinite(x) for x in value)
            {'v':vertices, 'vt':uvs, 'vn':normals}[kind].append(value)
        elif kind == 'usemtl': assert parts[1] in materials
        elif kind == 'mtllib': assert (MODELS / parts[1]).is_file()
        elif kind == 'f':
            assert len(parts) in (4,5)
            p = []
            for ref in parts[1:]:
                v, uv, normal = [int(x)-1 for x in ref.split('/')]
                assert 0 <= v < len(vertices) and 0 <= uv < len(uvs) and 0 <= normal < len(normals)
                assert all(0 <= x <= 1 for x in uvs[uv])
                assert abs(sum(x*x for x in normals[normal])-1) < 1e-4
                p.append(vertices[v])
            a = [p[1][i]-p[0][i] for i in range(3)]
            b = [p[2][i]-p[0][i] for i in range(3)]
            cross = [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]
            assert sum(x*x for x in cross) > 1e-14, (name, 'degenerate face')
            assert sum(cross[i]*normals[normal][i] for i in range(3)) > 0, (name, 'inverted normal')
            faces += 1
    assert vertices and all(-.1 <= x <= 1.1 for v in vertices for x in v)
atlas = json.loads((ASSETS.parent / 'minecraft/atlases/blocks.json').read_text(encoding='utf-8'))
assert {'type': 'minecraft:directory', 'source': 'models/food', 'prefix': 'models/food/'} in atlas['sources']
core = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds.json'
sounds = json.loads(core.read_text(encoding='utf-8'))
for name, clip in (('food_bread', 'bread'), ('food_sausage', 'sausage'), ('food_stew', 'stew'),
                   ('food_energy', 'energy'), ('food_synthetic', 'synthetic'),
                   ('food_porridge', 'porridge'), ('food_tea', 'tea')):
    assert sounds[name]['sounds'] == [f'examplemod:food/{clip}']
    ogg = ASSETS / 'sounds/food' / f'{clip}.ogg'
    assert ogg.is_file() and ogg.stat().st_size > 1000
# The energy can is a standalone item: the held/frame/ground mesh is the OBJ
# above, while the flat GUI icon borrows the adapted pack's milk-bucket slot
# (STALKER packs replace that slot with a rendered energy-can icon).
energy_model = json.loads((ASSETS / 'models/item/energy_drink.json').read_text(encoding='utf-8'))
assert energy_model == {'parent': 'minecraft:item/generated',
                        'textures': {'layer0': 'minecraft:item/milk_bucket'}}
lang_root = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/lang'
for locale in ('ru_ru', 'en_us'):
    lang = json.loads((lang_root / f'{locale}.json').read_text(encoding='utf-8'))
    assert lang['item.examplemod.energy_drink']
    assert lang['item.examplemod.energy_drink.description']
    assert lang['item.examplemod.synthetic'] and lang['item.examplemod.synthetic.description']
    assert lang['item.examplemod.synthetic.free_hand']
    for item in ('trail_breakfast', 'hearty_stew', 'mushroom_buckwheat', 'berry_tea'):
        assert lang[f'item.examplemod.{item}'] and lang[f'item.examplemod.{item}.description']
        model = json.loads((ASSETS / f'models/item/{item}.json').read_text())
        assert model['textures']['layer0'] == f'examplemod:item/{item}'
        with Image.open(ASSETS / f'textures/item/{item}.png') as icon:
            assert icon.size == (128,128) and icon.mode == 'RGBA'
            assert icon.getchannel('A').getextrema() == (0,255)
    for effect in ('meal_trail','meal_hearty','meal_endurance','meal_recovery'):
        assert lang[f'effect.examplemod.{effect}']
        with Image.open(ASSETS / f'textures/mob_effect/{effect}.png') as icon:
            assert icon.size == (32,32) and icon.mode == 'RGBA'
            assert icon.getchannel('A').getextrema() == (0,255)
presentation = (ROOT / 'mods/05-project-y-content/src/main/java/com/example/examplemod/content/food/'
                'FoodPresentation.java').read_text(encoding='utf-8')
assert 'ENERGY("examplemod:energy_drink"' in presentation
assert 'MILK_BUCKET' not in presentation and 'milk_bucket' not in presentation
assert 'SYNTHETIC("examplemod:synthetic", "synthetic", 108, FoodUseMotion.Kind.SYNTHETIC)' in presentation
synthetic_icon = json.loads((ASSETS / 'models/item/synthetic.json').read_text())
assert synthetic_icon['textures']['layer0'] == 'examplemod:item/synthetic'
with Image.open(ASSETS / 'textures/item/synthetic.png') as icon:
    assert icon.size == (256,256) and icon.mode == 'RGBA'
    assert icon.getchannel('A').getextrema() == (0,255)
# The open bottle has no cap material, and the closed bottle contains the
# exact cap mesh translated to the shared screw-seat anchor.
assert 'usemtl synthetic_cap' not in (MODELS / 'synthetic_open.obj').read_text()
assert 'usemtl synthetic_cap' in (MODELS / 'synthetic.obj').read_text()
def bounds(name):
    return [tuple(map(float,line.split()[1:])) for line in (MODELS / f'{name}.obj').read_text().splitlines()
            if line.startswith('v ')]
cap = bounds('synthetic_lid')
assert abs(min(v[1] for v in cap)-.5) < 1e-6
assert abs(max(v[1] for v in cap)-.541) < 1e-6
assert abs(max(v[1] for v in bounds('synthetic_open'))-.740) < 1e-6
print(f'Food assets OK: {len(EXPECTED)} models, {len(materials)} materials, {faces} faces; '
      'UVs, normals and references valid; energy can is its own item.')
