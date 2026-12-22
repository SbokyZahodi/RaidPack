"""Carve and furnish the sealed special storage vault (b12_storage) at the north
end of Forest Bunker B-12's central spine corridor — Revision 2 (Polished).

Polished after independent visual critic review:
  - Eliminated central "altar" symmetry: moved raidpack:granit_gold_safe to the NE
    secured corner (-5534, 65, 2757, facing=west), giving sfz_baoxiangui clear
    breathing room on the north wall (-5537, 65, 2757, facing=south).
  - Made the military storage profile immediately legible from the doorway: military
    weapon locker (sfz_qiangguizi) prominently on north wall (-5541, 65, 2757, facing=south),
    weapon rack (sfz_qiangjiazi) and heavy ammo/equipment on west wall, plus inventory
    desk with radio/docs/lamp on east wall.
  - Terminated FramedBlocks ceiling haunches cleanly with a north end-wall girder at Z=2757.
  - Replaced checkerboard floor with natural worn concrete and added rich floor clutter
    inside b12_storage plus subtle corner debris at the north spine approach (Z=2767..2769).
"""
from __future__ import annotations

import argparse
from collections import Counter, deque
from datetime import datetime, timezone
import gzip
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import time
import zipfile

from dress_agroprom import (
    AIR,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
)
from nbtlib import get

REPO_ROOT = Path(__file__).resolve().parents[3]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"
FACES = {"down": 0, "up": 1, "north": 2, "south": 3, "west": 4, "east": 5}
BANNED_MATERIALS = {"minecraft:coal_block", "minecraft:barrel"}

BOUNDS = (-5543, -5533, 64, 70, 2756, 2769)

LOCKED_ROOM = {
    "id": "b12_storage",
    "door_lower": (-5538, 65, 2766),
    "door_upper": (-5538, 66, 2766),
    "facing": "south",
    "inside": (-5538, 65, 2765),
    "safe": (-5534, 65, 2757),
    "safe_facing": "west",
    "interior": (-5542, -5534, 65, 68, 2757, 2765),
}


def make_collapsible_state(face: str, rot_split: bool = False) -> dict:
    return state(
        "framedblocks:framed_collapsible_block",
        face=face,
        glowing="false",
        propagates_skylight="false",
        rot_split_line="true" if rot_split else "false",
        waterlogged="false",
    )


def camo_compound(material: str, props: dict[str, str] | None = None) -> tuple[int, dict]:
    full = material if ":" in material else "minecraft:" + material
    if full in BANNED_MATERIALS:
        raise ValueError(f"Banned camo material: {full}")
    st: dict = {"Name": (8, full)}
    if props:
        st["Properties"] = (10, {k: (8, str(v)) for k, v in props.items()})
    return (10, {"type": (8, "framedblocks:block"), "state": (10, st)})


def make_collapsible_be(
    x: int,
    y: int,
    z: int,
    material: str,
    face: str,
    depths: tuple[int, int, int, int],
    props: dict[str, str] | None = None,
) -> dict:
    if len(depths) != 4 or not all(isinstance(d, int) and 0 <= d <= 16 for d in depths):
        raise ValueError(f"Invalid depths {depths} at {(x, y, z)}")
    if max(depths) == 0:
        raise ValueError(f"Zero-volume collapsible block at {(x, y, z)}")
    offsets = sum((16 - d) << (5 * i) for i, d in enumerate(depths))
    return {
        "id": (8, "framedblocks:framed_collapsible_block"),
        "keepPacked": (1, 0),
        "x": (3, x),
        "y": (3, y),
        "z": (3, z),
        "camo": camo_compound(material, props),
        "face": (3, FACES[face]),
        "offsets": (3, offsets),
        "glowing": (1, 0),
        "intangible": (1, 0),
        "reinforced": (1, 0),
        "updated": (1, 3),
    }


def organic_wear(x: int, z: int) -> bool:
    h = ((x * 73856093) ^ (z * 19349663)) & 0xFFFF
    return (h % 9) in (0, 1, 2)


