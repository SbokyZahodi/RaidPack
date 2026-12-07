"""Generates the 64x64 anti-aliased HUD icon for Toxicity matching ProtectionVisuals."""
from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[4]
OUT_DIR = ROOT / "mods" / "01-project-y-core" / "src" / "main" / "resources" / "assets" / "examplemod" / "textures" / "gui" / "protection"

# Toxic yellow-green matching the existing clean flat HUD icon palette.
FILL = (178, 224, 76, 255)
CUT = (0, 0, 0, 0)


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    # 4x supersampled canvas for crisp smooth edges matching extract-icons.py.
    canvas = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)

    # Outer flask / hazard silhouette: tapered Erlenmeyer flask with toxic droplet/cross cutout.
    draw.rounded_rectangle([94, 24, 162, 46], radius=10, fill=FILL)
    draw.rectangle([104, 42, 152, 92], fill=FILL)
    draw.polygon([
        (104, 88),
        (152, 88),
        (216, 196),
        (218, 214),
        (206, 230),
        (50, 230),
        (38, 214),
        (40, 196),
    ], fill=FILL)

    # Hollow inner chamber + bold toxic droplet/bubble cutouts so it reads at 14px HUD scale.
    draw.polygon([
        (114, 108),
        (142, 108),
        (188, 194),
        (182, 206),
        (74, 206),
        (68, 194),
    ], fill=CUT)

    # Central toxic liquid / skull-drop emblem inside the flask.
    draw.ellipse([104, 134, 152, 182], fill=FILL)
    draw.polygon([(128, 114), (144, 146), (112, 146)], fill=FILL)
    # Two small eye cutouts on the central drop for instant "toxin/poison" readability.
    draw.ellipse([114, 150, 124, 162], fill=CUT)
    draw.ellipse([132, 150, 142, 162], fill=CUT)

    icon = canvas.resize((64, 64), Image.Resampling.LANCZOS)
    icon.save(OUT_DIR / "toxicity.png")
    (OUT_DIR / "toxicity.png.mcmeta").write_text('{"texture":{"blur":true,"clamp":true}}\n', encoding="utf-8")
    print("Saved toxicity.png")


if __name__ == "__main__":
    main()
