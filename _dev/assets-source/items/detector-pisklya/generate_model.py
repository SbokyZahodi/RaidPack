"""Original P-01 "Pisklya" field detector: chamfered housing, baked material atlas.

Python 3 + Pillow + NumPy, like the food generator: the atlas is painted from
noise, wear and printed details instead of hand-drawn tiles, and the geometry is
described part by part with explicit per-face material rectangles.

Run from anywhere:

    py -3 _dev/assets-source/items/detector-pisklya/generate_model.py

Writes the detector's runtime assets only:
    textures/item/detector_pisklya.png                 (256x256 atlas)
    models/item/detector_pisklya_body.json             (chassis, dark lamp)
    models/item/detector_pisklya_contact.json          (chassis, lit lamp)
    models/item/detector_otklik.json                   (contact selector)
"""

from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"
TEXTURES = ASSETS / "textures/item"
MODELS = ASSETS / "models/item"

SIZE = 256
TILE = 64
GRID = 4
RNG = np.random.default_rng(7319)

# --------------------------------------------------------------------------
# noise helpers
# --------------------------------------------------------------------------


def _ease(t):
    return t * t * (3.0 - 2.0 * t)


def _ramp(a, b, x):
    """0 below a, 1 above b, eased in between."""
    return _ease(np.clip((x - a) / (b - a), 0.0, 1.0))


def _value(w, h, gx, gy, seed):
    """Smooth value noise on a gx-by-gy lattice, bilinearly upsampled."""
    rng = np.random.default_rng(seed)
    lattice = rng.random((gy + 1, gx + 1))
    xs = np.linspace(0.0, gx, w, endpoint=False)
    ys = np.linspace(0.0, gy, h, endpoint=False)
    x0 = np.floor(xs).astype(int)
    y0 = np.floor(ys).astype(int)
    fx = _ease(xs - x0)[None, :]
    fy = _ease(ys - y0)[:, None]
    a = lattice[np.ix_(y0, x0)]
    b = lattice[np.ix_(y0, x0 + 1)]
    c = lattice[np.ix_(y0 + 1, x0)]
    d = lattice[np.ix_(y0 + 1, x0 + 1)]
    top = a + (b - a) * fx
    bottom = c + (d - c) * fx
    return top + (bottom - top) * fy


def _fbm(w, h, gx, gy, seed, octaves=4, gain=0.5):
    total = np.zeros((h, w), dtype=np.float64)
    amplitude = 1.0
    weight = 0.0
    for octave in range(octaves):
        step = 1 << octave
        total += _value(w, h, min(w, gx * step), min(h, gy * step), seed + octave * 977) * amplitude
        weight += amplitude
        amplitude *= gain
    return total / weight


def _soften(pixels, radius):
    image = Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8), mode="RGB")
    return np.asarray(image.filter(ImageFilter.GaussianBlur(radius)), dtype=np.float64)


def _mix(a, b, t):
    a = np.asarray(a, dtype=np.float64)
    b = np.asarray(b, dtype=np.float64)
    t = np.asarray(t, dtype=np.float64)
    if t.ndim == 2:
        t = t[..., None]
    return a + (b - a) * t


def _tint(pixels, amount):
    """Broadcast a 2-D per-pixel amount over the three colour channels."""
    return np.asarray(amount, dtype=np.float64)[..., None] * pixels


def _font(size, bold=True):
    """Windows system fonts; the Pillow default has no Cyrillic glyphs."""
    import os

    fonts = Path(os.environ.get("WINDIR", r"C:\Windows")) / "Fonts"
    names = (("segoeuib.ttf", "arialbd.ttf", "tahomabd.ttf") if bold
             else ("segoeui.ttf", "arial.ttf", "tahoma.ttf"))
    for name in names:
        path = fonts / name
        if path.exists():
            return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


# --------------------------------------------------------------------------
# atlas
# --------------------------------------------------------------------------

atlas = np.zeros((SIZE, SIZE, 3), dtype=np.float64)
YY, XX = np.mgrid[0:TILE, 0:TILE]
LOCAL = np.stack([XX, YY], axis=-1).astype(np.float64)

