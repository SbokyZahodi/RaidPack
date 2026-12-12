"""Fix Granit road defects reported on BlueMap: grounded trees + trail removal + plateau Blend.

Repairs ONLY (on top of the current world; road pavement untouched):
  1. Grounded trees: the 2026-12-09 grading moved terrain ±1 block under
     existing spruce trunks whose wood_cols scan missed them (scan range
     y68..105 but trunk bases at y79..81 with 5 stub blocks whose lower
     part was cut, leaving a 5-block air gap). All spruce_wood/log columns
     in the corridor whose true trunk base floats above the graded ground
     get their trunk extended down to the ground surface (spruce_wood,
     matching surrounding trunk material). Grounded trees are untouched.
  2. Trail removal: the ridge and marsh trails were paved by pave() on
     2026-12-07/09 (podzol/gravel/mud ribbons). User reports them as alien
     paths that must not exist. Their surface material is restored to
     CAMO grass: frame cells keep their slope offsets, only the camo is
     set back to grass_block; solid soil cells become grass_block.
     Cells that are also on the stone road or the checkpoint/truck pads
     keep their road/pad material.
  3. Plateau normalize: the mushroom-shaped slab by the truck pocket is
     NOT higher than its neighbours (both sit at exact height 73.0) - it
     is a flat framed sheet (block y73, offsets 16, dirt camo) lying over
     dirt at y72 while neighbours west are solid grass_block at y72.
     Same top height, different layer representation: the sheet's dirt
     sides render as a straight-edged step. Fix: flat sheet cells with
     dirt/grass camo become solid grass_block at y72 (air at y73), so
     the top height is unchanged and the boundary disappears. Nearby
     graded dirt-camo frames get grass camo (offsets kept). Road and
     pad cells (ds<3.2 or inside pad rects) are untouched.

Dry-run by default. --apply requires Minecraft closed, an exclusive
session.lock, staged MCA files and recoverable SHA-256 backups (same
machinery as restore_granit_road.py). Only saves/projecty-world changes.
"""
from __future__ import annotations

import argparse
import copy
from collections import Counter, deque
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
    MARSH_TRAIL_PTS,
    RIDGE_TRAIL_PTS,
    STONE_ROAD_PTS,
    WORLD,
    GranitSurroundingsPlan,
    populate_skylight_clean,
)
from dress_agroprom import BACKUPS, WorldView, digest, stage_plan, state
from dress_granit_marsh_corridor import ensure_closed, polyline_dist
from nbtlib import get
from rebuild_agroprom_tractor import add_light_halo
from svalka_smooth_transaction import atomic_copy, locked, manifest

WOODS = ("minecraft:spruce_wood", "minecraft:spruce_log", "minecraft:oak_log", "minecraft:birch_log")


def _name(view, x, y, z):
    return get(view.block((x, y, z)), "Name")


