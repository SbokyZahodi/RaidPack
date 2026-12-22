"""Replace the 3 placeholder minecraft:iron_door 1x2 openings (B-12 + NII Lab)
with real sealed raidpack:security_vault_door blocks in saves/projecty-world.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shutil
import tempfile

from build_b12_locked_storage import (
    BACKUPS_DIR,
    WORLD,
    acquire_session_lock,
    patch_mca_timestamps,
    release_session_lock,
)
from dress_agroprom import WorldView, digest, stage_plan, state
from nbtlib import get

DOORS = [
    {"lock": "b12_storage", "lower": (-5538, 65, 2766), "facing": "south"},
    {"lock": "nii_archive", "lower": (-5171, 62, 2344), "facing": "south"},
    {"lock": "nii_lab", "lower": (-5170, 62, 2368), "facing": "north"},
]


class MiniPlan:
    def __init__(self, view: WorldView) -> None:
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.cleared_bes: set[tuple[int, int, int]] = set()
        self.chunks_touched: set[tuple[int, int]] = set()

    def set(self, pos: tuple[int, int, int], blk: dict) -> None:
        self.edits[pos] = blk
        self.chunks_touched.add((pos[0] // 16, pos[2] // 16))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = MiniPlan(view)

    for entry in DOORS:
        x, y, z = entry["lower"]
        for dy, half in ((0, "lower"), (1, "upper")):
            pos = (x, y + dy, z)
            cur_name = get(view.block(pos), "Name")
            if cur_name not in ("minecraft:iron_door", "raidpack:security_vault_door", "minecraft:air"):
                raise RuntimeError(f"Unexpected block {cur_name} at {pos}")
            blk = state(
                "raidpack:security_vault_door",
                facing=entry["facing"],
                half=half,
                lock=entry["lock"],
                sealed="true",
            )
            plan.set(pos, blk)
            print(f"  {pos}: {cur_name} -> raidpack:security_vault_door[{entry['lock']},{entry['facing']},{half},sealed=true]")

    if not args.apply:
        print("DRY-RUN complete. Pass --apply to write.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"install-security-doors-{ts}"
        (bdir / "region").mkdir(parents=True, exist_ok=True)
        regions = {(cx // 32, cz // 32) for cx, cz in plan.chunks_touched}
        before_hashes = {}
        for rx, rz in sorted(regions):
            rname = f"r.{rx}.{rz}.mca"
            src = WORLD / "region" / rname
            shutil.copy2(src, bdir / "region" / rname)
            before_hashes[rname] = digest(src)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            paths, _ = stage_plan(plan, tmp_dir, compact_palette=True)
            after_hashes = {}
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = tmp_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in plan.chunks_touched if cx // 32 == rx and cz // 32 == rz}
                patch_mca_timestamps(staged_file, r_chunks)
                target = WORLD / "region" / rname
                if digest(target) != before_hashes[rname]:
                    raise RuntimeError(f"Region {rname} changed externally!")
                tmp_target = target.with_suffix(".mca.tmp")
                shutil.copy2(staged_file, tmp_target)
                os.replace(tmp_target, target)
                after_hashes[rname] = digest(target)

        verify = WorldView(WORLD)
        for pos, expected in plan.edits.items():
            actual = verify.block(pos)
            assert actual == expected, f"Mismatch at {pos}: {actual} != {expected}"
        (bdir / "report.json").write_text(json.dumps({
            "timestamp_utc": ts,
            "doors": DOORS,
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
        }, indent=2), encoding="utf-8")
        print(f"APPLIED & VERIFIED 6 security door blocks. Backup: {bdir}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
