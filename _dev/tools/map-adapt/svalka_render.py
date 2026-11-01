"""Render a top-down inspection image of the Svalka location from a survey cache.

Reads the column/frame cache produced by ``svalka_survey.py`` and writes a PNG
where every world column is painted with the colour of its highest block.
FramedBlocks, containers and other category markers can be highlighted so
damaged builds are easy to spot.

Usage:
    py -3.13 svalka_render.py --cache survey.json --out area.png [--zoom x0 z0 x1 z1]
"""

from __future__ import annotations

import argparse
import json
import os

from PIL import Image, ImageDraw

# RGB per block family.  Unknown blocks fall back to a neutral grey.
PALETTE = {
    "minecraft:grass_block": (104, 138, 66),
    "minecraft:dirt": (134, 96, 67),
    "minecraft:coarse_dirt": (120, 100, 74),
    "minecraft:podzol": (110, 78, 46),
    "minecraft:stone": (128, 128, 130),
    "minecraft:andesite": (140, 140, 142),
    "minecraft:diorite": (205, 205, 208),
    "minecraft:granite": (172, 100, 92),
    "minecraft:gravel": (131, 127, 126),
    "minecraft:sand": (219, 207, 163),
    "minecraft:red_sand": (190, 90, 55),
    "minecraft:sandstone": (216, 203, 155),
    "minecraft:clay": (160, 166, 179),
    "minecraft:mud": (66, 68, 79),
    "minecraft:water": (58, 108, 190),
    "minecraft:deepslate": (70, 70, 74),
    "minecraft:cobblestone": (120, 120, 122),
    "minecraft:mossy_cobblestone": (110, 125, 100),
    "minecraft:stone_bricks": (122, 122, 125),
    "minecraft:cracked_stone_bricks": (115, 112, 112),
    "minecraft:mossy_stone_bricks": (114, 128, 105),
    "minecraft:bricks": (150, 82, 66),
    "minecraft:terracotta": (152, 94, 68),
    "minecraft:concrete": (170, 170, 172),
    "minecraft:iron_block": (219, 219, 223),
    "minecraft:iron_bars": (150, 150, 155),
    "minecraft:chain": (108, 110, 116),
    "minecraft:glass": (170, 205, 222),
    "minecraft:glass_pane": (160, 195, 212),
    "minecraft:oak_planks": (162, 130, 78),
    "minecraft:spruce_planks": (100, 74, 46),
    "minecraft:spruce_log": (72, 52, 34),
    "minecraft:oak_log": (102, 81, 50),
    "minecraft:wood": (110, 88, 55),
    "minecraft:oak_leaves": (58, 122, 42),
    "minecraft:spruce_leaves": (46, 92, 48),
    "minecraft:birch_leaves": (108, 148, 66),
    "minecraft:chest": (255, 214, 77),
    "minecraft:trapped_chest": (255, 150, 60),
    "minecraft:barrel": (150, 104, 58),
    "minecraft:dispenser": (140, 140, 145),
    "minecraft:furnace": (120, 120, 124),
    "minecraft:crafting_table": (156, 110, 62),
    "minecraft:chiseled_bookshelf": (140, 100, 60),
    "minecraft:hopper": (90, 90, 95),
    "minecraft:ladder": (170, 130, 60),
    "minecraft:rail": (140, 110, 70),
    "minecraft:torch": (255, 220, 130),
    "minecraft:redstone_lamp": (190, 120, 60),
    "minecraft:hay_block": (196, 168, 52),
    "minecraft:dried_kelp_block": (54, 62, 44),
    "minecraft:scaffolding": (186, 158, 82),
    "minecraft:tnt": (196, 56, 48),
    "minecraft:target": (200, 160, 140),
    "minecraft:cauldron": (90, 90, 95),
    "minecraft:anvil": (78, 78, 82),
    "minecraft:enchanting_table": (128, 40, 120),
    "minecraft:beacon": (110, 180, 190),
    "minecraft:brewing_stand": (190, 170, 90),
    "minecraft:end_rod": (220, 220, 230),
    "minecraft:sea_pickle": (128, 176, 92),
}

# FramedBlocks are highlighted so that damaged builds stand out.
FRAMED_COLOR = (255, 92, 30)
CONTAINER_COLOR = (255, 224, 96)
DEFAULT_COLOR = (122, 122, 126)

SKIP_ABOVE = {"minecraft:air"}


def load_cache(path):
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


