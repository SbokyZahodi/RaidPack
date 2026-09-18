"""Offline geometry checks; no Minecraft runtime involved."""
import unittest
from itertools import product
import smooth_surface as s


class GeometryTests(unittest.TestCase):
    def test_all_corner_patterns_against_shape_geometry(self):
        # FramedBlocks 1.20 SlopeShapes: north rises towards z=0.
        # CornerSlopeShapes: outer AND / inner OR of north and west ramps.
        ramps = {'north': (1,1,0,0), 'east': (0,1,1,0),
                 'south': (0,0,1,1), 'west': (1,0,0,1)}
        ccw = {'north':'west','east':'north','south':'east','west':'south'}
        supported = 0
        for bits in product((0,1), repeat=4):
            target = s.shape(bits)
            if target is None:
                self.assertIn(bits, ((0,0,0,0),(1,1,1,1),(1,0,1,0),(0,1,0,1)))
                continue
            block, facing = target
            actual = ramps[facing]
            if block != 'framed_slope':
                combine = min if block == 'framed_corner_slope' else max
                actual = tuple(combine(a,b) for a,b in zip(actual,ramps[ccw[facing]]))
            self.assertEqual(actual, bits)
            supported += 1
        self.assertEqual(supported, 12)

    def test_grass_is_surface_material(self):
        self.assertIn('minecraft:grass_block', s.NATURAL)
        self.assertNotIn('minecraft:grass', s.NATURAL)

    def test_palette_round_trip_across_bit_widths(self):
        for count in (16,17,32,33,64,65):
            values = [i % count for i in range(4096)]
            bits = s.old.bits_for(count)
            self.assertEqual(values, s.old.unpack(s.old.pack(values,bits),bits))


if __name__ == '__main__':
    unittest.main()
