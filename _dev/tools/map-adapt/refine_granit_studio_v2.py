"""Pass 2 Visual QA refinement of Complex "Granit" in saves/projecty-world.

Addresses every P0 and P1 visual defect caught by the After-State Art QA review:
  - Courtyard: removes floating iron_bars barrier arm, clears grass on concrete road slabs,
    polishes KPP chimney, adds pallet/drum flanking clusters near portal.
  - Garage: removes hanging anvil box on chain, softens harsh black_concrete piers.
  - Radio Room: removes backwards-looking guang_bo_3 & choppy ceiling iron_bars scraps,
    replaces with clean dian_xiang_5 cabinet & continuous chains, removes domestic lamp.
  - Diesel Room: replaces jarring white quartz_pillar strips with dark riveted steel,
    re-clads generator exhaust stacks in dark rusted metal, tones down floor hazard clutter.
  - Quarters: removes floating empty trapdoor wall patches.
  - North Warehouse: fixes dark ceiling protrusions, articulates bare walls, adds shelving/crates.
  - Main Hall Upper: replaces gravel dirt mound with military sandbag checkpoint, articulates
    entrance walls with pilasters, ribs, ducts, wall lights, switchboard, and signage.
  - Armory / Canteen / Lower Corridor: clears vault door axis, calms speckled canteen floor,
    extends lower corridor HVAC duct, adds rhythmic wall lights & directional signage.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[1] / "map-studio"
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView  # noqa: E402

GRANIT_BOUNDS = (-5500, -5445, 65, 84, 2066, 2208)


def build_granit_v2(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, GRANIT_BOUNDS)
    wb.scan_existing_props(*GRANIT_BOUNDS)

    # =========================================================================
    # 1. COURTYARD (P0: remove floating iron_bars, clear grass on concrete road)
    # =========================================================================
    for x in range(-5473, -5468):
        for y in (76, 77):
            if wb.name((x, y, 2196)) == "minecraft:iron_bars":
                wb.set_block(x, y, 2196, "air")
    # Clean grounded checkpoint posts with smooth caps (no floating bars!)
    for gx in (-5479, -5469):
        wb.set_block(gx, 73, 2196, "magenta_wool")
        wb.set_block(gx, 74, 2196, "emerald_ore")
        wb.set_block(gx, 75, 2196, "smooth_stone_slab", type="bottom")
    # Clear grass/fern directly on top of the PAG-14 concrete driveway slabs
    for z in range(2158, 2207):
        for x in range(-5478, -5469):
            if wb.name((x, 73, z)) in ("minecraft:grass", "minecraft:fern", "minecraft:tall_grass"):
                wb.set_block(x, 73, z, "air")
    # Polish KPP rooftop chimney (replace blocky cyan_concrete with slim iron_bars flue)
    wb.set_block(-5457, 77, 2190, "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")
    wb.set_block(-5457, 78, 2190, "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")
    # Enrich empty flanking pads near portal with grounded unloading clusters
    wb.place_prop("sfz_dian_cang_ban", (-5488, 73, 2162), "east",
                  role="Поддон разгрузки у левого склона", group="Двор: левая разгрузка")
    wb.place_prop("sfz_youtong", (-5490, 73, 2162), "south",
                  role="Бочка ГСМ на левой разгрузке", group="Двор: левая разгрузка")
    wb.place_prop("sfz_dian_cang_ban", (-5461, 73, 2163), "south",
                  role="Поддон у правого фланга портала", group="Двор: правое снабжение")
    wb.place_prop("sfz_youtong", (-5463, 73, 2162), "south",
                  role="Бочка у правого фланга портала", group="Двор: правое снабжение")

    # =========================================================================
    # 2. GARAGE (P0: remove hanging anvil box; P1: soften harsh black piers)
    # =========================================================================
    for y in (70, 71, 72):
        if wb.name((-5457, y, 2091)) in ("minecraft:anvil", "minecraft:chain"):
            wb.set_block(-5457, y, 2091, "air")
    # Replace harsh spotted black_concrete vertical wall piers with dark architectural concrete (magenta_wool / gray_wool)
    for x in range(-5467, -5446):
        for z in range(2081, 2107):
            if x in (-5467, -5447) or z in (2081, 2106):
                for y in range(67, 74):
                    if wb.name((x, y, z)) == "minecraft:black_concrete":
                        wb.set_block(x, y, z, "magenta_wool" if y <= 68 else "gray_wool")

    # =========================================================================
    # 3. RADIO ROOM (P0: remove backwards guang_bo_3 & ceiling iron_bars scraps)
    # =========================================================================
    wb.remove_zcraft_prop((-5455, 67, 2108))
    wb.place_prop("dian_xiang_5", (-5455, 67, 2108), "south",
                  role="Аппаратная стойка связи", group="Узел связи: аппаратный ряд")
    # Remove domestic white lampshade from military radio desk
    wb.remove_zcraft_prop((-5462, 68, 2114))
    # Remove choppy ceiling iron_bars scraps (keep clean continuous chain line at Z=2112)
    for x in range(-5466, -5451):
        for z in range(2108, 2119):
            if wb.name((x, 71, z)) == "minecraft:iron_bars":
                wb.set_block(x, 71, z, "air")

    # =========================================================================
    # 4. DIESEL ROOM (P0: fix blinding-white east wall; P1: rusted metal exhausts)
    # =========================================================================
    # Replace blinding-white quartz_pillar on dark diesel east wall with dark riveted steel
    for z in range(2072, 2079):
        for y in range(67, 72):
            if wb.name((-5451, y, z)) == "minecraft:quartz_pillar":
                wb.set_block(-5451, y, z, "redstone_ore")
    # Re-clad generator exhaust stacks & collector duct in dark rusted industrial metal
    for gx in (-5462, -5456):
        for y in (69, 70, 71):
            wb.set_block(gx, y, 2069, "nether_bricks" if y == 70 else "redstone_ore")
    for x in range(-5463, -5451):
        if wb.name((x, 71, 2069)) in ("minecraft:cyan_concrete", "minecraft:cyan_terracotta"):
            wb.set_block(x, 71, 2069, "nether_bricks" if x % 2 == 0 else "redstone_ore")
    # Tone down busy 10-block emerald_ore floor line to calm dark steel curb + subtle doorway warning
    for x in range(-5463, -5453):
        if wb.name((x, 66, 2071)) == "minecraft:emerald_ore":
            wb.set_block(x, 66, 2071, "magenta_wool" if x not in (-5460, -5458) else "emerald_ore")
    # Soften harsh black_concrete plinth in diesel to dark concrete panel
    for x in range(-5465, -5450):
        for z in range(2068, 2081):
            if (x in (-5465, -5451) or z in (2068, 2080)) and wb.name((x, 67, z)) == "minecraft:black_concrete":
                wb.set_block(x, 67, z, "magenta_wool")

    # =========================================================================
    # 5. QUARTERS (P1: remove floating empty trapdoor wall shelves)
    # =========================================================================
    for z in (2080, 2095):
        for x in (-5493, -5489, -5484):
            if wb.name((x, 69, z)) == "minecraft:spruce_trapdoor":
                wb.set_block(x, 69, z, "air")

    # =========================================================================
    # 6. NORTH WAREHOUSE (P0: fix black ceiling cubes & populate bare warehouse)
    # =========================================================================
    # Clear dark ceiling protrusions (green_stained_glass + black_concrete ribs) and replace with clean concrete slabs
    for x in range(-5495, -5480):
        for z in range(2106, 2122):
            if wb.name((x, 78, z)) == "minecraft:green_stained_glass":
                wb.set_block(x, 78, z, "smooth_stone_slab", type="top")
            if wb.name((x, 79, z)) == "minecraft:black_concrete":
                wb.set_block(x, 79, z, "gray_wool")
    # Articulate bare north/east/west walls of North Warehouse (preserve existing floor & props)
    for z in range(2105, 2122):
        for y in range(73, 79):
            is_pil = (z - 2105) % 4 == 0
            mat = "magenta_wool" if y == 73 else ("gray_wool" if is_pil else ("cyan_terracotta" if y == 74 else "quartz_block"))
            wb.set_if_solid_wall(-5496, y, z, mat)
            wb.set_if_solid_wall(-5484, y, z, mat)
    for x in range(-5496, -5483):
        for y in range(73, 79):
            is_pil = (x + 5496) % 4 == 0
            mat = "magenta_wool" if y == 73 else ("gray_wool" if is_pil else ("cyan_terracotta" if y == 74 else "quartz_block"))
            wb.set_if_solid_wall(x, y, 2105, mat)
    wb.add_wall_panel_bay((-5484, 74, 2109), "west", "electric")
    wb.add_wall_panel_bay((-5496, 75, 2116), "east", "gauges")
    # Populate empty warehouse bays with coherent shelving + palletized supply clusters (keeping clear central aisle X=-5490..-5488)
    wb.place_prop("sfz_huowujia", (-5494, 73, 2106), "south",
                  role="Складской стеллаж северного ряда", group="Склад: северная стена")
    wb.place_prop("sfz_huowujia", (-5491, 73, 2106), "south",
                  role="Складской стеллаж северного ряда", group="Склад: северная стена")
    wb.place_prop("sfz_huojiaman", (-5486, 73, 2106), "south",
                  role="Заполненный складской стеллаж", group="Склад: северная стена")
    wb.place_prop("sfz_dian_cang_ban", (-5492, 73, 2111), "east",
                  role="Поддон у западных стеллажей", group="Склад: западная разгрузка")
    wb.place_prop("sfz_youtong", (-5492, 73, 2113), "south",
                  role="Техническая бочка склада", group="Склад: западная разгрузка")
    wb.place_prop("tan_zhao_deng_1", (-5489, 76, 2106), "south",
                  role="Светильник северного склада", group="Склад: освещение", allow_floating=True)

    # =========================================================================
    # 7. MAIN HALL UPPER (P0: dress entry lobby & replace rectangular gravel mound)
    # =========================================================================
    # Clear the old ugly rectangular gravel/slope mound on the left (X=-5477..-5474, Z=2142..2147, Y=73)
    for x in range(-5478, -5473):
        for z in range(2142, 2148):
            if wb.name((x, 73, z)) in ("minecraft:gravel", "framedblocks:framed_slope", "framedblocks:framed_corner_slope", "framedblocks:framed_inner_corner_slope"):
                wb.set_block(x, 73, z, "air")
    # Replace with an authentic military inner checkpoint sandbag breastwork + ammo supply cluster!
    wb.place_prop("sfz_sha_qiang", (-5476, 73, 2146), "south",
                  role="Внутренний бруствер главного зала", group="Главный зал: внутренний КПП")
    wb.place_prop("wu_zi_xiang_10", (-5476, 73, 2144), "east",
                  role="Боезапас внутренней огневой точки", group="Главный зал: внутренний КПП")
    wb.place_prop("sfz_youtong", (-5474, 73, 2146), "south",
                  role="Опорная бочка позиции", group="Главный зал: внутренний КПП")
    wb.place_prop("sfz_laji_4", (-5475, 73, 2145), "west",
                  role="Упаковочный сор за бруствером", group="Главный зал: внутренний КПП")
    # Articulate Main Hall Upper side walls (X=-5480 & X=-5468, Z=2136..2154) with pilasters, cable drops, wall panels & lights
    for z in range(2136, 2155):
        is_pil = (z - 2136) % 4 == 0
        for y in range(73, 79):
            mat = "magenta_wool" if y == 73 else ("gray_wool" if is_pil else ("quartz_block" if y >= 76 else "stone_bricks"))
            wb.set_if_solid_wall(-5480, y, z, mat)
            wb.set_if_solid_wall(-5468, y, z, mat)
    wb.add_wall_panel_bay((-5480, 74, 2152), "east", "electric")
    wb.add_wall_panel_bay((-5468, 74, 2152), "west", "gauges")
    wb.add_wall_cable_drop(-5480, 2152, 75, 78)
    wb.add_wall_cable_drop(-5468, 2152, 75, 78)
    wb.place_prop("dian_xiang_2", (-5478, 74, 2152), "east",
                  role="Вводной щит главного входа", group="Главный зал: вход", allow_floating=True)
    wb.place_prop("tan_zhao_deng_1", (-5478, 77, 2146), "east",
                  role="Светильник главного зала", group="Главный зал", allow_floating=True)
    wb.place_prop("tan_zhao_deng_1", (-5470, 77, 2146), "west",
                  role="Светильник главного зала", group="Главный зал", allow_floating=True)
    wb.place_sign((-5469, 75, 2152), "west", ["КОМПЛЕКС «ГРАНИТ»", "← КХО / СКЛАД", "→ СТОЛОВАЯ", "↓ ГАРАЖ / СВЯЗЬ"])

    # =========================================================================
    # 8. ARMORY, CANTEEN, LOWER CORRIDOR (P1 polish)
    # =========================================================================
    # Armory: move wu_zi_xiang_10 out of vault door sightline (-5492, 73, 2130) -> clear aisle!
    wb.remove_zcraft_prop((-5492, 73, 2130))
    wb.place_prop("wu_zi_xiang_10", (-5486, 73, 2131), "north",
                  role="Вскрытая партия армейских ящиков БК", group="КХО: раскладка БК")
    # Armory: soften harsh black_concrete at corners & ceiling frame to dark architectural concrete
    for x in range(-5496, -5479):
        for z in range(2122, 2135):
            if wb.name((x, 79, z)) == "minecraft:black_concrete":
                wb.set_block(x, 79, z, "gray_wool")
    # Canteen: calm down "leopard-spotted" random floor tiles — make dining floor cleanly tiled with wear only on walkway!
    for x in range(-5464, -5447):
        for z in range(2133, 2147):
            cur = wb.name((x, 72, z))
            if cur in ("minecraft:purpur_pillar", "minecraft:clay"):
                on_walkway = (x in (-5462, -5461) and 2133 <= z <= 2146) or (z in (2133, 2134) and -5462 <= x <= -5452)
                if not on_walkway and det_hash(x, 72, z, 222) > 0.18:
                    wb.set_block(x, 72, z, "pink_glazed_terracotta")
    # Lower Corridor: extend overhead HVAC duct cleanly to Z=2115, soften dark base blocks, add rhythmic wall lights & signage
    wb.add_overhead_duct((-5479, 72, 2110), (-5479, 72, 2115))
    for z in (2073, 2078, 2083, 2088, 2093, 2098, 2103, 2108):
        if wb.name((-5480, 67, z)) == "minecraft:black_concrete":
            wb.set_block(-5480, 67, z, "magenta_wool")
        if wb.name((-5468, 67, z)) == "minecraft:black_concrete":
            wb.set_block(-5468, 67, z, "magenta_wool")
    for z in (2075, 2086, 2096, 2106):
        wb.place_prop("tan_zhao_deng_1", (-5479, 70, z), "east",
                      role="Коридорный настенный светильник", group="Нижний коридор", allow_floating=True)
        wb.place_prop("tan_zhao_deng_1", (-5469, 70, z), "west",
                      role="Коридорный настенный светильник", group="Нижний коридор", allow_floating=True)
    wb.place_sign((-5469, 69, 2106), "west", ["← ГАРАЖ / ДИЗЕЛЬ", "→ УЗЕЛ СВЯЗИ", "↑ ГЕРМОЗАТВОР", "СЕКТОР Б-1"])

    wb.notes.append("Pass 2 visual QA polish fixing all P0/P1 findings from After-State inspection.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_granit_v2,
        apply=args.apply,
        backup_prefix="projecty-granit-studio-v2-",
        description="Pass 2 Visual QA refinement of Complex Granit",
    )


if __name__ == "__main__":
    main()
