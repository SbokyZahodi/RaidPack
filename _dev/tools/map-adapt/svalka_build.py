"""Rebuild the Svalka raid location: repair damaged builds, expand the small
structures, add props and lootable crates.

Dry-run by default.  The script works offline on ``saves/projecty-world``:
no Minecraft instance is started.  Every write is staged in a temporary
directory, verified chunk by chunk, backed up with SHA-256 and only then
swapped into the world under an exclusive ``session.lock``.

Content
--------
* the vehicle graveyard is rebuilt as recognisable armoured carriers (BTR)
  plus burnt wrecks; framed slopes are only used where a ramp is the correct
  shape, the broken decorative rings are removed;
* the storage tanks lose their dashed framed-block rim and gain a parapet,
  ladder, pipework and a valve station;
* the hangar, the market and the south junction are built out to a readable
  size;
* ZCraft decoration crates are placed as lootable props, because the raid
  loot system refills them on every raid start.

Usage:
    py -3.13 svalka_build.py --apply
"""

from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import os
import shutil
import struct
import tempfile
import time
import zlib
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

import dress_agroprom as base
import smooth_terrain as terrain
from nbtlib import get, get_list, read_nbt, set_value, write_nbt

INSTANCE = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft"
WORLD = INSTANCE / "saves/projecty-world"
BACKUPS = Path(__file__).resolve().parents[2] / "backups"
AIR = base.AIR
NATURAL = base.NATURAL

# ---------------------------------------------------------------- palette
CONCRETE = "minecraft:light_gray_concrete"
CONCRETE_MID = "minecraft:gray_concrete"
CONCRETE_DARK = "minecraft:black_concrete"
CHAR = "minecraft:black_concrete"
RUST = "minecraft:orange_terracotta"
RUST_DARK = "minecraft:brown_terracotta"
STEEL = "minecraft:iron_block"
BARS = "minecraft:iron_bars"
PANE = "minecraft:glass_pane"
BRICKS = "minecraft:nether_bricks"
BRICK_SLAB = "minecraft:nether_brick_slab"
CONCRETE_SLAB = "minecraft:smooth_stone_slab"
WOOD = "minecraft:spruce_planks"
WOOD_LOG = "minecraft:spruce_log"
HATCH = "minecraft:spruce_trapdoor"
LAMP = "minecraft:lantern"
CLOTH = "minecraft:light_gray_wool"
CLOTH_DARK = "minecraft:gray_wool"

# Material of the damaged builds.  Only these are removed when a footprint is
# cleared; natural ground, plants and unrelated structures stay untouched.
BROKEN = {
    "minecraft:blue_terracotta", "minecraft:magenta_terracotta",
    "minecraft:light_blue_terracotta", "minecraft:light_gray_terracotta",
    "minecraft:green_terracotta", "minecraft:yellow_terracotta",
    "minecraft:white_terracotta", "minecraft:cyan_terracotta",
    "minecraft:light_blue_wool", "minecraft:gray_wool", "minecraft:light_gray_wool",
    "minecraft:black_wool", "minecraft:white_wool", "minecraft:blue_wool",
    "minecraft:nether_bricks", "minecraft:nether_brick_slab",
    "minecraft:nether_brick_fence", "minecraft:nether_brick_stairs",
    "minecraft:redstone_block", "minecraft:emerald_block", "minecraft:gold_block",
    "minecraft:diamond_block", "minecraft:iron_ore", "minecraft:coal_ore",
    "minecraft:lapis_ore", "minecraft:emerald_ore", "minecraft:sponge",
    "minecraft:obsidian", "minecraft:quartz_block", "minecraft:chiseled_quartz_block",
    "minecraft:iron_bars", "minecraft:smooth_stone_slab", "minecraft:bricks",
    "minecraft:brick_slab", "minecraft:cobblestone", "minecraft:mossy_cobblestone",
    "minecraft:rail", "minecraft:powered_rail", "minecraft:detector_rail",
    "minecraft:magenta_carpet", "minecraft:cobweb", "minecraft:hay_block",
    "minecraft:chiseled_bookshelf",
    # market and stall material
    "minecraft:oak_planks", "minecraft:oak_slab", "minecraft:birch_planks",
    "minecraft:birch_slab", "minecraft:oak_fence", "minecraft:spruce_planks",
    "minecraft:spruce_slab", "minecraft:stone_brick_slab",
    "minecraft:stone_brick_stairs", "minecraft:glass", "minecraft:glass_pane",
    "minecraft:iron_block", "minecraft:lantern", "minecraft:smooth_stone",
    "minecraft:quartz_slab", "minecraft:red_terracotta", "minecraft:orange_terracotta",
    "minecraft:brown_terracotta", "minecraft:purple_terracotta",
    "minecraft:lime_terracotta", "minecraft:red_wool", "minecraft:brown_wool",
    "minecraft:pink_wool", "minecraft:yellow_wool", "minecraft:cyan_wool",
    # junk blocks the old build scattered over the ground
    "minecraft:bedrock", "minecraft:melon", "minecraft:red_mushroom_block",
    "minecraft:brown_mushroom_block", "minecraft:grass", "minecraft:fern",
    "minecraft:tall_grass", "minecraft:large_fern", "minecraft:dead_bush",
    "minecraft:poppy", "minecraft:dandelion", "minecraft:allium",
    "minecraft:torch", "minecraft:oak_sign", "minecraft:oak_wall_sign",
    "minecraft:oak_door", "minecraft:iron_door", "minecraft:oak_trapdoor",
    "minecraft:red_bed", "minecraft:water_cauldron", "minecraft:cauldron",
    "minecraft:anvil", "minecraft:crafting_table", "minecraft:furnace",
    "minecraft:chest", "minecraft:trapped_chest", "minecraft:dispenser",
    "minecraft:piston", "minecraft:lever", "minecraft:stone_button",
    "minecraft:tripwire", "minecraft:redstone_torch",
    "minecraft:redstone_wall_torch", "minecraft:bubble_column",
    # nether material the old build used as scrap
    "minecraft:soul_sand", "minecraft:netherrack", "minecraft:magma_block",
    "minecraft:glowstone", "minecraft:nether_quartz_ore", "minecraft:basalt",
    "minecraft:blackstone", "minecraft:quartz_ore", "minecraft:lodestone",
}


