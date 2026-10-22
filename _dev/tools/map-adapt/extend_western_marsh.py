"""Extend the ordinary marsh north, approximately within the user's red outline.

Dry-run by default; --apply uses the verified western-marsh writer. No zone,
SavedData or character-template changes. Keep original forest and foreign decor.
"""
from __future__ import annotations

import argparse
import copy
import math

from dress_agroprom import AIR, inside, state
from nbtlib import get
from rewet_western_lowland import FRAME, DIRS, PLANTS, Marsh, patch, run

SOIL = {'minecraft:'+n for n in ('grass_block','dirt','coarse_dirt','mud','moss_block','podzol','rooted_dirt')}
FULL = SOIL-{'minecraft:mud'}
WET = {'minecraft:water','minecraft:seagrass'}
# Matched the old marsh's moss/water landmarks to the supplied top view:
# 2 image pixels per block; (-5590,2480) maps to image pixel (125,327).
POLYGON = [(-5578,2509),(-5570,2494),(-5570,2474),(-5575,2448),
           (-5576,2417),(-5572,2390),(-5566,2376),(-5552,2367),
           (-5538,2364),(-5522,2366),(-5509,2374),(-5500,2396),
           (-5499,2426),(-5504,2450),(-5510,2471),(-5512,2510)]
POINTS = [dict(x=x,z=z) for x,z in POLYGON]


def edge_distance(x,z):
    result=1e9
    for (ax,az),(bx,bz) in zip(POLYGON,POLYGON[1:]+POLYGON[:1]):
        t=max(0,min(1,((x-ax)*(bx-ax)+(z-az)*(bz-az))/((bx-ax)**2+(bz-az)**2)))
        result=min(result,math.hypot(x-ax-t*(bx-ax),z-az-t*(bz-az)))
    return result


