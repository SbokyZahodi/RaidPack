"""Rebuild the surveyed Kishka farm offline. Dry-run default; never starts Minecraft."""
from __future__ import annotations
import argparse
import gzip
import hashlib
import json
import shutil
import tempfile
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import Plan, WorldView, INSTANCE, BACKUPS, AIR, PLANTS, state, digest, stage_plan
from nbtlib import get, read_nbt, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import locked, manifest, atomic_copy

WORLD = INSTANCE / 'saves/projecty-world'
SURVEY = 'bac4c31b5b656fb8fa4c61c04d1533da9f27d5dd77d6f042bff577cb15397e97'


class Farm(Plan):
    def put(self, pos, block, entity=None):
        x,y,z=pos
        assert -2885<=x<-2825 and 58<=y<=70 and 3612<=z<3653, pos
        self.edits[pos]=block
        self.bes.pop(pos,None)
        if entity:self.bes[pos]=entity

    def b(self,x,y,z,name,**props):self.put((x,y,z),state(name,**props))

    def fence(self,x,y,z,axis):
        self.b(x,y,z,'spruce_fence',north=str(axis=='z').lower(),south=str(axis=='z').lower(),
               east=str(axis=='x').lower(),west=str(axis=='x').lower(),waterlogged='false')

    def build(self):
        v=self.view
        cells=[[(x,y,z),v.block((x,y,z)),v.entities.get((x,y,z))]
               for x in range(-2885,-2825) for y in range(58,71) for z in range(3612,3653)]
        assert hashlib.sha256(json.dumps(cells,sort_keys=True).encode()).hexdigest()==SURVEY, 'Survey changed or already applied'
        # Existing structure only: no terrain, trees or neighbouring props are cleared.
        for x in range(-2872,-2834):
            for z in range(3620,3636):
                for y in range(59,70):
                    if get(v.block((x,y,z)),'Name') not in AIR:self.b(x,y,z,'air')
        # Barn: 33 x 13 m, masonry plinth, timber posts, continuous gabled roof.
        for x in range(-2870,-2837):
            for z in range(3622,3635):
                self.b(x,58,z,'stone_bricks' if (x+z)%11 else 'cracked_stone_bricks')
                if x in (-2870,-2838) or z in (3622,3634):
                    for y in range(59,63):
                        material='bricks' if y==59 else 'spruce_planks'
                        if x in (-2870,-2864,-2858,-2852,-2846,-2838):material='spruce_wood'
                        self.b(x,y,z,material,**({'axis':'y'} if material=='spruce_wood' else {}))
            for z in range(3621,3636):
                h=63+min(z-3621,3635-z)
                if z==3628:self.b(x,h,z,'nether_brick_slab',type='bottom',waterlogged='false')
                else:self.b(x,h,z,'nether_brick_stairs',facing='south' if z<3628 else 'north',half='bottom',shape='straight',waterlogged='false')
                # End gables fill below the roof, meeting the underside without gaps.
                if x in (-2870,-2838):
                    for y in range(63,h):self.b(x,y,z,'spruce_planks')
        # Two broad north/south doors and a west connection to the paddock.
        for z in (3622,3634):
            for x in range(-2869,-2838):self.b(x,63,z,'spruce_wood',axis='x')
            for x in range(-2857,-2853):
                for y in range(59,63):self.b(x,y,z,'air')
        for z in range(3627,3630):
            for y in range(59,62):self.b(-2870,y,z,'air')
        for x in (-2867,-2861,-2850,-2843):
            for z in (3622,3634):
                for y in (60,61):self.b(x,y,z,'glass',**{})
        # Cattle stalls open into a three-metre central feed/service aisle.
        for x in (-2869,-2865,-2861):
            for z in (3623,3624,3625,3631,3632,3633):self.fence(x,59,z,'z')
        for x in range(-2868,-2858):
            for z in (3623,3633):self.b(x,59,z,'hay_block',axis='y')
        # Hay store and packing corner in the eastern end; access faces central aisle.
        for x in range(-2844,-2839):
            for z in (3623,3624,3632,3633):
                self.b(x,59,z,'hay_block',axis='y')
                if (x+z)%3:self.b(x,60,z,'hay_block',axis='y')
        for x in (-2850,-2848):
            self.b(x,59,3623,'barrel',facing='south',open='false')
        for x in (-2850,-2849,-2848):
            self.b(x,59,3633,'crafting_table' if x==-2849 else 'spruce_planks')
        # Supported hanging lamps on transverse roof ties.
        for x in (-2867,-2855,-2842):
            for z in range(3623,3634):self.b(x,63,z,'spruce_wood',axis='z')
            self.b(x,62,3628,'lantern',hanging='true',waterlogged='false')
        # Entrance apron follows the existing gravel approach, no raised platform.
        for x in range(-2871,-2835):
            for z in range(3616,3622):
                if get(v.block((x,58,z)),'Name') in {'minecraft:grass_block','minecraft:gravel','minecraft:dirt'}:
                    self.b(x,58,z,'coarse_dirt' if (x*7+z)%5 else 'gravel')
        for x in range(-2857,-2853):
            for z in range(3612,3653):
                if 3622<=z<=3634:continue
                self.b(x,58,z,'gravel' if (x+z)%3 else 'coarse_dirt')
                if get(v.block((x,59,z)),'Name') in PLANTS:self.b(x,59,z,'air')
        # Western animal paddock, gate aligned with barn door; empty of spawned mobs.
        for x in range(-2884,-2871):
            for z in range(3622,3635):
                if x in (-2884,-2872) or z in (3622,3634):
                    if x==-2872 and 3627<=z<=3629:continue
                    if z==3622 and x in (-2879,-2878):continue
                    self.fence(x,59,z,'z' if x in (-2884,-2872) else 'x')
                elif (x*13+z*7)%5<2:self.b(x,58,z,'coarse_dirt')
        for z in range(3625,3631):
            self.b(-2883,59,z,'water_cauldron',level='3')
        for x in (-2881,-2880,-2879):self.b(x,59,3633,'hay_block',axis='y')
        # South kitchen garden: two plots, irrigation under open sky and clear paths.
        for xa,xb,crop,age in [(-2869,-2860,'wheat','7'),(-2851,-2842,'potatoes','7')]:
            for x in range(xa,xb+1):
                for z in range(3640,3651):
                    if z==3645:
                        self.b(x,58,z,'water',level='0')
                        self.b(x,59,z,'air')
                    else:
                        self.b(x,58,z,'farmland',moisture='7')
                        self.b(x,59,z,crop,age=age if (x+z)%4 else '4')
            for x in range(xa-1,xb+2):
                for z in (3639,3651):self.fence(x,59,z,'x')
            for z in range(3640,3651):
                for x in (xa-1,xb+1):
                    if z in (3642,3643):continue
                    self.fence(x,59,z,'z')
        # Open-sided tool/supply lean-to east of barn.
        for x in range(-2833,-2826):
            for z in range(3622,3633):
                self.b(x,58,z,'cobblestone')
                self.b(x,63,z,'spruce_slab',type='bottom',waterlogged='false')
        for x in (-2833,-2827):
            for z in (3622,3632):
                for y in range(59,63):self.b(x,y,z,'spruce_wood',axis='y')
        for z in (3624,3626,3628):self.b(-2827,59,z,'barrel',facing='west',open='false')
        # Localised discarded packaging and repair debris. Exact installed collision cells.
        for name,q,facing in [('za_wu_1',(-2830,59,3630),'south'),
                              ('za_wu_2',(-2848,59,3618),'east'),
                              ('zhi_xiang_1',(-2840,59,3627),'north'),
                              ('sfz_mutouxiangzi',(-2850,59,3624),'south'),
                              ('zhi_xiang_2',(-2866,59,3618),'north')]:
            self.decor(name,q,facing)
        # Verify all reserved walking corridors at player height, and solid support.
        route={(x,z) for x in range(-2857,-2853) for z in range(3612,3653)}
        route|={(x,z) for x in range(-2873,-2839) for z in range(3627,3630)}
        route-={(-2840,z) for z in range(3627,3630)}
        for x,z in route:
            assert get(self.current((x,58,z)),'Name') not in AIR
            for y in (59,60):assert get(self.current((x,y,z)),'Name') in AIR, ('Blocked route',x,y,z)
        # Drop exact no-ops, retaining any deliberately removed old block entities.
        self.edits={q:b for q,b in self.edits.items() if b!=v.block(q) or q in v.entities or q in self.bes}
        self.route_cells=len(route)
        return self


