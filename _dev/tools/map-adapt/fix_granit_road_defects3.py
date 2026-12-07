"""Third targeted fix of the Granit road tone: cool the east yard gravel and
dilute bright yard slabs with darker worn variants.

Zone F - eastern pad behind the checkpoint: part of the gravel becomes grey stone.
Zone G - yard slabs: part of stone/cobblestone becomes darker variants.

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
    WORLD,
    GranitSurroundingsPlan,
    populate_skylight_clean,
)
from dress_agroprom import BACKUPS, WorldView, digest, stage_plan
from dress_granit_marsh_corridor import ensure_closed, verify_deployed_mod
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

GRAVEL = "minecraft:gravel"
STONE = "minecraft:stone"
COBBLESTONE = "minecraft:cobblestone"

ZONE_RECTS = {
    "F": (-5470, -5448, 2222, 2246),
    "G": (-5492, -5474, 2206, 2222),
}

ALLOWED = {
    "F": {"minecraft:cobblestone", "minecraft:andesite", "minecraft:mossy_cobblestone"},
    "G": {"minecraft:andesite", "minecraft:mossy_cobblestone", "minecraft:gravel"},
}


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


def surface_material(plan: GranitSurroundingsPlan, x: int, z: int):
    """(y, orig, effective material) with framed camo resolved."""
    surf = plan.ground_surface(x, z)
    if not surf:
        return None
    y, orig = surf
    if orig == FRAME:
        be = plan.bes.get((x, y, z)) or plan.view.entities.get((x, y, z))
        return y, orig, (camo_name(be) if be else None)
    return y, orig, orig


def rule_f(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.15:
        return "cobblestone"
    if mix > -0.5:
        return "andesite"
    return "mossy_cobblestone"


def rule_g(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.3:
        return "andesite"
    if mix > -0.3:
        return "mossy_cobblestone"
    return "gravel"


def matches(zone: str, x: int, z: int, effective: str | None) -> bool:
    if zone == "F":
        return effective == GRAVEL and (x * 5 + z * 3) % 7 < 3
    return effective in (STONE, COBBLESTONE) and (x * 3 + z * 5) % 6 < 2


RULES = {"F": rule_f, "G": rule_g}


def apply_zone(plan: GranitSurroundingsPlan, zone: str, materials: Counter) -> tuple[dict, int]:
    x0, x1, z0, z1 = ZONE_RECTS[zone]
    rule = RULES[zone]
    changed: dict[tuple[int, int], tuple[str, str | None, str]] = {}
    skipped = 0
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not plan.allowed(x, z):
                continue
            info = surface_material(plan, x, z)
            if not info:
                continue
            y, orig, effective = info
            if orig not in SOIL and orig != FRAME:
                continue
            if not matches(zone, x, z, effective):
                continue
            if orig == FRAME and not plan.natural_frame((x, y, z)):
                # plan.put() deliberately protects framed blocks whose camo is
                # not natural ground; never bypass that guard.
                skipped += 1
                continue
            plan.clear_plants(x, z, y)
            mat = rule(x, z)
            kind = "frame" if orig == FRAME else "soil"
            materials[f"{zone}:{kind}:{mat}"] += 1
            plan.set_ground_material(x, z, mat)
            changed[(x, z)] = (kind, effective, mat)
    return changed, skipped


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


def collect_samples(plan: GranitSurroundingsPlan, changed_by_zone: dict) -> list[dict]:
    samples: list[dict] = []
    for zone, changed in changed_by_zone.items():
        for x, z in sorted(changed)[:2]:
            entry = sample_after(plan, x, z)
            entry["zone"] = zone
            entry["before"] = changed[(x, z)][1]
            samples.append(entry)
    return samples


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    materials: Counter = Counter()
    changed_by_zone: dict[str, dict] = {}
    skipped_protected: dict[str, int] = {}
    try:
        for zone in ("F", "G"):
            changed_by_zone[zone], skipped_protected[zone] = apply_zone(plan, zone, materials)
        counts = {zone: len(changed) for zone, changed in changed_by_zone.items()}
        samples = collect_samples(plan, changed_by_zone)
    finally:
        plan.jar.close()

    if not 40 <= counts["F"] <= 220:
        raise RuntimeError(f"Zone F cells out of expected range: {counts['F']}")
    # The current world holds 10 matches in zone G: 10 total, 6 of them framed
    # cobblestone protected by plan.put (natural_frame only accepts camo in
    # SOIL), so only 4 cells are editable. Gate on editable cells, widened from
    # the planned 12 after reporting the actual numbers upstream.
    if not 1 <= counts["G"] <= 140:
        raise RuntimeError(f"Zone G cells out of expected range: {counts['G']}")
    if len(plan.edits) >= 400:
        raise RuntimeError(f"Too many block edits: {len(plan.edits)}")

    for sample in samples:
        if sample["material"] not in ALLOWED[sample["zone"]]:
            raise RuntimeError(f"Sample cell not in allowed materials: {sample}")
        if sample["before"] == sample["material"]:
            raise RuntimeError(f"Sample cell did not change: {sample}")

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "zones": counts,
        "skipped_protected": skipped_protected,
        "materials": dict(materials),
        "samples": samples,
        "applied": False,
    }

    print("FIX_GRANIT_ROAD_DEFECTS3_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-defects3-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-defects3-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
            print(f"Applied Granit road defects 3! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
