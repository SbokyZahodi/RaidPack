"""Fast offline textured 3D interior & cutaway renderer for Project Y maps.

Renders Minecraft 1.20.1 interiors directly from saves/projecty-world with:
  - STALKER_X256_PACK_1.20.1_Adapted.zip block textures (plus vanilla/color fallback)
  - Zcraft_Decorations-1.0.1.jar 3D JSON models + textures + facing rotations
  - examplemod custom blocks (granit_bulkhead, granit_vault_door, granit_gold_safe)
  - FramedBlocks collapsible blocks & slopes with BlockEntity camo textures
  - Sub-cube vanilla geometry (slabs, stairs, iron_bars, trapdoors, doors, walls, chains, lanterns, signs)
  - Voxel ambient occlusion, local emissive point-light falloff, and depth fog

Designed for AI visual self-inspection of underground bunkers and room interiors
where top-down BlueMap renders cannot see inside rooms.
"""
from __future__ import annotations

import argparse
import io
import json
import math
import sys
import zipfile
from functools import lru_cache
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

MAP_ADAPT = Path(__file__).resolve().parents[1] / "map-adapt"
if str(MAP_ADAPT) not in sys.path:
    sys.path.insert(0, str(MAP_ADAPT))

from dress_agroprom import AIR, INSTANCE, WorldView  # noqa: E402
from dress_nii_offices import rotate as rotate_pt  # noqa: E402
from nbtlib import get  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[3]
STALKER_PACK = REPO_ROOT / "_dev/modpack/overrides/resourcepacks/STALKER_X256_PACK_1.20.1_Adapted.zip"
ZCRAFT_JAR = INSTANCE / "mods/Zcraft_Decorations-1.0.1.jar"
EXAMPLEMOD_ASSETS = (
    REPO_ROOT / "mods/05-raidpack-content/src/main/resources/assets/raidpack"
    if (REPO_ROOT / "mods/05-raidpack-content/src/main/resources/assets/raidpack").exists()
    else REPO_ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"
)
WORLD_DEFAULT = INSTANCE / "saves/projecty-world"

LIGHT_EMITTERS = {
    "minecraft:sea_lantern": (1.0, 0.96, 0.88, 13.0),
    "minecraft:glowstone": (1.0, 0.88, 0.65, 13.0),
    "minecraft:lantern": (1.0, 0.82, 0.55, 12.0),
    "minecraft:soul_lantern": (0.55, 0.85, 1.0, 10.0),
    "minecraft:redstone_lamp": (1.0, 0.84, 0.60, 13.0),
    "minecraft:shroomlight": (1.0, 0.80, 0.55, 12.0),
    "minecraft:ochre_froglight": (1.0, 0.92, 0.72, 13.0),
    "minecraft:verdant_froglight": (0.78, 1.0, 0.82, 12.0),
    "minecraft:pearlescent_froglight": (0.95, 0.86, 1.0, 12.0),
    "minecraft:end_rod": (0.95, 0.98, 1.0, 11.0),
    "minecraft:torch": (1.0, 0.80, 0.50, 11.0),
    "minecraft:wall_torch": (1.0, 0.80, 0.50, 11.0),
    "minecraft:redstone_torch": (1.0, 0.28, 0.22, 6.0),
    "minecraft:redstone_wall_torch": (1.0, 0.28, 0.22, 6.0),
}

NORMALS = {
    "north": (0.0, 0.0, -1.0),
    "south": (0.0, 0.0, 1.0),
    "west": (-1.0, 0.0, 0.0),
    "east": (1.0, 0.0, 0.0),
    "up": (0.0, 1.0, 0.0),
    "down": (0.0, -1.0, 0.0),
}

# Face texture lookup overrides for common multi-face vanilla blocks.
FACE_TEX_MAP = {
    "quartz_block": {"up": "quartz_block_top", "down": "quartz_block_bottom", "side": "quartz_block_side"},
    "chiseled_quartz_block": {"up": "chiseled_quartz_block_top", "down": "chiseled_quartz_block_top", "side": "chiseled_quartz_block"},
    "quartz_pillar": {"up": "quartz_pillar_top", "down": "quartz_pillar_top", "side": "quartz_pillar"},
    "smooth_stone_slab": {"up": "smooth_stone", "down": "smooth_stone", "side": "smooth_stone_slab_side"},
    "grass_block": {"up": "grass_block_top", "down": "dirt", "side": "grass_block_side"},
    "crafting_table": {"up": "crafting_table_top", "down": "oak_planks", "side": "crafting_table_side"},
    "furnace": {"up": "furnace_top", "down": "furnace_top", "side": "furnace_side", "north": "furnace_front"},
    "blast_furnace": {"up": "blast_furnace_top", "down": "blast_furnace_top", "side": "blast_furnace_side", "north": "blast_furnace_front"},
    "barrel": {"up": "barrel_top", "down": "barrel_bottom", "side": "barrel_side"},
    "bookshelf": {"up": "oak_planks", "down": "oak_planks", "side": "bookshelf"},
    "bone_block": {"up": "bone_block_top", "down": "bone_block_top", "side": "bone_block_side"},
    "sandstone": {"up": "sandstone_top", "down": "sandstone_bottom", "side": "sandstone"},
    "cut_sandstone": {"up": "sandstone_top", "down": "sandstone_top", "side": "cut_sandstone"},
    "chiseled_sandstone": {"up": "sandstone_top", "down": "sandstone_top", "side": "chiseled_sandstone"},
    "spruce_log": {"up": "spruce_log_top", "down": "spruce_log_top", "side": "spruce_log"},
    "oak_log": {"up": "oak_log_top", "down": "oak_log_top", "side": "oak_log"},
    "spruce_wood": {"up": "spruce_log", "down": "spruce_log", "side": "spruce_log"},
    "oak_wood": {"up": "oak_log", "down": "oak_log", "side": "oak_log"},
    "polished_basalt": {"up": "polished_basalt_top", "down": "polished_basalt_top", "side": "polished_basalt_side"},
    "basalt": {"up": "basalt_top", "down": "basalt_top", "side": "basalt_side"},
    "deepslate": {"up": "deepslate_top", "down": "deepslate_top", "side": "deepslate"},
    "tnt": {"up": "tnt_top", "down": "tnt_bottom", "side": "tnt_side"},
    "anvil": {"up": "anvil_top", "down": "anvil", "side": "anvil"},
    "smithing_table": {"up": "smithing_table_top", "down": "smithing_table_bottom", "side": "smithing_table_side"},
    "observer": {"up": "observer_top", "down": "observer_top", "side": "observer_side", "north": "observer_front"},
    "dispenser": {"up": "furnace_top", "down": "furnace_top", "side": "furnace_side", "north": "dispenser_front"},
    "dropper": {"up": "furnace_top", "down": "furnace_top", "side": "furnace_side", "north": "dropper_front"},
    "iron_trapdoor": {"side": "iron_trapdoor", "up": "iron_trapdoor", "down": "iron_trapdoor"},
    "spruce_trapdoor": {"side": "spruce_trapdoor", "up": "spruce_trapdoor", "down": "spruce_trapdoor"},
    "oak_trapdoor": {"side": "oak_trapdoor", "up": "oak_trapdoor", "down": "oak_trapdoor"},
    "dark_oak_trapdoor": {"side": "dark_oak_trapdoor", "up": "dark_oak_trapdoor", "down": "dark_oak_trapdoor"},
}

