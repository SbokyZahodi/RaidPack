"""Export the hand-lettered raid title font and its Minecraft font definition."""

import json
from pathlib import Path
from random import Random

from PIL import Image, ImageDraw


# Polygon outlines on a 96 px cap-height grid; inner paths knock out counters.
OUTLINES = {
    "A": ("0,96 20,0 42,0 62,96 45,96 40,72 22,72 17,96", "25,55 37,55 31,23"),
    "B": ("0,0 48,0 58,10 58,36 50,45 61,56 61,86 51,96 0,96",
          "17,16 36,16 42,22 42,32 37,37 17,37", "17,53 39,53 45,59 45,74 39,80 17,80"),
    "C": ("10,0 52,0 62,10 62,25 45,25 45,20 41,16 21,16 17,20 17,76 21,80 41,80 "
          "45,76 45,71 62,71 62,86 52,96 10,96 0,86 0,10",),
    "D": ("0,0 47,0 61,14 61,82 47,96 0,96", "17,16 39,16 44,21 44,75 39,80 17,80"),
    "E": ("0,0 55,0 55,17 17,17 17,38 48,38 48,55 17,55 17,79 55,79 55,96 0,96",),
    "G": ("10,0 52,0 62,10 62,25 45,25 45,20 41,16 21,16 17,20 17,76 21,80 41,80 "
          "45,76 45,57 33,57 33,42 62,42 62,86 52,96 10,96 0,86 0,10",),
    "K": ("0,0 17,0 17,39 25,39 43,0 62,0 39,46 63,96 44,96 25,56 17,56 17,96 0,96",),
    "L": ("0,0 17,0 17,79 53,79 53,96 0,96",),
    "M": ("0,0 20,0 38,38 56,0 76,0 76,96 60,96 60,30 43,65 33,65 16,30 16,96 0,96",),
    "N": ("0,0 18,0 45,62 45,0 62,0 62,96 44,96 17,34 17,96 0,96",),
    "O": ("10,0 52,0 62,10 62,86 52,96 10,96 0,86 0,10",
          "21,16 41,16 45,20 45,76 41,80 21,80 17,76 17,20"),
    "P": ("0,0 49,0 59,10 59,48 49,58 17,58 17,96 0,96", "17,16 38,16 43,21 43,37 38,42 17,42"),
    "R": ("0,0 49,0 59,10 59,48 49,58 43,58 63,96 44,96 25,58 17,58 17,96 0,96",
          "17,16 38,16 43,21 43,37 38,42 17,42"),
    "T": ("0,0 62,0 62,17 39,17 39,96 23,96 23,17 0,17",),
    "U": ("0,0 17,0 17,75 22,80 40,80 45,75 45,0 62,0 62,86 52,96 10,96 0,86",),
    "V": ("0,0 18,0 32,71 46,0 64,0 43,96 21,96",),
    "Y": ("0,0 19,0 32,39 45,0 64,0 40,58 40,96 24,96 24,58",),
    "Z": ("0,0 59,0 59,16 20,79 59,79 59,96 0,96 0,80 39,17 0,17",),
    "Г": ("0,0 53,0 53,17 17,17 17,96 0,96",),
    "Д": ("16,0 62,0 62,79 71,79 71,108 55,108 55,96 16,96 16,108 0,108 0,79 6,79 12,69",
          "29,17 45,17 45,79 23,79 28,67"),
    "З": ("10,0 51,0 61,10 61,36 52,45 62,55 62,86 52,96 10,96 0,86 0,71 17,71 17,76 "
          "21,80 40,80 45,75 45,59 40,54 22,54 22,38 39,38 44,33 44,21 39,16 21,16 17,20 17,25 0,25 0,10",),
    "И": ("0,0 17,0 17,62 44,0 62,0 62,96 45,96 45,34 18,96 0,96",),
    "Л": ("13,0 60,0 60,96 43,96 43,17 28,17 24,81 13,96 0,96 0,79 5,79 8,74",),
    "Н": ("0,0 17,0 17,39 45,39 45,0 62,0 62,96 45,96 45,56 17,56 17,96 0,96",),
    "П": ("0,0 59,0 59,96 42,96 42,17 17,17 17,96 0,96",),
    "Ш": ("0,0 16,0 16,79 31,79 31,0 47,0 47,79 62,79 62,0 78,0 78,96 0,96",),
    "Ы": ("0,0 17,0 17,38 42,38 52,48 52,86 42,96 0,96", "17,54 30,54 35,59 35,75 30,80 17,80"),
    "Я": ("10,0 61,0 61,96 44,96 44,58 35,58 17,96 0,96 18,58 10,58 0,48 0,10",
          "21,16 44,16 44,42 21,42 16,37 16,21"),
}

