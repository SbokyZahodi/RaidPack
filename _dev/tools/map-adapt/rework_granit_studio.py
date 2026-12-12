"""Comprehensive architectural, prop, and narrative overhaul of Complex "Granit" in saves/projecty-world.

Built on _dev/tools/map-studio/arch_kit.py (StudioWorkbench).
Dry-run by default; pass --apply for locked, staged, SHA-256 backed-up write.
Never touches the protected character template (projecty/projecty-world),
examplemod custom doors/bulkheads, existing loot containers, or the garage Urals.
Zero vanilla light-emitting blocks are added (respects Project Y flashlight policy).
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

# Allowed edit volume covering Granit upper, lower, north warehouse, and courtyard
GRANIT_BOUNDS = (-5500, -5445, 65, 84, 2066, 2208)

# Protected bounding boxes (Urals in garage, vault door, bulkhead)
URAL_BOXES = [
    (-5462, -5458, 67, 72, 2085, 2097),
    (-5455, -5451, 67, 72, 2085, 2097),
]


def build_granit_overhaul(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, GRANIT_BOUNDS)
    # Inventory existing props so new loot/props never collide with existing anchors
    wb.scan_existing_props(*GRANIT_BOUNDS)

    # =========================================================================
    # 1. ARMORY (Оружейная / КХО): X -5496..-5480, Z 2122..2134, Y 73..79
    # =========================================================================
    wb.dress_room_shell(
        -5496, -5480, 73, 79, 2122, 2134,
        plinth="magenta_wool",
        dado="green_terracotta",          # Dark military profiled metal panels
        mid_wall="quartz_block",          # Horizontal concrete bunker panels
        upper_wall="gray_wool",           # Vertical concrete slab frieze
        pilaster_mat="redstone_ore",      # Riveted steel structural piers
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",  # Coffered concrete ceiling
        beam_mat="black_concrete",
        beam_axis="z",
        beam_step=4,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.14,
        salt=101,
    )
    wb.add_ceiling_ribs_and_fixtures(
        -5496, -5480, 79, 2122, 2134,
        axis="z", step=4, rib_slab="polished_andesite_slab",
        corbel_stair="stone_brick_stairs", add_dead_lamps=True, lamp_mode="zcraft_deng",
    )
    # Overhead HVAC duct & cable pipes along north wall ceiling
    wb.add_overhead_duct((-5495, 78, 2123), (-5482, 78, 2123))
    wb.add_overhead_pipe((-5495, 78, 2133), (-5482, 78, 2133), material="chain")
    wb.add_wall_vent((-5480, 77, 2123), "west")
    wb.add_wall_vent((-5496, 77, 2123), "east")
    # Wall cable drops & electrical controls near vault door and east entrance
    wb.add_wall_cable_drop(-5496, 2126, 73, 78, panel_y=75, panel_facing="east")
    wb.add_wall_cable_drop(-5496, 2130, 73, 78, panel_y=75, panel_facing="east")
    wb.add_wall_panel_bay((-5496, 75, 2126), "east", "electric")
    wb.add_wall_panel_bay((-5496, 75, 2130), "east", "gauges")
    # Hazard threshold directly before the sealed Vault Door (X=-5496, Z=2127..2129)
    for z in range(2127, 2130):
        wb.set_block(-5495, 72, z, "emerald_ore")
        wb.set_block(-5494, 72, z, "chiseled_stone_bricks")
    # Protective bunker lamp above the vault door
    wb.place_prop("tan_zhao_deng_1", (-5495, 77, 2128), "east",
                  role="Защищённый светильник над дверью хранилища", group="КХО: шлюз хранилища", allow_floating=True)
    # Frame doorways: north warehouse passage (Z=2122, X=-5490..-5488) & south corridor (Z=2134, X=-5486..-5484)
    wb.frame_doorway(wall_axis="z", wall_coord=2122, span_min=-5490, span_max=-5488, y_floor=73, height=4, hazard_threshold=True)
    wb.frame_doorway(wall_axis="z", wall_coord=2134, span_min=-5486, span_max=-5484, y_floor=73, height=4, hazard_threshold=False)
    # Soviet КХО issue-counter security cage above the existing east counter (X=-5481, Z=2126..2132)
    # Leave Z=2127..2131 Y=74..75 open as issue pass-through window, steel bars above & flanking
    for z in range(2126, 2133):
        wb.set_block(-5482, 77, z, "black_concrete")
        wb.set_block(-5482, 78, z, "redstone_ore")
        if z in (2126, 2132):
            for y in range(73, 77):
                if wb.name((-5482, y, z)) in AIR:
                    wb.set_block(-5482, y, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
        else:
            if wb.name((-5482, 76, z)) in AIR:
                wb.set_block(-5482, 76, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    # Upgrade north wall weapon maintenance zone: embedded tool wall + pegboard + electrical conduit
    for x in (-5493, -5492):
        wb.add_wall_panel_bay((x, 74, 2122), "south", "tools")
    wb.place_prop("wu_zi_xiang_3", (-5492, 73, 2123), "south",
                  role="Инструментальная тумба оружейника", group="КХО: пост чистки")
    wb.place_prop("dian_xiang_2", (-5481, 74, 2124), "west",
                  role="Настенный щиток КХО", group="КХО: выдача", allow_floating=True)
    # Cohesive military crate unloading vignette on south side (replaces empty floor void)
    wb.place_prop("wu_zi_xiang_10", (-5492, 73, 2130), "north",
                  role="Вскрытая партия армейских ящиков БК", group="КХО: раскладка БК")
    # Floor wear path from south entrance -> issue counter -> vault door & north warehouse
    wb.paint_floor_wear_path(
        [(x, z) for z in range(2123, 2134) for x in (-5486, -5485, -5484)]
        + [(x, z) for x in range(-5494, -5483) for z in (2128, 2129)],
        y_floor=73, salt=102,
    )
    wb.add_manhole(-5487, 73, 2131)
    # Readable Armory Logbook in a duty barrel next to the issue counter
    wb.place_lore_barrel(
        (-5481, 73, 2125), "west",
        "Журнал КХО «Гранит»",
        "Журнал выдачи КХО «Гранит»",
        "Прапорщик Г. Семёнов",
        [
            "КОМПЛЕКС «ГРАНИТ»\nКХО (Верхний уровень)\n\n02:40. Выдал БК расчёту КПП: 4 цинка 5.45, 2 короба ПКМ. Колонна должна уйти в 04:30.",
            "03:12. Погас основной свет — в дизельной выбило генератор №2. Перешли на фонари.\n\n03:17. Связь с Агропромом пропала. Капитан приказал запереть спецхранилище.",
            "03:24. Замкнул гермодверь хранилища на ключ-карту, лишний боезапас бросили у прилавка.\n\nЕсли кто зайдёт — ключ ушёл с группой в нижний сектор.",
        ],
    )

    # =========================================================================
    # 2. CANTEEN (Столовая и Кухня): X -5465..-5447, Z 2127..2147, Y 73..78
    # =========================================================================
    # Dining Hall (south: Z 2133..2147) — Soviet pale-green dining plaster + tiled floor
    wb.dress_room_shell(
        -5465, -5447, 73, 78, 2132, 2147,
        plinth="brown_glazed_terracotta",
        dado="green_wool",
        mid_wall="white_concrete",
        upper_wall="packed_ice",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="packed_ice",
        beam_mat="gray_wool",
        beam_axis="x",
        beam_step=4,
        floor_base="pink_glazed_terracotta",
        floor_border="brown_glazed_terracotta",
        weather_mats=("purpur_pillar", "clay"),
        weather_chance=0.12,
        salt=201,
    )
    # Kitchen (north: Z 2127..2132) — Soviet turquoise kitchen tile + octagonal floor tile
    wb.dress_room_shell(
        -5465, -5447, 73, 78, 2127, 2132,
        plinth="dark_prismarine",
        dado="prismarine_bricks",
        mid_wall="prismarine_bricks",
        upper_wall="white_concrete",
        pilaster_mat="purple_terracotta",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="cyan_terracotta",
        beam_axis="x",
        beam_step=5,
        floor_base="purpur_block",
        floor_border="dark_prismarine",
        weather_mats=("purpur_pillar", "clay"),
        weather_chance=0.18,
        salt=202,
    )
    wb.add_ceiling_ribs_and_fixtures(
        -5465, -5447, 78, 2127, 2147,
        axis="x", step=4, rib_slab="smooth_stone_slab",
        corbel_stair="stone_brick_stairs", add_dead_lamps=True, lamp_mode="zcraft_deng",
    )
    # Massive stainless-steel exhaust hood over serving line & stove (Z=2130..2132, Y=76..77)
    for x in range(-5461, -5449):
        if wb.name((x, 76, 2132)) in AIR:
            wb.set_block(x, 76, 2132, "cyan_terracotta")
        if wb.name((x, 77, 2132)) in AIR:
            wb.set_block(x, 77, 2132, "cyan_concrete")
        if wb.name((x, 77, 2131)) in AIR:
            wb.set_block(x, 77, 2131, "cyan_terracotta")
    wb.add_overhead_duct((-5455, 77, 2131), (-5455, 77, 2128))
    wb.add_wall_vent((-5455, 76, 2127), "south")
    wb.add_wall_vent((-5447, 76, 2138), "west")
    # Kitchen wall details: Soviet stove accents, gas cylinder, wall medkit near kitchen pass
    wb.add_wall_cable_drop(-5465, 2134, 73, 77, panel_y=75, panel_facing="east")
    wb.place_prop("sfz_qiangshangyiliaoxiang", (-5464, 75, 2135), "east",
                  role="Настенная аптечка столовой", group="Столовая: санитарный пост", allow_floating=True)
    wb.place_prop("sfz_dishangmeiqiguan", (-5448, 73, 2130), "west",
                  role="Газовый баллон кухонной линии", group="Кухня: плита")
    wb.place_prop("tan_zhao_deng_1", (-5456, 76, 2128), "south",
                  role="Светильник над кухонной линией", group="Кухня", allow_floating=True)
    wb.place_prop("sfz_daoxiadehongdengzi", (-5456, 73, 2142), "north",
                  role="Опрокинутый стул после тревоги", group="Столовая: следы эвакуации")
    # Frame dining hall entrance doorways
    wb.frame_doorway(wall_axis="x", wall_coord=-5465, span_min=2141, span_max=2143, y_floor=73, height=4)
    wb.frame_doorway(wall_axis="z", wall_coord=2147, span_min=-5462, span_max=-5460, y_floor=73, height=4)
    # Floor wear path from entrance to serving line and tray return
    wb.paint_floor_wear_path(
        [(x, z) for z in range(2133, 2147) for x in (-5462, -5461)]
        + [(x, z) for x in range(-5462, -5451) for z in (2133, 2134)],
        y_floor=73, wear_mats=("clay", "purpur_pillar"), chance=0.65, salt=203,
    )

    # =========================================================================
    # 3. NORTH WAREHOUSE (Северный склад): X -5496..-5480, Z 2105..2122, Y 73..79
    # =========================================================================
    # Upgrade the flat stone ceiling into industrial steel trusses + hanging lamps
    for x in range(-5495, -5480):
        for z in range(2106, 2122):
            if (z - 2105) % 4 == 0:
                wb.set_if_solid_wall(x, 79, z, "black_concrete")
                if wb.name((x, 78, z)) in AIR:
                    wb.set_block(x, 78, z, "green_stained_glass")  # STALKER steel truss!
            else:
                wb.set_if_solid_wall(x, 79, z, "purple_glazed_terracotta")
    for z in (2109, 2115, 2119):
        if wb.name((-5488, 78, z)) in AIR:
            wb.place_prop("deng_1", (-5488, 78, z), "south", role="Складской светильник", group="Склад: потолок", allow_floating=True)
    wb.add_overhead_duct((-5495, 78, 2106), (-5495, 78, 2120))
    wb.add_wall_vent((-5496, 77, 2110), "east")
    # Add cohesive warehouse cargo cluster + stepladder next to shelving
    wb.place_prop("wu_zi_xiang_10", (-5488, 73, 2110), "south",
                  role="Штабель армейского снабжения", group="Склад: центральный ряд")
    wb.place_prop("ti_zi_1", (-5486, 73, 2116), "west",
                  role="Стремянка у высоких стеллажей", group="Склад: обслуживание")
    wb.place_prop("dian_xiang_2", (-5494, 74, 2116), "east",
                  role="Складской щиток", group="Склад: электрика", allow_floating=True)

    # =========================================================================
    # 4. DIESEL ROOM (Дизельная): X -5465..-5451, Z 2068..2080, Y 67..72
    #    Complete Hero Transformation from empty concrete box -> Industrial Heart
    # =========================================================================
    wb.dress_room_shell(
        -5465, -5451, 67, 72, 2068, 2080,
        plinth="black_concrete",
        dado="nether_bricks",           # Dark rusted steel panels
        mid_wall="cyan_terracotta",     # Dirty streaked sheet metal
        upper_wall="magenta_wool",      # Heavy dark concrete slabs
        pilaster_mat="redstone_ore",    # Riveted steel columns
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="x",
        beam_step=4,
        floor_base="clay",              # Oil-darkened industrial concrete
        floor_border="netherrack",
        weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.22,
        salt=401,
    )
    # Recessed rusty industrial metal grating walkways (orange_concrete) + hazard strips
    wb.add_floor_drain_channel(
        [(x, 2072) for x in range(-5463, -5453)]
        + [(-5459, z) for z in range(2072, 2079)],
        y_floor=67,
    )
    for x in range(-5463, -5453):
        wb.set_block(x, 66, 2071, "emerald_ore")  # Yellow-black hazard border before generators!
    # Frame doorway to Garage (Z=2080, X=-5460..-5458)
    wb.frame_doorway(wall_axis="z", wall_coord=2080, span_min=-5460, span_max=-5458, y_floor=67, height=3, hazard_threshold=True)

    # HERO STRUCTURES: Massive vertical exhaust risers & cooling stacks behind/above BOTH generators
    # Generators sit at (-5462, 67, 2070) and (-5456, 67, 2070).
    for gx in (-5462, -5456):
        # Heavy industrial housing backdrop on north wall (Z=2069) + exhaust column up to ceiling
        for dx in (-1, 0, 1):
            x = gx + dx
            if wb.name((x, 67, 2069)) in AIR:
                wb.set_block(x, 67, 2069, "green_terracotta" if dx == 0 else "black_concrete")
            if wb.name((x, 68, 2069)) in AIR:
                wb.set_block(x, 68, 2069, "white_glazed_terracotta" if dx == 0 else "iron_bars",
                             **({"facing": "south"} if dx == 0 else {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}))
        # Vertical exhaust stack rising straight into overhead collector duct!
        for y in (69, 70, 71):
            if wb.name((gx, y, 2069)) in AIR:
                wb.set_block(gx, y, 2069, "redstone_ore" if y == 69 else "cyan_concrete")
    # Overhead collector exhaust manifold connecting both stacks to wall vent
    wb.add_overhead_duct((-5463, 71, 2069), (-5452, 71, 2069), duct_mat="cyan_concrete", support_every=2)
    wb.add_overhead_pipe((-5464, 71, 2074), (-5452, 71, 2074), material="chain")
    wb.add_overhead_pipe((-5464, 71, 2076), (-5452, 71, 2076), material="iron_bars")
    wb.add_wall_vent((-5451, 70, 2069), "west")
    wb.add_wall_vent((-5465, 70, 2071), "east")

    # Upgrade the east burnt breaker panel (-5452, 68..69, 2074..2076) into a full Soviet switchboard wall
    for z in (2073, 2074, 2075, 2076, 2077):
        wb.add_wall_cable_drop(-5451, z, 67, 71)
    wb.add_wall_panel_bay((-5451, 68, 2073), "west", "gauges")
    wb.add_wall_panel_bay((-5451, 68, 2074), "west", "electric")
    wb.add_wall_panel_bay((-5451, 69, 2075), "west", "electric")
    wb.add_wall_panel_bay((-5451, 68, 2076), "west", "gauges")
    # Scorch damage around burnt contact (-5452, 69, 2075)
    wb.set_block(-5451, 70, 2075, "black_terracotta")
    wb.set_block(-5451, 71, 2075, "black_terracotta")
    # Industrial electrical cabinet + wall conduit + gas cylinder + overhead lights
    wb.place_prop("dian_xiang_5", (-5453, 67, 2071), "west",
                  role="Распределительный электрошкаф дизельной", group="Дизельная: щитовая")
    wb.place_prop("dian_xiang_2", (-5464, 68, 2073), "east",
                  role="Настенная разводка автоматики", group="Дизельная: щитовая", allow_floating=True)
    wb.place_prop("sfz_dishangmeiqiguan", (-5452, 67, 2079), "west",
                  role="Баллон техгаза", group="Дизельная: обслуживание")
    wb.place_prop("tan_zhao_deng_1", (-5459, 70, 2069), "south",
                  role="Светильник над генераторами", group="Дизельная", allow_floating=True)
    wb.place_prop("deng_1", (-5458, 71, 2075), "south",
                  role="Потолочный светильник дизельной", group="Дизельная", allow_floating=True)
    # Readable Chief Mechanic Logbook in barrel next to fuel return workbench
    wb.place_lore_barrel(
        (-5461, 67, 2079), "north",
        "Журнал дизельной №2",
        "Журнал дизельной «Гранит»",
        "Старшина В. Кравцов",
        [
            "ДИЗЕЛЬНАЯ «ГРАНИТ»\nСмена 00:00–08:00\n\n02:55. Заправили УРАЛ №1, канистры оставили на посту выдачи. Генератор №2 греется — давление масла падает.",
            "03:12. Выбило контакт на восточном щите, пошёл едкий дым. Экстренно заглушил резерв.\n\nНа клемме оплавилась изоляция — включать КАТЕГОРИЧЕСКИ ЗАПРЕЩЕНО!",
            "03:19. Из узла связи кричат, что эфир умер. Пошёл в гараж за инструментом и к ребятам на сборы.",
        ],
    )

    # =========================================================================
    # 5. RADIO ROOM (Узел связи): X -5467..-5451, Z 2107..2119, Y 67..72
    #    Complete Hero Transformation from empty classroom -> Soviet Signals Hub
    # =========================================================================
    wb.dress_room_shell(
        -5467, -5451, 67, 72, 2107, 2119,
        plinth="magenta_wool",
        dado="light_blue_wool",         # Dusty Soviet signals blue-gray plaster
        mid_wall="white_concrete",      # Weathered off-white upper plaster
        upper_wall="quartz_block",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="z",
        beam_step=4,
        floor_base="purpur_block",      # Soviet octagonal institutional floor tile
        floor_border="clay",
        weather_mats=("purpur_pillar", "clay"),
        weather_chance=0.16,
        salt=501,
    )
    wb.add_ceiling_ribs_and_fixtures(
        -5467, -5451, 72, 2107, 2119,
        axis="z", step=4, rib_slab="polished_andesite_slab",
        corbel_stair="stone_brick_stairs", add_dead_lamps=True, lamp_mode="zcraft_deng",
    )
    # Dense overhead cable trays converging into the north & east comms wall!
    wb.add_overhead_pipe((-5466, 71, 2109), (-5452, 71, 2109), material="iron_bars")
    wb.add_overhead_pipe((-5466, 71, 2112), (-5452, 71, 2112), material="chain")
    wb.add_overhead_pipe((-5454, 71, 2108), (-5454, 71, 2118), material="iron_bars")
    wb.add_wall_vent((-5451, 70, 2108), "west")

    # HERO WALLS: Full Soviet Radio & Telemetry Wall embedded along north (Z=2107) & east (X=-5451)
    for x in (-5465, -5464, -5463, -5462, -5461, -5460, -5458, -5457, -5456):
        wb.add_wall_cable_drop(x, 2107, 69, 71)
        if x in (-5464, -5462, -5460, -5457):
            wb.add_wall_panel_bay((x, 68, 2107), "south", "radio")      # Soviet dial radio panel
        elif x in (-5463, -5461, -5458):
            wb.set_if_solid_wall(x, 68, 2107, "hay_block", axis="y")    # Soviet radio station rack
            wb.set_if_solid_wall(x, 69, 2107, "orange_glazed_terracotta", facing="south")
    # Tall perforated black server/comm racks (guang_bo_3) flush against north wall (facing=east -> gray back hides in Z=2107!)
    wb.place_prop("guang_bo_3", (-5455, 67, 2108), "east",
                  role="Стойка аппаратуры ЗАС/связи", group="Узел связи: аппаратный ряд")
    wb.place_prop("dian_xiang_5", (-5453, 67, 2108), "south",
                  role="Блок питания радиостанции", group="Узел связи: аппаратный ряд")
    wb.place_prop("dian_xiang_2", (-5466, 68, 2114), "east",
                  role="Коммутационный щит связи", group="Узел связи: электрика", allow_floating=True)
    wb.place_prop("tan_zhao_deng_1", (-5462, 70, 2108), "south",
                  role="Светильник над пультами связи", group="Узел связи", allow_floating=True)
    # Storytelling: desk lamp on briefing table + overturned stool (abrupt exit at 03:17!) + wall medkit
    wb.place_prop("sfz_taidengai", (-5462, 68, 2114), "south",
                  role="Настольная лампа стола инструктажа", group="Узел связи: инструктаж")
    wb.place_prop("sfz_daoxiadehongdengzi", (-5458, 67, 2114), "east",
                  role="Опрокинутый стул после обрыва связи", group="Узел связи: следы эвакуации")
    wb.place_prop("sfz_qiangshangyiliaoxiang", (-5466, 69, 2112), "east",
                  role="Настенная аптечка узла связи", group="Узел связи: вход", allow_floating=True)
    # Frame doorway from lower corridor (X=-5467, Z=2109..2111)
    wb.frame_doorway(wall_axis="x", wall_coord=-5467, span_min=2109, span_max=2111, y_floor=67, height=3)
    wb.paint_floor_wear_path(
        [(x, z) for x in range(-5466, -5454) for z in (2110, 2111)],
        y_floor=67, wear_mats=("clay", "purpur_pillar"), chance=0.70, salt=502,
    )
    # Readable Radio Operator Logbook
    wb.place_lore_barrel(
        (-5458, 67, 2118), "north",
        "Журнал Узла связи",
        "Журнал дежурного радиста — 03:17",
        "Ефрейтор Н. Волков",
        [
            "УЗЕЛ СВЯЗИ «ГРАНИТ»\nЧастота: 47.65 МГц (Резерв)\n\n03:00. НИИ «Агропром» подтвердил приём. Колонне «УРАЛ» дан зелёный коридор на 04:30.",
            "03:12. Скачок напряжения из дизельной — сгорел блок питания стойки №2. Переключился на аккумуляторы.\n\n03:16. На частоте вместо штаба — треск и помехи выброса.",
            "03:17. Связь оборвалась полностью. Приказ о задержке колонны остался на столе.\n\nСобрал шифрблокноты, уходим через нижний коридор.",
        ],
    )

    # =========================================================================
    # 6. QUARTERS (Дежурная смена / Кубрик): X -5495..-5481, Z 2079..2096, Y 67..72
    # =========================================================================
    wb.dress_room_shell(
        -5495, -5481, 67, 72, 2079, 2096,
        plinth="brown_glazed_terracotta",
        dado="green_wool",              # Classic Soviet barracks pale-green oil paint
        mid_wall="white_concrete",      # Peeling off-white upper plaster
        upper_wall="yellow_concrete",   # Damp aged plaster near ceiling
        pilaster_mat="lime_wool",       # Slightly darker green structural ribs
        pilaster_step=4,
        ceiling_mat="packed_ice",
        beam_mat="gray_wool",
        beam_axis="x",
        beam_step=4,
        floor_base="pink_glazed_terracotta",
        floor_border="brown_glazed_terracotta",
        weather_mats=("clay", "purpur_pillar"),
        weather_chance=0.14,
        salt=601,
    )
    # Cozy Soviet dark wood parquet inset under the central briefing/mess table
    for x in range(-5492, -5485):
        for z in range(2085, 2091):
            wb.set_block(x, 66, z, "dark_oak_planks")
    wb.add_ceiling_ribs_and_fixtures(
        -5495, -5481, 72, 2079, 2096,
        axis="x", step=4, rib_slab="smooth_stone_slab",
        corbel_stair="stone_brick_stairs", add_dead_lamps=True, lamp_mode="zcraft_deng",
    )
    wb.add_overhead_pipe((-5494, 71, 2080), (-5494, 71, 2095), material="chain")
    wb.add_wall_vent((-5495, 70, 2087), "east")
    wb.add_wall_cable_drop(-5481, 2086, 67, 71, panel_y=69, panel_facing="west")
    # Bunk alcove wooden wall trim / shelves above beds (Y=69) + personal living details
    for z in (2080, 2095):
        for x in (-5493, -5489, -5484):
            if wb.name((x, 69, z)) in AIR:
                wb.set_block(x, 69, z, "spruce_trapdoor",
                             facing="south" if z == 2080 else "north", half="bottom", open="false", powered="false", waterlogged="false")
    # Wall medkit by door, lamp on common table, overturned stool, extra locker closing awkward wall gap
    wb.place_prop("sfz_qiangshangyiliaoxiang", (-5482, 69, 2092), "west",
                  role="Аптечка дежурной смены", group="Дежурка: вход", allow_floating=True)
    # Extend common table by 1 block for the desk lamp
    wb.set_block(-5487, 67, 2087, "iron_block")
    wb.place_prop("sfz_taidengai", (-5487, 68, 2087), "south",
                  role="Настольная лампа кубрика", group="Дежурка: общий стол")
    wb.place_prop("sfz_daoxiadehongdengzi", (-5488, 67, 2086), "south",
                  role="Опрокинутый стул при подъёме по тревоге", group="Дежурка: общий стол")
    wb.place_prop("sfz_huangsetiepigui_2", (-5494, 67, 2082), "east",
                  role="Личный шкафчик смены", group="Дежурка: ряд шкафчиков")
    wb.place_prop("sfz_huangsetiepigui_2", (-5494, 67, 2092), "east",
                  role="Личный шкафчик смены", group="Дежурка: ряд шкафчиков")
    wb.place_prop("tan_zhao_deng_1", (-5494, 70, 2087), "east",
                  role="Настенный светильник над шкафами", group="Дежурка", allow_floating=True)
    wb.frame_doorway(wall_axis="x", wall_coord=-5481, span_min=2088, span_max=2090, y_floor=67, height=3)
    # Readable Shift Leader Notebook
    wb.place_lore_barrel(
        (-5482, 67, 2085), "west",
        "Тетрадь старшего смены",
        "Перекличка смены «Гранит»",
        "Лейтенант А. Морозов",
        [
            "ДЕЖУРНАЯ СМЕНА «ГРАНИТ»\nСостав: 6 человек.\n\nКойки заправлены, рюкзаки собраны ещё с вечера. По плану — снятие с точки на рассвете.",
            "03:15. Подняли по тревоге: свет погас, из-за периметра слышны выстрелы со стороны КПП.\n\nВторой УРАЛ так и не завели — на ремонте топливный насос.",
            "Приказал всем брать только оружие и индивидуальные аптечки. Вещи оставили в кубрике.",
        ],
    )

    # =========================================================================
    # 7. GARAGE (Ремонтный гараж): X -5467..-5447, Z 2081..2106, Y 67..74
    #    Keep BOTH Urals untouched! Add gantry crane, oil drains, repair wall!
    # =========================================================================
    wb.dress_room_shell(
        -5467, -5447, 67, 74, 2081, 2106,
        plinth="magenta_wool",
        dado="cyan_terracotta",         # Dirty streaked industrial sheet metal
        mid_wall="quartz_block",        # Heavy horizontal concrete slabs
        upper_wall="gray_wool",
        pilaster_mat="black_concrete",  # Heavy dark steel riveted piers
        pilaster_step=5,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="x",
        beam_step=5,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.16,
        salt=701,
        protected_boxes=URAL_BOXES,
    )
    # Oil slicks under BOTH Urals + recessed rusty drain channel down the center mechanic aisle (X=-5457)
    wb.paint_floor_wear_path(
        [(x, z) for x in (-5461, -5460, -5459, -5454, -5453, -5452) for z in range(2087, 2096)],
        y_floor=67, wear_mats=("netherrack", "obsidian", "clay"), chance=0.82, salt=702,
    )
    wb.add_floor_drain_channel([(-5457, z) for z in range(2085, 2099)], y_floor=67)
    wb.add_manhole(-5457, 67, 2101)
    # Overhead steel crane gantry / bridge trusses (Y=72..73) spanning above the Urals!
    for z in (2086, 2091, 2096, 2101):
        for x in range(-5466, -5447):
            if wb.name((x, 73, z)) in AIR:
                wb.set_block(x, 73, z, "black_concrete" if z == 2091 else "green_stained_glass")
    # Hanging chain hoist from central crane bridge at X=-5457, Z=2091 (above the mechanic aisle, clear of trucks!)
    wb.set_block(-5457, 72, 2091, "chain", axis="y", waterlogged="false")
    wb.set_block(-5457, 71, 2091, "chain", axis="y", waterlogged="false")
    wb.set_block(-5457, 70, 2091, "anvil", facing="north")  # Heavy industrial hoist hook block look!
    # Ceiling lamps + overhead exhaust ducts
    for z in (2084, 2089, 2094, 2099, 2103):
        for x in (-5463, -5451):
            if wb.name((x, 73, z)) in AIR:
                wb.place_prop("deng_1", (x, 73, z), "south", role="Гаражный светильник", group="Гараж: потолок", allow_floating=True)
    wb.add_overhead_duct((-5448, 73, 2082), (-5448, 73, 2104))
    wb.add_wall_vent((-5447, 72, 2088), "west")
    wb.add_wall_vent((-5447, 72, 2098), "west")
    # North Repair Wall (Z=2081): STALKER tool pegboards (crafting_table), gauges, red mechanic tool chest, pegboard rack
    for x in (-5464, -5463, -5462):
        wb.add_wall_panel_bay((x, 68, 2081), "south", "tools")
    wb.add_wall_panel_bay((-5455, 68, 2081), "south", "electric")
    wb.add_wall_panel_bay((-5453, 68, 2081), "south", "gauges")
    wb.add_wall_cable_drop(-5455, 2081, 69, 73)
    wb.place_prop("wu_zi_xiang_3", (-5457, 67, 2082), "south",
                  role="Красная инструментальная тележка механика", group="Гараж: пост ремонта")
    wb.place_prop("sfz_qiangjiazi", (-5450, 67, 2082), "south",
                  role="Металлический стенд запчастей", group="Гараж: пост ремонта")
    wb.place_prop("dian_xiang_2", (-5448, 68, 2092), "west",
                  role="Силовой щит гаража", group="Гараж: электрика", allow_floating=True)
    wb.place_prop("sfz_dishangmeiqiguan", (-5448, 67, 2089), "west",
                  role="Баллон сварочного поста", group="Гараж: пост ремонта")
    wb.place_prop("ti_zi_1", (-5464, 67, 2092), "east",
                  role="Стремянка для осмотра кузова УРАЛа", group="Гараж: обслуживание")
    wb.place_prop("tan_zhao_deng_1", (-5463, 70, 2082), "south",
                  role="Рабочий светильник над верстаком", group="Гараж: пост ремонта", allow_floating=True)
    # Frame wide garage gate (X=-5467, Z=2099..2104) with yellow-black hazard threshold!
    wb.frame_doorway(wall_axis="x", wall_coord=-5467, span_min=2099, span_max=2104, y_floor=67, height=4, hazard_threshold=True)

    # =========================================================================
    # 8. LOWER CORRIDOR & BULKHEAD APPROACH: X -5480..-5468, Z 2068..2116, Y 67..73
    # =========================================================================
    # Concrete structural ribs/arches down the tunnel + overhead HVAC & fire pipes leading to granit_bulkhead!
    for z in (2073, 2078, 2083, 2088, 2093, 2098, 2103, 2108):
        for y in range(67, 73):
            wb.set_if_solid_wall(-5480, y, z, "black_concrete" if y == 67 else "gray_wool")
            wb.set_if_solid_wall(-5468, y, z, "black_concrete" if y == 67 else "gray_wool")
        # Overhead arch rib at Y=72 (keep 5m clearance!)
        for x in range(-5479, -5468):
            if wb.name((x, 72, z)) in AIR:
                if x == -5479:
                    wb.set_block(x, 72, z, "stone_brick_stairs", facing="west", half="top")
                elif x == -5469:
                    wb.set_block(x, 72, z, "stone_brick_stairs", facing="east", half="top")
                else:
                    wb.set_block(x, 72, z, "polished_andesite_slab", type="top")
    # Overhead HVAC duct along west ceiling & pipe along east ceiling
    wb.add_overhead_duct((-5479, 72, 2070), (-5479, 72, 2110))
    wb.add_overhead_pipe((-5469, 72, 2070), (-5469, 72, 2110), material="chain")
    for z in (2075, 2085, 2095, 2105):
        if wb.name((-5474, 72, z)) in AIR:
            wb.place_prop("deng_1", (-5474, 72, z), "south", role="Коридорный светильник", group="Нижний коридор", allow_floating=True)
    # Bulkhead Approach Staging (Z=2069..2071 before examplemod:granit_bulkhead at Z=2068)
    for x in range(-5478, -5469):
        wb.set_block(x, 66, 2069, "emerald_ore")           # Yellow-black hazard safety strip
        wb.set_block(x, 66, 2070, "chiseled_stone_bricks")
    # Control panels & protective lamp flanking the bulkhead (never touching granit_bulkhead at X=-5477..-5471!)
    wb.add_wall_panel_bay((-5479, 68, 2068), "south", "electric")
    wb.add_wall_panel_bay((-5469, 68, 2068), "south", "gauges")
    wb.add_wall_cable_drop(-5479, 2068, 69, 72)
    wb.add_wall_cable_drop(-5469, 2068, 69, 72)
    wb.place_prop("tan_zhao_deng_1", (-5474, 72, 2069), "south",
                  role="Аварийный светильник над гермозатвором", group="Гермозатвор", allow_floating=True)
    wb.place_sign((-5479, 69, 2069), "south", ["СЕКТОР ГРАНИТ-2", "ГЕРМОЗАТВОР", "НЕ ОТКРЫВАТЬ", "БЕЗ ПРИКАЗА"])
    # Worn central vehicle/foot track in lower corridor
    wb.paint_floor_wear_path(
        [(x, z) for z in range(2071, 2115) for x in (-5476, -5475, -5473, -5472)],
        y_floor=67, wear_mats=("clay", "netherrack"), chance=0.55, salt=801,
    )

    # =========================================================================
    # 9. COURTYARD, ROAD SLABS, BARRICADES & GUARDHOUSE: X -5496..-5448, Z 2156..2207
    # =========================================================================
    # 9A. Soviet PAG-14 Concrete Slab Driveway (replaces noisy cobblestone sea in central lane!)
    for z in range(2158, 2207):
        for x in range(-5478, -5469):
            cur = wb.name((x, 72, z))
            if cur in AIR or cur.startswith("framedblocks:"):
                continue
            # Curb edges vs weathered concrete slabs with expansion joints every 4 blocks
            if x in (-5478, -5470):
                wb.set_block(x, 72, z, "chiseled_stone_bricks" if z % 3 != 0 else "cobblestone")
            elif z % 4 == 0:
                wb.set_block(x, 72, z, "clay" if det_hash(x, 72, z, 901) < 0.7 else "mossy_cobblestone")
            else:
                h = det_hash(x, 72, z, 902)
                if h < 0.58:
                    wb.set_block(x, 72, z, "quartz_block")
                elif h < 0.84:
                    wb.set_block(x, 72, z, "chiseled_quartz_block")
                else:
                    wb.set_block(x, 72, z, "smooth_stone")
    # Smooth apron concrete pads under loading flanks (reduces cobblestone noise!)
    for x0, x1, z0, z1 in [(-5491, -5481, 2162, 2175), (-5465, -5453, 2162, 2178), (-5463, -5453, 2187, 2197)]:
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                cur = wb.name((x, 72, z))
                if cur in ("minecraft:cobblestone", "minecraft:mossy_cobblestone"):
                    h = det_hash(x, 72, z, 905)
                    wb.set_block(x, 72, z, "smooth_stone" if h < 0.65 else ("clay" if h < 0.88 else "cobblestone"))

    # 9B. Break up the robotic identical straight rows of roadblocks!
    # Remove center blocks in Z=2181 red-white wall to open a staggered vehicle chicane
    for rx in (-5475, -5472, -5466, -5460):
        wb.remove_zcraft_prop((rx, 73, 2181))
    # Open a clear central gate in Z=2201 stone barricade wall (X=-5476, -5473)
    for rx in (-5476, -5473):
        wb.remove_zcraft_prop((rx, 73, 2201))
    # Add Checkpoint Barrier Gateposts + raised barrier arm flanking the driveway at Z=2196!
    for gx in (-5479, -5469):
        wb.set_block(gx, 73, 2196, "emerald_ore")
        wb.set_block(gx, 74, 2196, "black_concrete")
        wb.set_block(gx, 75, 2196, "redstone_ore")
    # Diagonal raised wooden/steel barrier arm above the right gatepost
    wb.set_block(-5469, 76, 2196, "iron_bars", north="false", south="false", east="false", west="true", waterlogged="false")
    wb.set_block(-5470, 76, 2196, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
    wb.set_block(-5471, 77, 2196, "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
    wb.set_block(-5472, 77, 2196, "iron_bars", north="false", south="false", east="true", west="false", waterlogged="false")
    wb.place_sign((-5469, 74, 2197), "south", ["КПП «ГРАНИТ»", "СТОЙ! ПРОПУСК", "ОПАСНАЯ ЗОНА", "ЗАПРЕЩЕНО"])

    # 9C. COMPLETELY REBUILD GUARDHOUSE (Караулка): X -5461..-5456, Z 2189..2195, Y 73..78
    # Clear old ugly cobblestone box (keep interior props like chair/papers by clearing only structure shells)
    for x in range(-5462, -5454):
        for z in range(2188, 2197):
            for y in range(73, 80):
                cur = wb.name((x, y, z))
                if cur in ("minecraft:stone_bricks", "minecraft:stone_slab", "minecraft:cracked_stone_bricks", "minecraft:mossy_stone_bricks"):
                    wb.set_block(x, y, z, "air")
    # Build authentic Soviet Brick + Concrete KPP Guardhouse (X=-5461..-5456, Z=2189..2195)
    # Floor inside KPP
    for x in range(-5461, -5455):
        for z in range(2189, 2196):
            wb.set_block(x, 72, z, "purpur_block" if (x + z) % 2 == 0 else "clay")
    # Walls: brick lower masonry (Y=73), concrete window sills & piers, rusty 4-pane observation windows (ice) at Y=74, concrete lintel Y=75
    for x in range(-5461, -5455):
        for z in range(2189, 2196):
            on_w = (x == -5461)
            on_e = (x == -5456)
            on_n = (z == 2189)
            on_s = (z == 2195)
            if not (on_w or on_e or on_n or on_s):
                continue
            corner = (on_w or on_e) and (on_n or on_s)
            # Door opening on North-West face (X=-5461, Z=2190..2191)
            is_door = on_w and z in (2190, 2191)
            # Observation windows on West (overlooking driveway Z=2192..2194) and South (Z=2195, X=-5460..-5457)
            is_win = (on_w and z in (2192, 2193, 2194)) or (on_s and x in (-5460, -5459, -5458, -5457)) or (on_e and z in (2191, 2192, 2193))
            for y in (73, 74, 75):
                if is_door and y in (73, 74):
                    wb.set_block(x, y, z, "air")
                elif corner:
                    wb.set_block(x, y, z, "black_concrete" if y == 73 else "gray_wool")
                elif y == 73:
                    wb.set_block(x, y, z, "bricks" if det_hash(x, y, z, 910) < 0.72 else "cracked_stone_bricks")
                elif y == 74:
                    if is_win:
                        wb.set_block(x, y, z, "ice")  # STALKER 4-pane rusty metal window frame!
                    else:
                        wb.set_block(x, y, z, "bricks" if det_hash(x, y, z, 911) < 0.65 else "quartz_block")
                elif y == 75:
                    wb.set_block(x, y, z, "quartz_block")  # Concrete lintel band
    # Overhanging flat concrete KPP roof (protrudes 1 block all around: X=-5462..-5455, Z=2188..2196, Y=76)
    for x in range(-5462, -5454):
        for z in range(2188, 2197):
            is_eave = (x in (-5462, -5455) or z in (2188, 2196))
            wb.set_block(x, 76, z, "smooth_stone_slab" if is_eave else "cyan_terracotta", **({"type": "bottom"} if is_eave else {}))
    # Rooftop chimney vent, steel railing & radio antenna mast
    wb.set_block(-5457, 77, 2190, "cyan_concrete")
    wb.set_block(-5457, 78, 2190, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
    for y in (77, 78, 79):
        wb.set_block(-5460, y, 2194, "iron_bars", north="false", south="false", east="false", west="false", waterlogged="false")
    # KPP exterior wall lamp + interior Soviet guard desk & readable KPP Logbook!
    wb.place_prop("tan_zhao_deng_1", (-5462, 75, 2192), "west",
                  role="Наружный фонарь караулки", group="Двор: КПП", allow_floating=True)
    wb.add_wall_panel_bay((-5456, 74, 2194), "west", "radio")
    wb.place_lore_barrel(
        (-5457, 73, 2194), "north",
        "Журнал КПП «Гранит»",
        "Вахтенный журнал КПП «Гранит»",
        "Сержант Д. Ермаков",
        [
            "КПП «ГРАНИТ» — ВНЕШНИЙ ПОСТ\n\n02:10. Выставили заграждения на подъезде, прикрыли левый фланг мешками. Туман с болот лезет к самым воротам.",
            "03:14. В бункере погас свет. В кустах южнее дороги заметили движение — сначала думали мутанты, потом по будке чиркнула очередь.",
            "03:20. Бросили шлагбаум и отошли за гермопортал. Патроны и ящики остались у левого бруствера — под огнём забирать не стали.",
        ],
    )

    # 9D. Soviet PO-2 Ribbed Concrete Perimeter Fence segments + tactical military crate cluster
    for z in range(2182, 2196):
        if wb.name((-5493, 73, z)) in AIR and wb.name((-5493, 72, z)) not in AIR:
            wb.set_block(-5493, 73, z, "brown_terracotta")  # Authentic Soviet PO-2 fence slab!
            if wb.name((-5493, 74, z)) in AIR:
                wb.set_block(-5493, 74, z, "brown_terracotta" if z % 4 != 0 else "gray_wool")
            if wb.name((-5493, 75, z)) in AIR:
                wb.set_block(-5493, 75, z, "cobweb" if z % 2 == 0 else "iron_bars", **({} if z % 2 == 0 else {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}))
    # Cohesive military cargo cluster on left unloading pad
    wb.place_prop("wu_zi_xiang_10", (-5482, 73, 2164), "south",
                  role="Брошенный груз снабжения на разгрузке", group="Двор: левая разгрузка")
    wb.place_prop("sfz_dishangmeiqiguan", (-5455, 73, 2167), "west",
                  role="Баллон у правого поста", group="Двор: правое снабжение")

    wb.notes.append("Overhauled all Granit rooms + courtyard using STALKER_X256 architectural grammar, hero props, and 4 readable lore logbooks.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_granit_overhaul,
        apply=args.apply,
        backup_prefix="projecty-granit-studio-",
        description="Architectural, prop vignette, and narrative overhaul of Complex Granit",
    )


if __name__ == "__main__":
    main()
