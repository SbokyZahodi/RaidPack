"""Studio-grade visual & environmental storytelling overhaul of all 6 Agroprom anomaly zones.

Preserves each zone's recognizable silhouette, anomaly spawn bounds, existing
`minecraft:light` anomaly markers, living trees, roads, and nearby exfils.
Strictly follows STALKER_X256_PACK material truth, spruce_wood deadwood policy,
and hard bans (no vanilla lights, no minecraft:barrel, no vanilla signs, no coal_block):

1. anomaly_zone_electra_hill (X -5080..-4957, Z 2176..2282):
   - Currently bare double stone ridge + central valley for 96 Electras.
   - Adds 2 collapsed/tilted steel powerline pylons on the west & east ridges
     with drooping cables, a blasted Soviet field transformer substation (KTP)
     on the south saddle, 3 branching scorched discharge arcs across the valley
     floor (obsidian/clay/netherrack — no magma), 5 charred spruce_wood snags,
     and ZCraft electrical/expedition debris.
2. blackhole_hollow (X -5052..-4964, Z 2680..2735):
   - Rebuilds the rolled-back 24 spatial sinkholes (3-8 blocks deep) using
     authentic STALKER_X256 materials (obsidian, black_concrete, clay, netherrack,
     cobblestone — zero vanilla blackstone!), exposed sheared underground pipes
     & PO-2 concrete slabs inside 4 deep eye pits, 7 leaning spruce_wood snags,
     north quarantine barriers & an abandoned researcher camp with ZCraft props.
3. anomaly_zone_carousel (X -4950..-4808, Z 2511..2610):
   - Fixes the broken Z=2560 rollback seam by retexturing ALL remaining south-half
     blackstone/deepslate into ripped Soviet concrete/steel (black_concrete,
     redstone_ore, brown_terracotta, gray_terracotta, cobblestone, nether_bricks),
     removes all 6 misplaced bone_blocks (corrugated metal in STALKER_X256) at the
     camp, upgrades the wooden watchtower (-4924, 2598) into a twisted steel
     observation rig, and adds ZCraft camp & vortex-swept perimeter storytelling.
4. anomaly_zone_kissel (X -5355..-5259, Z 2391..2448):
   - Replaces all 154 misplaced green_terracotta (corrugated military sheet!) on
     pool floors with natural moss_block/mud/clay, upgrades the concrete outfall
     (-5297, 70, 2404) with rusted steel/bars/gauges/catwalk, adds a collapsed
     sampling footbridge & ZCraft bio-hazard drums/quarantine checkpoint at road edge.
5. western_marsh_kissel (X -5590..-5499, Z 2364..2671):
   - Breaks the 300m visual monotony with 3 widely spaced micro-dioramas keeping
     70-90m of wild marsh between them:
       * Node A (North ~ -5545, 2404): Flooded reclamation pump shed on stilts
       * Node B (Center ~ -5544, 2506): Broken/tossed grate footbridge + rad/bio drums
       * Node C (South ~ -5553, 2608): Abandoned liquidator field tarpaulin shelter
6. anomaly_zone_steam (X -5177..-5087, Z 2556..2641):
   - Strictly leaves the user-approved thermal crust/fissures/magma 100% intact!
   - Adds only 1 modest scientific monitoring post on the outer roadside edge.

Dry-run by default; --apply writes safely with exclusive session.lock & SHA-256 backups.
"""
from __future__ import annotations

import argparse
import math
import sys
from pathlib import Path

STUDIO_DIR = Path(__file__).resolve().parents[1] / "map-studio"
if str(STUDIO_DIR) not in sys.path:
    sys.path.insert(0, str(STUDIO_DIR))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, PLANTS, WorldView, state  # noqa: E402
from nbtlib import get  # noqa: E402

# Encompasses all 6 Agroprom anomaly zones
BOUNDS = (-5592, -4806, 52, 108, 2174, 2738)

SOIL_LIKE = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:podzol", "minecraft:rooted_dirt", "minecraft:moss_block",
    "minecraft:mud", "minecraft:sand", "minecraft:gravel", "minecraft:soul_sand",
    "minecraft:soul_soil", "minecraft:stone", "minecraft:andesite",
    "minecraft:diorite", "minecraft:granite", "minecraft:cobblestone",
}
SKIP_SURF = AIR | PLANTS | {
    "minecraft:snow", "minecraft:light", "minecraft:cobweb", "minecraft:vine",
    "minecraft:sugar_cane", "minecraft:lily_pad", "minecraft:brown_mushroom",
    "minecraft:red_mushroom", "minecraft:dandelion", "minecraft:poppy",
}

# 24 seeded sinkholes from build_blackhole_hollow.py (cx, cz, rx, rz, depth, eye, mound)
BLACKHOLE_PITS = [
    (-5024, 2693, 2.9, 2.8, 4, 1, 1), (-5000, 2694, 4.0, 3.1, 6, 0, 0),
    (-5008, 2696, 3.6, 2.7, 4, 0, 1), (-4989, 2696, 4.0, 2.8, 7, 1, 1),
    (-5038, 2698, 3.4, 2.8, 5, 1, 1), (-5030, 2699, 4.1, 4.0, 7, 1, 0),
    (-5019, 2699, 3.6, 2.7, 5, 0, 1), (-4981, 2700, 4.3, 4.1, 5, 0, 1),
    (-5003, 2703, 4.1, 3.6, 8, 1, 1), (-4995, 2705, 2.9, 2.8, 4, 1, 0),
    (-5029, 2707, 2.9, 2.8, 5, 0, 0), (-5018, 2707, 3.4, 3.4, 4, 0, 0),
    (-4983, 2707, 2.9, 3.0, 4, 0, 0), (-5010, 2709, 3.6, 2.8, 5, 0, 1),
    (-4976, 2709, 2.9, 4.4, 4, 1, 1), (-5000, 2712, 3.4, 3.3, 8, 1, 0),
    (-4989, 2713, 2.7, 3.7, 8, 1, 1), (-5009, 2718, 3.2, 2.8, 3, 0, 1),
    (-5017, 2719, 2.7, 4.5, 6, 0, 1), (-4985, 2720, 3.3, 2.8, 4, 0, 0),
    (-5003, 2722, 4.5, 4.0, 4, 0, 1), (-4978, 2722, 3.1, 3.2, 6, 0, 1),
    (-4992, 2724, 4.0, 2.8, 6, 1, 0), (-5012, 2725, 3.4, 2.8, 4, 1, 1),
]