class B12StoragePlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.parts: Counter = Counter()
        self.part = "init"
        self.anchors: list[dict] = []
        self.jar = zipfile.ZipFile(INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar")
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def _assert_safe(self, pos: tuple[int, int, int], allow_spine_corner: bool = False):
        x, y, z = pos
        x0, x1, y0, y1, z0, z1 = BOUNDS
        if not (x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1):
            raise ValueError(f"Edit outside B-12 storage bounds {BOUNDS}: {pos}")
        if pos == (-5538, 68, 2766):
            raise ValueError("Protected existing B-12 spine vent dropper at (-5538, 68, 2766)")
        if z >= 2767:
            if not allow_spine_corner:
                raise ValueError(f"Protected existing B-12 spine cell {pos}")
            if not (-5540 <= x <= -5536 and y == 65 and 2767 <= z <= 2769):
                raise ValueError(f"Outside allowed spine corner debris zone: {pos}")
        if z == 2766 and x not in (-5540, -5539, -5538, -5537, -5536):
            raise ValueError(f"Protected adjacent B-12 room north wall at {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        if full in BANNED_MATERIALS:
            raise ValueError(f"Banned block: {full}")
        self._assert_safe(pos)
        self.edits[pos] = state(material, **props)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_frame(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
        rot_split: bool = False,
    ):
        self._assert_safe(pos)
        self.edits[pos] = make_collapsible_state(face, rot_split=rot_split)
        self.bes[pos] = make_collapsible_be(*pos, material, face, depths, props=props)
        self.parts[self.part] += 1

    def decor(self, name: str, pos: tuple[int, int, int], facing: str = "north", role: str = "", allow_spine_corner: bool = False):
        variants = json.loads(self.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        shape = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if shape is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = {unpacked_position(k) for k in shape["shapes"]}
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            self._assert_safe(q, allow_spine_corner=allow_spine_corner)
            cur = self.cur_name(q)
            if cur not in AIR:
                raise ValueError(f"Decor collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
        for q in positions:
            if q == pos:
                self.edits[q] = state("zcraft_decorations:" + name, facing=facing)
                self.bes.pop(q, None)
            else:
                self.edits[q] = state("zcraft_decorations:collision_proxy")
                self.bes[q] = {
                    "id": (8, "zcraft_decorations:collision_proxy"),
                    "keepPacked": (1, 0),
                    "x": (3, q[0]),
                    "y": (3, q[1]),
                    "z": (3, q[2]),
                    "Origin": (4, packed_position(pos)),
                    "BlockName": (8, name),
                    "Facing": (1, DIRECTION[facing]),
                }
            self.parts[self.part] += 1
        self.anchors.append({"id": name, "pos": list(pos), "facing": facing, "role": role, "cells": len(positions)})

    def _wall_mat(self, x: int, y: int, z: int) -> str:
        is_pil = (z == 2756 and x in (-5540, -5536)) or (x in (-5543, -5533) and z in (2759, 2763))
        if y == 64:
            return "stone_bricks"
        if is_pil and y in (65, 66, 67):
            return "magenta_wool" if y == 65 else "gray_wool"
        if y == 65:
            return "magenta_wool" if not organic_wear(x, z) else "andesite"
        if y == 66:
            return "light_blue_terracotta" if (x + z) % 4 != 0 else "green_terracotta"
        if y == 67:
            return "white_concrete"
        if y == 68:
            return "chiseled_quartz_block"
        return "stone_bricks"

    def put_ew_girder(self, z: int):
        for x in range(-5542, -5533):
            if x == -5542:
                self.put_frame((x, 68, z), "chiseled_quartz_block", "down", (16, 16, 8, 8))
            elif x == -5534:
                self.put_frame((x, 68, z), "chiseled_quartz_block", "down", (8, 8, 16, 16))
            else:
                self.put_frame((x, 68, z), "chiseled_quartz_block", "down", (8, 8, 8, 8))
            self.put_solid((x, 69, z), "gray_wool")

    def build(self):
        # 1. Carve 9x9 interior & solid concrete shell
        self.part = "1_shell_and_vault"
        for x in range(-5543, -5532):
            for z in range(2756, 2766):
                is_wall = x in (-5543, -5533) or z == 2756
                if is_wall:
                    for y in range(64, 70):
                        self.put_solid((x, y, z), self._wall_mat(x, y, z))
                    self.put_solid((x, 70, z), "stone")
                else:
                    # Natural worn floor (NO checkerboard!)
                    if -5539 <= x <= -5537 and 2760 <= z <= 2765:
                        fl = "clay"
                    elif organic_wear(x, z):
                        fl = "clay"
                    else:
                        fl = "smooth_stone"
                    self.put_solid((x, 64, z), fl)
                    for y in range(65, 69):
                        self.put_air((x, y, z))
                    self.put_solid((x, 69, z), "stone_bricks")
                    self.put_solid((x, 70, z), "stone")

        # Monolithic E-W girders at Z=2757 (clean end-wall termination!) & Z=2761
        self.put_ew_girder(2757)
        self.put_ew_girder(2761)
        for z in range(2758, 2766):
            if z == 2761:
                continue
            self.put_frame((-5542, 68, z), "chiseled_quartz_block", "down", (16, 16, 6, 6))
            self.put_frame((-5534, 68, z), "chiseled_quartz_block", "down", (6, 6, 16, 16))

        # 2. Strictly isolated 1x2 doorway on Z=2766 (north spine end wall of B-12!)
        self.part = "2_doorway_and_safe"
        for dx in (-1, 1):
            for y in range(65, 68):
                self.put_solid((-5538 + dx, y, 2766), "black_concrete")
        self.put_solid((-5538, 67, 2766), "emerald_ore")
        self.put_solid((-5538, 64, 2766), "black_concrete")
        self.put_solid(
            (-5538, 65, 2766), "iron_door", facing="south", half="lower", hinge="left", open="false", powered="false"
        )
        self.put_solid(
            (-5538, 66, 2766), "iron_door", facing="south", half="upper", hinge="left", open="false", powered="false"
        )

        # Off-centre main gold safe in NE corner (-5534, 65, 2757), facing=west (NO "altar"!)
        self.put_solid((-5534, 65, 2757), "raidpack:granit_gold_safe", facing="west")

        # 3. Cables & Lighting
        self.part = "3_cables_and_lights"
        for z in range(2757, 2766):
            self.put_cable((-5534, 67, z), axis="z", mount="wall_east")
        self.decor("deng_1", (-5538, 68, 2759), "east", role="Светильник спецотсека Б-12 (север)")
        self.decor("deng_1", (-5538, 68, 2763), "east", role="Светильник спецотсека Б-12 (юг)")

        # 4. Military Special Storage Furnishing (3 profiled ZCraft loot containers + military gear + debris!)
        self.part = "4_furnishing"
        # Loot Container 1: Military Weapon Locker PROMINENTLY visible on north wall (-5541, 65, 2757)!
        self.decor("sfz_qiangguizi", (-5541, 65, 2757), "south", role="Оружейный шкаф резерва Б-12 (лут)")
        # Loot Container 2: Safe with clean breathing space on north wall (-5537, 65, 2757)
        self.decor("sfz_baoxiangui", (-5537, 65, 2757), "south", role="Сейф спецотсека Б-12 (лут)")
        # Loot Container 3: Heavy Tool Case by west gear wall
        self.decor("sfz_gongjuxiang", (-5542, 65, 2764), "east", role="Инструментальный кейс консервации (лут)")

        # Military weapon rack & stacked military crates along west wall (unmistakably military!)
        self.decor("sfz_qiangjiazi", (-5542, 65, 2759), "east", role="Оружейная стойка спецотсека")
        self.decor("sfz_daxingwuqixiang", (-5542, 65, 2762), "east", role="Крупный армейский оружейный ящик")

        # East wall inventory desk + radio + docs + ammo crate + chair
        self.decor("sfz_zmzhuozi", (-5534, 65, 2762), "west", role="Стол ревизии и выдачи")
        self.decor("sfz_taidengai", (-5534, 66, 2761), "west", role="Настольная лампа ревизии")
        self.decor("sfz_wenjian_35", (-5534, 66, 2762), "west", role="Опись вооружения спецотсека")
        self.decor("sfz_laoshishouyinji", (-5534, 66, 2763), "west", role="Резервный приёмник связи")
        self.decor("sfz_dengzi", (-5536, 65, 2762), "east", role="Стул дежурного офицера")
        # Ammunition case beside gold safe along east wall
        self.decor("sfz_csdanyaoxiang", (-5534, 65, 2759), "west", role="Боекомплект резерва у сейфа")

        # Rich floor debris inside b12_storage (8 items — clearly visible from doorway!)
        for pid, pos, fac, role in [
            ("sfz_laji_3", (-5540, 65, 2763), "east", "Упаковочный сор у оружейного ящика"),
            ("sfz_lajidai", (-5542, 65, 2765), "north", "Мешок отходов консервации в углу"),
            ("sfz_laji_4", (-5535, 65, 2764), "west", "Бумаги и обрывки у стола описи"),
            ("sfz_wenjian_33", (-5536, 65, 2760), "west", "Уроненный лист инвентаризации"),
            ("sfz_wenjian_34", (-5539, 65, 2759), "south", "Папка ведомости у оружейного шкафа"),
            ("sfz_laji_5", (-5540, 65, 2760), "east", "Вскрытая упаковка у оружейной стойки"),
            ("sfz_shuipinglaji", (-5536, 65, 2765), "north", "Бутылка у входа в спецотсек"),
            ("sfz_laji_3", (-5536, 65, 2758), "south", "Упаковочный сор у сейфов"),
        ]:
            self.decor(pid, pos, fac, role=role)

        # Subtle corner debris at north end of B-12 spine approach (Z=2767..2768, flush to side walls!)
        if self.orig_name((-5540, 65, 2767)) in AIR:
            self.decor("sfz_lajidai", (-5540, 65, 2767), "east", role="Мешок у левого края гермодвери Б-12", allow_spine_corner=True)
        if self.orig_name((-5536, 65, 2767)) in AIR:
            self.decor("sfz_laji_4", (-5536, 65, 2767), "west", role="Бумаги у правого края гермодвери Б-12", allow_spine_corner=True)

        self.verify_all()
        return self

    def verify_all(self):
        for pos, blk in self.edits.items():
            n = get(blk, "Name")
            x, y, z = pos
            if n == "zcraft_decorations:deng_1":
                above = self.cur_name((x, y + 1, z))
                assert above not in AIR and above != "framedblocks:framed_collapsible_block"
            elif n == "raidpack:bunker_cable":
                mount = get(get(blk, "Properties", {}), "mount", "")
                sup = {
                    "ceiling": (x, y + 1, z),
                    "wall_north": (x, y, z - 1),
                    "wall_south": (x, y, z + 1),
                    "wall_west": (x - 1, y, z),
                    "wall_east": (x + 1, y, z),
                }[mount]
                assert self.cur_name(sup) not in AIR

        assert self.cur_name(LOCKED_ROOM["door_lower"]) == "minecraft:iron_door"
        assert self.cur_name(LOCKED_ROOM["door_upper"]) == "minecraft:iron_door"
        assert self.cur_name(LOCKED_ROOM["safe"]) == "raidpack:granit_gold_safe"

        x0, x1, y0, y1, z0, z1 = LOCKED_ROOM["interior"]
        start = LOCKED_ROOM["inside"]
        q = deque([start])
        visited = {start}
        while q:
            cx, cy, cz = q.popleft()
            if not (x0 <= cx <= x1 and y0 <= cy <= y1 and z0 <= cz <= z1):
                raise AssertionError(f"ISOLATION BREACH in b12_storage: escaped to {(cx, cy, cz)}!")
            for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                np = (cx + dx, cy + dy, cz + dz)
                if np in visited:
                    continue
                nn = self.cur_name(np)
                if nn in AIR or nn.startswith("zcraft_decorations:") or nn == "raidpack:bunker_cable":
                    visited.add(np)
                    q.append(np)

        # Walkable route inside room from inside to safe front (-5535, 65, 2757)
        q = deque([start])
        seen = {start}
        while q:
            cx, cy, cz = q.popleft()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny, nz = cx + dx, cy, cz + dz
                if (nx, ny, nz) in seen or not (x0 <= nx <= x1 and z0 <= nz <= z1):
                    continue
                if self.cur_name((nx, ny, nz)) in AIR and self.cur_name((nx, ny + 1, nz)) in AIR and self.cur_name((nx, ny - 1, nz)) not in AIR:
                    seen.add((nx, ny, nz))
                    q.append((nx, ny, nz))
        assert (-5535, 65, 2757) in seen, "Cannot reach granit_gold_safe inside b12_storage!"
        assert self.cur_name((-5538, 65, 2767)) in AIR and self.cur_name((-5538, 66, 2767)) in AIR


def patch_mca_timestamps(region_path: Path, chunk_coords: set[tuple[int, int]]):
    data = bytearray(region_path.read_bytes())
    now = int(time.time())
    for cx, cz in chunk_coords:
        idx = (cx & 31) + (cz & 31) * 32
        struct.pack_into(">I", data, 4096 + idx * 4, now)
    region_path.write_bytes(data)


def acquire_session_lock(world: Path):
    lock_path = world / "session.lock"
    fd = os.open(str(lock_path), os.O_RDWR | os.O_CREAT)
    try:
        import msvcrt
        msvcrt.locking(fd, msvcrt.LK_NBLCK, 1)
    except OSError as exc:
        os.close(fd)
        raise RuntimeError(f"World is locked (is Minecraft open?): {lock_path}") from exc
    return fd


def release_session_lock(fd: int):
    try:
        import msvcrt
        os.lseek(fd, 0, os.SEEK_SET)
        msvcrt.locking(fd, msvcrt.LK_UNLCK, 1)
    finally:
        os.close(fd)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world")
    args = parser.parse_args()

    view = WorldView(WORLD)
    plan = B12StoragePlan(view).build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"B-12 Locked Storage v2 ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")
    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, ZCraft anchors: {len(plan.anchors)}")
    print(f"  Locked room: door={LOCKED_ROOM['door_lower']}..{LOCKED_ROOM['door_upper']} facing={LOCKED_ROOM['facing']} inside={LOCKED_ROOM['inside']} safe={LOCKED_ROOM['safe']}({LOCKED_ROOM['safe_facing']})")

    if not args.apply:
        print("\nDry-run passed ALL checks! Run with --apply to write safely.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"b12-locked-storage-v2-{ts}"
        bdir.mkdir(parents=True, exist_ok=True)
        (bdir / "region").mkdir(exist_ok=True)

        before_hashes = {}
        for rx, rz in sorted(regions):
            rname = f"r.{rx}.{rz}.mca"
            src = WORLD / "region" / rname
            shutil.copy2(src, bdir / "region" / rname)
            before_hashes[rname] = digest(src)

        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            paths, _changed = stage_plan(plan, tmp_dir, compact_palette=True)
            staged_files = []
            for original in sorted(paths):
                rname = Path(original).name
                staged_file = tmp_dir / rname
                rx, rz = map(int, rname.split(".")[1:3])
                r_chunks = {(cx, cz) for cx, cz in chunks if cx // 32 == rx and cz // 32 == rz}
                halo = {(cx + dx, cz + dz) for cx, cz in r_chunks for dx in (-1, 0, 1) for dz in (-1, 0, 1)
                        if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz}
                patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            journal = [
                {"pos": list(pos), "before": get(view.block(pos), "Name"), "after": get(blk, "Name"), "has_be_after": pos in plan.bes}
                for pos, blk in sorted(plan.edits.items())
            ]
            with gzip.open(bdir / "block-journal.json.gz", "wt", encoding="utf-8") as jf:
                json.dump(journal, jf)

            after_hashes = {}
            for rname, staged_file in staged_files:
                target = WORLD / "region" / rname
                if digest(target) != before_hashes[rname]:
                    raise RuntimeError(f"Region {rname} changed externally!")
                tmp_target = target.with_suffix(".mca.tmp")
                shutil.copy2(staged_file, tmp_target)
                os.replace(tmp_target, target)
                after_hashes[rname] = digest(target)

        verify_view = WorldView(WORLD)
        for pos, expected_blk in plan.edits.items():
            assert verify_view.block(pos) == expected_blk, f"Mismatch at {pos}"
        for pos, expected_be in plan.bes.items():
            actual_be = verify_view.entities.get(pos)
            assert actual_be and get(actual_be, "id") == get(expected_be, "id"), f"BE mismatch at {pos}"

        report = {
            "location": "Лесной бункер Б-12 — Спецотсек b12_storage (v2 после полировки)",
            "timestamp_utc": ts,
            "world": str(WORLD),
            "edited_cells": len(plan.edits),
            "block_entities": len(plan.bes),
            "zcraft_anchors": plan.anchors,
            "locked_room": LOCKED_ROOM,
            "chunks": sorted([list(c) for c in chunks]),
            "before_sha256": before_hashes,
            "after_sha256": after_hashes,
            "parts": dict(plan.parts),
        }
        (bdir / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"\nAPPLIED & VERIFIED! Backup saved to: {bdir}")
        print(f"  SHA-256 before: {before_hashes}")
        print(f"  SHA-256 after:  {after_hashes}")
    finally:
        release_session_lock(lock_fd)


if __name__ == "__main__":
    main()
