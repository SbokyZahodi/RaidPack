"""Generates bespoke blister textures and JSON models for Project Y detox tablets."""
from __future__ import annotations

import json
import random
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
MED_ASSETS = ROOT / "mods" / "07-project-y-medical" / "src" / "main" / "resources" / "assets" / "examplemod"
TEX_DIR = MED_ASSETS / "textures" / "item"
ITEM_MODEL_DIR = MED_ASSETS / "models" / "item"
BLISTER_MODEL_DIR = ITEM_MODEL_DIR / "medical"
SOURCE_PREVIEW_DIR = Path(__file__).resolve().parent / "textures"

REMOVED_TABLETS = ("thermo_coolant_tablets", "radioprotector_tablets")

TABLETS = {
    # Antirad takes the dark gunmetal + crimson-amber + gold-pill look of the former radioprotector.
    "antirad_tablets": {
        "foil": (152, 154, 160),
        "accent": (184, 59, 59),
        "tablet": (230, 197, 126),
    },
    "bio_sorbent_tablets": {
        "foil": (168, 178, 170),
        "accent": (58, 158, 102),
        "tablet": (78, 90, 84),
    },
    # Psi-blockade ("Пси-блокада"): metallic blister with distinctly red tablets (both in pack and loose).
    "psi_blocker_tablets": {
        "foil": (182, 188, 196),
        "accent": (196, 44, 50),
        "tablet": (216, 44, 54),
    },
}


def clamp_rgb(r: float, g: float, b: float) -> tuple[int, int, int, int]:
    return (
        max(0, min(255, int(round(r)))),
        max(0, min(255, int(round(g)))),
        max(0, min(255, int(round(b)))),
        255,
    )


def make_foil(base: tuple[int, int, int], seed: int) -> Image.Image:
    rng = random.Random(seed)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            grain = rng.randint(-9, 9)
            bevel = 8 if (x == 0 or y == 0) else (-10 if (x == 15 or y == 15) else 0)
            ridge = 4 if (x + y) % 4 == 0 else -2
            delta = grain + bevel + ridge
            img.putpixel((x, y), clamp_rgb(base[0] + delta, base[1] + delta, base[2] + delta))
    return img


def make_accent(base: tuple[int, int, int], seed: int) -> Image.Image:
    rng = random.Random(seed + 101)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            grain = rng.randint(-6, 6)
            stripe = 10 if y in (5, 6, 9, 10) else 0
            edge = -14 if (y == 0 or y == 15) else 0
            delta = grain + stripe + edge
            img.putpixel((x, y), clamp_rgb(base[0] + delta, base[1] + delta, base[2] + delta))
    return img


def make_tablet(base: tuple[int, int, int], seed: int) -> Image.Image:
    rng = random.Random(seed + 202)
    img = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            grain = rng.randint(-5, 5)
            score = -18 if y in (7, 8) else 0
            highlight = 10 if (x < 6 and y < 6) else (-8 if (x > 12 or y > 12) else 0)
            delta = grain + score + highlight
            img.putpixel((x, y), clamp_rgb(base[0] + delta, base[1] + delta, base[2] + delta))
    return img


def write_json(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def cleanup_removed() -> None:
    for item_id in REMOVED_TABLETS:
        for folder in (TEX_DIR, SOURCE_PREVIEW_DIR):
            for name in (f"blister_{item_id}_foil.png", f"blister_{item_id}_accent.png", f"tablet_{item_id}.png"):
                p = folder / name
                if p.exists():
                    p.unlink()
        item_model = ITEM_MODEL_DIR / f"{item_id}.json"
        if item_model.exists():
            item_model.unlink()
        for variant in ("body", "body_left", "cell", "cell_left"):
            blister_model = BLISTER_MODEL_DIR / f"{item_id}_blister_{variant}.json"
            if blister_model.exists():
                blister_model.unlink()


def main() -> None:
    TEX_DIR.mkdir(parents=True, exist_ok=True)
    SOURCE_PREVIEW_DIR.mkdir(parents=True, exist_ok=True)
    cleanup_removed()

    for idx, (item_id, palette) in enumerate(TABLETS.items()):
        seed = 1337 + idx * 97
        foil_name = f"blister_{item_id}_foil"
        accent_name = f"blister_{item_id}_accent"
        tablet_name = f"tablet_{item_id}"

        foil_img = make_foil(palette["foil"], seed)
        accent_img = make_accent(palette["accent"], seed)
        tablet_img = make_tablet(palette["tablet"], seed)

        for folder in (TEX_DIR, SOURCE_PREVIEW_DIR):
            foil_img.save(folder / f"{foil_name}.png")
            accent_img.save(folder / f"{accent_name}.png")
            tablet_img.save(folder / f"{tablet_name}.png")

        textures = {
            "tablet": f"examplemod:item/{tablet_name}",
            "particle": f"examplemod:item/{foil_name}",
            "accent": f"examplemod:item/{accent_name}",
            "foil": f"examplemod:item/{foil_name}",
        }

        write_json(ITEM_MODEL_DIR / f"{item_id}.json", {
            "parent": "examplemod:item/caffeine_tablets",
            "textures": textures,
        })

        for variant in ("body", "body_left", "cell", "cell_left"):
            write_json(BLISTER_MODEL_DIR / f"{item_id}_blister_{variant}.json", {
                "parent": f"examplemod:item/medical/caffeine_blister_{variant}",
                "textures": textures,
            })

    print(f"Generated textures and models for {len(TABLETS)} tablet packs and removed unused ones.")


if __name__ == "__main__":
    main()