# Material slots. Order is the atlas layout: row 0 is the painted housing,
# row 3 the printed plates.
OLIVE = 0          # olive drab cast paint
OLIVE_DARK = 1     # shadowed paint for recesses
RUBBER = 2         # soft rubber, grain only
STEEL = 3          # brushed steel hardware
BRASS = 4          # aged brass bezel / collar
LENS = 5           # amber lamp glass
MESH = 6           # speaker grille with real holes
STENCIL = 7        # bone stencil plate with lettering (sub-rect)
GASKET = 8         # black gasket / shadow gap
SCREW = 9          # slotted screw head
HAZARD = 10        # warning stripes
KNURL = 11         # knurled machined metal
BOOT = 12          # ribbed rubber boot
WORN = 13          # chipped paint over metal
ALU = 14           # clean aluminium tubes
LABEL = 15         # printed technical sticker


# Soft ambient-occlusion edge on every painted face: each panel darkens toward
# its border, which reads as the cast shell curving away from the light.
VIGNETTE = np.clip(np.minimum(np.minimum(XX, TILE - 1 - XX), np.minimum(YY, TILE - 1 - YY))
                   / (TILE * 0.5), 0.0, 1.0)


def olive_paint(seed, base_a, base_b, chips=0.0, dust=0.0, vignette=0.12):
    paint = _fbm(TILE, TILE, 3, 3, seed, 4)
    fine = _fbm(TILE, TILE, 26, 26, seed + 31, 3)
    blotch = _fbm(TILE, TILE, 6, 6, seed + 67, 3)
    tone = np.clip(0.40 + 0.58 * (paint - 0.5) + 0.26 * (blotch - 0.5) + 0.10 * (fine - 0.5), 0.0, 1.0)
    pixels = _mix(base_a, base_b, tone)
    speck = _fbm(TILE, TILE, 44, 44, seed + 91, 2)
    pixels += ((speck - 0.5) * 8.0)[..., None]
    if dust:
        low = _ease(np.clip((0.55 - blotch) / 0.3, 0.0, 1.0))
        pixels = _mix(pixels, (94, 90, 72), low * dust)
    if chips:
        scratch = _fbm(TILE, TILE, 3, 30, seed + 113, 3)
        chip = _ramp(0.60, 0.76, scratch)
        pixels = _mix(pixels, (108, 104, 96), chip * chips)
        pixels += (chip * chips)[..., None] * (fine[..., None] - 0.5) * 14.0
    if vignette:
        pixels = pixels * (1.0 - vignette * (1.0 - VIGNETTE))[..., None]
    return pixels


def draw_tile(slot, pixels):
    row, col = divmod(slot, GRID)
    atlas[row * TILE:(row + 1) * TILE, col * TILE:(col + 1) * TILE] = np.clip(pixels, 0, 255)


# Painted housing: warm olive drab with dust settled in the low spots.
draw_tile(OLIVE, olive_paint(4101, (72, 80, 58), (104, 112, 84), chips=0.14, dust=0.14))
draw_tile(OLIVE_DARK, olive_paint(4207, (44, 50, 38), (70, 78, 58), chips=0.08, dust=0.22))
draw_tile(WORN, olive_paint(4313, (52, 58, 44), (78, 84, 66), chips=0.55, dust=0.12, vignette=0.18))

# Rubber: dense grain with a dull sheen.
grain = _fbm(TILE, TILE, 30, 30, 5209, 3)
coarse = _fbm(TILE, TILE, 8, 8, 5301, 3)
rubber = _mix((22, 24, 23), (44, 47, 45), np.clip(0.40 + 0.5 * (coarse - 0.5) + 0.22 * (grain - 0.5), 0, 1))
rubber += ((grain - 0.5) * 7.0)[..., None]
draw_tile(RUBBER, _soften(rubber, 0.35))

# Brushed steel: long horizontal streaks plus a soft vertical gradient.
streak = _fbm(TILE, TILE, 3, 40, 5407, 3)
broad = _fbm(TILE, TILE, 6, 6, 5501, 3)
steel = _mix((96, 100, 103), (176, 181, 184), np.clip(0.46 + 0.34 * (broad - 0.5) + 0.30 * (streak - 0.5), 0, 1))
steel -= 4.0
draw_tile(STEEL, _soften(steel, 0.4))

# Aluminium tube: brighter, the spinning machined rings read as bands.
band = np.sin(YY / TILE * np.pi * 5.0) * 3.4
alu = _mix((132, 138, 141), (198, 203, 205), np.clip(0.52 + 0.28 * (broad - 0.5) + 0.18 * (streak - 0.5), 0, 1)) + band[..., None]
draw_tile(ALU, _soften(alu, 0.45))

