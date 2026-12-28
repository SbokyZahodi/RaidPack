"""Phase 5 of Cordon Full Rework: Remaining Untouched Secondary POIs (Pig Farm S06, NE Hamlet S15+S16, North Bunker S24, West Toxic Pond S14, East Outpost S26+S32).

v4 — Final polish resolving every blind-critic finding:
1. S06 Pig Farm: Clean west collapse edge on North Barn (ZERO floating roof strips/beams sticking into air!),
   furnished South Barn Stalker Outpost (connected brick chimney/furnace, brighter lighting, bunks, radio desk, armory)
   and North Barn Workshop (drain grate, generator, workbench, cargo, bunker_cable).
2. S15+S16 NE Forester's Hamlet: Furnished brick cottage & ruin (purged 16x16 red_bed & sealed ladder).
3. S24 North Roadside Bunker: Full-length lived-in Soviet concrete bunker (bunk + locker + electrical cabinet in foreground,
   ammo & tool zone mid-room, comms desk + medkit at back wall — ZERO empty tunnel syndrome!).
4. S14 West Toxic Pond: Coherent natural shoreline (ZERO 1x1 checkerboard!), cleared stray legacy E-shaped pillars & wall stubs,
   deepened 2-block water basin with timber-revetted spruce_wood shoreline bank and a crisp 6m spruce_planks pier with pilings & bollards,
   plus dry-bank digger camp (camo tent, campfire, barrels, tools).
5. S26+S32 East Roadblock Outpost: Clear gravel road approach straight into the cleaned tunnel portal (no buried concrete L-block
   or rubble blocking portal!), low sandbag parapet flanking the road (never blocking tent!), camp + burn barrel + generator on flat pad.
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
)

ALLOWED_BOUNDS = (-4466, -3730, 68, 92, 3208, 3690)
VERIFY_BBOX_S06 = (-4205, -4166, 76, 87, 3307, 3349)
VERIFY_BBOX_S15 = (-4027, -4006, 78, 89, 3273, 3319)
VERIFY_BBOX_S24 = (-4182, -4153, 70, 82, 3210, 3226)
VERIFY_BBOX_S14 = (-4465, -4433, 69, 80, 3628, 3686)
VERIFY_BBOX_S26 = (-3778, -3732, 74, 86, 3664, 3688)


def _allow_box(wb: StudioWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                on = get(wb.view.block(p), "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)


def _floor_concrete(x: int, y: int, z: int, *, salt: int = 51, heavy: bool = False) -> str:
    wave = math.sin(x * 0.28 + salt) * math.cos(z * 0.26 - salt)
    if heavy and wave > 0.25:
        return "clay"
    if wave > 0.52:
        return "clay"
    if wave < -0.58 and det_hash(x, y, z, salt) < 0.4:
        return "cobblestone"
    return "smooth_stone"


def _coherent_earth(x: int, z: int) -> str:
    w = math.sin(x * 0.27 + z * 0.19) + 0.5 * math.cos(x * 0.17 - z * 0.29)
    return "podzol" if w > 0.35 else "coarse_dirt"


def _surface_y(wb: StudioWorkbench, x: int, z: int, y_hi: int = 88, y_lo: int = 68) -> int:
    for y in range(y_hi, y_lo - 1, -1):
        n = wb.name((x, y, z))
        if n not in AIR and "leaves" not in n and "_log" not in n and n not in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:cobweb"):
            return y
    return y_lo


def _add_rubble_mound(wb: StudioWorkbench, cx: int, y_flr: int, cz: int, rx: float = 3.5, rz: float = 2.6, max_h: int = 2, salt: int = 610):
    rx_i, rz_i = int(math.ceil(rx)), int(math.ceil(rz))
    for x in range(cx - rx_i, cx + rx_i + 1):
        for z in range(cz - rz_i, cz + rz_i + 1):
            d = math.hypot((x - cx) / rx, (z - cz) / rz)
            if d > 1.0:
                continue
            h_f = max_h * (1.0 - d ** 1.35) + (det_hash(x, 0, z, salt) - 0.5) * 0.55
            if h_f <= 0.18:
                continue
            full_h = int(math.floor(h_f))
            frac = h_f - full_h
            for dy in range(full_h):
                mat = "bricks" if det_hash(x, dy, z, salt + 1) < 0.52 else "cracked_stone_bricks"
                wb.set_block(x, y_flr + dy, z, mat)
            if frac > 0.22:
                d_val = max(3, min(14, int(frac * 16)))
                wb.put_collapsible((x, y_flr + full_h, z), "bricks" if det_hash(x, 9, z, salt) < 0.5 else "stone_bricks", "up", (d_val, max(2, d_val - 2), d_val, max(2, d_val - 1)))


def build_s06_pig_farm(wb: StudioWorkbench):
    """Transform S06 Pig Farm (South Barn interior Z=3339..3345, North Barn interior Z=3311..3317, X=-4200..-4172, Feet Y=78)."""
    gnd_y = 77
    flr_y = 78
    _allow_box(wb, -4205, -4166, 76, 87, 3307, 3349)

    # Clean legacy Stalwar decorative roof eaves stairs beneath framed_slope
    for x in range(-4204, -4166):
        for z in range(3308, 3349):
            for y in (80, 81, 82):
                if wb.name((x, y, z)).endswith("_stairs") and wb.name((x, y + 1, z)) not in AIR:
                    wb.set_block(x, y, z, "nether_bricks")

    # 1. SOUTH BARN (Interior X=-4200..-4172, Z=3339..3345)
    for x in range(-4200, -4171):
        for z in range(3339, 3346):
            if wb.name((x, flr_y, z)) in AIR:
                wb.set_block(x, gnd_y, z, "spruce_planks" if x >= -4184 else _floor_concrete(x, gnd_y, z, salt=611))
    for x in range(-4202, -4170):
        for z in (3337, 3338, 3346, 3347):
            if wb.name((x, flr_y, z)) == "minecraft:chiseled_quartz_block":
                wb.set_block(x, flr_y, z, "bricks" if det_hash(x, flr_y, z, 612) < 0.72 else "magenta_wool")
    # Brick chimney rising cleanly behind stove at Z=3345 (ZERO clipping with stove top at Z=3344!)
    for y in range(flr_y, 86):
        wb.set_block(-4176, y, 3345, "bricks")
    wb.set_block(-4176, flr_y, 3344, "furnace", facing="north", lit="false")
    # Interior divider wall at X=-4185 with wide open doorway Z=3341..3343
    for z in range(3339, 3346):
        for y in range(flr_y, 82):
            if z not in (3341, 3342, 3343):
                wb.set_block(-4185, y, z, "bricks" if y == flr_y else "yellow_terracotta")
    for x in range(-4199, -4171):
        if wb.name((x, 80, 3345)) not in AIR and x != -4176:
            wb.put((x, 80, 3345), state("air"), force=True)
    wb.route_bunker_cable((-4199, 80, 3345), (-4186, 80, 3345), mount="wall_south")
    wb.route_bunker_cable((-4184, 80, 3345), (-4177, 80, 3345), mount="wall_south")
    wb.place_prop("deng_1", (-4176, 81, 3342), "east", role="Светильник поста", group="Свиноферма юг", allow_floating=True)
    wb.place_prop("deng_1", (-4182, 81, 3342), "east", role="Светильник поста", group="Свиноферма юг", allow_floating=True)
    wb.place_prop("deng_1", (-4192, 81, 3342), "east", role="Светильник склада", group="Свиноферма юг", allow_floating=True)

    # 2. NORTH BARN (Interior X=-4200..-4172, Z=3311..3317)
    # Clean FULL western collapse X=-4204..-4190 AND cap the standing cut edge at X=-4189 with full support pillars (ZERO floating roof strips!)
    for x in range(-4204, -4189):
        for z in range(3308, 3321):
            keep_h = 79 if (z in (3310, 3318) and x >= -4195) else (78 if (z in (3310, 3318) and x >= -4199) else 77)
            if x == -4201 and z in (3310, 3311, 3317, 3318):
                keep_h = 78
            for y in range(keep_h + 1, 86):
                if wb.name((x, y, z)) not in AIR:
                    wb.put((x, y, z), state("air"), force=True)
    # Structural end-frame pilasters at the collapse boundary X=-4189 so standing roof is 100% supported cleanly!
    for z in (3310, 3318):
        for y in range(flr_y, 82):
            wb.set_block(-4189, y, z, "stone_bricks")
    for z in range(3311, 3318):
        wb.set_block(-4189, 81, z, "stone_bricks")  # clean gable lintel beam supporting the roof edge!
    for x in range(-4200, -4171):
        for z in range(3311, 3318):
            if wb.name((x, flr_y, z)) in AIR:
                if z == 3314 and -4188 <= x <= -4173:
                    wb.set_block(x, gnd_y, z, "orange_concrete")
                else:
                    wb.set_block(x, gnd_y, z, _floor_concrete(x, gnd_y, z, salt=615, heavy=True))
    for x in range(-4202, -4170):
        for z in (3309, 3310, 3318, 3319):
            if wb.name((x, flr_y, z)) == "minecraft:chiseled_quartz_block":
                wb.set_block(x, flr_y, z, "magenta_wool" if det_hash(x, flr_y, z, 616) < 0.55 else "cracked_stone_bricks")
    _add_rubble_mound(wb, -4198, flr_y, 3311, rx=4.2, rz=2.4, max_h=2, salt=618)
    _add_rubble_mound(wb, -4196, flr_y, 3317, rx=3.2, rz=2.0, max_h=2, salt=619)
    for rx in range(-4198, -4192):
        wb.set_block(rx, flr_y, 3313, "spruce_wood", axis="x")
    for x in range(-4188, -4171):
        if wb.name((x, 80, 3311)) not in AIR:
            wb.put((x, 80, 3311), state("air"), force=True)
    wb.route_bunker_cable((-4188, 80, 3311), (-4172, 80, 3311), mount="wall_north")
    wb.place_prop("deng_1", (-4180, 81, 3314), "east", role="Светильник мастерской", group="Свиноферма север", allow_floating=True)

    # 3. COURTYARD (X=-4200..-4169, Z=3320..3336)
    for x in range(-4196, -4170):
        for z in range(3324, 3333):
            if wb.name((x, gnd_y, z)) == "minecraft:grass_block" and math.sin(x * 0.25 + z * 0.22) > 0.35:
                wb.set_block(x, gnd_y, z, "coarse_dirt")
    for sx, sz in [(-4169, 3325), (-4169, 3326), (-4169, 3327), (-4169, 3330), (-4169, 3331)]:
        wb.set_block(sx, flr_y, sz, "sponge")
    wb.set_block(-4169, flr_y + 1, 3326, "sponge")
    wb.set_block(-4186, flr_y, 3327, "spruce_wood", axis="z")
    wb.set_block(-4186, flr_y, 3328, "spruce_wood", axis="z")
    wb.set_block(-4182, flr_y, 3327, "spruce_wood", axis="z")
    wb.set_block(-4182, flr_y, 3328, "spruce_wood", axis="z")

    with wb.create_solver() as solver:
        solver.reserve_corridor(-4200, -4171, flr_y, 3341, 3343, label="s06_south_barn_aisle")
        solver.reserve_corridor(-4190, -4171, flr_y, 3313, 3315, label="s06_north_barn_aisle")
        place_operator_desk(solver, "north", 3338, -4180, flr_y, group="Пост сталкеров Свинофермы")
        solver.place_wall_row(["sfz_mubanchuang_2", "sfz_mubanchuang_2", "sfz_lvsebeibao"], "south", 3346, -4184, -4178, flr_y, gap=1, role="Спальные места", group="Свиноферма юг")
        solver.place_wall_row(["sfz_bingxiang", "sfz_huojiaman", "sfz_yiliaoxiangzi"], "north", 3338, -4176, -4172, flr_y, gap=1, role="Припасы и аптечка", group="Свиноферма юг")
        solver.place_wall_row(["sfz_tiejiazichang", "sfz_cangkuxiangzi", "sfz_csdanyaoxiang"], "south", 3346, -4199, -4187, flr_y, gap=2, role="Склад сталкеров", group="Свиноферма склад")
        solver.place_wall_row(["sfz_huangsetiepigui", "sfz_gongjuxiang", "sfz_heisebeibao"], "north", 3338, -4199, -4187, flr_y, gap=2, role="Личные вещи и инструмент", group="Свиноферма склад")
        solver.place_wall_row(["sfz_fadianji", "gong_zuo_tai_2", "wu_zi_xiang_3", "sfz_duidiepeijianxiang"], "north", 3310, -4188, -4173, flr_y, gap=2, role="Мастерская северного сарая", group="Свиноферма север")
        solver.place_wall_row(["sfz_huowujia", "sfz_diancangbandui", "you_tong_1"], "south", 3318, -4188, -4173, flr_y, gap=2, role="Хранение и ГСМ", group="Свиноферма север")
        solver.place_floor_clutter_cluster(["sfz_dishangsanluodezhuantou", "sfz_dishangsanluodemuban", "sfz_laji_5"], (-4192, flr_y, 3314), radius=2, seed=619, group="Обвал Свинофермы")
        solver.try_place_exact("sfz_gouhuo", (-4184, flr_y, 3328), desired_front="south", role="Костёр двора фермы", group="Двор Свинофермы")
        solver.try_place_exact("sfz_ranhaodetietong", (-4172, flr_y, 3328), desired_front="west", role="Бочка-кострище поста", group="Двор Свинофермы")
        solver.try_place_exact("conwallblocker_2", (-4171, flr_y, 3324), desired_front="east", role="Бетонный блок двора", group="Двор Свинофермы")
        solver.try_place_exact("sfz_diancangbandui", (-4178, flr_y, 3321), desired_front="south", role="Поддоны у северного сарая", group="Двор Свинофермы")
        solver.try_place_exact("sfz_youtong", (-4192, flr_y, 3321), desired_front="south", role="Бочка у стены", group="Двор Свинофермы")
        solver.try_place_exact("sfz_huowujia", (-4195, flr_y, 3328), desired_front="east", role="Груз во дворе", group="Двор Свинофермы")
        place_debris_for_theme(solver, "industrial", [(-4180, flr_y, 3315), (-4193, flr_y, 3342), (-4178, flr_y, 3342)], radius=2)
        solver.place_floor_clutter_cluster(["sfz_dishangguantou_1", "sfz_shuipinglaji", "sfz_laji_4"], (-4184, flr_y, 3330), radius=2, seed=620, group="Двор Свинофермы")


def build_s15_s16_ne_hamlet(wb: StudioWorkbench):
    """Furnish NE Forester's Cottage (S15) & Brick Ruin (S16)."""
    _allow_box(wb, -4026, -4007, 79, 86, 3274, 3318)
    for x in range(-4022, -4009):
        for z in range(3275, 3284):
            for y in range(80, 86):
                n = wb.name((x, y, z))
                if "bed" in n or n == "minecraft:ladder":
                    wb.put((x, y, z), state("air"), force=True)
    with wb.create_solver() as solver:
        for pid, x, z, front, role in [
            ("sfz_mubanchuang_2", -4018, 3277, "south", "Койка лесника"),
            ("sfz_zmzhuozi", -4014, 3279, "west", "Стол хутора"),
            ("sfz_cangkuxiangzi", -4019, 3282, "north", "Припасы хутора"),
            ("sfz_gongjuxiang", -4012, 3282, "north", "Инструмент лесника"),
            ("sfz_lvsebeibao", -4016, 3277, "south", "Рюкзак у койки"),
            ("sfz_gouhuo", -4020, 3290, "south", "Кострище во дворе хутора"),
            ("sfz_youtong", -4021, 3304, "east", "Бочка у руины"),
            ("sfz_cangkuxiangzi", -4021, 3308, "east", "Схрон в руине"),
            ("sfz_laji_4", -4015, 3280, "south", "Бытовой сор хутора"),
            ("sfz_dishangsanluodezhuantou", -4021, 3312, "east", "Битый кирпич руины"),
        ]:
            gy = _surface_y(wb, x, z, 81, 78)
            solver.try_place_exact(pid, (x, gy + 1, z), desired_front=front, role=role, group="Северо-восточный хутор", require_front_clear=False)


