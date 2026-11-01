"""Render the before/after image set of the Svalka rebuild.

The "before" state is read from the verified world snapshot that was taken
before the rebuild, the "after" state from the working world.  Both are drawn
with the same isometric renderer and the same light model, so the two sets
can be compared directly.

Usage:
    py -3.13 svalka_report_iso.py --before <snapshot world> --after <world> --out <dir>
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import svalka_iso as iso

WINDOWS = [
    ("overview", -4649, 1855, -3559, 2705, 1),
    ("vehicles", -3806, 2360, -3762, 2404, 7),
    ("vehicles-wide", -3810, 2360, -3736, 2506, 3),
    ("tanks", -4070, 2042, -4014, 2078, 8),
    ("hangar", -4300, 2256, -4252, 2300, 6),
    ("market", -4458, 1944, -4402, 1988, 6),
    ("scrap", -4308, 2536, -4272, 2564, 8),
    ("junction", -4082, 2618, -4054, 2642, 9),
]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--before", required=True)
    parser.add_argument("--after", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    for name, x0, z0, x1, z1, scale in WINDOWS:
        images = {}
        for label, world in (("before", args.before), ("after", args.after)):
            columns = iso.load_columns_world(world, x0, z0, x1, z1)
            image = iso.render(columns, x0, z0, x1, z1, scale)
            path = out / f"iso-{label}-{name}.png"
            image.save(path)
            images[label] = image
            print("wrote", path, image.size)
        # side by side comparison
        from PIL import Image
        gap = 12
        width = images["before"].width + images["after"].width + gap
        height = max(images["before"].height, images["after"].height)
        combined = Image.new("RGB", (width, height), (24, 24, 28))
        combined.paste(images["before"], (0, 0))
        combined.paste(images["after"], (images["before"].width + gap, 0))
        path = out / f"iso-compare-{name}.png"
        combined.save(path)
        print("wrote", path, combined.size)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