# Aged brass: greenish patina in the low spots.
patina = _fbm(TILE, TILE, 5, 5, 5601, 4)
brass = _mix((96, 76, 32), (188, 156, 82), np.clip(0.44 + 0.42 * (patina - 0.5) + 0.16 * (streak - 0.5), 0, 1))
green = _ramp(0.52, 0.74, _fbm(TILE, TILE, 9, 9, 5703, 3))
brass = _mix(brass, (86, 104, 74), green * 0.34)
brass += ((grain - 0.5) * 5.0)[..., None]
draw_tile(BRASS, _soften(brass, 0.5))

# Amber lamp glass: bright core, darker rim, hairline bubbles.
radius = np.hypot(XX - 31.5, YY - 31.5) / 45.0
core = np.clip(1.0 - radius, 0, 1) ** 0.7
lens = _mix((150, 74, 16), (255, 196, 96), core)
bubble = _fbm(TILE, TILE, 16, 16, 5801, 3)
lens += ((bubble - 0.5) * 14.0)[..., None]
lens = _mix(lens, (255, 236, 190), _ramp(0.10, 0.0, radius) * 0.8)
draw_tile(LENS, _soften(lens, 0.5))

# Speaker grille: punched holes on a dark backing plate.
mesh = np.zeros((TILE, TILE, 3), dtype=np.float64)
mesh[:, :] = (30, 32, 31)
hole_mask = np.zeros((TILE, TILE), dtype=bool)
step = 4.0
for gy in range(0, TILE, 4):
    for gx in range(0, TILE, 4):
        cx = gx + 2.0
        cy = gy + 2.0
        hole_mask |= (np.hypot(XX - cx, YY - cy) <= 1.15)
mesh[hole_mask] = (8, 9, 9)
rim_light = np.clip(1.0 - np.abs(np.hypot((XX % step) - 2.0, (YY % step) - 2.0) - 1.15) / 0.9, 0, 1)
mesh += (rim_light * (1 - hole_mask))[..., None] * np.array([30, 32, 31])
draw_tile(MESH, mesh)

# Stencil plate: bone enamel with engraved lettering. The plate is a wide, thin
# strip, so only the top BAND rows of the tile carry print at native pixel
# scale; the plate's UV rectangle maps exactly those rows, which keeps the
# letters from being stretched across the whole tile.
STENCIL_BAND = 10
plate = _mix((186, 180, 156), (214, 208, 184), _fbm(TILE, TILE, 10, 10, 5903, 3))
plate += ((_fbm(TILE, TILE, 40, 40, 5911, 2) - 0.5) * 6.0)[..., None]
plate *= (1.0 - 0.16 * (1.0 - VIGNETTE))[..., None]
draw_tile(STENCIL, plate)
stencil_image = Image.fromarray(np.clip(atlas[64:128, 192:256], 0, 255).astype(np.uint8), mode="RGB")
stencil_draw = ImageDraw.Draw(stencil_image)
plate_font = _font(9)
code_font = _font(7, bold=False)
# engraved relief: a light cut below each dark letter
stencil_draw.text((3, 1), "ПИСКЛЯ", font=plate_font, fill=(226, 222, 200))
stencil_draw.text((3, 0), "ПИСКЛЯ", font=plate_font, fill=(36, 38, 32))
stencil_draw.text((45, 2), "П-01", font=code_font, fill=(230, 226, 204))
stencil_draw.text((45, 1), "П-01", font=code_font, fill=(52, 54, 46))
stencil_draw.line((0, STENCIL_BAND, 63, STENCIL_BAND), fill=(150, 146, 126), width=1)
# the front face samples the tile right-to-left, so the print is flipped here
stencil_image = stencil_image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
atlas[64:128, 192:256] = np.asarray(stencil_image, dtype=np.float64)
# Only the top band of this tile is printable; everything below stays enamel.
atlas[64 + STENCIL_BAND:128, 192:256] = np.clip(plate[STENCIL_BAND:], 0, 255)

# Gasket: near-black rubber with a soft sheen.
gasket = _mix((14, 15, 15), (34, 36, 35), np.clip(0.4 + 0.5 * (coarse - 0.5), 0, 1))
draw_tile(GASKET, _soften(gasket, 0.6))

