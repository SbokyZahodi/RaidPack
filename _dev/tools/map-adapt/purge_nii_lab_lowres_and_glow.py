"""Replace ALL un-retextured 16x16 vanilla blocks (incl. FramedBlocks camos) and ALL vanilla
glowing blocks ('светяшки') in the rebuilt NII Agroprom underground lab with verified 256x256 HD
STALKER_X256_PACK materials.

Strict scope (NEVER touches surface terrain or approved Part 1 Z<=2378):
  - Lower level + Strelok Stash: X=-5315..-5145, Z=2379..2616, Y=46..59
  - 92m Drainage Gallery & Ent #3 vestibule/shaft: X=-5162..-5145, Z=2379..2464, Y=60..67

Dry-run by default; pass --apply with Minecraft closed for safe transactional write with
session.lock, SHA-256 backup in _dev/backups/, isLightOn=0, MCA timestamps + halo, and read-back.
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
    AIR,
    INSTANCE,
    WorldView,
    digest,
    get,
    stage_plan,
    state,
)
import fix_nii_lab_strelok_pass_b as pass_b  # noqa: E402
from fix_nii_lab_strelok_pass_b import (  # noqa: E402
    PART1_PROTECTED_DOORS_AND_SAFES,
    ZCraftGeometryDB,
    run_all_assertions,
)

WORLD = INSTANCE / "saves" / "projecty-world"
BACKUP_ROOT = Path(__file__).resolve().parents[2] / "backups"

BANNED_GLOW = {
    "minecraft:lantern",
    "minecraft:soul_lantern",
    "minecraft:sea_lantern",
    "minecraft:end_rod",
    "minecraft:shroomlight",
    "minecraft:glowstone",
    "minecraft:ochre_froglight",
    "minecraft:verdant_froglight",
    "minecraft:pearlescent_froglight",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:soul_torch",
    "minecraft:soul_wall_torch",
    "minecraft:redstone_torch",
    "minecraft:redstone_wall_torch",
    "minecraft:redstone_lamp",
    "minecraft:jack_o_lantern",
}

BANNED_LOWRES = {
    "minecraft:polished_deepslate",
    "minecraft:deepslate_tiles",
    "minecraft:deepslate_bricks",
    "minecraft:cobbled_deepslate",
    "minecraft:cobbled_deepslate_slab",
    "minecraft:cobbled_deepslate_stairs",
    "minecraft:polished_deepslate_slab",
    "minecraft:polished_deepslate_wall",
    "minecraft:deepslate_brick_wall",
    "minecraft:basalt",
    "minecraft:polished_basalt",
    "minecraft:blackstone",
    "minecraft:blackstone_wall",
    "minecraft:blast_furnace",
    "minecraft:hopper",
    "minecraft:lightning_rod",
    "minecraft:chain",
    "minecraft:copper_block",
    "minecraft:exposed_copper",
    "minecraft:weathered_copper",
    "minecraft:oxidized_copper",
    "minecraft:cut_copper",
}


def in_rebuilt_underground(x: int, y: int, z: int) -> bool:
    # Strictly outside Part 1 (X=-5193..-5145, Z=2323..2378, Y=55..75)
    if -5193 <= x <= -5145 and 2323 <= z <= 2378 and 55 <= y <= 75:
        return False
    # Lower level + Strelok Stash + lower shaft bases
    if -5315 <= x <= -5145 and 2379 <= z <= 2616 and 46 <= y <= 59:
        return True
    # 92m Drainage Gallery + Entrance #3 vestibule/shaft
    if -5162 <= x <= -5145 and 2379 <= z <= 2464 and 60 <= y <= 67:
        return True
    return False


def extract_props(blk: dict) -> dict[str, str]:
    raw = get(blk, "Properties", {})
    if not isinstance(raw, dict):
        return {}
    return {k: str(get(raw, k)) for k in raw}


class HDTextureAndGlowPurgePlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def cur_be(self, pos: tuple[int, int, int]) -> dict | None:
        if pos in self.edits:
            return self.bes.get(pos)
        return self.view.entities.get(pos)

    def block(self, pos: tuple[int, int, int]) -> dict:
        return self.cur_block(pos)

    @property
    def entities(self) -> dict:
        merged = dict(self.view.entities)
        for p in self.edits:
            if p in self.bes:
                merged[p] = self.bes[p]
            else:
                merged.pop(p, None)
        return merged

    def _put(self, pos: tuple[int, int, int], new_state: dict, new_be: dict | None = None):
        if pos in PART1_PROTECTED_DOORS_AND_SAFES or not in_rebuilt_underground(*pos):
            raise ValueError(f"Unsafe edit outside rebuilt underground: {pos}")
        self.edits[pos] = new_state
        if new_be is not None:
            self.bes[pos] = new_be
        else:
            self.bes.pop(pos, None)

    def _map_block(self, pos: tuple[int, int, int], blk: dict) -> dict | None:
        x, y, z = pos
        name = get(blk, "Name")
        props = extract_props(blk)

        # --- 1. Vanilla glowing blocks ("светяшки") ---
        if name == "minecraft:sea_lantern":
            if y == 47:
                return state("minecraft:dark_prismarine")
            if y in (48, 49):
                return state("minecraft:redstone_ore")
            return state("minecraft:black_concrete")

        if name == "minecraft:end_rod":
            return state("minecraft:iron_bars")

        if name == "minecraft:shroomlight":
            if y <= 47:
                return state("minecraft:andesite")
            return state("minecraft:black_concrete")

        if name in ("minecraft:redstone_wall_torch", "minecraft:redstone_torch",
                    "minecraft:torch", "minecraft:wall_torch", "minecraft:soul_torch",
                    "minecraft:soul_wall_torch", "minecraft:lantern", "minecraft:soul_lantern"):
            return state("minecraft:air")

        if name == "minecraft:redstone_lamp":
            return state("minecraft:stone_bricks")

        if name in ("minecraft:glowstone", "minecraft:ochre_froglight",
                    "minecraft:verdant_froglight", "minecraft:pearlescent_froglight",
                    "minecraft:jack_o_lantern"):
            return state("minecraft:black_concrete")

        # --- 2. Un-retextured 16x16 vanilla blocks -> verified 256x256 STALKER_X256_PACK ---
        if name == "minecraft:polished_deepslate":
            return state("minecraft:black_concrete")

        if name in ("minecraft:deepslate_tiles", "minecraft:deepslate_bricks"):
            return state("minecraft:magenta_wool")

        if name == "minecraft:cobbled_deepslate":
            return state("minecraft:cobblestone")

        if name == "minecraft:cobbled_deepslate_slab":
            return state(
                "minecraft:cobblestone_slab",
                type=props.get("type", "bottom"),
                waterlogged=props.get("waterlogged", "false"),
            )

        if name == "minecraft:polished_deepslate_slab":
            return state(
                "minecraft:smooth_stone_slab",
                type=props.get("type", "bottom"),
                waterlogged=props.get("waterlogged", "false"),
            )

        if name == "minecraft:cobbled_deepslate_stairs":
            return state(
                "minecraft:cobblestone_stairs",
                facing=props.get("facing", "north"),
                half=props.get("half", "bottom"),
                shape=props.get("shape", "straight"),
                waterlogged=props.get("waterlogged", "false"),
            )

        if name in ("minecraft:polished_deepslate_wall", "minecraft:deepslate_brick_wall", "minecraft:blackstone_wall"):
            return state(
                "minecraft:andesite_wall",
                east=props.get("east", "none"),
                north=props.get("north", "none"),
                south=props.get("south", "none"),
                west=props.get("west", "none"),
                up=props.get("up", "true"),
                waterlogged=props.get("waterlogged", "false"),
            )

        if name in ("minecraft:basalt", "minecraft:polished_basalt", "minecraft:blackstone"):
            return state("minecraft:andesite")

        if name == "minecraft:blast_furnace":
            # Riveted gray-blue steel panels with rusty seam in STALKER_X256_PACK
            return state("minecraft:redstone_ore")

        if name == "minecraft:hopper":
            below = get(self.view.block((x, y - 1, z)), "Name")
            if y >= 52 and below in AIR:
                # Overhead shower nozzle / crane hoist block -> dark iron bars
                return state("minecraft:iron_bars")
            # Machinery manifold / turbine end flange -> weathered steel sheet
            return state("minecraft:cyan_terracotta")

        if name in ("minecraft:lightning_rod", "minecraft:chain"):
            return state("minecraft:iron_bars")

        return None

    def build(self):
        # Scan all blocks in rebuilt underground scope (this also populates view.entities!)
        # Lower level + Strelok Stash: Y=46..59
        for x in range(-5315, -5144):
            for z in range(2379, 2617):
                for y in range(46, 60):
                    if not in_rebuilt_underground(x, y, z):
                        continue
                    pos = (x, y, z)
                    blk = self.view.block(pos)
                    rep = self._map_block(pos, blk)
                    if rep is not None:
                        old_n = get(blk, "Name").replace("minecraft:", "")
                        self._put(pos, rep)
                        self.stats[f"block:{old_n}"] += 1

        # 92m Drainage Gallery + Ent #3: Y=60..67
        for x in range(-5162, -5144):
            for z in range(2379, 2465):
                for y in range(60, 68):
                    if not in_rebuilt_underground(x, y, z):
                        continue
                    pos = (x, y, z)
                    blk = self.view.block(pos)
                    rep = self._map_block(pos, blk)
                    if rep is not None:
                        old_n = get(blk, "Name").replace("minecraft:", "")
                        self._put(pos, rep)
                        self.stats[f"block:{old_n}"] += 1

        # Update FramedBlocks camos that used low-res blocks (e.g. polished_deepslate -> black_concrete)
        CAMO_REMAP = {
            "minecraft:polished_deepslate": "minecraft:black_concrete",
            "minecraft:deepslate_tiles": "minecraft:magenta_wool",
            "minecraft:deepslate_bricks": "minecraft:magenta_wool",
            "minecraft:cobbled_deepslate": "minecraft:cobblestone",
            "minecraft:basalt": "minecraft:andesite",
            "minecraft:polished_basalt": "minecraft:andesite",
            "minecraft:blackstone": "minecraft:andesite",
        }
        for pos, be in list(self.view.entities.items()):
            if not in_rebuilt_underground(*pos):
                continue
            if get(be, "id", "") != "framedblocks:framed_collapsible_block":
                continue
            camo = get(be, "camo", {})
            st = get(camo, "state", {})
            cn = get(st, "Name", "")
            if cn in CAMO_REMAP:
                new_be = copy.deepcopy(be)
                new_be["camo"][1]["state"][1]["Name"] = (8, CAMO_REMAP[cn])
                new_be["camo"][1]["state"][1].pop("Properties", None)
                self._put(pos, self.cur_block(pos), new_be=new_be)
                self.stats[f"framed_camo:{cn.replace('minecraft:', '')}"] += 1


def verify_clean(source, geom: ZCraftGeometryDB, label: str = "PLAN") -> dict:
    is_plan = hasattr(source, "cur_name")
    bname = source.cur_name if is_plan else (lambda p: get(source.block(p), "Name"))
    get_be = source.cur_be if is_plan else (lambda p: source.entities.get(p))

    bad_glow = []
    bad_lowres = []
    bad_camo = []

    def check_pos(x: int, y: int, z: int):
        if not in_rebuilt_underground(x, y, z):
            return
        pos = (x, y, z)
        n = bname(pos)
        if n in BANNED_GLOW:
            bad_glow.append((pos, n))
        if n in BANNED_LOWRES:
            bad_lowres.append((pos, n))
        if n == "framedblocks:framed_collapsible_block":
            be = get_be(pos)
            if be:
                cn = get(get(get(be, "camo", {}), "state", {}), "Name", "")
                if cn in BANNED_LOWRES or cn in BANNED_GLOW:
                    bad_camo.append((pos, cn))

    for x in range(-5315, -5144):
        for z in range(2379, 2617):
            for y in range(46, 60):
                check_pos(x, y, z)
    for x in range(-5162, -5144):
        for z in range(2379, 2465):
            for y in range(60, 68):
                check_pos(x, y, z)

    if bad_glow:
        raise AssertionError(f"[{label}] Remaining vanilla glow blocks ({len(bad_glow)}): {bad_glow[:8]}")
    if bad_lowres:
        raise AssertionError(f"[{label}] Remaining low-res 16x16 blocks ({len(bad_lowres)}): {bad_lowres[:8]}")
    if bad_camo:
        raise AssertionError(f"[{label}] Remaining low-res FramedBlocks camos ({len(bad_camo)}): {bad_camo[:8]}")

    global_report = run_all_assertions(source, geom, label=label)
    return {
        "glow_remaining": 0,
        "lowres_remaining": 0,
        "lowres_camo_remaining": 0,
        "global_assertions": global_report,
    }


def backup_regions(world: Path, regions: set[tuple[int, int]], plan: HDTextureAndGlowPurgePlan) -> tuple[Path, dict[str, str]]:
    stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    bdir = BACKUP_ROOT / f"nii-lab-hd-and-noglow-{stamp}"
    (bdir / "region").mkdir(parents=True, exist_ok=True)
    before_hashes = {}
    for rx, rz in sorted(regions):
        rname = f"r.{rx}.{rz}.mca"
        src = world / "region" / rname
        dst = bdir / "region" / rname
        shutil.copy2(src, dst)
        before_hashes[rname] = digest(dst)
    journal = [
        {"pos": list(p), "old": get(plan.view.block(p), "Name"), "new": get(st, "Name")}
        for p, st in sorted(plan.edits.items())
    ]
    with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as fh:
        json.dump(journal, fh, ensure_ascii=False)
    (bdir / "manifest.json").write_text(
        json.dumps({"created_utc": stamp, "world": str(world), "before_hashes": before_hashes}, indent=2),
        encoding="utf-8",
    )
    return bdir, before_hashes


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()

    geom = ZCraftGeometryDB()
    view = WorldView(WORLD)
    plan = HDTextureAndGlowPurgePlan(view)
    plan.build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"NII Lab HD-Texture & No-Glow Purge ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, Chunks: {len(chunks)}, Regions: {sorted(regions)}")
    for k, v in sorted(plan.stats.items()):
        print(f"    {k}: {v}")

    report = verify_clean(plan, geom, label="PLAN")
    g = report["global_assertions"]
    print(f"  PLAN VERIFY: PASS (glow=0, lowres=0, lowres_camo=0, part1={g['part1_protected_intact']}, props={g['total_lower_and_stash_props_audited']}, overlaps=0)")

    if not args.apply:
        return

    lock_fd = pass_b.acquire_session_lock(WORLD)
    try:
        bdir, before_hashes = backup_regions(WORLD, regions, plan)
        with tempfile.TemporaryDirectory(prefix="nii-lab-hd-") as tmp:
            stage_dir = Path(tmp)
            paths, _changed = stage_plan(plan, stage_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = stage_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in chunks if cx // 32 == rx and cz // 32 == rz}
                halo = {
                    (cx + dx, cz + dz)
                    for cx, cz in r_chunks
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz
                }
                pass_b.patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            replaced: list[str] = []
            try:
                for rname, staged_file in staged_files:
                    target = WORLD / "region" / rname
                    if digest(target) != before_hashes[rname]:
                        raise RuntimeError(f"Region {rname} changed externally!")
                    tmp_target = target.with_suffix(".mca.tmp")
                    shutil.copy2(staged_file, tmp_target)
                    os.replace(tmp_target, target)
                    replaced.append(rname)
            except BaseException:
                for rname in replaced:
                    shutil.copy2(bdir / "region" / rname, WORLD / "region" / rname)
                raise
    finally:
        pass_b.release_session_lock(lock_fd)

    rb_view = WorldView(WORLD)
    mismatches = 0
    for pos, expected in plan.edits.items():
        if rb_view.block(pos) != expected:
            mismatches += 1
    if mismatches:
        raise AssertionError(f"Read-back block mismatches: {mismatches}")
    rb_report = verify_clean(rb_view, geom, label="READ-BACK")
    rg = rb_report["global_assertions"]
    print("APPLIED & READ-BACK VERIFIED!")
    print(f"  Backup: {bdir}")
    print(f"  READ-BACK VERIFY: PASS (glow=0, lowres=0, lowres_camo=0, part1={rg['part1_protected_intact']}, props={rg['total_lower_and_stash_props_audited']}, overlaps=0)")


if __name__ == "__main__":
    main()
