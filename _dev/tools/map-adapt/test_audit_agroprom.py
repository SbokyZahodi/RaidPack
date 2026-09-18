import unittest
from audit_agroprom import inside, in_region


class PolygonTests(unittest.TestCase):
    def test_rectangle(self):
        points=[(-4,-4),(4,-4),(4,4),(-4,4)]
        self.assertTrue(inside(0.5,0.5,points))
        self.assertFalse(inside(4.5,0.5,points))
        self.assertEqual(inside(0.5,0.5,points),inside(0.5,0.5,points[::-1]))

    def test_concave_cutout(self):
        points=[(0,0),(5,0),(5,2),(2,2),(2,5),(0,5)]
        self.assertTrue(inside(1.5,4.5,points))
        self.assertFalse(inside(3.5,3.5,points))

    def test_saved_box_exclusion(self):
        region={'shape':(8,'box'),'min':(10,{'x':(3,-10),'z':(3,20)}),
                'max':(10,{'x':(3,-5),'z':(3,25)})}
        self.assertTrue(in_region(-9.5,20.5,region))
        self.assertFalse(in_region(-4.5,20.5,region))


if __name__=='__main__':
    unittest.main()
