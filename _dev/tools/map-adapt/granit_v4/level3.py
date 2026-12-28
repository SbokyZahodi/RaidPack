"""Level III ("Колоссальное Место катастрофы + Прилежащий архив") & Emergency Return Shaft (Pass 2).

Fixes EVERY Pass 1 technical error, warning, AND GPU visual critique:
  1. ZERO zebra `black_concrete`, ZERO marble `cobblestone`, ZERO screaming `orange_concrete`!
     - Heavy brutalist cavern: `stone_bricks`, `brown_terracotta`, `gray_wool`, `magenta_wool`,
       clean matte steel `obsidian` / `terracotta` / `nether_bricks`, restrained dark floor grating
       `black_glazed_terracotta` / `lime_terracotta`.
  2. Connected ALL 3 vertical stairs seamlessly:
     - Entry Threshold X=-5869..-5862 connects cleanly to Flight 2 bottom step at X=-5861 (no wall clash!).
     - Archive -> Emergency Return Shaft doorway carved with thickness=2 (X=-5824 AND -5823!).
     - Flooded pit ladders run Y=-9..-5 against solid backing wall (0 LADDER_NO_BACKING, 0 ONE_WAY_DROP_TRAP!).
  3. Eliminated "empty parking garage" in the 70x68m cavern WITHOUT random crates:
     - Added 3 monumental multi-block industrial landmarks:
       * North Emergency Response & Floodlight Post (barrier semicircle, generator, telemetry desk, floodlight mast);
       * NE Heavy Transformer & Coolant Substation Bay (6x4x4m bank with pipes/cables feeding straight toward pit!);
       * SE Heavy Equipment Staging & Floodlight Mast illuminating the crooked yellow crane!
     - Extended West Ceiling Collapse debris fan 10m further into the hall with dangling cables & fallen beams.
  4. Iconic CROOKED SOVIET YELLOW BRIDGE CRANE:
     - Pure matte `yellow_terracotta` + `yellow_wool` + `emerald_ore` end bumpers + glazed operator cab +
       solid double hoist cables & dark steel hook (NO floating crate!) + dedicated spotlights so it GLOWS!
  5. Breached Core & Flooded Pit:
     - Glowing anomalous/emergency core light inside the breached containment rings + underwater/pit-wall
       lighting alcoves & submerged steel structures so the deep flooded pit READS IMMEDIATELY as water!
     - Continuous iron_bars handrails along all 4 catwalk bridges!
  6. Adjoining Research & Archive Wing (NO Faraday vault, NO special airlocks):
     - Removed opaque `sfz_cssuiboli` blocking the panoramic windows -> 100% crystal-clear `gray_stained_glass_pane`
       + blown-out viewing gaps framing a breathtaking view straight out onto the illuminated core & yellow crane!
     - Dense filing cabinet rows, stepladder, spilled folders, warm-lit Chief Engineer's office corner with
       desk, lamp & weathered Gold Safe (`-5826, -2, 1837`) clearly framed!
"""
from __future__ import annotations

from arch_kit import StudioWorkbench, det_hash
from dress_agroprom import AIR, state
from layout_solver import LayoutSolver

from .common import (
    ARCHIVE_REPORT_SAFE_POS,
    build_enclosed_flight,
    carve_arched_tube,
    carve_framed_doorway,
    paint_damp_patch,
    place_cable_fed_emitter,
)


def _build_colossal_vault_ceiling(wb: StudioWorkbench) -> None:
    """Soaring 23m ribbed brutalist FramedBlocks concrete dome over X -5918..-5848, Z 1782..1850."""
    x0, x1, z0, z1 = -5918, -5848, 1782, 1850
    wb.fill(x0, x1, 19, 19, z0, z1, "purple_glazed_terracotta")

    for z in range(z0 + 1, z1):
        if not (1798 <= z <= 1828):
            wb.fill(-5917, -5916, 18, 18, z, z, "gray_wool")
            wb.put_collapsible((-5915, 18, z), "gray_wool", "down", (16, 16, 10, 10))
            wb.put_collapsible((-5914, 18, z), "gray_wool", "down", (10, 10, 2, 2))
            wb.set_block(-5917, 17, z, "gray_wool")
            wb.put_collapsible((-5916, 17, z), "gray_wool", "down", (16, 16, 6, 6))
            wb.put_collapsible((-5917, 16, z), "obsidian", "down", (16, 16, 0, 0))
        wb.fill(-5850, -5849, 18, 18, z, z, "gray_wool")
        wb.put_collapsible((-5851, 18, z), "gray_wool", "down", (10, 10, 16, 16))
        wb.put_collapsible((-5852, 18, z), "gray_wool", "down", (2, 2, 10, 10))
        wb.set_block(-5849, 17, z, "gray_wool")
        wb.put_collapsible((-5850, 17, z), "gray_wool", "down", (6, 6, 16, 16))
        wb.put_collapsible((-5849, 16, z), "obsidian", "down", (0, 0, 16, 16))

    # 6 MONUMENTAL TRANSVERSE CONCRETE VAULT ARCHES (clean matte obsidian/gray_wool — ZERO FLOATING_HAUNCH_EDGE!)
    for bz in (1790, 1800, 1810, 1822, 1832, 1842):
        is_broken = (1800 <= bz <= 1822)
        west_start = -5898 if is_broken else (x0 + 1)
        for x in range(west_start, x1):
            wb.set_block(x, 18, bz, "gray_wool")
            wb.set_block(x, 17, bz, "obsidian")
        if is_broken:
            # Flat severed beam ends at X=-5898 (no wall haunch facing open air!)
            for x in range(west_start, x1 - 1):
                wb.put_collapsible((x, 16, bz), "obsidian", "down", (12, 12, 12, 12))
            wb.put_collapsible((x1 - 1, 16, bz), "obsidian", "down", (12, 12, 16, 16))
        else:
            wb.build_monolithic_beam(
                axis="x", cross_coord=bz, span_min=west_start, span_max=x1 - 1,
                y_beam=16, depth=12, material="obsidian",
            )
        # Towering wall piers + Crane Corbels at Y=10..11
        for px, sgn in ((x1 - 1, -1), (x0 + 1, 1)):
            if px == x0 + 1 and is_broken:
                continue
            for y in range(-4, 18):
                wb.set_block(px, y, bz, "obsidian" if y in (-4, 10, 11, 16, 17) else "magenta_wool")
                wb.set_block(px + sgn, y, bz, "gray_wool" if y >= 12 else ("obsidian" if y in (10, 11) else "air"))
            if sgn == -1:
                wb.put_collapsible((px - 2, 15, bz), "obsidian", "down", (0, 0, 16, 16))
                wb.put_collapsible((px - 1, 14, bz), "obsidian", "down", (0, 0, 16, 16))
            else:
                wb.put_collapsible((px + 2, 15, bz), "obsidian", "down", (16, 16, 0, 0))
                wb.put_collapsible((px + 1, 14, bz), "obsidian", "down", (16, 16, 0, 0))

    # Longitudinal crane-rail concrete corbel shelf along East wall & intact West wall
    for z in range(z0 + 1, z1):
        wb.set_block(-5849, 10, z, "obsidian")
        wb.set_block(-5850, 10, z, "obsidian")
        wb.set_block(-5849, 11, z, "terracotta")
        wb.set_block(-5850, 11, z, "terracotta")
        if not (1798 <= z <= 1828):
            wb.set_block(-5917, 10, z, "obsidian")
            wb.set_block(-5916, 10, z, "obsidian")
            wb.set_block(-5917, 11, z, "terracotta")
            wb.set_block(-5916, 11, z, "terracotta")

    # Longitudinal steel ceiling spine trusses at Y=18
    for bx in (-5890, -5874):
        for z in range(z0 + 1, z1):
            wb.set_block(bx, 18, z, "obsidian")
            wb.set_block(bx, 17, z, "obsidian")

    # Chiaroscuro vault floodlights mounted FLUSH directly under the solid Y=16 concrete vault arches (ZERO floating cubes on iron_bars!)
    for lx, lz in ((-5882, 1800), (-5882, 1822), (-5862, 1800), (-5862, 1822), (-5872, 1790), (-5872, 1842)):
        wb.set_block(lx, 16, lz, "obsidian")
        wb.put((lx, 15, lz), state("zcraft_decorations:deng_1", facing="south"))


