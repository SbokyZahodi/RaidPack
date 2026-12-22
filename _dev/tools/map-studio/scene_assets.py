"""Single source of truth for Project Y 3D block/prop assets, textures, and HD material rules.

Loads real Minecraft 1.20.1 blockstates/models/textures alongside:
  - STALKER_X256_PACK_1.20.1_Adapted.zip (priority HD textures)
  - Zcraft_Decorations-1.0.1.jar (3D prop models + textures)
  - mods/05-raidpack-content/src/main/resources/assets/raidpack (RaidPack custom blocks)
  - zcraft_decorations/shape_cache_v1.json.gz (exact runtime collision shapes)
  - FramedBlocks 9.4.3 exact 6-face collapsible, post, slope & camo geometry

Shared by:
  - asset_registry.py (semantic asset database + calibrated facades)
  - map_verify.py     (physics, 3D collision, topology & HD material CI gate)
  - gpu_inspector.py  (RTX 3060 Ti ModernGL headless 3D renderer)
  - arch_kit.py / layout_solver.py (unified world editor & constraint solver)
"""
from __future__ import annotations

import gzip
import io
import json
import math
import sys
import zipfile
from functools import lru_cache
from pathlib import Path
from typing import Any, Callable

import numpy as np
from PIL import Image

MAP_STUDIO = Path(__file__).resolve().parent
MAP_ADAPT = MAP_STUDIO.parent / "map-adapt"
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import AIR, DIRECTION, HORIZONTAL, INSTANCE, WorldView, unpacked_position  # noqa: E402
from nbtlib import get  # noqa: E402

REPO_ROOT = MAP_STUDIO.parents[2]
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"
STALKER_PACK_DEFAULT = REPO_ROOT / "_dev/modpack/overrides/resourcepacks/STALKER_X256_PACK_1.20.1_Adapted.zip"
ZCRAFT_JAR_DEFAULT = INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar"
SHAPE_CACHE_DEFAULT = INSTANCE / "zcraft_decorations/shape_cache_v1.json.gz"
RAIDPACK_ASSETS_DEFAULT = REPO_ROOT / "mods/05-raidpack-content/src/main/resources/assets/raidpack"
PALETTE_JSON_DEFAULT = REPO_ROOT / "_dev/docs/workflow/stalker-materials/palette.json"

# Hard policy bans (Project Y rules — never allowed in authored builds or FramedBlocks camo).
FORBIDDEN_LIGHT_BLOCKS = frozenset({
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
    "minecraft:jack_o_lantern",
    "minecraft:light",
})

FORBIDDEN_POLICY_BLOCKS = frozenset({
    "minecraft:coal_block",      # Completely transparent in STALKER_X256_PACK
    "minecraft:barrel",          # Banned by user preference (use ZCraft props)
    "minecraft:chain",           # Banned for cables (use raidpack:bunker_cable)
    "minecraft:hopper",          # 16x16 vanilla utility block
    "minecraft:blast_furnace",   # 16x16 vanilla block
    "minecraft:lightning_rod",   # 16x16 vanilla block
    "minecraft:spruce_door",     # Legacy non-STALKER door (use oak_door / iron_door / security_vault_door)
    "minecraft:birch_door",
    "minecraft:jungle_door",
    "minecraft:acacia_door",
    "minecraft:dark_oak_door",
})

# Non-solid passable blocks for physics/support/culling.
PASSABLE_BLOCKS = frozenset(AIR) | frozenset({
    "minecraft:water",
    "minecraft:lava",
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:vine",
    "minecraft:cobweb",
    "minecraft:snow",
    "minecraft:light",
    "minecraft:sugar_cane",
    "minecraft:lily_pad",
    "minecraft:seagrass",
    "minecraft:tall_seagrass",
    "minecraft:kelp",
    "minecraft:kelp_plant",
    "minecraft:fire",
    "minecraft:soul_fire",
    "minecraft:rail",
    "minecraft:powered_rail",
    "minecraft:detector_rail",
    "minecraft:activator_rail",
    "minecraft:lever",
    "minecraft:tripwire",
    "minecraft:string",
    "minecraft:stone_button",
    "minecraft:oak_button",
    "minecraft:spruce_button",
    "minecraft:polished_blackstone_button",
    "minecraft:heavy_weighted_pressure_plate",
    "minecraft:light_weighted_pressure_plate",
    "minecraft:stone_pressure_plate",
    "minecraft:oak_pressure_plate",
    "raidpack:weapon_flashlight_light",
})

# Industrial/functional vanilla blocks that are acceptable even if partly technical/non-opaque.
FUNCTIONAL_ALLOWED_VANILLA = frozenset({
    "minecraft:air",
    "minecraft:cave_air",
    "minecraft:void_air",
    "minecraft:water",
    "minecraft:ladder",
    "minecraft:iron_bars",
    "minecraft:iron_door",
    "minecraft:oak_door",
    "minecraft:iron_trapdoor",
    "minecraft:oak_trapdoor",
    "minecraft:spruce_trapdoor",
    "minecraft:dark_oak_trapdoor",
    "minecraft:glass",
    "minecraft:glass_pane",
    "minecraft:gray_stained_glass",
    "minecraft:gray_stained_glass_pane",
    "minecraft:light_gray_stained_glass",
    "minecraft:light_gray_stained_glass_pane",
    "minecraft:black_stained_glass",
    "minecraft:black_stained_glass_pane",
    "minecraft:green_stained_glass",
    "minecraft:green_stained_glass_pane",
    "minecraft:tinted_glass",
    "minecraft:lever",
    "minecraft:stone_button",
    "minecraft:heavy_weighted_pressure_plate",
    "minecraft:rail",
    "minecraft:powered_rail",
    "minecraft:detector_rail",
    "minecraft:activator_rail",
    "minecraft:cobweb",
    "minecraft:vine",
    "minecraft:grass",
    "minecraft:tall_grass",
    "minecraft:fern",
    "minecraft:large_fern",
    "minecraft:dead_bush",
    "minecraft:spruce_wood",
    "minecraft:spruce_log",
    "minecraft:spruce_leaves",
    "minecraft:oak_leaves",
    "minecraft:birch_leaves",
    "minecraft:redstone_lamp",  # Allowed ONLY when lit=false (unpowered fluorescent housing)
    "minecraft:beacon",         # Vent hatch in STALKER_X256_PACK
})

