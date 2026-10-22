"""Original AI-style plastic cases, materials and matching inventory icons.

Run with Python 3 + Pillow + NumPy. Geometry is Minecraft-native; the tiny
offline rasterizer below renders only our asset geometry, never the game.
"""
from pathlib import Path
import json
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / 'mods/07-project-y-medical/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item'
TEXTURES = ASSETS / 'textures/item'
FONT = Path('C:/Windows/Fonts/consolab.ttf')
VARIANTS = (
    ('medkit', (211, 87, 24), 'ПОЛЕВАЯ', '01'),
    ('army_medkit', (38, 100, 171), 'АРМЕЙСКАЯ', '02'),
    ('sci_medkit', (222, 181, 39), 'НАУЧНАЯ', '03'),
)


def save_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    if 'elements' in value:
        header = {key: item for key, item in value.items() if key != 'elements'}
        parts = ',\n'.join('    ' + json.dumps(part, ensure_ascii=False, separators=(',', ':'))
                            for part in value['elements'])
        content = json.dumps(header, ensure_ascii=False, indent=2)[:-2] + ',\n  "elements": [\n' + parts + '\n  ]\n}\n'
    else:
        content = json.dumps(value, ensure_ascii=False, indent=2) + '\n'
    path.write_text(content, encoding='utf-8')


def plastic(color, seed, size=(128, 128)):
    rng = np.random.default_rng(seed)
    width, height = size
    y, x = np.mgrid[:height, :width]
    grain = rng.normal(0, 1.5, (height, width))
    light = 7 * (1 - y / height) + 2 * np.sin(x * .19)
    pixels = np.clip(np.array(color) + (grain + light)[..., None], 0, 255).astype('uint8')
    image = Image.fromarray(pixels).convert('RGBA')
    draw = ImageDraw.Draw(image)
    # Fine molding seam and sparse, shallow scuffs; no noisy rusty metal.
    draw.rounded_rectangle((2, 2, width - 3, height - 3), 8, outline=tuple(max(0, c - 22) for c in color))
    for _ in range(24):
        sx, sy = int(rng.integers(5, width - 12)), int(rng.integers(5, height - 5))
        draw.line((sx, sy, sx + int(rng.integers(2, 8)), sy - 1),
                  fill=tuple(min(255, c + 17) for c in color), width=1)
    return image


def materials(kit, color, title, number):
    images = {'case': plastic(tuple(int(c * .86) for c in color), 111),
              'lid': plastic(color, 112),
              'rim': plastic(tuple(int(c * .64) for c in color), 113),
              'tray': plastic((166, 149, 105), 114),
              'cream': plastic((211, 202, 165), 115),
              'red': plastic((156, 53, 33), 116)}
    label = plastic(color, 118, (256, 128))
    d = ImageDraw.Draw(label)
    ink = (244, 234, 200) if kit != 'sci_medkit' else (63, 66, 48)
    d.rounded_rectangle((2, 2, 253, 125), 10, outline=tuple(int(c * .66) for c in color), width=3)
    d.line((88, 20, 88, 105), fill=ink, width=2)
    d.rectangle((35, 35, 57, 95), fill=ink)
    d.rectangle((16, 54, 76, 76), fill=ink)
    d.text((103, 14), 'АИ-2', font=ImageFont.truetype(str(FONT), 47), fill=ink)
    d.text((104, 68), title, font=ImageFont.truetype(str(FONT), 18), fill=ink)
    d.text((104, 93), 'ИНДИВИД. / ' + number, font=ImageFont.truetype(str(FONT), 12), fill=ink)
    # Small interruptions in the silkscreen printing.
    for x, y in ((42, 58), (126, 39), (173, 49), (219, 91), (151, 78)):
        d.line((x, y, x + 3, y), fill=tuple(min(255, c + 5) for c in color))
    images['label'] = label
    TEXTURES.mkdir(parents=True, exist_ok=True)
    for name, image in images.items():
        image.save(TEXTURES / f'{kit}_ai_{name}.png')
    return images