SLAB_BASE_MAP = {
    "stone_brick_slab": "stone_bricks",
    "cobblestone_slab": "cobblestone",
    "mossy_stone_brick_slab": "mossy_stone_bricks",
    "mossy_cobblestone_slab": "mossy_cobblestone",
    "polished_andesite_slab": "polished_andesite",
    "andesite_slab": "andesite",
    "stone_slab": "stone",
    "smooth_stone_slab": "smooth_stone_slab",
    "quartz_slab": "quartz_block",
    "brick_slab": "bricks",
    "nether_brick_slab": "nether_bricks",
    "oak_slab": "oak_planks",
    "spruce_slab": "spruce_planks",
    "birch_slab": "birch_planks",
    "dark_oak_slab": "dark_oak_planks",
    "deepslate_tile_slab": "deepslate_tiles",
    "deepslate_brick_slab": "deepslate_bricks",
    "cobbled_deepslate_slab": "cobbled_deepslate",
    "polished_deepslate_slab": "polished_deepslate",
    "polished_blackstone_slab": "polished_blackstone",
    "polished_blackstone_brick_slab": "polished_blackstone_bricks",
    "blackstone_slab": "blackstone",
    "cut_copper_slab": "cut_copper",
    "exposed_cut_copper_slab": "exposed_cut_copper",
    "weathered_cut_copper_slab": "weathered_cut_copper",
    "oxidized_cut_copper_slab": "oxidized_cut_copper",
}

STAIR_BASE_MAP = {k.replace("_slab", "_stairs"): v for k, v in SLAB_BASE_MAP.items()}
WALL_BASE_MAP = {
    "stone_brick_wall": "stone_bricks",
    "mossy_stone_brick_wall": "mossy_stone_bricks",
    "cobblestone_wall": "cobblestone",
    "mossy_cobblestone_wall": "mossy_cobblestone",
    "andesite_wall": "andesite",
    "brick_wall": "bricks",
    "nether_brick_wall": "nether_bricks",
    "deepslate_brick_wall": "deepslate_bricks",
    "deepslate_tile_wall": "deepslate_tiles",
    "cobbled_deepslate_wall": "cobbled_deepslate",
    "polished_deepslate_wall": "polished_deepslate",
    "blackstone_wall": "blackstone",
    "polished_blackstone_wall": "polished_blackstone",
    "polished_blackstone_brick_wall": "polished_blackstone_bricks",
}

FALLBACK_RGB = {
    "deepslate": (68, 70, 74),
    "deepslate_bricks": (62, 64, 68),
    "cracked_deepslate_bricks": (56, 58, 62),
    "deepslate_tiles": (50, 52, 56),
    "cracked_deepslate_tiles": (46, 48, 52),
    "cobbled_deepslate": (64, 66, 70),
    "polished_deepslate": (72, 74, 78),
    "blackstone": (44, 42, 48),
    "polished_blackstone": (52, 50, 56),
    "polished_blackstone_bricks": (48, 46, 52),
    "basalt": (72, 74, 78),
    "polished_basalt": (86, 88, 92),
    "smooth_basalt": (64, 66, 70),
    "tuff": (98, 100, 92),
    "calcite": (205, 204, 198),
    "chain": (62, 68, 74),
    "lantern": (196, 152, 74),
    "soul_lantern": (90, 170, 200),
    "copper_block": (178, 102, 74),
    "exposed_copper": (146, 118, 98),
    "weathered_copper": (102, 148, 116),
    "oxidized_copper": (78, 152, 128),
    "waxed_copper_block": (178, 102, 74),
    "waxed_exposed_copper": (146, 118, 98),
    "waxed_weathered_copper": (102, 148, 116),
    "waxed_oxidized_copper": (78, 152, 128),
    "mud_bricks": (122, 98, 82),
    "packed_mud": (132, 104, 80),
    "barrel": (118, 88, 58),
    "grindstone": (110, 110, 112),
    "hopper": (64, 64, 68),
    "heavy_weighted_pressure_plate": (165, 168, 172),
    "light_weighted_pressure_plate": (182, 156, 72),
    "stone_button": (118, 118, 120),
    "polished_blackstone_button": (50, 50, 54),
    "oak_wall_sign": (142, 114, 76),
    "spruce_wall_sign": (96, 72, 46),
    "dark_oak_wall_sign": (70, 50, 32),
    "iron_bars": (82, 86, 90),
    "redstone_lamp": (136, 98, 60),
    "tinted_glass": (48, 54, 60),
}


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