# Slotted screw head: raised dome, cross slot, bright rim.
screw = np.zeros((TILE, TILE, 3), dtype=np.float64)
screw[:, :] = (58, 62, 64)
sr = np.hypot(XX - 31.5, YY - 31.5) / 31.5
dome = np.clip(1.0 - sr, 0, 1) ** 0.55
screw = _mix((66, 70, 72), (162, 168, 171), dome)
slot = (np.abs(YY - 31.5) < 2.4) | (np.abs(XX - 31.5) < 2.4)
screw[slot] = (34, 37, 38)
screw[slot & (np.abs(XX - 31.5) < 1.2) & (np.abs(YY - 31.5) < 1.2)] = (86, 90, 92)
screw += ((_fbm(TILE, TILE, 28, 28, 6101, 2) - 0.5) * 8.0)[..., None]
draw_tile(SCREW, _soften(screw, 0.35))

# Hazard stripes, angled and chipped.
hazard = np.zeros((TILE, TILE, 3), dtype=np.float64)
hazard[:, :] = (196, 166, 44)
stripe = ((XX + YY) % 22) < 11
hazard[stripe] = (34, 34, 32)
hazard += ((_fbm(TILE, TILE, 20, 20, 6203, 3) - 0.5) * 12.0)[..., None]
hazard = _mix(hazard, (120, 108, 78), _ramp(0.70, 0.86, _fbm(TILE, TILE, 6, 6, 6211, 3)) * 0.6)
draw_tile(HAZARD, hazard)

# Knurled ring: fine vertical flutes on steel.
flute = 0.5 + 0.5 * np.cos(XX / TILE * np.pi * 26.0)
knurl = _mix((84, 88, 90), (172, 178, 180), np.clip(0.34 + 0.5 * flute + 0.18 * (broad - 0.5), 0, 1))
draw_tile(KNURL, _soften(knurl, 0.3))

# Ribbed rubber boot: horizontal ribs.
rib = 0.5 + 0.5 * np.cos(YY / TILE * np.pi * 12.0)
boot = _mix((20, 22, 21), (56, 59, 57), np.clip(0.28 + 0.55 * rib + 0.16 * (grain - 0.5), 0, 1))
draw_tile(BOOT, _soften(boot, 0.4))

# Printed technical sticker: aged paper with service text.
sticker = _mix((196, 190, 168), (222, 216, 196), _fbm(TILE, TILE, 8, 8, 6301, 3))
sticker += ((_fbm(TILE, TILE, 34, 34, 6311, 2) - 0.5) * 8.0)[..., None]
draw_tile(LABEL, sticker)
label_image = Image.fromarray(np.clip(atlas[192:256, 192:256], 0, 255).astype(np.uint8), mode="RGB")
label_draw = ImageDraw.Draw(label_image)
# everything stays inside SUB[LABEL] (x 2..62, y 2..42), or the face crops it
label_draw.rectangle((3, 3, 61, 41), outline=(58, 60, 52), width=1)
label_draw.text((5, 4), "ИНВ. № 447-П", font=_font(7), fill=(48, 50, 44))
label_draw.text((5, 13), "ПИТАНИЕ 9 В", font=_font(7, bold=False), fill=(60, 62, 54))
label_draw.text((5, 22), "НЕ ВСКРЫВАТЬ", font=_font(7, bold=False), fill=(96, 46, 38))
label_draw.text((5, 31), "32 м · ±1%", font=_font(7, bold=False), fill=(60, 62, 54))
label_draw.line((5, 39, 59, 39), fill=(120, 118, 104), width=1)
# the rear face samples the tile right-to-left, so the print is mirrored here
label_image = label_image.transpose(Image.Transpose.FLIP_LEFT_RIGHT)
atlas[192:256, 192:256] = np.asarray(label_image.filter(ImageFilter.GaussianBlur(0.4)), dtype=np.float64)

atlas = np.clip(atlas, 0, 255)

# --------------------------------------------------------------------------
# geometry
# --------------------------------------------------------------------------

elements: list[dict] = []

# Sub-rectangles of a tile, in 16-unit model space, so text keeps its aspect.
SUB = {
    STENCIL: (0.0, 0.0, 4.0, STENCIL_BAND / TILE * 4.0),
    LABEL: (0.15, 0.15, 3.85, 2.60),
}
DEFAULT_SUB = (0.125, 0.125, 3.875, 3.875)


