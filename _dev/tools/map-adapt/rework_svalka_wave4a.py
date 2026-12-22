"""Phase 4 — Wave 4A: Non-cubic FramedBlocks + raidpack:bunker_cable overhaul of
Svalka's major northern/central industrial complexes in saves/projecty-world:

1. Depot & East Yard (X[-4345..-4120], Z[2200..2288]):
   - Replaces all 56 architectural hanging minecraft:chain pendants (Depot vault Y=89..92,
     overhead crane drop Y=80..84, canopy drops Y=75..77) with vertical raidpack:bunker_cable.
   - Replaces all 36 horizontal East Yard railing/cable chains (X=-4206..-4204, Y=74,
     Z=2247..2270) with industrial iron_bars safety railings on the existing posts.
   - Removes the 2 vanilla oak_wall_sign blocks on the Depot north wall (-4337/-4329, 74, 2201).
   - Strictly preserves both rebuilt diesel locomotives (and their low coupler chains),
     walkable stone_brick_stairs, all 174 existing ZCraft props, and all 4,598 FramedBlocks.

2. North Station (X[-4080..-3988], Z[1962..2030]):
   - Adds monolithic FramedBlocks haunched concrete ceiling girders (face="down", seamless
     0/16 transitions at columns) across 1F (Y=76 under solid Y=77) and 2F (Y=80 under Y=81).
   - Installs continuous ceiling-mounted raidpack:bunker_cable trays and vertical column risers
     feeding grounded electrical switchgear cabinets.
   - Converts bare grass floor inside the main covered loading bays into weathered concrete/gravel
     apron and outfits the empty industrial skeleton with 30 grounded, role-linked ZCraft freight,
     electrical, dispatch, and debris props (preserving clear tactical aisles).

3. Two Tanks Fuel Depot (X[-4072..-4014], Z[2045..2078]):
   - Builds a concrete valve/pump manifold pad in the corridor between the two giant tanks
     plus an overhead steel pipe bridge & raidpack:bunker_cable power rack spanning between them.
   - Adds a low chamfered FramedBlocks concrete containment bund curb along the south service
     apron and 14 grounded fuel-depot ZCraft props.

Dry-run by default; --apply requires Minecraft closed, exclusive session.lock, staged MCA
verification, refreshed chunk timestamps, SHA-256 backup + block journal + template check.
"""
from __future__ import annotations

import argparse
from collections import Counter
import copy
from datetime import datetime, timezone
import gzip
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

MAP_ADAPT = Path(__file__).resolve().parent
MAP_STUDIO = MAP_ADAPT.parent / "map-studio"
for p in (MAP_ADAPT, MAP_STUDIO):
    if str(p) not in sys.path:
        sys.path.insert(0, str(p))

from dress_agroprom import (  # noqa: E402
    AIR,
    BACKUPS,
    DIRECTION,
    HORIZONTAL,
    INSTANCE,
    WorldView,
    digest,
    packed_position,
    stage_plan,
    state,
    unpacked_position,
    verify_changed,
)
from fortify_military_warehouse import refresh_chunk_timestamps  # noqa: E402
from nbtlib import get, read_nbt, write_nbt  # noqa: E402
from rebuild_nii_framed import make_collapsible_be, make_collapsible_state  # noqa: E402
from rework_military_bunker import world_hashes  # noqa: E402
import smooth_terrain as terrain  # noqa: E402

REPO_ROOT = MAP_ADAPT.parents[2]
WORLD = INSTANCE / "saves/projecty-world"
TEMPLATE = INSTANCE / "projecty/projecty-world"
FRAME = "framedblocks:framed_collapsible_block"

PLANTS = {
    "minecraft:grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
    "minecraft:dead_bush", "minecraft:dandelion", "minecraft:poppy", "minecraft:oxeye_daisy",
    "minecraft:vine",
}
SOIL = {
    "minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
    "minecraft:gravel", "minecraft:sand", "minecraft:packed_mud",
}
FORBIDDEN_OUTPUTS = {
    "minecraft:chain", "minecraft:barrel", "minecraft:coal_block", "minecraft:melon",
    "minecraft:green_terracotta", "minecraft:torch", "minecraft:lantern", "minecraft:glowstone",
    "minecraft:sea_lantern",
}


