"""Studio-grade architectural, interior, exterior & underground overhaul of NII Agroprom.

Scope (all within saves/projecty-world, preserving iconic silhouette, chimney,
4 tanks, upper bridge gallery, roof vent stacks, tech basement command_block at
(-5064, 71, 2369), legacy chest (-5063, 74, 2377), stair lobbies & existing props):

1. Ground-floor wings (9 rooms, Y 69..79):
   - Opens & frames 8 previously walled-off/empty ground-floor rooms with manual
     spruce_door portals + steel frames (black_concrete/redstone_ore), distinct
     5-tier STALKER_X256 Soviet institute palettes, ceiling beams/pipes/ducts,
     embedded control/gauge/vent bays, functional ZCraft workstations, profile-
     matched loot containers (decorCrateBlocks), and authentic floor clutter:
       * stores (Equipment Warehouse)
       * dispatch (Expedition & Cargo Office)
       * metrology (Metrology Lab — lowered floor Y=70 with entry stair, ceiling patched)
       * boiler (Boiler Room at chimney — 3 massive industrial boilers & pipes)
       * repair (Instrument Repair Workshop)
       * medical (Medical Bay — turquoise Soviet tile + partition + med storage)
       * samples (Sample Prep Lab — twin lab benches, fume hoods, bio drums)
       * archive (Institute Archive — dense filing cabinet rows + safes)
   - Enriches existing `instruments` room (38 existing props preserved 100% intact)
     with articulated walls, ceiling ribs, wall racks, lamps & floor clutter.
2. Facades & Courtyard:
   - Adds damp concrete plinth, recessed window sills/lintels, external vertical
     cable/drain pipes, vents, and grounded courtyard logistics (loading bay,
     concrete barriers, drums, timber, rubble) keeping all walkways wide open.
3. Underground "Protocol DNO" (X -5198..-5148, Z 2344..2370, Y 61..67):
   - Overhauls the circular secret chamber, central core chamber, and eastern
     flooded collector from bare gray stone into a high-contrast Soviet underground
     research facility with radial drain grates, core control consoles, hazard
     striping, server/power cabinets, bio-drums, and evacuation clutter.

Hard bans enforced via StudioWorkbench: zero vanilla light emitters, zero
minecraft:barrel, zero vanilla signs, zero coal_block.
Dry-run by default; --apply writes safely with session.lock & SHA-256 backups.
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

STUDIO_DIR = Path(__file__).resolve().parents[1] / "map-studio"
if str(STUDIO_DIR) not in sys.path:
    sys.path.insert(0, str(STUDIO_DIR))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView, state  # noqa: E402

# Combined bounds covering NII main complex + underground Protocol DNO
BOUNDS = (-5198, -5045, 58, 86, 2324, 2409)

# Protected cells/boxes (command_block, legacy chest, stair lobbies, existing props)
PROTECTED_BOXES = [
    (-5066, -5062, 69, 75, 2367, 2378),  # command_block (-5064,71,2369) & legacy chest (-5063,74,2377)
]


def safe_double_door(wb: StudioWorkbench, pts: list[tuple[int, int, int]], facing: str, open_left: bool = False):
    """Place a manual 2-leaf oak_door (256px Soviet gray painted door in STALKER_X256) in a cleared 2x2 portal."""
    hinges = ("left", "right") if facing in ("north", "east") else ("right", "left")
    for idx, (p, hinge) in enumerate(zip(pts, hinges)):
        x, y, z = p
        is_open = "true" if (open_left and idx == 0) else "false"
        wb.set_block(x, y, z, "oak_door", facing=facing, half="lower", hinge=hinge, open=is_open, powered="false")
        wb.set_block(x, y + 1, z, "oak_door", facing=facing, half="upper", hinge=hinge, open=is_open, powered="false")


def clear_and_open_courtyard_portal(wb: StudioWorkbench, x: int, wall_z: int, outer_z: int, facing: str):
    """Open a 2-wide portal through both the facade wall and courtyard planter curb, with steel frame."""
    z_lo, z_hi = min(wall_z, outer_z), max(wall_z, outer_z)
    for xx in (x, x + 1):
        for zz in range(z_lo - 1, z_hi + 2):
            wb.set_block(xx, 70, zz, "chiseled_stone_bricks")
            for yy in (71, 72):
                wb.set_block(xx, yy, zz, "air")
        # Reinforced header lintel on both facade and curb
        wb.set_block(xx, 73, wall_z, "redstone_ore")
        wb.set_block(xx, 73, outer_z, "black_concrete")
    # Dark steel jambs flanking the portal (calm cyan_concrete — no noisy tiling!)
    for jx in (x - 1, x + 2):
        for yy in (71, 72, 73):
            wb.set_if_solid_wall(jx, yy, wall_z, "cyan_concrete")
            wb.set_if_solid_wall(jx, yy, outer_z, "gray_wool")
    safe_double_door(wb, [(x, 71, wall_z), (x + 1, 71, wall_z)], facing, open_left=True)


def build_nii_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS)
    wb.scan_existing_props(*BOUNDS)

    # =========================================================================
    # PART 1: GROUND FLOOR STRUCTURAL PORTALS & PARTITIONS (8 rooms opened)
    # =========================================================================

    # 1A. West Building (Stores + Dispatch): open two east courtyard portals + internal partition
    for z in (2355, 2365):
        for zz in (z, z + 1):
            for x in range(-5135, -5130):
                wb.set_block(x, 70, zz, "chiseled_stone_bricks")
                wb.set_block(x, 71, zz, "air")
                wb.set_block(x, 72, zz, "air")
            wb.set_block(-5134, 73, zz, "redstone_ore")
            wb.set_block(-5132, 73, zz, "black_concrete")
        for jz in (z - 1, z + 2):
            for yy in (71, 72, 73):
                wb.set_if_solid_wall(-5134, yy, jz, "cyan_concrete")
        safe_double_door(wb, [(-5134, 71, z), (-5134, 71, z + 1)], "east", open_left=True)

    # Internal partition between Stores (Z 2352..2361) and Dispatch (Z 2363..2371)
    for x in range(-5147, -5134):
        top_y = 79 if x <= -5139 else 75
        for y in range(71, top_y):
            if wb.name((x, y, 2362)) in AIR:
                mat = "magenta_wool" if y == 71 else ("green_wool" if y == 72 else "white_concrete")
                wb.set_block(x, y, 2362, mat)
    for x in (-5142, -5141):
        wb.set_block(x, 71, 2362, "air")
        wb.set_block(x, 72, 2362, "air")
        wb.set_block(x, 73, 2362, "redstone_ore")
        wb.set_block(x, 70, 2362, "chiseled_stone_bricks")
    for jx in (-5143, -5140):
        for y in (71, 72, 73):
            wb.set_block(jx, y, 2362, "black_concrete")
    safe_double_door(wb, [(-5142, 71, 2362), (-5141, 71, 2362)], "south", open_left=True)

    # 1B. Metrology Lab (X -5117..-5105, Z 2342..2361): lower floor to Y=69 (feet Y=70) + entry stair
    for x in range(-5117, -5104):
        for z in range(2342, 2362):
            cur69 = wb.name((x, 69, z))
            if cur69 in ("minecraft:dirt", "minecraft:stone", "minecraft:grass_block", "minecraft:cobblestone", "minecraft:smooth_stone_slab", "minecraft:air"):
                wb.set_block(x, 69, z, "purpur_block" if (x + z) % 2 == 0 else "purpur_pillar")
            cur70 = wb.name((x, 70, z))
            if cur70 in ("minecraft:smooth_stone_slab", "minecraft:stone", "minecraft:dirt"):
                wb.set_block(x, 70, z, "air")
    # Entry stair down from courtyard (Z=2364 -> 2362, X=-5115..-5114)
    for x in (-5115, -5114):
        wb.set_block(x, 69, 2362, "chiseled_stone_bricks")
        wb.set_block(x, 69, 2363, "chiseled_stone_bricks")
        wb.set_block(x, 70, 2362, "air")
        wb.set_block(x, 71, 2362, "air")
        wb.set_block(x, 70, 2363, "air")
        wb.set_block(x, 71, 2363, "air")
        wb.set_block(x, 72, 2363, "air")
        wb.set_block(x, 70, 2364, "stone_brick_stairs", facing="south", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(x, 71, 2364, "air")
        wb.set_block(x, 72, 2364, "air")
        wb.set_block(x, 72, 2362, "redstone_ore")
    safe_double_door(wb, [(-5115, 70, 2362), (-5114, 70, 2362)], "south", open_left=True)

    # 1C. Boiler & Repair (X -5092..-5083, Z 2339..2369): partition at Z=2352 + south courtyard entrance
    for x in range(-5092, -5082):
        for y in range(71, 75):
            if wb.name((x, y, 2352)) in AIR:
                wb.set_block(x, y, 2352, "black_concrete" if y == 71 else "gray_wool")
    for x in (-5088, -5087):
        wb.set_block(x, 70, 2352, "emerald_ore")
        wb.set_block(x, 71, 2352, "air")
        wb.set_block(x, 72, 2352, "air")
        wb.set_block(x, 73, 2352, "redstone_ore")
        # South entrance from courtyard (Z=2370)
        wb.set_block(x, 70, 2370, "chiseled_stone_bricks")
        wb.set_block(x, 70, 2371, "chiseled_stone_bricks")
        wb.set_block(x, 71, 2370, "air")
        wb.set_block(x, 72, 2370, "air")
        wb.set_block(x, 73, 2370, "redstone_ore")
    safe_double_door(wb, [(-5088, 71, 2352), (-5087, 71, 2352)], "south", open_left=True)
    safe_double_door(wb, [(-5088, 71, 2370), (-5087, 71, 2370)], "south", open_left=True)

    # 1D. North Wing (Medical + Samples) & South Wing (Archive + Instruments) courtyard portals
    clear_and_open_courtyard_portal(wb, -5076, 2359, 2361, "south")  # Medical
    clear_and_open_courtyard_portal(wb, -5053, 2359, 2361, "south")  # Samples
    clear_and_open_courtyard_portal(wb, -5075, 2393, 2391, "north")  # Archive
    clear_and_open_courtyard_portal(wb, -5053, 2393, 2391, "north")  # Instruments (opens direct yard access)

    # Internal doors between Medical/Samples (X=-5069, Z=2352..2353) and Archive/Instruments (X=-5069, Z=2398..2399)
    for z_pair in [(2352, 2353), (2398, 2399)]:
        for z in z_pair:
            wb.set_block(-5069, 70, z, "chiseled_stone_bricks")
            wb.set_block(-5069, 71, z, "air")
            wb.set_block(-5069, 72, z, "air")
            wb.set_block(-5069, 73, z, "redstone_ore")
        safe_double_door(wb, [(-5069, 71, z_pair[0]), (-5069, 71, z_pair[1])], "east", open_left=True)
    # Close narrow 1-block bypass cracks
    for z in (2348, 2405, 2406):
        for y in range(71, 75):
            if wb.name((-5069, y, z)) in AIR:
                wb.set_block(-5069, y, z, "gray_wool")

    # =========================================================================
    # PART 2: FIVE-TIER STALKER_X256 SHELL ARTICULATION FOR ALL 9 GROUND ROOMS
    # =========================================================================
    # 2.1 Stores (Equipment Warehouse)
    wb.dress_room_shell(
        -5148, -5134, 71, 76, 2351, 2362,
        plinth="magenta_wool", dado="gray_wool", mid_wall="quartz_block", upper_wall="white_concrete",
        pilaster_mat="cyan_concrete", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="x", beam_step=4,
        floor_base="smooth_stone", floor_border="clay", weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.16, salt=11, protected_boxes=PROTECTED_BOXES,
    )
    # 2.2 Dispatch (Expedition Office)
    wb.dress_room_shell(
        -5148, -5134, 71, 76, 2362, 2372,
        plinth="magenta_wool", dado="green_wool", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="x", beam_step=4,
        floor_base="smooth_stone", floor_border="clay", weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.14, salt=22, protected_boxes=PROTECTED_BOXES,
    )
    # 2.3 Metrology (Lowered Lab Y=70..73) — also fixes ugly orange ceiling patch!
    wb.dress_room_shell(
        -5118, -5104, 70, 73, 2341, 2362,
        plinth="dark_prismarine", dado="light_blue_wool", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="x", beam_step=4,
        floor_base="purpur_block", floor_border="purpur_pillar", weather_mats=("clay", "cobblestone"),
        weather_chance=0.10, salt=33, protected_boxes=PROTECTED_BOXES,
    )
    # 2.4 Boiler Room
    wb.dress_room_shell(
        -5093, -5082, 71, 75, 2338, 2352,
        plinth="black_concrete", dado="nether_bricks", mid_wall="cyan_terracotta", upper_wall="gray_wool",
        pilaster_mat="redstone_ore", pilaster_step=3, ceiling_mat="gray_wool",
        beam_mat="black_concrete", beam_axis="x", beam_step=3,
        floor_base="clay", floor_border="netherrack", weather_mats=("cobblestone", "black_terracotta"),
        weather_chance=0.22, salt=44, protected_boxes=PROTECTED_BOXES,
    )
    # 2.5 Instrument Repair Workshop
    wb.dress_room_shell(
        -5093, -5082, 71, 75, 2352, 2370,
        plinth="magenta_wool", dado="green_wool", mid_wall="gray_wool", upper_wall="quartz_block",
        pilaster_mat="cyan_concrete", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="x", beam_step=4,
        floor_base="smooth_stone", floor_border="clay", weather_mats=("netherrack", "cobblestone"),
        weather_chance=0.18, salt=55, protected_boxes=PROTECTED_BOXES,
    )
    # 2.6 Medical Bay
    wb.dress_room_shell(
        -5080, -5069, 71, 75, 2347, 2359,
        plinth="dark_prismarine", dado="prismarine_bricks", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="z", beam_step=4,
        floor_base="purpur_block", floor_border="purpur_pillar", weather_mats=("clay", "cobblestone"),
        weather_chance=0.10, salt=66, protected_boxes=PROTECTED_BOXES,
    )
    # 2.7 Sample Prep Laboratory
    wb.dress_room_shell(
        -5069, -5047, 71, 75, 2347, 2359,
        plinth="dark_prismarine", dado="light_blue_wool", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="z", beam_step=4,
        floor_base="purpur_block", floor_border="clay", weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.12, salt=77, protected_boxes=PROTECTED_BOXES,
    )
    # 2.8 Institute Archive
    wb.dress_room_shell(
        -5080, -5069, 71, 75, 2393, 2407,
        plinth="brown_wool", dado="green_wool", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="z", beam_step=4,
        floor_base="spruce_planks", floor_border="clay", weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.10, salt=88, protected_boxes=PROTECTED_BOXES,
    )
    # 2.9 Instruments Room (38 existing ZCraft props preserved 100% — only walls/floor/ceiling upgraded!)
    wb.dress_room_shell(
        -5069, -5046, 71, 75, 2393, 2407,
        plinth="magenta_wool", dado="light_blue_wool", mid_wall="white_concrete", upper_wall="quartz_block",
        pilaster_mat="gray_wool", pilaster_step=4, ceiling_mat="purple_glazed_terracotta",
        beam_mat="black_concrete", beam_axis="z", beam_step=4,
        floor_base="smooth_stone", floor_border="clay", weather_mats=("cobblestone", "netherrack"),
        weather_chance=0.14, salt=99, protected_boxes=PROTECTED_BOXES,
    )

    # Restore glass windows on north (Z=2347) and south (Z=2407) facades so dress_room_shell never blocks them
    for wz in (2347, 2407):
        for wx0 in (-5078, -5073, -5066, -5061, -5056, -5051):
            for wx in range(wx0, wx0 + 3):
                wb.set_block(wx, 72, wz, "ice")  # STALKER_X256 rusty 4-pane industrial window!
                wb.set_block(wx, 73, wz, "ice")

    # =========================================================================
    # PART 3: HIGH-IMPACT INTERIOR ARCHITECTURE, WORKSTATIONS & ZCRAFT PROPS
    # =========================================================================

    # --- 3.1 STORES (Equipment Warehouse: X -5147..-5135, Z 2352..2361) ---
    # Loading hazard apron at entrance
    for z in (2355, 2356):
        wb.set_block(-5136, 70, z, "emerald_ore")
    wb.add_overhead_pipe((-5146, 74, 2353), (-5136, 74, 2353), material="chain")
    wb.add_overhead_duct((-5146, 74, 2360), (-5136, 74, 2360))
    wb.add_wall_vent((-5148, 74, 2356), "east")
    wb.add_wall_panel_bay((-5148, 72, 2358), "east", "electric")
    for p_args in [
        ("sfz_huojiaman", (-5146, 71, 2353), "east"),
        ("sfz_huojiaman", (-5146, 71, 2357), "east"),
        ("sfz_huojia", (-5142, 71, 2353), "south"),
        ("wu_zi_xiang_10", (-5140, 71, 2353), "south"),
        ("wu_zi_xiang_3", (-5138, 71, 2353), "south"),
        ("sfz_peijianxiang", (-5144, 71, 2360), "north"),
        ("sfz_zhixiang", (-5139, 71, 2360), "north"),
        ("ti_zi_1", (-5136, 71, 2359), "west"),
        ("sfz_laji", (-5142, 71, 2357), "east"),
        ("sfz_laji_3", (-5138, 71, 2357), "south"),
    ]:
        wb.place_prop(p_args[0], p_args[1], p_args[2], role="Склад НИИ", group="Склад")
    for lx in (-5144, -5138):
        wb.place_prop("deng_1", (lx, 75, 2356), "east", role="Светильник склада", group="Освещение", allow_floating=True)

    # --- 3.2 DISPATCH (Expedition & Cargo Office: X -5147..-5135, Z 2363..2371) ---
    # Dispatcher counter (calm cyan_concrete + spruce_planks — no noisy black_concrete!)
    for x, mat in [(-5143, "cyan_concrete"), (-5142, "spruce_planks"), (-5141, "spruce_planks"), (-5140, "cyan_concrete")]:
        wb.set_block(x, 71, 2368, mat)
    # Cargo receiving table along south wall
    for x, mat in [(-5142, "cyan_concrete"), (-5141, "chiseled_stone_bricks"), (-5140, "chiseled_stone_bricks"), (-5139, "cyan_concrete")]:
        wb.set_block(x, 71, 2371, mat)
    wb.add_wall_panel_bay((-5148, 72, 2366), "east", "radio")
    wb.add_wall_cable_drop(-5148, 2367, 71, 74, panel_y=72, panel_facing="east")
    wb.add_wall_vent((-5148, 74, 2369), "east")
    for pid, pos, f in [
        ("sfz_huojiaman", (-5146, 71, 2364), "east"),
        ("sfz_huojiaman", (-5146, 71, 2367), "east"),
        ("sfz_baoxiangui", (-5146, 71, 2370), "north"),
        ("sfz_wenjiangui", (-5144, 71, 2370), "south"),  # handles face north into room
        ("sfz_diannao", (-5142, 72, 2368), "north"),
        ("sfz_wenjian_34", (-5141, 72, 2368), "north"),
        ("sfz_dengzi", (-5142, 71, 2367), "south"),
        ("wu_zi_xiang_10", (-5138, 71, 2364), "south"),
        ("wu_zi_xiang_3", (-5136, 71, 2370), "west"),
        ("wu_zi_xiang_5", (-5140, 72, 2371), "north"),
        ("sfz_gongjuxiang", (-5141, 72, 2371), "north"),
        ("sfz_zhixiang", (-5144, 71, 2364), "south"),
        ("sfz_laji_4", (-5139, 71, 2369), "west"),
        ("sfz_wenjian_35", (-5144, 71, 2367), "east"),
    ]:
        wb.place_prop(pid, pos, f, role="Экспедиция", group="Экспедиция")
    for lx in (-5144, -5138):
        wb.place_prop("deng_1", (lx, 75, 2367), "east", role="Светильник экспедиции", group="Освещение", allow_floating=True)

    # --- 3.3 METROLOGY LAB (X -5117..-5105, Z 2342..2361, feet Y=70, ceil Y=72 top-slab) ---
    # Flush ALL protruding full blocks on Y=72 into uniform top-slabs (keeps exact Y=73.0 floor support above!)
    for x in range(-5117, -5105):
        for z in range(2342, 2362):
            cur72 = wb.name((x, 72, z))
            if cur72 in ("minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks",
                         "minecraft:cobblestone", "minecraft:andesite", "minecraft:quartz_block"):
                wb.set_block(x, 72, z, "smooth_stone_slab", type="top", waterlogged="false")
    for x in range(-5117, -5104):
        for z in range(2342, 2362):
            if wb.name((x, 73, z)) not in AIR and not wb.name((x, 73, z)).startswith("zcraft_decorations:"):
                is_beam = (z - 2341) % 4 == 0
                wb.set_block(x, 73, z, "cyan_concrete" if is_beam else "purple_glazed_terracotta")
    # Two Soviet calibration test benches along west & east walls + central optical bench island
    for z, mat in [(2345, "cyan_concrete"), (2346, "orange_glazed_terracotta"), (2347, "redstone_ore"),
                   (2348, "light_gray_glazed_terracotta"), (2349, "cyan_concrete")]:
        props = {"facing": "east"} if mat.endswith("glazed_terracotta") else {}
        wb.set_block(-5116, 70, z, mat, **props)
    for z, mat in [(2352, "cyan_concrete"), (2353, "white_glazed_terracotta"), (2354, "crafting_table"),
                   (2355, "redstone_ore"), (2356, "cyan_concrete")]:
        props = {"facing": "west"} if mat.endswith("glazed_terracotta") else {}
        wb.set_block(-5106, 70, z, mat, **props)
    # Central calibration island (X -5113..-5109, Z 2350)
    for x, mat in [(-5113, "cyan_concrete"), (-5112, "chiseled_stone_bricks"), (-5111, "chiseled_stone_bricks"), (-5110, "cyan_concrete")]:
        wb.set_block(x, 70, 2350, mat)
    # Central cable drain channel
    wb.add_floor_drain_channel([(-5111, z) for z in range(2344, 2359, 2) if z != 2350], 70)
    wb.add_wall_panel_bay((-5118, 71, 2351), "east", "gauges")
    wb.add_wall_panel_bay((-5104, 71, 2347), "west", "electric")
    for pid, pos, f in [
        ("dian_xiang_5", (-5116, 70, 2343), "east"),
        ("dian_xiang_5", (-5106, 70, 2348), "west"),
        ("wu_zi_xiang_5", (-5116, 71, 2347), "east"),
        ("sfz_diannao", (-5112, 71, 2350), "south"),
        ("wu_zi_xiang_6", (-5111, 71, 2350), "south"),
        ("sfz_gongjuxiang", (-5106, 71, 2354), "west"),
        ("sfz_peijianxiang", (-5106, 70, 2344), "west"),
        ("sfz_huojiaman", (-5116, 70, 2355), "east"),
        ("sfz_huojia", (-5106, 70, 2358), "west"),
        ("sfz_dengzi", (-5112, 70, 2351), "north"),
        ("sfz_dengzi", (-5114, 70, 2347), "west"),
        ("sfz_zhixiang", (-5108, 70, 2359), "north"),
        ("sfz_laji", (-5112, 70, 2354), "south"),
        ("sfz_wenjian_34", (-5110, 70, 2348), "east"),
    ]:
        wb.place_prop(pid, pos, f, role="Метрология", group="Метрология")
    for lz in (2346, 2353, 2359):
        wb.place_prop("deng_1", (-5111, 72, lz), "south", role="Светильник метрологии", group="Освещение", allow_floating=True)

    # --- 3.4 BOILER ROOM (X -5092..-5083, Z 2339..2351, feet Y=71) ---
    # 3 industrial boiler furnaces under chimney flue with vertical pipes & hazard apron
    for bx in (-5089, -5087, -5085):
        wb.set_block(bx, 71, 2343, "cyan_concrete")
        wb.set_block(bx, 72, 2343, "redstone_ore")
        wb.set_block(bx, 73, 2343, "cyan_terracotta")
        wb.set_block(bx, 74, 2343, "cyan_concrete")
        wb.set_block(bx, 71, 2344, "furnace", facing="south", lit="false")
        wb.set_block(bx, 72, 2344, "dropper", facing="south", triggered="false")
        wb.set_block(bx, 70, 2345, "emerald_ore")
    wb.add_floor_drain_channel([(-5087, 2347), (-5087, 2348), (-5087, 2349)], 71)
    wb.add_overhead_pipe((-5091, 74, 2346), (-5091, 74, 2351), material="chain")
    wb.add_wall_panel_bay((-5093, 72, 2347), "east", "gauges")
    wb.add_wall_panel_bay((-5082, 72, 2347), "west", "electric")
    for pid, pos, f in [
        ("sfz_fadianji", (-5091, 71, 2347), "east"),
        ("sfz_dishangmeiqiguan", (-5084, 71, 2349), "west"),
        ("sfz_youtong", (-5084, 71, 2347), "west"),
        ("wu_zi_xiang_3", (-5091, 71, 2350), "east"),
        ("sfz_gongjuxiang", (-5085, 71, 2350), "north"),
        ("sfz_laji_5", (-5089, 71, 2348), "south"),
    ]:
        wb.place_prop(pid, pos, f, role="Котельная", group="Котельная")
    wb.place_prop("deng_1", (-5087, 74, 2348), "south", role="Светильник котельной", group="Освещение", allow_floating=True)

    # --- 3.5 INSTRUMENT REPAIR WORKSHOP (X -5092..-5083, Z 2353..2369) ---
    # Remove mid-room overturned stool if placed in v1, enrich workshop with dual workbenches & boiler-facing console
    wb.remove_zcraft_prop((-5088, 71, 2361))
    for z, mat in [(2356, "cyan_concrete"), (2357, "crafting_table"), (2358, "redstone_ore"),
                   (2359, "crafting_table"), (2360, "cyan_concrete")]:
        wb.set_block(-5091, 71, z, mat)
    # East diagnostic bench
    for z, mat in [(2363, "cyan_concrete"), (2364, "orange_glazed_terracotta"), (2365, "chiseled_stone_bricks"), (2366, "cyan_concrete")]:
        props = {"facing": "west"} if mat.endswith("glazed_terracotta") else {}
        wb.set_block(-5084, 71, z, mat, **props)
    wb.add_floor_drain_channel([(-5087, 2358), (-5087, 2359), (-5087, 2360)], 71)
    wb.add_wall_panel_bay((-5093, 72, 2358), "east", "tools")
    wb.add_wall_cable_drop(-5082, 2360, 71, 74, panel_y=72, panel_facing="west")
    wb.add_overhead_pipe((-5084, 74, 2354), (-5084, 74, 2368), material="chain")
    for pid, pos, f in [
        ("dian_xiang_5", (-5084, 71, 2356), "west"),
        ("sfz_huojiaman", (-5084, 71, 2359), "west"),
        ("sfz_huojia", (-5091, 71, 2363), "east"),
        ("wu_zi_xiang_3", (-5091, 71, 2366), "east"),
        ("sfz_peijianxiang", (-5091, 72, 2358), "east"),
        ("sfz_gongjuxiang", (-5091, 72, 2359), "east"),
        ("sfz_diannao", (-5084, 72, 2365), "west"),
        ("wu_zi_xiang_5", (-5084, 72, 2364), "west"),
        ("sfz_dengzi", (-5086, 71, 2365), "east"),
        ("sfz_dianping", (-5091, 71, 2361), "east"),
        ("sfz_laji_3", (-5086, 71, 2362), "west"),
    ]:
        wb.place_prop(pid, pos, f, role="Ремонт КИПиА", group="Ремонт")
    for lz in (2357, 2364):
        wb.place_prop("deng_1", (-5087, 74, lz), "south", role="Светильник мастерской", group="Освещение", allow_floating=True)
    wb.place_prop("tan_zhao_deng_1", (-5091, 73, 2358), "east", role="Лампа над верстаком", group="Освещение", allow_floating=True)

    # --- 3.6 MEDICAL BAY (North Wing West: X -5079..-5070, Z 2348..2358) ---
    # Tiled medical treatment counter along north-west corner
    for x, mat in [(-5078, "dark_prismarine"), (-5077, "quartz_block"), (-5076, "quartz_block"), (-5075, "dark_prismarine")]:
        wb.set_block(x, 71, 2349, mat)
    wb.add_wall_vent((-5079, 74, 2353), "east")
    wb.add_overhead_pipe((-5071, 74, 2349), (-5071, 74, 2357), material="iron_bars")
    for pid, pos, f in [
        ("sfz_tiejiachuang", (-5078, 71, 2354), "east"),
        ("sfz_dakaideyiliaoxiang", (-5077, 72, 2349), "south"),
        ("sfz_yiliaoxiangzi", (-5072, 71, 2349), "south"),
        ("sfz_zhixiang", (-5071, 71, 2356), "north"),
        ("sfz_dengzi", (-5076, 71, 2351), "north"),
        ("sfz_laji_4", (-5074, 71, 2354), "west"),
        ("sfz_dishangguantou_1", (-5073, 71, 2356), "east"),
    ]:
        wb.place_prop(pid, pos, f, role="Медкабинет", group="Медкабинет")
    wb.place_prop("sfz_qiangshangyiliaoxiang", (-5078, 73, 2351), "east", role="Настенная аптечка", group="Медкабинет", allow_floating=True)
    wb.place_prop("deng_1", (-5074, 74, 2353), "east", role="Светильник медблока", group="Освещение", allow_floating=True)

    # --- 3.7 SAMPLE PREP LAB (North Wing East: X -5068..-5048, Z 2348..2358) ---
    # Remove bulky low-ceiling ducts at Y=74 and overturned aisle stool flagged by QA!
    wb.remove_zcraft_prop((-5055, 71, 2354))
    for bz in (2350, 2354):
        for bx in range(-5065, -5057):
            if wb.name((bx, 74, bz)) in ("minecraft:cyan_terracotta", "minecraft:cyan_concrete"):
                wb.set_block(bx, 74, bz, "air")
            mat = "cyan_concrete" if bx in (-5065, -5058) else ("prismarine_bricks" if bx % 2 == 0 else "quartz_block")
            wb.set_block(bx, 71, bz, mat)
    # Slim overhead industrial pipes instead of bulky ducts at Y=74
    wb.add_overhead_pipe((-5065, 74, 2350), (-5058, 74, 2350), material="chain")
    wb.add_overhead_pipe((-5065, 74, 2354), (-5058, 74, 2354), material="chain")
    wb.add_floor_drain_channel([(-5061, 2352), (-5060, 2352), (-5059, 2352)], 71)
    wb.add_wall_panel_bay((-5047, 72, 2351), "west", "gauges")
    wb.add_wall_panel_bay((-5047, 72, 2354), "west", "electric")
    for pid, pos, f in [
        ("sfz_diannao", (-5063, 72, 2350), "south"),
        ("wu_zi_xiang_5", (-5060, 72, 2350), "south"),
        ("sfz_dakaideyiliaoxiang", (-5061, 72, 2354), "north"),
        ("sfz_yiliaoxiangzi", (-5063, 72, 2354), "north"),
        ("sfz_wenjian_35", (-5059, 72, 2354), "north"),
        ("sfz_huojiaman", (-5049, 71, 2349), "west"),
        ("sfz_huojia", (-5049, 71, 2354), "west"),
        ("dian_xiang_5", (-5067, 71, 2349), "east"),
        ("du_yao_tong_1", (-5055, 71, 2349), "south"),
        ("sfz_ganranwuzhi", (-5053, 71, 2349), "south"),
        ("sfz_dengzi", (-5063, 71, 2352), "north"),
        ("sfz_laji", (-5057, 71, 2352), "south"),
    ]:
        wb.place_prop(pid, pos, f, role="Лаборатория проб", group="Лаборатория")
    for lx in (-5062, -5055, -5050):
        wb.place_prop("deng_1", (lx, 74, 2352), "east", role="Светильник лаборатории", group="Освещение", allow_floating=True)

    # --- 3.8 INSTITUTE ARCHIVE (South Wing West: X -5079..-5070, Z 2394..2406) ---
    for x in (-5075, -5074, -5073):
        wb.set_block(x, 71, 2401, "spruce_planks" if x == -5074 else "cyan_concrete")
    wb.add_overhead_pipe((-5078, 74, 2396), (-5078, 74, 2404), material="chain")
    wb.add_wall_vent((-5079, 74, 2400), "east")
    for pid, pos, f in [
        ("sfz_wenjiangui", (-5078, 71, 2396), "west"),   # drawers face east into room
        ("sfz_wenjiangui", (-5078, 71, 2399), "west"),
        ("sfz_wenjiangui", (-5078, 71, 2402), "west"),
        ("sfz_huojiaman", (-5071, 71, 2395), "west"),
        ("sfz_huojiaman", (-5071, 71, 2403), "west"),
        ("sfz_baoxiangui", (-5077, 71, 2405), "north"),
        ("sfz_baoxiangui", (-5075, 71, 2405), "north"),
        ("sfz_wenjian_34", (-5074, 72, 2401), "north"),
        ("sfz_dengzi", (-5074, 71, 2400), "south"),
        ("sfz_wenjian_35", (-5076, 71, 2398), "east"),
        ("sfz_laji_3", (-5073, 71, 2403), "west"),
    ]:
        wb.place_prop(pid, pos, f, role="Архив НИИ", group="Архив")
    for lz in (2397, 2403):
        wb.place_prop("deng_1", (-5074, 74, lz), "south", role="Светильник архива", group="Освещение", allow_floating=True)

    # --- 3.9 INSTRUMENTS ROOM (South Wing East: X -5068..-5047, Z 2394..2406) ---
    # Clear low bulky duct from v1, use slim overhead pipe instead
    for bx in range(-5067, -5047):
        if wb.name((bx, 74, 2395)) in ("minecraft:cyan_terracotta", "minecraft:cyan_concrete"):
            wb.set_block(bx, 74, 2395, "air")
    wb.add_overhead_pipe((-5067, 74, 2395), (-5048, 74, 2395), material="chain")
    wb.add_wall_panel_bay((-5046, 72, 2398), "west", "radio")
    wb.add_wall_panel_bay((-5046, 72, 2402), "west", "electric")
    for pid, pos, f in [
        ("dian_xiang_5", (-5067, 71, 2395), "east"),
        ("sfz_huojiaman", (-5067, 71, 2403), "east"),
        ("sfz_huojiaman", (-5048, 71, 2396), "west"),
        ("wu_zi_xiang_5", (-5048, 71, 2404), "west"),
        ("sfz_peijianxiang", (-5058, 71, 2405), "north"),
        ("sfz_laji", (-5062, 71, 2396), "south"),
        ("sfz_wenjian_34", (-5055, 71, 2397), "east"),
        ("sfz_laji_4", (-5050, 71, 2401), "west"),
    ]:
        wb.place_prop(pid, pos, f, role="Приборная", group="Приборная")
    for lx in (-5064, -5058, -5051):
        wb.place_prop("deng_1", (lx, 74, 2400), "east", role="Светильник приборной", group="Освещение", allow_floating=True)
    wb.place_prop("dian_xiang_2", (-5067, 73, 2397), "east", role="Щиток приборной", group="Приборная", allow_floating=True)

    # =========================================================================
    # PART 4: EXTERIOR FACADE POLISH & COURTYARD LOGISTICS (Keep silhouette!)
    # =========================================================================
    # North & South wing facades: concrete damp plinth at Y=71, sills & lintels at windows
    for wz, out_dz in [(2347, -1), (2407, 1)]:
        for x in range(-5079, -5047):
            # Ground plinth contrast
            wb.set_if_solid_wall(x, 71, wz, "magenta_wool" if x % 5 != 0 else "gray_wool")
        # Window sills (Y=71 external slab) & lintel accent (Y=74)
        for wx0 in (-5078, -5073, -5066, -5061, -5056, -5051):
            for wx in range(wx0, wx0 + 3):
                wb.set_if_solid_wall(wx, 74, wz, "chiseled_stone_bricks")
                if wb.name((wx, 71, wz + out_dz)) in AIR:
                    wb.set_block(wx, 71, wz + out_dz, "polished_andesite_slab", type="top", waterlogged="false")
        # Vertical rusted drainpipes at wing corners
        for cx in (-5080, -5047):
            for y in range(71, 76):
                if wb.name((cx, y, wz + out_dz)) in AIR:
                    wb.set_block(cx, y, wz + out_dz, "cyan_terracotta" if y % 2 == 0 else "cyan_concrete")

    # Courtyard logistics & environmental storytelling (wide central yard completely open!)
    courtyard_props = [
        # West loading apron outside Stores & Dispatch
        ("wu_zi_xiang_10", (-5129, 71, 2353), "east"),
        ("sfz_youtong", (-5129, 71, 2359), "east"),
        ("sfz_mubandui", (-5129, 71, 2368), "east"),
        ("sui_shi_dui", (-5126, 71, 2372), "north"),
        # Concrete security barriers framing courtyard perimeter
        ("conwallblocker_2", (-5100, 71, 2374), "north"),
        ("conwallblocker_3", (-5096, 71, 2374), "north"),
        ("sfz_luzhang", (-5083, 71, 2373), "south"),
        # Near Boiler & Repair courtyard edge
        ("sfz_youtong", (-5092, 71, 2372), "south"),
        ("sfz_dishangmeiqiguan", (-5084, 71, 2372), "south"),
        # Outside South Wing archive/instruments
        ("conwallblocker_2", (-5064, 71, 2389), "south"),
        ("sui_shi_dui", (-5068, 71, 2389), "north"),
        ("sfz_laji", (-5058, 71, 2363), "south"),
        ("sfz_laji_5", (-5072, 71, 2388), "east"),
    ]
    for pid, pos, f in courtyard_props:
        # Place only if sitting on solid courtyard surface Y=70 and cell is air
        if wb.name((pos[0], pos[1] - 1, pos[2])) not in AIR and wb.name(pos) in AIR:
            wb.place_prop(pid, pos, f, role="Двор НИИ", group="Двор")

    # =========================================================================
    # PART 5: UNDERGROUND "PROTOCOL DNO" (X -5198..-5148, Z 2344..2370, Y 61..67)
    # =========================================================================
    # 5A. Dress bare stone walls, floor & ceiling of the circular chamber + eastern flooded collector
    for x in range(-5192, -5149):
        for z in range(2344, 2370):
            # Check if this column is inside the underground air cavity (Y=62..65)
            has_air_62 = wb.name((x, 62, z)) in AIR
            has_water_62 = wb.name((x, 62, z)) == "minecraft:water"
            if not (has_air_62 or has_water_62):
                continue

            in_core = (-5180 <= x <= -5172 and 2352 <= z <= 2360)
            in_ring = (-5188 <= x <= -5165 and 2344 <= z <= 2368 and not in_core)
            in_east = (x >= -5164)

            # Floor Y=61
            cur61 = wb.name((x, 61, z))
            if cur61 in ("minecraft:stone", "minecraft:andesite", "minecraft:diorite", "minecraft:granite",
                         "minecraft:cobblestone", "minecraft:gravel", "minecraft:dirt", "minecraft:smooth_stone"):
                if in_core:
                    # Hazard ring around central pit
                    if x in (-5178, -5174) or z in (2354, 2358):
                        wb.set_block(x, 61, z, "emerald_ore")
                    else:
                        wb.set_block(x, 61, z, "black_concrete" if (x + z) % 2 == 0 else "orange_concrete")
                elif in_ring:
                    dist_c = ((x + 5176.0) ** 2 + (z - 2356.0) ** 2) ** 0.5
                    if 6.2 <= dist_c <= 7.4 and (x + z) % 2 == 0:
                        wb.set_block(x, 61, z, "orange_concrete")  # radial cable/drain ring
                    elif abs(x + 5176) <= 1 or abs(z - 2356) <= 1:
                        wb.set_block(x, 61, z, "clay" if det_hash(x, 61, z, 31) < 0.6 else "chiseled_stone_bricks")
                    else:
                        wb.set_block(x, 61, z, "smooth_stone" if det_hash(x, 61, z, 32) < 0.72 else "cobblestone")
                elif in_east:
                    wb.set_block(x, 61, z, "clay" if det_hash(x, 61, z, 33) < 0.55 else "netherrack")

            # Ceiling Y=66..67 (highest solid block above chamber air)
            for cy in (66, 67):
                if wb.name((x, cy, z)) in ("minecraft:stone", "minecraft:andesite", "minecraft:diorite",
                                            "minecraft:granite", "minecraft:cobblestone", "minecraft:dirt"):
                    if wb.name((x, cy - 1, z)) in AIR:
                        is_beam = (x % 4 == 0) or (z % 4 == 0)
                        wb.set_block(x, cy, z, "black_concrete" if is_beam else "purple_glazed_terracotta")
                        break

            # Adjacent solid wall blocks at Y=62..65 -> 4-tier Soviet secret lab cladding
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                wx, wz = x + dx, z + dz
                if not (-5195 <= wx <= -5147 and 2343 <= wz <= 2370):
                    continue
                for wy in (62, 63, 64, 65):
                    wn = wb.name((wx, wy, wz))
                    if wn not in ("minecraft:stone", "minecraft:andesite", "minecraft:diorite",
                                  "minecraft:granite", "minecraft:cobblestone", "minecraft:dirt"):
                        continue
                    is_core_wall = (-5181 <= wx <= -5171 and 2351 <= wz <= 2361)
                    if is_core_wall:
                        # Central core chamber armored exterior/interior cladding
                        if wy == 62:
                            mat = "black_concrete"
                        elif wy == 63:
                            mat = "redstone_ore" if (wx + wz) % 2 == 0 else "cyan_terracotta"
                        elif wy == 64:
                            mat = "gray_wool"
                        else:
                            mat = "black_concrete"
                    elif in_east:
                        mat = "black_concrete" if wy == 62 else ("nether_bricks" if wy == 63 else "gray_wool")
                    else:
                        is_pil = ((wx + wz) % 4 == 0)
                        if is_pil:
                            mat = "magenta_wool" if wy == 62 else "gray_wool"
                        else:
                            mat = "magenta_wool" if wy == 62 else (
                                "light_blue_wool" if wy == 63 else ("white_concrete" if wy == 64 else "quartz_block")
                            )
                    wb.set_block(wx, wy, wz, mat)

    # 5B. Central Core Chamber Instrumentation & Reactor Pylons (X -5180..-5172, Z 2352..2360)
    # Four corner core instrument towers inside the central chamber
    for cx, cz, f in [(-5179, 2353, "south"), (-5173, 2353, "south"),
                      (-5179, 2359, "north"), (-5173, 2359, "north")]:
        if wb.name((cx, 62, cz)) in AIR:
            wb.set_block(cx, 62, cz, "black_concrete")
            wb.set_block(cx, 63, cz, "orange_glazed_terracotta", facing=f)
            wb.set_block(cx, 64, cz, "white_glazed_terracotta", facing=f)
            wb.set_block(cx, 65, cz, "quartz_pillar", axis="y")
    # Embedded control bays on the outer faces of the central core walls (facing the circular corridor!)
    for (px, py, pz, f, ptype) in [
        (-5178, 63, 2352, "north", "radio"),
        (-5174, 63, 2352, "north", "gauges"),
        (-5178, 63, 2360, "south", "electric"),
        (-5174, 63, 2360, "south", "gauges"),
        (-5180, 63, 2355, "west", "radio"),
        (-5180, 63, 2357, "west", "electric"),
        (-5172, 63, 2355, "east", "gauges"),
        (-5172, 63, 2357, "east", "radio"),
    ]:
        wb.add_wall_panel_bay((px, py, pz), f, ptype)

    # 5C. ZCraft Props & Ceiling Lamps inside "Protocol DNO" (Ring + Core + Flooded Collector)
    dno_props = [
        # Circular corridor north & south monitoring stations
        ("dian_xiang_5", (-5179, 62, 2347), "south"),
        ("dian_xiang_5", (-5173, 62, 2347), "south"),
        ("wu_zi_xiang_5", (-5176, 62, 2347), "south"),
        ("sfz_fadianji", (-5183, 62, 2351), "east"),
        ("du_yao_tong_1", (-5183, 62, 2361), "east"),
        ("sfz_fushetong", (-5181, 62, 2363), "north"),
        ("dian_xiang_5", (-5179, 62, 2365), "north"),
        ("wu_zi_xiang_6", (-5174, 62, 2365), "north"),
        ("sfz_huojiaman", (-5168, 62, 2349), "west"),
        ("wu_zi_xiang_3", (-5168, 62, 2363), "west"),
        ("sfz_daoxiadehongdengzi", (-5171, 62, 2349), "west"),
        ("sfz_wenjian_34", (-5175, 62, 2349), "south"),
        ("sfz_laji", (-5177, 62, 2363), "north"),
        ("sfz_laji_3", (-5169, 62, 2356), "west"),
        # Eastern flooded collector dry bank props
        ("sfz_fadianji", (-5161, 62, 2349), "south"),
        ("du_yao_tong_2", (-5154, 62, 2348), "south"),
        ("sfz_youtong", (-5156, 62, 2366), "north"),
        ("wu_zi_xiang_5", (-5161, 62, 2366), "north"),
        ("sfz_laji_5", (-5158, 62, 2364), "east"),
    ]
    for pid, pos, f in dno_props:
        wb.place_prop(pid, pos, f, role="Подземка Протокол ДНО", group="Протокол ДНО")

    # Ceiling lamps throughout circular corridor, core & flooded hall (attached to Y+1 ceiling)
    for lx, lz, f in [
        (-5176, 2348, "east"), (-5176, 2364, "east"),
        (-5183, 2356, "south"), (-5169, 2356, "south"),
        (-5176, 2356, "east"),
        (-5159, 2349, "east"), (-5159, 2364, "east"), (-5155, 2356, "south"),
    ]:
        for ly in (65, 66):
            if wb.name((lx, ly, lz)) in AIR and wb.name((lx, ly + 1, lz)) not in AIR:
                wb.place_prop("deng_1", (lx, ly, lz), f, role="Светильник ДНО", group="Освещение", allow_floating=True)
                break

    wb.notes.append("Overhauled NII Agroprom: opened & furnished 8 ground rooms, enriched Instruments, upgraded facades & courtyard, and transformed Protocol DNO underground.")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_nii_plan,
        apply=args.apply,
        backup_prefix="projecty-nii-studio-",
        description="NII Agroprom full ground wings, facades, courtyard & Protocol DNO overhaul",
    )


if __name__ == "__main__":
    main()
