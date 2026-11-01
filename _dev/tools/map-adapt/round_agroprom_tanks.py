"""Rebuild four storage tanks as faceted iron cylinders. Dry-run by default."""
import argparse, math
from nbtlib import get
from dress_agroprom import state
from smooth_terrain import framed_be
import rebuild_agroprom_train as core

class RoundedTanks(core.Train):
    def build(self):
        left=[3,2,1,0.5,0,0,0,0.5,1,2,3]
        for x0 in (-5158,-5146):
            for z0 in (2315,2327):
                for j in range(10):
                    a,b=left[j],left[j+1]
                    lx=int(math.floor(min(a,b)))
                    ra,rb=10-a,10-b
                    rx=int(math.ceil(max(ra,rb)))-1
                    assert lx < rx and 0<=lx<=9 and 0<=rx<=9
                    # Quantized boundary values agree at every adjoining row.
                    for i in range(10):
                        for y in range(71,82):
                            pos=(x0+i,y,z0+j)
                            old=self.view.block(pos); oldname=get(old,"Name"); be=self.view.entities.get(pos)
                            if oldname=="framedblocks:framed_collapsible_block":
                                camo=get(get(be or {},"camo",{}),"state",{})
                                if y!=81 or get(camo,"Name")!="minecraft:netherrack" or get(be,"face")!=1:
                                    raise ValueError(("Unexpected framed entity",pos,be))
                            elif oldname not in {"minecraft:netherrack","minecraft:air","minecraft:grass","minecraft:fern","minecraft:dandelion","minecraft:poppy"} or be:
                                raise ValueError(("Unexpected block/entity",pos,oldname))
                            if i<lx or i>rx:
                                if oldname not in {"minecraft:netherrack","framedblocks:framed_collapsible_block"}: continue
                                self.edits[pos]=state("air"); self.parts["trimmed corners"]+=1
                            elif i==lx or i==rx:
                                if i==lx:
                                    north=round(16*(i+1-a)); south=round(16*(i+1-b))
                                    face,faceid,depths="west",4,(north,north,south,south)
                                else:
                                    north=round(16*(ra-i)); south=round(16*(rb-i))
                                    face,faceid,depths="east",5,(south,south,north,north)
                                assert all(0<=v<=16 for v in depths) and max(depths)>0
                                if min(depths)==16:
                                    self.edits[pos]=state("iron_block"); self.parts["iron shell and roof"]+=1
                                    continue
                                block=state("framedblocks:framed_collapsible_block",face=face,waterlogged="false",solid="true",rot_split_line="false")
                                entity=framed_be(*pos,"minecraft:iron_block")
                                entity.update(id=(8,"framedblocks:framed_collapsible_block"),face=(3,faceid),offsets=(3,sum((16-d) << (5*k) for k,d in enumerate(depths))))
                                self.edits[pos]=block; self.bes[pos]=entity; self.parts["curved walls"]+=1
                            else:
                                self.edits[pos]=state("iron_block"); self.parts["iron shell and roof"]+=1
                    # Cell-edge equations guarantee adjacent sectors connect.
                    assert 0 <= a <= 3 and 0 <= b <= 3 and abs(a-b)<=1
                    assert 10-a == ra and 10-b == rb
                # Ladder side retains a full vertical supporting face at its position.
                for y in range(71,81):
                    pos=(x0+10,y,z0+4)
                    if get(self.view.block(pos),"Name")!="minecraft:ladder": raise ValueError(("Missing ladder",pos))
                if get(self.view.block((x0+4,82,z0+4)),"Name")!="minecraft:iron_trapdoor": raise ValueError("Missing hatch")
        return self

if __name__=="__main__":
    parser=argparse.ArgumentParser(); parser.add_argument("--apply",action="store_true")
    core.Train=RoundedTanks; core.BACKUP_SUFFIX="before-round-iron-tanks"
    core.run(parser.parse_args().apply)