def run(apply=False):
    with locked(WORLD):
        v=WorldView(WORLD);p=Farm(v).build()
        for root in v.roots.values():assert read_nbt(write_nbt('',root))[1]==root
        BACKUPS.mkdir(parents=True,exist_ok=True)
        with tempfile.TemporaryDirectory(prefix='kishka-farm-stage-',dir=BACKUPS) as folder:
            stage=Path(folder);paths,chunks=stage_plan(p,stage);halo=add_light_halo(p,stage,paths,chunks)
            summary=dict(world=str(WORLD),cells=len(p.edits),block_entities=len(p.bes),geometry_chunks=len(chunks),
                         light_only_chunks=len(halo),regions=sorted(paths),route_cells=p.route_cells,
                         decor=p.anchors,applied=False,game_tested=False,template_updated=False)
            print('DRY_RUN_VERIFIED',json.dumps(summary),flush=True)
            if not apply:return summary
            before=manifest(WORLD);template=manifest(INSTANCE/'projecty/projecty-world')
            backup=BACKUPS/('kishka-farm-'+datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
            (backup/'region').mkdir(parents=True)
            originals={raw:hashlib.sha256(v.regions[Path(raw)]).hexdigest() for raw in paths}
            final={raw:digest(stage/Path(raw).name) for raw in paths}
            for raw in sorted(paths):
                assert digest(Path(raw))==originals[raw], ('Source changed',raw)
                shutil.copy2(raw,backup/'region'/Path(raw).name)
                assert digest(backup/'region'/Path(raw).name)==originals[raw]
            journal=[dict(pos=q,before=v.block(q),after=b,before_entity=v.entities.get(q),after_entity=p.bes.get(q)) for q,b in sorted(p.edits.items())]
            (backup/'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
            summary.update(backup=str(backup),original_sha256=originals,final_sha256=final)
            report=backup/'report.json';report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            replaced=[]
            try:
                assert manifest(WORLD)==before and manifest(INSTANCE/'projecty/projecty-world')==template
                for raw in sorted(paths):atomic_copy(stage/Path(raw).name,Path(raw));replaced.append(raw)
                live=WorldView(WORLD)
                for q,b in p.edits.items():
                    assert live.block(q)==b, ('Live mismatch',q)
                    assert live.entities.get(q)==p.bes.get(q), ('Live BE mismatch',q)
                expected=dict(before);expected.update({Path(raw).relative_to(WORLD).as_posix():sha for raw,sha in final.items()})
                assert manifest(WORLD)==expected, 'Unexpected world file changed'
                assert manifest(INSTANCE/'projecty/projecty-world')==template, 'Template changed'
                summary.update(applied=True,template_unchanged=True,unchanged_world_files_verified=len(before)-len(paths))
                report.write_text(json.dumps(summary,indent=2),encoding='utf8')
            except BaseException:
                for raw in reversed(replaced):atomic_copy(backup/'region'/Path(raw).name,Path(raw))
                assert manifest(WORLD)==before
                raise
            print('APPLIED_AND_VERIFIED',json.dumps(summary),flush=True)
            return summary


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply)

