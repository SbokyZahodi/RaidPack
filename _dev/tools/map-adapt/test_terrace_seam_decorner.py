import unittest

import terrace_seam_decorner as m
from nbtlib import get

CORNERS = ((0, 0), (1, 0), (1, 1), (0, 1))


def corner(name, facing):
    return {'Name': (8, name),
            'Properties': (10, {'facing': (8, facing), 'type': (8, 'bottom'),
                                'yslope': (8, 'true'), 'waterlogged': (8, 'false')})}


class DecornerTests(unittest.TestCase):
    def test_corner_bits_round_trip(self):
        for i, facing in enumerate(('north', 'east', 'south', 'west')):
            bits = m.bits_of(corner(m.CORNER, facing))
            self.assertEqual(len(frozenset(j for j, v in enumerate(bits) if v)), 1)
            self.assertEqual(sum(bits), 1)

    def test_inner_corner_bits_round_trip(self):
        for facing in ('south', 'west', 'north', 'east'):
            bits = m.bits_of(corner(m.INNER_CORNER, facing))
            self.assertEqual(sum(bits), 3)

    def test_outer_corner_keeps_high_corner_raised(self):
        # Single high corner NW with a west neighbour ramp ({3,0}); both
        # candidates satisfy the demand, so the deterministic first one is
        # used and the high corner stays raised in the new pair.
        bits = m.bits_of(corner(m.CORNER, 'north'))
        pair = m.PAIR_FOR_FACING[m.plain_facing(bits, {(-1, 0): m.PAIR_FOR_FACING['west']})]
        self.assertEqual(len(frozenset((0,)) & pair), 1)
        self.assertEqual(m.FACING_FOR_PAIR[frozenset((0, 1))], 'north')
        self.assertEqual(pair, m.candidates_for(bits)[0])

    def test_inner_corner_matches_demands(self):
        bits = m.bits_of(corner(m.INNER_CORNER, 'south'))  # low NW
        facing = m.plain_facing(bits, {(0, -1): m.PAIR_FOR_FACING['north']})
        self.assertEqual(facing, 'east')

    def test_no_neighbours_still_returns_facing(self):
        for bits in ((1, 0, 0, 0), (0, 1, 1, 1)):
            self.assertIn(m.plain_facing(bits, {}), ('north', 'east', 'south', 'west'))

    def test_ramp_state_shape(self):
        state = m.ramp_state('east')
        self.assertEqual(get(state, 'Name'), m.RAMP)
        properties = get(state, 'Properties')
        self.assertEqual(get(properties, 'facing'), 'east')
        self.assertEqual(get(properties, 'type'), 'bottom')
        self.assertEqual(get(properties, 'yslope'), 'true')
        self.assertEqual(get(properties, 'waterlogged'), 'false')

    def test_candidates_cover_high_corner_and_low_corner(self):
        self.assertEqual(m.candidates_for((1, 0, 0, 0)), ({0, 1}, {0, 3}))
        self.assertEqual(m.candidates_for((0, 1, 1, 1)), ({1, 2}, {2, 3}))


if __name__ == '__main__':
    unittest.main()
