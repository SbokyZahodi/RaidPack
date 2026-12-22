"""Full architectural rebuild of Южный КПП (Блокпост «Юг» — ворота Свалки / South KPP Checkpoint)
on Svalka (X[-4162..-4114], Z[2600..2650]) in saves/projecty-world.

Concept -> Concept Art -> Non-Cubic FramedBlocks + raidpack:bunker_cable Rebuild:
  1. Monumental Cantilevered Brutalist Road Canopy (X[-4145..-4130], Z[2619..2631]):
     - Wide reinforced-concrete FramedBlocks upward-cantilevered mono-pitch inspection
       canopy spanning the 9-block checkpoint highway (X=-4142..-4134) on 4 massive
       battered concrete piers with yellow-black hazard bands (emerald_ore), haunched
       0/16 concrete girders, exposed dark steel web trusses, solid coffered ceiling
       deck with unlit fluorescent fixtures (deng_1), and continuous raidpack:bunker_cable
       power lines (ZERO minecraft:chain).
     - Raised red-and-white counterweight steel boom barrier (шлагбаум) over the lane
       and staggered concrete anti-vehicle chicane barriers keeping a wide driveable &
       walkable passage from South Cordon approach straight into the North Svalka road.
  2. Fortified 2-Story Brick-and-Concrete Duty Guardhouse & Upper Watch Pillbox
     (X[-4155..-4144], Z[2620..2631], Focal Tower):
     - 1F weathered Soviet red-brick & concrete-pilaster duty/inspection room on a
       45-deg battered concrete plinth, recessed armored road-control window, two wide
       chamfered doorways, walkable Soviet green-plaster interior (duty desk, radio
       console, weapon rack, lockers, filing cabinet, floor debris), and a 2-block-wide
       reinforced-concrete interior staircase up to 2F.
     - 2F monolithic poured-concrete observation & MG pillbox cantilevered 1 block out
       on sculpted FramedBlocks concrete corbels over the road & south approach, with
       360-deg recessed panoramic firing slits, south-facing heavy MG (sfz_m_2hmg),
       comms station, thick beveled sloped FramedBlocks armored roof cap, and rooftop
       galvanized steel communications antenna mast (Y=84..90).
  3. Covered Vehicle Inspection Pit / Search Bay, Generator Kiosk & Sandbag Nests:
     - East inspection bay (X[-4132..-4123], Z[2620..2631], 2 blocks clear of East fence)
       with continuous 2/16 mono-pitch FramedBlocks corrugated metal roof, recessed
       concrete undercarriage inspection pit (Y=69 floor, oil-drain grate, yellow-black
       safety curbs, walkable stairs + exit ladder), and confiscation workbench.
     - North-East diesel generator & electrical distribution kiosk behind a weathered
       brick blast screen wall with visible armored raidpack:bunker_cable power feeds
       climbing cleanly to the road canopy and across to the guardhouse.
     - Sandbagged defensive firing positions facing South (with warming barrel) & North.
  4. Authentic 3D Soviet PO-2 Perimeter Fence (sovitwallbot + sovitwalltop +
     sfz_tiesiwang barbed wire + beveled stone_bricks piers):
     - Encloses South, East, West, and North defensive wings cleanly with a 9-block
       South Main Gate, 3-block East Pedestrian Patrol Gate, 3-block NW Tactical Breach,
       and wide 14-block North Svalka Highway mouth — preserving the natural East mound,
       SW slope, and all surrounding trees outside the compound.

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

# STRICT EDIT BOUNDARY — NEVER leave X[-4162..-4114], Z[2600..2650].
# NEVER touch svalka_spawn_south (-4067, 2611) or any Big Vehicle Cemetery vehicles.
EDIT_BOUNDS = (-4162, -4114, 67, 92, 2600, 2650)

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:pink_tulip", "minecraft:vine", "minecraft:snow",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand", "minecraft:soul_sand", "minecraft:packed_mud",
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
    "minecraft:red_mushroom_block",
    "minecraft:sandstone",
    "minecraft:cut_sandstone",
    "minecraft:smooth_sandstone",
    "minecraft:chiseled_sandstone",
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
    "minecraft:iron_bars", "minecraft:glass_pane", "minecraft:gray_stained_glass_pane",
    "minecraft:ladder", "minecraft:stone_button", "minecraft:polished_blackstone_button",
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


class SouthKppPlan:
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

    def glass_pane(self, x: int, y: int, z: int, axis: str, stained: bool = True):
        is_x = axis == "x"
        name = "gray_stained_glass_pane" if stained else "glass_pane"
        self.b(
            x, y, z, name,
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
                self.skipped_props.append({
                    "id": pid,
                    "pos": [x, py, z],
                    "why": f"no_ceiling:{self.cur_name(above)}@{above}",
                })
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
    # PHASE 1: SITE CLEARANCE & SURFACE GRADING (PRESERVE EAST MOUND,
    #          SW HILL, AND ALL TREES OUTSIDE COMPOUND!)
    # ------------------------------------------------------------------
    def clear_and_grade(self):
        # 1A. Clear ALL obsolete old KPP sandstone/mushroom boxes, old slabs, old fences,
        #     and old props inside the compound + road approaches, while leaving the
        #     natural East garbage berm (X >= -4120, Z <= 2629), SW hill (X <= -4156, Z >= 2647),
        #     and living trees outside the compound untouched!
        for x in range(EDIT_BOUNDS[0], EDIT_BOUNDS[1] + 1):
            for z in range(EDIT_BOUNDS[4], EDIT_BOUNDS[5] + 1):
                in_compound = -4156 <= x <= -4121 and 2605 <= z <= 2645
                in_south_apron = -4148 <= x <= -4126 and 2645 <= z <= 2650
                in_north_mouth = -4146 <= x <= -4124 and 2605 <= z <= 2612
                if not (in_compound or in_south_apron or in_north_mouth):
                    continue
                for y in range(73, 91):
                    pos = (x, y, z)
                    n = self.orig_name(pos)
                    if n in AIR:
                        continue
                    is_tree = n in TREE_BLOCKS or n == "minecraft:oak_fence"
                    is_soil_or_plant = n in SOIL | PLANTS
                    is_soil_frame = False
                    if n == FRAME:
                        be = self.view.entities.get(pos, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in SOIL:
                            is_soil_frame = True

                    # Preserve natural East mound skirt if it touches X=-4121, Z<=2609
                    if x >= -4121 and z <= 2609 and (is_soil_or_plant or is_soil_frame):
                        continue
                    # Preserve the lone oak tree at (-4150, 2601) canopy/branches if overhanging Z=2605
                    if is_tree and z <= 2606:
                        continue
                    self.b(x, y, z, "air")

        # 1B. Clean up any orphaned ZCraft collision_proxy inside EDIT_BOUNDS whose Origin was cleared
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

        # 1C. Solidify compound base pad at Y=72 (with footing down to Y=69 where needed)
        #     and replace stale yellow sand patches with realistic Zone concrete/asphalt/earth!
        for x in range(-4156, -4120):
            for z in range(2605, 2646):
                # Keep natural grass near NE mound margin (X=-4122..-4121, Z=2605..2610)
                if x >= -4123 and z <= 2610:
                    if self.orig_name((x, 72, z)) == "minecraft:sand":
                        self.b(x, 72, z, "grass_block")
                    continue
                for y in range(69, 72):
                    if self.cur_name((x, y, z)) in AIR | PLANTS:
                        self.b(x, y, z, "dirt" if y <= 70 else "stone")
                # Default interior compound base
                if -4155 <= x <= -4121 and 2611 <= z <= 2644:
                    self.b(x, 72, z, "stone")
                elif self.orig_name((x, 72, z)) == "minecraft:sand":
                    h = det_hash(x, z, 7)
                    self.b(x, 72, z, "coarse_dirt" if h < 0.50 else "grass_block")

        # 1D. Clean up any remaining stray old sand patches outside the compound inside EDIT_BOUNDS
        for x in range(-4156, -4118):
            for z in range(2603, 2648):
                if self.cur_name((x, 72, z)) == "minecraft:sand":
                    h = det_hash(x, z, 13)
                    self.b(x, 72, z, "coarse_dirt" if h < 0.45 else "grass_block")

    # ------------------------------------------------------------------
    # PHASE 2: HIGHWAY ROADBED, TIRE TRACKS, DRAINAGE GRATES & APRONS
    # ------------------------------------------------------------------
    def build_road_and_aprons(self):
        # 2A. Main Checkpoint Compound Surface (X=-4155..-4121, Z=2611..2644, Y=72)
        for x in range(-4155, -4120):
            for z in range(2611, 2645):
                h = det_hash(x, z, 29)
                in_highway = -4142 <= x <= -4134
                in_inspect_bay = -4132 <= x <= -4123 and 2619 <= z <= 2631
                in_gen_pad = -4132 <= x <= -4123 and 2612 <= z <= 2618
                in_se_nest = -4132 <= x <= -4122 and 2632 <= z <= 2643
                in_sw_yard = -4154 <= x <= -4143 and 2631 <= z <= 2643
                in_nw_mouth = -4154 <= x <= -4143 and 2611 <= z <= 2619

                if in_highway:
                    # Dual dark worn tire tracks along X=-4140 and X=-4136
                    if x in (-4140, -4136):
                        self.b(x, 72, z, "clay" if h < 0.68 else "netherrack")
                    elif x in (-4142, -4134):
                        # Concrete highway edge curbs
                        self.b(x, 72, z, "chiseled_stone_bricks" if h < 0.55 else "stone_bricks")
                    else:
                        self.b(x, 72, z, "smooth_stone" if h < 0.62 else ("cobblestone" if h < 0.84 else "stone"))
                elif in_inspect_bay:
                    # Oil-stained inspection bay concrete
                    self.b(x, 72, z, "clay" if h < 0.28 else ("smooth_stone" if h < 0.85 else "stone"))
                elif in_gen_pad:
                    self.b(x, 72, z, "smooth_stone" if h < 0.72 else "stone")
                elif in_se_nest:
                    # Worn earth & cracked slabs around SE sandbag nest & East patrol path
                    if 2632 <= z <= 2634:
                        # Clean trodden patrol footpath from East Gate (X=-4121) to roadway
                        self.b(x, 72, z, "cobblestone" if h < 0.45 else ("gravel" if h < 0.75 else "stone"))
                    else:
                        self.b(x, 72, z, "coarse_dirt" if h < 0.45 else ("cobblestone" if h < 0.78 else "stone"))
                elif in_sw_yard:
                    # Guard courtyard behind 2-story tower
                    if -4151 <= x <= -4148 and 2631 <= z <= 2636:
                        self.b(x, 72, z, "smooth_stone" if h < 0.75 else "cobblestone")
                    elif x == -4154 or z == 2643:
                        self.b(x, 72, z, "coarse_dirt" if h < 0.65 else "cobblestone")
                    else:
                        self.b(x, 72, z, "stone" if h < 0.70 else ("cobblestone" if h < 0.90 else "coarse_dirt"))
                elif in_nw_mouth:
                    # NW approach connecting seamlessly to existing Svalka cobblestone highway
                    self.b(x, 72, z, "cobblestone" if h < 0.42 else ("gravel" if h < 0.62 else "stone"))

        # 2B. Transverse heavy rusted drainage grates across the road under both canopy edges!
        #     (orange_concrete = heavy iron drainage grate in STALKER_X256)
        for gz in (2620, 2630):
            for x in range(-4141, -4134):
                self.b(x, 72, gz, "orange_concrete")

        # 2C. North Highway Tie-In (Z=2604..2610, merging cleanly into existing Svalka road)
        for z in range(2604, 2611):
            for x in range(-4145, -4132):
                h = det_hash(x, z, 37)
                if -4142 <= x <= -4134:
                    if x in (-4140, -4136):
                        self.b(x, 72, z, "clay" if h < 0.55 else "cobblestone")
                    else:
                        self.b(x, 72, z, "cobblestone" if h < 0.48 else ("stone" if h < 0.80 else "gravel"))
                else:
                    if z >= 2607 or h < 0.55:
                        self.b(x, 72, z, "gravel" if h < 0.50 else "coarse_dirt")

        # 2D. South Cordon Approach Apron (Z=2645..2650, X=-4147..-4127)
        #     Cracked weathered concrete slabs transitioning softly into trodden earth/grass!
        for z in range(2645, 2651):
            for x in range(-4147, -4126):
                h = det_hash(x, z, 43)
                # Main road lane curves very gently southeast toward open south grass approach
                shift = (z - 2645) // 3
                lane_x0 = -4142 + shift
                lane_x1 = -4134 + shift
                if lane_x0 <= x <= lane_x1:
                    if z <= 2648:
                        if x in (lane_x0 + 2, lane_x1 - 2):
                            self.b(x, 72, z, "clay" if h < 0.55 else "cobblestone")
                        else:
                            self.b(x, 72, z, "smooth_stone" if h < 0.45 else ("cobblestone" if h < 0.80 else "gravel"))
                    else:
                        # Feathered concrete-to-gravel/earth transition at Z=2649..2650
                        self.b(x, 72, z, "cobblestone" if h < 0.38 else ("gravel" if h < 0.72 else "coarse_dirt"))
                elif lane_x0 - 2 <= x <= lane_x1 + 2 and z <= 2648:
                    self.b(x, 72, z, "coarse_dirt" if h < 0.58 else ("gravel" if h < 0.80 else "grass_block"))
                elif z <= 2646 and -4146 <= x <= -4128:
                    self.b(x, 72, z, "coarse_dirt" if h < 0.45 else "grass_block")

        # 2E. East Patrol Gate Exterior Path Tie-In (X=-4120..-4116, Z=2632..2634)
        for x in range(-4120, -4115):
            for z in range(2632, 2635):
                h = det_hash(x, z, 51)
                if x <= -4118 or h < 0.60:
                    self.b(x, 72, z, "gravel" if h < 0.55 else "coarse_dirt")

    # ------------------------------------------------------------------
    # PHASE 3: FORTIFIED 2-STORY DUTY GUARDHOUSE & UPPER WATCH PILLBOX
    #          (X[-4155..-4144], Z[2620..2631], Y[72..90] — FOCAL TOWER!)
    # ------------------------------------------------------------------
    def build_guardhouse_and_pillbox(self):
        x0, x1 = -4155, -4145  # 1F exterior 11x11 (interior 9x9: X=-4154..-4146, Z=2621..2629)
        z0, z1 = 2620, 2630

        # 3A. 1F Interior Soviet Octagonal Tile & Concrete Floor (Y=72)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                h = det_hash(x, z, 61)
                if x0 < x < x1 and z0 < z < z1:
                    self.b(x, 72, z, "purpur_block" if h < 0.65 else ("smooth_stone" if h < 0.90 else "purpur_pillar"))
                else:
                    self.b(x, 72, z, "stone_bricks")

        # 3B. 1F Exterior Masonry Walls (Y=73..76) + Precast Concrete Pilasters + Battered Plinths
        pilaster_xs = {x0, -4151, -4148, x1}
        pilaster_zs = {z0, 2624, 2627, z1}
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_ew = x in (x0, x1)
                on_ns = z in (z0, z1)
                if not (on_ew or on_ns):
                    continue
                is_pilaster = (on_ew and z in pilaster_zs) or (on_ns and x in pilaster_xs)
                for y in range(73, 77):
                    if y == 73:
                        mat = "magenta_wool" if is_pilaster else "andesite"
                    elif is_pilaster:
                        mat = "gray_wool" if y == 75 else "stone_bricks"
                    else:
                        h = det_hash(x + y * 5, z, 71)
                        if h < 0.12:
                            mat = "cracked_stone_bricks"
                        elif h < 0.22:
                            mat = "granite"
                        else:
                            mat = "bricks"
                    self.b(x, y, z, mat)

        # 1F Interior bunker-green lower plaster accent on inner west/north rear wall where visible?
        # Keep walls 1-block thick solid masonry on exterior, with interior Soviet control panel & vent inserts:
        # Built-in Soviet radio/instrument console embedded flush in East-South interior corner wall (X=-4145, Z=2629)
        self.b(-4145, 74, 2629, "orange_glazed_terracotta", facing="west")
        # Built-in Soviet electrical breaker panel beside South door (X=-4147, Z=2630)
        self.b(-4147, 74, 2630, "light_gray_glazed_terracotta", facing="north")
        # High ventilation exhaust grilles on West & North walls (Y=76)
        self.b(-4155, 76, 2628, "dropper", facing="east", triggered="false")
        self.b(-4148, 76, 2620, "dropper", facing="south", triggered="false")

        # 3C. 45-degree Battered Concrete Plinth Skirts around 1F Exterior Perimeter
        #     (skips doorways & East canopy pier zone cleanly!)
        for z in range(z0, z1 + 1):
            self.collapsible((x0 - 1, 73, z), "stone_bricks", "up", up_depths_ew(2, 14))
        for x in range(x0, x1 + 1):
            self.collapsible((x, 73, z0 - 1), "stone_bricks", "up", up_depths_ns(2, 14))
            # South plinth skips South Yard Doorway (X=-4150..-4149)
            if x not in (-4150, -4149):
                self.collapsible((x, 73, z1 + 1), "stone_bricks", "up", up_depths_ns(14, 2))

        # 3D. 1F Doorways (2 blocks wide x 3 blocks tall, chamfered concrete lintels!)
        #     East Road-Inspection Door: X=-4145, Z=2622..2623 (steps directly under canopy!)
        self.fill(x1, x1, 73, 75, 2622, 2623, "air")
        self.collapsible((x1, 75, 2622), "stone_bricks", "down", down_depths_ns(12, 2))
        self.collapsible((x1, 75, 2623), "stone_bricks", "down", down_depths_ns(2, 12))
        self.b(x1, 76, 2622, "black_concrete")
        self.b(x1, 76, 2623, "black_concrete")
        #     South Yard Door: Z=2630, X=-4150..-4149
        self.fill(-4150, -4149, 73, 75, z1, z1, "air")
        self.collapsible((-4150, 75, z1), "stone_bricks", "down", down_depths_ew(12, 2))
        self.collapsible((-4149, 75, z1), "stone_bricks", "down", down_depths_ew(2, 12))
        self.b(-4150, 76, z1, "black_concrete")
        self.b(-4149, 76, z1, "black_concrete")

        # 3E. 1F Recessed Armored Observation Windows
        #     East Road-Control Window (X=-4145, Z=2625..2628, Y=74..75) overlooking boom barrier!
        for z in (2625, 2626, 2627, 2628):
            self.b(x1, 74, z, "stone_bricks")
            self.glass_pane(x1, 75, z, "z", stained=True)
            self.b(x1, 76, z, "stone_bricks")
        #     South Approach Window (Z=2630, X=-4153..-4152)
        for x in (-4153, -4152):
            self.b(x, 74, z1, "stone_bricks")
            self.glass_pane(x, 75, z1, "x", stained=True)
            self.b(x, 76, z1, "stone_bricks")
        #     North Road Window (Z=2620, X=-4149..-4147)
        for x in (-4149, -4148, -4147):
            self.b(x, 74, z0, "stone_bricks")
            self.glass_pane(x, 75, z0, "x", stained=True)
            self.b(x, 76, z0, "stone_bricks")

        # 3F. 1F Ceiling / 2F Floor Slab (Y=77) + Cantilevered Corbels on East (X=-4144) & South (Z=2631)!
        #     Matches concept art: monolithic concrete 2F pillbox juts 1 block out on sculpted corbels!
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                self.b(x, 77, z, "smooth_stone" if (x0 < x < x1 and z0 < z < z1) else "stone_bricks")

        # Sculpted FramedBlocks concrete corbels under East overhang (X=-4144, Z=2620..2630, Y=77)
        # and South overhang (Z=2631, X=-4155..-4145, Y=77) + SE corner corbel (-4144, 77, 2631)!
        for z in range(z0, z1 + 1):
            is_rib = z in (2620, 2622, 2624, 2626, 2628, 2630)
            self.collapsible((-4144, 77, z), "stone_bricks" if is_rib else "gray_wool", "down",
                             down_depths_ew(16, 6 if is_rib else 2))
        for x in range(x0, x1 + 1):
            is_rib = x in (-4155, -4153, -4151, -4149, -4147, -4145)
            self.collapsible((x, 77, 2631), "stone_bricks" if is_rib else "gray_wool", "down",
                             down_depths_ns(16, 6 if is_rib else 2))
        # SE corner chamfered corbel (-4144, 77, 2631)
        self.collapsible((-4144, 77, 2631), "stone_bricks", "down", (4, 16, 4, 4))

        # 3G. Walkable 2-Block-Wide Interior Concrete Staircase (1F Y=73 -> 2F Y=78!)
        #     Climbs South -> North along West interior wall (X=-4154..-4153, Z=2627..2623)
        #     Landing at bottom: Z=2628..2629 (Y=73); Landing at top: Z=2621..2622 (Y=78)!
        for i in range(5):
            sz = 2627 - i  # 2627, 2626, 2625, 2624, 2623
            sy = 73 + i    # 73, 74, 75, 76, 77
            for sx in (-4154, -4153):
                self.b(sx, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
                # Solid concrete stair stringer/backing underneath each step
                for fy in range(73, sy):
                    self.b(sx, fy, sz, "stone_bricks")
                # Clear generous headroom above every stair step through Y=77 deck!
                for hy in range(sy + 1, min(82, sy + 5)):
                    self.b(sx, hy, sz, "air")
        # Ensure stairwell cutout in Y=77 slab at X=-4154..-4153, Z=2624..2627 is clean air
        # (Z=2623, Y=77 holds the top step!)
        self.fill(-4154, -4153, 77, 77, 2624, 2627, "air")
        # 2F Steel Safety Railing around stairwell opening (Y=78)
        for z in (2623, 2624, 2625, 2626, 2627):
            self.iron_bar(-4152, 78, z, n=(z > 2623), s=(z < 2627), w=(z == 2627))
        self.iron_bar(-4153, 78, 2627, e=True, w=True)
        self.iron_bar(-4154, 78, 2627, e=True)

        # 3H. 2F Monolithic Reinforced-Concrete Observation & MG Pillbox
        #     Cantilevered footprint: X=-4155..-4144 (12 wide) x Z=2620..2631 (12 deep), Y=78..82!
        px0, px1 = -4155, -4144
        pz0, pz1 = 2620, 2631
        # Solid 2F walking deck along the cantilevered East & South 1-block rims (Y=78 parapet sits on top!)
        for z in range(pz0, pz1 + 1):
            self.b(px1, 78, z, "magenta_wool" if z in (pz0, pz1) else "stone_bricks")
        for x in range(px0, px1 + 1):
            self.b(x, 78, pz1, "magenta_wool" if x in (px0, px1) else "stone_bricks")

        # 2F Pillbox Walls (Y=78..81)
        for x in range(px0, px1 + 1):
            for z in range(pz0, pz1 + 1):
                on_ew = x in (px0, px1)
                on_ns = z in (pz0, pz1)
                if not (on_ew or on_ns):
                    continue
                is_corner = (x in (px0, px1)) and (z in (pz0, pz1))
                for y in range(78, 82):
                    if y == 78:
                        mat = "magenta_wool" if is_corner else "stone_bricks"
                    elif y == 79:
                        mat = "stone_bricks" if is_corner else "gray_wool"
                    elif y == 80:
                        mat = "stone_bricks" if is_corner else "quartz_block"
                    else:
                        # Y=81 thick concrete armor lintel band
                        mat = "stone_bricks" if is_corner else "gray_wool"
                    self.b(x, y, z, mat)

        # Recessed Panoramic Armored Firing Slits (Y=80 open embrasures + Y=79 sloped blast sills!)
        # 1) South Cordon Approach Embrasure (Z=2631, X=-4153..-4146; solid mullion pillar at X=-4150)
        for x in (-4153, -4152, -4151, -4149, -4148, -4147, -4146):
            self.b(x, 80, pz1, "air")
            # Sloped concrete firing sill at Y=79 angling downward outward (14/16 inside -> 10/16 outside)
            self.collapsible((x, 79, pz1), "stone_bricks", "up", up_depths_ns(15, 10))
            self.b(x, 81, pz1, "black_concrete")
        # 2) East Highway & Canopy Embrasure (X=-4144, Z=2622..2629; solid pillar at Z=2626)
        for z in (2622, 2623, 2624, 2625, 2627, 2628, 2629):
            self.b(px1, 80, z, "air")
            self.collapsible((px1, 79, z), "stone_bricks", "up", up_depths_ew(15, 10))
            self.b(px1, 81, z, "black_concrete")
        # 3) North Svalka Highway Embrasure (Z=2620, X=-4152..-4146; solid pillar at X=-4149)
        for x in (-4152, -4151, -4150, -4148, -4147, -4146):
            self.b(x, 80, pz0, "air")
            self.collapsible((x, 79, pz0), "stone_bricks", "up", up_depths_ns(10, 15))
            self.b(x, 81, pz0, "black_concrete")
        # 4) West Flank Observation Slit (X=-4155, Z=2623..2628; solid pillar at Z=2626)
        for z in (2623, 2624, 2625, 2627, 2628):
            self.b(px0, 80, z, "air")
            self.collapsible((px0, 79, z), "stone_bricks", "up", up_depths_ew(10, 15))
            self.b(px0, 81, z, "black_concrete")

        # 3I. Solid 2F Bunker Ceiling Deck (Y=82, full 16/16 so 2F deng_1 lamp mounts cleanly!)
        #     + Thick Beveled Sloped FramedBlocks Armored Concrete Roof Cap (Y=83..84)
        for x in range(px0, px1 + 1):
            for z in range(pz0, pz1 + 1):
                in_int = px0 < x < px1 and pz0 < z < pz1
                self.b(x, 82, z, "purple_glazed_terracotta" if in_int else "stone_bricks")

        # Beveled monolithic bunker roof cap at Y=83 (exact 0/16 continuous trapezoidal armor slope!)
        for x in range(px0, px1 + 1):
            for z in range(pz0, pz1 + 1):
                on_w = x == px0
                on_e = x == px1
                on_n = z == pz0
                on_s = z == pz1
                if not (on_w or on_e or on_n or on_s):
                    # Inner solid bunker roof slab at Y=83
                    self.b(x, 83, z, "stone_bricks" if (x + z) % 3 != 0 else "gray_wool")
                else:
                    # Exact 4-corner depths (NW, SW, SE, NE) for seamless 45-deg armored bunker eaves!
                    nw = 4 if (on_n or on_w) else 16
                    sw = 4 if (on_s or on_w) else 16
                    se = 4 if (on_s or on_e) else 16
                    ne = 4 if (on_n or on_e) else 16
                    self.collapsible((x, 83, z), "stone_bricks", "up", (nw, sw, se, ne))

        # Subtle raised concrete rooftop equipment plinth / drainage crown at Y=84
        for x in range(-4153, -4145):
            for z in range(2622, 2630):
                on_edge = x in (-4153, -4146) or z in (2622, 2629)
                self.collapsible((x, 84, z), "clay" if (x + z) % 4 == 0 else "smooth_stone", "up",
                                 (4, 4, 4, 4) if on_edge else (6, 6, 6, 6))

        # 3J. Rooftop Galvanized Steel Communications Antenna Mast (X=-4150, Z=2625, Y=84..90)
        self.b(-4150, 84, 2625, "black_concrete")
        for y in range(85, 91):
            self.post((-4150, y, 2625), "cyan_terracotta" if y < 89 else "iron_block", axis="y")
        # Dipole & directional cross-arms at Y=87 and Y=89
        for dx, dz, n, s, e, w in (
            (-1, 0, False, False, True, False),
            (1, 0, False, False, False, True),
            (0, -1, False, True, False, False),
            (0, 1, True, False, False, False),
        ):
            self.iron_bar(-4150 + dx, 87, 2625 + dz, n=n, s=s, e=e, w=w)
        self.iron_bar(-4151, 89, 2625, e=True)
        self.iron_bar(-4149, 89, 2625, w=True)
        # Diagonal guy-wire/brace feet on rooftop
        for gx, gz in ((-4151, 2625), (-4149, 2625), (-4150, 2624), (-4150, 2626)):
            self.iron_bar(gx, 85, gz, n=(gz > 2625), s=(gz < 2625), e=(gx < -4150), w=(gx > -4150))

        # 3K. Guardhouse & Pillbox Internal raidpack:bunker_cable Electrical Runs
        #     1F ceiling perforated tray under solid Y=77 deck from East wall to South breaker
        for z in range(2623, 2629):
            self.cable(-4146, 76, z, axis="z", mount="ceiling")
        self.cable(-4147, 76, 2629, axis="x", mount="ceiling")
        #     Vertical cable riser inside 1F beside South breaker box
        self.cable(-4147, 75, 2629, axis="y", mount="wall_south")
        #     2F vertical antenna coax feeder inside pillbox West-North corner down to radio station
        for y in range(79, 82):
            self.cable(-4154, y, 2621, axis="y", mount="wall_west")

    # ------------------------------------------------------------------
    # PHASE 4: MONUMENTAL CANTILEVERED BRUTALIST ROAD CANOPY & BOOM BARRIER
    #          (X[-4145..-4130], Z[2619..2631], Y[73..83])
    # ------------------------------------------------------------------
    def build_brutalist_road_canopy(self):
        # 4A. Four Massive Battered Reinforced-Concrete Canopy Piers
        #     West Pair: X=-4143 (Z=2621, 2629); East Pair: X=-4133 (Z=2621, 2629)
        #     Frames the 9-block-wide roadway (X=-4142..-4134) cleanly!
        for px in (-4143, -4133):
            for pz in (2621, 2629):
                for y in range(73, 80):
                    if y == 73:
                        mat = "magenta_wool"
                    elif y == 74:
                        # Iconic yellow-black military hazard band (emerald_ore in STALKER_X256!)
                        mat = "emerald_ore"
                    elif y == 75:
                        mat = "emerald_ore"
                    elif y == 79:
                        mat = "stone_bricks"
                    else:
                        mat = "gray_wool" if y % 2 == 0 else "stone_bricks"
                    self.b(px, y, pz, mat)
                # 45-deg battered concrete plinths on North & South faces of each pier
                # (keeps the central highway lane X=-4142..-4134 unobstructed!)
                if not (px == -4143 and pz == 2629):
                    # (-4143, 2630) holds the counterweight boom barrier pivot pedestal!
                    self.collapsible((px, 73, pz + 1), "stone_bricks", "up", up_depths_ns(14, 2))
                self.collapsible((px, 73, pz - 1), "stone_bricks", "up", up_depths_ns(2, 14))

        # 4B. Monolithic Haunched Concrete Transverse Girders & Open Dark Steel Web Trusses (Y=79)
        for gz in (2621, 2629):
            # Seamless 0/16 concrete haunches springing from piers (X=-4143 & X=-4133)
            self.collapsible((-4142, 79, gz), "stone_bricks", "down", down_depths_ew(16, 10))
            self.collapsible((-4134, 79, gz), "stone_bricks", "down", down_depths_ew(10, 16))
            for x in range(-4141, -4134):
                self.collapsible((x, 79, gz), "stone_bricks", "down", (10, 10, 10, 10))
            # Lower concrete haunch knee-brace at Y=78 right beside each pier
            self.collapsible((-4142, 78, gz), "stone_bricks", "down", down_depths_ew(12, 0))
            self.collapsible((-4134, 78, gz), "stone_bricks", "down", down_depths_ew(0, 12))

        # Exposed dark steel web truss bracing under canopy soffit at Z=2623 & Z=2627 (Y=79)
        for tz in (2623, 2627):
            for x in range(-4142, -4133):
                if x in (-4142, -4138, -4134):
                    self.collapsible((x, 79, tz), "black_concrete", "down", (6, 6, 6, 6))
                else:
                    self.iron_bar(x, 79, tz, e=(x < -4134), w=(x > -4142))

        # Longitudinal N-S edge tie beams along pier axes X=-4143 and X=-4133 (Y=79)
        for px in (-4143, -4133):
            for z in range(2622, 2629):
                self.collapsible((px, 79, z), "stone_bricks", "down", (10, 10, 10, 10))
            # Cantilevered N & S corbel brackets projecting under overhangs at Z=2620 & Z=2630
            self.collapsible((px, 79, 2620), "stone_bricks", "down", down_depths_ns(2, 16))
            self.collapsible((px, 79, 2630), "stone_bricks", "down", down_depths_ns(16, 2))

        # 4C. Solid Coffered Concrete Canopy Roof Deck (Y=80, X=-4143..-4132, Z=2620..2630)
        #     Full 16/16 concrete ceiling so all 4 overhead deng_1 lamps & ceiling cables mount solidly!
        for x in range(-4143, -4131):
            for z in range(2620, 2631):
                on_edge = x in (-4143, -4132) or z in (2620, 2630)
                self.b(x, 80, z, "stone_bricks" if on_edge else "purple_glazed_terracotta")

        # Sculpted Brutalist Cantilevered Underside Wings projecting East (X=-4131..-4130) & N/S (Z=2619, Z=2631)!
        # Matches the sweeping cantilevered concrete overhang of the concept art!
        for z in range(2620, 2631):
            self.collapsible((-4131, 80, z), "stone_bricks", "down", down_depths_ew(16, 8))
            self.collapsible((-4130, 80, z), "stone_bricks", "down", down_depths_ew(8, 2))
        for x in range(-4143, -4131):
            self.collapsible((x, 80, 2619), "stone_bricks", "down", down_depths_ns(4, 16))
            self.collapsible((x, 80, 2631), "stone_bricks", "down", down_depths_ns(16, 4))
        # East-North & East-South corner bevels on overhang
        self.collapsible((-4131, 80, 2619), "stone_bricks", "down", (16, 4, 2, 8))
        self.collapsible((-4131, 80, 2631), "stone_bricks", "down", (4, 16, 8, 2))

        # 4D. True Continuous Mono-Pitch Brutalist Canopy Cap (Y=81..82, exact 0/16 seamless slope!)
        #     Rises proudly from North (Z=2619, height=2/16 at Y=81) to South monumental visor
        #     overhang (Z=2631, height=12/16 at Y=82) — iconic Soviet highway KPP silhouette!
        for x in range(-4143, -4129):
            is_fascia_x = x in (-4143, -4130)
            for dz in range(0, 13):  # dz=0 -> Z=2619 (North low eave), dz=12 -> Z=2631 (South proud visor)
                z = 2619 + dz
                h_n = 2 + dz * 2
                h_s = 4 + dz * 2
                y_layer = 81 + (h_n // 16)
                d_n = h_n % 16
                d_s = h_s - (y_layer - 81) * 16
                is_fascia_z = z in (2619, 2631)
                if is_fascia_x or is_fascia_z:
                    mat = "stone_bricks"
                else:
                    mat = "gray_wool" if (x + z) % 4 != 0 else "clay"
                self.collapsible((x, y_layer, z), mat, "up", up_depths_ns(d_n, d_s))
                # Fill solid concrete wedge underneath upper layer (Y=81) when slope crosses into Y=82
                if y_layer == 82:
                    self.b(x, 81, z, "stone_bricks" if (is_fascia_x or is_fascia_z) else "smooth_stone")

        # 4E. Overhead Armored raidpack:bunker_cable Power Line across Canopy (ZERO chains!)
        #     Runs from East-North pier along canopy ceiling deck (-4134, Z=2622..2625)
        #     then straight across the roadway (-4142..-4134, Z=2625) between the concrete tie beams!
        for z in range(2622, 2625):
            self.cable(-4134, 79, z, axis="z", mount="ceiling")
        for x in range(-4142, -4133):
            self.cable(x, 79, 2625, axis="x", mount="ceiling")
        # Vertical armored feeder climbing the East-North pier (-4133, Z=2621) from Generator Kiosk!
        for y in range(76, 79):
            self.cable(-4132, y, 2621, axis="y", mount="wall_west")

        # 4F. Counterweight Steel Drop-Arm Boom Barrier («Шлагбаум», Z=2630, X=-4144..-4137)
        #     Heavy black/hazard steel pivot housing on SW canopy pier, raised red-white striped arm
        #     angled cleanly UP over the lane with full walkable clearance (Y=73..74 open X=-4141..-4134)!
        self.b(-4143, 73, 2630, "black_concrete")
        self.b(-4143, 74, 2630, "emerald_ore")
        # Counterweight tail box sticking west of pivot
        self.collapsible((-4144, 73, 2630), "redstone_ore", "up", (10, 10, 10, 10))
        # Slender raised boom arm rising West -> East cleanly above pedestrian headroom
        self.collapsible((-4142, 74, 2630), "bricks", "up", up_depths_ew(4, 12))
        self.collapsible((-4141, 75, 2630), "white_concrete", "up", up_depths_ew(2, 10))
        self.collapsible((-4140, 75, 2630), "bricks", "up", up_depths_ew(10, 16))
        self.collapsible((-4139, 76, 2630), "white_concrete", "up", up_depths_ew(2, 10))
        self.collapsible((-4138, 76, 2630), "bricks", "up", up_depths_ew(10, 16))
        self.collapsible((-4137, 77, 2630), "white_concrete", "up", up_depths_ew(2, 8))
        self.stats["boom_barriers"] += 1

    # ------------------------------------------------------------------
    # PHASE 5: EAST COVERED VEHICLE INSPECTION BAY, RECESSED PIT &
    #          DIESEL GENERATOR / ELECTRICAL DISTRIBUTION KIOSK
    #          (X[-4132..-4123], Z[2612..2631] — 2 BLOCKS CLEAR OF FENCE!)
    # ------------------------------------------------------------------
    def build_inspection_bay_and_generator(self):
        # 5A. Inspection Bay Columns along East edge (X=-4123, Z=2620, 2626, 2631)
        #     Stays 2 FULL blocks clear of East PO-2 perimeter fence at X=-4121!
        for cz in (2620, 2626, 2631):
            for y in range(73, 77):
                self.b(-4123, y, cz, "magenta_wool" if y == 73 else ("stone_bricks" if y == 76 else "gray_wool"))
            self.collapsible((-4122, 73, cz), "stone_bricks", "up", up_depths_ew(12, 2))
        # West support column on Z=2620 / Z=2631 aligning with East Canopy piers
        for cz in (2620, 2631):
            for y in range(73, 78):
                if self.cur_name((-4132, y, cz)) in AIR:
                    self.b(-4132, y, cz, "magenta_wool" if y == 73 else "stone_bricks")

        # Exposed steel purlin rafters (E-W at Z=2620, 2626, 2631; N-S along X=-4123 & X=-4132)
        for rz in (2620, 2626, 2631):
            for x in range(-4131, -4123):
                self.collapsible((x, 77, rz), "black_concrete", "down", (5, 5, 5, 5))
        for z in range(2621, 2631):
            if z != 2626:
                self.collapsible((-4123, 76, z), "black_concrete", "down", (5, 5, 5, 5))
                self.collapsible((-4132, 77, z), "black_concrete", "down", (5, 5, 5, 5))

        # 5B. Continuous Mono-Pitch FramedBlocks Corrugated Sheet-Metal Roof over Inspection Bay
        #     X=-4132..-4123 (10 blocks), Z=2619..2631 — exact 2/16 per block slope draining East!
        for z in range(2619, 2632):
            for dx in range(0, 10):  # dx=0 -> X=-4123 (East low eave), dx=9 -> X=-4132 (West high edge)
                x = -4123 - dx
                h_e = 2 + dx * 2
                h_w = 4 + dx * 2
                y_layer = 77 + (h_e // 16)
                d_e = h_e % 16
                d_w = h_w - (y_layer - 77) * 16
                mat = "nether_bricks" if (dx + z) % 4 != 0 else "cyan_concrete"
                self.collapsible((x, y_layer, z), mat, "up", up_depths_ew(d_w, d_e))
                if d_e < 4 and y_layer > 77:
                    self.collapsible((x, y_layer - 1, z), "black_concrete", "down",
                                     down_depths_ew(4 - d_e, 6 - d_e))

        # 5C. Recessed Concrete Vehicle Undercarriage Inspection Pit («Смотровая яма»)
        #     X=-4130..-4126, Z=2622..2629, Y=69..72!
        #     Solid concrete tub walls & floor Y=69..72
        self.fill(-4130, -4126, 69, 72, 2621, 2630, "smooth_stone")
        # Carve pit trench: X=-4129..-4127 (3 wide), Z=2622..2628 (7 long), Y=70..72
        self.fill(-4129, -4127, 70, 72, 2622, 2628, "air")
        # Central rusted drainage grate strip (orange_concrete) & oil-stained concrete floor at Y=69
        for z in range(2622, 2629):
            self.b(-4128, 69, z, "orange_concrete")
            self.b(-4129, 69, z, "clay")
            self.b(-4127, 69, z, "clay")
        # Iconic yellow-black safety curbs (emerald_ore) along both long edges of the pit at Y=72!
        for z in range(2622, 2629):
            self.b(-4130, 72, z, "emerald_ore")
            self.b(-4126, 72, z, "emerald_ore")
        # Walkable concrete staircase descending North -> South at X=-4128, Z=2622..2624
        for step in range(3):
            sz = 2622 + step
            sy = 72 - step
            self.b(-4128, sy, sz, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            for fy in range(69, sy):
                self.b(-4128, fy, sz, "smooth_stone")
        # Steel exit ladder at South end of pit (X=-4128, Z=2628, Y=70..72) backed by solid Z=2629 wall!
        for y in range(70, 73):
            self.b(-4128, y, 2628, "ladder", facing="north", waterlogged="false")

        # 5D. Weathered Red-Brick Blast Screen Wall separating Highway from Generator Kiosk
        #     (X=-4133, Z=2613..2619, Y=73..75 with authentic weathered brick chip in middle — matches concept art!)
        for z in range(2613, 2620):
            top_y = 74 if z in (2615, 2616) else 75
            for y in range(73, top_y + 1):
                if y == 73:
                    mat = "andesite"
                else:
                    h = det_hash(z, y, 83)
                    mat = "cracked_stone_bricks" if h < 0.25 else "bricks"
                self.b(-4133, y, z, mat)
            if top_y == 75:
                self.collapsible((-4133, 76, z), "stone_bricks", "up", (3, 3, 3, 3))
        # Short concrete corner post at (-4133, 73..75, 2612)
        for y in range(73, 76):
            self.b(-4133, y, 2612, "stone_bricks")

        # 5E. Diesel Generator & Electrical Distribution Kiosk Rain Hood (X=-4132..-4124, Z=2612..2618)
        #     Two slender grounded steel/concrete rear posts at X=-4124 (Z=2613, 2618)
        for pz in (2613, 2618):
            for y in range(73, 76):
                self.post((-4124, y, pz), "black_concrete", axis="y")
        # Mono-pitch corrugated tin roof over generator & switchgear (Y=76..77, draining cleanly East!)
        for z in range(2613, 2619):
            for dx in range(0, 9):  # dx=0 -> X=-4124 (low East), dx=8 -> X=-4132 (high West)
                x = -4124 - dx
                h_e = 2 + dx * 2
                h_w = 4 + dx * 2
                y_layer = 76 + (h_e // 16)
                d_e = h_e % 16
                d_w = h_w - (y_layer - 76) * 16
                mat = "cyan_terracotta" if (dx + z) % 3 == 0 else "nether_bricks"
                self.collapsible((x, y_layer, z), mat, "up", up_depths_ew(d_w, d_e))
        # Armored raidpack:bunker_cable mounted cleanly to brick blast wall (X=-4133, Y=75) & bay column!
        for z in (2617, 2618, 2619):
            self.cable(-4132, 75, z, axis="z", mount="wall_west")
        self.cable(-4132, 76, 2619, axis="y", mount="wall_south")

    # ------------------------------------------------------------------
    # PHASE 6: SOUTH GATE PIERS, SANDBAG DEFENSIVE POSITIONS &
    #          VOLUMETRIC 3D SOVIET PO-2 PERIMETER FENCE
    # ------------------------------------------------------------------
    def build_gate_sandbags_and_fence(self):
        # 6A. Battered South Main Gate Piers at (-4143, 2644) and (-4133, 2644)
        #     Flanking the 9-block-wide South Highway Entry (X=-4142..-4134)!
        for gx in (-4143, -4133):
            for y in range(73, 77):
                mat = "magenta_wool" if y == 73 else ("emerald_ore" if y == 74 else "stone_bricks")
                self.b(gx, y, 2644, mat)
            self.collapsible((gx, 77, 2644), "stone_bricks", "up", (4, 4, 4, 4))
            # 45-deg battered plinth skirts on North & South faces of each gate pier
            self.collapsible((gx, 73, 2645), "stone_bricks", "up", up_depths_ns(14, 2))
            self.collapsible((gx, 73, 2643), "stone_bricks", "up", up_depths_ns(2, 14))

        # Low hazard-striped concrete bollard pier blocks marking the South Chicane mouth (Z=2646)
        for bx in (-4143, -4133):
            self.b(bx, 73, 2646, "emerald_ore")
            self.collapsible((bx, 74, 2646), "stone_bricks", "up", (4, 4, 4, 4))

        # 6B. Tactical Sandbag Defensive Firing Positions (sponge = sandbags in STALKER_X256!)
        #     1) South-East Firing Position watching South Gate & East Approach (X=-4131..-4127, Z=2639..2641)
        for sx, sz in ((-4131, 2640), (-4131, 2641), (-4130, 2641), (-4129, 2641), (-4128, 2641)):
            self.b(sx, 73, sz, "sponge")
        self.collapsible((-4131, 74, 2641), "sponge", "up", (9, 9, 9, 9))
        self.collapsible((-4130, 74, 2641), "sponge", "up", (7, 7, 7, 7))
        self.collapsible((-4129, 74, 2641), "sponge", "up", (5, 5, 5, 5))

        #     2) North-West Firing Position guarding the North Svalka Highway entry (X=-4149..-4145, Z=2614..2616)
        for sx, sz in ((-4148, 2614), (-4147, 2614), (-4146, 2614), (-4145, 2614), (-4145, 2615)):
            self.b(sx, 73, sz, "sponge")
        self.collapsible((-4147, 74, 2614), "sponge", "up", (8, 8, 8, 8))
        self.collapsible((-4146, 74, 2614), "sponge", "up", (10, 10, 10, 10))
        self.collapsible((-4145, 74, 2614), "sponge", "up", (6, 6, 6, 6))

        # 6C. Authentic 3D Soviet PO-2 Perimeter Fence (sovitwallbot + sovitwalltop + sfz_tiesiwang)
        #     Encloses South (Z=2644), East (X=-4121), West (X=-4155), and North defensive wings (Z=2611)!
        east_patrol_gate = {(-4121, z) for z in range(2632, 2635)}  # 3-block East Pedestrian Patrol Gate
        nw_breach = {(-4155, z) for z in range(2614, 2617)}         # 3-block NW Tactical Breach

        # Segment format: (facing, ordered list of (x, z), skipped gap cells)
        segments: list[tuple[str, list[tuple[int, int]], set[tuple[int, int]]]] = [
            # South-West wall (X=-4155..-4144 at Z=2644, plugs cleanly into West Gate Pier -4143!)
            ("south", [(x, 2644) for x in range(-4155, -4143)], set()),
            # South-East wall (X=-4132..-4121 at Z=2644, plugs cleanly from East Gate Pier -4133!)
            ("south", [(x, 2644) for x in range(-4132, -4120)], set()),
            # East perimeter wall (X=-4121, Z=2611..2644, with 3-block patrol gate at Z=2632..2634)
            ("east", [(-4121, z) for z in range(2611, 2645)], east_patrol_gate),
            # West-South perimeter wall (X=-4155, Z=2632..2644, ties cleanly into Guardhouse SW corner!)
            ("west", [(-4155, z) for z in range(2632, 2645)], set()),
            # West-North wing wall (X=-4155, Z=2611..2618, with 3-block tactical breach at Z=2614..2616)
            ("west", [(-4155, z) for z in range(2611, 2619)], nw_breach),
            # North-West defensive wing (Z=2611, X=-4155..-4147)
            ("north", [(x, 2611) for x in range(-4155, -4146)], set()),
            # North-East defensive wing enclosing generator yard (Z=2611, X=-4132..-4121)
            ("north", [(x, 2611) for x in range(-4132, -4120)], set()),
        ]

        points: dict[tuple[int, int], str] = {}
        piers: set[tuple[int, int]] = set()
        for facing, pts, skip in segments:
            n = len(pts)
            for idx, pt in enumerate(pts):
                if pt in skip:
                    continue
                if pt in points:
                    piers.add(pt)
                else:
                    points[pt] = facing
                is_end = idx == 0 or idx == n - 1
                prev_skip = idx > 0 and pts[idx - 1] in skip
                next_skip = idx < n - 1 and pts[idx + 1] in skip
                if is_end or prev_skip or next_skip:
                    piers.add(pt)

        # Let panels adjacent to battered South Gate Piers (-4143, -4133) plug flush without double piers!
        piers.discard((-4144, 2644))
        piers.discard((-4132, 2644))
        # Intermediate structural concrete piers along long East wall for visual rhythm
        piers.add((-4121, 2621))
        piers.add((-4155, 2638))

        for (x, z), facing in sorted(points.items()):
            self.b(x, 72, z, "chiseled_stone_bricks")
            if (x, z) in piers:
                for y in (73, 74, 75):
                    self.b(x, y, z, "stone_bricks")
                self.collapsible((x, 76, z), "stone_bricks", "up", (3, 3, 3, 3))
                self.stats["fence_piers"] += 1
            else:
                self.b(x, 73, z, "zcraft_decorations:sovitwallbot", facing=facing)
                self.b(x, 74, z, "zcraft_decorations:sovitwallbot", facing=facing)
                self.b(x, 75, z, "zcraft_decorations:sovitwalltop", facing=facing)
                self.stats["sovitwall_columns"] += 1
                # Longitudinal 3D concertina barbed wire + collision_proxy ONLY when Y=76..77 are air!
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

        # Crumbled concrete edge rubble on NW tactical breach ONLY (center walk-through Z=2615 stays clear!)
        for bx, bz in nw_breach:
            self.b(bx, 72, bz, "cobblestone")
        self.collapsible((-4155, 73, 2614), "cobblestone", "up", (4, 2, 5, 3))

    # ------------------------------------------------------------------
    # PHASE 7: ROLE-LINKED ZCRAFT INTERIORS, CHECKPOINT HARDWARE & CLUTTER
    #          (51 grounded props, clear walkable aisles, props_skipped == 0!)
    # ------------------------------------------------------------------
    def dress_props(self):
        props: list[tuple[str, int, int, int, str, str, str, bool]] = [
            # === A. 1F GUARDHOUSE DUTY & INSPECTION ROOM (12 props) ===
            ("sfz_zhuozi_5", -4147, 73, 2627, "east", "guardhouse_1f", "duty pass-control desk beside road inspection window", False),
            ("sfz_dengzi", -4148, 73, 2626, "east", "guardhouse_1f", "duty officer stool facing inspection desk", False),
            ("sfz_laoshishouyinji", -4146, 73, 2628, "north", "guardhouse_1f", "checkpoint field radio beside console corner", False),
            ("sfz_qiangjiazi", -4151, 73, 2621, "south", "guardhouse_1f", "checkpoint rifle rack along north wall", False),
            ("sfz_qiangguizi", -4147, 73, 2621, "south", "guardhouse_1f", "armored weapon locker beside rifle rack", False),
            ("sfz_wenjiangui", -4154, 73, 2629, "east", "guardhouse_1f", "pass & vehicle manifest filing cabinet in SW corner", False),
            ("tie_gui_1", -4152, 73, 2629, "north", "guardhouse_1f", "guard shift gear locker against south wall", False),
            ("sfz_csdanyaoxiang", -4149, 73, 2621, "south", "guardhouse_1f", "ready checkpoint ammunition crate beside weapon rack", False),
            ("sfz_sanluodebaozhi", -4149, 73, 2628, "south", "guardhouse_1f", "scattered pass manifests & newspapers near desk", False),
            ("sfz_laji_4", -4151, 73, 2625, "east", "guardhouse_1f", "floor paper & packaging clutter near stair stringer", False),
            ("deng_1", -4149, 76, 2623, "north", "guardhouse_1f", "1F ceiling fluorescent fixture under solid Y=77 deck", True),
            ("deng_1", -4149, 76, 2627, "north", "guardhouse_1f", "1F ceiling fluorescent fixture under solid Y=77 deck", True),

            # === B. 2F REINFORCED-CONCRETE OBSERVATION & MG PILLBOX (9 props) ===
            ("sfz_m_2hmg", -4147, 78, 2630, "south", "pillbox_2f", "heavy mounted MG covering South Cordon approach embrasure", False),
            ("sfz_csdanyaoxiang", -4146, 78, 2628, "west", "pillbox_2f", "ready MG ammunition box beside gunner", False),
            ("sfz_csmuxiang", -4146, 78, 2622, "south", "pillbox_2f", "reserve ammunition crate in NE pillbox corner", False),
            ("guang_bo_2", -4153, 78, 2629, "north", "pillbox_2f", "watch tower military radio transceiver against south-west wall", False),
            ("sfz_dengzi", -4150, 78, 2628, "south", "pillbox_2f", "spotter stool facing south observation slit", False),
            ("sfz_xiaowenjiangui", -4151, 78, 2621, "south", "pillbox_2f", "spotter log & codebook cabinet by stair landing", False),
            ("sfz_laji", -4148, 78, 2625, "south", "pillbox_2f", "floor debris & ration wrappings in pillbox", False),
            ("sfz_shuipinglaji", -4151, 78, 2629, "north", "pillbox_2f", "discarded bottle beside spotter position", False),
            ("deng_1", -4149, 81, 2625, "north", "pillbox_2f", "2F pillbox ceiling fluorescent fixture under solid Y=82 roof", True),

            # === C. BRUTALIST ROAD CANOPY OVERHEAD & SIGNAGE (6 props) ===
            ("deng_1", -4140, 79, 2624, "north", "road_canopy", "canopy west-north fluorescent fixture under solid Y=80 deck", True),
            ("deng_1", -4136, 79, 2624, "north", "road_canopy", "canopy east-north fluorescent fixture under solid Y=80 deck", True),
            ("deng_1", -4140, 79, 2626, "north", "road_canopy", "canopy west-south fluorescent fixture under solid Y=80 deck", True),
            ("deng_1", -4136, 79, 2626, "north", "road_canopy", "canopy east-south fluorescent fixture under solid Y=80 deck", True),
            ("sfz_stopbiaozhi", -4132, 73, 2646, "south", "road_canopy", "checkpoint STOP warning sign facing South Cordon approach", False),
            ("sfz_biaozhi", -4144, 73, 2612, "north", "road_canopy", "Zone checkpoint perimeter warning sign facing North Svalka road", False),

            # === D. EAST COVERED VEHICLE INSPECTION BAY & RECESSED PIT (9 props) ===
            ("sfz_lantugongjutai", -4124, 73, 2624, "west", "inspection_bay", "vehicle search & confiscation workbench against east edge", False),
            ("sfz_gongjuxiang", -4125, 73, 2627, "west", "inspection_bay", "inspection toolbox beside undercarriage pit", False),
            ("sfz_peijianxiang", -4124, 73, 2628, "west", "inspection_bay", "seized parts case stacked under inspection bay roof", False),
            ("wu_zi_xiang_5", -4124, 73, 2629, "west", "inspection_bay", "confiscated black hard equipment case under bay", False),
            ("sfz_luntai", -4124, 73, 2621, "west", "inspection_bay", "spare checkpoint truck tire standing by north bay column", False),
            ("sfz_luntai_2", -4125, 73, 2621, "south", "inspection_bay", "flat worn tire beside upright spare", False),
            ("sfz_laji_3", -4125, 73, 2625, "west", "inspection_bay", "oily rags & inspection waste beside search bench", False),
            ("sfz_laji", -4127, 70, 2626, "north", "inspection_bay", "oil & scrap debris inside recessed vehicle inspection pit", False),
            ("sfz_laji_5", -4131, 73, 2625, "east", "inspection_bay", "sweepings beside west pit safety curb", False),

            # === E. DIESEL GENERATOR & ELECTRICAL DISTRIBUTION KIOSK (6 props) ===
            ("sfz_fadianji", -4127, 73, 2615, "south", "generator_kiosk", "checkpoint diesel generator behind brick blast screen", False),
            ("dian_xiang_8", -4131, 73, 2613, "south", "generator_kiosk", "main electrical distribution switchgear rack", False),
            ("dian_xiang_5", -4132, 73, 2617, "east", "generator_kiosk", "canopy & barrier power breaker cabinet under cable riser", False),
            ("sfz_youtong", -4125, 73, 2613, "west", "generator_kiosk", "diesel fuel drum serving checkpoint generator", False),
            ("sfz_dishangdeqiyoutong", -4126, 73, 2617, "north", "generator_kiosk", "red diesel jerrycan beside generator", False),
            ("sfz_dianping", -4129, 73, 2613, "south", "generator_kiosk", "backup starter battery next to switchgear", False),

            # === F. CHICANE ROADBLOCKS, SANDBAG NESTS, SW YARD & BREACH (12 props) ===
            ("lu_zhang_2", -4146, 73, 2646, "south", "south_chicane", "wide concrete Jersey barrier flanking South Gate west", False),
            ("lu_zhang_2", -4129, 73, 2646, "south", "south_chicane", "wide concrete Jersey barrier flanking South Gate east", False),
            ("sfz_shitouluzhang", -4141, 73, 2646, "south", "south_chicane", "staggered west anti-vehicle chicane block at South approach", False),
            ("sfz_shitouluzhang", -4135, 73, 2641, "south", "south_chicane", "staggered east anti-vehicle chicane block inside South Gate", False),
            ("sfz_luzhang", -4141, 73, 2613, "north", "north_chicane", "north roadway checkpoint barrier", False),
            ("sfz_sha_qiang", -4126, 73, 2641, "south", "se_firing_nest", "heavy sandbag wall extending SE firing nest", False),
            ("sfz_ranhaodetietong", -4129, 73, 2639, "west", "se_firing_nest", "charred steel warming barrel behind SE sandbags", False),
            ("sfz_dishangguantou_1", -4127, 73, 2639, "west", "se_firing_nest", "empty ration tins by SE guard warming barrel", False),
            ("sfz_xiao_sha_qiang", -4149, 73, 2615, "north", "nw_firing_nest", "low sandbag cover at NW guard nest", False),
            ("sfz_wuqimuxiang", -4153, 73, 2636, "east", "sw_yard", "reserve military supply crate against SW PO-2 fence", False),
            ("sfz_lajitong", -4153, 73, 2641, "east", "sw_yard", "checkpoint waste bin tucked in SW yard corner", False),
            ("sfz_yiduizhuantou", -4153, 73, 2616, "east", "nw_breach", "collapsed concrete masonry rubble beside NW tactical breach", False),
        ]

        for pid, x, py, z, facing, area, role, ceiling in props:
            self.place_prop(pid, x, py, z, facing, area=area, role=role, ceiling=ceiling)

    # ------------------------------------------------------------------
    # PHASE 8: STATIC SAFETY, GROUNDING, CEILING & WALKABILITY VALIDATION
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

        # 3. Verify static walkability (conservative 1x2 player BFS) from South Cordon Approach
        #    through the chicane, boom barrier, canopy, 1F guardhouse, 2F pillbox, inspection pit,
        #    generator kiosk, SE nest, East patrol gate, NW breach, and North Svalka highway!
        low_debris_ids = {
            "sfz_laji", "sfz_laji_3", "sfz_laji_4", "sfz_laji_5",
            "sfz_sanluodebaozhi", "sfz_shuipinglaji", "sfz_dishangguantou_1",
            "sfz_dishangsanluodezhuantou",
        }

        def walkable_air(pos: tuple[int, int, int]) -> bool:
            n = self.cur_name(pos)
            if n in AIR | PLANTS:
                return True
            if n in ("minecraft:ladder", "minecraft:stone_button", "minecraft:polished_blackstone_button"):
                return True
            if n == "raidpack:bunker_cable":
                return True
            if n.startswith("zcraft_decorations:"):
                pid = n.split(":", 1)[1]
                if pid in low_debris_ids:
                    return True
            return False

        def standable(pos: tuple[int, int, int]) -> bool:
            x, y, z = pos
            if not (-4156 <= x <= -4118 and 69 <= y <= 82 and 2604 <= z <= 2650):
                return False
            below_n = self.cur_name((x, y - 1, z))
            if below_n in AIR | PLANTS:
                return False
            if not walkable_air((x, y, z)) or not walkable_air((x, y + 1, z)):
                return False
            return True

        start = (-4137, 73, 2649)
        assert standable(start), f"Start on South Cordon Approach not standable: {start}"
        seen = {start}
        q = deque([start])
        while q:
            x, y, z = q.popleft()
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
            "south_gate_chicane": (-4138, 73, 2644),
            "under_boom_barrier": (-4138, 73, 2630),
            "under_brutalist_canopy": (-4138, 73, 2625),
            "north_svalka_highway": (-4138, 73, 2606),
            "guardhouse_1f_duty_room": (-4149, 73, 2625),
            "pillbox_2f_landing": (-4153, 78, 2622),
            "pillbox_2f_mg_post": (-4147, 78, 2627),
            "inspection_bay_apron": (-4128, 73, 2620),
            "inspection_pit_bottom": (-4128, 70, 2626),
            "generator_kiosk_access": (-4129, 73, 2616),
            "se_sandbag_firing_nest": (-4129, 73, 2637),
            "east_pedestrian_patrol_gate": (-4121, 73, 2633),
            "sw_guard_yard": (-4149, 73, 2636),
            "nw_tactical_breach": (-4155, 73, 2615),
        }
        for label, tgt in targets.items():
            assert tgt in seen, f"Unreachable target {label} at {tgt}!"

        self.stats["reachable_stand_cells"] = len(seen)
        self.stats["verified_targets"] = len(targets)

    def build(self):
        self.clear_and_grade()
        self.build_road_and_aprons()
        self.build_guardhouse_and_pillbox()
        self.build_brutalist_road_canopy()
        self.build_inspection_bay_and_generator()
        self.build_gate_sandbags_and_fence()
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
            plan = SouthKppPlan(view).build()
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
                "location": "Южный КПП (Блокпост «Юг» — ворота Свалки / South KPP Checkpoint)",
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
            with tempfile.TemporaryDirectory(prefix="svalka-south-kpp-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-south-kpp-rebuild-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".southkpp-", suffix=".tmp", dir=p.parent)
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
