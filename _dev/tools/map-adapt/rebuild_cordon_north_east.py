"""Cordon North Industrial Yard — East Sector (Svalka-Tier Full Rebuild).

Disjoint ownership (strictly enforced by DisjointWorkbench):
  - Box A (North Zone): X=-4352..-4205, Y=80..112, Z=2995..3047
  - Box B (East Zone):  X=-4254..-4205, Y=80..112, Z=3048..3160

Key architectural assemblies:
  1. REAL North KPP on the real north road (X=-4304..-4296, Z=3005..3020):
     fills legacy Y=82..84 road pit to Y=85, preserves continuous 9m roadway to Z=3047
     (joining Central Avenue at Z=3048) & west exterior road (Z=3000..3006),
     monumental brutalist concrete road canopy (X=-4306..-4294), open gate + raised boom,
     and 2-story concrete guardhouse + cantilevered 2F pillbox off to the east (X=-4293..-4282)
     with grounded interior stairs and rooftop antenna.
  2. Usable Soviet Concrete Helipad & Dispatch Kiosk (X=-4348..-4306, Z=3013..3046):
     full rotor-clearance tree/canopy purge, flush Y=85 concrete pad (X=-4339..-4317, Z=3020..3042)
     with crisp H markings, 8 perimeter sfz_jingdeng beacons, NW wind-sock/beacon mast,
     panoramic West-facing dispatch kiosk (X=-4314..-4307, Z=3021..3028), and ground-support skid.
  3. Fuel Tank Farm & E-W Drive-Through Truck Fueling Canopy (X=-4245..-4216, Z=3013..3047):
     concrete containment bund, 2 horizontal cylindrical steel tanks on concrete cradles,
     weathered steel maintenance catwalk (ZERO orange_concrete!) + railed stairs,
     brick pump/generator shed, continuous grounded overhead steel pipe rack -> fueling island,
     and E-W drive-through fueling canopy with Svalka-grade ZIL-130 flatbed utility truck.
  4. North Yard Staging & East Alley (X=-4254..-4247, Z=3048..3154):
     complete demolition of legacy West Annex / APC / log stacks / signs; 100% open paved concrete
     at Y=85 joining Builder 02 at X=-4255 cleanly for full truck turning into both E1 gates.
  5. Giant Industrial Hangar E1 (X=-4246..-4217, Z=3068..3146 — 30x79m, 6 modular 13m bays):
     Svalka Depot/Motor Yard architectural grammar: weathered brick & precast concrete pilasters,
     6-bay watertight FramedBlocks sawtooth clerestory roof, monolithic cross-beams,
     TWO 5x5 West truck gates opening 100% into unobstructed bays (Bay 2 with E-W inspection pit
     & ZIL-131 repair truck under overhead bridge crane hoist; Bay 5 clear cargo drive-in bay),
     heavy machining/lathe & engine-overhaul bays, North glazed foreman office + East catwalk gallery
     with TWO grounded railed East-wall staircases, and South service exit linked to East Alley
     and a real South Perimeter Service Gate (X=-4234..-4232, Z=3154).
  6. 100% HD STALKER_X256 allowlist — ZERO black_concrete, green_terracotta, orange_concrete,
     cyan_wool, purple_wool, quartz_block, sponge, emerald_block, cobweb, chain, or vanilla 16x16.
     Every electrical line uses continuous raidpack:bunker_cable connecting real panels to deng_1.
"""
from __future__ import annotations

import argparse
import json
import math
import shutil
import sys
from collections import Counter
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_STUDIO, MAP_ADAPT):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from arch_kit import StudioWorkbench, commit_workbench, det_hash  # noqa: E402
from dress_agroprom import AIR, WorldView, stage_plan, state  # noqa: E402
from nbtlib import get  # noqa: E402
from scene_assets import WORLD_DEFAULT  # noqa: E402
from vignettes import (  # noqa: E402
    place_archive_wall,
    place_debris_for_theme,
    place_operator_desk,
    place_substation_bay,
    place_warehouse_wall,
)

# Exact disjoint ownership envelopes
BOX_A = (-4352, -4205, 80, 112, 2995, 3047)  # North Zone: KPP, Helipad, Fuel Farm, North Apron
BOX_B = (-4254, -4205, 80, 112, 3048, 3160)  # East Zone: East half of East Alley, E1, East/South Perimeter
ALLOWED_BOUNDS = (-4352, -4205, 80, 112, 2995, 3160)

VERIFY_BBOX_NORTH = (-4350, -4212, 82, 106, 2996, 3047)
VERIFY_BBOX_EAST = (-4254, -4212, 82, 107, 3048, 3158)
VERIFY_BBOX_E1_INDOOR = (-4246, -4217, 82, 105, 3068, 3146)

GROUND_Y = 85  # Yard concrete / asphalt surface elevation
FLOOR_Y = 86   # Player standing Y


def up_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='up' depths (NW, SW, SE, NE) for an East-West slope."""
    return (dw, dw, de, de)


def up_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='up' depths (NW, SW, SE, NE) for a North-South slope."""
    return (dn, ds, ds, dn)


def down_ew(dw: int, de: int) -> tuple[int, int, int, int]:
    """face='down' depths (SW, NW, NE, SE) for an East-West slope."""
    return (dw, dw, de, de)


def down_ns(dn: int, ds: int) -> tuple[int, int, int, int]:
    """face='down' depths (SW, NW, NE, SE) for a North-South slope."""
    return (ds, dn, dn, ds)


def _in_box(p: tuple[int, int, int], box: tuple[int, int, int, int, int, int]) -> bool:
    return box[0] <= p[0] <= box[1] and box[2] <= p[1] <= box[3] and box[4] <= p[2] <= box[5]


def make_framed_post_be(x: int, y: int, z: int, camo_mat: str) -> dict:
    full = camo_mat if ":" in camo_mat else f"minecraft:{camo_mat}"
    return {
        "id": (8, "framedblocks:framed_tile"),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "keepPacked": (1, 0),
        "camo": (10, {
            "type": (8, "framedblocks:block"),
            "state": (10, {"Name": (8, full)}),
        }),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforcement": (1, 0),
        "emissive": (1, 0),
    }


# Strictly avoided / banned visual blocks (enforced at write time!)
BANNED_VISUAL_MATS = {
    "minecraft:black_concrete",
    "minecraft:green_terracotta",
    "minecraft:orange_concrete",
    "minecraft:cyan_wool",
    "minecraft:purple_wool",
    "minecraft:quartz_block",
    "minecraft:sponge",
    "minecraft:emerald_block",
    "minecraft:gold_block",
    "minecraft:diamond_block",
    "minecraft:lapis_block",
    "minecraft:melon",
    "minecraft:pumpkin",
    "minecraft:crafting_table",
    "minecraft:cobweb",
    "minecraft:oak_fence",
    "minecraft:oak_door",
    "minecraft:chain",
    "minecraft:redstone_lamp",
    "minecraft:barrel",
    "minecraft:coal_block",
}


