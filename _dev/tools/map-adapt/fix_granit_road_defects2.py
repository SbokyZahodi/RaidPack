"""Second targeted fix of the Granit stone road: grass gaps and bright slabs.

Converts only grass cells inside two gap rectangles and a sparse share of flat
stone slabs in the yard. Everything else (dirt, gravel, props, trees) is left
untouched.

Zone A2 - grass gap west of the yard exit.
Zone B2 - grass gap between the road and the eastern pad.
Zone E  - dilution of bright flat stone slabs in the yard.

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

GRASS = "minecraft:grass_block"
STONE = "minecraft:stone"

STONE_FAMILY = {
    "minecraft:stone",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:andesite",
}

B2_FAMILY = STONE_FAMILY | {"minecraft:gravel"}
SAMPLE_FAMILY = {"A2": STONE_FAMILY, "B2": B2_FAMILY}

ZONE_RECTS = {
    "A2": (-5480, -5476, 2206, 2217),
    "B2": (-5471, -5457, 2216, 2223),
    "E": (-5492, -5474, 2206, 2222),
}

SAMPLES = {"A2": (-5478, 2212), "B2": (-5466, 2221)}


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


def rule_a2(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.42:
        return "stone"
    if mix > -0.15:
        return "cobblestone"
    if mix > -0.58:
        return "mossy_cobblestone"
    return "andesite"


def rule_b2(x: int, z: int) -> str:
    return "gravel" if (x + z) % 4 != 0 else "mossy_cobblestone"


def rule_e(x: int, z: int) -> str:
    mix = h_mix(x, z)
    if mix > 0.2:
        return "cobblestone"
    if mix > -0.4:
        return "mossy_cobblestone"
    return "gravel"


def matches(zone: str, x: int, z: int, effective: str | None) -> bool:
    if zone in ("A2", "B2"):
        return effective == GRASS
    return effective == STONE and (x * 7 + z * 3) % 9 < 2


RULES = {"A2": rule_a2, "B2": rule_b2, "E": rule_e}


def apply_zone(plan: GranitSurroundingsPlan, zone: str, materials: Counter) -> dict[tuple[int, int], tuple[str, str | None, str]]:
    x0, x1, z0, z1 = ZONE_RECTS[zone]
    rule = RULES[zone]
    changed: dict[tuple[int, int], tuple[str, str | None, str]] = {}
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
            plan.clear_plants(x, z, y)
            mat = rule(x, z)
            kind = "frame" if orig == FRAME else "soil"
            materials[f"{zone}:{kind}:{mat}"] += 1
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


def nearest(changed: dict, x: int, z: int):
    return min(changed, key=lambda p: (abs(p[0] - x) + abs(p[1] - z), p[0], p[1]))


def collect_samples(plan: GranitSurroundingsPlan, changed_by_zone: dict) -> list[dict]:
    samples: list[dict] = []
    for zone, (x, z) in SAMPLES.items():
        changed = changed_by_zone[zone]
        entry = sample_after(plan, x, z)
        entry["zone"] = zone
        entry["planned"] = True
        if (x, z) in changed:
            entry["before"] = changed[(x, z)][1]
            entry["note"] = None
            samples.append(entry)
            continue
        entry["before"] = entry["material"]
        entry["note"] = "not a target cell in the current world; left untouched"
        samples.append(entry)
        replacement = nearest(changed, x, z)
        entry = sample_after(plan, replacement[0], replacement[1])
        entry["zone"] = zone
        entry["planned"] = False
        entry["for"] = [x, z]
        entry["before"] = changed[replacement][1]
        entry["note"] = f"replacement for ({x}, {z})"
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
    try:
        for zone in ("A2", "B2", "E"):
            changed_by_zone[zone] = apply_zone(plan, zone, materials)
        counts = {zone: len(changed) for zone, changed in changed_by_zone.items()}
        samples = collect_samples(plan, changed_by_zone)
    finally:
        plan.jar.close()

    if not 6 <= counts["A2"] <= 80:
        raise RuntimeError(f"Zone A2 cells out of expected range: {counts['A2']}")
    if not 10 <= counts["B2"] <= 90:
        raise RuntimeError(f"Zone B2 cells out of expected range: {counts['B2']}")
    if not 6 <= counts["E"] <= 80:
        raise RuntimeError(f"Zone E cells out of expected range: {counts['E']}")
    if len(plan.edits) >= 400:
        raise RuntimeError(f"Too many block edits: {len(plan.edits)}")

    verified = 0
    for sample in samples:
        if sample["note"] and "for" not in sample:
            # Planned cell that is not a target in this world: it must stay as is.
            if sample["before"] != sample["material"]:
                raise RuntimeError(f"Non-target sample changed unexpectedly: {sample}")
            continue
        allowed = SAMPLE_FAMILY[sample["zone"]]
        if sample["material"] not in allowed:
            raise RuntimeError(f"Sample cell not in allowed materials: {sample}")
        if sample["before"] == sample["material"]:
            raise RuntimeError(f"Sample cell did not change: {sample}")
        verified += 1
    if verified < 2:
        raise RuntimeError(f"Too few verified samples: {verified}")

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "zones": counts,
        "materials": dict(materials),
        "samples": samples,
        "applied": False,
    }

    print("FIX_GRANIT_ROAD_DEFECTS2_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-defects2-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-defects2-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
            print(f"Applied Granit road defects 2! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
