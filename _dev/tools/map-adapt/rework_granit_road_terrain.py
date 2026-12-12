"""Flatten mini-hills around Granit and pave a graded Soviet concrete/stone access road to the main Agroprom road.

Reuses the proven FramedBlocks 1/16th-block continuous Laplacian terrain solver
from build_granit_surroundings.py with stronger low-pass smoothing to eliminate
small bumpy hills across the foreground/midground meadow, plus a continuous
5.5-block-wide weathered Soviet PAG-14 concrete -> cracked cobblestone road
linking Granit's courtyard exit (-5474, 2207) directly to the main Agroprom
road (-5397, 2456).

Dry-run by default; pass --apply for locked, staged, SHA-256 backed-up write.
Never modifies the protected character template (projecty/projecty-world).
"""
from __future__ import annotations

import argparse
import copy
import gzip
import json
import math
import os
import shutil
import sys
import tempfile
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from build_granit_surroundings import (  # noqa: E402
    BOUNDS,
    FRAME,
    INSTANCE,
    SOIL,
    STONE_ROAD_PTS,
    SUBSOIL,
    WORLD,
    GranitSurroundingsPlan,
    smoothstep,
)
from dress_agroprom import AIR, BACKUPS, PLANTS, WorldView, digest, stage_plan, state  # noqa: E402
from dress_granit_marsh_corridor import polyline_dist  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_profile as smooth_prof  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

TEMPLATE = INSTANCE / "projecty/projecty-world"
SMOOTH_BOX = (-5534, -5386, 2208, 2462)
EXISTING_ROAD_MATS = {
    "minecraft:cobblestone",
    "minecraft:mossy_cobblestone",
    "minecraft:stone",
    "minecraft:andesite",
    "minecraft:quartz_block",
    "minecraft:chiseled_quartz_block",
}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def monotonic_road_height_sixteenths(t: float) -> float:
    """Gentle natural profile following the open meadow (73.0), forested pass (74.2), and main road (71.0)."""
    t = max(0.0, min(1.0, t))
    if t <= 0.32:
        # Flat calm meadow leaving Granit exit (top=73.0)
        y = 73.0 - 0.15 * smoothstep(0.0, 0.32, t)
    elif t <= 0.62:
        # Gentle natural rise over the forested ridge so trees stay flush with the ground
        y = 72.85 + 1.45 * smoothstep(0.32, 0.62, t)
    else:
        # Smooth glide down to main Agroprom cobblestone road (top=71.0)
        y = 74.30 - 3.30 * smoothstep(0.62, 1.0, t)
    return y * 16.0


