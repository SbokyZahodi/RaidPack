"""Sculpt Комплекс «Гранит» into non-cubic reinforced-concrete architecture with FramedBlocks.

Targets only saves/projecty-world (never touches minecraft/projecty/projecty-world).
Dry-run by default; pass --apply with Minecraft closed to write safely with
exclusive session.lock, staged MCA verification, and SHA-256 backups.

Architectural zones transformed:
  1. Main bunker semicircular concrete arch (smooth continuous outer & inner curves,
     symmetric corbel haunches, zero stair-stepping).
  2. Upper concrete portal shield parapet, rain-shedding beveled cornice,
     4 battered concrete counterfort buttresses with corbels, splayed entrance jambs,
     battered blast piers (replacing broken placeholder slopes), and armored
     tympanum ventilation cowl.
  3. Symmetrical sloped battered concrete retaining wing walls (West & East)
     and smooth FramedBlocks hillside collar stitching into existing smooth terrain.
  4. KPP guardhouse: thin low-pitched hipped overhanging roof with mounted antenna
     plinths, vertical chamfered exterior corners, and slim steel porch posts.
  5. West PO-2 concrete fence panels (slender precast profile with flared footing),
     sloped/peaked concrete pillar caps, and battered road gate piers.
  6. Bunker entrance vestibule: 45-degree chamfered reinforced-concrete ceiling
     vault haunches continuing the non-cubic language indoors.
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
from datetime import datetime, timezone
import gzip
import hashlib
import json
import math
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state
from nbtlib import get, get_list, read_nbt, set_value
import smooth_terrain as terrain

WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
PROTECTED_PREFIXES = ("zcraft_decorations:", "raidpack:")
PROTECTED_EXACT = {
    "minecraft:light",
    "minecraft:redstone_lamp",
    "minecraft:nether_quartz_ore",  # Steel truss over bunker portal
    "minecraft:iron_bars",
    "minecraft:cobweb",
    "minecraft:ice",
    "minecraft:orange_glazed_terracotta",
    "minecraft:polished_blackstone_button",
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


def make_post_state(axis: str) -> dict:
    return state(
        "framedblocks:framed_post",
        axis=axis,
        glowing="false",
        propagates_skylight="false",
        waterlogged="false",
    )


def camo_compound(material: str, props: dict[str, str] | None = None) -> tuple[int, dict]:
    full_name = material if ":" in material else "minecraft:" + material
    st = {"Name": (8, full_name)}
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


def make_post_be(
    x: int, y: int, z: int, material: str, props: dict[str, str] | None = None
) -> dict:
    return {
        "id": (8, "framedblocks:framed_tile"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": camo_compound(material, props),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def decode_up_corners(view: WorldView, bx: int, bz: int) -> tuple[int, int, int, int] | None:
    """Return top surface height in sixteenths (NW, SW, SE, NE) for an existing terrain column."""
    for y in range(95, 68, -1):
        b = view.block((bx, y, bz))
        n = get(b, "Name")
        if n in AIR or n in (
            "minecraft:grass",
            "minecraft:tall_grass",
            "minecraft:fern",
            "minecraft:large_fern",
            "minecraft:light",
        ):
            continue
        if n == "framedblocks:framed_collapsible_block":
            be = view.entities.get((bx, y, bz))
            if be and get(be, "face") == 1 and "offsets" in be:
                off = get(be, "offsets", 0)
                return tuple(16 * (y + 1) - ((off >> (5 * i)) & 31) for i in range(4))
        top = 16 * (y + 1)
        return (top, top, top, top)
    return None


class GranitFramedPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"

    def _assert_safe(self, pos: tuple[int, int, int], allow_old_framed: bool = True):
        x, y, z = pos
        if not (-5502 <= x <= -5445 and 72 <= y <= 92 and 2142 <= z <= 2208):
            raise ValueError(f"Edit outside Granit bounds: {pos}")
        # Never touch the armored vehicle in the west courtyard!
        if -5489 <= x <= -5479 and 73 <= y <= 76 and 2187 <= z <= 2194:
            raise ValueError(f"Protected armored vehicle cell: {pos}")
        old = get(self.view.block(pos), "Name")
        if any(old.startswith(pref) for pref in PROTECTED_PREFIXES):
            raise ValueError(f"Protected mod/prop block {old} at {pos}")
        if old in PROTECTED_EXACT:
            raise ValueError(f"Protected architectural fixture {old} at {pos}")
        if old.startswith("framedblocks:") and not allow_old_framed:
            raise ValueError(f"Protected existing FramedBlock {old} at {pos}")
        if "sign" in old or "wood" in old or "leaves" in old or "log" in old:
            raise ValueError(f"Protected sign/tree block {old} at {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        self._assert_safe(pos)
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("air")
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
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths, props=props)
        self.parts[self.part] += 1

    def put_post(
        self,
        pos: tuple[int, int, int],
        material: str,
        axis: str = "y",
        props: dict[str, str] | None = None,
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_post_state(axis)
        self.bes[pos] = make_post_be(*pos, material, props=props)
        self.parts[self.part] += 1

    # ------------------------------------------------------------------
    # 1. Main Bunker Semicircular Concrete Arch (Z=2155..2156)
    # ------------------------------------------------------------------
    def build_bunker_arch(self):
        self.part = "1_bunker_arch"
        CX = -5474  # Center block X; world symmetry center is -5473.5

        # Clear old blocky arch teeth & stray oak_planks in arch footprint
        for z in (2155, 2156):
            for x in range(CX - 8, CX + 9):
                for y in range(80, 89):
                    old = get(self.view.block((x, y, z)), "Name")
                    if old in ("minecraft:chiseled_quartz_block", "minecraft:oak_planks"):
                        self.put_air((x, y, z))
        # Remove asymmetrical hanging arch stub on left (X=-5482, Y=78..79, Z=2155..2156)
        for z in (2155, 2156):
            for y in (78, 79):
                if get(self.view.block((-5482, y, z)), "Name") == "minecraft:chiseled_quartz_block":
                    self.put_air((-5482, y, z))

        # Exact watertight piecewise-linear smooth semicircular arch profile.
        # Symmetric for dx = 0..8 (east half) and mirrored for -dx (west half).
        # Every block boundary shares exact 1/16 corner coordinates!
        #
        # For each (dx, y) on the RIGHT half (dx >= 0):
        #   ('solid',)
        #   ('up', d_inner, d_outer)       -> west=d_inner, east=d_outer on right half
        #   ('down', d_inner, d_outer)     -> west=d_inner, east=d_outer on right half
        #   ('east', d_top, d_bot)         -> outer steep leg (mirrored to 'west' on left half)
        #   ('west', d_top, d_bot)         -> inner steep leg (mirrored to 'east' on left half)
        arch_half: dict[tuple[int, int], tuple] = {
            # Crown (dx = 0): smooth flat crown at 88 + 14/16, inner soffit at 87 + 2/16
            (0, 88): ("up", 14, 14),
            (0, 87): ("down", 14, 14),
            # dx = 1: outer 14->12, inner 2->0 (down depth 14->16)
            (1, 88): ("up", 14, 12),
            (1, 87): ("down", 14, 16),
            # dx = 2: outer 12->8, solid Y=87, inner at Y=86 (0->6 down depth)
            (2, 88): ("up", 12, 8),
            (2, 87): ("solid",),
            (2, 86): ("down", 0, 6),
            # dx = 3: outer 8->0, solid Y=87, inner at Y=86 (6->16 down depth)
            (3, 88): ("up", 8, 0),
            (3, 87): ("solid",),
            (3, 86): ("down", 6, 16),
            # dx = 4: outer 16->0 at Y=87 (45 deg), solid Y=86, inner 0->16 at Y=85 (45 deg)
            (4, 87): ("up", 16, 0),
            (4, 86): ("solid",),
            (4, 85): ("down", 0, 16),
            # dx = 5: outer 16->0 at Y=86 (45 deg), solid Y=85, inner steep leg Y=84..83
            (5, 86): ("up", 16, 0),
            (5, 85): ("solid",),
            (5, 84): ("west", 16, 8),
            (5, 83): ("west", 8, 0),
            # dx = 6: outer steep leg Y=85..84, solid Y=83, inner steep leg Y=82..80
            (6, 85): ("east", 0, 8),
            (6, 84): ("east", 8, 16),
            (6, 83): ("solid",),
            (6, 82): ("west", 16, 10),
            (6, 81): ("west", 10, 4),
            (6, 80): ("west", 4, 0),
            # dx = 7: outer steep leg Y=83..81, solid Y=80
            (7, 83): ("east", 0, 6),
            (7, 82): ("east", 6, 12),
            (7, 81): ("east", 12, 16),
            (7, 80): ("solid",),
            # dx = 8: outer base springer at Y=80 flaring seamlessly into cornice
            (8, 80): ("up", 16, 14),
        }

        mat = "chiseled_quartz_block"
        for z in (2155, 2156):
            for (dx, y), spec in arch_half.items():
                signs = (1,) if dx == 0 else (1, -1)
                for s in signs:
                    x = CX + s * dx
                    kind = spec[0]
                    if kind == "solid":
                        self.put_solid((x, y, z), mat)
                    elif kind == "up":
                        d_in, d_out = spec[1], spec[2]
                        if dx == 8 and z == 2156:
                            d_out = 4
                        dw, de = (d_in, d_out) if s > 0 else (d_out, d_in)
                        if z == 2156:
                            dws = max(0, dw - 1) if dw > 0 else 0
                            des = max(0, de - 1) if de > 0 else 0
                            self.put_frame((x, y, z), mat, "up", (dw, dws, des, de))
                        else:
                            self.put_frame((x, y, z), mat, "up", (dw, dw, de, de))
                    elif kind == "down":
                        d_in, d_out = spec[1], spec[2]
                        dw, de = (d_in, d_out) if s > 0 else (d_out, d_in)
                        # face='down' order: (SW, NW, NE, SE)
                        self.put_frame((x, y, z), mat, "down", (dw, dw, de, de))
                    elif kind == "east":
                        d_top, d_bot = spec[1], spec[2]
                        if s > 0:
                            # face='east' order: (TS, BS, BN, TN)
                            self.put_frame((x, y, z), mat, "east", (d_top, d_bot, d_bot, d_top))
                        else:
                            # Mirrored to face='west' order: (TN, BN, BS, TS)
                            self.put_frame((x, y, z), mat, "west", (d_top, d_bot, d_bot, d_top))
                    elif kind == "west":
                        d_top, d_bot = spec[1], spec[2]
                        if s > 0:
                            # face='west' order: (TN, BN, BS, TS)
                            self.put_frame((x, y, z), mat, "west", (d_top, d_bot, d_bot, d_top))
                        else:
                            # Mirrored to face='east' order: (TS, BS, BN, TN)
                            self.put_frame((x, y, z), mat, "east", (d_top, d_bot, d_bot, d_top))

        # Symmetrical angled concrete corbel haunches directly under arch bases (Y=79, Z=2155 only)
        # Keep Z=2156 clean so the protruding semicircular arch lands crisply on the Y=80 cornice!
        for x in (CX - 7, CX + 7):
            if get(self.view.block((x, 79, 2156)), "Name") in ("framedblocks:framed_collapsible_block", "minecraft:chiseled_quartz_block"):
                self.put_air((x, 79, 2156))
        self.put_frame((CX - 7, 79, 2155), mat, "down", (8, 12, 0, 0))
        self.put_frame((CX + 7, 79, 2155), mat, "down", (0, 0, 12, 8))
        self.put_frame((CX - 8, 79, 2155), mat, "south", (16, 4, 4, 16))
        self.put_frame((CX + 8, 79, 2155), mat, "south", (16, 4, 4, 16))

        # Ensure backing wall at Z=2154 behind the curved arch has solid stone up to Y=88
        for dx in range(-7, 8):
            x = CX + dx
            for y in range(80, 88):
                cur = get(self.view.block((x, y, 2154)), "Name")
                if cur in ("minecraft:dirt", "minecraft:grass_block") and abs(dx) <= 6 and y <= 86:
                    self.put_solid((x, y, 2154), "stone")
            # Clear any raw floating grass/dirt protruding at Z=2154 above the arch crown (Y=89+)
            for cy in range(89, 92):
                cur = get(self.view.block((x, cy, 2154)), "Name")
                if cur in ("minecraft:dirt", "minecraft:grass_block"):
                    self.put_air((x, cy, 2154))

    # ------------------------------------------------------------------
    # 2. Upper Gable Coping, Cornice, Buttresses, Blast Piers & Tympanum
    # ------------------------------------------------------------------
    def build_bunker_facade_details(self):
        self.part = "2_facade_details"
        CX = -5474

        # A. Smooth 45-degree trapezoidal concrete parapet coping along the upper gable wings (Z=2154)
        # Rises smoothly from Y=81.0 at the outer wing end (-5492 / -5456) up to Y=88.5 at the arch,
        # completely covering the Z=2153 hillside backing so ZERO stone stair-steps appear behind it!
        # Profile (idx = 0..9 from outer end inward): (by, d_outer, d_inner)
        wing_profile = [
            (81, 0, 16),   # idx=0: 81.0 -> 82.0 (45 deg)
            (82, 0, 16),   # idx=1: 82.0 -> 83.0
            (83, 0, 16),   # idx=2: 83.0 -> 84.0
            (84, 0, 16),   # idx=3: 84.0 -> 85.0
            (85, 0, 16),   # idx=4: 85.0 -> 86.0
            (86, 0, 16),   # idx=5: 86.0 -> 87.0
            (87, 0, 12),   # idx=6: 87.0 -> 87.75 (gentle crest transition)
            (87, 12, 16),  # idx=7: 87.75 -> 88.0
            (88, 0, 8),    # idx=8: 88.0 -> 88.5 (meets arch shoulder cleanly)
            (88, 8, 12),   # idx=9: 88.5 -> 88.75 (tucks right behind arch!)
        ]
        for side in (-1, 1):
            for idx, (by, d_outer, d_inner) in enumerate(wing_profile):
                x = (-5492 + idx) if side < 0 else (-5456 - idx)
                dw, de = (d_outer, d_inner) if side < 0 else (d_inner, d_outer)
                # Fill concrete shield cleanly from Y=80 up to by - 1
                for fy in range(80, by):
                    self.put_solid((x, fy, 2154), "stone")
                # Smooth sloped coping cap at (x, by, 2154)
                self.put_frame((x, by, 2154), "chiseled_quartz_block", "up", (dw, dw, de, de))
                # Clear ALL blocks above coping up to Y=91 (no floating grass/dirt overhang!)
                for cy in range(by + 1, 92):
                    cur = get(self.view.block((x, cy, 2154)), "Name")
                    if cur in (
                        "minecraft:stone",
                        "minecraft:dirt",
                        "minecraft:grass_block",
                        "framedblocks:framed_collapsible_block",
                    ):
                        self.put_air((x, cy, 2154))
                # Smooth grass hill ridge right behind the parapet at Z=2153 so turf meets the parapet
                # smoothly without raw vertical stone cliffs poking above the concrete coping!
                # At Z=2153, south edge matches parapet top (by*16 + d), north edge rises gently +8/16.
                h_sw = by * 16 + dw
                h_se = by * 16 + de
                h_nw = min(90 * 16, h_sw + 10)
                h_ne = min(90 * 16, h_se + 10)
                hi = max(h_nw, h_sw, h_se, h_ne)
                gby = (hi - 1) // 16
                gbase = gby * 16
                gds = tuple(max(0, min(16, h - gbase)) for h in (h_nw, h_sw, h_se, h_ne))
                for fy in range(80, gby):
                    cur = get(self.view.block((x, fy, 2153)), "Name")
                    if cur in AIR or cur == "minecraft:grass_block":
                        self.put_solid((x, fy, 2153), "dirt")
                self.put_frame((x, gby, 2153), "grass_block", "up", gds, props={"snowy": "false"})
                for cy in range(gby + 1, 92):
                    cur = get(self.view.block((x, cy, 2153)), "Name")
                    if cur in ("minecraft:grass_block", "minecraft:dirt", "minecraft:stone", "minecraft:grass", "minecraft:fern", "minecraft:tall_grass"):
                        self.put_air((x, cy, 2153))

        # B. Horizontal Concrete Rain-Drip Cornice (Y=80, Z=2155, X=-5492..-5483 and X=-5465..-5456)
        # Slopes forward toward south (NW=15, SW=10, SE=10, NE=15) so it sheds rainwater
        # and reads as a crisp beveled concrete brow instead of a chunky 1m slab.
        for x in list(range(-5492, -5482)) + list(range(-5465, -5455)):
            self.put_frame((x, 80, 2155), "chiseled_quartz_block", "up", (15, 10, 10, 15))

        # C. Four Battered Reinforced-Concrete Counterfort Buttresses + Corbels (Y=73..79, Z=2155)
        # Continuous vertical taper: 12->10->8->6->5->4->5->14 (zero vertical steps!)
        buttress_profile = [
            (73, "magenta_wool", 10, 12),        # Heavy dark concrete footing base
            (74, "gray_wool", 8, 10),            # Vertical ribbed concrete slab
            (75, "gray_wool", 6, 8),
            (76, "gray_wool", 5, 6),
            (77, "gray_wool", 4, 5),
            (78, "gray_wool", 5, 4),             # Begins flaring outward into corbel
            (79, "chiseled_quartz_block", 15, 5),# Angled concrete corbel supporting cornice
        ]
        for bx in (-5490, -5486, -5462, -5458):
            for y, mat, d_top, d_bot in buttress_profile:
                # face='south' order: (TW, BW, BE, TE)
                self.put_frame((bx, y, 2155), mat, "south", (d_top, d_bot, d_bot, d_top))

        # D. Flanking Portal Blast Bumpers / Wheel-Guard Piers (X=-5484..-5482 and -5466..-5464)
        # Replaces the 6 broken yellow-X framed_slope placeholders at Y=75!
        # Continuous battered reinforced-concrete wedge from Y=73 to Y=76: 16->13->10->0
        for px in (-5484, -5483, -5482, -5466, -5465, -5464):
            self.put_frame((px, 73, 2155), "magenta_wool", "south", (13, 16, 16, 13))
            self.put_frame((px, 74, 2155), "stone_bricks", "south", (10, 13, 13, 10))
            self.put_frame((px, 75, 2155), "chiseled_quartz_block", "south", (0, 10, 10, 0))

        # E. Splayed / Chamfered Main Bunker Entrance Jambs (X=-5479 and X=-5469, Y=73..78, Z=2155)
        # Bevels the doorway frame outward toward the courtyard at 31 deg (widening entrance!).
        for y in range(73, 79):
            mat = "magenta_wool" if y == 73 else "gray_wool"
            # West jamb (X=-5479): east face beveled (north=16 flush with wall, south=10 splayed)
            # face='east' order: (TS, BS, BN, TN)
            self.put_frame((-5479, y, 2155), mat, "east", (10, 10, 16, 16))
            # East jamb (X=-5469): west face beveled (north=16 flush with wall, south=10 splayed)
            # face='west' order: (TN, BN, BS, TS)
            self.put_frame((-5469, y, 2155), mat, "west", (16, 16, 10, 10))
        # Upper doorway lintel corner brackets at Y=79 (Z=2155) framing the steel truss beam
        self.put_frame((-5478, 79, 2155), "stone_bricks", "down", (16, 16, 4, 4))
        self.put_frame((-5470, 79, 2155), "stone_bricks", "down", (4, 4, 16, 16))

        # F. Armored Sloped Ventilation Cowl in the Dark Tympanum (X=-5475..-5473, Y=81..83, Z=2155)
        # Replaces broken framed_sloped_stairs + boxy stone/sand lump
        for vx in (-5475, -5474, -5473):
            self.put_frame((vx, 81, 2155), "black_concrete", "south", (11, 5, 5, 11))
            self.put_frame((vx, 82, 2155), "cyan_terracotta", "south", (12, 11, 11, 12))
            self.put_frame((vx, 83, 2155), "cyan_terracotta", "up", (10, 2, 2, 10))

    # ------------------------------------------------------------------
    # 3. Symmetrical Sloped Retaining Wing Walls & Smooth Hillside Collar
    # ------------------------------------------------------------------
    def build_retaining_wings_and_hillside(self):
        self.part = "3_retaining_wings_and_hillside"

        # Symmetrical sloped concrete retaining wing walls at X=-5493 (West) and X=-5455 (East),
        # running from Z=2155 (height Y=80.25) smoothly down to Z=2162 (height Y=73.25)
        # at an exact 14/16 drop per block (or 16/16 = 45 deg so every block stays inside one Y!).
        # Check: 16/16 drop per block from Z=2155 (Y=80.0->79.0) down to Z=2161 (Y=74.0->73.0):
        # Z=2155: top slopes 80.0 (N) -> 79.0 (S) => block Y=79, face='up', N=16, S=0?
        # Even better: 14/16 drop per block makes a sleek ~41-degree bunker wing wall!
        # Let's use exact 16/16 (45 deg) from Z=2156 to Z=2162 so it is razor-clean:
        #   Z=2155: Y=80, face='up', (15, 10, 10, 15) — connects flush to horizontal cornice!
        #   Z=2156: Y=79 -> 79+10/16 (N) down to 78+14/16? Let's keep every single Z in ONE Y cell!
        #   Choose exact vertices at Z = 2155..2163 (height in sixteenths):
        #     Z=2155 (N edge): 80*16 + 15  -> Z=2156 (S edge of 2155): 80*16 + 0  (Y=80: 15->0)
        #     Z=2156:          80*16 + 0   -> 79*16 + 0  (Y=79: 16->0)
        #     Z=2157:          79*16 + 0   -> 78*16 + 0  (Y=78: 16->0)
        #     Z=2158:          78*16 + 0   -> 77*16 + 0  (Y=77: 16->0)
        #     Z=2159:          77*16 + 0   -> 76*16 + 0  (Y=76: 16->0)
        #     Z=2160:          76*16 + 0   -> 75*16 + 0  (Y=75: 16->0)
        #     Z=2161:          75*16 + 0   -> 74*16 + 0  (Y=74: 16->0)
        #     Z=2162:          74*16 + 0   -> 73*16 + 0  (Y=73: 16->0)
        # WAIT: look how clean that is! Every single block Z=2155..2162 is a continuous 45-degree
        # reinforced concrete wing wall sloping straight from the cornice down to courtyard floor Y=73.0!
        wing_top_n = {}  # (wx, z) -> top height in sixteenths at N and S edge
        for wx, inner_dx in ((-5493, +1), (-5455, -1)):
            for idx, z in enumerate(range(2155, 2163)):
                top_y = 80 - idx
                # Solid concrete backing from Y=73 up to top_y - 1
                for fy in range(73, top_y):
                    self.put_solid((wx, fy, z), "stone_bricks" if fy == 73 else "stone")
                # Sloped concrete coping block at top_y
                dn = 15 if idx == 0 else 16
                ds = 0
                self.put_frame((wx, top_y, z), "chiseled_quartz_block", "up", (dn, ds, ds, dn))
                wing_top_n[(wx, z)] = (top_y * 16 + dn, top_y * 16 + ds)
                # Clear anything hanging above the sloped concrete wing wall up to Y=84
                for cy in range(top_y + 1, 86):
                    cur = get(self.view.block((wx, cy, z)), "Name")
                    if cur in ("minecraft:grass_block", "minecraft:dirt", "minecraft:stone", "minecraft:cobblestone"):
                        self.put_air((wx, cy, z))

            # Fill the 1-block-wide open courtyard trench at Y=72 directly beneath/alongside each wing wall
            # (Photos 3 & 4!) so the sloped concrete plinth sits solidly on concrete ground with ZERO pit!
            ix = wx + inner_dx
            for z in range(2155, 2167):
                if get(self.view.block((ix, 72, z)), "Name") in AIR:
                    self.put_solid((ix, 72, z), "stone")

            # Battered concrete curbing / talus along the inner courtyard base of each wing wall (Y=73, Z=2155..2161)
            for z in range(2155, 2162):
                # Slopes from 9/16 against wing wall down to 0/16 toward courtyard!
                if inner_dx > 0:
                    # West inner toe at X=-5492: high on West, low on East
                    self.put_frame((ix, 73, z), "stone_bricks", "up", (9, 9, 0, 0))
                else:
                    # East inner toe at X=-5456: high on East, low on West
                    self.put_frame((ix, 73, z), "stone_bricks", "up", (0, 0, 9, 9))
            # Clear the old 2nd cobble ramp column if present at Z=2155..2156
            ix2 = wx + 2 * inner_dx
            for z in (2155, 2156):
                cur = get(self.view.block((ix2, 73, z)), "Name")
                if cur == "framedblocks:framed_collapsible_block":
                    self.put_air((ix2, 73, z))

        # Clean up wing-wall toe transitions at Z=2163..2164 (Photos 3 & 4):
        # East lone smooth_stone block breaking the green grass edge at (-5455, 72, 2164) -> grass_block
        if get(self.view.block((-5455, 72, 2164)), "Name") == "minecraft:smooth_stone":
            self.put_solid((-5455, 72, 2164), "grass_block", snowy="false")
        # West abrupt grass cubes at (-5493, 73, 2163..2164) -> smooth sloped grass bank down to courtyard Y=73.0
        self.put_frame((-5493, 73, 2163), "grass_block", "up", (10, 6, 0, 0), props={"snowy": "false"})
        self.put_frame((-5493, 73, 2164), "grass_block", "up", (6, 0, 0, 0), props={"snowy": "false"})

        # Smooth BOTH L-shaped hillside embankments (Z=2148..2165, covering BOTH the outer hillside beside the
        # retaining wing wall AND the turf slope behind the diagonal concrete gable parapet at Z=2148..2153!)
        # using ONE unified strictly SINGLE-LAYER smooth terrain solver (ZERO vertical dirt cliffs, ZERO
        # stair-steps behind the diagonal gable, ZERO lone pillar at X=-5493/-5455, ZERO dark-brown dirt fins!).
        self._smooth_hillside_collar(side=-1)
        self._smooth_hillside_collar(side=+1)

    def _smooth_hillside_collar(self, side: int):
        """Unified strictly single-layer smooth L-shaped hillside collar covering BOTH the outer embankment
        beside the concrete retaining wing wall (Z=2148..2165) AND the turf behind the gable parapet (Z=2148..2153)."""
        z_min, z_max = 2148, 2165
        if side < 0:
            x_outer_min, x_outer_max = -5500, -5494
            wing_x = -5493
            gable_xs = range(-5492, -5483)  # X=-5492..-5484
            all_x_min, all_x_max = -5500, -5484
            wing_vx = -5493
            outer_vx = -5500
            inner_vx = -5483
        else:
            x_outer_min, x_outer_max = -5454, -5446
            wing_x = -5455
            gable_xs = range(-5464, -5455)  # X=-5464..-5456
            all_x_min, all_x_max = -5464, -5446
            wing_vx = -5454
            outer_vx = -5445
            inner_vx = -5464

        # Editable L-shaped cell set:
        #   - Outer embankment: x_outer_min..x_outer_max, Z=2148..2165
        #   - Wing-back column: wing_x, Z=2148..2154 (absorbs the lone pillar at Z=2154!)
        #   - Behind diagonal gable parapet: gable_xs, Z=2148..2153
        cells: set[tuple[int, int]] = set()
        for bx in range(x_outer_min, x_outer_max + 1):
            for bz in range(z_min, z_max + 1):
                cells.add((bx, bz))
        for bz in range(z_min, 2155):
            cells.add((wing_x, bz))
        for bx in gable_xs:
            for bz in range(z_min, 2154):
                cells.add((bx, bz))

        # All vertices belonging to any editable cell
        verts: set[tuple[int, int]] = set()
        for bx, bz in cells:
            verts.add((bx, bz))
            verts.add((bx + 1, bz))
            verts.add((bx, bz + 1))
            verts.add((bx + 1, bz + 1))

        # Exact diagonal gable parapet top height in sixteenths along Z=2154 (matches wing_profile!)
        gable_h_by_idx = [
            81 * 16 + 0,   # idx=0: outer edge of X=-5492 / -5456
            82 * 16 + 0,   # idx=1
            83 * 16 + 0,   # idx=2
            84 * 16 + 0,   # idx=3
            85 * 16 + 0,   # idx=4
            86 * 16 + 0,   # idx=5
            87 * 16 + 0,   # idx=6
            87 * 16 + 12,  # idx=7
            88 * 16 + 0,   # idx=8
            88 * 16 + 8,   # idx=9
            88 * 16 + 12,  # idx=10
        ]

        def gable_vertex_h(vx: int) -> int:
            if side < 0:
                idx = vx - (-5492)
            else:
                idx = (-5455) - vx
            idx = max(0, min(len(gable_h_by_idx) - 1, idx))
            return gable_h_by_idx[idx]

        def wing_target_h(vz: int) -> int:
            if vz <= 2155:
                return 80 * 16 + 12
            if 2156 <= vz <= 2162:
                return (80 - (vz - 2155)) * 16 - 4
            if vz == 2163:
                return 73 * 16 + 10
            if vz == 2164:
                return 73 * 16 + 6
            return 73 * 16

        def sample_outside_vertex(vx: int, vz: int) -> float:
            vals = []
            for bx, bz, cidx in (
                (vx - 1, vz - 1, 2),
                (vx - 1, vz, 3),
                (vx, vz - 1, 1),
                (vx, vz, 0),
            ):
                if (bx, bz) in cells:
                    continue
                cs = decode_up_corners(self.view, bx, bz)
                if cs is not None:
                    vals.append(float(cs[cidx]))
            if vals:
                return sum(vals) / len(vals)
            return float(84 * 16)

        fixed: dict[tuple[int, int], float] = {}
        H: dict[tuple[int, int], float] = {}

        for vx, vz in verts:
            # Vertex is on boundary if any of its 4 incident cells is NOT in `cells`
            incident_outside = any(
                (vx + dx, vz + dz) not in cells for dx in (-1, 0) for dz in (-1, 0)
            )
            if not incident_outside:
                H[(vx, vz)] = float(84 * 16)
                continue

            # Explicit concrete-interface boundary conditions (flush, zero bare dirt!)
            if vz == 2154 and (
                (side < 0 and -5492 <= vx <= -5483) or (side > 0 and -5464 <= vx <= -5455)
            ):
                # Flush with the top edge of the diagonal concrete gable parapet!
                val = float(gable_vertex_h(vx))
            elif vz == 2155 and vx in (wing_vx, wing_x + (0 if side < 0 else 1)):
                # Top corner where wing wall meets gable parapet
                val = float(80 * 16 + 14)
            elif vx == wing_vx and 2155 <= vz <= z_max + 1:
                # Hugging 4/16 behind the concrete retaining wing wall coping
                val = float(wing_target_h(vz))
            elif vx == inner_vx and z_min <= vz <= 2154:
                # Smooth ridge crest running north from the arch shoulder to Z=2148
                h_n = sample_outside_vertex(inner_vx, z_min)
                h_s = float(gable_vertex_h(inner_vx))
                t = (vz - z_min) / max(2154 - z_min, 1)
                val = h_n * (1.0 - t) + h_s * t
            else:
                # Outer natural hill boundary (Z=2148, outer_vx, Z=2166)
                val = max(float(73 * 16), sample_outside_vertex(vx, vz))

            fixed[(vx, vz)] = val
            H[(vx, vz)] = val

        # Harmonic smoothing (140 passes) over all interior vertices of the L-shaped collar
        for _ in range(140):
            nxt = dict(H)
            for vx, vz in verts:
                if (vx, vz) in fixed:
                    continue
                nbs = [
                    H[(nx, nz)]
                    for nx, nz in ((vx - 1, vz), (vx + 1, vz), (vx, vz - 1), (vx, vz + 1))
                    if (nx, nz) in H
                ]
                if nbs:
                    nxt[(vx, vz)] = sum(nbs) / len(nbs)
            H = nxt

        # Assign ONE integer block layer per cell and relax so every 2x2 around any vertex differs by <= 1!
        layers: dict[tuple[int, int], int] = {}
        for bx, bz in cells:
            avg_h = 0.25 * (H[(bx, bz)] + H[(bx, bz + 1)] + H[(bx + 1, bz + 1)] + H[(bx + 1, bz)])
            layers[(bx, bz)] = max(73, int((avg_h - 1e-6) // 16))

        for _ in range(80):
            changed = False
            for vx, vz in verts:
                adj = [
                    (vx + dx, vz + dz)
                    for dx in (-1, 0)
                    for dz in (-1, 0)
                    if (vx + dx, vz + dz) in layers
                ]
                if len(adj) < 2:
                    continue
                lo_l = min(layers[c] for c in adj)
                hi_l = max(layers[c] for c in adj)
                if hi_l - lo_l > 1:
                    target_l = int(round(0.5 * (lo_l + hi_l)))
                    for c in adj:
                        if layers[c] > target_l:
                            layers[c] -= 1
                            changed = True
                        elif layers[c] < target_l:
                            layers[c] += 1
                            changed = True
            if not changed:
                break

        # Clamp each vertex into the exact common [16*max_l, 16*(min_l+1)] intersection of its incident cells!
        final_v: dict[tuple[int, int], int] = {}
        for vx, vz in verts:
            adj_l = [
                layers[(vx + dx, vz + dz)]
                for dx in (-1, 0)
                for dz in (-1, 0)
                if (vx + dx, vz + dz) in layers
            ]
            lo = 16 * max(adj_l)
            hi = 16 * (min(adj_l) + 1)
            final_v[(vx, vz)] = max(lo, min(hi, int(round(H[(vx, vz)])))) if lo <= hi else lo

        # Emit strictly ONE watertight grass_block collapsible per (bx, bz) column!
        max_delta = 0
        for bx, bz in sorted(cells):
            y_cell = layers[(bx, bz)]
            base = y_cell * 16
            nw = final_v[(bx, bz)]
            sw = final_v[(bx, bz + 1)]
            se = final_v[(bx + 1, bz + 1)]
            ne = final_v[(bx + 1, bz)]
            ds = tuple(max(0, min(16, h - base)) for h in (nw, sw, se, ne))
            max_delta = max(max_delta, max(ds) - min(ds))

            # Fill solid dirt below y_cell down to Y=72 (keep Y=72..79 underground rock untouched behind bunker!)
            fill_start = 80 if bz <= 2154 and (bx in gable_xs or bx == wing_x) else 72
            for fy in range(fill_start, y_cell):
                cur = get(self.view.block((bx, fy, bz)), "Name")
                if cur in AIR or cur in (
                    "minecraft:grass_block",
                    "minecraft:cobblestone",
                    "minecraft:stone",
                    "framedblocks:framed_collapsible_block",
                ):
                    self.put_solid((bx, fy, bz), "dirt")

            if max(ds) == 0:
                self.put_solid((bx, y_cell - 1, bz), "grass_block", snowy="false")
                clear_from = y_cell
            elif ds == (16, 16, 16, 16):
                self.put_solid((bx, y_cell, bz), "grass_block", snowy="false")
                clear_from = y_cell + 1
            else:
                self.put_frame(
                    (bx, y_cell, bz),
                    "grass_block",
                    "up",
                    ds,
                    props={"snowy": "false"},
                    rot_split=False,
                )
                clear_from = y_cell + 1

            for cy in range(clear_from, 93):
                cur = get(self.view.block((bx, cy, bz)), "Name")
                if cur in (
                    "minecraft:grass_block",
                    "minecraft:dirt",
                    "minecraft:stone",
                    "minecraft:cobblestone",
                    "minecraft:grass",
                    "minecraft:fern",
                    "minecraft:tall_grass",
                    "framedblocks:framed_collapsible_block",
                ):
                    self.put_air((bx, cy, bz))
        self.parts[f"hillside_collar_max_drop_side_{side}"] = max_delta

    # ------------------------------------------------------------------
    # 4. KPP Guardhouse (X=-5462..-5455, Z=2188..2196, Y=73..76)
    # ------------------------------------------------------------------
    def build_kpp_guardhouse(self):
        self.part = "4_kpp_guardhouse"

        # A. Thin Low-Pitched Hipped Roof at Y=76 (X=-5462..-5455, Z=2188..2196)
        # Outer eaves box vertices: vx in -5462..-5454 (width 8), vz in 2188..2197 (length 9)
        # Smooth continuous heightfield in sixteenths above Y=76.0:
        #   d_edge=0 (outer eaves lip): 3/16 (~19cm crisp sheet-metal roof eaves!)
        #   d_edge=1 (wall line):       8/16
        #   d_edge=2:                  12/16
        #   d_edge=3:                  15/16
        #   d_edge=4 (central ridge):  16/16
        def roof_h(vx: int, vz: int) -> int:
            d = min(vx - (-5462), (-5454) - vx, vz - 2188, 2197 - vz)
            return {0: 3, 1: 10, 2: 15}.get(d, 16)

        for x in range(-5462, -5454):
            for z in range(2188, 2197):
                nw = roof_h(x, z)
                sw = roof_h(x, z + 1)
                se = roof_h(x + 1, z + 1)
                ne = roof_h(x + 1, z)
                self.put_frame((x, 76, z), "cyan_terracotta", "up", (nw, sw, se, ne))

        # B. Vertical Chamfered Exterior Corners (Y=73..75)
        # Turns the blocky 90-degree KPP box into a sleek beveled guardhouse while keeping
        # full 16/16 contact with all adjacent walls and zero interior intrusion!
        corners = [
            ((-5461, 2189), "west", (11, 11, 16, 16)),  # NW corner beveled on N edge
            ((-5461, 2195), "west", (16, 16, 11, 11)),  # SW corner beveled on S edge
            ((-5456, 2189), "east", (16, 16, 11, 11)),  # NE corner: face='east'=(TS,BS,BN,TN) -> N beveled!
            ((-5456, 2195), "east", (11, 11, 16, 16)),  # SE corner: face='east'=(TS,BS,BN,TN) -> S beveled!
        ]
        for (cx, cz), face, depths in corners:
            for y in (73, 74, 75):
                mat = "black_concrete" if y == 73 else "gray_wool"
                self.put_frame((cx, y, cz), mat, face, depths)

        # C. Slim Steel Porch Canopy Support Posts under West Overhang (X=-5462, Z=2189 and Z=2195)
        # Verified empty cells; sits directly under roof Y=76.0 (0 gap!) and frames the KPP doorway/window.
        for pz in (2189, 2195):
            for y in (73, 74, 75):
                self.put_post((-5462, y, pz), "black_concrete", axis="y")

    # ------------------------------------------------------------------
    # 5. West PO-2 Fence Panels, Perimeter Pillar Caps & Gate Piers
    # ------------------------------------------------------------------
    def build_perimeter_and_gates(self):
        self.part = "5_perimeter_and_gates"

        # A. West Soviet PO-2 Concrete Fence (X=-5493, Z=2182..2195, Y=73..74)
        # Slender precast concrete slabs (9/16..10/16 thick) with flared footing (14/16 at ground)
        # instead of 1m-thick castle walls. Keeps iron_bars/cobweb at Y=75 solidly supported!
        for z in range(2182, 2196):
            mat73 = get(self.view.block((-5493, 73, z)), "Name")
            mat74 = get(self.view.block((-5493, 74, z)), "Name")
            if mat73 in ("minecraft:brown_terracotta", "minecraft:gray_wool"):
                # face='east' (TS, BS, BN, TN): wide 14/16 footing at bottom tapering to 10/16 at top
                self.put_frame((-5493, 73, z), mat73, "east", (10, 14, 14, 10))
            if mat74 in ("minecraft:brown_terracotta", "minecraft:gray_wool"):
                # Slim 9/16 top panel tapering seamlessly from 10/16 at bottom
                self.put_frame((-5493, 74, z), mat74, "east", (9, 10, 10, 9))

        # B. Sloped & Peaked Concrete Capstones on All Perimeter Pillars (replacing flat stone_brick_slab)
        west_single = [(-5494, 76, z) for z in (2185, 2191, 2193, 2198)]
        east_single = [(-5450, 76, z) for z in (2180, 2186, 2198)]
        for pos in west_single:
            if get(self.view.block(pos), "Name") == "minecraft:stone_brick_slab":
                # Rain-shed cap sloping outward to West: NW=3, SW=3, SE=7, NE=7
                self.put_frame(pos, "chiseled_quartz_block", "up", (3, 3, 7, 7))
        for pos in east_single:
            if get(self.view.block(pos), "Name") == "minecraft:stone_brick_slab":
                # Rain-shed cap sloping outward to East: NW=7, SW=7, SE=3, NE=3
                self.put_frame(pos, "chiseled_quartz_block", "up", (7, 7, 3, 3))

        # Double South Entrance Gate Pillars (Z=2204..2205 on West X=-5494 and East X=-5450):
        # Peaked pitched capstone meeting cleanly at an 8/16 ridge between Z=2204 and Z=2205!
        for px in (-5494, -5450):
            if get(self.view.block((px, 76, 2204)), "Name") == "minecraft:stone_brick_slab":
                self.put_frame((px, 76, 2204), "chiseled_quartz_block", "up", (3, 8, 8, 3))
            if get(self.view.block((px, 76, 2205)), "Name") == "minecraft:stone_brick_slab":
                self.put_frame((px, 76, 2205), "chiseled_quartz_block", "up", (8, 3, 3, 8))

        # C. Central Road Gate Bollard Pillars at (-5479, 73..75, 2196) and (-5469, 73..75, 2196)
        # Battered road-facing profile + sloped concrete beacon cap!
        # West bollard (-5479): east face battered 16->14 at Y=73, 14->12 at Y=74
        self.put_frame((-5479, 73, 2196), "magenta_wool", "east", (14, 16, 16, 14))
        self.put_frame((-5479, 74, 2196), "emerald_ore", "east", (12, 14, 14, 12))
        self.put_frame((-5479, 75, 2196), "chiseled_quartz_block", "up", (4, 4, 7, 7))
        # East bollard (-5469): west face battered 16->14 at Y=73, 14->12 at Y=74
        self.put_frame((-5469, 73, 2196), "magenta_wool", "west", (14, 16, 16, 14))
        self.put_frame((-5469, 74, 2196), "emerald_ore", "west", (12, 14, 14, 12))
        self.put_frame((-5469, 75, 2196), "chiseled_quartz_block", "up", (7, 7, 4, 4))

    # ------------------------------------------------------------------
    # 6. Bunker Entrance Vestibule Vault Haunches (Z=2145..2154, Y=78..79)
    # ------------------------------------------------------------------
    def build_entrance_vestibule_haunches(self):
        self.part = "6_vestibule_vault_haunches"
        # Add 45-degree chamfered concrete vault haunches in the upper corners of the
        # entrance tunnel (Y=78, well above player height Y=73..75) so walking through
        # the sculpted portal continues the non-cubic concrete vault indoors!
        for z in range(2150, 2155):
            mat = "chiseled_quartz_block" if z in (2154, 2151) else "stone"
            # West upper corner (-5477, 78, z): 45-deg haunch from ceiling Y=79 to west wall X=-5477
            # face='east' (TS, BS, BN, TN) = (16, 0, 0, 16)
            if get(self.view.block((-5477, 78, z)), "Name") in AIR:
                self.put_frame((-5477, 78, z), mat, "east", (16, 0, 0, 16))
            # East upper corner (-5471, 78, z): face='west' (TN, BN, BS, TS) = (16, 0, 0, 16)
            if get(self.view.block((-5471, 78, z)), "Name") in AIR:
                self.put_frame((-5471, 78, z), mat, "west", (16, 0, 0, 16))

        # Replace the 2 legacy framed_sloped_stairs at Z=2145, Y=79 with clean 45-deg concrete haunches
        if get(self.view.block((-5477, 79, 2145)), "Name") == "framedblocks:framed_sloped_stairs":
            self.put_frame((-5477, 79, 2145), "stone", "east", (16, 0, 0, 16))
        if get(self.view.block((-5471, 79, 2145)), "Name") == "framedblocks:framed_sloped_stairs":
            self.put_frame((-5471, 79, 2145), "stone", "west", (16, 0, 0, 16))

    def build(self, hillside_only: bool = False):
        if hillside_only:
            self.build_retaining_wings_and_hillside()
        else:
            self.build_bunker_arch()
            self.build_bunker_facade_details()
            self.build_retaining_wings_and_hillside()
            self.build_kpp_guardhouse()
            self.build_perimeter_and_gates()
            self.build_entrance_vestibule_haunches()

        # Keep only actual diffs from existing world
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply: bool = False, hillside_only: bool = False):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = GranitFramedPlan(view).build(hillside_only=hillside_only)
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="granit-framed-stage-", dir=BACKUPS) as tmp:
                paths, chunks = stage_plan(plan, Path(tmp), compact_palette=True)
                # Update 4-byte MCA header timestamps for edited chunks so BlueMap detects updates.
                now_ts = int(time.time())
                for path in sorted(paths):
                    staged_file = Path(tmp) / Path(path).name
                    raw = bytearray(staged_file.read_bytes())
                    for cx, cz in chunks:
                        idx = (cx & 31) + (cz & 31) * 32
                        if struct.unpack_from(">I", raw, idx * 4)[0] != 0:
                            struct.pack_into(">I", raw, 4096 + idx * 4, now_ts)
                    staged_file.write_bytes(raw)
                staged = {p: digest(Path(tmp) / Path(p).name) for p in paths}
                summary = {
                    "world": str(WORLD),
                    "location": "Комплекс «Гранит» (X -5498..-5447, Y 73..89, Z 2145..2205)",
                    "block_cells": len(plan.edits),
                    "framed_entities": len(plan.bes),
                    "chunks": len(chunks),
                    "parts": dict(plan.parts),
                    "applied": False,
                    "game_tested": False,
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                    return summary

                stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                backup = BACKUPS / f"projecty-granit-framed-{stamp}"
                backup.mkdir(parents=True, exist_ok=False)
                originals = {}
                for path in sorted(paths):
                    source = Path(path)
                    originals[path] = digest(source)
                    assert originals[path] == hashlib.sha256(view.regions[source]).hexdigest()
                    target = backup / "region" / source.name
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == originals[path]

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
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal).encode("utf-8"))
                )
                summary.update(backup=str(backup), original_sha256=originals)
                report = backup / "report.json"
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")

                try:
                    for path in sorted(paths):
                        assert digest(Path(path)) == originals[path], "World changed during staging"
                    for path in sorted(paths):
                        os.replace(Path(tmp) / Path(path).name, path)
                    assert all(digest(Path(p)) == sha for p, sha in staged.items())
                    # Re-read applied world to verify every edited cell and BlockEntity!
                    verify_view = WorldView(WORLD)
                    for pos, expected_block in plan.edits.items():
                        actual_block = verify_view.block(pos)
                        assert actual_block == expected_block, f"Block mismatch at {pos}: {actual_block} != {expected_block}"
                        expected_be = plan.bes.get(pos)
                        actual_be = verify_view.entities.get(pos)
                        assert actual_be == expected_be, f"BE mismatch at {pos}: {actual_be} != {expected_be}"
                    summary.update(applied=True, final_sha256=staged, readback_verified=True)
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / "region" / Path(path).name, path)
                        assert digest(Path(path)) == originals[path]
                    raise

                print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Apply changes to saves/projecty-world")
    parser.add_argument("--hillside-polish", action="store_true", help="Apply only retaining wing-wall trenches & single-layer hillside smoothing")
    args = parser.parse_args()
    run(args.apply, hillside_only=args.hillside_polish)