def is_tree_block(name: str) -> bool:
    return name.endswith("_leaves") or name.endswith("_log") or name.endswith("_wood")


def find_ground(wb: StudioWorkbench, x: int, z: int, y_hi: int = 96, y_lo: int = 58) -> tuple[int, str] | None:
    """Find highest solid ground/water surface, skipping air, plants, light & tree canopy."""
    for y in range(y_hi, y_lo - 1, -1):
        n = wb.name((x, y, z))
        if n in SKIP_SURF or is_tree_block(n):
            continue
        return y, n
    return None


def safe_set(wb: StudioWorkbench, x: int, y: int, z: int, mat: str, **props) -> bool:
    """Place a block only if it never overwrites minecraft:light, living trees, or non-framed BEs."""
    if not wb.in_bounds((x, y, z)):
        return False
    cur = wb.name((x, y, z))
    if cur == "minecraft:light" or is_tree_block(cur) or cur.startswith("examplemod:"):
        return False
    be = wb.view.entities.get((x, y, z))
    if be:
        bid = get(be, "id", "")
        if not bid.startswith("framedblocks:"):
            return False
    wb.put((x, y, z), state(mat, **props), force=((x, y, z) in wb.allow_protected))
    return True


def has_tree_within(wb: StudioWorkbench, cx: int, cz: int, r: int = 3) -> bool:
    for dx in range(-r, r + 1):
        for dz in range(-r, r + 1):
            for y in range(62, 86):
                if is_tree_block(wb.name((cx + dx, y, cz + dz))):
                    return True
    return False


def clear_old_snag(wb: StudioWorkbench, x: int, z: int):
    """Remove previously placed v1 cactus-like snag stubs before building natural broken trunks."""
    g = find_ground(wb, x, z)
    if not g:
        return
    sy = g[0]
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(1, 9):
                p = (x + dx, sy + dy, z + dz)
                if wb.in_bounds(p) and wb.name(p) == "minecraft:spruce_wood":
                    wb.allow_protected.add(p)
                    wb.put(p, state("air"), force=True)


def place_spruce_snag(wb: StudioWorkbench, x: int, z: int, height: int = 4, lean_dx: int = 0, lean_dz: int = 0, fallen: bool = False):
    """Build a natural broken spruce_wood stump/trunk OR fallen log (no 90-degree cactus arms!)."""
    clear_old_snag(wb, x, z)
    g = find_ground(wb, x, z)
    if not g or g[1] == "minecraft:water":
        return
    sy = g[0]
    if fallen:
        axis = "x" if (x + z) % 2 == 0 else "z"
        for i in range(4):
            fx = x + (i if axis == "x" else 0)
            fz = z + (i if axis == "z" else 0)
            fg = find_ground(wb, fx, fz)
            if fg and fg[1] != "minecraft:water" and wb.name((fx, fg[0] + 1, fz)) in AIR | PLANTS:
                p = (fx, fg[0] + 1, fz)
                wb.put(p, state("spruce_wood", axis=axis), force=(p in wb.allow_protected))
        return
    cx, cz = x, z
    for dy in range(1, height + 1):
        if dy == height and (lean_dx or lean_dz):
            cx += lean_dx
            cz += lean_dz
        p = (cx, sy + dy, cz)
        if wb.name(p) in AIR | PLANTS:
            wb.put(p, state("spruce_wood", axis="y"), force=(p in wb.allow_protected))


def place_ground_prop(wb: StudioWorkbench, pid: str, x: int, z: int, facing: str, role: str, group: str, pad_mat: str | None = None) -> bool:
    """Place a ZCraft prop cleanly on solid ground surface, clearing plants and avoiding water/light."""
    g = find_ground(wb, x, z)
    if not g:
        return False
    sy, sn = g
    if sn == "minecraft:water" or sn.startswith("zcraft_decorations:"):
        return False
    if wb.name((x, sy + 1, z)) == "minecraft:light":
        return False
    # If ground is a sloped framed block, flatten the single support pad cell cleanly so prop never hovers
    if sn.startswith("framedblocks:") or pad_mat:
        safe_set(wb, x, sy, z, pad_mat or "coarse_dirt")
    # Clear soft grass/ferns at y+1..y+2
    for dy in (1, 2):
        if wb.name((x, sy + dy, z)) in PLANTS:
            safe_set(wb, x, sy + dy, z, "air")
    return wb.place_prop(pid, (x, sy + 1, z), facing, role=role, group=group, allow_floating=False)


