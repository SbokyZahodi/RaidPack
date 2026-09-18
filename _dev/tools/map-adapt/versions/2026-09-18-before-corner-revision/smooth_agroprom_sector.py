"""First protected Agroprom sector; choose a local ramp from terrain, dry-run by default."""
import argparse
import math
import audit_agroprom as audit
import smooth_profile as r

p=r.p
AREA=(-4995,2765,16)
CORE=(-4991,-4983,2769,2777)
EXTENSION=p.BACKUPS/'STALCRAFT Zone-20260917-095346-before-profile-extension-report.json'


def choose_profiles(ground,core=CORE):
    a,b,c,d=core
    candidates=[]
    cells=[(x,z) for x in range(a,b) for z in range(c,d)]
    for axis in ('x','z'):
        for slope in (-1,-.5,-.25,.25,.5,1):
            sx,sz=(slope,0) if axis=='x' else (0,slope)
            mean=sum(ground[x,z]+1-(x+.5-a)*sx-(z+.5-c)*sz for x,z in cells)/len(cells)
            quantum=abs(slope)
            for base in {math.floor(mean/quantum)*quantum,math.ceil(mean/quantum)*quantum}:
                ramp=(base,a,c,sx,sz)
                error=sum((base+(x+.5-a)*sx+(z+.5-c)*sz-ground[x,z]-1)**2 for x,z in cells)
                candidates.append((error,ramp))
    return sorted(candidates)


def fit(ground,chunks):
    polygon,exclusions=audit.regions()
    x0,z0,n=AREA
    # Test every surface column, not only the bounding rectangle's corners.
    for x in range(x0-1,x0+n+1):
        for z in range(z0-1,z0+n+1):
            if not audit.inside(x+.5,z+.5,polygon):
                raise ValueError('Sector extends outside raid')
            if any(audit.get(e,'id')!='raid_boundary' and audit.in_region(x+.5,z+.5,e) for e in exclusions):
                raise ValueError('Sector overlaps protected gameplay region')
    failures=[]
    for error,ramp in choose_profiles(ground):
        try:
            layers,vertices=r.fit(ground,chunks,AREA,CORE,ramp)
        except ValueError as exc:
            failures.append(str(exc))
            continue
        print('automatic_ramp',ramp,'core_height_rmse',round(math.sqrt(error/64),3),flush=True)
        return layers,vertices
    raise ValueError(f'No safe local profile: {failures}')


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    args=parser.parse_args()
    def run():
        p.run(args.apply,area=AREA,fitter=fit,history=(p.PREVIOUS,r.LATEST,r.PROFILE,EXTENSION),
              label='agroprom-control-sector')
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


if __name__=='__main__':
    main()
