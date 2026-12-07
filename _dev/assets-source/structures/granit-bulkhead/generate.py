"""Author and export the Granit pressure hatch (Python + Pillow)."""

import json
import random
from collections import defaultdict
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter


HERE = Path(__file__).resolve().parent
ASSETS = HERE.parents[3] / "mods/05-project-y-content/src/main/resources/assets/examplemod"
NAME = "granit_bulkhead"
TILE = 64
COLS, ROWS = 7, 5
WIDTH, HEIGHT = COLS * TILE, ROWS * TILE

# Front elevation in pixels. The hatch has a broad, flattened bottom sill.
FRAME = [(65, 81), (124, 22), (324, 22), (383, 81), (383, 246),
         (320, 309), (128, 309), (65, 246)]
SEAL = [(79, 86), (130, 35), (318, 35), (369, 86), (369, 241),
        (315, 295), (133, 295), (79, 241)]
PLATE = [(90, 90), (134, 46), (314, 46), (358, 90), (358, 236),
         (310, 284), (138, 284), (90, 236)]
PANEL = [(105, 96), (142, 59), (306, 59), (343, 96), (343, 228),
         (302, 269), (146, 269), (105, 228)]
RIBS = [(104, 118, 161, 133), (287, 118, 344, 133),
        (104, 208, 161, 223), (287, 208, 344, 223)]
HARDWARE = [(64, 110, 121, 143), (64, 198, 121, 231), (327, 149, 390, 177)]
LAMPS = [(70, 24, 112, 44), (336, 24, 378, 44)]
LENSES = [(a + 5, b + 5, c - 5, d - 6) for a, b, c, d in LAMPS]
SILL = (137, 288, 311, 318)

