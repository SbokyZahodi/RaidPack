"""Reusable architectural grammar, scene vignette composer, and safe world transaction engine.

Built for Project Y (Minecraft 1.20.1, STALKER_X256_PACK, ZCraft Decorations, FramedBlocks).
Replaces ad-hoc raw-voxel box scripts with reusable anti-boxiness architectural
primitives, multi-tier wall/ceiling/floor articulation, ZCraft prop placement
with automatic collision_proxy management, readable lore books, and safe
session-locked transactional world writes.
"""
from __future__ import annotations

import copy
import gzip
import hashlib
import itertools
import json
import math
import os
import random
import shutil
import sys
import tempfile
import tomllib
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parents[1] / "map-adapt"
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
    AIR,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    inside,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from dress_nii_offices import OfficePlan, intersects  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
import smooth_terrain as terrain  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[3]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
BACKUPS_DEFAULT = REPO_ROOT / "_dev/backups"
PALETTE_PATH = REPO_ROOT / "_dev/docs/workflow/stalker-materials/palette.json"

# Protected blocks/entities that should never be silently overwritten unless explicitly allowed.
PROTECTED_PREFIXES = ("examplemod:",)
PROTECTED_VEGETATION = ("leaves", "_wood", "_log")

# Vanilla light emitters forbidden by Project Y lighting policy (remove_light_sources.py).
FORBIDDEN_LIGHT_BLOCKS = {
    "minecraft:sea_lantern", "minecraft:glowstone", "minecraft:torch",
    "minecraft:wall_torch", "minecraft:lantern", "minecraft:soul_lantern",
    "minecraft:shroomlight", "minecraft:jack_o_lantern", "minecraft:ochre_froglight",
    "minecraft:verdant_froglight", "minecraft:pearlescent_froglight", "minecraft:light",
}

# Vanilla blocks explicitly banned by user preference / STALKER_X256 compatibility.
FORBIDDEN_VANILLA_BLOCKS = {
    "minecraft:coal_block",      # Invisible in STALKER_X256
    "minecraft:barrel",          # Banned by user preference — never use vanilla barrels as containers/props
    "minecraft:spruce_door",     # Unretextured 16px vanilla wooden door (use oak_door or iron_door in STALKER_X256!)
    "minecraft:birch_door",      # Unretextured 16px vanilla door
    "minecraft:jungle_door",     # Unretextured 16px vanilla door
    "minecraft:acacia_door",     # Unretextured 16px vanilla door
    "minecraft:dark_oak_door",   # Unretextured 16px vanilla door
}


def load_stalker_palette() -> dict:
    return json.loads(PALETTE_PATH.read_text(encoding="utf-8"))


def make_sign_be(pos: tuple[int, int, int], lines: list[str], color: str = "black") -> dict:
    assert len(lines) <= 4
    text = [json.dumps({"text": s}, ensure_ascii=False) for s in lines]
    text += ['{"text":""}'] * (4 - len(text))
    side = {"messages": (9, (8, text)), "color": (8, color), "has_glowing_text": (1, 0)}
    return {
        "id": (8, "minecraft:sign"),
        "x": (3, pos[0]),
        "y": (3, pos[1]),
        "z": (3, pos[2]),
        "front_text": (10, side),
        "back_text": (10, copy.deepcopy(side)),
        "is_waxed": (1, 1),
    }


def make_lore_barrel_be(pos: tuple[int, int, int], custom_name: str, title: str, author: str, pages: list[str]) -> dict:
    """Create a minecraft:barrel BlockEntity containing a readable written_book."""
    json_pages = [json.dumps({"text": p}, ensure_ascii=False) for p in pages]
    book_tag = {
        "title": (8, title),
        "author": (8, author),
        "resolved": (1, 1),
        "generation": (3, 0),
        "pages": (9, (8, json_pages)),
    }
    item = {
        "Slot": (1, 13),
        "id": (8, "minecraft:written_book"),
        "Count": (1, 1),
        "tag": (10, book_tag),
    }
    return {
        "id": (8, "minecraft:barrel"),
        "x": (3, pos[0]),
        "y": (3, pos[1]),
        "z": (3, pos[2]),
        "CustomName": (8, json.dumps({"text": custom_name}, ensure_ascii=False)),
        "Items": (9, (10, [item])),
    }


