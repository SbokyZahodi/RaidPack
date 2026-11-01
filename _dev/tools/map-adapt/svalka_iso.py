"""Isometric renderer for the Svalka report.

Draws the world as an isometric projection with a fixed light model, so the
same tool can render the "before" and the "after" state of the location
without depending on the stored light data.  The BlueMap flat map cannot be
used for the comparison: the terrain fitter replaces the surface with
`framed_collapsible_block` and drops the light arrays, so the flat render of
the smoothed area comes out black.

Usage:
    py -3.13 svalka_iso.py --world <path> --x0 -3802 --z0 2386 --x1 -3788 --z1 2402 \
        --out area.png --scale 6
    py -3.13 svalka_iso.py --cache survey.json --x0 ... --out before.png
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import defaultdict

from PIL import Image, ImageDraw

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as terrain
from nbtlib import get, get_list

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
    "minecraft:mossy_cobblestone": (104, 124, 96),
    "minecraft:stone_bricks": (122, 122, 125),
    "minecraft:cracked_stone_bricks": (115, 112, 112),
    "minecraft:mossy_stone_bricks": (114, 128, 105),
    "minecraft:bricks": (150, 82, 66),
    "minecraft:terracotta": (152, 94, 68),
    "minecraft:light_gray_concrete": (160, 160, 158),
    "minecraft:gray_concrete": (125, 125, 123),
    "minecraft:black_concrete": (42, 42, 45),
    "minecraft:light_gray_terracotta": (150, 146, 140),
    "minecraft:orange_terracotta": (190, 106, 44),
    "minecraft:brown_terracotta": (114, 74, 48),
    "minecraft:red_terracotta": (152, 62, 48),
    "minecraft:yellow_terracotta": (198, 156, 58),
    "minecraft:green_terracotta": (104, 132, 66),
    "minecraft:cyan_terracotta": (60, 122, 122),
    "minecraft:blue_terracotta": (68, 82, 148),
    "minecraft:magenta_terracotta": (150, 66, 132),
    "minecraft:white_terracotta": (212, 212, 210),
    "minecraft:iron_block": (219, 219, 223),
    "minecraft:iron_bars": (150, 150, 155),
    "minecraft:chain": (108, 110, 116),
    "minecraft:glass": (170, 205, 222),
    "minecraft:glass_pane": (160, 195, 212),
    "minecraft:smooth_stone": (158, 158, 158),
    "minecraft:smooth_stone_slab": (150, 150, 150),
    "minecraft:polished_andesite": (132, 132, 130),
    "minecraft:stone_brick_slab": (124, 124, 126),
    "minecraft:oak_planks": (162, 130, 78),
    "minecraft:spruce_planks": (100, 74, 46),
    "minecraft:spruce_slab": (94, 68, 42),
    "minecraft:birch_planks": (196, 176, 128),
    "minecraft:oak_log": (102, 81, 50),
    "minecraft:spruce_log": (72, 52, 34),
    "minecraft:oak_fence": (140, 112, 68),
    "minecraft:oak_leaves": (58, 122, 42),
    "minecraft:spruce_leaves": (46, 92, 48),
    "minecraft:birch_leaves": (108, 148, 66),
    "minecraft:chest": (188, 148, 62),
    "minecraft:trapped_chest": (176, 96, 44),
    "minecraft:barrel": (150, 104, 58),
    "minecraft:lantern": (226, 190, 118),
    "minecraft:torch": (240, 200, 120),
    "minecraft:redstone_block": (170, 32, 32),
    "minecraft:emerald_block": (60, 190, 110),
    "minecraft:gold_block": (240, 198, 60),
    "minecraft:diamond_block": (100, 220, 220),
    "minecraft:nether_bricks": (44, 32, 38),
    "minecraft:nether_brick_slab": (56, 40, 46),
    "minecraft:nether_brick_fence": (52, 38, 44),
    "minecraft:quartz_block": (236, 232, 226),
    "minecraft:chiseled_quartz_block": (224, 220, 214),
    "minecraft:soul_sand": (92, 62, 52),
    "minecraft:netherrack": (110, 46, 46),
    "minecraft:bedrock": (68, 68, 68),
    "minecraft:sponge": (206, 200, 100),
    "minecraft:obsidian": (24, 18, 36),
    "minecraft:melon": (110, 160, 60),
    "minecraft:iron_ore": (140, 140, 142),
    "minecraft:coal_ore": (40, 40, 40),
    "minecraft:lapis_ore": (46, 74, 160),
    "minecraft:emerald_ore": (60, 190, 110),
    "minecraft:coal_block": (26, 26, 26),
    "minecraft:oak_slab": (154, 124, 74),
    "minecraft:birch_slab": (188, 168, 122),
    "minecraft:stone_brick_stairs": (126, 126, 128),
    "minecraft:brick_slab": (144, 78, 62),
    "minecraft:red_mushroom_block": (196, 48, 48),
    "minecraft:rail": (140, 110, 70),
}
DEFAULT = (124, 124, 128)
TOP_LIGHT = 1.0
LEFT_LIGHT = 0.72
RIGHT_LIGHT = 0.52


def color_for(name):
    if name in PALETTE:
        return PALETTE[name]
    path = name.split(":", 1)[-1]
    if path.startswith("framedblocks:"):
        return DEFAULT
    for key, value in PALETTE.items():
        if key.split(":", 1)[-1] == path:
            return value
    if "terracotta" in path:
        return (152, 94, 68)
    if "wool" in path:
        return (200, 200, 200)
    if "concrete" in path:
        return (150, 150, 150)
    return DEFAULT


def shade(rgb, factor):
    return tuple(max(0, min(255, int(c * factor))) for c in rgb)


def load_columns_world(world, x0, x1, z0, z1):
    chunks, _, _ = terrain.load_chunks(str(world), x0, x1, z0, z1)
    columns = defaultdict(dict)
    for (cx, cz), root in chunks.items():
        camo = {}
        for be in get_list(root, "block_entities"):
            raw = be.get("camo")
            if not raw:
                continue
            inner = raw[1] if isinstance(raw, tuple) else raw
            state = get(inner, "state", {}) or {}
            name = get(state, "Name", "")
            if name:
                camo[(get(be, "x", 0), get(be, "y", 0), get(be, "z", 0))] = name
        for section in get_list(root, "sections"):
            section_y = get(section, "Y", 0)
            block_states = get(section, "block_states")
            if not block_states:
                continue
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            ids = (terrain.unpack(data, terrain.bits_for(len(palette)))
                   if data is not None else [0] * 4096)
            for index, palette_index in enumerate(ids):
                if palette_index >= len(palette):
                    continue
                name = terrain.name(palette[palette_index])
                if name in terrain.AIR:
                    continue
                x = cx * 16 + (index & 15)
                z = cz * 16 + ((index >> 4) & 15)
                if not (x0 <= x <= x1 and z0 <= z <= z1):
                    continue
                y = section_y * 16 + ((index >> 8) & 15)
                if name.startswith("framedblocks:"):
                    material = camo.get((x, y, z))
                    if material:
                        name = material
                columns[(x, z)][y] = name
    return columns


def load_columns_cache(cache_path, x0, x1, z0, z1):
    with open(cache_path, encoding="utf-8") as handle:
        cache = json.load(handle)
    columns = defaultdict(dict)
    for key, column in cache["columns"].items():
        x, z = (int(part) for part in key.split(","))
        if not (x0 <= x <= x1 and z0 <= z <= z1):
            continue
        for y, name in column.items():
            columns[(x, z)][int(y)] = name
    return columns


def render(columns, x0, z0, x1, z1, scale, base_y=None, sky=(126, 171, 255)):
    """Isometric projection with a fixed light model."""
    half = scale
    quarter = scale / 2
    height_unit = scale * 0.85
    tops = {}
    for (x, z), column in columns.items():
        if not column:
            continue
        top = max(column)
        tops[(x, z)] = (top, column[top])
    if not tops:
        raise SystemExit("no columns to draw")
    if base_y is None:
        base_y = min(t[0] for t in tops.values())
    top_max = max(t[0] for t in tops.values())
    # projected extents of the actual drawing coordinates
    points = []
    for (x, z), (top, _name) in tops.items():
        points.append(((x - z) * half, (x + z) * quarter - (top - base_y) * height_unit))
    min_sx = min(p[0] for p in points) - half
    max_sx = max(p[0] for p in points) + 2 * half
    min_sy = min(p[1] for p in points) - 2 * height_unit
    max_sy = max(p[1] for p in points) + 2 * quarter
    pad = 6
    offset_x = -min_sx + pad
    offset_y = -min_sy + pad
    width = int(max_sx - min_sx + 2 * pad)
    height = int(max_sy - min_sy + 2 * pad)
    image = Image.new("RGB", (max(1, width), max(1, height)), sky)
    draw = ImageDraw.Draw(image)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x, z) not in tops:
                continue
            top, name = tops[(x, z)]
            sx = (x - z) * half + offset_x
            sy = (x + z) * quarter - (top - base_y) * height_unit + offset_y
            base = color_for(name)
            for dx, dz, factor in ((1, 0, LEFT_LIGHT), (0, 1, RIGHT_LIGHT)):
                neighbour = tops.get((x + dx, z + dz))
                low = neighbour[0] if neighbour else base_y - 2
                if neighbour and neighbour[0] >= top:
                    continue
                bottom = min(low, top)
                h = (top - bottom) * height_unit
                if h <= 0:
                    continue
                quad = [(sx, sy), (sx + half, sy + quarter),
                        (sx + half, sy + quarter + h), (sx, sy + h)]
                draw.polygon(quad, fill=shade(base, factor))
            draw.polygon([(sx, sy - height_unit), (sx + half, sy + quarter - height_unit),
                          (sx, sy + 2 * quarter - height_unit), (sx - half, sy + quarter - height_unit)],
                         fill=shade(base, TOP_LIGHT))
    return image


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world")
    parser.add_argument("--cache")
    parser.add_argument("--x0", type=int, required=True)
    parser.add_argument("--z0", type=int, required=True)
    parser.add_argument("--x1", type=int, required=True)
    parser.add_argument("--z1", type=int, required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--scale", type=int, default=6)
    args = parser.parse_args()
    if args.cache:
        columns = load_columns_cache(args.cache, args.x0, args.x1, args.z0, args.z1)
    else:
        columns = load_columns_world(args.world, args.x0, args.x1, args.z0, args.z1)
    image = render(columns, args.x0, args.z0, args.x1, args.z1, args.scale)
    image.save(args.out)
    print("wrote", args.out, image.size)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