def box(name, a, b, material, **faces):
    textures = {side: {'texture': '#' + faces.get(side, material), 'uv': [0, 0, 16, 16]}
                for side in ('north', 'south', 'east', 'west', 'up', 'down')}
    return {'name': name, 'from': a, 'to': b, 'faces': textures}


def rounded_slab(name, x1, y1, z1, x2, y2, z2, material):
    # Non-overlapping strips create small stepped corner bevels without z-fighting.
    r = .35
    return [box(name, [x1 + r, y1, z1], [x2 - r, y2, z2], material),
            box(name + ' left bevel', [x1, y1, z1 + r], [x1 + r, y2, z2 - r], material),
            box(name + ' right bevel', [x2 - r, y1, z1 + r], [x2, y2, z2 - r], material)]


def geometry():
    body = rounded_slab('Molded base', 1.5, 5.8, 3.5, 14.5, 6.2, 12.5, 'case')
    body += [box('Front wall', [1.85, 6.2, 3.5], [14.15, 8.05, 4.05], 'case'),
             box('Rear wall', [1.85, 6.2, 11.95], [14.15, 8.05, 12.5], 'case'),
             box('Left wall', [1.5, 6.2, 3.85], [2.1, 8.05, 12.15], 'case'),
             box('Right wall', [13.9, 6.2, 3.85], [14.5, 8.05, 12.15], 'case'),
             box('Recessed tray', [2.1, 6.2, 4.05], [13.9, 6.38, 11.95], 'tray'),
             box('Long compartment', [2.2, 6.38, 8.8], [13.8, 7.65, 9.0], 'tray')]
    for x in (5.3, 8.2, 11.0):
        body.append(box('Molded divider', [x, 6.38, 4.15], [x + .16, 7.55, 8.8], 'tray'))
    # Seven recognizable supplies, fixed inside the open lower tray.
    for i, x in enumerate((3.25, 6.6, 9.65, 12.3)):
        mat = 'cream' if i % 2 else 'red'
        body += rounded_slab('Medical canister', x - .65, 6.38, 5.0, x + .65, 7.4, 8.15, mat)
        body.append(box('Canister cap', [x - .5, 7.4, 5.15], [x + .5, 7.65, 6.15], 'cream'))
    for x in (3.5, 7.2, 10.9):
        body += [box('Sterile packet', [x - 1.25, 6.38, 9.3], [x + 1.25, 7.3, 11.5], 'cream'),
                 box('Packet band', [x - .2, 7.3, 9.3], [x + .2, 7.32, 11.5], 'red')]
    # The front grip ribs and the shallow thumb recess replace the old handle.
    for x in (2.5, 3.25, 4, 4.75, 11, 11.75, 12.5, 13.25):
        body.append(box('Front grip rib', [x, 6.4, 3.32], [x + .22, 7.9, 3.52], 'lid'))
    for x in (1.35, 14.5):
        for z in (5, 6, 7, 8, 9, 10, 11):
            body.append(box('Side grip rib', [x, 6.45, z], [x + .15, 7.85, z + .25], 'lid'))
    body.append(box('Clasp recess', [6.5, 6.75, 3.32], [9.5, 7.95, 3.5], 'rim'))
    lid = rounded_slab('Fitted lid lip', 1.4, 8.05, 3.4, 14.6, 8.34, 12.6, 'rim')
    lid += rounded_slab('Clamshell lid', 1.45, 8.34, 3.45, 14.55, 9.25, 12.55, 'lid')
    lid += rounded_slab('Top molded bevel', 1.7, 9.25, 3.7, 14.3, 9.48, 12.3, 'lid')
    panel = box('Recessed printed panel', [2.75, 9.481, 5.0], [13.25, 9.50, 10.8], 'lid', up='label')
    # BlockFaceUV maps the north edge of UP to V=0; flip V for readable front-facing type.
    panel['faces']['up']['uv'] = [0, 16, 16, 0]
    lid.append(panel)
    for x in (2.2, 13.55):
        lid.append(box('Lid edge ridge', [x, 9.48, 4.3], [x + .25, 9.58, 11.7], 'lid'))
    lid += [box('Snap clasp', [6.75, 7.6, 3.1], [9.25, 8.9, 3.4], 'lid'),
            box('Thumb grip', [7.05, 7.65, 2.96], [8.95, 7.9, 3.1], 'cream'),
            box('Inner instructions', [3.0, 8.0, 5.3], [13.0, 8.04, 10.7], 'cream')]
    for x in (3.1, 10.7):
        body.append(box('Hinge socket', [x, 7.65, 12.05], [x + 2.2, 8.15, 12.7], 'rim'))
        lid.append(box('Living hinge', [x + .3, 8.0, 12.2], [x + 1.9, 8.45, 12.75], 'lid'))
    return body, lid


