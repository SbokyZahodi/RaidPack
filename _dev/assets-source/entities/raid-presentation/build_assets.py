"""Authored metre-scale event assets. Python 3, numpy, Pillow; no vanilla assets.

material-source.png is the original ImageGen diffuse sheet. Its four quadrants
are packed into an atlas alongside authored instrument/stencil/decal tiles.
The JSON and OBJ exports describe the same geometry used by the game/preview.
"""
from pathlib import Path
import json
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod'
MESH = ASSETS / 'models/events'
TEX = ASSETS / 'textures/events'
MESH.mkdir(parents=True, exist_ok=True)
TEX.mkdir(parents=True, exist_ok=True)
S = 256
atlas = Image.new('RGB', (1024, 1024), (26, 29, 28))
source = Image.open(HERE / 'material-source.png').convert('RGB')
w, h = source.size
for i in range(4):
    x, y = i % 2, i // 2
    tile = source.crop((x*w//2, y*h//2, (x+1)*w//2, (y+1)*h//2))
    atlas.paste(tile.resize((S, S), Image.Resampling.LANCZOS), (i*S, 0))

def tile(i, base):
    im = Image.new('RGB', (S, S), base)
    return im, ImageDraw.Draw(im)

def font(size):
    return ImageFont.truetype('C:/Windows/Fonts/consola.ttf', size)

def save_tile(i, im):
    atlas.paste(im, ((i % 4)*S, (i // 4)*S))

# Plain white tint tile and muted, physically painted hazard strip.
save_tile(4, Image.new('RGB', (S, S), 'white'))
im, d = tile(5, (32, 33, 28))
for x in range(-S, S*2, 48):
    d.polygon([(x, S), (x+23, S), (x+S+23, 0), (x+S, 0)], fill=(154, 122, 53))
rng = np.random.default_rng(121126)
for _ in range(320):
    x, y = rng.integers(0, S, 2)
    d.line((int(x), int(y), int(x)+int(rng.integers(1, 8)), int(y)), fill=(62, 65, 54))
save_tile(5, im)
# Instrument display: scale and trace only, no lettering, no fictitious HUD over the world.
im, d = tile(6, (10, 18, 19))
for x in range(8, 256, 24): d.line((x, 28, x, 214), fill=(21, 37, 36))
for y in range(30, 220, 24): d.line((6, y, 249, y), fill=(21, 37, 36))
trace = [(x, 105 + int(7*math.sin(x*.13) + 3*math.sin(x*.37))) for x in range(10, 246)]
d.line(trace, fill=(146, 169, 111), width=2)
save_tile(6, im)
im, d = tile(9, (26, 29, 28))
d.arc((16, 16, 240, 240), 180, 360, fill=(159, 164, 137), width=3)
for a in np.linspace(math.pi, 2*math.pi, 19):
    d.line((128+104*math.cos(a), 128+104*math.sin(a), 128+93*math.cos(a), 128+93*math.sin(a)), fill=(153, 160, 135), width=2)
d.line((128, 128, 86, 47), fill=(185, 163, 110), width=4)
save_tile(9, im)
atlas.save(TEX / 'field_equipment.png')

# Purpose-built translucent VFX masks. No portaled particles or painted glow in the model atlas.
n = 128
yy, xx = np.mgrid[:n, :n] / (n-1)*2-1
r = np.hypot(xx, yy)
for name, alpha in (
    ('corona', np.exp(-((r-.62)/.10)**2)*.32 + np.exp(-((r-.68)/.26)**2)*.07),
    ('smoke', np.clip(1-r, 0, 1)**2*(.70+.18*np.sin(xx*16+yy*9)*np.sin(yy*13))),
    ('dust', np.clip(1-r, 0, 1)**3),
):
    pixels = np.full((n,n,4), 255, dtype=np.uint8)
    pixels[:,:,3] = (np.clip(alpha, 0, 1)*255).astype(np.uint8)
    Image.fromarray(pixels).save(TEX / f'{name}.png')
# Accretion ribbon: a narrow feathered strip with irregular, restrained streams.
yy, xx = np.mgrid[:64, :512]
edge = np.sin(np.pi*yy/63)**2
streak = .25 + .40*(.5+.5*np.sin(xx*.12+yy*.15))**4 + .24*(.5+.5*np.sin(xx*.047-yy*.23))**7
p = np.full((64,512,4), 255, dtype=np.uint8)
p[:,:,3] = (edge*streak*190).astype(np.uint8)
Image.fromarray(p).save(TEX / 'accretion.png')


class Model:
    def __init__(self): self.faces = []

    def face(self, points, material=0, color=(255,255,255), uv=None):
        a, b, c = np.array(points[:3], dtype=float)
        normal = np.cross(b-a, c-a)
        length = np.linalg.norm(normal)
        if length < 1e-10: return
        normal /= length
        x, y = material % 4, material // 4
        # Inset avoids sampling an adjacent tile at a distance.
        uv = uv or ((.992,.992),(.992,.008),(.008,.008),(.008,.992))
        self.faces.append({'color': list(color), 'v': [[*map(float, pt), (x+u)/4, (y+v)/4, *normal.tolist()]
                                                     for pt, (u,v) in zip(points, uv)]})

    def box(self, a, b, mat=0, color=(255,255,255), bevel=0):
        x,y,z = a; X,Y,Z = b
        if bevel:
            s = min(bevel, (X-x)/3, (Z-z)/3)
            poly = [(x+s,z),(X-s,z),(X,z+s),(X,Z-s),(X-s,Z),(x+s,Z),(x,Z-s),(x,z+s)]
            for i, (px,pz) in enumerate(poly):
                qx,qz=poly[(i+1)%8]
                self.face([(px,y,pz),(px,Y,pz),(qx,Y,qz),(qx,y,qz)],mat,color)
            for i in range(1,7):
                self.face([(poly[0][0],Y,poly[0][1]),(poly[i+1][0],Y,poly[i+1][1]),
                           (poly[i][0],Y,poly[i][1]),(poly[i][0],Y,poly[i][1])],mat,color)
                self.face([(poly[0][0],y,poly[0][1]),(poly[i][0],y,poly[i][1]),
                           (poly[i+1][0],y,poly[i+1][1]),(poly[i+1][0],y,poly[i+1][1])],mat,color)
            return
        for pts in (
            [(x,y,z),(x,Y,z),(X,Y,z),(X,y,z)], [(X,y,Z),(X,Y,Z),(x,Y,Z),(x,y,Z)],
            [(x,y,Z),(x,Y,Z),(x,Y,z),(x,y,z)], [(X,y,z),(X,Y,z),(X,Y,Z),(X,y,Z)],
            [(x,Y,z),(x,Y,Z),(X,Y,Z),(X,Y,z)], [(x,y,Z),(x,y,z),(X,y,z),(X,y,Z)],
        ): self.face(pts,mat,color)

    def tube(self, start, end, radius, mat=1, color=(255,255,255), segments=12, end_radius=None):
        a,b=np.array(start,float), np.array(end,float)
        direction=b-a; direction/=np.linalg.norm(direction)
        right=np.cross(direction, [0,1,0] if abs(direction[1])<.95 else [1,0,0])
        right/=np.linalg.norm(right); up=np.cross(direction,right)
        rr=radius if end_radius is None else end_radius
        for i in range(segments):
            t0,t1=i*math.tau/segments,(i+1)*math.tau/segments
            u=right*math.cos(t0)+up*math.sin(t0); v=right*math.cos(t1)+up*math.sin(t1)
            self.face([a+u*radius,a+v*radius,b+v*rr,b+u*rr],mat,color)
            self.face([a,a+v*radius,a+u*radius,a+u*radius],mat,color)
            self.face([b,b+u*rr,b+v*rr,b+v*rr],mat,color)

    def path(self, points, radius, mat=3, color=(255,255,255), segments=6):
        for a,b in zip(points,points[1:]): self.tube(a,b,radius,mat,color,segments)

    def export(self,name):
        data={'format':1,'units':'metres','faces':self.faces}
        content=json.dumps(data,separators=(',',':'))
        (MESH / f'{name}.mesh.json').write_text(content,encoding='utf-8')
        (HERE / f'{name}.mesh.json').write_text(content,encoding='utf-8')
        obj=['# Project Y authored event mesh; metres, Y up','mtllib field_equipment.mtl','usemtl field_equipment']
        for f in self.faces:
            for v in f['v']: obj.append('v '+' '.join(f'{x:.6f}' for x in v[:3]))
        for f in self.faces:
            for v in f['v']: obj.append(f'vt {v[3]:.6f} {1-v[4]:.6f}')
        for i in range(len(self.faces)):
            indices=[i*4+j+1 for j in range(4)]
            obj.append('f '+' '.join(f'{v}/{v}' for v in indices))
        (HERE / f'{name}.obj').write_text('\n'.join(obj),encoding='utf-8')
        print(name, len(self.faces), 'quads')


crate=Model()
# Low, load-bearing air transport skid, a chamfered sealed shell, and a separate gasket/lid.
for x in (-.56,.56):
    crate.box((x-.09,.0,-.51),(x+.09,.14,.51),3,bevel=.035)
crate.box((-.76,.14,-.49),(.76,.23,.49),1,bevel=.055)
crate.box((-.72,.23,-.46),(.72,.86,.46),0,bevel=.065)
crate.box((-.735,.855,-.475),(.735,.89,.475),3,bevel=.045)
crate.box((-.76,.89,-.50),(.76,.995,.50),0,bevel=.06)
for z in (-.405,.405):
    for x in (-.66,.66):
        crate.box((x-.047,.23,z-.055),(x+.047,.88,z+.055),1,bevel=.02)
for x in (-.43,.43):
    crate.box((x-.055,.23,-.482),(x+.055,1.012,.482),3)
    # Actual webbing crosses the top of the load, with locks on the accessible face.
    crate.box((x-.076,.53,-.51),(x+.076,.69,-.48),1,bevel=.015)
    crate.box((x-.04,.565,-.521),(x+.04,.655,-.509),3)
    for z in (-.40,.40):
        crate.tube((x,1.01,z),(x,1.08,z),.042,1,segments=8)
for z in (-.24,.24):
    for x in (-.74,.74):
        crate.path([(x,.54,z-.11),(x*1.075,.58,z-.11),(x*1.075,.58,z+.11),(x,.54,z+.11)],.018,1)
for z in (-.48,.48):
    for x in (-.26,.26):
        crate.box((x-.032,.77,z-.026),(x+.032,.94,z+.026),1)
crate.box((-.10,.94,-.505),(.10,.98,-.50),5)
# Signal-smoke pot mounted at rear, clearly separate from the sealed cargo.
crate.tube((.60,.25,.51),(.60,.55,.51),.07,0)
crate.tube((.60,.55,.51),(.60,.58,.51),.073,1)
crate.export('air_cargo')

unit=Model()
for x in (-.55,.55):
    unit.box((x-.07,0,-.58),(x+.07,.09,.58),3,bevel=.03)
unit.box((-.68,.09,-.50),(.68,.18,.50),1,bevel=.06)
unit.box((-.57,.18,-.42),(.57,.91,.42),0,(204,211,190),bevel=.05)
# Independently serviceable front door, hinges and a handle.
unit.box((-.51,.25,-.437),(.13,.83,-.42),1,(195,205,194),bevel=.02)
for y in (.34,.71): unit.tube((-.49,y,-.452),(-.49,y+.065,-.452),.016,1,segments=8)
unit.path([(.075,.43,-.45),(.075,.43,-.49),(.075,.59,-.49),(.075,.59,-.45)],.012,1)
# Cooling bank on the rear, with open gaps and a protected motor body.
unit.tube((0,.56,.39),(0,.56,.58),.23,3,segments=20)
for x in (-.45,-.35,-.25,.25,.35,.45):
    unit.box((x-.012,.26,.45),(x+.012,.86,.58),1,(158,168,160))
# Power pack at the left, cylindrical capacitor bank at the right.
unit.box((-.78,.2,-.3),(-.58,.73,.3),3,bevel=.03)
for z in (-.22,.06,.30):
    unit.tube((.66,.20,z),(.66,.83,z),.09,1,(189,199,184),segments=16)
    for y in (.29,.70): unit.tube((.66,y,z),(.66,y+.033,z),.10,3,segments=12)
# Control head sits on the load-bearing body. Recessed screen, hood, analog gauge, knobs.
unit.box((-.52,.91,-.42),(.52,1.40,.42),0,(203,210,189),bevel=.05)
unit.box((-.48,1.04,-.464),(.10,1.35,-.419),3,bevel=.025)
unit.face([(-.445,1.075,-.468),(-.445,1.315,-.468),(.065,1.315,-.468),(.065,1.075,-.468)],6)
unit.box((-.52,1.35,-.52),(.14,1.39,-.40),1)
unit.face([(.15,1.13,-.437),(.15,1.32,-.437),(.35,1.32,-.437),(.35,1.13,-.437)],9)
for x in (-.38,-.17,.05,.27):
    unit.tube((x,.975,-.428),(x,.975,-.48),.024,3,segments=10)
    unit.box((x-.002,.981,-.487),(x+.003,.997,-.48),4,(169,170,146))
# Upper inductor has a real core, insulation rings, copper winding and protective rails.
unit.tube((0,1.40,0),(0,1.52,0),.28,1,segments=24)
unit.tube((0,1.52,0),(0,2.13,0),.115,3,segments=20)
for y in (1.56,1.69,1.82,1.95,2.08):
    unit.tube((0,y,0),(0,y+.033,0),.22,1,(163,135,93),segments=24)
    unit.tube((0,y-.02,0),(0,y,0),.24,3,segments=24)
for a in np.linspace(0,math.tau,4,endpoint=False):
    x,z=math.cos(a)*.285,math.sin(a)*.285
    unit.tube((x,1.42,z),(x,2.20,z),.015,1,segments=6)
unit.tube((0,2.17,0),(0,2.22,0),.32,1,segments=24)
# Grounding cables are supported, attached and contained inside the installation footprint.
for side in (-1,1):
    points=[(side*.48,.83,.23),(side*.75,.75,.28),(side*.83,.28,.32),(side*.84,.11,.29),
            (side*.78,.07,-.12),(side*.74,.10,-.43)]
    unit.path(points,.021,3)
    unit.tube((side*.76,0,-.44),(side*.76,.22,-.44),.025,1,segments=8)
unit.box((.40,1.41,-.17),(.46,1.48,-.11),3)
unit.export('rift_stabilizer')

# Dome exported for the review; runtime deforms this same analytical surface.
canopy=Model()
for j in range(8):
    r0,r1=max(.025,j/8),(j+1)/8
    for i in range(48):
        def point(r,a):
            return (2.45*r*math.cos(a),1.0+3.9-1.05*r*r+.045*math.cos(a*24)*r*r,2.45*r*math.sin(a))
        a,b=i*math.tau/48,(i+1)*math.tau/48
        surface=[(r0,a),(r0,b),(r1,b),(r1,a)]
        canopy.face([point(r,angle) for r,angle in surface],2,
                    (217,214,199) if i%6<3 else (194,196,175),
                    uv=[(.5+.488*r*math.cos(angle),.5+.488*r*math.sin(angle)) for r,angle in surface])
for i in range(16):
    a=i*math.tau/16
    canopy.path([(.43 if math.cos(a)>=0 else -.43,1.04,.4 if math.sin(a)>=0 else -.4),
                 (2.45*math.cos(a),3.85+.045*math.cos(a*24),2.45*math.sin(a))],.008,2,segments=4)
canopy.export('cargo_canopy')
(HERE/'field_equipment.mtl').write_text('newmtl field_equipment\nKd 1 1 1\nmap_Kd ../../../../mods/02-project-y-ai/src/main/resources/assets/examplemod/textures/events/field_equipment.png\n',encoding='utf-8')
print('Texture atlas and VFX masks exported to', TEX)
