"""Project Y's coated-aluminium stimulant bottle; only writes Synthetic assets.

Python 3, Pillow, NumPy. Cap seat (.218) and lip (.240) match SyntheticUseSequence.
Audio has its own reproducible recipe in audio/synthetic/build.py.
"""
from pathlib import Path
import json
import math
import random
import subprocess
import sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
TEXTURES = ASSETS / 'textures/models/food'


class Mesh:
    def __init__(self):
        self.lines = ['# Project Y / generate_synthetic.py', 'mtllib synthetic.mtl']
        self.index = 0

    def face(self, points, uvs, material):
        a, b, c = (np.array(p) for p in points[:3])
        normal = np.cross(b-a, c-a)
        length = np.linalg.norm(normal)
        assert length > 1e-10
        normal /= length
        self.lines.append('usemtl ' + material)
        for point, uv in zip(points, uvs):
            self.lines.append('v ' + ' '.join(f'{v+.5:.6f}' for v in point))
            self.lines.append(f'vt {uv[0]:.6f} {1-uv[1]:.6f}')
            self.lines.append('vn ' + ' '.join(f'{v:.6f}' for v in normal))
        self.lines.append('f ' + ' '.join(f'{i}/{i}/{i}' for i in range(self.index+1, self.index+len(points)+1)))
        self.index += len(points)

    def lathe(self, rings, material, caps=False, sides=48, knurl=False):
        low, high = min(y for y, r in rings), max(y for y, r in rings)

        def point(y, radius, angle):
            rib = .0015 * (.5+.5*math.cos(32*angle)) if knurl else 0
            return ((radius+rib)*math.cos(angle), y, (radius+rib)*math.sin(angle))

        for (ya, ra), (yb, rb) in zip(rings, rings[1:]):
            for i in range(sides):
                a, b = i*math.tau/sides, (i+1)*math.tau/sides
                u, v = 1-i/sides, 1-(i+1)/sides
                va, vb = 1-(ya-low)/(high-low), 1-(yb-low)/(high-low)
                self.face([point(ya, ra, a), point(yb, rb, a), point(yb, rb, b), point(ya, ra, b)],
                          [(u, va), (u, vb), (v, vb), (v, va)], material)
        if caps:
            for top, (y, radius) in ((False, rings[0]), (True, rings[-1])):
                for i in range(sides):
                    a, b = i*math.tau/sides, (i+1)*math.tau/sides
                    points = [(0, y, 0), point(y, radius, b), point(y, radius, a)]
                    uv = [(.5, .5), (.5+.46*math.cos(b), .5+.46*math.sin(b)),
                          (.5+.46*math.cos(a), .5+.46*math.sin(a))]
                    if not top:
                        points.reverse()
                        uv.reverse()
                    self.face(points, uv, material)

    def save(self, name):
        (MODELS / f'{name}.obj').write_text('\n'.join(self.lines)+'\n', encoding='utf-8')
        # Keep the item-in-hand contract used by SyntheticCapPlayerLayer.
        model = json.loads((MODELS / 'energy.json').read_text())
        model['model'] = f'examplemod:models/item/food/{name}.obj'
        model['textures']['particle'] = 'examplemod:models/food/synthetic_steel'
        (MODELS / f'{name}.json').write_text(json.dumps(model, indent=2)+'\n', encoding='utf-8')


def cap(mesh, y):
    # Pressed screw cap with radial knurling, rolled edge and inset top.
    mesh.lathe([(y, .035), (y+.003, .038), (y+.031, .038),
                (y+.037, .035), (y+.041, .031)], 'synthetic_cap', True, sides=128, knurl=True)
    mesh.lathe([(y+.003, .0385), (y+.005, .0385)], 'synthetic_cap', sides=64)


def bottle(opened):
    mesh = Mesh()
    # Rounded heel, rolled ribs, shoulder and narrow mouth replace the straight can.
    mesh.lathe([(-.140, .056), (-.138, .067), (-.129, .075), (-.117, .078),
                (-.105, .078), (-.101, .076), (-.096, .076), (-.091, .078),
                (.107, .078), (.121, .077), (.132, .073), (.150, .063),
                (.171, .049), (.191, .034), (.202, .032), (.218, .032),
                (.237, .032), (.240, .029), (.239, .026), (.206, .026)], 'synthetic_steel')
    mesh.lathe([(-.140, .056), (-.139, .056)], 'synthetic_steel', True)
    mesh.lathe([(-.088, .0781), (-.086, .079), (.100, .079), (.102, .0781)], 'synthetic_label')
    mesh.lathe([(.201, .032), (.203, .0345), (.207, .0345), (.209, .032)], 'synthetic_steel')
    # 0.02688 pitch: the cap rises .012 during its 160-degree unscrewing turn.
    for start in (.209,):
        for i in range(48):
            a, b = i*math.tau/48, (i+1)*math.tau/48
            ya, yb = start+i*.00056, start+(i+1)*.00056
            mesh.face([(.032*math.cos(a), ya, .032*math.sin(a)),
                       (.034*math.cos(a), ya+.0015, .034*math.sin(a)),
                       (.034*math.cos(b), yb+.0015, .034*math.sin(b)),
                       (.0325*math.cos(b), yb, .0325*math.sin(b))],
                      [(0, 1), (0, 0), (1, 0), (1, 1)], 'synthetic_steel')
    mesh.lathe([(.201, .0258), (.202, .0258)], 'dark', True)
    if not opened:
        cap(mesh, .218)
    mesh.save('synthetic_open' if opened else 'synthetic')


