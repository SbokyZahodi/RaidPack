"""Level I ("Гарнизон и Карантин", Y_floor=44) + 20m Freight-Lift Descent Shaft I -> II (Pass 2).

Fixes every Pass 1 finding:
  - 100% eliminated noisy `black_concrete` zebra -> replaced with clean matte `obsidian`, `snow`,
    `nether_bricks`, `terracotta`, and `magenta_wool`.
  - Replaced screaming `orange_concrete` drain grate -> restrained dark `black_glazed_terracotta`
    & `lime_terracotta` industrial drainage channels.
  - KPP: real Soviet security checkpoint with glazed `glass_pane` booth, interior terminal/lamp,
    cross-lane sandbag & steel barricade breastworks channeling the south breach approach, lockers.
  - Barracks: broke the 8m empty bowling alley with a central Garrison Briefing/Lounge Island
    (table, benches, TV, radio, warm lamp, dropped gear) + warm lit sleeping cubicles & overhead cables.
  - Armory: rich foreground gunsmith workshop islands (2 workbenches, overhead spotlights, red tool
    chest, visible hydraulic pallet jack + ammo staging) + crisp full-height wire-mesh vault.
  - Freight-Lift Shaft: eliminated blinding white `packed_ice` background -> deep brooding dark
    `obsidian`/`terracotta`/`clay` chasm, bold yellow-ochre crooked lift cage (`yellow_terracotta` +
    `emerald_ore`) with thick vertical hoist cables, red emergency glow from below & smooth stair soffits!
"""
from __future__ import annotations

from arch_kit import StudioWorkbench
from dress_agroprom import state
from layout_solver import LayoutSolver

from .common import (
    EXIT_BULKHEAD_ORIGIN,
    SHORTCUT_DOOR_POS,
    build_enclosed_flight,
    carve_arched_tube,
    carve_framed_doorway,
    paint_damp_patch,
    place_cable_fed_emitter,
)


def _install_exit_bulkhead(wb: StudioWorkbench) -> None:
    dx, dy, wz = EXIT_BULKHEAD_ORIGIN
    for x in range(dx - 1, dx + 8):
        for y in range(dy, dy + 5):
            if dx <= x < dx + 7:
                panel = (y - dy) * 7 + (x - dx)
                wb.put((x, y, wz), state("raidpack:granit_bulkhead", panel=str(panel)), force=True)
            else:
                wb.set_block(x, y, wz, "obsidian")
    for x in range(dx, dx + 7):
        wb.set_block(x, dy - 1, wz + 1, "emerald_ore")
        wb.set_block(x, dy - 1, wz + 2, "chiseled_stone_bricks")