def floating_trunks(view, plan):
    """Yield (x, z, base_y, exact_ground_y, gap, trunk_name) for spruce
    trunks floating above ground. Ground is the EXACT (fractional)
    surface: gap = lowest wood - exact surface; float if gap > 0.25."""
    logcells = set()
    for x in range(-5542, -5386):
        for z in range(2204, 2472):
            for y in range(112, 62, -1):
                n = _name(view, x, y, z)
                if n in WOODS:
                    logcells.add((x, y, z))
    visited = set()
    comps = []
    for c in list(logcells):
        if c in visited:
            continue
        q = deque([c])
        visited.add(c)
        comp = []
        while q:
            p = q.popleft()
            comp.append(p)
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, 0, 1), (0, 0, -1)):
                nb = (p[0] + dx, p[1] + dy, p[2] + dz)
                if nb in logcells and nb not in visited:
                    visited.add(nb)
                    q.append(nb)
        comps.append(comp)
    out = []
    for comp in comps:
        if len(comp) < 3:
            continue
        s = set(comp)
        bycol = {}
        for (x, y, z) in comp:
            bycol.setdefault((x, z), []).append(y)
        best = None
        for (x, z), ys in bycol.items():
            lo = min(ys)
            run = 0
            yy = lo
            while (x, yy, z) in s:
                run += 1
                yy += 1
            if best is None or run > best[2]:
                best = ((x, z), lo, run)
        (x, z), lo, run = best
        if run < 3:
            continue
        # Column must be solid wood from lo upward (no air/leaves/wall).
        col_blocks = [_name(view, x, y, z) for y in range(lo, lo + run)]
        if any(b not in WOODS for b in col_blocks):
            continue
        # Trunk must start near the ground: its lowest wood is at most
        # 8 blocks above the exact surface (real floating trunks from
        # grading have gaps of a few blocks; prop stumps on leaves do not).
        exact_pre = plan.exact_surface_y(x + 0.5, z + 0.5)
        if exact_pre is None or (lo - exact_pre) > 8.0:
            continue
        exact = plan.exact_surface_y(x + 0.5, z + 0.5)
        if exact is None:
            continue
        gap = lo - exact
        if gap > 0.25:
            mat = "spruce_wood"
            for y in range(lo, min(lo + 6, 112)):
                n = _name(view, x, y, z)
                if n in WOODS:
                    mat = n.split(":")[-1]
                    break
            out.append((x, z, lo, exact, gap, mat))
    return out


def fix_trees(plan):
    fixed = []
    for (x, z, lo, exact, gap, mat) in floating_trunks(plan.view, plan):
        if not plan.allowed(x, z):
            continue  # excluded from edits (zone rules / pre-existing, not ours)
        base_block = int(math.floor(exact))
        for y in range(max(base_block, 63), lo):
            cur = plan.name((x, y, z))
            if (
                cur in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air")
                or cur.endswith("_leaves")
                or cur == FRAME
            ):
                plan.put((x, y, z), state(mat))
        fixed.append({"x": x, "z": z, "gap_blocks": round(gap, 2), "filled_from": base_block, "material": mat})
    return fixed


def remove_trails(plan):
    removed = Counter()
    cells = []
    for x in range(-5540, -5388 + 1):
        for z in range(2206, 2468 + 1):
            if not plan.allowed(x, z):
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            ds, _ = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            # keep road + pads
            in_pad = (-5465 <= x <= -5448 and 2216 <= z <= 2238) or (-5474 <= x <= -5468 and 2269 <= z <= 2279)
            if ds < 4.0 or in_pad:
                continue
            on_ridge = polyline_dist(x + 0.5, z + 0.5, RIDGE_TRAIL_PTS)[0] < 1.05
            on_marsh = polyline_dist(x + 0.5, z + 0.5, MARSH_TRAIL_PTS)[0] < 0.95
            if not (on_ridge or on_marsh):
                continue
            # current top material
            top = orig
            if orig == FRAME:
                be = plan.bes.get((x, y, z)) or plan.view.entities.get((x, y, z), {})
                top = str(get(get(get(be, "camo", {}), "state", {}), "Name"))
            if top not in ("minecraft:podzol", "minecraft:gravel", "minecraft:packed_mud", "minecraft:mud", "minecraft:rooted_dirt", "minecraft:coarse_dirt", "minecraft:dirt"):
                continue
            plan.set_ground_material(x, z, "grass_block")
            removed[top] += 1
            cells.append((x, y, z, top))
    return dict(removed), cells


