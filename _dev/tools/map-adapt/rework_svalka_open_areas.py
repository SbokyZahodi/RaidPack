"""Phase 3 visual & tactical overhaul of Svalka open areas in saves/projecty-world.

Adds:
1. Soviet power line (ЛЭП) network along Svalka's arterial roads (with raidpack:bunker_cable
   hanging wire remnants, zero minecraft:chain, and broken snapped poles).
2. Weathered road verges along stone roads + organic dirt trails connecting micro-POIs.
3. 8 authored Soviet/S.T.A.L.K.E.R. tactical micro-POIs in Svalka's emptiest open sectors
   (strictly outside all 22 landmarks, 5 anomaly polygons, spawns, exfils, and POIs):
   - Site 1: East Highway Soviet Bus Stop (-3740, 2132)
   - Site 2: West Highway Road Ambush & Supply Trailer (-4555, 2285)
   - Site 3: North-Central Scrap Weighbridge & Check-Post (-4290, 2090)
   - Site 4: NE Field Transformer Substation (KTP) & Downed Pylon (-3840, 2100)
   - Site 5: East-Central JBI & Scrap Sorting Yard (-3810, 2280)
   - Site 6: South-Central Defensive Field Trench Line (-4015, 2480)
   - Site 7: SW Forest Stalker Camp & Stash (-4445, 2315)
   - Site 8: Rail Bridge Trackman Maintenance Post (-3990, 2415)
4. Global natural layer: clustered conical spruce groves (spruce_wood + full spruce_leaves),
   sprawling shrubs, weathered stumps, flat-grounded fallen logs, watertight low FramedBlocks
   boulders, organic podzol/coarse_dirt variation, and clustered ferns/tall grass.

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock, staged MCA
files, SHA-256 backup + block journal + template integrity check.
Never modifies the protected character template (minecraft/projecty/projecty-world).
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
from datetime import datetime, timezone
import gzip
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
import smooth_svalka_wide as ssw  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
BACKUPS_DEFAULT = REPO_ROOT / "_dev/backups"
ZONES_JSON = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"
FRAME = "framedblocks:framed_collapsible_block"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern",
    "minecraft:large_fern", "minecraft:dead_bush", "minecraft:dandelion",
    "minecraft:poppy", "minecraft:oxeye_daisy", "minecraft:cornflower",
    "minecraft:azure_bluet", "minecraft:vine", "minecraft:sugar_cane",
    "minecraft:lily_pad", "minecraft:seagrass", "minecraft:tall_seagrass",
    "minecraft:brown_mushroom", "minecraft:red_mushroom",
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
    "minecraft:coal_block", "minecraft:barrel", "minecraft:chain",
    "minecraft:melon", "minecraft:bone_block", "minecraft:green_terracotta",
    "minecraft:blackstone", "minecraft:polished_blackstone",
    "minecraft:spruce_door", "minecraft:birch_door", "minecraft:jungle_door",
    "minecraft:acacia_door", "minecraft:dark_oak_door",
}
BANNED_ZCRAFT_PROPS = {"sfz_cslupai_2", "sfz_cslupai_3"}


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


class SvalkaOpenPlan:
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

        zones_data = json.loads(ZONES_JSON.read_text(encoding="utf-8"))
        self.boundary_pts = None
        self.spawns: list[dict] = []
        self.pois: list[dict] = []
        self.excl_regions: list[dict] = []

        for o in zones_data["objects"]:
            oid = o["id"]
            if oid == "svalka_boundary":
                self.boundary_pts = o["points"]
            elif "svalka" in oid:
                if o.get("kind") == "point":
                    if o.get("type") == "spawn":
                        self.spawns.append(o["position"])
                    else:
                        self.pois.append(o["position"])
                elif o.get("kind") == "region":
                    self.excl_regions.append(o)

        assert self.boundary_pts is not None, "svalka_boundary not found in raidpack_zones.json"
        self.xmin = max(-4649, min(p["x"] for p in self.boundary_pts))
        self.xmax = min(-3553, max(p["x"] for p in self.boundary_pts))
        self.zmin = min(p["z"] for p in self.boundary_pts)
        self.zmax = max(p["z"] for p in self.boundary_pts)
        self.static_anoms = self._load_static_anomalies()

        # Explicit protected landmark boxes from smooth_svalka_wide + expanded Gornilo safety box
        self.protected_boxes: list[tuple[int, int, int, int]] = [
            (x0 - 4, x1 + 4, z0 - 4, z1 + 4) for x0, x1, z0, z1, _ in ssw.PROTECTED_BOXES
        ]
        # Extra strict margin around expanded Gornilo lowland & Kissel basin & Carousel
        self.protected_boxes.append((-4542, -4396, 2002, 2184))  # Gornilo v4.1
        self.protected_boxes.append((-3642, -3572, 2033, 2096))  # Kissel v2.2
        self.protected_boxes.append((-3955, -3855, 2282, 2382))  # Trampoline Rocks
        self.protected_boxes.append((-3946, -3822, 1914, 2026))  # Dead Grove

        self.surf: dict[tuple[int, int], tuple[int, str, str]] = {}
        self.has_tree_col: set[tuple[int, int]] = set()
        self.has_struct_col: set[tuple[int, int]] = set()
        self.road_cols: set[tuple[int, int]] = set()
        self.water_cols: set[tuple[int, int]] = set()
        self.be_template: dict | None = None
        self._scan_svalka()

    def _load_static_anomalies(self) -> list[tuple[int, int, int, int]]:
        boxes = []
        p = self.view.world / "data/project_y_anomaly_placements.dat"
        if not p.exists():
            return boxes
        root = read_nbt(gzip.decompress(p.read_bytes()))[1]
        for a in get_list(get(root, "data"), "anomalies"):
            lo, hi = get(a, "min"), get(a, "max")
            x0, x1, z0, z1 = get(lo, "x"), get(hi, "x"), get(lo, "z"), get(hi, "z")
            if x1 >= -4660 and x0 <= -3540 and z1 >= 1840 and z0 <= 2720:
                boxes.append((x0, x1, z0, z1))
        return boxes

    def _scan_svalka(self):
        for cx in range(self.xmin // 16, self.xmax // 16 + 1):
            for cz in range(self.zmin // 16, self.zmax // 16 + 1):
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

    def in_svalka(self, x: int, z: int) -> bool:
        if x < -4649 or x > -3553:
            return False
        return inside(x + 0.5, z + 0.5, self.boundary_pts)

    def is_protected_zone(self, x: int, z: int, *, allow_near_road: bool = True) -> bool:
        if not self.in_svalka(x, z):
            return True
        for dx, dz in ((6, 0), (-6, 0), (0, 6), (0, -6)):
            if not self.in_svalka(x + dx, z + dz):
                return True
        for x0, x1, z0, z1 in self.protected_boxes:
            if x0 <= x <= x1 and z0 <= z <= z1:
                return True
        for sp in self.spawns:
            if math.hypot(x - sp["x"], z - sp["z"]) <= 18.0:
                return True
        for poi in self.pois:
            if math.hypot(x - poi["x"], z - poi["z"]) <= 12.0:
                return True
        for reg in self.excl_regions:
            typ = reg.get("type", "")
            lo, hi = reg["min"], reg["max"]
            pad = 16 if typ == "extraction" else 10
            if lo["x"] - pad <= x <= hi["x"] + pad and lo["z"] - pad <= z <= hi["z"] + pad:
                if reg.get("shape") == "polygon":
                    if inside(x + 0.5, z + 0.5, reg["points"]):
                        return True
                    for dx, dz in ((pad, 0), (-pad, 0), (0, pad), (0, -pad)):
                        if inside(x + dx + 0.5, z + dz + 0.5, reg["points"]):
                            return True
                else:
                    return True
        for x0, x1, z0, z1 in self.static_anoms:
            if x0 - 6 <= x <= x1 + 6 and z0 - 6 <= z <= z1 + 6:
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
    ):
        x, y, z = pos
        assert 56 <= y <= 118, f"Y out of bounds: {pos}"
        new_n = get(block, "Name")
        assert new_n not in FORBIDDEN_LIGHT_BLOCKS, f"Forbidden light: {new_n} at {pos}"
        assert new_n not in FORBIDDEN_VANILLA_BLOCKS, f"Forbidden vanilla: {new_n} at {pos}"
        assert not (new_n.startswith("minecraft:") and "sign" in new_n), f"Vanilla sign banned: {new_n}"

        orig = self.view.block(pos)
        orig_n = get(orig, "Name")
        old_be = self.view.entities.get(pos)

        assert not orig_n.startswith("examplemod:") and not orig_n.startswith("raidpack:"), f"Protected mod block {orig_n} at {pos}"
        assert not (orig_n.endswith("_leaves") or orig_n.endswith("_wood") or orig_n.endswith("_log")), f"Existing tree {orig_n} at {pos}"
        if orig_n not in AIR | PLANTS:
            if allow_soil_replace and (orig_n in SOIL or self.is_natural_frame(pos)):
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

    def paint_ground(self, x: int, z: int, material: str) -> bool:
        if self.is_protected_zone(x, z, allow_near_road=True):
            return False
        s = self.surf.get((x, z))
        if not s:
            return False
        y, raw_n, eff_n = s
        if y < 58 or y > 110:
            return False
        if eff_n not in SOIL or (x, z) in self.road_cols or (x, z) in self.has_struct_col:
            return False
        pos = (x, y, z)
        if pos in self.edits:
            return False
        if raw_n == FRAME:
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

    def flatten_pad_cell(self, x: int, z: int, target_y: int, top_mat: str) -> bool:
        if self.is_protected_zone(x, z, allow_near_road=True):
            return False
        if (x, z) in self.has_tree_col or (x, z) in self.has_struct_col or (x, z) in self.road_cols:
            return False
        s = self.surf.get((x, z))
        if not s:
            return False
        old_y, raw_n, eff_n = s
        if eff_n not in SOIL or abs(old_y - target_y) > 2:
            return False
        for cy in range(target_y + 1, max(old_y, target_y) + 4):
            cn = self.name((x, cy, z))
            if cn != "minecraft:air":
                if cn in PLANTS | SOIL or self.is_natural_frame((x, cy, z)):
                    self.put((x, cy, z), state("air"))
                else:
                    return False
        for fy in range(min(old_y, target_y) - 1, target_y):
            cn = self.name((x, fy, z))
            if cn in AIR | PLANTS or self.is_natural_frame((x, fy, z)):
                self.put((x, fy, z), state("dirt"))
        if self.name((x, target_y, z)) not in AIR | PLANTS | SOIL and not self.is_natural_frame((x, target_y, z)):
            return False
        self.put((x, target_y, z), state(top_mat, **({"snowy": "false"} if top_mat == "grass_block" else {})))
        self.surf[(x, z)] = (target_y, "minecraft:" + top_mat, "minecraft:" + top_mat)
        return True

    def _level_zone_pad(
        self,
        cx: int,
        cz: int,
        rx: int,
        rz: int,
        mat_fn,
    ) -> int:
        ys = []
        for x in range(cx - rx, cx + rx + 1):
            for z in range(cz - rz, cz + rz + 1):
                s = self.surf.get((x, z))
                if s and s[2] in SOIL:
                    ys.append(s[0])
        ys.sort()
        # Use lower quartile so leveled pads nestle into slopes without jutting out
        base_y = ys[len(ys) // 3] if ys else 72
        for x in range(cx - rx, cx + rx + 1):
            for z in range(cz - rz, cz + rz + 1):
                d = math.hypot((x - cx) / max(rx, 1), (z - cz) / max(rz, 1))
                if d <= 1.05:
                    mat = mat_fn(x, z, d)
                    self.flatten_pad_cell(x, z, base_y, mat)
                    self.has_struct_col.add((x, z))
        # Tapered organic dirt/gravel apron skirt outside pad so transition is natural
        for x in range(cx - rx - 1, cx + rx + 2):
            for z in range(cz - rz - 1, cz + rz + 2):
                if (x, z) in self.has_struct_col or (x, z) in self.has_tree_col:
                    continue
                d = math.hypot((x - cx) / max(rx, 1), (z - cz) / max(rz, 1))
                if 1.05 < d <= 1.26 and det_hash(x, z, 71) < 0.55:
                    self.paint_ground(x, z, "coarse_dirt" if det_hash(x, z, 72) < 0.72 else "gravel")
        return base_y

    def emit_framed_block(self, x: int, y: int, z: int, offsets: list[int], mat: str):
        """Emit a framed_collapsible_block (face=up) with exact [0..16] corner offsets."""
        assert self.be_template is not None
        assert all(0 <= o <= 16 for o in offsets), f"Invalid framed offsets {offsets}"
        if all(o == 0 for o in offsets):
            self.put((x, y, z), state(mat))
            return
        f_state = {
            "Name": (8, FRAME),
            "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
        }
        be = copy.deepcopy(self.be_template)
        be["id"] = (8, FRAME)
        be["x"] = (3, x)
        be["y"] = (3, y)
        be["z"] = (3, z)
        be["face"] = (3, 1)
        be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
        be["camo"][1]["state"] = (10, state(mat))
        self.put((x, y, z), f_state, be)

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
    ) -> bool:
        assert pid not in BANNED_ZCRAFT_PROPS, f"Banned prop {pid}"
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        ys = []
        for bx, bz in base_cols:
            if self.is_protected_zone(bx, bz, allow_near_road=True):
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

        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if self.is_protected_zone(q[0], q[2], allow_near_road=True):
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": "cell_protected"})
                return False
            qn = self.name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": f"occupied:{qn}@{q}"})
                return False

        # Ground EVERY base cell to a full solid block at py - 1
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            bn = self.name(below)
            if bn in AIR | PLANTS or self.is_natural_frame(below):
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
    # NATURAL PRIMITIVES (Spruces, shrubs, stumps, logs, Framed boulders)
    # ------------------------------------------------------------------
    def place_spruce_tree(self, tx: int, tz: int, height: int = 10, seed: int = 1, *, ignore_reserved: bool = False) -> bool:
        if self.is_protected_zone(tx, tz, allow_near_road=False):
            return False
        if not ignore_reserved and not self.is_clear_of_reserved(tx, tz, 4.0):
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
        if max(ys) - min(ys) > 2:
            return False
        base_y = min(ys)
        if base_y < 60 or base_y > 102:
            return False
        rng = random.Random(seed)
        for dy in range(2, height + 2):
            if self.name((tx, base_y + dy, tz)) not in AIR | PLANTS:
                return False

        def set_w(px: int, py: int, pz: int):
            if self.is_protected_zone(px, pz, allow_near_road=True):
                return
            cn = self.name((px, py, pz))
            if cn in AIR | PLANTS | SOIL or self.is_natural_frame((px, py, pz)):
                self.put((px, py, pz), state("spruce_wood", axis="y"))

        def set_l(px: int, py: int, pz: int):
            if self.is_protected_zone(px, pz, allow_near_road=True):
                return
            if self.name((px, py, pz)) in AIR | PLANTS:
                self.put((px, py, pz), state("spruce_leaves", distance="1", persistent="true", waterlogged="false"))

        set_w(tx, base_y - 2, tz)
        set_w(tx, base_y - 1, tz)
        set_w(tx, base_y, tz)
        for dy in range(1, height):
            set_w(tx, base_y + dy, tz)

        start_dy = 2 if height <= 8 else 3
        max_rad = 2.6 if height >= 11 else (2.2 if height >= 8 else 1.75)
        for dy in range(start_dy, height + 2):
            prog = (dy - start_dy) / max(height - start_dy, 1)
            tier = (dy - start_dy) % 3
            if dy >= height:
                set_l(tx, base_y + dy, tz)
                continue
            if dy == height - 1:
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
                    if math.hypot(dx, dz) <= rad + rng.uniform(-0.18, 0.22):
                        set_l(tx + dx, base_y + dy, tz + dz)

        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if dx * dx + dz * dz <= 5 and rng.random() < 0.65:
                    self.paint_ground(tx + dx, tz + dz, "podzol" if rng.random() < 0.65 else "coarse_dirt")

        self.has_tree_col.add((tx, tz))
        self.features["spruce_trees"] += 1
        return True

    def _frame_near_full(self, x: int, y: int, z: int, max_off: int = 4) -> bool:
        be = self.bes.get((x, y, z)) or self.view.entities.get((x, y, z))
        if not be or get(be, "face", 1) != 1 or "offsets" not in be:
            return False
        off = get(be, "offsets", 0)
        return all(((off >> (5 * i)) & 31) <= max_off for i in range(4))

    def place_shrub(self, sx: int, sz: int, seed: int = 1) -> bool:
        if self.is_protected_zone(sx, sz, allow_near_road=False):
            return False
        if self.has_struct_or_road_near(sx, sz, 2) or (sx, sz) in self.has_tree_col:
            return False
        s = self.surf.get((sx, sz))
        if not s or s[2] not in SOIL:
            return False
        y0 = s[0]
        if y0 < 58 or y0 > 108:
            return False
        if s[1] == FRAME and not self._frame_near_full(sx, y0, sz, 4):
            return False
        if self.name((sx, y0 + 1, sz)) not in AIR | PLANTS:
            return False
        rng = random.Random(seed)
        leaf_type = "spruce_leaves" if rng.random() < 0.80 else "oak_leaves"
        self.put((sx, y0 + 1, sz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        if rng.random() < 0.35 and self.name((sx, y0 + 2, sz)) in AIR | PLANTS:
            self.put((sx, y0 + 2, sz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)]
        rng.shuffle(dirs)
        for dx, dz in dirs[: rng.randint(1, 2)]:
            ns = self.surf.get((sx + dx, sz + dz))
            if not ns or ns[2] not in SOIL or abs(ns[0] - y0) > 1:
                continue
            if ns[1] == FRAME and not self._frame_near_full(sx + dx, ns[0], sz + dz, 4):
                continue
            ly = ns[0] + 1
            if self.name((sx + dx, ly, sz + dz)) in AIR | PLANTS and not self.is_protected_zone(sx + dx, sz + dz, allow_near_road=True):
                self.put((sx + dx, ly, sz + dz), state(leaf_type, distance="1", persistent="true", waterlogged="false"))
        self.has_tree_col.add((sx, sz))
        self.features["shrubs"] += 1
        return True

    def place_dead_spruce(self, tx: int, tz: int, seed: int = 1) -> bool:
        if self.is_protected_zone(tx, tz, allow_near_road=False):
            return False
        if self.has_tree_near(tx, tz, 3) or self.has_struct_or_road_near(tx, tz, 2):
            return False
        ys = [self.surf[(tx + dx, tz + dz)][0] for dx in (-1, 0, 1) for dz in (-1, 0, 1) if (tx + dx, tz + dz) in self.surf and self.surf[(tx + dx, tz + dz)][2] in SOIL]
        if len(ys) < 9 or max(ys) - min(ys) > 1:
            return False
        base_y = min(ys)
        if base_y < 59 or base_y > 106:
            return False
        rng = random.Random(seed)
        stump_h = rng.randint(1, 3)
        for dy in range(1, stump_h + 2):
            if self.name((tx, base_y + dy, tz)) not in AIR | PLANTS:
                return False

        def sw(px: int, py: int, pz: int, ax: str = "y"):
            if not self.is_protected_zone(px, pz, allow_near_road=True):
                cn = self.name((px, py, pz))
                if cn in AIR | PLANTS | SOIL or self.is_natural_frame((px, py, pz)):
                    self.put((px, py, pz), state("spruce_wood", axis=ax))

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

    def place_fallen_log(self, x0: int, z0: int, axis: str = "x", length: int = 5, seed: int = 1, *, allow_near_road: bool = False) -> bool:
        dx, dz = (1, 0) if axis == "x" else (0, 1)
        cols = [(x0 + dx * i, z0 + dz * i) for i in range(length)]
        ys = []
        for cx, cz in cols:
            if self.is_protected_zone(cx, cz, allow_near_road=allow_near_road):
                return False
            if (cx, cz) in self.has_tree_col or (cx, cz) in self.has_struct_col or (cx, cz) in self.road_cols or (cx, cz) in self.water_cols:
                return False
            s = self.surf.get((cx, cz))
            if not s or s[2] not in SOIL or s[1] == FRAME:
                return False
            ys.append(s[0])
        if max(ys) != min(ys):
            return False
        log_y = ys[0] + 1
        if log_y < 58 or log_y > 108:
            return False
        for cx, cz in cols:
            if self.name((cx, log_y, cz)) not in AIR | PLANTS:
                return False
        rng = random.Random(seed)
        for cx, cz in cols:
            self.put((cx, log_y, cz), state("spruce_wood", axis=axis))
            self.has_tree_col.add((cx, cz))
            for side in (-1, 1):
                sx, sz = cx + dz * side, cz + dx * side
                if rng.random() < 0.45 and not self.is_protected_zone(sx, sz, allow_near_road=True):
                    ss = self.surf.get((sx, sz))
                    if ss and self.name((sx, ss[0] + 1, sz)) == "minecraft:air":
                        self.put((sx, ss[0] + 1, sz), state("fern"))
        self.features["fallen_logs"] += 1
        return True

    def place_boulder(self, cx: int, cz: int, radius: float = 2.2, height: int = 2, seed: int = 1, *, ignore_reserved: bool = False) -> bool:
        if self.be_template is None:
            return False
        rng = random.Random(seed)
        two_tier = height >= 2 and radius >= 2.0 and rng.random() < 0.65
        rx = max(1.6, min(2.6, radius * (0.90 if seed % 2 == 0 else 1.12)))
        rz = max(1.6, min(2.6, radius * (1.12 if seed % 2 == 0 else 0.90)))
        if two_tier:
            rx = max(rx, 2.2)
            rz = max(rz, 2.2)
        r_int = int(math.ceil(max(rx, rz))) + 1

        footprint = []
        ys = []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                if math.hypot(dx / rx, dz / rz) > 1.25:
                    continue
                if self.is_protected_zone(qx, qz, allow_near_road=False):
                    return False
                if not ignore_reserved and not self.is_clear_of_reserved(qx, qz, 2.0):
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

        base_y = min(ys)
        if base_y < 59 or base_y > 106:
            return False
        tier1_y = base_y + 1
        tier2_y = base_y + 2
        fp_set = {(qx, qz) for qx, qz, _ in footprint}
        corners_ord = ((0, 0), (0, 1), (1, 1), (1, 0))
        verts = {(qx + cdx, qz + cdz) for qx, qz in fp_set for cdx, cdz in corners_ord}

        cx_f = cx + 0.5 + rng.uniform(-0.25, 0.25)
        cz_f = cz + 0.5 + rng.uniform(-0.25, 0.25)
        a1 = rng.uniform(0, math.tau)
        a2 = rng.uniform(0, math.tau)

        v_t1: dict[tuple[int, int], int] = {}
        v_t2: dict[tuple[int, int], int] = {v: 0 for v in verts}

        for vx, vz in verts:
            if not all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in corners_ord):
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
                        h1 = max(4, min(15, int(round(5 + 11 * (t ** 0.75) + rng.uniform(-1.0, 1.0)))))
                else:
                    dome = (1.0 - (d / 0.98) ** 2.2) ** 0.55
                    h1 = max(4, min(15, int(round((11.5 + 3.5 * dome) * dome + rng.uniform(-1.0, 1.0)))))
                v_t1[(vx, vz)] = h1
            else:
                v_t1[(vx, vz)] = 0

        lifted = [(vx, vz) for (vx, vz), h in v_t1.items() if h > 0]
        if len(lifted) < 4 or len({v[0] for v in lifted}) < 2 or len({v[1] for v in lifted}) < 2:
            return False

        if two_tier:
            full_t1 = {(qx, qz) for qx, qz in fp_set if all(v_t1[(qx + dx, qz + dz)] == 16 for dx, dz in corners_ord)}
            if len(full_t1) >= 2:
                t2_lifted = 0
                for vx, vz in verts:
                    if all((vx - cdx, vz - cdz) in full_t1 for cdx, cdz in corners_ord):
                        d2 = math.hypot((vx - cx_f) / max(rx * 0.45, 0.5), (vz - cz_f) / max(rz * 0.45, 0.5))
                        v_t2[(vx, vz)] = max(4, min(12, int(round(max(4.0, 10.5 - 3.5 * d2 + rng.uniform(-1.2, 1.2))))))
                        t2_lifted += 1
                if t2_lifted == 0:
                    two_tier = False
            else:
                two_tier = False

        t1_cells, t2_cells = [], []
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

        primary_mat = "andesite" if (seed % 10 < 7) else "stone"
        for qx, qz, gy, offsets in t1_cells:
            for fy in range(min(gy, base_y), tier1_y):
                cur_n = self.name((qx, fy, qz))
                if cur_n in AIR | PLANTS | SOIL or self.is_natural_frame((qx, fy, qz)):
                    self.put((qx, fy, qz), state(primary_mat))
            self.emit_framed_block(qx, tier1_y, qz, offsets, primary_mat)
            if self.name((qx, tier2_y, qz)) in PLANTS:
                self.put((qx, tier2_y, qz), state("air"))
            self.has_struct_col.add((qx, qz))

        for qx, qz, offsets in t2_cells:
            self.emit_framed_block(qx, tier2_y, qz, offsets, primary_mat)
            if self.name((qx, tier2_y + 1, qz)) in PLANTS:
                self.put((qx, tier2_y + 1, qz), state("air"))

        for dx in range(-r_int - 1, r_int + 2):
            for dz in range(-r_int - 1, r_int + 2):
                qx, qz = cx + dx, cz + dz
                if (qx, qz) in self.has_struct_col or (qx, qz) in self.has_tree_col:
                    continue
                if 1.10 < math.hypot(dx / rx, dz / rz) <= 1.55 and rng.random() < 0.25:
                    self.place_plant_safe(qx, qz, "fern")
        self.features["boulders"] += 1
        return True

    def place_plant_safe(self, x: int, z: int, plant: str) -> bool:
        if self.is_protected_zone(x, z, allow_near_road=True):
            return False
        if (x, z) in self.has_struct_col or (x, z) in self.road_cols or (x, z) in self.water_cols:
            return False
        s = self.surf.get((x, z))
        if not s or s[2] not in SOIL:
            return False
        y = s[0]
        if y < 58 or y > 108:
            return False
        if plant in ("tall_grass", "large_fern"):
            if self.name((x, y + 1, z)) == "minecraft:air" and self.name((x, y + 2, z)) == "minecraft:air":
                self.put((x, y + 1, z), state(plant, half="lower"))
                self.put((x, y + 2, z), state(plant, half="upper"))
                self.features["flora"] += 1
                return True
        else:
            if plant == "dead_bush" and s[2] == "minecraft:grass_block":
                return False
            if self.name((x, y + 1, z)) == "minecraft:air":
                self.put((x, y + 1, z), state(plant))
                self.features["flora"] += 1
                return True
        return False

    # ------------------------------------------------------------------
    # LAYER 2: 8 AUTHORED SOVIET/S.T.A.L.K.E.R. MICRO-POIS
    # ------------------------------------------------------------------
    def build_site_1_east_bus_stop(self):
        """Soviet roadside concrete bus stop facing south toward the East Highway (-3740, 2132)."""
        cx, cz = -3740, 2132
        self.reserve(cx, cz, 12.0)
        y = self._level_zone_pad(
            cx, cz, 6, 4,
            lambda x, z, d: "andesite" if (-3 <= x - cx <= 3 and -2 <= z - cz <= 2) else (
                "gravel" if det_hash(x, z, 11) < 0.65 else "coarse_dirt"
            ),
        )
        # Concrete bus pavilion (7 wide X[-3..3], 3 deep Z[-2..0], open south face Z=+1)
        for dx in range(-3, 4):
            for dy in (1, 2, 3):
                mat = "stone_bricks" if dy == 1 else ("light_gray_concrete" if (dx + dy) % 3 else "andesite")
                self.put((cx + dx, y + dy, cz - 2), state(mat))
        for side in (-3, 3):
            for dz in (-1, 0):
                for dy in (1, 2, 3):
                    if dy == 2 and dz == 0:
                        self.put((cx + side, y + dy, cz + dz), state("iron_bars", north="true", south="false", east="false", west="false", waterlogged="false"))
                    else:
                        self.put((cx + side, y + dy, cz + dz), state("light_gray_concrete" if dy > 1 else "stone_bricks"))
        # Sloped reinforced-concrete overhang roof (sloping gently down toward back north wall)
        # Corners ord: NW(0,0), SW(0,1), SE(1,1), NE(1,0). Higher in front (south, offset 4), lower in back (north, offset 10)
        for dx in range(-4, 5):
            for dz in (-2, -1, 0, 1):
                # Linear slope from dz=+1 (front lip, offset=5..7) to dz=-2 (back lip, offset=11..13)
                front_off = 5 + (1 - dz) * 2
                back_off = front_off + 2
                self.emit_framed_block(cx + dx, y + 4, cz + dz, [back_off, front_off, front_off, back_off], "gray_concrete")

        # Concrete kerb along front edge
        for dx in range(-4, 5):
            if dx not in (-1, 0, 1):
                self.put((cx + dx, y, cz + 3), state("polished_andesite"))

        # Grounded ZCraft props
        site = "site_1_east_bus_stop"
        self.place_zcraft("sfz_publicseats", cx, cz - 1, "south", y_override=y + 1, base_mat="andesite", site=site, role="Скамья ожидания внутри павильона")
        self.place_zcraft("sfz_lajitong", cx + 4, cz + 1, "south", y_override=y + 1, base_mat="gravel", site=site, role="Уличная урна у входа")
        self.place_zcraft("conwallblocker_2", cx - 4, cz + 3, "east", y_override=y + 1, base_mat="gravel", site=site, role="Бетонный отбойник кромки")
        self.place_zcraft("lu_zhang_2", cx + 2, cz + 3, "south", y_override=y + 1, base_mat="gravel", site=site, role="Покосившееся дорожное ограждение")
        self.place_zcraft("sfz_luntai_2", cx - 4, cz - 2, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Брошенная покрышка за павильоном")
        self.place_zcraft("sfz_laji_4", cx - 2, cz, "east", y_override=y + 1, base_mat="andesite", site=site, role="Дорожный мусор в углу павильона")
        self.place_zcraft("sfz_shuipinglaji", cx + 2, cz, "west", y_override=y + 1, base_mat="andesite", site=site, role="Пустая бутылка у скамьи")
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx + 3, cz + 2, "north", y_override=y + 1, base_mat="andesite", site=site, role="Осыпавшийся бетон у кромки")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Восточное шоссе: советская остановка"}

    def build_site_2_west_road_ambush(self):
        """West Highway ambush barricade & Soviet flatbed supply trailer (-4555, 2285)."""
        cx, cz = -4555, 2285
        self.reserve(cx, cz, 14.0)
        y = self._level_zone_pad(
            cx, cz, 8, 6,
            lambda x, z, d: "gravel" if det_hash(x, z, 21) < 0.62 else "coarse_dirt",
        )
        # Wide compacted gravel driveway apron connecting north directly onto the West Highway (Z=2271..2279)
        for ax in range(cx - 5, cx + 4):
            for az in range(cz - 14, cz - 5):
                if (ax, az) not in self.road_cols and (ax, az) not in self.has_tree_col:
                    self.paint_ground(ax, az, "gravel" if det_hash(ax, az, 29) < 0.65 else "coarse_dirt")

        # Realistic Soviet flatbed cargo trailer (8 long X[-4..3], 3 wide Z[0..2]) with clear wheeled undercarriage
        # Front & rear twin-axle wheels (distinct rubber hubs + steel axle beam)
        for wx in (-3, 2):
            for wz in (0, 2):
                self.put((cx + wx, y + 1, cz + wz), state("gray_concrete"))
            self.put((cx + wx, y + 1, cz + 1), state("andesite_slab", type="top", waterlogged="false"))
        # Low-profile steel flatbed chassis + spruce_wood timber cargo deck at y+2
        for bx in range(-4, 4):
            for bz in (0, 1, 2):
                if bz == 1 and -3 <= bx <= 2:
                    self.put((cx + bx, y + 2, cz + bz), state("spruce_wood", axis="x"))
                else:
                    self.put((cx + bx, y + 2, cz + bz), state("andesite" if (bx + bz) % 2 == 0 else "gray_concrete"))
        # Angled steel towing drawbar tongue pointing west toward the highway
        self.put((cx - 5, y + 1, cz + 1), state("andesite_slab", type="top", waterlogged="false"))
        self.put((cx - 6, y + 1, cz + 1), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
        # Front steel cab-guard headboard (X=-4) + side cargo stakes (wooden/metal stanchions, NOT a solid red box!)
        for bz in (0, 1, 2):
            self.put((cx - 4, y + 3, cz + bz), state("gray_concrete" if bz != 1 else "iron_bars"))
        for bx in (-2, 0, 3):
            self.put((cx + bx, y + 3, cz), state("spruce_fence", waterlogged="false"))
            self.put((cx + bx, y + 3, cz + 2), state("spruce_fence", waterlogged="false"))
        # Low weathered tarpaulin/cargo bundle strapped on the front half of the flatbed
        for bx in (-3, -2):
            self.emit_framed_block(cx + bx, y + 3, cz + 1, [6, 6, 4, 4], "cyan_terracotta")
        self.put((cx + 1, y + 3, cz + 1), state("spruce_wood", axis="x"))

        site = "site_2_west_road_ambush"
        self.place_zcraft("conwallblocker_2", cx - 5, cz - 3, "north", y_override=y + 1, base_mat="gravel", site=site, role="Бетонный блок заслона (запад)")
        self.place_zcraft("conwallblocker_2", cx + 2, cz - 3, "north", y_override=y + 1, base_mat="gravel", site=site, role="Бетонный блок заслона (восток)")
        self.place_zcraft("sfz_tieluzhang", cx - 2, cz - 5, "north", y_override=y + 1, base_mat="gravel", site=site, role="Противотранспортный ёж")
        self.place_zcraft("lu_zhang_2", cx + 5, cz - 2, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Дорожный барьер фланга")
        self.place_zcraft("lu_zhang_2", cx - 7, cz - 1, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Дорожный барьер фланга")
        self.place_zcraft("wu_zi_xiang_1", cx + 5, cz + 1, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Выгруженный ящик снабжения")
        self.place_zcraft("wu_zi_xiang_1", cx + 5, cz + 3, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Выгруженный ящик снабжения")
        self.place_zcraft("sfz_diancangbandui", cx + 2, cz + 4, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Поддоны у разбитого борта")
        self.place_zcraft("sfz_youtong", cx - 2, cz + 4, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Ржавая бочка ГСМ")
        self.place_zcraft("sfz_youtong", cx - 3, cz + 4, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Ржавая бочка ГСМ")
        self.place_zcraft("sfz_luntai_2", cx - 5, cz + 4, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Сорванное запасное колесо")
        self.place_zcraft("sfz_laji_5", cx, cz + 4, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Раздавленная тара")
        self.place_zcraft("sfz_dishangsanluodemuban", cx + 6, cz, "south", y_override=y + 1, base_mat="gravel", site=site, role="Щепки и доски борта")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Западное шоссе: засада и грузовой прицеп"}

    def build_site_3_north_weighbridge(self):
        """Abandoned Soviet scrap truck weighbridge & brick check-booth (-4294, 2086)."""
        cx, cz = -4294, 2086
        self.reserve(cx, cz, 14.0)
        y = self._level_zone_pad(
            cx, cz, 8, 6,
            lambda x, z, d: "gravel" if det_hash(x, z, 31) < 0.65 else "coarse_dirt",
        )
        # Wide heavy steel truck weighbridge deck (8 long X[-4..3], 4 wide Z[1..4]) flush with y
        for bx in range(-4, 4):
            for bz in (1, 2, 3, 4):
                mat = "gray_concrete" if bz in (1, 4) or bx in (-4, 3) else "polished_andesite"
                self.put((cx + bx, y, cz + bz), state(mat))
        # Steel wheel-guide guard kerbs along deck sides + smooth approach ramps east & west
        for bx in (-3, -1, 1, 2):
            self.put((cx + bx, y + 1, cz + 4), state("andesite_slab", type="bottom", waterlogged="false"))
        for bz in (1, 2, 3, 4):
            self.emit_framed_block(cx - 5, y, cz + bz, [3, 3, 0, 0], "andesite")
            self.emit_framed_block(cx + 4, y, cz + bz, [0, 0, 3, 3], "andesite")

        # Small weathered brick/concrete weigh-booth north of platform (X[-3..1], Z[-4..-1])
        for bx in range(-3, 2):
            for bz in range(-4, 0):
                self.put((cx + bx, y, cz + bz), state("stone_bricks"))
        for bx in range(-3, 2):
            for bz in range(-4, 0):
                is_edge = bx in (-3, 1) or bz in (-4, -1)
                if not is_edge:
                    continue
                for dy in (1, 2, 3):
                    if bx == 1 and bz == -2 and dy in (1, 2):
                        continue
                    if bx in (-2, -1, 0) and bz == -1 and dy == 2:
                        if bx == -1:
                            continue
                        self.put((cx + bx, y + dy, cz + bz), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
                        continue
                    mat = "stone_bricks" if dy == 1 else ("bricks" if (bx + bz + dy) % 3 != 0 else "andesite")
                    self.put((cx + bx, y + dy, cz + bz), state(mat))
        # Monolithic sloped industrial roof over weigh-booth
        for bx in range(-4, 3):
            for bz in range(-4, 1):
                south_off = 3 + (-bz) * 2
                north_off = min(15, south_off + 2)
                self.emit_framed_block(cx + bx, y + 4, cz + bz, [north_off, south_off, south_off, north_off], "gray_concrete")

        # Manual barrier gate post at west entry
        self.put((cx - 5, y + 1, cz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((cx - 5, y + 2, cz), state("spruce_fence", waterlogged="false"))

        site = "site_3_north_weighbridge"
        self.place_zcraft("dian_xiang_5", cx - 4, cz - 2, "west", y_override=y + 1, base_mat="gravel", site=site, role="Распределительный электрошкаф на будке")
        self.place_zcraft("sfz_peijianxiang", cx - 2, cz - 3, "south", y_override=y + 1, base_mat="stone_bricks", site=site, role="Кейс запчастей в будке")
        self.place_zcraft("sfz_gongjuxiang", cx + 2, cz - 3, "east", y_override=y + 1, base_mat="gravel", site=site, role="Ящик с инструментами у входа")
        self.place_zcraft("sfz_daxinggongjuxiang", cx + 5, cz - 2, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Тяжёлая тара на площадке")
        self.place_zcraft("sfz_gangjingdui", cx + 5, cz + 2, "west", y_override=y + 1, base_mat="gravel", site=site, role="Стальные балки на взвешивании")
        self.place_zcraft("sfz_luntai_2", cx - 5, cz + 5, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Старая покрышка у рампы")
        self.place_zcraft("sfz_luntai_2", cx - 6, cz + 4, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Старая покрышка у рампы")
        self.place_zcraft("sfz_youtong", cx + 2, cz - 1, "south", y_override=y + 1, base_mat="gravel", site=site, role="Ржавая бочка у стены будки")
        self.place_zcraft("sfz_laji_4", cx, cz - 2, "north", y_override=y + 1, base_mat="stone_bricks", site=site, role="Бумаги и мусор весовой")
        self.place_zcraft("sfz_lajidai", cx - 2, cz - 5, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Мешок мусора за будкой")
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx + 2, cz - 4, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Битый кирпич у угла будки")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Северо-центральный коридор: весовая металлолома"}

    def build_site_4_ne_ktp_substation(self):
        """Field Soviet transformer substation (KTP), safety fence & downed concrete pylon (-3840, 2100)."""
        cx, cz = -3840, 2100
        self.reserve(cx, cz, 15.0)
        y = self._level_zone_pad(
            cx, cz, 7, 6,
            lambda x, z, d: "gravel" if d <= 0.78 else "coarse_dirt",
        )
        # Concrete plinth (X[-2..2], Z[-2..1])
        for bx in range(-2, 3):
            for bz in range(-2, 2):
                self.put((cx + bx, y, cz + bz), state("polished_andesite"))
        # Ribbed Soviet metal KTP kiosk (X[-1..1], Z[-1..0], height 3)
        for bx in (-1, 0, 1):
            for bz in (-1, 0):
                for dy in (1, 2, 3):
                    mat = "cyan_terracotta" if (bx == 0 and dy == 2) else "gray_concrete"
                    self.put((cx + bx, y + dy, cz + bz), state(mat))
        # Cooling radiator fins (iron_bars) on east/west flanks
        for bz in (-1, 0):
            for dy in (1, 2):
                self.put((cx - 2, y + dy, cz + bz), state("iron_bars", east="true", west="false", north="false", south="false", waterlogged="false"))
                self.put((cx + 2, y + dy, cz + bz), state("iron_bars", west="true", east="false", north="false", south="false", waterlogged="false"))
        # Sloped sheet-metal KTP roof + HV gantry & raidpack:bunker_cable droppers
        for bx in (-2, -1, 0, 1, 2):
            for bz in (-1, 0):
                self.emit_framed_block(cx + bx, y + 4, cz + bz, [8, 4, 4, 8] if bz == -1 else [4, 8, 8, 4], "light_gray_concrete")
        for bx in (-1, 1):
            self.put((cx + bx, y + 5, cz - 1), state("andesite_wall", up="true", waterlogged="false"))
            self.put((cx + bx, y + 6, cz - 1), state("iron_bars", waterlogged="false"))
        for bx in (-1, 1):
            for dy in (1, 2, 3):
                self.put((cx + bx, y + dy, cz - 2), state("raidpack:bunker_cable", axis="y", mount="wall_south"))

        # Clearly visible industrial safety perimeter fence (concrete corner posts + 2-high iron_bars mesh, breached south gate)
        for bx in range(-5, 4):
            for dy in (1, 2):
                if bx in (-5, 3):
                    self.put((cx + bx, y + dy, cz - 4), state("andesite_wall", up="true", waterlogged="false"))
                else:
                    self.put((cx + bx, y + dy, cz - 4), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
        for bz in range(-3, 5):
            for dy in (1, 2):
                if bz == 4:
                    self.put((cx - 5, y + dy, cz + bz), state("andesite_wall", up="true", waterlogged="false"))
                    self.put((cx + 3, y + dy, cz + bz), state("andesite_wall", up="true", waterlogged="false"))
                else:
                    self.put((cx - 5, y + dy, cz + bz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
                    if bz not in (0, 1):  # broken eastern fence where pylon snapped across
                        self.put((cx + 3, y + dy, cz + bz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
        # South fence wings with open central 3-block gate (bx=-2..0)
        for bx in (-4, -3, 1, 2):
            for dy in (1, 2):
                self.put((cx + bx, y + dy, cz + 4), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))

        # Unmistakable DOWNED CONCRETE POWER PYLON east of the compound (snapped base + fallen grey concrete shaft + crossarm + insulators + snapped cable!)
        self.put((cx + 5, y, cz - 1), state("cobblestone"))
        self.put((cx + 5, y + 1, cz - 1), state("andesite_wall", up="true", waterlogged="false"))
        self.put((cx + 5, y + 2, cz - 1), state("andesite_wall", up="true", waterlogged="false"))
        self.put((cx + 5, y + 3, cz - 1), state("iron_bars", waterlogged="false"))
        # Fallen concrete shaft lying east-southeast (X+6..X+11 at Z=-1) with crossarm & ceramic insulators at X+10!
        for dx in range(6, 12):
            qx, qz = cx + dx, cz - 1
            s = self.surf.get((qx, qz))
            if s and s[2] in SOIL and self.name((qx, s[0] + 1, qz)) in AIR | PLANTS:
                mat = "andesite_slab" if dx in (6, 11) else "light_gray_concrete"
                if mat == "andesite_slab":
                    self.put((qx, s[0] + 1, qz), state("andesite_slab", type="bottom", waterlogged="false"))
                else:
                    self.put((qx, s[0] + 1, qz), state("light_gray_concrete"))
                self.has_struct_col.add((qx, qz))
        # Fallen horizontal crossarm & ceramic insulators at X+10, Z=-2 and Z=0
        for dz_arm in (-2, 0):
            qx, qz = cx + 10, cz + dz_arm
            s = self.surf.get((qx, qz))
            if s and s[2] in SOIL and self.name((qx, s[0] + 1, qz)) in AIR | PLANTS:
                self.put((qx, s[0] + 1, qz), state("spruce_fence", north="true" if dz_arm == 0 else "false", south="true" if dz_arm == -2 else "false", east="false", west="false", waterlogged="false"))
                if self.name((qx + 1, s[0] + 1, qz)) in AIR | PLANTS:
                    self.put((qx + 1, s[0] + 1, qz), state("iron_bars", waterlogged="false"))

        site = "site_4_ne_ktp_substation"
        self.place_zcraft("dian_xiang_5", cx - 1, cz + 1, "south", y_override=y + 1, base_mat="polished_andesite", site=site, role="Высоковольтный шкаф КТП")
        self.place_zcraft("dian_xiang_8", cx + 1, cz + 1, "south", y_override=y + 1, base_mat="polished_andesite", site=site, role="Низкий распределительный шкаф")
        self.place_zcraft("sfz_fadianji", cx - 3, cz + 2, "east", y_override=y + 1, base_mat="gravel", site=site, role="Резервный переносной генератор")
        self.place_zcraft("sfz_gangguandui", cx + 1, cz + 3, "north", y_override=y + 1, base_mat="gravel", site=site, role="Стальные кабель-каналы")
        self.place_zcraft("sfz_luntai_2", cx - 3, cz - 3, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Покрышка в углу подстанции")
        self.place_zcraft("sfz_laji_4", cx - 1, cz + 3, "east", y_override=y + 1, base_mat="gravel", site=site, role="Технический мусор у щитков")
        self.place_zcraft("sfz_dishangsanluodezhuantou", cx + 5, cz + 1, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Обломки бетона у сломанной опоры")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "СВ равнина: полевая подстанция КТП"}

    def build_site_5_east_scrap_yard(self):
        """Expanded abandoned JBI concrete & scrap sorting yard right off East Road (-3810, 2280)."""
        cx, cz = -3810, 2280
        self.reserve(cx, cz, 16.0)
        y = self._level_zone_pad(
            cx, cz, 8, 7,
            lambda x, z, d: "gravel" if det_hash(x, z, 51) < 0.68 else "coarse_dirt",
        )
        # Wide direct gravel driveway apron connecting west cleanly onto the East Road (no grass gap!)
        for ax in range(cx - 18, cx - 7):
            for az in range(cz - 5, cz + 3):
                if (ax, az) not in self.road_cols and (ax, az) not in self.has_tree_col:
                    self.paint_ground(ax, az, "gravel" if det_hash(ax, az, 59) < 0.65 else "coarse_dirt")

        # Cohesive weathered PO-2 precast concrete perimeter wall (NO alternating white checkerboard!)
        for bx in range(-5, 8):
            if bx in (-1, 0):  # breached wall gap
                self.put((cx + bx, y + 1, cz - 6), state("andesite_slab", type="bottom", waterlogged="false"))
                continue
            h_wall = 2 if bx in (-5, 1) else 3
            for dy in range(1, h_wall + 1):
                mat = "stone_bricks" if dy == 1 else ("andesite" if bx % 3 != 0 else "cobblestone_wall")
                if mat == "cobblestone_wall":
                    self.put((cx + bx, y + dy, cz - 6), state("andesite_wall", up="true", east="tall", west="tall", north="false", south="false", waterlogged="false"))
                else:
                    self.put((cx + bx, y + dy, cz - 6), state(mat))
        for bz in range(-5, 5):
            if bz == 1:
                continue
            h_wall = 2 if bz in (0, 4) else 3
            for dy in range(1, h_wall + 1):
                mat = "stone_bricks" if dy == 1 else "andesite"
                self.put((cx + 7, y + dy, cz + bz), state(mat))

        # Authentic stacked precast JBI concrete road slabs on spruce_wood dunnage (X[-6..-3], Z[-4..-2])
        for bx in (-6, -5, -4, -3):
            for bz in (-4, -3, -2):
                self.put((cx + bx, y + 1, cz + bz), state("polished_andesite"))
                if bz in (-4, -2) and bx in (-5, -4):
                    self.put((cx + bx, y + 2, cz + bz), state("spruce_wood", axis="x"))
                elif -6 <= bx <= -3 and bz == -3:
                    self.put((cx + bx, y + 2, cz + bz), state("smooth_stone_slab", type="top", waterlogged="false"))
            self.put((cx + bx, y + 3, cz - 3), state("andesite_slab", type="bottom", waterlogged="false"))

        # Two upright precast concrete JBI well rings (3x3 hollow rings at X[4..6], Z[3..5])
        for dx, dz in ((3, 3), (4, 3), (5, 3), (3, 4), (5, 4), (3, 5), (4, 5), (5, 5)):
            self.put((cx + dx, y + 1, cz + dz), state("andesite"))
            if (dx, dz) != (4, 5):
                self.put((cx + dx, y + 2, cz + dz), state("andesite_slab", type="bottom", waterlogged="false"))

        site = "site_5_east_scrap_yard"
        self.place_zcraft("sfz_jizhuangx_1", cx + 3, cz - 3, "west", y_override=y + 1, base_mat="gravel", site=site, role="Оливковый грузовой контейнер")
        self.place_zcraft("sfz_shuiniguan", cx - 5, cz + 1, "east", y_override=y + 1, base_mat="gravel", site=site, role="Бетонная дренажная труба ЖБИ")
        self.place_zcraft("sfz_shuiniguan", cx - 5, cz + 3, "east", y_override=y + 1, base_mat="gravel", site=site, role="Бетонная дренажная труба ЖБИ")
        self.place_zcraft("sfz_gangjingdui", cx - 3, cz + 5, "north", y_override=y + 1, base_mat="gravel", site=site, role="Штабель стальных двутавров")
        self.place_zcraft("sfz_shizuandui", cx + 1, cz + 4, "west", y_override=y + 1, base_mat="gravel", site=site, role="Паллета шлакоблоков")
        self.place_zcraft("sfz_mubandui", cx - 2, cz + 6, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Штабель строительных досок")
        self.place_zcraft("you_tong_1", cx + 5, cz, "west", y_override=y + 1, base_mat="gravel", site=site, role="Партия бочек ГСМ у контейнера")
        self.place_zcraft("sfz_diancangbandui", cx - 1, cz + 1, "south", y_override=y + 1, base_mat="gravel", site=site, role="Пустые поддоны разгрузки")
        self.place_zcraft("sfz_laji_5", cx, cz - 4, "south", y_override=y + 1, base_mat="gravel", site=site, role="Смятая тара и упаковка")
        self.place_zcraft("sfz_dishangsanluodemuban", cx - 2, cz - 1, "east", y_override=y + 1, base_mat="gravel", site=site, role="Разбросанные обрезки досок")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Восточная равнина: площадка ЖБИ и лома"}

    def build_site_6_south_trench_line(self):
        """Deep excavated Soviet zig-zag field defensive trench line on the South Ridge (-3950, 2552)."""
        cx, cz = -3950, 2552
        self.reserve(cx, cz, 15.0)
        y = self._level_zone_pad(
            cx, cz, 9, 6,
            lambda x, z, d: "coarse_dirt" if det_hash(x, z, 61) < 0.72 else "dirt",
        )
        # Excavated 2-block-deep zig-zag trench channel (floor at y-2, player stands at y-1..y, parapet berm at y+1!)
        trench_cells = set()
        for dx in range(-7, 8):
            z_off = -1 if dx < -2 else (0 if dx <= 2 else 1)
            for dz in (z_off, z_off + 1):
                trench_cells.add((cx + dx, cz + dz))
        for tx, tz in sorted(trench_cells):
            self.put((tx, y - 2, tz), state("spruce_wood", axis="x") if det_hash(tx, tz, 62) < 0.65 else state("packed_mud"))
            self.put((tx, y - 1, tz), state("air"))
            self.put((tx, y, tz), state("air"))
            self.put((tx, y + 1, tz), state("air"))
            self.surf[(tx, tz)] = (y - 2, "minecraft:packed_mud", "minecraft:packed_mud")
        # Timber log revetment wall along the excavated inner trench walls (y-1 and y)
        for tx, tz in sorted(trench_cells):
            for ndx, ndz in ((0, -1), (0, 1)):
                nx, nz = tx + ndx, tz + ndz
                if (nx, nz) not in trench_cells:
                    self.put((nx, y - 1, nz), state("spruce_wood", axis="x"))
                    self.put((nx, y, nz), state("spruce_wood", axis="x") if (nx + nz) % 2 == 0 else state("coarse_dirt"))
        # Raised earthen parapet berm & sandbag/timber firing embrasures facing north/east toward approach
        for dx in range(-8, 9):
            z_off = -1 if dx < -2 else (0 if dx <= 2 else 1)
            pz = cz + z_off - 1
            if (cx + dx, pz) in trench_cells:
                continue
            if dx in (-6, -2, 2, 6):
                # Timber revetment buttress post
                self.put((cx + dx, y + 1, pz), state("spruce_wood", axis="y"))
            elif dx in (-4, 0, 4):
                # Firing embrasure notch (low slab)
                self.put((cx + dx, y + 1, pz), state("andesite_slab", type="bottom", waterlogged="false"))
            else:
                mat = "coarse_dirt" if det_hash(cx + dx, pz, 63) < 0.65 else "gravel"
                self.emit_framed_block(cx + dx, y + 1, pz, [9, 2, 2, 9], mat)
            self.has_struct_col.add((cx + dx, pz))
        # Sheltered log-roofed observation dugout on the west end (X[-7..-5], Z[-2..0])
        for bx in (-7, -6, -5):
            for bz in (-1, 0):
                self.put((cx + bx, y + 1, cz + bz), state("spruce_wood", axis="x"))
                self.emit_framed_block(cx + bx, y + 2, cz + bz, [10, 8, 8, 10], "coarse_dirt")
        # Entry ramp steps out of east end of trench
        self.put((cx + 8, y - 1, cz + 1), state("spruce_wood", axis="z"))
        self.put((cx + 8, y, cz + 1), state("air"))

        site = "site_6_south_trench_line"
        self.place_zcraft("sfz_csdanyaoxiang", cx - 3, cz - 1, "north", y_override=y - 1, base_mat="packed_mud", site=site, role="Патронный ящик на западной позиции")
        self.place_zcraft("sfz_csdanyaoxiang", cx + 4, cz + 1, "north", y_override=y - 1, base_mat="packed_mud", site=site, role="Патронный ящик на восточной позиции")
        self.place_zcraft("wu_zi_xiang_7", cx, cz + 1, "north", y_override=y - 1, base_mat="packed_mud", site=site, role="Длинный ящик снаряжения в нише")
        self.place_zcraft("sfz_ranhaodetietong", cx - 1, cz + 3, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Ржавая бочка-кострище за окопом")
        self.place_zcraft("sfz_cstiesiwang", cx - 5, cz - 4, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Бухта колючей проволоки перед бруствером")
        self.place_zcraft("sfz_cstiesiwang", cx, cz - 3, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Бухта колючей проволоки перед бруствером")
        self.place_zcraft("sfz_cstiesiwang", cx + 5, cz - 2, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Бухта колючей проволоки перед бруствером")
        self.place_zcraft("sfz_dishangsanluodemuban", cx + 2, cz, "east", y_override=y - 1, base_mat="packed_mud", site=site, role="Разбитый деревянный настил")
        self.place_zcraft("sfz_dishangguantou_1", cx - 2, cz, "south", y_override=y - 1, base_mat="packed_mud", site=site, role="Пустые консервные банки")
        self.place_zcraft("sfz_laji_4", cx + 2, cz + 3, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Окопный мусор за позицией")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Южный гребень: старая полевая линия обороны"}

    def build_site_7_sw_forest_stash(self):
        """Concealed stalker forest camp & stash in the SW flank (-4445, 2315)."""
        cx, cz = -4445, 2315
        self.reserve(cx, cz, 12.0)
        y = self._level_zone_pad(
            cx, cz, 5, 5,
            lambda x, z, d: "podzol" if d > 0.65 else ("coarse_dirt" if det_hash(x, z, 75) < 0.65 else "dirt"),
        )
        # Spruce wood sitting log beside campfire (facing north toward fire)
        for bx in (-1, 0, 1):
            self.put((cx + bx, y + 1, cz + 2), state("spruce_wood", axis="x"))

        site = "site_7_sw_forest_stash"
        self.place_zcraft("sfz_micaizhangpeng", cx - 2, cz - 2, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Камуфляжная палатка под елями")
        self.place_zcraft("sfz_gouhuo", cx, cz, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Потухшее кострище привала")
        self.place_zcraft("sfz_lvsebeibao", cx + 2, cz - 1, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Зелёный рюкзак сталкера")
        self.place_zcraft("sfz_heisebeibao", cx - 2, cz + 2, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Чёрный рюкзак у бревна")
        self.place_zcraft("sfz_gongjuxiang", cx + 2, cz + 1, "west", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Полевой ремкомплект")
        self.place_zcraft("sfz_youtong", cx + 4, cz - 2, "south", y_override=y + 1, base_mat="podzol", site=site, role="Ржавая бочка-тайник")
        self.place_zcraft("sfz_youtong", cx + 4, cz - 1, "west", y_override=y + 1, base_mat="podzol", site=site, role="Ржавая бочка-тайник")
        self.place_zcraft("sfz_dishangguantou_1", cx + 1, cz, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Консервные банки у кострища")
        self.place_zcraft("sfz_shuipinglaji", cx - 1, cz + 1, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Пустая бутылка")
        self.place_zcraft("sfz_lajidai", cx + 3, cz + 3, "north", y_override=y + 1, base_mat="podzol", site=site, role="Мешок с отходами лагеря")

        # Frame the secluded clearing with tall spruces & a natural boulder backdrop
        for dx, dz, h, sd in ((-8, -5, 11, 701), (-6, 7, 10, 702), (8, -6, 12, 703), (7, 7, 9, 704)):
            self.place_spruce_tree(cx + dx, cz + dz, height=h, seed=sd, ignore_reserved=True)
        self.place_boulder(cx - 7, cz + 1, radius=2.1, height=2, seed=709, ignore_reserved=True)
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "ЮЗ опушка: скрытая лесная стоянка сталкеров"}

    def build_site_8_central_trackman_post(self):
        """Unobstructed Central Crossroads trackman / road maintenance post (-4066, 2300)."""
        cx, cz = -4066, 2300
        self.reserve(cx, cz, 14.0)
        y = self._level_zone_pad(
            cx, cz, 7, 5,
            lambda x, z, d: "gravel" if det_hash(x, z, 81) < 0.65 else "coarse_dirt",
        )
        # Sturdy open-front timber & concrete maintenance shed (X[0..4], Z[-3..1], open west face X=0)
        for bx in range(0, 5):
            for bz in range(-3, 2):
                self.put((cx + bx, y, cz + bz), state("andesite"))
        for bz in (-3, 1):
            for dy in (1, 2, 3):
                self.put((cx, y + dy, cz + bz), state("spruce_wood", axis="y"))
                self.put((cx + 4, y + dy, cz + bz), state("spruce_wood", axis="y"))
        for bz in (-2, -1, 0):
            for dy in (1, 2, 3):
                self.put((cx + 4, y + dy, cz + bz), state("stone_bricks" if dy == 1 else "gray_concrete"))
        for bx in (1, 2, 3):
            for dy in (1, 2, 3):
                self.put((cx + bx, y + dy, cz - 3), state("stone_bricks" if dy == 1 else "gray_concrete"))
        # Sloped corrugated roof sloping gently down toward east rear wall
        for bx in range(-1, 6):
            west_off = max(2, min(14, 2 + (bx + 1) * 2))
            east_off = min(15, west_off + 2)
            for bz in range(-3, 2):
                self.emit_framed_block(cx + bx, y + 4, cz + bz, [west_off, west_off, east_off, east_off], "gray_concrete")

        # Neat railway sleeper stack (spruce_wood) + spare steel rails (iron_bars) resting on top
        for bx in (-5, -4, -3, -2):
            self.put((cx + bx, y + 1, cz + 3), state("spruce_wood", axis="x"))
            self.put((cx + bx, y + 1, cz + 4), state("spruce_wood", axis="x"))
            if bx in (-5, -4, -3):
                self.put((cx + bx, y + 2, cz + 3), state("spruce_wood", axis="x"))
                self.put((cx + bx, y + 3, cz + 3), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))

        site = "site_8_central_trackman_post"
        self.place_zcraft("sfz_shuiniguan", cx - 5, cz - 2, "north", y_override=y + 1, base_mat="gravel", site=site, role="Запасная бетонная труба водоотвода")
        self.place_zcraft("sfz_gangguandui", cx + 1, cz - 2, "south", y_override=y + 1, base_mat="andesite", site=site, role="Связка стальных труб под навесом")
        self.place_zcraft("sfz_peijianxiang", cx + 3, cz, "west", y_override=y + 1, base_mat="andesite", site=site, role="Кейс путевого инструмента")
        self.place_zcraft("sfz_gongjuxiang", cx + 1, cz + 1, "north", y_override=y + 1, base_mat="andesite", site=site, role="Ящик с ручным инструментом")
        self.place_zcraft("sfz_youtong", cx + 5, cz - 2, "east", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Бочка смазки и ГСМ")
        self.place_zcraft("sfz_youtong", cx + 5, cz - 1, "south", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Бочка смазки и ГСМ")
        self.place_zcraft("sfz_diancangbandui", cx - 2, cz + 1, "east", y_override=y + 1, base_mat="gravel", site=site, role="Деревянные поддоны")
        self.place_zcraft("sfz_dishangsanluodemuban", cx - 1, cz + 3, "north", y_override=y + 1, base_mat="coarse_dirt", site=site, role="Обрезки шпал и досок")
        self.place_zcraft("sfz_shuipinglaji", cx + 2, cz + 2, "west", y_override=y + 1, base_mat="gravel", site=site, role="Забытая бутылка у навеса")
        self.place_zcraft("sfz_laji_4", cx - 1, cz - 2, "south", y_override=y + 1, base_mat="gravel", site=site, role="Рабочий мусор на площадке")
        self.sites_summary[site] = {"center": [cx, y, cz], "label": "Центральный перекрёсток: путевой пост ремонтников"}

    # ------------------------------------------------------------------
    # LAYER 1: SOVIET POWER LINES (ЛЭП) & ROAD VERGES / DIRT TRAILS
    # ------------------------------------------------------------------
    def min_road_dist(self, px: int, pz: int, max_r: int = 11) -> float:
        best = float(max_r + 1)
        for dx in range(-max_r, max_r + 1):
            for dz in range(-max_r, max_r + 1):
                if (px + dx, pz + dz) in self.road_cols:
                    d = math.hypot(dx, dz)
                    if d < best:
                        best = d
        return best

    def place_power_pole(self, px: int, pz: int, cross_axis: str = "z", broken: bool = False, seed: int = 1, *, require_road: bool = True) -> bool:
        if self.is_protected_zone(px, pz, allow_near_road=True):
            return False
        if require_road and self.min_road_dist(px, pz, 6) < 4.5:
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

        self.put((px, y0, pz), state("cobblestone"))
        self.put((px, y0 + 1, pz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((px, y0 + 2, pz), state("andesite_wall", up="true", waterlogged="false"))
        for dy in range(3, h + 1):
            self.put((px, y0 + dy, pz), state("spruce_fence", waterlogged="false"))

        dx, dz = (1, 0) if cross_axis == "x" else (0, 1)
        if not broken:
            cy = y0 + h - 1
            placed_sides = set()
            for side in (-1, 1):
                ax, az = px + dx * side, pz + dz * side
                if self.name((ax, cy, az)) in AIR | PLANTS:
                    if cross_axis == "z":
                        side_props = {"north": "true" if side == 1 else "false", "south": "true" if side == -1 else "false", "east": "false", "west": "false", "waterlogged": "false"}
                    else:
                        side_props = {"west": "true" if side == 1 else "false", "east": "true" if side == -1 else "false", "north": "false", "south": "false", "waterlogged": "false"}
                    self.put((ax, cy, az), state("spruce_fence", **side_props))
                    placed_sides.add(side)
                    # Hanging snapped power wire remnant using raidpack:bunker_cable (NO minecraft:chain!)
                    if self.name((ax, cy - 1, az)) in AIR | PLANTS:
                        self.put((ax, cy - 1, az), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
                    if det_hash(ax, az, seed) < 0.50 and self.name((ax, cy - 2, az)) in AIR | PLANTS:
                        self.put((ax, cy - 2, az), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
            if placed_sides:
                if cross_axis == "z":
                    c_props = {"north": "true" if -1 in placed_sides else "false", "south": "true" if 1 in placed_sides else "false", "east": "false", "west": "false", "waterlogged": "false"}
                else:
                    c_props = {"west": "true" if -1 in placed_sides else "false", "east": "true" if 1 in placed_sides else "false", "north": "false", "south": "false", "waterlogged": "false"}
                self.put((px, cy, pz), state("spruce_fence", **c_props))
            self.put((px, y0 + h + 1, pz), state("iron_bars", waterlogged="false"))
        else:
            self.place_fallen_log(px + dx * 2, pz + dz * 2, axis=cross_axis, length=4, seed=seed + 99, allow_near_road=True)

        for bx in (-1, 0, 1):
            for bz in (-1, 0, 1):
                if bx != 0 or bz != 0:
                    self.paint_ground(px + bx, pz + bz, "coarse_dirt")
        self.has_struct_col.add((px, pz))
        self.reserve(px, pz, 3.5)
        self.features["power_poles"] += 1
        return True

    def build_power_lines(self):
        # Line A: West Highway (West Exfil approach -> Depot west approach)
        road_poles = [
            (-4592, 2274, "z", False),
            (-4556, 2262, "z", False),
            (-4520, 2262, "z", False),
            (-4454, 2264, "z", True),   # snapped pole along west highway
            (-4418, 2258, "z", False),
            (-4382, 2250, "z", False),
            # Line B: Central Cross-Highway (East of Depot -> Central Village -> East Road -> East Highway)
            (-4072, 2240, "z", False),
            (-4034, 2242, "z", False),
            (-3930, 2248, "z", False),
            (-3892, 2252, "z", False),
            (-3854, 2256, "z", True),   # broken pole approaching east junction
            (-3792, 2240, "x", False),
            (-3782, 2200, "x", False),
            (-3768, 2162, "z", False),
            (-3718, 2158, "z", False),
            (-3682, 2156, "z", False),
            # Line C: Central N-S Highway (South of Rail Bridge -> South KPP approach + North of Tunnel)
            (-4064, 2456, "x", False),
            (-4072, 2494, "x", False),
            (-4074, 2532, "x", False),
            (-4074, 2568, "x", False),
            (-4082, 2046, "x", False),
            (-4088, 2088, "x", False),
            # Line D: North Road (North Office corridor -> North Station)
            (-4235, 2008, "z", False),
            (-4196, 2002, "z", False),
            (-4156, 2004, "z", True),
            (-4122, 2006, "z", False),
            # Line E: SE Road toward Motor Yard
            (-3985, 2634, "z", False),
            (-3946, 2648, "z", False),
            (-3912, 2628, "x", False),
            (-3896, 2588, "x", False),
        ]
        # Cross-country feeder branch from East Junction north to Site 4 Field KTP Substation (-3840, 2100)
        ktp_branch = [
            (-3838, 2224, "x", False),
            (-3840, 2184, "x", False),
            (-3840, 2144, "x", False),
        ]
        offsets = sorted(((ox, oz) for ox in range(-8, 9) for oz in range(-8, 9)), key=lambda q: q[0] * q[0] + q[1] * q[1])

        for idx, (px, pz, ax, brk) in enumerate(road_poles):
            placed = False
            for ox, oz in offsets:
                cx_p, cz_p = px + ox, pz + oz
                d_road = self.min_road_dist(cx_p, cz_p, 11)
                if 4.5 <= d_road <= 10.5 and self.place_power_pole(cx_p, cz_p, cross_axis=ax, broken=brk, seed=200 + idx, require_road=True):
                    placed = True
                    break
            if not placed:
                self.features["power_poles_skipped"] += 1

        for idx, (px, pz, ax, brk) in enumerate(ktp_branch):
            placed = False
            for ox, oz in offsets[:49]:
                if self.place_power_pole(px + ox, pz + oz, cross_axis=ax, broken=brk, seed=300 + idx, require_road=False):
                    placed = True
                    break
            if not placed:
                self.features["power_poles_skipped"] += 1

    def build_road_verges_and_trails(self):
        # 1. Soft weathered verges along ALL existing stone roads
        verge_candidates = set()
        for rx, rz in self.road_cols:
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    q = (rx + dx, rz + dz)
                    if q not in self.road_cols and q not in self.has_struct_col and q not in self.water_cols:
                        verge_candidates.add(q)
        for x, z in verge_candidates:
            if self.is_protected_zone(x, z, allow_near_road=True):
                continue
            if not self.is_clear_of_reserved(x, z, 0.5):
                continue
            d1 = any((x + dx, z + dz) in self.road_cols for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            h = det_hash(x, z, 77)
            if d1:
                if h < 0.42:
                    if self.paint_ground(x, z, "coarse_dirt"):
                        self.features["road_verge_cells"] += 1
                elif h < 0.62:
                    if self.paint_ground(x, z, "gravel"):
                        self.features["road_verge_cells"] += 1
                elif h < 0.74:
                    if self.paint_ground(x, z, "dirt"):
                        self.features["road_verge_cells"] += 1
            else:
                if h < 0.24:
                    if self.paint_ground(x, z, "coarse_dirt"):
                        self.features["road_verge_cells"] += 1
                elif h < 0.34:
                    if self.paint_ground(x, z, "podzol"):
                        self.features["road_verge_cells"] += 1

        # 2. Organic worn dirt trails linking main roads cleanly to our new micro-POIs (zero dead ends!)
        trails = [
            # Site 1 Bus Stop -> East Highway
            [(-3740, 2136), (-3740, 2146)],
            # Site 3 Weighbridge -> North Road & Depot corridor (complete through-route)
            [(-4294, 2078), (-4296, 2045), (-4299, 2005)],
            [(-4294, 2093), (-4290, 2135), (-4284, 2180)],
            # Site 4 KTP Substation -> East Road
            [(-3840, 2106), (-3836, 2155), (-3822, 2205), (-3815, 2258)],
            # Site 6 South Ridge Trench Line -> SE Road
            [(-3950, 2560), (-3948, 2595), (-3945, 2635)],
            # Site 8 Central Trackman Post -> Central N-S Highway
            [(-4074, 2300), (-4092, 2308), (-4108, 2318)],
        ]
        # Subtle broken stalker footpath to Site 7 (faint concealed stepping track, NOT a highway!)
        for fz in range(2280, 2310):
            fx = -4445 + int(round(math.sin(fz * 0.25) * 1.5))
            if det_hash(fx, fz, 711) < 0.42:
                self.paint_ground(fx, fz, "podzol" if det_hash(fx, fz, 712) < 0.55 else "coarse_dirt")
        for tidx, pts in enumerate(trails):
            xs = [p[0] for p in pts]
            zs = [p[1] for p in pts]
            for x in range(int(min(xs)) - 4, int(max(xs)) + 5):
                for z in range(int(min(zs)) - 4, int(max(zs)) + 5):
                    if self.is_protected_zone(x, z, allow_near_road=True):
                        continue
                    if (x, z) in self.road_cols or (x, z) in self.has_struct_col or (x, z) in self.has_tree_col:
                        continue
                    wobble = fbm2(x, z, 3.1 + tidx) * 0.9
                    d = polyline_dist(x, z, pts) + wobble * 0.55
                    if d <= 1.45:
                        mat = "coarse_dirt" if det_hash(x, z, 91 + tidx) < 0.70 else "dirt"
                        if self.paint_ground(x, z, mat):
                            self.features["trail_cells"] += 1
                    elif d <= 2.35 and det_hash(x, z, 92 + tidx) < 0.35:
                        if self.paint_ground(x, z, "coarse_dirt"):
                            self.features["trail_cells"] += 1

    # ------------------------------------------------------------------
    # LAYER 3: GLOBAL NATURAL PASS (Spruce groves, boulders, deadwood, flora)
    # ------------------------------------------------------------------
    def build_global_natural_pass(self):
        # 1. Clustered spruce groves framing Svalka's emptiest open sectors (zero grid rows!)
        grove_seeds = [
            # West slope & approaches (framing West Highway & SW flank)
            (-4590, 2235, 5), (-4535, 2345, 6), (-4485, 2350, 5), (-4430, 2365, 5),
            (-4555, 1970, 5), (-4495, 1960, 4),
            # North-central corridor (between Depot, North Bus Park & North Station)
            (-4335, 2115, 5), (-4245, 2065, 5), (-4215, 2145, 5), (-4155, 2065, 5),
            # Huge NE & East empty arc (between Tanks, Dead Grove, KTP & East Highway)
            (-3975, 2095, 6), (-3925, 2155, 6), (-3885, 2060, 6), (-3805, 2035, 6),
            (-3745, 2045, 6), (-3695, 2015, 5), (-3785, 2180, 5), (-3725, 2225, 6),
            (-3675, 2265, 6), (-3635, 2215, 5), (-3755, 2315, 5), (-3665, 2345, 5),
            # South-central empty highway valley & flanks
            (-4050, 2345, 5), (-3965, 2355, 5), (-4015, 2545, 6), (-3955, 2555, 6),
            (-3985, 2605, 5), (-3895, 2415, 5), (-3865, 2375, 5),
            # SE open edge
            (-3705, 2545, 5), (-3655, 2585, 5), (-3755, 2595, 5),
            # Additional open hills & corridors
            (-4355, 2145, 6), (-4260, 2140, 6), (-4175, 2115, 5), (-4045, 2135, 6),
            (-3945, 2055, 6), (-3875, 2165, 6), (-3765, 2095, 6), (-3695, 2205, 6),
            (-4010, 2325, 6), (-3925, 2450, 6), (-4510, 2385, 5), (-4465, 2235, 5),
        ]
        for gidx, (gx, gz, count) in enumerate(grove_seeds):
            rng = random.Random(9000 + gidx * 37)
            for ti in range(count):
                ang = rng.uniform(0, math.tau)
                dist = rng.uniform(0.0, 15.0)
                tx = int(round(gx + math.cos(ang) * dist))
                tz = int(round(gz + math.sin(ang) * dist))
                if not self.is_clear_of_reserved(tx, tz, 4.5):
                    continue
                h = rng.randint(8, 13)
                if self.place_spruce_tree(tx, tz, height=h, seed=9100 + gidx * 100 + ti):
                    if rng.random() < 0.60:
                        self.place_shrub(tx + rng.choice([-3, -2, 2, 3]), tz + rng.choice([-3, -2, 2, 3]), seed=9200 + gidx * 100 + ti)

        # 2. Organic non-grid scatter of glacial boulders, fallen logs, stumps & irregular meadow shrubs
        rng_sc = random.Random(314159)
        for idx in range(2400):
            jx = rng_sc.randint(self.xmin + 16, self.xmax - 16)
            jz = rng_sc.randint(self.zmin + 16, self.zmax - 16)
            if self.is_protected_zone(jx, jz, allow_near_road=False):
                continue
            if not self.is_clear_of_reserved(jx, jz, 5.5):
                continue
            if self.has_tree_near(jx, jz, 4) or self.has_struct_or_road_near(jx, jz, 4):
                continue
            roll = rng_sc.random()
            seed = (jx * 73856093 ^ jz * 19349663 ^ idx) & 0x7FFFFFFF
            if roll < 0.34:
                r = 1.65 + rng_sc.random() * 1.30
                h = 1 if r < 2.05 else 2
                self.place_boulder(jx, jz, radius=r, height=h, seed=seed)
            elif roll < 0.50:
                ax = "x" if rng_sc.random() < 0.5 else "z"
                ln = rng_sc.randint(4, 6)
                self.place_fallen_log(jx, jz, axis=ax, length=ln, seed=seed)
            elif roll < 0.64:
                self.place_dead_spruce(jx, jz, seed=seed)
            elif fbm2(jx * 0.6, jz * 0.6, 77.3) > 0.12:
                # Clustered irregular understory shrubs (strictly non-grid!)
                self.place_shrub(jx, jz, seed=seed)
                if rng_sc.random() < 0.42:
                    self.place_shrub(jx + rng_sc.choice([-3, -2, 2, 3]), jz + rng_sc.choice([-3, -2, 2, 3]), seed=seed + 13)

        # 3. Cohesive organic soil patches (podzol / coarse_dirt) + clustered wild flora across open Svalka
        for (x, z), (y, raw_n, eff_n) in list(self.surf.items()):
            if eff_n != "minecraft:grass_block":
                continue
            if (x, z) in self.has_struct_col or (x, z) in self.road_cols or (x, z) in self.water_cols:
                continue
            if self.is_protected_zone(x, z, allow_near_road=True):
                continue
            if not self.is_clear_of_reserved(x, z, 2.0):
                continue

            n_patch = fbm2(x * 0.45, z * 0.45, 13.7)
            n_fine = fbm2(x * 1.15, z * 1.15, 29.3)
            h = det_hash(x, z, 601)

            if n_patch > 0.62 and n_fine > 0.20:
                if self.paint_ground(x, z, "podzol"):
                    self.features["soil_patches"] += 1
            elif n_patch < -0.64 and n_fine > 0.25:
                if self.paint_ground(x, z, "coarse_dirt"):
                    self.features["soil_patches"] += 1

            if (x, z) not in self.has_tree_col:
                flora_wave = fbm2(x * 0.85, z * 0.85, 51.4)
                if flora_wave > 0.46 and h < 0.14:
                    p_roll = det_hash(x, z, 602)
                    if p_roll < 0.50:
                        self.place_plant_safe(x, z, "tall_grass")
                    elif p_roll < 0.78:
                        self.place_plant_safe(x, z, "fern")
                    else:
                        self.place_plant_safe(x, z, "large_fern")

    def build(self):
        # 1. Build all 8 authored micro-POIs first so infrastructure & nature frame them cleanly
        self.build_site_1_east_bus_stop()
        self.build_site_2_west_road_ambush()
        self.build_site_3_north_weighbridge()
        self.build_site_4_ne_ktp_substation()
        self.build_site_5_east_scrap_yard()
        self.build_site_6_south_trench_line()
        self.build_site_7_sw_forest_stash()
        self.build_site_8_central_trackman_post()
        # 2. Soviet power line (ЛЭП) network & road verges/trails
        self.build_power_lines()
        self.build_road_verges_and_trails()
        # 3. Global natural layer (spruces, boulders, logs, stumps, soil variation & flora)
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
            plan = SvalkaOpenPlan(view)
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
                with tempfile.TemporaryDirectory(prefix="svalka-open-stage-", dir=backups_dir) as folder:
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
                    backup = backups_dir / ("svalka-open-areas-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                            fd, tmp_name = tempfile.mkstemp(prefix=".svalka-", suffix=".tmp", dir=p.parent)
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
