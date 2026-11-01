"""Read-only survey of the Svalka raid location in an existing 1.20.1 world.

Loads the chunks that cover the location, dumps a compact column model and
reports the state of FramedBlocks, containers and block entities.  Nothing is
written back to the world: this tool only reads.

Usage:
    py -3.13 svalka_survey.py --world <path> --out <cache.json> [--bounds x0 x1 z0 z1]
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as st  # noqa: E402
from nbtlib import get, get_list  # noqa: E402

DEFAULT_BOUNDS = (-4649, -3559, 1855, 2705)
Y_MIN, Y_MAX = -64, 320

FRAMED_PREFIX = "framedblocks:"


def load_area(world: str, bounds):
    x0, x1, z0, z1 = bounds
    chunks, originals, region_data = st.load_chunks(world, x0, z1, z0, z1)
    return chunks, originals, region_data


def dump_columns(chunks, bounds):
    """Column model: (x, z) -> {y: block_name} for the requested window."""
    x0, x1, z0, z1 = bounds
    columns = defaultdict(dict)
    for (cx, cz), root in chunks.items():
        for section in get_list(root, "sections"):
            section_y = get(section, "Y", 0)
            block_states = get(section, "block_states")
            if not block_states:
                continue
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            indices = (st.unpack(data, st.bits_for(len(palette)))
                       if data is not None else [0] * 4096)
            base_y = section_y * 16
            for index, palette_index in enumerate(indices):
                if palette_index >= len(palette):
                    continue
                block_name = st.name(palette[palette_index])
                if block_name in st.AIR:
                    continue
                x = cx * 16 + (index & 15)
                z = cz * 16 + ((index >> 4) & 15)
                if not (x0 <= x <= x1 and z0 <= z <= z1):
                    continue
                y = base_y + ((index >> 8) & 15)
                columns[(x, z)][y] = block_name
    return columns


def dump_entities(chunks):
    entities = []
    for (cx, cz), root in chunks.items():
        for be in get_list(root, "block_entities"):
            entities.append({
                "id": get(be, "id", ""),
                "x": get(be, "x", 0),
                "y": get(be, "y", 0),
                "z": get(be, "z", 0),
                "raw": be,
            })
    return entities


def cluster(points, gap=2):
    """Group positions into spatial clusters (union-find on a coarse grid)."""
    cells = defaultdict(list)
    for point in points:
        cells[(point[0] // gap, point[1] // gap)].append(point)
    seen = set()
    clusters = []
    for cell in sorted(cells):
        if cell in seen:
            continue
        stack = [cell]
        seen.add(cell)
        group = []
        while stack:
            current = stack.pop()
            group.extend(cells[current])
            cx, cz = current
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    neighbour = (cx + dx, cz + dz)
                    if neighbour in cells and neighbour not in seen:
                        seen.add(neighbour)
                        stack.append(neighbour)
        clusters.append(group)
    return clusters


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--bounds", nargs=4, type=int, default=DEFAULT_BOUNDS)
    args = parser.parse_args()

    bounds = tuple(args.bounds)
    chunks, originals, _ = load_area(args.world, bounds)
    columns = dump_columns(chunks, bounds)
    entities = dump_entities(chunks)

    entity_at = {}
    for entity in entities:
        entity_at[(entity["x"], entity["y"], entity["z"])] = entity

    framed_positions = []
    for (x, z), column in columns.items():
        for y, block_name in column.items():
            if block_name.startswith(FRAMED_PREFIX):
                framed_positions.append((x, y, z, block_name))

    framed_names = Counter(item[3] for item in framed_positions)
    framed_missing_be = [item for item in framed_positions
                         if (item[0], item[1], item[2]) not in entity_at]
    framed_by_cluster = cluster([(item[0], item[2]) for item in framed_positions])

    container_names = {}
    for (x, z), column in columns.items():
        for y, block_name in column.items():
            path = st.path_name(block_name)
            if path in ("chest", "barrel", "trapped_chest", "hopper", "furnace",
                        "blast_furnace", "smoker", "brewing_stand", "dispenser",
                        "dropper", "chiseled_bookshelf", "crafting_table",
                        "anvil", "enchanting_table", "ender_chest", "shulker_box"):
                container_names.setdefault(path, []).append((x, y, z, block_name))

    # every block entity id in the area
    be_ids = Counter(entity["id"] for entity in entities)

    cache = {
        "bounds": bounds,
        "chunks": len(chunks),
        "columns": {f"{x},{z}": {str(y): n for y, n in sorted(col.items())}
                    for (x, z), col in sorted(columns.items())},
        "entities": [{"id": e["id"], "x": e["x"], "y": e["y"], "z": e["z"],
                      "raw": _encode(e["raw"])} for e in entities],
    }
    with open(args.out, "w", encoding="utf-8") as handle:
        json.dump(cache, handle, separators=(",", ":"))

    report = {
        "bounds": bounds,
        "chunks_loaded": len(chunks),
        "columns": len(columns),
        "block_entities": len(entities),
        "block_entity_ids": dict(be_ids.most_common()),
        "framed_total": len(framed_positions),
        "framed_names": dict(framed_names.most_common()),
        "framed_without_block_entity": len(framed_missing_be),
        "framed_clusters": [
            {"size": len(group),
             "x": [min(p[0] for p in group), max(p[0] for p in group)],
             "z": [min(p[1] for p in group), max(p[1] for p in group)]}
            for group in framed_by_cluster],
        "containers": {k: len(v) for k, v in sorted(container_names.items())},
        "container_positions": {k: sorted(v) for k, v in sorted(container_names.items())},
        "framed_positions": sorted(framed_positions),
        "framed_missing_be_positions": sorted(framed_missing_be),
    }
    report_path = args.out.replace(".json", "-report.json")
    with open(report_path, "w", encoding="utf-8") as handle:
        json.dump(report, handle, indent=1)
    print("chunks", len(chunks), "columns", len(columns), "bes", len(entities))
    print("framed", len(framed_positions), "without_be", len(framed_missing_be))
    print("names", dict(framed_names.most_common()))
    print("containers", {k: len(v) for k, v in sorted(container_names.items())})
    print("cache", args.out, "report", report_path)
    return 0


def _encode(value):
    """Convert the parsed NBT tuples into JSON-safe nested structures."""
    if isinstance(value, tuple) and len(value) == 2 and isinstance(value[1], list):
        return [_encode(item) for item in value[1]]
    if isinstance(value, tuple) and len(value) == 2:
        return {value[0]: _encode(value[1])}
    if isinstance(value, dict):
        return {k: _encode(v) for k, v in value.items()}
    if isinstance(value, list):
        return [_encode(item) for item in value]
    if isinstance(value, (bytes, bytearray)):
        return list(value)
    return value


if __name__ == "__main__":
    raise SystemExit(main())
