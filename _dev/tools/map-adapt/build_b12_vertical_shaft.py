"""Replace B-12's stair entrance with a LOST-style octagonal vertical hatch.

Dry-run by default; --apply uses the locked/staged/exact-journal MCA writer.
The previously dressed interior and its loot remain; four apron props move
to the existing supply room. No game, template or zone changes.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import itertools
import json
from pathlib import Path

from dress_agroprom import AIR, WorldView, state
from rework_military_bunker import Bunker
from refine_b12_bunker import Refinement, BACKUPS, WORLD, run
from relocate_forest_bunker import nbt_compound
from nbtlib import get

PREVIOUS = BACKUPS / 'b12-refinement-20261027T093013Z'
MOVE = Path.home() / 'Documents/Project Y Backups/forest-bunker-move-20261019T081256Z'
BOUNDS = (-5542, -5529, 64, 88, 2769, 2818)
SURVEY = 'f51cb2adc7034f72cf2313e450b264f594573a464317fec9efdf18aebc9ac51a'
SHAFT = (-5539, -5537, 2806, 2808)


def journal(path):
    return json.loads(gzip.decompress((path / 'block-journal.json.gz').read_bytes()))


class VerticalShaft(Refinement):
    def __init__(self, view):
        Bunker.__init__(self, view)
        self.layout = json.loads((PREVIOUS / 'layout.json').read_text(encoding='utf-8'))
        self.cards = copy.deepcopy(self.layout['furniture'])
        self.targets = [(r['target'], tuple(r['points'][-1])) for r in self.layout['routes']]
        self.interior_cards = [copy.deepcopy(a) for a in self.cards if a['pos'][1] < 80]
        self.allowed = set()
        self.features = {}
        self.restored = set()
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
        n = get(old, 'Name')
        assert not any(s in n for s in ('leaves', '_wood', '_log')), ('Tree protected', p)
        if p not in self.allowed:
            natural = n in AIR or n in {'minecraft:stone', 'minecraft:dirt', 'minecraft:grass_block', 'minecraft:gravel', 'minecraft:coarse_dirt'}
            natural_frame = n == 'framedblocks:framed_collapsible_block' and be and get(get(get(be, 'camo', {}), 'state', {}), 'Name') in {'minecraft:dirt', 'minecraft:grass_block', 'minecraft:stone'}
            assert natural or natural_frame, ('Uninventoried construction', p, n)
            assert not be or natural_frame, ('Existing BE protected', p)
        if old == block and be == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
        else:
            self.edits[p] = copy.deepcopy(block)
            self.bes.pop(p, None)
            if entity is not None:
                self.bes[p] = copy.deepcopy(entity)

    def restore_terrain(self):
        # First undo only the authored entrance cells from the latest pass.
        # Then restore the natural terrain under the original portal/tube from
        # the relocation journal. No complete region rollback is performed.
        for c in journal(PREVIOUS):
            p = tuple(c['pos'])
            if p[2] < 2793:
                continue
            assert self.view.block(p) == nbt_compound(c['after']), ('Entrance changed after previous pass', p)
            assert self.view.entities.get(p) == nbt_compound(c['after_entity']), ('Entrance BE changed', p)
            self.allowed.add(p)
            self.put(p, nbt_compound(c['before']), nbt_compound(c['before_entity']))
            self.restored.add(p)
        for c in journal(MOVE):
            p = tuple(c['pos'])
            if c['operation'] != 'destination' or not (-5542 <= p[0] <= -5534 and 2793 <= p[2] <= 2818):
                continue
            self.allowed.add(p)
            self.put(p, nbt_compound(c['before']), nbt_compound(c['before_entity']))
            self.restored.add(p)
        self.moved = [a for a in self.cards if a['pos'][1] == 80]
        assert len(self.moved) == 4
        moved_pos = {tuple(a['pos']) for a in self.moved}
        self.cards = [a for a in self.cards if tuple(a['pos']) not in moved_pos]
        self.boxes = [v for v in self.boxes if v[2] not in moved_pos]

    def shaft(self):
        # A narrow, level utility connection replaces the complete stair flight.
        # Side walls and ceiling are below ground; the surrounding hill remains.
        for z in range(2793, 2806):
            self.box(-5539, -5537, 64, 64, z, z, 'smooth_stone')
            self.box(-5539, -5537, 65, 68, z, z, 'air')
            self.box(-5539, -5537, 69, 69, z, z, 'stone_bricks')
            for x in (-5540, -5536):
                self.box(x, x, 64, 69, z, z, 'stone_bricks')
                self.block(x, 66, z, 'gray_terracotta')
        for z in (2795, 2800):
            self.block(-5538, 69, z, 'sea_lantern')
        # Square shaft lining below the octagonal collar. A full wall backs
        # every ladder segment, including the last rung below ground level.
        for x, z in itertools.product(range(-5540, -5535), range(2805, 2810)):
            boundary = x in (-5540, -5536) or z in (2805, 2809)
            self.block(x, 64, z, 'smooth_stone')
            self.box(x, x, 65, 79, z, z, 'stone_bricks' if boundary else 'air')
            if boundary:
                for y in (66, 71, 76):
                    self.block(x, y, z, 'gray_terracotta')
        self.box(-5539, -5537, 65, 68, 2805, 2805, 'air')
        # Grade a small earth collar only, replacing the broad concrete apron.
        for x, z in itertools.product(range(-5541, -5534), range(2803, 2812)):
            self.block(x, 79, z, 'coarse_dirt' if (x + z) % 4 == 0 else 'grass_block')
            self.box(x, x, 80, 84, z, z, 'air')
        # Reopen the whole mouth after grading; the four bevels are deliberate.
        self.box(-5539, -5537, 79, 79, 2806, 2808, 'air')
        for x, z in itertools.product(range(-5540, -5535), range(2805, 2810)):
            if x in (-5540, -5536) or z in (2805, 2809):
                self.block(x, 79, z, 'iron_block')
        # Exact triangular corner prisms. West/East collapse varies with Z;
        # outer silhouette and inner mouth both have four genuine diagonals.
        bevels = [
            ((-5540, 79, 2805), 'west', (0, 0, 16, 16)),
            ((-5536, 79, 2805), 'east', (16, 16, 0, 0)),
            ((-5540, 79, 2809), 'west', (16, 16, 0, 0)),
            ((-5536, 79, 2809), 'east', (0, 0, 16, 16)),
            ((-5539, 79, 2806), 'east', (0, 0, 16, 16)),
            ((-5537, 79, 2806), 'west', (16, 16, 0, 0)),
            ((-5539, 79, 2808), 'east', (16, 16, 0, 0)),
            ((-5537, 79, 2808), 'west', (0, 0, 16, 16)),
        ]
        for p, face, depths in bevels:
            self.panel(p, 'iron_block', face, depths)
        for y in range(65, 80):
            self.block(-5538, y, 2808, 'ladder', facing='north', waterlogged='false')

    def lid(self):
        # The matching 5x5 cover is at the north side of the mouth, hinged open.
        # Its chamfered, deep perimeter protects a thinner, recessed red plate.
        for x, y in itertools.product(range(-5540, -5535), range(80, 85)):
            border = x in (-5540, -5536) or y in (80, 84)
            self.panel((x, y, 2804), 'red_concrete', 'south', (16 if border else 5,) * 4)
        corners = [((-5540, 80, 2804), 'down', (0, 0, 16, 16)),
                   ((-5536, 80, 2804), 'down', (16, 16, 0, 0)),
                   ((-5540, 84, 2804), 'up', (0, 0, 16, 16)),
                   ((-5536, 84, 2804), 'up', (16, 16, 0, 0))]
        for p, face, depths in corners:
            self.frame(p, 'red_concrete', face, depths)
        for x in (-5539, -5537):
            self.block(x, 80, 2805, 'iron_block')
        self.block(-5540, 80, 2805, 'stone_button', facing='west', face='wall', powered='false')
        self.block(-5536, 80, 2805, 'stone_button', facing='east', face='wall', powered='false')
        # Integral ribs reach the full-depth central locking hub. The lever is
        # a physical locking handle, with no redstone or gameplay dependency.
        for x in (-5539, -5538, -5537):
            self.panel((x, 82, 2804), 'red_terracotta', 'south', (8,) * 4)
        self.block(-5538, 82, 2804, 'iron_block')
        self.block(-5538, 82, 2805, 'lever', face='wall', facing='south', powered='false')

    def move_apron_props(self):
        placements = [
            ('sfz_gongjuxiang', (-5532, 65, 2770), 'east', (-5530.5, 65, 2770.5)),
            ('sfz_mutouxiangzi', (-5533, 65, 2774), 'north', (-5531.5, 65, 2774.5)),
            ('sfz_laji_5', (-5532, 65, 2773), 'north', None),
            ('sfz_dishanganluodeshitouzuan', (-5531, 65, 2775), 'north', None),
        ]
        assert {a['id'] for a in self.moved} == {n for n, _, _, _ in placements}
        for name, p, face, use in placements:
            self.decor(name, p, face, role='Relocated hatch service stores beside supply racks',
                       group='issued stores', use=use)
            old = next(a for a in self.moved if a['id'] == name)
            self.cards[-1].update(loot_registered=old['loot_registered'], event=old['event'], moved_from=old['pos'])

    def collision(self, p):
        block = self.current(p)
        if get(block, 'Name') == 'minecraft:ladder':
            x, y, z = p
            return [(x, y, z + .875, x + 1, y + 1, z + 1)]
        return super().collision(p)

    def validate(self, *, expected_survey=SURVEY, expected_prop_count=None):
        # All earlier interior records remain exactly as found. Only the four
        # outdoor props move; existing furniture, clues and loot are untouched.
        for a in self.interior_cards:
            p = tuple(a['pos'])
            assert self.current(p) == self.view.block(p), ('Interior prop changed', p)
        self.targets.append(('vertical ladder foot', (-5537.5, 65, 2807.5)))
        # Reuse the proven FULL-collider route solver without its stair-specific
        # assertions. Its implementation is kept local to this small entrance.
        from collections import deque
        import math
        def clear(q):
            x, z = q[0] / 2, q[1] / 2
            return all(self.name((xx, 64, zz)) == 'minecraft:smooth_stone'
                       for xx in range(math.floor(x - .4 + 1e-5), math.ceil(x + .4 - 1e-5))
                       for zz in range(math.floor(z - .4 + 1e-5), math.ceil(z + .4 - 1e-5))) and self.clear(x, 65, z)
        start = (-11075, 5615)  # x=-5537.5, z=2807.5, feet=65
        assert clear(start)
        seen = {start}
        parent = {}
        todo = deque([start])
        while todo:
            q = todo.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                n = q[0] + dx, q[1] + dz
                if -5554 * 2 < n[0] < -5522 * 2 and 2766 * 2 < n[1] <= 2808 * 2 and n not in seen and clear(n):
                    seen.add(n)
                    parent[n] = q
                    todo.append(n)
        self.routes = []
        for label, p in self.targets:
            q = round(p[0] * 2), round(p[2] * 2)
            assert q in seen, ('Blocked approach', label, p)
            path = [q]
            while path[-1] != start:
                path.append(parent[path[-1]])
            self.routes.append(dict(target=label, prism=[.8, 1.9], points=[(x / 2, 65, z / 2) for x, z in reversed(path)]))
        for y in range(65, 80):
            assert self.current((-5538, y, 2808)) == state('ladder', facing='north', waterlogged='false')
            assert self.name((-5538, y, 2809)) in {'minecraft:stone_bricks', 'minecraft:gray_terracotta', 'minecraft:iron_block'}
        for step in range(61):
            y = 65 + step / 4
            assert self.clear(-5537.5, y, 2808.475), ('Ladder body clearance', y)
        assert self.clear(-5537.5, 80, 2809.5), 'Top ladder exit blocked'
        for z in range(2793, 2809):
            assert self.clear(-5537.5, 65, z + (.475 if z == 2808 else .5)), ('Level connection obstructed', z)
        assert not any('stairs' in self.name((x, y, z)) for x, y, z in itertools.product(range(-5542, -5533), range(64, 85), range(2793, 2816))), 'Old stair flight survived'
        assert len(self.cards) == (len(self.layout['furniture']) if expected_prop_count is None else expected_prop_count), 'Prop count changed'
        self.survey = hashlib.sha256(json.dumps([[p, self.view.block(p), self.view.entities.get(p)] for p in sorted(self.edits)], sort_keys=True).encode()).hexdigest()
        if expected_survey:
            assert self.survey == expected_survey, ('Survey changed/already applied', self.survey)
        self.features.update(vertical_drop=15, ladder_blocks=15, mouth_metres=3, collar_metres=5,
                             lid_metres=[5, 5], relocated_props=4, restored_cells=len(self.restored),
                             verified_interior_approaches=len(self.routes), vertical_clearance_samples=61,
                             preserved_interior_props=len(self.interior_cards))
        self.layout.update(furniture=self.cards, routes=self.routes, previous_layout=str(PREVIOUS),
                           changes=self.features, survey_sha256=self.survey,
                           hatch=dict(kind='vertical', position=[-5538, 80, 2808], mouth=[3, 3], collar=[5, 5],
                                      lid=[5, 5], ladder=[-5538, 65, 2808, -5538, 79, 2808], floor=65),
                           acceptance='pending', game_tested=False)
        return self

    def build(self):
        self.restore_terrain()
        self.shaft()
        self.lid()
        self.move_apron_props()
        return self.validate()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply, plan_factory=VerticalShaft, backup_prefix='b12-vertical-shaft-',
        expected_survey=SURVEY, bounds=BOUNDS, entrance=(-5538, 80, 2808))
