"""Svalka terrain smoothing: the approved raid-wide tile fitter over the
Svalka polygon.

The same fitter that produced the smooth sectors of the Agroprom is applied
to every eligible 16x16 tile of the Svalka raid contour.  Batches of tiles
share one chunk load, one verified backup and one verified region rewrite.
Dry-run by default; ``--apply`` performs the writes.

The fitter needs three things from the caller:
  * ``BASE``   - a snapshot of the region files with the current state, used
                 as the reference for the measured ground and the camouflage;
  * ``REPORT`` - the inventory of the FramedBlocks that already exist, so a
                 changed block is detected instead of silently overwritten;
  * the polygon and the protected zones of the Svalka raid contour.
"""

from __future__ import annotations

import argparse
import copy
import json
import math
import os
import shutil
import tempfile
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

import audit_agroprom as audit
import smooth_patch as p
import smooth_profile as r
import smooth_surface as s
from nbtlib import get, get_list

N = 16
CORE_OFFSET = 4
CORE_SIZE = 8
BAND_ROWS = 1
INSTANCE = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft"
WORLD = INSTANCE / "saves/projecty-world"
BACKUPS = Path(__file__).resolve().parents[2] / "backups"
BASE = Path(__file__).resolve().parents[2] / ".tmp/svalka/smooth-base"
REPORT = Path(__file__).resolve().parents[2] / ".tmp/svalka/smooth-known-framed.json"


# ------------------------------------------------------------------ context
def zones():
    document = json.loads((WORLD / "project_y_zones.json").read_text(encoding="utf-8"))
    boundary = next(o for o in document["objects"] if o["id"] == "svalka_boundary")
    polygon = [(v["x"], v["z"]) for v in boundary["points"]]
    exclusions = []
    for o in document["objects"]:
        if o["id"] == "svalka_boundary":
            continue
        if o.get("kind") == "region" and o.get("min"):
            exclusions.append((o["id"], o["min"], o["max"]))
        elif o.get("kind") == "point":
            p0 = o["position"]
            exclusions.append((o["id"], {"x": p0["x"] - 8, "z": p0["z"] - 8},
                               {"x": p0["x"] + 8, "z": p0["z"] + 8}))
    return polygon, exclusions


def inside(x, z, points):
    odd = False
    for a, b in zip(points, points[1:] + points[:1]):
        if (a[1] > z) != (b[1] > z) and x < (
                (b[0] - a[0]) * (z - a[1]) / (b[1] - a[1]) + a[0]):
            odd = not odd
    return odd


def in_exclusion(x, z, exclusions):
    for _id, lo, hi in exclusions:
        if lo["x"] <= x <= hi["x"] and lo["z"] <= z <= hi["z"]:
            return True
    return False


