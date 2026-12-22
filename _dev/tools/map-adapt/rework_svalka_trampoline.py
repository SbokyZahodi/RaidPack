"""Complete authored overhaul of Svalka "Stone Bowl: Trampoline" (`svalka_trampoline_rocks`).

V2 — refined after independent BlueMap visual critique:
  1. Unified, Seamless Svalka Geology (Zero 1x1 Cobblestone Noise, Zero Half-Bowl Seam):
     - Ultra-low-frequency macro geological noise (10-18 block coherent clusters) + multi-pass
       majority speckle smoothing across the ENTIRE amphitheater (main bowl + minor lens + saddle).
     - Calm, unified `stone` / `andesite` / `cobblestone` rock palette with dark `andesite` +
       `obsidian` compression pits directly beneath the launched slabs for crisp figure-ground contrast.
     - Wide 5-6 block organic perimeter transition belt (`stone/andesite` -> `gravel` ->
       `coarse_dirt/podzol` -> `grass_block`) on smooth single-layer FramedBlocks (`rot_split_line=0`)
       blending seamlessly into the surrounding `smooth_svalka_wide.py` slopes.
  2. Crisp Thin Polygonal Vertically-Launched Slabs (Zero Cross/Plus Shapes!):
     - 3 thin (0.5-1.0 block) asymmetric polygonal broken concrete/stone slabs (`quartz_block`,
       `polished_diorite`, `gray_wool`, `smooth_stone_slab[type=top]`, `andesite_slab[type=top]`)
       hovering strictly vertically over the dark impact pits (+4m, +7m, +10m stagger) + 1 smaller
       slab over the SW minor lens, with 1-2 protruding rebar rods (`iron_bars`, 6-connected to slab).
  3. 100% 6-Connected Snapped Soviet Geodesic / Relay Mast on Southern Peak (-3904, 2346):
     - Zero floating iron_bars or detached diagonal blocks! Every single structural block of the
       concrete pad, junction shelter, standing rusted lattice tower, sheared kink joint, and
       cantilevered north-leaning upper truss is verified 6-connected via BFS from the foundation.
     - Continuous grounded `raidpack:bunker_cable` routed from the shelter along solid faces.
  4. Grounded Tilted Fracture-Petal Slabs Inside the Rock Rim:
     - 6 low-profile seamless FramedBlocks granite outcrops rising organically from the inner rocky
       rim (0/16 perimeter feathering, strictly <= 1 FramedBlock per column, never jutting out of grass).
  5. Sculpted Landing Pocket for the Overturned Soviet Kung Trailer (-3881, 2324):
     - Pre-carved terrain gouge & displaced gravel/stone scree berm beneath the tilted trailer hull,
       detailed roof ribs, blue-gray peeling shell (`cyan_wool`), rusted steel (`nether_bricks`),
       wheel axle assembly, smashed window, and tow-bar.
  6. Winding Organic Western Hunter Footpath & Overlook (-3930, 2331):
     - S-curved natural dirt/gravel trail (no straight linear strip), safe overlook camp with
       verified ZCraft props (full `collision_proxy`, solid full-block pads), and grouped SW rim debris
       (no lone orphan barrel).

Dry-run by default; `--apply` executes transactionally with exclusive `session.lock`,
SHA-256 backups, `Heightmaps` & lighting reset (`isLightOn=0`, stripped `SkyLight`/`BlockLight`),
refreshed chunk timestamps, NBT round-trip + post-write verification, and protected template
integrity checks. Does NOT modify `raidpack_zones.json` or `project_y_regions.dat`.
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile
from collections import Counter, deque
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
    HORIZONTAL,
    INSTANCE,
    PLANTS,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from dress_nii_offices import OfficePlan  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
TEMPLATE_DEFAULT = INSTANCE / "projecty/projecty-world"
BACKUPS_DEFAULT = REPO_ROOT / "_dev/backups"
FRAME = "framedblocks:framed_collapsible_block"

# Strict allowed BBOX for svalka_trampoline_rocks (with rim margin)
X0, X1 = -3949, -3861
Z0, Z1 = 2287, 2378

# Official 16-vertex zone contour of `svalka_trampoline_rocks`
ZONE_POLY: list[tuple[int, int]] = [
    (-3897, 2299), (-3885, 2300), (-3873, 2315), (-3873, 2330),
    (-3880, 2337), (-3889, 2338), (-3893, 2352), (-3910, 2358),
    (-3924, 2366), (-3936, 2362), (-3937, 2350), (-3925, 2342),
    (-3914, 2338), (-3920, 2330), (-3921, 2317), (-3913, 2307),
]

# Main & secondary impact bowl centers
MAIN_CX, MAIN_CZ = -3896.0, 2322.5
MAIN_RX, MAIN_RZ = 19.0, 15.0
MINOR_CX, MINOR_CZ = -3921.0, 2353.5
MINOR_RX, MINOR_RZ = 9.5, 8.0

# Focal compression pits directly beneath the 4 vertically-launched slabs
FOCAL_PITS = (
    (-3901.0, 2325.0, 3.8, -0.85),  # Main bowl lower slab (+4m)
    (-3891.0, 2322.5, 4.0, -0.90),  # Main bowl mid slab (+7m)
    (-3896.5, 2318.0, 4.3, -1.05),  # Main bowl high central slab (+10m)
    (-3921.0, 2353.5, 3.6, -0.75),  # Minor SW lens slab (+5m)
)

# Hard-banned block IDs (exact match)
FORBIDDEN_EXACT = {
    "minecraft:blackstone",
    "minecraft:polished_blackstone",
    "minecraft:polished_blackstone_bricks",
    "minecraft:cracked_polished_blackstone_bricks",
    "minecraft:chiseled_polished_blackstone",
    "minecraft:gilded_blackstone",
    "minecraft:blackstone_slab",
    "minecraft:blackstone_stairs",
    "minecraft:blackstone_wall",
    "minecraft:polished_blackstone_slab",
    "minecraft:polished_blackstone_stairs",
    "minecraft:polished_blackstone_wall",
    "minecraft:coal_block",
    "minecraft:barrel",
    "minecraft:green_terracotta",
    "minecraft:bone_block",
    "minecraft:lava",
    "minecraft:fire",
    "minecraft:soul_fire",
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
    "minecraft:campfire",
    "minecraft:soul_campfire",
    "minecraft:ochre_froglight",
    "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight",
    "minecraft:light",
    "minecraft:end_rod",
    "minecraft:beacon",
    "minecraft:magma_block",
    "minecraft:chain",  # Always use raidpack:bunker_cable!
}


def is_forbidden_block(name: str) -> bool:
    if name in FORBIDDEN_EXACT:
        return True
    if name.startswith("minecraft:"):
        short = name.split(":", 1)[1]
        if "blackstone" in short:
            return True
        if "sign" in short:
            return True
        if short.endswith("_log") or short.endswith("_wood"):
            if name != "minecraft:spruce_wood":
                return True
    return False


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


def macro_noise(x: float, z: float, salt: int = 0) -> float:
    """Ultra-smooth macro geological noise producing cohesive 6-14 block organic clusters (zero 1x1 speckle)."""
    return (
        0.65 * value_noise(x * 0.065, z * 0.065, salt)
        + 0.35 * value_noise(x * 0.125, z * 0.125, salt + 31)
    )


def fbm_gentle(x: float, z: float, salt: int = 0) -> float:
    return (
        0.65 * value_noise(x * 0.08, z * 0.08, salt)
        + 0.35 * value_noise(x * 0.18, z * 0.18, salt + 17)
    )


def point_in_poly(x: float, z: float, poly: list[tuple[int, int]]) -> bool:
    inside = False
    n = len(poly)
    for i in range(n):
        x1, z1 = poly[i]
        x2, z2 = poly[(i + 1) % n]
        if ((z1 > z) != (z2 > z)) and (x < (x2 - x1) * (z - z1) / (z2 - z1) + x1):
            inside = not inside
    return inside


def dist_to_segment(px: float, pz: float, ax: float, az: float, bx: float, bz: float) -> float:
    dx, dz = bx - ax, bz - az
    l2 = dx * dx + dz * dz
    if l2 <= 1e-9:
        return math.hypot(px - ax, pz - az)
    t = max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / l2))
    return math.hypot(px - (ax + t * dx), pz - (az + t * dz))


def signed_poly_dist(x: float, z: float, poly: list[tuple[int, int]]) -> float:
    """Negative inside polygon, positive outside."""
    n = len(poly)
    d = min(dist_to_segment(x, z, poly[i][0], poly[i][1], poly[(i + 1) % n][0], poly[(i + 1) % n][1]) for i in range(n))
    return -d if point_in_poly(x, z, poly) else d


def winding_footpath_dist(x: float, z: float) -> float:
    """Organic S-curved western stalker trail winding from western slope -> overlook -> bowl gully."""
    waypoints = [
        (-3944.0, 2335.5),
        (-3940.0, 2333.5),
        (-3936.5, 2330.0),
        (-3933.0, 2329.0),
        (-3930.0, 2331.0),
        (-3926.0, 2330.5),
        (-3922.0, 2327.5),
        (-3917.5, 2325.0),
        (-3913.0, 2325.5),
    ]
    return min(
        dist_to_segment(x, z, waypoints[i][0], waypoints[i][1], waypoints[i + 1][0], waypoints[i + 1][1])
        for i in range(len(waypoints) - 1)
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


class TrampolineOverhaulPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.features: Counter[str] = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.shapes: dict[str, dict] = OfficePlan(view).shapes
        self.be_template = self._find_be_template()
        self.living_tree_cols: set[tuple[int, int]] = set()
        self.protected_cols: set[tuple[int, int]] = set()
        self.struct_cols: set[tuple[int, int]] = set()
        self.prop_cols: set[tuple[int, int]] = set()
        self.mast_blocks: set[tuple[int, int, int]] = set()
        self.mast_roots: set[tuple[int, int, int]] = set()
        self.slab_groups: list[set[tuple[int, int, int]]] = []
        self.base_y: dict[tuple[int, int], int] = {}
        self.orig_top_name: dict[tuple[int, int], str] = {}
        self.final_y: dict[tuple[int, int], int] = {}
        self.final_h16: dict[tuple[int, int], float] = {}
        self.editable: set[tuple[int, int]] = set()
        self._scan_existing()

    def _find_be_template(self) -> dict:
        for x in range(X0, X1 + 1):
            for z in range(Z0, Z1 + 1):
                for y in range(70, 102):
                    if get(self.view.block((x, y, z)), "Name") == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(be, "id", "") == FRAME:
                            tmpl = copy.deepcopy(be)
                            tmpl["rot_split_line"] = (1, 0)
                            return tmpl
        raise RuntimeError("Could not find framed_collapsible_block BE template inside Svalka BBOX")

    def _scan_existing(self):
        for x in range(X0 - 3, X1 + 4):
            for z in range(Z0 - 3, Z1 + 4):
                has_leaves = False
                top_y = None
                top_n = None
                for y in range(114, 62, -1):
                    n = get(self.view.block((x, y, z)), "Name")
                    if n.endswith("_leaves"):
                        has_leaves = True
                    be = self.view.entities.get((x, y, z))
                    if be and get(be, "id", "") != FRAME:
                        self.protected_cols.add((x, z))
                    if top_y is None and n not in AIR | PLANTS and not n.endswith("_leaves") and not n.endswith("_log") and not n.endswith("_wood"):
                        top_y = y
                        top_n = n
                if has_leaves:
                    self.living_tree_cols.add((x, z))
                self.base_y[(x, z)] = top_y if top_y is not None else 82
                self.orig_top_name[(x, z)] = top_n or "minecraft:grass_block"

        for x, z in list(self.living_tree_cols):
            for dx in range(-2, 3):
                for dz in range(-2, 3):
                    if dx * dx + dz * dz <= 5:
                        self.protected_cols.add((x + dx, z + dz))

    def current(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.current(pos), "Name")

    def put(self, pos: tuple[int, int, int], block: dict, entity: dict | None = None):
        x, y, z = pos
        assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Out of allowed BBOX: {pos}"
        assert 64 <= y <= 118, f"Y out of bounds: {pos}"
        assert (x, z) not in self.protected_cols, f"Protected column touched: {pos}"

        new_n = get(block, "Name")
        assert not is_forbidden_block(new_n), f"Forbidden block placed: {new_n} at {pos}"
        if entity is not None and get(entity, "id", "") == FRAME:
            camo_n = get(get(get(entity, "camo", {}), "state", {}), "Name", "")
            assert not is_forbidden_block(camo_n), f"Forbidden framed camo: {camo_n} at {pos}"
            assert get(entity, "rot_split_line", 0) == 0, f"rot_split_line must be 0 at {pos}"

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

    def emit_framed(self, x: int, y: int, z: int, offsets: list[int], camo_mat: str, face: str = "up"):
        assert len(offsets) == 4 and all(0 <= o <= 16 for o in offsets), f"Bad offsets {offsets} at {(x, y, z)}"
        assert max(16 - o for o in offsets) > 0, f"Zero-volume framed block at {(x, y, z)}"
        camo = state(camo_mat, **({"snowy": "false"} if camo_mat == "grass_block" else {}))
        if all(o == 0 for o in offsets):
            self.put((x, y, z), camo)
            return
        face_idx = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}[face]
        f_state = {
            "Name": (8, FRAME),
            "Properties": (10, {"face": (8, face), "waterlogged": (8, "false")}),
        }
        be = copy.deepcopy(self.be_template)
        be["id"] = (8, FRAME)
        be["x"] = (3, x)
        be["y"] = (3, y)
        be["z"] = (3, z)
        be["face"] = (3, face_idx)
        be["rot_split_line"] = (1, 0)
        be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
        be["camo"][1]["state"] = (10, camo)
        self.put((x, y, z), f_state, be)

    def _cell_corner_h16(self, cx_i: int, cz_i: int, corner_idx: int) -> float:
        gy = self.base_y.get((cx_i, cz_i), 82)
        b = self.view.block((cx_i, gy, cz_i))
        if get(b, "Name") == FRAME:
            be = self.view.entities.get((cx_i, gy, cz_i), {})
            if get(be, "face", 1) == 1 and "offsets" in be:
                off = get(be, "offsets", 0)
                return float(16 * (gy + 1) - ((off >> (5 * corner_idx)) & 31))
        return float(16 * (gy + 1))

    # ------------------------------------------------------------------
    # PHASE 1: SEAMLESS SINGLE-LAYER AMPHITHEATER TERRAIN + WIDE TRANSITION BELT
    # ------------------------------------------------------------------
    def _trampoline_delta(self, vx: float, vz: float) -> float:
        """Continuous height offset (blocks relative to smoothed hill baseline)."""
        dx = (vx - MAIN_CX) / MAIN_RX
        dz = (vz - MAIN_CZ) / MAIN_RZ
        ang = math.atan2(dz, dx)
        warp = (
            1.0
            + 0.08 * math.cos(2.0 * ang - 0.35)
            + 0.06 * math.sin(3.0 * ang + 0.70)
            + 0.04 * (fbm_gentle(vx, vz, 19) - 0.5)
        )
        r = math.hypot(dx, dz) / max(warp, 0.74)

        delta = 0.0
        if r < 1.32:
            # 1. Flat-bottomed compression lens + gentle intermediate amphitheater bench
            inner_lens = -4.2 * (1.0 / (1.0 + math.exp(8.5 * (r - 0.48))))
            terrace_step = -1.55 * (1.0 / (1.0 + math.exp(7.0 * (r - 0.76)))) * (1.0 - 1.0 / (1.0 + math.exp(8.5 * (r - 0.48))))

            # 2. Pressed focal impact pits directly beneath the 3 main-bowl launched slabs
            focal_pits = 0.0
            for fx, fz, rad, dep in FOCAL_PITS[:3]:
                df = math.hypot(vx - fx, vz - fz)
                if df < rad * 1.6:
                    focal_pits += dep * math.exp(-((df / rad) ** 2.3))

            # 3. Gentle organic fractured rim crest around r ~ 0.90 (modest height + broad outer apron fade!)
            gully_cut = 1.0
            for ga, gw in ((math.pi, 0.44), (-2.22, 0.40), (1.65, 0.38)):
                da = math.atan2(math.sin(ang - ga), math.cos(ang - ga))
                gully_cut *= 1.0 - 0.90 * math.exp(-((da / gw) ** 2))
            rim_band = math.exp(-(((r - 0.90) / 0.19) ** 2))
            rim_lift = 1.15 * rim_band * gully_cut * (0.85 + 0.22 * math.cos(3.0 * ang + 0.4))

            # Walkable gentle ramp from western hunter overlook into bowl
            da_w = math.atan2(math.sin(ang - 2.95), math.cos(ang - 2.95))
            west_ramp = 1.20 * math.exp(-((da_w / 0.36) ** 2)) * math.exp(-(((r - 0.56) / 0.24) ** 2))

            fade_m = 1.0 if r < 0.96 else max(0.0, 0.5 * (1.0 + math.cos(math.pi * (r - 0.96) / 0.36)))
            delta += (inner_lens + terrace_step + focal_pits + rim_lift + west_ramp) * fade_m

        # Sculpted landing pocket / gouge for the overturned eastern kung (-3881, 2323.5)
        # Carves a gentle dish into the east slope with a slight pushed-earth berm on its west edge
        dk_x = (vx - (-3881.0)) / 3.8
        dk_z = (vz - 2323.5) / 5.2
        rk = math.hypot(dk_x, dk_z)
        if rk < 1.35:
            delta += -0.95 * math.exp(-(rk ** 2.6))
        d_berm = math.hypot((vx - (-3884.0)) / 2.0, (vz - 2323.5) / 4.5)
        if d_berm < 1.4:
            delta += 0.55 * math.exp(-(d_berm ** 2.2))

        # Southern peak rock plateau (-3904, 2346) for snapped relay mast
        d_peak = math.hypot((vx - (-3904.0)) / 7.5, (vz - 2346.5) / 6.5)
        if d_peak < 1.30:
            delta += 0.75 * math.exp(-(d_peak ** 2.5))

        # Longitudinal fracture cleft slicing SW from (-3909, 2344) to (-3926, 2357)
        d_fiss = dist_to_segment(vx, vz, -3909.0, 2344.0, -3926.0, 2357.0)
        if d_fiss < 4.8:
            delta += -1.25 * math.exp(-((d_fiss / 2.2) ** 2.2))

        # Secondary SW impact lens (-3921, 2353.5) + focal pit
        d2x = (vx - MINOR_CX) / MINOR_RX
        d2z = (vz - MINOR_CZ) / MINOR_RZ
        r2 = math.hypot(d2x, d2z)
        if r2 < 1.35:
            lens2 = -2.7 * (1.0 / (1.0 + math.exp(7.5 * (r2 - 0.58))))
            rim2 = 0.70 * math.exp(-(((r2 - 0.92) / 0.20) ** 2))
            fade2 = 1.0 if r2 < 0.96 else max(0.0, 0.5 * (1.0 + math.cos(math.pi * (r2 - 0.96) / 0.39)))
            delta += (lens2 + rim2) * fade2
        fx4, fz4, rad4, dep4 = FOCAL_PITS[3]
        df4 = math.hypot(vx - fx4, vz - fz4)
        if df4 < rad4 * 1.6:
            delta += dep4 * math.exp(-((df4 / rad4) ** 2.3))

        delta += 0.25 * (fbm_gentle(vx, vz, 73) - 0.5)
        return delta

    def build_amphitheater_terrain(self):
        # 1. Wide editable footprint: polygon + 11.5m outer apron (reaches cleanly past smooth_svalka_wide's
        #    6m frozen zone into already-smooth FramedBlocks grass slopes!) + winding western approach trail.
        legacy_surface = {"minecraft:obsidian", "minecraft:soul_sand", "minecraft:sand"}
        for x in range(X0 + 1, X1):
            for z in range(Z0 + 1, Z1):
                if (x, z) in self.protected_cols:
                    continue
                sd = signed_poly_dist(x + 0.5, z + 0.5, ZONE_POLY)
                in_overlook = math.hypot((x - (-3931.0)) / 12.0, (z - 2331.0) / 10.5) <= 1.0
                in_trail = winding_footpath_dist(x + 0.5, z + 0.5) <= 4.5
                in_legacy = self.orig_top_name.get((x, z), "") in legacy_surface
                if sd <= 11.5 or in_overlook or in_trail or in_legacy:
                    self.editable.add((x, z))

        # Fill 1-cell concave notches (outside protected tree cols)
        to_add = set()
        for x in range(X0 + 2, X1 - 1):
            for z in range(Z0 + 2, Z1 - 1):
                if (x, z) in self.editable or (x, z) in self.protected_cols:
                    continue
                nbs = sum(1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (x + dx, z + dz) in self.editable)
                if nbs >= 3:
                    to_add.add((x, z))
        self.editable |= to_add

        # Surgical material replacement for legacy obsidian/sand/soul_sand trapped beneath protected tree canopies
        for x in range(X0 + 1, X1):
            for z in range(Z0 + 1, Z1):
                if (x, z) not in self.protected_cols:
                    continue
                gy = self.base_y.get((x, z), 82)
                for y in range(72, gy + 1):
                    nm = get(self.view.block((x, y, z)), "Name")
                    if nm in legacy_surface:
                        rep = "grass_block" if y == gy else ("dirt" if y >= gy - 2 else "stone")
                        self.edits[(x, y, z)] = state(rep, **({"snowy": "false"} if rep == "grass_block" else {}))
                        self.features["protected_canopy_legacy_cleaned"] += 1
                    elif nm == FRAME:
                        be = self.view.entities.get((x, y, z))
                        if be and get(get(get(be, "camo", {}), "state", {}), "Name", "") in legacy_surface:
                            new_be = copy.deepcopy(be)
                            new_be["rot_split_line"] = (1, 0)
                            new_be["camo"][1]["state"] = (10, state("grass_block", snowy="false"))
                            self.edits[(x, y, z)] = copy.deepcopy(self.view.block((x, y, z)))
                            self.bes[(x, y, z)] = new_be
                            self.features["protected_canopy_legacy_cleaned"] += 1

        # 2. Clear all legacy above-ground obsidian/sand/soul_sand mounds inside editable
        for x, z in self.editable:
            for y in range(70, 114):
                if self.name((x, y, z)) != "minecraft:air":
                    self.put((x, y, z), state("air"))

        # 3. Collect shared vertices & pin boundary vertices to exact external h16
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))  # NW, SW, SE, NE
        verts: set[tuple[int, int]] = {(x + cdx, z + cdz) for x, z in self.editable for cdx, cdz in corners}

        v_fixed: dict[tuple[int, int], float] = {}
        v_orig: dict[tuple[int, int], float] = {}
        for vx, vz in verts:
            outer_vals = []
            all_vals = []
            for ci, (cdx, cdz) in enumerate(corners):
                cx_i, cz_i = vx - cdx, vz - cdz
                h = self._cell_corner_h16(cx_i, cz_i, ci)
                all_vals.append(h)
                if (cx_i, cz_i) not in self.editable:
                    outer_vals.append(h)
            v_orig[(vx, vz)] = sum(all_vals) / len(all_vals)
            if outer_vals:
                v_fixed[(vx, vz)] = sum(outer_vals) / len(outer_vals)

        free_v = sorted(v for v in verts if v not in v_fixed)

        # Smooth baseline hill surface (erases legacy blocky steps while honoring boundary heights)
        v_base = dict(v_orig)
        for v, h in v_fixed.items():
            v_base[v] = h
        for _ in range(36):
            nxt = dict(v_base)
            for vx, vz in free_v:
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0), (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_base:
                        s_num += w * v_base[nv]
                        s_den += w
                nxt[(vx, vz)] = 0.58 * (s_num / max(s_den, 1e-6)) + 0.42 * v_base[(vx, vz)]
            v_base = nxt

        # Distance from boundary `v_fixed` (up to 12 blocks) for buttery outer apron fade
        v_bdist: dict[tuple[int, int], int] = {v: 0 for v in v_fixed}
        frontier = list(v_fixed.keys())
        while frontier:
            nxt_f = []
            for vx, vz in frontier:
                d = v_bdist[(vx, vz)]
                if d >= 12:
                    continue
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nv = (vx + dx, vz + dz)
                    if nv in verts and nv not in v_bdist:
                        v_bdist[nv] = d + 1
                        nxt_f.append(nv)
            frontier = nxt_f

        # Apply shock-wave deformation faded smoothly to 0 over the outer 6-7 block perimeter belt
        v_target: dict[tuple[int, int], float] = {}
        for v in verts:
            if v in v_fixed:
                v_target[v] = v_fixed[v]
            else:
                bd = v_bdist.get(v, 12)
                fade = min(1.0, max(0.0, (bd - 1.5) / 6.0))
                fade = fade * fade * (3.0 - 2.0 * fade)
                v_target[v] = v_base[v] + 16.0 * self._trampoline_delta(float(v[0]), float(v[1])) * fade

        # Gently level the main bowl's central compression arena (~Y=84.0) so all 3 impact pits sit on a coherent flat basin
        bowl_floor_h16 = 16.0 * 84.5
        for vx, vz in free_v:
            r_m = math.hypot((vx - MAIN_CX) / MAIN_RX, (vz - MAIN_CZ) / MAIN_RZ)
            if r_m < 0.56:
                w = max(0.0, 1.0 - (r_m / 0.56) ** 2.3)
                bd = v_bdist.get((vx, vz), 12)
                bf = min(1.0, max(0.0, (bd - 2.0) / 4.5))
                blend = 0.80 * w * bf
                v_target[(vx, vz)] = v_target[(vx, vz)] * (1.0 - blend) + bowl_floor_h16 * blend

        # Level subtle overlook clearing around (-3930, 2331)
        ov_pts = [v_target[(vx, vz)] for vx in range(-3933, -3926) for vz in range(2328, 2335) if (vx, vz) in v_target]
        overlook_target = round((sum(ov_pts) / max(len(ov_pts), 1)) / 16.0) * 16.0
        for vx, vz in free_v:
            d_ov = math.hypot((vx - (-3930.0)) / 5.2, (vz - 2331.0) / 4.6)
            if d_ov < 1.25:
                w = max(0.0, 1.0 - d_ov / 1.25)
                w = w * w * (3.0 - 2.0 * w)
                v_target[(vx, vz)] = v_target[(vx, vz)] * (1.0 - 0.85 * w) + overlook_target * (0.85 * w)

        # Extra Laplacian smoothing in the outer transition apron (eliminates abrupt steps into green slopes!)
        for _ in range(14):
            nxt = dict(v_target)
            for vx, vz in free_v:
                bd = v_bdist.get((vx, vz), 12)
                alpha = 0.55 if bd <= 6 else 0.30
                s_num, s_den = 0.0, 0.0
                for dx, dz, w in ((1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0), (1, 1, 1.0), (-1, -1, 1.0), (1, -1, 1.0), (-1, 1, 1.0)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        s_num += w * v_target[nv]
                        s_den += w
                nxt[(vx, vz)] = alpha * (s_num / max(s_den, 1e-6)) + (1.0 - alpha) * v_target[(vx, vz)]
            v_target = nxt

        # Clamp max edge jump smoothly (<= 6/16 in outer perimeter belt, <= 8/16 inside rocky walls)
        for _ in range(50):
            changed = False
            for vx, vz in free_v:
                h = v_target[(vx, vz)]
                bd = v_bdist.get((vx, vz), 12)
                max_step = 6.0 if bd <= 5 else 8.0
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nv = (vx + dx, vz + dz)
                    if nv in v_target:
                        nh = v_target[nv]
                        if h > nh + max_step:
                            h = nh + max_step
                            changed = True
                        elif h < nh - max_step:
                            h = nh - max_step
                            changed = True
                v_target[(vx, vz)] = h
            if not changed:
                break

        v_int = {v: int(round(h)) for v, h in v_target.items()}

        # 4. Compute unified, cohesive macro-scale geological map (ZERO 1x1 noise, ZERO half-bowl seam!)
        raw_mat: dict[tuple[int, int], str] = {}
        cell_geom: dict[tuple[int, int], tuple[int, list[int], float]] = {}

        for x, z in sorted(self.editable):
            hs = [v_int[(x + dx, z + dz)] for dx, dz in corners]
            hi_h, lo_h = max(hs), min(hs)
            top_y = (hi_h - 1) // 16
            if lo_h < 16 * top_y:
                err_up = sum(max(0, 16 * top_y - h) for h in hs)
                err_dn = sum(max(0, h - 16 * top_y) for h in hs)
                if err_dn < err_up and top_y > 70:
                    top_y -= 1
                    hs = [min(16 * (top_y + 1), max(16 * top_y, h)) for h in hs]
                else:
                    hs = [max(16 * top_y, min(16 * (top_y + 1), h)) for h in hs]
            offsets = [16 * (top_y + 1) - h for h in hs]
            if all(o == 16 for o in offsets):
                top_y -= 1
                offsets = [0, 0, 0, 0]
            avg_y = sum(hs) / (4.0 * 16.0) - 1.0
            cell_geom[(x, z)] = (top_y, offsets, avg_y)

            dx = (x - MAIN_CX) / MAIN_RX
            dz = (z - MAIN_CZ) / MAIN_RZ
            ang = math.atan2(dz, dx)
            # Soft organic domain warp so geological rings never look like sharp ellipses
            n_warp = macro_noise(x, z, 211) - 0.5
            n_rock = macro_noise(x, z, 107)
            n_vein = macro_noise(x, z, 313)
            r_main = math.hypot(dx, dz) + 0.10 * n_warp
            r_minor = math.hypot((x - MINOR_CX) / MINOR_RX, (z - MINOR_CZ) / MINOR_RZ) + 0.12 * n_warp
            d_fiss = dist_to_segment(x + 0.5, z + 0.5, -3909.0, 2344.0, -3926.0, 2357.0)
            d_kung = math.hypot((x - (-3881.0)) / 4.8, (z - 2323.5) / 6.0)

            # Unified distance to the combined rocky anomaly core (seamless across both bowls & saddle!)
            r_core = min(r_main, r_minor)

            # Check focal dark impact pits directly underneath the 4 vertically-launched slabs
            in_focal_pit = any(math.hypot(x + 0.5 - fx, z + 0.5 - fz) < rad * 0.92 for fx, fz, rad, _ in FOCAL_PITS)

            # Crisp radiating dark obsidian compression cracks inside bowl floor & fissure
            crack_hit = False
            if r_main < 0.46:
                for ca in (-2.55, -1.20, 0.15, 1.30, 2.35):
                    wiggle = 0.20 * math.sin(r_main * 8.5 + ca * 2.0)
                    da = math.atan2(math.sin(ang - ca - wiggle), math.cos(ang - ca - wiggle))
                    if abs(da) * max(r_main, 0.08) < 0.024:
                        crack_hit = True
                        break
            if r_minor < 0.48 and d_fiss < 1.05:
                crack_hit = True

            # Winding organic S-curved hunter footpath & overlook clearing
            d_trail = winding_footpath_dist(x + 0.5, z + 0.5)
            trail_w = 1.45 + 0.55 * (n_vein - 0.5)
            d_camp = math.hypot((x - (-3930.0)) / 4.2, (z - 2331.0) / 3.6) + 0.15 * n_warp

            if crack_hit:
                mat = "obsidian"
            elif in_focal_pit:
                # Dark scorched/compressed focal target rock -> high contrast beneath light gray hovering slabs!
                mat = "andesite"
            elif d_kung < 0.92:
                # Displaced scree & crushed rock bed around overturned kung trailer
                mat = "gravel" if n_rock < 0.55 else "andesite"
            elif r_core < 0.88 or d_fiss < 2.6:
                # UNIFIED ROCK AMPHITHEATER PALETTE across BOTH halves (NO avg_y seam, NO 1x1 noise!):
                # Broad cohesive patches (6-14 blocks) of calm `stone` & dark `andesite`, plus coherent `cobblestone` veins
                if n_rock < 0.43:
                    mat = "stone"
                elif n_rock < 0.72:
                    mat = "andesite"
                else:
                    mat = "cobblestone"
            elif r_core < 1.06 or d_fiss < 4.2:
                # Outer scree & gravel transition belt (width ~3 blocks)
                if n_vein < 0.52:
                    mat = "gravel"
                elif n_rock < 0.50:
                    mat = "andesite"
                else:
                    mat = "coarse_dirt"
            elif d_camp < 1.0 or d_trail < trail_w:
                # Organic winding footpath & hunter overlook (broad natural patches, never straight stripe)
                mat = "coarse_dirt" if n_rock < 0.58 else ("podzol" if n_vein < 0.55 else "gravel")
            elif r_core < 1.24:
                # Soft soil/turf outer apron belt (width ~3 blocks) fading organically into green slopes!
                if n_rock < 0.42:
                    mat = "coarse_dirt"
                elif n_rock < 0.66:
                    mat = "podzol"
                else:
                    mat = "grass_block"
            else:
                mat = "grass_block"
            raw_mat[(x, z)] = mat

        # Multi-pass macro speckle cleaner (eliminates 100% of 1x1 / 2x2 visual noise while preserving crisp obsidian cracks!)
        clean_mat = dict(raw_mat)
        # Pass 1: 5x5 neighborhood smoothing for non-obsidian, non-trail rock/soil patches -> guaranteed 4-8+ block clusters!
        nxt_mat = dict(clean_mat)
        for (x, z), m in clean_mat.items():
            if m == "obsidian":
                continue
            nbs5 = [
                clean_mat.get((x + dx, z + dz), "grass_block")
                for dx in range(-2, 3)
                for dz in range(-2, 3)
                if (dx or dz) and clean_mat.get((x + dx, z + dz)) != "obsidian"
            ]
            if nbs5:
                same = sum(1 for nm in nbs5 if nm == m)
                if same <= 7:
                    nxt_mat[(x, z)] = Counter(nbs5).most_common(1)[0][0]
        clean_mat = nxt_mat

        # Passes 2-4: 3x3 majority polish for razor-clean cluster edges
        for _ in range(3):
            nxt_mat = dict(clean_mat)
            for (x, z), m in clean_mat.items():
                if m == "obsidian":
                    continue
                nbs = [
                    clean_mat.get((x + dx, z + dz), "grass_block")
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if (dx or dz) and clean_mat.get((x + dx, z + dz)) != "obsidian"
                ]
                if nbs:
                    same = sum(1 for nm in nbs if nm == m)
                    if same <= 3:
                        nxt_mat[(x, z)] = Counter(nbs).most_common(1)[0][0]
            clean_mat = nxt_mat

        # Emit single-layer watertight FramedBlocks terrain + solid bedrock/subsoil underneath
        for x, z in sorted(self.editable):
            top_y, offsets, _ = cell_geom[(x, z)]
            mat = clean_mat[(x, z)]
            sub_top = "stone" if mat in ("andesite", "stone", "cobblestone", "obsidian") else "dirt"
            for fy in range(70, top_y):
                self.put((x, fy, z), state("stone" if fy < top_y - 2 else sub_top))
            self.emit_framed(x, top_y, z, offsets, mat)
            self.final_y[(x, z)] = top_y
            self.final_h16[(x, z)] = 16.0 * (top_y + 1) - sum(offsets) / 4.0
            self.features["terrain_cells"] += 1
            if mat == "obsidian":
                self.features["obsidian_crack_cells"] += 1

        self.features["amphitheater_sculpted"] = 1

    # ------------------------------------------------------------------
    # PHASE 2: THIN POLYGONAL VERTICALLY-LAUNCHED SLABS (ZERO CROSS SHAPES!)
    # ------------------------------------------------------------------
    def build_vertical_launch_slabs(self):
        """Place 4 thin (0.5-1.0 block) asymmetric polygonal stone/concrete slabs frozen strictly vertically
        above the 4 dark compression pits (+4m, +7m, +10m in main bowl; +5m in SW lens).

        Light concrete/diorite/gray_wool top tone creates immediate visual contrast against the dark
        andesite+obsidian impact pits underneath. Each slab is 100% 6-connected with 1-2 protruding
        rebar rods (`iron_bars`) along a fractured edge — zero cross shapes, zero detached fragments!
        """
        # Each slab: (cx, cz, lift, core_full_cells, thin_rim_cells, rebar_specs)
        # core_full_cells: (dx, dz, mat) full 1-block fractured concrete/stone center (small, asymmetric)
        # thin_rim_cells: (dx, dz, slab_mat, slab_type) thin 0.5-block beveled plate perimeter
        # rebar_specs: (dx, dz, connect_dir) horizontal iron_bars sticking straight out of a slab edge (6-connected!)
        slabs = [
            # 1. Lower slab (+4m) over (-3901, 2325): 4x3 chamfered rectangle (missing NW & SE corners)
            (
                -3901, 2325, 4,
                [(0, 0, "polished_diorite"), (1, 0, "gray_wool"), (0, 1, "quartz_block")],
                [
                    (-1, 0, "smooth_stone_slab", "top"),
                    (-1, 1, "smooth_stone_slab", "top"),
                    (1, 1, "stone_brick_slab", "top"),
                    (2, 0, "smooth_stone_slab", "top"),
                    (0, -1, "smooth_stone_slab", "top"),
                    (1, -1, "andesite_slab", "top"),
                ],
                [(2, 1, "west"), (-1, -1, "south")],
            ),
            # 2. Mid slab (+7m) over (-3891, 2322): 4x3 asymmetric fractured concrete slab
            (
                -3891, 2322, 7,
                [(-1, 0, "gray_wool"), (0, 0, "polished_diorite"), (0, 1, "quartz_block"), (1, 0, "gray_wool")],
                [
                    (-2, 0, "smooth_stone_slab", "top"),
                    (-1, -1, "smooth_stone_slab", "top"),
                    (0, -1, "stone_brick_slab", "top"),
                    (1, -1, "smooth_stone_slab", "top"),
                    (-1, 1, "andesite_slab", "top"),
                    (1, 1, "smooth_stone_slab", "top"),
                    (2, 0, "stone_brick_slab", "top"),
                ],
                [(2, 1, "north"), (-2, -1, "south")],
            ),
            # 3. High central slab (+10m) over (-3896, 2318): 5x4 dramatic cracked concrete cap slab
            (
                -3896, 2318, 10,
                [
                    (-1, 0, "polished_diorite"), (0, 0, "quartz_block"), (1, 0, "polished_diorite"),
                    (0, 1, "gray_wool"), (1, 1, "chiseled_quartz_block"),
                ],
                [
                    (-2, 0, "smooth_stone_slab", "top"),
                    (-2, 1, "stone_brick_slab", "top"),
                    (-1, 1, "smooth_stone_slab", "top"),
                    (-1, -1, "smooth_stone_slab", "top"),
                    (0, -1, "smooth_stone_slab", "top"),
                    (1, -1, "stone_brick_slab", "top"),
                    (2, -1, "andesite_slab", "top"),
                    (2, 0, "smooth_stone_slab", "top"),
                    (2, 1, "smooth_stone_slab", "top"),
                    (0, 2, "andesite_slab", "top"),
                    (1, 2, "smooth_stone_slab", "top"),
                ],
                [(3, 0, "west"), (-1, 2, "east")],
            ),
            # 4. SW Minor lens slab (+5m) over (-3921, 2354): compact 3x3 chamfered hexagonal stone/concrete plate
            (
                -3921, 2354, 5,
                [(0, 0, "polished_diorite"), (1, 0, "gray_wool")],
                [
                    (-1, 0, "smooth_stone_slab", "top"),
                    (-1, 1, "stone_brick_slab", "top"),
                    (0, 1, "smooth_stone_slab", "top"),
                    (1, 1, "andesite_slab", "top"),
                    (0, -1, "smooth_stone_slab", "top"),
                    (1, -1, "smooth_stone_slab", "top"),
                ],
                [(2, 0, "west")],
            ),
        ]

        for scx, scz, lift, core_cells, rim_cells, rebar_specs in slabs:
            if (scx, scz) not in self.final_y:
                continue
            cy = self.final_y[(scx, scz)] + lift
            group: set[tuple[int, int, int]] = set()

            for dx, dz, mat in core_cells:
                qx, qz = scx + dx, scz + dz
                if (qx, qz) in self.protected_cols:
                    continue
                self.put((qx, cy, qz), state(mat))
                group.add((qx, cy, qz))

            for dx, dz, smat, stype in rim_cells:
                qx, qz = scx + dx, scz + dz
                if (qx, qz) in self.protected_cols:
                    continue
                self.put((qx, cy, qz), state(smat, type=stype, waterlogged="false"))
                group.add((qx, cy, qz))

            for dx, dz, cdir in rebar_specs:
                qx, qz = scx + dx, scz + dz
                if (qx, qz) in self.protected_cols:
                    continue
                props = {"north": "false", "south": "false", "east": "false", "west": "false", "waterlogged": "false"}
                props[cdir] = "true"
                self.put((qx, cy, qz), state("iron_bars", **props))
                group.add((qx, cy, qz))

            self.slab_groups.append(group)
            self.features["vertical_launch_slabs"] += 1

    # ------------------------------------------------------------------
    # PHASE 3: LOW-PROFILE TILTED ROCK PLATES INSIDE THE ROCKY RIM
    # ------------------------------------------------------------------
    def place_tilted_rock_plate(self, cx: int, cz: int, dir_x: float, dir_z: float, radius: float, peak_blocks: float, seed: int) -> bool:
        """Seamless single-layer FramedBlocks granite plate rising organically from the inner rocky rim
        (zero boxy pedestals on grass, 0/16 feathered perimeter, <= 1 FramedBlock per column).
        """
        mag = max(math.hypot(dir_x, dir_z), 1e-6)
        ux, uz = dir_x / mag, dir_z / mag
        r_int = int(math.ceil(radius)) + 1
        fp: list[tuple[int, int]] = []
        ys: list[int] = []
        for dx in range(-r_int, r_int + 1):
            for dz in range(-r_int, r_int + 1):
                qx, qz = cx + dx, cz + dz
                proj = dx * ux + dz * uz
                perp = -dx * uz + dz * ux
                if math.hypot(proj / radius, perp / (radius * 1.15)) > 1.05:
                    continue
                if (qx, qz) not in self.final_y or (qx, qz) in self.protected_cols or (qx, qz) in self.struct_cols:
                    return False
                fp.append((qx, qz))
                ys.append(self.final_y[(qx, qz)])
        if len(fp) < 8 or max(ys) - min(ys) > 1:
            return False

        fp_set = set(fp)
        base_y = max(ys)
        min_y = min(ys)
        corners = ((0, 0), (0, 1), (1, 1), (1, 0))
        verts = {(qx + cdx, qz + cdz) for qx, qz in fp_set for cdx, cdz in corners}

        # Cap peak at <= 16/16 (strictly single smooth wedge tier rising cleanly from 0/16 perimeter!)
        v_h16: dict[tuple[int, int], int] = {}
        cx_f, cz_f = cx + 0.5, cz + 0.5
        for vx, vz in verts:
            if not all((vx - cdx, vz - cdz) in fp_set for cdx, cdz in corners):
                v_h16[(vx, vz)] = 0
                continue
            dx_f, dz_f = vx - cx_f, vz - cz_f
            proj = (dx_f * ux + dz_f * uz) / radius
            perp = abs(-dx_f * uz + dz_f * ux) / (radius * 1.10)
            tilt = max(0.0, min(1.0, (proj + 0.80) / 1.60))
            envelope = max(0.0, 1.0 - perp * perp)
            jitter = 0.90 + 0.20 * det_hash(vx, vz, seed)
            h16 = int(round(16.0 * min(1.0, peak_blocks) * (0.25 + 0.75 * tilt) * envelope * jitter))
            v_h16[(vx, vz)] = max(0, min(16, h16))

        mat = "andesite" if seed % 2 == 0 else "stone"
        for qx, qz in sorted(fp_set):
            hs = [v_h16[(qx + cdx, qz + cdz)] for cdx, cdz in corners]
            if max(hs) == 0:
                continue
            for cy in range(base_y + 1, base_y + 4):
                self.put((qx, cy, qz), state("air"))
            for fy in range(min_y - 1, base_y + 1):
                self.put((qx, fy, qz), state(mat))
            self.emit_framed(qx, base_y + 1, qz, [16 - h for h in hs], mat)
            self.final_y[(qx, qz)] = base_y + 1
            self.struct_cols.add((qx, qz))
        self.features["tilted_rock_plates"] += 1
        return True

    def build_tilted_rock_plates(self):
        # 6 sculpted low-profile granite ledges nestled strictly INSIDE the rocky inner rim (r ~ 0.72..0.86)
        plates = [
            (-3909, 2317, -0.9, -0.4, 2.2, 0.95, 101),  # West-NW inner rock lip
            (-3902, 2311, -0.3, -1.0, 2.3, 0.98, 102),  # North inner rock lip
            (-3887, 2313, 0.8, -0.7, 2.2, 0.92, 103),   # NE inner rock lip
            (-3884, 2331, 0.8, 0.6, 2.1, 0.90, 104),    # SE inner rock lip
            (-3907, 2331, -0.7, 0.7, 2.1, 0.92, 105),   # SW inner lip toward saddle
            (-3927, 2353, -1.0, 0.2, 2.0, 0.88, 106),   # West rock lip of SW minor lens
        ]
        for cx, cz, dx, dz, rad, pk, seed in plates:
            self.place_tilted_rock_plate(cx, cz, dx, dz, rad, pk, seed)

    # ------------------------------------------------------------------
    # PHASE 4: 100% 6-CONNECTED SNAPPED SOVIET GEODESIC / RELAY MAST
    # ------------------------------------------------------------------
    def _put_mast(self, pos: tuple[int, int, int], blk: dict, *, is_root: bool = False):
        self.put(pos, blk)
        self.mast_blocks.add(pos)
        if is_root:
            self.mast_roots.add(pos)
        self.struct_cols.add((pos[0], pos[2]))

    def build_snapped_relay_mast(self):
        """Fully 6-connected snapped Soviet steel-lattice relay mast on the high southern peak (-3904, 2346).

        Every single block of the concrete base, damaged junction box, lower standing tower, sheared
        buckling joint, and north-cantilevered broken upper truss connects face-to-face (6-connected)
        back to the foundation — ZERO detached iron bars or floating diagonal fragments!
        """
        mx, mz = -3904, 2346
        ys = []
        for x in range(mx - 3, mx + 4):
            for z in range(mz - 3, mz + 4):
                if (x, z) not in self.final_y or (x, z) in self.protected_cols:
                    return
                ys.append(self.final_y[(x, z)])
        base_y = max(ys) - 1  # Anchor cleanly into peak (~Y=96)

        # 1. Cracked concrete foundation pad (5x5 centered at mx, mz) sunk solidly into peak rock
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                qx, qz = mx + dx, mz + dz
                for fy in range(base_y - 3, base_y + 1):
                    mat = "stone" if fy < base_y else ("magenta_wool" if abs(dx) == 2 or abs(dz) == 2 else "gray_wool")
                    if fy == base_y and (dx, dz) in ((-2, -2), (2, -1)):
                        mat = "chiseled_stone_bricks"
                    self.put((qx, fy, qz), state(mat))
                    if fy == base_y:
                        self.mast_blocks.add((qx, fy, qz))
                        self.mast_roots.add((qx, fy, qz))
                for cy in range(base_y + 1, base_y + 11):
                    self.put((qx, cy, qz), state("air"))
                self.final_y[(qx, qz)] = base_y
                self.struct_cols.add((qx, qz))

        # Concrete foundation corner piers (Y = base_y + 1)
        for dx in (-1, 1):
            for dz in (-1, 1):
                self._put_mast((mx + dx, base_y + 1, mz + dz), state("chiseled_stone_bricks"))

        # 2. Damaged concrete junction shelter attached cleanly to east side of foundation (mx+2..mx+3, mz+1)
        for dx in (2, 3):
            for dz in (0, 1):
                qx, qz = mx + dx, mz + dz
                if (qx, qz) in self.protected_cols:
                    continue
                for fy in range(base_y - 3, base_y + 1):
                    self.put((qx, fy, qz), state("stone"))
                self.final_y[(qx, qz)] = base_y
                self.struct_cols.add((qx, qz))
                self.mast_blocks.add((qx, base_y, qz))
                self.mast_roots.add((qx, base_y, qz))

        self._put_mast((mx + 2, base_y + 1, mz + 1), state("gray_wool"))
        self._put_mast((mx + 2, base_y + 2, mz + 1), state("cyan_terracotta"))
        self._put_mast((mx + 3, base_y + 1, mz + 1), state("light_gray_glazed_terracotta", facing="north"))
        self._put_mast((mx + 3, base_y + 2, mz + 1), state("gray_wool"))
        self._put_mast((mx + 2, base_y + 3, mz + 1), state("stone_brick_slab", type="bottom", waterlogged="false"))
        self._put_mast((mx + 3, base_y + 3, mz + 1), state("stone_brick_slab", type="bottom", waterlogged="false"))

        # Continuous grounded `raidpack:bunker_cable` rising along the solid west side of shelter -> crossing to mast leg!
        self._put_mast((mx + 2, base_y + 1, mz), state("raidpack:bunker_cable", axis="y", mount="wall_south"))
        self._put_mast((mx + 2, base_y + 2, mz), state("raidpack:bunker_cable", axis="y", mount="wall_south"))
        # Solid steel cable bridge connecting shelter wall (mx+2, base_y+2, mz+1) to SE tower leg (mx+1, base_y+2, mz+1)
        self._put_mast((mx + 1, base_y + 2, mz), state("raidpack:bunker_cable", axis="y", mount="wall_south"))

        # 3. Standing lower lattice tower (3x3 footprint: mx-1..mx+1, mz-1..mz+1, Y = base_y+2..base_y+5)
        for dy in range(2, 6):
            y = base_y + dy
            for dx in (-1, 1):
                for dz in (-1, 1):
                    leg_mat = "black_concrete" if dy in (2, 5) else "nether_bricks"
                    self._put_mast((mx + dx, y, mz + dz), state(leg_mat))
            # Continuous horizontal lattice cross-bars at every level (all connected to both corner legs!)
            if dy in (2, 4, 5):
                self._put_mast((mx, y, mz - 1), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
                self._put_mast((mx, y, mz + 1), state("iron_bars", east="true", west="true", north="false", south="false", waterlogged="false"))
                self._put_mast((mx - 1, y, mz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
                self._put_mast((mx + 1, y, mz), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
            elif dy == 3:
                # Central steel conduit riser + connected cross-braces
                self._put_mast((mx, y, mz), state("cyan_terracotta"))
                self._put_mast((mx, y, mz + 1), state("cyan_terracotta"))
                self._put_mast((mx + 1, y, mz), state("raidpack:bunker_cable", axis="y", mount="wall_west"))
                self._put_mast((mx - 1, y, mz), state("iron_bars", north="true", south="true", east="true", west="false", waterlogged="false"))

        # 4. Sheared buckling hinge at top of standing tower (Y = base_y + 5..6, Z = mz-1..mz)
        self._put_mast((mx, base_y + 5, mz - 1), state("nether_bricks"))
        self._put_mast((mx, base_y + 5, mz), state("black_concrete"))
        self._put_mast((mx, base_y + 6, mz - 1), state("black_concrete"))
        self._put_mast((mx - 1, base_y + 6, mz - 1), state("nether_bricks"))
        self._put_mast((mx + 1, base_y + 6, mz - 1), state("nether_bricks"))

        # 5. Strictly 6-connected snapped upper truss leaning NORTH (-Z) over the cliff toward the bowl!
        # Every vertical drop uses an explicit L-corner (same qz vertical step -> then horizontal advance)
        # so ZERO blocks ever touch only diagonally or float with air gaps!
        spine_path = [
            # (dz, dy, mat) — consecutive points differ by Manhattan distance 1!
            (-2, 6, "nether_bricks"),
            (-3, 6, "black_concrete"),
            (-3, 5, "nether_bricks"),  # L-bend downward at dz=-3 (6-connected!)
            (-4, 5, "nether_bricks"),
            (-5, 5, "black_concrete"),
            (-5, 4, "nether_bricks"),  # L-bend downward at dz=-5 (6-connected!)
            (-6, 4, "nether_bricks"),
            (-7, 4, "black_concrete"),
        ]
        spine_set = {(mx, base_y + dy, mz + dz) for dz, dy, _ in spine_path}
        for dz, dy, mat in spine_path:
            qz = mz + dz
            qy = base_y + dy
            if (mx, qz) in self.protected_cols:
                break
            self._put_mast((mx, qy, qz), state(mat))

        # Attach continuous 6-connected steel lattice side rails & antenna crossbars directly onto spine blocks
        for dz, dy, _ in spine_path:
            qz = mz + dz
            qy = base_y + dy
            if (mx, qy, qz) not in self.mast_blocks:
                continue
            # Side lattice bars only at horizontal segments, explicitly connected INWARD to the solid spine
            if (mx - 1, qz) not in self.protected_cols:
                n_conn = "true" if (mx - 1, qy, qz - 1) in self.mast_blocks or (mx, qy, qz - 1) in spine_set else "false"
                s_conn = "true" if (mx - 1, qy, qz + 1) in self.mast_blocks or (mx, qy, qz + 1) in spine_set else "false"
                self._put_mast((mx - 1, qy, qz), state("iron_bars", east="true", west="false", north=n_conn, south=s_conn, waterlogged="false"))
            if (mx + 1, qz) not in self.protected_cols:
                n_conn = "true" if (mx + 1, qy, qz - 1) in self.mast_blocks or (mx, qy, qz - 1) in spine_set else "false"
                s_conn = "true" if (mx + 1, qy, qz + 1) in self.mast_blocks or (mx, qy, qz + 1) in spine_set else "false"
                self._put_mast((mx + 1, qy, qz), state("iron_bars", west="true", east="false", north=n_conn, south=s_conn, waterlogged="false"))

        # Two clean 6-connected radio antenna cross-bars attached directly to side rails at dz=-4 and dz=-7
        for dz, dy in ((-4, 5), (-7, 4)):
            qz = mz + dz
            qy = base_y + dy
            for side, inward in ((-2, "east"), (2, "west")):
                if (mx + side, qz) not in self.protected_cols:
                    props = {"north": "false", "south": "false", "east": "false", "west": "false", "waterlogged": "false"}
                    props[inward] = "true"
                    self._put_mast((mx + side, qy, qz), state("iron_bars", **props))

        # Continuous ceiling-mounted `raidpack:bunker_cable` directly underneath the solid spine blocks (dz=-2..-3)
        self._put_mast((mx, base_y + 5, mz - 2), state("raidpack:bunker_cable", axis="z", mount="ceiling"))
        self._put_mast((mx, base_y + 4, mz - 4), state("raidpack:bunker_cable", axis="z", mount="ceiling"))

        self.features["snapped_relay_mast"] += 1

    # ------------------------------------------------------------------
    # PHASE 5: OVERTURNED SOVIET UTILITY KUNG TRAILER IN SCULPTED LANDING POCKET
    # ------------------------------------------------------------------
    def build_overturned_kung(self):
        """Overturned blue-gray Soviet field trailer (kung) embedded into a sculpted scree pocket on the east rim.

        Sits cleanly in the carved landing dish (-3882..-3880, Z=2321..2326) with a pushed gravel/rock
        scree apron around its base so it reads as physically slammed onto the slope rather than pasted on.
        """
        kx0, kz0 = -3882, 2321  # 3 wide (X), 6 long (Z)
        ys = []
        for dx in range(3):
            for dz in range(6):
                c = (kx0 + dx, kz0 + dz)
                if c not in self.final_y or c in self.protected_cols or c in self.struct_cols:
                    return
                ys.append(self.final_y[c])
        # Embed hull bottom 1 block into the pocket floor so it looks genuinely impacted into the slope
        yb = int(round(sum(ys) / len(ys)))

        # Prepare recessed gravel/andesite impact bed + smooth scree collar around the hull
        for dx in range(-1, 4):
            for dz in range(-1, 7):
                qx, qz = kx0 + dx, kz0 + dz
                if (qx, qz) in self.protected_cols or (qx, qz) not in self.editable:
                    continue
                is_pad = (0 <= dx <= 2 and 0 <= dz <= 5)
                if is_pad:
                    for fy in range(yb - 4, yb + 1):
                        self.put((qx, fy, qz), state("andesite" if fy < yb else "gravel"))
                    for cy in range(yb + 1, yb + 6):
                        self.put((qx, cy, qz), state("air"))
                    self.final_y[(qx, qz)] = yb
                    self.struct_cols.add((qx, qz))
                else:
                    # Smooth scree collar around hull edges (coherent gravel scree, zero 1x1 checkerboard!)
                    gy = self.final_y.get((qx, qz), yb)
                    if abs(gy - yb) <= 1 and self.name((qx, gy, qz)) == FRAME:
                        be = self.bes.get((qx, gy, qz))
                        if be:
                            new_be = copy.deepcopy(be)
                            new_be["camo"][1]["state"] = (10, state("gravel" if dx <= 1 else "andesite"))
                            self.bes[(qx, gy, qz)] = new_be

        # Overturned body on its side:
        #   dx=0 (west undercarriage facing bowl): black steel chassis, twin axles (`andesite_wall`), dual tires (`black_concrete`)
        #   dx=1..2 (body shell): weathered blue-gray painted steel (`cyan_wool`), rusted roof/trim (`nether_bricks`, `cyan_terracotta`)
        for dz in range(6):
            z = kz0 + dz
            # Undercarriage & dual-wheel hubs facing west into the bowl (dx=0)
            if dz in (1, 4):
                self.put((kx0, yb + 1, z), state("black_concrete"))
                self.put((kx0, yb + 2, z), state("black_concrete"))
            elif dz in (2, 3):
                self.put((kx0, yb + 1, z), state("cyan_terracotta"))
                self.put((kx0, yb + 2, z), state("nether_bricks"))
            else:
                self.put((kx0, yb + 1, z), state("nether_bricks"))
                self.put((kx0, yb + 2, z), state("iron_bars", north="true", south="true", east="true", west="false", waterlogged="false"))

            # Main body (dx=1, 2)
            for dx in (1, 2):
                x = kx0 + dx
                is_end = dz in (0, 5)
                if is_end:
                    # Rear open/smashed bulkhead at dz=5, solid front bulkhead at dz=0
                    if dz == 5 and dx == 2:
                        self.put((x, yb + 1, z), state("cyan_terracotta"))
                        self.put((x, yb + 2, z), state("iron_bars", west="true", north="true", south="false", east="false", waterlogged="false"))
                    else:
                        self.put((x, yb + 1, z), state("cyan_terracotta"))
                        self.put((x, yb + 2, z), state("nether_bricks" if dx == 1 else "cyan_wool"))
                else:
                    # Cohesive peeling blue-gray metal sides with rusted lower seam (no speckled noise!)
                    wall_mat = "nether_bricks" if dz == 1 and dx == 1 else "cyan_wool"
                    self.put((x, yb + 1, z), state(wall_mat))
                    if dx == 2 and dz in (2, 3):
                        self.put((x, yb + 2, z), state("glass_pane", north="true", south="true", east="false", west="false", waterlogged="false"))
                    else:
                        self.put((x, yb + 2, z), state("cyan_wool" if dx == 2 else "cyan_terracotta"))

                # Detailed arched/ribbed roof side on top (yb + 3)
                if dz in (0, 2, 4, 5):
                    self.put((x, yb + 3, z), state("stone_brick_slab" if dx == 1 else "andesite_slab", type="bottom", waterlogged="false"))
                else:
                    self.put((x, yb + 3, z), state("cobblestone_slab", type="bottom", waterlogged="false"))

        # Bent tow-bar & hitch triangle at kz0 + 6 grounded on gravel
        if (kx0 + 1, kz0 + 6) in self.final_y and (kx0 + 1, kz0 + 6) not in self.protected_cols:
            ty = self.final_y[(kx0 + 1, kz0 + 6)]
            self.put((kx0 + 1, ty, kz0 + 6), state("gravel"))
            self.put((kx0 + 1, ty + 1, kz0 + 6), state("iron_bars", north="true", south="true", east="false", west="false", waterlogged="false"))
            self.struct_cols.add((kx0 + 1, kz0 + 6))

        self.features["overturned_kung"] += 1

    # ------------------------------------------------------------------
    # PHASE 6: OUTWARD-BLOWN DEAD SPRUCES (100% `minecraft:spruce_wood`)
    # ------------------------------------------------------------------
    def build_dead_spruces(self):
        """4 snapped dead spruce snags + 4 radially outward-fallen spruce trunks (100% minecraft:spruce_wood)."""
        snags = [
            (-3919, 2305, 4),
            (-3891, 2300, 3),
            (-3874, 2335, 4),
            (-3933, 2345, 3),
            (-3904, 2360, 4),
        ]
        for sx, sz, h in snags:
            if (sx, sz) not in self.final_y or (sx, sz) in self.protected_cols or (sx, sz) in self.struct_cols:
                continue
            y0 = self.final_y[(sx, sz)]
            self.put((sx, y0, sz), state("coarse_dirt"))
            vx, vz = sx - MAIN_CX, sz - MAIN_CZ
            mag = max(math.hypot(vx, vz), 1.0)
            ux, uz = vx / mag, vz / mag
            cx_i, cz_i = sx, sz
            for dy in range(1, h + 1):
                if dy == 3:
                    nx = cx_i + (1 if ux > 0.45 else (-1 if ux < -0.45 else 0))
                    nz = cz_i + (1 if uz > 0.45 else (-1 if uz < -0.45 else 0))
                    # Keep 6-connected bend: place transition block before shifting sideways
                    if (nx != cx_i or nz != cz_i) and (nx, nz) not in self.protected_cols:
                        self.put((cx_i, y0 + dy, cz_i), state("spruce_wood", axis="y"))
                        cx_i, cz_i = nx, nz
                if (cx_i, cz_i) in self.protected_cols:
                    break
                self.put((cx_i, y0 + dy, cz_i), state("spruce_wood", axis="y"))
                self.struct_cols.add((cx_i, cz_i))
            bx = cx_i + (1 if ux > 0.35 else (-1 if ux < -0.35 else 0))
            bz = cz_i + (1 if uz > 0.35 else (-1 if uz < -0.35 else 0))
            if (bx, bz) not in self.protected_cols and (bx != cx_i or bz != cz_i):
                # Keep 6-connected: shift along dominant axis only
                if abs(ux) >= abs(uz):
                    bz = cz_i
                else:
                    bx = cx_i
                self.put((bx, y0 + h, bz), state("spruce_wood", axis="x" if bx != cx_i else "z"))
            self.features["dead_spruce_snags"] += 1

        fallen = [
            (-3925, 2314, "x", 4),
            (-3900, 2297, "z", 4),
            (-3877, 2320, "z", 4),
            (-3928, 2362, "x", 4),
        ]
        for fx, fz, axis, length in fallen:
            cols = [(fx + (i if axis == "x" else 0), fz + (i if axis == "z" else 0)) for i in range(length)]
            if any(c not in self.final_y or c in self.protected_cols or c in self.struct_cols for c in cols):
                continue
            ys = [self.final_y[c] for c in cols]
            if max(ys) - min(ys) > 2:
                continue
            ly = max(ys) + 1
            for cx_i, cz_i in cols:
                for fy in range(self.final_y[(cx_i, cz_i)], ly):
                    self.put((cx_i, fy, cz_i), state("coarse_dirt"))
                self.put((cx_i, ly, cz_i), state("spruce_wood", axis=axis))
                self.final_y[(cx_i, cz_i)] = ly - 1
                self.struct_cols.add((cx_i, cz_i))
            self.features["fallen_spruce_trunks"] += 1

    # ------------------------------------------------------------------
    # PHASE 7: WESTERN HUNTER OVERLOOK & VERIFIED ZCRAFT PROPS (FULL COLLISION_PROXY)
    # ------------------------------------------------------------------
    def place_zcraft_prop(
        self,
        pid: str,
        x: int,
        z: int,
        facing: str = "north",
        *,
        pad_mat: str = "coarse_dirt",
        site: str = "",
        role: str = "",
    ) -> bool:
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape key: {sk}"
        shape = self.shapes[sk]
        cells = {unpacked_position(k) for k in shape["shapes"]} | {(0, 0, 0)}

        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0} or {(x, z)}

        ys = []
        for qx, qz in base_cols:
            if (qx, qz) not in self.final_y or (qx, qz) in self.protected_cols or (qx, qz) in self.struct_cols or (qx, qz) in self.prop_cols:
                self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"blocked_col:{(qx, qz)}"})
                return False
            ys.append(self.final_y[(qx, qz)])

        if max(ys) - min(ys) > 1:
            self.skipped_props.append({"id": pid, "pos": [x, z], "reason": f"slope_too_steep:{min(ys)}..{max(ys)}"})
            return False

        pad_y = max(ys)
        anchor = (x, pad_y + 1, z)

        for dx, dy, dz in cells:
            if dy < 0:
                continue
            q = (anchor[0] + dx, anchor[1] + dy, anchor[2] + dz)
            if not (X0 <= q[0] <= X1 and Z0 <= q[2] <= Z1):
                self.skipped_props.append({"id": pid, "pos": list(anchor), "reason": f"oob:{q}"})
                return False
            if (q[0], q[2]) in self.protected_cols:
                self.skipped_props.append({"id": pid, "pos": list(anchor), "reason": f"protected:{q}"})
                return False
            if self.name(q) not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": list(anchor), "reason": f"occupied:{q}:{self.name(q)}"})
                return False

        for qx, qz in base_cols:
            old_y = self.final_y[(qx, qz)]
            for fy in range(min(old_y, pad_y), pad_y + 1):
                self.put((qx, fy, qz), state(pad_mat if fy == pad_y else "dirt"))
            self.final_y[(qx, qz)] = pad_y
            self.prop_cols.add((qx, qz))

        proxy_count = 0
        for dx, dy, dz in sorted(cells):
            if dy < 0:
                continue
            q = (anchor[0] + dx, anchor[1] + dy, anchor[2] + dz)
            if q == anchor:
                self.put(q, state(f"zcraft_decorations:{pid}", facing=facing))
            else:
                be = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(anchor)),
                    "BlockName": (8, pid),
                    "Facing": (1, DIRECTION[facing]),
                }
                self.put(q, state("zcraft_decorations:collision_proxy"), be)
                proxy_count += 1

        self.prop_log.append({
            "id": pid,
            "pos": list(anchor),
            "facing": facing,
            "site": site,
            "role": role,
            "proxy_cells": proxy_count,
        })
        self.features["zcraft_props"] += 1
        self.features["zcraft_proxies"] += proxy_count
        return True

    def build_overlook_and_props(self):
        # 1. Organic western hunter overlook clearing (-3930, 2331)
        camp_ys = [
            self.final_y[(x, z)]
            for x in range(-3933, -3926)
            for z in range(2328, 2335)
            if (x, z) in self.final_y and (x, z) not in self.protected_cols
        ]
        camp_y = int(round(sum(camp_ys) / max(len(camp_ys), 1)))
        for x in range(-3934, -3925):
            for z in range(2327, 2336):
                if (x, z) in self.protected_cols or (x, z) not in self.editable:
                    continue
                d = math.hypot((x - (-3930.0)) / 4.2, (z - 2331.0) / 3.8)
                if d > 1.05:
                    continue
                for fy in range(camp_y - 3, camp_y):
                    self.put((x, fy, z), state("dirt"))
                mat = "coarse_dirt" if d < 0.72 else ("podzol" if d < 0.90 else "gravel")
                self.put((x, camp_y, z), state(mat))
                for cy in range(camp_y + 1, camp_y + 6):
                    self.put((x, cy, z), state("air"))
                self.final_y[(x, z)] = camp_y

        # Low sandbag windbreak facing east toward the bowl (minecraft:sponge = Soviet woven sandbags)
        for sz in (2329, 2330, 2331):
            if (-3927, sz) not in self.protected_cols:
                self.put((-3927, camp_y + 1, sz), state("sponge"))
                self.struct_cols.add((-3927, sz))

        # 2. Curated ZCraft props (verified IDs, full collision_proxy, grounded pads; SW rim barrel grouped with debris!)
        placements = [
            # --- Western Artefact-Hunter Overlook ---
            ("conwallblocker_2", -3927, 2334, "east", "coarse_dirt", "west_overlook", "Бетонный блок прикрытия от чаши"),
            ("lu_zhang_2", -3933, 2328, "north", "coarse_dirt", "west_overlook", "Отбойник у извилистой тропы"),
            ("sfz_xiao_sha_qiang", -3928, 2328, "east", "coarse_dirt", "west_overlook", "Мешки с песком на бровке"),
            ("sfz_gouhuo", -3930, 2331, "south", "podzol", "west_overlook", "Потухшее кострище охотника"),
            ("sfz_heisebeibao", -3931, 2332, "east", "coarse_dirt", "west_overlook", "Рюкзак охотника за артефактами"),
            ("sfz_gongjuxiang", -3929, 2333, "north", "coarse_dirt", "west_overlook", "Инструментальный ящик"),
            ("sfz_dishangguantou_1", -3930, 2330, "west", "coarse_dirt", "west_overlook", "Консервные банки у кострища"),
            ("sfz_shuipinglaji", -3931, 2330, "south", "coarse_dirt", "west_overlook", "Пустая бутылка"),
            ("sfz_laji_4", -3929, 2332, "east", "coarse_dirt", "west_overlook", "Мелкий бытовой мусор привала"),

            # --- Eastern Ledge around Overturned Soviet Kung ---
            ("sfz_youtong", -3883, 2324, "west", "gravel", "east_kung", "Скатившаяся ржавая бочка"),
            ("sfz_youtong", -3879, 2327, "north", "gravel", "east_kung", "Вторая ржавая бочка у дышла"),
            ("sfz_dishangsanluodezhuantou", -3883, 2322, "south", "gravel", "east_kung", "Битый кирпич и каменный скол"),
            ("sfz_dishangsanluodezhuantou", -3880, 2328, "east", "gravel", "east_kung", "Россыпь обломков за кунгом"),
            ("sfz_gangjingdui", -3884, 2326, "west", "gravel", "east_kung", "Сорванная арматура"),
            ("sfz_dishangsanluodemuban", -3878, 2323, "north", "coarse_dirt", "east_kung", "Разбитые доски обшивки"),
            ("sfz_laji_5", -3879, 2325, "west", "gravel", "east_kung", "Смятая металлическая тара"),

            # --- Southern Peak around Snapped Soviet Relay Mast ---
            ("dian_xiang_5", -3907, 2347, "west", "andesite", "south_mast", "Распредшкаф у фундамента мачты"),
            ("sfz_dianping", -3906, 2349, "north", "gravel", "south_mast", "Брошенный аккумулятор связи"),
            ("sfz_shizuandui", -3900, 2349, "south", "gravel", "south_mast", "Обломки бетонного фундамента"),
            ("sfz_dishangsanluodezhuantou", -3907, 2345, "east", "gravel", "south_mast", "Скол бетона у обрыва"),
            ("sfz_laji_4", -3902, 2350, "north", "coarse_dirt", "south_mast", "Обрывки изоляции и мусор"),

            # --- SW Rim Debris Cluster (replaces lone orphan barrel with a grounded shockwave scatter group!) ---
            ("sfz_youtong", -3926, 2348, "north", "gravel", "sw_debris", "Сброшенная ржавая бочка у малой линзы"),
            ("sfz_dishangsanluodemuban", -3925, 2347, "east", "gravel", "sw_debris", "Обломки досок рядом с бочкой"),
            ("sfz_laji_5", -3927, 2347, "south", "coarse_dirt", "sw_debris", "Смятая тара в группе хлама"),

            # --- NW Rim & Saddle Approach Details ---
            ("sfz_shuiniguan", -3916, 2309, "east", "gravel", "nw_rim", "Сброшенная бетонная труба на СЗ уступе"),
            ("sfz_dishangsanluodemuban", -3918, 2337, "south", "coarse_dirt", "saddle", "Сброшенные доски на перешейке"),
            ("sfz_laji_4", -3915, 2312, "west", "gravel", "nw_rim", "Мелкий мусор на СЗ заходе"),
        ]

        for pid, px, pz, facing, pad_mat, site, role in placements:
            self.place_zcraft_prop(pid, px, pz, facing, pad_mat=pad_mat, site=site, role=role)

    # ------------------------------------------------------------------
    # PHASE 8: SPARSE SVALKA FLORA ON OUTER GRASSY SLOPES
    # ------------------------------------------------------------------
    def build_flora(self):
        for (x, z), gy in self.final_y.items():
            if (x, z) in self.struct_cols or (x, z) in self.prop_cols or (x, z) in self.protected_cols:
                continue
            if self.name((x, gy + 1, z)) != "minecraft:air":
                continue
            r_main = math.hypot((x - MAIN_CX) / MAIN_RX, (z - MAIN_CZ) / MAIN_RZ)
            r_minor = math.hypot((x - MINOR_CX) / MINOR_RX, (z - MINOR_CZ) / MINOR_RZ)
            b = self.current((x, gy, z))
            bn = get(b, "Name")
            eff = bn
            if bn == FRAME:
                be = self.bes.get((x, gy, z)) or self.view.entities.get((x, gy, z))
                if be:
                    eff = get(get(get(be, "camo", {}), "state", {}), "Name", bn)
            h = det_hash(x, z, 977)
            if eff == "minecraft:grass_block" and r_main > 1.05 and r_minor > 1.05:
                if h < 0.08:
                    self.put((x, gy + 1, z), state("fern"))
                    self.features["flora"] += 1
                elif h < 0.14 and self.name((x, gy + 2, z)) == "minecraft:air":
                    self.put((x, gy + 1, z), state("tall_grass", half="lower"))
                    self.put((x, gy + 2, z), state("tall_grass", half="upper"))
                    self.features["flora"] += 1
            elif eff in ("minecraft:coarse_dirt", "minecraft:podzol", "minecraft:gravel") and r_main > 0.85:
                if h < 0.020:
                    self.put((x, gy + 1, z), state("dead_bush"))
                    self.features["flora"] += 1

    # ------------------------------------------------------------------
    # SELF-AUDIT (STRICT MATHEMATICAL CHECKS INCLUDING 6-CONNECTIVITY!)
    # ------------------------------------------------------------------
    def audit(self) -> dict:
        all_framed_per_col: Counter[tuple[int, int]] = Counter()
        spruce_wood_count = 0
        other_wood_count = 0
        bunker_cable_count = 0
        floating_props = []
        floating_cables = []
        bad_rot_split = 0

        for pos, blk in self.edits.items():
            x, y, z = pos
            nm = get(blk, "Name")
            assert X0 <= x <= X1 and Z0 <= z <= Z1, f"Audit OOB: {pos}"
            assert not is_forbidden_block(nm), f"Audit forbidden block: {nm} at {pos}"

            if nm == "minecraft:spruce_wood":
                spruce_wood_count += 1
            elif nm.startswith("minecraft:") and (nm.endswith("_log") or nm.endswith("_wood")):
                other_wood_count += 1

            if nm == FRAME:
                be = self.bes.get(pos)
                assert be is not None, f"Missing FramedBlock BE at {pos}"
                if get(be, "rot_split_line", 0) != 0:
                    bad_rot_split += 1
                camo_n = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                assert not is_forbidden_block(camo_n), f"Audit forbidden camo {camo_n} at {pos}"
                all_framed_per_col[(x, z)] += 1

            if nm == "raidpack:bunker_cable":
                bunker_cable_count += 1
                mount = get(get(blk, "Properties", {}), "mount", "")
                deltas = {
                    "ceiling": (0, 1, 0),
                    "wall_north": (0, 0, -1),
                    "wall_south": (0, 0, 1),
                    "wall_west": (-1, 0, 0),
                    "wall_east": (1, 0, 0),
                }
                dx, dy, dz = deltas[mount]
                sup = (x + dx, y + dy, z + dz)
                if self.name(sup) in AIR | PLANTS:
                    floating_cables.append((pos, mount, sup))

            if nm.startswith("zcraft_decorations:"):
                below_pos = (x, y - 1, z)
                below_nm = self.name(below_pos)
                if not below_nm.startswith("zcraft_decorations:"):
                    if below_nm in AIR | PLANTS or below_nm == FRAME:
                        floating_props.append((pos, nm, below_nm))

        # 1. Verify 100% 6-connectivity of the entire snapped relay mast from its grounded foundation roots!
        visited_mast: set[tuple[int, int, int]] = set(self.mast_roots)
        q = deque(self.mast_roots)
        while q:
            cx, cy, cz = q.popleft()
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (cx + dx, cy + dy, cz + dz)
                if nb in self.mast_blocks and nb not in visited_mast:
                    visited_mast.add(nb)
                    q.append(nb)
        detached_mast = sorted(self.mast_blocks - visited_mast)
        assert not detached_mast, f"Detached mast blocks (not 6-connected to foundation): {detached_mast}"

        # 2. Verify every vertically-launched slab is internally 100% 6-connected (zero detached fragments!)
        detached_slabs = 0
        for grp in self.slab_groups:
            if not grp:
                continue
            start = next(iter(grp))
            vis = {start}
            sq = deque([start])
            while sq:
                cx, cy, cz = sq.popleft()
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    nb = (cx + dx, cy + dy, cz + dz)
                    if nb in grp and nb not in vis:
                        vis.add(nb)
                        sq.append(nb)
            detached_slabs += len(grp - vis)
        assert detached_slabs == 0, f"Detached hovering slab cells: {detached_slabs}"

        multi_framed_cols = [c for c, cnt in all_framed_per_col.items() if cnt > 1]
        assert other_wood_count == 0, f"Non-spruce_wood detected: {other_wood_count}"
        assert bad_rot_split == 0, f"FramedBlocks with rot_split_line != 0: {bad_rot_split}"
        assert not multi_framed_cols, f"Multi-layer FramedBlocks in {len(multi_framed_cols)} cols: {multi_framed_cols[:5]}"
        assert not floating_props, f"Floating/dipped ZCraft props detected: {floating_props}"
        assert not floating_cables, f"Floating raidpack:bunker_cable detected: {floating_cables}"
        assert len(self.skipped_props) == 0, f"Skipped ZCraft props: {self.skipped_props}"

        return {
            "forbidden_blocks": 0,
            "rot_split_line_errors": bad_rot_split,
            "multi_layer_framed_cols": len(multi_framed_cols),
            "floating_props": len(floating_props),
            "floating_cables": len(floating_cables),
            "detached_mast_blocks": len(detached_mast),
            "detached_slab_blocks": detached_slabs,
            "spruce_wood_blocks": spruce_wood_count,
            "bunker_cable_blocks": bunker_cable_count,
            "skipped_props": len(self.skipped_props),
        }

    def build(self):
        self.build_amphitheater_terrain()
        self.build_vertical_launch_slabs()
        self.build_tilted_rock_plates()
        self.build_snapped_relay_mast()
        self.build_overturned_kung()
        self.build_dead_spruces()
        self.build_overlook_and_props()
        self.build_flora()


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
            plan = TrampolineOverhaulPlan(view)
            plan.build()
            audit_result = plan.audit()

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

            summary = {
                "world": str(world_path),
                "zone_id": "svalka_trampoline_rocks",
                "bbox": [X0, X1, Z0, Z1],
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "features": dict(plan.features),
                "props_placed": len(plan.prop_log),
                "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
                "audit": audit_result,
            }

            backups_dir.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="trampoline-stage-", dir=backups_dir) as folder:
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

                original_hashes = world_hashes(world_path)
                template_hashes = world_hashes(template_path) if template_path.exists() else None
                backup = backups_dir / ("svalka-trampoline-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw in originals.items():
                    assert p.read_bytes() == raw, f"Region mutated before backup: {p}"
                    (backup / p.name).write_bytes(raw)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                (backup / "props-log.json").write_text(
                    json.dumps(plan.prop_log, indent=2, ensure_ascii=False), encoding="utf-8"
                )

                replaced: list[Path] = []
                try:
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".tramp-", suffix=".tmp", dir=p.parent)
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
                    allowed_rel = {str(p.relative_to(world_path)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in allowed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(template_path), "Protected template changed!"

                    summary.update(
                        applied=True,
                        template_unchanged=True,
                        unchanged_world_files_verified=len(final_hashes) - len(allowed_rel),
                    )
                    (backup / "report.json").write_text(
                        json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8"
                    )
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
    ap.add_argument("--apply", action="store_true", help="Apply Svalka Trampoline overhaul to saves/projecty-world")
    args = ap.parse_args()
    run(apply=args.apply)
