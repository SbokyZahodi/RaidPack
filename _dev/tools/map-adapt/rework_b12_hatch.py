"""Rework the B-12 entrance into a large open red hatch and dress the bunker.

Offline only. Dry-run by default; --apply holds session.lock, stages the MCA
files, verifies every edited cell, keeps SHA-256 backups and a cell journal.
Never launches the game and never touches the character template.

The old 3 m wide dirt trench with two wooden doors is replaced by a 5x7 m
concrete throat: a stair flight descending from a ground-level pad through a
huge steel hatch cover standing open on its hinges, hydraulic posts, hazard
paint and floodlights. The interior gets a checkpoint at the stair foot and
ZCraft clutter/loot props along the walls without blocking the verified routes.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import random
import shutil
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

from dress_agroprom import (AIR, INSTANCE, NATURAL, PLANTS, WorldView, digest,
                            state, stage_plan, packed_position, unpacked_position)
from rework_military_bunker import Bunker, WORLD, world_hashes
from relocate_forest_bunker import nbt_compound
from smooth_terrain import read_chunk_from_region
from nbtlib import get, read_nbt, write_nbt

BACKUPS = Path(__file__).resolve().parents[2] / 'backups'
BOUNDS = (-5556, -5520, 62, 92, 2762, 2824)

# Interior of the new throat: 5 wide and 7 deep, corridor width continues.
HX0, HX1 = -5540, -5536
HZ0, HZ1 = 2794, 2810            # hall/vestibule/stairs footprint
HOLE_Z0, HOLE_Z1 = 2804, 2810    # open hatch above the stair head
PAD = (-5543, -5531, 2803, 2819)  # x0,x1,z0,z1 concrete pad
FLOOR_Y = 64                     # top of floor is 65 in the rooms
TOP = 80                         # walking surface of the pad (blocks at y=79)
STAIR_BASE = 2796                # first stair cell (tread top 66)
LID_Z = (2802, 2803)             # two-block thick cover standing open
LID_Y = (81, 88)
HINGE_Z = 2803

MAT_PAD = 'smooth_stone'
MAT_PAD_NAME = 'minecraft:smooth_stone'
MAT_CONCRETE_NAME = 'minecraft:gray_terracotta'
MAT_WALL = 'stone_bricks'
MAT_TRIM = 'polished_andesite'
MAT_CONCRETE = 'gray_terracotta'

SOLID_REMOVABLE = {f'minecraft:{n}' for n in (
    'stone', 'dirt', 'coarse_dirt', 'grass_block', 'gravel', 'sand', 'cobblestone',
    'mossy_cobblestone', 'stone_bricks', 'mossy_stone_bricks', 'stone_brick_stairs',
    'stone_brick_slab', 'cobblestone_wall', 'smooth_stone', 'polished_andesite',
    'gray_terracotta', 'grass', 'fern', 'tall_grass', 'dead_bush', 'oak_leaves',
    'stone_button', 'iron_bars', 'sea_lantern', 'redstone_wall_torch', 'lantern',
    'chain', 'iron_trapdoor', 'ladder', 'spruce_trapdoor', 'spruce_door',
    'oak_door', 'oak_wall_sign', 'oak_sign', 'birch_door', 'dark_oak_door')}
CAMO_NATURAL = NATURAL | {'minecraft:grass_block'}

LITTER = [
    'sfz_sanluoyaopin', 'sfz_sanluoyaopin_2', 'sfz_sanluoyaopin_3', 'sfz_sanluodeshiwu',
    'sfz_sanluodelanshiwu', 'sfz_dishangsanluodemuban', 'sfz_dishangsanluodezhuantou',
    'sfz_dishanganluodeshitouzuan', 'sfz_yiduizhuantou', 'sfz_dishangguantou_1',
    'sfz_dishangguantou_2', 'sfz_dishangguantou_3', 'sfz_dishangmeiqiguan',
    'sfz_dishangdeqiyoutong', 'sfz_dishangxueye', 'sfz_dishangxueye_2',
    'sfz_dishangxueye_4', 'sfz_wenjian_33', 'sfz_wenjian_34', 'sfz_wenjian_35',
    'sfz_wenjian_36', 'sfz_laji', 'sfz_laji_3', 'sfz_laji_4', 'sfz_laji_5',
    'sfz_laji_6', 'sfz_laji_7', 'sfz_laji_8', 'sfz_lajidai', 'sfz_lajitong',
    'sfz_zmlaji', 'sfz_zmlaji_1', 'sfz_liwuhe', 'sfz_caidanxiang', 'sfz_micaibao',
    'sfz_lvsewuqixiang', 'sfz_csdanyaoxiang', 'sfz_yiliaoxiangzi', 'sfz_gongjuxiang',
    'sfz_peijianxiang', 'sfz_shouqiang', 'sfz_heisebeibao', 'sfz_lvsebeibao',
    'sfz_heisebeibao_2', 'sfz_shoutibao', 'sfz_luntai', 'sfz_luntai_2',
    'sfz_mutouxiangzi', 'sfz_zhixiang', 'sfz_xlx_1', 'sfz_xlx_2', 'sfz_xlx_3',
    'sfz_xlx_4', 'sfz_xlx_5', 'sfz_buliangdejingdeng', 'sfz_buliangdejingdeng_2',
    'sfz_buliangdeyingguangbang', 'sfz_yingguangbang', 'sfz_dianping',
    'sfz_tiejiazi_1', 'sfz_tiejiazi_2', 'sfz_zuozi',
    'wu_zi_xiang_3', 'wu_zi_xiang_4', 'wu_zi_xiang_5', 'wu_zi_xiang_9',
    'sfz_muzhidangban', 'sfz_muzhidangbankechuanguo', 'sfz_banjindui',
    'sfz_gangjingdui', 'sfz_shuiniguan', 'sfz_shuiniguan_1', 'sfz_suliaop',
    'sfz_lansezhuozi', 'sfz_hongsedengzi', 'sfz_yingerdengzi', 'sfz_wqx_11',
]
BIG_PROPS = [
    ('broken_table_1', 'north'), ('broken_chair_1', 'east'), ('broken_chair_4', 'west'),
    ('fallen_door_1', 'north'), ('deadpmc_2', 'south'), ('deadpmc_7', 'west'),
    ('sfz_dentistchair', 'south'), ('sfz_xuejibed', 'north'), ('sfz_huojia', 'north'),
]


class HatchPlan(Bunker):
    def __init__(self, view):
        super().__init__(view)
        self.rejected = Counter()
        self.placed = Counter()
        self.notes = []

    def put(self, p, block, entity=None):
        x, y, z = p
        a, b, c, d, e, f = BOUNDS
        assert a <= x <= b and c <= y <= d and e <= z <= f, ('Outside bounds', p)
        original = self.view.block(p)
        oldbe = self.view.entities.get(p)
        name = get(original, 'Name')
        framed_natural = (name == 'framedblocks:framed_collapsible_block' and oldbe
                          and get(get(get(oldbe, 'camo', {}), 'state', {}), 'Name') in CAMO_NATURAL)
        assert name in AIR or name in NATURAL or name in SOLID_REMOVABLE or framed_natural, (
            'Protected original block', p, name)
        sign_like = name in ('minecraft:oak_wall_sign', 'minecraft:oak_sign', 'minecraft:sign')
        assert not oldbe or framed_natural or sign_like, ('Protected block entity', p, name)
        assert 'wood' not in name and '_log' not in name and 'leaves' not in name, (
            'Tree material protected', p, name)
        if original == block and oldbe == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        self.bes.pop(p, None)
        if entity:
            self.bes[p] = copy.deepcopy(entity)

    # ---------- surface staging -------------------------------------------------
    def soft_block(self, x, y, z, name):
        """Place only on harmless original terrain, never on a tree or BE."""
        p = (x, y, z)
        original = get(self.view.block(p), 'Name')
        if 'wood' in original or 'leaves' in original or 'log' in original:
            return
        self.block(x, y, z, name)

    def clear_air(self, x0, x1, y0, y1, z0, z1):
        for p in self._cells(x0, x1, y0, y1, z0, z1):
            if get(self.current(p), 'Name') not in AIR:
                self.put(p, state('air'))

    def _cells(self, x0, x1, y0, y1, z0, z1):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    yield (x, y, z)

    def floor_slab(self, x0, x1, z0, z1, y=FLOOR_Y):
        self.box(x0, x1, y, y, z0, z1, MAT_PAD)

    def pad(self):
        x0, x1, z0, z1 = PAD
        # Remove the old portal, its dirt berm and every framed grass block
        # above the rebuilt throat; only sky may remain above the pad.
        self.clear_air(x0, x1, TOP, 90, z0, z1)
        self.clear_air(x0, x1, TOP, 90, 2794, z0 - 1)
        # The stair head is a hole down to the treads.
        for z in range(HOLE_Z0, HOLE_Z1 + 1):
            self.clear_air(HX0, HX1, self.tread(z), 90, z, z)
        # Concrete apron and its side strips.
        self.box(x0, x1, 79, 79, 2811, 2820, MAT_PAD)
        self.box(x0, HX0 - 1, 79, 79, 2803, 2810, MAT_PAD)
        self.box(HX1 + 1, x1, 79, 79, 2803, 2810, MAT_PAD)
        self.box(x0, x1, 79, 79, 2801, 2803, MAT_PAD)
        # Walking edge: painted warning line right at the hatch lip.
        for x in range(HX0, HX1 + 1):
            self.block(x, 79, 2811, 'yellow_concrete')
            self.block(x, 79, 2803, 'red_concrete')
        # Joints and drainage strip on the apron.
        for z in (2814, 2817):
            for x in range(x0, x1 + 1):
                if get(self.current((x, 79, z)), 'Name') == MAT_PAD_NAME:
                    self.block(x, 79, z, MAT_CONCRETE)
        # Grass and gravel blend toward the untouched ground.
        for x in range(x0, x1 + 1):
            self.block(x, 79, 2821, 'coarse_dirt' if (x + 2821) % 2 else 'gravel')
        for z in range(2804, 2821):
            self.block(x0, 79, z, 'coarse_dirt' if (z + x0) % 2 else 'gravel')
            self.block(x1, 79, z, 'coarse_dirt' if (z + x1) % 2 else 'gravel')
        # A short grass shoulder north of the hatches so the cut does not float.
        for x in range(x0, x1 + 1):
            self.block(x, 79, 2800, 'grass_block')

    def tread(self, z):
        """Walking surface (top) of the stair cell at z; pad level at the top."""
        return TOP - (2810 - z)

    def hall(self):
        # Floor and both side walls; the corridor continues at the same width.
        self.floor_slab(HX0, HX1, HZ0, HZ1)
        self.clear_air(HX0, HX1, FLOOR_Y + 1, 68, 2794, 2795)
        for z in range(HZ0, HZ1 + 1):
            for x in (-5541, -5535):
                for y in range(FLOOR_Y, 79):
                    self.block(x, y, z, MAT_WALL if y % 4 else MAT_CONCRETE)
        # Corridor opening at z=2793: 5 wide, 4 tall, no head bump.
        for x in range(HX0, HX1 + 1):
            for y in range(65, 69):
                self.put((x, y, 2793), state('air'))
        # Ceiling at the vestibule follows the room ceiling; the rest steps up
        # with the flight so there is never less than four blocks of clearance.
        for z in (2794, 2795):
            self.box(HX0, HX1, 69, 69, z, z, MAT_WALL)
            self.box(HX0, HX1, 70, 79, z, z, MAT_CONCRETE)
        for z in range(STAIR_BASE, HOLE_Z0):
            soffit = z - 2726  # tread_top + 4
            self.box(HX0, HX1, soffit, soffit, z, z, MAT_WALL)
            self.box(HX0, HX1, soffit + 1, 79, z, z, MAT_CONCRETE)
        # Concrete pilasters give the tall throat a legible rhythm.
        for z in (2795, 2799, 2803, 2807, 2810):
            for x in (-5541, -5535):
                self.box(x, x, 65, 79, z, z, MAT_TRIM)
        # Embedded wall lights in the throat.
        for z in (2797, 2801, 2805, 2809):
            for x in (-5541, -5535):
                self.block(x, 74, z, 'sea_lantern')

    def stairs(self):
        for z in range(STAIR_BASE, HOLE_Z1 + 1):
            y = z - 2731
            for x in range(HX0, HX1 + 1):
                for fill in range(FLOOR_Y + 1, y):
                    self.block(x, fill, z, MAT_WALL)
                self.block(x, y, z, 'stone_brick_stairs', facing='south',
                           half='bottom', shape='straight', waterlogged='false')
            self.block(-5541, y, z, MAT_WALL)
            self.block(-5535, y, z, MAT_WALL)

    def hatch(self):
        # Curb: red/white painted steel blocks on both cheeks of the throat.
        for z in range(HOLE_Z0, HOLE_Z1 + 1):
            for x in (-5542, -5534):
                self.block(x, 80, z, 'red_concrete' if (z - HOLE_Z0) % 2 else 'white_concrete')
        # Hinge beam across the north rim, then the cover itself, standing open.
        for x in range(HX0, HX1 + 1):
            self.block(x, 80, HINGE_Z, 'iron_block')
            self.block(x, 81, HINGE_Z, 'air')
        x0, x1 = LID_Z[0], LID_Z[1]
        for x in range(HX0, HX1 + 1):
            for y in range(*LID_Y):
                edge = x in (HX0, HX1) or y in (LID_Y[0], LID_Y[-1])
                rib = y in (83, 85)
                if edge or rib:
                    self.block(x, y, x1, 'iron_block')
                else:
                    self.block(x, y, x1, 'red_concrete')
                self.block(x, y, x0, 'iron_block' if rib or y == LID_Y[0] else 'red_terracotta')
        # Hazard band along the bottom of the cover face.
        for i, x in enumerate(range(HX0, HX1 + 1)):
            self.block(x, 82, x1, 'yellow_concrete' if i % 2 == 0 else 'black_concrete')
        # Stencilled unit number on the cover, readable from the apron.
        for x in (-5538, -5537):
            self.block(x, 84, x1, 'white_concrete')
        self.block(-5538, 85, x1, 'white_concrete')
        self.block(-5537, 83, x1, 'white_concrete')
        # Hydraulic posts holding the cover; hoses run down to the curb.
        for x in (-5542, -5534):
            self.block(x, 80, 2807, MAT_TRIM)
            for y in (81, 82, 83):
                self.block(x, y, 2807, 'iron_bars', north='false', south='false',
                           east='false', west='false', waterlogged='false')
            self.block(x, 84, 2807, 'red_concrete')
            self.block(x, 80, 2805, 'iron_block')
            self.block(x, 80, 2809, 'iron_block')
        # Four warning lamps on concrete corner posts.
        for x in (-5542, -5534):
            for z in (2802, 2812):
                self.block(x, 80, z, MAT_TRIM)
                self.block(x, 81, z, MAT_TRIM)
                self.block(x, 82, z, 'redstone_torch')
        # Two floodlights aimed into the throat from the apron side.
        for x in (-5543, -5533):
            for y in (81, 82, 83):
                self.block(x, y, 2813, 'iron_bars', north='false', south='false',
                           east='false', west='false', waterlogged='false')
            self.block(x, 84, 2813, 'sea_lantern')
            self.block(x, 80, 2813, MAT_TRIM)

    def exterior(self):
        x0, x1, z0, z1 = PAD
        # Soil shoulder where the cut meets untouched ground (never over a tree).
        for x in range(x0 - 1, x1 + 2):
            self.soft_block(x, 79, 2822, 'grass_block')
        for z in range(2801, 2821):
            self.soft_block(x0 - 1, 79, z, 'grass_block')
            self.soft_block(x1 + 1, 79, z, 'grass_block')
        # Tyre tracks worn into the apron toward the hatch.
        for x in (-5541, -5533):
            for z in range(2818, 2811, -1):
                if get(self.current((x, 79, z)), 'Name') in (MAT_PAD_NAME, MAT_CONCRETE_NAME):
                    self.block(x, 79, z, 'gray_concrete')
        # Sandbag cladding at the apron corner and a wire spool by the lip.
        for z in (2818, 2819):
            self.try_decor('sfz_cshaibao', (-5542, 80, z), 'east', role='Sandbag cover',
                           group='apron checkpoint')
        self.try_decor('sfz_mutouxiangzi', (-5542, 80, 2815), 'east', role='Unloaded crate', group='apron stores')
        self.try_decor('sfz_lvsewuqixiang', (-5541, 80, 2814), 'north', role='Weapons crate', group='apron stores')
        self.try_decor('sfz_csdanyaoxiang', (-5540, 80, 2818), 'north', role='Ammunition box', group='apron stores')
        self.try_decor('sfz_youtong', (-5532, 80, 2816), 'west', role='Fuel drum', group='apron stores')
        self.try_decor('sfz_luntai', (-5532, 80, 2819), 'north', role='Spare wheel', group='apron stores')
        self.try_decor('sfz_lajitong', (-5541, 80, 2811), 'east', role='Overfilled bin', group='apron litter')
        self.try_decor('sfz_dishangsanluodemuban', (-5532, 80, 2813), 'west', role='Split board', group='apron litter')
        self.try_decor('sfz_sanluoyaopin', (-5541, 80, 2819), 'east', role='Spilled pills', group='apron litter')

    def vestibule(self):
        # Stair foot checkpoint: crates and a stencil, deliberately walkable.
        self.try_decor('sfz_csdanyaoxiang', (-5540, 65, 2794), 'east', role='Ammo issued at the post',
                       group='stair-foot checkpoint')
        self.try_decor('sfz_mutouxiangzi', (-5536, 65, 2795), 'west', role='Stores dumped at the post',
                       group='stair-foot checkpoint')
        self.try_decor('sfz_dishangxueye_2', (-5536, 65, 2794), 'north', role='Old drag mark',
                       group='stair-foot checkpoint')
        self.try_decor('sfz_lajitong', (-5540, 65, 2795), 'east', role='Bin by the stairs',
                       group='stair-foot checkpoint')
        self.sign((-5540, 66, 2789), 'east', ['Б-12', 'ПОСТ'])

    def interior(self):
        rng = random.Random(12121938)
        placed = 0
        cells = list(self.floor_candidates())
        rng.shuffle(cells)
        seen = set()
        # Curated large pieces first, set into room corners off the spine.
        room_cells = list(self.corner_candidates())
        rng.shuffle(room_cells)
        for name, facing in BIG_PROPS:
            for pos in room_cells:
                if pos in seen or self._too_far(pos, seen, 2):
                    continue
                if self.try_decor(name, (pos[0], 65, pos[2]), facing,
                                  role='Abandoned equipment', group='dereliction'):
                    seen.add(pos)
                    break
        for pos in cells:
            if placed >= 64 or pos in seen or self._too_far(pos, seen, 1):
                continue
            name = LITTER[(pos[0] * 31 + pos[2] * 17) % len(LITTER)]
            facing = ('north', 'east', 'south', 'west')[(pos[0] + pos[2]) % 4]
            if self.try_decor(name, (pos[0], 65, pos[2]), facing,
                              role='Floor debris', group='bunker litter'):
                seen.add(pos)
                placed += 1
        # Blood trails from the stair foot into the spine.
        for i, z in enumerate((2795, 2794)):
            if self.try_decor('sfz_dishangxueye', (-5537 + i, 65, 2794), 'north',
                              role='Blood trail', group='aftermath'):
                pass
        self.notes.append(f'litter={placed}')

    def _too_far(self, pos, seen, min_distance):
        if not seen:
            return False
        return any(max(abs(pos[0] - q[0]), abs(pos[2] - q[2])) < min_distance for q in seen)

    def corner_candidates(self):
        for pos in self.floor_candidates():
            x, z = pos[0], pos[2]
            if HX0 <= x <= HX1:
                continue
            walls = [get(self.current((x + dx, 65, z + dz)), 'Name') in SOLID_REMOVABLE
                     for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))]
            if (walls[0] or walls[1]) and (walls[2] or walls[3]):
                yield pos

    def floor_candidates(self):
        x0, x1, z0, z1 = -5554, -5522, 2764, 2795
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if get(self.current((x, FLOOR_Y, z)), 'Name') != MAT_PAD_NAME:
                    continue
                if any(get(self.current((x, y, z)), 'Name') not in AIR for y in (65, 66, 67)):
                    continue
                wall = False
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    if get(self.current((x + dx, 65, z + dz)), 'Name') in SOLID_REMOVABLE:
                        wall = True
                if wall:
                    yield (x, 65, z)

    def try_decor(self, name, pos, facing, *, role, group, **kwargs):
        try:
            self.decor(name, pos, facing, role=role, group=group, **kwargs)
            self.placed[name] += 1
            return True
        except Exception as exc:  # noqa: BLE001 - model/shape mismatch is expected
            self.rejected[name] += 1
            return False

    def final_checks(self):
        tree = {'minecraft:spruce_wood', 'minecraft:spruce_leaves'}
        # No wooden door, hatch, plank or sign may stand at the entrance; trees stay.
        for x in range(-5546, -5529):
            for z in range(2802, 2823):
                for y in range(78, 90):
                    n = get(self.current((x, y, z)), 'Name')
                    if n in tree:
                        continue
                    assert 'door' not in n and 'planks' not in n and 'sign' not in n, (
                        'Wood/sign in the entrance', (x, y, z), n)
        # Head clearance through the mouth (side cells may hold stanchions).
        for x in range(-5539, -5536):
            for y in (65, 66, 67, 68):
                assert get(self.current((x, y, 2793)), 'Name') in AIR, ('Blocked corridor mouth', x, y)
                assert get(self.current((x, y, 2794)), 'Name') in AIR, ('Blocked vestibule', x, y)
        # The hatch is genuinely open: no cover cells over the throat.
        for z in range(HOLE_Z0, HOLE_Z1 + 1):
            for x in range(HX0, HX1 + 1):
                for y in range(self.tread(z), 80):
                    assert get(self.current((x, y, z)), 'Name') in AIR, ('Hatch not open', (x, y, z))
        # The cover stands on its hinge, seven blocks of painted steel.
        plate = {'minecraft:iron_block', 'minecraft:red_concrete', 'minecraft:yellow_concrete',
                 'minecraft:black_concrete', 'minecraft:white_concrete'}
        for x in range(HX0, HX1 + 1):
            for y in range(*LID_Y):
                assert get(self.current((x, y, LID_Z[1])), 'Name') in plate, ('Missing cover', x, y)
        # Every stair tread is a real walkable stair with a solid mass below.
        for z in range(STAIR_BASE, HOLE_Z1 + 1):
            y = z - 2731
            for x in range(HX0, HX1 + 1):
                assert get(self.current((x, y, z)), 'Name') == 'minecraft:stone_brick_stairs'
                assert get(self.current((x, y - 1, z)), 'Name') != 'minecraft:air'
        # Nothing wooden left anywhere in the throat walls.
        for x in list(range(-5542, -5533)):
            for z in range(2793, 2812):
                for y in range(64, 80):
                    n = get(self.current((x, y, z)), 'Name')
                    assert not n.startswith('minecraft:spruce_') or n in {
                        'minecraft:spruce_trapdoor'}, ('Wooden block in throat', (x, y, z), n)
        for name, count in self.rejected.items():
            if count:
                print('  skipped', name, count)


def build_plan(view):
    plan = HatchPlan(view)
    plan.pad()
    plan.hall()
    plan.stairs()
    plan.hatch()
    plan.exterior()
    plan.vestibule()
    plan.interior()
    plan.final_checks()
    plan.layout = dict(location=dict(entrance=[-5538, 80, 2811], hatch='red steel, open',
                                    pad=PAD, throat=[HX0, 65, HZ0, HX1, 80, HZ1]),
                       furniture=plan.cards, routes=plan.routes, notes=plan.notes)
    return plan


def run(apply=False):
    import msvcrt
    with (WORLD / 'session.lock').open('r+b') as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            before = world_hashes(WORLD)
            plan = build_plan(WorldView(WORLD))
            print('cells', len(plan.edits), 'block entities', len(plan.bes),
                  'furniture', len(plan.cards), 'notes', plan.notes)
            for key in plan.view.roots:
                raw = read_chunk_from_region(plan.view.regions[Path(plan.view.originals[key][0])], *key)[0]
                assert write_nbt(*read_nbt(raw)) == raw, ('NBT byte round-trip', key)
            # Stage on the same volume as the world so the final swap is atomic.
            with tempfile.TemporaryDirectory(prefix='b12-hatch-stage-') as folder:
                stage = Path(folder)
                paths, chunks = stage_plan(plan, stage)
                final_sha = {raw: digest(stage / Path(raw).name) for raw in paths}
                summary = dict(world=str(WORLD), entrance=[-5538, 80, 2811], pad=PAD,
                               throat=[HX0, 65, HZ0, HX1, 80, HZ1], hole=[HOLE_Z0, HOLE_Z1],
                               lid=[LID_Y[0], LID_Y[1]], cells=len(plan.edits),
                               block_entities=len(plan.bes), block_chunks=len(chunks),
                               furniture=len(plan.cards), liter_notes=plan.notes,
                               regions=sorted(paths), applied=False, game_tested=False)
                assert world_hashes(WORLD) == before, 'World changed during staging'
                if not apply:
                    print('HATCH_DRY_RUN_VERIFIED', json.dumps(summary, ensure_ascii=False))
                    return summary
                backup = BACKUPS / ('b12-hatch-' + datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ'))
                backup.mkdir()
                original_sha = {}
                for raw in paths:
                    path = Path(raw)
                    original_sha[raw] = digest(path)
                    assert path.read_bytes() == plan.view.regions[path]
                    target = backup / 'region' / path.name
                    target.parent.mkdir(exist_ok=True)
                    shutil.copy2(path, target)
                    assert digest(target) == original_sha[raw]
                journal = [dict(pos=p, before=plan.view.block(p), after=b,
                                before_entity=plan.view.entities.get(p), after_entity=plan.bes.get(p))
                           for p, b in sorted(plan.edits.items())]
                (backup / 'block-journal.json.gz').write_bytes(gzip.compress(json.dumps(journal).encode()))
                (backup / 'layout.json').write_text(json.dumps(plan.layout, indent=2, ensure_ascii=False),
                                                    encoding='utf-8')
                summary.update(backup=str(backup), original_sha256=original_sha,
                               final_sha256=final_sha, world_files_before=before)
                report = backup / 'report.json'
                report.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding='utf-8')
                replaced = []
                try:
                    assert world_hashes(WORLD) == before, 'World changed before replacement'
                    for raw in sorted(paths):
                        assert digest(Path(raw)) == original_sha[raw]
                        os.replace(stage / Path(raw).name, raw)
                        replaced.append(raw)
                    live = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert live.block(p) == b and live.entities.get(p) == plan.bes.get(p), p
                    after = world_hashes(WORLD)
                    changed = {str(Path(raw).relative_to(WORLD)) for raw in paths}
                    assert before.keys() == after.keys()
                    assert all(before[k] == v for k, v in after.items() if k not in changed)
                    assert all(digest(Path(raw)) == sha for raw, sha in final_sha.items())
                    summary.update(applied=True, unchanged_world_files_verified=len(after) - len(changed))
                    report.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding='utf-8')
                except BaseException:
                    for raw in replaced:
                        path = Path(raw)
                        fd, tmp = tempfile.mkstemp(prefix='.b12-hatch-rollback-', dir=path.parent)
                        os.close(fd)
                        try:
                            shutil.copy2(backup / 'region' / path.name, tmp)
                            os.replace(tmp, path)
                        finally:
                            if Path(tmp).exists():
                                Path(tmp).unlink()
                        assert digest(path) == original_sha[raw]
                    raise
                print('HATCH_APPLIED_AND_VERIFIED',
                      json.dumps({k: v for k, v in summary.items() if k != 'world_files_before'},
                                 ensure_ascii=False))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    parser.add_argument('--world', help='world folder name under saves (default: projecty-world)')
    args = parser.parse_args()
    if args.world:
        WORLD = INSTANCE / 'saves' / args.world
    run(args.apply)
