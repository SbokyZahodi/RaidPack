"""Author/export the approved field PDA. No game, image synthesis or texture edits."""
from __future__ import annotations

import json
import math
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod'
HALF_H = 8 * 478 / 896
PAINT_BOUNDS = (-9.62, -5.34, 10.02, 5.34)
materials = [
    {'name': 'graphite', 'texture': 'examplemod:textures/entity/pda/field_shell.png', 'color': [255, 255, 255]},
    {'name': 'paint_bevel', 'texture': 'examplemod:textures/entity/pda/field_shell.png', 'color': [190, 197, 200]},
    {'name': 'rubber', 'texture': 'examplemod:textures/entity/pda/field_rubber.png', 'color': [205, 211, 214]},
    {'name': 'rubber_groove', 'texture': 'examplemod:textures/entity/pda/field_rubber.png', 'color': [128, 135, 140]},
    {'name': 'steel', 'texture': 'examplemod:textures/entity/pda/field_metal.png', 'color': [220, 226, 230]},
    {'name': 'dark_steel', 'texture': 'examplemod:textures/entity/pda/field_metal.png', 'color': [165, 173, 181]},
    {'name': 'port', 'texture': 'examplemod:textures/entity/pda/field_rubber.png', 'color': [60, 65, 68]},
    {'name': 'rubber_edge', 'texture': 'examplemod:textures/entity/pda/field_rubber.png', 'color': [255, 255, 255]},
]
faces = []


def normal(points):
    a, b, c = points[:3]
    u, v = [b[i] - a[i] for i in range(3)], [c[i] - a[i] for i in range(3)]
    n = [u[1]*v[2]-u[2]*v[1], u[2]*v[0]-u[0]*v[2], u[0]*v[1]-u[1]*v[0]]
    length = math.sqrt(sum(x*x for x in n))
    if length < 1e-8:
        raise ValueError(f'Degenerate face: {points}')
    return [x / length for x in n]


def uv_for(p, n, mat):
    if mat >= 2:
        # Continuous world-density UVs, not a 64px tile stretched per triangle.
        axes = (0, 1) if abs(n[2]) > .5 else (0, 2) if abs(n[1]) > .5 else (2, 1)
        return .5+p[axes[0]]/21, .5-p[axes[1]]/21
    x0, y0, x1, y1 = PAINT_BOUNDS
    if abs(n[2]) > .5:
        # One continuous front/back UV: wear follows the actual outer case edge.
        return (p[0]-x0)/(x1-x0), (y1-p[1])/(y1-y0)
    if abs(n[0]) > abs(n[1]):
        return .35 + (p[2]+.9)*.25, .12 + (y1-p[1])/(y1-y0)*.76
    return .12 + (p[0]-x0)/(x1-x0)*.76, .35 + (p[2]+.9)*.25


def face(part, mat, points):
    n = normal(points)
    uvs = [uv_for(p, n, mat) for p in points]
    vertices = [[*p, *uv] for p, uv in zip(points, uvs)]
    faces.append({'part': part, 'material': mat,
                  'vertices': [[round(x, 6) for x in v] for v in vertices]})


def area(poly):
    return sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(poly, poly[1:]+poly[:1]))/2


def polygon(poly):
    return list(poly) if area(poly) > 0 else list(reversed(poly))


def profile(left, bottom, right, top, cut):
    return [(left+cut,bottom),(right-cut,bottom),(right,bottom+cut),(right,top-cut),
            (right-cut,top),(left+cut,top),(left,top-cut),(left,bottom+cut)]


def inside_triangle(p, a, b, c):
    def cross(u,v,w): return (v[0]-u[0])*(w[1]-u[1])-(v[1]-u[1])*(w[0]-u[0])
    return min(cross(a,b,p),cross(b,c,p),cross(c,a,p)) >= -1e-9


def cap(part, mat, poly, z, back=False):
    # Ear clipping handles the concave L-shaped corner protectors.
    ids = list(range(len(poly)))
    while len(ids) > 2:
        for j in range(len(ids)):
            ia, ib, ic = ids[j-1], ids[j], ids[(j+1)%len(ids)]
            a,b,c = poly[ia],poly[ib],poly[ic]
            if (b[0]-a[0])*(c[1]-b[1])-(b[1]-a[1])*(c[0]-b[0]) <= 1e-9:
                continue
            if any(inside_triangle(poly[k],a,b,c) for k in ids if k not in (ia,ib,ic)):
                continue
            pts = [(p[0],p[1],z) for p in (a,b,c)]
            face(part,mat,list(reversed(pts)) if back else pts)
            ids.pop(j)
            break
        else:
            raise ValueError(f'Cannot triangulate {part}')