def smooth_and_grade(plan: GranitSurroundingsPlan) -> dict:
    """Strong low-pass Laplacian terrain flattening + monotonic road grading."""
    sx0, sx1, sz0, sz1 = SMOOTH_BOX
    cells: dict[tuple[int, int], dict] = {}
    be_template = None
    # Load chunks in smoothing box first so entities are indexed
    for cx in range((sx0 - 4) // 16, (sx1 + 4) // 16 + 1):
        for cz in range((sz0 - 4) // 16, (sz1 + 4) // 16 + 1):
            plan.view.root(cx * 16, cz * 16)
    for _, ent in plan.view.entities.items():
        if get(ent, "id") == FRAME and get(ent, "face") == 1 and "camo" in ent:
            be_template = copy.deepcopy(ent)
            break
    if be_template is None:
        raise RuntimeError("No framed_collapsible_block template found in world")

    for x in range(sx0 - 2, sx1 + 3):
        for z in range(sz0 - 2, sz1 + 3):
            if not plan.allowed(x, z):
                continue
            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, n = surf
            hs = [16 * (y + 1)] * 4
            can_decode = True
            camo_state = copy.deepcopy(plan.view.block((x, y, z)))
            if n == FRAME:
                be = plan.view.entities.get((x, y, z), {})
                if get(be, "face", 1) == 1 and "offsets" in be:
                    off = get(be, "offsets", 0)
                    hs = [16 * (y + 1) - ((off >> (5 * i)) & 31) for i in range(4)]
                    camo_state = copy.deepcopy(
                        get(get(be, "camo", {}), "state", state("grass_block", snowy="false"))
                    )
                else:
                    can_decode = False
            elif n.startswith("framedblocks:"):
                try:
                    hs = smooth_prof.decode(plan.view.block((x, y, z)), plan.view.entities.get((x, y, z), {}), y)
                except Exception:
                    can_decode = False

            # Keep western marsh edge (z>=2360 & x<=-5498), existing main road (z>=2448),
            # AND every cell within 3.2 blocks of a real tree trunk strictly locked (no floating trees or stumps!)
            near_trunk = plan.has_tree_nearby(x + 0.5, z + 0.5, 3.2)
            edit = (
                can_decode
                and (n == FRAME or n in SOIL)
                and sx0 <= x <= sx1
                and sz0 <= z <= sz1
                and not near_trunk
                and not (z >= 2360 and x <= -5498)
                and not (z >= 2448 and n in EXISTING_ROAD_MATS)
            )
            cells[(x, z)] = {
                "y": y,
                "hs": hs,
                "edit": edit,
                "orig_name": n,
                "camo": camo_state,
            }

    corners = ((0, 0), (0, 1), (1, 1), (1, 0))
    adj_cells = defaultdict(list)
    v_vals = defaultdict(list)
    for (x, z), c in cells.items():
        for ci, (dx, dz) in enumerate(corners):
            v = (x + dx, z + dz)
            adj_cells[v].append((x, z, ci))
            v_vals[v].append((c["hs"][ci], c["edit"]))

    fixed_v: dict[tuple[int, int], int] = {}
    target_v: dict[tuple[int, int], float] = {}
    for v, entries in v_vals.items():
        all_4 = all((v[0] + dx, v[1] + dz) in cells for dx in (-1, 0) for dz in (-1, 0))
        non_ed = [hv for hv, ed in entries if not ed]
        if not all_4 or non_ed:
            avg = round(sum(non_ed) / len(non_ed)) if non_ed else round(sum(hv for hv, _ in entries) / len(entries))
            fixed_v[v] = avg
            target_v[v] = float(avg)
        else:
            target_v[v] = sum(hv for hv, _ in entries) / len(entries)

    orig_target = dict(target_v)
    free_verts = sorted(v for v in target_v if v not in fixed_v)
    v_guide: dict[tuple[int, int], tuple[float, float]] = {}
    for vx, vz in free_verts:
        ds, rt = polyline_dist(float(vx), float(vz), STONE_ROAD_PTS)
        road_h = monotonic_road_height_sixteenths(rt)
        if ds <= 3.5:
            # Flat cross-section along road surface
            v_guide[(vx, vz)] = (road_h, 0.25)
        elif ds <= 9.5:
            # Smooth shoulder blend into surrounding meadow
            blend = 1.0 - smoothstep(3.5, 9.5, ds)
            v_guide[(vx, vz)] = (road_h, 0.08 * blend)
        elif plan.has_tree_nearby(float(vx), float(vz), 5.0):
            # Strong anchor near forest edge so slopes transition naturally to locked tree bases
            v_guide[(vx, vz)] = (orig_target[(vx, vz)], 0.18)
        elif vz <= 2320:
            # Strong low-pass flattening of bumpy mini-hills across the open foreground meadow!
            v_guide[(vx, vz)] = (orig_target[(vx, vz)], 0.0008)
        else:
            # Gentle smoothing in open clearings between woods
            v_guide[(vx, vz)] = (orig_target[(vx, vz)], 0.006)

    # 420 Laplacian iterations melt away small bumpy hills while preserving macro landscape
    for _ in range(420):
        nxt = dict(target_v)
        for vx, vz in free_verts:
            num = 0.0
            den = 0.0
            for dx, dz, w in (
                (1, 0, 2.0), (-1, 0, 2.0), (0, 1, 2.0), (0, -1, 2.0),
                (1, 1, 1.0), (1, -1, 1.0), (-1, 1, 1.0), (-1, -1, 1.0),
            ):
                nv = (vx + dx, vz + dz)
                if nv in target_v:
                    num += w * target_v[nv]
                    den += w
            g_val, g_w = v_guide[(vx, vz)]
            num += g_w * den * g_val
            den += g_w * den
            nxt[(vx, vz)] = num / max(den, 1e-6)
        target_v = nxt

    editable_cells = {q for q, c in cells.items() if c["edit"]}
    for v, entries in v_vals.items():
        if len({hv for hv, ed in entries if not ed}) > 1:
            for x, z, _ in adj_cells[v]:
                editable_cells.discard((x, z))

    fixed_v.clear()
    for v in target_v:
        non_ed = [cells[(x, z)]["hs"][ci] for x, z, ci in adj_cells[v] if (x, z) not in editable_cells]
        if len(adj_cells[v]) < 4 or non_ed:
            fixed_v[v] = non_ed[0] if non_ed else round(target_v[v])

    layers = {}
    limits = {}
    for q, c in cells.items():
        if q not in editable_cells:
            layers[q] = c["y"]
            limits[q] = [c["y"], c["y"]]
        else:
            low, high = c["y"] - 6, c["y"] + 6
            fhs = [fixed_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners if (q[0] + dx, q[1] + dz) in fixed_v]
            if fhs:
                low = max(low, math.ceil(max(fhs) / 16.0) - 1)
                high = min(high, math.floor(min(fhs) / 16.0))
            if low > high:
                editable_cells.discard(q)
                layers[q] = c["y"]
                limits[q] = [c["y"], c["y"]]
            else:
                limits[q] = [low, high]

    for _ in range(16):
        changed = False
        for q in sorted(editable_cells):
            lo, hi = limits[q]
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nb = (q[0] + dx, q[1] + dz)
                if nb in limits:
                    lo = max(lo, limits[nb][0] - 1)
                    hi = min(hi, limits[nb][1] + 1)
            if lo > hi:
                editable_cells.discard(q)
                limits[q] = [cells[q]["y"], cells[q]["y"]]
                layers[q] = cells[q]["y"]
                changed = True
            elif [lo, hi] != limits[q]:
                limits[q] = [lo, hi]
                changed = True
        if not changed:
            break

    for q in sorted(editable_cells):
        avg_h = sum(target_v[(q[0] + dx, q[1] + dz)] for dx, dz in corners) / 4.0
        pref = math.floor((avg_h - 0.5) / 16.0)
        lo, hi = limits[q]
        layers[q] = max(lo, min(hi, pref))

    for _ in range(18):
        l_chg = False
        for q in sorted(editable_cells):
            lo, hi = limits[q]
            nbs = [layers[(q[0] + dx, q[1] + dz)] for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)) if (q[0] + dx, q[1] + dz) in layers]
            if not nbs:
                continue
            min_nb, max_nb = min(nbs), max(nbs)
            if max_nb - min_nb <= 2:
                nlo = max(lo, max_nb - 1)
                nhi = min(hi, min_nb + 1)
                if nlo <= nhi:
                    clamped = max(nlo, min(nhi, layers[q]))
                    if clamped != layers[q]:
                        layers[q] = clamped
                        l_chg = True
        if not l_chg:
            break

    final_v: dict[tuple[int, int], int] = {}
    for v in target_v:
        if v in fixed_v:
            final_v[v] = fixed_v[v]
            continue
        adj_l = [layers[(v[0] + dx, v[1] + dz)] for dx in (-1, 0) for dz in (-1, 0) if (v[0] + dx, v[1] + dz) in layers]
        lo = 16 * max(adj_l)
        hi = 16 * (min(adj_l) + 1)
        if lo > hi:
            for dx in (-1, 0):
                for dz in (-1, 0):
                    editable_cells.discard((v[0] + dx, v[1] + dz))
            final_v[v] = round(orig_target[v])
        else:
            final_v[v] = max(lo, min(hi, round(target_v[v])))

    written = 0
    max_delta_16 = 0
    for q in sorted(editable_cells):
        x, z = q
        old_y = cells[q]["y"]
        new_y = layers[q]
        hs = [final_v[(x + dx, z + dz)] for dx, dz in corners]
        offsets = [16 * (new_y + 1) - h_c for h_c in hs]
        if not all(0 <= o <= 16 for o in offsets):
            continue
        if new_y == old_y and hs == cells[q]["hs"]:
            continue

        delta = max(abs(a - b) for a, b in zip(hs, cells[q]["hs"]))
        max_delta_16 = max(max_delta_16, delta)

        camo = copy.deepcopy(cells[q]["camo"])
        if get(camo, "Name") not in SOIL:
            camo = state("grass_block", snowy="false")

        for cy in range(new_y + 1, max(old_y, new_y) + 5):
            cur_n = plan.name((x, cy, z))
            if cur_n != "minecraft:air" and (
                cur_n in PLANTS | SOIL | SUBSOIL | {"minecraft:water"} or plan.natural_frame((x, cy, z))
            ):
                plan.put((x, cy, z), state("air"))
        for fy in range(min(old_y, new_y), new_y):
            if fy == old_y and cells[q]["orig_name"] != FRAME and get(plan.view.block((x, fy, z)), "Name") in SOIL | SUBSOIL:
                continue
            plan.put((x, fy, z), state("dirt"))
        if all(o == 16 for o in offsets):
            new_y -= 1
            offsets = [0, 0, 0, 0]
            plan.put((x, new_y + 1, z), state("air"))
        if all(o == 0 for o in offsets):
            plan.put((x, new_y, z), camo)
            plan.surface_cache[(x, z)] = (new_y, get(camo, "Name"))
        else:
            f_state = {
                "Name": (8, FRAME),
                "Properties": (10, {"face": (8, "up"), "waterlogged": (8, "false")}),
            }
            be = copy.deepcopy(be_template)
            be["id"] = (8, FRAME)
            be["x"] = (3, x)
            be["y"] = (3, new_y)
            be["z"] = (3, z)
            be["face"] = (3, 1)
            be["offsets"] = (3, sum(o << (5 * i) for i, o in enumerate(offsets)))
            be["camo"][1]["state"] = (10, camo)
            plan.put((x, new_y, z), f_state, be)
            plan.surface_cache[(x, z)] = (new_y, FRAME)
        written += 1

    return {"terrain_cells_smoothed": written, "max_height_delta_blocks": round(max_delta_16 / 16.0, 2)}


