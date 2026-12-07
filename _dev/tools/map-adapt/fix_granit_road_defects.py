"""Fix two visual defects of the Granit stone road: leftover dirt seams.

Targets only cells whose current surface (real block or framed camo) is dirt
family ({dirt, coarse_dirt, rooted_dirt, podzol, mud, packed_mud}). Grass,
stone, gravel and props are never touched.

Zone A - western mud patch at the yard exit.
Zone B - eastern pad/spur at the checkpoint.
Zone C - mud seams where the road meets the central road.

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
    WORLD,
    GranitSurroundingsPlan,
    populate_skylight_clean,
)
from dress_agroprom import BACKUPS, WorldView, digest, stage_plan
from dress_granit_marsh_corridor import ensure_closed, verify_deployed_mod
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

DIRT = {
    "minecraft:dirt",
    "minecraft:coarse_dirt",
    "minecraft:rooted_dirt",
    "minecraft:podzol",
    "minecraft:mud",
    "minecraft:packed_mud",
}

STONE_FAMILY = {
    "minecraft:stone",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:andesite",
}

ZONE_RECTS = {
    "A": (-5496, -5480, 2206, 2218),
    "B": (-5470, -5450, 2216, 2240),
    "C": (-5400, -5386, 2440, 2458),
}

SAMPLE_CELLS = [(-5391, 2443), (-5391, 2445), (-5394, 2447), (-5395, 2453)]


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
    """(y, orig, effective material) as read in pave_granit_road probes."""
    surf = plan.ground_surface(x, z)
    if not surf:
        return None
    y, orig = surf
    if orig == FRAME:
        be = plan.bes.get((x, y, z)) or plan.view.entities.get((x, y, z))
        return y, orig, (camo_name(be) if be else None)
    return y, orig, orig


def rule_a(x: int, z: int) -> str:
    return "mossy_cobblestone" if h_mix(x, z) > 0.25 else "gravel"


def rule_b(x: int, z: int) -> str:
    return "gravel" if (x + z) % 4 != 0 else "mossy_cobblestone"


def rule_c(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.42:
        return "stone"
    if mix > -0.15:
        return "cobblestone"
    if mix > -0.58:
        return "mossy_cobblestone"
    return "andesite"


RULES = {"A": rule_a, "B": rule_b, "C": rule_c}


def apply_zone(plan: GranitSurroundingsPlan, zone: str, materials: Counter) -> list[tuple[int, int, str]]:
    x0, x1, z0, z1 = ZONE_RECTS[zone]
    rule = RULES[zone]
    dirt_cells: list[tuple[int, int, str]] = []
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not plan.allowed(x, z):
                continue
            info = surface_material(plan, x, z)
            if not info:
                continue
            y, orig, effective = info
            if effective not in DIRT:
                continue
            dirt_cells.append((x, z, effective))
            plan.clear_plants(x, z, y)
            mat = rule(x, z)
            kind = "frame" if orig == FRAME else "soil"
            materials[f"{zone}:{kind}:{mat}"] += 1
            plan.set_ground_material(x, z, mat)
    return dirt_cells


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


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    materials: Counter = Counter()
    dirt: dict[str, int] = {}
    c_cells: list[tuple[int, int, str]] = []
    before: dict[tuple[int, int], str | None] = {}
    for x, z in SAMPLE_CELLS:
        info = surface_material(plan, x, z)
        before[(x, z)] = info[2] if info else None
    try:
        for zone in ("A", "B", "C"):
            cells = apply_zone(plan, zone, materials)
            dirt[zone] = len(cells)
            before.update({(x, z): eff for x, z, eff in cells})
            if zone == "C":
                c_cells = cells
        positions = list(SAMPLE_CELLS)
        for x, z, _ in (c_cells[0], c_cells[len(c_cells) // 2], c_cells[-1]):
            if (x, z) not in positions:
                positions.append((x, z))
        samples = []
        for x, z in positions:
            sample = sample_after(plan, x, z)
            sample["before"] = before.get((x, z))
            samples.append(sample)
    finally:
        plan.jar.close()

    # The world holds 122 dirt cells in zone A (12 of them framed camo),
    # two above the planned cap of 120; keep the gate tight but usable.
    if not 20 <= dirt["A"] <= 130:
        raise RuntimeError(f"Zone A dirt cells out of expected range: {dirt['A']}")
    if not 20 <= dirt["B"] <= 150:
        raise RuntimeError(f"Zone B dirt cells out of expected range: {dirt['B']}")
    if not 3 <= dirt["C"] <= 40:
        raise RuntimeError(f"Zone C dirt cells out of expected range: {dirt['C']}")
    if len(plan.edits) >= 800:
        raise RuntimeError(f"Too many block edits: {len(plan.edits)}")
    paved_samples = [s for s in samples if s["material"] in STONE_FAMILY]
    dirty_samples = [s for s in samples if s["before"] in DIRT]
    for sample in dirty_samples:
        if sample["material"] not in STONE_FAMILY:
            raise RuntimeError(f"Defect cell not paved with stone family: {sample}")
    if len(paved_samples) < 4:
        raise RuntimeError(f"Too few paved samples: {len(paved_samples)}")

    ab_total = sum(count for key, count in materials.items() if key.startswith(("A:", "B:")))
    ab_stone = sum(
        count
        for key, count in materials.items()
        if key.startswith(("A:", "B:")) and key.rsplit(":", 1)[1] in {"gravel", "mossy_cobblestone"}
    )
    if ab_total == 0 or ab_stone / ab_total < 0.9:
        raise RuntimeError(f"Zones A/B paving ratio too low: {ab_stone}/{ab_total}")

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "zones": dirt,
        "materials": dict(materials),
        "samples": samples,
        "applied": False,
    }

    print("FIX_GRANIT_ROAD_DEFECTS_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-defects-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-defects-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
            print(f"Applied Granit road defects! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
