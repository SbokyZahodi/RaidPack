"""Build 3 hermetically sealed Tier-2 locked security vaults on Svalka in saves/projecty-world
and add 4 verified Tier-2 local contamination zones to raidpack_zones.json (synced to world save).

Vaults built:
  1. svalka_depot      — Depot 2F Chief's Office (X[-4299..-4285], Z[2206..2212], Y=80)
     Door 1x2: (-4292, 80..81, 2212), facing=south, lock=svalka_depot, sealed=true
     Safe:     (-4287, 80, 2207), facing=south
  2. svalka_atp        — North ATP 2F Special Archive (X[-4468..-4452], Z[1986..1996], Y=79)
     Door 1x2: (-4457, 79..80, 1986), facing=north, lock=svalka_atp, sealed=true
     Safe:     (-4467, 79, 1994), facing=east
  3. svalka_substation — RES Underground Cable Vault (X[-3808..-3798], Z[2630..2637], Y=65..67)
     Door 1x2: (-3808, 65..66, 2634), facing=west, lock=svalka_substation, sealed=true
     Safe:     (-3801, 65, 2634), facing=west

Contamination zones added (Tier 2, 100% supported by AnomalyZoneSpawner):
  1. svalka_res_electra_t2     — anomaly_zone_electra_t2 (RES ORU transformer yard, Y=70..82)
  2. svalka_res_tunnel_rad_t2  — anomaly_zone_electra_t2 (RES underground T-gallery & vault approach, Y=64..69)
  3. svalka_tanks_bio_t2       — anomaly_zone_kissel_t2  (Old Cisterns near North Station, Y=70..86)
  4. svalka_depot_pits_bio_t2  — anomaly_zone_kissel_t2  (Railway Depot inspection pits, Y=69..72)

Dry-run by default; pass --apply to write atomically with session.lock, SHA-256 backup,
compact_palette=True (isLightOn=0), MCA halo timestamp update, and read-back verification.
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
import sys
import tempfile
import time
import zipfile

MAP_ADAPT = Path(__file__).resolve().parent
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import (  # noqa: E402
    AIR,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    inside,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
)
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
BACKUPS_DIR = REPO_ROOT / "_dev/backups"
WORLD = INSTANCE / "saves/projecty-world"
ZONES_CANONICAL = REPO_ROOT / "maps/stalwar-1.20.1/zones/raidpack_zones.json"
ZONES_WORLD_FILES = [
    WORLD / "raidpack_zones.json",
    WORLD / "project_y_zones.json",
]

# Strictly banned 16x16 un-retextured vanilla blocks, vanilla lights, barrels, signs, transparent coal_block
BANNED_SUBSTRINGS = (
    "deepslate",
    "copper",
    "basalt",
    "blackstone",
    "blast_furnace",
    "hopper",
    "lightning_rod",
    "minecraft:chain",
    "lantern",
    "end_rod",
    "shroomlight",
    "glowstone",
    "froglight",
    "torch",
    "_sign",
    "minecraft:barrel",
    "minecraft:coal_block",
)

VAULT_SPECS = {
    "svalka_depot": {
        "name": "Кабинет начальника Депо",
        "lock": "svalka_depot",
        "shell": (-4299, -4285, 79, 83, 2206, 2212),
        "interior": (-4298, -4286, 80, 82, 2207, 2211),
        "door_lower": (-4285, 80, 2210),
        "door_upper": (-4285, 81, 2210),
        "door_facing": "east",
        "inside": (-4286, 80, 2210),
        "outside": (-4284, 80, 2210),
        "safe": (-4298, 80, 2210),
        "safe_facing": "east",
        "safe_front": (-4297, 80, 2210),
    },
    "svalka_atp": {
        "name": "Спецархив Северного АТП",
        "lock": "svalka_atp",
        "shell": (-4468, -4452, 78, 84, 1986, 1996),
        "interior": (-4467, -4453, 79, 83, 1987, 1995),
        "door_lower": (-4457, 79, 1986),
        "door_upper": (-4457, 80, 1986),
        "door_facing": "north",
        "inside": (-4457, 79, 1987),
        "outside": (-4457, 79, 1985),
        "safe": (-4467, 79, 1994),
        "safe_facing": "east",
        "safe_front": (-4466, 79, 1994),
    },
    "svalka_substation": {
        "name": "Подземный кабельный спецотсек РЭС",
        "lock": "svalka_substation",
        "shell": (-3808, -3798, 63, 68, 2630, 2637),
        "interior": (-3807, -3799, 65, 67, 2631, 2636),
        "door_lower": (-3808, 65, 2634),
        "door_upper": (-3808, 66, 2634),
        "door_facing": "west",
        "inside": (-3807, 65, 2634),
        "outside": (-3809, 65, 2634),
        "safe": (-3801, 65, 2634),
        "safe_facing": "west",
        "safe_front": (-3802, 65, 2634),
    },
}

NEW_T2_ZONES = [
    {
        "kind": "region",
        "id": "svalka_res_electra_t2",
        "type": "anomaly_zone_electra_t2",
        "label": "Подстанция РЭС — ОРУ: Электра (Т2)",
        "dimensionId": "minecraft:overworld",
        "shape": "box",
        "min": {"x": -3839, "y": 70, "z": 2622},
        "max": {"x": -3822, "y": 82, "z": 2638},
        "chunks": [],
    },
    {
        "kind": "region",
        "id": "svalka_res_tunnel_rad_t2",
        "type": "anomaly_zone_electra_t2",
        "label": "Подстанция РЭС — подземная Т-галерея: радиация (Т2)",
        "dimensionId": "minecraft:overworld",
        "shape": "box",
        "min": {"x": -3855, "y": 64, "z": 2630},
        "max": {"x": -3798, "y": 69, "z": 2637},
        "chunks": [],
    },
    {
        "kind": "region",
        "id": "svalka_tanks_bio_t2",
        "type": "anomaly_zone_kissel_t2",
        "label": "Старые цистерны — биозаражение: Кисель (Т2)",
        "dimensionId": "minecraft:overworld",
        "shape": "box",
        "min": {"x": -4066, "y": 70, "z": 2050},
        "max": {"x": -4016, "y": 86, "z": 2078},
        "chunks": [],
    },
    {
        "kind": "region",
        "id": "svalka_depot_pits_bio_t2",
        "type": "anomaly_zone_kissel_t2",
        "label": "Железнодорожное депо — смотровые ямы: Кисель (Т2)",
        "dimensionId": "minecraft:overworld",
        "shape": "box",
        "min": {"x": -4303, "y": 69, "z": 2225},
        "max": {"x": -4263, "y": 72, "z": 2233},
        "chunks": [],
    },
]


def is_banned_block(name: str, props: dict | None = None) -> bool:
    low = name.lower()
    if any(b in low for b in BANNED_SUBSTRINGS):
        return True
    if low == "minecraft:redstone_lamp" and props and get(props, "lit", "false") == "true":
        return True
    return False


def organic_wear(x: int, z: int) -> bool:
    h = ((x * 73856093) ^ (z * 19349663)) & 0xFFFF
    return (h % 7) in (0, 1)


class SvalkaVaultsPlan:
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

    def orig_block(self, pos: tuple[int, int, int]) -> dict:
        return self.view.block(pos)

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.orig_block(pos), "Name")

    def cur_block(self, pos: tuple[int, int, int]) -> dict:
        return self.edits.get(pos, self.view.block(pos))

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.cur_block(pos), "Name")

    def _assert_safe(self, pos: tuple[int, int, int]):
        x, y, z = pos
        if x < -4600:
            raise ValueError(f"FORBIDDEN: edit in Agroprom (X < -4600): {pos}")
        # Allow clearing low overhead framed slopes & lifting wall cables inside RES underground T-gallery (Y=66..67)
        if -3856 <= x <= -3809 and 66 <= y <= 67 and 2632 <= z <= 2647:
            return
        # Allow repairing RES west underground staircase (upper flight shift + guardrail + lower ceiling dirt->bricks)
        if -3860 <= x <= -3854 and 69 <= y <= 74 and 2630 <= z <= 2636:
            return
        # Allow removing dangling 1-block downward framed_post stubs under Depot roof trusses (Y=84..87)
        if -4315 <= x <= -4220 and 84 <= y <= 87 and 2212 <= z <= 2248:
            return
        in_any = False
        for vid, spec in VAULT_SPECS.items():
            x0, x1, y0, y1, z0, z1 = spec["shell"]
            if x0 <= x <= x1 and y0 <= y <= y1 and z0 <= z <= z1:
                if vid == "svalka_substation" and y >= 72:
                    raise ValueError(f"FORBIDDEN: RES surface Y>=72 edit: {pos}")
                in_any = True
                break
        if not in_any:
            raise ValueError(f"Edit outside allowed Svalka vault bounds: {pos}")

    def put_solid(self, pos: tuple[int, int, int], material: str, **props):
        full = material if ":" in material else "minecraft:" + material
        blk = state(full, **props)
        if is_banned_block(full, get(blk, "Properties", {})):
            raise ValueError(f"Banned block/material: {full} {props}")
        self._assert_safe(pos)
        self.edits[pos] = blk
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_air(self, pos: tuple[int, int, int]):
        self._assert_safe(pos)
        self.edits[pos] = state("minecraft:air")
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_cable(self, pos: tuple[int, int, int], axis: str, mount: str):
        self._assert_safe(pos)
        self.edits[pos] = state("raidpack:bunker_cable", axis=axis, mount=mount)
        self.bes.pop(pos, None)
        self.parts[self.part] += 1

    def put_vault_door(self, lower: tuple[int, int, int], facing: str, lock: str):
        x, y, z = lower
        for dy, half in ((0, "lower"), (1, "upper")):
            pos = (x, y + dy, z)
            self._assert_safe(pos)
            self.edits[pos] = state(
                "raidpack:security_vault_door",
                facing=facing,
                half=half,
                lock=lock,
                sealed="true",
            )
            self.bes.pop(pos, None)
            self.parts[self.part] += 1

    def clear_interior_zcraft(self, box: tuple[int, int, int, int, int, int]):
        x0, x1, y0, y1, z0, z1 = box
        for y in range(y0, y1 + 1):
            for z in range(z0, z1 + 1):
                for x in range(x0, x1 + 1):
                    n = self.orig_name((x, y, z))
                    if n.startswith("zcraft_decorations:"):
                        self.put_air((x, y, z))

    def decor(self, name: str, pos: tuple[int, int, int], facing: str = "north", role: str = "", vault: str = ""):
        variants = json.loads(self.jar.read(f"assets/zcraft_decorations/blockstates/{name}.json"))["variants"]
        if f"facing={facing}" not in variants:
            raise ValueError(f"Invalid ZCraft facing {facing} for {name}")
        shape = self.shapes.get(f"{name}|{HORIZONTAL[facing]}|FULL")
        if shape is None:
            raise ValueError(f"No collision shape in cache for {name}|{facing}")
        cells = {unpacked_position(int(k)) for k in shape["shapes"]}
        cells.add((0, 0, 0))
        positions = [(pos[0] + dx, pos[1] + dy, pos[2] + dz) for dx, dy, dz in cells]
        for q in positions:
            self._assert_safe(q)
            cur = self.cur_name(q)
            if cur not in AIR:
                raise ValueError(f"Decor 3D collision {name}({facing}) at {q} (anchor {pos}): occupied by {cur}")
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
        self.anchors.append(
            {"vault": vault, "id": name, "pos": list(pos), "facing": facing, "role": role, "cells": len(positions)}
        )

    # ------------------------------------------------------------------
    # VAULT 1: Кабинет начальника Депо (svalka_depot)
    # ------------------------------------------------------------------
    def build_depot(self):
        self.part = "1_depot_structure"
        spec = VAULT_SPECS["svalka_depot"]
        self.clear_interior_zcraft(spec["interior"])

        # Seal broken north wall windows (Z=2206) with full-collision gray_stained_glass
        for pos in ((-4287, 80, 2206), (-4289, 81, 2206)):
            self.put_solid(pos, "gray_stained_glass")
        # Ensure iron_bars on north wall connect E-W cleanly
        for bx in (-4296, -4288):
            for by in (80, 81):
                self.put_solid(
                    (bx, by, 2206),
                    "iron_bars",
                    east="true",
                    west="true",
                    north="false",
                    south="false",
                    waterlogged="false",
                )

        # Restore former south doorway X=-4293..-4291, Z=2212 to match Depot south window rhythm
        for jx in (-4293, -4292, -4291):
            self.put_solid((jx, 79, 2212), "smooth_stone")
            self.put_solid((jx, 80, 2212), "green_wool")
            self.put_solid((jx, 81, 2212), "gray_stained_glass" if jx == -4292 else "bricks")
            self.put_solid((jx, 82, 2212), "bricks")
        # Clear former safe spot at (-4287, 80, 2207) if present
        self.put_air((-4287, 80, 2207))

        # Build 1x2 security vault portal on the EAST side wall X=-4285, Z=2210 opening onto the wide 2F platform
        for jz in (2209, 2211):
            for jy in (79, 80, 81, 82):
                self.put_solid((-4285, jy, jz), "black_concrete")
        self.put_solid((-4285, 79, 2210), "emerald_ore")
        self.put_solid((-4285, 82, 2210), "emerald_ore")
        self.put_vault_door(spec["door_lower"], spec["door_facing"], spec["lock"])

        # Main vault safe at far west end facing the east entrance
        self.put_solid(spec["safe"], "raidpack:granit_gold_safe", facing=spec["safe_facing"])

        # Continuous wall-mounted cable run (13 blocks >= 5) along north brick wall Y=82
        self.part = "1_depot_cables_lights"
        for x in range(-4298, -4285):
            self.put_cable((x, 82, 2207), axis="x", mount="wall_north")

        # Industrial ceiling lights deng_1 strictly under full 16/16 smooth_stone ceiling Y=83
        self.decor("deng_1", (-4295, 82, 2209), "east", role="Светильник кабинета Депо (запад)", vault="svalka_depot")
        self.decor("deng_1", (-4289, 82, 2209), "east", role="Светильник кабинета Депо (восток)", vault="svalka_depot")

        # Combat / Raider Command Interior
        self.part = "1_depot_furnishing"
        # Command desk + lamp + raid docs + radio + officer chair (north wall west-center)
        self.decor("sfz_zmzhuozi", (-4295, 80, 2207), "north", role="Стол начальника Депо", vault="svalka_depot")
        self.decor("sfz_taidengai", (-4296, 81, 2207), "south", role="Настольная лампа начальника", vault="svalka_depot")
        self.decor("sfz_wenjian_35", (-4295, 81, 2207), "south", role="Ведомости и схемы Депо", vault="svalka_depot")
        self.decor("sfz_laoshishouyinji", (-4294, 81, 2207), "south", role="Командная радиостанция рейдеров", vault="svalka_depot")
        self.decor("sfz_dengzi", (-4295, 80, 2208), "north", role="Стул начальника Депо", vault="svalka_depot")
        self.decor("sfz_gongjuxiang", (-4293, 80, 2207), "south", role="Оружейный кейс обслуживания", vault="svalka_depot")

        # Raider Armory / Weapons & Ammo along West & South walls (leaving wide east->west walkway to safe!)
        self.decor("sfz_qiangguizi", (-4298, 80, 2208), "east", role="Оружейный шкаф Депо", vault="svalka_depot")
        self.decor("sfz_daxingwuqixiang", (-4294, 80, 2211), "north", role="Крупный оружейный ящик", vault="svalka_depot")
        self.decor("sfz_csdanyaoxiang", (-4298, 80, 2211), "east", role="Ящик боеприпасов (ЮЗ угол)", vault="svalka_depot")
        self.decor("sfz_lvsewuqixiang", (-4291, 80, 2211), "north", role="Зелёный оружейный ящик (юг)", vault="svalka_depot")
        self.decor("sfz_csdanyaoxiang", (-4290, 80, 2211), "north", role="Патронный ящик (юг)", vault="svalka_depot")

        # Filing cabinets (sfz_wenjiangui front faces opposite its facing property) + NE ammo + bin near east door
        self.decor("sfz_wenjiangui", (-4290, 80, 2207), "north", role="Шкаф учёта (левый)", vault="svalka_depot")
        self.decor("sfz_wenjiangui", (-4289, 80, 2207), "north", role="Шкаф учёта (правый)", vault="svalka_depot")
        self.decor("sfz_csdanyaoxiang", (-4286, 80, 2207), "west", role="Ящик боеприпасов (СВ угол)", vault="svalka_depot")
        self.decor("sfz_lajitong", (-4287, 80, 2211), "north", role="Урна у восточного входа", vault="svalka_depot")

        # Wall-hugging debris & clutter (keeping east door -> west safe walkway wide open)
        for pid, pos, fac, role in [
            ("sfz_lajidai", (-4298, 80, 2207), "east", "Мешок мусора в СЗ углу"),
            ("sfz_laji_3", (-4296, 80, 2211), "north", "Упаковочный сор у боекомплекта"),
            ("sfz_laji_4", (-4288, 80, 2207), "south", "Рассыпанные бумаги у шкафов"),
            ("sfz_shuipinglaji", (-4293, 80, 2208), "north", "Бутылка у стола начальника"),
            ("sfz_laji_5", (-4286, 80, 2208), "west", "Обрывки тары у входа"),
            ("sfz_wenjian_33", (-4289, 80, 2211), "north", "Уроненный лист у южной стены"),
            ("sfz_wenjian_34", (-4287, 80, 2207), "south", "Папка в СВ углу"),
        ]:
            self.decor(pid, pos, fac, role=role, vault="svalka_depot")

    # ------------------------------------------------------------------
    # VAULT 2: Спецархив «Северного АТП» (svalka_atp)
    # ------------------------------------------------------------------
    def build_atp(self):
        self.part = "2_atp_structure"
        spec = VAULT_SPECS["svalka_atp"]
        self.clear_interior_zcraft(spec["interior"])

        # Remove fragmented short ceiling cables (<5 blocks) inside the archive
        for z in (1987, 1988, 1989, 1990, 1992, 1993, 1994):
            if self.orig_name((-4455, 83, z)) == "raidpack:bunker_cable":
                self.put_air((-4455, 83, z))

        # Hermetically glaze & bar ALL perimeter windows (Y=81..82) with full-collision gray_stained_glass & connected iron_bars
        for y in (81, 82):
            # South exterior wall Z=1996
            for x in range(-4467, -4452):
                cur = self.orig_name((x, y, 1996))
                if cur in ("minecraft:air", "minecraft:cave_air", "minecraft:glass_pane"):
                    self.put_solid((x, y, 1996), "gray_stained_glass")
                elif cur == "minecraft:iron_bars":
                    self.put_solid(
                        (x, y, 1996),
                        "iron_bars",
                        east="true",
                        west="true",
                        north="false",
                        south="false",
                        waterlogged="false",
                    )
            # West (X=-4468) and East (X=-4452) exterior walls Z=1987..1995
            for wx in (-4468, -4452):
                for z in range(1987, 1996):
                    cur = self.orig_name((wx, y, z))
                    if cur in ("minecraft:air", "minecraft:cave_air", "minecraft:glass_pane"):
                        self.put_solid((wx, y, z), "gray_stained_glass")
                    elif cur == "minecraft:iron_bars":
                        self.put_solid(
                            (wx, y, z),
                            "iron_bars",
                            north="true",
                            south="true",
                            east="false",
                            west="false",
                            waterlogged="false",
                        )

        # Narrow 3x3 doorway in north partition Z=1986 (X=-4458..-4456, Y=79..81) into armored 1x2 portal
        for jx in (-4458, -4456):
            for jy in (78, 79, 80, 81):
                self.put_solid((jx, jy, 1986), "black_concrete")
        self.put_solid((-4457, 78, 1986), "emerald_ore")
        self.put_solid((-4457, 81, 1986), "emerald_ore")
        self.put_vault_door(spec["door_lower"], spec["door_facing"], spec["lock"])

        # Main vault safe
        self.put_solid(spec["safe"], "raidpack:granit_gold_safe", facing=spec["safe_facing"])

        # Continuous wall-mounted bunker_cable run (15 blocks >= 5!) along north partition Z=1987, Y=82
        self.part = "2_atp_cables_lights"
        for x in range(-4467, -4452):
            self.put_cable((x, 82, 1987), axis="x", mount="wall_north")

        # Industrial ceiling lights deng_1 strictly under full 16/16 solid ceiling Y=84 (clear of Z=1991 beam!)
        for pos, label in [
            ((-4463, 83, 1989), "СЗ секция архива"),
            ((-4457, 83, 1989), "СВ входная секция архива"),
            ((-4463, 83, 1993), "ЮЗ секция сейфа архива"),
            ((-4457, 83, 1993), "ЮВ секция логистики архива"),
        ]:
            self.decor("deng_1", pos, "east", role=f"Светильник спецархива АТП ({label})", vault="svalka_atp")

        # Special Archive / Tier-3 Logistics Interior
        self.part = "2_atp_furnishing"
        # North wall filing cabinet bank (sfz_wenjiangui front faces opposite its facing property)
        for fx in (-4466, -4465, -4464, -4462, -4461):
            self.decor("sfz_wenjiangui", (fx, 79, 1987), "north", role="Картотека спецархива АТП", vault="svalka_atp")
        self.decor("sfz_lajitong", (-4455, 79, 1987), "south", role="Урна у входа в спецархив", vault="svalka_atp")

        # Central archive shelving islands (NW-central & SE-central) leaving wide walkways from door to safe
        self.decor("sfz_huojiaman", (-4465, 79, 1989), "south", role="Архивный стеллаж СЗ-1", vault="svalka_atp")
        self.decor("sfz_huojia", (-4463, 79, 1989), "south", role="Архивный стеллаж СЗ-2", vault="svalka_atp")
        self.decor("sfz_huojia", (-4465, 79, 1990), "north", role="Архивный стеллаж СЗ-3", vault="svalka_atp")
        self.decor("sfz_huojiaman", (-4463, 79, 1990), "north", role="Архивный стеллаж СЗ-4", vault="svalka_atp")
        self.decor("sfz_zhixiang", (-4464, 79, 1990), "south", role="Архивный короб между стеллажами", vault="svalka_atp")

        self.decor("sfz_huojiaman", (-4457, 79, 1992), "west", role="Архивный стеллаж ЮВ-1", vault="svalka_atp")
        self.decor("sfz_huojia", (-4457, 79, 1993), "west", role="Архивный стеллаж ЮВ-2", vault="svalka_atp")
        self.decor("sfz_zhixiang", (-4456, 79, 1992), "west", role="Архивный короб у восточного стеллажа", vault="svalka_atp")
        self.decor("sfz_wenjian_33", (-4458, 79, 1992), "north", role="Опись на проходе у стеллажей", vault="svalka_atp")

        # West wall archive lockers & secondary safe beside gold safe
        self.decor("sfz_xiaowenjiangui", (-4467, 79, 1989), "east", role="Тумба картотеки", vault="svalka_atp")
        self.decor("sfz_baoxiangui", (-4467, 79, 1992), "east", role="Малый архивный сейф", vault="svalka_atp")

        # Central archivist & electronics workstation
        self.decor("sfz_zmzhuozi", (-4461, 79, 1992), "north", role="Стол архивариуса и учёта", vault="svalka_atp")
        self.decor("sfz_diannao", (-4461, 80, 1992), "north", role="Терминал учёта АТП", vault="svalka_atp")
        self.decor("sfz_taidengai", (-4460, 80, 1992), "north", role="Настольная лампа архивариуса", vault="svalka_atp")
        self.decor("sfz_dengzi", (-4461, 79, 1993), "north", role="Стул архивариуса", vault="svalka_atp")

        # South sorting desk with manifests & briefcase
        self.decor("sfz_zhuozi_5", (-4463, 79, 1995), "north", role="Стол сортировки документов", vault="svalka_atp")
        self.decor("sfz_wenjian_35", (-4464, 80, 1995), "north", role="Накладные и схемы маршрутов", vault="svalka_atp")
        self.decor("sfz_gongwenbao", (-4463, 80, 1995), "north", role="Опечатанный дипломат логистики", vault="svalka_atp")

        # East wall filing, comms table & transit logistics storage
        self.decor("sfz_wenjiangui", (-4453, 79, 1988), "east", role="Восточная картотека (север)", vault="svalka_atp")
        self.decor("sfz_wenjiangui", (-4453, 79, 1989), "east", role="Восточная картотека (юг)", vault="svalka_atp")
        self.decor("sfz_gongjuxiang", (-4453, 79, 1991), "west", role="Кейс пломбировки и инструмента", vault="svalka_atp")
        self.decor("sfz_zhuozi_5", (-4453, 79, 1992), "west", role="Стол радиосвязи логистики", vault="svalka_atp")
        self.decor("sfz_laoshishouyinji", (-4453, 80, 1992), "west", role="Приёмник диспетчерской АТП", vault="svalka_atp")
        self.decor("sfz_wenjian_34", (-4454, 79, 1989), "west", role="Папка спецдопуска у восточной картотеки", vault="svalka_atp")
        self.decor("sfz_zhixiang", (-4453, 79, 1995), "west", role="Архивный короб (ЮВ угол)", vault="svalka_atp")
        self.decor("sfz_zhixiang", (-4454, 79, 1995), "north", role="Архивный короб логистики", vault="svalka_atp")

        # Moderate wall-hugging debris & dropped archive papers
        for pid, pos, fac, role in [
            ("sfz_lajidai", (-4467, 79, 1987), "east", "Мешок бумажных отходов (СЗ угол)"),
            ("sfz_wenjian_33", (-4463, 79, 1988), "south", "Уроненный лист описи у шкафов"),
            ("sfz_laji_4", (-4467, 79, 1991), "east", "Обрывки папок у западной стены"),
            ("sfz_laji_4", (-4466, 79, 1995), "north", "Бумаги в ЮЗ углу у сейфа"),
            ("sfz_laji_3", (-4459, 79, 1995), "north", "Упаковочный мусор у южной стены"),
            ("sfz_shuipinglaji", (-4458, 79, 1995), "north", "Бутылка у южной стены"),
            ("sfz_laji_5", (-4454, 79, 1994), "west", "Вскрытая упаковка у коробов"),
            ("sfz_wenjian_36", (-4459, 79, 1989), "north", "Рассыпанные ведомости на проходе"),
        ]:
            self.decor(pid, pos, fac, role=role, vault="svalka_atp")

    # ------------------------------------------------------------------
    # VAULT 3: Подземный кабельный спецотсек РЭС (svalka_substation)
    # ------------------------------------------------------------------
    def build_substation(self):
        self.part = "3_res_shell"
        spec = VAULT_SPECS["svalka_substation"]
        # Carve & line hermetic underground chamber X[-3807..-3799], Z[2631..2636], Y[65..67]
        # Shell bounds X[-3808..-3798], Z[2630..2637], Y[63..68] — surface Y>=72 (and Y>=69) 100% untouched!
        for x in range(-3808, -3797):
            for z in range(2630, 2638):
                is_wall = x in (-3808, -3798) or z in (2630, 2637)
                # Subfloor Y=63 (andesite under cable trench grating Z=2633, stone elsewhere)
                in_trench = (-3806 <= x <= -3801) and (z == 2633)
                self.put_solid((x, 63, z), "andesite" if in_trench else "stone")

                if is_wall:
                    is_pil = (z in (2630, 2637) and x in (-3805, -3801)) or (x in (-3808, -3798) and z in (2632, 2635))
                    self.put_solid((x, 64, z), "stone_bricks")
                    self.put_solid((x, 65, z), "gray_wool" if is_pil else "magenta_wool")
                    self.put_solid((x, 66, z), "gray_wool" if is_pil else "stone_bricks")
                    self.put_solid((x, 67, z), "gray_wool" if is_pil else "chiseled_quartz_block")
                    self.put_solid((x, 68, z), "stone_bricks")
                else:
                    # Interior floor Y=64
                    if in_trench:
                        self.put_solid((x, 64, z), "orange_concrete")
                    elif z == 2634 and -3807 <= x <= -3802:
                        self.put_solid((x, 64, z), "clay")
                    elif organic_wear(x, z):
                        self.put_solid((x, 64, z), "clay")
                    else:
                        self.put_solid((x, 64, z), "stone_bricks" if (x + z) % 3 == 0 else "smooth_stone")
                    # Clear interior volume Y=65..67
                    for y in (65, 66, 67):
                        self.put_air((x, y, z))
                    # Full 16/16 solid ceiling slab Y=68 with structural ribs at X=-3805, -3801
                    self.put_solid((x, 68, z), "gray_wool" if x in (-3805, -3801) else "stone_bricks")

        # West security bulkhead doorway at X=-3808, Z=2634
        self.part = "3_res_door_and_safe"
        for jz in (2633, 2635):
            for jy in (64, 65, 66, 67):
                self.put_solid((-3808, jy, jz), "black_concrete")
        self.put_solid((-3808, 64, 2634), "emerald_ore")
        self.put_solid((-3808, 67, 2634), "emerald_ore")
        self.put_vault_door(spec["door_lower"], spec["door_facing"], spec["lock"])

        # Reinforced steel vault pier backing the gold safe (-3800..-3799, 65..67, 2634)
        for px in (-3800, -3799):
            for py in (65, 66, 67):
                mat = "emerald_ore" if (px == -3800 and py == 67) else "black_concrete"
                self.put_solid((px, py, 2634), mat)
        # Main vault safe
        self.put_solid(spec["safe"], "raidpack:granit_gold_safe", facing=spec["safe_facing"])

        # Continuous cable trunk (9 blocks >= 5!) along north wall Z=2631, Y=67
        self.part = "3_res_cables_lights"
        for x in range(-3807, -3798):
            self.put_cable((x, 67, 2631), axis="x", mount="wall_north")

        # Ceiling lights deng_1 strictly under full 16/16 solid ceiling Y=68
        self.decor("deng_1", (-3805, 67, 2634), "east", role="Светильник кабельного спецотсека РЭС (запад)", vault="svalka_substation")
        self.decor("deng_1", (-3802, 67, 2634), "east", role="Светильник кабельного спецотсека РЭС (восток)", vault="svalka_substation")

        # Anomalous-Scientific / Cable Collector Interior
        self.part = "3_res_furnishing"
        # North wall switchgear & high-voltage racks
        self.decor("sfz_dianping", (-3807, 65, 2631), "south", role="Аккумуляторный блок резерва (СЗ угол)", vault="svalka_substation")
        self.decor("dian_xiang_6", (-3805, 65, 2631), "south", role="Главный распредшкаф кабельного отсека", vault="svalka_substation")
        self.decor("dian_xiang_1", (-3803, 65, 2631), "south", role="Высоковольтный шкаф фидера", vault="svalka_substation")
        self.decor("dian_xiang_9", (-3801, 65, 2631), "south", role="Щит автоматики и реле", vault="svalka_substation")
        self.decor("dian_xiang_10", (-3799, 65, 2631), "south", role="Клеммный блок трансформатора", vault="svalka_substation")

        # East wall scientific / instrument cabinets flanking the armored safe pier
        self.decor("yao_xiang_2", (-3799, 65, 2632), "west", role="Приборная стойка замеров (север)", vault="svalka_substation")
        self.decor("yao_xiang_3", (-3799, 65, 2635), "west", role="Приборная стойка телеметрии (юг)", vault="svalka_substation")
        self.decor("sfz_gongjuxiang", (-3799, 65, 2636), "west", role="Диагностический кейс электрика", vault="svalka_substation")

        # South wall accounting desk + lamp + logs + telemetry receiver + instrument rack
        self.decor("sfz_zmzhuozi", (-3805, 65, 2636), "north", role="Стол учёта и замеров РЭС", vault="svalka_substation")
        self.decor("sfz_taidengai", (-3806, 66, 2636), "north", role="Настольная лампа инженера", vault="svalka_substation")
        self.decor("sfz_wenjian_35", (-3805, 66, 2636), "north", role="Журнал замеров и схемы кабелей", vault="svalka_substation")
        self.decor("sfz_laoshishouyinji", (-3804, 66, 2636), "north", role="Приёмник телеметрии коллектора", vault="svalka_substation")
        self.decor("sfz_dengzi", (-3805, 65, 2635), "south", role="Стул инженера РЭС", vault="svalka_substation")
        self.decor("yao_xiang_4", (-3802, 65, 2636), "north", role="Широкая приборная стойка анализа", vault="svalka_substation")

        # Profiled wall-hugging debris (main walkway Z=2633..2634 to safe front completely clear!)
        for pid, pos, fac, role in [
            ("sfz_lajidai", (-3807, 65, 2636), "east", "Мешок отработанной изоляции (ЮЗ угол)"),
            ("sfz_laji_3", (-3807, 65, 2632), "east", "Кабельные обрезки у переборки (север)"),
            ("sfz_laji_4", (-3807, 65, 2635), "east", "Схемы и бумаги у входа"),
            ("sfz_shuipinglaji", (-3803, 65, 2635), "north", "Бутылка у приборной стойки"),
            ("sfz_wenjian_33", (-3802, 65, 2632), "south", "Уроненная схема у щита реле"),
            ("sfz_laji_5", (-3800, 65, 2636), "north", "Вскрытая упаковка приборов (ЮВ)"),
        ]:
            self.decor(pid, pos, fac, role=role, vault="svalka_substation")

    def fix_res_tunnel_clearance(self):
        """Remove low overhead framed slopes at Y=67 across the RES underground T-gallery & stair exit
        (solid ceiling at Y=68 remains intact) and lift Y=66 wall cables up to Y=67."""
        self.part = "4_res_tunnel_clearance"
        for x in range(-3856, -3808):
            for z in range(2632, 2648):
                n67 = self.orig_name((x, 67, z))
                if n67.startswith("framedblocks:") and self.orig_name((x, 68, z)) not in AIR:
                    self.put_air((x, 67, z))
        # Lift wall-mounted bunker_cable from Y=66 to Y=67 where Y=67 is now air and wall support exists
        for x in range(-3856, -3808):
            for z in range(2632, 2648):
                blk = self.orig_block((x, 66, z))
                if get(blk, "Name") == "raidpack:bunker_cable":
                    props = get(blk, "Properties", {})
                    axis = get(props, "axis", "x")
                    mount = get(props, "mount", "wall_north")
                    if self.cur_name((x, 67, z)) in AIR and mount.startswith("wall_"):
                        sup = {
                            "wall_north": (x, 67, z - 1),
                            "wall_south": (x, 67, z + 1),
                            "wall_west": (x - 1, 67, z),
                            "wall_east": (x + 1, 67, z),
                        }[mount]
                        if self.cur_name(sup) not in AIR:
                            self.put_air((x, 66, z))
                            self.put_cable((x, 67, z), axis=axis, mount=mount)

    def fix_res_west_staircase(self):
        """Rebuild the RES west underground staircase upper flight (X=-3860..-3859, Z=2630..2635)
        so there is zero 2-block sheer vertical drop at Z=2633: keeps a full flat 2x2 landing at
        Z=2634..2635 (Y=69 floor -> feet Y=70.0) and climbs smoothly north across Z=2633..2630
        (Y=70..73) onto the Y=73 surface at Z=2629, extends/connects the east guardrail, and
        replaces raw dirt on the lower flight ceiling at X=-3854 with bricks."""
        self.part = "5_res_west_staircase"
        for x in (-3860, -3859):
            # Flat 2x2 corner landing (Z=2634..2635, floor Y=69 -> feet 70.0)
            for z in (2634, 2635):
                self.put_solid((x, 69, z), "bricks")
                for y in range(70, 75):
                    self.put_air((x, y, z))
            # Smooth 4-step northbound flight Z=2633(Y=70) -> Z=2632(Y=71) -> Z=2631(Y=72) -> Z=2630(Y=73)
            for z, sy in ((2633, 70), (2632, 71), (2631, 72), (2630, 73)):
                for by in range(max(69, sy - 2), sy):
                    self.put_solid((x, by, z), "bricks")
                self.put_solid(
                    (x, sy, z),
                    "brick_stairs",
                    facing="north",
                    half="bottom",
                    shape="straight",
                    waterlogged="false",
                )
                for hy in range(sy + 1, 75):
                    self.put_air((x, hy, z))
        # Extend & cleanly connect east iron_bars guardrail along X=-3858, Y=74
        self.put_solid((-3858, 74, 2630), "iron_bars", north="false", south="true", east="false", west="false", waterlogged="false")
        self.put_solid((-3858, 74, 2631), "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
        self.put_solid((-3858, 74, 2635), "iron_bars", north="true", south="true", east="false", west="false", waterlogged="false")
        self.put_solid((-3858, 74, 2636), "iron_bars", north="true", south="false", east="false", west="true", waterlogged="false")
        # Polish lower flight brick stairwell ceiling (replace exposed dirt at X=-3854, Y=69)
        for z in (2634, 2635):
            if self.orig_name((-3854, 69, z)) == "minecraft:dirt":
                self.put_solid((-3854, 69, z), "bricks")

    def fix_depot_hanging_truss_stubs(self):
        """Remove disconnected 1-block downward-hanging framed_post stubs under Depot roof trusses
        (Y=84..87 where the block directly below is air)."""
        self.part = "6_depot_truss_stubs"
        for y in range(84, 88):
            for z in range(2212, 2249):
                for x in range(-4315, -4219):
                    blk = self.orig_block((x, y, z))
                    if get(blk, "Name") == "framedblocks:framed_post":
                        props = get(blk, "Properties", {})
                        if get(props, "axis", "") == "y" and self.orig_name((x, y - 1, z)) in AIR:
                            self.put_air((x, y, z))

    def build(self):
        self.build_depot()
        self.build_atp()
        self.build_substation()
        self.fix_res_tunnel_clearance()
        self.fix_res_west_staircase()
        self.fix_depot_hanging_truss_stubs()
        self.verify_plan(getter=self.cur_block, label="PLAN")
        return self

    # ------------------------------------------------------------------
    # Comprehensive PLAN & READ-BACK Verification
    # ------------------------------------------------------------------
    def verify_plan(self, getter, label: str = "PLAN"):
        def bname(p: tuple[int, int, int]) -> str:
            return get(getter(p), "Name")

        def bprops(p: tuple[int, int, int]) -> dict:
            return get(getter(p), "Properties", {})

        # 1. Scan EVERY block inside all 3 vault shells for banned 16x16 / lights / signs / barrels
        for vid, spec in VAULT_SPECS.items():
            x0, x1, y0, y1, z0, z1 = spec["shell"]
            cables: set[tuple[int, int, int]] = set()
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    for x in range(x0, x1 + 1):
                        p = (x, y, z)
                        n = bname(p)
                        pr = bprops(p)
                        if is_banned_block(n, pr):
                            raise AssertionError(f"[{label}] Banned block {n} {pr} in {vid} at {p}")
                        if n == "zcraft_decorations:deng_1":
                            above = bname((x, y + 1, z))
                            if above in AIR or above == "framedblocks:framed_collapsible_block" or above.endswith(("_slab", "_stairs")):
                                raise AssertionError(f"[{label}] deng_1 without full 16/16 ceiling in {vid} at {p}: above={above}")
                        elif n == "raidpack:bunker_cable":
                            cables.add(p)
                            mount = get(pr, "mount", "")
                            sup = {
                                "ceiling": (x, y + 1, z),
                                "wall_north": (x, y, z - 1),
                                "wall_south": (x, y, z + 1),
                                "wall_west": (x - 1, y, z),
                                "wall_east": (x + 1, y, z),
                            }[mount]
                            if bname(sup) in AIR:
                                raise AssertionError(f"[{label}] Unsupported bunker_cable in {vid} at {p} (mount={mount})")

            # Verify 0 short bunker_cable runs (<5 connected blocks)
            visited_c = set()
            for cp in cables:
                if cp in visited_c:
                    continue
                comp = []
                dq = deque([cp])
                visited_c.add(cp)
                while dq:
                    cx, cy, cz = dq.popleft()
                    comp.append((cx, cy, cz))
                    for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                        np = (cx + dx, cy + dy, cz + dz)
                        if np in cables and np not in visited_c:
                            visited_c.add(np)
                            dq.append(np)
                if len(comp) < 5:
                    raise AssertionError(f"[{label}] Short bunker_cable run ({len(comp)} < 5) in {vid}: {comp}")

            # 2. Verify exact sealed door & gold safe states
            for dp, half in ((spec["door_lower"], "lower"), (spec["door_upper"], "upper")):
                if bname(dp) != "raidpack:security_vault_door":
                    raise AssertionError(f"[{label}] Missing security_vault_door at {dp}: {bname(dp)}")
                pr = bprops(dp)
                assert get(pr, "facing") == spec["door_facing"], f"[{label}] Door facing mismatch at {dp}"
                assert get(pr, "half") == half, f"[{label}] Door half mismatch at {dp}"
                assert get(pr, "lock") == spec["lock"], f"[{label}] Door lock mismatch at {dp}"
                assert get(pr, "sealed") == "true", f"[{label}] Door sealed mismatch at {dp}"
            assert bname(spec["safe"]) == "raidpack:granit_gold_safe", f"[{label}] Missing safe at {spec['safe']}"
            assert get(bprops(spec["safe"]), "facing") == spec["safe_facing"], f"[{label}] Safe facing mismatch"

            # 3. 3D Flood-fill Hermeticity check with sealed door!
            ix0, ix1, iy0, iy1, iz0, iz1 = spec["interior"]
            start = spec["inside"]
            q = deque([start])
            visited = {start}
            while q:
                cx, cy, cz = q.popleft()
                if not (ix0 <= cx <= ix1 and iy0 <= cy <= iy1 and iz0 <= cz <= iz1):
                    raise AssertionError(f"[{label}] HERMETICITY BREACH in {vid}: flood-fill escaped to {(cx, cy, cz)}!")
                for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
                    np = (cx + dx, cy + dy, cz + dz)
                    if np in visited:
                        continue
                    nn = bname(np)
                    # Treat air, ZCraft props, cables, glass_pane as passable/checked so ONLY full solid blocks,
                    # connected iron_bars, gray_stained_glass, and sealed security_vault_door seal the room!
                    if nn in AIR or nn.startswith("zcraft_decorations:") or nn == "raidpack:bunker_cable" or nn == "minecraft:glass_pane":
                        visited.add(np)
                        q.append(np)

            # 4. Walkable interior route from inside door to safe front (2-high air + solid floor)
            wq = deque([start])
            wseen = {start}
            PASSABLE_FLOOR_CLUTTER = {
                "zcraft_decorations:sfz_wenjian_33",
                "zcraft_decorations:sfz_wenjian_36",
                "zcraft_decorations:sfz_laji_4",
            }
            while wq:
                cx, cy, cz = wq.popleft()
                for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nx, ny, nz = cx + dx, cy, cz + dz
                    if (nx, ny, nz) in wseen or not (ix0 <= nx <= ix1 and iz0 <= nz <= iz1):
                        continue
                    n0 = bname((nx, ny, nz))
                    n1 = bname((nx, ny + 1, nz))
                    nb = bname((nx, ny - 1, nz))
                    if (n0 in AIR or n0 in PASSABLE_FLOOR_CLUTTER) and n1 in AIR and nb not in AIR:
                        wseen.add((nx, ny, nz))
                        wq.append((nx, ny, nz))
            if spec["safe_front"] not in wseen:
                raise AssertionError(f"[{label}] Safe front {spec['safe_front']} unreachable from {start} in {vid}!")

            # 5. Clear exterior 1x2 standing approach outside the vault door
            ox, oy, oz = spec["outside"]
            if bname((ox, oy, oz)) not in AIR or bname((ox, oy + 1, oz)) not in AIR:
                raise AssertionError(f"[{label}] Exterior doorway approach blocked in {vid} at {(ox, oy, oz)}")
            if bname((ox, oy - 1, oz)) in AIR:
                raise AssertionError(f"[{label}] No floor outside doorway in {vid} at {(ox, oy - 1, oz)}")

            print(f"  [{label}] {vid:18s}: HERMETIC=PASS ({len(visited)} cells), WALKABLE_TO_SAFE=PASS, CABLES={len(cables)}")

        # 6. Bidirectional walkability check on RES West & South underground staircases (down & back up, >=2.0m headroom!)
        def check_stair_chain(name: str, steps: list[tuple[int, int, int, str | None]]):
            """Each step is (x, foot_y, z, expected_stair_facing_or_None_for_flat_floor)."""
            for idx, (sx, fy, sz, stair_fac) in enumerate(steps):
                if stair_fac is None:
                    assert bname((sx, fy - 1, sz)) not in AIR, f"[{label}] {name} step {idx} missing floor at {(sx, fy - 1, sz)}"
                    assert bname((sx, fy, sz)) in AIR, f"[{label}] {name} step {idx} blocked at feet {(sx, fy, sz)}: {bname((sx, fy, sz))}"
                    assert bname((sx, fy + 1, sz)) in AIR, f"[{label}] {name} step {idx} blocked at head {(sx, fy + 1, sz)}: {bname((sx, fy + 1, sz))}"
                else:
                    # Stair block sits at (sx, fy - 1, sz) so top of stair is at fy
                    sb = bname((sx, fy - 1, sz))
                    sp = bprops((sx, fy - 1, sz))
                    assert sb.endswith("_stairs"), f"[{label}] {name} step {idx} expected stair at {(sx, fy - 1, sz)}, got {sb}"
                    assert get(sp, "facing") == stair_fac and get(sp, "half") == "bottom", (
                        f"[{label}] {name} step {idx} bad stair props at {(sx, fy - 1, sz)}: {sp}"
                    )
                    assert bname((sx, fy - 2, sz)) not in AIR, f"[{label}] {name} step {idx} floating stair at {(sx, fy - 1, sz)}"
                    assert bname((sx, fy, sz)) in AIR and bname((sx, fy + 1, sz)) in AIR, (
                        f"[{label}] {name} step {idx} low headroom above {(sx, fy - 1, sz)}: {bname((sx, fy, sz))}, {bname((sx, fy + 1, sz))}"
                    )
                if idx > 0:
                    prev_fy = steps[idx - 1][1]
                    assert abs(fy - prev_fy) <= 1, f"[{label}] {name} sheer drop {prev_fy} -> {fy} at step {idx}!"

        for lane_x in (-3860, -3859):
            check_stair_chain(
                f"RES_WEST_UPPER(X={lane_x})",
                [
                    (lane_x, 74, 2629, None),
                    (lane_x, 74, 2630, "north"),
                    (lane_x, 73, 2631, "north"),
                    (lane_x, 72, 2632, "north"),
                    (lane_x, 71, 2633, "north"),
                    (lane_x, 70, 2634, None),
                    (lane_x, 70, 2635, None),
                ],
            )
        for lane_z in (2634, 2635):
            check_stair_chain(
                f"RES_WEST_LOWER(Z={lane_z})",
                [
                    (-3859, 70, lane_z, None),
                    (-3858, 70, lane_z, "west"),
                    (-3857, 69, lane_z, "west"),
                    (-3856, 68, lane_z, "west"),
                    (-3855, 67, lane_z, "west"),
                    (-3854, 66, lane_z, "west"),
                    (-3853, 65, lane_z, None),
                ],
            )
        for lane_x in (-3833, -3832):
            check_stair_chain(
                f"RES_SOUTH(X={lane_x})",
                [
                    (lane_x, 65, 2646, None),
                    (lane_x, 66, 2647, "south"),
                    (lane_x, 67, 2648, "south"),
                    (lane_x, 68, 2649, "south"),
                    (lane_x, 69, 2650, "south"),
                    (lane_x, 70, 2651, "south"),
                    (lane_x, 70, 2652, None),
                ],
            )
        print(f"  [{label}] RES_STAIRCASES    : WEST_UPPER+WEST_LOWER+SOUTH BIDIRECTIONAL WALKABILITY=PASS")


def verify_and_merge_zones(apply: bool, backup_dir: Path | None = None) -> list[dict]:
    data = json.loads(ZONES_CANONICAL.read_text(encoding="utf-8"))
    objs = data["objects"]
    svalka_bnd = next(o for o in objs if o.get("id") == "svalka_boundary")
    poly = svalka_bnd["points"]
    protected = [o for o in objs if o.get("type") in ("safe", "extraction", "spawn")]

    new_ids = {z["id"] for z in NEW_T2_ZONES}
    for z in NEW_T2_ZONES:
        x0, x1 = z["min"]["x"], z["max"]["x"]
        z0, z1 = z["min"]["z"], z["max"]["z"]
        assert x0 <= x1 and z0 <= z1 and z["min"]["y"] <= z["max"]["y"]
        assert x0 > -4600, f"Zone {z['id']} intrudes into Agroprom!"
        for cx, cz in ((x0, z0), (x1, z0), (x0, z1), (x1, z1), ((x0 + x1) / 2, (z0 + z1) / 2)):
            if not inside(cx + 0.5, cz + 0.5, poly):
                raise AssertionError(f"Zone {z['id']} point {(cx, cz)} is OUTSIDE svalka_boundary!")
        min_d = 999999.0
        nearest = ""
        for p in protected:
            if p.get("kind") == "region":
                px0, px1 = p["min"]["x"], p["max"]["x"]
                pz0, pz1 = p["min"]["z"], p["max"]["z"]
                dx = max(0, max(x0 - px1, px0 - x1))
                dz = max(0, max(z0 - pz1, pz0 - z1))
                d = (dx * dx + dz * dz) ** 0.5
            else:
                pos = p.get("position", {})
                px, pz = pos.get("x", 0), pos.get("z", 0)
                rad = p.get("radius", 0)
                dx = max(0, max(x0 - px, px - x1))
                dz = max(0, max(z0 - pz, pz - z1))
                d = max(0.0, (dx * dx + dz * dz) ** 0.5 - rad)
            if d == 0.0:
                raise AssertionError(f"Zone {z['id']} OVERLAPS protected {p['id']} ({p['type']})!")
            if d < min_d:
                min_d = d
                nearest = p["id"]
        print(f"  [ZONES] {z['id']:26s} ({z['type']}) inside_svalka=PASS min_dist_protected={min_d:.1f} ({nearest})")

    merged = [o for o in objs if o.get("id") not in new_ids] + NEW_T2_ZONES
    data["objects"] = merged
    data["updatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    serialized = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    # Validate round-trip JSON
    parsed_back = json.loads(serialized)
    assert len(parsed_back["objects"]) == len(merged)

    if apply:
        if backup_dir is not None:
            shutil.copy2(ZONES_CANONICAL, backup_dir / "raidpack_zones.before.json")
        ZONES_CANONICAL.write_text(serialized, encoding="utf-8")
        for target in ZONES_WORLD_FILES:
            if target.exists() or target.name == "raidpack_zones.json":
                target.write_text(serialized, encoding="utf-8")
        print(f"  [ZONES] Written canonical & synced to {[str(p) for p in ZONES_WORLD_FILES if p.exists()]}")
    return NEW_T2_ZONES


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
    parser.add_argument("--apply", action="store_true", help="Write changes to saves/projecty-world and raidpack_zones.json")
    args = parser.parse_args()

    print(f"Svalka T2 Sealed Vaults & Contamination Zones ({'APPLY' if args.apply else 'DRY-RUN'})")
    print(f"  World: {WORLD}")

    view = WorldView(WORLD)
    plan = SvalkaVaultsPlan(view).build()

    chunks = {(x // 16, z // 16) for x, _, z in plan.edits}
    regions = {(cx // 32, cz // 32) for cx, cz in chunks}

    print(f"  Edited cells: {len(plan.edits)}, BlockEntities: {len(plan.bes)}, ZCraft anchors: {len(plan.anchors)}")
    print(f"  Touched chunks: {len(chunks)}, regions: {sorted(regions)}")

    if not args.apply:
        verify_and_merge_zones(apply=False)
        print("\nDRY-RUN passed ALL checks (3/3 hermetic vaults + 4/4 valid T2 zones)! Run with --apply to write.")
        return

    lock_fd = acquire_session_lock(WORLD)
    try:
        ts = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        bdir = BACKUPS_DIR / f"svalka-t2-vaults-{ts}"
        (bdir / "region").mkdir(parents=True, exist_ok=True)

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
                halo = {
                    (cx + dx, cz + dz)
                    for cx, cz in r_chunks
                    for dx in (-1, 0, 1)
                    for dz in (-1, 0, 1)
                    if (cx + dx) // 32 == rx and (cz + dz) // 32 == rz
                }
                patch_mca_timestamps(staged_file, halo)
                staged_files.append((rname, staged_file))

            journal = [
                {
                    "pos": list(pos),
                    "before": get(view.block(pos), "Name"),
                    "after": get(blk, "Name"),
                    "has_be_after": pos in plan.bes,
                }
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

        # Full READ-BACK verification on disk!
        verify_view = WorldView(WORLD)
        for pos, expected_blk in plan.edits.items():
            actual_blk = verify_view.block(pos)
            assert actual_blk == expected_blk, f"Read-back block mismatch at {pos}: {actual_blk} != {expected_blk}"
        for pos, expected_be in plan.bes.items():
            actual_be = verify_view.entities.get(pos)
            assert actual_be and get(actual_be, "id") == get(expected_be, "id"), f"Read-back BE mismatch at {pos}"
        plan.verify_plan(getter=verify_view.block, label="READ-BACK")

        # Update and sync raidpack_zones.json
        zones_added = verify_and_merge_zones(apply=True, backup_dir=bdir)

        report = {
            "location": "Свалка — 3 герметичные запертые спецкомнаты Т2 + 4 локальных очага заражения Т2",
            "timestamp_utc": ts,
            "world": str(WORLD),
            "edited_cells": len(plan.edits),
            "block_entities": len(plan.bes),
            "zcraft_anchors": plan.anchors,
            "vaults": VAULT_SPECS,
            "zones_added": zones_added,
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
