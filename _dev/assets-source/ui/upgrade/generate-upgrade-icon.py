"""Generate the suit upgrade glyph: two ascendant STALKER-style chevrons.

The 64x64 RGBA source is drawn as flat polygons, 4x supersampled and reduced
with LANCZOS, so the antialiased silhouette survives the small GUI sizes.
The glyph is white on purpose: screens tint it with ArmorUpgradeIcon.COLOR.

Rebuild: python _dev/assets-source/ui/upgrade/generate-upgrade-icon.py
"""
from pathlib import Path
from PIL import Image, ImageDraw

SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[3]
DEST = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/upgrade'
SIZE = 64
SUPERSAMPLE = 4
GLYPH = (255, 255, 255, 255)
MCMETA = '{"texture":{"blur":true,"clamp":true}}\n'

# Geometry in 64x64 design space: apex_y, spread, drop, thickness.
# The two bands keep a 7 px ridge gap so the double chevron still reads when a
# screen downscales the glyph to 10-14 px (badge and card header).
CHEVRONS = (
    (10, 22, 18, 9),
    (28, 22, 18, 9),
)


def chevron_polygon(cx, apex_y, spread, drop, thickness):
    """Band between the apex->baseline ridge and the same ridge shifted down."""
    return [
        (cx - spread, apex_y + drop),
        (cx, apex_y),
        (cx + spread, apex_y + drop),
        (cx + spread, apex_y + drop + thickness),
        (cx, apex_y + thickness),
        (cx - spread, apex_y + drop + thickness),
    ]


def build():
    scale = SUPERSAMPLE
    canvas = Image.new('RGBA', (SIZE * scale, SIZE * scale), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    cx = SIZE / 2
    for apex_y, spread, drop, thickness in CHEVRONS:
        polygon = [(x * scale, y * scale)
                   for x, y in chevron_polygon(cx, apex_y, spread, drop, thickness)]
        draw.polygon(polygon, fill=GLYPH)
    # Premultiplied reduction keeps the white edge pixels from darkening.
    return canvas.convert('RGBa').resize((SIZE, SIZE), Image.Resampling.LANCZOS).convert('RGBA')


def main():
    DEST.mkdir(parents=True, exist_ok=True)
    icon = build()
    icon.save(DEST / 'upgrade.png')
    (DEST / 'upgrade.png.mcmeta').write_text(MCMETA, encoding='utf-8')
    print('upgrade.png', icon.size, icon.getbbox())


if __name__ == '__main__':
    main()
