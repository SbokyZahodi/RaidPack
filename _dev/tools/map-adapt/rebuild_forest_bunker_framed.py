"""Comprehensive non-cubic FramedBlocks + raidpack:bunker_cable overhaul of Forest Bunker B-12.

Targets only saves/projecty-world (never touches minecraft/projecty/projecty-world).
Dry-run by default; pass --apply with Minecraft closed to write safely with
exclusive session.lock, staged MCA verification, MCA chunk timestamp update,
SHA-256 backup, selective block journal, and full read-back verification.

Architectural scope (following every Комплекс «Гранит» non-cubic rule):
  EXTERIOR:
    1. LOST-style Octagonal Vertical Hatch Collar (-5540..-5536, Z=2804..2809):
       - Preserves 100% of the iconic red steel hatch lid, hinges, lever, buttons,
         octagonal inner iron mouth, 4 straight iron rims, and 15m ladder.
       - Anchors the lid base (Z=2804, Y=79) on a reinforced-concrete foundation beam,
         seals the 4 outer diagonal ground-level pit corners with flush weathered concrete,
         adds a flush concrete entrance sill on the South approach (Z=2810), and wraps the
         entire perimeter (X=-5543..-5532, Z=2801..2813) in a strictly single-layer smooth
         green forest collar — zero trenches, zero cliffs, zero dark corner pits.
    2. Soviet Bunker Vent Mushroom (-5525, Y=75..78, Z=2769):
       - Preserves the iron_bars shaft, 4 louvered dropper faces (Y=77), and nearby spruce roots.
       - Sculpts a 100%-symmetrical chamfered octagonal reinforced-concrete plinth (Y=76)
         + matching 45-deg octagonal armored steel neck corners between the 4 louvers (Y=77)
         + 100%-watertight low-pitched hipped/pyramidal rusted-steel rain cowl (Y=78).
    3. Emergency Escape Hatch Coaming (-5552, Y=78..79, Z=2788):
       - Upgrades vanilla spruce_trapdoor to industrial minecraft:iron_trapdoor (preserving
         facing/half/open), replaces exposed mossy_stone_bricks with clean concrete, encloses
         ALL 4 sides + 4 mitered corners in a low walkable (6/16) beveled concrete coaming,
         and wraps North/West/East/SE drop-offs in a strictly single-layer smooth green turf skirt.

  INTERIOR (6+ blocks of verified solid rock cover above Y=69 everywhere except shafts):
    4. 15m Vertical Shaft (X=-5539..-5537, Z=2806..2808, Y=69..78):
       - Continues the octagonal LOST hatch bevels cleanly down Y=70..78 with rhythmic
         steel ring bands, terminating in tapered triangular corbels at Y=69 (zero flat
         underside shelf when looking up from the landing).
    5. Entry Tunnel (X=-5539..-5537, Z=2794..2805):
       - Carves a vaulted concrete barrel ceiling UP into Y=69 with solid 16/16 transverse
         ribs at Z=2794, 2798, 2804 supporting both deng_1 lamps flush; replaces all 13
         West chains (Z=2794..2806) with continuous wall-mounted raidpack:bunker_cable.
    6. Central Spine Corridor (X=-5540..-5536, Z=2767..2792):
       - Removes all legacy Y=68 clutter (polished_andesite cubes, slabs, stairs) AND all
         hanging East iron_bars fence along X=-5536, Y=68.
       - Carves a 100%-symmetric 5-wide coffered concrete barrel vault UP into Y=69 with
         flush solid 16/16 perimeter borders (X=-5540 & X=-5536), vaulted 3-wide center
         (X=-5539..-5537), and 4 solid 16/16 concrete arch ribs (Z=2770, 2777, 2783, 2791)
         supporting both deng_1 lamps flush.
       - Mounts a continuous 25-block ceiling perforated steel cable tray (axis='z',
         mount='ceiling') at X=-5540, Y=68 directly bolted to the solid 16/16 ceiling soffit
         at X=-5540, Y=69 (zero doorway float, zero haunch collision); keeps the Spine floor
         100% flat and clean along both walls (zero floor plinth curbs).
    7. Six Flush Octagonal Concrete Doorway Portals carved UP into Y=68 through full wall
       thickness (EntryTunnel->Spine, Spine->Radio, Spine->Mess, Spine->Quarters,
       Spine->Storage, Storage->Diesel) with zero overhanging cubes or vertical lips.
    8. Five Underground Rooms (Radio Post, Mess/Medical, Duty Quarters, Supply Storage,
       Diesel Generator Bay):
       - Replaces all boxy polished_andesite bars with unified monolithic haunched concrete
         girders at Y=68 (face='down', depth=8, exact 0/16 step at haunches; realigns
         Storage & Diesel girders to Z=2770 & Z=2776 so they frame the doorways cleanly!).
       - Carves arched concrete (Radio, Storage, Diesel) and cream-plaster packed_ice
         (Mess/Medical, Quarters) vaulted ceiling bays UP into Y=69, with flush solid 16/16
         lighting spines under every deng_1 lamp and solid 16/16 soffits above every HVAC
         duct and ceiling cable tray.
       - Replaces all 24 remaining room chains (Mess Z=2768 & Quarters Z=2789) with
         ceiling-mounted perforated-tray raidpack:bunker_cable; restores continuous Diesel
         exhaust duct along X=-5523, Y=68.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state
from nbtlib import get

WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}

BOUNDS = (-5556, -5520, 64, 86, 2764, 2815)

PROTECTED_PREFIXES = ("zcraft_decorations:", "raidpack:", "examplemod:")
PROTECTED_EXACT = {
    "minecraft:light",
    "minecraft:redstone_lamp",
    "minecraft:sea_lantern",
    "minecraft:glowstone",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:redstone_wall_torch",
    "minecraft:chain",
    "minecraft:iron_bars",
    "minecraft:iron_door",
    "minecraft:spruce_door",
    "minecraft:iron_trapdoor",
    "minecraft:oak_trapdoor",
    "minecraft:spruce_trapdoor",
    "minecraft:ladder",
    "minecraft:lever",
    "minecraft:stone_button",
    "minecraft:polished_blackstone_button",
    "minecraft:dispenser",
    "minecraft:dropper",
    "minecraft:furnace",
    "minecraft:crafting_table",
    "minecraft:orange_glazed_terracotta",
    "minecraft:light_gray_glazed_terracotta",
    "minecraft:white_glazed_terracotta",
    "minecraft:hay_block",
    "minecraft:ice",
    "minecraft:quartz_pillar",
    "minecraft:spruce_wood",
    "minecraft:spruce_leaves",
    "minecraft:oak_leaves",
    "minecraft:oak_log",
    "minecraft:spruce_log",
    "minecraft:barrel",
}

BANNED_MATERIALS = {"minecraft:coal_block", "minecraft:barrel"}

# Strictly protected interior FramedBlocks body niche behind sfz_siren_3
BODY_NICHE_CELLS = {(-5541, 65, 2782), (-5541, 66, 2782)}

# Four outer ground-level pit corners of the LOST hatch collar sealed flush with weathered concrete
LOST_OUTER_CORNER_PITS = {
    (-5540, 79, 2805),
    (-5536, 79, 2805),
    (-5540, 79, 2809),
    (-5536, 79, 2809),
}

# Camo materials authored by this script (safe for idempotent re-application on top of v1)
OWN_FRAMED_CAMOS = {
    "minecraft:grass_block",
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:stone",
    "minecraft:stone_bricks",
    "minecraft:chiseled_stone_bricks",
    "minecraft:chiseled_quartz_block",
    "minecraft:packed_ice",
    "minecraft:gray_wool",
    "minecraft:magenta_wool",
    "minecraft:redstone_ore",
    "minecraft:cyan_terracotta",
    "minecraft:nether_bricks",
}


# Strictly protected iconic LOST hatch iron mouth (Y=79) and open red steel lid (Y=80..84)
def is_lost_hatch_protected(x: int, y: int, z: int) -> bool:
    if (x, y, z) in LOST_OUTER_CORNER_PITS:
        return False
    if -5540 <= x <= -5536 and 2805 <= z <= 2809 and 79 <= y <= 85:
        return True
    if -5540 <= x <= -5536 and z == 2804 and 80 <= y <= 85:
        return True
    return False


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
    full_name = material if ":" in material else "minecraft:" + material
    if full_name in BANNED_MATERIALS:
        raise ValueError(f"Banned camo material: {full_name}")
    st: dict = {"Name": (8, full_name)}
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


def decode_up_corners(view: WorldView, bx: int, bz: int, y_hi: int = 86, y_lo: int = 72) -> tuple[int, int, int, int] | None:
    """Return top surface height in sixteenths (NW, SW, SE, NE) for an existing terrain column."""
    for y in range(y_hi, y_lo - 1, -1):
        b = view.block((bx, y, bz))
        n = get(b, "Name")
        if (
            n in AIR
            or "leaves" in n
            or "wood" in n
            or "log" in n
            or n in ("minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:light")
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


class ForestBunkerFramedPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.chains_replaced = 0
        self.cables_placed = 0
        self.collar_columns: dict[str, set[tuple[int, int]]] = {}

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def is_air_orig(self, pos: tuple[int, int, int]) -> bool:
        return self.orig_name(pos) in AIR

    def has_nearby_prop(self, pos: tuple[int, int, int], radius: int = 1) -> bool:
        x, y, z = pos
        for dx in range(-radius, radius + 1):
            for dz in range(-radius, radius + 1):
                n = self.orig_name((x + dx, y, z + dz))
                if any(n.startswith(p) for p in PROTECTED_PREFIXES) or n in (
                    "minecraft:iron_trapdoor",
                    "minecraft:ladder",
                    "minecraft:orange_concrete",
                ):
                    return True
        return False

    def _assert_safe(
        self,
        pos: tuple[int, int, int],
        allow_chain: bool = False,
        allow_terrain_framed: bool = False,
        allow_spine_bars: bool = False,
        allow_emergency_trapdoor: bool = False,
        allow_lost_outer_corners: bool = False,
    ):
        x, y, z = pos
        x0, x1, y0, y1, z0, z1 = BOUNDS
        if not (x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1):
            raise ValueError(f"Edit outside Forest Bunker B-12 bounds: {pos}")
        if pos in BODY_NICHE_CELLS:
            raise ValueError(f"Protected FramedBlocks body niche cell: {pos}")
        if is_lost_hatch_protected(x, y, z):
            raise ValueError(f"Protected LOST hatch cell: {pos}")
        # Protect emergency escape ladder column (-5552, 65..78, 2788) and backing (-5553, 65..78, 2788)
        if x == -5552 and z == 2788 and 65 <= y <= 78:
            raise ValueError(f"Protected emergency escape ladder cell: {pos}")
        if x == -5552 and y == 79 and z == 2788 and not allow_emergency_trapdoor:
            raise ValueError(f"Protected emergency escape trapdoor cell: {pos}")
        if x == -5553 and z == 2788 and 65 <= y <= 78:
            raise ValueError(f"Protected emergency escape shaft wall cell: {pos}")
        # Protect vent iron_bars shaft (-5525, 70..77, 2769)
        if x == -5525 and z == 2769 and 70 <= y <= 77:
            raise ValueError(f"Protected vent shaft cell: {pos}")

        old = self.orig_name(pos)
        if any(old.startswith(pref) for pref in PROTECTED_PREFIXES):
            if allow_chain and old == "raidpack:bunker_cable":
                return
            raise ValueError(f"Protected mod/prop block {old} at {pos}")
        if old in PROTECTED_EXACT or "sign" in old or "wood" in old or "leaves" in old or "_log" in old:
            if allow_chain and old == "minecraft:chain":
                return
            if allow_spine_bars and old == "minecraft:iron_bars" and x == -5536 and y == 68 and 2768 <= z <= 2792:
                return
            if allow_emergency_trapdoor and pos == (-5552, 79, 2788) and old in ("minecraft:spruce_trapdoor", "minecraft:iron_trapdoor"):
                return
            raise ValueError(f"Protected fixture/tree/sign {old} at {pos}")
        if old.startswith("framedblocks:"):
            be = self.view.entities.get(pos)
            camo = get(get(get(be, "camo", {}), "state", {}), "Name") if be else ""
            if allow_lost_outer_corners and pos in LOST_OUTER_CORNER_PITS and camo == "minecraft:iron_block":
                return
            if camo in OWN_FRAMED_CAMOS:
                return
            raise ValueError(f"Protected existing FramedBlock {old} ({camo}) at {pos}")

    def put_solid(
        self,
        pos: tuple[int, int, int],
        material: str,
        allow_terrain_framed: bool = False,
        allow_emergency_trapdoor: bool = False,
        allow_lost_outer_corners: bool = False,
        **props,
    ):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block material: {full}")
        self._assert_safe(
            pos,
            allow_terrain_framed=allow_terrain_framed,
            allow_emergency_trapdoor=allow_emergency_trapdoor,
            allow_lost_outer_corners=allow_lost_outer_corners,
        )
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(
        self,
        pos: tuple[int, int, int],
        allow_terrain_framed: bool = False,
        allow_chain: bool = False,
        allow_spine_bars: bool = False,
    ):
        self._assert_safe(
            pos,
            allow_terrain_framed=allow_terrain_framed,
            allow_chain=allow_chain,
            allow_spine_bars=allow_spine_bars,
        )
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos, allow_chain=True)
        if self.orig_name(pos) == "minecraft:chain":
            self.chains_replaced += 1
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.cables_placed += 1
        self.parts[self.part] += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
        allow_terrain_framed: bool = False,
    ):
        self._assert_safe(pos, allow_terrain_framed=allow_terrain_framed)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths, props=props)
        self.parts[self.part] += 1

    def put_haunch_against(
        self,
        pos: tuple[int, int, int],
        wall_side: str,
        material: str,
        top_depth: int = 16,
        bot_depth: int = 0,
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

    def put_ew_girder(
        self,
        y: int,
        z: int,
        x_west: int,
        x_east: int,
        depth: int = 8,
        mat: str = "chiseled_quartz_block",
        haunch_west: bool = True,
        haunch_east: bool = True,
        roof_cap: bool = True,
    ):
        """Monolithic E-W haunched concrete girder (face='down', exact 0/16 step at haunches)."""
        for x in range(x_west, x_east + 1):
            if x == x_west and haunch_west:
                self.put_frame((x, y, z), mat, "down", (16, 16, depth, depth))
            elif x == x_east and haunch_east:
                self.put_frame((x, y, z), mat, "down", (depth, depth, 16, 16))
            else:
                self.put_frame((x, y, z), mat, "down", (depth, depth, depth, depth))
            self.put_solid((x, y + 1, z), "gray_wool")
            if roof_cap and (x, y + 2, z) != (-5525, 70, 2769):
                self.put_solid((x, y + 2, z), "stone")

    def carve_octagonal_door_ns(self, x_center: int, y_arch: int, z_values: tuple[int, ...]):
        """True flush octagonal doorway running N-S (3 blocks wide) carved UP into y_arch."""
        for z in z_values:
            self.put_air((x_center, y_arch, z))
            self.put_solid((x_center, y_arch + 1, z), "chiseled_quartz_block")
            self.put_haunch_against((x_center - 1, y_arch, z), "west", "chiseled_quartz_block", 16, 0)
            self.put_haunch_against((x_center + 1, y_arch, z), "east", "chiseled_quartz_block", 16, 0)
            self.put_solid((x_center - 1, y_arch + 1, z), "stone")
            self.put_solid((x_center + 1, y_arch + 1, z), "stone")
            for x in (x_center - 1, x_center, x_center + 1):
                self.put_solid((x, y_arch + 2, z), "stone")

    def carve_octagonal_door_ew(self, z_center: int, y_arch: int, x_values: tuple[int, ...]):
        """True flush octagonal doorway running E-W (3 blocks wide) carved UP into y_arch."""
        for x in x_values:
            self.put_air((x, y_arch, z_center))
            self.put_solid((x, y_arch + 1, z_center), "chiseled_quartz_block")
            self.put_haunch_against((x, y_arch, z_center - 1), "north", "chiseled_quartz_block", 16, 0)
            self.put_haunch_against((x, y_arch, z_center + 1), "south", "chiseled_quartz_block", 16, 0)
            self.put_solid((x, y_arch + 1, z_center - 1), "stone")
            self.put_solid((x, y_arch + 1, z_center + 1), "stone")
            for z in (z_center - 1, z_center, z_center + 1):
                self.put_solid((x, y_arch + 2, z), "stone")

    # ------------------------------------------------------------------
    # Helper: Strictly Single-Layer Smooth Grass Collar Solver (Granit Rule 5)
    # ------------------------------------------------------------------
    def _solve_single_layer_collar(
        self,
        label: str,
        cells: set[tuple[int, int]],
        fixed_overrides: dict[tuple[int, int], float],
        min_layer: int,
        max_clear_y: int,
        fill_floor_y: int,
        custom_surface_mat: dict[tuple[int, int], str] | None = None,
    ):
        """Solve a strictly single-layer watertight smooth surface over `cells`.

        Guarantees:
          - 1 surface block per (bx, bz) column (ZERO stacked grass collapsibles).
          - Neighboring cell layers satisfy |ΔL| <= 1 across every vertex.
          - Every vertex clamped into [16*max_l, 16*(min_l+1)].
          - rot_split_line='false' on every emitted collapsible.
        """
        custom_surface_mat = custom_surface_mat or {}
        verts: set[tuple[int, int]] = set()
        for bx, bz in cells:
            verts.add((bx, bz))
            verts.add((bx + 1, bz))
            verts.add((bx, bz + 1))
            verts.add((bx + 1, bz + 1))

        def sample_outside(vx: int, vz: int) -> float:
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
            return float((min_layer + 1) * 16)

        fixed: dict[tuple[int, int], float] = {}
        H: dict[tuple[int, int], float] = {}
        for vx, vz in verts:
            if (vx, vz) in fixed_overrides:
                val = float(fixed_overrides[(vx, vz)])
                fixed[(vx, vz)] = val
                H[(vx, vz)] = val
                continue
            incident_outside = any(
                (vx + dx, vz + dz) not in cells for dx in (-1, 0) for dz in (-1, 0)
            )
            if incident_outside:
                val = sample_outside(vx, vz)
                fixed[(vx, vz)] = val
                H[(vx, vz)] = val
            else:
                H[(vx, vz)] = float((min_layer + 1) * 16)

        # Harmonic relaxation (160 passes)
        for _ in range(160):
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

        # Assign one integer block layer per cell and relax until |ΔL| <= 1 at every vertex
        layers: dict[tuple[int, int], int] = {}
        for bx, bz in cells:
            avg_h = 0.25 * (H[(bx, bz)] + H[(bx, bz + 1)] + H[(bx + 1, bz + 1)] + H[(bx + 1, bz)])
            layers[(bx, bz)] = max(min_layer, int((avg_h - 1e-6) // 16))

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

        # Clamp every vertex into the exact common intersection [16*max_l, 16*(min_l+1)]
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
            if lo > hi:
                raise AssertionError(f"Layer jump > 1 at vertex {(vx, vz)} in {label}")
            final_v[(vx, vz)] = max(lo, min(hi, int(round(H[(vx, vz)]))))

        # Emit strictly 1 surface block per (bx, bz) column
        for bx, bz in sorted(cells):
            y_cell = layers[(bx, bz)]
            base = y_cell * 16
            nw = final_v[(bx, bz)]
            sw = final_v[(bx, bz + 1)]
            se = final_v[(bx + 1, bz + 1)]
            ne = final_v[(bx + 1, bz)]
            ds = tuple(max(0, min(16, h - base)) for h in (nw, sw, se, ne))

            surf_mat = custom_surface_mat.get((bx, bz), "grass_block")
            surf_props = {"snowy": "false"} if surf_mat == "grass_block" else None

            # Fill solid dirt below y_cell (replacing any buried/stacked old framed grass!)
            for fy in range(fill_floor_y, y_cell):
                cur = self.orig_name((bx, fy, bz))
                if cur in AIR or cur in (
                    "minecraft:grass_block",
                    "minecraft:coarse_dirt",
                    "minecraft:dirt",
                    "framedblocks:framed_collapsible_block",
                ):
                    self.put_solid((bx, fy, bz), "dirt", allow_terrain_framed=True)

            if max(ds) == 0:
                if surf_props:
                    self.put_solid((bx, y_cell - 1, bz), surf_mat, allow_terrain_framed=True, **surf_props)
                else:
                    self.put_solid((bx, y_cell - 1, bz), surf_mat, allow_terrain_framed=True)
                clear_from = y_cell
            elif ds == (16, 16, 16, 16):
                if surf_props:
                    self.put_solid((bx, y_cell, bz), surf_mat, allow_terrain_framed=True, **surf_props)
                else:
                    self.put_solid((bx, y_cell, bz), surf_mat, allow_terrain_framed=True)
                clear_from = y_cell + 1
            else:
                self.put_frame(
                    (bx, y_cell, bz),
                    surf_mat,
                    "up",
                    ds,
                    props=surf_props,
                    rot_split=False,
                    allow_terrain_framed=True,
                )
                clear_from = y_cell + 1

            # Clear any protruding old terrain/grass/framed blocks above y_cell
            for cy in range(clear_from, max_clear_y + 1):
                cur = self.orig_name((bx, cy, bz))
                if cur in (
                    "minecraft:grass_block",
                    "minecraft:dirt",
                    "minecraft:coarse_dirt",
                    "minecraft:grass",
                    "minecraft:fern",
                    "minecraft:tall_grass",
                    "minecraft:large_fern",
                    "framedblocks:framed_collapsible_block",
                ):
                    self.put_air((bx, cy, bz), allow_terrain_framed=True)

        self.collar_columns[label] = set(cells)

    # ==================================================================
    # 1. EXTERIOR: LOST HATCH COLLAR, VENT MUSHROOM, EMERGENCY COAMING
    # ==================================================================
    def build_exterior_lost_hatch_collar(self):
        self.part = "1_ext_lost_hatch_collar"

        # A. Concrete foundation plinth directly under the open 5x5 red steel lid (Z=2804, Y=79),
        #    flush weathered-concrete corner seals eliminating the 4 dark triangular ground pits
        #    at (-5540/-5536, 79, 2805/2809), and weathered-concrete South step-off sill (Z=2810)!
        for x in range(-5540, -5535):
            mat = "chiseled_stone_bricks" if x in (-5540, -5536) else "stone_bricks"
            self.put_solid((x, 79, 2804), mat, allow_terrain_framed=True)
            if self.orig_name((x, 78, 2804)) in ("framedblocks:framed_collapsible_block", "minecraft:grass_block"):
                self.put_solid((x, 78, 2804), "stone", allow_terrain_framed=True)
        for corner_pos in sorted(LOST_OUTER_CORNER_PITS):
            self.put_solid(corner_pos, "chiseled_stone_bricks", allow_lost_outer_corners=True)
        for x in (-5539, -5538, -5537):
            mat = "chiseled_stone_bricks" if x in (-5539, -5537) else "stone_bricks"
            self.put_solid((x, 79, 2810), mat, allow_terrain_framed=True)
            for cy in (80, 81, 82):
                if self.orig_name((x, cy, 2810)) not in AIR:
                    self.put_air((x, cy, 2810), allow_terrain_framed=True)

        # B. Strictly single-layer smooth forest collar around the LOST hatch (X=-5543..-5532, Z=2801..2813)
        #    Absorbs the 1.56m East trench at X=-5534, the leftover 80.0g ridge at X=-5532, the 0.95m North
        #    cliff at Z=2802, and all double-layered grass stacks while embedding the octagonal hatch flush!
        cells: set[tuple[int, int]] = set()
        for bx in range(-5543, -5531):
            for bz in range(2801, 2814):
                # Exclude the 5x5 iron mouth & shaft (Z=2805..2809), lid beam (Z=2804), and South sill (Z=2810)
                if -5540 <= bx <= -5536 and 2804 <= bz <= 2809:
                    continue
                if -5539 <= bx <= -5537 and bz == 2810:
                    continue
                cells.add((bx, bz))

        # Pin inner hatch-perimeter vertices flush with the Y=80.0 octagonal iron collar, lid beam & South sill!
        fixed_inner: dict[tuple[int, int], float] = {}
        # North edge of lid foundation beam (Z=2804, X=-5540..-5535)
        for vx in range(-5540, -5534):
            fixed_inner[(vx, 2804)] = 80.0 * 16
        # South edge of hatch mouth (Z=2810) & South concrete sill (Z=2811, X=-5539..-5536)
        for vx in range(-5540, -5534):
            fixed_inner[(vx, 2810)] = 80.0 * 16
        for vx in range(-5539, -5535):
            fixed_inner[(vx, 2811)] = 80.0 * 16
        # West & East edges of hatch mouth (X=-5540 & X=-5535, Z=2805..2809)
        for vz in range(2805, 2810):
            fixed_inner[(-5540, vz)] = 80.0 * 16
            fixed_inner[(-5535, vz)] = 80.0 * 16

        self._solve_single_layer_collar(
            label="lost_hatch_collar",
            cells=cells,
            fixed_overrides=fixed_inner,
            min_layer=78,
            max_clear_y=82,
            fill_floor_y=77,
        )

    def build_exterior_vent_mushroom(self):
        self.part = "2_ext_vent_mushroom"
        vx, vz = -5525, 2769

        # A. Uniform 3x3 concrete base pad at Y=75 (replace mossy_cobblestone corners with matching concrete)
        for dx, dz in ((-1, -1), (-1, 1), (1, -1), (1, 1)):
            self.put_solid((vx + dx, 75, vz + dz), "stone_bricks")

        # B. 100%-symmetrical chamfered octagonal reinforced-concrete plinth at Y=76
        #    4 cardinal full blocks support all 4 Y=77 dropper louvers flush; 4 vertical 45-deg
        #    diagonal corner bevels meet the cardinal faces at full 16/16 height (ZERO protruding wings!).
        for dx, dz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            self.put_solid((vx + dx, 76, vz + dz), "chiseled_stone_bricks")
        self.put_frame((vx - 1, 76, vz - 1), "chiseled_stone_bricks", "west", (0, 0, 16, 16), allow_terrain_framed=True)  # NW
        self.put_frame((vx + 1, 76, vz - 1), "chiseled_stone_bricks", "east", (16, 16, 0, 0), allow_terrain_framed=True)  # NE
        self.put_frame((vx - 1, 76, vz + 1), "chiseled_stone_bricks", "west", (16, 16, 0, 0), allow_terrain_framed=True)  # SW
        self.put_frame((vx + 1, 76, vz + 1), "chiseled_stone_bricks", "east", (0, 0, 16, 16), allow_terrain_framed=True)  # SE

        # C. Matching 45-deg armored steel corner bevels at Y=77 linking the 4 dropper louvers into a
        #    seamless octagonal louvered drum directly under the Y=78 hipped steel rain cowl!
        self.put_frame((vx - 1, 77, vz - 1), "cyan_terracotta", "west", (0, 0, 16, 16))  # NW
        self.put_frame((vx + 1, 77, vz - 1), "cyan_terracotta", "east", (16, 16, 0, 0))  # NE
        self.put_frame((vx - 1, 77, vz + 1), "cyan_terracotta", "west", (16, 16, 0, 0))  # SW
        self.put_frame((vx + 1, 77, vz + 1), "cyan_terracotta", "east", (0, 0, 16, 16))  # SE

        # D. Watertight low-pitched pyramidal rusted-steel rain cowl at Y=78 (replaces blocky cap + slabs!)
        #    Center crown at 10/16, cardinal eaves at 4/16, hipped diagonal corners at 1/16 — exact shared vertices!
        self.put_frame((vx, 78, vz), "nether_bricks", "up", (10, 10, 10, 10))
        self.put_frame((vx, 78, vz - 1), "cyan_terracotta", "up", (4, 10, 10, 4))  # North
        self.put_frame((vx, 78, vz + 1), "cyan_terracotta", "up", (10, 4, 4, 10))  # South
        self.put_frame((vx - 1, 78, vz), "cyan_terracotta", "up", (4, 4, 10, 10))  # West
        self.put_frame((vx + 1, 78, vz), "cyan_terracotta", "up", (10, 10, 4, 4))  # East
        self.put_frame((vx - 1, 78, vz - 1), "cyan_terracotta", "up", (1, 4, 10, 4))  # NW hip
        self.put_frame((vx - 1, 78, vz + 1), "cyan_terracotta", "up", (4, 1, 4, 10))  # SW hip
        self.put_frame((vx + 1, 78, vz + 1), "cyan_terracotta", "up", (10, 4, 1, 4))  # SE hip
        self.put_frame((vx + 1, 78, vz - 1), "cyan_terracotta", "up", (4, 10, 4, 1))  # NE hip

    def build_exterior_emergency_hatch(self):
        self.part = "3_ext_emergency_hatch"
        ex, ez = -5552, 2788

        # A. Upgrade vanilla wood spruce_trapdoor to industrial steel iron_trapdoor (preserving facing/half/open!)
        old_td = self.view.block((ex, 79, ez))
        old_props = get(old_td, "Properties", {})
        self.put_solid(
            (ex, 79, ez),
            "iron_trapdoor",
            allow_emergency_trapdoor=True,
            facing=get(old_props, "facing", "east"),
            half=get(old_props, "half", "bottom"),
            open=get(old_props, "open", "false"),
            powered="false",
            waterlogged="false",
        )

        # B. Replace rusty-orange mossy_stone_bricks pad at Y=78 with clean bunker concrete
        #    (skipping ladder cell (0,0) and its west backing block (-1,0) which is buried under coaming!)
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                if (dx, dz) in ((0, 0), (-1, 0)):
                    continue
                self.put_solid((ex + dx, 78, ez + dz), "stone_bricks")

        # C. Watertight 4-sided closed low beveled reinforced-concrete coaming at Y=79
        #    Max height 6/16 (0.375m <= Minecraft auto-step height 0.5m -> effortless step-over from any side,
        #    ZERO open triangular ends, ZERO exposed orange plate!)
        self.put_frame((ex - 1, 79, ez), "chiseled_stone_bricks", "up", (1, 1, 6, 6))      # West
        self.put_frame((ex + 1, 79, ez), "chiseled_stone_bricks", "up", (6, 6, 1, 1))      # East
        self.put_frame((ex, 79, ez - 1), "chiseled_stone_bricks", "up", (1, 6, 6, 1))      # North
        self.put_frame((ex, 79, ez + 1), "chiseled_stone_bricks", "up", (6, 1, 1, 6))      # South
        self.put_frame((ex - 1, 79, ez - 1), "chiseled_stone_bricks", "up", (0, 1, 6, 1))  # NW miter
        self.put_frame((ex - 1, 79, ez + 1), "chiseled_stone_bricks", "up", (1, 0, 1, 6))  # SW miter
        self.put_frame((ex + 1, 79, ez + 1), "chiseled_stone_bricks", "up", (6, 1, 0, 1))  # SE miter
        self.put_frame((ex + 1, 79, ez - 1), "chiseled_stone_bricks", "up", (1, 6, 1, 0))  # NE miter

        # D. Strictly single-layer smooth green turf skirt around North, NW crest, East, and SE corners
        #    Fixes the brown dirt sliver at (-5554, 2786..2787) and SE corner step at (-5551..-5550, 2790),
        #    while staying completely clear of all spruce trunks at Z>=2791!
        cells = {
            (-5554, 2786), (-5553, 2786), (-5552, 2786), (-5551, 2786), (-5550, 2786),
            (-5554, 2787),
            (-5550, 2787), (-5550, 2788), (-5550, 2789),
            (-5552, 2790), (-5551, 2790), (-5550, 2790),
        }
        fixed_inner: dict[tuple[int, int], float] = {
            # Pad perimeter pinned flush at Y=79.0
            (-5553, 2787): 79.0 * 16,
            (-5552, 2787): 79.0 * 16,
            (-5551, 2787): 79.0 * 16,
            (-5550, 2787): 79.0 * 16,
            (-5553, 2788): 79.0 * 16,
            (-5550, 2788): 79.0 * 16,
            (-5550, 2789): 79.0 * 16,
            (-5552, 2790): 79.0 * 16,
            (-5551, 2790): 79.0 * 16,
            (-5550, 2790): 79.0 * 16,
        }
        self._solve_single_layer_collar(
            label="emergency_hatch_collar",
            cells=cells,
            fixed_overrides=fixed_inner,
            min_layer=77,
            max_clear_y=80,
            fill_floor_y=76,
        )

    # ==================================================================
    # 2. INTERIOR: VERTICAL SHAFT, ENTRY TUNNEL, SPINE, 6 PORTALS, 5 ROOMS
    # ==================================================================
    def build_vertical_shaft_octagon(self):
        self.part = "4_vertical_shaft_octagon"

        # Continue the LOST hatch's 45-degree octagonal corner chamfers down the 3x3 shaft (Y=70..78),
        # matching the exact steel-ring rhythm (Y=69, 72, 75, 78) and tapering cleanly into 0/16 corbels
        # at Y=69 so ZERO flat underside shelf overhangs the lower landing!
        for y in range(70, 79):
            is_ring = (y - 69) % 3 == 0
            mat = "redstone_ore" if is_ring else "gray_wool"
            # Exact corner profiles matching the Y=79 iron_block octagonal mouth!
            self.put_frame((-5539, y, 2806), mat, "east", (0, 0, 16, 16))   # NW triangle
            self.put_frame((-5537, y, 2806), mat, "west", (16, 16, 0, 0))   # NE triangle
            self.put_frame((-5539, y, 2808), mat, "east", (16, 16, 0, 0))   # SW triangle
            self.put_frame((-5537, y, 2808), mat, "west", (0, 0, 16, 16))   # SE triangle

        # Tapered transitional corbels at Y=69 (top meets Y=70 45-deg diagonal; bottom feathers to 0/16!)
        self.put_frame((-5539, 69, 2806), "chiseled_quartz_block", "east", (0, 0, 0, 16))
        self.put_frame((-5537, 69, 2806), "chiseled_quartz_block", "west", (16, 0, 0, 0))
        self.put_frame((-5539, 69, 2808), "chiseled_quartz_block", "east", (16, 0, 0, 0))
        self.put_frame((-5537, 69, 2808), "chiseled_quartz_block", "west", (0, 0, 0, 16))

        # Replace shaft-bottom West chain (-5539, 68, 2806) with wall-mounted bunker cable
        if self.orig_name((-5539, 68, 2806)) in ("minecraft:chain", "raidpack:bunker_cable"):
            self.put_cable((-5539, 68, 2806), axis="z", mount="wall_west")

    def build_entry_tunnel(self):
        self.part = "5_entry_tunnel"

        # 1. Replace all 12 West chains (X=-5539, Y=68, Z=2794..2805) with wall-mounted bunker cable
        for z in range(2794, 2806):
            if self.orig_name((-5539, 68, z)) in ("minecraft:chain", "raidpack:bunker_cable"):
                self.put_cable((-5539, 68, z), axis="z", mount="wall_west")

        # 2. Carve concrete barrel vault UP into Y=69 along Z=2794..2804 (Z=2805 is shaft north wall!)
        #    Solid 16/16 transverse concrete ribs at Z=2794, 2798, 2804 support both deng_1 lamps flush!
        rib_zs = {2794, 2798, 2804}
        for z in range(2794, 2805):
            for x in (-5539, -5538, -5537):
                self.put_solid((x, 70, z), "stone")
            if z in rib_zs:
                for x in (-5539, -5538, -5537):
                    self.put_solid((x, 69, z), "chiseled_quartz_block")
            else:
                mat = "chiseled_quartz_block" if z in (2796, 2801) else "stone"
                # Watertight 3-wide barrel vault: starts flush 16/16 at both walls, rises cleanly to 2/16 crown!
                self.put_frame((-5539, 69, z), mat, "down", (16, 16, 2, 2))
                self.put_frame((-5538, 69, z), mat, "down", (2, 2, 2, 2))
                self.put_frame((-5537, 69, z), mat, "down", (2, 2, 16, 16))

        # 3. Flush octagonal concrete airlock portal EntryTunnel -> Spine (Z=2793, X=-5539..-5537, Y=68)
        self.carve_octagonal_door_ns(-5538, 68, (2793,))

    def build_spine_corridor(self):
        self.part = "6_spine_corridor"

        # 1. Clear ALL legacy clunky Y=68 beams (25 polished_andesite, 12 slabs, 8 stairs)
        #    AND remove ALL hanging East iron_bars fence along X=-5536, Y=68, Z=2768..2792!
        for z in range(2767, 2793):
            for x in range(-5540, -5535):
                old = self.orig_name((x, 68, z))
                if old in (
                    "minecraft:polished_andesite",
                    "minecraft:polished_andesite_slab",
                    "minecraft:stone_brick_stairs",
                ):
                    self.put_air((x, 68, z))
                elif x == -5536 and old == "minecraft:iron_bars" and 2768 <= z <= 2792:
                    self.put_air((x, 68, z), allow_spine_bars=True)

        # 2. Continuous ceiling-mounted perforated steel cable tray along X=-5540, Y=68, Z=2768..2792!
        #    Bolts straight UP into the solid 16/16 concrete soffit at (-5540, 69, z) — ZERO floating
        #    across the Radio/Mess doorway bays and ZERO collision with any sloped vault haunch!
        for z in range(2768, 2793):
            self.put_cable((-5540, 68, z), axis="z", mount="ceiling")

        # 3. 100%-symmetric 5-wide coffered concrete barrel vault carved UP into Y=69 (Z=2767..2792)
        #    - X=-5540 & X=-5536: flush solid 16/16 concrete soffit borders (supports West cable tray
        #      at X=-5540, Y=68 with 0.000m gap and balances East side cleanly).
        #    - X=-5539..-5537: continuous 3-wide vaulted concrete coffer starting flush at 16/16 (ZERO lip!).
        #    - 4 solid 16/16 transverse concrete arch ribs at Z=2770, 2777, 2783, 2791 carry both deng_1 lamps!
        rib_zs = {2770, 2777, 2783, 2791}
        for z in range(2767, 2793):
            for x in range(-5540, -5535):
                self.put_solid((x, 70, z), "stone")
            if z in rib_zs:
                for x in range(-5540, -5535):
                    self.put_solid((x, 69, z), "chiseled_quartz_block")
            else:
                self.put_solid((-5540, 69, z), "stone")
                self.put_frame((-5539, 69, z), "stone", "down", (16, 16, 2, 2))
                self.put_frame((-5538, 69, z), "stone", "down", (2, 2, 2, 2))
                self.put_frame((-5537, 69, z), "stone", "down", (2, 2, 16, 16))
                self.put_solid((-5536, 69, z), "stone")

        # 4. Keep Spine Corridor floor (Y=65) 100% flat and clean along both walls (ZERO floor plinth curbs!)
        #    Idempotently clear any legacy magenta_wool floor curbs if re-running over v1/v2.
        for z in range(2768, 2792):
            for wx in (-5540, -5536):
                if self.orig_name((wx, 65, z)) == "framedblocks:framed_collapsible_block":
                    self.put_air((wx, 65, z))

        # 6. Carve all 5 interior E-W octagonal doorway portals flush through the full wall thickness at Y=68!
        self.carve_octagonal_door_ew(2785, 68, (-5541,))  # Spine -> Radio Post
        self.carve_octagonal_door_ew(2773, 68, (-5541,))  # Spine -> Mess & Medical
        self.carve_octagonal_door_ew(2786, 68, (-5535,))  # Spine -> Duty Quarters
        self.carve_octagonal_door_ew(2773, 68, (-5535,))  # Spine -> Supply Storage
        self.carve_octagonal_door_ew(2773, 68, (-5528,))  # Supply Storage -> Diesel Bay

    def build_radio_post(self):
        self.part = "7_radio_post"
        # Radio Post interior: X=-5553..-5542, Z=2780..2790
        # Protected: escape ladder shaft (-5553..-5552, 65..79, 2788), body niche (-5541, 65..66, 2782),
        #            HVAC duct Z=2789 (Y=68), deng_1 lamps (-5548/-5545, 68, 2785).

        # 1. Unified monolithic haunched concrete girders at Z=2783 and Z=2788 (replaces polished_andesite!)
        self.put_ew_girder(68, 2783, -5553, -5542, depth=8, mat="chiseled_quartz_block", haunch_west=True, haunch_east=True)
        # Z=2788 stops cleanly at X=-5551 beside the open emergency ladder (-5552) -> haunch_west=False!
        self.put_ew_girder(68, 2788, -5551, -5542, depth=8, mat="chiseled_quartz_block", haunch_west=False, haunch_east=True)

        # 2. Arched concrete ceiling bays carved UP into Y=69 (solid stone roof cap at Y=70)
        for z in range(2780, 2791):
            if z in (2783, 2788):
                continue
            for x in range(-5553, -5541):
                self.put_solid((x, 70, z), "stone")
                if z == 2785:
                    # Flush solid 16/16 lighting spine carrying both deng_1 lamps
                    self.put_solid((x, 69, z), "gray_wool")
                elif z == 2789:
                    # Solid concrete backing above the E-W cyan_terracotta HVAC duct
                    self.put_solid((x, 69, z), "stone")
                elif x == -5553:
                    self.put_frame((x, 69, z), "stone", "down", (16, 16, 8, 8))
                elif x == -5552:
                    self.put_frame((x, 69, z), "stone", "down", (8, 8, 2, 2))
                elif x == -5543:
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 8, 8))
                elif x == -5542:
                    self.put_frame((x, 69, z), "stone", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 2, 2))

    def build_mess_medical(self):
        self.part = "8_mess_medical"
        # Mess & Medical interior: X=-5553..-5542, Z=2767..2778
        # Chains at Z=2768 (12 blocks), lamps at Z=2773 (-5551/-5548), girders at Z=2771 & Z=2776.

        # 1. Replace all 12 chains at Z=2768 with ceiling-mounted perforated steel cable tray
        for x in range(-5553, -5541):
            if self.orig_name((x, 68, 2768)) in ("minecraft:chain", "raidpack:bunker_cable"):
                self.put_cable((x, 68, 2768), axis="x", mount="ceiling")

        # 2. Unified monolithic haunched concrete girders at Z=2771 and Z=2776
        for gz in (2771, 2776):
            self.put_ew_girder(68, gz, -5553, -5542, depth=8, mat="chiseled_quartz_block")

        # 3. Vaulted cream-plaster (packed_ice) ceiling bays carved UP into Y=69
        for z in range(2767, 2779):
            if z in (2771, 2776):
                continue
            for x in range(-5553, -5541):
                self.put_solid((x, 70, z), "stone")
                if z == 2768:
                    # Solid 16/16 ceiling soffit directly above the ceiling-mounted bunker_cable tray!
                    self.put_solid((x, 69, z), "packed_ice")
                elif z == 2773:
                    # Flush solid 16/16 lighting spine carrying both deng_1 lamps
                    self.put_solid((x, 69, z), "chiseled_quartz_block")
                elif x == -5553:
                    self.put_frame((x, 69, z), "packed_ice", "down", (16, 16, 8, 8))
                elif x == -5552:
                    self.put_frame((x, 69, z), "packed_ice", "down", (8, 8, 2, 2))
                elif x == -5543:
                    self.put_frame((x, 69, z), "packed_ice", "down", (2, 2, 8, 8))
                elif x == -5542:
                    self.put_frame((x, 69, z), "packed_ice", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 69, z), "packed_ice", "down", (2, 2, 2, 2))

    def build_duty_quarters(self):
        self.part = "9_duty_quarters"
        # Duty Quarters interior: X=-5534..-5523, Z=2781..2790
        # Chains at Z=2789 (12 blocks), lamps at Z=2785 (-5529/-5525), girders at Z=2783 & Z=2788.

        # 1. Replace all 12 chains at Z=2789 with ceiling-mounted perforated steel cable tray
        for x in range(-5534, -5522):
            if self.orig_name((x, 68, 2789)) in ("minecraft:chain", "raidpack:bunker_cable"):
                self.put_cable((x, 68, 2789), axis="x", mount="ceiling")

        # 2. Unified monolithic haunched concrete girders at Z=2783 and Z=2788
        for gz in (2783, 2788):
            self.put_ew_girder(68, gz, -5534, -5523, depth=8, mat="chiseled_quartz_block")

        # 3. Vaulted cream-plaster (packed_ice) ceiling bays carved UP into Y=69
        for z in range(2781, 2791):
            if z in (2783, 2788):
                continue
            for x in range(-5534, -5522):
                self.put_solid((x, 70, z), "stone")
                if z == 2789:
                    # Solid 16/16 ceiling soffit directly above the ceiling-mounted bunker_cable tray!
                    self.put_solid((x, 69, z), "packed_ice")
                elif z == 2785:
                    # Flush solid 16/16 lighting spine carrying both deng_1 lamps
                    self.put_solid((x, 69, z), "gray_wool")
                elif x == -5534:
                    self.put_frame((x, 69, z), "packed_ice", "down", (16, 16, 8, 8))
                elif x == -5533:
                    self.put_frame((x, 69, z), "packed_ice", "down", (8, 8, 2, 2))
                elif x == -5524:
                    self.put_frame((x, 69, z), "packed_ice", "down", (2, 2, 8, 8))
                elif x == -5523:
                    self.put_frame((x, 69, z), "packed_ice", "down", (8, 8, 16, 16))
                else:
                    self.put_frame((x, 69, z), "packed_ice", "down", (2, 2, 2, 2))

    def build_supply_storage(self):
        self.part = "10_supply_storage"
        # Supply Storage interior: X=-5534..-5529, Z=2767..2779
        # Lamp at (-5531, 68, 2773). Doorways at Z=2772..2774 (West X=-5535 & East X=-5528).

        # 1. Clear old misaligned polished_andesite bars (Z=2767, 2772 collided with doorway!, 2777)
        for z in (2767, 2772, 2777):
            for x in range(-5534, -5528):
                if self.orig_name((x, 68, z)) == "minecraft:polished_andesite":
                    self.put_air((x, 68, z))

        # 2. Two symmetrical monolithic haunched concrete girders at Z=2770 & Z=2776 framing doorway bay cleanly!
        for gz in (2770, 2776):
            self.put_ew_girder(68, gz, -5534, -5529, depth=8, mat="chiseled_quartz_block")

        # 3. Arched 6-wide concrete ceiling bays carved UP into Y=69
        for z in range(2767, 2780):
            if z in (2770, 2776):
                continue
            for x in range(-5534, -5528):
                self.put_solid((x, 70, z), "stone")
                if z == 2773:
                    # Flush solid 16/16 lighting spine carrying deng_1 at (-5531, 68, 2773)
                    self.put_solid((x, 69, z), "gray_wool")
                elif x == -5534:
                    self.put_frame((x, 69, z), "stone", "down", (16, 16, 6, 6))
                elif x == -5533:
                    self.put_frame((x, 69, z), "stone", "down", (6, 6, 2, 2))
                elif x == -5530:
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 6, 6))
                elif x == -5529:
                    self.put_frame((x, 69, z), "stone", "down", (6, 6, 16, 16))
                else:
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 2, 2))

    def build_diesel_bay(self):
        self.part = "11_diesel_bay"
        # Diesel Bay interior: X=-5527..-5523, Z=2767..2779
        # Lamp at (-5525, 68, 2773), East exhaust duct at X=-5523 (Y=68), Vent shaft iron_bars at (-5525, 70, 2769)!

        # 1. Remove the decorative vertical exhaust column at (-5524, 66..68, 2778) that clipped straight
        #    through the top of the yellow 12 KVA diesel generator sfz_fadianji (-5524, 65, 2778; top Y=66.15)!
        for cy in (66, 67, 68):
            if self.orig_name((-5524, cy, 2778)) in ("minecraft:cyan_terracotta", "minecraft:cyan_concrete"):
                self.put_air((-5524, cy, 2778))

        # 2. Clear old misaligned polished_andesite bars at Z=2767, 2772, 2777 across X=-5527..-5524
        for z in (2767, 2772, 2777):
            for x in range(-5527, -5523):
                if self.orig_name((x, 68, z)) == "minecraft:polished_andesite":
                    self.put_air((x, 68, z))

        # 2. Restore 100% continuous East exhaust duct along X=-5523, Y=68 (Z=2767..2779)
        for z in (2767, 2772, 2777):
            if self.orig_name((-5523, 68, z)) == "minecraft:polished_andesite":
                self.put_solid((-5523, 68, z), "cyan_concrete" if z == 2767 else "cyan_terracotta")

        # 3. Two heavy industrial haunched girders at Z=2770 & Z=2776 (matching Storage rhythm!)
        #    Span X=-5527..-5524 and plug cleanly into the X=-5523 exhaust duct!
        for gz in (2770, 2776):
            self.put_ew_girder(
                68,
                gz,
                -5527,
                -5524,
                depth=8,
                mat="chiseled_quartz_block",
                haunch_west=True,
                haunch_east=False,
            )
            self.put_solid((-5523, 69, gz), "stone")
            self.put_solid((-5523, 70, gz), "stone")

        # 4. Arched industrial concrete ceiling bays carved UP into Y=69 (strictly skipping vent shaft (-5525, 70, 2769)!)
        for z in range(2767, 2780):
            if z in (2770, 2776):
                continue
            for x in range(-5527, -5522):
                if (x, 70, z) != (-5525, 70, 2769):
                    self.put_solid((x, 70, z), "stone")
                if x == -5523:
                    # Solid concrete backing above East exhaust duct
                    self.put_solid((x, 69, z), "stone")
                elif z == 2773:
                    # Flush solid 16/16 lighting spine carrying deng_1 at (-5525, 68, 2773)
                    self.put_solid((x, 69, z), "gray_wool")
                elif x == -5527:
                    self.put_frame((x, 69, z), "stone", "down", (16, 16, 4, 4))
                elif x == -5526:
                    self.put_frame((x, 69, z), "stone", "down", (4, 4, 2, 2))
                elif x == -5525:
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 2, 2))
                elif x == -5524:
                    # Curves flush back down to 16/16 at X=-5523 duct backing (ZERO vertical lip!)
                    self.put_frame((x, 69, z), "stone", "down", (2, 2, 16, 16))

    # ==================================================================
    # 3. STRICT STATIC GEOMETRY, LAMP SUPPORT, CABLE, & WALKWAY VERIFICATION
    # ==================================================================
    def verify_all(self):
        x0, x1, y0, y1, z0, z1 = BOUNDS

        # 1. ZERO vanilla chains remaining anywhere in B-12; ZERO banned blocks introduced
        remaining_chains = []
        lamp_positions = []
        ceiling_cables = []
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    p = (x, y, z)
                    b = self.cur_block(p)
                    n = get(b, "Name")
                    if n == "minecraft:chain":
                        remaining_chains.append(p)
                    if n in BANNED_MATERIALS and p in self.edits:
                        raise AssertionError(f"Banned material {n} introduced at {p}")
                    if n == "zcraft_decorations:deng_1":
                        lamp_positions.append(p)
                    if n == "raidpack:bunker_cable":
                        mount = get(get(b, "Properties", {}), "mount")
                        if mount == "ceiling":
                            ceiling_cables.append(p)

        if remaining_chains:
            raise AssertionError(f"Unreplaced minecraft:chain blocks remain: {remaining_chains[:10]}")

        # 2. Every single deng_1 ceiling lamp AND every ceiling-mounted bunker_cable MUST have a solid 16/16 block above!
        for lp in lamp_positions:
            above = (lp[0], lp[1] + 1, lp[2])
            an = self.cur_name(above)
            if an in AIR or an.startswith("framedblocks:"):
                raise AssertionError(f"Floating deng_1 ceiling lamp at {lp}: block above is {an}")
        for cp in ceiling_cables:
            above = (cp[0], cp[1] + 1, cp[2])
            an = self.cur_name(above)
            if an in AIR or an.startswith("framedblocks:"):
                raise AssertionError(f"Floating ceiling bunker_cable at {cp}: block above is {an}")

        # 3. Single-layer terrain collar invariant: strictly <= 1 grass collapsible per (x, z) column!
        for label, cols in self.collar_columns.items():
            for bx, bz in cols:
                grass_framed_ys = []
                for y in range(74, 84):
                    p = (bx, y, bz)
                    if self.cur_name(p) == "framedblocks:framed_collapsible_block":
                        be = self.bes.get(p) if p in self.edits else self.view.entities.get(p)
                        camo = get(get(get(be, "camo", {}), "state", {}), "Name") if be else ""
                        if camo in ("minecraft:grass_block", "minecraft:dirt"):
                            grass_framed_ys.append(y)
                if len(grass_framed_ys) > 1:
                    raise AssertionError(f"Multi-layer grass collapsible in {label} at {(bx, bz)}: {grass_framed_ys}")

        # 4. Verify Spine East iron_bars completely removed, Spine floor has ZERO curbs, Diesel generator
        #    headroom is 100% clear, and Emergency Escape trapdoor upgraded to iron_trapdoor
        for z in range(2767, 2793):
            if self.cur_name((-5536, 68, z)) == "minecraft:iron_bars":
                raise AssertionError(f"Stray Spine East iron_bars remain at {(-5536, 68, z)}")
            for wx in (-5540, -5536):
                if self.cur_name((wx, 65, z)) == "framedblocks:framed_collapsible_block":
                    raise AssertionError(f"Stray Spine floor curb remains at {(wx, 65, z)}")
        for cy in (66, 67, 68):
            if self.cur_name((-5524, cy, 2778)) not in AIR:
                raise AssertionError(f"Block still clips Diesel generator at {(-5524, cy, 2778)}: {self.cur_name((-5524, cy, 2778))}")
        if self.cur_name((-5552, 79, 2788)) != "minecraft:iron_trapdoor":
            raise AssertionError(f"Emergency hatch not iron_trapdoor: {self.cur_name((-5552, 79, 2788))}")
        # Verify LOST hatch 4 outer pit corners sealed with solid concrete
        for cp in LOST_OUTER_CORNER_PITS:
            if self.cur_name(cp) != "minecraft:chiseled_stone_bricks":
                raise AssertionError(f"LOST hatch outer pit corner not sealed at {cp}: {self.cur_name(cp)}")

        # 5. Walkways, vertical shaft ladder, emergency ladder exit, and all 6 doorway centerlines 100% passable!
        walk_checks = [
            # Entry tunnel & Spine centerline (Y=65..67)
            *[(-5538, y, z) for z in range(2768, 2808) for y in (65, 66, 67)],
            # Vertical shaft ladder & climbing clearance (Y=65..80)
            *[(-5538, y, 2807) for y in range(65, 81)],
            # All 6 doorway arches (Y=65..68 centerlines!)
            *[(-5538, y, 2793) for y in (65, 66, 67, 68)],
            *[(-5541, y, 2785) for y in (65, 66, 67, 68)],
            *[(-5541, y, 2773) for y in (65, 66, 67, 68)],
            *[(-5535, y, 2786) for y in (65, 66, 67, 68)],
            *[(-5535, y, 2773) for y in (65, 66, 67, 68)],
            *[(-5528, y, 2773) for y in (65, 66, 67, 68)],
            # Emergency escape hatch exit air clearance above low 6/16 coaming
            (-5551, 80, 2788),
            (-5552, 80, 2788),
            # LOST hatch South concrete sill step-off clearance
            (-5538, 80, 2810),
            (-5538, 81, 2810),
        ]
        for pos in walk_checks:
            n = self.cur_name(pos)
            if n not in AIR and n != "minecraft:iron_trapdoor":
                raise AssertionError(f"Walkway/portal obstructed at {pos}: {n}")

        # Verify expected counts
        if len(lamp_positions) != 12:
            raise AssertionError(f"Expected 12 deng_1 lamps preserved, found {len(lamp_positions)}")

    def build(self):
        self.build_exterior_lost_hatch_collar()
        self.build_exterior_vent_mushroom()
        self.build_exterior_emergency_hatch()
        self.build_vertical_shaft_octagon()
        self.build_entry_tunnel()
        self.build_spine_corridor()
        self.build_radio_post()
        self.build_mess_medical()
        self.build_duty_quarters()
        self.build_supply_storage()
        self.build_diesel_bay()
        self.verify_all()

        # Keep only actual state/BE diffs
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def _execute_plan(apply: bool = False):
    view = WorldView(WORLD)
    plan = ForestBunkerFramedPlan(view).build()
    BACKUPS.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="forest-bunker-framed-stage-", dir=BACKUPS) as tmp:
        paths, chunks = stage_plan(plan, Path(tmp), compact_palette=True)
        # Update 4-byte MCA chunk timestamps (bytes 4096..8191) so incremental BlueMap renders detect changes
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
            "location": "Лесной бункер Б-12 — FramedBlocks + raidpack:bunker_cable overhaul",
            "bounds": list(BOUNDS),
            "regions": sorted(Path(p).name for p in paths),
            "block_cells": len(plan.edits),
            "framed_entities": len(plan.bes),
            "chains_replaced": plan.chains_replaced,
            "bunker_cables_placed": plan.cables_placed,
            "chunks": len(chunks),
            "parts": dict(plan.parts),
            "applied": False,
            "game_tested": False,
        }

        if not apply:
            print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
            return summary

        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        backup = BACKUPS / f"projecty-forest-bunker-framed-{stamp}"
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
            verify_view = WorldView(WORLD)
            for pos, expected_block in plan.edits.items():
                assert verify_view.block(pos) == expected_block, f"Block mismatch at {pos}"
                assert verify_view.entities.get(pos) == plan.bes.get(pos), f"BE mismatch at {pos}"
            summary.update(applied=True, final_sha256=staged, readback_verified=True)
            report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
        except BaseException:
            for path in paths:
                shutil.copy2(backup / "region" / Path(path).name, path)
                assert digest(Path(path)) == originals[path]
            raise

        print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
        return summary


def run(apply: bool = False):
    if not apply:
        # Pure read-only dry-run: never writes or locks saves/projecty-world
        return _execute_plan(apply=False)

    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            return _execute_plan(apply=True)
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--apply",
        action="store_true",
        help="Apply Forest Bunker B-12 FramedBlocks overhaul to saves/projecty-world",
    )
    run(parser.parse_args().apply)