def uv(slot, face=None, sub=None):
    u0, v0, u1, v1 = sub or SUB.get(slot, DEFAULT_SUB)
    col = slot % GRID
    row = slot // GRID
    return [round(col * 4 + u0, 3), round(row * 4 + v0, 3),
            round(col * 4 + u1, 3), round(row * 4 + v1, 3)]


def part(name, a, b, slot, faces=None, shade=True):
    """One cuboid; `faces` maps a face name to a material slot override."""
    faces = faces or {}
    model_faces = {}
    for face in ("north", "south", "east", "west", "up", "down"):
        entry = {"uv": uv(faces.get(face, slot)), "texture": "#atlas"}
        if not shade:
            entry["shade"] = False
        model_faces[face] = entry
    box = {"name": name, "from": [round(v, 3) for v in a], "to": [round(v, 3) for v in b],
           "faces": model_faces}
    if not shade:
        box["shade"] = False
    elements.append(box)
    return box


def mirrored(name, a, b, slot, **kwargs):
    """Two parts mirrored across the model's x centre (x=8)."""
    part(name, a, b, slot, **kwargs)
    part(name, (16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]), slot, **kwargs)


def drum(name, cx, cz, width, depth, y0, y1, slot):
    """Octagonal cylinder from two crossed cuboids (vanilla boxes cannot rotate)."""
    wx, wz = width * .5, depth * .5
    box_x = (cx - wx, y0, cz - wz * .70)
    box_x_to = (cx + wx, y1, cz + wz * .70)
    box_z = (cx - wx * .70, y0, cz - wz)
    box_z_to = (cx + wx * .70, y1, cz + wz)
    part(name + " body", box_x, box_x_to, slot)
    part(name + " cross", box_z, box_z_to, slot)


CX = 8.0
FRONT = 9.00        # front face plane of the housing
BACK = 6.00         # rear face plane
LEFT, RIGHT = 4.85, 11.15
BOTTOM, TOP = 2.25, 12.20

# --- housing -------------------------------------------------------------
part("Cast housing", (LEFT + .30, BOTTOM + .30, BACK + .30), (RIGHT - .30, TOP - .30, FRONT - .30), OLIVE)
# stepped chamfer: two thin rails per edge read as a rounded cast corner
part("Front lower chamfer", (LEFT + .30, BOTTOM, FRONT - .30), (RIGHT - .30, BOTTOM + .30, FRONT), OLIVE)
part("Front upper chamfer", (LEFT + .30, TOP - .30, FRONT - .30), (RIGHT - .30, TOP, FRONT), OLIVE)
part("Chamfer left front", (LEFT, BOTTOM + .30, FRONT - .30), (LEFT + .30, TOP - .30, FRONT), OLIVE)
part("Chamfer right front", (RIGHT - .30, BOTTOM + .30, FRONT - .30), (RIGHT, TOP - .30, FRONT), OLIVE)
part("Front bevel lip", (LEFT - .04, BOTTOM + .16, FRONT), (RIGHT + .04, TOP - .16, FRONT + .045), WORN)
mirrored("Front corner rail", (LEFT - .04, BOTTOM + .16, FRONT - 1.0), (LEFT + .20, TOP - .16, FRONT), WORN)
# back plate and its worn edge
part("Rear service cover", (LEFT + .35, BOTTOM + .55, BACK - .12), (RIGHT - .35, TOP - .45, BACK + .10), OLIVE_DARK)
part("Rear cover seam", (LEFT + .35, BOTTOM + .55, BACK - .14), (RIGHT - .35, BOTTOM + .70, BACK - .10), GASKET)
mirrored("Rear corner rail", (LEFT - .04, BOTTOM + .16, BACK - 1.0), (LEFT + .20, TOP - .16, BACK), WORN)

# --- front panel assembly ------------------------------------------------
part("Front gasket", (LEFT + .18, BOTTOM + .18, FRONT), (RIGHT - .18, TOP - .18, FRONT + .07), GASKET)
part("Face plate", (LEFT + .30, BOTTOM + .30, FRONT + .07), (RIGHT - .30, TOP - .30, FRONT + .19), OLIVE)
part("Face plate inner shadow", (LEFT + .30, BOTTOM + .30, FRONT + .05), (RIGHT - .30, BOTTOM + .42, FRONT + .07), GASKET)