def state(name, **properties):
    return base.state(name, **properties)


def framed_state(block, facing, slope_type, *, solid=True, yslope="false"):
    properties = {
        "facing": facing, "glowing": "false", "propagates_skylight": "false",
        "solid": "true" if solid else "false", "waterlogged": "false",
    }
    if block in ("framedblocks:framed_slope", "framedblocks:framed_corner_slope",
                 "framedblocks:framed_inner_corner_slope"):
        properties["type"] = slope_type
        properties["yslope"] = yslope
    return {"Name": (8, block),
            "Properties": (10, {k: (8, v) for k, v in properties.items()})}


def framed_entity(x, y, z, camo):
    entity = terrain.framed_be(x, y, z, camo)
    entity["updated"] = (1, 3)
    return entity


# ------------------------------------------------------------------- view
class SvalkaView(base.WorldView):
    """World view bound to the Svalka raid polygon of the working world."""

    def __init__(self, world):
        self.world = Path(world)
        self.regions = {}
        self.roots = {}
        self.originals = {}
        self.sections = {}
        self.entities = {}
        self.surfaces = {}
        self.zones = json.loads((self.world / "project_y_zones.json").read_text(encoding="utf-8"))
        self.boundary = next(o for o in self.zones["objects"] if o["id"] == "svalka_boundary")
        self.exclusions = [o for o in self.zones["objects"]
                           if o.get("kind") == "region" and o["id"] != "svalka_boundary"]
        self.keep_clear = [o for o in self.zones["objects"]
                           if o.get("kind") == "point" and "_spawn_" in o["id"]]
        self.poi = {o["id"]: o["position"] for o in self.zones["objects"]
                    if o["id"].startswith("svalka_poi_")}

    def allowed(self, x, z):
        if not base.inside(x + .5, z + .5, self.boundary["points"]):
            return False
        for o in self.exclusions:
            lo, hi = o.get("min"), o.get("max")
            if not lo:
                continue
            if lo["x"] - 4 <= x <= hi["x"] + 4 and lo["z"] - 4 <= z <= hi["z"] + 4:
                return False
        for o in self.keep_clear:
            p = o["position"]
            if abs(x - p["x"]) <= 6 and abs(z - p["z"]) <= 6:
                return False
        return True


