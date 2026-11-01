"""Print the vertical layers of a world window as ASCII cross sections.

Usage:
    py -3.13 svalka_layers.py --world <path> --x0 -3790 --z0 2440 --x1 -3760 --z1 2470
"""

from __future__ import annotations

import argparse
import os
import sys
from collections import defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as st  # noqa: E402
from nbtlib import get, get_list  # noqa: E402

GLYPH = {
    "minecraft:grass_block": ".",
    "minecraft:dirt": ":",
    "minecraft:coarse_dirt": ":",
    "minecraft:stone": "#",
    "minecraft:andesite": "#",
    "minecraft:gravel": "%",
    "minecraft:sand": ",",
    "minecraft:water": "~",
    "minecraft:oak_planks": "=",
    "minecraft:spruce_planks": "=",
    "minecraft:birch_planks": "=",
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
    "minecraft:smooth_stone": "S",
    "minecraft:smooth_stone_slab": "S",
    "minecraft:stone_bricks": "S",
    "minecraft:bricks": "R",
    "minecraft:terracotta": "r",
    "minecraft:nether_bricks": "N",
    "minecraft:nether_brick_fence": "n",
    "minecraft:nether_brick_slab": "N",
    "minecraft:nether_brick_stairs": "N",
    "minecraft:light_blue_wool": "w",
    "minecraft:blue_wool": "w",
    "minecraft:magenta_wool": "w",
    "minecraft:light_gray_wool": "w",
    "minecraft:gray_wool": "w",
    "minecraft:white_wool": "w",
    "minecraft:black_wool": "w",
    "minecraft:blue_terracotta": "r",
    "minecraft:magenta_terracotta": "r",
    "minecraft:light_blue_terracotta": "r",
    "minecraft:light_gray_terracotta": "r",
    "minecraft:yellow_terracotta": "r",
    "minecraft:green_terracotta": "r",
    "minecraft:white_terracotta": "r",
    "minecraft:cyan_terracotta": "r",
    "minecraft:red_terracotta": "r",
    "minecraft:quartz_block": "Q",
    "minecraft:chiseled_quartz_block": "Q",
    "minecraft:quartz_slab": "Q",
    "minecraft:ladder": "L",
    "minecraft:scaffolding": "s",
    "minecraft:rail": "=",
    "minecraft:powered_rail": "=",
    "minecraft:detector_rail": "=",
    "minecraft:hay_block": "h",
    "minecraft:cobweb": "x",
    "minecraft:redstone_block": "$",
    "minecraft:emerald_block": "$",
    "minecraft:gold_block": "$",
    "minecraft:diamond_block": "$",
    "minecraft:iron_ore": "o",
    "minecraft:coal_ore": "o",
    "minecraft:lapis_ore": "o",
    "minecraft:emerald_ore": "o",
    "minecraft:obsidian": "O",
    "minecraft:oak_fence": "|",
    "minecraft:cobblestone": "c",
    "minecraft:mossy_cobblestone": "c",
}


def glyph(name):
    if name in GLYPH:
        return GLYPH[name]
    path = name.split(":", 1)[-1]
    if path.startswith("framed"):
        return "F"
    if "terracotta" in path or "wool" in path:
        return "r"
    if "concrete" in path:
        return "H"
    return "?"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--x0", type=int, required=True)
    parser.add_argument("--z0", type=int, required=True)
    parser.add_argument("--x1", type=int, required=True)
    parser.add_argument("--z1", type=int, required=True)
    parser.add_argument("--min-y", type=int, default=40)
    parser.add_argument("--max-y", type=int, default=110)
    args = parser.parse_args()

    chunks, _, _ = st.load_chunks(args.world, args.x0, args.x1, args.z0, args.z1)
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

    print("x   " + "".join(str(x % 10) for x in range(args.x0, args.x1 + 1)))
    for y in range(args.max_y, args.min_y - 1, -1):
        rows = []
        for z in range(args.z0, args.z1 + 1):
            row = []
            for x in range(args.x0, args.x1 + 1):
                name = columns.get((x, z), {}).get(y)
                row.append(" " if name is None else glyph(name))
            rows.append("".join(row))
        if not any(row.strip() for row in rows):
            continue
        print(f"--- y={y} (rows z={args.z0}..{args.z1}) ---")
        for row in rows:
            print("   " + row)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
