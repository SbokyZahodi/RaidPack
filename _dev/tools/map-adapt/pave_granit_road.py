"""Re-apply only the stone pavement of the Granit-to-central-road highway.

The 2026-12-04 corridor grading persisted the terrain elevation but not the
road surface material: the current world surface along the road is grass or
framed-camo grass. This tool re-runs ONLY the paving pass of
build_granit_surroundings.build() (plus the checkpoint pad underseal) against
the CURRENT world state. Smoothing, props, trees, puddles and utility lines are
left untouched.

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
    BOUNDS,
    FRAME,
    INSTANCE,
    MARSH_TRAIL_PTS,
    RIDGE_TRAIL_PTS,
    SOIL,
    STONE_ROAD_PTS,
    SUBSOIL,
    WORLD,
    GranitSurroundingsPlan,
    populate_skylight_clean,
)
from dress_agroprom import BACKUPS, WorldView, digest, stage_plan, state
from dress_granit_marsh_corridor import ensure_closed, polyline_dist, verify_deployed_mod
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

ROAD_STONE = {
    "minecraft:stone",
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:gravel",
    "minecraft:andesite",
}

SAMPLE_CELLS = [(-5473, 2226), (-5446, 2342), (-5420, 2390), (-5412, 2438)]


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


def pave(plan: GranitSurroundingsPlan) -> Counter:
    """Re-apply the road surface materials of build_granit_surroundings.build()."""
    materials: Counter = Counter()

    def place(x: int, z: int, material: str, orig: str):
        kind = "frame" if orig == FRAME else "soil"
        materials[f"{kind}:{material}"] += 1
        plan.set_ground_material(x, z, material)

    # 1. Pave main Granit-to-Central-Road stone highway & checkpoint yard pad
    existing_stone = {"minecraft:stone", "minecraft:cobblestone", "minecraft:mossy_cobblestone"}
    for x in range(BOUNDS[0], BOUNDS[1] + 1):
        for z in range(BOUNDS[2], BOUNDS[3] + 1):
            if not plan.allowed(x, z):
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            if orig in existing_stone and z >= 2450:
                continue
            if orig not in SOIL and orig != FRAME:
                continue

            n_low = math.sin(x * 0.11 + math.cos(z * 0.09) * 1.4) + 0.55 * math.cos(z * 0.12 - x * 0.07)
            h_mix = (math.sin(x * 1.7 + z * 2.3) + math.cos(x * 0.9 - z * 1.9)) * 0.5
            ds, t = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            dr, _ = polyline_dist(x + 0.5, z + 0.5, RIDGE_TRAIL_PTS)
            dm, _ = polyline_dist(x + 0.5, z + 0.5, MARSH_TRAIL_PTS)

            # Flare at Granit apron (t < 0.05) and central road junction (t > 0.93)
            flare = 0.75 * max(0.0, 1.0 - t / 0.06) + 0.65 * max(0.0, (t - 0.92) / 0.08)
            pave_w = 2.25 + flare
            verge_w = 3.25 + flare

            # East gravel pad + spur connecting directly to road (-5472..-5451, 2219..2237)
            pad_d = math.hypot((x + 5457.5) / 7.5, (z - 2228.0) / 9.5)
            spur = (-5472 <= x <= -5463 and 2223 <= z <= 2232)

            if ds < verge_w:
                plan.clear_plants(x, z, y)
                if ds < pave_w:
                    if 0.85 <= ds <= 1.55 and h_mix > 0.12:
                        mat = "andesite" if h_mix > 0.45 else "cobblestone"
                    elif h_mix > 0.42:
                        mat = "stone"
                    elif h_mix > -0.15:
                        mat = "cobblestone"
                    elif h_mix > -0.58:
                        mat = "mossy_cobblestone"
                    else:
                        mat = "gravel" if n_low > 0.1 else "andesite"
                    place(x, z, mat, orig)
                else:
                    place(x, z, "gravel" if n_low > -0.25 else "coarse_dirt", orig)
            elif pad_d < 1.0 or spur:
                plan.clear_plants(x, z, y)
                mat = "gravel" if (pad_d < 0.78 or spur) and (x + 2 * z) % 5 else "coarse_dirt"
                place(x, z, mat, orig)
            elif dr < 1.05 and not plan.near_spawn(x + 0.5, z + 0.5, 4.5):
                plan.clear_plants(x, z, y)
                place(x, z, "gravel" if h_mix > 0.48 else "podzol", orig)
            elif dm < 0.95:
                plan.clear_plants(x, z, y)
                place(x, z, "mud" if h_mix < -0.35 else "podzol", orig)
            elif z >= 2348 and x <= -5490 and n_low > 0.30:
                place(x, z, "podzol" if n_low > 0.65 else "rooted_dirt", orig)
            elif z <= 2215 and -5496 <= x <= -5448:
                if n_low > 0.15:
                    place(x, z, "coarse_dirt" if n_low < 0.75 else "gravel", orig)
                elif n_low < -0.35:
                    place(x, z, "podzol", orig)
            elif n_low > 1.05 and y <= 75 and (x <= -5488 or plan.has_tree_nearby(x + 0.5, z + 0.5, 3.5)):
                place(x, z, "podzol", orig)

    # Ensure full solid gravel/cobble under checkpoint pad & truck pocket footprints
    for rx0, rx1, rz0, rz1 in ((-5464, -5450, 2218, 2238), (-5474, -5467, 2269, 2280)):
        for x in range(rx0, rx1):
            for z in range(rz0, rz1):
                ds, _ = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
                if rx0 == -5474 and ds < 2.3:
                    continue
                surf = plan.ground_surface(x, z)
                if surf and surf[1] == FRAME:
                    y = surf[0]
                    hs = plan.block_corner_heights(x, z)
                    if hs and all(abs(h - 73.0) <= 0.20 for h in hs):
                        mat = "gravel" if (x + z) % 3 else "coarse_dirt"
                        plan.put((x, y, z), state(mat))
                        plan.surface_cache[(x, z)] = (y, "minecraft:" + mat)
                        materials[f"padfix:{mat}"] += 1

    return materials


def expected_road_cells() -> int:
    return sum(
        1
        for x in range(BOUNDS[0], BOUNDS[1] + 1)
        for z in range(BOUNDS[2], BOUNDS[3] + 1)
        if polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)[0] < 2.25
    )


def sample_surface(plan: GranitSurroundingsPlan, x: int, z: int) -> dict:
    surf = plan.ground_surface(x, z)
    if not surf:
        return {"x": x, "z": z, "y": None, "kind": "missing", "material": None, "camo": None}
    y, _ = surf
    pos = (x, y, z)
    be = plan.bes.get(pos)
    camo = camo_name(be) if be else None
    if camo:
        return {"x": x, "z": z, "y": y, "kind": "frame", "material": camo, "camo": camo}
    block = plan.edits.get(pos)
    if block is None:
        return {"x": x, "z": z, "y": y, "kind": "unedited", "material": None, "camo": None}
    return {"x": x, "z": z, "y": y, "kind": "soil", "material": get(block, "Name"), "camo": None}


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    try:
        materials = pave(plan)
        samples = [sample_surface(plan, x, z) for x, z in SAMPLE_CELLS]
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
        "materials": dict(materials),
        "road_paved": road_paved,
        "expected_road_cells": expected,
        "samples": samples,
        "applied": False,
    }

    if road_paved < 0.8 * expected:
        raise RuntimeError(
            f"road pavement coverage too low: road_paved={road_paved} expected>={0.8 * expected:.1f}"
        )
    for sample in samples:
        if sample["material"] not in ROAD_STONE:
            raise RuntimeError(f"road sample not paved with stone family: {sample}")

    print("GRANIT_ROAD_PAVEMENT_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    jar_path = verify_deployed_mod()
    print("Verified deployed mod:", jar_path)

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-road-pavement-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-pavement-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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
                "materials": summary["materials"],
                "road_paved": road_paved,
                "expected_road_cells": expected,
                "samples": samples,
                "applied": True,
                "backup": str(backup),
                "light_halo_chunks": len(halo),
                "changed_files": [r.as_posix() for r in changed],
            }
            (backup / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Applied Granit road pavement! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
