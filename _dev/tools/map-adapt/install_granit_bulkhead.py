"""Replace the disused mock-up at the north end of Granit's bunker corridor."""

import argparse
from collections import Counter

from add_bunker_loot import run
from dress_agroprom import AIR, Plan, state
from nbtlib import get


DOOR_X, DOOR_Y, WALL_Z = -5477, 67, 2068
WIDTH, HEIGHT = 7, 5
WEST, EAST = -5479, -5469
DEBRIS = AIR | {
    'minecraft:black_wool', 'minecraft:emerald_block', 'minecraft:glass',
    'minecraft:green_terracotta', 'minecraft:nether_bricks', 'minecraft:nether_brick_slab',
    'framedblocks:framed_sloped_stairs',
}
FLOOR = {'minecraft:stone', 'minecraft:chiseled_stone_bricks', 'minecraft:sand'}
BAG = 'sfz_dengshanbao_2'


def door_state(x, y):
    panel = (y - DOOR_Y) * WIDTH + x - DOOR_X
    return state('examplemod:granit_bulkhead', panel=str(panel))


class BulkheadPlan(Plan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter({'steel_bulkhead': 1})
        self.cards = []
        self.routes = []
        self.rooms = {}
        self.trucks = []

    def replace(self, pos, expected, block):
        before = self.view.block(pos)
        identifier = get(before, 'Name')
        if identifier not in expected:
            raise ValueError(f'Unexpected existing block {identifier} at {pos}')
        entity = self.view.entities.get(pos)
        if entity and not (identifier == 'framedblocks:framed_sloped_stairs'
                           and get(entity, 'id') == 'framedblocks:framed_tile'):
            raise ValueError(f'Protected block entity at {pos}')
        if before != block:
            self.put(pos, block)

    def add_lamps(self):
        # One concealed source immediately in front of each visible lamp lens.
        for x in (DOOR_X + 1, DOOR_X + WIDTH - 2):
            self.replace((x, DOOR_Y + HEIGHT - 1, WALL_Z + 1), AIR,
                         state('light', level=12, waterlogged='false'))
        self.features['bulkhead_lights'] = 2

    def build(self):
        old_bag = (WEST + 1, DOOR_Y, WALL_Z)
        if self.view.block(old_bag) != state('zcraft_decorations:' + BAG, facing='south'):
            raise ValueError('Surveyed bag is missing or was moved')
        for z in range(WALL_Z, 2075):
            for x in range(WEST + 1, EAST):
                color = 'yellow_concrete' if x == DOOR_X and z in (2072, 2073) else 'smooth_stone'
                self.replace((x, DOOR_Y - 1, z), FLOOR, state(color))

        for z in range(WALL_Z + 1, 2075):
            for x in range(WEST, EAST + 1):
                for y in range(DOOR_Y, DOOR_Y + HEIGHT):
                    self.replace((x, y, z), DEBRIS, state('air'))

        for x in range(WEST, EAST + 1):
            for y in range(DOOR_Y, 74):
                pos = (x, y, WALL_Z)
                expected = DEBRIS | {'minecraft:stone'}
                if pos == old_bag:
                    expected = {'zcraft_decorations:' + BAG}
                if DOOR_X <= x < DOOR_X + WIDTH and y < DOOR_Y + HEIGHT:
                    block = door_state(x, y)
                else:
                    block = state('stone')
                self.replace(pos, expected, block)

        self.add_lamps()
        self.decor(BAG, (WEST + 1, DOOR_Y, WALL_Z + 1), 'south')
        self.routes.append({
            'target': 'granit_bulkhead',
            'points': [(DOOR_X + WIDTH // 2, DOOR_Y, z) for z in range(2080, WALL_Z, -1)],
        })
        for x, y, z in self.routes[0]['points']:
            if any(get(self.current((x, yy, z)), 'Name') not in AIR for yy in (y, y + 1)):
                raise ValueError(f'Blocked approach to bulkhead at {(x, y, z)}')
        return self


class HatchLightingPlan(BulkheadPlan):
    def build(self):
        self.features.clear()
        for x in range(DOOR_X, DOOR_X + WIDTH):
            for y in range(DOOR_Y, DOOR_Y + HEIGHT):
                if self.view.block((x, y, WALL_Z)) != door_state(x, y):
                    raise ValueError('Expected the installed Granit bulkhead')

        self.add_lamps()
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--relight', action='store_true', help='Add the pressure hatch lamps to an existing installation')
    args = parser.parse_args()
    if args.relight:
        run(args.apply, plan_factory=HatchLightingPlan, backup_prefix='granit-hatch-lighting-',
            validation='All 35 existing door tiles verified; two clear lamp cells; exact NBT and protected character template')
    else:
        run(args.apply, plan_factory=BulkheadPlan, backup_prefix='granit-bulkhead-',
            validation='Surveyed materials; clear central approach; fitted ZCraft prop; exact staged NBT and protected character template')
