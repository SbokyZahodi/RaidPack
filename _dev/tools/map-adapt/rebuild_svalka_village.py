"""Full architectural rebuild of Центральная деревушка (Хутор на Свалке / Central Village)
on Svalka in saves/projecty-world.

Concept -> Concept Art -> Non-Cubic FramedBlocks + raidpack:bunker_cable Rebuild:
  1. NW Lot — Old Rural Post Office / Village Storefront («Сельпо / Почта»,
     X[-3993..-3975], Z[2239..2251]):
     - Weathered peeling white-plaster (light_gray_terracotta / white_concrete)
       revealing exposed Soviet red-brick masonry (bricks / cracked_stone_bricks)
       over a battered stone/andesite plinth.
     - Recessed shopfront display windows with rusted iron_bars grilles & broken
       glass_pane shards, concrete entry steps, and a cantilevered sloped
       FramedBlocks corrugated metal porch awning on slim steel posts.
     - Continuous watertight pitched dark-metal FramedBlocks gable roof (E-W ridge,
       exact 0/16 seam slope) with brick chimney stack, sealed brick-and-plaster
       gable triangles, and a localized collapsed NW corner eave exposing spruce_wood
       purlin ends.
     - Interior trading hall (sales counter, grocery shelving, parcels, newspapers)
       + back post-office room (postmaster desk, records cabinet, safe, briefcase)
       + continuous raidpack:bunker_cable wall harness (ZERO minecraft:chain).
  2. NE Lot — Half-Collapsed Timber-and-Brick Cottage («Разрушенная хата с печью»,
     X[-3968..-3956], Z[2229..2238]):
     - Seamlessly joins the untouched eastern bay (X=-3955..-3953) at X=-3956 with
       exact 0/16 roof-slope continuity (nether_bricks pitched roof, light_gray_wool
       upper plaster, spruce_planks floor).
     - Dramatic Chernobyl-style collapse across the western two-thirds exposing dark
       spruce_wood roof rafters & ridge beam, fallen diagonal roof timbers, crumbled
       red/ochre brick walls, weathered timber West gable, and a towering surviving
       whitewashed-and-red-brick Russian stove (Русская печь + chimney to Y=87).
  3. SW Lot — Fortified Stalker-Occupied Farmhouse & Covered Porch
     («Укреплённая хата сталкеров», X[-4000..-3982], Z[2268..2280]):
     - Weathered brick-and-timber village farmhouse whose South pitched FramedBlocks
       shingle roof (birch_planks) seamlessly meets the untouched eave at Z=2281, Y=82
       with exact 0/16 continuity, crowned by 100% sealed watertight timber gables
       and a small brick stove chimney.
     - Timber-pillared front veranda porch along the North road-facing facade with
       sloped FramedBlocks corrugated lean-to roof, sandbag breastworks (sponge +
       sfz_xiao_sha_qiang), and plank defensive window shuttering.
     - Warm lived-in stalker shelter interior (bunks, stove, planning table, vintage
       radio, backpacks, gear crates, rations — ZERO vanilla light blocks!) plus an
       attached sloped-roof backyard woodshed on the East wall.
  4. SE Lot — Collapsed Rural Barn, Stone Village Well-House & Rusted Rural Yard
     («Сарай, колодец и хоздвор», X[-3976..-3957], Z[2261..2276]):
     - Low stone-lower / timber-gable barn oriented on a North-South ridge (distinct
       roof axis!) with a 5-block-wide open double barn doorway, half-open plank door
       leaves, walkable elevated timber hayloft ledge (ladder access), upper loft
       hatch + hoist beam, and a localized SE roof collapse exposing spruce_wood rafters.
     - Rustic stone village well-house (deep water shaft, spruce_wood posts & windlass
       axle, pitched FramedBlocks hood) anchoring the open yard between road and barn.
     - Weathered wooden picket/wattle fences (spruce_fence + spruce_wood posts) framing
       overgrown vegetable-garden furrows, rustic outhouse, rusted oil drums, logs,
       spare tires, pallets, and natural lived-in village clutter.
  5. Central East-West Village Road (Z[2252..2260]):
     - Preserved 100% open, level (Y=77), and smoothly patched across X[-4006..-3956]
       with worn cobblestone, gravel, and packed-earth wheel ruts, preserving the
       existing NW wooded hillside and perimeter living trees untouched.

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

# STRICT EDIT BOUNDARY — NEVER cross X >= -3955 or Z >= 2281 (Trampoline Rocks is right SE!).
EDIT_BOUNDS = (-4006, -3956, 73, 92, 2224, 2280)

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine", "minecraft:snow", "minecraft:oak_sapling",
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
    "minecraft:iron_trapdoor", "minecraft:spruce_trapdoor", "minecraft:oak_trapdoor",
    "minecraft:water", "minecraft:lava",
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


class VillagePlan:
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

    def spruce_fence(self, x: int, y: int, z: int, n=False, s=False, e=False, w=False):
        self.b(
            x, y, z, "spruce_fence",
            north=str(n).lower(),
            south=str(s).lower(),
            east=str(e).lower(),
            west=str(w).lower(),
            waterlogged="false",
        )

    def spruce_wood(self, x: int, y: int, z: int, axis: str = "y"):
        self.b(x, y, z, "spruce_wood", axis=axis)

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
    # PHASE 1: SURGICAL CLEARANCE OF OLD BOX HOUSES & LEVEL GRADING
    #          (Preserves NW wooded hillside & perimeter living trees!)
    # ------------------------------------------------------------------
    def clear_and_grade(self):
        # Clear ONLY old man-made houses, old gazebo, and roadside clutter boxes inside
        # our strict EDIT_BOUNDS, while preserving the NW natural hillside (Z<=2237, X<=-3975)
        # and all living trees around the village perimeter!
        clear_zones = [
            # NW Selpo lot + old H1 + old gazebo + yard apron
            (-3997, -3969, 2238, 2255),
            # NE Cottage lot (strictly inside X<=-3956; Z=2229..2246 south of NE border trees)
            (-3970, -3956, 2229, 2246),
            # NE cottage front path & roadside crates
            (-3968, -3956, 2244, 2252),
            # Central road strip (clear old roadside lumps/emerald crates/fences while keeping road open)
            (-4006, -3956, 2252, 2261),
            # SW Fortified Farmhouse lot + porch + woodshed + yard (keeping SW fringe trees X<=-4002, Z>=2274)
            (-4001, -3981, 2262, 2280),
            # SW west garden corner (north of SW trees)
            (-4005, -4001, 2262, 2272),
            # SE Barn + Well + Rural Yard (keeping SE boundary trees Z>=2278 intact!)
            (-3980, -3956, 2261, 2277),
        ]

        def in_clear_zone(x: int, z: int) -> bool:
            for x0, x1, z0, z1 in clear_zones:
                if x0 <= x <= x1 and z0 <= z <= z1:
                    return True
            return False

        for x in range(EDIT_BOUNDS[0], EDIT_BOUNDS[1] + 1):
            for z in range(EDIT_BOUNDS[4], EDIT_BOUNDS[5] + 1):
                if not in_clear_zone(x, z):
                    continue
                for y in range(78, 92):
                    pos = (x, y, z)
                    n = self.orig_name(pos)
                    if n in AIR:
                        continue
                    # Preserve natural hillside soil slopes and trees outside active footprints
                    if n in TREE_BLOCKS and (z <= 2228 or z >= 2278 or x <= -4002):
                        continue
                    if n in SOIL and z <= 2238 and x <= -3994:
                        continue
                    if n == FRAME:
                        be = self.view.entities.get(pos, {})
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                        if camo in SOIL and z <= 2238 and x <= -3994:
                            continue
                    self.b(x, y, z, "air")

                # Ensure solid ground foundation at Y=75..77 (eliminating old Y=76 floor pits!)
                for y in (75, 76):
                    if self.cur_name((x, y, z)) in AIR | PLANTS | {"minecraft:oak_planks", "minecraft:spruce_planks", "minecraft:birch_planks"}:
                        self.b(x, y, z, "dirt")
                cur77 = self.cur_name((x, 77, z))
                if cur77 not in SOIL | {"minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:stone", "minecraft:smooth_stone"}:
                    self.b(x, 77, z, "grass_block")

        # Clean up any orphaned collision_proxy inside EDIT_BOUNDS whose Origin was cleared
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

        # Smooth single-layer grass transition where NE cottage north slope meets Z=2228 hill edge
        for x in range(-3968, -3956):
            if self.cur_name((x, 78, 2228)) in SOIL | {FRAME}:
                continue
            if self.cur_name((x, 78, 2227)) in SOIL:
                self.b(x, 77, 2228, "dirt")
                self.collapsible((x, 78, 2228), "grass_block", "up", up_depths_ns(14, 2))

    # ------------------------------------------------------------------
    # PHASE 2: CENTRAL EAST-WEST VILLAGE ROAD & BRANCHING FOOTPATHS
    #          (Z=2253..2259 100% open, level Y=77, smoothly connected!)
    # ------------------------------------------------------------------
    def build_road_and_paths(self):
        # Main East-West cobblestone & worn earth road across the entire village
        for x in range(EDIT_BOUNDS[0], EDIT_BOUNDS[1] + 1):
            for z in range(2252, 2261):
                h = det_hash(x, z, 11)
                if 2254 <= z <= 2258:
                    # Central cobblestone roadway with packed-earth/gravel wheel ruts
                    if z in (2255, 2257) and h < 0.35:
                        mat = "coarse_dirt" if h < 0.16 else "gravel"
                    elif h < 0.56:
                        mat = "cobblestone"
                    elif h < 0.78:
                        mat = "mossy_cobblestone"
                    else:
                        mat = "gravel"
                elif z in (2253, 2259):
                    # Weathered road shoulders
                    mat = "cobblestone" if h < 0.38 else ("coarse_dirt" if h < 0.72 else "gravel")
                else:
                    # Grassy verge transition at Z=2252 and Z=2260
                    mat = "coarse_dirt" if h < 0.45 else ("mossy_cobblestone" if h < 0.62 else "grass_block")
                self.b(x, 77, z, mat)

        # Branching paths into all 4 village lots (level Y=77, clean & walkable)
        # 1. NW Selpo front cracked stone apron (X=-3994..-3974, Z=2250..2252)
        for x in range(-3994, -3973):
            for z in range(2250, 2253):
                h = det_hash(x, z, 19)
                self.b(x, 77, z, "stone" if h < 0.50 else ("cobblestone" if h < 0.80 else "mossy_cobblestone"))

        # 2. NE Cottage cobble-and-dirt footpath from central road up to south ruin doorway
        for z in range(2239, 2253):
            for x in range(-3962, -3957):
                h = det_hash(x, z, 23)
                if -3961 <= x <= -3958:
                    self.b(x, 77, z, "cobblestone" if h < 0.48 else ("coarse_dirt" if h < 0.80 else "mossy_cobblestone"))
                elif h < 0.45:
                    self.b(x, 77, z, "coarse_dirt")

        # 3. SW Fortified Farmhouse front yard path (X=-3996..-3990, Z=2261..2267)
        for z in range(2261, 2268):
            for x in range(-3995, -3990):
                h = det_hash(x, z, 29)
                self.b(x, 77, z, "coarse_dirt" if h < 0.62 else ("gravel" if h < 0.84 else "cobblestone"))

        # 4. SE Well-House square & Barn drive-in courtyard (X=-3977..-3964, Z=2260..2266)
        for z in range(2260, 2267):
            for x in range(-3976, -3963):
                h = det_hash(x, z, 37)
                near_well = -3974 <= x <= -3970 and 2261 <= z <= 2265
                if near_well:
                    self.b(x, 77, z, "cobblestone" if h < 0.65 else "mossy_cobblestone")
                else:
                    self.b(x, 77, z, "coarse_dirt" if h < 0.52 else ("gravel" if h < 0.78 else "cobblestone"))

    # ------------------------------------------------------------------
    # PHASE 3: NW LOT — RURAL POST OFFICE / VILLAGE STOREFRONT («СЕЛЬПО / ПОЧТА»)
    #          Walls X[-3993..-3975], Z[2239..2249], Floor Y=78, Porch Z[2250..2251]
    # ------------------------------------------------------------------
    def build_nw_selpo(self):
        x0, x1 = -3993, -3975
        z0, z1 = 2239, 2249

        # 3A. Raised foundation plinth at Y=77 and interior Soviet tiled floor at Y=78
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                self.b(x, 77, z, "stone_bricks")
                h = det_hash(x, z, 43)
                if x >= -3979:
                    # Back post-office manager room: weathered Soviet wooden floorboards
                    self.b(x, 78, z, "spruce_planks" if h < 0.82 else "dark_oak_planks")
                else:
                    # Trading hall: worn Soviet beige square floor tile + concrete wear near door
                    if -3985 <= x <= -3981 and z >= 2246:
                        self.b(x, 78, z, "smooth_stone" if h < 0.65 else "pink_glazed_terracotta")
                    else:
                        self.b(x, 78, z, "pink_glazed_terracotta" if h < 0.78 else "smooth_stone")

        # 3B. Exterior masonry walls (Y=78..81): peeling white plaster (light_gray_terracotta
        #     & white_concrete) with exposed weathered Soviet red bricks at corners/patches!
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_ew = x in (x0, x1)
                on_ns = z in (z0, z1)
                if not (on_ew or on_ns):
                    continue
                is_corner = on_ew and on_ns
                for y in range(78, 82):
                    h = det_hash(x + y * 7, z * 3, 53)
                    if y == 78:
                        # Damp dark stone/brick socle course
                        mat = "andesite" if h < 0.55 else "bricks"
                    elif is_corner:
                        # Exposed red-brick quoin corners where plaster spalled off!
                        mat = "bricks" if (y in (79, 80) or h < 0.65) else "cracked_stone_bricks"
                    elif y == 81 and z == z1:
                        # South shopfront frieze/signboard fascia band (no vanilla signs!)
                        if -3991 <= x <= -3977:
                            mat = "cyan_terracotta" if x in (-3991, -3985, -3981, -3977) else "light_gray_terracotta"
                        else:
                            mat = "bricks"
                    else:
                        # Peeling white plaster revealing red-brick patches (stronger near base & corners)
                        brick_chance = 0.42 if y == 79 else 0.24
                        if abs(x - x0) <= 2 or abs(x - x1) <= 2:
                            brick_chance += 0.20
                        if h < brick_chance * 0.65:
                            mat = "bricks"
                        elif h < brick_chance:
                            mat = "cracked_stone_bricks"
                        elif h < 0.68:
                            mat = "light_gray_terracotta"
                        else:
                            mat = "white_concrete"
                    self.b(x, y, z, mat)

        # Battered stone plinth skirts on West (X=-3994) and East (X=-3974) outer edges
        for z in range(z0, z1 + 1):
            if z != 2244:  # keep X=-3994, Z=2244 flat for exterior electrical box!
                self.collapsible((x0 - 1, 78, z), "andesite", "up", up_depths_ew(2, 12))
            self.collapsible((x1 + 1, 78, z), "andesite", "up", up_depths_ew(12, 2))

        # 3C. South Shopfront Facade (Z=2249): Wide recessed entry + two iron-grilled display windows
        # Central double doorway X=-3985..-3983, Y=79..80 (clean 2-high entry from Y=78 terrace!)
        self.fill(-3985, -3983, 79, 80, z1, z1, "air")
        self.b(-3985, 78, z1, "smooth_stone")
        self.b(-3984, 78, z1, "smooth_stone")
        self.b(-3983, 78, z1, "smooth_stone")
        # Dark wooden door jambs & lintel
        for y in (79, 80):
            self.spruce_wood(-3986, y, z1, axis="y")
            self.spruce_wood(-3982, y, z1, axis="y")

        # Concrete Entry Steps & Porch Terrace at Z=2250..2251
        for x in range(-3986, -3981):
            # Upper concrete landing at Z=2250, Y=78? Wait: keep landing at Z=2250 Y=78 and
            # walkable stone_brick_stairs at Z=2251 Y=78 stepping up from Y=77 apron!
            if -3985 <= x <= -3983:
                self.b(x, 78, 2250, "smooth_stone")
                self.b(x, 78, 2251, "stone_brick_stairs", facing="north", half="bottom", shape="straight", waterlogged="false")
            else:
                # Low brick porch cheek walls flanking the steps
                self.b(x, 78, 2250, "bricks")
                self.collapsible((x, 78, 2251), "stone_bricks", "up", up_depths_ns(12, 4))
        # Slim rusted steel awning posts grounded on porch cheek walls at Z=2250, Y=79..80
        for px in (-3986, -3982):
            for y in (79, 80):
                self.post((px, y, 2250), "black_concrete", axis="y")
        # Cantilevered Sloped FramedBlocks Corrugated Metal Porch Awning (Z=2250..2251, Y=81)
        for x in range(-3986, -3981):
            self.collapsible((x, 81, 2250), "cyan_terracotta", "up", up_depths_ns(14, 8))
            self.collapsible((x, 81, 2251), "nether_bricks", "up", up_depths_ns(8, 2))

        # Two wide shopfront display windows (West: X=-3991..-3988, East: X=-3980..-3977, Y=79..80)
        # with weathered rusted iron_bars grilles & partially broken glass_pane panes!
        for wx0, wx1 in ((-3991, -3988), (-3980, -3977)):
            for x in range(wx0, wx1 + 1):
                # Stone window sill at Y=78 (already solid) -> add subtle exterior sill lip? Keep apron clear!
                for y in (79, 80):
                    # Alternate rusted security bars & broken panes (leaving 1 broken jagged gap!)
                    if (x == -3989 and y == 79) or (x == -3978 and y == 80):
                        self.b(x, y, z1, "air")
                    elif (x + y) % 2 == 0:
                        self.iron_bar(x, y, z1, e=(x < wx1), w=(x > wx0))
                    else:
                        self.glass_pane(x, y, z1, "x")

        # West & East gable windows + North back office window
        for z in (2243, 2245):
            self.glass_pane(x0, 80, z, "z")
            self.iron_bar(x0, 79, z, n=True, s=True)
        for z in (2242, 2243, 2245):
            self.glass_pane(x1, 80, z, "z")
        for x in (-3989, -3988, -3978, -3977):
            self.glass_pane(x, 80, z0, "x")
            self.iron_bar(x, 79, z0, e=True, w=True)

        # 3D. Interior Partition Wall separating Trading Hall from Back Post Office (X=-3979)
        for z in range(z0 + 1, z1):
            for y in range(79, 82):
                # Soviet green lower plaster + peeling white upper plaster
                self.b(-3979, y, z, "green_wool" if y == 79 else "white_concrete")
        # Open interior doorway at X=-3979, Z=2244..2245, Y=79..80
        self.fill(-3979, -3979, 79, 80, 2244, 2245, "air")
        # Built-in shop counter return block inside trading hall for cash register (solid support!)
        self.b(-3987, 79, 2244, "spruce_planks")
        self.b(-3987, 79, 2245, "spruce_planks")

        # Solid interior attic ceiling over back office (X=-3978..-3976, Z=2240..2248, Y=82)
        # + exposed timber ceiling joists over trading hall
        for z in range(z0 + 1, z1):
            for x in range(-3978, x1):
                self.b(x, 82, z, "spruce_planks")
        for jx in (-3990, -3987, -3983):
            for z in range(z0 + 1, z1):
                self.collapsible((jx, 82, z), "spruce_wood", "down", (6, 6, 6, 6))

        # 3E. Continuous Pitched Dark-Metal FramedBlocks Gable Roof (E-W ridge along Z=2244)
        #     Slope = 8/16 (0.5 blocks/block) from eaves Z=2238 & Z=2250 (Y=82) up to ridge Z=2244 (Y=85)
        #     + localized collapsed corner eave on NW rear (X=-3993..-3990, Z=2239..2241) showing rafters!
        def selpo_breach(x: int, z: int) -> bool:
            return -3992 <= x <= -3990 and 2239 <= z <= 2241

        for x in range(x0 - 1, x1 + 2):
            for side in (-1, 1):  # -1 = north slope (Z=2238..2244), +1 = south slope (Z=2250..2244)
                for dz in range(0, 7):  # dz=0..6 (dz=6 meets at ridge Z=2244)
                    z = (2238 + dz) if side == -1 else (2250 - dz)
                    if dz == 6 and side == 1:
                        continue  # ridge Z=2244 built cleanly once
                    if selpo_breach(x, z):
                        # Leave broken dark spruce_wood rafter exposed across the roof hole!
                        if x == -3991:
                            y_r = 82 + (dz // 2)
                            self.post((x, y_r, z), "spruce_wood", axis="z")
                        continue
                    mat = "nether_bricks" if (x + dz) % 4 != 0 else "cyan_terracotta"
                    if dz == 6:
                        # Ridge cap block at Z=2244, Y=85 (symmetric peaked ridge!)
                        self.collapsible((x, 85, 2244), "nether_bricks", "up", (6, 6, 6, 6))
                        self.b(x, 84, 2244, "spruce_wood", axis="x")
                    else:
                        y_base = 82 + (dz // 2)
                        if dz % 2 == 0:
                            d_out = 2 if dz == 0 else 0
                            d_in = 8
                            depths_top = up_depths_ns(d_out, d_in) if side == -1 else up_depths_ns(d_in, d_out)
                            self.collapsible((x, y_base, z), mat, "up", depths_top)
                            if dz > 0:
                                depths_bot = down_depths_ns(16, 8) if side == -1 else down_depths_ns(8, 16)
                                self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                        else:
                            depths_top = up_depths_ns(8, 16) if side == -1 else up_depths_ns(16, 8)
                            self.collapsible((x, y_base, z), mat, "up", depths_top)
                            if dz > 1:
                                depths_bot = down_depths_ns(8, 0) if side == -1 else down_depths_ns(0, 8)
                                self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)

        # Seal West (X=-3993) and East (X=-3975) Gable Triangles watertight up to roof!
        for gx in (x0, x1):
            for side in (-1, 1):
                for dz in range(1, 6):
                    z = (2238 + dz) if side == -1 else (2250 - dz)
                    y_fill_max = 81 + ((dz + 1) // 2)
                    for y in range(82, y_fill_max + 1):
                        if self.cur_name((gx, y, z)) != FRAME:
                            self.b(gx, y, z, "light_gray_terracotta" if (y + z) % 3 != 0 else "bricks")
            # Peak under ridge
            self.b(gx, 82, 2244, "light_gray_terracotta")
            self.b(gx, 83, 2244, "dropper", facing="west" if gx == x0 else "east", triggered="false")  # attic louver vent!
            self.b(gx, 84, 2244, "bricks")

        # Weathered Red-Brick Chimney Stack rising through roof (X=-3978..-3977, Z=2241, Y=83..87)
        for y in range(83, 88):
            self.b(-3978, y, 2241, "bricks" if y < 87 else "cracked_stone_bricks")
            self.b(-3977, y, 2241, "cracked_stone_bricks" if y == 85 else "bricks")
        self.collapsible((-3978, 88, 2241), "stone_bricks", "up", (4, 4, 4, 4))
        self.collapsible((-3977, 88, 2241), "stone_bricks", "up", (4, 4, 4, 4))

        # 3F. raidpack:bunker_cable Electrical Harness (ZERO minecraft:chain!)
        # Exterior riser from junction box (-3994, 78, 2244) up west wall to eaves
        for y in range(80, 82):
            self.cable(-3994, y, 2244, axis="y", mount="wall_east")
        # Interior armored cable along north wall feeding back office
        for x in range(-3992, -3976):
            if self.cur_name((x, 81, 2240)) in AIR:
                self.cable(x, 81, 2240, axis="x", mount="wall_north")
        for y in (79, 80):
            self.cable(-3976, y, 2240, axis="y", mount="wall_north")

    # ------------------------------------------------------------------
    # PHASE 4: NE LOT — HALF-COLLAPSED TIMBER-AND-BRICK COTTAGE & RUSSIAN STOVE
    #          Footprint X[-3968..-3956], Z[2229..2238]
    #          Seamlessly matches untouched East bay X=-3955..-3953 at X=-3956!
    # ------------------------------------------------------------------
    def build_ne_collapsed_cottage(self):
        x0, x1 = -3968, -3956
        z0, z1 = 2229, 2238

        # 4A. Floor: surviving spruce_planks in East bay; broken floorboards & dirt/rubble in West ruin
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if z in (z0, z1):
                    self.b(x, 77, z, "dirt")
                    self.b(x, 78, z, "stone" if x >= -3958 else ("andesite" if det_hash(x, z, 61) < 0.6 else "bricks"))
                else:
                    h = det_hash(x, z, 67)
                    if x >= -3959:
                        self.b(x, 77, z, "spruce_planks")
                    elif h < 0.48:
                        self.b(x, 77, z, "spruce_planks")
                    elif h < 0.78:
                        self.b(x, 77, z, "coarse_dirt")
                    else:
                        self.b(x, 77, z, "cobblestone")

        # 4B. Surviving Eastern Bay (X=-3958..-3956) — EXACT 0/16 match with untouched X=-3955!
        for x in (-3958, -3957, -3956):
            # North wall (Z=2229) & South wall (Z=2238) matching X=-3955 plaster
            self.b(x, 79, z0, "light_gray_wool")
            self.b(x, 80, z0, "light_gray_wool")
            if x == -3957:
                # Broken window facing south
                self.glass_pane(x, 79, z1, "x")
                self.b(x, 80, z1, "air")
            else:
                self.b(x, 79, z1, "light_gray_wool" if x == -3956 else "bricks")
                self.b(x, 80, z1, "light_gray_wool")
            # Upper attic plaster ceiling bands matching X=-3955
            for z in range(2230, 2238):
                self.b(x, 81, z, "light_gray_wool")
                if 2231 <= z <= 2236:
                    self.b(x, 82, z, "light_gray_wool")
            # Roof profile matching X=-3955 block-for-block!
            self.collapsible((x, 81, 2229), "nether_bricks", "up", up_depths_ns(0, 16))
            self.collapsible((x, 82, 2230), "nether_bricks", "up", up_depths_ns(0, 16))
            self.collapsible((x, 83, 2231), "nether_bricks", "up", up_depths_ns(0, 16))
            for rz in range(2232, 2236):
                # Jagged collapsed nibble at X=-3958, Z=2234..2235 for dramatic transition!
                if x == -3958 and rz in (2234, 2235):
                    self.post((x, 83, rz), "spruce_wood", axis="x")
                else:
                    self.b(x, 83, rz, "nether_bricks")
            self.collapsible((x, 83, 2236), "nether_bricks", "up", up_depths_ns(16, 0))
            self.collapsible((x, 82, 2237), "nether_bricks", "up", up_depths_ns(16, 0))
            self.collapsible((x, 81, 2238), "nether_bricks", "up", up_depths_ns(16, 0))

        # 4C. Collapsed Western Two-Thirds (X=-3968..-3959, Z=2229..2238)
        # Crumbling brick-and-plaster walls (varying broken heights!)
        north_heights = {
            -3968: 81, -3967: 81, -3966: 80, -3965: 80, -3964: 79,
            -3963: 79, -3962: 80, -3961: 80, -3960: 81, -3959: 81,
        }
        south_heights = {
            -3968: 81, -3967: 80, -3966: 78, -3965: 77, -3964: 77,  # dramatic collapsed SW breach!
            -3963: 79, -3962: 80, -3961: 79, -3960: 77, -3959: 77,  # open south entry doorway!
        }
        for x in range(x0, -3958):
            # North wall
            for y in range(79, north_heights[x] + 1):
                h = det_hash(x + y * 5, z0, 71)
                mat = "bricks" if h < 0.45 else ("cracked_stone_bricks" if h < 0.72 else ("light_gray_wool" if y == 80 else "gold_ore"))
                self.b(x, y, z0, mat)
            # Broken north window at X=-3966, Y=79..80
            if x == -3966:
                self.b(x, 80, z0, "air")
                self.iron_bar(x, 79, z0, e=True, w=True)

            # South wall (with open ruin breach X=-3965..-3964 & open doorway X=-3960..-3959!)
            sh = south_heights[x]
            if sh == 77:
                self.b(x, 78, z1, "air")
                self.b(x, 77, z1, "cobblestone" if x in (-3960, -3959) else "coarse_dirt")
            else:
                for y in range(79, sh + 1):
                    h = det_hash(x + y * 3, z1, 73)
                    mat = "bricks" if h < 0.50 else ("cracked_stone_bricks" if h < 0.78 else "light_gray_wool")
                    self.b(x, y, z1, mat)
                if sh == 80 and x in (-3967, -3962):
                    # Crumbled wall-top bevel
                    self.collapsible((x, 81, z1), "bricks", "up", up_depths_ew(8, 2) if x == -3967 else up_depths_ew(2, 8))

        # Weathered Timber-and-Brick West Gable Wall (X=-3968, Z=2229..2238)
        for z in range(z0, z1 + 1):
            # Brick lower wall Y=78..80
            for y in range(78, 81):
                if z in (2233, 2234) and y in (79, 80):
                    # Broken gable window
                    self.b(x0, y, z, "air" if y == 80 else "glass_pane", north="true", south="true", east="false", west="false", waterlogged="false")
                else:
                    h = det_hash(y, z, 79)
                    self.b(x0, y, z, "andesite" if y == 78 else ("bricks" if h < 0.55 else "light_gray_terracotta"))
            # Weathered vertical timber gable boards Y=81..83 following roof pitch (jagged broken peak!)
            if 2230 <= z <= 2237:
                self.b(x0, 81, z, "spruce_planks" if z not in (2230, 2237) else "spruce_wood", **({} if z not in (2230, 2237) else {"axis": "y"}))
            if 2231 <= z <= 2236 and z != 2235:
                self.b(x0, 82, z, "spruce_planks")
            if 2232 <= z <= 2234:
                self.b(x0, 83, z, "spruce_planks" if z != 2233 else "air")  # broken gable vent

        # Surviving West eaves remnant strip on North slope (X=-3968..-3966, Z=2229..2231)
        for x in (-3968, -3967, -3966):
            self.collapsible((x, 81, 2229), "nether_bricks", "up", up_depths_ns(0, 16))
            if x <= -3967:
                self.collapsible((x, 82, 2230), "nether_bricks", "up", up_depths_ns(0, 16))

        # 4D. Exposed Dark spruce_wood Roof Rafters, Ridge Beam & Fallen Timbers!
        # Main horizontal spruce_wood ridge beam spanning from West gable to intact East roof!
        for x in range(-3967, -3958):
            if x != -3962:  # chimney pierces right through at X=-3962!
                self.spruce_wood(x, 83, 2233, axis="x")
        # Exposed sloped spruce_wood rafter pairs at X=-3966, -3964, -3960, -3959
        for rx in (-3966, -3964, -3960, -3959):
            # North rafter rising Z=2230 (Y=82) -> Z=2232 (Y=83)
            self.post((rx, 82, 2230), "spruce_wood", axis="z")
            self.post((rx, 83, 2231), "spruce_wood", axis="z")
            self.post((rx, 83, 2232), "spruce_wood", axis="z")
            # South rafter (broken partway on West side for authentic collapse!)
            if rx != -3964:
                self.post((rx, 83, 2235), "spruce_wood", axis="z")
                self.post((rx, 82, 2236), "spruce_wood", axis="z")
            if rx >= -3960:
                self.post((rx, 81, 2237), "spruce_wood", axis="z")
        # Two fallen/caved-in roof beams resting diagonally inside the ruin (clear of walkways!)
        self.collapsible((-3965, 81, 2234), "spruce_wood", "up", up_depths_ns(12, 4))
        self.collapsible((-3965, 80, 2235), "spruce_wood", "up", up_depths_ns(10, 2))
        self.collapsible((-3965, 79, 2236), "spruce_wood", "up", up_depths_ns(8, 2))

        # 4E. ICONIC SURVIVING TALL PLASTERED BRICK RUSSIAN STOVE («Русская печь» + Chimney)
        #     Anchored at X=-3963..-3961, Z=2231..2233, rising cleanly to chimney top Y=87!
        for x in (-3963, -3962, -3961):
            for z in (2231, 2232, 2233):
                # Solid stone/brick stove hearth foundation at Y=77..78
                self.b(x, 77, z, "stone_bricks")
                self.b(x, 78, z, "bricks" if (x + z) % 2 == 0 else "cracked_stone_bricks")
                # Stove body at Y=79: arched firebox opening facing South at (-3962, 79, 2233)!
                if x == -3962 and z == 2233:
                    self.b(x, 79, z, "air")
                elif x == -3962 and z == 2232:
                    # Soot-darkened firebox back wall (andesite/clay, NEVER coal_block!)
                    self.b(x, 79, z, "clay")
                else:
                    self.b(x, 79, z, "white_concrete" if z == 2233 else "bricks")
                # Whitewashed plastered upper stove belly (peeling to reveal soot & brick) at Y=80..81
                if y_stove := 80:
                    if x == -3962 and z == 2233:
                        # Soot-stained arch lintel above firebox mouth
                        self.collapsible((x, 80, z), "andesite", "down", (10, 10, 10, 10))
                    else:
                        self.b(x, 80, z, "white_concrete" if (x + z) % 3 != 0 else "yellow_concrete")
                # Stove sleeping-ledge / upper whitewashed block at Y=81 (Z=2231..2232)
                if z <= 2232:
                    self.b(x, 81, z, "white_concrete" if x != -3961 else "bricks")
        # Tapered FramedBlocks plastered chimney hood at Y=82 converging onto (-3962, 2232)
        self.b(-3962, 82, 2232, "white_concrete")
        self.collapsible((-3963, 82, 2232), "white_concrete", "up", up_depths_ew(2, 14))
        self.collapsible((-3961, 82, 2232), "bricks", "up", up_depths_ew(14, 2))
        self.collapsible((-3962, 82, 2231), "white_concrete", "up", up_depths_ns(2, 14))
        # Tall surviving brick chimney stack rising dramatically through collapsed rafters Y=83..87!
        for y in range(83, 88):
            mat = "white_concrete" if y == 83 else ("cracked_stone_bricks" if y == 85 else "bricks")
            self.b(-3962, y, 2232, mat)
        # Beveled weathered chimney crown at Y=88
        self.collapsible((-3962, 88, 2232), "stone_bricks", "up", (5, 5, 5, 5))

    # ------------------------------------------------------------------
    # PHASE 5: SW LOT — FORTIFIED STALKER-OCCUPIED FARMHOUSE & COVERED PORCH
    #          Main house X[-3999..-3987], Z[2272..2280]
    #          Seamlessly joins untouched Z=2281, Y=82 birch_planks eave!
    #          Covered Veranda Porch Z[2268..2271] + Backyard Woodshed X[-3986..-3982]
    # ------------------------------------------------------------------
    def build_sw_fortified_farmhouse(self):
        x0, x1 = -3999, -3987
        z0, z1 = 2272, 2280

        # 5A. Interior dark timber floor (Y=77) + Veranda porch wooden deck (Z=2268..2271, Y=77)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                h = det_hash(x, z, 83)
                self.b(x, 77, z, "dark_oak_planks" if h < 0.78 else "spruce_planks")
        for x in range(x0, x1 + 1):
            for z in range(2268, 2272):
                h = det_hash(x, z, 89)
                self.b(x, 77, z, "spruce_planks" if h < 0.80 else "oak_planks")

        # 5B. Exterior Wood-and-Brick Farmhouse Walls (Y=78..82) with spruce_wood corner logs!
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_ew = x in (x0, x1)
                on_ns = z in (z0, z1)
                if not (on_ew or on_ns):
                    continue
                is_corner = on_ew and on_ns
                for y in range(78, 83):
                    if is_corner and y <= 81:
                        self.spruce_wood(x, y, z, axis="y")
                    elif y == 78:
                        # Brick & stone farmhouse foundation course
                        self.b(x, y, z, "bricks" if (x + z) % 3 != 0 else "andesite")
                    elif y == 79:
                        # Lower brick dado wall (matches concept art brick body!)
                        self.b(x, y, z, "bricks" if det_hash(x, z, 97) < 0.75 else "cracked_stone_bricks")
                    elif y in (80, 81):
                        # Upper brick / weathered timber trim
                        if on_ns and y == 80:
                            self.b(x, y, z, "bricks" if (x + z) % 4 != 0 else "cracked_stone_bricks")
                        else:
                            self.b(x, y, z, "spruce_planks" if y == 81 else "bricks")
                    else:
                        # Eave plate Y=82 matching roof base cleanly!
                        self.b(x, 82, z, "birch_planks" if z in (z0, z1) else "spruce_planks")

        # Fortified Farmhouse Doorway (North veranda entrance: X=-3994..-3992, Z=2272, Y=78..80)
        self.fill(-3994, -3992, 78, 80, z0, z0, "air")
        for y in (78, 79, 80):
            self.spruce_wood(-3995, y, z0, axis="y")
            self.spruce_wood(-3991, y, z0, axis="y")

        # Defensive Plank-Shuttered Lookout Windows (North veranda, West wall, East wall, South wall)
        # North windows flanking doorway: X=-3997..-3996 & X=-3990..-3989 (boarded lower/partial slit!)
        for wx0, wx1 in ((-3997, -3996), (-3990, -3989)):
            self.glass_pane(wx0, 79, z0, "x")
            self.b(wx1, 79, z0, "spruce_planks")  # plank shuttering!
            self.iron_bar(wx0, 80, z0, e=True, w=False)
            self.collapsible((wx1, 80, z0), "spruce_planks", "down", (8, 8, 8, 8))  # half-boarded lookout slit!
        # West & East windows
        for wz in (2275, 2276):
            self.glass_pane(x0, 79, wz, "z")
            self.collapsible((x0, 80, wz), "spruce_planks", "down", (8, 8, 8, 8))
        self.glass_pane(x1, 79, 2275, "z")
        self.iron_bar(x1, 80, 2275, n=True, s=True)
        # South rear lookout window
        for wx in (-3995, -3994, -3991):
            self.glass_pane(wx, 79, z1, "x")
            self.b(wx, 80, z1, "spruce_planks" if wx == -3994 else "glass_pane", **({} if wx == -3994 else {"north": "false", "south": "false", "east": "true", "west": "true", "waterlogged": "false"}))

        # Interior ceiling timber beams at Y=82 (solid attic deck over Z=2274..2278, Y=82)
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                self.b(x, 82, z, "spruce_planks")
        # Solid wooden corner radio side-table at (-3988, 78, 2273) so radio prop sits grounded at Y=79!
        self.b(-3988, 78, 2273, "spruce_planks")

        # 5C. Watertight Continuous Pitched FramedBlocks Gable Roof (E-W ridge Z=2276, Y=87)
        #     Exact 45-degree birch_planks weathered-shingle pitch from Z=2280 (Y=83) & Z=2272 (Y=83)
        #     so Z=2280, Y=83 meets the untouched existing eave at Z=2281, Y=82 at 0/16 EXACT SEAM!
        for x in range(x0 - 1, x1 + 2):  # X=-4000..-3986 (1-block overhang matching Z=2281!)
            for dz in range(0, 4):  # dz=0..3 -> Z_south=2280..2277, Z_north=2272..2275, Y=83..86
                ys = 83 + dz
                zs = 2280 - dz
                zn = 2272 + dz
                # South slope descending North -> South (matches Z=2281 F(birch_planks, up, (16,0,0,16)))
                self.collapsible((x, ys, zs), "birch_planks", "up", up_depths_ns(16, 0))
                if dz > 0:
                    self.collapsible((x, ys - 1, zs), "birch_planks", "down", down_depths_ns(0, 16))
                # North slope rising North -> South
                self.collapsible((x, ys, zn), "birch_planks", "up", up_depths_ns(0, 16))
                if dz > 0:
                    self.collapsible((x, ys - 1, zn), "birch_planks", "down", down_depths_ns(16, 0))
            # Watertight ridge cap at Z=2276, Y=87 + solid ridge beam at Y=86
            self.collapsible((x, 87, 2276), "spruce_planks", "up", (6, 6, 6, 6))
            self.spruce_wood(x, 86, 2276, axis="x")

        # 100% SEALED Watertight West (X=-3999) and East (X=-3987) Gable Triangles (Y=83..86)
        for gx in (x0, x1):
            for dz in range(1, 4):
                y_max = 82 + dz
                for gz in (2272 + dz, 2280 - dz):
                    for y in range(83, y_max + 1):
                        self.b(gx, y, gz, "spruce_planks" if (y + gz) % 3 != 0 else "oak_planks")
            # Central gable column Z=2276 (Y=83..85) with small recessed dark attic louver at Y=84
            self.b(gx, 83, 2276, "spruce_planks")
            self.b(gx, 84, 2276, "dropper", facing="west" if gx == x0 else "east", triggered="false")
            self.b(gx, 85, 2276, "spruce_planks")

        # Small red-brick stove chimney rising cleanly above the East ridge slope (-3989, 2277, Y=85..88)
        for y in range(85, 89):
            self.b(-3989, y, 2277, "bricks" if y < 88 else "cracked_stone_bricks")
        self.collapsible((-3989, 89, 2277), "stone_bricks", "up", (4, 4, 4, 4))

        # 5D. Covered Timber-Pillared Veranda Porch (X=-3999..-3987, Z=2268..2271)
        #     Grounded spruce_wood pillars + low timber railing + sandbag defense + sloped metal lean-to roof!
        for px in (-3999, -3995, -3991, -3987):
            for y in (78, 79, 80):
                self.spruce_wood(px, y, 2268, axis="y")
        # Low wooden porch railings on East & West porch wings (leaving wide central entry X=-3994..-3992 open!)
        for x in (-3998, -3997, -3996):
            self.spruce_fence(x, 78, 2268, e=True, w=True)
        for x in (-3990, -3989, -3988):
            self.spruce_fence(x, 78, 2268, e=True, w=True)
        for z in (2269, 2270, 2271):
            self.spruce_fence(-3999, 78, z, n=True, s=True)
            self.spruce_fence(-3987, 78, z, n=True, s=True)

        # Sandbag defensive breastwork right outside the porch balustrade watching the road!
        for sx in (-3998, -3997, -3996, -3990, -3989):
            self.b(sx, 78, 2267, "sponge")
        self.collapsible((-3998, 79, 2267), "sponge", "up", (8, 8, 8, 8))
        self.collapsible((-3997, 79, 2267), "sponge", "up", (10, 10, 10, 10))
        self.collapsible((-3990, 79, 2267), "sponge", "up", (8, 8, 8, 8))

        # Horizontal spruce_wood veranda header beam at Z=2268, Y=81? Sloped lean-to roof covers Y=81..82!
        # Exact continuous 4/16 per block slope rising from Z=2268 (Y=81.125) to Z=2271 (Y=82.25) tucking under Z=2272 eave!
        for x in range(x0 - 1, x1 + 2):
            mat_a = "nether_bricks" if x % 3 != 0 else "cyan_terracotta"
            self.collapsible((x, 81, 2268), mat_a, "up", up_depths_ns(2, 8))
            self.collapsible((x, 81, 2269), mat_a, "up", up_depths_ns(8, 14))
            self.collapsible((x, 81, 2270), mat_a, "up", up_depths_ns(14, 16))
            self.collapsible((x, 82, 2271), mat_a, "up", up_depths_ns(0, 6))
            self.collapsible((x, 81, 2271), "spruce_planks", "down", (4, 4, 4, 4))

        # 5E. Attached Backyard Firewood Woodshed / Lean-To on East wall (X=-3986..-3982, Z=2273..2278)
        for x in range(-3986, -3981):
            for z in range(2273, 2279):
                self.b(x, 77, z, "coarse_dirt" if det_hash(x, z, 101) < 0.7 else "spruce_planks")
        # Two grounded spruce_wood outer corner posts on East side (X=-3982)
        for pz in (2273, 2278):
            for y in (78, 79):
                self.spruce_wood(-3982, y, pz, axis="y")
        # Low timber back screen wall along South of woodshed (Z=2278)
        for x in range(-3986, -3982):
            self.b(x, 78, 2278, "spruce_planks")
            self.b(x, 79, 2278, "spruce_planks")
        # Sloped FramedBlocks corrugated lean-to roof shedding East (X=-3986..-3982, Y=80..81)
        for z in range(2273, 2279):
            self.collapsible((-3986, 81, z), "nether_bricks", "up", up_depths_ew(10, 4))
            self.collapsible((-3985, 81, z), "nether_bricks", "up", up_depths_ew(4, 0))
            self.collapsible((-3985, 80, z), "spruce_planks", "down", (4, 4, 4, 4))
            self.collapsible((-3984, 80, z), "nether_bricks", "up", up_depths_ew(16, 11))
            self.collapsible((-3983, 80, z), "cyan_terracotta", "up", up_depths_ew(11, 6))
            self.collapsible((-3982, 80, z), "nether_bricks", "up", up_depths_ew(6, 2))
        # Stacked firewood logs neatly tucked along the East edge inside woodshed
        for z in (2276, 2277):
            self.spruce_wood(-3983, 78, z, axis="z")
        self.collapsible((-3983, 79, 2277), "spruce_wood", "up", (10, 10, 10, 10))

        # 5F. Stalker Interior raidpack:bunker_cable power run (car-battery hookup -> radio table!)
        for z in range(2273, 2279):
            if self.cur_name((-3988, 81, z)) in AIR:
                self.cable(-3988, 81, z, axis="z", mount="wall_east")
        self.cable(-3988, 80, 2273, axis="y", mount="wall_east")

    # ------------------------------------------------------------------
    # PHASE 6: SE LOT — COLLAPSED RURAL BARN, STONE VILLAGE WELL-HOUSE
    #          & RUSTED RURAL YARD / VEGETABLE GARDEN
    # ------------------------------------------------------------------
    def build_se_barn_well_and_yard(self):
        # 6A. STONE VILLAGE WELL-HOUSE («Колодец с навесом») at X[-3973..-3971], Z[2262..2264]
        wx0, wx1, wz0, wz1 = -3973, -3971, 2262, 2264
        # Deep recessed water shaft in the center (-3972, 2263) down to Y=74!
        self.b(-3972, 74, 2263, "cobblestone")
        self.b(-3972, 75, 2263, "water", level="0")
        self.b(-3972, 76, 2263, "water", level="0")
        self.b(-3972, 77, 2263, "air")
        self.b(-3972, 78, 2263, "air")
        # Stone well curbing perimeter at Y=75..78
        for x in range(wx0, wx1 + 1):
            for z in range(wz0, wz1 + 1):
                if x == -3972 and z == 2263:
                    continue
                for y in (75, 76, 77):
                    self.b(x, y, z, "cobblestone")
                # Grounded stone curbing at Y=78 (beveled outer rim corners!)
                if x in (wx0, wx1) and z in (wz0, wz1):
                    self.collapsible((x, 78, z), "mossy_cobblestone", "up", (12, 12, 12, 12))
                else:
                    self.b(x, 78, z, "cobblestone" if (x + z) % 2 == 0 else "mossy_cobblestone")
        # Two vertical spruce_wood well posts + horizontal wooden windlass axle (ZERO minecraft:chain!)
        for px in (wx0, wx1):
            self.spruce_wood(px, 79, 2263, axis="y")
            self.spruce_wood(px, 80, 2263, axis="y")
        self.post((-3972, 79, 2263), "spruce_wood", axis="x")
        # Pitched FramedBlocks timber-shingle well hood (Y=81..82, shedding North & South!)
        for x in range(wx0, wx1 + 1):
            self.collapsible((x, 81, wz0), "spruce_planks", "up", up_depths_ns(2, 12))
            self.collapsible((x, 81, wz1), "spruce_planks", "up", up_depths_ns(12, 2))
            self.collapsible((x, 81, 2263), "spruce_planks", "down", (6, 6, 6, 6))
            self.collapsible((x, 82, 2263), "nether_bricks", "up", (6, 6, 6, 6))

        # 6B. LOW SLOPED-ROOF STONE-AND-TIMBER BARN (X[-3976..-3962], Z[2267..2276])
        #     North-South ridge along X=-3969 (distinct roof axis from NW/NE/SW!)
        bx0, bx1 = -3976, -3962
        bz0, bz1 = 2267, 2276

        # Barn packed-earth & worn cobble floor at Y=77
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                h = det_hash(x, z, 107)
                if -3971 <= x <= -3967 and z <= 2272:
                    self.b(x, 77, z, "cobblestone" if h < 0.55 else "coarse_dirt")
                else:
                    self.b(x, 77, z, "coarse_dirt" if h < 0.68 else ("podzol" if h < 0.85 else "cobblestone"))

        # Barn Exterior Walls: Heavy fieldstone/cobble lower (Y=78..79), weathered barn timber upper (Y=80..81)
        for x in range(bx0, bx1 + 1):
            for z in range(bz0, bz1 + 1):
                on_ew = x in (bx0, bx1)
                on_ns = z in (bz0, bz1)
                if not (on_ew or on_ns):
                    continue
                is_corner = on_ew and on_ns
                for y in range(78, 83):
                    h = det_hash(x + y * 3, z * 5, 113)
                    if is_corner and y <= 81:
                        self.spruce_wood(x, y, z, axis="y")
                    elif y in (78, 79):
                        mat = "mossy_cobblestone" if h < 0.35 else ("cobblestone" if h < 0.72 else "andesite")
                        self.b(x, y, z, mat)
                    else:
                        self.b(x, y, z, "spruce_planks" if h < 0.78 else "oak_planks")

        # Wide Open 5-Block Double Barn Doorway on North Facade (X=-3971..-3967, Z=2267, Y=78..80)
        self.fill(-3971, -3967, 78, 80, bz0, bz0, "air")
        for y in (78, 79, 80):
            self.spruce_wood(-3972, y, bz0, axis="y")
            self.spruce_wood(-3966, y, bz0, axis="y")
        # Timber door lintel beam at Y=81
        for x in range(-3972, -3965):
            self.spruce_wood(x, 81, bz0, axis="x")
        # Half-open asymmetric weathered plank barn doors flanking the wide entrance (outside Z=2266)!
        for y in (78, 79, 80):
            self.collapsible((-3972, y, 2266), "spruce_planks", "west", (4, 4, 4, 4))
            self.collapsible((-3966, y, 2266), "spruce_planks", "east", (4, 4, 4, 4))

        # Barn ventilation slits on West & South walls
        for wz in (2270, 2273):
            self.iron_bar(bx0, 80, wz, n=True, s=True)
        for wx in (-3973, -3965):
            self.iron_bar(wx, 80, bz1, e=True, w=True)

        # Elevated Walkable Interior Hayloft Ledge («Полати», X=-3975..-3963, Z=2273..2275, Y=81)
        for x in range(bx0 + 1, bx1):
            for z in range(2273, bz1):
                self.b(x, 81, z, "spruce_planks")
        # Grounded spruce_wood support posts holding up the hayloft front beam at Z=2273
        for px in (-3973, -3969, -3965):
            for y in (78, 79, 80):
                self.spruce_wood(px, y, 2273, axis="y")
        # Walkable wooden ladder climbing up under the high central roof ridge (X=-3967, Z=2272, Y=78..81)
        for y in range(78, 82):
            self.b(-3967, y, 2272, "ladder", facing="north", waterlogged="false")

        # Continuous Pitched FramedBlocks Barn Roof (N-S ridge along X=-3969!)
        # Exact 8/16 (0.5 blocks/block) slope rising from eaves X=-3977 & X=-3961 (Y=82) to ridge X=-3969 (Y=86)
        # + dramatic localized SE collapsed roof breach (X=-3965..-3962, Z=2270..2273) exposing spruce_wood rafters!
        def barn_breach(x: int, z: int) -> bool:
            return -3965 <= x <= -3962 and 2270 <= z <= 2273

        for z in range(bz0 - 1, bz1 + 2):
            for side in (-1, 1):  # -1 = west slope, +1 = east slope
                for dx in range(0, 9):  # dx=0..8 (dx=8 meets at ridge X=-3969)
                    x = (-3977 + dx) if side == -1 else (-3961 - dx)
                    if dx == 8 and side == 1:
                        continue
                    if barn_breach(x, z):
                        if z in (2271, 2273):
                            y_r = 82 + (dx // 2)
                            self.post((x, y_r, z), "spruce_wood", axis="x")
                        continue
                    mat = "nether_bricks" if (z + dx) % 4 != 0 else "cyan_terracotta"
                    if dx == 8:
                        self.collapsible((-3969, 86, z), "nether_bricks", "up", (6, 6, 6, 6))
                        self.spruce_wood(-3969, 85, z, axis="z")
                    else:
                        y_base = 82 + (dx // 2)
                        if dx % 2 == 0:
                            d_out = 2 if dx == 0 else 0
                            d_in = 8
                            depths_top = up_depths_ew(d_out, d_in) if side == -1 else up_depths_ew(d_in, d_out)
                            self.collapsible((x, y_base, z), mat, "up", depths_top)
                            if dx > 0:
                                depths_bot = down_depths_ew(16, 8) if side == -1 else down_depths_ew(8, 16)
                                self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)
                        else:
                            depths_top = up_depths_ew(8, 16) if side == -1 else up_depths_ew(16, 8)
                            self.collapsible((x, y_base, z), mat, "up", depths_top)
                            if dx > 1:
                                depths_bot = down_depths_ew(8, 0) if side == -1 else down_depths_ew(0, 8)
                                self.collapsible((x, y_base - 1, z), mat, "down", depths_bot)

        # Seal North (Z=2267) and South (Z=2276) Barn Timber Gable Triangles!
        for gz in (bz0, bz1):
            for side in (-1, 1):
                for dx in range(1, 8):
                    x = (-3977 + dx) if side == -1 else (-3961 - dx)
                    y_fill_max = 81 + ((dx + 1) // 2)
                    for y in range(82, y_fill_max + 1):
                        if self.cur_name((x, y, gz)) != FRAME:
                            self.b(x, y, gz, "spruce_planks" if (x + y) % 3 != 0 else "oak_planks")
            self.b(-3969, 82, gz, "spruce_planks")
            self.b(-3969, 83, gz, "spruce_planks")
            self.b(-3969, 84, gz, "spruce_planks")
            self.b(-3969, 85, gz, "spruce_wood", axis="z")
        # Open North Gable Hayloft Loading Hatch (X=-3970..-3968, Z=2267, Y=82..84) + Hoist Beam!
        self.fill(-3970, -3968, 82, 84, bz0, bz0, "air")
        self.collapsible((-3970, 82, 2266), "spruce_planks", "west", (3, 3, 3, 3))  # open loft shutter!
        self.collapsible((-3970, 83, 2266), "spruce_planks", "west", (3, 3, 3, 3))
        self.post((-3969, 85, 2266), "spruce_wood", axis="z")  # projecting hay-hoist beam!

        # 6C. RURAL YARD, OVERGROWN VEGETABLE GARDEN & WEATHERED PICKET FENCES
        # Overgrown vegetable-garden furrows east of barn (X=-3960..-3957, Z=2264..2273)
        for z in range(2264, 2274):
            for x in range(-3960, -3956):
                if z % 2 == 0:
                    self.b(x, 77, z, "podzol" if det_hash(x, z, 127) < 0.65 else "coarse_dirt")
                else:
                    self.b(x, 77, z, "coarse_dirt" if det_hash(x, z, 131) < 0.75 else "grass_block")
                    if det_hash(x, z, 137) < 0.30:
                        self.b(x, 78, z, "dead_bush" if det_hash(x, z, 139) < 0.5 else "fern")

        # Weathered wooden picket/wattle fences (spruce_fence + spruce_wood corner posts)
        # Framing all 4 yards cleanly WITHOUT obstructing the road (Z=2253..2259) or footpaths!
        fence_runs: list[list[tuple[int, int]]] = [
            # NW Selpo West yard fence
            [(-3996, z) for z in range(2242, 2251)],
            # NE Cottage front yard picket fence (west of NE cobble footpath)
            [(x, 2249) for x in range(-3972, -3963)],
            # SW Fortified Farmhouse front fence (split cleanly for 5-block gate X=-3995..-3991)
            [(x, 2262) for x in range(-4003, -3995)],
            [(x, 2262) for x in range(-3990, -3982)],
            [(-4003, z) for z in range(2262, 2272)],
            # SE Rural yard & vegetable garden perimeter fence (open wide around well-house!)
            [(-3979, z) for z in range(2263, 2276)],
            [(x, 2262) for x in range(-3965, -3956)],
            [(-3957, z) for z in range(2262, 2277)],
        ]
        fence_cells: set[tuple[int, int]] = set()
        post_cells: set[tuple[int, int]] = set()
        for run in fence_runs:
            post_cells.add(run[0])
            post_cells.add(run[-1])
            for pt in run:
                fence_cells.add(pt)

        for x, z in sorted(fence_cells):
            if (x, z) in post_cells:
                self.post((x, 78, z), "spruce_wood", axis="y")
            else:
                # Occasional weathered missing/short picket gap for rustic Zone authenticity
                if det_hash(x, z, 149) < 0.10:
                    continue
                self.spruce_fence(
                    x, 78, z,
                    n=(x, z - 1) in fence_cells,
                    s=(x, z + 1) in fence_cells,
                    e=(x + 1, z) in fence_cells,
                    w=(x - 1, z) in fence_cells,
                )

        # Stacked horizontal spruce_wood firewood/timber log pile in SW yard (X=-4001..-3999, Z=2265..2266)
        for lx in (-4001, -4000, -3999):
            self.spruce_wood(lx, 78, 2265, axis="x")
            self.spruce_wood(lx, 78, 2266, axis="x")
        for lx in (-4001, -4000):
            self.collapsible((lx, 79, 2265), "spruce_wood", "up", (10, 10, 10, 10))

        # Weathered Soviet wooden roadside utility pole with crossarm near NE/SE junction
        # (X=-3958, Z=2250, Y=78..85 — spruce_wood, ZERO minecraft:chain!)
        for y in range(78, 86):
            self.spruce_wood(-3958, y, 2250, axis="y")
        for dx in (-1, 1):
            self.post((-3958 + dx, 84, 2250), "spruce_wood", axis="x")
        self.cable(-3958, 83, 2251, axis="y", mount="wall_north")

    # ------------------------------------------------------------------
    # PHASE 7: ROLE-LINKED RURAL ZCRAFT INTERIORS, YARD EQUIPMENT & CLUTTER
    #          (~56 grounded props, clear walkable aisles, props_skipped == 0!)
    # ------------------------------------------------------------------
    def dress_props(self):
        props: list[tuple[str, int, int, int, str, str, str, bool]] = [
            # === A. NW SELPO / POST OFFICE — EXTERIOR & TRADING HALL (11 props) ===
            ("xin_feng_1", -3990, 78, 2250, "south", "nw_selpo_ext", "Soviet rural postbox flush against Selpo storefront west of steps", False),
            ("mu_deng_zi", -3978, 78, 2250, "south", "nw_selpo_ext", "weathered wooden village bench outside Selpo storefront", False),
            ("sfz_lajitong", -3975, 78, 2250, "south", "nw_selpo_ext", "street trash bin beside village bench", False),
            ("dian_xiang_5", -3994, 78, 2244, "west", "nw_selpo_ext", "exterior electrical box feeding west wall cable riser", False),
            ("shou_yin_tai_1", -3989, 79, 2244, "south", "nw_selpo_hall", "village storefront sales counter facing incoming customers", False),
            ("sfz_shouyintai", -3987, 80, 2245, "south", "nw_selpo_hall", "old Soviet cash register resting on solid counter return", False),
            ("chao_shi_huo_jia_1", -3984, 79, 2240, "south", "nw_selpo_hall", "empty rural grocery shelving along north hall wall", False),
            ("sfz_huojiaman", -3991, 79, 2240, "south", "nw_selpo_hall", "shelved rural supplies behind counter in NW corner", False),
            ("sfz_kongshipingui", -3981, 79, 2247, "north", "nw_selpo_hall", "looted food display case beside east storefront window", False),
            ("sfz_zhixiang", -3992, 79, 2247, "east", "nw_selpo_hall", "abandoned postal parcel crate in SW trading corner", False),
            ("sfz_sanluodebaozhi", -3985, 79, 2247, "east", "nw_selpo_hall", "scattered Soviet newspapers near trading hall entrance", False),

            # === B. NW SELPO — BACK POST-OFFICE / MANAGER ROOM (7 props) ===
            ("sfz_zhuozi_2", -3976, 79, 2241, "south", "nw_selpo_office", "postmaster work desk against north office wall", False),
            ("sfz_dengzi", -3977, 79, 2243, "north", "nw_selpo_office", "postmaster wooden stool facing desk", False),
            ("sfz_wenjiangui", -3976, 79, 2246, "west", "nw_selpo_office", "postal ledgers & parcel registry cabinet", False),
            ("sfz_baoxiangui", -3976, 79, 2248, "west", "nw_selpo_office", "small Soviet cash & stamps safe in SE office corner", False),
            ("sfz_gongwenbao", -3978, 79, 2247, "east", "nw_selpo_office", "abandoned postal courier briefcase by partition wall", False),
            ("sfz_wenjian_33", -3978, 79, 2241, "south", "nw_selpo_office", "dropped postal forms beside desk", False),
            ("sfz_laji_4", -3982, 79, 2243, "south", "nw_selpo_hall", "packaging paper & looted wrappers in trading hall aisle", False),

            # === C. NE HALF-COLLAPSED COTTAGE & RUSSIAN STOVE RUIN (11 props) ===
            ("sfz_yiduizhuantou", -3964, 78, 2232, "south", "ne_cottage", "collapsed masonry brick heap west of Russian stove", False),
            ("sfz_dishangsanluodezhuantou", -3962, 78, 2235, "south", "ne_cottage", "scattered fallen stove & wall bricks in central ruin", False),
            ("sfz_dishangsanluodezhuantou", -3966, 78, 2237, "east", "ne_cottage", "broken bricks spilling through collapsed SW wall breach", False),
            ("sfz_dishangsanluodemuban", -3966, 78, 2234, "east", "ne_cottage", "splintered roof planking fallen under exposed rafters", False),
            ("sfz_dishangsanluodemuban", -3963, 78, 2236, "north", "ne_cottage", "fallen roof timber boards inside south ruin", False),
            ("sfz_daoxiadeyigui", -3966, 78, 2230, "south", "ne_cottage", "toppled wooden village wardrobe against north ruin wall", False),
            ("sfz_daoxiadehongdengzi", -3960, 78, 2235, "west", "ne_cottage", "overturned red kitchen stool near stove", False),
            ("sfz_mutouxiangzi", -3957, 78, 2231, "west", "ne_cottage", "dry stalker wooden stash crate sheltered under intact East roof", False),
            ("sfz_gongjuxiang", -3957, 78, 2233, "west", "ne_cottage", "salvager tool case tucked inside intact East bay", False),
            ("sfz_laji_3", -3964, 78, 2234, "south", "ne_cottage", "rotted roof detritus & dust inside ruin", False),
            ("sfz_laji", -3961, 78, 2240, "south", "ne_cottage", "windblown yard debris outside cottage south stoop", False),

            # === D. SW FORTIFIED STALKER FARMHOUSE, PORCH & WOODSHED (17 props) ===
            ("sfz_tiejiachuang", -3997, 78, 2278, "east", "sw_farmhouse", "stalker iron-frame bunk flush against West bedroom wall", False),
            ("sfz_mubanchuang_2", -3995, 78, 2278, "north", "sw_farmhouse", "spare wooden plank cot along South wall", False),
            ("sfz_zaotai", -3989, 78, 2278, "north", "sw_farmhouse", "rural heating/cooking stove aligned directly under brick chimney", False),
            ("sfz_zhuozi", -3992, 78, 2276, "south", "sw_farmhouse", "central stalker planning & dining table", False),
            ("ban_deng_1", -3993, 78, 2274, "south", "sw_farmhouse", "wooden chair facing stalker planning table", False),
            ("sfz_hongsedengzi", -3991, 78, 2278, "north", "sw_farmhouse", "red stool beside table and stove", False),
            ("sfz_laoshishouyinji", -3988, 79, 2273, "west", "sw_farmhouse", "vintage Soviet radio receiver on corner wooden stand fed by cable", False),
            ("sfz_lvsebeibao", -3998, 78, 2276, "east", "sw_farmhouse", "stalker green backpack resting beside iron bunk", False),
            ("sfz_heisebeibao", -3994, 78, 2279, "north", "sw_farmhouse", "black raid backpack tucked by wooden cot", False),
            ("sfz_muxiang", -3989, 78, 2275, "west", "sw_farmhouse", "stalker dry supply chest against East wall", False),
            ("sfz_dishangguantou_1", -3991, 78, 2274, "south", "sw_farmhouse", "empty canned food tins beside planning table", False),
            ("sfz_sanluodeshiwu", -3990, 78, 2277, "west", "sw_farmhouse", "ration wrappers near stove & dining corner", False),
            ("sfz_shuipinglaji", -3996, 78, 2274, "south", "sw_farmhouse", "discarded bottle near west bunk", False),
            ("sfz_dimiandeyifu", -3998, 78, 2274, "east", "sw_farmhouse", "folded stalker jacket in NW bedroom corner", False),
            ("sfz_xiao_sha_qiang", -3997, 78, 2269, "north", "sw_porch", "inner sandbag cover on covered veranda watching road", False),
            ("sfz_mubandui", -3986, 78, 2276, "north", "sw_woodshed", "stacked dry timber & firewood planks tucked against west woodshed wall", False),
            ("sfz_lajidai", -3985, 78, 2270, "north", "sw_yard", "stalker camp garbage sack beside veranda steps", False),

            # === E. SE BARN, WELL-HOUSE & RUSTED RURAL YARD (15 props) ===
            ("sfz_zhuangmanshuilanzi", -3970, 78, 2263, "east", "se_well", "filled water bucket/basket resting beside stone well rim", False),
            ("sfz_suliaop", -3974, 78, 2264, "west", "se_well", "rural plastic water drum next to well-house", False),
            ("sfz_ranhaodetietong", -3977, 78, 2263, "south", "se_yard", "rusted warming fire-barrel at well-yard entrance", False),
            ("gong_zuo_tai_1", -3974, 78, 2270, "east", "se_barn", "rural carpentry & tractor repair bench along West stone barn wall", False),
            ("sfz_diancangbandui", -3974, 78, 2274, "north", "se_barn", "stacked wooden farm pallets under hayloft west bay", False),
            ("sfz_caoduo", -3965, 78, 2269, "north", "se_barn", "dry straw & brush mound in NE barn storage bay", False),
            ("sfz_dishangmeiqiguan", -3973, 78, 2268, "east", "se_barn", "rusted gas cylinder beside barn workbench", False),
            ("sfz_dishangsanluodemuban", -3964, 78, 2271, "west", "se_barn", "fallen roof boards directly beneath SE barn roof breach", False),
            ("sfz_laji_4", -3971, 78, 2271, "south", "se_barn", "wood shavings & barn floor clutter near repair bench", False),
            ("guo_s_hi_dai_1", -3970, 82, 2274, "north", "se_barn_loft", "stacked burlap grain & fodder sacks centered under hayloft ridge", False),
            ("wc_1", -3959, 78, 2275, "north", "se_yard", "weathered village outhouse tucked privately behind SE garden fence", False),
            ("you_tong_1", -3977, 78, 2271, "west", "se_yard", "rusted fuel/oil drums stacked outside West barn wall", False),
            ("sfz_youtong", -4001, 78, 2268, "east", "sw_yard", "rusted village oil drum beside SW yard log stack", False),
            ("sfz_luntai", -3977, 78, 2266, "south", "se_yard", "upright old tractor tire beside barn entrance", False),
            ("sfz_luntai_2", -4000, 78, 2263, "north", "sw_yard", "flat worn tire inside SW yard picket fence", False),
            ("sfz_dishangdeqiyoutong", -3978, 78, 2273, "east", "se_yard", "red fuel jerrycan beside rusted barn oil drums", False),
        ]

        for pid, x, py, z, facing, area, role, ceiling in props:
            self.place_prop(pid, x, py, z, facing, area=area, role=role, ceiling=ceiling)

    # ------------------------------------------------------------------
    # PHASE 8: STATIC SAFETY, BOUNDARY, GROUNDING & WALKABILITY VALIDATION
    # ------------------------------------------------------------------
    def validate(self):
        # 1. Verify EVERY edit is strictly inside EDIT_BOUNDS and contains ZERO banned blocks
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

        # 3. Verify Central East-West road (Z=2254..2258, X=-4006..-3956) is 100% open & unobstructed!
        for x in range(EDIT_BOUNDS[0], EDIT_BOUNDS[1] + 1):
            for z in range(2254, 2259):
                assert self.is_full_solid_support((x, 77, z)), f"Road hole at {(x, 77, z)}: {self.cur_name((x, 77, z))}"
                for y in (78, 79, 80):
                    assert self.cur_name((x, y, z)) in AIR | PLANTS, f"Road obstruction at {(x, y, z)}: {self.cur_name((x, y, z))}"

        # 4. Verify static player walkability BFS from West Road Entry to East Road Exit + EVERY interior & yard!
        def walkable_air(pos: tuple[int, int, int]) -> bool:
            n = self.cur_name(pos)
            if n in AIR | PLANTS:
                return True
            if n in ("minecraft:ladder", "minecraft:stone_button", "minecraft:polished_blackstone_button", "raidpack:bunker_cable"):
                return True
            if n.startswith("zcraft_decorations:"):
                pid = n.split(":", 1)[1]
                if pid in (
                    "sfz_laji", "sfz_laji_3", "sfz_laji_4", "sfz_laji_5",
                    "sfz_sanluodebaozhi", "sfz_shuipinglaji", "sfz_dishangguantou_1",
                    "sfz_sanluodeshiwu", "sfz_dishangsanluodezhuantou",
                    "sfz_dishangsanluodemuban", "sfz_wenjian_33", "sfz_dimiandeyifu",
                ):
                    return True
            return False

        def standable(pos: tuple[int, int, int]) -> bool:
            x, y, z = pos
            if not (EDIT_BOUNDS[0] <= x <= EDIT_BOUNDS[1] and 77 <= y <= 84 and EDIT_BOUNDS[4] <= z <= EDIT_BOUNDS[5]):
                return False
            below_n = self.cur_name((x, y - 1, z))
            if below_n in AIR | PLANTS or below_n in ("minecraft:water", "minecraft:spruce_fence"):
                return False
            if not walkable_air((x, y, z)) or not walkable_air((x, y + 1, z)):
                return False
            return True

        start = (-4005, 78, 2256)
        assert standable(start), f"Start on West Road not standable: {start}"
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
            "road_east_exit": (-3957, 78, 2256),
            "nw_selpo_porch": (-3984, 79, 2250),
            "nw_selpo_trading_hall": (-3984, 79, 2244),
            "nw_selpo_back_office": (-3977, 79, 2244),
            "ne_cottage_ruin_hearth": (-3962, 78, 2234),
            "ne_cottage_intact_east_bay": (-3958, 78, 2234),
            "sw_farmhouse_veranda": (-3993, 78, 2270),
            "sw_farmhouse_interior": (-3993, 78, 2275),
            "sw_woodshed": (-3984, 78, 2274),
            "se_well_square": (-3972, 78, 2261),
            "se_barn_interior": (-3969, 78, 2270),
            "se_barn_hayloft": (-3967, 82, 2273),
            "se_vegetable_garden": (-3959, 78, 2268),
        }
        for label, tgt in targets.items():
            assert tgt in seen, f"Unreachable target {label} at {tgt}!"

        self.stats["reachable_stand_cells"] = len(seen)
        self.stats["verified_targets"] = len(targets)

    def build(self):
        self.clear_and_grade()
        self.build_road_and_paths()
        self.build_nw_selpo()
        self.build_ne_collapsed_cottage()
        self.build_sw_fortified_farmhouse()
        self.build_se_barn_well_and_yard()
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
            plan = VillagePlan(view).build()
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
                "location": "Центральная деревушка (Хутор на Свалке / Central Village)",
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
            with tempfile.TemporaryDirectory(prefix="svalka-village-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-village-rebuild-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".village-", suffix=".tmp", dir=p.parent)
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
