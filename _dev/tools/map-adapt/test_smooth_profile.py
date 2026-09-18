import unittest
import smooth_profile as r
import smooth_patch as p
from nbtlib import get


class ProfileTests(unittest.TestCase):
    def test_central_target_is_planar_quarter_ramp(self):
        x,z,n=r.AREA
        ground={(a,b):80 for a in range(x-1,x+n+1) for b in range(z-1,z+n+1)}
        target=r.targets(ground,{})
        for a in range(r.CORE[0],r.CORE[1]):
            for b in range(r.CORE[2],r.CORE[3]):
                h=[target[a+dx,b+dz] for dx,dz in p.CORNERS]
                self.assertEqual(h[0],h[3])
                self.assertEqual(h[1],h[2])
                self.assertEqual(h[1]-h[0],4)

    def test_offsets_use_nw_sw_se_ne(self):
        state,be=p.deform((10,80,20),{'Name':(8,'minecraft:gravel')},[1280,1284,1292,1288])
        self.assertEqual(get(be,'offsets'),16|(12<<5)|(4<<10)|(8<<15))
        self.assertEqual(r.decode(state,be,80),[1280,1284,1292,1288])

    def test_ordinary_north_ramp(self):
        state=p.s.old.palette_entry('framedblocks:framed_slope','north','bottom')
        get(state,'Properties')['yslope']=(8,'true')
        self.assertEqual(r.decode(state,{},80),[1296,1280,1280,1296])

    def test_reject_nonintersecting_layers(self):
        self.assertIsNone(r.project({(0,0):80,(1,0):82},{(1,0):1296},{}))

    def test_reject_boundary_outside_cell(self):
        self.assertIsNone(r.project({(0,0):80},{(0,0):1280},{(0,0):1279}))

    def test_boundary_stays_exact(self):
        self.assertEqual(r.project({(0,0):80},{(0,0):1290},{(0,0):1284}),{(0,0):1284})

    def test_encoding_rejects_out_of_block_vertices(self):
        with self.assertRaises(ValueError):
            p.deform((0,80,0),{'Name':(8,'minecraft:stone')},[1279,1280,1280,1280])


if __name__=='__main__':
    unittest.main()