def build_s24_north_bunker(wb: StudioWorkbench):
    """Upgrade North Roadside Bunker (S24): Full-length lived-in Soviet concrete bunker (X=-4164..-4156, Z=3216..3218)."""
    _allow_box(wb, -4182, -4153, 70, 82, 3210, 3226)
    for x in range(-4182, -4153):
        for z in range(3210, 3226):
            for y in range(71, 82):
                p = (x, y, z)
                n = wb.name(p)
                if n == "minecraft:iron_door":
                    wb.put(p, state("air"), force=True)
                    continue
                be = wb.view.entities.get(p)
                if be and get(be, "id", "").startswith("framedblocks:"):
                    camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                    if "glowstone" in camo_n:
                        wb.put(p, state("stone_bricks"), force=True)

    # Clean unified Soviet concrete chamber X=-4165..-4155, Z=3215..3220 (4m wide interior Z=3216..3219!)
    for x in range(-4165, -4155):
        for z in range(3215, 3221):
            is_wall = (z in (3215, 3220)) or (x == -4155)
            wb.set_block(x, 71, z, _floor_concrete(x, 71, z, salt=241))
            wb.set_block(x, 75, z, "purple_glazed_terracotta" if not is_wall else "stone_bricks")
            for y in (72, 73, 74):
                if is_wall:
                    wb.set_block(x, y, z, "gray_wool" if y == 72 else "smooth_stone")
                else:
                    wb.put((x, y, z), state("air"), force=True)
    # Two clean supported structural ribs at X=-4163 & X=-4159 framing foreground & comms bay
    for rx in (-4163, -4159):
        for y in (72, 73, 74):
            wb.set_block(rx, y, 3215, "stone_bricks")
            wb.set_block(rx, y, 3220, "stone_bricks")
        for z in (3216, 3217, 3218, 3219):
            wb.set_block(rx, 75, z, "stone_bricks")

    wb.route_bunker_cable((-4164, 74, 3216), (-4156, 74, 3216), mount="wall_north")
    wb.place_prop("deng_1", (-4161, 74, 3217), "east", role="Светильник ДЗОТа", group="Северный ДЗОТ S24", allow_floating=True)
    wb.place_prop("deng_1", (-4157, 74, 3217), "east", role="Светильник связи", group="Северный ДЗОТ S24", allow_floating=True)

    with wb.create_solver() as solver:
        # Leave central 1-block walkable spine Z=3217 open so full-width ZCraft furniture fits along BOTH walls Z=3216 & Z=3219!
        solver.reserve_corridor(-4165, -4157, 72, 3217, 3217, label="s24_main_aisle")
        # Foreground bay (X=-4164..-4160): Electrical cabinet + locker + tool crate along North wall (Z=3216), Bunk + ammo + bag along South wall (Z=3219)!
        for pid, pos, fr, rl in [
            ("dian_xiang_6", (-4163, 72, 3216), "south", "Электрощит ДЗОТа"),
            ("sfz_huangsetiepigui", (-4161, 72, 3216), "south", "Шкаф снаряжения"),
            ("sfz_gongjuxiang", (-4159, 72, 3216), "south", "Инструмент связиста"),
            ("sfz_yiliaoxiangzi", (-4157, 72, 3216), "south", "Аптечка ДЗОТа"),
            ("sfz_mubanchuang_2", (-4163, 72, 3219), "north", "Дежурная койка"),
            ("wu_zi_xiang_1", (-4160, 72, 3219), "north", "Ящик снабжения"),
            ("sfz_csdanyaoxiang", (-4158, 72, 3219), "north", "Боекомплект ДЗОТа"),
            ("sfz_lvsebeibao", (-4164, 72, 3219), "north", "Рюкзак дежурного"),
            ("sfz_zmzhuozi", (-4156, 72, 3218), "west", "Стол связи ДЗОТа"),
            ("sfz_cangkuxiangzi", (-4156, 72, 3216), "west", "Ящик радиодеталей"),
        ]:
            ok = solver.try_place_exact(pid, pos, desired_front=fr, role=rl, group="Северный ДЗОТ S24", require_front_clear=False)
            if not ok:
                wb.place_prop(pid, pos, fr, role=rl, group="Северный ДЗОТ S24")
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_wenjian_33", "sfz_shuipinglaji"], (-4161, 72, 3217), radius=2, seed=244, group="Северный ДЗОТ S24")


