import copy
import itertools
import unittest

import terrace_seam_agroprom as m
from nbtlib import get, get_list


class WholeRaidSeamTests(unittest.TestCase):
    def test_only_three_approved_shapes(self):
        names=set()
        for bits in itertools.product((0,1),repeat=4):
            state=m.solid_shape(bits)
            if state:
                names.add(get(state,'Name'))
                self.assertEqual(get(get(state,'Properties'),'type'),'bottom')
                self.assertEqual(get(get(state,'Properties'),'yslope'),'true')
        self.assertEqual(names,{'framedblocks:framed_slope','framedblocks:framed_corner_slope',
                                'framedblocks:framed_inner_corner_slope'})

    def test_solid_corners_keep_rotations(self):
        for i,d in enumerate(('north','east','south','west')):
            state=m.solid_shape(tuple(int(i==j) for j in range(4)))
            self.assertEqual(get(get(state,'Properties'),'facing'),d)
            self.assertEqual(get(state,'Name'),'framedblocks:framed_corner_slope')

    def test_saddles_and_full_cells_are_not_filled(self):
        for bits in ((0,0,0,0),(1,1,1,1),(1,0,1,0),(0,1,0,1)):
            self.assertIsNone(m.solid_shape(bits))

    def test_bulk_editor_preserves_other_blocks(self):
        root={'sections':(9,(10,[{'Y':(1,4),'block_states':(10,{
            'palette':(9,(10,[{'Name':(8,'minecraft:air')}]))})}])),
              'block_entities':(9,(10,[])), 'Heightmaps':(10,{}),'isLightOn':(1,1)}
        editor=m.ChunkEditor(root)
        original=copy.deepcopy(root)
        pos=(-5296,70,2648)
        state=m.solid_shape((1,1,0,0))
        be=m.p.s.old.framed_be(*pos,'minecraft:grass_block')
        editor.put(pos,state,be)
        self.assertEqual(editor.state(pos),state)
        self.assertEqual(get(editor.state((-5295,70,2648)),'Name'),'minecraft:air')
        editor.finish()
        reread=m.ChunkEditor(root)
        self.assertEqual(reread.state(pos),state)
        self.assertEqual(reread.entities[pos],be)
        self.assertNotIn('Heightmaps',root)
        m.verify_only_allowed(original,root,(pos[0]//16,pos[2]//16),{pos})
        with self.assertRaises(AssertionError):
            m.verify_only_allowed(original,root,(pos[0]//16,pos[2]//16),set())

    def test_journal_snapshots_do_not_alias_editor(self):
        state={'Name':(8,'minecraft:air')}
        e=m.journal_edit((1,2,3),state,None,state,None)
        state['Name']=(8,'minecraft:stone')
        self.assertEqual(get(e['before'],'Name'),'minecraft:air')

    def test_region_grouping_negative_coordinates(self):
        self.assertEqual(set(m.by_region({(-512,70,512):1,(-513,70,511):2})),{(-1,1),(-2,0)})


if __name__=='__main__':
    unittest.main()
