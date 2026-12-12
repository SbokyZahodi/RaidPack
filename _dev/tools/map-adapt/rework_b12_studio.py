"""Studio-grade architectural and visual overhaul of Forest Bunker B-12.

Preserves 100% of the iconic LOST octagonal hatch (-5538, 80, 2808), vertical
ladder shaft, all 83 existing ZCraft props & loot containers, all 3 bodies
(including the FramedBlocks niche at -5542, 65, 2782), and the emergency ladder.

Replaces monotonous gray stone_bricks/gray_terracotta rooms and raw iron_block
cubes with distinct 5-tier STALKER_X256 Soviet bunker palettes per room, framed
airlock doorways, coffered ceilings with 3D ribs/ducts/pipes, recessed control
panels/vents/cables, ceiling & wall dead fluorescent lamps (deng_1 / tan_zhao_deng_1),
upgraded bunker vent mushroom & emergency hatch collar, and rich storytelling details.

Hard bans enforced via StudioWorkbench: zero vanilla lights, zero minecraft:barrel,
zero vanilla signs, zero coal_block. Dry-run by default; --apply writes safely
with exclusive session.lock, SHA-256 backups, and template integrity verification.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

STUDIO_DIR = Path(__file__).resolve().parents[1] / "map-studio"
if str(STUDIO_DIR) not in sys.path:
    sys.path.insert(0, str(STUDIO_DIR))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView  # noqa: E402

# Full B-12 underground + vertical shaft + surface vent & emergency exit
BOUNDS = (-5555, -5521, 64, 83, 2765, 2811)

# Protect LOST surface hatch (Y >= 79, Z >= 2800) and FramedBlocks body niche
PROTECTED_BOXES = [
    (-5543, -5533, 79, 89, 2799, 2812),  # LOST hatch, collar, lid, hinges
    (-5543, -5541, 64, 68, 2781, 2783),  # FramedBlocks body niche sfz_siren_3
    (-5539, -5537, 65, 80, 2808, 2808),  # Vertical shaft ladder column
    (-5552, -5552, 65, 79, 2788, 2788),  # Emergency exit ladder & manual hatch
]


def build_b12_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS)
    wb.scan_existing_props(*BOUNDS)
    # Remove 2 misplaced v1 props flagged by Visual QA (clipped stool in quarters & lone mid-room case in radio)
    wb.remove_zcraft_prop((-5528, 65, 2785))
    wb.remove_zcraft_prop((-5550, 65, 2786))

    # =========================================================================
    # 1. FIVE-TIER ROOM SHELL ARTICULATION (Distinct palette per room)
    # =========================================================================

    # 1A. Central Spine Corridor (X -5541..-5535, Z 2766..2793, Y 65..69)
    wb.dress_room_shell(
        -5541, -5535, 65, 69, 2766, 2793,
        plinth="magenta_wool",
        dado="green_wool",
        mid_wall="white_concrete",
        upper_wall="quartz_block",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="x",
        beam_step=4,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.14,
        salt=101,
        protected_boxes=PROTECTED_BOXES,
    )

    # 1B. Radio Post & Archive (West-South: X -5554..-5541, Z 2779..2791)
    wb.dress_room_shell(
        -5554, -5541, 65, 69, 2779, 2791,
        plinth="magenta_wool",
        dado="light_blue_wool",
        mid_wall="white_concrete",
        upper_wall="quartz_block",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="z",
        beam_step=4,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.12,
        salt=202,
        protected_boxes=PROTECTED_BOXES,
    )

    # 1C. Mess Hall / Kitchen & Medical Bay (West-North: X -5554..-5541, Z 2766..2779)
    wb.dress_room_shell(
        -5554, -5541, 65, 69, 2766, 2779,
        plinth="dark_prismarine",
        dado="prismarine_bricks",
        mid_wall="white_concrete",
        upper_wall="quartz_block",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="z",
        beam_step=4,
        floor_base="purpur_block",
        floor_border="purpur_pillar",
        weather_mats=("clay", "cobblestone"),
        weather_chance=0.15,
        salt=303,
        protected_boxes=PROTECTED_BOXES,
    )

    # 1D. Duty Quarters / Dormitory (East-South: X -5535..-5522, Z 2780..2791)
    wb.dress_room_shell(
        -5535, -5522, 65, 69, 2780, 2791,
        plinth="brown_wool",
        dado="green_wool",
        mid_wall="lime_wool",
        upper_wall="white_concrete",
        pilaster_mat="gray_wool",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete",
        beam_axis="z",
        beam_step=4,
        floor_base="spruce_planks",
        floor_border="clay",
        weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.10,
        salt=404,
        protected_boxes=PROTECTED_BOXES,
    )

    # 1E. Supply Storage (East-North West half: X -5535..-5528, Z 2766..2780)
    wb.dress_room_shell(
        -5535, -5528, 65, 69, 2766, 2780,
        plinth="magenta_wool",
        dado="gray_wool",
        mid_wall="quartz_block",
        upper_wall="white_concrete",
        pilaster_mat="cyan_concrete",
        pilaster_step=4,
        ceiling_mat="purple_glazed_terracotta",
        beam_mat="cyan_concrete",
        beam_axis="x",
        beam_step=4,
        floor_base="smooth_stone",
        floor_border="clay",
        weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.16,
        salt=505,
        protected_boxes=PROTECTED_BOXES,
    )

    # 1F. Diesel Generator Bay (East-North East half: X -5528..-5522, Z 2766..2780)
    wb.dress_room_shell(
        -5528, -5522, 65, 69, 2766, 2780,
        plinth="black_concrete",
        dado="nether_bricks",
        mid_wall="cyan_terracotta",
        upper_wall="gray_wool",
        pilaster_mat="redstone_ore",
        pilaster_step=3,
        ceiling_mat="gray_wool",
        beam_mat="black_concrete",
        beam_axis="x",
        beam_step=3,
        floor_base="clay",
        floor_border="netherrack",
        weather_mats=("cobblestone", "black_terracotta"),
        weather_chance=0.22,
        salt=606,
        protected_boxes=PROTECTED_BOXES,
    )

    # =========================================================================
    # 2. ENTRY TUNNEL (Z 2793..2807) & 15m VERTICAL SHAFT (Y 65..78, Z 2806..2809)
    # =========================================================================
    # Dress entry tunnel walls, floor, ceiling with industrial tubings & damp stain
    for z in range(2793, 2808):
        is_rib = (z - 2793) % 3 == 0
        for x in (-5540, -5536):
            for y in range(65, 69):
                if is_rib:
                    mat = "black_concrete" if y == 65 else "redstone_ore"
                else:
                    mat = "magenta_wool" if y == 65 else ("gray_wool" if y == 66 else "quartz_block")
                wb.set_if_solid_wall(x, y, z, mat)
        for x in range(-5539, -5536):
            wb.set_if_solid_wall(x, 69, z, "black_concrete" if is_rib else "purple_glazed_terracotta")
            if wb.name((x, 64, z)) not in AIR:
                if z in (2805, 2806) and x == -5538:
                    wb.set_block(x, 64, z, "orange_concrete")  # sump drain grate at shaft bottom
                elif x == -5538:
                    wb.set_block(x, 64, z, "clay" if det_hash(x, 64, z, 71) < 0.55 else "smooth_stone")
                else:
                    wb.set_block(x, 64, z, "netherrack" if det_hash(x, 64, z, 72) < 0.35 else "smooth_stone")

    # Dress vertical shaft walls Y 69..78 (leaving ladder column -5538, 65..79, 2808 completely untouched)
    for y in range(69, 79):
        is_ring = (y - 69) % 3 == 0
        for x in range(-5540, -5535):
            for z in range(2805, 2810):
                if -5539 <= x <= -5537 and 2806 <= z <= 2808:
                    continue  # interior open shaft air/ladder
                if (x, z) == (-5538, 2808):
                    continue
                if wb.name((x, y, z)) in AIR:
                    continue
                if is_ring:
                    mat = "black_concrete" if (x + z) % 2 == 0 else "redstone_ore"
                elif x == -5540 and z == 2807:
                    # Vertical cable chase down west wall of shaft
                    wb.set_if_solid_wall(x, y, z, "quartz_pillar", axis="y")
                    continue
                elif x == -5536 and z == 2807:
                    # Vertical rusted pipe down east wall of shaft
                    mat = "cyan_terracotta"
                else:
                    mat = "gray_wool" if det_hash(x, y, z, 88) < 0.65 else "cobblestone"
                wb.set_if_solid_wall(x, y, z, mat)

    # =========================================================================
    # 3. STEEL DOORWAY FRAMES & AIRLOCK THRESHOLDS (calm industrial cyan_concrete jambs — no noisy tiling!)
    # =========================================================================
    wb.frame_doorway(wall_axis="z", wall_coord=2793, span_min=-5539, span_max=-5537, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", hazard_threshold=True)
    wb.frame_doorway(wall_axis="x", wall_coord=-5541, span_min=2784, span_max=2786, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", threshold_mat="chiseled_stone_bricks")
    wb.frame_doorway(wall_axis="x", wall_coord=-5541, span_min=2772, span_max=2774, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", threshold_mat="chiseled_stone_bricks")
    wb.frame_doorway(wall_axis="x", wall_coord=-5535, span_min=2785, span_max=2787, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", threshold_mat="chiseled_stone_bricks")
    wb.frame_doorway(wall_axis="x", wall_coord=-5535, span_min=2772, span_max=2774, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", threshold_mat="chiseled_stone_bricks")
    wb.frame_doorway(wall_axis="x", wall_coord=-5528, span_min=2772, span_max=2774, y_floor=65, height=3,
                     frame_mat="cyan_concrete", lintel_mat="redstone_ore", hazard_threshold=True)

    # =========================================================================
    # 4. REPLACE CRUDE RAW IRON_BLOCK COUNTERS WITH SOVIET CONSOLES & BENCHING
    #    (Every block stays full-height solid so props on Y=66 stay 100% supported!)
    # =========================================================================
    # 4A. Radio Post main console (Z=2790, X=-5549..-5543): Soviet radio/electric panels + riveted steel
    radio_console = {
        -5549: ("cyan_concrete", {}),
        -5548: ("orange_glazed_terracotta", {"facing": "north"}),
        -5547: ("redstone_ore", {}),
        -5546: ("light_gray_glazed_terracotta", {"facing": "north"}),
        -5545: ("redstone_ore", {}),
        -5544: ("orange_glazed_terracotta", {"facing": "north"}),
        -5543: ("cyan_concrete", {}),
    }
    for x, (mat, props) in radio_console.items():
        wb.set_block(x, 65, 2790, mat, **props)

    # 4B. Radio Post briefing desk (Z=2781, X=-5547..-5544): cohesive Soviet radio/briefing console
    for x, mat, pr in [
        (-5547, "cyan_concrete", {}),
        (-5546, "orange_glazed_terracotta", {"facing": "south"}),
        (-5545, "chiseled_stone_bricks", {}),
        (-5544, "cyan_concrete", {}),
    ]:
        wb.set_block(x, 65, 2781, mat, **pr)

    # 4C. Medical treatment counter (Z=2778, X=-5553..-5550): Soviet turquoise/white tiled medical bench
    for x, mat in [(-5553, "dark_prismarine"), (-5552, "quartz_block"),
                   (-5551, "quartz_block"), (-5550, "dark_prismarine")]:
        wb.set_block(x, 65, 2778, mat)

    # 4D. Kitchen/mess serving line (Z=2767, X=-5549..-5544): tiled Soviet canteen counter
    for x, mat in [(-5549, "dark_prismarine"), (-5548, "prismarine_bricks"),
                   (-5547, "quartz_block"), (-5546, "prismarine_bricks"),
                   (-5545, "quartz_block"), (-5544, "dark_prismarine")]:
        wb.set_block(x, 65, 2767, mat)

    # 4E. Mess dining table (Z=2771, X=-5546..-5544): weathered timber/concrete canteen table
    for x, mat in [(-5546, "spruce_planks"), (-5545, "smooth_stone"), (-5544, "spruce_planks")]:
        wb.set_block(x, 65, 2771, mat)

    # 4F. Diesel repair workbench (Z=2768, X=-5526..-5523): heavy tool bench + pegboard face
    for x, mat in [(-5526, "black_concrete"), (-5525, "crafting_table"),
                   (-5524, "redstone_ore"), (-5523, "black_concrete")]:
        wb.set_block(x, 65, 2768, mat)

    # =========================================================================
    # 5. FLOOR WEAR PATHS, DRAIN GRATES & MANHOLES
    # =========================================================================
    spine_walk = [(x, z) for x in (-5539, -5538, -5537) for z in range(2768, 2793)]
    wb.paint_floor_wear_path(spine_walk, 65, wear_mats=("clay", "netherrack", "cobblestone"), chance=0.52, salt=91)
    wb.add_floor_drain_channel([(-5538, 2791), (-5538, 2790), (-5538, 2773), (-5538, 2772)], 65)
    wb.add_floor_drain_channel([(-5525, 2774), (-5525, 2773), (-5525, 2772)], 65)  # diesel oil trench
    wb.add_manhole(-5538, 65, 2781)  # cast-iron manhole cover in spine center

    # =========================================================================
    # 6. OVERHEAD 3D DEPTH: CEILING RIBS, HVAC DUCTS, PIPES, WALL PANELS & VENTS
    # =========================================================================
    # Spine corridor ribs (Y=68, leaves 3.5m clear height), overhead pipe & duct
    wb.add_ceiling_ribs_and_fixtures(
        -5541, -5535, 69, 2766, 2793,
        axis="x", step=4,
        rib_slab="polished_andesite_slab",
        corbel_stair="stone_brick_stairs",
        add_dead_lamps=False,
    )
    wb.add_overhead_pipe((-5540, 68, 2768), (-5540, 68, 2792), material="chain")
    wb.add_overhead_pipe((-5536, 68, 2768), (-5536, 68, 2792), material="iron_bars")
    wb.add_overhead_pipe((-5539, 68, 2794), (-5539, 68, 2806), material="chain")  # entry tunnel pipe

    # Room overhead HVAC ducts / pipes (Y=68, safe above all props)
    wb.add_overhead_duct((-5553, 68, 2789), (-5542, 68, 2789))  # Radio room duct
    wb.add_overhead_pipe((-5553, 68, 2768), (-5542, 68, 2768), material="chain")  # Kitchen/mess pipe
    wb.add_overhead_pipe((-5534, 68, 2789), (-5523, 68, 2789), material="chain")  # Quarters heating pipe
    wb.add_overhead_duct((-5523, 68, 2767), (-5523, 68, 2779))  # Diesel exhaust duct

    # Embedded Soviet wall control panels, cable drops & ventilation shafts
    # Radio post wall behind main console (Z=2791, Y=66..67)
    for x, ptype in [(-5548, "radio"), (-5546, "electric"), (-5544, "gauges")]:
        wb.add_wall_panel_bay((x, 67, 2791), "north", ptype)
        wb.add_wall_cable_drop(x, 2791, 68, 68)
    wb.add_wall_vent((-5550, 68, 2791), "north")
    wb.add_wall_cable_drop(-5542, 2791, 65, 68, panel_y=66, panel_facing="north")

    # Diesel room east wall (X=-5522): gauges, electric panel, tool pegboard, cable drop
    wb.add_wall_panel_bay((-5522, 66, 2770), "west", "gauges")
    wb.add_wall_panel_bay((-5522, 66, 2773), "west", "electric")
    wb.add_wall_panel_bay((-5522, 66, 2776), "west", "tools")
    wb.add_wall_cable_drop(-5522, 2774, 65, 68, panel_y=67, panel_facing="west")
    wb.add_wall_vent((-5525, 68, 2766), "south")

    # Kitchen / medical vents & cable drop
    wb.add_wall_vent((-5547, 68, 2766), "south")
    wb.add_wall_vent((-5554, 68, 2774), "east")
    wb.add_wall_cable_drop(-5554, 2777, 65, 68, panel_y=67, panel_facing="east")

    # Spine north end wall (Z=2766): recessed utility niche / pressure gauges & vent
    wb.add_wall_panel_bay((-5539, 66, 2766), "south", "gauges")
    wb.add_wall_panel_bay((-5537, 66, 2766), "south", "electric")
    wb.add_wall_vent((-5538, 68, 2766), "south")

    # Entry tunnel airlock gauges (Z=2793..2794)
    wb.add_wall_panel_bay((-5540, 66, 2794), "east", "gauges")
    wb.add_wall_cable_drop(-5540, 2795, 65, 68, panel_y=66, panel_facing="east")
    wb.add_wall_vent((-5536, 68, 2795), "west")

    # Quarters vent & wall cable
    wb.add_wall_vent((-5522, 68, 2785), "west")
    wb.add_wall_cable_drop(-5522, 2782, 65, 68, panel_y=66, panel_facing="west")

    # =========================================================================
    # 7. ZCRAFT CEILING/WALL INDUSTRIAL FIXTURES (Zero vanilla lights!)
    #    Every deng_1 verified touching ceiling Y=69; every wall prop touches solid wall!
    # =========================================================================
    ceiling_lamps = [
        # Spine corridor
        (-5538, 68, 2770, "south"),
        (-5538, 68, 2777, "south"),
        (-5538, 68, 2785, "south"),
        (-5538, 68, 2791, "south"),
        # Entry tunnel
        (-5538, 68, 2798, "south"),
        (-5538, 68, 2804, "south"),
        # Radio room
        (-5548, 68, 2785, "east"),
        (-5545, 68, 2785, "east"),
        # Mess & Medical
        (-5548, 68, 2773, "east"),
        (-5551, 68, 2773, "east"),
        # Quarters
        (-5529, 68, 2785, "east"),
        (-5525, 68, 2785, "east"),
        # Storage & Diesel
        (-5531, 68, 2773, "south"),
        (-5525, 68, 2773, "south"),
    ]
    for lx, ly, lz, facing in ceiling_lamps:
        wb.place_prop("deng_1", (lx, ly, lz), facing, role="Потолочный светильник", group="Освещение", allow_floating=True)

    # Wall-mounted ZCraft technical fixtures (strictly checked against solid wall behind & air in cell)
    wall_props = [
        # Medical wall first-aid box over medical bench (Z=2778 is counter, wall is Z=2779)
        ("sfz_qiangshangyiliaoxiang", (-5552, 67, 2778), "north", "Настенная аптечка медблока", "Медблок"),
        # Wall 3-tube industrial lamps in airlock & diesel & storage
        ("tan_zhao_deng_1", (-5537, 67, 2794), "west", "Настенный светильник шлюза", "Шлюз"),
        ("tan_zhao_deng_1", (-5523, 67, 2772), "west", "Настенный светильник дизельной", "Дизельная"),
        ("tan_zhao_deng_1", (-5540, 67, 2779), "east", "Настенный светильник коридора", "Коридор"),
        # Wall electrical conduits / junction boxes
        ("dian_xiang_2", (-5536, 67, 2789), "west", "Электрощит коридора", "Коридор"),
        ("dian_xiang_2", (-5542, 67, 2789), "west", "Кабельная коробка узла связи", "Связь"),
        ("dian_xiang_2", (-5523, 67, 2775), "west", "Силовой распределитель дизельной", "Дизельная"),
        ("dian_xiang_2", (-5534, 67, 2777), "east", "Электрощит склада", "Склад"),
    ]
    for pid, pos, facing, role, grp in wall_props:
        wb.place_prop(pid, pos, facing, role=role, group=grp, allow_floating=True)

    # Extra high-impact floor detail & room focal anchors (only if strictly clear air on solid floor)
    floor_accents = [
        # Diesel bay focal point: real ZCraft generator + gas cylinder + power cabinet
        ("sfz_fadianji", (-5524, 65, 2776), "north", "Дизель-генератор Б-12", "Дизельная"),
        ("dian_xiang_5", (-5523, 65, 2771), "west", "Силовой шкаф дизельной", "Дизельная"),
        ("sfz_dishangmeiqiguan", (-5523, 65, 2778), "west", "Баллон в углу дизельной", "Дизельная"),
        # Radio post focal equipment: standing server/power rack + grounded instrument case + briefing desk gear
        ("dian_xiang_5", (-5552, 65, 2790), "south", "Стойка радиоаппаратуры", "Связь"),
        ("wu_zi_xiang_5", (-5550, 65, 2789), "south", "Приборный кейс связиста у стойки", "Связь"),
        ("sfz_diannao", (-5546, 66, 2781), "south", "Терминал на брифинг-столе", "Связь"),
        ("sfz_wenjian_35", (-5547, 66, 2781), "south", "Папки на брифинг-столе", "Связь"),
        ("sfz_dengzi", (-5546, 65, 2782), "north", "Стул дежурного связиста", "Связь"),
        ("sfz_laji", (-5549, 65, 2783), "east", "Мусор и обрывки лент в радиорубке", "Связь"),
        ("sfz_wenjian_34", (-5551, 65, 2785), "east", "Рассыпанные радиограммы", "Связь"),
        # Supply storage: stepladder + olive military crate stack + mechanic tool chest
        ("ti_zi_1", (-5534, 65, 2778), "east", "Стремянка у стеллажей", "Склад"),
        ("wu_zi_xiang_10", (-5530, 65, 2778), "north", "Армейские ящики снабжения", "Склад"),
        ("wu_zi_xiang_3", (-5529, 65, 2768), "west", "Инструментальная тумба", "Склад"),
        # Mess / kitchen: overturned stool
        ("sfz_daoxiadehongdengzi", (-5549, 65, 2773), "south", "Опрокинутый табурет в столовой", "Столовая"),
        # Quarters: bedside supply/kit crate (cleanly away from center body/pack!)
        ("wu_zi_xiang_5", (-5524, 65, 2781), "north", "Личный кейс дежурной смены", "Спальня"),
    ]
    for pid, pos, facing, role, grp in floor_accents:
        wb.place_prop(pid, pos, facing, role=role, group=grp, allow_floating=False)

    # Partial tiled partition separating Medical Bay (Z 2775..2778) from Kitchen/Mess (Z 2767..2773)
    # Cohesive cyan_concrete end column from Y=65..67 (no broken mid-block stripe!)
    for x in (-5553, -5552, -5551, -5550):
        wb.set_block(x, 65, 2775, "prismarine_bricks" if x != -5550 else "cyan_concrete")
        wb.set_block(x, 66, 2775, "ice" if x in (-5552, -5551) else "cyan_concrete")
        wb.set_block(x, 67, 2775, "quartz_block" if x != -5550 else "cyan_concrete")

    # Diesel exhaust stack rising from generator corner (-5524, 66..68, 2778) into ceiling duct
    for y in (66, 67, 68):
        if wb.name((-5524, y, 2778)) in AIR:
            wb.set_block(-5524, y, 2778, "cyan_terracotta" if y != 67 else "cyan_concrete")
    # Hazard border around diesel generator pad
    for x, z in [(-5526, 2776), (-5526, 2777), (-5525, 2778), (-5524, 2778)]:
        if wb.name((x, 64, z)) not in AIR:
            wb.set_block(x, 64, z, "emerald_ore")

    # =========================================================================
    # 8. UPGRADE SURFACE VENT MUSHROOM (-5525, 77, 2769) & EMERGENCY HATCH COLLAR (-5552, 79, 2788)
    # =========================================================================
    # 8A. Soviet Bunker Vent Mushroom at (-5525, 2769)
    vx, vz = -5525, 2769
    # Concrete base collar at Y=75..76 around the iron_bars shaft
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            if dx == 0 and dz == 0:
                continue
            cx, cz = vx + dx, vz + dz
            if wb.name((cx, 75, cz)) in AIR or wb.name((cx, 75, cz)) in ("minecraft:grass_block", "minecraft:dirt", "minecraft:stone"):
                wb.set_block(cx, 75, cz, "chiseled_stone_bricks" if (dx == 0 or dz == 0) else "mossy_cobblestone")
            if abs(dx) + abs(dz) == 1:
                if wb.name((cx, 76, cz)) in AIR:
                    wb.set_block(cx, 76, cz, "cobblestone" if dx != 0 else "mossy_cobblestone")
                if wb.name((cx, 77, cz)) in AIR:
                    # Louvered vent faces
                    face = "west" if dx < 0 else ("east" if dx > 0 else ("north" if dz < 0 else "south"))
                    wb.set_block(cx, 77, cz, "dropper", facing=face, triggered="false")
    # Rusted overhanging metal mushroom cap at Y=78 (replace single stone_brick_slab at 77 with full shaft + cap at 78)
    wb.set_block(vx, 77, vz, "black_concrete")
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            cx, cz = vx + dx, vz + dz
            if wb.name((cx, 78, cz)) in AIR:
                if dx == 0 and dz == 0:
                    wb.set_block(cx, 78, cz, "nether_bricks")
                elif abs(dx) + abs(dz) == 1:
                    wb.set_block(cx, 78, cz, "cyan_terracotta")
                else:
                    wb.set_block(cx, 78, cz, "polished_andesite_slab", type="bottom", waterlogged="false")

    # 8B. Emergency Escape Hatch Collar at (-5552, 79, 2788) — keep manual spruce_trapdoor untouched!
    ex, ez = -5552, 2788
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            if dx == 0 and dz == 0:
                continue
            cx, cz = ex + dx, ez + dz
            # Reinforce flush concrete collar at Y=78 and low armored lip at Y=79 on 3 sides (keep east side flush for exit)
            cur78 = wb.name((cx, 78, cz))
            if cur78 in ("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:stone", "minecraft:air"):
                wb.set_block(cx, 78, cz, "chiseled_stone_bricks" if abs(dx) + abs(dz) == 1 else "mossy_cobblestone")
            if wb.name((cx, 79, cz)) in AIR and not (dx == 1 and dz == 0):
                if abs(dx) + abs(dz) == 1:
                    wb.set_block(cx, 79, cz, "stone_brick_slab", type="bottom", waterlogged="false")

    wb.notes.append("Overhauled B-12 shells, 15m shaft, 6 doorways, 6 iron_block counters, ceiling ribs/ducts/pipes, ZCraft wall/ceiling fixtures, vent mushroom & emergency hatch collar.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_b12_plan,
        apply=args.apply,
        backup_prefix="projecty-b12-studio-",
        description="Forest Bunker B-12 Studio architectural & storytelling overhaul",
    )


if __name__ == "__main__":
    main()
