"""Level II ("Наука и Расчёт", Y=26..36) + Inclined Octagonal Cable-Drift II -> III (Pass 2).

Fixes every Pass 1 finding:
  - 100% eliminated noisy `black_concrete` zebra -> replaced with clean matte `obsidian`, `magenta_wool`,
    `nether_bricks`, `terracotta`, and `green_terracotta`.
  - Bio-Theater Upper Observation Gallery: replaced opaque `purple_wool` with 100% crystal-clear
    `cyan_stained_glass_pane` (plus open railed viewing bay!) + long observation desks/consoles/lamps
    facing the glass so players clearly LOOK DOWN 4m into the breached cryo-cells & gurneys!
  - Bio-Theater Lower Floor: richer surgical/diagnostic clusters (2 procedure bays, hanging surgical
    lamps, cables connecting breached cells to central beacon columns, spilled medical supplies).
  - Server Canyon: dark matte `obsidian`/`magenta_wool` tech ceiling with DENSE visible overhead
    `raidpack:bunker_cable` trays + vertical cable drops into racks, replaced flat blue wall patch with
    ribbed `magenta_wool`/`green_terracotta` + embedded Soviet analog instrument panels, built a TRUE
    dense Warm CRT Engineer Nook (L-desk, CRT terminals, warm lamp, red tool chest, stepladder, cases)!
  - North Psi-Hub: eliminated barcode ceiling stripes -> muted concrete/steel vault + horseshoe
    central Psi-Control desk island!
  - Inclined Octagonal Cable-Drift II -> III: added continuous armored wall cables, steel pipes,
    side handrail, red emergency turn beacons, and eliminated bottom step wall collision (`X=-5862`)!
"""
from __future__ import annotations

from arch_kit import StudioWorkbench
from dress_agroprom import state
from layout_solver import LayoutSolver
import vignettes

from .common import (
    build_enclosed_flight,
    carve_arched_tube,
    carve_framed_doorway,
    paint_damp_patch,
    place_cable_fed_emitter,
)


