"""Full architectural rebuild of Южная автобаза (South Motor Yard / Советское АТП)
on Svalka in saves/projecty-world.

Concept -> Concept Art -> Non-Cubic FramedBlocks + raidpack:bunker_cable Rebuild:
  1. Monumental Main Truck Repair Hangar (X[-3918..-3895], Z[2482..2529]):
     - Weathered red-brick & precast concrete pilaster masonry with 45-deg battered
       concrete plinth skirts and recessed multi-pane industrial gable windows.
     - True continuous pitched FramedBlocks corrugated sheet-metal gable roof (exact
       0/16 seam pitch) crowned by a glazed clerestory skylight monitor lantern and
       localized weathered roof breaches.
     - 3 wide chamfered drive-in garage bays with asymmetric partially rolled steel
       shutters, yellow-black hazard jambs (emerald_ore), monolithic haunched concrete
       roof girders (0/16 step), and overhead yellow/rust industrial bridge crane.
     - 2 recessed concrete vehicle inspection pits (Y=69 floor, oil-drain grates,
       walkable stairs + steel ladders), plus 1F enclosed spare parts/switchgear room
       and walkable 2F catwalk dispatch office overlooking the bays.
     - Continuous ceiling- and wall-mounted raidpack:bunker_cable trays (ZERO chains).
  2. Two Detailed Non-Cubic FramedBlocks Soviet Trucks (ZERO banned blocks):
     - Blue-grey ZIL-131 utility truck parked halfway out of Bay 2 straddling
       Inspection Pit B with popped hood directly under the bridge hoist (walkable
       underneath inside Pit B!).
     - Stripped rusting flatbed chassis in the northern courtyard surrounded by tires.
  3. Courtyard Heavy Parts & Fuel Canopy Shed (X[-3864..-3847], Z[2506..2535]):
     - Engineered sloped mono-pitch FramedBlocks corrugated roof on 6 grounded battered
       concrete columns + haunched steel-and-concrete truss beams (ZERO floating slabs,
       2 full blocks clear of the East perimeter fence!).
     - Horizontal cylindrical Soviet steel fuel cistern on battered concrete saddle
       cradles with pressure-gauge manifold, oil drums, generator, workbench & tire bay.
  4. Fortified Main Entry Gatehouse / КПП автобазы (X[-3896..-3879], Z[2537..2547]):
     - Aligned to the existing South Road (X=-3895..-3887), brick guard booth with
       cantilevered sloped FramedBlocks rain canopy, battered gate piers, raised
       counterweight boom barrier (шлагбаум), concrete roadblocks & sandbag cover.
  5. Volumetric 3D Soviet PO-2 Perimeter Fence (sovitwallbot + sovitwalltop +
     sfz_tiesiwang barbed wire + beveled stone_bricks piers) with 2 tactical breaches
     (North-East & East), strictly inside X[-3924..-3842], Z[2474..2550].

Dry-run by default. Pass --apply ONLY with Minecraft closed to write transactionally
with ensure_minecraft_closed(), exclusive session.lock, SHA-256 backup, exact block
journal, refreshed MCA chunk timestamps, isLightOn=0 lighting halo, read-back check,
and protected template SHA-256 verification.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
import copy
from datetime import datetime, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for _p in (MAP_ADAPT, MAP_STUDIO):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rebuild_nii_framed import make_collapsible_be, make_collapsible_state  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"
POST = "framedblocks:framed_post"

# STRICT EDIT BOUNDARY — NEVER cross X >= -3841 (East Vehicle Yard starts at -3836),
# NEVER touch Site 6 trenches (-3950, 2552) or Electrical Yard (Z >= 2614).
EDIT_BOUNDS = (-3924, -3842, 67, 90, 2474, 2550)

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:snow",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand", "minecraft:packed_mud",
}
TREE_BLOCKS = {
    "minecraft:oak_log", "minecraft:oak_leaves", "minecraft:oak_wood",
    "minecraft:spruce_log", "minecraft:spruce_leaves", "minecraft:spruce_wood",
    "minecraft:birch_log", "minecraft:birch_leaves", "minecraft:birch_wood",
}
BANNED_BLOCKS = {
    "minecraft:chain",
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:melon",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:jack_o_lantern",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:light",
    "minecraft:end_rod",
    "zcraft_decorations:sfz_cslupai_2",
    "zcraft_decorations:sfz_cslupai_3",
}
NON_SOLID_SUPPORT = AIR | PLANTS | {
    FRAME, POST, "zcraft_decorations:collision_proxy", "raidpack:bunker_cable",
    "minecraft:iron_bars", "minecraft:glass_pane", "minecraft:ladder",
    "minecraft:stone_button", "minecraft:polished_blackstone_button",
    "minecraft:iron_trapdoor", "minecraft:water", "minecraft:lava",
}


def in_bounds(pos: tuple[int, int, int]) -> bool:
    x, y, z = pos
    x0, x1, y0, y1, z0, z1 = EDIT_BOUNDS
    return x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


def make_framed_post_be(x: int, y: int, z: int, material: str) -> dict:
    full = material if ":" in material else "minecraft:" + material
    assert full not in BANNED_BLOCKS, f"Banned post camo: {full}"
    return {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": (10, {"type": (8, "framedblocks:block"), "state": (10, {"Name": (8, full)})}),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def up_depths_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_west, d_west, d_east, d_east)


def up_depths_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='up' corner order: (NW, SW, SE, NE)."""
    return (d_north, d_south, d_south, d_north)


def down_depths_ew(d_west: int, d_east: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_west, d_west, d_east, d_east)


def down_depths_ns(d_north: int, d_south: int) -> tuple[int, int, int, int]:
    """FramedBlocks face='down' corner order: (SW, NW, NE, SE)."""
    return (d_south, d_north, d_north, d_south)


class MotorYardPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.jar = zipfile.ZipFile(INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar")
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        assert in_bounds(pos), f"OUTSIDE STRICT BOUNDARY {EDIT_BOUNDS}: {pos}"
        n = get(blk, "Name")
        assert n not in BANNED_BLOCKS, f"Banned block {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign banned: {n}"
        if be is not None and n in (FRAME, POST):
            camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
            assert camo_n not in BANNED_BLOCKS, f"Banned camo {camo_n} at {pos}"
        self.edits[pos] = copy.deepcopy(blk)
        self.bes.pop(pos, None)
        if be is not None:
            self.bes[pos] = copy.deepcopy(be)

    def b(self, x: int, y: int, z: int, name: str, **props):
        self.put((x, y, z), state(name, **props))

    def fill(self, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, name: str, **props):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    self.b(x, y, z, name, **props)

    def collapsible(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
    ):
        x, y, z = pos
        self.put(
            pos,
            make_collapsible_state(face),
            make_collapsible_be(x, y, z, material, face, depths, props),
        )
        self.stats["framed_collapsible"] += 1

    def post(self, pos: tuple[int, int, int], material: str, axis: str = "y"):
        x, y, z = pos
        self.put(
            pos,
            state(POST, axis=axis, solid="true", waterlogged="false"),
            make_framed_post_be(x, y, z, material),
        )
        self.stats["framed_post"] += 1

    def cable(self, x: int, y: int, z: int, axis: str, mount: str):
        self.b(x, y, z, "raidpack:bunker_cable", axis=axis, mount=mount)
        self.stats["bunker_cable"] += 1

    def glass_pane(self, x: int, y: int, z: int, axis: str):
        is_x = axis == "x"
        self.b(
            x, y, z, "glass_pane",
            north=str(not is_x).lower(),
            south=str(not is_x).lower(),
            east=str(is_x).lower(),
            west=str(is_x).lower(),
            waterlogged="false",
        )

    def iron_bar(self, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
        self.b(
            x, y, z, "iron_bars",
            north=str(n).lower(),
            south=str(s).lower(),
            east=str(e).lower(),
            west=str(w).lower(),
            waterlogged="false",
        )

    def is_full_solid_support(self, pos: tuple[int, int, int]) -> bool:
        n = self.cur_name(pos)
        if n in NON_SOLID_SUPPORT or n.endswith(("_slab", "_stairs", "_carpet", "_fence", "_wall", "_leaves")):
            return False
        if n.startswith("zcraft_decorations:"):
            return False
        return True

    def place_prop(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        area: str = "",
        role: str = "",
        ceiling: bool = False,
    ) -> bool:
        assert f"zcraft_decorations:{pid}" not in BANNED_BLOCKS, f"Banned prop: {pid}"
        bs_path = f"assets/zcraft_decorations/blockstates/{pid}.json"
        variants = json.loads(self.jar.read(bs_path))["variants"]
        assert f"facing={facing}" in variants, f"Invalid facing={facing} for {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Missing shape_cache_v1 entry: {sk}"
        cells = {unpacked_position(int(k)) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if not in_bounds(q):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "why": f"oob:{q}"})
                return False
            qn = self.cur_name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "why": f"occupied:{qn}@{q}"})
                return False

        if ceiling:
            above = (x, py + 1, z)
            if not self.is_full_solid_support(above):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "why": f"no_ceiling:{self.cur_name(above)}@{above}"})
                return False
        else:
            base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
            for bx, bz in base_cols:
                below = (bx, py - 1, bz)
                if not self.is_full_solid_support(below):
                    self.skipped_props.append({
                        "id": pid,
                        "pos": [x, py, z],
                        "why": f"unsupported:{self.cur_name(below)}@{below}",
                    })
                    return False

        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if q == anchor:
                self.put(q, state("zcraft_decorations:" + pid, facing=facing))
            else:
                self.put(
                    q,
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, q[0]),
                        "y": (3, q[1]),
                        "z": (3, q[2]),
                        "keepPacked": (1, 0),
                        "Origin": (4, packed_position(anchor)),
                        "BlockName": (8, pid),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        self.prop_log.append({
            "id": pid,
            "pos": list(anchor),
            "facing": facing,
            "area": area,
            "role": role,
            "ceiling": ceiling,
        })
        self.stats["zcraft_props"] += 1
        return True

    # ------------------------------------------------------------------
    # PHASE 1: SITE CLEARANCE, PAD GRADING & PERIMETER EDGE BLENDING
    # ------------------------------------------------------------------
    def clear_and_grade(self):
        # 1. Clear everything artificial inside the compound & gate apron, plus obsolete
        #    building debris anywhere inside EDIT_BOUNDS while keeping living trees outside
        #    the compound perimeter intact.
        for x in range(EDIT_BOUNDS[0], EDIT_BOUNDS[1] + 1):
            for z in range(EDIT_BOUNDS[4], EDIT_BOUNDS[5] + 1):
                in_compound = -3920 <= x <= -3845 and 2478 <= z <= 2541
                in_gate_apron = -3898 <= x <= -3878 and 2541 <= z <= 2548
                in_outer_road = -3895 <= x <= -3887 and 2542 <= z <= 2550
                for y in range(73, 90):
                    pos = (x, y, z)
                    n = self.orig_name(pos)
                    if n in AIR:
                        continue
                    is_tree = n in TREE_BLOCKS
                    is_soil_or_plant = n in SOIL | PLANTS
                    is_soil_frame = False
                    if n == FRAME:
                        be = self.view.entities.get(pos, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in SOIL:
                            is_soil_frame = True

                    if in_compound or in_gate_apron or in_outer_road:
                        self.b(x, y, z, "air")
                    else:
                        # Outside fence: preserve living trees and natural ground slopes;
                        # strip ONLY leftover old masonry/canopy/props inside EDIT_BOUNDS.
                        if not (is_tree or is_soil_or_plant or is_soil_frame):
                            self.b(x, y, z, "air")

        # Also clean up any orphaned collision_proxy inside EDIT_BOUNDS whose Origin was cleared
        for pos, be in list(self.view.entities.items()):
            if not in_bounds(pos):
                continue
            if get(be, "id") == "zcraft_decorations:collision_proxy" and pos not in self.edits:
                raw = get(be, "Origin") & ((1 << 64) - 1)
                ox = raw >> 38
                ox = ox - (1 << 26) if ox >= (1 << 25) else ox
                oz = (raw >> 12) & ((1 << 26) - 1)
                oz = oz - (1 << 26) if oz >= (1 << 25) else oz
                oy = raw & 4095
                oy = oy - 4096 if oy >= 2048 else oy
                if (ox, oy, oz) in self.edits:
                    self.b(*pos, "air")

        # 2. Solidify compound base pad at Y=72 (with footing down to Y=68 where terrain dips)
        for x in range(-3920, -3844):
            for z in range(2478, 2542):
                for y in range(68, 72):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "dirt" if y <= 70 else "stone")
                # Default courtyard concrete surface at Y=72
                self.b(x, 72, z, "stone")

        # 3. Grade South Gate apron & road tie-in (Z=2542..2550) smoothly to Y=72
        for x in range(-3898, -3877):
            for z in range(2542, 2549):
                for y in range(69, 72):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "dirt" if y <= 70 else "stone")
                if -3895 <= x <= -3887:
                    h = det_hash(x, z, 11)
                    mat = "cobblestone" if h < 0.22 else ("gravel" if h < 0.34 else "stone")
                    self.b(x, 72, z, mat)
                elif -3886 <= x <= -3879 and z <= 2544:
                    self.b(x, 72, z, "stone")
                else:
                    h = det_hash(x, z, 17)
                    self.b(x, 72, z, "coarse_dirt" if h < 0.55 else "grass_block")

        # 4. Blend East buffer (X=-3844..-3842, Z=2511..2538) cleanly back to grass/dirt where old shed sat
        for x in range(-3844, -3841):
            for z in range(2510, 2540):
                if self.cur_name((x, 72, z)) == "minecraft:stone":
                    h = det_hash(x, z, 23)
                    self.b(x, 72, z, "coarse_dirt" if x == -3844 or h < 0.4 else "grass_block")

        # 5. Smooth West & North exterior foundation seams right outside the fence
        #    (single-layer FramedBlocks grass_block transitions where SW hill meets West fence)
        for z in range(2478, 2542):
            x = -3921
            # Check height at X=-3922 to see if SW hill rises above Y=72
            hill_y = 72
            for y in range(78, 67, -1):
                if self.cur_name((-3922, y, z)) in SOIL:
                    hill_y = y
                    break
            if hill_y == 73 and self.cur_name((x, 73, z)) in AIR | PLANTS | SOIL:
                # Single-layer grass_block slope down from West (X=-3922, Y=73) to East (X=-3920, Y=72)
                self.b(x, 72, z, "dirt")
                self.collapsible((x, 73, z), "grass_block", "up", up_depths_ew(14, 2))
            elif hill_y >= 74:
                self.b(x, 72, z, "dirt")
                self.b(x, 73, z, "dirt")
                self.collapsible((x, 74, z), "grass_block", "up", up_depths_ew(14, 2))
            elif hill_y < 72:
                # Gently slope down westwards from Y=72 fence footing to NW dip
                for y in range(68, 72):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "dirt")
                self.collapsible((x, 72, z), "grass_block", "up", up_depths_ew(8, 16))

        for x in range(-3920, -3844):
            z = 2477
            north_y = 72
            for y in range(74, 66, -1):
                if self.cur_name((x, y, 2476)) in SOIL:
                    north_y = y
                    break
            if north_y < 72 and self.cur_name((x, 72, z)) in AIR | PLANTS | SOIL:
                for y in range(68, 72):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "dirt")
                self.collapsible((x, 72, z), "grass_block", "up", up_depths_ns(8, 16))

    # ------------------------------------------------------------------
    # PHASE 2: COURTYARD PAVING, OIL TRACKS & STORMWATER DRAIN GRATE
    # ------------------------------------------------------------------
    def build_courtyard_surface(self):
        for x in range(-3919, -3845):
            for z in range(2479, 2541):
                h = det_hash(x, z, 31)
                # Edge weeds / worn earth right inside fence
                near_fence = (x == -3919 or x == -3846 or z == 2479 or z == 2540)
                if near_fence and not (-3895 <= x <= -3887 and z >= 2539):
                    self.b(x, 72, z, "coarse_dirt" if h < 0.65 else "cobblestone")
                    continue

                # Main vehicle drive path from South Gate (X=-3895..-3887) curving to 3 Hangar Bays & Fuel Shed
                in_main_lane = (-3894 <= x <= -3884 and 2494 <= z <= 2540)
                in_bay_apron = (-3894 <= x <= -3888 and 2492 <= z <= 2525)
                in_fuel_turn = (-3884 <= x <= -3864 and 2510 <= z <= 2532)
                in_north_yard = (-3890 <= x <= -3850 and 2481 <= z <= 2504)

                # Tire tracks & oil stains
                is_tire_track = (
                    (x in (-3893, -3889) and 2508 <= z <= 2540)
                    or (z in (2507, 2509) and -3894 <= x <= -3886)
                    or (z in (2519, 2521) and -3894 <= x <= -3887)
                    or (z in (2513, 2515) and -3884 <= x <= -3863)
                )
                if is_tire_track:
                    self.b(x, 72, z, "clay" if h < 0.72 else "netherrack")
                elif in_bay_apron or in_main_lane:
                    self.b(x, 72, z, "smooth_stone" if h < 0.65 else ("cobblestone" if h < 0.85 else "stone"))
                elif in_fuel_turn:
                    self.b(x, 72, z, "stone" if h < 0.72 else ("cobblestone" if h < 0.88 else "clay"))
                elif in_north_yard:
                    self.b(x, 72, z, "cobblestone" if h < 0.28 else ("gravel" if h < 0.42 else "stone"))
                else:
                    self.b(x, 72, z, "stone" if h < 0.80 else "cobblestone")

        # Recessed stormwater drainage grate channel along the hangar courtyard apron!
        # orange_concrete = heavy rusted iron drainage grate in STALKER_X256.
        for z in range(2492, 2526):
            self.b(-3892, 72, z, "orange_concrete")
        # Secondary drainage grate in front of fuel cistern
        for z in range(2511, 2517):
            self.b(-3862, 72, z, "orange_concrete")

    # ------------------------------------------------------------------
    # PHASE 3: MONUMENTAL MAIN TRUCK REPAIR HANGAR (X[-3918..-3895], Z[2482..2529])
    # ------------------------------------------------------------------
    def build_main_hangar(self):
        x0, x1 = -3918, -3895
        z0, z1 = 2482, 2529

        # 3A. Interior concrete workshop floor at Y=72 with oil wear in service bays
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                h = det_hash(x, z, 41)
                if z <= 2490:
                    # Dry spare parts store floor
                    self.b(x, 72, z, "smooth_stone" if h < 0.85 else "stone")
                elif 2493 <= z <= 2524 and -3914 <= x <= -3897:
                    # Oil-stained work bay concrete
                    self.b(x, 72, z, "clay" if h < 0.30 else ("smooth_stone" if h < 0.85 else "netherrack"))
                else:
                    self.b(x, 72, z, "smooth_stone" if h < 0.78 else "stone")

        # 3B. Exterior masonry walls Y=73..80 + vertical precast concrete pilasters
        pilaster_zs = {2482, 2491, 2502, 2514, 2525, 2529}
        pilaster_xs = {-3918, -3912, -3906, -3901, -3895}
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_ew = x in (x0, x1)
                on_ns = z in (z0, z1)
                if not (on_ew or on_ns):
                    continue
                is_pilaster = (on_ew and z in pilaster_zs) or (on_ns and x in pilaster_xs)
                for y in range(73, 81):
                    if y == 73:
                        mat = "magenta_wool" if is_pilaster else "andesite"
                    elif y == 80:
                        mat = "stone_bricks"
                    elif is_pilaster:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    else:
                        h = det_hash(x + y * 3, z, 53)
                        if (z == z0 or z == z0 + 1) and y in (74, 75) and h < 0.35:
                            mat = "cracked_stone_bricks"
                        elif h < 0.09:
                            mat = "cracked_stone_bricks"
                        elif h < 0.16:
                            mat = "granite"
                        else:
                            mat = "bricks"
                    self.b(x, y, z, mat)

        # 3C. 45-degree battered concrete plinth skirts around exterior hangar perimeter
        #     (skips drive-in bays & south personnel door cleanly!)
        for z in range(z0, z1 + 1):
            # West exterior plinth at X=-3919 (1 block clear of West fence X=-3920)
            self.collapsible((-3919, 73, z), "stone_bricks", "up", up_depths_ew(2, 14))
        for x in range(x0, x1 + 1):
            # North exterior plinth at Z=2481
            self.collapsible((x, 73, z0 - 1), "stone_bricks", "up", up_depths_ns(2, 14))
            # South exterior plinth at Z=2530 (skip personnel door X=-3916..-3912 and power box X=-3917)
            if not (-3917 <= x <= -3912):
                self.collapsible((x, 73, z1 + 1), "stone_bricks", "up", up_depths_ns(14, 2))

        # 3D. THREE wide chamfered drive-in garage bays on East courtyard facade (X=-3895)
        bays = [
            (2493, 2499, False),  # Bay 3 (North): shutter slightly lower
            (2505, 2511, True),   # Bay 2 (Center — ZIL-131): shutter raised high!
            (2517, 2523, False),  # Bay 1 (South): shutter slightly lower
        ]
        for bz0, bz1, tall in bays:
            # Clear drive-in opening Y=73..78
            self.fill(x1, x1, 73, 78, bz0, bz1, "air")
            # Yellow-black hazard stripe jambs (emerald_ore in STALKER_X256)
            for jz in (bz0 - 1, bz1 + 1):
                for y in range(73, 77):
                    self.b(x1, y, jz, "emerald_ore")
            # Partially rolled corrugated steel garage shutter at top
            shutter_y = 78
            for z in range(bz0, bz1 + 1):
                self.b(x1, shutter_y, z, "cyan_concrete")
                if not tall:
                    self.collapsible((x1, 77, z), "cyan_concrete", "down", (10, 10, 10, 10))
                else:
                    # Raised shutter lip at Y=78 bottom? Put solid shutter at Y=79 and 6/16 lip at Y=78
                    self.b(x1, 79, z, "cyan_concrete")
                    self.collapsible((x1, 78, z), "black_concrete", "down", (6, 6, 6, 6))
            # Chamfered concrete corner haunches framing the bay entrance cleanly
            hy = 77 if tall else 76
            self.collapsible((x1, hy, bz0), "stone_bricks", "down", down_depths_ns(14, 2))
            self.collapsible((x1, hy, bz1), "stone_bricks", "down", down_depths_ns(2, 14))
            # Outer concrete lintel cornice above each bay at X=-3894, Y=79
            for z in range(bz0 - 1, bz1 + 2):
                self.collapsible((x1 + 1, 79, z), "stone_bricks", "down", down_depths_ew(10, 2))

        # 3E. South Personnel Workshop Door (X=-3915..-3913, Z=2529) + sloped rain canopy
        self.fill(-3915, -3913, 73, 75, z1, z1, "air")
        for jx in (-3916, -3912):
            for y in (73, 74, 75):
                self.b(jx, y, z1, "emerald_ore" if y <= 74 else "stone_bricks")
        for x in range(-3916, -3911):
            self.collapsible((x, 76, z1 + 1), "nether_bricks", "up", up_depths_ns(10, 2))
        self.collapsible((-3916, 75, z1 + 1), "stone_bricks", "down", down_depths_ns(12, 2))
        self.collapsible((-3912, 75, z1 + 1), "stone_bricks", "down", down_depths_ns(12, 2))

        # 3F. Recessed multi-pane industrial windows (South gable, West wall, North gable)
        # South gable (Z=2529): two big factory glazing bays matching concept art!
        for wx0, wx1 in ((-3910, -3907), (-3904, -3901), (-3899, -3897)):
            for x in range(wx0, wx1 + 1):
                self.b(x, 74, z1, "stone_bricks")
                for y in range(75, 79):
                    self.glass_pane(x, y, z1, "x")
                self.b(x, 79, z1, "stone_bricks")
        # West wall high clerestory ribbon windows (X=-3918)
        for wz0, wz1 in ((2484, 2489), (2494, 2500), (2506, 2512), (2518, 2524)):
            for z in range(wz0, wz1 + 1):
                self.b(x0, 75, z, "stone_bricks")
                for y in range(76, 79):
                    self.glass_pane(x0, y, z, "z")
        # North gable high windows (Z=2482)
        for wx0, wx1 in ((-3916, -3913), (-3910, -3907), (-3904, -3901), (-3899, -3897)):
            for x in range(wx0, wx1 + 1):
                self.b(x, 74, z0, "stone_bricks")
                for y in (75, 76):
                    self.glass_pane(x, y, z0, "x")
                self.b(x, 78, z0, "stone_bricks")
                for y in (79, 80):
                    self.glass_pane(x, y, z0, "x")

        # 3G. True continuous pitched FramedBlocks gable roof (exact 0/16 seam slope!)
        #     + Clerestory Glazed Skylight Monitor (X=-3910..-3903, Z=2487..2524)
        #     + Solid Gable End Triangular Walls (Z=2482 and Z=2529)
        def roof_breach(x: int, z: int) -> bool:
            # Keep pitched gable roof solid and watertight (no jagged holes or floating purlins)
            return False

        # Slope = 8/16 (0.5 blocks/block) rising smoothly from eaves X=-3919 & X=-3894 (Y=81)
        # up to ridge X=-3907 & X=-3906 (Y=87) at gable ends, or stopping at X=-3911 / X=-3902
        # along the Clerestory Monitor span (Z=2487..2524).
        for z in range(z0 - 1, z1 + 2):
            in_monitor_z = 2487 <= z <= 2524
            for side in (-1, 1):  # -1 = west half, +1 = east half
                max_dx = 8 if in_monitor_z else 12
                for dx in range(0, max_dx + 1):
                    x = (-3919 + dx) if side == -1 else (-3894 - dx)
                    if roof_breach(x, z):
                        # Leave dark steel purlin beam visible across breach at Z=2519!
                        if z == 2519 and dx % 2 == 1:
                            y_purlin = 81 + (dx // 2)
                            self.post((x, y_purlin, z), "black_concrete", axis="x")
                        continue
                    y_base = 81 + (dx // 2)
                    mat = "nether_bricks" if (dx + z) % 5 != 0 else "cyan_terracotta"
                    if dx % 2 == 0:
                        d_out = 2 if dx == 0 else 0
                        d_in = 8
                        depths_top = up_depths_ew(d_out, d_in) if side == -1 else up_depths_ew(d_in, d_out)
                        self.collapsible((x, y_base, z), mat, "up", depths_top)
                        if dx > 0:
                            # Seamless underside soffit at y_base - 1 (exact 0/16 continuity!)
                            depths_bot = down_depths_ew(16, 8) if side == -1 else down_depths_ew(8, 16)
                            self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                    else:
                        depths_top = up_depths_ew(8, 16) if side == -1 else up_depths_ew(16, 8)
                        self.collapsible((x, y_base, z), mat, "up", depths_top)
                        if dx > 1:
                            depths_bot = down_depths_ew(8, 0) if side == -1 else down_depths_ew(0, 8)
                            self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)

        # Fill North (Z=2482) & South (Z=2529) Gable End Triangles solidly right up to the pitched roof!
        for gz in (z0, z1):
            for side in (-1, 1):
                for dx in range(1, 13):
                    x = (-3919 + dx) if side == -1 else (-3894 - dx)
                    # Roof underside starts around y = 80.5 + 0.5*dx -> fill bricks up to y_top_solid
                    y_fill_max = 80 + ((dx + 1) // 2)
                    for y in range(81, y_fill_max + 1):
                        self.b(x, y, gz, "bricks" if y < y_fill_max else "stone_bricks")
            # Gable attic vent grille centered high under the ridge!
            self.b(-3907, 84, gz, "dropper", facing="south" if gz == z1 else "north", triggered="false")
            self.b(-3906, 84, gz, "dropper", facing="south" if gz == z1 else "north", triggered="false")

        # Glazed Clerestory Skylight Monitor Lantern (X=-3910..-3903, Z=2487..2524, Y=85..88)
        mz0, mz1 = 2487, 2524
        mx0, mx1 = -3910, -3903
        for z in range(mz0, mz1 + 1):
            for x in range(mx0, mx1 + 1):
                on_edge = x in (mx0, mx1) or z in (mz0, mz1)
                if on_edge:
                    # Concrete curb at Y=85
                    self.b(x, 85, z, "gray_terracotta" if (z % 4 == 0 or x in (mx0, mx1) and z in (mz0, mz1)) else "stone_bricks")
                    # Continuous clerestory industrial glazing at Y=86 with mullions every 4 blocks
                    if x in (mx0, mx1) and mz0 < z < mz1:
                        if z % 4 == 0:
                            self.b(x, 86, z, "gray_terracotta")
                        else:
                            self.glass_pane(x, 86, z, "z")
                    elif z in (mz0, mz1) and mx0 < x < mx1:
                        self.b(x, 86, z, "bricks" if x not in (-3907, -3906) else "gray_terracotta")
                    else:
                        self.b(x, 86, z, "gray_terracotta")
        # Pitched FramedBlocks corrugated sheet-metal monitor hood (Y=87..88)
        for z in range(mz0 - 1, mz1 + 2):
            # 5 columns per half: X=-3911..-3907 and X=-3906..-3902
            hood_steps = [
                (0, 87, 2, 8),
                (1, 87, 8, 14),
                (2, 87, 14, 16),
                (3, 88, 0, 6),
                (4, 88, 6, 12),
            ]
            for dx, hy, d_out, d_in in hood_steps:
                xw = -3911 + dx
                xe = -3902 - dx
                self.collapsible((xw, hy, z), "nether_bricks", "up", up_depths_ew(d_out, d_in))
                self.collapsible((xe, hy, z), "nether_bricks", "up", up_depths_ew(d_in, d_out))
                if dx >= 3:
                    # Solid soffit plate at Y=87 under ridge cap so ZERO sky gap
                    self.collapsible((xw, 87, z), "cyan_terracotta", "down", (6, 6, 6, 6))
                    self.collapsible((xe, 87, z), "cyan_terracotta", "down", (6, 6, 6, 6))

        # 3H. Interior Structural Engineering: Monolithic Haunched Concrete Roof Girders
        for gz in (2491, 2502, 2514, 2525):
            self.collapsible((-3917, 80, gz), "stone_bricks", "down", down_depths_ew(16, 8))
            self.collapsible((-3896, 80, gz), "stone_bricks", "down", down_depths_ew(8, 16))
            for x in range(-3916, -3896):
                self.collapsible((x, 80, gz), "stone_bricks", "down", (8, 8, 8, 8))

        # 3I. Overhead Yellow/Rust Industrial Bridge Crane («Кран-балка») over Bay 2 (Z=2508, Y=79)
        # Longitudinal steel crane runway rails on corbels along West & East interior walls
        for z in range(2492, 2525):
            self.collapsible((-3917, 79, z), "black_concrete", "down", down_depths_ew(12, 4))
            self.collapsible((-3896, 79, z), "black_concrete", "down", down_depths_ew(4, 12))
        # Main E-W bridge crane girder directly over Bay 2 inspection pit & ZIL-131!
        for x in range(-3916, -3896):
            if x in (-3916, -3897):
                self.collapsible((x, 79, 2508), "black_concrete", "down", (12, 12, 12, 12))
            else:
                # emerald_ore = industrial yellow-black hazard steel girder in STALKER_X256!
                self.collapsible((x, 79, 2508), "emerald_ore", "down", (10, 10, 10, 10))
        # Central hoist trolley directly over the popped ZIL-131 engine hood (X=-3897, Z=2508)
        self.collapsible((-3897, 78, 2508), "black_concrete", "down", (12, 12, 12, 12))
        self.cable(-3897, 77, 2508, axis="y", mount="ceiling")

        # 3J. TWO Recessed Concrete Vehicle Inspection Pits («Смотровые ямы»)
        #     Pit A (Bay 1 South, center Z=2520) & Pit B (Bay 2 Center, center Z=2508 — under ZIL-131!)
        for pit_z in (2508, 2520):
            # Solid pit tub walls & floor Y=69..72
            self.fill(-3913, -3900, 69, 72, pit_z - 2, pit_z + 2, "smooth_stone")
            # Carve pit interior trench X=-3910..-3901, Z=pit_z-1..pit_z+1, Y=70..72
            self.fill(-3910, -3901, 70, 72, pit_z - 1, pit_z + 1, "air")
            # Damp oil-stained walls & central rust drainage grate strip at Y=69
            for x in range(-3910, -3900):
                self.b(x, 69, pit_z, "orange_concrete")
                self.b(x, 69, pit_z - 1, "clay")
                self.b(x, 69, pit_z + 1, "clay")
                self.b(x, 70, pit_z - 2, "clay")
                self.b(x, 70, pit_z + 2, "clay")
            # Walkable concrete staircase descending west-to-east at X=-3912..-3910, Z=pit_z
            self.fill(-3912, -3910, 70, 72, pit_z, pit_z, "air")
            for step in range(3):
                sx = -3912 + step
                sy = 72 - step
                self.b(sx, sy, pit_z, "stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false")
                for fy in range(69, sy):
                    self.b(sx, fy, pit_z, "smooth_stone")
            # Steel ladder exit at east end of pit (X=-3901, Z=pit_z, Y=70..72) backed by solid X=-3900 wall
            for y in range(70, 73):
                self.b(-3901, y, pit_z, "ladder", facing="west", waterlogged="false")

        # 3K. 1F Spare Parts & Switchgear Room + Walkable 2F Catwalk Dispatch Mezzanine (Z=2483..2490)
        # 1F partition wall along Z=2490 (Soviet bunker green plaster lower, whitewash upper)
        for x in range(-3917, -3895):
            for y in range(73, 77):
                self.b(x, y, 2490, "green_wool" if y <= 74 else "white_concrete")
        # Wide doorway into 1F Parts Room (X=-3905..-3902, Z=2490, Y=73..75)
        self.fill(-3905, -3902, 73, 75, 2490, 2490, "air")
        self.collapsible((-3905, 75, 2490), "stone_bricks", "down", down_depths_ew(12, 2))
        self.collapsible((-3902, 75, 2490), "stone_bricks", "down", down_depths_ew(2, 12))

        # 2F Mezzanine concrete deck slab at Y=77 (solid 16/16 so lamps & cables hang cleanly below!)
        self.fill(-3917, -3896, 77, 77, 2483, 2490, "smooth_stone")
        # Walkable concrete stairs climbing South -> North along West wall (X=-3917..-3915, Z=2495..2491)
        for i in range(5):
            sz = 2495 - i
            sy = 73 + i
            for sx in (-3917, -3916, -3915):
                self.b(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
                for fy in range(73, sy):
                    self.b(sx, fy, sz, "stone_bricks")
        # Clear headroom above stairs + open mezzanine railing along Z=2490 (leaving stair landing X=-3917..-3915 open!)
        for x in range(-3914, -3895):
            self.iron_bar(x, 78, 2490, e=(x < -3896), w=(x > -3914))

        # 3L. Continuous raidpack:bunker_cable Electrical Harness Network (ZERO minecraft:chain!)
        # West interior main armored wall harness (X=-3917, Y=79, Z=2484..2527)
        for z in range(2484, 2528):
            if self.cur_name((-3917, 79, z)) in AIR:
                self.cable(-3917, 79, z, axis="z", mount="wall_west")
        # Vertical cable risers down to 1F switchgear & workbench
        for y in range(75, 79):
            if self.cur_name((-3917, y, 2525)) in AIR:
                self.cable(-3917, y, 2525, axis="y", mount="wall_west")
        # Ceiling-mounted perforated cable tray under solid Y=77 mezzanine slab (1F Parts Room)
        for x in range(-3916, -3896):
            self.cable(x, 76, 2486, axis="x", mount="ceiling")
        # South exterior cable riser from electrical box up into south gable cornice
        for y in range(75, 80):
            self.cable(-3917, y, 2530, axis="y", mount="wall_north")

    # ------------------------------------------------------------------
    # PHASE 4: TWO NON-CUBIC FRAMEDBLOCKS SOVIET TRUCKS (ZERO BANNED BLOCKS!)
    # ------------------------------------------------------------------
    def build_trucks(self):
        # --------------------------------------------------------------
        # TRUCK 1: Soviet ZIL-131 Blue-Grey Utility Truck Under Repair
        #          Straddling Inspection Pit B in Bay 2 (X=-3906..-3894, Z=2506..2510)
        #          Facing East halfway out into the courtyard; hood popped under bridge hoist!
        # --------------------------------------------------------------
        tx0 = -3906  # rear tailboard X (u=0..12 -> X=-3906..-3894)
        tzc = 2508   # centerline Z (v=-2..+2 -> Z=2506..2510)
        CAB = "cyan_wool"         # Peeling Soviet blue-grey paint over rust
        RUST = "nether_bricks"    # Dark rusted truck steel
        STEEL = "cyan_terracotta" # Riveted weathered frame steel
        TIRE = "black_wool"       # Heavy rubber truck tires
        FRAME_BLK = "black_concrete"
        TARP = "lapis_ore"        # Crumpled olive military canvas tarpaulin in STALKER_X256!

        def tpos(u: int, y: int, v: int) -> tuple[int, int, int]:
            return (tx0 + u, y, tzc + v)

        # 6 Tires grounded cleanly on the Y=72 concrete curbs of Pit B (Z=2506 and Z=2510!)
        for u in (1, 3, 9):
            for v in (-2, 2):
                self.b(*tpos(u, 73, v), TIRE)
                hub_f = "north" if v < 0 else "south"
                self.b(*tpos(u, 73, v + (-1 if v < 0 else 1)), "stone_button", face="wall", facing=hub_f, powered="false")

        # Raised steel chassis rails spanning OVER Pit B at Y=73 (face="down", depths=5 -> 3.69m clearance inside pit!)
        for u in range(0, 12):
            for v in (-1, 0, 1):
                self.collapsible(tpos(u, 73, v), FRAME_BLK if v != 0 else STEEL, "down", (5, 5, 5, 5))

        # Cargo Bed & Drop-Sides (u=0..5, Y=74..77)
        for u in range(0, 6):
            for v in (-2, -1, 0, 1, 2):
                if abs(v) == 2:
                    self.collapsible(tpos(u, 74, v), RUST, "down", (6, 6, 6, 6))
                else:
                    self.b(*tpos(u, 74, v), "spruce_planks")
            # Drop-side boards (v=-2 intact, v=+2 partially open/removed at u=3..4 showing repair!)
            if u in (0, 5):
                self.b(*tpos(u, 75, -2), RUST)
                self.b(*tpos(u, 75, 2), RUST)
            else:
                self.collapsible(tpos(u, 75, -2), RUST, "south", (3, 3, 3, 3))
                if u not in (3, 4):
                    self.collapsible(tpos(u, 75, 2), RUST, "north", (3, 3, 3, 3))
        # Rear tailboard (u=0) & front cargo bulkhead (u=5)
        for v in (-1, 0, 1):
            self.collapsible(tpos(0, 75, v), RUST, "east", (3, 3, 3, 3))
            self.b(*tpos(5, 75, v), RUST)
        # Olive military canvas hoop-tilt canopy over cargo bed (u=0..5, Y=76..77)
        for u in range(0, 6):
            self.collapsible(tpos(u, 76, -2), TARP, "south", (3, 3, 3, 3))
            self.collapsible(tpos(u, 76, 2), TARP, "north", (3, 3, 3, 3))
            self.collapsible(tpos(u, 77, -2), TARP, "up", up_depths_ns(4, 12))
            self.collapsible(tpos(u, 77, 2), TARP, "up", up_depths_ns(12, 4))
            for v in (-1, 0, 1):
                self.collapsible(tpos(u, 77, v), TARP, "up", (12, 12, 12, 12))
        for v in (-1, 0, 1):
            self.b(*tpos(5, 76, v), TARP)

        # Iconic ZIL-131 Blue-Grey Cab (u=6..8, Y=74..77)
        for u in (6, 7, 8):
            for v in (-1, 0, 1):
                self.b(*tpos(u, 74, v), CAB)
                self.b(*tpos(u, 75, v), CAB if (u != 7 or v != 0) else TIRE)
                self.collapsible(tpos(u, 77, v), CAB, "up", (3, 3, 3, 3))
        # Running boards & door handles
        for v in (-2, 2):
            self.collapsible(tpos(7, 74, v), STEEL, "up", (3, 3, 3, 3))
            hf = "north" if v < 0 else "south"
            self.b(*tpos(7, 75, v), "polished_blackstone_button", face="wall", facing=hf, powered="false")
        # Cab rear pillars, side windows & split windshield (facing East at u=8)
        for v in (-1, 0, 1):
            self.b(*tpos(6, 76, v), CAB)
        for v in (-1, 1):
            self.b(*tpos(7, 76, v), "gray_stained_glass")
            self.b(*tpos(8, 76, v), "gray_stained_glass")
        self.post(tpos(8, 76, 0), CAB, axis="y")

        # Long Hood (popped open!) + Exposed Engine Block + Radiator + Front Bumper (u=9..12)
        for u in (9, 10, 11):
            for v in (-1, 0, 1):
                self.b(*tpos(u, 74, v), CAB if v != 0 else STEEL)
        # Exposed iron/rust engine block directly beneath hoist at u=9..10, v=0
        self.b(*tpos(9, 75, 0), "iron_block")
        self.b(*tpos(10, 75, 0), RUST)
        # Side fenders & radiator grille
        for v in (-1, 1):
            self.collapsible(tpos(9, 75, v), CAB, "up", (10, 10, 10, 10))
            self.collapsible(tpos(10, 75, v), CAB, "up", (10, 10, 10, 10))
            self.b(*tpos(11, 75, v), CAB)
        self.b(*tpos(11, 75, 0), FRAME_BLK)  # dark radiator grille
        # Popped-open sloped hood lid angled up toward windshield!
        for v in (-1, 0, 1):
            self.collapsible(tpos(9, 76, v), CAB, "up", up_depths_ew(2, 12))
            self.collapsible(tpos(10, 76, v), CAB, "up", up_depths_ew(12, 16))
        # Heavy front steel bumper + headlights (u=12 -> X=-3895, jutting cleanly to bay threshold!)
        for v in (-1, 0, 1):
            self.collapsible(tpos(12, 74, v), FRAME_BLK, "west", (5, 5, 5, 5))
        for v in (-1, 1):
            self.b(*tpos(12, 75, v), "stone_button", face="wall", facing="east", powered="false")
        self.stats["rebuilt_trucks"] += 1

        # --------------------------------------------------------------
        # TRUCK 2: Stripped Rusting Flatbed Chassis in Northern Courtyard
        #          (X=-3884..-3875, Z=2494..2498, facing West toward Hangar)
        # --------------------------------------------------------------
        cx0 = -3884  # front bumper X (u=0..9 -> X=-3884..-3875)
        czc = 2496   # centerline Z (v=-2..+2 -> Z=2494..2498)

        def cpos(u: int, y: int, v: int) -> tuple[int, int, int]:
            return (cx0 + u, y, czc + v)

        # 5 remaining tires (one rear right wheel removed onto jack/yard for authentic salvage look!)
        for u, v in ((2, -2), (2, 2), (6, -2), (6, 2), (8, -2)):
            self.b(*cpos(u, 73, v), TIRE)
        # Wooden crib blocks propping up the missing wheel corner (spruce_wood!)
        self.collapsible(cpos(8, 73, 2), "spruce_wood", "up", (10, 10, 10, 10))

        # Exposed rusted chassis rails spanning full length (u=1..9)
        for u in range(1, 10):
            for v in (-1, 1):
                self.collapsible(cpos(u, 73, v), RUST, "down", (5, 5, 5, 5))
            if u in (2, 6, 8):
                self.collapsible(cpos(u, 73, 0), FRAME_BLK, "down", (5, 5, 5, 5))

        # Front rusted bumper & open engine bay (u=0..2)
        for v in (-1, 0, 1):
            self.collapsible(cpos(0, 74, v), FRAME_BLK, "east", (5, 5, 5, 5))
            self.b(*cpos(1, 74, v), RUST if v != 0 else FRAME_BLK)
            self.b(*cpos(2, 74, v), RUST if v != 0 else STEEL)
        self.collapsible(cpos(1, 75, -1), RUST, "up", (8, 8, 8, 8))
        self.collapsible(cpos(1, 75, 1), RUST, "up", (8, 8, 8, 8))
        self.collapsible(cpos(2, 75, 0), "iron_block", "up", (10, 10, 10, 10))

        # Stripped rusted cab shell (u=3..4, glass knocked out, faded rust/brown_wool & cyan_wool)
        for u in (3, 4):
            for v in (-1, 0, 1):
                self.b(*cpos(u, 74, v), RUST)
                self.b(*cpos(u, 75, v), "brown_wool" if (u == 3 or v != 0) else TIRE)
                self.collapsible(cpos(u, 77, v), "brown_wool", "up", (3, 3, 3, 3))
        for v in (-1, 0, 1):
            self.b(*cpos(4, 76, v), "brown_wool")
        self.post(cpos(3, 76, -1), "brown_wool", axis="y")
        self.post(cpos(3, 76, 1), "brown_wool", axis="y")

        # Stripped skeletal flatbed frame with partial broken spruce floorboards (u=5..9)
        for u in range(5, 10):
            for v in (-1, 0, 1):
                if u in (5, 6, 8) or v == 0:
                    self.collapsible(cpos(u, 74, v), "spruce_planks" if (u + v) % 2 == 0 else RUST, "down", (5, 5, 5, 5))
        self.stats["rebuilt_trucks"] += 1

    # ------------------------------------------------------------------
    # PHASE 5: COURTYARD HEAVY PARTS & FUEL CANOPY SHED
    #          (X[-3864..-3847], Z[2506..2535] — 2 FULL BLOCKS CLEAR OF EAST FENCE!)
    # ------------------------------------------------------------------
    def build_fuel_canopy_shed(self):
        # 5A. Concrete pad with oil/fuel stains around cistern & generator
        for x in range(-3864, -3846):
            for z in range(2506, 2536):
                h = det_hash(x, z, 67)
                if -3861 <= x <= -3849 and 2510 <= z <= 2518:
                    self.b(x, 72, z, "clay" if h < 0.45 else "smooth_stone")
                else:
                    self.b(x, 72, z, "smooth_stone" if h < 0.78 else "stone")

        # 5B. Six grounded concrete columns with 45-deg battered FramedBlocks plinths
        #     West row (X=-3863) rises to Y=80; East row (X=-3848) rises to Y=78 to meet mono-pitch roof!
        col_zs = (2508, 2521, 2533)
        for cz in col_zs:
            # West tall column (X=-3863, Y=73..80)
            for y in range(73, 81):
                self.b(-3863, y, cz, "stone_bricks" if y in (73, 80) else "gray_wool")
            # Battered concrete plinths around West column (only N/S/W sides so inner floor stays clean)
            self.collapsible((-3864, 73, cz), "stone_bricks", "up", up_depths_ew(2, 12))
            self.collapsible((-3863, 73, cz - 1), "stone_bricks", "up", up_depths_ns(2, 12))
            self.collapsible((-3863, 73, cz + 1), "stone_bricks", "up", up_depths_ns(12, 2))

            # East column (X=-3848, Y=73..78)
            for y in range(73, 79):
                self.b(-3848, y, cz, "stone_bricks" if y in (73, 78) else "gray_wool")
            self.collapsible((-3847, 73, cz), "stone_bricks", "up", up_depths_ew(12, 2))

        # 5C. Low brick windbreak screen wall on SE salvage half (X=-3848, Z=2522..2532, Y=73..75)
        for z in range(2522, 2533):
            for y in range(73, 76):
                self.b(-3848, y, z, "andesite" if y == 73 else "bricks")
            self.collapsible((-3848, 76, z), "stone_bricks", "up", (4, 4, 4, 4))

        # 5D. Engineered Haunched Truss Girders & N-S Steel Tie Purlins (ZERO floating blocks!)
        for cz in col_zs:
            # Haunched horizontal tie beam at Y=78 spanning X=-3862..-3849
            self.collapsible((-3862, 78, cz), "black_concrete", "down", down_depths_ew(14, 6))
            self.collapsible((-3849, 78, cz), "black_concrete", "down", down_depths_ew(6, 14))
            for x in range(-3861, -3849):
                self.collapsible((x, 78, cz), "black_concrete", "down", (6, 6, 6, 6))
            # Open steel web truss bracing at Y=79 under the rising West roof half!
            for x in range(-3862, -3854):
                self.iron_bar(x, 79, cz, e=(x < -3855), w=(x > -3862))
        # N-S steel purlins linking the columns
        for z in range(2509, 2533):
            if z in col_zs:
                continue
            self.collapsible((-3863, 80, z), "black_concrete", "down", (6, 6, 6, 6))
            self.collapsible((-3848, 78, z), "black_concrete", "down", (6, 6, 6, 6))

        # 5E. True Sloped Mono-Pitch FramedBlocks Corrugated Roof (X=-3864..-3847, Z=2506..2535)
        #     Exact 2/16 per block slope rising continuously from East (Y=79.125) to West (Y=81.375)!
        #     Stops at X=-3847 — 2 full blocks clear of East Fence X=-3845!
        for z in range(2506, 2536):
            for dx in range(0, 18):  # dx=0 -> X=-3847 (East eave), dx=17 -> X=-3864 (West high fascia)
                x = -3847 - dx
                # One tiny localized rusted roof hole on SE corner (matching concept art!)
                if -3851 <= x <= -3849 and 2528 <= z <= 2530:
                    continue
                h_east_16 = 2 + dx * 2
                h_west_16 = 4 + dx * 2
                y_layer = 79 + (h_east_16 // 16)
                d_e = h_east_16 % 16
                d_w = h_west_16 - (y_layer - 79) * 16
                mat = "nether_bricks" if (dx + z) % 4 != 0 else "cyan_concrete"
                self.collapsible((x, y_layer, z), mat, "up", up_depths_ew(d_w, d_e))
                # Seamless thin underside soffit at Y-1 across layer transitions so ZERO visual sliver!
                if d_e < 4 and y_layer > 79:
                    self.collapsible((x, y_layer - 1, z), "black_concrete", "down", down_depths_ew(4 - d_e, 6 - d_e))

        # 5F. Horizontal Cylindrical Soviet Fuel Cistern Tank (X=-3858..-3850, Z=2511..2515, Y=74..76)
        #     Grounded on TWO battered concrete saddle cradles (X=-3857 and X=-3851, Y=73)!
        for cradle_x in (-3857, -3851):
            self.b(cradle_x, 73, 2513, "stone_bricks")
            self.b(cradle_x, 73, 2512, "stone_bricks")
            self.b(cradle_x, 73, 2514, "stone_bricks")
            self.collapsible((cradle_x, 73, 2511), "stone_bricks", "up", up_depths_ns(2, 14))
            self.collapsible((cradle_x, 73, 2515), "stone_bricks", "up", up_depths_ns(14, 2))
        # Cylindrical tank shell spanning X=-3858..-3850 along Z=2512..2514
        for x in range(-3858, -3849):
            is_band = x == -3854
            is_end = x in (-3858, -3850)
            body_mat = "emerald_ore" if is_band else ("nether_bricks" if (x % 3 == 0) else "cyan_terracotta")
            # Bottom keel & chamfered lower flanks (Y=74)
            self.b(x, 74, 2513, body_mat)
            self.collapsible((x, 74, 2512), body_mat, "down", down_depths_ns(2, 16))
            self.collapsible((x, 74, 2514), body_mat, "down", down_depths_ns(16, 2))
            # Mid tank belly (Y=75)
            for z in (2512, 2513, 2514):
                self.b(x, 75, z, body_mat if not is_end else "cyan_terracotta")
            # Rounded upper crown & shoulders (Y=76)
            self.collapsible((x, 76, 2513), body_mat, "up", (10, 10, 10, 10))
            self.collapsible((x, 76, 2512), body_mat, "up", up_depths_ns(0, 10))
            self.collapsible((x, 76, 2514), body_mat, "up", up_depths_ns(10, 0))
        # Circular cast-iron manhole hatch on top of tank + West valve/pressure gauge manifold
        self.b(-3854, 77, 2513, "iron_trapdoor", facing="west", half="bottom", open="false", powered="false", waterlogged="false")
        self.b(-3859, 73, 2513, "stone_bricks")
        self.b(-3859, 74, 2513, "white_glazed_terracotta", facing="west")  # Soviet pressure gauge manifold!
        self.b(-3859, 75, 2513, "black_concrete")
        # Armored power cable from canopy truss down to fuel pump / generator column
        for y in range(74, 78):
            self.cable(-3862, y, 2508, axis="y", mount="wall_west")

    # ------------------------------------------------------------------
    # PHASE 6: FORTIFIED MAIN ENTRY GATEHOUSE (КПП автобазы) & BOOM BARRIER
    # ------------------------------------------------------------------
    def build_kpp_gatehouse(self):
        # Road vehicle lane: X=-3895..-3887 (wide 9-block lane aligned to South Road!)
        # West Battered Concrete Gate Pier at (-3896, 2541)
        for y in range(73, 77):
            self.b(-3896, y, 2541, "emerald_ore" if y == 74 else ("magenta_wool" if y == 73 else "stone_bricks"))
        self.collapsible((-3896, 77, 2541), "stone_bricks", "up", (4, 4, 4, 4))
        self.collapsible((-3896, 73, 2542), "stone_bricks", "up", up_depths_ns(14, 2))
        self.collapsible((-3896, 73, 2540), "stone_bricks", "up", up_depths_ns(2, 14))

        # Raised Counterweight Steel Boom Barrier («Шлагбаум») mounted on West Pier
        # Pivot at (-3895, 73..74, 2541), angled UP & clear across (-3894, 75) & (-3893, 76)!
        self.b(-3895, 73, 2541, "black_concrete")
        self.b(-3895, 74, 2541, "emerald_ore")
        self.collapsible((-3894, 75, 2541), "bricks", "up", up_depths_ew(4, 12))
        self.collapsible((-3893, 76, 2541), "white_concrete", "up", up_depths_ew(4, 12))
        self.collapsible((-3892, 77, 2541), "bricks", "up", up_depths_ew(2, 8))

        # East Battered Gate Pier at (-3886, 2541) flanking the KPP Guardhouse
        for y in range(73, 77):
            self.b(-3886, y, 2541, "emerald_ore" if y == 74 else ("magenta_wool" if y == 73 else "stone_bricks"))
        self.collapsible((-3886, 77, 2541), "stone_bricks", "up", (4, 4, 4, 4))

        # Fortified Brick KPP Guardhouse Booth (X=-3885..-3879, Z=2538..2543)
        kx0, kx1, kz0, kz1 = -3885, -3879, 2538, 2543
        for x in range(kx0, kx1 + 1):
            for z in range(kz0, kz1 + 1):
                self.b(x, 72, z, "smooth_stone")
                on_edge = x in (kx0, kx1) or z in (kz0, kz1)
                if on_edge:
                    for y in range(73, 77):
                        self.b(x, y, z, "andesite" if y == 73 else ("stone_bricks" if y == 76 else "bricks"))
                # Solid concrete roof slab at Y=77 (full 16/16 so interior deng_1 mounts cleanly!)
                self.b(x, 77, z, "smooth_stone")
                if on_edge:
                    self.collapsible((x, 78, z), "stone_bricks", "up", (5, 5, 5, 5))

        # KPP Observation Corner Windows (South road, West lane, North yard)
        for x in (-3884, -3883, -3881, -3880):
            self.glass_pane(x, 75, kz1, "x")
        for z in (2541, 2542):
            self.glass_pane(kx0, 75, z, "z")
        for x in (-3884, -3880):
            self.glass_pane(x, 75, kz0, "x")

        # KPP Doorways: West road-inspection door (X=-3885, Z=2539..2540) + North yard door (X=-3882, Z=2538)
        self.fill(kx0, kx0, 73, 74, 2539, 2540, "air")
        self.fill(-3882, -3882, 73, 74, kz0, kz0, "air")

        # Cantilevered Sloped FramedBlocks Metal Rain Canopy over West KPP entrance (X=-3886, Z=2538..2540)
        for z in (2538, 2539, 2540):
            self.collapsible((-3886, 76, z), "nether_bricks", "up", up_depths_ew(2, 12))
        self.collapsible((-3886, 75, 2538), "stone_bricks", "down", down_depths_ew(2, 12))

        # Interior KPP wall cable riser
        for y in range(75, 77):
            self.cable(-3880, y, 2539, axis="y", mount="wall_east")

        # Tactical sandbag firing positions flanking the gate piers (sponge = sandbags in STALKER_X256!)
        for sx, sz in ((-3887, 2539), (-3887, 2540), (-3886, 2538), (-3883, 2545), (-3882, 2545)):
            self.b(sx, 73, sz, "sponge")
        self.collapsible((-3887, 74, 2539), "sponge", "up", (8, 8, 8, 8))
        self.collapsible((-3883, 74, 2545), "sponge", "up", (8, 8, 8, 8))

    # ------------------------------------------------------------------
    # PHASE 7: NE SHELTERED STALKER CAMP SCREEN & VOLUMETRIC SOVIET FENCE
    # ------------------------------------------------------------------
    def build_camp_screen_and_fence(self):
        # 7A. Short L-shaped brick screen wall for sheltered stalker rest nook in NE yard
        #     (X=-3864..-3858, Z=2485..2491 — hidden from main gate, watching NE breach!)
        for x in range(-3864, -3857):
            for y in range(73, 76):
                self.b(x, y, 2491, "andesite" if y == 73 else "bricks")
        for z in range(2486, 2491):
            for y in range(73, 76):
                self.b(-3864, y, z, "andesite" if y == 73 else "bricks")
        # Small sloped corrugated tin lean-to over the camp table (anchored solidly to the L-wall!)
        for x in range(-3864, -3860):
            for z in range(2487, 2492):
                dx = x - (-3864)  # 0..3 -> slopes cleanly west-to-east
                self.collapsible((x, 76, z), "nether_bricks", "up", up_depths_ew(14 - dx * 3, 11 - dx * 3))

        # 7B. Volumetric 3D Soviet PO-2 Perimeter Fence (sovitwallbot + sovitwalltop + sfz_tiesiwang)
        #     Encloses X[-3920..-3845], Z[2478..2541] cleanly with 2 tactical breaches!
        ne_breach = {(x, 2478) for x in range(-3864, -3860)}   # 4-block North-East tactical breach
        east_breach = {(-3845, z) for z in range(2499, 2502)}  # 3-block East tactical breach

        segments: list[tuple[str, list[tuple[int, int]], set[tuple[int, int]]]] = [
            ("z", [(-3920, z) for z in range(2478, 2542)], set()),         # West perimeter
            ("x", [(x, 2478) for x in range(-3920, -3844)], ne_breach),    # North perimeter
            ("z", [(-3845, z) for z in range(2478, 2542)], east_breach),   # East perimeter (strictly X=-3845!)
            ("x", [(x, 2541) for x in range(-3920, -3896)], set()),        # South-West perimeter (to West Pier)
            ("x", [(x, 2541) for x in range(-3878, -3844)], set()),        # South-East perimeter (from KPP East)
        ]

        points: dict[tuple[int, int], str] = {}
        piers: set[tuple[int, int]] = set()
        for axis, pts, skip in segments:
            n = len(pts)
            for idx, pt in enumerate(pts):
                if pt in skip:
                    continue
                if pt in points:
                    piers.add(pt)
                else:
                    points[pt] = axis
                is_end = idx == 0 or idx == n - 1
                prev_skip = idx > 0 and pts[idx - 1] in skip
                next_skip = idx < n - 1 and pts[idx + 1] in skip
                if is_end or prev_skip or next_skip:
                    piers.add(pt)

        # Let panels adjacent to battered West Pier (-3896, 2541) and KPP wall (-3879, 2541) plug cleanly!
        piers.discard((-3897, 2541))
        piers.discard((-3878, 2541))

        for (x, z), axis in sorted(points.items()):
            # Solid concrete footing at Y=72
            self.b(x, 72, z, "chiseled_stone_bricks")
            if (x, z) in piers:
                for y in (73, 74, 75):
                    self.b(x, y, z, "stone_bricks")
                self.collapsible((x, 76, z), "stone_bricks", "up", (3, 3, 3, 3))
                self.stats["fence_piers"] += 1
            else:
                facing = "north" if axis == "x" else "east"
                self.b(x, 73, z, "zcraft_decorations:sovitwallbot", facing=facing)
                self.b(x, 74, z, "zcraft_decorations:sovitwallbot", facing=facing)
                self.b(x, 75, z, "zcraft_decorations:sovitwalltop", facing=facing)
                self.stats["sovitwall_columns"] += 1
                # 3D concertina barbed wire + collision_proxy ONLY when Y=76 & Y=77 are clear air!
                if self.cur_name((x, 76, z)) in AIR and self.cur_name((x, 77, z)) in AIR:
                    self.b(x, 76, z, "zcraft_decorations:sfz_tiesiwang", facing=facing)
                    self.put(
                        (x, 77, z),
                        state("zcraft_decorations:collision_proxy"),
                        {
                            "id": (8, "zcraft_decorations:collision_proxy"),
                            "x": (3, x),
                            "y": (3, 77),
                            "z": (3, z),
                            "keepPacked": (1, 0),
                            "Facing": (1, DIRECTION[facing]),
                            "Origin": (4, packed_position((x, 76, z))),
                            "BlockName": (8, "sfz_tiesiwang"),
                        },
                    )
                    self.stats["barbed_wire_panels"] += 1

        # Crumbled low concrete footing on breach edges ONLY (keeping center walkthroughs 100% clear!)
        breach_edge_rubble = {(-3864, 2478), (-3861, 2478), (-3845, 2499), (-3845, 2501)}
        for bx, bz in (ne_breach | east_breach):
            self.b(bx, 72, bz, "cobblestone")
            if (bx, bz) in breach_edge_rubble:
                self.collapsible((bx, 73, bz), "cobblestone", "up", (4, 2, 6, 3))

    # ------------------------------------------------------------------
    # PHASE 8: ROLE-LINKED ZCRAFT INTERIORS, COURTYARD EQUIPMENT & CLUTTER
    #          (68 grounded props, clear walkable aisles, props_skipped == 0!)
    # ------------------------------------------------------------------
    def dress_props(self):
        props: list[tuple[str, int, int, int, str, str, str, bool]] = [
            # === A. MAIN HANGAR 1F — REPAIR BAYS (17 props) ===
            ("gong_zuo_tai_2", -3916, 73, 2503, "east", "hangar_1f", "heavy engine rebuild workbench against west wall", False),
            ("wu_zi_xiang_3", -3916, 73, 2500, "east", "hangar_1f", "mobile mechanic tool cart serving engine bench", False),
            ("sfz_lantugongjutai", -3916, 73, 2514, "east", "hangar_1f", "heavy vise & blueprint workbench between bays 1 and 2", False),
            ("sfz_daxinggongjuxiang", -3916, 73, 2523, "east", "hangar_1f", "large mechanic socket/wrench chest in Bay 1", False),
            ("sfz_gongjuxiang", -3905, 73, 2514, "south", "hangar_1f", "portable repair toolbox between inspection pits", False),
            ("sfz_gongjuxiang", -3909, 73, 2493, "south", "hangar_1f", "mechanic toolbox in north service Bay 3", False),
            ("sfz_peijianxiang", -3904, 73, 2493, "south", "hangar_1f", "spare gaskets & parts case in Bay 3", False),
            ("sfz_duidiepeijianxiang", -3912, 73, 2527, "north", "hangar_1f", "stacked truck parts crates along south wall", False),
            ("sfz_luntai", -3904, 73, 2527, "north", "hangar_1f", "upright heavy truck tire against south workshop wall", False),
            ("sfz_luntai_2", -3902, 73, 2527, "north", "hangar_1f", "flat spare truck tire beside upright tire", False),
            ("sfz_youtong", -3898, 73, 2526, "west", "hangar_1f", "motor oil drum by Bay 1 south corner", False),
            ("sfz_youtong", -3897, 73, 2502, "west", "hangar_1f", "waste oil drum beside Bay 2 pilaster", False),
            ("dian_xiang_5", -3917, 73, 2525, "east", "hangar_1f", "bay electrical control cabinet fed by vertical cable", False),
            # Hangar 1F floor grime & pit debris
            ("sfz_laji_3", -3914, 73, 2504, "east", "hangar_1f", "oily rags & repair offcuts beside engine bench", False),
            ("sfz_laji_4", -3914, 73, 2516, "east", "hangar_1f", "metal shavings & scrap under vise bench", False),
            ("sfz_laji", -3906, 70, 2521, "north", "hangar_1f", "discarded rag & oil debris inside Inspection Pit A", False),
            ("sfz_laji", -3904, 70, 2509, "north", "hangar_1f", "maintenance debris inside Inspection Pit B under ZIL-131", False),

            # === B. MAIN HANGAR 1F — ENCLOSED SPARE PARTS & SWITCHGEAR ROOM (9 props) ===
            ("huo_jia_3", -3911, 73, 2484, "south", "parts_room", "loaded heavy truck spare parts shelving along north wall", False),
            ("tie_jia_1", -3906, 73, 2484, "south", "parts_room", "half-looted empty steel shelf next to parts rack", False),
            ("wu_zi_xiang_11", -3900, 73, 2484, "south", "parts_room", "long driveshaft / axle transport crate", False),
            ("sfz_duidiepeijianxiang", -3915, 73, 2485, "east", "parts_room", "sealed reserve parts stack in NW dry store", False),
            ("dian_xiang_8", -3897, 73, 2487, "west", "parts_room", "main depot electrical switchgear panel", False),
            ("sfz_zhixiang", -3914, 73, 2488, "east", "parts_room", "opened supply box by parts store entrance", False),
            ("sfz_laji_4", -3909, 73, 2486, "south", "parts_room", "unpacked parts wrappings in front of shelf", False),
            ("deng_1", -3911, 76, 2487, "north", "parts_room", "industrial fluorescent ceiling fixture under solid Y=77 slab", True),
            ("deng_1", -3901, 76, 2487, "north", "parts_room", "industrial fluorescent ceiling fixture under solid Y=77 slab", True),

            # === C. MAIN HANGAR 2F — DISPATCH CATWALK MEZZANINE (8 props) ===
            ("sfz_zhuozi_5", -3904, 78, 2485, "south", "mezzanine", "dispatcher log desk overlooking the 3 garage bays", False),
            ("sfz_dengzi", -3904, 78, 2487, "north", "mezzanine", "dispatcher stool facing desk", False),
            ("sfz_wenjiangui", -3898, 78, 2484, "south", "mezzanine", "vehicle trip-sheet & maintenance records cabinet", False),
            ("tie_gui_1", -3910, 78, 2484, "south", "mezzanine", "mechanic workwear metal locker", False),
            ("tie_gui_2", -3908, 78, 2484, "south", "mezzanine", "second mechanic locker", False),
            ("sfz_peijianxiang", -3901, 78, 2488, "north", "mezzanine", "urgent repair kit staged by mezzanine rail", False),
            ("sfz_sanluodebaozhi", -3907, 78, 2488, "east", "mezzanine", "scattered Soviet dispatch forms & newspapers", False),
            ("sfz_dishangsanluodezhuantou", -3914, 78, 2486, "south", "mezzanine", "fallen masonry rubble beneath NW roof breach", False),

            # === D. COURTYARD STRIPPED CHASSIS & NORTH SCRAP APRON (10 props) ===
            ("sfz_luntai", -3874, 73, 2497, "west", "north_yard", "removed rear truck tire beside stripped chassis", False),
            ("sfz_luntai_2", -3876, 73, 2499, "north", "north_yard", "flat worn truck tire beside chassis rear axle", False),
            ("sfz_luntai_2", -3882, 73, 2499, "east", "north_yard", "second loose truck tire beside front axle", False),
            ("sfz_luntai", -3887, 73, 2484, "south", "north_yard", "upright tire stack against north perimeter wall", False),
            ("sfz_luntai_2", -3885, 73, 2484, "south", "north_yard", "flat tire beside upright stack", False),
            ("sfz_youtong", -3886, 73, 2495, "east", "north_yard", "solvent drum used during chassis teardown", False),
            ("sfz_gongjuxiang", -3880, 73, 2492, "south", "north_yard", "salvager wrench box north of stripped truck", False),
            ("sfz_shuiniguan", -3874, 73, 2482, "south", "north_yard", "heavy concrete drainage culvert pipe stored along north wall", False),
            ("sfz_laji_3", -3879, 73, 2500, "south", "north_yard", "salvage scraps & hoses beside stripped truck", False),
            ("sfz_lajidai", -3892, 73, 2483, "east", "north_yard", "discarded industrial trash bag in quiet north corner", False),

            # === E. EAST HEAVY PARTS & FUEL CANOPY SHED (15 props) ===
            ("sfz_fadianji", -3861, 73, 2516, "east", "fuel_canopy", "diesel transfer generator beside fuel cistern", False),
            ("you_tong_1", -3855, 73, 2518, "north", "fuel_canopy", "triple Soviet fuel drum cluster under canopy", False),
            ("sfz_youtong", -3850, 73, 2518, "west", "fuel_canopy", "single diesel drum near cistern back", False),
            ("sfz_dishangdeqiyoutong", -3852, 73, 2508, "south", "fuel_canopy", "spilled/tipped fuel jerrycan north of cistern", False),
            ("dian_xiang_8", -3858, 73, 2507, "south", "fuel_canopy", "fuel pump electrical switchgear rack", False),
            ("gong_zuo_tai_3", -3850, 73, 2525, "west", "fuel_canopy", "heavy dismantling workbench against SE brick windbreak", False),
            ("huo_jia_3", -3850, 73, 2530, "west", "fuel_canopy", "salvaged spare parts shelving along SE windbreak", False),
            ("wu_zi_xiang_3", -3854, 73, 2523, "west", "fuel_canopy", "tool trolley serving dismantling bench", False),
            ("sfz_gangguandui", -3857, 73, 2529, "north", "fuel_canopy", "sorted cut steel pipes under salvage canopy", False),
            ("di_niu_1", -3861, 73, 2528, "east", "fuel_canopy", "abandoned hydraulic pallet jack on west canopy apron", False),
            ("sfz_duidiepeijianxiang", -3854, 73, 2533, "north", "fuel_canopy", "recovered parts crates stacked near south column", False),
            ("sfz_luntai_2", -3861, 73, 2522, "east", "fuel_canopy", "salvaged truck tire beside central canopy column", False),
            ("sfz_luntai_2", -3849, 73, 2521, "west", "fuel_canopy", "spare tire leaning by east column", False),
            ("sfz_laji_3", -3853, 73, 2527, "west", "fuel_canopy", "dismantling waste & broken fittings by workbench", False),
            ("sfz_laji_4", -3860, 73, 2513, "east", "fuel_canopy", "oily rags & maintenance waste by generator/valve", False),

            # === F. KPP GUARDHOUSE & SOUTH ROAD GATE APPROACH (10 props) ===
            ("sfz_zhuozi_5", -3882, 73, 2541, "west", "kpp_gate", "KPP guard duty log desk facing road window", False),
            ("sfz_dengzi", -3881, 73, 2540, "south", "kpp_gate", "guard duty stool inside KPP booth", False),
            ("dian_xiang_5", -3880, 73, 2539, "west", "kpp_gate", "KPP gate power & barrier switch box", False),
            ("deng_1", -3882, 76, 2540, "north", "kpp_gate", "KPP ceiling fixture mounted under solid Y=77 concrete roof", True),
            ("sfz_sanluodebaozhi", -3882, 73, 2536, "south", "kpp_gate", "windblown gate manifests outside KPP yard door", False),
            ("sfz_shitouluzhang", -3896, 73, 2545, "north", "kpp_gate", "heavy concrete checkpoint roadblock west of entry lane", False),
            ("lu_zhang_2", -3882, 73, 2546, "north", "kpp_gate", "wide concrete Jersey barrier flanking south road east", False),
            ("sfz_luzhang", -3898, 73, 2537, "east", "kpp_gate", "inner steel/concrete checkpoint barricade near SW yard", False),
            ("sfz_dishangguantou_1", -3884, 73, 2542, "east", "kpp_gate", "empty ration tins by KPP guard post", False),
            ("sfz_youtong", -3911, 73, 2538, "north", "kpp_gate", "empty drums stacked near SW perimeter corner", False),

            # === G. NE BREACHES, SW CORNER & SHELTERED STALKER CAMP NOOK (9 props) ===
            ("sfz_zhuozi_5", -3861, 73, 2489, "north", "stalker_camp", "sheltered scavenger camp table under tin lean-to", False),
            ("sfz_dengzi", -3861, 73, 2487, "south", "stalker_camp", "camp stool facing table under shelter", False),
            ("sfz_zhixiang", -3863, 73, 2488, "east", "stalker_camp", "dry personal stalker supplies tucked against brick wall", False),
            ("sfz_ranhaodetietong", -3857, 73, 2488, "west", "stalker_camp", "charred steel warming barrel beside stalker camp", False),
            ("sfz_shuipinglaji", -3859, 73, 2486, "north", "stalker_camp", "empty bottles beside stalker camp nook", False),
            ("sfz_laji", -3859, 73, 2489, "west", "stalker_camp", "camp food packaging beside brick windbreak", False),
            ("sfz_yiduizhuantou", -3865, 73, 2480, "south", "breaches", "collapsed wall rubble beside North-East tactical breach", False),
            ("sfz_dishangsanluodezhuantou", -3860, 73, 2480, "south", "breaches", "scattered broken masonry inside NE breach", False),
            ("sfz_yiduizhuantou", -3847, 73, 2502, "west", "breaches", "fallen concrete rubble beside East perimeter breach", False),
        ]

        # Also place South Hangar exterior electrical box fed by vertical cable riser at (-3917, 2530)
        props.append(
            ("dian_xiang_5", -3917, 73, 2530, "south", "hangar_ext", "exterior power junction box on south hangar wall", False)
        )

        for pid, x, py, z, facing, area, role, ceiling in props:
            self.place_prop(pid, x, py, z, facing, area=area, role=role, ceiling=ceiling)

    # ------------------------------------------------------------------
    # PHASE 9: STATIC SAFETY, GROUNDING, CEILING & WALKABILITY VALIDATION
    # ------------------------------------------------------------------
    def validate(self):
        # 1. Verify EVERY edit is strictly inside EDIT_BOUNDS and contains ZERO banned outputs
        for pos, blk in self.edits.items():
            assert in_bounds(pos), f"Boundary violation at {pos}"
            n = get(blk, "Name")
            assert n not in BANNED_BLOCKS, f"Banned output {n} at {pos}"
            assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign at {pos}"
            if n == "raidpack:bunker_cable":
                props = get(blk, "Properties", {})
                if get(props, "mount") == "ceiling":
                    above = (pos[0], pos[1] + 1, pos[2])
                    assert self.is_full_solid_support(above) or self.cur_name(above) == FRAME, (
                        f"Floating ceiling bunker_cable at {pos}, above={self.cur_name(above)}"
                    )

        # 2. Verify ZERO skipped props
        assert len(self.skipped_props) == 0, f"Skipped props ({len(self.skipped_props)}): {self.skipped_props}"

        # 3. Verify static walkability (0.6x1.8m conservative player BFS) from South Road to every key area!
        def walkable_air(pos: tuple[int, int, int]) -> bool:
            n = self.cur_name(pos)
            if n in AIR | PLANTS:
                return True
            if n in ("minecraft:ladder", "minecraft:stone_button", "minecraft:polished_blackstone_button"):
                return True
            if n == "raidpack:bunker_cable":
                return True
            if n.startswith("zcraft_decorations:"):
                # Low flat floor debris (<0.28 blocks tall) does not block standing/stepping over
                pid = n.split(":", 1)[1]
                if pid in ("sfz_laji", "sfz_laji_3", "sfz_laji_4", "sfz_sanluodebaozhi",
                           "sfz_shuipinglaji", "sfz_dishangguantou_1", "sfz_dishangsanluodezhuantou"):
                    return True
            return False

        def standable(pos: tuple[int, int, int]) -> bool:
            x, y, z = pos
            if not (-3919 <= x <= -3844 and 69 <= y <= 81 and 2477 <= z <= 2549):
                return False
            below_n = self.cur_name((x, y - 1, z))
            if below_n in AIR | PLANTS:
                return False
            # Stairs or full solid blocks or low slabs support player standing
            if not walkable_air((x, y, z)) or not walkable_air((x, y + 1, z)):
                return False
            return True

        start = (-3891, 73, 2548)
        assert standable(start), f"Start on South Road not standable: {start}"
        seen = {start}
        q = deque([start])
        while q:
            x, y, z = q.popleft()
            # Climb ladders vertically!
            if self.cur_name((x, y, z)) == "minecraft:ladder":
                for dy in (1, -1):
                    nxt = (x, y + dy, z)
                    if nxt not in seen and walkable_air(nxt) and walkable_air((x, y + dy + 1, z)):
                        seen.add(nxt)
                        q.append(nxt)
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                for dy in (0, 1, -1):
                    nxt = (x + dx, y + dy, z + dz)
                    if nxt in seen or not standable(nxt):
                        continue
                    if dy == 1 and not walkable_air((x, y + 2, z)):
                        continue
                    seen.add(nxt)
                    q.append(nxt)

        targets = {
            "courtyard_center": (-3886, 73, 2520),
            "hangar_bay1_south": (-3905, 73, 2517),
            "hangar_bay2_beside_zil": (-3903, 73, 2504),
            "hangar_bay3_north": (-3906, 73, 2496),
            "inspection_pit_A": (-3905, 70, 2520),
            "inspection_pit_B_under_zil": (-3904, 70, 2508),
            "parts_room_1f": (-3904, 73, 2487),
            "dispatch_mezzanine_2f": (-3906, 78, 2487),
            "fuel_canopy_shed": (-3856, 73, 2521),
            "kpp_guardhouse_interior": (-3883, 73, 2540),
            "stalker_camp_nook": (-3860, 73, 2488),
            "ne_tactical_breach": (-3862, 73, 2478),
            "east_tactical_breach": (-3845, 73, 2500),
        }
        for label, tgt in targets.items():
            assert tgt in seen, f"Unreachable target {label} at {tgt}!"

        self.stats["reachable_stand_cells"] = len(seen)
        self.stats["verified_targets"] = len(targets)

    def build(self):
        self.clear_and_grade()
        self.build_courtyard_surface()
        self.build_main_hangar()
        self.build_trucks()
        self.build_fuel_canopy_shed()
        self.build_kpp_gatehouse()
        self.build_camp_screen_and_fence()
        self.dress_props()
        self.validate()

        # Filter out no-op cells after full construction & validation
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = MotorYardPlan(view).build()
            journal = [
                {
                    "pos": list(p),
                    "before": view.block(p),
                    "after": b,
                    "before_entity": view.entities.get(p),
                    "after_entity": plan.bes.get(p),
                }
                for p, b in sorted(plan.edits.items())
            ]
            geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = view.block(p)
                if p in view.entities:
                    plan.bes[p] = view.entities[p]

            for cx, cz in halo:
                view.root(cx * 16, cz * 16)
                reg_path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[reg_path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

            xs = [p[0] for p in plan.edits if p[1] > 0]
            zs = [p[2] for p in plan.edits if p[1] > 0]
            summary = {
                "world": str(WORLD),
                "location": "Южная автобаза (South Motor Yard / Советское АТП)",
                "strict_bounds": list(EDIT_BOUNDS),
                "actual_xz_range": [min(xs), max(xs), min(zs), max(zs)],
                "cells_changed": len(journal),
                "block_entities": len(plan.bes),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "props_placed": len(plan.prop_log),
                "props_skipped": len(plan.skipped_props),
                "prop_unique_ids": len({p["id"] for p in plan.prop_log}),
                "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
                "stats": dict(plan.stats),
                "applied": False,
                "game_tested": False,
                "template_updated": False,
            }

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-motor-yard-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage, compact_palette=True)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                summary["regions"] = sorted(Path(r).name for r in paths)
                if not apply:
                    print("DRY_RUN_VERIFIED")
                    print(json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary

                assert len(plan.skipped_props) == 0, f"Refusing apply with skipped props: {plan.skipped_props}"
                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("svalka-motor-yard-rebuild-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=False)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw in originals.items():
                    assert p.read_bytes() == raw
                    (backup / p.name).write_bytes(raw)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                (backup / "props-log.json").write_text(
                    json.dumps(plan.prop_log, indent=2, ensure_ascii=False), encoding="utf-8"
                )
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced = []
                try:
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".motor-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as stream:
                                stream.write((stage / p.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                            os.replace(tmp_name, p)
                            replaced.append(p)
                        finally:
                            if Path(tmp_name).exists():
                                Path(tmp_name).unlink()

                    actual = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                        assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                    for raw in paths:
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if view.originals[key][0] == raw:
                                verify_changed(
                                    view.roots[key],
                                    read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                    key,
                                    allowed,
                                    plan.edits,
                                    plan.bes,
                                )
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, template_unchanged=True)
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup / p.name, p)
                    raise
                print("APPLIED_AND_VERIFIED")
                print(json.dumps(summary, ensure_ascii=False, indent=2))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Apply rebuild transactionally to saves/projecty-world")
    run(apply=parser.parse_args().apply)
