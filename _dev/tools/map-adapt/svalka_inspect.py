"""Inspect a rectangular window of an existing 1.20.1 world.

Prints an ASCII height map of the top block, a block-name legend, the list of
FramedBlocks with their block entity data and the containers with their loot.
Read-only: nothing is written back to the world.

Usage:
    py -3.13 svalka_inspect.py --world <path> --x0 -3800 --z0 2400 --x1 -3740 --z1 2450
"""

from __future__ import annotations

import argparse
import os
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as st  # noqa: E402
from nbtlib import get, get_list  # noqa: E402

SYMBOLS = {
    "minecraft:grass_block": ".",
    "minecraft:dirt": ":",
    "minecraft:coarse_dirt": ":",
    "minecraft:stone": "#",
    "minecraft:andesite": "#",
    "minecraft:diorite": "#",
    "minecraft:granite": "#",
    "minecraft:gravel": "%",
    "minecraft:sand": ",",
    "minecraft:sandstone": ",",
    "minecraft:water": "~",
    "minecraft:oak_planks": "=",
    "minecraft:spruce_planks": "=",
    "minecraft:oak_log": "T",
    "minecraft:spruce_log": "T",
    "minecraft:oak_leaves": '"',
    "minecraft:spruce_leaves": '"',
    "minecraft:birch_leaves": '"',
    "minecraft:chest": "C",
    "minecraft:trapped_chest": "C",
    "minecraft:barrel": "B",
    "minecraft:iron_block": "I",
    "minecraft:iron_bars": "i",
    "minecraft:glass": "G",
    "minecraft:glass_pane": "G",
    "minecraft:concrete": "H",
    "minecraft:stone_bricks": "S",
    "minecraft:bricks": "R",
    "minecraft:terracotta": "r",
    "minecraft:ladder": "L",
    "minecraft:scaffolding": "s",
    "minecraft:hay_block": "h",
    "minecraft:torch": "t",
    "minecraft:crafting_table": "c",
    "minecraft:furnace": "F",
    "minecraft:dispenser": "D",
    "minecraft:hopper": "H",
    "minecraft:anvil": "A",
    "minecraft:rail": "r",
    "minecraft:chain": "h",
    "minecraft:dried_kelp_block": "k",
    "minecraft:tnt": "*",
    "minecraft:beacon": "@",
}


def symbol(block_name):
    if block_name in SYMBOLS:
        return SYMBOLS[block_name]
    path = block_name.split(":", 1)[-1]
    if path.startswith("framed"):
        return "F"
    return "?"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--x0", type=int, required=True)
    parser.add_argument("--z0", type=int, required=True)
    parser.add_argument("--x1", type=int, required=True)
    parser.add_argument("--z1", type=int, required=True)
    parser.add_argument("--max-y", type=int, default=120)
    parser.add_argument("--min-y", type=int, default=-64)
    parser.add_argument("--framed", action="store_true", help="list framed blocks")
    parser.add_argument("--containers", action="store_true", help="list containers")
    args = parser.parse_args()

    chunks, _, _ = st.load_chunks(args.world, args.x0, args.x1, args.z0, args.z1)
    columns = defaultdict(dict)
    entities = []
    for (cx, cz), root in chunks.items():
        for be in get_list(root, "block_entities"):
            entities.append(be)
        for section in get_list(root, "sections"):
            section_y = get(section, "Y", 0)
            block_states = get(section, "block_states")
            if not block_states:
                continue
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            indices = (st.unpack(data, st.bits_for(len(palette)))
                       if data is not None else [0] * 4096)
            for index, palette_index in enumerate(indices):
                if palette_index >= len(palette):
                    continue
                block_name = st.name(palette[palette_index])
                if block_name in st.AIR:
                    continue
                x = cx * 16 + (index & 15)
                z = cz * 16 + ((index >> 4) & 15)
                if not (args.x0 <= x <= args.x1 and args.z0 <= z <= args.z1):
                    continue
                y = section_y * 16 + ((index >> 8) & 15)
                if not (args.min_y <= y <= args.max_y):
                    continue
                columns[(x, z)][y] = block_name

    print(f"=== top view {args.x0}..{args.x1} x {args.z0}..{args.z1} ===")
    legend = Counter()
    rows = []
    for z in range(args.z0, args.z1 + 1):
        row = []
        for x in range(args.x0, args.x1 + 1):
            column = columns.get((x, z))
            if not column:
                row.append(" ")
                continue
            y = max(column)
            block_name = column[y]
            legend[(symbol(block_name), block_name)] += 1
            row.append(symbol(block_name))
        rows.append((z, "".join(row)))
    header = "     " + "".join(str((x // 10) % 10) for x in range(args.x0, args.x1 + 1))
    print(header)
    print("     " + "".join(str(x % 10) for x in range(args.x0, args.x1 + 1)))
    for z, row in rows:
        print(f"{z:5d} {row}")
    print("--- legend ---")
    for (sym, block_name), count in legend.most_common():
        print(f"  {sym} = {block_name} ({count})")

    entity_at = {}
    for be in entities:
        entity_at[(get(be, "x", 0), get(be, "y", 0), get(be, "z", 0))] = be

    if args.framed:
        print("--- framed blocks ---")
        items = []
        for (x, z), column in columns.items():
            for y, block_name in column.items():
                if block_name.startswith("framedblocks:"):
                    items.append((x, y, z, block_name))
        items.sort()
        counts = Counter(item[3] for item in items)
        print("counts:", dict(counts))
        for x, y, z, block_name in items:
            be = entity_at.get((x, y, z))
            props = ""
            if be is not None:
                camo = get(be, "camo") or {}
                camo_state = get(camo, "state") or {}
                props = f"camo={get(camo_state, 'Name')} "
                if "state" in get(camo, "state", {}) and get(camo, "state"):
                    raw = get(camo, "state")
                    for key, (tt, vv) in (raw or {}).items():
                        if key != "Name":
                            props += f"{key}={vv} "
            print(f"  {x:6d} {y:4d} {z:6d} {block_name} {props}")

    if args.containers:
        print("--- containers ---")
        for (x, z), column in columns.items():
            for y, block_name in sorted(column.items()):
                path = st.path_name(block_name)
                if path not in ("chest", "trapped_chest", "barrel", "dispenser",
                                "furnace", "hopper", "dropper", "blast_furnace",
                                "smoker", "brewing_stand", "crafting_table",
                                "chiseled_bookshelf", "anvil"):
                    continue
                be = entity_at.get((x, y, z))
                loot = ""
                if be is not None:
                    items = get(be, "Items")
                    if items:
                        loot = " items=" + str([
                            (get(it, "id"), get(it, "Count"))
                            for it in items])
                    else:
                        loot = " (no items)"
                print(f"  {x:6d} {y:4d} {z:6d} {block_name}{loot}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