def normalize_plateau(plan):
    """Fill the 'mushroom' depression: frame cells whose UNDERLAY is
    exposed dirt (block directly below is dirt while the frame top sits
    only fractions above the block below) are lifted to solid grade.

    The visible defect (frame-01): a tan/green stepped slab whose sides
    show bare dirt because the framed sheet lies only fractions above
    a dirt layer. Fix: dirt underlays become grass_block underlays and
    tan-camo remnants become grass camo. Heights (offsets) are kept,
    so the surface does not move; only the exposed dirt sides vanish.
    Road (<3.2) and pads are excluded.
    """
    changed = 0
    x0, x1, z0, z1 = -5510, -5435, 2205, 2290
    TAN = {"minecraft:podzol", "minecraft:gravel", "minecraft:packed_mud", "minecraft:mud", "minecraft:rooted_dirt", "minecraft:coarse_dirt", "minecraft:dirt"}
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not plan.allowed(x, z):
                continue
            ds, _ = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            if ds < 3.2:
                continue
            in_pad = (-5465 <= x <= -5448 and 2216 <= z <= 2238) or (-5474 <= x <= -5468 and 2269 <= z <= 2279)
            if in_pad:
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            if orig != FRAME:
                continue
            be = plan.view.entities.get((x, y, z), {})
            if get(be, "face", 1) != 1 or "offsets" not in be:
                continue
            camo = str(get(get(get(be, "camo", {}), "state", {}), "Name"))
            hs = plan.block_corner_heights(x, z)
            if not hs:
                continue
            below_name = plan.name((x, y - 1, z))
            filled = False
            if below_name == "minecraft:dirt" and min(hs) - y < 0.85:
                above = plan.name((x, y + 1, z))
                if above in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:short_grass") or above.endswith("_leaves"):
                    plan.put((x, y - 1, z), state("grass_block", snowy="false"))
                    filled = True
            if camo in TAN:
                plan.set_ground_material(x, z, "grass_block")
                filled = True
            if filled:
                changed += 1
    return changed


