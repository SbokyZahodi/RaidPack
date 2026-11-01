"""Round the orange tail coaches; dry-run by default."""
import argparse
import rebuild_agroprom_train as core

class Tail(core.Train):
    def build(self):
        # The long coach and its short, separate final coach have matching roofs.
        # Their doors, windows, bogies and interior are deliberately untouched.
        for lo,hi in [(-5051,-5025),(-5023,-5019)]:
            for x in range(lo,hi+1):
                for z,depths in [(2318,(5,13,13,5)),(2319,(13,13,13,13)),(2320,(13,5,5,13))]:
                    self.shape((x,76,z),"stone_brick_slab","stone_bricks",depths,"orange coach roofs")
        return self

if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--apply",action="store_true")
    core.Train=Tail
    core.run(parser.parse_args().apply)
