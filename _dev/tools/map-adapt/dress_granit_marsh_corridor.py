"""Dress the Granit-to-Highway military supply road and Western Marsh trail in saves/projecty-world.

Dry-run by default. --apply requires Minecraft closed, deployed LandscapeProp
mod assets, exclusive session.lock, staged MCA + entity MCA + prop JSONs, and
recoverable SHA-256 backups. Never modifies the protected character template.
"""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
import copy
from datetime import datetime, timezone
import gzip
import json
import math
from pathlib import Path
import random
import shutil
import struct
import subprocess
import tempfile
import uuid
import zipfile
import zlib

from dress_agroprom import (
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    NATURAL,
    PLANTS,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
)
from nbtlib import get, get_list, read_nbt, set_value, write_nbt
from rebuild_agroprom_tractor import add_light_halo
from smooth_terrain import chunk_index, read_chunk_from_region, rewrite_regions
from svalka_smooth_transaction import atomic_copy, locked, manifest
import smooth_profile as smooth_prof
import smooth_terrain as terrain

WORLD = INSTANCE / "saves/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"
SOIL = NATURAL | {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt",
    "minecraft:moss_block", "minecraft:podzol", "minecraft:mud",
    "minecraft:packed_mud", "minecraft:gravel", "minecraft:rooted_dirt",
}
SUBSOIL = {
    "minecraft:stone", "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:andesite",
}
BOUNDS = (-5540, -5390, 2206, 2466)
LANDSCAPE_INDEX = Path("data/project_y_landscape_props.json")
TREE_INDEX = Path("data/project_y_tree_props.json")


def ensure_closed():
    deploy = Path(__file__).resolve().parents[1] / "deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


def verify_deployed_mod():
    for path in (INSTANCE / "mods").glob("*.jar"):
        with zipfile.ZipFile(path) as jar:
            names = set(jar.namelist())
            if "com/example/examplemod/content/props/LandscapeProp.class" in names:
                assert "assets/examplemod/landscape_props/truck_wreck_flatbed.mesh.gz" in names, (
                    f"Missing landscape_props mesh in {path}"
                )
                return str(path)
    raise RuntimeError("Deployed mod JAR does not contain LandscapeProp; close game and run build/deploy first.")


def polyline_dist(x: float, z: float, pts: list[tuple[float, float]]) -> tuple[float, float]:
    best_d = 1e9
    best_t = 0.0
    total = 0.0
    segs = []
    for a, b in zip(pts, pts[1:]):
        ln = math.hypot(b[0] - a[0], b[1] - a[1])
        segs.append((a, b, ln, total))
        total += ln
    for (ax, az), (bx, bz), ln, acc in segs:
        if ln < 1e-6:
            continue
        t = max(0.0, min(1.0, ((x - ax) * (bx - ax) + (z - az) * (bz - az)) / (ln * ln)))
        d = math.hypot(x - (ax + t * (bx - ax)), z - (az + t * (bz - az)))
        if d < best_d:
            best_d = d
            best_t = (acc + t * ln) / max(total, 1e-6)
    return best_d, best_t


def sample_polyline(pts: list[tuple[float, float]], spacing: float, offset_right: float = 0.0) -> list[tuple[float, float, float]]:
    """Sample points every ~spacing metres along polyline with perpendicular offset (+right = east when heading south)."""
    segs = []
    total = 0.0
    for a, b in zip(pts, pts[1:]):
        ln = math.hypot(b[0] - a[0], b[1] - a[1])
        if ln > 1e-6:
            segs.append((a, b, ln, total))
            total += ln
    count = max(2, int(round(total / spacing)) + 1)
    out = []
    for i in range(count):
        s = (total - 8.0) * (i / max(count - 1, 1)) + 4.0
        for (ax, az), (bx, bz), ln, acc in segs:
            if acc <= s <= acc + ln + 1e-6:
                t = max(0.0, min(1.0, (s - acc) / ln))
                tx, tz = (bx - ax) / ln, (bz - az) / ln
                # Perpendicular vector to the right of forward vector (tx, tz): (tz, -tx)
                rx, rz = tz, -tx
                px = ax + tx * (t * ln) + rx * offset_right
                pz = az + tz * (t * ln) + rz * offset_right
                yaw = math.degrees(math.atan2(-tx, tz))
                out.append((px, pz, yaw))
                break
    return out


class CorridorPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.landscape_props: list[dict] = []
        self.tree_props: list[dict] = []
        self.cubic_trees: Counter = Counter()
        self.zcraft_anchors: list[dict] = []
        self.solid_footprints: list[tuple[float, float, float]] = []
        self.jar = zipfile.ZipFile(INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar")
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]
        self.spawn_west = next(o for o in view.zones["objects"] if o["id"] == "raid_spawn_west")["position"]
        self.surface_cache: dict[tuple[int, int], tuple[int, str]] = {}
        self.wood_cols: set[tuple[int, int]] = set()
        self._scan_existing_woods()

    def _scan_existing_woods(self):
        woods = {"minecraft:spruce_wood", "minecraft:birch_log", "minecraft:oak_log"}
        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not self.view.allowed(x, z):
                    continue
                for y in range(68, 102):
                    if get(self.view.block((x, y, z)), "Name") in woods:
                        self.wood_cols.add((x, z))
                        break

    def has_tree_nearby(self, x: float, z: float, radius: float = 3.0) -> bool:
        bx, bz = math.floor(x), math.floor(z)
        r_ceil = math.ceil(radius)
        for dx in range(-r_ceil, r_ceil + 1):
            for dz in range(-r_ceil, r_ceil + 1):
                if (bx + dx, bz + dz) in self.wood_cols:
                    if math.hypot((bx + dx + 0.5) - x, (bz + dz + 0.5) - z) <= radius:
                        return True
        return False

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def allowed(self, x: int, z: int) -> bool:
        return (
            BOUNDS[0] <= x <= BOUNDS[1]
            and BOUNDS[2] <= z <= BOUNDS[3]
            and self.view.allowed(x, z)
        )

    def near_spawn(self, x: float, z: float, margin: float = 5.5) -> bool:
        return math.hypot(x - self.spawn_west["x"], z - self.spawn_west["z"]) <= margin

    def natural_frame(self, p: tuple[int, int, int]) -> bool:
        be = self.view.entities.get(p)
        if get(self.view.block(p), "Name") != FRAME or not be:
            return False
        camo_name = get(get(get(be, "camo", {}), "state", {}), "Name")
        return camo_name in SOIL

    def ground_surface(self, x: int, z: int) -> tuple[int, str] | None:
        if (x, z) in self.surface_cache:
            return self.surface_cache[(x, z)]
        for y in range(110, 62, -1):
            b = self.view.block((x, y, z))
            n = get(b, "Name")
            if (
                n in AIR
                or n in PLANTS
                or n.endswith("_leaves")
                or n.endswith("_log")
                or n.endswith("_wood")
                or (2212 <= z <= 2450 and n.endswith("_wall"))
                or n == "examplemod:prop_collider"
            ):
                continue
            self.surface_cache[(x, z)] = (y, n)
            return y, n
        return None

    def block_corner_heights(self, bx: int, bz: int) -> tuple[float, float, float, float] | None:
        """Return (NW, SW, SE, NE) absolute Y heights in blocks for ground block at (bx, bz)."""
        surf = self.ground_surface(bx, bz)
        if not surf:
            return None
        y, n = surf
        if n == "minecraft:water":
            w = y + 0.10
            return (w, w, w, w)
        if n == FRAME:
            be = self.bes.get((bx, y, bz)) or self.view.entities.get((bx, y, bz)) or {}
            if get(be, "face", 1) == 1 and "offsets" in be:
                off = get(be, "offsets", 0)
                return tuple((16 * (y + 1) - ((off >> (5 * i)) & 31)) / 16.0 for i in range(4))
        if n.startswith("framedblocks:"):
            st = self.edits.get((bx, y, bz)) or self.view.block((bx, y, bz))
            be = self.bes.get((bx, y, bz)) or self.view.entities.get((bx, y, bz)) or {}
            try:
                hs = smooth_prof.decode(st, be, y)
                return tuple(h / 16.0 for h in hs)
            except Exception:
                pass
        top = float(y + 1)
        return (top, top, top, top)

    def exact_surface_y(self, x: float, z: float) -> float | None:
        bx, bz = math.floor(x), math.floor(z)
        hs = self.block_corner_heights(bx, bz)
        if hs is None:
            return None
        nw, sw, se, ne = hs
        u = max(0.0, min(1.0, x - bx))
        v = max(0.0, min(1.0, z - bz))
        return (
            nw * (1.0 - u) * (1.0 - v)
            + sw * (1.0 - u) * v
            + se * u * v
            + ne * u * (1.0 - v)
        )

    def sample_ring(self, x: float, z: float, radius: float) -> list[float]:
        hs = []
        hc = self.exact_surface_y(x, z)
        if hc is not None:
            hs.append(hc)
        if radius > 0.05:
            for ring_r, count in ((radius * 0.5, 4), (radius, 8)):
                for i in range(count):
                    ang = 2.0 * math.pi * i / count
                    h = self.exact_surface_y(x + math.cos(ang) * ring_r, z + math.sin(ang) * ring_r)
                    if h is not None:
                        hs.append(h)
        return hs

    def is_water_near(self, x: float, z: float, radius: float = 0.9) -> bool:
        for dx in (-radius, 0.0, radius):
            for dz in (-radius, 0.0, radius):
                surf = self.ground_surface(math.floor(x + dx), math.floor(z + dz))
                if not surf or surf[1] == "minecraft:water":
                    return True
        return False

    def fit_slope(self, x: float, z: float, yaw: float, rx: float, rz: float, max_deg: float = 18.0) -> tuple[float, float]:
        """Compute (pitch, roll) in degrees aligned to terrain along local +Z (forward) and +X (right)."""
        rad = math.radians(yaw)
        fx, fz = -math.sin(rad), math.cos(rad)
        ux, uz = math.cos(rad), math.sin(rad)
        hf_pos = self.exact_surface_y(x + fx * rz, z + fz * rz)
        hf_neg = self.exact_surface_y(x - fx * rz, z - fz * rz)
        hx_pos = self.exact_surface_y(x + ux * rx, z + uz * rx)
        hx_neg = self.exact_surface_y(x - ux * rx, z - uz * rx)
        pitch = 0.0
        roll = 0.0
        if hf_pos is not None and hf_neg is not None and rz > 0.05:
            pitch = -math.degrees(math.atan2(hf_pos - hf_neg, 2.0 * rz))
        if hx_pos is not None and hx_neg is not None and rx > 0.05:
            roll = math.degrees(math.atan2(hx_pos - hx_neg, 2.0 * rx))
        pitch = max(-max_deg, min(max_deg, pitch))
        roll = max(-max_deg, min(max_deg, roll))
        return pitch, roll

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        if not self.allowed(x, z) or not (62 <= y <= 110):
            raise ValueError(f"Out of bounds edit {pos}")
        old_n = get(self.view.block(pos), "Name")
        if (
            old_n not in AIR | PLANTS | SOIL | SUBSOIL | {"minecraft:water", "minecraft:spruce_wood", "minecraft:spruce_leaves", "minecraft:oak_log", "minecraft:birch_log", "minecraft:spruce_log"}
            and not self.natural_frame(pos)
        ):
            raise ValueError(f"Protected block at {pos}: {old_n}")
        if pos in self.view.entities and not self.natural_frame(pos):
            raise ValueError(f"Protected block entity at {pos}")
        self.edits[pos] = block
        if entity is not None:
            self.bes[pos] = entity
        else:
            self.bes.pop(pos, None)

    def set_ground_material(self, x: int, z: int, material: str):
        if not self.allowed(x, z):
            return
        surf = self.ground_surface(x, z)
        if not surf:
            return
        y, orig = surf
        p = (x, y, z)
        if orig == FRAME:
            camo_mat = "packed_mud" if material == "mud" else material
            b = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
            be = copy.deepcopy(self.bes.get(p) or self.view.entities[p])
            be["camo"][1]["state"] = (10, b)
            self.put(p, copy.deepcopy(self.edits.get(p) or self.view.block(p)), be)
        elif orig in SOIL:
            b = state(material, **({"snowy": "false"} if material == "grass_block" else {}))
            self.put(p, b)
            self.surface_cache[(x, z)] = (y, get(b, "Name"))

    def clear_plants(self, x: int, z: int, y_base: int):
        for dy in (1, 2):
            q = (x, y_base + dy, z)
            if self.name(q) in PLANTS:
                self.put(q, state("air"))

    def place_zcraft(self, name: str, x: int, z: int, facing: str = "south") -> bool:
        surf = self.ground_surface(x, z)
        if not surf:
            return False
        y_ground, orig = surf
        if orig == "minecraft:water":
            return False
        pos = (x, y_ground + 1, z)
        shape = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if shape is None:
            return False
        cells = {unpacked_position(k) for k in shape["shapes"]} | {(0, 0, 0)}
        for dx, dy, dz in cells:
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            if not self.allowed(q[0], q[2]) or self.name(q) not in AIR | PLANTS:
                return False
            if dy == 0:
                below = (q[0], q[1] - 1, q[2])
                bn = self.name(below)
                if bn in AIR | {"minecraft:water"}:
                    return False
        for dx, dy, dz in cells:
            if dy == 0:
                below = (pos[0] + dx, pos[1] - 1, pos[2] + dz)
                if self.name(below) == FRAME:
                    self.put(below, state("coarse_dirt"))
        for dx, dy, dz in cells:
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            if self.name(q) in PLANTS:
                self.put(q, state("air"))
            if q == pos:
                self.put(q, state("zcraft_decorations:" + name, facing=facing))
            else:
                self.put(
                    q,
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, q[0]),
                        "y": (3, q[1]),
                        "z": (3, q[2]),
                        "Origin": (4, packed_position(pos)),
                        "BlockName": (8, name),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        self.zcraft_anchors.append({"id": name, "pos": pos, "facing": facing})
        return True

    def add_landscape_prop(
        self,
        form: str,
        x: float,
        z: float,
        yaw: float,
        pitch: float = 0.0,
        roll: float = 0.0,
        scale: float = 1.0,
        y_override: float | None = None,
        solid_radius: float = 0.0,
    ) -> dict | None:
        if not self.allowed(math.floor(x), math.floor(z)):
            return None
        y = y_override if y_override is not None else self.exact_surface_y(x, z)
        if y is None:
            return None
        if solid_radius > 0:
            for sx, sz, sr in self.solid_footprints:
                if math.hypot(x - sx, z - sz) < (solid_radius + sr):
                    return None
            self.solid_footprints.append((x, z, solid_radius))
        pid = str(uuid.uuid5(uuid.NAMESPACE_URL, f"project-y:corridor:{form}:{x:.2f},{y:.2f},{z:.2f}:{yaw:.1f}"))
        entry = {
            "id": pid,
            "dimension": "minecraft:overworld",
            "form": form,
            "x": round(x, 3),
            "y": round(y, 3),
            "z": round(z, 3),
            "yaw": round(yaw, 2),
            "pitch": round(pitch, 2),
            "roll": round(roll, 2),
            "scale": round(scale, 3),
        }
        self.landscape_props.append(entry)
        return entry

    def add_grounded_prop(
        self,
        form: str,
        x: float,
        z: float,
        yaw: float,
        footprint_radius: float,
        scale: float = 1.0,
        solid_radius: float = 0.0,
        sink: float = 0.08,
        align_slope: bool = False,
        max_slope: float = 0.85,
        check_water: bool = True,
    ) -> dict | None:
        r = footprint_radius * scale
        best = None
        candidates = [(x, z)] + [
            (x + math.cos(a) * d, z + math.sin(a) * d)
            for d in (0.7, 1.3)
            for a in (0.0, math.pi * 0.5, math.pi, math.pi * 1.5)
        ]
        for cx, cz in candidates:
            if not self.allowed(math.floor(cx), math.floor(cz)):
                continue
            if check_water and self.is_water_near(cx, cz, max(0.7, r)):
                continue
            hs = self.sample_ring(cx, cz, r)
            if not hs:
                continue
            spread = max(hs) - min(hs)
            if spread <= max_slope:
                best = (cx, cz, hs, spread)
                break
            if best is None or spread < best[3]:
                best = (cx, cz, hs, spread)
        if best is None or best[3] > max_slope * 1.25:
            return None
        cx, cz, hs, _ = best
        pitch, roll = (0.0, 0.0)
        if align_slope:
            pitch, roll = self.fit_slope(cx, cz, yaw, r * 0.8, r * 0.8, max_deg=14.0)
            rad = math.radians(yaw)
            sr = math.sin(math.radians(roll))
            sp = math.sin(math.radians(pitch))
            # Adjust per-point elevation relative to rotated prop plane so sloped ground stays tight without burying center
            plane_y_reqs = []
            for rr in (0.0, r * 0.5, r):
                cnt = 1 if rr == 0.0 else 8
                for i in range(cnt):
                    a = 2.0 * math.pi * i / cnt
                    lx, lz = math.cos(a) * rr, math.sin(a) * rr
                    wx = cx + lx * math.cos(rad) - lz * math.sin(rad)
                    wz = cz + lx * math.sin(rad) + lz * math.cos(rad)
                    gh = self.exact_surface_y(wx, wz)
                    if gh is not None:
                        plane_y_reqs.append(gh - (lx * sr - lz * sp))
            y_ground = min(plane_y_reqs) - sink
        else:
            y_ground = min(hs) - sink
        return self.add_landscape_prop(
            form, cx, cz, yaw=yaw, pitch=pitch, roll=roll, scale=scale, y_override=y_ground, solid_radius=solid_radius
        )

    def place_fallen_log(
        self,
        fx: float,
        fz: float,
        preferred_yaw: float,
        solid_radius: float = 0.9,
        clear_fn=None,
    ) -> dict | None:
        best = None
        shifts = [(0.0, 0.0)] + [
            (math.cos(a) * d, math.sin(a) * d) for d in (0.9, 1.8) for a in (0.0, math.pi * 0.5, math.pi, math.pi * 1.5)
        ]
        yaw_opts = [preferred_yaw, preferred_yaw + 25.0, preferred_yaw - 25.0, preferred_yaw + 60.0, preferred_yaw - 60.0]
        s_pts = [-2.35 + 0.47 * k for k in range(11)]
        for dx, dz in shifts:
            cx, cz = fx + dx, fz + dz
            if not self.allowed(math.floor(cx), math.floor(cz)) or self.near_spawn(cx, cz, 5.5):
                continue
            if clear_fn and not clear_fn(cx, cz):
                continue
            if self.has_tree_nearby(cx, cz, 2.5) or self.is_water_near(cx, cz, 2.6):
                continue
            for yaw in yaw_opts:
                rad = math.radians(yaw)
                ux, uz = -math.sin(rad), math.cos(rad)
                hs = []
                ok = True
                for s in s_pts:
                    h = self.exact_surface_y(cx + ux * s, cz + uz * s)
                    if h is None:
                        ok = False
                        break
                    hs.append(h)
                if not ok:
                    continue
                # Linear fit y = a + b*s (in world along +Z_local)
                n = len(s_pts)
                b = sum(s_pts[i] * (hs[i] - sum(hs) / n) for i in range(n)) / sum(s * s for s in s_pts)
                a = sum(hs) / n
                pitch = -math.degrees(math.atan(b))
                if abs(pitch) > 22.0:
                    continue
                # Required center Y so every point along trunk (including root collar) is flush/slightly embedded
                max_up_residual = max(a + b * s - hs[i] for i, s in enumerate(s_pts))
                min_down_residual = min(a + b * s - hs[i] for i, s in enumerate(s_pts))
                y_fit = a - max_up_residual - 0.06
                embed_mid = hs[n // 2] - y_fit
                score = (max_up_residual - min_down_residual) + abs(pitch) * 0.02 + max(0.0, embed_mid - 0.25) * 2.0
                if embed_mid > 0.40:
                    continue
                if best is None or score < best[0]:
                    best = (score, cx, cz, yaw, pitch, y_fit)
        if best is None:
            return None
        _, cx, cz, yaw, pitch, y_fit = best
        log = self.add_landscape_prop(
            "fallen_log", cx, cz, yaw=yaw, pitch=pitch, roll=0.0, scale=1.0, y_override=y_fit, solid_radius=solid_radius
        )
        if log:
            rad = math.radians(yaw)
            ux, uz = -math.sin(rad), math.cos(rad)
            for step in (-1.6, -0.6, 0.5, 1.5):
                bx = math.floor(cx + ux * step)
                bz = math.floor(cz + uz * step)
                surf = self.ground_surface(bx, bz)
                if surf and surf[1] != "minecraft:water":
                    self.place_collider(bx, surf[0] + 1, bz, "low")
        return log

    def place_collider(self, x: int, y: int, z: int, kind: str = "half"):
        if not self.allowed(x, z):
            return
        if self.name((x, y, z)) in AIR | PLANTS:
            self.put((x, y, z), state("examplemod:prop_collider", kind=kind))

    def place_cubic_spruce(self, tx: int, tz: int, height: int = 12, seed: int = 1) -> bool:
        """Place an authentic project-style cubic spruce tree using spruce_wood + spruce_leaves."""
        if not self.allowed(tx, tz) or self.near_spawn(tx + 0.5, tz + 0.5, 6.0) or self.has_tree_nearby(tx + 0.5, tz + 0.5, 3.6):
            return False
        surf = self.ground_surface(tx, tz)
        if not surf or surf[1] == "minecraft:water":
            return False
        # Require calm ground across 3x3 root zone so roots never overhang a steep cliff
        hs = [self.exact_surface_y(tx + 0.5 + dx, tz + 0.5 + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)]
        hs = [h for h in hs if h is not None]
        if not hs or max(hs) - min(hs) > 0.75:
            return False
        base_y = math.floor(min(hs))
        rng = random.Random(seed)
        self.solid_footprints.append((tx + 0.5, tz + 0.5, 1.3))
        self.wood_cols.add((tx, tz))

        def set_wood(px: int, py: int, pz: int):
            if not self.allowed(px, pz) or not (62 <= py <= 108):
                return
            if self.name((px, py, pz)) in AIR | PLANTS | SOIL | SUBSOIL or self.natural_frame((px, py, pz)):
                self.put((px, py, pz), state("spruce_wood"))

        def set_leaf(px: int, py: int, pz: int):
            if not self.allowed(px, pz) or not (62 <= py <= 108):
                return
            if self.name((px, py, pz)) in AIR | PLANTS:
                self.put((px, py, pz), state("spruce_leaves", distance="1", persistent="true", waterlogged="false"))

        # Grounded root collar & flared buttress roots buried cleanly below slope
        set_wood(tx, base_y, tz)
        set_wood(tx, base_y + 1, tz)
        for rx, rz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            if rng.random() < 0.75:
                s_adj = self.ground_surface(tx + rx, tz + rz)
                ry = min(base_y, s_adj[0]) if s_adj else base_y
                set_wood(tx + rx, ry, tz + rz)
                if ry + 1 <= base_y + 1 and rng.random() < 0.45:
                    set_wood(tx + rx, ry + 1, tz + rz)

        # Vertical main trunk
        for dy in range(1, height):
            set_wood(tx, base_y + dy, tz)

        # Tiered asymmetrical conifer foliage whorls starting around dy=3
        start_dy = 3 if height <= 11 else 4
        for dy in range(start_dy, height + 2):
            progress = (dy - start_dy) / max(height + 1 - start_dy, 1)
            # Layered conical profile with slight scalloped tiers
            tier = (dy - start_dy) % 3
            base_r = max(0.0, (1.0 - progress) * (2.6 if height >= 13 else 2.2))
            if tier == 0 and dy < height - 1:
                base_r += 0.65
            elif tier == 2 and dy < height - 2:
                base_r = max(0.8, base_r - 0.55)
            r_ceil = math.ceil(base_r) + 1
            for dx in range(-r_ceil, r_ceil + 1):
                for dz in range(-r_ceil, r_ceil + 1):
                    d = math.hypot(dx, dz)
                    if dy >= height:
                        if d == 0:
                            set_leaf(tx, base_y + dy, tz)
                        continue
                    if d == 0:
                        continue
                    if d <= 1.45 and tier == 0 and progress < 0.65 and rng.random() < 0.35:
                        set_wood(tx + dx, base_y + dy, tz + dz)
                    elif d <= base_r + rng.uniform(-0.25, 0.25):
                        set_leaf(tx + dx, base_y + dy, tz + dz)
        self.cubic_trees["cubic_spruce"] += 1
        return True

    def place_cubic_dead_tree(self, tx: int, tz: int, height: int = 7, seed: int = 1) -> bool:
        """Place a leafless cubic dead tree out of spruce_wood in matching project tree aesthetic."""
        if not self.allowed(tx, tz) or self.near_spawn(tx + 0.5, tz + 0.5, 6.0) or self.has_tree_nearby(tx + 0.5, tz + 0.5, 3.4):
            return False
        hs = [self.exact_surface_y(tx + 0.5 + dx, tz + 0.5 + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)]
        hs = [h for h in hs if h is not None]
        if not hs or max(hs) - min(hs) > 0.85:
            return False
        base_y = math.floor(min(hs))
        rng = random.Random(seed)
        self.solid_footprints.append((tx + 0.5, tz + 0.5, 1.0))
        self.wood_cols.add((tx, tz))

        def set_wood(px: int, py: int, pz: int):
            if self.allowed(px, pz) and 62 <= py <= 108:
                if self.name((px, py, pz)) in AIR | PLANTS | SOIL | SUBSOIL or self.natural_frame((px, py, pz)):
                    self.put((px, py, pz), state("spruce_wood"))

        # Buried root flare
        for ry in range(base_y - 1, base_y + 1):
            set_wood(tx, ry, tz)
        for rx, rz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            if rng.random() < 0.70:
                s_adj = self.ground_surface(tx + rx, tz + rz)
                ry = min(base_y, s_adj[0]) if s_adj else base_y
                set_wood(tx + rx, ry, tz + rz)

        # Crooked leafless trunk
        cx, cz = tx, tz
        lean_dx = rng.choice((-1, 0, 1))
        lean_dz = rng.choice((-1, 0, 1))
        for dy in range(1, height + 1):
            if dy == height // 2:
                cx += lean_dx
                set_wood(cx, base_y + dy, cz)
            elif dy == height - 1:
                cz += lean_dz
            set_wood(cx, base_y + dy, cz)

        # 3-4 stark angular dry boughs
        dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)]
        rng.shuffle(dirs)
        for idx, (dx, dz) in enumerate(dirs[:3]):
            by = base_y + 3 + idx
            if by > base_y + height - 1:
                continue
            bx, bz = (tx, tz) if by < base_y + height // 2 else (cx, cz)
            set_wood(bx + dx, by, bz + dz)
            set_wood(bx + dx * 2, by + 1, bz + dz * 2)
            if rng.random() < 0.5:
                set_wood(bx + dx * 2 + dz, by + 1, bz + dz * 2 - dx)
        self.cubic_trees["cubic_dead_tree"] += 1
        return True

    def place_cubic_snag(self, tx: int, tz: int, height: int = 3, seed: int = 1) -> bool:
        """Place a broken leafless cubic snag/stump out of spruce_wood buried cleanly into soil."""
        if not self.allowed(tx, tz) or self.near_spawn(tx + 0.5, tz + 0.5, 6.0) or self.has_tree_nearby(tx + 0.5, tz + 0.5, 3.0):
            return False
        hs = [self.exact_surface_y(tx + 0.5 + dx, tz + 0.5 + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)]
        hs = [h for h in hs if h is not None]
        if not hs or max(hs) - min(hs) > 0.80:
            return False
        base_y = math.floor(min(hs))
        rng = random.Random(seed)
        self.solid_footprints.append((tx + 0.5, tz + 0.5, 0.85))
        self.wood_cols.add((tx, tz))

        def set_wood(px: int, py: int, pz: int):
            if self.allowed(px, pz) and 62 <= py <= 108:
                if self.name((px, py, pz)) in AIR | PLANTS | SOIL | SUBSOIL or self.natural_frame((px, py, pz)):
                    self.put((px, py, pz), state("spruce_wood"))

        for ry in range(base_y - 1, base_y + height + 1):
            set_wood(tx, ry, tz)
        dirs = [(1, 0), (-1, 0), (0, 1), (0, -1)]
        rng.shuffle(dirs)
        for rx, rz in dirs[:3]:
            s_adj = self.ground_surface(tx + rx, tz + rz)
            ry = min(base_y, s_adj[0]) if s_adj else base_y
            set_wood(tx + rx, ry, tz + rz)
        # Broken side fork
        fx, fz = dirs[0]
        set_wood(tx + fx, base_y + max(1, height - 1), tz + fz)
        self.cubic_trees["cubic_snag"] += 1
        return True

    def smooth_corridor_terrain(self, stone_road_pts: list[tuple[float, float]]) -> dict:
        """Eliminate small bumpy ridges/washboard waves while locking perimeter, marsh, and existing trees."""
        sx0, sx1, sz0, sz1 = -5522, -5400, 2212, 2450
        cells: dict[tuple[int, int], dict] = {}
        be_template = None
        for p, ent in self.view.entities.items():
            if get(ent, "id") == FRAME and get(ent, "face") == 1 and "camo" in ent:
                be_template = copy.deepcopy(ent)
                break
        if be_template is None:
            raise RuntimeError("No framed_collapsible_block template found in world")

        for x in range(sx0 - 2, sx1 + 3):
            for z in range(sz0 - 2, sz1 + 3):
                if not self.allowed(x, z):
                    continue
                surf = self.ground_surface(x, z)
                if not surf:
                    continue
                y, n = surf
                hs = [16 * (y + 1)] * 4
                can_decode = True
                camo_state = copy.deepcopy(self.view.block((x, y, z)))
                if n == FRAME:
                    be = self.view.entities.get((x, y, z), {})
                    if get(be, "face", 1) == 1 and "offsets" in be:
                        off = get(be, "offsets", 0)
                        hs = [16 * (y + 1) - ((off >> (5 * i)) & 31) for i in range(4)]
                        camo_state = copy.deepcopy(get(get(be, "camo", {}), "state", state("grass_block", snowy="false")))
                    else:
                        can_decode = False
                elif n.startswith("framedblocks:"):
                    try:
                        hs = smooth_prof.decode(self.view.block((x, y, z)), self.view.entities.get((x, y, z), {}), y)
                    except Exception:
                        can_decode = False

                edit = (
                    can_decode
                    and (n == FRAME or n in SOIL)
                    and sx0 <= x <= sx1
                    and sz0 <= z <= sz1
                    and not (z >= 2354 and x <= -5494)
                    and not self.near_spawn(x + 0.5, z + 0.5, 4.2)
                )
                cells[(x, z)] = {
                    "y": y,
                    "hs": hs,
                    "edit": edit,
                    "orig_name": n,
                    "camo": camo_state,
                }

        # Collect vertex incidence (NW, SW, SE, NE -> offsets (0,0), (0,1), (1,1), (1,0))
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))
        adj_cells = defaultdict(list)
        v_vals = defaultdict(list)
        for (x, z), c in cells.items():
            for ci, (dx, dz) in enumerate(corners):
                v = (x + dx, z + dz)
                adj_cells[v].append((x, z, ci))
                v_vals[v].append((c["hs"][ci], c["edit"]))

        fixed_v: dict[tuple[int, int], int] = {}
        target_v: dict[tuple[int, int], float] = {}
        for v, entries in v_vals.items():
            # Require all 4 surrounding cells exist to edit interior vertices cleanly
            all_4 = all((v[0] + dx, v[1] + dz) in cells for dx in (-1, 0) for dz in (-1, 0))
            non_ed = [hv for hv, ed in entries if not ed]
            if not all_4 or non_ed:
                # Any vertex touching a non-editable cell stays fixed to prevent boundary seams
                avg = round(sum(non_ed) / len(non_ed)) if non_ed else round(sum(hv for hv, _ in entries) / len(entries))
                fixed_v[v] = avg
                target_v[v] = float(avg)
            else:
                target_v[v] = sum(hv for hv, _ in entries) / len(entries)

        # Pure smooth Laplacian relaxation preserving natural forest ridge crest while removing washboard bumps
        orig_target = dict(target_v)
        free_verts = sorted(v for v in target_v if v not in fixed_v)
        wood_anchor = {}
        for v in free_verts:
            if self.has_tree_nearby(float(v[0]), float(v[1]), 1.6):
                wood_anchor[v] = 0.03
        for _ in range(160):
            nxt = dict(target_v)
            for vx, vz in free_verts:
                num = 0.0
                den = 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                                  (1, 1, 1.0), (1, -1, 1.0), (-1, 1, 1.0), (-1, -1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in target_v:
                        num += w * target_v[nv]
                        den += w
                anchor_w = wood_anchor.get((vx, vz), 0.012)
                num += anchor_w * den * orig_target[(vx, vz)]
                den += anchor_w * den
                nxt[(vx, vz)] = num / max(den, 1e-6)
            target_v = nxt

        # Project layers & 1/16 integer heights with guaranteed single-layer cell invariants (like smooth_profile)
        editable_cells = {q for q, c in cells.items() if c["edit"]}
        # If any fixed vertex touches discontinuous non-editable cells (at old vanilla tree cliffs), lock touching edit cells too
        for v, entries in v_vals.items():
            non_ed_set = {hv for hv, ed in entries if not ed}
            if len(non_ed_set) > 1:
                for x, z, _ in adj_cells[v]:
                    editable_cells.discard((x, z))

        # Recompute fixed_v cleanly for remaining editable_cells
        fixed_v.clear()
        for v in target_v:
            non_ed = [cells[(x, z)]["hs"][ci] for x, z, ci in adj_cells[v] if (x, z) not in editable_cells]
            if len(adj_cells[v]) < 4 or non_ed:
                fixed_v[v] = non_ed[0] if non_ed else round(target_v[v])

        layers = {}
        limits = {}
        for q, c in cells.items():
            if q not in editable_cells:
                layers[q] = c["y"]
                limits[q] = [c["y"], c["y"]]
            else:
                low, high = c["y"] - 5, c["y"] + 5
                fhs = [fixed_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners if (q[0] + dx, q[1] + dz) in fixed_v]
                if fhs:
                    low = max(low, math.ceil(max(fhs) / 16.0) - 1)
                    high = min(high, math.floor(min(fhs) / 16.0))
                if low > high:
                    editable_cells.discard(q)
                    layers[q] = c["y"]
                    limits[q] = [c["y"], c["y"]]
                else:
                    limits[q] = [low, high]

        # Propagate feasible +/-1 layer continuity intervals from locked borders
        for _ in range(12):
            changed = False
            for q in sorted(editable_cells):
                lo, hi = limits[q]
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nb = (q[0] + dx, q[1] + dz)
                    if nb in limits:
                        lo = max(lo, limits[nb][0] - 1)
                        hi = min(hi, limits[nb][1] + 1)
                if lo > hi:
                    # Discontinuous natural step next to tree/border: lock this cell untouched
                    editable_cells.discard(q)
                    limits[q] = [cells[q]["y"], cells[q]["y"]]
                    layers[q] = cells[q]["y"]
                    changed = True
                elif [lo, hi] != limits[q]:
                    limits[q] = [lo, hi]
                    changed = True
            if not changed:
                break

        for q in sorted(editable_cells):
            avg_h = sum(target_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners) / 4.0
            pref = math.floor(avg_h / 16.0)
            lo, hi = limits[q]
            layers[q] = max(lo, min(hi, pref))

        # Iterative relaxation on layer differences > 1 across adjacent editable cells
        for _ in range(16):
            l_chg = False
            for q in sorted(editable_cells):
                lo, hi = limits[q]
                nbs = [layers[(q[0] + dx, q[1] + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (q[0] + dx, q[1] + dz) in layers]
                if not nbs:
                    continue
                min_nb, max_nb = min(nbs), max(nbs)
                if max_nb - min_nb <= 2:
                    nlo = max(lo, max_nb - 1)
                    nhi = min(hi, min_nb + 1)
                    if nlo <= nhi:
                        clamped = max(nlo, min(nhi, layers[q]))
                        if clamped != layers[q]:
                            layers[q] = clamped
                            l_chg = True
            if not l_chg:
                break

        # Assign exact 1/16 height to every vertex inside common intersection of its 4 cell layers
        final_v: dict[tuple[int, int], int] = {}
        for v in target_v:
            if v in fixed_v:
                final_v[v] = fixed_v[v]
                continue
            adj_l = [layers[(v[0] + dx, v[1] + dz)] for dx in (-1, 0) for dz in (-1, 0) if (v[0] + dx, v[1] + dz) in layers]
            lo = 16 * max(adj_l)
            hi = 16 * (min(adj_l) + 1)
            if lo > hi:
                # Drop touching editable cells on corner conflict and revert to untouched
                for dx in (-1, 0):
                    for dz in (-1, 0):
                        editable_cells.discard((v[0] + dx, v[1] + dz))
                final_v[v] = round(orig_target[v])
            else:
                final_v[v] = max(lo, min(hi, round(target_v[v])))

        # Write smoothed columns to plan and refresh ground cache
        written = 0
        for q in sorted(editable_cells):
            x, z = q
            old_y = cells[q]["y"]
            new_y = layers[q]
            hs = [final_v[(x + dx, z + dz)] for dx, dz in corners]
            offsets = [16 * (new_y + 1) - h_c for h_c in hs]
            if not all(0 <= o <= 16 for o in offsets):
                continue
            if new_y == old_y and hs == cells[q]["hs"]:
                continue

            camo = copy.deepcopy(cells[q]["camo"])
            camo_name = get(camo, "Name")
            if camo_name not in SOIL:
                camo = state("grass_block", snowy="false")
            # Cut mound and clear plants above new surface
            for cy in range(new_y + 1, max(old_y, new_y) + 3):
                cur_n = self.name((x, cy, z))
                if cur_n != "minecraft:air" and (
                    cur_n in PLANTS | SOIL | SUBSOIL | {"minecraft:water"} or self.natural_frame((x, cy, z))
                ):
                    self.put((x, cy, z), state("air"))
            # Fill dip below new surface
            for fy in range(min(old_y, new_y), new_y):
                if fy == old_y and cells[q]["orig_name"] != FRAME and get(self.view.block((x, fy, z)), "Name") in SOIL | SUBSOIL:
                    continue
                self.put((x, fy, z), state("dirt"))
            # Place top smoothed block (full cube if flush top offsets==0, else framed_collapsible_block)
            if all(o == 0 for o in offsets):
                self.put((x, new_y, z), camo)
                self.surface_cache[(x, z)] = (new_y, get(camo, "Name"))
            else:
                f_state = {
                    "Name": (8, FRAME),
                    "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
                }
                be = copy.deepcopy(be_template)
                be["id"] = (8, FRAME)
                be["x"] = (3, x)
                be["y"] = (3, new_y)
                be["z"] = (3, z)
                be["face"] = (3, 1)
                be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
                be["camo"][1]["state"] = (10, camo)
                self.put((x, new_y, z), f_state, be)
                self.surface_cache[(x, z)] = (new_y, FRAME)
            # If an existing forest trunk sits on this column and terrain lowered slightly, extend trunk downward
            if (x, z) in self.wood_cols and new_y < old_y:
                for wy in range(new_y + 1, old_y + 2):
                    if get(self.view.block((x, wy, z)), "Name") in AIR | PLANTS | SOIL | SUBSOIL or self.natural_frame((x, wy, z)):
                        self.put((x, wy, z), state("spruce_wood"))
            written += 1

        # Verify edge continuity along the entire road + verges (ds <= 6.5)
        road_seam_max = 0
        for q in editable_cells:
            ds, _ = polyline_dist(q[0] + 0.5, q[1] + 0.5, stone_road_pts)
            if ds > 6.5:
                continue
            qh = [final_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners]
            for dx, dz, e1, e2 in ((1, 0, (3, 2), (0, 1)), (0, 1, (1, 2), (0, 3))):
                nb = (q[0] + dx, q[1] + dz)
                if nb not in cells:
                    continue
                if nb in editable_cells:
                    nh = [final_v[(nb[0] + cdx, nb[1] + cdz)] for cdx, cdz in corners]
                else:
                    nh = cells[nb]["hs"]
                for i1, i2 in zip(e1, e2):
                    road_seam_max = max(road_seam_max, abs(qh[i1] - nh[i2]))

        return {"editable": len(editable_cells), "smoothed_cols": written, "max_road_seam_sixteenths": road_seam_max}

    def build(self):
        rng = random.Random(20261203)

        # 1. Main Military Crushed-Stone Supply Road: Granit (-5474, 2208) -> Highway (-5397, 2458)
        stone_road_pts = [
            (-5474.0, 2208.0),
            (-5473.0, 2232.0),
            (-5470.0, 2260.0),
            (-5462.0, 2288.0),
            (-5454.0, 2316.0),
            (-5446.0, 2344.0),
            (-5437.0, 2374.0),
            (-5426.0, 2402.0),
            (-5416.0, 2432.0),
            (-5407.0, 2448.0),
            (-5397.0, 2458.0),
        ]
        self.smooth_summary = self.smooth_corridor_terrain(stone_road_pts)

        # 2. Secondary unpaved patrol/stalker trails (separate from truck & stone road)
        ridge_trail_pts = [
            (-5473.0, 2242.0),
            (-5486.0, 2254.0),
            (-5501.0, 2278.0),
            (-5518.0, 2297.0),
        ]
        marsh_trail_pts = [
            (-5501.0, 2278.0),
            (-5508.0, 2314.0),
            (-5512.0, 2343.0),
        ]

        def clear_of_roads(x: float, z: float, stone_min: float, trail_min: float) -> bool:
            ds, _ = polyline_dist(x, z, stone_road_pts)
            dr, _ = polyline_dist(x, z, ridge_trail_pts)
            dm, _ = polyline_dist(x, z, marsh_trail_pts)
            return ds >= stone_min and dr >= trail_min and dm >= trail_min

        existing_stone = {"minecraft:stone", "minecraft:cobblestone", "minecraft:mossy_cobblestone"}

        for x in range(BOUNDS[0], BOUNDS[1] + 1):
            for z in range(BOUNDS[2], BOUNDS[3] + 1):
                if not self.allowed(x, z):
                    continue
                surf = self.ground_surface(x, z)
                if not surf:
                    continue
                y, orig = surf
                if orig in existing_stone and z >= 2450:
                    continue
                if orig not in SOIL and orig != FRAME:
                    continue

                n_low = math.sin(x * 0.11 + math.cos(z * 0.09) * 1.4) + 0.55 * math.cos(z * 0.12 - x * 0.07)
                h_mix = (math.sin(x * 1.7 + z * 2.3) + math.cos(x * 0.9 - z * 1.9)) * 0.5
                ds, _ = polyline_dist(x + 0.5, z + 0.5, stone_road_pts)
                dr, _ = polyline_dist(x + 0.5, z + 0.5, ridge_trail_pts)
                dm, _ = polyline_dist(x + 0.5, z + 0.5, marsh_trail_pts)

                if ds < 2.65:
                    self.clear_plants(x, z, y)
                    if ds < 1.90:
                        if 0.65 <= ds <= 1.35 and h_mix > 0.10:
                            mat = "andesite" if h_mix > 0.45 else "cobblestone"
                        elif h_mix > 0.42:
                            mat = "stone"
                        elif h_mix > -0.15:
                            mat = "cobblestone"
                        elif h_mix > -0.58:
                            mat = "mossy_cobblestone"
                        else:
                            mat = "gravel" if n_low > 0.1 else "andesite"
                        self.set_ground_material(x, z, mat)
                    else:
                        self.set_ground_material(x, z, "gravel" if n_low > -0.2 else "coarse_dirt")
                elif dr < 1.05 and not self.near_spawn(x + 0.5, z + 0.5, 4.2):
                    self.clear_plants(x, z, y)
                    self.set_ground_material(x, z, "gravel" if h_mix > 0.48 else "podzol")
                elif dm < 0.95:
                    self.clear_plants(x, z, y)
                    self.set_ground_material(x, z, "mud" if h_mix < -0.35 else "podzol")
                elif z >= 2348 and x <= -5490:
                    if n_low > 0.30:
                        self.set_ground_material(x, z, "podzol" if n_low > 0.65 else "rooted_dirt")
                elif z <= 2214 and -5496 <= x <= -5448:
                    if n_low > 0.15:
                        self.set_ground_material(x, z, "coarse_dirt" if n_low < 0.75 else "gravel")
                    elif n_low < -0.35:
                        self.set_ground_material(x, z, "podzol")
                elif n_low > 0.95 and y <= 75:
                    self.set_ground_material(x, z, "podzol")

        # 3. Shallow rainwater puddles along the low western hollow & dirt trail
        puddle_centers = [(-5486, 2236, 2.8), (-5501, 2299, 2.4)]
        for px, pz, pr in puddle_centers:
            center_surf = self.ground_surface(px, pz)
            wy = min(71, center_surf[0]) if center_surf else 71
            for x in range(px - 5, px + 6):
                for z in range(pz - 5, pz + 6):
                    if not self.allowed(x, z):
                        continue
                    ds, _ = polyline_dist(x + 0.5, z + 0.5, stone_road_pts)
                    if ds < 3.0:
                        continue
                    d = math.hypot(x - px, z - pz) + 0.35 * math.sin(x * 0.6 + z * 0.5)
                    surf = self.ground_surface(x, z)
                    if not surf:
                        continue
                    y, orig = surf
                    if d < pr and y <= wy + 1:
                        if y > wy:
                            self.put((x, y, z), state("air"))
                        self.put((x, wy - 1, z), state("mud"))
                        self.put((x, wy, z), state("water", level="0"))
                        self.clear_plants(x, z, wy)
                    elif d < pr + 1.8 and (orig in SOIL or orig == FRAME):
                        self.set_ground_material(x, z, "mud" if orig != FRAME else "coarse_dirt")
                        if orig != FRAME and (x * 13 + z * 7) % 5 == 0 and self.name((x, y + 1, z)) in AIR:
                            self.put((x, y + 1, z), state("sugar_cane", age="0"))
                            if (x + z) % 2 == 0 and self.name((x, y + 2, z)) in AIR:
                                self.put((x, y + 2, z), state("sugar_cane", age="0"))

        # Wooden duckboard plank crossing over the (-5486, 2236) wet hollow
        for z in range(2233, 2240):
            for x in (-5487, -5486):
                surf = self.ground_surface(x, z)
                if not surf:
                    continue
                y = surf[0]
                if self.name((x, y, z)) == "minecraft:water":
                    self.put((x, y, z), state("spruce_slab", type="top", waterlogged="true"))
                elif self.name((x, y - 1, z)) == "minecraft:water":
                    self.put((x, y - 1, z), state("spruce_slab", type="top", waterlogged="true"))
                else:
                    self.put((x, y + 1, z), state("spruce_slab", type="bottom", waterlogged="false"))

        # 4. Utility pole line hugging the east verge (+3.3m) of the STONE road from Granit to Highway
        pole_samples = sample_polyline(stone_road_pts, spacing=19.0, offset_right=3.3)
        pole_tops = []
        for idx, (px, pz, road_yaw) in enumerate(pole_samples):
            best_pole = None
            for dr_shift in (0.0, 0.35, -0.35):
                # Shift perpendicular east (+right) to find flattest shoulder spot
                ry = math.radians(road_yaw)
                ux, uz = math.cos(ry), math.sin(ry)
                cx, cz = px + ux * dr_shift, pz + uz * dr_shift
                if not self.allowed(math.floor(cx), math.floor(cz)) or self.has_tree_nearby(cx, cz, 2.2) or self.is_water_near(cx, cz, 0.6):
                    continue
                hs_pole = self.sample_ring(cx, cz, 0.25)
                if not hs_pole:
                    continue
                for yaw_try in (road_yaw + 180.0, road_yaw):
                    ry2 = math.radians(yaw_try)
                    bx = cx + math.cos(ry2) * 1.15
                    bz = cz + math.sin(ry2) * 1.15
                    hb = self.exact_surface_y(bx, bz)
                    if hb is None:
                        continue
                    y_pole = min(min(hs_pole), hb) - 0.12
                    drop = max(hs_pole + [hb]) - min(hs_pole + [hb])
                    # Prefer orientation where brace hits higher slope (smaller drop and less sunken main pole)
                    score = drop + abs(dr_shift) * 0.4 + (0.0 if hb >= hs_pole[0] - 0.25 else 0.5)
                    if best_pole is None or score < best_pole[0]:
                        best_pole = (score, cx, cz, yaw_try, y_pole)
            if not best_pole:
                continue
            _, px_fit, pz_fit, pyaw_fit, y_pole = best_pole
            ppitch = 0.8 if idx == 2 else (-1.2 if idx == 3 else 0.0)
            proll = 3.5 if idx == 2 else (-6.5 if idx == 3 else (2.0 if idx == 7 else 0.0))
            placed = self.add_landscape_prop(
                "utility_pole", px_fit, pz_fit, yaw=pyaw_fit, pitch=ppitch, roll=proll, y_override=y_pole, solid_radius=0.55
            )
            if placed:
                pole_tops.append(placed)
        for i in range(len(pole_tops) - 1):
            if i == 3:
                continue  # broken wire span past the tilted pole near the truck ambush
            a, b = pole_tops[i], pole_tops[i + 1]
            dx, dz = b["x"] - a["x"], b["z"] - a["z"]
            dy = b["y"] - a["y"]
            dist = math.hypot(dx, dz)
            if dist > 26.0:
                continue
            mid_x, mid_z = (a["x"] + b["x"]) * 0.5, (a["z"] + b["z"]) * 0.5
            mid_y = (a["y"] + b["y"]) * 0.5 + 6.72
            yaw = math.degrees(math.atan2(-dx, dz))
            pitch = -math.degrees(math.atan2(dy, dist))
            self.add_landscape_prop(
                "wire_span", mid_x, mid_z, yaw=yaw, pitch=pitch,
                scale=dist / 12.0, y_override=mid_y, solid_radius=0.0,
            )

        # 5. Wrecked Soviet supply truck on the west shoulder, fitted cleanly across all 4 wheels
        best_truck = None
        wheel_locals = [(-0.96, -1.85), (0.96, -1.85), (-0.96, 1.55), (0.96, 1.55)]
        for z_try in range(2252, 2274):
            for x_off in (-3.6, -4.1, -4.6, -5.1):
                tx_try = -5470.5 + (z_try - 2260.0) * (-0.15) + x_off
                tz_try = float(z_try)
                if not clear_of_roads(tx_try, tz_try, 2.2, 1.8) or self.is_water_near(tx_try, tz_try, 2.2):
                    continue
                for yaw_try in (188.0, 178.0, 198.0):
                    rad = math.radians(yaw_try)
                    whs = []
                    ok = True
                    for lx, lz in wheel_locals:
                        wx = tx_try + lx * math.cos(rad) - lz * math.sin(rad)
                        wz = tz_try + lx * math.sin(rad) + lz * math.cos(rad)
                        h = self.exact_surface_y(wx, wz)
                        if h is None:
                            ok = False
                            break
                        whs.append(h)
                    if not ok:
                        continue
                    # Fit plane y = y0 + roll_s * lx - pitch_s * lz across 4 wheels
                    hf_front = (whs[0] + whs[1]) * 0.5
                    hf_rear = (whs[2] + whs[3]) * 0.5
                    hl_side = (whs[0] + whs[2]) * 0.5
                    hr_side = (whs[1] + whs[3]) * 0.5
                    tpitch = -math.degrees(math.atan2(hf_rear - hf_front, 3.40))
                    troll = math.degrees(math.atan2(hr_side - hl_side, 1.92))
                    if abs(tpitch) > 18.0 or abs(troll) > 16.0:
                        continue
                    y_plane = sum(whs) * 0.25
                    sr = math.sin(math.radians(troll))
                    sp = math.sin(math.radians(tpitch))
                    gaps = [y_plane + lx * sr - lz * sp - whs[i] for i, (lx, lz) in enumerate(wheel_locals)]
                    y_truck = y_plane - max(gaps) - 0.08
                    sink_max = max(whs[i] - (y_truck + lx * sr - lz * sp) for i, (lx, lz) in enumerate(wheel_locals))
                    score = (max(gaps) - min(gaps)) * 4.0 + sink_max + abs(tpitch) * 0.03 + abs(tz_try - 2262.0) * 0.05
                    if best_truck is None or score < best_truck[0]:
                        best_truck = (score, tx_try, tz_try, yaw_try, tpitch, troll, y_truck)
        tx, tz, tyaw, tpitch, troll, ty_f = best_truck[1:]
        truck = self.add_landscape_prop(
            "truck_wreck_flatbed", tx, tz, yaw=tyaw, pitch=tpitch, roll=troll, y_override=ty_f, solid_radius=1.8,
        )
        if truck:
            tcx, tcz = int(round(tx)), int(round(tz))
            for gx in range(tcx - 3, tcx + 4):
                for gz in range(tcz - 4, tcz + 5):
                    ds, _ = polyline_dist(gx + 0.5, gz + 0.5, stone_road_pts)
                    if ds >= 2.1:
                        self.set_ground_material(gx, gz, "coarse_dirt" if (gx + gz) % 3 else "podzol")
            rad_t = math.radians(tyaw)
            sr_t = math.sin(math.radians(troll))
            sp_t = math.sin(math.radians(tpitch))
            for lx_c in (-0.5, 0.5):
                for lz_c, kind in [(-2.0, "half"), (-1.0, "half"), (0.0, "full"), (1.0, "full"), (2.0, "waist")]:
                    wx = tx + lx_c * math.cos(rad_t) - lz_c * math.sin(rad_t)
                    wz = tz + lx_c * math.sin(rad_t) + lz_c * math.cos(rad_t)
                    bx, bz = math.floor(wx), math.floor(wz)
                    by = int(round(ty_f + lx_c * sr_t - lz_c * sp_t))
                    self.place_collider(bx, by, bz, kind)
                    if kind == "full":
                        self.place_collider(bx, by + 1, bz, "half")
            self.place_zcraft("sfz_gongjuxiang", tcx + 1, tcz - 3, "south")
            self.place_zcraft("sfz_dishangdeqiyoutong", tcx - 2, tcz + 3, "north")
            for dx_b, dz_b in ((0, 0), (-1, 0), (0, 1), (0, -1), (1, 1)):
                if self.place_zcraft("sfz_dishangsanluodemuban", tcx - 2 + dx_b, tcz + dz_b, "east"):
                    break
            self.place_zcraft("sfz_xiao_sha_qiang", tcx - 3, tcz - 1, "west")
            self.place_zcraft("sfz_xiao_sha_qiang", tcx - 3, tcz + 1, "west")

        # 6. Granit perimeter seam & highway junction signage
        self.place_zcraft("sfz_tiesiwang", -5487, 2209, "south")
        self.place_zcraft("sfz_tiesiwang", -5461, 2209, "south")
        for sx, sz in ((-5406, 2448), (-5407, 2447), (-5405, 2449), (-5406, 2450), (-5404, 2450)):
            if self.place_zcraft("sfz_cslupai", sx, sz, "south"):
                break

        # 7. Stalker camp remnant overlooking the western trail fork (clear of both trails)
        self.place_fallen_log(-5506.0, 2285.5, 72.0, solid_radius=0.8)
        self.place_zcraft("sfz_gouhuo", -5506, 2288, "south")
        self.place_zcraft("sfz_lvsebeibao", -5508, 2288, "east")
        self.place_zcraft("sfz_dishangguantou_1", -5505, 2289, "west")
        self.place_zcraft("sfz_shuipinglaji", -5505, 2287, "north")

        # 8. Fallen logs as natural cover (slope-fitted, strictly clear of roads, trails & trees)
        for fx, fz, fyaw in [
            (-5496.0, 2242.0, 128.0),
            (-5451.0, 2280.0, 42.0),
            (-5433.0, 2348.0, 118.0),
            (-5515.0, 2342.0, 102.0),
        ]:
            self.place_fallen_log(
                fx, fz, fyaw, solid_radius=1.0,
                clear_fn=lambda x, z: clear_of_roads(x, z, 5.2, 3.2),
            )

        # 9. Leafless cubic dead trees & snags out of spruce_wood (same cubic style as map trees)
        for idx, (tx_i, tz_i, h) in enumerate([
            (-5509, 2244, 8),
            (-5456, 2254, 7),
            (-5482, 2304, 8),
            (-5520, 2334, 9),
            (-5436, 2322, 7),
            (-5430, 2420, 8),
        ]):
            if clear_of_roads(tx_i + 0.5, tz_i + 0.5, 5.5, 3.5):
                self.place_cubic_dead_tree(tx_i, tz_i, height=h, seed=3100 + idx)

        for idx, (tx_i, tz_i, h) in enumerate([
            (-5495, 2229, 3),
            (-5490, 2244, 3),
            (-5514, 2266, 4),
            (-5493, 2324, 3),
            (-5428, 2390, 3),
            (-5526, 2354, 4),
        ]):
            if clear_of_roads(tx_i + 0.5, tz_i + 0.5, 5.5, 3.5):
                self.place_cubic_snag(tx_i, tz_i, height=h, seed=3200 + idx)

        # 10. Living cubic spruce trees matching existing forest style (no custom 3D TreeProps)
        for idx, (tx_i, tz_i, h) in enumerate([
            (-5506, 2226, 12),
            (-5457, 2236, 11),
            (-5514, 2314, 14),
            (-5482, 2292, 12),
            (-5429, 2362, 13),
            (-5410, 2418, 12),
            (-5449, 2272, 14),
            (-5520, 2252, 13),
        ]):
            if clear_of_roads(tx_i + 0.5, tz_i + 0.5, 5.5, 3.5):
                self.place_cubic_spruce(tx_i, tz_i, height=h, seed=3300 + idx)

        # 11. Mossy boulders & clusters (slope-tilted & deeply grounded)
        boulders = [
            ("boulder_cluster", -5494.5, 2212.5, 18.0, 1.0),
            ("boulder_cluster", -5455.5, 2213.5, 112.0, 0.95),
            ("boulder_mossy", -5504.5, 2254.5, 45.0, 1.05),
            ("boulder_cluster", -5462.5, 2250.5, 210.0, 1.0),
            ("boulder_mossy", -5513.5, 2277.5, 88.0, 1.1),
            ("boulder_mossy", -5502.0, 2284.5, 155.0, 0.95),
            ("boulder_cluster", -5481.5, 2274.5, 305.0, 1.0),
            ("boulder_mossy", -5492.5, 2306.5, 65.0, 1.05),
            ("boulder_cluster", -5463.5, 2302.5, 140.0, 0.95),
            ("boulder_mossy", -5448.5, 2362.5, 250.0, 1.0),
            ("boulder_cluster", -5424.5, 2408.5, 195.0, 1.0),
            ("boulder_cluster", -5401.5, 2448.5, 72.0, 0.95),
            ("boulder_cluster", -5510.5, 2348.5, 195.0, 1.0),
        ]
        for form, bx, bz, yaw, sc in boulders:
            if clear_of_roads(bx, bz, 3.6, 2.4) and not self.near_spawn(bx, bz, 6.0) and not self.has_tree_nearby(bx, bz, 2.5):
                b = self.add_grounded_prop(
                    form, bx, bz, yaw=yaw, footprint_radius=0.95, scale=sc, solid_radius=1.2,
                    sink=0.05, align_slope=True, max_slope=0.90,
                )
                if b:
                    self.set_ground_material(math.floor(b["x"]), math.floor(b["z"]), "podzol")

        # 12. Bushes along roadsides, slopes, boulders, and tree edges
        bush_candidates = []
        for x in range(-5532, -5396, 9):
            for z in range(2210, 2456, 9):
                jx = x + rng.uniform(-2.8, 2.8)
                jz = z + rng.uniform(-2.8, 2.8)
                if not self.allowed(math.floor(jx), math.floor(jz)) or self.near_spawn(jx, jz, 5.5):
                    continue
                if not clear_of_roads(jx, jz, 3.3, 1.9):
                    continue
                ds, _ = polyline_dist(jx, jz, stone_road_pts)
                if jx > -5478 and ds > 18.0:
                    continue
                bias = 0.0
                if ds < 6.0:
                    bias += 0.14
                if jz <= 2222:
                    bias += 0.10
                if rng.random() > (0.14 + bias):
                    continue
                form = "bush_dry" if (rng.random() < 0.45 or ds < 6.0) else "bush_wild"
                bush_candidates.append((form, jx, jz, rng.uniform(0, 360), rng.uniform(0.84, 1.18)))

        for sp in list(self.solid_footprints):
            if rng.random() < 0.42:
                ang = rng.uniform(0, 2 * math.pi)
                bx = sp[0] + math.cos(ang) * (sp[2] + 0.90)
                bz = sp[1] + math.sin(ang) * (sp[2] + 0.90)
                if clear_of_roads(bx, bz, 3.2, 1.9) and not self.near_spawn(bx, bz, 5.0):
                    form = "bush_dry" if rng.random() < 0.45 else "bush_wild"
                    bush_candidates.append((form, bx, bz, rng.uniform(0, 360), rng.uniform(0.82, 1.12)))

        for form, bx, bz, yaw, sc in bush_candidates:
            if self.has_tree_nearby(bx, bz, 2.2):
                continue
            b = self.add_grounded_prop(
                form, bx, bz, yaw=yaw, footprint_radius=0.58, scale=sc, solid_radius=0.0,
                sink=0.08, align_slope=True, max_slope=0.68,
            )
            if b:
                fx, fz = math.floor(b["x"]), math.floor(b["z"])
                surf = self.ground_surface(fx, fz)
                if surf and surf[1] != FRAME and rng.random() < 0.40:
                    if self.name((fx, surf[0] + 1, fz)) in AIR:
                        self.put((fx, surf[0] + 1, fz), state("fern"))

        # 13. Ferns along forest edges and wet hollows
        for x in range(-5530, -5400, 4):
            for z in range(2212, 2450, 4):
                if not self.allowed(x, z) or self.near_spawn(x, z, 5.0):
                    continue
                if not clear_of_roads(x + 0.5, z + 0.5, 3.2, 1.8):
                    continue
                ds, _ = polyline_dist(x + 0.5, z + 0.5, stone_road_pts)
                if x > -5478 and ds > 16.0:
                    continue
                surf = self.ground_surface(x, z)
                if not surf or surf[1] in (FRAME, "minecraft:water") or surf[1] not in SOIL:
                    continue
                if self.name((x, surf[0] + 1, z)) not in AIR or self.name((x, surf[0] + 2, z)) not in AIR:
                    continue
                if rng.random() < 0.12:
                    if rng.random() < 0.35:
                        self.put((x, surf[0] + 1, z), state("large_fern", half="lower"))
                        self.put((x, surf[0] + 2, z), state("large_fern", half="upper"))
                    else:
                        self.put((x, surf[0] + 1, z), state("fern"))


def populate_skylight(view: WorldView, directory: Path, paths: set[str], all_chunks: set[tuple[int, int]]):
    """Restore original BlockLight and compute clean per-column SkyLight (15 above ground) so BlueMap renders daylight cleanly."""
    opaque_skip = AIR | PLANTS | {"minecraft:water", "examplemod:prop_collider", "zcraft_decorations:collision_proxy"}
    full_sky = bytes([0xFF] * 2048)

    for source in sorted(paths):
        staged_path = directory / Path(source).name
        blob = bytearray(staged_path.read_bytes())
        rx, rz = map(int, staged_path.name.split(".")[1:3])
        roots = {}
        originals = {}
        for cx, cz in sorted(all_chunks):
            if (cx // 32, cz // 32) != (rx, rz):
                continue
            entry = read_chunk_from_region(blob, cx, cz)
            if not entry:
                continue
            root = read_nbt(entry[0])[1]
            orig_root = view.root(cx * 16, cz * 16)
            orig_secs = {(get(s, "Y") + 128) % 256 - 128: s for s in get_list(orig_root, "sections")}

            # Compute top solid ground/trunk y and highest canopy leaf y per column
            secs = {(get(s, "Y") + 128) % 256 - 128: s for s in get_list(root, "sections")}
            col_top = [60] * 256
            leaf_top = [60] * 256
            for sy in sorted(secs.keys(), reverse=True):
                sec = secs[sy]
                bs = get(sec, "block_states")
                if not bs:
                    continue
                pal = get_list(bs, "palette")
                if len(pal) == 1 and get(pal[0], "Name") in opaque_skip:
                    continue
                ids = terrain.unpack(get(bs, "data"), terrain.bits_for(len(pal))) if get(bs, "data") else [0] * 4096
                names = [get(p, "Name") for p in pal]
                for idx_xz in range(256):
                    if col_top[idx_xz] > 60:
                        continue
                    for ly in range(15, -1, -1):
                        nm = names[ids[(ly << 8) + idx_xz]]
                        wy = sy * 16 + ly
                        if nm.endswith("_leaves") or nm.endswith("_wall"):
                            if leaf_top[idx_xz] <= 60:
                                leaf_top[idx_xz] = wy
                            continue
                        if nm not in opaque_skip:
                            col_top[idx_xz] = wy
                            break

            for sy, sec in secs.items():
                orig_sec = orig_secs.get(sy)
                if orig_sec and "BlockLight" in orig_sec:
                    sec["BlockLight"] = copy.deepcopy(orig_sec["BlockLight"])
                if sy >= 6:  # y >= 96: all sky
                    sec["SkyLight"] = (7, full_sky)
                elif sy >= 3:  # y in 48..95
                    arr = bytearray(2048)
                    base_y = sy * 16
                    for ly in range(16):
                        wy = base_y + ly
                        row_off = ly << 8
                        for z_off in range(0, 256, 16):
                            for lx in range(0, 16, 2):
                                idx0 = z_off + lx
                                idx1 = idx0 + 1
                                s0 = 0 if wy <= col_top[idx0] else (11 if wy <= leaf_top[idx0] else 15)
                                s1 = 0 if wy <= col_top[idx1] else (11 if wy <= leaf_top[idx1] else 15)
                                arr[(row_off + idx0) >> 1] = s0 | (s1 << 4)
                    sec["SkyLight"] = (7, bytes(arr))

            set_value(root, "isLightOn", 1, 1)
            roots[(cx, cz)] = root
            originals[(cx, cz)] = (str(staged_path), entry[1])

        if roots:
            rewrite_regions(str(directory), roots, originals, {str(staged_path): bytes(blob)}, {k: set() for k in roots})


def entity_nbt(placement: dict, is_tree: bool = False) -> dict:
    tag = {
        "id": (8, "examplemod:tree_prop" if is_tree else "examplemod:landscape_prop"),
        "Form": (8, placement["form"]),
        "UUID": (11, list(struct.unpack(">iiii", uuid.UUID(placement["id"]).bytes))),
        "Pos": (9, (6, [placement["x"], placement["y"], placement["z"]])),
        "Rotation": (9, (5, [placement["yaw"], 0.0])),
        "NoGravity": (1, 1),
    }
    if not is_tree:
        tag["PropPitch"] = (5, float(placement.get("pitch", 0.0)))
        tag["PropRoll"] = (5, float(placement.get("roll", 0.0)))
        tag["PropScale"] = (5, float(placement.get("scale", 1.0)))
    return tag


def stage_entities(world: Path, stage: Path, landscape_list: list[dict], tree_list: list[dict]):
    chunks = defaultdict(list)
    for p in landscape_list:
        chunks[math.floor(p["x"]) // 16, math.floor(p["z"]) // 16].append(entity_nbt(p, is_tree=False))
    for p in tree_list:
        chunks[math.floor(p["x"]) // 16, math.floor(p["z"]) // 16].append(entity_nbt(p, is_tree=True))

    regions = {}
    for (cx, cz), new_entities in chunks.items():
        relative = Path("entities") / f"r.{cx // 32}.{cz // 32}.mca"
        old, staged = regions.setdefault(relative, (None, None))
        if old is None:
            original = world / relative
            old = original.read_bytes() if original.is_file() else bytes(8192)
            staged = bytearray(old)
            if len(old) < 8192 or len(old) % 4096:
                raise ValueError(f"Malformed entity region: {relative}")
            regions[relative] = old, staged
        entry = read_chunk_from_region(old, cx, cz)
        if entry:
            name, data = read_nbt(entry[0])
            if write_nbt(name, data) != entry[0] or get(data, "Position") != [cx, cz]:
                raise ValueError(f"Entity chunk round-trip failed at {(cx, cz)}")
        else:
            name, data = "", {"DataVersion": (3, 3465), "Position": (11, [cx, cz])}
        previous = get_list(data, "Entities")
        new_uuids = {tuple(get(e, "UUID")) for e in new_entities}
        kept = [e for e in previous if tuple(get(e, "UUID", [])) not in new_uuids]
        data["Entities"] = (9, (10, kept + new_entities))
        raw_nbt = write_nbt(name, data)
        payload = zlib.compress(raw_nbt)
        encoded = struct.pack(">IB", len(payload) + 1, 2) + payload
        sector, count = len(staged) // 4096, math.ceil(len(encoded) / 4096)
        if sector >= 2**24 or count > 255:
            raise ValueError("Entity chunk exceeds Anvil limit")
        offset = chunk_index(cx, cz) * 4
        staged[offset:offset + 4] = struct.pack(">I", sector << 8 | count)
        struct.pack_into(">I", staged, offset + 4096, int(__import__("time").time()))
        staged.extend(encoded.ljust(count * 4096, b"\0"))
        rt_bytes = read_chunk_from_region(staged, cx, cz)[0]
        if rt_bytes != raw_nbt and write_nbt(*read_nbt(rt_bytes)) != raw_nbt:
            raise ValueError(f"Staged entities failed verification at {(cx, cz)}")

    for relative, (old, staged) in regions.items():
        rx, rz = map(int, relative.name.split(".")[1:3])
        for i in range(1024):
            key = rx * 32 + (i & 31), rz * 32 + (i >> 5)
            if key not in chunks and read_chunk_from_region(old, *key) != read_chunk_from_region(staged, *key):
                raise ValueError(f"Unplanned entity chunk changed: {key}")
        target = stage / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(staged)
    return list(regions)


def merge_index_json(world: Path, stage: Path, rel: Path, new_entries: list[dict]):
    src = world / rel
    existing = []
    if src.is_file():
        doc = json.loads(src.read_text(encoding="utf-8"))
        if doc.get("version") != 1:
            raise ValueError(f"Unsupported index version in {rel}")
        existing = doc.get("placements", [])
    new_ids = {p["id"] for p in new_entries}
    merged = [p for p in existing if p["id"] not in new_ids] + new_entries
    dst = stage / rel
    dst.parent.mkdir(parents=True, exist_ok=True)
    dst.write_text(json.dumps({"version": 1, "placements": merged}, indent=2) + "\n", encoding="utf-8")


def audit_grounding(plan: CorridorPlan) -> dict:
    """Verify every placed LandscapeProp and TreeProp touches or anchors into exact 3D ground with zero air gaps."""
    worst_gap = -999.0
    worst_item = None
    failures = []

    def check_gap(label: str, gap: float, tol: float = 0.01):
        nonlocal worst_gap, worst_item
        if gap > worst_gap:
            worst_gap = gap
            worst_item = label
        if gap > tol:
            failures.append(f"{label}: air_gap={gap:.3f}m")

    for e in plan.landscape_props:
        form = e["form"]
        if form == "wire_span":
            continue
        x, y, z = e["x"], e["y"], e["z"]
        yaw, pitch, roll, sc = e["yaw"], e["pitch"], e["roll"], e["scale"]
        rad = math.radians(yaw)
        sr, sp = math.sin(math.radians(roll)), math.sin(math.radians(pitch))
        if form == "utility_pole":
            pts = [(0.0, 0.0), (1.15, 0.0)] + [(math.cos(a) * 0.25, math.sin(a) * 0.25) for a in (0, 1.57, 3.14, 4.71)]
            for lx, lz in pts:
                wx = x + lx * math.cos(rad) - lz * math.sin(rad)
                wz = z + lx * math.sin(rad) + lz * math.cos(rad)
                gh = plan.exact_surface_y(wx, wz)
                # Bottom of buried pole (-1.20) & brace (-1.10); also check collar <= gh + 0.05
                py = y + (lx * sr - lz * sp) - 1.05
                if gh is not None:
                    check_gap(f"{form}@({x:.1f},{z:.1f})", py - gh, tol=0.0)
                    check_gap(f"{form}-collar@({x:.1f},{z:.1f})", (y + lx * sr - lz * sp) - gh, tol=0.02)
        elif form == "truck_wreck_flatbed":
            for lx, lz in [(-0.96, -1.85), (0.96, -1.85), (-0.96, 1.55), (0.96, 1.55)]:
                wx = x + lx * math.cos(rad) - lz * math.sin(rad)
                wz = z + lx * math.sin(rad) + lz * math.cos(rad)
                gh = plan.exact_surface_y(wx, wz)
                wy = y + (lx * sr - lz * sp)
                if gh is not None:
                    check_gap(f"truck-wheel@({wx:.1f},{wz:.1f})", wy - gh, tol=0.02)
        elif form == "fallen_log":
            ux, uz = -math.sin(rad), math.cos(rad)
            for k in range(11):
                s = -2.35 + 0.47 * k
                wx, wz = x + ux * s, z + uz * s
                gh = plan.exact_surface_y(wx, wz)
                ly = y - s * sp
                if gh is not None:
                    check_gap(f"log@({x:.1f},{z:.1f},s={s:.1f})", ly - gh, tol=0.02)
        else:
            r_map = {
                "dead_swamp_tree": (0.85, -0.55),
                "swamp_snag": (0.80, -0.55),
                "boulder_mossy": (0.95, -0.35),
                "boulder_cluster": (0.95, -0.25),
                "bush_dry": (0.58, -0.30),
                "bush_wild": (0.58, -0.30),
            }
            r, root_y = r_map[form]
            r *= sc
            for lx, lz in [(0.0, 0.0)] + [(math.cos(i * math.pi / 4) * r, math.sin(i * math.pi / 4) * r) for i in range(8)]:
                wx = x + lx * math.cos(rad) - lz * math.sin(rad)
                wz = z + lx * math.sin(rad) + lz * math.cos(rad)
                gh = plan.exact_surface_y(wx, wz)
                if gh is not None:
                    py = y + (lx * sr - lz * sp) * sc + root_y * sc
                    check_gap(f"{form}@({x:.1f},{z:.1f})", py - gh, tol=0.0)

    for t in plan.tree_props:
        x, y, z = t["x"], t["y"], t["z"]
        for hs in plan.sample_ring(x, z, 0.65):
            # TreeProp min_y ~ -0.035
            check_gap(f"{t['form']}@({x:.1f},{z:.1f})", (y - 0.035) - hs, tol=0.0)

    if failures:
        raise ValueError("Grounding audit failed:\n  " + "\n  ".join(failures[:20]))
    return {"max_base_gap_m": round(worst_gap, 3), "worst_item": worst_item, "checked": len(plan.landscape_props) + len(plan.tree_props)}


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = CorridorPlan(view)
    plan.build()
    grounding = audit_grounding(plan)

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "landscape_props": dict(Counter(p["form"] for p in plan.landscape_props)),
        "tree_props": dict(Counter(p["form"] for p in plan.tree_props)),
        "cubic_trees": dict(plan.cubic_trees),
        "zcraft_anchors": dict(Counter(a["id"] for a in plan.zcraft_anchors)),
        "terrain_smoothing": getattr(plan, "smooth_summary", None),
        "grounding_audit": grounding,
        "applied": False,
    }
    print("CORRIDOR_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".corridor-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight(view, region, paths, set(chunks) | set(halo))
            terrain_rels = [Path(p).relative_to(world) for p in sorted(paths)]
            entity_rels = stage_entities(world, stage, plan.landscape_props, plan.tree_props)
            merge_index_json(world, stage, LANDSCAPE_INDEX, plan.landscape_props)
            merge_index_json(world, stage, TREE_INDEX, plan.tree_props)
            changed = [*terrain_rels, *entity_rels, LANDSCAPE_INDEX, TREE_INDEX]

            original = manifest(world)
            backup = BACKUPS / ("granit-marsh-corridor-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
            backup.mkdir(parents=True)
            for rel in changed:
                if rel.as_posix() in original:
                    saved = backup / rel
                    saved.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(world / rel, saved)
                    if digest(saved) != original[rel.as_posix()]:
                        raise ValueError(f"Backup verification failed: {rel}")

            journal = [
                {"pos": p, "before": view.block(p), "after": b}
                for p, b in sorted(plan.edits.items())
            ]
            (backup / "block-journal.json.gz").write_bytes(gzip.compress(json.dumps(journal).encode("utf-8")))
            (backup / "before-sha256.json").write_text(json.dumps(original, indent=2), encoding="utf-8")

            expected = dict(original)
            expected.update({rel.as_posix(): digest(stage / rel) for rel in changed})

            for rel in changed:
                atomic_copy(stage / rel, world / rel)

            actual = manifest(world)
            if actual != expected:
                raise ValueError("Post-write world SHA-256 verification mismatch")
            recheck = WorldView(world)
            for pos, block in plan.edits.items():
                if recheck.block(pos) != block:
                    raise ValueError(f"Block verification mismatch at {pos}")
            print(f"Applied corridor overhaul! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
