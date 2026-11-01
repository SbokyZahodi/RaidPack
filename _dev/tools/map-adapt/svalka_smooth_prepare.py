"""Prepare the reference state for the Svalka terrain smoothing.

Two artefacts are produced:

* ``BASE`` - a copy of the region files that cover the Svalka contour, used
  by the fitter as the measured ground and the camouflage source;
* ``REPORT`` - the inventory of every FramedBlock inside the contour, so the
  fitter detects a changed block instead of overwriting it blindly.

Usage:
    py -3.13 svalka_smooth_prepare.py
"""

from __future__ import annotations

import json
import os
import shutil
import sys
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_surface as s
from nbtlib import get, get_list
from svalka_smooth import BASE, REPORT, WORLD, zones

INSTANCE = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft"


def main() -> int:
    import argparse
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", default=str(WORLD))
    parser.add_argument("--base", default=str(BASE))
    parser.add_argument("--report", default=str(REPORT))
    args = parser.parse_args()
    globals()["WORLD"] = Path(args.world)
    globals()["BASE"] = Path(args.base)
    globals()["REPORT"] = Path(args.report)
    polygon, exclusions = zones()
    xs = [p[0] for p in polygon]
    zs = [p[1] for p in polygon]
    bounds = (min(xs), max(xs), min(zs), max(zs))
    print("BOUNDS", bounds)

    base_region = BASE / "region"
    if base_region.exists():
        shutil.rmtree(base_region)
    base_region.mkdir(parents=True)
    names = set()
    for rx in range(bounds[0] // 512, bounds[2] // 512 + 1):
        for rz in range(bounds[1] // 512, bounds[3] // 512 + 1):
            name = f"r.{rx}.{rz}.mca"
            source = WORLD / "region" / name
            if source.is_file():
                shutil.copy2(source, base_region / name)
                names.add(name)
    print("BASE_REGION_FILES", len(names))

    chunks, _, _ = s.old.load_chunks(str(WORLD), *bounds)
    positions = []
    for (cx, cz), root in chunks.items():
        entities = {}
        for be in get_list(root, "block_entities"):
            entities[(get(be, "x", 0), get(be, "y", 0), get(be, "z", 0))] = be
        for section in get_list(root, "sections"):
            section_y = get(section, "Y", 0)
            block_states = get(section, "block_states")
            if not block_states:
                continue
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            indices = (s.old.unpack(data, s.old.bits_for(len(palette)))
                       if data is not None else [0] * 4096)
            for index, palette_index in enumerate(indices):
                if palette_index >= len(palette):
                    continue
                entry = palette[palette_index]
                name = s.old.name(entry)
                if not name.startswith("framedblocks:"):
                    continue
                x = cx * 16 + (index & 15)
                z = cz * 16 + ((index >> 4) & 15)
                y = section_y * 16 + ((index >> 8) & 15)
                entity = entities.get((x, y, z), {})
                camo_raw = entity.get("camo")
                camo_inner = camo_raw[1] if camo_raw else {}
                camo_state = get(camo_inner, "state", {}) or {}
                material = get(camo_state, "Name", "")
                properties = get(entry, "Properties") or {}
                positions.append({
                    "pos": [x, y, z],
                    "state": {"Name": [8, name],
                              "Properties": [10, {k: tuple(v) for k, v in properties.items()}]},
                    "material": material,
                })
    positions.sort(key=lambda item: item["pos"])
    REPORT.parent.mkdir(parents=True, exist_ok=True)
    REPORT.write_text(json.dumps({"positions": positions}, indent=1), encoding="utf-8")
    print("KNOWN_FRAMED_BLOCKS", len(positions), "->", REPORT)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