class AssetBank:
    def __init__(self, tex_res: int = 32):
        self.tex_res = tex_res
        self.stalker_zf = zipfile.ZipFile(STALKER_PACK) if STALKER_PACK.exists() else None
        self.zcraft_zf = zipfile.ZipFile(ZCRAFT_JAR) if ZCRAFT_JAR.exists() else None
        vjar = find_vanilla_jar()
        self.vanilla_zf = zipfile.ZipFile(vjar) if vjar else None
        self._stalker_names = set(self.stalker_zf.namelist()) if self.stalker_zf else set()
        self._vanilla_names = set(self.vanilla_zf.namelist()) if self.vanilla_zf else set()

    def close(self):
        for zf in (self.stalker_zf, self.zcraft_zf, self.vanilla_zf):
            if zf:
                zf.close()

    def _decode_png(self, raw: bytes, res: int | None = None) -> np.ndarray:
        target = res or self.tex_res
        im = Image.open(io.BytesIO(raw)).convert("RGBA")
        w, h = im.size
        if h > w and w <= 256:
            im = im.crop((0, 0, w, w))
        if im.size != (target, target):
            im = im.resize((target, target), Image.Resampling.BILINEAR)
        return np.asarray(im, dtype=np.uint8)

    @lru_cache(None)
    def block_texture(self, stem: str) -> np.ndarray:
        """Resolve a block texture stem from STALKER pack -> vanilla jar -> fallback color."""
        path = f"assets/minecraft/textures/block/{stem}.png"
        if self.stalker_zf and path in self._stalker_names:
            return self._decode_png(self.stalker_zf.read(path))
        if self.vanilla_zf and path in self._vanilla_names:
            return self._decode_png(self.vanilla_zf.read(path))
        rgb = FALLBACK_RGB.get(stem)
        if rgb is None:
            for k, v in FALLBACK_RGB.items():
                if k in stem:
                    rgb = v
                    break
        if rgb is None:
            rgb = (115, 118, 122)
        arr = np.zeros((self.tex_res, self.tex_res, 4), dtype=np.uint8)
        arr[:, :, :3] = rgb
        arr[:, :, 3] = 255
        # Subtle grid edge for readability
        arr[0, :, :3] = np.clip(np.array(rgb) * 0.85, 0, 255)
        arr[:, 0, :3] = np.clip(np.array(rgb) * 0.85, 0, 255)
        return arr

    def vanilla_face_tex(self, short_name: str, face: str) -> np.ndarray:
        base = short_name
        if base.startswith("waxed_"):
            base = base[6:]
        if base in SLAB_BASE_MAP:
            base = SLAB_BASE_MAP[base]
        elif base in STAIR_BASE_MAP:
            base = STAIR_BASE_MAP[base]
        elif base in WALL_BASE_MAP:
            base = WALL_BASE_MAP[base]
        elif base.endswith("_fence"):
            base = base[:-6] + "_planks"
        elif base.endswith("_button"):
            base = base[:-7]
        if base in FACE_TEX_MAP:
            m = FACE_TEX_MAP[base]
            stem = m.get(face, m.get("side", base))
            return self.block_texture(stem)
        return self.block_texture(base)

    @lru_cache(None)
    def zcraft_model(self, name: str) -> dict:
        ns, key = name.split(":")
        child = json.loads(self.zcraft_zf.read(f"assets/{ns}/models/{key}.json"))
        parent = self.zcraft_model(child["parent"]) if child.get("parent", "").startswith("zcraft_decorations:") else {}
        return {**parent, **child, "textures": {**parent.get("textures", {}), **child.get("textures", {})}}

    @lru_cache(None)
    def zcraft_texture(self, path: str) -> np.ndarray:
        if ":" not in path:
            path = "zcraft_decorations:" + path
        ns, key = path.split(":")
        if ns == "zcraft_decorations" and self.zcraft_zf:
            return self._decode_png(self.zcraft_zf.read(f"assets/{ns}/textures/{key}.png"), res=256)
        return self.block_texture(Path(key).stem)

    @lru_cache(None)
    def zcraft_faces(self, name: str, facing: str = "north") -> list:
        if not self.zcraft_zf:
            return []
        try:
            bs = json.loads(self.zcraft_zf.read(f"assets/zcraft_decorations/blockstates/{name}.json"))
        except KeyError:
            return []
        variants = bs.get("variants", {})
        v = variants.get(f"facing={facing}") or variants.get("") or next(iter(variants.values()), None)
        if isinstance(v, list):
            v = v[0]
        if not isinstance(v, dict) or "model" not in v:
            return []
        try:
            m = self.zcraft_model(v["model"])
        except KeyError:
            return []
        if "elements" not in m:
            return []
        return self._elements_to_faces(m, v, is_zcraft=True)

    @lru_cache(None)
    def examplemod_faces(self, short_name: str, props_key: tuple) -> list:
        bs_path = EXAMPLEMOD_ASSETS / "blockstates" / f"{short_name}.json"
        if not bs_path.exists():
            return []
        bs = json.loads(bs_path.read_text(encoding="utf-8"))
        variants = bs.get("variants", {})
        props_dict = dict(props_key)
        chosen = None
        for k, val in variants.items():
            if not k:
                chosen = val
                break
            pairs = dict(part.split("=") for part in k.split(","))
            if all(str(props_dict.get(pk, "")) == pv for pk, pv in pairs.items()):
                chosen = val
                break
        if isinstance(chosen, list):
            chosen = chosen[0]
        if not isinstance(chosen, dict) or "model" not in chosen:
            return []
        model_id = chosen["model"]
        ns, key = model_id.split(":")
        mp = EXAMPLEMOD_ASSETS / "models" / f"{key}.json"
        if not mp.exists():
            return []
        m = json.loads(mp.read_text(encoding="utf-8"))
        if "elements" not in m:
            # Handle cube_all / cube_column etc.
            tex_map = m.get("textures", {})
            tex_id = tex_map.get("all") or next(iter(tex_map.values()), None)
            if tex_id:
                tex = self._examplemod_texture(tex_id)
                return _box_faces(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, lambda _: tex)
            return []
        return self._elements_to_faces(m, chosen, is_zcraft=False)

    @lru_cache(None)
    def _examplemod_texture(self, path: str) -> np.ndarray:
        if ":" in path:
            ns, key = path.split(":")
        else:
            ns, key = "examplemod", path
        if ns == "examplemod":
            tp = EXAMPLEMOD_ASSETS / "textures" / f"{key}.png"
            if tp.exists():
                return self._decode_png(tp.read_bytes())
        return self.block_texture(Path(key).stem)

    def _elements_to_faces(self, m: dict, v: dict, is_zcraft: bool) -> list:
        result = []
        y_rot = -v.get("y", 0)
        x_rot = v.get("x", 0)
        for e in m["elements"]:
            x0, y0, z0 = e["from"]
            x1, y1, z1 = e["to"]
            quads = {
                "north": [[x0, y1, z0], [x1, y1, z0], [x1, y0, z0], [x0, y0, z0]],
                "south": [[x1, y1, z1], [x0, y1, z1], [x0, y0, z1], [x1, y0, z1]],
                "west": [[x0, y1, z0], [x0, y1, z1], [x0, y0, z1], [x0, y0, z0]],
                "east": [[x1, y1, z1], [x1, y1, z0], [x1, y0, z0], [x1, y0, z1]],
                "up": [[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]],
                "down": [[x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0]],
            }
            for side, f in e.get("faces", {}).items():
                coords = quads[side]
                if "rotation" in e:
                    r = e["rotation"]
                    coords = [rotate_pt(c, r["axis"], r["angle"], r["origin"], r.get("rescale", False)) for c in coords]
                coords = [rotate_pt([a / 16.0 for a in c], "y", y_rot, [0.5, 0.5, 0.5]) for c in coords]
                if x_rot:
                    coords = [rotate_pt(c, "x", x_rot, [0.5, 0.5, 0.5]) for c in coords]
                n = np.array(NORMALS[side], dtype=np.float32)
                if "rotation" in e:
                    r = e["rotation"]
                    n = np.array(rotate_pt(n, r["axis"], r["angle"], [0, 0, 0]), dtype=np.float32)
                n = np.array(rotate_pt(n, "y", y_rot, [0, 0, 0]), dtype=np.float32)
                if x_rot:
                    n = np.array(rotate_pt(n, "x", x_rot, [0, 0, 0]), dtype=np.float32)
                nl = np.linalg.norm(n)
                if nl > 1e-6:
                    n /= nl
                u0, v0, u1, v1 = f.get("uv", [0, 0, 16, 16])
                uv = np.array([[u0, v0], [u1, v0], [u1, v1], [u0, v1]], dtype=np.float32) / 16.0
                uv = np.roll(uv, -int(f.get("rotation", 0)) // 90, axis=0)
                tex = f["texture"]
                seen = set()
                while tex.startswith("#"):
                    if tex in seen or tex[1:] not in m["textures"]:
                        tex = "minecraft:block/stone"
                        break
                    seen.add(tex)
                    tex = m["textures"][tex[1:]]
                tex_arr = self.zcraft_texture(tex) if is_zcraft else self._examplemod_texture(tex)
                result.append((np.array(coords, dtype=np.float32), uv, n, tex_arr))
        return result


def _box_faces(x0, y0, z0, x1, y1, z1, tex_fn, skip_sides=()):
    uv_full = np.array([[0.0, 0.0], [1.0, 0.0], [1.0, 1.0], [0.0, 1.0]], dtype=np.float32)
    quads = {
        "north": np.array([[x0, y1, z0], [x1, y1, z0], [x1, y0, z0], [x0, y0, z0]], dtype=np.float32),
        "south": np.array([[x1, y1, z1], [x0, y1, z1], [x0, y0, z1], [x1, y0, z1]], dtype=np.float32),
        "west": np.array([[x0, y1, z0], [x0, y1, z1], [x0, y0, z1], [x0, y0, z0]], dtype=np.float32),
        "east": np.array([[x1, y1, z1], [x1, y1, z0], [x1, y0, z0], [x1, y0, z1]], dtype=np.float32),
        "up": np.array([[x0, y1, z0], [x1, y1, z0], [x1, y1, z1], [x0, y1, z1]], dtype=np.float32),
        "down": np.array([[x0, y0, z1], [x1, y0, z1], [x1, y0, z0], [x0, y0, z0]], dtype=np.float32),
    }
    out = []
    for side, pts in quads.items():
        if side in skip_sides:
            continue
        out.append((pts, uv_full, np.array(NORMALS[side], dtype=np.float32), tex_fn(side)))
    return out


def is_full_opaque(name: str, props: dict) -> bool:
    if name in AIR or name.startswith("zcraft_decorations:") or name.startswith("examplemod:") or name.startswith("raidpack:"):
        return False
    if name.startswith("framedblocks:"):
        return False
    short = name.replace("minecraft:", "")
    non_full = (
        "slab", "stairs", "wall", "fence", "bars", "pane", "glass", "trapdoor",
        "door", "chain", "lantern", "torch", "button", "lever", "pressure_plate",
        "sign", "rail", "carpet", "grass", "fern", "rod", "hopper", "anvil",
        "grindstone", "cauldron", "bed", "chest", "ladder", "scaffolding", "cobweb",
    )
    if short.endswith("_slab") and props.get("type") == "double":
        return True
    return not any(k in short for k in non_full)


def build_scene_geometry(view: WorldView, assets: AssetBank, bounds: tuple[int, int, int, int, int, int], max_y_clip: int | None = None):
    """Collect world-space textured quads and emissive light list within bounds."""
    x0, x1, y0, y1, z0, z1 = bounds
    if max_y_clip is not None:
        y1 = min(y1, max_y_clip)

    # Pre-cache solid occupancy for face culling + simple AO
    solid = {}
    blocks = {}
    lights = []
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y0, y1 + 1):
                b = view.block((x, y, z))
                name = get(b, "Name")
                if name in AIR or name == "zcraft_decorations:collision_proxy":
                    continue
                props = {k: str(v[1] if isinstance(v, tuple) else v) for k, v in (get(b, "Properties", {}) or {}).items()}
                blocks[(x, y, z)] = (name, props)
                if is_full_opaque(name, props):
                    solid[(x, y, z)] = True
                if name in LIGHT_EMITTERS:
                    r, g, bl, rad = LIGHT_EMITTERS[name]
                    lights.append((np.array([x + 0.5, y + 0.5, z + 0.5], dtype=np.float32), np.array([r, g, bl], dtype=np.float32), rad))

    quads = []  # list of (world_pts[4,3], uv[4,2], normal[3], tex[H,W,4], emissive_boost, ao_factor)

    neighbor_offsets = {
        "north": (0, 0, -1), "south": (0, 0, 1),
        "west": (-1, 0, 0), "east": (1, 0, 0),
        "up": (0, 1, 0), "down": (0, -1, 0),
    }

    for (x, y, z), (name, props) in blocks.items():
        origin = np.array([x, y, z], dtype=np.float32)
        emissive = 1.0 if name in LIGHT_EMITTERS else 0.0

        # 1. ZCraft 3D models
        if name.startswith("zcraft_decorations:"):
            pid = name.split(":", 1)[1]
            facing = props.get("facing", "north")
            for pts, uv, n, tex in assets.zcraft_faces(pid, facing):
                quads.append((pts + origin, uv, n, tex, 0.0, 0.92))
            continue

        # 2. Custom examplemod / raidpack blocks
        if name.startswith("examplemod:") or name.startswith("raidpack:"):
            short = name.split(":", 1)[1]
            faces = assets.examplemod_faces(short, tuple(sorted(props.items())))
            if faces:
                for pts, uv, n, tex in faces:
                    quads.append((pts + origin, uv, n, tex, 0.0, 0.95))
                continue

        # 3. FramedBlocks (exact 6-face collapsible & post geometry with camo from BlockEntity)
        if name.startswith("framedblocks:"):
            be = view.entities.get((x, y, z))
            camo_short = "stone_bricks"
            if be:
                raw_camo = be.get("camo")
                if raw_camo:
                    inner = raw_camo[1] if isinstance(raw_camo, tuple) else raw_camo
                    st = get(inner, "state", {}) or {}
                    cn = get(st, "Name", "")
                    if cn:
                        camo_short = cn.replace("minecraft:", "")
            tex_fn = lambda s, cs=camo_short: assets.vanilla_face_tex(cs, s)
            if name == "framedblocks:framed_post":
                ax = props.get("axis", "y")
                x0p, x1p = (0.0, 1.0) if ax == "x" else (0.375, 0.625)
                y0p, y1p = (0.0, 1.0) if ax == "y" else (0.375, 0.625)
                z0p, z1p = (0.0, 1.0) if ax == "z" else (0.375, 0.625)
                for pts, uv, n, tex in _box_faces(x0p, y0p, z0p, x1p, y1p, z1p, tex_fn):
                    quads.append((pts + origin, uv, n, tex, 0.0, 0.90))
                continue
            if name == "framedblocks:framed_collapsible_block" and be:
                face_i = get(be, "face", -1)
                offs = get(be, "offsets", 0)
                if 0 <= face_i <= 5:
                    ds = [1.0 - ((offs >> (i * 5)) & 31) / 16.0 for i in range(4)]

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

                    for pts, uv, n, tex in _box_faces(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, tex_fn):
                        dpts = np.array([_deform(float(p[0]), float(p[1]), float(p[2])) for p in pts], dtype=np.float32)
                        e1 = dpts[1] - dpts[0]
                        e2 = dpts[2] - dpts[0]
                        nn = np.cross(e1, e2)
                        norm_len = float(np.linalg.norm(nn))
                        if norm_len < 1e-4:
                            e1 = dpts[2] - dpts[0]
                            e2 = dpts[3] - dpts[0]
                            nn = np.cross(e1, e2)
                            norm_len = float(np.linalg.norm(nn))
                        if norm_len < 1e-4:
                            continue
                        # Orient normal to roughly match original face direction (or outward)
                        nn = nn / norm_len
                        if float(np.dot(nn, n)) < -0.1:
                            nn = -nn
                        quads.append((dpts + origin, uv, nn.astype(np.float32), tex, 0.0, 0.92))
                    continue
            for pts, uv, n, tex in _box_faces(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, tex_fn):
                quads.append((pts + origin, uv, n, tex, 0.0, 0.92))
            continue

        # 4. Standard & sub-cube Minecraft blocks
        short = name.replace("minecraft:", "")
        tex_fn = lambda s, sh=short: assets.vanilla_face_tex(sh, s)

        if is_full_opaque(name, props):
            skip = []
            for side, (dx, dy, dz) in neighbor_offsets.items():
                if solid.get((x + dx, y + dy, z + dz)):
                    skip.append(side)
            if len(skip) == 6:
                continue
            for pts, uv, n, tex in _box_faces(0.0, 0.0, 0.0, 1.0, 1.0, 1.0, tex_fn, skip_sides=skip):
                # Simple voxel AO: count orthogonal solid neighbors on the exposed face side
                nx, ny, nz = int(n[0]), int(n[1]), int(n[2])
                fx, fy, fz = x + nx, y + ny, z + nz
                occ = 0
                if ny != 0:
                    for ox, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if solid.get((fx + ox, fy, fz + oz)):
                            occ += 1
                elif nx != 0:
                    for oy, oz in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if solid.get((fx, fy + oy, fz + oz)):
                            occ += 1
                else:
                    for ox, oy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
                        if solid.get((fx + ox, fy + oy, fz)):
                            occ += 1
                ao = 1.0 - 0.10 * occ
                quads.append((pts + origin, uv, n, tex, emissive, ao))
            continue

        # Sub-cube shapes
        boxes = []
        if short.endswith("_slab"):
            if props.get("type") == "top":
                boxes.append((0.0, 0.5, 0.0, 1.0, 1.0, 1.0))
            else:
                boxes.append((0.0, 0.0, 0.0, 1.0, 0.5, 1.0))
        elif short.endswith("_stairs"):
            half = props.get("half", "bottom")
            facing = props.get("facing", "north")
            if half == "top":
                boxes.append((0.0, 0.5, 0.0, 1.0, 1.0, 1.0))
                step_y = (0.0, 0.5)
            else:
                boxes.append((0.0, 0.0, 0.0, 1.0, 0.5, 1.0))
                step_y = (0.5, 1.0)
            if facing == "north":
                boxes.append((0.0, step_y[0], 0.0, 1.0, step_y[1], 0.5))
            elif facing == "south":
                boxes.append((0.0, step_y[0], 0.5, 1.0, step_y[1], 1.0))
            elif facing == "west":
                boxes.append((0.0, step_y[0], 0.0, 0.5, step_y[1], 1.0))
            else:
                boxes.append((0.5, step_y[0], 0.0, 1.0, step_y[1], 1.0))
        elif short.endswith("_trapdoor"):
            opened = props.get("open") == "true"
            facing = props.get("facing", "north")
            half = props.get("half", "bottom")
            if not opened:
                boxes.append((0.0, 0.8125, 0.0, 1.0, 1.0, 1.0) if half == "top" else (0.0, 0.0, 0.0, 1.0, 0.1875, 1.0))
            else:
                if facing == "north":
                    boxes.append((0.0, 0.0, 0.8125, 1.0, 1.0, 1.0))
                elif facing == "south":
                    boxes.append((0.0, 0.0, 0.0, 1.0, 1.0, 0.1875))
                elif facing == "west":
                    boxes.append((0.8125, 0.0, 0.0, 1.0, 1.0, 1.0))
                else:
                    boxes.append((0.0, 0.0, 0.0, 0.1875, 1.0, 1.0))
        elif short in ("iron_bars", "glass_pane") or short.endswith("_pane"):
            boxes.append((0.4375, 0.0, 0.4375, 0.5625, 1.0, 0.5625))
            if props.get("north") == "true":
                boxes.append((0.4375, 0.0, 0.0, 0.5625, 1.0, 0.5))
            if props.get("south") == "true":
                boxes.append((0.4375, 0.0, 0.5, 0.5625, 1.0, 1.0))
            if props.get("west") == "true":
                boxes.append((0.0, 0.0, 0.4375, 0.5, 1.0, 0.5625))
            if props.get("east") == "true":
                boxes.append((0.5, 0.0, 0.4375, 1.0, 1.0, 0.5625))
        elif short.endswith("_wall"):
            boxes.append((0.25, 0.0, 0.25, 0.75, 1.0, 0.75))
            for d, bb in [
                ("north", (0.3125, 0.0, 0.0, 0.6875, 0.875, 0.5)),
                ("south", (0.3125, 0.0, 0.5, 0.6875, 0.875, 1.0)),
                ("west", (0.0, 0.0, 0.3125, 0.5, 0.875, 0.6875)),
                ("east", (0.5, 0.0, 0.3125, 1.0, 0.875, 0.6875)),
            ]:
                if props.get(d, "none") != "none":
                    boxes.append(bb)
        elif short == "chain":
            axis = props.get("axis", "y")
            if axis == "x":
                boxes.append((0.0, 0.42, 0.42, 1.0, 0.58, 0.58))
            elif axis == "z":
                boxes.append((0.42, 0.42, 0.0, 0.58, 0.58, 1.0))
            else:
                boxes.append((0.42, 0.0, 0.42, 0.58, 1.0, 0.58))
        elif short in ("lantern", "soul_lantern"):
            hanging = props.get("hanging") == "true"
            y_base = 0.0625 if hanging else 0.0
            boxes.append((0.3125, y_base, 0.3125, 0.6875, y_base + 0.4375, 0.6875))
            if hanging:
                boxes.append((0.44, y_base + 0.4375, 0.44, 0.56, 1.0, 0.56))
        elif short == "end_rod":
            facing = props.get("facing", "up")
            if facing in ("east", "west"):
                boxes.append((0.0, 0.43, 0.43, 1.0, 0.57, 0.57))
            elif facing in ("north", "south"):
                boxes.append((0.43, 0.43, 0.0, 0.57, 0.57, 1.0))
            else:
                boxes.append((0.43, 0.0, 0.43, 0.57, 1.0, 0.57))
        elif short.endswith("_wall_sign"):
            facing = props.get("facing", "north")
            if facing == "north":
                boxes.append((0.0, 0.28, 0.92, 1.0, 0.78, 1.0))
            elif facing == "south":
                boxes.append((0.0, 0.28, 0.0, 1.0, 0.78, 0.08))
            elif facing == "west":
                boxes.append((0.92, 0.28, 0.0, 1.0, 0.78, 1.0))
            else:
                boxes.append((0.0, 0.28, 0.0, 0.08, 0.78, 1.0))
        elif short.endswith("_carpet") or short.endswith("_pressure_plate"):
            boxes.append((0.06, 0.0, 0.06, 0.94, 0.0625, 0.94))
        elif short.endswith("_button"):
            boxes.append((0.35, 0.0, 0.35, 0.65, 0.125, 0.65))
        elif short.endswith("_fence"):
            boxes.append((0.375, 0.0, 0.375, 0.625, 1.0, 0.625))
        elif short.endswith("_door"):
            facing = props.get("facing", "north")
            if facing == "north":
                boxes.append((0.0, 0.0, 0.8125, 1.0, 1.0, 1.0))
            elif facing == "south":
                boxes.append((0.0, 0.0, 0.0, 1.0, 1.0, 0.1875))
            elif facing == "west":
                boxes.append((0.8125, 0.0, 0.0, 1.0, 1.0, 1.0))
            else:
                boxes.append((0.0, 0.0, 0.0, 0.1875, 1.0, 1.0))
        elif "glass" in short:
            boxes.append((0.0, 0.0, 0.0, 1.0, 1.0, 1.0))
        else:
            boxes.append((0.1, 0.0, 0.1, 0.9, 0.9, 0.9))

        for bx0, by0, bz0, bx1, by1, bz1 in boxes:
            for pts, uv, n, tex in _box_faces(bx0, by0, bz0, bx1, by1, bz1, tex_fn):
                quads.append((pts + origin, uv, n, tex, emissive, 0.94))

    return quads, lights


