#!/usr/bin/env python3
"""
Exports a compact, verified playable map slice from the full master world
(`saves/projecty-world`) without modifying or deleting anything in the master.

The exported directory is a ready-to-use character template matching
`ProjectYCharacterTemplate` (including `project_y_template.sha256`), so it can
be dropped directly into `minecraft/projecty/projecty-world` in a player modpack.

Usage examples:
  py -3 _dev/tools/export-map-slice.py --profile t1-agroprom --buffer 2 --zip
  py -3 _dev/tools/export-map-slice.py --profile t1-agroprom --buffer 1 --zip
  py -3 _dev/tools/export-map-slice.py --profile t1-south --buffer 2 --zip
  py -3 _dev/tools/export-map-slice.py --profile custom --regions -13:-8,1:7
"""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import math
import os
import re
import shutil
import struct
import sys
import zipfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
ZONES_PATH = REPO_ROOT / "maps" / "stalwar-1.20.1" / "zones" / "raidpack_zones.json"
DEFAULT_OUTPUT_ROOT = REPO_ROOT / "maps" / "_releases" / "slices"

# Mirrors ProjectYCharacterTemplate.java snapshot rules exactly
ROOT_FILES = {"level.dat", "project_y_zones.json", "project_y_raid_life.json", "raidpack_zones.json"}
ROOT_DIRS = {"region", "poi", "entities", "customnpcs", "datapacks", "serverconfig"}
REGION_FILTERED_DIRS = {"region", "poi", "entities"}
DIMENSION_DIRS = {"DIM-1", "DIM1"}
DIMENSION_SUBDIRS = {"region", "poi"}
GENERATED_DATA = {
    "project_y_regions.dat",
    "project_y_zone_annotations.dat",
    "project_y_hideout.dat",
    "JMPlayerSettings.dat",
    "capabilities.dat",
    "WorldUUID.dat",
}
MANIFEST_NAME = "project_y_template.sha256"
MCA_RE = re.compile(r"^r\.(-?\d+)\.(-?\d+)\.mca$")

# Named release profiles: which boundary/zone IDs from raidpack_zones.json to include
PROFILES: dict[str, list[str]] = {
    "t1-agroprom": ["safe_zone", "raid_boundary"],
    "t1-t2": ["safe_zone", "raid_boundary", "svalka_boundary"],
    "t1-south": [
        "safe_zone",
        "raid_boundary",
        "svalka_boundary",
        "cordon_boundary",
        "kishka_boundary",
        "dark_valley_boundary",
    ],
}


def resolve_default_world() -> Path:
    env_inst = os.environ.get("RAIDPACK_PRISM_INSTANCE") or os.environ.get("PROJECT_Y_PRISM_INSTANCE")
    if env_inst:
        return Path(env_inst) / "minecraft" / "saves" / "projecty-world"
    appdata = os.environ.get("APPDATA")
    if appdata:
        instances = Path(appdata) / "PrismLauncher" / "instances"
        for name in ("RaidPack", "Project Y - TaCZ"):
            candidate = instances / name / "minecraft" / "saves" / "projecty-world"
            if candidate.is_dir():
                return candidate
        return instances / "RaidPack" / "minecraft" / "saves" / "projecty-world"
    raise SystemExit("Cannot locate Prism instance; pass --source-world explicitly.")


def read_level_spawn(level_dat: Path) -> tuple[int, int] | None:
    try:
        with gzip.open(level_dat, "rb") as f:
            raw = f.read()
        ix = raw.find(b"SpawnX")
        iz = raw.find(b"SpawnZ")
        if ix != -1 and iz != -1:
            sx = struct.unpack(">i", raw[ix + 6 : ix + 10])[0]
            sz = struct.unpack(">i", raw[iz + 6 : iz + 10])[0]
            return sx, sz
    except Exception:
        pass
    return None


