"""Remove all 6 vanilla minecraft:barrel blocks placed during Granit studio passes.

Replaces them with clean ZCraft document/briefcase props or air, keeping zero
vanilla barrels anywhere in Granit. Dry-run by default; --apply writes safely.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[1] / "map-studio"
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from arch_kit import StudioWorkbench, commit_workbench  # noqa: E402
from dress_agroprom import WorldView  # noqa: E402

GRANIT_BOUNDS = (-5516, -5445, 65, 84, 2066, 2208)

BARREL_POSITIONS = [
    (-5481, 73, 2125),  # Armory
    (-5461, 67, 2079),  # Diesel
    (-5458, 67, 2118),  # Radio
    (-5482, 67, 2085),  # Quarters
    (-5457, 73, 2194),  # Courtyard KPP
    (-5503, 73, 2134),  # Vault
]


def build_remove_barrels(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, GRANIT_BOUNDS)
    wb.scan_existing_props(*GRANIT_BOUNDS)
    for pos in BARREL_POSITIONS:
        if wb.name(pos) == "minecraft:barrel":
            wb.set_block(*pos, "air")
    # Place clean atmospheric ZCraft briefcase/documents on a couple of freed spots (no vanilla barrels!)
    wb.place_prop("sfz_gongwenbao", (-5503, 73, 2134), "north",
                  role="Портфель описи спецхранилища", group="Спецхранилище: опись")
    wb.place_prop("sfz_wenjian_33", (-5457, 73, 2194), "north",
                  role="Документы караульного поста", group="Двор: КПП")
    wb.notes.append("Removed all 6 vanilla minecraft:barrel blocks from Granit per user preference.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_remove_barrels,
        apply=args.apply,
        backup_prefix="projecty-granit-no-barrels-",
        description="Remove vanilla minecraft:barrel blocks from Granit",
    )


if __name__ == "__main__":
    main()
