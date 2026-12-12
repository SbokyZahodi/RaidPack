"""High-quality visual overhaul of Agroprom open areas in saves/projecty-world.

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock,
staged MCA files, SHA-256 backup + block journal + template integrity check.
Never modifies the protected character template or any game zones.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
import copy
from datetime import datetime, timezone
import gzip
import hashlib
import json
import math
import os
from pathlib import Path
import random
import shutil
import subprocess
import sys
import tempfile
import zipfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_ADAPT, MAP_STUDIO):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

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
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
BACKUPS_DEFAULT = REPO_ROOT / "_dev/backups"
FRAME = "framedblocks:framed_collapsible_block"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern",
    "minecraft:large_fern", "minecraft:dead_bush", "minecraft:dandelion",
    "minecraft:poppy", "minecraft:oxeye_daisy", "minecraft:cornflower",
    "minecraft:azure_bluet", "minecraft:vine", "minecraft:sugar_cane",
    "minecraft:lily_pad", "minecraft:seagrass", "minecraft:tall_seagrass",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:podzol", "minecraft:moss_block", "minecraft:rooted_dirt",
    "minecraft:mud", "minecraft:packed_mud", "minecraft:gravel", "minecraft:sand",
}
ROAD_BLOCKS = {
    "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:stone",
}
FORBIDDEN_LIGHT_BLOCKS = {
    "minecraft:sea_lantern", "minecraft:glowstone", "minecraft:torch",
    "minecraft:wall_torch", "minecraft:lantern", "minecraft:soul_lantern",
    "minecraft:shroomlight", "minecraft:jack_o_lantern", "minecraft:ochre_froglight",
    "minecraft:verdant_froglight", "minecraft:pearlescent_froglight", "minecraft:light",
}
FORBIDDEN_VANILLA_BLOCKS = {
    "minecraft:coal_block", "minecraft:barrel",
    "minecraft:spruce_door", "minecraft:birch_door", "minecraft:jungle_door",
    "minecraft:acacia_door", "minecraft:dark_oak_door",
}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def fbm2(x: float, z: float, seed: float = 0.0) -> float:
    v1 = math.sin(x * 0.075 + seed + math.cos(z * 0.062 - seed) * 1.4)
    v2 = 0.5 * math.cos(z * 0.145 - x * 0.095 + seed * 1.7)
    v3 = 0.25 * math.sin((x + z) * 0.24 - seed * 0.6)
    return (v1 + v2 + v3) / 1.75


def polyline_dist(x: float, z: float, pts: list[tuple[float, float]]) -> float:
    best = 1e9
    for (ax, az), (bx, bz) in zip(pts, pts[1:]):
        dx, dz = bx - ax, bz - az
        l2 = dx * dx + dz * dz
        if l2 < 1e-6:
            d = math.hypot(x - ax, z - az)
        else:
            t = max(0.0, min(1.0, ((x - ax) * dx + (z - az) * dz) / l2))
            d = math.hypot(x - (ax + t * dx), z - (az + t * dz))
        if d < best:
            best = d
    return best


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


class AgropromOpenPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.sites_summary: dict[str, dict] = {}
        self.reserved_circles: list[tuple[float, float, float]] = []
        self.jar = zipfile.ZipFile(INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar")
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

        self.boundary_pts = self.view.boundary["points"]
        self.xmin = min(p["x"] for p in self.boundary_pts)
        self.xmax = max(p["x"] for p in self.boundary_pts)
        self.zmin = min(p["z"] for p in self.boundary_pts)
        self.zmax = max(p["z"] for p in self.boundary_pts)

        self.spawns = [o["position"] for o in self.view.zones["objects"] if o.get("kind") == "point" and o.get("type") == "spawn"]
        self.excl_regions = [o for o in self.view.zones["objects"] if o.get("kind") == "region" and o["id"] != "raid_boundary"]
        self.static_anoms = self._load_static_anomalies()

        # Caches populated during fast single-pass scan of Agroprom
        self.surf: dict[tuple[int, int], tuple[int, str, str]] = {}  # (x,z) -> (y, raw_name, eff_camo_name)
        self.has_tree_col: set[tuple[int, int]] = set()
        self.has_struct_col: set[tuple[int, int]] = set()
        self.road_cols: set[tuple[int, int]] = set()
        self.water_cols: set[tuple[int, int]] = set()
        self.be_template: dict | None = None
        self._scan_agroprom()

    def _load_static_anomalies(self) -> list[tuple[int, int, int, int]]:
        boxes = []
        p = self.view.world / "data/project_y_anomaly_placements.dat"
        if not p.exists():
            return boxes
        root = read_nbt(gzip.decompress(p.read_bytes()))[1]
        for a in get_list(get(root, "data"), "anomalies"):
            lo, hi = get(a, "min"), get(a, "max")
            boxes.append((get(lo, "x"), get(hi, "x"), get(lo, "z"), get(hi, "z")))
        return boxes

    def _scan_agroprom(self):
        for cx in range(self.xmin // 16, self.xmax // 16 + 1):
            for cz in range(self.zmin // 16, self.zmax // 16 + 1):
                # Quick chunk-box reject against boundary
                if cx * 16 + 15 < self.xmin or cx * 16 > self.xmax or cz * 16 + 15 < self.zmin or cz * 16 > self.zmax:
                    continue
                try:
                    root = self.view.root(cx * 16, cz * 16)
                except ValueError:
                    continue
                bes = {(get(b, "x"), get(b, "y"), get(b, "z")): b for b in get_list(root, "block_entities")}
                if self.be_template is None:
                    for b in bes.values():
                        if get(b, "id") == FRAME and get(b, "face") == 1 and "camo" in b:
                            self.be_template = copy.deepcopy(b)
                            break
                tops = {}
                for sec in sorted(get_list(root, "sections"), key=lambda s: (get(s, "Y") + 128) % 256 - 128, reverse=True):
                    sy = (get(sec, "Y") + 128) % 256 - 128
                    if sy < 3 or sy > 8:
                        continue
                    bs = get(sec, "block_states")
                    if not bs:
                        continue
                    pal = get_list(bs, "palette")
                    names = [get(v, "Name") for v in pal]
                    if all(n in AIR for n in names):
                        continue
                    raw = get(bs, "data")
                    ids = terrain.unpack(raw, terrain.bits_for(len(pal))) if raw else [0] * 4096
                    for i in range(4095, -1, -1):
                        n = names[ids[i]]
                        if n in AIR:
                            continue
                        lx, lz, ly = i & 15, (i >> 4) & 15, i >> 8
                        x, y, z = cx * 16 + lx, sy * 16 + ly, cz * 16 + lz
                        if n.endswith("_leaves") or n.endswith("_wood") or n.endswith("_log"):
                            self.has_tree_col.add((x, z))
                            continue
                        if n in PLANTS:
                            continue
                        if (x, z) not in tops:
                            eff = n
                            if n == FRAME:
                                be = bes.get((x, y, z))
                                if be:
                                    cn = get(get(get(be, "camo", {}), "state", {}), "Name")
                                    if cn:
                                        eff = cn
                            tops[(x, z)] = (y, n, eff)
                            if eff == "minecraft:water":
                                self.water_cols.add((x, z))
                            elif eff in ROAD_BLOCKS:
                                self.road_cols.add((x, z))
                            elif eff not in SOIL:
                                self.has_struct_col.add((x, z))
                self.surf.update(tops)

    def in_agroprom(self, x: int, z: int) -> bool:
        return inside(x + 0.5, z + 0.5, self.boundary_pts)

    def is_protected_zone(self, x: int, z: int, *, allow_near_road: bool = True, pond_ok: bool = False) -> bool:
        if not self.in_agroprom(x, z):
            return True
        # Outer boundary margin
        for dx, dz in ((5, 0), (-5, 0), (0, 5), (0, -5)):
            if not self.in_agroprom(x + dx, z + dz):
                return True
        # Safe zone + perimeter buffer
        if -5432 <= x <= -5290 and 2640 <= z <= 2780:
            return True
        # User-authored terrain reference
        if -5296 <= x <= -5252 and 2674 <= z <= 2714:
            return True
        # Granit bunker & front defenses
        if x <= -5432 and z <= 2224:
            return True
        # NII complex, train yard & tractor
        if -5192 <= x <= -5024 and 2295 <= z <= 2425:
            return True
        # Helicopter crash site (radius 18m around -5125, 2207)
        if math.hypot(x - (-5125), z - 2207) <= 18.0:
            return True
        # Eastern tunnel entrance
        if x >= -4935 and 2304 <= z <= 2350:
            return True
        # B-12 Forest Bunker
        if -5568 <= x <= -5508 and 2752 <= z <= 2832:
            return True
        # Small existing culvert NW of SE pond
        if -5062 <= x <= -5046 and 2626 <= z <= 2642:
            return True
        # Spawns (radius 16m)
        for sp in self.spawns:
            if math.hypot(x - sp["x"], z - sp["z"]) <= 16.0:
                return True
        # Exfils (+14m) & anomaly zones (+8m)
        for reg in self.excl_regions:
            typ = reg.get("type", "")
            lo, hi = reg["min"], reg["max"]
            pad = 14 if typ == "extraction" else 8
            if lo["x"] - pad <= x <= hi["x"] + pad and lo["z"] - pad <= z <= hi["z"] + pad:
                if reg.get("shape") == "polygon":
                    # Check polygon or quick inflated edge distance
                    if inside(x + 0.5, z + 0.5, reg["points"]):
                        return True
                    for dx, dz in ((pad, 0), (-pad, 0), (0, pad), (0, -pad)):
                        if inside(x + dx + 0.5, z + dz + 0.5, reg["points"]):
                            return True
                else:
                    return True
        # Static anomalies (+6m)
        for x0, x1, z0, z1 in self.static_anoms:
            if x0 - 6 <= x <= x1 + 6 and z0 - 6 <= z <= z1 + 6:
                return True
        # Pond exclusion for general scatter unless explicitly allowed
        if not pond_ok and -5055 <= x <= -5008 and 2640 <= z <= 2682:
            return True
        if not allow_near_road:
            for dx in range(-4, 5):
                for dz in range(-4, 5):
                    if (x + dx, z + dz) in self.road_cols:
                        return True
        return False

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def is_natural_frame(self, pos: tuple[int, int, int]) -> bool:
        b = self.view.block(pos)
        if get(b, "Name") != FRAME:
            return False
        be = self.view.entities.get(pos)
        if not be:
            return False
        cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
        return cn in SOIL

    def put(
        self,
        pos: tuple[int, int, int],
        block: dict,
        entity: dict | None = None,
        *,
        allow_soil_replace: bool = True,
        allow_water_replace: bool = False,
        allow_nii_bridge_fix: bool = False,
    ):
        x, y, z = pos
        assert 56 <= y <= 115, f"Y out of bounds: {pos}"
        new_n = get(block, "Name")
        assert new_n not in FORBIDDEN_LIGHT_BLOCKS, f"Forbidden light: {new_n} at {pos}"
        assert new_n not in FORBIDDEN_VANILLA_BLOCKS, f"Forbidden vanilla: {new_n} at {pos}"
        assert not (new_n.startswith("minecraft:") and "sign" in new_n), f"Vanilla sign banned: {new_n}"

        orig = self.view.block(pos)
        orig_n = get(orig, "Name")
        old_be = self.view.entities.get(pos)

        # Never destroy existing structures, roads, mod blocks, or existing trees
        assert not orig_n.startswith("examplemod:") and not orig_n.startswith("raidpack:"), f"Protected mod block {orig_n} at {pos}"
        assert not (orig_n.endswith("_leaves") or orig_n.endswith("_wood") or orig_n.endswith("_log")), f"Existing tree {orig_n} at {pos}"
        if orig_n not in AIR | PLANTS:
            if allow_soil_replace and (orig_n in SOIL or self.is_natural_frame(pos)):
                pass
            elif allow_water_replace and orig_n == "minecraft:water":
                pass
            elif allow_nii_bridge_fix and (-5134 <= x <= -5119 and 75 <= y <= 78 and 2352 <= z <= 2357):
                pass
            else:
                raise AssertionError(f"Protected non-soil block {orig_n} at {pos}")
        if old_be is not None and not self.is_natural_frame(pos):
            raise AssertionError(f"Protected BlockEntity {get(old_be, 'id')} at {pos}")

        if orig == block and old_be == entity:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity is not None:
            self.bes[pos] = copy.deepcopy(entity)

    def paint_ground(self, x: int, z: int, material: str, *, pond_ok: bool = False) -> bool:
        """Change surface soil material without breaking smooth FramedBlocks slopes."""
        if self.is_protected_zone(x, z, allow_near_road=True, pond_ok=pond_ok):
            return False
        s = self.surf.get((x, z))
        if not s:
            return False
        y, raw_n, eff_n = s
        if eff_n not in SOIL or (x, z) in self.road_cols or (x, z) in self.has_struct_col:
            return False
        pos = (x, y, z)
        if pos in self.edits:
            return False
        if raw_n == FRAME:
            # FramedBlocks mud camo is full-height packed_mud or dirt; grass_block needs snowy=false
            camo_mat = "packed_mud" if material == "mud" else material
            camo = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
            be = copy.deepcopy(self.view.entities[pos])
            be["camo"][1]["state"] = (10, camo)
            self.put(pos, copy.deepcopy(self.view.block(pos)), be)
            self.surf[(x, z)] = (y, raw_n, "minecraft:" + camo_mat)
            return True
        if raw_n in SOIL:
            b = state(material, **({"snowy": "false"} if material == "grass_block" else {}))
            self.put(pos, b)
            self.surf[(x, z)] = (y, "minecraft:" + material, "minecraft:" + material)
            return True
        return False

    def flatten_pad_cell(self, x: int, z: int, target_y: int, top_mat: str, *, pond_ok: bool = False) -> bool:
        """Level a single natural column cleanly to target_y (full solid block) for a grounded prop/structure."""
        if self.is_protected_zone(x, z, allow_near_road=True, pond_ok=pond_ok):
            return False
        if (x, z) in self.has_tree_col or (x, z) in self.has_struct_col or (x, z) in self.road_cols:
            return False
        s = self.surf.get((x, z))
        if not s:
            return False
        old_y, raw_n, eff_n = s
        if eff_n not in SOIL or abs(old_y - target_y) > 2:
            return False
        # Clear above target_y
        for cy in range(target_y + 1, max(old_y, target_y) + 4):
            cn = self.name((x, cy, z))
            if cn != "minecraft:air":
                if cn in PLANTS | SOIL or self.is_natural_frame((x, cy, z)):
                    self.put((x, cy, z), state("air"))
                else:
                    return False
        # Fill below target_y
        for fy in range(min(old_y, target_y) - 1, target_y):
            cn = self.name((x, fy, z))
            if cn in AIR | PLANTS or self.is_natural_frame((x, fy, z)):
                self.put((x, fy, z), state("dirt"))
        if self.name((x, target_y, z)) not in AIR | PLANTS | SOIL and not self.is_natural_frame((x, target_y, z)):
            return False
        self.put((x, target_y, z), state(top_mat, **({"snowy": "false"} if top_mat == "grass_block" else {})))
        self.surf[(x, z)] = (target_y, "minecraft:" + top_mat, "minecraft:" + top_mat)
        return True

    def place_zcraft(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "south",
        *,
        y_override: int | None = None,
        base_mat: str = "coarse_dirt",
        site: str = "",
        role: str = "",
        pond_ok: bool = False,
    ) -> bool:
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        # Determine grounded base level
        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        ys = []
        for bx, bz in base_cols:
            if self.is_protected_zone(bx, bz, allow_near_road=True, pond_ok=pond_ok):
                self.skipped_props.append({"id": pid, "pos": [x, z], "site": site, "why": "protected"})
                return False
            if (bx, bz) in self.has_tree_col or (bx, bz) in self.road_cols or (bx, bz) in self.water_cols:
                self.skipped_props.append({"id": pid, "pos": [x, z], "site": site, "why": "tree/road/water"})
                return False
            s = self.surf.get((bx, bz))
            if not s:
                self.skipped_props.append({"id": pid, "pos": [x, z], "site": site, "why": "no_surf"})
                return False
            ys.append(s[0])

        if y_override is not None:
            py = y_override
        else:
            if max(ys) - min(ys) > 1:
                self.skipped_props.append({"id": pid, "pos": [x, z], "site": site, "why": f"slope:{min(ys)}..{max(ys)}"})
                return False
            py = max(ys) + 1

        # Verify all 3D occupied cells are free
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if self.is_protected_zone(q[0], q[2], allow_near_road=True, pond_ok=pond_ok):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": "cell_protected"})
                return False
            qn = self.name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": f"occupied:{qn}@{q}"})
                return False

        # Ground every base cell to solid full block at py - 1 (zero floating on FramedBlocks slopes!)
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            bn = self.name(below)
            if bn in AIR | PLANTS or self.is_natural_frame(below):
                # Fill support cleanly
                if self.name((bx, py - 2, bz)) in AIR | PLANTS or self.is_natural_frame((bx, py - 2, bz)):
                    self.put((bx, py - 2, bz), state("dirt"))
                self.put(below, state(base_mat))
                self.surf[(bx, bz)] = (py - 1, "minecraft:" + base_mat, "minecraft:" + base_mat)

        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if self.name(q) in PLANTS:
                self.put(q, state("air"))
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
                        "Origin": (4, packed_position(anchor)),
                        "BlockName": (8, pid),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        self.prop_log.append({"id": pid, "pos": list(anchor), "facing": facing, "site": site, "role": role})
        self.features["zcraft_props"] += 1
        return True

    def is_clear_of_reserved(self, x: float, z: float, extra_r: float = 0.0) -> bool:
        for rx, rz, rr in self.reserved_circles:
            if math.hypot(x - rx, z - rz) < rr + extra_r:
                return False
        return True

    def reserve(self, x: float, z: float, r: float):
        self.reserved_circles.append((x, z, r))

    def has_tree_near(self, x: int, z: int, r: int = 3) -> bool:
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                if (x + dx, z + dz) in self.has_tree_col:
                    return True
        return False

    def has_struct_or_road_near(self, x: int, z: int, r: int = 3) -> bool:
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                q = (x + dx, z + dz)
                if q in self.has_struct_col or q in self.road_cols or q in self.water_cols:
                    return True
        return False

    # ------------------------------------------------------------------
    # NATURAL PRIMITIVES (Spruce trees, shrubs, deadwood, logs, boulders)
    # ------------------------------------------------------------------
    def place_spruce_tree(self, tx: int, tz: int, height: int = 10, seed: int = 1, *, pond_ok: bool = False) -> bool:
        if self.is_protected_zone(tx, tz, allow_near_road=False, pond_ok=pond_ok):
            return False
        if self.has_tree_near(tx, tz, 4) or self.has_struct_or_road_near(tx, tz, 3):
            return False
        ys = []
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                s = self.surf.get((tx + dx, tz + dz))
                if not s or s[2] not in SOIL:
                    return False
                ys.append(s[0])
        if max(ys) - min(ys) > 1:
            return False
        base_y = min(ys)
        rng = random.Random(seed)

        # Ensure air column is free above ground
        for dy in range(2, height + 2):
            if self.name((tx, base_y + dy, tz)) not in AIR | PLANTS:
                return False

        def set_w(px: int, py: int, pz: int):
            if self.is_protected_zone(px, pz, allow_near_road=True, pond_ok=pond_ok):
                return
            cn = self.name((px, py, pz))
            if cn in AIR | PLANTS | SOIL or self.is_natural_frame((px, py, pz)):
                self.put((px, py, pz), state("spruce_wood", axis="y"))

        def set_l(px: int, py: int, pz: int):
            if self.is_protected_zone(px, pz, allow_near_road=True, pond_ok=pond_ok):
                return
            if self.name((px, py, pz)) in AIR | PLANTS:
                self.put((px, py, pz), state("spruce_leaves", distance="1", persistent="true", waterlogged="false"))

        # Grounded root collar + subtle buttress roots
        set_w(tx, base_y - 1, tz)
        set_w(tx, base_y, tz)
        for rx, rz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            if rng.random() < 0.65:
                s_adj = self.surf.get((tx + rx, tz + rz))
                ry = min(base_y, s_adj[0]) if s_adj else base_y
                set_w(tx + rx, ry, tz + rz)
        for dy in range(1, height):
            set_w(tx, base_y + dy, tz)

        # Asymmetric conical spruce whorls matching Agroprom's conifer style — full foliage all the way to the crown!
        start_dy = 2 if height <= 8 else 3
        max_rad = 2.6 if height >= 11 else (2.2 if height >= 8 else 1.75)
        for dy in range(start_dy, height + 2):
            prog = (dy - start_dy) / max(height - start_dy, 1)
            tier = (dy - start_dy) % 3
            if dy >= height:
                set_l(tx, base_y + dy, tz)
                continue
            if dy == height - 1:
                # Tight 4-neighbor crown cross directly below spire tip
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    set_l(tx + dx, base_y + dy, tz + dz)
                continue
            rad = max(1.15, (1.0 - prog * 0.72) * max_rad)
            if tier == 0 and dy < height - 2:
                rad += 0.45
            elif tier == 2 and dy < height - 2:
                rad = max(1.05, rad - 0.35)
            rc = math.ceil(rad) + 1
            for dx in range(-rc, rc + 1):
                for dz in range(-rc, rc + 1):
                    if dx == 0 and dz == 0:
                        continue
                    d = math.hypot(dx, dz)
                    if d <= rad + rng.uniform(-0.18, 0.22):
                        set_l(tx + dx, base_y + dy, tz + dz)

        # Paint podzol/coarse_dirt needle litter under canopy (no bright lime moss_block!)
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if dx * dx + dz * dz <= 5 and rng.random() < 0.65:
                    self.paint_ground(tx + dx, tz + dz, "podzol" if rng.random() < 0.65 else "coarse_dirt", pond_ok=pond_ok)

        self.has_tree_col.add((tx, tz))
        self.features["spruce_trees"] += 1
        return True

    def place_shrub(self, sx: int, sz: int, seed: int = 1, *, pond_ok: bool = False) -> bool:
        """Irregular low-slung organic bush (no boxy 2x2 leaf cubes!)."""
        if self.is_protected_zone(sx, sz, allow_near_road=False, pond_ok=pond_ok):
            return False
        if self.has_struct_or_road_near(sx, sz, 2) or (sx, sz) in self.has_tree_col:
            return False
        s = self.surf.get((sx, sz))
        if not s or s[2] not in SOIL or s[1] == FRAME:
            return False
        y0 = s[0]
        if self.name((sx, y0 + 1, sz)) not in AIR | PLANTS:
            return False
        rng = random.Random(seed)
        leaf_type = "spruce_leaves" if rng.random() < 0.78 else "oak_leaves"
        # Organic asymmetric 2-4 block sprawling bush (mostly 1 block high, never a chunky 2x2 cube)
        self.put((sx, y0 + 1, sz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        if rng.random() < 0.35 and self.name((sx, y0 + 2, sz)) in AIR | PLANTS:
            self.put((sx, y0 + 2, sz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)]
        rng.shuffle(dirs)
        for dx, dz in dirs[:rng.randint(1, 2)]:
            ns = self.surf.get((sx + dx, sz + dz))
            if not ns or ns[2] not in SOIL or abs(ns[0] - y0) > 1 or ns[1] == FRAME:
                continue
            ly = ns[0] + 1
            if self.name((sx + dx, ly, sz + dz)) in AIR | PLANTS and not self.is_protected_zone(sx + dx, sz + dz, allow_near_road=True, pond_ok=pond_ok):
                self.put((sx + dx, ly, sz + dz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        self.has_tree_col.add((sx, sz))
        self.features["shrubs"] += 1
        return True

    def place_dead_spruce(self, tx: int, tz: int, height: int = 5, seed: int = 1, *, pond_ok: bool = False) -> bool:
        """Natural low broken spruce stump or weathered 2-3m snag (no awkward totem poles!)."""
        if self.is_protected_zone(tx, tz, allow_near_road=False, pond_ok=pond_ok):
            return False
        if self.has_tree_near(tx, tz, 3) or self.has_struct_or_road_near(tx, tz, 2):
            return False
        ys = [self.surf[(tx + dx, tz + dz)][0] for dx in (-1, 0, 1) for dz in (-1, 0, 1) if (tx + dx, tz + dz) in self.surf and self.surf[(tx + dx, tz + dz)][2] in SOIL]
        if len(ys) < 9 or max(ys) - min(ys) > 1:
            return False
        base_y = min(ys)
        rng = random.Random(seed)
        stump_h = rng.randint(1, 3)
        for dy in range(1, stump_h + 2):
            if self.name((tx, base_y + dy, tz)) not in AIR | PLANTS:
                return False

        def sw(px: int, py: int, pz: int, ax: str = "y"):
            if not self.is_protected_zone(px, pz, allow_near_road=True, pond_ok=pond_ok):
                cn = self.name((px, py, pz))
                if cn in AIR | PLANTS | SOIL or self.is_natural_frame((px, py, pz)):
                    self.put((px, py, pz), state("spruce_wood", axis=ax))

        # Grounded root collar + low snapped trunk (authentic weathered stump, never a totem pole)
        sw(tx, base_y - 1, tz, "y")
        sw(tx, base_y, tz, "y")
        for dy in range(1, stump_h + 1):
            sw(tx, base_y + dy, tz, "y")
        dirs = [(1, 0, "x"), (-1, 0, "x"), (0, 1, "z"), (0, -1, "z")]
        rng.shuffle(dirs)
        for dx, dz, ax in dirs[:2]:
            s_adj = self.surf.get((tx + dx, tz + dz))
            ry = min(base_y, s_adj[0]) if s_adj else base_y
            sw(tx + dx, ry, tz + dz, ax)
        self.has_tree_col.add((tx, tz))
        self.features["dead_trees"] += 1
        return True

    def place_fallen_log(self, x0: int, z0: int, axis: str = "x", length: int = 5, seed: int = 1, *, pond_ok: bool = False) -> bool:
        """Half-embedded fallen spruce_wood trunk on flat ground (NEVER builds a 2-block wall on slopes!)."""
        dx, dz = (1, 0) if axis == "x" else (0, 1)
        cols = [(x0 + dx * i, z0 + dz * i) for i in range(length)]
        ys = []
        for cx, cz in cols:
            if self.is_protected_zone(cx, cz, allow_near_road=False, pond_ok=pond_ok):
                return False
            if (cx, cz) in self.has_tree_col or (cx, cz) in self.has_struct_col or (cx, cz) in self.road_cols or (cx, cz) in self.water_cols:
                return False
            s = self.surf.get((cx, cz))
            if not s or s[2] not in SOIL or s[1] == FRAME:
                return False
            ys.append(s[0])
        # Require strictly flat full-block ground so the log sits naturally flush with ZERO wall underneath!
        if max(ys) != min(ys):
            return False
        log_y = ys[0] + 1
        for cx, cz in cols:
            if self.name((cx, log_y, cz)) not in AIR | PLANTS:
                return False
        rng = random.Random(seed)
        for cx, cz in cols:
            self.put((cx, log_y, cz), state("spruce_wood", axis=axis))
            self.has_tree_col.add((cx, cz))
            for side in (-1, 1):
                sx, sz = cx + dz * side, cz + dx * side
                if rng.random() < 0.45 and not self.is_protected_zone(sx, sz, allow_near_road=True, pond_ok=pond_ok):
                    ss = self.surf.get((sx, sz))
                    if ss and self.name((sx, ss[0] + 1, sz)) == "minecraft:air":
                        self.put((sx, ss[0] + 1, sz), state("fern"))
        self.features["fallen_logs"] += 1
        return True

    def exact_vertex_height_16(self, vx: int, vz: int) -> int | None:
        """Exact ground height in 1/16 blocks at integer vertex (vx, vz) from surrounding terrain cells."""
        corners = ((0, 0, 0), (0, -1, 1), (-1, -1, 2), (-1, 0, 3))  # (dx, dz, corner_idx)
        vals = []
        for dx, dz, ci in corners:
            bx, bz = vx + dx, vz + dz
            s = self.surf.get((bx, bz))
            if not s:
                continue
            y, raw_n, _ = s
            if raw_n == FRAME:
                be = self.bes.get((bx, y, bz)) or self.view.entities.get((bx, y, bz))
                if be and get(be, "face", 1) == 1 and "offsets" in be:
                    off = (get(be, "offsets", 0) >> (5 * ci)) & 31
                    vals.append(16 * (y + 1) - off)
                    continue
            vals.append(16 * (y + 1))
        return round(sum(vals) / len(vals)) if vals else None

    def place_boulder(self, cx: int, cz: int, radius: float = 2.2, height: int = 2, seed: int = 1, *, pond_ok: bool = False) -> bool:
        """Watertight, solid glacial boulder built with shared-vertex FramedBlocks (1- or 2-tier rounded dome).
        Guarantees:
          - ZERO hollow centers or dropped cells (every cell in a tier fits strictly within [0..16] offsets).
          - ZERO detached corner slivers (all cells around the connected interior plateau are emitted).
          - ZERO sharp 45-deg roof ridges (interior plateau has >=2x2 varied vertices).
          - Calm, natural STALKER_X256 granite/stone textures (andesite / stone only; NO high-contrast cobblestone).
        """
        if self.be_template is None:
            return False
        rng = random.Random(seed)
        two_tier = (height >= 2 and radius >= 2.0 and rng.random() < 0.65)
        rx = max(1.6, min(2.6, radius * (0.90 if seed % 2 == 0 else 1.12)))
        rz = max(1.6, min(2.6, radius * (1.12 if seed % 2 == 0 else 0.90)))
        if two_tier:
            rx = max(rx, 2.2)
            rz = max(rz, 2.2)
        r_int = int(math.ceil(max(rx, rz))) + 1

        # Verify footprint is clear, natural, and gentle (max 1-block ground slope so no ramp cliffs!)
        footprint = []
        ys = []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                if math.hypot(dx / rx, dz / rz) > 1.25:
                    continue
                if self.is_protected_zone(qx, qz, allow_near_road=False, pond_ok=pond_ok):
                    return False
                if (qx, qz) in self.has_tree_col or (qx, qz) in self.has_struct_col or (qx, qz) in self.road_cols or (qx, qz) in self.water_cols:
                    return False
                s = self.surf.get((qx, qz))
                if not s or s[2] not in SOIL:
                    return False
                footprint.append((qx, qz, s[0]))
                ys.append(s[0])
        if len(footprint) < 9 or max(ys) - min(ys) > 1:
            return False

        # Anchor boulder solidly on base_y = min(ys) (tier 1 occupies y = base_y + 1, tier 2 occupies y = base_y + 2)
        base_y = min(ys)
        tier1_y = base_y + 1
        tier2_y = base_y + 2
        fp_set = {(qx, qz) for qx, qz, _ in footprint}

        # Collect all grid vertices belonging to footprint cells
        corners_ord = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE
        verts = set()
        for qx, qz in fp_set:
            for cdx, cdz in corners_ord:
                verts.add((qx + cdx, qz + cdz))

        # Interior vertices must be surrounded by all 4 footprint cells so outer rim smoothly meets ground at 0
        cx_f = cx + 0.5 + rng.uniform(-0.25, 0.25)
        cz_f = cz + 0.5 + rng.uniform(-0.25, 0.25)
        a1 = rng.uniform(0, math.tau)
        a2 = rng.uniform(0, math.tau)

        # Tier-1 vertex heights in [0..16] above base_y+1 (0 = flush with ground top, 16 = full top of tier1_y)
        v_t1: dict[tuple[int, int], int] = {}
        # Tier-2 vertex heights in [0..16] above tier1_y+1 (only nonzero on vertices whose surrounding tier-1 is 16)
        v_t2: dict[tuple[int, int], int] = {v: 0 for v in verts}

        core_verts = []
        for vx, vz in verts:
            # Vertex is interior only if all 4 incident cells are in footprint
            all_in = all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in corners_ord)
            if not all_in:
                v_t1[(vx, vz)] = 0
                continue
            dx_f = (vx - cx_f) / (rx * 0.88)
            dz_f = (vz - cz_f) / (rz * 0.88)
            ang = math.atan2(dz_f, dx_f)
            contour = 1.0 + 0.14 * math.cos(2.0 * ang + a1) + 0.09 * math.sin(3.0 * ang + a2)
            d = math.hypot(dx_f, dz_f) / max(contour, 0.72)
            if d < 0.98:
                if two_tier:
                    if d < 0.56:
                        h1 = 16
                    else:
                        t = (0.98 - d) / (0.98 - 0.56)
                        h1 = int(round(5 + 11 * (t ** 0.75) + rng.uniform(-1.0, 1.0)))
                        h1 = max(4, min(15, h1))
                else:
                    # Single-tier rounded glacial boulder: broad flattened top (10..15/16), gentle shoulders (5..10/16)
                    dome = (1.0 - (d / 0.98) ** 2.2) ** 0.55
                    h1 = int(round((11.5 + 3.5 * dome) * dome + rng.uniform(-1.0, 1.0)))
                    h1 = max(4, min(15, h1))
                v_t1[(vx, vz)] = h1
                core_verts.append((vx, vz, d))
            else:
                v_t1[(vx, vz)] = 0

        # Ensure a broad rounded crown (>= 4 lifted vertices forming at least a 2x2 span, never a 1-line roof ridge!)
        lifted = [(vx, vz) for (vx, vz), h in v_t1.items() if h > 0]
        if len(lifted) < 4:
            return False
        xs_l = {vx for vx, _ in lifted}
        zs_l = {vz for _, vz in lifted}
        if len(xs_l) < 2 or len(zs_l) < 2:
            return False

        # For 2-tier boulders, raise tier-2 dome strictly over vertices where ALL 4 surrounding cells are full-height (16)
        if two_tier:
            full_t1_cells = {
                (qx, qz)
                for qx, qz in fp_set
                if all(v_t1[(qx + dx, qz + dz)] == 16 for dx, dz in corners_ord)
            }
            if len(full_t1_cells) >= 2:
                t2_lifted = 0
                for vx, vz in verts:
                    if all((vx - cdx, vz - cdz) in full_t1_cells for cdx, cdz in corners_ord):
                        dx_f = (vx - cx_f) / max(rx * 0.45, 0.5)
                        dz_f = (vz - cz_f) / max(rz * 0.45, 0.5)
                        d2 = math.hypot(dx_f, dz_f)
                        h2 = int(round(max(4.0, 10.5 - 3.5 * d2 + rng.uniform(-1.2, 1.2))))
                        v_t2[(vx, vz)] = max(4, min(12, h2))
                        t2_lifted += 1
                # If no vertex is surrounded by 4 full cells, raise the inner full_t1_cells gently as a 1-tier cap
                if t2_lifted == 0:
                    two_tier = False
            else:
                two_tier = False

        # Verify clearance above ground for every active cell (ZERO cells skipped!)
        t1_cells = []
        t2_cells = []
        for qx, qz in sorted(fp_set):
            h1s = [v_t1[(qx + dx, qz + dz)] for dx, dz in corners_ord]
            if max(h1s) > 0:
                gy = self.surf[(qx, qz)][0]
                for yy in range(gy + 1, tier2_y + 2):
                    if self.name((qx, yy, qz)) not in AIR | PLANTS:
                        return False
                t1_cells.append((qx, qz, gy, [16 - h for h in h1s]))
            h2s = [v_t2[(qx + dx, qz + dz)] for dx, dz in corners_ord]
            if two_tier and max(h2s) > 0:
                t2_cells.append((qx, qz, [16 - h for h in h2s]))

        if len(t1_cells) < 5:
            return False

        # Calm, realistic STALKER_X256 rock materials ONLY (andesite = warm dark-gray granite, stone = mid-gray rock)
        primary_mat = "andesite" if (seed % 10 < 7) else "stone"

        def emit_framed_rock(qx: int, yy: int, qz: int, offsets: list[int], mat: str):
            assert all(0 <= o <= 16 for o in offsets), f"Invalid boulder offsets {offsets}"
            if all(o == 0 for o in offsets):
                self.put((qx, yy, qz), state(mat))
            else:
                f_state = {
                    "Name": (8, FRAME),
                    "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
                }
                be = copy.deepcopy(self.be_template)
                be["id"] = (8, FRAME)
                be["x"] = (3, qx); be["y"] = (3, yy); be["z"] = (3, qz)
                be["face"] = (3, 1)
                be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
                be["camo"][1]["state"] = (10, state(mat))
                self.put((qx, yy, qz), f_state, be)

        # Emit Tier 1 (embedded cleanly into base_y ground) + Tier 2 cap
        for qx, qz, gy, offsets in t1_cells:
            # Ground foundation underneath boulder so it never floats on gentle slopes
            for fy in range(min(gy, base_y), tier1_y):
                cur_n = self.name((qx, fy, qz))
                if cur_n in AIR | PLANTS | SOIL or self.is_natural_frame((qx, fy, qz)):
                    self.put((qx, fy, qz), state(primary_mat))
            emit_framed_rock(qx, tier1_y, qz, offsets, primary_mat)
            # Clear any stray grass/fern right above tier1 if no tier2
            if self.name((qx, tier2_y, qz)) in PLANTS:
                self.put((qx, tier2_y, qz), state("air"))
            self.has_struct_col.add((qx, qz))

        for qx, qz, offsets in t2_cells:
            emit_framed_rock(qx, tier2_y, qz, offsets, primary_mat)
            if self.name((qx, tier2_y + 1, qz)) in PLANTS:
                self.put((qx, tier2_y + 1, qz), state("air"))

        # Subtle fern tufts around boulder perimeter (outside the rock footprint, zero overlap!)
        for dx in range(-r_int - 1, r_int + 2):
            for dz in range(-r_int - 1, r_int + 2):
                qx, qz = cx + dx, cz + dz
                if (qx, qz) in self.has_struct_col or (qx, qz) in self.has_tree_col:
                    continue
                if 1.10 < math.hypot(dx / rx, dz / rz) <= 1.55 and rng.random() < 0.25:
                    self.place_plant_safe(qx, qz, "fern", pond_ok=pond_ok)
        self.features["boulders"] += 1
        return True

    def place_plant_safe(self, x: int, z: int, plant: str, *, pond_ok: bool = False) -> bool:
        if self.is_protected_zone(x, z, allow_near_road=True, pond_ok=pond_ok):
            return False
        if (x, z) in self.has_struct_col or (x, z) in self.road_cols or (x, z) in self.water_cols:
            return False
        s = self.surf.get((x, z))
        if not s or s[2] not in SOIL:
            return False
        y = s[0]
        if plant in ("tall_grass", "large_fern"):
            if self.name((x, y + 1, z)) == "minecraft:air" and self.name((x, y + 2, z)) == "minecraft:air":
                self.put((x, y + 1, z), state(plant, half="lower"))
                self.put((x, y + 2, z), state(plant, half="upper"))
                self.features["flora"] += 1
                return True
        else:
            # Never paint 1x1 beige dirt confetti under dead_bush; only place dead_bush where ground is already bare soil!
            if plant == "dead_bush" and s[2] == "minecraft:grass_block":
                return False
            if self.name((x, y + 1, z)) == "minecraft:air":
                self.put((x, y + 1, z), state(plant))
                self.features["flora"] += 1
                return True
        return False

    # ------------------------------------------------------------------
    # LAYER 1: SOVIET POWER LINE (ЛЕП) & ROAD VERGE / TRAIL WEATHERING
    # ------------------------------------------------------------------
    def min_road_dist(self, px: int, pz: int, max_r: int = 10) -> float:
        best = float(max_r + 1)
        for dx in range(-max_r, max_r + 1):
            for dz in range(-max_r, max_r + 1):
                if (px + dx, pz + dz) in self.road_cols:
                    d = math.hypot(dx, dz)
                    if d < best:
                        best = d
        return best

    def place_power_pole(self, px: int, pz: int, cross_axis: str = "z", broken: bool = False, seed: int = 1) -> bool:
        if self.is_protected_zone(px, pz, allow_near_road=True):
            return False
        # Strict roadside clearance: NEVER stand on the stone road or closer than 4.5 blocks to its edge!
        if self.min_road_dist(px, pz, 6) < 4.5:
            return False
        if self.has_tree_near(px, pz, 2) or (px, pz) in self.has_struct_col or (px, pz) in self.road_cols or (px, pz) in self.water_cols:
            return False
        if not self.is_clear_of_reserved(px, pz, 4.0):
            return False
        s = self.surf.get((px, pz))
        if not s or s[2] not in SOIL:
            return False
        y0 = s[0]
        h = 4 if broken else 8
        for dy in range(1, h + 2):
            if self.name((px, y0 + dy, pz)) not in AIR | PLANTS:
                return False

        # Ground concrete stub cleanly
        self.put((px, y0, pz), state("cobblestone"))
        self.put((px, y0 + 1, pz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((px, y0 + 2, pz), state("andesite_wall", up="true", waterlogged="false"))
        for dy in range(3, h + 1):
            self.put((px, y0 + dy, pz), state("spruce_fence", waterlogged="false"))

        dx, dz = (1, 0) if cross_axis == "x" else (0, 1)
        if not broken:
            # Wooden/steel crossarm at top (y0 + h - 1) with explicit fence connections so bars ALWAYS connect!
            cy = y0 + h - 1
            placed_sides = set()
            for side in (-1, 1):
                ax, az = px + dx * side, pz + dz * side
                if self.name((ax, cy, az)) in AIR | PLANTS:
                    if cross_axis == "z":
                        side_props = {
                            "north": "true" if side == 1 else "false",
                            "south": "true" if side == -1 else "false",
                            "east": "false",
                            "west": "false",
                            "waterlogged": "false",
                        }
                    else:
                        side_props = {
                            "west": "true" if side == 1 else "false",
                            "east": "true" if side == -1 else "false",
                            "north": "false",
                            "south": "false",
                            "waterlogged": "false",
                        }
                    self.put((ax, cy, az), state("spruce_fence", **side_props))
                    placed_sides.add(side)
                    # Snapped hanging wire remnant (1-2 chains)
                    if self.name((ax, cy - 1, az)) in AIR | PLANTS:
                        self.put((ax, cy - 1, az), state("chain", axis="y", waterlogged="false"))
                    if det_hash(ax, az, seed) < 0.55 and self.name((ax, cy - 2, az)) in AIR | PLANTS:
                        self.put((ax, cy - 2, az), state("chain", axis="y", waterlogged="false"))
            # Update center pole block at crossarm height with explicit fence bar connections to placed arms
            if placed_sides:
                if cross_axis == "z":
                    center_props = {
                        "north": "true" if -1 in placed_sides else "false",
                        "south": "true" if 1 in placed_sides else "false",
                        "east": "false",
                        "west": "false",
                        "waterlogged": "false",
                    }
                else:
                    center_props = {
                        "west": "true" if -1 in placed_sides else "false",
                        "east": "true" if 1 in placed_sides else "false",
                        "north": "false",
                        "south": "false",
                        "waterlogged": "false",
                    }
                self.put((px, cy, pz), state("spruce_fence", **center_props))
            # Top insulator cap
            self.put((px, y0 + h + 1, pz), state("iron_bars", waterlogged="false"))
        else:
            # Fallen upper half of pole resting on ground nearby
            fx, fz = px + dx * 2, pz + dz * 2
            self.place_fallen_log(fx, fz, axis=cross_axis, length=4, seed=seed + 99)

        # Worn dirt collar around pole base
        for bx in (-1, 0, 1):
            for bz in (-1, 0, 1):
                if bx != 0 or bz != 0:
                    self.paint_ground(px + bx, pz + bz, "coarse_dirt")
        self.has_struct_col.add((px, pz))
        self.reserve(px, pz, 3.5)
        self.features["power_poles"] += 1
        return True

    def build_power_lines(self):
        # Main E-W highway line (north/south grass verge cleanly 5-7 blocks off stone road!)
        ew_poles = [
            (-5388, 2436, "z", False),
            (-5322, 2463, "z", False),
            (-5285, 2471, "z", False),
            (-5252, 2450, "z", False),
            (-5208, 2461, "z", True),
            (-5125, 2465, "z", False),
            (-5075, 2466, "z", False),
            (-5036, 2456, "z", False),
            (-4998, 2426, "z", False),
            (-4968, 2434, "z", False),
            (-4928, 2385, "z", False),
            (-4889, 2373, "z", False),
        ]
        # SE loop road (Safe Zone -> south of Thermal Field -> Central Junction)
        se_poles = [
            (-5278, 2694, "z", False),
            (-5242, 2694, "z", False),
            (-5155, 2673, "z", False),
            (-5118, 2652, "z", False),
            (-5080, 2634, "z", True),
            (-5034, 2592, "x", False),
            (-5024, 2548, "x", False),
            (-5016, 2505, "x", False),
        ]
        # West N-S road (Safe Zone -> North Highway, cleanly west of road!)
        west_poles = [
            (-5422, 2625, "x", False),
            (-5422, 2582, "x", False),
            (-5422, 2538, "x", False),
            (-5422, 2494, "x", False),
        ]
        # Spiral search around each nominal point to find the closest valid spot >=4.5 blocks off the stone road
        offsets = sorted(
            ((ox, oz) for ox in range(-8, 9) for oz in range(-8, 9)),
            key=lambda q: q[0] * q[0] + q[1] * q[1],
        )
        for idx, (px, pz, ax, brk) in enumerate(ew_poles + se_poles + west_poles):
            placed = False
            for ox, oz in offsets:
                cx_p, cz_p = px + ox, pz + oz
                d_road = self.min_road_dist(cx_p, cz_p, 11)
                if 4.5 <= d_road <= 10.5 and self.place_power_pole(cx_p, cz_p, cross_axis=ax, broken=brk, seed=100 + idx):
                    placed = True
                    break
            if not placed:
                self.features["power_poles_skipped"] += 1

    def smooth_kissel_north_slope(self):
        """Eliminate the pre-existing sawtooth/waffle FramedBlocks slope north of Kissel swamp (-5385..-5275, 2345..2416)."""
        if self.be_template is None:
            return
        sx0, sx1, sz0, sz1 = -5385, -5275, 2345, 2416
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))
        cells: dict[tuple[int, int], dict] = {}
        for x in range(sx0 - 2, sx1 + 3):
            for z in range(sz0 - 2, sz1 + 3):
                s = self.surf.get((x, z))
                if not s:
                    continue
                y, raw_n, eff_n = s
                hs = [16 * (y + 1)] * 4
                camo = copy.deepcopy(self.view.block((x, y, z)))
                can_decode = True
                if raw_n == FRAME:
                    be = self.view.entities.get((x, y, z), {})
                    if get(be, "face", 1) == 1 and "offsets" in be:
                        off = get(be, "offsets", 0)
                        hs = [16 * (y + 1) - ((off >> (5 * i)) & 31) for i in range(4)]
                        camo = copy.deepcopy(get(get(be, "camo", {}), "state", state("grass_block", snowy="false")))
                    else:
                        can_decode = False
                elif raw_n.startswith("framedblocks:"):
                    can_decode = False

                # Only smooth natural grass/dirt/framed hillside outside swamp/trees/structures/roads
                in_kissel = False
                for reg in self.excl_regions:
                    if reg["id"] == "anomaly_zone_kissel" and inside(x + 0.5, z + 0.5, reg["points"]):
                        in_kissel = True
                        break
                edit = (
                    can_decode
                    and sx0 <= x <= sx1
                    and sz0 <= z <= sz1
                    and not in_kissel
                    and (raw_n == FRAME or raw_n in {"minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol"})
                    and (x, z) not in self.has_tree_col
                    and (x, z) not in self.has_struct_col
                    and (x, z) not in self.road_cols
                    and (x, z) not in self.water_cols
                    and not self.has_tree_near(x, z, 1)
                )
                cells[(x, z)] = {"y": y, "hs": hs, "edit": edit, "orig_name": raw_n, "camo": camo}

        adj_cells = defaultdict(list)
        v_vals = defaultdict(list)
        for (x, z), c in cells.items():
            for ci, (dx, dz) in enumerate(corners):
                v = (x + dx, z + dz)
                adj_cells[v].append((x, z, ci))
                v_vals[v].append((c["hs"][ci], c["edit"]))

        editable = {q for q, c in cells.items() if c["edit"]}
        for v, entries in v_vals.items():
            non_ed_set = {hv for hv, ed in entries if not ed}
            if len(non_ed_set) > 1:
                for x, z, _ in adj_cells[v]:
                    editable.discard((x, z))

        fixed_v: dict[tuple[int, int], int] = {}
        target_v: dict[tuple[int, int], float] = {}
        for v in v_vals:
            non_ed = [cells[(x, z)]["hs"][ci] for x, z, ci in adj_cells[v] if (x, z) not in editable]
            if len(adj_cells[v]) < 4 or non_ed:
                avg = non_ed[0] if non_ed else round(sum(hv for hv, _ in v_vals[v]) / len(v_vals[v]))
                fixed_v[v] = avg
                target_v[v] = float(avg)
            else:
                target_v[v] = sum(hv for hv, _ in v_vals[v]) / len(v_vals[v])

        orig_target = dict(target_v)
        free_v = sorted(v for v in target_v if v not in fixed_v)
        for _ in range(120):
            nxt = dict(target_v)
            for vx, vz in free_v:
                num = 0.0; den = 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0), (1, 1, 1.0), (1, -1, 1.0), (-1, 1, 1.0), (-1, -1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in target_v:
                        num += w * target_v[nv]; den += w
                num += 0.015 * den * orig_target[(vx, vz)]
                den += 0.015 * den
                nxt[(vx, vz)] = num / max(den, 1e-6)
            target_v = nxt

        layers = {}
        limits = {}
        for q, c in cells.items():
            if q not in editable:
                layers[q] = c["y"]; limits[q] = [c["y"], c["y"]]
            else:
                lo, hi = c["y"] - 3, c["y"] + 3
                fhs = [fixed_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners if (q[0] + dx, q[1] + dz) in fixed_v]
                if fhs:
                    lo = max(lo, math.ceil(max(fhs) / 16.0) - 1)
                    hi = min(hi, math.floor(min(fhs) / 16.0))
                if lo > hi:
                    editable.discard(q); layers[q] = c["y"]; limits[q] = [c["y"], c["y"]]
                else:
                    limits[q] = [lo, hi]

        for _ in range(12):
            changed = False
            for q in sorted(editable):
                lo, hi = limits[q]
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nb = (q[0] + dx, q[1] + dz)
                    if nb in limits:
                        lo = max(lo, limits[nb][0] - 1)
                        hi = min(hi, limits[nb][1] + 1)
                if lo > hi:
                    editable.discard(q); limits[q] = [cells[q]["y"], cells[q]["y"]]; layers[q] = cells[q]["y"]; changed = True
                elif [lo, hi] != limits[q]:
                    limits[q] = [lo, hi]; changed = True
            if not changed:
                break

        for q in sorted(editable):
            avg_h = sum(target_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners) / 4.0
            lo, hi = limits[q]
            layers[q] = max(lo, min(hi, math.floor(avg_h / 16.0)))

        for _ in range(16):
            chg = False
            for q in sorted(editable):
                lo, hi = limits[q]
                nbs = [layers[(q[0] + dx, q[1] + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (q[0] + dx, q[1] + dz) in layers]
                if not nbs:
                    continue
                if max(nbs) - min(nbs) <= 2:
                    nlo, nhi = max(lo, max(nbs) - 1), min(hi, min(nbs) + 1)
                    if nlo <= nhi:
                        clamped = max(nlo, min(nhi, layers[q]))
                        if clamped != layers[q]:
                            layers[q] = clamped; chg = True
            if not chg:
                break

        final_v: dict[tuple[int, int], int] = {}
        for v in target_v:
            if v in fixed_v:
                final_v[v] = fixed_v[v]
                continue
            adj_l = [layers[(v[0] + dx, v[1] + dz)] for dx in (-1, 0) for dz in (-1, 0) if (v[0] + dx, v[1] + dz) in layers]
            lo, hi = 16 * max(adj_l), 16 * (min(adj_l) + 1)
            if lo > hi:
                for dx in (-1, 0):
                    for dz in (-1, 0):
                        editable.discard((v[0] + dx, v[1] + dz))
                final_v[v] = round(orig_target[v])
            else:
                final_v[v] = max(lo, min(hi, round(target_v[v])))

        for q in sorted(editable):
            x, z = q
            old_y, new_y = cells[q]["y"], layers[q]
            hs = [final_v[(x + dx, z + dz)] for dx, dz in corners]
            offsets = [16 * (new_y + 1) - h_c for h_c in hs]
            if not all(0 <= o <= 16 for o in offsets) or (new_y == old_y and hs == cells[q]["hs"]):
                continue
            camo = copy.deepcopy(cells[q]["camo"])
            if get(camo, "Name") not in SOIL:
                camo = state("grass_block", snowy="false")
            for cy in range(new_y + 1, max(old_y, new_y) + 3):
                cn = self.name((x, cy, z))
                if cn != "minecraft:air" and (cn in PLANTS | SOIL or self.is_natural_frame((x, cy, z))):
                    self.put((x, cy, z), state("air"))
            for fy in range(min(old_y, new_y), new_y):
                cn = self.name((x, fy, z))
                if cn in AIR | PLANTS or self.is_natural_frame((x, fy, z)):
                    self.put((x, fy, z), state("dirt"))
            if all(o == 0 for o in offsets):
                self.put((x, new_y, z), camo)
                self.surf[(x, z)] = (new_y, get(camo, "Name"), get(camo, "Name"))
            else:
                f_state = {"Name": (8, FRAME), "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")})}
                be = copy.deepcopy(self.be_template)
                be["id"] = (8, FRAME); be["x"] = (3, x); be["y"] = (3, new_y); be["z"] = (3, z)
                be["face"] = (3, 1); be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
                be["camo"][1]["state"] = (10, camo)
                self.put((x, new_y, z), f_state, be)
                self.surf[(x, z)] = (new_y, FRAME, get(camo, "Name"))
            self.features["kissel_slope_smoothed"] += 1

    def build_road_verges_and_trails(self):
        # 1. Soft weathered shoulders along ALL existing stone roads
        verge_candidates = set()
        for rx, rz in self.road_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx == 0 and dz == 0:
                        continue
                    q = (rx + dx, rz + dz)
                    if q not in self.road_cols and q in self.surf and self.surf[q][2] in SOIL:
                        verge_candidates.add((q[0], q[1], abs(dx) + abs(dz)))
        seen = set()
        for vx, vz, d1 in sorted(verge_candidates, key=lambda t: t[2]):
            if (vx, vz) in seen:
                continue
            seen.add((vx, vz))
            n = fbm2(vx, vz, 3.1)
            h = det_hash(vx, vz, 41)
            if d1 <= 1 and h < 0.78:
                mat = "gravel" if n > 0.2 else ("coarse_dirt" if h < 0.65 else "dirt")
                if self.paint_ground(vx, vz, mat):
                    self.features["road_verge_blocks"] += 1
            elif d1 == 2 and h < 0.36 + n * 0.22:
                mat = "coarse_dirt" if h < 0.7 else "podzol"
                if self.paint_ground(vx, vz, mat):
                    self.features["road_verge_blocks"] += 1

        # 2. Organic dirt trails / vehicle ruts connecting POIs to open-world vignettes
        trails = [
            # NII north gate -> Helicopter & North Checkpoint
            ([(-5154, 2298), (-5158, 2266), (-5176, 2244), (-5186, 2236)], 2.1, "coarse_dirt", "gravel"),
            ([(-5158, 2266), (-5144, 2238), (-5135, 2224)], 1.8, "coarse_dirt", "dirt"),
            # SE road -> Forest Pond -> South Trenches
            ([(-5065, 2616), (-5054, 2630), (-5044, 2648)], 1.7, "coarse_dirt", "dirt"),
            ([(-5034, 2672), (-5018, 2692), (-4998, 2712)], 1.6, "coarse_dirt", "podzol"),
            # West road -> Stalker Marsh Camp -> Western Marsh edge
            ([(-5414, 2520), (-5432, 2517), (-5450, 2515)], 1.6, "coarse_dirt", "dirt"),
            # NW Granit road -> Irrigation pipe yard
            ([(-5460, 2292), (-5442, 2294), (-5426, 2295)], 1.9, "gravel", "coarse_dirt"),
            # East road -> Concrete yard
            ([(-4946, 2412), (-4956, 2404)], 2.0, "gravel", "coarse_dirt"),
        ]
        for pts, width, m1, m2 in trails:
            tx0 = int(min(p[0] for p in pts) - width - 2)
            tx1 = int(max(p[0] for p in pts) + width + 2)
            tz0 = int(min(p[1] for p in pts) - width - 2)
            tz1 = int(max(p[1] for p in pts) + width + 2)
            for x in range(tx0, tx1 + 1):
                for z in range(tz0, tz1 + 1):
                    d = polyline_dist(x + 0.5, z + 0.5, pts)
                    if d <= width:
                        h = det_hash(x, z, 77)
                        if d <= width * 0.6 or h < 0.55:
                            if self.paint_ground(x, z, m1 if h < 0.65 else m2, pond_ok=True):
                                self.features["trail_blocks"] += 1

    # ------------------------------------------------------------------
    # LAYER 2: 8 AUTHORED MICRO-POIS
    # ------------------------------------------------------------------
    def _level_zone_pad(self, cx: int, cz: int, rx: int, rz: int, mats: list[str], seed: int, *, pond_ok: bool = False) -> int:
        ys = []
        for x in range(cx - rx, cx + rx + 1):
            for z in range(cz - rz, cz + rz + 1):
                s = self.surf.get((x, z))
                if s and s[2] in SOIL:
                    ys.append(s[0])
        ys.sort()
        # Use lower-quartile elevation so pads nestle naturally into slopes instead of jutting up like cake pedestals!
        pad_y = ys[len(ys) // 4] if ys else 70
        pad_cells = set()
        for x in range(cx - rx, cx + rx + 1):
            for z in range(cz - rz, cz + rz + 1):
                norm = math.hypot((x - cx) / max(rx, 1), (z - cz) / max(rz, 1))
                if norm <= 0.88 or (norm <= 1.02 and det_hash(x, z, seed) < 0.55):
                    m = mats[int(det_hash(x, z, seed + 5) * len(mats))]
                    if self.flatten_pad_cell(x, z, pad_y, m, pond_ok=pond_ok):
                        pad_cells.add((x, z))
        # Smooth downhill perimeter apron using sloped FramedBlocks wherever pad_y sits 1 block above natural slope
        if self.be_template is not None:
            for px, pz in list(pad_cells):
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nx, nz = px + dx, pz + dz
                    if (nx, nz) in pad_cells or (nx, nz) in self.road_cols or (nx, nz) in self.has_tree_col or (nx, nz) in self.has_struct_col:
                        continue
                    if self.is_protected_zone(nx, nz, allow_near_road=True, pond_ok=pond_ok):
                        continue
                    ns = self.surf.get((nx, nz))
                    if not ns or ns[2] not in SOIL or ns[0] != pad_y - 1:
                        continue
                    if self.name((nx, pad_y, nz)) not in AIR | PLANTS:
                        continue
                    # Corners NW(0), SW(1), SE(2), NE(3): raise the two corners touching the pad to 0 offset, lower outer corners to 14
                    offs = [14, 14, 14, 14]
                    if dx == 1:  # neighbor is East of pad -> pad touches West edge (NW=0, SW=1)
                        offs[0] = 2; offs[1] = 2
                    elif dx == -1:  # neighbor is West of pad -> pad touches East edge (NE=3, SE=2)
                        offs[2] = 2; offs[3] = 2
                    elif dz == 1:  # neighbor is South of pad -> pad touches North edge (NW=0, NE=3)
                        offs[0] = 2; offs[3] = 2
                    elif dz == -1:  # neighbor is North of pad -> pad touches South edge (SW=1, SE=2)
                        offs[1] = 2; offs[2] = 2
                    f_state = {
                        "Name": (8, FRAME),
                        "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
                    }
                    be = copy.deepcopy(self.be_template)
                    be["id"] = (8, FRAME)
                    be["x"] = (3, nx); be["y"] = (3, pad_y); be["z"] = (3, nz)
                    be["face"] = (3, 1)
                    be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offs)))
                    be["camo"][1]["state"] = (10, state("coarse_dirt"))
                    self.put((nx, pad_y, nz), f_state, be)
                    self.surf[(nx, nz)] = (pad_y, FRAME, "minecraft:coarse_dirt")
        return pad_y

    def build_site_1_north_checkpoint(self):
        """Site 1: Helicopter cordon field post on the bare northern plain (-5186, 2236)."""
        cx, cz = -5186, 2236
        self.reserve(cx, cz, 14.0)
        py = self._level_zone_pad(cx, cz, 7, 6, ["coarse_dirt", "gravel", "coarse_dirt", "dirt"], seed=101)
        y = py + 1
        site = "north_cordon_post"

        # Military khaki tent on west half, facing east toward campfire
        self.place_zcraft("sfz_militarytent", cx - 4, cz, "east", y_override=y, site=site, role="Укрытие личного состава")
        # Cold campfire + spruce log seat tucked naturally beside tent
        self.place_zcraft("sfz_gouhuo", cx, cz + 1, "south", y_override=y, site=site, role="Потухшее кострище")
        for dz in (0, 1):
            self.put((cx + 2, y, cz + dz), state("spruce_wood", axis="z"))
        # Authentic continuous L-shaped Soviet sandbag barricade (sponge = sandbags in STALKER_X256!)
        for sx in range(cx - 2, cx + 4):
            self.put((sx, y, cz - 4), state("sponge"))
            if sx in (cx - 1, cx, cx + 2):
                self.put((sx, y + 1, cz - 4), state("stone_brick_slab", type="bottom", waterlogged="false"))
        for sz in (cz - 3, cz - 2):
            self.put((cx + 3, y, sz), state("sponge"))
        # Heavy concrete block + anti-tank hedgehog flanking approach
        self.place_zcraft("conwallblocker_2", cx + 4, cz + 2, "west", y_override=y, site=site, role="Бетонный блок")
        self.place_zcraft("sfz_tieluzhang", cx - 4, cz - 4, "north", y_override=y, site=site, role="Противотанковый ёж")
        # Barbed wire flanks
        self.place_zcraft("tie_si_wang_1", cx - 2, cz - 5, "east", y_override=y, site=site, role="Проволока")
        self.place_zcraft("tie_si_wang_1", cx + 5, cz - 1, "south", y_override=y, site=site, role="Проволока")
        # Field generator & military supply crates grouped organically near the tent
        self.place_zcraft("sfz_fadianji", cx - 5, cz + 3, "north", y_override=y, site=site, role="Генератор")
        self.place_zcraft("wu_zi_xiang_1", cx - 2, cz + 3, "north", y_override=y, site=site, role="Военная тара")
        self.place_zcraft("sfz_csdanyaoxiang", cx + 2, cz - 3, "south", y_override=y, site=site, role="Патронный ящик")
        # Clutter & living traces
        self.place_zcraft("sfz_dishangguantou_1", cx + 1, cz + 2, "west", y_override=y, site=site, role="Консервы у костра")
        self.place_zcraft("sfz_lajidai", cx - 4, cz + 4, "south", y_override=y, site=site, role="Мусорный мешок")
        self.place_zcraft("sfz_laji_4", cx - 1, cz + 1, "east", y_override=y, site=site, role="Мелкий мусор")
        self.place_zcraft("sfz_laji_5", cx + 1, cz + 3, "north", y_override=y, site=site, role="Раздавленный ящик")

        # Framing trees & boulders around the post
        self.place_spruce_tree(cx - 10, cz - 4, height=11, seed=111)
        self.place_spruce_tree(cx - 9, cz + 6, height=9, seed=112)
        self.place_boulder(cx + 9, cz - 5, radius=2.1, height=2, seed=113)
        self.place_shrub(cx - 8, cz + 1, seed=114)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    def build_site_2_central_bus_stop(self):
        """Site 2: Soviet concrete bus stop pavilion along the central highway (-5106, 2466)."""
        cx, cz = -5106, 2466  # Highway runs at z=2474..2482; pavilion opens south toward the road
        self.reserve(cx, cz, 12.0)
        py = self._level_zone_pad(cx, cz, 6, 4, ["cobblestone", "stone", "mossy_cobblestone", "clay"], seed=202)
        y = py + 1
        site = "central_bus_stop"

        # Pavilion footprint: x in [cx-3 .. cx+3], z in [cz-2 .. cz+1] (back wall z=cz-2, open front z=cz+1)
        for x in range(cx - 3, cx + 4):
            for z in range(cz - 2, cz + 3):
                # Cracked concrete floor pad
                mat = "clay" if (x + z) % 3 == 0 else ("mossy_cobblestone" if det_hash(x, z, 21) < 0.3 else "stone")
                self.put((x, py, z), state(mat))
        # Back wall (z = cz-2): damp plinth + vertical concrete slabs (gray_wool) + damaged brick corner at east end
        for x in range(cx - 3, cx + 4):
            self.put((x, y, cz - 2), state("netherrack" if x % 2 == 0 else "clay"))
            if x == cx + 3:
                # Damaged corner revealing Soviet red bricks
                self.put((x, y + 1, cz - 2), state("bricks"))
                self.put((x, y + 2, cz - 2), state("cobblestone_slab", type="bottom", waterlogged="false"))
            else:
                self.put((x, y + 1, cz - 2), state("gray_wool"))
                self.put((x, y + 2, cz - 2), state("gray_wool" if x != cx + 2 else "bricks"))
        # West side wall (x = cx-3, z = cz-1..cz)
        for z in (cz - 1, cz):
            self.put((cx - 3, y, z), state("clay"))
            self.put((cx - 3, y + 1, z), state("gray_wool"))
            self.put((cx - 3, y + 2, z), state("stone_bricks"))
        # East side partial stub (x = cx+3, z = cz-1) — broken open for tactical sightline
        self.put((cx + 3, y, cz - 1), state("bricks"))
        self.put((cx + 3, y + 1, cz - 1), state("cobblestone_wall", up="true", waterlogged="false"))
        # Front steel corner posts (x = cx-3 and cx+3 at z = cz+1)
        for sx in (cx - 3, cx + 3):
            self.put((sx, y, cz + 1), state("black_concrete"))
            self.put((sx, y + 1, cz + 1), state("iron_bars", waterlogged="false"))
            self.put((sx, y + 2, cz + 1), state("iron_bars", waterlogged="false"))
        # Sloped overhanging Soviet concrete/corrugated roof (y+3)
        for x in range(cx - 4, cx + 5):
            for z in range(cz - 2, cz + 3):
                if x == cx + 4 and z <= cz - 1:
                    continue  # broken roof corner above damaged masonry
                if z == cz + 2:
                    self.put((x, y + 3, z), state("stone_brick_slab", type="bottom", waterlogged="false"))
                elif z == cz - 2:
                    self.put((x, y + 3, z), state("smooth_stone_slab", type="top", waterlogged="false"))
                else:
                    self.put((x, y + 3, z), state("stone_brick_slab", type="bottom", waterlogged="false"))

        # Interior & roadside ZCraft props
        self.place_zcraft("sfz_publicseats", cx - 1, cz - 1, "south", y_override=y, base_mat="stone", site=site, role="Скамья остановки")
        self.place_zcraft("sfz_lajitong", cx - 4, cz + 1, "south", y_override=y, base_mat="cobblestone", site=site, role="Уличная урна")
        self.place_zcraft("sfz_youtong", cx - 5, cz, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавая бочка")
        self.place_zcraft("lu_zhang_2", cx + 5, cz + 2, "south", y_override=y, base_mat="gravel", site=site, role="Дорожный отбойник")
        self.place_zcraft("lu_zhang_2", cx - 6, cz + 3, "south", y_override=y, base_mat="gravel", site=site, role="Дорожный отбойник")
        self.place_zcraft("conwallblocker_2", cx + 6, cz - 1, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Бетонный блок")
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx + 3, cz, "north", y_override=y, base_mat="stone", site=site, role="Битый кирпич у пролома")
        self.place_zcraft("sfz_laji_4", cx + 1, cz, "west", y_override=y, base_mat="stone", site=site, role="Мусор на остановке")
        self.place_zcraft("sfz_shuipinglaji", cx - 2, cz, "north", y_override=y, base_mat="stone", site=site, role="Брошенная бутылка")
        self.place_zcraft("sfz_lajidai", cx - 4, cz - 1, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Мусорный мешок")

        self.place_shrub(cx - 7, cz - 3, seed=211)
        self.place_boulder(cx + 8, cz - 4, radius=1.8, height=1, seed=212)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    def build_site_3_roadside_wreck(self):
        """Site 3: Abandoned cargo flatbed trailer wreck + opposite ambush cover on central-west highway."""
        cx, cz = -5236, 2478  # South verge of highway (highway is at z=2460..2471 here)
        self.reserve(cx, cz, 12.0)
        py = self._level_zone_pad(cx, cz, 6, 4, ["coarse_dirt", "gravel", "mud", "dirt"], seed=303)
        y = py + 1
        site = "central_roadside_wreck"

        # Handcrafted abandoned Soviet military cargo truck wreck (8 long: cx-4..cx+3, 3 wide: cz-1..cz+1)
        # Grounded heavy wheels & low rusted chassis (solid blocks + dark iron hubs; ZERO black void underneath!)
        for wx in (cx - 3, cx + 1):
            for wz in (cz - 1, cz + 1):
                self.put((wx, y, wz), state("black_concrete"))
        for x in range(cx - 3, cx + 2):
            self.put((x, y, cz), state("nether_bricks"))
        # Front hood & cab nose (x = cx-4..cx-2) in weathered olive military metal + dark windshield
        for z in (cz - 1, cz, cz + 1):
            self.put((cx - 4, y, z), state("black_concrete" if z == cz else "nether_bricks"))  # front bumper & grille
            self.put((cx - 4, y + 1, z), state("green_terracotta"))  # hood
            self.put((cx - 3, y + 1, z), state("green_terracotta"))  # lower cab
            self.put((cx - 2, y + 1, z), state("green_terracotta"))
            self.put((cx - 3, y + 2, z), state("gray_stained_glass" if z == cz else "black_concrete"))  # windshield & pillars
            self.put((cx - 2, y + 2, z), state("green_terracotta"))  # cab rear
            self.put((cx - 3, y + 3, z), state("stone_brick_slab", type="bottom", waterlogged="false"))  # cab roof
            self.put((cx - 2, y + 3, z), state("stone_brick_slab", type="bottom", waterlogged="false"))
        # Rear cargo bed (x = cx-1..cx+2) with weathered olive side walls & torn olive tarp canopy (lapis_ore = military tarp!)
        for x in range(cx - 1, cx + 3):
            for z in (cz - 1, cz, cz + 1):
                self.put((x, y + 1, z), state("cyan_terracotta" if z == cz else "green_terracotta"))
            if x <= cx + 1:
                self.put((x, y + 2, cz - 1), state("lapis_ore" if x <= cx else "green_terracotta"))
                self.put((x, y + 2, cz + 1), state("lapis_ore"))
        # Torn olive tarpaulin canopy over front half of cargo bed (x = cx-1..cx)
        for x in (cx - 1, cx):
            for z in (cz - 1, cz, cz + 1):
                self.put((x, y + 3, z), state("lapis_ore" if z == cz else "stone_brick_slab", **({} if z == cz else {"type": "bottom", "waterlogged": "false"})))
        # Dropped tailgate ramp at east end (x = cx+3)
        for z in (cz - 1, cz, cz + 1):
            self.put((cx + 3, y, z), state("spruce_stairs", facing="west", half="bottom", shape="straight", waterlogged="false"))

        # Spilled cargo & repair traces around the wreck
        self.place_zcraft("wu_zi_xiang_1", cx + 5, cz, "north", y_override=y, base_mat="coarse_dirt", site=site, role="Высыпавшийся военный ящик")
        self.place_zcraft("sfz_diancangbandui", cx + 4, cz + 2, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Поддоны разгрузки")
        self.place_zcraft("sfz_gongjuxiang", cx - 1, cz - 2, "south", y_override=y, base_mat="gravel", site=site, role="Инструмент у борта")
        self.place_zcraft("sfz_dishangsanluodemuban", cx + 4, cz - 2, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Обломки борта")
        self.place_zcraft("sfz_laji_4", cx + 2, cz - 2, "north", y_override=y, base_mat="gravel", site=site, role="Дорожный мусор")

        # Opposite north-shoulder ambush cover (safely south of Kissel swamp)
        ax, az = -5224, 2453
        self.reserve(ax, az, 8.0)
        apy = self._level_zone_pad(ax, az, 4, 3, ["coarse_dirt", "gravel", "dirt"], seed=309)
        ay = apy + 1
        self.place_zcraft("lu_zhang_2", ax - 1, az + 1, "south", y_override=ay, base_mat="gravel", site=site, role="Барьер засады")
        self.place_zcraft("lu_zhang_2", ax + 2, az + 1, "south", y_override=ay, base_mat="gravel", site=site, role="Барьер засады")
        for sx in (ax - 1, ax, ax + 1):
            self.put((sx, ay, az - 1), state("sponge"))  # Soviet sandbag cover behind roadblocks
        self.place_boulder(ax - 5, az - 1, radius=1.8, height=1, seed=312)
        self.place_shrub(ax + 5, az - 2, seed=313)
        self.sites_summary[site] = {"center": [cx, py, cz], "ambush": [ax, apy, az]}

    def build_site_4_nw_irrigation_yard(self):
        """Site 4: Abandoned Soviet agricultural drainage & transformer pad on the NW open plain (-5422, 2295)."""
        cx, cz = -5422, 2295
        self.reserve(cx, cz, 13.0)
        py = self._level_zone_pad(cx, cz, 7, 6, ["stone", "cobblestone", "mossy_cobblestone", "clay", "coarse_dirt"], seed=404)
        y = py + 1
        site = "nw_irrigation_yard"

        # Transformer concrete plinth + Soviet electrical panel & cable shaft (x=cx-3..cx-1, z=cz-2..cz-1)
        for x in range(cx - 3, cx):
            for z in range(cz - 2, cz):
                self.put((x, y, z), state("cyan_terracotta"))
        self.put((cx - 2, y + 1, cz - 2), state("light_gray_glazed_terracotta", facing="south"))
        self.put((cx - 3, y + 1, cz - 2), state("quartz_pillar", axis="y"))
        self.put((cx - 1, y + 1, cz - 2), state("iron_bars", waterlogged="false"))
        self.put((cx - 2, y + 2, cz - 2), state("stone_brick_slab", type="bottom", waterlogged="false"))
        self.put((cx - 3, y + 2, cz - 2), state("stone_brick_slab", type="bottom", waterlogged="false"))

        # Electrical cabinets beside plinth
        self.place_zcraft("dian_xiang_5", cx + 1, cz - 2, "south", y_override=y, base_mat="stone", site=site, role="Высокий электрошкаф")
        self.place_zcraft("dian_xiang_8", cx + 3, cz - 2, "south", y_override=y, base_mat="stone", site=site, role="Низкий распредшкаф")

        # Partial rusty perimeter fencing (leaving wide open entrances on south & west)
        self.place_zcraft("sfz_cstiesiwang", cx - 2, cz - 4, "south", y_override=y, base_mat="cobblestone", site=site, role="Ржавая рабица")
        self.place_zcraft("sfz_cstiesiwang", cx + 2, cz - 4, "south", y_override=y, base_mat="cobblestone", site=site, role="Ржавая рабица")
        self.place_zcraft("sfz_cstiesiwang", cx + 5, cz - 1, "west", y_override=y, base_mat="cobblestone", site=site, role="Ржавая рабица")
        self.place_zcraft("sfz_lantiepiweilan", cx - 5, cz + 1, "east", y_override=y, base_mat="cobblestone", site=site, role="Секция профлиста")

        # Concrete drainage rings & rusty steel pipe stock
        self.place_zcraft("sfz_shuiniguan", cx + 2, cz + 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Бетонная труба")
        self.place_zcraft("sfz_shuiniguan", cx + 3, cz + 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Бетонная труба")
        self.place_zcraft("sfz_shuiniguan_1", cx + 4, cz + 3, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Колодезное кольцо")
        self.place_zcraft("sfz_gangguandui", cx - 2, cz + 3, "north", y_override=y, base_mat="coarse_dirt", site=site, role="Пачка труб")
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx - 4, cz - 2, "east", y_override=y, base_mat="cobblestone", site=site, role="Обломки кладки")
        self.place_zcraft("sfz_laji_5", cx, cz + 3, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Строительный хлам")

        self.place_spruce_tree(cx + 8, cz - 5, height=10, seed=411)
        self.place_dead_spruce(cx - 8, cz + 5, height=6, seed=412)
        self.place_boulder(cx + 7, cz + 6, radius=2.0, height=2, seed=413)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    def build_site_5_west_marsh_camp(self):
        """Site 5: Concealed stalker observation bivouac between Western Marsh and SW road (-5452, 2515)."""
        cx, cz = -5452, 2515
        self.reserve(cx, cz, 11.0)
        py = self._level_zone_pad(cx, cz, 5, 5, ["coarse_dirt", "podzol"], seed=505)
        y = py + 1
        site = "west_marsh_bivouac"

        # Real woodland camo tent (sfz_micaizhangpeng) facing south toward campfire — replaces bright yellow frame!
        self.place_zcraft("sfz_micaizhangpeng", cx - 2, cz - 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Камуфляжная палатка схрона")
        self.place_zcraft("sfz_gouhuo", cx, cz + 1, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Потухшее кострище")
        # Low sitting log beside campfire
        for dx in (0, 1):
            self.put((cx + dx, y, cz + 3), state("spruce_wood", axis="x"))
        self.place_zcraft("sfz_lvsebeibao", cx - 4, cz + 1, "east", y_override=y, base_mat="podzol", site=site, role="Зелёный рюкзак")
        self.place_zcraft("sfz_youtong", cx + 3, cz - 1, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавая бочка")
        self.place_zcraft("sfz_gongjuxiang", cx + 2, cz - 1, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Ящик инструмента")
        self.place_zcraft("sfz_dishangguantou_1", cx - 1, cz + 2, "north", y_override=y, base_mat="coarse_dirt", site=site, role="Консервы")
        self.place_zcraft("sfz_shuipinglaji", cx + 2, cz + 2, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Бутылка")
        self.place_zcraft("sfz_laji_4", cx - 2, cz + 2, "east", y_override=y, base_mat="podzol", site=site, role="Мелкий мусор")

        # Natural rocky & spruce concealment arc (no awkward sloped wall logs!)
        self.place_boulder(cx - 7, cz - 4, radius=2.2, height=1, seed=511)
        self.place_boulder(cx + 6, cz - 4, radius=1.9, height=1, seed=512)
        self.place_spruce_tree(cx - 7, cz + 5, height=10, seed=513)
        self.place_spruce_tree(cx + 7, cz + 4, height=9, seed=514)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    def build_site_6_east_concrete_yard(self):
        """Site 6: Abandoned Soviet concrete/JBI staging yard on the open eastern plain (-4956, 2402)."""
        cx, cz = -4956, 2402
        self.reserve(cx, cz, 14.0)
        py = self._level_zone_pad(cx, cz, 7, 6, ["gravel", "coarse_dirt", "cobblestone", "mossy_cobblestone"], seed=606)
        y = py + 1
        site = "east_jbi_yard"

        # Iconic Soviet PO-2 concrete fence (north edge: x=cx-6..cx+4, z=cz-5) with broken gap
        for x in range(cx - 6, cx + 5):
            if x in (cx - 1, cx):
                # Collapsed breach in fence
                self.put((x, y, cz - 5), state("cobblestone_slab", type="bottom", waterlogged="false"))
                continue
            is_pillar = (x - (cx - 6)) % 4 == 0
            self.put((x, y, cz - 5), state("gray_wool" if is_pillar else "brown_terracotta"))
            self.put((x, y + 1, cz - 5), state("gray_wool" if is_pillar else "brown_terracotta"))
            if is_pillar or x != cx + 1:
                self.put((x, y + 2, cz - 5), state("stone_brick_slab", type="bottom", waterlogged="false") if not is_pillar else state("gray_wool"))

        # Paired full-depth rusty olive shipping container (two sfz_jizhuangx_1 back-to-back -> 3x3x3m!)
        self.place_zcraft("sfz_jizhuangx_1", cx - 4, cz - 1, "south", y_override=y, base_mat="cobblestone", site=site, role="Ржавый контейнер (часть 1)")
        self.place_zcraft("sfz_jizhuangx_1", cx - 4, cz + 1, "north", y_override=y, base_mat="cobblestone", site=site, role="Ржавый контейнер (часть 2)")

        # Construction materials & tactical cover
        self.place_zcraft("sfz_diancangbandui", cx - 1, cz, "west", y_override=y, base_mat="gravel", site=site, role="Стопка поддонов")
        self.place_zcraft("sfz_gangjingdui", cx + 2, cz - 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Штабель двутавров")
        self.place_zcraft("sfz_mubandui", cx + 4, cz + 1, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Штабель досок")
        self.place_zcraft("sfz_shizuandui", cx + 1, cz + 3, "north", y_override=y, base_mat="gravel", site=site, role="Куча шлакоблоков")
        self.place_zcraft("sfz_shuiniguan", cx - 4, cz + 4, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Бетонная труба")
        self.place_zcraft("sfz_fadianji", cx + 4, cz - 3, "west", y_override=y, base_mat="cobblestone", site=site, role="Дизель-генератор")
        self.place_zcraft("you_tong_1", cx + 1, cz - 3, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Пирамида бочек ГСМ")
        self.place_zcraft("sfz_tieluzhang", cx - 6, cz + 3, "south", y_override=y, base_mat="gravel", site=site, role="Противотанковый ёж")
        self.place_zcraft("sfz_lantiepiweilan", cx + 6, cz - 1, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавый профлист")
        self.place_zcraft("conwallblocker_2", cx - 1, cz + 5, "north", y_override=y, base_mat="gravel", site=site, role="Бетонный блок ФБС")
        # Rubble & debris
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx - 1, cz - 4, "south", y_override=y, base_mat="cobblestone", site=site, role="Битый кирпич у пролома")
        self.place_zcraft("sfz_laji_5", cx + 3, cz + 3, "east", y_override=y, base_mat="gravel", site=site, role="Строительный хлам")
        self.place_zcraft("sfz_lajidai", cx + 5, cz - 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Мусорный мешок")

        self.place_boulder(cx - 9, cz - 4, radius=2.2, height=2, seed=611)
        self.place_shrub(cx + 8, cz - 4, seed=612)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    def build_site_7_se_pond_and_pier(self):
        """Site 7: Ecological overhaul of the bare SE pond (-5040, 2645) + weathered wooden pier + stalker spot."""
        self.reserve(-5032, 2660, 22.0)
        site = "se_forest_pond"
        pond_water = [
            (x, z) for (x, z) in self.water_cols
            if -5055 <= x <= -5008 and 2640 <= z <= 2682
        ]
        pond_set = set(pond_water)
        rng = random.Random(707)

        # 1. Paint asymmetric muddy/podzol shoreline & add clustered reeds (NEVER a uniform ring!) + sparse lily pads
        shore_ring = set()
        for wx, wz in pond_water:
            # Sparse natural lily pad clusters near banks, not covering entire open basin
            near_edge = any((wx + d[0], wz + d[1]) not in pond_set for d in ((2, 0), (-2, 0), (0, 2), (0, -2)))
            if near_edge and det_hash(wx, wz, 71) < 0.11 and fbm2(wx * 0.5, wz * 0.5, 17.0) > 0.1 and self.name((wx, 63, wz)) == "minecraft:air":
                self.put((wx, 63, wz), state("lily_pad"))
                self.features["lily_pads"] += 1
            elif det_hash(wx, wz, 72) < 0.06 and self.name((wx, 61, wz)) == "minecraft:water" and self.name((wx, 60, wz)) not in AIR | {"minecraft:water"}:
                self.put((wx, 61, wz), state("seagrass"), allow_water_replace=True)
            for dx in range(-3, 4):
                for dz in range(-3, 4):
                    q = (wx + dx, wz + dz)
                    if q not in pond_set and q in self.surf and self.surf[q][2] in SOIL:
                        shore_ring.add((q[0], q[1], math.hypot(dx, dz)))

        seen_s = set()
        for sx, sz, dist in sorted(shore_ring, key=lambda t: t[2]):
            if (sx, sz) in seen_s:
                continue
            seen_s.add((sx, sz))
            h = det_hash(sx, sz, 73)
            clump = fbm2(sx * 0.42, sz * 0.42, 88.0)
            if dist <= 1.5:
                # Asymmetric muddy/podzol banks instead of uniform grey ring
                if clump > -0.15:
                    mat = "coarse_dirt" if clump > 0.35 else "podzol"
                    self.paint_ground(sx, sz, mat, pond_ok=True)
                # Clustered reeds in 3-4 distinct natural clumps with wide open gaps!
                s = self.surf.get((sx, sz))
                adj_w = any((sx + d[0], sz + d[1]) in pond_set for d in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                if adj_w and s and s[0] == 62 and s[1] != FRAME and clump > 0.22 and h < 0.68 and not (-5045 <= sx <= -5033 and 2648 <= sz <= 2657):
                    cane_h = 2 if det_hash(sx, sz, 74) < 0.65 else 3
                    if all(self.name((sx, 63 + k, sz)) == "minecraft:air" for k in range(cane_h)):
                        for k in range(cane_h):
                            self.put((sx, 63 + k, sz), state("sugar_cane", age="0"))
                        self.features["reeds"] += 1
            elif dist <= 3.0 and clump > 0.25:
                self.paint_ground(sx, sz, "podzol", pond_ok=True)
                if h < 0.28:
                    self.place_plant_safe(sx, sz, "large_fern" if h < 0.1 else "fern", pond_ok=True)

        # 2. Weathered wooden pier with SLENDER spruce_fence pilings underneath & clear walkable plank deck at Y=63
        for px in range(-5043, -5034):
            for pz in (2652, 2653, 2654):
                # Slight weathering: 1 broken corner plank at far tip
                if px == -5035 and pz == 2652:
                    continue
                # Slender underwater spruce_fence pilings at Y=60..62 (NOT giant 1m logs blocking deck!)
                if pz in (2652, 2654) and px in (-5042, -5039, -5036):
                    for py_p in range(60, 63):
                        cn = self.name((px, py_p, pz))
                        if cn in AIR | PLANTS | {"minecraft:water"} | SOIL or self.is_natural_frame((px, py_p, pz)):
                            self.put((px, py_p, pz), state("spruce_fence", waterlogged="true" if py_p <= 62 else "false"), allow_water_replace=True)
                if self.name((px, 63, pz)) in AIR | PLANTS:
                    self.put((px, 63, pz), state("spruce_slab", type="bottom", waterlogged="false"))
        self.features["pond_pier"] += 1

        # 3. Lakeside stalker camp spot on NW dry bank (-5046, 2652)
        cx, cz = -5046, 2652
        py = self._level_zone_pad(cx, cz, 3, 3, ["coarse_dirt", "podzol"], seed=709, pond_ok=True)
        y = py + 1
        self.place_zcraft("sfz_gouhuo", cx, cz, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Кострище у озерца", pond_ok=True)
        self.place_zcraft("sfz_youtong", cx - 2, cz - 2, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавая бочка у причала", pond_ok=True)
        self.place_zcraft("sfz_heisebeibao", cx - 1, cz + 2, "east", y_override=y, base_mat="podzol", site=site, role="Чёрный рюкзак", pond_ok=True)
        self.place_zcraft("sfz_dishangguantou_1", cx + 1, cz + 1, "north", y_override=y, base_mat="coarse_dirt", site=site, role="Консервы у воды", pond_ok=True)
        self.place_zcraft("sfz_shuipinglaji", cx, cz - 2, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Бутылка у причала", pond_ok=True)
        self.place_zcraft("sfz_dishangsanluodemuban", cx + 2, cz - 1, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Старые доски причала", pond_ok=True)

        # Low-slung boulders & spruces around pond (no awkward sloped wall logs!)
        self.place_boulder(-5048, 2662, radius=2.1, height=1, seed=720, pond_ok=True)
        self.place_boulder(-5020, 2645, radius=1.9, height=1, seed=721, pond_ok=True)
        self.place_spruce_tree(-5050, 2644, height=10, seed=723, pond_ok=True)
        self.place_spruce_tree(-5015, 2652, height=9, seed=724, pond_ok=True)
        self.place_dead_spruce(-5022, 2678, height=3, seed=725, pond_ok=True)
        self.sites_summary[site] = {"center": [-5038, 62, 2656], "water_cols": len(pond_water)}

    def build_site_8_se_trench_line(self):
        """Site 8: Deep zig-zag defensive combat trench with continuous Soviet sandbag parapet (-4996, 2714)."""
        cx, cz = -4996, 2714
        self.reserve(cx, cz, 14.0)
        py = self._level_zone_pad(cx, cz, 9, 5, ["coarse_dirt", "podzol"], seed=808)
        y = py + 1
        site = "se_trench_line"

        # Pronounced zig-zag combat trench (2 blocks wide, dug 1.5-2 blocks deep with rear exit steps!)
        trench_cells = set()
        for x in range(cx - 7, cx - 2):
            trench_cells.add((x, cz + 1))
            trench_cells.add((x, cz + 2))
        for x in range(cx - 3, cx + 2):
            trench_cells.add((x, cz - 1))
            trench_cells.add((x, cz))
            trench_cells.add((x, cz + 1))
        for x in range(cx + 1, cx + 8):
            trench_cells.add((x, cz - 2))
            trench_cells.add((x, cz - 1))

        for tx, tz in sorted(trench_cells):
            if self.name((tx, py - 2, tz)) in AIR | PLANTS | SOIL or self.is_natural_frame((tx, py - 2, tz)):
                self.put((tx, py - 2, tz), state("dirt"))
            if self.name((tx, py - 1, tz)) in AIR | PLANTS | SOIL or self.is_natural_frame((tx, py - 1, tz)):
                self.put((tx, py - 1, tz), state("coarse_dirt"))
            self.put((tx, py, tz), state("air"))
            self.put((tx, py + 1, tz), state("air"))
            self.surf[(tx, tz)] = (py - 1, "minecraft:coarse_dirt", "minecraft:coarse_dirt")
            if (tx % 2 == 0) and (tx, tz) not in {(cx - 5, cz + 1), (cx + 4, cz - 1)}:
                self.put((tx, py, tz), state("spruce_slab", type="bottom", waterlogged="false"))

        # Timber revetment + continuous raised Soviet sandbag & earthen parapet (2 blocks effective combat cover!)
        for tx, tz in trench_cells:
            for dx, dz in ((0, -1), (0, 1), (-1, 0), (1, 0)):
                nx, nz = tx + dx, tz + dz
                if (nx, nz) in trench_cells:
                    continue
                ax = "x" if dz != 0 else "z"
                if self.name((nx, py, nz)) in SOIL | AIR | PLANTS or self.is_natural_frame((nx, py, nz)):
                    self.put((nx, py, nz), state("spruce_wood", axis=ax))
                # Continuous forward parapet along north rim (dz == -1): authentic Soviet sandbags (sponge) + earth mound
                if dz == -1:
                    if self.name((nx, py + 1, nz)) in AIR | PLANTS:
                        self.put((nx, py + 1, nz), state("sponge" if (nx % 3 != 0) else "coarse_dirt"))
                    if det_hash(nx, nz, 81) < 0.75 and self.name((nx, py + 1, nz - 1)) in AIR | PLANTS:
                        self.put((nx, py + 1, nz - 1), state("coarse_dirt"))
                        self.surf[(nx, nz - 1)] = (py + 1, "minecraft:coarse_dirt", "minecraft:coarse_dirt")

        # Barbed wire apron 4 blocks north of trench
        for wx, wz in ((cx - 6, cz - 3), (cx - 1, cz - 5), (cx + 4, cz - 6), (cx + 7, cz - 5)):
            self.place_zcraft("tie_si_wang_1", wx, wz, "east", base_mat="coarse_dirt", site=site, role="Проволочное заграждение")
        # Inside trench & rear apron (cold rusty burn barrel sfz_ranhaodetietong instead of bright glowing orange firebarrol_2!)
        self.place_zcraft("sfz_csdanyaoxiang", cx - 5, cz + 1, "south", y_override=py, base_mat="coarse_dirt", site=site, role="Патронный ящик в окопе")
        self.place_zcraft("wu_zi_xiang_7", cx + 4, cz - 1, "south", y_override=py, base_mat="coarse_dirt", site=site, role="Ящик в нише окопа")
        self.place_zcraft("sfz_ranhaodetietong", cx - 2, cz + 4, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавая бочка-кострище")
        self.place_zcraft("sfz_youtong", cx + 3, cz + 1, "west", y_override=y, base_mat="coarse_dirt", site=site, role="Ржавая бочка")
        self.place_zcraft("sfz_dishangsanluodemuban", cx + 1, cz + 3, "east", y_override=y, base_mat="coarse_dirt", site=site, role="Доски настила")
        self.place_zcraft("sfz_laji_4", cx - 1, cz + 3, "north", y_override=y, base_mat="coarse_dirt", site=site, role="Мусор у позиции")
        self.place_zcraft("sfz_laji_5", cx + 5, cz + 1, "south", y_override=y, base_mat="coarse_dirt", site=site, role="Раздавленный ящик")

        self.place_dead_spruce(cx - 10, cz - 2, height=2, seed=811)
        self.place_boulder(cx + 10, cz + 3, radius=2.1, height=1, seed=812)
        self.sites_summary[site] = {"center": [cx, py, cz]}

    # ------------------------------------------------------------------
    # LAYER 3: GLOBAL NATURAL LANDSCAPE & TACTICAL COVER PASS
    # ------------------------------------------------------------------
    def build_global_natural_pass(self):
        # 1. Clustered spruce groves in the largest bare expanses (keeping open meadows & sightlines!)
        grove_centers = [
            # Northern plain (west of helicopter & north ridge)
            (-5220, 2195, 4), (-5192, 2145, 5), (-5145, 2140, 4), (-5098, 2145, 4),
            # NE open plain (east of Electra Hill, north of rail)
            (-4930, 2235, 5), (-4910, 2185, 4), (-4892, 2265, 3),
            # NW plain east of Granit road
            (-5438, 2252, 4), (-5386, 2292, 4), (-5412, 2348, 3),
            # West corridor between Western Marsh & SW road
            (-5466, 2465, 4), (-5464, 2555, 4), (-5440, 2448, 3),
            # Central open valley accents (framing NII / road without blocking views)
            (-5262, 2498, 3), (-5198, 2525, 4), (-5068, 2528, 3),
            # Eastern open field (between NII, East Spawn, Carousel)
            (-4988, 2376, 4), (-4918, 2468, 4), (-4838, 2418, 4), (-4845, 2486, 3),
            # Huge Southeastern meadow (around pond & trenches & south ridge)
            (-5072, 2718, 5), (-5032, 2762, 5), (-4964, 2668, 4), (-4954, 2748, 5),
            (-5002, 2808, 4), (-5095, 2812, 4), (-5152, 2786, 4), (-4928, 2634, 3),
        ]
        for gi, (gx, gz, count) in enumerate(grove_centers):
            rng = random.Random(2000 + gi * 37)
            for k in range(count):
                ang = rng.uniform(0, math.tau)
                dist = rng.uniform(0.0, 14.0) if k > 0 else 0.0
                tx = int(round(gx + math.cos(ang) * dist))
                tz = int(round(gz + math.sin(ang) * dist))
                if not self.is_clear_of_reserved(tx, tz, 4.0):
                    continue
                h = rng.randint(7, 13)
                self.place_spruce_tree(tx, tz, height=h, seed=3000 + gi * 100 + k)
            # 2-3 understory shrubs around each grove edge
            for s in range(3):
                ang = rng.uniform(0, math.tau)
                dist = rng.uniform(6.0, 16.0)
                sx = int(round(gx + math.cos(ang) * dist))
                sz = int(round(gz + math.sin(ang) * dist))
                if self.is_clear_of_reserved(sx, sz, 3.0):
                    self.place_shrub(sx, sz, seed=4000 + gi * 100 + s)

        # 2. Tactical boulders, dead spruces, fallen logs, and solitary meadow shrubs across open fields
        # Scan Agroprom on a 24x24 jittered grid so spacing is organic and never repetitive
        for gx in range(self.xmin + 12, self.xmax - 12, 24):
            for gz in range(self.zmin + 12, self.zmax - 12, 24):
                jx = gx + int((det_hash(gx, gz, 501) - 0.5) * 18)
                jz = gz + int((det_hash(gx, gz, 502) - 0.5) * 18)
                if self.is_protected_zone(jx, jz, allow_near_road=False):
                    continue
                if not self.is_clear_of_reserved(jx, jz, 5.0):
                    continue
                if self.has_tree_near(jx, jz, 5) or self.has_struct_or_road_near(jx, jz, 4):
                    continue
                # Only populate open bare stretches
                roll = det_hash(jx, jz, 503)
                seed = (jx * 73856093 ^ jz * 19349663) & 0x7FFFFFFF
                if roll < 0.24:
                    # Glacial boulder outcrop (great open-field firefight cover!)
                    r = 1.6 + det_hash(jx, jz, 504) * 1.4
                    h = 1 if r < 2.1 else 2
                    self.place_boulder(jx, jz, radius=r, height=h, seed=seed)
                elif roll < 0.40:
                    # Fallen spruce log + stump
                    ax = "x" if det_hash(jx, jz, 505) < 0.5 else "z"
                    ln = 4 + int(det_hash(jx, jz, 506) * 3)
                    self.place_fallen_log(jx, jz, axis=ax, length=ln, seed=seed)
                elif roll < 0.52:
                    # Stark dead spruce snag
                    dh = 4 + int(det_hash(jx, jz, 507) * 4)
                    self.place_dead_spruce(jx, jz, height=dh, seed=seed)
                elif roll < 0.72:
                    # Low meadow shrub cluster (1-2 shrubs)
                    self.place_shrub(jx, jz, seed=seed)
                    if det_hash(jx, jz, 508) < 0.45:
                        self.place_shrub(jx + 3, jz + 2, seed=seed + 13)

        # 3. Natural multi-octave soil variation & clustered wild flora across open Agroprom
        # Paint subtle organic patches of moss_block, podzol, coarse_dirt on bare grass (no uniform noise!)
        for (x, z), (y, raw_n, eff_n) in list(self.surf.items()):
            if eff_n != "minecraft:grass_block":
                continue
            if (x, z) in self.has_struct_col or (x, z) in self.road_cols or (x, z) in self.water_cols:
                continue
            if self.is_protected_zone(x, z, allow_near_road=True):
                continue
            if not self.is_clear_of_reserved(x, z, 2.0):
                continue

            n_patch = fbm2(x * 0.45, z * 0.45, 9.2)
            n_fine = fbm2(x * 1.15, z * 1.15, 21.7)
            h = det_hash(x, z, 601)

            # Smooth cohesive organic soil blobs (NO checkerboard random per-block flips!)
            if n_patch > 0.62 and n_fine > 0.20:
                if self.paint_ground(x, z, "podzol"):
                    self.features["soil_patches"] += 1
            elif n_patch < -0.64 and n_fine > 0.25:
                if self.paint_ground(x, z, "coarse_dirt"):
                    self.features["soil_patches"] += 1

            # Clustered wild tall grass & ferns on green slopes (NO dead_bush confetti on grass!)
            if (x, z) not in self.has_tree_col:
                flora_wave = fbm2(x * 0.85, z * 0.85, 44.3)
                if flora_wave > 0.46 and h < 0.14:
                    p_roll = det_hash(x, z, 602)
                    if p_roll < 0.50:
                        self.place_plant_safe(x, z, "tall_grass")
                    elif p_roll < 0.78:
                        self.place_plant_safe(x, z, "fern")
                    else:
                        self.place_plant_safe(x, z, "large_fern")

    def fix_nii_skybridge_and_corridor(self):
        """Fix two user-reported defects in NII 2F West Corridor & Skybridge Gallery:
        1. Unblock the 1-block-tall exit at X=-5134, Z=2354..2355 (open Y=77 -> full 2x2 passage)
           and add smooth step-up stairs on the bridge side (X=-5133, Y=75, Z=2354..2355).
        2. Remove the eye-level horizontal chain across the bridge (X=-5133..-5119, Y=77, Z=2354).
        3. Rebuild both skybridge window walls (X=-5133..-5119, Z=2352 & 2357, Y=75..78) with
           continuous structural ribs (gray_wool) and clean 2x2 industrial glass bays (ice),
           eliminating the misaligned gaps and floating cyan_concrete blocks.
        """
        # 1. Unblock doorway between West Corridor (floor Y=75, feet Y=76..77) and Skybridge (floor Y=74)
        for z in (2354, 2355):
            self.put((-5134, 75, z), state("chiseled_stone_bricks"), allow_nii_bridge_fix=True)
            self.put((-5134, 76, z), state("air"), allow_nii_bridge_fix=True)
            self.put((-5134, 77, z), state("air"), allow_nii_bridge_fix=True)
            self.put(
                (-5133, 75, z),
                state("stone_brick_stairs", facing="west", half="bottom", shape="straight", waterlogged="false"),
                allow_nii_bridge_fix=True,
            )
            self.put((-5133, 76, z), state("air"), allow_nii_bridge_fix=True)
            self.put((-5133, 77, z), state("air"), allow_nii_bridge_fix=True)
        self.features["nii_corridor_exit_fixed"] += 1

        # 2. Remove eye-level horizontal chain running down the bridge center
        for x in range(-5133, -5118):
            if self.name((x, 77, 2354)) == "minecraft:chain":
                self.put((x, 77, 2354), state("air"), allow_nii_bridge_fix=True)
                self.features["nii_bridge_chain_removed"] += 1

        # 3. Rebuild symmetrical 2x2 industrial window bays & continuous vertical ribs on Z=2352 and Z=2357
        for x in range(-5133, -5118):
            is_rib = ((x + 5133) % 3 == 0)
            for z in (2352, 2357):
                if is_rib:
                    for y in (75, 76, 77, 78):
                        self.put((x, y, z), state("gray_wool"), allow_nii_bridge_fix=True)
                else:
                    self.put((x, 75, z), state("cyan_terracotta"), allow_nii_bridge_fix=True)
                    self.put((x, 76, z), state("ice"), allow_nii_bridge_fix=True)
                    self.put((x, 77, z), state("ice"), allow_nii_bridge_fix=True)
                    self.put((x, 78, z), state("nether_bricks"), allow_nii_bridge_fix=True)
                self.features["nii_bridge_window_cols_fixed"] += 1

    def build(self):
        # Smooth the sawtooth waffle hillside north of Kissel swamp first
        self.smooth_kissel_north_slope()
        # Fix NII West Corridor exit & Skybridge windows
        self.fix_nii_skybridge_and_corridor()
        # Reserve & build all 8 authored micro-POIs so natural scatter cleanly frames them
        self.build_site_1_north_checkpoint()
        self.build_site_2_central_bus_stop()
        self.build_site_3_roadside_wreck()
        self.build_site_4_nw_irrigation_yard()
        self.build_site_5_west_marsh_camp()
        self.build_site_6_east_concrete_yard()
        self.build_site_7_se_pond_and_pier()
        self.build_site_8_se_trench_line()
        # Next: Soviet power lines & road verges/trails
        self.build_power_lines()
        self.build_road_verges_and_trails()
        # Finally: organic spruce groves, boulders, fallen logs, deadwood, soil & flora across all bare fields
        self.build_global_natural_pass()


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    world_path = WORLD_DEFAULT
    template_path = TEMPLATE_DEFAULT
    backups_dir = BACKUPS_DEFAULT
    lock_path = world_path / "session.lock"

    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(world_path)
            plan = AgropromOpenPlan(view)
            try:
                plan.build()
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

                # Verify exact byte-for-byte NBT round-trip on every touched chunk
                for cx, cz in halo:
                    plan.view.root(cx * 16, cz * 16)
                    reg_path = Path(plan.view.originals[cx, cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

                prop_counts = Counter(p["id"] for p in plan.prop_log)
                summary = {
                    "world": str(world_path),
                    "applied": False,
                    "game_tested": False,
                    "cells_changed": len(journal),
                    "geometry_chunks": len(geometry),
                    "lighting_halo_chunks": len(halo - geometry),
                    "features": dict(plan.features),
                    "props_placed": len(plan.prop_log),
                    "props_skipped": len(plan.skipped_props),
                    "skipped_details": plan.skipped_props,
                    "prop_counts": dict(sorted(prop_counts.items())),
                    "sites": plan.sites_summary,
                }

                backups_dir.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix="agro-open-stage-", dir=backups_dir) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage)
                    for raw in paths:
                        refresh_chunk_timestamps(
                            stage / Path(raw).name,
                            [c for c in changes if plan.view.originals[c][0] == raw],
                        )
                    summary["regions"] = sorted(Path(r).name for r in paths)
                    if not apply:
                        print("DRY_RUN_VERIFIED")
                        print(json.dumps(summary, ensure_ascii=False, indent=2))
                        return summary

                    assert len(plan.skipped_props) == 0, f"Refusing apply with skipped props: {plan.skipped_props}"
                    original_hashes = world_hashes(world_path)
                    template_hashes = world_hashes(template_path) if template_path.exists() else None
                    backup = backups_dir / ("agroprom-open-areas-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                    backup.mkdir(parents=True, exist_ok=True)
                    originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                    summary.update(
                        backup=str(backup),
                        original_sha256={str(p): digest(p) for p in originals},
                        final_sha256={str(p): digest(stage / p.name) for p in originals},
                    )
                    for p, raw in originals.items():
                        assert p.read_bytes() == raw, f"Source region mutated: {p}"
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
                        for p, raw in originals.items():
                            assert p.read_bytes() == raw
                        for p in originals:
                            fd, tmp_name = tempfile.mkstemp(prefix=".agro-", suffix=".tmp", dir=p.parent)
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

                        # Re-read and verify every modified block & BlockEntity + untouched chunks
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
                    print("APPLIED_AND_VERIFIED")
                    print(json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary
            finally:
                plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true", help="Write verified changes to saves/projecty-world")
    args = ap.parse_args()
    run(apply=args.apply)
