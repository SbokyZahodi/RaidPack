import unittest
from unittest.mock import patch
import smooth_raid_zone as z


def flat_zone(size=48):
    return {(x, z): None for x in range(size) for z in range(size)}


class TilingTests(unittest.TestCase):
    def test_two_empty_rows_break_tiles_on_both_sides(self):
        safe = flat_zone()
        for x in range(48):
            safe.pop((x, 24), None)
            safe.pop((x, 25), None)
        tiles = z.candidate_tiles(safe)
        self.assertTrue(tiles)
        for x0, z0 in tiles:
            rows = range(z0-1, z0+17)
            self.assertFalse(any(z in (24, 25) for z in rows), (x0, z0))
        self.assertTrue(any(z0+16 < 24 for x0, z0 in tiles))
        self.assertTrue(any(z0-1 > 25 for x0, z0 in tiles))

    def test_single_hole_rejects_its_tiles(self):
        safe = flat_zone()
        safe.pop((10, 10), None)
        tiles = z.candidate_tiles(safe)
        touching = [t for t in tiles if 9 <= t[0] <= 10 and 9 <= t[1] <= 10]
        self.assertEqual(touching, [])
        self.assertTrue(tiles)

    def test_core_is_centred_eight_by_eight(self):
        self.assertEqual(z.core_of((100, 200)), (104, 112, 204, 212))

    def test_batches_span_at_most_BAND_ROWS_rows(self):
        tiles = [(2, 100), (18, 100), (34, 100), (2, 116), (18, 116), (34, 116),
                 (2, 132), (18, 132)]
        self.assertTrue(tiles)
        batches = z.plan_batches(tiles)
        flat = [t for b in batches for t in b]
        self.assertEqual(sorted(flat), sorted(tiles))
        for batch in batches:
            self.assertLessEqual(len({t[1] for t in batch}), z.BAND_ROWS)

    def test_batch_snake_keeps_every_tile_exactly_once(self):
        tiles = [(2, 100), (18, 100), (34, 100), (34, 116), (18, 116), (2, 116)]
        batches = z.plan_batches(tiles)
        self.assertEqual(sorted(t for b in batches for t in b), sorted(tiles))

    def test_limit_and_single_tile_selection(self):
        import argparse
        args = argparse.Namespace(tile=None, every=None, limit=3)
        tiles = [(16*k, 0) for k in range(5)]
        self.assertEqual(len(z.select_tiles(tiles, args)), 3)
        args = argparse.Namespace(tile='32,0', every=None, limit=None)
        self.assertEqual(len(z.select_tiles(tiles, args)), 1)


class PlanarityGuardsTests(unittest.TestCase):
    def test_flat_ground_core_min_max_collapse(self):
        core = z.core_of((0, 0))
        self.assertEqual((core[1]-core[0], core[3]-core[2]), (z.CORE_SIZE,)*2)


class TileRollbackTests(unittest.TestCase):
    def test_mid_tile_failure_restores_chunks_and_journal(self):
        chunks={(0,0):{'marker':'unchanged'}}
        captured=[]
        def fail(layers,vertices,ground,working,initial,history,journal):
            working[0,0]['marker']='partial-write'
            journal['edits'].append({'pos':[0,70,0]})
            journal['surface'].append('partial-surface')
            captured.append(journal)
            raise ValueError('protected block encountered after first edit')
        original_perimeter=z.r.perimeter
        with patch.object(z.s.old,'load_chunks',side_effect=[({}, {}, {}),(chunks,{}, {})]), \
             patch.object(z.s.old,'build_view',return_value=({}, {(0,0):{70:'minecraft:grass_block'}},None,None,None,None)), \
             patch.object(z,'fit_tile',return_value=({}, {}, ())), \
             patch.object(z,'apply_layers',side_effect=fail):
            result=z.run_batch([(0,0)],[],[],apply=True,history={},batch_index=0)
        self.assertEqual(chunks[0,0],{'marker':'unchanged'})
        self.assertEqual(captured[0]['edits'],[])
        self.assertEqual(captured[0]['surface'],[])
        self.assertEqual(result['fitted'],0)
        self.assertIs(z.r.perimeter,original_perimeter)


if __name__ == '__main__':
    unittest.main()
