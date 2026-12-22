"""Full non-cubic FramedBlocks + raidpack:bunker_cable + ZCraft overhaul of the
underground laboratory beneath NII Agroprom (saves/projecty-world) — Revision 2 (Polished).

Polished after independent visual critic review:
  - Fixed ceiling collision in East Pump Hall (separated deng_1 lamps and bunker_cable by 2+ blocks).
  - Replaced blocked podium with a clean, readable 3-wide open staircase into East Gallery.
  - Populated East Pump Hall with industrial piping, pump/generator group, workbench, drums, and debris.
  - Eliminated colour patches on Main Hall walls around locked doors using continuous hall finishes +
    vertical concrete pilasters; removed checkerboard floor pattern in favour of organic worn concrete.
  - Fixed south decontamination chair placement (now seated directly at table) and muted barrel palette.
  - Eliminated sterile white packed_ice ceiling/haunches & bright end_stone floor stripes in nii_lab;
    broke "altar" symmetry in both locked rooms (off-centre gold safes, distinct room profiles).
  - Rebuilt nii_archive into a true Soviet archive & server room (server racks, cable drops, filing
    shelves, operator PC desk, abundant paper/folder clutter, zero broken cabinet rotations).
  - Rebuilt nii_lab into a true sealed chemical/bio laboratory (island medical bench, apparatus line,
    decontamination sink, biohazard containers, spilled meds & lab debris).
  - Massively increased thematic floor debris across all halls and rooms while preserving >=2m routes.

Dry-run by default; pass --apply with Minecraft closed to write safely.
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time
import zipfile

from dress_agroprom import (
    AIR,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
)
from nbtlib import get

REPO_ROOT = Path(__file__).resolve().parents[3]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
BANNED_MATERIALS = {"minecraft:coal_block", "minecraft:barrel"}

BOUNDS = (-5193, -5145, 55, 68, 2323, 2378)

LOCKED_ROOMS = {
    "nii_archive": {
        "door_lower": (-5171, 62, 2344),
        "door_upper": (-5171, 63, 2344),
        "facing": "south",
        "inside": (-5171, 62, 2343),
        "safe": (-5175, 62, 2336),
        "safe_facing": "south",
        "interior": (-5176, -5166, 62, 66, 2336, 2343),
    },
    "nii_lab": {
        "door_lower": (-5170, 62, 2368),
        "door_upper": (-5170, 63, 2368),
        "facing": "north",
        "inside": (-5170, 62, 2369),
        "safe": (-5166, 62, 2376),
        "safe_facing": "north",
        "interior": (-5175, -5165, 62, 66, 2369, 2376),
    },
}


def make_collapsible_state(face: str, rot_split: bool = False) -> dict:
    return state(
        "framedblocks:framed_collapsible_block",
        face=face,
        glowing="false",
        propagates_skylight="false",
        rot_split_line="true" if rot_split else "false",
        waterlogged="false",
    )


def camo_compound(material: str, props: dict[str, str] | None = None) -> tuple[int, dict]:
    full = material if ":" in material else "minecraft:" + material
    if full in BANNED_MATERIALS:
        raise ValueError(f"Banned camo material: {full}")
    st: dict = {"Name": (8, full)}
    if props:
        st["Properties"] = (10, {k: (8, str(v)) for k, v in props.items()})
    return (10, {"type": (8, "framedblocks:block"), "state": (10, st)})


def make_collapsible_be(
    x: int,
    y: int,
    z: int,
    material: str,
    face: str,
    depths: tuple[int, int, int, int],
    props: dict[str, str] | None = None,
) -> dict:
    if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths):
        raise ValueError(f"Invalid depths {depths} at {(x, y, z)}")
    if max(depths) == 0:
        raise ValueError(f"Zero-volume collapsible block at {(x, y, z)}")
    offsets = sum((16 - d) << (5 * i) for i, d in enumerate(depths))
    return {
        "id": (8, "framedblocks:framed_collapsible_block"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": camo_compound(material, props),
        "face": (3, FACES[face]),
        "offsets": (3, offsets),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def organic_wear(x: int, z: int) -> bool:
    """Pseudo-organic clustered damp concrete stains instead of checkerboard."""
    h = ((x * 73856093) ^ (z * 19349663)) & 0xFFFF
    return (h % 11) in (0, 1, 2)


class NiiLabPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.anchors: list[dict] = []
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

    def _assert_bounds(self, pos: tuple[int, int, int]):
        x, y, z = pos
        x0, x1, y0, y1, z0, z1 = BOUNDS
        if not (x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1):
            raise ValueError(f"Edit outside NII lab bounds {BOUNDS}: {pos}")
        if x in (-5148, -5147) and z == 2325 and y >= 64:
            raise ValueError(f"Protected northern NII entry ladder/backing at {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block: {full}")
        self._assert_bounds(pos)
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_bounds(pos)
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_bounds(pos)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
    ):
        self._assert_bounds(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths, props=props)
        self.parts[self.part] += 1

    def put_haunch_against(
        self, pos: tuple[int, int, int], wall_side: str, material: str, top_depth: int = 16, bot_depth: int = 0
    ):
        if wall_side == "north":
            self.put_frame(pos, material, "south", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "south":
            self.put_frame(pos, material, "north", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "west":
            self.put_frame(pos, material, "east", (top_depth, bot_depth, bot_depth, top_depth))
        elif wall_side == "east":
            self.put_frame(pos, material, "west", (top_depth, bot_depth, bot_depth, top_depth))
        else:
            raise ValueError(wall_side)

    def put_iron_door_1x2(self, lower_pos: tuple[int, int, int], facing: str):
        x, y, z = lower_pos
        self.put_solid(
            (x, y, z), "iron_door", facing=facing, half="lower", hinge="left", open="false", powered="false"
        )
        self.put_solid(
            (x, y + 1, z), "iron_door", facing=facing, half="upper", hinge="left", open="false", powered="false"
        )

    def decor(self, name: str, pos: tuple[int, int, int], facing: str = "north", role: str = ""):
        variants = json.loads(self.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        shape = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if shape is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = {unpacked_position(k) for k in shape["shapes"]}
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            self._assert_bounds(q)
            cur = self.cur_name(q)
            if cur not in AIR:
                raise ValueError(f"Decor collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
        for q in positions:
            if q == pos:
                self.edits[q] = state("zcraft_decorations:" + name, facing=facing)
                self.bes.pop(q, None)
            else:
                self.edits[q] = state("zcraft_decorations:collision_proxy")
                self.bes[q] = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "keepPacked": (1, 0),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(pos)),
                    "BlockName": (8, name),
                    "Facing": (1, DIRECTION[facing]),
                }
            self.parts[self.part] += 1
        self.anchors.append({"id": name, "pos": list(pos), "facing": facing, "role": role, "cells": len(positions)})

    def put_ns_girder(self, x: int, y: int, z0: int, z1: int, depth: int = 8, mat: str = "chiseled_quartz_block"):
        for z in range(z0, z1 + 1):
            if z == z0:
                self.put_frame((x, y, z), mat, "down", (depth, 16, 16, depth))
            elif z == z1:
                self.put_frame((x, y, z), mat, "down", (16, depth, depth, 16))
            else:
                self.put_frame((x, y, z), mat, "down", (depth, depth, depth, depth))
            self.put_solid((x, y + 1, z), "stone_bricks")

    def put_ew_girder(self, z: int, y: int, x0: int, x1: int, depth: int = 8, mat: str = "chiseled_quartz_block"):
        for x in range(x0, x1 + 1):
            if x == x0:
                self.put_frame((x, y, z), mat, "down", (16, 16, depth, depth))
            elif x == x1:
                self.put_frame((x, y, z), mat, "down", (depth, depth, 16, 16))
            else:
                self.put_frame((x, y, z), mat, "down", (depth, depth, depth, depth))
            self.put_solid((x, y + 1, z), "stone_bricks")

    def _wall_mat_lab(self, x: int, y: int, z: int, style: str = "main", pilaster: bool = False) -> str:
        if y == 61:
            return "stone_bricks"
        if pilaster and y in (62, 63, 64, 65):
            return "magenta_wool" if y == 62 else "gray_wool"
        if y == 62:
            return "magenta_wool" if not organic_wear(x, z) else "andesite"
        if y in (63, 64):
            if style == "archive":
                return "light_blue_wool" if y == 63 else "white_concrete"
            if style == "biolab":
                return "dark_prismarine" if y == 63 else "stone_bricks"
            if style == "tech":
                return "stone_bricks" if y == 63 else "gray_wool"
            return "green_wool" if y == 63 else "white_concrete"
        if y == 65:
            return "chiseled_quartz_block"
        return "stone_bricks"

    # ==================================================================
    # 1. WESTERN AIRLOCK
    # ==================================================================
    def build_western_airlock(self):
        self.part = "1_west_airlock"
        for x in range(-5193, -5187):
            for z in range(2354, 2359):
                if z in (2354, 2358):
                    for y in range(61, 67):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech", pilaster=(x in (-5192, -5189))))
                else:
                    self.put_solid((x, 61, z), "clay" if z == 2356 else "smooth_stone")
                    for y in range(62, 65):
                        self.put_air((x, y, z))
                    if z == 2355:
                        self.put_haunch_against((x, 65, z), "north", "chiseled_quartz_block", 16, 0)
                    elif z == 2357:
                        self.put_haunch_against((x, 65, z), "south", "chiseled_quartz_block", 16, 0)
                    else:
                        self.put_air((x, 65, z))
                    self.put_solid((x, 66, z), "chiseled_quartz_block")
                    self.put_solid((x, 67, z), "stone")
        for z in (2355, 2357):
            for y in range(62, 65):
                self.put_solid((-5188, y, z), "black_concrete" if y < 64 else "chiseled_quartz_block")
        self.put_solid((-5188, 65, 2356), "emerald_ore")
        for x in range(-5193, -5188):
            self.put_cable((x, 64, 2355), axis="x", mount="wall_north")
        self.decor("deng_1", (-5191, 65, 2356), "east", role="Светильник западного шлюза")

    # ==================================================================
    # 2. MAIN LAB HALL + CENTRAL COOLING SHAFT
    # ==================================================================
    def build_main_hall(self):
        self.part = "2_main_hall"
        pilaster_xs = {-5184, -5179, -5173, -5168}
        pilaster_zs = {2348, 2352, 2360, 2364}
        for x in range(-5188, -5164):
            for z in range(2344, 2369):
                is_wall = x in (-5188, -5165) or z in (2344, 2368)
                if x == -5188 and 2355 <= z <= 2357:
                    continue
                if is_wall:
                    is_pil = (z in (2344, 2368) and x in pilaster_xs) or (x in (-5188, -5165) and z in pilaster_zs)
                    for y in range(61, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "main", pilaster=is_pil))
                    self.put_solid((x, 68, z), "stone")
                else:
                    # Organic damp concrete wear along main paths & corners (NO checkerboard!)
                    in_corridor = (z in (2347, 2348, 2364, 2365) and -5184 <= x <= -5168) or (
                        x in (-5184, -5183, -5169, -5168) and 2347 <= z <= 2365
                    )
                    if in_corridor and organic_wear(x, z):
                        fl = "clay"
                    elif (x in (-5187, -5166) or z in (2345, 2367)) and organic_wear(x + 3, z + 5):
                        fl = "netherrack"
                    else:
                        fl = "smooth_stone"
                    self.put_solid((x, 61, z), fl)
                    for y in range(62, 67):
                        self.put_air((x, y, z))
                    self.put_solid((x, 67, z), "stone_bricks")
                    self.put_solid((x, 68, z), "stone")

        # Industrial wall gauges & pipes (NO black empty dropper holes in white band!)
        self.put_solid((-5188, 63, 2349), "orange_glazed_terracotta", facing="east")
        self.put_solid((-5188, 63, 2350), "light_gray_glazed_terracotta", facing="east")
        self.put_solid((-5188, 63, 2362), "white_glazed_terracotta", facing="east")
        self.put_solid((-5188, 63, 2363), "quartz_pillar", axis="y")
        self.put_solid((-5188, 64, 2363), "quartz_pillar", axis="y")
        # Cable/pipe risers on north & south walls near pilasters
        for rx in (-5183, -5174):
            self.put_solid((rx, 63, 2344), "quartz_pillar", axis="y")
            self.put_solid((rx, 64, 2344), "quartz_pillar", axis="y")
            self.put_solid((rx, 63, 2368), "quartz_pillar", axis="y")
            self.put_solid((rx, 64, 2368), "quartz_pillar", axis="y")

        # Wide flush octagonal archway from Main Hall to Eastern Pump Hall (X=-5165, Z=2354..2358)
        for z in range(2354, 2359):
            for y in range(62, 66):
                self.put_air((-5165, y, z))
            self.put_solid((-5165, 61, z), "clay" if z == 2356 else "smooth_stone")
            self.put_solid((-5165, 66, z), "chiseled_quartz_block")
        self.put_haunch_against((-5165, 65, 2354), "north", "chiseled_quartz_block", 16, 0)
        self.put_haunch_against((-5165, 65, 2358), "south", "chiseled_quartz_block", 16, 0)
        for z in (2353, 2359):
            for y in range(62, 66):
                self.put_solid((-5165, y, z), "black_concrete")

        # Monolithic N-S haunched concrete girders at Y=66 aligned with wall pilasters!
        for gx in (-5184, -5179, -5173, -5168):
            self.put_ns_girder(gx, 66, 2345, 2367, depth=8, mat="chiseled_quartz_block")

        # Coffered vaulted ceiling bays along north/south walls between girders
        for x in range(-5187, -5165):
            if x in (-5184, -5179, -5173, -5168):
                continue
            self.put_frame((x, 66, 2345), "chiseled_quartz_block", "down", (4, 16, 16, 4))
            self.put_frame((x, 66, 2367), "chiseled_quartz_block", "down", (16, 4, 4, 16))

        # Ceiling bunker_cable trays along Z=2349 & Z=2363 (Y=66, under solid Y=67!)
        for x in range(-5187, -5165):
            if x not in (-5184, -5179, -5173, -5168):
                self.put_cable((x, 66, 2349), axis="x", mount="ceiling")
                self.put_cable((x, 66, 2363), axis="x", mount="ceiling")
        for z in range(2346, 2354):
            self.put_cable((-5187, 65, z), axis="z", mount="wall_west")
        for z in range(2359, 2367):
            self.put_cable((-5187, 65, z), axis="z", mount="wall_west")

        # Central Cooling Shaft Chamber (X=-5180..-5172, Z=2352..2360)
        for x in range(-5178, -5173):
            for z in range(2354, 2359):
                self.put_solid((x, 55, z), "stone_bricks")
                self.put_solid((x, 56, z), "water", level="0")
                for y in range(57, 61):
                    self.put_air((x, y, z))
                self.put_solid((x, 61, z), "orange_concrete")
        self.put_solid((-5176, 55, 2356), "sea_lantern")
        for px in (-5180, -5172):
            for pz in (2352, 2360):
                for y in range(62, 67):
                    self.put_solid((px, y, pz), "black_concrete" if y in (62, 66) else "gray_wool")
            for pz in (2353, 2359):
                self.put_solid((px, 62, pz), "magenta_wool")
                self.put_solid((px, 63, pz), "purple_wool")
                self.put_solid((px, 64, pz), "purple_wool")
                self.put_solid((px, 65, pz), "chiseled_quartz_block")
            for pz in range(2354, 2359):
                self.put_solid((px, 65, pz), "chiseled_quartz_block")
        for pz in (2352, 2360):
            for px in (-5179, -5173):
                self.put_solid((px, 62, pz), "magenta_wool")
                self.put_solid((px, 63, pz), "purple_wool")
                self.put_solid((px, 64, pz), "purple_wool")
                self.put_solid((px, 65, pz), "chiseled_quartz_block")
            for px in range(-5178, -5173):
                self.put_solid((px, 65, pz), "chiseled_quartz_block")

        # Main hall ceiling lamps (strictly clear of girders & cable trays!)
        for lx, lz, lf in (
            (-5182, 2347, "east"),
            (-5176, 2347, "east"),
            (-5170, 2347, "east"),
            (-5182, 2365, "east"),
            (-5176, 2365, "east"),
            (-5170, 2365, "east"),
            (-5182, 2356, "south"),
            (-5176, 2356, "south"),
            (-5170, 2356, "south"),
        ):
            self.decor("deng_1", (lx, 66, lz), lf, role="Потолочный светильник главного зала")

    # ==================================================================
    # 3. EASTERN PUMP & GENERATOR HALL + READABLE STAIRCASE + GALLERY
    # ==================================================================
    def build_eastern_hall_and_gallery(self):
        self.part = "3_east_hall_gallery"
        for x in range(-5164, -5150):
            for z in range(2344, 2372):
                if z in (2344, 2371):
                    for y in range(61, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech", pilaster=(x in (-5161, -5156))))
                    self.put_solid((x, 68, z), "stone")
                    continue
                if x == -5151:
                    if 2355 <= z <= 2357:
                        self.put_solid((x, 61, z), "stone_bricks")
                        self.put_solid((x, 62, z), "stone_bricks")
                        self.put_solid((x, 63, z), "smooth_stone")
                        for y in range(64, 67):
                            self.put_air((x, y, z))
                        self.put_solid((x, 67, z), "chiseled_quartz_block")
                    else:
                        for y in range(61, 68):
                            self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech", pilaster=(z in (2349, 2354, 2358, 2365))))
                    self.put_solid((x, 68, z), "stone")
                    continue
                # Natural oil-stained / damp floor (no isolated single dark rectangle!)
                if x in (-5164, -5163) and 2346 <= z <= 2352:
                    fl = "netherrack"
                elif organic_wear(x, z):
                    fl = "clay"
                else:
                    fl = "smooth_stone"
                self.put_solid((x, 61, z), fl)
                for y in range(62, 67):
                    self.put_air((x, y, z))
                self.put_solid((x, 67, z), "stone_bricks")
                self.put_solid((x, 68, z), "stone")

        # Two refurbished drainage basins along east side (X=-5155..-5152)
        for z_range in (range(2346, 2353), range(2360, 2369)):
            for z in z_range:
                self.put_solid((-5156, 61, z), "stone_bricks")
                self.put_solid((-5156, 62, z), "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
                for x in range(-5155, -5151):
                    self.put_solid((x, 60, z), "stone_bricks")
                    self.put_solid((x, 61, z), "water", level="0")
            for z_end in (z_range.start - 1, z_range.stop):
                if 2345 <= z_end <= 2370:
                    for x in range(-5156, -5151):
                        self.put_solid((x, 61, z_end), "stone_bricks")

        # CLEAN, READABLE 3-wide open staircase from East Hall (feet Y=62) up to East Gallery (feet Y=64)!
        # X=-5155: step up 62 -> 63; X=-5154: landing/step up 63 -> 64; X=-5153..-5151: flush gallery floor Y=63 (feet Y=64)!
        for z in range(2355, 2358):
            self.put_solid((-5156, 61, z), "smooth_stone")
            self.put_solid((-5155, 61, z), "stone_bricks")
            self.put_solid((-5155, 62, z), "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            self.put_solid((-5154, 61, z), "stone_bricks")
            self.put_solid((-5154, 62, z), "stone_bricks")
            self.put_solid((-5154, 63, z), "stone_brick_stairs", facing="east", half="bottom", shape="straight", waterlogged="false")
            for lx in (-5153, -5152):
                self.put_solid((lx, 61, z), "stone_bricks")
                self.put_solid((lx, 62, z), "stone_bricks")
                self.put_solid((lx, 63, z), "smooth_stone")
                for y in range(64, 67):
                    self.put_air((lx, y, z))
        # Open iron_bars handrails flanking the staircase (NO bulky concrete podium walls!)
        for z_rail in (2354, 2358):
            for x in range(-5156, -5151):
                self.put_solid((x, 61, z_rail), "stone_bricks")
            self.put_solid((-5155, 62, z_rail), "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
            self.put_solid((-5154, 62, z_rail), "stone_bricks")
            self.put_solid((-5154, 63, z_rail), "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")
            for lx in (-5153, -5152):
                self.put_solid((lx, 62, z_rail), "stone_bricks")
                self.put_solid((lx, 63, z_rail), "stone_bricks")
                self.put_solid((lx, 64, z_rail), "iron_bars", north="false", south="false", east="true", west="true", waterlogged="false")

        # Overhead steel coolant pipe manifold along east wall above basins (X=-5152, Y=65, Z=2345..2370)
        for z in range(2345, 2371):
            if not (2354 <= z <= 2358):
                self.put_solid((-5152, 65, z), "cyan_terracotta")
        # Vertical gauge/pump manifold wall panel at north pump station
        self.put_solid((-5158, 63, 2344), "white_glazed_terracotta", facing="south")
        self.put_solid((-5157, 63, 2344), "light_gray_glazed_terracotta", facing="south")
        self.put_solid((-5158, 64, 2344), "quartz_pillar", axis="y")

        # Monolithic E-W girders across East Hall at Y=66
        for gz in (2349, 2354, 2358, 2365):
            self.put_ew_girder(gz, 66, -5164, -5152, depth=8, mat="chiseled_quartz_block")

        # ZERO-COLLISION cable & lighting layout:
        # Ceiling cable tray shifted cleanly to X=-5158 (2+ blocks away from X=-5161 lamps!)
        for z in range(2345, 2371):
            if z not in (2349, 2354, 2358, 2365):
                self.put_cable((-5158, 66, z), axis="z", mount="ceiling")
        # Wall cable along west side of East Hall (X=-5164, Y=65, north & south of archway)
        for z in list(range(2345, 2353)) + list(range(2360, 2371)):
            self.put_cable((-5164, 65, z), axis="z", mount="wall_west")

        # Ceiling lamps at X=-5161 aligned along Z (facing='east' -> runs along Z, 3 blocks from cable tray!)
        for lx, lz in ((-5161, 2347), (-5161, 2356), (-5161, 2362), (-5161, 2368), (-5154, 2356)):
            self.decor("deng_1", (lx, 66, lz), "east", role="Светильник технического зала")

        # Northern & Eastern Service Gallery (X=-5150..-5146, Z=2324..2370)
        for z in range(2324, 2371):
            for x in range(-5151, -5145):
                if x in (-5148, -5147) and z == 2325:
                    continue
                if x == -5146:
                    for y in range(63, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech", pilaster=(z % 6 == 0)))
                elif x == -5151 and z < 2345:
                    for y in range(63, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech", pilaster=(z % 6 == 0)))
                elif -5150 <= x <= -5147:
                    if z == 2324:
                        for y in range(63, 68):
                            self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "tech"))
                    else:
                        self.put_solid((x, 63, z), "clay" if organic_wear(x, z) else "smooth_stone")
                        for y in range(64, 67):
                            self.put_air((x, y, z))
                        if x == -5150 and not (2355 <= z <= 2357):
                            self.put_haunch_against((x, 67, z), "west", "chiseled_quartz_block", 16, 0)
                        elif x == -5147:
                            self.put_haunch_against((x, 67, z), "east", "chiseled_quartz_block", 16, 0)
                        else:
                            self.put_air((x, 67, z))
                        self.put_solid((x, 68, z), "chiseled_quartz_block")

        for z in range(2328, 2370):
            self.put_cable((-5147, 66, z), axis="z", mount="wall_east")
        for lz in (2329, 2337, 2345, 2356, 2365):
            self.decor("deng_1", (-5149, 67, lz), "east", role="Светильник входной галереи")

    # ==================================================================
    # 4. LOCKED ROOM 1: nii_archive (TRUE Archive & Server Room, NO "altar"!)
    # ==================================================================
    def build_locked_room_archive(self):
        self.part = "4_nii_archive"
        # Carve interior X=-5176..-5166, Z=2336..2343.
        # IMPORTANT: Do NOT overwrite the Main Hall face of Z=2344 with blue paint!
        # Keep Z=2344 in Main Hall palette (except doorway frame) so there's ZERO colour patch!
        for x in range(-5177, -5164):
            for z in range(2335, 2345):
                if z == 2344:
                    # Shared wall with Main Hall: already built in Main Hall palette! Ensure solid stone cap.
                    self.put_solid((x, 68, z), "stone")
                    continue
                is_wall = x in (-5177, -5165) or z == 2335
                if is_wall:
                    is_pil = (z == 2335 and x in (-5174, -5171, -5168)) or (x in (-5177, -5165) and z in (2338, 2341))
                    for y in range(61, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "archive", pilaster=is_pil))
                    self.put_solid((x, 68, z), "stone")
                else:
                    # Natural worn archive floor (NO pink carpet runner!)
                    fl = "clay" if organic_wear(x, z) else "smooth_stone"
                    self.put_solid((x, 61, z), fl)
                    for y in range(62, 67):
                        self.put_air((x, y, z))
                    self.put_solid((x, 67, z), "stone_bricks")
                    self.put_solid((x, 68, z), "stone")

        # Monolithic E-W girders at Z=2336 (clean end-wall termination!) and Z=2340
        self.put_ew_girder(2336, 66, -5176, -5166, depth=8, mat="chiseled_quartz_block")
        self.put_ew_girder(2340, 66, -5176, -5166, depth=8, mat="chiseled_quartz_block")
        for z in range(2337, 2344):
            if z == 2340:
                continue
            self.put_frame((-5176, 66, z), "chiseled_quartz_block", "down", (16, 16, 6, 6))
            self.put_frame((-5166, 66, z), "chiseled_quartz_block", "down", (6, 6, 16, 16))

        # Strictly isolated 1x2 doorway at (-5171, 62..63, 2344), facing=south
        for dx in (-1, 1):
            for y in range(62, 65):
                self.put_solid((-5171 + dx, y, 2344), "black_concrete")
        self.put_solid((-5171, 64, 2344), "emerald_ore")
        self.put_solid((-5171, 61, 2344), "black_concrete")
        self.put_iron_door_1x2((-5171, 62, 2344), facing="south")

        # Server room industrial wall panels (north server line)
        self.put_solid((-5170, 63, 2335), "orange_glazed_terracotta", facing="south")
        self.put_solid((-5169, 63, 2335), "light_gray_glazed_terracotta", facing="south")
        self.put_solid((-5167, 63, 2335), "quartz_pillar", axis="y")
        self.put_solid((-5167, 64, 2335), "quartz_pillar", axis="y")

        # Off-centre main gold safe in secure NW corner (-5175, 62, 2336), facing=south (NO "altar"!)
        self.put_solid((-5175, 62, 2336), "raidpack:granit_gold_safe", facing="south")

        # Overhead & wall bunker_cable serving server racks
        for z in range(2336, 2344):
            self.put_cable((-5166, 65, z), axis="z", mount="wall_east")
        for x in range(-5175, -5166):
            self.put_cable((x, 65, 2336), axis="x", mount="wall_north")

        # Ceiling lamps flush under solid Y=67 (clear of girders Z=2336, 2340!)
        self.decor("deng_1", (-5171, 66, 2338), "east", role="Светильник архива (север)")
        self.decor("deng_1", (-5171, 66, 2342), "east", role="Светильник архива (юг)")

        # 3 Profiled ZCraft Loot Containers:
        # 1. Safe (sfz_baoxiangui) against west wall
        self.decor("sfz_baoxiangui", (-5176, 62, 2338), "east", role="Сейф архивных дел (лут)")
        # 2. Archive cabinet (sfz_wenjiangui) — facing='west' opens EAST into room!
        self.decor("sfz_wenjiangui", (-5176, 62, 2341), "west", role="Шкаф секретных документов (лут)")
        # 3. Electronic parts case (sfz_peijianxiang) by server rack
        self.decor("sfz_peijianxiang", (-5166, 62, 2343), "west", role="Кейс комплектующих серверной (лут)")

        # TRUE Archive & Server Room equipment (verified orientations, ZERO broken double-cabinet seams!):
        # North server rack bank (2x tall electrical/server cabinets + 1 wide server cabinet on east wall)
        self.decor("dian_xiang_5", (-5171, 62, 2336), "south", role="Серверная стойка 1")
        self.decor("dian_xiang_5", (-5169, 62, 2336), "south", role="Серверная стойка 2")
        self.decor("dian_xiang_6", (-5166, 62, 2338), "west", role="Главный шкаф коммутации")
        # Archive folder shelves against SW wall (zi_liao_xiang_1, faces north into room)
        self.decor("zi_liao_xiang_1", (-5174, 62, 2343), "north", role="Стеллаж с архивными папками")
        # Operator PC workstation along east-south wall (clear of doorway!)
        self.decor("dian_nao_zhuo", (-5166, 62, 2341), "west", role="Рабочее место оператора архива с ПК")
        self.decor("sfz_dengzi", (-5168, 62, 2341), "east", role="Стул оператора архива")
        # Central archive sorting table (breaks empty box, keeps wide walk-around!)
        self.decor("sfz_zhuozi_2", (-5172, 62, 2339), "south", role="Стол разбора архивных дел")
        self.decor("sfz_wenjian_35", (-5172, 63, 2339), "south", role="Открытая папка дела на столе")
        self.decor("sfz_taidengai", (-5173, 63, 2339), "south", role="Лампа стола разбора")

        # Rich archive & server floor clutter (7 clusters, keeping walk paths open!)
        self.decor("sfz_wenjian_33", (-5174, 62, 2338), "south", role="Рассыпанные бумаги у сейфа")
        self.decor("sfz_wenjian_34", (-5175, 62, 2340), "east", role="Сброшенные папки у архивного шкафа")
        self.decor("sfz_laji_4", (-5176, 62, 2343), "north", role="Бумажный сор в углу")
        self.decor("sfz_lajidai", (-5168, 62, 2343), "north", role="Мешок списанных документов")
        self.decor("sfz_laji_3", (-5168, 62, 2338), "west", role="Упаковка комплектующих у серверной")
        self.decor("sfz_laji_5", (-5170, 62, 2338), "south", role="Коробки носителей у стоек")
        self.decor("sfz_shuipinglaji", (-5169, 62, 2342), "east", role="Бутылка у рабочего места")

    # ==================================================================
    # 5. LOCKED ROOM 2: nii_lab (TRUE Chemical/Bio Lab, NO white texture bug, NO "altar"!)
    # ==================================================================
    def build_locked_room_biolab(self):
        self.part = "5_nii_lab"
        # Carve interior X=-5175..-5165, Z=2369..2376. Keep Z=2368 Main Hall face uniform!
        for x in range(-5176, -5163):
            for z in range(2368, 2378):
                if z == 2368:
                    self.put_solid((x, 68, z), "stone")
                    continue
                is_wall = x in (-5176, -5164) or z == 2377
                if is_wall:
                    is_pil = (z == 2377 and x in (-5173, -5170, -5167)) or (x in (-5176, -5164) and z in (2371, 2374))
                    for y in range(61, 68):
                        self.put_solid((x, y, z), self._wall_mat_lab(x, y, z, "biolab", pilaster=is_pil))
                    self.put_solid((x, 68, z), "stone")
                else:
                    # Grungy worn concrete floor (ZERO bright white stripes!), small drain by sink
                    if x == -5166 and z == 2375:
                        fl = "orange_concrete"
                    elif organic_wear(x, z):
                        fl = "clay"
                    else:
                        fl = "smooth_stone"
                    self.put_solid((x, 61, z), fl)
                    for y in range(62, 67):
                        self.put_air((x, y, z))
                    # Concrete ceiling matching NII grunge palette (NO sterile white packed_ice!)
                    self.put_solid((x, 67, z), "stone_bricks")
                    self.put_solid((x, 68, z), "stone")

        # Monolithic E-W girders at Z=2372 and Z=2376 (clean end-wall termination!)
        self.put_ew_girder(2372, 66, -5175, -5165, depth=8, mat="chiseled_quartz_block")
        self.put_ew_girder(2376, 66, -5175, -5165, depth=8, mat="chiseled_quartz_block")
        for z in range(2369, 2376):
            if z == 2372:
                continue
            self.put_frame((-5175, 66, z), "chiseled_quartz_block", "down", (16, 16, 6, 6))
            self.put_frame((-5165, 66, z), "chiseled_quartz_block", "down", (6, 6, 16, 16))

        # Strictly isolated 1x2 doorway at (-5170, 62..63, 2368), facing=north
        for dx in (-1, 1):
            for y in range(62, 65):
                self.put_solid((-5170 + dx, y, 2368), "black_concrete")
        self.put_solid((-5170, 64, 2368), "emerald_ore")
        self.put_solid((-5170, 61, 2368), "black_concrete")
        self.put_iron_door_1x2((-5170, 62, 2368), facing="north")

        # Off-centre main gold safe in SE corner (-5166, 62, 2376), facing=north (NO "altar"!)
        self.put_solid((-5166, 62, 2376), "raidpack:granit_gold_safe", facing="north")

        # Wall bunker_cable serving lab apparatus
        for z in range(2369, 2377):
            self.put_cable((-5175, 65, z), axis="z", mount="wall_west")

        # Ceiling lamps flush under solid Y=67 (clear of girders Z=2372, 2376!)
        self.decor("deng_1", (-5170, 66, 2370), "east", role="Светильник спецлаборатории (север)")
        self.decor("deng_1", (-5170, 66, 2374), "east", role="Светильник спецлаборатории (юг)")

        # 3 Profiled ZCraft Loot Containers:
        # 1. Medical loot case (sfz_yiliaoxiangzi) on east lab prep desk
        self.decor("sfz_zmzhuozi", (-5165, 62, 2371), "west", role="Стол подготовки хим/био проб")
        self.decor("sfz_yiliaoxiangzi", (-5165, 63, 2371), "west", role="Медицинский чемодан спецотсека (лут)")
        self.decor("sfz_taidengai", (-5165, 63, 2370), "west", role="Настольная лампа лаборатории")
        self.decor("sfz_dengzi", (-5167, 62, 2371), "east", role="Стул лаборанта")
        # 2. Tall safe cabinet (sfz_baoxianxiang) at east-south wall
        self.decor("sfz_baoxianxiang", (-5165, 62, 2374), "west", role="Сейф-шкаф спецпроб (лут)")
        # 3. Precision tool case (sfz_gongjuxiang) at south wall
        self.decor("sfz_gongjuxiang", (-5172, 62, 2376), "north", role="Кейс специнструмента лаборатории (лут)")

        # Rich chemical/bio lab equipment (fills the room organically with a central lab island!)
        self.decor("yao_xiang_4", (-5175, 62, 2372), "east", role="Главная приборная стойка лаборатории")
        self.decor("yao_xiang_2", (-5175, 62, 2375), "east", role="Аналитический прибор 1")
        self.decor("yao_xiang_3", (-5174, 62, 2376), "north", role="Аналитический прибор 2")
        # Island medical/lab counter (breaks empty centre, full walk-around preserved!)
        self.decor("yi_liao_gui_1", (-5171, 62, 2373), "east", role="Островная лабораторная тумба анализа")
        # North wall flanking doorway
        self.decor("sfz_yaojiazi", (-5173, 62, 2369), "south", role="Полка с препаратами и реактивами")
        self.decor("sfz_xishouchi", (-5167, 62, 2369), "south", role="Раковина дезактивации")
        self.decor("du_yao_tong_1", (-5175, 62, 2369), "east", role="Бочка биоопасных реагентов")
        self.decor("sfz_ganranwuzhi", (-5165, 62, 2369), "west", role="Контейнер заражённого материала")

        # Rich visible lab floor clutter (8 clusters — clearly visible from doorway!)
        self.decor("sfz_sanluoyaopin", (-5168, 62, 2372), "west", role="Рассыпанные препараты у стола")
        self.decor("sfz_sanluoyaopin_2", (-5173, 62, 2371), "east", role="Медпринадлежности у полки")
        self.decor("sfz_laji_5", (-5174, 62, 2370), "south", role="Упаковка реактивов")
        self.decor("sfz_lajidai", (-5166, 62, 2373), "west", role="Мешок лабораторных отходов")
        self.decor("sfz_laji_4", (-5169, 62, 2375), "north", role="Бумаги анализов у сейфа")
        self.decor("sfz_wenjian_33", (-5172, 62, 2371), "south", role="Журнал проб на полу")
        self.decor("sfz_shuipinglaji", (-5168, 62, 2374), "north", role="Пустая склянка у раковины")
        self.decor("sfz_laji_3", (-5173, 62, 2375), "east", role="Сор у приборов")

    # ==================================================================
    # 6. OPEN HALLS FURNISHING & ABUNDANT FLOOR DEBRIS
    # ==================================================================
    def furnish_open_halls(self):
        self.part = "6_open_halls_props"
        # A. Central Cooling Shaft Chamber instruments
        self.decor("yao_xiang_3", (-5179, 62, 2354), "east", role="Контрольный прибор шахты (запад)")
        self.decor("yao_xiang_3", (-5173, 62, 2358), "west", role="Контрольный прибор шахты (восток)")
        self.decor("dian_xiang_5", (-5179, 62, 2358), "east", role="Щит питания центральной шахты")

        # B. North Gallery observation & research desk
        self.decor("sfz_zhuozi_2", (-5184, 62, 2345), "south", role="Стол дежурного исследователя")
        self.decor("sfz_laoshishouyinji", (-5184, 63, 2345), "south", role="Радиостанция контроля")
        self.decor("sfz_wenjian_35", (-5185, 63, 2345), "south", role="Журнал наблюдений")
        self.decor("sfz_dengzi", (-5184, 62, 2346), "north", role="Стул дежурного (прямо у стола)")
        self.decor("yao_xiang_2", (-5187, 62, 2346), "east", role="Осциллограф поста наблюдения")
        self.decor("sfz_wenjiangui", (-5181, 62, 2345), "north", role="Шкаф рабочих журналов")
        self.decor("sfz_lajitong", (-5187, 62, 2348), "east", role="Урна поста наблюдения")
        self.decor("huo_jia_3", (-5166, 62, 2348), "west", role="Стеллаж с пробами у восточной стены")

        # C. South Gallery decontamination & hazard station (chair properly seated at table, muted barrels!)
        self.decor("sfz_fushetong", (-5187, 62, 2366), "east", role="Бочка радиоактивных отходов в углу")
        self.decor("sfz_youtong", (-5187, 62, 2364), "east", role="Техническая бочка дезактивации")
        self.decor("du_yao_tong_2", (-5185, 62, 2367), "north", role="Бочка реагентов у стены")
        self.decor("sfz_zhuozi_2", (-5181, 62, 2367), "north", role="Стол дезактивации")
        self.decor("yi_lao_xiang_1", (-5181, 63, 2367), "north", role="Аптечка дезактивации")
        # Chair directly facing table at Z=2366 (NOT blocking main walkway!)
        self.decor("sfz_dengzi", (-5181, 62, 2366), "south", role="Стул поста дезактивации (у стола)")
        self.decor("sfz_csganranbiaozhi", (-5168, 62, 2367), "north", role="Знак заражения у входа в спецотсек")
        self.decor("dian_xiang_5", (-5166, 62, 2363), "west", role="Щиток южного сектора")

        # D. Eastern Pump & Generator Hall — TRUE industrial engine & pump room!
        self.decor("sfz_fadianji", (-5163, 62, 2346), "south", role="Резервный дизель-генератор 1")
        self.decor("sfz_fadianji", (-5159, 62, 2346), "south", role="Резервный дизель-генератор 2")
        self.decor("sfz_dianping", (-5161, 62, 2345), "south", role="Аккумуляторный блок")
        self.decor("sfz_gongjuxiang", (-5157, 62, 2345), "south", role="Инструментальный кейс механика")
        self.decor("dian_xiang_5", (-5164, 62, 2350), "east", role="Распредшкаф насосной")
        self.decor("sfz_youtong", (-5164, 62, 2352), "east", role="Бочка масла для дизелей")
        # South pump/repair bay (X=-5164..-5157, Z=2360..2370)
        self.decor("gong_zuo_tai_2", (-5164, 62, 2362), "east", role="Ремонтный верстак насосной")
        self.decor("huo_jia_3", (-5164, 62, 2366), "east", role="Стеллаж запчастей и насосов")
        self.decor("sfz_tiejiazi", (-5163, 62, 2369), "east", role="Техническая полка")
        self.decor("sfz_peijianxiang", (-5162, 62, 2370), "north", role="Кейс насосных деталей")
        self.decor("sfz_youtong", (-5159, 62, 2370), "north", role="Бочка ГСМ")
        self.decor("sfz_youtong", (-5158, 62, 2370), "north", role="Вторая бочка ГСМ")
        self.decor("sfz_lajitong", (-5160, 62, 2370), "north", role="Технический бак отходов")
        self.decor("shui_guan_1", (-5159, 62, 2362), "west", role="Секция насосных труб на ремонте")

        # E. Rich, purposeful floor debris across Main Hall, East Pump Hall & Gallery (20+ items!)
        for pid, pos, fac, role in [
            ("sfz_laji_4", (-5186, 62, 2350), "east", "Бумаги и сор у западной стены"),
            ("sfz_laji_5", (-5186, 62, 2361), "east", "Раздавленная тара у южной секции"),
            ("sfz_laji_3", (-5184, 62, 2352), "south", "Упаковочный сор у западного пилона"),
            ("sfz_lajidai", (-5187, 62, 2352), "east", "Мусорный мешок у северного угла шлюза"),
            ("sfz_wenjian_33", (-5178, 62, 2345), "south", "Рассыпанные отчёты в северной галерее"),
            ("sfz_wenjian_34", (-5174, 62, 2345), "south", "Уроненный журнал у двери архива"),
            ("sfz_shuipinglaji", (-5177, 62, 2347), "south", "Брошенная бутылка у поста"),
            ("sfz_laji_4", (-5175, 62, 2350), "north", "Обрывки бумаг у центральной шахты"),
            ("sfz_lajidai", (-5167, 62, 2345), "south", "Мешок мусора в северо-восточном углу"),
            ("sfz_laji_5", (-5167, 62, 2351), "west", "Коробка у стеллажа главного зала"),
            ("sfz_laji_3", (-5167, 62, 2366), "west", "Обрывки упаковки у южного угла"),
            ("sfz_laji_4", (-5174, 62, 2367), "north", "Бумаги и мусор у двери спецотсека"),
            ("sfz_laji_5", (-5178, 62, 2367), "north", "Сор у стола дезактивации"),
            ("sfz_dishangsanluodezhuantou", (-5183, 62, 2362), "east", "Осыпавшийся бетон у пилона"),
            # East Pump Hall debris
            ("sfz_laji_3", (-5162, 62, 2349), "east", "Ветошь и упаковка у дизелей"),
            ("sfz_laji_4", (-5158, 62, 2348), "south", "Бумажный сор у щитов насосной"),
            ("sfz_lajidai", (-5157, 62, 2351), "west", "Мешок техмусора у северного бассейна"),
            ("sfz_laji_5", (-5162, 62, 2360), "east", "Упаковка запчастей у верстака"),
            ("sfz_dishangsanluodezhuantou", (-5158, 62, 2367), "north", "Осыпавшийся бетон у южного бассейна"),
            ("sfz_laji_3", (-5161, 62, 2367), "west", "Сор у стеллажа запчастей"),
            ("sfz_shuipinglaji", (-5162, 62, 2364), "east", "Бутылка у верстака"),
            # Gallery debris
            ("sfz_laji_5", (-5150, 64, 2333), "east", "Сор у стены северной галереи"),
            ("sfz_laji_4", (-5150, 64, 2348), "east", "Бумаги в восточной галерее"),
        ]:
            self.decor(pid, pos, fac, role=role)

    # ==================================================================
    # 7. STATIC VERIFICATIONS
    # ==================================================================
    def verify_all(self):
        # 1. Verify EVERY deng_1 and bunker_cable support AND zero adjacency collision between deng_1 & ceiling cable
        ceiling_cables = set()
        lamps = set()
        for pos, blk in self.edits.items():
            n = get(blk, "Name")
            x, y, z = pos
            if n == "zcraft_decorations:deng_1":
                lamps.add(pos)
                above = self.cur_name((x, y + 1, z))
                if above in AIR or above == "framedblocks:framed_collapsible_block":
                    raise AssertionError(f"Floating/non-flush deng_1 at {pos}: above is {above}")
            elif n == "raidpack:bunker_cable":
                mount = get(get(blk, "Properties", {}), "mount", "")
                if mount == "ceiling":
                    ceiling_cables.add(pos)
                sup = {
                    "ceiling": (x, y + 1, z),
                    "wall_north": (x, y, z - 1),
                    "wall_south": (x, y, z + 1),
                    "wall_west": (x - 1, y, z),
                    "wall_east": (x + 1, y, z),
                }[mount]
                sn = self.cur_name(sup)
                if sn in AIR:
                    raise AssertionError(f"Floating bunker_cable ({mount}) at {pos}: support {sup} is {sn}")

        for lx, ly, lz in lamps:
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    if (lx + dx, ly, lz + dz) in ceiling_cables:
                        raise AssertionError(f"Lamp {(lx,ly,lz)} too close to ceiling cable {(lx+dx,ly,lz+dz)}!")

        # 2. Strict 3D flood-fill isolation of both locked rooms
        for rname, spec in LOCKED_ROOMS.items():
            assert self.cur_name(spec["door_lower"]) == "minecraft:iron_door"
            assert self.cur_name(spec["door_upper"]) == "minecraft:iron_door"
            assert self.cur_name(spec["safe"]) == "raidpack:granit_gold_safe"
            x0, x1, y0, y1, z0, z1 = spec["interior"]
            start = spec["inside"]
            q = deque([start])
            visited = {start}
            while q:
                cx, cy, cz = q.popleft()
                if not (x0 <= cx <= x1 and y0 <= cy <= y1 and z0 <= cz <= z1):
                    raise AssertionError(f"ISOLATION BREACH in {rname}: escaped to {(cx, cy, cz)}!")
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    np = (cx + dx, cy + dy, cz + dz)
                    if np in visited:
                        continue
                    nn = self.cur_name(np)
                    if nn in AIR or nn == "minecraft:water" or nn.startswith("zcraft_decorations:") or nn == "raidpack:bunker_cable":
                        visited.add(np)
                        q.append(np)

        # 3. Walkable 2-high routes from both entrances & inside locked rooms
        def bfs_walkable(start_pos, targets):
            q = deque([start_pos])
            seen = {start_pos}
            found = set()
            while q:
                cx, cy, cz = q.popleft()
                if (cx, cy, cz) in targets:
                    found.add((cx, cy, cz))
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    for dy in (0, 1, -1):
                        nx, ny, nz = cx + dx, cy + dy, cz + dz
                        if (nx, ny, nz) in seen:
                            continue
                        if not (-5193 <= nx <= -5146 and 61 <= ny <= 66 and 2324 <= nz <= 2376):
                            continue
                        foot = self.cur_name((nx, ny, nz))
                        head = self.cur_name((nx, ny + 1, nz))
                        below = self.cur_name((nx, ny - 1, nz))
                        ok_foot = foot in AIR or "stairs" in foot or "ladder" in foot
                        ok_head = head in AIR or "ladder" in head
                        ok_below = below not in AIR and below != "minecraft:water"
                        if ok_foot and ok_head and ok_below:
                            seen.add((nx, ny, nz))
                            q.append((nx, ny, nz))
            missing = targets - found
            if missing:
                raise AssertionError(f"Unreachable targets from {start_pos}: {missing}")

        bfs_walkable(
            (-5192, 62, 2356),
            {
                (-5171, 62, 2345),
                (-5170, 62, 2367),
                (-5176, 62, 2356),
                (-5161, 62, 2356),
                (-5149, 64, 2356),
                (-5149, 64, 2326),
                (-5149, 64, 2370),
            },
        )
        for rname, spec in LOCKED_ROOMS.items():
            sx, sy, sz = spec["safe"]
            front = (sx, sy, sz + 1) if spec["safe_facing"] == "south" else (sx, sy, sz - 1)
            bfs_walkable(spec["inside"], {front})

    def build(self):
        self.build_western_airlock()
        self.build_main_hall()
        self.build_eastern_hall_and_gallery()
        self.build_locked_room_archive()
        self.build_locked_room_biolab()
        self.furnish_open_halls()
        self.verify_all()
        return self


def patch_mca_timestamps(region_path: Path, chunk_coords: set[tuple[int, int]]):
    data = bytearray(region_path.read_bytes())
    now = int(time.time())
    for cx, cz in chunk_coords:
        idx = (cx & 31) + (cz & 31) * 32
        struct.pack_into(">I", data, 4096 + idx * 4, now)
    region_path.write_bytes(data)


def acquire_session_lock(world: Path):
    lock_path = world / "session.lock"
    fd = os.open(str(lock_path), os.O_RDWR | os.O_CREAT)
    try:
        import msvcrt
        msvcrt.locking(fd, msvcrt.LK_NBLCK, 1)
    except OSError as exc:
        os.close(fd)
        raise RuntimeError(f"World is locked (is Minecraft open?): {lock_path}") from exc
    return fd


def release_session_lock(fd: int):
    try:
        import msvcrt
        os.lseek(fd, 0, os.SEEK_SET)
        msvcrt.locking(fd, msvcrt.LK_UNLCK, 1)
    finally:
        os.close(fd)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = NiiLabPlan(view).build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Underground Lab rebuild v2 ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, ZCraft anchors: {len(plan.anchors)}")
    print(f"  Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    for rn, sp in LOCKED_ROOMS.items():
        print(f"    {rn}: door={sp['door_lower']}..{sp['door_upper']} facing={sp['facing']} inside={sp['inside']} safe={sp['safe']}({sp['safe_facing']})")

    if not args.apply:
        print("\nDry-run passed ALL checks! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"nii-underground-lab-v2-{ts}"
        bdir.mkdir(parents=True, exist_ok=True)
        (bdir / "region").mkdir(exist_ok=True)

        before_hashes = {}
        for rx, rz in sorted(regions):
            rname = f"r.{rx}.{rz}.mca"
            src = WORLD / "region" / rname
            shutil.copy2(src, bdir / "region" / rname)
            before_hashes[rname] = digest(src)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            paths, _changed = stage_plan(plan, tmp_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = tmp_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in chunks if cx // 32 == rx and cz // 32 == rz}
                halo = {(cx + dx, cz + dz) for cx, cz in r_chunks for dx in (-1, 0, 1) for dz in (-1, 0, 1)
                        if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz}
                patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            journal = [
                {"pos": list(pos), "before": get(view.block(pos), "Name"), "after": get(blk, "Name"), "has_be_after": pos in plan.bes}
                for pos, blk in sorted(plan.edits.items())
            ]
            with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as jf:
                json.dump(journal, jf)

            after_hashes = {}
            for rname, staged_file in staged_files:
                target = WORLD / "region" / rname
                if digest(target) != before_hashes[rname]:
                    raise RuntimeError(f"Region {rname} changed externally!")
                tmp_target = target.with_suffix(".mca.tmp")
                shutil.copy2(staged_file, tmp_target)
                os.replace(tmp_target, target)
                after_hashes[rname] = digest(target)

        verify_view = WorldView(WORLD)
        for pos, expected_blk in plan.edits.items():
            assert verify_view.block(pos) == expected_blk, f"Mismatch at {pos}"
        for pos, expected_be in plan.bes.items():
            actual_be = verify_view.entities.get(pos)
            assert actual_be and get(actual_be, "id") == get(expected_be, "id"), f"BE mismatch at {pos}"

        report = {
            "location": "Подземная лаборатория под НИИ Агропром (v2 после полировки)",
            "timestamp_utc": ts,
            "world": str(WORLD),
            "edited_cells": len(plan.edits),
            "block_entities": len(plan.bes),
            "zcraft_anchors": plan.anchors,
            "locked_rooms": LOCKED_ROOMS,
            "chunks": sorted([list(c) for c in chunks]),
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
            "parts": dict(plan.parts),
        }
        (bdir / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"\nAPPLIED & VERIFIED! Backup saved to: {bdir}")
        print(f"  SHA-256 before: {before_hashes}")
        print(f"  SHA-256 after:  {after_hashes}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
