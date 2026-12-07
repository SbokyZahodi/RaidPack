"""Original rift stabilization installation, painted 256px atlas plus a radial
anomaly halo.

No Minecraft textures. Python 3, Pillow and NumPy. Rebuilds the installation
atlas (galvanized panel, dark iron, screen glass, rubber, white tint tile and
hazard stripes) and the soft radial halo used by the black hole anomaly above
the device. Run with Python 3 from this directory.
"""
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / 'mods/02-project-y-ai/src/main/resources/assets/examplemod'
OUT = ASSETS / 'textures/entity'
OUT.mkdir(parents=True, exist_ok=True)
RNG = np.random.default_rng(121126)

TILE = 64


def grain(color, amount=1.9, brush=1.1, size=TILE):
    pixels = np.clip(np.array(color, dtype=float)[None, None, :]
                     + RNG.normal(0, amount, (size, size, 1))
                     + RNG.normal(0, brush, (size, 1, 1)), 0, 255).astype('uint8')
    return Image.fromarray(pixels)


def panel_edges(patch, color, lift=15, drop=17):
    draw = ImageDraw.Draw(patch)
    draw.rectangle((1, 1, TILE - 2, TILE - 2), outline=tuple(min(255, c + lift) for c in color), width=2)
    draw.line((3, TILE - 3, TILE - 3, TILE - 3), fill=tuple(max(0, c - drop) for c in color), width=2)


def rivets(patch, at=((7, 7), (TILE - 8, 7), (7, TILE - 8), (TILE - 8, TILE - 8))):
    draw = ImageDraw.Draw(patch)
    for x, y in at:
        draw.ellipse((x - 3, y - 3, x + 3, y + 3), fill=(35, 39, 37), outline=(149, 153, 142))
        draw.line((x - 2, y, x + 2, y), fill=(19, 24, 23))


atlas = Image.new('RGBA', (256, 256))

# Tile 0: light galvanized panel of the main cabinet.
metal = grain((118, 126, 124))
panel_edges(metal, (118, 126, 124))
rivets(metal)
mdraw = ImageDraw.Draw(metal)
for _ in range(30):
    x, y = RNG.integers(5, 57, size=2)
    mdraw.line((int(x), int(y), int(min(x + RNG.integers(2, 11), 58)), int(y)),
               fill=(96, 104, 102))
atlas.paste(metal, (0, 0))

# Tile 1: dark iron frame, hood and plinth.
dark = grain((46, 52, 54), 1.4)
panel_edges(dark, (46, 52, 54), lift=10, drop=12)
rivets(dark, at=((8, 8), (TILE - 9, 8), (8, TILE - 9), (TILE - 9, TILE - 9)))
atlas.paste(dark, (TILE, 0))

# Tile 2: monitor glass, dark blue-grey with faint horizontal scanlines.
glass = grain((26, 36, 46), 1.1, .7)
draw = ImageDraw.Draw(glass)
for y in range(0, TILE, 4):
    draw.line((0, y, TILE, y), fill=(33, 45, 56))
draw.rectangle((0, 0, TILE - 1, TILE - 1), outline=(15, 21, 27))
draw.rectangle((1, 1, TILE - 2, TILE - 2), outline=(40, 55, 66))
atlas.paste(glass, (TILE * 2, 0))

# Tile 3: matte rubber for pipes, pads and cable housings.
rubber = grain((31, 33, 34), 1.2)
panel_edges(rubber, (31, 33, 34), lift=8, drop=10)
atlas.paste(rubber, (TILE * 3, 0))

# Tile 4: pure white tint tile for full-bright colored strips, the bar and the lamp.
white = Image.new('RGBA', (TILE, TILE), (255, 255, 255, 255))
atlas.paste(white, (0, TILE))

# Tile 5: worn amber-and-black hazard stripes along the plinth edge.
hazard = Image.new('RGBA', (TILE, TILE))
draw = ImageDraw.Draw(hazard)
for i in range(-TILE, TILE * 2, 16):
    draw.polygon([(i, TILE), (i + 8, TILE), (i + 8 + TILE, 0), (i + TILE, 0)], fill=(22, 24, 25))
    draw.polygon([(i + 8, TILE), (i + 16, TILE), (i + 16 + TILE, 0), (i + 8 + TILE, 0)],
                 fill=(190, 138, 44))
stripes = np.array(hazard).astype(float)
stripes[...,:3] = np.clip(stripes[...,:3]
                          + RNG.normal(0, 4, (TILE, TILE, 1))
                          + RNG.normal(0, 2, (TILE, 1, 1)), 0, 255)
hazard = Image.fromarray(stripes.astype('uint8'))
atlas.paste(hazard, (TILE, TILE))

atlas.save(OUT / 'rift_installation.png')

# Soft radial halo for the black hole core and its outer glow.
HALO = 64
yy, xx = np.mgrid[0:HALO, 0:HALO]
r = np.hypot(xx - (HALO - 1) / 2, yy - (HALO - 1) / 2) / ((HALO - 1) / 2)
alpha = np.clip(1 - r, 0, 1) ** 1.6 * 255
halo = np.zeros((HALO, HALO, 4), dtype='uint8')
halo[..., 0] = 255
halo[..., 1] = 255
halo[..., 2] = 255
halo[..., 3] = alpha.astype('uint8')
Image.fromarray(halo).save(OUT / 'rift_halo.png')

print('rift installation atlas and halo written to', OUT)
