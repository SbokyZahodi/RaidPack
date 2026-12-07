"""Authored Project Y welded storage tank: shared game/BlueMap mesh and texture.

All dimensions are metres. No Minecraft textures or assembled vanilla blocks.
The OBJ is an editable source export; both renderers consume the same JSON mesh.
"""
from pathlib import Path
import hashlib
import json
import math
import random
import shutil
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[3]
ASSETS=ROOT/'mods/05-project-y-content/src/main/resources/assets/examplemod'
COMPAT=ROOT/'_dev/tools/bluemap/compat/framedblocks/resources'
SEGMENTS=96
RADIUS=6.8
BODY=6.75
ROOF=.5
faces=[]
groups={}
group=''


def face(points,uvs=None,normals=None):
    if uvs is None:uvs=[(.04,.79),(.04,.85),(.25,.85),(.25,.79)]
    if normals is None:
        a,b,c=map(np.array,points[:3]);n=np.cross(b-a,c-a)
        if np.linalg.norm(n)<1e-8:n=np.cross(c-a,np.array(points[3])-a)
        if np.linalg.norm(n)<1e-8:return
        n=n/np.linalg.norm(n);normals=[n]*4
    vertices=[[round(float(v),6) for v in (*p,*uv,*n)] for p,uv,n in zip(points,uvs,normals)]
    faces.append(vertices);groups[group]=groups.get(group,0)+1


def ring(r0,y0,r1,y1,center=(0,0,0),axis='y',skin=False):
    def transform(p):
        x,y,z=p
        if axis=='z':x,y,z=x,-z,y
        return x+center[0],y+center[1],z+center[2]
    def normal(a):
        n=np.array([(y1-y0)*math.cos(a),r0-r1,(y1-y0)*math.sin(a)])
        n/=np.linalg.norm(n)
        return (n[0],-n[2],n[1]) if axis=='z' else n
    for i in range(SEGMENTS):
        a,b=2*math.pi*i/SEGMENTS,2*math.pi*(i+1)/SEGMENTS
        pts=[transform((r0*math.cos(a),y0,r0*math.sin(a))),
             transform((r1*math.cos(a),y1,r1*math.sin(a))),
             transform((r1*math.cos(b),y1,r1*math.sin(b))),
             transform((r0*math.cos(b),y0,r0*math.sin(b)))]
        u0,u1=i/SEGMENTS,(i+1)/SEGMENTS
        uv=[(u0,.72),(u0,.02),(u1,.02),(u1,.72)] if skin else [(u0,.78),(u0,.86),(u1,.86),(u1,.78)]
        face(pts,uv,[normal(a),normal(a),normal(b),normal(b)])


def disk(radius,y,center=(0,0,0),axis='y',roof=False):
    def p(x,z):return (x+center[0],y+center[1],z+center[2]) if axis=='y' else (x+center[0],-z+center[1],y+center[2])
    for i in range(SEGMENTS):
        a,b=2*math.pi*i/SEGMENTS,2*math.pi*(i+1)/SEGMENTS
        pts=[p(0,0),p(radius*math.cos(b),radius*math.sin(b)),p(radius*math.cos(a),radius*math.sin(a))]
        pts.append(pts[-1])
        uvs=[(.75+.12*(x/max(radius,1)+1),.75+.12*(z/max(radius,1)+1)) for x,z in [(0,0),(radius*math.cos(b),radius*math.sin(b)),(radius*math.cos(a),radius*math.sin(a)),(radius*math.cos(a),radius*math.sin(a))]]
        face(pts,uvs)


def box(a,b):
    x,y,z=a;u,v,w=b
    for pts in [[(x,y,z),(x,v,z),(u,v,z),(u,y,z)],[(x,y,w),(u,y,w),(u,v,w),(x,v,w)],
                [(x,y,z),(x,y,w),(x,v,w),(x,v,z)],[(u,y,z),(u,v,z),(u,v,w),(u,y,w)],
                [(x,v,z),(x,v,w),(u,v,w),(u,v,z)],[(x,y,z),(u,y,z),(u,y,w),(x,y,w)]]:face(pts)


def texture():
    rng=np.random.default_rng(812011)
    size=1024
    fine=rng.normal(0,2.1,(size,size))
    broad=np.array(Image.fromarray(rng.integers(0,255,(32,32),dtype=np.uint8)).resize((size,size),Image.Resampling.BICUBIC),dtype=float)/255
    medium=np.array(Image.fromarray(rng.integers(0,255,(128,128),dtype=np.uint8)).resize((size,size),Image.Resampling.BICUBIC),dtype=float)/255
    yy,xx=np.mgrid[:size,:size]
    stripe=np.sin(xx/42)*1.5+np.cos(xx/9)*.7
    metal=133+(broad-.5)*22+(medium-.5)*6+fine+stripe
    data=np.stack([metal*.96,metal*.99,metal*1.01],axis=2)
    # Irregular oxidised patches grow down from weld seams, not uniform orange noise.
    rust=np.zeros((size,size),dtype=np.uint8)
    im=Image.fromarray(rust);d=ImageDraw.Draw(im);random.seed(812011)
    for _ in range(105):
        x=random.randrange(size);y=random.choice([84,247,411,576,712])+random.randrange(-15,20)
        w=random.randrange(1,10);h=random.randrange(8,95)
        d.ellipse((x-w,y,x+w,y+h),fill=random.randrange(60,210))
    mask=np.array(im.filter(ImageFilter.GaussianBlur(2)),dtype=float)/255
    mask*=np.clip((medium-.22)*2.5,0,1)
    rust_color=np.stack([94+medium*27,56+medium*15,33+medium*11],axis=2)
    data=data*(1-mask[:,:,None])+rust_color*mask[:,:,None]
    result=Image.fromarray(np.uint8(np.clip(data,0,255)))
    draw=ImageDraw.Draw(result)
    for y in [84,247,411,576,712]:
        draw.line((0,y,size,y),fill=(78,83,83),width=2)
        draw.line((0,y+2,size,y+2),fill=(165,167,163),width=1)
    # Offset vertical plate joints, with small real-world weld width.
    for row,(ya,yb) in enumerate(zip([20,84,247,411,576],[84,247,411,576,738])):
        for x in range(20+(row%2)*27,size,54):
            draw.line((x,ya,x,yb),fill=(102,106,105),width=1)
    draw.rectangle((0,778,1023,890),fill=(68,73,71))
    for y in range(778,891):
        value=72+int(18*math.sin((y-778)/112*math.pi))
        draw.line((0,y,1023,y),fill=(value-3,value,value-1))
    result.save(HERE/'agroprom_storage_tank.png')


