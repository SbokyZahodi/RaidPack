"""Svalka structures: the actual content of the rebuild.

Every function receives a ``SvalkaPlan`` and writes into the plan only.  The
structures follow the location story: a scrapyard at the edge of a forest with
a repair hangar, a flea market on the road, two old fuel tanks, a graveyard
of vehicles and a junction on the southern road.
"""

from __future__ import annotations

from collections import Counter

from nbtlib import get

from svalka_build import (
    AIR, BARS, BRICKS, BRICK_SLAB, CHAR, CLOTH, CLOTH_DARK, CONCRETE,
    CONCRETE_DARK, CONCRETE_MID, CONCRETE_SLAB, HATCH, LAMP, PANE, RUST,
    RUST_DARK, STEEL, WOOD, WOOD_LOG, framed_entity, framed_state, state,
)

# Lootable ZCraft crates.  The raid loot system refills these on every raid
# start, so they are the project wide way to make a spot lootable.
CRATE = {
    "generic": "sfz_csmuxiang",
    "small": "sfz_mutouxiangzi",
    "safe": "sfz_baoxiangui",
    "medical": "sfz_baoxianxiang",
    "tool": "sfz_gongjuxiang",
    "ammo": "sfz_wuqibaoxianxiang",
    "food": "sfz_cangkuxiangzi",
    "documents": "sfz_xlx_1",
    "backpack": "sfz_dengshanbao",
    "suitcase": "sfz_heisebeibao",
}


def put_floor(plan, x0, z0, x1, z1, y, block, border=None, border_block=None):
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            plan.put((x, y, z), state(border_block if (edge and border_block) else block))


def wall_ring(plan, x0, z0, x1, z1, y, height, block, accents=None, gap=None):
    """Hollow rectangular wall with an optional doorway gap."""
    accents = accents or {}
    gap = gap or []
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            for h in range(height):
                if (x, z) in gap and h < 3:
                    plan.put((x, y + h, z), state("air"))
                    continue
                plan.put((x, y + h, z), state(accents.get(h, block)))


def girder(plan, x, z, y0, y1, block=WOOD_LOG, axis="y"):
    for y in range(y0, y1 + 1):
        plan.put((x, y, z), state(block, axis=axis))


def scatter_rubble(plan, x0, z0, x1, z1, y, seed, blocks, count):
    """Low debris piles that follow the ground."""
    state_counter = Counter()
    for index in range(count):
        px = x0 + (index * 7 + seed * 3) % max(1, x1 - x0 + 1)
        pz = z0 + (index * 11 + seed * 5) % max(1, z1 - z0 + 1)
        if not plan.view.allowed(px, pz):
            continue
        top = plan.ground_of(px, pz)
        block = blocks[index % len(blocks)]
        plan.put((px, top + 1, pz), state(block))
        state_counter[block] += 1
    return state_counter


# --------------------------------------------------------------- vehicles
VEHICLE_SLOTS = [
    (-3801, 2394), (-3801, 2416), (-3801, 2438), (-3801, 2460),
    (-3801, 2482), (-3773, 2372), (-3773, 2394), (-3773, 2416),
    (-3773, 2438), (-3773, 2460), (-3773, 2482), (-3747, 2380),
    (-3747, 2402), (-3747, 2424), (-3747, 2446), (-3747, 2468),
    (-3747, 2490), (-3790, 2366), (-3790, 2388), (-3790, 2410),
    (-3790, 2432), (-3790, 2454), (-3790, 2476), (-3762, 2358),
    (-3762, 2380), (-3762, 2402), (-3762, 2424), (-3762, 2446),
    (-3762, 2468), (-3762, 2490),
]


def build_vehicle_graveyard(plan, centre, count=4, wrecks=2):
    """Кладбище техники: armoured carriers and burnt wrecks.

    The old build was a scatter of flat coloured patches ringed with framed
    corner slopes, which read as broken dashed outlines from every angle.  The
    area is cleared and real carriers are built instead; framed slopes are
    only used for the glacis and the rear step, where a ramp is the correct
    shape.
    """
    built = []
    used = []
    rejected = []
    for sx, sz in VEHICLE_SLOTS:
        if len(built) >= count + wrecks:
            break
        if any(abs(sx - px) < 13 and abs(sz - pz) < 9 for px, pz in used):
            continue
        try:
            plan.clear_rect(sx - 1, sz - 4, sx + 11, sz + 4)
            levels = [plan.ground_of(sx + u, sz) for u in range(11)]
            if max(levels) - min(levels) > 1:
                raise ValueError("uneven ground")
        except ValueError as error:
            rejected.append({"slot": [sx, sz], "reason": str(error)[:80]})
            continue
        wrecked = len(built) >= count
        info = plan.btr(sx, sz, "east", wrecked=wrecked)
        used.append((sx, sz))
        built.append(info)
    if len(built) < count:
        raise ValueError(f"Only {len(built)} vehicle slots could be built: {rejected}")
    return built


