"""Mono food-use recordings trimmed to the in-game use length.

Originals live in sources/ and are listed in sources.json. Output is the
runtime set under 05-project-y-content. Requires ffmpeg.
"""
import hashlib
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
SOURCES = HERE / "sources"
OUTPUT = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/sounds/food"

RECIPES = {
    "bread.ogg": ("mfs_use_bread.ogg", "atrim=duration=4.05,afade=t=in:d=0.015,asetpts=PTS-STARTPTS"),
    "sausage.ogg": ("mfs_use_kolbasa.ogg", "atrim=duration=4.45,afade=t=in:d=0.015,asetpts=PTS-STARTPTS"),
    "energy.ogg": ("energy_drink.ogg", "atrim=duration=4.80,afade=t=in:d=0.015,afade=t=out:st=4.35:d=0.45,asetpts=PTS-STARTPTS"),
    "stew.ogg": ("conserva_use.ogg", "atrim=duration=6.25,afade=t=in:d=0.015,afade=t=out:st=5.75:d=0.50,asetpts=PTS-STARTPTS"),
}


def ffmpeg():
    return "ffmpeg"


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for target, (source, filters) in RECIPES.items():
        original = SOURCES / source
        if not original.is_file():
            raise SystemExit(f"Missing source: {original}")
        destination = OUTPUT / target
        subprocess.run([
            ffmpeg(), "-y", "-v", "error", "-i", str(original),
            "-af", filters, "-ac", "1", "-ar", "44100",
            "-c:a", "libvorbis", "-q:a", "5", str(destination),
        ], check=True)
        digest = hashlib.sha256(original.read_bytes()).hexdigest()
        print(f"{target} <= {source} {digest}")


if __name__ == "__main__":
    main()
