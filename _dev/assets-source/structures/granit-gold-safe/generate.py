"""Brass/gold re-skin of the ZCraft safe sfz_baoxiangui.

Sources extracted from Zcraft_Decorations-1.0.1.jar into this folder
(see README.md). Run from the project root:

    py -3 _dev/assets-source/structures/granit-gold-safe/generate.py
"""
from __future__ import annotations

import json
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
ASSETS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"
TEX_OUT = ASSETS / "textures/block/granit_gold_safe.png"
MODEL_OUT = ASSETS / "models/block/granit_gold_safe.json"
BLOCKSTATE_OUT = ASSETS / "blockstates/granit_gold_safe.json"

DARK = (32, 20, 7)
MID = (190, 138, 50)
LIGHT = (240, 198, 108)
HOT = (255, 228, 156)


def ramp(t: float):
    t = max(0.0, min(1.0, t))
    if t < 0.55:
        k = t / 0.55
        return tuple(round(DARK[i] + (MID[i] - DARK[i]) * k) for i in range(3))
    k = (t - 0.55) / 0.45
    return tuple(round(MID[i] + (LIGHT[i] - MID[i]) * k) for i in range(3))


def recolor():
    src = Image.open(HERE / "sfz_baoxiangui.texture.png").convert("RGB")
    px = src.load()
    out = Image.new("RGB", src.size)
    dst = out.load()
    for y in range(src.height):
        for x in range(src.width):
            r, g, b = px[x, y]
            lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
            t = max(0.0, min(1.0, (lum * 255.0 - 12.0) / 85.0)) ** 0.8
            col = ramp(t)
            # soft top-light and a little original tooth so the metal is not flat
            light = 0.92 + 0.14 * (1.0 - y / max(1, src.height - 1))
            noise = (r + g + b) % 7 - 3
            dst[x, y] = tuple(max(0, min(255, round(c * light) + noise)) for c in col)
            if t > 0.95:
                dst[x, y] = HOT
    out.save(TEX_OUT)
    print("wrote", TEX_OUT)


def model():
    source = json.loads((HERE / "sfz_baoxiangui.model.json").read_text(encoding="utf-8"))
    data = {
        "credit": "Brass re-skin of ZCraft sfz_baoxiangui (see README).",
        "texture_size": source.get("texture_size", [256, 256]),
        "textures": {
            "0": "examplemod:block/granit_gold_safe",
            "particle": "examplemod:block/granit_gold_safe",
        },
        "elements": source["elements"],
        "display": source.get("display", {}),
    }
    MODEL_OUT.parent.mkdir(parents=True, exist_ok=True)
    MODEL_OUT.write_text(json.dumps(data, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    blockstate = {
        "variants": {
            "facing=north": {"model": "examplemod:block/granit_gold_safe"},
            "facing=east": {"model": "examplemod:block/granit_gold_safe", "y": 90},
            "facing=south": {"model": "examplemod:block/granit_gold_safe", "y": 180},
            "facing=west": {"model": "examplemod:block/granit_gold_safe", "y": 270},
        }
    }
    BLOCKSTATE_OUT.parent.mkdir(parents=True, exist_ok=True)
    BLOCKSTATE_OUT.write_text(json.dumps(blockstate, indent=2), encoding="utf-8")
    print("wrote", MODEL_OUT)
    print("wrote", BLOCKSTATE_OUT)


if __name__ == "__main__":
    recolor()
    model()