# speaker: recessed mesh behind a steel lip, with screws and a centre brace
part("Speaker steel surround", (LEFT + .78, 4.50, FRONT + .19), (RIGHT - .78, 8.14, FRONT + .245), STEEL)
part("Speaker recess shadow", (LEFT + .90, 4.62, FRONT + .245), (RIGHT - .90, 8.02, FRONT + .262), GASKET)
part("Speaker grille mesh", (LEFT + .96, 4.68, FRONT + .262), (RIGHT - .96, 7.96, FRONT + .30), MESH)
part("Speaker center brace", (CX - .07, 4.68, FRONT + .30), (CX + .07, 7.96, FRONT + .345), STEEL)
for gx in (LEFT + .86, RIGHT - 1.08):
    for gy in (4.60, 7.70):
        part("Grille screw", (gx, gy, FRONT + .245), (gx + .22, gy + .22, FRONT + .285), SCREW)
part("Panel seam", (LEFT + .30, 4.44, FRONT + .19), (RIGHT - .30, 4.50, FRONT + .205), GASKET)

# stencilled name plate: plate size sets the stencil band so letters stay square
part("Name plate brass frame", (LEFT + .45, 3.16, FRONT + .19), (RIGHT - .45, 4.26, FRONT + .235), BRASS)
part("Name plate recess", (LEFT + .55, 3.25, FRONT + .235), (RIGHT - .55, 4.17, FRONT + .245), GASKET)
part("Name plate stencil", (LEFT + .55, 3.25, FRONT + .245), (RIGHT - .55, 4.17, FRONT + .26), STENCIL)
for nx in (LEFT + .50, RIGHT - .72):
    part("Name plate rivet", (nx, 3.21, FRONT + .235), (nx + .16, 3.37, FRONT + .27), SCREW)

# lamp: rubber seal, brass bezel, shallow amber lens, protective cage
part("Lamp socket seal", (6.72, 9.02, FRONT + .19), (9.28, 11.58, FRONT + .30), RUBBER)
part("Lamp brass bezel", (6.86, 9.16, FRONT + .30), (9.14, 11.44, FRONT + .40), BRASS)
part("Lamp bezel inner lip", (7.02, 9.32, FRONT + .40), (8.98, 11.28, FRONT + .44), STEEL)
part("Lamp lens shoulder", (7.06, 9.36, FRONT + .44), (8.94, 11.24, FRONT + .58), LENS, shade=False)
part("Lamp lens", (7.22, 9.58, FRONT + .58), (8.78, 11.02, FRONT + .72), LENS, shade=False)
for gy in (9.40, 10.28, 11.16):
    part("Lamp guard", (7.02, gy, FRONT + .70), (8.98, gy + .12, FRONT + .76), STEEL)

# caution stripe and an LED window with two indicator lamps
part("Caution stripe", (6.55, 8.46, FRONT + .19), (9.45, 8.80, FRONT + .215), HAZARD)
part("LED window", (5.48, 2.58, FRONT + .19), (6.36, 2.96, FRONT + .215), GASKET)
part("Power LED", (5.56, 2.66, FRONT + .215), (5.86, 2.88, FRONT + .226), LENS, shade=False)
part("Charge LED", (5.96, 2.66, FRONT + .215), (6.26, 2.88, FRONT + .226), STENCIL)

# fasteners
for x in (LEFT + .52, RIGHT - .82):
    for y in (BOTTOM + .42, TOP - .86):
        part("Recessed fastener", (x - .16, y - .16, FRONT + .19), (x + .16, y + .16, FRONT + .30), GASKET)
        part("Screw head", (x - .14, y - .14, FRONT + .25), (x + .14, y + .14, FRONT + .325), SCREW)
# corner rivets on the shoulder rails
for x in (LEFT + .10, RIGHT - .45):
    for y in (BOTTOM + .55, TOP - .85):
        part("Rail rivet", (x, y, FRONT + .06), (x + .18, y + .18, FRONT + .14), SCREW)

# --- side grips ----------------------------------------------------------
mirrored("Rubber bottom bumper", (LEFT - .12, BOTTOM - .10, BACK + .25), (LEFT + .28, BOTTOM + .95, FRONT - .10), RUBBER)
mirrored("Rubber top bumper", (LEFT - .12, TOP - .95, BACK + .25), (LEFT + .28, TOP + .10, FRONT - .10), RUBBER)
for index in range(5):
    y = BOTTOM + 1.35 + index * 1.05
    mirrored("Grip rib", (LEFT - .10, y, BACK + .60), (LEFT + .26, y + .42, FRONT - .55), BOOT)