LETTERS = {
    "Г": ("11111", "10000", "10000", "10000", "10000", "10000", "10000"),
    "Р": ("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
    "А": ("01110", "10001", "10001", "11111", "10001", "10001", "10001"),
    "Н": ("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
    "И": ("10001", "10001", "10011", "10101", "11001", "10001", "10001"),
    "Т": ("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
    "0": ("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
    "1": ("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
    "-": ("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
}


def rect(draw, bounds, **style):
    left, top, right, bottom = bounds
    draw.rectangle((left, top, right - 1, bottom - 1), **style)


def stencil(draw, text, x, y, size, color):
    for char in text:
        for row, line in enumerate(LETTERS[char]):
            for col, bit in enumerate(line):
                if bit == "1":
                    px, py = x + col * size, y + row * size
                    rect(draw, (px, py, px + size, py + size), fill=color)
        x += 6 * size


def bolt(draw, x, y, radius=4):
    draw.ellipse((x - radius, y - radius, x + radius, y + radius), fill=(37, 43, 47))
    draw.ellipse((x - radius, y - radius, x + radius - 1, y + radius - 2),
                 fill=(183, 192, 194), outline=(83, 93, 100))
    draw.line((x - 1, y + 1, x + 1, y - 1), fill=(62, 72, 77))


def wheel():
    mask = Image.new("L", (WIDTH, HEIGHT))
    draw = ImageDraw.Draw(mask)
    draw.ellipse((186, 131, 261, 206), fill=255)
    draw.ellipse((195, 140, 252, 197), fill=0)
    for end in ((224, 135), (255, 188), (193, 188)):
        draw.line(((224, 169), end), width=7, fill=255)
    draw.ellipse((214, 159, 234, 179), fill=255)
    return mask


def brushed(draw, polygon, top, bottom):
    """Bevel light on the top and weathering towards the foot of the hatch."""
    draw.polygon(polygon, fill=top)
    ridge = [polygon[0], polygon[1], polygon[2], polygon[3]]
    trough = [polygon[3], *polygon[4:], polygon[0]]
    draw.line(ridge, fill=tuple(min(c + 36, 255) for c in top), width=3)
    draw.line(trough, fill=bottom, width=3)


def paint(wheel_mask):
    rng = random.Random(1729)
    face = Image.new("RGB", (WIDTH, HEIGHT), (59, 62, 66))
    draw = ImageDraw.Draw(face)
    for x in (35, WIDTH - 36):
        draw.line((x, 17, x, 307), fill=(40, 46, 50), width=3)
        draw.line((x - 2, 17, x - 2, 307), fill=(90, 99, 104))
        for y in (34, 84, 158, 234, 292):
            bolt(draw, x, y, 3)
    brushed(draw, FRAME, (124, 137, 147), (72, 85, 95))
    draw.polygon(SEAL, fill=(24, 33, 38))
    draw.line(SEAL + [SEAL[0]], fill=(195, 200, 192), width=2)
    brushed(draw, PLATE, (149, 160, 170), (73, 89, 101))
    brushed(draw, PANEL, (89, 112, 128), (57, 72, 82))
    draw.line(PANEL[:4], fill=(67, 86, 99), width=2)
    draw.line(PANEL[3:] + [PANEL[0]], fill=(133, 151, 161), width=2)
    for x, y in ((69, 100), (69, 158), (69, 239), (379, 100), (379, 204),
                 (136, 28), (224, 28), (312, 28), (142, 302), (306, 302)):
        bolt(draw, x, y, 3)

    for bounds in RIBS + HARDWARE + [SILL]:
        a, b, c, d = bounds
        rect(draw, bounds, fill=(113, 133, 145), outline=(56, 70, 78), width=2)
        draw.line((a + 2, b + 2, c - 3, b + 2), fill=(182, 192, 196), width=2)
        draw.line((a + 2, d - 3, c - 3, d - 3), fill=(77, 94, 107), width=2)
    for left, top, right, bottom in HARDWARE:
        axis = left + 17 if left < 200 else right - 19
        rect(draw, (axis - 7, top + 2, axis + 7, bottom - 1), fill=(61, 77, 87))
        rect(draw, (axis - 3, top + 2, axis + 3, bottom - 1), fill=(162, 176, 186))
        bolt(draw, left + 6, (top + bottom) // 2)
        bolt(draw, right - 7, (top + bottom) // 2)

    for y in range(298, 313):
        for x in range(151, 297):
            stripe = (x + y) % 40 < 22
            draw.point((x, y), fill=(202, 169, 83) if stripe else (38, 44, 46))
    stencil(draw, "ГРАНИТ", 172, 76, 3, (213, 218, 211))
    stencil(draw, "Г-01", 189, 233, 3, (202, 210, 206))

    draw.ellipse((179, 124, 268, 213), fill=(53, 67, 76), outline=(44, 58, 65), width=3)
    draw.arc((180, 125, 267, 212), 197, 335, fill=(160, 174, 181), width=2)
    hub = Image.new("RGB", face.size, (170, 78, 52))
    highlight = ImageDraw.Draw(hub)
    highlight.arc((186, 131, 261, 206), 174, 341, fill=(230, 145, 97), width=3)
    highlight.arc((186, 131, 261, 206), 0, 174, fill=(108, 45, 34), width=3)
    face.paste(hub, mask=wheel_mask)
    bolt(draw, 224, 169)

    for frame, lens in zip(LAMPS, LENSES):
        rect(draw, frame, fill=(75, 88, 91), outline=(39, 48, 53), width=2)
        a, b, c, d = lens
        draw.line((a - 1, b - 2, c, b - 2), fill=(160, 168, 166), width=2)
        rect(draw, lens, fill=(255, 225, 153))
        draw.line((a + 2, b + 1, c - 3, b + 1), fill=(255, 250, 209), width=2)
        draw.line((a + 1, d - 2, c - 2, d - 2), fill=(219, 164, 76))

    mottling = Image.new("L", (32, 23))
    mottling.putdata([rng.randrange(0, 38) for _ in range(32 * 23)])
    mottling = mottling.resize(face.size, Image.Resampling.BICUBIC).filter(ImageFilter.GaussianBlur(3))
    grain = Image.new("L", face.size)
    grain.putdata([rng.randrange(-5, 6) + p for p in mottling.tobytes()])
    return ImageChops.add(face, Image.merge("RGB", (grain, grain, grain)), offset=-18)


def mask_rows(mask):
    pixels = mask.load()
    for y in range(HEIGHT):
        start = None
        for x in range(WIDTH):
            if pixels[x, y]:
                if start is None:
                    start = x
            elif start is not None:
                yield start, y, x, y + 1
                start = None
        if start is not None:
            yield start, y, WIDTH, y + 1


def silhouette(outer, inner=None):
    mask = Image.new("L", (WIDTH, HEIGHT))
    draw = ImageDraw.Draw(mask)
    draw.polygon(outer, fill=255)
    if inner:
        draw.polygon(inner, fill=0)
    return list(mask_rows(mask))


def ellipse(bounds):
    mask = Image.new("L", (WIDTH, HEIGHT))
    ImageDraw.Draw(mask).ellipse(bounds, fill=255)
    return list(mask_rows(mask))


def subtract(a, b):
    """Keep only elevation pixels of a where its underlying layer b is absent."""
    def mask(rectangles):
        img = Image.new("L", (WIDTH, HEIGHT))
        draw = ImageDraw.Draw(img)
        for rectangle in rectangles:
            rect(draw, rectangle, fill=255)
        return img

    return list(mask_rows(ImageChops.subtract(mask(a), mask(b))))


def section(rectangles, x0, y0):
    """Clip box strips to a tile and merge vertical runs with matching sides."""
    columns = defaultdict(list)
    for left, top, right, bottom in rectangles:
        left, right = max(x0, left), min(x0 + TILE, right)
        top, bottom = max(y0, top), min(y0 + TILE, bottom)
        if left >= right or top >= bottom:
            continue
        spans = columns[left, right]
        if spans and spans[-1][1] == top:
            spans[-1] = spans[-1][0], bottom
        else:
            spans.append((top, bottom))
    for (left, right), spans in columns.items():
        for top, bottom in spans:
            yield left, top, right, bottom


def ledges(rows):
    """Return just the visible horizontal ledges of adjacent strips."""
    tops, bottoms = defaultdict(list), defaultdict(list)
    for left, top, right, bottom in rows:
        tops[top].append((left, right))
        bottoms[bottom].append((left, right))
    for side, strips, neighbors in (("up", tops, bottoms), ("down", bottoms, tops)):
        for y, spans in strips.items():
            adjacent = sorted(neighbors.get(y, ()))
            for left, right in spans:
                for start, end in adjacent:
                    if end <= left or start >= right:
                        continue
                    if left < start:
                        yield side, (left, y, start, y)
                    left = max(left, end)
                if left < right:
                    yield side, (left, y, right, y)


def element(bounds, origin, back, front, surface):
    left, top, right, bottom = bounds
    x0, y0 = origin
    l, t, r, b = ((left - x0) / 4, (top - y0) / 4, (right - x0) / 4, (bottom - y0) / 4)
    edge = {"texture": "#edge"}
    if surface == "south":
        faces = {"south": {"uv": [l, t, r, b], "texture": "#front"}}
    elif surface == "body":
        faces = {}
        if l > 0 or left == 0:
            faces["west"] = edge
        if r < 16 or right == WIDTH:
            faces["east"] = edge
        if back == 1:
            faces["north"] = edge
    else:
        faces = {surface: edge}
    if not faces:
        return None
    return {"from": [l, 16 - b, back], "to": [r, 16 - t, front], "faces": faces}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8")


def export():
    wheel_mask = wheel()
    painted = paint(wheel_mask)
    painted.save(HERE / "front-elevation.png")
    models = ASSETS / "models/block" / NAME
    textures = ASSETS / "textures/block" / NAME
    textures.mkdir(parents=True, exist_ok=True)
    painted.crop((48, 164, 64, 180)).save(textures / "edge.png")
    frame = silhouette(FRAME, SEAL)
    hatch = silhouette(PLATE)
    ring = ellipse((179, 124, 268, 213))
    wheel_rows = list(mask_rows(wheel_mask))
    base = [(0, 0, WIDTH, HEIGHT)]
    layers = [
        (subtract(base, frame + hatch + HARDWARE + LAMPS + [SILL]), base, 1, 3),
        (subtract(frame, HARDWARE + LAMPS + [SILL]), frame, 3, 8),
        (subtract(hatch, RIBS + HARDWARE + ring), hatch, 3, 6),
        (RIBS, RIBS, 6, 9),
        (HARDWARE, HARDWARE, 6, 12),
        (subtract(ring, wheel_rows), ring, 6, 9),
        (wheel_rows, wheel_rows, 10, 14),
        ([SILL], [SILL], 3, 11),
        (subtract(LAMPS, LENSES), LAMPS, 3, 11),
        (LENSES, LENSES, 3, 9),
    ]
    caps = [list(ledges(solid)) for _, solid, _, _ in layers]
    variants = {}
    for row in range(ROWS):
        for col in range(COLS):
            index = (ROWS - 1 - row) * COLS + col
            section_id = f"panel_{index:02d}"
            x0, y0 = col * TILE, row * TILE
            painted.crop((x0, y0, x0 + TILE, y0 + TILE)).save(textures / f"{section_id}.png")
            elements = []
            for (face, solid, back, front), ledge_list in zip(layers, caps):
                elements.extend(element(bounds, (x0, y0), back, front, "south")
                                for bounds in section(face, x0, y0))
                elements.extend(piece for bounds in section(solid, x0, y0)
                                if (piece := element(bounds, (x0, y0), back, front, "body")))
                for side, (left, y, right, _) in ledge_list:
                    solid_y = y if side == "up" else y - 1
                    l, r = max(x0, left), min(x0 + TILE, right)
                    if y0 <= solid_y < y0 + TILE and l < r:
                        elements.append(element((l, y, r, y), (x0, y0), back, front, side))
            texture = f"examplemod:block/{NAME}"
            write_json(models / f"{section_id}.json", {
                "ambientocclusion": False,
                "textures": {"front": f"{texture}/{section_id}", "edge": f"{texture}/edge", "particle": "#edge"},
                "elements": elements,
            })
            variants[f"panel={index}"] = {"model": f"{texture}/{section_id}"}
    write_json(ASSETS / "blockstates" / f"{NAME}.json", {"variants": variants})


if __name__ == "__main__":
    export()
