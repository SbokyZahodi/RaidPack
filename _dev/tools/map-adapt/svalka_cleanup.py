"""Remove the leftover material of the old Svalka builds inside the POI areas.

The first rebuild replaced six vehicle footprints, but the rest of the old
scatter - the flat coloured patches, the ore patches, the treasure blocks and
the framed corner rings - is still on the ground and still breaks the
silhouette of the location.  This tool clears exactly that material and
leaves natural terrain, roads, the terrain smoothing and everything the
rebuild wrote untouched.

The cells written by the rebuild are protected by the block journal of the
build backup, so the new structures can never be removed by mistake.

Usage:
    py -3.13 svalka_cleanup.py --world <path> --journal <journal.json.gz> [--apply]
"""

from __future__ import annotations

import argparse
import gzip
import json
import os
import shutil
import sys
import tempfile
import time
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as terrain
import smooth_surface as smooth_surface
from nbtlib import get, get_list

NATURAL = {"minecraft:" + name for name in terrain.NATURAL}

INSTANCE = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft"
WORLD = INSTANCE / "saves/projecty-world"
BACKUPS = Path(__file__).resolve().parents[2] / "backups"

# The palette of the damaged builds.  Everything else is kept.
JUNK = {
    "minecraft:blue_terracotta", "minecraft:magenta_terracotta",
    "minecraft:light_blue_terracotta", "minecraft:light_gray_terracotta",
    "minecraft:green_terracotta", "minecraft:yellow_terracotta",
    "minecraft:white_terracotta", "minecraft:cyan_terracotta",
    "minecraft:red_terracotta", "minecraft:orange_terracotta",
    "minecraft:brown_terracotta", "minecraft:purple_terracotta",
    "minecraft:lime_terracotta",
    "minecraft:light_blue_wool", "minecraft:gray_wool", "minecraft:light_gray_wool",
    "minecraft:black_wool", "minecraft:white_wool", "minecraft:blue_wool",
    "minecraft:cyan_wool", "minecraft:pink_wool", "minecraft:yellow_wool",
    "minecraft:green_wool", "minecraft:lime_wool", "minecraft:brown_wool",
    "minecraft:red_wool",
    "minecraft:nether_bricks", "minecraft:nether_brick_fence",
    "minecraft:nether_brick_stairs", "minecraft:nether_brick_slab",
    "minecraft:redstone_block", "minecraft:emerald_block", "minecraft:gold_block",
    "minecraft:diamond_block", "minecraft:iron_ore", "minecraft:coal_ore",
    "minecraft:lapis_ore", "minecraft:emerald_ore", "minecraft:nether_quartz_ore",
    "minecraft:quartz_ore", "minecraft:bedrock", "minecraft:melon",
    "minecraft:red_mushroom_block", "minecraft:sponge", "minecraft:obsidian",
    "minecraft:quartz_block", "minecraft:chiseled_quartz_block",
    "minecraft:quartz_slab", "minecraft:netherrack", "minecraft:soul_sand",
    "minecraft:magma_block", "minecraft:glowstone", "minecraft:cobweb",
    "minecraft:hay_block", "minecraft:magenta_carpet", "minecraft:tripwire",
    "minecraft:oak_planks", "minecraft:oak_slab", "minecraft:birch_planks",
    "minecraft:birch_slab", "minecraft:oak_fence", "minecraft:chiseled_bookshelf",
    "minecraft:stone_brick_slab", "minecraft:stone_brick_stairs",
    "minecraft:brick_slab", "minecraft:red_mushroom_block",
    "minecraft:lodestone", "minecraft:basalt", "minecraft:blackstone",
    "minecraft:bubble_column",
}

# Areas of the location where the old material is cleared.
AREAS = [
    ("vehicles", -3810, 2358, -3736, 2506),
    ("tanks", -4072, 2044, -4014, 2078),
    ("hangar", -4304, 2257, -4258, 2273),
    ("market", -4472, 1932, -4398, 2024),
    ("scrap", -4316, 2478, -4236, 2566),
    ("junction", -4096, 2600, -4044, 2644),
]

