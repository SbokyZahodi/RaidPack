"""Compose a BlueMap flat-map image for a world rectangle.

BlueMap stores the flat (lowres) map as PNG tiles under
``web/maps/<map>/tiles/<lod>/x<tx>/z<tz>.png``.  A level uses
``lodFactor`` blocks per pixel steps: level 1 renders one block per pixel and
each further level multiplies the block size by ``lodFactor``.  Every PNG
holds one tile column and two tile rows, so a file ``x<tx>/z<tz>.png`` covers

    X in [tx * span, tx * span + span)
    Z in [tz * span, tz * span + 2 * span)

where ``span = tileSize * blocksPerPixel``.

The composer crops the requested world rectangle out of the available tiles
and writes a single PNG.  Areas that were never rendered stay transparent.

Usage:
    py -3.13 bluemap_compose.py --map <mapId> --local <bluemap/.local> \
        --x0 -4777 --z0 1727 --x1 -3431 --z1 2833 --out area.png [--lod 1]
"""

from __future__ import annotations

import argparse
import json
import os

from PIL import Image


def load_settings(local, map_id):
    path = os.path.join(local, "web", "maps", map_id, "settings.json")
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


def level_geometry(settings, lod):
    lowres = settings["lowres"]
    tile_w = lowres["tileSize"][0]
    lod_factor = lowres["lodFactor"]
    bpp = lod_factor ** (lod - 1)
    return bpp, tile_w * bpp


def find_tiles(local, map_id, lod):
    root = os.path.join(local, "web", "maps", map_id, "tiles", str(lod))
    tiles = []
    if not os.path.isdir(root):
        return tiles
    for name in sorted(os.listdir(root)):
        if not name.startswith("x"):
            continue
        tx = int(name[1:])
        folder = os.path.join(root, name)
        for entry in sorted(os.listdir(folder)):
            if not entry.startswith("z") or not entry.endswith(".png"):
                continue
            tiles.append((tx, int(entry[1:-4]), os.path.join(folder, entry)))
    return tiles


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--map", required=True)
    parser.add_argument("--local", required=True)
    parser.add_argument("--x0", type=int, required=True)
    parser.add_argument("--z0", type=int, required=True)
    parser.add_argument("--x1", type=int, required=True)
    parser.add_argument("--z1", type=int, required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--lod", type=int, default=1)
    parser.add_argument("--scale", type=int, default=1,
                        help="output pixels per source pixel")
    parser.add_argument("--background", default=None,
                        help="hex colour painted under transparent areas")
    args = parser.parse_args()

    settings = load_settings(args.local, args.map)
    bpp, span = level_geometry(settings, args.lod)
    print(f"lod={args.lod} blocks_per_pixel={bpp} tile_span={span}")

    out_w = (args.x1 - args.x0) // bpp + 1
    out_h = (args.z1 - args.z0) // bpp + 1
    if args.background:
        canvas = Image.new("RGBA", (out_w, out_h),
                           tuple(int(args.background[i:i + 2], 16) for i in (0, 2, 4)) + (255,))
    else:
        canvas = Image.new("RGBA", (out_w, out_h), (0, 0, 0, 0))

    covered = set()
    for tx, tz, path in find_tiles(args.local, args.map, args.lod):
        tile = Image.open(path).convert("RGBA")
        ox = tx * span - args.x0
        oz = tz * span - args.z0
        px = ox // bpp
        pz = oz // bpp
        if px >= out_w or pz >= out_h:
            continue
        canvas.alpha_composite(tile, (px, pz))
        covered.add((tx, tz))
    print(f"tiles used={len(covered)}")

    if args.scale != 1:
        canvas = canvas.resize((canvas.width * args.scale, canvas.height * args.scale),
                               Image.NEAREST)
    canvas.save(args.out)
    print("wrote", args.out, canvas.size)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
