"""Phase 4 — Wave 4C: Non-cubic FramedBlocks + raidpack:bunker_cable overhaul of
South Motor Yard (Южная автобаза), Electrical Yard (Электромастерская), engineering
landmarks (North Road Tunnel, Central Pit, Rail Bridge), and completion of 3D Soviet
concrete perimeter fences across Svalka in saves/projecty-world:

1. South KPP & North Office 3D Soviet Concrete Fence Panel Completion:
   - Converts the 2-block-wide stone_bricks bay panels between existing fence piers into
     volumetric sovitwallbot + sovitwalltop + sfz_tiesiwang barbed wire (keeping corner/bay piers).

2. South Motor Yard / Южная автобаза (X[-3928..-3826], Z[2470..2556]):
   - Adds monolithic FramedBlocks haunched concrete ceiling girders across 1F repair hall
     (Y=76 under solid Y=77) and continuous ceiling-mounted raidpack:bunker_cable trays.
   - Builds an authentic 3D Soviet concrete perimeter fence (sovitwallbot/top + barbed wire
     + beveled stone_bricks piers) framing the open south & east yard with vehicle gate opening.
   - Adds 6 grounded exterior yard props around the vehicle gate & apron.

3. Electrical Yard & SE Ruins / Электромастерская (X[-3870..-3794], Z[2614..2668]):
   - Crowns all clear existing sovitwalltop perimeter columns (Y=75) with 3D concertina
     barbed wire (sfz_tiesiwang at Y=76 + collision_proxy at Y=77).
   - Adds monolithic FramedBlocks roof girders under the workshop metal roof (Y=77) +
     continuous ceiling/wall raidpack:bunker_cable electrical distribution runs.
   - Vaults the underground brick T-gallery ceilings (Y=67 & Y=70) with 45-deg FramedBlocks
     arch haunches and a central ceiling raidpack:bunker_cable trunk.

4. North Road Tunnel (X[-4142..-4098], Z[2118..2178]):
   - Adds continuous 45-deg FramedBlocks concrete vault haunches along both tunnel upper walls,
     monolithic concrete arch ribs every 5 blocks, and a continuous ceiling raidpack:bunker_cable
     power tray running the full length of the tunnel bore (Y=77 under solid Y=78).

5. Central Pit (X[-4148..-4106], Z[2286..2348]):
   - Converts the empty concrete pit into an unfinished Soviet underground drainage collector:
     beveled FramedBlocks rim copings, 2 recessed drainage outfall grates on the north wall,
     and 14 grounded industrial collector/construction ZCraft props on the Y=65 floor.

6. Rail Bridge (X[-4098..-4014], Z[2408..2436]):
   - Converts all 45 upside-down nether_brick_stairs (Y=80) into smooth continuous non-cubic
     FramedBlocks tapered bridge underside haunches.

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock, staged MCA
verification, refreshed chunk timestamps, SHA-256 backup + block journal + template check.
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_ADAPT, MAP_STUDIO):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rebuild_nii_framed import make_collapsible_be, make_collapsible_state  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand",
}
FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}
TOP_STRAIGHT = {
    "north": (0, 16, 16, 0),
    "south": (16, 0, 0, 16),
    "west": (16, 16, 0, 0),
    "east": (0, 0, 16, 16),
}


def blockpos_as_long(x: int, y: int, z: int) -> int:
    val = ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF)
    return val - (1 << 64) if val >= (1 << 63) else val


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


class Wave4CPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def orig_prop(self, pos: tuple[int, int, int], key: str, default: str = "") -> str:
        return get(get(self.view.block(pos), "Properties", {}), key, default)

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.edits.get(pos, self.view.block(pos)), "Name")

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        orig = self.view.block(pos)
        old_be = self.view.entities.get(pos)
        if orig == blk and old_be == be:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = blk
        self.bes.pop(pos, None)
        if be is not None:
            self.bes[pos] = copy.deepcopy(be)

    def put_collapsible(self, pos: tuple[int, int, int], mat: str, face: str, depths: tuple[int, int, int, int]):
        x, y, z = pos
        self.put(pos, make_collapsible_state(face), make_collapsible_be(x, y, z, mat, face, depths))

    def put_barbed_wire(self, x: int, wire_y: int, z: int, facing: str, tag: str) -> bool:
        proxy_y = wire_y + 1
        if self.cur_name((x, wire_y, z)) not in AIR | PLANTS | {FRAME, "minecraft:iron_bars"}:
            return False
        if self.cur_name((x, proxy_y, z)) not in AIR | PLANTS:
            return False
        self.put((x, wire_y, z), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
        self.put(
            (x, proxy_y, z),
            state("zcraft_decorations:collision_proxy"),
            {
                "id": (8, "zcraft_decorations:collision_proxy"),
                "x": (3, x),
                "y": (3, proxy_y),
                "z": (3, z),
                "keepPacked": (1, 0),
                "Facing": (1, FACING_BYTE[facing]),
                "Origin": (4, blockpos_as_long(x, wire_y, z)),
                "BlockName": (8, "sfz_tiesiwang"),
            },
        )
        self.stats[f"{tag}_wire"] += 1
        return True

    def place_zcraft(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        base_mat: str = "andesite",
        site: str = "",
        role: str = "",
    ) -> bool:
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            qn = self.cur_name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": f"occupied:{qn}@{q}"})
                return False

        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            bn = self.cur_name(below)
            if bn in AIR | PLANTS or bn == FRAME or bn.endswith("_slab") or bn.endswith("_stairs"):
                if self.cur_name((bx, py - 2, bz)) in AIR | PLANTS:
                    self.put((bx, py - 2, bz), state("cobblestone"))
                self.put(below, state(base_mat))

        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if self.cur_name(q) in PLANTS:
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
        self.stats["zcraft_props"] += 1
        return True

    # ------------------------------------------------------------------
    # 1. SOUTH KPP & NORTH OFFICE 3D SOVIET CONCRETE FENCE PANELS
    # ------------------------------------------------------------------
    def complete_kpp_and_north_office_fences(self):
        for tag, x0, x1, z0, z1 in [
            ("south_kpp", -4162, -4114, 2600, 2650),
            ("north_office", -4475, -4244, 1898, 2065),
        ]:
            # Locate the stone_bricks 3-high columns (Y=73..75) with beveled cap at Y=76 from Wave 4B
            cols = {
                (x, z)
                for x in range(x0, x1 + 1)
                for z in range(z0, z1 + 1)
                if all(self.orig_name((x, y, z)) == "minecraft:stone_bricks" for y in (73, 74, 75))
                and self.orig_name((x, 76, z)) == FRAME
            }
            for x, z in sorted(cols):
                has_w = (x - 1, z) in cols
                has_e = (x + 1, z) in cols
                has_n = (x, z - 1) in cols
                has_s = (x, z + 1) in cols
                we = has_w or has_e
                ns = has_n or has_s
                if we and ns:
                    continue  # true corner pier -> keep stone_bricks + beveled cap!
                if not (we or ns):
                    continue  # isolated pillar -> keep!
                facing = "north" if we else "east"
                self.put((x, 73, z), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((x, 74, z), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((x, 75, z), state("zcraft_decorations:sovitwalltop", facing=facing))
                self.put((x, 76, z), state("air"))
                self.put_barbed_wire(x, 76, z, facing, tag)
                self.stats[f"{tag}_sovit_panels"] += 1

    # ------------------------------------------------------------------
    # 2. SOUTH MOTOR YARD (Южная автобаза)
    # ------------------------------------------------------------------
    def upgrade_south_motor_yard(self):
        def is_solid(p):
            n = self.orig_name(p)
            return n not in AIR | PLANTS and not n.endswith("_leaves")

        # A. Monolithic FramedBlocks haunched concrete ceiling girders across 1F repair hall (Y=76 under solid Y=77)
        for gz in (2485, 2490, 2495, 2500, 2505, 2510):
            for gx in range(-3917, -3885):
                pos = (gx, 76, gz)
                if self.cur_name(pos) not in AIR or not is_solid((gx, 77, gz)):
                    continue
                if self.cur_name((gx, 75, gz)) not in AIR:
                    continue  # preserve head clearance above props/stairs
                w_wall = is_solid((gx - 1, 76, gz))
                e_wall = is_solid((gx + 1, 76, gz))
                if w_wall and not e_wall:
                    depths = (16, 16, 10, 10)
                elif e_wall and not w_wall:
                    depths = (10, 10, 16, 16)
                else:
                    depths = (10, 10, 10, 10)
                self.put_collapsible(pos, "light_gray_concrete", "down", depths)
                self.stats["motor_yard_girders"] += 1

        # B. Continuous ceiling-mounted raidpack:bunker_cable power trays inside 1F repair hall (Y=76 under solid Y=77)
        for cx in (-3912, -3890):
            for cz in range(2482, 2515):
                pos = (cx, 76, cz)
                if self.cur_name(pos) in AIR and is_solid((cx, 77, cz)):
                    self.put(pos, state("raidpack:bunker_cable", axis="z", mount="ceiling"))
                    self.stats["motor_yard_cables"] += 1
        # Wall-mounted horizontal cable along main brick exterior/interior bay wall (X=-3917, Y=75, Z=2482..2512)
        for cz in range(2482, 2512):
            pos = (-3916, 75, cz)
            if self.cur_name(pos) in AIR and self.orig_name((-3917, 75, cz)) in ("minecraft:bricks", "minecraft:light_gray_terracotta", "minecraft:stone"):
                self.put(pos, state("raidpack:bunker_cable", axis="z", mount="wall_west"))
                self.stats["motor_yard_cables"] += 1

        # C. Authentic 3D volumetric Soviet concrete fence framing South (Z=2536) & East (X=-3856) Motor Yard perimeter
        #    Strictly skips trees, buildings, and existing props; leaves a wide vehicle gate at X[-3899..-3888]!
        fence_pts: list[tuple[int, int, str, bool]] = []
        # South line Z=2536, X=-3918..-3856 (gate X=-3899..-3888)
        for x in range(-3918, -3855):
            if -3899 <= x <= -3888:
                continue
            is_pier = x in (-3918, -3900, -3887, -3856)
            fence_pts.append((x, 2536, "north", is_pier))
        # East line X=-3856, Z=2486..2535 (breach gap Z=2510..2514)
        for z in range(2486, 2536):
            if 2510 <= z <= 2514:
                continue
            is_pier = z in (2486, 2509, 2515)
            fence_pts.append((-3856, z, "east", is_pier))

        for fx, fz, facing, is_pier in fence_pts:
            # Find ground Y (69..75) cleanly
            gy = None
            for y in range(76, 67, -1):
                n = self.orig_name((fx, y, fz))
                if n in AIR | PLANTS:
                    continue
                if n.endswith("_leaves") or n.endswith("_log") or n.endswith("_wood"):
                    gy = None
                    break
                if n in SOIL or n in ("minecraft:cobblestone", "minecraft:stone", FRAME):
                    gy = y
                break
            if gy is None:
                continue
            # Check vertical clearance Y=gy+1..gy+4
            if not all(self.orig_name((fx, gy + dy, fz)) in AIR | PLANTS for dy in (1, 2, 3, 4)):
                continue
            if self.orig_name((fx, gy, fz)) == FRAME:
                self.put((fx, gy, fz), state("cobblestone"))
            if is_pier:
                for dy in (1, 2, 3):
                    self.put((fx, gy + dy, fz), state("stone_bricks"))
                self.put_collapsible((fx, gy + 4, fz), "stone_bricks", "up", (3, 3, 3, 3))
                self.stats["motor_yard_fence_piers"] += 1
            else:
                self.put((fx, gy + 1, fz), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((fx, gy + 2, fz), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((fx, gy + 3, fz), state("zcraft_decorations:sovitwalltop", facing=facing))
                self.put_barbed_wire(fx, gy + 4, fz, facing, "motor_yard_fence")
                self.stats["motor_yard_fence_panels"] += 1

        # D. 4 grounded vehicle-gate / yard props flanking the South Gate (Z=2532..2538)
        site = "south_motor_yard"
        for pid, px, pz, fac, role in [
            ("conwallblocker_2", -3896, 2539, "south", "Бетонный отбойник у въездных ворот автобазы"),
            ("conwallblocker_2", -3885, 2533, "south", "Бетонный отбойник у въездных ворот автобазы"),
            ("lu_zhang_2", -3893, 2538, "south", "Дорожное ограждение на подъезде к воротам"),
            ("sfz_luntai_2", -3882, 2534, "east", "Запасная покрышка у забора автобазы"),
        ]:
            # Snap cleanly to exact local ground Y (skipping tree canopies!)
            for y in range(76, 68, -1):
                cn = self.cur_name((px, y, pz))
                if cn in AIR | PLANTS or cn.endswith("_leaves") or cn.endswith("_log") or cn.endswith("_wood"):
                    continue
                self.place_zcraft(pid, px, y + 1, pz, fac, base_mat="coarse_dirt", site=site, role=role)
                break

    # ------------------------------------------------------------------
    # 3. ELECTRICAL YARD & SE RUINS (Электромастерская)
    # ------------------------------------------------------------------
    def upgrade_electrical_yard(self):
        # A. Crown all clear existing sovitwalltop perimeter columns (Y=75) with 3D concertina barbed wire!
        for x in range(-3870, -3793):
            for z in range(2614, 2669):
                for y in range(73, 77):
                    if self.orig_name((x, y, z)) == "zcraft_decorations:sovitwalltop":
                        fac = self.orig_prop((x, y, z), "facing", "north")
                        self.put_barbed_wire(x, y + 1, z, fac, "elec_yard_fence")

        # B. Monolithic FramedBlocks roof girders & ceiling raidpack:bunker_cable trays inside Workshop
        #    (Y=77 air directly under zcraft_decorations:sfz_jinshuwuding metal roof at Y=78!)
        def is_solid(p):
            n = self.orig_name(p)
            return n not in AIR | PLANTS and not n.endswith("_leaves")

        for gz in (2652, 2656, 2660):
            for gx in range(-3861, -3846):
                pos = (gx, 77, gz)
                if self.cur_name(pos) in AIR and self.orig_name((gx, 78, gz)) == "zcraft_decorations:sfz_jinshuwuding":
                    w_wall = is_solid((gx - 1, 77, gz))
                    e_wall = is_solid((gx + 1, 77, gz))
                    if w_wall and not e_wall:
                        depths = (16, 16, 10, 10)
                    elif e_wall and not w_wall:
                        depths = (10, 10, 16, 16)
                    else:
                        depths = (10, 10, 10, 10)
                    self.put_collapsible(pos, "gray_concrete", "down", depths)
                    self.stats["elec_workshop_girders"] += 1

        # Ceiling & wall raidpack:bunker_cable power trays in Electrical Workshop
        for cx in (-3857, -3851):
            for cz in range(2649, 2662):
                pos = (cx, 77, cz)
                if self.cur_name(pos) in AIR and self.orig_name((cx, 78, cz)) == "zcraft_decorations:sfz_jinshuwuding":
                    self.put(pos, state("raidpack:bunker_cable", axis="z", mount="ceiling"))
                    self.stats["elec_workshop_cables"] += 1
        # Wall-mounted cable bus along workshop north/west interior walls at Y=76
        for gx in range(-3860, -3848):
            pos = (gx, 76, 2649)
            if self.cur_name(pos) in AIR and is_solid((gx, 76, 2648)):
                self.put(pos, state("raidpack:bunker_cable", axis="x", mount="wall_north"))
                self.stats["elec_workshop_cables"] += 1

        # C. Underground Brick T-Gallery (X[-3868..-3800], Z[2632..2647], ceiling air Y=67 & Y=70):
        #    Add vaulted 45-deg wall-to-ceiling haunches & ceiling bunker_cable spine!
        for y_ceil in (67, 70):
            for x in range(-3867, -3800):
                for z in range(2632, 2648):
                    pos = (x, y_ceil, z)
                    if self.cur_name(pos) not in AIR:
                        continue
                    if not is_solid((x, y_ceil + 1, z)) or self.orig_name((x, 73, z)) in AIR:
                        continue
                    # Only place on ceiling air above walkable air (y_ceil - 1 is air, y_ceil - 2 is air)
                    if self.orig_name((x, y_ceil - 1, z)) not in AIR:
                        continue
                    n_wall = is_solid((x, y_ceil, z - 1))
                    s_wall = is_solid((x, y_ceil, z + 1))
                    w_wall = is_solid((x - 1, y_ceil, z))
                    e_wall = is_solid((x + 1, y_ceil, z))
                    if n_wall and not s_wall and not w_wall and not e_wall:
                        self.put_collapsible(pos, "bricks", "down", (0, 16, 16, 0))
                        self.stats["elec_tgallery_haunches"] += 1
                    elif s_wall and not n_wall and not w_wall and not e_wall:
                        self.put_collapsible(pos, "bricks", "down", (16, 0, 0, 16))
                        self.stats["elec_tgallery_haunches"] += 1
                    elif not n_wall and not s_wall and not w_wall and not e_wall:
                        # Centerline of tunnel -> ceiling power cable!
                        if is_solid((x, y_ceil, z - 2)) and is_solid((x, y_ceil, z + 2)):
                            self.put(pos, state("raidpack:bunker_cable", axis="x", mount="ceiling"))
                            self.stats["elec_tgallery_cables"] += 1

    # ------------------------------------------------------------------
    # 4. NORTH ROAD TUNNEL — Vaulted FramedBlocks ribs, haunches & cable tray
    # ------------------------------------------------------------------
    def upgrade_north_road_tunnel(self):
        def is_solid(p):
            n = self.orig_name(p)
            return n not in AIR | PLANTS and not n.endswith("_leaves")

        for z in range(2122, 2174):
            # Find air columns at Y=77 directly under solid tunnel roof Y=78
            air_xs = [
                x for x in range(-4137, -4103)
                if self.cur_name((x, 77, z)) in AIR and is_solid((x, 78, z)) and self.orig_name((x, 75, z)) in AIR
            ]
            if len(air_xs) < 4:
                continue
            xmin, xmax = min(air_xs), max(air_xs)
            xmid = (xmin + xmax) // 2
            is_rib = (z % 5 == 0)

            for x in air_xs:
                pos = (x, 77, z)
                if x == xmin:
                    depths = (16, 16, 10, 10) if is_rib else (16, 16, 0, 0)
                    self.put_collapsible(pos, "andesite", "down", depths)
                    self.stats["tunnel_vault_haunches"] += 1
                elif x == xmax:
                    depths = (10, 10, 16, 16) if is_rib else (0, 0, 16, 16)
                    self.put_collapsible(pos, "andesite", "down", depths)
                    self.stats["tunnel_vault_haunches"] += 1
                elif is_rib:
                    self.put_collapsible(pos, "andesite", "down", (10, 10, 10, 10))
                    self.stats["tunnel_arch_ribs"] += 1
                elif x == xmid:
                    self.put(pos, state("raidpack:bunker_cable", axis="z", mount="ceiling"))
                    self.stats["tunnel_cables"] += 1

    # ------------------------------------------------------------------
    # 5. CENTRAL PIT — Unfinished Soviet Underground Drainage Collector
    # ------------------------------------------------------------------
    def upgrade_central_pit(self):
        # A. Chamfered FramedBlocks concrete coping along top cobblestone rim walls (Y=73 above Y=72 cobblestone)
        for x in range(-4146, -4106):
            for z in range(2288, 2346):
                if self.orig_name((x, 72, z)) == "minecraft:cobblestone" and self.orig_name((x, 73, z)) in AIR | PLANTS:
                    # Only on actual pit perimeter edge (adjacent to deep pit drop)
                    near_drop = any(self.orig_name((x + dx, 71, z + dz)) in AIR for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                    if near_drop:
                        self.put_collapsible((x, 73, z), "andesite", "up", (4, 4, 4, 4))
                        self.stats["pit_rim_copings"] += 1

        # B. 14 grounded industrial drainage collector & construction ZCraft props on flat Y=65 floor (props at Y=66)
        site = "central_pit"
        candidates = [
            ("sfz_shuiniguan", -4134, 66, 2300, "east", "Бетонная коллекторная труба на дне котлована"),
            ("sfz_shuiniguan", -4134, 66, 2304, "east", "Вторая коллекторная труба на монтаже"),
            ("sfz_shuiniguan", -4120, 66, 2318, "north", "Дренажная труба у восточной стенки"),
            ("sfz_gangjingdui", -4126, 66, 2302, "north", "Штабель арматуры и двутавров"),
            ("sfz_gangjingdui", -4124, 66, 2328, "east", "Запас строительных балок в котловане"),
            ("sfz_gangguandui", -4132, 66, 2316, "south", "Связка стальных труб откачки"),
            ("sfz_gangguandui", -4118, 66, 2306, "west", "Стальные трубы у восточной стенки"),
            ("sfz_fadianji", -4128, 66, 2312, "east", "Мотопомпа-генератор откачки грунтовых вод"),
            ("dian_xiang_5", -4136, 66, 2312, "east", "Щит питания насосной станции котлована"),
            ("sfz_diancangbandui", -4122, 66, 2312, "north", "Поддоны стройматериалов"),
            ("sfz_diancangbandui", -4130, 66, 2326, "south", "Поддоны у южной стороны котлована"),
            ("sfz_youtong", -4126, 66, 2314, "south", "Бочка ГСМ рядом с генератором"),
            ("sfz_youtong", -4127, 66, 2315, "east", "Вторая бочка ГСМ"),
            ("sfz_dishangsanluodezhuantou", -4128, 66, 2320, "north", "Строительный бой и бетонная крошка"),
        ]
        for pid, px, py, pz, fac, role in candidates:
            # Find actual solid floor Y at (px, pz) between 65..67
            for fy in (65, 66, 67):
                if self.orig_name((px, fy, pz)) not in AIR | PLANTS and self.cur_name((px, fy + 1, pz)) in AIR | PLANTS:
                    self.place_zcraft(pid, px, fy + 1, pz, fac, base_mat="andesite", site=site, role=role)
                    break

    # ------------------------------------------------------------------
    # 6. RAIL BRIDGE — Smooth non-cubic FramedBlocks underside haunches
    # ------------------------------------------------------------------
    def upgrade_rail_bridge(self):
        for x in range(-4098, -4013):
            for z in range(2408, 2437):
                for y in range(78, 84):
                    if self.orig_name((x, y, z)) == "minecraft:nether_brick_stairs":
                        if self.orig_prop((x, y, z), "half", "bottom") == "top":
                            fac = self.orig_prop((x, y, z), "facing", "north")
                            if fac in TOP_STRAIGHT:
                                self.put_collapsible((x, y, z), "nether_bricks", "down", TOP_STRAIGHT[fac])
                                self.stats["rail_bridge_haunches"] += 1

    def build(self):
        self.complete_kpp_and_north_office_fences()
        self.upgrade_south_motor_yard()
        self.upgrade_electrical_yard()
        self.upgrade_north_road_tunnel()
        self.upgrade_central_pit()
        self.upgrade_rail_bridge()
        return self


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = Wave4CPlan(view).build()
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
            geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = view.block(p)
                if p in view.entities:
                    plan.bes[p] = view.entities[p]

            for cx, cz in halo:
                view.root(cx * 16, cz * 16)
                reg_path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[reg_path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

            summary = {
                "world": str(WORLD),
                "wave": "4C (Motor Yard + Electrical Yard + Tunnel + Central Pit + Rail Bridge + KPP/NO Fences)",
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "stats": dict(plan.stats),
                "props_placed": len(plan.prop_log),
                "props_skipped": len(plan.skipped_props),
                "skipped_details": plan.skipped_props,
                "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            }

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-w4c-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                summary["regions"] = sorted(Path(r).name for r in paths)
                if not apply:
                    print("DRY_RUN_VERIFIED")
                    print(json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary

                assert len(plan.skipped_props) == 0, f"Refusing apply with skipped props: {plan.skipped_props}"
                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("svalka-wave4c-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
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
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced = []
                try:
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".w4c-", suffix=".tmp", dir=p.parent)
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

                    actual = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                        assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                    for raw in paths:
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if view.originals[key][0] == raw:
                                verify_changed(
                                    view.roots[key],
                                    read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                    key,
                                    allowed,
                                    plan.edits,
                                    plan.bes,
                                )
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, template_unchanged=True)
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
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
    ap.add_argument("--apply", action="store_true")
    run(apply=ap.parse_args().apply)
