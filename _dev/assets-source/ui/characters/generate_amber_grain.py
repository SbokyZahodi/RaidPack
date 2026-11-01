"""Deterministic enamel grain for the live Modern UI primary button (no source image)."""
from pathlib import Path
import random
from PIL import Image

root = Path(__file__).resolve().parents[4]
target = root / "mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/characters/amber_grain.png"
target.parent.mkdir(parents=True, exist_ok=True)
rng = random.Random(20261025)
width, height = 468, 78
image = Image.new("RGBA", (width, height))
pixels = image.load()
for y in range(height):
    for x in range(width):
        # Restrained wear, denser near the perimeter; no animated noise or visible tiling.
        edge = min(x, y, width - x - 1, height - y - 1)
        grain = rng.random()
        if grain < 0.17:
            strength = rng.randrange(3, 13) + max(0, 9 - edge)
            pixels[x, y] = (71, 44, 11, strength)
        elif grain > 0.94:
            pixels[x, y] = (255, 239, 180, rng.randrange(4, 18))
        else:
            pixels[x, y] = (0, 0, 0, 0)
image.save(target, optimize=True)
print(target)
