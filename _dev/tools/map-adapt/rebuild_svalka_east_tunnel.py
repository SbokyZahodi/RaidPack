"""Rebuild, unblock, and smooth the Svalka East Road Tunnel (X~-3813..-3804, Z=2488..2547).

Matches the architectural language of Svalka's North Road Tunnel (-4120, 2148):
- Continuous through-cut road from South Portal (Z=2547, cx=-3813.5) to North Portal (Z=2502, cx=-3803.6),
  plus an open graded approach road (Z=2501..2488) with concrete retaining wingwalls tying into
  the existing cobblestone road at Z=2489..2484.
- Smooth diagonal walls using FramedBlocks collapsible blocks (quartz_block camo — light-gray
  horizontal concrete slabs in STALKER_X256_PACK) backed by solid quartz_block lining so no
  stair-steps or dark side pockets remain.
- Smooth vaulted ceiling (Y=67) with monolithic andesite cross-ribs every 5 blocks (depths 10/16)
  and matching wall haunches (16/16 -> 10/16) + longitudinal corner coves (16/16 -> 0/16).
- Grounded cracked asphalt/concrete road bed (cobblestone / mossy_cobblestone / stone) at Y=62.
- Clean concrete headwalls/lintels on both portals so the north exit sits naturally in the hillside.

Dry-run by default; pass --apply for safe session-locked transactional commit via StudioWorkbench
(with mandatory map_verify CI-gate, SHA-256 backup, lighting halo invalidation, and read-back).
"""
from __future__ import annotations

import argparse
import math
import sys
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView, state  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT  # noqa: E402

# Tunnel geometry constants
Z_NORTH_APPROACH = 2488
Z_NORTH_PORTAL = 2502
Z_SOUTH_PORTAL = 2547
Z_SOUTH_APPROACH = 2551

FLOOR_Y = 62
CLEAR_Y0 = 63
CEIL_RIB_Y = 67
ROOF_Y = 68

ALLOWED_BOUNDS = (-3832, -3788, 60, 74, 2484, 2556)
VERIFY_BBOX = (-3820, -3796, 60, 74, 2486, 2550)

# Linear centerline fitted to the existing tunnel opening:
#   Z=2546: x=-3818..-3809 (cx=-3813.5)
#   Z=2530: x=-3815..-3805 (cx=-3810.0)
#   Z=2516: x=-3811..-3802 (cx=-3806.5)
# Slope dx/dz ≈ -0.228
def centerline_x(z: int | float) -> float:
    return -3810.0 - 0.228 * (z - 2530.0)


HALF_WIDTH = 4.6  # ~9-10 blocks clear width (matches existing tunnel & north_road_tunnel)
WALL_LINING = "minecraft:quartz_block"
RIB_MAT = "minecraft:andesite"
BACKING_MAT = "minecraft:stone"
HEADWALL_MAT = "minecraft:gray_wool"


def pick_floor(x: int, z: int) -> str:
    h = det_hash(x, FLOOR_Y, z, salt=42)
    cx = centerline_x(z)
    dist = abs(x + 0.5 - cx)
    if dist > HALF_WIDTH - 1.2:
        if h < 0.45:
            return "minecraft:mossy_cobblestone"
        elif h < 0.80:
            return "minecraft:stone"
        return "minecraft:cobblestone"
    if h < 0.52:
        return "minecraft:cobblestone"
    elif h < 0.72:
        return "minecraft:stone"
    return "minecraft:mossy_cobblestone"


def cur_name(wb: StudioWorkbench, pos: tuple[int, int, int]) -> str:
    return get(wb.edits.get(pos, wb.view.block(pos)), "Name", "minecraft:air")


def put_solid(wb: StudioWorkbench, pos: tuple[int, int, int], mat: str):
    wb.put(pos, state(mat))


