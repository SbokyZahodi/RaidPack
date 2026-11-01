"""Add B-12 food stores beside the kitchen; dry-run unless --apply.

Installed ZCraft food cabinets and supply crate, water basket, food-related
floor litter. Existing furniture, vertical entry, medical area and books stay.
Uses the existing locked, fingerprinted, staged MCA transaction and routes.
"""
from __future__ import annotations

import argparse
import copy
import json

from dress_agroprom import AIR, WorldView, state
from rework_military_bunker import Bunker
from refine_b12_bunker import BACKUPS, run
from build_b12_vertical_shaft import VerticalShaft
from nbtlib import get

BASE = BACKUPS / 'b12-vertical-shaft-20261027T095227Z'
BOUNDS = (-5546, -5542, 65, 67, 2767, 2778)
SURVEY = '7e66dd36188c9aab8dd65cafe1344d27bc075389b05efe34098d535aa85bc227'


class FoodStores(VerticalShaft):
    def __init__(self, view):
        Bunker.__init__(self, view)
        self.layout = json.loads((BASE / 'layout.json').read_text(encoding='utf-8'))
        self.cards = copy.deepcopy(self.layout['furniture'])
        self.targets = [(r['target'], tuple(r['points'][-1])) for r in self.layout['routes'] if r['target'] != 'vertical ladder foot']
        self.original_count = len(self.cards)
        self.interior_cards = copy.deepcopy(self.cards)
        self.features = {}
        self.restored = set()
        self.allowed = set()
        for a in self.cards:
            p = tuple(a['pos'])
            assert view.block(p) == state('zcraft_decorations:' + a['id'], facing=a['facing']), ('Existing prop changed', p)
            self.boxes.extend((b, a['id'], p) for b in self.visual_boxes(a['id'], p, a['facing']))

    def put(self, p, block, entity=None):
        x, y, z = p
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('Bounds', p)
        old = self.view.block(p)
        be = self.view.entities.get(p)
        assert get(old, 'Name') in AIR or p in self.allowed, ('Protected existing cell', p)
        assert be is None or p in self.allowed, ('Protected existing BE', p)
        self.edits[p] = copy.deepcopy(block)
        self.bes.pop(p, None)
        if entity is not None:
            self.bes[p] = copy.deepcopy(entity)

    def prop(self, name, p, facing, *, role, use=None, wall=None, tolerance=.008):
        self.decor(name, p, facing, role=role, group='food reserve beside kitchen',
                   use=use, wall=wall, floor_tolerance=tolerance)
        self.cards[-1].update(loot_registered=name in {'sfz_shipingui', 'sfz_daxingshipingui', 'sfz_cangkuxiangzi'},
                              event='Rations issued beside kitchen; opened packaging remains at the reserve stores.')

    def build(self):
        # Keep kitchen rubbish, moving one wrapper out of the cupboard approach.
        old = next(a for a in self.cards if tuple(a['pos']) == (-5543, 65, 2769))
        assert old['id'] == 'sfz_laji_4'
        for off in old['collision_cells']:
            q = tuple(old['pos'][i] + off[i] for i in range(3))
            if q[1] < 65:
                continue
            self.allowed.add(q)
            self.put(q, state('air'))
        self.cards.remove(old)
        self.interior_cards.remove(old)
        self.boxes = [a for a in self.boxes if a[2] != tuple(old['pos'])]
        self.prop('sfz_laji_4', (-5546, 65, 2777), 'east', role='Ration packaging beside bulk stores, clear of the cupboard approach')
        self.cards[-1]['moved_from'] = old['pos']
        # Native NORTH is the open food face: rear panel z=15..16. Rotating WEST
        # puts the full rear face against the east wall x=-5541, with a 0 m gap.
        self.prop('sfz_daxingshipingui', (-5542, 65, 2768), 'west',
                  role='Full-height emergency food reserve next to the kitchen',
                  use=(-5542.5, 65, 2769), wall=(0, -5541, 'max'))
        self.prop('sfz_daxingshipingui', (-5542, 65, 2770), 'west',
                  role='Second stocked food cupboard, same reserve row',
                  use=(-5542.5, 65, 2771), wall=(0, -5541, 'max'))
        self.prop('sfz_cangkuxiangzi', (-5542, 65, 2776), 'west',
                  role='Bulk ration supply crate at the reserve receiving point',
                  use=(-5543.5, 65, 2776.5), wall=(0, -5541, 'max'))
        self.prop('sfz_zhuangmanshuilanzi', (-5544, 65, 2777), 'north',
                  role='Basket of reserve water beside the bulk ration case')
        # Multiple local traces of ration issue, rather than generic floor spam.
        self.prop('sfz_laji_3', (-5544, 65, 2770), 'north',
                  role='Small loose wrappers by the north cupboard', tolerance=.004)
        self.prop('sfz_sanluodeshiwu', (-5545, 65, 2776), 'east',
                  role='Spilled ration contents at the unpacking spot', tolerance=.003)
        self.prop('sfz_dishangguantou_1', (-5543, 65, 2778), 'north',
                  role='Discarded tin beside the water and ration store', tolerance=.003)
        self.prop('sfz_laji', (-5545, 65, 2778), 'north',
                  role='Torn packaging below the reserve supply group')
        self.features.update(food_cupboards=2, bulk_supply_cases=1, water_baskets=1,
                             added_props=8, relocated_litter=1, new_food_loot_containers=3)
        self.validate(expected_survey=SURVEY, expected_prop_count=self.original_count + 8)
        self.features['relocated_props'] = 1
        self.layout['previous_layout'] = str(BASE)
        self.layout['food_stores'] = dict(location=[-5542, 65, 2769],
            use='Take a ration from cupboards or bulk case, collect water, carry it to the adjacent kitchen.',
            state='Emergency reserves abandoned during ration issue; wrappers and a spilled meal remain nearby.',
            front_evidence='Food cupboard rear panel at native z=15..16; front at lower z; WEST faces into room.',
            loot='Installed RaidCrateLoot ALWAYS_LOOT_CRATES and CrateCategory.SUPPLY; live supply crate allow-list.',
            previous_layout=str(BASE), accepted=False)
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply, plan_factory=FoodStores, backup_prefix='b12-food-stores-',
        expected_survey=SURVEY, bounds=BOUNDS)