# Structures of the rebuild that are made of the old palette and must stay:
# the two storage tanks are solid nether brick cylinders.
PROTECT = [
    (-4066, 2050, -4044, 2072),
    (-4041, 2050, -4019, 2072),
]

# In the vehicle graveyard the old pod bases are flattened into a gravel yard
# instead of being left as grey rectangles on the ground.
FLATTEN = {
    "vehicles": {"minecraft:cobblestone", "minecraft:mossy_cobblestone"},
}
FLATTEN_BLOCK = "minecraft:gravel"


def load_journal(path):
    with gzip.open(path, "rt", encoding="utf-8") as handle:
        return json.load(handle)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", default=str(WORLD))
    parser.add_argument("--journal", required=True)
    parser.add_argument("--backup", default=str(BACKUPS))
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    world = Path(args.world)
    journal = load_journal(args.journal)
    protected = {tuple(record["pos"]) for record in journal}
    print("protected cells", len(protected))

    edits = {}
    removed = Counter()
    per_area = Counter()
    for name, x0, z0, x1, z1 in AREAS:
        chunks, originals, regions = terrain.load_chunks(str(world), x0, x1, z0, z1)
        # natural ground of every column: only material above it may be cleared
        ground = {}
        for (cx, cz), root in chunks.items():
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
                    block_name = terrain.name(palette[palette_index])
                    if block_name not in NATURAL:
                        continue
                    x = cx * 16 + (index & 15)
                    z = cz * 16 + ((index >> 4) & 15)
                    if not (x0 <= x <= x1 and z0 <= z <= z1):
                        continue
                    y = section_y * 16 + ((index >> 8) & 15)
                    key = (x, z)
                    if y > ground.get(key, -1000):
                        ground[key] = y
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
                ids = (terrain.unpack(data, terrain.bits_for(len(palette)))
                       if data is not None else [0] * 4096)
                for index, palette_index in enumerate(ids):
                    if palette_index >= len(palette):
                        continue
                    entry = palette[palette_index]
                    block_name = terrain.name(entry)
                    if block_name in terrain.AIR:
                        continue
                    x = cx * 16 + (index & 15)
                    z = cz * 16 + ((index >> 4) & 15)
                    if not (x0 <= x <= x1 and z0 <= z <= z1):
                        continue
                    y = section_y * 16 + ((index >> 8) & 15)
                    if (x, y, z) in protected:
                        continue
                    if y <= ground.get((x, z), -1000):
                        continue
                    if any(px0 <= x <= px1 and pz0 <= z <= pz1
                           for px0, pz0, px1, pz1 in PROTECT):
                        continue
                    if block_name.startswith("framedblocks:"):
                        entity = entities.get((x, y, z), {})
                        camo = entity.get("camo")
                        camo_inner = camo[1] if camo else {}
                        camo_state = get(camo_inner, "state", {}) or {}
                        material = get(camo_state, "Name", "")
                        if material in JUNK:
                            edits[(x, y, z)] = {"Name": (8, "minecraft:air")}
                            removed["framed:" + block_name] += 1
                            per_area[name] += 1
                        continue
                    if block_name in JUNK:
                        if y > ground.get((x, z), -1000):
                            edits[(x, y, z)] = {"Name": (8, "minecraft:air")}
                        else:
                            # the junk sits in the ground itself: keep the
                            # column solid and make it part of the yard
                            edits[(x, y, z)] = {"Name": (8, FLATTEN_BLOCK)}
                        removed[block_name] += 1
                        per_area[name] += 1
                    elif block_name in FLATTEN.get(name, ()):
                        edits[(x, y, z)] = {"Name": (8, FLATTEN_BLOCK)}
                        removed["flatten:" + block_name] += 1
                        per_area[name] += 1
        del chunks
    print("cells to clear", len(edits))
    print("per area", dict(per_area))
    for name, count in removed.most_common(30):
        print(f"  {count:6d}  {name}")
    if not args.apply:
        print("DRY_RUN")
        return 0

    import msvcrt
    with (world / "session.lock").open("r+b") as lock:
        locked = False
        for _attempt in range(10):
            try:
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                locked = True
                break
            except PermissionError:
                time.sleep(1)
        if not locked:
            raise SystemExit("Another process holds the world session lock")
        try:
            changes = defaultdict(set)
            for pos in edits:
                changes[(pos[0] // 16, pos[2] // 16)].add(pos)
            staged = {}
            for path, data in regions.items() if False else []:
                pass
            paths = set()
            for (cx, cz) in changes:
                paths.add(world / "region" / f"r.{cx // 32}.{cz // 32}.mca")
            for path in sorted(paths):
                source = path.read_bytes()
                out = bytearray(source)
                for (cx, cz), positions in changes.items():
                    if (cx // 32, cz // 32) != (int(path.name.split(".")[1]),
                                                  int(path.name.split(".")[2])):
                        continue
                    entry = terrain.read_chunk_from_region(source, cx, cz)
                    if entry is None:
                        continue
                    from nbtlib import read_nbt, write_nbt
                    root_name, root = read_nbt(entry[0])
                    for section in get_list(root, "sections"):
                        section_y = get(section, "Y", 0)
                        block_states = get(section, "block_states")
                        if not block_states:
                            continue
                        palette = get_list(block_states, "palette")
                        data = get(block_states, "data")
                        ids = (terrain.unpack(data, terrain.bits_for(len(palette)))
                               if data is not None else [0] * 4096)
                        touched = False
                        for pos in positions:
                            if pos[1] // 16 != section_y:
                                continue
                            index = ((pos[1] & 15) * 256 + (pos[2] & 15) * 16
                                     + (pos[0] & 15))
                            ids[index] = 0
                            touched = True
                        if touched:
                            from nbtlib import set_value
                            set_value(block_states, "data", 12,
                                      terrain.pack(ids, terrain.bits_for(len(palette))))
                    entities = [be for be in get_list(root, "block_entities")
                                if tuple(get(be, k) for k in ("x", "y", "z")) not in changes[(cx, cz)]]
                    from nbtlib import set_value
                    set_value(root, "block_entities", 9, (10, entities))
                    set_value(root, "isLightOn", 1, 0)
                    root.pop("Heightmaps", None)
                    for section in get_list(root, "sections"):
                        section.pop("BlockLight", None)
                        section.pop("SkyLight", None)
                    payload = __import__("zlib").compress(write_nbt(root_name, root), 6)
                    import struct
                    blob = struct.pack(">I", len(payload) + 1) + b"\x02" + payload
                    chunk_index = terrain.chunk_index(cx, cz)
                    old_offset = int.from_bytes(out[chunk_index * 4:chunk_index * 4 + 3], "big")
                    old_sectors = out[chunk_index * 4 + 3]
                    needed = (len(blob) + 4095) // 4096
                    if needed <= old_sectors:
                        offset, count = old_offset, old_sectors
                    else:
                        offset, count = len(out) // 4096, needed
                        out.extend(b"\x00" * (count * 4096))
                    out[offset * 4096:(offset + count) * 4096] = blob.ljust(count * 4096, b"\x00")
                    out[chunk_index * 4:chunk_index * 4 + 4] = (offset << 8 | count).to_bytes(4, "big")
                    out[4096 + chunk_index * 4:4100 + chunk_index * 4] = int(time.time()).to_bytes(4, "big")
                staged[path] = bytes(out)
            stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
            backup = Path(args.backup) / ("svalka-cleanup-" + stamp)
            (backup / "region").mkdir(parents=True)
            for path, data in staged.items():
                shutil.copy2(path, backup / "region" / path.name)
                handle, temp = tempfile.mkstemp(prefix=".svalka-", suffix=".mca.tmp",
                                                 dir=path.parent)
                os.close(handle)
                with open(temp, "wb") as stream:
                    stream.write(data)
                os.replace(temp, path)
            report = {"cells": len(edits), "removed": dict(removed),
                      "backup": str(backup),
                      "region_files": [str(p) for p in staged]}
            (backup / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
            print("APPLIED", json.dumps(report["cells"]), "cells,", len(staged), "regions")
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
