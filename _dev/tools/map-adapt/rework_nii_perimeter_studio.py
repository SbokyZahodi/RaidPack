"""Studio-grade architectural overhaul of NII Agroprom:
- Iconic Soviet PO-2 diamond-ribbed concrete perimeter fence (minecraft:brown_terracotta)
  with rhythmic concrete posts, concrete footing, iron_bars barbed topping, weathered
  breaches/rubble, and upgraded East KPP / Guardhouse + vehicle gate piers.
- Full grounds & courtyard upgrade inside the perimeter: PAG-14 concrete slab aprons,
  worn asphalt/cobble roads, drainage grates (orange_concrete), elevated rusted industrial
  pipe racks linking the 4 storage tanks to the complex, upgraded railway loading platform,
  courtyard transformer substation, and grounded ZCraft logistics/rubble clusters while
  keeping all roads, gates, railway, tractor, and East Electra approaches wide open.
- Articulated Soviet institute facades (damp plinth, pilasters, weathered panels, framed
  recessed 256px ice 4-pane windows with sills/lintels, drainpipes, vents, cable drops)
  preserving iconic silhouette (chimney, skybridge, roof vent stacks, 4 tanks).
- Interior upgrades ONLY for existing open/accessible rooms (South Wing 1F, Central Admin
  1F & 2F + ground arcade, Central-West 1F & 2F, Skybridge + West Balcony, Boiler 2F
  terrace/stalls, East KPP). ZERO new rooms opened, ZERO underground (Y < 69) touches,
  100% preservation of all 133 existing ZCraft props, 10 command_blocks + redstone,
  legacy chest (-5063, 74, 2377), living trees, and protected template.

Hard bans enforced via StudioWorkbench: zero vanilla light emitters, zero minecraft:barrel,
zero vanilla signs, zero unretextured 16px doors, zero coal_block, no 1x1 checkerboards,
no noisy black_concrete on tall vertical columns.

Dry-run by default; --apply commits safely with session.lock & SHA-256 backup.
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
from nbtlib import get  # noqa: E402

# Bounds strictly >= Y=69 (we only edit Y >= 70; zero underground touches!)
BOUNDS = (-5163, -5021, 69, 89, 2311, 2413)

# Protected regions never to be modified structurally
COMMAND_REDSTONE_BOX = (-5070, -5060, 70, 73, 2368, 2384)
LEGACY_CHEST_POS = (-5063, 74, 2377)
TANKS_BOX = (-5159, -5135, 71, 80, 2314, 2337)
TRACTOR_BOX = (-5053, -5045, 71, 75, 2330, 2341)
RAILWAY_BOX = (-5121, -5015, 70, 78, 2317, 2324)

# Static Electra clear zones (keep walkways/pads free of tall blocking props)
ELECTRA_CLEAR_BOX = (-5083, -5036, 71, 74, 2319, 2388)

PROTECTED_TOKENS = (
    "leaves", "_wood", "_log", "examplemod:", "framedblocks:",
    "command_block", "chest", "redstone_wire", "repeater", "comparator",
    "rail", "ladder", "_door", "zcraft_decorations:",
)


def in_box(p: tuple[int, int, int], box: tuple[int, int, int, int, int, int]) -> bool:
    x, y, z = p
    return box[0] <= x <= box[1] and box[2] <= y <= box[3] and box[4] <= z <= box[5]


def is_protected_cell(wb: StudioWorkbench, p: tuple[int, int, int]) -> bool:
    if p == LEGACY_CHEST_POS or in_box(p, COMMAND_REDSTONE_BOX):
        return True
    if in_box(p, TANKS_BOX) or in_box(p, TRACTOR_BOX) or in_box(p, RAILWAY_BOX):
        return True
    orig = wb.view.block(p)
    name = get(orig, "Name")
    if any(tok in name for tok in PROTECTED_TOKENS):
        return True
    be = wb.view.entities.get(p)
    if be:
        be_id = get(be, "id", "")
        if be_id not in ("minecraft:sign", "minecraft:barrel"):
            return True
    return False


def safe_set(wb: StudioWorkbench, x: int, y: int, z: int, material: str, **props) -> bool:
    p = (x, y, z)
    if y < 70 or not wb.in_bounds(p):
        return False
    if is_protected_cell(wb, p):
        return False
    wb.set_block(x, y, z, material, **props)
    return True


def safe_replace_solid(wb: StudioWorkbench, x: int, y: int, z: int, material: str, **props) -> bool:
    p = (x, y, z)
    if y < 70 or not wb.in_bounds(p) or is_protected_cell(wb, p):
        return False
    cur = wb.name(p)
    if cur in AIR or "glass" in cur or "stairs" in cur or "iron_bars" in cur or "fence" in cur or "trapdoor" in cur:
        return False
    if cur in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:dandelion", "minecraft:poppy"):
        return False
    wb.set_block(x, y, z, material, **props)
    return True


def safe_prop(wb: StudioWorkbench, pid: str, pos: tuple[int, int, int], facing: str = "north", **kwargs) -> bool:
    if pos[1] < 70 or not wb.in_bounds(pos):
        return False
    if is_protected_cell(wb, pos):
        return False
    # Clear decorative ground grass/flowers if placing on outdoor ground
    cur = wb.name(pos)
    if cur in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:dandelion", "minecraft:poppy"):
        wb.set_block(*pos, "air")
    return wb.place_prop(pid, pos, facing, **kwargs)


def iron_bars_props(axis: str) -> dict:
    if axis == "x":
        return {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}
    if axis == "z":
        return {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}
    return {"north": "true", "south": "true", "east": "true", "west": "true", "waterlogged": "false"}


# =============================================================================
# PART 1: SOVIET PO-2 PERIMETER FENCE («советский гранник») & EAST KPP
# =============================================================================

def build_po2_segment(
    wb: StudioWorkbench,
    pts: list[tuple[int, int]],
    axis: str,
    *,
    skip_set: set[tuple[int, int]] = frozenset(),
    breach_set: set[tuple[int, int]] = frozenset(),
    chip_set: set[tuple[int, int]] = frozenset(),
    post_step: int = 5,
    force_posts: set[tuple[int, int]] = frozenset(),
    salt: int = 101,
):
    """Build an authentic 3-block tall Soviet PO-2 concrete fence along a 2D line.

    Anatomy:
      Y=70: concrete footing (chiseled_stone_bricks / cobblestone)
      Y=71..73: brown_terracotta PO-2 diamond-ribbed slabs between rhythmic
                gray_wool/cyan_concrete posts (magenta_wool damp base at Y=71)
      Y=74: iron_bars barbed-wire topping on intact spans, stone_brick_slab caps on posts
    """
    n = len(pts)
    for idx, (x, z) in enumerate(pts):
        if (x, z) in skip_set:
            continue

        # Check if any cell in column is protected (e.g. living tree trunk/leaves or train)
        if any(is_protected_cell(wb, (x, y, z)) for y in (71, 72, 73)):
            continue

        h = det_hash(x, 71, z, salt)

        # Grounded concrete footing at Y=70
        if not is_protected_cell(wb, (x, 70, z)):
            foot_mat = "chiseled_stone_bricks" if h < 0.72 else "cobblestone"
            safe_set(wb, x, 70, z, foot_mat)

        # Open breach cells (keep walkable! place low rubble slab only on edges or leave clear)
        if (x, z) in breach_set:
            for y in (71, 72, 73, 74):
                if not is_protected_cell(wb, (x, y, z)):
                    safe_set(wb, x, y, z, "air")
            continue

        # Determine if this column is a structural post
        is_end = (idx == 0 or idx == n - 1)
        prev_gap = idx > 0 and (pts[idx - 1] in skip_set or pts[idx - 1] in breach_set)
        next_gap = idx < n - 1 and (pts[idx + 1] in skip_set or pts[idx + 1] in breach_set)
        is_post = is_end or prev_gap or next_gap or ((x, z) in force_posts) or (idx % post_step == 0)

        # Weathered top-chip damage (not on posts)
        is_chipped = ((x, z) in chip_set) and not is_post

        if is_post:
            safe_set(wb, x, 71, z, "magenta_wool")
            post_mat = "gray_wool" if h < 0.75 else "cyan_concrete"
            safe_set(wb, x, 72, z, post_mat)
            safe_set(wb, x, 73, z, post_mat)
            if not is_protected_cell(wb, (x, 74, z)):
                safe_set(wb, x, 74, z, "stone_brick_slab", type="bottom", waterlogged="false")
        elif is_chipped:
            safe_set(wb, x, 71, z, "brown_terracotta")
            safe_set(wb, x, 72, z, "cobblestone" if h < 0.5 else "brown_terracotta")
            safe_set(wb, x, 73, z, "cobblestone_slab", type="bottom", waterlogged="false")
            if not is_protected_cell(wb, (x, 74, z)):
                safe_set(wb, x, 74, z, "air")
        else:
            # Classic 3-block tall Soviet PO-2 diamond-ribbed slab
            safe_set(wb, x, 71, z, "brown_terracotta")
            safe_set(wb, x, 72, z, "brown_terracotta")
            safe_set(wb, x, 73, z, "brown_terracotta")
            # Barbed-wire / steel grate topping on ~78% of intact panels (realistic missing gaps)
            if not is_protected_cell(wb, (x, 74, z)):
                if det_hash(x, 74, z, salt + 31) < 0.78:
                    safe_set(wb, x, 74, z, "iron_bars", **iron_bars_props(axis))
                else:
                    safe_set(wb, x, 74, z, "air")

    wb.features["po2_fence_segments"] += 1


def build_perimeter_and_kpp(wb: StudioWorkbench):
    # 1. WEST WALL: X=-5160, Z=2313..2382 (preserve existing 3-wide breach Z=2370..2372)
    west_breach = {(-5160, 2370), (-5160, 2371), (-5160, 2372)}
    west_chips = {(-5160, 2331), (-5160, 2332), (-5160, 2354), (-5160, 2368), (-5160, 2374)}
    build_po2_segment(
        wb, [(-5160, z) for z in range(2313, 2383)], "z",
        breach_set=west_breach, chip_set=west_chips, salt=101,
    )
    # Rubble flanking the West breach (inside & outside edges, leaving center Z=2371 clear to walk)
    safe_set(wb, -5160, 71, 2370, "cobblestone_slab", type="bottom", waterlogged="false")
    safe_prop(wb, "sui_shi_dui", (-5159, 71, 2369), "east", role="Завал у пролома забора", group="Периметр")
    safe_prop(wb, "sui_shi_dui", (-5161, 71, 2373), "west", role="Обломки бетона у пролома", group="Периметр")

    # 2. NORTH-WEST WALL: Z=2313, X=-5160..-5120 (behind 4 storage tanks)
    nw_chips = {(-5145, 2313), (-5132, 2313)}
    build_po2_segment(
        wb, [(x, 2313) for x in range(-5160, -5119)], "x",
        chip_set=nw_chips, salt=102,
    )

    # 3. NORTH-EAST WALL: Z=2316, X=-5119..-5031 (north of railway; keep X=-5120, Z=2314..2316 pedestrian gap open!)
    ne_chips = {(-5097, 2316), (-5096, 2316), (-5063, 2316), (-5042, 2316)}
    build_po2_segment(
        wb, [(x, 2316) for x in range(-5119, -5030)], "x",
        chip_set=ne_chips, salt=103,
    )
    # Neat concrete end-post at (-5120, 2313) and (-5119, 2316) already set as endpoints!

    # 4. EAST WALL: X=-5031, Z=2316..2400
    # Skip railway (Z=2318..2324), main vehicle gate (Z=2335..2344), and KPP footprint (Z=2345..2352)
    east_skip = (
        {(-5031, z) for z in range(2318, 2325)}
        | {(-5031, z) for z in range(2335, 2353)}
    )
    east_chips = {(-5031, 2366), (-5031, 2367), (-5031, 2387)}
    build_po2_segment(
        wb, [(-5031, z) for z in range(2316, 2401)], "z",
        skip_set=east_skip, chip_set=east_chips,
        force_posts={(-5031, 2325), (-5031, 2334), (-5031, 2353)}, salt=104,
    )

    # 5. Main East Vehicle Gate Piers (Z=2334 north pier & Z=2343 south-side bollard/barrier beside KPP)
    # Heavy reinforced gate pier at (-5031, 71..74, 2334) with hazard collar
    safe_set(wb, -5031, 70, 2334, "chiseled_stone_bricks")
    safe_set(wb, -5031, 71, 2334, "emerald_ore")
    safe_set(wb, -5031, 72, 2334, "gray_wool")
    safe_set(wb, -5031, 73, 2334, "gray_wool")
    safe_set(wb, -5031, 74, 2334, "chiseled_stone_bricks")
    # Secondary wing pier at (-5032, 71..73, 2334) for gate depth
    safe_set(wb, -5032, 70, 2334, "chiseled_stone_bricks")
    safe_set(wb, -5032, 71, 2334, "magenta_wool")
    safe_set(wb, -5032, 72, 2334, "cyan_concrete")
    safe_set(wb, -5032, 73, 2334, "stone_brick_slab", type="bottom", waterlogged="false")

    # Raised/open checkpoint boom-barrier pylon at south side of road (-5031, 71..73, 2343) — leaves Z=2335..2342 8-wide CLEAR!
    safe_set(wb, -5031, 70, 2343, "chiseled_stone_bricks")
    safe_set(wb, -5031, 71, 2343, "emerald_ore")
    safe_set(wb, -5031, 72, 2343, "cyan_concrete")
    safe_set(wb, -5031, 73, 2343, "stone_brick_slab", type="bottom", waterlogged="false")
    safe_set(wb, -5031, 74, 2343, "air")
    # Clear stray grass/flowers on the gate lane (-5033..-5029, Z=2335..2344)
    for x in range(-5033, -5028):
        for z in range(2335, 2344):
            cur = wb.name((x, 71, z))
            if cur in ("minecraft:grass", "minecraft:tall_grass", "minecraft:dandelion", "minecraft:poppy"):
                safe_set(wb, x, 71, z, "air")

    # 6. East KPP Exterior L-wing fence: Z=2346 (X=-5027..-5023) & X=-5023 (Z=2343..2346)
    build_po2_segment(
        wb, [(x, 2346) for x in range(-5027, -5022)], "x",
        force_posts={(-5027, 2346), (-5023, 2346)}, salt=105,
    )
    build_po2_segment(
        wb, [(-5023, z) for z in range(2343, 2347)], "z",
        force_posts={(-5023, 2343), (-5023, 2346)}, salt=106,
    )

    # 7. SOUTH-EAST & SOUTH PERIMETER SEGMENTS
    build_po2_segment(wb, [(x, 2400) for x in range(-5041, -5030)], "x", salt=107)
    build_po2_segment(wb, [(-5041, z) for z in range(2400, 2412)], "z", salt=108)
    build_po2_segment(
        wb, [(x, 2411) for x in range(-5085, -5040)], "x",
        chip_set={(-5071, 2411), (-5056, 2411)}, salt=109,
    )
    build_po2_segment(wb, [(-5085, z) for z in range(2392, 2412)], "z", salt=110)

    # SOUTH_MID (Z=2392, X=-5135..-5085) — add 1 realistic broken-panel breach at X=-5112..-5110 with concrete rubble
    sm_breach = {(-5112, 2392), (-5111, 2392), (-5110, 2392)}
    sm_chips = {(-5123, 2392), (-5113, 2392), (-5109, 2392), (-5096, 2392)}
    build_po2_segment(
        wb, [(x, 2392) for x in range(-5135, -5084)], "x",
        breach_set=sm_breach, chip_set=sm_chips, salt=111,
    )
    safe_set(wb, -5112, 71, 2392, "cobblestone_slab", type="bottom", waterlogged="false")
    safe_prop(wb, "sui_shi_dui", (-5113, 71, 2391), "north", role="Бетонные обломки у южного пролома", group="Периметр")
    safe_prop(wb, "sui_shi_dui", (-5109, 71, 2393), "south", role="Завал у пролома южного забора", group="Периметр")

    build_po2_segment(wb, [(-5135, z) for z in range(2382, 2393)], "z", salt=112)
    build_po2_segment(
        wb, [(x, 2382) for x in range(-5160, -5134)], "x",
        chip_set={(-5148, 2382)}, salt=113,
    )

    # =========================================================================
    # UPGRADE EAST KPP / GUARDHOUSE (X -5032..-5028, Z 2345..2352, Y 70..75)
    # =========================================================================
    # Floor inside KPP & doorway threshold
    for x in range(-5032, -5027):
        for z in range(2345, 2353):
            if x in (-5032, -5028) or z in (2345, 2352):
                safe_set(wb, x, 70, z, "chiseled_stone_bricks")
            else:
                mat = "purpur_block" if det_hash(x, 70, z, 201) < 0.72 else "purpur_pillar"
                safe_set(wb, x, 70, z, mat)
    safe_set(wb, -5032, 70, 2347, "chiseled_stone_bricks")
    safe_set(wb, -5033, 70, 2347, "chiseled_stone_bricks")

    # KPP Walls (5-tier Soviet guardhouse: magenta_wool plinth, green_wool dado, white_concrete upper, gray_wool corners)
    for x in range(-5032, -5027):
        for z in range(2345, 2353):
            on_x = x in (-5032, -5028)
            on_z = z in (2345, 2352)
            if not (on_x or on_z):
                continue
            is_corner = on_x and on_z
            # Doorway at (-5032, 71..72, 2347)
            if x == -5032 and z == 2347:
                safe_set(wb, x, 71, z, "oak_door", facing="west", half="lower", hinge="left", open="true", powered="false")
                safe_set(wb, x, 72, z, "oak_door", facing="west", half="upper", hinge="left", open="true", powered="false")
                safe_set(wb, x, 73, z, "redstone_ore")
                continue
            # Windows: North gate-watch window (Z=2345, X=-5031..-5029, Y=72), West yard windows (X=-5032, Z=2349 & 2351, Y=72), East lookout (X=-5028, Z=2348..2349, Y=72)
            is_win = (
                (z == 2345 and x in (-5031, -5030, -5029))
                or (x == -5032 and z in (2349, 2350, 2351))
                or (x == -5028 and z in (2349, 2350))
            )
            if is_corner:
                safe_set(wb, x, 71, z, "magenta_wool")
                safe_set(wb, x, 72, z, "gray_wool")
                safe_set(wb, x, 73, z, "gray_wool")
            else:
                safe_set(wb, x, 71, z, "magenta_wool" if (x == -5028 or z == 2352) else "green_wool")
                if is_win:
                    safe_set(wb, x, 72, z, "ice")
                else:
                    safe_set(wb, x, 72, z, "green_wool")
                safe_set(wb, x, 73, z, "white_concrete")

    # KPP Ceiling & Weathered Corrugated Roof Overhang (Y=74..75)
    for x in range(-5033, -5027):
        for z in range(2344, 2354):
            inside_kpp = (-5031 <= x <= -5029 and 2346 <= z <= 2351)
            on_kpp_wall = (-5032 <= x <= -5028 and 2345 <= z <= 2352) and not inside_kpp
            if inside_kpp:
                safe_set(wb, x, 74, z, "purple_glazed_terracotta")
                safe_set(wb, x, 75, z, "stone_brick_slab", type="bottom", waterlogged="false")
            elif on_kpp_wall:
                safe_set(wb, x, 74, z, "cyan_concrete")
                safe_set(wb, x, 75, z, "polished_andesite_slab", type="bottom", waterlogged="false")
            else:
                # Overhanging rain awning on North (facing vehicle gate) & West (facing yard entrance)
                if z == 2344 and -5032 <= x <= -5028:
                    safe_set(wb, x, 74, z, "polished_andesite_slab", type="top", waterlogged="false")
                elif x == -5033 and 2345 <= z <= 2352:
                    safe_set(wb, x, 74, z, "polished_andesite_slab", type="top", waterlogged="false")
    # Small roof exhaust stub on KPP (no awkward vertical iron_bars needle)
    safe_set(wb, -5029, 75, 2351, "cyan_terracotta")
    safe_set(wb, -5029, 76, 2351, "air")
    # Wall breaker box & cable drop inside KPP
    safe_set(wb, -5028, 72, 2346, "light_gray_glazed_terracotta", facing="west")
    safe_set(wb, -5028, 73, 2346, "quartz_pillar", axis="y")
    safe_set(wb, -5028, 73, 2351, "dropper", facing="west", triggered="false")

    # KPP Interior Props (guard desk looking out North window, chair, radio, filing cabinet, lamp, clutter)
    safe_prop(wb, "sfz_zhuozi_2", (-5030, 71, 2346), "south", role="Стол дежурного КПП", group="КПП")
    safe_prop(wb, "sfz_dengzi", (-5030, 71, 2348), "north", role="Стул дежурного КПП", group="КПП")
    safe_prop(wb, "sfz_wenjiangui", (-5029, 71, 2351), "north", role="Шкаф пропусков КПП", group="КПП")
    safe_prop(wb, "sfz_lajitong", (-5031, 71, 2351), "east", role="Урна КПП", group="КПП")
    safe_prop(wb, "sfz_sanluodebaozhi", (-5031, 71, 2349), "north", role="Разбросанные журналы КПП", group="КПП")
    safe_prop(wb, "deng_1", (-5030, 73, 2348), "south", role="Светильник КПП", group="КПП", allow_floating=True)
    # Outdoor KPP porch concrete curb & drum
    safe_prop(wb, "sfz_lajitong", (-5033, 71, 2349), "west", role="Урна у входа в КПП", group="КПП")
    safe_prop(wb, "conwallblocker_2", (-5033, 71, 2345), "west", role="Бетонный блок у КПП", group="КПП")
    wb.features["kpp_upgraded"] += 1


# =============================================================================
# PART 2: GROUNDS & COURTYARD OVERHAUL (INSIDE PERIMETER)
# =============================================================================

def inside_perimeter_ground(x: int, z: int) -> bool:
    """True if (x, z) is inside the NII perimeter fence polygon."""
    if x <= -5160 or x >= -5031:
        return False
    if x <= -5120 and z <= 2313:
        return False
    if x > -5120 and z <= 2316:
        return False
    if x <= -5135 and z >= 2382:
        return False
    if -5135 < x <= -5085 and z >= 2392:
        return False
    if -5085 < x <= -5041 and z >= 2411:
        return False
    if x > -5041 and z >= 2400:
        return False
    return True


def is_under_building(x: int, z: int) -> bool:
    """Rough building footprint boxes (we do NOT overwrite interior building floors here)."""
    boxes = [
        (-5148, -5134, 2351, 2372),  # West Bldg
        (-5118, -5104, 2341, 2362),  # Central-West
        (-5093, -5082, 2338, 2370),  # Boiler / East-Central
        (-5080, -5047, 2347, 2359),  # North Wing
        (-5075, -5053, 2368, 2384),  # Central Admin
        (-5080, -5047, 2393, 2407),  # South Wing
        (-5032, -5028, 2345, 2352),  # KPP
    ]
    return any(x0 <= x <= x1 and z0 <= z <= z1 for x0, x1, z0, z1 in boxes)


def upgrade_grounds_and_courtyard(wb: StudioWorkbench):
    # 2A. Surface Hierarchy at Y=70 inside the perimeter
    for x in range(-5159, -5031):
        for z in range(2314, 2411):
            if not inside_perimeter_ground(x, z) or is_under_building(x, z):
                continue
            if in_box((x, 70, z), RAILWAY_BOX) or in_box((x, 71, z), RAILWAY_BOX):
                continue
            if is_protected_cell(wb, (x, 70, z)):
                continue

            cur70 = wb.name((x, 70, z))
            cur71 = wb.name((x, 71, z))
            # Never overwrite living grass islands or tree root dirt under existing trees
            if cur70 == "minecraft:grass_block":
                # Keep natural grass lawns (courtyard planters, around trees, outer green strips),
                # only upgrade bare dirt/stone/cobble paved surfaces!
                continue
            if cur71 not in AIR and cur71 not in ("minecraft:grass", "minecraft:tall_grass", "minecraft:dandelion", "minecraft:poppy"):
                # Don't disturb existing solid ground structures (tanks, railway ramp, walls, props)
                continue

            h = det_hash(x, 70, z, 303)

            # Zone 1: 4 Storage Tanks containment pad (X -5159..-5134, Z 2314..2339)
            if -5159 <= x <= -5134 and 2314 <= z <= 2339:
                if x == -5134 or z == 2339:
                    mat = "chiseled_stone_bricks"
                elif (x in (-5146, -5147) or z in (2325, 2326)) and h < 0.35:
                    mat = "orange_concrete" if ((x + z) % 5 == 0) else "clay"
                else:
                    mat = "clay" if h < 0.62 else ("netherrack" if h < 0.84 else "cobblestone")
                safe_set(wb, x, 70, z, mat)
                continue

            # Zone 2: Main Vehicle Driveway (East Gate -> North Yard -> East Road -> West Courtyard)
            is_east_road = (-5045 <= x <= -5032 and 2331 <= z <= 2398)
            is_north_drive = (-5133 <= x <= -5032 and 2331 <= z <= 2343)
            is_south_drive = (-5133 <= x <= -5081 and 2373 <= z <= 2390)
            if is_east_road or is_north_drive or is_south_drive:
                # Road curb edging
                on_curb = (
                    (is_north_drive and z in (2331, 2343))
                    or (is_east_road and x in (-5045, -5032))
                    or (is_south_drive and z in (2373, 2390))
                )
                if on_curb:
                    mat = "chiseled_stone_bricks" if h < 0.78 else "cobblestone"
                else:
                    # Cohesive weathered Soviet road surface (macro patches on 3x3 grid — NO snow layer, NO 1x1 checkerboard!)
                    hp = det_hash(x // 3, 70, z // 3, 309)
                    if hp < 0.42:
                        mat = "cobblestone" if h < 0.80 else "stone"
                    elif hp < 0.76:
                        mat = "stone" if h < 0.75 else "andesite"
                    else:
                        mat = "clay" if h < 0.60 else "cobblestone"
                safe_set(wb, x, 70, z, mat)
                continue

            # Zone 3: Large calm PAG-14 Concrete Slab Courtyard & Aprons (5x5 slab grid, smooth cohesive tone)
            is_joint = (x % 5 == 0) or (z % 5 == 0)
            hp_yard = det_hash(x // 5, 70, z // 5, 317)
            if is_joint:
                mat = "clay" if h < 0.72 else "cobblestone"
            else:
                mat = "smooth_stone" if hp_yard < 0.68 else ("quartz_block" if hp_yard < 0.88 else "andesite")
            safe_set(wb, x, 70, z, mat)

    # 2B. Recessed Industrial Floor Drainage Channels (orange_concrete grates at Y=70)
    # Courtyard drainage line running east-west along Z=2365 and north-south near loading zone X=-5127
    for x in range(-5132, -5095):
        if x % 2 == 0 or (-5120 <= x <= -5106):
            if not is_under_building(x, 2366) and wb.name((x, 71, 2366)) in AIR:
                safe_set(wb, x, 70, 2366, "orange_concrete" if x % 3 != 0 else "clay")
    for z in range(2344, 2372):
        if not is_under_building(-5151, z) and wb.name((-5151, 71, z)) in AIR:
            safe_set(wb, -5151, 70, z, "orange_concrete" if z % 4 == 0 else "clay")
    # Drain line beside East Road / North Wing apron
    for x in range(-5078, -5048):
        if wb.name((x, 71, 2345)) in AIR and wb.name((x, 70, 2345)) != "minecraft:grass_block":
            safe_set(wb, x, 70, 2345, "orange_concrete" if x % 4 == 0 else "chiseled_stone_bricks")

    # 2C. Upgrade Railway Loading Platform (X -5119..-5032, Z 2325..2328, Y 71..72)
    for x in range(-5119, -5031):
        if is_protected_cell(wb, (x, 71, 2325)):
            continue
        h = det_hash(x, 71, 2325, 311)
        # North retaining face Z=2325 facing the train track
        safe_set(wb, x, 71, 2325, "emerald_ore" if x % 8 == 0 else ("magenta_wool" if h < 0.7 else "clay"))
        safe_set(wb, x, 72, 2325, "stone_brick_slab", type="bottom", waterlogged="false")
        # Platform deck Z=2326..2327
        for z in (2326, 2327):
            safe_set(wb, x, 71, z, "gray_wool" if x % 6 == 0 else "smooth_stone")
            deck_slab = "smooth_stone_slab" if (x % 4 != 0) else "cobblestone_slab"
            safe_set(wb, x, 72, z, deck_slab, type="bottom", waterlogged="false")
        # South curb edge Z=2328 facing yard road
        safe_set(wb, x, 71, 2328, "magenta_wool" if x % 5 == 0 else "chiseled_stone_bricks")
        safe_set(wb, x, 72, 2328, "stone_brick_slab", type="bottom", waterlogged="false")
    # Platform loading steps down to yard road at X=-5105..-5103 and X=-5066..-5064
    for sx_start in (-5105, -5066):
        for sx in range(sx_start, sx_start + 3):
            safe_set(wb, sx, 71, 2329, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            safe_set(wb, sx, 72, 2328, "air")
    wb.features["railway_platform_upgraded"] += 1

    # 2D. Elevated Rusted Industrial Pipe Rack linking the 4 Storage Tanks to the Central-West & Boiler Wings
    # Runs at Y=75 (stanchions at X=-5133, -5126, -5119) so players walk freely underneath (Y=71..74 clear!)
    # Branch 1: Tanks east edge (-5135, 75, 2333) -> (-5119, 75, 2333) -> turns south to Central-West North wall (Z=2341)
    for x in range(-5135, -5118):
        if wb.name((x, 75, 2333)) in AIR:
            safe_set(wb, x, 75, 2333, "cyan_terracotta" if x % 4 != 0 else "nether_bricks")
        if wb.name((x, 75, 2334)) in AIR:
            safe_set(wb, x, 75, 2334, "chain", axis="x", waterlogged="false")
    for z in range(2333, 2342):
        if wb.name((-5119, 75, z)) in AIR:
            safe_set(wb, -5119, 75, z, "cyan_terracotta" if z % 3 != 0 else "nether_bricks")
    # Vertical steel/concrete pipe-rack stanchions grounded on concrete plinths (solid cyan_concrete — no flimsy bar!)
    for px, pz in [(-5134, 2333), (-5126, 2333), (-5119, 2333)]:
        safe_set(wb, px, 70, pz, "chiseled_stone_bricks")
        safe_set(wb, px, 71, pz, "magenta_wool")
        safe_set(wb, px, 72, pz, "cyan_concrete")
        safe_set(wb, px, 73, pz, "cyan_concrete")
        safe_set(wb, px, 74, pz, "redstone_ore")
    # Branch 2: Pipe bridge connecting Central-West East wall (-5104, 76, 2346) -> Boiler West wall (-5093, 76, 2346)
    for x in range(-5104, -5092):
        if wb.name((x, 76, 2346)) in AIR:
            safe_set(wb, x, 76, 2346, "cyan_terracotta" if x % 3 != 0 else "nether_bricks")
        if wb.name((x, 76, 2347)) in AIR:
            safe_set(wb, x, 76, 2347, "chain", axis="x", waterlogged="false")
    wb.features["industrial_pipe_racks"] += 2

    # 2E. Courtyard Yard Electrical Substation (replaces raw netherrack block at X=-5117..-5116, Z=2378..2382, Y=71..74)
    for x in (-5117, -5116):
        for z in range(2378, 2383):
            safe_set(wb, x, 70, z, "chiseled_stone_bricks")
            safe_set(wb, x, 71, z, "magenta_wool")
            safe_set(wb, x, 72, z, "cyan_terracotta" if z in (2379, 2381) else "gray_wool")
            safe_set(wb, x, 73, z, "cyan_concrete" if z == 2380 else "gray_wool")
            safe_set(wb, x, 74, z, "polished_andesite_slab", type="bottom", waterlogged="false")
    # Instrument/breaker faces on east side of substation
    safe_set(wb, -5116, 72, 2379, "light_gray_glazed_terracotta", facing="east")
    safe_set(wb, -5116, 72, 2381, "white_glazed_terracotta", facing="east")
    safe_set(wb, -5116, 73, 2378, "quartz_pillar", axis="y")
    safe_set(wb, -5117, 75, 2380, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    safe_set(wb, -5116, 75, 2380, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    # Protective concrete curb & hazard corner
    safe_set(wb, -5115, 70, 2378, "emerald_ore")
    safe_set(wb, -5115, 70, 2382, "emerald_ore")
    wb.features["courtyard_substation"] += 1

    # 2F. Tractor Maintenance Pad accent (X=-5056..-5053, Z=2333..2339 — tractor itself 100% untouched!)
    safe_prop(wb, "sfz_luntai", (-5054, 71, 2335), "east", role="Запасное колесо трактора", group="Трактор")
    safe_prop(wb, "sfz_youtong", (-5054, 71, 2337), "north", role="Бочка ГСМ у трактора", group="Трактор")

    # 2G. Organized Outdoor Logistics Clusters & Perimeter Debris (all main routes & Electra zone clear!)
    outdoor_props = [
        # West yard between West Building and West PO-2 fence (X -5158..-5150)
        ("sfz_shuiniguan", (-5156, 71, 2348), "east", "Бетонные трубы у западного забора", "Западный двор"),
        ("sfz_csmuxiang", (-5156, 71, 2354), "east", "Складской ящик", "Западный двор"),
        ("sfz_youtong", (-5156, 71, 2356), "north", "Бочка с реагентами", "Западный двор"),
        ("sfz_youtong", (-5155, 71, 2356), "east", "Бочка ГСМ", "Западный двор"),
        ("sfz_luntai_2", (-5156, 71, 2362), "east", "Старые покрышки", "Западный двор"),
        ("sfz_yiduizhuantou", (-5157, 71, 2366), "north", "Сложенный битый кирпич", "Западный двор"),
        ("conwallblocker_1", (-5157, 71, 2376), "east", "Бетонный блок ФБС", "Западный двор"),
        ("sfz_laji_3", (-5154, 71, 2379), "north", "Дворовый мусор", "Западный двор"),

        # Central courtyard west logistics bay (tucked near West Building east wall & planters)
        ("conwallblocker_2", (-5132, 71, 2363), "east", "Бетонный отбойник", "Центральный двор"),
        ("sfz_csmuxiang", (-5131, 71, 2367), "east", "Ящик с оборудованием", "Центральный двор"),
        ("sfz_mutouxiangzi", (-5131, 71, 2369), "south", "Деревянная тара", "Центральный двор"),
        ("sfz_youtong", (-5132, 71, 2370), "east", "Бочка у погрузки", "Центральный двор"),
        ("sfz_laji_4", (-5129, 71, 2368), "west", "Упаковочный мусор", "Центральный двор"),

        # Underpass & Central-West south yard (tucked beside walls, road wide open)
        ("sfz_mubandui", (-5101, 71, 2368), "south", "Штабель досок", "Центральный двор"),
        ("sfz_youtong", (-5099, 71, 2368), "north", "Бочка у мастерской", "Центральный двор"),
        ("sfz_zhixiangdui", (-5098, 71, 2369), "west", "Коробки во дворе", "Центральный двор"),
        ("sfz_lajitong", (-5106, 71, 2364), "south", "Урна у лестницы корпуса", "Центральный двор"),

        # South-Mid fence line logistics & concrete rubble (Z=2389..2391)
        ("conwallblocker_1", (-5131, 71, 2390), "north", "Бетонные блоки у забора", "Южный периметр"),
        ("conwallblocker_3", (-5127, 71, 2390), "north", "Бетонный блок", "Южный периметр"),
        ("sfz_youtong", (-5100, 71, 2390), "north", "Ржавая бочка у забора", "Южный периметр"),
        ("sfz_luntai", (-5098, 71, 2390), "north", "Старая шина", "Южный периметр"),
        ("sfz_dishangsanluodezhuantou", (-5121, 71, 2390), "east", "Битый кирпич у забора", "Южный периметр"),

        # South Wing & Central Admin courtyard apron clutter
        ("sfz_lajitong", (-5055, 71, 2392), "north", "Урна у входа в южное крыло", "Южное крыло"),
        ("sfz_dishangsanluodezhuantou", (-5079, 71, 2391), "south", "Осколки бетона у цоколя", "Южное крыло"),
        ("sfz_laji_5", (-5081, 71, 2376), "west", "Мусор у угла котельной", "Центральный двор"),

        # Tanks service yard (south of tanks, clear of road)
        ("sfz_youtong", (-5149, 71, 2338), "south", "Бочка у резервуаров", "Резервуарный парк"),
        ("sfz_youtong", (-5148, 71, 2338), "south", "Бочка у резервуаров", "Резервуарный парк"),
        ("sfz_csmuxiang", (-5140, 71, 2338), "south", "Ящик ЗИП резервуаров", "Резервуарный парк"),

        # Railway platform cargo clusters (west half, well clear of East Electra markers!)
        ("sfz_csmuxiang", (-5114, 72, 2327), "south", "Грузовой ящик на рампе", "ЖД рампа"),
        ("sfz_zhixiangdui", (-5112, 72, 2327), "south", "Коробки на рампе", "ЖД рампа"),
        ("sfz_youtong", (-5096, 72, 2327), "south", "Бочка на рампе", "ЖД рампа"),
        ("sfz_mutouxiangzi", (-5094, 72, 2327), "south", "Тара на рампе", "ЖД рампа"),

        # East perimeter near South-East corner (tucked against fence at X=-5033, clear of road & Electra)
        ("conwallblocker_2", (-5033, 71, 2394), "west", "Блок у восточного забора", "Восточный периметр"),
        ("sui_shi_dui", (-5033, 71, 2397), "west", "Обломки бетона", "Восточный периметр"),
    ]
    for pid, pos, facing, role, grp in outdoor_props:
        safe_prop(wb, pid, pos, facing, role=role, group=grp)


# =============================================================================
# PART 3: ARTICULATED SOVIET INSTITUTE FACADES (SILHOUETTE PRESERVED)
# =============================================================================

def articulate_facade_wall(
    wb: StudioWorkbench,
    cells: list[tuple[int, int]],
    y_base: int,
    y_top: int,
    *,
    facing_out: str,
    pilaster_step: int = 5,
    plinth_h: int = 1,
    belt_ys: tuple[int, ...] = (),
    window_ys: tuple[int, ...] = (),
    add_blind_windows: bool = False,
    drainpipe_ends: bool = True,
    vent_y: int | None = None,
    salt: int = 401,
):
    """Articulate an exterior building wall into multi-tier Soviet institute architecture.

    - Preserves all doors, ladders, stairs, existing props, and protected blocks.
    - Replaces monotonous quartz/smooth_stone_slab with damp plinth, pilasters,
      weathered panels, floor belt courses, recessed/framed 256px `ice` 4-pane windows,
      external drainpipes (cyan_terracotta), and wall vents (dropper).
    - NEVER breaks open walled-off rooms: blind windows only replace the outer block
      if there is NOT air behind it or we explicitly place solid backing behind them!
    """
    n = len(cells)
    # Normal vector pointing INWARD from the wall
    in_vec = {"north": (0, 1), "south": (0, -1), "west": (1, 0), "east": (-1, 0)}[facing_out]

    for idx, (x, z) in enumerate(cells):
        is_end = (idx == 0 or idx == n - 1)
        is_pilaster = is_end or (idx % pilaster_step == 0)

        for y in range(y_base, y_top + 1):
            p = (x, y, z)
            if is_protected_cell(wb, p):
                continue
            cur = wb.name(p)
            if cur in AIR or "stairs" in cur or "iron_bars" in cur:
                continue

            # Upgrade existing glass/glass_pane exterior windows to 256px Soviet 4-pane `ice`!
            if "glass" in cur:
                safe_set(wb, x, y, z, "ice")
                # Add stone sill below & concrete lintel above if solid
                if y - 1 >= y_base and wb.name((x, y - 1, z)) not in AIR and "glass" not in wb.name((x, y - 1, z)):
                    safe_replace_solid(wb, x, y - 1, z, "chiseled_stone_bricks")
                if y + 1 <= y_top and wb.name((x, y + 1, z)) not in AIR and "glass" not in wb.name((x, y + 1, z)):
                    safe_replace_solid(wb, x, y + 1, z, "gray_wool")
                continue

            # Skip non-structural facade blocks (roof slabs etc.)
            if cur not in (
                "minecraft:chiseled_quartz_block", "minecraft:quartz_block",
                "minecraft:smooth_stone_slab", "minecraft:white_wool",
                "minecraft:stone_bricks", "minecraft:cracked_stone_bricks",
                "minecraft:mossy_stone_bricks", "minecraft:green_wool",
                "minecraft:nether_bricks",
            ):
                continue

            h = det_hash(x, y, z, salt)
            rel_y = y - y_base

            if is_pilaster:
                if rel_y < plinth_h:
                    safe_set(wb, x, y, z, "magenta_wool")
                else:
                    safe_set(wb, x, y, z, "gray_wool")
            elif rel_y < plinth_h:
                safe_set(wb, x, y, z, "magenta_wool" if h < 0.78 else "clay")
            elif y in belt_ys:
                safe_set(wb, x, y, z, "gray_wool" if h < 0.85 else "chiseled_stone_bricks")
            elif add_blind_windows and (y in window_ys) and (idx % pilaster_step in (2, 3)):
                # Only install a framed 256px `ice` blind-window if we keep a solid dark backing
                # inside (NEVER breaches walled-off interior!)
                bx, bz = x + in_vec[0], z + in_vec[1]
                back_cur = wb.name((bx, y, bz))
                if back_cur in AIR and not is_protected_cell(wb, (bx, y, bz)):
                    # Darken interior backing behind blind window so it reads like a dark room inside
                    safe_set(wb, bx, y, bz, "clay")
                    safe_set(wb, x, y, z, "ice")
                else:
                    # Solid behind already -> waffle concrete relief panel
                    safe_set(wb, x, y, z, "coal_ore" if h < 0.6 else "quartz_block")
            else:
                # Weathered Soviet institute concrete panels (quartz_block / white_concrete / occasional waffle panel)
                if y == y_top:
                    safe_set(wb, x, y, z, "chiseled_quartz_block" if h < 0.7 else "gray_wool")
                elif h < 0.52:
                    safe_set(wb, x, y, z, "quartz_block")
                elif h < 0.82:
                    safe_set(wb, x, y, z, "white_concrete")
                elif h < 0.92:
                    safe_set(wb, x, y, z, "chiseled_quartz_block")
                else:
                    safe_set(wb, x, y, z, "clay")

        # Wall vents at upper tier
        if vent_y is not None and not is_pilaster and (idx % (pilaster_step * 2) == 2):
            if wb.name((x, vent_y, z)) not in AIR and "glass" not in wb.name((x, vent_y, z)) and wb.name((x, vent_y, z)) != "minecraft:ice":
                safe_replace_solid(wb, x, vent_y, z, "dropper", facing=facing_out, triggered="false")

    # External rusted drainpipes (cyan_terracotta) embedded cleanly near ends
    if drainpipe_ends and n >= 8:
        for ei in (1, n - 2):
            dx, dz = cells[ei]
            for y in range(y_base + 1, y_top):
                if wb.name((dx, y, dz)) not in AIR and "glass" not in wb.name((dx, y, dz)) and wb.name((dx, y, dz)) != "minecraft:ice":
                    safe_replace_solid(wb, dx, y, dz, "cyan_terracotta")

    wb.features["facades_articulated"] += 1


def upgrade_all_facades(wb: StudioWorkbench):
    # 3.1 North Wing (X -5080..-5047, Z 2347..2359, Y 71..74 — WALLED OFF, facades ONLY!)
    articulate_facade_wall(
        wb, [(x, 2347) for x in range(-5080, -5046)], 71, 74,
        facing_out="north", pilaster_step=5, vent_y=74, salt=411,
    )
    articulate_facade_wall(
        wb, [(x, 2359) for x in range(-5080, -5046)], 71, 74,
        facing_out="south", pilaster_step=5, window_ys=(72, 73), add_blind_windows=True, vent_y=74, salt=412,
    )
    articulate_facade_wall(
        wb, [(-5047, z) for z in range(2347, 2360)], 71, 74,
        facing_out="east", pilaster_step=4, window_ys=(72, 73), add_blind_windows=True, vent_y=74, salt=413,
    )
    articulate_facade_wall(
        wb, [(-5080, z) for z in range(2347, 2360)], 71, 74,
        facing_out="west", pilaster_step=4, drainpipe_ends=False, salt=414,
    )

    # 3.2 South Wing (X -5080..-5047, Z 2393..2407, Y 71..74 — OPEN interior!)
    articulate_facade_wall(
        wb, [(x, 2407) for x in range(-5080, -5046)], 71, 74,
        facing_out="south", pilaster_step=5, vent_y=74, salt=421,
    )
    articulate_facade_wall(
        wb, [(x, 2393) for x in range(-5080, -5046)], 71, 74,
        facing_out="north", pilaster_step=5, vent_y=74, salt=422,
    )
    articulate_facade_wall(
        wb, [(-5047, z) for z in range(2393, 2408)], 71, 74,
        facing_out="east", pilaster_step=4, vent_y=74, salt=423,
    )
    articulate_facade_wall(
        wb, [(-5080, z) for z in range(2393, 2408)], 71, 74,
        facing_out="west", pilaster_step=4, vent_y=74, salt=424,
    )
    # Frame existing South Wing double oak_door entrance at X=-5053..-5052, Z=2393 with steel lintel & canopy
    for x in (-5054, -5051):
        for y in (71, 72, 73):
            safe_replace_solid(wb, x, y, 2393, "cyan_concrete")
    for x in (-5053, -5052):
        safe_replace_solid(wb, x, 73, 2393, "redstone_ore")
        if wb.name((x, 74, 2392)) in AIR:
            safe_set(wb, x, 74, 2392, "polished_andesite_slab", type="bottom", waterlogged="false")
    for x in (-5054, -5051):
        if wb.name((x, 74, 2392)) in AIR:
            safe_set(wb, x, 74, 2392, "polished_andesite_slab", type="bottom", waterlogged="false")

    # 3.3 Central Admin Building (X -5075..-5053, Z 2368..2383, Y 71..81 — 1F/2F OPEN, ground command_blocks PROTECTED!)
    articulate_facade_wall(
        wb, [(x, 2368) for x in range(-5075, -5052)], 71, 81,
        facing_out="north", pilaster_step=5, plinth_h=2, belt_ys=(73, 77, 81), vent_y=76, salt=431,
    )
    articulate_facade_wall(
        wb, [(x, 2383) for x in range(-5075, -5052)], 71, 81,
        facing_out="south", pilaster_step=5, plinth_h=2, belt_ys=(73, 77, 81), vent_y=76, salt=432,
    )
    articulate_facade_wall(
        wb, [(-5053, z) for z in range(2368, 2384)], 71, 81,
        facing_out="east", pilaster_step=4, plinth_h=2, belt_ys=(73, 77, 81), vent_y=80, salt=433,
    )
    articulate_facade_wall(
        wb, [(-5075, z) for z in range(2368, 2384)], 71, 81,
        facing_out="west", pilaster_step=4, plinth_h=2, belt_ys=(73, 77, 81), drainpipe_ends=False, salt=434,
    )
    # Vertical cable conduit along Central Admin East corner
    for y in range(72, 81):
        safe_replace_solid(wb, -5053, y, 2370, "quartz_pillar", axis="y")

    # 3.4 West Building (X -5148..-5134, Z 2351..2372, Y 71..79 — 1F WALLED OFF, upper balcony OPEN!)
    articulate_facade_wall(
        wb, [(-5148, z) for z in range(2351, 2373)], 71, 79,
        facing_out="west", pilaster_step=5, plinth_h=2, belt_ys=(75, 79),
        window_ys=(76, 77), add_blind_windows=True, vent_y=74, salt=441,
    )
    articulate_facade_wall(
        wb, [(-5134, z) for z in range(2351, 2373)], 71, 79,
        facing_out="east", pilaster_step=5, plinth_h=2, belt_ys=(75, 79),
        vent_y=74, salt=442,
    )
    articulate_facade_wall(
        wb, [(x, 2351) for x in range(-5148, -5133)], 71, 79,
        facing_out="north", pilaster_step=4, plinth_h=2, belt_ys=(75, 79),
        window_ys=(76, 77), add_blind_windows=True, vent_y=74, salt=443,
    )
    articulate_facade_wall(
        wb, [(x, 2372) for x in range(-5148, -5133)], 71, 79,
        facing_out="south", pilaster_step=4, plinth_h=2, belt_ys=(75, 79),
        window_ys=(76, 77), add_blind_windows=True, vent_y=74, salt=444,
    )

    # 3.5 Central-West Building (X -5118..-5104, Z 2341..2362, Y 71..79 — 1F Y73 & 2F Y77 OPEN!)
    articulate_facade_wall(
        wb, [(x, 2341) for x in range(-5118, -5103)], 71, 79,
        facing_out="north", pilaster_step=4, plinth_h=2, belt_ys=(72, 76, 79), salt=451,
    )
    articulate_facade_wall(
        wb, [(x, 2362) for x in range(-5118, -5103)], 71, 79,
        facing_out="south", pilaster_step=4, plinth_h=2, belt_ys=(72, 76, 79), salt=452,
    )
    articulate_facade_wall(
        wb, [(-5118, z) for z in range(2341, 2363)], 71, 79,
        facing_out="west", pilaster_step=5, plinth_h=2, belt_ys=(72, 76, 79), vent_y=75, salt=453,
    )
    articulate_facade_wall(
        wb, [(-5104, z) for z in range(2341, 2363)], 71, 79,
        facing_out="east", pilaster_step=5, plinth_h=2, belt_ys=(72, 76, 79), vent_y=75, salt=454,
    )

    # 3.6 Boiler / East-Central Wing (X -5093..-5082, Z 2338..2370, Y 71..75 — 1F WALLED OFF, chimney preserved!)
    articulate_facade_wall(
        wb, [(-5093, z) for z in range(2338, 2371)], 71, 74,
        facing_out="west", pilaster_step=5, plinth_h=1, vent_y=74, salt=461,
    )
    articulate_facade_wall(
        wb, [(-5082, z) for z in range(2338, 2371)], 71, 74,
        facing_out="east", pilaster_step=5, plinth_h=1, vent_y=74, salt=462,
    )
    articulate_facade_wall(
        wb, [(x, 2338) for x in range(-5093, -5081)], 71, 74,
        facing_out="north", pilaster_step=4, plinth_h=1, vent_y=74, salt=463,
    )
    articulate_facade_wall(
        wb, [(x, 2370) for x in range(-5093, -5081)], 71, 74,
        facing_out="south", pilaster_step=4, plinth_h=1, vent_y=74, salt=464,
    )
    # Industrial steel boiler flue pipe along West wall of Boiler Wing near chimney
    for y in range(71, 76):
        safe_replace_solid(wb, -5093, y, 2343, "cyan_terracotta")
        safe_replace_solid(wb, -5082, y, 2343, "cyan_terracotta")

    # 3.7 Elevated Skybridge Gallery (X -5133..-5119, Z 2352 & 2357, Y 75..78)
    for x in range(-5133, -5118):
        is_rib = ((x + 5133) % 3 == 0)
        for z in (2352, 2357):
            # Lower spandrel Y=75: rusted metal sheet & ribs
            safe_replace_solid(wb, x, 75, z, "gray_wool" if is_rib else "cyan_terracotta")
            # Mid gallery window band Y=76..77: crisp 256px `ice` windows between structural ribs!
            if is_rib:
                safe_replace_solid(wb, x, 76, z, "gray_wool")
                safe_replace_solid(wb, x, 77, z, "gray_wool")
            else:
                if wb.name((x, 76, z)) not in AIR or wb.name((x, 75, z)) not in AIR:
                    safe_set(wb, x, 76, z, "ice")
                safe_replace_solid(wb, x, 77, z, "cyan_concrete")
            # Upper cornice Y=78
            safe_replace_solid(wb, x, 78, z, "gray_wool" if is_rib else "nether_bricks")
    wb.features["skybridge_upgraded"] += 1


# =============================================================================
# PART 4: EXISTING OPEN INTERIORS ONLY (ZERO NEW ROOMS OPENED!)
# =============================================================================

def dress_existing_south_wing(wb: StudioWorkbench):
    """Upgrade the EXISTING open South Wing 1F (X -5080..-5047, Z 2393..2407, floor Y=70, Y=71..74).
    Preserves all 25 existing ZCraft props in east hall; furnishes the already-open west alcove!
    """
    # 1. Floor (Y=70) across both open halves
    for x in range(-5079, -5047):
        for z in range(2394, 2407):
            if is_protected_cell(wb, (x, 70, z)):
                continue
            edge = (x in (-5079, -5070, -5068, -5048) or z in (2394, 2406))
            h = det_hash(x, 70, z, 501)
            if x == -5069 and z in (2405, 2406):
                mat = "chiseled_stone_bricks"
            elif edge:
                mat = "clay" if h < 0.78 else "netherrack"
            else:
                mat = "purpur_block" if h < 0.80 else "purpur_pillar"
            safe_set(wb, x, 70, z, mat)

    # Clear stray grass growing inside the already-open South Wing west alcove (X -5079..-5070)
    for x in range(-5079, -5047):
        for z in range(2394, 2407):
            if wb.name((x, 71, z)) in ("minecraft:grass", "minecraft:tall_grass", "minecraft:poppy", "minecraft:dandelion"):
                safe_set(wb, x, 71, z, "air")

    # 2. Internal Partition at X=-5069 (Z=2394..2404) — 5-tier Soviet office plaster
    for z in range(2394, 2405):
        is_pil = (z in (2394, 2399, 2404))
        for y in range(71, 75):
            if is_pil:
                safe_replace_solid(wb, -5069, y, z, "magenta_wool" if y == 71 else "gray_wool")
            else:
                mat = "magenta_wool" if y == 71 else ("green_wool" if y == 72 else ("white_concrete" if y == 73 else "quartz_block"))
                safe_replace_solid(wb, -5069, y, z, mat)
    # Steel lintel over existing opening at X=-5069, Z=2405..2406
    for z in (2405, 2406):
        safe_set(wb, -5069, 73, z, "redstone_ore")
        safe_set(wb, -5069, 74, z, "gray_wool")
    # Cable drop & breaker panel on internal partition
    safe_replace_solid(wb, -5069, 72, 2396, "quartz_pillar", axis="x")
    safe_replace_solid(wb, -5069, 73, 2396, "quartz_pillar", axis="y")
    safe_replace_solid(wb, -5069, 74, 2396, "quartz_pillar", axis="y")

    # 3. Ceiling dead fluorescent lamps (deng_1 at Y=74 touching roof slab at Y=75) + overhead pipes
    for lx in (-5075, -5064, -5057, -5051):
        for lz in (2397, 2403):
            if wb.name((lx, 74, lz)) in AIR and wb.name((lx, 75, lz)) not in AIR:
                safe_prop(wb, "deng_1", (lx, 74, lz), "south", role="Потолочный светильник", group="Южное крыло", allow_floating=True)
    # Overhead conduit along Z=2400 at Y=74
    for x in range(-5079, -5047):
        if wb.name((x, 74, 2400)) in AIR:
            safe_set(wb, x, 74, 2400, "chain", axis="x", waterlogged="false")

    # 4. Furnish the ALREADY-OPEN West Archival Alcove (X -5079..-5070, Z 2394..2406) + subtle East Hall clutter
    south_props = [
        # West Archival Annex (currently empty!)
        ("sfz_wenjiangui", (-5079, 71, 2395), "east", "Архивный шкаф", "Архив южного крыла"),
        ("sfz_wenjiangui", (-5079, 71, 2397), "east", "Архивный шкаф", "Архив южного крыла"),
        ("sfz_wenjiangui", (-5079, 71, 2399), "east", "Архивный шкаф", "Архив южного крыла"),
        ("sfz_wenjiangui", (-5079, 71, 2401), "east", "Архивный шкаф", "Архив южного крыла"),
        ("sfz_huojia", (-5076, 71, 2394), "south", "Стеллаж с папками", "Архив южного крыла"),
        ("sfz_huojiaman", (-5073, 71, 2394), "south", "Заполненный стеллаж", "Архив южного крыла"),
        ("sfz_zhuozi_2", (-5074, 71, 2399), "west", "Стол разбора документации", "Архив южного крыла"),
        ("sfz_dengzi", (-5072, 71, 2399), "west", "Стул архивариуса", "Архив южного крыла"),
        ("sfz_cangkuxiangzi", (-5071, 71, 2396), "west", "Архивный контейнер", "Архив южного крыла"),
        ("sfz_zhixiangdui", (-5078, 71, 2405), "north", "Коробки с отчётами", "Архив южного крыла"),
        ("sfz_lajitong", (-5071, 71, 2403), "west", "Урна", "Архив южного крыла"),
        ("sfz_sanluodebaozhi", (-5075, 71, 2402), "north", "Разбросанные бумаги", "Архив южного крыла"),
        ("sfz_laji_3", (-5077, 71, 2403), "east", "Мусор на полу", "Архив южного крыла"),
        ("sfz_sanluodebaozhi", (-5073, 71, 2405), "east", "Бумаги у прохода", "Архив южного крыла"),

        # East Hall subtle floor clutter (all 25 existing props untouched!)
        ("sfz_sanluodebaozhi", (-5055, 71, 2396), "south", "Разбросанные отчёты", "Зал южного крыла"),
        ("sfz_laji_3", (-5066, 71, 2405), "north", "Мусор у перегородки", "Зал южного крыла"),
        ("sfz_zhixiang", (-5048, 71, 2394), "west", "Коробка в углу зала", "Зал южного крыла"),
        ("sfz_sanluodebaozhi", (-5051, 71, 2404), "west", "Бумаги в углу", "Зал южного крыла"),
    ]
    for pid, pos, facing, role, grp in south_props:
        safe_prop(wb, pid, pos, facing, role=role, group=grp)
    wb.features["south_wing_upgraded"] += 1


def dress_existing_central_admin(wb: StudioWorkbench):
    """Upgrade EXISTING Central Admin 1F (Y=74..76), 2F (Y=78..80), and Ground Arcade (Z=2384..2392).
    100% preserves command_blocks/redstone (Y=71..73), legacy chest (-5063,74,2377), and all 47 props!
    """
    # 1. Ground Arcade / Vestibule (X -5076..-5055, Z 2385..2392, Y 70..73)
    for x in range(-5076, -5054):
        for z in range(2385, 2392):
            if wb.name((x, 71, z)) in AIR:
                h = det_hash(x, 70, z, 511)
                safe_set(wb, x, 70, z, "chiseled_stone_bricks" if h < 0.65 else "clay")
    # Arcade pillars along Z=2385 & Z=2391
    for z in (2385, 2391):
        for x in range(-5074, -5055):
            if wb.name((x, 71, z)) not in AIR and not is_protected_cell(wb, (x, 71, z)):
                safe_replace_solid(wb, x, 71, z, "magenta_wool")
                safe_replace_solid(wb, x, 72, z, "gray_wool")
                safe_replace_solid(wb, x, 73, z, "gray_wool")
    safe_prop(wb, "sfz_lajitong", (-5073, 71, 2386), "east", role="Урна в арке", group="Вестибюль")
    safe_prop(wb, "sfz_laji_4", (-5060, 71, 2386), "south", role="Мусор в вестибюле", group="Вестибюль")

    # 2. Central Admin 1F Offices (Y=74..76, floor Y=73, ceil Y=77)
    # Upgrade interior walls & partitions without touching COMMAND_REDSTONE_BOX or LEGACY_CHEST_POS
    for x in range(-5074, -5053):
        for z in range(2369, 2383):
            # Upgrade interior green_wool/quartz_block walls to layered Soviet green/white plaster
            for y in (74, 75, 76):
                cur = wb.name((x, y, z))
                if cur in ("minecraft:green_wool", "minecraft:quartz_block", "minecraft:smooth_stone_slab"):
                    if x in (-5074, -5053) or z in (2369, 2382):
                        # Interior face of perimeter wall handled softly
                        if y == 74:
                            safe_replace_solid(wb, x, y, z, "lime_wool" if det_hash(x, y, z, 512) < 0.35 else "green_wool")
                        elif y == 75:
                            safe_replace_solid(wb, x, y, z, "white_concrete")
                    else:
                        # Internal partition walls (around stairwell/chest)
                        if y == 74:
                            safe_replace_solid(wb, x, y, z, "green_wool")
                        elif y == 75:
                            safe_replace_solid(wb, x, y, z, "white_concrete")
                        else:
                            safe_replace_solid(wb, x, y, z, "quartz_block")
    # Ceiling lamps (deng_1 at Y=76 touching Y=77 floor slab above)
    for lx, lz in [(-5069, 2373), (-5060, 2373), (-5056, 2378), (-5069, 2378)]:
        if wb.name((lx, 76, lz)) in AIR and wb.name((lx, 77, lz)) not in AIR:
            safe_prop(wb, "deng_1", (lx, 76, lz), "south", role="Светильник 1-го этажа", group="Администрация 1Э", allow_floating=True)
    # Subtle floor clutter on 1F (avoiding existing 21 props & chest!)
    for pid, pos, facing in [
        ("sfz_sanluodebaozhi", (-5068, 74, 2374), "east"),
        ("sfz_laji_3", (-5058, 74, 2372), "north"),
        ("sfz_sanluodebaozhi", (-5057, 74, 2380), "west"),
    ]:
        safe_prop(wb, pid, pos, facing, role="Бумаги и мусор офиса", group="Администрация 1Э")

    # 3. Central Admin 2F Offices (Y=78..80, floor Y=77, ceil Y=81)
    for x in range(-5074, -5053):
        for z in range(2369, 2383):
            # Floor Y=77 upgrade where solid slab and not stairs
            if -5073 <= x <= -5054 and 2370 <= z <= 2381:
                cur77 = wb.name((x, 77, z))
                if cur77 == "minecraft:smooth_stone_slab":
                    edge = (x in (-5073, -5054) or z in (2370, 2381))
                    h = det_hash(x, 77, z, 521)
                    safe_set(wb, x, 77, z, "clay" if edge else ("pink_glazed_terracotta" if h < 0.80 else "smooth_stone"))
            # Ceiling Y=81 coffered concrete panels + gray_wool beams
            if -5073 <= x <= -5054 and 2370 <= z <= 2381:
                if wb.name((x, 81, z)) == "minecraft:quartz_block":
                    is_beam = ((x + 5074) % 4 == 0)
                    safe_set(wb, x, 81, z, "gray_wool" if is_beam else "purple_glazed_terracotta")
            # Interior partitions Y=78..80: dusty Soviet blue dado + peeling whitewash
            if not (x in (-5075, -5053) or z in (2368, 2383)):
                for y in (78, 79, 80):
                    cur = wb.name((x, y, z))
                    if cur in ("minecraft:green_wool", "minecraft:quartz_block", "minecraft:smooth_stone_slab"):
                        safe_replace_solid(wb, x, y, z, "light_blue_wool" if y == 78 else ("white_concrete" if y == 79 else "quartz_block"))
    # Wall radio/electric accent on 2F partition + ceiling lamps & conduit
    safe_replace_solid(wb, -5067, 79, 2376, "orange_glazed_terracotta", facing="north")
    safe_replace_solid(wb, -5068, 79, 2376, "quartz_pillar", axis="y")
    for lx, lz in [(-5069, 2373), (-5060, 2373), (-5056, 2378), (-5069, 2378)]:
        if wb.name((lx, 80, lz)) in AIR and wb.name((lx, 81, lz)) not in AIR:
            safe_prop(wb, "deng_1", (lx, 80, lz), "south", role="Светильник 2-го этажа", group="Администрация 2Э", allow_floating=True)
    for x in range(-5071, -5054):
        if wb.name((x, 80, 2374)) in AIR:
            safe_set(wb, x, 80, 2374, "chain", axis="x", waterlogged="false")
    for pid, pos, facing in [
        ("sfz_sanluodebaozhi", (-5065, 78, 2373), "south"),
        ("sfz_laji_3", (-5058, 78, 2375), "west"),
        ("sfz_zhixiang", (-5056, 78, 2381), "north"),
    ]:
        safe_prop(wb, pid, pos, facing, role="Офисный беспорядок 2Э", group="Администрация 2Э")
    wb.features["central_admin_upgraded"] += 1


def dress_existing_central_west(wb: StudioWorkbench):
    """Upgrade EXISTING Central-West Office/Stair Building 1F (Y=73..75) & 2F (Y=77..79).
    100% preserves all 52 existing ZCraft props and stairs!
    """
    # 1F Floor (Y=72) & Interior Wall articulation (Y=73..75)
    for x in range(-5117, -5104):
        for z in range(2342, 2362):
            cur72 = wb.name((x, 72, z))
            if cur72 == "minecraft:smooth_stone_slab":
                edge = (x in (-5117, -5105) or z in (2342, 2361))
                h = det_hash(x, 72, z, 531)
                safe_set(wb, x, 72, z, "clay" if edge else ("purpur_block" if h < 0.78 else "purpur_pillar"))
            # 2F Floor (Y=76)
            cur76 = wb.name((x, 76, z))
            if cur76 == "minecraft:smooth_stone_slab":
                edge = (x in (-5117, -5105) or z in (2342, 2361))
                h = det_hash(x, 76, z, 532)
                safe_set(wb, x, 76, z, "clay" if edge else ("brown_glazed_terracotta" if h < 0.76 else "smooth_stone"))
            # 2F Ceiling (Y=80)
            if wb.name((x, 80, z)) == "minecraft:quartz_block":
                is_beam = ((z - 2342) % 4 == 0)
                safe_set(wb, x, 80, z, "gray_wool" if is_beam else "purple_glazed_terracotta")

    # Interior wall dado/upper refinement on 1F (Y=73..75) & 2F (Y=77..79) inner walls
    for x in range(-5117, -5104):
        for z in range(2342, 2362):
            for y in (73, 74, 75):
                cur = wb.name((x, y, z))
                if cur in ("minecraft:green_wool", "minecraft:quartz_block"):
                    if y == 73:
                        safe_replace_solid(wb, x, y, z, "lime_wool" if det_hash(x, y, z, 533) < 0.3 else "green_wool")
                    elif y == 74:
                        safe_replace_solid(wb, x, y, z, "white_concrete")
                    else:
                        safe_replace_solid(wb, x, y, z, "quartz_block")
            for y in (77, 78, 79):
                cur = wb.name((x, y, z))
                if cur in ("minecraft:quartz_block", "minecraft:smooth_stone_slab"):
                    if y == 77:
                        safe_replace_solid(wb, x, y, z, "yellow_terracotta")
                    elif y == 78:
                        safe_replace_solid(wb, x, y, z, "white_concrete")
                    else:
                        safe_replace_solid(wb, x, y, z, "quartz_block")

    # Dead ceiling lamps (deng_1) on 1F (Y=75) & 2F (Y=79) + overhead cable chains
    for lx, lz in [(-5113, 2345), (-5109, 2349), (-5113, 2358), (-5109, 2358)]:
        if wb.name((lx, 75, lz)) in AIR and wb.name((lx, 76, lz)) not in AIR:
            safe_prop(wb, "deng_1", (lx, 75, lz), "south", role="Светильник 1Э корпуса", group="Западно-центральный 1Э", allow_floating=True)
        if wb.name((lx, 79, lz)) in AIR and wb.name((lx, 80, lz)) not in AIR:
            safe_prop(wb, "deng_1", (lx, 79, lz), "south", role="Светильник 2Э корпуса", group="Западно-центральный 2Э", allow_floating=True)

    # Subtle floor clutter in empty corners (all 52 existing props untouched!)
    for pid, pos, facing in [
        ("sfz_lajitong", (-5116, 73, 2343), "east"),
        ("sfz_sanluodebaozhi", (-5111, 73, 2346), "north"),
        ("sfz_laji_3", (-5115, 73, 2359), "south"),
        ("sfz_lajitong", (-5106, 77, 2343), "west"),
        ("sfz_laji_4", (-5114, 77, 2352), "east"),
    ]:
        safe_prop(wb, pid, pos, facing, role="Мусор и бумаги", group="Западно-центральный")
    wb.features["central_west_upgraded"] += 1


def dress_skybridge_west_balcony_and_boiler_2f(wb: StudioWorkbench):
    """Upgrade Skybridge interior, West Building upper balcony (8 existing props preserved),
    and Boiler Wing 2F terrace & 3 oak_door utility stalls.
    """
    # 1. Skybridge deck (Y=74) & ceiling conduit (Y=77)
    for x in range(-5133, -5118):
        for z in range(2353, 2357):
            if wb.name((x, 74, z)) == "minecraft:smooth_stone_slab":
                h = det_hash(x, 74, z, 541)
                safe_set(wb, x, 74, z, "clay" if z in (2353, 2356) else ("chiseled_stone_bricks" if h < 0.7 else "smooth_stone"))
        if wb.name((x, 77, 2354)) in AIR:
            safe_set(wb, x, 77, 2354, "chain", axis="x", waterlogged="false")
    for lx in (-5130, -5124, -5120):
        if wb.name((lx, 77, 2355)) in AIR and wb.name((lx, 78, 2355)) not in AIR:
            safe_prop(wb, "deng_1", (lx, 77, 2355), "south", role="Светильник перехода", group="Галерея", allow_floating=True)
    safe_prop(wb, "sfz_laji_3", (-5127, 75, 2353), "south", role="Мусор на переходе", group="Галерея")
    safe_prop(wb, "sfz_dishangsanluodezhuantou", (-5122, 75, 2356), "north", role="Осколки штукатурки", group="Галерея")

    # 2. West Building Upper Balcony (X -5137..-5135, Z 2353..2371, Y 75..78) — preserves 8 existing props!
    for z in range(2353, 2372):
        # Inner concrete wall at X=-5138
        for y in (76, 77, 78):
            safe_replace_solid(wb, -5138, y, z, "magenta_wool" if y == 76 else ("gray_wool" if z % 4 == 0 else "quartz_block"))
        # Deck paving at Y=75
        for x in (-5137, -5136, -5135):
            if wb.name((x, 75, z)) == "minecraft:smooth_stone_slab":
                safe_set(wb, x, 75, z, "clay" if x == -5137 else "chiseled_stone_bricks")
    for lz in (2357, 2363, 2369):
        if wb.name((-5136, 78, lz)) in AIR and wb.name((-5136, 79, lz)) not in AIR:
            safe_prop(wb, "deng_1", (-5136, 78, lz), "east", role="Светильник балкона", group="Западный балкон", allow_floating=True)

    # 3. Boiler Wing 2F Terrace & 3 Utility Stalls (X -5095..-5088, Z 2346..2359, Y 76..78) — preserves 3 oak_doors!
    for z in range(2346, 2359):
        # Back wall of stalls X=-5090
        for y in (76, 77, 78):
            safe_replace_solid(wb, -5090, y, z, "magenta_wool" if y == 76 else ("cyan_terracotta" if z % 3 == 0 else "gray_wool"))
        # Partition dividers at X=-5091 (Z=2348, 2350, 2352, 2354, 2356 — oak_doors sit at Z=2349, 2353, 2355!)
        for y in (76, 77):
            if wb.name((-5091, y, z)) == "minecraft:oak_planks":
                safe_set(wb, -5091, y, z, "cyan_concrete")
    # Electrical cabinet & breaker pipe in open terrace corner + industrial drum
    safe_replace_solid(wb, -5090, 77, 2347, "light_gray_glazed_terracotta", facing="west")
    safe_replace_solid(wb, -5090, 77, 2351, "quartz_pillar", axis="y")
    safe_prop(wb, "sfz_youtong", (-5092, 76, 2346), "south", role="Техническая бочка на площадке", group="Площадка 2Э")
    safe_prop(wb, "sfz_laji_3", (-5093, 76, 2357), "north", role="Мусор на техплощадке", group="Площадка 2Э")
    wb.features["upper_galleries_upgraded"] += 1


def build_nii_perimeter_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS)
    wb.scan_existing_props(*BOUNDS)

    # 1. Soviet PO-2 Perimeter Fence & Upgraded East KPP / Vehicle Gate
    build_perimeter_and_kpp(wb)

    # 2. Grounds, Courtyard PAG-14 Aprons, Roads, Rail Platform, Pipe Racks & Outdoor Logistics
    upgrade_grounds_and_courtyard(wb)

    # 3. Articulated Soviet Institute Facades & Skybridge
    upgrade_all_facades(wb)

    # 4. Existing Open Interiors ONLY (no new rooms opened!)
    dress_existing_south_wing(wb)
    dress_existing_central_admin(wb)
    dress_existing_central_west(wb)
    dress_skybridge_west_balcony_and_boiler_2f(wb)

    wb.notes.append("PO-2 perimeter fence (brown_terracotta) + KPP + grounds + facades + existing open interiors only")
    wb.notes.append("Zero underground edits (Y >= 70), zero new rooms opened, all 133 existing props/chests/command_blocks preserved")
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true", help="Commit changes safely to saves/projecty-world")
    args = p.parse_args()
    commit_workbench(
        build_nii_perimeter_plan,
        apply=args.apply,
        backup_prefix="projecty-nii-perimeter-studio-",
        description="Studio overhaul of NII Agroprom PO-2 perimeter fence, KPP, grounds/courtyard, facades, and existing open rooms",
    )


if __name__ == "__main__":
    main()