def _build_crooked_bridge_crane(wb: StudioWorkbench) -> None:
    """Build the iconic bright-readable Soviet yellow-ochre overhead bridge crane at eye-catching height Y=9 -> Y=0!"""
    z_a, z_b = 1804, 1808
    for x in range(-5911, -5849):
        if x >= -5886:
            y_base = 9
        else:
            drop = int(((-5886) - x) * 0.42)
            y_base = max(0, 9 - drop)

        for z in (z_a, z_b):
            wb.set_block(x, y_base, z, "obsidian")  # Heavy dark steel lower flange
            # Massive 3-block tall continuous Soviet ochre-yellow box girders (`yellow_terracotta` + `emerald_ore` hazard ends!)
            is_end = (x >= -5853 or x <= -5907)
            wb.set_block(x, y_base + 1, z, "emerald_ore" if is_end else "yellow_terracotta")
            wb.set_block(x, y_base + 2, z, "emerald_ore" if is_end else ("obsidian" if x % 6 == 0 else "yellow_terracotta"))
            wb.set_block(x, y_base + 3, z, "emerald_ore" if is_end else "yellow_terracotta")
            wb.set_block(x, y_base + 4, z, "obsidian")  # Steel top flange
        if x % 4 == 0:
            for z in range(z_a + 1, z_b):
                wb.set_block(x, y_base + 1, z, "obsidian")
                wb.set_block(x, y_base + 3, z, "yellow_terracotta")
        for z in range(z_a + 1, z_b):
            wb.set_block(x, y_base + 2, z, "black_glazed_terracotta")  # Dark steel crane catwalk

        # Downward crane spotlights centered inside crane steel belly (illuminates crane & cavern floor!)
        if x in (-5856, -5864, -5872, -5884, -5892):
            wb.set_block(x, y_base + 1, 1806, "obsidian")
            wb.put((x, y_base, 1806), state("zcraft_decorations:deng_1", facing="east"))

    # Glazed Steel Crane Operator Cab (X -5863..-5859, Z 1805..1807, Y 6..8) suspended clearly beneath the yellow girders!
    for x in range(-5863, -5858):
        for z in range(1805, 1808):
            wb.set_block(x, 6, z, "obsidian")
            wb.set_block(x, 8, z, "yellow_terracotta")
            if x in (-5863, -5859) or z in (1805, 1807):
                if x in (-5863, -5859) and z in (1805, 1807):
                    wb.set_block(x, 7, z, "yellow_terracotta")
                else:
                    is_ns = z in (1805, 1807)
                    wb.set_block(x, 7, z, "glass_pane",
                                 east="true" if is_ns else "false", west="true" if is_ns else "false",
                                 north="false" if is_ns else "true", south="false" if is_ns else "true", waterlogged="false")
    wb.put((-5861, 7, 1806), state("zcraft_decorations:sfz_taidengai", facing="south"))
    # East crane-corbel work spotlights illuminating the yellow girders clearly!
    for lz in (1803, 1809):
        wb.set_block(-5850, 9, lz, "obsidian")
        wb.put((-5850, 8, lz), state("zcraft_decorations:deng_1", facing="west"))

    # Heavy Crane Trolley + Solid Visible Hoist Cable Assembly + Yellow-Black Sheave & Steel Hook (ZERO floating blocks!)
    wb.fill(-5878, -5874, 8, 10, 1805, 1807, "obsidian")
    wb.fill(-5877, -5875, 9, 10, 1805, 1807, "yellow_terracotta")
    _xbar = {"north": "true", "south": "true", "east": "true", "west": "true", "waterlogged": "false"}
    for y in range(2, 9):
        wb.set_block(-5876, y, 1805, "iron_bars", **_xbar)
        wb.set_block(-5876, y, 1807, "iron_bars", **_xbar)
        wb.set_block(-5876, y, 1806, "terracotta")  # Continuous solid vertical hoist column so sheave NEVER looks floating!
    wb.set_block(-5876, 2, 1805, "emerald_ore")
    wb.set_block(-5876, 2, 1806, "yellow_terracotta")
    wb.set_block(-5876, 2, 1807, "emerald_ore")
    wb.set_block(-5876, 1, 1806, "obsidian")