DISPLAY = {
    'gui': {'rotation': [65, 25, 0], 'scale': [1, 1, 1]},
    'ground': {'translation': [0, 3, 0], 'scale': [.48, .48, .48]},
    'fixed': {'rotation': [75, 0, 0], 'scale': [.85, .85, .85]},
    'thirdperson_righthand': {'rotation': [0, -15, 0], 'translation': [0, 1.7, 0], 'scale': [.55, .55, .55]},
    'thirdperson_lefthand': {'rotation': [0, -15, 0], 'translation': [0, 1.7, 0], 'scale': [.55, .55, .55]},
    'firstperson_righthand': {'rotation': [-12, 162, -6], 'translation': [0, 1, 0], 'scale': [.64, .64, .64]},
    # ItemTransform.apply mirrors Y/Z rotation for the left hand itself.
    'firstperson_lefthand': {'rotation': [-12, 162, -6], 'translation': [0, 1, 0], 'scale': [.64, .64, .64]},
}


def model(textures, elements, display=False):
    result = {'credit': 'Project Y / ai-medkits/generate.py', 'gui_light': 'side',
              'textures': textures, 'elements': elements}
    if display:
        result['display'] = DISPLAY
    return result


def render_asset(elements, images, size=512):
    """Orthographic textured asset render, with a depth buffer and transparent BG."""
    view = np.array([.42, 1.05, -1.45]); view /= np.linalg.norm(view)
    right = np.cross(view, [0, 1, 0]); right /= np.linalg.norm(right)
    up = np.cross(right, view)
    basis = np.array([right, up, view])
    light = np.array([-.4, 1, -.6]); light /= np.linalg.norm(light)
    scale = size / 16.4
    canvas = np.zeros((size, size, 4), dtype=np.uint8)
    depth = np.full((size, size), -np.inf)
    for part in elements:
        x1, y1, z1 = part['from']; x2, y2, z2 = part['to']
        faces = {
            'up': ([[x1,y2,z1],[x2,y2,z1],[x2,y2,z2],[x1,y2,z2]], [0,1,0]),
            'down': ([[x1,y1,z2],[x2,y1,z2],[x2,y1,z1],[x1,y1,z1]], [0,-1,0]),
            'north': ([[x2,y2,z1],[x1,y2,z1],[x1,y1,z1],[x2,y1,z1]], [0,0,-1]),
            'south': ([[x1,y2,z2],[x2,y2,z2],[x2,y1,z2],[x1,y1,z2]], [0,0,1]),
            'west': ([[x1,y2,z1],[x1,y2,z2],[x1,y1,z2],[x1,y1,z1]], [-1,0,0]),
            'east': ([[x2,y2,z2],[x2,y2,z1],[x2,y1,z1],[x2,y1,z2]], [1,0,0]),
        }
        for side, (vertices, normal) in faces.items():
            if np.dot(normal, view) <= 0:
                continue
            points = (np.array(vertices) - [8, 7.7, 8]) @ basis.T
            points[:, 0] = size / 2 + points[:, 0] * scale
            points[:, 1] = size / 2 - points[:, 1] * scale
            tex = np.array(images[part['faces'][side]['texture'][1:]])
            uv = np.array([[0,0],[1,0],[1,1],[0,1]])
            shade = .69 + .31 * max(0, np.dot(normal, light))
            for indices in ((0,1,2),(0,2,3)):
                tri = points[list(indices)]; tuv = uv[list(indices)]
                lo = np.maximum(np.floor(tri[:, :2].min(axis=0)).astype(int), 0)
                hi = np.minimum(np.ceil(tri[:, :2].max(axis=0)).astype(int), size - 1)
                if np.any(hi < lo):
                    continue
                xx, yy = np.meshgrid(np.arange(lo[0], hi[0]+1), np.arange(lo[1], hi[1]+1))
                a, b, c = tri[:, :2]
                denom = (b[1]-c[1])*(a[0]-c[0])+(c[0]-b[0])*(a[1]-c[1])
                if abs(denom) < 1e-6:
                    continue
                w0 = ((b[1]-c[1])*(xx-c[0])+(c[0]-b[0])*(yy-c[1])) / denom
                w1 = ((c[1]-a[1])*(xx-c[0])+(a[0]-c[0])*(yy-c[1])) / denom
                w2 = 1-w0-w1
                zz = w0*tri[0,2]+w1*tri[1,2]+w2*tri[2,2]
                mask = (w0>=-1e-6)&(w1>=-1e-6)&(w2>=-1e-6)&(zz>depth[yy,xx])
                u = np.clip(w0*tuv[0,0]+w1*tuv[1,0]+w2*tuv[2,0], 0, 1)
                v = np.clip(w0*tuv[0,1]+w1*tuv[1,1]+w2*tuv[2,1], 0, 1)
                u0, v0, u1, v1 = np.array(part['faces'][side]['uv']) / 16
                u = u0 + (u1-u0)*u
                v = v0 + (v1-v0)*v
                rgba = tex[(v*(tex.shape[0]-1)).astype(int), (u*(tex.shape[1]-1)).astype(int)].copy()
                rgba[:,:,:3] = (rgba[:,:,:3] * shade).astype('uint8')
                canvas[yy[mask],xx[mask]] = rgba[mask]
                depth[yy[mask],xx[mask]] = zz[mask]
    image = Image.fromarray(canvas)
    bounds = image.getbbox()
    image = image.crop(bounds)
    image.thumbnail((size - 24, size - 24), Image.Resampling.LANCZOS)
    result = Image.new('RGBA', (size, size))
    result.alpha_composite(image, ((size-image.width)//2, (size-image.height)//2))
    return result


def main():
    body, lid = geometry()
    for kit, color, title, number in VARIANTS:
        images = materials(kit, color, title, number)
        textures = {key: f'examplemod:item/{kit}_ai_{key}' for key in images}
        textures['particle'] = textures['case']
        save_json(MODELS / f'medical/{kit}_body.json', model(textures, body))
        save_json(MODELS / f'medical/{kit}_lid.json', model(textures, lid))
        save_json(MODELS / f'medical/{kit}_closed.json', model(textures, body + lid, True))
        icon = render_asset(body + lid, images).resize((128,128), Image.Resampling.LANCZOS)
        icon.save(TEXTURES / f'{kit}_ai_icon.png')
        # Forge 1.20.1 SeparateTransformsModel: flat GUI icon, full geometry elsewhere.
        save_json(MODELS / f'{kit}.json', {
            'loader': 'forge:separate_transforms', 'gui_light': 'front',
            'textures': {'particle': textures['case']},
            'base': {'parent': f'examplemod:item/medical/{kit}_closed'},
            'perspectives': {'gui': {'parent': 'minecraft:item/generated',
                                     'textures': {'layer0': f'examplemod:item/{kit}_ai_icon'}}},
        })
    print(f'Generated 3 AI cases: {len(body)} body + {len(lid)} lid elements; 128px matching icons.')


if __name__ == '__main__':
    main()
