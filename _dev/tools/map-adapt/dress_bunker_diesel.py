"""Dress the existing smooth bunker diesel room as a fuel supply station.

Offline only, dry-run unless --apply. Keeps existing loot/storage positions,
generators, circuits, architecture and all other rooms. No gameplay changes.
"""
import argparse
import json

from rework_military_bunker import Bunker, BACKUPS
from add_bunker_loot import run
from dress_agroprom import AIR, state
from nbtlib import get

PREVIOUS=BACKUPS/'smooth-bunker-loot-20261016T004830Z/report.json'


class DieselPlan(Bunker):
    def __init__(self,view):
        super().__init__(view)
        previous=json.loads(PREVIOUS.read_text(encoding='utf-8'))
        self.cards=previous['furniture_cards'].copy()
        self.rooms,self.trucks=previous['rooms'],previous['trucks']
        self.targets=[(r['target'],tuple(r['points'][-1])) for r in previous['routes']]
        for a in self.cards:
            assert view.block(tuple(a['pos']))==state('zcraft_decorations:'+a['id'],facing=a['facing']), ('Existing furniture differs',a['pos'])
            self.boxes.extend((b,a['id'],a['pos']) for b in self.visual_boxes(a['id'],a['pos'],a['facing']))

    def put(self,p,block,entity=None):
        x,y,z=p
        assert -5464<=x<=-5452 and 66<=y<=70 and 2069<=z<=2079, ('Outside diesel interior',p)
        old=self.view.block(p)
        assert p not in self.view.entities, ('Existing BlockEntity',p)
        if y==66:
            assert old==state('smooth_stone'), ('Unexpected floor',p)
        else:
            assert get(old,'Name') in AIR, ('Existing object',p,get(old,'Name'))
        assert p not in self.edits, ('Overlapping authored cells',p)
        self.edits[p]=block
        if entity:self.bes[p]=entity

    def build(self):
        # Six sealed reserve drums in two rows. Both long faces remain accessible.
        # A flush concrete spill surface keeps all drum bottoms at the floor plane.
        for x in (-5462,-5461):
            for z in (2074,2075,2076):
                self.block(x,66,z,'iron_block')
                use=(x-.5 if x==-5462 else x+1.5,67,z+.5)
                self.decor('sfz_youtong',(x,67,z),'north',role='Sealed reserve diesel drum',group='reserve fuel bank',use=use)
        # Two day-use drums and a bench for filling portable cans.
        for x in (-5456,-5455):
            self.decor('sfz_youtong',(x,67,2075),'north',role='Day-use transfer drum',group='fuel transfer station',use=(x+.5,67,2076.5))
        self.native_counter(-5456,-5454,2077)
        for x in (-5456,-5455,-5454):
            self.decor('sfz_dishangdeqiyoutong',(x,68,2077),'north',role='Filled portable fuel can on filling bench',
                       group='fuel transfer station',use=(x+.5,67,2076.5),tabletop=True)
        # An extension of the existing tool bench receives returned empty cans.
        # The original lootable toolbox remains exactly where it was.
        self.native_counter(-5464,-5462,2078)
        for x in (-5464,-5463,-5462):
            self.decor('sfz_dishangdeqiyoutong',(x,68,2078),'south',role='Empty can returned for refill',
                       group='empty can return bench',use=(x+.5,67,2079.5),tabletop=True)
        # Ready-to-carry pair is beside the reserve, outside generator service space.
        for x in (-5462,-5461):
            self.decor('sfz_dishangdeqiyoutong',(x,67,2073),'north',role='Portable diesel reserve awaiting pickup',
                       group='reserve fuel bank',use=(x+.5,67,2072.5))
        self.sign((-5464,69,2073),'east',['ДИЗТОПЛИВО','РЕЗЕРВ / 6 БОЧЕК','Канистры к выдаче','Тару вернуть'])
        self.sign((-5455,70,2079),'north',['ПОСТ ПЕРЕЛИВА','Полные — справа','Пустые — слева','Выдача в канистрах'])
        self.sign((-5463,70,2079),'north',['ПУСТАЯ ТАРА','Слить остатки','Канистры на стол','Инструмент рядом'])
        self.features.update(fuel_drums=8,portable_fuel_cans=8,transfer_stations=1,
                             signs_added=3,counter_cells_added=6,existing_loot_positions_preserved=True)
        assert len(self.anchors)==16
        self.validate_access()
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=DieselPlan,backup_prefix='smooth-bunker-diesel-')
