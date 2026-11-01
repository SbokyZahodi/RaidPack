"""Reproducible Project Y food meshes and material maps. Python 3 + Pillow + NumPy.

No imported raster assets: lathed geometry, scoring, printed labels and
material grain are authored here. The loaf and the cured link are organic
surfaces of revolution whose skins are baked from tiling value noise; every
other material keeps the original grain generator. Units are blocks, centred
at (0.5,0.5,0.5) for Forge's item renderer. Run from any directory; output is
runtime assets.
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont
import json
import math
import random
import time
import numpy as np

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod'
MODELS = ASSETS / 'models/item/food'
TEXTURES = ASSETS / 'textures/models/food'
MODELS.mkdir(parents=True, exist_ok=True)
TEXTURES.mkdir(parents=True, exist_ok=True)
RNG = random.Random(7419)


def font(size, bold=False):
    candidate = Path('C:/Windows/Fonts') / ('arialbd.ttf' if bold else 'arial.ttf')
    return ImageFont.truetype(str(candidate), size) if candidate.exists() else ImageFont.load_default()


def _write_png(name, image):
    """Write a texture, retrying briefly when a build or scanner holds it."""
    path = TEXTURES / (name + '.png')
    for attempt in range(6):
        try:
            image.save(path)
            return
        except OSError:
            if attempt == 5:
                raise
            time.sleep(.6)


def texture(name, base, noise=8):
    im = Image.new('RGB', (256, 256))
    for y in range(256):
        for x in range(256):
            n = RNG.gauss(0, noise)
            grain = 2 * math.sin(x * .8) if name == 'metal' else 0
            im.putpixel((x, y), tuple(max(0, min(255, round(c + n + grain))) for c in base))
    d = ImageDraw.Draw(im)
    if name == 'crust':
        for _ in range(900):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.ellipse((x, y, x + 2, y + 1), fill=(131, 76, 33))
    if name == 'crumb':
        for _ in range(240):
            x, y, r = RNG.randrange(256), RNG.randrange(256), RNG.randrange(1, 4)
            d.ellipse((x-r, y-r, x+r, y+r), fill=(174, 138, 85))
    if name in ('salami', 'casing'):
        for _ in range(650 if name == 'salami' else 160):
            x, y = RNG.randrange(256), RNG.randrange(256)
            r = RNG.randrange(1, 5)
            d.polygon([(x-r, y), (x-1, y-r), (x+r, y-1), (x+1, y+r)],
                      fill=RNG.choice([(222, 187, 155), (191, 143, 119), (116, 48, 47)]))
    if name == 'meat':
        for _ in range(120):
            x, y = RNG.randrange(256), RNG.randrange(256)
            r = RNG.randrange(3, 14)
            d.ellipse((x-r, y-r, x+r, y+r), fill=RNG.choice([(80, 45, 26), (154, 105, 54), (124, 69, 41)]))
    if name == 'stew_label':
        d.rectangle((0, 15, 255, 33), fill=(116, 41, 35))
        d.rectangle((0, 223, 255, 240), fill=(116, 41, 35))
        for x in (64, 192):
            d.text((x, 58), 'ТУШЁНКА', font=font(20, True), fill=(63, 62, 47), anchor='mm')
            d.text((x, 85), 'ГОВЯДИНА', font=font(13, True), fill=(102, 42, 31), anchor='mm')
            # A simple stamped mountain insignia; the weathered paper reads
            # clearly at hand distance without baking highlights into it.
            d.polygon([(x-30, 151), (x, 104), (x+30, 151)], fill=(79, 88, 61))
            d.polygon([(x-11, 123), (x, 104), (x+12, 123)], fill=(219, 214, 176))
            d.text((x, 180), '338 г / ГОСТ', font=font(12), fill=(68, 65, 50), anchor='mm')
        for _ in range(450):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.line((x, y, x+RNG.randrange(1, 5), y), fill=(172, 162, 131), width=1)
    if name == 'energy_label':
        d.rectangle((0, 0, 255, 22), fill=(53, 62, 60))
        d.rectangle((0, 234, 255, 255), fill=(53, 62, 60))
        for x in (64, 192):
            d.text((x, 102), 'ENERGY', font=font(24, True), fill=(35, 46, 43), anchor='mm', stroke_width=1)
            d.text((x, 137), 'FIELD / 250 ml', font=font(11), fill=(49, 61, 56), anchor='mm')
            d.line((x-37, 169, x+35, 169), fill=(59, 84, 67), width=4)
            d.text((x, 192), 'PROJECT Y', font=font(11, True), fill=(54, 67, 59), anchor='mm')
        for _ in range(500):
            x, y = RNG.randrange(256), RNG.randrange(256)
            d.line((x, y, x+RNG.randrange(2, 10), y-2), fill=(129, 147, 137), width=1)
    _write_png(name, im)


for material, base, grain in [
    ('crust', (166, 106, 49), 11), ('score', (223, 185, 124), 7),
    ('crumb', (222, 194, 143), 6), ('casing', (132, 61, 56), 8),
    ('salami', (158, 77, 68), 10), ('metal', (152, 158, 151), 4),
    ('dark', (36, 39, 31), 2), ('stew_label', (212, 203, 171), 6),
    ('energy_label', (163, 179, 166), 5), ('meat', (117, 74, 40), 6),
    ('enamel', (196, 192, 169), 4), ('buckwheat', (137, 96, 53), 14),
    ('tea', (77, 26, 26), 3), ('mushroom', (183, 156, 111), 6),
]:
    texture(material, base, grain)


# --- baked skins ---------------------------------------------------------
# The shared lathe grain cannot carry crust blisters, real slash interiors,
# crumb pores or the fat marbling of a salami slice, so those skins are baked
# from tiling value noise. The slash tint lives in the crust skin itself: its
# U/V grid is the same one the loaf body is lathed with, so the pale cut
# interiors line up with the modelled gouges exactly. Everything else keeps
# the original grain, which keeps the untouched foods byte-identical.

def _ease(t):
    return t * t * (3 - 2 * t)


def _ramp(a, b, x):
    return _ease(np.clip((x - a) / (b - a), 0.0, 1.0))


def _value(w, h, gx, gy, seed, wrap_x=True):
    grid = np.random.default_rng(seed).random((gy, gx))
    xs = (np.arange(w) + .5) * gx / w
    ys = (np.arange(h) + .5) * gy / h
    x0 = np.floor(xs).astype(int)
    y0 = np.floor(ys).astype(int)
    fx = _ease(xs - x0)[None, :]
    fy = _ease(ys - y0)[:, None]
    y0 = np.minimum(y0, gy - 1)
    y1 = np.minimum(y0 + 1, gy - 1)
    if wrap_x:
        x1 = (x0 + 1) % gx
        x0 = x0 % gx
    else:
        x1 = np.minimum(x0 + 1, gx - 1)
    a = grid[np.ix_(y0, x0)]
    b = grid[np.ix_(y0, x1)]
    c = grid[np.ix_(y1, x0)]
    d = grid[np.ix_(y1, x1)]
    return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy


def _fbm(w, h, gx, gy, seed, octaves=4, wrap_x=True):
    total = np.zeros((h, w))
    amp, norm = 1.0, 0.0
    for octave in range(octaves):
        total += amp * _value(w, h, max(2, min(w, gx << octave)),
                              max(2, min(h, gy << octave)), seed + 37 * octave, wrap_x)
        norm += amp
        amp *= .52
    return total / norm


def _mix(low, high, t):
    """Per-pixel blend between two flat colours, t in 0..1."""
    low = np.array(low, np.float32)
    high = np.array(high, np.float32)
    return low[None, None, :] + (high - low)[None, None, :] * t[..., None]


SIZE = 256
YY, XX = np.mgrid[0:SIZE, 0:SIZE].astype(np.float32)
RADIAL = np.sqrt((XX - SIZE / 2 + .5) ** 2 + (YY - SIZE / 2 + .5) ** 2) / (SIZE / 2)

# Loaf geometry shared by the skin bake and the mesh builder. The skin maps
# U over the circumference and V over the authored -.32...32 height, so all
# three loaf models sample one aligned sheet.
BREAD_BOTTOM, BREAD_TOP = -.320, .320
BREAD_KEYS = [(-.3200, .026), (-.3188, .042), (-.3150, .060), (-.3080, .078),
              (-.2960, .094), (-.2800, .105), (-.2580, .113), (-.2280, .118),
              (-.1850, .121), (-.1250, .123), (-.0550, .124), (.0150, .123),
              (.0850, .121), (.1450, .118), (.1950, .114), (.2350, .108),
              (.2680, .101), (.2920, .092), (.3080, .078), (.3175, .056),
              (.3200, .034)]
# Per-cut (height, rise across the flank, half width, depth, seed): no two
# slashes share a line, width or depth, so the scoring never reads as a spiral.
BREAD_CUTS = ((-.2140, .0450, .0290, .0210, .35),
              (-.1060, .0600, .0240, .0230, 1.90),
              (.0020, .0490, .0305, .0198, 3.30),
              (.1100, .0635, .0232, .0225, 4.60),
              (.2180, .0420, .0280, .0180, 5.90))
BREAD_DEPTH, BREAD_LIP = .0225, .0022
BREAD_SIDES, BREAD_RINGS = 52, 58

LINK_BOTTOM = -.318
LINK_KEYS = [(-.3180, .0090), (-.3155, .0280), (-.3110, .0460), (-.3040, .0620),
             (-.2940, .0745), (-.2800, .0835), (-.2620, .0895), (-.2380, .0935),
             (-.2050, .0960), (-.1600, .0975), (-.1050, .0982), (-.0450, .0980),
             (.0200, .0970), (.0800, .0952), (.1350, .0925), (.1850, .0888),
             (.2250, .0842), (.2520, .0800), (.2680, .0780), (.2800, .0766),
             (.2860, .0748), (.2900, .0510)]
LINK_SIDES, LINK_RINGS = 36, 32


def _curve(keys, y):
    if y <= keys[0][0]:
        return keys[0][1]
    for (y0, r0), (y1, r1) in zip(keys, keys[1:]):
        if y <= y1:
            return r0 + (r1 - r0) * _ease((y - y0) / (y1 - y0))
    return keys[-1][1]


def _slash(theta, y, top):
    """Gouge displacement, cross-cut position and the visible-side fade.

    Negative displacement is the cut itself, positive values are the dough
    pushed up beside it. The same field paints the pale interior in the skin.
    """
    rel = ((np.asarray(theta) - math.pi / 2 + math.pi) % math.tau) - math.pi
    y = np.asarray(y, dtype=np.float64)
    fade = _ramp(1.62, 1.10, np.abs(rel))
    fade = fade * _ramp(BREAD_BOTTOM + .026, BREAD_BOTTOM + .074, y)
    fade = fade * _ramp(top - .006, top - .076, y)
    depth = np.zeros(np.broadcast(rel, y).shape)
    lip = np.zeros_like(depth)
    near = np.full(depth.shape, 9.0)
    for cut, slope, half, deep, seed in BREAD_CUTS:
        # Each slash drifts and wobbles on its own, and narrows as it dies out.
        line = (cut + slope * rel + .0042 * np.sin(rel * 2.7 + seed)
                + .0015 * np.sin(rel * 6.1 + seed * 2.2))
        opening = half * (.62 + .38 * fade)
        q = np.abs(y - line) / opening
        near = np.minimum(near, q)
        groove = np.cos(np.clip(q, 0.0, 1.0) * math.pi / 2) ** 2
        depth = np.minimum(depth, -deep * groove * fade)
        # The dough rises on the upper flank only, the way a blade tears it.
        side = 1.0 + .55 * np.tanh((y - line) / .020)
        lip = np.maximum(lip, BREAD_LIP * side
                         * np.sin(np.clip((q - 1.0) / 1.25, 0.0, 1.0) * math.pi) ** 2 * fade)
    return depth + lip, near, fade


def _bite(theta, ridges=(.74, .18, .10)):
    """Ragged bitten rim, deepest at the front (+Z) of the held item."""
    front = np.maximum(0.0, np.sin(theta))
    return front ** 3 * (ridges[0] + ridges[1] * np.cos(5 * theta + .7)
                         + ridges[2] * np.cos(9 * theta - 1.3))


def bake_crust():
    big = _fbm(SIZE, SIZE, 3, 4, 11)
    mid = _fbm(SIZE, SIZE, 9, 11, 23, 5)
    patch = _fbm(SIZE, SIZE, 5, 6, 29)
    fine = _fbm(SIZE, SIZE, 44, 47, 37, 2)
    streak = _fbm(SIZE, SIZE, 72, 3, 63)
    spot = _fbm(SIZE, SIZE, 52, 54, 51, 3)
    cluster = _fbm(SIZE, SIZE, 4, 5, 47)
    dust = _fbm(SIZE, SIZE, 5, 7, 77)
    tone = _ease(np.clip((big - .30) / .44, 0, 1))
    pixels = _mix((106, 64, 28), (196, 140, 80), tone)
    # Patchy bake: mahogany where the crust faced the heat, pale where it hid.
    pixels *= (1 - .16 * _ease(np.clip((mid - .52) / .32, 0, 1)))[..., None]
    dark = _ease(np.clip((patch - .58) / .28, 0, 1))
    pixels = pixels * (1 - .30 * dark)[..., None] + \
        dark[..., None] * .30 * np.array([102, 60, 30], np.float32)
    pixels *= (1 + .10 * (streak - .5))[..., None]
    # Blisters gather in patches instead of dusting the whole loaf.
    crown = _ease(np.clip((spot - .62) / .20, 0, 1)) * _ease(np.clip((cluster - .44) / .26, 0, 1))
    pixels = pixels * (1 - .16 * crown)[..., None] + \
        crown[..., None] * .16 * np.array([232, 190, 140], np.float32)
    # Micro-relief: a fine crackle network in the drier patches, plus a
    # sparse scatter of pale flecks where the crust caught raw flour.
    crack = np.abs(_fbm(SIZE, SIZE, 34, 36, 49, 3) - .5)
    line = 1 - _ease(np.clip(crack / .055, 0, 1))
    pixels *= (1 - .10 * line * _ease(np.clip((cluster - .38) / .40, 0, 1)))[..., None]
    fleck = _ease(np.clip((_fbm(SIZE, SIZE, 78, 80, 45, 2) - .84) / .08, 0, 1))
    pixels += (fleck * 15)[..., None] * np.array([1., .92, .80], np.float32)
    ends = _ease(np.clip((np.abs(YY / SIZE - .5) - .34) / .16, 0, 1))
    flour = ends * _ease(np.clip((dust - .60) / .28, 0, 1))
    pixels = pixels * (1 - .22 * flour)[..., None] + \
        flour[..., None] * .22 * np.array([198, 172, 134], np.float32)
    pixels += ((fine - .5) * 8)[..., None]

    # Slashes read as a cross-section: the lip casts a shadow down the wall,
    # and only the deepest sliver of the gouge is pale crumb.
    theta = (1 - (XX + .5) / SIZE) * math.tau
    y = (1 - (YY + .5) / SIZE) * (BREAD_TOP - BREAD_BOTTOM) + BREAD_BOTTOM
    depth, near, fade = _slash(theta, y, BREAD_TOP)
    inside = np.clip(-depth / BREAD_DEPTH, 0.0, 1.0) * fade
    wall = _ease(np.clip(inside / .26, 0, 1))
    shade = _mix((74, 42, 20), (120, 76, 40), _ease(np.clip(inside / .48, 0, 1)))
    pixels = pixels * (1 - .82 * wall)[..., None] + shade * (.82 * wall)[..., None]
    pale = _ease(np.clip((inside - .58) / .30, 0, 1))
    crumb_noise = _fbm(SIZE, SIZE, 76, 78, 141, 3)
    pale_tone = _mix((178, 150, 112), (212, 190, 152), _ease(crumb_noise))
    pixels = pixels * (1 - .90 * pale)[..., None] + pale_tone * (.90 * pale)[..., None]
    # The browned, glossy crest where the dough rose over the blade.
    crest = np.exp(-((near - 1.52) / .34) ** 2) * fade
    pixels = pixels * (1 - .30 * crest)[..., None] + \
        crest[..., None] * .30 * np.array([212, 158, 88], np.float32)
    _save('crust', _soften(pixels, .85))


def bake_crumb():
    pores = _fbm(SIZE, SIZE, 46, 49, 107, 4)
    middle = _fbm(SIZE, SIZE, 9, 10, 109)
    grain = _fbm(SIZE, SIZE, 150, 150, 111, 2)
    pixels = _mix((188, 158, 116), (228, 206, 168), _ease(np.clip((middle - .28) / .44, 0, 1)))
    hole = _ease(np.clip((pores - .55) / .28, 0, 1))
    pixels *= (1 - .26 * hole)[..., None]
    pixels += (hole * 8 - hole * hole * 18)[..., None]
    pixels += ((grain - .5) * 20)[..., None]
    # The fan cap maps a disc into the middle of the skin: the elastic crust
    # ring and a shadowed seam inside it keep the bite from reading as a decal.
    ring = _ease(np.clip((RADIAL - .86) / .09, 0, 1))
    pixels = pixels * (1 - .55 * ring)[..., None] + \
        ring[..., None] * .55 * np.array([146, 94, 50], np.float32)
    rim = _ease(np.clip((RADIAL - .62) / .24, 0, 1))
    pixels *= (1 - .42 * rim)[..., None]
    _save('crumb', pixels)


def bake_casing():
    grain = _fbm(SIZE, SIZE, 140, 146, 121, 2)
    ring = _fbm(SIZE, SIZE, 3, 26, 123, 3)
    crease = _fbm(SIZE, SIZE, 70, 5, 125)
    blotch = _fbm(SIZE, SIZE, 5, 6, 127)
    sheen = _fbm(SIZE, SIZE, 26, 2, 129)
    fibre = _fbm(SIZE, SIZE, 110, 8, 130)
    pixels = _mix((50, 20, 17), (112, 46, 36), _ease(np.clip((blotch - .28) / .46, 0, 1)))
    # Stuffing rings wrap the link; a few long creases run with it.
    pixels *= (1 - .13 * _ease(np.clip((ring - .54) / .30, 0, 1)))[..., None]
    pixels *= (1 - .12 * _ease(np.clip((crease - .60) / .24, 0, 1)))[..., None]
    pixels *= (1 + .08 * (fibre - .5))[..., None]
    pixels *= (1 + .14 * (sheen - .5))[..., None]
    # Waxy highlight where the casing stretched tight over the meat.
    gloss = _ease(np.clip((_fbm(SIZE, SIZE, 18, 3, 155) - .54) / .26, 0, 1))
    pixels += (gloss * 30)[..., None] * np.array([1., .70, .54], np.float32)
    pixels += (grain - .5)[..., None] * 10
    # Weight of the meat: darker towards the tied end, warmer up top.
    pixels *= (1 - .16 * _ease(np.clip((YY / SIZE - .58) / .34, 0, 1)))[..., None]
    pixels *= (1 + .08 * _ease(np.clip((.42 - YY / SIZE) / .34, 0, 1)))[..., None]
    # Curing bloom on the drier patches keeps the skin from looking lacquered.
    bloom = _ease(np.clip((blotch - .78) / .12, 0, 1)) * _ease(np.clip((grain - .40) / .30, 0, 1))
    pixels = pixels * (1 - .14 * bloom)[..., None] + \
        bloom[..., None] * .14 * np.array([178, 152, 128], np.float32)
    pixels = pixels * .96 + np.array([10, 6, 5], np.float32)
    _save('casing', pixels)


def bake_salami():
    pixels = _mix((116, 34, 30), (162, 58, 48), _ease(np.clip((_fbm(SIZE, SIZE, 5, 6, 131) - .25) / .5, 0, 1)))
    pixels += ((_fbm(SIZE, SIZE, 140, 145, 133, 2) - .5) * 20)[..., None]
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    # The polygons are cut corners; a light blur makes them ground meat.
    marble = random.Random(6127)
    # Chunky back-fat, then finer ground speckle: the slice reads at hand size
    # only if the fat islands stay large.
    for _ in range(84):
        cx, cy = marble.uniform(0, SIZE), marble.uniform(0, SIZE)
        radius = marble.uniform(5, 13)
        count = marble.choice((6, 7, 8))
        points = []
        for k in range(count):
            angle = k * math.tau / count + marble.uniform(-.16, .16)
            reach = radius * marble.uniform(.74, 1.10)
            points.append((cx + reach * math.cos(angle), cy + reach * math.sin(angle) * .82))
        draw.polygon(points, fill=marble.choice([(222, 198, 180), (210, 178, 160),
                                                 (196, 156, 138), (230, 214, 198)]))
    for _ in range(320):
        cx, cy = marble.uniform(0, SIZE), marble.uniform(0, SIZE)
        radius = marble.uniform(1.0, 2.4)
        draw.ellipse((cx - radius, cy - radius * .8, cx + radius, cy + radius * .8),
                     fill=marble.choice([(220, 192, 174), (196, 150, 132), (182, 128, 114)]))
    for _ in range(56):
        cx, cy = marble.uniform(0, SIZE), marble.uniform(0, SIZE)
        radius = marble.uniform(2, 6)
        draw.ellipse((cx - radius, cy - radius * .45, cx + radius, cy + radius * .45),
                     fill=marble.choice([(112, 30, 28), (98, 26, 26)]))
    image = image.filter(ImageFilter.GaussianBlur(1.1))
    draw = ImageDraw.Draw(image)
    pixels = np.array(image, np.float32)
    pixels += ((_fbm(SIZE, SIZE, 150, 150, 137, 2) - .5) * 12)[..., None]
    # Cured rim: the casing shades the outer edge of the slice, and the thin
    # band at the very border is the casing itself.
    rim = _ease(np.clip((RADIAL - .70) / .22, 0, 1))
    pixels *= (1 - .46 * rim)[..., None]
    edge = _ease(np.clip((RADIAL - .90) / .07, 0, 1))
    pixels = pixels * (1 - .70 * edge)[..., None] + edge[..., None] * .70 * np.array([78, 30, 24], np.float32)
    _save('salami', pixels)


def bake_twine():
    fibre = _fbm(SIZE, SIZE, 120, 6, 141)
    twist = np.sin((XX * .85 + YY * .42) * .30) * .5 + .5
    pixels = _mix((168, 142, 98), (214, 194, 150), _ease(twist))
    pixels *= (1 - .24 * _ease(np.clip((fibre - .58) / .30, 0, 1)))[..., None]
    pixels += ((_fbm(SIZE, SIZE, 150, 20, 143) - .5) * 18)[..., None]
    _save('twine', pixels)


def bake_alu():
    """Drawn aluminium with light condensation: the cold can in the fist."""
    brush = _fbm(SIZE, SIZE, 120, 4, 211, 1)
    broad = _fbm(SIZE, SIZE, 6, 3, 213)
    dent = _fbm(SIZE, SIZE, 24, 21, 215, 3)
    tone = np.clip(.46 + .30 * (broad - .5) + .14 * (brush - .5)
                   + .10 * (dent - .5), 0, 1)
    pixels = _mix((126, 133, 139), (183, 191, 197), tone)
    # Every turned band rolls away from the light at its own edges.
    pixels *= (.90 + .13 * np.sin(np.pi * (YY + .5) / SIZE))[..., None]
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    bead = random.Random(4517)
    for _ in range(46):
        cx, cy = bead.uniform(0, SIZE), bead.uniform(0, SIZE)
        r = bead.uniform(1.8, 4.4)
        draw.ellipse((cx - r, cy - r * .94, cx + r, cy + r * .94), fill=(150, 158, 163))
        draw.ellipse((cx - r * .84, cy - r * .76, cx + r * .84, cy + r * .76),
                     fill=(180, 188, 194))
        draw.ellipse((cx - r * .36, cy - r * .32, cx + r * .10, cy + r * .12),
                     fill=(208, 216, 222))
    for _ in range(7):
        cx = bead.uniform(0, SIZE)
        cy = bead.uniform(0, SIZE)
        draw.line((cx, cy, cx + bead.uniform(-1.4, 1.4), cy + bead.uniform(5, 18)),
                  fill=(196, 204, 210), width=2)
    image = image.filter(ImageFilter.GaussianBlur(.7))
    pixels = np.array(image, np.float32)
    pixels += ((_fbm(SIZE, SIZE, 150, 150, 217, 1) - .5) * 8)[..., None]
    _save('alu', pixels)


def bake_deck():
    """Top panel: concentric brushing, the bead's shadow in the dish."""
    ring = _fbm(SIZE, SIZE, 7, 7, 221)
    brush = _fbm(SIZE, SIZE, 128, 128, 223, 1)
    tone = np.clip(.22 + .44 * RADIAL + .16 * (ring - .5) + .10 * (brush - .5), 0, 1)
    pixels = _mix((96, 102, 108), (170, 178, 184), tone)
    pixels += ((np.sin(RADIAL * 46) * 2.2) * np.clip(1.2 - RADIAL, 0, 1))[..., None]
    # The rolled bead sits proud of the deck and drops this shadow into the dish.
    shadow = _ease(np.clip((RADIAL - .88) / .11, 0, 1))
    pixels *= (1 - .34 * shadow)[..., None]
    # The pull tab floats a hair above the dish: soften its footprint into the
    # panel so the plate reads as a separate piece of metal, not a print.
    plate = np.zeros((SIZE, SIZE), np.float32)
    plate[10:172, 72:182] = 1
    plate = np.asarray(Image.fromarray((plate * 255).astype(np.uint8), 'L')
                       .filter(ImageFilter.GaussianBlur(4)), np.float32) / 255.
    pixels *= (1 - .16 * plate)[..., None]
    _save('deck', _soften(pixels, .5))