# STALKER biome tint multipliers (muted Zone foliage/grass/water)
TINTED_TEXTURE_COLORS = {
    "grass_block_top": (0.48, 0.56, 0.34),
    "grass_block_side_overlay": (0.48, 0.56, 0.34),
    "grass": (0.46, 0.54, 0.32),
    "tall_grass_top": (0.46, 0.54, 0.32),
    "tall_grass_bottom": (0.46, 0.54, 0.32),
    "fern": (0.44, 0.52, 0.31),
    "large_fern_top": (0.44, 0.52, 0.31),
    "large_fern_bottom": (0.44, 0.52, 0.31),
    "oak_leaves": (0.42, 0.51, 0.30),
    "spruce_leaves": (0.36, 0.46, 0.32),
    "birch_leaves": (0.46, 0.54, 0.33),
    "vine": (0.40, 0.48, 0.29),
    "water_still": (0.28, 0.39, 0.38),
    "water_flow": (0.28, 0.39, 0.38),
}

NORMALS = {
    "north": (0.0, 0.0, -1.0),
    "south": (0.0, 0.0, 1.0),
    "west": (-1.0, 0.0, 0.0),
    "east": (1.0, 0.0, 0.0),
    "up": (0.0, 1.0, 0.0),
    "down": (0.0, -1.0, 0.0),
}

# Light emitters rendered in GPU inspector (only legal industrial lights + legacy detection)
INDUSTRIAL_LIGHT_PROPS = {
    "deng_1": (0.94, 0.97, 1.0, 11.5),
    "deng_2": (0.94, 0.97, 1.0, 11.0),
    "deng_3": (0.94, 0.97, 1.0, 10.5),
    "sfz_taidengai": (1.0, 0.88, 0.66, 7.5),
    "sfz_jingdeng": (1.0, 0.32, 0.22, 6.5),
    "tan_zhao_deng_1": (1.0, 0.94, 0.80, 13.0),
    "operatinglamp": (0.92, 0.98, 1.0, 11.0),
    "sterilizinglamproof": (0.78, 0.90, 1.0, 10.0),
}

CARDINAL_VEC = {
    "north": (0, -1),
    "east": (1, 0),
    "south": (0, 1),
    "west": (-1, 0),
}
CARDINALS = ("north", "east", "south", "west")


def rotate_cardinal(direction: str, cw_steps: int) -> str:
    if direction not in CARDINALS:
        return direction
    return CARDINALS[(CARDINALS.index(direction) + cw_steps) % 4]


def opposite_cardinal(direction: str) -> str:
    return rotate_cardinal(direction, 2)


def find_vanilla_jar() -> Path | None:
    candidates = [
        REPO_ROOT / "_dev/tools/bluemap/.local/data/minecraft-client-1.20.1.jar",
        INSTANCE.parent.parent / "libraries/com/mojang/minecraft/1.20.1/minecraft-1.20.1-client.jar",
        Path.home() / "AppData/Roaming/PrismLauncher/libraries/com/mojang/minecraft/1.20.1/minecraft-1.20.1-client.jar",
    ]
    for c in candidates:
        if c.exists():
            return c
    return None


def _extract_props(blk: dict) -> dict[str, str]:
    raw = get(blk, "Properties", None)
    if not raw:
        return {}
    return {k: str(v[1] if isinstance(v, tuple) else v) for k, v in raw.items()}


class PlanOverlay:
    """Unified read-only world accessor over saved WorldView, uncommitted edits, or synthetic test maps."""

    def __init__(
        self,
        view: WorldView | None = None,
        edits: dict[tuple[int, int, int], dict] | None = None,
        bes: dict[tuple[int, int, int], dict] | None = None,
        default_block: dict | None = None,
    ):
        self.view = view
        self.edits = edits or {}
        self.bes = bes or {}
        self.default_block = default_block or {"Name": (8, "minecraft:air")}

    def block(self, pos: tuple[int, int, int]) -> dict:
        if pos in self.edits:
            return self.edits[pos]
        if self.view is not None:
            try:
                return self.view.block(pos)
            except Exception:
                return self.default_block
        return self.default_block

    def name(self, pos: tuple[int, int, int]) -> str:
        return get(self.block(pos), "Name", "minecraft:air")

    def props(self, pos: tuple[int, int, int]) -> dict[str, str]:
        return _extract_props(self.block(pos))

    def entity(self, pos: tuple[int, int, int]) -> dict | None:
        if pos in self.edits:
            return self.bes.get(pos)
        if pos in self.bes:
            return self.bes[pos]
        if self.view is not None:
            # Ensure chunk loaded if not already
            try:
                self.view.root(pos[0], pos[2])
            except Exception:
                pass
            return self.view.entities.get(pos)
        return None


def framed_camo_state(be: dict | None) -> tuple[str, dict[str, str]]:
    """Extract (full_block_name, props_dict) from a FramedBlocks BlockEntity camo NBT."""
    if not be:
        return "minecraft:stone_bricks", {}
    raw_camo = be.get("camo")
    if not raw_camo:
        return "minecraft:stone_bricks", {}
    inner = raw_camo[1] if isinstance(raw_camo, tuple) else raw_camo
    if not isinstance(inner, dict):
        return "minecraft:stone_bricks", {}
    st = get(inner, "state", None)
    if not isinstance(st, dict):
        return "minecraft:stone_bricks", {}
    cn = get(st, "Name", "") or "minecraft:stone_bricks"
    return cn, _extract_props(st)


def framed_collapsible_depths(be: dict | None) -> tuple[int, tuple[int, int, int, int]] | None:
    """Return (face_idx 0..5, (d0, d1, d2, d3) in 0..16) for framed_collapsible_block."""
    if not be or "offsets" not in be:
        return None
    face_i = int(get(be, "face", -1))
    if not (0 <= face_i <= 5):
        return None
    off = int(get(be, "offsets", 0))
    ds = tuple(16 - ((off >> (5 * i)) & 31) for i in range(4))
    return face_i, ds  # type: ignore[return-value]