def textures():
    rng = np.random.default_rng(20261109)
    coarse = Image.fromarray(rng.integers(30, 220, (16, 16), dtype=np.uint8))
    coarse = np.array(coarse.resize((256, 256), Image.Resampling.BICUBIC).filter(ImageFilter.GaussianBlur(5)))
    grain = rng.normal(0, .9, (256, 256)) + (coarse.astype(float)-128)*.045
    metal = np.clip(np.array([75, 82, 65])+grain[..., None], 0, 255).astype(np.uint8)
    im = Image.fromarray(metal)
    d = ImageDraw.Draw(im)
    scratches = random.Random(20261109)
    for _ in range(180):
        x, y = scratches.randrange(256), scratches.randrange(256)
        d.line((x, y, x+scratches.randrange(1, 5), y), fill=(95, 99, 81))
    im.save(TEXTURES / 'synthetic_steel.png')

    cap_map = Image.new('RGB', (256, 256), (109, 42, 33))
    d = ImageDraw.Draw(cap_map)
    for x in range(0, 256, 4):
        d.line((x, 0, x, 255), fill=(127, 53, 40))
    d.line((0, 8, 255, 8), fill=(147, 74, 54), width=2)
    d.line((0, 242, 255, 242), fill=(79, 31, 26), width=3)
    cap_map.save(TEXTURES / 'synthetic_cap.png')

    # Authored at the physical wrap aspect before baking to the square texture.
    label = Image.new('RGB', (768, 296), (205, 198, 165))
    d = ImageDraw.Draw(label)
    ink, red, cream = (42, 48, 40), (127, 43, 32), (222, 213, 177)

    def font(size, bold=False):
        return ImageFont.truetype(str(Path('C:/Windows/Fonts') / ('arialbd.ttf' if bold else 'arial.ttf')), size)

    d.rectangle((0, 0, 767, 18), fill=red)
    d.rectangle((0, 272, 767, 295), fill=ink)
    for cx in (192, 576):
        d.text((cx, 42), 'ПОЛЕВАЯ СЕРИЯ / СМ-05', font=font(15, True), fill=ink, anchor='mm')
        d.text((cx, 91), 'СИНТЕТИК', font=font(43, True), fill=ink, anchor='mm')
        d.line((cx-151, 126, cx+151, 126), fill=red, width=4)
        for shift in (-22, 0, 22):
            d.polygon([(cx-30+shift, 153), (cx-17+shift, 153),
                       (cx-4+shift, 174), (cx-17+shift, 195), (cx-30+shift, 195),
                       (cx-17+shift, 174)], fill=red)
        d.text((cx, 221), 'СИНТЕТИЧЕСКИЕ МЫШЦЫ', font=font(20, True), fill=ink, anchor='mm')
        d.text((cx, 251), 'ТОНИЗИРУЮЩИЙ НАПИТОК  /  250 мл', font=font(13), fill=ink, anchor='mm')
        d.text((cx, 284), 'ПРОЕКТ Y     /     ПАРТИЯ 0911', font=font(13), fill=cream, anchor='mm')
    for _ in range(850):
        x = scratches.randrange(768)
        y = scratches.choice([scratches.randrange(0, 28), scratches.randrange(263, 296)])
        d.line((x, y, x+scratches.randrange(2, 11), y), fill=(172, 167, 140))
    label.resize((256, 256), Image.Resampling.LANCZOS).save(TEXTURES / 'synthetic_label.png')


def main():
    textures()
    materials = ('synthetic_label', 'synthetic_steel', 'synthetic_cap', 'dark')
    (MODELS / 'synthetic.mtl').write_text(''.join(
        f'newmtl {name}\nKd 1 1 1\nmap_Kd examplemod:models/food/{name}\n\n' for name in materials), encoding='utf-8')
    bottle(False)
    bottle(True)
    lid = Mesh()
    cap(lid, 0)
    lid.save('synthetic_lid')
    from generate_kitchen_icons import render_mesh
    render_mesh('synthetic', 'synthetic')
    subprocess.run([sys.executable, str(Path(__file__).parent / 'audio/synthetic/build.py')], check=True)
    print('Synthetic: coated flask, separate knurled cap, worn label, icon and bottle foley exported.')


if __name__ == '__main__':
    main()