def bake_energy_label():
    """Can art printed on aluminium: graphite field, acid-green markings."""
    art_w = 440
    art = Image.new('RGB', (art_w, SIZE), (30, 38, 35))
    d = ImageDraw.Draw(art)
    for y in range(SIZE):
        k = .5 + .5 * math.sin(y / SIZE * math.pi)
        d.line((0, y, art_w, y), fill=(int(25 + 13 * k), int(32 + 16 * k),
                                       int(30 + 14 * k)))
    acid, bone, ink = (168, 200, 74), (224, 222, 206), (20, 26, 24)
    for cx in (110, 330):
        d.rectangle((cx - 60, 20, cx - 55, 232), fill=acid)
        d.rectangle((cx + 55, 20, cx + 60, 232), fill=(58, 66, 60))
        d.text((cx, 56), 'ENERGY', font=font(26, True), fill=bone, anchor='mm')
        d.text((cx, 82), 'FIELD RATION', font=font(12, True), fill=acid, anchor='mm')
        # Lightning mark between the words and the volume line.
        d.polygon([(cx + 2, 96), (cx - 12, 128), (cx - 2, 128), (cx - 8, 152),
                   (cx + 13, 120), (cx + 2, 120)], fill=acid)
        # Barcode beside the mark, so the art does not stack two blocks.
        for k in range(18):
            bx = cx + 24 + k * 2
            if k % 4 == 3:
                continue
            d.rectangle((bx, 100, bx + (1 if k % 2 else 2), 148), fill=bone)
        d.line((cx - 50, 166, cx + 50, 166), fill=(70, 82, 72), width=2)
        d.text((cx, 182), '250 ml   /   ЭНЕРГЕТИК', font=font(11, True),
               fill=(166, 176, 166), anchor='mm')
        d.text((cx, 198), 'PROJECT Y', font=font(10, True), fill=(112, 124, 114),
               anchor='mm')
        # Hazard band: five slanted bars, the industrial ration look.
        for k in range(5):
            x0 = cx - 54 + k * 22
            d.polygon([(x0, 228), (x0 + 10, 228), (x0 + 18, 222), (x0 + 8, 222)],
                      fill=acid)
    for y in (14, 240):
        d.rectangle((0, y, art_w, y + 2), fill=acid)
    art = art.resize((SIZE, SIZE), Image.LANCZOS)
    pixels = np.array(art, np.float32)
    brush = _fbm(SIZE, SIZE, 118, 4, 231, 1)
    grime = _fbm(SIZE, SIZE, 9, 9, 233)
    pixels += ((brush - .5) * 16)[..., None]
    pixels += ((grime - .5) * 13)[..., None]
    _save('energy_label', _soften(pixels, .45))


