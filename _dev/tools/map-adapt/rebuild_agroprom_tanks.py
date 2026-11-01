"""Enlarge four Agroprom storage tanks; dry-run unless --apply."""
import argparse, math
from collections import Counter
from nbtlib import get
from dress_agroprom import state
import rebuild_agroprom_train as core

class Tanks(core.Train):
    def put(self,pos,expected,block,part):
        old=get(self.view.block(pos),"Name")
        if old not in {"minecraft:"+n for n in expected} or pos in self.view.entities:
            raise ValueError(("Unexpected original",pos,old,expected))
        self.edits[pos]=block; self.parts[part]+=1
    def build(self):
        footprints=[]
        for x0 in (-5158,-5146):
            for z0 in (2315,2327):
                footprint={(x,z) for x in range(x0,x0+10) for z in range(z0,z0+10)
                           if get(self.view.block((x,75,z)),"Name")=="minecraft:netherrack"}
                if len(footprint)!=80: raise ValueError(("Tank fingerprint",x0,z0,len(footprint)))
                for x,z in footprint:
                    for y in range(71,76):
                        if get(self.view.block((x,y,z)),"Name")!="minecraft:netherrack" or (x,y,z) in self.view.entities:
                            raise ValueError(("Unexpected tank",x,y,z))
                    for y in range(76,81):
                        self.put((x,y,z),{"air"},state("netherrack"),"raised tank shells")
                    cx,cz=x0+5,z0+5
                    def height(px,pz):
                        distance=math.hypot(px-cx,pz-cz)
                        return 16 if distance <= 2 else max(6,min(16,round(18-distance*1.8)))
                    depths=tuple(height(px,pz) for px,pz in ((x,z),(x,z+1),(x+1,z+1),(x+1,z)))
                    self.shape((x,81,z),"air","netherrack",depths,"rounded roofs")
                # Ladders on the eastern side, anchored to the shell. Preserve the yard floor.
                for y in range(71,81):
                    self.put((x0+10,y,z0+4),{"air","grass"},state("ladder",facing="east",waterlogged="false"),"access ladders")
                # Top centre is flat and full-height: iron trapdoor sits on its roof.
                self.put((x0+4,82,z0+4),{"air"},state("iron_trapdoor",facing="north",half="bottom",open="false",powered="false",waterlogged="false"),"roof hatches")
                footprints.append(footprint)
        # Validate independently that shared roof vertices meet without a step.
        for foot in footprints:
            for x,z in foot:
                be=self.bes[(x,81,z)]; a=get(be,"offsets")
                depths=[16-((a>>(5*i))&31) for i in range(4)]
                if (x+1,z) in foot:
                    b=get(self.bes[(x+1,81,z)],"offsets")
                    d=[16-((b>>(5*i))&31) for i in range(4)]
                    assert (depths[3],depths[2])==(d[0],d[1])
                if (x,z+1) in foot:
                    b=get(self.bes[(x,81,z+1)],"offsets")
                    d=[16-((b>>(5*i))&31) for i in range(4)]
                    assert (depths[1],depths[2])==(d[0],d[3])
        return self

if __name__=="__main__":
    parser=argparse.ArgumentParser(); parser.add_argument("--apply",action="store_true")
    core.Train=Tanks; core.BACKUP_SUFFIX="before-agroprom-tanks"
    core.run(parser.parse_args().apply)
