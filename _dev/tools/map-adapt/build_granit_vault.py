"""Carve and furnish the sealed special-storage vault in Granit's armoury.

HISTORICAL first pass (backup granit_vault20261205T082018Z). The current layout
is produced by rework_granit_vault_v2.py: the door sits at the wall centre
z 2127..2129, and the five sea-lanterns from light() were removed so the vault
is intentionally dark. Run that script instead of this one.

Part of the Granit structure: the room is cut out of the solid stone behind the
armoury's west wall (plane x=-5496, z 2122..2134), with a 3x4 sealed steel door
in the opening z 2126..2128, y 73..76. The write is staged, backed up and
verified by add_bunker_loot.run; dry-run by default.
"""

import argparse
from collections import Counter

from add_bunker_loot import run
from dress_agroprom import AIR, Plan, state
from nbtlib import get


DOOR_X = -5496
WEST_WALL = -5514
ROOM_WEST = -5513
ROOM_EAST = -5497
WALL_Z0, WALL_Z1 = 2121, 2135
ROOM_Z0, ROOM_Z1 = 2122, 2134
FLOOR_Y = 72
CEIL_Y = 79
ROOM_Y0, ROOM_Y1 = 73, 78
DOOR_Z0, DOOR_Z1 = 2126, 2128
DOOR_Y0, DOOR_Y1 = 73, 76

STONE = {'minecraft:stone'}
CEIL = {'minecraft:stone', 'minecraft:stone_bricks'}
WALL = {'minecraft:stone', 'minecraft:stone_bricks', 'minecraft:gray_terracotta'}
PROP = {'zcraft_decorations:sfz_qiangguizi', 'zcraft_decorations:collision_proxy'}


def wall_state(y):
    return (state('minecraft:gray_terracotta') if y == 74
            else state('minecraft:stone_bricks'))


def door_state(y, z):
    panel = (y - DOOR_Y0) * 3 + z - DOOR_Z0
    return state('examplemod:granit_vault_door', panel=str(panel), sealed='true')


class VaultPlan(Plan):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter({'vault_room': 1, 'vault_door_panels': 12,
                                 'vault_gold_safe': 1, 'vault_props': 13})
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
        if entity:
            raise ValueError(f'Protected block entity at {pos}')
        if before != block:
            self.put(pos, block)

    def clear_carried_prop(self, pos):
        """Remove one collision cell of the moved weapon shelf, keeping checks."""
        before = self.view.block(pos)
        identifier = get(before, 'Name')
        if identifier not in PROP:
            raise ValueError(f'Unexpected shelf block {identifier} at {pos}')
        entity = self.view.entities.get(pos)
        if entity:
            if get(entity, 'id') != 'zcraft_decorations:collision_proxy':
                raise ValueError(f'Protected block entity at {pos}')
            if get(entity, 'BlockName') != 'sfz_qiangguizi':
                raise ValueError(f'Foreign collision proxy at {pos}')
        self.put(pos, state('minecraft:air'))

    def carve(self):
        for x in range(ROOM_WEST, ROOM_EAST + 1):
            for z in range(ROOM_Z0, ROOM_Z1 + 1):
                self.replace((x, FLOOR_Y, z), STONE, state('minecraft:smooth_stone'))
                for y in range(ROOM_Y0, ROOM_Y1 + 1):
                    self.replace((x, y, z), STONE, state('minecraft:air'))

    def shell(self):
        for x in range(WEST_WALL, DOOR_X + 1):
            for z in range(WALL_Z0, WALL_Z1 + 1):
                self.replace((x, CEIL_Y, z), CEIL, state('minecraft:stone_bricks'))

        for z in range(WALL_Z0, WALL_Z1 + 1):
            for y in range(ROOM_Y0, ROOM_Y1 + 1):
                self.replace((WEST_WALL, y, z), WALL, wall_state(y))

        for x in range(WEST_WALL, DOOR_X + 1):
            for y in range(ROOM_Y0, ROOM_Y1 + 1):
                self.replace((x, y, WALL_Z0), WALL, wall_state(y))
                self.replace((x, y, WALL_Z1), WALL, wall_state(y))

        for z in range(WALL_Z0, WALL_Z1 + 1):
            for y in range(ROOM_Y0, ROOM_Y1 + 1):
                if DOOR_Z0 <= z <= DOOR_Z1 and DOOR_Y0 <= y <= DOOR_Y1:
                    continue
                self.replace((DOOR_X, y, z), WALL, wall_state(y))

        for z in range(DOOR_Z0, DOOR_Z1 + 1):
            for y in range(DOOR_Y0, DOOR_Y1 + 1):
                self.replace((DOOR_X, y, z), WALL, door_state(y, z))

    def light(self):
        for z in (2124, 2128, 2132):
            self.replace((-5507, CEIL_Y, z), CEIL,
                         state('minecraft:sea_lantern'))
        for z in (2124, 2132):
            self.replace((WEST_WALL, 77, z), WALL, state('minecraft:sea_lantern'))

    def move_shelf(self):
        for pos in ((-5495, 73, 2127), (-5495, 73, 2128),
                    (-5495, 74, 2127), (-5495, 74, 2128)):
            self.clear_carried_prop(pos)
        self.decor('sfz_qiangguizi', (-5495, 73, 2132), 'east')

    def furnish(self):
        # Raised plinth and the special gold safe: the room's focal point.
        for z in (2127, 2128, 2129):
            self.replace((-5513, 73, z), STONE, state('minecraft:smooth_stone'))
        self.put((-5513, 74, 2128), state('examplemod:granit_gold_safe', facing='east'))

        self.decor('sfz_baoxiangui', (-5513, 73, 2123), 'east')
        self.decor('sfz_baoxianxiang', (-5513, 73, 2133), 'east')
        self.decor('sfz_qiangguizi', (-5507, 73, 2122), 'south')
        self.decor('sfz_qiangguizi', (-5503, 73, 2122), 'south')
        self.decor('sfz_csdanyaoxiang', (-5510, 73, 2134), 'north')
        self.decor('sfz_jcqb', (-5505, 73, 2134), 'north')
        self.decor('sfz_daxingwuqixiang', (-5500, 73, 2134), 'north')
        self.decor('sfz_zmzhuozi', (-5501, 73, 2130), 'west')
        self.decor('sfz_wenjian_33', (-5501, 74, 2130), 'west')
        self.decor('sfz_wenjian_33', (-5510, 73, 2133), 'north')
        self.decor('sfz_laji_5', (-5511, 73, 2122), 'south')
        self.decor('sfz_lajidai', (-5499, 73, 2125), 'north')

    def verify_route(self):
        points = [(x, 73, 2127) for x in range(-5512, -5497)]
        points += [(x, 73, 2127) for x in range(-5495, -5492)]
        for x, y, z in points:
            for yy in (y, y + 1):
                if get(self.current((x, yy, z)), 'Name') not in AIR:
                    raise ValueError(f'Blocked vault aisle at {(x, yy, z)}')
        self.routes.append({'target': 'granit_vault_door', 'points': points})

    def build(self):
        self.carve()
        self.shell()
        self.light()
        self.move_shelf()
        self.furnish()
        self.verify_route()
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    args = parser.parse_args()
    run(args.apply, plan_factory=VaultPlan, backup_prefix='granit_vault',
        validation='Solid-stone survey of the whole room volume; 12 sealed door panels; '
                   'clear central aisle from door to gold safe; ZCraft collision caches match; '
                   'exact staged NBT and protected character template')