def bounds_for_zone_ids(zones_file: Path, zone_ids: list[str]) -> tuple[int, int, int, int]:
    with zones_file.open("r", encoding="utf-8") as f:
        data = json.load(f)
    wanted = set(zone_ids)
    found: set[str] = set()
    xs: list[float] = []
    zs: list[float] = []
    for obj in data.get("objects", []):
        oid = obj.get("id", "")
        if oid not in wanted:
            continue
        found.add(oid)
        if "min" in obj and "max" in obj:
            xs.extend([obj["min"]["x"], obj["max"]["x"]])
            zs.extend([obj["min"]["z"], obj["max"]["z"]])
        elif "points" in obj:
            for p in obj["points"]:
                xs.append(p["x"])
                zs.append(p["z"])
        elif "position" in obj:
            xs.append(obj["position"]["x"])
            zs.append(obj["position"]["z"])
    missing = wanted - found
    if missing:
        raise SystemExit(f"Zone ID(s) not found in {zones_file}: {sorted(missing)}")
    return (
        math.floor(min(xs) / 512.0),
        math.floor(max(xs) / 512.0),
        math.floor(min(zs) / 512.0),
        math.floor(max(zs) / 512.0),
    )


def parse_regions_spec(spec: str) -> tuple[int, int, int, int]:
    m = re.match(r"^\s*(-?\d+)\s*:\s*(-?\d+)\s*,\s*(-?\d+)\s*:\s*(-?\d+)\s*$", spec)
    if not m:
        raise SystemExit(f"Invalid --regions format '{spec}'. Expected X0:X1,Z0:Z1 (e.g. -13:-8,1:7).")
    x0, x1, z0, z1 = (int(m.group(i)) for i in range(1, 5))
    return min(x0, x1), max(x0, x1), min(z0, z1), max(z0, z1)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def should_include_file(rel: Path, rx_range: tuple[int, int], rz_range: tuple[int, int]) -> bool:
    parts = rel.parts
    if not parts:
        return False
    first = parts[0]
    if len(parts) == 1:
        return first in ROOT_FILES
    if first in ROOT_DIRS:
        if first in REGION_FILTERED_DIRS and len(parts) == 2:
            m = MCA_RE.match(parts[1])
            if not m:
                return False
            rx, rz = int(m.group(1)), int(m.group(2))
            return rx_range[0] <= rx <= rx_range[1] and rz_range[0] <= rz <= rz_range[1]
        return True
    if first == "data":
        return parts[-1] not in GENERATED_DATA
    if first in DIMENSION_DIRS and len(parts) >= 3 and parts[1] in DIMENSION_SUBDIRS:
        return True
    return False