# thumb wheel on the left side, power slide on the right
part("Thumb recess", (LEFT - .05, 6.28, BACK + 1.05), (LEFT + .04, 8.02, FRONT - 1.05), GASKET)
part("Thumb wheel", (LEFT - .26, 6.52, BACK + 1.22), (LEFT - .05, 7.78, FRONT - 1.22), KNURL)
part("Thumb wheel hub", (LEFT - .30, 6.95, BACK + 1.92), (LEFT - .26, 7.36, FRONT - 1.92), STEEL)
part("Power slide plate", (RIGHT - .06, 6.55, BACK + .95), (RIGHT + .10, 8.12, FRONT - .95), GASKET)
part("Power slide knob", (RIGHT + .10, 7.30, BACK + 1.20), (RIGHT + .26, 7.95, FRONT - 1.35), RUBBER)
part("Slide notch", (RIGHT + .08, 6.62, BACK + 1.35), (RIGHT + .12, 7.22, FRONT - 1.50), STEEL)

# --- top deck: knob and antenna -----------------------------------------
part("Top deck bevel", (LEFT + .20, TOP, BACK + .25), (RIGHT - .20, TOP + .32, FRONT - .25), OLIVE)
part("Top deck plate", (LEFT + .38, TOP + .32, BACK + .40), (RIGHT - .38, TOP + .44, FRONT - .40), STEEL)
part("Top deck inset", (LEFT + .54, TOP + .44, BACK + .56), (RIGHT - .54, TOP + .50, FRONT - .56), OLIVE_DARK)
part("Deck gasket", (LEFT + .38, TOP + .32, BACK + .40), (RIGHT - .38, TOP + .36, BACK + .46), GASKET)

drum("Knob mount", 6.30, 7.50, 1.94, 1.94, TOP + .46, TOP + .57, STEEL)
drum("Knob skirt", 6.30, 7.50, 1.62, 1.62, TOP + .57, TOP + .70, OLIVE)
drum("Knob body", 6.30, 7.50, 1.44, 1.44, TOP + .70, TOP + .98, OLIVE)
drum("Knob knurl", 6.30, 7.50, 1.44, 1.44, TOP + .98, TOP + 1.24, KNURL)
drum("Knob shoulder", 6.30, 7.50, 1.26, 1.26, TOP + 1.24, TOP + 1.31, OLIVE)
drum("Knob cap", 6.30, 7.50, 1.02, 1.02, TOP + 1.31, TOP + 1.35, STEEL)
part("Tuning pointer", (6.22, TOP + 1.24, 8.04), (6.40, TOP + 1.28, 8.20), STENCIL)
for index in range(9):
    x = 5.58 + index * .19
    part("Dial tick", (x, TOP + .47, 8.34), (x + .06, TOP + .50, 8.50), STENCIL)

part("Antenna rubber boot", (8.98, TOP + .46, 6.88), (10.22, TOP + .86, 8.12), BOOT)
part("Antenna boot rib", (9.08, TOP + .70, 6.98), (10.12, TOP + .76, 8.02), RUBBER)
part("Antenna brass collar", (9.16, TOP + .86, 7.06), (10.04, TOP + 1.06, 7.94), BRASS)
part("Antenna section one", (9.30, TOP + 1.06, 7.20), (9.90, TOP + 2.06, 7.80), ALU)
part("Antenna ferrule one", (9.26, TOP + 2.02, 7.16), (9.94, TOP + 2.18, 7.84), BRASS)
part("Antenna section two", (9.38, TOP + 2.18, 7.28), (9.82, TOP + 3.00, 7.72), STEEL)
part("Antenna ferrule two", (9.34, TOP + 2.96, 7.24), (9.86, TOP + 3.08, 7.76), BRASS)
part("Antenna section three", (9.48, TOP + 3.08, 7.38), (9.72, TOP + 3.66, 7.62), STEEL)
part("Antenna tip", (9.54, TOP + 3.66, 7.44), (9.66, TOP + 3.84, 7.56), RUBBER)