def fix_gap_columns(plan):
    """Ground every wood column whose lowest wood floats >0.25 above the
    exact surface and whose gap contains air/leaves (real floating
    trunks missed by the component pass because roots/branches split
    the column). Fills air/leaves cells in [floor(exact), lo) with the
    column's dominant wood. Road distance is NOT excluded (in-road
    trees are also floating), but pad interiors are skipped."""
    WOOD_NAMES = set(WOODS)
    fixed = []
    for x in range(-5485, -5424):
        for z in range(2290, 2361):
            if not plan.allowed(x, z):
                continue
            in_pad = (-5465 <= x <= -5448 and 2216 <= z <= 2238) or (-5474 <= x <= -5468 and 2269 <= z <= 2279)
            if in_pad:
                continue
            lo = None
            mat = None
            for y in range(62, 113):
                n = plan.name((x, y, z))
                if n in WOOD_NAMES:
                    lo = y
                    mat = n.split(":")[-1]
                    break
            if lo is None:
                continue
            exact = plan.exact_surface_y(x + 0.5, z + 0.5)
            if exact is None or (lo - exact) <= 0.25:
                continue
            base_block = int(math.floor(exact))
            # only fix when the gap actually contains air/leaves (a real
            # hole), not when the exact surface is just fractional
            gap_blocks = [plan.name((x, y, z)) for y in range(base_block, lo)]
            if not any(b in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air") or b.endswith("_leaves") for b in gap_blocks):
                continue
            for y in range(max(base_block, 63), lo):
                cur = plan.name((x, y, z))
                if cur in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air") or cur == FRAME:
                    plan.put((x, y, z), state(mat))
            fixed.append({"x": x, "z": z, "gap_blocks": round(lo - exact, 2), "filled_from": base_block, "material": mat})
    return fixed


def remove_fabricated_pillars(plan):
    """Remove oak_log pillars fabricated by round-3 fix_gap_columns:
    columns filled from ground to a canopy stump (gap>8, no solid trunk
    run). Each cell is restored to its journal 'before' block/entity."""
    import gzip as _gz, json as _js
    import nbtlib as _nbt
    _bakdir = "Project Y Backups" + chr(92) + "granit-road-fix-20261209T061016Z"
    bak = Path.home() / "Documents" / _bakdir
    journal = _js.loads(_gz.decompress((bak / "block-journal.json.gz").read_bytes()))
    def _denbt(v):
        # Local model: compound = plain dict name -> (tag, value).
        # Journal JSON stores [tag, value] pairs; lists are
        # [9, [elem_tag, items]] and must become (elem_tag, items).
        # Arrays tagged 7/11/12 lost their bytes in the JSON dump and
        # are never reconstructed here; the 8 frame pillars' entities
        # come from the live world via _live_entity (offsets intact).
        if isinstance(v, dict):
            return {k: _denbt(x) for k, x in v.items()}
        if isinstance(v, list) and len(v) == 2 and isinstance(v[0], int):
            tag, val = v
            if tag == 10:
                return (10, {k: _denbt(x) for k, x in val.items()})
            if tag == 9:
                etag, items = val
                return (etag, [_denbt(x) for x in items])
            return (tag, val)
        return v
    def _live_entity(pos):
        ent = plan.view.entities.get(pos)
        return copy.deepcopy(ent) if ent is not None else None
    def _nm(b):
        if isinstance(b, dict):
            v = b.get("Name")
            return str(v[1]) if isinstance(v, list) and len(v) > 1 else str(v)
        return str(b)
    targets = {(-5437, 2346), (-5437, 2348), (-5438, 2345), (-5438, 2346),
               (-5438, 2348), (-5438, 2349), (-5439, 2347), (-5439, 2350)}
    removed = 0
    for e in journal:
        x, y, z = e["pos"]
        if (x, z) not in targets:
            continue
        an = _nm(e.get("after")); bn = _nm(e.get("before"))
        if not an.endswith(("_log", "_wood")) or bn.endswith(("_log", "_wood")):
            continue
        blk = e.get("before")
        block = _denbt(blk) if isinstance(blk, dict) else state(bn.split(":")[-1])
        ent_raw = e.get("before_entity")
        if isinstance(ent_raw, dict):
            # Journal entity is lossy for arrays; the live world still
            # holds the true entity for cells that were frame before
            # round-3 (the 8 pillar bases). Prefer it.
            ent = _live_entity((x, y, z))
            if ent is None:
                ent = _denbt(ent_raw)
        else:
            ent = None
        plan.put((x, y, z), block, ent)
        removed += 1
    return removed


def normalize_plateau_v2(plan):
    """Round-4 mushroom fix: convert the thin framed sheet over dirt
    (grass camo, frame top within 0.85 of block top, dirt directly
    below) to solid grass_block one block below the frame, air at the
    frame block. Road (<3.2) and pads excluded."""
    changed = 0
    x0, x1, z0, z1 = -5510, -5435, 2205, 2290
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if not plan.allowed(x, z):
                continue
            ds, _ = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            if ds < 3.2:
                continue
            in_pad = (-5465 <= x <= -5448 and 2216 <= z <= 2238) or (-5474 <= x <= -5468 and 2269 <= z <= 2279)
            if in_pad:
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            if orig != FRAME:
                continue
            be = plan.view.entities.get((x, y, z), {})
            if get(be, "face", 1) != 1 or "offsets" not in be:
                continue
            camo = str(get(get(get(be, "camo", {}), "state", {}), "Name"))
            if camo != "minecraft:grass_block":
                continue
            hs = plan.block_corner_heights(x, z)
            if not hs or min(hs) - y >= 0.85:
                continue
            below_name = plan.name((x, y - 1, z))
            if below_name != "minecraft:dirt":
                continue
            above = plan.name((x, y + 1, z))
            if above not in ("minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern", "minecraft:short_grass") and not above.endswith("_leaves"):
                continue
            plan.put((x, y - 1, z), state("grass_block", snowy="false"))
            plan.put((x, y, z), state("air"))
            changed += 1
    return changed


def regrass_defect_pads(plan):
    """Round-4: the user-flagged 'mushroom' blob (COMP0: 245 solid
    gravel/coarse_dirt cells, x -5468..-5451, z 2219..2237, ds 5.6..22.5)
    and spur (COMP4: x -5474..-5467, z 2265..2279 touching road ds 1.3)
    are FOREIGN dirt patches sitting on the graded ground plane (top
    73.0, same as surrounding grass). Earlier passes missed them:
    normalize_plateau only saw frame cells and regassed dirt UNDERLAYS,
    leaving these solid tops untouched. Fix: regrass the top block of
    every tan cell of these two components to grass_block, heights
    unchanged. Road cells (ds<2.0) are excluded so the pavement and
    verge stay intact. Round-2 backup COMP3 (x -5496..-5480, z
    2206..2215 podzol solid) is INTENTIONALLY left: it is the checkpoint
    apron west of the road junction, not part of the flagged blob."""
    TWO = {"minecraft:gravel", "minecraft:coarse_dirt"}
    # COMP0 (mushroom blob) + COMP4 (spur) owners by rect + tan screen
    def in_target(x, z):
        return ((-5468 <= x <= -5451 and 2219 <= z <= 2237) or
                (-5474 <= x <= -5467 and 2265 <= z <= 2279))
    changed = 0
    for x in range(-5510, -5434):
        for z in range(2200, 2301):
            if not plan.allowed(x, z) or not in_target(x, z):
                continue
            ds, _ = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            if ds < 2.0:
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            if orig == FRAME:
                be = plan.view.entities.get((x, y, z), {})
                camo = str(get(get(get(be, "camo", {}), "state", {}), "Name"))
                if camo in TWO:
                    plan.set_ground_material(x, z, "grass_block")
                    changed += 1
            elif orig in TWO:
                plan.put((x, y, z), state("grass_block", snowy="false"))
                changed += 1
    return changed


def run(apply: bool):
    world = WORLD.resolve(strict=True)
    if world.name != "projecty-world" or world.parent != (INSTANCE / "saves").resolve():
        raise ValueError(f"Refusing to run on unexpected world: {world}")
    view = WorldView(world)
    plan = GranitSurroundingsPlan(view)
    try:
        trees = fix_trees(plan)
        # round-4: fix_gap_columns disabled (fabricated pillars); see remove_fabricated_pillars
        trails, trail_cells = remove_trails(plan)
        pillars = remove_fabricated_pillars(plan)
        plateau = normalize_plateau_v2(plan)
        pads = regrass_defect_pads(plan)
    finally:
        plan.jar.close()

    summary = {
        "world": str(world),
        "block_edits": len(plan.edits),
        "block_entities": len(plan.bes),
        "chunks": len({(x // 16, z // 16) for x, _, z in plan.edits}),
        "trees_fixed": trees,
        "trees_fixed_count": len(trees),
        "trail_materials_removed": trails,
        "trail_cells": len(trail_cells),
        "plateau_cells_normalized": plateau,
        "pillars_removed": pillars,
        "defect_pads_regrassed": pads,
        "applied": False,
    }
    print("GRANIT_FIX_PLAN", json.dumps(summary, ensure_ascii=False, indent=2))
    if not apply:
        return

    ensure_closed()
    print("Fix apply: terrain/tree/trench repairs only (no prop entities).")

    with locked(world):
        with tempfile.TemporaryDirectory(prefix=".granit-fix-stage-", dir=INSTANCE / "projecty") as temp:
            stage = Path(temp)
            region = stage / "region"
            region.mkdir()
            paths, chunks = stage_plan(plan, region, compact_palette=True)
            halo = add_light_halo(plan, region, paths, chunks)
            populate_skylight_clean(view, region, paths, set(chunks) | set(halo))
            changed = [Path(p).relative_to(world) for p in sorted(paths)]

            original = manifest(world)
            backup = BACKUPS / ("granit-road-fix-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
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

            report = dict(summary)
            report.update({
                "applied": True,
                "backup": str(backup),
                "light_halo_chunks": len(halo),
                "changed_files": [r.as_posix() for r in changed],
            })
            (backup / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
            print(f"Applied Granit road fix! Backup: {backup}, light_halo_chunks={len(halo)}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
