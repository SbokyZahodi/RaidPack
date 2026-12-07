"""Build map badges from generated symbols and quest-specific contour glyphs.

The same RGBA badge is used by the fullscreen map and JourneyMap minimap/web.
Rebuild: py -3 _dev/assets-source/ui/quest-map/build-icons.py (Python 3, Pillow).
"""
import argparse
from math import cos, pi, sin
from pathlib import Path
from PIL import Image, ImageDraw

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[3]
DEST = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/quest_map'
SIZE = 128
SUPERSAMPLE = 4
MCMETA = '{ "texture": { "blur": true, "clamp": true } }\n'

# Row-major order in the approved generated sheet. Colors match QuestMapStyle.
STYLES = {
    'territory_check': (0xB5, 0xCB, 0xA6),
    'squad_hunt': (0xF0, 0x78, 0x68),
    'stash_raid': (0xFF, 0xB3, 0x47),
    'informant_extraction': (0xA9, 0xB8, 0xE8),
    'poteryashka': (0xFF, 0xB3, 0x47),
    'artifact_delivery': (0x45, 0xDC, 0xD4),
    'mutant_hunt': (0xD9, 0x9A, 0x64),
    'hunter_hunt': (0xF0, 0x78, 0x68),
}


def generated_symbol(sheet, index):
    """Keep the source shapes for badges without a quest-specific contour."""
    col, row = index % 4, index // 4
    cell = sheet.crop((round(col * sheet.width / 4), round(row * sheet.height / 2),
                       round((col + 1) * sheet.width / 4), round((row + 1) * sheet.height / 2)))
    # Luminance becomes coverage, preventing black squares and solid glyph blobs.
    coverage = cell.point(lambda v: 0 if v < 28 else round((v - 28) * 255 / 227))
    bounds = coverage.getbbox()
    if bounds is None:
        raise ValueError(f'Missing generated symbol in cell {index}')
    coverage = coverage.crop(bounds)
    coverage.thumbnail((58 * SUPERSAMPLE, 58 * SUPERSAMPLE), Image.Resampling.LANCZOS)
    return coverage


def search_symbol():
    """The missing-stalker quest uses a clean outline magnifying glass."""
    scale = SUPERSAMPLE
    mask = Image.new('L', (58 * scale, 58 * scale))
    draw = ImageDraw.Draw(mask)
    draw.ellipse((3 * scale, 3 * scale, 39 * scale, 39 * scale),
                 outline=255, width=3 * scale)
    draw.line((34 * scale, 34 * scale, 54 * scale, 54 * scale),
              fill=255, width=4 * scale)
    draw.ellipse((52 * scale, 52 * scale, 56 * scale, 56 * scale), fill=255)
    return mask


def hunter_symbol():
    """A broad beast skull with long canines identifies a dangerous mutant."""
    scale = SUPERSAMPLE
    mask = Image.new('L', (58 * scale, 58 * scale))
    draw = ImageDraw.Draw(mask)

    def points(coords):
        return [(round(x * scale), round(y * scale)) for x, y in coords]

    outline = [(8, 23), (7, 15), (12, 7), (21, 3), (37, 3),
               (46, 7), (51, 15), (50, 23), (45, 29), (47, 35),
               (40, 39), (37, 48), (33, 53), (25, 53), (21, 48),
               (18, 39), (11, 35), (13, 29), (8, 23)]
    draw.line(points(outline), fill=255, width=3 * scale, joint='curve')
    draw.polygon(points([(13, 19), (25, 23), (23, 29), (15, 27)]), fill=255)
    draw.polygon(points([(45, 19), (33, 23), (35, 29), (43, 27)]), fill=255)
    draw.polygon(points([(29, 29), (25, 35), (33, 35)]), fill=255)
    draw.polygon(points([(18, 34), (24, 37), (22, 46)]), fill=255)
    draw.polygon(points([(40, 34), (34, 37), (36, 46)]), fill=255)
    return mask


def badge(sheet, index, color):
    scale = SUPERSAMPLE
    center = SIZE * scale / 2
    canvas = Image.new('RGBA', (SIZE * scale, SIZE * scale))
    draw = ImageDraw.Draw(canvas)
    # Dark angular medallion and a fine broken perimeter from the concept.
    radius = 47 * scale
    octagon = [(center + cos(pi / 8 + i * pi / 4) * radius,
                center + sin(pi / 8 + i * pi / 4) * radius) for i in range(8)]
    draw.polygon(octagon, fill=(20, 27, 30, 246))
    draw.line(octagon + [octagon[0]], fill=(*color, 255), width=round(2.3 * scale), joint='curve')
    outer = 59 * scale
    outer_box = (center - outer, center - outer, center + outer, center + outer)
    for segment in range(8):
        draw.arc(outer_box, segment * 45 + 3, segment * 45 + 41,
                 fill=(*color, 205), width=round(1.5 * scale))
    name = list(STYLES)[index]
    if name == 'poteryashka':
        mask = search_symbol()
    elif name == 'hunter_hunt':
        mask = hunter_symbol()
    else:
        mask = generated_symbol(sheet, index)
    glyph = Image.new('RGBA', mask.size, (*color, 255))
    glyph.putalpha(mask)
    canvas.alpha_composite(glyph, (round(center - mask.width / 2), round(center - mask.height / 2)))
    # Premultiplied-alpha reduction keeps antialiased dark and colored edges clean.
    return canvas.convert('RGBa').resize((SIZE, SIZE), Image.Resampling.LANCZOS).convert('RGBA')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--only', nargs='+', choices=STYLES,
                        help='Rebuild only the named badges.')
    args = parser.parse_args()
    sheet = Image.open(SOURCE / 'quest-icons-source.png').convert('L')
    DEST.mkdir(parents=True, exist_ok=True)
    for index, (name, color) in enumerate(STYLES.items()):
        if args.only and name not in args.only:
            continue
        badge(sheet, index, color).save(DEST / f'{name}.png')
        (DEST / f'{name}.png.mcmeta').write_text(MCMETA, encoding='utf-8')
        print(f'{name}.png')


if __name__ == '__main__':
    main()