def build_level2_shell(wb: StudioWorkbench) -> None:
    # =========================================================================
    # 2A. LEVEL II DESCENT VESTIBULE (X -5877..-5851, Z 1824..1834, Y 30..35)
    # =========================================================================
    wb.fill(-5876, -5852, 30, 34, 1825, 1833, "air")
    wb.fill(-5877, -5851, 29, 29, 1824, 1834, "smooth_stone")
    wb.fill(-5877, -5851, 35, 35, 1824, 1834, "purple_glazed_terracotta")
    for x in range(-5877, -5850):
        for z in range(1824, 1835):
            if x not in (-5877, -5851) and z not in (1824, 1834):
                continue
            for y in range(30, 35):
                mat = "magenta_wool" if y == 30 else ("redstone_ore" if y == 31 else ("gray_wool" if y == 34 else "quartz_block"))
                wb.set_block(x, y, z, mat)
    for bz in (1827, 1831):
        wb.build_monolithic_beam(axis="x", cross_coord=bz, span_min=-5876, span_max=-5852, y_beam=34, depth=8, material="magenta_wool")
    for lx in (-5870, -5864, -5858):
        wb.set_block(lx, 35, 1829, "purple_glazed_terracotta")
        wb.put((lx, 34, 1829), state("zcraft_decorations:deng_1", facing="south"))
    # Directional control island facing shaft arrival
    for x in range(-5867, -5860):
        wb.set_block(x, 30, 1828, "obsidian")
        wb.set_block(x, 31, 1828, "white_glazed_terracotta" if x % 2 == 0 else "orange_glazed_terracotta", facing="south")
    for y in range(32, 35):
        wb.set_block(-5864, y, 1828, "terracotta")
    carve_framed_doorway(wb, "z", 1834, 1, -5867, -5861, 30, height=3, hazard=True)

    # SAFE POCKET #2: West Quarantine Med Booth (X -5886..-5877, Z 1828..1835, Y 30..34)
    wb.fill(-5885, -5878, 30, 33, 1829, 1834, "air")
    wb.fill(-5886, -5877, 29, 29, 1828, 1835, "pink_glazed_terracotta")
    wb.fill(-5886, -5877, 34, 34, 1828, 1835, "packed_ice")
    for x in range(-5886, -5876):
        for z in range(1828, 1836):
            if x not in (-5886, -5877) and z not in (1828, 1835):
                continue
            for y in range(30, 34):
                mat = "dark_prismarine" if y == 30 else ("prismarine_bricks" if y == 31 else "end_stone")
                wb.set_block(x, y, z, mat)
    carve_framed_doorway(wb, "x", -5877, 1, 1830, 1832, 30, height=3, hazard=True, chamfer=False)
    wb.set_block(-5877, 31, 1829, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.set_block(-5877, 32, 1829, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.add_wall_vent((-5886, 32, 1831), "east")
    wb.add_wall_panel_bay((-5886, 31, 1831), "east", "gauges")
    wb.put((-5882, 33, 1831), state("zcraft_decorations:deng_1", facing="east"))

    # =========================================================================
    # 2B. WEST WING: 9M TWO-STORY BIO-THEATER (X -5914..-5877, Z 1784..1827, Y 26..35!)
    # =========================================================================
    wb.fill(-5913, -5878, 26, 34, 1785, 1826, "air")
    wb.fill(-5914, -5877, 25, 25, 1784, 1827, "smooth_stone")
    wb.fill(-5913, -5886, 25, 25, 1785, 1826, "end_stone")
    wb.fill(-5914, -5877, 35, 35, 1784, 1827, "packed_ice")
    for x in range(-5914, -5876):
        for z in range(1784, 1828):
            if x not in (-5914, -5877) and z not in (1784, 1827):
                continue
            pil = (x in (-5914, -5877) and (z - 1784) % 7 == 0) or (z in (1784, 1827) and (x + 5914) % 7 == 0)
            for y in range(26, 35):
                if pil:
                    mat = "dark_prismarine" if y in (26, 30) else "gray_wool"
                elif y == 26:
                    mat = "dark_prismarine"
                elif y in (27, 28):
                    mat = "prismarine_bricks"
                elif y in (29, 30, 31, 32):
                    mat = "end_stone" if (x + y + z) % 9 != 0 else "white_concrete"
                else:
                    mat = "quartz_block"
                wb.set_block(x, y, z, mat)
    for bz in (1791, 1798, 1805, 1812, 1819):
        wb.build_monolithic_beam(axis="x", cross_coord=bz, span_min=-5913, span_max=-5878, y_beam=34, depth=9, material="gray_wool")
    # Overhead clinical lighting flush under solid ceiling (NO floating blocks on thin iron_bars!)
    for lz in (1794, 1808, 1822):
        for lx in (-5899, -5895, -5891):
            wb.set_block(lx, 35, lz, "packed_ice")
            wb.put((lx, 34, lz), state("zcraft_decorations:deng_1", facing="south"))

    # Restrained dark drainage channels (ZERO screaming orange_concrete!) + wet condensation patches
    for z in range(1787, 1825):
        wb.set_block(-5894, 25, z, "black_glazed_terracotta")
    for z in range(1789, 1823):
        wb.set_block(-5902, 25, z, "lime_terracotta")
    paint_damp_patch(wb, -5901, 1796, 26, 3, 4, "clay", salt=41)
    paint_damp_patch(wb, -5901, 1815, 26, 3, 4, "clay", salt=42)
    paint_damp_patch(wb, -5893, 1806, 26, 2, 4, "clay", salt=43)

    # UPPER HERMETIC OBSERVATION GALLERY (Safe Pocket #3): X -5885..-5877, Z 1785..1826, Y_floor=30!
    wb.fill(-5885, -5878, 26, 29, 1785, 1826, "dark_prismarine")
    for z in range(1786, 1826):
        wb.set_block(-5885, 27, z, "prismarine_bricks")
        wb.set_block(-5885, 28, z, "prismarine_bricks")
        wb.set_block(-5885, 29, z, "obsidian")
    wb.fill(-5885, -5878, 29, 29, 1785, 1826, "pink_glazed_terracotta")
    # 100% CRYSTAL-CLEAR PANORAMIC OBSERVATION WINDOW with LOW half-height FramedBlocks sill (lets player look STEEP DOWN into Bio-Theater!)
    for z in range(1789, 1823):
        # 8/16 (0.5m) beveled concrete sill gives sweeping downward sightline into cryo-cells & gurneys while staying safe!
        wb.put_collapsible((-5885, 30, z), "dark_prismarine", "up", (8, 8, 8, 8))
        wb.set_block(-5885, 34, z, "gray_wool")
        if z % 8 == 0:
            wb.set_block(-5885, 30, z, "obsidian")
            wb.set_block(-5885, 31, z, "obsidian")
            wb.set_block(-5885, 32, z, "obsidian")
            wb.set_block(-5885, 33, z, "obsidian")
        elif z in (1809, 1810):
            # Single deliberately shattered pane with jagged top glass & bent steel crossbar (NOT missing blocks!)
            wb.set_block(-5885, 31, z, "iron_bars")
            wb.set_block(-5885, 32, z, "air")
            wb.set_block(-5885, 33, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
        else:
            wb.set_block(-5885, 31, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
            wb.set_block(-5885, 32, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
            wb.set_block(-5885, 33, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    for lz in (1794, 1806, 1818):
        wb.set_block(-5881, 35, lz, "packed_ice")
        wb.put((-5881, 34, lz), state("zcraft_decorations:deng_1", facing="south"))
    wb.add_wall_vent((-5877, 32, 1806), "west")
    wb.add_wall_panel_bay((-5877, 31, 1806), "west", "gauges")

    # TWO OPEN STEEL STAIRCASES CONNECTING UPPER GALLERY (Y=30) <-> SUNKEN BIO-THEATER FLOOR (Y=26) (open_ceiling=True -> ZERO floating stair canopy!)
    build_enclosed_flight(
        wb, -5886, 29, 1824, "west", steps=4, width=3,
        going_down=True, headroom=4, smooth_soffit=True, open_ceiling=True, rail_left=True, rail_right=False, lamp_every=0,
    )
    for z in (1823, 1824, 1825, 1826):
        for y in range(30, 34):
            wb.set_block(-5885, y, z, "air")
    wb.set_block(-5885, 30, 1823, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.set_block(-5885, 31, 1823, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")

    build_enclosed_flight(
        wb, -5886, 29, 1785, "west", steps=4, width=3,
        going_down=True, headroom=4, smooth_soffit=True, open_ceiling=True, rail_left=False, rail_right=True, lamp_every=0,
    )
    for z in (1785, 1786, 1787, 1788):
        for y in range(30, 34):
            wb.set_block(-5885, y, z, "air")
    wb.set_block(-5885, 30, 1788, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.set_block(-5885, 31, 1788, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")

    # 4 TALL BREACHED BIO-CONTAINMENT CELLS along West wall (solid cryo-manifold backing -> 0 pinch behind capsules + clear glass_pane!)
    # Close tiny 2-block south utility gap (Z=1825..1826 behind cell 4) as solid cryo-compressor housing!
    wb.fill(-5913, -5906, 26, 32, 1825, 1826, "dark_prismarine")
    wb.fill(-5906, -5906, 27, 30, 1825, 1826, "cyan_terracotta")
    for idx, cz0 in enumerate((1788, 1798, 1808, 1818)):
        cz1 = cz0 + 6
        mid_z = cz0 + 3
        # Solid cryo-refrigeration manifold backing along X=-5913..-5912 inside every cell (0 pinch!)
        wb.fill(-5913, -5912, 26, 31, cz0 + 1, cz1 - 1, "dark_prismarine")
        for z in range(cz0 + 1, cz1):
            wb.set_block(-5912, 27, z, "cyan_terracotta" if z % 2 == 0 else "prismarine_bricks")
            wb.set_block(-5912, 28, z, "white_glazed_terracotta" if z == mid_z else "cyan_terracotta",
                         **({"facing": "east"} if z == mid_z else {}))
            wb.set_block(-5912, 29, z, "cyan_terracotta")
            wb.set_block(-5912, 30, z, "obsidian")
        for z in (cz0, cz1):
            for x in range(-5913, -5905):
                for y in range(26, 33):
                    wb.set_block(x, y, z, "obsidian" if x == -5906 or y == 32 else ("dark_prismarine" if y == 26 else "prismarine_bricks"))
        wb.fill(-5913, -5906, 32, 32, cz0, cz1, "gray_wool")
        # UNMISTAKABLE 3x3x5m VERTICAL GLASS WATER-FILLED CRYO-CHAMBER TANKS RIGHT AT THE FRONT OF EVERY BAY (X=-5910..-5908)!
        # Cells 0, 1, 3: intact/cracked illuminated water-filled glass cryo-cylinders; Cell 2 (idx==2): violently breached & flooded out!
        for tx in range(-5910, -5907):
            for tz in range(mid_z - 1, mid_z + 2):
                wb.set_block(tx, 25, tz, "obsidian")
                wb.set_block(tx, 26, tz, "emerald_ore" if (tx == -5908 and tz == mid_z) else "obsidian")
                wb.set_block(tx, 31, tz, "obsidian")
        wb.set_block(-5909, 32, mid_z, "cyan_terracotta")
        if idx != 2:
            # Intact glowing water-filled glass cryo-tank!
            for y in range(27, 31):
                for tx in range(-5910, -5907):
                    for tz in range(mid_z - 1, mid_z + 2):
                        if tx == -5909 and tz == mid_z:
                            wb.set_block(tx, y, tz, "prismarine_bricks" if y in (27, 30) else "water",
                                         **({} if y in (27, 30) else {"level": "0"}))
                        elif tx in (-5910, -5908) and tz in (mid_z - 1, mid_z + 1):
                            wb.set_block(tx, y, tz, "cyan_terracotta" if y in (27, 30) else "iron_bars")
                        else:
                            wb.set_block(tx, y, tz, "glass")
            # Bright spotlight directly inside top cap illuminating the glass water tank!
            wb.set_block(-5908, 32, mid_z, "gray_wool")
            wb.put((-5907, 31, mid_z), state("zcraft_decorations:deng_1", facing="east"))
        else:
            # BREACHED CRYO-TANK (#3): glass shattered wide open on East, bent bars, flooded spill trough right onto main hall floor!
            for y in range(27, 31):
                wb.set_block(-5910, y, mid_z - 1, "obsidian")
                wb.set_block(-5910, y, mid_z + 1, "obsidian")
                wb.set_block(-5910, y, mid_z, "glass")
                wb.set_block(-5909, y, mid_z - 1, "glass" if y in (27, 30) else "iron_bars")
                wb.set_block(-5909, y, mid_z + 1, "glass" if y in (27, 30) else "iron_bars")
            wb.set_block(-5909, 27, mid_z, "water", level="0")
            # Flooded breach puddle spilling visibly out into main Bio-Theater aisle (X=-5908..-5903, Z=mid_z-1..mid_z+1)!
            for wx in range(-5908, -5902):
                for wz in (mid_z - 1, mid_z, mid_z + 1):
                    if not (wx == -5903 and wz in (mid_z - 1, mid_z + 1)):
                        wb.set_block(wx, 24, wz, "prismarine_bricks")
                        wb.set_block(wx, 25, wz, "water", level="0")
            wb.put((-5907, 31, mid_z), state("zcraft_decorations:deng_1", facing="east"))
        # Solid overhead conduit duct at Y=33 + continuous bunker_cable at Y=32 bridging cell to central beacon column!
        wb.fill(-5905, -5898, 33, 33, mid_z, mid_z, "gray_wool")
        wb.route_bunker_cable((-5905, 32, mid_z), (-5898, 32, mid_z), mount="ceiling", require_min_len=3)
        # Open framed bay portal with connected side glass_pane & top red alarm beacon so the glass tanks SHINE clearly into POV #2!
        for z in range(cz0 + 1, cz1):
            wb.set_block(-5906, 25, z, "emerald_ore" if idx != 2 else "water", **({} if idx != 2 else {"level": "0"}))
            wb.set_block(-5906, 31, z, "obsidian")
            if z in (cz0 + 1, cz1 - 1):
                wb.set_block(-5906, 26, z, "dark_prismarine")
                wb.set_block(-5906, 27, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                wb.set_block(-5906, 28, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                wb.set_block(-5906, 29, z, "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
                wb.set_block(-5906, 30, z, "gray_wool")
        wb.put((-5906, 33, mid_z), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    # Central Bio-Containment Diagnostic Console Island at X=-5901, Z=1805..1807 (clean standalone console, NO floating iron_bars stick!)
    for z in (1805, 1806, 1807):
        wb.set_block(-5901, 26, z, "dark_prismarine")
        wb.set_block(-5901, 27, z, "white_glazed_terracotta" if z == 1806 else "orange_glazed_terracotta", facing="east")
    wb.put((-5901, 28, 1805), state("zcraft_decorations:sfz_taidengai", facing="east"))
    wb.put((-5901, 28, 1807), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    # Clean matte-obsidian + prismarine diagnostic beacon columns (zero marble zebra!)
    for cz in (1800, 1814):
        for y in range(26, 35):
            wb.set_block(-5897, y, cz, "obsidian" if y in (26, 34) else ("dark_prismarine" if y == 27 else "gray_wool"))
        wb.set_block(-5896, 26, cz, "dark_prismarine")
        wb.set_block(-5896, 27, cz, "white_glazed_terracotta", facing="east")
    wb.put((-5896, 28, 1800), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    wb.put((-5896, 28, 1814), state("zcraft_decorations:sfz_jingdeng", facing="east"))

    carve_framed_doorway(wb, "x", -5877, 1, 1824, 1826, 30, height=3, hazard=True)
    carve_framed_doorway(wb, "x", -5877, 1, 1785, 1787, 30, height=3, hazard=True)

    # =========================================================================
    # 2C. EAST WING: DARK MAINFRAME CANYON & ENGINEER NOOK (X -5851..-5818, Z 1784..1827, Y 30..36)
    # Fixed Pass 1 zebra ceiling, flat blue wall patch, missing cables & missing CRT nook!
    # =========================================================================
    wb.fill(-5850, -5819, 30, 35, 1785, 1826, "air")
    wb.fill(-5851, -5818, 29, 29, 1784, 1827, "dark_oak_planks")
    for z in range(1785, 1827):
        for x in (-5849, -5848, -5847, -5824, -5823, -5822, -5821):
            wb.set_block(x, 29, z, "brown_glazed_terracotta")
    wb.fill(-5851, -5818, 36, 36, 1784, 1827, "obsidian")  # Clean dark charcoal tech ceiling (NO zebra!)
    for x in range(-5851, -5817):
        for z in range(1784, 1828):
            if x not in (-5851, -5818) and z not in (1784, 1827):
                continue
            pil = (x in (-5851, -5818) and (z - 1784) % 6 == 0) or (z in (1784, 1827) and (x + 5851) % 6 == 0)
            for y in range(30, 36):
                if pil:
                    mat = "obsidian" if y in (30, 35) else "terracotta"
                elif y == 30:
                    mat = "obsidian"
                elif y in (31, 32):
                    mat = "magenta_wool"        # Dark 2x2 technical machine-room wall panels (NO flat bright blue!)
                elif y == 33:
                    mat = "green_terracotta"    # Dark military ribbed panel trim
                elif y == 34:
                    mat = "gray_wool"           # 100% solid matte dark concrete/steel upper frieze (NOT non-solid snow!)
                else:
                    mat = "obsidian"            # Solid dark steel top plate backing all ceiling beam haunches!
                wb.set_block(x, y, z, mat)
    # Embed real Soviet analog schematic/instrument boards into the East Engineer Wall (replaces blank blue rectangle!)
    for ez in range(1800, 1817):
        if ez % 4 != 0:
            wb.set_block(-5818, 32, ez, "orange_glazed_terracotta" if ez % 2 == 0 else "hay_block",
                         **({"facing": "west"} if ez % 2 == 0 else {}))
            wb.set_block(-5818, 33, ez, "light_gray_glazed_terracotta" if ez % 3 == 0 else "white_glazed_terracotta", facing="west")
    # Clean matte obsidian ceiling beams at Y=35
    for bz in (1790, 1798, 1806, 1814, 1822):
        wb.build_monolithic_beam(axis="x", cross_coord=bz, span_min=-5850, span_max=-5819, y_beam=35, depth=8, material="obsidian")
    # DENSE VISIBLE OVERHEAD BUNKER_CABLE TRAYS AT Y=34 (suspended under cable ducts & beams — visible in POV!)
    for cx in (-5847, -5841, -5835, -5829, -5823):
        wb.fill(cx, cx, 35, 35, 1786, 1825, "magenta_wool")  # Backing duct for ceiling cable tray!
        wb.route_bunker_cable((cx, 34, 1786), (cx, 34, 1825), mount="ceiling", require_min_len=5)
    # Sparse dramatic lighting
    for lx, lz in ((-5848, 1794), (-5848, 1818), (-5836, 1806), (-5822, 1802), (-5822, 1814)):
        wb.set_block(lx, 36, lz, "obsidian")
        wb.put((lx, 35, lz), state("zcraft_decorations:deng_1", facing="south"))

    # 4 TOWERING FLOOR-TO-CEILING SOVIET MAINFRAME ROWS (clean obsidian/terracotta frames + glowing analog faces!)
    for rx, rfac in ((-5844, "east"), (-5838, "west"), (-5833, "east"), (-5827, "west")):
        for z_seg in (range(1790, 1797), range(1800, 1808), range(1811, 1819), range(1821, 1825)):
            for z in z_seg:
                wb.set_block(rx, 30, z, "obsidian")
                wb.set_block(rx, 31, z, "light_gray_glazed_terracotta" if z % 3 == 0 else "orange_glazed_terracotta", facing=rfac)
                wb.set_block(rx, 32, z, "hay_block" if z % 2 == 0 else "orange_glazed_terracotta", **({} if z % 2 == 0 else {"facing": rfac}))
                wb.set_block(rx, 33, z, "green_terracotta")
                wb.set_block(rx, 34, z, "obsidian")
                wb.set_block(rx, 35, z, "obsidian")
        # Vertical armored cable drop descending down end of every mainframe row!
        wb.route_bunker_cable((rx, 30, 1797), (rx, 34, 1797), mount="wall_north", require_min_len=3)
    # Overhead steel cross-cables bridging mainframe rows at Y=34
    for bz in (1793, 1804, 1815):
        for x in range(-5843, -5827):
            wb.set_block(x, 34, bz, "terracotta")

    carve_framed_doorway(wb, "x", -5851, 1, 1824, 1826, 30, height=3)
    carve_framed_doorway(wb, "x", -5851, 1, 1785, 1787, 30, height=3, hazard=True)

    # =========================================================================
    # 2D. NORTH PSI-HUB (X -5877..-5851, Z 1774..1788, Y 30..35 — muted vault, NO barcode flicker!)
    # =========================================================================
    carve_arched_tube(
        wb, -5877, -5851, 30, 35, 1774, 1788,
        axis="x", plinth="obsidian", wall_mat="magenta_wool",
        vault_mat="stone_bricks", rib_mat="obsidian", floor_mat="smooth_stone", rib_step=5,
    )
    carve_framed_doorway(wb, "x", -5877, 1, 1785, 1787, 30, height=3, hazard=True)
    carve_framed_doorway(wb, "x", -5851, 1, 1785, 1787, 30, height=3, hazard=True)
    # Horseshoe Central Psi-Control Desk Island (X -5868..-5860, Z 1779..1783)
    for x in range(-5868, -5859):
        wb.set_block(x, 30, 1780, "obsidian")
        wb.set_block(x, 31, 1780, "orange_glazed_terracotta" if x % 2 == 0 else "white_glazed_terracotta", facing="south")
    for z in (1781, 1782):
        wb.set_block(-5868, 30, z, "obsidian")
        wb.set_block(-5868, 31, z, "light_gray_glazed_terracotta", facing="east")
        wb.set_block(-5860, 30, z, "obsidian")
        wb.set_block(-5860, 31, z, "light_gray_glazed_terracotta", facing="west")
    wb.set_block(-5864, 32, 1780, "terracotta")
    wb.set_block(-5864, 33, 1780, "terracotta")
    wb.set_block(-5864, 34, 1780, "obsidian")
    for lx in (-5871, -5864, -5857):
        wb.set_block(lx, 35, 1783, "stone_bricks")
        wb.put((lx, 34, 1783), state("zcraft_decorations:deng_1", facing="east"))
    wb.route_bunker_cable((-5875, 33, 1787), (-5853, 33, 1787), mount="wall_south", require_min_len=5)

    # =========================================================================
    # 2E. INCLINED OCTAGONAL CABLE-DRIFT TUNNEL II -> III (Z 1758..1774, Y 30 -> 13 -> -4!)
    # Added real armored cables, conduits, handrail & red bottom beacon!
    # =========================================================================
    wb.fill(-5867, -5862, 30, 34, 1769, 1773, "air")
    wb.fill(-5868, -5861, 29, 29, 1768, 1774, "smooth_stone")
    wb.fill(-5868, -5861, 35, 35, 1768, 1774, "magenta_wool")
    for x in range(-5868, -5861):
        for z in range(1768, 1775):
            if x == -5868 or z in (1768, 1774):
                for y in range(30, 35):
                    wb.set_block(x, y, z, "obsidian" if y == 30 else ("redstone_ore" if y == 31 else "magenta_wool"))
    carve_framed_doorway(wb, "z", 1774, 1, -5866, -5863, 30, height=3, hazard=True)
    wb.put((-5864, 34, 1771), state("zcraft_decorations:deng_1", facing="east"))

    # Flight 1 (Eastward, octagonal cable-drift with headroom=6 -> cascading raidpack:bunker_cable trays + recessed handrails!)
    build_enclosed_flight(
        wb, -5861, 29, 1769, "east", steps=17, width=3,
        going_down=True, headroom=6, octagonal_cove=True, add_cables=True, lamp_every=4,
    )

    # Mid-Drift Pressurized Decompression Alcove (Safe Pocket #4, Y=13..18, X -5844..-5836, Z 1759..1772)
    wb.fill(-5843, -5837, 13, 17, 1760, 1771, "air")
    wb.fill(-5844, -5836, 12, 12, 1759, 1772, "pink_glazed_terracotta")
    wb.fill(-5844, -5836, 18, 18, 1759, 1772, "packed_ice")
    for x in range(-5844, -5835):
        for z in range(1759, 1773):
            if x not in (-5844, -5836) and z not in (1759, 1772):
                continue
            for y in range(13, 18):
                mat = "dark_prismarine" if y == 13 else ("prismarine_bricks" if y == 14 else "end_stone")
                wb.set_block(x, y, z, mat)
    carve_framed_doorway(wb, "x", -5844, 1, 1769, 1771, 13, height=4, hazard=True, chamfer=False)
    carve_framed_doorway(wb, "x", -5844, 1, 1761, 1763, 13, height=4, hazard=True, chamfer=False)
    for y in range(13, 18):
        wb.set_block(-5840, y, 1766, "dark_prismarine" if y == 13 else "chiseled_quartz_block")
    wb.set_block(-5839, 13, 1766, "dark_prismarine")
    wb.set_block(-5839, 14, 1766, "white_glazed_terracotta", facing="east")
    wb.put((-5839, 15, 1766), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    wb.add_wall_vent((-5836, 16, 1766), "west")
    for lz in (1762, 1769):
        wb.put((-5840, 17, lz), state("zcraft_decorations:deng_1", facing="west"))
    # Bright threshold lights & glowing turquoise chamber visible straight down Flight 1 (eliminates black void!)
    wb.put((-5843, 17, 1770), state("zcraft_decorations:deng_1", facing="west"))
    wb.set_block(-5844, 17, 1770, "obsidian")
    wb.put((-5844, 16, 1770), state("zcraft_decorations:deng_1", facing="west"))
    wb.set_block(-5837, 13, 1770, "obsidian")
    wb.put((-5837, 14, 1770), state("zcraft_decorations:sfz_jingdeng", facing="west"))
    # Real continuous overhead raidpack:bunker_cable trays at Drift Top Landing & Mid-Drift Pocket!
    wb.route_bunker_cable((-5867, 34, 1769), (-5862, 34, 1769), mount="wall_north", require_min_len=3)
    wb.route_bunker_cable((-5867, 34, 1773), (-5862, 34, 1773), mount="wall_south", require_min_len=3)
    wb.route_bunker_cable((-5837, 16, 1760), (-5837, 16, 1771), mount="wall_east", require_min_len=5)

    # Flight 2 (Westward, octagonal cable-drift with headroom=6 -> cascading raidpack:bunker_cable trays + recessed handrails!)
    build_enclosed_flight(
        wb, -5845, 12, 1761, "west", steps=17, width=3,
        going_down=True, headroom=6, octagonal_cove=True, add_cables=True, lamp_every=4,
    )

    # Continuous side wall cables & 4 Level II Psi-Emitters
    wb.route_bunker_cable((-5913, 33, 1787), (-5913, 33, 1824), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5819, 34, 1787), (-5819, 34, 1824), mount="wall_east", require_min_len=5)

    place_cable_fed_emitter(wb, -5903, 27, 1790, "south", 35)
    place_cable_fed_emitter(wb, -5903, 27, 1822, "north", 35)
    place_cable_fed_emitter(wb, -5820, 31, 1792, "west", 36)
    place_cable_fed_emitter(wb, -5820, 31, 1820, "west", 36)


def furnish_level2(solver: LayoutSolver) -> None:
    """Strictly thematic Level II furnishing — Bio-Theater observation consoles + Dense CRT Engineer Nook!"""
    solver.reserve_corridor(-5868, -5860, 30, 1825, 1834, height=3, label="L2_vestibule")
    solver.reserve_corridor(-5882, -5879, 30, 1785, 1826, height=3, label="L2_bio_gallery_walk")
    solver.reserve_corridor(-5890, -5887, 26, 1785, 1826, height=3, label="L2_bio_east_aisle")
    solver.reserve_corridor(-5904, -5902, 26, 1787, 1824, height=3, label="L2_bio_cell_front")
    solver.reserve_corridor(-5850, -5846, 30, 1785, 1826, height=3, label="L2_srv_west_lane")
    solver.reserve_corridor(-5826, -5823, 30, 1786, 1825, height=3, label="L2_srv_east_lane")
    solver.reserve_corridor(-5876, -5852, 30, 1784, 1787, height=3, label="L2_north_hub_cross")
    solver.reserve_corridor(-5866, -5863, 30, 1774, 1784, height=3, label="L2_drift_entry")
    solver.reserve_corridor(-5843, -5838, 13, 1760, 1771, height=3, label="L2_mid_drift_pocket")

    # 2A. Vestibule & Quarantine Med Pocket #2 (breaks up empty 9x9m west vestibule at -5872, 30, 1829!)
    solver.place_against_wall("dian_xiang_6", "north", 1824, [-5870, -5869], 30, role="Щит II яруса", group="Вестибюль II")
    solver.place_against_wall("sfz_yiliaoxiangzi", "north", 1824, [-5858, -5857], 30, role="Аптечка II яруса", group="Вестибюль II")
    d_vest = solver.try_place_exact("sfz_zhuozi", (-5872, 30, 1829), "east", role="Пост биоконтроля II", group="Вестибюль II")
    if d_vest:
        solver.place_tabletop("sfz_taidengai", d_vest, dz=0, desired_front="east", group="Вестибюль II")
    solver.try_place_exact("du_yao_tong_1", (-5874, 30, 1826), "south", require_front_clear=False, role="Бак вестибюля II", group="Вестибюль II")
    solver.try_place_exact("sfz_ganranwuzhi", (-5873, 30, 1832), "north", require_front_clear=False, role="Пробы вестибюля II", group="Вестибюль II")
    solver.try_place_exact("sfz_dengzi", (-5871, 30, 1829), "west", require_front_clear=False, group="Вестибюль II")
    # East Vestibule utility staging cart (breaks up 9x9m empty east vestibule at -5856, 30, 1829!)
    solver.try_place_exact("wu_zi_xiang_3", (-5856, 30, 1829), "west", role="Тележка ЗИП вестибюля II", group="Вестибюль II")
    solver.try_place_exact("sfz_yiliaoxiangzi", (-5855, 30, 1827), "west", require_front_clear=False, role="Аптечка восточного прохода", group="Вестибюль II")
    solver.try_place_exact("sfz_gongjuxiang", (-5856, 30, 1831), "north", require_front_clear=False, role="Ящик инструмента II", group="Вестибюль II")
    solver.try_place_exact("yi_hu_chuang_1", (-5883, 30, 1833), "east", role="Койка карантина", group="Медпункт II")
    solver.place_against_wall("sfz_yiliaoxiangzi", "west", -5886, [1829, 1830], 30, role="Медчемодан II", group="Медпункт II")
    solver.place_against_wall("sfz_yaojiazi", "north", 1828, [-5881, -5880], 30, role="Полка препаратов", group="Медпункт II")

    # 2B. West Wing — TWO-STORY BIO-THEATER:
    # Upper Clean Observation Gallery (Y=30): Consoles & terminals facing the CLEAR panoramic glass!
    d_obs1 = solver.try_place_exact("dian_nao_zhuo", (-5884, 30, 1796), "west", role="Терминал наблюдения С", group="Смотровая II")
    if d_obs1:
        solver.place_tabletop("sfz_taidengai", d_obs1, desired_front="west", group="Смотровая II")
    d_obs2 = solver.try_place_exact("sfz_zhuozi", (-5884, 30, 1806), "west", role="Пульт записи опытов", group="Смотровая II")
    if d_obs2:
        solver.place_tabletop("sfz_taidengai", d_obs2, desired_front="west", group="Смотровая II")
    solver.try_place_exact("sfz_dengzi", (-5883, 30, 1806), "west", require_front_clear=False, group="Смотровая II")
    d_obs3 = solver.try_place_exact("yao_xiang_4", (-5884, 30, 1815), "west", role="Приборная стойка окна", group="Смотровая II")
    solver.place_against_wall("sfz_yiliaoxiangzi", "east", -5877, [1802, 1803], 30, role="Медпост смотровой", group="Смотровая II")
    solver.place_against_wall("sfz_wenjiangui", "east", -5877, [1809, 1810], 30, role="Протоколы опытов", group="Смотровая II")
    solver.place_against_wall("sfz_baoxiangui", "east", -5877, [1816, 1817], 30, role="Сейф биоданных", group="Смотровая II")

    # Sunken Lower Bio-Theater Floor (Y=26): breached cryo-tank traces + dense medical/surgical islands (kills -5902, 26, 1816 empty patch!)
    for idx, cz0 in enumerate((1788, 1798, 1808, 1818)):
        mid_z = cz0 + 3
        blood_x = -5902 if idx == 2 else -5904
        solver.try_place_exact("sfz_dishangxueye_2" if idx % 2 == 0 else "sfz_dishangxueye", (blood_x, 26, mid_z), "east",
                               require_front_clear=False, role="След прорыва", group="Био-театр II")
    # Breached cryo-chamber spill cluster & specimen cart right at (-5902, 26, 1816) (eliminates 8x8m EMPTY_CENTER_HALL!)
    solver.try_place_exact("yao_xiang_2", (-5902, 26, 1816), "east", require_front_clear=False, role="Мобильный крио-анализатор", group="Био-театр II")
    solver.try_place_exact("sfz_ganranwuzhi", (-5901, 26, 1818), "north", require_front_clear=False, role="Контейнер биопроб", group="Био-театр II")
    solver.try_place_exact("sfz_diaozhen", (-5901, 26, 1815), "east", require_front_clear=False, group="Био-театр II")
    solver.try_place_exact("sfz_dakaideyiliaoxiang", (-5900, 26, 1817), "north", require_front_clear=False, group="Био-театр II")

    # Dense clinical procedure bays & analyzer islands along X=-5896..-5891!
    solver.try_place_exact("yi_liao_chuang", (-5895, 26, 1794), "east", role="Процедурная каталка С", group="Био-театр II")
    solver.try_place_exact("sfz_diaozhen", (-5895, 26, 1796), "east", require_front_clear=False, group="Био-театр II")
    solver.try_place_exact("yi_liao_gui_1", (-5892, 26, 1794), "west", role="Медицинская тумба С", group="Био-театр II")
    solver.try_place_exact("yao_xiang_1", (-5896, 26, 1804), "east", role="Диагностический стол", group="Био-театр II")
    solver.try_place_exact("yao_xiang_2", (-5896, 26, 1809), "east", role="Био-анализатор", group="Био-театр II")
    d_bio_mid = solver.try_place_exact("sfz_zhuozi", (-5892, 26, 1807), "west", role="Стол реагентов", group="Био-театр II")
    if d_bio_mid:
        solver.place_tabletop("sfz_taidengai", d_bio_mid, dz=0, desired_front="west", group="Био-театр II")
    solver.try_place_exact("yi_liao_chuang", (-5892, 26, 1811), "north", role="Процедурная каталка центр", group="Био-театр II")
    solver.try_place_exact("sfz_diaozhen", (-5891, 26, 1809), "west", require_front_clear=False, group="Био-театр II")
    solver.try_place_exact("yi_liao_chuang", (-5895, 26, 1819), "east", role="Процедурная каталка Ю", group="Био-театр II")
    solver.try_place_exact("sfz_diaozhen", (-5895, 26, 1821), "east", require_front_clear=False, group="Био-театр II")
    solver.try_place_exact("yi_liao_gui_2", (-5892, 26, 1819), "west", role="Тумба препаратов Ю", group="Био-театр II")
    solver.place_wall_row(["sfz_bingxiang", "yao_xiang_3", "sfz_yiliaoxiangzi", "sfz_yaojiazi"],
                          "north", 1784, -5912, -5892, 26, gap=2, role="Хранение биопроб С", group="Био-театр II")
    solver.place_wall_row(["yi_liao_gui_1", "yao_xiang_2", "sfz_yiliaoxiangzi", "du_yao_tong_1"],
                          "south", 1827, -5896, -5891, 26, gap=2, role="Медоборудование Ю", group="Био-театр II")
    solver.place_wall_row(["sfz_baoxiangui", "yi_liao_gui_2", "sfz_yiliaoxiangzi", "sfz_baoxiangui"],
                          "east", -5885, 1792, 1820, 26, gap=3, role="Сейфы и тумбы биолаба", group="Био-театр II")

    # 2C. East Wing — DARK SERVER CANYON + WARM CRT ENGINEER NOOK + LIVED-IN MAINTENANCE AISLES (0 pinch, 0 sterility!)
    d_eng1 = solver.place_against_wall("dian_nao_zhuo", "east", -5818, [1803, 1802], 30, role="Станция ЭЛТ-инженера", group="Серверная II")
    if d_eng1:
        solver.place_tabletop("sfz_taidengai", d_eng1, dz=0, desired_front="west", group="Серверная II")
    solver.try_place_exact("sfz_dengzi", (-5821, 30, 1803), "east", require_front_clear=False, group="Серверная II")
    # Flush 1-deep filing/instrument cluster at Z=1806..1813 (eliminates NARROW_PINCH at -5819, 30, 1806!)
    solver.place_against_wall("sfz_wenjiangui", "east", -5818, [1806], 30, role="Шкаф перфокарт", group="Серверная II")
    solver.place_against_wall("yao_xiang_4", "east", -5818, [1808], 30, role="Стойка осциллографа", group="Серверная II")
    solver.place_against_wall("wu_zi_xiang_3", "east", -5818, [1810], 30, role="Красная тумба инженера", group="Серверная II")
    solver.place_against_wall("wu_zi_xiang_5", "east", -5818, [1812], 30, role="Чёрный приборный кейс", group="Серверная II")
    d_eng3 = solver.place_against_wall("dian_nao_zhuo", "east", -5818, [1816, 1815], 30, role="Терминал спецсвязи", group="Серверная II")
    if d_eng3:
        solver.place_tabletop("sfz_taidengai", d_eng3, dz=0, desired_front="west", group="Серверная II")
    # Maintenance carts, stools & toolkits tucked inside mainframe aisles to break sterile repetition!
    solver.try_place_exact("ti_zi_1", (-5824, 30, 1808), "east", require_front_clear=False, role="Стремянка обслуживания стоек", group="Серверная II")
    solver.try_place_exact("wu_zi_xiang_3", (-5841, 30, 1804), "east", require_front_clear=False, role="Тележка ЗИП прохода З", group="Серверная II")
    solver.try_place_exact("sfz_daoxiadehongdengzi", (-5836, 30, 1815), "south", require_front_clear=False, role="Опрокинутый стул ЭВМ", group="Серверная II")
    solver.try_place_exact("sfz_gongjuxiang", (-5830, 30, 1802), "west", require_front_clear=False, role="Чемодан ремонтника", group="Серверная II")
    solver.try_place_exact("sfz_dengzi", (-5841, 30, 1816), "west", require_front_clear=False, role="Табурет оператора ЭВМ", group="Серверная II")
    # NE Server Canyon diagnostic cart (eliminates 8x8m EMPTY_CENTER_HALL at -5823, 30, 1796!)
    solver.try_place_exact("wu_zi_xiang_3", (-5823, 30, 1796), "west", require_front_clear=False, role="Тележка отладки ЭВМ СВ", group="Серверная II")
    solver.try_place_exact("sfz_dengzi", (-5824, 30, 1797), "east", require_front_clear=False, group="Серверная II")
    solver.try_place_exact("sfz_wenjian_33", (-5823, 30, 1798), "north", require_front_clear=False, group="Серверная II")
    vignettes.place_archive_wall(solver, "north", 1784, -5846, -5824, 30, count=6, with_safe=True, group="Архив ЭВМ II")
    solver.place_wall_row(["dian_xiang_1", "dian_xiang_6", "sfz_baoxiangui", "wu_zi_xiang_6", "dian_xiang_6"],
                          "west", -5851, 1791, 1821, 30, gap=2, role="Силовые шкафы ЭВМ", group="Серверная II")
    solver.place_wall_row(["sfz_wenjiangui", "sfz_baoxiangui", "sfz_gongjuxiang", "sfz_peijianxiang"],
                          "south", 1827, -5845, -5823, 30, gap=2, role="ЗИП и сейфы связи", group="Серверная II")

    # 2D. North Psi-Hub: chairs & warm lamps around the horseshoe Psi-Control Console + flanking switchboards!
    solver.try_place_exact("sfz_taidengai", (-5866, 32, 1780), "south", allow_tabletop=True, require_front_clear=False, group="Пси-перемычка II")
    solver.try_place_exact("sfz_taidengai", (-5862, 32, 1780), "south", allow_tabletop=True, require_front_clear=False, group="Пси-перемычка II")
    solver.try_place_exact("sfz_dengzi", (-5865, 30, 1782), "north", require_front_clear=False, group="Пси-перемычка II")
    solver.try_place_exact("sfz_daoxiadehongdengzi", (-5862, 30, 1782), "east", require_front_clear=False, group="Пси-перемычка II")
    solver.place_against_wall("dian_xiang_6", "north", 1774, [-5873, -5872], 30, role="Релейный щит З", group="Пси-перемычка II")
    solver.place_against_wall("dian_xiang_1", "north", 1774, [-5856, -5855], 30, role="Релейный щит В", group="Пси-перемычка II")
    solver.place_against_wall("sfz_yiliaoxiangzi", "south", 1788, [-5871, -5870], 30, role="Аптечка узла II", group="Пси-перемычка II")
    solver.place_against_wall("sfz_wenjiangui", "south", 1788, [-5858, -5857], 30, role="Журнал Пси-защиты", group="Пси-перемычка II")
    # Mid-Drift Pocket (Y=13)
    solver.place_against_wall("sfz_yiliaoxiangzi", "east", -5836, [1763, 1764], 13, role="Аптечка шлюза II-III", group="Шлюз II-III")
    d_mid = solver.place_against_wall("sfz_zhuozi", "east", -5836, [1768, 1769], 13, role="Стол дозиметрии II-III", group="Шлюз II-III")
    if d_mid:
        solver.place_tabletop("sfz_taidengai", d_mid, desired_front="west", group="Шлюз II-III")

    # Floor narrative traces
    traces = [
        (-5900, 26, 1793, "sfz_sanluoyaopin"), (-5892, 26, 1802, "sfz_dishangxueye"),
        (-5900, 26, 1812, "sfz_dishangxueye_2"), (-5891, 26, 1817, "sfz_sanluoyaopin_2"),
        (-5901, 26, 1823, "sfz_dakaideyiliaoxiang"), (-5893, 26, 1789, "sfz_laji_4"),
        (-5881, 30, 1811, "sfz_wenjian_33"), (-5881, 30, 1800, "sfz_wenjian_36"),
        (-5823, 30, 1804, "sfz_wenjian_33"), (-5823, 30, 1814, "sfz_wenjian_35"),
        (-5841, 30, 1798, "sfz_laji_5"), (-5836, 30, 1810, "sfz_dishangxueye"),
        (-5830, 30, 1820, "sfz_wenjian_36"), (-5847, 30, 1809, "sfz_laji_4"),
        (-5869, 30, 1780, "sfz_laji_4"), (-5858, 30, 1782, "sfz_dishangxueye"),
    ]
    for tx, ty, tz, pid in traces:
        solver.try_place_exact(pid, (tx, ty, tz), "north", require_front_clear=False, role="След катастрофы", group="Атмосфера II")
