"""Prepare the single mutant-cutting cue from the user's Audio Expansion pack.

Python 3 + ffmpeg. The original and recipe are recorded in skin-sources.json.
Processing uses in-memory PCM and writes the runtime Vorbis file directly.
"""
import array
import hashlib
import json
import math
from pathlib import Path
import shutil
import subprocess


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    recipe = json.loads((HERE / "skin-sources.json").read_text(encoding="utf-8"))
    source = HERE / "sources" / recipe["original"]["file"]
    if hashlib.sha256(source.read_bytes()).hexdigest() != recipe["original"]["sha256"]:
        raise ValueError("The mutant-cutting source does not match its recorded SHA-256")
    rate = recipe["processing"]["sample_rate"]
    samples = array.array("f")
    samples.frombytes(run([
        ffmpeg, "-v", "error", "-i", str(source), "-ac", "1", "-ar", str(rate),
        "-f", "f32le", "pipe:1",
    ]))
    if not samples:
        raise ValueError("Empty mutant-cutting source")
    rms = math.sqrt(sum(value * value for value in samples) / len(samples))
    peak = max(abs(value) for value in samples)
    if rms < 0.0001:
        raise ValueError("Silent mutant-cutting source")
    processing = recipe["processing"]
    gain = min(processing["target_rms"] / rms, processing["peak_limit"] / peak)
    fade_in = round(rate * processing["fade_in_seconds"])
    fade_out = round(rate * processing["fade_out_seconds"])
    pcm = array.array("f", (
        value * gain * min(1.0, index / fade_in, (len(samples) - 1 - index) / fade_out)
        for index, value in enumerate(samples)
    )).tobytes()
    target = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds" / recipe["runtime"]
    target.parent.mkdir(parents=True, exist_ok=True)
    run([
        ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(rate),
        "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
        "-map_metadata", "-1", str(target),
    ], pcm)
    print(f"{target.name}: {len(samples) / rate:.3f}s, mono {rate} Hz")


if __name__ == "__main__":
    main()