def surface_grid(polygon, exclusions):
    """Natural surface columns of the polygon with a two block buffer."""
    xs = [p[0] for p in polygon]
    zs = [p[1] for p in polygon]
    xmin, xmax, zmin, zmax = min(xs), max(xs), min(zs), max(zs)
    surface = {}
    for rx in range(xmin // 512, xmax // 512 + 1):
        for rz in range(zmin // 512, zmax // 512 + 1):
            path = WORLD / "region" / f"r.{rx}.{rz}.mca"
            if not path.is_file():
                continue
            data = path.read_bytes()
            for cx in range(max(xmin // 16, rx * 32), min(xmax // 16, rx * 32 + 31) + 1):
                for cz in range(max(zmin // 16, rz * 32), min(zmax // 16, rz * 32 + 31) + 1):
                    entry = s.old.read_chunk_from_region(data, cx, cz)
                    if entry is None:
                        continue
                    root = s.old.read_nbt(entry[0])[1]
                    blocked = {(get(b, "x") & 15, get(b, "z") & 15)
                               for b in get_list(root, "block_entities")}
                    tops = {}
                    for sec in sorted(get_list(root, "sections"),
                                      key=lambda sec: get(sec, "Y") % 256, reverse=True):
                        sy = get(sec, "Y")
                        sy = sy - 256 if sy >= 128 else sy
                        if sy < 0:
                            continue
                        bs = get(sec, "block_states")
                        if not bs:
                            continue
                        pal = get_list(bs, "palette")
                        names = [s.old.name(v) for v in pal]
                        if all(n in s.old.AIR or n.endswith("_leaves") for n in names):
                            continue
                        raw = get(bs, "data")
                        ids = (s.old.unpack(raw, s.old.bits_for(len(pal)))
                               if raw else [0] * 4096)
                        for i in range(4095, -1, -1):
                            q = (i & 15, (i >> 4) & 15)
                            if q in tops:
                                continue
                            name = names[ids[i]]
                            if name in s.old.AIR or name.endswith("_leaves"):
                                continue
                            tops[q] = (sy * 16 + (i >> 8), name)
                    for (lx, lz), (y, name) in tops.items():
                        x, z = cx * 16 + lx, cz * 16 + lz
                        if not inside(x + .5, z + .5, polygon):
                            continue
                        if in_exclusion(x + .5, z + .5, exclusions):
                            continue
                        if (lx, lz) in blocked:
                            continue
                        if name not in s.NATURAL:
                            continue
                        surface[(x, z)] = (y, name)
    safe = {q: v for q, v in surface.items()
            if all((q[0] + dx, q[1] + dz) in surface
                   for dx in range(-2, 3) for dz in range(-2, 3))}
    return surface, safe


# ------------------------------------------------------------------ tiling
def candidate_tiles(surface):
    """Tiles whose 16x16 body and one block ring are all buffered columns."""
    xs = sorted({q[0] for q in surface})
    zs = sorted({q[1] for q in surface})
    width = xs[-1] - xs[0] + 3
    depth = zs[-1] - zs[0] + 3

    def local(x, z):
        return (x - xs[0] + 1) + (z - zs[0] + 1) * width

    counts = [0] * (width * depth)
    for (x, z) in surface:
        counts[local(x, z)] = 1
    pref = [0] * (width * depth)
    for z in range(depth):
        for x in range(width):
            above = pref[x + (z - 1) * width] if z else 0
            left = pref[x - 1 + z * width] if x else 0
            diag = pref[x - 1 + (z - 1) * width] if x and z else 0
            pref[x + z * width] = counts[x + z * width] + above + left - diag

    def P(i, j):
        return pref[i + j * width] if i >= 0 and j >= 0 else 0

    def rect(gx, gz):
        i1, j1, i2, j2 = gx, gz, gx + 17, gz + 17
        return P(i2, j2) - P(i1 - 1, j2) - P(i2, j1 - 1) + P(i1 - 1, j1 - 1)

    need = 18 * 18
    windows = []
    for z0 in range(zs[0], zs[-1] - N + 2):
        gz = z0 - zs[0]
        for x0 in range(xs[0], xs[-1] - N + 2):
            if rect(x0 - xs[0], gz) == need:
                windows.append((x0, z0))
    used = set()
    packed = []
    for x0, z0 in windows:
        body = [(x, z) for x in range(x0, x0 + N) for z in range(z0, z0 + N)]
        if any(q in used for q in body):
            continue
        used.update(body)
        packed.append((x0, z0))
    return packed


def tile_inside_raid(tile, polygon, exclusions):
    x0, z0 = tile
    for x in range(x0 - 1, x0 + N + 1):
        for z in range(z0 - 1, z0 + N + 1):
            if not inside(x + .5, z + .5, polygon):
                raise ValueError("tile rim leaves the raid polygon")
            if in_exclusion(x + .5, z + .5, exclusions):
                raise ValueError("tile rim enters a protected zone")


def core_of(tile):
    x0, z0 = tile
    return (x0 + CORE_OFFSET, x0 + CORE_OFFSET + CORE_SIZE,
            z0 + CORE_OFFSET, z0 + CORE_OFFSET + CORE_SIZE)


def plan_batches(tiles):
    by_z = {}
    for t in tiles:
        by_z.setdefault(t[1], []).append(t)
    ordered = []
    direction = 1
    for z in sorted(by_z):
        ordered.extend(sorted(by_z[z], key=lambda t: t[0], reverse=direction < 0))
        direction = -direction
    batches = []
    current = []
    active_z = set()
    for t in ordered:
        active_z.add(t[1])
        if current and len(active_z) > BAND_ROWS:
            batches.append(current)
            current = []
            active_z = {t[1]}
        current.append(t)
    if current:
        batches.append(current)
    return batches


# ----------------------------------------------------------------- fitting
def relaxed_perimeter(ground, chunks, area):
    """The Agroprom perimeter reader, tolerant to native relief steps."""
    x0, z0, n = area
    cells = set()
    for i in range(n):
        cells.update(((x0 - 1, z0 + i), (x0 + n, z0 + i), (x0 + i, z0 - 1), (x0 + i, z0 + n)))
    from smooth_profile import decode as profile_decode
    fixed = {}
    steps = 0
    for x, z in sorted(cells):
        for y in range(ground[x, z] + 2, ground[x, z] - 3, -1):
            state = p.read_state(chunks, (x, y, z))
            if s.old.name(state) in s.old.AIR:
                continue
            root = chunks[x // 16, z // 16]
            entity = next((b for b in get_list(root, "block_entities")
                           if tuple(get(b, k) for k in ("x", "y", "z")) == (x, y, z)), {})
            heights = profile_decode(state, entity, y)
            for (dx, dz), h in zip(p.CORNERS, heights):
                q = (x + dx, z + dz)
                if not (x0 <= q[0] <= x0 + n and z0 <= q[1] <= z0 + n):
                    continue
                if q in fixed and fixed[q] != h:
                    steps += 1
                    fixed[q] = min(fixed[q], h)
                    continue
                fixed[q] = h
            break
        else:
            raise ValueError("No exterior ground")
    relaxed_perimeter.last_steps = steps
    return fixed


def fit_tile(ground, chunks, tile, polygon, exclusions):
    tile_inside_raid(tile, polygon, exclusions)
    core = core_of(tile)
    from smooth_agroprom_sector import choose_profiles
    failures = []
    for _error, ramp in choose_profiles(ground, core):
        try:
            area = (tile[0], tile[1], N)
            layers, vertices = r.fit(ground, chunks, area, core, ramp)
            return layers, vertices, ramp
        except (ValueError, AssertionError) as exc:
            failures.append(str(exc)[:96])
    raise ValueError("no safe local ramp: " + "; ".join(failures[:3]))


def apply_layers(layers, vertices, ground, chunks, initial, history, journal=None):
    """The smooth_patch edit loop for one tile."""
    edits = []
    surface = []
    for (x, z), layer in sorted(layers.items()):
        oldtop = ground[x, z]
        if abs(layer - oldtop) > 2:
            raise ValueError("Excessive terrain displacement")
        camo = p.read_state(initial, (x, oldtop, z))
        heights = [vertices[x + dx, z + dz] for dx, dz in p.CORNERS]
        newtop = math.ceil(max(heights) / 16) - 1
        previous_top = history["previous_tops"].get((x, z), oldtop)
        for y in range(min(layer, oldtop) - 1, max(layer, oldtop, previous_top) + 2):
            pos = (x, y, z)
            cur = p.read_state(chunks, pos)
            root = chunks[x // 16, z // 16]
            bes = [be for be in get_list(root, "block_entities")
                   if tuple(get(be, k) for k in ("x", "y", "z")) == pos]
            if s.old.name(cur).startswith("framedblocks:"):
                record = history["known"].get(pos)
                if not record or s.old.name(cur) != record["state"]["Name"][1] or len(bes) != 1:
                    raise ValueError(f"Unknown framed block at {pos}")
                for key, value in record["state"]["Properties"][1].items():
                    if get(get(cur, "Properties"), key) != value[1]:
                        raise ValueError(f"Changed framed state at {pos}")
                if get(get(get(bes[0], "camo"), "state"), "Name") != record["material"]:
                    raise ValueError(f"Changed camo at {pos}")
            elif s.old.name(cur) not in s.NATURAL | s.old.AIR or bes:
                raise ValueError(f"Protected block at {pos}: {s.old.name(cur)}")
            be = None
            if y > newtop:
                state = {"Name": (8, "minecraft:air")}
            elif y == layer and min(heights) < 16 * (layer + 1):
                state, be = p.deform(pos, camo, heights)
                surface.append((pos, heights))
                if journal is not None:
                    journal["surface"].append((pos, heights))
            else:
                state = copy.deepcopy(camo)
                if y < newtop and s.old.name(state) == "minecraft:grass_block":
                    state = {"Name": (8, "minecraft:dirt")}
                if y < newtop and s.old.name(cur) in s.NATURAL:
                    state = cur
            if cur != state or bes or be:
                before = s.replace(chunks, pos, state, be)
                edits.append({"pos": pos, "before": before,
                              "before_entities": copy.deepcopy(bes),
                              "after": state, "entity": be})
                if journal is not None:
                    journal["edits"].append(edits[-1])
        p.heightmaps(chunks[x // 16, z // 16], x, z, max(oldtop, previous_top), newtop)
    return edits, surface


def verify_tile(layers, vertices, chunks):
    actual = {}
    for x, z in layers:
        root = chunks[x // 16, z // 16]
        top = max(layers[x, z],
                  math.ceil(max(vertices[x + dx, z + dz] for dx, dz in p.CORNERS) / 16) - 1)
        for y in range(top, layers[x, z] - 3, -1):
            state = p.read_state(chunks, (x, y, z))
            if s.old.name(state) in s.old.AIR:
                continue
            if s.old.name(state) == "framedblocks:framed_collapsible_block":
                be = next(be for be in get_list(root, "block_entities")
                          if tuple(get(be, k) for k in ("x", "y", "z")) == (x, y, z))
                assert get(be, "id") == "framedblocks:framed_collapsible_block"
                assert get(be, "face") == 1
                packed = get(be, "offsets")
                actual[x, z] = [16 * (y + 1) - ((packed >> (5 * i)) & 31) for i in range(4)]
            else:
                assert s.old.name(state) in s.NATURAL
                actual[x, z] = [16 * (y + 1)] * 4
            break
        assert actual[x, z] == [vertices[x + dx, z + dz] for dx, dz in p.CORNERS]
    for x, z in layers:
        h = actual[x, z]
        for dx, dz, ours, theirs in ((1, 0, (3, 2), (0, 1)), (0, 1, (1, 2), (0, 3))):
            if (x + dx, z + dz) not in actual:
                continue
            n = actual[x + dx, z + dz]
            assert [h[i] for i in ours] == [n[i] for i in theirs]
        for dx, dz in ((1, 0), (0, 1)):
            if (x + dx, z + dz) in layers:
                assert abs(layers[x + dx, z + dz] - layers[x, z]) <= 1


# ------------------------------------------------------------------ batches
def run_batch(batch_tiles, polygon, exclusions, *, apply, history, batch_index):
    x0 = min(t[0] for t in batch_tiles) - 3
    x1 = max(t[0] for t in batch_tiles) + N + 2
    z0 = min(t[1] for t in batch_tiles) - 3
    z1 = max(t[1] for t in batch_tiles) + N + 2
    bounds = (x0, x1, z0, z1)
    initial, _, _ = s.old.load_chunks(str(BASE), *bounds)
    chunks, originals, regions = s.old.load_chunks(str(WORLD), *bounds)
    _, cols, _, _, _, _ = s.old.build_view(initial, *bounds)
    ground = {(x, z): max(y for y, n in col.items() if n in s.NATURAL)
              for (x, z), col in cols.items() if any(n in s.NATURAL for n in col.values())}
    del cols
    fitted = 0
    batch_edits = 0
    batch_deformed = 0
    journal = {"batch": batch_index, "tiles": [list(t) for t in batch_tiles],
               "edits": [], "surface": []}
    failed = []
    for tile in batch_tiles:
        touched = {(x // 16, z // 16) for x in (tile[0], tile[0] + N - 1)
                   for z in (tile[1], tile[1] + N - 1)}
        before_chunks = {key: copy.deepcopy(chunks[key]) for key in touched}
        edit_start = len(journal["edits"])
        surface_start = len(journal["surface"])
        try:
            old_perimeter = r.perimeter
            try:
                r.perimeter = relaxed_perimeter
                layers, vertices, ramp = fit_tile(ground, chunks, tile, polygon, exclusions)
            finally:
                r.perimeter = old_perimeter
            edits, positions = apply_layers(layers, vertices, ground, chunks,
                                            initial, history, journal if apply else None)
            verify_tile(layers, vertices, chunks)
            fitted += 1
            batch_edits += len(edits)
            batch_deformed += len(positions)
            print("TILE_FIT", tile, "ramp", ramp, "steps", relaxed_perimeter.last_steps,
                  "edits", len(edits), "deformed", len(positions), flush=True)
        except (ValueError, AssertionError) as exc:
            chunks.update(before_chunks)
            del journal["edits"][edit_start:]
            del journal["surface"][surface_start:]
            failed.append({"tile": [tile[0], tile[1]], "reason": str(exc)[:160]})
            print("TILE_SKIPPED", tile, str(exc)[:160], flush=True)
    result = {"tiles": len(batch_tiles), "fitted": fitted, "failed": failed,
              "edits": batch_edits, "deformed": batch_deformed}
    if not apply or not fitted:
        return result
    if history.get("backup") is None:
        backup = BACKUPS / ("svalka-smooth-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
        backup.mkdir(parents=True)
        region_dir = backup / "region"
        region_dir.mkdir(exist_ok=True)
        touched = {Path(originals[k][0]).name for k in
                   {(e["pos"][0] // 16, e["pos"][2] // 16) for e in journal["edits"]}}
        for name in sorted(touched):
            shutil.copy2(WORLD / "region" / name, region_dir / name)
            assert s.digest(region_dir / name) == s.digest(WORLD / "region" / name)
        history["backup"] = str(backup)
        print("VERIFIED_BACKUP", backup, len(touched), "region files", flush=True)
    for path, data in regions.items():
        if Path(path).read_bytes() != data:
            raise RuntimeError("World changed mid-run")
    report = BACKUPS / (Path(history["backup"]).name + "-batch-%03d.json" % batch_index)
    journal["backup"] = history["backup"]
    journal["bounds"] = [bounds[0], bounds[1], bounds[2], bounds[3]]
    report.write_text(json.dumps(journal, indent=2), encoding="utf-8")
    changed = {(e["pos"][0] // 16, e["pos"][2] // 16) for e in journal["edits"]}
    s.old.rewrite_regions(str(WORLD), chunks, originals, regions, changed)
    check, _, _ = s.old.load_chunks(str(WORLD), *bounds)
    assert check == chunks
    result["report"] = str(report)
    result["applied"] = True
    return result


def load_history():
    known = {}
    if REPORT.is_file():
        known = {tuple(rec["pos"]): rec
                 for rec in json.loads(REPORT.read_text(encoding="utf-8"))["positions"]}
    return {"previous": {}, "previous_tops": {}, "known": known,
            "last_edits": [], "backup": None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--limit", type=int, help="only the first K tiles")
    parser.add_argument("--every", type=int, help="only every Kth tile")
    parser.add_argument("--world", default=str(WORLD))
    parser.add_argument("--base", default=str(BASE))
    parser.add_argument("--report", default=str(REPORT))
    args = parser.parse_args()
    globals()["WORLD"] = Path(args.world)
    globals()["BASE"] = Path(args.base)
    globals()["REPORT"] = Path(args.report)
    polygon, exclusions = zones()
    surface, safe = surface_grid(polygon, exclusions)
    print("SURFACE", len(surface), "BUFFERED", len(safe), flush=True)
    tiles = candidate_tiles(safe)
    ok_tiles = []
    for t in tiles:
        try:
            tile_inside_raid(t, polygon, exclusions)
        except ValueError:
            continue
        ok_tiles.append(t)
    if args.every is not None:
        ok_tiles = ok_tiles[::args.every]
    if args.limit is not None:
        ok_tiles = ok_tiles[:args.limit]
    print("TILES", len(ok_tiles), flush=True)
    if not ok_tiles:
        raise SystemExit("no tiles selected")
    history = load_history()
    batches = plan_batches(ok_tiles)

    def run_all():
        summary = {"zone_tiles": len(ok_tiles), "batches": len(batches),
                   "applied": bool(args.apply),
                   "total": {"fitted": 0, "failed": 0, "edits": 0, "deformed": 0},
                   "skipped": []}
        for index, batch in enumerate(batches):
            result = run_batch(batch, polygon, exclusions, apply=args.apply,
                               history=history, batch_index=index)
            for key in ("fitted", "edits", "deformed"):
                summary["total"][key] += result[key]
            summary["total"]["failed"] += len(result["failed"])
            summary["skipped"].extend(result["failed"])
        stamp = "applied" if args.apply else "dryrun"
        (BACKUPS / ("svalka-smoothing-" + stamp + "-summary.json")).write_text(
            json.dumps(summary, indent=2), encoding="utf-8")
        print(json.dumps(summary, indent=2), flush=True)

    if args.apply:
        import msvcrt
        with (WORLD / "session.lock").open("r+b") as lock:
            locked = False
            for _attempt in range(10):
                try:
                    msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                    locked = True
                    break
                except PermissionError:
                    import time as _time
                    _time.sleep(1)
            if not locked:
                raise SystemExit("Another process holds the world session lock")
            try:
                run_all()
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
    else:
        run_all()


if __name__ == "__main__":
    main()
