"""Inspect installed ZCraft JSON models with their textures, without a game.

Each contact-sheet card shows opposing views of the SOUTH blockstate, resolved
parents/textures and authored element rotations. Output is task-local preview.
"""
import argparse
import io
import json
import math
import zipfile
from functools import lru_cache
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from dress_agroprom import INSTANCE
from dress_nii_offices import rotate


NORMALS={'north':(0,0,-1),'south':(0,0,1),'west':(-1,0,0),'east':(1,0,0),'up':(0,1,0),'down':(0,-1,0)}


class Models:
    def __init__(self):
        self.jar=zipfile.ZipFile(INSTANCE/'mods/Zcraft_Decorations-1.0.1.jar')

    @lru_cache(None)
    def model(self,name):
        ns,key=name.split(':')
        child=json.loads(self.jar.read(f'assets/{ns}/models/{key}.json'))
        parent=self.model(child['parent']) if child.get('parent','').startswith('zcraft_decorations:') else {}
        return {**parent,**child,'textures':{**parent.get('textures',{}),**child.get('textures',{})}}

    @lru_cache(None)
    def texture(self,path):
        if ':' not in path:path='zcraft_decorations:'+path
        ns,key=path.split(':')
        return np.array(Image.open(io.BytesIO(self.jar.read(f'assets/{ns}/textures/{key}.png'))).convert('RGBA'))

    def faces(self,name,facing='south'):
        variants=json.loads(self.jar.read(f'assets/zcraft_decorations/blockstates/{name}.json'))['variants']
        v=variants['facing='+facing];assert isinstance(v,dict)
        m=self.model(v['model']);result=[]
        for e in m['elements']:
            x,y,z=e['from'];X,Y,Z=e['to']
            quads={'north':[[x,Y,z],[X,Y,z],[X,y,z],[x,y,z]],
                   'south':[[X,Y,Z],[x,Y,Z],[x,y,Z],[X,y,Z]],
                   'west':[[x,Y,z],[x,Y,Z],[x,y,Z],[x,y,z]],
                   'east':[[X,Y,Z],[X,Y,z],[X,y,z],[X,y,Z]],
                   'up':[[x,Y,z],[X,Y,z],[X,Y,Z],[x,Y,Z]],
                   'down':[[x,y,Z],[X,y,Z],[X,y,z],[x,y,z]]}
            for side,f in e['faces'].items():
                coords=quads[side]
                if 'rotation' in e:
                    r=e['rotation'];coords=[rotate(c,r['axis'],r['angle'],r['origin'],r.get('rescale',False)) for c in coords]
                coords=[rotate([a/16 for a in c],'y',-v.get('y',0),[.5,.5,.5]) for c in coords]
                if v.get('x'):coords=[rotate(c,'x',v['x'],[.5,.5,.5]) for c in coords]
                n=np.array(NORMALS[side],dtype=float)
                if 'rotation' in e:
                    r=e['rotation'];n=np.array(rotate(n,r['axis'],r['angle'],[0,0,0]))
                n=np.array(rotate(n,'y',-v.get('y',0),[0,0,0]))
                n/=np.linalg.norm(n)
                u0,v0,u1,v1=f.get('uv',[0,0,16,16]);uv=np.array([[u0,v0],[u1,v0],[u1,v1],[u0,v1]],dtype=float)/16
                uv=np.roll(uv,-int(f.get('rotation',0))//90,axis=0)
                tex=f['texture'];seen=set()
                while tex.startswith('#'):
                    assert tex not in seen;seen.add(tex);tex=m['textures'][tex[1:]]
                result.append((np.array(coords),uv,n,self.texture(tex)))
        return result


def render(faces,azimuth,size=(235,260)):
    az,el=np.radians([azimuth,23]);cam=np.array([np.sin(az)*np.cos(el),np.sin(el),-np.cos(az)*np.cos(el)])
    right=np.cross(cam,[0,1,0]);right/=np.linalg.norm(right);up=np.cross(right,cam);basis=np.stack([right,-up,cam])
    points=np.concatenate([f[0] for f in faces]);center=(points.min(axis=0)+points.max(axis=0))/2
    projected=(basis@(points-center).T).T
    w,h=size;scale=min((w-16)/max(.1,np.ptp(projected[:,0])),(h-36)/max(.1,np.ptp(projected[:,1])),170)
    frame=np.full((h,w,3),(35,40,43),dtype=np.uint8);depth=np.full((h,w),-np.inf)
    light=np.array([-.4,.85,-.45]);light/=np.linalg.norm(light)
    for coords,uv,normal,texture in faces:
        if np.dot(normal,cam)<-1e-6:continue
        p=(basis@(coords-center).T).T;p[:,:2]=p[:,:2]*scale+[w/2,h/2]
        shade=.62+.38*max(0,np.dot(normal,light));th,tw=texture.shape[:2]
        for ids in ([0,1,2],[0,2,3]):
            tri=p[ids];tex=uv[ids];A,B,C=tri
            left,top=np.maximum(np.floor(tri[:,:2].min(axis=0)).astype(int),0)
            rx,by=np.minimum(np.ceil(tri[:,:2].max(axis=0)).astype(int),[w-1,h-1])
            if rx<left or by<top:continue
            den=(B[1]-C[1])*(A[0]-C[0])+(C[0]-B[0])*(A[1]-C[1])
            if abs(den)<1e-9:continue
            xx,yy=np.meshgrid(np.arange(left,rx+1)+.5,np.arange(top,by+1)+.5)
            a=((B[1]-C[1])*(xx-C[0])+(C[0]-B[0])*(yy-C[1]))/den
            b=((C[1]-A[1])*(xx-C[0])+(A[0]-C[0])*(yy-C[1]))/den;c=1-a-b
            z=a*A[2]+b*B[2]+c*C[2];block=depth[top:by+1,left:rx+1]
            coordsuv=a[...,None]*tex[0]+b[...,None]*tex[1]+c[...,None]*tex[2]
            tx=np.clip((coordsuv[...,0]*tw).astype(int),0,tw-1);ty=np.clip((coordsuv[...,1]*tw).astype(int),0,th-1)
            pixels=texture[ty,tx];mask=(a>=-1e-5)&(b>=-1e-5)&(c>=-1e-5)&(z>block)&(pixels[:,:,3]>32)
            rgb=np.clip(pixels[:,:,:3]*shade,0,255).astype('uint8')
            frame[top:by+1,left:rx+1][mask]=rgb[mask];block[mask]=z[mask]
    out=Image.fromarray(frame);d=ImageDraw.Draw(out)
    length=max(1,round(scale));d.line((12,h-13,12+length,h-13),fill=(232,204,133),width=2);d.text((12,h-29),'1 m',fill=(232,204,133))
    return out


def main():
    a=argparse.ArgumentParser();a.add_argument('--names',required=True);a.add_argument('--output',type=Path,required=True)
    args=a.parse_args();args.output.mkdir(parents=True,exist_ok=True)
    models=Models();names=args.names.split(',');cards=[]
    font=ImageFont.truetype('C:/Windows/Fonts/arial.ttf',17)
    for first in range(0,len(names),6):
        page=Image.new('RGB',(1000,1035),(22,27,30));draw=ImageDraw.Draw(page)
        for i,name in enumerate(names[first:first+6]):
            faces=models.faces(name);p=np.concatenate([f[0] for f in faces]);lo=p.min(axis=0);hi=p.max(axis=0)
            x=(i%2)*500;y=(i//2)*345
            draw.text((x+12,y+8),name,font=font,fill=(240,231,209))
            draw.text((x+12,y+30),'SOUTH | NW / SE | '+ ' x '.join(f'{v:.2f}' for v in hi-lo)+' m',fill=(175,185,192))
            page.paste(render(faces,-35),(x+10,y+54));page.paste(render(faces,145),(x+255,y+54))
            cards.append(dict(id=name,facing='south',min=lo.tolist(),max=hi.tolist(),elements=len(faces)))
        path=args.output/f'models-{first//6+1}.png';page.save(path);print(path,flush=True)
    (args.output/'geometry.json').write_text(json.dumps(cards,indent=2),encoding='utf8')
    models.jar.close()


if __name__=='__main__':main()
