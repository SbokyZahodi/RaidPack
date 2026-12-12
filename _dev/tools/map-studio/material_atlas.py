"""Build a visual contact-sheet atlas and metadata index for STALKER_X256_PACK blocks.

Reads textures directly from the project's adapted resource pack without
modifying the world or game files. Generates reviewable contact sheets so AI
builders can see what every vanilla block actually looks like in-game, plus
an index JSON with average color, brightness, variance, and alpha flags.
"""
from __future__ import annotations

import argparse
import io
import json
import math
import zipfile
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

REPO_ROOT = Path(__file__).resolve().parents[3]
DEFAULT_PACK = REPO_ROOT / "_dev/modpack/overrides/resourcepacks/STALKER_X256_PACK_1.20.1_Adapted.zip"
DEFAULT_OUT = REPO_ROOT / "_dev/docs/workflow/stalker-materials"

# Skip non-architectural sprite/crop/particle textures to keep sheets focused on buildable blocks.
SKIP_SUBSTRINGS = (
    "sapling", "stage", "flower", "tulip", "orchid", "poppy", "dandelion", "allium",
    "bluet", "daisy", "lily", "cornflower", "bush", "fern", "grass_block_snow",
    "destroy_stage", "fire_", "water_", "lava_", "portal", "kelp", "seagrass",
    "coral", "pickle", "stem", "vine", "mushroom", "cactus", "sugar_cane",
    "wheat", "carrot", "potato", "beetroot", "cocoa", "nether_wart", "chorus",
    "cake", "candle", "egg", "command_block", "structure_block", "jigsaw",
    "debug", "frosted_ice", "powder_snow", "amethyst", "sculk", "dripstone",
    "azalea", "spore", "dripleaf", "glow_lichen", "moss_", "hanging_roots",
    "redstone_dust", "repeater", "comparator", "tripwire", "torch", "lantern",
    "campfire", "rail", "bell", "brewing", "cauldron", "composter", "enchanting",
    "end_portal", "lectern", "respawn", "shulker", "turtle", "beehive", "bee_nest",
    "bamboo", "bell_", "flower_pot", "lever", "piston", "hopper", "daylight",
)

# Priority architectural categories for clean grouping on sheets.
CATEGORY_RULES = [
    ("concrete_stone_brick", (
        "stone", "brick", "cobble", "andesite", "diorite", "granite", "concrete",
        "deepslate", "basalt", "blackstone", "tuff", "calcite", "mud", "clay",
        "sandstone", "quartz", "prismarine", "purpur", "end_stone", "netherrack",
        "obsidian", "bedrock", "gravel", "sand", "dirt", "podzol", "mycelium",
    )),
    ("terracotta_wool_plaster", (
        "terracotta", "wool", "glazed", "carpet", "snow", "bone", "sponge",
    )),
    ("metal_industrial_ores", (
        "iron", "gold", "copper", "diamond", "emerald", "lapis", "redstone_block",
        "coal", "netherite", "anvil", "chain", "bars", "blast_furnace", "furnace",
        "smoker", "dispenser", "dropper", "observer", "smithing", "grindstone",
        "stonecutter", "lodestone", "target", "tnt", "ore", "raw_", "beacon",
        "sea_lantern", "glowstone", "redstone_lamp", "shroomlight", "ochre", "pearlescent", "verdant",
    )),
    ("wood_doors_glass_decor", (
        "planks", "log", "wood", "door", "trapdoor", "glass", "bookshelf",
        "crafting", "barrel", "chest", "loom", "cartography", "fletching",
        "jukebox", "note_block", "hay", "dried_kelp", "melon", "pumpkin", "wool",
        "scaffolding", "ladder", "cobweb", "ice", "slime", "honey",
    )),
]


def classify(stem: str) -> str:
    for cat, keys in CATEGORY_RULES:
        if any(k in stem for k in keys):
            return cat
    return "other"


def is_buildable(stem: str) -> bool:
    if any(s in stem for s in SKIP_SUBSTRINGS):
        return False
    return True


def load_font(size: int, bold: bool = False):
    name = "arialbd.ttf" if bold else "arial.ttf"
    try:
        return ImageFont.truetype(f"C:/Windows/Fonts/{name}", size)
    except Exception:
        return ImageFont.load_default()