NATURAL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:podzol", "minecraft:mycelium", "minecraft:stone",
    "minecraft:andesite", "minecraft:diorite", "minecraft:granite",
    "minecraft:gravel", "minecraft:sand", "minecraft:red_sand",
    "minecraft:sandstone", "minecraft:red_sandstone", "minecraft:snow_block",
    "minecraft:clay", "minecraft:mud", "minecraft:netherrack", "minecraft:soul_sand",
    "minecraft:bedrock", "minecraft:deepslate", "minecraft:water",
    "minecraft:bubble_column", "minecraft:ice", "minecraft:snow",
}
VEGETATION = {
    "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log",
    "minecraft:jungle_log", "minecraft:oak_wood", "minecraft:spruce_wood",
    "minecraft:birch_wood", "minecraft:jungle_wood", "minecraft:oak_leaves",
    "minecraft:spruce_leaves", "minecraft:birch_leaves", "minecraft:jungle_leaves",
    "minecraft:vine", "minecraft:grass", "minecraft:fern", "minecraft:dead_bush",
    "minecraft:dandelion", "minecraft:poppy", "minecraft:allium",
    "minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:white_tulip",
    "minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower",
    "minecraft:brown_mushroom", "minecraft:red_mushroom", "minecraft:crimson_fungus",
    "minecraft:warped_fungus", "minecraft:sugar_cane", "minecraft:bamboo",
    "minecraft:cactus", "minecraft:oak_sapling", "minecraft:spruce_sapling",
    "minecraft:birch_sapling", "minecraft:jungle_sapling", "minecraft:peony",
    "minecraft:rose_bush", "minecraft:lilac", "minecraft:tall_grass",
    "minecraft:large_fern", "minecraft:torch", "minecraft:glowstone",
    "minecraft:sea_pickle", "minecraft:kelp", "minecraft:seagrass",
    "minecraft:powder_snow", "minecraft:frosted_ice",
}


def is_natural(block_name):
    return block_name in NATURAL or block_name in VEGETATION


def color_for(block_name):
    if block_name in PALETTE:
        return PALETTE[block_name]
    if block_name.startswith("framedblocks:"):
        return FRAMED_COLOR
    path = block_name.split(":", 1)[-1]
    for key, value in PALETTE.items():
        if key.split(":", 1)[-1] == path:
            return value
    return DEFAULT_COLOR


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--zoom", nargs=4, type=int, default=None,
                        help="x0 z0 x1 z1 window")
    parser.add_argument("--scale", type=int, default=2)
    parser.add_argument("--surface", choices=("top", "base"), default="top",
                        help="top: highest block; base: highest natural block")
    parser.add_argument("--built-only", action="store_true",
                        help="hide natural terrain and vegetation")
    parser.add_argument("--markers", help="JSON file with {name: [x, z]} markers")
    args = parser.parse_args()

    cache = load_cache(args.cache)
    columns = {}
    for key, column in cache["columns"].items():
        x, z = (int(part) for part in key.split(","))
        columns[(x, z)] = {int(y): n for y, n in column.items()}

    bx0, bx1, bz0, bz1 = cache["bounds"]
    if args.zoom:
        x0, z0, x1, z1 = args.zoom
    else:
        x0, x1, z0, z1 = bx0, bx1, bz0, bz1
    width = x1 - x0 + 1
    height = z1 - z0 + 1
    scale = max(1, args.scale)

    image = Image.new("RGB", (width * scale, height * scale), (28, 28, 32))
    draw = ImageDraw.Draw(image)
    for (x, z), column in columns.items():
        if not (x0 <= x <= x1 and z0 <= z <= z1):
            continue
        if args.surface == "base":
            candidates = [y for y, n in column.items()
                          if n.split(":", 1)[-1] in
                          ("grass_block", "dirt", "coarse_dirt", "sand",
                           "sandstone", "gravel", "stone", "clay", "mud",
                           "podzol", "terracotta")]
            if not candidates:
                continue
            y = max(candidates)
        else:
            y = max(column)
        block_name = column[y]
        if args.built_only and is_natural(block_name):
            continue
        colour = color_for(block_name)
        px = (x - x0) * scale
        py = (z - z0) * scale
        draw.rectangle([px, py, px + scale - 1, py + scale - 1], fill=colour)
        if block_name.startswith("framedblocks:"):
            draw.rectangle([px, py, px + scale - 1, py + scale - 1],
                           outline=(255, 240, 200))

    if args.markers:
        with open(args.markers, encoding="utf-8") as handle:
            marker_data = json.load(handle)
        for name, (mx, mz) in marker_data.items():
            px = (mx - x0) * scale
            py = (mz - z0) * scale
            radius = max(3, scale * 4)
            draw.ellipse([px - radius, py - radius, px + radius, py + radius],
                         outline=(255, 0, 0), width=max(1, scale // 2))
            draw.text((px + radius + 2, py - radius), name, fill=(255, 255, 255))
    image.save(args.out)
    print("wrote", args.out, image.size, "window", x0, z0, x1, z1)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
