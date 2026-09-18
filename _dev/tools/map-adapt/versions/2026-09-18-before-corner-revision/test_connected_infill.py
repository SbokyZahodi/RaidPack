import copy
import unittest
import smooth_connected_infill as m


def terrain(high=10):
    return {(x,z):{'y':9 if x<8 else high,
                   'heights':[16*(10 if x<8 else high+1)]*4,
                   'editable':1<=x<15 and 1<=z<15}
            for x in range(16) for z in range(16)}


class MaskedInfillTests(unittest.TestCase):
    def test_flat_surface_needs_no_blocks(self):
        planned,stats=m.plan(terrain(9))
        self.assertFalse(planned)

    def test_step_gets_half_height_transition(self):
        cells=terrain()
        planned,stats=m.plan(cells)
        self.assertTrue(planned)
        self.assertTrue(any(168 in h for h in planned.values()))
        for q,hs in planned.items():
            self.assertGreaterEqual(min(hs),16*(cells[q]['y']+1))
            self.assertLessEqual(max(hs),16*(cells[q]['y']+2))

    def test_one_protected_column_does_not_reject_entire_square(self):
        cells=terrain()
        cells[6,6]['editable']=False
        before=copy.deepcopy(cells)
        planned,stats=m.plan(cells)
        self.assertNotIn((6,6),planned)
        self.assertTrue(planned)
        self.assertEqual(cells,before)

    def test_cliff_is_not_filled_beyond_one_block(self):
        cells=terrain(15)
        planned,stats=m.plan(cells)
        self.assertFalse(planned)
        self.assertGreater(stats['too_steep_for_infill'],0)

    def test_existing_fractional_surface_is_fixed(self):
        cells=terrain()
        cells[7,7]['editable']=False
        cells[7,7]['heights']=[168,168,176,176]
        planned,stats=m.plan(cells)
        self.assertNotIn((7,7),planned)
        for q,hs in planned.items():
            for dx,dz,ours,theirs in ((1,0,(3,2),(0,1)),(0,1,(1,2),(0,3))):
                neighbor=q[0]+dx,q[1]+dz
                if neighbor in planned:
                    self.assertEqual([hs[i] for i in ours],[planned[neighbor][i] for i in theirs])
        self.assertEqual(cells[7,7]['heights'],[168,168,176,176])


if __name__=='__main__':
    unittest.main()
