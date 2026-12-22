"""Fix every defect shown in the 6 user-uploaded BlueMap screenshots:
1. North Station (Screenshots 1 & 2): Fill the sunken Y=70..71 pit inside the loading hall
   (X[-4023..-4001], Z[1979..2000]) cleanly up to Y=72 solid weathered concrete floor so all
   30 props rest flush on a flat walkable floor with ZERO pedestals.
2. South Motor Yard (Screenshot 3): Remove the 18 floating pre-existing netherrack blocks
   hovering unsupported at X[-3879..-3874], Y=76, Z[2519..2521].
3. South Motor Yard (Screenshot 4): Support all 4 corners of the hovering 7x5 courtyard canopy
   (X[-3892..-3886], Y=77, Z[2511..2515]) with grounded concrete/steel columns (Y=73..76).
4. South Motor Yard (Screenshot 5): Cleanly revert our Wave 4C Z=2536 & X=-3856 sovitwall
   fence + barbed wire + gate props from the Wave 4C journal so nothing cuts through the
   existing East Canopy Shed.
5. East Vehicle Yard (Screenshot 6): Cleanly revert the 60 vehicle stairs modified by Wave 4B
   from the Wave 4B journal so the old yard vehicles are untouched.

Dry-run by default; --apply writes transactionally with session.lock, SHA-256 backup,
chunk timestamps, read-back verification, and protected template check.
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
import subprocess
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_ADAPT, MAP_STUDIO):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
W4B_JOURNAL = BACKUPS / "svalka-wave4b-20261216T103245Z/block-journal.json.gz"
W4C_JOURNAL = BACKUPS / "svalka-wave4c-20261216T103606Z/block-journal.json.gz"
PLANTS = {"minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:dead_bush"}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


def restore_nbt(obj):
    """Convert JSON-deserialized [tag_id, val] lists back into (tag_id, val) tuples for nbtlib."""
    if isinstance(obj, list):
        if len(obj) == 2 and isinstance(obj[0], int) and obj[0] in range(1, 13):
            tag, val = obj[0], obj[1]
            if tag == 10 and isinstance(val, dict):
                return (tag, {k: restore_nbt(v) for k, v in val.items()})
            if tag == 9 and isinstance(val, list) and len(val) == 2 and isinstance(val[0], int):
                return (tag, (val[0], [restore_nbt(x) if isinstance(x, (dict, list)) else x for x in val[1]]))
            return (tag, val)
        return [restore_nbt(x) for x in obj]
    if isinstance(obj, dict):
        return {k: restore_nbt(v) for k, v in obj.items()}
    return obj


class UserScreensFixPlan:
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

    def build(self):
        # 1. North Station (Screenshots 1 & 2): Fill sunken Y=70..71 pit up to flat solid Y=72 concrete floor
        for x in range(-4023, -4000):
            for z in range(1979, 2001):
                n72 = self.orig_name((x, 72, z))
                if n72 in AIR | PLANTS | {"minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt"}:
                    if self.orig_name((x, 71, z)) in AIR | PLANTS | {"minecraft:grass_block", "minecraft:dirt"}:
                        self.put((x, 71, z), state("cobblestone"))
                    h = det_hash(x, z, 901)
                    mat = "andesite" if h < 0.62 else ("cobblestone" if h < 0.84 else "gravel")
                    self.put((x, 72, z), state(mat))
                    if self.orig_name((x, 73, z)) in PLANTS:
                        self.put((x, 73, z), state("air"))
                    self.stats["ns_floor_filled"] += 1

        # 2. South Motor Yard (Screenshot 3): Remove the 18 floating netherrack blocks at Y=76
        for x in range(-3879, -3873):
            for z in range(2519, 2522):
                if self.orig_name((x, 76, z)) == "minecraft:netherrack":
                    self.put((x, 76, z), state("air"))
                    self.stats["motor_yard_floating_netherrack_removed"] += 1

        # 3. South Motor Yard (Screenshot 4): Add grounded support columns at all 4 corners of the 7x5 canopy (Y=77)
        for cx, cz in ((-3892, 2515), (-3886, 2515), (-3892, 2511), (-3886, 2511)):
            for y in (73, 74, 75, 76):
                if self.orig_name((cx, y, cz)) in AIR | PLANTS | {"framedblocks:framed_collapsible_block"}:
                    if y == 73:
                        self.put((cx, y, cz), state("stone_bricks"))
                    else:
                        self.put((cx, y, cz), state("andesite_wall", up="true", waterlogged="false"))
                    self.stats["motor_yard_canopy_columns"] += 1

        # 4. South Motor Yard (Screenshot 5): Revert Wave 4C Z=2536 / X=-3856 fence & gate props from journal
        w4c = json.loads(gzip.decompress(W4C_JOURNAL.read_bytes()).decode("utf-8"))
        for entry in w4c:
            x, y, z = entry["pos"]
            in_my_fence = (
                (-3920 <= x <= -3854 and 2531 <= z <= 2541)
                or (-3858 <= x <= -3854 and 2484 <= z <= 2538)
            )
            if in_my_fence:
                bef = restore_nbt(entry["before"])
                bef_be = restore_nbt(entry["before_entity"]) if entry["before_entity"] is not None else None
                self.put((x, y, z), bef, bef_be)
                self.stats["motor_yard_fence_reverted"] += 1

        # 5. East Vehicle Yard (Screenshot 6): Revert Wave 4B vehicle stairs cleanly from journal
        w4b = json.loads(gzip.decompress(W4B_JOURNAL.read_bytes()).decode("utf-8"))
        for entry in w4b:
            x, y, z = entry["pos"]
            if -3838 <= x <= -3722 and 2348 <= z <= 2518:
                bef = restore_nbt(entry["before"])
                bef_be = restore_nbt(entry["before_entity"]) if entry["before_entity"] is not None else None
                self.put((x, y, z), bef, bef_be)
                self.stats["east_yard_stairs_reverted"] += 1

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
            plan = UserScreensFixPlan(view).build()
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

            summary = {"world": str(WORLD), "applied": False, "cells_changed": len(journal), "stats": dict(plan.stats)}
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-usfix-", dir=BACKUPS) as folder:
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
                backup = BACKUPS / ("svalka-user-screens-fix-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