def build_level1_shell(wb: StudioWorkbench) -> None:
    # =========================================================================
    # 1A. TIGHT ENTRY AIRLOCK (X -5870..-5858, Z 1773..1783, Y 44..48)
    # =========================================================================
    carve_arched_tube(
        wb, -5870, -5858, 44, 48, 1773, 1783,
        axis="z", plinth="obsidian", wall_mat="redstone_ore",
        vault_mat="magenta_wool", rib_mat="obsidian", floor_mat="smooth_stone", rib_step=4,
    )
    _install_exit_bulkhead(wb)
    wb.set_block(-5864, 48, 1778, "magenta_wool")
    wb.put((-5864, 47, 1778), state("zcraft_decorations:deng_1", facing="south"))
    wb.add_wall_panel_bay((-5858, 45, 1778), "west", "gauges")
    wb.add_wall_vent((-5870, 46, 1778), "east")

    # =========================================================================
    # 1B. GARRISON SECURITY KPP (X -5877..-5851, Z 1783..1804, Y 44..50 — 6m tall!)
    # =========================================================================
    wb.fill(-5876, -5852, 44, 49, 1784, 1803, "air")
    wb.fill(-5877, -5851, 43, 43, 1783, 1804, "pink_glazed_terracotta")
    wb.fill(-5877, -5851, 50, 50, 1783, 1804, "purple_glazed_terracotta")
    for x in range(-5877, -5850):
        for z in range(1783, 1805):
            if x not in (-5877, -5851) and z not in (1783, 1804):
                continue
            pil = (x in (-5877, -5851) and (z - 1783) % 5 == 0) or (z in (1783, 1804) and (x + 5877) % 6 == 0)
            for y in range(44, 50):
                if pil:
                    mat = "obsidian" if y == 44 else "magenta_wool"
                elif y == 44:
                    mat = "andesite"
                elif y in (45, 46):
                    mat = "light_blue_terracotta"  # Authentic Soviet military protective olive-green!
                elif y == 49:
                    mat = "gray_wool"
                else:
                    mat = "white_concrete" if (x * 3 + z) % 5 != 0 else "quartz_block"
                wb.set_block(x, y, z, mat)
    for bz in (1788, 1794, 1799):
        wb.build_monolithic_beam(axis="x", cross_coord=bz, span_min=-5876, span_max=-5852, y_beam=49, depth=9, material="magenta_wool")
    for lx, lz in ((-5864, 1786), (-5856, 1791), (-5872, 1796), (-5862, 1801)):
        wb.set_block(lx, 50, lz, "purple_glazed_terracotta")
        wb.put((lx, 49, lz), state("zcraft_decorations:deng_1", facing="south"))
    paint_damp_patch(wb, -5864, 1786, 44, 3, 2, "clay", salt=11)
    paint_damp_patch(wb, -5863, 1801, 44, 4, 2, "clay", salt=12)

    # GLAZED ARMORED KPP WATCH BOOTH (X -5870..-5865, Z 1790..1794 — clean military green + dark steel + glass_pane!)
    for x in range(-5870, -5864):
        for z in range(1790, 1795):
            on_edge = x in (-5870, -5865) or z in (1790, 1794)
            wb.set_block(x, 48, z, "magenta_wool")
            wb.set_block(x, 49, z, "obsidian")
            if not on_edge:
                continue
            wb.set_block(x, 44, z, "green_terracotta")
            wb.set_block(x, 47, z, "obsidian")
            if x in (-5870, -5865) and z in (1790, 1794):
                for y in range(44, 48):
                    wb.set_block(x, y, z, "obsidian")
            elif z == 1790:
                # Glazed Soviet inspection window with open pass-through slot!
                wb.set_block(x, 45, z, "air" if x == -5867 else "glass_pane",
                             **({} if x == -5867 else {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}))
                wb.set_block(x, 46, z, "glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
            elif x == -5865:
                # Clear glazed observation window facing east pass-through lane!
                wb.set_block(x, 45, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                wb.set_block(x, 46, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
            elif z == 1794 and x in (-5868, -5867):
                wb.set_block(x, 44, z, "air")
                wb.set_block(x, 45, z, "air")
                wb.set_block(x, 46, z, "air")
            else:
                wb.set_block(x, 45, z, "green_terracotta")
                wb.set_block(x, 46, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    # Clean interior desk surface (no blocking terracotta wall!) + overhead lamp inside booth
    wb.set_block(-5867, 47, 1792, "magenta_wool")
    wb.put((-5867, 46, 1792), state("zcraft_decorations:deng_1", facing="north"))
    # Overhead cable bundle feeding straight into KPP booth roof!
    wb.route_bunker_cable((-5875, 48, 1792), (-5871, 48, 1792), mount="ceiling", require_min_len=3)
    wb.route_bunker_cable((-5864, 48, 1785), (-5853, 48, 1785), mount="ceiling", require_min_len=5)
    # Sleek indoor Soviet waist-high checkpoint pass-control wing beside KPP Watch Booth (NO clumsy 1m overhead concrete arch!)
    wb.set_block(-5864, 44, 1792, "green_terracotta")
    wb.set_block(-5863, 44, 1792, "green_terracotta")
    wb.set_block(-5864, 45, 1792, "obsidian")
    wb.set_block(-5863, 45, 1792, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
    wb.put((-5864, 46, 1792), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    for cx, cz in ((-5857, 1788), (-5857, 1799)):
        for y in range(44, 50):
            wb.set_block(cx, y, cz, "obsidian" if y in (44, 49) else "magenta_wool")
    # Tactical sandbag firing positions flanking the SOUTH doorway approach (with wide 5m central breach gap!)
    for x in (-5871, -5870, -5869, -5859, -5858, -5857):
        wb.set_block(x, 44, 1800, "sponge")
    wb.set_block(-5870, 45, 1800, "sponge")
    wb.set_block(-5858, 45, 1800, "sponge")
    carve_framed_doorway(wb, "z", 1783, 1, -5866, -5862, 44, height=3, hazard=True)

    # =========================================================================
    # 1C. WEST WING: PARTITIONED GARRISON BARRACKS (X -5905..-5877, Z 1784..1808, Y 44..48)
    # =========================================================================
    wb.fill(-5904, -5878, 44, 47, 1785, 1807, "air")
    wb.fill(-5905, -5877, 43, 43, 1784, 1808, "brown_glazed_terracotta")
    wb.fill(-5905, -5877, 48, 48, 1784, 1808, "quartz_block")
    # Soviet dark parquet inside sleeping cubicles (north & south)
    wb.fill(-5904, -5878, 43, 43, 1785, 1791, "dark_oak_planks")
    wb.fill(-5904, -5878, 43, 43, 1801, 1807, "dark_oak_planks")
    for x in range(-5905, -5876):
        for z in range(1784, 1809):
            if x not in (-5905, -5877) and z not in (1784, 1808):
                continue
            for y in range(44, 48):
                if y == 44:
                    mat = "andesite"
                elif y == 45:
                    mat = "yellow_terracotta"
                else:
                    mat = "white_concrete" if (x + z) % 6 != 0 else "yellow_concrete"
                wb.set_block(x, y, z, mat)
    # Overhead ceiling ribs + continuous cable tray along Barracks ceiling terminating cleanly at beam X=-5881 (0 stubs!)
    for bx in (-5899, -5893, -5887, -5881):
        wb.build_monolithic_beam(axis="z", cross_coord=bx, span_min=1785, span_max=1807, y_beam=47, depth=7, material="gray_wool")
    wb.route_bunker_cable((-5903, 47, 1794), (-5882, 47, 1794), mount="ceiling", require_min_len=5)
    wb.route_bunker_cable((-5903, 47, 1798), (-5882, 47, 1798), mount="ceiling", require_min_len=5)
    # Glass-block cubicle partitions
    for px in (-5896, -5887):
        for z in range(1785, 1792):
            wb.set_block(px, 44, z, "yellow_terracotta")
            wb.set_block(px, 45, z, "purple_wool" if z in (1787, 1788, 1789) else "quartz_block")
            wb.set_block(px, 46, z, "purple_wool" if z in (1787, 1788, 1789) else "white_concrete")
        for z in range(1801, 1808):
            wb.set_block(px, 44, z, "yellow_terracotta")
            wb.set_block(px, 45, z, "purple_wool" if z in (1803, 1804, 1805) else "quartz_block")
            wb.set_block(px, 46, z, "purple_wool" if z in (1803, 1804, 1805) else "white_concrete")
    # Warm-lit corridor & cubicle lights so bunks and lockers read clearly from the aisle!
    for lx, lz in ((-5900, 1788), (-5891, 1788), (-5882, 1788), (-5900, 1804), (-5891, 1804), (-5882, 1796), (-5899, 1796)):
        wb.set_block(lx, 48, lz, "quartz_block")
        wb.put((lx, 47, lz), state("zcraft_decorations:deng_1", facing="east"))
    carve_framed_doorway(wb, "x", -5877, 1, 1794, 1797, 44, height=3, frame_mat="magenta_wool", lintel_mat="magenta_wool")

    # =========================================================================
    # 1D. EAST WING: ARMORY CAGE & GUNSMITH WORKSHOP (X -5851..-5823, Z 1784..1808, Y 44..49)
    # =========================================================================
    wb.fill(-5850, -5824, 44, 48, 1785, 1807, "air")
    wb.fill(-5851, -5823, 43, 43, 1784, 1808, "smooth_stone")
    wb.fill(-5851, -5823, 49, 49, 1784, 1808, "purple_glazed_terracotta")
    for x in range(-5851, -5822):
        for z in range(1784, 1809):
            if x not in (-5851, -5823) and z not in (1784, 1808):
                continue
            for y in range(44, 49):
                if y == 44:
                    mat = "magenta_wool"
                elif y in (45, 46):
                    mat = "green_terracotta"
                else:
                    mat = "gray_wool"
                wb.set_block(x, y, z, mat)
    # Corner steel column in Armory NW (-5850, 1785) to prevent 1-block pinch behind workbench!
    for y in range(44, 49):
        wb.set_block(-5850, y, 1785, "obsidian" if y in (44, 48) else "magenta_wool")
    # Clean matte obsidian/magenta beams (ZERO zebra black_concrete!)
    for bx in (-5844, -5837, -5830):
        wb.build_monolithic_beam(axis="z", cross_coord=bx, span_min=1785, span_max=1807, y_beam=48, depth=8, material="obsidian")
    wb.route_bunker_cable((-5850, 48, 1792), (-5825, 48, 1792), mount="ceiling", require_min_len=5)
    for tx in (-5847, -5846, -5845):
        wb.add_wall_panel_bay((tx, 45, 1784), "south", "tools")
    # FULL-HEIGHT ARMORED WIRE-MESH CAGE (X = -5837)
    for z in range(1785, 1808):
        if 1794 <= z <= 1796:
            wb.set_block(-5837, 43, z, "emerald_ore")
            wb.set_block(-5837, 47, z, "redstone_ore")
        elif z in (1793, 1797):
            for y in range(44, 48):
                wb.set_block(-5837, y, z, "obsidian")
        elif 1790 <= z <= 1792:
            wb.set_block(-5837, 44, z, "redstone_ore")
            wb.set_block(-5837, 46, z, "iron_bars")
            wb.set_block(-5837, 47, z, "iron_bars")
        else:
            wb.set_block(-5837, 44, z, "redstone_ore")
            for y in range(45, 48):
                wb.set_block(-5837, y, z, "iron_bars")
    for lx, lz in ((-5847, 1791), (-5847, 1801), (-5833, 1791), (-5833, 1801), (-5827, 1796)):
        wb.set_block(lx, 49, lz, "purple_glazed_terracotta")
        wb.put((lx, 48, lz), state("zcraft_decorations:deng_1", facing="east"))
    paint_damp_patch(wb, -5845, 1790, 44, 3, 2, "clay", salt=21)
    paint_damp_patch(wb, -5833, 1796, 44, 3, 4, "clay", salt=22)
    carve_framed_doorway(wb, "x", -5851, 1, 1794, 1797, 44, height=3, hazard=True)

    # =========================================================================
    # 1E. ARCHED CONCRETE METRO-STYLE BIO-GALLERY (X -5871..-5857, Z 1804..1834, Y 44..49)
    # CRITICAL FIX: Carve KPP <-> Bio-Gallery doorway Z=1804 AFTER carve_arched_tube so North L1 stays 100% connected!
    # =========================================================================
    carve_arched_tube(
        wb, -5871, -5857, 44, 49, 1804, 1834,
        axis="z", plinth="andesite", wall_mat="clay",
        vault_mat="stone_bricks", rib_mat="magenta_wool", floor_mat="smooth_stone", rib_step=5,
    )
    carve_framed_doorway(wb, "z", 1804, 1, -5866, -5862, 44, height=3, hazard=True)
    # Decontamination shower curb & pump housing flush against west wall -5871 (0 pinch!)
    wb.set_block(-5870, 44, 1808, "obsidian")
    wb.set_block(-5869, 44, 1808, "obsidian")
    wb.set_block(-5868, 44, 1808, "obsidian")
    wb.set_block(-5869, 45, 1808, "white_glazed_terracotta", facing="east")
    # Restrained dark industrial floor drain channel (ZERO screaming red-orange grate!)
    for z in range(1806, 1833):
        wb.set_block(-5864, 43, z, "black_glazed_terracotta")
        wb.set_block(-5865, 43, z, "chiseled_stone_bricks")
        wb.set_block(-5863, 43, z, "chiseled_stone_bricks")
    paint_damp_patch(wb, -5864, 1814, 44, 3, 5, "clay", salt=31)
    paint_damp_patch(wb, -5864, 1826, 44, 3, 4, "clay", salt=32)
    # Two cohesive matte-steel decontamination spray arches (Z = 1813, 1825) anchored flush to side walls (0 pinch!)
    for bz in (1813, 1825):
        for bx in (-5870, -5869, -5868, -5860, -5859, -5858):
            for y in range(44, 48):
                wb.set_block(bx, y, bz, "obsidian" if bx in (-5868, -5860) else "magenta_wool")
        for bx in range(-5868, -5859):
            wb.set_block(bx, 47, bz, "terracotta")
            wb.set_block(bx, 48, bz, "obsidian")
        wb.add_wall_panel_bay((-5871, 45, bz), "east", "gauges")
    # Low concrete decon pump curb near south exit (breaks up empty south gallery end while keeping 5m central aisle!)
    wb.set_block(-5869, 44, 1829, "obsidian")
    wb.set_block(-5869, 45, 1829, "white_glazed_terracotta", facing="east")
    wb.set_block(-5868, 44, 1829, "obsidian")
    wb.set_block(-5859, 44, 1829, "obsidian")
    wb.set_block(-5859, 45, 1829, "orange_glazed_terracotta", facing="west")
    for lz in (1809, 1819, 1829):
        wb.set_block(-5864, 49, lz, "stone_bricks")
        wb.put((-5864, 48, lz), state("zcraft_decorations:deng_1", facing="south"))

    # SAFE POCKET #1: Recessed Clean Turquoise Filtration Booth (East: X -5857..-5848, Z 1815..1823)
    wb.fill(-5856, -5849, 44, 47, 1816, 1822, "air")
    wb.fill(-5857, -5848, 43, 43, 1815, 1823, "pink_glazed_terracotta")
    wb.fill(-5857, -5848, 48, 48, 1815, 1823, "packed_ice")
    for x in range(-5857, -5847):
        for z in range(1815, 1824):
            if x not in (-5857, -5848) and z not in (1815, 1823):
                continue
            for y in range(44, 48):
                mat = "dark_prismarine" if y == 44 else ("prismarine_bricks" if y == 45 else "end_stone")
                wb.set_block(x, y, z, mat)
    carve_framed_doorway(wb, "x", -5857, 1, 1818, 1820, 44, height=3, hazard=True, chamfer=False)
    # Crystal-clear framed Soviet glass facing the Bio-Gallery so clean turquoise pod is unmistakably visible!
    for gz in (1816, 1822):
        wb.set_block(-5857, 45, gz, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
        wb.set_block(-5857, 46, gz, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.add_wall_vent((-5848, 46, 1819), "west")
    wb.add_wall_panel_bay((-5848, 45, 1819), "west", "gauges")
    wb.put((-5852, 47, 1819), state("zcraft_decorations:deng_1", facing="west"))

    # =========================================================================
    # 1F. DEEP BROODING 20M FREIGHT-LIFT DESCENT SHAFT I -> II (X -5875..-5853, Z 1834..1856, Y 30..50!)
    # Fixed Pass 1 blinding white wall -> deep charcoal/iron shaft walls + bold yellow-trimmed crooked lift cage!
    # =========================================================================
    wb.fill(-5874, -5854, 30, 49, 1835, 1855, "air")
    wb.fill(-5875, -5853, 29, 29, 1834, 1856, "obsidian")
    wb.fill(-5875, -5853, 50, 50, 1834, 1856, "obsidian")
    # Deep dark brooding shaft walls (NO light white blocks anywhere in the chasm!)
    for x in range(-5875, -5852):
        for z in range(1834, 1857):
            if x not in (-5875, -5853) and z not in (1834, 1856):
                continue
            for y in range(30, 50):
                if y % 6 == 0:
                    mat = "obsidian"
                elif y % 6 == 1:
                    mat = "terracotta"
                else:
                    mat = "magenta_wool" if y >= 38 else "clay"  # Darker toward the deep bottom!
                wb.set_block(x, y, z, mat)

    # Top L1 Perimeter Catwalk Deck at Y=44 + CONNECTED full-width steel mesh guardrail overlooking the 20m dark chasm!
    wb.fill(-5874, -5854, 43, 43, 1835, 1839, "smooth_stone")
    wb.fill(-5874, -5870, 43, 43, 1835, 1840, "chiseled_stone_bricks")
    _bar_ew = {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}
    _bar_ns = {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}
    for x in range(-5870, -5853):
        wb.set_block(x, 43, 1839, "emerald_ore" if x % 2 == 0 else "obsidian")
        if x in (-5870, -5867, -5861, -5857, -5854):
            wb.set_block(x, 44, 1839, "obsidian")
            wb.set_block(x, 45, 1839, "iron_bars", **_bar_ew)
        else:
            wb.set_block(x, 44, 1839, "iron_bars", **_bar_ew)
            wb.set_block(x, 45, 1839, "iron_bars", **_bar_ew)
    wb.set_block(-5870, 44, 1840, "obsidian")
    wb.set_block(-5870, 45, 1840, "iron_bars", **_bar_ns)
    # Top Hoist Gantry I-Beams at Y=49 + yellow winch drum overhead
    for x in range(-5874, -5853):
        wb.set_block(x, 49, 1843, "obsidian")
        wb.set_block(x, 49, 1847, "obsidian")
    wb.fill(-5867, -5861, 48, 49, 1843, 1847, "yellow_terracotta")

    # OPEN SKELETAL WIRE-MESH CROOKED FREIGHT-LIFT CAGE suspended cleanly with 1-block gap from Z=1849 wall (Z=1841..1847!)
    for cy in range(30, 50):
        wb.set_block(-5869, cy, 1844, "terracotta")     # West steel guide rail anchored floor-to-ceiling
        wb.set_block(-5859, cy, 1844, "terracotta")     # East steel guide rail anchored floor-to-ceiling
    for cy in range(40, 49):
        wb.set_block(-5866, cy, 1843, "obsidian")       # Thick steel hoist cable NW
        wb.set_block(-5862, cy, 1845, "obsidian")       # Thick steel hoist cable SE
        wb.set_block(-5864, cy, 1844, "iron_bars", north="true", south="true", east="true", west="true", waterlogged="false")
    for x in range(-5868, -5859):
        y_off = 1 if x <= -5864 else 0
        for z in range(1841, 1848):
            on_x = x in (-5868, -5860)
            on_z = z in (1841, 1847)
            on_edge = on_x or on_z
            wb.set_block(x, 35 + y_off, z, "yellow_terracotta" if on_edge else "nether_bricks")
            if on_edge:
                wb.set_block(x, 40 + y_off, z, "emerald_ore" if (x in (-5868, -5860) and z in (1841, 1847)) else "yellow_terracotta")
            elif x == -5864 or z == 1844:
                wb.set_block(x, 40 + y_off, z, "obsidian")
            if on_edge:
                if on_x and on_z:
                    for y in range(36 + y_off, 40 + y_off):
                        wb.set_block(x, y, z, "obsidian")
                elif z == 1841 and -5865 <= x <= -5863:
                    pass
                else:
                    b_props = _bar_ew if on_z else _bar_ns
                    wb.set_block(x, 36 + y_off, z, "iron_bars", **b_props)
                    wb.set_block(x, 37 + y_off, z, "iron_bars", **b_props)
                    wb.set_block(x, 38 + y_off, z, "iron_bars", **b_props)
                    wb.set_block(x, 39 + y_off, z, "iron_bars", **b_props)
    # Glowing interior cage light + roof red emergency beacon!
    wb.put((-5864, 40, 1844), state("zcraft_decorations:deng_1", facing="south"))
    wb.put((-5864, 42, 1844), state("zcraft_decorations:sfz_jingdeng", facing="north"))
    # Grounded Hydraulic Freight-Lift Buffer Sump at shaft bottom Y=29..32 (NO lone lamp on bare floor!)
    wb.fill(-5868, -5860, 29, 29, 1841, 1848, "black_glazed_terracotta")
    for bx in (-5866, -5862):
        wb.set_block(bx, 30, 1844, "emerald_ore")
        wb.set_block(bx, 31, 1844, "obsidian")
        wb.set_block(bx, 32, 1844, "terracotta")
    wb.set_block(-5864, 30, 1848, "obsidian")
    wb.set_block(-5864, 31, 1848, "obsidian")
    wb.put((-5864, 32, 1848), state("zcraft_decorations:sfz_jingdeng", facing="north"))
    # Anchored ceiling/wall bracket lamps
    for lx, lz in ((-5864, 1836), (-5856, 1836), (-5872, 1836)):
        wb.set_block(lx, 49, lz, "obsidian")
        wb.set_block(lx, 49, 1835, "obsidian")
        wb.put((lx, 48, lz), state("zcraft_decorations:deng_1", facing="south"))
    wb.set_block(-5864, 35, 1835, "obsidian")
    wb.set_block(-5864, 35, 1836, "obsidian")
    wb.put((-5864, 34, 1836), state("zcraft_decorations:deng_1", facing="south"))

    # WRAPAROUND IRON-RAILED SERVICE STAIRS with open_ceiling=True (ZERO floating stepped ceiling canopy!)
    build_enclosed_flight(
        wb, -5874, 43, 1841, "south", steps=7, width=3,
        going_down=True, headroom=5, smooth_soffit=True, open_ceiling=True, rail_right=True, lamp_every=0,
    )
    # Solid dark industrial stairwell cheek wall under the West stair flight (completely eliminates jagged teeth!)
    for i in range(7):
        ty = 43 - i
        tz = 1841 + i
        for y in range(36, ty):
            wb.set_block(-5871, y, tz, "obsidian" if y in (36, ty - 1) or i % 3 == 0 else "magenta_wool")
        for x in (-5874, -5873, -5872):
            wb.set_block(x, ty - 1, tz, "obsidian")
            wb.set_block(x, ty - 2, tz, "magenta_wool")
    # Solid structural foundation masonry underneath Mid-Shaft Pocket (Y=30..35, Z=1849..1855) — eliminates empty void!
    wb.fill(-5874, -5854, 30, 35, 1849, 1855, "magenta_wool")
    for x in range(-5874, -5853):
        for y in range(30, 36):
            wb.set_block(x, y, 1849, "obsidian" if y in (30, 35) or x % 5 == 0 else "terracotta")
    wb.add_wall_panel_bay((-5864, 32, 1849), "north", "gauges")

    # Mid-Shaft Filtration Pocket at Y=37 (enclosed cleanly ALL THE WAY UP to Y=49 -> ZERO empty flat roof shelf!)
    wb.fill(-5874, -5854, 36, 36, 1849, 1855, "pink_glazed_terracotta")
    wb.fill(-5874, -5854, 42, 49, 1849, 1855, "magenta_wool")  # Solid masonry all the way to ceiling Y=50!
    for x in range(-5874, -5853):
        for y in range(42, 50):
            wb.set_block(x, y, 1849, "obsidian" if y in (42, 48, 49) or x % 5 == 0 else ("terracotta" if y == 43 else "magenta_wool"))
    wb.add_wall_vent((-5864, 46, 1849), "north")
    wb.fill(-5873, -5855, 41, 41, 1850, 1854, "air")
    for x in range(-5871, -5856):
        wb.set_block(x, 37, 1849, "obsidian")
        wb.set_block(x, 38, 1849, "glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
        wb.set_block(x, 39, 1849, "glass_pane", east="true", west="true", north="false", south="false", waterlogged="false")
        wb.set_block(x, 40, 1849, "magenta_wool")
        wb.set_block(x, 41, 1849, "obsidian")
    for x in (-5874, -5873, -5872, -5856, -5855, -5854):
        wb.set_block(x, 36, 1848, "chiseled_stone_bricks")
    for lx in (-5869, -5864, -5859):
        wb.put((lx, 41, 1852), state("zcraft_decorations:deng_1", facing="south"))
    wb.add_wall_panel_bay((-5864, 38, 1856), "north", "gauges")
    wb.add_wall_vent((-5864, 40, 1856), "north")

    build_enclosed_flight(
        wb, -5856, 36, 1847, "north", steps=7, width=3,
        going_down=True, headroom=5, smooth_soffit=True, open_ceiling=True, rail_left=True, lamp_every=0,
    )
    # Clean solid cheek-wall underneath East stair flight too!
    for i in range(7):
        ty = 36 - i
        tz = 1847 - i
        for y in range(30, ty):
            wb.set_block(-5857, y, tz, "obsidian" if y in (30, ty - 1) or i % 3 == 0 else "magenta_wool")
    # Bottom Level II landing around shaft (Z=1835..1840) + connected iron_bars fence around hydraulic buffer sump!
    wb.fill(-5874, -5854, 29, 29, 1835, 1840, "smooth_stone")
    for x in range(-5869, -5859):
        wb.set_block(x, 30, 1840, "iron_bars", **_bar_ew)
        wb.set_block(x, 31, 1840, "iron_bars", **_bar_ew)
    for z in range(1840, 1849):
        wb.set_block(-5870, 30, z, "iron_bars", **_bar_ns)
        wb.set_block(-5870, 31, z, "iron_bars", **_bar_ns)
        wb.set_block(-5858, 30, z, "iron_bars", **_bar_ns)
        wb.set_block(-5858, 31, z, "iron_bars", **_bar_ns)

    carve_framed_doorway(wb, "z", 1834, 1, -5866, -5862, 44, height=3, hazard=True)

    # Flush One-Way Shortcut Vault Door on East wall of Lift Shaft Top Landing (-5853, 44, 1838)
    sx, sy, sz = SHORTCUT_DOOR_POS
    for z in (sz - 1, sz, sz + 1):
        for y in range(sy, sy + 4):
            wb.set_block(sx, y, z, "obsidian" if z in (sz - 1, sz + 1) or y >= sy + 2 else "redstone_ore")
    wb.set_block(sx, sy - 1, sz, "emerald_ore")
    wb.put((sx, sy, sz), state("raidpack:security_vault_door",
                               facing="west", half="lower", sealed="true", lock="granit_shortcut"), force=True)
    wb.put((sx, sy + 1, sz), state("raidpack:security_vault_door",
                                   facing="west", half="upper", sealed="true", lock="granit_shortcut"), force=True)

    # Continuous bunker_cables & 4 Level I Psi-Emitters
    wb.route_bunker_cable((-5869, 46, 1774), (-5869, 46, 1782), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5859, 46, 1774), (-5859, 46, 1782), mount="wall_east", require_min_len=5)
    wb.route_bunker_cable((-5876, 48, 1785), (-5876, 48, 1793), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5852, 48, 1785), (-5852, 48, 1793), mount="wall_east", require_min_len=5)
    wb.route_bunker_cable((-5904, 46, 1786), (-5904, 46, 1806), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5824, 47, 1786), (-5824, 47, 1806), mount="wall_east", require_min_len=5)
    wb.route_bunker_cable((-5870, 46, 1806), (-5870, 46, 1832), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5858, 46, 1806), (-5858, 46, 1812), mount="wall_east", require_min_len=5)

    place_cable_fed_emitter(wb, -5853, 45, 1802, "west", 50)
    place_cable_fed_emitter(wb, -5903, 45, 1796, "east", 48)
    place_cable_fed_emitter(wb, -5825, 45, 1796, "west", 49)
    place_cable_fed_emitter(wb, -5869, 45, 1820, "east", 49)


def furnish_level1(solver: LayoutSolver) -> None:
    """Rich, cohesive, diegetic Level I furnishing — zero empty bowling alleys and zero random crates!"""
    solver.reserve_corridor(-5866, -5862, 44, 1774, 1789, height=3, label="L1_airlock_kpp")
    solver.reserve_corridor(-5862, -5859, 44, 1789, 1804, height=3, label="L1_kpp_main_lane")
    solver.reserve_corridor(-5866, -5864, 44, 1803, 1838, height=3, label="L1_biogallery_spine")
    solver.reserve_corridor(-5874, -5854, 44, 1835, 1839, height=3, label="L1_lift_top_deck")
    solver.reserve_corridor(-5902, -5826, 44, 1795, 1797, height=3, label="L1_wing_cross")
    solver.reserve_corridor(-5873, -5855, 37, 1850, 1854, height=3, label="L1_mid_pocket_walk")

    # 1A. Airlock
    solver.place_against_wall("sfz_yiliaoxiangzi", "west", -5870, [1777, 1778], 44, role="Аптечка шлюза", group="Шлюз I")
    solver.place_against_wall("dian_xiang_6", "east", -5858, [1776, 1777], 44, role="Щит гермошлюза", group="Шлюз I")

    # 1B. Garrison KPP: Real security checkpoint! Inside booth: CRT + lamp on twin desks + luggage inspection counter!
    d_booth = solver.try_place_exact("sfz_zhuozi", (-5867, 44, 1791), "south", role="Пульт КПП", group="КПП I")
    if d_booth:
        solver.place_tabletop("sfz_taidengai", d_booth, dx=0, desired_front="south", group="КПП I")
    d_booth2 = solver.try_place_exact("sfz_zhuozi", (-5869, 44, 1792), "east", role="Стол мониторов КПП", group="КПП I")
    if d_booth2:
        solver.place_tabletop("sfz_diannao", d_booth2, dz=0, desired_front="east", group="КПП I")
    # Foreground inspection bench tucked neatly in North KPP (bags flush beside desk, NEVER floating alone in middle of floor!)
    d_kpp_n = solver.try_place_exact("sfz_zmzhuozi", (-5858, 44, 1787), "west", role="Стойка регистрации КПП", group="КПП I")
    if d_kpp_n:
        solver.place_tabletop("sfz_taidengai", d_kpp_n, dz=0, desired_front="west", group="КПП I")
        solver.place_tabletop("sfz_laoshishouyinji", d_kpp_n, dz=-1, desired_front="west", group="КПП I")
    solver.try_place_exact("sfz_xlx_1", (-5858, 44, 1785), "west", require_front_clear=False, role="Багаж у стойки досмотра", group="КПП I")
    solver.try_place_exact("sfz_heisebeibao", (-5875, 44, 1788), "east", require_front_clear=False, role="Рюкзак у шкафчиков КПП", group="КПП I")
    # Checkpoint bag-drop & inspection counter east of lane + lockers + duty desk (flush -> 0 pinch at -5852!)
    d_kpp = solver.place_against_wall("sfz_zmzhuozi", "east", -5851, [1790, 1789], 44, role="Стол досмотра КПП", group="КПП I")
    if d_kpp:
        solver.place_tabletop("sfz_laoshishouyinji", d_kpp, dz=0, desired_front="west", group="КПП I")
        solver.place_tabletop("sfz_taidengai", d_kpp, dz=-1, desired_front="west", group="КПП I")
    solver.place_against_wall("tie_gui_1", "east", -5851, [1787], 44, role="Шкаф КПП СВ", group="КПП I")
    solver.place_wall_row(["tie_gui_1", "tie_gui_2", "sfz_yiliaoxiangzi"],
                          "west", -5877, 1786, 1793, 44, gap=1, role="Шкафчики сдачи вещей", group="КПП I")
    solver.place_against_wall("dian_xiang_6", "west", -5877, [1801, 1802], 44, role="Электрощит КПП", group="КПП I")
    # Cross-approach steel roadblock & tactical ammo box tucked cleanly behind the south sandbag breastwork!
    solver.try_place_exact("sfz_tieluzhang", (-5872, 44, 1798), "south", role="Заграждение КПП", group="КПП I")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5869, 44, 1799), "south", role="Боекомплект поста", group="КПП I")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5858, 44, 1799), "south", role="Боекомплект поста В", group="КПП I")
    solver.try_place_exact("sfz_daoxiadehongdengzi", (-5854, 44, 1791), "west", require_front_clear=False, group="КПП I")

    # 1C. Barracks (West Wing): Bunks, lockers, suitcases + CENTRAL GARRISON LOUNGE ISLAND breaking the bowling alley!
    for bx in (-5903, -5894, -5885):
        solver.try_place_exact("sfz_tiejiachuang", (bx, 44, 1786), "east", role="Койка кубрика", group="Казарма I")
    for lx in (-5899, -5890, -5880):
        solver.place_against_wall("tie_gui_1", "north", 1784, [lx, lx + 1], 44, role="Личный шкафчик", group="Казарма I")
    for bx in (-5903, -5894):
        solver.try_place_exact("sfz_tiejiachuang", (bx, 44, 1807), "north", role="Койка южная", group="Казарма I")
    solver.place_against_wall("tie_gui_2", "south", 1808, [-5899, -5898], 44, role="Шкафчик бойца", group="Казарма I")
    solver.place_against_wall("tie_gui_3", "south", 1808, [-5890, -5889], 44, role="Шкафчик личный", group="Казарма I")
    solver.try_place_exact("sfz_xlx_2", (-5901, 44, 1788), "south", require_front_clear=False, role="Чемодан бойца", group="Казарма I")
    solver.try_place_exact("sfz_heisebeibao", (-5892, 44, 1789), "south", require_front_clear=False, role="Вещмешок", group="Казарма I")
    solver.try_place_exact("sfz_lvsebeibao", (-5901, 44, 1804), "north", require_front_clear=False, role="Рюкзак под койкой", group="Казарма I")
    solver.try_place_exact("sfz_xlx_1", (-5881, 44, 1789), "west", require_front_clear=False, role="Чемодан дежурного", group="Казарма I")
    # CENTRAL GARRISON LOUNGE & BRIEFING ISLANDS (dense lived-in barracks hall — ZERO empty bowling alley!)
    d_bar1 = solver.try_place_exact("sfz_zmzhuozi", (-5889, 44, 1793), "south", role="Стол отдыха роты", group="Казарма I")
    if d_bar1:
        solver.place_tabletop("sfz_taidengai", d_bar1, dx=-1, desired_front="south", group="Казарма I")
        solver.place_tabletop("sfz_dianshi", d_bar1, dx=1, desired_front="south", group="Казарма I")
    solver.try_place_exact("sfz_dengzi", (-5889, 44, 1794), "north", require_front_clear=False, group="Казарма I")
    solver.try_place_exact("sfz_dengzi", (-5888, 44, 1792), "south", require_front_clear=False, group="Казарма I")
    d_bar3 = solver.try_place_exact("sfz_zhuozi", (-5897, 44, 1793), "south", role="Стол снаряжения роты", group="Казарма I")
    if d_bar3:
        solver.place_tabletop("sfz_laoshishouyinji", d_bar3, dx=0, desired_front="south", group="Казарма I")
    solver.try_place_exact("sfz_dengzi", (-5897, 44, 1794), "north", require_front_clear=False, group="Казарма I")
    solver.try_place_exact("sfz_xlx_2", (-5895, 44, 1793), "south", require_front_clear=False, group="Казарма I")
    d_bar2 = solver.try_place_exact("sfz_zhuozi", (-5883, 44, 1800), "north", role="Стол дежурного", group="Казарма I")
    if d_bar2:
        solver.place_tabletop("sfz_laoshishouyinji", d_bar2, dx=0, desired_front="north", group="Казарма I")
        solver.place_tabletop("sfz_taidengai", d_bar2, dx=1, desired_front="north", group="Казарма I")
    solver.try_place_exact("sfz_dengzi", (-5883, 44, 1801), "north", require_front_clear=False, group="Казарма I")
    solver.try_place_exact("sfz_daoxiadehongdengzi", (-5897, 44, 1798), "east", require_front_clear=False, group="Казарма I")
    d_bar4 = solver.try_place_exact("sfz_zmzhuozi", (-5898, 44, 1799), "north", role="Стол личного состава", group="Казарма I")
    if d_bar4:
        solver.place_tabletop("sfz_taidengai", d_bar4, dx=0, desired_front="north", group="Казарма I")
    solver.try_place_exact("sfz_dengzi", (-5898, 44, 1800), "north", require_front_clear=False, group="Казарма I")
    solver.place_against_wall("sfz_wenjiangui", "south", 1808, [-5880, -5879], 44, role="Документы роты", group="Казарма I")

    # 1D. Armory & Gunsmith Workshop (East Wing): Dense foreground workshop + cohesive ammo & bench islands!
    solver.place_against_wall("gong_zuo_tai_2", "north", 1784, [-5847, -5846], 44, role="Оружейный верстак С", group="КХО I")
    solver.place_against_wall("wu_zi_xiang_3", "north", 1784, [-5842, -5841], 44, role="Тумба оружейника", group="КХО I")
    # Foreground Workshop Twin Cleaning & Inspection Islands (fills 10x10m foreground completely!)
    d_arm1 = solver.try_place_exact("sfz_zmzhuozi", (-5845, 44, 1791), "south", role="Стол чистки стволов С", group="КХО I")
    if d_arm1:
        solver.place_tabletop("sfz_taidengai", d_arm1, dx=-1, desired_front="south", group="КХО I")
        solver.place_tabletop("sfz_gongjuxiang", d_arm1, dx=1, desired_front="south", group="КХО I")
    solver.try_place_exact("wu_zi_xiang_3", (-5841, 44, 1791), "west", role="Катящаяся тумба С", group="КХО I")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5847, 44, 1792), "east", role="Ящик патронов мастерской", group="КХО I")
    solver.try_place_exact("gong_zuo_tai_2", (-5845, 44, 1800), "north", role="Стол сборки стволов", group="КХО I")
    solver.try_place_exact("sfz_gongjuxiang", (-5841, 44, 1800), "north", role="Инструмент оружейника", group="КХО I")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5842, 44, 1803), "north", role="Цинки мастерской", group="КХО I")
    solver.try_place_exact("wu_zi_xiang_5", (-5847, 44, 1803), "east", role="Кейс спецприцелов", group="КХО I")
    solver.place_against_wall("sfz_qiangjiazi", "south", 1808, [-5846, -5845], 44, role="Стойка ремонта", group="КХО I")
    # East Vault behind mesh cage: orderly gun cabinets, rifle racks, corner safe + prominent pallet jack staging!
    solver.place_wall_row(["sfz_qiangguizi", "sfz_qiangguizi", "sfz_qiangjiazi"],
                          "north", 1784, -5835, -5825, 44, gap=1, role="Оружейный ряд С", group="КХО I")
    solver.place_wall_row(["sfz_qiangguizi", "sfz_qiangjiazi", "sfz_baoxiangui"],
                          "south", 1808, -5835, -5825, 44, gap=1, role="Оружейный ряд Ю", group="КХО I")
    solver.place_against_wall("sfz_yiliaoxiangzi", "east", -5823, [1788, 1789], 44, role="Аптечка КХО", group="КХО I")
    solver.place_against_wall("sfz_qiangguizi", "east", -5823, [1802, 1803], 44, role="Шкаф спецстволов", group="КХО I")
    # Prominent single cohesive staging pallet with hydraulic jack right inside the open vault gate!
    solver.try_place_exact("di_niu_1", (-5832, 44, 1799), "north", role="Рохля с паллетом", group="КХО I")
    solver.try_place_exact("sfz_duidiewuqimuxiang", (-5832, 44, 1791), "south", role="Штабель стволов", group="КХО I")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5829, 44, 1799), "west", role="Цинки выдачи", group="КХО I")

    # 1E. Arched Bio-Gallery: decontamination equipment & Filtration Pod interior
    solver.place_against_wall("sfz_csganranbiaozhi", "west", -5871, [1808], 45, role="Знак биоопасности", group="Био-галерея")
    solver.place_wall_row(["du_yao_tong_1", "sfz_ganranwuzhi", "dian_xiang_6"],
                          "west", -5871, 1809, 1830, 44, gap=4, role="Оборудование дезактивации", group="Био-галерея")
    # Prominent foreground yellow biohazard drums flush against east wall -5857 (ZERO 1-block pinch!)
    solver.try_place_exact("du_yao_tong_1", (-5858, 44, 1810), "west", require_front_clear=False, role="Жёлтый бак дезактивации", group="Био-галерея")
    solver.try_place_exact("sfz_ganranwuzhi", (-5858, 44, 1811), "west", require_front_clear=False, role="Биоконтейнер пробы", group="Био-галерея")
    solver.try_place_exact("du_yao_tong_1", (-5867, 44, 1808), "east", require_front_clear=False, role="Бак дезактивации С", group="Био-галерея")
    solver.try_place_exact("sfz_dakaideyiliaoxiang", (-5861, 44, 1808), "west", require_front_clear=False, role="Аптечка дезпоста", group="Био-галерея")
    solver.place_wall_row(["sfz_ganranwuzhi", "du_yao_tong_1", "sfz_yiliaoxiangzi"],
                          "east", -5857, 1824, 1832, 44, gap=2, role="Посты химконтроля", group="Био-галерея")
    solver.place_against_wall("sfz_yiliaoxiangzi", "east", -5848, [1817, 1818], 44, role="Медкомплект кармана", group="Карман I")
    solver.place_against_wall("yao_xiang_4", "east", -5848, [1821, 1820], 44, role="Приборный шкаф кармана", group="Карман I")
    # Mobile Hazmat & Decontamination Spill Island off-center at Z=1817 (eliminates 8x8m EMPTY_CENTER_HALL at -5863, 44, 1817!)
    solver.try_place_exact("sfz_shitouluzhang", (-5862, 44, 1817), "north", require_front_clear=False, role="Пост биоконтроля галереи", group="Био-галерея")
    solver.try_place_exact("du_yao_tong_1", (-5861, 44, 1818), "west", require_front_clear=False, role="Бак химзащиты центр", group="Био-галерея")
    solver.try_place_exact("sfz_ganranwuzhi", (-5862, 44, 1819), "north", require_front_clear=False, role="Биоящик центр", group="Био-галерея")
    solver.try_place_exact("du_yao_tong_1", (-5867, 44, 1829), "east", require_front_clear=False, role="Бак дезактивации Ю", group="Био-галерея")
    solver.try_place_exact("sfz_ganranwuzhi", (-5860, 44, 1829), "west", require_front_clear=False, role="Контейнер проб Ю", group="Био-галерея")

    # 1F. Freight-Lift Mid-Shaft Filtration Pocket (Y=37)
    solver.place_against_wall("sfz_yiliaoxiangzi", "south", 1856, [-5868, -5867], 37, role="Аптечка шахты", group="Шахта лифта")
    solver.place_against_wall("dian_xiang_6", "south", 1856, [-5860, -5859], 37, role="Пульт лифта", group="Шахта лифта")

    # Abundant narrative evacuation traces across ALL Level I rooms (KPP, Barracks, Armory, Bio-Gallery)
    traces = [
        (-5865, 44, 1778, "sfz_wenjian_33"), (-5862, 44, 1780, "sfz_laji_4"),
        (-5865, 44, 1787, "sfz_wenjian_33"), (-5861, 44, 1791, "sfz_wenjian_36"),
        (-5871, 44, 1796, "sfz_dishangxueye"), (-5858, 44, 1796, "sfz_laji_4"),
        (-5867, 44, 1801, "sfz_dishangxueye_2"), (-5855, 44, 1794, "sfz_wenjian_35"),
        (-5863, 44, 1795, "sfz_sanluodebaozhi"), (-5873, 44, 1790, "sfz_laji_5"),
        (-5897, 44, 1795, "sfz_dimiandeyifu"), (-5889, 44, 1798, "sfz_sanluodebaozhi"),
        (-5882, 44, 1793, "sfz_laji_4"), (-5892, 44, 1802, "sfz_wenjian_33"),
        (-5886, 44, 1796, "sfz_laji_5"), (-5900, 44, 1796, "sfz_sanluodebaozhi"),
        (-5845, 44, 1789, "sfz_laji_5"), (-5841, 44, 1803, "sfz_laji_4"),
        (-5845, 44, 1796, "sfz_wenjian_36"), (-5831, 44, 1793, "sfz_wenjian_33"),
        (-5835, 44, 1798, "sfz_laji_4"), (-5828, 44, 1795, "sfz_laji_5"),
        (-5867, 44, 1816, "sfz_dakaideyiliaoxiang"), (-5861, 44, 1822, "sfz_dishangxueye_2"),
        (-5867, 44, 1824, "sfz_sanluoyaopin"), (-5860, 44, 1831, "sfz_laji_4"),
        (-5864, 44, 1811, "sfz_sanluoyaopin_2"), (-5863, 44, 1827, "sfz_dishangxueye"),
    ]
    for tx, ty, tz, pid in traces:
        solver.try_place_exact(pid, (tx, ty, tz), "north", require_front_clear=False, role="След эвакуации", group="Атмосфера I")
