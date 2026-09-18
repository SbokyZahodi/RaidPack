"""Local 24x24 extension with a planar 12x16 core; offline, dry-run by default."""
import argparse
import itertools
import math
import smooth_patch as p
from nbtlib import get, get_list

AREA = (-4972, 2782, 24)
CORE = (-4966, -4954, 2786, 2802)  # Vertex bounds, inclusive.
LATEST = p.BACKUPS/'STALCRAFT Zone-20260917-091716-before-collapsible-patch-report.json'
PROFILE = p.BACKUPS/'STALCRAFT Zone-20260917-094806-before-profile-ramp-report.json'


def decode(state, entity, y):
    name = p.s.old.name(state)
    if name in p.s.NATURAL:
        return [16*(y+1)]*4
    if name == 'framedblocks:framed_collapsible_block':
        if get(entity,'face') != 1:
            raise ValueError('Unsupported collapsed face')
        return [16*(y+1)-((get(entity,'offsets')>>(5*i))&31) for i in range(4)]
    props=get(state,'Properties') or {}
    if get(props,'type')!='bottom' or get(props,'yslope')!='true':
        raise ValueError('Unsupported exterior slope')
    for bits in itertools.product((0,1),repeat=4):
        shape=p.s.shape(bits)
        if shape and ('framedblocks:'+shape[0],shape[1])==(name,get(props,'facing')):
            # Ordinary ramp order NW NE SE SW -> collapsible NW SW SE NE.
            return [16*(y+bits[i]) for i in (0,3,2,1)]
    raise ValueError('Unknown exterior geometry')


