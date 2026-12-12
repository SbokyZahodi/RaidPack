"""Remove all 4 vanilla wooden wall signs placed during the Granit studio overhaul."""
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

SIGN_POSITIONS = [
    (-5497, 75, 2126),  # Vault
    (-5479, 69, 2069),  # Lower Corridor / Bulkhead
    (-5469, 69, 2106),  # Lower Corridor junction
    (-5469, 74, 2197),  # Courtyard gatepost
]


def build_remove_signs(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, GRANIT_BOUNDS)
    for pos in SIGN_POSITIONS:
        if "sign" in wb.name(pos):
            wb.set_block(*pos, "air")
    wb.notes.append("Removed all 4 vanilla wooden wall signs placed in Granit.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_remove_signs,
        apply=args.apply,
        backup_prefix="projecty-granit-no-signs-",
        description="Remove vanilla wooden wall signs from Granit",
    )


if __name__ == "__main__":
    main()
