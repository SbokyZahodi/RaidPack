"""Connected terrain infill for a raid contour (the Agroprom/Svalka seam pass).

Fit connected ramps within one block above exposed natural terrain. A prior
infill journal can identify generated ramps eligible for local seam repair.
Structures, vegetation, water and protected zones stay fixed.

Dry-run by default. --apply locks the world, backs up every touched region,
stages and verifies the new regions, and rolls back on failure.
"""

from __future__ import annotations

import argparse
import copy
import json
import math
import os
import shutil
import struct
import tempfile
import time
from collections import Counter, defaultdict
from datetime import datetime
from pathlib import Path
from types import SimpleNamespace

import smooth_patch as p
import smooth_profile as profile
import smooth_surface as surface
import smooth_terrain as old
from smooth_connected_infill import FRAME_NAMES, plan, reconcile_joins
from terrace_seam_trial import canonical, from_json, known_entity
from nbtlib import get, get_list, set_value

BACKUPS = Path(__file__).resolve().parents[2] / "backups"
INSTANCE = Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ/minecraft"
DEFAULT_WORLD = INSTANCE / "saves/projecty-world"
CANONICAL_ZONES = Path(__file__).resolve().parents[3] / "maps/stalwar-1.20.1/zones/project_y_zones.json"
COLLAPSIBLE = "framedblocks:framed_collapsible_block"
AIR_STATE = {"Name": (8, "minecraft:air")}


def boundary_id(zone):
    return zone if zone.endswith("_boundary") else zone + "_boundary"


def bump_stamps(path, changed, moment=None):
    """Refresh per-chunk header timestamps for the chunks a run rewrote."""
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
    return {path.relative_to(world).as_posix(): digest(path)
            for path in sorted(world.rglob("*"))
            if path.is_file() and path.name != "session.lock"}


