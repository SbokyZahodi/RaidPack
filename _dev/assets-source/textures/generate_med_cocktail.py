"""Rebuild the native Minecraft injector model and its dedicated pixel textures.

Run with Python 3 and Pillow from any working directory. Other medical assets
are deliberately not regenerated: the old metal texture is shared by tablets.
"""
import json
from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[3]
ASSETS = ROOT / "mods/07-project-y-medical/src/main/resources/assets/examplemod"
TEXTURES = ASSETS / "textures/item"
MODEL = ASSETS / "models/item/med_cocktail.json"


def texture(name, base, stripes):
    image = Image.new("RGBA", (16, 16), (*base, 255))
    draw = ImageDraw.Draw(image)
    for rectangle, color in stripes:
        draw.rectangle(rectangle, fill=(*color, 255))
    image.save(TEXTURES / ("med_cocktail_" + name + ".png"))
    return image, draw


def generate_textures():
    texture("shell", (199, 208, 201), [
        ((0, 0, 15, 1), (242, 244, 229)),
        ((0, 2, 15, 3), (219, 228, 218)),
        ((0, 12, 15, 13), (154, 172, 164)),
        ((0, 14, 15, 15), (108, 129, 123)),
        ((1, 5, 2, 10), (220, 230, 218)),
        ((13, 5, 14, 10), (166, 182, 172)),
    ])
    texture("grip", (43, 63, 66), [
        ((0, 0, 15, 1), (94, 121, 121)),
        ((0, 14, 15, 15), (25, 38, 43)),
        *[((x, 3, x, 12), (65, 88, 88)) for x in (2, 5, 8, 11, 14)],
    ])
    texture("needle", (161, 186, 192), [
        ((0, 0, 15, 3), (231, 243, 244)),
        ((0, 12, 15, 15), (82, 110, 123)),
    ])
    image, draw = texture("chamber", (28, 175, 166), [
        ((0, 0, 15, 0), (29, 67, 72)),
        ((0, 15, 15, 15), (25, 62, 69)),
        ((0, 0, 0, 15), (29, 67, 72)),
        ((15, 0, 15, 15), (29, 67, 72)),
        ((1, 1, 14, 2), (193, 244, 228)),
        ((1, 3, 14, 4), (86, 219, 195)),
        ((1, 11, 14, 13), (21, 135, 136)),
        ((1, 14, 14, 14), (18, 100, 111)),
        ((2, 5, 2, 10), (124, 236, 215)),
    ])
    # Short dark graduations stay legible when the whole item is slot-sized.
    for x, height in ((5, 3), (8, 5), (11, 3)):
        draw.rectangle((x, 9, x, 9 + height), fill=(27, 81, 87, 255))
    image.save(TEXTURES / "med_cocktail_chamber.png")
    texture("label", (223, 230, 218), [
        ((0, 0, 15, 1), (246, 245, 232)),
        ((0, 14, 15, 15), (131, 151, 143)),
        ((6, 4, 9, 11), (182, 57, 48)),
        ((2, 6, 13, 8), (182, 57, 48)),
        ((7, 4, 9, 5), (210, 81, 64)),
    ])


def cuboid(name, start, end, material, overrides=None):
    faces = {side: {"texture": "#" + material, "uv": [0, 0, 16, 16]}
             for side in ("down", "up", "north", "south", "west", "east")}
    for side, reference in (overrides or {}).items():
        faces[side]["texture"] = "#" + reference
    return {"name": name, "from": start, "to": end, "faces": faces}


def generate_model():
    model = json.loads(MODEL.read_text(encoding="utf-8"))
    # Keep the X-axis needle direction and all hand transforms for the existing
    # injection animation. Only the inventory presentation gets a new angle.
    model["display"]["gui"] = {
        "rotation": [12, -10, 40], "translation": [0, 0, 0],
        "scale": [0.95, 0.95, 0.95],
    }
    model["textures"] = {key: "examplemod:item/med_cocktail_" + key
                         for key in ("shell", "grip", "needle", "chamber", "label")}
    model["textures"]["particle"] = model["textures"]["shell"]
    model["elements"] = [
        cuboid("needle", [0.1, 7.86, 7.86], [3.65, 8.14, 8.14], "needle"),
        cuboid("needle_hub", [3.65, 7.4, 7.4], [4.85, 8.6, 8.6], "grip"),
        cuboid("front_collar", [4.85, 6.6, 6.6], [5.45, 9.4, 9.4], "needle"),
        cuboid("barrel", [5.45, 6.4, 6.6], [12.05, 9.6, 9.4], "shell"),
        cuboid("front_window", [5.7, 6.82, 6.57], [9.8, 9.18, 6.6], "chamber"),
        cuboid("rear_window", [5.7, 6.82, 9.4], [9.8, 9.18, 9.43], "chamber"),
        cuboid("medical_label", [10, 6.4, 6.55], [12.05, 9.6, 9.45], "shell",
               {"north": "label", "south": "label"}),
        cuboid("finger_flange", [12.05, 5.8, 6.3], [12.6, 10.2, 9.7], "grip"),
        cuboid("plunger", [12.6, 7.6, 7.6], [15.1, 8.4, 8.4], "needle"),
        cuboid("thumb_pad", [15.1, 6.65, 6.65], [15.7, 9.35, 9.35], "shell"),
        cuboid("thumb_grip", [15.7, 6.85, 6.85], [16, 9.15, 9.15], "grip"),
    ]
    MODEL.write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    generate_textures()
    generate_model()
    print("Generated med cocktail injector model and five dedicated textures.")