def band(part, mat, a, za, b, zb):
    for i in range(len(a)):
        j = (i+1)%len(a)
        face(part,mat,[(a[i][0],a[i][1],za),(a[j][0],a[j][1],za),
                       (b[j][0],b[j][1],zb),(b[i][0],b[i][1],zb)])


def solid(part, mat, poly, back, front, bevel=.04):
    poly = polygon(poly)
    cx,cy = [sum(p[i] for p in poly)/len(poly) for i in range(2)]
    inset = [(cx+(x-cx)*(1-bevel),cy+(y-cy)*(1-bevel)) for x,y in poly]
    shoulder = front - min(.06, (front-back)*.45)
    band(part,mat,poly,back,poly,shoulder)
    band(part,mat,poly,shoulder,inset,front)
    cap(part,mat,inset,front)
    cap(part,mat,poly,back,True)


def box(part,mat,left,bottom,right,top,back,front,cut=.05):
    solid(part,mat,profile(left,bottom,right,top,min(cut,(right-left)/3,(top-bottom)/3)),back,front)


def cylinder_z(part, mat, x,y,z0,z1,radius,segments=12):
    solid(part,mat,[(x+radius*math.cos(i*2*math.pi/segments),
                    y+radius*math.sin(i*2*math.pi/segments)) for i in range(segments)],z0,z1,.12)


def offset_polygon(poly, distance):
    """Offset CCW edges by a physical distance, including concave protector bends."""
    out=[]
    for i,p in enumerate(poly):
        previous,following=poly[i-1],poly[(i+1)%len(poly)]
        a=(p[0]-previous[0],p[1]-previous[1])
        b=(following[0]-p[0],following[1]-p[1])
        la,lb=math.hypot(*a),math.hypot(*b)
        na,nb=(-a[1]/la,a[0]/la),(-b[1]/lb,b[0]/lb)
        denom=max(.15,1+na[0]*nb[0]+na[1]*nb[1])
        out.append((p[0]+distance*(na[0]+nb[0])/denom,
                    p[1]+distance*(na[1]+nb[1])/denom))
    return out


def protector(part, poly, back, front, width=.085):
    poly=polygon(poly)
    middle=offset_polygon(poly,width*.40)
    top=offset_polygon(poly,width)
    # A narrow mounting seam and two real bevel slopes catch different light.
    band(part+'_seat',6,offset_polygon(poly,-.022),front-.18,poly,front-.18)
    band(part+'_side',2,poly,back,poly,front-.14)
    band(part+'_bevel',7,poly,front-.14,middle,front-.035)
    band(part+'_edge',7,middle,front-.035,top,front)
    cap(part,2,top,front)
    cap(part,2,poly,back,True)


def screw(x,y):
    segments=16
    outer=[(x+.22*math.cos(i*2*math.pi/segments),y+.22*math.sin(i*2*math.pi/segments)) for i in range(segments)]
    inner=[(x+.175*math.cos(i*2*math.pi/segments),y+.175*math.sin(i*2*math.pi/segments)) for i in range(segments)]
    band('screw_well',5,outer,.202,inner,.230)
    cap('screw_pocket',6,inner,.232)
    edge=[(x+.163*math.cos(i*2*math.pi/segments),y+.163*math.sin(i*2*math.pi/segments)) for i in range(segments)]
    band('screw_head_bevel',5,inner,.230,edge,.278)
    # Four domed quadrants leave a real cross-shaped recess in the head.
    radius,gap=.163,.014
    start=math.asin(gap/radius)
    for quadrant in range(4):
        angle=quadrant*math.pi/2
        def rotate(p):
            return (x+p[0]*math.cos(angle)-p[1]*math.sin(angle),
                    y+p[0]*math.sin(angle)+p[1]*math.cos(angle))
        arc=[(radius*math.cos(start+(math.pi/2-2*start)*i/4),
              radius*math.sin(start+(math.pi/2-2*start)*i/4)) for i in range(5)]
        pivot=rotate((gap,gap))
        for i in range(4):
            a,b=rotate(arc[i]),rotate(arc[i+1])
            face('screw_head',4,[(pivot[0],pivot[1],.298),(a[0],a[1],.278),(b[0],b[1],.278)])
        for a,b in ((arc[-1],(gap,gap)),((gap,gap),arc[0])):
            aa,bb=rotate(a),rotate(b)
            za=.298 if a==(gap,gap) else .278
            zb=.298 if b==(gap,gap) else .278
            face('screw_slot_wall',5,[(aa[0],aa[1],za),(aa[0],aa[1],.250),
                                      (bb[0],bb[1],.250),(bb[0],bb[1],zb)])
    face('screw_slot_floor',6,[(x-.167,y-gap,.250),(x+.167,y-gap,.250),
                              (x+.167,y+gap,.250),(x-.167,y+gap,.250)])
    face('screw_slot_floor',6,[(x-gap,y-.167,.250),(x+gap,y-.167,.250),
                              (x+gap,y+.167,.250),(x-gap,y+.167,.250)])


