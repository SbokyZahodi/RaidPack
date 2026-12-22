"""Remove all vanilla lanterns and floating 4A overhead pipe stubs in NII Agroprom Underground Lab.

Fixes user-reported defects:
  1. Removes ALL 20 vanilla `minecraft:lantern` blocks across the underground lab
     (X=-5320..-5144, Z=2323..2616, Y=46..78), replacing ceiling/tabletop light points with
     authentic industrial ZCraft fixtures (`zcraft_decorations:deng_1` / `sfz_taidengai`)
     only where full solid support and zero 3D collisions exist, and clearing non-industrial
     post/rubble lanterns to air.
  2. Removes the two completely detached 1x1x6 floating horizontal block bars hanging in midair
     at Y=52 between the two 4A turbines (`X in (-5281, -5276), Y=52, Z=2402..2407`).

Dry-run by default; pass --apply with Minecraft closed to write safely with session.lock,
SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamp + halo update, and read-back audit.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
    AIR,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    get,
    packed_position,
    stage_plan,
    state,
)
import fix_nii_lab_strelok_pass_b as pass_b  # noqa: E402
from fix_nii_lab_strelok_pass_b import (  # noqa: E402
    PART1_PROTECTED_DOORS_AND_SAFES,
    ZCraftGeometryDB,
    run_all_assertions,
)

WORLD = INSTANCE / "saves" / "projecty-world"
BACKUP_ROOT = Path(__file__).resolve().parents[2] / "backups"

SOLID_CEILINGS = {
    "minecraft:stone_bricks",
    "minecraft:chiseled_quartz_block",
    "minecraft:gray_wool",
    "minecraft:stone",
    "minecraft:polished_deepslate",
    "minecraft:deepslate_tiles",
    "minecraft:black_concrete",
    "minecraft:smooth_stone",
    "minecraft:spruce_planks",
}


def is_in_part1(x: int, y: int, z: int) -> bool:
    return -5193 <= x <= -5145 and 2323 <= z <= 2378 and 55 <= y <= 75


class LanternPurgePlan:
    def __init__(self, view: WorldView, geom: ZCraftGeometryDB):
        self.view = view
        self.geom = geom
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def cur_be(self, pos: tuple[int, int, int]) -> dict | None:
        if pos in self.edits:
            return self.bes.get(pos)
        return self.view.entities.get(pos)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self.cur_block(pos)

    @property
    def entities(self) -> dict:
        merged = dict(self.view.entities)
        for p in self.edits:
            if p in self.bes:
                merged[p] = self.bes[p]
            else:
                merged.pop(p, None)
        return merged

    def _assert_safe(self, pos: tuple[int, int, int]):
        x, y, z = pos
        if pos in PART1_PROTECTED_DOORS_AND_SAFES or is_in_part1(x, y, z):
            raise ValueError(f"Protected Part 1 block at {pos}")
        if not (-5320 <= x <= -5144 and 46 <= y <= 78 and 2323 <= z <= 2616):
            raise ValueError(f"Out of lab bounds: {pos}")

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("minecraft:air")
        self.bes.pop(pos, None)

    def can_place_decor(self, name: str, pos: tuple[int, int, int], facing: str) -> bool:
        cells = self.geom.shape_cells(name, facing)
        for dx, dy, dz in cells:
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            if is_in_part1(*q) or q in PART1_PROTECTED_DOORS_AND_SAFES:
                return False
            if self.cur_name(q) not in AIR:
                return False
        if name == "deng_1":
            above = self.cur_name((pos[0], pos[1] + 1, pos[2]))
            if above not in SOLID_CEILINGS:
                return False
        elif name == "sfz_taidengai":
            below = self.cur_name((pos[0], pos[1] - 1, pos[2]))
            if below not in SOLID_CEILINGS:
                return False
        return True

    def place_decor(self, name: str, pos: tuple[int, int, int], facing: str):
        if not self.can_place_decor(name, pos, facing):
            raise ValueError(f"Cannot place {name}({facing}) at {pos}")
        cells = self.geom.shape_cells(name, facing)
        origin_packed = packed_position(pos)
        for dx, dy, dz in cells:
            q = (pos[0] + dx, pos[1] + dy, pos[2] + dz)
            self._assert_safe(q)
            if (dx, dy, dz) == (0, 0, 0):
                self.edits[q] = state(f"zcraft_decorations:{name}", facing=facing)
                self.bes.pop(q, None)
            else:
                self.edits[q] = state("zcraft_decorations:collision_proxy")
                self.bes[q] = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, origin_packed),
                }

    def build(self):
        # 1. Remove ALL vanilla lanterns/soul_lanterns across the entire underground lab
        lantern_positions: list[tuple[int, int, int]] = []
        for x in range(-5320, -5143):
            for z in range(2323, 2617):
                for y in range(46, 78):
                    n = self.cur_name((x, y, z))
                    if n in ("minecraft:lantern", "minecraft:soul_lantern"):
                        lantern_positions.append((x, y, z))
                        self.put_air((x, y, z))
                        self.stats["lanterns_removed"] += 1

        # Industrial replacements for key functional light positions
        deng_targets: list[tuple[tuple[int, int, int], str]] = [
            # East Tunnel West Portal
            ((-5256, 52, 2461), "east"),
            # East Tunnel Pipe Chamber
            ((-5236, 52, 2461), "north"),
            ((-5235, 52, 2467), "north"),
            # East Tunnel Collapse ceiling
            ((-5207, 52, 2465), "north"),
            # East Tunnel Barricade
            ((-5174, 52, 2453), "north"),
            # Strelok Shaft approach ceiling
            ((-5232, 52, 2522), "north"),
            # 92m Drainage Gallery ceiling & niches
            ((-5149, 67, 2387), "east"),
            ((-5151, 66, 2397), "east"),
            ((-5151, 66, 2418), "east"),
            ((-5148, 67, 2435), "east"),
        ]
        for pos, pref_fac in deng_targets:
            placed = False
            for fac in (pref_fac, "north", "east", "south", "west"):
                if self.can_place_decor("deng_1", pos, fac):
                    self.place_decor("deng_1", pos, fac)
                    self.stats["deng1_placed"] += 1
                    placed = True
                    break
            if not placed:
                self.stats["deng1_skipped_clearance"] += 1

        # Strelok Stash Soviet desk lamps on spruce plank tables (replaces tabletop lanterns)
        for pos, fac in [
            ((-5224, 56, 2518), "east"),
            ((-5215, 56, 2527), "north"),
        ]:
            if self.can_place_decor("sfz_taidengai", pos, fac):
                self.place_decor("sfz_taidengai", pos, fac)
                self.stats["desk_lamps_placed"] += 1

        # 2. Remove the two completely detached floating 1x1x6 horizontal overhead bars in 4A
        #    (X in (-5281, -5276), Y=52, Z=2402..2407 — hovering in midair between the turbines)
        for x in (-5281, -5276):
            for z in range(2402, 2408):
                pos = (x, 52, z)
                if self.cur_name(pos) in ("minecraft:black_concrete", "minecraft:nether_bricks"):
                    self.put_air(pos)
                    self.stats["floating_4a_bar_removed"] += 1


def verify_world_state(source, geom: ZCraftGeometryDB, label: str = "PLAN") -> dict:
    is_plan = hasattr(source, "cur_name")
    bname = source.cur_name if is_plan else (lambda p: get(source.block(p), "Name"))

    lanterns = []
    for x in range(-5320, -5143):
        for z in range(2323, 2617):
            for y in range(46, 78):
                if bname((x, y, z)) in ("minecraft:lantern", "minecraft:soul_lantern"):
                    lanterns.append((x, y, z))
    if lanterns:
        raise AssertionError(f"[{label}] Remaining vanilla lanterns: {lanterns}")

    floating_bars = []
    for x in (-5281, -5276):
        for z in range(2402, 2408):
            if bname((x, 52, z)) not in AIR:
                floating_bars.append(((x, 52, z), bname((x, 52, z))))
    if floating_bars:
        raise AssertionError(f"[{label}] Remaining floating 4A bars: {floating_bars}")

    global_report = run_all_assertions(source, geom, label=label)
    return {
        "vanilla_lanterns_remaining": 0,
        "floating_4a_bars_remaining": 0,
        "global_assertions": global_report,
    }


def backup_regions(world: Path, regions: set[tuple[int, int]], plan: LanternPurgePlan) -> tuple[Path, dict[str, str]]:
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    bdir = BACKUP_ROOT / f"nii-lab-purge-lanterns-{stamp}"
    (bdir / "region").mkdir(parents=True, exist_ok=True)
    before_hashes = {}
    for rx, rz in sorted(regions):
        rname = f"r.{rx}.{rz}.mca"
        src = world / "region" / rname
        dst = bdir / "region" / rname
        shutil.copy2(src, dst)
        before_hashes[rname] = digest(dst)
    journal = [
        {"pos": list(p), "old": get(plan.view.block(p), "Name"), "new": get(st, "Name")}
        for p, st in sorted(plan.edits.items())
    ]
    with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as fh:
        json.dump(journal, fh, ensure_ascii=False)
    (bdir / "manifest.json").write_text(
        json.dumps({"created_utc": stamp, "world": str(world), "before_hashes": before_hashes}, indent=2),
        encoding="utf-8",
    )
    return bdir, before_hashes


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = LanternPurgePlan(view, geom)
    plan.build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab Lantern Purge & 4A Floating Bar Fix ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    print(f"  Stats: {dict(plan.stats)}")

    report = verify_world_state(plan, geom, label="PLAN")
    print(f"  PLAN VERIFY: PASS (lanterns=0, floating_4a_bars=0, part1={report['global_assertions']['part1_protected_intact']}, props={report['global_assertions']['total_lower_and_stash_props_audited']}, overlaps=0)")

    if not args.apply:
        return

    lock_fd = pass_b.acquire_session_lock(WORLD)
    try:
        bdir, before_hashes = backup_regions(WORLD, regions, plan)
        with tempfile.TemporaryDirectory(prefix="nii-lab-lanterns-") as tmp:
            stage_dir = Path(tmp)
            paths, _changed = stage_plan(plan, stage_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = stage_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in chunks if cx // 32 == rx and cz // 32 == rz}
                halo = {
                    (cx + dx, cz + dz)
                    for cx, cz in r_chunks
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz
                }
                pass_b.patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            replaced: list[str] = []
            try:
                for rname, staged_file in staged_files:
                    target = WORLD / "region" / rname
                    if digest(target) != before_hashes[rname]:
                        raise RuntimeError(f"Region {rname} changed externally!")
                    tmp_target = target.with_suffix(".mca.tmp")
                    shutil.copy2(staged_file, tmp_target)
                    os.replace(tmp_target, target)
                    replaced.append(rname)
            except BaseException:
                for rname in replaced:
                    shutil.copy2(bdir / "region" / rname, WORLD / "region" / rname)
                raise
    finally:
        pass_b.release_session_lock(lock_fd)

    # Read-back verification
    rb_view = WorldView(WORLD)
    mismatches = 0
    for pos, expected in plan.edits.items():
        if rb_view.block(pos) != expected:
            mismatches += 1
    if mismatches:
        raise AssertionError(f"Read-back mismatches: {mismatches}")
    rb_report = verify_world_state(rb_view, geom, label="READ-BACK")
    print("APPLIED & READ-BACK VERIFIED!")
    print(f"  Backup: {bdir}")
    print(f"  READ-BACK VERIFY: PASS (lanterns=0, floating_4a_bars=0, part1={rb_report['global_assertions']['part1_protected_intact']}, props={rb_report['global_assertions']['total_lower_and_stash_props_audited']}, overlaps=0)")


if __name__ == "__main__":
    main()
