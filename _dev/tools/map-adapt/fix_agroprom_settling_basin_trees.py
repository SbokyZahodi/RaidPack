"""Ground all 8 floating trees around the reworked Agroprom NII Chemical Settling Basin.

When the perimeter terrain around anomaly_zone_kissel was Laplace-blended (and earlier cleared up to Y=82),
7 oak_log pine trunks and 1 massive 2x2 spruce_wood tree on the northern and eastern hillsides were left
hovering 1-11m above the lowered meadow.

This script surgically roots every one of those 8 trees cleanly into the current terrain:
  - Extends all 7 oak_log pine trunks straight down into the sloped terrain/dirt (zero sub-block gap).
  - Removes the floating Y=76..77 root-pad wings of Spruce A (-5251..-5249, 2396..2399), extends its
    2x2 spruce_wood core trunk solidly into Y=71..78, and rebuilds a grounded root-flare collar at Y=72..73.
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, WORLD_DEFAULT, commit_workbench  # noqa: E402
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet  # noqa: E402
from map_verify import print_verify_summary  # noqa: E402
from scene_assets import AssetLibrary, PlanOverlay  # noqa: E402

BOUNDS = (-5356, -5235, 65, 108, 2372, 2408)
VERIFY_BBOX = (-5354, -5237, 68, 86, 2373, 2405)

NON_GROUND = set(AIR) | {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:vine",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves", "minecraft:dark_oak_leaves",
    "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log", "minecraft:spruce_wood",
}

OAK_TRUNKS = (
    (-5352, 2391),
    (-5340, 2386),
    (-5322, 2377),
    (-5304, 2375),
    (-5272, 2388),
    (-5272, 2380),
    (-5268, 2377),
    (-5266, 2396),
    (-5264, 2392),
    (-5258, 2384),
)


def _set_force(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props):
    wb.put((x, y, z), state(mat, **props), force=True)


def build_tree_grounding(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)
    ov = PlanOverlay(view)

    # 1. Extend all 7 floating oak_log pine trunks down into the current terrain (buried 1m below surface)
    extended_blocks = 0
    for (tx, tz) in OAK_TRUNKS:
        y_bot = None
        for y in range(66, 100):
            if ov.name((tx, y, tz)) == "minecraft:oak_log":
                y_bot = y
                break
        if y_bot is None:
            continue
        gy = y_bot - 1
        while gy > 60 and ov.name((tx, gy, tz)) in NON_GROUND:
            gy -= 1
        # Extend oak_log through any air gap AND through sloped framed_collapsible_block right beneath y_bot
        _set_force(wb, tx, gy - 1, tz, "dirt")
        for y in range(gy, y_bot):
            if ov.name((tx, y, tz)) != "minecraft:oak_log":
                _set_force(wb, tx, y, tz, "oak_log", axis="y")
                extended_blocks += 1

    # 2. Ground massive 2x2 Spruce A (-5251..-5249, 2396..2399) cleanly onto the Y=72 hillside
    #    (a) Remove floating root-pad wing blocks at Y=75..77 outside the 2x2 core trunk
    core_cols = {(-5250, 2397), (-5250, 2398), (-5249, 2397), (-5249, 2398)}
    for x in range(-5253, -5247):
        for z in range(2395, 2401):
            if (x, z) in core_cols:
                continue
            for y in range(74, 78):
                if ov.name((x, y, z)) == "minecraft:spruce_wood":
                    wb.allow_protected.add((x, y, z))
                    _set_force(wb, x, y, z, "air")

    #    (b) Extend the 2x2 core trunk solidly from Y=71 (buried in dirt) up to Y=78
    for (cx, cz) in sorted(core_cols):
        _set_force(wb, cx, 70, cz, "dirt")
        for y in range(71, 79):
            if ov.name((cx, y, cz)) != "minecraft:spruce_wood":
                _set_force(wb, cx, y, cz, "spruce_wood", axis="y")
                extended_blocks += 1

    #    (c) Rebuild a natural grounded root-flare collar at Y=72..73 matching neighboring Spruce B
    root_flares = (
        (-5251, 2397, 1),
        (-5251, 2398, 2),
        (-5250, 2396, 1),
        (-5250, 2399, 2),
        (-5249, 2396, 1),
        (-5249, 2399, 1),
        (-5248, 2397, 1),
        (-5248, 2398, 1),
    )
    for (rx, rz, rh) in root_flares:
        _set_force(wb, rx, 71, rz, "dirt")
        for dy in range(rh):
            _set_force(wb, rx, 72 + dy, rz, "spruce_wood", axis="y")
            extended_blocks += 1

    # 3. Ground the partially floating west root ring of the adjacent east-slope spruce
    #    (X[-5246..-5240], Z[2398..2402], Y=75..77 where Laplace blend lowered terrain to Y=73)
    for x in range(-5246, -5239):
        for z in range(2398, 2403):
            for y in (75, 77):
                if ov.name((x, y, z)) != "minecraft:spruce_wood":
                    continue
                if ov.name((x, y - 1, z)) not in AIR:
                    continue
                # Find terrain height directly below
                gy = y - 1
                while gy > 68 and ov.name((x, gy, z)) in NON_GROUND:
                    gy -= 1
                if y - gy <= 4:
                    above = ov.name((x, y + 1, z))
                    if above in AIR and y == 75:
                        # 1-block-tall floating root arm -> drop flush onto sloped terrain at gy
                        wb.allow_protected.add((x, y, z))
                        _set_force(wb, x, y, z, "air")
                        _set_force(wb, x, gy - 1, z, "dirt")
                        _set_force(wb, x, gy, z, "spruce_wood", axis="y")
                        extended_blocks += 1
                    elif above in AIR and y == 77 and x == -5243 and z == 2402:
                        # Floating 1-block spur above lowered FRAMED slope
                        wb.allow_protected.add((x, y, z))
                        _set_force(wb, x, y, z, "air")
                    else:
                        # Load-bearing trunk/branch column -> extend down into dirt at gy
                        _set_force(wb, x, gy - 1, z, "dirt")
                        for fy in range(gy, y):
                            _set_force(wb, x, fy, z, "spruce_wood", axis="y")
                            extended_blocks += 1

    # 4. Ground remaining sub-block / 1-block floating roots on East Spruce (#16) and Spruce E4 (#17)
    east_spruce_roots = (
        # Comp #16 (Y=73 roots over Y=72 AIR or sloped FRAMED)
        (-5242, 73, 2394),
        (-5241, 73, 2394),
        (-5240, 73, 2395),
        (-5240, 73, 2396),
        (-5239, 73, 2396),
        (-5238, 73, 2394),
        (-5238, 73, 2395),
        # Comp #17 / E4 (Y=75 roots over Y=74 sloped FRAMED)
        (-5244, 75, 2401),
        (-5244, 75, 2402),
        (-5244, 75, 2403),
        (-5243, 75, 2400),
        (-5243, 75, 2401),
        (-5242, 75, 2401),
    )
    for (rx, ry, rz) in east_spruce_roots:
        if ov.name((rx, ry, rz)) != "minecraft:spruce_wood":
            continue
        # Extend downward through AIR and sloped framed_collapsible_block into solid earth
        y = ry - 1
        while y >= 69 and (ov.name((rx, y, rz)) in AIR or ov.name((rx, y, rz)) == "framedblocks:framed_collapsible_block"):
            _set_force(wb, rx, y, rz, "spruce_wood", axis="y")
            extended_blocks += 1
            y -= 1
        _set_force(wb, rx, y, rz, "dirt")

    wb.features["trees_grounded"] = len(OAK_TRUNKS) + 3
    wb.features["trunk_blocks_added"] = extended_blocks
    return wb


def render_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=15)

    shots = [
        {"eye": (-5254.0, 74.5, 2410.0), "target": (-5261.0, 77.0, 2394.0), "fov": 78.0, "label": "1. User View: East Hill Looking NW (Spruce A + 2 Tall Pines)"},
        {"eye": (-5268.0, 74.0, 2406.0), "target": (-5261.0, 75.5, 2394.0), "fov": 78.0, "label": "2. Close-Up: Two East Pines (-5266,2396 & -5264,2392) + Spruce A"},
        {"eye": (-5260.0, 74.5, 2395.0), "target": (-5249.5, 75.0, 2397.5), "fov": 75.0, "label": "3. Close-Up: Spruce A Grounded 2x2 Base & Root Flares"},
        {"eye": (-5279.0, 75.0, 2393.0), "target": (-5267.0, 75.0, 2385.0), "fov": 75.0, "label": "4. NE Pines (-5272,2388 / -5272,2380 / -5258,2384)"},
        {"eye": (-5332.0, 76.5, 2394.0), "target": (-5335.0, 76.5, 2382.0), "fov": 75.0, "label": "5. NW & N Pines (-5340,2386 & -5322,2377)"},
        {"eye": (-5258.0, 88.0, 2418.0), "target": (-5264.0, 75.0, 2391.0), "fov": 70.0, "label": "6. Elevated Overview of East & North Tree Line"},
    ]
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(ov, hd_assets, (-5348, -5244, 67, 94, 2372, 2408))
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "settling_basin_trees_fixed.png"
        make_contact_sheet(imgs, cols=2, title="Agroprom NII Settling Basin — Grounded Perimeter Trees").save(sheet_p)

    return {"verify": rep, "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_tree_grounding(view)
        try:
            res = render_preview(wb, args.preview)
            print("PREVIEW_DONE", json.dumps({
                "status": res["verify"]["status"],
                "errors": res["verify"]["counts"]["errors"],
                "warnings": res["verify"]["counts"]["warnings"],
                "cells_changed": len(wb.edits),
                "features": dict(wb.features),
                "sheet": res["sheet"],
            }, ensure_ascii=False))
        finally:
            wb.close()
        return

    commit_workbench(
        build_tree_grounding,
        apply=args.apply,
        backup_prefix="agroprom-basin-trees-",
        world_path=args.world,
        description="Ground all 8 floating perimeter trees around Agroprom NII Settling Basin",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
