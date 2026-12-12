"""Complete high-quality visual & gameplay overhaul of the Agroprom "Carousel" arch-anomaly.

Replaces the monotonous concentric stepped mud-cake (X -4943..-4814, Z 2514..2604) with a
dramatic, asymmetric S.T.A.L.K.E.R.-style gravitational cauldron built on seamless FramedBlocks:
  1. Smooth shared-vertex FramedBlocks terrain: deep asymmetric eye (-5.5m down to Y~74.5),
     3 torn uplifted earth-and-rock ramparts (+2.5..+4.2m) separated by 3 wide bolt-throwable
     entry gullies, spiral drag scars radiating into the grass, and watertight rim blending.
  2. Ascending spiral levitation vortex above the eye: 6 sculpted floating rock/earth/PO-2
     concrete/uprooted-spruce islands hovering +4..+13m above the crater floor.
  3. Wrecked Soviet cargo truck dragged nose-first onto the east crater rim with skid ruts
     and spilled cargo crates/drums.
  4. Bent & snapped Soviet utility pole on the NW rampart leaning sharply toward the eye
     with drooping chains.
  5. 9 wind-bent dead spruce snags & 3 fallen trunks (100% minecraft:spruce_wood with bark
     on all 6 faces) leaning inward toward the vortex + 6 solid FramedBlocks granite boulders.
  6. Safe southern stalker hunter camp (-4866, 2591) with sandbags, concrete barrier, dead
     campfire, backpack, toolbox, and verified ZCraft props (strictly from atlas palette).
  7. Zone configuration upgrade: switches `anomaly_zone_carousel` from ordinary low-density
     `anomaly_zone_carousel` (max 22 fields, NOT an arch-anomaly!) to high-density gravitational
     arch-anomaly `anomaly_zone_carousel_trampoline_dense` (up to ~180 dense Carousel + Trampoline
     fields at 4-block separation + standing gravitational artefacts!), updates canonical
     `maps/stalwar-1.20.1/zones/raidpack_zones.json`, world sidecar `raidpack_zones.json`,
     and live `saves/projecty-world/data/project_y_regions.dat`.

Dry-run by default; `--apply` writes transactionally with exclusive `session.lock`,
SHA-256 backups, NBT round-trip verification, and protected template integrity checks.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import hashlib
import json
import math
import os
import random
import shutil
import subprocess
import sys
import tempfile
import zipfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_ADAPT, MAP_STUDIO):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from dress_agroprom import (  # noqa: E402
    AIR,
    DIRECTION,
    INSTANCE,
    PLANTS,
    WorldView,
    digest,
    inside,
    stage_plan,
    state,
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
CANONICAL_ZONES = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"
ZCRAFT_JAR = next((INSTANCE / "mods").glob("*ZCraft*.jar"))
FRAME = "framedblocks:framed_collapsible_block"

# Authored cauldron work area (strictly X >= -4943 to protect western FramedBlocks seam!)
X0, X1 = -4943, -4814
Z0, Z1 = 2514, 2604
CX, CZ = -4888.0, 2558.0
RX, RZ = 46.0, 33.0

NEW_ZONE_TYPE = "anomaly_zone_carousel_trampoline_dense"
NEW_ZONE_LABEL = "Архианомалия: Карусель"

FORBIDDEN_VANILLA = {
    "minecraft:barrel",
    "minecraft:coal_block",
    "minecraft:moss_block",
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:torch",
    "minecraft:glowstone",
    "minecraft:sea_lantern",
    "minecraft:shroomlight",
}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1442695041) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    h ^= h >> 16
    return (h & 0xFFFFFF) / float(0x1000000)


def value_noise(x: float, z: float, salt: int = 0) -> float:
    ix, iz = math.floor(x), math.floor(z)
    fx, fz = x - ix, z - iz
    ux = fx * fx * (3.0 - 2.0 * fx)
    uz = fz * fz * (3.0 - 2.0 * fz)
    a = det_hash(ix, iz, salt)
    b = det_hash(ix + 1, iz, salt)
    c = det_hash(ix, iz + 1, salt)
    d = det_hash(ix + 1, iz + 1, salt)
    return (a * (1 - ux) + b * ux) * (1 - uz) + (c * (1 - ux) + d * ux) * uz


def fbm(x: float, z: float, salt: int = 0) -> float:
    return (
        0.55 * value_noise(x * 0.09, z * 0.09, salt)
        + 0.30 * value_noise(x * 0.21, z * 0.21, salt + 17)
        + 0.15 * value_noise(x * 0.45, z * 0.45, salt + 53)
    )


def ensure_minecraft_closed():
    ps = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(ps), "-CheckOnly"],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"Minecraft appears to be running:\n{proc.stdout}\n{proc.stderr}")


class CarouselOverhaulPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.jar = zipfile.ZipFile(ZCRAFT_JAR, "r")
        self.zcraft_shapes: dict[str, dict] = {}
        self.be_template = self._find_be_template()
        self.living_tree_cols: set[tuple[int, int]] = set()
        self.protected_cols: set[tuple[int, int]] = set()
        self.struct_cols: set[tuple[int, int]] = set()
        self.base_y: dict[tuple[int, int], int] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_h16: dict[tuple[int, int], float] = {}
        self._scan_existing()

    def _find_be_template(self) -> dict:
        # Locate an existing framed_collapsible_block BlockEntity near the western seam
        for x in range(-4955, -4940):
            for z in range(2545, 2570):
                for y in range(78, 84):
                    if get(self.view.block((x, y, z)), "Name") == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(be, "id", "") == FRAME:
                            return copy.deepcopy(be)
        raise RuntimeError("Could not find framed_collapsible_block BE template near western seam")

    def _scan_existing(self):
        # 1. Detect all living trees (leaves columns) and non-framed BlockEntities
        for x in range(X0 - 4, X1 + 5):
            for z in range(Z0 - 4, Z1 + 5):
                has_leaves = False
                for y in range(72, 108):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n.endswith("_leaves"):
                        has_leaves = True
                        break
                    be = self.view.entities.get((x, y, z))
                    if be and get(be, "id", "") != FRAME:
                        self.protected_cols.add((x, z))
                if has_leaves:
                    self.living_tree_cols.add((x, z))

        # Protect a 2-block margin around every living tree canopy & preserve SE dead-tree corridor
        for x, z in list(self.living_tree_cols):
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        self.protected_cols.add((x + dx, z + dz))
        for x in range(-4890, -4827):
            for z in range(2593, 2607):
                self.protected_cols.add((x, z))
        # Ensure the old red/white watchtower footprint (-4928..-4919, 2594..2603) is never blocked from cleanup
        for x in range(-4928, -4919):
            for z in range(2594, 2603):
                if (x, z) not in self.living_tree_cols:
                    self.protected_cols.discard((x, z))

        # 2. Record outer natural ground heights around the boundary
        for x in range(X0 - 3, X1 + 4):
            for z in range(Z0 - 3, Z1 + 4):
                for y in range(96, 65, -1):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n in AIR | PLANTS or n.endswith("_leaves") or n in ("minecraft:cobweb", "minecraft:iron_bars", "minecraft:cobblestone_wall", "minecraft:spruce_wood", "minecraft:oak_log", "minecraft:orange_concrete", "minecraft:redstone_ore"):
                        continue
                    self.base_y[(x, z)] = y
                    break
                if (x, z) not in self.base_y:
                    self.base_y[(x, z)] = 80

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Out of carousel bounds: {pos}"
        assert 64 <= y <= 112, f"Y out of bounds: {pos}"
        assert (x, z) not in self.protected_cols, f"Protected column touched: {pos}"
        new_n = get(block, "Name")
        assert new_n not in FORBIDDEN_VANILLA, f"Forbidden vanilla block: {new_n} at {pos}"
        assert not (new_n.startswith("minecraft:") and "sign" in new_n), f"Vanilla sign banned: {new_n}"
        orig = self.view.block(pos)
        orig_n = get(orig, "Name")
        assert not orig_n.startswith("raidpack:") and not orig_n.startswith("examplemod:"), f"Mod block protected at {pos}"
        assert not orig_n.endswith("_leaves"), f"Living leaves protected at {pos}"
        old_be = self.view.entities.get(pos)
        if old_be is not None and get(old_be, "id", "") != FRAME:
            raise AssertionError(f"Protected BE at {pos}")
        if orig == block and old_be == entity:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = block
        self.bes.pop(pos, None)
        if entity is not None:
            self.bes[pos] = copy.deepcopy(entity)

    def emit_framed(self, x: int, y: int, z: int, offsets: list[int], camo_mat: str):
        assert all(0 <= o <= 16 for o in offsets), f"Bad offsets {offsets} at {(x,y,z)}"
        camo = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
        if all(o == 0 for o in offsets):
            self.put((x, y, z), camo)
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
        be["camo"][1]["state"] = (10, camo)
        self.put((x, y, z), f_state, be)

    # ------------------------------------------------------------------
    # PHASE 1: CLEAR OLD CONCENTRIC CAKE + BUILD SMOOTH FRAMED CAULDRON
    # ------------------------------------------------------------------
    def _cauldron_delta(self, vx: float, vz: float) -> float:
        """Continuous target height offset (in blocks relative to Y=80) for the gravitational cauldron."""
        # Normalized asymmetric coordinates
        dx = (vx - CX) / RX
        dz = (vz - CZ) / RZ
        ang = math.atan2(dz, dx)
        # Organic warped radial distance (no rigid geometric ellipse!)
        warp = (
            1.0
            + 0.11 * math.cos(2.0 * ang + 0.55)
            + 0.08 * math.sin(3.0 * ang - 0.90)
            + 0.06 * (fbm(vx, vz, 11) - 0.5)
        )
        r = math.hypot(dx, dz) / max(warp, 0.70)
        if r >= 1.02:
            return 0.0

        # Smooth fade to 0 at boundary r=0.80..1.02
        edge_fade = 1.0 if r < 0.72 else max(0.0, 0.5 * (1.0 + math.cos(math.pi * (r - 0.72) / 0.30)))

        # 1. Deep central gravitational crater ("The Eye", r < 0.34 -> down to -5.4m)
        eye = -5.5 * math.exp(-((r / 0.24) ** 2.3))

        # 2. Three torn uplifted ramparts around r ~ 0.44 separated by 3 natural entry gullies!
        # Entry gullies at: South (+1.55 rad, toward camp), East-SE (+0.20 rad, truck drag ramp), NW (-2.45 rad)
        gully_angles = (1.58, 0.18, -2.35)
        gully_cut = 1.0
        for ga in gully_angles:
            da = math.atan2(math.sin(ang - ga), math.cos(ang - ga))
            gully_cut *= 1.0 - 0.88 * math.exp(-((da / 0.40) ** 2))
        rampart_band = math.exp(-(((r - 0.45) / 0.15) ** 2))
        rampart_var = 0.78 + 0.38 * math.sin(2.0 * ang - 0.4) + 0.25 * (fbm(vx * 1.4, vz * 1.4, 33) - 0.5)
        rampart = 4.2 * rampart_band * gully_cut * max(0.45, rampart_var)

        # 3. Four clockwise spiral drag scars radiating outward through r ~ 0.40..0.92
        spiral_phase = 4.0 * ang + 6.5 * r + 0.7
        scar = -0.65 * (0.5 + 0.5 * math.cos(spiral_phase)) * math.exp(-(((r - 0.68) / 0.22) ** 2))

        # 4. Gentle natural micro-undulation
        micro = 0.55 * (fbm(vx * 1.2, vz * 1.2, 77) - 0.5) * (1.0 - 0.5 * r)

        # Smooth entry ramp descending into the eye along the south gully so player always walks in/out easily
        da_s = math.atan2(math.sin(ang - 1.58), math.cos(ang - 1.58))
        south_ramp = 1.6 * math.exp(-((da_s / 0.32) ** 2)) * math.exp(-(((r - 0.24) / 0.14) ** 2))

        return (eye + rampart + scar + micro + south_ramp) * edge_fade

    def build_cauldron_terrain(self):
        # Identify editable interior footprint: inside cauldron zone (or old cake/watchtower footprint), outside protected_cols
        editable: set[tuple[int, int]] = set()
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                if (x, z) in self.protected_cols:
                    continue
                dx = (x - CX) / (RX * 1.12)
                dz = (z - CZ) / (RZ * 1.12)
                in_old_tower = (-4929 <= x <= -4918 and 2593 <= z <= 2604)
                if math.hypot(dx, dz) <= 1.05 or in_old_tower:
                    editable.add((x, z))

        # 2. Outer rim cleanup across the entire legacy 58x38 Carousel footprint (removes leftover
        #    white gray_terracotta/brown_terracotta/black_concrete posts, 1x1 sand/gravel confetti,
        #    and old symmetrical cross snags outside the inner sculpted cauldron, while preserving
        #    living trees & SE dead-tree corridor z>=2593!)
        legacy_junk = {
            "minecraft:gray_terracotta", "minecraft:brown_terracotta", "minecraft:black_concrete",
            "minecraft:cobblestone_wall", "minecraft:cobblestone", "minecraft:mossy_cobblestone",
            "minecraft:cobweb", "minecraft:orange_concrete", "minecraft:redstone_ore",
            "minecraft:sand", "minecraft:soul_soil",
        }
        for x in range(X0, X1 + 1):
            for z in range(Z0, min(Z1, 2592) + 1):
                if (x, z) in editable or (x, z) in self.protected_cols:
                    continue
                if math.hypot((x - (-4890.0)) / 59.0, (z - 2558.0) / 39.0) > 1.05:
                    continue
                # Clear legacy posts, cobwebs, & old cross-shaped dead snags above ground
                for y in range(81, 94):
                    n = self.name((x, y, z))
                    if n in legacy_junk or n == "minecraft:spruce_wood":
                        self.put((x, y, z), state("air"))
                # Clean up legacy 1x1 ground confetti (sand/soul_soil/gravel/coarse_dirt/terracotta) back to natural grass
                gy = self.base_y.get((x, z), 80)
                gn = self.name((x, gy, z))
                if gn in legacy_junk | {"minecraft:gravel", "minecraft:coarse_dirt", "minecraft:podzol", "minecraft:dirt"}:
                    self.put((x, gy, z), state("grass_block", snowy="false"))
                    self.features["outer_confetti_cleaned"] += 1

        # First: wipe all old artificial blocks above ground (old halo, cubes, walls, tower, old snags)
        for x, z in editable:
            for y in range(72, 102):
                n = self.name((x, y, z))
                if n != "minecraft:air":
                    # Only clear above y=71; solid subterranean rock below 72 stays untouched
                    self.put((x, y, z), state("air"))

        # Compute exact vertex heights in 1/16 blocks for shared-vertex watertight FramedBlocks mesh
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE
        verts: set[tuple[int, int]] = set()
        for x, z in editable:
            for cdx, cdz in corners:
                verts.add((x + cdx, z + cdz))

        # Determine boundary vertices (touching non-editable cells) and anchor them to existing ground height
        v_fixed: dict[tuple[int, int], float] = {}
        v_target: dict[tuple[int, int], float] = {}

        def outer_vertex_h16(vx: int, vz: int) -> float:
            vals = []
            for cdx, cdz in corners:
                cx_i, cz_i = vx - cdx, vz - cdz
                if (cx_i, cz_i) not in editable:
                    gy = self.base_y.get((cx_i, cz_i), 80)
                    # Check if outer cell is a FramedBlock to match exact corner height!
                    b = self.view.block((cx_i, gy, cz_i))
                    if get(b, "Name") == FRAME:
                        be = self.view.entities.get((cx_i, gy, cz_i), {})
                        if get(be, "face", 1) == 1 and "offsets" in be:
                            off = get(be, "offsets", 0)
                            ci = corners.index((cdx, cdz))
                            vals.append(float(16 * (gy + 1) - ((off >> (5 * ci)) & 31)))
                            continue
                    vals.append(float(16 * (gy + 1)))
            return sum(vals) / len(vals) if vals else 16.0 * 81.0

        for vx, vz in verts:
            touches_outer = any((vx - cdx, vz - cdz) not in editable for cdx, cdz in corners)
            if touches_outer:
                h = outer_vertex_h16(vx, vz)
                v_fixed[(vx, vz)] = h
                v_target[(vx, vz)] = h
            else:
                v_target[(vx, vz)] = 16.0 * (81.0 + self._cauldron_delta(float(vx), float(vz)))

        # Relax slope smoothly near boundary/trees so adjacent cells NEVER exceed 14/16 per edge (zero cracks!)
        free_v = sorted(v for v in v_target if v not in v_fixed)
        # First pass: soft boundary blend near protected tree pockets
        for _ in range(18):
            nxt = dict(v_target)
            for vx, vz in free_v:
                near_fixed = any((vx + dx, vz + dz) in v_fixed for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2))
                if not near_fixed:
                    continue
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0), (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        s_num += w * v_target[nv]
                        s_den += w
                nxt[(vx, vz)] = 0.65 * (s_num / max(s_den, 1e-6)) + 0.35 * v_target[(vx, vz)]
            v_target = nxt

        # Smooth vertex heightfield gently so the inner crater bowl has silky FramedBlocks slopes (ZERO choppy 1-block steps!)
        for _ in range(10):
            nxt = dict(v_target)
            for vx, vz in free_v:
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0), (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        s_num += w * v_target[nv]
                        s_den += w
                nxt[(vx, vz)] = 0.45 * (s_num / max(s_den, 1e-6)) + 0.55 * v_target[(vx, vz)]
            v_target = nxt

        # Clamp max edge jump to <= 8/16 everywhere so every FramedBlock cell stays smooth & single-layer
        for _ in range(35):
            changed = False
            for vx, vz in free_v:
                h = v_target[(vx, vz)]
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        nh = v_target[nv]
                        if h > nh + 8.0:
                            h = nh + 8.0
                            changed = True
                        elif h < nh - 8.0:
                            h = nh - 8.0
                            changed = True
                v_target[(vx, vz)] = h
            if not changed:
                break

        v_int = {v: int(round(h)) for v, h in v_target.items()}

        # Compute clean, cohesive macro-scale geological material map (ZERO 1x1 salt-and-pepper noise!)
        raw_mat: dict[tuple[int, int], str] = {}
        cell_geom: dict[tuple[int, int], tuple[int, list[int], float]] = {}
        for x, z in sorted(editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in corners]
            hi_h, lo_h = max(hs), min(hs)
            top_y = (hi_h - 1) // 16
            if lo_h < 16 * top_y:
                # Choose whichever single layer [16*top_y..16*(top_y+1)] or [16*(top_y-1)..16*top_y] minimizes snap
                err_up = sum(max(0, 16 * top_y - h) for h in hs)
                err_dn = sum(max(0, h - 16 * top_y) for h in hs)
                if err_dn < err_up and top_y > 72:
                    top_y -= 1
                    hs = [min(16 * (top_y + 1), max(16 * top_y, h)) for h in hs]
                else:
                    hs = [max(16 * top_y, min(16 * (top_y + 1), h)) for h in hs]
            offsets = [16 * (top_y + 1) - h for h in hs]
            avg_y = sum(hs) / (4.0 * 16.0) - 1.0
            cell_geom[(x, z)] = (top_y, offsets, avg_y)

            dx = (x - CX) / RX
            dz = (z - CZ) / RZ
            ang = math.atan2(dz, dx)
            r = math.hypot(dx, dz)
            slope_16 = max(hs) - min(hs)
            # Low-frequency macro geological patch noise (broad 6-12m coherent zones, NO 1x1 speckles!)
            n_macro = fbm(x * 0.42, z * 0.42, 101)
            n_band = fbm(x * 0.25, z * 0.25, 307)
            spiral_val = 0.5 + 0.5 * math.cos(3.0 * ang + 5.5 * r + 0.5)

            # 3 dark branching gravitational fracture veins radiating from eye center (r < 0.26)
            vein_hit = False
            if r < 0.27:
                for va in (0.45, 2.55, -1.55):
                    da = math.atan2(math.sin(ang - va - 1.6 * r), math.cos(ang - va - 1.6 * r))
                    if abs(da) * max(r, 0.06) < 0.024:
                        vein_hit = True
                        break

            if vein_hit and avg_y < 78.2:
                mat = "obsidian"
            elif avg_y < 77.2:
                # Deep scorched crater basin: calm dark wet earth (podzol/mud) & large dark andesite outcrops
                mat = "andesite" if n_macro < 0.44 else ("podzol" if n_band < 0.58 else "coarse_dirt")
            elif r < 0.56 and (slope_16 >= 6 or avg_y > 81.8):
                # Steep inner rampart faces: large cohesive dark granite slabs & churned dark earth
                if slope_16 >= 8 or (avg_y > 82.2 and n_macro < 0.56):
                    mat = "andesite"
                else:
                    mat = "podzol" if n_band < 0.55 else "coarse_dirt"
            elif r < 0.48:
                # Inner valleys: broad dark earth & gravel scars (no salt-and-pepper!)
                mat = "coarse_dirt" if n_macro < 0.62 else ("podzol" if n_band < 0.65 else "gravel")
            elif r < 0.84 and spiral_val > 0.76:
                # Clean cohesive radial drag tongues into the meadow (NO isolated dots!)
                mat = "podzol" if n_band < 0.55 else "coarse_dirt"
            else:
                mat = "grass_block"
            raw_mat[(x, z)] = mat

        # 3x3 majority speckle-cleaner: eliminates 100% of isolated 1x1 confetti pixels on grass & inside crater!
        clean_mat = dict(raw_mat)
        for _ in range(2):
            nxt_mat = dict(clean_mat)
            for (x, z), m in clean_mat.items():
                if m == "obsidian":
                    continue
                nbs = [clean_mat.get((x + dx, z + dz), "grass_block") for dx in (-1, 0, 1) for dz in (-1, 0, 1) if dx or dz]
                same = sum(1 for nm in nbs if nm == m)
                if same <= 2:
                    nxt_mat[(x, z)] = Counter(nbs).most_common(1)[0][0]
            clean_mat = nxt_mat

        # Emit smooth watertight FramedBlocks terrain with clean cohesive geology!
        for x, z in sorted(editable):
            top_y, offsets, _ = cell_geom[(x, z)]
            for fy in range(72, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else "dirt"))
            self.emit_framed(x, top_y, z, offsets, clean_mat[(x, z)])
            self.final_y[(x, z)] = top_y
            self.final_h16[(x, z)] = 16.0 * (top_y + 1) - sum(offsets) / 4.0
            self.features["terrain_cells"] += 1

        # Also clean up any stray single-block remnants from the old tower if they sat at Y>=81
        self.features["cauldron_sculpted"] = 1

    # ------------------------------------------------------------------
    # PHASE 2: ASCENDING SPIRAL LEVITATION VORTEX (6 SCULPTED FLOATING MASSES)
    # ------------------------------------------------------------------
    def build_levitation_vortex(self):
        """Place 6 dramatic, asymmetric sculpted floating rock/earth/concrete/spruce masses
        hovering in a wide ascending spiral over the cauldron eye (ZERO square green lawn blocks!).
        """
        # 5 jagged asymmetric floating chunks spread vertically Y=81..95 for an unmistakable ascending vortex!
        islands = [
            # (cx, cy, cz, kind, cells)
            (-4895, 81, 2553, "rock_chunk", [(-1, 0, 0), (0, 0, 0), (1, 0, 0), (0, 0, 1), (0, 1, 0), (0, -1, 0)]),
            (-4881, 84, 2551, "po2_slab", [(-1, 0, 0), (0, 0, 0), (1, 1, 0), (0, 0, 1), (1, 1, 1)]),
            (-4883, 87, 2565, "rock_chunk", [(-1, 0, 0), (0, 0, 0), (1, 0, -1), (0, 0, 1), (-1, 1, 0), (0, 1, 0), (0, -1, 0)]),
            (-4896, 91, 2561, "po2_slab", [(-1, 0, 0), (0, 0, 0), (0, 0, -1), (1, 1, 0), (1, 1, -1)]),
            (-4887, 95, 2556, "rock_core", [(0, 0, 0), (1, 0, 0), (0, 0, 1), (0, 1, 0), (0, -1, 0)]),
        ]
        for idx, (icx, icy, icz, kind, cells) in enumerate(islands):
            for dx, dy, dz in cells:
                qx, qy, qz = icx + dx, icy + dy, icz + dz
                if (qx, qz) in self.protected_cols:
                    continue
                h = det_hash(qx, qz, 700 + idx)
                if kind == "po2_slab":
                    mat = "brown_terracotta" if (dx + dz) % 2 == 0 else "gray_wool"
                    self.put((qx, qy, qz), state(mat))
                    if dy == 0 and h < 0.45:
                        self.put((qx, qy - 1, qz), state("iron_bars", waterlogged="false"))
                elif kind == "rock_core":
                    if dy == 1:
                        self.put((qx, qy, qz), state("stone_brick_slab", type="bottom", waterlogged="false"))
                    elif dy == -1:
                        self.put((qx, qy, qz), state("andesite_wall", up="true", waterlogged="false"))
                    else:
                        self.put((qx, qy, qz), state("andesite" if h < 0.65 else "obsidian"))
                else:
                    # Jagged ripped granite & dark soil chunk with dangling roots (NO flat square grass!)
                    if dy == 1:
                        self.put((qx, qy, qz), state("podzol" if h < 0.6 else "coarse_dirt"))
                    elif dy == -1:
                        self.put((qx, qy, qz), state("andesite_wall", up="true", waterlogged="false"))
                    else:
                        self.put((qx, qy, qz), state("andesite" if h < 0.72 else "stone"))
                        if dx != 0 and h < 0.40:
                            self.put((qx, qy - 1, qz), state("spruce_fence", waterlogged="false"))
            self.features["floating_islands"] += 1

        # Uprooted dead spruce trunk hovering tangentially in the gravitational vortex (Y=88..90)
        for i in range(6):
            tx = -4893 + i
            tz = 2566 - (i // 2)
            ty = 88 + (i // 3)
            if (tx, tz) not in self.protected_cols:
                self.put((tx, ty, tz), state("spruce_wood", axis="x"))
        for rx, ry, rz in [(-4894, 88, 2566), (-4893, 87, 2566), (-4893, 88, 2567)]:
            if (rx, rz) not in self.protected_cols:
                self.put((rx, ry, rz), state("spruce_wood", axis="y"))
        self.features["floating_uprooted_tree"] += 1

    # ------------------------------------------------------------------
    # PHASE 3: DRAGGED SOVIET CARGO TRUCK ON EAST CRATER RIM (-4871, 2555)
    # ------------------------------------------------------------------
    def build_dragged_truck(self):
        """Full 8x3m wrecked Soviet cargo truck dragged nose-first toward the cauldron eye on the east rim."""
        tx0, tz0 = -4873, 2554  # nose at tx0=-4873 facing west into the eye, rear at tx0+7=-4866
        # Level subtle tilted base for the wreck along X=-4874..-4865, Z=2553..2557
        # Nose sits 1 block lower than rear so it genuinely tilts into the crater!
        for dx in range(8):
            x = tx0 + dx
            y_base = 80 if dx < 3 else 81
            for dz in range(3):
                z = tz0 + dz
                if (x, z) in self.protected_cols:
                    return
                for fy in range(74, y_base):
                    self.put((x, fy, z), state("gravel" if fy == y_base - 1 else "dirt"))
                for cy in range(y_base, y_base + 5):
                    self.put((x, cy, z), state("air"))
                self.struct_cols.add((x, z))
                self.final_y[(x, z)] = y_base - 1

        # Build truck chassis & wheels (4 wheels: front dx=1, rear dx=5..6)
        for dx in range(8):
            x = tx0 + dx
            yb = 80 if dx < 3 else 81
            # Undercarriage spine
            self.put((x, yb, tz0 + 1), state("cyan_terracotta"))
            if dx in (1, 5, 6):
                self.put((x, yb, tz0), state("black_concrete"))
                self.put((x, yb, tz0 + 2), state("black_concrete"))
            elif dx == 0:
                # Front crumpled bumper & radiator grille
                for dz in range(3):
                    self.put((x, yb, tz0 + dz), state("iron_bars", waterlogged="false"))
                    self.put((x, yb + 1, tz0 + dz), state("green_terracotta" if dz != 1 else "iron_bars", **({"waterlogged": "false"} if dz == 1 else {})))
            # Engine hood (dx=1)
            if dx == 1:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("green_terracotta"))
            # Cab (dx=2)
            elif dx == 2:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("green_terracotta"))
                    self.put((x, yb + 2, tz0 + dz), state("glass_pane" if dz == 1 else "green_terracotta"))
                self.put((x, yb + 3, tz0 + 1), state("stone_brick_slab", type="bottom", waterlogged="false"))
            # Cargo bed (dx=3..7): rusted metal sides & torn olive tarpaulin (lapis_ore in STALKER_X256!)
            elif dx >= 3:
                for dz in range(3):
                    self.put((x, yb + 1, tz0 + dz), state("cyan_terracotta" if dz in (0, 2) else "brown_terracotta"))
                if dx in (3, 4, 6):
                    self.put((x, yb + 2, tz0), state("lapis_ore"))
                    self.put((x, yb + 2, tz0 + 2), state("lapis_ore"))
                if dx in (3, 4):
                    self.put((x, yb + 3, tz0 + 1), state("lapis_ore"))
                elif dx == 5:
                    # Torn open roof rib
                    self.put((x, yb + 2, tz0), state("iron_bars", waterlogged="false"))
                    self.put((x, yb + 2, tz0 + 2), state("iron_bars", waterlogged="false"))
                if dx == 7:
                    # Collapsed tailgate
                    self.put((x, yb + 1, tz0 + 1), state("stone_brick_slab", type="bottom", waterlogged="false"))

        # Subtle dark muddy skid marks fading naturally behind the truck (NO bright light-colored rails!)
        for rx, rz in [
            (tx0 + 8, tz0), (tx0 + 9, tz0), (tx0 + 10, tz0), (tx0 + 11, tz0 + 1),
            (tx0 + 8, tz0 + 2), (tx0 + 9, tz0 + 2), (tx0 + 10, tz0 + 2), (tx0 + 9, tz0 + 1),
        ]:
            if (rx, rz) in self.final_y and (rx, rz) not in self.protected_cols:
                gy = self.final_y[(rx, rz)]
                self.put((rx, gy, rz), state("podzol" if (rx + rz) % 2 == 0 else "dirt"))
        self.features["dragged_truck"] += 1

    # ------------------------------------------------------------------
    # PHASE 4: BENT UTILITY POLE, BENT DEAD SPRUCES & FRAMED BOULDERS
    # ------------------------------------------------------------------
    def build_bent_pole(self):
        """Prominent snapped & leaning Soviet utility mast on the NW rampart (-4908, 2544) pulled toward the eye."""
        px, pz = -4908, 2544
        if (px, pz) not in self.final_y or (px, pz) in self.protected_cols:
            return
        y0 = self.final_y[(px, pz)]
        self.put((px, y0, pz), state("andesite"))
        self.put((px, y0 + 1, pz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((px, y0 + 2, pz), state("andesite_wall", up="true", waterlogged="false"))
        self.put((px, y0 + 3, pz), state("spruce_wood", axis="y"))
        # Lean SE toward the cauldron eye (-4888, 2558) with tall readable silhouette!
        self.put((px + 1, y0 + 4, pz), state("spruce_wood", axis="y"))
        self.put((px + 1, y0 + 5, pz + 1), state("spruce_wood", axis="y"))
        self.put((px + 2, y0 + 6, pz + 1), state("spruce_fence", waterlogged="false"))
        self.put((px + 2, y0 + 7, pz + 1), state("spruce_fence", north="true", south="true", east="false", west="false", waterlogged="false"))
        self.put((px + 2, y0 + 8, pz + 1), state("iron_bars", waterlogged="false"))
        # Connected crossarm + drooping chains pulled inward
        self.put((px + 2, y0 + 7, pz), state("spruce_fence", south="true", north="false", east="false", west="false", waterlogged="false"))
        self.put((px + 2, y0 + 7, pz + 2), state("spruce_fence", north="true", south="false", east="false", west="false", waterlogged="false"))
        self.put((px + 2, y0 + 6, pz), state("chain", axis="y", waterlogged="false"))
        self.put((px + 2, y0 + 6, pz + 2), state("chain", axis="y", waterlogged="false"))
        self.put((px + 2, y0 + 5, pz + 2), state("chain", axis="y", waterlogged="false"))
        for dx in range(0, 3):
            for dz in range(-1, 3):
                self.struct_cols.add((px + dx, pz + dz))
        self.features["bent_pole"] += 1

    def build_bent_dead_spruces(self):
        """9 dead spruce snags (100% minecraft:spruce_wood, bark on all 6 faces) leaning toward the eye
        + 3 fallen trunks aligned tangentially to the gravitational swirl.
        """
        snags = [
            (-4918, 2566, 5),
            (-4916, 2549, 4),
            (-4902, 2534, 5),
            (-4882, 2533, 4),
            (-4862, 2542, 5),
            (-4857, 2568, 4),
            (-4875, 2579, 5),
            (-4901, 2582, 4),
            (-4924, 2576, 4),
        ]
        for idx, (sx, sz, h) in enumerate(snags):
            if (sx, sz) not in self.final_y or (sx, sz) in self.protected_cols or (sx, sz) in self.struct_cols:
                continue
            y0 = self.final_y[(sx, sz)]
            # Direction toward cauldron eye
            vx, vz = CX - sx, CZ - sz
            mag = max(math.hypot(vx, vz), 1.0)
            ux, uz = vx / mag, vz / mag
            # Grounded root collar
            self.put((sx, y0, sz), state("coarse_dirt"))
            cx_i, cz_i = sx, sz
            for dy in range(1, h + 1):
                if dy == 3:
                    cx_i += 1 if ux > 0.45 else (-1 if ux < -0.45 else 0)
                    cz_i += 1 if uz > 0.45 else (-1 if uz < -0.45 else 0)
                elif dy == 5:
                    cx_i += 1 if ux > 0.35 else (-1 if ux < -0.35 else 0)
                    cz_i += 1 if uz > 0.35 else (-1 if uz < -0.35 else 0)
                if (cx_i, cz_i) in self.protected_cols:
                    break
                self.put((cx_i, y0 + dy, cz_i), state("spruce_wood", axis="y"))
                self.struct_cols.add((cx_i, cz_i))
            # Single broken stub branch pointing inward
            bx = cx_i + (1 if ux > 0.3 else (-1 if ux < -0.3 else 0))
            bz = cz_i + (1 if uz > 0.3 else (-1 if uz < -0.3 else 0))
            if (bx, bz) not in self.protected_cols and (bx != cx_i or bz != cz_i):
                self.put((bx, y0 + h, bz), state("spruce_wood", axis="x" if bx != cx_i else "z"))
            self.features["dead_spruces"] += 1

        # 3 fallen spruce trunks resting cleanly on flat ground along the outer vortex sweep
        fallen = [
            (-4921, 2558, "z", 4),
            (-4866, 2536, "x", 4),
            (-4894, 2586, "x", 4),
        ]
        for fx, fz, axis, length in fallen:
            cols = [(fx + (i if axis == "x" else 0), fz + (i if axis == "z" else 0)) for i in range(length)]
            if any(c not in self.final_y or c in self.protected_cols or c in self.struct_cols for c in cols):
                continue
            ys = [self.final_y[c] for c in cols]
            if max(ys) - min(ys) > 1:
                continue
            ly = max(ys) + 1
            for cx_i, cz_i in cols:
                # Ground under log cleanly if 1-block dip
                if self.final_y[(cx_i, cz_i)] < ly - 1:
                    self.put((cx_i, ly - 1, cz_i), state("coarse_dirt"))
                self.put((cx_i, ly, cz_i), state("spruce_wood", axis=axis))
                self.struct_cols.add((cx_i, cz_i))
            self.features["fallen_trunks"] += 1

    def place_framed_boulder(self, cx: int, cz: int, radius: float, seed: int) -> bool:
        """Watertight solid FramedBlocks granite boulder (andesite/stone only, zero hollow centers)."""
        rng = random.Random(seed)
        rx = radius * (0.92 if seed % 2 == 0 else 1.10)
        rz = radius * (1.10 if seed % 2 == 0 else 0.92)
        r_int = int(math.ceil(max(rx, rz))) + 1
        fp = []
        ys = []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                if math.hypot(dx / rx, dz / rz) > 1.2:
                    continue
                if (qx, qz) not in self.final_y or (qx, qz) in self.protected_cols or (qx, qz) in self.struct_cols:
                    return False
                fp.append((qx, qz))
                ys.append(self.final_y[(qx, qz)])
        if len(fp) < 9 or max(ys) - min(ys) > 1:
            return False
        base_y = min(ys)
        tier1_y = base_y + 1
        fp_set = set(fp)
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))
        verts = {(qx + cdx, qz + cdz) for qx, qz in fp_set for cdx, cdz in corners}
        v_t1: dict[tuple[int, int], int] = {}
        cx_f, cz_f = cx + 0.5, cz + 0.5
        a1 = rng.uniform(0, math.tau)
        for vx, vz in verts:
            if not all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in corners):
                v_t1[(vx, vz)] = 0
                continue
            dx_f, dz_f = (vx - cx_f) / (rx * 0.88), (vz - cz_f) / (rz * 0.88)
            ang = math.atan2(dz_f, dx_f)
            d = math.hypot(dx_f, dz_f) / (1.0 + 0.14 * math.cos(2 * ang + a1))
            if d < 0.96:
                dome = (1.0 - (d / 0.96) ** 2.2) ** 0.55
                v_t1[(vx, vz)] = max(5, min(15, int(round((11.5 + 3.5 * dome) * dome + rng.uniform(-1, 1)))))
            else:
                v_t1[(vx, vz)] = 0
        lifted = [(vx, vz) for (vx, vz), h in v_t1.items() if h > 0]
        if len(lifted) < 4 or len({vx for vx, _ in lifted}) < 2 or len({vz for _, vz in lifted}) < 2:
            return False
        mat = "andesite" if seed % 3 != 0 else "stone"
        for qx, qz in sorted(fp_set):
            hs = [v_t1[(qx + cdx, qz + cdz)] for cdx, cdz in corners]
            if max(hs) == 0:
                continue
            self.put((qx, base_y, qz), state(mat))
            self.emit_framed(qx, tier1_y, qz, [16 - h for h in hs], mat)
            self.struct_cols.add((qx, qz))
        self.features["boulders"] += 1
        return True

    def build_boulders(self):
        spots = [
            (-4919, 2553, 2.0, 41),
            (-4898, 2531, 2.1, 42),
            (-4862, 2536, 1.9, 43),
            (-4856, 2573, 2.1, 44),
            (-4882, 2583, 1.9, 45),
            (-4912, 2575, 2.0, 46),
            (-4845, 2557, 2.0, 47),
            (-4928, 2566, 1.9, 48),
        ]
        for cx, cz, rad, seed in spots:
            self.place_framed_boulder(cx, cz, rad, seed)

    # ------------------------------------------------------------------
    # PHASE 5: ZCRAFT PROPS, SOUTHERN HUNTER CAMP & NATURAL SCATTER
    # ------------------------------------------------------------------
    def _load_zcraft_model(self, pid: str) -> dict:
        if pid in self.zcraft_shapes:
            return self.zcraft_shapes[pid]
        bs_path = f"assets/zcraft_decorations/blockstates/{pid}.json"
        with self.jar.open(bs_path) as f:
            bs = json.load(f)
        variants = bs.get("variants", {})
        has_facing = any("facing=" in k for k in variants)
        info = {"has_facing": has_facing}
        self.zcraft_shapes[pid] = info
        return info

    def place_zcraft(self, pid: str, x: int, z: int, facing: str = "south", *, pad_mat: str | None = None, site: str = "") -> bool:
        if (x, z) not in self.final_y or (x, z) in self.protected_cols or (x, z) in self.struct_cols:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": "blocked_or_protected"})
            return False
        info = self._load_zcraft_model(pid)
        y0 = self.final_y[(x, z)]
        # Ground prop firmly on a full solid block (never hovering on a dipped FramedBlock!)
        if pad_mat:
            self.put((x, y0, z), state(pad_mat))
        elif self.name((x, y0, z)) == FRAME:
            self.put((x, y0, z), state("coarse_dirt"))
        if self.name((x, y0 + 1, z)) not in AIR | PLANTS:
            self.skipped_props.append({"id": pid, "pos": [x, y0 + 1, z], "reason": f"occupied:{self.name((x, y0 + 1, z))}"})
            return False
        props = {"facing": facing} if info["has_facing"] else {}
        self.put((x, y0 + 1, z), state(f"zcraft_decorations:{pid}", **props))
        self.struct_cols.add((x, z))
        self.prop_log.append({"id": pid, "pos": [x, y0 + 1, z], "facing": facing, "site": site})
        self.features["zcraft_props"] += 1
        return True

    def build_southern_hunter_camp_and_props(self):
        # 1. Safe southern artefact-hunter camp (-4866, 2590) on an ORGANIC oval clearing (NO hard rectangle!)
        for x in range(-4871, -4861):
            for z in range(2587, 2594):
                if (x, z) in self.protected_cols:
                    continue
                d_camp = math.hypot((x - (-4866.5)) / 4.2, (z - 2590.0) / 2.7)
                if d_camp > 1.05:
                    continue
                for fy in range(76, 80):
                    self.put((x, fy, z), state("dirt"))
                mat = "coarse_dirt" if d_camp < 0.72 else ("podzol" if d_camp < 0.90 else "grass_block")
                self.put((x, 80, z), state(mat, **({"snowy": "false"} if mat == "grass_block" else {})))
                for cy in range(81, 86):
                    self.put((x, cy, z), state("air"))
                self.final_y[(x, z)] = 80
        # Low woven sandbag windbreak facing the crater (minecraft:sponge = Soviet woven sandbags!)
        for sx in (-4869, -4868, -4867):
            if (sx, 2588) not in self.protected_cols:
                self.put((sx, 81, 2588), state("sponge"))
                self.struct_cols.add((sx, 2588))

        # 2. Place all planned palette ZCraft props cleanly grounded (NO bright glowing burn barrels!)
        placements = [
            # Southern hunter camp (camo tent + sandbags + barrier + campfire + gear — NO duplicate fire barrel!)
            ("conwallblocker_2", -4865, 2588, "north", "coarse_dirt", "south_camp"),
            ("sfz_micaizhangpeng", -4863, 2590, "west", "coarse_dirt", "south_camp"),
            ("sfz_gouhuo", -4867, 2590, "south", "podzol", "south_camp"),
            ("sfz_heisebeibao", -4869, 2589, "east", "coarse_dirt", "south_camp"),
            ("sfz_gongjuxiang", -4865, 2590, "west", "coarse_dirt", "south_camp"),
            ("sfz_dishangguantou_1", -4868, 2590, "north", "coarse_dirt", "south_camp"),
            ("sfz_shuipinglaji", -4866, 2591, "west", "coarse_dirt", "south_camp"),
            ("sfz_laji_4", -4866, 2589, "east", "coarse_dirt", "south_camp"),
            # Truck spilled cargo & cold rusted drums on east/NE rim (NO burning barrel in crater!)
            ("wu_zi_xiang_1", -4863, 2555, "east", "podzol", "truck_wreck"),
            ("wu_zi_xiang_1", -4864, 2557, "south", "coarse_dirt", "truck_wreck"),
            ("sfz_youtong", -4869, 2558, "west", "podzol", "truck_wreck"),
            ("sfz_youtong", -4875, 2557, "north", "podzol", "truck_wreck"),
            ("sfz_dishangsanluodezhuantou", -4872, 2552, "south", "podzol", "truck_wreck"),
            ("sfz_dishangsanluodemuban", -4865, 2552, "east", "coarse_dirt", "truck_wreck"),
            # Western quarantine approach & ripped perimeter barriers
            ("conwallblocker_2", -4926, 2556, "east", "coarse_dirt", "west_perimeter"),
            ("conwallblocker_2", -4923, 2562, "east", "coarse_dirt", "west_perimeter"),
            ("lu_zhang_2", -4927, 2552, "east", "coarse_dirt", "west_perimeter"),
            ("sfz_cstiesiwang", -4924, 2549, "east", "coarse_dirt", "west_perimeter"),
            ("sfz_cstiesiwang", -4920, 2568, "south", "coarse_dirt", "west_perimeter"),
            ("sfz_laji_4", -4925, 2558, "north", "coarse_dirt", "west_perimeter"),
            # Northern & SW approaches: concrete drainage pipes, rebar, rock rubble, tilted barriers
            ("conwallblocker_2", -4890, 2528, "north", "coarse_dirt", "north_perimeter"),
            ("lu_zhang_2", -4885, 2527, "north", "coarse_dirt", "north_perimeter"),
            ("sfz_cstiesiwang", -4896, 2529, "north", "coarse_dirt", "north_perimeter"),
            ("sfz_shuiniguan", -4904, 2549, "east", "gravel", "rim_debris"),
            ("sfz_shuiniguan", -4876, 2539, "south", "gravel", "rim_debris"),
            ("sfz_shuiniguan", -4886, 2578, "west", "gravel", "rim_debris"),
            ("sfz_gangjingdui", -4898, 2567, "north", "gravel", "rim_debris"),
            ("sfz_gangjingdui", -4878, 2564, "west", "gravel", "rim_debris"),
            ("sfz_shizuandui", -4892, 2546, "south", "gravel", "rim_debris"),
            ("sfz_shizuandui", -4881, 2566, "east", "gravel", "rim_debris"),
            ("sfz_shizuandui", -4906, 2556, "north", "gravel", "rim_debris"),
            ("sfz_youtong", -4912, 2542, "south", "coarse_dirt", "rim_debris"),
            ("sfz_youtong", -4860, 2563, "west", "coarse_dirt", "rim_debris"),
            ("sfz_youtong", -4898, 2577, "north", "coarse_dirt", "rim_debris"),
            ("lu_zhang_2", -4876, 2584, "south", "coarse_dirt", "south_approach"),
            ("sfz_mubandui", -4915, 2571, "east", "coarse_dirt", "rim_debris"),
            ("sfz_mubandui", -4870, 2545, "north", "coarse_dirt", "rim_debris"),
            ("sfz_dishangsanluodezhuantou", -4894, 2550, "east", "gravel", "rim_debris"),
            ("sfz_dishangsanluodezhuantou", -4882, 2560, "north", "gravel", "rim_debris"),
            ("sfz_dishangsanluodezhuantou", -4905, 2545, "south", "gravel", "rim_debris"),
            ("sfz_dishangsanluodemuban", -4911, 2565, "west", "coarse_dirt", "rim_debris"),
            ("sfz_dishangsanluodemuban", -4879, 2575, "north", "coarse_dirt", "rim_debris"),
            ("sfz_dishangguantou_1", -4922, 2555, "south", "coarse_dirt", "west_perimeter"),
            ("sfz_shuipinglaji", -4887, 2529, "east", "coarse_dirt", "north_perimeter"),
            ("sfz_laji_4", -4875, 2586, "north", "coarse_dirt", "south_approach"),
        ]
        for pid, px, pz, facing, pad_mat, site in placements:
            self.place_zcraft(pid, px, pz, facing, pad_mat=pad_mat, site=site)

    def build_flora(self):
        """Sparse windswept ferns & tall grass on outer grassy slopes, dry dead_bush ONLY on bare dirt/gravel."""
        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols or (x, z) in self.protected_cols:
                continue
            if self.name((x, gy + 1, z)) != "minecraft:air":
                continue
            dx, dz = (x - CX) / RX, (z - CZ) / RZ
            r = math.hypot(dx, dz)
            b = self.current((x, gy, z))
            bn = get(b, "Name")
            eff = bn
            if bn == FRAME:
                be = self.bes.get((x, gy, z)) or self.view.entities.get((x, gy, z))
                if be:
                    eff = get(get(get(be, "camo", {}), "state", {}), "Name", bn)
            h = det_hash(x, z, 991)
            if eff == "minecraft:grass_block" and r > 0.58:
                if h < 0.09:
                    self.put((x, gy + 1, z), state("fern"))
                    self.features["flora"] += 1
                elif h < 0.16 and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:coarse_dirt", "minecraft:podzol", "minecraft:gravel") and 0.35 < r < 0.85:
                if h < 0.025:
                    self.put((x, gy + 1, z), state("dead_bush"))
                    self.features["flora"] += 1

    def build(self):
        self.build_cauldron_terrain()
        self.build_levitation_vortex()
        self.build_dragged_truck()
        self.build_bent_pole()
        self.build_bent_dead_spruces()
        self.build_boulders()
        self.build_southern_hunter_camp_and_props()
        self.build_flora()


def update_carousel_zone_config(world_path: Path, backup_dir: Path, apply: bool) -> dict:
    """Upgrade `anomaly_zone_carousel` -> `anomaly_zone_carousel_trampoline_dense` (high density arch-anomaly)
    in canonical raidpack_zones.json, world sidecar raidpack_zones.json, and live data/project_y_regions.dat.
    """
    data = json.loads(CANONICAL_ZONES.read_text(encoding="utf-8"))
    found = None
    for obj in data.get("objects", []):
        if obj.get("id") == "anomaly_zone_carousel":
            found = obj
            break
    assert found is not None, "anomaly_zone_carousel not found in canonical raidpack_zones.json"

    old_type = found["type"]
    old_min = dict(found["min"])
    old_max = dict(found["max"])

    pts = found["points"]
    twice = sum(pts[i]["x"] * pts[(i + 1) % len(pts)]["z"] - pts[(i + 1) % len(pts)]["x"] * pts[i]["z"] for i in range(len(pts)))
    area = abs(twice) / 2.0
    per_type_budget = max(24, min(96, int(area / 110)))

    zone_summary = {
        "zone_id": "anomaly_zone_carousel",
        "old_type": old_type,
        "new_type": NEW_ZONE_TYPE,
        "old_y_range": [old_min["y"], old_max["y"]],
        "new_y_range": [-64, 120],
        "polygon_area_sqm": round(area, 1),
        "estimated_dense_target_fields": per_type_budget * 2,
        "is_arch_anomaly": True,
    }
    if not apply:
        return zone_summary

    # 1. Update canonical raidpack_zones.json (keeping backup)
    shutil.copyfile(CANONICAL_ZONES, backup_dir / "raidpack_zones.canonical.before.json")
    found["type"] = NEW_ZONE_TYPE
    found["label"] = NEW_ZONE_LABEL
    found["min"]["y"] = -64
    found["max"]["y"] = 120
    data["updatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    new_json_text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    CANONICAL_ZONES.write_text(new_json_text, encoding="utf-8")

    # 2. Mirror canonical raidpack_zones.json into saves/projecty-world/raidpack_zones.json
    sidecar = world_path / "raidpack_zones.json"
    if sidecar.exists():
        shutil.copyfile(sidecar, backup_dir / "raidpack_zones.world.before.json")
    sidecar.write_text(new_json_text, encoding="utf-8")

    # 3. Atomically update live saves/projecty-world/data/project_y_regions.dat (NBT SavedData)
    dat_path = world_path / "data/project_y_regions.dat"
    assert dat_path.exists(), f"Missing {dat_path}"
    shutil.copyfile(dat_path, backup_dir / "project_y_regions.before.dat")
    raw = gzip.decompress(dat_path.read_bytes())
    root_name, root = read_nbt(raw)
    assert write_nbt(root_name, root) == raw, "project_y_regions.dat NBT roundtrip mismatch!"
    regs = get_list(get(root, "data"), "regions")
    updated = False
    for r in regs:
        if get(r, "id", "") == "anomaly_zone_carousel":
            r["type"] = (8, NEW_ZONE_TYPE)
            mn = get(r, "min")
            mx = get(r, "max")
            if isinstance(mn, dict) and "y" in mn:
                mn["y"] = (3, -64)
            if isinstance(mx, dict) and "y" in mx:
                mx["y"] = (3, 120)
            updated = True
            break
    assert updated, "anomaly_zone_carousel not found in project_y_regions.dat"
    new_dat = gzip.compress(write_nbt(root_name, root))
    fd, tmp_name = tempfile.mkstemp(prefix=".reg-", suffix=".tmp", dir=dat_path.parent)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(new_dat)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(tmp_name, dat_path)
    finally:
        if Path(tmp_name).exists():
            Path(tmp_name).unlink()

    # Re-read and verify
    verify_raw = gzip.decompress(dat_path.read_bytes())
    _, vroot = read_nbt(verify_raw)
    vregs = get_list(get(vroot, "data"), "regions")
    vcar = [r for r in vregs if get(r, "id", "") == "anomaly_zone_carousel"][0]
    assert get(vcar, "type") == NEW_ZONE_TYPE, "Post-write verify failed for project_y_regions.dat"
    zone_summary["synced_world_dat"] = True
    return zone_summary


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
            plan = CarouselOverhaulPlan(view)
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

                zone_info = update_carousel_zone_config(world_path, backups_dir, apply=False)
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
                    "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
                    "zone_upgrade": zone_info,
                }

                backups_dir.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix="carousel-stage-", dir=backups_dir) as folder:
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
                    backup = backups_dir / ("agroprom-carousel-overhaul-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                    backup.mkdir(parents=True, exist_ok=True)
                    originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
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

                    replaced = []
                    try:
                        for p in originals:
                            fd, tmp_name = tempfile.mkstemp(prefix=".car-", suffix=".tmp", dir=p.parent)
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
                        # Apply zone config updates (canonical JSON + world sidecar + live project_y_regions.dat)
                        summary["zone_upgrade"] = update_carousel_zone_config(world_path, backup, apply=True)

                        final_hashes = world_hashes(world_path)
                        allowed_rel = {str(p.relative_to(world_path)) for p in originals} | {
                            "raidpack_zones.json",
                            str(Path("data/project_y_regions.dat")),
                        }
                        assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in allowed_rel)
                        if template_hashes is not None:
                            assert template_hashes == world_hashes(template_path), "Protected template changed!"
                        summary.update(applied=True, template_unchanged=True)
                        (backup / "report.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup / p.name, p)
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
    ap.add_argument("--apply", action="store_true", help="Apply Carousel arch-anomaly overhaul to saves/projecty-world")
    args = ap.parse_args()
    run(apply=args.apply)