class DisjointWorkbench(StudioWorkbench):
    """StudioWorkbench enforcing the exact disjoint union BOX_A | BOX_B and banned-texture gate."""

    def __init__(self, view: WorldView):
        super().__init__(view, ALLOWED_BOUNDS, strict_hd=True)
        self.critical_props_verified: list[str] = []

    def in_bounds(self, p: tuple[int, int, int]) -> bool:
        return _in_box(p, BOX_A) or _in_box(p, BOX_B)

    def put(self, p: tuple[int, int, int], block: dict, entity: dict | None = None, *, force: bool = False):
        new_name = get(block, "Name")
        assert new_name not in BANNED_VISUAL_MATS, f"Banned visual material {new_name} at {p}"
        if new_name.startswith("framedblocks:") and entity:
            camo = get(get(get(entity, "camo", {}), "state", {}), "Name", "")
            assert camo not in BANNED_VISUAL_MATS, f"Banned framed camo {camo} at {p}"
        super().put(p, block, entity, force=force)

    def put_post(self, p: tuple[int, int, int], material: str, axis: str = "y"):
        self.put(
            p,
            state("framedblocks:framed_post", axis=axis, glowing="false", solid="false", waterlogged="false"),
            make_framed_post_be(*p, material),
        )
        self.features["framed_posts"] += 1

    def glass_pane(self, x: int, y: int, z: int, axis: str, stained: bool = False):
        n = s = "true" if axis == "z" else "false"
        e = w = "true" if axis == "x" else "false"
        # Both glass_pane (62% alpha cutout) and light_gray_stained_glass_pane (66% cutout) are crystal-clear HD!
        mat = "light_gray_stained_glass_pane" if stained else "glass_pane"
        self.set_block(x, y, z, mat, north=n, south=s, east=e, west=w, waterlogged="false")

    def iron_bar(self, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
        self.set_block(
            x, y, z, "iron_bars",
            north="true" if n else "false",
            south="true" if s else "false",
            east="true" if e else "false",
            west="true" if w else "false",
            waterlogged="false",
        )

    def place_lamp(self, pos: tuple[int, int, int], facing: str = "south", *, group: str, role: str = "Светильник"):
        ok = self.place_prop("deng_1", pos, facing, role=role, group=group, allow_floating=True)
        assert ok, f"CRITICAL LAMP FAILED TO PLACE: deng_1 at {pos} (above={self.name((pos[0], pos[1]+1, pos[2]))}, cur={self.name(pos)})"
        self.critical_props_verified.append(f"deng_1@{pos}")

    def place_open_iron_door(self, x: int, y_floor: int, z: int, facing: str, hinge: str):
        """Place a 2-block-tall open hinged steel iron_door folding flush against its solid jamb."""
        for half, dy in (("lower", 0), ("upper", 1)):
            self.set_block(
                x, y_floor + dy, z, "iron_door",
                facing=facing, half=half, hinge=hinge, open="true", powered="false",
            )
        self.features["iron_doors"] += 1

    def cable_line(self, start: tuple[int, int, int], end: tuple[int, int, int], mount: str, *, min_len: int = 1):
        """Place raidpack:bunker_cable segment (allows short vertical taps connected to continuous runs)."""
        x0, y0, z0 = start
        x1, y1, z1 = end
        changed = sum(1 for a, b in ((x0, x1), (y0, y1), (z0, z1)) if a != b)
        assert changed <= 1, f"cable_line must be axis-aligned: {start} -> {end}"
        if x0 != x1:
            axis = "x"
            step = 1 if x1 >= x0 else -1
            coords = [(x, y0, z0) for x in range(x0, x1 + step, step)]
        elif y0 != y1:
            axis = "y"
            step = 1 if y1 >= y0 else -1
            coords = [(x0, y, z0) for y in range(y0, y1 + step, step)]
        else:
            axis = "z"
            step = 1 if z1 >= z0 else -1
            coords = [(x0, y0, z) for z in range(z0, z1 + step, step)]
        assert len(coords) >= min_len, f"Cable segment too short: {start}->{end}"
        back_vec = {
            "wall_north": (0, 0, -1), "wall_south": (0, 0, 1),
            "wall_west": (-1, 0, 0), "wall_east": (1, 0, 0),
            "ceiling": (0, 1, 0),
        }[mount]
        placed = 0
        for p in coords:
            bx, by, bz = p[0] + back_vec[0], p[1] + back_vec[1], p[2] + back_vec[2]
            if self.name((bx, by, bz)) in AIR and not (axis == "y" and self.name((p[0], p[1] + 1, p[2])) == "raidpack:bunker_cable"):
                continue
            if self.name(p) in AIR:
                self.set_block(*p, "raidpack:bunker_cable", axis=axis, mount=mount)
                placed += 1
        self.features["bunker_cables"] += placed
        return placed


def _clear_box(wb: DisjointWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    for x in range(x0, x1 + 1):
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                p = (x, y, z)
                if not wb.in_bounds(p):
                    continue
                orig = wb.view.block(p)
                on = get(orig, "Name", "")
                if on.startswith(("examplemod:", "raidpack:")) or on in ("minecraft:chest", "minecraft:ender_chest"):
                    continue
                wb.allow_protected.add(p)
                if wb.name(p) not in AIR:
                    wb.put(p, state("air"), force=True)


def _clear_foliage_and_legacy(wb: DisjointWorkbench, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int):
    """Strip trees, leaves, cobwebs, vanilla signs, melons, and legacy debris cleanly."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                p = (x, y, z)
                if not wb.in_bounds(p):
                    continue
                n = wb.name(p)
                if n in AIR:
                    continue
                if (
                    "leaves" in n
                    or "_log" in n
                    or "cobweb" in n
                    or "sign" in n
                    or n in (
                        "minecraft:grass", "minecraft:tall_grass", "minecraft:fern",
                        "minecraft:large_fern", "minecraft:dandelion", "minecraft:poppy",
                        "minecraft:vine", "minecraft:melon", "minecraft:oak_fence",
                        "minecraft:crafting_table", "minecraft:detector_rail",
                    )
                ):
                    wb.allow_protected.add(p)
                    wb.put(p, state("air"), force=True)


def _yard_concrete(x: int, z: int, *, salt: int = 17, wear: bool = False) -> str:
    """Coherent Soviet poured-concrete yard slab texture (ZERO 1x1 checkerboard noise)."""
    # Large 6x6 concrete expansion slab grid + smooth macro oil/moisture wave
    wave = math.sin(x * 0.16 + salt) * math.cos(z * 0.15 - salt * 0.4)
    if wear and wave > 0.22:
        return "clay"
    if wave > 0.58:
        return "clay"
    if (x % 6 == 0 or z % 6 == 0) and det_hash(x, GROUND_Y, z, salt + 3) < 0.65:
        return "stone"
    return "smooth_stone"


def _brick_wall(x: int, y: int, z: int, salt: int = 41) -> str:
    h = det_hash(x * 3 + y * 5, y, z * 7, salt)
    if h < 0.10:
        return "cracked_stone_bricks"
    if h < 0.18:
        return "granite"
    return "bricks"


def _roof_metal(x: int, z: int, salt: int = 91) -> str:
    """Muted weathered Soviet corrugated steel roofing (ZERO glaring orange brown_wool!)."""
    wave = math.sin(x * 0.18 + salt) + math.cos(z * 0.14 - salt * 0.5)
    if wave > 0.85:
        return "terracotta"
    if wave < -0.65 or (x % 6 == 0):
        return "cyan_terracotta"
    return "nether_bricks"


def _must(item, desc: str, wb: DisjointWorkbench, solver=None):
    if item is None or (isinstance(item, list) and len(item) == 0):
        rej = solver.rejected[-6:] if solver is not None else []
        raise AssertionError(f"CRITICAL PROP FAILED TO PLACE: {desc} | recent_rejects={rej}")
    if isinstance(item, list):
        for it in item:
            wb.critical_props_verified.append(f"{it.pid}@{it.pos}")
    else:
        wb.critical_props_verified.append(f"{item.pid}@{item.pos}")
    return item


# =============================================================================
# VEHICLE BUILDERS (SVALKA DEPOT / MOTOR YARD GRADE — ZERO BANNED MATERIALS!)
# =============================================================================

def build_zil130_flatbed_truck(wb: DisjointWorkbench, x_front: int, z_center: int, *, facing_west: bool = True):
    """Build a Svalka-tier sculpted Soviet ZIL-130 flatbed utility truck (13x5, Y=86..89).

    Sculpted FramedBlocks rubber tires with recessed wheel-arch fenders, slim low steel bumper,
    slatted Soviet radiator grille (dropper) + headlights, sloped tapered metal hood,
    transparent glass_pane cab glazing, and timber drop-side flatbed.
    ZERO black_concrete, ZERO green_terracotta, ZERO cyan_wool!
    """
    sign = 1 if facing_west else -1  # u=0 is front bumper, u=12 is rear tailboard
    front_dir = "west" if facing_west else "east"
    front_back_face = "east" if facing_west else "west"

    def tpos(u: int, y: int, v: int) -> tuple[int, int, int]:
        return (x_front + sign * u, y, z_center + v)

    xs = [x_front + sign * u for u in range(13)]
    _clear_box(wb, min(xs), max(xs), FLOOR_Y, FLOOR_Y + 3, z_center - 2, z_center + 2)
    for u in range(13):
        for v in (-2, -1, 0, 1, 2):
            tx, _, tz = tpos(u, GROUND_Y, v)
            wb.set_block(tx, GROUND_Y, tz, "clay" if (1 <= u <= 11 and -1 <= v <= 1) else "smooth_stone")

    TIRE = "black_wool"
    FRAME = "redstone_ore"
    CAB = "cyan_terracotta"
    TRIM = "gray_wool"
    RUST = "nether_bricks"

    # Y=86: Sculpted rubber tires (u=1..2 front, u=10..11 rear) + raised front steel bumper + chassis rails
    for u in range(13):
        for v in (-2, -1, 0, 1, 2):
            is_edge = abs(v) == 2
            if is_edge and u in (1, 2, 10, 11):
                # Chamfered rubber tires so wheel wells read as rounded arches, not bulky cubes!
                wb.put_collapsible(tpos(u, FLOOR_Y, v), TIRE, "up", (14, 14, 14, 14))
            elif u == 0 and abs(v) <= 1:
                # Slim raised front steel bumper at Y=86 (5/16 deep against grille face, never dragging on asphalt!)
                wb.put_collapsible(tpos(u, FLOOR_Y, v), FRAME, front_back_face, (5, 5, 5, 5))
            elif u == 12 and not is_edge:
                wb.put_collapsible(tpos(u, FLOOR_Y, v), FRAME, "down", (6, 6, 6, 6))
            elif abs(v) == 1 and 1 <= u <= 11:
                wb.put_collapsible(tpos(u, FLOOR_Y, v), FRAME, "down", (7, 7, 7, 7))
            elif v == 0 and u in (1, 2, 10, 11):
                wb.put_collapsible(tpos(u, FLOOR_Y, v), RUST, "down", (6, 6, 6, 6))
            elif is_edge and u == 4:
                # Side fuel tank / battery box slung under cab
                wb.put_collapsible(tpos(u, FLOOR_Y, v), RUST, "down", (7, 7, 7, 7))

    # Sloped Metal Hood (u=1..2, Y=87..88): slatted Soviet radiator grille + stone_button headlights + curved fenders!
    wb.set_block(*tpos(1, FLOOR_Y + 1, 0), "dropper", facing=front_dir, triggered="false")  # Slatted radiator grille!
    for v in (-1, 1):
        # Solid headlamp cowl (u=1) and engine hood sides (u=2) flanking radiator grille
        wb.set_block(*tpos(1, FLOOR_Y + 1, v), CAB)
        wb.set_block(*tpos(2, FLOOR_Y + 1, v), CAB)
        # Compact circular-profile headlight buttons mounted flush on front cowl (Motor Yard standard!)
        wb.set_block(*tpos(0, FLOOR_Y + 1, v), "stone_button", face="wall", facing=front_dir, powered="false")
    wb.set_block(*tpos(2, FLOOR_Y + 1, 0), TRIM)
    # Iconic raised rounded ZIL-130 center hood crest (2/16 -> 4/16 taper rising toward windshield!)
    wb.put_collapsible(tpos(1, FLOOR_Y + 2, 0), TRIM, "up", up_ew(1, 3) if facing_west else up_ew(3, 1))
    wb.put_collapsible(tpos(2, FLOOR_Y + 2, 0), CAB, "up", up_ew(3, 5) if facing_west else up_ew(5, 3))
    # Recessed curved front wheel-arch fenders over front tires (u=1..2, v=+-2)
    for v in (-2, 2):
        # Front fender lip slopes down toward bumper; rear fender arches cleanly over tire into cab step
        wb.put_collapsible(tpos(1, FLOOR_Y + 1, v), CAB, "up", up_ew(3, 10) if facing_west else up_ew(10, 3))
        wb.put_collapsible(tpos(2, FLOOR_Y + 1, v), CAB, "up", up_ew(10, 12) if facing_west else up_ew(12, 10))

    # Cab (u=3..5, Y=87..89): solid doors, running boards, transparent glass_pane windshield/windows, rounded roof
    for u in (3, 4, 5):
        for v in (-1, 0, 1):
            wb.set_block(*tpos(u, FLOOR_Y + 1, v), CAB if u != 4 else TRIM)
        if u == 4:
            wb.put_collapsible(tpos(u, FLOOR_Y + 1, -2), FRAME, "up", (4, 4, 4, 4))
            wb.put_collapsible(tpos(u, FLOOR_Y + 1, 2), FRAME, "up", (4, 4, 4, 4))
    # Upper cab glazing Y=88 (transparent glass_pane windshield & side windows!)
    for v in (-1, 0, 1):
        wb.set_block(*tpos(5, FLOOR_Y + 2, v), CAB)  # solid cab rear bulkhead
    for v in (-1, 1):
        wb.glass_pane(*tpos(4, FLOOR_Y + 2, v), "x", stained=True)
        wb.glass_pane(*tpos(3, FLOOR_Y + 2, v), "z", stained=True)
    wb.set_block(*tpos(4, FLOOR_Y + 2, 0), TIRE)  # cab interior dark seat/dash
    wb.put_post(tpos(3, FLOOR_Y + 2, 0), CAB, axis="y")  # split windshield center mullion
    # Rounded cab roof Y=89
    for u in (3, 4, 5):
        wb.put_collapsible(tpos(u, FLOOR_Y + 3, -1), CAB if u != 4 else TRIM, "up", up_ns(5, 11))
        wb.put_collapsible(tpos(u, FLOOR_Y + 3, 0), CAB if u != 4 else TRIM, "up", (12, 12, 12, 12))
        wb.put_collapsible(tpos(u, FLOOR_Y + 3, 1), CAB if u != 4 else TRIM, "up", up_ns(11, 5))

    # Wooden drop-side flatbed (u=6..12, Y=87..88) + rear wheel-arch mudguards + timber/crate cargo
    for u in range(6, 13):
        for v in (-2, -1, 0, 1, 2):
            is_edge = abs(v) == 2
            if is_edge and u in (10, 11):
                wb.put_collapsible(tpos(u, FLOOR_Y + 1, v), RUST, "down", (7, 7, 7, 7))
            else:
                wb.set_block(*tpos(u, FLOOR_Y + 1, v), "spruce_wood" if (is_edge or u in (6, 12)) else "spruce_planks")
            if is_edge or u in (6, 12):
                wb.put_collapsible(tpos(u, FLOOR_Y + 2, v), "spruce_planks" if u != 6 else RUST, "up", (9, 9, 9, 9))
    for u in (7, 8, 9):
        wb.set_block(*tpos(u, FLOOR_Y + 2, -1), "spruce_wood", axis="x")
    for u in (8, 9, 10):
        wb.set_block(*tpos(u, FLOOR_Y + 2, 1), "terracotta" if u == 9 else "nether_bricks")
    wb.features["trucks"] += 1


def build_zil131_repair_truck(wb: DisjointWorkbench, x_front: int, z_center: int):
    """Build a Svalka Motor Yard-grade ZIL-131 repair truck facing WEST over E1 inspection pit.

    Spans X = x_front..x_front+11 (12m long), Z = z_center-2..z_center+2 (5m wide).
    Sculpted FramedBlocks rubber tires grounded on pit curbs, recessed wheel-arch fenders,
    slim low steel bumper, slatted Soviet radiator grille + headlights, exposed engine block
    under popped sloped metal hood directly beneath the overhead bridge crane hoist!
    ZERO black_concrete, ZERO green_terracotta, ZERO cyan_wool!
    """
    def tpos(u: int, y: int, v: int) -> tuple[int, int, int]:
        return (x_front + u, y, z_center + v)

    TIRE = "black_wool"
    FRAME = "redstone_ore"
    CAB = "cyan_terracotta"
    RUST = "nether_bricks"
    STEEL = "gray_wool"
    TARP = "lapis_ore"  # crumpled olive military canvas tarp in STALKER_X256!

    # 6 Sculpted Tires grounded cleanly on pit curbs (v=-2 and v=+2, axles at u=2, u=8, u=10)
    for u in (2, 8, 10):
        for v in (-2, 2):
            wb.put_collapsible(tpos(u, FLOOR_Y, v), TIRE, "up", (14, 14, 14, 14))

    # Raised steel chassis rails spanning OVER the inspection pit at Y=86 (face='down', depths=5 -> 3.69m clearance!)
    for u in range(0, 12):
        for v in (-1, 0, 1):
            wb.put_collapsible(tpos(u, FLOOR_Y, v), FRAME if v != 0 else RUST, "down", (5, 5, 5, 5))

    # Full 3-wide heavy front steel bumper (u=0, Y=87) + compact stone_button headlights (u=0, Y=88, v=+-1)
    for v in (-1, 0, 1):
        wb.put_collapsible(tpos(0, FLOOR_Y + 1, v), FRAME, "east", (5, 5, 5, 5))

    # Front Engine Bay: slatted radiator grille (dropper facing west!) + recessed wheel-arch fenders + exposed engine!
    for u in (1, 2, 3):
        for v in (-1, 0, 1):
            wb.set_block(*tpos(u, FLOOR_Y + 1, v), CAB if v != 0 else STEEL)
    # Recessed curved wheel-arch fenders over front tires (u=1..3, v=+-2, Y=87)
    for v in (-2, 2):
        wb.put_collapsible(tpos(1, FLOOR_Y + 1, v), CAB, "up", up_ew(3, 10))
        wb.put_collapsible(tpos(2, FLOOR_Y + 1, v), CAB, "up", up_ew(10, 13))
        wb.put_collapsible(tpos(3, FLOOR_Y + 1, v), CAB, "up", up_ew(13, 8))
    # Slatted Soviet radiator grille (u=1, v=0, Y=88) + exposed matte-iron engine block (u=2..3, v=0)
    wb.set_block(*tpos(1, FLOOR_Y + 2, 0), "dropper", facing="west", triggered="false")
    wb.set_block(*tpos(2, FLOOR_Y + 2, 0), "iron_block")
    wb.set_block(*tpos(3, FLOOR_Y + 2, 0), RUST)
    for v in (-1, 1):
        wb.set_block(*tpos(1, FLOOR_Y + 2, v), CAB)  # Solid front headlight cowl flanking radiator grille
        wb.set_block(*tpos(0, FLOOR_Y + 2, v), "stone_button", face="wall", facing="west", powered="false")
        wb.put_collapsible(tpos(2, FLOOR_Y + 2, v), CAB, "up", up_ew(10, 10))
        wb.put_collapsible(tpos(3, FLOOR_Y + 2, v), CAB, "up", up_ew(10, 12))
    # Popped-open thin sloped metal hood lid angled up toward windshield (u=2..3, Y=89)
    for v in (-1, 0, 1):
        wb.put_collapsible(tpos(2, FLOOR_Y + 3, v), CAB, "up", up_ew(15, 10))
        wb.put_collapsible(tpos(3, FLOOR_Y + 3, v), CAB, "up", up_ew(10, 3))

    # Military Cab (u=4..6, Y=87..90)
    for u in (4, 5, 6):
        for v in (-1, 0, 1):
            wb.set_block(*tpos(u, FLOOR_Y + 1, v), CAB)
            wb.set_block(*tpos(u, FLOOR_Y + 2, v), CAB if (u != 5 or v != 0) else TIRE)
            wb.put_collapsible(tpos(u, FLOOR_Y + 4, v), CAB, "up", (4, 4, 4, 4))
    for v in (-2, 2):
        wb.put_collapsible(tpos(5, FLOOR_Y + 1, v), FRAME, "up", (3, 3, 3, 3))
    # Cab rear wall + transparent side windows + split front windshield at u=4
    for v in (-1, 0, 1):
        wb.set_block(*tpos(6, FLOOR_Y + 3, v), CAB)
    for v in (-1, 1):
        wb.glass_pane(*tpos(5, FLOOR_Y + 3, v), "x", stained=True)
        wb.glass_pane(*tpos(4, FLOOR_Y + 3, v), "z", stained=True)
    wb.put_post(tpos(4, FLOOR_Y + 3, 0), CAB, axis="y")

    # Rear Cargo Bed & Olive Military Canvas Hoop-Tilt Canopy (u=7..11, Y=87..90)
    for u in range(7, 12):
        for v in (-2, -1, 0, 1, 2):
            if abs(v) == 2:
                wb.put_collapsible(tpos(u, FLOOR_Y + 1, v), RUST, "down", (7, 7, 7, 7))
            else:
                wb.set_block(*tpos(u, FLOOR_Y + 1, v), "spruce_planks")
        if u in (7, 11):
            wb.set_block(*tpos(u, FLOOR_Y + 2, -2), RUST)
            wb.set_block(*tpos(u, FLOOR_Y + 2, 2), RUST)
        else:
            wb.put_collapsible(tpos(u, FLOOR_Y + 2, -2), RUST, "south", (4, 4, 4, 4))
            if u not in (9, 10):
                wb.put_collapsible(tpos(u, FLOOR_Y + 2, 2), RUST, "north", (4, 4, 4, 4))
        wb.put_collapsible(tpos(u, FLOOR_Y + 3, -2), TARP, "south", (4, 4, 4, 4))
        wb.put_collapsible(tpos(u, FLOOR_Y + 3, 2), TARP, "north", (4, 4, 4, 4))
        wb.put_collapsible(tpos(u, FLOOR_Y + 4, -2), TARP, "up", up_ns(4, 12))
        wb.put_collapsible(tpos(u, FLOOR_Y + 4, 2), TARP, "up", up_ns(12, 4))
        for v in (-1, 0, 1):
            wb.put_collapsible(tpos(u, FLOOR_Y + 4, v), TARP, "up", (12, 12, 12, 12))
    for v in (-1, 0, 1):
        wb.set_block(*tpos(7, FLOOR_Y + 2, v), RUST)
        wb.set_block(*tpos(7, FLOOR_Y + 3, v), TARP)
        wb.put_collapsible(tpos(11, FLOOR_Y + 2, v), RUST, "west", (4, 4, 4, 4))
    wb.features["trucks"] += 1


# =============================================================================
# PERIMETER WALL UPGRADE (PO-2 RIBBED CONCRETE, ZERO COBWEB!)
# =============================================================================

def _build_po2_wall_column(wb: DisjointWorkbench, x: int, z: int, *, is_pier: bool, along_x: bool):
    """Build a crisp Soviet PO-2 concrete perimeter wall column (Y=85..90, zero cobweb!)."""
    wb.set_block(x, GROUND_Y - 1, z, "stone")
    wb.set_block(x, GROUND_Y, z, "chiseled_stone_bricks")
    for y in range(FLOOR_Y, 92):
        wb.allow_protected.add((x, y, z))
    if is_pier:
        wb.set_block(x, 86, z, "magenta_wool")
        wb.set_block(x, 87, z, "stone_bricks")
        wb.set_block(x, 88, z, "gray_wool")
        wb.set_block(x, 89, z, "stone_bricks")
        wb.put_collapsible((x, 90, z), "stone_bricks", "up", (5, 5, 5, 5))
        wb.set_block(x, 91, z, "air")
    else:
        wb.set_block(x, 86, z, "magenta_wool")
        # Alternate Soviet PO-2 diagonal-ribbed panel (brown_terracotta) & relief panel (coal_ore)
        panel_mat = "brown_terracotta" if ((x + z) // 3) % 2 == 0 else "coal_ore"
        wb.set_block(x, 87, z, panel_mat)
        wb.set_block(x, 88, z, panel_mat)
        wb.set_block(x, 89, z, "stone_bricks")
        wb.iron_bar(x, 90, z, e=along_x, w=along_x, n=not along_x, s=not along_x)
        wb.set_block(x, 91, z, "air")


def build_perimeter_walls(wb: DisjointWorkbench):
    """Upgrade North (Z=3010), East (X=-4214), and South (Z=3154) perimeter walls (zero cobweb!)."""
    # North Perimeter Wall West of KPP (X=-4352..-4307, Z=3010)
    for x in range(-4352, -4306):
        is_pier = (x in (-4352, -4307)) or ((x + 4352) % 6 == 0)
        _build_po2_wall_column(wb, x, 3010, is_pier=is_pier, along_x=True)

    # North Perimeter Wall East of KPP Guardhouse (X=-4281..-4214, Z=3010)
    for x in range(-4281, -4213):
        is_pier = (x in (-4281, -4214)) or ((x + 4281) % 6 == 0)
        _build_po2_wall_column(wb, x, 3010, is_pier=is_pier, along_x=True)

    # East Perimeter Wall (X=-4214, Z=3011..3154)
    for z in range(3011, 3155):
        is_pier = (z in (3011, 3154)) or ((z - 3010) % 7 == 0)
        _build_po2_wall_column(wb, -4214, z, is_pier=is_pier, along_x=False)

    # South Perimeter Wall (Z=3154, X=-4254..-4215) with REAL 3-wide Service Gate at X=-4234..-4232!
    for x in range(-4254, -4214):
        if -4234 <= x <= -4232:
            # Open paved pedestrian/service gate!
            _clear_box(wb, x, x, FLOOR_Y, 92, 3153, 3155)
            wb.set_block(x, GROUND_Y, 3154, "chiseled_stone_bricks")
            continue
        if x in (-4235, -4231):
            # Battered concrete gate piers with hazard stripe
            wb.set_block(x, GROUND_Y, 3154, "stone_bricks")
            wb.set_block(x, 86, 3154, "magenta_wool")
            wb.set_block(x, 87, 3154, "emerald_ore")
            wb.set_block(x, 88, 3154, "stone_bricks")
            wb.set_block(x, 89, 3154, "stone_bricks")
            wb.put_collapsible((x, 90, 3154), "stone_bricks", "up", (6, 6, 6, 6))
            wb.set_block(x, 91, 3154, "air")
            continue
        is_pier = (x in (-4254,)) or ((x + 4254) % 6 == 0)
        _build_po2_wall_column(wb, x, 3154, is_pier=is_pier, along_x=True)

    # Clean concrete approach path outside South Service Gate (Z=3155..3160, X=-4235..-4231) & clear encroaching south leaves
    _clear_foliage_and_legacy(wb, -4254, -4214, FLOOR_Y, 108, 3155, 3160)
    for x in range(-4235, -4230):
        for z in range(3155, 3161):
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            wb.set_block(x, GROUND_Y, z, "smooth_stone" if -4234 <= x <= -4232 else "cobblestone")


# =============================================================================
# ZONE 1: REAL NORTH KPP ON THE REAL NORTH ROAD (X=-4306..-4282, Z=2995..3025)
# =============================================================================

def build_north_kpp_and_road(wb: DisjointWorkbench):
    """Build Svalka South-KPP-grade North KPP directly on the real north road X=-4304..-4296."""
    # 1. Complete purge of legacy quartz guardhouse, broken wooden bridge, road pit traps & cobwebs
    #    Keep X >= -4307 so we never touch Helipad APU skid at X=-4308!
    _clear_box(wb, -4307, -4280, FLOOR_Y, 104, 3004, 3020)
    _clear_foliage_and_legacy(wb, -4307, -4278, FLOOR_Y, 108, 2995, 3025)

    # 2. Fill legacy Y=80..84 road ditch/pit & sub-road hollows SOLIDLY and pave continuous 9m North Road (X=-4304..-4296, Z=2995..3047)
    for x in range(-4306, -4294):
        for z in range(2995, 3048):
            for y in range(80, GROUND_Y):
                cur_sub = wb.name((x, y, z))
                if cur_sub in AIR or cur_sub.startswith("framedblocks:") or "oak" in cur_sub or "slab" in cur_sub:
                    wb.allow_protected.add((x, y, z))
                    wb.put((x, y, z), state("stone"), force=True)
            wb.allow_protected.add((x, GROUND_Y, z))
            if -4304 <= x <= -4296:
                # Feather the North approach road (Z=2995..2999) organically into existing mossy-cobble north highway!
                if z <= 2999:
                    h_r = det_hash(x * 3, 85, z * 5, 19)
                    blend_t = (z - 2995) / 5.0  # 0.0 at Z=2995 -> 0.8 at Z=2999
                    if x in (-4304, -4296) and h_r > blend_t:
                        mat = "mossy_cobblestone" if h_r > 0.55 else "cobblestone"
                    elif h_r > blend_t + 0.25:
                        mat = "cobblestone" if h_r < 0.72 else "gravel"
                    elif x in (-4302, -4298):
                        mat = "clay"
                    else:
                        mat = "stone" if h_r < 0.5 else "smooth_stone"
                elif x in (-4302, -4298):
                    mat = "clay"  # Coherent dark tire wheel-tracks!
                elif x in (-4304, -4296):
                    mat = "andesite" if (z % 3 != 0) else "cobblestone"
                else:
                    mat = "stone" if (z % 4 == 0) else "smooth_stone"
                wb.put((x, GROUND_Y, z), state(mat), force=True)
            else:
                # Shoulder curbing cleanly blending into yard/grass
                if z >= 3011:
                    wb.put((x, GROUND_Y, z), state("smooth_stone"), force=True)
                elif z >= 3006:
                    wb.put((x, GROUND_Y, z), state("cobblestone"), force=True)

    # Keep West Exterior Perimeter Road (X=-4352..-4305, Z=3000..3006) smooth & unobstructed at Y=85
    for x in range(-4352, -4305):
        for z in range(3000, 3007):
            wb.allow_protected.add((x, GROUND_Y, z))
            if wb.name((x, GROUND_Y, z)) in AIR:
                wb.put((x, GROUND_Y, z), state("cobblestone"), force=True)
            for y in range(FLOOR_Y, 92):
                if wb.name((x, y, z)) not in AIR and "leaves" not in wb.name((x, y, z)):
                    pass
    _clear_foliage_and_legacy(wb, -4352, -4305, FLOOR_Y, 108, 3000, 3009)

    # 3. MONUMENTAL BRUTALIST CONCRETE ROAD CANOPY OVER ROAD (X=-4306..-4294, Z=3007..3015, Y=86..94)
    # Four grounded piers OUTSIDE the 9m road lane: X=-4306 & X=-4294 at Z=3008 & Z=3014
    for px in (-4306, -4294):
        for pz in (3008, 3014):
            wb.set_block(px, GROUND_Y, pz, "stone_bricks")
            for y in range(86, 92):
                if y == 86:
                    mat = "magenta_wool"
                elif y in (87, 88):
                    mat = "emerald_ore"  # Soviet yellow-black military hazard band!
                elif y == 91:
                    mat = "stone_bricks"
                else:
                    mat = "gray_wool" if y == 90 else "stone_bricks"
                wb.set_block(px, y, pz, mat)
            # 45-deg battered plinths on N/S pier faces (never intruding into road X=-4304..-4296!)
            wb.put_collapsible((px, 86, pz - 1), "stone_bricks", "up", up_ns(2, 14))
            wb.put_collapsible((px, 86, pz + 1), "stone_bricks", "up", up_ns(14, 2))

    # Haunched monolithic transverse concrete girders at Y=91 (Z=3008 & Z=3014)
    # (Clean open coffered ceiling at Z=3010 & Z=3012 — ZERO hanging iron_bars curtain!)
    for gz in (3008, 3014):
        wb.build_monolithic_beam(axis="x", span_min=-4305, span_max=-4295, cross_coord=gz, y_beam=91, material="stone_bricks", depth=10)

    # Longitudinal N-S edge tie beams along X=-4306 and X=-4294 (Y=91)
    for px in (-4306, -4294):
        for z in range(3009, 3014):
            wb.put_collapsible((px, 91, z), "stone_bricks", "down", (10, 10, 10, 10))
        wb.put_collapsible((px, 91, 3007), "stone_bricks", "down", down_ns(2, 16))
        wb.put_collapsible((px, 91, 3015), "stone_bricks", "down", down_ns(16, 2))

    # Solid coffered canopy roof deck at Y=92 (full 16/16 so 4 overhead deng_1 lamps mount solidly!)
    for x in range(-4306, -4293):
        for z in range(3007, 3016):
            on_edge = x in (-4306, -4294) or z in (3007, 3015)
            wb.set_block(x, 92, z, "stone_bricks" if on_edge else "purple_glazed_terracotta")
    # Sculpted cantilevered overhangs projecting West (X=-4307), North (Z=3006), South (Z=3016)
    for z in range(3007, 3016):
        wb.put_collapsible((-4307, 92, z), "stone_bricks", "down", down_ew(4, 16))
    for x in range(-4306, -4293):
        wb.put_collapsible((x, 92, 3006), "stone_bricks", "down", down_ns(4, 16))
        wb.put_collapsible((x, 92, 3016), "stone_bricks", "down", down_ns(16, 4))

    # Continuous mono-pitch brutalist canopy roof cap (Y=93..94, rising proudly toward North approach visor!)
    for x in range(-4307, -4294):
        is_fx = x in (-4307, -4295)
        for dz in range(0, 11):  # dz=0 -> Z=3016 (low south), dz=10 -> Z=3006 (high north visor!)
            z = 3016 - dz
            h_s = 2 + dz * 2
            h_n = 4 + dz * 2
            y_lay = 93 + (h_s // 16)
            ds = h_s % 16
            dn = h_n - (y_lay - 93) * 16
            is_fz = z in (3006, 3016)
            mat = "stone_bricks" if (is_fx or is_fz) else ("gray_wool" if (x + z) % 4 != 0 else "clay")
            wb.put_collapsible((x, y_lay, z), mat, "up", up_ns(dn, ds))
            if y_lay == 94:
                wb.set_block(x, 93, z, "stone_bricks" if (is_fx or is_fz) else "smooth_stone")

    # 4. OPEN SLIDING SECURITY GATE + RAISED COUNTERWEIGHT BOOM BARRIER AT Z=3010 / Z=3007
    # Open heavy steel gate leaf swung/retracted neatly against West pier (X=-4305, Z=3010..3012)
    for gz in (3010, 3011, 3012):
        for gy in (86, 87, 88):
            wb.put_collapsible((-4305, gy, gz), "redstone_ore" if gy == 86 else "cyan_terracotta", "west", (5, 5, 5, 5))
    # Grounded Vertically-Raised Steel Boom Barrier («Шлагбаум») directly atop pedestal (-4295, Z=3006)
    # 100% 6-connected vertically (ZERO floating wedges!) and completely outside 9m roadway X=-4304..-4296!
    wb.set_block(-4295, 86, 3006, "redstone_ore")
    wb.set_block(-4295, 87, 3006, "emerald_ore")
    wb.put_collapsible((-4294, 86, 3006), "redstone_ore", "up", (10, 10, 10, 10))  # counterweight box
    for by, bmat in ((88, "bricks"), (89, "white_concrete"), (90, "bricks"), (91, "white_concrete"), (92, "bricks")):
        wb.put_post((-4295, by, 3006), bmat, axis="y")

    # 5. 2-STORY CONCRETE GUARDHOUSE & CANTILEVERED 2F PILLBOX OFF TO THE EAST (X=-4293..-4282, Z=3006..3016)
    gx0, gx1 = -4293, -4282  # 12x11 exterior, 10x9 interior
    gz0, gz1 = 3006, 3016

    # 5A. 1F Floor (Y=85) & Concrete Apron outside South door
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            in_int = gx0 < x < gx1 and gz0 < z < gz1
            wb.set_block(x, GROUND_Y, z, ("purpur_block" if det_hash(x, 85, z, 61) < 0.72 else "smooth_stone") if in_int else "stone_bricks")

    # 5B. 1F Masonry Walls (Y=86..89) with Precast Pilasters
    pil_xs = {gx0, -4289, -4285, gx1}
    pil_zs = {gz0, 3010, 3013, gz1}
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            on_ew = x in (gx0, gx1)
            on_ns = z in (gz0, gz1)
            if not (on_ew or on_ns):
                continue
            is_pil = (on_ew and z in pil_zs) or (on_ns and x in pil_xs)
            for y in range(86, 90):
                if y == 86:
                    mat = "magenta_wool" if is_pil else "andesite"
                elif is_pil:
                    mat = "gray_wool" if y == 88 else "stone_bricks"
                else:
                    mat = _brick_wall(x, y, z, 71)
                wb.set_block(x, y, z, mat)

    # Built-in Soviet radio console & vent grilles flush in 1F walls
    wb.set_block(-4292, 87, 3015, "orange_glazed_terracotta", facing="north")
    wb.set_block(gx1, 89, 3008, "dropper", facing="west", triggered="false")
    wb.set_block(-4287, 89, gz0, "dropper", facing="south", triggered="false")

    # 45-deg exterior concrete plinth skirts (skipping doorways & North wall splice)
    for x in range(gx0, gx1 + 1):
        wb.put_collapsible((x, 86, gz0 - 1), "stone_bricks", "up", up_ns(2, 14))
        if x not in (-4287, -4286, -4285):
            wb.put_collapsible((x, 86, gz1 + 1), "stone_bricks", "up", up_ns(14, 2))

    # 5C. 1F Grounded Doorways (2 wide x 3 tall, chamfered lintels + properly hinged open iron_doors!)
    # West road-inspection door (X=-4293, Z=3010..3011 — squarely BETWEEN canopy piers Z=3008 & Z=3014, 100% unobstructed!)
    wb.fill(gx0, gx0, 86, 88, 3010, 3011, "air")
    wb.place_open_iron_door(gx0, 86, 3010, facing="east", hinge="left")   # hugs NORTH jamb (3009)
    wb.place_open_iron_door(gx0, 86, 3011, facing="east", hinge="right")  # hugs SOUTH jamb (3012)
    wb.put_collapsible((gx0, 88, 3010), "stone_bricks", "down", down_ns(12, 2))
    wb.put_collapsible((gx0, 88, 3011), "stone_bricks", "down", down_ns(2, 12))
    wb.set_block(gx0, 89, 3010, "redstone_ore")
    wb.set_block(gx0, 89, 3011, "redstone_ore")
    # South yard door (Z=3016, X=-4287..-4286)
    wb.fill(-4287, -4286, 86, 88, gz1, gz1, "air")
    wb.place_open_iron_door(-4287, 86, gz1, facing="north", hinge="left")   # hugs WEST jamb (-4288)
    wb.place_open_iron_door(-4286, 86, gz1, facing="north", hinge="right")  # hugs EAST jamb (-4285)
    wb.put_collapsible((-4287, 88, gz1), "stone_bricks", "down", down_ew(12, 2))
    wb.put_collapsible((-4286, 88, gz1), "stone_bricks", "down", down_ew(2, 12))
    wb.set_block(-4287, 89, gz1, "redstone_ore")
    wb.set_block(-4286, 89, gz1, "redstone_ore")

    # 5D. 1F Recessed Armored Observation Windows
    # West panoramic road-control window (X=-4293, Z=3012..3014, Y=87..88) flanking West door!
    for z in (3012, 3013, 3014):
        wb.set_block(gx0, 86, z, "stone_bricks")
        wb.glass_pane(gx0, 87, z, "z", stained=True)
        wb.glass_pane(gx0, 88, z, "z", stained=True)
        wb.set_block(gx0, 89, z, "stone_bricks")
    # North approach window ONLY at X=-4291..-4290 (X=-4289..-4285 stays SOLID masonry behind locker & electrical panel!)
    for x in (-4291, -4290):
        wb.set_block(x, 86, gz0, "stone_bricks")
        wb.glass_pane(x, 87, gz0, "x", stained=True)
        wb.glass_pane(x, 88, gz0, "x", stained=True)
        wb.set_block(x, 89, gz0, "stone_bricks")
    # South yard window (Z=3016, X=-4291..-4289)
    for x in (-4291, -4290, -4289):
        wb.set_block(x, 86, gz1, "stone_bricks")
        wb.glass_pane(x, 87, gz1, "x", stained=True)
        wb.glass_pane(x, 88, gz1, "x", stained=True)
        wb.set_block(x, 89, gz1, "stone_bricks")

    # 5E. 1F Ceiling / 2F Floor Slab (Y=90) + Cantilevered Corbels on South (Z=3017) & West (X=-4294)!
    for x in range(gx0, gx1 + 1):
        for z in range(gz0, gz1 + 1):
            in_int = gx0 < x < gx1 and gz0 < z < gz1
            wb.set_block(x, 90, z, "smooth_stone" if in_int else "stone_bricks")
    for x in range(gx0, gx1 + 1):
        is_rib = (x % 2 == 0)
        wb.put_collapsible((x, 90, gz1 + 1), "stone_bricks" if is_rib else "gray_wool", "down", down_ns(16, 6 if is_rib else 2))

    # 5F. Grounded 2-Block-Wide Interior Concrete Staircase (East wall: X=-4284..-4283, Z=3013 -> 3009, Y=86..90)
    # ZERO floating stairs — solid stone_bricks masonry stringer directly down to Y=86 under every step!
    for i in range(5):
        sz = 3013 - i  # 3013..3009
        sy = 86 + i    # 86..90
        for sx in (-4284, -4283):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(86, sy):
                wb.set_block(sx, fy, sz, "stone_bricks")
            for hy in range(sy + 1, min(95, sy + 5)):
                wb.set_block(sx, hy, sz, "air")
    # Clean stairwell opening in Y=90 slab (Z=3010..3013, X=-4284..-4283) + 2F iron_bars safety guardrail
    wb.fill(-4284, -4283, 90, 90, 3010, 3013, "air")
    for z in range(3009, 3014):
        wb.iron_bar(-4285, 91, z, n=(z > 3009), s=(z < 3013), e=(z == 3013))
    wb.iron_bar(-4284, 91, 3013, e=True, w=True)
    wb.iron_bar(-4283, 91, 3013, w=True)

    # 5G. 2F Monolithic Reinforced-Concrete Observation Pillbox (X=-4293..-4282, Z=3006..3017, Y=91..95)
    px0, px1 = -4293, -4282
    pz0, pz1 = 3006, 3017
    for x in range(px0, px1 + 1):
        wb.set_block(x, 91, pz1, "magenta_wool" if x in (px0, px1) else "stone_bricks")
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            on_ew = x in (px0, px1)
            on_ns = z in (pz0, pz1)
            if not (on_ew or on_ns):
                continue
            is_c = x in (px0, px1) and z in (pz0, pz1)
            for y in range(91, 95):
                if y == 91:
                    mat = "magenta_wool" if is_c else "stone_bricks"
                elif y == 92:
                    mat = "stone_bricks" if is_c else "gray_wool"
                elif y == 93:
                    mat = "stone_bricks" if is_c else "chiseled_quartz_block"
                else:
                    mat = "stone_bricks" if is_c else "gray_wool"
                wb.set_block(x, y, z, mat)

    # Panoramic armored firing embrasures at Y=93 + sloped concrete sills at Y=92
    for x in (-4291, -4290, -4289, -4287, -4286, -4285, -4284):
        wb.set_block(x, 93, pz0, "air")
        wb.put_collapsible((x, 92, pz0), "stone_bricks", "up", up_ns(10, 15))
        wb.set_block(x, 94, pz0, "redstone_ore")
        wb.set_block(x, 93, pz1, "air")
        wb.put_collapsible((x, 92, pz1), "stone_bricks", "up", up_ns(15, 10))
        wb.set_block(x, 94, pz1, "redstone_ore")
    for z in (3008, 3009, 3010, 3012, 3013, 3014, 3015):
        wb.set_block(px0, 93, z, "air")
        wb.put_collapsible((px0, 92, z), "stone_bricks", "up", up_ew(10, 15))
        wb.set_block(px0, 94, z, "redstone_ore")
    for z in (3009, 3010, 3012, 3013, 3014):
        wb.set_block(px1, 93, z, "air")
        wb.put_collapsible((px1, 92, z), "stone_bricks", "up", up_ew(15, 10))
        wb.set_block(px1, 94, z, "redstone_ore")

    # 5H. Solid 2F Ceiling (Y=95) + Beveled 45-deg Armored Roof Cap (Y=96) + Rooftop Radio Mast (Y=97..102)
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            in_int = px0 < x < px1 and pz0 < z < pz1
            wb.set_block(x, 95, z, "purple_glazed_terracotta" if in_int else "stone_bricks")
            on_w, on_e, on_n, on_s = (x == px0), (x == px1), (z == pz0), (z == pz1)
            if not (on_w or on_e or on_n or on_s):
                wb.set_block(x, 96, z, "stone_bricks" if (x + z) % 3 != 0 else "gray_wool")
            else:
                nw = 4 if (on_n or on_w) else 16
                sw = 4 if (on_s or on_w) else 16
                se = 4 if (on_s or on_e) else 16
                ne = 4 if (on_n or on_e) else 16
                wb.put_collapsible((x, 96, z), "stone_bricks", "up", (nw, sw, se, ne))

    # Rooftop communications antenna mast grounded solidly on pillbox roof (-4288, 3011)
    wb.set_block(-4288, 97, 3011, "redstone_ore")
    for y in range(98, 103):
        wb.put_post((-4288, y, 3011), "cyan_terracotta" if y < 101 else "iron_block", axis="y")
    for dx, dz, n, s, e, w in ((-1, 0, False, False, True, False), (1, 0, False, False, False, True), (0, -1, False, True, False, False), (0, 1, True, False, False, False)):
        wb.iron_bar(-4288 + dx, 100, 3011 + dz, n=n, s=s, e=e, w=w)
    wb.iron_bar(-4289, 102, 3011, e=True)
    wb.iron_bar(-4287, 102, 3011, w=True)

    # 6. LIGHTING & FURNISHING NORTH KPP VIA LAYOUTSOLVER (Assert every critical prop!)
    # 1F lamps (ceiling Y=90 solid!)
    wb.place_lamp((-4289, 89, 3010), "south", group="Караулка Северного КПП", role="Светильник караулки")
    wb.place_lamp((-4289, 89, 3014), "south", group="Караулка Северного КПП", role="Светильник караулки юг")
    # 2F lamp (ceiling Y=95 solid!)
    wb.place_lamp((-4289, 94, 3011), "south", group="Наблюдательный пост КПП", role="Светильник 2 этажа КПП")
    # Canopy overhead road lamps (ceiling Y=92 solid!) — symmetric over X=-4304..-4296, zero cable stubs!
    for cx in (-4304, -4298):
        for cz in (3009, 3013):
            wb.place_lamp((cx, 91, cz), "east", group="Навес Северного КПП", role="Светильник навеса КПП")

    with wb.create_solver() as solver:
        solver.reserve_corridor(-4304, -4296, FLOOR_Y, 2995, 3047, height=5, label="north_road_main_lane")
        solver.reserve_doorway((gx0, FLOOR_Y, 3010), "east", depth=2, half_width=1, label="kpp_west_door")
        solver.reserve_doorway((-4286, FLOOR_Y, gz1), "north", depth=2, half_width=1, label="kpp_south_door")
        solver.reserve_corridor(-4285, -4283, FLOOR_Y, 3009, 3015, label="kpp_stair_1f")
        solver.reserve_corridor(-4285, -4283, 91, 3007, 3014, label="kpp_stair_2f")

        # 1F Guardhouse: electrical panel, checkpoint desk facing West road window, weapon rack, lockers, clutter
        kpp_panel = _must(solver.place_against_wall("dian_xiang_6", "north", gz0, [-4287, -4288, -4286], FLOOR_Y, role="Электрощит КПП", group="Караулка Северного КПП"), "kpp_panel", wb, solver)
        _must(place_operator_desk(solver, "west", gx0, 3013, FLOOR_Y, group="Караулка Северного КПП"), "kpp_desk", wb, solver)
        _must(solver.place_against_wall("sfz_huangsetiepigui", "north", gz0, [-4289, -4290], FLOOR_Y, role="Шкаф караула", group="Караулка Северного КПП"), "kpp_locker", wb, solver)
        _must(solver.place_against_wall("sfz_qiangjiazi", "south", gz1, [-4290, -4289, -4291], FLOOR_Y, role="Оружейная пирамида КПП", group="Караулка Северного КПП"), "kpp_gunrack", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4", "sfz_shuipinglaji"], (-4288, FLOOR_Y, 3012), radius=2, seed=111, group="Караулка Северного КПП")

        # 2F Pillbox: lived-in observation/radio desk facing North highway + tactical crates, weapon rack & clutter!
        _must(place_operator_desk(solver, "north", pz0, -4289, 91, group="Наблюдательный пост КПП"), "kpp_2f_desk", wb, solver)
        _must(solver.try_place_exact("sfz_csdanyaoxiang", (-4292, 91, 3008), desired_front="east", role="Ящик боеприпасов поста", group="Наблюдательный пост КПП"), "kpp_2f_ammo", wb, solver)
        _must(solver.try_place_exact("sfz_cangkuxiangzi", (-4292, 91, 3013), desired_front="east", role="Ящик снаряжения", group="Наблюдательный пост КПП"), "kpp_2f_crate", wb, solver)
        _must(solver.try_place_exact("sfz_peijianxiang", (-4291, 91, 3016), desired_front="north", role="ЗиП связи", group="Наблюдательный пост КПП"), "kpp_2f_parts", wb, solver)
        _must(solver.try_place_exact("sfz_yiliaoxiangzi", (-4286, 91, 3007), desired_front="south", role="Аптечка поста", group="Наблюдательный пост КПП"), "kpp_2f_med", wb, solver)
        _must(solver.try_place_exact("sfz_dengzi", (-4289, 91, 3015), desired_front="south", role="Место наблюдателя юг", group="Наблюдательный пост КПП", require_front_clear=False), "kpp_2f_chair", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_wenjian_36", "sfz_laji_4", "sfz_laji_5"], (-4289, 91, 3012), radius=2, seed=112, group="Наблюдательный пост КПП")

        # Exterior checkpoint barriers OFF the 9m roadway (on concrete shoulders!)
        _must(solver.try_place_exact("conwallblocker_2", (-4306, FLOOR_Y, 3018), desired_front="north", role="Бетонный блок западной обочины", group="Северный КПП"), "kpp_blocker_w", wb, solver)
        _must(solver.try_place_exact("lu_zhang_2", (-4294, FLOOR_Y, 3019), desired_front="north", role="Дорожный барьер восточной обочины", group="Северный КПП"), "kpp_barrier_e", wb, solver)
        _must(solver.try_place_exact("conwallblocker_2", (-4306, FLOOR_Y, 3005), desired_front="north", role="Бетонный блок подъезда", group="Северный КПП"), "kpp_blocker_nw", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5"], (-4292, FLOOR_Y, 3018), radius=2, seed=114, group="Северный КПП")

    # 7. CONTINUOUS LOGICAL raidpack:bunker_cable NETWORK (placed AFTER panels so zero interference!)
    px_k = kpp_panel.pos[0]
    wb.cable_line((px_k, 88, 3007), (px_k, 89, 3007), mount="wall_north")
    wb.cable_line((px_k, 89, 3007), (-4289, 89, 3007), mount="ceiling")
    wb.cable_line((-4289, 89, 3008), (-4289, 89, 3013), mount="ceiling")
    # Canopy ceiling continuous cable connecting East pier (-4295) -> East lamps (-4298) -> West lamps (-4304) (all runs >= 3 blocks!)
    for cz in (3009, 3013):
        wb.cable_line((-4295, 91, cz), (-4297, 91, cz), mount="ceiling")
        wb.cable_line((-4299, 91, cz), (-4303, 91, cz), mount="ceiling")
    # 2F vertical coax/power riser up west wall -> ceiling to 2F lamp!
    wb.cable_line((-4292, 91, 3011), (-4292, 94, 3011), mount="wall_west")
    wb.cable_line((-4292, 94, 3011), (-4290, 94, 3011), mount="ceiling")


# =============================================================================
# ZONE 2: USABLE HELIPAD & DISPATCH KIOSK (X=-4351..-4306, Z=3011..3047)
# =============================================================================

def build_helipad_and_kiosk(wb: DisjointWorkbench):
    """Build rotor-clear Soviet concrete Helipad (X=-4339..-4317, Z=3020..3042) + West-facing Dispatch Kiosk."""
    # 1. FULL ROTOR-CLEARANCE PURGE: zero trunks, roots, leaves, or legacy helipad slabs!
    #    Keep X <= -4308 north of Z=3018 so we NEVER touch North KPP SW canopy pier at X=-4306 or overhang X=-4307!
    _clear_box(wb, -4351, -4308, FLOOR_Y, 111, 3011, 3018)
    _clear_box(wb, -4351, -4306, FLOOR_Y, 111, 3019, 3047)
    _clear_foliage_and_legacy(wb, -4352, -4308, FLOOR_Y, 111, 3005, 3018)
    _clear_foliage_and_legacy(wb, -4352, -4305, FLOOR_Y, 111, 3019, 3047)

    # 2. Grade surrounding pad apron cleanly to Y=85 (flush with yard & North Road!)
    cx, cz = -4328, 3031  # Exact center of X=-4339..-4317, Z=3020..3042 (23m x 23m!)
    for x in range(-4351, -4305):
        for z in range(3011, 3048):
            if x >= -4307 and z <= 3017:
                continue  # Leave North KPP pier footing untouched!
            wb.allow_protected.add((x, GROUND_Y, z))
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            # Paved concrete apron linking Helipad -> Dispatch Kiosk -> North Road & South Yard Seam
            in_pad_box = (-4341 <= x <= -4315) and (3018 <= z <= 3044)
            in_road_link = (-4316 <= x <= -4305) and (3012 <= z <= 3047)
            in_south_seam = (-4346 <= x <= -4305) and (3044 <= z <= 3047)
            if in_pad_box or in_road_link or in_south_seam:
                wb.put((x, GROUND_Y, z), state(_yard_concrete(x, z, salt=211)), force=True)
            else:
                wb.put((x, GROUND_Y, z), state("grass_block"), force=True)

    # 3. Crisp Soviet Concrete Helipad Surface at Y=85 (flush, no tripping lip!)
    for x in range(-4339, -4316):
        for z in range(3020, 3043):
            dx = x - cx
            dz = z - cz
            dist = math.hypot(dx, dz)
            cheb = max(abs(dx), abs(dz))
            oct_d = cheb + 0.42 * min(abs(dx), abs(dz))
            if oct_d > 11.8:
                continue

            # Bold geometrically centered 'H' marking (X=-4332..-4324, Z=3026..3036, 2-block thick strokes!)
            in_h = (
                (-4332 <= x <= -4331 and 3026 <= z <= 3036)
                or (-4325 <= x <= -4324 and 3026 <= z <= 3036)
                or (-4330 <= x <= -4326 and 3030 <= z <= 3032)
            )
            on_ring = 8.4 <= dist <= 9.6
            on_rim = oct_d >= 10.9

            if in_h:
                mat = "white_concrete"
            elif on_ring:
                mat = "chiseled_quartz_block" if (x + z) % 3 != 0 else "white_concrete"
            elif on_rim:
                mat = "emerald_ore" if (abs(dx) == abs(dz) or (abs(dx) <= 1) or (abs(dz) <= 1)) else "stone_bricks"
            elif dist < 8.4:
                # High-contrast dark concrete touchdown core so white 'H' pops unmistakably from the air!
                mat = "andesite" if det_hash(x, 85, z, 219) < 0.72 else "clay"
            else:
                mat = "smooth_stone" if det_hash(x, 85, z, 223) < 0.80 else "stone"
            wb.set_block(x, GROUND_Y, z, mat)

    # 4. NW Wind-Sock & Aviation Beacon Mast at (-4344, 3017) — well outside rotor disk!
    wx, wz = -4344, 3017
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            wb.set_block(wx + dx, GROUND_Y, wz + dz, "stone_bricks")
    wb.set_block(wx, 86, wz, "magenta_wool")
    wb.set_block(wx, 87, wz, "emerald_ore")
    for y in range(88, 94):
        wb.put_post((wx, y, wz), "iron_block" if y % 2 == 0 else "redstone_ore", axis="y")
    # Solid small cap block at top of mast (Y=94) holding sfz_jingdeng beacon + red-white wind-sock cone pointing East!
    wb.set_block(wx, 94, wz, "stone_bricks")
    wb.put_collapsible((wx + 1, 93, wz), "bricks", "up", (10, 10, 8, 8))
    wb.put_collapsible((wx + 2, 93, wz), "white_concrete", "up", (8, 8, 6, 6))
    wb.put_collapsible((wx + 3, 93, wz), "bricks", "up", (6, 6, 4, 4))

    # 5. Panoramic West-Facing Helipad Dispatch Kiosk (X=-4314..-4307, Z=3021..3028)
    kx0, kx1, kz0, kz1 = -4314, -4307, 3021, 3028
    for x in range(kx0, kx1 + 1):
        for z in range(kz0, kz1 + 1):
            in_int = kx0 < x < kx1 and kz0 < z < kz1
            wb.set_block(x, GROUND_Y, z, "purpur_block" if in_int else "stone_bricks")
            on_ew = x in (kx0, kx1)
            on_ns = z in (kz0, kz1)
            if on_ew or on_ns:
                is_c = on_ew and on_ns
                for y in range(86, 90):
                    # Unobstructed panoramic windows across ENTIRE West wall (facing Helipad!) + South corner!
                    is_pan_win = (y in (87, 88)) and (
                        (x == kx0 and 3022 <= z <= 3027)
                        or (z == kz1 and -4313 <= x <= -4311)
                        or (z == kz0 and -4312 <= x <= -4309)
                    )
                    if is_pan_win:
                        wb.glass_pane(x, y, z, "z" if on_ew else "x", stained=True)
                    elif y == 86:
                        wb.set_block(x, y, z, "magenta_wool" if is_c else "andesite")
                    elif y == 89:
                        wb.set_block(x, y, z, "stone_bricks")
                    else:
                        wb.set_block(x, y, z, "gray_wool" if is_c else _brick_wall(x, y, z, 233))
            # Solid ceiling deck at Y=90 (full 16/16 for interior deng_1!)
            wb.set_block(x, 90, z, "purple_glazed_terracotta" if in_int else "stone_bricks")

    # Doorway on South-East wall (Z=3028, X=-4309..-4308) with properly hinged open iron_doors!
    wb.fill(-4309, -4308, 86, 88, kz1, kz1, "air")
    wb.place_open_iron_door(-4309, 86, kz1, facing="north", hinge="left")   # hugs WEST jamb (-4310)
    wb.place_open_iron_door(-4308, 86, kz1, facing="north", hinge="right")  # hugs EAST jamb (-4307)
    wb.set_block(-4309, 89, kz1, "redstone_ore")
    wb.set_block(-4308, 89, kz1, "redstone_ore")

    # Cantilevered sloped corrugated-steel kiosk roof overhang (X=-4315..-4306, Z=3020..3029, Y=91)
    for x in range(kx0 - 1, kx1 + 2):
        dx = x - (kx0 - 1)
        de = max(3, min(15, 14 - dx))
        dw = max(2, min(15, de + 1))
        for z in range(kz0 - 1, kz1 + 2):
            wb.put_collapsible((x, 91, z), _roof_metal(x, z, 241), "up", up_ew(dw, de))
    # Slim rooftop anemometer/radio mast grounded at NE corner of kiosk roof (-4308, 92..96, 3022)
    wb.set_block(-4308, 91, 3022, "stone_bricks")
    for y in range(92, 96):
        wb.put_post((-4308, y, 3022), "iron_block" if y == 95 else "cyan_terracotta", axis="y")
    wb.iron_bar(-4309, 94, 3022, e=True)
    wb.iron_bar(-4307, 94, 3022, w=True)

    # Kiosk interior lighting (cables routed after panel placement!)
    wb.place_lamp((-4310, 89, 3024), "south", group="Пост вертолётной площадки", role="Светильник диспетчерской")

    # 6. Helipad Perimeter Beacons, Kiosk Furnishings & Ground-Support Skid via LayoutSolver
    with wb.create_solver() as solver:
        solver.reserve_doorway((-4309, FLOOR_Y, kz1), "north", depth=2, half_width=1, label="kiosk_door")
        solver.reserve_corridor(-4316, -4305, FLOOR_Y, 3029, 3042, label="helipad_access_apron")

        # 8 Perimeter Hazard Beacons (sfz_jingdeng) on octagonal perimeter corners + 1 atop wind-sock mast
        beacons = [
            (-4338, 3025), (-4334, 3021), (-4322, 3021), (-4318, 3025),
            (-4318, 3037), (-4322, 3041), (-4334, 3041), (-4338, 3037),
        ]
        for bx, bz in beacons:
            _must(solver.try_place_exact("sfz_jingdeng", (bx, FLOOR_Y, bz), desired_front="north", role="Периметровый маяк площадки", group="Вертолётная площадка", require_front_clear=False), f"helipad_beacon_{bx}_{bz}", wb, solver)
        _must(solver.try_place_exact("sfz_jingdeng", (wx, 95, wz), desired_front="north", role="Маяк ветроуказателя", group="Вертолётная площадка", require_front_clear=False), "windsock_beacon", wb, solver)

        # Kiosk interior: West-facing radio desk overlooking Helipad, wall electrical panel, medkit, archive, clutter
        _must(place_operator_desk(solver, "west", kx0, 3024, FLOOR_Y, group="Пост вертолётной площадки"), "kiosk_desk", wb, solver)
        kiosk_panel = _must(solver.place_against_wall("dian_xiang_6", "east", kx1, [3023, 3024, 3025], FLOOR_Y, role="Электрощит диспетчерской", group="Пост вертолётной площадки"), "kiosk_panel", wb, solver)
        _must(solver.place_against_wall("sfz_yiliaoxiangzi", "north", kz0, [-4310, -4309, -4311], FLOOR_Y, role="Аптечка площадки", group="Пост вертолётной площадки"), "kiosk_med", wb, solver)
        _must(solver.place_against_wall("sfz_wenjiangui", "east", kx1, [3026, 3025, 3022], FLOOR_Y, role="Журнал полётов", group="Пост вертолётной площадки"), "kiosk_file", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_laji_4"], (-4310, FLOOR_Y, 3026), radius=1, seed=251, group="Пост вертолётной площадки")

        # Aviation Ground-Support / Fuel Skid tucked neatly North of Kiosk (Z=3013..3019, clear of rotor disk!)
        _must(solver.try_place_exact("sfz_fadianji", (-4313, FLOOR_Y, 3015), desired_front="south", role="Аэродромный генератор АПА", group="Аэродромное обслуживание"), "heli_apu", wb, solver)
        _must(solver.try_place_exact("you_tong_1", (-4309, FLOOR_Y, 3014), desired_front="south", role="Бочки авиакеросина", group="Аэродромное обслуживание"), "heli_drums1", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4308, FLOOR_Y, 3016), desired_front="west", role="Бочка ГСМ", group="Аэродромное обслуживание"), "heli_drum2", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4312, FLOOR_Y, 3018), desired_front="west", role="Аэродромный инструмент", group="Аэродромное обслуживание"), "heli_tools", wb, solver)
        _must(solver.try_place_exact("sfz_dishangdeqiyoutong", (-4310, FLOOR_Y, 3018), desired_front="south", role="Канистра авиатоплива", group="Аэродромное обслуживание", require_front_clear=False), "heli_can", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5"], (-4310, FLOOR_Y, 3017), radius=2, seed=259, group="Аэродромное обслуживание")

    # Continuous kiosk cable from placed panel -> ceiling -> deng_1 lamp
    kpz = kiosk_panel.pos[2]
    wb.cable_line((-4308, 88, kpz), (-4308, 89, kpz), mount="wall_east")
    wb.cable_line((-4308, 89, kpz), (-4308, 89, 3024), mount="ceiling")
    wb.cable_line((-4308, 89, 3024), (-4309, 89, 3024), mount="ceiling")


# =============================================================================
# ZONE 3: FUEL TANK FARM & DRIVE-THROUGH TRUCK FUELING CANOPY
#         (X=-4245..-4216, Z=3012..3047)
# =============================================================================

def build_fuel_tank_farm(wb: DisjointWorkbench):
    """Build authentic Soviet horizontal cylindrical fuel tanks, containment bund, weathered steel
    catwalk (ZERO orange_concrete!), brick pump shed, grounded overhead pipe rack, and
    E-W drive-through truck fueling canopy with ZIL-130 utility truck!
    """
    # 1. FULL CLEANUP of legacy emerald_ore, detector_rail, melons, trees & Z=3044..3045 debris!
    _clear_box(wb, -4246, -4215, FLOOR_Y, 111, 3011, 3047)
    _clear_foliage_and_legacy(wb, -4255, -4205, FLOOR_Y, 111, 3010, 3047)

    # 1B. SOLIDLY BACKFILL buried 1,080-block legacy cavern & 60 stone_brick_slabs under Fuel Tank Farm!
    for x in range(-4239, -4213):
        for z in range(3014, 3037):
            for y in range(80, GROUND_Y):
                p = (x, y, z)
                if wb.in_bounds(p):
                    wb.allow_protected.add(p)
                    wb.put(p, state("stone"), force=True)

    # 2. Pave entire NE Fuel & Fueling Apron solidly at Y=85
    for x in range(-4246, -4214):
        for z in range(3011, 3048):
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            oil_zone = (-4243 <= x <= -4217 and 3015 <= z <= 3035) or (-4240 <= x <= -4224 and 3040 <= z <= 3045)
            wb.set_block(x, GROUND_Y, z, _yard_concrete(x, z, salt=307, wear=oil_zone))

    # 3. Low Poured-Concrete Containment Bund (X=-4244..-4216, Z=3014..3036)
    bx0, bx1, bz0, bz1 = -4244, -4216, 3014, 3036
    for x in range(bx0, bx1 + 1):
        for z in range(bz0, bz1 + 1):
            on_edge = x in (bx0, bx1) or z in (bz0, bz1)
            if not on_edge:
                continue
            # Clean entry walkways into bund: West at Z=3024..3026, South at X=-4224..-4222
            if (x == bx0 and 3024 <= z <= 3026) or (z == bz1 and -4224 <= x <= -4222):
                continue
            wb.set_block(x, GROUND_Y, z, "stone_bricks")
            wb.put_collapsible((x, FLOOR_Y, z), "stone_bricks" if (x + z) % 3 != 0 else "andesite", "up", (10, 10, 10, 10))

    # 4. TWO Authentic Horizontal Cylindrical Steel Fuel Tanks (X=-4241..-4226, centers Z=3020 & Z=3030)
    #    ZERO black_concrete, ZERO tiger stripes — Svalka Depot weathered steel curves!
    for t_idx, cz in enumerate((3020, 3030)):
        for x in range(-4241, -4225):
            is_end = x in (-4241, -4226)
            is_saddle = x in (-4239, -4233, -4228)
            for z in range(cz - 2, cz + 3):
                dz = abs(z - cz)
                tn = math.sin(x * 0.25 + t_idx * 2.1) * math.cos(z * 0.35)
                if t_idx == 0:
                    tmat = "terracotta" if tn > 0.65 else ("nether_bricks" if tn > 0.35 else "cyan_terracotta")
                else:
                    tmat = "nether_bricks" if tn > 0.55 else ("gray_wool" if tn < -0.2 else "cyan_terracotta")

                # Y=86: Reinforced concrete saddle cradles
                if is_saddle:
                    wb.set_block(x, 86, z, "stone_bricks" if dz <= 1 else "andesite")
                elif dz == 0 and not is_end:
                    wb.put_collapsible((x, 86, z), "cyan_terracotta", "down", (6, 6, 6, 6))

                # Y=87: Lower cylindrical shell curve
                if dz == 2:
                    if not is_end:
                        ds = down_ns(2, 14) if z == cz - 2 else down_ns(14, 2)
                        wb.put_collapsible((x, 87, z), tmat, "down", ds)
                elif dz == 1:
                    wb.set_block(x, 87, z, "redstone_ore" if is_end else tmat)
                else:
                    wb.set_block(x, 87, z, "redstone_ore" if is_end else tmat)

                # Y=88..89: Cylindrical belly + riveted steel end-cap flange
                for ty in (88, 89):
                    if is_end and dz == 2:
                        continue
                    if is_end and dz == 0 and ty == 88:
                        wb.set_block(x, ty, z, "iron_block")  # Central bolted pipe flange!
                    else:
                        wb.set_block(x, ty, z, "redstone_ore" if is_end else tmat)

                # Y=90: Upper cylindrical curve
                if dz == 2:
                    if not is_end:
                        ds = up_ns(2, 14) if z == cz - 2 else up_ns(14, 2)
                        wb.put_collapsible((x, 90, z), tmat, "up", ds)
                elif dz == 1:
                    wb.set_block(x, 90, z, "redstone_ore" if is_end else tmat)
                else:
                    wb.set_block(x, 90, z, tmat)

                # Y=91: Smooth rounded top spine
                if not is_end and dz <= 1:
                    if z == cz - 1:
                        wb.put_collapsible((x, 91, z), tmat, "up", up_ns(3, 11))
                    elif z == cz + 1:
                        wb.put_collapsible((x, 91, z), tmat, "up", up_ns(11, 3))
                    else:
                        wb.put_collapsible((x, 91, z), tmat, "up", (13, 13, 13, 13))

        # Top cast-iron inspection hatch & breather vent pipes on tank crown
        wb.set_block(-4233, 91, cz, "redstone_ore")
        wb.set_block(-4233, 92, cz, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
        wb.put_post((-4237, 92, cz), "iron_block", axis="y")
        wb.put_post((-4229, 92, cz), "iron_block", axis="y")

    # 5. WEATHERED STEEL MAINTENANCE CATWALK BETWEEN TANKS (Z=3024..3026, Y=88 deck, ZERO orange_concrete!)
    for x in range(-4239, -4226):
        for z in (3024, 3025, 3026):
            wb.set_block(x, 88, z, "cyan_terracotta" if z == 3025 else "redstone_ore")
        # Grounded steel/concrete trestle legs down to Y=86
        if x in (-4239, -4233, -4227):
            for z in (3024, 3026):
                wb.set_block(x, 86, z, "stone_bricks")
                wb.set_block(x, 87, z, "redstone_ore")
        # Continuous iron_bars handrails along north (Z=3023) & south (Z=3027) edges at Y=89!
        wb.iron_bar(x, 89, 3023, e=(x < -4227), w=(x > -4239))
        wb.iron_bar(x, 89, 3027, e=(x < -4227), w=(x > -4239))
    for z in (3024, 3025, 3026):
        wb.iron_bar(-4227, 89, z, n=(z > 3024), s=(z < 3026))

    # Grounded 2-wide catwalk stairs at West end (X=-4242..-4240, Z=3024..3025) with solid stringers & railings!
    for i in range(3):
        sx = -4242 + i
        sy = 86 + i
        for sz in (3024, 3025):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            for fy in range(86, sy):
                wb.set_block(sx, fy, sz, "stone_bricks")
        for rz in (3023, 3026):
            for fy in range(86, sy + 1):
                wb.set_block(sx, fy, rz, "stone_bricks")
            wb.iron_bar(sx, sy + 1, rz, e=True, w=True)

    # 6. COMPACT BRICK PUMP & GENERATOR SHED (X=-4223..-4216, Z=3019..3031, Y=86..91)
    sx0, sx1, sz0, sz1 = -4223, -4216, 3019, 3031
    for x in range(sx0, sx1 + 1):
        for z in range(sz0, sz1 + 1):
            in_int = sx0 < x < sx1 and sz0 < z < sz1
            on_ew = x in (sx0, sx1)
            on_ns = z in (sz0, sz1)
            wb.set_block(x, GROUND_Y, z, "smooth_stone" if in_int else "stone_bricks")
            if on_ew or on_ns:
                for y in range(86, 90):
                    is_door = (x == sx0 and 3024 <= z <= 3026 and y <= 88)
                    is_win = (x == sx1 and z in (3022, 3023, 3027, 3028) and y == 88) or (z == sz0 and x in (-4221, -4220, -4218) and y == 88)
                    if is_door:
                        wb.set_block(x, y, z, "air")
                    elif x == sx0 and 3024 <= z <= 3026 and y == 89:
                        wb.set_block(x, y, z, "redstone_ore")
                    elif is_win:
                        wb.iron_bar(x, y, z, n=on_ew, s=on_ew, e=on_ns, w=on_ns)
                    elif y == 86:
                        wb.set_block(x, y, z, "andesite")
                    elif y == 89:
                        wb.set_block(x, y, z, "stone_bricks")
                    else:
                        wb.set_block(x, y, z, _brick_wall(x, y, z, 331))
            # Solid ceiling at Y=89 inside pump shed (for interior deng_1!)
            if in_int:
                wb.set_block(x, 89, z, "smooth_stone")
            # Sloped corrugated metal roof (Y=90..91) draining cleanly East
            dx = sx1 - x
            h_e = 2 + dx * 2
            h_w = 4 + dx * 2
            yl = 90 + (h_e // 16)
            de = h_e % 16
            dw = h_w - (yl - 90) * 16
            wb.put_collapsible((x, yl, z), _roof_metal(x, z, 337), "up", up_ew(dw, de))
            if yl == 91:
                wb.set_block(x, 90, z, "stone_bricks" if (on_ew or on_ns) else "smooth_stone")
    # Pressure-gauge manifold embedded flush in pump shed east interior wall + open hinged iron_doors on West door!
    wb.set_block(sx1, 87, 3025, "white_glazed_terracotta", facing="west")
    wb.set_block(sx1, 87, 3026, "light_gray_glazed_terracotta", facing="west")
    wb.place_open_iron_door(sx0, 86, 3024, facing="east", hinge="left")   # hugs NORTH jamb (3023)
    wb.place_open_iron_door(sx0, 86, 3026, facing="east", hinge="right")  # hugs SOUTH jamb (3027)

    # 7. CONTINUOUS GROUNDED OVERHEAD STEEL PIPE RACK: Tanks -> Pump Shed -> Truck Fueling Island!
    # Horizontal manifolds from BOTH tanks east flanges (X=-4225, Z=3020 & Z=3030) into Pump Shed (X=-4223)
    for tz in (3020, 3030):
        wb.set_block(-4225, 88, tz, "iron_block")
        wb.set_block(-4224, 88, tz, "cyan_concrete")
        wb.set_block(-4223, 88, tz, "redstone_ore")
        # Grounded steel stanchion supporting manifold at X=-4224
        wb.set_block(-4224, 86, tz, "stone_bricks")
        wb.set_block(-4224, 87, tz, "redstone_ore")

    # Continuous overhead delivery pipe rack from Pump Shed South Wall (X=-4220, Z=3031, Y=90) -> South to Z=3038 -> West into Fueling Canopy (X=-4225, Z=3038)!
    for pz in range(3032, 3039):
        wb.set_block(-4220, 90, pz, "cyan_concrete" if pz % 2 == 0 else "redstone_ore")
        wb.set_block(-4219, 90, pz, "iron_block" if pz % 3 == 0 else "cyan_terracotta")
    # Grounded steel portal stanchions under pipe rack at Z=3034 and Z=3038!
    for sz in (3034, 3038):
        for sx in (-4220, -4219):
            wb.set_block(sx, 86, sz, "stone_bricks")
            for py in (87, 88, 89):
                wb.set_block(sx, py, sz, "redstone_ore" if sx == -4220 else "cyan_terracotta")
    # Overhead pipe bridge heading West from (-4220, 90, 3038) straight into Fueling Canopy (-4225, 90, 3038)!
    for px in range(-4225, -4220):
        wb.set_block(px, 90, 3038, "cyan_concrete" if px % 2 == 0 else "redstone_ore")

    # 8. REAL E-W DRIVE-THROUGH TRUCK FUELING CANOPY & ISLAND (X=-4241..-4224, Z=3038..3046)
    #    6-block-wide (Z=3040..3045) x 5-block-tall (Y=86..90) unobstructed drive-through lane!
    # Raised fueling island curb along North side (X=-4238..-4226, Z=3038..3039)
    for x in range(-4238, -4225):
        wb.put_collapsible((x, 86, 3038), "stone_bricks", "up", (10, 10, 10, 10))
        wb.put_collapsible((x, 86, 3039), "stone_bricks", "up", (8, 8, 8, 8))
    # Two Soviet fuel dispenser columns at X=-4235 and X=-4229 (Z=3038..3039) with overhead drop pipes!
    for dx in (-4235, -4229):
        wb.set_block(dx, 86, 3039, "stone_bricks")
        wb.set_block(dx, 87, 3039, "white_glazed_terracotta", facing="south")  # Soviet fuel meter/gauge!
        wb.set_block(dx, 88, 3039, "redstone_ore")
        wb.put_post((dx, 89, 3039), "iron_block", axis="y")
        wb.put_post((dx, 90, 3039), "iron_block", axis="y")
    # Hazard bumper bollards at island ends
    for ex in (-4238, -4226):
        wb.set_block(ex, 86, 3039, "emerald_ore")

    # Four grounded steel/concrete canopy piers: North (-4240/-4225, Z=3038), South (-4240/-4225, Z=3046)
    for px in (-4240, -4225):
        for pz in (3038, 3046):
            wb.set_block(px, GROUND_Y, pz, "stone_bricks")
            wb.set_block(px, 86, pz, "magenta_wool")
            wb.set_block(px, 87, pz, "emerald_ore")
            for py in (88, 89, 90):
                wb.set_block(px, py, pz, "redstone_ore" if py == 90 else "gray_wool")

    # Canopy deck Y=91 (solid 16/16 so 2 deng_1 lamps mount solidly!) + mono-pitch corrugated roof Y=92!
    for x in range(-4241, -4223):
        for z in range(3037, 3047):
            on_edge = x in (-4241, -4224) or z in (3037, 3046)
            wb.set_block(x, 91, z, "redstone_ore" if on_edge else "purple_glazed_terracotta")
            # Gentle mono-pitch draining North (Z=3037 low, Z=3046 high visor!)
            dz = z - 3037
            dn = max(2, min(16, 3 + dz))
            ds = max(2, min(16, 4 + dz))
            wb.put_collapsible((x, 92, z), _roof_metal(x, z, 349), "up", up_ns(dn, ds))
    # Overhead steel fuel header pipe running along underside of canopy at Z=3039 (X=-4235..-4225, Y=90)
    for px in range(-4235, -4224):
        if px not in (-4235, -4229, -4225):
            wb.put_collapsible((px, 90, 3039), "cyan_concrete", "down", (6, 6, 6, 6))

    # 9. PARK REALISTIC SOVIET ZIL-130 FLATBED TRUCK AT THE FUELING ISLAND (X=-4237..-4225, Z=3040..3044, facing WEST!)
    #    Built BEFORE canopy ceiling lamps & cables so truck volume NEVER overwrites Y=90 overhead fixtures!
    build_zil130_flatbed_truck(wb, x_front=-4237, z_center=3042, facing_west=True)

    # 10. LIGHTING (pump shed lamp + 3 fueling canopy deng_1 lamps placed strictly AFTER ZIL-130!)
    wb.place_lamp((-4220, 88, 3025), "south", group="Насосная ГСМ", role="Светильник насосной")
    for lx in (-4236, -4231, -4226):
        wb.place_lamp((lx, 90, 3042), "east", group="Заправочный навес", role="Светильник заправки")

    # 11. PROPS INSIDE PUMP SHED & FUEL BUND VIA LAYOUTSOLVER
    with wb.create_solver() as solver:
        solver.reserve_doorway((sx0, FLOOR_Y, 3025), "east", depth=2, half_width=1, label="pump_shed_door")
        solver.reserve_corridor(-4244, -4239, FLOOR_Y, 3023, 3027, label="catwalk_stair_approach")
        solver.reserve_corridor(-4244, -4223, FLOOR_Y, 3039, 3046, label="fueling_drive_lane")

        # Pump shed interior: diesel pump generator, electrical cabinet, tools, clutter
        pump_panel = _must(solver.place_against_wall("dian_xiang_6", "east", sx1, [3021, 3022, 3023], FLOOR_Y, role="Щит управления насосной", group="Насосная ГСМ"), "pump_panel", wb, solver)
        _must(solver.place_against_wall("sfz_fadianji", "south", sz1, [-4220, -4219, -4221], FLOOR_Y, role="Топливный насос-генератор", group="Насосная ГСМ"), "pump_gen", wb, solver)
        _must(solver.place_against_wall("sfz_gongjuxiang", "north", sz0, [-4221, -4220], FLOOR_Y, role="Инструмент насосной", group="Насосная ГСМ"), "pump_tools", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_dishangdeqiyoutong"], (-4220, FLOOR_Y, 3027), radius=2, seed=361, group="Насосная ГСМ")

        # Fuel drum storage neat along West bund wall & south apron shoulder
        _must(solver.try_place_exact("you_tong_1", (-4243, FLOOR_Y, 3016), desired_front="east", role="Партия бочек ГСМ север", group="Топливный парк"), "fuel_drums_n", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4243, FLOOR_Y, 3019), desired_front="east", role="Бочка ГСМ", group="Топливный парк"), "fuel_drum_m", wb, solver)
        _must(solver.try_place_exact("you_tong_1", (-4243, FLOOR_Y, 3032), desired_front="east", role="Партия бочек ГСМ юг", group="Топливный парк"), "fuel_drums_s", wb, solver)
        _must(solver.try_place_exact("sfz_dishangdeqiyoutong", (-4223, FLOOR_Y, 3038), desired_front="south", role="Канистра у заправки", group="Заправочный навес", require_front_clear=False), "island_can", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_lajidai"], (-4241, FLOOR_Y, 3034), radius=2, seed=367, group="Топливный парк")

    # Continuous logical cable: Pump Shed dian_xiang_6 -> Pump Lamp -> South wall -> UNDER Pipe Rack (Y=89) -> ALL 3 Fueling Canopy Lamps!
    ppz = pump_panel.pos[2]
    wb.cable_line((-4217, 88, ppz), (-4220, 88, ppz), mount="ceiling")
    wb.cable_line((-4220, 88, ppz), (-4220, 88, 3030), mount="ceiling")
    # Exterior conduit running continuously under the grounded Y=90 steel pipe rack (Z=3032..3038, X=-4220..-4224) into Canopy!
    wb.cable_line((-4220, 89, 3032), (-4220, 89, 3037), mount="ceiling")
    wb.cable_line((-4221, 89, 3038), (-4224, 89, 3038), mount="ceiling")
    # Inside Fueling Canopy ceiling (Y=90 under solid Y=91 deck) feeding all 3 deng_1 lamps (-4226, -4231, -4236) with zero stubs!
    wb.cable_line((-4225, 90, 3039), (-4225, 90, 3042), mount="ceiling")
    wb.cable_line((-4227, 90, 3042), (-4230, 90, 3042), mount="ceiling")
    wb.cable_line((-4232, 90, 3042), (-4235, 90, 3042), mount="ceiling")


# =============================================================================
# ZONE 4: NORTH COURTYARD, STAGING BAY, NORTH-EAST TURNING PLAZA & EAST ALLEY
# =============================================================================

def build_north_yard_and_east_alley(wb: DisjointWorkbench):
    """Demolish legacy convoy, West Annex, half-cut APC & log stacks; pave wide yard & East Alley at Y=85."""
    # 1. COMPLETE DEMOLITION of legacy Stalwar Ural convoy, signs, melons, trees in North Yard (X=-4295..-4246, Z=3011..3047)
    _clear_box(wb, -4295, -4246, FLOOR_Y, 108, 3017, 3047)
    _clear_box(wb, -4281, -4246, FLOOR_Y, 108, 3011, 3017)
    _clear_foliage_and_legacy(wb, -4295, -4246, FLOOR_Y, 111, 3011, 3047)

    # 2. COMPLETE DEMOLITION of Box B North-East Turning Plaza (Z=3048..3067) & East Alley (X=-4254..-4247, Z=3048..3153)!
    _clear_box(wb, -4254, -4215, FLOOR_Y, 111, 3048, 3067)
    _clear_box(wb, -4254, -4247, FLOOR_Y, 111, 3068, 3153)
    _clear_foliage_and_legacy(wb, -4254, -4205, FLOOR_Y, 111, 3048, 3155)

    # 3. Pave North Courtyard (X=-4295..-4246, Z=3017..3047 & Z=3011..3016 east of KPP) at Y=85
    for x in range(-4295, -4246):
        for z in range(3011, 3048):
            if -4294 <= x <= -4282 and z <= 3017:
                continue  # Don't overwrite KPP guardhouse slab!
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            # Coherent tire-track roadway curving from North Road across Z=3040..3045 toward Fueling Canopy & East Alley!
            on_ew_lane = 3040 <= z <= 3045
            if on_ew_lane and z in (3041, 3044):
                mat = "clay"
            elif on_ew_lane:
                mat = "stone" if x % 4 == 0 else "smooth_stone"
            else:
                mat = _yard_concrete(x, z, salt=401)
            wb.set_block(x, GROUND_Y, z, mat)

    # 4. Pave North-East Turning Plaza (X=-4254..-4215, Z=3048..3067) & East Alley (X=-4254..-4247, Z=3068..3153) at Y=85!
    for x in range(-4254, -4214):
        for z in range(3048, 3068):
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            on_turn = (-4253 <= x <= -4248) or (3050 <= z <= 3056 and -4253 <= x <= -4230)
            wb.set_block(x, GROUND_Y, z, _yard_concrete(x, z, salt=419, wear=on_turn))

    for x in range(-4254, -4246):
        for z in range(3068, 3154):
            wb.set_block(x, GROUND_Y - 1, z, "stone")
            # Coherent wheel tracks down East Alley + turning arcs into Gate #1 (Z=3087) & Gate #2 (Z=3125)!
            in_gate_arc = (3084 <= z <= 3090) or (3122 <= z <= 3128)
            if x in (-4252, -4249) and not in_gate_arc:
                mat = "clay"
            elif in_gate_arc and z in (3085, 3089, 3123, 3127):
                mat = "clay"
            else:
                mat = _yard_concrete(x, z, salt=433)
            wb.set_block(x, GROUND_Y, z, mat)

    # 5. Open-Air Weathered 20-ft Shipping Container along North Wall (X=-4274..-4261, Z=3013..3017, open East end!)
    #    Modeled directly on Svalka Depot container — leaves huge 25+ m open concrete courtyard Z=3019..3047!
    cx0, cx1, cz0, cz1 = -4274, -4261, 3013, 3017
    for x in range(cx0, cx1 + 1):
        for z in range(cz0, cz1 + 1):
            is_side = z in (cz0, cz1)
            is_back = x == cx0
            is_corner = x in (cx0, cx1) and z in (cz0, cz1)
            wb.set_block(x, GROUND_Y, z, "redstone_ore" if (is_side or is_back) else "spruce_planks")
            cmat = "nether_bricks" if det_hash(x, 87, z, 444) < 0.35 else "terracotta"
            for y in (86, 87, 88):
                if is_corner:
                    wb.set_block(x, y, z, "redstone_ore")
                elif is_side or is_back:
                    wb.set_block(x, y, z, "redstone_ore" if (y == 86 and x % 4 == 0) else cmat)
                else:
                    wb.set_block(x, y, z, "air")
            wb.put_collapsible((x, 89, z), "redstone_ore" if is_corner else _roof_metal(x, z, 449), "up", (10, 10, 10, 10))
    # Swung-open thin (2/16 = 2px!) sheet-steel container double doors folded cleanly back at X=-4260..-4259!
    for dz, face in ((cz0, "south"), (cz1, "north")):
        for dx in (-4260, -4259):
            for y in (86, 87, 88):
                wb.put_collapsible((dx, y, dz), "redstone_ore" if y == 86 else "terracotta", face, (2, 2, 2, 2))

    # Sleek industrial yard floodlight masts with thin 4px FramedBlocks metal lamp hoods + vertical power conduit!
    # Positioned adjacent to solid perimeter walls so vertical bunker_cable climbs solidly up Y=86..89!
    for mx, mz, hood_dx, hood_dz, cab_mount, lamp_fac in (
        (-4247, 3011, 0, 1, "wall_north", "east"),
        (-4215, 3051, -1, 0, "wall_east", "south"),
    ):
        wb.set_block(mx, GROUND_Y, mz, "stone_bricks")
        wb.set_block(mx, 86, mz, "magenta_wool")
        wb.set_block(mx, 87, mz, "redstone_ore")
        for my in range(88, 95):
            wb.put_post((mx, my, mz), "redstone_ore" if my < 93 else "iron_block", axis="y")
        # Thin 4px horizontal metal bracket arm + 4px lamp hood directly atop Y=94 deng_1 (ZERO chunky concrete hammer!)
        wb.put_collapsible((mx, 95, mz), "redstone_ore", "up", (4, 4, 4, 4))
        wb.put_collapsible((mx + hood_dx, 95, mz + hood_dz), "cyan_terracotta", "up", (4, 4, 4, 4))
        wb.place_lamp((mx + hood_dx, 94, mz + hood_dz), lamp_fac, group="Освещение двора", role="Прожектор двора")
        # Vertical armored power conduit climbing the solid perimeter wall right beside the mast base
        cab_x = mx + (1 if cab_mount == "wall_north" else 0)
        cab_z = mz + (0 if cab_mount == "wall_north" else 1)
        wb.cable_line((cab_x, 86, cab_z), (cab_x, 89, cab_z), mount=cab_mount)

    # 6. Staging Bay & NE Plaza Edge Props via LayoutSolver (ZERO blocking of roads/turning lanes!)
    with wb.create_solver() as solver:
        solver.reserve_corridor(-4295, -4246, FLOOR_Y, 3022, 3047, label="north_courtyard_driveway")
        solver.reserve_corridor(-4254, -4222, FLOOR_Y, 3048, 3067, label="ne_turning_plaza")
        solver.reserve_corridor(-4254, -4247, FLOOR_Y, 3068, 3153, label="east_alley_clear")

        # Inside open shipping container (X=-4273..-4262, Z=3014..3016)
        _must(solver.try_place_exact("sfz_cangkuxiangzi", (-4272, FLOOR_Y, 3015), desired_front="east", role="Грузовой ящик контейнера", group="Контейнер снабжения"), "cont_crate1", wb, solver)
        _must(solver.try_place_exact("sfz_peijianxiang", (-4269, FLOOR_Y, 3015), desired_front="east", role="Запчасти в контейнере", group="Контейнер снабжения"), "cont_parts", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4266, FLOOR_Y, 3016), desired_front="north", role="Ящик инструмента", group="Контейнер снабжения"), "cont_tools", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_5", "zhi_xiang_1"], (-4264, FLOOR_Y, 3015), radius=1, seed=451, group="Контейнер снабжения")

        # Parts/pallet staging along North Wall between Container and Fuel Farm (X=-4257..-4248, Z=3013..3018)
        _must(solver.try_place_exact("sfz_huowujia", (-4255, FLOOR_Y, 3013), desired_front="south", role="Паллеты запчастей", group="Площадка хранения"), "yard_pallet", wb, solver)
        _must(solver.try_place_exact("sfz_diancangbandui", (-4252, FLOOR_Y, 3013), desired_front="south", role="Штабель поддонов", group="Площадка хранения"), "yard_stack", wb, solver)
        _must(solver.try_place_exact("sfz_gangguandui", (-4254, FLOOR_Y, 3016), desired_front="south", role="Штабель стальных труб", group="Площадка хранения"), "yard_pipes", wb, solver)
        _must(solver.try_place_exact("sfz_luntai", (-4249, FLOOR_Y, 3014), desired_front="south", role="Запасные шины ЗИЛ", group="Площадка хранения", require_front_clear=False), "yard_tire1", wb, solver)
        _must(solver.try_place_exact("sfz_luntai_2", (-4249, FLOOR_Y, 3016), desired_front="south", role="Шина на асфальте", group="Площадка хранения", require_front_clear=False), "yard_tire2", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_4", "sfz_laji_5", "sfz_dishangsanluodemuban"], (-4251, FLOOR_Y, 3018), radius=2, seed=457, group="Площадка хранения")

        # NE Plaza East-edge scrap/tire crib (tucked against East Wall X=-4219..-4216, Z=3052..3063!)
        _must(solver.try_place_exact("you_tong_1", (-4217, FLOOR_Y, 3053), desired_front="west", role="Бочки у забора", group="Восточный карман"), "plaza_drums", wb, solver)
        _must(solver.try_place_exact("sfz_luntai", (-4217, FLOOR_Y, 3056), desired_front="west", role="Склад покрышек", group="Восточный карман", require_front_clear=False), "plaza_tire1", wb, solver)
        _must(solver.try_place_exact("sfz_luntai_2", (-4218, FLOOR_Y, 3057), desired_front="west", role="Покрышка", group="Восточный карман", require_front_clear=False), "plaza_tire2", wb, solver)
        _must(solver.try_place_exact("sfz_gangguandui", (-4218, FLOOR_Y, 3061), desired_front="west", role="Запасные трубы", group="Восточный карман"), "plaza_pipes", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_laji_5", "sfz_dishangsanluodezhuantou"], (-4219, FLOOR_Y, 3059), radius=2, seed=463, group="Восточный карман")


# =============================================================================
# ZONE 5: GIANT INDUSTRIAL HANGAR E1 (X=-4246..-4217, Z=3068..3146 — 30x79m!)
#         BENCHMARK: SVALKA DEPOT + SVALKA MOTOR YARD
# =============================================================================

def build_giant_hangar_e1(wb: DisjointWorkbench):
    """Build monumental Svalka-tier Industrial Hangar E1 with 6 modular 13m bays,
    watertight 6-bay FramedBlocks sawtooth clerestory roof, TWO 5x5 unobstructed West truck gates,
    E-W inspection pit + ZIL-131 repair truck under overhead bridge crane hoist, heavy machining
    & engine-overhaul islands, North glazed Foreman Office + East Gallery with TWO grounded East stairs,
    and South service exit linked to East Alley and South Perimeter Service Gate!
    """
    x0, x1 = -4246, -4217  # 30m wide (5 spans x 6m)
    z0, z1 = 3068, 3146    # 79m long (6 bays x 13m: 3068, 3081, 3094, 3107, 3120, 3133, 3146)
    y_gnd = GROUND_Y       # 85
    y_flr = FLOOR_Y        # 86
    y_mez_slab = 91        # Mezzanine deck slab
    y_mez = 92             # Mezzanine standing Y
    y_eave = 98            # Top of perimeter walls & monolithic cross-beams

    bay_zs = [3068, 3081, 3094, 3107, 3120, 3133, 3146]
    pil_xs = {-4246, -4240, -4234, -4228, -4222, -4217}
    pil_zs = set(bay_zs)

    # 1. FULL CLEARANCE of old E1, protruding remnants & surrounding maintenance strip (X=-4246..-4215, Z=3067..3153)
    _clear_box(wb, x0, -4215, y_flr, 110, z0 - 1, 3153)

    # 2. Pave E1 Interior Concrete Floor + East Maintenance Strip + South Service Apron (Y=85)
    for x in range(x0, -4214):
        for z in range(z0 - 1, 3154):
            wb.set_block(x, y_gnd - 1, z, "stone")
            in_hangar = (x0 <= x <= x1) and (z0 <= z <= z1)
            in_south_walk = (x0 - 1 <= x <= x1) and (z1 + 1 <= z <= 3153)
            if in_hangar:
                heavy_oil = (
                    (-4244 <= x <= -4222 and 3083 <= z <= 3092)   # Bay 2 Vehicle Repair Bay
                    or (-4240 <= x <= -4226 and 3096 <= z <= 3118) # Bays 3-4 Machining & Overhaul
                    or (-4244 <= x <= -4225 and 3122 <= z <= 3129) # Bay 5 Cargo Drive-In Bay
                )
                wb.set_block(x, y_gnd, z, _yard_concrete(x, z, salt=501, wear=heavy_oil))
            elif in_south_walk:
                # Paved concrete South Service Walkway connecting E1 South Door -> East Alley & South Gate!
                wb.set_block(x, y_gnd, z, _yard_concrete(x, z, salt=509))
            else:
                wb.set_block(x, y_gnd, z, "cobblestone" if (x + z) % 3 == 0 else "smooth_stone")

    # 3. E-W ORIENTED VEHICLE INSPECTION PIT IN BAY 2 (X=-4241..-4224, Z=3086..3088)
    #    Directly aligned with West Truck Gate #1 (Z=3085..3089)!
    #    ZERO random concrete islands, ZERO orange_concrete — crisp walkable stairs at BOTH ends!
    pit_x0, pit_x1 = -4241, -4224
    pit_zc = 3087
    # Solid concrete pit tub (Y=82..85)
    wb.fill(pit_x0 - 1, pit_x1 + 1, 82, 85, pit_zc - 2, pit_zc + 2, "smooth_stone")
    # Yellow-black hazard safety curbs along North (Z=3085) & South (Z=3089) edges (supports truck tires!)
    for x in range(pit_x0 - 1, pit_x1 + 2):
        wb.set_block(x, y_gnd, pit_zc - 2, "emerald_ore" if x % 2 == 0 else "stone_bricks")
        wb.set_block(x, y_gnd, pit_zc + 2, "emerald_ore" if x % 2 == 0 else "stone_bricks")
    # Carve clean 2-block-deep open pit trench (floor slab Y=83, standing Y=84, clear air Y=84..85!)
    wb.fill(pit_x0, pit_x1, 84, 85, pit_zc - 1, pit_zc + 1, "air")
    for x in range(pit_x0, pit_x1 + 1):
        wb.set_block(x, 83, pit_zc, "andesite")
        wb.set_block(x, 83, pit_zc - 1, "clay")
        wb.set_block(x, 83, pit_zc + 1, "clay")
        wb.set_block(x, 84, pit_zc - 2, "stone_bricks")
        wb.set_block(x, 84, pit_zc + 2, "stone_bricks")
    # Walkable 2-step concrete stairs descending cleanly at BOTH West (X=-4241..-4240) and East (X=-4225..-4224) ends!
    for pz in (pit_zc - 1, pit_zc, pit_zc + 1):
        wb.set_block(pit_x0, 85, pz, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(pit_x0, 84, pz, "stone_bricks")
        wb.set_block(pit_x0 + 1, 84, pz, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(pit_x1, 85, pz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
        wb.set_block(pit_x1, 84, pz, "stone_bricks")
        wb.set_block(pit_x1 - 1, 84, pz, "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")

    # 4. ARTICULATED MONUMENTAL EXTERIOR WALLS (Y=86..98)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            on_ew = x in (x0, x1)
            on_ns = z in (z0, z1)
            if not (on_ew or on_ns):
                continue
            is_corner = on_ew and on_ns
            # Also make X=x1, Z=3090 a solid masonry riser pier for the 2F East Gallery electrical cabinet & conduit!
            is_pil = is_corner or (on_ew and z in pil_zs) or (on_ns and x in pil_xs) or (x == x1 and z == 3090)
            local_z = (z - z0) % 13
            local_x = (x - x0) % 6
            # High ribbon industrial clerestory glazing (Y=93..96) on all 4 facades
            in_hi_win = (on_ew and 2 <= local_z <= 11) or (on_ns and 1 <= local_x <= 4 and x < x1 - 1)
            # Lower workshop armored windows (Y=88..90) on non-gate bays
            in_lo_win = (
                (x == x1 and 3 <= local_z <= 10)
                or (x == x0 and 3 <= local_z <= 10 and not (3081 <= z <= 3094 or 3120 <= z <= 3133))
                or (on_ns and 2 <= local_x <= 4 and not (-4236 <= x <= -4231))
            )

            for y in range(y_flr, y_eave + 1):
                rel = y - y_flr  # 0..12
                if is_pil:
                    if rel <= 1:
                        mat = "magenta_wool"
                    elif rel == 12:
                        mat = "stone_bricks"
                    else:
                        mat = "gray_wool" if rel % 2 == 0 else "stone_bricks"
                    wb.set_block(x, y, z, mat)
                elif rel in (7, 8, 9, 10) and in_hi_win:
                    # Multi-pane Soviet factory glazing with steel mullions & subtle weathered breakage
                    is_mull = (on_ew and local_z in (5, 8)) or (on_ns and local_x == 3) or (rel == 9)
                    if is_mull:
                        wb.iron_bar(x, y, z, n=on_ew, s=on_ew, e=on_ns, w=on_ns)
                    elif det_hash(x * 3 + y, y, z, 521) < 0.08:
                        wb.set_block(x, y, z, "air")
                    else:
                        wb.glass_pane(x, y, z, "z" if on_ew else "x", stained=True)
                elif rel in (2, 3, 4) and in_lo_win:
                    if rel == 3 and ((on_ew and local_z in (5, 8)) or (on_ns and local_x == 3)):
                        wb.iron_bar(x, y, z, n=on_ew, s=on_ew, e=on_ns, w=on_ns)
                    else:
                        wb.glass_pane(x, y, z, "z" if on_ew else "x", stained=True)
                elif rel == 0:
                    wb.set_block(x, y, z, "magenta_wool")
                elif rel == 1:
                    wb.set_block(x, y, z, "andesite")
                elif rel <= 5:
                    wb.set_block(x, y, z, _brick_wall(x, y, z, 533))
                elif rel == 6:
                    wb.set_block(x, y, z, "stone_bricks")  # Continuous precast concrete belt course!
                elif rel == 11:
                    wb.set_block(x, y, z, "gray_wool")
                else:
                    wb.set_block(x, y, z, "stone_bricks")  # Precast concrete eaves cornice!

    # 45-degree battered concrete exterior plinth skirts on North & South walls
    # (West wall stays flush on X=-4246 for full East Alley; East wall stays flush on X=-4217 for 2m east service walk!)
    for x in range(x0, x1 + 1):
        if not (-4236 <= x <= -4231):
            wb.put_collapsible((x, y_flr, z0 - 1), "stone_bricks", "up", up_ns(2, 14))
        if not (-4235 <= x <= -4231):
            wb.put_collapsible((x, y_flr, z1 + 1), "stone_bricks", "up", up_ns(14, 2))

    # 5. TWO WIDE UNOBSTRUCTED 5x5 TRUCK GATES ON WEST WALL (X=-4246) + NORTH & SOUTH SERVICE PORTALS
    # Gate #1 (Bay 2 North): Z=3085..3089, Y=86..90 -> straight into E-W Inspection Pit!
    # Gate #2 (Bay 5 South): Z=3123..3127, Y=86..90 -> straight into Open Cargo Drive-In Bay!
    for gz0, gz1 in ((3085, 3089), (3123, 3127)):
        wb.fill(x0, x0, y_flr, y_flr + 4, gz0, gz1, "air")  # Full 5x5 unobstructed clear drive-in!
        # Yellow-black hazard steel jambs flanking the opening
        for jz in (gz0 - 1, gz1 + 1):
            for y in range(y_flr, y_flr + 5):
                wb.set_block(x0, y, jz, "emerald_ore" if y <= y_flr + 3 else "redstone_ore")
        # Raised rolled corrugated steel garage shutter at Y=91..92 + concrete cornice above
        for z in range(gz0, gz1 + 1):
            wb.set_block(x0, y_gnd, z, "chiseled_stone_bricks")
            wb.set_block(x0, y_flr + 5, z, "cyan_concrete")
            wb.set_block(x0, y_flr + 6, z, "stone_bricks")
            # Subtle chamfered top corners (Y=90 left/right edges only — keeps 5m center full height!)
        wb.put_collapsible((x0, y_flr + 4, gz0), "redstone_ore", "down", down_ns(10, 0))
        wb.put_collapsible((x0, y_flr + 4, gz1), "redstone_ore", "down", down_ns(0, 10))
        # Protective exterior concrete rain lintel projecting 1 block high at Y=92 (well above trucks!)
        for z in range(gz0 - 1, gz1 + 2):
            wb.put_collapsible((x0 - 1, y_flr + 6, z), "stone_bricks", "down", down_ew(2, 12))

    # North Service / Forklift Portal (X=-4235..-4232, Z=3068, 4 wide x 4 tall Y=86..89)
    wb.cut_through_portal(wall_axis="z", wall_coord=z0, thickness=1, span_min=-4235, span_max=-4232, y_floor=y_flr, height=4, frame_mat="redstone_ore", arch_chamfer=True)
    for jx in (-4236, -4231):
        for y in range(y_flr, y_flr + 4):
            wb.set_block(jx, y, z0, "emerald_ore" if y <= y_flr + 2 else "stone_bricks")

    # South Pedestrian / Service Exit (X=-4234..-4232, Z=3146, 3 wide x 3 tall Y=86..88) + hinged open iron_doors + sloped rain hood
    wb.cut_through_portal(wall_axis="z", wall_coord=z1, thickness=1, span_min=-4234, span_max=-4232, y_floor=y_flr, height=3, frame_mat="redstone_ore", arch_chamfer=True)
    wb.place_open_iron_door(-4234, y_flr, z1, facing="north", hinge="left")   # hugs WEST jamb (-4235)
    wb.place_open_iron_door(-4232, y_flr, z1, facing="north", hinge="right")  # hugs EAST jamb (-4231)
    for x in range(-4235, -4230):
        wb.put_collapsible((x, y_flr + 3, z1 + 1), "nether_bricks", "up", up_ns(12, 2))
    wb.put_collapsible((-4235, y_flr + 2, z1 + 1), "stone_bricks", "down", down_ns(12, 2))
    wb.put_collapsible((-4231, y_flr + 2, z1 + 1), "stone_bricks", "down", down_ns(12, 2))

    # 6. WATERTIGHT 6-BAY FRAMEDBLOCKS SAWTOOTH CLERESTORY ROOF (Y=99..104)
    #    Aligned strictly to modular 13m bays — zero comb gaps, zero floating purlins, zero black_concrete!
    for b_idx in range(6):
        bz0, bz1 = bay_zs[b_idx], bay_zs[b_idx + 1]
        span = bz1 - bz0  # 13m
        # Vertical North-facing glazed clerestory monitor face at Z=bz0 (Y=99..104)
        for x in range(x0, x1 + 1):
            is_end = x in (x0, x1)
            is_truss = x in pil_xs
            for y in range(99, 105):
                if is_end:
                    wb.set_block(x, y, bz0, "stone_bricks" if y == 104 else "gray_wool")
                elif y in (99, 104) or is_truss:
                    wb.set_block(x, y, bz0, "redstone_ore" if y == 104 else "cyan_terracotta")
                else:
                    if det_hash(x * 5 + y, y, bz0, 563) < 0.06:
                        wb.set_block(x, y, bz0, "air")
                    else:
                        wb.glass_pane(x, y, bz0, "x", stained=True)

        # Continuous exact-0/16 sloped corrugated metal roof deck from Z=bz0+1 down to Z=bz1
        for z in range(bz0 + 1, bz1 + 1):
            t0 = (z - bz0 - 1) / float(span)
            t1 = (z - bz0) / float(span)
            h_n = 104.8 - t0 * 5.6
            h_s = 104.8 - t1 * 5.6
            base_y = math.floor(min(h_n, h_s))
            dn = max(2, min(16, round((h_n - base_y) * 16)))
            ds = max(2, min(16, round((h_s - base_y) * 16)))
            for x in range(x0, x1 + 1):
                if x in (x0, x1):
                    # Solid flush precast concrete parapet/gable triangle underneath sawtooth slope!
                    for fy in range(99, base_y):
                        wb.set_block(x, fy, z, "gray_wool")
                    wb.put_collapsible((x, base_y, z), "stone_bricks", "up", up_ns(dn, ds))
                else:
                    rmat = "redstone_ore" if (x in pil_xs) else _roof_metal(x, z, 571 + b_idx * 7)
                    wb.put_collapsible((x, base_y, z), rmat, "up", up_ns(dn, ds))
                    # Solid underside step-seal whenever slope drops a Y-layer so zero diagonal light slivers!
                    prev_h_s = 104.8 - ((z - 1 - bz0) / float(span)) * 5.6
                    prev_by = math.floor(min(104.8 - ((z - 2 - bz0) / float(span)) * 5.6, prev_h_s)) if z > bz0 + 1 else 104
                    if base_y < prev_by:
                        wb.set_block(x, base_y, z - 1, "cyan_terracotta")

    # 7. INTERIOR MONOLITHIC HAUNCHED CONCRETE ROOF BEAMS AT Y=98 (every 13m structural bay!)
    for zb in bay_zs[1:-1]:
        wb.build_monolithic_beam(axis="x", span_min=x0 + 1, span_max=x1 - 1, cross_coord=zb, y_beam=y_eave, material="stone_bricks", depth=10)

    # Twin Longitudinal Overhead Steel Lighting Conduit Spines at Y=98 (X=-4236 & X=-4228, Z=3092..3145)
    # Tied solidly into every transverse cross-beam (3094, 3107, 3120, 3133) & South Wall (3146), carrying 10 center-axis deng_1 lamps at Y=97!
    for sx in (-4236, -4228):
        for sz in range(3092, z1):
            wb.set_block(sx, y_eave, sz, "stone_bricks" if sz in pil_zs else "redstone_ore")

    # 8. OVERHEAD INDUSTRIAL BRIDGE CRANE («Мостовой кран», Y=96..98 — ZERO black_concrete!)
    #    Runway rails along West Wall (X=-4245) & East Wall (X=-4218) across Bays 2..6 (Z=3082..3145)
    #    Make X=-4218, Z=3090..3108 a solid steel box-beam crane girder so 2F East Gallery lamps & ceiling cable mount solidly underneath!
    for z in range(3082, z1):
        wb.put_collapsible((x0 + 1, 96, z), "redstone_ore", "down", down_ew(14, 4))
        if 3090 <= z <= 3108:
            wb.set_block(x1 - 1, 96, z, "redstone_ore" if z not in (3094, 3107) else "stone_bricks")
        else:
            wb.put_collapsible((x1 - 1, 96, z), "redstone_ore", "down", down_ew(4, 14))
    # Heavy double-girder bridge crane positioned over Bay 2 (Z=3086..3088) directly above Truck #2!
    for x in range(x0 + 1, x1):
        is_truck = x in (x0 + 1, x0 + 2, x1 - 2, x1 - 1)
        wb.set_block(x, 97, 3086, "redstone_ore" if is_truck else "emerald_ore")
        wb.set_block(x, 97, 3088, "redstone_ore" if is_truck else "emerald_ore")
        wb.put_collapsible((x, 97, 3087), "cyan_terracotta", "down", (6, 6, 6, 6))
    # Proper Top Wheeled Trolley Carriage + Cylindrical Winch Drum & Motor Housing sitting ON TOP of twin girders (Y=98)!
    for tx in (-4237, -4235):
        wb.put_collapsible((tx, 98, 3086), "black_wool", "up", (10, 10, 10, 10))  # Steel/rubber flanged trolley wheels!
        wb.put_collapsible((tx, 98, 3088), "black_wool", "up", (10, 10, 10, 10))
        wb.set_block(tx, 98, 3087, "redstone_ore" if tx == -4237 else "emerald_ore")  # Electric motor & gearbox housing
    wb.put_collapsible((-4236, 98, 3086), "cyan_terracotta", "up", up_ns(6, 12))
    wb.put_collapsible((-4236, 98, 3088), "cyan_terracotta", "up", up_ns(12, 6))
    wb.put_collapsible((-4236, 98, 3087), "iron_block", "up", (14, 14, 14, 14))  # Cable winch drum!
    # Beveled underslung pulley frame directly beneath girders (Y=96)
    wb.put_collapsible((-4237, 96, 3087), "redstone_ore", "down", down_ew(6, 12))
    wb.set_block(-4236, 96, 3087, "redstone_ore")
    wb.put_collapsible((-4235, 96, 3087), "redstone_ore", "down", down_ew(12, 6))
    # Taut steel hoist cable (Y=95..93) -> yellow-black hazard sheave pulley block (Y=92) -> tapered steel crane hook (Y=91)!
    for hy in (95, 94, 93):
        wb.iron_bar(-4236, hy, 3087)
    wb.put_collapsible((-4236, 92, 3087), "emerald_ore", "down", (12, 12, 12, 12))
    wb.put_collapsible((-4236, 91, 3087), "redstone_ore", "down", (6, 6, 4, 4))

    # 9. NORTH MEZZANINE (Z=3069..3081) + EAST CATWALK GALLERY (X=-4223..-4218, Z=3081..3114)
    #    Deck slab at Y=91 (standing Y=92). Leaves West Wall & BOTH Truck Gates 100% open floor-to-roof!
    # Grounded concrete columns supporting Mezzanine & East Gallery
    mez_cols = [
        (-4240, 3081), (-4234, 3081), (-4228, 3081), (-4223, 3081),
        (-4223, 3094), (-4223, 3107), (-4223, 3114),
    ]
    for cx, cz in mez_cols:
        for y in range(y_flr, y_mez_slab + 1):
            wb.set_block(cx, y, cz, "magenta_wool" if y == y_flr else ("stone_bricks" if y == y_mez_slab else "gray_wool"))

    # North Mezzanine Deck (X=-4245..-4218, Z=3069..3081, Y=91)
    for x in range(x0 + 1, x1):
        for z in range(z0 + 1, 3082):
            in_office = (x <= -4232 and z <= 3080)
            wb.set_block(x, y_mez_slab, z, "dark_oak_planks" if in_office else ("redstone_ore" if z == 3081 else "smooth_stone"))

    # East Catwalk Gallery Deck (X=-4223..-4218, Z=3082..3114, Y=91)
    for x in range(-4223, x1):
        for z in range(3082, 3115):
            wb.set_block(x, y_mez_slab, z, "redstone_ore" if x == -4223 else "smooth_stone")

    # Continuous iron_bars safety railings along open mezzanine/gallery edges (Y=92)
    for x in range(-4231, -4223):
        wb.iron_bar(x, y_mez, 3081, e=True, w=(x > -4231))
    wb.iron_bar(-4223, y_mez, 3081, w=True, s=True)
    for z in range(3082, 3115):
        wb.iron_bar(-4223, y_mez, z, n=True, s=(z < 3114))
    for x in range(-4222, -4220):
        wb.iron_bar(x, y_mez, 3114, e=(x < -4221), w=True)

    # 9B. GLAZED FOREMAN & DISPATCH OFFICE ON NORTH-WEST MEZZANINE (X=-4245..-4232, Z=3069..3080, Y=92..96)
    ox0, ox1, oz0, oz1 = -4245, -4232, 3069, 3080
    # South panoramic glazed wall (Z=3080) + East partition wall (X=-4232) with doorway into Tool Crib!
    for x in range(ox0, ox1 + 1):
        for y in range(92, 96):
            is_win = (y in (93, 94)) and (-4244 <= x <= -4233) and (x not in (-4240, -4236))
            if is_win:
                wb.glass_pane(x, y, oz1, "x", stained=True)
            else:
                wb.set_block(x, y, oz1, "green_wool" if y == 92 else ("stone_bricks" if y == 95 else "white_concrete"))
    for z in range(oz0, oz1 + 1):
        for y in range(92, 96):
            is_door = (3074 <= z <= 3075) and (y <= 94)
            is_win = (y in (93, 94)) and z in (3071, 3072, 3077, 3078)
            if is_door:
                wb.set_block(ox1, y, z, "air")
            elif 3074 <= z <= 3075 and y == 95:
                wb.set_block(ox1, y, z, "redstone_ore")
            elif is_win:
                wb.glass_pane(ox1, y, z, "z", stained=True)
            else:
                wb.set_block(ox1, y, z, "green_wool" if y == 92 else ("stone_bricks" if y == 95 else "white_concrete"))
    # Properly hinged open steel doors on Foreman Office East doorway (X=-4232, Z=3074..3075)!
    wb.place_open_iron_door(ox1, 92, 3074, facing="west", hinge="right")  # hugs NORTH jamb (3073)
    wb.place_open_iron_door(ox1, 92, 3075, facing="west", hinge="left")   # hugs SOUTH jamb (3076)
    # Solid office ceiling slab at Y=96 (full 16/16 for deng_1 lamps!)
    for x in range(ox0, ox1 + 1):
        for z in range(oz0, oz1 + 1):
            wb.set_block(x, 96, z, "purple_glazed_terracotta" if (x < ox1 and z < oz1) else "stone_bricks")

    # 9C. 2F EAST MEZZANINE CRANE-OPERATOR CONTROL STATION & OVERHEAD LIGHT-BRIDGE BEAM!
    # Crane-operator & electrical control console overlooking hangar floor along South railing (Z=3080, X=-4230..-4225)!
    for cx, cmat in (
        (-4230, "redstone_ore"),
        (-4229, "orange_glazed_terracotta"),      # Crane telemetry & radio console!
        (-4228, "light_gray_glazed_terracotta"),  # Bridge crane hoist switchboard!
        (-4227, "white_glazed_terracotta"),       # Voltage & load gauges!
        (-4226, "orange_glazed_terracotta"),      # Dispatch intercom!
        (-4225, "redstone_ore"),
    ):
        if "glazed" in cmat:
            wb.set_block(cx, y_mez, 3080, cmat, facing="north")
        else:
            wb.set_block(cx, y_mez, 3080, cmat)
    # Overhead steel light-bridge beam across 2F East Mezzanine at Y=96, Z=3074 (X=-4231..-4218) carrying 2 deng_1 lamps!
    for lx in range(-4231, x1):
        wb.set_block(lx, 96, 3074, "redstone_ore" if lx not in (-4228, -4222) else "stone_bricks")

    # 10. TWO GROUNDED RAILED 2-BLOCK-WIDE STAIRCASES ALONG EAST WALL (ZERO interference with West Gates!)
    # Staircase A (Bay 4/5 East Wall): X=-4219..-4218, Z=3120 -> 3115 climbing North onto East Gallery Z=3114 (Y=92)!
    for i in range(6):
        sz = 3120 - i  # 3120..3115
        sy = 86 + i    # 86..91
        for sx in (-4219, -4218):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(86, sy):
                wb.set_block(sx, fy, sz, "stone_bricks")
            for hy in range(sy + 1, min(96, sy + 5)):
                wb.set_block(sx, hy, sz, "air")
        # Solid stepped concrete parapet + continuous iron_bars handrail on open West side (X=-4220)!
        for fy in range(86, sy + 1):
            wb.set_block(-4220, fy, sz, "stone_bricks")
        wb.iron_bar(-4220, sy + 1, sz, n=True, s=True)

    # Staircase B (Bay 1 East Wall): X=-4219..-4218, Z=3078 -> 3073 climbing North onto North Mezzanine Z=3072 (Y=92)!
    # Cut clean stairwell opening in Y=91 slab (Z=3074..3078, X=-4219..-4218) + guardrail along X=-4220!
    wb.fill(-4219, -4218, y_mez_slab, y_mez_slab, 3074, 3078, "air")
    for i in range(6):
        sz = 3078 - i  # 3078..3073
        sy = 86 + i    # 86..91
        for sx in (-4219, -4218):
            wb.set_block(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(86, sy):
                wb.set_block(sx, fy, sz, "stone_bricks")
            for hy in range(sy + 1, min(97, sy + 5)):
                wb.set_block(sx, hy, sz, "air")
        for fy in range(86, sy + 1):
            wb.set_block(-4220, fy, sz, "stone_bricks")
        wb.iron_bar(-4220, sy + 1, sz, n=True, s=True)
    # 2F guardrail around stairwell opening along X=-4220 (Z=3073..3078) + South edge (Z=3078)
    for z in range(3073, 3079):
        wb.iron_bar(-4220, y_mez, z, n=(z > 3073), s=(z < 3078), e=(z == 3078))
    wb.iron_bar(-4219, y_mez, 3078, e=True, w=True)
    wb.iron_bar(-4218, y_mez, 3078, w=True)

    # 11. PARK TRUCK #2 (ZIL-131 REPAIR TRUCK) STRADDLING BAY 2 INSPECTION PIT (X=-4238..-4227, Z=3085..3089)!
    #     Popped hood at X=-4237..-4235 directly beneath Overhead Bridge Crane Hoist (-4236, 3087)!
    build_zil131_repair_truck(wb, x_front=-4238, z_center=3087)

    # 12. PURPOSEFUL INDUSTRIAL WORK ZONES & MACHINERY ISLANDS (Bays 3 & 4 — ZERO empty dancefloor!)
    # (A) Bay 3 Heavy Soviet Screw-Cutting Lathe & Hydraulic Press Island (X=-4237..-4229, Z=3098..3104)
    #     Surrounded by wide 4m West aisle (X=-4244..-4239) and 4m East aisle (X=-4228..-4224)!
    for x in range(-4237, -4228):
        for z in (3099, 3100, 3103, 3104):
            wb.set_block(x, y_gnd, z, "stone_bricks")
    # Heavy Lathe Machine Bed (Z=3099, X=-4237..-4230)
    wb.set_block(-4237, y_flr, 3099, "redstone_ore")
    wb.set_block(-4237, y_flr + 1, 3099, "light_gray_glazed_terracotta", facing="west")  # Lathe control box!
    for x in range(-4236, -4230):
        wb.set_block(x, y_flr, 3099, "cyan_terracotta" if x % 2 == 0 else "iron_block")
        if x in (-4235, -4234):
            wb.set_block(x, y_flr + 1, 3099, "iron_block")  # Headstock & chuck!
        elif x == -4231:
            wb.put_collapsible((x, y_flr + 1, 3099), "redstone_ore", "up", (10, 10, 10, 10))  # Tailstock
    # Hydraulic Vertical Press Frame (Z=3104, X=-4236..-4231)
    for x in (-4236, -4231):
        for y in range(y_flr, y_flr + 4):
            wb.set_block(x, y, 3104, "redstone_ore" if y in (y_flr, y_flr + 3) else "gray_wool")
    for x in range(-4235, -4231):
        wb.set_block(x, y_flr, 3104, "stone_bricks")
        wb.set_block(x, y_flr + 3, 3104, "redstone_ore")
    wb.set_block(-4234, y_flr + 1, 3104, "iron_block")
    wb.set_block(-4233, y_flr + 2, 3104, "iron_block")
    wb.set_block(-4236, y_flr + 1, 3103, "white_glazed_terracotta", facing="north")  # Hydraulic pressure gauge!

    # (B) Bay 4 Engine Overhaul A-Frame Gantry & Test Stand Island (X=-4236..-4229, Z=3111..3117)
    for x in (-4236, -4230):
        for z in (3112, 3116):
            wb.set_block(x, y_flr, z, "stone_bricks")
            for y in range(y_flr + 1, y_flr + 4):
                wb.set_block(x, y, z, "redstone_ore")
        for z in range(3112, 3117):
            wb.set_block(x, y_flr + 3, z, "redstone_ore")
    for x in range(-4236, -4229):
        wb.set_block(x, y_flr + 4, 3114, "emerald_ore" if x in (-4234, -4232) else "redstone_ore")
    # Hoist chain down to V8 diesel engine block on timber/steel overhaul cradle
    wb.iron_bar(-4233, y_flr + 3, 3114)
    wb.iron_bar(-4233, y_flr + 2, 3114)
    wb.set_block(-4233, y_flr + 1, 3114, "iron_block")
    wb.set_block(-4232, y_flr + 1, 3114, "nether_bricks")
    for ex in (-4234, -4233, -4232):
        wb.put_collapsible((ex, y_flr, 3114), "spruce_wood", "up", (10, 10, 10, 10))

    # (C) Bay 5 Crisp 6m Truck Entry Lane (Z=3122..3127) + Loading Dock Bumper & Flanking Work Islands!
    # Concrete truck loading-dock bumper at East end of Bay 5 truck bay (X=-4224, Z=3122..3127)
    for z in (3123, 3124, 3126, 3127):
        wb.set_block(-4224, y_flr, z, "emerald_ore" if z in (3123, 3127) else "stone_bricks")
        wb.put_collapsible((-4224, y_flr + 1, z), "stone_bricks", "up", (4, 4, 4, 4))
    # Industrial steel/concrete lane-boundary bumper bollards (1.25m tall) along BOTH edges of the 6m truck lane (Z=3121 & Z=3128)!
    for bx in (-4241, -4235, -4229, -4224):
        for bz in (3121, 3128):
            wb.set_block(bx, y_flr, bz, "emerald_ore")
            wb.put_collapsible((bx, y_flr + 1, bz), "stone_bricks", "up", (5, 5, 5, 5))
    for gx in (-4243, -4237, -4231, -4225):
        wb.set_block(gx, y_gnd, 3122, "emerald_ore" if gx in (-4243, -4225) else "stone_bricks")
        wb.set_block(gx, y_gnd, 3127, "emerald_ore" if gx in (-4243, -4225) else "stone_bricks")

    # (D) Bay 5 South-West Welding & Fabrication Workbench Island (X=-4240..-4234, Z=3130..3131)
    for x in range(-4240, -4233):
        wb.set_block(x, y_gnd, 3130, "stone_bricks")
        wb.set_block(x, y_gnd, 3131, "stone_bricks")
    for x in (-4240, -4239, -4238):
        wb.set_block(x, y_flr, 3130, "redstone_ore" if x == -4240 else "cyan_terracotta")
    wb.set_block(-4239, y_flr + 1, 3130, "iron_block")  # Heavy welding vice & steel plate jig
    wb.set_block(-4240, y_flr + 1, 3130, "light_gray_glazed_terracotta", facing="north")  # Welding transformer!

    # (E) Bay 5 South-East Tire, Axle & Cable-Drum Staging Island (X=-4228..-4223, Z=3130..3131)
    for x in (-4227, -4226, -4225):
        wb.put_collapsible((x, y_flr, 3130), "spruce_wood", "up", (10, 10, 10, 10))
    wb.put_collapsible((-4227, y_flr + 1, 3130), "black_wool", "up", (14, 14, 14, 14))
    wb.put_collapsible((-4225, y_flr + 1, 3130), "black_wool", "up", (14, 14, 14, 14))
    wb.put_post((-4226, y_flr + 1, 3130), "iron_block", axis="x")  # Spare truck axle mounted across wheelset!

    # 13. FULL INDUSTRIAL LIGHTING (deng_1) & CONTINUOUS LOGICAL raidpack:bunker_cable NETWORK!
    # A. Under North Mezzanine (Y=91 solid slab -> deng_1 at Y=90)
    for lx in (-4242, -4235, -4227):
        wb.place_lamp((lx, 90, 3074), "east", group="Освещение E1 (под антресолью)", role="Потолочный светильник")
    # B. Under East Catwalk Gallery (Y=91 solid slab -> deng_1 at Y=90)
    for lz in (3086, 3096, 3106, 3112):
        wb.place_lamp((-4220, 90, lz), "south", group="Освещение E1 (под восточной галереей)", role="Светильник под галереей")
    # C. Inside Foreman Office (Y=96 solid slab -> deng_1 at Y=95)
    wb.place_lamp((-4241, 95, 3074), "east", group="Освещение диспетчерской E1", role="Светильник кабинета")
    wb.place_lamp((-4235, 95, 3074), "east", group="Освещение диспетчерской E1", role="Светильник кабинета")
    # D. 2F East Mezzanine Crane Control Station Overhead Lamps (under Y=96 light-bridge beam at Z=3074 -> Y=95!)
    wb.place_lamp((-4228, 95, 3074), "east", group="Освещение 2 этажа E1 (пост крана)", role="Светильник поста крана")
    wb.place_lamp((-4222, 95, 3074), "east", group="Освещение 2 этажа E1 (пост крана)", role="Светильник поста крана")
    # E. 2F East Gallery Overhead Lamps mounted under solid Y=96 box-beam crane girder (Z=3094, Z=3107 -> Y=95!)
    for lz in (3094, 3107):
        wb.place_lamp((-4218, 95, lz), "south", group="Освещение 2 этажа E1", role="Светильник верхней галереи")
    # F. 10 CENTER-AXIS OVERHEAD MAIN-HALL CEILING LAMPS (under twin Y=98 steel spines at X=-4236 & X=-4228 -> Y=97!)
    for sx in (-4236, -4228):
        for lz in (3096, 3108, 3120, 3132, 3142):
            wb.place_lamp((sx, 97, lz), "south", group="Центральное освещение пролётов E1", role="Подвесной потолочный светильник цеха")
    # G. Grounded Wall-Mounted Concrete Lighting Corbels along West Wall (X=-4245) & South-East Wall (X=-4218) at Y=92 -> deng_1 at Y=91!
    for lz in (3094, 3107, 3120, 3133, 3142):
        wb.set_block(-4245, 92, lz, "stone_bricks")
        wb.place_lamp((-4245, 91, lz), "south", group="Освещение E1 (западная стена)", role="Настенный промышленный светильник")
    for lz in (3126, 3138):
        wb.set_block(-4218, 92, lz, "stone_bricks")
        wb.place_lamp((-4218, 91, lz), "south", group="Освещение E1 (восточная стена)", role="Настенный промышленный светильник")

    # Wall vents & embedded control panels along East interior wall
    for vz in (3090, 3103, 3116, 3129, 3140):
        wb.add_wall_vent((x1, 90, vz), "west")
    wb.add_wall_panel_bay((x1, 87, 3095), "west", "electric")
    wb.add_wall_panel_bay((x1, 87, 3096), "west", "gauges")

    # 14. RICH VARIED INTERIORS VIA LAYOUTSOLVER (Ground + Mezzanine + Foreman Office — ASSERT EVERY CRITICAL PROP!)
    with wb.create_solver() as solver:
        # Hard reservations for ALL gates, portals, main aisles, inspection pit & stair landings!
        solver.reserve_doorway((x0, y_flr, 3087), "east", depth=6, half_width=3, label="e1_west_gate_1")
        solver.reserve_doorway((x0, y_flr, 3125), "east", depth=10, half_width=2, label="e1_west_gate_2")
        solver.reserve_doorway((-4234, y_flr, z0), "south", depth=4, half_width=2, label="e1_north_portal")
        solver.reserve_doorway((-4233, y_flr, z1), "north", depth=4, half_width=2, label="e1_south_exit")
        solver.reserve_corridor(-4243, -4242, y_flr, 3082, 3120, label="e1_west_main_aisle")
        solver.reserve_corridor(-4225, -4224, y_flr, 3082, 3119, label="e1_east_main_aisle")
        solver.reserve_corridor(-4245, -4225, y_flr, 3122, 3127, label="e1_bay5_truck_corridor_6m")
        solver.reserve_corridor(-4235, -4231, y_flr, 3133, 3145, label="e1_bay6_south_exit_aisle")
        solver.reserve_corridor(-4242, -4223, y_flr, 3084, 3090, label="e1_bay2_pit_and_truck")
        solver.reserve_corridor(-4221, -4218, y_flr, 3072, 3080, label="e1_stair_b_1f")
        solver.reserve_corridor(-4221, -4218, y_flr, 3114, 3122, label="e1_stair_a_1f")
        solver.reserve_corridor(-4222, -4220, y_mez, 3072, 3114, label="e1_east_gallery_walkway")
        solver.reserve_corridor(-4231, -4229, y_mez, 3073, 3077, label="e1_mez_west_passage")
        solver.reserve_doorway((ox1, y_mez, 3074), "west", depth=1, half_width=1, label="foreman_office_door")

        # --- BAY 1 GROUND (Under North Mezzanine — Tool Issue Counter & Battery/Switchgear Workbench flanking 4m North Portal aisle!) ---
        # West Tool Issue Crib & Lockers
        _must(solver.place_wall_row(["sfz_huojiaman", "sfz_tiejiazichang", "sfz_daxinggongjuxiang"], "north", z0, -4244, -4238, y_flr, gap=1, role="Инструментальная", group="Инструментальная E1"), "e1_bay1_racks", wb, solver)
        _must(solver.place_wall_row(["sfz_huangsetiepigui", "sfz_huangsetiepigui", "sfz_lantugongjutai"], "west", x0, 3070, 3079, y_flr, gap=1, role="Раздевалка и стол мастера", group="Инструментальная E1"), "e1_bay1_lockers", wb, solver)
        # Central-West Tool Issue Bench (X=-4239..-4237, Z=3075) & Central-East Battery/Test Workbench (X=-4229..-4226, Z=3075)
        # Keeps North Portal corridor X=-4235..-4232 wide open 4m while eliminating the Bay 1 11x11m EMPTY_CENTER_HALL!
        _must(solver.place_island_row(["gong_zuo_tai_2", "sfz_peijianxiang"], -4238, 3075, y_flr, axis="x", front_dir="south", spacing=2, group="Стойка выдачи инструмента E1"), "e1_bay1_issue_island", wb, solver)
        _must(solver.place_island_row(["wu_zi_xiang_3", "sfz_daxinggongjuxiang", "sfz_youtong"], -4228, 3075, y_flr, axis="x", front_dir="south", spacing=2, group="Зарядный пост подстанции E1"), "e1_bay1_batt_island", wb, solver)
        # East Switchgear Bay
        _must(solver.place_wall_row(["dian_xiang_6", "sfz_fadianji", "dian_xiang_6"], "north", z0, -4230, -4222, y_flr, gap=1, role="Силовой щит цеха", group="Электроузел E1"), "e1_bay1_power", wb, solver)

        # --- BAY 2 GROUND (Vehicle Repair Bay flanking Truck #2 & Inspection Pit) ---
        _must(solver.place_wall_row(["gong_zuo_tai_2", "sfz_gongjuxiang", "sfz_youtong"], "east", x1, 3083, 3092, y_flr, gap=1, role="Слесарный пост у ямы", group="Ремонтный пост E1"), "e1_bay2_east", wb, solver)
        _must(solver.try_place_exact("sfz_luntai", (-4221, y_flr, 3084), desired_front="west", role="Снятое колесо ЗИЛ", group="Ремонтный пост E1", require_front_clear=False), "e1_bay2_tire1", wb, solver)
        _must(solver.try_place_exact("sfz_luntai_2", (-4222, y_flr, 3091), desired_front="west", role="Покрышка на полу", group="Ремонтный пост E1", require_front_clear=False), "e1_bay2_tire2", wb, solver)
        _must(solver.try_place_exact("sfz_dishangdeqiyoutong", (-4221, y_flr, 3092), desired_front="north", role="Канистра масла", group="Ремонтный пост E1", require_front_clear=False), "e1_bay2_can", wb, solver)
        # Mechanic tool-cart & oil-drain station between Bay 2 Inspection Pit (Z=3089) and Bay 3 Lathe (Z=3099)
        _must(solver.place_island_row(["sfz_gongjuxiang", "sfz_youtong", "sfz_luntai"], -4231, 3094, y_flr, axis="x", front_dir="north", spacing=2, group="Слесарный пост между пролётами 2–3"), "e1_bay23_cart", wb, solver)

        # --- BAY 3 GROUND (Machining, Lathe & Welding Floor) ---
        _must(place_substation_bay(solver, "east", x1, 3095, 3106, y_flr, group="Сварочный и силовой участок E1"), "e1_bay3_sub", wb, solver)
        _must(solver.place_wall_row(["sfz_lantugongjutai", "sfz_duidiepeijianxiang", "gong_zuo_tai_3"], "west", x0, 3095, 3106, y_flr, gap=1, role="Станочные стеллажи", group="Токарный участок E1"), "e1_bay3_west", wb, solver)
        _must(solver.place_island_row(["wu_zi_xiang_3", "sfz_gongjuxiang", "sfz_peijianxiang"], -4233, 3101, y_flr, axis="x", front_dir="south", spacing=2, group="Токарный остров E1"), "e1_bay3_island", wb, solver)
        # Flanking stock/swarf carts tightly beside Lathe & Press (keeps 3-4m walkable West & East aisles!)
        _must(solver.try_place_exact("sfz_gangguandui", (-4240, y_flr, 3093), desired_front="west", role="Прутки у токарного", group="Токарный участок E1"), "e1_bay3_stock_nw", wb, solver)
        _must(solver.try_place_exact("sfz_lajitong", (-4240, y_flr, 3101), desired_front="west", role="Бак стружки у станка", group="Токарный участок E1", require_front_clear=False), "e1_bay3_swarf_w", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4240, y_flr, 3106), desired_front="west", role="Бочка СОЖ у пресса", group="Токарный участок E1"), "e1_bay3_coolant_w", wb, solver)
        _must(solver.try_place_exact("sfz_peijianxiang", (-4227, y_flr, 3102), desired_front="east", role="Оснастка станка восток", group="Токарный участок E1"), "e1_bay3_jig_e", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4227, y_flr, 3098), desired_front="east", role="Бочка масла у токарного", group="Токарный участок E1"), "e1_bay3_oil_ne", wb, solver)
        _must(solver.try_place_exact("wu_zi_xiang_3", (-4235, y_flr, 3108), desired_front="west", role="Мойка деталей между прессом и стендом", group="Токарный участок E1"), "e1_bay34_wash", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4231, y_flr, 3108), desired_front="east", role="Инструментальная тележка пресса", group="Токарный участок E1"), "e1_bay34_press_cart", wb, solver)

        # --- BAY 4 GROUND (Engine Overhaul Bay) ---
        _must(solver.place_wall_row(["sfz_fadianji", "sfz_gangguandui"], "east", x1, 3108, 3113, y_flr, gap=1, role="Компрессор и трубы", group="Моторный участок E1"), "e1_bay4_east", wb, solver)
        _must(solver.place_wall_row(["sfz_tiejiazichang", "sfz_huowujia", "sfz_cangkuxiangzi"], "west", x0, 3108, 3118, y_flr, gap=1, role="Стеллажи агрегатов", group="Моторный участок E1"), "e1_bay4_west", wb, solver)
        _must(solver.place_island_row(["gong_zuo_tai_2", "sfz_youtong", "sfz_daxinggongjuxiang"], -4233, 3117, y_flr, axis="x", front_dir="south", spacing=2, group="Сборочный остров E1"), "e1_bay4_island", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4240, y_flr, 3112), desired_front="west", role="Тележка моториста запад", group="Моторный участок E1"), "e1_bay4_cart_w", wb, solver)
        _must(solver.try_place_exact("sfz_luntai", (-4240, y_flr, 3117), desired_front="west", role="Опорные колёса", group="Моторный участок E1", require_front_clear=False), "e1_bay4_tire_w", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4227, y_flr, 3109), desired_front="east", role="Сливная бочка масла", group="Моторный участок E1"), "e1_bay4_oil_e", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4227, y_flr, 3119), desired_front="north", role="Ящик ключей восток", group="Моторный участок E1"), "e1_bay4_tool_se", wb, solver)

        # --- BAY 5 GROUND (6m Clear South Vehicle Drive-In + Welding/Fabrication & Tire/Axle Work Islands!) ---
        _must(solver.place_wall_row(["sfz_huojiaman", "sfz_cangkuxiangzi", "sfz_diancangbandui"], "east", x1, 3123, 3132, y_flr, gap=1, role="Рампа погрузки", group="Зона погрузки E1"), "e1_bay5_east", wb, solver)
        # North Bay 5 divider: spare tire & pipe/tool cart along Z=3120 clear of 6m truck lane (Z=3122..3127)!
        _must(solver.try_place_exact("sfz_luntai", (-4232, y_flr, 3120), desired_front="south", role="Стойка шин пролёта 5", group="Зона погрузки E1", require_front_clear=False), "e1_bay5_ntire", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4230, y_flr, 3120), desired_front="south", role="Ящик инструмента пролёта 5", group="Зона погрузки E1"), "e1_bay5_ntool", wb, solver)
        # South-West Welding & Fabrication Workbench Island (Z=3130..3132 — operator faces south away from truck lane!)
        _must(solver.try_place_exact("gong_zuo_tai_3", (-4236, y_flr, 3130), desired_front="south", role="Сварочный верстак", group="Сварочный остров пролёта 5"), "e1_bay5_weld_bench", wb, solver)
        _must(solver.try_place_exact("sfz_youtong", (-4240, y_flr, 3132), desired_front="south", role="Баллон/бочка сварки", group="Сварочный остров пролёта 5"), "e1_bay5_weld_drum", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4239, y_flr, 3132), desired_front="south", role="Тележка инструмента", group="Сварочный остров пролёта 5"), "e1_bay5_weld_tool", wb, solver)
        _must(solver.try_place_exact("di_niu_1", (-4231, y_flr, 3130), desired_front="north", role="Рохля разгрузки", group="Зона погрузки E1", require_front_clear=False), "e1_bay5_jack", wb, solver)
        # South-East Tire, Axle & Cable-Drum Staging Island (Z=3130..3132)
        _must(solver.try_place_exact("sfz_luntai", (-4223, y_flr, 3130), desired_front="west", role="Стопка шин пролёта 5", group="Стеллаж осей и шин E1", require_front_clear=False), "e1_bay5_stire1", wb, solver)
        _must(solver.try_place_exact("sfz_luntai_2", (-4224, y_flr, 3132), desired_front="west", role="Покрышка у оси", group="Стеллаж осей и шин E1", require_front_clear=False), "e1_bay5_stire2", wb, solver)
        _must(solver.try_place_exact("you_tong_1", (-4227, y_flr, 3132), desired_front="south", role="Барабаны кабеля/ГСМ", group="Стеллаж осей и шин E1"), "e1_bay5_drums", wb, solver)

        # --- BAY 6 GROUND (South Heavy Warehouse Twin Pallet Islands + 4m South Service Exit Corridor!) ---
        _must(place_warehouse_wall(solver, "south", z1, -4244, -4236, y_flr, group="Южный склад E1 (запад)"), "e1_bay6_sw", wb, solver)
        _must(place_warehouse_wall(solver, "south", z1, -4229, -4219, y_flr, group="Южный склад E1 (восток)"), "e1_bay6_se", wb, solver)
        _must(solver.place_wall_row(["sfz_tiejiazichang", "sfz_huowujia", "sfz_csmuxiang"], "west", x0, 3134, 3143, y_flr, gap=1, role="Стеллажи юг-запад", group="Южный склад E1"), "e1_bay6_w", wb, solver)
        _must(solver.place_wall_row(["sfz_huojiaman", "sfz_duidiepeijianxiang", "sfz_cangkuxiangzi"], "east", x1, 3134, 3143, y_flr, gap=1, role="Стеллажи юг-восток", group="Южный склад E1"), "e1_bay6_e", wb, solver)
        # West & East Warehouse Pallet Islands flanking central 5m corridor X=-4235..-4231 straight to South Exit!
        _must(solver.place_island_row(["sfz_huowujia", "sfz_cangkuxiangzi", "sfz_diancangbandui"], -4238, 3137, y_flr, axis="x", front_dir="north", spacing=2, group="Западный остров южного склада E1"), "e1_bay6_island_w", wb, solver)
        _must(solver.place_island_row(["sfz_huowujia", "sfz_cangkuxiangzi", "sfz_diancangbandui"], -4227, 3137, y_flr, axis="x", front_dir="north", spacing=2, group="Восточный остров южного склада E1"), "e1_bay6_island_e", wb, solver)
        _must(solver.try_place_exact("sfz_duidiepeijianxiang", (-4236, y_flr, 3141), desired_front="east", role="Отгрузочные ящики юг-запад", group="Южный склад E1"), "e1_bay6_tally_w", wb, solver)
        _must(solver.try_place_exact("sfz_peijianxiang", (-4230, y_flr, 3141), desired_front="west", role="Отгрузочные ящики юг-восток", group="Южный склад E1"), "e1_bay6_tally_e", wb, solver)
        _must(solver.try_place_exact("sfz_gongjuxiang", (-4230, y_flr, 3135), desired_front="west", role="Инструмент отгрузки", group="Южный склад E1"), "e1_bay6_tally_n", wb, solver)

        # --- 2F FOREMAN & DISPATCH OFFICE (X=-4245..-4232, Z=3069..3080, Y=92) ---
        _must(place_operator_desk(solver, "west", x0, 3075, y_mez, group="Кабинет начальника цеха"), "foreman_desk", wb, solver)
        _must(place_archive_wall(solver, "north", z0, -4244, -4234, y_mez, count=4, with_safe=True, group="Архив цеха E1"), "foreman_archive", wb, solver)
        _must(solver.place_against_wall("sfz_lantugongjutai", "south", oz1, [-4239, -4238, -4237], y_mez, role="Чертёжный стол", group="Кабинет начальника цеха"), "foreman_blueprint", wb, solver)
        # Central briefing/dispatch table + chair seated RIGHT in front of the desk at Z=3074!
        conf_tbl = _must(solver.try_place_exact("sfz_zmzhuozi", (-4238, y_mez, 3075), desired_front="north", role="Стол планёрок цеха", group="Кабинет начальника цеха"), "foreman_conf_tbl", wb, solver)
        _must(solver.try_place_exact("sfz_dengzi", (-4238, y_mez, 3074), desired_front="south", role="Стул планёрки у стола", group="Кабинет начальника цеха", require_front_clear=False), "foreman_conf_ch1", wb, solver)
        solver.place_tabletop("bi_ji_ben", conf_tbl, dx=0, dz=0, desired_front="north", role="Сменный журнал", group="Кабинет начальника цеха")
        _must(solver.try_place_exact("sfz_lajitong", (-4234, y_mez, 3079), desired_front="north", role="Урна кабинета", group="Кабинет начальника цеха", require_front_clear=False), "foreman_bin", wb, solver)
        solver.place_floor_clutter_cluster(["sfz_wenjian_33", "sfz_wenjian_36", "sfz_laji_4", "sfz_shuipinglaji"], (-4236, y_mez, 3074), radius=2, seed=581, group="Кабинет начальника цеха")

        # --- 2F EAST MEZZANINE: CRANE-OPERATOR & ELECTRICAL CONTROL STATION (Eliminates 2F EMPTY_CENTER_HALL!) ---
        _must(solver.place_wall_row(["dian_xiang_6", "sfz_huojiaman", "sfz_yiliaoxiangzi", "sfz_csdanyaoxiang"], "north", z0, -4231, -4220, y_mez, gap=1, role="Инструментальная галереи", group="Пост крановщика и щитовая 2F"), "mez_north_row", wb, solver)
        # Crane-operator drafting/log desk + seated chair facing desk (ZERO CHAIR_FACING_WALL!) + central spare-parts island!
        crane_desk = _must(solver.try_place_exact("sfz_zmzhuozi", (-4227, y_mez, 3075), desired_front="south", role="Стол журнала крана", group="Пост крановщика и щитовая 2F"), "mez_crane_desk", wb, solver)
        _must(solver.try_place_exact("sfz_dengzi", (-4227, y_mez, 3076), desired_front="north", role="Кресло оператора крана", group="Пост крановщика и щитовая 2F", require_front_clear=False), "mez_crane_seat", wb, solver)
        solver.place_tabletop("bi_ji_ben", crane_desk, dx=0, dz=0, desired_front="south", role="Журнал смен крана", group="Пост крановщика и щитовая 2F")
        solver.place_tabletop("sfz_taidengai", crane_desk, dx=-1, dz=0, desired_front="south", role="Настольная лампа поста", group="Пост крановщика и щитовая 2F")
        _must(solver.try_place_exact("sfz_huowujia", (-4223, y_mez, 3074), desired_front="west", role="Стеллаж запчастей 2F", group="Пост крановщика и щитовая 2F"), "mez_center_rack", wb, solver)
        _must(solver.try_place_exact("sfz_daxinggongjuxiang", (-4223, y_mez, 3077), desired_front="west", role="Ящик электроинструмента 2F", group="Пост крановщика и щитовая 2F"), "mez_center_box", wb, solver)

        # --- 2F EAST CATWALK GALLERY (Y=92, with exact dian_xiang_6 @ (-4218, 92, 3090) wired directly up to Y=95 lamps!) ---
        _must(solver.try_place_exact("dian_xiang_6", (-4218, y_mez, 3090), desired_front="west", role="Электрощит восточной галереи", group="Восточная галерея E1"), "mez_east_panel_3090", wb, solver)
        _must(solver.place_wall_row(["sfz_wenjiangui", "sfz_tiejiazi"], "east", x1, 3082, 3087, y_mez, gap=1, role="Шкафы северной галереи", group="Восточная галерея E1"), "mez_east_row_n", wb, solver)
        _must(solver.place_wall_row(["sfz_tiejiazi", "sfz_gongjuxiang", "sfz_peijianxiang", "sfz_wenjiangui"], "east", x1, 3094, 3112, y_mez, gap=2, role="Оборудование восточной галереи", group="Восточная галерея E1"), "mez_east_row_s", wb, solver)

        # --- BELIEVABLE LINKED INDUSTRIAL FLOOR CLUTTER ACROSS ALL BAYS & MEZZANINE ---
        place_debris_for_theme(
            solver, "industrial",
            [
                (-4239, y_flr, 3076), (-4223, y_flr, 3088), (-4236, y_flr, 3097),
                (-4222, y_flr, 3102), (-4235, y_flr, 3115), (-4222, y_flr, 3128),
                (-4239, y_flr, 3138), (-4225, y_flr, 3142), (-4226, y_mez, 3077),
                (-4221, y_mez, 3098),
            ],
            radius=2,
        )

    # Continuous logical raidpack:bunker_cable trunks (placed AFTER panels — ZERO 1-2 block stubs!):
    # 1) North Mezzanine ceiling trunk: from Switchgear Bay (-4229, 88..90, 3069) -> Y=90 ceiling across all 3 North lamps (-4227, -4235, -4242)!
    wb.cable_line((-4229, 88, 3069), (-4229, 90, 3069), mount="wall_north")
    wb.cable_line((-4229, 90, 3070), (-4229, 90, 3074), mount="ceiling")
    wb.cable_line((-4228, 90, 3074), (-4241, 90, 3074), mount="ceiling")
    # 2) East Gallery ceiling trunk: straight South at (-4220, 90, 3082..3111) connecting all 4 under-gallery lamps (3086, 3096, 3106, 3112) -> East wall to Bays 5-6!
    wb.cable_line((-4220, 90, 3082), (-4220, 90, 3111), mount="ceiling")
    wb.cable_line((-4218, 91, 3121), (-4218, 91, 3145), mount="wall_east")
    # 3) West Wall high conduit: from North Mezzanine (-4245, 91, 3082) -> straight South to Z=3141 connecting all 5 West wall lighting fixtures (3094, 3107, 3120, 3133, 3142)!
    wb.cable_line((-4245, 91, 3082), (-4245, 91, 3141), mount="wall_west")
    # 4) Foreman Office ceiling cable: from partition wall (-4233) -> ceiling across both Foreman office lamps (-4235, -4241)!
    wb.cable_line((-4233, 93, 3070), (-4233, 95, 3070), mount="wall_east")
    wb.cable_line((-4233, 95, 3071), (-4233, 95, 3074), mount="ceiling")
    wb.cable_line((-4234, 95, 3074), (-4240, 95, 3074), mount="ceiling")
    # 5) 2F East Mezzanine Crane Control Station overhead conduit (under Y=96 beam at Z=3074) connecting both lamps (-4228, -4222) cleanly from Foreman wall to East Wall!
    wb.cable_line((-4231, 95, 3074), (-4229, 95, 3074), mount="ceiling")
    wb.cable_line((-4227, 95, 3074), (-4223, 95, 3074), mount="ceiling")
    wb.cable_line((-4221, 95, 3074), (-4218, 95, 3074), mount="ceiling")
    # 6) 2F East Gallery DIRECT panel-to-lamp conduit: vertical riser up solid pier Z=3090 from dian_xiang_6 @ (-4218, 92, 3090)
    #    straight into Y=95 ceiling trunk under solid Y=96 box-beam crane girder connecting BOTH deng_1 lamps (3094 & 3107) with ZERO dead ends!
    wb.cable_line((-4218, 94, 3090), (-4218, 95, 3090), mount="wall_east")
    wb.cable_line((-4218, 95, 3090), (-4218, 95, 3093), mount="ceiling")
    wb.cable_line((-4218, 95, 3095), (-4218, 95, 3106), mount="ceiling")
    # 7) Twin Center-Axis Main-Hall Overhead Ceiling Conduits (under Y=98 steel spines at X=-4236 & X=-4228, Z=3092..3145)
    #    connecting ALL 10 center-axis deng_1 ceiling lamps (3096, 3108, 3120, 3132, 3142) continuously into South Wall Z=3146!
    for sx in (-4236, -4228):
        wb.cable_line((sx, 97, 3092), (sx, 97, 3095), mount="ceiling")
        wb.cable_line((sx, 97, 3097), (sx, 97, 3107), mount="ceiling")
        wb.cable_line((sx, 97, 3109), (sx, 97, 3119), mount="ceiling")
        wb.cable_line((sx, 97, 3121), (sx, 97, 3131), mount="ceiling")
        wb.cable_line((sx, 97, 3133), (sx, 97, 3141), mount="ceiling")
        wb.cable_line((sx, 97, 3143), (sx, 97, 3145), mount="ceiling")


def build_plan(view: WorldView) -> DisjointWorkbench:
    wb = DisjointWorkbench(view)
    build_perimeter_walls(wb)
    build_helipad_and_kiosk(wb)
    build_north_kpp_and_road(wb)
    build_fuel_tank_farm(wb)
    build_north_yard_and_east_alley(wb)
    build_giant_hangar_e1(wb)
    return wb


def export_preview_world(wb: DisjointWorkbench, preview_dir: Path, source_world: Path = WORLD_DEFAULT):
    """Export a self-contained Minecraft preview world copy (touched + surrounding .mca files)
    so map_verify.py and gpu_inspector.py (and blind critics!) can inspect it freely without
    touching saves/projecty-world!
    """
    region_out = preview_dir / "region"
    region_out.mkdir(parents=True, exist_ok=True)
    # Copy surrounding region files for wide +40m context (r.-9.5.mca & r.-9.6.mca cover X=-4608..-4097, Z=2560..3583!)
    src_reg = source_world / "region"
    for rname in ("r.-9.5.mca", "r.-9.6.mca"):
        src = src_reg / rname
        if src.exists():
            shutil.copy2(src, region_out / rname)
    for fname in ("level.dat", "project_y_zones.json"):
        src = source_world / fname
        if src.exists():
            shutil.copy2(src, preview_dir / fname)

    paths, changes = stage_plan(wb, region_out, compact_palette=True)
    print(f"Exported preview world to {preview_dir} ({len(paths)} regions, {len(changes)} chunks, {len(wb.edits)} blocks)")
    return preview_dir


def run_verification(wb: DisjointWorkbench, preview_dir: Path | None = None) -> tuple[dict, dict]:
    """Run strict map_verify CI-gate using REAL OUTSIDE ENTRANCES."""
    from map_verify import print_verify_summary, verify_region
    from scene_assets import PlanOverlay

    if preview_dir is not None:
        view = WorldView(preview_dir)
        overlay = PlanOverlay(view=view)
        # Hard .mca readback assertion: EVERY deng_1 lamp (especially all 3 fueling canopy lamps!) & canopy circuit survived export!
        canopy_lamps = [(-4236, 90, 3042), (-4231, 90, 3042), (-4226, 90, 3042)]
        canopy_cables = (
            [(-4225, 90, z) for z in range(3039, 3043)]
            + [(x, 90, 3042) for x in (-4235, -4234, -4233, -4232, -4230, -4229, -4228, -4227)]
        )
        for lp in canopy_lamps:
            actual = get(view.block(lp), "Name", "")
            assert actual == "zcraft_decorations:deng_1", f"Fueling canopy lamp missing at {lp}: got {actual!r}"
        for cp in canopy_cables:
            actual = get(view.block(cp), "Name", "")
            assert actual == "raidpack:bunker_cable", f"Fueling canopy cable missing at {cp}: got {actual!r}"
        all_lamps = [tuple(p["pos"]) for p in wb.prop_log if p.get("id") == "deng_1" and "pos" in p]
        missing_lamps = [(lp, get(view.block(lp), "Name", "")) for lp in all_lamps if get(view.block(lp), "Name", "") != "zcraft_decorations:deng_1"]
        assert not missing_lamps, f"Overwritten deng_1 lamps in exported .mca: {missing_lamps}"
        print(f"MCA READBACK ASSERTION: PASS ({len(all_lamps)}/{len(all_lamps)} deng_1 lamps verified; 3/3 fueling canopy lamps + {len(canopy_cables)}/{len(canopy_cables)} canopy cable blocks continuous!)")
    else:
        overlay = wb.to_overlay()

    # REAL OUTSIDE ENTRANCES for North Zone: north road outside KPP (-4300, 86, 2998), west exterior road (-4330, 86, 3003), apron south seam (-4300, 86, 3046)
    spec_north = {
        "entrances": [(-4300, FLOOR_Y, 2998), (-4300, FLOOR_Y, 3046), (-4248, FLOOR_Y, 3046)],
        "targets": [
            (-4288, FLOOR_Y, 3011),  # Inside North KPP 1F Guardhouse
            (-4288, 91, 3011),       # Inside North KPP 2F Pillbox (via grounded interior stairs!)
            (-4328, FLOOR_Y, 3031),  # Center of Helipad
            (-4310, FLOOR_Y, 3025),  # Inside Helipad Dispatch Kiosk
            (-4233, 89, 3025),       # On top of Fuel Tank Catwalk
            (-4220, FLOOR_Y, 3025),  # Inside Fuel Pump Shed
            (-4240, FLOOR_Y, 3043),  # At Truck Fueling Apron
        ],
    }
    rep_n = verify_region(overlay, VERIFY_BBOX_NORTH, spec=spec_north, outdoor=True, check_hd=True)
    print("\n=== VERIFY NORTH ZONE (REAL OUTSIDE ENTRANCES) ===")
    print_verify_summary(rep_n, limit=25)

    # REAL OUTSIDE ENTRANCES for East Zone: East Alley outside E1 Gates (-4251, 86, 3087 & -4251, 86, 3125), North-East Apron (-4234, 86, 3060), Outside South Perimeter Gate (-4233, 86, 3157)
    spec_east = {
        "entrances": [(-4251, FLOOR_Y, 3087), (-4251, FLOOR_Y, 3125), (-4234, FLOOR_Y, 3060), (-4233, FLOOR_Y, 3157)],
        "targets": [
            (-4242, FLOOR_Y, 3087),  # Inside E1 Bay 2 directly behind West Gate #1
            (-4233, 84, 3087),       # Down inside E-W Inspection Pit under ZIL-131!
            (-4239, FLOOR_Y, 3102),  # E1 Bay 3 Machining Floor
            (-4236, FLOOR_Y, 3125),  # Inside E1 Bay 5 directly behind West Gate #2
            (-4233, FLOOR_Y, 3142),  # E1 Bay 6 South Warehouse
            (-4238, 92, 3073),       # E1 2F Foreman & Dispatch Office
            (-4227, 92, 3078),       # E1 2F East Mezzanine Crane Control Station
            (-4221, 92, 3100),       # E1 2F East Catwalk Gallery
            (-4233, FLOOR_Y, 3150),  # South Service Walkway outside E1 South Door
        ],
    }
    rep_e = verify_region(overlay, VERIFY_BBOX_EAST, spec=spec_east, outdoor=True, check_hd=True)
    print("\n=== VERIFY EAST ZONE OUTDOOR (REAL OUTSIDE ENTRANCES) ===")
    print_verify_summary(rep_e, limit=25)

    # STRICT INDOOR COMPOSITION & ANTI-DANCEFLOOR CHECK FOR GIANT HANGAR E1 (outdoor=False -> catches EMPTY_CENTER_HALL!)
    spec_e1_indoor = {
        "entrances": [(-4245, FLOOR_Y, 3087), (-4245, FLOOR_Y, 3125), (-4234, FLOOR_Y, 3069), (-4233, FLOOR_Y, 3145)],
        "targets": [
            (-4233, 84, 3087),       # Inside E-W Inspection Pit
            (-4239, FLOOR_Y, 3102),  # Bay 3 Machining
            (-4236, FLOOR_Y, 3125),  # Bay 5 Drive-In
            (-4233, FLOOR_Y, 3142),  # Bay 6 Warehouse
            (-4238, 92, 3073),       # 2F Foreman Office
            (-4227, 92, 3078),       # 2F East Mezzanine Crane Control Station
            (-4221, 92, 3100),       # 2F East Catwalk Gallery
        ],
    }
    rep_e1 = verify_region(overlay, VERIFY_BBOX_E1_INDOOR, spec=spec_e1_indoor, outdoor=False, check_hd=True, check_composition=True)
    print("\n=== VERIFY HANGAR E1 INDOOR (STRICT COMPOSITION — ZERO EMPTY_CENTER_HALL!) ===")
    print_verify_summary(rep_e1, limit=25)

    return rep_n, rep_e, rep_e1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Commit verified changes to saves/projecty-world")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Export staged preview world copy (dry-run)")
    parser.add_argument("--verify", action="store_true", help="Run map_verify.py on preview world with real outside entrances")
    args = parser.parse_args()

    if args.preview_dir and not args.apply:
        view = WorldView(WORLD_DEFAULT)
        wb = build_plan(view)
        prop_counts = Counter(p["id"] for p in wb.prop_log)
        print(f"Planned edits: {len(wb.edits)}, BEs: {len(wb.bes)}, features: {dict(wb.features)}")
        print(f"Total ZCraft props placed: {len(wb.prop_log)} ({len(wb.critical_props_verified)} critical verified)")
        print("Top props:", prop_counts.most_common(20))
        export_preview_world(wb, args.preview_dir)
        wb.close()
        if args.verify:
            rep_n, rep_e, rep_e1 = run_verification(wb, preview_dir=args.preview_dir)
            if rep_n["status"] != "PASS" or rep_e["status"] != "PASS" or rep_e1["status"] != "PASS":
                sys.exit(1)
            if rep_e1["metrics"].get("empty_centers"):
                print("FAIL: E1 INDOOR STILL HAS EMPTY_CENTER_HALL:", rep_e1["metrics"]["empty_centers"])
                sys.exit(1)
        return

    res = commit_workbench(
        build_plan,
        apply=args.apply,
        backup_prefix="projecty-cordon-north-east-",
        description="Cordon North Industrial Yard — East Sector (North KPP, Helipad, Fuel Farm, Giant Hangar E1)",
        verify_bbox=VERIFY_BBOX_EAST,
        verify_outdoor=True,
        enforce_verify=True,
    )
    print("RESULT:", json.dumps(res, ensure_ascii=False))


if __name__ == "__main__":
    main()
