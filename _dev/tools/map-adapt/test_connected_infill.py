import copy
import unittest
from pathlib import Path
from unittest.mock import patch

import raid_infill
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


class SharedCornerRegressionTests(unittest.TestCase):
    def test_diagonal_stair_has_even_half_block_risers(self):
        for dx, dz in ((1, 1), (-1, 1), (1, -1), (-1, -1)):
            with self.subTest(direction=(dx, dz)):
                cells = terrain()
                for (x, z), cell in cells.items():
                    y = 50 + dx * x + dz * z
                    cell.update(y=y, heights=[16 * (y + 1)] * 4)
                planned, _ = m.plan(cells)
                for x in range(4, 12):
                    for z in range(4, 12):
                        heights = planned[x, z]
                        base = 16 * (cells[x, z]["y"] + 1)
                        self.assertEqual(sorted(h - base for h in heights), [0, 8, 8, 16])
                        for ox, oz, ours, theirs in m.EDGES:
                            neighbor = planned[x + ox, z + oz]
                            self.assertEqual([abs(heights[i] - neighbor[j])
                                              for i, j in zip(ours, theirs)], [8, 8])

    def test_repair_matches_both_ends_of_same_layer_join(self):
        cells = terrain(9)
        cells[7, 7].update(heights=[160, 160, 176, 176], existing_infill=True)
        original = copy.deepcopy(cells)
        repaired = m.reconcile_joins(cells, {}, repair=True)
        self.assertIn((7, 7), repaired)
        self.assertIn((8, 7), repaired)
        self.assertEqual(cells, original)
        for (x, z), heights in repaired.items():
            self.assertGreaterEqual(min(heights), 160)
            self.assertLessEqual(max(heights), 176)
            for dx, dz, ours, theirs in m.EDGES:
                neighbor = (x + dx, z + dz)
                other = repaired.get(neighbor, cells[neighbor]["heights"])
                self.assertEqual([heights[i] for i in ours], [other[i] for i in theirs])

    def test_repair_tapers_to_fixed_ground_at_same_layer(self):
        cells = terrain(9)
        cells[7, 7].update(heights=[160, 160, 176, 176], existing_infill=True)
        cells[8, 7]["editable"] = False
        repaired = m.reconcile_joins(cells, {}, repair=True)
        self.assertNotIn((8, 7), repaired)
        self.assertEqual(repaired[7, 7], [160, 160, 160, 160])

    def test_unknown_existing_slopes_are_not_repair_anchors(self):
        cells = terrain(9)
        cells[7, 7].update(heights=[160, 160, 176, 176], editable=False)
        self.assertFalse(m.reconcile_joins(cells, {}, repair=True))


class ExistingRampTests(unittest.TestCase):
    def test_replan_around_ground_changed_after_original_pass(self):
        cells = terrain(9)
        cells[7, 7].update(heights=[160, 160, 176, 176], existing_infill=True)
        changed = (8, 7)
        with patch.object(raid_infill, "changed_ground",
                          side_effect=lambda _cells, pending, _reference: {changed} & pending):
            plan, protected = raid_infill.repair_plan(cells, Path("reference"))
        self.assertEqual(protected, 1)
        self.assertNotIn(changed, plan)
        self.assertEqual(plan[7, 7], [160, 160, 160, 160])

    def test_existing_ramp_can_revert_to_its_original_air_without_a_block_entity(self):
        pos = (7, 10, 7)
        camo = {"Name": (8, "minecraft:grass_block")}
        air = {"Name": (8, "minecraft:cave_air")}
        state, block_entity = m.p.deform(pos, camo, [160, 168, 176, 168])
        cell = {"camo": camo, "existing_infill": (state, block_entity, air)}
        prior, prior_entity, final, final_entity = raid_infill.cell_edit(cell, pos, [160] * 4)
        self.assertEqual((prior, prior_entity), (state, block_entity))
        self.assertEqual(final, air)
        self.assertIsNone(final_entity)


if __name__=='__main__':
    unittest.main()
