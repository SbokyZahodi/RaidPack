"""Audit every FramedBlock in a window of an existing 1.20.1 world.

Reports data-level defects that break the visual of a build:

* missing or duplicated block entities at one position;
* block entities left behind under a FramedBlock (for example a chest that
  was overwritten - the container is then unreachable and the game may crash);
* block states without the properties the block requires;
* collapsible blocks whose corner offsets fall outside 0..16;
* a FramedBlock standing where a loot container is expected.

Read-only.  Usage:
    py -3.13 svalka_framed_audit.py --world <path> --x0 -4649 --z0 1855 --x1 -3559 --z1 2705
"""

from __future__ import annotations

import argparse
import os
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import smooth_terrain as st  # noqa: E402
from nbtlib import get, get_list  # noqa: E402

CONTAINER_IDS = {
    "minecraft:chest", "minecraft:trapped_chest", "minecraft:barrel",
    "minecraft:hopper", "minecraft:dispenser", "minecraft:dropper",
    "minecraft:furnace", "minecraft:blast_furnace", "minecraft:smoker",
    "minecraft:brewing_stand", "minecraft:ender_chest",
}

REQUIRED_PROPERTIES = {
    "framedblocks:framed_slope": ("facing", "type"),
    "framedblocks:framed_corner_slope": ("facing", "type"),
    "framedblocks:framed_inner_corner_slope": ("facing", "type"),
    "framedblocks:framed_sloped_stairs": ("facing", "type"),
    "framedblocks:framed_stairs": ("facing",),
    "framedblocks:framed_fence": ("facing",),
    "framedblocks:framed_gate": ("facing",),
    "framedblocks:framed_ladder": ("facing",),
    "framedblocks:framed_post": (),
    "framedblocks:framed_collapsible_block": ("face",),
    "framedblocks:framed_tile": (),
    "framedblocks:framed_rod": ("facing",),
}

VALID_TYPES = {"top", "bottom", "left", "right"}
VALID_FACING = {"north", "south", "east", "west"}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", required=True)
    parser.add_argument("--x0", type=int, required=True)
    parser.add_argument("--z0", type=int, required=True)
    parser.add_argument("--x1", type=int, required=True)
    parser.add_argument("--z1", type=int, required=True)
    parser.add_argument("--report")
    args = parser.parse_args()

    chunks, _, _ = st.load_chunks(args.world, args.x0, args.x1, args.z0, args.z1)
    block_states = {}
    entities = defaultdict(list)
    for (cx, cz), root in chunks.items():
        for be in get_list(root, "block_entities"):
            entities[(get(be, "x", 0), get(be, "y", 0), get(be, "z", 0))].append(be)
        for section in get_list(root, "sections"):
            section_y = get(section, "Y", 0)
            block_states_section = get(section, "block_states")
            if not block_states_section:
                continue
            palette = get_list(block_states_section, "palette")
            data = get(block_states_section, "data")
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
                block_states[(x, y, z)] = (block_name, palette[palette_index])

    issues = defaultdict(list)
    framed_count = Counter()

    for position, (block_name, state) in block_states.items():
        if not block_name.startswith("framedblocks:"):
            continue
        framed_count[block_name] += 1
        bes = entities.get(position, [])
        if not bes:
            issues["missing_block_entity"].append(position)
            continue
        if len(bes) > 1:
            issues["duplicate_block_entities"].append((position, [get(b, "id") for b in bes]))
        be = bes[0]
        props = get(state, "Properties") or {}
        required = REQUIRED_PROPERTIES.get(block_name)
        if required is not None:
            for key in required:
                if key not in props:
                    issues["missing_state_property"].append((position, block_name, key))
        facing = get(props, "facing")
        if facing is not None and facing not in VALID_FACING:
            issues["invalid_facing"].append((position, block_name, facing))
        slope_type = get(props, "type")
        if slope_type is not None and slope_type not in VALID_TYPES:
            issues["invalid_type"].append((position, block_name, slope_type))
        camo = get(be, "camo")
        if camo is None:
            issues["missing_camo"].append((position, block_name))
            continue
        if get(camo, "type") != "framedblocks:block":
            issues["unexpected_camo_type"].append((position, block_name, get(camo, "type")))
        camo_state = get(camo, "state") or {}
        if "Name" not in camo_state:
            issues["camo_without_name"].append((position, block_name))
        if block_name == "framedblocks:framed_collapsible_block":
            offsets = get(be, "offsets")
            if offsets is None:
                issues["collapsible_without_offsets"].append(position)
            else:
                values = offsets[1] if isinstance(offsets, tuple) else offsets
                bad = [v for v in values if not (0 <= v <= 16)]
                if bad:
                    issues["collapsible_bad_offsets"].append((position, bad))
        # A container block entity hidden under a FramedBlock.
        for other in bes[1:]:
            if get(other, "id") in CONTAINER_IDS:
                issues["container_under_framed"].append((position, get(other, "id")))

    # Loot containers that lost their block: a chest block with no block entity.
    for position, (block_name, _) in block_states.items():
        if st.path_name(block_name) in ("chest", "trapped_chest", "barrel"):
            if not entities.get(position):
                issues["container_without_block_entity"].append((position, block_name))

    print(f"framed_blocks={sum(framed_count.values())}")
    for name, count in framed_count.most_common():
        print(f"  {name}: {count}")
    print("--- issues ---")
    total = 0
    for key in sorted(issues):
        items = issues[key]
        total += len(items)
        print(f"{key}: {len(items)}")
        for item in items[:12]:
            print("   ", item)
        if len(items) > 12:
            print(f"    ... {len(items) - 12} more")
    print("total issues", total)

    if args.report:
        import json
        with open(args.report, "w", encoding="utf-8") as handle:
            json.dump({key: [list(item) if isinstance(item, tuple) else item
                             for item in value] for key, value in issues.items()},
                      handle, indent=1)
        print("wrote", args.report)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
