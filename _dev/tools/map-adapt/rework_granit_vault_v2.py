"""Second Granit vault pass: centre the door, card-reader leaf, dark room.

Moves the 3x4 sealed door from z=2126..2128 to the wall centre z=2127..2129,
replaces all five sea-lanterns with local stone_bricks, and makes the four
armoury wall cabinets symmetrical about the doorway (z=2128).

Only the surveyed cells are touched; every replacement asserts the expected
block first. One apply with backup prefix granit_vault_v2.
"""

import argparse
from collections import Counter

from add_bunker_loot import run
from dress_agroprom import Plan, state
from nbtlib import get


DOOR_X = -5496
DOOR_Y0, DOOR_Y1 = 73, 76
DOOR_Z0, DOOR_Z1 = 2127, 2129
OLD_Z0, OLD_Z1 = 2126, 2128
WALL_Y = 74

WALL_BLOCK = 'minecraft:stone_bricks'
ACCENT_BLOCK = 'minecraft:gray_terracotta'
DOOR_BLOCK = 'examplemod:granit_vault_door'
CABINET_NAME = 'sfz_qiangguizi'
CABINET = 'zcraft_decorations:' + CABINET_NAME
PROXY = 'zcraft_decorations:collision_proxy'

LIGHTS = [
    (-5507, 79, 2124),
    (-5507, 79, 2128),
    (-5507, 79, 2132),
    (-5514, 77, 2124),
    (-5514, 77, 2132),
]
CEILING_LIGHTS = {LIGHTS[0], LIGHTS[1], LIGHTS[2]}

# The old cabinet at z=2124 occupies z=2124..2125; these are its four cells.
OLD_CABINET_CELLS = [(-5495, 73, 2124), (-5495, 74, 2124),
                     (-5495, 73, 2125), (-5495, 74, 2125)]
NEW_CABINET_ANCHORS = [(-5495, 73, 2123), (-5495, 73, 2125)]


def wall_state(y):
    return state(ACCENT_BLOCK if y == WALL_Y else WALL_BLOCK)


def door_state(y, z):
    panel = (y - DOOR_Y0) * 3 + (z - DOOR_Z0)
    return state(DOOR_BLOCK, panel=str(panel), sealed='true')


class VaultReworkPlan(Plan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter({'vault_door_moved': 1, 'vault_door_panels': 12,
                                 'vault_lights_removed': 5,
                                 'armoury_cabinet_moved': 1,
                                 'armoury_cabinet_added': 1})
        self.cards = []
        self.routes = []
        self.rooms = {}
        self.trucks = []

    def replace(self, pos, expected, block):
        before = self.view.block(pos)
        identifier = get(before, 'Name')
        if identifier not in expected:
            raise ValueError(f'Unexpected existing block {identifier} at {pos}')
        if pos in self.view.entities:
            raise ValueError(f'Protected block entity at {pos}')
        if before != block:
            self.put(pos, block)

    def clear_carried_prop(self, pos):
        before = self.view.block(pos)
        identifier = get(before, 'Name')
        entity = self.view.entities.get(pos)
        allowed = identifier == CABINET
        if identifier == PROXY and entity and str(get(entity, 'BlockName')).split(':')[-1] == 'sfz_qiangguizi':
            allowed = True
        if not allowed:
            raise ValueError(f'Unexpected block {identifier} at {pos}')
        self.put(pos, state('air'))

    def move_cabinets(self):
        for pos in OLD_CABINET_CELLS:
            self.clear_carried_prop(pos)
        for pos in NEW_CABINET_ANCHORS:
            self.decor(CABINET_NAME, pos, 'east')
        # The two existing cabinets at z=2130 and z=2132 stay untouched.
        for pos in [(-5495, 73, 2130), (-5495, 73, 2132)]:
            state_nbt = self.view.block(pos)
            if get(state_nbt, 'Name') != CABINET:
                raise ValueError(f'Expected existing cabinet at {pos}')

    def move_door(self):
        # Refill the old opening with the local wall pattern.
        for z in range(OLD_Z0, OLD_Z1 + 1):
            for y in range(DOOR_Y0, DOOR_Y1 + 1):
                self.replace((DOOR_X, y, z), {DOOR_BLOCK}, wall_state(y))
        # Cut the centred opening and fit the twelve sealed tiles.
        for z in range(DOOR_Z0, DOOR_Z1 + 1):
            for y in range(DOOR_Y0, DOOR_Y1 + 1):
                self.replace((DOOR_X, y, z), {WALL_BLOCK, ACCENT_BLOCK, DOOR_BLOCK}, door_state(y, z))

    def remove_lights(self):
        for pos in LIGHTS:
            self.replace(pos, {'minecraft:sea_lantern'}, state(WALL_BLOCK))

    def verify(self):
        # Doorway approach from the vault interior and from the armoury.
        for x in range(-5500, -5496):
            for y in (73, 74):
                for z in range(DOOR_Z0, DOOR_Z1 + 1):
                    if get(self.current((x, y, z)), 'Name') not in ('minecraft:air',):
                        raise ValueError(f'Blocked vault approach at {(x, y, z)}')
        for x in range(-5495, -5493):
            for y in (73, 74):
                for z in range(DOOR_Z0, DOOR_Z1 + 1):
                    if get(self.current((x, y, z)), 'Name') != 'minecraft:air':
                        raise ValueError(f'Blocked armoury approach at {(x, y, z)}')
        # z=2126 is filled with the wall; z=2127..2129 carry the moved door.
        for y in range(DOOR_Y0, DOOR_Y1 + 1):
            if get(self.current((DOOR_X, y, OLD_Z0)), 'Name') != get(wall_state(y), 'Name'):
                raise ValueError(f'Old doorway not filled at {(DOOR_X, y, OLD_Z0)}')
        for z in range(DOOR_Z0, DOOR_Z1 + 1):
            for y in range(DOOR_Y0, DOOR_Y1 + 1):
                if get(self.current((DOOR_X, y, z)), 'Name') != DOOR_BLOCK:
                    raise ValueError(f'Moved doorway missing at {(DOOR_X, y, z)}')
        return self

    def build(self):
        self.move_cabinets()
        self.move_door()
        self.remove_lights()
        self.verify()
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply, plan_factory=VaultReworkPlan, backup_prefix='granit_vault_v2',
        validation='Centred 3x4 door, five lantern cells backfilled with local stone, '
                   'four symmetric armoury cabinets; exact staged NBT and protected character template')
