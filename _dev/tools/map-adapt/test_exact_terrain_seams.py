import copy
import unittest
import repair_exact_terrain_seams as r


def fixture():
    cells = {(x,z): {'y':10, 'heights':[176]*4, 'editable':False}
             for x in range(3) for z in range(3)}
    cells[1,1] = {'y':9, 'heights':[160]*4, 'editable':True}
    return cells


class ExactSeamTests(unittest.TestCase):
    def test_fills_hole_and_matches_all_edges_without_mutating_input(self):
        cells = fixture()
        before = copy.deepcopy(cells)
        plan, stats = r.plan(cells, (0,2,0,2))
        self.assertEqual(plan, {(1,1):[176]*4})
        self.assertEqual(stats['repaired_directed_edges'], 4)
        self.assertEqual(cells, before)

    def test_ambiguous_corner_is_rejected(self):
        cells = fixture()
        cells[0,0]['heights'][2] = 168
        self.assertFalse(r.plan(cells, (0,2,0,2))[0])

    def test_protected_column_is_not_filled(self):
        cells = fixture()
        cells[1,1]['editable'] = False
        self.assertFalse(r.plan(cells, (0,2,0,2))[0])

    def test_too_deep_hole_is_not_overfilled(self):
        cells = fixture()
        cells[1,1].update(y=8, heights=[144]*4)
        self.assertFalse(r.plan(cells, (0,2,0,2))[0])

    def test_missing_neighbor_is_rejected(self):
        cells = fixture()
        del cells[0,0]
        self.assertFalse(r.plan(cells, (0,2,0,2))[0])


if __name__ == '__main__':
    unittest.main()
