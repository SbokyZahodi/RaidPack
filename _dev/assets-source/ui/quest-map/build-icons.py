"""Build map badges from the approved generated symbols, without redrawing them.

The same RGBA badge is used by the fullscreen map and JourneyMap minimap/web.
Rebuild: py -3 _dev/assets-source/ui/quest-map/build-icons.py (Python 3, Pillow).
"""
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
    """Keep the actual binoculars, curved claws, elongated crystal and hood."""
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
    mask = generated_symbol(sheet, index)
    glyph = Image.new('RGBA', mask.size, (*color, 255))
    glyph.putalpha(mask)
    canvas.alpha_composite(glyph, (round(center - mask.width / 2), round(center - mask.height / 2)))
    # Premultiplied-alpha reduction keeps antialiased dark and colored edges clean.
    return canvas.convert('RGBa').resize((SIZE, SIZE), Image.Resampling.LANCZOS).convert('RGBA')


def main():
    sheet = Image.open(SOURCE / 'quest-icons-source.png').convert('L')
    DEST.mkdir(parents=True, exist_ok=True)
    for index, (name, color) in enumerate(STYLES.items()):
        badge(sheet, index, color).save(DEST / f'{name}.png')
        (DEST / f'{name}.png.mcmeta').write_text(MCMETA, encoding='utf-8')
        print(f'{name}.png')


if __name__ == '__main__':
    main()
