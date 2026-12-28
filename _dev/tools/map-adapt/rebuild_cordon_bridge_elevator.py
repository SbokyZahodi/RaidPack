"""Phase 4A of Cordon Full Rework: Military Checkpoint Under Collapsed Rail Bridge (S40) & Grain Elevator Complex (S07+S13).

Coordinates:
  - Rail Bridge Military Checkpoint (S40): X=-4154..-4102, Z=3462..3500, Y=73..90
  - Grain Elevator & Brick Drying Hall (S07+S13): X=-4199..-4151, Z=3506..3564, Y=74..92
  (Strictly preserves the iconic collapsed steel truss bridge overhead, the tall Grain Elevator roof silhouette,
  and the previously reworked East Barn at X=-4150..-4135, Z=3506..3526!)

What this rebuild transforms:
1. Military Checkpoint Under Rail Bridge (S40):
   - Removes banned vanilla oak signs ('Voyaki kozli' @ -4108,76,3493 & -4109,76,3486), 200+ cobwebs, and random white cubes.
   - Builds a grounded Soviet concrete Guard Bunker/Post tucked beside the east bridge abutment (observation windows,
     sloped FramedBlocks roof, radio desk, weapon rack, ammo crates, deng_1 lamp).
   - Fortifies the under-bridge crossing with asymmetric sandbag arcs (sponge), concrete blocks (conwallblocker_2),
     road barriers (lu_zhang_2), barbed wire flanks (tie_si_wang_1), generator, burn barrel, and fallen steel truss
     debris directly beneath the broken bridge span — keeping a clean >=5m central highway passage!
2. Grain Elevator Complex & Brick Drying Hall (S07 + S13):
   - Converts the empty grass-floored S13 Brick Hall (X=-4197..-4166, Z=3532..3560, formerly 0 ZCraft props!)
     into a lived-in Soviet grain-dryer workshop + stalker shelter (worn concrete floor, workbenches, generator,
     supply racks, bunker_cable, bunks, campfire corner, and masonry/industrial clutter).
   - Upgrades the Elevator loading yard (X=-4178..-4152, Z=3512..3538): concrete loading apron, pallets, pallet jack,
     dispatch corner, oil drums, sandbag cover, and a detailed FramedBlocks GAZ-53 cargo truck!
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
from vignettes import (  # noqa: E402
    place_debris_for_theme,
    place_operator_desk,
    place_warehouse_wall,
)

ALLOWED_BOUNDS = (-4200, -4100, 72, 92, 3460, 3566)
VERIFY_BBOX_BRIDGE = (-4152, -4103, 73, 88, 3464, 3499)
VERIFY_BBOX_ELEVATOR = (-4199, -4152, 74, 88, 3510, 3563)


def _allow_area(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


def _floor_concrete(x: int, y: int, z: int, *, salt: int = 41, heavy: bool = False) -> str:
    wave = math.sin(x * 0.27 + salt) * math.cos(z * 0.25 - salt * 0.3)
    h = det_hash(x, y, z, salt)
    if heavy and wave > 0.2:
        return "clay" if h < 0.65 else "netherrack"
    if wave > 0.50:
        return "clay"
    if wave < -0.58 and h < 0.4:
        return "cobblestone"
    return "smooth_stone"


def _surface_y(wb: StudioWorkbench, x: int, z: int, y_hi: int = 84, y_lo: int = 72) -> int:
    for y in range(y_hi, y_lo - 1, -1):
        n = wb.name((x, y, z))
        if n not in AIR and "leaves" not in n and "_log" not in n and n not in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:cobweb"):
            return y
    return y_lo


def _build_gaz_cargo_truck(wb: StudioWorkbench, cx: int, y_base: int, z_front: int):
    """Compact FramedBlocks Soviet GAZ-53 blue/rust agricultural cargo truck facing NORTH (-Z), 8m long x 3m wide."""
    x0, x1 = cx - 1, cx + 1
    _allow_area(wb, x0 - 1, x1 + 1, y_base, y_base + 4, z_front - 1, z_front + 8)
    for x in range(x0, x1 + 1):
        for z in range(z_front, z_front + 8):
            for y in range(y_base, y_base + 4):
                wb.put((x, y, z), state("air"), force=True)
            wb.set_block(x, y_base - 1, z, "clay" if x == cx else "smooth_stone")
    # 2 axles (z+1 front, z+6 rear)
    for az in (z_front + 1, z_front + 6):
        wb.put_collapsible((x0, y_base, az), "obsidian", "up", (14, 14, 14, 14))
        wb.put_collapsible((x1, y_base, az), "obsidian", "up", (14, 14, 14, 14))
        wb.put_collapsible((cx, y_base, az), "black_concrete", "down", (8, 8, 8, 8))
    for x in range(x0, x1 + 1):
        wb.put_collapsible((x, y_base, z_front), "black_concrete", "up", (5, 7, 7, 5))
    for z in range(z_front + 2, z_front + 6):
        wb.put_collapsible((cx, y_base, z), "black_concrete", "down", (7, 7, 7, 7))
    # Hood (z_front..z_front+1)
    wb.put_collapsible((cx, y_base + 1, z_front), "black_concrete", "north", (10, 10, 10, 10))
    wb.set_block(cx, y_base + 1, z_front + 1, "light_blue_wool")
    wb.put_collapsible((x0, y_base + 1, z_front + 1), "light_blue_wool", "up", (6, 10, 14, 10))
    wb.put_collapsible((x1, y_base + 1, z_front + 1), "light_blue_wool", "up", (10, 14, 10, 6))
    # Cab (z_front+2..z_front+3)
    for z in (z_front + 2, z_front + 3):
        for x in range(x0, x1 + 1):
            wb.set_block(x, y_base + 1, z, "light_blue_wool")
    wb.set_block(x0, y_base + 2, z_front + 2, "light_blue_wool")
    wb.set_block(x1, y_base + 2, z_front + 2, "light_blue_wool")
    wb.set_block(cx, y_base + 2, z_front + 2, "glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
    for x in range(x0, x1 + 1):
        wb.set_block(x, y_base + 2, z_front + 3, "light_blue_wool")
        wb.put_collapsible((x, y_base + 3, z_front + 2), "white_concrete", "up", (5, 8, 8, 5) if x != cx else (8, 8, 8, 8))
        wb.put_collapsible((x, y_base + 3, z_front + 3), "white_concrete", "up", (5, 8, 8, 5) if x != cx else (8, 8, 8, 8))
    # Wooden agricultural flatbed (z_front+4..z_front+7)
    for z in range(z_front + 4, z_front + 8):
        for x in range(x0, x1 + 1):
            wb.set_block(x, y_base + 1, z, "spruce_planks")
        wb.put_collapsible((x0, y_base + 2, z), "oak_planks", "west", (5, 5, 5, 5))
        wb.put_collapsible((x1, y_base + 2, z), "oak_planks", "east", (5, 5, 5, 5))
    wb.set_block(cx, y_base + 2, z_front + 4, "oak_planks")
    wb.set_block(cx, y_base + 2, z_front + 5, "emerald_block")
    wb.set_block(cx, y_base + 2, z_front + 6, "sponge")  # grain/sandbag cargo!


def build_rail_bridge_checkpoint(wb: StudioWorkbench):
    """Transform the Military Checkpoint under the Collapsed Rail Bridge (S40: X=-4152..-4103, Z=3464..3499)."""
    _allow_area(wb, -4152, -4103, 73, 90, 3464, 3499)

    # 1. Remove banned vanilla oak signs ('Voyaki kozli'), cobwebs, and random scattered white quartz road cubes!
    for x in range(-4152, -4103):
        for z in range(3464, 3499):
            for y in range(74, 90):
                p = (x, y, z)
                n = wb.name(p)
                if "sign" in n or n == "minecraft:cobweb":
                    wb.put(p, state("air"), force=True)
                # Remove random loose white quartz/gray_terracotta blocks sitting isolated on the southern road approach (Z=3480..3496)
                if z >= 3480 and y <= 78 and n in ("minecraft:quartz_block", "minecraft:chiseled_quartz_block", "minecraft:gray_terracotta", "minecraft:nether_quartz_ore"):
                    wb.put(p, state("air"), force=True)

    # 2. Level a clean military checkpoint apron east of the main road (X=-4122..-4106, Z=3475..3492, ground Y=75, feet Y=76)
    # Wait: road center runs around X=-4134..-4125 at Y=74 (feet Y=75)! Let's keep X=-4134..-4125 completely clear!
    post_gnd = 75
    post_flr = 76
    bx0, bx1, bz0, bz1 = -4118, -4110, 3476, 3484
    for x in range(bx0 - 2, bx1 + 2):
        for z in range(bz0 - 1, bz1 + 2):
            wb.set_block(x, post_gnd - 1, z, "stone")
            wb.set_block(x, post_gnd, z, _floor_concrete(x, post_gnd, z, salt=411))
            for y in range(post_flr, post_flr + 6):
                wb.put((x, y, z), state("air"), force=True)

    # Concrete Military Guard Post (X=-4118..-4110, Z=3476..3484, floor Y=76, roof Y=80) facing WEST onto the road!
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            on_x = (x in (bx0, bx1))
            on_z = (z in (bz0, bz1))
            is_corner = on_x and on_z
            if on_x or on_z:
                for y in range(post_flr, post_flr + 4):
                    rel = y - post_flr
                    is_win = (not is_corner) and (rel in (1, 2)) and (
                        (x == bx0 and z in (3478, 3479, 3480))
                        or (z in (bz0, bz1) and x in (-4115, -4114, -4113))
                    )
                    if is_corner:
                        wb.set_block(x, y, z, "magenta_wool" if rel == 0 else "gray_wool")
                    elif is_win:
                        wb.set_block(x, y, z, "iron_bars" if rel == 2 else "air",
                                     north="true" if on_x else "false", south="true" if on_x else "false",
                                     east="true" if on_z else "false", west="true" if on_z else "false", waterlogged="false")
                    elif rel == 0:
                        wb.set_block(x, y, z, "magenta_wool")
                    elif rel == 1:
                        wb.set_block(x, y, z, "green_terracotta")
                    else:
                        wb.set_block(x, y, z, "stone_bricks")
            wb.set_block(x, post_flr + 4, z, "stone_bricks")
    # Overhanging sloped metal roof extending 1 block beyond walls for unmistakable silhouette!
    for x in range(bx0 - 1, bx1 + 2):
        dw = max(3, min(16, 15 - (x - (bx0 - 1))))
        de = max(2, min(16, dw - 1))
        for z in range(bz0 - 1, bz1 + 2):
            wb.put_collapsible((x, post_flr + 5, z), "nether_bricks", "up", (dw, dw, de, de))

    # Doorway on south side of Guard Post (Z=bz1=3484, X=-4116..-4115) + ceiling lamp + cable
    wb.cut_through_portal(wall_axis="z", wall_coord=bz1, thickness=1, span_min=-4116, span_max=-4115, y_floor=post_flr, height=3, frame_mat="black_concrete", arch_chamfer=False)
    wb.place_prop("deng_1", (-4114, post_flr + 3, 3480), "south", role="Светильник КПП моста", group="Блокпост под мостом", allow_floating=True)
    wb.route_bunker_cable((-4117, post_flr + 3, bz0 + 1), (-4111, post_flr + 3, bz0 + 1), mount="wall_north")

    # 3. Asymmetric Sandbag Firing Arcs on flat road verge ONLY (no steep slope stacking!)
    for sx, sz, h in [
        (-4122, 3478, 2), (-4122, 3479, 2), (-4122, 3480, 1), (-4121, 3481, 1),
        (-4122, 3486, 1), (-4121, 3487, 2), (-4120, 3487, 1),
    ]:
        gy = _surface_y(wb, sx, sz, 78, 72)
        for dy in range(1, h + 1):
            wb.set_block(sx, gy + dy, sz, "sponge")

    # 4. Fallen Bridge Steel Truss Wreckage on the West Embankment Edge (X=-4136..-4133, Z=3472..3476, outside road!)
    for x, z in [(-4136, 3473), (-4135, 3474), (-4134, 3474), (-4135, 3475)]:
        gy = _surface_y(wb, x, z, 78, 72)
        wb.set_block(x, gy + 1, z, "nether_bricks" if x == -4135 else "black_concrete")
    gy_top = _surface_y(wb, -4135, 3474, 78, 72)
    wb.put_collapsible((-4135, gy_top + 1, 3474), "nether_bricks", "up", (12, 6, 8, 14))

    # 5. Props inside & around Bridge Military Checkpoint
    with wb.create_solver() as solver:
        solver.reserve_corridor(-4133, -4124, 75, 3465, 3498, label="highway_under_bridge")
        solver.reserve_doorway((-4115, post_flr, bz1), "north", depth=2, half_width=1)

        # Inside Military Guard Post
        place_operator_desk(solver, "west", bx0, 3480, post_flr, group="Пост дежурного под мостом")
        solver.place_wall_row(["sfz_qiangjiazi", "sfz_csdanyaoxiang", "sfz_yiliaoxiangzi"], "east", bx1, 3477, 3483, post_flr, gap=1, role="Оружие и БК поста", group="Блокпост под мостом")
        solver.place_against_wall("sfz_baoxiangui", "north", bz0, range(-4116, -4111), post_flr, role="Сейф командира блокпоста", group="Блокпост под мостом")

        # Exterior checkpoint hardware (barriers, generator, burn barrel, wire, ammo/supply crates)
        def place_ground(pid, x, z, front, role):
            gy = _surface_y(wb, x, z, 78, 72)
            solver.try_place_exact(pid, (x, gy + 1, z), desired_front=front, role=role, group="Блокпост под мостом", require_front_clear=False)

        place_ground("conwallblocker_2", -4123, 3475, "south", "Бетонный блок проезда")
        place_ground("lu_zhang_2", -4123, 3484, "west", "Дорожный барьер")
        place_ground("conwallblocker_2", -4134, 3480, "east", "Западный бетонный блок")
        place_ground("sfz_fadianji", -4113, 3487, "south", "Полевой генератор блокпоста")
        place_ground("sfz_ranhaodetietong", -4119, 3485, "west", "Бочка-кострище военных")
        place_ground("sfz_duidiewuqimuxiang", -4118, 3488, "north", "Ящики снабжения поста")
        place_ground("sfz_youtong", -4110, 3486, "west", "Бочки ГСМ поста")
        place_ground("tie_si_wang_1", -4107, 3482, "south", "Колючая проволока фланг")
        place_ground("tie_si_wang_1", -4137, 3485, "south", "Колючая проволока запад")
        solver.try_place_exact("sfz_dishangsanluodezhuantou", (-4120, post_flr, 3485), desired_front="west", role="Обломки у блокпоста", group="Блокпост под мостом", require_front_clear=False)
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_dishangguantou_1"], (-4118, post_flr, 3486), radius=2, seed=418, group="Блокпост под мостом")


def build_elevator_and_brick_hall(wb: StudioWorkbench):
    """Dress & upgrade S13 Brick Drying Hall (X=-4197..-4166, Z=3532..3560) & S07 Elevator Loading Yard (X=-4178..-4152, Z=3512..3538)."""
    _allow_area(wb, -4199, -4152, 75, 86, 3510, 3563)

    # 1. Lay real worn concrete/plank floors across S13 Brick Hall (West Wing X=-4196..-4186, Z=3533..3549; South Wing X=-4191..-4167, Z=3551..3557)
    gnd_y = 76
    flr_y = 77
    for x in range(-4196, -4185):
        for z in range(3533, 3550):
            # Fill any 1-block depressions in S13 West Wing floor (eliminates ONE_WAY_DROP_TRAP at -4196, 3539)
            if wb.name((x, gnd_y, z)) in AIR:
                wb.set_block(x, gnd_y, z, _floor_concrete(x, gnd_y, z, salt=511, heavy=True))
            elif wb.name((x, flr_y, z)) in AIR and wb.name((x, gnd_y, z)) in ("minecraft:grass_block", "minecraft:dirt", "minecraft:gravel"):
                wb.set_block(x, gnd_y, z, _floor_concrete(x, gnd_y, z, salt=511, heavy=True))
    for x in range(-4191, -4166):
        for z in range(3551, 3558):
            if wb.name((x, flr_y, z)) in AIR and wb.name((x, gnd_y, z)) in ("minecraft:grass_block", "minecraft:dirt", "minecraft:gravel"):
                wb.set_block(x, gnd_y, z, "spruce_planks" if x >= -4176 else _floor_concrete(x, gnd_y, z, salt=512))

    # Concrete loading apron in front of Elevator & between S13 and S07 — smooth coherent slabs (ZERO checkerboard!)
    for x in range(-4182, -4155):
        for z in range(3525, 3545):
            if wb.name((x, gnd_y, z)) in ("minecraft:grass_block", "minecraft:gravel", "minecraft:dirt") and wb.name((x, flr_y, z)) in AIR:
                wb.set_block(x, gnd_y, z, _floor_concrete(x, gnd_y, z, salt=515, heavy=False))

    # Remove old legacy blocky blue/white truck in front of S13 (-4183..-4174, Z=3531..3538) so GAZ-53 is the star!
    for x in range(-4184, -4173):
        for z in range(3530, 3539):
            for y in range(flr_y, flr_y + 5):
                n = wb.name((x, y, z))
                if any(t in n for t in ("wool", "glass", "terracotta", "iron_bars", "framed", "slab", "stairs", "quartz", "emerald_block")):
                    wb.put((x, y, z), state("air"), force=True)

    # 2. Park crisp FramedBlocks GAZ-53 blue agricultural cargo truck in the Elevator loading courtyard (X=-4163..-4161, Z=3529..3536)!
    _build_gaz_cargo_truck(wb, cx=-4162, y_base=flr_y, z_front=3529)

    # 3. Continuous bunker_cable inside S13 West Wing along solid west brick wall (X=-4196, Y=79, Z=3535..3546)
    wb.route_bunker_cable((-4196, 79, 3535), (-4196, 79, 3546), mount="wall_west")

    # 4. Rich Declarative Interiors for S13 Brick Hall + Elevator Yard!
    with wb.create_solver() as solver:
        # Reserve wide openings in S13 West Wing (east side Z=3538..3542) and South Gallery (Z=3553..3555)
        solver.reserve_corridor(-4193, -4185, flr_y, 3538, 3542, label="s13_west_entry")
        solver.reserve_corridor(-4190, -4168, flr_y, 3553, 3555, label="s13_south_gallery_walk")
        solver.reserve_corridor(-4166, -4158, flr_y, 3527, 3538, label="gaz_truck_zone")

        # S13 West Wing (X=-4196..-4186, Z=3533..3549): Grain Dryer Workshop with central bench island!
        solver.place_wall_row(
            ["sfz_fadianji", "wu_zi_xiang_3", "sfz_duidiepeijianxiang"],
            "west", -4197, 3534, 3548, flr_y, gap=2, role="Мастерская зерносушилки", group="Зерносушилка S13",
        )
        solver.place_island_row(["gong_zuo_tai_2", "sfz_gongjuxiang", "sfz_youtong"], -4191, 3545, flr_y, axis="x", front_dir="north", spacing=2, group="Центр мастерской S13")
        solver.place_wall_row(["sfz_huojiaman", "sfz_cangkuxiangzi"], "north", 3532, -4195, -4188, flr_y, gap=1, role="Стеллажи зерносушилки", group="Зерносушилка S13")
        solver.place_wall_row(["sfz_youtong", "sfz_daxinggongjuxiang"], "south", 3550, -4195, -4190, flr_y, gap=1, role="Бочки и инструмент", group="Зерносушилка S13")

        # S13 South Brick Gallery (X=-4191..-4167, Z=3551..3557): Stalker Forward Camp & Supply Cache!
        place_warehouse_wall(solver, "south", 3558, -4190, -4181, flr_y, group="Склад южного крыла S13")
        solver.place_wall_row(["sfz_mubanchuang_2", "sfz_lvsebeibao", "sfz_zmzhuozi", "sfz_yiliaoxiangzi"], "north", 3550, -4179, -4168, flr_y, gap=1, role="Укрытие сталкеров", group="Привал в S13")
        solver.try_place_exact("sfz_gouhuo", (-4174, flr_y, 3556), desired_front="north", role="Кострище сталкеров", group="Привал в S13")
        solver.try_place_exact("sfz_dengzi", (-4172, flr_y, 3556), desired_front="west", role="Сиденье у костра", group="Привал в S13")

        # S07 Elevator Loading Apron & Ground Interior (X=-4178..-4153, Z=3513..3538)
        solver.try_place_exact("sfz_huowujia", (-4173, flr_y, 3527), desired_front="south", role="Мешки и груз на поддоне", group="Двор элеватора")
        solver.try_place_exact("di_niu_1", (-4170, flr_y, 3529), desired_front="west", role="Рохля погрузки", group="Двор элеватора")
        solver.try_place_exact("sfz_diancangbandui", (-4176, flr_y, 3530), desired_front="east", role="Пустые поддоны", group="Двор элеватора")
        solver.try_place_exact("you_tong_1", (-4156, flr_y, 3530), desired_front="west", role="Бочки ГСМ элеватора", group="Двор элеватора")
        solver.try_place_exact("sfz_gongjuxiang", (-4159, flr_y, 3535), desired_front="west", role="Инструмент у грузовика", group="Двор элеватора")
        solver.try_place_exact("sfz_zmzhuozi", (-4175, flr_y, 3521), desired_front="east", role="Весовой пост элеватора", group="Элеватор S07")
        solver.try_place_exact("sfz_cangkuxiangzi", (-4167, flr_y, 3521), desired_front="south", role="Запас элеватора", group="Элеватор S07")

        # Linked floor debris across Brick Hall & Elevator Yard
        place_debris_for_theme(
            solver, "industrial",
            [(-4192, flr_y, 3544), (-4184, flr_y, 3554), (-4173, flr_y, 3532), (-4158, flr_y, 3533)],
            radius=2,
        )
        solver.place_floor_clutter_cluster(["sfz_dishangsanluodezhuantou", "sfz_dishangsanluodemuban", "sfz_dishangguantou_1"], (-4175, flr_y, 3554), radius=2, seed=521, group="Привал в S13")


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    build_rail_bridge_checkpoint(wb)
    build_elevator_and_brick_hall(wb)
    return wb


def render_previews(wb: StudioWorkbench, out_dir: Path):
    from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet
    from scene_assets import AssetLibrary

    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        mesh_b = build_gpu_mesh(overlay, hd_assets, (-4154, -4102, 72, 92, 3462, 3500), whitebox=False)
        cams_b = [
            {"label": "1. Rail Bridge Military Post (South POV)", "eye": [-4128.0, 82.0, 3504.0], "target": [-4122.0, 77.5, 3478.0], "fov": 74.0},
            {"label": "2. Under Bridge Road & Guard Bunker (NW)", "eye": [-4132.0, 78.5, 3466.0], "target": [-4118.0, 77.0, 3482.0], "fov": 78.0},
            {"label": "3. Guard Bunker Interior (Y=76)", "eye": [-4115.0, 77.6, 3483.5], "target": [-4114.0, 77.2, 3477.5], "fov": 80.0},
        ]
        imgs = insp.render_views(mesh_b, cams_b, size=(760, 440), outdoor=True)

        mesh_e = build_gpu_mesh(overlay, hd_assets, (-4199, -4151, 74, 92, 3510, 3564), whitebox=False)
        cams_e = [
            {"label": "4. Elevator Yard & GAZ-53 Truck (SE)", "eye": [-4151.0, 86.0, 3548.0], "target": [-4172.0, 78.5, 3528.0], "fov": 74.0},
            {"label": "5. S13 Brick Hall Workshop Interior", "eye": [-4186.0, 78.8, 3541.0], "target": [-4196.0, 78.0, 3541.0], "fov": 80.0},
            {"label": "6. S13 South Gallery Stalker Camp", "eye": [-4188.0, 78.8, 3554.0], "target": [-4170.0, 78.0, 3554.0], "fov": 80.0},
        ]
        imgs.extend(insp.render_views(mesh_e, cams_e, size=(760, 440), outdoor=True))

        p1 = out_dir / "phase4a_bridge_elevator.png"
        make_contact_sheet(imgs, cols=2, title="Phase 4A — Rail Bridge Military Checkpoint (S40) & Elevator Complex (S07+S13)").save(p1)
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
        rep_b = wb.verify(VERIFY_BBOX_BRIDGE, outdoor=True)
        print(f"VERIFY BRIDGE: status={rep_b['status']} counts={rep_b['counts']}")
        for e in rep_b.get("errors", [])[:15]:
            print("  BRIDGE ERR:", e)
        rep_e = wb.verify(VERIFY_BBOX_ELEVATOR, outdoor=True)
        print(f"VERIFY ELEVATOR: status={rep_e['status']} counts={rep_e['counts']}")
        for e in rep_e.get("errors", [])[:15]:
            print("  ELEVATOR ERR:", e)
        render_previews(wb, args.preview_dir)
        wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-p4a-bridge-elevator-",
        description="Cordon Phase 4A: Military Checkpoint under Collapsed Rail Bridge (S40) & Elevator Complex (S07+S13)",
        verify_bbox=VERIFY_BBOX_BRIDGE,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
