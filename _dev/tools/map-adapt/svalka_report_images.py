"""Produce the before/after report images of the Svalka rebuild.

Reads a BlueMap flat-map directory (or the local map store) and writes one
crop per point of interest plus a wide overview.  The same windows are used
for the "before" and the "after" images, so the two can be compared.

Usage:
    py -3.13 svalka_report_images.py --source <map dir> --out <dir> [--prefix before]
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path

from PIL import Image

WINDOWS = [
    ("overview", -4777, 1727, -3431, 2833, 1),
    ("hangar", -4312, 2244, -4248, 2312, 4),
    ("market", -4470, 1928, -4404, 2012, 4),
    ("tanks", -4080, 2032, -3996, 2092, 5),
    ("vehicles", -3812, 2352, -3736, 2508, 4),
    ("scrap", -4316, 2478, -4252, 2566, 5),
    ("junction", -4104, 2592, -4036, 2652, 6),
]
ORIGIN = (-4777, 1727)


def load_tiles(source: Path):
    """Read the LOD 1 flat tiles of a BlueMap map directory."""
    tiles = {}
    root = source / "tiles" / "1"
    if not root.is_dir():
        raise SystemExit(f"No LOD 1 tiles in {root}")
    for xdir in sorted(root.iterdir()):
        if not xdir.is_dir():
            continue
        tx = int(xdir.name[1:])
        for zfile in sorted(xdir.glob("z*.png")):
            tz = int(zfile.stem[1:])
            tiles[(tx, tz)] = Image.open(zfile).convert("RGBA")
    return tiles


def compose(tiles, x0, z0, x1, z1, span=500):
    """Cut the world rectangle out of the tile pyramid (1 block per pixel)."""
    width = x1 - x0 + 1
    height = z1 - z0 + 1
    canvas = Image.new("RGBA", (width, height), (24, 24, 28, 255))
    for (tx, tz), image in tiles.items():
        # a tile file holds one tile column and two tile rows
        ox = tx * span - x0
        oz = tz * span - z0
        if ox >= width or oz >= height:
            continue
        canvas.alpha_composite(image, (ox, oz))
    return canvas


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--prefix", default="before")
    args = parser.parse_args()
    source = Path(args.source)
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    tiles = load_tiles(source)
    print("tiles", len(tiles))
    for name, x0, z0, x1, z1, scale in WINDOWS:
        image = compose(tiles, x0, z0, x1, z1)
        if scale != 1:
            image = image.resize((image.width * scale, image.height * scale), Image.LANCZOS)
        path = out / f"{args.prefix}-{name}.png"
        image.convert("RGB").save(path)
        print("wrote", path, image.size)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
