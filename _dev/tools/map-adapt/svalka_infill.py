"""Svalka connected infill: the Agroprom seam pass over the Svalka polygon.

Only empty blocks immediately above exposed natural terrain are written, with
a half-block (1:2) runout envelope.  No excavation and no tile rejection:
existing framed surfaces, structures, plants, water and gameplay zones stay
fixed boundaries, and one-layer cliffs remain explicitly unmodified.

Dry-run by default.  ``--apply`` stages every touched region, verifies it,
copies a full world backup with SHA-256, swaps the regions atomically and
rolls back on any failure.
"""

from __future__ import annotations

import argparse
import copy
import json
import os
import shutil
import struct
import tempfile
import time
from collections import Counter, defaultdict, deque
from datetime import datetime
from pathlib import Path

import smooth_patch as p
import smooth_profile as profile
import smooth_surface as surface
import smooth_terrain as old
import svalka_smooth as z
from nbtlib import get, get_list, set_value

CORNERS = p.CORNERS
INCIDENT = tuple((-dx, -dz, i) for i, (dx, dz) in enumerate(CORNERS))
FRAME_NAMES = {"framedblocks:" + n for n in (
    "framed_collapsible_block", "framed_slope", "framed_corner_slope",
    "framed_inner_corner_slope")}
BACKUPS = Path(__file__).resolve().parents[2] / "backups"


def bump_stamps(path, changed, moment=None):
    """Refresh per-chunk header timestamps for the chunks a run rewrote.

    ``smooth_terrain.rewrite_regions`` deliberately copies the original
    timestamp table, so timestamp-based readers (BlueMap) see an untouched
    region.  Only the 4 KiB table is rewritten; chunk payloads stay identical.
    """
    moment = int(time.time()) if moment is None else moment
    with open(path, "r+b") as handle:
        handle.seek(4096)
        table = bytearray(handle.read(4096))
        for cx, cz in changed:
            index = (cx & 31) + (cz & 31) * 32
            table[index * 4:index * 4 + 4] = struct.pack(">I", moment)
        handle.seek(4096)
        handle.write(table)
        handle.flush()
        os.fsync(handle.fileno())
    return len(changed)


def section_y(sec):
    y = get(sec, "Y")
    return y - 256 if y >= 128 else y


def digest(path):
    import hashlib
    h = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def manifest(world):
    return {str(path.relative_to(world)): digest(path)
            for path in sorted(world.rglob("*"))
            if path.is_file() and path.name != "session.lock"}


