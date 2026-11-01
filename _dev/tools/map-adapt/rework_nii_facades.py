"""Rework NII wing elevations and two blue roof installations, offline.

Dry-run by default. All existing interiors, ground routes and template remain.
"""
from __future__ import annotations

import argparse
from collections import Counter

from add_bunker_loot import run
from dress_agroprom import state
from rework_military_bunker import Bunker

PREFIX = 'projecty-nii-facades-20261028-'
AIR = state('air')
BLUE = state('light_blue_wool')
ROOF = state('stone_brick_slab', type='bottom', waterlogged='false')
BASE = state('stone_brick_slab', type='double', waterlogged='false')
CAP = state('smooth_stone_slab', type='bottom', waterlogged='false')


class Facades(Bunker):
    def __init__(self, view):
        super().__init__(view)
        self.features = Counter()

    def put_exact(self, p, expected, new):
        x,y,z = p
        assert -5143 <= x <= -5049 and 72 <= y <= 87 and 2345 <= z <= 2407, p
        assert p not in self.edits, ('overlapping edits',p)
        old = self.view.block(p)
        assert old == expected and p not in self.view.entities, ('changed source cell',p,old,expected)
        if old != new:
            self.edits[p] = new

    def install(self, label, x0, x1, z0, z1, roof, original_blue, design):
        # Exact masks from the measured structure; every other cell must remain
        # a bottom roof slab at roof level and plain air above it.
        for y in range(roof, roof+5):
            for z in range(z0,z1+1):
                for x in range(x0,x1+1):
                    p=(x,y,z)
                    expected = BLUE if p in original_blue else (ROOF if y == roof else AIR)
                    desired = design.get(p, BASE if y == roof else AIR)
                    self.put_exact(p,expected,desired)
        # Extending two local exhausts upwards is permitted only in exact air.
        for p,desired in design.items():
            if p[1] >= roof+5:
                self.put_exact(p,AIR,desired)
        for x in range(x0,x1+1):
            for z in range(z0,z1+1):
                # Each new full-size platform contacts neighbouring roof slabs;
                # the office additionally retains its solid ceiling below.
                if label == 'office roof bank':
                    assert self.view.block((x,roof-1,z)) == state('quartz_block')
        self.features[label] += 1

    def build_office_plant(self):
        x0,x1,z0,z1,r = -5066,-5060,2374,2377,82
        blue=set()
        for z in (2374,2377):
            blue.update((x,y,z) for x in (-5065,-5063,-5061) for y in (82,83))
        blue.update((x,82,2375) for x in (-5066,-5064,-5062,-5061,-5060))
        blue.update((x,82,2376) for x in range(x0,x1+1))
        for y in (83,84):
            blue.update((x,y,z) for x in range(x0,x1+1) for z in (2375,2376))
        d={}
        for x in range(x0,x1+1):
            for z in (2374,2377):
                d[x,83,z] = state('polished_andesite_stairs',facing='north' if z==2374 else 'south',half='bottom',shape='straight',waterlogged='false')
            for z in (2375,2376):
                d[x,83,z] = state('polished_andesite')
                d[x,84,z] = state('iron_block')
                d[x,85,z] = CAP
        # Front grilles alternate with rigid columns, connected to their frame.
        for x in (-5065,-5063,-5061):
            d[x,84,2375]=state('iron_bars',north='false',south='true',east='true',west='true',waterlogged='false')
        for x in (-5065,-5061):
            d[x,85,2376]=state('iron_block')
            d[x,86,2376]=state('iron_block')
            d[x,87,2376]=CAP
        self.install('office roof bank',x0,x1,z0,z1,r,blue,d)

    def build_west_plant(self):
        x0,x1,z0,z1,r = -5143,-5140,2359,2365,80
        perimeter = ([(x,r,z) for z in range(z0,z1+1) for x in (x0-1,x1+1)]
                     + [(x,r,z) for x in range(x0,x1+1) for z in (z0-1,z1+1)])
        assert all(self.view.block(p) == ROOF and p not in self.view.entities for p in perimeter), 'west roof perimeter'
        blue=set()
        for z in range(z0,z1+1):
            blue.update((x,y,z) for x in (-5142,-5141) for y in (80,81,82))
            if z in (2360,2362,2364):
                blue.update((x,81,z) for x in (-5143,-5140))
                blue.add((-5143,80,z))
                blue.add((-5140,80,z))
            if z==2364:
                blue.update((x,80,z) for x in (-5143,-5140))
        # Original base has a gap in the inner row at z=2360 and z=2362.
        blue.remove((-5141,80,2360)); blue.remove((-5141,80,2362))
        d={}
        for z in range(z0,z1+1):
            for x in (x0,x1):
                d[x,81,z]=state('polished_andesite_stairs',facing='west' if x==x0 else 'east',half='bottom',shape='straight',waterlogged='false')
            for x in (-5142,-5141):
                d[x,81,z]=state('polished_andesite')
                d[x,82,z]=state('iron_block')
                d[x,83,z]=CAP
        # Twin elevated extraction stacks rise out of the shared duct.
        for z in (2360,2364):
            for x in (-5142,-5141):
                d[x,83,z]=state('iron_block')
                d[x,84,z]=CAP
        self.install('west twin exhaust',x0,x1,z0,z1,r,blue,d)

    def windows(self,z):
        xs=(-5078,-5073,-5066,-5061,-5056,-5051)
        for x0 in xs:
            for x in range(x0,x0+3):
                assert self.view.block((x,71,z)) == state('chiseled_quartz_block')
                assert self.view.block((x,74,z)) == state('chiseled_quartz_block')
                for y in (72,73):
                    q=(x,y,z+(1 if z==2347 else -1))
                    assert self.view.block(q)==AIR and q not in self.view.entities, ('interior behind window',q)
                    self.put_exact((x,y,z),state('chiseled_quartz_block'),state('light_gray_stained_glass'))
        self.features['north windows' if z==2347 else 'south windows'] += len(xs)

    def north_cornice(self):
        # Keep the existing vertical utilities and their immediate clearance.
        for first,last in ((-5078,-5070),(-5064,-5049)):
            for x in range(first,last+1):
                assert self.view.block((x,74,2347))==state('chiseled_quartz_block')
                if (x-first)%3==0:
                    self.put_exact((x,74,2346),AIR,state('polished_andesite'))
                self.put_exact((x,75,2346),AIR,CAP)
                self.put_exact((x,75,2345),AIR,CAP)
        self.features['north facade cornices'] += 2

    def build(self):
        self.build_office_plant()
        self.build_west_plant()
        self.windows(2347)
        self.windows(2407)
        self.north_cornice()
        return self


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apply',action='store_true')
    run(parser.parse_args().apply,plan_factory=Facades,backup_prefix=PREFIX,
        validation='Exact original roof masks and quartz/air checks; interior cells and solid window surrounds checked; staged NBT and unchanged metadata/cells/BE/chunks checked; appearance and routes not game-tested')