# --- rear fittings -------------------------------------------------------
part("Belt clip mount", (7.10, 10.40, BACK - .48), (8.90, 11.20, BACK - .14), STEEL)
part("Belt clip mount rib", (7.30, 10.66, BACK - .52), (8.70, 10.94, BACK - .46), GASKET)
part("Belt clip spring", (7.48, 5.30, BACK - .62), (8.52, 10.40, BACK - .40), STEEL)
part("Belt clip return", (7.48, 5.06, BACK - .40), (8.52, 5.44, BACK - .12), STEEL)
part("Belt clip rivet", (7.92, 10.62, BACK - .55), (8.08, 10.78, BACK - .46), SCREW)

part("Battery hatch", (LEFT + .55, BOTTOM + .55, BACK - .18), (RIGHT - .55, 6.15, BACK - .02), OLIVE_DARK)
part("Battery hatch gasket", (LEFT + .55, BOTTOM + .55, BACK - .20), (RIGHT - .55, BOTTOM + .70, BACK - .18), GASKET)
part("Battery latch plate", (7.10, BOTTOM - .10, BACK - .30), (8.90, BOTTOM + .42, BACK - .05), STEEL)
part("Battery latch grip", (7.30, BOTTOM - .10, BACK - .48), (8.70, BOTTOM + .10, BACK - .30), MESH)
for x in (5.05, 10.55):
    part("Hatch screw", (x - .13, 5.35, BACK - .22), (x + .13, 5.61, BACK - .14), SCREW)

part("Service sticker", (5.45, 6.30, BACK - .16), (7.45, 7.65, BACK - .14), LABEL)
for index in range(3):
    y = 8.25 + index * .30
    part("Vent slot", (9.30, y, BACK - .16), (10.62, y + .12, BACK - .12), GASKET)

# --- bottom --------------------------------------------------------------
part("Bottom plate", (LEFT + .10, BOTTOM - .14, BACK + .20), (RIGHT - .10, BOTTOM + .10, FRONT - .20), RUBBER)
for x in (5.05, 9.55):
    part("Rubber foot", (x, BOTTOM - .26, BACK + .55), (x + 1.40, BOTTOM - .12, FRONT - .65), RUBBER)

# --------------------------------------------------------------------------
# display transforms (unchanged so the hand pose and GUI icon keep working)
# --------------------------------------------------------------------------

display = {
    "gui": {"rotation": [12, -22, 0], "translation": [0, -0.4, 0], "scale": [1.02, 1.02, 1.02]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.5, 0.5, 0.5]},
    "fixed": {"rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [0.8, 0.8, 0.8]},
    "firstperson_righthand": {"rotation": [0, -20, -5], "translation": [0, 2, 0], "scale": [0.72, 0.72, 0.72]},
    "firstperson_lefthand": {"rotation": [0, 20, 5], "translation": [0, 2, 0], "scale": [0.72, 0.72, 0.72]},
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 1, 0], "scale": [0.6, 0.6, 0.6]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 1, 0], "scale": [0.6, 0.6, 0.6]},
}

body = {
    "parent": "minecraft:block/block",
    "credit": "Project Y: Pisklya field detector; generate_model.py",
    "textures": {"atlas": "examplemod:item/detector_pisklya",
                 "particle": "examplemod:item/detector_pisklya"},
    "elements": elements,
    "display": display,
}

selector = {
    "parent": "examplemod:item/detector_pisklya_body",
    "overrides": [{"predicate": {"examplemod:detector_contact": 1},
                   "model": "examplemod:item/detector_pisklya_contact"}],
}

# Contact variant: only the amber lens faces emit, so the lamp glows in the dark.
lit_elements = json.loads(json.dumps(elements))
for element in lit_elements:
    if not element["name"].startswith("Lamp lens"):
        continue
    element.pop("shade", None)
    for face in element["faces"].values():
        face["uv"] = uv(LENS)
        face["shade"] = False
        face["forge_data"] = {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}
contact = {"parent": "examplemod:item/detector_pisklya_body", "elements": lit_elements}

TEXTURES.mkdir(parents=True, exist_ok=True)
MODELS.mkdir(parents=True, exist_ok=True)
Image.fromarray(np.clip(atlas, 0, 255).astype(np.uint8), mode="RGB").save(TEXTURES / "detector_pisklya.png")
for name, model in (("detector_pisklya_body", body), ("detector_pisklya_contact", contact),
                    ("detector_otklik", selector)):
    (MODELS / f"{name}.json").write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n",
                                         encoding="utf-8")

print(f"Pisklya: {len(elements)} parts, {SIZE}x{SIZE} atlas, unlit/contact models generated.")