def build_atlas(pack_path: Path, out_dir: Path, cols: int = 8, rows_per_sheet: int = 8, tile: int = 128):
    out_dir.mkdir(parents=True, exist_ok=True)
    items = []
    with zipfile.ZipFile(pack_path) as zf:
        prefix = "assets/minecraft/textures/block/"
        entries = sorted(n for n in zf.namelist() if n.startswith(prefix) and n.endswith(".png"))
        for entry in entries:
            stem = Path(entry).stem
            if not is_buildable(stem):
                continue
            raw = zf.read(entry)
            im = Image.open(io.BytesIO(raw)).convert("RGBA")
            # Animated strip textures are tall; crop first square frame.
            w, h = im.size
            if h > w:
                im = im.crop((0, 0, w, w))
            arr = np.asarray(im, dtype=np.float32)
            alpha = arr[:, :, 3]
            opaque_mask = alpha > 16
            if opaque_mask.any():
                rgb = arr[:, :, :3][opaque_mask]
                mean_rgb = rgb.mean(axis=0)
                std_rgb = rgb.std(axis=0).mean()
            else:
                mean_rgb = np.array([0.0, 0.0, 0.0])
                std_rgb = 0.0
            luma = float(0.299 * mean_rgb[0] + 0.587 * mean_rgb[1] + 0.114 * mean_rgb[2])
            items.append({
                "stem": stem,
                "category": classify(stem),
                "size": [w, h],
                "mean_rgb": [round(float(c), 1) for c in mean_rgb],
                "luma": round(luma, 1),
                "detail_std": round(float(std_rgb), 1),
                "has_alpha": bool((alpha < 240).any()),
                "image": im.resize((tile, tile), Image.Resampling.LANCZOS),
            })

    # Sort by category, then stem
    cat_order = [c for c, _ in CATEGORY_RULES] + ["other"]
    items.sort(key=lambda it: (cat_order.index(it["category"]), it["stem"]))

    cell_w = tile + 28
    cell_h = tile + 42
    per_sheet = cols * rows_per_sheet
    font_title = load_font(22, bold=True)
    font_label = load_font(12, bold=False)
    font_small = load_font(10, bold=False)

    sheet_files = []
    for s_idx in range(0, len(items), per_sheet):
        chunk = items[s_idx:s_idx + per_sheet]
        n_rows = math.ceil(len(chunk) / cols)
        header_h = 46
        canvas = Image.new("RGB", (cols * cell_w + 20, header_h + n_rows * cell_h + 16), (22, 25, 29))
        draw = ImageDraw.Draw(canvas)
        sheet_num = s_idx // per_sheet + 1
        cats_here = sorted({it["category"] for it in chunk})
        draw.text(
            (14, 12),
            f"STALKER_X256 Block Atlas — Sheet {sheet_num:02d} ({', '.join(cats_here)})",
            font=font_title,
            fill=(235, 224, 198),
        )
        for i, it in enumerate(chunk):
            c = i % cols
            r = i // cols
            x = 10 + c * cell_w + 14
            y = header_h + r * cell_h + 4
            # Checkerboard under transparent textures
            if it["has_alpha"]:
                bg = Image.new("RGB", (tile, tile), (48, 52, 58))
                bd = ImageDraw.Draw(bg)
                for by in range(0, tile, 16):
                    for bx in range(0, tile, 16):
                        if ((bx // 16) + (by // 16)) % 2:
                            bd.rectangle((bx, by, bx + 15, by + 15), fill=(72, 76, 84))
                bg.paste(it["image"], (0, 0), it["image"])
                canvas.paste(bg, (x, y))
            else:
                canvas.paste(it["image"].convert("RGB"), (x, y))
            draw.rectangle((x - 1, y - 1, x + tile, y + tile), outline=(78, 86, 94), width=1)
            label = it["stem"]
            if len(label) > 21:
                label = label[:20] + "…"
            draw.text((x, y + tile + 4), label, font=font_label, fill=(232, 236, 240))
            meta = f"L:{int(it['luma'])} σ:{int(it['detail_std'])}" + (" α" if it["has_alpha"] else "")
            draw.text((x, y + tile + 20), meta, font=font_small, fill=(148, 160, 172))
        sheet_name = f"sheet-{sheet_num:02d}.webp"
        canvas.save(out_dir / sheet_name, format="WEBP", quality=88)
        sheet_files.append(sheet_name)

    index = {
        "resource_pack": str(pack_path.name),
        "count": len(items),
        "sheets": sheet_files,
        "textures": [
            {k: v for k, v in it.items() if k != "image"}
            for it in items
        ],
    }
    (out_dir / "index.json").write_text(json.dumps(index, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"Generated {len(sheet_files)} sheets for {len(items)} textures in {out_dir}")
    for sf in sheet_files:
        print(f"  - {sf}")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--pack", type=Path, default=DEFAULT_PACK)
    p.add_argument("--out", type=Path, default=DEFAULT_OUT)
    args = p.parse_args()
    build_atlas(args.pack, args.out)


if __name__ == "__main__":
    main()
