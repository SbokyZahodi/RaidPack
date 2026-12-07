"""Export the painted vault key artwork as a 128-pixel inventory icon.

Run from the project root: py -3 _dev/assets-source/items/granit-vault-key/generate.py
"""

from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
SOURCE = HERE / "granit-vault-key-source.png"
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/textures/item/granit_vault_key.png"
SIZE = 128
MARGIN = 4


def main():
    with Image.open(SOURCE) as image:
        image = image.convert("RGBA")
        bounds = image.getchannel("A").getbbox()
        if bounds is None:
            raise ValueError("Source image is fully transparent")
        card = image.crop(bounds)
        card.thumbnail((SIZE - 2 * MARGIN, SIZE - 2 * MARGIN), Image.Resampling.LANCZOS)
        icon = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
        icon.alpha_composite(card, ((SIZE - card.width) // 2, (SIZE - card.height) // 2))
        icon.save(OUTPUT, format="PNG")


if __name__ == "__main__":
    main()
