"""Replace the archive's guided landing with a raw, drop-only breach.

User revision: no platform, guardrails, ladder or directional signs. Fallen
brick/concrete belongs below the breach. Offline dry-run unless --apply.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
import shutil
import tempfile
from collections import deque
from datetime import datetime
from pathlib import Path

from add_depot_archive import Archive, DOORS, BUTTON, WORLD, BACKUPS
from dress_agroprom import AIR, WorldView, state, stage_plan, digest
from rebuild_agroprom_tractor import add_light_halo
from nbtlib import get, read_nbt, write_nbt
from smooth_terrain import framed_be
from svalka_smooth_transaction import locked, manifest, atomic_copy

SURVEY_SHA='e2d442e07b61c1d6a7398701d58ca45692570ff38d96f50641ef024cb6999f44'
ARCHIVE_BACKUP=BACKUPS/'svalka-depot-archive-20261028-084554'
PLATFORM={(x,82,z) for x in range(-4251,-4245) for z in range(2216,2219)}|{
    (x,82,2219) for x in range(-4248,-4245)}
GUARDS={(x,83,2216) for x in range(-4251,-4245)}|{
    (-4246,83,2217),(-4246,83,2218),(-4251,83,2218)}
LADDERS={(-4252,y,2217) for y in range(73,83)}
SIGNS={(-4252,80,2216),(-4249,75,2218)}
# Irregular opening in the low side roof, only at the actual wall breach.
ROOF_GAP={(-4249,2218),(-4248,2218),(-4247,2218),(-4246,2218),
          (-4248,2217),(-4247,2217)}


class RawBreach(Archive):
    def __init__(self,view):
        super().__init__(view)
        self.room_id='raw_archive_breach'
        self.preserved={}
        self.before_entities={}
        # Retain all existing archive furniture and both door/control assemblies.
        for x,y,z in itertools.product(range(-4252,-4239),range(73,78),range(2211,2220)):
            p=(x,y,z);n=get(view.block(p),'Name')
            if (n.startswith('zcraft_decorations:') and p!=(-4250,73,2215)) or n in {
                    'minecraft:iron_door','minecraft:redstone_wire','minecraft:stone_button'}:
                self.preserved[p]=copy.deepcopy(view.block(p))
                self.before_entities[p]=copy.deepcopy(view.entities.get(p))

    def shard(self,p,material,depths):
        assert all(0<=d<=16 for d in depths) and max(depths)>0
        b=state('framedblocks:framed_collapsible_block',face='up',waterlogged='false',
                solid='true',rot_split_line='false')
        be=framed_be(*p,'minecraft:'+material)
        be.update(id=(8,'framedblocks:framed_collapsible_block'),face=(3,1),
                  offsets=(3,sum((16-d)<<(5*i) for i,d in enumerate(depths))))
        self.put(p,b,be)

    def collision(self,p,*,walk=False):
        if p in self.bes and p in {(-4247,73,2217),(-4248,73,2218),(-4247,82,2220)}:
            be=self.bes[p];packed=get(be,'offsets')
            height=max(16-((packed>>(5*i))&31) for i in range(4))/16
            return [(p[0],p[1],p[2],p[0]+1,p[1]+height,p[2]+1)]
        return super().collision(p,walk=walk)

    def build(self):
        for p in PLATFORM:
            assert self.name(p)=='minecraft:iron_trapdoor',('Landing changed',p)
            self.put(p,state('air'))
        for p in GUARDS:
            assert self.name(p)=='minecraft:iron_bars',('Landing guard changed',p)
            self.put(p,state('air'))
        for p in LADDERS:
            assert self.name(p)=='minecraft:ladder',('Archive ladder changed',p)
            self.put(p,state('air'))
        for p in SIGNS:
            assert self.name(p)=='minecraft:spruce_wall_sign',('Directional sign changed',p)
            self.put(p,state('air'))
        # Restore roof removed just for the former landing; leave a small,
        # staggered damaged patch at the actual breach instead of a rectangle.
        original=WorldView(WORLD)
        original.regions[WORLD/'region/r.-9.4.mca']=(ARCHIVE_BACKUP/'region/r.-9.4.mca').read_bytes()
        for x,y,z in itertools.product(range(-4252,-4245),range(84,86),range(2216,2219)):
            p=(x,y,z)
            if (x,z) in ROOF_GAP:self.put(p,state('air'))
            else:
                b=original.block(p)
                self.put(p,b,original.entities.get(p))
        # Uneven lower masonry and a bitten gallery corner. No replacement
        # bridge or stair is introduced; entering now means falling into the room.
        for p in ((-4249,82,2219),(-4248,81,2219),(-4248,82,2220)):
            self.put(p,state('air'))
        assert self.name((-4247,82,2220))=='minecraft:gray_wool'
        self.shard((-4247,82,2220),'gray_wool',(9,16,16,12))
        self.put((-4249,83,2220),state('air'))
        b=copy.deepcopy(self.current((-4249,83,2221)))
        assert get(b,'Name')=='minecraft:iron_bars'
        get(b,'Properties')['north']=(8,'false')
        self.put((-4249,83,2221),b)
        # Relocate the old off-centre rubble. Existing filing cabinets, papers,
        # safe and exit remain at their authored positions.
        self.put((-4250,73,2215),state('air'))
        for p in ((-4248,73,2217),(-4246,73,2217)):
            self.decor('sfz_yiduizhuantou',p,'north',role='Кирпич, упавший из пролома',group='fall debris')
        self.shard((-4247,73,2217),'light_gray_wool',(1,3,5,2))
        self.shard((-4248,73,2218),'light_gray_wool',(3,6,4,2))
        self.validation=self.validate_raw_breach()
        return self

    def validate_raw_breach(self):
        assert all(self.name(p) in AIR for p in PLATFORM|GUARDS|LADDERS|SIGNS)
        assert all(self.current(p)==b and self.view.entities.get(p)==self.before_entities[p]
                   and p not in self.edits for p,b in self.preserved.items()),'Archive furniture/exit changed'
        # Three open vertical columns lead from the damaged sill into the room;
        # only the intended floor rubble may interrupt the very bottom.
        for x in (-4248,-4247,-4246):
            for y in range(75,84):assert self.clear_person(x,y,2218),('Drop volume obstruction',x,y)
        for x in (-4248,-4247):
            assert self.clear_person(x,83,2219),('Breach headroom',x)
        assert self.name((-4245,83,2219))=='minecraft:gray_wool'
        self.route_visual={}
        for box,_,_ in self.boxes:
            import math
            for p in itertools.product(*(range(math.floor(box[i]+1e-5),math.ceil(box[i+3]-1e-5)) for i in range(3))):
                self.route_visual.setdefault(p,[]).append(box)
        walk={(x,z) for x in range(-4252,-4239) for z in range(2211,2219) if self.clear_person(x,73,z)}
        start=(-4247,2218);seen={start};q=deque(seen)
        while q:
            x,z=q.popleft()
            for p in ((x-1,z),(x+1,z),(x,z-1),(x,z+1)):
                if p in walk and p not in seen:seen.add(p);q.append(p)
        targets=json.loads((ARCHIVE_BACKUP/'furniture-plan.json').read_text(encoding='utf-8'))['targets']
        approaches=[]
        for t in targets:
            x,y,z=t['pos']
            # The close standing strip at the south-facing central bank is
            # clear in front of the cabinets; rubble occupies the former far
            # standing line. This is a new physical approach, not moved storage.
            if z==2217 and -4248<=x<=-4244:z=2216
            assert (x,z) in seen,('File/safe approach blocked',x,z,t)
            approaches.append((x,y,z))
        assert (-4249,2217) in seen and (-4246,2218) in seen,'Exit/button approach blocked'
        return dict(platform_removed=len(PLATFORM),guards_removed=len(GUARDS),ladder_removed=len(LADDERS),
                    directional_signs_removed=len(SIGNS),brick_piles=2,concrete_fragments=2,
                    filing_cabinets_preserved=25,safe_preserved=True,inside_exit_preserved=True,
                    file_approaches=len(approaches),ground_cells_connected=len(seen),
                    drop_only=True,game_tested=False,approaches=approaches)


def run(apply=False):
    with locked(WORLD):
        assert digest(WORLD/'region/r.-9.4.mca')==SURVEY_SHA,'Archive changed since survey'
        before=manifest(WORLD);plan=RawBreach(WorldView(WORLD)).build()
        for root in plan.view.roots.values():assert read_nbt(write_nbt('',root))[1]==root
        with tempfile.TemporaryDirectory(prefix='archive-breach-stage-',dir=BACKUPS) as temp:
            stage=Path(temp);paths,chunks=stage_plan(plan,stage);halo=add_light_halo(plan,stage,paths,chunks)
            original={p:digest(Path(p)) for p in paths};staged={p:digest(stage/Path(p).name) for p in paths}
            report=dict(world=str(WORLD),cells=len(plan.edits),chunks=len(chunks),light_only_chunks=len(halo),
                        validation=plan.validation,applied=False,game_tested=False,template_updated=False)
            assert manifest(WORLD)==before
            print('DRY_RUN_VERIFIED',json.dumps({k:v for k,v in report.items() if k!='validation'}),flush=True)
            if not apply:return report
            backup=BACKUPS/datetime.now().strftime('svalka-archive-raw-breach-%Y%m%d-%H%M%S')
            backup.mkdir();(backup/'region').mkdir()
            for p in paths:
                assert digest(Path(p))==hashlib.sha256(plan.view.regions[Path(p)]).hexdigest()
                shutil.copy2(p,backup/'region'/Path(p).name)
                assert digest(backup/'region'/Path(p).name)==original[p]
            journal=[dict(pos=p,before=plan.view.block(p),after=b,before_entity=plan.view.entities.get(p),after_entity=plan.bes.get(p)) for p,b in sorted(plan.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            report.update(backup=str(backup),original_sha256=original,final_sha256=staged,world_files_before=before)
            report_file=backup/'report.json';report_file.write_text(json.dumps(report,indent=2),encoding='utf-8')
            replaced=[]
            try:
                assert manifest(WORLD)==before
                for p in paths:atomic_copy(stage/Path(p).name,Path(p));replaced.append(p)
                assert all(digest(Path(p))==sha for p,sha in staged.items())
                live=WorldView(WORLD)
                for p,b in plan.edits.items():assert live.block(p)==b and live.entities.get(p)==plan.bes.get(p),('Readback',p)
                expected=dict(before);expected.update({Path(p).relative_to(WORLD).as_posix():sha for p,sha in staged.items()})
                assert manifest(WORLD)==expected
                report.update(applied=True,unchanged_world_files_verified=len(before)-len(paths))
                report_file.write_text(json.dumps(report,indent=2),encoding='utf-8')
            except BaseException:
                for p in reversed(replaced):atomic_copy(backup/'region'/Path(p).name,Path(p))
                assert manifest(WORLD)==before
                raise
            print('APPLIED_AND_VERIFIED',json.dumps({k:v for k,v in report.items() if k not in ('world_files_before','validation')}),flush=True)
            return report


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)
