"""Refresh the chunk timestamps of the region files touched by the Svalka work.

BlueMap decides whether a chunk has to be re-rendered from the modification
time stored in the MCA header.  The terrain fitter keeps the previous header,
so a smoothed chunk looks unchanged to the renderer.  This tool rewrites the
header entries of the chunks that the recorded journals list as edited.

Usage:
    py -3.13 svalka_sync_timestamps.py --world <path> --journals <dir>
"""

from __future__ import annotations

import argparse
import json
import os
import struct
import time
from collections import defaultdict
from pathlib import Path

import smooth_terrain as terrain


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--journals", required=True,
                        help="directory with the *-batch-*.json reports")
    args = parser.parse_args()
    world = Path(args.world)
    chunks = defaultdict(set)
    for path in sorted(Path(args.journals).glob("*-batch-*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        for edit in data.get("edits", []):
            x, y, z = edit["pos"]
            chunks[(x // 16, z // 16)].add((x, y, z))
    print("edited chunks", len(chunks))
    stamp = int(time.time())
    touched = defaultdict(set)
    for (cx, cz) in chunks:
        touched[(cx // 512, cz // 512)].add((cx, cz))
    total = 0
    for (rx, rz), keys in sorted(touched.items()):
        # a region file holds a 32x32 grid of chunks
        rx = min(cx for cx, _cz in keys) // 32
        rz = min(cz for _cx, cz in keys) // 32
        groups = defaultdict(set)
        for cx, cz in keys:
            groups[(cx // 32, cz // 32)].add((cx, cz))
        for (grx, grz), members in sorted(groups.items()):
            path = world / "region" / f"r.{grx}.{grz}.mca"
            if not path.is_file():
                print("missing", path)
                continue
            data = bytearray(path.read_bytes())
            changed = 0
            for cx, cz in sorted(members):
                index = terrain.chunk_index(cx, cz)
                offset = 4096 + index * 4
                old = int.from_bytes(data[offset:offset + 4], "big")
                if old != stamp:
                    data[offset:offset + 4] = struct.pack(">I", stamp)
                    changed += 1
            if changed:
                temp = path.with_suffix(".mca.tmp")
                temp.write_bytes(bytes(data))
                os.replace(temp, path)
            total += changed
            print(f"  r.{grx}.{grz}.mca chunks={len(members)} timestamps={changed}")
    print("timestamps updated", total)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
