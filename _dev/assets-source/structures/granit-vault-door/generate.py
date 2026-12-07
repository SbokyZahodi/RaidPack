"""Author and export the Granit special-storage door (Python + Pillow).

The door is a 3x4 leaf in the wall plane x=-5496, z=2127..2129, y=73..76.
Panel index = (y - 73) * 3 + (z - 2127). The front face points east (+x),
so the elevation is sliced with the high-z column on the left (uv=0).

The leaf is cold riveted steel with a recessed card reader and no lettering:
access is a one-shot key card read by the panel, not a wax seal.
"""

import json
import random
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parents[3] / "mods/05-project-y-content/src/main/resources/assets/examplemod"
NAME = "granit_vault_door"
TILE = 64
COLS, ROWS = 3, 4
WIDTH, HEIGHT = COLS * TILE, ROWS * TILE

FRAME = 8
CARD_READER = (132, 132, 34, 44)


def rect(draw, bounds, **style):
    left, top, right, bottom = bounds
    draw.rectangle((left, top, right - 1, bottom - 1), **style)


def bolt(draw, x, y, radius=3):
    # Drop shadow gives the rivet head a raised, die-forged silhouette.
    draw.ellipse((x - radius + 1, y - radius + 1, x + radius + 2, y + radius + 2),
                 fill=(22, 26, 29))
    draw.ellipse((x - radius, y - radius, x + radius, y + radius), fill=(34, 39, 42))
    draw.ellipse((x - radius, y - radius, x + radius - 1, y + radius - 2),
                 fill=(196, 205, 207), outline=(70, 79, 84))
    draw.line((x - 2, y + 2, x + 1, y - 1), fill=(48, 57, 61))


def card_reader(draw, x, y, width, height):
    """Recessed steel card reader with a thin horizontal swipe slot."""
    rect(draw, (x - 3, y - 3, x + width + 3, y + height + 3),
         fill=(33, 38, 42), outline=(19, 23, 26), width=2)
    rect(draw, (x, y, x + width, y + height),
         fill=(93, 102, 107), outline=(55, 63, 67), width=1)
    draw.line((x + 2, y + 1, x + width - 3, y + 1), fill=(170, 180, 183))
    draw.line((x + 2, y + height - 2, x + width - 3, y + height - 2), fill=(50, 57, 61))
    draw.line((x + 1, y + 3, x + 1, y + height - 4), fill=(142, 152, 156))
    # Swipe slot: dark recess with a lit upper lip.
    slot_top, slot_bottom = y + 18, y + 27
    rect(draw, (x + 4, slot_top, x + width - 4, slot_bottom),
         fill=(18, 21, 23), outline=(44, 50, 53))
    rect(draw, (x + 5, slot_top + 4, x + width - 5, slot_top + 6), fill=(7, 8, 9))
    draw.line((x + 5, slot_top + 1, x + width - 5, slot_top + 1), fill=(139, 149, 152))
    # Sensor window and mounting screws.
    rect(draw, (x + 11, y + 33, x + width - 11, y + 37),
         fill=(28, 33, 36), outline=(49, 56, 60))
    rect(draw, (x + 13, y + 34, x + width - 13, y + 35), fill=(74, 84, 89))
    for sx, sy in ((x + 4, y + 4), (x + width - 4, y + 4),
                   (x + 4, y + height - 4), (x + width - 4, y + height - 4)):
        bolt(draw, sx, sy, 2)


def brushed(draw, bounds, top, bottom, rng):
    left, top_y, right, bottom_y = bounds
    for y in range(top_y, bottom_y):
        t = (y - top_y) / max(1, bottom_y - top_y - 1)
        base = [round(a + (b - a) * t) for a, b in zip(top, bottom)]
        jitter = rng.randrange(-4, 5)
        draw.line((left, y, right - 1, y),
                  fill=tuple(max(0, min(255, c + jitter)) for c in base))


