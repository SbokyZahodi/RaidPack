"""Find built structures in the Svalka location from a survey cache.

Separates artificial blocks from natural terrain, groups them into connected
structures and prints a bounding box, size and material mix for each one, so
that undersized buildings and misplaced props can be planned.

Usage:
    py -3.13 svalka_structures.py --cache survey.json [--out structures.json]
"""

from __future__ import annotations

import argparse
import json
from collections import Counter, deque

NATURAL = {
    "grass_block", "dirt", "coarse_dirt", "podzol", "mycelium", "stone",
    "andesite", "diorite", "granite", "gravel", "sand", "red_sand",
    "sandstone", "red_sandstone", "snow_block", "clay", "mud", "netherrack",
    "soul_sand", "bedrock", "deepslate", "coal_ore", "iron_ore", "copper_ore",
    "gold_ore", "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore",
    "nether_quartz_ore", "quartz_ore", "gravel", "tuff", "dripstone_block",
}
VEGETATION = {
    "oak_log", "spruce_log", "birch_log", "jungle_log", "oak_wood",
    "spruce_wood", "birch_wood", "jungle_wood", "oak_leaves", "spruce_leaves",
    "birch_leaves", "jungle_leaves", "azalea_leaves", "vine", "grass", "fern",
    "dead_bush", "dandelion", "poppy", "allium", "azure_bluet", "red_tulip",
    "white_tulip", "pink_tulip", "oxeye_daisy", "cornflower", "lily_of_the_valley",
    "brown_mushroom", "red_mushroom", "crimson_fungus", "warped_fungus",
    "sugar_cane", "bamboo", "cactus", "oak_sapling", "spruce_sapling",
    "birch_sapling", "jungle_sapling", "peony", "rose_bush", "lilac",
    "tall_grass", "large_fern", "torch", "glowstone", "sea_pickle",
    "kelp", "seagrass", "snow", "ice", "frosted_ice", "powder_snow",
}
WATER = {"water", "bubble_column"}


def is_built(block_name):
    path = block_name.split(":", 1)[-1]
    if path in NATURAL or path in VEGETATION or path in WATER:
        return False
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", required=True)
    parser.add_argument("--out")
    parser.add_argument("--min-y", type=int, default=40)
    args = parser.parse_args()

    with open(args.cache, encoding="utf-8") as handle:
        cache = json.load(handle)

    cells = {}
    for key, column in cache["columns"].items():
        x, z = (int(part) for part in key.split(","))
        for y_key, block_name in column.items():
            y = int(y_key)
            if y < args.min_y:
                continue
            if is_built(block_name):
                cells[(x, y, z)] = block_name

    # Connected components with 6-neighbourhood in 3D.
    seen = set()
    structures = []
    for start in cells:
        if start in seen:
            continue
        queue = deque([start])
        seen.add(start)
        group = []
        while queue:
            x, y, z = queue.popleft()
            group.append((x, y, z))
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1),
                               (0, 1, 0), (0, -1, 0)):
                neighbour = (x + dx, y + dy, z + dz)
                if neighbour in cells and neighbour not in seen:
                    seen.add(neighbour)
                    queue.append(neighbour)
        xs = [p[0] for p in group]
        ys = [p[1] for p in group]
        zs = [p[2] for p in group]
        materials = Counter(cells[p] for p in group)
        structures.append({
            "size": len(group),
            "min": [min(xs), min(ys), min(zs)],
            "max": [max(xs), max(ys), max(zs)],
            "materials": dict(materials.most_common(12)),
        })

    structures.sort(key=lambda item: -item["size"])
    print(f"structures={len(structures)} built_cells={len(cells)}")
    for item in structures[:70]:
        size = item["size"]
        print(f"  size={size:6d} x[{item['min'][0]}..{item['max'][0]}] "
              f"y[{item['min'][1]}..{item['max'][1]}] z[{item['min'][2]}..{item['max'][2]}] "
              f"foot={item['max'][0]-item['min'][0]+1}x{item['max'][2]-item['min'][2]+1}")
        top = list(item["materials"].items())[:5]
        print("      ", " ".join(f"{n.replace('minecraft:','')}={c}" for n, c in top))

    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            json.dump(structures, handle, indent=1)
        print("wrote", args.out)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
