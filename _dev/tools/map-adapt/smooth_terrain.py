"""Conservative FramedBlocks terrain pilot for an existing 1.20.1 world.

This is intentionally a small, offline tool.  It only replaces the higher
natural surface block at a one-block step with a Framed Slope, leaving the
lower block in place so the slope joins the two existing top surfaces.  It
leaves structures, block entities, vegetation, water and existing framed
blocks alone.  Use --dry-run first; --apply is required to rewrite the
selected region file.

The first version emits ordinary Framed Slope blocks.  It does not attempt to
invent collapsible-block corner NBT, because that would be a separate, more
invasive compatibility task.
"""

from __future__ import annotations

import argparse
import gzip
import math
import os
import struct
import tempfile
import zlib
from collections import Counter, defaultdict
from typing import Dict, Iterable, List, Optional, Tuple

from nbtlib import get, get_list, read_nbt, set_value, write_nbt


AIR = {"minecraft:air", "minecraft:cave_air", "minecraft:void_air"}
NATURAL = {
    "grass_block", "dirt", "coarse_dirt", "podzol", "mycelium",
    "stone", "andesite", "diorite", "granite", "gravel",
    "sand", "red_sand", "sandstone", "red_sandstone", "snow_block",
    "clay", "mud", "netherrack",
}
VEGETATION_MARKERS = (
    "leaves", "log", "wood", "sapling", "vine", "grass", "fern",
    "flower", "mushroom", "seagrass", "kelp", "bamboo", "cactus",
)
ROCK = {"stone", "andesite", "diorite", "granite", "gravel", "cobblestone"}
EARTH = {"grass_block", "dirt", "coarse_dirt", "podzol", "mycelium", "mud"}
SAND = {"sand", "red_sand", "sandstone", "red_sandstone"}


def name(entry: dict) -> str:
    return get(entry, "Name", "")


def path_name(block_name: str) -> str:
    return block_name.split(":", 1)[-1]


def is_vegetation(block_name: str) -> bool:
    path = path_name(block_name)
    return any(marker in path for marker in VEGETATION_MARKERS)


def family(block_name: str) -> str:
    path = path_name(block_name)
    if path in ROCK:
        return "rock"
    if path in EARTH:
        return "earth"
    if path in SAND:
        return "sand"
    if path == "snow_block":
        return "snow"
    if path == "clay":
        return "clay"
    if path == "netherrack":
        return "nether"
    return "other"


def bits_for(palette_len: int) -> int:
    if palette_len <= 1:
        return 4
    return max(4, (palette_len - 1).bit_length())


def unpack(values: Iterable[int], bits: int) -> List[int]:
    entries_per_long = 64 // bits
    mask = (1 << bits) - 1
    result: List[int] = []
    for value in values:
        if value < 0:
            value += 1 << 64
        for slot in range(entries_per_long):
            result.append((value >> (slot * bits)) & mask)
            if len(result) == 4096:
                return result
    return result + [0] * (4096 - len(result))


def pack(indices: List[int], bits: int) -> List[int]:
    entries_per_long = 64 // bits
    mask = (1 << bits) - 1
    result: List[int] = []
    for start in range(0, 4096, entries_per_long):
        value = 0
        for slot, index in enumerate(indices[start:start + entries_per_long]):
            value |= (index & mask) << (slot * bits)
        if value >= 1 << 63:
            value -= 1 << 64
        result.append(value)
    return result


def palette_entry(block_name: str, facing: Optional[str] = None,
                  slope_type: Optional[str] = None) -> dict:
    properties = {}
    if facing is not None:
        properties["facing"] = (8, facing)
    if slope_type is not None:
        properties["type"] = (8, slope_type)
    entry = {"Name": (8, block_name)}
    if properties:
        entry["Properties"] = (10, properties)
    return entry


def framed_be(x: int, y: int, z: int, camo_name: str) -> dict:
    return {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x), "y": (3, y), "z": (3, z),
        "camo": (10, {
            "type": (8, "framedblocks:block"),
            "state": (10, {"Name": (8, camo_name)}),
        }),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 0),
    }