def put_air(wb: StudioWorkbench, pos: tuple[int, int, int]):
    wb.put(pos, state("minecraft:air"))


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)

    # 1. Carve tunnel, lay floor, quartz concrete wall lining, diagonal FramedBlocks smoothing & vaulted ceiling
    for z in range(Z_NORTH_PORTAL, Z_SOUTH_PORTAL + 1):
        cx = centerline_x(z)
        cx_next = centerline_x(z + 1)
        x_left_n = cx - HALF_WIDTH
        x_left_s = cx_next - HALF_WIDTH
        x_right_n = cx + HALF_WIDTH
        x_right_s = cx_next + HALF_WIDTH

        # For each Z-slice, the smooth wall passes through the cell containing the MIDPOINT
        # of the edge segment [z, z+1]. Clamping the two Z-endpoints to [0, 16] inside that
        # exact cell ensures adjacent segments connect tightly with zero exposed 1-block lips.
        in_x0 = math.floor(min(x_left_n, x_left_s))
        in_x1 = math.floor(max(x_right_n, x_right_s))
        wx_left = in_x0 - 1
        wx_right = in_x1 + 1

        # Seal any abandoned stray air pockets outside the lining in the former blocked zone (Z=2504..2516)
        if 2504 <= z <= 2516:
            for x in range(in_x0 - 8, in_x1 + 9):
                if x < wx_left or x > wx_right:
                    for y in range(CLEAR_Y0, ROOF_Y + 1):
                        if cur_name(wb, (x, y, z)) in AIR:
                            put_solid(wb, (x, y, z), BACKING_MAT)

        # Floor at Y=62
        for x in range(wx_left, wx_right + 1):
            if in_x0 <= x <= in_x1:
                put_solid(wb, (x, FLOOR_Y, z), pick_floor(x, z))
            else:
                put_solid(wb, (x, FLOOR_Y, z), BACKING_MAT)

        # Solid concrete lining walls (1 block thick) + seal any air gap directly behind
        for y in range(CLEAR_Y0, ROOF_Y + 1):
            put_solid(wb, (wx_left, y, z), WALL_LINING)
            put_solid(wb, (wx_right, y, z), WALL_LINING)
            for bx in (wx_left - 1, wx_right + 1):
                if cur_name(wb, (bx, y, z)) in AIR:
                    put_solid(wb, (bx, y, z), BACKING_MAT)

        # Solid stone roof slab at Y=68 across the tunnel span
        for x in range(wx_left, wx_right + 1):
            put_solid(wb, (x, ROOF_Y, z), BACKING_MAT)

        # Clear interior air Y=63..67
        for x in range(in_x0, in_x1 + 1):
            for y in range(CLEAR_Y0, CEIL_RIB_Y + 1):
                put_air(wb, (x, y, z))

        # Smooth diagonal wall faces using FramedBlocks (quartz_block camo)
        # Left wall (inside face points +X -> face="east"):
        #   east (5): (TS, BS, BN, TN) -> face at x = d/16
        dn_l = max(0, min(16, round((x_left_n - in_x0) * 16)))
        ds_l = max(0, min(16, round((x_left_s - in_x0) * 16)))
        if max(dn_l, ds_l) > 0:
            for y in range(CLEAR_Y0, CEIL_RIB_Y):
                wb.put_collapsible((in_x0, y, z), WALL_LINING, "east", (ds_l, ds_l, dn_l, dn_l))

        # If x_left_s crossed into in_x0+1, also fill in_x0+1? No, min() guarantees x_left_n >= in_x0
        # and x_left_s >= in_x0. Any leftover fraction > 1.0 is flush with in_x0+1 wall face!

        # Right wall (inside face points -X -> face="west"):
        #   west (4): (TN, BN, BS, TS) -> face at x = 1 - d/16
        dn_r = max(0, min(16, round(((in_x1 + 1) - x_right_n) * 16)))
        ds_r = max(0, min(16, round(((in_x1 + 1) - x_right_s) * 16)))
        if max(dn_r, ds_r) > 0:
            for y in range(CLEAR_Y0, CEIL_RIB_Y):
                wb.put_collapsible((in_x1, y, z), WALL_LINING, "west", (dn_r, dn_r, ds_r, ds_r))

        # Vaulted ceiling ribs & continuous wall haunches at Y=67 (matching north_road_tunnel)
        # down (0): (SW, NW, NE, SE) — bottom at y = 1 - d/16
        is_rib = (z in (Z_NORTH_PORTAL, Z_SOUTH_PORTAL)) or ((z - Z_NORTH_PORTAL) % 5 == 0)
        for x in range(in_x0, in_x1 + 1):
            if x == in_x0:
                depths = (16, 16, 10, 10) if is_rib else (16, 16, 0, 0)
                wb.put_collapsible((x, CEIL_RIB_Y, z), RIB_MAT, "down", depths)
            elif x == in_x1:
                depths = (10, 10, 16, 16) if is_rib else (0, 0, 16, 16)
                wb.put_collapsible((x, CEIL_RIB_Y, z), RIB_MAT, "down", depths)
            elif is_rib:
                wb.put_collapsible((x, CEIL_RIB_Y, z), RIB_MAT, "down", (10, 10, 10, 10))

    # 2. North Portal Headwall (Z=2502) & Open Graded Approach Road (Z=2488..2501)
    cx_np = centerline_x(Z_NORTH_PORTAL)
    np_x0 = math.floor(cx_np - HALF_WIDTH) - 1
    np_x1 = math.ceil(cx_np + HALF_WIDTH)

    for x in range(np_x0 - 1, np_x1 + 2):
        put_solid(wb, (x, ROOF_Y, Z_NORTH_PORTAL), HEADWALL_MAT)
        put_solid(wb, (x, ROOF_Y + 1, Z_NORTH_PORTAL), HEADWALL_MAT)
        if x <= np_x0 or x >= np_x1:
            for y in range(CLEAR_Y0, ROOF_Y + 1):
                put_solid(wb, (x, y, Z_NORTH_PORTAL), HEADWALL_MAT)

    for z in range(Z_NORTH_APPROACH, Z_NORTH_PORTAL):
        t = (Z_NORTH_PORTAL - z) / float(Z_NORTH_PORTAL - Z_NORTH_APPROACH)
        cx = centerline_x(z)
        ax0 = math.floor(cx - HALF_WIDTH)
        ax1 = math.ceil(cx + HALF_WIDTH) - 1

        for x in range(ax0, ax1 + 1):
            put_solid(wb, (x, FLOOR_Y, z), pick_floor(x, z))
            for y in range(CLEAR_Y0, 73):
                if cur_name(wb, (x, y, z)) not in AIR:
                    put_air(wb, (x, y, z))

        # Tapered concrete retaining wingwalls sloping smoothly down into the hillside
        h_n = ROOF_Y - ((Z_NORTH_PORTAL - z) / float(Z_NORTH_PORTAL - Z_NORTH_APPROACH)) * 6.0
        h_s = ROOF_Y - ((Z_NORTH_PORTAL - (z + 1)) / float(Z_NORTH_PORTAL - Z_NORTH_APPROACH)) * 6.0
        base_y = max(FLOOR_Y, math.floor(min(h_n, h_s)))
        for wx in (ax0 - 1, ax1 + 1):
            for y in range(CLEAR_Y0, base_y + 1):
                put_solid(wb, (wx, y, z), HEADWALL_MAT)
            # Smooth sloped top cap (up: NW, SW, SE, NE)
            dn = max(0, min(16, round((h_n - base_y) * 16)))
            ds = max(0, min(16, round((h_s - base_y) * 16)))
            cap_y = base_y + 1
            if max(dn, ds) > 0 and cap_y <= ROOF_Y:
                wb.put_collapsible((wx, cap_y, z), HEADWALL_MAT, "up", (dn, ds, ds, dn))
                clear_y = cap_y + 1
            else:
                clear_y = cap_y
            for y in range(clear_y, 73):
                if cur_name(wb, (wx, y, z)) not in AIR:
                    put_air(wb, (wx, y, z))

    # 3. South Portal Headwall polish (Z=2547) & approach apron (Z=2548..2551)
    cx_sp = centerline_x(Z_SOUTH_PORTAL)
    sp_x0 = math.floor(cx_sp - HALF_WIDTH) - 1
    sp_x1 = math.ceil(cx_sp + HALF_WIDTH)
    for x in range(sp_x0, sp_x1 + 1):
        put_solid(wb, (x, ROOF_Y, Z_SOUTH_PORTAL), HEADWALL_MAT)
        if x == sp_x0 or x == sp_x1:
            for y in range(CLEAR_Y0, ROOF_Y + 1):
                put_solid(wb, (x, y, Z_SOUTH_PORTAL), HEADWALL_MAT)

    for z in range(Z_SOUTH_PORTAL + 1, Z_SOUTH_APPROACH + 1):
        cx = centerline_x(z)
        ax0 = math.floor(cx - HALF_WIDTH)
        ax1 = math.ceil(cx + HALF_WIDTH) - 1
        for x in range(ax0, ax1 + 1):
            put_solid(wb, (x, FLOOR_Y, z), pick_floor(x, z))

    return wb