# ------------------------------------------------------------------ tanks
def build_tanks(plan, centres, radius=10):
    """Старые цистерны: solid tanks with a parapet, ladder and pipework.

    The dashed framed-block rim of the old build is replaced by the brick it
    was camouflaged as, so the cylinder reads as one solid volume.
    """
    report = []
    for index, (cx, cz) in enumerate(centres):
        top = None
        for x in range(cx - radius, cx + radius + 1):
            for z in range(cz - radius, cz + radius + 1):
                if (x - cx) ** 2 + (z - cz) ** 2 > radius * radius:
                    continue
                for y in range(60, 110):
                    name = get(plan.view.block((x, y, z)), "Name")
                    if name in AIR:
                        continue
                    if name.startswith("framedblocks:"):
                        entity = plan.view.entities.get((x, y, z), {})
                        camo = get(get(entity.get("camo", (10, {}))[1], "state", (10, {}))[1], "Name", "")
                        plan.put((x, y, z), state(camo or BRICKS))
                    top = y
            # parapet ring on the rim
        rim = []
        for x in range(cx - radius, cx + radius + 1):
            for z in range(cz - radius, cz + radius + 1):
                if (x - cx) ** 2 + (z - cz) ** 2 > radius * radius:
                    continue
                if (x - cx) ** 2 + (z - cz) ** 2 > (radius - 1) ** 2:
                    rim.append((x, z))
        if top is None:
            raise ValueError(f"Empty tank at {(cx, cz)}")
        for x, z in rim:
            plan.put((x, top + 1, z), state(BRICK_SLAB, type="top", waterlogged="false"))
        # hatch and vent on the crown
        plan.put((cx, top + 1, cz), state(HATCH, facing="north", half="top",
                                          open="false", powered="false", waterlogged="false"))
        plan.put((cx + 2, top + 1, cz - 1), state(STEEL))
        plan.put((cx + 2, top + 2, cz - 1), state(BARS))
        # rust streaks down the wall
        for angle in range(0, 360, 45):
            import math
            rx = cx + int(round(math.cos(math.radians(angle)) * radius))
            rz = cz + int(round(math.sin(math.radians(angle)) * radius))
            for h in range(2):
                plan.put((rx, top - h, rz), state(RUST if h else RUST_DARK))
        # ladder up the south face
        lx, lz = cx, cz + radius
        for y in range(top - 8, top + 1):
            plan.put((lx, y, lz), state("minecraft:ladder", facing="north"))
        report.append({"centre": [cx, cz], "top": top})
    # pipework between the tanks and a valve station
    if len(centres) >= 2:
        (x0, z0), (x1, z1) = centres[0], centres[1]
        for x in range(x0 + 10, x1 - 9):
            plan.put((x, 76, z0), state(STEEL))
        plan.put((x0 + 10, 75, z0), state(STEEL))
        plan.put((x0 + 10, 77, z0), state(BARS))
    return report


