"""Surgical Phase 4 polish fixes from independent visual critic report:
1. South KPP (X[-4162..-4114], Z[2600..2650]) & North Office (X[-4475..-4244], Z[1898..2065]):
   Unify all old alternating stone / stone_bricks / stone_brick_slab perimeter wall columns
   into continuous, uniformly aligned 3D Soviet concrete fences (sovitwallbot + sovitwalltop
   + sfz_tiesiwang barbed wire + collision_proxy), preserving true corner & gate-end piers.
2. Central Village SE house (X[-3976..-3966], Z[2265..2276], Y[82..85]):
   Seal both open triangular gable voids beneath the roof ridge on Z=2265 and Z=2276 with
   weathered oak_planks boarding matching the house walls.

Dry-run by default; --apply writes cleanly with session.lock, SHA-256 backup, chunk timestamps,
read-back verification, and protected template check.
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

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state, verify_changed  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rebuild_nii_framed import make_collapsible_be, make_collapsible_state  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"
FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}
OLD_WALL_BLOCKS = {
    "minecraft:stone", "minecraft:stone_bricks", "minecraft:coal_ore",
    "zcraft_decorations:sovitwallbot", "zcraft_decorations:sovitwalltop",
}
OLD_TOP_BLOCKS = AIR | {
    "minecraft:stone_brick_slab", "minecraft:iron_bars", FRAME,
    "zcraft_decorations:sfz_tiesiwang", "zcraft_decorations:collision_proxy",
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


class Phase4PolishPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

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

    def put_fence_segment(self, pts: list[tuple[int, int]], facing: str, piers: set[tuple[int, int]], tag: str):
        for x, z in pts:
            # Only edit columns that are currently part of the fence wall at Y=73..75
            if not all(self.orig_name((x, y, z)) in OLD_WALL_BLOCKS for y in (73, 74, 75)):
                continue
            if (x, z) in piers:
                for y in (73, 74, 75):
                    self.put((x, y, z), state("stone_bricks"))
                if self.orig_name((x, 76, z)) in OLD_TOP_BLOCKS:
                    self.put(
                        (x, 76, z),
                        make_collapsible_state("up"),
                        make_collapsible_be(x, 76, z, "stone_bricks", "up", (3, 3, 3, 3)),
                    )
                if self.orig_name((x, 77, z)) == "zcraft_decorations:collision_proxy":
                    self.put((x, 77, z), state("air"))
                self.stats[f"{tag}_piers"] += 1
            else:
                self.put((x, 73, z), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((x, 74, z), state("zcraft_decorations:sovitwallbot", facing=facing))
                self.put((x, 75, z), state("zcraft_decorations:sovitwalltop", facing=facing))
                if self.orig_name((x, 76, z)) in OLD_TOP_BLOCKS and self.orig_name((x, 77, z)) in AIR | {"zcraft_decorations:collision_proxy"}:
                    self.put((x, 76, z), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
                    self.put(
                        (x, 77, z),
                        state("zcraft_decorations:collision_proxy"),
                        {
                            "id": (8, "zcraft_decorations:collision_proxy"),
                            "x": (3, x),
                            "y": (3, 77),
                            "z": (3, z),
                            "keepPacked": (1, 0),
                            "Facing": (1, FACING_BYTE[facing]),
                            "Origin": (4, blockpos_as_long(x, 76, z)),
                            "BlockName": (8, "sfz_tiesiwang"),
                        },
                    )
                    self.stats[f"{tag}_wire"] += 1
                self.stats[f"{tag}_panels"] += 1

    def build(self):
        # 1. South KPP continuous 3D Soviet fences (matching Electrical Yard's exact south/east facing!)
        kpp_piers = {(-4154, 2644), (-4121, 2644), (-4121, 2629), (-4121, 2632), (-4154, 2632), (-4121, 2616)}
        self.put_fence_segment([(x, 2644) for x in range(-4154, -4120)], "south", kpp_piers, "south_kpp")
        self.put_fence_segment([(-4121, z) for z in range(2614, 2645)], "east", kpp_piers, "south_kpp")
        self.put_fence_segment([(-4154, z) for z in range(2624, 2645)], "east", kpp_piers, "south_kpp")

        # 2. North Office continuous 3D Soviet fences (X=-4459 and Z=1998)
        no_piers = {(-4459, 1998), (-4459, 1956), (-4430, 1998)}
        self.put_fence_segment([(x, 1998) for x in range(-4459, -4428)], "south", no_piers, "north_office")
        self.put_fence_segment([(-4459, z) for z in range(1955, 1999)], "east", no_piers, "north_office")

        # 3. Seal both open triangular gable peaks on Central Village SE house (Z=2265 & Z=2276, X[-3974..-3968], Y[82..85])
        gable_rows = [
            (82, range(-3974, -3967)),
            (83, range(-3973, -3968)),
            (84, range(-3972, -3969)),
            (85, range(-3971, -3970)),
        ]
        for gz in (2265, 2276):
            for gy, xs in gable_rows:
                for gx in xs:
                    if self.orig_name((gx, gy, gz)) in AIR:
                        self.put((gx, gy, gz), state("oak_planks"))
                        self.stats["village_se_gable_sealed"] += 1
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
            plan = Phase4PolishPlan(view).build()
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
                assert write_nbt(*read_nbt(raw)) == raw

            summary = {
                "world": str(WORLD),
                "applied": False,
                "cells_changed": len(journal),
                "stats": dict(plan.stats),
            }
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-p4pol-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary

                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("svalka-phase4-polish-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                for p, raw in originals.items():
                    (backup / p.name).write_bytes(raw)
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                for p in originals:
                    os.replace(stage / p.name, p)

                actual = WorldView(WORLD)
                for p, b in plan.edits.items():
                    assert actual.block(p) == b, f"Mismatch at {p}"
                    assert actual.entities.get(p) == plan.bes.get(p), f"BE mismatch at {p}"
                final_hashes = world_hashes(WORLD)
                changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                assert final_hashes.keys() == original_hashes.keys()
                assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                if template_hashes is not None:
                    assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                summary.update(applied=True, template_unchanged=True, backup=str(backup))
                print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true")
    run(apply=ap.parse_args().apply)