def main():
    global group
    texture()
    group='welded steel shell';ring(RADIUS,.18,RADIUS,BODY,skin=True)
    group='grounded base ring';ring(6.9,0,6.9,.18);ring(6.9,.18,RADIUS,.18)
    group='circumferential stiffeners'
    for y in [.24,2.15,4.3,6.65]:
        ring(RADIUS,y-.045,RADIUS+.055,y);ring(RADIUS+.055,y,RADIUS,y+.045)
    group='shallow conical roof';ring(6.84,BODY,0,BODY+ROOF)
    group='closed maintenance hatch';ring(.5,7.25,.5,7.43);disk(.5,7.43)
    box((-.18,7.43,-.045),(.18,7.5,.045))
    group='roof breather'
    ring(.105,7.09,.105,7.84,(-1.7,0,-.7));ring(.22,7.84,.22,7.91,(-1.7,0,-.7));disk(.22,7.91,(-1.7,0,-.7))
    group='drain nozzle and bolted flange'
    ring(.12,6.71,.12,7.25,(0,1.1,0),axis='z')
    ring(.235,7.18,.235,7.24,(0,1.1,0),axis='z');disk(.235,7.24,(0,1.1,0),axis='z')
    # Narrow supporting saddle and valve handle, modelled in metres rather than blocks.
    box((-.08,.15,6.66),(.08,.99,6.78));box((-.28,1.32,7.15),(.28,1.36,7.19))
    mesh={'format':1,'radius':RADIUS,'body_height':BODY,'roof_rise':ROOF,'segments':SEGMENTS,
          'texture':'examplemod:textures/block/agroprom_storage_tank.png','groups':groups,'faces':faces}
    raw=json.dumps(mesh,separators=(',',':')).encode()
    (HERE/'agroprom_storage_tank.mesh.json').write_bytes(raw)
    # Standard editable geometry export with exactly the same vertices and UVs.
    lines=['# Project Y authored storage tank, metres','mtllib agroprom_storage_tank.mtl','usemtl galvanized_steel']
    for quad in faces:
        for v in quad:lines.append('v '+' '.join(str(x) for x in v[:3]))
    for quad in faces:
        for v in quad:lines.append(f'vt {v[3]} {1-v[4]}')
    for quad in faces:
        for v in quad:lines.append('vn '+' '.join(str(x) for x in v[5:]))
    for i in range(len(faces)):lines.append('f '+' '.join(f'{4*i+j}/{4*i+j}/{4*i+j}' for j in range(1,5)))
    (HERE/'agroprom_storage_tank.obj').write_text('\n'.join(lines)+'\n',encoding='utf8')
    (HERE/'agroprom_storage_tank.mtl').write_text('newmtl galvanized_steel\nKd 1 1 1\nmap_Kd agroprom_storage_tank.png\n',encoding='utf8')
    for dest in [ASSETS/'structures/agroprom_storage_tank.mesh.json',COMPAT/'projecty/agroprom_storage_tank.mesh.json']:
        dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(raw)
    for dest in [ASSETS/'textures/block/agroprom_storage_tank.png',COMPAT/'assets/examplemod/textures/block/agroprom_storage_tank.png']:
        dest.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(HERE/'agroprom_storage_tank.png',dest)
    for name in ['agroprom_storage_tank','agroprom_storage_tank_part']:
        p=ASSETS/'blockstates'/f'{name}.json';p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text(json.dumps({'multipart':[{'apply':{'model':'examplemod:block/agroprom_storage_tank_empty'}}]},indent=2)+'\n')
    p=ASSETS/'models/block/agroprom_storage_tank_empty.json';p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text(json.dumps({'textures':{'particle':'examplemod:block/agroprom_storage_tank'},'elements':[]},indent=2)+'\n')
    report={'faces':len(faces),'segments':SEGMENTS,'mesh_sha256':hashlib.sha256(raw).hexdigest(),
            'bounds':[[min(v[i] for f in faces for v in f),max(v[i] for f in faces for v in f)] for i in range(3)],'groups':groups}
    (HERE/'export.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps(report),flush=True)


if __name__=='__main__':main()
