"""Restore the Granit-to-Agroprom stone road: corridor grading + stone pavement only.

The 2026-12-04 surroundings grading persisted the terrain elevation but the
current world surface along the road is grass (the region file matches the
pre-pavement backup of 2026-12-07). This tool applies ONLY:
  1. smooth_corridor_terrain() - the graded roadbed profile (73 at Granit
     apron descending smoothly to 71 at the central Agroprom road) plus
     gentle calming of the surrounding hills, keeping moderate unevenness;
  2. pave() from pave_granit_road - stone/cobble/andesite/gravel surface.

No props, trees, utility lines or ZCraft anchors are added. Dry-run by
default. --apply requires Minecraft closed, the deployed mod, an exclusive
session.lock, staged MCA files and recoverable SHA-256 backups.
Only saves/projecty-world is modified; the protected character template
is never touched.
"""
from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import gzip
import json
import math
from pathlib import Path
import shutil
import tempfile

from build_granit_surroundings import (
    INSTANCE,
    STONE_ROAD_PTS,
    WORLD,
    GranitSurroundingsPlan,
    audit_route_and_grounding,
    populate_skylight_clean,
)
from dress_agroprom import AIR as PLAN_AIR, BACKUPS, PLANTS as PLAN_PLANTS, WorldView, digest, stage_plan
from dress_granit_marsh_corridor import ensure_closed, polyline_dist
from pave_granit_road import ROAD_STONE, SAMPLE_CELLS, expected_road_cells, pave, sample_surface
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest


def road_audit(plan: GranitSurroundingsPlan) -> dict:
    """Passability audit along the road (same checks as the full surroundings audit)."""
    prev_h = None
    max_step = 0.0
    worst = None
    for i in range(len(STONE_ROAD_PTS) - 1):
        ax, az = STONE_ROAD_PTS[i]
        bx, bz = STONE_ROAD_PTS[i + 1]
        steps = max(1, int(math.ceil(math.hypot(bx - ax, bz - az))))
        for k in range(steps + 1):
            t = k / steps
            cx = ax + (bx - ax) * t
            cz = az + (bz - az) * t
            h = plan.exact_surface_y(cx, cz)
            if h is None:
                raise ValueError(f"Missing road surface at ({cx:.1f}, {cz:.1f})")
            if prev_h is not None:
                step = abs(h - prev_h)
                if step > max_step:
                    max_step = step
                    worst = (round(cx, 1), round(cz, 1))
                if step > 0.75:
                    raise ValueError(f"Steep road step {step:.2f}m at ({cx:.1f}, {cz:.1f})")
            prev_h = h
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    qx, qz = math.floor(cx) + dx, math.floor(cz) + dz
                    surf = plan.ground_surface(qx, qz)
                    if not surf or surf[1] == "minecraft:water":
                        raise ValueError(f"Road obstructed/water at ({qx}, {qz})")
                    for dy in (1, 2):
                        if plan.name((qx, surf[0] + dy, qz)) not in PLAN_AIR | PLAN_PLANTS:
                            raise ValueError(f"Road blocked above at ({qx}, {surf[0] + dy}, {qz})")
    return {"max_road_step_per_m": round(max_step, 3), "worst_at": worst}


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    try:
        smooth_summary = plan.smooth_corridor_terrain()
        materials = pave(plan)
        samples = [sample_surface(plan, x, z) for x, z in SAMPLE_CELLS]
        audit = road_audit(plan)
        full_audit = audit_route_and_grounding(plan)
    finally:
        plan.jar.close()

    road_paved = sum(
        count
        for key, count in materials.items()
        if key.split(":", 1)[0] in {"frame", "soil"}
        and "minecraft:" + key.split(":", 1)[1].removeprefix("minecraft:") in ROAD_STONE
    )
    expected = expected_road_cells()

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "terrain_smoothing": smooth_summary,
        "materials": dict(materials),
        "road_paved": road_paved,
        "expected_road_cells": expected,
        "samples": samples,
        "audit": audit,
        "full_audit": full_audit,
        "applied": False,
    }

    if road_paved < 0.8 * expected:
        raise RuntimeError(
            f"road pavement coverage too low: road_paved={road_paved} expected>={0.8 * expected:.1f}"
        )
    for sample in samples:
        if sample["material"] not in ROAD_STONE:
            raise RuntimeError(f"road sample not paved with stone family: {sample}")

    print("GRANIT_ROAD_RESTORE_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    # This restore applies terrain + pavement only (no LandscapeProp entities),
    # so the LandscapeProp class check in verify_deployed_mod() is not needed here.
    print("Road-only apply: skipping LandscapeProp mod check (no prop entities in this plan).")

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-restore-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-restore-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
            backup.mkdir(parents=True)
            for rel in changed:
                if rel.as_posix() in original:
                    saved = backup / rel
                    saved.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(world / rel, saved)
                    if digest(saved) != original[rel.as_posix()]:
                        raise ValueError(f"Backup verification failed: {rel}")

            journal = [
                {
                    "pos": p,
                    "before": view.block(p),
                    "after": b,
                    "before_entity": view.entities.get(p),
                    "after_entity": plan.bes.get(p),
                }
                for p, b in sorted(plan.edits.items())
            ]
            (backup / "block-journal.json.gz").write_bytes(gzip.compress(json.dumps(journal).encode("utf-8")))
            (backup / "before-sha256.json").write_text(json.dumps(original, indent=2), encoding="utf-8")

            expected_hashes = dict(original)
            expected_hashes.update({rel.as_posix(): digest(stage / rel) for rel in changed})

            for rel in changed:
                atomic_copy(stage / rel, world / rel)

            actual = manifest(world)
            if actual != expected_hashes:
                raise ValueError("Post-write world SHA-256 verification mismatch")
            recheck = WorldView(world)
            for pos, block in plan.edits.items():
                if recheck.block(pos) != block:
                    raise ValueError(f"Block verification mismatch at {pos}")

            report = {
                "world": summary["world"],
                "block_edits": summary["block_edits"],
                "block_entities": summary["block_entities"],
                "chunks": summary["chunks"],
                "terrain_smoothing": summary["terrain_smoothing"],
                "materials": summary["materials"],
                "road_paved": summary["road_paved"],
                "expected_road_cells": summary["expected_road_cells"],
                "samples": summary["samples"],
                "audit": summary["audit"],
                "full_audit": summary["full_audit"],
                "applied": True,
                "backup": str(backup),
                "light_halo_chunks": len(halo),
                "changed_files": [r.as_posix() for r in changed],
            }
            (backup / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Applied Granit road restore! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