def det_hash(x: int, z: int, salt: int = 0) -> float:
    h = (x * 374761393 + z * 668265263 + salt * 1274126177) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((h ^ (h >> 16)) & 0xFFFFFF) / float(0x1000000)


def ensure_minecraft_closed():
    deploy = REPO_ROOT / "_dev/tools/deploy-mod.ps1"
    subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(deploy), "-CheckOnly"],
        check=True,
    )


class Wave4APlan:
    def __init__(self, view: WorldView):
        self.view = view
        self.edits: dict[tuple[int, int, int], dict] = {}
        self.bes: dict[tuple[int, int, int], dict] = {}
        self.stats: Counter = Counter()
        self.prop_log: list[dict] = []
        self.skipped_props: list[dict] = []
        self.shapes = json.loads(
            gzip.decompress((INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz").read_bytes())
        )["entries"]

    def orig_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.view.block(pos), "Name")

    def orig_prop(self, pos: tuple[int, int, int], key: str, default: str = "") -> str:
        return get(get(self.view.block(pos), "Properties", {}), key, default)

    def cur_name(self, pos: tuple[int, int, int]) -> str:
        return get(self.edits.get(pos, self.view.block(pos)), "Name")

    def put(self, pos: tuple[int, int, int], blk: dict, be: dict | None = None):
        n = get(blk, "Name")
        assert n not in FORBIDDEN_OUTPUTS, f"Forbidden output {n} at {pos}"
        assert not (n.startswith("minecraft:") and "sign" in n), f"Vanilla sign banned: {n}"
        orig = self.view.block(pos)
        old_be = self.view.entities.get(pos)
        if orig == blk and old_be == be:
            self.edits.pop(pos, None)
            self.bes.pop(pos, None)
            return
        self.edits[pos] = blk
        self.bes.pop(pos, None)
        if be is not None:
            self.bes[pos] = copy.deepcopy(be)

    def put_collapsible(
        self,
        pos: tuple[int, int, int],
        material: str,
        face: str,
        depths: tuple[int, int, int, int],
        props: dict[str, str] | None = None,
    ):
        x, y, z = pos
        self.put(
            pos,
            make_collapsible_state(face),
            make_collapsible_be(x, y, z, material, face, depths, props),
        )

    def place_zcraft(
        self,
        pid: str,
        x: int,
        py: int,
        z: int,
        facing: str = "south",
        *,
        base_mat: str = "andesite",
        site: str = "",
        role: str = "",
    ) -> bool:
        sk = f"{pid}|{HORIZONTAL[facing]}|FULL"
        assert sk in self.shapes, f"Unknown ZCraft shape: {sk}"
        cells = {unpacked_position(k) for k in self.shapes[sk]["shapes"]} | {(0, 0, 0)}

        # Check all occupied 3D cells are free air/plants
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            qn = self.cur_name(q)
            if qn not in AIR | PLANTS:
                self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": f"occupied:{qn}@{q}"})
                return False

        # Ensure EVERY base cell has a full solid block directly below at py - 1
        base_cols = {(x + dx, z + dz) for dx, dy, dz in cells if dy == 0}
        for bx, bz in base_cols:
            below = (bx, py - 1, bz)
            bn = self.cur_name(below)
            if bn in AIR | PLANTS or bn == FRAME or bn.endswith("_slab") or bn.endswith("_stairs"):
                if bn == FRAME and self.view.entities.get(below) is not None:
                    # Only replace natural soil FramedBlocks or air/slab, never architectural roofs
                    camo = get(get(get(self.view.entities[below], "camo", {}), "state", {}), "Name", "")
                    if camo not in SOIL:
                        self.skipped_props.append({"id": pid, "pos": [x, py, z], "site": site, "why": f"non_soil_frame@{below}"})
                        return False
                if self.cur_name((bx, py - 2, bz)) in AIR | PLANTS:
                    self.put((bx, py - 2, bz), state("cobblestone"))
                self.put(below, state(base_mat))

        anchor = (x, py, z)
        for dx, dy, dz in cells:
            q = (x + dx, py + dy, z + dz)
            if self.cur_name(q) in PLANTS:
                self.put(q, state("air"))
            if q == anchor:
                self.put(q, state("zcraft_decorations:" + pid, facing=facing))
            else:
                self.put(
                    q,
                    state("zcraft_decorations:collision_proxy"),
                    {
                        "id": (8, "zcraft_decorations:collision_proxy"),
                        "x": (3, q[0]),
                        "y": (3, q[1]),
                        "z": (3, q[2]),
                        "Origin": (4, packed_position(anchor)),
                        "BlockName": (8, pid),
                        "Facing": (1, DIRECTION[facing]),
                    },
                )
        self.prop_log.append({"id": pid, "pos": list(anchor), "facing": facing, "site": site, "role": role})
        self.stats["zcraft_props"] += 1
        return True

    # ------------------------------------------------------------------
    # 1. DEPOT & EAST YARD — Replace architectural chains & vanilla signs
    # ------------------------------------------------------------------
    def upgrade_depot(self):
        # A. Replace all 56 vertical overhead chains (Y>=75) with raidpack:bunker_cable (axis=y, mount=ceiling)
        #    Strictly leaves low locomotive coupler chains (Y=73..74) untouched!
        for x in range(-4345, -4119):
            for z in range(2200, 2289):
                for y in range(75, 95):
                    if self.orig_name((x, y, z)) == "minecraft:chain":
                        ax = self.orig_prop((x, y, z), "axis", "y")
                        if ax == "y":
                            self.put((x, y, z), state("raidpack:bunker_cable", axis="y", mount="ceiling"))
                            self.stats["depot_vertical_chains_to_cable"] += 1

        # B. Replace 36 horizontal East Yard railing chains at X[-4206..-4204], Y=74, Z[2247..2270]
        #    with clean connected iron_bars industrial railings on the existing spruce_fence posts
        for x in (-4206, -4205, -4204):
            for z in range(2247, 2271):
                if self.orig_name((x, 74, z)) == "minecraft:chain":
                    has_n = self.orig_name((x, 74, z - 1)) == "minecraft:chain"
                    has_s = self.orig_name((x, 74, z + 1)) == "minecraft:chain"
                    self.put(
                        (x, 74, z),
                        state(
                            "iron_bars",
                            north="true" if has_n else "false",
                            south="true" if has_s else "false",
                            east="false",
                            west="false",
                            waterlogged="false",
                        ),
                    )
                    self.stats["depot_east_yard_chains_to_rail"] += 1

        # C. Remove the 2 vanilla oak_wall_sign blocks on the Depot north wall
        for pos in ((-4337, 74, 2201), (-4329, 74, 2201)):
            if "sign" in self.orig_name(pos):
                self.put(pos, state("air"))
                self.stats["depot_vanilla_signs_removed"] += 1

    # ------------------------------------------------------------------
    # 2. NORTH STATION — Monolithic Framed girders, cables, concrete floor & freight props
    # ------------------------------------------------------------------
    def upgrade_north_station(self):
        def is_solid_ceil(pos: tuple[int, int, int]) -> bool:
            n = self.orig_name(pos)
            return n not in AIR | PLANTS and not n.endswith("_leaves")

        def is_col_or_wall(pos: tuple[int, int, int]) -> bool:
            n = self.orig_name(pos)
            return n in ("minecraft:quartz_block", "minecraft:gray_wool", "minecraft:light_gray_wool", "minecraft:cobblestone", "minecraft:stone")

        # A. Monolithic haunched FramedBlocks concrete girders on 1F (Y=76 under Y=77) & 2F (Y=80 under Y=81)
        #    face="down", depths=(SW, NW, NE, SE): beam span=(9,9,9,9), wall/col haunches meet at 16/16 -> 0/16 step!
        for floor_y, ceil_y in ((76, 77), (80, 81)):
            # East-West primary girders along column lines Z = 1983, 1988, 1993, 1998
            for gz in (1983, 1988, 1993, 1998):
                for gx in range(-4022, -4000):
                    pos = (gx, floor_y, gz)
                    if self.cur_name(pos) not in AIR:
                        continue
                    if not is_solid_ceil((gx, ceil_y, gz)):
                        continue
                    w_col = is_col_or_wall((gx - 1, floor_y, gz))
                    e_col = is_col_or_wall((gx + 1, floor_y, gz))
                    if w_col and not e_col:
                        depths = (16, 16, 9, 9)  # West haunch
                    elif e_col and not w_col:
                        depths = (9, 9, 16, 16)  # East haunch
                    else:
                        depths = (9, 9, 9, 9)    # Monolithic span
                    self.put_collapsible(pos, "light_gray_concrete", "down", depths)
                    self.stats["ns_haunched_girders"] += 1

        # B. Continuous ceiling-mounted raidpack:bunker_cable trays in 1F main covered hall (Y=76 under solid Y=77)
        #    + vertical column cable drops down columns to grounded switchgear cabinets!
        for cz in (1986, 1991):
            for cx in range(-4015, -4001):
                pos = (cx, 76, cz)
                if self.cur_name(pos) in AIR and is_solid_ceil((cx, 77, cz)):
                    self.put(pos, state("raidpack:bunker_cable", axis="x", mount="ceiling"))
                    self.stats["ns_ceiling_cables"] += 1
        # Vertical cable drop along East Wall (X=-4002, Z=1986) & West Column (X=-4015, Z=1988)
        for dy in (73, 74, 75):
            if self.cur_name((-4002, dy, 1986)) in AIR:
                self.put((-4002, dy, 1986), state("raidpack:bunker_cable", axis="y", mount="wall_east"))
                self.stats["ns_vertical_cables"] += 1
            if self.cur_name((-4015, dy, 1988)) in AIR:
                self.put((-4015, dy, 1988), state("raidpack:bunker_cable", axis="y", mount="wall_west"))
                self.stats["ns_vertical_cables"] += 1

        # C. Convert bare grass floor inside the main covered loading bays & apron (Y=72) to weathered concrete/gravel
        for x in range(-4024, -4001):
            for z in range(1979, 2001):
                n72 = self.orig_name((x, 72, z))
                if n72 in ("minecraft:grass_block", "minecraft:dirt") or (-4021 <= x <= -4017 and 1983 <= z <= 1987 and n72 in AIR | PLANTS):
                    h = det_hash(x, z, 401)
                    if -4021 <= x <= -4002 and 1980 <= z <= 1998:
                        mat = "andesite" if h < 0.58 else ("cobblestone" if h < 0.80 else "gravel")
                    else:
                        mat = "gravel" if h < 0.65 else "coarse_dirt"
                    self.put((x, 72, z), state(mat))
                    if self.orig_name((x, 73, z)) in PLANTS:
                        self.put((x, 73, z), state("air"))
                    self.stats["ns_concrete_floor_cells"] += 1

        # D. Grounded industrial freight/sorting/dispatch ZCraft props across North Station
        #    (Leaving clear 3-4 block wide tactical aisles between column rows!)
        site = "north_station"
        props = [
            # Electrical & Dispatch corner along East Wall (X=-4003..-4002, Z=1980..1987) fed by vertical cable
            ("dian_xiang_5", -4002, 73, 1985, "west", "Электрошкаф питания станции у кабельного стояка"),
            ("dian_xiang_8", -4002, 73, 1988, "west", "Низкий распредшкаф у стены"),
            ("sfz_fadianji", -4004, 73, 1981, "south", "Резервный дизель-генератор в северо-восточном отсеке"),
            ("gong_zuo_tai_2", -4003, 73, 1990, "west", "Слесарный верстак у восточной стены"),
            ("sfz_peijianxiang", -4003, 73, 1992, "west", "Кейс запчастей рядом с верстаком"),
            ("sfz_gongjuxiang", -4004, 73, 1987, "south", "Переносной инструмент"),
            # Main Covered Freight Sorting Hall (Z=1984..1992, X=-4015..-4007)
            ("sfz_jizhuangx_1", -4009, 73, 1985, "south", "Оливковый грузовой контейнер в центральном пролёте"),
            ("sfz_diancangbandui", -4014, 73, 1985, "east", "Поддоны разгрузки у западной колонны"),
            ("sfz_huowujia", -4014, 73, 1991, "east", "Складской стеллаж с грузом"),
            ("sfz_duidiepeijianxiang", -4013, 73, 1989, "south", "Сложенная тара запчастей"),
            ("wu_zi_xiang_1", -4008, 73, 1991, "north", "Транспортный деревянный ящик в пролёте"),
            ("wu_zi_xiang_1", -4011, 73, 1991, "north", "Второй ящик транспортной партии"),
            ("sfz_daxinggongjuxiang", -4019, 73, 1985, "east", "Тяжёлая деревянная тара на западной рампе"),
            ("you_tong_1", -4003, 73, 1995, "west", "Партия бочек ГСМ в южном пролёте"),
            # South Loading Apron & Pipe/Steel Storage (Z=1994..2000)
            ("sfz_gangjingdui", -4014, 73, 1996, "north", "Штабель стальных двутавров на погрузке"),
            ("sfz_shuiniguan", -4009, 73, 1996, "east", "Бетонные дренажные трубы у южного пролёта"),
            ("sfz_diancangbandui", -4019, 73, 1991, "south", "Пустые поддоны у западного входа"),
            ("sfz_youtong", -4015, 73, 1983, "south", "Ржавая бочка у северной колонны"),
            ("sfz_youtong", -4007, 73, 1981, "south", "Бочка ГСМ у северной стены"),
            ("sfz_youtong", -4003, 73, 1999, "west", "Бочка у южного выезда"),
            ("sfz_luntai_2", -4019, 73, 1988, "east", "Сложенная покрышка на западной рампе"),
            ("sfz_luntai_2", -4005, 73, 1999, "north", "Покрышка у южного выезда"),
            # Perimeter Defense & Tactical Cover on open apron
            ("conwallblocker_2", -4020, 73, 1999, "south", "Бетонный отбойник на въезде станции"),
            ("lu_zhang_2", -4013, 73, 2000, "south", "Дорожное ограждение на южной рампе"),
            # Floor Clutter & Debris (natural lived-in industrial grime, keeping aisles walkable)
            ("sfz_laji_4", -4012, 73, 1986, "east", "Промышленный мусор в пролёте"),
            ("sfz_laji_4", -4005, 73, 1986, "west", "Мусор и бумага у диспетчерской стены"),
            ("sfz_laji_5", -4012, 73, 1994, "south", "Раздавленная тара на погрузке"),
            ("sfz_dishangsanluodezhuantou", -4007, 73, 1993, "north", "Осыпавшийся бетон у колонны"),
            ("sfz_dishangsanluodemuban", -4017, 73, 1994, "east", "Обломки поддонов у рампы"),
            ("sfz_shuipinglaji", -4005, 73, 1991, "south", "Брошенная бутылка у верстака"),
        ]
        for pid, px, py, pz, fac, role in props:
            self.place_zcraft(pid, px, py, pz, fac, base_mat="andesite", site=site, role=role)

    # ------------------------------------------------------------------
    # 3. TWO TANKS — Concrete manifold pad, overhead pipe/cable bridge, bund & props
    # ------------------------------------------------------------------
    def upgrade_two_tanks(self):
        # A. Weathered concrete pump & valve manifold pad in central corridor (X[-4045..-4040], Z[2056..2075], Y=74)
        for x in range(-4046, -4039):
            for z in range(2055, 2076):
                if self.orig_name((x, 74, z)) in SOIL:
                    mat = "andesite" if -4044 <= x <= -4041 and 2058 <= z <= 2072 else (
                        "gravel" if det_hash(x, z, 405) < 0.65 else "coarse_dirt"
                    )
                    self.put((x, 74, z), state(mat))
                    if self.orig_name((x, 75, z)) in PLANTS:
                        self.put((x, 75, z), state("air"))
                    self.stats["tanks_pad_cells"] += 1

        # Also gravel south service drive connecting between both tank fronts (X[-4054..-4031], Z[2072..2076])
        for x in range(-4054, -4030):
            for z in range(2072, 2076):
                if self.orig_name((x, 74, z)) in SOIL and self.orig_name((x, 75, z)) in AIR | PLANTS:
                    self.put((x, 74, z), state("gravel" if det_hash(x, z, 406) < 0.68 else "coarse_dirt"))
                    if self.orig_name((x, 75, z)) in PLANTS:
                        self.put((x, 75, z), state("air"))
                    self.stats["tanks_pad_cells"] += 1

        # B. Overhead industrial steel pipe bridge & raidpack:bunker_cable spanning between West & East tanks (Y=78, Z=2061..2062)
        for x in range(-4045, -4039):
            # Support steel pipe beam at Y=78, Z=2061 + cable tray at Z=2062
            if self.orig_name((x, 78, 2061)) in AIR:
                if x in (-4045, -4040):
                    # Haunched FramedBlocks concrete bracket on tank flanks
                    depths = (16, 16, 10, 10) if x == -4045 else (10, 10, 16, 16)
                    self.put_collapsible((x, 78, 2061), "gray_concrete", "down", depths)
                else:
                    self.put_collapsible((x, 78, 2061), "gray_concrete", "down", (10, 10, 10, 10))
                self.stats["tanks_pipe_bridge"] += 1
            if self.orig_name((x, 77, 2062)) in AIR:
                self.put((x, 77, 2062), state("raidpack:bunker_cable", axis="x", mount="ceiling"))
                self.stats["tanks_cables"] += 1
        # Vertical power drop down East Tank flank (X=-4040, Z=2062, Y=75..76) into switchgear
        for y in (75, 76):
            if self.orig_name((-4040, y, 2062)) in AIR:
                self.put((-4040, y, 2062), state("raidpack:bunker_cable", axis="y", mount="wall_east"))
                self.stats["tanks_cables"] += 1

        # C. Low chamfered FramedBlocks concrete containment bund curb along south apron (Z=2075, open center gate X[-4045..-4040])
        for x in list(range(-4053, -4046)) + list(range(-4039, -4032)):
            if self.orig_name((x, 75, 2075)) in AIR | PLANTS and self.orig_name((x, 74, 2075)) not in AIR:
                self.put_collapsible((x, 75, 2075), "andesite", "up", (10, 10, 10, 10))
                self.stats["tanks_bund_curbs"] += 1

        # D. 14 grounded petrochemical/fuel-depot ZCraft props in corridor & south service apron
        site = "two_tanks"
        props = [
            ("dian_xiang_5", -4041, 75, 2063, "west", "Щит управления насосами под кабельным спуском"),
            ("sfz_fadianji", -4043, 75, 2062, "east", "Перекачивающий насос-генератор между цистернами"),
            ("sfz_gangguandui", -4044, 75, 2059, "east", "Запасные стальные трубы обвязки"),
            ("sfz_gangguandui", -4037, 75, 2073, "north", "Трубы магистрали у восточной цистерны"),
            ("you_tong_1", -4041, 75, 2068, "west", "Партия бочек ГСМ в проходе"),
            ("sfz_youtong", -4044, 75, 2068, "east", "Ржавая бочка отбора проб"),
            ("sfz_youtong", -4049, 75, 2073, "south", "Бочка у западной цистерны"),
            ("sfz_youtong", -4048, 75, 2073, "east", "Бочка у западной цистерны"),
            ("sfz_gongjuxiang", -4043, 75, 2066, "east", "Инструмент обслуживания задвижек"),
            ("sfz_peijianxiang", -4041, 75, 2065, "west", "Кейс прокладок и запчастей"),
            ("conwallblocker_2", -4048, 75, 2077, "south", "Бетонный отбойник южного въезда"),
            ("conwallblocker_2", -4038, 75, 2077, "south", "Бетонный отбойник южного въезда"),
            ("sfz_laji_4", -4042, 75, 2060, "south", "Техническая ветошь и мусор"),
            ("sfz_laji_5", -4042, 75, 2071, "north", "Смятая тара на площадке"),
        ]
        for pid, px, py, pz, fac, role in props:
            self.place_zcraft(pid, px, py, pz, fac, base_mat="andesite", site=site, role=role)

    def build(self):
        self.upgrade_depot()
        self.upgrade_north_station()
        self.upgrade_two_tanks()
        return self


def run(apply: bool = False):
    import msvcrt

    if apply:
        ensure_minecraft_closed()

    lock_path = WORLD / "session.lock"
    with lock_path.open("r+b") as lock:
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        try:
            view = WorldView(WORLD)
            plan = Wave4APlan(view).build()
            journal = [
                {
                    "pos": list(p),
                    "before": view.block(p),
                    "after": b,
                    "before_entity": view.entities.get(p),
                    "after_entity": plan.bes.get(p),
                }
                for p, b in sorted(plan.edits.items())
            ]
            geometry = {(x // 16, z // 16) for x, _, z in plan.edits}
            halo = {(cx + dx, cz + dz) for cx, cz in geometry for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
            for cx, cz in halo - geometry:
                p = (cx * 16, 0, cz * 16)
                plan.edits[p] = view.block(p)
                if p in view.entities:
                    plan.bes[p] = view.entities[p]

            for cx, cz in halo:
                view.root(cx * 16, cz * 16)
                reg_path = Path(view.originals[cx, cz][0])
                raw = terrain.read_chunk_from_region(view.regions[reg_path], cx, cz)[0]
                assert write_nbt(*read_nbt(raw)) == raw, f"NBT roundtrip mismatch on chunk {(cx, cz)}"

            summary = {
                "world": str(WORLD),
                "wave": "4A (Depot + North Station + Two Tanks)",
                "applied": False,
                "game_tested": False,
                "cells_changed": len(journal),
                "geometry_chunks": len(geometry),
                "lighting_halo_chunks": len(halo - geometry),
                "stats": dict(plan.stats),
                "props_placed": len(plan.prop_log),
                "props_skipped": len(plan.skipped_props),
                "skipped_details": plan.skipped_props,
                "prop_counts": dict(sorted(Counter(p["id"] for p in plan.prop_log).items())),
            }

            BACKUPS.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix="svalka-w4a-stage-", dir=BACKUPS) as folder:
                stage = Path(folder)
                paths, changes = stage_plan(plan, stage)
                for raw in paths:
                    refresh_chunk_timestamps(
                        stage / Path(raw).name,
                        [c for c in changes if view.originals[c][0] == raw],
                    )
                summary["regions"] = sorted(Path(r).name for r in paths)
                if not apply:
                    print("DRY_RUN_VERIFIED")
                    print(json.dumps(summary, ensure_ascii=False, indent=2))
                    return summary

                assert len(plan.skipped_props) == 0, f"Refusing apply with skipped props: {plan.skipped_props}"
                original_hashes = world_hashes(WORLD)
                template_hashes = world_hashes(TEMPLATE) if TEMPLATE.exists() else None
                backup = BACKUPS / ("svalka-wave4a-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ"))
                backup.mkdir(parents=True, exist_ok=True)
                originals = {Path(raw): view.regions[Path(raw)] for raw in paths}
                summary.update(
                    backup=str(backup),
                    original_sha256={str(p): digest(p) for p in originals},
                    final_sha256={str(p): digest(stage / p.name) for p in originals},
                )
                for p, raw in originals.items():
                    assert p.read_bytes() == raw
                    (backup / p.name).write_bytes(raw)
                    assert digest(backup / p.name) == summary["original_sha256"][str(p)]
                (backup / "block-journal.json.gz").write_bytes(
                    gzip.compress(json.dumps(journal, ensure_ascii=False).encode("utf-8"))
                )
                (backup / "props-log.json").write_text(
                    json.dumps(plan.prop_log, indent=2, ensure_ascii=False), encoding="utf-8"
                )
                report_path = backup / "report.json"
                report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")

                replaced = []
                try:
                    for p in originals:
                        fd, tmp_name = tempfile.mkstemp(prefix=".w4a-", suffix=".tmp", dir=p.parent)
                        try:
                            with os.fdopen(fd, "wb") as stream:
                                stream.write((stage / p.name).read_bytes())
                                stream.flush()
                                os.fsync(stream.fileno())
                            assert digest(Path(tmp_name)) == summary["final_sha256"][str(p)]
                            os.replace(tmp_name, p)
                            replaced.append(p)
                        finally:
                            if Path(tmp_name).exists():
                                Path(tmp_name).unlink()

                    actual = WorldView(WORLD)
                    for p, b in plan.edits.items():
                        assert actual.block(p) == b, f"Post-write block mismatch at {p}"
                        assert actual.entities.get(p) == plan.bes.get(p), f"Post-write BE mismatch at {p}"
                    for raw in paths:
                        data = Path(raw).read_bytes()
                        for key, allowed in changes.items():
                            if view.originals[key][0] == raw:
                                verify_changed(
                                    view.roots[key],
                                    read_nbt(terrain.read_chunk_from_region(data, *key)[0])[1],
                                    key,
                                    allowed,
                                    plan.edits,
                                    plan.bes,
                                )
                    final_hashes = world_hashes(WORLD)
                    changed_rel = {str(p.relative_to(WORLD)) for p in originals}
                    assert final_hashes.keys() == original_hashes.keys()
                    assert all(final_hashes[k] == v for k, v in original_hashes.items() if k not in changed_rel)
                    if template_hashes is not None:
                        assert template_hashes == world_hashes(TEMPLATE), "Protected template changed!"
                    summary.update(applied=True, template_unchanged=True)
                    report_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
                except BaseException:
                    for p in reversed(replaced):
                        shutil.copyfile(backup / p.name, p)
                    raise
                print("APPLIED_AND_VERIFIED")
                print(json.dumps(summary, ensure_ascii=False, indent=2))
                return summary
        finally:
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--apply", action="store_true")
    run(apply=ap.parse_args().apply)
