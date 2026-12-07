"""Export the uniform mask used by the watch's flat emissive readout."""
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
TARGET = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/gui/watch/white.png"

if __name__ == "__main__":
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    Image.new("RGBA", (1, 1), (255, 255, 255, 255)).save(TARGET)