def perimeter(ground,chunks,area=AREA):
    x0,z0,n=area
    cells=set()
    for i in range(n):
        cells.update(((x0-1,z0+i),(x0+n,z0+i),(x0+i,z0-1),(x0+i,z0+n)))
    fixed={}
    for x,z in sorted(cells):
        for y in range(ground[x,z]+2,ground[x,z]-3,-1):
            state=p.read_state(chunks,(x,y,z))
            if p.s.old.name(state) in p.s.old.AIR: continue
            root=chunks[x//16,z//16]
            entity=next((b for b in get_list(root,'block_entities')
                         if tuple(get(b,k) for k in ('x','y','z'))==(x,y,z)),{})
            try:
                heights=decode(state,entity,y)
            except ValueError as exc:
                raise ValueError(f'Protected perimeter block at {(x,y,z)}: {p.s.old.name(state)}') from exc
            for (dx,dz),h in zip(p.CORNERS,heights):
                q=(x+dx,z+dz)
                if not (x0<=q[0]<=x0+n and z0<=q[1]<=z0+n): continue
                if q in fixed and fixed[q]!=h:
                    raise ValueError(f'Exterior surface already discontinuous at {q}: {fixed[q]} / {h}')
                fixed[q]=h
            break
        else:
            raise ValueError('No exterior ground')
    return fixed


def targets(ground,fixed,area=AREA,core=CORE,ramp=(79.0,0,2790,0,0.25)):
    x0,z0,n=area
    result={}
    for x in range(x0,x0+n+1):
        for z in range(z0,z0+n+1):
            # Central ramp rises 1/4 block per row, crossing integer heights
            # exactly on grid lines. Each central quad can therefore be planar.
            base,origin_x,origin_z,slope_x,slope_z=ramp
            height=base+(x-origin_x)*slope_x+(z-origin_z)*slope_z
            a,b,c,d=core
            t=min(1.0,(x-x0)/(a-x0),(x0+n-x)/(x0+n-b),
                  (z-z0)/(c-z0),(z0+n-z)/(z0+n-d))
            weight=t*t*(3-2*t)
            original=sum(ground[x+dx,z+dz]+1 for dx in (-1,0) for dz in (-1,0))/4
            result[x,z]=fixed.get((x,z),16*(weight*height+(1-weight)*original))
    return result


def project(layers,desired,fixed):
    vertices={}
    for (x,z),target in desired.items():
        nearby=[layers[x+dx,z+dz] for dx in (-1,0) for dz in (-1,0)
                if (x+dx,z+dz) in layers]
        low,high=16*max(nearby),16*(min(nearby)+1)
        if low>high or ((x,z) in fixed and not low<=fixed[x,z]<=high):
            return None
        vertices[x,z]=fixed.get((x,z),max(low,min(high,round(target))))
    return vertices


def fit(ground,chunks,area=AREA,core=CORE,ramp=(79.0,0,2790,0,0.25)):
    x0,z0,n=area
    fixed=perimeter(ground,chunks,area)
    desired=targets(ground,fixed,area,core,ramp)
    anchors=dict(fixed)
    anchors.update({q:round(h) for q,h in desired.items()
                    if core[0]<=q[0]<=core[1] and core[2]<=q[1]<=core[3]})
    layers={(x,z):math.floor(sum(desired[x+dx,z+dz] for dx,dz in p.CORNERS)/64)
            for x in range(x0,x0+n) for z in range(z0,z0+n)}
    # Boundary cells must contain the exact existing outer edge.
    limits={}
    for q in layers:
        low,high=ground[q]-2,ground[q]+2
        hs=[anchors[q[0]+dx,q[1]+dz] for dx,dz in p.CORNERS if (q[0]+dx,q[1]+dz) in anchors]
        if hs:
            low,high=max(low,math.ceil(max(hs)/16)-1),min(high,math.floor(min(hs)/16))
            if low>high: raise ValueError(f'Infeasible anchored cell {q}: {hs}, ground {ground[q]}')
        limits[q]=[low,high]
    neighbors={q:[(q[0]+dx,q[1]+dz) for dx in (-1,0,1) for dz in (-1,0,1)
                  if (dx or dz) and (q[0]+dx,q[1]+dz) in layers] for q in layers}
    # Propagate feasible layer intervals before choosing a terrain profile.
    for _ in range(2*n):
        changed=False
        for q in layers:
            low=max(limits[q][0],max(limits[t][0]-1 for t in neighbors[q]))
            high=min(limits[q][1],min(limits[t][1]+1 for t in neighbors[q]))
            if low>high: raise ValueError('No feasible transition to exterior')
            changed|=limits[q]!=[low,high]
            limits[q]=[low,high]
        if not changed: break
    layers={q:max(limits[q][0],min(limits[q][1],h)) for q,h in layers.items()}
    for _ in range(2*n):
        changed=False
        for q in layers:
            h=max(layers[q],max(layers[t]-1 for t in neighbors[q]))
            assert h<=limits[q][1]
            changed|=layers[q]!=h
            layers[q]=h
        if not changed: break
    vertices=project(layers,desired,anchors)
    if vertices is None: raise ValueError('Incompatible transition layers')
    # Hold the planar core exact. Relax only the transition band, on the actual
    # sixteenth-block grid, without moving the measured exterior boundary.
    def energy(v):
        total=sum(0.2*(v[q]-desired[q])**2 for q in v)
        for (x,z),h in v.items():
            for dx,dz in ((1,0),(0,1)):
                if (x-dx,z-dz) in v and (x+dx,z+dz) in v:
                    total+=(v[x-dx,z-dz]-2*h+v[x+dx,z+dz])**2
        return total
    # Reassign boundary-band block layers, unlike the previous fixed-layer fit.
    for iteration in range(8):
        changed=False
        for q,old in list(layers.items()):
            if core[0]<=q[0]<core[1] and core[2]<=q[1]<core[3]: continue
            best=energy(vertices)
            best_layer,best_vertices=old,vertices
            for candidate in (old-1,old+1):
                if abs(candidate-ground[q])>2: continue
                layers[q]=candidate
                test=project(layers,desired,anchors)
                if test is not None and energy(test)<best:
                    best,best_layer,best_vertices=energy(test),candidate,test
            layers[q]=best_layer
            vertices=best_vertices
            changed|=best_layer!=old
        if not changed: break
    # Check central planarity rather than only checking coincident corners.
    for x in range(core[0],core[1]):
        for z in range(core[2],core[3]):
            h=[vertices[x+dx,z+dz] for dx,dz in p.CORNERS]
            assert h[3]-h[0]==h[2]-h[1]==round(16*ramp[3])
            assert h[1]-h[0]==h[2]-h[3]==round(16*ramp[4])
    assert all(vertices[q]==h for q,h in fixed.items())
    print('planar_core_cells',(core[1]-core[0])*(core[3]-core[2]),
          'matched_perimeter_vertices',len(fixed),flush=True)
    return layers,vertices


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    args=parser.parse_args()
    def run():
        p.run(args.apply,area=AREA,fitter=fit,history=(p.PREVIOUS,LATEST,PROFILE),label='profile-extension')
    if args.apply:
        import msvcrt
        with open(p.WORLD/'session.lock','r+b') as lock:
            msvcrt.locking(lock.fileno(),msvcrt.LK_NBLCK,1)
            try: run()
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(),msvcrt.LK_UNLCK,1)
    else:
        run()