# =============================================================================
# ZONE 1: ANOMALY_ZONE_ELECTRA_HILL ("Грозовой холм")
# =============================================================================
def rework_electra_hill(wb: StudioWorkbench):
    # 1A. Two collapsed / tilted Soviet steel powerline pylons on the west & east stone ridges
    def build_pylon(cx: int, cz: int, tilt_dx: int):
        g = find_ground(wb, cx, cz)
        if not g:
            return
        by = g[0]
        # 4 concrete footings (3x3 footprint corners) grounded into slope
        for dx in (-1, 1):
            for dz in (-1, 1):
                fg = find_ground(wb, cx + dx, cz + dz)
                fy = fg[0] if fg else by
                for y in range(min(fy, by) - 1, by + 2):
                    safe_set(wb, cx + dx, y, cz + dz, "black_concrete" if y == by + 1 else "chiseled_stone_bricks")
        # Lattice tower rising 9 blocks, leaning inward toward the central valley on upper half
        for dy in range(2, 10):
            shift = tilt_dx if dy >= 6 else 0
            shift2 = tilt_dx * 2 if dy >= 8 else shift
            if dy < 6:
                for dx in (-1, 1):
                    for dz in (-1, 1):
                        safe_set(wb, cx + dx, by + dy, cz + dz, "green_stained_glass" if dy % 2 == 0 else "iron_bars")
                if dy == 4:
                    for dx in (-1, 0, 1):
                        safe_set(wb, cx + dx, by + dy, cz, "redstone_ore")
            else:
                safe_set(wb, cx + shift2, by + dy, cz, "green_stained_glass" if dy % 2 == 0 else "redstone_ore")
                safe_set(wb, cx + shift2, by + dy, cz + 1, "iron_bars")
            # Crossarm insulator boom at dy=7
            if dy == 7:
                for dz in range(-3, 4):
                    safe_set(wb, cx + shift, by + dy, cz + dz, "redstone_ore" if abs(dz) <= 1 else "iron_bars")
                # Ceramic insulators & broken dangling cables
                for dz in (-3, 3):
                    safe_set(wb, cx + shift, by + dy - 1, cz + dz, "quartz_pillar", axis="y")
                    safe_set(wb, cx + shift, by + dy - 2, cz + dz, "chain", axis="y", waterlogged="false")
                    safe_set(wb, cx + shift, by + dy - 3, cz + dz, "chain", axis="y", waterlogged="false")
        # Scorched grounding crater around pylon base
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                if dx * dx + dz * dz <= 10:
                    sg = find_ground(wb, cx + dx, cz + dz)
                    if sg and (sg[1] in SOIL_LIKE or sg[1].startswith("framedblocks:")):
                        h = det_hash(cx + dx, sg[0], cz + dz, 401)
                        mat = "obsidian" if h < 0.28 else ("clay" if h < 0.62 else "gravel")
                        safe_set(wb, cx + dx, sg[0], cz + dz, mat)

    build_pylon(-5046, 2216, tilt_dx=1)   # West ridge pylon leaning east into valley
    build_pylon(-4984, 2232, tilt_dx=-1)  # East ridge pylon leaning west into valley

    # 1B. Ruined Soviet Field Transformer Substation (KTP) on south saddle (-5016, 2256)
    kx0, kz0 = -5019, 2254
    kg = find_ground(wb, -5016, 2256)
    ky = kg[0] if kg else 67
    # Foundation pad & floor (6x5: X -5019..-5014, Z 2254..2258)
    for x in range(kx0, kx0 + 6):
        for z in range(kz0, kz0 + 5):
            for fy in range(ky - 2, ky + 1):
                mat = "chiseled_stone_bricks" if fy == ky else "cobblestone"
                if fy == ky and x in (kx0 + 2, kx0 + 3) and z == kz0 + 2:
                    mat = "orange_concrete"  # interior cable trench grate
                elif fy == ky and z == kz0 + 4 and x in (kx0 + 2, kx0 + 3):
                    mat = "emerald_ore"  # doorway hazard threshold
                safe_set(wb, x, fy, z, mat)
            for cy in range(ky + 1, ky + 5):
                if wb.name((x, cy, z)) != "minecraft:light":
                    safe_set(wb, x, cy, z, "air")
    # Ruined walls (height 3, blasted breach in NE corner + open doorway on south)
    for x in range(kx0, kx0 + 6):
        for z in range(kz0, kz0 + 5):
            on_edge = x in (kx0, kx0 + 5) or z in (kz0, kz0 + 4)
            if not on_edge:
                continue
            if z == kz0 + 4 and x in (kx0 + 2, kx0 + 3):
                continue  # south entrance
            # Blasted diagonal breach on NE corner
            breach = (x >= kx0 + 4 and z <= kz0 + 1)
            for dy in range(1, 4):
                if breach and dy >= 2:
                    continue
                if dy == 1:
                    mat = "magenta_wool" if (x + z) % 2 == 0 else "clay"
                elif dy == 2:
                    mat = "stone_bricks" if det_hash(x, dy, z, 405) < 0.6 else "cobblestone"
                else:
                    mat = "gray_wool" if det_hash(x, dy, z, 406) < 0.7 else "netherrack"
                safe_set(wb, x, ky + dy, z, mat)
    # Cohesive weathered roof slab with a single natural corner breach (NO 1x1 checkerboard!)
    for x in range(kx0, kx0 + 6):
        for z in range(kz0, kz0 + 5):
            if (x >= kx0 + 4 and z <= kz0 + 1) or (x == kx0 + 5 and z == kz0 + 2):
                safe_set(wb, x, ky + 4, z, "air")
                continue  # organic blown-off NE corner
            is_rim = (x in (kx0, kx0 + 5) or z in (kz0, kz0 + 4))
            if is_rim:
                safe_set(wb, x, ky + 4, z, "cyan_terracotta")
            else:
                safe_set(wb, x, ky + 4, z, "stone_brick_slab", type="bottom", waterlogged="false")
    safe_set(wb, kx0 + 2, ky + 3, kz0 + 4, "redstone_ore")
    safe_set(wb, kx0 + 3, ky + 3, kz0 + 4, "redstone_ore")
    # Interior KTP dead transformer & switchboard against north wall
    safe_set(wb, kx0 + 1, ky + 1, kz0 + 1, "cyan_concrete")
    safe_set(wb, kx0 + 1, ky + 2, kz0 + 1, "light_gray_glazed_terracotta", facing="south")
    safe_set(wb, kx0 + 2, ky + 1, kz0 + 1, "orange_glazed_terracotta", facing="south")
    safe_set(wb, kx0 + 2, ky + 2, kz0 + 1, "white_glazed_terracotta", facing="south")
    safe_set(wb, kx0 + 3, ky + 1, kz0 + 1, "quartz_pillar", axis="y")
    safe_set(wb, kx0 + 3, ky + 2, kz0 + 1, "redstone_lamp", lit="false")

    # 1C. High-contrast branching scorched electrical discharge arcs across the central valley
    arcs = [
        [(-5042, 2216), (-5028, 2220), (-5016, 2228), (-5002, 2231), (-4988, 2232)],
        [(-5016, 2228), (-5018, 2240), (-5016, 2252)],
        [(-5024, 2204), (-5014, 2214), (-5006, 2224), (-4998, 2244)],
    ]
    for path in arcs:
        for (ax, az), (bx, bz) in zip(path, path[1:]):
            steps = max(abs(bx - ax), abs(bz - az), 1) * 2
            for i in range(steps + 1):
                t = i / steps
                px = int(round(ax + (bx - ax) * t))
                pz = int(round(az + (bz - az) * t))
                for dx in range(-2, 3):
                    for dz in range(-2, 3):
                        d2 = dx * dx + dz * dz
                        if d2 > 4:
                            continue
                        g = find_ground(wb, px + dx, pz + dz)
                        if not g or not (g[1] in SOIL_LIKE or g[1].startswith("framedblocks:") or g[1] in ("minecraft:obsidian", "minecraft:clay", "minecraft:netherrack")):
                            continue
                        h = det_hash(px + dx, g[0], pz + dz, 412)
                        if d2 <= 1:
                            safe_set(wb, px + dx, g[0], pz + dz, "obsidian" if h < 0.72 else "black_terracotta")
                        elif h < 0.62:
                            safe_set(wb, px + dx, g[0], pz + dz, "netherrack" if h < 0.35 else "clay")

    # 1D. Natural broken spruce_wood stumps & fallen logs (zero cactus silhouettes!)
    for sx, sz, sh, ldx, fl in [(-5056, 2234, 4, 1, False), (-5038, 2202, 3, 0, True), (-4990, 2208, 4, -1, False),
                                (-4978, 2248, 3, 0, True), (-5032, 2258, 3, 0, False)]:
        place_spruce_snag(wb, sx, sz, sh, lean_dx=ldx, fallen=fl)

    # 1E. ZCraft electrical & expedition storytelling around KTP, pylons & south approach
    for pid, px, pz, f in [
        ("dian_xiang_5", -5018, 2257, "east"),
        ("sfz_fadianji", -5012, 2256, "south"),
        ("sfz_dianping", -5013, 2258, "south"),
        ("conwallblocker_2", -5021, 2261, "south"),
        ("conwallblocker_3", -5011, 2261, "south"),
        ("sui_shi_dui", -5043, 2219, "east"),
        ("dian_xiang_5", -5044, 2221, "east"),
        ("sui_shi_dui", -4987, 2235, "west"),
        ("wu_zi_xiang_5", -5026, 2249, "east"),
        ("wu_zi_xiang_6", -5025, 2251, "north"),
        ("sfz_laji", -5015, 2260, "south"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Грозовой холм", group="Электра")


# =============================================================================
# ZONE 2: BLACKHOLE_HOLLOW ("Чёрные воронки", X -5052..-4964, Z 2680..2735)
# =============================================================================
def rework_blackhole_hollow(wb: StudioWorkbench):
    # Pre-scan base surface heights across the hollow (skipping pond Z<=2682 and trees!)
    base_surf: dict[tuple[int, int], tuple[int, str]] = {}
    tree_cols: set[tuple[int, int]] = set()
    for x in range(-5052, -4963):
        for z in range(2681, 2735):
            g = find_ground(wb, x, z)
            if g:
                base_surf[(x, z)] = g
                for y in range(g[0], g[0] + 5):
                    if is_tree_block(wb.name((x, y, z))):
                        tree_cols.add((x, z))
                        break

    def near_tree(x: int, z: int, r: int = 3) -> bool:
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if (x + dx, z + dz) in tree_cols:
                    return True
        return False

    # Process 24 pits deepest-first so deep eyes are never overwritten by shallow neighbors
    carved_depth: dict[tuple[int, int], int] = {}
    sorted_pits = sorted(enumerate(BLACKHOLE_PITS), key=lambda kv: -kv[1][4])
    for idx, (cx, cz, rx, rz, depth, eye, mound) in sorted_pits:
        x0, x1 = max(-5050, int(cx - rx * 1.6) - 1), min(-4965, int(cx + rx * 1.6) + 1)
        z0, z1 = max(2683, int(cz - rz * 1.6) - 1), min(2733, int(cz + rz * 1.6) + 1)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if (x, z) not in base_surf or near_tree(x, z, 3):
                    continue
                sy, sn = base_surf[(x, z)]
                if sn == "minecraft:water" or not (sn in SOIL_LIKE or sn.startswith("framedblocks:")):
                    continue
                e = ((x - cx) / rx) ** 2 + ((z - cz) / rz) ** 2
                e *= 1.0 + 0.13 * math.sin(x * 0.9 + 0x0BACC0FE + cx) * math.cos(z * 0.7)
                if e <= 1.0:
                    # Inside pit bowl
                    d_here = max(1, int(round(depth * (1.0 - e * 0.82))))
                    if carved_depth.get((x, z), 0) >= d_here:
                        continue
                    carved_depth[(x, z)] = d_here
                    bot_y = max(54, sy - d_here)
                    # Clear column above bot_y
                    for cy in range(bot_y + 1, sy + 2):
                        safe_set(wb, x, cy, z, "air")
                    # Floor material at bot_y (STALKER_X256 dark asphalt/steel/mud — zero blackstone!)
                    h = det_hash(x, bot_y, z, 501 + idx)
                    if eye and e < 0.35:
                        mat = "obsidian" if h < 0.62 else "black_concrete"
                    else:
                        mat = ("clay" if h < 0.28 else "netherrack" if h < 0.52 else
                               "gravel" if h < 0.76 else "cobblestone")
                    safe_set(wb, x, bot_y, z, mat)
                    # Wall lining along exposed shaft
                    for wy in range(bot_y + 1, sy):
                        for nx, nz in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
                            if carved_depth.get((nx, nz), 0) == 0:
                                wh = det_hash(nx, wy, nz, 520)
                                if wh < 0.45 and wb.name((nx, wy, nz)) in ("minecraft:stone", "minecraft:dirt", "minecraft:grass_block"):
                                    safe_set(wb, nx, wy, nz, "clay" if wh < 0.22 else "cobblestone")
                elif e <= 1.65 and (x, z) not in carved_depth:
                    # Stepped / scarred outer rim
                    h = det_hash(x, sy, z, 530 + idx)
                    if h < 0.58:
                        mat = "coarse_dirt" if h < 0.25 else ("gravel" if h < 0.44 else "cobblestone")
                        safe_set(wb, x, sy, z, mat)
                        if wb.name((x, sy + 1, z)) in PLANTS:
                            safe_set(wb, x, sy + 1, z, "air")

    # 2B. Sheared underground utility stubs (pipes, PO-2 slabs, grates) protruding into 4 deep eye pits
    for cx, cz in [(-5003, 2703), (-5030, 2699), (-4989, 2696), (-5000, 2712)]:
        g = base_surf.get((cx, cz))
        if not g:
            continue
        sy = g[0]
        # Exposed rusted pipe & sheared PO-2 slab sticking out from pit wall at sy-2
        safe_set(wb, cx - 2, sy - 2, cz, "cyan_terracotta")
        safe_set(wb, cx - 1, sy - 2, cz, "quartz_pillar", axis="x")
        safe_set(wb, cx + 2, sy - 1, cz, "brown_terracotta")
        safe_set(wb, cx + 2, sy - 2, cz, "orange_concrete")

    # 2C. Natural broken spruce_wood stumps & fallen logs along pit rims (no cactus silhouettes!)
    for idx_i, pit_idx in enumerate((0, 3, 5, 8, 11, 15, 20)):
        cx, cz, rx, rz, *_ = BLACKHOLE_PITS[pit_idx]
        sx, sz = int(round(cx + rx + 1.2)), int(round(cz))
        place_spruce_snag(wb, sx, sz, height=3 + (pit_idx % 2), lean_dx=-1 if idx_i % 2 == 0 else 0, fallen=(idx_i % 2 == 1))

    # 2D. North quarantine barrier, sheared pipes & abandoned researcher camp (-4985, 2690)
    for pid, px, pz, f in [
        ("conwallblocker_2", -5038, 2689, "north"),
        ("conwallblocker_3", -5034, 2689, "north"),
        ("sfz_fushetong", -5032, 2690, "north"),
        ("conwallblocker_1", -4975, 2688, "north"),
        ("conwallblocker_2", -4971, 2688, "north"),
        ("sfz_fushetong", -4977, 2689, "north"),
        # Abandoned researcher camp at (-4985, 2690)
        ("wu_zi_xiang_5", -4985, 2690, "south"),
        ("sfz_dishangguantou_1", -4984, 2691, "west"),
        ("sfz_shuipinglaji", -4986, 2691, "east"),
        ("sfz_laji", -4985, 2692, "north"),
        # Vortex-edge debris
        ("sfz_youtong", -5007, 2701, "east"),
        ("sui_shi_dui", -5014, 2714, "south"),
        ("sui_shi_dui", -4995, 2717, "north"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Чёрные воронки", group="Чёрная дыра")


# =============================================================================
# ZONE 3: ANOMALY_ZONE_CAROUSEL ("Карусель", X -4950..-4808, Z 2511..2610)
# =============================================================================
def rework_carousel(wb: StudioWorkbench):
    # 3A. Fix broken Z>=2560 rollback seam + unify ALL remaining vanilla blackstone/deepslate into ripped Soviet slabs/steel!
    retex_blocks = {
        "minecraft:blackstone", "minecraft:blackstone_bricks",
        "minecraft:polished_blackstone_bricks", "minecraft:cracked_polished_blackstone_bricks",
        "minecraft:chiseled_polished_blackstone", "minecraft:gilded_blackstone",
        "minecraft:cobbled_deepslate", "minecraft:cracked_deepslate_bricks", "minecraft:deepslate",
    }
    for x in range(-4943, -4812):  # strictly preserve west FramedBlocks seam X -4952..-4944!
        for z in range(2512, 2608):
            for y in range(74, 102):
                n = wb.name((x, y, z))
                if n in retex_blocks:
                    h = det_hash(x, y, z, 610)
                    if y >= 86:
                        # Floating gravitational halo & orbital shards: torn PO-2 slabs, riveted steel & concrete!
                        mat = ("brown_terracotta" if h < 0.30 else
                               "black_concrete" if h < 0.56 else
                               "redstone_ore" if h < 0.74 else
                               "cobblestone" if h < 0.88 else "nether_bricks")
                    else:
                        mat = ("black_concrete" if h < 0.38 else
                               "gray_terracotta" if h < 0.68 else
                               "brown_terracotta" if h < 0.86 else "cobblestone")
                    safe_set(wb, x, y, z, mat)
                elif n == "minecraft:bone_block":
                    # Replace misplaced corrugated-metal bone_blocks near camp (-4866, 2590)
                    safe_set(wb, x, y, z, "air")

    # 3B. Upgrade wooden watchtower (-4924, 2598) from vanilla spruce_planks/fence to twisted industrial steel rig
    for x in range(-4928, -4919):
        for z in range(2594, 2603):
            for y in range(79, 92):
                n = wb.name((x, y, z))
                if n == "minecraft:spruce_planks":
                    safe_set(wb, x, y, z, "orange_concrete" if (x + z) % 2 == 0 else "cyan_terracotta")
                elif n == "minecraft:spruce_fence":
                    safe_set(wb, x, y, z, "iron_bars")
                elif n == "minecraft:spruce_slab":
                    safe_set(wb, x, y, z, "polished_andesite_slab", type="bottom", waterlogged="false")

    # 3C. ZCraft stalker camp (-4866, 2590) & tangentially swept vortex debris along outer ring
    for pid, px, pz, f in [
        ("wu_zi_xiang_5", -4868, 2589, "east"),
        ("sfz_gongjuxiang", -4865, 2591, "north"),
        ("sfz_dishangguantou_1", -4867, 2591, "south"),
        ("sfz_shuipinglaji", -4864, 2590, "west"),
        ("sfz_laji", -4866, 2592, "north"),
        # Outer perimeter barriers & vortex-swept industrial debris (safe from west seam & SE woods)
        ("conwallblocker_2", -4930, 2556, "east"),
        ("conwallblocker_3", -4926, 2544, "south"),
        ("sfz_youtong", -4912, 2534, "east"),
        ("sfz_mubandui", -4896, 2528, "east"),
        ("sui_shi_dui", -4870, 2530, "south"),
        ("sfz_youtong", -4852, 2548, "west"),
        ("sui_shi_dui", -4848, 2570, "west"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Карусель", group="Карусель")


# =============================================================================
# ZONE 4: ANOMALY_ZONE_KISSEL ("Кисель" / Токсичное болото, X -5355..-5259, Z 2391..2448)
# =============================================================================
def rework_kissel(wb: StudioWorkbench):
    # 4A. Replace ALL 154 misplaced green_terracotta (corrugated military sheet!) on swamp floor with natural moss/mud/clay
    for x in range(-5355, -5258):
        for z in range(2391, 2448):
            if x <= -5318 and z >= 2426:
                continue  # Strictly protect exfil_north zone!
            for y in range(64, 73):
                if wb.name((x, y, z)) == "minecraft:green_terracotta":
                    h = det_hash(x, y, z, 701)
                    mat = "moss_block" if h < 0.45 else ("mud" if h < 0.80 else "clay")
                    safe_set(wb, x, y, z, mat)

    # 4B. Upgrade industrial outfall collector at (-5297, 70, 2404) + visible toxic discharge plume into water
    for x in range(-5301, -5293):
        for z in range(2401, 2407):
            for y in range(67, 73):
                n = wb.name((x, y, z))
                if "copper" in n:
                    safe_set(wb, x, y, z, "nether_bricks" if y % 2 == 0 else "cyan_terracotta")
    # Broken portal grate, gauge panel & rusted discharge chute extending south to water edge
    safe_set(wb, -5298, 69, 2405, "iron_bars")
    safe_set(wb, -5296, 69, 2405, "iron_bars")
    safe_set(wb, -5295, 70, 2405, "white_glazed_terracotta", facing="south")
    safe_set(wb, -5299, 70, 2405, "dropper", facing="south", triggered="false")
    for z_plume in range(2406, 2415):
        for dx in (-2, -1, 0, 1, 2):
            px = -5297 + dx
            if abs(dx) == 2 and z_plume > 2410:
                continue
            g = find_ground(wb, px, z_plume)
            if g and g[1] != "minecraft:water":
                h = det_hash(px, g[0], z_plume, 725)
                safe_set(wb, px, g[0], z_plume, "moss_block" if h < 0.65 else "mud")
    for x in (-5299, -5298, -5297, -5296, -5295):
        if wb.name((x, 71, 2404)) not in AIR:
            safe_set(wb, x, 71, 2404, "orange_concrete" if x in (-5298, -5297, -5296) else "chiseled_stone_bricks")
    if wb.name((-5297, 72, 2404)) in AIR:
        safe_set(wb, -5297, 72, 2404, "iron_trapdoor", facing="south", half="bottom", open="false", powered="false", waterlogged="false")

    # 4C. Short collapsed sampling catwalk extending north from roadside bank (-5308, 2436..2431) — cohesive sections, NO checkerboard!
    for z in (2436, 2435, 2434, 2432, 2431):
        for x in (-5309, -5308):
            if wb.name((x, 68, z)) in AIR | PLANTS | {"minecraft:orange_concrete", "minecraft:cyan_terracotta"}:
                safe_set(wb, x, 68, z, "orange_concrete" if z in (2434, 2432) else "spruce_planks")
                if z in (2436, 2434, 2431):
                    for py in (66, 67):
                        if wb.name((x, py, z)) in AIR | {"minecraft:water"}:
                            safe_set(wb, x, py, z, "spruce_wood", axis="y")

    # 4D. ZCraft chemical spill drums & roadside quarantine checkpoint (outside exfil_north & road!)
    for pid, px, pz, f in [
        # Near outfall discharge mouth
        ("du_yao_tong_1", -5294, 2406, "south"),
        ("du_yao_tong_2", -5300, 2407, "east"),
        ("sfz_ganranwuzhi", -5296, 2408, "south"),
        ("sfz_youtong", -5293, 2409, "west"),
        # Roadside quarantine & sampling post along south rim (X -5314..-5298, Z 2437..2440)
        ("conwallblocker_3", -5313, 2439, "south"),
        ("sfz_luzhang", -5306, 2439, "south"),
        ("wu_zi_xiang_5", -5304, 2438, "north"),
        ("sfz_yiliaoxiangzi", -5302, 2438, "north"),
        ("du_yao_tong_1", -5298, 2437, "west"),
        ("sfz_laji", -5305, 2439, "east"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Токсичное болото Кисель", group="Кисель")


# =============================================================================
# ZONE 5: WESTERN_MARSH_KISSEL ("Западное болото: Кисель + Батуты Т2", Z 2364..2671)
# =============================================================================
def rework_western_marsh(wb: StudioWorkbench):
    # Node A (North ~ -5544, 2404): Elevated reclamation pump shed visibly on spruce_wood stilts (NO checkerboard!)
    ax0, az0 = -5546, 2402
    # First clear v1 low-slung shed blocks & props at base_y=66..70 so elevated Y=67 stilts read cleanly!
    for p_old in [(ax0 + 2, 67, az0 + 1), (ax0 + 1, 67, az0 + 2), (ax0 + 3, 67, az0 + 2)]:
        wb.remove_zcraft_prop(p_old)
    for x in range(ax0, ax0 + 5):
        for z in range(az0, az0 + 4):
            for y in range(66, 72):
                if wb.name((x, y, z)) != "minecraft:light":
                    wb.allow_protected.add((x, y, z))
                    wb.put((x, y, z), state("air"), force=True)

    base_y = 67  # Raised 2 blocks above Y=65 water so spruce_wood stilts are clearly visible!
    # 4 corner spruce_wood stilts grounded from Y=63 up to Y=67
    for sx in (ax0, ax0 + 4):
        for sz in (az0, az0 + 3):
            for y in range(63, base_y + 1):
                safe_set(wb, sx, y, sz, "spruce_wood", axis="y")
    # Cohesive timber/grate platform floor at Y=67 (spruce_planks deck + central metal grate strip, NO 1x1 checkerboard!)
    for x in range(ax0, ax0 + 5):
        for z in range(az0, az0 + 4):
            mat = "orange_concrete" if x == ax0 + 2 else "spruce_planks"
            safe_set(wb, x, base_y, z, mat)
            on_edge = x in (ax0, ax0 + 4) or z in (az0, az0 + 3)
            if on_edge and not (z == az0 + 3 and x in (ax0 + 1, ax0 + 2, ax0 + 3)):
                breach = (x == ax0 + 4 and z <= az0 + 1)
                for dy in (1, 2):
                    if breach and dy >= 2:
                        continue
                    # Weathered corrugated steel shed walls (cohesive cyan_terracotta + rusty corner nether_bricks)
                    mat_w = "nether_bricks" if (x == ax0 and z == az0) else ("cyan_terracotta" if dy == 1 else "gray_wool")
                    safe_set(wb, x, base_y + dy, z, mat_w)
            # Cohesive slanted/broken metal roof at Y=70 (solid sheet of cyan_terracotta + 1 rusty patch, NO checkerboard!)
            if not (x >= ax0 + 3 and z <= az0 + 1):
                mat_r = "nether_bricks" if (x <= ax0 + 1 and z == az0) else "cyan_terracotta"
                safe_set(wb, x, base_y + 3, z, mat_r)
    safe_set(wb, ax0 + 1, base_y + 1, az0, "white_glazed_terracotta", facing="south")
    # Intake pipe plunging from pump down into marsh water on north side
    for z in (az0 - 1, az0 - 2):
        safe_set(wb, ax0 + 2, base_y + 1, z, "cyan_terracotta")
    for py in (base_y, base_y - 1, base_y - 2):
        safe_set(wb, ax0 + 2, py, az0 - 2, "cyan_concrete")
    wb.place_prop("sfz_fadianji", (ax0 + 2, base_y + 1, az0 + 1), "south", role="Насос мелиорации", group="Западное болото")
    wb.place_prop("sfz_gongjuxiang", (ax0 + 1, base_y + 1, az0 + 2), "east", role="Инструмент насосной", group="Западное болото")
    wb.place_prop("sfz_youtong", (ax0 + 3, base_y + 1, az0 + 2), "west", role="Бочка ГСМ", group="Западное болото")

    # Node B (Center ~ X -5552..-5531, Z 2505..2506): Cohesive broken/tossed footbridge (NO 1x1 checkerboard!)
    for x in range(-5552, -5531):
        for z in (2505, 2506):
            for y in (66, 67):
                if wb.name((x, y, z)) in ("minecraft:orange_concrete", "minecraft:spruce_planks", "minecraft:spruce_slab"):
                    wb.put((x, y, z), state("air"), force=True)
    for x in range(-5552, -5531):
        if x in (-5543, -5542):
            # Collapsed plank fallen down into the water at Y=65
            safe_set(wb, x, 65, 2506, "spruce_planks")
            continue
        tossed = (x in (-5541, -5540))
        by = 67 if x == -5541 else 66
        # Cohesive multi-block sections: timber approach -> steel grate span -> broken tossed section -> timber east landing
        is_grate_span = (-5548 <= x <= -5544) or (-5538 <= x <= -5535)
        for z in (2505, 2506):
            if tossed and z == 2506 and x == -5541:
                continue  # jagged torn edge
            if wb.name((x, by, z)) in AIR | PLANTS:
                safe_set(wb, x, by, z, "orange_concrete" if is_grate_span else "spruce_planks")
            if x in (-5551, -5546, -5539, -5533):
                for py in (63, 64, 65):
                    if wb.name((x, py, z)) in AIR | {"minecraft:water"}:
                        safe_set(wb, x, py, z, "spruce_wood", axis="y")
    # Cohesive east-bank staging cluster at (-5530..-5526, 2503..2508)
    for pid, px, pz, f in [
        ("sfz_fushetong", -5530, 2504, "west"),
        ("du_yao_tong_1", -5530, 2507, "west"),
        ("wu_zi_xiang_5", -5529, 2504, "south"),
        ("sfz_mubandui", -5528, 2507, "north"),
        ("sfz_laji", -5529, 2506, "east"),
        ("sfz_fushetong", -5553, 2505, "east"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Переправа болота", group="Западное болото")

    # Node C (South ~ -5552, 2608): Abandoned liquidator tarpaulin camp on dry island (cohesive tarp, NO checkerboard!)
    cx0, cz0 = -5554, 2606
    cg = find_ground(wb, -5552, 2608)
    cy = max(66, cg[0]) if cg else 66
    for x in range(cx0, cx0 + 5):
        for z in range(cz0, cz0 + 5):
            for fy in range(64, cy + 1):
                if wb.name((x, fy, z)) in AIR | {"minecraft:water"} | SOIL_LIKE or wb.name((x, fy, z)).startswith("framedblocks:"):
                    safe_set(wb, x, fy, z, "coarse_dirt" if fy == cy else "mud")
            for ay in range(cy + 1, cy + 4):
                if wb.name((x, ay, z)) != "minecraft:light":
                    safe_set(wb, x, ay, z, "air")
    for px in (cx0, cx0 + 4):
        for pz in (cz0, cz0 + 4):
            for py in range(cy + 1, cy + 4):
                safe_set(wb, px, py, pz, "spruce_wood", axis="y")
    for x in range(cx0, cx0 + 5):
        for z in range(cz0, cz0 + 5):
            if (x == cx0 + 4 and z >= cz0 + 3):
                safe_set(wb, x, cy + 4, z, "air")
                continue  # torn tarp corner
            # Cohesive olive tarp with 1 weathered patch (NO checkerboard!)
            safe_set(wb, x, cy + 4, z, "green_wool" if x >= cx0 + 3 else "lapis_ore")
    for pid, px, pz, f in [
        ("wu_zi_xiang_5", cx0 + 1, cz0 + 1, "south"),
        ("sfz_yiliaoxiangzi", cx0 + 3, cz0 + 1, "south"),
        ("sfz_fushetong", cx0 + 1, cz0 + 3, "east"),
        ("sfz_youtong", cx0 + 3, cz0 + 3, "west"),
        ("sfz_laji", cx0 + 2, cz0 + 2, "north"),
    ]:
        wb.place_prop(pid, (px, cy + 1, pz), f, role="Стоянка ликвидаторов", group="Западное болото")


# =============================================================================
# ZONE 6: ANOMALY_ZONE_STEAM (Approved Thermal Field — outer roadside edge ONLY!)
# =============================================================================
def rework_steam_perimeter(wb: StudioWorkbench):
    # Strictly outside the approved crust/fissures/magma: 1 modest roadside monitoring post at X -5168..-5162, Z 2628..2634
    for pid, px, pz, f in [
        ("conwallblocker_1", -5166, 2631, "south"),
        ("wu_zi_xiang_6", -5165, 2629, "north"),
        ("sfz_dishangmeiqiguan", -5163, 2630, "west"),
        ("sfz_laji", -5166, 2629, "east"),
    ]:
        place_ground_prop(wb, pid, px, pz, f, role="Пост замеров термального поля", group="Пар")


def build_anomalies_plan(view: WorldView) -> StudioWorkbench:
    wb = StudioWorkbench(view, BOUNDS)
    existing = wb.scan_existing_props(*BOUNDS)
    # Remove only our 6 misplaced STOP signs (sfz_biaozhi) placed in anomaly zones
    stop_xz = {(-5016, 2264), (-5036, 2687), (-4918, 2586), (-5310, 2440), (-5527, 2505), (-5164, 2632)}
    for item in existing:
        if item["id"] == "sfz_biaozhi" and (item["pos"][0], item["pos"][2]) in stop_xz:
            wb.remove_zcraft_prop(item["pos"])

    rework_electra_hill(wb)
    rework_blackhole_hollow(wb)
    rework_carousel(wb)
    rework_kissel(wb)
    rework_western_marsh(wb)
    rework_steam_perimeter(wb)

    wb.notes.append(
        "Overhauled all 6 Agroprom anomaly zones: Electra Hill (pylons+KTP+arcs), "
        "Blackhole Hollow (24 STALKER_X256 sinkholes+sheared utilities+camp), "
        "Carousel (fixed Z=2560 rollback seam+steel rig+camp), Kissel (removed 154 green_terracotta+outfall+checkpoint), "
        "Western Marsh (3 dioramas: pump shed, broken footbridge, liquidator shelter), Steam (roadside post only)."
    )
    return wb


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    commit_workbench(
        build_anomalies_plan,
        apply=args.apply,
        backup_prefix="projecty-agroprom-anomalies-",
        description="Complete visual & storytelling overhaul of all 6 Agroprom anomaly zones",
    )


if __name__ == "__main__":
    main()
