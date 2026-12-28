"""Phase 4B of Cordon Full Rework: West Electra Underpass Tunnel, East Railway Tunnel Portal & Non-Cubic Soviet Railcar (S18).

Coordinates:
  - West Electra Tunnel (under railway embankment, N-S): X=-4280..-4264, Z=3452..3488, Y=72..80
  - East Railway Tunnel (portal & vault, E-W):           X=-3708..-3666, Z=3308..3326, Y=85..97
  - Soviet Diesel/Passenger Railcar on Embankment (S18): X=-3895..-3871, Z=3414..3423, Y=85..92

Transforms all three raw railway landmarks into signature non-cubic STALKER architecture:
1. West Electra Underpass Tunnel (classic bypass under the military rail bridge!):
   - Continuous quartz/concrete lined walls, monolithic FramedBlocks vaulted ribs every 5m, side drainage grate,
     continuous raidpack:bunker_cable along both walls, concrete headwalls & sloped retaining wingwalls on both
     north & south portals, stalled cargo cart/crates, abandoned stalker backpack & debris inside.
2. East Railway Tunnel:
   - Replaces the chunky protruding white quartz cube portal with a monumental Soviet concrete railway portal
     (dark plinth, gray_wool concrete pilasters, sloped FramedBlocks wingwalls blending into the hillside,
     chamfered arch header), vaulted concrete ceiling ribs inside, bunker_cable conduit, and service supplies.
3. Soviet Railcar / Carriage (S18):
   - Full non-cubic FramedBlocks rebuild of the boxy green/yellow train car: 2 steel bogies with rounded wheels
     on track sleepers, dark-green/ochre riveted body, recessed glass_pane windows, curved overhanging metal roof
     with roof vents, open boarding steps & explorable interior with benches, crates, backpack, and debris!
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

ALLOWED_BOUNDS = (-4284, -3662, 71, 99, 3306, 3492)
VERIFY_BBOX_WEST = (-4281, -4264, 72, 80, 3452, 3488)
VERIFY_BBOX_EAST = (-3708, -3668, 85, 97, 3308, 3326)
VERIFY_BBOX_TRAIN = (-3895, -3871, 85, 93, 3414, 3423)


def _allow_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


def _floor_road(x: int, y: int, z: int, salt: int = 77) -> str:
    wave = math.sin(x * 0.25 + salt) * math.cos(z * 0.22 - salt)
    if wave > 0.45:
        return "mossy_cobblestone"
    if wave < -0.45:
        return "clay"
    return "cobblestone" if det_hash(x, y, z, salt) < 0.55 else "smooth_stone"


def build_west_electra_tunnel(wb: StudioWorkbench):
    """Rebuild the N-S Electra Underpass Tunnel (X=-4277..-4268, Z=3457..3482, floor Y=73, feet Y=74, ceil Y=78)."""
    tx0, tx1 = -4277, -4268
    tz0, tz1 = 3457, 3482
    flr_y = 74
    rib_y = 77
    roof_y = 78
    _allow_box(wb, tx0 - 3, tx1 + 3, 72, 80, tz0 - 4, tz1 + 4)

    # Clear cobwebs & old rough walls inside tunnel cavity
    for z in range(tz0, tz1 + 1):
        for x in range(tx0, tx1 + 1):
            wb.set_block(x, 72, z, "stone")
            on_wall = (x in (tx0, tx1))
            if on_wall:
                is_pil = ((z - tz0) % 5 == 0)
                for y in range(flr_y, roof_y + 1):
                    wb.set_block(x, y, z, "magenta_wool" if y == flr_y else ("gray_wool" if is_pil else "quartz_block"))
            else:
                # Floor Y=73 (drainage grate strip along west inner wall tx0+1!)
                wb.set_block(x, 73, z, "orange_concrete" if x == tx0 + 1 else _floor_road(x, 73, z, salt=141))
                for y in range(flr_y, roof_y):
                    wb.set_block(x, y, z, "air")
                wb.set_block(x, roof_y, z, "stone_bricks")

        # Monolithic vaulted ceiling ribs every 5m + continuous wall haunches at Y=77!
        is_rib = (z in (tz0, tz1)) or ((z - tz0) % 5 == 0)
        for x in range(tx0 + 1, tx1):
            if x == tx0 + 1:
                depths = (16, 16, 8, 8) if is_rib else (16, 16, 0, 0)
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", depths)
            elif x == tx1 - 1:
                depths = (8, 8, 16, 16) if is_rib else (0, 0, 16, 16)
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", depths)
            elif is_rib:
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", (8, 8, 8, 8))

    # Concrete Portal Headwalls & Sloped Retaining Wingwalls at BOTH North (Z=3457) and South (Z=3482) ends!
    for pz, step_dir in ((tz0, -1), (tz1, 1)):
        for x in range(tx0 - 1, tx1 + 2):
            wb.set_block(x, roof_y, pz, "gray_wool")
            wb.set_block(x, roof_y + 1, pz, "stone_bricks")
        for s in range(1, 5):
            wz = pz + step_dir * s
            # Level approach apron
            for x in range(tx0 + 1, tx1):
                wb.set_block(x, 73, wz, _floor_road(x, 73, wz, salt=142))
                for y in range(flr_y, roof_y):
                    if wb.name((x, y, wz)) not in AIR:
                        wb.put((x, y, wz), state("air"), force=True)
            # Tapered wingwalls on tx0 and tx1 sloping smoothly from Y=78 down to Y=74
            h_near = roof_y - (s - 1) * 1.0
            h_far = roof_y - s * 1.0
            base_y = max(flr_y, math.floor(min(h_near, h_far)))
            d_near = max(1, min(16, round((h_near - base_y) * 16)))
            d_far = max(1, min(16, round((h_far - base_y) * 16)))
            depths = (d_far, d_near, d_near, d_far) if step_dir < 0 else (d_near, d_far, d_far, d_near)
            for wx in (tx0, tx1):
                for y in range(flr_y, base_y):
                    wb.set_block(wx, y, wz, "gray_wool")
                wb.put_collapsible((wx, base_y, wz), "gray_wool", "up", depths)

    # Continuous raidpack:bunker_cable along BOTH tunnel walls (Y=76) — solid uninterrupted walls!
    wb.route_bunker_cable((tx0 + 1, 76, tz0 + 1), (tx0 + 1, 76, tz1 - 1), mount="wall_west")
    wb.route_bunker_cable((tx1 - 1, 76, tz0 + 1), (tx1 - 1, 76, tz1 - 1), mount="wall_east")

    # Props inside Electra Tunnel (leaving wide 4m central walkthrough lane X=-4274..-4271!)
    with wb.create_solver() as solver:
        solver.reserve_corridor(-4275, -4271, flr_y, tz0 - 3, tz1 + 3, label="electra_tunnel_lane")
        # Abandoned stalled handcart/supplies + fallen stalker gear along east wall (X=-4269)
        solver.try_place_exact("sfz_cangkuxiangzi", (-4269, flr_y, 3463), desired_front="west", role="Брошенный ящик в тоннеле", group="Электротоннель")
        solver.try_place_exact("sfz_lvsebeibao", (-4269, flr_y, 3468), desired_front="west", role="Рюкзак погибшего сталкера", group="Электротоннель")
        solver.try_place_exact("sfz_gongjuxiang", (-4269, flr_y, 3472), desired_front="west", role="Инструмент ремонтника", group="Электротоннель")
        solver.try_place_exact("sfz_youtong", (-4276, flr_y, 3466), desired_front="east", role="Ржавая бочка у стока", group="Электротоннель")
        solver.try_place_exact("sfz_shuiniguan", (-4269, flr_y, 3477), desired_front="west", role="Дренажная труба", group="Электротоннель")
        solver.try_place_exact("conwallblocker_2", (-4275, flr_y, 3484), desired_front="south", role="Отбойник южного портала", group="Электротоннель")
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_dishangsanluodezhuantou"], (-4270, flr_y, 3470), radius=2, seed=421, group="Электротоннель")
        solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_dishangguantou_1"], (-4275, flr_y, 3461), radius=2, seed=422, group="Электротоннель")


def build_east_rail_tunnel(wb: StudioWorkbench):
    """Upgrade East Railway Tunnel Portal (X=-3706..-3670, Z=3311..3324, floor Y=86, feet Y=87, ceil Y=93)."""
    x_port = -3701
    x_end = -3670
    tz0, tz1 = 3312, 3323
    flr_y = 87
    rib_y = 92
    roof_y = 93
    _allow_box(wb, -3708, -3668, 85, 97, 3308, 3326)

    # Clear chunky protruding white quartz outer cube shell at X=-3705..-3702 & cobwebs inside
    for x in range(-3706, x_port):
        for z in range(3308, 3327):
            for y in range(flr_y, 97):
                if wb.name((x, y, z)) in ("minecraft:quartz_block", "minecraft:cobweb", "minecraft:quartz_slab"):
                    wb.put((x, y, z), state("air"), force=True)

    # Smooth concrete interior lining & vaulted ribs every 5m (X=-3701..-3670)
    for x in range(x_port, x_end + 1):
        for z in range(tz0, tz1 + 1):
            wb.set_block(x, 85, z, "stone")
            on_wall = (z in (tz0, tz1))
            if on_wall:
                is_pil = ((x - x_port) % 5 == 0)
                for y in range(flr_y, roof_y + 1):
                    wb.set_block(x, y, z, "magenta_wool" if y == flr_y else ("gray_wool" if is_pil else "quartz_block"))
            else:
                # Track bed floor Y=86 with real sleepers & twin iron rails along Z=3316 and Z=3319!
                is_sleeper = (3315 <= z <= 3320) and ((x - x_port) % 2 == 0)
                is_rail_z = z in (3316, 3319)
                wb.set_block(x, 86, z, "dark_oak_planks" if is_sleeper else ("gravel" if 3315 <= z <= 3320 else _floor_road(x, 86, z, salt=188)))
                for y in range(flr_y, roof_y):
                    wb.set_block(x, y, z, "air")
                if is_rail_z:
                    wb.set_block(x, flr_y, z, "rail", shape="east_west", waterlogged="false")
                wb.set_block(x, roof_y, z, "stone_bricks")

        is_rib = (x in (x_port, x_end)) or ((x - x_port) % 5 == 0)
        for z in range(tz0 + 1, tz1):
            if z == tz0 + 1:
                depths = (8, 16, 16, 8) if is_rib else (0, 16, 16, 0)
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", depths)
            elif z == tz1 - 1:
                depths = (16, 8, 8, 16) if is_rib else (16, 0, 0, 16)
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", depths)
            elif is_rib:
                wb.put_collapsible((x, rib_y, z), "stone_bricks", "down", (8, 8, 8, 8))

    # Monumental West Portal Headwall at X=x_port (-3701) + Tapered Retaining Wingwalls extending West (-3702..-3706)!
    for z in range(tz0 - 1, tz1 + 2):
        wb.set_block(x_port, roof_y, z, "gray_wool")
        wb.set_block(x_port, roof_y + 1, z, "stone_bricks")
        if z in (tz0 - 1, tz0, tz1, tz1 + 1):
            for y in range(flr_y, roof_y + 2):
                wb.set_block(x_port, y, z, "magenta_wool" if y == flr_y else "gray_wool")
    # Smooth monolithic tapered wingwalls sloping at exact 1:1 angle (16->0 per block, ZERO jagged steps!)
    for s in range(1, 6):
        wx = x_port - s
        top_y = roof_y - s
        for wz in (tz0, tz1):
            for y in range(flr_y, top_y):
                wb.set_block(wx, y, wz, "gray_wool")
            wb.put_collapsible((wx, top_y, wz), "gray_wool", "up", (1, 1, 16, 16))
        # Extend sleepers & twin rails cleanly out of West Portal (-3706..-3702)!
        for z in range(3315, 3321):
            wb.set_block(wx, 86, z, "dark_oak_planks" if ((wx - x_port) % 2 == 0) else "gravel")
        wb.set_block(wx, flr_y, 3316, "rail", shape="east_west", waterlogged="false")
        wb.set_block(wx, flr_y, 3319, "rail", shape="east_west", waterlogged="false")

    # Continuous bunker_cable + ceiling lamps + maintenance supplies inside East Tunnel
    wb.route_bunker_cable((x_port + 1, 90, tz0 + 1), (x_end - 1, 90, tz0 + 1), mount="wall_north")
    wb.route_bunker_cable((x_port + 1, 90, tz1 - 1), (x_end - 1, 90, tz1 - 1), mount="wall_south")

    with wb.create_solver() as solver:
        solver.reserve_corridor(x_port - 4, x_end - 1, flr_y, 3315, 3320, label="east_rail_corridor")
        solver.place_wall_row(["sfz_fadianji", "dian_xiang_6", "sfz_gongjuxiang", "sfz_youtong"], "north", tz0, -3697, -3677, flr_y, gap=3, role="Тоннельное оборудование", group="Восточный тоннель")
        solver.place_wall_row(["sfz_cangkuxiangzi", "sfz_duidiepeijianxiang", "sfz_shuiniguan"], "south", tz1, -3696, -3678, flr_y, gap=3, role="Ремонтный запас пути", group="Восточный тоннель")
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_dishangsanluodemuban"], (-3688, flr_y, 3314), radius=2, seed=441, group="Восточный тоннель")


def build_soviet_railcar_s18(wb: StudioWorkbench):
    """Replace the clunky green/yellow blocky railcar (S18: X=-3892..-3873, Z=3417..3420, Y=86..91)
    with a sleek non-cubic FramedBlocks Soviet passenger/diesel railcar with bogies, curved roof,
    boarding steps, and explorable interior!
    """
    x0, x1 = -3893, -3873  # 21m long along X!
    z0, z1 = 3417, 3420    # 4m wide!
    y_gnd = 85
    y_bogie = 86
    y_flr = 87   # car interior standing floor (platform slab at Y=86 upper / Y=87 floor)
    _allow_box(wb, x0 - 2, x1 + 2, y_gnd, 93, z0 - 2, z1 + 2)

    # Clear old boxy train completely
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            for y in range(y_bogie, 93):
                wb.put((x, y, z), state("air"), force=True)

    # Gravel ballast bed, wooden sleepers & real iron rails at Y=85..86!
    for x in range(x0 - 2, x1 + 3):
        for z in range(z0 - 1, z1 + 2):
            wb.set_block(x, y_gnd - 1, z, "stone")
            is_tie = (z in range(z0, z1 + 1)) and ((x - x0) % 2 == 0)
            wb.set_block(x, y_gnd, z, "dark_oak_planks" if is_tie else "gravel")
        wb.set_block(x, y_bogie, z0, "rail", shape="east_west", waterlogged="false")
        wb.set_block(x, y_bogie, z1, "rail", shape="east_west", waterlogged="false")

    # 2 Continuous Steel Rail Bogies (X=-3890..-3886 and X=-3880..-3876) at Y=86 (NO detached ground cubes!)
    for bogie_xs in (range(-3890, -3885), range(-3880, -3875)):
        for bx in bogie_xs:
            is_wheel = (bx in (bogie_xs.start, bogie_xs.stop - 1))
            wb.put_collapsible((bx, y_bogie, z0), "obsidian" if is_wheel else "nether_bricks", "up", (12, 12, 12, 12) if is_wheel else (9, 9, 9, 9))
            wb.put_collapsible((bx, y_bogie, z1), "obsidian" if is_wheel else "nether_bricks", "up", (12, 12, 12, 12) if is_wheel else (9, 9, 9, 9))
            wb.put_collapsible((bx, y_bogie, z0 + 1), "nether_bricks", "down", (8, 8, 8, 8))
            wb.put_collapsible((bx, y_bogie, z1 - 1), "nether_bricks", "down", (8, 8, 8, 8))
    # Under-car battery/fuel boxes between bogies
    for x in range(-3885, -3880):
        wb.put_collapsible((x, y_bogie, z0 + 1), "nether_bricks", "down", (9, 9, 9, 9))
        wb.put_collapsible((x, y_bogie, z1 - 1), "nether_bricks", "down", (9, 9, 9, 9))

    # Car Body (X=x0..x1, Z=z0..z1): Floor Y=87, Walls Y=88..89, Curved Overhanging Roof Y=90!
    # Interior standing floor is Y=88 (floor deck at Y=87 -> player steps up via stairs on South door X=-3883, Z=3421!)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            # Solid car floor deck at Y=87 (yellow stripe on outer hull edge, wood planks inside!)
            if z in (z0, z1) or x in (x0, x1):
                wb.set_block(x, 87, z, "yellow_terracotta")
            else:
                wb.set_block(x, 87, z, "spruce_planks")

            # Lower wall (Y=88) & Window belt (Y=89)
            on_side = (z in (z0, z1))
            on_end = (x in (x0, x1))
            if on_side or on_end:
                # Side boarding doorway on South wall (Z=z1, X=-3884..-3883) + North doorway (Z=z0, X=-3884..-3883)
                is_door = on_side and (x in (-3884, -3883))
                if is_door:
                    wb.set_block(x, 88, z, "air")
                    wb.set_block(x, 89, z, "air")
                else:
                    wb.set_block(x, 88, z, "green_terracotta")
                    # Clean consistent glass_pane windows along BOTH sides (1-2 single cracked panes max, no ragged gaps!)
                    is_win = (on_side and not on_end and ((x - x0) % 3 in (1, 2))) or (on_end and z in (z0 + 1, z1 - 1))
                    if is_win:
                        wb.set_block(x, 89, z, "glass_pane",
                                     east="true" if on_side else "false", west="true" if on_side else "false",
                                     north="true" if on_end else "false", south="true" if on_end else "false", waterlogged="false")
                    else:
                        wb.set_block(x, 89, z, "green_terracotta")
            else:
                wb.set_block(x, 88, z, "air")
                wb.set_block(x, 89, z, "air")

            # Unified curved Soviet railcar steel roof at Y=90 (cyan_terracotta throughout — NO mismatched end stripe!)
            roof_mat = "cyan_terracotta"
            if z == z0:
                wb.put_collapsible((x, 90, z), roof_mat, "up", (4, 12, 12, 4))
            elif z == z1:
                wb.put_collapsible((x, 90, z), roof_mat, "up", (12, 4, 4, 12))
            else:
                wb.put_collapsible((x, 90, z), roof_mat, "up", (14, 14, 14, 14))
        # Roof ventilation mushroom caps along centerline
        if x in (-3889, -3883, -3877):
            wb.put_collapsible((x, 91, z0 + 1), "gray_wool", "up", (4, 4, 4, 4))

    # Boarding steps on South & North doors (X=-3884..-3883) so player climbs effortlessly from Y=86 into car floor Y=88!
    for sx in (-3884, -3883):
        wb.set_block(sx, 86, z1 + 1, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(sx, 87, z1, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(sx, 86, z0 - 1, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(sx, 87, z0, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")

    # Explorable Railcar Interior (Y=88): stalker stash crates, backpack, medkit, wooden seats & bottles!
    with wb.create_solver() as solver:
        solver.reserve_corridor(-3885, -3882, 88, z0, z1, label="car_vestibule")
        solver.try_place_exact("sfz_cangkuxiangzi", (-3891, 88, z0 + 1), desired_front="east", role="Ящик в вагоне", group="Вагон S18")
        solver.try_place_exact("sfz_lvsebeibao", (-3889, 88, z1 - 1), desired_front="north", role="Рюкзак в вагоне", group="Вагон S18")
        solver.try_place_exact("sfz_yiliaoxiangzi", (-3876, 88, z0 + 1), desired_front="west", role="Аптечка проводника", group="Вагон S18")
        solver.try_place_exact("sfz_gongjuxiang", (-3875, 88, z1 - 1), desired_front="west", role="Инструмент в вагоне", group="Вагон S18")
        solver.try_place_exact("sfz_dengzi", (-3880, 88, z0 + 1), desired_front="south", role="Сиденье в купе", group="Вагон S18")
        solver.place_floor_clutter_cluster(["sfz_shuipinglaji", "sfz_dishangguantou_1", "sfz_laji_4"], (-3887, 88, z0 + 1), radius=2, seed=621, group="Вагон S18")
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_5"], (-3878, 88, z1 - 1), radius=2, seed=622, group="Вагон S18")


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    build_west_electra_tunnel(wb)
    build_east_rail_tunnel(wb)
    build_soviet_railcar_s18(wb)
    return wb


def render_previews(wb: StudioWorkbench, out_dir: Path):
    from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet
    from scene_assets import AssetLibrary

    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        mesh_w = build_gpu_mesh(overlay, hd_assets, (-4282, -4263, 72, 81, 3451, 3489), whitebox=False)
        cams_w = [
            {"label": "1. West Electra Tunnel South Portal", "eye": [-4272.5, 76.2, 3487.0], "target": [-4272.5, 75.5, 3466.0], "fov": 78.0},
            {"label": "2. West Electra Tunnel Vaulted Interior", "eye": [-4272.5, 75.6, 3478.0], "target": [-4272.5, 75.6, 3458.0], "fov": 80.0},
        ]
        imgs = insp.render_views(mesh_w, cams_w, size=(760, 440), outdoor=True)

        mesh_e = build_gpu_mesh(overlay, hd_assets, (-3708, -3668, 85, 97, 3308, 3326), whitebox=False)
        cams_e = [
            {"label": "3. East Railway Tunnel Monumental Portal", "eye": [-3707.5, 90.0, 3323.0], "target": [-3692.0, 89.5, 3317.0], "fov": 76.0},
            {"label": "4. East Railway Tunnel Vault & Cables", "eye": [-3699.0, 89.0, 3317.5], "target": [-3675.0, 89.0, 3317.5], "fov": 80.0},
        ]
        imgs.extend(insp.render_views(mesh_e, cams_e, size=(760, 440), outdoor=True))

        mesh_t = build_gpu_mesh(overlay, hd_assets, (-3896, -3870, 84, 93, 3413, 3424), whitebox=False)
        cams_t = [
            {"label": "5. Soviet Railcar S18 Exterior (SW)", "eye": [-3897.0, 89.5, 3426.0], "target": [-3882.0, 88.2, 3418.5], "fov": 72.0},
            {"label": "6. Soviet Railcar S18 Interior & Steps", "eye": [-3883.5, 89.4, 3418.5], "target": [-3891.5, 88.8, 3418.5], "fov": 80.0},
        ]
        imgs.extend(insp.render_views(mesh_t, cams_t, size=(760, 440), outdoor=True))

        p1 = out_dir / "phase4b_tunnels_train.png"
        make_contact_sheet(imgs, cols=2, title="Phase 4B — West Electra Tunnel, East Rail Tunnel Portal & Soviet Railcar (S18)").save(p1)
        print(f"Saved {p1}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Render GPU previews before writing")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        print(f"Planned edits: {len(wb.edits)}, BEs: {len(wb.bes)}, features: {dict(wb.features)}, props: {len(wb.prop_log)}")
        for lbl, box in [("WEST_TUNNEL", VERIFY_BBOX_WEST), ("EAST_TUNNEL", VERIFY_BBOX_EAST), ("RAILCAR", VERIFY_BBOX_TRAIN)]:
            rep = wb.verify(box, outdoor=True)
            print(f"VERIFY {lbl}: status={rep['status']} counts={rep['counts']}")
            for e in rep.get("errors", [])[:10]:
                print(f"  {lbl} ERR:", e)
        render_previews(wb, args.preview_dir)
        wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-p4b-tunnels-train-",
        description="Cordon Phase 4B: West Electra Underpass Tunnel, East Rail Tunnel Portal & Non-Cubic Soviet Railcar (S18)",
        verify_bbox=VERIFY_BBOX_WEST,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
