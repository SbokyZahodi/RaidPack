"""Shared coordinate blueprint, architectural primitives & non-cubic builders for Granit v4 (Pass 2).

Material discipline (verified against STALKER_X256_PACK contact sheets):
  - Clean matte dark steel / beams: `obsidian`, `nether_bricks`, `terracotta`, `magenta_wool`
  - BANNED noisy zebra/marble blocks: NEVER use `black_concrete` or `cobblestone` on structural walls/beams,
    NEVER use screaming `orange_concrete` on large grates (use `black_glazed_terracotta` / `lime_terracotta`!).
  - Crystal-clear panoramic observation glazing: `glass_pane` (confirmed genuinely transparent with Soviet
    2x1 mullions in STALKER_X256_PACK & GPU inspector; stained glass panes render opaque!). `purple_wool` is OPAQUE glass-block.
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

MAP_STUDIO = Path(__file__).resolve().parents[2] / "map-studio"
MAP_ADAPT = Path(__file__).resolve().parents[1]
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, det_hash  # noqa: E402
from dress_agroprom import AIR, state  # noqa: E402

# Overall 3D bounds strictly inside r.-12.3.mca (X -6144..-5633, Z 1536..2047)
# and >=10m beneath surface terrain (min surface Y=63).
BOUNDS = (-5924, -5814, -13, 53, 1756, 1868)

# Key anchors & interactive blocks
EXIT_BULKHEAD_ORIGIN = (-5867, 44, 1773)          # 7x5 bulkhead on L1 Airlock north wall
DUNGEON_ENTRY_ANCHOR = (-5864.5, 44.0, 1776.5)    # Safe arrival point inside L1 Airlock
SHORTCUT_DOOR_POS = (-5853, 44, 1838)             # One-way vault door on East wall of L1 Lift Landing
ARCHIVE_REPORT_SAFE_POS = (-5828, -2, 1839)       # Weathered Gold Safe in Chief Researcher's framed office wall

# 12 Cable-fed Psi-Emitter sockets (4 per level; exact mirror of GranitDungeonLayout.EMITTER_NESTS)
EMITTERS: list[tuple[str, int, int, int, int, str]] = [
    # Level I (Y_floor = 44 -> emitter on cable pedestal at Y = 45)
    ("l1_psy_kpp_s",      1, -5853, 45, 1802, "west"),
    ("l1_psy_barracks_w", 1, -5903, 45, 1796, "east"),
    ("l1_psy_armory_e",   1, -5825, 45, 1796, "west"),
    ("l1_psy_gallery_w",  1, -5869, 45, 1820, "east"),
    # Level II (Bio-Theater sunken floor Y=26 -> Y=27; Server Canyon floor Y=30 -> Y=31)
    ("l2_psy_biolab_nw",  2, -5903, 27, 1790, "south"),
    ("l2_psy_biolab_sw",  2, -5903, 27, 1822, "north"),
    ("l2_psy_server_ne",  2, -5820, 31, 1792, "west"),
    ("l2_psy_server_se",  2, -5820, 31, 1820, "west"),
    # Level III (Colossal Catastrophe Hall deck Y=-4 -> emitter at Y=-3)
    ("l3_psy_hall_nw",    3, -5894, -3, 1790, "south"),
    ("l3_psy_hall_ne",    3, -5856, -3, 1790, "south"),
    ("l3_psy_hall_sw",    3, -5894, -3, 1842, "north"),
    ("l3_psy_hall_se",    3, -5856, -3, 1842, "north"),
]


def safe_air(wb: StudioWorkbench, x: int, y: int, z: int) -> bool:
    return wb.name((x, y, z)) in AIR


def paint_damp_patch(
    wb: StudioWorkbench,
    cx: int,
    cz: int,
    y_floor: int,
    rx: int,
    rz: int,
    mat: str = "clay",
    *,
    salt: int = 1,
    threshold: float = 0.68,
) -> None:
    """Paint a coherent, contiguous damp/worn floor patch (zero isolated 1x1 checkerboard noise!)."""
    yf = y_floor - 1
    cells: set[tuple[int, int]] = set()
    for x in range(cx - rx, cx + rx + 1):
        for z in range(cz - rz, cz + rz + 1):
            dist = math.hypot((x - cx) / max(1.0, rx + 0.3), (z - cz) / max(1.0, rz + 0.3))
            if dist <= threshold + 0.25 * det_hash(x, yf, z, salt):
                cells.add((x, z))
    clean = {
        (x, z) for (x, z) in cells
        if sum(1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in cells) >= 1
    }
    for x, z in clean:
        cur = wb.name((x, yf, z))
        if cur not in AIR and cur not in ("minecraft:emerald_ore", "minecraft:black_glazed_terracotta", "minecraft:lime_terracotta"):
            wb.set_block(x, yf, z, mat)


def carve_framed_doorway(
    wb: StudioWorkbench,
    wall_axis: str,
    wall_coord: int,
    thickness: int,
    span_min: int,
    span_max: int,
    y_floor: int,
    height: int = 3,
    *,
    frame_mat: str = "obsidian",
    lintel_mat: str = "redstone_ore",
    threshold_mat: str = "chiseled_stone_bricks",
    hazard: bool = False,
    chamfer: bool = True,
) -> None:
    """Carve a clean full-thickness doorway framed in matte dark steel (zero zebra noise!)."""
    t_mat = "emerald_ore" if hazard else threshold_mat
    for d in range(thickness):
        wc = wall_coord + d
        if wall_axis == "x":
            for z in range(span_min, span_max + 1):
                wb.set_block(wc, y_floor - 1, z, t_mat)
                for y in range(y_floor, y_floor + height):
                    wb.set_block(wc, y, z, "air")
                wb.set_block(wc, y_floor + height, z, lintel_mat)
            for y in range(y_floor, y_floor + height + 1):
                wb.set_block(wc, y, span_min - 1, frame_mat)
                wb.set_block(wc, y, span_max + 1, frame_mat)
            if chamfer and (span_max - span_min + 1) >= 3 and height >= 3:
                yt = y_floor + height - 1
                wb.put_collapsible((wc, yt, span_min), frame_mat, "down", (0, 16, 16, 0))
                wb.put_collapsible((wc, yt, span_max), frame_mat, "down", (16, 0, 0, 16))
        else:
            for x in range(span_min, span_max + 1):
                wb.set_block(x, y_floor - 1, wc, t_mat)
                for y in range(y_floor, y_floor + height):
                    wb.set_block(x, y, wc, "air")
                wb.set_block(x, y_floor + height, wc, lintel_mat)
            for y in range(y_floor, y_floor + height + 1):
                wb.set_block(span_min - 1, y, wc, frame_mat)
                wb.set_block(span_max + 1, y, wc, frame_mat)
            if chamfer and (span_max - span_min + 1) >= 3 and height >= 3:
                yt = y_floor + height - 1
                wb.put_collapsible((span_min, yt, wc), frame_mat, "down", (16, 16, 0, 0))
                wb.put_collapsible((span_max, yt, wc), frame_mat, "down", (0, 0, 16, 16))


def carve_arched_tube(
    wb: StudioWorkbench,
    x0: int,
    x1: int,
    y_floor: int,
    y_ceil: int,
    z0: int,
    z1: int,
    *,
    axis: str = "z",
    plinth: str = "andesite",
    wall_mat: str = "gray_wool",
    vault_mat: str = "stone_bricks",
    rib_mat: str = "magenta_wool",
    floor_mat: str = "smooth_stone",
    rib_step: int = 4,
) -> None:
    """Carve a cohesive ribbed arched concrete metro-style tunnel (low-contrast concrete/steel, no barcode flicker!)."""
    wb.fill(x0 + 1, x1 - 1, y_floor, y_ceil - 1, z0 + 1, z1 - 1, "air")
    wb.fill(x0, x1, y_floor - 1, y_floor - 1, z0, z1, floor_mat)
    wb.fill(x0, x1, y_ceil, y_ceil, z0, z1, vault_mat)

    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_x = x in (x0, x1)
            on_z = z in (z0, z1)
            if not (on_x or on_z):
                continue
            for y in range(y_floor, y_ceil):
                wb.set_block(x, y, z, plinth if y == y_floor else wall_mat)

    if axis == "z":
        for z in range(z0 + 1, z1):
            is_rib = (z - z0) % rib_step == 0
            cmat = rib_mat if is_rib else vault_mat
            wb.set_block(x0 + 1, y_ceil, z, cmat)
            wb.set_block(x0 + 2, y_ceil, z, cmat)
            wb.set_block(x1 - 1, y_ceil, z, cmat)
            wb.set_block(x1 - 2, y_ceil, z, cmat)
            wb.put_collapsible((x0 + 1, y_ceil - 1, z), cmat, "down", (16, 16, 8, 8))
            wb.put_collapsible((x0 + 2, y_ceil - 1, z), cmat, "down", (8, 8, 1, 1))
            wb.put_collapsible((x1 - 1, y_ceil - 1, z), cmat, "down", (8, 8, 16, 16))
            wb.put_collapsible((x1 - 2, y_ceil - 1, z), cmat, "down", (1, 1, 8, 8))
            if y_ceil - y_floor >= 5:
                wb.put_collapsible((x0 + 1, y_ceil - 2, z), cmat, "down", (16, 16, 0, 0))
                wb.put_collapsible((x1 - 1, y_ceil - 2, z), cmat, "down", (0, 0, 16, 16))
            if is_rib:
                for rx in range(x0 + 3, x1 - 2):
                    wb.set_block(rx, y_ceil, z, rib_mat)
                    wb.put_collapsible((rx, y_ceil - 1, z), rib_mat, "down", (6, 6, 6, 6))
                for y in range(y_floor, y_ceil - 1):
                    wb.set_block(x0, y, z, rib_mat)
                    wb.set_block(x1, y, z, rib_mat)
    else:
        for x in range(x0 + 1, x1):
            is_rib = (x - x0) % rib_step == 0
            cmat = rib_mat if is_rib else vault_mat
            wb.set_block(x, y_ceil, z0 + 1, cmat)
            wb.set_block(x, y_ceil, z0 + 2, cmat)
            wb.set_block(x, y_ceil, z1 - 1, cmat)
            wb.set_block(x, y_ceil, z1 - 2, cmat)
            wb.put_collapsible((x, y_ceil - 1, z0 + 1), cmat, "down", (8, 16, 16, 8))
            wb.put_collapsible((x, y_ceil - 1, z0 + 2), cmat, "down", (1, 8, 8, 1))
            wb.put_collapsible((x, y_ceil - 1, z1 - 1), cmat, "down", (16, 8, 8, 16))
            wb.put_collapsible((x, y_ceil - 1, z1 - 2), cmat, "down", (8, 1, 1, 8))
            if y_ceil - y_floor >= 5:
                wb.put_collapsible((x, y_ceil - 2, z0 + 1), cmat, "down", (0, 16, 16, 0))
                wb.put_collapsible((x, y_ceil - 2, z1 - 1), cmat, "down", (16, 0, 0, 16))
            if is_rib:
                for rz in range(z0 + 3, z1 - 2):
                    wb.set_block(x, y_ceil, rz, rib_mat)
                    wb.put_collapsible((x, y_ceil - 1, rz), rib_mat, "down", (6, 6, 6, 6))
                for y in range(y_floor, y_ceil - 1):
                    wb.set_block(x, y, z0, rib_mat)
                    wb.set_block(x, y, z1, rib_mat)


def place_cable_fed_emitter(
    wb: StudioWorkbench,
    ex: int,
    ey: int,
    ez: int,
    facing: str,
    y_ceil: int,
) -> None:
    """Mount a shootable raidpack:psy_emitter in a cable-fed matte-steel structural niche."""
    yf = ey - 1
    wb.set_block(ex, yf - 1, ez, "emerald_ore")
    wb.set_block(ex, yf, ez, "obsidian")
    wb.put((ex, ey, ez), state("raidpack:psy_emitter", facing=facing, active="true"), force=True)

    mount_map = {"east": "wall_west", "west": "wall_east", "south": "wall_north", "north": "wall_south"}
    back_vec = {"east": (-1, 0), "west": (1, 0), "south": (0, -1), "north": (0, 1)}
    bx, bz = back_vec[facing]
    wall_x, wall_z = ex + bx, ez + bz
    for y in range(yf, y_ceil + 1):
        if wb.name((wall_x, y, wall_z)) in AIR:
            wb.set_block(wall_x, y, wall_z, "magenta_wool" if y > yf else "obsidian")
    top_y = y_ceil - 1
    if top_y - (ey + 1) + 1 >= 3:
        wb.route_bunker_cable((ex, ey + 1, ez), (ex, top_y, ez), mount=mount_map[facing], require_min_len=3)
    else:
        for y in range(ey + 1, y_ceil):
            if wb.name((ex, y, ez)) in AIR:
                wb.set_block(ex, y, ez, "terracotta")


def build_enclosed_flight(
    wb: StudioWorkbench,
    start_x: int,
    start_y: int,
    start_z: int,
    direction: str,
    steps: int,
    width: int,
    *,
    going_down: bool = True,
    headroom: int = 5,
    stair_mat: str = "stone_brick_stairs",
    wall_lower: str = "magenta_wool",
    wall_mid: str = "stone_bricks",
    ceil_mat: str = "magenta_wool",
    octagonal_cove: bool = False,
    add_cables: bool = False,
    smooth_soffit: bool = False,
    open_ceiling: bool = False,
    lamp_every: int = 4,
    rail_left: bool = False,
    rail_right: bool = False,
) -> None:
    """Build a crisp industrial staircase flight with guaranteed >=4m headroom, optional cables & smooth soffit."""
    vec = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[direction]
    perp = (0, 1) if direction in ("east", "west") else (1, 0)
    opp = {"north": "south", "south": "north", "east": "west", "west": "east"}[direction]
    stair_facing = opp if going_down else direction
    vx, vz = vec
    px, pz = perp

    entry_y = start_y + 1 if going_down else start_y
    exit_y = (start_y - steps + 1) if going_down else (start_y + steps)
    for w in range(width):
        ex0, ez0 = start_x - vx + px * w, start_z - vz + pz * w
        wb.set_block(ex0, entry_y - 1, ez0, "chiseled_stone_bricks")
        for hy in range(entry_y, entry_y + headroom):
            wb.set_block(ex0, hy, ez0, "air")
        ex1, ez1 = start_x + vx * steps + px * w, start_z + vz * steps + pz * w
        wb.set_block(ex1, exit_y - 1, ez1, "chiseled_stone_bricks")
        for hy in range(exit_y, exit_y + headroom):
            wb.set_block(ex1, hy, ez1, "air")

    for i in range(steps):
        ty = start_y - i if going_down else start_y + i
        for w in range(width):
            tx, tz = start_x + vx * i + px * w, start_z + vz * i + pz * w
            if smooth_soffit:
                # Clean dark structural stringer directly under open stairs
                wb.set_block(tx, ty - 1, tz, "obsidian")
                wb.set_block(tx, ty - 2, tz, "magenta_wool")
            else:
                wb.set_block(tx, ty - 2, tz, "stone")
                wb.set_block(tx, ty - 1, tz, "smooth_stone")
            wb.set_block(tx, ty, tz, stair_mat,
                         facing=stair_facing, half="bottom", shape="straight", waterlogged="false")
            for hy in range(ty + 1, ty + headroom + 1):
                wb.set_block(tx, hy, tz, "air")
            if not open_ceiling:
                wb.set_block(tx, ty + headroom + 1, tz, ceil_mat)

        # Side walls or sleek connected iron_bars guardrails (NO chunky obsidian cubes sticking into handrail!)
        rail_props = (
            {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}
            if direction in ("east", "west")
            else {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}
        )
        for side_w, use_rail in ((-1, rail_left), (width, rail_right)):
            sx, sz = start_x + vx * i + px * side_w, start_z + vz * i + pz * side_w
            if use_rail:
                wb.set_block(sx, ty - 1, sz, "obsidian")
                wb.set_block(sx, ty, sz, "iron_bars", **rail_props)
                wb.set_block(sx, ty + 1, sz, "iron_bars", **rail_props)
            else:
                for wy in range(ty - 1, ty + headroom + (0 if open_ceiling else 2)):
                    if wb.name((sx, wy, sz)) == "minecraft:stone":
                        if wy <= ty:
                            mat = wall_lower
                        elif wy == ty + 1:
                            mat = "redstone_ore" if octagonal_cove else wall_mid
                        else:
                            mat = wall_mid
                        wb.set_block(sx, wy, sz, mat)

        # Optional octagonal beveled top corners (strictly interior steps 1..steps-2 so 0 FLOATING_HAUNCH_EDGE!)
        if octagonal_cove and width >= 3 and 1 <= i <= steps - 2:
            cmat = "obsidian" if i % 4 == 0 else ceil_mat
            cx_l, cz_l = start_x + vx * i, start_z + vz * i
            cx_r, cz_r = start_x + vx * i + px * (width - 1), start_z + vz * i + pz * (width - 1)
            if direction in ("east", "west"):
                wb.put_collapsible((cx_l, ty + headroom, cz_l), cmat, "down", (0, 14, 14, 0))
                wb.put_collapsible((cx_r, ty + headroom, cz_r), cmat, "down", (14, 0, 0, 14))
            else:
                wb.put_collapsible((cx_l, ty + headroom, cz_l), cmat, "down", (14, 14, 0, 0))
                wb.put_collapsible((cx_r, ty + headroom, cz_r), cmat, "down", (0, 0, 14, 14))

        # Clean flush industrial conduit band along enclosed Cable-Drift walls (NO jagged carved wall holes!)
        if add_cables and 1 <= i <= steps - 2:
            if direction in ("east", "west"):
                wb.set_block(start_x + vx * i, ty + 1, start_z - 1, "obsidian" if i % 4 == 0 else "magenta_wool")
                wb.set_block(start_x + vx * i, ty + 1, start_z + width, "obsidian" if i % 4 == 0 else "magenta_wool")
                wb.set_block(start_x + vx * i, ty + 2, start_z - 1, "obsidian" if i % 4 == 0 else "terracotta")
                wb.set_block(start_x + vx * i, ty + 2, start_z + width, "obsidian" if i % 4 == 0 else "terracotta")
                wb.set_block(start_x + vx * i, ty + 3, start_z - 1, "obsidian" if i % 4 == 0 else "stone_bricks")
                wb.set_block(start_x + vx * i, ty + 3, start_z + width, "obsidian" if i % 4 == 0 else "stone_bricks")
            else:
                wb.set_block(start_x - 1, ty + 2, start_z + vz * i, "terracotta")
                wb.set_block(start_x + width, ty + 2, start_z + vz * i, "terracotta")

        if not open_ceiling and lamp_every > 0 and (i % lamp_every == 1 or i == steps - 1):
            lx = start_x + vx * i + px * (width // 2)
            lz = start_z + vz * i + pz * (width // 2)
            ly = ty + headroom
            if wb.name((lx, ly, lz)) in AIR:
                wb.set_block(lx, ly + 1, lz, ceil_mat)
                wb.put((lx, ly, lz), state("zcraft_decorations:deng_1", facing=direction))

    # Cascading continuous 4-block armored raidpack:bunker_cable trays along BOTH Cable-Drift walls!
    # With headroom>=6, y_band = y_start + 2 sits strictly in open air (below cove ty+6 and above stairs ty) for all 4 steps!
    if add_cables and direction in ("east", "west") and headroom >= 6 and steps >= 10:
        for seg_start in range(1, steps - 4, 4):
            y_band = (start_y - seg_start + 2) if going_down else (start_y + seg_start + 2)
            x_a = start_x + vx * seg_start
            x_b = start_x + vx * (seg_start + 3)
            for xx in range(min(x_a, x_b), max(x_a, x_b) + 1):
                wb.set_block(xx, y_band, start_z - 1, "magenta_wool")
                wb.set_block(xx, y_band, start_z + width, "magenta_wool")
            wb.route_bunker_cable((x_a, y_band, start_z), (x_b, y_band, start_z), mount="wall_north", require_min_len=3)
            wb.route_bunker_cable((x_a, y_band, start_z + width - 1), (x_b, y_band, start_z + width - 1), mount="wall_south", require_min_len=3)