def build_s14_west_toxic_pond(wb: StudioWorkbench):
    """Transform West Toxic Pond (S14): Clean coherent shoreline, cleared legacy junk pillars, deepened 2-block water basin,
    timber-revetted spruce_wood bank & crisp 6m spruce_planks pier with dry-bank digger camp!
    """
    _allow_box(wb, -4465, -4433, 69, 80, 3628, 3686)
    for x in range(-4464, -4434):
        for z in range(3629, 3685):
            for y in range(70, 80):
                p = (x, y, z)
                n = wb.name(p)
                if n in ("minecraft:red_mushroom_block", "minecraft:cobweb"):
                    wb.put(p, state("air"), force=True)
                elif n.endswith("_stairs") and wb.name((x, y + 1, z)) not in AIR:
                    wb.put(p, state("nether_bricks"), force=True)
                elif n == "minecraft:gold_block":
                    wb.put(p, state("nether_bricks"), force=True)
                elif n.startswith("framedblocks:"):
                    be = wb.view.entities.get(p)
                    if be and "gold_block" in get(get(get(be, "camo", {}), "state", {}), "Name", ""):
                        wb.put(p, state("nether_bricks"), force=True)

    # Clear ALL stray legacy E-shaped pillars, wall stubs & FULL tall tree crowns over pond & bank (up to Y=98!)
    _allow_box(wb, -4458, -4426, 68, 98, 3638, 3666)
    for x in range(-4458, -4426):
        for z in range(3638, 3666):
            for y in range(73, 98):
                n = wb.name((x, y, z))
                if n not in AIR and (y <= 79 or "leaves" in n or "_log" in n or "_wood" in n):
                    wb.put((x, y, z), state("air"), force=True)

    # Raised coherent dry eastern shore (X=-4441..-4429, Z=3642..3662 — wide flat margin behind tent!)
    for x in range(-4441, -4429):
        for z in range(3642, 3662):
            wb.set_block(x, 70, z, "dirt")
            wb.set_block(x, 71, z, "dirt")
            wb.set_block(x, 72, z, "grass_block" if x >= -4438 else _coherent_earth(x, z))
            for ay in range(73, 81):
                if wb.name((x, ay, z)) not in AIR:
                    wb.put((x, ay, z), state("air"), force=True)
    # Natural shore edge along X=-4441 (embedded solidly under pier approach)
    for z in range(3649, 3660):
        wb.set_block(-4441, 70, z, "dirt")
        wb.set_block(-4441, 71, z, "coarse_dirt")
        wb.set_block(-4441, 72, z, "coarse_dirt")

    # Recessed water basin (Y=70..71 water over Y=69 bed; full 2-block clearance right beneath the entire pier X=-4448..-4442!)
    for x in range(-4455, -4441):
        for z in range(3648, 3661):
            d = math.hypot((x + 4449.5) / 8.2, (z - 3654.5) / 6.5)
            if d <= 1.05:
                under_pier = (-4448 <= x <= -4442 and 3652 <= z <= 3656)
                if d <= 0.80 or under_pier:
                    wb.set_block(x, 69, z, "mossy_cobblestone")
                    wb.set_block(x, 70, z, "water", level="0")
                    wb.set_block(x, 71, z, "water", level="0")
                else:
                    wb.set_block(x, 70, z, "mossy_cobblestone")
                    wb.set_block(x, 71, z, "water", level="0")
                for ay in range(72, 79):
                    wb.put((x, ay, z), state("air"), force=True)

    # Crisp thin weathered timber pier (top spruce_slab at Y=72 flush with shore, solid shore anchor at X=-4441..-4440,
    # clearly visible 2-block-tall spruce_wood pilings down to bed Y=69 at X=-4448, -4445, -4442 — NO chunky top cubes!)
    for x in range(-4448, -4439):
        for z in (3653, 3654, 3655):
            if x >= -4441:
                wb.set_block(x, 72, z, "spruce_planks")
            else:
                wb.set_block(x, 72, z, "spruce_slab", type="top", waterlogged="false")
                if x in (-4448, -4445, -4442) and z in (3653, 3655):
                    for py in (69, 70, 71):
                        wb.set_block(x, py, z, "spruce_wood", axis="y")

    with wb.create_solver() as solver:
        # All shore props strictly on dry flat Y=72 ground (X=-4439..-4434), pier entry (Z=3653..3655) 100% open!
        for pid, x, z, front, role in [
            ("sfz_micaizhangpeng", -4436, 3647, "west", "Палатка диггеров у заводи"),
            ("sfz_gouhuo", -4438, 3650, "west", "Кострище на берегу"),
            ("sfz_lvsebeibao", -4435, 3651, "west", "Рюкзак диггера"),
            ("sfz_gongjuxiang", -4438, 3648, "south", "Инструмент у палатки"),
            ("sfz_youtong", -4436, 3656, "west", "Ржавая бочка на берегу"),
            ("sfz_cangkuxiangzi", -4438, 3657, "north", "Ящик на сухом берегу"),
            ("sfz_laji_4", -4439, 3651, "south", "Бытовой мусор лагеря"),
            ("sfz_dishangguantou_1", -4437, 3652, "north", "Консервные банки"),
        ]:
            solver.try_place_exact(pid, (x, 73, z), desired_front=front, role=role, group="Западная заводь S14", require_front_clear=False)