def det_hash(x: int, y: int, z: int, salt: int = 0) -> float:
    """Deterministic pseudo-random float in [0, 1) from integer coords."""
    h = (x * 374761393 + y * 668265263 + z * 2147483647 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


class StudioWorkbench(OfficePlan):
    """High-level safe POI editor with architectural grammar and prop management."""

    def __init__(self, view: WorldView, allowed_bounds: tuple[int, int, int, int, int, int]):
        super().__init__(view)
        self.allowed_bounds = allowed_bounds  # (x0, x1, y0, y1, z0, z1)
        self.features = Counter()
        self.prop_log = []
        self.removed_props = []
        self.notes = []
        self.allow_protected = set()
        self.placed_boxes = []  # (box6, id, pos)
        self.existing_prop_anchors = set()

        cfg_path = INSTANCE / "config/examplemod-common.toml"
        if cfg_path.exists():
            cfg = tomllib.loads(cfg_path.read_text(encoding="utf-8-sig"))
            self.loot_allow = {n.split(":")[-1] for n in cfg.get("decorCrateBlocks", [])}
        else:
            self.loot_allow = set()

    def in_bounds(self, p: tuple[int, int, int]) -> bool:
        x0, x1, y0, y1, z0, z1 = self.allowed_bounds
        return x0 <= p[0] <= x1 and y0 <= p[1] <= y1 and z0 <= p[2] <= z1

    def name(self, p: tuple[int, int, int]) -> str:
        return get(self.current(p), "Name")

    def put(self, p: tuple[int, int, int], block: dict, entity: dict | None = None, *, force: bool = False):
        assert self.in_bounds(p), f"Edit outside workbench bounds: {p}"
        new_name = get(block, "Name")
        assert new_name not in FORBIDDEN_LIGHT_BLOCKS, f"Forbidden vanilla light block: {new_name} at {p}"
        assert new_name not in FORBIDDEN_VANILLA_BLOCKS, f"Forbidden vanilla block: {new_name} at {p}"
        assert not (new_name.startswith("minecraft:") and "sign" in new_name), f"Vanilla signs banned (show, don't tell): {new_name} at {p}"

        orig = self.view.block(p)
        orig_name = get(orig, "Name")
        old_be = self.view.entities.get(p)

        if not force and p not in self.allow_protected:
            assert not any(orig_name.startswith(pref) for pref in PROTECTED_PREFIXES), f"Protected block {orig_name} at {p}"
            assert not any(tok in orig_name for tok in PROTECTED_VEGETATION), f"Protected vegetation {orig_name} at {p}"
            if old_be:
                be_id = get(old_be, "id", "")
                allowed_be = (
                    be_id.startswith("zcraft_decorations:")
                    or be_id == "minecraft:sign"
                    or be_id == "minecraft:barrel"
                    or be_id.startswith("framedblocks:")
                )
                assert allowed_be, f"Protected BlockEntity {be_id} at {p}"

        if orig == block and old_be == entity:
            self.edits.pop(p, None)
            self.bes.pop(p, None)
            return
        self.edits[p] = block
        self.bes.pop(p, None)
        if entity is not None:
            self.bes[p] = copy.deepcopy(entity)

    def set_block(self, x: int, y: int, z: int, material: str, **props):
        self.put((x, y, z), state(material, **props))

    def set_if_solid_wall(self, x: int, y: int, z: int, material: str, **props):
        """Replace only if current cell is a solid structural block (not air, prop, door, or examplemod)."""
        cur = self.name((x, y, z))
        if cur in AIR or cur.startswith("zcraft_decorations:") or cur.startswith("examplemod:"):
            return False
        if "door" in cur or "sign" in cur or cur in self.view.entities:
            return False
        self.set_block(x, y, z, material, **props)
        return True

    def fill(self, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int, material: str, **props):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    self.set_block(x, y, z, material, **props)

    def scan_existing_props(self, x0: int, x1: int, y0: int, y1: int, z0: int, z1: int) -> list[dict]:
        """Inventory all ZCraft prop anchors and their proxy cells in a box."""
        found = []
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                for y in range(y0, y1 + 1):
                    p = (x, y, z)
                    b = self.current(p)
                    n = get(b, "Name")
                    if n.startswith("zcraft_decorations:") and not n.endswith(":collision_proxy"):
                        pid = n.split(":", 1)[1]
                        facing = get(get(b, "Properties", {}), "facing", "north")
                        self.existing_prop_anchors.add(p)
                        found.append({"id": pid, "pos": p, "facing": facing})
        return found

    def remove_zcraft_prop(self, anchor: tuple[int, int, int]) -> bool:
        """Cleanly remove a ZCraft prop anchor AND all its collision_proxy blocks."""
        b = self.current(anchor)
        n = get(b, "Name")
        if not n.startswith("zcraft_decorations:") or n.endswith(":collision_proxy"):
            return False
        pid = n.split(":", 1)[1]
        facing = get(get(b, "Properties", {}), "facing", "north")
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        cells = {(0, 0, 0)}
        if sk in self.shapes:
            cells |= {unpacked_position(k) for k in self.shapes[sk]["shapes"]}
        for d in cells:
            q = (anchor[0] + d[0], anchor[1] + d[1], anchor[2] + d[2])
            if not self.in_bounds(q):
                continue
            qn = self.name(q)
            if q == anchor or qn == "zcraft_decorations:collision_proxy":
                self.put(q, state("air"))
        self.removed_props.append({"id": pid, "pos": list(anchor), "facing": facing})
        return True

    def place_prop(
        self,
        pid: str,
        pos: tuple[int, int, int],
        facing: str = "north",
        *,
        role: str = "",
        group: str = "",
        allow_floating: bool = False,
        allow_overwrite_air_only: bool = True,
        loot_category: str | None = None,
    ) -> bool:
        """Place a ZCraft prop with automatic collision_proxy expansion and safety checks.

        Returns True if placed cleanly, False if skipped due to cell conflict.
        """
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        shape = self.shapes[sk]
        cells = {unpacked_position(k) for k in shape["shapes"]} | {(0, 0, 0)}

        if loot_category and self.loot_allow:
            assert pid in self.loot_allow or pid in ("sfz_bingxiang", "sfz_shipingui", "sfz_daxingshipingui"), (
                f"Prop {pid} not in loot allowlist"
            )
            assert pos not in self.existing_prop_anchors, f"Refusing to reuse old loot anchor {pos}"

        # Verify all occupied cells are free (allow proxy below anchor only if solid floor)
        for d in cells:
            q = (pos[0] + d[0], pos[1] + d[1], pos[2] + d[2])
            if not self.in_bounds(q):
                return False
            qn = self.name(q)
            if q[1] < pos[1]:
                continue
            if allow_overwrite_air_only and qn not in AIR:
                return False

        if not allow_floating:
            below = self.name((pos[0], pos[1] - 1, pos[2]))
            if below in AIR:
                return False
        elif pid == "deng_1":
            # Ceiling-mounted fluorescent lamps must touch a solid ceiling block at Y+1.
            if self.name((pos[0], pos[1] + 1, pos[2])) in AIR:
                return False
        elif pid in ("tan_zhao_deng_1", "dian_xiang_2", "sfz_qiangshangyiliaoxiang"):
            back = {"south": (0, 0, -1), "north": (0, 0, 1), "east": (-1, 0, 0), "west": (1, 0, 0)}[facing]
            if self.name((pos[0] + back[0], pos[1] + back[1], pos[2] + back[2])) in AIR:
                return False

        # Place anchor and proxies
        for d in sorted(cells):
            q = (pos[0] + d[0], pos[1] + d[1], pos[2] + d[2])
            if q[1] < pos[1]:
                continue
            if q == pos:
                self.put(q, state("zcraft_decorations:" + pid, facing=facing))
            else:
                be = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(pos)),
                    "BlockName": (8, pid),
                    "Facing": (1, DIRECTION[facing]),
                }
                self.put(q, state("zcraft_decorations:collision_proxy"), be)

        self.prop_log.append({
            "id": pid,
            "pos": list(pos),
            "facing": facing,
            "role": role,
            "group": group,
            "loot_category": loot_category,
        })
        self.features["props_placed"] += 1
        return True

    def place_sign(self, pos: tuple[int, int, int], facing: str, lines: list[str], wood: str = "spruce"):
        if self.name(pos) not in AIR and not self.name(pos).endswith("_wall_sign"):
            return False
        self.put(pos, state(f"{wood}_wall_sign", facing=facing, waterlogged="false"), make_sign_be(pos, lines))
        self.features["signs"] += 1
        return True

    def place_lore_barrel(
        self,
        pos: tuple[int, int, int],
        facing: str,
        custom_name: str,
        title: str,
        author: str,
        pages: list[str],
    ):
        self.put(
            pos,
            state("barrel", facing=facing, open="false"),
            make_lore_barrel_be(pos, custom_name, title, author, pages),
        )
        self.features["lore_books"] += 1

    # =========================================================================
    # ARCHITECTURAL GRAMMAR PRIMITIVES (Anti-Boxiness Kit)
    # =========================================================================

    def dress_room_shell(
        self,
        x0: int, x1: int, y_floor: int, y_ceil: int, z0: int, z1: int,
        *,
        plinth: str = "magenta_wool",
        dado: str = "green_wool",
        mid_wall: str = "white_concrete",
        upper_wall: str = "quartz_block",
        pilaster_mat: str = "gray_wool",
        pilaster_step: int = 4,
        ceiling_mat: str = "purple_glazed_terracotta",
        beam_mat: str = "black_concrete",
        beam_axis: str = "x",
        beam_step: int = 4,
        floor_base: str = "smooth_stone",
        floor_border: str = "clay",
        weather_mats: tuple[str, ...] = ("netherrack", "cobblestone"),
        weather_chance: float = 0.14,
        salt: int = 1,
        protected_boxes: list[tuple[int, int, int, int, int, int]] = (),
    ):
        """Transform a monotonous rectangular shell into an articulated 5-layer Soviet bunker room.

        Only replaces existing structural shell blocks (never destroys doorways,
        custom examplemod doors/bulkheads, or existing floor furniture).
        """
        def is_protected(x, y, z):
            return any(bx0 <= x <= bx1 and by0 <= y <= by1 and bz0 <= z <= bz1 for bx0, bx1, by0, by1, bz0, bz1 in protected_boxes)

        # 1. Floor zoning: perimeter damp/border ring + weathered base + subtle cracks
        yf = y_floor - 1
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                if is_protected(x, yf, z):
                    continue
                cur = self.name((x, yf, z))
                if cur in AIR or cur.startswith("examplemod:") or cur in ("minecraft:yellow_concrete", "minecraft:iron_block"):
                    continue
                edge = (x == x0 + 1 or x == x1 - 1 or z == z0 + 1 or z == z1 - 1)
                h = det_hash(x, yf, z, salt)
                if edge:
                    mat = floor_border if h < 0.78 else weather_mats[0]
                elif h < weather_chance:
                    mat = weather_mats[int(h * 100) % len(weather_mats)]
                else:
                    mat = floor_base
                self.set_block(x, yf, z, mat)

        # 2. Walls: 5-tier stratification + vertical structural pilasters at regular bays
        h_room = y_ceil - y_floor
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                on_x = (x == x0 or x == x1)
                on_z = (z == z0 or z == z1)
                if not (on_x or on_z):
                    continue
                is_corner = on_x and on_z
                is_pilaster = is_corner
                if not is_corner:
                    if on_x and ((z - z0) % pilaster_step == 0):
                        is_pilaster = True
                    elif on_z and ((x - x0) % pilaster_step == 0):
                        is_pilaster = True

                for y in range(y_floor, y_ceil):
                    if is_protected(x, y, z):
                        continue
                    rel_y = y - y_floor
                    if is_pilaster:
                        mat = plinth if rel_y == 0 else pilaster_mat
                    else:
                        hv = det_hash(x, y, z, salt + 17)
                        if rel_y == 0:
                            mat = plinth if hv < 0.85 else weather_mats[0]
                        elif rel_y == 1:
                            mat = dado
                        elif rel_y == h_room - 1:
                            mat = upper_wall
                        else:
                            mat = mid_wall if hv < 0.88 else upper_wall
                    self.set_if_solid_wall(x, y, z, mat)

        # 3. Ceiling: coffered concrete panels + structural cross-beams
        for x in range(x0 + 1, x1):
            for z in range(z0 + 1, z1):
                if is_protected(x, y_ceil, z):
                    continue
                is_beam = ((z - z0) % beam_step == 0) if beam_axis == "x" else ((x - x0) % beam_step == 0)
                if is_beam:
                    self.set_if_solid_wall(x, y_ceil, z, beam_mat)
                else:
                    self.set_if_solid_wall(x, y_ceil, z, ceiling_mat)

        self.features["rooms_articulated"] += 1

    def add_ceiling_ribs_and_fixtures(
        self,
        x0: int, x1: int, y_ceil: int, z0: int, z1: int,
        *,
        axis: str = "x",
        step: int = 4,
        rib_slab: str = "polished_andesite_slab",
        corbel_stair: str = "stone_brick_stairs",
        add_dead_lamps: bool = True,
        lamp_mode: str = "redstone_lamp",
    ):
        """Add physical 3D ceiling depth: protruding rib slabs at y_ceil-1, wall corbels, and dead industrial lamps."""
        y_rib = y_ceil - 1
        if axis == "x":
            for z in range(z0 + step, z1, step):
                for x in range(x0 + 1, x1):
                    if self.name((x, y_rib, z)) not in AIR:
                        continue
                    if x == x0 + 1:
                        self.set_block(x, y_rib, z, corbel_stair, facing="west", half="top")
                    elif x == x1 - 1:
                        self.set_block(x, y_rib, z, corbel_stair, facing="east", half="top")
                    else:
                        self.set_block(x, y_rib, z, rib_slab, type="top")
                # Center-bay unpowered fluorescent fixtures between ribs
                if add_dead_lamps and z + step // 2 < z1:
                    zm = z + step // 2
                    cx = (x0 + x1) // 2
                    if lamp_mode == "redstone_lamp":
                        # Flush recessed dead fluorescent housing in ceiling + iron bar cage
                        for dx in (-1, 0, 1):
                            if x0 + 2 <= cx + dx <= x1 - 2:
                                self.set_if_solid_wall(cx + dx, y_ceil, zm, "redstone_lamp", lit="false")
                                if self.name((cx + dx, y_rib, zm)) in AIR and dx in (-1, 1):
                                    self.set_block(cx + dx, y_rib, zm, "iron_trapdoor", half="top", open="false", facing="north")
                    elif lamp_mode == "zcraft_deng":
                        if self.name((cx, y_rib, zm)) in AIR:
                            self.place_prop("deng_1", (cx, y_rib, zm), "south", role="Потолочный светильник", group="Потолок", allow_floating=True)
        else:
            for x in range(x0 + step, x1, step):
                for z in range(z0 + 1, z1):
                    if self.name((x, y_rib, z)) not in AIR:
                        continue
                    if z == z0 + 1:
                        self.set_block(x, y_rib, z, corbel_stair, facing="north", half="top")
                    elif z == z1 - 1:
                        self.set_block(x, y_rib, z, corbel_stair, facing="south", half="top")
                    else:
                        self.set_block(x, y_rib, z, rib_slab, type="top")
                if add_dead_lamps and x + step // 2 < x1:
                    xm = x + step // 2
                    cz = (z0 + z1) // 2
                    if lamp_mode == "redstone_lamp":
                        for dz in (-1, 0, 1):
                            if z0 + 2 <= cz + dz <= z1 - 2:
                                self.set_if_solid_wall(xm, y_ceil, cz + dz, "redstone_lamp", lit="false")
                    elif lamp_mode == "zcraft_deng":
                        if self.name((xm, y_rib, cz)) in AIR:
                            self.place_prop("deng_1", (xm, y_rib, cz), "east", role="Потолочный светильник", group="Потолок", allow_floating=True)

        self.features["ceiling_ribs"] += 1

    def add_overhead_duct(
        self,
        start: tuple[int, int, int],
        end: tuple[int, int, int],
        *,
        duct_mat: str = "cyan_terracotta",
        support_every: int = 3,
    ):
        """Run an overhead HVAC duct (slab/full + iron_bars hangers) along X or Z."""
        x0, y, z0 = start
        x1, _, z1 = end
        dx = 1 if x1 >= x0 else -1
        dz = 1 if z1 >= z0 else -1
        coords = []
        if x0 == x1:
            coords = [(x0, y, z) for z in range(z0, z1 + dz, dz)]
        else:
            coords = [(x, y, z0) for x in range(x0, x1 + dx, dx)]
        for i, p in enumerate(coords):
            if self.name(p) in AIR:
                if i % support_every == 0:
                    self.set_block(*p, "cyan_concrete")
                else:
                    self.set_block(*p, duct_mat)
        self.features["overhead_ducts"] += 1

    def add_overhead_pipe(
        self,
        start: tuple[int, int, int],
        end: tuple[int, int, int],
        *,
        material: str = "chain",
    ):
        """Run a thin industrial overhead pipe/cable conduit using horizontal chains or iron bars."""
        x0, y, z0 = start
        x1, _, z1 = end
        axis = "z" if x0 == x1 else "x"
        dx = 1 if x1 >= x0 else -1
        dz = 1 if z1 >= z0 else -1
        coords = [(x0, y, z) for z in range(z0, z1 + dz, dz)] if axis == "z" else [(x, y, z0) for x in range(x0, x1 + dx, dx)]
        for p in coords:
            if self.name(p) in AIR:
                if material == "chain":
                    self.set_block(*p, "chain", axis=axis, waterlogged="false")
                elif material == "iron_bars":
                    props = {"waterlogged": "false"}
                    if axis == "x":
                        props.update(east="true", west="true", north="false", south="false")
                    else:
                        props.update(north="true", south="true", east="false", west="false")
                    self.set_block(*p, "iron_bars", **props)
                else:
                    self.set_block(*p, material)
        self.features["overhead_pipes"] += 1

    def add_wall_vent(self, pos: tuple[int, int, int], facing: str):
        """Embed a STALKER_X256 recessed ventilation shaft (dropper facing into the room)."""
        self.set_if_solid_wall(*pos, "dropper", facing=facing, triggered="false")
        self.features["wall_vents"] += 1

    def add_wall_cable_drop(self, x: int, z: int, y_from: int, y_to: int, panel_y: int | None = None, panel_facing: str | None = None):
        """Embed a vertical black cable conduit (quartz_pillar) + optional Soviet breaker box (quartz_pillar_top)."""
        for y in range(min(y_from, y_to), max(y_from, y_to) + 1):
            self.set_if_solid_wall(x, y, z, "quartz_pillar", axis="y")
        if panel_y is not None and panel_facing is not None:
            axis = "x" if panel_facing in ("east", "west") else "z"
            self.set_if_solid_wall(x, panel_y, z, "quartz_pillar", axis=axis)
        self.features["cable_drops"] += 1

    def frame_doorway(
        self,
        *,
        wall_axis: str,  # 'x' (doorway sits in an X=const wall) or 'z' (sits in Z=const wall)
        wall_coord: int,
        span_min: int,
        span_max: int,
        y_floor: int,
        height: int = 3,
        frame_mat: str = "black_concrete",
        hazard_threshold: bool = False,
        threshold_mat: str = "chiseled_stone_bricks",
        lintel_mat: str = "redstone_ore",
    ):
        """Frame a doorway with dark steel jambs, reinforced header lintel, and floor threshold."""
        if wall_axis == "x":
            x = wall_coord
            for y in range(y_floor, y_floor + height + 1):
                self.set_if_solid_wall(x, y, span_min - 1, frame_mat)
                self.set_if_solid_wall(x, y, span_max + 1, frame_mat)
            for z in range(span_min, span_max + 1):
                self.set_if_solid_wall(x, y_floor + height, z, lintel_mat)
                self.set_block(x, y_floor - 1, z, "emerald_ore" if hazard_threshold else threshold_mat)
        else:
            z = wall_coord
            for y in range(y_floor, y_floor + height + 1):
                self.set_if_solid_wall(span_min - 1, y, z, frame_mat)
                self.set_if_solid_wall(span_max + 1, y, z, frame_mat)
            for x in range(span_min, span_max + 1):
                self.set_if_solid_wall(x, y_floor + height, z, lintel_mat)
                self.set_block(x, y_floor - 1, z, "emerald_ore" if hazard_threshold else threshold_mat)
        self.features["framed_doorways"] += 1

    def paint_floor_wear_path(
        self,
        cells: list[tuple[int, int]],
        y_floor: int,
        *,
        wear_mats: tuple[str, ...] = ("clay", "netherrack", "cobblestone"),
        chance: float = 0.68,
        salt: int = 99,
    ):
        """Add realistic foot-traffic / tire wear along main walking routes."""
        yf = y_floor - 1
        for x, z in cells:
            cur = self.name((x, yf, z))
            if cur in AIR or cur in ("minecraft:yellow_concrete", "minecraft:emerald_ore", "minecraft:orange_concrete"):
                continue
            h = det_hash(x, yf, z, salt)
            if h < chance:
                self.set_block(x, yf, z, wear_mats[int(h * 1000) % len(wear_mats)])
        self.features["wear_paths"] += 1

    def add_floor_drain_channel(self, cells: list[tuple[int, int]], y_floor: int):
        """Place recessed rusty industrial drain grates (orange_concrete) with dark trough underneath."""
        yf = y_floor - 1
        for x, z in cells:
            self.set_block(x, yf, z, "orange_concrete")
        self.features["floor_drains"] += 1

    def add_manhole(self, x: int, y_floor: int, z: int):
        """Place a cast-iron circular manhole cover flush on the floor (iron_trapdoor)."""
        if self.name((x, y_floor, z)) in AIR:
            self.set_block(x, y_floor, z, "iron_trapdoor", facing="north", half="bottom", open="false", powered="false", waterlogged="false")
            self.features["manholes"] += 1

    def add_wall_panel_bay(self, pos: tuple[int, int, int], facing: str, panel_type: str = "electric"):
        """Embed a Soviet control/radio/gauge panel into a wall."""
        mat_map = {
            "electric": "light_gray_glazed_terracotta",
            "radio": "orange_glazed_terracotta",
            "gauges": "white_glazed_terracotta",
            "tools": "crafting_table",
        }
        mat = mat_map[panel_type]
        if mat.endswith("glazed_terracotta"):
            self.set_if_solid_wall(*pos, mat, facing=facing)
        else:
            self.set_if_solid_wall(*pos, mat)
        self.features["wall_panels"] += 1