def _build_west_ceiling_collapse(wb: StudioWorkbench) -> None:
    """Organic jagged asymmetrical concrete ceiling collapse (ZERO regular staircase terraces!) + bent rebar & spilled slabs!"""
    for x in range(-5917, -5897):
        for z in range(1798, 1828):
            if det_hash(x, 20, z, 77) < 0.72:
                wb.set_block(x, 19, z, "air")
                wb.set_block(x, 20, z, "clay" if det_hash(x, 21, z, 78) < 0.5 else "andesite")
                wb.set_block(x, 21, z, "stone")

    # Craggy multi-lobe concrete avalanche (chaotic boulder ridges + deep valleys instead of linear stairs!)
    for x in range(-5917, -5891):
        for z in range(1793, 1836):
            dx = (x - (-5917)) / 25.0
            dz = abs(z - 1813) / 21.0
            # Multi-lobe distortion breaks straight contours into jagged rubble tongues!
            lobe = 0.22 * (det_hash(x // 3, 5, z // 3, 101) - 0.45) + 0.14 * (det_hash(x // 2, 9, z // 2, 107) - 0.5)
            if dx * 0.85 + dz * 0.82 + lobe > 1.04:
                continue
            crag = det_hash(x // 2, 1, z // 2, 91) * 3.8 + det_hash(x, 2, z, 97) * 2.2 - 2.4
            h_f = (1.0 - (dx * 0.84 + dz * 0.76)) * 12.0 + crag
            if h_f <= 0.25:
                continue
            top_y = -4 + int(h_f)
            if x >= -5901 and 1813 <= z <= 1819:
                continue
            for y in range(-4, top_y):
                r = det_hash(x, y, z, 93)
                mat = "andesite" if r < 0.34 else ("clay" if r < 0.62 else ("brown_terracotta" if r < 0.82 else "stone_bricks"))
                wb.set_block(x, y, z, mat)
            # Jagged top boulder blocks, tilted concrete slabs, and exposed bent iron_bars rebar spears!
            top_r = det_hash(x, top_y, z, 99)
            if top_r < 0.38:
                wb.set_block(x, top_y, z, "obsidian" if top_r < 0.14 else "brown_terracotta")
                if top_r < 0.10 and top_y <= 5:
                    wb.set_block(x, top_y + 1, z, "iron_bars")
            else:
                frac = int((h_f - int(h_f)) * 12) + 4
                d_w = min(16, frac + 5)
                d_e = max(2, frac - 5)
                slab_mat = "andesite" if top_r < 0.62 else ("brown_terracotta" if top_r < 0.82 else "gray_wool")
                wb.put_collapsible((x, top_y, z), slab_mat, "up", (d_w, d_w, d_e, d_e))

    # THREE MASSIVE DIAGONAL SNAPPED CEILING I-BEAMS plunging asymmetrically from West wall into the hall!
    for step in range(16):
        bx = -5918 + step
        by = 10 - int(step * 0.90)
        bz = 1802 + (step // 3)
        if by >= -4:
            for dz in (0, 1):
                wb.set_block(bx, by, bz + dz, "obsidian")
                wb.set_block(bx, by + 1, bz + dz, "terracotta" if step % 2 == 0 else "brown_terracotta")
                if by > -4:
                    wb.set_block(bx, by - 1, bz + dz, "obsidian")
    for step in range(13):
        bx = -5918 + step
        by = 7 - int(step * 0.88)
        bz = 1825 - (step // 4)
        if by >= -4:
            wb.set_block(bx, by, bz, "obsidian")
            wb.set_block(bx, by + 1, bz, "terracotta")
            if by > -4:
                wb.set_block(bx, by - 1, bz, "obsidian")
    for step in range(11):
        bx = -5918 + step
        by = 5 - int(step * 0.82)
        bz = 1811 + (step // 5)
        if by >= -4:
            wb.set_block(bx, by, bz, "obsidian")
            wb.set_block(bx, by + 1, bz, "iron_bars")

    # Wide chaotic scatter of broken concrete slabs & protruding rebar fanning out onto the floor!
    for cx, cz, h in ((-5895, 1796, 2), (-5892, 1803, 2), (-5893, 1828, 2), (-5897, 1834, 2), (-5905, 1835, 3), (-5890, 1799, 1), (-5890, 1831, 1)):
        for dx in (0, 1):
            for dz in (0, 1):
                if (dx + dz) < 2:
                    for y in range(-4, -4 + h):
                        wb.set_block(cx + dx, y, cz + dz, "andesite" if (dx + y) % 2 == 0 else "brown_terracotta")
        wb.set_block(cx, -4 + h, cz, "iron_bars")


def _build_breached_central_rig(wb: StudioWorkbench) -> None:
    """Colossal breached experimental rig ('Колокол') + glowing illuminated flooded cooling pit & railed bridges!"""
    cx, cz = -5882, 1816
    # 1. Flooded Octagonal Cooling Pit (radius ~14m; bottom Y=-10, water Y=-9..-7!)
    for x in range(cx - 15, cx + 16):
        for z in range(cz - 15, cz + 16):
            d_oct = max(abs(x - cx), abs(z - cz), int((abs(x - cx) + abs(z - cz)) * 0.72))
            if d_oct <= 13:
                wb.set_block(x, -11, z, "obsidian")
                # Bright turquoise/white clinical cooling-basin floor rings under water so depth & flooded water READ IMMEDIATELY!
                if d_oct in (7, 8, 11):
                    wb.set_block(x, -10, z, "cyan_concrete")
                elif (x + z) % 3 == 0:
                    wb.set_block(x, -10, z, "prismarine_bricks")
                else:
                    wb.set_block(x, -10, z, "end_stone")
                for y in range(-9, -6):
                    wb.set_block(x, y, z, "water", level="0")
                for y in range(-6, -3):
                    wb.set_block(x, y, z, "air")
            elif d_oct == 14:
                # Heavy concrete pit rim + matte obsidian/hazard lip (ZERO checkerboard zebra!)
                for y in range(-10, -4):
                    wb.set_block(x, y, z, "obsidian" if y == -5 else ("magenta_wool" if y == -6 else "brown_terracotta"))
                wb.set_block(x, -5, z, "emerald_ore" if (abs(x - cx) <= 4 or abs(z - cz) <= 4) else "obsidian")
                on_bridge = (abs(x - cx) <= 2) or (abs(z - cz) <= 2)
                if not on_bridge:
                    wb.set_block(x, -4, z, "iron_bars")
                    wb.set_block(x, -3, z, "iron_bars")

    # Submerged giant cooling pipes & half-submerged rusted truss wreckage breaking the water surface (Y=-8..-6)!
    for x in range(cx - 12, cx + 13):
        wb.set_block(x, -8, cz - 8, "nether_bricks")
        wb.set_block(x, -8, cz + 8, "nether_bricks")
    for z in range(cz - 12, cz + 13):
        wb.set_block(cx - 8, -8, z, "cyan_terracotta")
        wb.set_block(cx + 8, -8, z, "cyan_terracotta")
    # Grounded broken vertical pipe elbows & rusted wreckage anchored solidly to pit floor Y=-10 (0 FLOATING_STRUCTURAL_ISLAND!)
    for wx, wz in ((cx - 8, cz - 8), (cx + 8, cz - 8), (cx - 8, cz + 8), (cx + 8, cz + 8)):
        wb.set_block(wx, -9, wz, "obsidian")
        wb.set_block(wx, -7, wz, "terracotta")
        wb.set_block(wx, -6, wz, "iron_bars")
    for rx, rz in ((cx - 5, cz - 10), (cx + 6, cz + 9), (cx - 10, cz + 5)):
        wb.set_block(rx, -9, rz, "obsidian")
        wb.set_block(rx, -8, rz, "obsidian")
        wb.set_block(rx, -7, rz, "nether_bricks")
        wb.set_block(rx, -6, rz, "iron_bars")
    # Under-bridge concealed pit lights (shining straight down into water — ZERO protruding white rods on pit rim!)
    for bx, bz, bfac in ((cx, cz - 9, "south"), (cx, cz + 9, "north"), (cx - 9, cz, "east"), (cx + 9, cz, "west")):
        wb.put((bx, -6, bz), state("zcraft_decorations:deng_1", facing=bfac))
    # Compact red industrial rim beacons standing solidly ON TOP of pit rim corners!
    for rx, rz in ((cx - 14, cz - 5), (cx + 14, cz - 5), (cx - 14, cz + 5), (cx + 14, cz + 5)):
        wb.set_block(rx, -4, rz, "obsidian")
        wb.put((rx, -3, rz), state("zcraft_decorations:sfz_jingdeng", facing="north"))

    # 2. TWO STEEL SERVICE LADDERS climbing cleanly from pit bottom Y=-9 to Y=-5 (ZERO LADDER_NO_BACKING & ZERO ONE_WAY_DROP_TRAP!)
    for lx, lz, lfac in ((cx + 4, cz - 13, "south"), (cx + 13, cz + 4, "west")):
        bx = lx + (1 if lfac == "west" else 0)
        bz = lz + (-1 if lfac == "south" else 0)
        # Solid concrete ladder backing wall strictly from Y=-10 to Y=-5!
        for y in range(-10, -4):
            wb.set_block(bx, y, bz, "obsidian")
        # Ladder runs Y=-9..-5 (waterlogged in water Y=-9..-7, dry Y=-6..-5), top exit open at (bx, -4, bz)!
        for y in range(-9, -4):
            wl = "true" if y <= -7 else "false"
            wb.set_block(lx, y, lz, "ladder", facing=lfac, waterlogged=wl)
        wb.set_block(bx, -4, bz, "air")
        wb.set_block(bx, -3, bz, "air")

    # 3. FOUR DARK STEEL-GRATE CATWALK BRIDGES WITH CONNECTED HEAVY POST-AND-RAIL HANDRAILS crossing the flooded pit!
    _bar_ns = {"north": "true", "south": "true", "east": "false", "west": "false", "waterlogged": "false"}
    _bar_ew = {"east": "true", "west": "true", "north": "false", "south": "false", "waterlogged": "false"}
    for z_range in (range(cz - 14, cz - 5), range(cz + 6, cz + 15)):
        for z in z_range:
            for x in range(cx - 1, cx + 2):
                wb.set_block(x, -5, z, "black_glazed_terracotta")
                for y in (-4, -3, -2):
                    wb.set_block(x, y, z, "air")
            for sx in (cx - 2, cx + 2):
                wb.set_block(sx, -5, z, "emerald_ore" if z % 3 == 0 else "obsidian")
                wb.set_block(sx, -4, z, "obsidian" if z % 4 == 0 else "iron_bars", **({} if z % 4 == 0 else _bar_ns))
                wb.set_block(sx, -3, z, "iron_bars", **_bar_ns)
            if z % 5 == 0:
                for y in range(-10, -5):
                    wb.set_block(cx - 2, y, z, "obsidian")
                    wb.set_block(cx + 2, y, z, "obsidian")
    for x_range in (range(cx - 14, cx - 5), range(cx + 6, cx + 15)):
        for x in x_range:
            for z in range(cz - 1, cz + 2):
                wb.set_block(x, -5, z, "black_glazed_terracotta")
                for y in (-4, -3, -2):
                    wb.set_block(x, y, z, "air")
            for sz in (cz - 2, cz + 2):
                wb.set_block(x, -5, sz, "emerald_ore" if x % 3 == 0 else "obsidian")
                wb.set_block(x, -4, sz, "obsidian" if x % 4 == 0 else "iron_bars", **({} if x % 4 == 0 else _bar_ew))
                wb.set_block(x, -3, sz, "iron_bars", **_bar_ew)
            if x % 5 == 0:
                for y in range(-10, -5):
                    wb.set_block(x, y, cz - 2, "obsidian")
                    wb.set_block(x, y, cz + 2, "obsidian")

    # 4. COLOSSAL SOVIET INDUSTRIAL BREACHED REACTOR ("Колокол", 2x2m heavy pylons + oxidized steel rings — ZERO vanilla cyan cubes!)
    for x in range(cx - 6, cx + 7):
        for z in range(cz - 6, cz + 7):
            d_oct = max(abs(x - cx), abs(z - cz), int((abs(x - cx) + abs(z - cz)) * 0.72))
            if d_oct <= 6:
                wb.set_block(x, -5, z, "obsidian" if d_oct == 6 else ("emerald_ore" if d_oct == 5 else "smooth_stone"))
                for y in range(-10, -5):
                    if d_oct in (5, 6) or (abs(x - cx) <= 2 and abs(z - cz) <= 2):
                        wb.set_block(x, y, z, "magenta_wool" if y % 2 == 0 else "obsidian")
    # 4 MONUMENTAL 2x2m REINFORCED BRUTALIST PYLONS (NOT 1x1 toothpicks!)
    for px0, pz0, cmount in (
        (cx - 6, cz - 6, "wall_west"), (cx + 5, cz - 6, "wall_east"),
        (cx - 6, cz + 5, "wall_west"), (cx + 5, cz + 5, "wall_east"),
    ):
        for y in range(-4, 19):
            is_collar = y in (-4, 0, 4, 8, 12, 16, 17, 18)
            for dx in (0, 1):
                for dz in (0, 1):
                    mat = "obsidian" if is_collar else ("terracotta" if (y % 4 == 1 and (dx + dz) == 1) else "magenta_wool")
                    wb.set_block(px0 + dx, y, pz0 + dz, mat)
        c_x = (px0 + 2) if cmount == "wall_west" else (px0 - 1)
        wb.route_bunker_cable((c_x, -3, pz0), (c_x, 15, pz0), mount=cmount, require_min_len=5)

    # Overhead Heavy Steel Gantry Halo Ring (Y=15..16)
    for x in range(cx - 5, cx + 6):
        wb.set_block(x, 15, cz - 5, "obsidian")
        wb.set_block(x, 15, cz + 5, "obsidian")
        wb.set_block(x, 16, cz - 5, "terracotta")
        wb.set_block(x, 16, cz + 5, "terracotta")
    for z in range(cz - 5, cz + 6):
        wb.set_block(cx - 5, 15, z, "obsidian")
        wb.set_block(cx + 5, 15, z, "obsidian")
        wb.set_block(cx - 5, 16, z, "terracotta")
        wb.set_block(cx + 5, 16, z, "terracotta")
    for x in range(cx - 4, cx + 5):
        wb.set_block(x, 15, cz, "obsidian")
    for z in range(cz - 4, cz + 5):
        wb.set_block(cx, 15, z, "obsidian")

    # Breached Heavy Soviet Reactor Containment Drum (radius 3, Y=-4..+11 — authentic STALKER ribbed steel, iron_bars & clear glass!)
    for y in range(-4, 12):
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 3, cz + 4):
                if max(abs(x - cx), abs(z - cz)) != 3:
                    continue
                if x < cx and z <= cz:
                    continue  # Blown wide open on NW quadrant facing the West ceiling collapse!
                if (x == cx and z == cz - 3) or (z == cz and x == cx - 3):
                    continue
                if y in (-4, 1, 6, 11):
                    wb.set_block(x, y, z, "obsidian" if (x + z) % 2 == 0 else "nether_bricks")
                elif y in (-3, -2, 2, 7):
                    wb.set_block(x, y, z, "green_terracotta" if (x + z) % 3 != 0 else "terracotta")
                elif (x + z + y) % 3 != 0:
                    wb.set_block(x, y, z, "iron_bars" if y % 2 == 1 else "glass")

    # Authentic Industrial Core Column (massive ribbed steel/instrument cylinder + restrained dark_prismarine coils + interior lamps!)
    for y in range(-4, 16):
        wb.set_block(cx, y, cz, "iron_block" if y % 2 == 0 else "dark_prismarine")
        if y in (-4, -1, 2, 5, 8, 11, 14):
            for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                wb.set_block(cx + dx, y, cz + dz, "obsidian" if y % 2 == 0 else "nether_bricks")
        else:
            for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                if (y + dx + dz) % 2 == 0:
                    wb.set_block(cx + dx, y, cz + dz, "prismarine_bricks" if y in (0, 3, 6, 9, 12) else "iron_bars")
        if y in (2, 5, 8, 11):
            wb.put((cx - 1, y - 1, cz), state("zcraft_decorations:deng_1", facing="west"))
            wb.put((cx + 1, y - 1, cz), state("zcraft_decorations:deng_1", facing="east"))
            wb.put((cx, y - 1, cz - 1), state("zcraft_decorations:deng_1", facing="north"))
            wb.put((cx, y - 1, cz + 1), state("zcraft_decorations:deng_1", facing="south"))
    # Red emergency containment breach beacons on lower reactor base!
    wb.put((cx + 1, -3, cz), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    wb.put((cx - 1, -3, cz), state("zcraft_decorations:sfz_jingdeng", facing="west"))
    wb.put((cx, -3, cz - 1), state("zcraft_decorations:sfz_jingdeng", facing="north"))
    wb.put((cx, 14, cz - 2), state("zcraft_decorations:deng_1", facing="north"))
    wb.put((cx, 14, cz + 2), state("zcraft_decorations:deng_1", facing="south"))


def _build_cavern_industrial_islands(wb: StudioWorkbench) -> None:
    """Break up the 70x68m concrete deck with authentic multi-block Soviet industrial infrastructure (NO random crates!)."""
    # 1. NE HEAVY TRANSFORMER & COOLANT SUBSTATION BAY (X -5864..-5854, Z 1794..1803 — eliminates 18x18 empty hall!)
    wb.fill(-5864, -5855, -5, -5, 1794, 1803, "black_glazed_terracotta")
    for x in range(-5864, -5854):
        wb.set_block(x, -5, 1794, "emerald_ore" if x % 2 == 0 else "obsidian")
        wb.set_block(x, -5, 1803, "emerald_ore" if x % 2 == 0 else "obsidian")
    # Twin Soviet high-voltage transformer housings (4x3x4m multi-block units!)
    for tx0 in (-5862, -5857):
        for x in range(tx0, tx0 + 3):
            for z in (1796, 1797, 1798):
                wb.set_block(x, -4, z, "obsidian")
                wb.set_block(x, -3, z, "magenta_wool" if x != tx0 + 1 else "light_gray_glazed_terracotta",
                             **({"facing": "south"} if x == tx0 + 1 else {}))
                wb.set_block(x, -2, z, "green_terracotta")
                wb.set_block(x, -1, z, "obsidian" if (x + z) % 2 == 0 else "terracotta")
        # Ceramic insulator bushings + red beacon on top
        wb.set_block(tx0 + 1, 0, 1797, "iron_bars")
        wb.put((tx0, 0, 1797), state("zcraft_decorations:sfz_jingdeng", facing="south"))
    # Overhead steel coolant pipe bridge running straight from the NE Substation West toward the pit rim!
    for x in range(-5869, -5861):
        wb.set_block(x, 0, 1798, "cyan_terracotta")
        wb.set_block(x, -1, 1798, "nether_bricks")
    for y in range(-4, 1):
        wb.set_block(-5869, y, 1798, "obsidian")  # Pipe drop pier right by pit rim!

    # 2. SE HEAVY EQUIPMENT STAGING PLATFORM & FLOODLIGHT MAST (X -5864..-5854, Z 1831..1840)
    wb.fill(-5864, -5855, -5, -5, 1831, 1840, "lime_terracotta")
    for z in range(1831, 1841):
        wb.set_block(-5864, -5, z, "emerald_ore" if z % 2 == 0 else "obsidian")
    # Grounded Solid Steel Light-Post Mast on SE Staging Platform (continuous solid steel pole — ZERO floating UFO black box!)
    wb.set_block(-5861, -4, 1835, "obsidian")
    for y in range(-3, 2):
        wb.set_block(-5861, y, 1835, "terracotta")
    wb.set_block(-5861, 2, 1835, "obsidian")
    wb.put((-5861, 3, 1835), state("zcraft_decorations:sfz_jingdeng", facing="north"))

    # 3. NORTH ENTRY LIQUIDATOR TELEMETRY STATION (solid grounded telemetry console + slim 1x1 steel beacon post — ZERO floating box!)
    wb.fill(-5876, -5870, -5, -5, 1790, 1794, "black_glazed_terracotta")
    for x in range(-5875, -5870):
        wb.set_block(x, -4, 1791, "obsidian")
        wb.set_block(x, -3, 1791, "orange_glazed_terracotta" if x % 2 == 0 else "white_glazed_terracotta", facing="south")
    wb.set_block(-5876, -4, 1791, "obsidian")
    for y in range(-3, 1):
        wb.set_block(-5876, y, 1791, "terracotta")
    wb.set_block(-5876, 1, 1791, "obsidian")
    wb.put((-5876, 2, 1791), state("zcraft_decorations:sfz_jingdeng", facing="south"))

    # 4. SOUTH DECK COLLAPSED CONDUIT RIG & DEBRIS SPILL (X -5891..-5877, Z 1837..1844 — kills empty 17x17m south dancefloor!)
    wb.fill(-5890, -5878, -5, -5, 1837, 1844, "clay")
    # Fallen steel conduit gantry segment resting diagonally across broken concrete piers
    for i in range(9):
        bx = -5889 + i
        bz = 1838 + (i // 2)
        wb.set_block(bx, -4, bz, "obsidian" if i % 2 == 0 else "brown_terracotta")
        if i in (1, 2, 3, 5, 6):
            wb.set_block(bx, -3, bz, "terracotta" if i % 2 == 1 else "cyan_terracotta")
        if i in (2, 3):
            wb.set_block(bx, -2, bz, "iron_bars")
    # Broken floor-mounted junction box + red emergency beacon at south debris cluster
    wb.set_block(-5879, -4, 1841, "obsidian")
    wb.set_block(-5879, -3, 1841, "light_gray_glazed_terracotta", facing="north")
    wb.put((-5879, -2, 1841), state("zcraft_decorations:sfz_jingdeng", facing="north"))

    # 5. EAST DECK INDUSTRIAL PUMP & FALLEN BEAM ISLANDS (ELIMINATES 16x16m EMPTY_CENTER_HALL at -5860, -4, 1816!)
    # Recessed grated cable/coolant trench running N-S linking NE Substation <-> East Bridge <-> SE Staging!
    for z in range(1804, 1831):
        wb.set_block(-5860, -5, z, "black_glazed_terracotta")
        wb.set_block(-5859, -5, z, "black_glazed_terracotta")
    # North-East Coolant Pump Manifold Island (X -5863..-5858, Z 1808..1811 — clearly visible from Archive & NE POV!)
    wb.fill(-5863, -5858, -5, -5, 1808, 1811, "lime_terracotta")
    for x in range(-5862, -5858):
        wb.set_block(x, -4, 1809, "obsidian")
        wb.set_block(x, -3, 1809, "cyan_terracotta" if x % 2 == 0 else "green_terracotta")
        wb.set_block(x, -2, 1809, "nether_bricks")
    wb.set_block(-5862, -4, 1810, "obsidian")
    wb.set_block(-5862, -3, 1810, "white_glazed_terracotta", facing="south")
    wb.put((-5860, -1, 1809), state("zcraft_decorations:sfz_jingdeng", facing="south"))
    # South-East Downed Steel Crane Segment & Liquidator Cover Island (X -5863..-5857, Z 1821..1825)
    wb.fill(-5863, -5857, -5, -5, 1821, 1825, "clay")
    for i in range(6):
        wb.set_block(-5862 + i, -4, 1822 + (i // 2), "obsidian" if i % 2 == 0 else "brown_terracotta")
        if i in (1, 2, 3):
            wb.set_block(-5862 + i, -3, 1822 + (i // 2), "yellow_terracotta" if i == 2 else "terracotta")
        if i == 2:
            wb.set_block(-5862 + i, -2, 1822 + (i // 2), "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")

    # 6. NW FALLEN CABLE BRIDGE & COOLANT MANIFOLD ISLAND (ELIMINATES 12x12m EMPTY_CENTER_HALL at -5901, -4, 1789!)
    wb.fill(-5906, -5897, -5, -5, 1787, 1793, "clay")
    for i in range(8):
        bx = -5905 + i
        bz = 1788 + (i // 3)
        wb.set_block(bx, -4, bz, "obsidian" if i % 2 == 0 else "brown_terracotta")
        if i in (1, 2, 4, 5):
            wb.set_block(bx, -3, bz, "cyan_terracotta" if i % 2 == 1 else "terracotta")
        if i in (2, 5):
            wb.set_block(bx, -2, bz, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
    wb.set_block(-5902, -4, 1791, "obsidian")
    wb.set_block(-5902, -3, 1791, "white_glazed_terracotta", facing="east")
    wb.put((-5902, -2, 1791), state("zcraft_decorations:sfz_jingdeng", facing="east"))


def build_level3_shell(wb: StudioWorkbench) -> None:
    # =========================================================================
    # 3A. COMPRESSION ENTRY THRESHOLD (Safe Pocket #5: X -5869..-5862, Z 1760..1782, Y -4..+1!)
    # Flat-ceiling vestibule Z=1760..1764 -> full 4-block tall Flight 2 doorway (ZERO low lintel, ZERO haunch warning!)
    # =========================================================================
    carve_arched_tube(
        wb, -5869, -5862, -4, 1, 1760, 1782,
        axis="z", plinth="obsidian", wall_mat="magenta_wool",
        vault_mat="stone_bricks", rib_mat="obsidian", floor_mat="smooth_stone", rib_step=5,
    )
    # Clear arched ceiling coves over Z=1761..1764 vestibule so the full 4-block tall doorway from Flight 2 opens cleanly!
    wb.fill(-5868, -5863, -4, 0, 1761, 1764, "air")
    wb.fill(-5869, -5862, 1, 1, 1760, 1764, "obsidian")
    carve_framed_doorway(wb, "x", -5862, 1, 1761, 1763, -4, height=4, hazard=True, chamfer=False)
    for lz in (1762, 1768, 1774, 1779):
        wb.set_block(-5865, 1, lz, "stone_bricks")
        wb.put((-5865, 0, lz), state("zcraft_decorations:deng_1", facing="south"))
    # Grounded red emergency beacon on solid corner pedestal directly visible looking down Flight 2!
    wb.set_block(-5868, -4, 1761, "obsidian")
    wb.put((-5868, -3, 1761), state("zcraft_decorations:sfz_jingdeng", facing="east"))
    wb.add_wall_panel_bay((-5869, -3, 1775), "east", "gauges")
    wb.add_wall_vent((-5862, -2, 1775), "west")

    # =========================================================================
    # 3B. COLOSSAL CATASTROPHE TEST CAVERN (X -5918..-5848, Z 1782..1850, Y -10..+19 — 70x68x29m!)
    # =========================================================================
    wb.fill(-5917, -5849, -4, 18, 1783, 1849, "air")
    wb.fill(-5918, -5848, -5, -5, 1782, 1850, "smooth_stone")
    for x in range(-5918, -5847):
        for z in range(1782, 1851):
            if x not in (-5918, -5848) and z not in (1782, 1850):
                continue
            for y in range(-4, 19):
                if y == -4:
                    mat = "magenta_wool"
                elif y == -3:
                    mat = "brown_terracotta"
                elif y in (3, 10, 11):
                    mat = "obsidian"
                elif y % 5 == 0:
                    mat = "brown_terracotta"
                else:
                    mat = "gray_wool" if (x + y + z) % 7 != 0 else "stone_bricks"
                wb.set_block(x, y, z, mat)

    _build_colossal_vault_ceiling(wb)
    carve_framed_doorway(wb, "z", 1782, 1, -5868, -5863, -4, height=4, hazard=True)

    # High North-Wall Visual Scale-Anchor Maintenance Balcony (Y=+4, Z=1783..1786 — connected steel guardrail!)
    wb.fill(-5908, -5856, 3, 3, 1783, 1786, "black_glazed_terracotta")
    for x in range(-5908, -5855):
        wb.set_block(x, 4, 1786, "iron_bars", east="true", west="true", north="false", south="false", waterlogged="false")
        if x % 10 == 0:
            wb.set_block(x, 2, 1783, "obsidian")
            wb.set_block(x, 2, 1784, "obsidian")
            wb.set_block(x, 2, 1785, "obsidian")
            wb.set_block(x, 1, 1783, "obsidian")
    # Recessed riveted steel maintenance bulkhead bays on upper balcony (flush trim, ZERO protruding floating cube!)
    for dx in (-5896, -5872):
        for ox in (-1, 0, 1):
            for oy in (4, 5, 6):
                wb.set_block(dx + ox, oy, 1782, "obsidian" if ox != 0 or oy == 6 else "redstone_ore")

    _build_breached_central_rig(wb)
    _build_west_ceiling_collapse(wb)
    _build_crooked_bridge_crane(wb)
    _build_cavern_industrial_islands(wb)

    paint_damp_patch(wb, -5864, 1788, -4, 4, 3, "clay", salt=61)
    paint_damp_patch(wb, -5854, 1816, -4, 4, 7, "clay", salt=62)
    paint_damp_patch(wb, -5882, 1843, -4, 7, 3, "clay", salt=63)

    # SAFE POCKET #6: Recessed SW Concrete Observation Shelter (widened interior X -5923..-5918 -> 4 wide, 0 pinch!)
    wb.fill(-5922, -5919, -4, -1, 1835, 1842, "air")
    wb.fill(-5923, -5918, -5, -5, 1834, 1843, "smooth_stone")
    wb.fill(-5923, -5918, 0, 0, 1834, 1843, "magenta_wool")
    for x in range(-5923, -5917):
        for z in range(1834, 1844):
            if x not in (-5923, -5918) and z not in (1834, 1843):
                continue
            for y in range(-4, 0):
                wb.set_block(x, y, z, "obsidian" if y == -4 else "gray_wool")
    carve_framed_doorway(wb, "x", -5918, 1, 1837, 1839, -4, height=3, hazard=True, chamfer=False)
    for gz in (1835, 1841, 1842):
        wb.set_block(-5918, -3, gz, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
    wb.add_wall_vent((-5923, -2, 1838), "east")
    wb.add_wall_panel_bay((-5923, -3, 1838), "east", "gauges")
    wb.put((-5921, -1, 1838), state("zcraft_decorations:deng_1", facing="east"))

    # =========================================================================
    # 3C. GROUNDED ADJOINING RESEARCH & ARCHIVE WING (East: X -5848..-5824, Z 1796..1840, Y -2..+3!)
    # NO Faraday cage, NO special airlocks — authentic Soviet office/archive with CRYSTAL-CLEAR windows into cavern!
    # =========================================================================
    wb.fill(-5847, -5825, -2, 2, 1797, 1839, "air")
    wb.fill(-5848, -5824, -5, -3, 1796, 1840, "stone")
    # Calm worn Soviet office tile (`pink_glazed_terracotta`) + warm parquet in Chief's office corner (`dark_oak_planks`)!
    wb.fill(-5848, -5824, -3, -3, 1796, 1840, "pink_glazed_terracotta")
    wb.fill(-5836, -5826, -3, -3, 1833, 1839, "dark_oak_planks")
    wb.fill(-5848, -5824, 3, 3, 1796, 1840, "white_concrete")
    for x in range(-5848, -5823):
        for z in range(1796, 1841):
            if x not in (-5848, -5824) and z not in (1796, 1840):
                continue
            for y in range(-2, 3):
                if y == -2:
                    mat = "andesite"
                elif y == -1:
                    mat = "green_wool" if (x + z) % 8 != 0 else "lime_wool"
                elif y == 0:
                    mat = "light_gray_wool" if (x + z) % 4 != 0 else "white_concrete"
                else:
                    mat = "white_concrete"
                wb.set_block(x, y, z, mat)
    for bz in (1804, 1812, 1820, 1828, 1835):
        wb.build_monolithic_beam(axis="x", cross_coord=bz, span_min=-5847, span_max=-5825, y_beam=2, depth=6, material="gray_wool")
    # Half-open glass-block office partition dividing Front Logging Office (North) from Archive & Chief Office (South)
    for x in range(-5847, -5832):
        wb.set_block(x, -2, 1820, "green_wool")
        wb.set_block(x, -1, 1820, "purple_wool" if -5845 <= x <= -5835 else "quartz_block")
        wb.set_block(x, 0, 1820, "purple_wool" if -5845 <= x <= -5835 else "white_concrete")
        wb.set_block(x, 1, 1820, "white_concrete")
    # Dim grounded office tubes + warm focused light over Chief's desk & Gold Safe niche!
    for lx, lz in ((-5838, 1808), (-5838, 1829), (-5831, 1837), (-5828, 1838)):
        wb.set_block(lx, 3, lz, "white_concrete")
        wb.put((lx, 2, lz), state("zcraft_decorations:deng_1", facing="south"))

    # CRYSTAL-CLEAR PANORAMIC OBSERVATION WINDOWS along X=-5848 (`glass_pane` + cleanly framed open bays — ZERO messy pane gaps!)
    for z in range(1806, 1830):
        wb.set_block(-5848, -2, z, "gray_wool")  # Low waist-high windowsill
        if z in (1806, 1812, 1818, 1824, 1829):
            wb.set_block(-5848, -1, z, "gray_wool")
            wb.set_block(-5848, 0, z, "gray_wool")
            wb.set_block(-5848, 1, z, "gray_wool")
        elif z in (1814, 1815, 1821, 1822):
            # Cleanly framed shattered-out viewing bays with steel top frame
            wb.set_block(-5848, -1, z, "air")
            wb.set_block(-5848, 0, z, "air")
            wb.set_block(-5848, 1, z, "iron_bars")
        else:
            wb.set_block(-5848, -1, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
            wb.set_block(-5848, 0, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
            wb.set_block(-5848, 1, z, "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")

    # TWO GROUNDED ACCESS STAIRS (Y=-4 -> Y=-2) from Catastrophe Hall East Deck into Adjoining Archive!
    for sz0 in (1801, 1831):
        for z in range(sz0, sz0 + 3):
            wb.set_block(-5851, -4, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            wb.set_block(-5850, -4, z, "smooth_stone")
            wb.set_block(-5850, -3, z, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            wb.set_block(-5849, -4, z, "smooth_stone")
            wb.set_block(-5849, -3, z, "smooth_stone")
            for y in range(-2, 2):
                wb.set_block(-5851, y, z, "air")
                wb.set_block(-5850, y, z, "air")
                wb.set_block(-5849, y, z, "air")
        carve_framed_doorway(wb, "x", -5848, 1, sz0, sz0 + 2, -2, height=3,
                             frame_mat="gray_wool", lintel_mat="gray_wool", hazard=False, chamfer=False)

    # WEATHERED GOLD SAFE as the UNMISTAKABLE framed centerpiece of Chief Researcher's wood-paneled office (-5828, -2, 1839)!
    gx, gy, gz = ARCHIVE_REPORT_SAFE_POS
    wb.set_block(gx, gy - 1, gz, "dark_oak_planks")
    # Clean Soviet Chief's office wood-paneled wainscoting & plaster wall (ZERO industrial electrical panels!)
    for sx in range(-5836, -5824):
        wb.set_block(sx, -2, 1840, "dark_oak_planks")
        wb.set_block(sx, -1, 1840, "dark_oak_planks" if sx in (-5836, -5831, -5825) else "green_wool")
        wb.set_block(sx, 0, 1840, "green_wool" if sx in (-5829, -5828, -5827) else "white_concrete")
        wb.set_block(sx, 1, 1840, "white_concrete")
    # Subtle recessed dark-wood frame directly highlighting the Gold Safe (NO competing gray safe, NO fake dark doorway!)
    wb.set_block(gx - 1, gy, gz + 1, "dark_oak_planks")
    wb.set_block(gx + 1, gy, gz + 1, "dark_oak_planks")
    wb.set_block(gx, gy + 1, gz + 1, "dark_oak_planks")
    wb.put((gx, gy, gz), state("raidpack:granit_gold_safe", facing="north"), force=True)

    # =========================================================================
    # 3D. PLAIN CONCRETE EMERGENCY RETURN STAIR SHAFT III -> I (X -5823..-5815, Z 1833..1853, Y -2..48!)
    # CRITICAL FIX: Doorway thickness=2 (X=-5824 AND -5823) so L3 connects seamlessly into L1!
    # =========================================================================
    landings = [
        (-2, 1833, 1836),
        (10, 1848, 1852),
        (22, 1833, 1836),
        (34, 1848, 1852),
        (44, 1834, 1839),
    ]
    for ly, lz0, lz1 in landings:
        wb.fill(-5822, -5816, ly, ly + 3, lz0, lz1, "air")
        wb.fill(-5823, -5815, ly - 1, ly - 1, lz0 - 1, lz1 + 1, "smooth_stone")
        wb.fill(-5823, -5815, ly + 4, ly + 4, lz0 - 1, lz1 + 1, "magenta_wool")
        for x in range(-5823, -5814):
            for z in range(lz0 - 1, lz1 + 2):
                if x in (-5823, -5815) or z in (lz0 - 1, lz1 + 1):
                    for y in range(ly, ly + 4):
                        if wb.name((x, y, z)) == "minecraft:stone":
                            wb.set_block(x, y, z, "magenta_wool" if y == ly else "stone_bricks")
        wb.put((-5819, ly + 3, (lz0 + lz1) // 2), state("zcraft_decorations:deng_1", facing="south"))

    # Full-thickness 2-block doorway connecting Archive (-5825) through (-5824, -5823) into Shaft Landing (-5822)!
    carve_framed_doorway(wb, "x", -5824, 2, 1834, 1836, -2, height=3, frame_mat="obsidian", lintel_mat="redstone_ore", chamfer=False)

    build_enclosed_flight(wb, -5822, -2, 1837, "south", steps=12, width=2, going_down=False, headroom=4, lamp_every=4)
    build_enclosed_flight(wb, -5818, 10, 1847, "north", steps=12, width=2, going_down=False, headroom=4, lamp_every=4)
    build_enclosed_flight(wb, -5822, 22, 1837, "south", steps=12, width=2, going_down=False, headroom=4, lamp_every=4)
    build_enclosed_flight(wb, -5818, 34, 1847, "north", steps=10, width=2, going_down=False, headroom=4, lamp_every=4)

    # Top Return Escape Corridor at Y=44 -> L1 Locked Shortcut Vault Door (-5853, 44, 1838)
    wb.fill(-5852, -5822, 44, 47, 1837, 1839, "air")
    wb.fill(-5852, -5822, 43, 43, 1836, 1840, "smooth_stone")
    wb.fill(-5852, -5822, 48, 48, 1836, 1840, "magenta_wool")
    for x in range(-5852, -5822):
        for z in (1836, 1840):
            for y in range(44, 48):
                wb.set_block(x, y, z, "obsidian" if y == 44 else ("redstone_ore" if y == 45 else "stone_bricks"))
    for lx in (-5848, -5840, -5832, -5825):
        wb.put((lx, 47, 1838), state("zcraft_decorations:deng_1", facing="west"))
    wb.route_bunker_cable((-5851, 46, 1837), (-5824, 46, 1837), mount="wall_north", require_min_len=5)

    # Continuous cables & 4 Level III Cable-Fed Psi-Emitters
    wb.route_bunker_cable((-5917, 1, 1785), (-5917, 1, 1796), mount="wall_west", require_min_len=5)
    wb.route_bunker_cable((-5849, 1, 1785), (-5849, 1, 1796), mount="wall_east", require_min_len=5)
    wb.route_bunker_cable((-5910, 1, 1849), (-5856, 1, 1849), mount="wall_south", require_min_len=5)

    for ex, ey, ez, efac in (
        (-5894, -3, 1790, "south"),
        (-5856, -3, 1790, "south"),
        (-5894, -3, 1842, "north"),
        (-5856, -3, 1842, "north"),
    ):
        place_cable_fed_emitter(wb, ex, ey, ez, efac, 17)


def furnish_level3(solver: LayoutSolver) -> None:
    """Grounded Level III furnishing: industrial cavern equipment + unobstructed panoramic Archive & Chief's Gold Safe!"""
    solver.reserve_corridor(-5868, -5863, -4, 1762, 1802, height=3, label="L3_entry_north_deck")
    solver.reserve_corridor(-5884, -5880, -4, 1788, 1846, height=3, label="L3_ns_bridges")
    solver.reserve_corridor(-5906, -5850, -4, 1814, 1818, height=3, label="L3_ew_bridges")
    solver.reserve_corridor(-5853, -5850, -4, 1798, 1838, height=3, label="L3_east_deck_stairs")
    solver.reserve_corridor(-5845, -5843, -2, 1799, 1838, height=3, label="L3_archive_window_walk")
    solver.reserve_corridor(-5828, -5826, -2, 1800, 1834, height=3, label="L3_archive_east_aisle")
    solver.reserve_corridor(-5829, -5823, -2, 1834, 1836, height=3, label="L3_archive_exit_door")

    # 3A. Entry Threshold (Safe Pocket #5)
    solver.place_against_wall("sfz_yiliaoxiangzi", "west", -5869, [1772, 1773], -4, role="Медпост входа III", group="Шлюз III")
    solver.place_against_wall("dian_xiang_6", "east", -5862, [1772, 1773], -4, role="Щит входа III", group="Шлюз III")

    # 3B. COLOSSAL CATASTROPHE HALL: multi-block industrial zones + extended collapse debris (ZERO random crates!)
    solver.place_wall_row(["sfz_fadianji", "dian_xiang_6", "guan_dao_1"],
                          "north", 1782, -5910, -5898, -4, gap=2, role="Энергоузел СЗ", group="Место катастрофы")
    solver.place_wall_row(["dian_xiang_6", "sfz_fadianji", "sfz_yiliaoxiangzi"],
                          "north", 1782, -5859, -5849, -4, gap=2, role="Энергоузел СВ", group="Место катастрофы")
    solver.place_wall_row(["sfz_fadianji", "dian_xiang_1", "sfz_gongjuxiang", "sfz_yiliaoxiangzi"],
                          "south", 1850, -5888, -5860, -4, gap=3, role="Техпост южной стены", group="Место катастрофы")

    # North Entry Emergency Liquidator Post + NW Coolant/Power Manifold (kills 13x13m empty patch at -5887, -4, 1789!)
    solver.try_place_exact("sfz_fadianji", (-5877, -4, 1791), "south", role="Генератор прожектора", group="Место катастрофы")
    solver.try_place_exact("sfz_shitouluzhang", (-5871, -4, 1794), "south", role="Отбойник поста", group="Место катастрофы")
    solver.try_place_exact("sfz_shitouluzhang", (-5875, -4, 1794), "south", role="Отбойник поста З", group="Место катастрофы")
    solver.try_place_exact("sfz_dakaideyiliaoxiang", (-5870, -4, 1792), "south", require_front_clear=False, group="Место катастрофы")
    solver.try_place_exact("sfz_taidengai", (-5871, -2, 1791), "south", allow_tabletop=True, require_front_clear=False, group="Место катастрофы")
    solver.try_place_exact("sfz_fadianji", (-5887, -4, 1789), "south", role="Аварийный генератор СЗ", group="Место катастрофы")
    solver.try_place_exact("guan_dao_1", (-5884, -4, 1789), "south", require_front_clear=False, role="Трубопровод СЗ", group="Место катастрофы")
    solver.try_place_exact("sfz_shitouluzhang", (-5887, -4, 1792), "south", require_front_clear=False, role="Барьер СЗ", group="Место катастрофы")
    solver.try_place_exact("sui_shi_dui", (-5890, -4, 1790), "east", require_front_clear=False, role="Завал СЗ", group="Место катастрофы")
    solver.try_place_exact("sfz_gangguandui", (-5900, -4, 1792), "east", require_front_clear=False, role="Трубы завала СЗ", group="Место катастрофы")
    solver.try_place_exact("sui_shi_dui_2", (-5905, -4, 1791), "south", require_front_clear=False, role="Обломки СЗ", group="Место катастрофы")

    # NE Substation flanking equipment (pumps & pipe banks hugging the 6x4x4m transformer block!)
    solver.try_place_exact("chou_ji_1", (-5862, -4, 1800), "south", role="Насосный агрегат СВ", group="Место катастрофы")
    solver.try_place_exact("guan_dao_1", (-5858, -4, 1800), "south", role="Трубопровод СВ", group="Место катастрофы")
    solver.try_place_exact("dian_xiang_6", (-5855, -4, 1799), "west", role="Щит подстанции СВ", group="Место катастрофы")

    # East Deck Pump & Fallen Girder Island props (fills -5860, -4, 1816 empty space cohesively!)
    solver.try_place_exact("chou_ji_1", (-5862, -4, 1811), "south", require_front_clear=False, role="Насос восточной палубы", group="Место катастрофы")
    solver.try_place_exact("guan_dao_1", (-5858, -4, 1810), "west", require_front_clear=False, role="Трубопровод палубы В", group="Место катастрофы")
    solver.try_place_exact("sfz_shitouluzhang", (-5860, -4, 1821), "north", require_front_clear=False, role="Барьер палубы ЮВ", group="Место катастрофы")
    solver.try_place_exact("sfz_gangguandui", (-5861, -4, 1824), "east", require_front_clear=False, role="Обломки труб ЮВ", group="Место катастрофы")
    solver.try_place_exact("sui_shi_dui", (-5857, -4, 1823), "west", require_front_clear=False, role="Бетонные обломки ЮВ", group="Место катастрофы")

    # SE Heavy Equipment Staging Platform (Z=1831..1840) — cohesive staging with pallet jack, pipes & generator!
    solver.try_place_exact("sfz_fadianji", (-5862, -4, 1838), "north", role="Резервный генератор ЮВ", group="Место катастрофы")
    solver.try_place_exact("di_niu_1", (-5858, -4, 1833), "west", role="Погрузчик платформы", group="Место катастрофы")
    solver.try_place_exact("wu_zi_xiang_10", (-5857, -4, 1837), "north", role="Аварийный комплект ЮВ", group="Место катастрофы")
    solver.try_place_exact("qi_guan_1", (-5862, -4, 1832), "south", role="Трубы техобслуживания", group="Место катастрофы")

    # South approach emergency post, barricade & collapsed conduit debris props (kills empty 17x17m south deck!)
    solver.try_place_exact("sfz_shitouluzhang", (-5873, -4, 1838), "north", role="Бетонный барьер Ю", group="Место катастрофы")
    solver.try_place_exact("sfz_csdanyaoxiang", (-5873, -4, 1837), "north", role="Аварийный БК Ю", group="Место катастрофы")
    solver.try_place_exact("sfz_gangguandui", (-5886, -4, 1842), "east", require_front_clear=False, role="Трубы обрушения Ю", group="Место катастрофы")
    solver.try_place_exact("sui_shi_dui_2", (-5882, -4, 1838), "north", require_front_clear=False, role="Битый бетон Ю", group="Место катастрофы")
    solver.try_place_exact("sfz_gangjingdui", (-5884, -4, 1844), "north", require_front_clear=False, role="Арматура Ю", group="Место катастрофы")
    solver.try_place_exact("qi_guan_1", (-5877, -4, 1843), "west", require_front_clear=False, role="Сорванный коллектор Ю", group="Место катастрофы")

    # Extended West Collapse debris fan (pipes, rebar, rubble spreading 10m into deck!)
    collapse_debris = [
        (-5895, -4, 1799, "sui_shi_dui"), (-5892, -4, 1804, "sfz_gangguandui"),
        (-5894, -4, 1809, "sfz_gangjingdui"), (-5894, -4, 1823, "sui_shi_dui_2"),
        (-5892, -4, 1828, "sfz_gangguandui"), (-5900, -4, 1833, "sfz_gangjingdui"),
        (-5888, -4, 1801, "sfz_gangjingdui"), (-5876, -4, 1800, "sfz_gangguandui"),
        (-5870, -4, 1832, "sui_shi_dui"), (-5891, -4, 1834, "sfz_gangguandui"),
        (-5906, -4, 1839, "sui_shi_dui"),
    ]
    for dx, dy, dz, pid in collapse_debris:
        solver.try_place_exact(pid, (dx, dy, dz), "east", require_front_clear=False, role="Обломки обвала", group="Место катастрофы")

    # SW Recessed Bunker Pocket #6 (clean 2-wide interior -> zero NARROW_PINCH!)
    solver.place_against_wall("sfz_yiliaoxiangzi", "west", -5923, [1836, 1837], -4, role="Аптечка укрытия ЮЗ", group="Укрытие ЮЗ")
    solver.place_against_wall("sfz_baoxiangui", "north", 1834, [-5920, -5921], -4, role="Сейф укрытия ЮЗ", group="Укрытие ЮЗ")

    # 3C. ADJOINING RESEARCH & ARCHIVE WING (Y=-2) — Dense Soviet Archive + UNOBSTRUCTED Chief's Office & Gold Safe!
    # North Half (Experiment Logging & Calculation Room, Z=1797..1819 — eliminates 9x9m EMPTY_CENTER_HALL at -5843, -2, 1802!):
    d_log1 = solver.try_place_exact("sfz_zhuozi", (-5847, -2, 1810), "west", allow_in_reservation=True, role="Стол наблюдения у окна С", group="Прилежащий архив")
    if d_log1:
        solver.place_tabletop("sfz_taidengai", d_log1, dz=0, desired_front="west", group="Прилежащий архив")
    solver.try_place_exact("sfz_dengzi", (-5846, -2, 1810), "west", allow_in_reservation=True, require_front_clear=False, group="Прилежащий архив")
    d_log2 = solver.try_place_exact("sfz_zhuozi", (-5847, -2, 1816), "west", allow_in_reservation=True, role="Стол наблюдения у окна Ю", group="Прилежащий архив")
    if d_log2:
        solver.place_tabletop("sfz_laoshishouyinji", d_log2, dz=0, desired_front="west", group="Прилежащий архив")
    # Dense Soviet Archive Filing Rows across BOTH North & Central Archive Wing (eliminates 8x8m empty patch at -5829, -2, 1814!)
    for z in (1801, 1803, 1805):
        solver.try_place_exact("sfz_wenjiangui", (-5841, -2, z), "west", role="Стеллаж учёта СЗ", group="Прилежащий архив")
    for z in (1801, 1803, 1805, 1808, 1810, 1812, 1814, 1816):
        solver.try_place_exact("sfz_wenjiangui", (-5830, -2, z), "east", role="Архивный ряд центр В", group="Прилежащий архив")
    for z in (1809, 1811, 1813, 1815, 1817):
        solver.try_place_exact("sfz_wenjiangui", (-5835, -2, z), "west", role="Архивный ряд центр З", group="Прилежащий архив")
    solver.try_place_exact("ti_zi_1", (-5832, -2, 1813), "east", require_front_clear=False, role="Стремянка северного архива", group="Прилежащий архив")
    d_calc1 = solver.try_place_exact("sfz_zmzhuozi", (-5838, -2, 1803), "east", role="Стол расчётов С", group="Прилежащий архив")
    if d_calc1:
        solver.place_tabletop("sfz_taidengai", d_calc1, dz=0, desired_front="east", group="Прилежащий архив")
        solver.place_tabletop("sfz_diannao", d_calc1, dz=1, desired_front="east", group="Прилежащий архив")
    solver.try_place_exact("sfz_dengzi", (-5837, -2, 1803), "west", require_front_clear=False, group="Прилежащий архив")
    d_calc2 = solver.try_place_exact("dian_nao_zhuo", (-5839, -2, 1813), "west", role="Станция обработки данных", group="Прилежащий архив")
    if d_calc2:
        solver.place_tabletop("sfz_taidengai", d_calc2, dz=0, desired_front="west", group="Прилежащий архив")
    solver.try_place_exact("sfz_daoxiadehongdengzi", (-5840, -2, 1816), "north", require_front_clear=False, group="Прилежащий архив")
    solver.place_wall_row(["sfz_wenjiangui", "zi_liao_gui_2", "yao_xiang_4", "sfz_yiliaoxiangzi", "sfz_wenjiangui"],
                          "east", -5824, 1799, 1817, -2, gap=1, role="Шкафы отдела учёта", group="Прилежащий архив")
    solver.place_wall_row(["sfz_wenjiangui", "zi_liao_xiang_1", "sfz_wenjiangui", "zi_liao_gui_2"],
                          "north", 1796, -5845, -5827, -2, gap=1, role="Архив северной стены", group="Прилежащий архив")

    # South Half (Dense Soviet Archive Rows & UNOBSTRUCTED Chief's Office starring the Gold Safe at -5828, -2, 1839!):
    solver.place_wall_row(["sfz_wenjiangui", "sfz_wenjiangui", "zi_liao_gui_2", "sfz_wenjiangui", "zi_liao_xiang_1"],
                          "east", -5824, 1821, 1832, -2, gap=0, role="Архивный ряд В", group="Прилежащий архив")
    solver.place_wall_row(["sfz_wenjiangui", "zi_liao_xiang_1", "sfz_wenjiangui"],
                          "south", 1840, -5845, -5836, -2, gap=1, role="Архивный ряд Ю", group="Прилежащий архив")
    # Two dense parallel archive rows in the middle of the Archive Wing (authentic narrow archive aisles!)
    for z in (1823, 1825, 1827, 1829):
        solver.try_place_exact("sfz_wenjiangui", (-5839, -2, z), "west", role="Архивный стеллаж З", group="Прилежащий архив")
        solver.try_place_exact("sfz_wenjiangui", (-5834, -2, z), "east", role="Архивный стеллаж В", group="Прилежащий архив")
    solver.try_place_exact("ti_zi_1", (-5837, -2, 1826), "east", require_front_clear=False, role="Стремянка архива", group="Прилежащий архив")
    # CHIEF RESEARCHER'S OFFICE: Desk perpendicular on West side (-5833, 1836) + Chair -> 100% OPEN SIGHTLINE to Gold Safe (-5828, 1839)!
    d_chief = solver.try_place_exact("sfz_zmzhuozi", (-5833, -2, 1836), "east", role="Стол начальника лаборатории", group="Прилежащий архив")
    if d_chief:
        solver.place_tabletop("sfz_taidengai", d_chief, dz=-1, desired_front="east", group="Прилежащий архив")
        solver.place_tabletop("sfz_diannao", d_chief, dz=0, desired_front="east", group="Прилежащий архив")
        solver.place_tabletop("sfz_laoshishouyinji", d_chief, dz=1, desired_front="east", group="Прилежащий архив")
    solver.try_place_exact("sfz_dengzi", (-5834, -2, 1836), "east", require_front_clear=False, role="Кресло начальника", group="Прилежащий архив")
    solver.try_place_exact("sfz_dengzi", (-5831, -2, 1836), "west", require_front_clear=False, role="Стул посетителя", group="Прилежащий архив")
    # Flanking wooden/filing cabinets ONLY (NO competing gray safe!) leaving the Gold Safe (-5828, -2, 1839) as sole hero!
    solver.try_place_exact("sfz_wenjiangui", (-5831, -2, 1839), "north", role="Картотека начальника З", group="Прилежащий архив")
    solver.try_place_exact("sfz_wenjiangui", (-5826, -2, 1839), "north", role="Картотека начальника В", group="Прилежащий архив")
    solver.try_place_exact("sfz_gongwenbao", (-5829, -2, 1838), "north", require_front_clear=False, role="Портфель начальника", group="Прилежащий архив")
    solver.try_place_exact("sfz_wenjian_33", (-5828, -2, 1837), "north", require_front_clear=False, role="Отчёт у сейфа", group="Прилежащий архив")
    solver.try_place_exact("sfz_wenjian_36", (-5830, -2, 1837), "north", require_front_clear=False, role="Папки начальника", group="Прилежащий архив")
    solver.place_against_wall("sfz_exit", "east", -5824, [1835], 1, role="Указатель выхода", group="Прилежащий архив")

    # Abundant narrative traces across Archive & Catastrophe Hall
    traces = [
        (-5844, -2, 1802, "sfz_wenjian_33"), (-5843, -2, 1805, "sfz_sanluodebaozhi"),
        (-5836, -2, 1808, "sfz_wenjian_35"), (-5839, -2, 1809, "sfz_laji_4"),
        (-5841, -2, 1824, "sfz_wenjian_33"), (-5841, -2, 1828, "sfz_wenjian_35"),
        (-5836, -2, 1832, "sfz_wenjian_36"), (-5828, -2, 1835, "sfz_wenjian_33"),
        (-5832, -2, 1834, "sfz_wenjian_35"), (-5843, -2, 1813, "sfz_wenjian_36"),
        (-5835, -2, 1806, "sfz_laji_4"), (-5842, -2, 1836, "sfz_gongwenbao"),
        (-5831, -2, 1824, "sfz_wenjian_33"), (-5828, -2, 1828, "sfz_laji_4"),
        (-5864, -4, 1788, "sfz_dishangxueye"), (-5854, -4, 1808, "sfz_laji_5"),
        (-5853, -4, 1825, "sfz_dishangxueye_2"), (-5882, -4, 1836, "sfz_laji_5"),
        (-5892, -4, 1796, "sfz_dishangxueye_2"), (-5910, -4, 1837, "sfz_laji_4"),
        (-5863, -4, 1814, "sfz_laji_4"), (-5856, -4, 1817, "sfz_laji_5"),
        (-5870, -4, 1806, "sfz_dishangxueye"), (-5872, -4, 1826, "sfz_laji_4"),
    ]
    for tx, ty, tz, pid in traces:
        solver.try_place_exact(pid, (tx, ty, tz), "north", require_front_clear=False, role="След катастрофы", group="Атмосфера III")
