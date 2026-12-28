"""Build the overhauled 3-level Granit Underground Raid Instance in r.-12.3.mca (v4 — Concept v2 Masterwork).

Implements the approved Visual Concept v2 with Pass 2 verified STALKER_X256_PACK materials & dense zoning.
"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[1] / "map-studio"
MAP_ADAPT = Path(__file__).resolve().parent
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench  # noqa: E402
from gpu_inspector import (  # noqa: E402
    CadOverlayData,
    GpuInspector,
    build_gpu_mesh,
    make_contact_sheet,
    render_cutaway_sheet,
)
from scene_assets import AssetLibrary, WORLD_DEFAULT, WorldView  # noqa: E402

from granit_v4.common import BOUNDS, EMITTERS  # noqa: E402
from granit_v4.level1 import build_level1_shell, furnish_level1  # noqa: E402
from granit_v4.level2 import build_level2_shell, furnish_level2  # noqa: E402
from granit_v4.level3 import build_level3_shell, furnish_level3  # noqa: E402


def build_granit_dungeon(view: WorldView, *, whitebox: bool = False) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS, strict_hd=True)

    # 0. Allow replacing legacy v3 dungeon interactive blocks strictly inside isolated dungeon BOUNDS
    from dress_agroprom import state as _state
    from nbtlib import get as _nbt_get
    x0, x1, y0, y1, z0, z1 = BOUNDS
    stone_st = _state("stone")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                orig_n = _nbt_get(view.block(p), "Name", "minecraft:air")
                if orig_n.startswith("raidpack:") or orig_n.startswith("examplemod:") or p in view.entities:
                    wb.allow_protected.add(p)
                if orig_n != "minecraft:stone" or p in view.entities:
                    wb.put(p, stone_st, force=True)

    # 1. Carve & sculpt all 3 distinct levels + 3 unique vertical shafts
    build_level1_shell(wb)
    build_level2_shell(wb)
    build_level3_shell(wb)

    if whitebox:
        return wb

    # 2. Strictly diegetic furnishing with ZERO random floor crate spam
    with wb.create_solver() as solver:
        for _eid, _lvl, ex, ey, ez, _efac in EMITTERS:
            solver.reserve_box(ex - 1, ey - 1, ez - 1, ex + 2, ey + 2, ez + 2, label="emitter_clear")
        furnish_level1(solver)
        furnish_level2(solver)
        furnish_level3(solver)
        key_rej = [r for r in solver.rejected if "Атмосфера" not in str(r) and "След" not in str(r)]
        if key_rej:
            print(f"SOLVER_KEY_REJECTED ({len(key_rej)}):")
            for r in key_rej[:15]:
                print("  -", r)

    return wb


def _filter_cad_by_y(cad: CadOverlayData, y_min: float, y_max: float) -> CadOverlayData:
    return CadOverlayData(
        boxes=[item for item in cad.boxes if y_min <= item[0][1] <= y_max],
        wire_boxes=[item for item in cad.wire_boxes if y_min <= item[0][1] <= y_max],
        arrows=[item for item in cad.arrows if y_min <= item[0][1] <= y_max],
        floor_tiles=[item for item in cad.floor_tiles if y_min <= item[1] <= y_max],
    )


def _render_targeted_inspection(wb: StudioWorkbench, rep: dict, out_dir: Path, whitebox: bool) -> None:
    """Render crisp per-level Cutaways (incl. dedicated Archive cutaway!) + targeted Hero POV sheets."""
    out_dir.mkdir(parents=True, exist_ok=True)
    ov = wb.to_overlay()
    cad_full = CadOverlayData.from_verify_report(rep)

    with AssetLibrary(tex_res=128) as assets, GpuInspector(assets, tex_res=128) as gpu:
        cutaways = [
            ("L1", (-5907, -5821, 43, 50, 1772, 1858), 47, (42.5, 50.5),
             "L1 Cutaway: Airlock, Glazed KPP, Lounge Barracks, Armory Workshop, Arched Bio-Gallery & Lift Shaft"),
            ("L2", (-5916, -5816, 25, 36, 1772, 1838), 33, (24.5, 36.5),
             "L2 Cutaway: Two-Story Bio-Theater (Y=26/30) vs Dark Server Canyon & CRT Nook"),
            ("L3", (-5924, -5814, -11, 20, 1768, 1854), 1, (-11.5, 20.5),
             "L3 Cutaway (Y<=1): Colossal Catastrophe Cavern, Industrial Islands & Adjoining Archive"),
        ]
        for tag, lbox, cy, (ymin, ymax), title in cutaways:
            sub = out_dir / tag
            sub.mkdir(parents=True, exist_ok=True)
            cad_floor = _filter_cad_by_y(cad_full, ymin, ymax)
            im = render_cutaway_sheet(gpu, ov, lbox, clip_y=cy, cad_overlay=cad_floor, whitebox=whitebox, title=title)
            im.save(sub / "preview_cutaway.png")

        hero_groups = {
            "L1": (
                (-5907, -5814, 10, 51, 1772, 1858),
                (42.5, 50.5),
                [
                    {"eye": (-5864.5, 45.62, 1781.5), "target": (-5864.5, 45.6, 1773.5), "fov": 86, "label": "L1: Entry Airlock & 7x5 Hermetic Bulkhead"},
                    {"eye": (-5862.0, 45.62, 1785.5), "target": (-5868.0, 45.4, 1793.5), "fov": 84, "label": "L1: Glazed KPP Booth, Boom Barrier & Sandbags"},
                    {"eye": (-5878.5, 45.62, 1796.0), "target": (-5895.0, 45.3, 1796.0), "fov": 84, "label": "L1: Barracks Lounge Islands & Lit Cubicles"},
                    {"eye": (-5849.0, 45.62, 1795.5), "target": (-5833.0, 45.3, 1796.0), "fov": 84, "label": "L1: Armory Foreground Benches, Cage & Pallet Jack"},
                    {"eye": (-5864.5, 45.62, 1808.0), "target": (-5861.0, 45.6, 1823.0), "fov": 84, "label": "L1: Arched Bio-Gallery & Clear Filtration Pod"},
                    {"eye": (-5864.5, 45.62, 1836.5), "target": (-5864.5, 39.2, 1845.5), "fov": 88, "label": "L1->L2: Guardrail, 20m Dark Chasm & Skeletal Yellow Lift Cage"},
                    {"eye": (-5871.5, 40.5, 1851.5), "target": (-5863.5, 38.5, 1843.0), "fov": 88, "label": "L1->L2: Mid-Shaft View — Railed Stairs & Open Lift Cage"},
                    {"eye": (-5820.5, 11.62, 1849.5), "target": (-5820.5, 16.0, 1840.0), "fov": 84, "label": "L3->L1: Emergency Concrete Return Stair Shaft"},
                ],
            ),
            "L2": (
                (-5916, -5816, 12, 37, 1758, 1838),
                (12.5, 36.5),
                [
                    {"eye": (-5883.8, 31.62, 1812.0), "target": (-5907.0, 27.0, 1804.0), "fov": 88, "label": "L2 Bio-Theater: Steep View DOWN over Low Sill to Cryo-Tanks"},
                    {"eye": (-5893.0, 27.62, 1818.0), "target": (-5908.0, 28.0, 1805.0), "fov": 88, "label": "L2 Bio-Theater: Glass Water Cryo-Tanks & Flooded Breach"},
                    {"eye": (-5847.5, 31.62, 1822.0), "target": (-5835.0, 32.5, 1802.0), "fov": 84, "label": "L2 Server Canyon: Mainframes & Overhead Cables"},
                    {"eye": (-5824.5, 31.62, 1813.0), "target": (-5819.5, 31.4, 1805.0), "fov": 84, "label": "L2 Server Canyon: Warm CRT Engineer Nook & Racks"},
                    {"eye": (-5873.0, 31.62, 1785.5), "target": (-5862.0, 31.4, 1780.5), "fov": 84, "label": "L2: North Psi-Hub Horseshoe Console"},
                    {"eye": (-5859.0, 29.0, 1770.5), "target": (-5846.0, 16.0, 1770.5), "fov": 86, "label": "L2->L3: Octagonal Cable-Drift with Cables & Rails"},
                ],
            ),
            "L3": (
                (-5924, -5814, -11, 22, 1766, 1854),
                (-11.5, 20.5),
                [
                    {"eye": (-5865.5, -2.38, 1784.5), "target": (-5882.0, 4.0, 1816.0), "fov": 92, "label": "L3 MEGA: Entry Reveal — 25m Vault, Lowered Yellow Crane & Rig"},
                    {"eye": (-5852.0, -1.5, 1786.5), "target": (-5884.0, 4.0, 1812.0), "fov": 92, "label": "L3 MEGA: NE Substation, Crooked Yellow Crane & Jagged Collapse"},
                    {"eye": (-5882.0, -2.38, 1800.0), "target": (-5882.0, 1.5, 1818.0), "fov": 90, "label": "L3 MEGA: Railed Bridge, Flooded Pit & Industrial Core"},
                    {"eye": (-5871.0, -1.8, 1846.0), "target": (-5884.0, 3.5, 1810.0), "fov": 92, "label": "L3 MEGA: South View — Debris Rig, East Islands, Crane & Core"},
                    {"eye": (-5837.5, -0.38, 1816.5), "target": (-5858.0, 2.0, 1814.5), "fov": 88, "label": "L3 Archive: Dense Filing Racks & Panoramic Windows Into Cavern"},
                    {"eye": (-5830.5, -0.38, 1831.5), "target": (-5828.5, -1.2, 1839.2), "fov": 84, "label": "L3 Archive: Chief Office, Desk Left & Hero Gold Safe Center"},
                ],
            ),
        }
        for tag, (hbox, (ymin, ymax), cams) in hero_groups.items():
            sub = out_dir / tag
            sub.mkdir(parents=True, exist_ok=True)
            mesh = build_gpu_mesh(ov, gpu.assets, hbox, whitebox=whitebox)
            cad_floor = _filter_cad_by_y(cad_full, ymin, ymax)
            beauty_imgs = gpu.render_views(mesh, [{**c, "cad": False} for c in cams], size=(960, 540), whitebox=whitebox, cad_overlay=None)
            cad_imgs = gpu.render_views(mesh, [{**c, "cad": True} for c in cams], size=(960, 540), whitebox=whitebox, cad_overlay=cad_floor)
            make_contact_sheet(beauty_imgs, cols=2, title=f"Granit v4 {tag} — Hero POV Beauty").save(sub / "preview_pov.png")
            make_contact_sheet(cad_imgs, cols=2, title=f"Granit v4 {tag} — Hero POV CAD").save(sub / "preview_cad.png")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write verified build into saves/projecty-world")
    parser.add_argument("--whitebox", action="store_true", help="Build architectural Whitebox massing only")
    parser.add_argument("--preview-gpu", type=Path, default=None, help="Render targeted GPU walkthrough + cutaway sheets")
    args = parser.parse_args()

    if args.preview_gpu is not None:
        view = WorldView(WORLD_DEFAULT)
        wb = build_granit_dungeon(view, whitebox=args.whitebox)
        try:
            rep = wb.verify(BOUNDS)
            from map_verify import print_verify_summary
            print_verify_summary(rep, limit=30)
            wt = rep.get("overlay_data", {}).get("walk_tiles", [])
            y_hist = Counter(int(round(t["y"])) for t in wt)
            print("WALK_TILES_BY_FLOOR_Y:", dict(sorted(y_hist.items())))
            walk_set = {(int(t["x"]), int(round(t["y"])), int(t["z"])) for t in wt}
            reach_checks = [
                ("L1_Airlock", (-5864, 44, 1776)), ("L1_KPP", (-5861, 44, 1792)),
                ("L1_Barracks", (-5892, 44, 1796)), ("L1_Armory", (-5835, 44, 1796)),
                ("L1_BioGallery", (-5864, 44, 1820)), ("L2_BioLower", (-5897, 26, 1806)),
                ("L2_Server", (-5847, 30, 1806)), ("L3_Cavern", (-5865, -4, 1786)),
                ("L3_Archive", (-5844, -2, 1815)), ("L3_ReturnShaft", (-5820, 22, 1835)),
            ]
            missing = [name for name, pt in reach_checks if pt not in walk_set]
            print("REACHABILITY_CHECK:", "ALL_10_ZONES_REACHABLE" if not missing else f"MISSING={missing}")
            print("PROPS_PLACED:", len(wb.prop_log))
            out_dir = args.preview_gpu
            out_dir.mkdir(parents=True, exist_ok=True)
            (out_dir / "verify_report.json").write_text(json.dumps(rep, indent=2, ensure_ascii=False), encoding="utf-8")
            _render_targeted_inspection(wb, rep, out_dir, args.whitebox)
            print("GPU preview complete ->", out_dir)
        finally:
            wb.close()
        return

    commit_workbench(
        lambda view: build_granit_dungeon(view, whitebox=args.whitebox),
        apply=args.apply,
        backup_prefix="granit-dungeon-v4-",
        description="3-level Granit Underground Raid Instance (v4 — Concept v2 Masterwork) in r.-12.3.mca",
        verify_bbox=BOUNDS,
        enforce_verify=True,
    )


if __name__ == "__main__":
    main()