def clip_poly_near(pts_cam: np.ndarray, uvs: np.ndarray, near: float = 0.15):
    """Clip a 3D polygon in camera space against z >= near."""
    out_p = []
    out_u = []
    n = len(pts_cam)
    for i in range(n):
        p0, u0 = pts_cam[i], uvs[i]
        p1, u1 = pts_cam[(i + 1) % n], uvs[(i + 1) % n]
        in0 = p0[2] >= near
        in1 = p1[2] >= near
        if in0:
            out_p.append(p0)
            out_u.append(u0)
        if in0 != in1:
            t = (near - p0[2]) / (p1[2] - p0[2])
            out_p.append(p0 + t * (p1 - p0))
            out_u.append(u0 + t * (u1 - u0))
    if len(out_p) < 3:
        return None, None
    return np.array(out_p, dtype=np.float32), np.array(out_u, dtype=np.float32)


def render_view(
    quads: list,
    lights: list,
    eye: tuple[float, float, float],
    target: tuple[float, float, float],
    size: tuple[int, int] = (720, 440),
    fov_deg: float = 78.0,
    ambient: float = 0.34,
    fog_color: tuple[int, int, int] = (18, 21, 24),
    fog_dist: float = 28.0,
    label: str = "",
) -> Image.Image:
    w, h = size
    eye_v = np.array(eye, dtype=np.float32)
    tgt_v = np.array(target, dtype=np.float32)
    fwd = tgt_v - eye_v
    fwd /= max(1e-6, np.linalg.norm(fwd))
    world_up = np.array([0.0, 1.0, 0.0], dtype=np.float32)
    right = np.cross(fwd, world_up)
    if np.linalg.norm(right) < 1e-4:
        right = np.array([1.0, 0.0, 0.0], dtype=np.float32)
    else:
        right /= np.linalg.norm(right)
    up = np.cross(right, fwd)
    up /= np.linalg.norm(up)

    # Camera basis: cam_x = right, cam_y = up, cam_z = fwd
    basis = np.stack([right, up, fwd], axis=0)  # (3, 3)
    f_len = (0.5 * w) / math.tan(math.radians(fov_deg) * 0.5)
    cx, cy = w * 0.5, h * 0.5

    frame = np.full((h, w, 3), fog_color, dtype=np.uint8)
    zbuf = np.full((h, w), np.inf, dtype=np.float32)
    fog_arr = np.array(fog_color, dtype=np.float32)

    # Pre-pack lights for vectorized shading per face center
    if lights:
        l_pos = np.stack([lp for lp, _, _ in lights], axis=0)      # (L, 3)
        l_col = np.stack([lc for _, lc, _ in lights], axis=0)      # (L, 3)
        l_rad = np.array([lr for _, _, lr in lights], dtype=np.float32)  # (L,)
    else:
        l_pos = None

    for pts, uv, normal, tex, emissive, ao in quads:
        center = pts.mean(axis=0)
        to_eye = eye_v - center
        # Backface cull (single-sided faces)
        if float(np.dot(normal, to_eye)) <= 1e-4:
            continue

        pts_cam = (pts - eye_v) @ basis.T
        if np.all(pts_cam[:, 2] < 0.15):
            continue
        if np.any(pts_cam[:, 2] < 0.15):
            pts_cam, uv_c = clip_poly_near(pts_cam, uv, 0.15)
            if pts_cam is None:
                continue
        else:
            uv_c = uv

        # Compute face lighting (directional + AO + local point lights)
        if emissive > 0.5:
            light_rgb = np.array([1.25, 1.22, 1.15], dtype=np.float32)
        else:
            # Subtle directional tint: ceiling slightly darker, floor brighter, walls medium
            dir_f = 1.0 if normal[1] > 0.5 else (0.76 if normal[1] < -0.5 else (0.88 if abs(normal[0]) > 0.5 else 0.94))
            base_l = ambient * dir_f * ao
            light_rgb = np.array([base_l, base_l * 1.02, base_l * 1.05], dtype=np.float32)
            if l_pos is not None:
                vec = l_pos - center[None, :]
                dist2 = np.sum(vec * vec, axis=1)
                dist = np.sqrt(dist2) + 1e-4
                ndotl = np.maximum(0.18, np.sum(vec * normal[None, :], axis=1) / dist)
                atten = np.maximum(0.0, 1.0 - dist / l_rad)
                atten = (atten * atten) * ndotl * 0.95 * ao
                light_rgb += np.sum(l_col * atten[:, None], axis=0)
            light_rgb = np.clip(light_rgb, 0.08, 1.35)

        # Project vertices
        inv_z = 1.0 / pts_cam[:, 2]
        sx = cx + pts_cam[:, 0] * f_len * inv_z
        sy = cy - pts_cam[:, 1] * f_len * inv_z
        if sx.max() < 0 or sx.min() >= w or sy.max() < 0 or sy.min() >= h:
            continue

        th, tw = tex.shape[:2]
        # Fan triangulate clipped polygon
        for k in range(1, len(pts_cam) - 1):
            idx = (0, k, k + 1)
            tx0, tx1, tx2 = sx[idx[0]], sx[idx[1]], sx[idx[2]]
            ty0, ty1, ty2 = sy[idx[0]], sy[idx[1]], sy[idx[2]]
            x_min = max(0, int(math.floor(min(tx0, tx1, tx2))))
            x_max = min(w - 1, int(math.ceil(max(tx0, tx1, tx2))))
            y_min = max(0, int(math.floor(min(ty0, ty1, ty2))))
            y_max = min(h - 1, int(math.ceil(max(ty0, ty1, ty2))))
            if x_max < x_min or y_max < y_min:
                continue
            den = (ty1 - ty2) * (tx0 - tx2) + (tx2 - tx1) * (ty0 - ty2)
            if abs(den) < 1e-5:
                continue

            xs = np.arange(x_min, x_max + 1, dtype=np.float32) + 0.5
            ys = np.arange(y_min, y_max + 1, dtype=np.float32) + 0.5
            xx, yy = np.meshgrid(xs, ys)
            a = ((ty1 - ty2) * (xx - tx2) + (tx2 - tx1) * (yy - ty2)) / den
            b = ((ty2 - ty0) * (xx - tx2) + (tx0 - tx2) * (yy - ty2)) / den
            c = 1.0 - a - b
            inside = (a >= -1e-4) & (b >= -1e-4) & (c >= -1e-4)
            if not inside.any():
                continue

            iz0, iz1, iz2 = inv_z[idx[0]], inv_z[idx[1]], inv_z[idx[2]]
            iz = a * iz0 + b * iz1 + c * iz2
            z = 1.0 / np.maximum(iz, 1e-5)
            z_slice = zbuf[y_min:y_max + 1, x_min:x_max + 1]
            vis = inside & (z < z_slice)
            if not vis.any():
                continue

            # Perspective-correct UV interpolation
            u_num = a * (uv_c[idx[0], 0] * iz0) + b * (uv_c[idx[1], 0] * iz1) + c * (uv_c[idx[2], 0] * iz2)
            v_num = a * (uv_c[idx[0], 1] * iz0) + b * (uv_c[idx[1], 1] * iz1) + c * (uv_c[idx[2], 1] * iz2)
            uu = np.mod(u_num * z, 1.0)
            vv = np.mod(v_num * z, 1.0)
            px = np.clip((uu * tw).astype(np.int32), 0, tw - 1)
            py = np.clip((vv * th).astype(np.int32), 0, th - 1)
            samp = tex[py, px]
            vis &= samp[:, :, 3] > 32
            if not vis.any():
                continue

            rgb = samp[:, :, :3].astype(np.float32) * light_rgb[None, None, :]
            fog_f = np.clip((z - 4.0) / fog_dist, 0.0, 0.55)
            rgb = rgb * (1.0 - fog_f[:, :, None]) + fog_arr[None, None, :] * fog_f[:, :, None]
            out_rgb = np.clip(rgb, 0, 255).astype(np.uint8)

            f_slice = frame[y_min:y_max + 1, x_min:x_max + 1]
            f_slice[vis] = out_rgb[vis]
            z_slice[vis] = z[vis]

    im = Image.fromarray(frame)
    if label:
        d = ImageDraw.Draw(im)
        try:
            font = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 15)
        except Exception:
            font = ImageFont.load_default()
        d.rectangle((0, 0, w, 26), fill=(16, 19, 23))
        d.text((10, 4), label, font=font, fill=(240, 226, 194))
    return im