def framed_collapsible_y_span(be: dict | None, fx: float, fz: float) -> tuple[float, float]:
    """Return local (y_min, y_max) in [0, 1] of a framed_collapsible_block at local (fx, fz)."""
    info = framed_collapsible_depths(be)
    if info is None:
        return 0.0, 1.0
    face_i, ds = info
    fx = max(0.0, min(1.0, fx))
    fz = max(0.0, min(1.0, fz))
    if face_i == 1:  # UP: (NW=0, SW=1, SE=2, NE=3) -> top at d/16
        h_n = (ds[0] * (1.0 - fx) + ds[3] * fx) / 16.0
        h_s = (ds[1] * (1.0 - fx) + ds[2] * fx) / 16.0
        return 0.0, h_n * (1.0 - fz) + h_s * fz
    if face_i == 0:  # DOWN: (SW=0, NW=1, NE=2, SE=3) -> bottom at 1 - d/16
        d_n = (ds[1] * (1.0 - fx) + ds[2] * fx) / 16.0
        d_s = (ds[0] * (1.0 - fx) + ds[3] * fx) / 16.0
        return 1.0 - (d_n * (1.0 - fz) + d_s * fz), 1.0
    # Side faces: block spans vertically where solid
    return 0.0, 1.0


def framed_collapsible_aabb(be: dict | None) -> tuple[float, float, float, float, float, float]:
    """Conservative tight AABB (x0, y0, z0, x1, y1, z1) in local [0, 1] space."""
    info = framed_collapsible_depths(be)
    if info is None:
        return (0.0, 0.0, 0.0, 1.0, 1.0, 1.0)
    face_i, ds = info
    mx = max(ds) / 16.0
    if face_i == 0:
        return (0.0, 1.0 - mx, 0.0, 1.0, 1.0, 1.0)
    if face_i == 1:
        return (0.0, 0.0, 0.0, 1.0, mx, 1.0)
    if face_i == 2:
        return (0.0, 0.0, 1.0 - mx, 1.0, 1.0, 1.0)
    if face_i == 3:
        return (0.0, 0.0, 0.0, 1.0, 1.0, mx)
    if face_i == 4:
        return (1.0 - mx, 0.0, 0.0, 1.0, 1.0, 1.0)
    return (0.0, 0.0, 0.0, mx, 1.0, 1.0)


def _rot_pt(pt: list[float] | tuple[float, ...], axis: str, angle_deg: float, origin: list[float] | tuple[float, ...], rescale: bool = False) -> list[float]:
    if abs(angle_deg) < 1e-6:
        return [float(pt[0]), float(pt[1]), float(pt[2])]
    rad = math.radians(angle_deg)
    c, s = math.cos(rad), math.sin(rad)
    ox, oy, oz = origin
    x, y, z = pt[0] - ox, pt[1] - oy, pt[2] - oz
    if axis == "x":
        nx, ny, nz = x, y * c - z * s, y * s + z * c
    elif axis == "y":
        # Minecraft JSON model Y rotation is right-handed around +Y for element rotations,
        # whereas blockstate y rotation is clockwise when viewed from +Y (passed negated).
        nx, ny, nz = x * c + z * s, y, -x * s + z * c
    else:
        nx, ny, nz = x * c - y * s, x * s + y * c, z
    if rescale and abs(angle_deg) in (22.5, 45.0):
        scale = 1.0 / math.cos(abs(rad))
        if axis == "x":
            ny *= scale
            nz *= scale
        elif axis == "y":
            nx *= scale
            nz *= scale
        else:
            nx *= scale
            ny *= scale
    return [ox + nx, oy + ny, oz + nz]


def _match_when(when: dict, props: dict[str, str]) -> bool:
    if not when:
        return True
    if "OR" in when:
        return any(_match_when(sub, props) for sub in when["OR"])
    if "AND" in when:
        return all(_match_when(sub, props) for sub in when["AND"])
    for k, expected in when.items():
        actual = str(props.get(k, "")).lower()
        choices = [c.lower() for c in str(expected).split("|")]
        if actual not in choices:
            return False
    return True


def _quad_for_box_side(x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, side: str) -> list[list[float]]:
    if side == "north":
        return [[x1, y1, z0], [x0, y1, z0], [x0, y0, z0], [x1, y0, z0]]
    if side == "south":
        return [[x0, y1, z1], [x1, y1, z1], [x1, y0, z1], [x0, y0, z1]]
    if side == "west":
        return [[x0, y1, z0], [x0, y1, z1], [x0, y0, z1], [x0, y0, z0]]
    if side == "east":
        return [[x1, y1, z1], [x1, y1, z0], [x1, y0, z0], [x1, y0, z1]]
    if side == "up":
        return [[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]]
    return [[x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0]]


def _default_uv(x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, side: str) -> list[float]:
    if side in ("north", "south"):
        return [x0, 16.0 - y1, x1, 16.0 - y0]
    if side in ("west", "east"):
        return [z0, 16.0 - y1, z1, 16.0 - y0]
    return [x0, z0, x1, z1]


def _box_quads(x0: float, y0: float, z0: float, x1: float, y1: float, z1: float, tex_fn: Callable[[str], str], skip_sides: set[str] | tuple[str, ...] = ()) -> list[tuple[np.ndarray, np.ndarray, np.ndarray, str]]:
    out = []
    uv_full = np.array([[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]], dtype=np.float32)
    for side in ("north", "south", "west", "east", "up", "down"):
        if side in skip_sides:
            continue
        pts = np.array(_quad_for_box_side(x0, y0, z0, x1, y1, z1, side), dtype=np.float32)
        n = np.array(NORMALS[side], dtype=np.float32)
        out.append((pts, uv_full, n, tex_fn(side)))
    return out