def chunk_index(cx: int, cz: int) -> int:
    return (cz & 31) * 32 + (cx & 31)


def read_chunk_from_region(region_data: bytes, cx: int, cz: int) -> Optional[Tuple[bytes, bytes]]:
    index = chunk_index(cx, cz)
    header = region_data[index * 4:index * 4 + 4]
    if len(header) != 4:
        return None
    offset = (header[0] << 16) | (header[1] << 8) | header[2]
    sectors = header[3]
    if offset == 0 or sectors == 0:
        return None
    position = offset * 4096
    if position + 5 > len(region_data):
        return None
    length = struct.unpack_from(">I", region_data, position)[0]
    compression = region_data[position + 4]
    payload = region_data[position + 5:position + 4 + length]
    if compression == 2:
        chunk = zlib.decompress(payload)
    elif compression == 1:
        chunk = gzip.GzipFile(fileobj=__import__("io").BytesIO(payload)).read()
    else:
        chunk = payload
    original_blob = region_data[position:position + sectors * 4096]
    return chunk, original_blob


def load_chunks(world: str, min_x: int, max_x: int, min_z: int, max_z: int):
    min_cx, max_cx = (min_x // 16), (max_x // 16)
    min_cz, max_cz = (min_z // 16), (max_z // 16)
    chunks = {}
    originals = {}
    region_data = {}
    for cx in range(min_cx, max_cx + 1):
        for cz in range(min_cz, max_cz + 1):
            region_path = os.path.join(world, "region", f"r.{cx // 32}.{cz // 32}.mca")
            if region_path not in region_data:
                if not os.path.isfile(region_path):
                    continue
                region_data[region_path] = open(region_path, "rb").read()
            entry = read_chunk_from_region(region_data[region_path], cx, cz)
            if entry is None:
                continue
            raw, blob = entry
            _, root = read_nbt(raw)
            chunks[(cx, cz)] = root
            originals[(cx, cz)] = (region_path, blob)
    return chunks, originals, region_data


def build_view(chunks: Dict[Tuple[int, int], dict], min_x: int, max_x: int,
               min_z: int, max_z: int):
    blocks: Dict[Tuple[int, int, int], str] = {}
    columns = defaultdict(dict)
    framed = set()
    block_entities = set()
    sections_by_chunk = {}
    for (cx, cz), root in chunks.items():
        sections = get_list(root, "sections")
        sections_by_chunk[(cx, cz)] = sections
        for block_entity in get_list(root, "block_entities"):
            block_entities.add((get(block_entity, "x", 0), get(block_entity, "y", 0),
                               get(block_entity, "z", 0)))
        for section in sections:
            section_y = get(section, "Y", 0)
            block_states = get(section, "block_states")
            if not block_states:
                continue
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            indices = unpack(data, bits_for(len(palette))) if data is not None else [0] * 4096
            for index, palette_index in enumerate(indices):
                if palette_index >= len(palette):
                    continue
                block_name = name(palette[palette_index])
                if block_name in AIR:
                    continue
                x = cx * 16 + (index & 15)
                z = cz * 16 + ((index >> 4) & 15)
                if not (min_x <= x <= max_x and min_z <= z <= max_z):
                    continue
                y = section_y * 16 + ((index >> 8) & 15)
                blocks[(x, y, z)] = block_name
                columns[(x, z)][y] = block_name
                if block_name.startswith("framedblocks:"):
                    framed.add((x, y, z))
    block_entity_columns = {(x, z) for x, _, z in block_entities}
    return blocks, columns, framed, block_entities, block_entity_columns, sections_by_chunk


def surface(columns: dict, framed: set, block_entity_columns: set, x: int, z: int):
    column = columns.get((x, z))
    if not column:
        return None
    top_y = max(column)
    ground_y = top_y
    while ground_y >= -64 and is_vegetation(column.get(ground_y, "minecraft:air")):
        ground_y -= 1
    ground_name = column.get(ground_y, "minecraft:air")
    if path_name(ground_name) not in NATURAL:
        return None
    if any((x, y, z) in framed for y in range(max(-64, ground_y - 4), top_y + 1)):
        return None
    if (x, z) in block_entity_columns:
        return None
    # Only open ground is eligible; do not put a slope under a canopy or grass.
    if any(is_vegetation(column.get(y, "minecraft:air"))
           for y in range(ground_y + 1, top_y + 1)):
        return None
    return ground_y, ground_name


def find_candidates(columns: dict, framed: set, block_entity_columns: set,
                    min_x: int, max_x: int,
                    min_z: int, max_z: int, limit: int):
    surfaces = {}
    for x in range(min_x - 1, max_x + 2):
        for z in range(min_z - 1, max_z + 2):
            item = surface(columns, framed, block_entity_columns, x, z)
            if item is not None:
                surfaces[(x, z)] = item
    candidates = []
    selected_targets = set()
    center_x = (min_x + max_x) / 2
    center_z = (min_z + max_z) / 2
    directions = ((1, 0, "east"), (-1, 0, "west"), (0, 1, "south"), (0, -1, "north"))
    for (x, z), (height, material) in surfaces.items():
        if not (min_x + 1 <= x <= max_x - 1 and min_z + 1 <= z <= max_z - 1):
            continue
        higher = []
        for dx, dz, facing in directions:
            neighbour = surfaces.get((x + dx, z + dz))
            if neighbour is None:
                continue
            neighbour_height, neighbour_material = neighbour
            if abs(neighbour_height - height) > 1:
                break
            if neighbour_height == height + 1 and family(neighbour_material) == family(material):
                higher.append((facing, neighbour_material))
        local = [surfaces.get((x + dx, z + dz)) for dx, dz, _ in directions]
        # Unknown neighbours are commonly trees/canopies, which were excluded
        # from the open-ground surface map.  They do not make the candidate a
        # cliff; only known neighbours are used for the one-block check.
        if any(item is not None and abs(item[0] - height) > 1 for item in local):
            continue
        if len(higher) != 1:
            continue
        facing, higher_material = higher[0]
        dx, dz = {
            "east": (1, 0), "west": (-1, 0),
            "south": (0, 1), "north": (0, -1),
        }[facing]
        target_x, target_z = x + dx, z + dz
        target_y = height + 1
        target = (target_x, target_y, target_z)
        # A one-block-high plateau can be adjacent to more than one lower
        # column.  Emit one slope for that upper block, not duplicate writes.
        if target in selected_targets:
            continue
        selected_targets.add(target)
        distance = abs(target_x - center_x) + abs(target_z - center_z)
        # The upper block is the one being replaced, so its own material is
        # the correct camouflage for the new framed block.
        candidates.append((distance, target_x, target_z, target_y,
                           higher_material, facing))
    candidates.sort(key=lambda item: (item[0], item[1], item[2]))
    return candidates[:limit], len(candidates), surfaces


def find_palette_index(palette: list, block_name: str,
                       facing: Optional[str] = None,
                       slope_type: Optional[str] = None) -> Optional[int]:
    for index, entry in enumerate(palette):
        if name(entry) != block_name:
            continue
        properties = get(entry, "Properties") or {}
        if facing is not None and get(properties, "facing") != facing:
            continue
        if slope_type is not None and get(properties, "type") != slope_type:
            continue
        return index
    return None


def restore_framed_slopes(chunks: Dict[Tuple[int, int], dict],
                          min_x: int, max_x: int,
                          min_z: int, max_z: int):
    """Restore framed slopes in a pilot window from their camo block.

    This is deliberately limited to framed slope blocks inside the requested
    window.  It is used to replace the first pilot without touching unrelated
    framed blocks elsewhere in the world.
    """
    changed = defaultdict(list)
    restored = 0
    for chunk_key, root in chunks.items():
        sections = get_list(root, "sections")
        section_by_y = {get(section, "Y", 0): section for section in sections}
        block_entities = get_list(root, "block_entities")
        kept_entities = []
        chunk_changed = False
        for block_entity in block_entities:
            if get(block_entity, "id") != "framedblocks:framed_tile":
                kept_entities.append(block_entity)
                continue
            x, y, z = (get(block_entity, key, 0)
                       for key in ("x", "y", "z"))
            if not (min_x <= x <= max_x and min_z <= z <= max_z):
                kept_entities.append(block_entity)
                continue
            section = section_by_y.get(y // 16)
            if section is None:
                kept_entities.append(block_entity)
                continue
            block_states = get(section, "block_states")
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            indices = (unpack(data, bits_for(len(palette)))
                       if data is not None else [0] * 4096)
            index = (y & 15) * 256 + (z & 15) * 16 + (x & 15)
            if indices[index] >= len(palette):
                kept_entities.append(block_entity)
                continue
            current_name = name(palette[indices[index]])
            if current_name != "framedblocks:framed_slope":
                kept_entities.append(block_entity)
                continue
            camo = get(block_entity, "camo") or {}
            camo_state = get(camo, "state") or {}
            restore_name = get(camo_state, "Name")
            if not restore_name or path_name(restore_name) not in NATURAL:
                kept_entities.append(block_entity)
                continue
            palette_index = find_palette_index(palette, restore_name)
            if palette_index is None:
                palette.append(palette_entry(restore_name))
                palette_index = len(palette) - 1
            indices[index] = palette_index
            set_value(block_states, "data", 12,
                      pack(indices, bits_for(len(palette))))
            changed[chunk_key].append((x, y, z, restore_name, "restored"))
            restored += 1
            chunk_changed = True
        if chunk_changed:
            set_value(root, "block_entities", 9, (10, kept_entities))
    return changed, restored


def apply_to_chunks(chunks: Dict[Tuple[int, int], dict], candidates: list):
    by_chunk = defaultdict(list)
    for _, x, z, y, material, facing in candidates:
        by_chunk[(x // 16, z // 16)].append((x, y, z, material, facing))
    changed = defaultdict(list)
    for chunk_key, positions in by_chunk.items():
        root = chunks[chunk_key]
        sections = get_list(root, "sections")
        section_by_y = {get(section, "Y", 0): section for section in sections}
        block_entities = get_list(root, "block_entities")
        for x, y, z, material, facing in positions:
            section = section_by_y.get(y // 16)
            if section is None:
                raise ValueError(f"section missing for {x} {y} {z}")
            block_states = get(section, "block_states")
            palette = get_list(block_states, "palette")
            data = get(block_states, "data")
            old_bits = bits_for(len(palette))
            indices = unpack(data, old_bits) if data is not None else [0] * 4096
            index = (y & 15) * 256 + (z & 15) * 16 + (x & 15)
            current = palette[indices[index]]
            current_name = name(current)
            if path_name(current_name) not in NATURAL:
                raise ValueError(f"candidate changed before apply at {x} {y} {z}: {current_name}")
            framed_name = "framedblocks:framed_slope"
            palette_index = find_palette_index(palette, framed_name, facing,
                                                "bottom")
            if palette_index is None:
                palette.append(palette_entry(framed_name, facing, "bottom"))
                palette_index = len(palette) - 1
            indices[index] = palette_index
            set_value(block_states, "data", 12, pack(indices, bits_for(len(palette))))
            block_entities.append(framed_be(x, y, z, current_name))
            changed[chunk_key].append((x, y, z, current_name, facing))
        set_value(root, "block_entities", 9, (10, block_entities))
    return changed


def rewrite_regions(world: str, chunks: Dict[Tuple[int, int], dict],
                    originals: dict, region_data: dict, changed: dict):
    by_region = defaultdict(list)
    for chunk_key in changed:
        by_region[originals[chunk_key][0]].append(chunk_key)
    for region_path, region_chunks in by_region.items():
        source = region_data[region_path]
        output = bytearray(b"\x00" * 8192)
        sector = 2
        for index in range(1024):
            header = source[index * 4:index * 4 + 4]
            if len(header) != 4:
                continue
            offset = (header[0] << 16) | (header[1] << 8) | header[2]
            sectors = header[3]
            if offset == 0 or sectors == 0:
                continue
            cx = (index % 32) + (int(os.path.basename(region_path).split(".")[1]) * 32)
            cz = (index // 32) + (int(os.path.basename(region_path).split(".")[2]) * 32)
            key = (cx, cz)
            if key in region_chunks:
                raw = write_nbt("", chunks[key])
                compressed = zlib.compress(raw, 1)
                blob = struct.pack(">I", len(compressed) + 1) + bytes([2]) + compressed
                required = (len(blob) + 4095) // 4096
                if required > 255:
                    raise ValueError(f"rewritten chunk is too large: {key}")
                blob += b"\x00" * (required * 4096 - len(blob))
                used = required
            else:
                position = offset * 4096
                blob = source[position:position + sectors * 4096]
                used = sectors
            output[index * 4:index * 4 + 4] = struct.pack(">I", sector)[1:] + bytes([used])
            timestamp = source[4096 + index * 4:4100 + index * 4]
            output[4096 + index * 4:4100 + index * 4] = timestamp
            output.extend(blob)
            sector += used
        fd, temp_path = tempfile.mkstemp(prefix="smooth-terrain-", suffix=".mca.tmp",
                                          dir=os.path.dirname(region_path))
        os.close(fd)
        try:
            with open(temp_path, "wb") as handle:
                handle.write(output)
            os.replace(temp_path, region_path)
        finally:
            if os.path.exists(temp_path):
                os.unlink(temp_path)


def parse_args():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--min-x", type=int, required=True)
    parser.add_argument("--max-x", type=int, required=True)
    parser.add_argument("--min-z", type=int, required=True)
    parser.add_argument("--max-z", type=int, required=True)
    parser.add_argument("--max-changes", type=int, default=48)
    parser.add_argument("--restore-framed", action="store_true",
                        help="restore framed slopes in the window from camo")
    parser.add_argument("--apply", action="store_true")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if args.min_x > args.max_x or args.min_z > args.max_z:
        raise SystemExit("invalid bounds")
    # One-block halo is needed for neighbour comparison but is never modified.
    load_min_x, load_max_x = args.min_x - 1, args.max_x + 1
    load_min_z, load_max_z = args.min_z - 1, args.max_z + 1
    chunks, originals, region_data = load_chunks(
        args.world, load_min_x, load_max_x, load_min_z, load_max_z)
    if args.restore_framed:
        changed, restored = restore_framed_slopes(
            chunks, args.min_x, args.max_x, args.min_z, args.max_z)
        if not changed:
            raise SystemExit("nothing to restore")
        if not args.apply:
            print(f"DRY_RUN_ONLY would_restore={restored}")
            return 0
        rewrite_regions(args.world, chunks, originals, region_data, changed)
        print(f"RESTORED region_files={len({originals[key][0] for key in changed})} "
              f"chunks={len(changed)} blocks={restored}")
        return 0
    _, columns, framed, _, block_entity_columns, _ = build_view(
        chunks, load_min_x, load_max_x, load_min_z, load_max_z)
    candidates, total, surfaces = find_candidates(
        columns, framed, block_entity_columns, args.min_x, args.max_x,
        args.min_z, args.max_z, args.max_changes)
    print(f"loaded_chunks={len(chunks)} surface_columns={len(surfaces)}")
    print(f"eligible_slope_cells={total} selected={len(candidates)}")
    print("selected:")
    for _, x, z, y, material, facing in candidates:
        print(f"  {x} {y} {z} camo={material} facing={facing}")
    print("materials:", dict(Counter(item[4] for item in candidates)))
    print("directions:", dict(Counter(item[5] for item in candidates)))
    if not args.apply:
        print("DRY_RUN_ONLY")
        return 0
    if not candidates:
        raise SystemExit("nothing to apply")
    changed = apply_to_chunks(chunks, candidates)
    rewrite_regions(args.world, chunks, originals, region_data, changed)
    print(f"APPLIED region_files={len({originals[key][0] for key in changed})} "
          f"chunks={len(changed)} blocks={sum(len(value) for value in changed.values())}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
