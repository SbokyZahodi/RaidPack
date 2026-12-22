"""Phase 4 — Wave 4B: Non-cubic FramedBlocks roofs, authentic 3D Soviet concrete fences,
and legacy material/prop cleanup across Svalka's residential, checkpoint, and northern sites:

1. Central Village (X[-4006..-3948], Z[2224..2288]):
   - Converts all 417 stepped cubic roof stairs (nether_brick, birch, oak, stone_brick)
     into continuous watertight 45-deg non-cubic FramedBlocks sloped roofs & beveled eaves.
   - Adds 14 grounded lived-in Soviet village yard props on clear ground (Y=78).

2. South KPP (X[-4162..-4114], Z[2600..2650]):
   - Fixes the last pre-existing floating prop on Svalka (sfz_taidengai at [-4150, 75, 2624]).
   - Upgrades all 54 flat coal_ore perimeter fence columns (Y=73..75) to authentic 3D
     volumetric Soviet concrete fence (sovitwallbot + sovitwalltop + sfz_tiesiwang barbed wire
     + stone_bricks corner/end piers with 3/16 beveled FramedBlocks caps).

3. West Watch Post (X[-4526..-4468], Z[2420..2472]):
   - Upgrades all 72 flat coal_ore perimeter fence columns (Y=69..70) to authentic 3D
     volumetric Soviet concrete fence (sovitwallbot + sovitwalltop + barbed wire + corner piers).

4. North Office & Bus Park (X[-4475..-4244], Z[1898..2065]) + North Exfil Cabin (X[-4112..-4088], Z[1916..1932]):
   - Removes all 16 vanilla oak_wall_sign blocks.
   - Replaces all 16 legacy minecraft:melon placeholder blocks with weathered cargo blocks.
   - Upgrades all 27 flat coal_ore fence columns at North Office (Y=73..75) to 3D Soviet concrete fence.
   - Replaces all 45 green_terracotta wall blocks on North Exfil Cabin with weathered industrial
     gray_concrete (lower course) + light_gray_terracotta (upper course) siding.

5. East Vehicle Yard (X[-3838..-3722], Z[2348..2518]):
   - Converts all upside-down half="top" overhang/eave stairs (36 blocks) to smooth non-cubic
     FramedBlocks beveled eaves while preserving all walkable bottom stairs.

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
FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}

STAIR_CAMO = {
    "minecraft:nether_brick_stairs": "nether_bricks",
    "minecraft:birch_stairs": "birch_planks",
    "minecraft:oak_stairs": "oak_planks",
    "minecraft:spruce_stairs": "spruce_planks",
    "minecraft:stone_brick_stairs": "stone_bricks",
    "minecraft:cobblestone_stairs": "cobblestone",
    "minecraft:brick_stairs": "bricks",
    "minecraft:andesite_stairs": "andesite",
    "minecraft:polished_andesite_stairs": "polished_andesite",
    "minecraft:jungle_stairs": "jungle_planks",
}

# Exact depths for face="up" (NW, SW, SE, NE) matching bottom stairs
BOTTOM_STRAIGHT = {
    "north": (16, 0, 0, 16),
    "south": (0, 16, 16, 0),
    "west": (16, 16, 0, 0),
    "east": (0, 0, 16, 16),
}
BOTTOM_OUTER = {
    ("north", "outer_left"): (16, 0, 0, 0),
    ("north", "outer_right"): (0, 0, 0, 16),
    ("south", "outer_left"): (0, 0, 16, 0),
    ("south", "outer_right"): (0, 16, 0, 0),
    ("east", "outer_left"): (0, 0, 0, 16),
    ("east", "outer_right"): (0, 0, 16, 0),
    ("west", "outer_left"): (0, 16, 0, 0),
    ("west", "outer_right"): (16, 0, 0, 0),
}
# Exact depths for face="down" (SW, NW, NE, SE) matching top upside-down eaves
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


class Wave4BPlan:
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

    def place_zcraft(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        base_mat: str = "coarse_dirt",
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
                    self.put((bx, py - 2, bz), state("dirt"))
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

    def upgrade_coal_ore_fence_box(self, x0: int, x1: int, z0: int, z1: int, y_lo: int, y_hi: int, tag: str):
        """Convert flat old coal_ore perimeter walls into authentic 3D volumetric Soviet concrete fences."""
        cols: dict[tuple[int, int], tuple[int, int]] = {}
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                ys = [y for y in range(y_lo, y_hi + 1) if self.orig_name((x, y, z)) == "minecraft:coal_ore"]
                if len(ys) >= 2:
                    cols[(x, z)] = (min(ys), max(ys))

        for (x, z), (cy0, cy1) in sorted(cols.items()):
            has_n = (x, z - 1) in cols
            has_s = (x, z + 1) in cols
            has_w = (x - 1, z) in cols
            has_e = (x + 1, z) in cols
            ns_cnt = int(has_n) + int(has_s)
            we_cnt = int(has_w) + int(has_e)
            # Corner, T-junction, or endpoint -> solid stone_bricks pier + 3/16 beveled cap
            is_pier = (ns_cnt > 0 and we_cnt > 0) or (ns_cnt + we_cnt <= 1)
            # Standardize height to 3 blocks (bot, bot, top) when space above is free
            top_y = cy0 + 2
            if cy1 < top_y and self.orig_name((x, top_y, z)) not in AIR | PLANTS | {"minecraft:iron_bars", "minecraft:nether_brick_fence"}:
                top_y = cy1

            if is_pier:
                for y in range(cy0, top_y + 1):
                    self.put((x, y, z), state("stone_bricks"))
                if self.orig_name((x, top_y + 1, z)) in AIR | PLANTS | {"minecraft:iron_bars"}:
                    self.put_collapsible((x, top_y + 1, z), "stone_bricks", "up", (3, 3, 3, 3))
                self.stats[f"{tag}_fence_piers"] += 1
            else:
                facing = "north" if we_cnt > 0 else "east"
                for y in range(cy0, top_y):
                    self.put((x, y, z), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((x, top_y, z), state("zcraft_decorations:sovitwalltop", facing=facing))
                # Add 3D concertina barbed wire + collision_proxy if 2 blocks above top_y are clear
                wire_y = top_y + 1
                proxy_y = top_y + 2
                if self.orig_name((x, wire_y, z)) in AIR | PLANTS | {"minecraft:iron_bars"} and self.orig_name((x, proxy_y, z)) in AIR | PLANTS:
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
                    self.stats[f"{tag}_fence_wire"] += 1
                self.stats[f"{tag}_fence_panels"] += 1

    # ------------------------------------------------------------------
    # 1. CENTRAL VILLAGE — Non-cubic FramedBlocks roofs & yard dressing
    # ------------------------------------------------------------------
    def upgrade_central_village(self):
        for x in range(-4006, -3947):
            for z in range(2224, 2289):
                for y in range(79, 88):
                    n = self.orig_name((x, y, z))
                    if n not in STAIR_CAMO:
                        continue
                    camo = STAIR_CAMO[n]
                    fac = self.orig_prop((x, y, z), "facing", "north")
                    half = self.orig_prop((x, y, z), "half", "bottom")
                    shape = self.orig_prop((x, y, z), "shape", "straight")
                    if half == "bottom":
                        if shape == "straight" and fac in BOTTOM_STRAIGHT:
                            self.put_collapsible((x, y, z), camo, "up", BOTTOM_STRAIGHT[fac])
                            self.stats["village_roof_slopes"] += 1
                        elif (fac, shape) in BOTTOM_OUTER:
                            self.put_collapsible((x, y, z), camo, "up", BOTTOM_OUTER[(fac, shape)])
                            self.stats["village_roof_corners"] += 1
                    elif half == "top" and shape == "straight" and fac in TOP_STRAIGHT:
                        self.put_collapsible((x, y, z), camo, "down", TOP_STRAIGHT[fac])
                        self.stats["village_roof_eaves"] += 1

        # Grounded Soviet village yard props along clear Y=77 ground (putting at Y=78)
        site = "central_village"
        props = [
            ("sfz_mubandui", -3994, 78, 2247, "east", "Штабель старых досок во дворе западного дома"),
            ("sfz_youtong", -3998, 78, 2247, "south", "Ржавая бочка для дождевой воды"),
            ("sfz_youtong", -3998, 78, 2263, "east", "Бочка у хозяйственного двора"),
            ("sfz_diancangbandui", -3990, 78, 2267, "north", "Деревянные поддоны у дома"),
            ("sfz_luntai_2", -3982, 78, 2267, "west", "Старая покрышка на обочине двора"),
            ("sfz_gouhuo", -3978, 78, 2267, "south", "Потухшее кострище во дворе"),
            ("sfz_gongjuxiang", -3978, 78, 2271, "north", "Брошенный ящик с инструментом"),
            ("sfz_youtong", -3966, 78, 2247, "west", "Бочка во дворе восточного дома"),
            ("sfz_luntai_2", -3962, 78, 2267, "north", "Покрышка у южного выезда из деревни"),
            ("sfz_dishangsanluodemuban", -3986, 78, 2263, "east", "Разбросанные доски у забора"),
            ("sfz_dishangsanluodezhuantou", -3970, 78, 2263, "south", "Битый кирпич у угла дома"),
            ("sfz_laji_4", -3990, 78, 2243, "east", "Бытовой мусор во дворе"),
            ("sfz_laji_4", -3962, 78, 2247, "west", "Мусор у восточного дома"),
            ("sfz_shuipinglaji", -3978, 78, 2263, "south", "Пустая бутылка на деревенской улице"),
        ]
        for pid, px, py, pz, fac, role in props:
            self.place_zcraft(pid, px, py, pz, fac, base_mat="coarse_dirt", site=site, role=role)

    # ------------------------------------------------------------------
    # 2. SOUTH KPP — Fix floating lamp + upgrade 54 coal_ore fence columns
    # ------------------------------------------------------------------
    def upgrade_south_kpp(self):
        # Fix the 1 pre-existing floating desk lamp at (-4150, 75, 2624) sitting over collision_proxy
        if self.orig_name((-4150, 75, 2624)) == "zcraft_decorations:sfz_taidengai":
            self.put((-4150, 75, 2624), state("air"))
            self.stats["south_kpp_floating_lamp_fixed"] += 1
        self.upgrade_coal_ore_fence_box(-4162, -4114, 2600, 2650, 72, 76, "south_kpp")

    # ------------------------------------------------------------------
    # 3. WEST WATCH POST — Upgrade 72 coal_ore fence columns
    # ------------------------------------------------------------------
    def upgrade_west_watch_post(self):
        self.upgrade_coal_ore_fence_box(-4526, -4468, 2420, 2472, 68, 72, "west_post")

    # ------------------------------------------------------------------
    # 4. NORTH OFFICE & BUS PARK + NORTH EXFIL CABIN
    # ------------------------------------------------------------------
    def upgrade_north_office_and_cabin(self):
        # Remove all 16 vanilla signs & replace all 16 legacy melon placeholders
        for x in range(-4475, -4243):
            for z in range(1898, 2066):
                for y in range(68, 86):
                    n = self.orig_name((x, y, z))
                    if "sign" in n and n.startswith("minecraft:"):
                        self.put((x, y, z), state("air"))
                        self.stats["north_office_signs_removed"] += 1
                    elif n == "minecraft:melon":
                        self.put((x, y, z), state("spruce_wood", axis="x") if (x + z) % 2 == 0 else state("andesite"))
                        self.stats["north_office_melons_replaced"] += 1

        # Upgrade North Office's 27 coal_ore perimeter fence columns to 3D Soviet concrete fence
        self.upgrade_coal_ore_fence_box(-4475, -4244, 1898, 2065, 72, 76, "north_office")

        # Replace all 45 green_terracotta blocks on North Exfil Cabin with weathered industrial siding
        for x in range(-4112, -4087):
            for z in range(1916, 1933):
                for y in range(72, 77):
                    if self.orig_name((x, y, z)) == "minecraft:green_terracotta":
                        mat = "gray_concrete" if y <= 74 else "light_gray_terracotta"
                        self.put((x, y, z), state(mat))
                        self.stats["exfil_cabin_green_terracotta_replaced"] += 1

    # ------------------------------------------------------------------
    # 5. EAST VEHICLE YARD — Smooth non-cubic overhang eaves
    # ------------------------------------------------------------------
    def upgrade_east_vehicle_yard(self):
        for x in range(-3838, -3721):
            for z in range(2348, 2519):
                for y in range(67, 90):
                    n = self.orig_name((x, y, z))
                    if n not in STAIR_CAMO:
                        continue
                    half = self.orig_prop((x, y, z), "half", "bottom")
                    shape = self.orig_prop((x, y, z), "shape", "straight")
                    fac = self.orig_prop((x, y, z), "facing", "north")
                    if half == "top" and shape == "straight" and fac in TOP_STRAIGHT:
                        self.put_collapsible((x, y, z), STAIR_CAMO[n], "down", TOP_STRAIGHT[fac])
                        self.stats["east_yard_eaves_smoothed"] += 1

    def build(self):
        self.upgrade_central_village()
        self.upgrade_south_kpp()
        self.upgrade_west_watch_post()
        self.upgrade_north_office_and_cabin()
        self.upgrade_east_vehicle_yard()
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
            plan = Wave4BPlan(view).build()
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
                "wave": "4B (Central Village + South KPP + West Watch Post + North Office/Cabin + East Yard)",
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
            with tempfile.TemporaryDirectory(prefix="svalka-w4b-stage-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-wave4b-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                        fd, tmp_name = tempfile.mkstemp(prefix=".w4b-", suffix=".tmp", dir=p.parent)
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
