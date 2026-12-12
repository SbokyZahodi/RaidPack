"""Move the 4 floating Lower Corridor deng_1 ceiling lamps from Y=72 up to Y=73 flush against the Y=74 ceiling."""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[1] / "map-studio"
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from arch_kit import StudioWorkbench, commit_workbench  # noqa: E402
from dress_agroprom import AIR, WorldView  # noqa: E402

CORRIDOR_BOUNDS = (-5481, -5467, 71, 75, 2070, 2110)
LAMP_ZS = (2075, 2085, 2095, 2105)


def build_fix_lamps(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, CORRIDOR_BOUNDS)
    wb.scan_existing_props(*CORRIDOR_BOUNDS)
    for z in LAMP_ZS:
        wb.remove_zcraft_prop((-5474, 72, z))
        # Verify solid ceiling block directly above Y=73 before placing
        assert wb.name((-5474, 74, z)) not in AIR, f"No solid ceiling at (-5474, 74, {z})"
        ok = wb.place_prop(
            "deng_1", (-5474, 73, z), "south",
            role="Коридорный светильник (прижат к потолку Y74)",
            group="Нижний коридор",
            allow_floating=True,
        )
        assert ok, f"Failed to place lamp at (-5474, 73, {z})"
    wb.notes.append("Raised 4 Lower Corridor deng_1 lamps from Y=72 to Y=73 flush with the Y=74 ceiling.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_fix_lamps,
        apply=args.apply,
        backup_prefix="projecty-granit-fix-lamps-",
        description="Raise 4 floating Lower Corridor ceiling lamps flush to Y=74 ceiling",
    )


if __name__ == "__main__":
    main()
