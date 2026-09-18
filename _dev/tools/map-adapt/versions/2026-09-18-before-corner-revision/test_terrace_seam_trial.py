import unittest
import terrace_seam_trial as m
from nbtlib import get


class TerraceSeamTests(unittest.TestCase):
    def test_flat_and_cliff_unchanged(self):
        h={(x,z):70 for x in (-1,0,1) for z in (-1,0,1)}
        self.assertIsNone(m.corner_mask(h))
        h[0,-1]=72
        self.assertIsNone(m.corner_mask(h))

    def test_straight_step_is_binary_not_relaxed(self):
        h={(x,z):71 if z==-1 else 70 for x in (-1,0,1) for z in (-1,0,1)}
        bits=m.corner_mask(h)
        self.assertEqual(bits,(1,1,0,0))
        state=m.choose(bits,'prism')
        self.assertEqual(get(state,'Name'),'framedblocks:framed_slope')
        self.assertEqual(get(get(state,'Properties'),'facing'),'north')

    def test_diagonal_step_selects_requested_outer_corner(self):
        h={(x,z):70 for x in (-1,0,1) for z in (-1,0,1)}
        h[-1,-1]=71
        bits=m.corner_mask(h)
        self.assertEqual(bits,(1,0,0,0))
        for variant in ('prism','threeway'):
            state=m.choose(bits,variant)
            props=get(state,'Properties')
            self.assertEqual(get(state,'Name'),'framedblocks:framed_'+variant+'_corner')
            self.assertEqual(get(props,'top'),'false')
            self.assertEqual(get(props,'yslope'),'true')
            self.assertNotIn('type',props)

    def test_all_outer_rotations(self):
        for i,direction in enumerate(('north','east','south','west')):
            state=m.choose(tuple(int(j==i) for j in range(4)),'prism')
            self.assertEqual(get(get(state,'Properties'),'facing'),direction)

    def test_inner_corner(self):
        state=m.choose((1,1,0,1),'prism')
        self.assertEqual(get(state,'Name'),'framedblocks:framed_inner_corner_slope')
        self.assertEqual(get(get(state,'Properties'),'facing'),'north')

    def test_full_empty_and_saddle_not_forced_into_wrong_shape(self):
        for bits in ((0,0,0,0),(1,1,1,1),(1,0,1,0),(0,1,0,1)):
            self.assertIsNone(m.choose(bits,'prism'))

    def test_missing_terrain_is_not_guessed(self):
        self.assertIsNone(m.corner_mask({(0,0):70}))

    def test_preserve_user_camo_change(self):
        a={'id':(8,'framedblocks:framed_tile'),'camo':(10,{'type':(8,'stone')})}
        b={'id':(8,'framedblocks:framed_tile'),'camo':(10,{'type':(8,'grass')})}
        self.assertFalse(m.known_entity([a],b))


if __name__=='__main__':
    unittest.main()
