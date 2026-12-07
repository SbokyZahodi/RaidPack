"""Fourth targeted fix of the Granit road tone: turn the coarse-dirt islands
that remain inside the stone road surface into worn stone.

Zone H - the strip along STONE_ROAD_PTS (distance <= 2.25 blocks, per-segment
measurement with clamped t) where the effective surface is coarse_dirt: real
block or framed camo. Each such cell becomes cobblestone / stone / andesite /
mossy_cobblestone by h_mix(x, z).

Dry-run by default. --apply requires Minecraft closed, the deployed mod, an
exclusive session.lock, staged MCA files and recoverable SHA-256 backups.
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
    FRAME,
    INSTANCE,
    SOIL,
    STONE_ROAD_PTS,
    WORLD,
    GranitSurroundingsPlan,
    populate_skylight_clean,
)
from dress_agroprom import BACKUPS, WorldView, digest, stage_plan
from dress_granit_marsh_corridor import ensure_closed, polyline_dist, verify_deployed_mod
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

COARSE_DIRT = "minecraft:coarse_dirt"
STONE_FAMILY = {
    "minecraft:stone",
    "minecraft:cobblestone",
    "minecraft:andesite",
    "minecraft:mossy_cobblestone",
}

# Zone H is the whole road corridor: any cell within ROAD_DIST of the stone
# road polyline whose effective surface is coarse_dirt.
ZONE_H = (-5480, -5390, 2206, 2460)
ROAD_DIST = 2.25
MATERIALS = {m.split(":", 1)[1] for m in STONE_FAMILY}


def camo_name(be: dict) -> str | None:
    """Read the camo block Name from the world tuple shape: (type, {..})."""
    pair = be.get("camo")
    if not pair:
        return None
    camo = pair[1] if isinstance(pair, tuple) else pair
    if not isinstance(camo, dict):
        return None
    state_pair = camo.get("state")
    if not state_pair:
        return None
    state_dict = state_pair[1] if isinstance(state_pair, tuple) else state_pair
    if not isinstance(state_dict, dict):
        return None
    name = state_dict.get("Name")
    return name[1] if isinstance(name, tuple) else name


def h_mix(x: int, z: int) -> float:
    return (math.sin(x * 1.7 + z * 2.3) + math.cos(x * 0.9 - z * 1.9)) * 0.5


def rule_h(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.2:
        return "cobblestone"
    if mix > -0.2:
        return "stone"
    if mix > -0.6:
        return "andesite"
    return "mossy_cobblestone"


def surface_material(view: WorldView, x: int, z: int):
    """(y, orig, effective material) using WorldView.surface and framed camo."""
    y, orig = view.surface(x, z)
    if orig == "missing":
        return None
    if orig == FRAME:
        be = view.entities.get((x, y, z))
        return y, orig, (camo_name(be) if be else None)
    return y, orig, orig


def apply_zone_h(plan: GranitSurroundingsPlan, view: WorldView, materials: Counter) -> dict:
    x0, x1, z0, z1 = ZONE_H
    changed: dict[tuple[int, int], tuple[str, str | None, str]] = {}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            dist, _ = polyline_dist(x, z, STONE_ROAD_PTS)
            if dist > ROAD_DIST:
                continue
            if not plan.allowed(x, z):
                continue
            info = surface_material(view, x, z)
            if not info:
                continue
            y, orig, effective = info
            if orig not in SOIL and orig != FRAME:
                continue
            if effective != COARSE_DIRT:
                continue
            plan.clear_plants(x, z, y)
            mat = rule_h(x, z)
            kind = "frame" if orig == FRAME else "soil"
            materials[f"H:{kind}:{mat}"] += 1
            plan.set_ground_material(x, z, mat)
            changed[(x, z)] = (kind, effective, mat)
    return changed


def sample_after(plan: GranitSurroundingsPlan, x: int, z: int) -> dict:
    surf = plan.ground_surface(x, z)
    if not surf:
        return {"x": x, "z": z, "y": None, "kind": "missing", "material": None, "camo": None}
    y, orig = surf
    pos = (x, y, z)
    be = plan.bes.get(pos)
    if be:
        camo = camo_name(be)
        return {"x": x, "z": z, "y": y, "kind": "frame", "material": camo, "camo": camo}
    block = plan.edits.get(pos)
    if block is not None:
        return {"x": x, "z": z, "y": y, "kind": "soil", "material": get(block, "Name"), "camo": None}
    if orig == FRAME:
        be = plan.view.entities.get(pos)
        camo = camo_name(be) if be else None
        return {"x": x, "z": z, "y": y, "kind": "frame", "material": camo, "camo": camo}
    return {"x": x, "z": z, "y": y, "kind": "soil", "material": orig, "camo": None}


def collect_samples(plan: GranitSurroundingsPlan, changed: dict) -> list[dict]:
    samples: list[dict] = []
    for x, z in sorted(changed)[:2]:
        entry = sample_after(plan, x, z)
        entry["zone"] = "H"
        entry["before"] = changed[(x, z)][1]
        samples.append(entry)
    return samples


def build_summary(plan: GranitSurroundingsPlan, view: WorldView) -> dict:
    materials: Counter = Counter()
    changed = apply_zone_h(plan, view, materials)
    return {
        "world": str(WORLD.resolve(strict=True)),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "zones": {"H": len(changed)},
        "materials": dict(materials),
        "samples": collect_samples(plan, changed),
        "applied": False,
    }


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    try:
        summary = build_summary(plan, view)
    finally:
        plan.jar.close()

    if not 25 <= summary["zones"]["H"] <= 60:
        raise RuntimeError(f"Zone H cells out of expected range: {summary['zones']['H']}")
    if summary["block_edits"] >= 120:
        raise RuntimeError(f"Too many block edits: {summary['block_edits']}")

    for sample in summary["samples"]:
        material = sample["material"] or ""
        if material not in STONE_FAMILY:
            raise RuntimeError(f"Sample cell not in stone family: {sample}")
        if sample["before"] == material:
            raise RuntimeError(f"Sample cell did not change: {sample}")

    print("FIX_GRANIT_ROAD_DEFECTS4_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-defects4-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-defects4-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                **summary,
                "applied": True,
                "backup": str(backup),
                "light_halo_chunks": len(halo),
                "changed_files": [r.as_posix() for r in changed],
            }
            (backup / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Applied Granit road defects 4! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