class NorthernMarsh(Marsh):
    bounds=(-5578,-5499,2364,2510)
    polygon=POLYGON

    def __init__(self,view):
        super().__init__(view)
        self.land, self.water, self.edge = {}, {}, {}
        self.hazards=[dict(type=o['type'],id=o['id'],min=o['min'],max=o['max'])
                      for o in view.zones['objects'] if o['id'].startswith('western_marsh_')]

    @staticmethod
    def allowed(x,z):
        return inside(x+.5,z+.5,POINTS)

    def natural_frame(self,p):
        be=self.view.entities.get(p)
        return (get(self.view.block(p),'Name')==FRAME and be and
                get(get(get(be,'camo',{}),'state',{}),'Name') in SOIL)

    def put(self,p,b,be=None):
        x,y,z=p
        assert self.allowed(x,z) and 62<=y<=80,('Outside northern footprint',p)
        old=get(self.view.block(p),'Name')
        assert old in SOIL|WET|AIR|PLANTS|{'minecraft:stone'} or self.natural_frame(p),('Protected original cell',p,old)
        assert p not in self.view.entities or self.natural_frame(p),('Foreign BE',p)
        if b==self.view.block(p) and be==self.view.entities.get(p):
            self.edits.pop(p,None);self.bes.pop(p,None)
        else:
            self.edits[p]=b
            if be is None:self.bes.pop(p,None)
            else:self.bes[p]=be

    def survey(self):
        for x in range(self.bounds[0],self.bounds[1]+1):
            for z in range(self.bounds[2],self.bounds[3]+1):
                if not self.allowed(x,z):continue
                d=edge_distance(x+.5,z+.5)
                if d<2.5:continue
                y,n=self.view.surface(x,z)
                if not 64<=y<=74:continue
                if n not in SOIL|WET and not self.natural_frame((x,y,z)):continue
                if any(get(self.view.block((x,h,z)),'Name') not in AIR|PLANTS for h in range(y+1,y+10)):
                    continue
                # Keep the marked POI approach, including the slope outside the outline.
                if math.hypot(x+5510,z-2437)<7:continue
                self.rows[x,z]=y,n
                self.edge[x,z]=d
        assert len(self.rows)>6500,('Lowland survey fingerprint differs',len(self.rows))
        # Blend ground into the rounded outline rather than cutting a perimeter wall.
        for (x,z),(y,n) in self.rows.items():
            north=65+max(0,(2379-z)*.24)
            desired=round(north)
            blend=min(1,max(0,(self.edge[x,z]-3)/11))
            # Slightly raised hummocks interrupt the flat floor, leaving wet passages.
            hummock=(math.sin(x*.14+z*.045)+.7*math.cos(z*.18))>1.05
            desired+=int(hummock and z>=2380)
            target=round(y+(desired-y)*blend)
            if z>=2480:
                # The old marsh stays intact except for the short central connection.
                if n not in {'minecraft:grass_block',FRAME} or not -5556<=x<=-5530:
                    target=y
            self.land[x,z]=target
        return self

    def soil(self):
        for (x,z),(y,original) in sorted(self.rows.items()):
            target=self.land[x,z]
            if target==y and original in WET:
                self.water[x,z]=y
                continue
            if z>=2480 and target==y:
                continue
            near_edge=self.edge[x,z]<7
            wet=patch(x,z)
            material='coarse_dirt' if wet<-.55 else 'moss_block' if wet>.35 else 'mud'
            if near_edge and wet<0:continue
            if original==FRAME and target==y:
                be=copy.deepcopy(self.view.entities[x,y,z])
                be['camo'][1]['state']=(10,state('moss_block' if wet>.35 else 'coarse_dirt'))
                self.put((x,y,z),self.view.block((x,y,z)),be)
                self.features['preserved_bank_shapes']+=1
            elif target==y:
                self.put((x,y,z),state(material))
            else:
                # A full supported column replaces only surveyed natural terrain.
                for h in range(min(y,target)-1,max(y,target)+1):
                    self.put((x,h,z),state('coarse_dirt' if h<target else material if h==target else 'air'))
                for h in (y+1,y+2):
                    if h>target and self.name((x,h,z)) in PLANTS:
                        self.put((x,h,z),state('air'))
                self.features['regraded_columns']+=1
            self.features['wet_bank_columns']+=1

    def make_pools(self):
        basins=[(-5543,2386,16,9),(-5556,2406,18,12),(-5531,2425,16,11),
                (-5544,2446,18,11),(-5547,2469,14,13),(-5543,2488,11,10)]
        candidates=set()
        for (x,z),target in self.land.items():
            if target!=65 or self.edge[x,z]<8:continue
            q=min(((x-cx)/rx)**2+((z-cz)/rz)**2 for cx,cz,rx,rz in basins)
            center=-5547+5*math.sin((z-2380)*.05)
            channel=2380<=z<=2495 and abs(x-center)<2.2+1.2*math.sin(z*.17)
            if not (q<.83+.10*math.sin(x*.6+z*.32) or channel):continue
            if any(self.land.get((x+dx,z+dz),-999)<65 for dx,dz in DIRS):continue
            if z>=2480 and self.rows[x,z][0]<=65:continue
            if self.name((x,65,z)) not in SOIL|WET|{FRAME}:continue
            candidates.add((x,z))
        self.pools=candidates
        for x,z in sorted(candidates):
            # Replace the narrow bank ring with full cubes; shaped mud at the
            # waterline could leave fluid outlets through a collapsed corner.
            for dx,dz in DIRS:
                a,c=x+dx,z+dz
                if (a,c) in candidates or self.name((a,65,c)) in WET:continue
                if self.name((a,65,c)) not in FULL:
                    self.put((a,65,c),state('coarse_dirt'))
                    self.features['sealed_shore_cells']+=1
            deep=patch(x+19,z+7)>.8 and all((x+dx,z+dz) in candidates for dx,dz in DIRS)
            for h in range(66,max(68,self.rows[x,z][0]+3)):
                if self.name((x,h,z)) in PLANTS:self.put((x,h,z),state('air'))
            self.put((x,65,z),state('water',level='0'))
            self.put((x,64,z),state('water',level='0') if deep else state('mud'))
            if deep:self.put((x,63,z),state('mud'))
            self.water[x,z]=65
            self.features['new_water_columns']+=1
            self.features['two_block_water_columns']+=int(deep)

    def vegetation(self):
        for (x,z),y in sorted(self.land.items()):
            if z>=2480:continue
            if (x,z) in self.water:
                y=self.water[x,z]
                if self.name((x,y+1,z)) not in AIR:continue
                if (x*11+z*23)%19==0 and patch(x+6,z-9)>.1:
                    self.put((x,y+1,z),state('lily_pad'));self.features['lily_pads']+=1
                elif (x*13+z*17)%23==0 and self.name((x,y-1,z))=='minecraft:mud':
                    self.put((x,y,z),state('seagrass'));self.features['seagrass']+=1
                continue
            if self.name((x,y,z)) not in SOIL:continue
            if not all(self.name((x,h,z)) in AIR for h in (y+1,y+2)):continue
            near=any(self.name((x+dx,y,z+dz)) in WET for dx,dz in DIRS)
            if near and (x*17+z*11)%7==0:
                self.put((x,y,z),state('coarse_dirt'))
                for h in (1,2):self.put((x,y+h,z),state('sugar_cane',age='0'))
                self.features['reed_clumps']+=1
            elif (x*13+z*7)%17==0 and patch(x,z)>.1:
                self.put((x,y,z),state('moss_block'))
                self.put((x,y+1,z),state('large_fern',half='lower'))
                self.put((x,y+2,z),state('large_fern',half='upper'))
                self.features['large_ferns']+=1
            elif (x*7+z*19)%13==0:
                self.put((x,y,z),state('moss_block'))
                self.put((x,y+1,z),state('fern'));self.features['ferns']+=1

    def snag(self,tx,tz,height):
        for x,z in self.candidates(tx,tz,12):
            y=self.land[x,z]
            if (x,z) in self.water or self.name((x,y,z)) not in SOIL or y+height>79:continue
            base=y+1;side=1 if (x+z)%2 else -1
            cells={(x,base+i,z):state('spruce_wood',axis='y') for i in range(height)}
            for i in (1,2):cells[x+side*i,base+height-3,z]=state('spruce_wood',axis='x')
            cells[x+side*2,base+height-2,z]=state('spruce_wood',axis='y')
            cells[x,base+height-4,z+1]=state('spruce_wood',axis='z')
            if not all(self.allowed(a,c) and self.name((a,b,c)) in AIR for a,b,c in cells):continue
            self.put((x,y,z),state('coarse_dirt'))
            for p,b in cells.items():self.put(p,b)
            self.snags.append((x,base,z,height));return
        raise ValueError(('No supported northern snag site',tx,tz))

    def fallen(self,tx,tz,axis):
        for x,z in self.candidates(tx,tz,12):
            line=[(x+i*(axis=='x'),z+i*(axis=='z')) for i in range(5)]
            if not all(p in self.land and p not in self.water for p in line):continue
            ys={self.land[p] for p in line}
            if len(ys)!=1:continue
            y=ys.pop()
            if not all(self.name((a,y,b)) in SOIL and self.name((a,y+1,b)) in AIR for a,b in line):continue
            for a,b in line:
                self.put((a,y,b),state('coarse_dirt'));self.put((a,y+1,b),state('spruce_wood',axis=axis))
            self.logs.append((x,y+1,z,axis));return
        raise ValueError(('No supported northern fallen trunk site',tx,tz))

    def validate(self):
        for x,z in self.pools:
            for dx,dz in DIRS:
                assert self.name((x+dx,65,z+dz)) in FULL|WET|{'minecraft:spruce_wood'},('New water outlet',x,z,dx,dz)
            assert self.name((x,64,z)) in {'minecraft:water','minecraft:mud'}
        for p,be in self.bes.items():
            old=copy.deepcopy(self.view.entities[p]);new=copy.deepcopy(be)
            old['camo'][1].pop('state');new['camo'][1].pop('state')
            assert old==new,('Unintended bank shape change',p)
        for (x,y,z),b in self.edits.items():
            name=get(b,'Name')
            if name=='minecraft:large_fern':
                half=get(get(b,'Properties'),'half')
                assert self.name((x,y+1 if half=='lower' else y-1,z))==name
            if name=='minecraft:sugar_cane' and self.name((x,y-1,z))!=name:
                assert self.name((x,y-1,z))=='minecraft:coarse_dirt'
                assert any(self.name((x+dx,y-1,z+dz)) in WET for dx,dz in DIRS)
            if name=='minecraft:lily_pad':assert self.name((x,y-1,z)) in WET
            old=get(self.view.block((x,y,z)),'Name')
            assert not any(t in old for t in ('wood','log','leaves')),('Original tree overwritten',x,y,z)
        for x,y,z,axis in self.logs:
            assert all(self.name((x+i*(axis=='x'),y-1,z+i*(axis=='z')))=='minecraft:coarse_dirt' for i in range(5))
        assert len(self.snags)==9 and len(self.logs)==4

    def build(self):
        self.survey();self.soil();self.make_pools();self.vegetation()
        for tx,tz,height in [(-5555,2369,5),(-5567,2386,6),(-5526,2396,5),
                             (-5562,2417,7),(-5526,2432,6),(-5570,2446,5),
                             (-5540,2459,6),(-5563,2474,5),(-5528,2477,7)]:
            self.snag(tx,tz,height)
        for tx,tz,axis in [(-5542,2380,'x'),(-5564,2402,'z'),(-5531,2441,'x'),(-5559,2465,'z')]:
            self.fallen(tx,tz,axis)
        self.validate();return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=NorthernMarsh,
        backup_prefix='western-marsh-north-',update_zones=False)
