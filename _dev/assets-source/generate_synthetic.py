"""Native OBJ screw-top bottle and printed maps for Synthetic. Python 3, Pillow, NumPy.

Only writes Synthetic assets. Screw-cap seat and mouth anchor match the authored
SyntheticUseSequence: (0, .218, 0) and (0, .240, .020), respectively.
No game or renderer is launched. Run from any directory.
"""
from pathlib import Path
import json
import math
import random
import subprocess
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
TEXTURES = ASSETS / 'textures/models/food'


class Mesh:
    def __init__(self):
        self.lines = ['# Authored by generate_synthetic.py', 'mtllib synthetic.mtl']
        self.index = 0

    def face(self, points, uvs, material):
        a, b, c = points[:3]
        ab, ac = [[p[i] - a[i] for i in range(3)] for p in (b, c)]
        normal = (ab[1]*ac[2]-ab[2]*ac[1], ab[2]*ac[0]-ab[0]*ac[2], ab[0]*ac[1]-ab[1]*ac[0])
        length = math.sqrt(sum(v*v for v in normal))
        assert length > 1e-10
        self.lines.append('usemtl ' + material)
        for point, uv in zip(points, uvs):
            self.lines.append('v ' + ' '.join(f'{v+.5:.6f}' for v in point))
            self.lines.append(f'vt {uv[0]:.6f} {1-uv[1]:.6f}')
            self.lines.append('vn ' + ' '.join(f'{v/length:.6f}' for v in normal))
        self.lines.append('f ' + ' '.join(f'{i}/{i}/{i}' for i in range(self.index+1, self.index+len(points)+1)))
        self.index += len(points)

    def lathe(self, rings, material, caps=False, zscale=1, offset=(0, 0, 0)):
        sides = 44
        def point(y, radius, angle):
            return (offset[0]+radius*math.cos(angle), y+offset[1], offset[2]+radius*math.sin(angle)*zscale)
        low, high = min(y for y,r in rings), max(y for y,r in rings)
        for (ya, ra), (yb, rb) in zip(rings, rings[1:]):
            for i in range(sides):
                a, b = i*math.tau/sides, (i+1)*math.tau/sides
                u, v = 1-i/sides, 1-(i+1)/sides
                self.face([point(ya, ra, a), point(yb, rb, a), point(yb, rb, b), point(ya, ra, b)],
                          [(u, 1-(ya-low)/(high-low)), (u, 1-(yb-low)/(high-low)),
                           (v, 1-(yb-low)/(high-low)), (v, 1-(ya-low)/(high-low))], material)
        if caps:
            for top, (y, radius) in ((False, rings[0]), (True, rings[-1])):
                for i in range(sides):
                    a, b = i*math.tau/sides, (i+1)*math.tau/sides
                    p = [(offset[0], y+offset[1], offset[2]), point(y, radius, b), point(y, radius, a)]
                    uv = [(.5, .5), (.5+.48*math.cos(b), .5+.48*math.sin(b)), (.5+.48*math.cos(a), .5+.48*math.sin(a))]
                    if not top:
                        p.reverse()
                        uv.reverse()
                    self.face(p, uv, material)

    def box(self, lo, hi, material):
        x, y, z = lo
        a, b, c = hi
        for p in [[(x,y,z),(x,b,z),(a,b,z),(a,y,z)], [(a,y,c),(a,b,c),(x,b,c),(x,y,c)],
                  [(x,y,c),(x,b,c),(x,b,z),(x,y,z)], [(a,y,z),(a,b,z),(a,b,c),(a,y,c)],
                  [(x,b,z),(x,b,c),(a,b,c),(a,b,z)], [(x,y,c),(x,y,z),(a,y,z),(a,y,c)]]:
            self.face(p, [(0,1),(0,0),(1,0),(1,1)], material)

    def save(self, name):
        (MODELS / f'{name}.obj').write_text('\n'.join(self.lines)+'\n', encoding='utf-8')
        # Keep the established hand/ground transforms of the calibrated can scene.
        model = json.loads((MODELS / 'energy.json').read_text())
        model['model'] = f'examplemod:models/item/food/{name}.obj'
        model['textures']['particle'] = 'examplemod:models/food/synthetic_steel'
        (MODELS / f'{name}.json').write_text(json.dumps(model, indent=2)+'\n', encoding='utf-8')