# --- tinned beef ----------------------------------------------------------
# The can keeps the calibrated footprint: the .145 rim is what FoodUseMotion's
# stewRim puts at the mouth and the lid hinge swings from (0, .145, -.132), so
# only the seams, the wrap and the contents are authored here.
STEW_SIDES = 48
STEW_RADIUS = .145
STEW_BOTTOM, STEW_TOP = -.145, .145
LABEL_LO, LABEL_HI = -.1105, .1075


def bake_tinplate():
    """Rolled tinplate: vertical draw marks, scuffs and a faint warm cast."""
    draw_grain = _fbm(SIZE, SIZE, 150, 3, 301, 2)
    fine = _fbm(SIZE, SIZE, 110, 110, 303, 2)
    blotch = _fbm(SIZE, SIZE, 5, 6, 305)
    tone = np.clip(.34 + .28 * (blotch - .5) + .30 * (draw_grain - .5)
                   + .10 * (fine - .5), 0, 1)
    pixels = _mix((80, 84, 86), (152, 153, 150), tone)
    # Tinned plate is never a neutral grey; the oil film is slightly warm.
    pixels += (blotch[..., None] - .5) * np.array((9, 6, -3), np.float32)[None, None, :]
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    rng = random.Random(4519)
    for _ in range(34):
        x, y = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        draw.line((x, y, x + rng.uniform(-1.6, 1.6), y + rng.uniform(6, 30)),
                  fill=(146, 150, 142), width=1)
    for _ in range(38):
        x, y = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        draw.line((x, y, x + rng.uniform(4, 16), y + rng.uniform(-3, 3)),
                  fill=(112, 118, 118), width=1)
    for _ in range(6):       # dents catch a dark ring and a bright pip
        x, y = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(4, 11)
        draw.ellipse((x - r, y - r * .8, x + r, y + r * .8), outline=(96, 100, 96), width=2)
        draw.ellipse((x - r * .3, y - r * .3, x + r * .2, y + r * .2), fill=(158, 162, 154))
    image = image.filter(ImageFilter.GaussianBlur(.45))
    pixels = np.array(image, np.float32)
    # Rolled plate catches its highlight along the crown of each bead.
    pixels *= (.90 + .16 * np.sin(np.pi * (YY + .5) / SIZE))[..., None]
    _save('tinplate', _soften(pixels, .55))


def bake_stew_meat():
    """Braised beef in gravy: coarse chunks, torn edges, fat and pepper."""
    gravy = _fbm(SIZE, SIZE, 7, 7, 311)
    fibre = _fbm(SIZE, SIZE, 80, 34, 313, 2)
    tone = np.clip(.34 + .52 * gravy + .18 * (fibre - .5), 0, 1)
    pixels = _mix((40, 18, 10), (104, 54, 26), tone)
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    rng = random.Random(4523)
    for _ in range(26):
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(16, 40)
        count = rng.choice((6, 7, 8))
        points = []
        for k in range(count):
            a = k * math.tau / count + rng.uniform(-.22, .22)
            reach = r * rng.uniform(.66, 1.14)
            points.append((cx + math.cos(a) * reach, cy + math.sin(a) * reach * .80))
        shade = rng.uniform(.78, 1.04)
        draw.polygon(points, fill=tuple(min(255, int(c * shade)) for c in (146, 88, 46)))
        for _ in range(7):
            fx = cx + rng.uniform(-r * .60, r * .60)
            fy = cy + rng.uniform(-r * .50, r * .50)
            shade = rng.uniform(.72, 1.02)
            draw.line((fx, fy, fx + rng.uniform(-13, 13), fy + rng.uniform(-4, 4)),
                      fill=tuple(int(c * shade) for c in (186, 126, 74)), width=1)
    for _ in range(96):      # softened fat
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(1.4, 3.6)
        draw.ellipse((cx - r, cy - r * .8, cx + r, cy + r * .8), fill=(206, 186, 142))
    for _ in range(80):      # pepper
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(.5, 1.4)
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(30, 22, 15))
    image = image.filter(ImageFilter.GaussianBlur(.9))
    pixels = np.array(image, np.float32)
    # Wet gleam over the gravy so the surface is not uniformly matte.
    gleam = _fbm(SIZE, SIZE, 26, 22, 317, 2)
    pixels += ((np.clip((gleam - .58) / .30, 0, 1) ** 2) * 26)[..., None]
    # Pressed against the tin, the contents darken and dry at the rim.
    pixels *= (1 - .30 * _ease(np.clip((RADIAL - .72) / .28, 0, 1)))[..., None]
    _save('stew_meat', _soften(pixels, .5))


