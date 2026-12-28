"""Restore the erased Agroprom SE road past the Thermal Sinkhole (anomaly_zone_steam).

When rework_agroprom_thermal_rift.py rebuilt the flat outer meadow inside X[-5186..-5078], Z[2548..2648],
it overwrote ~500 cells of the diagonal SE road running from (-5136, 2650) -> (-5112, 2630) -> (-5078, 2618)
with grass_block.

This script restores the EXACT original 100% HD road materials (cobblestone, mossy_cobblestone, gravel,
stone, coarse_dirt, dirt) from the untouched pre-thermal-rift snapshot (20261222-141901-agroprom-kissel-seams)
directly onto the current smooth single-layer FramedBlocks surface (preserving 0.00m seamless heights!)
and clears any grass/dead_bush sitting on the restored road.
"""
from __future__ import annotations

import argparse
import json
import math
import os
import sys
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import (  # noqa: E402
    StudioWorkbench,
    WORLD_DEFAULT,
    commit_workbench,
    make_collapsible_be,
    make_collapsible_state,
)
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet  # noqa: E402
from map_verify import print_verify_summary  # noqa: E402
from scene_assets import AssetLibrary, PlanOverlay  # noqa: E402

ORIG_SNAPSHOT = (
    Path(os.environ["APPDATA"])
    / "PrismLauncher/instances/Project Y - TaCZ/minecraft/projecty/template-backups/20261222-141901-agroprom-kissel-seams/projecty-world"
)

BOUNDS = (-5154, -5074, 62, 82, 2610, 2654)
VERIFY_BBOX = (-5150, -5076, 64, 80, 2612, 2652)

ROAD_POLYLINE = (
    (-5136.0, 2650.0),
    (-5124.0, 2638.0),
    (-5112.0, 2630.0),
    (-5096.0, 2624.0),
    (-5076.0, 2618.0),
)

ROAD_MATS = frozenset({
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:gravel",
    "minecraft:stone",
    "minecraft:coarse_dirt",
    "minecraft:dirt",
})

NON_SURFACE = set(AIR) | {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:vine",
    "minecraft:spruce_leaves", "minecraft:oak_leaves", "minecraft:birch_leaves",
    "minecraft:oak_log", "minecraft:spruce_log", "minecraft:spruce_wood",
    "minecraft:andesite_wall", "minecraft:cobblestone_wall", "minecraft:spruce_fence", "minecraft:iron_bars",
}


def _dist_polyline(px: float, pz: float, pts: tuple[tuple[float, float], ...]) -> float:
    best = 999.0
    for i in range(len(pts) - 1):
        ax, az = pts[i]
        bx, bz = pts[i + 1]
        vx, vz = bx - ax, bz - az
        l2 = vx * vx + vz * vz
        t = 0.0 if l2 < 1e-6 else max(0.0, min(1.0, ((px - ax) * vx + (pz - az) * vz) / l2))
        d = math.hypot(px - (ax + t * vx), pz - (az + t * vz))
        if d < best:
            best = d
    return best


def _unwrap(v):
    return v[1] if isinstance(v, tuple) and len(v) == 2 else v


def _get_camo_and_depths(ent) -> tuple[str, tuple[int, int, int, int]] | None:
    if not ent:
        return None
    try:
        c = _unwrap(ent.get("camo"))
        st = _unwrap(c.get("state"))
        camo = str(_unwrap(st.get("Name")))
        offs = int(_unwrap(ent.get("offsets")))
        depths = tuple(16 - ((offs >> (5 * i)) & 0x1F) for i in range(4))
        return camo, depths
    except Exception:
        return None


def _top_surface(ov: PlanOverlay, x: int, z: int) -> tuple[int, str, str, tuple[int, int, int, int] | None]:
    for y in range(80, 62, -1):
        n = ov.name((x, y, z))
        if n in NON_SURFACE or n.startswith("zcraft_decorations:"):
            continue
        if n == "framedblocks:framed_collapsible_block":
            info = _get_camo_and_depths(ov.entity((x, y, z)))
            if info:
                return y, n, info[0], info[1]
        return y, n, n, None
    return 69, "minecraft:grass_block", "minecraft:grass_block", None


def build_road_restore(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)
    ov_cur = PlanOverlay(view)
    ov_orig = PlanOverlay(WorldView(ORIG_SNAPSHOT))

    restored = 0
    for x in range(-5150, -5077):
        for z in range(2614, 2650):
            if _dist_polyline(x + 0.5, z + 0.5, ROAD_POLYLINE) > 9.5:
                continue
            _, _, orig_mat, _ = _top_surface(ov_orig, x, z)
            if orig_mat not in ROAD_MATS:
                continue

            yc, cur_block, cur_mat, cur_depths = _top_surface(ov_cur, x, z)
            # Only restore road on flat outer meadow (do not overwrite deep sinkhole obsidian/magma)
            if cur_mat in ("minecraft:obsidian", "minecraft:magma_block"):
                continue

            short_mat = orig_mat.replace("minecraft:", "")
            if cur_block == "framedblocks:framed_collapsible_block" and cur_depths is not None:
                wb.put(
                    (x, yc, z),
                    make_collapsible_state("up", rot_split=False),
                    make_collapsible_be(x, yc, z, short_mat, "up", cur_depths),
                    force=True,
                )
                wb.features["framed_blocks"] += 1
            else:
                wb.put((x, yc, z), state(short_mat), force=True)

            # Clear grass/dead_bush directly on top of the restored stone/gravel road
            for dy in (1, 2):
                above = ov_cur.name((x, yc + dy, z))
                if above in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy"):
                    wb.put((x, yc + dy, z), state("air"), force=True)
            restored += 1

    wb.features["road_cells_restored"] = restored
    return wb


def render_preview(wb: StudioWorkbench, out_dir: Path) -> dict:
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    rep = wb.verify(VERIFY_BBOX, outdoor=True, check_hd=True)
    print_verify_summary(rep, limit=15)

    shots = [
        {"eye": (-5139.0, 73.5, 2651.0), "target": (-5112.0, 71.0, 2630.0), "fov": 76.0, "label": "1. User View: Standing at South Road Break Looking NE"},
        {"eye": (-5114.0, 73.5, 2631.0), "target": (-5080.0, 70.5, 2619.0), "fov": 76.0, "label": "2. Mid-Road Looking East Toward Untouched Road"},
        {"eye": (-5082.0, 73.5, 2620.0), "target": (-5128.0, 71.0, 2642.0), "fov": 76.0, "label": "3. East Road Join Looking SW (0.00m Seam Check)"},
        {"eye": (-5112.0, 96.0, 2648.0), "target": (-5112.0, 70.5, 2622.0), "fov": 68.0, "label": "4. Elevated Overview: Continuous Road Beside Thermal Sinkhole"},
    ]
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(ov, hd_assets, (-5154, -5074, 63, 82, 2600, 2654))
        imgs = insp.render_views(mesh, shots, size=(960, 540), outdoor=True)
        sheet_p = out_dir / "thermal_road_restored.png"
        make_contact_sheet(imgs, cols=2, title="Agroprom Thermal Sinkhole — Restored SE Road").save(sheet_p)

    return {"verify": rep, "sheet": str(sheet_p)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preview", type=Path, default=None)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()

    if args.preview is not None:
        view = WorldView(args.world)
        wb = build_road_restore(view)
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
        build_road_restore,
        apply=args.apply,
        backup_prefix="agroprom-thermal-road-",
        world_path=args.world,
        description="Restore original Agroprom SE road past Thermal Sinkhole (100% HD, 0.00m seamless)",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