def render_previews(wb: StudioWorkbench, out_dir: Path):
    from gpu_inspector import GpuInspector, build_gpu_mesh
    from scene_assets import AssetLibrary

    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()
    shots = [
        ("south_inside.png", (-3811.5, 64.6, 2542.0), (-3805.0, 64.8, 2504.0), False),
        ("mid_looking_north.png", (-3807.5, 64.6, 2520.0), (-3802.0, 64.8, 2492.0), False),
        ("north_portal_ext.png", (-3801.0, 66.5, 2483.0), (-3803.8, 65.2, 2504.0), True),
        ("north_inside_south.png", (-3803.5, 64.6, 2500.0), (-3810.0, 64.8, 2536.0), False),
        ("south_portal_ext.png", (-3814.5, 66.5, 2554.0), (-3812.5, 65.0, 2538.0), True),
    ]
    preview_box = (-3824, -3794, 60, 75, 2480, 2558)
    with AssetLibrary(tex_res=256) as hd_assets, GpuInspector(hd_assets, tex_res=256) as insp:
        mesh = build_gpu_mesh(overlay, hd_assets, preview_box, whitebox=False)
        for fname, eye, target, outdoor in shots:
            cam = {"label": fname, "eye": list(eye), "target": list(target), "fov": 78.0}
            img = insp.render_views(mesh, [cam], size=(960, 540), outdoor=outdoor)[0]
            out_p = out_dir / fname
            img.save(out_p)
            print(f"Preview saved: {out_p}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="Commit changes to projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Optional dir for GPU preview renders")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        print(f"Planned edits: {len(wb.edits)}, BEs: {len(wb.bes)}, features: {dict(wb.features)}")
        rep = wb.verify(VERIFY_BBOX, outdoor=True)
        print(f"map_verify status: {rep['status']} | counts={rep.get('counts')}")
        if rep.get("errors"):
            for e in rep["errors"][:15]:
                print("  ERROR:", e)
        render_previews(wb, args.preview_dir)
        wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-svalka-east-tunnel-",
        description="Unblock and smooth Svalka East Road Tunnel (-3810..-3803, Z=2488..2547)",
        verify_bbox=VERIFY_BBOX,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
