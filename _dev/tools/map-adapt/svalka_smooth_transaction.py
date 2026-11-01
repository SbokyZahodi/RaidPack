"""Stage the Agroprom fitter for Svalka, verify, then publish with --apply.

Default invocation creates an offline plan; it never edits the live world.
Use --out <new backup folder>, then --out <same folder> --apply to publish.
The world session lock is held during both planning and publication.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import msvcrt
import os
import shutil
import struct
import tempfile
import time
from collections import defaultdict
from contextlib import contextmanager
from pathlib import Path
from types import SimpleNamespace

import svalka_smooth as smooth
import svalka_build as build
from nbtlib import get, get_list, read_nbt, write_nbt


def digest(path):
    with open(path, "rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def manifest(world):
    return {p.relative_to(world).as_posix(): digest(p)
            for p in world.rglob("*") if p.is_file() and p.name != "session.lock"}


def save(path, data):
    path.write_text(json.dumps(data, indent=2), encoding="utf-8")


@contextmanager
def locked(world):
    with (world / "session.lock").open("r+b") as stream:
        msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            yield
        finally:
            stream.seek(0)
            msvcrt.locking(stream.fileno(), msvcrt.LK_UNLCK, 1)


def journal_plan(out):
    edits, bes, positions, surfaces = {}, {}, defaultdict(set), {}
    for path in sorted((out / "journals").glob("*-batch-*.json.gz")):
        record = json.loads(gzip.decompress(path.read_bytes()))
        for e in record["edits"]:
            pos = tuple(e["pos"])
            edits[pos] = e["after"]
            if e["entity"] is None:
                bes.pop(pos, None)
            else:
                bes[pos] = e["entity"]
            positions[pos[0] // 16, pos[2] // 16].add(pos)
        for pos, heights in record["surface"]:
            surfaces[tuple(pos)] = heights
    # Restore JSON's lists to the NBT representation used by the project reader.
    def nbt(value):
        return read_nbt(write_nbt("", value))[1]
    return SimpleNamespace(edits={p: nbt(s) for p, s in edits.items()},
                           bes={p: nbt(b) for p, b in bes.items()}), positions, surfaces


def verify_regions(out):
    plan, positions, surfaces = journal_plan(out)
    checked, unchanged = 0, 0
    for path in sorted((out / "staged/region").glob("*.mca")):
        original = (out / "region" / path.name).read_bytes()
        final = path.read_bytes()
        rx, rz = map(int, path.name.split(".")[1:3])
        for i in range(1024):
            key = rx * 32 + (i & 31), rz * 32 + (i >> 5)
            a = smooth.s.old.read_chunk_from_region(original, *key)
            b = smooth.s.old.read_chunk_from_region(final, *key)
            assert (a is None) == (b is None), ("Chunk presence changed", key)
            if key not in positions:
                if a:
                    assert a[1] == b[1], ("Unplanned chunk changed", key)
                    assert original[4096+i*4:4100+i*4] == final[4096+i*4:4100+i*4]
                    unchanged += 1
                continue
            before, after = read_nbt(a[0])[1], read_nbt(b[0])[1]
            assert write_nbt(read_nbt(a[0])[0], before) == a[0], "NBT round-trip failed"
            build.verify_chunk(before, after, key, positions[key], plan)
            expected_entities = [b for b in get_list(before, "block_entities")
                                 if tuple(get(b, k) for k in ("x", "y", "z")) not in positions[key]]
            expected_entities.extend(plan.bes[p] for p in positions[key] if p in plan.bes)
            order = lambda b: tuple(get(b, k) for k in ("x", "y", "z"))
            assert sorted(get_list(after, "block_entities"), key=order) == sorted(expected_entities, key=order)
            assert "Heightmaps" not in after
            assert get(after, "isLightOn") == 0
            assert all("BlockLight" not in sec and "SkyLight" not in sec
                       for sec in get_list(after, "sections"))
            for pos in positions[key]:
                assert smooth.inside(pos[0]+.5, pos[2]+.5, REPORT_CONTEXT[0])
                assert not smooth.in_exclusion(pos[0]+.5, pos[2]+.5, REPORT_CONTEXT[1])
                assert smooth.s.old.name(smooth.p.read_state({key: before}, pos)) in smooth.s.NATURAL | smooth.s.old.AIR
                if pos in surfaces:
                    entity = plan.bes[pos]
                    assert get(entity, "face") == 1
                    packed = get(entity, "offsets")
                    offsets = [(packed >> (5*j)) & 31 for j in range(4)]
                    assert all(0 <= v <= 16 for v in offsets)
                    assert [16*(pos[1]+1)-v for v in offsets] == surfaces[pos]
            checked += 1
    return {"changed_chunks_verified": checked, "unchanged_chunks_verified": unchanged,
            "block_cells": len(plan.edits), "block_entities": len(plan.bes),
            "bounds_xyz": [[min(p[i] for p in plan.edits), max(p[i] for p in plan.edits)]
                           for i in range(3)]}


def normalize_stage(out):
    """Invalidate height/light caches and refresh only changed MCA timestamps."""
    _plan, positions, _surfaces = journal_plan(out)
    for path in sorted((out / "staged/region").glob("*.mca")):
        rx, rz = map(int, path.name.split(".")[1:3])
        keys = {k for k in positions if (k[0] // 32, k[1] // 32) == (rx, rz)}
        if not keys:
            continue
        data = path.read_bytes()
        roots, originals = {}, {}
        for key in keys:
            root_name, root = read_nbt(smooth.s.old.read_chunk_from_region(data, *key)[0])
            assert root_name == ""
            root.pop("Heightmaps", None)
            roots[key] = root
            originals[key] = (str(path),)
        smooth.s.old.rewrite_regions(str(out / "staged"), roots, originals,
                                    {str(path): data}, keys)
        data = bytearray(path.read_bytes())
        for cx, cz in keys:
            i = smooth.s.old.chunk_index(cx, cz)
            data[4096+i*4:4100+i*4] = struct.pack(">I", int(time.time()))
        path.write_bytes(data)


def prepare(world, out):
    if out.exists():
        raise RuntimeError("Use a new --out folder for a new plan")
    out.mkdir(parents=True)
    before = manifest(world)
    save(out / "world-before-sha256.json", before)
    polygon, exclusions = REPORT_CONTEXT
    xs, zs = [v[0] for v in polygon], [v[1] for v in polygon]
    for rx in range(min(xs)//512, max(xs)//512+1):
        for rz in range(min(zs)//512, max(zs)//512+1):
            name = f"r.{rx}.{rz}.mca"
            source = world / "region" / name
            if not source.exists():
                continue
            for folder in ("region", "staged/region"):
                target = out / folder / name
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(source, target)
                assert digest(target) == before["region/"+name]
    shutil.copy2(world / "project_y_zones.json", out / "staged/project_y_zones.json")
    smooth.WORLD, smooth.BASE, smooth.BACKUPS = out / "staged", out, out / "journals"
    smooth.BACKUPS.mkdir()
    surface, safe = smooth.surface_grid(polygon, exclusions)
    tiles = smooth.candidate_tiles(safe)
    print("SURFACE", len(surface), "SAFE", len(safe), "TILES", len(tiles), flush=True)
    history = {"known": {}, "previous_tops": {}, "backup": None}
    summary = {"world": str(world), "applied": False, "game_tested": False,
               "tiles": len(tiles), "fitted": 0, "skipped": [], "edits": 0, "deformed": 0}
    for index, batch in enumerate(smooth.plan_batches(tiles)):
        result = smooth.run_batch(batch, polygon, exclusions, apply=True,
                                  history=history, batch_index=index)
        summary["fitted"] += result["fitted"]
        summary["edits"] += result["edits"]
        summary["deformed"] += result["deformed"]
        summary["skipped"].extend(result["failed"])
        if result.get("report"):
            path = Path(result["report"])
            path.with_suffix(".json.gz").write_bytes(gzip.compress(path.read_bytes()))
            path.unlink()
        print("BATCH", index, "FITTED", summary["fitted"], "SKIPPED", len(summary["skipped"]), flush=True)
    normalize_stage(out)
    summary.update(verify_regions(out))
    assert manifest(world) == before, "Live world changed during planning"
    summary["original_sha256"] = {p.name: digest(p) for p in (out / "region").glob("*.mca")}
    summary["staged_sha256"] = {p.name: digest(p) for p in (out / "staged/region").glob("*.mca")}
    save(out / "report.json", summary)
    print("DRY_RUN_VERIFIED", json.dumps({k:v for k,v in summary.items() if k != "skipped"}), flush=True)


def atomic_copy(source, target):
    fd, name = tempfile.mkstemp(prefix=".svalka-smooth-", suffix=".tmp", dir=target.parent)
    try:
        with os.fdopen(fd, "wb") as stream, source.open("rb") as original:
            shutil.copyfileobj(original, stream)
            stream.flush()
            os.fsync(stream.fileno())
        assert digest(name) == digest(source)
        os.replace(name, target)
    finally:
        if os.path.exists(name):
            os.unlink(name)


def publish(world, out):
    summary = json.loads((out / "report.json").read_text())
    assert Path(summary["world"]).resolve() == world and not summary["applied"]
    before = json.loads((out / "world-before-sha256.json").read_text())
    assert manifest(world) == before, "World changed since dry-run; prepare a fresh plan"
    assert summary["original_sha256"] == {p.name: digest(p) for p in (out / "region").glob("*.mca")}
    assert summary["staged_sha256"] == {p.name: digest(p) for p in (out / "staged/region").glob("*.mca")}
    summary.update(verify_regions(out))
    names = [n for n, sha in summary["staged_sha256"].items() if sha != summary["original_sha256"][n]]
    replaced = []
    try:
        for name in sorted(names):
            target = world / "region" / name
            assert digest(target) == summary["original_sha256"][name]
            atomic_copy(out / "staged/region" / name, target)
            replaced.append(name)
        after = manifest(world)
        expected = dict(before)
        expected.update({"region/"+n: summary["staged_sha256"][n] for n in names})
        assert after == expected, "Published world differs from verified plan"
        summary.update(applied=True, regions=len(names), unchanged_world_files_verified=len(before)-len(names))
        save(out / "world-after-sha256.json", after)
        save(out / "report.json", summary)
    except BaseException:
        for name in reversed(replaced):
            atomic_copy(out / "region" / name, world / "region" / name)
        assert manifest(world) == before, "Rollback verification failed"
        raise
    print("APPLIED_AND_VERIFIED", json.dumps({k:v for k,v in summary.items() if k != "skipped"}), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--world", type=Path, default=smooth.WORLD)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    world, out = args.world.resolve(), args.out.resolve()
    assert world.name == "projecty-world" and world.parent.name == "saves"
    smooth.WORLD = world
    REPORT_CONTEXT = smooth.zones()
    canonical = Path(__file__).resolve().parents[3] / "maps/stalwar-1.20.1/zones/project_y_zones.json"
    assert json.loads(canonical.read_text(encoding="utf-8")) == json.loads((world / "project_y_zones.json").read_text(encoding="utf-8")), "Zone sources differ"
    with locked(world):
        if args.apply:
            publish(world, out)
        else:
            prepare(world, out)