def build():
    back = profile(-9.50,-5.25,9.93,5.25,.58)
    shoulder = profile(-9.75,-5.45,10.12,5.45,.68)
    front = profile(-9.62,-5.34,10.02,5.34,.58)
    aperture = profile(-8.08,-HALF_H-.08,8.08,HALF_H+.08,.18)
    gasket = profile(-8.005,-HALF_H-.005,8.005,HALF_H+.005,.10)
    band('case_back_bevel',2,back,-.72,shoulder,-.30)
    band('case_shoulder',1,shoulder,-.30,front,.20)
    band('front_bezel',0,front,.20,aperture,.20)
    band('display_gasket',2,aperture,.20,gasket,.025)
    band('glass_rim',5,profile(-8.11,-HALF_H-.11,8.11,HALF_H+.11,.20),.205,
         profile(-8.07,-HALF_H-.07,8.07,HALF_H+.07,.17),.205)
    cap('case_back',0,back,-.72,True)
    # Under the live quad only; never baked UI or a generated screenshot.
    cap('display_backplate',6,profile(-8,-HALF_H,8,HALF_H,.10),-.02)

    corner = [(-9.84,4.08),(-9.84,4.98),(-9.14,5.72),(-7.47,5.72),
              (-7.35,5.60),(-7.35,5.26),(-7.47,5.14),(-8.95,5.14),
              (-9.27,4.80),(-9.27,4.08),(-9.38,3.97),(-9.73,3.97)]
    for side in (-1,1):
        for end in (-1,1):
            # The right shoulder is a little wider, as in the approved concept.
            pts = [(x if side<0 else -x+.28,y*end) for x,y in corner]
            protector(f'corner_{side}_{end}',pts,-.55,.45,.10)

    protector('left_side_grip',profile(-9.94,-1.75,-9.18,1.90,.22),-.48,.42,.075)
    protector('right_side_grip',profile(8.93,.35,10.22,3.05,.25),.12,.47,.10)
    for i in range(5):
        y=.62+i*.44
        solid(f'grip_groove_{i}',3,[(9.06,y),(9.98,y+.45),(9.98,y+.55),(9.06,y+.10)],.470,.477,0)
    for index, cy in enumerate((-1.22,-2.48)):
        box(f'key_trim_{index}',5,8.91,cy-.53,9.93,cy+.53,.20,.31,.15)
        box(f'key_recess_{index}',6,8.98,cy-.46,9.86,cy+.46,.30,.35,.12)
        protector(f'key_{index}',profile(9.08,cy-.36,9.76,cy+.36,.07),.34,.50,.055)

    for side in (-1,1):
        for end in (-1,1):
            x,y=(side*8.94 + (.12 if side>0 else 0),end*4.84)
            screw(x,y)

    # A short vertical service cap with bevelled top and knurled perimeter.
    n,cx,cz=16,5.65,-.18
    rings=[(.56,5.31),(.64,5.49),(.64,5.94),(.54,6.04)]
    for level in range(len(rings)-1):
        ra,ya=rings[level]; rb,yb=rings[level+1]
        for i in range(n):
            a,b=i*2*math.pi/n,(i+1)*2*math.pi/n
            face('service_cap_collar' if level==0 else 'service_cap',5 if level==0 else 2 if i%2 else 3,
                 [(cx+ra*math.cos(a),ya,cz+ra*math.sin(a)),
                  (cx+rb*math.cos(a),yb,cz+rb*math.sin(a)),
                  (cx+rb*math.cos(b),yb,cz+rb*math.sin(b)),
                  (cx+ra*math.cos(b),ya,cz+ra*math.sin(b))])
    for i in range(n):
        a,b=i*2*math.pi/n,(i+1)*2*math.pi/n
        face('service_cap_top',2,[(cx,6.04,cz),(cx+.54*math.cos(b),6.04,cz+.54*math.sin(b)),
                                 (cx+.54*math.cos(a),6.04,cz+.54*math.sin(a))])
    # Retaining strap, mostly visible at the top in the held camera.
    solid('cap_retainer',2,[(6.10,5.44),(6.19,5.72),(6.77,5.72),(7.10,5.51),
                            (7.18,5.31),(7.00,5.31),(6.94,5.42),(6.71,5.54),(6.31,5.54),(6.28,5.44)],-.35,-.12,.03)
    box('battery_cover',2,-6.7,-3.9,6.7,3.9,-.89,-.72,.35)
    for side in (-1,1):
        x0,x1=(6.2,9.3) if side>0 else (-9.3,-6.2)
        # Real lower-back supports for cuboid palms. No finger geometry exists.
        box('palm_support_right' if side>0 else 'palm_support_left',2,
            x0,-5.25,x1,-3.9,-.82,-.72,.18)
    for x in (-5.2,5.2):
        box('battery_catch',5,x-.35,-4.08,x+.35,-3.76,-.92,-.84,.08)