def bake_stew_label():
    """Paper wrap of a tinned beef can: red rules, GOST panel, grease and wear."""
    paper = (200, 184, 144)
    ink = (46, 38, 28)
    red = (98, 30, 24)
    tall = int(round(SIZE * (math.tau * STEW_RADIUS) / (LABEL_HI - LABEL_LO)))
    art = Image.new('RGB', (tall, SIZE), paper)
    d = ImageDraw.Draw(art)
    # Two printed panels face opposite sides, the way a wrap label is laid out.
    for side, cx in enumerate((tall // 4, tall * 3 // 4)):
        width = int(tall * .22)
        d.text((cx, 44), 'ТУШЁНКА', font=font(46, True), fill=ink, anchor='mm')
        d.text((cx, 71), 'ГОВЯДЬЯ', font=font(24, True), fill=red, anchor='mm')
        d.line((cx - width + 6, 86, cx + width - 6, 86), fill=red, width=4)
        d.text((cx, 100), 'ГОСТ 5284-84', font=font(15), fill=(104, 84, 54), anchor='mm')
        d.text((cx, 120), 'МАССА НЕТТО 338 г', font=font(18, True), fill=ink, anchor='mm')
        d.text((cx, 137), 'МЯСО ГОВЯЖЬЕ, ЖИР, ЛУК,', font=font(13), fill=(88, 70, 46), anchor='mm')
        # Fine print turns to mush once the wrap is squeezed around the can, so
        # the recipe block is set as ruled lines of type rather than letters.
        for row, frac in ((150, .74), (160, .62)):
            half = int(width * frac)
            d.line((cx - half, row, cx + half, row), fill=(126, 106, 72), width=3)
        star = []
        for k in range(10):
            a = -math.pi / 2 + k * math.pi / 5
            r = 16 if k % 2 == 0 else 6.5
            star.append((cx + math.cos(a) * r, 172 + math.sin(a) * r))
        d.polygon(star, fill=red)
        d.text((cx, 197), 'ПРОЕКТ Y', font=font(16, True), fill=(78, 64, 44), anchor='mm')
        d.text((cx, 210), 'МЯСОКОМБИНАТ · 338 г', font=font(11), fill=(112, 92, 60), anchor='mm')
        if side:
            for k in range(22):
                x = cx - 55 + k * 5
                if (k * 7) % 3:
                    d.line((x, 218, x, 228), fill=(54, 46, 34), width=2 if k % 2 else 1)
        else:
            d.text((cx, 222), 'ХРАНИТЬ ОТ 0 ДО +25 °C', font=font(10),
                   fill=(112, 92, 60), anchor='mm')
    # Red rules with a cream keyline at both label edges.
    d.rectangle((0, 4, tall, 14), fill=red)
    d.line((0, 18, tall, 18), fill=red, width=1)
    d.rectangle((0, 241, tall, 251), fill=red)
    d.line((0, 237, tall, 237), fill=red, width=1)
    art = art.resize((SIZE, SIZE), Image.LANCZOS)
    pixels = np.array(art, np.float32)
    grain = _fbm(SIZE, SIZE, 70, 70, 331, 2)
    stain = _fbm(SIZE, SIZE, 6, 6, 333)
    pixels *= (1 + .10 * (grain - .5))[..., None]
    pixels *= (1 - .12 * _ease(np.clip((stain - .54) / .30, 0, 1)))[..., None]
    # Grease soaks through the paper from the meat side.
    grease = Image.new('L', (SIZE, SIZE), 0)
    gd = ImageDraw.Draw(grease)
    rng = random.Random(4529)
    for _ in range(13):
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(7, 26)
        gd.ellipse((cx - r, cy - r * .8, cx + r, cy + r * .8), fill=150)
    soak = np.asarray(grease.filter(ImageFilter.GaussianBlur(7)), np.float32)[..., None] / 255.
    pixels *= (1 - .16 * soak)
    pixels += soak * np.array((15, 8, -5), np.float32)[None, None, :]
    # Both wrap edges are soiled where the paper meets the seam.
    edge = _ease(np.clip((np.minimum(YY, SIZE - 1 - YY) - 1) / 9., 0, 1))
    pixels *= (.80 + .20 * edge)[..., None]
    _save('stew_label', _soften(pixels, .3))


# --- field sweets ---------------------------------------------------------
# The corn tin is the stew can with another wrap and another filling, so it
# reuses the tinned-beef geometry block below. The two bars are read at hand
# scale by their wrapper print and by the fracture face a bite leaves; their
# tops drop .075 per bite, which is what FoodUseMotion.biteRim expects, so the
# baked skins only have to describe mould, paper and core.
CHOCO_BOTTOM, CHOCO_TOP = -.320, .320
CHOCO_BITE = .075
CHOCO_HALF_X, CHOCO_HALF_Z = .0850, .0320
CHOCO_WRAP_TOP = .0600
BAR_BOTTOM, BAR_TOP = -.320, .320
BAR_BITE = .075
BAR_HALF_X, BAR_HALF_Z = .0850, .0420
BAR_WRAP_TOP = .0700


def bake_corn_label():
    """Paper wrap of a sweet-corn tin: green rules, a drawn cob, GOST panel."""
    paper = (226, 204, 122)
    ink = (58, 44, 22)
    green = (54, 98, 50)
    deep = (128, 96, 26)
    tall = int(round(SIZE * (math.tau * STEW_RADIUS) / (LABEL_HI - LABEL_LO)))
    art = Image.new('RGB', (tall, SIZE), paper)
    d = ImageDraw.Draw(art)
    for side, cx in enumerate((tall // 4, tall * 3 // 4)):
        width = int(tall * .26)
        d.text((cx, 40), 'КУКУРУЗА', font=font(58, True), fill=ink, anchor='mm')
        d.text((cx, 74), 'СЛАДКАЯ', font=font(30, True), fill=green, anchor='mm')
        d.line((cx - width, 88, cx + width, 88), fill=green, width=5)
        # A drawn cob survives the squeeze a flat print gets around a tin; the
        # two husk leaves are what makes it read as corn at a glance.
        top, bottom, half = 100, 166, 17
        d.rounded_rectangle((cx - half, top, cx + half, bottom), radius=10, fill=(226, 176, 48))
        for row in range(6):
            for col in range(3):
                ex = cx - 8 + col * 8 + (row % 2) * 4
                ey = top + 10 + row * 9.2
                d.ellipse((ex - 4.2, ey - 3.8, ex + 4.2, ey + 3.8), fill=(248, 216, 104))
        d.polygon([(cx - half - 2, bottom - 12), (cx - half - 26, top + 2),
                   (cx - half + 2, top + 20)], fill=(96, 148, 66))
        d.polygon([(cx + half + 2, bottom - 12), (cx + half + 26, top + 2),
                   (cx + half - 2, top + 20)], fill=(84, 136, 58))
        d.text((cx, 190), '340 г', font=font(26, True), fill=(96, 68, 24), anchor='mm')
        if side:
            for k in range(20):       # barcode
                x = cx - 50 + k * 5
                if (k * 7) % 3:
                    d.line((x, 208, x, 228), fill=(54, 46, 26), width=2 if k % 2 else 1)
        else:
            d.text((cx, 214), 'ГОСТ 34113-2017', font=font(18), fill=deep, anchor='mm')
    # Green rules with a cream keyline at both wrap edges.
    d.rectangle((0, 4, tall, 14), fill=green)
    d.line((0, 18, tall, 18), fill=green, width=1)
    d.rectangle((0, 241, tall, 251), fill=green)
    d.line((0, 237, tall, 237), fill=green, width=1)
    art = art.resize((SIZE, SIZE), Image.LANCZOS)
    pixels = np.array(art, np.float32)
    grain = _fbm(SIZE, SIZE, 70, 70, 401, 2)
    stain = _fbm(SIZE, SIZE, 6, 6, 403)
    pixels *= (1 + .10 * (grain - .5))[..., None]
    pixels *= (1 - .10 * _ease(np.clip((stain - .56) / .30, 0, 1)))[..., None]
    # Brine soaks through the paper along the seam.
    soak = Image.new('L', (SIZE, SIZE), 0)
    sd = ImageDraw.Draw(soak)
    rng = random.Random(4553)
    for _ in range(10):
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(8, 24)
        sd.ellipse((cx - r, cy - r * .8, cx + r, cy + r * .8), fill=140)
    wet = np.asarray(soak.filter(ImageFilter.GaussianBlur(7)), np.float32)[..., None] / 255.
    pixels *= (1 - .13 * wet)
    pixels += wet * np.array((-6, 2, -8), np.float32)[None, None, :]
    edge = _ease(np.clip((np.minimum(YY, SIZE - 1 - YY) - 1) / 9., 0, 1))
    pixels *= (.82 + .18 * edge)[..., None]
    _save('corn_label', _soften(pixels, .3))


def bake_corn_kernel():
    """Sweet corn in brine: packed kernels under a wet film."""
    brine = _fbm(SIZE, SIZE, 6, 6, 405)
    tone = np.clip(.30 + .48 * brine, 0, 1)
    pixels = _mix((96, 64, 12), (134, 98, 22), tone)
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    rng = random.Random(4559)
    step = 15
    for row in range(-1, SIZE // step + 2):
        for col in range(-1, SIZE // step + 2):
            cx = col * step + (step * .5 if row % 2 else 0) + rng.uniform(-1.8, 1.8)
            cy = row * step + rng.uniform(-1.8, 1.8)
            rx = rng.uniform(5.4, 6.8)
            ry = rx * rng.uniform(.60, .74)
            shade = rng.uniform(.80, 1.10)
            draw.ellipse((cx - rx, cy - ry, cx + rx, cy + ry),
                         fill=tuple(min(255, int(c * shade)) for c in (226, 176, 58)))
            draw.ellipse((cx - rx * .55, cy - ry * .78, cx - rx * .06, cy - ry * .16), fill=(248, 218, 124))
            draw.arc((cx - rx, cy - ry, cx + rx, cy + ry), 24, 150, fill=(170, 118, 24), width=1)
    image = image.filter(ImageFilter.GaussianBlur(.5))
    pixels = np.array(image, np.float32)
    pixels += ((np.clip((_fbm(SIZE, SIZE, 18, 16, 407, 2) - .56) / .34, 0, 1) ** 2) * 22)[..., None]
    pixels *= (1 - .22 * _ease(np.clip((RADIAL - .80) / .20, 0, 1)))[..., None]
    _save('corn_kernel', _soften(pixels, .45))


def bake_choco():
    """Moulded dark chocolate: a glossy shell with square mould lines."""
    broad = _fbm(SIZE, SIZE, 5, 5, 351)
    fine = _fbm(SIZE, SIZE, 90, 90, 353, 2)
    tone = np.clip(.42 + .34 * (broad - .5) + .14 * (fine - .5), 0, 1)
    pixels = _mix((52, 26, 16), (104, 56, 34), tone)
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    # Mould lines: a dark cut with a lit lower lip, so the slab reads as cast
    # chocolate rather than a painted block. Four columns keep the squares
    # square on the tall front face once the texture is stretched over it.
    for k in range(1, 4):
        x = k * SIZE / 4
        draw.line((x, 0, x, SIZE), fill=(34, 16, 10), width=4)
        draw.line((x + 2, 0, x + 2, SIZE), fill=(126, 76, 48), width=1)
    for k in range(1, 8):
        y = k * SIZE / 8
        draw.line((0, y, SIZE, y), fill=(34, 16, 10), width=3)
        draw.line((0, y + 2, SIZE, y + 2), fill=(126, 76, 48), width=1)
    rng = random.Random(4537)
    for _ in range(140):        # sugar bloom dust
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(.6, 1.8)
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(150, 112, 82))
    image = image.filter(ImageFilter.GaussianBlur(.35))
    pixels = np.array(image, np.float32)
    # Cocoa-butter bloom is a pale film in patches; the melt line catches light.
    bloom = _fbm(SIZE, SIZE, 7, 5, 359)
    pixels += ((np.clip((bloom - .58) / .28, 0, 1)) * 13)[..., None]
    pixels += ((np.clip((_fbm(SIZE, SIZE, 22, 3, 361) - .52) / .30, 0, 1) ** 2) * 20)[..., None]
    _save('choco', _soften(pixels, .35))


def bake_choco_break():
    """Freshly snapped chocolate: matte, lighter, with conchoidal shell cracks."""
    tone = np.clip(.45 + .40 * _fbm(SIZE, SIZE, 9, 9, 363), 0, 1)
    pixels = _mix((104, 60, 36), (162, 108, 70), tone)
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    rng = random.Random(4541)
    cx, cy = SIZE * .5, SIZE * .5
    for _ in range(30):         # cracks radiate from where the bar was bent
        angle = rng.uniform(0, math.tau)
        length = rng.uniform(26, 118)
        x = cx + math.cos(angle) * rng.uniform(2, 16)
        y = cy + math.sin(angle) * rng.uniform(2, 16)
        points = [(x, y)]
        for _ in range(4):
            angle += rng.uniform(-.75, .75)
            x += math.cos(angle) * length / 4
            y += math.sin(angle) * length / 4
            points.append((x, y))
        draw.line(points, fill=(74, 40, 24), width=2)
        draw.line([(px + 1.4, py + 1.4) for px, py in points], fill=(198, 154, 112), width=1)
    for _ in range(90):         # crumb caught on the fracture
        px, py = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(.8, 2.4)
        draw.ellipse((px - r, py - r, px + r, py + r), fill=(190, 146, 104))
    image = image.filter(ImageFilter.GaussianBlur(.5))
    pixels = np.array(image, np.float32)
    pixels *= (1 - .16 * _ease(np.clip((RADIAL - .82) / .18, 0, 1)))[..., None]
    _save('choco_break', _soften(pixels, .45))


CHOCO_ART = int(round(SIZE * (2 * CHOCO_HALF_X + .008) / (CHOCO_WRAP_TOP + .3225)))
BAR_ART = int(round(SIZE * (2 * BAR_HALF_X + .006) / (BAR_WRAP_TOP + .323)))


def _art_canvas(width, height, low, high, seed, gx=6, gy=6):
    """Base paper/foil sheet at the wrapper's own aspect, ready for drawing."""
    tone = _fbm(width, height, gx, gy, seed)
    pixels = _mix(low, high, np.clip(.35 + .45 * tone, 0, 1))
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    return image, ImageDraw.Draw(image)


def _art_finish(image, seed, fold=(26, 2), amount=12, mirror=True):
    """Stretch the face-aspect art to the atlas square, then age it."""
    image = image.resize((SIZE, SIZE), Image.LANCZOS)
    if mirror:
        # A cuboid face samples its art right to left; mirror so the print reads.
        image = image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
    image = image.filter(ImageFilter.GaussianBlur(.45))
    pixels = np.array(image, np.float32)
    crease = _fbm(SIZE, SIZE, fold[0], fold[1], seed)
    pixels += ((np.clip((crease - .52) / .30, 0, 1) - .35) * amount)[..., None]
    pixels *= (1 - .12 * _ease(np.clip((_fbm(SIZE, SIZE, 7, 6, seed + 2) - .60) / .28, 0, 1)))[..., None]
    return pixels


def bake_choco_wrap():
    """Brown wrapper paper with gold print; the slab is bitten off above it."""
    sc = 2
    w, h = CHOCO_ART * sc, SIZE * sc
    image, d = _art_canvas(w, h, (58, 32, 22), (88, 50, 34), 371)
    gold = (214, 176, 106)
    cream = (232, 214, 176)
    for x in range(0, w, 8):        # ribbed foil backing shows through the print
        d.line((x, 0, x, h), fill=(48, 28, 19), width=2)
    d.rectangle((0, 66, w, 78), fill=gold)
    d.rectangle((0, 428, w, 440), fill=gold)
    d.text((w // 2, 148), 'ШОКОЛАД', font=font(40, True), fill=gold, anchor='mm')
    d.text((w // 2, 196), 'МОЛОЧНЫЙ', font=font(19, True), fill=cream, anchor='mm')
    d.line((30, 224, w - 30, 224), fill=(150, 116, 66), width=2)
    # Cocoa pod motif under the name block.
    cx, cy = w // 2 - 34, 300
    pod = [(cx - 15, cy + 24), (cx - 13, cy - 8), (cx - 5, cy - 23),
           (cx + 5, cy - 21), (cx + 13, cy - 4), (cx + 11, cy + 22)]
    d.polygon(pod, fill=gold)
    d.line((cx - 2, cy - 19, cx - 3, cy + 20), fill=(88, 52, 30), width=2)
    for k in range(3):
        d.line((cx - 11, cy - 8 + k * 12, cx + 9, cy - 11 + k * 12), fill=(148, 112, 62), width=1)
    d.text((w // 2 + 28, 288), 'ПРОЕКТ Y', font=font(15, True), fill=cream, anchor='mm')
    d.text((w // 2 + 28, 314), '100 г', font=font(15), fill=(198, 168, 122), anchor='mm')
    d.text((w // 2, 372), 'КАКАО 45%', font=font(16, True), fill=(198, 168, 122), anchor='mm')
    pixels = _art_finish(image, 373)
    _save('choco_wrap', _soften(pixels, .4))


def bake_bar_core():
    """Protein-bar core: pressed oats, peanuts and a caramel film."""
    tone = np.clip(.38 + .40 * _fbm(SIZE, SIZE, 7, 7, 381), 0, 1)
    pixels = _mix((96, 62, 32), (168, 122, 72), tone)
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    draw = ImageDraw.Draw(image)
    rng = random.Random(4547)
    for _ in range(150):        # rolled oat flakes
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(2.0, 4.0)
        tilt = rng.uniform(-.7, .7)
        dy = r * (.50 + .30 * abs(tilt))
        draw.ellipse((cx - r * 1.6, cy - dy, cx + r * 1.6, cy + dy),
                     fill=(192, 154, 100), outline=(146, 108, 64))
    for _ in range(70):         # peanut halves
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(2.4, 4.4)
        draw.ellipse((cx - r, cy - r * .70, cx + r, cy + r * .70),
                     fill=(210, 176, 122), outline=(122, 88, 50))
        draw.ellipse((cx - r * .42, cy - r * .26, cx + r * .10, cy + r * .18), fill=(230, 202, 152))
    for _ in range(60):         # seeds and dark bran
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        r = rng.uniform(.8, 1.6)
        draw.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(58, 38, 22))
    for _ in range(16):         # thin caramel drizzle
        x0, y0 = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        draw.line((x0, y0, x0 + rng.uniform(-26, 26), y0 + rng.uniform(-12, 12)),
                  fill=(78, 46, 26), width=2)
    image = image.filter(ImageFilter.GaussianBlur(.5))
    pixels = np.array(image, np.float32)
    pixels *= (1 - .16 * _ease(np.clip((RADIAL - .74) / .26, 0, 1)))[..., None]
    pixels += ((_fbm(SIZE, SIZE, 60, 60, 383, 1) - .5) * 10)[..., None]
    _save('bar_core', _soften(pixels, .35))


def bake_bar_wrap():
    """Matte foil wrapper of the protein bar with a printed band."""
    sc = 2
    w, h = BAR_ART * sc, SIZE * sc
    image, d = _art_canvas(w, h, (54, 46, 38), (104, 92, 74), 393)
    ink = (42, 32, 22)
    cream = (206, 190, 148)
    accent = (126, 82, 40)
    # The printed band sits just under the crimped edge the wrapper tears at.
    d.rectangle((0, 44, w, 238), fill=cream)
    d.rectangle((0, 44, w, 58), fill=accent)
    d.rectangle((0, 224, w, 238), fill=accent)
    d.text((w // 2, 104), 'ПРОТЕИН', font=font(44, True), fill=ink, anchor='mm')
    d.text((w // 2, 156), '25 г БЕЛКА', font=font(20, True), fill=ink, anchor='mm')
    d.text((w // 2, 190), 'ОРЕХ · ЗЛАКИ · МЁД', font=font(16), fill=(96, 72, 44), anchor='mm')
    d.text((w // 2, 282), 'ПРОЕКТ Y', font=font(19, True), fill=(206, 190, 150), anchor='mm')
    d.text((w // 2, 312), 'ПОЛЕВОЙ ПАЁК · 60 г', font=font(14), fill=(176, 158, 120), anchor='mm')
    for x in range(0, w, 12):       # crimped foil along the torn-open edge
        d.line((x, 0, x, 40), fill=(44, 36, 28), width=3)
    d.line((0, 40, w, 40), fill=(150, 134, 100), width=2)
    pixels = _art_finish(image, 395, amount=8)
    pixels += ((_fbm(SIZE, SIZE, 40, 40, 391, 2) - .5) * 14)[..., None]
    _save('bar_wrap', _soften(pixels, .4))


def _soften(pixels, radius):
    """Gaussian pass so hand-scale specks stay grain instead of sandpaper."""
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    return np.array(image.filter(ImageFilter.GaussianBlur(radius)), np.float32)


# --- field ration box ------------------------------------------------------
# An elongated printed carton, not a tin. The top band is perforated: it is
# torn off and folded back, and the galettes are eaten out of the opened box.
# The bite anchor (0, .124, .125) sits on the near top rim, so food motion can
# keep one contact for both galettes, and the band hinges on the far top edge
# (0, .124, -.125) with the -150 degree swing used by the animator.
IRP_HALF_X, IRP_HALF_Z = .2100, .1250
IRP_BOTTOM, IRP_TOP = -.1200, .1240
IRP_TEAR = .1020
IRP_LABEL_LO, IRP_LABEL_HI = -.1000, .0980
IRP_ART = int(round(SIZE * (2 * IRP_HALF_X + .010) / (IRP_LABEL_HI - IRP_LABEL_LO)))
IRP_END_ART = int(round(SIZE * (2 * IRP_HALF_Z + .008) / (IRP_LABEL_HI - IRP_LABEL_LO)))


def bake_irp_card():
    """Grey-olive ration board: paper mottle, pressed lines, handling scuffs."""
    grain = _fbm(SIZE, SIZE, 5, 5, 361)
    wash = _fbm(SIZE, SIZE, 22, 22, 363, 2)
    hold = _fbm(SIZE, SIZE, 3, 3, 365)
    # Cardboard, not timber: broad soft mottle plus fine paper tooth, no long
    # directional fibres (those read as wood on a hand-sized face).
    tone = np.clip(grain * .62 + (wash - .5) * .30 + .18, 0, 1)
    pixels = _mix((84, 82, 58), (130, 124, 92), tone)
    pixels *= (.94 + .08 * hold)[..., None]
    # Faint press lines and the occasional diagonal score.
    line = 1 - _ease(np.clip(np.abs(_fbm(SIZE, SIZE, 40, 2, 367) - .5) / .028, 0, 1))
    pixels *= (1 - .10 * line)[..., None]
    rng = random.Random(3651)
    for _ in range(64):                                # handling scuffs and rubs
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        radius = rng.uniform(2.0, 9.0)
        blob = _ease(np.clip((radius - np.hypot(XX - cx, YY - cy)) / radius, 0, 1))
        pixels *= (1 + rng.uniform(-.09, .07) * blob)[..., None]
    tooth = _fbm(SIZE, SIZE, 96, 96, 369, 1)
    pixels += ((tooth - .5) * 7)[..., None]
    edge = _ease(np.clip((np.minimum(YY, SIZE - 1 - YY) - 1) / 6., 0, 1))
    pixels *= (.88 + .12 * edge)[..., None]
    _save('irp_card', _soften(pixels, .5))


def bake_irp_label():
    """Printed sleeve on the long wall: issue block, ration code, net weight."""
    w, h = IRP_ART * 2, SIZE * 2
    image, d = _art_canvas(w, h, (84, 82, 58), (130, 124, 92), 391)
    ink = (32, 30, 22)
    accent = (150, 44, 32)
    paper = (172, 166, 132)
    margin = 15
    # Pasted paper panel; the printed board still shows around the edges.
    d.rectangle((margin, margin, w - margin, h - margin), fill=paper)
    d.rectangle((margin, margin, w - margin, h - margin), outline=(56, 52, 34), width=3)
    d.rectangle((margin + 6, margin + 6, w - margin - 6, h - margin - 6),
                outline=(108, 100, 72), width=1)
    # Left block: issue mark, pack number and net weight.
    d.text((margin + 40, 118), 'ИРП', font=font(104, True), fill=ink, anchor='lm')
    d.text((margin + 44, 196), 'ПАЁК № 1', font=font(30, True), fill=accent, anchor='lm')
    d.text((margin + 44, 240), '850 г · 1 ПРИЁМ', font=font(22), fill=ink, anchor='lm')
    d.line((margin + 40, 272, w // 2 - 30, 272), fill=ink, width=3)
    # Right block: contents, storage note and the batch stamp.
    right = w // 2 + 6
    d.text((right, 116), 'ИНДИВИДУАЛЬНЫЙ РАЦИОН', font=font(23, True), fill=ink, anchor='lm')
    d.text((right, 152), 'СОСТАВ:', font=font(18, True), fill=(46, 40, 28), anchor='lm')
    d.text((right, 188), 'ГРЕЧКА С МЯСОМ', font=font(22, True), fill=(38, 34, 24), anchor='lm')
    d.text((right, 220), 'ГАЛЕТЫ · ЧАЙ · САХАР', font=font(17), fill=(52, 46, 32), anchor='lm')
    d.text((right, 244), 'СПИЧКИ · САЛФЕТКА', font=font(14), fill=(74, 68, 46), anchor='lm')
    d.rectangle((right, 282, w - margin - 18, 360), outline=accent, width=3)
    d.text((right + 12, 302), 'ГОДЕН ДО IV.27', font=font(17, True), fill=accent)
    d.text((right + 12, 332), 'ЛОТ 3 · П-01', font=font(16, True), fill=accent)
    # Barcode and the issue line along the bottom.
    rng = random.Random(3911)
    x = right + 6
    while x < w - margin - 26:
        wide = rng.choice((2, 2, 3, 5))
        d.rectangle((x, 386, x + wide, 448), fill=ink)
        x += wide + rng.choice((2, 3, 4))
    d.text((margin + 40, 418), 'ПРОЕКТ Y · ПОЛЕВОЙ ПАЁК', font=font(17, True),
           fill=(72, 66, 44), anchor='lm')
    d.text((margin + 40, 452), 'МЯСОКОМБИНАТ · 1 ПРИЁМ', font=font(13),
           fill=(92, 86, 62), anchor='lm')
    pixels = _art_finish(image, 393, amount=10)
    pixels += ((_fbm(SIZE, SIZE, 30, 30, 395, 2) - .5) * 12)[..., None]
    _save('irp_label', _soften(pixels, .45))


def bake_irp_end(flip=False):
    """Short carton end: net weight block and the tear instruction."""
    w, h = IRP_END_ART * 2, SIZE * 2
    image, d = _art_canvas(w, h, (84, 82, 58), (130, 124, 92), 397)
    ink = (34, 32, 24)
    accent = (150, 44, 32)
    paper = (164, 158, 124)
    margin = 15
    d.rectangle((margin, margin, w - margin, h - margin), fill=paper)
    d.rectangle((margin, margin, w - margin, h - margin), outline=(56, 52, 34), width=3)
    d.rectangle((margin + 6, margin + 6, w - margin - 6, h - margin - 6),
                outline=(104, 96, 68), width=1)
    d.text((w // 2, 104), 'ИРП', font=font(66, True), fill=ink, anchor='mm')
    d.line((margin + 34, 150, w - margin - 34, 150), fill=ink, width=3)
    d.text((w // 2, 186), 'ПАЁК № 1', font=font(26, True), fill=accent, anchor='mm')
    d.text((w // 2, 232), '850 г', font=font(34, True), fill=ink, anchor='mm')
    d.text((w // 2, 266), 'МАССА НЕТТО', font=font(15), fill=(78, 72, 50), anchor='mm')
    # Tear arrow pointing at the perforation line.
    d.line((margin + 40, 330, w - margin - 40, 330), fill=accent, width=4)
    d.polygon([(w // 2 - 16, 344), (w // 2 + 16, 344), (w // 2, 326)], fill=accent)
    d.text((w // 2, 372), 'ОТРЫВАТЬ ПО ЛИНИИ', font=font(17, True), fill=accent, anchor='mm')
    d.text((w // 2, 420), 'ГОСТ 34113-2017', font=font(14), fill=(84, 78, 54), anchor='mm')
    d.text((w // 2, 452), 'ПРОЕКТ Y', font=font(16, True), fill=(70, 64, 42), anchor='mm')
    pixels = _art_finish(image, 399, fold=(18, 3), amount=8,
                         mirror=not flip)
    pixels += ((_fbm(SIZE, SIZE, 34, 34, 401, 2) - .5) * 10)[..., None]
    _save('irp_end_b' if flip else 'irp_end', _soften(pixels, .45))


def bake_irp_band():
    """Tear strip: kraft board lighter than the carton, printed perforation."""
    grain = _fbm(SIZE, SIZE, 5, 5, 421)
    wash = _fbm(SIZE, SIZE, 20, 20, 423, 2)
    tone = np.clip(grain * .54 + (wash - .5) * .32 + .34, 0, 1)
    pixels = _mix((150, 142, 106), (202, 192, 152), tone)
    pixels *= (.96 + .06 * _fbm(SIZE, SIZE, 4, 4, 425))[..., None]
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    d = ImageDraw.Draw(image)
    rng = random.Random(427)
    # Perforation line with a printed instruction and grabbing arrows.
    y = SIZE - 30
    x = 8
    while x < SIZE - 8:
        dash = rng.randint(6, 11)
        d.rectangle((x, y, x + dash, y + 4), fill=(66, 60, 42))
        x += dash + rng.randint(5, 9)
    d.line((0, y + 7, SIZE, y + 7), fill=(158, 64, 40), width=2)
    ink = (62, 56, 40)
    small = font(13, True)
    text = 'ОТРЫВАТЬ ЗДЕСЬ'
    width = d.textlength(text, font=small)
    d.text((SIZE * .5 - width * .5, y - 30), text, font=small, fill=ink)
    for k in range(6):
        ax = 14 + k * 40
        d.polygon([(ax, y - 12), (ax + 9, y - 6), (ax, y)], fill=ink)
    pixels = np.array(image, np.float32)
    pixels *= (1 - .10 * _ease(np.clip((np.minimum(YY, SIZE - 1 - YY) - 1) / 8., 0, 1)))[..., None]
    pixels += ((_fbm(SIZE, SIZE, 90, 90, 429, 1) - .5) * 7)[..., None]
    _save('irp_band', _soften(pixels, .4))

def bake_irp_liner():
    """Greaseproof liner: pale paper, a few fat stains, soft creases."""
    tone = np.clip(.55 + .26 * _fbm(SIZE, SIZE, 9, 9, 403) + .19 * _fbm(SIZE, SIZE, 60, 60, 405, 1), 0, 1)
    pixels = _mix((126, 112, 80), (176, 162, 126), tone)
    rng = random.Random(4031)
    for _ in range(14):                       # fat stains soaked through the paper
        cx, cy = rng.uniform(0, SIZE), rng.uniform(0, SIZE)
        radius = rng.uniform(9.0, 26.0)
        blob = _ease(np.clip((radius - np.hypot(XX - cx, YY - cy)) / radius, 0, 1))
        pixels *= (1 - .10 * blob)[..., None]
        pixels += ((blob[..., None] * np.array([15, 10, 2], np.float32)))
    crease = 1 - _ease(np.clip(np.abs(_fbm(SIZE, SIZE, 26, 3, 407) - .5) / .05, 0, 1))
    pixels *= (1 - .07 * crease)[..., None]
    pixels += ((_fbm(SIZE, SIZE, 70, 70, 409, 1) - .5) * 9)[..., None]
    _save('irp_liner', _soften(pixels, .5))


def bake_galette():
    """Hard biscuit: toasted rim, pale crumb, docked holes, baked blisters."""
    tone = np.clip(.52 + .30 * _fbm(SIZE, SIZE, 6, 6, 411) + .16 * _fbm(SIZE, SIZE, 34, 34, 413, 2), 0, 1)
    pixels = _mix((150, 108, 54), (206, 166, 100), tone)
    spots = _fbm(SIZE, SIZE, 9, 9, 415)
    pixels *= (1 - .16 * _ease(np.clip((spots - .58) / .30, 0, 1)))[..., None]
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')

    # Baked rim: a bright band just inside the edge, then a darker crust.
    ring = _ease(np.clip((RADIAL - .74) / .16, 0, 1))[..., None]
    pixels = pixels * (1 - ring * .70) + np.array([214, 172, 104], np.float32) * ring * .70
    crust = _ease(np.clip((RADIAL - .90) / .10, 0, 1))[..., None]
    pixels = pixels * (1 - crust * .55) + np.array([118, 74, 34], np.float32) * crust * .55

    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB')
    d = ImageDraw.Draw(image)
    rng = random.Random(417)
    # Baked blisters and bran flecks.
    for _ in range(260):
        a, r = rng.uniform(0, 6.283), rng.uniform(.02, .72) * SIZE * .5
        if r > SIZE * .45:
            continue
        x, y = SIZE * .5 + r * math.cos(a), SIZE * .5 + r * math.sin(a)
        q = rng.uniform(1.0, 2.6)
        fill = (120, 82, 40) if rng.random() < .45 else (232, 200, 146)
        d.ellipse((x - q, y - q, x + q, y + q), fill=fill)
    # Docking holes, punched before baking.
    for _ in range(26):
        a, r = rng.uniform(0, 6.283), rng.uniform(.06, .40) * SIZE
        x, y = SIZE * .5 + r * math.cos(a), SIZE * .5 + r * math.sin(a)
        q = rng.uniform(1.6, 2.8)
        d.ellipse((x - q, y - q, x + q, y + q), fill=(96, 62, 28))
        d.arc((x - q, y - q, x + q, y + q), 200, 330, fill=(196, 156, 96))
    pixels = np.array(image, np.float32)
    pixels *= (1 - .22 * _ease(np.clip((RADIAL - .94) / .06, 0, 1)))[..., None]
    pixels += ((_fbm(SIZE, SIZE, 120, 120, 419, 1) - .5) * 10)[..., None]
    _save('galette', _soften(pixels, .35))

def bake_irp_tape():
    """Gummed paper tape: pale kraft with fibre and a soft line down the middle."""
    fibre = _fbm(SIZE, SIZE, 140, 6, 383, 2)
    pixels = _mix((172, 156, 112), (212, 198, 158), np.clip(.35 + .5 * fibre, 0, 1))
    pixels *= (.94 + .10 * _fbm(SIZE, SIZE, 8, 40, 385))[..., None]
    pixels *= (1 - .10 * _ease(np.clip((np.abs(XX - SIZE / 2) - 40) / 40, 0, 1)))[..., None]
    pixels += ((_fbm(SIZE, SIZE, 60, 60, 387, 1) - .5) * 12)[..., None]
    _save('irp_tape', _soften(pixels, .4))


def _save(name, pixels):
    _write_png(name, Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), 'RGB'))


for _bake in (bake_crust, bake_crumb, bake_casing, bake_salami, bake_twine,
              bake_alu, bake_deck, bake_energy_label,
              bake_tinplate, bake_stew_meat, bake_stew_label,
              bake_corn_label, bake_corn_kernel, bake_choco, bake_choco_break,
              bake_choco_wrap, bake_bar_core, bake_bar_wrap,
              bake_irp_card, bake_irp_label, bake_irp_end, bake_irp_liner,
              bake_galette, bake_irp_tape, bake_irp_band):
    _bake()
bake_irp_end(flip=True)


class Mesh:
    def __init__(self):
        self.lines = ['# Authored by generate_food_models.py', 'mtllib food.mtl']
        self.index = 0

    def quad(self, points, uvs, material):
        self.lines.append('usemtl ' + material)
        a, b, c = points[:3]
        ab = [b[i]-a[i] for i in range(3)]
        ac = [c[i]-a[i] for i in range(3)]
        normal = (ab[1]*ac[2]-ab[2]*ac[1], ab[2]*ac[0]-ab[0]*ac[2], ab[0]*ac[1]-ab[1]*ac[0])
        size = math.sqrt(sum(v*v for v in normal))
        assert size > 1e-10, 'Degenerate food face'
        normal = tuple(v/size for v in normal)
        for p, uv in zip(points, uvs):
            self.lines.append('v ' + ' '.join(f'{v+.5:.6f}' for v in p))
            self.lines.append(f'vt {uv[0]:.6f} {1-uv[1]:.6f}')
            self.lines.append('vn ' + ' '.join(f'{v:.6f}' for v in normal))
        ids = list(range(self.index+1, self.index+len(points)+1))
        self.lines.append('f ' + ' '.join(f'{i}/{i}/{i}' for i in ids))
        self.index += len(points)

    def lathe(self, rings, material, cap='metal', sides=32, zscale=1, offset=(0,0,0), bite=0,
              top_cap=True, bottom_cap=True):
        def point(y, r, theta, top=False):
            # An uneven bitten rim, recessed across the front; crumb/meat
            # caps follow the same boundary, so the bite has real depth.
            notch = bite * max(0, math.sin(theta)) ** 4 * (.8 + .2 * math.cos(theta*5)) if top else 0
            return (offset[0]+r*math.cos(theta), offset[1]+y-notch, offset[2]+r*math.sin(theta)*zscale)
        for k in range(len(rings)-1):
            ya, ra = rings[k]
            yb, rb = rings[k+1]
            for i in range(sides):
                t0, t1 = i*math.tau/sides, (i+1)*math.tau/sides
                p = [point(ya, ra, t0), point(yb, rb, t0, k+1==len(rings)-1),
                     point(yb, rb, t1, k+1==len(rings)-1), point(ya, ra, t1)]
                lowest = min(y for y, _ in rings)
                span = max(y for y, _ in rings)-lowest
                v0, v1 = (ya-lowest)/span, (yb-lowest)/span
                # Camera sees the +Z side: angle increases right-to-left,
                # so reverse U to keep printed labels readable.
                u0, u1 = 1-i/sides, 1-(i+1)/sides
                self.quad(p, [(u0, 1-v0), (u0, 1-v1), (u1, 1-v1), (u1, 1-v0)], material)
        for top, (y, r) in ((False, rings[0]), (True, rings[-1])):
            if top and not top_cap:
                continue
            if not top and not bottom_cap:
                continue
            for i in range(sides):
                # Nonzero-area triangle faces are accepted by Forge's OBJ loader.
                t0, t1 = i*math.tau/sides, (i+1)*math.tau/sides
                p = [(offset[0], offset[1]+y-bite*.18 if top else offset[1]+y, offset[2]),
                     point(y, r, t1, top), point(y, r, t0, top)]
                uv = [(.5,.5), (.5+.48*math.cos(t1),.5+.48*math.sin(t1)), (.5+.48*math.cos(t0),.5+.48*math.sin(t0))]
                if not top:
                    p.reverse(); uv.reverse()
                self.quad(p, uv, cap)

    def box(self, lo, hi, material):
        x,y,z = lo; a,b,c = hi
        for p in [[(x,y,z),(x,b,z),(a,b,z),(a,y,z)], [(a,y,c),(a,b,c),(x,b,c),(x,y,c)],
                  [(x,y,c),(x,b,c),(x,b,z),(x,y,z)], [(a,y,z),(a,b,z),(a,b,c),(a,y,c)],
                  [(x,b,z),(x,b,c),(a,b,c),(a,b,z)], [(x,y,c),(x,y,z),(a,y,z),(a,y,c)]]:
            self.quad(p, [(0,1),(0,0),(1,0),(1,1)], material)

    def save(self, name):
        (MODELS / (name+'.obj')).write_text('\n'.join(self.lines)+'\n', encoding='utf-8')
        display = {
            'thirdperson_righthand': {'rotation':[0,0,0], 'translation':[0,2,0], 'scale':[.65,.65,.65]},
            'thirdperson_lefthand': {'rotation':[0,0,0], 'translation':[0,2,0], 'scale':[.65,.65,.65]},
            'firstperson_righthand': {'rotation':[0,-15,-12], 'translation':[0,0,0], 'scale':[.75,.75,.75]},
            'firstperson_lefthand': {'rotation':[0,15,12], 'translation':[0,0,0], 'scale':[.75,.75,.75]},
            'ground': {'translation':[0,3,0], 'scale':[.55,.55,.55]},
            'fixed': {'rotation':[0,0,-25], 'scale':[1,1,1]},
        }
        model = {'loader':'forge:obj', 'model':f'examplemod:models/item/food/{name}.obj',
                 'flip_v': True, 'automatic_culling': False, 'shade_quads': True,
                 'render_type':'minecraft:cutout', 'textures':{'particle':'examplemod:models/food/metal'},
                 'display': display}
        (MODELS / (name+'.json')).write_text(json.dumps(model, indent=2)+'\n', encoding='utf-8')


materials = [p.stem for p in sorted(TEXTURES.glob('*.png'))]
(MODELS / 'food.mtl').write_text('\n'.join(f'newmtl {m}\nKd 1 1 1\nmap_Kd examplemod:models/food/{m}\n' for m in materials), encoding='utf-8')


def _tube(mesh, path, radius, material, sides=6):
    points = [np.array(p, np.float64) for p in path]
    rings = []
    for i, point in enumerate(points):
        tangent = points[min(i + 1, len(points) - 1)] - points[max(i - 1, 0)]
        tangent /= np.linalg.norm(tangent)
        aside = np.cross(tangent, [0.0, 0.0, 1.0] if abs(tangent[2]) < .9 else [1.0, 0.0, 0.0])
        aside /= np.linalg.norm(aside)
        up = np.cross(aside, tangent)
        rings.append([tuple(point + (aside * math.cos(k * math.tau / sides)
                                     + up * math.sin(k * math.tau / sides)) * radius)
                      for k in range(sides)])
    for low, high in zip(rings, rings[1:]):
        for k in range(sides):
            n = (k + 1) % sides
            mesh.quad([low[k], high[k], high[n], low[n]], [(0, 0), (0, 1), (1, 1), (1, 0)], material)


def _cap(mesh, rim, sides, centre, material, flip=False):
    """Fan the last ring shut; flip winds a downward-facing base."""
    for j in range(sides):
        t0 = j * math.tau / sides
        t1 = (j + 1) * math.tau / sides
        uvs = [(.5, .5)]
        uvs.append((.5 + .47 * math.cos(t1), .5 + .47 * math.sin(t1)))
        uvs.append((.5 + .47 * math.cos(t0), .5 + .47 * math.sin(t0)))
        points = [centre, rim(t1), rim(t0)]
        if flip:
            points.reverse()
            uvs.reverse()
        mesh.quad(points, [(u, 1 - v) for u, v in uvs], material)


# --- loaf ---------------------------------------------------------------
# .32/.248/.176 top faces stay put: FoodUseMotion's authored mouth contacts
# and FoodUseMotionTest are calibrated against them.

for bites in range(3):
    top = BREAD_TOP - bites * .072
    notch = .034 if bites else 0.0
    mesh = Mesh()

    def loaf(theta, y, level=None):
        radius = _curve(BREAD_KEYS, y) * (1 + .014 * math.sin(3 * theta + 1.1)
                                          + .009 * math.sin(5 * theta - .4 + 7 * y)
                                          + .005 * math.sin(8 * theta + 2.2 - 11 * y))
        radius += float(_slash(np.array(theta), np.array(y), top)[0])
        radius = max(radius, .004)
        drop = notch * float(_bite(np.array(theta))) * float(_ramp(top - .085, top, y)) if notch else 0.0
        return (radius * math.cos(theta) + .010 * math.sin(math.tau * (y + .32) / .64),
                y - drop, radius * math.sin(theta) * .78)

    levels = [BREAD_BOTTOM + (top - BREAD_BOTTOM) * i / BREAD_RINGS for i in range(BREAD_RINGS + 1)]
    for i in range(BREAD_RINGS):
        for j in range(BREAD_SIDES):
            t0 = j * math.tau / BREAD_SIDES
            t1 = (j + 1) * math.tau / BREAD_SIDES
            mesh.quad([loaf(t0, levels[i]), loaf(t0, levels[i + 1]),
                       loaf(t1, levels[i + 1]), loaf(t1, levels[i])],
                      [(1 - j / BREAD_SIDES, 1 - (levels[i] + .32) / .64),
                       (1 - j / BREAD_SIDES, 1 - (levels[i + 1] + .32) / .64),
                       (1 - (j + 1) / BREAD_SIDES, 1 - (levels[i + 1] + .32) / .64),
                       (1 - (j + 1) / BREAD_SIDES, 1 - (levels[i] + .32) / .64)], 'crust')
    _cap(mesh, lambda t: loaf(t, top), BREAD_SIDES,
         (0.0, top - notch * .62, 0.0), 'crumb' if bites else 'crust')
    # Base is flat, pale and slightly crouched, like a loaf that stood on a tray.
    _cap(mesh, lambda t: loaf(t, BREAD_BOTTOM), BREAD_SIDES,
         (0.0, BREAD_BOTTOM - .004, 0.0), 'crust', flip=True)
    mesh.save('bread' + ('' if bites == 0 else f'_bite{bites}'))


# --- cured link ---------------------------------------------------------

for bites in range(3):
    top = .29 - bites * .075
    notch = .025 if bites else 0.0
    mesh = Mesh()

    def link(theta, y):
        radius = _curve(LINK_KEYS, y) * (1 + .006 * math.sin(5 * theta + 1.9)
                                         + .004 * math.sin(9 * theta - 2.2 + 13 * y)
                                         + .0025 * math.sin(3 * theta - 4.1 - 6 * y))
        radius = max(radius, .003)
        drop = notch * float(_bite(np.array(theta))) * float(_ramp(top - .05, top, y)) if notch else 0.0
        return (radius * math.cos(theta) + .008 * math.sin(math.tau * (y + .318) / .608),
                y - drop, radius * math.sin(theta) * .93)

    levels = [LINK_BOTTOM + (top - LINK_BOTTOM) * i / LINK_RINGS for i in range(LINK_RINGS + 1)]
    for i in range(LINK_RINGS):
        for j in range(LINK_SIDES):
            t0 = j * math.tau / LINK_SIDES
            t1 = (j + 1) * math.tau / LINK_SIDES
            mesh.quad([link(t0, levels[i]), link(t0, levels[i + 1]),
                       link(t1, levels[i + 1]), link(t1, levels[i])],
                      [(1 - j / LINK_SIDES, 1 - (levels[i] - LINK_BOTTOM) / (top - LINK_BOTTOM)),
                       (1 - j / LINK_SIDES, 1 - (levels[i + 1] - LINK_BOTTOM) / (top - LINK_BOTTOM)),
                       (1 - (j + 1) / LINK_SIDES, 1 - (levels[i + 1] - LINK_BOTTOM) / (top - LINK_BOTTOM)),
                       (1 - (j + 1) / LINK_SIDES, 1 - (levels[i] - LINK_BOTTOM) / (top - LINK_BOTTOM))], 'casing')
    _cap(mesh, lambda t: link(t, top), LINK_SIDES,
         (0.0, top - notch * .62, 0.0), 'salami' if bites else 'casing')
    # Tied end: a drawn-in casing, a tight knot of twine and a short tail.
    mesh.lathe([(-.3235, .0045), (-.3210, .0090), (-.3180, .0112), (-.3150, .0100),
                (-.3125, .0060)], 'twine', 'twine', sides=8, zscale=.92)
    _tube(mesh, [(-.004, -.3195, .003), (.004, -.3290, .008), (.014, -.3345, .008),
                 (.024, -.3355, .004)], .0026, 'twine')
    mesh.save('sausage' + ('' if bites == 0 else f'_bite{bites}'))


def tin_can(name, opened, label, contents):
    """Rolled tin: double seams, a paper wrap and a lever lid.

    The wrap and the contents are the only difference between the beef and the
    sweet-corn tins, so they share every calibrated edge: the seam crown at
    .145, the rim radius and the lid hinge point all stay where
    FoodUseMotion.stewRim and the opening swing expect them.
    """
    m = Mesh()
    sides = STEW_SIDES
    # Base double seam: the plate rolls over itself under the wall, so the can
    # stands on a bead instead of a flat disc.
    m.lathe([(STEW_BOTTOM, .1272), (STEW_BOTTOM+.0014, .1368),
             (STEW_BOTTOM+.0038, .1434), (STEW_BOTTOM+.0086, .1464),
             (STEW_BOTTOM+.0144, .1470), (STEW_BOTTOM+.0190, .1452),
             (STEW_BOTTOM+.0216, .1428)], 'tinplate', 'tinplate',
            sides=sides, top_cap=False)
    m.lathe([(STEW_BOTTOM+.0216, .1428), (LABEL_LO, .1446)], 'tinplate',
            'tinplate', sides=sides, top_cap=False)
    # The wrap: paper proud of the plate, with the paper's edge as a step, so
    # the label reads as a glued sheet rather than paint on metal.
    m.lathe([(LABEL_LO, .1446), (LABEL_LO+.0016, .1468), (-.0200, .1474),
             (.0200, .1474), (LABEL_HI-.0016, .1468), (LABEL_HI, .1446)],
            label, 'tinplate', sides=sides)
    m.lathe([(LABEL_HI, .1446), (.1300, .1442)], 'tinplate', 'tinplate',
            sides=sides, top_cap=False)
    # Top double seam, crowned at the calibrated .145 rim height.
    m.lathe([(.1300, .1442), (.1330, .1470), (.1370, .1486), (.1406, .1480),
             (.1432, .1454), (STEW_TOP, .1410)],
            'tinplate', 'tinplate', sides=sides, top_cap=False)
    # Inner throat dropped a few millimetres in from the crown; its lower rim
    # stays open, otherwise the cap would seal the tin over the contents.
    m.lathe([(.1400, .1330), (STEW_TOP, .1410)], 'tinplate', 'tinplate',
            sides=sides, top_cap=False, bottom_cap=False)
    if opened:
        # The contents sit pressed just under the seam, dished slightly in the
        # middle so the surface catches a gradient instead of reading flat; the
        # crown reaches the throat so no bare wall shows around the filling.
        m.lathe([(.1330, .1330), (.1352, .1326), (.1370, .1300),
                 (.1376, .1320)], contents, contents, sides=sides)
    else:
        # Lever lid seated inside the seam: a flat panel with a rolled edge,
        # two hinge knuckles at the back and the lever tab riveted on top.
        m.lathe([(.1400, .1356), (.1428, .1348), (.1444, .1340)],
                'tinplate', 'deck', sides=sides)
        for x in (-.0320, .0320):
            m.box((x-.0090, .1380, -.1420), (x+.0090, .1452, -.1310), 'tinplate')
        m.box((-.0300, .1444, .0680), (.0300, .1474, .1300), 'tinplate')
        m.box((-.0090, .1474, .0840), (.0090, .1494, .1020), 'tinplate')
    m.save(name + ('_open' if opened else ''))


def stew_can(opened):
    tin_can('stew', opened, 'stew_label', 'stew_meat')


def corn_can(opened):
    tin_can('corn', opened, 'corn_label', 'corn_kernel')


# --- energy can -----------------------------------------------------------
# A 250 ml can reads by its silhouette: a rolled base chime, a straight printed
# wall, a necked-in shoulder and a rolled bead around a dished deck. The
# drinking aperture stays at (0, .205, .037) - FoodUseMotion.energySpout and the
# first-person sip contact are calibrated on that point, so the deck height does
# not move even though the body is slimmer than the old block.
ENERGY_TOP, ENERGY_RADIUS = .205, .086
ENERGY_SIDES = 44
APERTURE_Y, APERTURE_Z = .0340, .0340


def _tab(m, y):
    """Flat pull tab: a finger plate with a real hole and a nose over the panel."""
    lo, hi = y, y + .0030
    # Back plate: a frame, so the finger hole is an opening rather than a print.
    for a, b in ((-.0280, -.0150), (.0150, .0280)):
        m.box((a, lo, -.0620), (b, hi, -.0200), 'alu')
    for a, b in ((-.0620, -.0540), (-.0280, -.0200)):
        m.box((-.0280, lo, a), (.0280, hi, b), 'alu')
    # The nose narrows and reaches forward over the scored panel to press it in.
    m.box((-.0150, lo, -.0260), (.0150, hi, -.0160), 'alu')
    m.box((-.0100, lo, -.0180), (.0100, y + .0026, .0210), 'alu')


def energy_can(opened):
    m = Mesh()
    sides = ENERGY_SIDES
    # Base chime: the wall tucks under a rolled rim, so the can stands on its edge.
    m.lathe([(-.2050, .0556), (-.2038, .0696), (-.2008, .0800), (-.1962, .0846),
             (-.1892, .0862)], 'alu', 'alu', sides=sides)
    # Printed wall; it stops where the neck starts, a little over 2 cm below the rim.
    m.lathe([(-.1888, .0862), (-.0900, .0868), (.0300, .0868), (.1336, .0864)],
            'energy_label', 'alu', sides=sides)
    # Neck: an S-curve from the wall into the bead, no hard crease at the shoulder.
    m.lathe([(.1332, .0864), (.1430, .0852), (.1520, .0826), (.1620, .0790),
             (.1720, .0750), (.1780, .0730), (.1810, .0724)], 'alu', 'alu', sides=sides)
    # Rolled bead around the deck; the wall then drops back in towards the dish.
    m.lathe([(.1806, .0724), (.1886, .0740), (.1962, .0736), (.2018, .0714),
             (.2048, .0686)], 'alu', 'alu', sides=sides, top_cap=False)
    m.lathe([(.2048, .0686), (.2010, .0660)], 'alu', 'alu', sides=sides, top_cap=False)
    # Dished deck, recessed under the bead, so the opened rim keeps its shadow.
    m.lathe([(.2004, .0658), (.2010, .0660)], 'deck', 'deck', sides=sides)
    if opened:
        # The dark drinking aperture, right under the animated spout anchor.
        m.lathe([(.2012, .0240), (.2016, .0240)], 'dark', 'dark', sides=24,
                zscale=1.32, offset=(0, 0, .0340))
    else:
        # Scored panel over the aperture, with the flat tab on top of it.
        m.lathe([(.2012, .0226), (.2018, .0218)], 'deck', 'deck', sides=24,
                zscale=1.32, offset=(0, 0, .0340))
        _tab(m, .2018)
    m.save('energy' + ('_open' if opened else ''))


def _torn_rim(mesh, hx, hz, y, material, seed=7441, thick=.0050, amp=.0026):
    """Ragged paper edge left along the perforation of an opened carton.

    Teeth vary in width and height and some are torn off clean, so the rim reads
    as broken board instead of a comb.
    """
    rng = random.Random(seed)
    for span, fixed, normal in ((2 * hx, hz, -1), (2 * hz, hx, 1)):
        n = max(6, int(span / .030))
        for i in range(n):
            a0 = -fixed + span * i / n
            a1 = a0 + span / n * rng.uniform(.62, 1.0) + .0004
            tall = .0004 if rng.random() < .22 else amp * rng.uniform(.45, 1.0) + .0004
            if normal < 0:      # long walls, teeth along x at the near and far rim
                mesh.box((a0, y, fixed - thick), (a1, y + tall, fixed), material)
                mesh.box((a0, y, -fixed), (a1, y + tall * rng.uniform(.6, 1.0), -fixed + thick), material)
            else:               # short ends, teeth along z
                mesh.box((fixed - thick, y, a0), (fixed, y + tall, a1), material)
                mesh.box((-fixed, y, a0), (-fixed + thick, y + tall * rng.uniform(.6, 1.0), a1), material)


def irp_box(bites):
    """Elongated ration carton: printed sleeve, perforated band, galettes inside.

    bites 0 is the sealed carton (the perforated band is still on), bite 1 still
    has one galette in the opened box, bite 2 leaves an empty lined tray with
    crumbs. The torn band itself is a separate mesh (`irp_lid`) drawn in hinge
    coordinates, so the animator can fold it back with its own transform.
    """
    m = Mesh()
    hx, hz = IRP_HALF_X, IRP_HALF_Z
    wall = .0050
    bottom, top, tear = IRP_BOTTOM, IRP_TOP, IRP_TEAR
    # Four board walls and a floor: an open box keeps a real cavity.
    m.box((-hx, bottom, hz - wall), (hx, tear, hz), 'irp_card')
    m.box((-hx, bottom, -hz), (hx, tear, -hz + wall), 'irp_card')
    m.box((-hx, bottom, -hz + wall), (-hx + wall, tear, hz - wall), 'irp_card')
    m.box((hx - wall, bottom, -hz + wall), (hx, tear, hz - wall), 'irp_card')
    m.box((-hx, bottom, -hz), (hx, bottom + .0032, hz), 'irp_card')
    # Printed panels sit a hair proud of the board on the long and short walls.
    m.box((-hx + .0040, IRP_LABEL_LO, hz), (hx - .0040, IRP_LABEL_HI, hz + .0012), 'irp_label')
    m.box((hx, IRP_LABEL_LO, -hz + .0040), (hx + .0012, IRP_LABEL_HI, hz - .0040), 'irp_end_b')
    m.box((-hx - .0012, IRP_LABEL_LO, -hz + .0040), (-hx, IRP_LABEL_HI, hz - .0040), 'irp_end')
    if bites == 0:
        # Sealed: the tear band is the whole top strip, printed with its dashes.
        m.box((-hx, tear + .0004, -hz), (hx, top, hz), 'irp_band')
        for lo, hi in (((-hx, tear - .0028, hz - .0004), (hx, tear - .0006, hz + .0002)),
                       ((-hx, tear - .0028, -hz - .0002), (hx, tear - .0006, -hz + .0004)),
                       ((hx - .0004, tear - .0028, -hz), (hx + .0002, tear - .0006, hz)),
                       ((-hx - .0002, tear - .0028, -hz), (-hx + .0004, tear - .0006, hz))):
            m.box(lo, hi, 'dark')
        m.box((hx - .0330, tear - .0014, hz), (hx - .0070, tear + .0082, hz + .0100), 'irp_band')
        m.box((hx - .0330, tear - .0034, hz + .0068), (hx - .0070, tear - .0006, hz + .0116), 'irp_tape')
        m.box((-hx - .0008, tear - .0036, -hz - .0008), (hx + .0008, tear + .0008, hz + .0008),
              'irp_tape')
        m.box((-.0480, tear - .0032, hz + .0008), (.0480, tear + .0008, hz + .0062), 'irp_tape')
    else:
        _torn_rim(m, hx, hz, tear, 'irp_card')
        # Recessed lined tray: the board walls stay visible around the paper.
        m.box((-hx + wall, tear - .0170, -hz + wall), (hx - wall, tear - .0142, hz - wall),
              'irp_liner')
        m.box((-hx + wall, tear - .0142, -hz + wall), (hx - wall, tear - .0136, hz - wall),
              'irp_liner')
        m.box((-hx + wall, tear - .0142, -hz + wall), (-hx + wall + .0030, tear - .0136, hz - wall),
              'irp_liner')
        m.box((hx - wall - .0030, tear - .0142, -hz + wall), (hx - wall, tear - .0136, -hz + wall + .0030),
              'irp_liner')
        laid = {0: [], 1: [(.0930, .0100), (-.0890, -.0060)],
                2: [(.0930, .0100)], 3: []}[bites]
        for cx, cz in laid:
            m.lathe([(tear - .0142, .0610), (tear - .0050, .0610)], 'galette', 'galette',
                    sides=28, offset=(cx, 0, cz))
        if bites == 3:
            rng = random.Random(7531)
            for _ in range(9):               # crumbs left on the liner
                cx, cz = rng.uniform(-.13, .13), rng.uniform(-.09, .09)
                r = rng.uniform(.0026, .0058)
                m.box((cx - r, tear - .0140, cz - r), (cx + r, tear - .0132, cz + r), 'galette')
    m.save({0: 'irp', 1: 'irp_open', 2: 'irp_open_bite1', 3: 'irp_open_bite2'}[bites])


# Torn band in hinge coordinates: the far top edge sits on the knuckle that
# food motion uses for the ration (-150 degrees about (0, .124, -.148)), so the
# strip peels from the near rim and folds back behind the box.
m = Mesh()
m.box((-IRP_HALF_X, -.0220, 0.0), (IRP_HALF_X, 0.0, 2 * IRP_HALF_Z), 'irp_band')
# Ragged break along the leading edge where the strip came off the perforation.
_rng = random.Random(7459)
_x = -IRP_HALF_X
while _x < IRP_HALF_X - .004:
    _w = _rng.uniform(.010, .026)
    _drop = _rng.uniform(.0022, .0062)
    m.box((_x, -.0220, 2 * IRP_HALF_Z - _drop), (_x + _w, 0.0, 2 * IRP_HALF_Z), 'irp_band')
    _x += _w + _rng.uniform(.004, .010)
# The gummed tape that was torn through, still clinging to the leading edge.
m.box((-IRP_HALF_X, -.0240, -.0100), (IRP_HALF_X, .0010, .0020), 'irp_tape')
m.save('irp_lid')


for opened in (False, True):
    stew_can(opened)
    corn_can(opened)
    energy_can(opened)

# Ration carton: sealed, opened with two galettes, then one and none.
for bites in range(4):
    irp_box(bites)

# The same galette as in the carton, centred on the animated hand's grip.
m = Mesh()
m.lathe([(-.0046, .0610), (.0046, .0610)], 'galette', 'galette', sides=28)
m.save('irp_galette')

# Lever lid, shared by both tins. Its origin is the hinge at the far edge of the
# can, so the -112 degree swing of FoodUseMotion peels it off the seam without
# drifting: the rolled edge sits a few millimetres below the seam crown and the
# lever tab is riveted flat on the panel, ready to be hooked by the helper hand.
for lid_name in ('stew_lid', 'corn_lid'):
    m = Mesh()
    m.lathe([(-.0086, .1318), (-.0062, .1332), (-.0034, .1316), (-.0006, .1258),
             (.0022, .1180), (.0036, .1080)], 'tinplate', 'tinplate',
            offset=(0, 0, .1320), sides=40)
    # Knuckle at the hinge, matching the gap between the can's two knuckles.
    m.box((-.0110, -.0100, .0000), (.0110, .0070, .0180), 'tinplate')
    # Lever tab and its rivet.
    m.box((-.0235, .0036, .1900), (.0235, .0066, .2500), 'tinplate')
    m.box((-.0080, .0066, .2050), (.0080, .0090, .2210), 'tinplate')
    m.save(lid_name)
m=Mesh()
# The tab that leaves the can: the same shape as the closed can's pull tab, so
# the hinge swing reads as one piece of metal rather than a second object.
_tab(m, .0)
m.save('energy_lid')

for tin, filling in (('stew', 'stew_meat'), ('corn', 'corn_kernel')):
    for full in (False, True):
        m = Mesh()
        # Stamped tin spoon: a tapered shaft, a shoulder and a drawn bowl whose
        # centre stays on the calibrated (0, -.06, 0) contact point.
        m.box((-.0090, -.030, -.0130), (.0090, .135, .0032), 'tinplate')
        m.box((-.0125, .135, -.0124), (.0125, .2230, .0036), 'tinplate')
        m.box((-.0100, .2230, -.0112), (.0100, .2360, .0028), 'tinplate')
        # Drawn bowl: the profile runs down the outside, over the rim and back
        # up the cavity wall, so the spoon reads as stamped sheet, not a lump.
        m.lathe([(-.0720, .0030), (-.0700, .0140), (-.0655, .0270), (-.0590, .0390),
                 (-.0490, .0465), (-.0390, .0480), (-.0320, .0470), (-.0292, .0455),
                 (-.0320, .0420), (-.0400, .0360), (-.0500, .0270), (-.0600, .0140),
                 (-.0640, .0040)], 'tinplate', 'tinplate', zscale=.44, sides=30)
        if full:
            m.lathe([(-.0620, .0060), (-.0600, .0170), (-.0520, .0260), (-.0420, .0330),
                     (-.0340, .0400), (-.0300, .0430)], filling, filling,
                    zscale=.42, offset=(0, 0, .0050), sides=30)
        m.save(tin + '_spoon' + ('_full' if full else ''))

def _lip(m, ex, ez, y, height, material, width=.0032):
    """Crinkled foil edge where two wrapper walls stop and the bar is exposed."""
    m.box((-ex, y, -ez), (ex, y + height, -ez + width), material)
    m.box((-ex, y, ez - width), (ex, y + height, ez), material)
    m.box((-ex, y, -ez + width), (-ex + width, y + height, ez - width), material)
    m.box((ex - width, y, -ez + width), (ex, y + height, ez - width), material)


def _fracture(m, half_x, half_z, top, material, seed):
    """Broken top of a bitten bar: a wavy, torn plate with a short skirt.

    A straight cut reads as a factory slice, so the surface the bite leaves
    rises towards the middle of the bar and dips at the corners the way a
    snapped slab does.
    """
    rng = random.Random(seed)
    nx, nz = 8, 6
    base = top - .0075

    def height(i, j):
        # The mouth bites the front edge, so the fracture slopes down towards
        # +z and keeps a soft wobble instead of a machined cut. The rim keeps a
        # minimum stand above the slab so the skirt never collapses to a sliver.
        return (base + .0018 + .0058 * (1.0 - j / nz)
                + .0009 * math.sin(i * .9 + j * .6 + seed)
                + rng.uniform(-.0005, .0005))

    ys = [[height(i, j) for j in range(nz + 1)] for i in range(nx + 1)]

    def at(i, j):
        return (-half_x + 2 * half_x * i / nx, ys[i][j], -half_z + 2 * half_z * j / nz)

    for i in range(nx):
        for j in range(nz):
            m.quad([at(i, j), at(i, j + 1), at(i + 1, j + 1), at(i + 1, j)],
                   [(i / nx, j / nz), (i / nx, (j + 1) / nz),
                    ((i + 1) / nx, (j + 1) / nz), ((i + 1) / nx, j / nz)], material)
    for i in range(nx):                       # front and back skirts
        for j, back in ((0, False), (nz, True)):
            a, b = at(i, j), at(i + 1, j)
            if back:
                m.quad([(b[0], b[1], b[2]), (a[0], a[1], a[2]),
                        (a[0], base, a[2]), (b[0], base, b[2])],
                       [(i / nx, 1), ((i + 1) / nx, 1), ((i + 1) / nx, 0), (i / nx, 0)], material)
            else:
                m.quad([(a[0], a[1], a[2]), (b[0], b[1], b[2]),
                        (b[0], base, b[2]), (a[0], base, a[2])],
                       [(i / nx, 0), ((i + 1) / nx, 0), ((i + 1) / nx, 1), (i / nx, 1)], material)
    for j in range(nz):                       # left and right skirts
        for i, right in ((0, False), (nx, True)):
            a, b = at(i, j), at(i, j + 1)
            if right:
                m.quad([(b[0], b[1], b[2]), (a[0], a[1], a[2]),
                        (a[0], base, a[2]), (b[0], base, b[2])],
                       [(j / nz, 1), ((j + 1) / nz, 1), ((j + 1) / nz, 0), (j / nz, 0)], material)
            else:
                m.quad([(a[0], a[1], a[2]), (b[0], b[1], b[2]),
                        (b[0], base, b[2]), (a[0], base, a[2])],
                       [(j / nz, 0), ((j + 1) / nz, 0), ((j + 1) / nz, 1), (j / nz, 1)], material)


def chocolate(bites):
    """Moulded chocolate slab, bitten down from the top above a paper wrapper."""
    m = Mesh()
    top = CHOCO_TOP - bites * CHOCO_BITE
    core_top = top if bites == 0 else top - .0072
    m.box((-CHOCO_HALF_X, CHOCO_BOTTOM, -CHOCO_HALF_Z),
          (CHOCO_HALF_X, core_top, CHOCO_HALF_Z), 'choco')
    if bites:
        _fracture(m, CHOCO_HALF_X * .996, CHOCO_HALF_Z * .996, top,
                  'choco_break', 420 + bites)
    # The wrapper is a sheet proud of the slab; the foil lip is where it tears.
    off = .0040
    m.box((-CHOCO_HALF_X - off, CHOCO_BOTTOM - .0025, -CHOCO_HALF_Z - off),
          (CHOCO_HALF_X + off, CHOCO_WRAP_TOP, CHOCO_HALF_Z + off), 'choco_wrap')
    _lip(m, CHOCO_HALF_X + off, CHOCO_HALF_Z + off, CHOCO_WRAP_TOP, .0020, 'tinplate')
    m.save('chocolate' + ('' if bites == 0 else f'_bite{bites}'))


def protein(bites):
    """Pressed protein bar, bitten down from the top above a foil wrapper."""
    m = Mesh()
    top = BAR_TOP - bites * BAR_BITE
    core_top = top if bites == 0 else top - .0072
    m.box((-BAR_HALF_X, BAR_BOTTOM, -BAR_HALF_Z),
          (BAR_HALF_X, core_top, BAR_HALF_Z), 'bar_core')
    if bites:
        _fracture(m, BAR_HALF_X * .996, BAR_HALF_Z * .996, top, 'bar_core', 460 + bites)
    off = .0030
    m.box((-BAR_HALF_X - off, BAR_BOTTOM - .0025, -BAR_HALF_Z - off),
          (BAR_HALF_X + off, BAR_WRAP_TOP, BAR_HALF_Z + off), 'bar_wrap')
    _lip(m, BAR_HALF_X + off, BAR_HALF_Z + off, BAR_WRAP_TOP, .0020, 'tinplate')
    m.save('protein_bar' + ('' if bites == 0 else f'_bite{bites}'))


for bites in range(3):
    chocolate(bites)
    protein(bites)

# Prepared meals retain the spoon's calibrated bowl/contact coordinates.
for name, filling, oval in [('hearty', 'meat', .65), ('porridge', 'buckwheat', .73)]:
    m = Mesh()
    radius = .225 if name == 'hearty' else .20
    m.lathe([(-.09,.105),(-.065,.145),(.06,radius*.94),(.145,radius)],
            'enamel' if name == 'hearty' else 'metal', sides=40, zscale=oval, top_cap=False)
    m.lathe([(.145,radius),(.151,radius-.004),(.139,radius-.015)], 'dark', sides=40, zscale=oval, top_cap=False)
    m.lathe([(.11,radius-.02),(.12,radius-.02)], filling, filling, sides=40, zscale=oval)
    if name == 'porridge':
        for side in (-1, 1):
            m.box((side*.20-.022,-.05,-.045),(side*.20+.022,-.035,.045),'metal')
    decor = random.Random(790 if name == 'porridge' else 795)
    for i in range(30):
        x, z = decor.uniform(-.115,.115), decor.uniform(-.09,.09)*oval
        if x*x+(z/oval)**2 > .145**2: continue
        r = decor.uniform(.012,.025)
        m.lathe([(.12,r),(.134,r*.88),(.14,r*.45)],
                'mushroom' if i%3 == 0 else filling, 'mushroom' if i%3 == 0 else filling,
                sides=8, zscale=.75, offset=(x,0,z))
    m.save(name)
    for full in (False, True):
        m = Mesh()
        m.box((-.011,-.014,-.014),(.011,.23,.005),'metal')
        m.lathe([(-.085,.015),(-.078,.035),(-.033,.043),(-.015,.025)],'metal','metal',zscale=.40)
        if full: m.lathe([(-.08,.027),(-.025,.031),(-.016,.021)],filling,filling,zscale=.48,offset=(0,0,.01))
        m.save(name+'_spoon'+('_full' if full else ''))

m = Mesh()
m.lathe([(-.17,.105),(-.15,.125),(.155,.125),(.17,.125)],'enamel','enamel',top_cap=False)
m.lathe([(.17,.125),(.175,.122),(.16,.112)],'dark','dark',top_cap=False)
m.lathe([(.135,.11),(.14,.11)],'tea','tea')
# A closed enamel handle, with a real opening rather than a solid block.
m.box((.12,.075,-.018),(.225,.10,.018),'enamel')
m.box((.20,-.09,-.018),(.225,.075,.018),'enamel')
m.box((.12,-.115,-.018),(.225,-.09,.018),'enamel')
m.save('tea')

atlas_path = ASSETS.parent / 'minecraft/atlases/blocks.json'
atlas = json.loads(atlas_path.read_text(encoding='utf-8'))
entry = {'type': 'minecraft:directory', 'source': 'models/food', 'prefix': 'models/food/'}
if entry not in atlas['sources']:
    atlas['sources'].append(entry)
    atlas_path.write_text(json.dumps(atlas, indent=2) + '\n', encoding='utf-8')

print(f'Generated {len(list(MODELS.glob("*.obj")))} meshes and {len(materials)} textures in {ASSETS}')
