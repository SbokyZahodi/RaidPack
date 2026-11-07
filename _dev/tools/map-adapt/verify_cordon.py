"""Read back the Cordon journal and match all ZCraft models in external meshes."""
import argparse
from pathlib import Path
import verify_vehicle_cemetery as mesh
import verify_svalka_remaining as verifier

ROOT=Path(__file__).resolve().parents[1]/'bluemap/.local/web/maps/cordon'
mesh.ROOT=ROOT
verifier.ROOT=ROOT
capture=verifier.capture
verify=verifier.verify

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--backup',type=Path,required=True)
    verify(p.parse_args().backup)