def cap(mesh, y):
    mesh.lathe([(y,.036),(y+.004,.039),(y+.034,.039),(y+.041,.034)], 'synthetic_cap', True)
    # Real shallow knurling around the cap, with a hollow-looking lower skirt.
    for i in range(28):
        a = i*math.tau/28
        x,z = .039*math.cos(a), .039*math.sin(a)
        mesh.box((x-.0012,y+.006,z-.0012),(x+.0012,y+.032,z+.0012),'synthetic_cap')


def can(opened):
    m = Mesh()
    # Squat opaque industrial flask, paper sleeve, bevelled shoulder, narrow
    # threaded neck. The mouth is a real annulus; no metal disk seals it shut.
    m.lathe([(-.205,.066),(-.202,.084),(-.197,.093),(-.189,.093),(-.184,.089)], 'synthetic_steel', True)
    m.lathe([(-.184,.089),(-.178,.091),(-.172,.091),(-.167,.089)], 'synthetic_steel')
    m.lathe([(-.167,.089),(-.130,.089),(.085,.089),(.120,.089)], 'synthetic_label')
    m.lathe([(.120,.089),(.134,.088),(.152,.080),(.174,.061),(.192,.035),
             (.218,.032),(.239,.032),(.240,.027),(.221,.026)], 'synthetic_steel')
    # The spiral is raised geometry on the neck, rather than a painted ring.
    for i in range(44):
        a,b = i*math.tau/44,(i+1)*math.tau/44
        # .0268 rise per revolution agrees with .012 lift over a 160-degree turn.
        y0,y1 = .212+i*.00061,.212+(i+1)*.00061
        m.face([(.0325*math.cos(a),y0,.0325*math.sin(a)),
                (.034*math.cos(a),y0+.002,.034*math.sin(a)),
                (.034*math.cos(b),y1+.002,.034*math.sin(b)),
                (.0325*math.cos(b),y1,.0325*math.sin(b))],[(0,1),(0,0),(1,0),(1,1)],'synthetic_steel')
    # Liquid well recessed below the open neck, retaining the inner lip depth.
    m.lathe([(.204,.0255),(.205,.0255)],'dark', True)
    if not opened:
        cap(m, .218)
    m.save('synthetic_open' if opened else 'synthetic')


def textures():
    rng = random.Random(20261102)
    steel = Image.new('RGB', (256,256))
    for y in range(256):
        for x in range(256):
            grain = rng.gauss(0, 2.5) + 3*math.sin(y*1.2)
            steel.putpixel((x,y), tuple(round(c+grain) for c in (140,145,138)))
    steel.save(TEXTURES / 'synthetic_steel.png')
    lid = Image.new('RGB',(256,256),(58,62,48))
    ld = ImageDraw.Draw(lid)
    for x in range(0,256,8):
        ld.line((x,0,x,255), fill=(78,81,65), width=2)
    lid.save(TEXTURES / 'synthetic_cap.png')
    # Draw twice around the circumference so both sides carry the front label.
    # The sleeve aspect ratio is 2*pi*.089/.287, so text is laid out on 512x264
    # before baking into the square atlas texture, avoiding stretched lettering.
    im = Image.new('RGB', (512,264), (204,197,166))
    d = ImageDraw.Draw(im)
    def font(size, bold=False):
        return ImageFont.truetype(str(Path('C:/Windows/Fonts') / ('arialbd.ttf' if bold else 'arial.ttf')), size)
    ink, red = (40,43,37), (120,43,32)
    d.rectangle((0,0,511,22), fill=red)
    d.rectangle((0,241,511,263), fill=ink)
    for cx in (128,384):
        d.text((cx,12), 'ДЛЯ ТЯЖЁЛОЙ РАБОТЫ', font=font(12,True), fill=(222,212,175), anchor='mm')
        d.text((cx,54), 'СИНТЕТИК', font=font(30,True), fill=ink, anchor='mm')
        d.line((cx-94,76,cx+94,76), fill=red, width=3)
        d.text((cx,92), 'СИНТЕТИЧЕСКИЕ', font=font(16,True), fill=ink, anchor='mm')
        d.text((cx,114), 'МЫШЦЫ', font=font(24,True), fill=red, anchor='mm')
        # Printed flexed arm/industrial badge, not a glowing power-up icon.
        d.ellipse((cx-30,135,cx+30,193), outline=red, width=3)
        d.line([(cx-19,175),(cx-11,153),(cx-1,150),(cx+5,160),(cx+2,174),
                (cx+20,171),(cx+23,180),(cx+4,185),(cx-19,175)], fill=ink, width=7)
        d.text((cx,215), 'ТОНИЗИРУЮЩИЙ НАПИТОК / 250 мл', font=font(11,True), fill=ink, anchor='mm')
        d.text((cx,252), 'СМ-05   /   ПАРТИЯ 0211', font=font(11), fill=(210,201,165), anchor='mm')
    for _ in range(1350):
        x, y = rng.randrange(512), rng.randrange(264)
        d.line((x,y,x+rng.randrange(1,6),y-1), fill=rng.choice([(176,169,140),(190,181,151),(213,205,175)]))
    im.resize((256,256), Image.Resampling.LANCZOS).save(TEXTURES / 'synthetic_label.png')


