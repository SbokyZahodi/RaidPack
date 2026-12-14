"""Replace NII Complex's cubic Minecraft-block PO-2 perimeter fence with the authentic
3D volumetric Soviet concrete fence used around the Agroprom safezone base:
  - Y=71..72: zcraft_decorations:sovitwallbot
  - Y=73:     zcraft_decorations:sovitwalltop
  - Y=74:     zcraft_decorations:sfz_tiesiwang (3D concertina barbed wire)
  - Y=75:     zcraft_decorations:collision_proxy (linked via Origin BlockPos long)
  - Corners & breach/gate end-piers: stone_bricks (Y=71..73) + 3/16 beveled stone_bricks cap (Y=74)

Strictly preserves:
  - Main East Vehicle Gate battered piers at (-5031, 2334) and (-5031, 2342) and open gate lane
  - Railway crossing (X=-5031, Z=2318..2324) & pedestrian gap (X=-5120, Z=2314..2316)
  - East KPP guardhouse (X=-5032..-5028, Z=2345..2352)
  - West breach (X=-5160, Z=2370..2372) & South breach (Z=2392, X=-5112..-5110) + rubble piles
  - All living trees, storage tanks, tractor, train, buildings, and existing ZCraft props.

Dry-run by default; --apply writes safely with session.lock, staged MCA verification,
MCA chunk timestamp updates, read-back verification, and SHA-256 backup.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time

from dress_agroprom import AIR, BACKUPS, INSTANCE, WorldView, digest, stage_plan, state
from nbtlib import get
from rebuild_granit_spine import make_collapsible_be, make_collapsible_state

WORLD = INSTANCE / "saves/projecty-world"

OLD_FENCE_MATS = {
    "minecraft:brown_terracotta",
    "minecraft:gray_wool",
    "minecraft:cyan_concrete",
    "minecraft:magenta_wool",
    "minecraft:cobblestone",
    "minecraft:cobblestone_slab",
    "minecraft:stone_bricks",
    "minecraft:chiseled_stone_bricks",
    "minecraft:stone_brick_slab",
    "minecraft:smooth_stone_slab",
    "minecraft:iron_bars",
    "framedblocks:framed_collapsible_block",
}

FACING_BYTE = {"north": 2, "south": 3, "west": 4, "east": 5}


def blockpos_as_long(x: int, y: int, z: int) -> int:
    val = ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF)
    return val - (1 << 64) if val >= (1 << 63) else val


class NiiSovietFencePlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def is_protected(self, pos: tuple[int, int, int]) -> bool:
        n = self.orig_name(pos)
        if n in AIR or n in OLD_FENCE_MATS:
            return False
        return True

    def put_block(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        self.edits[pos] = blk
        if be is not None:
            self.bes[pos] = be
        else:
            self.bes.pop(pos, None)

    def place_pier(self, x: int, z: int):
        for y in (71, 72, 73):
            self.put_block((x, y, z), state("stone_bricks"))
        if self.orig_name((x, 74, z)) in (AIR | OLD_FENCE_MATS):
            self.put_block(
                (x, 74, z),
                make_collapsible_state("up"),
                make_collapsible_be(x, 74, z, "stone_bricks", "up", (3, 3, 3, 3)),
            )
        if self.orig_name((x, 75, z)) == "zcraft_decorations:collision_proxy":
            self.put_block((x, 75, z), state("air"))
        self.stats["corner_and_end_piers"] += 1

    def place_panel(self, x: int, z: int, axis: str, with_wire: bool = True):
        facing = "north" if axis == "x" else "east"
        self.put_block((x, 71, z), state("zcraft_decorations:sovitwallbot", facing=facing))
        self.put_block((x, 72, z), state("zcraft_decorations:sovitwallbot", facing=facing))
        self.put_block((x, 73, z), state("zcraft_decorations:sovitwalltop", facing=facing))
        self.stats["sovitwall_columns"] += 1

        # Add 3D concertina barbed wire + collision_proxy ONLY if Y=74 and Y=75 are free / old fence caps!
        can_wire = (
            with_wire
            and self.orig_name((x, 74, z)) in (AIR | OLD_FENCE_MATS)
            and self.orig_name((x, 75, z)) in AIR
        )
        if can_wire:
            self.put_block((x, 74, z), state("zcraft_decorations:sfz_tiesiwang", facing=facing))
            self.put_block(
                (x, 75, z),
                state("zcraft_decorations:collision_proxy"),
                {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, x),
                    "y": (3, 75),
                    "z": (3, z),
                    "keepPacked": (1, 0),
                    "Facing": (1, FACING_BYTE[facing]),
                    "Origin": (4, blockpos_as_long(x, 74, z)),
                    "BlockName": (8, "sfz_tiesiwang"),
                },
            )
            self.stats["barbed_wire_panels"] += 1
        elif self.orig_name((x, 74, z)) in OLD_FENCE_MATS:
            self.put_block((x, 74, z), state("air"))

    def build(self):
        # Exact NII perimeter segments matching rework_nii_perimeter_studio.py
        west_breach = {(-5160, 2370), (-5160, 2371), (-5160, 2372)}
        south_breach = {(-5112, 2392), (-5111, 2392), (-5110, 2392)}
        # Preserve railway (Z=2318..2324), Main East Vehicle Gate & battered piers (Z=2334..2342), and KPP (Z=2343..2352)
        east_skip = (
            {(-5031, z) for z in range(2318, 2325)}
            | {(-5031, z) for z in range(2334, 2353)}
        )

        segments: list[tuple[str, list[tuple[int, int]], set[tuple[int, int]]]] = [
            ("z", [(-5160, z) for z in range(2313, 2383)], west_breach),            # 1. West wall
            ("x", [(x, 2313) for x in range(-5160, -5119)], set()),                 # 2. North-West wall
            ("x", [(x, 2316) for x in range(-5119, -5030)], set()),                 # 3. North-East wall
            ("z", [(-5031, z) for z in range(2316, 2401)], east_skip),              # 4. East wall
            ("x", [(x, 2346) for x in range(-5027, -5022)], set()),                 # 5. East KPP L-wing (X)
            ("z", [(-5023, z) for z in range(2343, 2347)], set()),                  # 6. East KPP L-wing (Z)
            ("x", [(x, 2400) for x in range(-5041, -5030)], set()),                 # 7. South-East jog (X)
            ("z", [(-5041, z) for z in range(2400, 2412)], set()),                  # 8. South-East jog (Z)
            ("x", [(x, 2411) for x in range(-5085, -5040)], set()),                 # 9. South-East main (X)
            ("z", [(-5085, z) for z in range(2392, 2412)], set()),                  # 10. South step (Z)
            ("x", [(x, 2392) for x in range(-5135, -5084)], south_breach),          # 11. South-Mid (X)
            ("z", [(-5135, z) for z in range(2382, 2393)], set()),                  # 12. South-West step (Z)
            ("x", [(x, 2382) for x in range(-5160, -5134)], set()),                 # 13. South-West (X)
        ]

        # Collect all perimeter points and identify true corners / endpoints / breach-flank piers
        points: dict[tuple[int, int], str] = {}
        piers: set[tuple[int, int]] = set()
        for axis, pts, skip in segments:
            n = len(pts)
            for idx, pt in enumerate(pts):
                if pt in skip:
                    continue
                if pt in points:
                    # Intersection of two orthogonal segments -> corner pier!
                    piers.add(pt)
                else:
                    points[pt] = axis
                is_end = idx == 0 or idx == n - 1
                prev_skip = idx > 0 and pts[idx - 1] in skip
                next_skip = idx < n - 1 and pts[idx + 1] in skip
                if is_end or prev_skip or next_skip:
                    piers.add(pt)

        # Avoid turning the cell right next to the battered East gate pier (-5031, 2333) into a bulky double-pier!
        # Let (-5031, 2333) be a clean volumetric sovitwall panel plugging straight into our battered gate pier (-5031, 2334)!
        piers.discard((-5031, 2333))
        # Also let (-5027, 2346) plug cleanly into the East KPP wall (-5028, 2346)
        piers.discard((-5027, 2346))

        for (x, z), axis in sorted(points.items()):
            # Safety: skip if any tree, railway, building block, or existing non-fence prop occupies Y=71..73
            if any(self.is_protected((x, y, z)) for y in (71, 72, 73)):
                self.stats["skipped_protected"] += 1
                continue
            # Ensure solid concrete footing at Y=70
            if self.orig_name((x, 70, z)) in AIR:
                self.put_block((x, 70, z), state("chiseled_stone_bricks"))

            if (x, z) in piers:
                self.place_pier(x, z)
            else:
                self.place_panel(x, z, axis, with_wire=True)

        # Keep only real diffs
        self.edits = {
            p: b
            for p, b in self.edits.items()
            if b != self.view.block(p) or self.bes.get(p) != self.view.entities.get(p)
        }
        self.bes = {p: b for p, b in self.bes.items() if p in self.edits}
        return self


def run(apply: bool = False):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = NiiSovietFencePlan(view).build()
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="nii-soviet-fence-stage-", dir=BACKUPS) as tmp:
                paths, chunks = stage_plan(plan, Path(tmp), compact_palette=True)
                now_ts = int(time.time())
                for path in sorted(paths):
                    staged_file = Path(tmp) / Path(path).name
                    raw = bytearray(staged_file.read_bytes())
                    rx_rz = Path(path).stem.split(".")
                    reg_x, reg_z = int(rx_rz[1]), int(rx_rz[2])
                    for cx, cz in chunks:
                        if cx >> 5 == reg_x and cz >> 5 == reg_z:
                            idx = (cx & 31) + (cz & 31) * 32
                            if struct.unpack_from(">I", raw, idx * 4)[0] != 0:
                                struct.pack_into(">I", raw, 4096 + idx * 4, now_ts)
                    staged_file.write_bytes(raw)
                staged = {p: digest(Path(tmp) / Path(p).name) for p in paths}
                summary = {
                    "world": str(WORLD),
                    "location": "НИИ «Агропром» — объёмный советский забор периметра (как у базы)",
                    "regions": sorted(Path(p).name for p in paths),
                    "block_cells": len(plan.edits),
                    "block_entities": len(plan.bes),
                    "chunks": len(chunks),
                    "stats": dict(plan.stats),
                    "applied": False,
                    "game_tested": False,
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                    return summary

                stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
                backup = BACKUPS / f"projecty-nii-soviet-fence-{stamp}"
                backup.mkdir(parents=True, exist_ok=False)
                originals = {}
                for path in sorted(paths):
                    source = Path(path)
                    originals[path] = digest(source)
                    assert originals[path] == hashlib.sha256(view.regions[source]).hexdigest()
                    target = backup / "region" / source.name
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(source, target)
                    assert digest(target) == originals[path]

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
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal).encode("utf-8"))
                )
                summary.update(backup=str(backup), original_sha256=originals)
                report = backup / "report.json"
                report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")

                try:
                    for path in sorted(paths):
                        assert digest(Path(path)) == originals[path], "World changed during staging"
                    for path in sorted(paths):
                        os.replace(Path(tmp) / Path(path).name, path)
                    assert all(digest(Path(p)) == sha for p, sha in staged.items())
                    verify_view = WorldView(WORLD)
                    for pos, expected_block in plan.edits.items():
                        assert verify_view.block(pos) == expected_block, f"Block mismatch at {pos}"
                        assert verify_view.entities.get(pos) == plan.bes.get(pos), f"BE mismatch at {pos}"
                    summary.update(applied=True, final_sha256=staged, readback_verified=True)
                    report.write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
                except BaseException:
                    for path in paths:
                        shutil.copy2(backup / "region" / Path(path).name, path)
                        assert digest(Path(path)) == originals[path]
                    raise

                print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Apply volumetric Soviet fence to NII perimeter")
    run(parser.parse_args().apply)