def column_state(sections, y, local):
    bs = get(sections.get(y // 16, {}), "block_states")
    if not bs:
        return AIR_STATE
    palette = get_list(bs, "palette")
    raw = get(bs, "data")
    if raw is None:
        return palette[0]
    index = (y & 15) * 256 + local[1] * 16 + local[0]
    bits = old.bits_for(len(palette))
    per = 64 // bits
    return palette[(raw[index // per] >> ((index % per) * bits)) & ((1 << bits) - 1)]


def matching_infill(record, state, entity, support):
    return (old.name(support) in surface.NATURAL
            and canonical(state) == canonical(from_json(record["after"]))
            and known_entity([entity], from_json(record["entity"]))
            and support == get(get(entity, "camo"), "state"))


# ------------------------------------------------------------------ surface
def read_surface(world, polygon, exclusions, history=None):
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
                    sections = {section_y(sec): sec for sec in get_list(root, "sections")}
                    for sy in sorted(sections, reverse=True):
                        sec = sections[sy]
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
                            in_zone = inside(x + .5, zz + .5, polygon)
                            protected = in_exclusion(x + .5, zz + .5, exclusions) if in_zone else True
                            clear = all(old.name(column_state(sections, yy, local)) in old.AIR
                                        for yy in (y + 1, y + 2))
                            unblocked = (in_zone and not protected and clear
                                         and local not in obstruction
                                         and not any(bx == x and bz == zz and by != y
                                                     for bx, by, bz in entities))
                            editable = unblocked and not framed and not be
                            cell = {"y": y, "heights": heights,
                                    "camo": copy.deepcopy(state) if editable else None,
                                    "editable": editable, "in_zone": in_zone}
                            if history is not None and framed:
                                support = column_state(sections, y - 1, local)
                                if old.name(support) in surface.NATURAL:
                                    cell["y"] = y - 1
                                record = history.get((x, y, zz))
                                if (record and unblocked
                                        and matching_infill(record, state, be, support)):
                                    cell.update(editable=True, camo=copy.deepcopy(support),
                                                existing_infill=(state, be, from_json(record["before"])))
                                    stats["recognized_infill"] += 1
                            cells[x, zz] = cell
                            if in_zone:
                                stats["terrain_columns"] += 1
                                stats["existing_framed" if framed else "natural"] += 1
                                stats["eligible" if editable else "fixed"] += 1
            print("SURFACE_REGION", rx, rz, dict(stats), flush=True)
    # Static/dynamic entity columns are excluded as well; do not raise their floor.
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
                        ex, ez = math.floor(pos[0]), math.floor(pos[2])
                        for dx in (-1, 0, 1):
                            for dz in (-1, 0, 1):
                                cell = cells.get((ex + dx, ez + dz))
                                if cell and cell["editable"]:
                                    cell["editable"] = False
                                    cell["camo"] = None
                                    cell.pop("existing_infill", None)
                                    stats["entity_protected"] += 1
    return cells, digests, stats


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


def zones_from(path, boundary):
    document = json.loads(Path(path).read_text(encoding="utf-8"))
    try:
        area = next(o for o in document["objects"] if o["id"] == boundary)
    except StopIteration as exc:
        raise SystemExit(f"zone boundary not found: {boundary}") from exc
    polygon = [(v["x"], v["z"]) for v in area["points"]]
    exclusions = []
    for o in document["objects"]:
        if o["id"] == boundary:
            continue
        if o.get("kind") == "region" and o.get("min"):
            exclusions.append((o["id"], o["min"], o["max"]))
        elif o.get("kind") == "point":
            p0 = o["position"]
            exclusions.append((o["id"], {"x": p0["x"] - 8, "z": p0["z"] - 8},
                               {"x": p0["x"] + 8, "z": p0["z"] + 8}))
    return polygon, exclusions


def load_infill_history(path):
    raw = path.read_bytes()
    document = json.loads(raw)
    if document.get("status") != "applied_verified":
        raise ValueError("Repair needs a successfully applied infill journal")
    edits = {}
    for edit in document["edits"]:
        if (get(edit["after"], "Name") == COLLAPSIBLE and edit.get("entity")
                and get(get(edit["after"], "Properties"), "face") == "up"
                and get(edit["entity"], "face") == 1
                and old.name(edit["before"]) in old.AIR):
            edits[tuple(edit["pos"])] = edit
    if not edits:
        raise ValueError("No additive terrain ramps in the source journal")
    import hashlib
    backup = path.with_name(path.name.removesuffix("-report.json"))
    if not (backup / "region").is_dir() and document.get("backup"):
        backup = Path(document["backup"])
    reference = backup / "region"
    return edits, hashlib.sha256(raw).hexdigest(), reference if reference.is_dir() else None


def changed_ground(cells, planned, reference):
    """Find new fills above terrain edited since the source run."""
    chunks_by_region = defaultdict(lambda: defaultdict(list))
    for x, z in planned:
        chunks_by_region[x // 512, z // 512][x // 16, z // 16].append((x, z))
    for (rx, rz), by_chunk in chunks_by_region.items():
        path = reference / f"r.{rx}.{rz}.mca"
        if not path.is_file():
            # Region-only backups do not contain the untouched side of each join.
            continue
        blob = path.read_bytes()
        for (cx, cz), columns in by_chunk.items():
            entry = old.read_chunk_from_region(blob, cx, cz)
            if entry is None:
                yield from columns
                continue
            root = old.read_nbt(entry[0])[1]
            sections = {section_y(sec): sec for sec in get_list(root, "sections")}
            for x, z in columns:
                cell = cells[x, z]
                y, local = cell["y"], (x & 15, z & 15)
                if (column_state(sections, y, local) != cell["camo"]
                        or any(old.name(column_state(sections, yy, local)) not in old.AIR
                               for yy in (y + 1, y + 2))):
                    yield x, z


def repair_plan(cells, reference=None):
    checked = set()
    protected = 0
    while True:
        planned = reconcile_joins(cells, {}, repair=True)
        if reference is None:
            return planned, protected
        pending = {q for q in planned if "existing_infill" not in cells[q]} - checked
        blocked = set(changed_ground(cells, pending, reference))
        if not blocked:
            return planned, protected
        for q in blocked:
            cells[q]["editable"] = False
        checked.update(pending)
        protected += len(blocked)


def cell_edit(cell, pos, heights):
    existing = cell.get("existing_infill")
    if existing:
        before_state, before_entity, air = existing
    else:
        before_state, before_entity = None, None
    base = 16 * pos[1]
    if not base <= min(heights) <= max(heights) <= base + 16:
        raise ValueError(f"Terrain profile exceeds its supported layer: {pos}")
    if max(heights) == base:
        if not existing:
            raise ValueError("Empty fill profile")
        state, entity = air, None
    elif min(heights) == base + 16:
        state, entity = copy.deepcopy(cell["camo"]), None
    else:
        state, entity = p.deform(pos, cell["camo"], heights)
        if existing:
            offsets = entity["offsets"]
            state, entity = before_state, copy.deepcopy(before_entity)
            entity["offsets"] = offsets
        assert profile.decode(state, entity, pos[1]) == heights
    return before_state, before_entity, state, entity


def replace_verified(source, target, expected):
    with tempfile.NamedTemporaryFile(dir=target.parent, prefix=".commit-", suffix=".mca",
                                     delete=False) as handle:
        temp = Path(handle.name)
    try:
        shutil.copyfile(source, temp)
        if digest(temp) != expected:
            raise RuntimeError("Region copy hash mismatch")
        os.replace(temp, target)
    finally:
        temp.unlink(missing_ok=True)


# -------------------------------------------------------------------- apply
def apply(world, cells, planned, digests, stats, label, source_sha=None):
    from svalka_build import verify_chunk
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    name = world.name + "-" + stamp + "-before-" + label
    backup = BACKUPS / name
    while backup.exists():
        stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
        name = world.name + "-" + stamp + "-before-" + label
        backup = BACKUPS / name

    for path, value in digests.items():
        if digest(path) != value:
            raise RuntimeError("World changed after survey")
    before = manifest(world)
    for key, value in digests.items():
        if before[Path(key).relative_to(world).as_posix()] != value:
            raise RuntimeError("World changed after survey")

    touched_regions = sorted({f"r.{x // 512}.{z // 512}.mca" for x, z in planned})
    backup_region = backup / "region"
    backup_region.mkdir(parents=True)
    (backup / "world-before-sha256.json").write_text(
        json.dumps(before, indent=2), encoding="utf-8")
    for filename in touched_regions:
        source = world / "region" / filename
        shutil.copy2(source, backup_region / filename)
        if digest(backup_region / filename) != before["region/" + filename]:
            raise RuntimeError("Backup verification failed")
    print("VERIFIED_BACKUP", str(backup), len(touched_regions), "region files", flush=True)

    stage = Path(tempfile.mkdtemp(prefix=label + "-", dir=BACKUPS)).resolve()
    report = BACKUPS / (name + "-report.json")
    journal = {"backup": str(backup), "status": "preparing",
               "statistics": dict(stats), "edits": []}
    if source_sha is not None:
        journal.update(world=str(world), repair_source_sha256=source_sha)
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
            section_roots = {q: {section_y(sec): sec for sec in get_list(root, "sections")}
                             for q, root in chunks.items()}
            positions = defaultdict(set)
            entities = {}
            expected = SimpleNamespace(edits={}, bes={})
            for x, zz in columns:
                cell = cells[x, zz]
                y, hs = cell["y"] + 1, planned[x, zz]
                root = chunks[x // 16, zz // 16]
                key = (x // 16, zz // 16, y // 16)
                if key not in sections:
                    sec = section_roots[x // 16, zz // 16][y // 16]
                    bs = get(sec, "block_states")
                    pal = get_list(bs, "palette")
                    raw = get(bs, "data")
                    ids = (old.unpack(raw, old.bits_for(len(pal)))
                           if raw is not None else [0] * 4096)
                    sections[key] = (bs, pal, ids)
                bs, pal, ids = sections[key]
                index = (y & 15) * 256 + (zz & 15) * 16 + (x & 15)
                pos = x, y, zz
                chunk = x // 16, zz // 16
                if chunk not in entities:
                    bes = get_list(root, "block_entities")
                    by_pos = {tuple(get(be, k) for k in ("x", "y", "z")): be for be in bes}
                    if len(by_pos) != len(bes):
                        raise RuntimeError(f"Duplicate block entity positions in {chunk}")
                    entities[chunk] = by_pos
                by_pos = entities[chunk]
                before_state, before_entity = pal[ids[index]], by_pos.get(pos)
                known_state, known_be, state, entity = cell_edit(cell, pos, hs)
                if known_state is None:
                    if old.name(before_state) not in old.AIR or before_entity is not None:
                        raise RuntimeError(f"Infill position is occupied: {pos}")
                elif before_state != known_state or before_entity != known_be:
                    raise RuntimeError(f"Infill ramp changed after survey: {pos}")
                support_key = (*chunk, (y - 1) // 16)
                if support_key in sections:
                    _, support_palette, support_ids = sections[support_key]
                    support_index = ((y - 1) & 15) * 256 + (zz & 15) * 16 + (x & 15)
                    support = support_palette[support_ids[support_index]]
                else:
                    support = column_state(section_roots[chunk], y - 1, (x & 15, zz & 15))
                if support != cell["camo"]:
                    raise RuntimeError(f"Infill support changed after survey: {pos}")
                if state not in pal:
                    pal.append(copy.deepcopy(state))
                ids[index] = pal.index(state)
                if entity:
                    by_pos[pos] = entity
                    expected.bes[pos] = entity
                else:
                    by_pos.pop(pos, None)
                expected.edits[pos] = state
                positions[chunk].add(pos)
                journal["edits"].append({"pos": pos, "before": copy.deepcopy(before_state),
                                         "before_entities": [before_entity] if before_entity else [],
                                         "after": state, "entity": entity})
                changed.add((x // 16, zz // 16))
            for bs, pal, ids in sections.values():
                set_value(bs, "data", 12, old.pack(ids, old.bits_for(len(pal))))
            for key, root in chunks.items():
                set_value(root, "block_entities", 9, (10, list(entities[key].values())))
                root.pop("Heightmaps", None)
                set_value(root, "isLightOn", 1, 0)
                for sec in get_list(root, "sections"):
                    sec.pop("BlockLight", None)
                    sec.pop("SkyLight", None)
            old.rewrite_regions(str(stage), chunks, originals, {str(destination): original}, changed)
            bump_stamps(destination, changed)
            staged = destination.read_bytes()
            for key, root in chunks.items():
                a = old.read_chunk_from_region(original, *key)[0]
                name_tag, before_root = old.read_nbt(a)
                assert old.write_nbt(name_tag, before_root) == a, f"NBT round-trip failed in {key}"
                after_root = old.read_nbt(old.read_chunk_from_region(staged, *key)[0])[1]
                assert after_root == root
                verify_chunk(before_root, after_root, key, positions[key], expected)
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
            if digest(target) != before["region/" + target.name]:
                raise RuntimeError(f"Region changed just before commit: {target}")
            replace_verified(staged, target, expected)
            committed.append(target)
            if digest(target) != expected:
                raise RuntimeError("Commit hash mismatch")
        after = manifest(world)
        expected_changes = {"region/" + filename for filename in touched_regions}
        if set(before) != set(after):
            raise RuntimeError("World file list changed during commit")
        unexpected = {key for key in before
                      if key not in expected_changes and before[key] != after[key]}
        if unexpected:
            raise RuntimeError("Unexpected world changes: " + ", ".join(sorted(unexpected)[:5]))
        (backup / "world-after-sha256.json").write_text(
            json.dumps(after, indent=2), encoding="utf-8")
        journal["status"] = "applied_verified"
        report.write_text(json.dumps(journal, separators=(",", ":")), encoding="utf-8")
        print("APPLIED_VERIFIED", len(planned), "columns", str(report), flush=True)
    except BaseException:
        for target in reversed(committed):
            expected = before["region/" + target.name]
            replace_verified(backup_region / target.name, target, expected)
            assert digest(target) == expected
        journal["status"] = "rolled_back"
        report.write_text(json.dumps(journal, separators=(",", ":")), encoding="utf-8")
        raise
    finally:
        assert stage.parent == BACKUPS.resolve() and stage.name.startswith(label + "-")
        shutil.rmtree(stage, ignore_errors=True)


def run(world, zones_path, boundary, apply_writes, repair_from=None):
    polygon, exclusions = zones_from(zones_path, boundary)
    label = boundary.removesuffix("_boundary") + "-infill"
    history, source_sha, reference = None, None, None
    if repair_from is not None:
        history, source_sha, reference = load_infill_history(repair_from)
        label += "-joins"
        for report in BACKUPS.glob(f"{world.name}-*-before-{label}-report.json"):
            receipt = json.loads(report.read_bytes())
            if (receipt.get("status") == "applied_verified"
                    and receipt.get("world") == str(world)
                    and receipt.get("repair_source_sha256") == source_sha):
                print("ALREADY_REPAIRED", report, flush=True)
                return

    cells, digests, stats = read_surface(world, polygon, exclusions, history)
    if history is None:
        planned, planning = plan(cells)
        stats.update(planning)
    else:
        planned, later_ground = repair_plan(cells, reference)
        stats["later_ground_protected"] = later_ground
        stats["adjusted_existing_ramps"] = sum("existing_infill" in cells[q] for q in planned)
        stats["new_ramps"] = len(planned) - stats["adjusted_existing_ramps"]
    stats["planned_columns"] = len(planned)
    stats["planned_chunks"] = len({(x // 16, z // 16) for x, z in planned})
    stats["planned_regions"] = len({(x // 512, z // 512) for x, z in planned})
    print("PLAN", json.dumps(dict(stats)), flush=True)
    for path, value in digests.items():
        if digest(path) != value:
            raise RuntimeError("World changed during planning")
    if apply_writes and planned:
        apply(world, cells, planned, digests, stats, label, source_sha)
    else:
        print("DRY_RUN_ONLY", flush=True)


def main(zone=None):
    from svalka_smooth_transaction import locked
    parser = argparse.ArgumentParser(description=__doc__)
    if zone is None:
        parser.add_argument("--zone", required=True, help="raid id, e.g. cordon or kishka")
        parser.add_argument("--boundary")
    parser.add_argument("--world", type=Path, default=DEFAULT_WORLD)
    parser.add_argument("--zones", type=Path)
    parser.add_argument("--repair-from", type=Path,
                        help="journal from a previously applied infill pass")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    world = args.world.resolve()
    if not (world / "region").is_dir():
        parser.error(f"no region folder under {world}")
    boundary = boundary_id(zone) if zone else args.boundary or boundary_id(args.zone)
    zones_path = args.zones or (CANONICAL_ZONES if zone == "svalka" and world == DEFAULT_WORLD.resolve()
                               else world / "project_y_zones.json")
    if (world / "session.lock").is_file():
        with locked(world):
            run(world, zones_path, boundary, args.apply, args.repair_from)
    elif args.apply:
        parser.error(f"missing world lock file: {world / 'session.lock'}")
    else:
        run(world, zones_path, boundary, False, args.repair_from)


if __name__ == "__main__":
    main()