def make_contact_sheet(images: list[Image.Image], cols: int = 2, title: str = "") -> Image.Image:
    w, h = images[0].size
    rows = math.ceil(len(images) / cols)
    head = 36 if title else 0
    pad = 8
    sheet = Image.new("RGB", (cols * (w + pad) + pad, head + rows * (h + pad) + pad), (14, 16, 20))
    draw = ImageDraw.Draw(sheet)
    if title:
        try:
            font = ImageFont.truetype("C:/Windows/Fonts/arialbd.ttf", 20)
        except Exception:
            font = ImageFont.load_default()
        draw.text((12, 7), title, font=font, fill=(242, 212, 146))
    for i, im in enumerate(images):
        c, r = i % cols, i // cols
        sheet.paste(im, (pad + c * (w + pad), head + pad + r * (h + pad)))
    return sheet


# Standard camera presets for Granit rooms (eye-level & cutaway views)
GRANIT_CAMERAS = {
    "granit_upper": {
        "title": "Гранит — Верхний этаж (Y73): Оружейная, Столовая, Зал, Склад",
        "views": [
            {
                "label": "1. Оружейная — взгляд от входа на дверь хранилища и КХО",
                "bounds": (-5498, -5478, 72, 80, 2120, 2136),
                "eye": (-5481.6, 74.65, 2131.5),
                "target": (-5495.5, 74.5, 2127.5),
            },
            {
                "label": "2. Оружейная — разрез сверху (без потолка Y<=76)",
                "bounds": (-5498, -5478, 72, 76, 2120, 2136),
                "eye": (-5481.5, 81.5, 2135.5),
                "target": (-5489.5, 73.5, 2127.0),
                "max_y_clip": 76,
            },
            {
                "label": "3. Столовая — взгляд от входа к линии раздачи и кухне",
                "bounds": (-5467, -5445, 72, 79, 2125, 2149),
                "eye": (-5462.5, 74.7, 2145.5),
                "target": (-5454.0, 74.3, 2130.0),
            },
            {
                "label": "4. Столовая — разрез сверху (без потолка Y<=76)",
                "bounds": (-5466, -5446, 72, 76, 2126, 2148),
                "eye": (-5448.5, 81.5, 2146.5),
                "target": (-5457.5, 73.5, 2134.0),
                "max_y_clip": 76,
            },
            {
                "label": "5. Северный склад — взгляд от входа из оружейной",
                "bounds": (-5497, -5479, 72, 80, 2104, 2123),
                "eye": (-5489.0, 74.65, 2121.0),
                "target": (-5487.5, 74.3, 2108.0),
            },
            {
                "label": "6. Главный зал и спуск — изнутри портала к рампе",
                "bounds": (-5482, -5466, 66, 81, 2110, 2156),
                "eye": (-5474.0, 75.2, 2150.5),
                "target": (-5474.0, 71.5, 2122.0),
            },
        ],
    },
    "granit_lower": {
        "title": "Гранит — Нижний этаж (Y67): Гараж, Узел связи, Дежурка, Дизельная",
        "views": [
            {
                "label": "1. Гараж — от ворот на оба УРАЛа и потолочную ферму",
                "bounds": (-5469, -5446, 66, 75, 2080, 2107),
                "eye": (-5465.2, 69.2, 2103.5),
                "target": (-5453.0, 68.8, 2087.0),
            },
            {
                "label": "2. Гараж — ремонтная стена и проход между машинами",
                "bounds": (-5469, -5446, 66, 75, 2080, 2107),
                "eye": (-5457.5, 68.8, 2102.5),
                "target": (-5457.5, 68.5, 2082.0),
            },
            {
                "label": "3. Узел связи — от входа на пульты, стойки и архив",
                "bounds": (-5468, -5450, 66, 73, 2106, 2120),
                "eye": (-5465.0, 68.75, 2111.5),
                "target": (-5453.5, 68.3, 2113.5),
            },
            {
                "label": "4. Дежурная смена — от входа на койки, шкафы и стол",
                "bounds": (-5496, -5480, 66, 73, 2078, 2097),
                "eye": (-5482.5, 68.7, 2089.5),
                "target": (-5493.0, 68.2, 2086.0),
            },
            {
                "label": "5. Дизельная — от входа на агрегаты, трубы и щиты",
                "bounds": (-5466, -5450, 66, 73, 2067, 2081),
                "eye": (-5459.0, 68.75, 2078.8),
                "target": (-5457.0, 68.3, 2069.5),
            },
            {
                "label": "6. Нижний коридор — вид на гермозатвор и коммуникации",
                "bounds": (-5481, -5467, 66, 74, 2067, 2116),
                "eye": (-5474.0, 68.8, 2106.0),
                "target": (-5474.0, 68.8, 2069.0),
            },
        ],
    },
    "granit_lower_cutaway": {
        "title": "Гранит — Нижний этаж: разрезы без потолка (планировка и кластеры)",
        "views": [
            {
                "label": "1. Узел связи — разрез сверху (Y<=70)",
                "bounds": (-5468, -5450, 66, 70, 2106, 2120),
                "eye": (-5465.5, 76.5, 2118.5),
                "target": (-5457.0, 67.5, 2112.0),
                "max_y_clip": 70,
            },
            {
                "label": "2. Дежурная смена — разрез сверху (Y<=70)",
                "bounds": (-5496, -5480, 66, 70, 2078, 2097),
                "eye": (-5481.5, 77.5, 2095.5),
                "target": (-5489.0, 67.5, 2086.5),
                "max_y_clip": 70,
            },
            {
                "label": "3. Дизельная — разрез сверху (Y<=70)",
                "bounds": (-5466, -5450, 66, 70, 2067, 2081),
                "eye": (-5464.5, 76.5, 2079.5),
                "target": (-5457.0, 67.5, 2073.0),
                "max_y_clip": 70,
            },
            {
                "label": "4. Гараж — разрез сверху (Y<=72)",
                "bounds": (-5469, -5446, 66, 72, 2080, 2107),
                "eye": (-5467.0, 82.0, 2105.5),
                "target": (-5456.0, 68.0, 2092.0),
                "max_y_clip": 72,
            },
        ],
    },
    "granit_vault": {
        "title": "Гранит — Спецхранилище (Y73): вид от двери, на сейф и разрез",
        "views": [
            {
                "label": "1. Взгляд от двери спецхранилища на золотой сейф (восток → запад)",
                "bounds": (-5516, -5495, 72, 80, 2120, 2136),
                "eye": (-5497.6, 74.65, 2128.5),
                "target": (-5513.5, 74.5, 2128.5),
            },
            {
                "label": "2. Взгляд от золотого сейфа обратно к двери хранилища (запад → восток)",
                "bounds": (-5516, -5495, 72, 80, 2120, 2136),
                "eye": (-5511.2, 74.65, 2126.5),
                "target": (-5496.5, 74.5, 2129.0),
            },
            {
                "label": "3. Крупный план ниши золотого сейфа и флангов",
                "bounds": (-5516, -5503, 72, 80, 2120, 2136),
                "eye": (-5505.5, 74.7, 2131.5),
                "target": (-5513.5, 74.4, 2127.5),
            },
            {
                "label": "4. Спецхранилище — разрез сверху (без потолка Y<=76)",
                "bounds": (-5516, -5495, 72, 76, 2120, 2136),
                "eye": (-5497.5, 82.0, 2134.5),
                "target": (-5506.0, 73.5, 2128.0),
                "max_y_clip": 76,
            },
        ],
    },
    "granit_courtyard": {
        "title": "Гранит — Двор и входной портал (Y73)",
        "views": [
            {
                "label": "1. Общий вид двора с юга на портал Гранита",
                "bounds": (-5497, -5448, 72, 85, 2150, 2208),
                "eye": (-5474.0, 77.5, 2203.0),
                "target": (-5474.0, 74.5, 2158.0),
            },
            {
                "label": "2. Левый фланг разгрузки и оборонительный рубеж",
                "bounds": (-5497, -5464, 72, 82, 2154, 2196),
                "eye": (-5473.0, 75.5, 2188.0),
                "target": (-5488.0, 74.0, 2167.0),
            },
            {
                "label": "3. Правый фланг: пост снабжения и караулка",
                "bounds": (-5478, -5448, 72, 82, 2154, 2202),
                "eye": (-5473.0, 75.5, 2184.0),
                "target": (-5456.0, 74.2, 2170.0),
            },
            {
                "label": "4. Караульный пост и выезд со двора",
                "bounds": (-5484, -5448, 72, 82, 2174, 2208),
                "eye": (-5474.0, 75.5, 2176.0),
                "target": (-5458.0, 74.2, 2194.0),
            },
        ],
    },
    "b12_interior": {
        "title": "Лесной бункер Б-12 (Y65): коридор, связь, медблок, спальня, дизельная, разрез",
        "views": [
            {
                "label": "1. Центральный коридор и вход от вертикальной шахты (Z 2794 -> 2766)",
                "bounds": (-5544, -5532, 64, 70, 2766, 2808),
                "eye": (-5538.0, 66.7, 2795.5),
                "target": (-5538.0, 66.4, 2770.0),
            },
            {
                "label": "2. Пост связи и архив (X -5554..-5541, Z 2779..2791)",
                "bounds": (-5554, -5541, 64, 70, 2779, 2791),
                "eye": (-5542.5, 66.7, 2786.5),
                "target": (-5552.0, 66.3, 2783.5),
            },
            {
                "label": "3. Столовая и медблок (X -5554..-5541, Z 2766..2779)",
                "bounds": (-5554, -5541, 64, 70, 2766, 2779),
                "eye": (-5542.5, 66.7, 2773.0),
                "target": (-5552.0, 66.2, 2771.5),
            },
            {
                "label": "4. Дежурная спальня (X -5535..-5522, Z 2780..2791)",
                "bounds": (-5535, -5522, 64, 70, 2780, 2791),
                "eye": (-5533.8, 66.7, 2785.5),
                "target": (-5524.0, 66.2, 2786.0),
            },
            {
                "label": "5. Склад снабжения и дизельная (X -5535..-5522, Z 2766..2780)",
                "bounds": (-5535, -5522, 64, 70, 2766, 2780),
                "eye": (-5533.8, 66.7, 2773.5),
                "target": (-5524.0, 66.2, 2772.0),
            },
            {
                "label": "6. Б-12 — общий разрез сверху без потолка (Y<=67)",
                "bounds": (-5554, -5522, 64, 67, 2766, 2794),
                "eye": (-5538.0, 88.0, 2804.0),
                "target": (-5538.0, 65.5, 2778.0),
                "max_y_clip": 67,
            },
        ],
    },
    "nii_ground": {
        "title": "НИИ Агропром — Двор, северный фасад и 1-й этаж v2 (Y70..85)",
        "views": [
            {
                "label": "1. Внутренний двор НИИ — взгляд из центра двора на западный корпус и погрузку",
                "bounds": (-5148, -5080, 70, 87, 2345, 2395),
                "eye": (-5096.0, 74.2, 2380.0),
                "target": (-5134.0, 73.2, 2362.0),
            },
            {
                "label": "2. Западный корпус (Склад оборудования) — изнутри",
                "bounds": (-5148, -5133, 70, 77, 2351, 2362),
                "eye": (-5136.0, 72.7, 2356.5),
                "target": (-5146.0, 72.0, 2355.5),
            },
            {
                "label": "3. Западный корпус (Экспедиция) — изнутри",
                "bounds": (-5148, -5133, 70, 77, 2362, 2372),
                "eye": (-5136.0, 72.7, 2366.5),
                "target": (-5146.0, 72.0, 2368.5),
            },
            {
                "label": "4. Котельная у дымовой трубы (3 топки, генератор, трубы)",
                "bounds": (-5093, -5082, 70, 76, 2339, 2352),
                "eye": (-5087.5, 72.7, 2350.5),
                "target": (-5087.5, 72.0, 2343.5),
            },
            {
                "label": "5. Северное крыло (Лаборатория подготовки проб) — без низких балок",
                "bounds": (-5069, -5047, 70, 76, 2347, 2360),
                "eye": (-5050.5, 72.7, 2355.5),
                "target": (-5064.0, 72.0, 2351.5),
            },
            {
                "label": "6. Южное крыло (Архив НИИ) — картотеки, сейфы и стол чтения",
                "bounds": (-5080, -5069, 70, 76, 2393, 2407),
                "eye": (-5072.0, 72.7, 2395.5),
                "target": (-5077.0, 72.0, 2403.0),
            },
        ],
    },
    "nii_upper_and_dno": {
        "title": "НИИ Агропром — Ремонт, Метрология v2 и подземка «Протокол ДНО»",
        "views": [
            {
                "label": "1. Мастерская ремонта приборов КИПиА (Y71)",
                "bounds": (-5093, -5082, 70, 76, 2352, 2370),
                "eye": (-5087.5, 72.7, 2368.0),
                "target": (-5088.0, 72.0, 2356.0),
            },
            {
                "label": "2. Подземка «Протокол ДНО» — вид по кольцу на ядро (Y63.7)",
                "bounds": (-5192, -5149, 60, 67, 2344, 2370),
                "eye": (-5168.5, 63.7, 2348.5),
                "target": (-5178.0, 63.2, 2357.0),
            },
            {
                "label": "3. Подземка «Протокол ДНО» — разрез сверху (Y<=64)",
                "bounds": (-5192, -5149, 60, 64, 2344, 2370),
                "eye": (-5170.0, 82.0, 2374.0),
                "target": (-5171.0, 62.0, 2356.0),
                "max_y_clip": 64,
            },
            {
                "label": "4. Метрологическая мастерская v2 (ровный потолок Y73 + калибровочный остров)",
                "bounds": (-5118, -5104, 69, 74, 2341, 2363),
                "eye": (-5113.5, 71.6, 2360.0),
                "target": (-5111.0, 71.0, 2346.0),
            },
        ],
    },
    "agroprom_anomalies": {
        "title": "Аномальные зоны Агропрома — Грозовой холм, Чёрные воронки, Карусель, Кисель, Западное болото",
        "views": [
            {
                "label": "1. Грозовой холм (Электра) — КТП, пробои в ложбине и опора ЛЭП",
                "bounds": (-5055, -4978, 62, 88, 2208, 2268),
                "eye": (-5016.0, 75.0, 2266.0),
                "target": (-5016.0, 68.0, 2224.0),
            },
            {
                "label": "2. Чёрные воронки (Чёрная дыра) — 24 провала, трубы и северный рубеж",
                "bounds": (-5044, -4968, 55, 78, 2684, 2728),
                "eye": (-5005.0, 78.0, 2685.0),
                "target": (-5003.0, 62.0, 2710.0),
            },
            {
                "label": "3. Карусель — ретекстурированное гало, воронка и стальная вышка",
                "bounds": (-4938, -4845, 75, 98, 2530, 2606),
                "eye": (-4912.0, 89.0, 2602.0),
                "target": (-4888.0, 82.0, 2560.0),
            },
            {
                "label": "4. Кисель — коллектор-слив, бочки и очищенное от профлиста болото",
                "bounds": (-5318, -5286, 65, 76, 2398, 2442),
                "eye": (-5308.0, 75.5, 2438.0),
                "target": (-5297.0, 69.5, 2405.0),
            },
            {
                "label": "5. Западное болото — затопленная насосная будка на сваях (Узел A)",
                "bounds": (-5554, -5536, 63, 74, 2394, 2414),
                "eye": (-5538.0, 72.5, 2412.0),
                "target": (-5544.0, 67.5, 2403.0),
            },
            {
                "label": "6. Западное болото — разорванная переправа-гать и стоянка (Узел B)",
                "bounds": (-5556, -5526, 63, 74, 2496, 2516),
                "eye": (-5530.0, 73.0, 2514.0),
                "target": (-5544.0, 66.5, 2505.5),
            },
        ],
    },
}