# ----------------------------------------------------------------- hangar
def build_hangar(plan, centre, width=27, depth=19, height=9):
    """Ангар и ремонтная площадка: a hangar with an open front and a yard.

    The old build was a flat slab with a broken fence line.  The hangar gets
    real walls, a roof on spruce beams, a doorway that reads from the road
    and a repair bay with a service pit.
    """
    site = plan.site_at(-4285, 2272, width, depth, tolerance=1,
                         candidates=[(-4285, 2272), (-4285, 2269), (-4281, 2272),
                                     (-4285, 2275), (-4277, 2272), (-4289, 2269)])
    x0, z0, y = site["x"], site["z"], site["y"]
    x1, z1 = x0 + width - 1, z0 + depth - 1
    # yard apron in front of the hangar
    apron_z = z1 + 1
    for x in range(x0 - 4, x1 + 5):
        for z in range(apron_z, apron_z + 6):
            plan.put((x, y, z), state(CONCRETE_SLAB, type="top", waterlogged="false"))
    for x in range(x0 - 4, x1 + 5):
        for z in range(apron_z, apron_z + 6):
            if (x + z) % 11 == 0:
                plan.put((x, y, z), state(RUST))
    # floor
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            plan.put((x, y, z), state(CONCRETE_SLAB, type="top", waterlogged="false"))
    # walls
    door = width // 2
    gap = {(x0 + door + i, z1) for i in range(5)}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not (x in (x0, x1) or z in (z0, z1)):
                continue
            for h in range(height):
                block = CONCRETE if h > 1 else CONCRETE_MID
                if (x, z) in gap and h < 7:
                    plan.put((x, y + h, z), state("air"))
                    continue
                if h == 0:
                    block = BRICKS
                elif h == height - 1:
                    block = CONCRETE_MID
                elif (x * 5 + z * 3 + h) % 17 == 0:
                    block = RUST
                plan.put((x, y + h, z), state(block))
    # buttresses
    for bx, bz in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        for h in range(height + 2):
            plan.put((bx, y + h, bz), state("minecraft:mossy_cobblestone"))
    # roof deck on spruce beams
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            plan.put((x, y + height, z), state("minecraft:spruce_slab", type="top",
                                               waterlogged="false"))
    for x in range(x0 + 1, x1, 6):
        for z in range(z0, z1 + 1):
            plan.put((x, y + height - 1, z), state(WOOD_LOG, axis="z"))
    for z in range(z0 + 1, z1, 5):
        for x in range(x0, x1 + 1):
            plan.put((x, y + height - 1, z), state(WOOD_LOG, axis="x"))
    # ridge and roof sign
    for x in range(x0, x1 + 1):
        plan.put((x, y + height + 1, (z0 + z1) // 2), state(WOOD_LOG, axis="x"))
    # service pit in the repair bay
    pit_x = x0 + 3
    for x in range(pit_x, pit_x + 4):
        for z in range(z0 + 3, z0 + 9):
            for h in range(-2, 0):
                plan.put((x, y + h, z), state("minecraft:polished_andesite"))
            plan.put((x, y, z), state("minecraft:polished_andesite"))
    # workbench, tool racks and parts around the bay
    for x in range(x0 + 9, x0 + 13):
        plan.put((x, y, z0 + 1), state(WOOD))
    for x in range(x0 + 9, x0 + 13):
        plan.put((x, y + 1, z0 + 1), state("minecraft:spruce_slab", type="bottom",
                                           waterlogged="false"))
    for z in range(z0 + 3, z0 + 10):
        plan.put((x0 + 1, y + 1, z), state(BARS))
        plan.put((x0 + 1, y + 2, z), state(BARS))
    # lighting masts on the apron
    for mx in (x0 - 3, x1 + 3):
        for h in range(1, 7):
            plan.put((mx, y + h, apron_z + 3), state("minecraft:fence", **{"east": "false",
                                                                          "north": "false",
                                                                          "south": "false",
                                                                          "west": "false"}))
        plan.put((mx, y + 7, apron_z + 3), state(LAMP))
    info = {"x": x0, "z": z0, "y": y, "width": width, "depth": depth,
            "height": height, "door": [x0 + door, z1]}
    plan.built.append({"kind": "hangar", **info})
    return info


# ----------------------------------------------------------------- market
def build_market(plan, centre, stalls=5):
    """Северная барахолка: a row of trading stands with awnings and goods."""
    site = plan.site_at(-4450, 1954, 34, 24, tolerance=1,
                         candidates=[(-4450, 1954), (-4450, 1960), (-4450, 1966),
                                     (-4450, 1972), (-4454, 1954), (-4450, 1948)])
    x0, z0, y = site["x"], site["z"], site["y"]
    # a compacted trading ground
    for x in range(x0, x0 + 46):
        for z in range(z0, z0 + 22):
            plan.put((x, y, z), state(CONCRETE_SLAB if (x + z) % 3 else "minecraft:coarse_dirt",
                                      **({"type": "top", "waterlogged": "false"}
                                         if (x + z) % 3 else {})))
    placed = []
    for index in range(stalls):
        sx = x0 + 2 + index * 9
        sz = z0 + 4 + (index % 2) * 9
        for x in range(sx, sx + 6):
            plan.put((x, y, sz), state(WOOD))
            plan.put((x, y + 1, sz), state("minecraft:spruce_slab", type="bottom",
                                           waterlogged="false"))
        for x in (sx, sx + 5):
            for h in range(1, 4):
                plan.put((x, y + h, sz - 2), state(WOOD_LOG, axis="y"))
            plan.put((x, y + 3, sz - 2), state(WOOD_LOG, axis="x"))
        for x in range(sx, sx + 6):
            plan.put((x, y + 3, sz - 2), state(CLOTH))
        for x in range(sx, sx + 6):
            plan.put((x, y, sz + 2), state(WOOD))
        placed.append((sx, sz))
    # fire pit in the middle of the trading ground
    fx, fz = x0 + 23, z0 + 11
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            plan.put((fx + dx, y, fz + dz), state("minecraft:mossy_cobblestone"))
    plan.put((fx, y + 1, fz), state("minecraft:fire", age="0", east="false",
                                    north="false", south="false", up="false", west="false"))
    info = {"x": x0, "z": z0, "y": y, "stalls": stalls, "stands": placed}
    plan.built.append({"kind": "market", **info})
    return info


# ------------------------------------------------------------------ scrap
def build_scrap_yard(plan, centre):
    """Груды металлолома: structured heaps, a gantry and stacked wrecks."""
    site = plan.site_at(-4300, 2544, 22, 12, tolerance=2,
                         candidates=[(-4300, 2544), (-4300, 2546), (-4296, 2544),
                                     (-4300, 2542), (-4304, 2546), (-4292, 2544)])
    x0, z0, y = site["x"], site["z"], site["y"]
    # broken concrete pad
    for x in range(x0, x0 + 30):
        for z in range(z0, z0 + 20):
            block = "minecraft:mossy_cobblestone" if (x * 3 + z * 5) % 7 else "minecraft:cobblestone"
            plan.put((x, y, z), state(block))
    # scrap heaps: stacked metal, brick and pallets
    heaps = [(x0 + 4, z0 + 4, 4), (x0 + 12, z0 + 9, 5), (x0 + 22, z0 + 5, 4),
             (x0 + 7, z0 + 15, 3), (x0 + 25, z0 + 15, 4)]
    for hx, hz, height in heaps:
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if dx * dx + dz * dz > 5:
                    continue
                for h in range(height - (abs(dx) + abs(dz)) // 2):
                    block = [STEEL, BRICKS, CONCRETE_MID, WOOD][(dx + dz + h) % 4]
                    plan.put((hx + dx, y + 1 + h, hz + dz), state(block))
    # gantry crane over the yard
    for gx in (x0 + 2, x0 + 27):
        for h in range(1, 10):
            plan.put((gx, y + h, z0 + 10), state(WOOD_LOG, axis="y"))
    for h in range(9, 11):
        for gx in range(x0 + 2, x0 + 28):
            plan.put((gx, y + h, z0 + 10), state(WOOD_LOG, axis="x"))
    plan.put((x0 + 15, y + 8, z0 + 10), state(BARS))
    # stacked car bodies
    for bx, bz in ((x0 + 20, z0 + 2), (x0 + 4, z0 + 10)):
        for dx in range(5):
            for dz in range(3):
                plan.put((bx + dx, y + 1, bz + dz), state(CONCRETE_MID))
        for dx in range(3):
            plan.put((bx + 1 + dx, y + 2, bz + 1), state(RUST))
    info = {"x": x0, "z": z0, "y": y, "heaps": len(heaps)}
    plan.built.append({"kind": "scrap", **info})
    return info


# ---------------------------------------------------------------- junction
def build_junction(plan, centre):
    """Южная развилка: a road fork with a sign post and a burnt-out car."""
    site = plan.site_at(-4072, 2627, 12, 8, tolerance=2,
                         candidates=[(-4072, 2627), (-4069, 2627), (-4072, 2624),
                                     (-4069, 2630), (-4075, 2627), (-4072, 2630)])
    x0, z0, y = site["x"], site["z"], site["y"]
    width, depth = site["width"], site["depth"]
    for x in range(x0, x0 + width):
        for z in range(z0, z0 + depth):
            plan.put((x, y, z), state(CONCRETE_SLAB, type="top", waterlogged="false"))
    for x in range(x0 + 1, x0 + width - 1, 3):
        plan.put((x, y, z0 + depth // 2), state("minecraft:polished_andesite"))
    # sign post
    for h in range(1, 5):
        plan.put((x0 + 1, y + h, z0 + 1), state(WOOD_LOG, axis="y"))
    plan.put((x0 + 1, y + 4, z0 + 1), state(WOOD_LOG, axis="x"))
    # burnt-out car shell
    for dx in range(4):
        for dz in range(3):
            plan.put((x0 + 5 + dx, y + 1, z0 + 4 + dz), state(CHAR))
    for dx in range(1, 3):
        plan.put((x0 + 5 + dx, y + 2, z0 + 5), state(CHAR))
    for dx in (0, 3):
        plan.put((x0 + 5 + dx, y, z0 + 3), state(CONCRETE_DARK))
        plan.put((x0 + 5 + dx, y, z0 + 7), state(CONCRETE_DARK))
    info = {"x": x0, "z": z0, "y": y, "width": width, "depth": depth}
    plan.built.append({"kind": "junction", **info})
    return info
