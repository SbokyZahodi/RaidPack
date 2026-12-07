"""Generate the contract-item marker: one filled five-point star.

The 64x64 RGBA source is white so every screen can tint it with the shared
matte accent. Geometry is 4x supersampled and reduced with LANCZOS, so the
tips still read on 10-13 px item badges.

Rebuild: python _dev/assets-source/ui/contract/generate-contract-star.py
"""
from pathlib import Path
from math import cos, pi, sin

from PIL import Image, ImageDraw

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[3]
DEST = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/contract'
SIZE = 64
SUPERSAMPLE = 4
GLYPH = (255, 255, 255, 255)
MCMETA = '{"texture":{"blur":true,"clamp":true}}\n'

# One point up, ten vertices. A slightly full inner radius keeps the solid
# star readable when the GUI scales it below 12 px.
OUTER_RADIUS = 29.0
INNER_RADIUS = 12.8
CENTER_X = SIZE / 2
# A five-point star is taller above its circumcentre than below it. Shift the
# glyph so the visible silhouette, not the mathematical centre, sits in the
# middle of the square badge.
CENTER_Y = SIZE / 2 + 2.8


def star_polygon():
    points = []
    for index in range(10):
        angle = -pi / 2 + index * pi / 5
        radius = OUTER_RADIUS if index % 2 == 0 else INNER_RADIUS
        points.append((CENTER_X + radius * cos(angle), CENTER_Y + radius * sin(angle)))
    return points


def build():
    scale = SUPERSAMPLE
    canvas = Image.new('RGBA', (SIZE * scale, SIZE * scale), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    draw.polygon([(x * scale, y * scale) for x, y in star_polygon()], fill=GLYPH)
    # Premultiplied reduction keeps the white edge pixels from darkening.
    return canvas.convert('RGBa').resize((SIZE, SIZE), Image.Resampling.LANCZOS).convert('RGBA')


def main():
    DEST.mkdir(parents=True, exist_ok=True)
    icon = build()
    icon.save(DEST / 'contract_star.png')
    (DEST / 'contract_star.png.mcmeta').write_text(MCMETA, encoding='utf-8')
    print('contract_star.png', icon.size, icon.getbbox())


if __name__ == '__main__':
    main()
