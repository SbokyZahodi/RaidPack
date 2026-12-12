"""Transactional fix for all 6 real floating/overhanging ZCraft props found by audit_floating_props.py on Agroprom.

Fixes:
  1. NII north barrel (-5054, 71, 2337): replace snow layer under it (-5054, 70, 2337) with cobblestone.
  2. Base floating radio (-5394, 72, 2706): shift onto the actual tabletop (-5396, 72, 2706) of sfz_zhuozi (-5395, 71, 2706).
  3. NW floating stop sign (-5468, 74, 2202): lower 1 block onto the stone road (-5468, 73, 2202) + proxy at y=74.
  4. Helicopter cockpit computer (-5121, 67, 2207): place rusted steel console support (cyan_terracotta) underneath at y=66.
  5. Carousel western barbed wire (-4920, 82, 2568, south): ground both overhanging Z ends (2567 & 2569) on solid coarse_dirt.
  6. Carousel western barbed wire (-4924, 81, 2549, east): ground both overhanging X ends (-4925 & -4923) on solid coarse_dirt.
"""
from __future__ import annotations

import argparse
import gzip
import json
import os
import shutil
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import INSTANCE, WorldView, digest, stage_plan, state, verify_changed  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
BACKUPS = REPO_ROOT / "_dev/backups"


def ensure_minecraft_closed():
    ps = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    proc = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(ps), "-CheckOnly"],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"Minecraft appears to be running:\n{proc.stdout}\n{proc.stderr}")


class FloatingFixPlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}

    def put(self, pos: tuple[int, int, int], block: dict):
        self.edits[pos] = block
        self.bes.pop(pos, None)

    def build(self):
        # 1. NII north barrel: snow -> cobblestone at (-5054, 70, 2337)
        assert get(self.view.block((-5054, 71, 2337)), "Name") == "zcraft_decorations:sfz_youtong"
        assert get(self.view.block((-5054, 70, 2337)), "Name") == "minecraft:snow"
        self.put((-5054, 70, 2337), state("cobblestone"))

        # 2. Base floating radio: move (-5394, 72, 2706) -> (-5396, 72, 2706) onto sfz_zhuozi tabletop
        radio = self.view.block((-5394, 72, 2706))
        assert get(radio, "Name") == "zcraft_decorations:sfz_shouyinji"
        assert get(self.view.block((-5396, 72, 2706)), "Name") == "minecraft:air"
        self.put((-5394, 72, 2706), state("air"))
        self.put((-5396, 72, 2706), radio)

        # 3. NW floating stop sign: lower (-5468, 74, 2202) -> y=73, proxy y=75 -> y=74
        sign = self.view.block((-5468, 74, 2202))
        proxy = self.view.block((-5468, 75, 2202))
        assert get(sign, "Name") == "zcraft_decorations:sfz_stopbiaozhi"
        assert get(self.view.block((-5468, 73, 2202)), "Name") == "minecraft:air"
        self.put((-5468, 73, 2202), sign)
        self.put((-5468, 74, 2202), proxy)
        self.put((-5468, 75, 2202), state("air"))

        # 4. Helicopter cockpit computer: add cyan_terracotta console pedestal at (-5121, 66, 2207)
        assert get(self.view.block((-5121, 67, 2207)), "Name") == "zcraft_decorations:sfz_diannao"
        assert get(self.view.block((-5121, 66, 2207)), "Name") == "minecraft:air"
        self.put((-5121, 66, 2207), state("cyan_terracotta"))

        # 5. Carousel barbed wire (-4920, 82, 2568, south): ground ends at z=2567 & z=2569 on coarse_dirt
        assert get(self.view.block((-4920, 82, 2568)), "Name") == "zcraft_decorations:sfz_cstiesiwang"
        self.put((-4920, 81, 2567), state("coarse_dirt"))
        self.put((-4920, 81, 2569), state("coarse_dirt"))

        # 6. Carousel barbed wire (-4924, 81, 2549, east): ground ends at x=-4925 & x=-4923 on coarse_dirt
        assert get(self.view.block((-4924, 81, 2549)), "Name") == "zcraft_decorations:sfz_cstiesiwang"
        self.put((-4925, 80, 2549), state("coarse_dirt"))
        self.put((-4923, 80, 2549), state("coarse_dirt"))


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = FloatingFixPlan(view)
            plan.build()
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

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="float-fix-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(stage / Path(raw).name, [c for c in changes if view.originals[c][0] == raw])
                summary = {
                    "applied": False,
                    "cells_changed": len(journal),
                    "regions": sorted(Path(r).name for r in paths),
                }
                if not apply:
                    print("DRY_RUN_VERIFIED", json.dumps(summary))
                    return summary

                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("agroprom-floating-props-fix-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                for p, raw in originals.items():
                    (backup / p.name).write_bytes(raw)
                (backup / "block-journal.json.gz").write_bytes(gzip.compress(json.dumps(journal).encode("utf-8")))

                replaced = []
                try:
                    for p in originals:
                        fd, tmp = tempfile.mkstemp(prefix=".flt-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as f:
                                f.write((stage / p.name).read_bytes())
                                f.flush()
                                os.fsync(f.fileno())
                            os.replace(tmp, p)
                            replaced.append(p)
                        finally:
                            if Path(tmp).exists():
                                Path(tmp).unlink()

                    actual = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert actual.block(p) == b, f"Block mismatch at {p}"
                        assert actual.entities.get(p) == plan.bes.get(p), f"BE mismatch at {p}"
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, backup=str(backup), template_unchanged=True)
                    (backup / "report.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup / p.name, p)
                    raise
                print("APPLIED_AND_VERIFIED", json.dumps(summary))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()
    run(apply=args.apply)
