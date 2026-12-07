"""Software-render the exported 3D asset for inspection; no game/UI/GL startup."""
import json
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / 'mods/01-project-y-core/src/main/resources/assets'
data = json.loads((ASSETS/'examplemod/models/pda/field_terminal.json').read_text(encoding='utf-8'))
detail = '--detail' in sys.argv
icon = '--icon' in sys.argv
if detail and icon:
    sys.exit('Choose either --detail or --icon.')
W,H = (960,720) if detail else (1440,920)
image = np.full((H,W,3), (20,26,31), dtype=np.uint8)
depth = np.zeros((H,W), dtype=np.float64)
if icon:
    angles = (22, 14)
elif detail:
    angles = (18, 14)
else:
    angles = (12, 9)
yaw,pitch = map(math.radians, angles)
ry = np.array([[math.cos(yaw),0,math.sin(yaw)],[0,1,0],[-math.sin(yaw),0,math.cos(yaw)]])
rx = np.array([[1,0,0],[0,math.cos(pitch),-math.sin(pitch)],[0,math.sin(pitch),math.cos(pitch)]])
rotation = rx @ ry
distance,scale=38,220 if detail else 62
target=np.array([-8.6,4.65,.22]) if detail else np.zeros(3)
light=np.array([-.35,.65,1]); light=light/np.linalg.norm(light)
exposure = 1.7 if icon else 1.0
textures=[]
for material in data['materials']:
    domain,path=material['texture'].split(':',1)
    textures.append(np.asarray(Image.open(ASSETS/domain/path).convert('RGB'),dtype=np.float64))


def triangle(vs, mat, shade):
    xyz=(np.array([v[:3] for v in vs])-target) @ rotation.T
    q=1/(distance-xyz[:,2])
    screen=np.stack([W/2+xyz[:,0]*q*distance*scale,H*.52-xyz[:,1]*q*distance*scale],axis=1)
    x0=max(0,math.floor(screen[:,0].min())); x1=min(W-1,math.ceil(screen[:,0].max()))
    y0=max(0,math.floor(screen[:,1].min())); y1=min(H-1,math.ceil(screen[:,1].max()))
    if x0>x1 or y0>y1: return
    a,b,c=screen
    denom=(b[1]-c[1])*(a[0]-c[0])+(c[0]-b[0])*(a[1]-c[1])
    if abs(denom)<1e-7: return
    xx,yy=np.meshgrid(np.arange(x0,x1+1)+.5,np.arange(y0,y1+1)+.5)
    wa=((b[1]-c[1])*(xx-c[0])+(c[0]-b[0])*(yy-c[1]))/denom
    wb=((c[1]-a[1])*(xx-c[0])+(a[0]-c[0])*(yy-c[1]))/denom
    wc=1-wa-wb
    z=wa*q[0]+wb*q[1]+wc*q[2]
    region=depth[y0:y1+1,x0:x1+1]
    mask=(wa>=-1e-6)&(wb>=-1e-6)&(wc>=-1e-6)&(z>region)
    if not mask.any(): return
    if mat < 0:
        pixels=np.zeros((*wa.shape,3))+np.array([12,19,20])
    else:
        uv=np.array([v[3:] for v in vs])
        u=(wa*q[0]*uv[0,0]+wb*q[1]*uv[1,0]+wc*q[2]*uv[2,0])/z
        v=(wa*q[0]*uv[0,1]+wb*q[1]*uv[1,1]+wc*q[2]*uv[2,1])/z
        tex=textures[mat]; th,tw=tex.shape[:2]
        tx=np.clip(u*(tw-1),0,tw-1); ty=np.clip(v*(th-1),0,th-1)
        ix=np.floor(tx).astype(int); iy=np.floor(ty).astype(int)
        ix1=np.minimum(ix+1,tw-1); iy1=np.minimum(iy+1,th-1)
        fx=(tx-ix)[...,None]; fy=(ty-iy)[...,None]
        pixels=(tex[iy,ix]*(1-fx)+tex[iy,ix1]*fx)*(1-fy)+(tex[iy1,ix]*(1-fx)+tex[iy1,ix1]*fx)*fy
        pixels*=np.array(data['materials'][mat]['color'])/255*shade*exposure
    image[y0:y1+1,x0:x1+1][mask]=np.clip(pixels[mask],0,255).astype(np.uint8)
    region[mask]=z[mask]


for face in data['faces']:
    vs=face['vertices']
    xyz=np.array([v[:3] for v in vs])
    normal=np.cross(xyz[1]-xyz[0],xyz[2]-xyz[0]); normal/=np.linalg.norm(normal)
    normal=rotation@normal
    if normal[2]<=0: continue
    shade=.44+.56*max(0,np.dot(normal,light))
    triangle(vs[:3],face['material'],shade)
    if len(vs)==4: triangle([vs[0],vs[2],vs[3]],face['material'],shade)
hw,hh,z=data['glass']['halfWidth'],data['glass']['halfHeight'],data['glass']['z']
glass=[[-hw,-hh,z,0,1],[hw,-hh,z,1,1],[hw,hh,z,1,0],[-hw,hh,z,0,0]]
triangle(glass[:3],-1,1)
triangle([glass[0],glass[2],glass[3]],-1,1)
render = Image.fromarray(image)
if icon:
    # Coverage comes from the mesh, including the display glass.
    render.putalpha(Image.fromarray(np.where(depth > 0, 255, 0).astype(np.uint8)))
    render = render.crop(render.getbbox())
    render.thumbnail((116, 116), Image.Resampling.LANCZOS)
    canvas = Image.new('RGBA', (128, 128))
    canvas.paste(render, ((canvas.width - render.width) // 2, (canvas.height - render.height) // 2))
    output = ASSETS/'examplemod/textures/item/pda_field_terminal.png'
    canvas.save(output)
else:
    output = HERE/('field-terminal-detail.png' if detail else 'field-terminal-preview.png')
    render.save(output)
print('Offline authored-mesh render:', output)