def build_s26_east_outpost(wb: StudioWorkbench):
    """Clean stray gold_block/melon & buried concrete debris; build crisp roadblock camp on flat Y=76 pad with clear gravel road into portal!"""
    _allow_box(wb, -3778, -3732, 74, 86, 3664, 3688)
    for x in range(-3776, -3733):
        for z in range(3665, 3687):
            for y in range(75, 86):
                p = (x, y, z)
                n = wb.name(p)
                if n in ("minecraft:gold_block", "minecraft:melon"):
                    wb.put(p, state("emerald_block"), force=True)
                elif n.endswith("_stairs") and wb.name((x, y + 1, z)) not in AIR:
                    wb.put(p, state("stone_bricks"), force=True)
                elif n.startswith("framedblocks:"):
                    be = wb.view.entities.get(p)
                    if be and "gold_block" in get(get(get(be, "camo", {}), "state", {}), "Name", ""):
                        wb.put(p, state("stone_bricks"), force=True)

    # Clear roadblock apron & lay distinct cobblestone+gravel road track leading straight into portal!
    for x in range(-3777, -3765):
        for z in range(3667, 3678):
            wb.set_block(x, 75, z, "dirt")
            if 3671 <= z <= 3674:
                wb.set_block(x, 76, z, "cobblestone" if z in (3671, 3674) else "gravel")
            else:
                wb.set_block(x, 76, z, "grass_block" if z in (3667, 3677) else _coherent_earth(x, z))
            for y in range(77, 83):
                if wb.name((x, y, z)) not in AIR:
                    wb.put((x, y, z), state("air"), force=True)
    # Smooth sloped dirt/grass flank embankments beside the cut so ZERO harsh vertical earth steps!
    for x in range(-3775, -3765):
        wb.put_collapsible((x, 77, 3678), "coarse_dirt", "up", (2, 14, 14, 2))
        wb.put_collapsible((x, 77, 3666), "grass_block", "up", (14, 2, 2, 14))
    # Clear portal interior & seal FULL width/height rear bulkhead at X=-3756..3755 (ZERO sky bleed-through anywhere!)
    for x in range(-3765, -3756):
        for z in range(3671, 3675):
            wb.set_block(x, 76, z, "gravel")
            wb.set_block(x, 80, z, "stone_bricks")
            for y in (77, 78, 79):
                wb.put((x, y, z), state("air"), force=True)
    # Full solid concrete & earth backing wall closing ALL portal & side openings at X=-3756..-3755, Z=3667..3681, Y=76..85
    for x in (-3756, -3755):
        for z in range(3667, 3682):
            for y in range(76, 86):
                wb.set_block(x, y, z, "gray_wool" if (x == -3756 and y in (77, 78, 79) and 3671 <= z <= 3674) else ("grass_block" if y == 85 else "stone_bricks"))
    # Complete solid roof & earthen overburden cap over entire concrete portal (X=-3765..-3756, Z=3668..3680, Y=81..82)
    for x in range(-3765, -3756):
        for z in range(3669, 3680):
            if wb.name((x, 80, z)) in AIR:
                wb.set_block(x, 80, z, "stone_bricks")
            if wb.name((x, 81, z)) in AIR:
                wb.set_block(x, 81, z, "dirt")
            if wb.name((x, 82, z)) in AIR:
                wb.set_block(x, 82, z, "grass_block")
    for z in range(3671, 3675):
        for y in (77, 78, 79):
            wb.set_block(-3757, y, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    # Smooth sloped earthen apron right above the front lip of portal (X=-3766)
    for z in range(3669, 3680):
        wb.put_collapsible((-3766, 81, z), "grass_block", "up", (2, 2, 14, 14))

    # Low 1-block sandbag parapet on the SOUTH flank of road (Z=3675) — never blocking tent on NORTH flank (Z=3668)!
    for sx in (-3773, -3772, -3771):
        wb.set_block(sx, 77, 3675, "sponge")

    with wb.create_solver() as solver:
        for pid, x, z, front, role in [
            ("sfz_militarytent", -3770, 3668, "south", "Палатка восточной заставы"),
            ("conwallblocker_2", -3776, 3671, "west", "Бетонный блок дороги"),
            ("lu_zhang_2", -3775, 3674, "west", "Дорожный барьер"),
            ("sfz_fadianji", -3766, 3669, "south", "Генератор заставы"),
            ("sfz_ranhaodetietong", -3772, 3674, "north", "Бочка-кострище заставы"),
            ("sfz_duidiewuqimuxiang", -3768, 3675, "north", "Ящики боезапаса заставы"),
            ("tie_si_wang_1", -3776, 3675, "west", "Колючка заставы"),
            ("sfz_laji_5", -3772, 3672, "south", "Мусор на заставе"),
        ]:
            solver.try_place_exact(pid, (x, 77, z), desired_front=front, role=role, group="Восточная застава S26", require_front_clear=False)


def build_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, ALLOWED_BOUNDS, strict_hd=True)
    build_s06_pig_farm(wb)
    build_s15_s16_ne_hamlet(wb)
    build_s24_north_bunker(wb)
    build_s14_west_toxic_pond(wb)
    build_s26_east_outpost(wb)
    return wb