class SvalkaPlan(base.Plan):
    """Build plan bound to the Svalka boundary."""

    def __init__(self, view):
        super().__init__(view)
        self.built = []

    # -- primitives ----------------------------------------------------
    def put(self, pos, block, entity=None):
        if not self.view.allowed(pos[0], pos[2]):
            raise ValueError(f"Outside the Svalka boundary: {pos}")
        self.edits[pos] = block
        if entity is not None:
            self.bes[pos] = entity
        else:
            self.bes.pop(pos, None)

    def ground_of(self, x, z):
        """Y of the highest natural block of a column, ignoring build debris."""
        y, _ = self.view.surface(x, z)
        while y > -60:
            name = get(self.view.block((x, y, z)), "Name")
            if name in NATURAL:
                return y
            y -= 1
        raise ValueError(f"No natural ground under ({x},{z})")

    def column_debris(self, x, z):
        """Blocks above the natural ground of a column and their names."""
        top = self.ground_of(x, z)
        ceiling = self.view.surface(x, z)[0]
        debris = []
        for y in range(top + 1, ceiling + 1):
            name = get(self.view.block((x, y, z)), "Name")
            if name in AIR:
                continue
            debris.append((y, name))
        return top, debris

    def clear_column(self, x, z):
        """Remove build material above the natural ground of one column."""
        top, debris = self.column_debris(x, z)
        for y, name in debris:
            path = name.split(":", 1)[-1]
            if path.endswith(("log", "wood", "leaves")):
                raise ValueError(f"Refusing to clear a tree at {(x, y, z)}")
            if not name.startswith("framedblocks:") and name not in BROKEN:
                raise ValueError(f"Unexpected material {name} at {(x, y, z)}")
            self.put((x, y, z), state("air"))
        return top

    def clear_rect(self, x0, z0, x1, z1):
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                self.clear_column(x, z)

    def site_at(self, x0, z0, width, depth, tolerance=1, candidates=None):
        """Use a fixed rectangle if the ground is flat enough."""
        for cx, cz in (candidates or [(x0, z0)]):
            cells = [(cx + i, cz + j) for i in range(width) for j in range(depth)]
            if not all(self.view.allowed(x, z) for x, z in cells):
                continue
            tops = []
            ok = True
            for x, z in cells:
                try:
                    top = self.ground_of(x, z)
                except ValueError:
                    ok = False
                    break
                _, debris = self.column_debris(x, z)
                for y, name in debris:
                    path = name.split(":", 1)[-1]
                    if path.endswith(("log", "wood", "leaves")):
                        ok = False
                        break
                    if not name.startswith("framedblocks:") and name not in BROKEN:
                        ok = False
                        break
                if not ok:
                    break
                tops.append(top)
            if not ok:
                continue
            if max(tops) - min(tops) > tolerance:
                continue
            self.clear_rect(cx, cz, cx + width - 1, cz + depth - 1)
            return {"x": cx, "z": cz, "y": max(tops), "low": min(tops),
                    "width": width, "depth": depth}
        raise ValueError(f"No usable rectangle {width}x{depth} at ({x0},{z0})")

    def site(self, cx, cz, width, depth, search=26, tolerance=1, allow_clear=True):
        """Find a near-flat rectangle of natural ground close to a point."""
        best = None
        for dx in range(-search, search + 1, 1):
            for dz in range(-search, search + 1, 1):
                x0, z0 = cx + dx, cz + dz
                cells = [(x0 + i, z0 + j) for i in range(width) for j in range(depth)]
                if not all(self.view.allowed(x, z) for x, z in cells):
                    continue
                tops = []
                ok = True
                for x, z in cells:
                    try:
                        top = self.ground_of(x, z)
                    except ValueError:
                        ok = False
                        break
                    _, debris = self.column_debris(x, z)
                    for y, name in debris:
                        path = name.split(":", 1)[-1]
                        if path.endswith(("log", "wood", "leaves")):
                            ok = False
                            break
                        if not name.startswith("framedblocks:") and name not in BROKEN:
                            ok = False
                            break
                    if not ok:
                        break
                    tops.append(top)
                if not ok:
                    continue
                spread = max(tops) - min(tops)
                if spread > tolerance:
                    continue
                distance = abs(dx) + abs(dz)
                score = (distance, spread)
                if best is None or score < best[0]:
                    best = (score, x0, z0, max(tops), min(tops))
        if best is None:
            raise ValueError(f"No flat site of {width}x{depth} near ({cx},{cz})")
        _, x0, z0, top, low = best
        if allow_clear:
            self.clear_rect(x0, z0, x0 + width - 1, z0 + depth - 1)
        return {"x": x0, "z": z0, "y": top, "low": low,
                "width": width, "depth": depth}

    def decor(self, name, pos, facing="north"):
        below = get(self.view.block((pos[0], pos[1] - 1, pos[2])), "Name")
        if below in AIR:
            raise ValueError(f"Unsupported prop {name} at {pos}")
        super().decor(name, pos, facing)

    # -- vehicle -------------------------------------------------------
    def btr(self, x, z, facing, wrecked=False):
        """Armoured personnel carrier.

        Local frame: ``u`` runs from the nose (0) to the tail (10) along
        ``facing``; ``v`` is the lateral axis and is centred on the hull.
        The glacis and the rear step are real framed slopes, three axles
        carry the body and the turret sits over the front of the cabin.
        """
        axis = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}[facing]
        side = (-axis[1], axis[0])

        def at(u, v):
            return (x + axis[0] * u + side[0] * v,
                    z + axis[1] * u + side[1] * v)

        width = {u: 6 for u in range(11)}
        width[0] = 4
        width[10] = 4
        deck = {0: 1, 1: 2, 2: 3, 3: 3, 4: 3, 5: 3, 6: 2, 7: 2, 8: 2, 9: 2, 10: 2}
        if wrecked:
            deck = {0: 1, 1: 1, 2: 2, 3: 2, 4: 2, 5: 2, 6: 1, 7: 1, 8: 1, 9: 1, 10: 1}
        hull = CHAR if wrecked else CONCRETE
        hull_mid = CONCRETE_DARK if wrecked else CONCRETE_MID
        rust = RUST_DARK if wrecked else RUST

        def span(u):
            half = width[u] // 2
            return -half, -half + width[u] - 1

        levels = min(self.ground_of(*at(u, 0)) for u in range(11))
        for u in (1, 4, 8):
            sides = (-3, 2) if not wrecked else ((-3,) if u != 4 else ())
            for v in sides:
                px, pz = at(u, v)
                self.put((px, levels, pz), state(CONCRETE_DARK))
        floor = levels + 1
        for u in range(11):
            v0, v1 = span(u)
            for v in range(v0, v1 + 1):
                px, pz = at(u, v)
                for h in range(floor, floor + deck[u]):
                    top = h == floor + deck[u] - 1
                    self.put((px, h, pz), state(hull if top else hull_mid))
        # glacis: the raised station becomes a slope facing the low side
        for high_u, low_u in ((1, 0), (2, 1)):
            if deck[high_u] - deck[low_u] != 1:
                continue
            v0, v1 = span(high_u)
            for v in range(v0, v1 + 1):
                qx, qz = at(high_u, v)
                y = floor + deck[high_u] - 1
                self.put((qx, y, qz),
                         framed_state("framedblocks:framed_slope", facing, "bottom"),
                         framed_entity(qx, y, qz, hull_mid))
        # rear step down to the engine deck
        for high_u, low_u in ((5, 6),):
            if deck[high_u] - deck[low_u] != 1:
                continue
            v0, v1 = span(high_u)
            for v in range(v0, v1 + 1):
                qx, qz = at(high_u, v)
                y = floor + deck[high_u] - 1
                self.put((qx, y, qz),
                         framed_state("framedblocks:framed_slope", facing, "bottom"),
                         framed_entity(qx, y, qz, hull_mid))
        # wear on the flanks
        for u in range(1, 10):
            if width[u] != 6:
                continue
            for v in (-3, 2):
                if (u * 7 + v * 5) % 4:
                    continue
                px, pz = at(u, v)
                self.put((px, floor + deck[u] - 1, pz), state(rust))
        if not wrecked:
            for v in (0, 1):
                px, pz = at(2, v)
                self.put((px, floor + deck[2] - 1, pz), state(BARS))
            for v in (-1, 2):
                px, pz = at(1, v)
                self.put((px, floor + deck[1] - 1, pz), state(LAMP))
            for u in (3, 4):
                for v in (-1, 0, 1):
                    px, pz = at(u, v)
                    self.put((px, floor + deck[u], pz), state(hull))
            px, pz = at(3, 0)
            self.put((px, floor + deck[3] + 1, pz), state(STEEL))
            px, pz = at(5, 0)
            self.put((px, floor + deck[5], pz), state(STEEL))
            px, pz = at(5, 0)
            self.put((px, floor + deck[5] + 1, pz), state(STEEL))
            px, pz = at(7, 0)
            self.put((px, floor + deck[7] - 1, pz),
                     state(HATCH, facing="north", half="top", open="false",
                           powered="false", waterlogged="false"))
            px, pz = at(8, -1)
            self.put((px, floor + deck[8] - 1, pz), state(WOOD))
            self.put((px, floor + deck[8], pz), state(WOOD_LOG, axis="y"))
        else:
            for u in (3, 4):
                for v in (-1, 0, 1):
                    px, pz = at(u, v)
                    self.put((px, floor + deck[u] - 1, pz), state("air"))
            px, pz = at(2, 0)
            self.put((px, floor + deck[2] - 1, pz), state(STEEL))
        info = {"x": x, "z": z, "facing": facing, "wrecked": wrecked,
                "base_y": levels, "roof_y": floor + max(deck.values())}
        self.built.append(info)
        return info


