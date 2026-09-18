import math
import unittest
from smooth_agroprom_sector import choose_profiles


class AutomaticProfileTests(unittest.TestCase):
    def test_local_direction_and_incline(self):
        for sx,sz in ((.5,0),(-.5,0),(0,.5),(0,-.5)):
            ground={(x,z):math.floor(80+(x+.5)*sx+(z+.5)*sz)-1
                    for x in range(8) for z in range(8)}
            score,ramp=choose_profiles(ground,(0,8,0,8))[0]
            self.assertEqual(ramp[3:],(sx,sz))
            self.assertLessEqual(score/64,.25)

    def test_candidate_scores_are_sorted(self):
        ground={(x,z):70 for x in range(8) for z in range(8)}
        candidates=choose_profiles(ground,(0,8,0,8))
        self.assertEqual(candidates,sorted(candidates))
        self.assertTrue(all((r[3]==0)!=(r[4]==0) for score,r in candidates))


if __name__=='__main__':
    unittest.main()