def export():
    build()
    # Give small hardware enough texel density even in the close-up inspection.
    # Adjacent front/bevel faces share one projection and scale per component.
    uv_groups={}
    for f in faces:
        if f['material'] < 2: continue
        part=f['part']
        for suffix in ('_seat','_side','_bevel','_edge'):
            if part.endswith(suffix): part=part[:-len(suffix)]; break
        n=normal(f['vertices'])
        projection='xy' if abs(n[2])>.5 else 'xz' if abs(n[1])>.5 else 'zy'
        uv_groups.setdefault((part,projection),[]).extend(f['vertices'])
    for vertices in uv_groups.values():
        us,vs=[v[3] for v in vertices],[v[4] for v in vertices]
        cu,cv=(min(us)+max(us))/2,(min(vs)+max(vs))/2
        density=min(2.5,.84/max(1e-6,max(us)-min(us),max(vs)-min(vs)))
        for v in vertices:
            v[3],v[4]=round(.5+(v[3]-cu)*density,6),round(.5+(v[4]-cv)*density,6)
    data = {'format':1,'glass':{'halfWidth':8,'halfHeight':round(HALF_H,6),'z':.012},
            'grip':{'x':7.6,'drop':2.1,'z':-2.717,'roll':19,'pitch':-8},
            'materials':materials,'faces':faces}
    target = ASSETS / 'models/pda/field_terminal.json'
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(json.dumps(data,ensure_ascii=False,separators=(',',':'))+'\n',encoding='utf-8')
    lines=['# Project Y field PDA; +Z faces user, +Y up; live display aperture 16 x 8.535714.',
           'mtllib field_terminal.mtl']
    offset=1
    for f in faces:
        lines += ['g '+f['part'],'usemtl '+materials[f['material']]['name']]
        n=normal(f['vertices'])
        for v in f['vertices']:
            lines.append('v '+' '.join(f'{x:.6f}' for x in v[:3]))
        for v in f['vertices']:
            lines.append(f'vt {v[3]:.6f} {1-v[4]:.6f}')
        for v in f['vertices']:
            lines.append('vn '+' '.join(f'{x:.6f}' for x in n))
        lines.append('f '+' '.join(f'{i}/{i}/{i}' for i in range(offset,offset+len(f['vertices']))))
        offset += len(f['vertices'])
    (HERE/'field_terminal.obj').write_text('\n'.join(lines)+'\n',encoding='utf-8')
    mtl=[]
    for mat in materials:
        texture={'field_shell.png':'field-shell-source.png','field_rubber.png':'field-rubber-source.png',
                 'field_metal.png':'field-metal-source.png'}[mat['texture'].rsplit('/',1)[-1]]
        mtl += ['newmtl '+mat['name'],'Ka 0.1 0.1 0.1',
                'Kd '+' '.join(f'{x/255:.5f}' for x in mat['color']),
                'Ks 0.05 0.05 0.05','Ns 12','map_Kd '+texture,'']
    (HERE/'field_terminal.mtl').write_text('\n'.join(mtl),encoding='utf-8')
    print(f'PDA: {len(faces)} faces, {sum(len(f["vertices"]) for f in faces)} vertices; JSON + OBJ/MTL exported')


if __name__ == '__main__':
    export()