def audio():
    """Two dry thread turns, cap lift and real liquid swallows on scene markers.

    Reuses only the quiet liquid section of the authored energy recording,
    excluding its pull-tab pop/hiss. Encodes through stdin, leaving no WAVs.
    """
    rate = 44100
    sound = np.zeros(round(5.4*rate),dtype=np.float64)
    rng = np.random.default_rng(20261102)
    def mix(start, clip):
        pos = round(start*rate)
        sound[pos:pos+len(clip)] += clip
    for start,length in ((.65,.30),(1.10,.35)):
        t = np.arange(round(length*rate))/rate
        noise = rng.normal(0,1,len(t))
        # Dry, uneven friction with fine thread clicks, no synthetic sine beep.
        scrape = np.convolve(noise,[.25,.5,.25],mode='same')
        env = np.sin(np.pi*np.arange(len(t))/len(t))**.6
        mix(start, .085*scrape*env*(.55+.45*np.cos(t*math.tau*29)**8))
    for start in (1.51,):
        t = np.arange(round(.06*rate))/rate
        mix(start,rng.normal(0,.09,len(t))*np.exp(-t*65))
    src = ASSETS / 'sounds/food/energy.ogg'
    raw = subprocess.run(['ffmpeg','-v','error','-i',str(src),'-f','f32le','-ac','1','-ar',str(rate),'-'],
                         check=True,capture_output=True).stdout
    samples = np.frombuffer(raw,dtype='<f4')
    for origin,dest,length in ((2.98,2.70,.37),(3.75,3.65,.36)):
        clip = samples[round(origin*rate):round((origin+length)*rate)].copy()
        fade = min(300,len(clip)//2)
        clip[:fade] *= np.linspace(0,1,fade)
        clip[-fade:] *= np.linspace(1,0,fade)
        mix(dest,clip*.7)
    output = ASSETS / 'sounds/food/synthetic.ogg'
    subprocess.run(['ffmpeg','-y','-v','error','-f','f32le','-ar',str(rate),'-ac','1','-i','-',
                    '-c:a','libvorbis','-q:a','5',str(output)],input=sound.astype('<f4').tobytes(),check=True)


def main():
    textures()
    materials = ('synthetic_label', 'synthetic_steel', 'synthetic_cap', 'dark')
    (MODELS / 'synthetic.mtl').write_text(''.join(
        f'newmtl {name}\nKd 1 1 1\nmap_Kd examplemod:models/food/{name}\n\n' for name in materials), encoding='utf-8')
    can(False)
    can(True)
    lid = Mesh()
    # Cap mesh coordinates are relative to its seat, not bottle centre.
    cap(lid, 0)
    lid.save('synthetic_lid')
    from generate_kitchen_icons import render_mesh
    render_mesh('synthetic', 'synthetic')
    audio()
    print('Synthetic: closed/open native bottle, screw cap, three maps, inventory icon and 5.4s audio generated.')


if __name__ == '__main__':
    main()
