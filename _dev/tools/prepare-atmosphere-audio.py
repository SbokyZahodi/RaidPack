"""Rebuild restrained wind from AmbientSounds 6.3.8, without extracting temp files.

Requires Python 3 and ffmpeg. Source JAR and its SHA-512 are pinned in the catalog.
The three derivatives and AmbientSounds notices are shipped in the atmosphere pack.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import zipfile


def run_audio(args, data):
    result = subprocess.run(args, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", errors="replace"))
    return result.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--instance", type=Path, default=Path(os.environ["APPDATA"]) / "PrismLauncher/instances/Project Y - TaCZ")
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    dev = Path(__file__).resolve().parents[1]
    manifest = json.loads((dev / "modpack/catalog/atmosphere.json").read_text(encoding="utf-8"))
    source = next(f for f in manifest["files"] if f["name"] == "AmbientSounds")
    jar = args.instance / "minecraft" / source["path"]
    if hashlib.sha512(jar.read_bytes()).hexdigest() != source["sha512"]:
        raise RuntimeError("AmbientSounds source SHA-512 does not match the catalog")
    output = dev / "assets-source/atmosphere/pack/assets/ambientsounds/sounds/project_y_wind"
    output.mkdir(parents=True, exist_ok=True)
    # Keep actual recorded gusts. No noise synthesis, pitch changes or loudness boost.
    # Leaves are much louder than the wind recordings and need separate attenuation.
    clips = (("light-wind", 1500, 0.80), ("light-wind2", 1500, 0.80), ("wind-in-leaves", 2800, 0.22))
    with zipfile.ZipFile(jar) as archive:
        for name, cutoff, gain in clips:
            encoded = archive.read(f"assets/ambientsounds/sounds/wind/{name}.ogg")
            pcm = run_audio([args.ffmpeg, "-v", "error", "-i", "pipe:0", "-ac", "1", "-ar", "44100", "-f", "f32le", "pipe:1"], encoded)
            duration = len(pcm) / 4 / 44100
            filters = (f"highpass=f=65,lowpass=f={cutoff}:p=2,lowpass=f={cutoff}:p=2,"
                       f"volume={gain},afade=t=in:d=0.6,afade=t=out:st={max(0, duration-0.6):.6f}:d=0.6")
            run_audio([args.ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", "44100", "-ac", "1", "-i", "pipe:0",
                       "-af", filters, "-c:a", "libvorbis", "-q:a", "5", str(output / f"{name}.ogg")], pcm)
            print(f"Prepared {name}: {duration:.1f}s, mono, lowpass {cutoff} Hz, gain {gain}")


if __name__ == "__main__":
    main()
