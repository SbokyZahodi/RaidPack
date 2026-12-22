#!/usr/bin/env python3
"""Offline crisp tactical aerial orthophoto generator for Project Y's native PDA map.

Reads saves/projecty-world directly (read-only), samples real photographic
STALKER_X256_PACK + RaidPack + ZCraft + mod + vanilla textures in continuous
world-space tiling at high resolution (4 px/block by default, zero soapy blur),
computes crisp directional cast shadows, detailed terrain relief, sharp
architectural edge occlusion, natural conifer foliage grain, water depth,
late-autumn Zone color grading, and a clean smooth raid-perimeter contour with
tight dark outer defocus fading seamlessly into the PDA grid.

Examples:
  py -3 _dev/tools/build_pda_map.py --sectors agroprom --preview-dir <dir>
  py -3 _dev/tools/build_pda_map.py --sectors agroprom,svalka --export
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import io
import json
import math
import struct
import subprocess
import sys
import time
import zipfile
import zlib
from collections import Counter
from pathlib import Path
from typing import Any

import cv2
import numpy as np
from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
MAP_STUDIO = REPO_ROOT / "_dev" / "tools" / "map-studio"
if str(MAP_STUDIO) not in sys.path:
    sys.path.insert(0, str(MAP_STUDIO))

import scene_assets as sa  # noqa: E402

ZONES_PATH = REPO_ROOT / "maps" / "stalwar-1.20.1" / "zones" / "raidpack_zones.json"
DEFAULT_EXPORT_RESOURCES = (
    REPO_ROOT / "mods" / "01-raidpack-core" / "src" / "main" / "resources" / "assets" / "raidpack"
)
DEFAULT_SECTORS = ("agroprom", "svalka")
RENDER_PIPELINE_VERSION = 1

# Raid sector catalog: no building/POI text labels by design — players learn landmarks on their own.
SECTOR_SPECS: dict[str, dict[str, Any]] = {
    "agroprom": {
        "boundary_id": "raid_boundary",
        "dimension": "minecraft:overworld",
        "name": "Агропром",
    },
    "svalka": {
        "boundary_id": "svalka_boundary",
        "dimension": "minecraft:overworld",
        "name": "Свалка",
    },
    "kishka": {
        "boundary_id": "kishka_boundary",
        "dimension": "minecraft:overworld",
        "name": "Кишка зоны",
    },
    "cordon": {
        "boundary_id": "cordon_boundary",
        "dimension": "minecraft:overworld",
        "name": "Кордон",
    },
    "dark_valley": {
        "boundary_id": "dark_valley_boundary",
        "dimension": "minecraft:overworld",
        "name": "Тёмная долина",
    },
}

SKIP_BLOCKS = frozenset({
    "minecraft:air",
    "minecraft:cave_air",
    "minecraft:void_air",
    "minecraft:barrier",
    "minecraft:light",
    "minecraft:structure_void",
    "zcraft_decorations:collision_proxy",
    "raidpack:bunker_cable",
    "minecraft:tripwire",
    "minecraft:string",
    "minecraft:torch",
    "minecraft:wall_torch",
    "minecraft:redstone_wire",
    "minecraft:glass_pane",
})

GROUND_DECOR_BLOCKS = frozenset({
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:dandelion",
    "minecraft:poppy",
    "minecraft:blue_orchid",
    "minecraft:allium",
    "minecraft:azure_bluet",
    "minecraft:oxeye_daisy",
    "minecraft:cornflower",
    "minecraft:lily_of_the_valley",
    "minecraft:brown_mushroom",
    "minecraft:red_mushroom",
    "minecraft:sweet_berry_bush",
    "minecraft:snow",
    "minecraft:moss_carpet",
    "minecraft:rail",
    "minecraft:powered_rail",
    "minecraft:detector_rail",
    "minecraft:activator_rail",
    "minecraft:vine",
    "minecraft:cobweb",
})

WATER_BLOCKS = frozenset({
    "minecraft:water",
    "minecraft:kelp",
    "minecraft:kelp_plant",
    "minecraft:seagrass",
    "minecraft:tall_seagrass",
    "minecraft:lily_pad",
})

NATURAL_GROUND_KEYWORDS = (
    "grass_block", "dirt", "podzol", "mycelium", "mud", "clay", "sand",
    "gravel", "moss_block", "rooted_dirt", "farmland", "dirt_path",
    "stone", "andesite", "diorite", "granite", "deepslate", "tuff",
    "cobblestone", "mossy_cobblestone", "bedrock",
)

# ---------------------------------------------------------------------------
# Fast minimal binary NBT reader (only parses sections + block_entities)
# ---------------------------------------------------------------------------

_FMT_BYTE = struct.Struct(">b")
_FMT_SHORT = struct.Struct(">h")
_FMT_USHORT = struct.Struct(">H")
_FMT_INT = struct.Struct(">i")
_FMT_LONG = struct.Struct(">q")
_FMT_FLOAT = struct.Struct(">f")
_FMT_DOUBLE = struct.Struct(">d")


def _skip_tag(buf: memoryview, pos: int, tag_type: int) -> int:
    if tag_type == 1:
        return pos + 1
    if tag_type == 2:
        return pos + 2
    if tag_type == 3 or tag_type == 5:
        return pos + 4
    if tag_type == 4 or tag_type == 6:
        return pos + 8
    if tag_type == 7:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        return pos + 4 + n
    if tag_type == 8:
        n = _FMT_USHORT.unpack_from(buf, pos)[0]
        return pos + 2 + n
    if tag_type == 9:
        elem_type = buf[pos]
        n = _FMT_INT.unpack_from(buf, pos + 1)[0]
        pos += 5
        if elem_type == 1:
            return pos + n
        if elem_type == 2:
            return pos + n * 2
        if elem_type in (3, 5):
            return pos + n * 4
        if elem_type in (4, 6):
            return pos + n * 8
        for _ in range(n):
            pos = _skip_tag(buf, pos, elem_type)
        return pos
    if tag_type == 10:
        while True:
            sub = buf[pos]
            pos += 1
            if sub == 0:
                return pos
            nlen = _FMT_USHORT.unpack_from(buf, pos)[0]
            pos = _skip_tag(buf, pos + 2 + nlen, sub)
    if tag_type == 11:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        return pos + 4 + n * 4
    if tag_type == 12:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        return pos + 4 + n * 8
    raise ValueError(f"Unknown NBT tag {tag_type}")


def _read_tag(buf: memoryview, pos: int, tag_type: int) -> tuple[Any, int]:
    if tag_type == 1:
        return _FMT_BYTE.unpack_from(buf, pos)[0], pos + 1
    if tag_type == 2:
        return _FMT_SHORT.unpack_from(buf, pos)[0], pos + 2
    if tag_type == 3:
        return _FMT_INT.unpack_from(buf, pos)[0], pos + 4
    if tag_type == 4:
        return _FMT_LONG.unpack_from(buf, pos)[0], pos + 8
    if tag_type == 5:
        return _FMT_FLOAT.unpack_from(buf, pos)[0], pos + 4
    if tag_type == 6:
        return _FMT_DOUBLE.unpack_from(buf, pos)[0], pos + 8
    if tag_type == 7:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        return bytes(buf[pos + 4 : pos + 4 + n]), pos + 4 + n
    if tag_type == 8:
        n = _FMT_USHORT.unpack_from(buf, pos)[0]
        return bytes(buf[pos + 2 : pos + 2 + n]).decode("utf-8", errors="replace"), pos + 2 + n
    if tag_type == 9:
        elem_type = buf[pos]
        n = _FMT_INT.unpack_from(buf, pos + 1)[0]
        pos += 5
        if n <= 0:
            return [], pos
        out = []
        for _ in range(n):
            val, pos = _read_tag(buf, pos, elem_type)
            out.append(val)
        return out, pos
    if tag_type == 10:
        d: dict[str, Any] = {}
        while True:
            sub = buf[pos]
            pos += 1
            if sub == 0:
                return d, pos
            nlen = _FMT_USHORT.unpack_from(buf, pos)[0]
            name = bytes(buf[pos + 2 : pos + 2 + nlen]).decode("utf-8", errors="replace")
            val, pos = _read_tag(buf, pos + 2 + nlen, sub)
            d[name] = val
    if tag_type == 11:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        arr = np.frombuffer(buf, dtype=">i4", count=n, offset=pos + 4)
        return arr, pos + 4 + n * 4
    if tag_type == 12:
        n = _FMT_INT.unpack_from(buf, pos)[0]
        arr = np.frombuffer(buf, dtype=">u8", count=n, offset=pos + 4)
        return arr, pos + 4 + n * 8
    raise ValueError(f"Unknown NBT tag {tag_type}")


def parse_chunk_fast(raw_nbt: bytes) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    buf = memoryview(raw_nbt)
    if len(buf) < 4 or buf[0] != 10:
        return [], []
    root_name_len = _FMT_USHORT.unpack_from(buf, 1)[0]
    pos = 3 + root_name_len
    sections: list[dict[str, Any]] = []
    block_entities: list[dict[str, Any]] = []
    while pos < len(buf):
        tag_type = buf[pos]
        pos += 1
        if tag_type == 0:
            break
        nlen = _FMT_USHORT.unpack_from(buf, pos)[0]
        name_bytes = buf[pos + 2 : pos + 2 + nlen]
        pos += 2 + nlen
        if name_bytes == b"sections":
            sections, pos = _read_tag(buf, pos, tag_type)
        elif name_bytes == b"block_entities":
            block_entities, pos = _read_tag(buf, pos, tag_type)
        else:
            pos = _skip_tag(buf, pos, tag_type)
    return sections, block_entities


def unpack_section_indices(data_u64: np.ndarray, palette_len: int) -> np.ndarray:
    bits = max(4, (palette_len - 1).bit_length()) if palette_len > 1 else 4
    per_long = 64 // bits
    mask = np.uint64((1 << bits) - 1)
    longs = np.asarray(data_u64, dtype=np.uint64)
    shifts = np.arange(per_long, dtype=np.uint64) * np.uint64(bits)
    unpacked = ((longs[:, None] >> shifts[None, :]) & mask).ravel()
    if unpacked.size < 4096:
        padded = np.zeros(4096, dtype=np.uint16)
        padded[: unpacked.size] = unpacked
        return padded.reshape(16, 16, 16)
    return unpacked[:4096].astype(np.uint16, copy=False).reshape(16, 16, 16)


# ---------------------------------------------------------------------------
# Block classification & continuous world-space photographic texture sampler
# ---------------------------------------------------------------------------

def is_foliage_block(name: str) -> bool:
    p = name.split(":", 1)[-1]
    return "leaves" in p or p in ("azalea", "flowering_azalea", "mangrove_roots")


def is_tree_wood(name: str) -> bool:
    p = name.split(":", 1)[-1]
    return p.endswith("_log") or p.endswith("_wood")


def is_water_block(name: str) -> bool:
    return name in WATER_BLOCKS or "water" in name.split(":", 1)[-1]


def is_natural_block(name: str) -> bool:
    if is_foliage_block(name) or is_tree_wood(name) or is_water_block(name):
        return True
    p = name.split(":", 1)[-1]
    return any(k == p or p.startswith(k) for k in NATURAL_GROUND_KEYWORDS)


# Target late-autumn overcast RGB anchors (preserving full internal texture grain!).
LATE_AUTUMN_TARGETS: dict[str, tuple[float, float, float]] = {
    "grass_block_top": (78.0, 82.0, 52.0),
    "grass": (76.0, 80.0, 50.0),
    "fern": (70.0, 76.0, 48.0),
    "moss_block": (66.0, 72.0, 46.0),
    "oak_leaves": (54.0, 64.0, 38.0),
    "birch_leaves": (72.0, 70.0, 42.0),
    "spruce_leaves": (44.0, 54.0, 35.0),
    "dark_oak_leaves": (46.0, 56.0, 34.0),
    "jungle_leaves": (52.0, 62.0, 37.0),
    "acacia_leaves": (64.0, 66.0, 40.0),
    "mangrove_leaves": (50.0, 59.0, 36.0),
    "vine": (52.0, 60.0, 37.0),
    "water_still": (42.0, 54.0, 50.0),
    "water_flow": (42.0, 54.0, 50.0),
    "lily_pad": (54.0, 62.0, 40.0),
    "spruce_log_top": (62.0, 54.0, 44.0),
    "spruce_log": (58.0, 50.0, 41.0),
}


class WorldTextureBank:
    """Loads crisp 32x32 photographic top-face tiles from STALKER_X256_PACK & mods.

    Sampling in world-space (modulo 32 px across 8x8 blocks at 4 px/block) preserves
    genuine photographic grass, gravel, concrete, rust, and pine-needle micro-detail
    instead of crushing 256x256 textures down to blurry 2x2 solid averages.
    """

    def __init__(self, tex_tile: int = 32) -> None:
        self.tex_tile = tex_tile
        self.assets = sa.AssetLibrary(tex_res=32)
        self.extra_jars: list[tuple[zipfile.ZipFile, set[str]]] = []
        mods_dir = sa.INSTANCE / "mods"
        if mods_dir.is_dir():
            for jar in sorted(mods_dir.glob("*.jar")):
                if jar.name.lower().startswith("zcraft_decorations"):
                    continue
                try:
                    zf = zipfile.ZipFile(jar, "r")
                    names = {n for n in zf.namelist() if n.startswith("assets/")}
                    if names:
                        self.extra_jars.append((zf, names))
                    else:
                        zf.close()
                except Exception:
                    pass
        self._cache: dict[str, np.ndarray] = {}
        self.unresolved: set[str] = set()

    def close(self) -> None:
        self.assets.close()
        for zf, _ in self.extra_jars:
            try:
                zf.close()
            except Exception:
                pass

    def _read_extra_texture(self, tex_id: str) -> bytes | None:
        if ":" in tex_id:
            ns, key = tex_id.split(":", 1)
        else:
            ns, key = "minecraft", tex_id
        full = f"assets/{ns}/textures/{key}.png"
        for zf, names in self.extra_jars:
            if full in names:
                return zf.read(full)
        return None

    def _load_tex_tile(self, tex_id: str) -> np.ndarray | None:
        raw, _ = self.assets._read_texture_bytes(tex_id)
        if raw is None:
            raw = self._read_extra_texture(tex_id)
        if raw is None:
            return None
        im = Image.open(io.BytesIO(raw)).convert("RGBA")
        w, h = im.size
        if h > w and (h % w == 0 or w <= 256):
            im = im.crop((0, 0, w, w))
        arr = np.asarray(im, dtype=np.float32)
        alpha = arr[:, :, 3:4] / 255.0
        mask = arr[:, :, 3] > 24
        if np.any(mask) and np.mean(mask) < 0.92:
            # Fill transparent cutout gaps in leaves with deep shadow-pine tone so needles pop crisply!
            mean_rgb = np.mean(arr[:, :, :3][mask], axis=0) * 0.58
            arr[:, :, :3] = arr[:, :, :3] * alpha + mean_rgb[None, None, :] * (1.0 - alpha)
        rgb_img = Image.fromarray(np.clip(arr[:, :, :3], 0, 255).astype(np.uint8))
        # Lanczos preserves crisp photographic grain when scaling 256x256 -> 32x32
        filt = Image.Resampling.NEAREST if w <= 16 else Image.Resampling.LANCZOS
        patch = np.asarray(rgb_img.resize((self.tex_tile, self.tex_tile), filt), dtype=np.float32)

        stem = Path(tex_id.split(":", 1)[-1]).stem
        if stem in LATE_AUTUMN_TARGETS:
            target = np.array(LATE_AUTUMN_TARGETS[stem], dtype=np.float32)
            lum = np.mean(patch, axis=2, keepdims=True)
            mean_lum = max(float(np.mean(lum)), 10.0)
            # Keep strong crisp micro-contrast from the real photographic texture!
            rel_detail = np.clip(1.0 + (lum / mean_lum - 1.0) * 1.35, 0.48, 1.58)
            anchored = target[None, None, :] * rel_detail
            if stem == "moss_block":
                patch = anchored * 0.85 + patch * 0.15
            elif "leaves" in stem or stem == "grass_block_top" or "spruce_log" in stem:
                patch = anchored * 0.88 + patch * 0.12
            else:
                patch = anchored * 0.78 + patch * 0.22
        return np.clip(patch, 0, 255).astype(np.uint8)

    def _candidate_textures(self, block_name: str) -> list[str]:
        ns, path = block_name.split(":", 1) if ":" in block_name else ("minecraft", block_name)
        cands: list[str] = []
        try:
            quads = self.assets.block_quads(block_name, {}, None)
            up_tex = [q["tex"] for q in quads if q.get("normal") == (0.0, 1.0, 0.0) and q.get("tex")]
            if up_tex:
                cands.append(up_tex[0])
            elif quads:
                cands.append(quads[0]["tex"])
        except Exception:
            pass
        base = path
        for suffix in ("_stairs", "_slab", "_wall", "_fence_gate", "_fence", "_button", "_pressure_plate"):
            if base.endswith(suffix):
                base = base[: -len(suffix)]
                break
        if base.endswith("_wood"):
            base = base[:-5] + "_log"
        if base in ("brick", "stone_brick", "mud_brick", "mossy_stone_brick", "deepslate_brick", "deepslate_tile", "nether_brick"):
            base = base + "s"
        if path == "petrified_oak_slab":
            base = "oak_planks"
        elif path.startswith("quartz"):
            base = "quartz_block"
        elif path == "agroprom_storage_tank_part":
            cands.insert(0, "raidpack:block/agroprom_storage_tank")
        cands.extend([
            f"{ns}:block/{path}_top",
            f"{ns}:block/{path}",
            f"{ns}:block/{base}_top",
            f"{ns}:block/{base}",
            f"{ns}:block/{base}_planks",
        ])
        if path == "grass_block":
            cands.insert(0, "minecraft:block/grass_block_top")
        elif path == "dirt_path":
            cands.insert(0, "minecraft:block/dirt_path_top")
        elif path == "podzol":
            cands.insert(0, "minecraft:block/podzol_top")
        elif path == "mycelium":
            cands.insert(0, "minecraft:block/mycelium_top")
        elif path == "water":
            cands.insert(0, "minecraft:block/water_still")
        return cands

    def tile(self, block_name: str) -> np.ndarray:
        hit = self._cache.get(block_name)
        if hit is not None:
            return hit
        for tex_id in self._candidate_textures(block_name):
            p = self._load_tex_tile(tex_id)
            if p is not None:
                self._cache[block_name] = p
                return p
        self.unresolved.add(block_name)
        lo = block_name.lower()
        if "leaf" in lo or "leaves" in lo or "pine" in lo or "spruce" in lo:
            col = (50, 60, 38)
        elif "wood" in lo or "log" in lo or "plank" in lo or "crate" in lo or "box" in lo:
            col = (84, 72, 56)
        elif "metal" in lo or "iron" in lo or "steel" in lo or "rust" in lo or "tank" in lo or "pipe" in lo:
            col = (98, 96, 92)
        elif "asphalt" in lo or "road" in lo or "tar" in lo:
            col = (84, 86, 84)
        elif "concrete" in lo or "roof" in lo or "slab" in lo or "brick" in lo or "wall" in lo:
            col = (114, 112, 106)
        elif "grass" in lo or "moss" in lo:
            col = (72, 76, 50)
        elif "dirt" in lo or "mud" in lo or "soil" in lo:
            col = (76, 68, 54)
        elif "water" in lo:
            col = (44, 58, 56)
        else:
            col = (94, 94, 90)
        arr = np.full((self.tex_tile, self.tex_tile, 3), col, dtype=np.uint8)
        self._cache[block_name] = arr
        return arr


# ---------------------------------------------------------------------------
# Polygon smoothing & world scanning
# ---------------------------------------------------------------------------

def chaikin_closed(pts: list[tuple[float, float]], iterations: int = 3) -> list[tuple[float, float]]:
    cur = list(pts)
    for _ in range(iterations):
        nxt: list[tuple[float, float]] = []
        n = len(cur)
        for i in range(n):
            x0, z0 = cur[i]
            x1, z1 = cur[(i + 1) % n]
            nxt.append((0.75 * x0 + 0.25 * x1, 0.75 * z0 + 0.25 * z1))
            nxt.append((0.25 * x0 + 0.75 * x1, 0.25 * z0 + 0.75 * z1))
        cur = nxt
    return cur


def load_boundary_polygon(zones_path: Path, boundary_id: str) -> list[tuple[float, float]]:
    data = json.loads(zones_path.read_text(encoding="utf-8"))
    for obj in data.get("objects", []):
        if obj.get("id") == boundary_id:
            pts = obj.get("points", [])
            if pts:
                return [(float(p["x"]), float(p["z"])) for p in pts]
            mn, mx = obj["min"], obj["max"]
            return [
                (float(mn["x"]), float(mn["z"])),
                (float(mx["x"]), float(mn["z"])),
                (float(mx["x"]), float(mx["z"])),
                (float(mn["x"]), float(mx["z"])),
            ]
    raise SystemExit(f"Boundary '{boundary_id}' not found in {zones_path}")


def scan_world_surface(
    world_dir: Path,
    min_x: int,
    max_x: int,
    min_z: int,
    max_z: int,
) -> dict[str, Any]:
    w = max_x - min_x + 1
    h = max_z - min_z + 1

    top_id = np.zeros((h, w), dtype=np.int32)
    top_y = np.full((h, w), -64, dtype=np.int16)
    ground_id = np.zeros((h, w), dtype=np.int32)
    ground_y = np.full((h, w), -64, dtype=np.int16)
    is_foliage = np.zeros((h, w), dtype=bool)
    is_water = np.zeros((h, w), dtype=bool)
    is_manmade = np.zeros((h, w), dtype=bool)
    has_chunk = np.zeros((h, w), dtype=bool)

    name_to_id: dict[str, int] = {"minecraft:air": 0}
    id_to_name: list[str] = ["minecraft:air"]

    def intern(block_name: str) -> int:
        idx = name_to_id.get(block_name)
        if idx is None:
            idx = len(id_to_name)
            name_to_id[block_name] = idx
            id_to_name.append(block_name)
        return idx

    cmin_x, cmax_x = min_x >> 4, max_x >> 4
    cmin_z, cmax_z = min_z >> 4, max_z >> 4
    rmin_x, rmax_x = cmin_x >> 5, cmax_x >> 5
    rmin_z, rmax_z = cmin_z >> 5, cmax_z >> 5

    region_dir = world_dir / "region"
    chunks_read = 0
    t0 = time.perf_counter()

    for rz in range(rmin_z, rmax_z + 1):
        for rx in range(rmin_x, rmax_x + 1):
            mca_path = region_dir / f"r.{rx}.{rz}.mca"
            if not mca_path.is_file():
                continue
            mca = mca_path.read_bytes()
            if len(mca) < 8192:
                continue

            local_cx0 = max(0, cmin_x - (rx << 5))
            local_cx1 = min(31, cmax_x - (rx << 5))
            local_cz0 = max(0, cmin_z - (rz << 5))
            local_cz1 = min(31, cmax_z - (rz << 5))

            for lcz in range(local_cz0, local_cz1 + 1):
                for lcx in range(local_cx0, local_cx1 + 1):
                    hdr_off = 4 * (lcx + lcz * 32)
                    loc = struct.unpack_from(">I", mca, hdr_off)[0]
                    if loc == 0:
                        continue
                    sector_off = (loc >> 8) * 4096
                    if sector_off + 5 > len(mca):
                        continue
                    clen = struct.unpack_from(">I", mca, sector_off)[0]
                    ctype = mca[sector_off + 4]
                    payload = mca[sector_off + 5 : sector_off + 4 + clen]
                    if ctype == 2:
                        raw_nbt = zlib.decompress(payload)
                    elif ctype == 1:
                        raw_nbt = gzip.decompress(payload)
                    else:
                        continue

                    sections, block_entities = parse_chunk_fast(raw_nbt)
                    if not sections:
                        continue
                    chunks_read += 1

                    cx = (rx << 5) + lcx
                    cz = (rz << 5) + lcz
                    wx0 = cx << 4
                    wz0 = cz << 4

                    ix0 = max(0, min_x - wx0)
                    ix1 = min(16, max_x - wx0 + 1)
                    iz0 = max(0, min_z - wz0)
                    iz1 = min(16, max_z - wz0 + 1)
                    if ix0 >= ix1 or iz0 >= iz1:
                        continue

                    camo_map: dict[tuple[int, int, int], str] = {}
                    for be in block_entities:
                        be_id = be.get("id", "")
                        if isinstance(be_id, str) and "framedblocks:" in be_id:
                            camo = be.get("camo")
                            if isinstance(camo, dict):
                                st = camo.get("state")
                                if isinstance(st, dict) and isinstance(st.get("Name"), str):
                                    bx, by, bz = be.get("x"), be.get("y"), be.get("z")
                                    if bx is not None and by is not None and bz is not None:
                                        camo_map[(int(bx) & 15, int(by), int(bz) & 15)] = st["Name"]

                    sec_list = []
                    for sec in sections:
                        bs = sec.get("block_states")
                        if not isinstance(bs, dict):
                            continue
                        pal = bs.get("palette")
                        if not pal:
                            continue
                        sy = int(sec.get("Y", 0))
                        sec_list.append((sy, pal, bs.get("data")))
                    sec_list.sort(key=lambda t: t[0], reverse=True)

                    c_top_id = np.zeros((16, 16), dtype=np.int32)
                    c_top_y = np.full((16, 16), -64, dtype=np.int16)
                    c_gnd_id = np.zeros((16, 16), dtype=np.int32)
                    c_gnd_y = np.full((16, 16), -64, dtype=np.int16)
                    c_fol = np.zeros((16, 16), dtype=bool)
                    c_wat = np.zeros((16, 16), dtype=bool)
                    c_man = np.zeros((16, 16), dtype=bool)
                    need_top = np.ones((16, 16), dtype=bool)
                    need_gnd = np.ones((16, 16), dtype=bool)

                    for sy, pal, data in sec_list:
                        if not np.any(need_gnd):
                            break
                        pal_names = [p.get("Name", "minecraft:air") if isinstance(p, dict) else "minecraft:air" for p in pal]
                        pal_visible = np.array(
                            [n not in SKIP_BLOCKS and n not in GROUND_DECOR_BLOCKS for n in pal_names],
                            dtype=bool,
                        )
                        if not np.any(pal_visible):
                            continue

                        pal_gnd = np.array(
                            [
                                vis and not is_foliage_block(n) and not is_tree_wood(n) and not is_water_block(n)
                                for n, vis in zip(pal_names, pal_visible)
                            ],
                            dtype=bool,
                        )
                        pal_ids = np.array([intern(n) for n in pal_names], dtype=np.int32)
                        pal_fol = np.array([is_foliage_block(n) for n in pal_names], dtype=bool)
                        pal_wat = np.array([is_water_block(n) for n in pal_names], dtype=bool)
                        pal_man = np.array([vis and not is_natural_block(n) for n, vis in zip(pal_names, pal_visible)], dtype=bool)
                        pal_framed = np.array([n.startswith("framedblocks:") for n in pal_names], dtype=bool)

                        if data is None or len(pal) == 1:
                            if pal_visible[0]:
                                y_top = sy * 16 + 15
                                if np.any(need_top):
                                    c_top_id[need_top] = pal_ids[0]
                                    c_top_y[need_top] = y_top
                                    c_fol[need_top] = pal_fol[0]
                                    c_wat[need_top] = pal_wat[0]
                                    c_man[need_top] = pal_man[0]
                                    need_top[:] = False
                                if pal_gnd[0] and np.any(need_gnd):
                                    c_gnd_id[need_gnd] = pal_ids[0]
                                    c_gnd_y[need_gnd] = y_top
                                    need_gnd[:] = False
                            continue

                        grid = unpack_section_indices(data, len(pal))
                        if grid.max() >= len(pal):
                            grid = np.minimum(grid, len(pal) - 1)

                        for ly in range(15, -1, -1):
                            if not np.any(need_gnd):
                                break
                            sl = grid[ly]
                            vis_mask = pal_visible[sl]
                            if not np.any(vis_mask):
                                continue
                            wy = sy * 16 + ly

                            hit_top = need_top & vis_mask
                            if np.any(hit_top):
                                idx_hit = sl[hit_top]
                                c_top_id[hit_top] = pal_ids[idx_hit]
                                c_top_y[hit_top] = wy
                                c_fol[hit_top] = pal_fol[idx_hit]
                                c_wat[hit_top] = pal_wat[idx_hit]
                                c_man[hit_top] = pal_man[idx_hit]
                                if camo_map and np.any(pal_framed[idx_hit]):
                                    ys_z, xs_x = np.where(hit_top & pal_framed[sl])
                                    for lz_i, lx_i in zip(ys_z.tolist(), xs_x.tolist()):
                                        cn = camo_map.get((lx_i, wy, lz_i))
                                        if cn:
                                            c_top_id[lz_i, lx_i] = intern(cn)
                                            c_fol[lz_i, lx_i] = is_foliage_block(cn)
                                            c_wat[lz_i, lx_i] = is_water_block(cn)
                                            c_man[lz_i, lx_i] = not is_natural_block(cn)
                                need_top[hit_top] = False

                            hit_gnd = need_gnd & pal_gnd[sl]
                            if np.any(hit_gnd):
                                idx_g = sl[hit_gnd]
                                c_gnd_id[hit_gnd] = pal_ids[idx_g]
                                c_gnd_y[hit_gnd] = wy
                                if camo_map and np.any(pal_framed[idx_g]):
                                    ys_z, xs_x = np.where(hit_gnd & pal_framed[sl])
                                    for lz_i, lx_i in zip(ys_z.tolist(), xs_x.tolist()):
                                        cn = camo_map.get((lx_i, wy, lz_i))
                                        if cn:
                                            c_gnd_id[lz_i, lx_i] = intern(cn)
                                need_gnd[hit_gnd] = False

                    fallback = need_gnd & (~need_top)
                    if np.any(fallback):
                        c_gnd_id[fallback] = c_top_id[fallback]
                        c_gnd_y[fallback] = c_top_y[fallback]

                    gx0 = wx0 + ix0 - min_x
                    gx1 = wx0 + ix1 - min_x
                    gz0 = wz0 + iz0 - min_z
                    gz1 = wz0 + iz1 - min_z

                    top_id[gz0:gz1, gx0:gx1] = c_top_id[iz0:iz1, ix0:ix1]
                    top_y[gz0:gz1, gx0:gx1] = c_top_y[iz0:iz1, ix0:ix1]
                    ground_id[gz0:gz1, gx0:gx1] = c_gnd_id[iz0:iz1, ix0:ix1]
                    ground_y[gz0:gz1, gx0:gx1] = c_gnd_y[iz0:iz1, ix0:ix1]
                    is_foliage[gz0:gz1, gx0:gx1] = c_fol[iz0:iz1, ix0:ix1]
                    is_water[gz0:gz1, gx0:gx1] = c_wat[iz0:iz1, ix0:ix1]
                    is_manmade[gz0:gz1, gx0:gx1] = c_man[iz0:iz1, ix0:ix1]
                    has_chunk[gz0:gz1, gx0:gx1] = ~need_top[iz0:iz1, ix0:ix1]

    elapsed = time.perf_counter() - t0
    print(f"Scanned {chunks_read} chunks ({w}x{h} blocks, {len(id_to_name)} unique blocks) in {elapsed:.2f}s")
    return {
        "top_id": top_id,
        "top_y": top_y,
        "ground_id": ground_id,
        "ground_y": ground_y,
        "is_foliage": is_foliage,
        "is_water": is_water,
        "is_manmade": is_manmade,
        "has_chunk": has_chunk,
        "id_to_name": id_to_name,
        "min_x": min_x,
        "max_x": max_x,
        "min_z": min_z,
        "max_z": max_z,
    }


# ---------------------------------------------------------------------------
# Crisp 4 px/block World-Mapped Aerial Orthophoto Shader
# ---------------------------------------------------------------------------

def compute_cast_shadow(
    top_y: np.ndarray,
    sun_dx: float = -1.0,
    sun_dz: float = -0.85,
    tan_alt: float = 1.65,
    max_steps: int = 14,
) -> np.ndarray:
    """Crisp directional cast shadow mask (0.0 = shadowed, 1.0 = lit)."""
    h, w = top_y.shape
    y = top_y.astype(np.float32)
    shadow = np.zeros((h, w), dtype=np.float32)
    step_len = math.hypot(sun_dx, sun_dz)
    for step in range(1, max_steps + 1):
        ox = int(round(sun_dx * step))
        oz = int(round(sun_dz * step))
        dist = step * step_len
        min_blocker_h = dist * tan_alt
        src_z0 = max(0, -oz)
        src_z1 = h - max(0, oz)
        dst_z0 = max(0, oz)
        dst_z1 = h - max(0, -oz)
        src_x0 = max(0, -ox)
        src_x1 = w - max(0, ox)
        dst_x0 = max(0, ox)
        dst_x1 = w - max(0, -ox)
        if src_z1 <= src_z0 or src_x1 <= src_x0:
            continue
        diff = y[src_z0:src_z1, src_x0:src_x1] - y[dst_z0:dst_z1, dst_x0:dst_x1] - min_blocker_h
        s = np.clip(diff / 1.8, 0.0, 1.0) * (1.0 - 0.55 * (step / max_steps))
        shadow[dst_z0:dst_z1, dst_x0:dst_x1] = np.maximum(shadow[dst_z0:dst_z1, dst_x0:dst_x1], s)
    return 1.0 - shadow


def render_crisp_orthophoto(
    surf: dict[str, Any],
    polygon_world: list[tuple[float, float]],
    pps: int = 4,
    outer_style: str = "blur",
    contour_style: str = "amber",
) -> tuple[np.ndarray, list[tuple[float, float]]]:
    """Render razor-sharp photographic aerial orthophoto RGBA at `pps` px/block (default 4)."""
    top_id = surf["top_id"]
    top_y = surf["top_y"]
    ground_y = surf["ground_y"]
    is_foliage = surf["is_foliage"]
    is_water = surf["is_water"]
    is_manmade = surf["is_manmade"]
    has_chunk = surf["has_chunk"]
    id_to_name = surf["id_to_name"]
    min_x, min_z = surf["min_x"], surf["min_z"]
    h_blk, w_blk = top_id.shape

    if not np.all(has_chunk):
        inv = (~has_chunk).astype(np.uint8)
        _, labels = cv2.distanceTransformWithLabels(inv, cv2.DIST_L2, 5, labelType=cv2.DIST_LABEL_PIXEL)
        valid_coords = np.argwhere(has_chunk)
        if valid_coords.size > 0:
            nearest = valid_coords[labels - 1]
            nz, nx = nearest[:, :, 0], nearest[:, :, 1]
            top_id = np.where(has_chunk, top_id, top_id[nz, nx])
            top_y = np.where(has_chunk, top_y, top_y[nz, nx])
            ground_y = np.where(has_chunk, ground_y, ground_y[nz, nx])
            is_foliage = np.where(has_chunk, is_foliage, is_foliage[nz, nx])
            is_water = np.where(has_chunk, is_water, is_water[nz, nx])
            is_manmade = np.where(has_chunk, is_manmade, is_manmade[nz, nx])

    # 1. Sample real 32x32 photographic STALKER textures continuously in world-space (ZERO 2x2 crushing!)
    tex_tile = 32
    bank = WorldTextureBank(tex_tile=tex_tile)
    try:
        tex_lut = np.zeros((len(id_to_name), tex_tile, tex_tile, 3), dtype=np.uint8)
        for idx, bname in enumerate(id_to_name):
            if idx == 0:
                continue
            tex_lut[idx] = bank.tile(bname)
        if bank.unresolved:
            counts = Counter()
            for idx, bname in enumerate(id_to_name):
                if bname in bank.unresolved:
                    counts[bname] = int(np.sum(top_id == idx))
            print("Fallback-colored mod blocks (top):", counts.most_common(10))
    finally:
        bank.close()

    h_px = h_blk * pps
    w_px = w_blk * pps

    # Expand block IDs to pixel grid via repeat (fast C memory op), then index tex_lut[id, py % 32, px % 32]
    id_hi = np.repeat(np.repeat(top_id, pps, axis=0), pps, axis=1)
    # Process in horizontal strips to keep peak RAM low even at 4 px/block (~5000x5000)
    img = np.empty((h_px, w_px, 3), dtype=np.float32)
    px_mod = (np.arange(w_px, dtype=np.int32) + (min_x * pps)) % tex_tile
    py_mod_all = (np.arange(h_px, dtype=np.int32) + (min_z * pps)) % tex_tile
    strip = 512
    for y0 in range(0, h_px, strip):
        y1 = min(h_px, y0 + strip)
        img[y0:y1] = tex_lut[id_hi[y0:y1], py_mod_all[y0:y1, None], px_mod[None, :]]
    del id_hi

    def up_f(a: np.ndarray, interp: int = cv2.INTER_LINEAR) -> np.ndarray:
        return cv2.resize(a.astype(np.float32), (w_px, h_px), interpolation=interp)

    def up_b(a: np.ndarray) -> np.ndarray:
        return np.repeat(np.repeat(a, pps, axis=0), pps, axis=1)

    fol_hi = up_b(is_foliage)
    wat_hi = up_b(is_water)
    man_hi = up_b(is_manmade)

    # 2. Crisp tree crown relief & high-frequency conifer texture (NO Gaussian blur on leaves!)
    canopy_h = np.maximum(0.0, (top_y - ground_y).astype(np.float32))
    # Distance inside each tree canopy cluster -> highlights crown peaks, darkens outer rim crisply
    fol_dist = cv2.distanceTransform(is_foliage.astype(np.uint8), cv2.DIST_L2, 3)
    canopy_shape = np.clip(canopy_h / 8.0, 0.0, 1.0) * 0.55 + np.clip(fol_dist / 3.2, 0.0, 1.0) * 0.45
    # Crisp directional crown lighting (NW top bright, SE underside dark)
    canopy_elev = canopy_h + fol_dist * 0.9
    cgx = cv2.Sobel(canopy_elev, cv2.CV_32F, 1, 0, ksize=3) * 0.125
    cgz = cv2.Sobel(canopy_elev, cv2.CV_32F, 0, 1, ksize=3) * 0.125
    crown_light = np.clip(0.84 + 0.34 * canopy_shape - 0.16 * (cgx + cgz), 0.52, 1.28)
    crown_light_hi = up_f(crown_light)

    # High-frequency crisp needle cluster speckle on foliage (adds realistic drone-altitude sharpness!)
    rng = np.random.default_rng(1337)
    needle_tex = rng.normal(1.0, 0.11, size=(h_px, w_px)).astype(np.float32)
    img[fol_hi] *= crown_light_hi[fol_hi, None] * needle_tex[fol_hi, None]

    # 3. Natural ground micro-variation (NO Gaussian blur — preserve crisp STALKER grass & soil texture!)
    nat_gnd_hi = (~man_hi) & (~fol_hi) & (~wat_hi)
    macro_coarse = cv2.resize(
        rng.normal(0.0, 1.0, size=(max(8, h_blk // 16), max(8, w_blk // 16))).astype(np.float32),
        (w_px, h_px),
        interpolation=cv2.INTER_CUBIC,
    )
    macro_mid = cv2.resize(
        rng.normal(0.0, 1.0, size=(max(16, h_blk // 5), max(16, w_blk // 5))).astype(np.float32),
        (w_px, h_px),
        interpolation=cv2.INTER_CUBIC,
    )
    meadow_var = np.clip(1.0 + 0.06 * macro_coarse + 0.05 * macro_mid, 0.82, 1.18)
    warm_shift = np.clip(1.0 + 0.045 * macro_coarse, 0.91, 1.09)
    img[nat_gnd_hi, 0] *= meadow_var[nat_gnd_hi] * warm_shift[nat_gnd_hi]
    img[nat_gnd_hi, 1] *= meadow_var[nat_gnd_hi]
    img[nat_gnd_hi, 2] *= meadow_var[nat_gnd_hi] / warm_shift[nat_gnd_hi]

    # 4. Water & marsh depth shading (crisp shoreline definition!)
    if np.any(is_water):
        depth = np.maximum(1.0, (top_y - ground_y).astype(np.float32))
        depth_hi = up_f(cv2.GaussianBlur(depth * is_water.astype(np.float32), (0, 0), sigmaX=0.8))
        t_deep = np.clip((depth_hi - 0.7) / 5.0, 0.0, 1.0)
        shallow_col = np.array([58.0, 68.0, 52.0], dtype=np.float32)
        deep_col = np.array([30.0, 44.0, 44.0], dtype=np.float32)
        wat_col = shallow_col[None, None, :] * (1.0 - t_deep[:, :, None]) + deep_col[None, None, :] * t_deep[:, :, None]
        img[wat_hi] = img[wat_hi] * 0.35 + wat_col[wat_hi] * 0.65

    # 5. Detailed multi-scale terrain hillshading (crisp fine slopes + smooth macro hills)
    gy_f = ground_y.astype(np.float32)
    gy_fine = cv2.GaussianBlur(gy_f, (0, 0), sigmaX=0.9)
    gy_broad = cv2.GaussianBlur(gy_f, (0, 0), sigmaX=3.0)
    gy_mix = gy_fine * 0.55 + gy_broad * 0.45
    gx = cv2.Sobel(gy_mix, cv2.CV_32F, 1, 0, ksize=3) * 0.125
    gz = cv2.Sobel(gy_mix, cv2.CV_32F, 0, 1, ksize=3) * 0.125
    inv_len = 1.0 / np.sqrt(gx * gx + gz * gz + 1.0)
    ndotl = (-gx * (-0.58) + 1.0 * 0.70 + (-gz) * (-0.42)) * inv_len
    hillshade = np.clip(0.92 + (ndotl - 0.70) * 0.68, 0.66, 1.24)
    hillshade_hi = up_f(hillshade)

    # 6. Crisp directional cast shadows (minimal 0.35-block penumbra — ZERO smudge!)
    lit_blk = compute_cast_shadow(top_y, sun_dx=-1.0, sun_dz=-0.85, tan_alt=1.65, max_steps=14)
    lit_hi = cv2.GaussianBlur(up_f(lit_blk), (0, 0), sigmaX=0.35 * pps)

    # 7. Crisp architectural & crevice Ambient Occlusion + roof edge definition
    local_mean_y = cv2.GaussianBlur(top_y.astype(np.float32), (0, 0), sigmaX=1.6)
    occ = np.clip((local_mean_y - top_y.astype(np.float32)) / 4.5, 0.0, 1.0)
    ao_hi = up_f(1.0 - 0.32 * occ)

    # Crisp roof/wall step highlight & dark drop edge on man-made structures
    ty_f = top_y.astype(np.float32)
    step_x = np.abs(cv2.Sobel(ty_f, cv2.CV_32F, 1, 0, ksize=3)) * 0.125
    step_z = np.abs(cv2.Sobel(ty_f, cv2.CV_32F, 0, 1, ksize=3)) * 0.125
    edge_mag = np.clip((np.hypot(step_x, step_z) - 0.6) / 3.0, 0.0, 1.0)
    # Darken crisp edges right around building roofs/walls so structures pop like architectural photos!
    man_edge = edge_mag * (is_manmade | (cv2.dilate(is_manmade.astype(np.uint8), np.ones((3, 3), np.uint8)) > 0))
    edge_darken_hi = up_f(1.0 - 0.34 * man_edge)

    shadow_tint = np.array([0.58, 0.62, 0.66], dtype=np.float32)
    light_rgb = shadow_tint[None, None, :] + (1.0 - shadow_tint[None, None, :]) * lit_hi[:, :, None]
    img *= hillshade_hi[:, :, None] * ao_hi[:, :, None] * edge_darken_hi[:, :, None] * light_rgb

    # 8. Concept 3 Late-Autumn Overcast Color Grading + Crisp Unsharp Mask!
    luma = img[:, :, 0] * 0.299 + img[:, :, 1] * 0.587 + img[:, :, 2] * 0.114
    sat_factor = 0.74
    img = luma[:, :, None] + (img - luma[:, :, None]) * sat_factor
    img *= np.array([1.02, 1.01, 0.93], dtype=np.float32)[None, None, :]

    # Crisp contrast curve (keeps shadows deep & rich, highlights punchy, never muddy/flat!)
    norm = np.clip(img / 255.0, 0.0, 1.0)
    norm = np.power(norm, 1.02) * 0.88 + 0.018
    img = np.clip(norm * 255.0, 0, 255)

    # Multi-scale unsharp mask: gives razor-sharp aerial drone photo crispness!
    blur_fine = cv2.GaussianBlur(img, (0, 0), sigmaX=1.0)
    blur_local = cv2.GaussianBlur(img, (0, 0), sigmaX=2.8)
    img = img + (img - blur_fine) * 0.55 + (img - blur_local) * 0.22
    img = np.clip(img, 0, 255)

    # 9. Smooth organic raid perimeter fade (NO hard contour line by default; silky gradual outer blur!)
    smooth_poly_world = chaikin_closed(polygon_world, iterations=3)
    poly_px = np.array(
        [[(wx - min_x + 0.5) * pps, (wz - min_z + 0.5) * pps] for wx, wz in smooth_poly_world],
        dtype=np.float32,
    )
    inside_mask = np.zeros((h_px, w_px), dtype=np.uint8)
    cv2.fillPoly(inside_mask, [np.round(poly_px).astype(np.int32)], 255)

    outside_bin = (inside_mask == 0).astype(np.uint8)
    dist_out_px = cv2.distanceTransform(outside_bin, cv2.DIST_L2, 5)
    dist_out_blk = dist_out_px / float(pps)

    # Multi-stage silky gradual blur starting gently right at the boundary (0 -> 36 -> 105 blocks)
    blur_near = cv2.GaussianBlur(img, (0, 0), sigmaX=1.8 * pps)
    blur_mid = cv2.GaussianBlur(img, (0, 0), sigmaX=4.2 * pps)
    blur_far = cv2.GaussianBlur(img, (0, 0), sigmaX=8.0 * pps)

    def smoothstep(edge0: float, edge1: float, x: np.ndarray) -> np.ndarray:
        t = np.clip((x - edge0) / max(edge1 - edge0, 1e-5), 0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)

    t1 = smoothstep(0.0, 26.0, dist_out_blk)
    t2 = smoothstep(16.0, 62.0, dist_out_blk)
    t3 = smoothstep(48.0, 108.0, dist_out_blk)

    out_rgb = img * (1.0 - t1[:, :, None]) + blur_near * t1[:, :, None]
    out_rgb = out_rgb * (1.0 - t2[:, :, None]) + blur_mid * t2[:, :, None]
    out_rgb = out_rgb * (1.0 - t3[:, :, None]) + blur_far * t3[:, :, None]

    # Gradual, gentle desaturation & dimming (no sharp edge drop!)
    out_luma = out_rgb[:, :, 0] * 0.299 + out_rgb[:, :, 1] * 0.587 + out_rgb[:, :, 2] * 0.114
    t_dim = smoothstep(0.0, 48.0, dist_out_blk)
    slate_tint = np.array([11.0, 16.0, 14.0], dtype=np.float32)
    out_desat = out_luma[:, :, None] * np.array([0.84, 0.93, 0.89], dtype=np.float32)[None, None, :]
    out_rgb = out_rgb * (1.0 - 0.72 * t_dim[:, :, None]) + out_desat * (0.72 * t_dim[:, :, None])
    out_rgb = out_rgb * (1.0 - 0.56 * t_dim[:, :, None]) + slate_tint[None, None, :] * (0.56 * t_dim[:, :, None])

    if outer_style == "blur-hatch":
        yy, xx = np.mgrid[0:h_px, 0:w_px]
        stripe = (((xx + yy) % (7 * pps)) < (1.2 * pps)).astype(np.float32)
        hatch_fade = smoothstep(4.0, 18.0, dist_out_blk) * (1.0 - smoothstep(28.0, 88.0, dist_out_blk))
        hatch_col = np.array([185.0, 165.0, 128.0], dtype=np.float32)
        out_rgb = out_rgb * (1.0 - 0.09 * stripe[:, :, None] * hatch_fade[:, :, None]) + hatch_col[None, None, :] * (
            0.09 * stripe[:, :, None] * hatch_fade[:, :, None]
        )

    # Inside polygon stays 100% razor-sharp; seamless feather right across the perimeter
    final_rgb = np.where(inside_mask[:, :, None] > 0, img, out_rgb)

    # Smooth wide alpha dissolve into transparent PDA dark grid (#0B100E) over 22..118 blocks outside
    t_alpha = smoothstep(22.0, 118.0, dist_out_blk)
    alpha = (1.0 - t_alpha) * 255.0

    # Razor-sharp restrained perimeter contour line
    if contour_style != "none":
        contour_halo = np.zeros((h_px, w_px), dtype=np.float32)
        cv2.polylines(
            contour_halo,
            [np.round(poly_px).astype(np.int32)],
            isClosed=True,
            color=1.0,
            thickness=max(2, int(round(2.2 * pps))),
            lineType=cv2.LINE_AA,
        )
        contour_halo = cv2.GaussianBlur(contour_halo, (0, 0), sigmaX=0.9 * pps)
        final_rgb = final_rgb * (1.0 - 0.45 * contour_halo[:, :, None]) + np.array([10.0, 15.0, 13.0]) * (
            0.45 * contour_halo[:, :, None]
        )

        contour_line = np.zeros((h_px, w_px), dtype=np.float32)
        cv2.polylines(
            contour_line,
            [np.round(poly_px).astype(np.int32)],
            isClosed=True,
            color=1.0,
            thickness=max(1, int(round(0.85 * pps))),
            lineType=cv2.LINE_AA,
        )
        if contour_style == "rust":
            line_col = np.array([196.0, 118.0, 98.0], dtype=np.float32)
            line_alpha = 0.56
        else:
            line_col = np.array([214.0, 189.0, 140.0], dtype=np.float32)
            line_alpha = 0.54
        a_line = contour_line[:, :, None] * line_alpha
        final_rgb = final_rgb * (1.0 - a_line) + line_col[None, None, :] * a_line

    rgba = np.dstack([np.clip(final_rgb, 0, 255).astype(np.uint8), np.clip(alpha, 0, 255).astype(np.uint8)])
    return rgba, smooth_poly_world


def load_existing_manifest(res_root: Path) -> dict[str, dict[str, Any]]:
    manifest_path = res_root / "pda_map" / "index.json"
    if not manifest_path.is_file():
        return {}
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    result: dict[str, dict[str, Any]] = {}
    for entry in data.get("sectors", []):
        if isinstance(entry, dict) and isinstance(entry.get("id"), str):
            result[entry["id"]] = entry
    return result


def sector_bbox(poly: list[tuple[float, float]], pad: int) -> tuple[int, int, int, int]:
    xs = [p[0] for p in poly]
    zs = [p[1] for p in poly]
    return (
        int(math.floor(min(xs))) - pad,
        int(math.ceil(max(xs))) + pad,
        int(math.floor(min(zs))) - pad,
        int(math.ceil(max(zs))) + pad,
    )


def compute_sector_source_sha256(
    world_dir: Path,
    sid: str,
    poly: list[tuple[float, float]],
    *,
    pps: int,
    pad: int,
    outer_style: str,
    contour_style: str,
    tile_size: int = 512,
) -> str:
    """Deterministic fingerprint of world regions intersecting the sector, its boundary, and render settings."""
    min_x, max_x, min_z, max_z = sector_bbox(poly, pad)
    h = hashlib.sha256()
    header = {
        "pipeline": RENDER_PIPELINE_VERSION,
        "sector": sid,
        "pps": pps,
        "pad": pad,
        "outer_style": outer_style,
        "contour_style": contour_style,
        "tile_size": tile_size,
        "bbox": [min_x, max_x, min_z, max_z],
        "polygon": [[round(x, 3), round(z, 3)] for x, z in poly],
    }
    h.update(json.dumps(header, sort_keys=True, separators=(",", ":")).encode("utf-8"))

    cmin_x, cmax_x = min_x >> 4, max_x >> 4
    cmin_z, cmax_z = min_z >> 4, max_z >> 4
    rmin_x, rmax_x = cmin_x >> 5, cmax_x >> 5
    rmin_z, rmax_z = cmin_z >> 5, cmax_z >> 5
    region_dir = world_dir / "region"

    for rz in range(rmin_z, rmax_z + 1):
        for rx in range(rmin_x, rmax_x + 1):
            fname = f"r.{rx}.{rz}.mca"
            mca_path = region_dir / fname
            if not mca_path.is_file():
                h.update(f"\0missing:{fname}\0".encode("utf-8"))
                continue
            h.update(f"\0file:{fname}:{mca_path.stat().st_size}\0".encode("utf-8"))
            with mca_path.open("rb") as fh:
                while True:
                    chunk = fh.read(1024 * 1024)
                    if not chunk:
                        break
                    h.update(chunk)
    return h.hexdigest()


def sector_tiles_complete(res_root: Path, entry: dict[str, Any]) -> bool:
    sid = entry.get("id")
    tiles = entry.get("tiles")
    if not isinstance(sid, str) or not isinstance(tiles, list) or not tiles:
        return False
    sector_dir = res_root / "textures" / "gui" / "pda" / "map" / sid
    for pair in tiles:
        if not isinstance(pair, list) or len(pair) < 2:
            return False
        tile_path = sector_dir / f"tile_{int(pair[0])}_{int(pair[1])}.png"
        if not tile_path.is_file() or tile_path.stat().st_size <= 100:
            return False
    return True


def resolve_requested_sectors(
    raw_sectors: str,
    existing_manifest: dict[str, dict[str, Any]],
    zones_path: Path,
) -> tuple[list[str], bool]:
    """Return (sector_ids, only_changed)."""
    token = raw_sectors.strip().lower()
    if token in ("changed", "auto"):
        base = [sid for sid in existing_manifest if sid in SECTOR_SPECS] or list(DEFAULT_SECTORS)
        return base, True
    if token == "manifest":
        base = [sid for sid in existing_manifest if sid in SECTOR_SPECS] or list(DEFAULT_SECTORS)
        return base, False
    if token == "all":
        data = json.loads(zones_path.read_text(encoding="utf-8"))
        present_ids = {obj.get("id") for obj in data.get("objects", []) if isinstance(obj, dict)}
        return [sid for sid, spec in SECTOR_SPECS.items() if spec["boundary_id"] in present_ids], False
    ids = [s.strip() for s in raw_sectors.split(",") if s.strip()]
    for sid in ids:
        if sid not in SECTOR_SPECS:
            raise SystemExit(f"Unknown sector '{sid}'. Choices: {sorted(SECTOR_SPECS)} or manifest/changed/all")
    return ids, False


def export_tiles_and_manifest(
    sectors_rendered: list[dict[str, Any]],
    res_root: Path,
    tile_size: int = 512,
    *,
    replace_manifest: bool = False,
) -> None:
    map_tex_root = res_root / "textures" / "gui" / "pda" / "map"
    manifest_path = res_root / "pda_map" / "index.json"
    manifest_path.parent.mkdir(parents=True, exist_ok=True)

    existing_by_id = {} if replace_manifest else load_existing_manifest(res_root)
    updated_by_id: dict[str, dict[str, Any]] = dict(existing_by_id)
    total_bytes = 0
    total_tiles = 0

    for item in sectors_rendered:
        sid = item["id"]
        rgba: np.ndarray = item["rgba"]
        pps: int = item["pps"]
        min_x: int = item["min_x"]
        min_z: int = item["min_z"]
        h_px, w_px = rgba.shape[:2]

        sector_dir = map_tex_root / sid
        if sector_dir.exists():
            for old in sector_dir.glob("tile_*.png"):
                old.unlink()
        sector_dir.mkdir(parents=True, exist_ok=True)

        cols = math.ceil(w_px / tile_size)
        rows = math.ceil(h_px / tile_size)
        present_tiles: list[list[int]] = []

        for ty in range(rows):
            for tx in range(cols):
                x0 = tx * tile_size
                y0 = ty * tile_size
                sub = rgba[y0 : min(y0 + tile_size, h_px), x0 : min(x0 + tile_size, w_px)]
                if int(sub[:, :, 3].max()) < 4:
                    continue
                canvas = np.zeros((tile_size, tile_size, 4), dtype=np.uint8)
                canvas[: sub.shape[0], : sub.shape[1]] = sub
                out_path = sector_dir / f"tile_{tx}_{ty}.png"
                Image.fromarray(canvas, mode="RGBA").save(out_path, format="PNG", optimize=True, compress_level=9)
                total_bytes += out_path.stat().st_size
                total_tiles += 1
                present_tiles.append([tx, ty])

        spec = SECTOR_SPECS[sid]
        b_pts = item["boundary_world"]
        bxs = [p[0] for p in b_pts]
        bzs = [p[1] for p in b_pts]
        entry: dict[str, Any] = {
            "id": sid,
            "name": spec["name"],
            "dimension": spec["dimension"],
            "minX": min_x,
            "minZ": min_z,
            "widthBlocks": w_px / pps,
            "heightBlocks": h_px / pps,
            "pixelsPerBlock": pps,
            "tileSize": tile_size,
            "cols": cols,
            "rows": rows,
            "tiles": present_tiles,
            "boundaryBounds": {
                "minX": round(min(bxs), 1),
                "maxX": round(max(bxs), 1),
                "minZ": round(min(bzs), 1),
                "maxZ": round(max(bzs), 1),
            },
        }
        if item.get("source_sha256"):
            entry["sourceSha256"] = item["source_sha256"]
        updated_by_id[sid] = entry

    ordered_ids = [sid for sid in SECTOR_SPECS if sid in updated_by_id]
    for sid in updated_by_id:
        if sid not in ordered_ids:
            ordered_ids.append(sid)
    manifest_sectors = [updated_by_id[sid] for sid in ordered_ids]

    manifest = {
        "version": 1,
        "sectors": manifest_sectors,
    }
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Exported {total_tiles} tiles ({total_bytes / 1048576:.2f} MB) + manifest ({len(manifest_sectors)} sector(s)) -> {manifest_path}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Build crisp Project Y PDA aerial orthophoto tiles.")
    parser.add_argument(
        "--sectors",
        default="manifest",
        help="Sector selector: 'manifest' (default, all sectors in index.json), 'changed'/'auto' (only outdated), 'all', or comma-separated IDs (e.g. agroprom,svalka)",
    )
    parser.add_argument("--world", type=Path, default=sa.WORLD_DEFAULT, help="Path to saves/projecty-world or projecty/projecty-world")
    parser.add_argument("--zones", type=Path, default=ZONES_PATH, help="Path to raidpack_zones.json")
    parser.add_argument("--pps", type=int, default=4, help="Pixels per block (default: 4)")
    parser.add_argument("--pad", type=int, default=128, help="Outer context padding in blocks beyond boundary (default: 128)")
    parser.add_argument("--outer-style", choices=("blur", "blur-hatch"), default="blur")
    parser.add_argument("--contour-style", choices=("none", "amber", "rust"), default="none")
    parser.add_argument("--preview-dir", type=Path, default=None, help="Save composited preview PNGs here")
    parser.add_argument("--export", action="store_true", help="Export 512x512 tiles + index.json into 01-raidpack-core resources (merges with existing manifest)")
    parser.add_argument("--replace-manifest", action="store_true", help="Replace index.json with only the sectors rendered in this run instead of merging")
    parser.add_argument("--export-root", type=Path, default=DEFAULT_EXPORT_RESOURCES)
    parser.add_argument("--check", action="store_true", help="Check whether selected sectors match the world/zones fingerprint without rendering (exit 0 if up to date, 2 if stale)")
    parser.add_argument("--build-mod", action="store_true", help="After exporting updated tiles, rebuild & deploy mods via _dev/tools/agent_build.py --mod")
    args = parser.parse_args()

    existing_manifest = load_existing_manifest(args.export_root)
    candidate_ids, only_changed = resolve_requested_sectors(args.sectors, existing_manifest, args.zones)

    sector_plans: list[tuple[str, list[tuple[float, float]], str, bool]] = []
    for sid in candidate_ids:
        spec = SECTOR_SPECS[sid]
        poly = load_boundary_polygon(args.zones, spec["boundary_id"])
        src_sha = compute_sector_source_sha256(
            args.world,
            sid,
            poly,
            pps=args.pps,
            pad=args.pad,
            outer_style=args.outer_style,
            contour_style=args.contour_style,
        )
        prev = existing_manifest.get(sid)
        up_to_date = (
            prev is not None
            and prev.get("sourceSha256") == src_sha
            and sector_tiles_complete(args.export_root, prev)
        )
        sector_plans.append((sid, poly, src_sha, up_to_date))

    if args.check:
        stale = [sid for sid, _, _, ok in sector_plans if not ok]
        if stale:
            print(f"PDA map stale sectors ({len(stale)}): {', '.join(stale)}")
            raise SystemExit(2)
        print(f"PDA map up to date ({', '.join(candidate_ids)}).")
        return

    to_render = [plan for plan in sector_plans if (not only_changed or not plan[3])]
    if not to_render:
        print(f"PDA map is already up to date ({', '.join(candidate_ids)}); skipping re-render.")
        return

    rendered = []
    for sid, poly, src_sha, _ in to_render:
        spec = SECTOR_SPECS[sid]
        min_x, max_x, min_z, max_z = sector_bbox(poly, args.pad)

        print(f"\n=== Sector '{sid}' ({spec['name']}) X[{min_x}..{max_x}] Z[{min_z}..{max_z}] @ {args.pps} px/blk ===")
        surf = scan_world_surface(args.world, min_x, max_x, min_z, max_z)
        t1 = time.perf_counter()
        rgba, smooth_poly = render_crisp_orthophoto(
            surf,
            poly,
            pps=args.pps,
            outer_style=args.outer_style,
            contour_style=args.contour_style,
        )
        print(f"Rendered {rgba.shape[1]}x{rgba.shape[0]} crisp orthophoto in {time.perf_counter() - t1:.2f}s")

        if args.preview_dir is not None:
            args.preview_dir.mkdir(parents=True, exist_ok=True)
            bg = np.full((rgba.shape[0], rgba.shape[1], 3), (11, 16, 14), dtype=np.float32)
            step_px = 64 * args.pps
            bg[::step_px, :, :] = (19, 27, 23)
            bg[:, ::step_px, :] = (19, 27, 23)
            a = rgba[:, :, 3:4].astype(np.float32) / 255.0
            comp = np.clip(rgba[:, :, :3].astype(np.float32) * a + bg * (1.0 - a), 0, 255).astype(np.uint8)
            # Save scaled full overview + native 1:1 PDA-zoom crop!
            overview = Image.fromarray(comp).resize((1600, int(1600 * comp.shape[0] / comp.shape[1])), Image.Resampling.LANCZOS)
            overview.save(args.preview_dir / f"crisp_full_{sid}.png", optimize=True)
            if sid == "agroprom":
                cx = int((-5230 - min_x) * args.pps)
                cz = int((2480 - min_z) * args.pps)
                # Exact 1600x960 crop simulating PDA default/mid zoom!
                crop = comp[max(0, cz - 720) : cz + 720, max(0, cx - 1200) : cx + 1200]
                Image.fromarray(crop).resize((1600, 960), Image.Resampling.LANCZOS).save(
                    args.preview_dir / f"crisp_mid_{sid}.png", optimize=True
                )
                # Native 1:1 close-up around factory & trees
                fx = int((-5060 - min_x) * args.pps)
                fz = int((2340 - min_z) * args.pps)
                close = comp[max(0, fz - 420) : fz + 420, max(0, fx - 640) : fx + 640]
                Image.fromarray(close).save(args.preview_dir / f"crisp_1to1_{sid}.png", optimize=True)
            print(f"Saved crisp previews -> {args.preview_dir}")

        rendered.append({
            "id": sid,
            "rgba": rgba,
            "pps": args.pps,
            "min_x": min_x,
            "min_z": min_z,
            "boundary_world": smooth_poly,
            "source_sha256": src_sha,
        })

    if args.export:
        export_tiles_and_manifest(rendered, args.export_root, replace_manifest=args.replace_manifest)
        if args.build_mod:
            build_script = REPO_ROOT / "_dev" / "tools" / "agent_build.py"
            print(f"\nRebuilding and deploying mods via {build_script.name} --mod ...")
            proc = subprocess.run([sys.executable, str(build_script), "--mod"], cwd=str(REPO_ROOT))
            if proc.returncode != 0:
                raise SystemExit(proc.returncode)


if __name__ == "__main__":
    main()
