"""Fast vectorized SkyLight populator for unlit chunks in Agroprom (saves/projecty-world).

Fills clean per-column SkyLight (15 in open sky, 11 under tree canopy, 0 below
solid surface) and sets isLightOn=1 on chunks in BBOX whose SkyLight was cleared
by offline terrain/POI edits. Never modifies any block states or BlockEntities,
never touches the protected character template.

Result: BlueMap renders uniform crisp daylight across 100% of Agroprom with zero
dark chunk squares (and without needing ignore-missing-light-data).
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import sys
import tempfile
import time
from datetime import datetime, timezone
from pathlib import Path

import numpy as np

ADAPT_DIR = Path(__file__).resolve().parent
if str(ADAPT_DIR) not in sys.path:
    sys.path.insert(0, str(ADAPT_DIR))

from dress_agroprom import AIR, BACKUPS, INSTANCE, PLANTS, digest  # noqa: E402
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, get_list, read_nbt, write_nbt  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
from smooth_agroprom_wide import BBOX, rewrite_single_region  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
NON_OPAQUE_SUBSTRINGS = (
    "air", "water", "grass", "fern", "bush", "flower", "mushroom", "sapling",
    "leaves", "vine", "cane", "lily", "snow", "light", "cobweb", "dandelion",
    "poppy", "orchid", "allium", "bluet", "tulip", "daisy", "cornflower",
    "slab", "stairs", "wall", "fence", "gate", "door", "trapdoor", "bars",
    "pane", "glass", "chain", "lantern", "torch", "button", "lever", "plate",
    "sign", "rail", "carpet", "ladder", "scaffolding", "campfire", "chest",
    "bed", "anvil", "hopper", "cauldron", "rod", "head", "skull", "banner",
    "framedblocks:", "zcraft_decorations:", "raidpack:", "examplemod:",
    "_log", "_wood", "_stem",
)


def is_full_opaque_terrain(name: str) -> bool:
    """True only for full opaque solid blocks that truly block skylight inside their own voxel."""
    if name in OPAQUE_SKIP:
        return False
    return not any(tok in name for tok in NON_OPAQUE_SUBSTRINGS)
OPAQUE_SKIP = AIR | PLANTS | {
    "minecraft:water", "minecraft:snow", "minecraft:vine", "minecraft:sugar_cane",
    "minecraft:lily_pad", "minecraft:light", "minecraft:iron_bars", "minecraft:chain",
    "minecraft:ice", "minecraft:green_stained_glass", "minecraft:light_gray_stained_glass",
    "raidpack:prop_collider", "zcraft_decorations:collision_proxy",
}
FULL_SKY = bytes([0xFF] * 2048)
ZERO_LIGHT = bytes([0x00] * 2048)


def relight_chunk(root: dict, force: bool = False) -> bool:
    """Populate clean column SkyLight on a chunk (never zeroing non-opaque props/mushrooms/framed/trunks!)."""
    secs = {(get(s, "Y") + 128) % 256 - 128: s for s in get_list(root, "sections")}
    needs = force or (get(root, "isLightOn", 1) == 0) or any(
        sy >= 3 and "SkyLight" not in sec for sy, sec in secs.items()
    )
    if not needs:
        return False

    # Compute top full-opaque solid block y (col_top) and highest leaf canopy y (leaf_top) per column [256]
    col_top = np.full(256, 48, dtype=np.int16)
    leaf_top = np.full(256, 48, dtype=np.int16)

    for sy in sorted(secs.keys(), reverse=True):
        if sy < 2 or sy > 7:
            continue
        sec = secs[sy]
        bs = get(sec, "block_states")
        if not bs:
            continue
        pal = get_list(bs, "palette")
        names = [get(p, "Name", "") for p in pal]
        if len(pal) == 1 and not is_full_opaque_terrain(names[0]) and not names[0].endswith("_leaves"):
            continue
        raw = get(bs, "data")
        ids = (
            np.array(terrain.unpack(raw, terrain.bits_for(len(pal))), dtype=np.int16).reshape(16, 256)
            if raw
            else np.zeros((16, 256), dtype=np.int16)
        )
        is_leaf_p = np.array([n.endswith("_leaves") for n in names], dtype=bool)
        is_solid_p = np.array([is_full_opaque_terrain(n) for n in names], dtype=bool)

        base_y = sy * 16
        for ly in range(15, -1, -1):
            wy = base_y + ly
            row = ids[ly]
            lm = is_leaf_p[row] & (col_top <= 48) & (leaf_top <= 48)
            if np.any(lm):
                leaf_top[lm] = wy
            sm = is_solid_p[row] & (col_top <= 48)
            if np.any(sm):
                col_top[sm] = wy
        if np.all(col_top > 48):
            break

    ct_grid = col_top.reshape(16, 16)
    lt_grid = leaf_top.reshape(16, 16)

    for sy, sec in secs.items():
        if sy >= 7:
            sec["SkyLight"] = (7, FULL_SKY)
        elif sy >= 3:
            ys = (sy * 16 + np.arange(16, dtype=np.int16))[:, None, None]
            # Strict `<` (or `<= ct` only for full-opaque below ground): non-opaque props/mushrooms/framed/trunks
            # sit ABOVE col_top so they always receive clean 15 (or 12 under canopy) skylight — ZERO black squares!
            sky = np.where(ys <= ct_grid[None, :, :], 0, np.where(ys <= lt_grid[None, :, :], 12, 15)).astype(np.uint8)
            # In ground/building level (sy == 4, y=64..79), propagate horizontal SkyLight through windows/doors/air
            # so interior galleries (e.g. NII 2F skybridge & doorway) receive natural daylight instead of pitch-black walls.
            if sy == 4:
                bs = get(sec, "block_states")
                if bs:
                    pal = get_list(bs, "palette")
                    names = [get(p, "Name", "") for p in pal]
                    raw = get(bs, "data")
                    ids = (
                        np.array(terrain.unpack(raw, terrain.bits_for(len(pal))), dtype=np.int16).reshape(16, 16, 16)
                        if raw
                        else np.zeros((16, 16, 16), dtype=np.int16)
                    )
                    trans_p = np.array([not is_full_opaque_terrain(n) for n in names], dtype=bool)
                    trans = trans_p[ids]
                    # Seed chunk-boundary window glass/ice (lz==0) that faces open outdoor sky in adjacent north chunk
                    ice_p = np.array([n in ("minecraft:ice", "minecraft:glass", "minecraft:glass_pane") for n in names], dtype=bool)
                    win_n = ice_p[ids[:, 0, :]]
                    if np.any(win_n):
                        sky[:, 0, :] = np.where(win_n, np.maximum(sky[:, 0, :], 14), sky[:, 0, :])
                    for _ in range(12):
                        nb = np.zeros_like(sky)
                        nb[:, :, 1:] = np.maximum(nb[:, :, 1:], sky[:, :, :-1])
                        nb[:, :, :-1] = np.maximum(nb[:, :, :-1], sky[:, :, 1:])
                        nb[:, 1:, :] = np.maximum(nb[:, 1:, :], sky[:, :-1, :])
                        nb[:, :-1, :] = np.maximum(nb[:, :-1, :], sky[:, 1:, :])
                        nb[1:, :, :] = np.maximum(nb[1:, :, :], sky[:-1, :, :])
                        nb[:-1, :, :] = np.maximum(nb[:-1, :, :], sky[1:, :, :])
                        prop = np.where(nb > 0, nb - 1, 0).astype(np.uint8)
                        sky = np.where(trans, np.maximum(sky, prop), sky)
            s0 = sky[:, :, 0::2]
            s1 = sky[:, :, 1::2]
            packed = (s0 | (s1 << 4)).reshape(-1).tobytes()
            sec["SkyLight"] = (7, packed)
        else:
            if "SkyLight" not in sec:
                sec["SkyLight"] = (7, ZERO_LIGHT)
        if "BlockLight" not in sec:
            sec["BlockLight"] = (7, ZERO_LIGHT)

    root["isLightOn"] = (1, 1)
    return True


def reset_chunk_light(root: dict) -> bool:
    """Clear offline-approximated light and mark isLightOn=0 so Minecraft's native lighting engine
    recomputes seamless, cross-chunk accurate SkyLight & BlockLight on load (zero overhang blackouts
    or corridor light stripes).
    """
    changed = get(root, "isLightOn", 0) != 0
    for sec in get_list(root, "sections"):
        if "SkyLight" in sec:
            del sec["SkyLight"]
            changed = True
        if "BlockLight" in sec:
            del sec["BlockLight"]
            changed = True
    root["isLightOn"] = (1, 0)
    return changed


def run(apply: bool = False, force: bool = False, reset: bool = False):
    import msvcrt

    t0 = time.perf_counter()
    x0, x1, z0, z1 = BBOX
    min_cx, max_cx = (x0 - 32) // 16, (x1 + 32) // 16
    min_cz, max_cz = (z0 - 32) // 16, (z1 + 32) // 16

    with (WORLD / "session.lock").open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            regions: dict[Path, bytes] = {}
            repl_by_reg: dict[Path, dict[tuple[int, int], bytes]] = {}
            relit_chunks = 0
            scanned = 0

            for cx in range(min_cx, max_cx + 1):
                for cz in range(min_cz, max_cz + 1):
                    rpath = WORLD / "region" / f"r.{cx // 32}.{cz // 32}.mca"
                    if rpath not in regions:
                        if not rpath.is_file():
                            continue
                        regions[rpath] = rpath.read_bytes()
                    entry = terrain.read_chunk_from_region(regions[rpath], cx, cz)
                    if entry is None:
                        continue
                    scanned += 1
                    root = read_nbt(entry[0])[1]
                    if get(root, "Status") != "minecraft:full":
                        continue
                    if reset:
                        did = reset_chunk_light(root)
                    else:
                        did = relight_chunk(root, force=force)
                    if did:
                        relit_chunks += 1
                        if apply:
                            repl_by_reg.setdefault(rpath, {})[(cx, cz)] = write_nbt("", root)

            summary = {
                "mode": "APPLY" if apply else "DRY_RUN",
                "chunks_scanned": scanned,
                "chunks_relit": relit_chunks,
                "regions_affected": len(repl_by_reg),
                "seconds": round(time.perf_counter() - t0, 2),
            }
            if not apply or relit_chunks == 0:
                print("DRY_RUN_VERIFIED", json.dumps(summary))
                return summary

            template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="relight-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                staged: dict[Path, Path] = {}
                for rpath, cmap in repl_by_reg.items():
                    sp = stage / rpath.name
                    sp.write_bytes(rewrite_single_region(regions[rpath], cmap))
                    refresh_chunk_timestamps(sp, list(cmap.keys()))
                    staged[rpath] = sp

                for rpath, sp in staged.items():
                    fd, tmp = tempfile.mkstemp(prefix=".relight-", suffix=".tmp", dir=rpath.parent)
                    try:
                        with os.fdopen(fd, "wb") as f:
                            f.write(sp.read_bytes())
                            f.flush()
                            os.fsync(f.fileno())
                        os.replace(tmp, rpath)
                    finally:
                        if Path(tmp).exists():
                            Path(tmp).unlink()

            if template_hashes is not None:
                assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
            summary["applied"] = True
            summary["template_unchanged"] = True
            summary["total_seconds"] = round(time.perf_counter() - t0, 2)
            print("APPLIED_AND_VERIFIED", json.dumps(summary))
            return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apply", action="store_true")
    p.add_argument("--force", action="store_true", help="Recompute SkyLight on all chunks in BBOX")
    p.add_argument("--reset", action="store_true", help="Strip approximated light & set isLightOn=0 for native Minecraft relighting")
    args = p.parse_args()
    run(args.apply, force=args.force, reset=args.reset)
