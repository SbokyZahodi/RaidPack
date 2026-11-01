"""Prepare close, short hit foley from the user's Audio Expansion recordings.

Python 3 + ffmpeg; selected original recordings live in sources/. No temporary
PCM files. See sources.json for archive paths, attribution and cut recipes.
"""
import array
import json
import math
from pathlib import Path
import shutil
import subprocess


RATE = 44100
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/combat"


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def layer(ffmpeg, recipe, length):
    samples = array.array("f")
    samples.frombytes(run([
        ffmpeg, "-v", "error", "-i", str(HERE / "sources" / recipe["source"]),
        "-af", f"atrim=start={recipe['start']}:duration={recipe['duration']},"
        f"asetpts=PTS-STARTPTS,{recipe['filter']}",
        "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1",
    ]))
    samples = samples[:length]
    rms = math.sqrt(sum(value * value for value in samples) / max(1, len(samples)))
    if rms < 0.0001:
        raise ValueError(f"Silent source: {recipe['source']}")
    gain = recipe["rms"] / rms
    return [value * gain * min(1.0, (len(samples) - 1 - i) / (RATE * 0.025))
            for i, value in enumerate(samples)]


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    manifest = json.loads((HERE / "sources.json").read_text(encoding="utf-8"))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for clip in manifest["clips"]:
        length = round(clip["duration"] * RATE)
        mixed = [0.0] * length
        for recipe in clip["layers"]:
            for index, value in enumerate(layer(ffmpeg, recipe, length)):
                mixed[index] += value
        # Softly round off transients; two milliseconds in, 35 ms out.
        for index, value in enumerate(mixed):
            fade = min(1.0, index / (RATE * 0.002), (length - 1 - index) / (RATE * 0.035))
            mixed[index] = 0.8 * math.tanh(value / 0.8) * max(0.0, fade)
        rms = math.sqrt(sum(value * value for value in mixed) / length)
        peak = max(abs(value) for value in mixed)
        gain = min(clip.get("target_rms", 0.15) / rms, 0.68 / peak)
        pcm = array.array("f", (value * gain for value in mixed)).tobytes()
        target = OUTPUT / clip["output"]
        run([
            ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
            "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
            "-map_metadata", "-1", str(target),
        ], pcm)
        print(f"{target.name}: {clip['duration']:.2f}s, mono {RATE} Hz")


if __name__ == "__main__":
    main()