def render_preset(world_path: Path, preset_name: str, out_path: Path, width: int = 640, height: int = 400):
    preset = GRANIT_CAMERAS[preset_name]
    view = WorldView(world_path)
    assets = AssetBank(tex_res=32)
    try:
        imgs = []
        for idx, v in enumerate(preset["views"]):
            quads, lights = build_scene_geometry(view, assets, v["bounds"], max_y_clip=v.get("max_y_clip"))
            # Outdoor views get brighter ambient sunlight
            is_outdoor = (
                preset_name in ("granit_courtyard", "agroprom_anomalies")
                or (preset_name == "nii_ground" and idx == 0)
            )
            im = render_view(
                quads, lights, v["eye"], v["target"],
                size=(width, height),
                ambient=0.72 if is_outdoor else 0.36,
                fog_color=(112, 120, 128) if is_outdoor else (18, 21, 24),
                fog_dist=55.0 if is_outdoor else 26.0,
                label=v["label"],
            )
            imgs.append(im)
        sheet = make_contact_sheet(imgs, cols=2, title=preset["title"])
        out_path.parent.mkdir(parents=True, exist_ok=True)
        sheet.save(out_path)
        print(f"Saved {out_path} ({sheet.size[0]}x{sheet.size[1]}, {len(imgs)} views)")
    finally:
        assets.close()


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--world", type=Path, default=WORLD_DEFAULT)
    p.add_argument("--preset", choices=list(GRANIT_CAMERAS.keys()), required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--width", type=int, default=640)
    p.add_argument("--height", type=int, default=400)
    args = p.parse_args()
    render_preset(args.world, args.preset, args.out, args.width, args.height)


if __name__ == "__main__":
    main()