def commit_workbench(
    plan_builder,
    *,
    apply: bool = False,
    backup_prefix: str = "projecty-studio-",
    world_path: Path = WORLD_DEFAULT,
    template_path: Path = TEMPLATE_DEFAULT,
    backups_dir: Path = BACKUPS_DEFAULT,
    description: str = "",
):
    """Safely dry-run or apply a StudioWorkbench plan with exclusive session.lock, staging & SHA-256 backup."""
    import msvcrt

    lock_path = world_path / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(world_path)
            plan = plan_builder(view)
            try:
                journal = [
                    {
                        "pos": list(p),
                        "before": plan.view.block(p),
                        "after": b,
                        "before_entity": plan.view.entities.get(p),
                        "after_entity": plan.bes.get(p),
                    }
                    for p, b in sorted(plan.edits.items())
                ]
                geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
                halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
                for cx, cz in halo - geometry:
                    p = (cx * 16, 0, cz * 16)
                    plan.edits[p] = plan.view.block(p)
                    if p in plan.view.entities:
                        plan.bes[p] = plan.view.entities[p]

                # Verify exact NBT round-trip on every touched chunk
                for cx, cz in halo:
                    plan.view.root(cx * 16, cz * 16)
                    reg_path = Path(plan.view.originals[cx, cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

                backups_dir.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix="studio-stage-", dir=backups_dir) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage)
                    for raw in paths:
                        refresh_chunk_timestamps(
                            stage / Path(raw).name,
                            [c for c in changes if plan.view.originals[c][0] == raw],
                        )
                    summary = {
                        "world": str(world_path),
                        "description": description,
                        "applied": False,
                        "game_tested": False,
                        "cells_changed": len(journal),
                        "geometry_chunks": len(geometry),
                        "lighting_halo_chunks": len(halo - geometry),
                        "features": dict(plan.features),
                        "props_placed": len(plan.prop_log),
                        "props_removed": len(plan.removed_props),
                        "notes": plan.notes,
                    }
                    if not apply:
                        print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False))
                        return summary

                    original_hashes = world_hashes(world_path)
                    template_hashes = world_hashes(template_path) if template_path.exists() else None
                    backup = backups_dir / (backup_prefix + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                    backup.mkdir(parents=True, exist_ok=True)
                    originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                    summary.update(
                        backup=str(backup),
                        original_sha256={str(p): digest(p) for p in originals},
                        final_sha256={str(p): digest(stage / p.name) for p in originals},
                    )
                    for p, raw in originals.items():
                        assert p.read_bytes() == raw, f"Source region mutated during staging: {p}"
                        (backup / p.name).write_bytes(raw)
                        assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                    (backup / "block-journal.json.gz").write_bytes(
                        gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                    )
                    (backup / "props-log.json").write_text(
                        json.dumps({"placed": plan.prop_log, "removed": plan.removed_props}, indent=2, ensure_ascii=False),
                        encoding="utf-8",
                    )
                    report_path = backup / "report.json"
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                    replaced = []
                    try:
                        for p, raw in originals.items():
                            assert p.read_bytes() == raw
                        for p in originals:
                            fd, tmp_name = tempfile.mkstemp(prefix=".studio-", suffix=".tmp", dir=p.parent)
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

                        # Re-read and verify every modified block & BlockEntity
                        actual = WorldView(world_path)
                        for p, b in plan.edits.items():
                            assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                            assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                        for raw in paths:
                            data = Path(raw).read_bytes()
                            for key, allowed in changes.items():
                                if plan.view.originals[key][0] == raw:
                                    verify_changed(
                                        plan.view.roots[key],
                                        read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                        key,
                                        allowed,
                                        plan.edits,
                                        plan.bes,
                                    )
                        final_hashes = world_hashes(world_path)
                        changed_rel = {str(p.relative_to(world_path)) for p in originals}
                        assert final_hashes.keys() == original_hashes.keys()
                        assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                        if template_hashes is not None:
                            assert template_hashes == world_hashes(template_path), "Protected template changed!"
                        summary.update(
                            applied=True,
                            template_unchanged=True,
                            unchanged_world_files_verified=len(final_hashes) - len(changed_rel),
                        )
                        report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup / p.name, p)
                            assert p.read_bytes() == originals[p]
                        raise
                    print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False))
                    return summary
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
