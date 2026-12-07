"""Export the ImageGen source plates at the PDA's runtime texture resolution."""
from pathlib import Path

from PIL import Image


SOURCE = Path(__file__).resolve().parent
ROOT = SOURCE.parents[4]
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/pda"


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for name in ("south", "middle"):
        with Image.open(SOURCE / f"raid-{name}-source.png") as image:
            plate = image.convert("RGB").resize((1024, 394), Image.Resampling.LANCZOS)
            target = OUTPUT / f"raid_{name}.png"
            plate.save(target, optimize=True)
            print(f"{target.relative_to(ROOT)}: {plate.width}x{plate.height}")


if __name__ == "__main__":
    main()
