"""Architectural Concept Rebuild: Подстанция и электромастерская РЭС
(Svalka Regional High-Voltage Substation & Electrical Repair Complex)
in saves/projecty-world (`X[-3870..-3794], Z[2614..2668]`).

Replaces the small, plain salvage-yard sheds with a monumental, multi-layered
S.T.A.L.K.E.R. Soviet industrial electrical landmark:
  1. Monumental Brick-and-Concrete Switchgear & Transformer Hall (NW Quadrant):
     - Two-story weathered brick hall with rhythmic concrete pilasters, tall recessed
       industrial steel-muntin window bays, hazard-striped vehicle loading portal with
       cantilevered tapered FramedBlocks concrete rain canopy, watertight pitched
       FramedBlocks corrugated-steel roof crowned by a raised clerestory monitor
       skylight lantern, monolithic haunched interior concrete ceiling girders
       (0/16 step!), North Relay & Control Mezzanine (preserving legacy inventories),
       and continuous wall/ceiling `raidpack:bunker_cable` trays.
  2. Outdoor High-Voltage Transformer Yard / ОРУ (NE Quadrant):
     - Two massive multi-part industrial power transformers (ribbed steel oil tanks,
       cooling radiator fins, chamfered conservator drums, ceramic HV bushings) inside
       a beveled FramedBlocks concrete oil-containment bund basin with steel drainage
       grates, separated by a sculptural angled FramedBlocks concrete blast-divider
       firewall fin, crowned by a tall steel-and-concrete lattice HV portal gantry
       frame with lightning spires, overhead busbar bridge, and `raidpack:bunker_cable`
       droppers.
  3. Fortified Concrete Bunker Entry Hood, Sunken Cable Trench & Vaulted Underground
     Brick T-Gallery (`Y=64..77`):
     - Unseals and connects BOTH the West Underground Tunnel (`Z=2644..2646, Y=69..71`,
       preserving the original iron door and westward tunnel continuity) under a
       battered-concrete FramedBlocks bunker entry hood with overhead armored cable
       trays AND the deep Underground Brick T-Gallery (`X[-3860..-3800], Y=65..67`),
       upgraded with vaulted FramedBlocks ribs/45-deg haunches, continuous wall-mounted
       `raidpack:bunker_cable` racks, and a full walkable subterranean loop linking
       the Main Hall basement stairs through the T-gallery and South Branch up into
       the upgraded Sunken Cable Inspection Trench.
  4. Ruined SE Brick Generator Annex & SW Open Cable/Pipe Yard:
     - Partially collapsed red-brick auxiliary generator shed with exposed concrete
       lintels, slanted collapsed FramedBlocks roof slab, hanging rebar, rubble fan,
       and backup diesel generator; plus a cantilevered open cable/pipe shelter in
       the SW yard.
  5. Continuous 3D Volumetric Soviet Perimeter Fence & Gateways:
     - `sovitwallbot` + `sovitwalltop` + `sfz_tiesiwang` panels between monumental
       beveled `stone_bricks`/`gray_wool` concrete piers, wide East Vehicle Gate with
       overhead steel gantry beam & barriers, South Service Exit, and West Tactical
       Breach. Strictly preserves all surrounding trees and blends edges smoothly.

Dry-run is the default; `--apply` requires Minecraft closed and writes transactionally
under exclusive `session.lock`, with SHA-256 backup, block journal, refreshed MCA
chunk timestamps, `isLightOn=0`, read-back verification, and protected template check.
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

# Strict outer edit boundary (surface compound + full underground T-gallery to X=-3800)
BOUNDS = (-3870, -3794, 64, 90, 2614, 2668)

PLANTS = {
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:oxeye_daisy",
    "minecraft:vine",
    "minecraft:cobweb",
}

FORBIDDEN_OUTPUTS = {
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
    "minecraft:redstone_torch",
    "minecraft:redstone_wall_torch",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
    "minecraft:jack_o_lantern",
    "minecraft:end_rod",
    "minecraft:light",
    "zcraft_decorations:sfz_cslupai_2",
    "zcraft_decorations:sfz_cslupai_3",
}

NON_SOLID_SUPPORT = AIR | PLANTS | {
    FRAME,
    "minecraft:iron_bars",
    "minecraft:glass_pane",
    "minecraft:gray_stained_glass_pane",
    "minecraft:andesite_wall",
    "minecraft:cobblestone_wall",
    "minecraft:stone_brick_wall",
    "minecraft:iron_door",
    "minecraft:water",
    "minecraft:lava",
    "raidpack:bunker_cable",
    "zcraft_decorations:collision_proxy",
}

TREE_SUFFIXES = ("_log", "_wood", "_leaves")


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def in_bounds(pos: tuple[int, int, int]) -> bool:
    x, y, z = pos
    x0, x1, y0, y1, z0, z1 = BOUNDS
    return x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


class ElectricalComplexPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.perimeter_panels = 0
        self.inventory_sources: dict[tuple[int, int, int], tuple[dict, dict]] = {}
        self.relocations: list[dict] = []
        self.shapes: dict = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

        # Pre-load all chunks in bounds and capture legacy inventory containers
        x0, x1, y0, y1, z0, z1 = BOUNDS
        for cx in range((x0 // 16) * 16, x1 + 16, 16):
            for cz in range((z0 // 16) * 16, z1 + 16, 16):
                view.root(cx, cz)
        for pos, be in list(view.entities.items()):
            if in_bounds(pos) and get(be, "id") in ("minecraft:chest", "minecraft:dispenser"):
                self.inventory_sources[pos] = (copy.deepcopy(view.block(pos)), copy.deepcopy(be))

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def cur_be(self, pos: tuple[int, int, int]) -> dict | None:
        if pos in self.edits:
            return self.bes.get(pos)
        return self.view.entities.get(pos)

    def _check_allowed_output(self, pos: tuple[int, int, int], blk: dict):
        assert in_bounds(pos), f"Out of strict Electrical Yard bounds: {pos}"
        old = self.orig_name(pos)
        assert not old.endswith(TREE_SUFFIXES), f"Refusing to overwrite surrounding tree {old} at {pos}"
        # Never touch eastern forest surface/trees above Y=70
        if pos[0] >= -3817 and pos[1] >= 71:
            raise AssertionError(f"Refusing surface edit in eastern forest at {pos}")
        n = get(blk, "Name")
        assert n not in FORBIDDEN_OUTPUTS, f"Banned output block {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign banned: {n} at {pos}"
        if n.startswith("minecraft:") and (n.endswith("_log") or n.endswith("_wood")):
            assert n == "minecraft:spruce_wood", f"Only minecraft:spruce_wood allowed for logs/beams, got {n}"

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        self._check_allowed_output(pos, blk)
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

    def frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
    ):
        full_mat = material if ":" in material else "minecraft:" + material
        assert full_mat not in FORBIDDEN_OUTPUTS, f"Banned camo material {full_mat}"
        x, y, z = pos
        self.put(
            pos,
            make_collapsible_state(face, rot_split=rot_split),
            make_collapsible_be(x, y, z, material, face, depths, props=props),
        )
        self.stats["framed_blocks"] += 1

    def haunch(
        self,
        pos: tuple[int, int, int],
        wall_side: str,
        material: str,
        top_depth: int = 16,
        bot_depth: int = 0,
    ):
        if wall_side == "north":
            self.frame(pos, material, "south", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "south":
            self.frame(pos, material, "north", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "west":
            self.frame(pos, material, "east", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "east":
            self.frame(pos, material, "west", (top_depth, bot_depth, bot_depth, top_depth))
        else:
            raise ValueError(wall_side)

    def cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self.put(pos, state("raidpack:bunker_cable", axis=axis, mount=mount))
        self.stats["bunker_cables"] += 1

    def iron_bars(self, x: int, y: int, z: int, *, n=False, s=False, e=False, w=False):
        self.b(
            x, y, z, "iron_bars",
            north=str(bool(n)).lower(),
            south=str(bool(s)).lower(),
            east=str(bool(e)).lower(),
            west=str(bool(w)).lower(),
            waterlogged="false",
        )

    def stairs(self, x: int, y: int, z: int, mat: str, facing: str, half: str = "bottom"):
        self.b(x, y, z, mat, facing=facing, half=half, shape="straight", waterlogged="false")

    def is_full_solid_support(self, pos: tuple[int, int, int]) -> bool:
        n = self.cur_name(pos)
        if n in NON_SOLID_SUPPORT:
            return False
        if n.endswith("_slab") or n.endswith("_stairs") or n.endswith("_wall") or n.endswith("_fence"):
            return False
        if n.startswith("zcraft_decorations:"):
            return False
        return True

    def place_zcraft(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        zone: str = "",
        role: str = "",
        count_prop: bool = True,
        allow_fence_top: bool = False,
    ) -> bool:
        full_id = "zcraft_decorations:" + pid
        assert full_id not in FORBIDDEN_OUTPUTS, f"Banned ZCraft prop: {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape in shape_cache_v1.json.gz: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        # 1. All occupied 3D cells must be clear air/plants
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if not in_bounds(q):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "zone": zone, "why": f"oob@{q}"})
                return False
            qn = self.cur_name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "zone": zone, "why": f"occupied:{qn}@{q}"})
                return False

        # 2. Every base cell (dy == 0) must sit on a full solid block at py - 1
        #    (except stacked 3D Soviet perimeter modules: sovitwalltop on sovitwallbot, sfz_tiesiwang on sovitwalltop)
        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            bn = self.cur_name(below)
            if allow_fence_top and (
                (pid == "sovitwalltop" and bn == "zcraft_decorations:sovitwallbot")
                or (pid == "sfz_tiesiwang" and bn == "zcraft_decorations:sovitwalltop")
            ):
                continue
            if not self.is_full_solid_support(below):
                self.skipped_props.append({
                    "id": pid,
                    "pos": [x, py, z],
                    "zone": zone,
                    "why": f"non_solid_support:{bn}@{below}",
                })
                return False

        # 3. Place anchor + exact collision proxies
        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if q == anchor:
                self.put(q, state(full_id, facing=facing))
            else:
                self.put(
                    q,
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, q[0]),
                        "y": (3, q[1]),
                        "z": (3, q[2]),
                        "Origin": (4, packed_position(anchor)),
                        "BlockName": (8, pid),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        if count_prop:
            self.prop_log.append({
                "id": pid,
                "pos": list(anchor),
                "facing": facing,
                "zone": zone,
                "role": role,
                "cells": len(cells),
            })
            self.stats["zcraft_props"] += 1
        else:
            self.perimeter_panels += 1
        return True

    def relocate_inventory(self, old_pos: tuple[int, int, int], new_pos: tuple[int, int, int]):
        assert old_pos in self.inventory_sources, f"Legacy inventory source missing: {old_pos}"
        blk, be = copy.deepcopy(self.inventory_sources[old_pos])
        assert self.cur_name(new_pos) in AIR, f"Relocation target blocked: {new_pos} ({self.cur_name(new_pos)})"
        assert self.is_full_solid_support((new_pos[0], new_pos[1] - 1, new_pos[2])), (
            f"Relocation target ungrounded: {new_pos}"
        )
        be["x"] = (3, new_pos[0])
        be["y"] = (3, new_pos[1])
        be["z"] = (3, new_pos[2])
        self.put(new_pos, blk, be)
        self.relocations.append({"before": list(old_pos), "after": list(new_pos), "id": get(be, "id")})

    # =========================================================================
    # PHASE 1: SITE DEMOLITION & GRADED COMPOUND APRON (ZERO TREE EDITS!)
    # =========================================================================
    def clear_and_grade_compound(self):
        # Clear all old surface structures inside compound X[-3864..-3821], Z[2620..2663], Y[74..86]
        self.fill(-3864, -3821, 74, 86, 2620, 2663, "air")

        # Grade compound pad at Y=73 with weathered asphalt, cracked concrete & industrial gravel
        for x in range(-3864, -3820):
            for z in range(2620, 2664):
                # Fill support sub-base at Y=72 unless inside underground stair cuts
                in_stair_cut = (
                    (-3860 <= x <= -3859 and 2630 <= z <= 2635)
                    or (-3860 <= x <= -3854 and 2645 <= z <= 2647)
                    or (-3837 <= x <= -3831 and 2646 <= z <= 2658)
                )
                if not in_stair_cut:
                    if self.orig_name((x, 72, z)) in AIR | PLANTS:
                        self.b(x, 72, z, "dirt")
                    if self.orig_name((x, 71, z)) in AIR | PLANTS:
                        self.b(x, 71, z, "dirt")

                h = det_hash(x, z, 11)
                # Perimeter fence foundation strip
                if x in (-3864, -3821) or z in (2620, 2663):
                    mat = "stone_bricks" if h < 0.72 else "andesite"
                # Main vehicle drive (East gate -> central yard -> South exit & West breach)
                elif (
                    (-3842 <= x <= -3821 and 2638 <= z <= 2646)
                    or (-3846 <= x <= -3838 and 2636 <= z <= 2663)
                    or (-3864 <= x <= -3842 and 2644 <= z <= 2651)
                    or (-3864 <= x <= -3861 and 2633 <= z <= 2644)
                ):
                    if h < 0.56:
                        mat = "smooth_stone"
                    elif h < 0.74:
                        mat = "clay"  # damp dark asphalt wear/puddle stain
                    elif h < 0.88:
                        mat = "cobblestone"
                    else:
                        mat = "gravel"
                # Outer neglected verge strips inside fence
                elif z in (2621, 2622) or x in (-3863, -3862) or x == -3822:
                    mat = "gravel" if h < 0.50 else ("coarse_dirt" if h < 0.78 else "grass_block")
                else:
                    mat = "smooth_stone" if h < 0.65 else ("cobblestone" if h < 0.85 else "gravel")

                if mat == "grass_block":
                    self.b(x, 73, z, "grass_block", snowy="false")
                else:
                    self.b(x, 73, z, mat)

        # Smooth exterior gate approach aprons (strictly preserving trees & eastern hillside)
        # East vehicle gate apron (X=-3820..-3818, Z=2639..2645)
        for x in range(-3820, -3817):
            for z in range(2639, 2646):
                for y in range(74, 78):
                    if not self.orig_name((x, y, z)).endswith(TREE_SUFFIXES):
                        self.b(x, y, z, "air")
                h = det_hash(x, z, 21)
                self.b(x, 73, z, "gravel" if h < 0.72 else "cobblestone")
        # South service gate apron (X=-3846..-3843, Z=2664..2665)
        for x in range(-3846, -3842):
            for z in (2664, 2665):
                for y in range(75, 78):
                    if not self.orig_name((x, y, z)).endswith(TREE_SUFFIXES):
                        self.b(x, y, z, "air")
                self.b(x, 74, z, "air")
                self.b(x, 73, z, "gravel")
        # West breach exterior threshold (X=-3865, Z=2637..2640)
        for z in range(2637, 2641):
            for y in range(74, 77):
                if not self.orig_name((-3865, y, z)).endswith(TREE_SUFFIXES):
                    self.b(-3865, y, z, "air")
            self.b(-3865, 73, z, "gravel")

        self.stats["phase1_graded"] += 1

    # =========================================================================
    # PHASE 2: MONUMENTAL SWITCHGEAR & TRANSFORMER HALL (X[-3861..-3843], Z[2623..2643])
    # =========================================================================
    def build_switchgear_hall(self):
        x0, x1 = -3861, -3843
        z0, z1 = 2623, 2643
        pilaster_z = {2623, 2627, 2631, 2635, 2639, 2643}
        pilaster_x = {-3861, -3857, -3852, -3847, -3843}

        # 2A. Interior Concrete Floor & Central Cable Grate Trench (Y=73)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                if x == -3850 and 2629 <= z <= 2641:
                    self.b(x, 73, z, "orange_concrete")  # steel floor grating trench
                else:
                    h = det_hash(x, z, 31)
                    mat = "smooth_stone" if h < 0.72 else ("clay" if h < 0.88 else "andesite")
                    self.b(x, 73, z, mat)

        # 2B. Perimeter Brick-and-Concrete Pilaster Walls (Y=74..80)
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_we = x in (x0, x1)
                on_ns = z in (z0, z1)
                if not (on_we or on_ns):
                    continue
                is_pilaster = (on_we and z in pilaster_z) or (on_ns and x in pilaster_x)
                for y in range(74, 81):
                    if y == 80:
                        mat = "chiseled_quartz_block"  # continuous upper concrete cornice frieze
                    elif is_pilaster:
                        mat = "magenta_wool" if y == 74 else "gray_wool"  # brutalist vertical pilasters
                    elif y == 74:
                        mat = "magenta_wool" if (x + z) % 3 else "andesite"  # damp concrete plinth
                    else:
                        mat = "cracked_stone_bricks" if det_hash(x, z * 7 + y, 37) < 0.14 else "bricks"
                    self.b(x, y, z, mat)

        # 2C. Tall Recessed Industrial Steel-Muntin Windows (Y=75..78)
        def window_we(wx: int, zs: tuple[int, ...], y_lo: int = 75, y_hi: int = 78):
            for z in zs:
                # Beveled rain sill at Y=74
                self.b(wx, 74, z, "chiseled_stone_bricks")
                for y in range(y_lo, y_hi + 1):
                    # Alternate dark steel muntin bar on middle row for authentic factory sash look
                    if y == y_lo + 1 and len(zs) >= 3 and z == zs[len(zs) // 2]:
                        self.iron_bars(wx, y, z, n=True, s=True)
                    else:
                        self.b(wx, y, z, "gray_stained_glass")

        def window_ns(wz: int, xs: tuple[int, ...], y_lo: int = 76, y_hi: int = 78):
            for x in xs:
                self.b(x, y_lo - 1, wz, "chiseled_stone_bricks")
                for y in range(y_lo, y_hi + 1):
                    self.b(x, y, wz, "gray_stained_glass")

        # West facade tall factory windows
        window_we(x0, (2624, 2625, 2626), 75, 78)
        window_we(x0, (2628, 2629, 2630), 75, 78)
        window_we(x0, (2636, 2637, 2638), 75, 78)
        window_we(x0, (2640, 2641, 2642), 75, 78)
        # East facade tall factory windows (flanking the central loading portal!)
        window_we(x1, (2624, 2625, 2626), 75, 78)
        window_we(x1, (2636, 2637, 2638), 75, 78)
        window_we(x1, (2640, 2641, 2642), 75, 78)
        # North & South gable windows
        window_ns(z0, (-3856, -3855, -3854, -3853), 76, 78)
        window_ns(z0, (-3851, -3850, -3849, -3848), 76, 78)
        window_ns(z1, (-3856, -3855, -3854, -3853), 77, 78)
        window_ns(z1, (-3851, -3850, -3849, -3848), 77, 78)

        # 2D. Portals & Cantilevered Tapered Concrete Loading Canopy
        # East Main Vehicle Loading Portal (X=-3843, Z=2630..2634, Y=74..77 — 5W x 4H!)
        self.fill(x1, x1, 74, 77, 2630, 2634, "air")
        for pz in (2629, 2635):
            self.b(x1, 74, pz, "emerald_ore")  # Soviet yellow-black hazard portal jamb
            self.b(x1, 75, pz, "emerald_ore")
            self.b(x1, 76, pz, "gray_wool")
            self.b(x1, 77, pz, "gray_wool")
        # Cantilevered tapered FramedBlocks concrete rain canopy over East Portal (Y=78, X=-3842..-3841)
        for z in range(2629, 2636):
            self.frame((-3842, 78, z), "chiseled_quartz_block", "up", (10, 10, 6, 6))
            self.frame((-3841, 78, z), "chiseled_quartz_block", "up", (6, 6, 3, 3))
        for cz in (2629, 2635):
            # Tapered concrete corbel brackets attached to East wall X=-3843
            self.frame((-3842, 77, cz), "gray_wool", "east", (16, 2, 2, 16))

        # South Personnel Portal (Z=2643, X=-3851..-3849, Y=74..76)
        self.fill(-3851, -3849, 74, 76, z1, z1, "air")
        for px in (-3852, -3848):
            self.b(px, 74, z1, "chiseled_stone_bricks")
        # Sleek cantilevered rain awning over South Personnel Portal (Y=77, Z=2644)
        for x in range(-3852, -3847):
            self.frame((x, 77, 2644), "chiseled_quartz_block", "up", (9, 4, 4, 9))

        # West Emergency Exit (X=-3861, Z=2633..2634, Y=74..76)
        self.fill(x0, x0, 74, 76, 2633, 2634, "air")

        # 2E. Watertight Pitched FramedBlocks Roof + Stepped Gables + Clerestory Monitor Lantern (Y=80..85)
        # Solid 16/16 outer ceiling soffit beams at Y=80 along X=-3860..-3856 and X=-3848..-3844
        # (supports monolithic girders & ceiling cables cleanly with zero gaps!)
        for z in range(z0 + 1, z1):
            for x in list(range(x0 + 1, -3855)) + list(range(-3848, x1)):
                self.b(x, 80, z, "stone_bricks" if z in pilaster_z else "stone")
        # Transverse solid structural roof beams at Y=80 across center monitor span at pilaster lines
        for z in (2627, 2631, 2635, 2639):
            for x in range(-3855, -3848):
                self.b(x, 80, z, "gray_wool")
        # Also solid end-bay ceiling panels at Y=80 (Z=2624..2625 and Z=2641..2642)
        for z in (2624, 2625, 2641, 2642):
            for x in range(-3855, -3848):
                self.b(x, 80, z, "stone")

        # Outer pitched corrugated-steel FramedBlocks roof slopes at Y=81 (X=-3862..-3856 & X=-3848..-3842)
        # Watertight heights across West slope (vx offsets 0..7): 3 -> 5 -> 7 -> 9 -> 11 -> 13 -> 15 -> 16
        west_h = [3, 5, 7, 9, 11, 13, 15, 16]
        east_h = list(reversed(west_h))
        for z in range(z0, z1 + 1):
            is_rib = z in pilaster_z
            roof_mat = "nether_bricks" if is_rib else "cyan_terracotta"
            for i, x in enumerate(range(-3862, -3855)):
                dw, de = west_h[i], west_h[i + 1]
                self.frame((x, 81, z), roof_mat, "up", (dw, dw, de, de))
            for i, x in enumerate(range(-3848, -3841)):
                dw, de = east_h[i], east_h[i + 1]
                self.frame((x, 81, z), roof_mat, "up", (dw, dw, de, de))
        # Flat deck continuation at Y=81 for North/South end caps outside clerestory (Z=2623..2625, Z=2641..2643)
        for z in (2623, 2624, 2625, 2641, 2642, 2643):
            for x in range(-3855, -3848):
                self.b(x, 81, z, "cyan_terracotta")

        # Stepped Soviet Brutalist Gable Parapet on North (Z=2623) and South (Z=2643) facades
        for gz in (z0, z1):
            for x in range(-3861, -3842):
                if -3856 <= x <= -3848:
                    self.b(x, 81, gz, "bricks" if x not in (-3856, -3848) else "gray_wool")
                    self.b(x, 82, gz, "chiseled_quartz_block")
                    self.frame((x, 83, gz), "chiseled_quartz_block", "up", (5, 5, 5, 5))
                elif x in (-3861, -3843):
                    self.b(x, 81, gz, "gray_wool")
                    self.frame((x, 82, gz), "chiseled_quartz_block", "up", (6, 6, 6, 6))
                else:
                    # Sloped gable parapet coping matching roof rise!
                    if x < -3856:
                        idx = x - (-3862)
                        dw, de = min(16, west_h[idx] + 4), min(16, west_h[idx + 1] + 4)
                    else:
                        idx = x - (-3848)
                        dw, de = min(16, east_h[idx] + 4), min(16, east_h[idx + 1] + 4)
                    self.b(x, 81, gz, "bricks")
                    self.frame((x, 82, gz), "chiseled_quartz_block", "up", (dw // 2, dw // 2, de // 2, de // 2))

        # Raised Clerestory Monitor Skylight Lantern (X=-3855..-3849, Z=2626..2640, Y=81..84)
        for z in range(2626, 2641):
            for wx in (-3855, -3849):
                self.b(wx, 81, z, "gray_wool")
                if z in (2626, 2631, 2635, 2640):
                    self.b(wx, 82, z, "gray_wool")
                elif z % 2 == 0:
                    self.b(wx, 82, z, "gray_stained_glass")
                else:
                    self.iron_bars(wx, 82, z, n=True, s=True)
        for gz in (2626, 2640):
            for x in range(-3854, -3849):
                self.b(x, 81, gz, "bricks")
                self.b(x, 82, gz, "gray_wool" if x in (-3854, -3850) else "cyan_terracotta")
        # Watertight pitched monitor roof at Y=83 (X=-3856..-3848, ridge along X=-3852!)
        mon_h = [2, 6, 10, 14, 16, 16, 14, 10, 6, 2]  # 9 cells: X=-3856..-3848
        for z in range(2626, 2641):
            is_rib = z in (2626, 2631, 2635, 2640)
            mmat = "nether_bricks" if is_rib else "cyan_terracotta"
            for i, x in enumerate(range(-3856, -3847)):
                dw, de = mon_h[i], mon_h[i + 1]
                self.frame((x, 83, z), mmat, "up", (dw, dw, de, de))
            # Crisp ridge cap along X=-3852 at Y=84
            self.frame((-3852, 84, z), "nether_bricks", "up", (2, 2, 2, 2))

        # 2F. Monolithic Haunched Interior Ceiling Girders over Double-Height Hall Bays (Y=79, face='down', 0/16 step!)
        #     (Mezzanine Z=2624..2627 keeps full clear Y=78..79 headroom under flush Y=80 ceiling beam!)
        for gz in (2631, 2635, 2639):
            for x in range(x0 + 1, x1):
                if x == x0 + 1:
                    depths = (16, 16, 8, 8)  # West haunch flush into West wall
                elif x == x1 - 1:
                    depths = (8, 8, 16, 16)  # East haunch flush into East wall
                else:
                    depths = (8, 8, 8, 8)    # Monolithic span
                self.frame((x, 79, gz), "chiseled_quartz_block", "down", depths)

        # Unlit Soviet fluorescent fixtures embedded flush in Y=80 outer ceiling bays (ZERO vanilla light!)
        for z in (2629, 2633, 2637):
            for x in (-3858, -3846):
                self.b(x, 80, z, "redstone_lamp", lit="false")

        # Overhead bridge-crane steel monorail along X=-3852 (Y=78, bolted under Y=79/80 girders!)
        for z in range(2629, 2642):
            self.frame((-3852, 78, z), "black_concrete", "down", (6, 6, 6, 6))
            if z not in (2631, 2635, 2639):
                self.b(-3852, 79, z, "cyan_terracotta")  # monorail hanger web

        # 2G. North Relay & Control Mezzanine (X[-3860..-3844], Z[2624..2627], solid deck at Y=77!)
        # 3 full blocks headroom below (Y=74..76) AND 3 full blocks headroom above (Y=78..80)!
        for x in range(-3860, -3843):
            for z in range(2624, 2628):
                self.b(x, 77, z, "smooth_stone" if z < 2627 else "chiseled_stone_bricks")
        # Support steel/concrete columns under mezzanine edge (Z=2627) with haunched brackets
        for cx in (-3856, -3852, -3847):
            for y in (74, 75, 76):
                self.b(cx, y, 2627, "gray_wool")
            # Flush 45-deg corbel brackets under mezzanine lip at Z=2628, Y=76
            self.frame((cx, 76, 2628), "gray_wool", "south", (14, 0, 0, 14))
        # Waist-high industrial iron_bars guardrail along mezzanine front edge (Z=2627, Y=78, open at stair X=-3845..-3844!)
        for x in range(-3860, -3845):
            self.iron_bars(x, 78, 2627, e=(x < -3846), w=(x > -3860))
        # Clean concrete stairs rising from 1F (Z=2631, Y=74) north onto Mezzanine (Z=2628, Y=77) along X=-3845..-3844
        for step, sz in enumerate((2631, 2630, 2629, 2628)):
            sy = 74 + step
            for sx in (-3845, -3844):
                for fy in range(74, sy):
                    self.b(sx, fy, sz, "stone_bricks")
                self.stairs(sx, sy, sz, "stone_brick_stairs", facing="north")
                for cy in range(sy + 1, min(80, sy + 4)):
                    self.b(sx, cy, sz, "air")
        # Low partition wall separating Relay Parts Alcove under West mezzanine (X=-3852, Z=2624..2626, Y=74..76)
        for z in (2624, 2625):
            for y in (74, 75, 76):
                self.b(-3852, y, z, "stone_bricks")

        # 2H. Continuous `raidpack:bunker_cable` Network Inside Switchgear Hall
        # Ceiling perforated trays bolted directly under solid Y=80 ceiling along X=-3858 & X=-3846 (clear of mezz stairs!)
        for z in range(2628, 2642):
            if z not in (2631, 2635, 2639):  # girders occupy Y=79 on those Z lines
                self.cable((-3858, 79, z), "z", "ceiling")
                self.cable((-3846, 79, z), "z", "ceiling")
        # Wall-mounted cable bus running continuously along West wall (X=-3860, Y=78, Z=2628..2642)
        for z in range(2628, 2643):
            if z not in (2633, 2634):  # clear West exit
                self.cable((-3860, 78, z), "z", "wall_west")
        # Vertical armored drops entering cleanly into the tops of switchgear cabinets (Y=76..77 above 2-tall cabinets, Y=75..76 above 1-tall!)
        for y in (76, 77):
            self.cable((-3860, y, 2639), "y", "wall_west")
            self.cable((-3844, y, 2639), "y", "wall_east")
        self.cable((-3857, 75, 2642), "y", "wall_south")
        # Horizontal wall cable along South interior wall (Z=2642, Y=76, X=-3859..-3853) feeding Bunker Hood exit!
        for x in range(-3859, -3852):
            self.cable((x, 76, 2642), "x", "wall_south")

        self.stats["phase2_switchgear_hall"] += 1

    # =========================================================================
    # PHASE 3: OUTDOOR HIGH-VOLTAGE TRANSFORMER YARD — ОРУ (X[-3838..-3823], Z[2623..2637])
    # =========================================================================
    def build_transformer_yard(self):
        # 3A. Oil-Containment Gravel Basin + Drainage Grates + Low Beveled Bund Curb
        for x in range(-3838, -3822):
            for z in range(2623, 2638):
                h = det_hash(x, z, 51)
                self.b(x, 73, z, "gravel" if h < 0.72 else "cobblestone")
        # Steel oil-drainage grates ringing both transformer pads
        for pad_x0, pad_x1 in ((-3836, -3833), (-3828, -3825)):
            for x in range(pad_x0 - 1, pad_x1 + 2):
                for z in (2626, 2633):
                    self.b(x, 73, z, "orange_concrete")
            for z in range(2627, 2633):
                for x in (pad_x0 - 1, pad_x1 + 1):
                    if x != -3831:  # firewall sits at X=-3831
                        self.b(x, 73, z, "orange_concrete")

        # Low 6/16 beveled FramedBlocks concrete oil-containment bund curb around perimeter (Y=74)
        for x in range(-3838, -3822):
            for z in (2623, 2637):
                if z == 2637 and -3832 <= x <= -3830:
                    continue  # 3-wide front service access threshold
                self.frame((x, 74, z), "chiseled_stone_bricks", "up", (6, 6, 6, 6))
        for z in range(2624, 2637):
            for x in (-3838, -3823):
                self.frame((x, 74, z), "chiseled_stone_bricks", "up", (6, 6, 6, 6))
        # Protective industrial steel railing along North/West/East edges of live HV yard (Y=75 on curb)
        # Wait: iron_bars on top of 6/16 curb would float visually; keep bund curb clean & unobstructed,
        # and run low safety fence on FULL solid perimeter piers at Z=2622 or keep the crisp concept-art
        # concrete bund wall (concept art has a clean continuous concrete bund wall without extra fence!).

        # 3B. Sculptural Angled FramedBlocks Concrete Blast-Divider Firewall Fin (X=-3831, Z=2625..2635, Y=74..80)
        for z in range(2626, 2635):
            self.b(-3831, 74, z, "magenta_wool")
            for y in range(75, 80):
                self.b(-3831, y, z, "gray_wool" if z in (2626, 2630, 2634) else "stone_bricks")
            # Beveled pitched concrete coping cap at Y=80 (ridges along center X=-3831)
            self.frame((-3831, 80, z), "chiseled_quartz_block", "up", (6, 6, 6, 6))
        # Battered angled FramedBlocks end-buttresses at North (Z=2625) & South (Z=2635)!
        # Smoothly taper from full 16/16 at base (Y=74) back to 2/16 at crown (Y=79)
        taper = [(74, 16, 13), (75, 13, 10), (76, 10, 7), (77, 7, 4), (78, 4, 2)]
        for y, bot_d, top_d in taper:
            # North buttress attached to south wall Z=2626 -> face='north' (TE,BE,BW,TW)
            self.frame((-3831, y, 2625), "gray_wool", "north", (top_d, bot_d, bot_d, top_d))
            # South buttress attached to north wall Z=2634 -> face='south' (TW,BW,BE,TE)
            self.frame((-3831, y, 2635), "gray_wool", "south", (top_d, bot_d, bot_d, top_d))

        # 3C. Two Massive Industrial Power Transformers (T-1 West & T-2 East)
        for tx0 in (-3836, -3828):
            # tx0..tx0+3 (4 wide) x Z=2627..2632 (6 long)
            # Solid concrete plinth pad at Y=74
            for x in range(tx0, tx0 + 4):
                for z in range(2627, 2633):
                    is_edge = x in (tx0, tx0 + 3) or z in (2627, 2632)
                    self.b(x, 74, z, "chiseled_stone_bricks" if is_edge else "stone_bricks")
            # Main dark-steel transformer tank core (inner 2x4: tx0+1..tx0+2, Z=2628..2631, Y=75..77)
            for x in (tx0 + 1, tx0 + 2):
                for z in range(2628, 2632):
                    for y in (75, 76, 77):
                        mat = "redstone_ore" if y == 76 else "black_concrete"
                        self.b(x, y, z, mat)
            # Ribbed steel radiator cooling fin banks along West & East flanks (tx0 & tx0+3, Z=2628..2631, Y=75..77)
            for z in range(2628, 2632):
                for y in (75, 76, 77):
                    if z in (2628, 2630):
                        self.b(tx0, y, z, "cyan_concrete")
                        self.b(tx0 + 3, y, z, "cyan_concrete")
                    else:
                        self.iron_bars(tx0, y, z, e=True, n=True, s=True)
                        self.iron_bars(tx0 + 3, y, z, w=True, n=True, s=True)
            # Horizontal chamfered oil conservator drum on top (Y=78, along tx0+1, Z=2628..2631)
            for z in range(2628, 2632):
                self.frame((tx0 + 1, 78, z), "cyan_terracotta", "up", (10, 10, 14, 14))
            # Three HV Ceramic Insulator Bushings on top east row (tx0+2, Z=2628, 2630, 2631, Y=78..79)
            for bz in (2628, 2630, 2631):
                self.frame((tx0 + 2, 78, bz), "chiseled_quartz_block", "up", (12, 12, 12, 12))
                self.b(tx0 + 2, 79, bz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")

        # 3D. Monumental Overhead Steel-and-Concrete HV Portal Gantry Frame (Y=74..85)
        tower_coords = [(-3837, 2625), (-3837, 2635), (-3824, 2625), (-3824, 2635)]
        for gx, gz in tower_coords:
            self.b(gx, 74, gz, "gray_wool")
            self.b(gx, 75, gz, "chiseled_stone_bricks")
            for y in range(76, 84):
                if y in (76, 79, 82):
                    self.b(gx, y, gz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
                else:
                    self.iron_bars(gx, y, gz)
            # Lightning-arrester steel needle spires on top of all 4 portal towers (Y=84..85)!
            self.iron_bars(gx, 84, gz)
            self.iron_bars(gx, 85, gz)

        # E-W Overhead Gantry Cross-Trusses (X=-3837..-3824 at Z=2625 & Z=2635, Y=81..82)
        for gz in (2625, 2635):
            for x in range(-3836, -3824):
                self.iron_bars(x, 81, gz, e=True, w=True)
                self.frame((x, 82, gz), "cyan_terracotta", "up", (5, 5, 5, 5))
        # N-S Overhead Busbar Crossbeams spanning directly over T-1 (X=-3834) & T-2 (X=-3826) & tower sides
        for gx in (-3837, -3834, -3826, -3824):
            for z in range(2626, 2635):
                self.frame((gx, 82, z), "black_concrete", "up", (5, 5, 5, 5))
                if gx in (-3837, -3824):
                    self.iron_bars(gx, 81, z, n=True, s=True)
                else:
                    # Continuous ceiling-mounted HV bus cable bolted flush under Y=82 busbar beam!
                    self.cable((gx, 81, z), "z", "ceiling")
            # Vertical HV ceramic insulator droppers descending cleanly down to T-1 & T-2 bushings (Y=80)!
            if gx in (-3834, -3826):
                for bz in (2628, 2630, 2631):
                    self.b(gx, 80, bz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")

        # 3E. Overhead HV Feeder Bridge linking Main Switchgear Hall (X=-3843) -> West Gantry Tower (X=-3837)
        for bz in (2627, 2630, 2633):
            # Ceramic wall bushing collar on Main Hall East wall at Y=79
            self.b(-3843, 79, bz, "chiseled_quartz_block")
            for x in range(-3842, -3837):
                # Sleek 4/16 steel carrier beam at Y=80 (face='up', flat bottom) + bunker_cable bolted flush at Y=79!
                self.frame((x, 80, bz), "black_concrete", "up", (4, 4, 4, 4))
                self.cable((x, 79, bz), "x", "ceiling")
            # Tie into West Gantry N-S carrier column at X=-3837
            self.b(-3837, 80, bz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            self.b(-3837, 79, bz, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")

        self.stats["phase3_transformer_yard"] += 1

    # =========================================================================
    # PHASE 4: BUNKER ENTRY HOOD, SUNKEN TRENCH & VAULTED UNDERGROUND T-GALLERY
    # =========================================================================
    def build_bunker_and_underground(self):
        # ------------------------------------------------------------------
        # 4A. Exterior Battered-Concrete Bunker Entry Hood (X[-3861..-3854], Z[2644..2648], Y=74..77)
        #     Covers & opens the existing West Underground Tunnel stairwell (Z=2645..2647, Y=69..73)!
        # ------------------------------------------------------------------
        # Solid concrete wing walls at Z=2644 & Z=2648, back wall X=-3861
        for x in range(-3861, -3854):
            for z in (2644, 2648):
                # Taper wing wall height down cleanly toward East entry (-3855)
                top_y = 76 if x <= -3857 else (75 if x == -3856 else 74)
                for y in range(74, top_y + 1):
                    self.b(x, y, z, "gray_wool" if y == top_y else "stone_bricks")
                if x == -3856:
                    self.frame((x, 76, z), "gray_wool", "up", (14, 14, 2, 2))
                elif x == -3855:
                    self.frame((x, 75, z), "gray_wool", "up", (14, 14, 2, 2))
        for z in range(2644, 2649):
            for y in range(74, 77):
                self.b(-3861, y, z, "gray_wool" if z in (2644, 2648) else "stone_bricks")

        # Clear stairwell interior & build smooth stone_brick_stairs from Yard (X=-3855, Y=73) -> West Tunnel (X=-3859, Y=69)
        for i, sx in enumerate((-3855, -3856, -3857, -3858, -3859)):
            sy = 73 - i  # 73, 72, 71, 70, 69
            for z in (2645, 2646, 2647):
                # Solid backing below step
                self.b(sx, sy - 1, z, "stone_bricks")
                self.stairs(sx, sy, z, "stone_brick_stairs", facing="east")
                # Clear 3 full blocks headroom above every step
                for cy in range(sy + 1, min(77, sy + 4)):
                    self.b(sx, cy, z, "air")
        # Clear landing at X=-3860, Z=2644..2647 connecting smoothly to West Tunnel (-3870..-3861)
        # Keep Y=71 open across the staircase width (Z=2645..2647) so players never bump their head
        # on the transition to the bottom stair at (-3859, 69), with solid stone_bricks ceiling at Y=72.
        for z in (2644, 2645, 2646, 2647):
            self.b(-3860, 68, z, "stone_bricks")
            self.b(-3860, 69, z, "air")
            self.b(-3860, 70, z, "air")
            if z in (2645, 2646, 2647):
                self.b(-3860, 71, z, "air")
                self.b(-3860, 72, z, "stone_bricks")
            else:
                self.b(-3860, 71, z, "stone_bricks")
        # Keep West Tunnel walkable from X=-3870..-3861 (preserving iron_door at (-3862, 69..70, 2643)!)
        for x in range(-3870, -3860):
            for z in (2644, 2645, 2646):
                self.b(x, 68, z, "bricks" if (x + z) % 3 else "andesite")
                self.b(x, 69, z, "air")
                self.b(x, 70, z, "air")
            # Vaulted FramedBlocks haunches along Z=2644 & Z=2646 at Y=71, solid center crown Z=2645 at Y=72
            self.haunch((x, 71, 2644), "north", "stone_bricks", 16, 0)
            self.haunch((x, 71, 2646), "south", "stone_bricks", 16, 0)
            self.b(x, 71, 2645, "air")
            self.b(x, 72, 2645, "stone_bricks")
            # Continuous wall-mounted bunker_cable along north wall Z=2644, Y=70 (except at iron_door X=-3862)
            if x != -3862:
                self.cable((x, 70, 2644), "x", "wall_north")

        # Sloped watertight FramedBlocks concrete roof over Bunker Entry Hood (X=-3861..-3857, Z=2644..2648, Y=77)
        hood_h = [14, 12, 10, 8, 5, 2]  # 5 cells X=-3861..-3857
        for i, x in enumerate(range(-3861, -3856)):
            dw, de = hood_h[i], hood_h[i + 1]
            for z in range(2644, 2649):
                # Solid ceiling slab at Y=76 under hood roof for X=-3861..-3858
                if x <= -3858 and z in (2645, 2646, 2647):
                    self.b(x, 76, z, "stone_bricks")
                self.frame((x, 77, z), "chiseled_quartz_block" if z in (2644, 2648) else "stone_bricks", "up", (dw, dw, de, de))
        # Signature armored cable run exiting Main Hall South wall (Z=2643, X=-3859..-3858, Y=76) onto Bunker Hood!
        for cx in (-3859, -3858):
            self.b(cx, 76, 2643, "black_concrete")  # armored wall sleeve
            self.cable((cx, 76, 2644), "z", "wall_north")
            self.cable((cx, 75, 2645), "z", "ceiling")

        # ------------------------------------------------------------------
        # 4B. Main Hall Interior Stairwell Unsealing -> Deep Brick T-Gallery (Y=65..74)
        # ------------------------------------------------------------------
        # Open stairwell at X=-3860..-3859, Z=2631..2635 descending into existing West Brick Stairs!
        # Steps Z=2631 (Y=73) -> Z=2632 (Y=72) -> Z=2633 (Y=71) -> Z=2634 (Y=70 landing) -> East stairs down to Y=65!
        for i, sz in enumerate((2631, 2632, 2633)):
            sy = 73 - i  # 73, 72, 71
            for sx in (-3860, -3859):
                self.b(sx, sy - 1, sz, "bricks")
                self.stairs(sx, sy, sz, "brick_stairs", facing="north")
                for cy in range(sy + 1, 76):
                    self.b(sx, cy, sz, "air")
        # Clear mid-landing at X=-3860..-3859, Z=2634..2635, Y=70..73 (floor at Y=69!)
        for sx in (-3860, -3859):
            for sz in (2634, 2635):
                self.b(sx, 69, sz, "bricks")
                for cy in range(70, 74):
                    self.b(sx, cy, sz, "air")
        # Ensure lower eastbound brick stairs (X=-3858..-3854, Z=2634..2635, Y=69 -> 65) have 3 full blocks headroom!
        for i, sx in enumerate((-3858, -3857, -3856, -3855, -3854)):
            sy = 69 - i  # 69, 68, 67, 66, 65
            for sz in (2634, 2635):
                self.b(sx, sy - 1, sz, "bricks")
                self.stairs(sx, sy, sz, "brick_stairs", facing="west")
                for cy in range(sy + 1, min(73, sy + 4)):
                    self.b(sx, cy, sz, "air")
                # Solid ceiling above stair at Y=72..73 for Main Hall floor where X >= -3858
                if sx >= -3857:
                    self.b(sx, 73, sz, "smooth_stone")
        # Safety iron_bars guardrail around the stairwell opening on Main Hall floor (Y=74)!
        for sz in range(2631, 2636):
            self.iron_bars(-3858, 74, sz, n=(sz > 2631), s=(sz < 2635))
        for sx in (-3860, -3859, -3858):
            self.iron_bars(sx, 74, 2636, e=(sx < -3858), w=(sx > -3860))

        # ------------------------------------------------------------------
        # 4C. Sunken Concrete Cable Inspection Trench & South T-Gallery Stair Loop
        #     (X[-3837..-3831], Z[2646..2658], Y=65..74)
        # ------------------------------------------------------------------
        # Concrete basin walls & floor at Y=69..73
        self.fill(-3837, -3831, 69, 73, 2646, 2658, "stone_bricks")
        self.fill(-3836, -3832, 70, 73, 2646, 2658, "air")
        # Trench inspection floor (Y=69)
        for x in range(-3836, -3831):
            for z in range(2646, 2659):
                self.b(x, 69, z, "bricks" if (x + z) % 2 else "andesite")
        # Wide North descent stairs (X=-3836..-3834, Z=2646..2649, Y=73 -> 70)
        for i, sz in enumerate((2646, 2647, 2648, 2649)):
            sy = 73 - i
            for sx in (-3836, -3835, -3834):
                for fy in range(70, sy):
                    self.b(sx, fy, sz, "stone_bricks")
                self.stairs(sx, sy, sz, "stone_brick_stairs", facing="north")
        # Wide South descent stairs (X=-3836..-3832, Z=2655..2658, Y=70 -> 73)
        for i, sz in enumerate((2655, 2656, 2657, 2658)):
            sy = 70 + i
            for sx in range(-3836, -3831):
                for fy in range(70, sy):
                    self.b(sx, fy, sz, "stone_bricks")
                self.stairs(sx, sy, sz, "stone_brick_stairs", facing="south")
        # Sleek FramedBlocks cross-footbridge across trench at Z=2652 (flush with Y=74 yard!)
        for x in range(-3836, -3831):
            self.frame((x, 73, 2652), "chiseled_quartz_block", "down", (6, 6, 6, 6))
        # Waist-high steel handrails along West (X=-3837) and East (X=-3831) edges of trench (Y=74)
        for z in range(2646, 2659):
            if z == 2652:
                continue  # open for cross-footbridge walkway
            for x in (-3837, -3831):
                self.iron_bars(x, 74, z, n=(z > 2646 and z != 2653), s=(z < 2658 and z != 2651))

        # DIRECT SUBTERRANEAN STAIR LINK: Sunken Trench (Y=70) -> Deep Brick T-Gallery South Branch (Y=65)!
        # Runs along East side of trench X=-3833..-3832, Z=2651 -> 2647 (descending North straight into South Branch!)
        for i, sz in enumerate((2651, 2650, 2649, 2648, 2647)):
            sy = 69 - i  # 69, 68, 67, 66, 65
            for sx in (-3833, -3832):
                self.b(sx, sy - 1, sz, "bricks")
                self.stairs(sx, sy, sz, "brick_stairs", facing="south")
                for cy in range(sy + 1, min(73, sy + 4)):
                    self.b(sx, cy, sz, "air")
        # Protective concrete curb wall separating North stairs (X=-3834) from deep stair chute (X=-3833)
        for sz in (2647, 2648, 2649):
            for y in (65, 66, 67, 68, 69):
                self.b(-3834, y, sz, "bricks")

        # ------------------------------------------------------------------
        # 4D. Vaulted Underground Brick T-Gallery Overhaul (Y=64..68)
        #     Strictly Y<=68 under eastern forest (X >= -3820) — ZERO surface disturbance!
        # ------------------------------------------------------------------
        # Main E-W Gallery: X[-3853..-3800], Z[2634..2635] (west half) & Z[2633..2634] (east half X[-3833..-3800])
        # First inspect exact alignment: west half X[-3853..-3834] is Z=2634..2635; junction X[-3833..-3829] is Z=2632..2635;
        # east half X[-3828..-3800] is Z=2633..2634. All connected seamlessly at the junction!
        ew_ribs = {-3852, -3848, -3844, -3840, -3836, -3828, -3824, -3820, -3816, -3812, -3808, -3804}

        # West arm X[-3853..-3834], Z[2634..2635]
        for x in range(-3853, -3833):
            for z in (2634, 2635):
                self.b(x, 64, z, "clay" if (x + z) % 5 == 0 else "bricks")
                self.b(x, 65, z, "air")
                self.b(x, 66, z, "air")
                self.b(x, 68, z, "bricks")  # solid roof above vault
            # Solid brick side walls at Z=2633 & Z=2636
            for wz in (2633, 2636):
                for y in (65, 66, 67):
                    self.b(x, y, wz, "bricks" if y != 65 else "andesite")
            # Vaulted FramedBlocks ceiling at Y=67
            if x in ew_ribs:
                # Monolithic concrete arch rib (face='down', 0/16 step into walls!)
                self.frame((x, 67, 2634), "chiseled_quartz_block", "down", (8, 16, 16, 8))
                self.frame((x, 67, 2635), "chiseled_quartz_block", "down", (16, 8, 8, 16))
            else:
                # Smooth 45-deg vaulted brick haunches on both walls (full 2.5m center clearance!)
                self.haunch((x, 67, 2634), "north", "bricks", 12, 0)
                self.haunch((x, 67, 2635), "south", "bricks", 12, 0)
            # Continuous wall-mounted armored bunker_cable rack along North brick wall (Z=2634, Y=66)
            self.cable((x, 66, 2634), "x", "wall_north")

        # Central Widened Junction Chamber X[-3833..-3829], Z[2632..2635]
        for x in range(-3833, -3828):
            for z in range(2632, 2636):
                self.b(x, 64, z, "smooth_stone" if (x + z) % 2 else "bricks")
                self.b(x, 65, z, "air")
                self.b(x, 66, z, "air")
                self.b(x, 68, z, "stone_bricks")
                if x in (-3833, -3829):
                    self.frame((x, 67, z), "chiseled_quartz_block", "down", (16, 16, 8, 8) if x == -3833 else (8, 8, 16, 16))
                elif z == 2632:
                    self.haunch((x, 67, z), "north", "stone_bricks", 12, 0)
                elif z == 2635:
                    self.haunch((x, 67, z), "south", "stone_bricks", 12, 0)
                else:
                    self.b(x, 67, z, "air")
            # North & South enclosing brick walls
            for y in (65, 66, 67):
                self.b(x, y, 2631, "bricks")
                if x not in (-3833, -3832):
                    self.b(x, y, 2636, "bricks")
            # Overhead cable tray crossing junction ceiling at Z=2633, Y=67 (under solid Y=68!)
            if x not in (-3833, -3829):
                self.cable((x, 67, 2633), "x", "ceiling")

        # East arm X[-3828..-3800], Z[2633..2634] (running deep under the eastern forest — strictly Y=64..68!)
        for x in range(-3828, -3799):
            for z in (2633, 2634):
                self.b(x, 64, z, "clay" if (x + z) % 5 == 0 else "bricks")
                self.b(x, 65, z, "air")
                self.b(x, 66, z, "air")
                self.b(x, 68, z, "bricks")
            for wz in (2632, 2635):
                for y in (65, 66, 67):
                    self.b(x, y, wz, "bricks" if y != 65 else "andesite")
            if x in ew_ribs:
                self.frame((x, 67, 2633), "chiseled_quartz_block", "down", (8, 16, 16, 8))
                self.frame((x, 67, 2634), "chiseled_quartz_block", "down", (16, 8, 8, 16))
            else:
                self.haunch((x, 67, 2633), "north", "bricks", 12, 0)
                self.haunch((x, 67, 2634), "south", "bricks", 12, 0)
            if x <= -3801:
                self.cable((x, 66, 2633), "x", "wall_north")
        # Solid East terminal bulkhead wall at X=-3799 (with recessed switchgear alcove at X=-3800)
        for z in (2633, 2634):
            for y in (65, 66, 67):
                self.b(-3799, y, z, "stone_bricks" if y == 66 else "bricks")

        # South Branch X[-3833..-3832], Z[2636..2646] (connecting Junction -> Sunken Trench Stairs at Z=2647!)
        for z in range(2636, 2647):
            for x in (-3833, -3832):
                self.b(x, 64, z, "clay" if (x + z) % 4 == 0 else "bricks")
                self.b(x, 65, z, "air")
                self.b(x, 66, z, "air")
                self.b(x, 68, z, "bricks")
            for wx in (-3834, -3831):
                for y in (65, 66, 67):
                    self.b(wx, y, z, "bricks" if y != 65 else "andesite")
            if z in (2638, 2642, 2646):
                self.frame((-3833, 67, z), "chiseled_quartz_block", "down", (16, 16, 8, 8))
                self.frame((-3832, 67, z), "chiseled_quartz_block", "down", (8, 8, 16, 16))
            else:
                self.haunch((-3833, 67, z), "west", "bricks", 12, 0)
                self.haunch((-3832, 67, z), "east", "bricks", 12, 0)
            # Continuous wall-mounted bunker_cable running south down the West wall!
            self.cable((-3833, 66, z), "z", "wall_west")

        self.stats["phase4_bunker_and_tgallery"] += 1

    # =========================================================================
    # PHASE 5: RUINED SE BRICK ANNEX & SW OPEN CABLE/PIPE YARD
    # =========================================================================
    def build_annex_and_sw_yard(self):
        # 5A. Ruined SE Brick Auxiliary Generator Annex (X[-3829..-3823], Z[2648..2660])
        ax0, ax1 = -3829, -3823
        az0, az1 = 2648, 2660
        for x in range(ax0, ax1 + 1):
            for z in range(az0, az1 + 1):
                h = det_hash(x, z, 71)
                self.b(x, 73, z, "clay" if (-3827 <= x <= -3825 and 2652 <= z <= 2656) else ("cobblestone" if h < 0.35 else "smooth_stone"))

        # Intact North half (Z=2648..2654) + Dramatic Collapsed SE/South half (Z=2655..2660)
        for x in range(ax0, ax1 + 1):
            for z in range(az0, az1 + 1):
                if x not in (ax0, ax1) and z not in (az0, az1):
                    continue
                # West entry doorway into intact annex (X=-3829, Z=2651..2652, Y=74..76)
                if x == ax0 and z in (2651, 2652):
                    self.b(x, 77, z, "chiseled_quartz_block")  # concrete lintel above doorway
                    continue
                # Shattered SW/South breach opening (Z=2660, X=-3828..-3825 and X=-3829, Z=2657..2660)
                if (z == az1 and -3828 <= x <= -3825) or (x == ax0 and z >= 2657):
                    continue
                # Determine wall height (intact=77, jagged collapse stepping down on south/SE!)
                if z <= 2654:
                    top_y = 77
                elif z == 2655:
                    top_y = 77 if x == ax1 else 76
                elif z == 2656:
                    top_y = 76 if x == ax1 else 75
                elif z == 2657:
                    top_y = 75 if x == ax1 else 74
                elif z == 2658:
                    top_y = 75 if x == ax1 else 74
                else:
                    top_y = 74

                is_corner = x in (ax0, ax1) and z in (az0, az1)
                for y in range(74, top_y + 1):
                    if y == 77 and z <= 2654:
                        mat = "chiseled_quartz_block"  # exposed concrete roof lintel band
                    elif is_corner:
                        mat = "gray_wool"
                    elif y == 74:
                        mat = "andesite" if (x + z) % 2 else "bricks"
                    else:
                        mat = "cracked_stone_bricks" if det_hash(x * 3 + y, z, 73) < 0.22 else "bricks"
                    self.b(x, y, z, mat)

        # Broken recessed windows on North (Z=2648) & East (X=-3823) walls
        for x in (-3827, -3826, -3825):
            self.b(x, 75, az0, "air")
            self.iron_bars(x, 76, az0, e=(x < -3825), w=(x > -3827))
        for z in (2650, 2651, 2652):
            self.b(ax1, 75, z, "air")
            self.iron_bars(ax1, 76, z, n=(z > 2650), s=(z < 2652))

        # Intact Low-Pitched FramedBlocks Rusted-Steel Roof over North half (Z=2648..2655, Y=78)
        # Slopes gently downward toward East (X=-3829: 11/16 -> X=-3823: 4/16)
        annex_h = [11, 10, 9, 8, 7, 6, 5, 4]
        for z in range(2648, 2656):
            for i, x in enumerate(range(ax0, ax1 + 1)):
                # Broken jagged edge at Z=2655: skip SW cells so collapse looks dramatic & asymmetric!
                if z == 2655 and x <= -3826:
                    continue
                dw, de = annex_h[i], annex_h[i + 1]
                self.frame((x, 78, z), "nether_bricks" if z in (2648, 2652) else "cyan_terracotta", "up", (dw, dw, de, de))
        # Collapsed slanted concrete slab resting on south-east rubble (X=-3825..-3824, Z=2657..2658, Y=74..75)
        self.frame((-3824, 75, 2657), "stone_bricks", "up", (2, 8, 12, 6))
        self.frame((-3825, 74, 2658), "stone_bricks", "up", (4, 10, 14, 8))
        # Brick rubble mound in shattered SW corner (outside generator footprint!)
        self.frame((-3829, 74, 2659), "bricks", "up", (10, 4, 2, 6))
        self.frame((-3828, 74, 2660), "cobblestone", "up", (8, 3, 2, 5))

        # 5B. SW Open Cable & Pipe Storage Yard Shelter (X[-3861..-3849], Z[2657..2661])
        for x in range(-3861, -3847):
            for z in range(2652, 2662):
                h = det_hash(x, z, 83)
                self.b(x, 73, z, "smooth_stone" if h < 0.65 else "gravel")
        # Open steel-frame lean-to shelter along South fence margin (Z=2657..2661, X=-3861..-3850)
        for px in (-3861, -3855, -3850):
            self.b(px, 74, 2660, "gray_wool")
            self.b(px, 75, 2660, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            self.b(px, 76, 2660, "andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false")
            # Front columns at Z=2657
            self.b(px, 74, 2657, "gray_wool")
            self.b(px, 75, 2657, "iron_bars")
            self.b(px, 76, 2657, "iron_bars")
        # Sloped watertight FramedBlocks corrugated steel canopy roof (Y=77, sloping South down toward Z=2661)
        lean_h = [12, 10, 8, 6, 4, 2]  # 5 cells Z=2657..2661
        for x in range(-3861, -3849):
            is_rib = x in (-3861, -3855, -3850)
            rmat = "nether_bricks" if is_rib else "cyan_terracotta"
            for i, z in enumerate(range(2657, 2662)):
                dn, ds = lean_h[i], lean_h[i + 1]
                self.frame((x, 77, z), rmat, "up", (dn, ds, ds, dn))

        self.stats["phase5_annex_and_sw_yard"] += 1

    # =========================================================================
    # PHASE 6: CONTINUOUS 3D VOLUMETRIC SOVIET PERIMETER FENCE & GATEWAYS
    # =========================================================================
    def build_perimeter_fence(self):
        x0, x1 = -3864, -3821
        z0, z1 = 2620, 2663

        # Pier positions along each perimeter wall (corners + ~8-block rhythm + gate flanking piers!)
        north_piers = {-3864, -3856, -3848, -3840, -3832, -3821}
        south_piers = {-3864, -3855, -3847, -3842, -3833, -3821}
        west_piers = {2620, 2628, 2636, 2641, 2648, 2656, 2663}
        east_piers = {2620, 2629, 2638, 2646, 2655, 2663}

        def build_pier(px: int, pz: int, height: int = 76, hazard: bool = False):
            for y in range(74, height + 1):
                if y == 74 and hazard:
                    self.b(px, y, pz, "emerald_ore")
                elif y == 74:
                    self.b(px, y, pz, "magenta_wool")
                else:
                    self.b(px, y, pz, "stone_bricks" if y % 2 else "gray_wool")
            # Beveled FramedBlocks concrete pyramid cap atop every pier!
            self.frame((px, height + 1, pz), "chiseled_quartz_block", "up", (5, 5, 5, 5))

        def panel_stack(px: int, pz: int, facing: str):
            self.place_zcraft("sovitwallbot", px, 74, pz, facing, zone="perimeter", count_prop=False)
            self.place_zcraft("sovitwalltop", px, 75, pz, facing, zone="perimeter", count_prop=False, allow_fence_top=True)
            self.place_zcraft("sfz_tiesiwang", px, 76, pz, facing, zone="perimeter", count_prop=False, allow_fence_top=True)

        # North wall (Z=2620)
        for x in range(x0, x1 + 1):
            if x in north_piers:
                build_pier(x, z0)
            else:
                panel_stack(x, z0, "south")

        # South wall (Z=2663), with 4-wide South Service Gate X=-3846..-3843
        for x in range(x0, x1 + 1):
            if -3846 <= x <= -3843:
                continue
            if x in south_piers:
                build_pier(x, z1, height=77 if x in (-3847, -3842) else 76, hazard=(x in (-3847, -3842)))
            else:
                panel_stack(x, z1, "south")

        # West wall (X=-3864), with 4-wide West Tactical Breach Z=2637..2640
        for z in range(z0 + 1, z1):
            if 2637 <= z <= 2640:
                continue
            if z in (2636, 2641):
                # Jagged shattered concrete breach piers
                self.b(x0, 74, z, "stone_bricks")
                self.b(x0, 75, z, "cobblestone")
                self.frame((x0, 76, z), "stone_bricks", "up", (2, 10, 10, 2) if z == 2636 else (10, 2, 2, 10))
            elif z in west_piers:
                build_pier(x0, z)
            else:
                panel_stack(x0, z, "east")

        # East wall (X=-3821), with 7-wide Monumental Main Vehicle Gate Z=2639..2645
        for z in range(z0 + 1, z1):
            if 2639 <= z <= 2645:
                continue
            if z in (2638, 2646):
                build_pier(x1, z, height=78, hazard=True)
            elif z in east_piers:
                build_pier(x1, z)
            else:
                panel_stack(x1, z, "east")

        # Overhead Steel Vehicle Gate Warning Gantry Beam across Main East Gate (X=-3821, Z=2639..2645, Y=78)
        for z in range(2639, 2646):
            self.frame((x1, 78, z), "cyan_terracotta", "up", (6, 6, 6, 6))
            self.cable((x1, 77, z), "z", "ceiling")

        self.stats["phase6_perimeter"] += 1

    # =========================================================================
    # PHASE 7: PURPOSEFUL, GROUNDED ZCRAFT INTERIORS, YARD & DEBRIS (~56 PROPS)
    # =========================================================================
    def furnish_all_zones(self):
        # 7A. Relocate Legacy Inventories safely into Main Switchgear Hall North Relay Parts Alcove (Y=74, Z=2624)
        legacy_moves = {
            (-3830, 74, 2628): (-3855, 74, 2624),
            (-3829, 74, 2628): (-3854, 74, 2624),
            (-3839, 74, 2625): (-3853, 74, 2624),
        }
        for old_p, new_p in legacy_moves.items():
            if old_p in self.inventory_sources:
                self.relocate_inventory(old_p, new_p)

        # Curated list of ~56 grounded, role-linked ZCraft props (following interior-layout.md!)
        # Format: (pid, x, y, z, facing, zone, role)
        props = [
            # --- 1. MAIN SWITCHGEAR & TRANSFORMER HALL 1F (Workbenches, Switchgear, Spare Parts, Grime) ---
            ("dian_xiang_5", -3860, 74, 2639, "east", "main_hall_1f", "Высоковольтный щит питания у западного стояка"),
            ("dian_xiang_6", -3860, 74, 2641, "east", "main_hall_1f", "Сдвоенная секция релейной защиты"),
            ("dian_xiang_8", -3857, 74, 2642, "north", "main_hall_1f", "Распределительная шина у южного кабельного выхода"),
            ("dian_xiang_9", -3844, 74, 2639, "west", "main_hall_1f", "Щит управления мостовым краном у восточного стояка"),
            ("dian_xiang_5", -3844, 74, 2641, "west", "main_hall_1f", "Вводной автомат восточной линии"),
            ("gong_zuo_tai_2", -3855, 74, 2638, "south", "main_hall_1f", "Главный слесарный верстак перемотки катушек"),
            ("gong_zuo_tai_3", -3846, 74, 2636, "west", "main_hall_1f", "Стенд диагностики и ремонта изоляторов"),
            ("wu_zi_xiang_3", -3852, 74, 2641, "north", "main_hall_1f", "Инструментальная тумба механика"),
            ("sfz_gongjuxiang", -3854, 74, 2641, "north", "main_hall_1f", "Ящик измерительных приборов у верстака"),
            ("sfz_dianping", -3846, 74, 2641, "west", "main_hall_1f", "Тяжёлый аккумулятор аварийного пуска"),
            ("sfz_peijianxiang", -3859, 74, 2625, "east", "main_hall_1f", "Кейс запасных предохранителей в подмезонинной кладовой"),
            ("sfz_tiejiazi", -3859, 74, 2624, "east", "main_hall_1f", "Стеллаж релейных блоков в кладовой"),
            ("sfz_cangkuxiangzi", -3849, 74, 2624, "south", "main_hall_1f", "Ящик медной обмоточной проволоки"),
            ("sfz_duidiepeijianxiang", -3846, 74, 2625, "west", "main_hall_1f", "Штабель ящиков с комплектующими под лестницей"),
            ("ti_zi_1", -3845, 74, 2638, "west", "main_hall_1f", "Стремянка электрика для обслуживания лотков"),
            ("sfz_laji_4", -3858, 74, 2637, "east", "main_hall_1f", "Ветошь и обрезки изоляции у верстака"),
            ("sfz_laji_5", -3847, 74, 2642, "north", "main_hall_1f", "Смятая упаковка запчастей в углу цеха"),
            ("sfz_dishangsanluodemuban", -3852, 74, 2635, "south", "main_hall_1f", "Щепки вскрытой тары в стороне от прохода"),
            ("sfz_shuipinglaji", -3858, 74, 2626, "south", "main_hall_1f", "Брошенная бутылка в кладовой"),

            # --- 2. MAIN HALL NORTH RELAY & CONTROL MEZZANINE (Y=78 on solid Y=77 deck!) ---
            ("guang_bo_3", -3859, 78, 2625, "east", "main_hall_mezz", "Стойка телеметрии и диспетчерской связи РЭС"),
            ("sfz_zhuozi", -3855, 78, 2624, "south", "main_hall_mezz", "Диспетчерский стол дежурного инженера"),
            ("sfz_dengzi", -3855, 78, 2625, "north", "main_hall_mezz", "Стул дежурного инженера у стола"),
            ("zi_liao_gui_1", -3852, 78, 2624, "south", "main_hall_mezz", "Картотека схем подстанции"),
            ("sfz_baoxiangui", -3850, 78, 2624, "south", "main_hall_mezz", "Сейф журналов переключений и допусков"),
            ("sfz_mubanchuang_2", -3848, 78, 2624, "south", "main_hall_mezz", "Полевая койка ночной смены"),
            ("sfz_dengshanbao", -3846, 78, 2624, "south", "main_hall_mezz", "Рюкзак дежурного у койки"),
            ("sfz_laji_3", -3853, 78, 2625, "north", "main_hall_mezz", "Разбросанные журналы и бланки у картотеки на балконе"),

            # --- 3. OUTDOOR HV TRANSFORMER YARD / ОРУ SERVICE EDGE ---
            ("dian_xiang_5", -3840, 74, 2625, "east", "oru_yard", "Полевой шкаф привода разъединителей ОРУ"),
            ("dian_xiang_8", -3840, 74, 2628, "east", "oru_yard", "Шкаф заземления и защиты Т-1"),
            ("sfz_gongjuxiang", -3840, 74, 2635, "east", "oru_yard", "Ящик высоковольтных клещей у входа в ОРУ"),
            ("sfz_youtong", -3822, 74, 2625, "west", "oru_yard", "Бочка трансформаторного масла у Т-2"),
            ("sfz_youtong", -3822, 74, 2626, "west", "oru_yard", "Запасная бочка трансформаторного масла"),
            ("sfz_laji_4", -3839, 74, 2637, "south", "oru_yard", "Технический сор у входа в трансформаторный двор"),

            # --- 4. RUINED SE BRICK GENERATOR ANNEX (Backup Diesel, Batteries, Drums, Rubble) ---
            ("sfz_fadianji", -3826, 74, 2652, "west", "se_ruined_annex", "Резервный дизель-генератор в полуразрушенной пристройке"),
            ("dian_xiang_5", -3824, 74, 2649, "west", "se_ruined_annex", "Щит автоматического ввода резерва (АВР)"),
            ("sfz_dianping", -3827, 74, 2649, "south", "se_ruined_annex", "Стартерная батарея генератора"),
            ("you_tong_1", -3824, 74, 2655, "west", "se_ruined_annex", "Партия топливных бочек у пролома стены"),
            ("sfz_youtong", -3826, 74, 2658, "south", "se_ruined_annex", "Опрокинутая/ржавая бочка у руин"),
            ("sfz_yiduizhuantou", -3828, 74, 2658, "east", "se_ruined_annex", "Осыпь битого кирпича под обрушенным углом"),
            ("sfz_dishangsanluodezhuantou", -3827, 74, 2660, "south", "se_ruined_annex", "Разлёт обломков кирпичной кладки во двор"),
            ("sfz_gangguandui", -3822, 74, 2656, "west", "se_ruined_annex", "Штабель стальных труб вдоль восточной стены пристройки"),

            # --- 5. SW OPEN CABLE & PIPE STORAGE YARD ---
            ("sfz_gangguandui", -3859, 74, 2659, "north", "sw_cable_yard", "Запасные стальные трубы кабельных гильз под навесом"),
            ("sfz_gangjingdui", -3856, 74, 2659, "north", "sw_cable_yard", "Связка арматуры и уголков опор"),
            ("sfz_shuiniguan", -3853, 74, 2659, "north", "sw_cable_yard", "Бетонные кабельные коллекторные трубы"),
            ("sfz_diancangbandui", -3851, 74, 2659, "north", "sw_cable_yard", "Деревянные поддоны разгрузки"),
            ("sfz_mutouxiangzi", -3860, 74, 2655, "east", "sw_cable_yard", "Ящик с керамическими изоляторами"),
            ("sfz_daxinggongjuxiang", -3857, 74, 2654, "south", "sw_cable_yard", "Тяжёлый ящик кабельных муфт"),
            ("dian_xiang_8", -3851, 74, 2655, "west", "sw_cable_yard", "Демонтированный распредшкаф на разборке"),
            ("sfz_luntai_2", -3862, 74, 2654, "east", "sw_cable_yard", "Старые покрышки у западного забора"),
            ("sfz_youtong", -3848, 74, 2660, "north", "sw_cable_yard", "Бочка битумной мастики у навеса"),
            ("sfz_laji_5", -3854, 74, 2655, "south", "sw_cable_yard", "Упаковка и строительный мусор на площадке"),
            ("sfz_dishangsanluodemuban", -3849, 74, 2655, "west", "sw_cable_yard", "Разбитые доски поддонов"),

            # --- 6. YARD APPROACHES, GATE BARRIERS & WEST BREACH ---
            ("conwallblocker_2", -3823, 74, 2639, "west", "yard_gate", "Бетонный отбойник северной стороны въезда"),
            ("lu_zhang_2", -3823, 74, 2645, "west", "yard_gate", "Дорожное заграждение у южной опоры ворот"),
            ("sfz_dishangsanluodezhuantou", -3863, 74, 2637, "east", "yard_breach", "Обломки бетонной плиты у западного пролома"),
            ("sfz_laji_4", -3841, 74, 2661, "north", "yard_south", "Нанесённый сор у южного выезда"),

            # --- 7. UNDERGROUND VAULTED BRICK T-GALLERY & SUNKEN TRENCH (Walkway stays 2-wide clear!) ---
            ("dian_xiang_5", -3831, 65, 2632, "south", "underground_tgallery", "Подземный распределительный шкаф в узловой камере"),
            ("sfz_gongjuxiang", -3830, 65, 2632, "south", "underground_tgallery", "Ящик кабельщика в подземном узле"),
            ("dian_xiang_10", -3800, 65, 2633, "west", "underground_tgallery", "Концевая кабельная муфта восточного тоннеля"),
            ("sfz_dianping", -3800, 65, 2634, "west", "underground_tgallery", "Аварийная батарея в восточном тупике"),
            ("sfz_dishangsanluodezhuantou", -3832, 65, 2632, "south", "underground_tgallery", "Осыпавшийся кирпич свода в нише узла"),
            ("sfz_laji_4", -3836, 70, 2654, "east", "sunken_trench", "Упаковка и мусор в кабельной канаве"),
        ]

        for pid, px, py, pz, fac, zone, role in props:
            self.place_zcraft(pid, px, py, pz, fac, zone=zone, role=role)

    # =========================================================================
    # PHASE 8: COMPREHENSIVE STRUCTURAL, CABLE, PROP & WALKABILITY VERIFICATION
    # =========================================================================
    def verify_all(self):
        # 1. Zero skipped ZCraft props!
        assert len(self.skipped_props) == 0, f"Skipped props must be 0, got: {self.skipped_props}"
        assert 45 <= len(self.prop_log) <= 70, f"Unexpected prop count: {len(self.prop_log)}"

        # 2. Zero forbidden blocks, zero minecraft:chain anywhere inside BOUNDS!
        x0, x1, y0, y1, z0, z1 = BOUNDS
        chains = []
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    n = self.cur_name((x, y, z))
                    if n == "minecraft:chain":
                        chains.append((x, y, z))
                    if (x, y, z) in self.edits:
                        assert n not in FORBIDDEN_OUTPUTS, f"Forbidden output {n} at {(x, y, z)}"
        assert not chains, f"Remaining minecraft:chain in bounds: {chains[:10]}"

        # 3. Every raidpack:bunker_cable must have real physical support on its mounted face!
        for pos, blk in self.edits.items():
            if get(blk, "Name") != "raidpack:bunker_cable":
                continue
            mount = get(get(blk, "Properties", {}), "mount", "")
            x, y, z = pos
            if mount == "ceiling":
                sup = (x, y + 1, z)
                sn = self.cur_name(sup)
                assert sn not in AIR, f"Floating ceiling bunker_cable at {pos} (air at {sup})"
                if sn == FRAME:
                    be = self.cur_be(sup)
                    assert be and get(be, "face") == 1, f"Ceiling bunker_cable at {pos} under non-flat FramedBlock {sup}"
            elif mount == "wall_north":
                assert self.cur_name((x, y, z - 1)) not in AIR, f"Floating wall_north cable at {pos}"
            elif mount == "wall_south":
                assert self.cur_name((x, y, z + 1)) not in AIR, f"Floating wall_south cable at {pos}"
            elif mount == "wall_west":
                assert self.cur_name((x - 1, y, z)) not in AIR, f"Floating wall_west cable at {pos}"
            elif mount == "wall_east":
                assert self.cur_name((x + 1, y, z)) not in AIR, f"Floating wall_east cable at {pos}"

        # 4. Every placed ZCraft prop has full solid block at py - 1 under EVERY dy == 0 cell & valid proxies!
        for entry in self.prop_log:
            px, py, pz = entry["pos"]
            pid = entry["id"]
            fac = entry["facing"]
            sk = f"{pid}|{HORIZONTAL[fac]}|FULL"
            cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}
            assert self.cur_name((px, py, pz)) == "zcraft_decorations:" + pid
            for dx, dy, dz in cells:
                q = (px + dx, py + dy, pz + dz)
                if (dx, dy, dz) != (0, 0, 0):
                    assert self.cur_name(q) == "zcraft_decorations:collision_proxy", f"Missing proxy at {q} for {pid}"
                if dy == 0:
                    assert self.is_full_solid_support((q[0], q[1] - 1, q[2])), (
                        f"Ungrounded prop {pid} at {q}: support={self.cur_name((q[0], q[1] - 1, q[2]))}"
                    )

        # 5. Conservative 3D Walkability BFS confirming ALL zones + BOTH underground routes are 100% connected!
        #    Note: raidpack:bunker_cable is non-colliding overhead/wall wiring so a player walks freely beneath it.
        passable = AIR | PLANTS | {"raidpack:bunker_cable"}
        stair_pass = {"minecraft:stone_brick_stairs", "minecraft:brick_stairs"}

        def can_stand(p: tuple[int, int, int]) -> bool:
            x, y, z = p
            if not (-3870 <= x <= -3800 and 65 <= y <= 80 and 2620 <= z <= 2664):
                return False
            feet = self.cur_name((x, y, z))
            head = self.cur_name((x, y + 1, z))
            below = self.cur_name((x, y - 1, z))
            if head not in passable:
                return False
            if feet in passable:
                if below in AIR | PLANTS or below == "raidpack:bunker_cable":
                    return False
                return True
            if feet in stair_pass:
                # Standing on a stair step requires head (y+1) & upper clearance (y+2)
                return self.cur_name((x, y + 2, z)) in passable
            return False

        start = (-3821, 74, 2642)  # Main East Vehicle Gate
        assert can_stand(start), f"Start gate blocked: {start}"
        seen = {start}
        q = deque([start])
        while q:
            x, y, z = q.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                for dy in (0, 1, -1):
                    nxt = (x + dx, y + dy, z + dz)
                    if nxt in seen or not can_stand(nxt):
                        continue
                    if dy == 1 and self.cur_name((x, y + 2, z)) not in passable:
                        continue
                    seen.add(nxt)
                    q.append(nxt)

        key_waypoints = {
            "east_vehicle_gate": (-3821, 74, 2642),
            "south_service_gate": (-3845, 74, 2663),
            "west_tactical_breach": (-3864, 74, 2638),
            "switchgear_hall_1f": (-3852, 74, 2633),
            "switchgear_hall_mezzanine": (-3853, 78, 2626),
            "oru_transformer_front": (-3831, 74, 2637),
            "ruined_se_annex": (-3827, 74, 2652),
            "sw_cable_yard": (-3855, 74, 2655),
            "bunker_hood_west_tunnel": (-3868, 69, 2645),
            "tgallery_west_arm": (-3846, 65, 2634),
            "tgallery_central_junction": (-3832, 65, 2634),
            "tgallery_east_terminal": (-3801, 65, 2633),
            "tgallery_south_branch": (-3832, 65, 2642),
            "sunken_trench_floor": (-3834, 70, 2652),
        }
        unreachable = {k: v for k, v in key_waypoints.items() if v not in seen}
        assert not unreachable, f"Unreachable tactical waypoints: {unreachable}"
        self.stats["reachable_walk_cells"] = len(seen)

        # Keep only actual diffs from the live world
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}

    def build(self):
        self.clear_and_grade_compound()
        self.build_switchgear_hall()
        self.build_transformer_yard()
        self.build_bunker_and_underground()
        self.build_annex_and_sw_yard()
        self.build_perimeter_fence()
        self.furnish_all_zones()
        self.verify_all()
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
            plan = ElectricalComplexPlan(view).build()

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

            summary = {
                "world": str(WORLD),
                "location": "Подстанция и электромастерская РЭС (X[-3870..-3794], Z[2614..2668])",
                "bounds": list(BOUNDS),
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "framed_blocks": plan.stats["framed_blocks"],
                "bunker_cables": plan.stats["bunker_cables"],
                "perimeter_panels": plan.perimeter_panels,
                "props_placed": len(plan.prop_log),
                "props_skipped": len(plan.skipped_props),
                "relocated_inventories": len(plan.relocations),
                "reachable_walk_cells": plan.stats["reachable_walk_cells"],
                "zones_prop_counts": dict(sorted(Counter(p["zone"] for p in plan.prop_log).items())),
                "prop_palette": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            }

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-elec-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / (
                    "svalka-electrical-yard-rebuild-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                )
                backup.mkdir(parents=True, exist_ok=True)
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".elec-", suffix=".tmp", dir=p.parent)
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
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true", help="Apply rebuild transactionally (Minecraft must be closed)")
    run(apply=ap.parse_args().apply)