def export_slice(
    source_world: Path,
    dest_dir: Path,
    rx_range: tuple[int, int],
    rz_range: tuple[int, int],
    make_zip: bool,
) -> None:
    if not (source_world / "level.dat").is_file():
        raise SystemExit(f"Source world missing level.dat: {source_world}")

    # Verify spawn lies inside slice
    spawn = read_level_spawn(source_world / "level.dat")
    if spawn is not None:
        srx, srz = math.floor(spawn[0] / 512.0), math.floor(spawn[1] / 512.0)
        if not (rx_range[0] <= srx <= rx_range[1] and rz_range[0] <= srz <= rz_range[1]):
            raise SystemExit(
                f"World spawn ({spawn[0]}, {spawn[1]}) in region ({srx}, {srz}) falls outside slice "
                f"X[{rx_range[0]}..{rx_range[1]}] Z[{rz_range[0]}..{rz_range[1]}]!"
            )

    if dest_dir.exists():
        shutil.rmtree(dest_dir)
    dest_dir.mkdir(parents=True, exist_ok=True)

    manifest_entries: dict[str, str] = {}
    region_count = 0
    total_bytes = 0

    for root, _, files in os.walk(source_world):
        root_path = Path(root)
        for fn in files:
            src_file = root_path / fn
            rel = src_file.relative_to(source_world)
            if not should_include_file(rel, rx_range, rz_range):
                continue
            dst_file = dest_dir / rel
            dst_file.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src_file, dst_file)
            rel_posix = rel.as_posix()
            manifest_entries[rel_posix] = sha256_file(dst_file)
            total_bytes += dst_file.stat().st_size
            if rel.parts[0] == "region" and fn.endswith(".mca"):
                region_count += 1

    # Always ensure canonical raidpack_zones.json is included and up to date
    if ZONES_PATH.is_file():
        zones_dst = dest_dir / "raidpack_zones.json"
        shutil.copy2(ZONES_PATH, zones_dst)
        manifest_entries["raidpack_zones.json"] = sha256_file(zones_dst)

    if region_count == 0:
        raise SystemExit("Exported slice has 0 region .mca files — check region bounds!")

    manifest_lines = [f"{digest}  {name}" for name, digest in sorted(manifest_entries.items())]
    (dest_dir / MANIFEST_NAME).write_text("\n".join(manifest_lines) + "\n", encoding="utf-8")

    print(f"Exported slice -> {dest_dir}")
    print(f"  Region bounds : X[{rx_range[0]}..{rx_range[1]}] Z[{rz_range[0]}..{rz_range[1]}] "
          f"(blocks X[{rx_range[0]*512}..{(rx_range[1]+1)*512}] Z[{rz_range[0]*512}..{(rz_range[1]+1)*512}])")
    if spawn is not None:
        print(f"  World spawn   : ({spawn[0]}, {spawn[1]}) [OK inside slice]")
    print(f"  Overworld mca : {region_count} region files")
    print(f"  Total files   : {len(manifest_entries)} (+ SHA-256 manifest)")
    print(f"  Unpacked size : {total_bytes / 1048576:.1f} MB")

    if make_zip:
        zip_path = dest_dir.with_suffix(".zip")
        if zip_path.exists():
            zip_path.unlink()
        with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
            for name in sorted(manifest_entries.keys()):
                zf.write(dest_dir / name, arcname=f"projecty-world/{name}")
            zf.write(dest_dir / MANIFEST_NAME, arcname=f"projecty-world/{MANIFEST_NAME}")
        print(f"  Zipped archive: {zip_path} ({zip_path.stat().st_size / 1048576:.1f} MB)")


def main() -> None:
    parser = argparse.ArgumentParser(description="Export a compact map slice from master projecty-world.")
    parser.add_argument(
        "--profile",
        choices=list(PROFILES.keys()) + ["custom"],
        default="t1-agroprom",
        help="Named location profile (default: t1-agroprom).",
    )
    parser.add_argument(
        "--buffer",
        type=int,
        default=2,
        help="Extra buffer regions around profile bounds on each side (1 region = 512 blocks; default: 2).",
    )
    parser.add_argument(
        "--regions",
        type=str,
        default=None,
        help="Explicit region bounds X0:X1,Z0:Z1 (required for --profile custom).",
    )
    parser.add_argument(
        "--source-world",
        type=Path,
        default=None,
        help="Path to master projecty-world (defaults to active Prism instance saves/projecty-world).",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help="Destination folder for the exported slice.",
    )
    parser.add_argument(
        "--zip",
        action="store_true",
        help="Also create a compressed .zip ready for modpack distribution.",
    )
    args = parser.parse_args()

    source_world = args.source_world or resolve_default_world()
    if args.profile == "custom":
        if not args.regions:
            raise SystemExit("--regions X0:X1,Z0:Z1 is required when --profile custom.")
        x0, x1, z0, z1 = parse_regions_spec(args.regions)
    else:
        bx0, bx1, bz0, bz1 = bounds_for_zone_ids(ZONES_PATH, PROFILES[args.profile])
        buf = max(0, args.buffer)
        x0, x1, z0, z1 = bx0 - buf, bx1 + buf, bz0 - buf, bz1 + buf

    dest_dir = args.output or (DEFAULT_OUTPUT_ROOT / f"{args.profile}-buf{args.buffer}")
    export_slice(source_world, dest_dir, (x0, x1), (z0, z1), make_zip=args.zip)


if __name__ == "__main__":
    main()