for cyrillic, latin in zip("АВКМОРСТ", "ABKMOPCT", strict=True):
    OUTLINES[cyrillic] = OUTLINES[latin]

# Accents and separate strokes are painted after the counters.
OUTLINES["Ё"] = OUTLINES["E"]
DETAILS = {
    "Ё": ("10,-20 22,-20 22,-8 10,-8", "33,-20 45,-20 45,-8 33,-8"),
    "Ы": ("60,0 77,0 77,96 60,96",),
}

CELL_WIDTH = 84
CELL_HEIGHT = 132
CAP_TOP = 22
COLUMNS = 8
SUPERSAMPLE = 4


def draw_glyph(character):
    mask = Image.new("L", (CELL_WIDTH * SUPERSAMPLE, CELL_HEIGHT * SUPERSAMPLE))
    pen = ImageDraw.Draw(mask)

    def polygon(path, fill):
        points = [tuple(map(int, point.split(","))) for point in path.split()]
        pen.polygon([((x + 2) * SUPERSAMPLE, (y + CAP_TOP) * SUPERSAMPLE) for x, y in points], fill)

    outer, *counters = OUTLINES[character]
    polygon(outer, 255)
    for counter in counters:
        polygon(counter, 0)
    for detail in DETAILS.get(character, ()):
        polygon(detail, 255)

    mask = mask.resize((CELL_WIDTH, CELL_HEIGHT), Image.Resampling.BOX)
    glyph = Image.new("RGBA", mask.size)
    grain = Random(ord(character))
    pixels = []
    for y in range(CELL_HEIGHT):
        shade = round(4 - 10 * min(max((y - CAP_TOP) / 96, 0), 1))
        for x in range(CELL_WIDTH):
            speckle = grain.randrange(-6, 7)
            if grain.random() < 0.045:
                speckle -= grain.randrange(7, 27)
            pixels.append(tuple(channel + shade + speckle for channel in (238, 235, 224)) + (mask.getpixel((x, y)),))
    glyph.putdata(pixels)
    return glyph


def main():
    assets = Path(__file__).resolve().parents[4] / "mods/01-project-y-core/src/main/resources/assets/examplemod"
    characters = "".join(sorted(OUTLINES))
    rows = [characters[i:i + COLUMNS].ljust(COLUMNS, "\0") for i in range(0, len(characters), COLUMNS)]
    atlas = Image.new("RGBA", (CELL_WIDTH * COLUMNS, CELL_HEIGHT * len(rows)))
    for index, character in enumerate(characters):
        atlas.paste(draw_glyph(character), (index % COLUMNS * CELL_WIDTH, index // COLUMNS * CELL_HEIGHT))

    texture = assets / "textures/font/raid_title.png"
    texture.parent.mkdir(parents=True, exist_ok=True)
    atlas.save(texture, optimize=True)

    definition = assets / "font/raid_title.json"
    definition.parent.mkdir(parents=True, exist_ok=True)
    definition.write_text(json.dumps({"providers": [
        {"type": "bitmap", "file": "examplemod:font/raid_title.png", "height": 13, "ascent": 10, "chars": rows},
        {"type": "reference", "id": "minecraft:default"},
    ]}, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
