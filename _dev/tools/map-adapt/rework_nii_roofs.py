"""Add roof plant to the surveyed NII buildings in projecty-world, offline.

Dry-run by default. No interior, entry, zone, entity or template changes.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque

from add_bunker_loot import run
from dress_agroprom import state
from nbtlib import get
from rework_military_bunker import Bunker

PREFIX = 'projecty-nii-roof-plant-20261028-'
SLAB = lambda kind: state('stone_brick_slab', type=kind, waterlogged='false')
CAP = state('smooth_stone_slab', type='bottom', waterlogged='false')


class RoofPlant(Bunker):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()
        self.assemblies = []

    def put(self, p, block, entity=None):
        x, y, z = p
        assert -5146 <= x <= -5048 and 74 <= y <= 87 and 2348 <= z <= 2409, p
        assert p not in self.edits, ('duplicate planned cell', p)
        original = self.view.block(p)
        assert original == state('air') and p not in self.view.entities, ('occupied', p, original)
        assert entity is None
        self.edits[p] = block

    def support(self, x, y, z):
        p = (x, y, z)
        original = self.view.block(p)
        assert p not in self.view.entities, ('existing roof entity', p)
        assert original in (SLAB('bottom'), SLAB('top'), SLAB('double')), ('unexpected roof', p, original)
        # Fill the upper half of a bottom roof slab so the plant rests on it;
        # the existing lower face and the interior ceiling are retained.
        if original == SLAB('bottom'):
            self.edits[p] = SLAB('double')

    def block(self, x, y, z, name, **properties):
        if (x, y, z) in self.edits:
            raise AssertionError(('overlapping plant', x, y, z))
        self.put((x, y, z), state(name, **properties))

    def chamber(self, label, x0, z0, roof, length, width, duct_length, stack=False):
        """A raised equipment body, louvred end, projecting cap and low duct."""
        for x in range(x0, x0 + length):
            for z in range(z0, z0 + width):
                self.support(x, roof, z)
                self.block(x, roof+1, z, 'polished_andesite')
                # Frame and dark louvres give the intake a readable opening.
                material = 'iron_bars' if x == x0 and 0 < z-z0 < width-1 else 'iron_block'
                if material == 'iron_bars':
                    self.block(x, roof+2, z, material, north='true', south='true', east='true', west='false', waterlogged='false')
                else:
                    self.block(x, roof+2, z, material)
                if stack and x == x0+length-1 and z == z0+width//2:
                    self.block(x, roof+3, z, 'iron_block')
                elif x in (x0, x0+length-1):
                    self.block(x, roof+3, z, 'polished_andesite_stairs',
                               facing='west' if x == x0 else 'east', half='bottom',
                               shape='straight', waterlogged='false')
                else:
                    self.put((x, roof+3, z), CAP)
        # The horizontal run meets the middle of the body and sits on the roof.
        mid = z0 + width//2
        for x in range(x0+length, x0+length+duct_length):
            self.support(x, roof, mid)
            self.block(x, roof+1, mid, 'iron_block')
            self.put((x, roof+2, mid), CAP)
        if stack:
            x, z = x0+length-1, z0+width//2
            self.block(x, roof+4, z, 'iron_block')
            self.put((x, roof+5, z), CAP)
        self.features[label] += 1
        self.assemblies.append(dict(label=label, bounds=[x0,roof,z0,x0+length+duct_length-1,roof+(5 if stack else 3),z0+width-1]))

    def canopy(self, label, x0, x1, wall_z, wall_y, anchor):
        # Southern elevation: shallow projecting cornice on regularly spaced
        # brackets attached to the original, solid quartz facade.
        for x in range(x0, x1+1):
            wall = (x, wall_y, wall_z)
            assert self.view.block(wall) == state(anchor) and wall not in self.view.entities, ('facade anchor',wall)
            if (x-x0) % 3 == 0:
                self.block(x, wall_y, wall_z+1, 'polished_andesite')
            self.put((x,wall_y+1,wall_z+1), CAP)
            self.put((x,wall_y+1,wall_z+2), CAP)
        self.features[label] += 1

    def build(self):
        # Distinct sizes follow the available roofs and avoid the existing light-blue
        # rooftop structures, roof damage and cross-building service pipework.
        self.chamber('west supply plant', -5146, 2353, 80, 4, 4, 4, True)
        self.chamber('laboratory extraction plant', -5117, 2351, 80, 4, 4, 5, True)
        self.chamber('office ventilation plant', -5071, 2370, 82, 3, 3, 3, False)
        self.chamber('north wing intake', -5078, 2350, 75, 3, 3, 3, False)
        self.chamber('north wing exhaust', -5055, 2352, 75, 3, 3, 3, True)
        self.chamber('south wing intake', -5078, 2397, 75, 3, 3, 3, True)
        self.chamber('south wing exhaust', -5052, 2395, 75, 3, 3, 1, False)
        self.canopy('west facade cornice', -5146, -5136, 2372, 79, 'quartz_block')
        self.canopy('laboratory facade cornice', -5117, -5106, 2362, 80, 'quartz_block')
        self.canopy('south wing facade cornice', -5078, -5050, 2407, 74, 'chiseled_quartz_block')
        # Each newly placed block must join its assembly. Its bottom full blocks
        # are seated on the verified roof; caps lie on the full body or duct.
        for box in self.assemblies:
            x0,y0,z0,x1,y1,z1 = box['bounds']
            cells = {p for p in self.edits if x0 <= p[0] <= x1 and y0+1 <= p[1] <= y1 and z0 <= p[2] <= z1}
            starts = {p for p in cells if p[1] == y0+1}
            seen, queue = set(starts), deque(starts)
            while queue:
                x,y,z = queue.popleft()
                for q in ((x+1,y,z),(x-1,y,z),(x,y+1,z),(x,y-1,z),(x,y,z+1),(x,y,z-1)):
                    if q in cells and q not in seen:
                        seen.add(q); queue.append(q)
            assert seen == cells, ('disconnected plant cells', box['label'], cells-seen)
        return self


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply', action='store_true')
    run(parser.parse_args().apply, plan_factory=RoofPlant, backup_prefix=PREFIX,
        validation='Exact air and roof slab checks; plant connectivity and facade anchor checks; exact NBT; unchanged metadata/cells/BE/chunks; routes and appearance not game-tested')
