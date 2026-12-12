"""Flatten and gently smooth the southern forest meadow (X -5070..-4948, Z 2674..2750)
using the vectorized FramedBlocks 1/16th-block Laplacian solver, protecting the pond
(water r<=2.5) and every surrounding tree trunk (r<=3.2).
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

import smooth_agroprom_wide as wide  # noqa: E402

MEADOW_BOX = (-5072, -4946, 2674, 2752)


def run(apply: bool = False):
    import msvcrt

    x0, x1, z0, z1 = MEADOW_BOX
    w, h = x1 - x0 + 1, z1 - z0 + 1
    with (wide.WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            # No artificial blackhole_hollow lock — only natural features (pond water, trees, roads, structures)
            zone_locked = np.zeros((w, h), dtype=bool)
            scanner = wide.FastWorldScanner(wide.WORLD, x0, x1, z0, z1)
            scan_stats = scanner.scan()
            sol = wide.solve_smooth_terrain(scanner, zone_locked, iterations=480, open_anchor=0.0004)
            write_stats = wide.apply_changes_to_chunks(scanner, sol, apply=apply)
            rep = {"mode": "APPLY" if apply else "DRY_RUN", "box": list(MEADOW_BOX), "scan": scan_stats, "solve": sol["stats"], "write": write_stats}
            print("APPLIED_AND_VERIFIED" if apply else "DRY_RUN_VERIFIED", json.dumps(rep, ensure_ascii=False))
            return rep
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    run(p.parse_args().apply)