# ------------------------------------------------------------------ surface
def read_surface(world, polygon, exclusions):
    xs = [q[0] for q in polygon]
    zs = [q[1] for q in polygon]
    bounds = (min(xs) - 4, max(xs) + 4, min(zs) - 4, max(zs) + 4)
    cells, digests, stats = {}, {}, Counter()
    for rx in range(bounds[0] // 512, bounds[1] // 512 + 1):
        for rz in range(bounds[2] // 512, bounds[3] // 512 + 1):
            path = world / "region" / f"r.{rx}.{rz}.mca"
            if not path.is_file():
                continue
            digests[str(path)] = digest(path)
            blob = path.read_bytes()
            for cx in range(max(rx * 32, bounds[0] // 16), min(rx * 32 + 31, bounds[1] // 16) + 1):
                for cz in range(max(rz * 32, bounds[2] // 16), min(rz * 32 + 31, bounds[3] // 16) + 1):
                    entry = old.read_chunk_from_region(blob, cx, cz)
                    if entry is None:
                        continue
                    root = old.read_nbt(entry[0])[1]
                    entities = {tuple(get(b, k) for k in ("x", "y", "z")): b
                                for b in get_list(root, "block_entities")}
                    found, obstruction = set(), {}
                    for sec in sorted(get_list(root, "sections"), key=section_y, reverse=True):
                        sy = section_y(sec)
                        if sy < 0 or len(found) == 256:
                            break
                        bs = get(sec, "block_states")
                        if not bs:
                            continue
                        pal = get_list(bs, "palette")
                        names = [old.name(v) for v in pal]
                        if all(n in old.AIR for n in names):
                            continue
                        raw = get(bs, "data")
                        ids = (old.unpack(raw, old.bits_for(len(pal)))
                               if raw is not None else [0] * 4096)
                        for i in range(4095, -1, -1):
                            local = (i & 15, (i >> 4) & 15)
                            if local in found:
                                continue
                            name = names[ids[i]]
                            if name in old.AIR:
                                continue
                            x, zz = cx * 16 + local[0], cz * 16 + local[1]
                            if not (bounds[0] <= x <= bounds[1] and bounds[2] <= zz <= bounds[3]):
                                found.add(local)
                                continue
                            y = sy * 16 + (i >> 8)
                            state = pal[ids[i]]
                            be = entities.get((x, y, zz))
                            camo = get(get(be, "camo", {}) if be else {}, "state", {})
                            framed = name in FRAME_NAMES and get(camo, "Name") in surface.NATURAL
                            if name not in surface.NATURAL and not framed:
                                if not name.endswith("_leaves"):
                                    obstruction[local] = y
                                continue
                            found.add(local)
                            if framed:
                                try:
                                    heights = profile.decode(state, be, y)
                                except ValueError:
                                    heights = [16 * (y + 1)] * 4
                            else:
                                heights = [16 * (y + 1)] * 4
                            in_zone = z.inside(x + .5, zz + .5, polygon)
                            protected = z.in_exclusion(x + .5, zz + .5, exclusions) if in_zone else True
                            clear = True
                            for yy in (y + 1, y + 2):
                                above = next((t for t in get_list(root, "sections")
                                              if section_y(t) == yy // 16), None)
                                if above is None:
                                    continue
                                abs_ = get(above, "block_states")
                                if not abs_:
                                    continue
                                ap = get_list(abs_, "palette")
                                ar = get(abs_, "data")
                                index = (yy & 15) * 256 + local[1] * 16 + local[0]
                                if ar is None:
                                    ai = 0
                                else:
                                    bits = old.bits_for(len(ap))
                                    per = 64 // bits
                                    ai = ((ar[index // per] & ((1 << 64) - 1))
                                          >> ((index % per) * bits)) & ((1 << bits) - 1)
                                if old.name(ap[ai]) not in old.AIR:
                                    clear = False
                            has_other_be = any(bx == x and bz == zz and (bx, by, bz) != (x, y, zz)
                                               for bx, by, bz in entities)
                            editable = (in_zone and not protected and not framed and not be
                                        and clear and local not in obstruction and not has_other_be)
                            cells[x, zz] = {"y": y, "heights": heights,
                                            "camo": copy.deepcopy(camo if framed else state),
                                            "editable": editable, "in_zone": in_zone}
                            if in_zone:
                                stats["terrain_columns"] += 1
                                stats["existing_framed" if framed else "natural"] += 1
                                stats["eligible" if editable else "fixed"] += 1
                    # entity protection
    for rx in range(bounds[0] // 512, bounds[1] // 512 + 1):
        for rz in range(bounds[2] // 512, bounds[3] // 512 + 1):
            path = world / "entities" / f"r.{rx}.{rz}.mca"
            if not path.is_file():
                continue
            digests[str(path)] = digest(path)
            blob = path.read_bytes()
            for cx in range(rx * 32, rx * 32 + 32):
                for cz in range(rz * 32, rz * 32 + 32):
                    entry = old.read_chunk_from_region(blob, cx, cz)
                    if entry is None:
                        continue
                    root = old.read_nbt(entry[0])[1]
                    for e in get_list(root, "Entities"):
                        pos = get_list(e, "Pos")
                        if len(pos) != 3:
                            continue
                        ex, ez = int(pos[0] // 1), int(pos[2] // 1)
                        for dx in (-1, 0, 1):
                            for dz in (-1, 0, 1):
                                cell = cells.get((ex + dx, ez + dz))
                                if cell and cell["editable"]:
                                    cell["editable"] = False
                                    stats["entity_protected"] += 1
    return cells, digests, stats


# --------------------------------------------------------------------- plan
def plan(cells):
    """Upper surface envelope, half-block runout, then exact fixed-edge constraints."""
    floor = {}
    for (x, zz), cell in cells.items():
        for (dx, dz), h in zip(CORNERS, cell["heights"]):
            v = x + dx, zz + dz
            floor[v] = max(h, floor.get(v, h))
    target = dict(floor)
    for _ in range(2):
        target = {q: max(h, *(target.get((q[0] + dx, q[1] + dz), h) - 8
                             for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))))
                  for q, h in target.items()}
    active, stats = set(), Counter()
    for q, cell in cells.items():
        if not cell["editable"]:
            continue
        base = 16 * (cell["y"] + 1)
        hs = [target[q[0] + dx, q[1] + dz] for dx, dz in CORNERS]
        if max(hs) == base:
            stats["already_flat"] += 1
        elif min(hs) < base or max(hs) > base + 16:
            stats["too_steep_for_infill"] += 1
        else:
            active.add(q)

    def heights(q):
        hs = []
        for dx, dz in CORNERS:
            vx, vz = q[0] + dx, q[1] + dz
            fixed, lower, upper = [], [], []
            for ox, oz, i in INCIDENT:
                c = (vx + ox, vz + oz)
                if c not in cells:
                    return None
                if c not in active:
                    fixed.append(cells[c]["heights"][i])
                else:
                    lower.append(16 * (cells[c]["y"] + 1))
                    upper.append(16 * (cells[c]["y"] + 2))
            low, high = max(lower), min(upper)
            if low > high:
                return None
            requested = max(fixed) if fixed else target[vx, vz]
            hs.append(max(low, min(high, requested)))
        base = 16 * (cells[q]["y"] + 1)
        return hs if min(hs) >= base and max(hs) <= base + 16 and max(hs) > base else None

    queue = deque(sorted(active))
    while queue:
        q = queue.popleft()
        if q not in active or heights(q) is not None:
            continue
        active.remove(q)
        stats["fixed_edge_or_no_fill"] += 1
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                n = q[0] + dx, q[1] + dz
                if n in active:
                    queue.append(n)
    result = {q: heights(q) for q in sorted(active)}
    assert all(h is not None for h in result.values()), "planned column without heights"
    edges = 0
    for (x, zz), hs in result.items():
        for dx, dz, ours, theirs in ((1, 0, (3, 2), (0, 1)), (-1, 0, (0, 1), (3, 2)),
                                     (0, 1, (1, 2), (0, 3)), (0, -1, (0, 3), (1, 2))):
            q = x + dx, zz + dz
            other = result.get(q, cells[q]["heights"])
            if q in result:
                assert [hs[i] for i in ours] == [other[i] for i in theirs], "edge mismatch"
            elif [hs[i] for i in ours] != [other[i] for i in theirs]:
                stats["fixed_boundary_step_edges"] += 1
            edges += 1
    stats["planned_columns"] = len(result)
    stats["checked_directed_edges"] = edges
    return result, stats


# -------------------------------------------------------------------- apply
def apply(world, cells, planned, digests, stats):
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    name = world.name + "-" + stamp + "-before-svalka-infill"
    backup = BACKUPS / name
    for path, value in digests.items():
        if digest(path) != value:
            raise RuntimeError("World changed after survey")
    shutil.copytree(world, backup, ignore=shutil.ignore_patterns("session.lock"))
    files = [f for f in world.rglob("*") if f.is_file() and f.name != "session.lock"]
    for f in files:
        if digest(f) != digest(backup / f.relative_to(world)):
            raise RuntimeError("Backup verification failed")
    print("VERIFIED_BACKUP", str(backup), len(files), flush=True)
    stage = Path(tempfile.mkdtemp(prefix="svalka-infill-", dir=BACKUPS)).resolve()
    report = BACKUPS / (name + "-report.json")
    journal = {"backup": str(backup), "status": "preparing",
               "statistics": dict(stats), "edits": []}
    by_region = defaultdict(list)
    for q in planned:
        by_region[q[0] // 512, q[1] // 512].append(q)
    committed = []
    try:
        for (rx, rz), columns in sorted(by_region.items()):
            source = world / "region" / f"r.{rx}.{rz}.mca"
            original = source.read_bytes()
            chunks, originals, changed = {}, {}, set()
            destination = stage / source.name
            for cx, cz in sorted({(x // 16, zz // 16) for x, zz in columns}):
                entry = old.read_chunk_from_region(original, cx, cz)
                if entry is None:
                    raise RuntimeError("Missing chunk")
                chunks[cx, cz] = old.read_nbt(entry[0])[1]
                originals[cx, cz] = (str(destination), entry[1])
            sections = {}
            for x, zz in columns:
                cell = cells[x, zz]
                y, hs = cell["y"] + 1, planned[x, zz]
                root = chunks[x // 16, zz // 16]
                key = (x // 16, zz // 16, y // 16)
                if key not in sections:
                    sec = next(t for t in get_list(root, "sections") if section_y(t) == y // 16)
                    bs = get(sec, "block_states")
                    pal = get_list(bs, "palette")
                    raw = get(bs, "data")
                    ids = (old.unpack(raw, old.bits_for(len(pal)))
                           if raw is not None else [0] * 4096)
                    sections[key] = (bs, pal, ids)
                bs, pal, ids = sections[key]
                index = (y & 15) * 256 + (zz & 15) * 16 + (x & 15)
                before = pal[ids[index]]
                if old.name(before) not in old.AIR:
                    raise RuntimeError("Infill is not empty")
                if any(tuple(get(b, k) for k in ("x", "y", "z")) == (x, y, zz)
                       for b in get_list(root, "block_entities")):
                    raise RuntimeError("Infill has a block entity")
                if min(hs) == max(hs) == 16 * (y + 1):
                    state, entity = copy.deepcopy(cell["camo"]), None
                else:
                    state, entity = p.deform((x, y, zz), cell["camo"], hs)
                    assert profile.decode(state, entity, y) == hs
                if state not in pal:
                    pal.append(copy.deepcopy(state))
                ids[index] = pal.index(state)
                if entity:
                    bes = get_list(root, "block_entities")
                    bes.append(entity)
                    set_value(root, "block_entities", 9, (10, bes))
                journal["edits"].append({"pos": [x, y, zz], "before": copy.deepcopy(before),
                                         "after": state, "entity": entity})
                p.heightmaps(root, x, zz, y - 1, y)
                changed.add((x // 16, zz // 16))
            for bs, pal, ids in sections.values():
                set_value(bs, "data", 12, old.pack(ids, old.bits_for(len(pal))))
            for _key, root in chunks.items():
                set_value(root, "isLightOn", 1, 0)
                for sec in get_list(root, "sections"):
                    sec.pop("BlockLight", None)
                    sec.pop("SkyLight", None)
            old.rewrite_regions(str(stage), chunks, originals, {str(destination): original}, changed)
            bump_stamps(destination, changed)
            staged = destination.read_bytes()
            for key, root in chunks.items():
                assert old.read_nbt(old.read_chunk_from_region(staged, *key)[0])[1] == root
            for cx in range(rx * 32, rx * 32 + 32):
                for cz in range(rz * 32, rz * 32 + 32):
                    if (cx, cz) not in changed:
                        assert (old.read_chunk_from_region(original, cx, cz)
                                == old.read_chunk_from_region(staged, cx, cz))
            print("STAGED_VERIFIED", source.name, "columns", len(columns),
                  "chunks", len(changed), flush=True)
        journal["status"] = "prepared"
        report.write_text(json.dumps(journal, separators=(",", ":")), encoding="utf-8")
        for path, value in digests.items():
            if digest(path) != value:
                raise RuntimeError("World changed before commit")
        for staged in sorted(stage.glob("*.mca")):
            target = world / "region" / staged.name
            expected = digest(staged)
            handle, temp = tempfile.mkstemp(dir=target.parent, prefix=".commit-", suffix=".mca")
            os.close(handle)
            shutil.copyfile(staged, temp)
            if digest(temp) != expected:
                raise RuntimeError("Commit copy hash mismatch")
            os.replace(temp, target)
            committed.append(target)
            if digest(target) != expected:
                raise RuntimeError("Commit hash mismatch")
        journal["status"] = "applied_verified"
        report.write_text(json.dumps(journal, separators=(",", ":")), encoding="utf-8")
        print("APPLIED_VERIFIED", len(planned), "columns", str(report), flush=True)
    except BaseException:
        for target in committed:
            shutil.copy2(backup / "region" / target.name, target)
            assert digest(target) == digest(backup / "region" / target.name)
        journal["status"] = "rolled_back"
        report.write_text(json.dumps(journal, separators=(",", ":")), encoding="utf-8")
        raise
    finally:
        assert stage.parent == BACKUPS.resolve() and stage.name.startswith("svalka-infill-")
        shutil.rmtree(stage, ignore_errors=True)


def run(world, zones_path, apply_writes):
    polygon, exclusions = z.zones() if zones_path is None else _zones_from(zones_path)
    cells, digests, stats = read_surface(world, polygon, exclusions)
    planned, planning = plan(cells)
    stats.update(planning)
    print("PLAN", json.dumps(dict(stats)), flush=True)
    for path, value in digests.items():
        if digest(path) != value:
            raise RuntimeError("World changed during planning")
    if apply_writes and planned:
        apply(world, cells, planned, digests, stats)
    else:
        print("DRY_RUN_ONLY", flush=True)


def _zones_from(path):
    document = json.loads(Path(path).read_text(encoding="utf-8"))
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


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", type=Path, default=z.WORLD)
    parser.add_argument("--zones", type=Path, default=None)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    world = args.world.resolve()
    if not (world / "region").is_dir():
        raise SystemExit(f"no region folder under {world}")
    with open(world / "session.lock", "r+b") if (world / "session.lock").is_file() else open(os.devnull, "rb") as lock:
        if lock.name != os.devnull:
            import msvcrt
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            run(world, args.zones, args.apply)
        finally:
            if lock.name != os.devnull:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