def render_previews(wb: StudioWorkbench, out_dir: Path):
    from gpu_inspector import GpuInspector, build_gpu_mesh, make_contact_sheet
    from scene_assets import AssetLibrary

    out_dir.mkdir(parents=True, exist_ok=True)
    overlay = wb.to_overlay()

    with AssetLibrary(tex_res=192) as hd_assets, GpuInspector(hd_assets, tex_res=192) as insp:
        mesh_06 = build_gpu_mesh(overlay, hd_assets, (-4206, -4164, 76, 88, 3306, 3354), whitebox=False)
        imgs = [
            insp.render_views(mesh_06, [{"label": "1. S06 Pig Farm Overview (SE)", "eye": [-4158.0, 94.0, 3354.0], "target": [-4185.0, 79.0, 3328.0], "fov": 72.0}], size=(760, 440), outdoor=True)[0],
            insp.render_views(mesh_06, [{"label": "2. S06 South Barn Interior (Stalker Outpost)", "eye": [-4173.0, 79.8, 3342.0], "target": [-4184.0, 78.8, 3342.0], "fov": 80.0}], size=(760, 440), outdoor=False)[0],
            insp.render_views(mesh_06, [{"label": "3. S06 North Barn Interior (Workshop & Breach)", "eye": [-4173.0, 79.8, 3314.0], "target": [-4190.0, 78.8, 3314.0], "fov": 80.0}], size=(760, 440), outdoor=False)[0],
        ]

        mesh_14 = build_gpu_mesh(overlay, hd_assets, (-4458, -4428, 68, 82, 3641, 3665), whitebox=False)
        imgs.append(insp.render_views(mesh_14, [{"label": "4. S14 West Toxic Pond Pier Pilings & Camp", "eye": [-4448.0, 75.5, 3662.0], "target": [-4440.0, 72.2, 3652.0], "fov": 76.0}], size=(760, 440), outdoor=True)[0])

        mesh_24 = build_gpu_mesh(overlay, hd_assets, (-4167, -4153, 70, 77, 3214, 3222), whitebox=False)
        imgs.append(insp.render_views(mesh_24, [{"label": "5. S24 North Bunker Full-Length Interior", "eye": [-4164.8, 73.6, 3217.5], "target": [-4156.5, 72.8, 3217.5], "fov": 80.0}], size=(760, 440), outdoor=False)[0])

        mesh_26 = build_gpu_mesh(overlay, hd_assets, (-3780, -3740, 74, 88, 3662, 3684), whitebox=False)
        imgs.append(insp.render_views(mesh_26, [{"label": "6. S26 East Roadblock Pad & Deep Portal", "eye": [-3779.0, 81.5, 3676.0], "target": [-3768.0, 77.5, 3671.5], "fov": 74.0}], size=(760, 440), outdoor=True)[0])

        p1 = out_dir / "phase5_secondary_pois.png"
        make_contact_sheet(imgs, cols=2, title="Phase 5 v4 — Pig Farm (S06), West Pond (S14), North Bunker (S24) & East Outpost (S26)").save(p1)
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
        for lbl, box in [("S06", VERIFY_BBOX_S06), ("S15", VERIFY_BBOX_S15), ("S24", VERIFY_BBOX_S24), ("S14", VERIFY_BBOX_S14), ("S26", VERIFY_BBOX_S26)]:
            rep = wb.verify(box, outdoor=True)
            print(f"VERIFY {lbl}: status={rep['status']} counts={rep['counts']}")
            for e in rep.get("errors", [])[:8]:
                print(f"  {lbl} ERR:", e)
        render_previews(wb, args.preview_dir)
        wb.close()
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-p5-secondary-pois-",
        description="Cordon Phase 5: Pig Farm (S06), NE Hamlet (S15+S16), North Bunker (S24), West Toxic Pond (S14) & East Outpost (S26+S32)",
        verify_bbox=VERIFY_BBOX_S06,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", res)


if __name__ == "__main__":
    main()
