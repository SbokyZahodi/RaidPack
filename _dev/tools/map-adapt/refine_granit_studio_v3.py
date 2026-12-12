"""Pass 3 surgical visual fix for the last 3 P0 items in Granit:

1. North Warehouse: replace 30 legacy black_wool ceiling lumps at Y=78 with coffered
   concrete/slabs + add west-wall shelving & cargo stacks so the room feels stocked.
2. Diesel Room: replace the legacy bright-white iron_block breaker panel at
   X=-5452, Y=68..69, Z=2074..2076 with dark Soviet industrial switchboard panels.
3. Radio Room: replace jarring pure-white sfz_wenjiangui cabinets & bright white
   zhi_zhang floor blob with weathered military steel cabinets & aged newspapers.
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

GRANIT_BOUNDS = (-5500, -5445, 65, 84, 2066, 2208)


def build_granit_v3(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, GRANIT_BOUNDS)
    wb.scan_existing_props(*GRANIT_BOUNDS)

    # 1. North Warehouse: remove legacy black_wool ceiling lumps at Y=78 + enrich storage
    for x in range(-5495, -5480):
        for z in range(2106, 2122):
            if wb.name((x, 78, z)) == "minecraft:black_wool":
                wb.set_block(x, 78, z, "smooth_stone_slab", type="top")
    # Populate west wall gap & center-west with warehouse racks/crates
    wb.place_prop("sfz_huowujia", (-5494, 73, 2117), "east",
                  role="Западный складской стеллаж", group="Склад: западный ряд")
    wb.place_prop("sfz_cangkuxiangzi", (-5492, 73, 2116), "east",
                  role="Складской ящик у стеллажа", group="Склад: западный ряд")
    wb.place_prop("sfz_cangkuxiangzi", (-5487, 73, 2113), "west",
                  role="Складской ящик в партии", group="Склад: центральный ряд")

    # 2. Diesel Room: replace legacy bright iron_block breaker wall at X=-5452, Y=68..69, Z=2074..2076
    wb.set_block(-5452, 68, 2074, "light_gray_glazed_terracotta", facing="west")
    wb.set_block(-5452, 69, 2074, "white_glazed_terracotta", facing="west")
    wb.set_block(-5452, 68, 2075, "nether_bricks")
    wb.set_block(-5452, 69, 2075, "black_terracotta")  # Burnt contact scorch!
    wb.set_block(-5452, 68, 2076, "white_glazed_terracotta", facing="west")
    wb.set_block(-5452, 69, 2076, "light_gray_glazed_terracotta", facing="west")

    # 3. Radio Room: replace jarring pure-white sfz_wenjiangui & bright zhi_zhang paper blob
    wb.remove_zcraft_prop((-5452, 67, 2109))
    wb.remove_zcraft_prop((-5452, 67, 2112))
    wb.place_prop("sfz_huangsetiepigui_2", (-5452, 67, 2109), "west",
                  role="Архивный металлический шкаф узла связи", group="Узел связи: архив")
    wb.place_prop("sfz_huangsetiepigui_2", (-5452, 67, 2112), "west",
                  role="Архивный металлический шкаф узла связи", group="Узел связи: архив")
    wb.remove_zcraft_prop((-5458, 67, 2112))
    wb.place_prop("sfz_sanluodebaozhi", (-5458, 67, 2112), "south",
                  role="Рассыпанные сводки связи на полу", group="Узел связи: следы эвакуации")

    wb.notes.append("Pass 3 surgical polish fixing the final 3 P0 visual findings.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_granit_v3,
        apply=args.apply,
        backup_prefix="projecty-granit-studio-v3-",
        description="Pass 3 surgical Visual QA fix for Complex Granit",
    )


if __name__ == "__main__":
    main()