# ------------------------------------------------------------------- loot
def place_loot(plan, structures):
    """Lootable ZCraft crates and readable props next to every structure."""
    import svalka_content as content
    placed = []

    def crate(kind, x, z, floor_y=None, facing="north"):
        for dx, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1), (2, 0), (-2, 0)):
            px, pz = x + dx, z + dz
            if not plan.view.allowed(px, pz):
                continue
            try:
                if floor_y is None:
                    top = plan.clear_column(px, pz)
                    y = top + 1
                else:
                    y = floor_y + 1
                plan.put((px, y, pz), state("air"))
                if get(plan.current((px, y, pz)), "Name") not in AIR:
                    continue
                plan.decor(content.CRATE[kind], (px, y, pz), facing)
            except ValueError:
                continue
            placed.append({"kind": kind, "pos": [px, y, pz], "facing": facing})
            return True
        return False

    def prop(name, x, z, floor_y=None, facing="north"):
        for dx, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1), (2, 0), (-2, 0)):
            px, pz = x + dx, z + dz
            if not plan.view.allowed(px, pz):
                continue
            try:
                if floor_y is None:
                    top = plan.clear_column(px, pz)
                    y = top + 1
                else:
                    y = floor_y + 1
                plan.put((px, y, pz), state("air"))
                if get(plan.current((px, y, pz)), "Name") not in AIR:
                    continue
                plan.decor(name, (px, y, pz), facing)
            except ValueError:
                continue
            placed.append({"prop": name, "pos": [px, y, pz], "facing": facing})
            return True
        return False

    for info in structures:
        kind = info.get("kind")
        if kind == "hangar":
            x, y, z = info["x"], info["y"], info["z"]
            crate("tool", x + 14, z + 3, y)
            crate("ammo", x + 16, z + 3, y)
            crate("generic", x + 18, z + 3, y)
            crate("safe", x + 24, z + 3, y)
            crate("documents", x + 25, z + 15, y)
            crate("medical", x + 14, z + 15, y)
            prop("sfz_luntai", x + 19, z + 13, y)
            prop("sfz_luntai", x + 20, z + 13, y)
            prop("sfz_jinshuqiang", x + 21, z + 13, y)
            prop("sfz_youtong", x + 22, z + 13, y)
            prop("sfz_daoxiadehongdengzi", x + 23, z + 13, y)
            prop("sfz_laji", x + 8, z + 16, y)
            prop("sfz_lajidai", x + 9, z + 16, y)
            prop("sfz_biaozhi", x + 12, z + 17, y)
        elif kind == "market":
            x, y, z = info["x"], info["z"], info["y"]
            crate("generic", x + 1, z + 20, y)
            crate("food", x + 9, z + 20, y)
            crate("documents", x + 17, z + 20, y)
            crate("backpack", x + 25, z + 20, y)
            crate("suitcase", x + 31, z + 20, y)
            crate("ammo", x + 3, z + 17, y)
            crate("tool", x + 20, z + 17, y)
            prop("sfz_zhuozi", x + 6, z + 17, y)
            prop("sfz_huojia", x + 13, z + 17, y)
            prop("sfz_dengshanbao", x + 27, z + 17, y)
            prop("sfz_gouhuo", x + 23, z + 10, y)
            prop("sfz_luntai", x + 30, z + 8, y)
        elif kind == "scrap":
            x, y, z = info["x"], info["z"], info["y"]
            crate("ammo", x + 1, z + 1, y)
            crate("tool", x + 19, z + 1, y)
            crate("generic", x + 8, z + 11, y)
            crate("medical", x + 18, z + 11, y)
            crate("safe", x + 20, z + 8, y)
            prop("sfz_luntai", x + 2, z + 11, y)
            prop("sfz_jinshuqiang", x + 20, z + 11, y)
            prop("sfz_laji", x + 11, z + 1, y)
            prop("sfz_lajidai", x + 12, z + 1, y)
        elif kind == "junction":
            x, y, z = info["x"], info["z"], info["y"]
            crate("generic", x + 9, z + 1, y)
            crate("ammo", x + 10, z + 3, y)
            crate("tool", x + 1, z + 6, y)
            prop("sfz_biaozhi", x + 1, z + 1, y)
            prop("sfz_laji", x + 2, z + 4, y)
            prop("sfz_youtong", x + 11, z + 6, y)
    # loose crates and tyres next to the vehicle graveyard
    for info in structures:
        if info.get("kind") != "vehicles":
            continue
        for index, car in enumerate(info.get("cars", [])):
            x, z = car["x"], car["z"]
            crate("generic" if index % 2 else "ammo", x + 3, z - 4)
            crate("tool" if index % 2 else "generic", x + 13, z + 4)
            prop("sfz_luntai", x + 12, z + 1)
    return placed