class AssetLibrary:
    """Unified resolver for Minecraft 1.20.1, STALKER_X256_PACK, ZCraft, RaidPack & FramedBlocks."""

    def __init__(
        self,
        *,
        stalker_pack: Path = STALKER_PACK_DEFAULT,
        zcraft_jar: Path = ZCRAFT_JAR_DEFAULT,
        shape_cache: Path = SHAPE_CACHE_DEFAULT,
        raidpack_assets: Path = RAIDPACK_ASSETS_DEFAULT,
        tex_res: int = 256,
    ):
        self.tex_res = tex_res
        self.stalker_zf = zipfile.ZipFile(stalker_pack) if stalker_pack.exists() else None
        self.zcraft_zf = zipfile.ZipFile(zcraft_jar) if zcraft_jar.exists() else None
        vjar = find_vanilla_jar()
        self.vanilla_zf = zipfile.ZipFile(vjar) if vjar else None
        self.raidpack_dir = raidpack_assets if raidpack_assets.exists() else None

        self._stalker_names = set(self.stalker_zf.namelist()) if self.stalker_zf else set()
        self._zcraft_names = set(self.zcraft_zf.namelist()) if self.zcraft_zf else set()
        self._vanilla_names = set(self.vanilla_zf.namelist()) if self.vanilla_zf else set()
        self._stalker_block_stems: set[str] = set()
        if self.stalker_zf:
            for n in self._stalker_names:
                if n.startswith("assets/minecraft/textures/block/") and n.endswith(".png"):
                    stem = n.split("assets/minecraft/textures/block/", 1)[1][:-4]
                    try:
                        im = Image.open(io.BytesIO(self.stalker_zf.read(n)))
                        if im.size[0] >= 64:
                            self._stalker_block_stems.add(stem)
                    except Exception:
                        pass

        if shape_cache.exists():
            self.shapes: dict[str, dict] = json.loads(gzip.decompress(shape_cache.read_bytes()))["entries"]
        else:
            self.shapes = {}

        self._hd_allowlist: dict[str, dict] | None = None

    def close(self):
        for zf in (self.stalker_zf, self.zcraft_zf, self.vanilla_zf):
            if zf is not None:
                zf.close()

    def __enter__(self) -> "AssetLibrary":
        return self

    def __exit__(self, *_args):
        self.close()

    # -------------------------------------------------------------------------
    # Raw asset reading
    # -------------------------------------------------------------------------

    def _read_json(self, ns: str, rel_path: str) -> dict | None:
        if ns in ("raidpack", "examplemod") and self.raidpack_dir is not None:
            p = self.raidpack_dir / rel_path
            if p.exists():
                return json.loads(p.read_text(encoding="utf-8"))
        full = f"assets/{ns}/{rel_path}"
        if ns == "zcraft_decorations" and self.zcraft_zf and full in self._zcraft_names:
            return json.loads(self.zcraft_zf.read(full))
        if ns == "minecraft":
            if self.stalker_zf and full in self._stalker_names:
                return json.loads(self.stalker_zf.read(full))
            if self.vanilla_zf and full in self._vanilla_names:
                return json.loads(self.vanilla_zf.read(full))
        return None

    def _read_texture_bytes(self, tex_id: str) -> tuple[bytes | None, str]:
        """Resolve 'ns:block/foo' -> (png_bytes, source_tag)."""
        if ":" in tex_id:
            ns, key = tex_id.split(":", 1)
        else:
            ns, key = "minecraft", tex_id
        rel = f"textures/{key}.png"
        full = f"assets/{ns}/{rel}"
        if ns == "minecraft":
            if self.stalker_zf and full in self._stalker_names:
                return self.stalker_zf.read(full), "stalker"
            if self.vanilla_zf and full in self._vanilla_names:
                return self.vanilla_zf.read(full), "vanilla"
        elif ns == "zcraft_decorations":
            if self.zcraft_zf and full in self._zcraft_names:
                return self.zcraft_zf.read(full), "zcraft"
        elif ns in ("raidpack", "examplemod"):
            if self.raidpack_dir is not None:
                p = self.raidpack_dir / rel
                if p.exists():
                    return p.read_bytes(), "raidpack"
        return None, "missing"

    @lru_cache(maxsize=2048)
    def texture_rgba(self, tex_id: str, res: int | None = None) -> np.ndarray:
        """Decode texture to (H, W, 4) uint8 RGBA at target resolution."""
        target = res or self.tex_res
        raw, src = self._read_texture_bytes(tex_id)
        if raw is None:
            # Deterministic neutral grey with subtle border for missing textures
            arr = np.full((target, target, 4), (118, 120, 124, 255), dtype=np.uint8)
            arr[0, :, :3] = 92
            arr[:, 0, :3] = 92
            return arr
        im = Image.open(io.BytesIO(raw)).convert("RGBA")
        w, h = im.size
        # Animated texture strip (tall vertical frames): take frame 0
        if h > w and (h % w == 0 or w <= 256):
            im = im.crop((0, 0, w, w))
        if im.size != (target, target):
            filt = Image.Resampling.NEAREST if w <= 16 else Image.Resampling.BILINEAR
            im = im.resize((target, target), filt)
        arr = np.asarray(im, dtype=np.uint8).copy()

        # Apply biome tint to grayscale vegetation/water textures from vanilla/pack
        stem = Path(tex_id.split(":", 1)[-1]).stem
        if stem in TINTED_TEXTURE_COLORS:
            # Only tint if texture is largely grayscale (vanilla tintable mask)
            rgb = arr[:, :, :3].astype(np.float32)
            sat = np.mean(np.max(rgb, axis=2) - np.min(rgb, axis=2))
            if sat < 18.0 or src == "vanilla":
                tint = np.array(TINTED_TEXTURE_COLORS[stem], dtype=np.float32)
                arr[:, :, :3] = np.clip(rgb * tint[None, None, :], 0, 255).astype(np.uint8)
        return arr

    # -------------------------------------------------------------------------
    # Minecraft JSON blockstate & model parent-chain resolution
    # -------------------------------------------------------------------------

    @lru_cache(maxsize=4096)
    def load_model(self, model_ref: str) -> dict:
        if ":" in model_ref:
            ns, key = model_ref.split(":", 1)
        else:
            ns, key = "minecraft", model_ref
        data = self._read_json(ns, f"models/{key}.json")
        if data is None and not key.startswith("block/"):
            data = self._read_json(ns, f"models/block/{key}.json")
        if data is None:
            return {"textures": {}, "elements": []}
        parent_ref = data.get("parent")
        if parent_ref and not parent_ref.startswith("builtin/"):
            parent = self.load_model(parent_ref)
            merged_tex = {**parent.get("textures", {}), **data.get("textures", {})}
            merged = {**parent, **data, "textures": merged_tex}
            if "elements" not in data and "elements" in parent:
                merged["elements"] = parent["elements"]
            return merged
        return {**data, "textures": dict(data.get("textures", {}))}

    def _resolve_tex_var(self, tex: str, tex_map: dict[str, str], default_ns: str) -> str:
        seen = set()
        cur = tex
        while cur.startswith("#"):
            key = cur[1:]
            if key in seen or key not in tex_map:
                return "minecraft:block/stone"
            seen.add(key)
            cur = tex_map[key]
        if ":" not in cur:
            cur = f"{default_ns}:{cur}"
        return cur

    @lru_cache(maxsize=4096)
    def load_blockstate(self, full_block_name: str) -> dict | None:
        if ":" in full_block_name:
            ns, key = full_block_name.split(":", 1)
        else:
            ns, key = "minecraft", full_block_name
        return self._read_json(ns, f"blockstates/{key}.json")

    def resolve_variant_models(self, full_block_name: str, props: dict[str, str]) -> list[dict]:
        """Return list of {'model': ..., 'x': ..., 'y': ..., 'uvlock': ...} dicts matching props."""
        bs = self.load_blockstate(full_block_name)
        if not bs:
            return []
        chosen: list[dict] = []
        if "variants" in bs:
            variants = bs["variants"]
            best = None
            best_score = -1
            for k, val in variants.items():
                if k == "":
                    if best is None:
                        best = val
                        best_score = 0
                    continue
                pairs = dict(part.split("=", 1) for part in k.split(",") if "=" in part)
                if all(str(props.get(pk, "")).lower() == pv.lower() for pk, pv in pairs.items()):
                    if len(pairs) > best_score:
                        best = val
                        best_score = len(pairs)
            if best is None and variants:
                # Fallback: first variant (useful when default props omitted)
                best = next(iter(variants.values()))
            if isinstance(best, list):
                best = best[0]
            if isinstance(best, dict) and "model" in best:
                chosen.append(best)
        elif "multipart" in bs:
            for part in bs["multipart"]:
                when = part.get("when")
                if when is None or _match_when(when, props):
                    ap = part.get("apply")
                    if isinstance(ap, list):
                        ap = ap[0]
                    if isinstance(ap, dict) and "model" in ap:
                        chosen.append(ap)
        return chosen

    @lru_cache(maxsize=8192)
    def _cached_model_quads(self, full_block_name: str, props_key: tuple[tuple[str, str], ...]) -> list[tuple[np.ndarray, np.ndarray, np.ndarray, str, str | None]]:
        """Build local-space quads [(pts(4,3), uv(4,2), normal(3,), tex_id, cullface)] for any JSON block."""
        ns = full_block_name.split(":", 1)[0] if ":" in full_block_name else "minecraft"
        props = dict(props_key)
        variant_specs = self.resolve_variant_models(full_block_name, props)
        quads = []
        for spec in variant_specs:
            model = self.load_model(spec["model"])
            elems = model.get("elements") or []
            tex_map = model.get("textures") or {}
            y_rot = -float(spec.get("y", 0))
            x_rot = -float(spec.get("x", 0))
            for el in elems:
                x0, y0, z0 = [float(v) for v in el["from"]]
                x1, y1, z1 = [float(v) for v in el["to"]]
                erot = el.get("rotation")
                for side, face in (el.get("faces") or {}).items():
                    if side not in NORMALS:
                        continue
                    pts = _quad_for_box_side(x0, y0, z0, x1, y1, z1, side)
                    n = list(NORMALS[side])
                    if erot:
                        ax = erot["axis"]
                        ang = float(erot["angle"])
                        orig = [float(v) for v in erot["origin"]]
                        rsc = bool(erot.get("rescale", False))
                        pts = [_rot_pt(p, ax, ang, orig, rsc) for p in pts]
                        n = _rot_pt(n, ax, ang, [0.0, 0.0, 0.0], False)
                    pts = [[c / 16.0 for c in p] for p in pts]
                    if abs(x_rot) > 1e-6:
                        pts = [_rot_pt(p, "x", x_rot, [0.5, 0.5, 0.5]) for p in pts]
                        n = _rot_pt(n, "x", x_rot, [0.0, 0.0, 0.0])
                    if abs(y_rot) > 1e-6:
                        pts = [_rot_pt(p, "y", y_rot, [0.5, 0.5, 0.5]) for p in pts]
                        n = _rot_pt(n, "y", y_rot, [0.0, 0.0, 0.0])
                    narr = np.array(n, dtype=np.float32)
                    nl = float(np.linalg.norm(narr))
                    if nl > 1e-6:
                        narr /= nl
                    uv_raw = face.get("uv") or _default_uv(x0, y0, z0, x1, y1, z1, side)
                    u0, v0, u1, v1 = [float(v) / 16.0 for v in uv_raw]
                    uv = np.array([[u0, v0], [u1, v0], [u1, v1], [u0, v1]], dtype=np.float32)
                    frot = int(face.get("rotation", 0))
                    if frot:
                        uv = np.roll(uv, -(frot // 90), axis=0)
                    tex_id = self._resolve_tex_var(face.get("texture", "#all"), tex_map, ns)
                    cull = face.get("cullface")
                    if cull and (abs(x_rot) > 1e-6 or abs(y_rot) > 1e-6):
                        # Rotate cullface direction
                        cvec = list(NORMALS[cull])
                        if abs(x_rot) > 1e-6:
                            cvec = _rot_pt(cvec, "x", x_rot, [0.0, 0.0, 0.0])
                        if abs(y_rot) > 1e-6:
                            cvec = _rot_pt(cvec, "y", y_rot, [0.0, 0.0, 0.0])
                        cull = min(NORMALS, key=lambda k: sum((NORMALS[k][i] - cvec[i]) ** 2 for i in range(3)))
                    quads.append((np.array(pts, dtype=np.float32), uv, narr, tex_id, cull))
        return quads

    def block_quads(
        self,
        full_block_name: str,
        props: dict[str, str],
        be: dict | None = None,
    ) -> list[tuple[np.ndarray, np.ndarray, np.ndarray, str, str | None]]:
        """Get local-space textured quads for ANY block (vanilla, ZCraft, RaidPack, FramedBlocks)."""
        if full_block_name in AIR or full_block_name in ("zcraft_decorations:collision_proxy", "raidpack:prop_collider", "raidpack:weapon_flashlight_light"):
            return []
        if full_block_name == "minecraft:water":
            return [(pts, uv, n, tex, None) for pts, uv, n, tex in _box_quads(0.0, 0.0, 0.0, 1.0, 0.875, 1.0, lambda _: "minecraft:block/water_still", skip_sides=("down",))]
        if full_block_name.startswith("framedblocks:"):
            return self._framed_block_quads(full_block_name, props, be)
        key = tuple(sorted(props.items()))
        return self._cached_model_quads(full_block_name, key)

    def _camo_face_tex_fn(self, camo_name: str, camo_props: dict[str, str]) -> Callable[[str], str]:
        """Resolve per-side texture IDs from a camo block's real JSON model."""
        qlist = self._cached_model_quads(camo_name, tuple(sorted(camo_props.items())))
        by_side: dict[str, str] = {}
        fallback = "minecraft:block/stone_bricks"
        for _pts, _uv, n, tex_id, _cull in qlist:
            fallback = tex_id
            side = max(NORMALS, key=lambda s: float(np.dot(n, NORMALS[s])))
            by_side.setdefault(side, tex_id)
        return lambda s: by_side.get(s, by_side.get("north", fallback))

    def _framed_block_quads(
        self,
        full_block_name: str,
        props: dict[str, str],
        be: dict | None,
    ) -> list[tuple[np.ndarray, np.ndarray, np.ndarray, str, str | None]]:
        camo_name, camo_props = framed_camo_state(be)
        tex_fn = self._camo_face_tex_fn(camo_name, camo_props)

        if full_block_name == "framedblocks:framed_post":
            ax = props.get("axis", "y")
            x0, x1 = (0.0, 1.0) if ax == "x" else (0.375, 0.625)
            y0, y1 = (0.0, 1.0) if ax == "y" else (0.375, 0.625)
            z0, z1 = (0.0, 1.0) if ax == "z" else (0.375, 0.625)
            return [(pts, uv, n, tex, None) for pts, uv, n, tex in _box_quads(x0, y0, z0, x1, y1, z1, tex_fn)]

        if full_block_name == "framedblocks:framed_slab":
            top = props.get("top") == "true"
            y0, y1 = (0.5, 1.0) if top else (0.0, 0.5)
            return [(pts, uv, n, tex, None) for pts, uv, n, tex in _box_quads(0.0, y0, 0.0, 1.0, y1, 1.0, tex_fn)]

        if full_block_name == "framedblocks:framed_collapsible_block":
            info = framed_collapsible_depths(be)
            if info is not None:
                face_i, ds_i = info
                ds = [d / 16.0 for d in ds_i]

                def _deform(px: float, py: float, pz: float) -> list[float]:
                    if face_i == 0 and py < 0.001:
                        c = (0 if pz > 0.5 else 1) if px < 0.5 else (3 if pz > 0.5 else 2)
                        return [px, 1.0 - ds[c], pz]
                    if face_i == 1 and py > 0.999:
                        c = (0 if pz < 0.5 else 1) if px < 0.5 else (3 if pz < 0.5 else 2)
                        return [px, ds[c], pz]
                    if face_i == 2 and pz < 0.001:
                        c = (0 if px > 0.5 else 3) if py > 0.5 else (1 if px > 0.5 else 2)
                        return [px, py, 1.0 - ds[c]]
                    if face_i == 3 and pz > 0.999:
                        c = (0 if px < 0.5 else 3) if py > 0.5 else (1 if px < 0.5 else 2)
                        return [px, py, ds[c]]
                    if face_i == 4 and px < 0.001:
                        c = (0 if pz < 0.5 else 3) if py > 0.5 else (1 if pz < 0.5 else 2)
                        return [1.0 - ds[c], py, pz]
                    if face_i == 5 and px > 0.999:
                        c = (0 if pz > 0.5 else 3) if py > 0.5 else (1 if pz > 0.5 else 2)
                        return [ds[c], py, pz]
                    return [px, py, pz]

                rot_split = props.get("rot_split_line") == "true"
                collapsed_normals = (
                    (0.0, -1.0, 0.0),
                    (0.0, 1.0, 0.0),
                    (0.0, 0.0, -1.0),
                    (0.0, 0.0, 1.0),
                    (-1.0, 0.0, 0.0),
                    (1.0, 0.0, 0.0),
                )
                cn_target = collapsed_normals[face_i]

                def _emit_tri(p_a, p_b, p_c, uv_a, uv_b, uv_c, n_ref, tex_id):
                    # Match _box_quads CW winding convention (dot(cross(b-a, c-a), n_ref) < 0)
                    nn = np.cross(p_b - p_a, p_c - p_a)
                    nlen = float(np.linalg.norm(nn))
                    if nlen < 1e-4:
                        return None
                    if float(np.dot(nn, n_ref)) > 0.0:
                        p_b, p_c = p_c, p_b
                        uv_b, uv_c = uv_c, uv_b
                        nn = -nn
                    nn = -nn / nlen  # Outward-pointing normal matching _box_quads
                    tri_pts = np.array([p_a, p_b, p_c, p_c], dtype=np.float32)
                    tri_uv = np.array([uv_a, uv_b, uv_c, uv_c], dtype=np.float32)
                    return (tri_pts, tri_uv, nn.astype(np.float32), tex_id, None)

                def _corner_idx(px: float, py: float, pz: float) -> int:
                    if face_i == 0:
                        return (0 if pz > 0.5 else 1) if px < 0.5 else (3 if pz > 0.5 else 2)
                    if face_i == 1:
                        return (0 if pz < 0.5 else 1) if px < 0.5 else (3 if pz < 0.5 else 2)
                    if face_i == 2:
                        return (0 if px > 0.5 else 3) if py > 0.5 else (1 if px > 0.5 else 2)
                    if face_i == 3:
                        return (0 if px < 0.5 else 3) if py > 0.5 else (1 if px < 0.5 else 2)
                    if face_i == 4:
                        return (0 if pz < 0.5 else 3) if py > 0.5 else (1 if pz < 0.5 else 2)
                    return (0 if pz > 0.5 else 3) if py > 0.5 else (1 if pz > 0.5 else 2)

                out = []
                for pts, uv, n, tex in _box_quads(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, tex_fn):
                    dpts = np.array([_deform(float(p[0]), float(p[1]), float(p[2])) for p in pts], dtype=np.float32)
                    is_collapsed_face = (
                        abs(float(n[0]) - cn_target[0]) < 0.1
                        and abs(float(n[1]) - cn_target[1]) < 0.1
                        and abs(float(n[2]) - cn_target[2]) < 0.1
                    )
                    if is_collapsed_face:
                        # Match FramedBlocks 9.4.3 exact 2-triangle split controlled by rot_split_line:
                        # split13 = (|d1 - d3| > |d0 - d2|) != rot_split_line
                        twist = abs((ds_i[0] + ds_i[2]) - (ds_i[1] + ds_i[3]))
                        if twist > 0:
                            c_map = {_corner_idx(float(p[0]), float(p[1]), float(p[2])): idx for idx, p in enumerate(pts)}
                            if len(c_map) == 4:
                                i0, i1, i2, i3 = c_map[0], c_map[1], c_map[2], c_map[3]
                                split13 = (abs(ds_i[1] - ds_i[3]) > abs(ds_i[0] - ds_i[2])) != rot_split
                                tri_pairs = ((i0, i1, i3), (i1, i2, i3)) if split13 else ((i0, i1, i2), (i0, i2, i3))
                                for a, b, c in tri_pairs:
                                    t = _emit_tri(dpts[a], dpts[b], dpts[c], uv[a], uv[b], uv[c], n, tex)
                                    if t is not None:
                                        out.append(t)
                                continue
                    # Check degenerate quad (collapsed to line/point)
                    e1 = dpts[1] - dpts[0]
                    e2 = dpts[2] - dpts[0]
                    nn = np.cross(e1, e2)
                    nlen = float(np.linalg.norm(nn))
                    if nlen < 1e-4:
                        e1 = dpts[2] - dpts[0]
                        e2 = dpts[3] - dpts[0]
                        nn = np.cross(e1, e2)
                        nlen = float(np.linalg.norm(nn))
                    if nlen < 1e-4:
                        continue
                    nn = nn / nlen
                    if float(np.dot(nn, n)) < -0.1:
                        nn = -nn
                    out.append((dpts, uv, nn.astype(np.float32), tex, None))
                return out

        if full_block_name == "framedblocks:framed_slope":
            # Vertical or horizontal 45-deg prism approximated cleanly as deformed collapsible
            fac = props.get("facing", "north")
            stype = props.get("type", "bottom")
            if stype in ("bottom", "top"):
                # Bottom slope rises towards `facing`; top slope hangs down towards `facing`
                if stype == "bottom":
                    dmap = {
                        "north": (16, 0, 0, 16),
                        "south": (0, 16, 16, 0),
                        "west": (16, 16, 0, 0),
                        "east": (0, 0, 16, 16),
                    }
                    f_i = 1
                else:
                    dmap = {
                        "north": (0, 16, 16, 0),
                        "south": (16, 0, 0, 16),
                        "west": (16, 16, 0, 0),
                        "east": (0, 0, 16, 16),
                    }
                    f_i = 0
                ds = dmap.get(fac, (16, 0, 0, 16))
                fake_be = {
                    "face": (3, f_i),
                    "offsets": (3, sum((16 - d) << (5 * i) for i, d in enumerate(ds))),
                    "camo": be.get("camo") if be else None,
                }
                return self._framed_block_quads("framedblocks:framed_collapsible_block", props, fake_be)

        return [(pts, uv, n, tex, None) for pts, uv, n, tex in _box_quads(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, tex_fn)]

    # -------------------------------------------------------------------------
    # Exact 3D visual & collision boxes for ZCraft & RaidPack props
    # -------------------------------------------------------------------------

    @lru_cache(maxsize=4096)
    def visual_boxes(self, full_block_name: str, props_key: tuple[tuple[str, str], ...]) -> list[tuple[float, float, float, float, float, float]]:
        """Return tight world-aligned element AABBs (x0,y0,z0,x1,y1,z1) in local [block] space."""
        props = dict(props_key)
        variant_specs = self.resolve_variant_models(full_block_name, props)
        boxes = []
        for spec in variant_specs:
            model = self.load_model(spec["model"])
            elems = model.get("elements") or []
            y_rot = -float(spec.get("y", 0))
            x_rot = -float(spec.get("x", 0))
            for el in elems:
                f, t = el["from"], el["to"]
                corners = [[float(x), float(y), float(z)] for x in (f[0], t[0]) for y in (f[1], t[1]) for z in (f[2], t[2])]
                erot = el.get("rotation")
                if erot:
                    ax = erot["axis"]
                    ang = float(erot["angle"])
                    orig = [float(v) for v in erot["origin"]]
                    rsc = bool(erot.get("rescale", False))
                    corners = [_rot_pt(c, ax, ang, orig, rsc) for c in corners]
                corners = [[v / 16.0 for v in c] for c in corners]
                if abs(x_rot) > 1e-6:
                    corners = [_rot_pt(c, "x", x_rot, [0.5, 0.5, 0.5]) for c in corners]
                if abs(y_rot) > 1e-6:
                    corners = [_rot_pt(c, "y", y_rot, [0.5, 0.5, 0.5]) for c in corners]
                xs = [c[0] for c in corners]
                ys = [c[1] for c in corners]
                zs = [c[2] for c in corners]
                boxes.append((min(xs), min(ys), min(zs), max(xs), max(ys), max(zs)))
        return boxes

    def zcraft_collision_boxes(self, pid: str, facing: str) -> list[tuple[float, float, float, float, float, float]]:
        d_idx = DIRECTION.get(facing, 2)
        entry = self.shapes.get(f"{pid}|{d_idx}|FULL") or self.shapes.get(f"{pid}|2|FULL") or self.shapes.get(f"{pid}|0|FULL")
        if not entry:
            return []
        out = []
        for packed_k, cell_boxes in entry.get("shapes", {}).items():
            dx, dy, dz = unpacked_position(int(packed_k))
            for b in cell_boxes:
                out.append((dx + b[0], dy + b[1], dz + b[2], dx + b[3], dy + b[4], dz + b[5]))
        return out

    def zcraft_proxy_cells(self, pid: str, facing: str) -> set[tuple[int, int, int]]:
        h = HORIZONTAL.get(facing, 0)
        entry = self.shapes.get(f"{pid}|{h}|FULL")
        if not entry:
            return {(0, 0, 0)}
        return {(0, 0, 0)} | {unpacked_position(int(k)) for k in entry.get("shapes", {})}

    # -------------------------------------------------------------------------
    # Strict Programmatic HD Material Allowlist (STALKER_X256_PACK)
    # -------------------------------------------------------------------------

    def compute_hd_allowlist(self) -> dict[str, dict]:
        """Trace every Minecraft 1.20.1 blockstate -> textures and classify HD compliance."""
        if self._hd_allowlist is not None:
            return self._hd_allowlist

        allow: dict[str, dict] = {}
        if not self.vanilla_zf:
            self._hd_allowlist = allow
            return allow

        for name in sorted(self._vanilla_names):
            if not (name.startswith("assets/minecraft/blockstates/") and name.endswith(".json")):
                continue
            short = name[len("assets/minecraft/blockstates/"):-5]
            full = f"minecraft:{short}"

            if full in FORBIDDEN_LIGHT_BLOCKS or full in FORBIDDEN_POLICY_BLOCKS:
                continue
            if short.endswith("_sign") or short.endswith("_hanging_sign") or "wall_sign" in short:
                continue

            if full in FUNCTIONAL_ALLOWED_VANILLA:
                allow[full] = {"reason": "functional_allowed", "textures": []}
                continue

            # Trace textures across blockstate variants / all multipart branches
            bs = self.load_blockstate(full)
            specs = []
            if bs:
                if "variants" in bs and bs["variants"]:
                    first_v = next(iter(bs["variants"].values()))
                    if isinstance(first_v, list):
                        first_v = first_v[0]
                    if isinstance(first_v, dict) and "model" in first_v:
                        specs.append(first_v)
                elif "multipart" in bs:
                    for part in bs["multipart"]:
                        ap = part.get("apply")
                        if isinstance(ap, list):
                            ap = ap[0]
                        if isinstance(ap, dict) and "model" in ap:
                            specs.append(ap)
            tex_stems: set[str] = set()
            for sp in specs:
                m = self.load_model(sp["model"])
                tmap = m.get("textures") or {}
                for k, v in tmap.items():
                    if k == "particle":
                        continue
                    resolved = self._resolve_tex_var(v, tmap, "minecraft")
                    if resolved.startswith("minecraft:block/"):
                        tex_stems.add(resolved.split("minecraft:block/", 1)[1])

            if not tex_stems:
                continue
            missing = sorted(t for t in tex_stems if t not in self._stalker_block_stems)
            if not missing:
                allow[full] = {"reason": "stalker_x256_hd", "textures": sorted(tex_stems)}

        self._hd_allowlist = allow
        return allow

    def is_block_allowed(self, full_name: str, props: dict[str, str] | None = None, camo_name: str | None = None) -> tuple[bool, str]:
        """Strict Allowlist check for Project Y builds (returns (ok, reason))."""
        props = props or {}
        if full_name in FORBIDDEN_LIGHT_BLOCKS:
            return False, f"forbidden_vanilla_light:{full_name}"
        if full_name in FORBIDDEN_POLICY_BLOCKS:
            return False, f"forbidden_policy_block:{full_name}"
        if full_name.startswith("minecraft:") and ("_sign" in full_name or "wall_sign" in full_name):
            return False, f"forbidden_vanilla_sign:{full_name}"
        if full_name == "minecraft:redstone_lamp" and str(props.get("lit", "false")).lower() == "true":
            return False, "forbidden_lit_redstone_lamp"

        if full_name.startswith(("zcraft_decorations:", "raidpack:", "examplemod:")):
            return True, "mod_asset"

        if full_name.startswith("framedblocks:"):
            if camo_name:
                ok, reason = self.is_block_allowed(camo_name, {})
                if not ok:
                    return False, f"framed_camo_{reason}"
            return True, "framed_block"

        if full_name.startswith("minecraft:"):
            allow = self.compute_hd_allowlist()
            if full_name in allow:
                return True, allow[full_name]["reason"]
            return False, f"not_in_stalker_x256_hd_allowlist:{full_name}"

        return True, "other_mod"

    def is_full_opaque(self, name: str, props: dict[str, str]) -> bool:
        if name in PASSABLE_BLOCKS or name.startswith(("zcraft_decorations:", "raidpack:", "examplemod:", "framedblocks:")):
            return False
        short = name.replace("minecraft:", "")
        if short.endswith("_slab"):
            return props.get("type") == "double"
        non_full = (
            "slab", "stairs", "wall", "fence", "bars", "pane", "glass", "trapdoor",
            "door", "chain", "lantern", "torch", "button", "lever", "pressure_plate",
            "sign", "rail", "carpet", "grass", "fern", "rod", "hopper", "anvil",
            "grindstone", "cauldron", "bed", "chest", "ladder", "scaffolding", "cobweb",
            "leaves", "beacon", "flower", "sapling", "bush", "vine", "torch", "candle",
            "head", "skull", "banner", "pot", "bell", "campfire", "brewing", "composter",
        )
        return not any(k in short for k in non_full)


if __name__ == "__main__":
    with AssetLibrary(tex_res=64) as lib:
        allow = lib.compute_hd_allowlist()
        print(f"HD Allowlist vanilla blocks: {len(allow)}")
        for test_blk in [
            ("minecraft:stone_bricks", {}),
            ("minecraft:deepslate_bricks", {}),
            ("minecraft:copper_block", {}),
            ("minecraft:lantern", {}),
            ("minecraft:redstone_lamp", {"lit": "false"}),
            ("minecraft:redstone_lamp", {"lit": "true"}),
            ("minecraft:chain", {}),
            ("minecraft:coal_block", {}),
            ("minecraft:spruce_door", {}),
            ("minecraft:oak_door", {}),
            ("minecraft:iron_door", {}),
            ("minecraft:dark_oak_planks", {}),
            ("minecraft:spruce_wood", {}),
            ("minecraft:green_wool", {}),
            ("raidpack:bunker_cable", {"axis": "x", "mount": "wall_north"}),
        ]:
            ok, reason = lib.is_block_allowed(test_blk[0], test_blk[1])
            print(f"  {test_blk[0]:30s} {str(test_blk[1]):20s} -> {'ALLOW' if ok else 'DENY ':5s} ({reason})")
        # Test raidpack bunker_cable quads
        q = lib.block_quads("raidpack:bunker_cable", {"axis": "x", "mount": "wall_north"})
        print(f"raidpack:bunker_cable quads: {len(q)}")
        q2 = lib.block_quads("raidpack:security_vault_door", {"facing": "east", "half": "lower", "lock": "svalka_depot", "sealed": "true"})
        print(f"raidpack:security_vault_door quads: {len(q2)}")