def pave_soviet_road(plan: GranitSurroundingsPlan) -> dict:
    """Pave a continuous Soviet PAG-14 concrete -> weathered cobblestone access road."""
    mats = Counter()
    sx0, sx1, sz0, sz1 = SMOOTH_BOX
    # Extend z start to 2207 so it joins Granit's courtyard concrete apron seamlessly
    for x in range(sx0, sx1 + 1):
        for z in range(2207, sz1 + 1):
            if not plan.allowed(x, z):
                continue
            ds, t = polyline_dist(x + 0.5, z + 0.5, STONE_ROAD_PTS)
            # Flare cleanly at Granit's 9-block courtyard exit (t < 0.08) and main Agroprom road junction (t > 0.90)
            flare_exit = 1.45 * max(0.0, 1.0 - t / 0.08)
            flare_junc = 1.15 * max(0.0, (t - 0.90) / 0.10)
            pave_w = 2.75 + flare_exit + flare_junc
            verge_w = pave_w + 1.35

            if ds >= verge_w:
                continue

            surf = plan.ground_surface(x, z)
            if not surf:
                continue
            y, orig = surf
            if orig not in SOIL and orig != FRAME:
                continue
            # Keep existing main road paving intact at far junction
            if z >= 2452 and orig in EXISTING_ROAD_MATS:
                continue

            # Clear tall grass / ferns off road & verges
            plan.clear_plants(x, z, y)

            h = det_hash(x, z, 307)
            h2 = det_hash(x, z, 811)

            if ds < pave_w:
                # Near Granit (t < 0.42): Soviet PAG-14 concrete slabs with transverse joints -> cracked concrete/cobble
                concrete_weight = 1.0 - smoothstep(0.28, 0.58, t)
                if ds > pave_w - 0.72:
                    # Broken road shoulder edge
                    mat = "chiseled_stone_bricks" if (concrete_weight > 0.5 and h < 0.55) else (
                        "mossy_cobblestone" if h < 0.45 else "cobblestone"
                    )
                elif concrete_weight > 0.55:
                    # PAG-14 slab pattern (joint every ~4 blocks along Z)
                    if z % 4 == 0:
                        mat = "clay" if h < 0.65 else "cobblestone"
                    elif 1.0 <= ds <= 1.7 and h < 0.25:
                        mat = "clay"  # subtle tire wear
                    elif h < 0.52:
                        mat = "quartz_block"
                    elif h < 0.80:
                        mat = "chiseled_quartz_block"
                    else:
                        mat = "smooth_stone"
                elif concrete_weight > 0.18:
                    # Transition zone: broken concrete slabs + cobblestone patches
                    if h < concrete_weight:
                        mat = "quartz_block" if h2 < 0.55 else "smooth_stone"
                    elif 0.9 <= ds <= 1.75 and h2 < 0.35:
                        mat = "clay"
                    else:
                        mat = "cobblestone" if h2 < 0.72 else "mossy_cobblestone"
                else:
                    # Lower approach matching main Agroprom cobblestone road
                    if 0.85 <= ds <= 1.75 and h < 0.28:
                        mat = "andesite" if h2 < 0.5 else "clay"
                    elif h < 0.55:
                        mat = "cobblestone"
                    elif h < 0.78:
                        mat = "stone"
                    elif h < 0.92:
                        mat = "mossy_cobblestone"
                    else:
                        mat = "smooth_stone"
                plan.set_ground_material(x, z, mat)
                mats[f"road:{mat}"] += 1
            else:
                # Natural compacted shoulder / gravel verge blending road into grass
                edge_t = (ds - pave_w) / max(verge_w - pave_w, 1e-4)
                if edge_t < 0.55:
                    mat = "gravel" if h < 0.45 else ("coarse_dirt" if h < 0.85 else "mossy_cobblestone")
                    plan.set_ground_material(x, z, mat)
                    mats[f"verge:{mat}"] += 1
                elif h < 0.42:
                    plan.set_ground_material(x, z, "coarse_dirt")
                    mats["verge:coarse_dirt"] += 1

    return {"paved_cells": sum(mats.values()), "materials": dict(mats.most_common(12))}