def paint():
    rng = random.Random(5496)
    face = Image.new("RGB", (WIDTH, HEIGHT), (58, 63, 67))
    draw = ImageDraw.Draw(face)

    # Outer structural frame and the recessed leaf field.
    brushed(draw, (0, 0, WIDTH, HEIGHT), (104, 114, 120), (60, 69, 75), rng)
    draw.rectangle((0, 0, WIDTH - 1, HEIGHT - 1), outline=(29, 35, 39), width=2)
    brushed(draw, (FRAME, FRAME, WIDTH - FRAME, HEIGHT - FRAME),
            (88, 98, 104), (52, 61, 67), rng)
    draw.rectangle((FRAME, FRAME, WIDTH - FRAME - 1, HEIGHT - FRAME - 1),
                   outline=(25, 31, 35), width=2)
    draw.line((FRAME + 2, FRAME + 2, WIDTH - FRAME - 3, FRAME + 2),
              fill=(166, 176, 180), width=1)

    # Inner field with a subtle vertical brush texture.
    inner = (FRAME + 4, FRAME + 4, WIDTH - FRAME - 4, HEIGHT - FRAME - 4)
    brushed(draw, inner, (78, 87, 93), (55, 64, 70), rng)
    for x in range(inner[0] + 1, inner[2], 3):
        shade = rng.randrange(-7, 8)
        draw.line((x, inner[1], x, inner[3] - 1),
                  fill=tuple(max(0, min(255, c + shade)) for c in (72, 81, 87)))

    # Plate seams: the leaf reads as riveted sections, not one flat slab.
    for x in (64, 128):
        draw.rectangle((x - 1, FRAME + 4, x + 1, HEIGHT - FRAME - 4), fill=(36, 43, 47))
        draw.line((x + 2, FRAME + 4, x + 2, HEIGHT - FRAME - 4), fill=(104, 114, 119))
    for y in (64, 128, 192):
        draw.rectangle((FRAME + 4, y - 1, WIDTH - FRAME - 4, y + 1), fill=(36, 43, 47))
        draw.line((FRAME + 4, y + 2, WIDTH - FRAME - 4, y + 2), fill=(104, 114, 119))

    # Rivets: perimeter, seams and plate corners, kept crisp and raised.
    for x in range(FRAME // 2, WIDTH, 24):
        bolt(draw, x, FRAME // 2)
        bolt(draw, x, HEIGHT - 1 - FRAME // 2)
    for y in range(FRAME // 2 + 12, HEIGHT, 24):
        bolt(draw, FRAME // 2, y)
        bolt(draw, WIDTH - 1 - FRAME // 2, y)
    for x in (64, 128):
        for y in range(FRAME + 12, HEIGHT - FRAME, 22):
            bolt(draw, x, y, 2)
    for y in (64, 128, 192):
        for x in range(FRAME + 14, WIDTH - FRAME, 24):
            if x > 118 and 118 < y < 200:
                continue
            bolt(draw, x, y, 2)

    # Hinges on the high-z edge, visible as heavy straps on the leaf.
    for top in (62, 168):
        rect(draw, (2, top, 46, top + 18), fill=(70, 79, 84), outline=(30, 37, 41), width=2)
        draw.line((4, top + 2, 43, top + 2), fill=(150, 160, 164), width=2)
        draw.line((4, top + 16, 43, top + 16), fill=(45, 54, 59), width=2)
        bolt(draw, 9, top + 9, 3)
        bolt(draw, 39, top + 9, 3)

    # Recessed card reader in the middle row, offset from the centre seam.
    card_reader(draw, *CARD_READER)

    # Weathering: streaks below rivets, rust flecks and edge wear.
    for _ in range(90):
        x = rng.randrange(2, WIDTH - 2)
        y = rng.randrange(2, HEIGHT - 2)
        length = rng.randrange(3, 18)
        shade = rng.choice([(44, 53, 58), (96, 84, 66), (118, 94, 62), (70, 78, 82)])
        draw.line((x, y, x + rng.randrange(-1, 2), min(HEIGHT - 1, y + length)),
                  fill=shade, width=1)
    for _ in range(38):
        x = rng.randrange(FRAME, WIDTH - FRAME)
        y = rng.randrange(FRAME, HEIGHT - FRAME)
        color = rng.choice([(112, 78, 52), (88, 58, 42), (128, 96, 60)])
        draw.point((x, y), fill=color)

    mottling = Image.new("L", (24, 32))
    mottling.putdata([rng.randrange(0, 30) for _ in range(24 * 32)])
    mottling = mottling.resize(face.size, Image.Resampling.BICUBIC).filter(ImageFilter.GaussianBlur(4))
    grain = Image.new("L", face.size)
    grain.putdata([rng.randrange(-4, 5) + p for p in mottling.tobytes()])
    return ImageChops.add(face, Image.merge("RGB", (grain, grain, grain)), offset=-14)


def section(rectangles, x0, y0):
    for left, top, right, bottom in rectangles:
        left, right = max(x0, left), min(x0 + TILE, right)
        top, bottom = max(y0, top), min(y0 + TILE, bottom)
        if left < right and top < bottom:
            yield left, top, right, bottom


def east_uv(z0, z1, y0, y1):
    # East face: u grows towards -z, v grows downwards from the top.
    return [16 - z1, y0, 16 - z0, y1]


def element(bounds, x0, y0, back, front, front_texture="#front", body_texture="#edge"):
    left, top, right, bottom = bounds
    l, t = (left - x0) / 4, (top - y0) / 4
    r, b = (right - x0) / 4, (bottom - y0) / 4
    u1, v1, u2, v2 = east_uv(l, r, t, b)
    faces = {
        "east": {"uv": [u1, v1, u2, v2], "texture": front_texture},
        "west": {"texture": body_texture},
        "north": {"texture": body_texture},
        "south": {"texture": body_texture},
        "up": {"texture": body_texture},
        "down": {"texture": body_texture},
    }
    return {"from": [back, 16 - b, l], "to": [front, 16 - t, r], "faces": faces}


def write_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8")


def export():
    painted = paint()
    painted.save(HERE / "front-elevation.png")

    models = ASSETS / "models/block" / NAME
    textures = ASSETS / "textures/block" / NAME
    textures.mkdir(parents=True, exist_ok=True)
    painted.crop((18, 18, 34, 34)).save(textures / "edge.png")

    # Structural rectangles in image pixel coordinates (top-left origin).
    frame = [
        (0, 0, 8, HEIGHT), (WIDTH - 8, 0, WIDTH, HEIGHT),
        (0, 0, WIDTH, 8), (0, HEIGHT - 8, WIDTH, HEIGHT),
    ]
    hinges = [
        (2, 62, 46, 80), (2, 168, 46, 186),
    ]

    variants = {}
    for row in range(ROWS):
        for col in range(COLS):
            index = row * COLS + col
            image_col = COLS - 1 - col
            image_row = ROWS - 1 - row
            x0, y0 = image_col * TILE, image_row * TILE
            section_id = f"panel_{index:02d}"
            painted.crop((x0, y0, x0 + TILE, y0 + TILE)).save(textures / f"{section_id}.png")

            elements = [element((x0, y0, x0 + TILE, y0 + TILE), x0, y0, 12, 16)]
            for bounds in section(frame + hinges, x0, y0):
                elements.append(element(bounds, x0, y0, 10, 16))
            # The reader plate sits fully inside one tile and is extruded a little.
            reader = (CARD_READER[0] - 3, CARD_READER[1] - 3,
                      CARD_READER[0] + CARD_READER[2] + 3, CARD_READER[1] + CARD_READER[3] + 3)
            for bounds in section([reader], x0, y0):
                elements.append(element(bounds, x0, y0, 16, 17))
            write_json(models / f"{section_id}.json", {
                "ambientocclusion": False,
                "textures": {
                    "front": f"examplemod:block/{NAME}/{section_id}",
                    "edge": f"examplemod:block/{NAME}/edge",
                    "particle": "#edge",
                },
                "elements": elements,
            })

            # Open leaf: only the jambs of this tile, no collision.
            open_elements = []
            if col == 0:
                open_elements.append(element((x0, y0, x0 + 3, y0 + TILE), x0, y0, 10, 16,
                                             front_texture="#edge", body_texture="#edge"))
            if col == COLS - 1:
                open_elements.append(element((x0 + TILE - 3, y0, x0 + TILE, y0 + TILE),
                                             x0, y0, 10, 16, front_texture="#edge", body_texture="#edge"))
            if row == ROWS - 1:
                open_elements.append(element((x0, y0, x0 + TILE, y0 + 3), x0, y0, 10, 16,
                                             front_texture="#edge", body_texture="#edge"))
            if row == 0:
                open_elements.append(element((x0, y0 + TILE - 2, x0 + TILE, y0 + TILE),
                                             x0, y0, 10, 16, front_texture="#edge", body_texture="#edge"))
            write_json(models / f"open_{index:02d}.json", {
                "ambientocclusion": False,
                "textures": {
                    "edge": f"examplemod:block/{NAME}/edge",
                    "particle": "#edge",
                },
                "elements": open_elements,
            })

            base = f"examplemod:block/{NAME}"
            variants[f"sealed=true,panel={index}"] = {"model": f"{base}/{section_id}"}
            variants[f"sealed=false,panel={index}"] = {"model": f"{base}/open_{index:02d}"}

    write_json(ASSETS / "blockstates" / f"{NAME}.json", {"variants": variants})


if __name__ == "__main__":
    export()
