"""Reproducible Project Y food meshes and material maps. Python 3 + Pillow.

No imported raster assets: lathed geometry, scoring, printed labels and
material grain are authored here. Units are blocks, centred at (0.5,0.5,0.5)
for Forge's item renderer. Run from any directory; output is runtime assets.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import json
import math
import random

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
TEXTURES = ASSETS / 'textures/models/food'
MODELS.mkdir(parents=True, exist_ok=True)
TEXTURES.mkdir(parents=True, exist_ok=True)
RNG = random.Random(7419)


def font(size, bold=False):
    candidate = Path('C:/Windows/Fonts') / ('arialbd.ttf' if bold else 'arial.ttf')
    return ImageFont.truetype(str(candidate), size) if candidate.exists() else ImageFont.load_default()


def texture(name, base, noise=8):
    im = Image.new('RGB', (256, 256))
    for y in range(256):
        for x in range(256):
            n = RNG.gauss(0, noise)
            grain = 2 * math.sin(x * .8) if name == 'metal' else 0
            im.putpixel((x, y), tuple(max(0, min(255, round(c + n + grain))) for c in base))
    d = ImageDraw.Draw(im)
    if name == 'crust':
        for _ in range(900):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.ellipse((x, y, x + 2, y + 1), fill=(131, 76, 33))
    if name == 'crumb':
        for _ in range(240):
            x, y, r = RNG.randrange(256), RNG.randrange(256), RNG.randrange(1, 4)
            d.ellipse((x-r, y-r, x+r, y+r), fill=(174, 138, 85))
    if name in ('salami', 'casing'):
        for _ in range(650 if name == 'salami' else 160):
            x, y = RNG.randrange(256), RNG.randrange(256)
            r = RNG.randrange(1, 5)
            d.polygon([(x-r, y), (x-1, y-r), (x+r, y-1), (x+1, y+r)],
                      fill=RNG.choice([(222, 187, 155), (191, 143, 119), (116, 48, 47)]))
    if name == 'meat':
        for _ in range(120):
            x, y = RNG.randrange(256), RNG.randrange(256)
            r = RNG.randrange(3, 14)
            d.ellipse((x-r, y-r, x+r, y+r), fill=RNG.choice([(80, 45, 26), (154, 105, 54), (124, 69, 41)]))
    if name == 'stew_label':
        d.rectangle((0, 15, 255, 33), fill=(116, 41, 35))
        d.rectangle((0, 223, 255, 240), fill=(116, 41, 35))
        for x in (64, 192):
            d.text((x, 58), 'ТУШЁНКА', font=font(20, True), fill=(63, 62, 47), anchor='mm')
            d.text((x, 85), 'ГОВЯДИНА', font=font(13, True), fill=(102, 42, 31), anchor='mm')
            # A simple stamped mountain insignia; the weathered paper reads
            # clearly at hand distance without baking highlights into it.
            d.polygon([(x-30, 151), (x, 104), (x+30, 151)], fill=(79, 88, 61))
            d.polygon([(x-11, 123), (x, 104), (x+12, 123)], fill=(219, 214, 176))
            d.text((x, 180), '338 г / ГОСТ', font=font(12), fill=(68, 65, 50), anchor='mm')
        for _ in range(450):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.line((x, y, x+RNG.randrange(1, 5), y), fill=(172, 162, 131), width=1)
    if name == 'energy_label':
        d.rectangle((0, 0, 255, 22), fill=(53, 62, 60))
        d.rectangle((0, 234, 255, 255), fill=(53, 62, 60))
        for x in (64, 192):
            d.text((x, 102), 'ENERGY', font=font(24, True), fill=(35, 46, 43), anchor='mm', stroke_width=1)
            d.text((x, 137), 'FIELD / 250 ml', font=font(11), fill=(49, 61, 56), anchor='mm')
            d.line((x-37, 169, x+35, 169), fill=(59, 84, 67), width=4)
            d.text((x, 192), 'PROJECT Y', font=font(11, True), fill=(54, 67, 59), anchor='mm')
        for _ in range(500):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.line((x, y, x+RNG.randrange(2, 10), y-2), fill=(129, 147, 137), width=1)
    im.save(TEXTURES / (name + '.png'))


for material, base, grain in [
    ('crust', (166, 106, 49), 11), ('score', (223, 185, 124), 7),
    ('crumb', (222, 194, 143), 6), ('casing', (132, 61, 56), 8),
    ('salami', (158, 77, 68), 10), ('metal', (152, 158, 151), 4),
    ('dark', (36, 39, 31), 2), ('stew_label', (212, 203, 171), 6),
    ('energy_label', (163, 179, 166), 5), ('meat', (117, 74, 40), 6),
]:
    texture(material, base, grain)


class Mesh:
    def __init__(self):
        self.lines = ['# Authored by generate_food_models.py', 'mtllib food.mtl']
        self.index = 0

    def quad(self, points, uvs, material):
        self.lines.append('usemtl ' + material)
        a, b, c = points[:3]
        ab = [b[i]-a[i] for i in range(3)]
        ac = [c[i]-a[i] for i in range(3)]
        normal = (ab[1]*ac[2]-ab[2]*ac[1], ab[2]*ac[0]-ab[0]*ac[2], ab[0]*ac[1]-ab[1]*ac[0])
        size = math.sqrt(sum(v*v for v in normal))
        assert size > 1e-10, 'Degenerate food face'
        normal = tuple(v/size for v in normal)
        for p, uv in zip(points, uvs):
            self.lines.append('v ' + ' '.join(f'{v+.5:.6f}' for v in p))
            self.lines.append(f'vt {uv[0]:.6f} {1-uv[1]:.6f}')
            self.lines.append('vn ' + ' '.join(f'{v:.6f}' for v in normal))
        ids = list(range(self.index+1, self.index+len(points)+1))
        self.lines.append('f ' + ' '.join(f'{i}/{i}/{i}' for i in ids))
        self.index += len(points)

    def lathe(self, rings, material, cap='metal', sides=32, zscale=1, offset=(0,0,0), bite=0, top_cap=True):
        def point(y, r, theta, top=False):
            # An uneven bitten rim, recessed across the front; crumb/meat
            # caps follow the same boundary, so the bite has real depth.
            notch = bite * max(0, math.sin(theta)) ** 4 * (.8 + .2 * math.cos(theta*5)) if top else 0
            return (offset[0]+r*math.cos(theta), offset[1]+y-notch, offset[2]+r*math.sin(theta)*zscale)
        for k in range(len(rings)-1):
            ya, ra = rings[k]
            yb, rb = rings[k+1]
            for i in range(sides):
                t0, t1 = i*math.tau/sides, (i+1)*math.tau/sides
                p = [point(ya, ra, t0), point(yb, rb, t0, k+1==len(rings)-1),
                     point(yb, rb, t1, k+1==len(rings)-1), point(ya, ra, t1)]
                span = rings[-1][0]-rings[0][0]
                v0, v1 = (ya-rings[0][0])/span, (yb-rings[0][0])/span
                # Camera sees the +Z side: angle increases right-to-left,
                # so reverse U to keep printed labels readable.
                u0, u1 = 1-i/sides, 1-(i+1)/sides
                self.quad(p, [(u0, 1-v0), (u0, 1-v1), (u1, 1-v1), (u1, 1-v0)], material)
        for top, (y, r) in ((False, rings[0]), (True, rings[-1])):
            if top and not top_cap:
                continue
            for i in range(sides):
                # Nonzero-area triangle faces are accepted by Forge's OBJ loader.
                t0, t1 = i*math.tau/sides, (i+1)*math.tau/sides
                p = [(offset[0], offset[1]+y-bite*.18 if top else offset[1]+y, offset[2]),
                     point(y, r, t1, top), point(y, r, t0, top)]
                uv = [(.5,.5), (.5+.48*math.cos(t1),.5+.48*math.sin(t1)), (.5+.48*math.cos(t0),.5+.48*math.sin(t0))]
                if not top:
                    p.reverse(); uv.reverse()
                self.quad(p, uv, cap)

    def box(self, lo, hi, material):
        x,y,z = lo; a,b,c = hi
        for p in [[(x,y,z),(x,b,z),(a,b,z),(a,y,z)], [(a,y,c),(a,b,c),(x,b,c),(x,y,c)],
                  [(x,y,c),(x,b,c),(x,b,z),(x,y,z)], [(a,y,z),(a,b,z),(a,b,c),(a,y,c)],
                  [(x,b,z),(x,b,c),(a,b,c),(a,b,z)], [(x,y,c),(x,y,z),(a,y,z),(a,y,c)]]:
            self.quad(p, [(0,1),(0,0),(1,0),(1,1)], material)

    def save(self, name):
        (MODELS / (name+'.obj')).write_text('\n'.join(self.lines)+'\n', encoding='utf-8')
        display = {
            'thirdperson_righthand': {'rotation':[0,0,0], 'translation':[0,2,0], 'scale':[.65,.65,.65]},
            'thirdperson_lefthand': {'rotation':[0,0,0], 'translation':[0,2,0], 'scale':[.65,.65,.65]},
            'firstperson_righthand': {'rotation':[0,-15,-12], 'translation':[0,0,0], 'scale':[.75,.75,.75]},
            'firstperson_lefthand': {'rotation':[0,15,12], 'translation':[0,0,0], 'scale':[.75,.75,.75]},
            'ground': {'translation':[0,3,0], 'scale':[.55,.55,.55]},
            'fixed': {'rotation':[0,0,-25], 'scale':[1,1,1]},
        }
        model = {'loader':'forge:obj', 'model':f'examplemod:models/item/food/{name}.obj',
                 'flip_v': True, 'automatic_culling': False, 'shade_quads': True,
                 'render_type':'minecraft:cutout', 'textures':{'particle':'examplemod:models/food/metal'},
                 'display': display}
        (MODELS / (name+'.json')).write_text(json.dumps(model, indent=2)+'\n', encoding='utf-8')


materials = [p.stem for p in sorted(TEXTURES.glob('*.png'))]
(MODELS / 'food.mtl').write_text('\n'.join(f'newmtl {m}\nKd 1 1 1\nmap_Kd examplemod:models/food/{m}\n' for m in materials), encoding='utf-8')

for bites in range(3):
    m = Mesh()
    top = .32 - bites*.072
    rings = [(-.32,.025),(-.29,.075),(-.24,.105),(-.15,.115),(-.02,.12),(.10,.117)]
    rings += [(top-.07,.106),(top,.04)] if bites==0 else [(top-.05,.112),(top,.10)]
    m.lathe(rings, 'crust', 'crust' if bites==0 else 'crumb', zscale=.78, bite=.037 if bites else 0)
    # Diagonal flour-coloured score lips, following the curved front surface.
    for y in [-.18,-.055,.07,.19]:
        if y > top-.045: continue
        for i in range(16):
            x0,x1 = -.085+i*.17/16, -.085+(i+1)*.17/16
            def score(x, dy):
                yy = y+x*.32+dy
                radius = .116
                for (ya,ra),(yb,rb) in zip(rings,rings[1:]):
                    if ya <= yy <= yb:
                        radius = ra+(rb-ra)*(yy-ya)/(yb-ya)
                        break
                return (x,yy,.78*math.sqrt(max(.001,radius**2-x*x))+.002)
            m.quad([score(x0,-.01),score(x1,-.01),score(x1,.01),score(x0,.01)],[(0,0),(1,0),(1,1),(0,1)],'score')
    m.save('bread'+('' if bites==0 else f'_bite{bites}'))

for bites in range(3):
    m=Mesh(); top=.29-bites*.075
    m.lathe([(-.30,.025),(-.28,.058),(-.24,.079),(-.14,.086),(.01,.09),(top-.035,.087),(top,.081)],
            'casing','salami', zscale=.93, bite=.025 if bites else 0)
    m.lathe([(-.32,.009),(-.305,.014),(-.295,.009)],'score','score',sides=8)
    m.save('sausage'+('' if bites==0 else f'_bite{bites}'))

def can(name, height, radius, label, opened):
    m=Mesh(); bottom=-height/2; top=height/2
    m.lathe([(bottom,radius*.87),(bottom+.012,radius),(bottom+.024,radius)],'metal','metal')
    m.lathe([(bottom+.025,radius),(top-.04,radius),(top-.018,radius*.88)],label,'metal')
    m.lathe([(top-.019,radius*.88),(top-.012,radius*.93),(top,radius*.93)],'metal','metal',top_cap=not opened)
    # Inner contents hide the base cap; the open top's rim stays visible.
    if opened:
        if name=='stew': m.lathe([(top-.015,radius*.85),(top-.010,radius*.85)],'meat','meat')
        else:
            # Top deck and the black oval drinking aperture.
            m.lathe([(top+.001,radius*.78),(top+.002,radius*.78)],'metal','metal')
            m.lathe([(top+.003,.028),(top+.004,.028)],'dark','dark',zscale=1.35,offset=(0,0,.037))
    else:
        for r in [radius*.45,radius*.7]:
            m.lathe([(top+.001,r),(top+.003,r+.001)],'metal','metal')
    # Pull tab is a separate lid mesh while consuming; closed cans show it here.
    if not opened and name=='energy': m.box((-.017,top+.004,-.028),(.017,top+.009,.018),'metal')
    m.save(name+('_open' if opened else ''))


for opened in (False, True):
    can('stew',.29,.145,'stew_label',opened)
    can('energy',.41,.098,'energy_label',opened)

m=Mesh()
# Lid origin is its hinge at the far edge: raising it cannot drift away from the can.
m.lathe([(-.004,.132),(.002,.132)],'metal','metal',offset=(0,0,.132))
m.box((-.022,.003,.06),(.022,.009,.125),'metal')
m.save('stew_lid')
m=Mesh()
m.box((-.019,0,-.055),(.019,.005,.012),'metal')
m.box((-.007,.006,-.038),(.007,.007,-.016),'dark')
m.save('energy_lid')

for full in (False,True):
    m=Mesh()
    m.box((-.011,-.014,-.014),(.011,.23,.005),'metal')
    m.lathe([(-.085,.015),(-.078,.035),(-.033,.043),(-.015,.025)],'metal','metal',zscale=.40)
    if full: m.lathe([(-.08,.027),(-.025,.031),(-.016,.021)],'meat','meat',zscale=.48,offset=(0,0,.01))
    m.save('stew_spoon'+('_full' if full else ''))

atlas_path = ASSETS.parent / 'minecraft/atlases/blocks.json'
atlas = json.loads(atlas_path.read_text(encoding='utf-8'))
entry = {'type': 'minecraft:directory', 'source': 'models/food', 'prefix': 'models/food/'}
if entry not in atlas['sources']:
    atlas['sources'].append(entry)
    atlas_path.write_text(json.dumps(atlas, indent=2) + '\n', encoding='utf-8')

print(f'Generated {len(list(MODELS.glob("*.obj")))} meshes and {len(materials)} textures in {ASSETS}')