def run(apply: bool = False):
    import msvcrt

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = GranitSurroundingsPlan(view)
            # Scan ONLY real grounded tree trunks (log/wood within 0..3 blocks above ground surface, never high branches!)
            sx0, sx1, sz0, sz1 = SMOOTH_BOX
            for x in range(sx0 - 6, sx1 + 7):
                for z in range(sz0 - 6, sz1 + 7):
                    surf = plan.ground_surface(x, z)
                    if not surf:
                        continue
                    sy = surf[0]
                    for y in range(sy, sy + 4):
                        n = get(view.block((x, y, z)), "Name")
                        if "_log" in n or "_wood" in n:
                            plan.wood_cols.add((x, z))
                            break
            try:
                smooth_stats = smooth_and_grade(plan)
                pave_stats = pave_soviet_road(plan)

                journal = [
                    {
                        "pos": list(p),
                        "before": plan.view.block(p),
                        "after": b,
                        "before_entity": plan.view.entities.get(p),
                        "after_entity": plan.bes.get(p),
                    }
                    for p, b in sorted(plan.edits.items())
                ]
                geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
                halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
                for cx, cz in halo - geometry:
                    p = (cx * 16, 0, cz * 16)
                    plan.edits[p] = plan.view.block(p)
                    if p in plan.view.entities:
                        plan.bes[p] = plan.view.entities[p]

                for cx, cz in halo:
                    plan.view.root(cx * 16, cz * 16)
                    reg_path = Path(plan.view.originals[cx, cz][0])
                    raw = terrain.read_chunk_from_region(plan.view.regions[reg_path], cx, cz)[0]
                    assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip failed on {(cx, cz)}"

                BACKUPS.mkdir(parents=True, exist_ok=True)
                with tempfile.TemporaryDirectory(prefix="granit-road-stage-", dir=BACKUPS) as folder:
                    stage = Path(folder)
                    paths, changes = stage_plan(plan, stage)
                    for raw in paths:
                        refresh_chunk_timestamps(
                            stage / Path(raw).name,
                            [c for c in changes if plan.view.originals[c][0] == raw],
                        )
                    summary = {
                        "world": str(WORLD),
                        "applied": False,
                        "game_tested": False,
                        "cells_changed": len(journal),
                        "geometry_chunks": len(geometry),
                        "lighting_halo_chunks": len(halo - geometry),
                        "trees_preserved": len(plan.wood_cols),
                        **smooth_stats,
                        **pave_stats,
                    }
                    if not apply:
                        print("DRY_RUN_VERIFIED", json.dumps(summary, ensure_ascii=False))
                        return summary

                    original_hashes = world_hashes(WORLD)
                    template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                    backup = BACKUPS / ("projecty-granit-road-terrain-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                    backup.mkdir(parents=True, exist_ok=True)
                    originals = {Path(raw): plan.view.regions[Path(raw)] for raw in paths}
                    summary.update(
                        backup=str(backup),
                        original_sha256={str(p): digest(p) for p in originals},
                        final_sha256={str(p): digest(stage / p.name) for p in originals},
                    )
                    for p, raw in originals.items():
                        assert p.read_bytes() == raw
                        (backup / p.name).write_bytes(raw)
                        assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                    (backup / "block-journal.json.gz").write_bytes(
                        gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                    )
                    report_path = backup / "report.json"
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                    replaced = []
                    try:
                        for p, raw in originals.items():
                            assert p.read_bytes() == raw
                        for p in originals:
                            fd, tmp_name = tempfile.mkstemp(prefix=".groad-", suffix=".tmp", dir=p.parent)
                            try:
                                with os.fdopen(fd, "wb") as stream:
                                    stream.write((stage / p.name).read_bytes())
                                    stream.flush()
                                    os.fsync(stream.fileno())
                                assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                                os.replace(tmp_name, p)
                                replaced.append(p)
                            finally:
                                if Path(tmp_name).exists():
                                    Path(tmp_name).unlink()

                        actual = WorldView(WORLD)
                        for p, b in plan.edits.items():
                            assert actual.block(p) == b, f"Block mismatch at {p}"
                            assert actual.entities.get(p) == plan.bes.get(p), f"BE mismatch at {p}"
                        final_hashes = world_hashes(WORLD)
                        changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                        assert final_hashes.keys() == original_hashes.keys()
                        assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                        if template_hashes is not None:
                            assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                        summary.update(
                            applied=True,
                            template_unchanged=True,
                            unchanged_world_files_verified=len(final_hashes) - len(changed_rel),
                        )
                        report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                    except BaseException:
                        for p in reversed(replaced):
                            shutil.copyfile(backup / p.name, p)
                            assert p.read_bytes() == originals[p]
                        raise
                    print("APPLIED_AND_VERIFIED", json.dumps(summary, ensure_ascii=False))
                    return summary
            finally:
                if hasattr(plan, "jar") and plan.jar:
                    plan.jar.close()
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    args = p.parse_args()
    run(args.apply)


if __name__ == "__main__":
    main()