# ------------------------------------------------------------------ staging
def stage_regions(plan):
    """Write the planned edits into staged region files and verify them."""
    changes = defaultdict(set)
    for pos in plan.edits:
        changes[pos[0] // 16, pos[2] // 16].add(pos)
    roots = {}
    for chunk, positions in changes.items():
        root = roots[chunk] = copy.deepcopy(plan.view.root(chunk[0] * 16, chunk[1] * 16))
        for sec in get_list(root, "sections"):
            sy = (get(sec, "Y") + 128) % 256 - 128
            edits = [p for p in positions if p[1] // 16 == sy]
            if not edits:
                continue
            bs = get(sec, "block_states")
            pal = get_list(bs, "palette")
            ids = (terrain.unpack(get(bs, "data"), terrain.bits_for(len(pal)))
                   if get(bs, "data") else [0] * 4096)
            for x, y, z in sorted(edits):
                block = plan.edits[x, y, z]
                if block not in pal:
                    pal.append(copy.deepcopy(block))
                ids[(y & 15) * 256 + (z & 15) * 16 + (x & 15)] = pal.index(block)
            set_value(bs, "data", 12, terrain.pack(ids, terrain.bits_for(len(pal))))
        entities = [be for be in get_list(root, "block_entities")
                    if tuple(get(be, k) for k in ("x", "y", "z")) not in changes[chunk]]
        entities.extend(copy.deepcopy(plan.bes[p]) for p in sorted(changes[chunk])
                        if p in plan.bes)
        set_value(root, "block_entities", 9, (10, entities))
        root.pop("Heightmaps", None)
        set_value(root, "isLightOn", 1, 0)
        for sec in get_list(root, "sections"):
            sec.pop("BlockLight", None)
            sec.pop("SkyLight", None)

    result = {}
    for path in sorted({Path(plan.view.originals[k][0]) for k in changes}):
        data = bytearray(plan.view.regions[path])
        for chunk in sorted(k for k in changes if Path(plan.view.originals[k][0]) == path):
            index = terrain.chunk_index(*chunk)
            old_entry = terrain.read_chunk_from_region(bytes(data), *chunk)
            root_name, before = read_nbt(old_entry[0])
            assert write_nbt(root_name, before) == old_entry[0], "NBT is not lossless"
            payload = zlib.compress(write_nbt(root_name, roots[chunk]), 6)
            blob = struct.pack(">I", len(payload) + 1) + b"\x02" + payload
            old_offset = int.from_bytes(data[index * 4:index * 4 + 3], "big")
            old_sectors = data[index * 4 + 3]
            needed = (len(blob) + 4095) // 4096
            if needed <= old_sectors:
                offset, count = old_offset, old_sectors
            else:
                assert len(data) % 4096 == 0
                offset, count = len(data) // 4096, needed
                data.extend(b"\x00" * (count * 4096))
            assert count <= 255 and offset < 2 ** 24
            data[offset * 4096:(offset + count) * 4096] = blob.ljust(count * 4096, b"\x00")
            data[index * 4:index * 4 + 4] = (offset << 8 | count).to_bytes(4, "big")
            data[4096 + index * 4:4100 + index * 4] = int(time.time()).to_bytes(4, "big")
        final = result[path] = bytes(data)
        rx, rz = map(int, path.name.split(".")[1:3])
        for i in range(1024):
            chunk = rx * 32 + (i & 31), rz * 32 + (i >> 5)
            a = terrain.read_chunk_from_region(plan.view.regions[path], *chunk)
            b = terrain.read_chunk_from_region(final, *chunk)
            if chunk in changes:
                verify_chunk(read_nbt(a[0])[1], read_nbt(b[0])[1], chunk, changes[chunk], plan)
            else:
                assert (a is None) == (b is None)
                if a:
                    assert a[1] == b[1], ("Untouched chunk bytes changed", chunk)
    return result, changes


def verify_chunk(before, after, chunk, positions, plan):
    ignored = {"sections", "block_entities", "Heightmaps", "isLightOn"}
    assert {k: v for k, v in before.items() if k not in ignored} == {
        k: v for k, v in after.items() if k not in ignored}, "Chunk metadata changed"
    old_sections = {get(s, "Y"): s for s in get_list(before, "sections")}
    new_sections = {get(s, "Y"): s for s in get_list(after, "sections")}
    assert old_sections.keys() == new_sections.keys()
    for sy, a in old_sections.items():
        b = new_sections[sy]
        skip = {"block_states", "BlockLight", "SkyLight"}
        assert {k: v for k, v in a.items() if k not in skip} == {
            k: v for k, v in b.items() if k not in skip}, "Section metadata changed"
        old, new = get(a, "block_states"), get(b, "block_states")
        if old == new:
            continue
        ap, bp = get_list(old, "palette"), get_list(new, "palette")
        ai = (terrain.unpack(get(old, "data"), terrain.bits_for(len(ap)))
              if get(old, "data") else [0] * 4096)
        bi = (terrain.unpack(get(new, "data"), terrain.bits_for(len(bp)))
              if get(new, "data") else [0] * 4096)
        signed_y = (sy + 128) % 256 - 128
        for i in range(4096):
            pos = (chunk[0] * 16 + (i & 15), signed_y * 16 + (i >> 8),
                   chunk[1] * 16 + ((i >> 4) & 15))
            expected = plan.edits[pos] if pos in positions else ap[ai[i]]
            assert bp[bi[i]] == expected, ("Unexpected block", pos)
    existing = {tuple(get(be, k) for k in ("x", "y", "z")): be
                for be in get_list(before, "block_entities")}
    added = {p: plan.bes[p] for p in sorted(positions) if p in plan.bes}
    after_entities = {tuple(get(be, k) for k in ("x", "y", "z")): be
                      for be in get_list(after, "block_entities")}
    for pos, entity in existing.items():
        if pos in positions:
            continue
        assert after_entities.get(pos) == entity, ("Block entity changed", pos)
    for pos, entity in added.items():
        assert after_entities.get(pos) == entity, ("Block entity not written", pos)
    for pos in positions:
        if pos not in added:
            assert pos not in after_entities, ("Stale block entity", pos)


# ------------------------------------------------------------------ driver
def digest(path):
    with open(path, "rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(apply=False):
    import msvcrt
    import svalka_content as content
    with (WORLD / "session.lock").open("r+b") as lock:
        locked = False
        for attempt in range(10):
            try:
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                locked = True
                break
            except PermissionError:
                import time as _time
                _time.sleep(1)
        if not locked:
            raise RuntimeError("Another process holds the world session lock")
        try:
            view = SvalkaView(WORLD)
            plan = SvalkaPlan(view)
            poi = view.poi
            structures = []

            vehicles = content.build_vehicle_graveyard(plan, poi["svalka_poi_vehicles"])
            structures.append({"kind": "vehicles", "cars": vehicles})
            print("VEHICLES", json.dumps(vehicles, ensure_ascii=False), flush=True)

            tanks = content.build_tanks(plan, [(-4055, 2061), (-4030, 2061)])
            structures.append({"kind": "tanks", "tanks": tanks})
            print("TANKS", json.dumps(tanks, ensure_ascii=False), flush=True)

            hangar = content.build_hangar(plan, (poi["svalka_poi_hangar"]["x"],
                                                 poi["svalka_poi_hangar"]["z"]))
            structures.append(hangar)
            print("HANGAR", json.dumps(hangar, ensure_ascii=False), flush=True)

            market = content.build_market(plan, (poi["svalka_poi_camp"]["x"],
                                                 poi["svalka_poi_camp"]["z"]))
            structures.append(market)
            print("MARKET", json.dumps(market, ensure_ascii=False), flush=True)

            scrap = content.build_scrap_yard(plan, (poi["svalka_poi_scrap"]["x"],
                                                    poi["svalka_poi_scrap"]["z"]))
            structures.append(scrap)
            print("SCRAP", json.dumps(scrap, ensure_ascii=False), flush=True)

            junction = content.build_junction(plan, (poi["svalka_poi_junction"]["x"],
                                                      poi["svalka_poi_junction"]["z"]))
            structures.append(junction)
            print("JUNCTION", json.dumps(junction, ensure_ascii=False), flush=True)

            loot = place_loot(plan, structures)
            print("LOOT", len(loot), flush=True)

            summary = {
                "world": str(WORLD),
                "applied": False,
                "game_tested": False,
                "block_cells": len(plan.edits),
                "block_entities": len(plan.bes),
                "zcraft_anchors": len(plan.anchors),
                "zcraft_palette": dict(Counter(a["id"] for a in plan.anchors)),
                "structures": structures,
                "loot": loot,
                "blocks": dict(Counter(get(block, "Name") for block in plan.edits.values())),
            }
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-stage-", dir=BACKUPS) as temp:
                staged, changed = stage_regions(plan)
                print("STAGED", len(staged), "region files,", len(changed), "chunks", flush=True)
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(
                        {k: v for k, v in summary.items() if k not in ("loot", "structures")},
                        ensure_ascii=False), flush=True)
                    return summary
                stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                backup = BACKUPS / ("svalka-build-" + stamp)
                backup.mkdir()
                hashes = {str(p): digest(p) for p in WORLD.rglob("*")
                          if p.is_file() and p.name != "session.lock"}
                for path in staged:
                    source = Path(path)
                    target = backup / "region" / source.name
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == hashes[str(path)]
                journal = [{"pos": list(p),
                            "before": view.block(p),
                            "after": b,
                            "before_entity": view.entities.get(p),
                            "after_entity": plan.bes.get(p)}
                           for p, b in sorted(plan.edits.items())]
                (backup / "block-journal.json.gz").write_bytes(gzip.compress(
                    json.dumps(journal, ensure_ascii=False).encode("utf-8")))
                summary.update(backup=str(backup),
                               original_sha256={str(p): hashes[str(p)] for p in sorted(staged)},
                               staged_sha256={str(p): hashlib.sha256(staged[p]).hexdigest()
                                              for p in sorted(staged)})
                (backup / "report.json").write_text(
                    json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
                replaced = []
                try:
                    for path in sorted(staged):
                        assert digest(Path(path)) == hashes[str(path)], "World changed during staging"
                        # the staged bytes are the new world content; the backup
                        # keeps the previous state for the rollback
                        staged_bytes = staged[path]
                        new_dir = backup / "region-new"
                        new_dir.mkdir(parents=True, exist_ok=True)
                        (new_dir / Path(path).name).write_bytes(staged_bytes)
                        # the backup lives on another drive, so stage the swap
                        # inside the world folder and replace atomically there
                        handle, temp = tempfile.mkstemp(prefix=".svalka-",
                                                         suffix=".mca.tmp",
                                                         dir=Path(path).parent)
                        os.close(handle)
                        with open(temp, "wb") as stream:
                            stream.write(staged_bytes)
                            stream.flush()
                            os.fsync(stream.fileno())
                        assert digest(temp) == summary["staged_sha256"][str(path)]
                        os.replace(temp, path)
                        replaced.append(path)
                    final = {str(p): digest(p) for p in WORLD.rglob("*")
                             if p.is_file() and p.name != "session.lock"}
                    assert final.keys() == hashes.keys(), "Unexpected added/removed world files"
                    assert all(final[str(p)] == sha for p, sha in hashes.items()
                               if p not in {str(q) for q in staged})
                    assert all(final[str(p)] == summary["staged_sha256"][str(p)]
                               for p in staged)
                    # re-read the world and confirm the planned cells are there
                    keys = sorted({(pos[0] // 16, pos[2] // 16) for pos in plan.edits})
                    check, _, _ = terrain.load_chunks(
                        str(WORLD), keys[0][0] * 16, keys[-1][0] * 16,
                        keys[0][1] * 16, keys[-1][1] * 16)
                    for (cx, cz), root in check.items():
                        for section in get_list(root, "sections"):
                            sy = (get(section, "Y") + 128) % 256 - 128
                            block_states = get(section, "block_states")
                            if not block_states:
                                continue
                            palette = get_list(block_states, "palette")
                            data = get(block_states, "data")
                            ids = (terrain.unpack(data, terrain.bits_for(len(palette)))
                                   if data is not None else [0] * 4096)
                            for pos, block in plan.edits.items():
                                if pos[0] // 16 != cx or pos[2] // 16 != cz:
                                    continue
                                if pos[1] // 16 != sy:
                                    continue
                                index = ((pos[1] & 15) * 256 + (pos[2] & 15) * 16
                                         + (pos[0] & 15))
                                assert palette[ids[index]] == block, ("Written block mismatch", pos)
                    summary["applied"] = True
                    summary["unchanged_world_files_verified"] = len(hashes) - len(staged)
                    (backup / "report.json").write_text(
                        json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
                except BaseException:
                    for path in replaced:
                        shutil.copy2(backup / "region" / Path(path).name, path)
                        assert digest(path) == hashes[str(path)]
                    raise
                print("APPLIED_AND_VERIFIED", json.dumps(
                    {k: v for k, v in summary.items()
                     if k not in ("loot", "structures", "original_sha256", "staged_sha256")},
                    ensure_ascii=False), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--world", default=str(WORLD),
                        help="world folder to work on (default: the working world)")
    args = parser.parse_args()
    globals()["WORLD"] = Path(args.world)
    run(args.apply)
