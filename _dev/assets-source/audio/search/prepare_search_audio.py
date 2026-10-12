"""Prepare short, soft search foley from the project's existing CC0 UI recordings.

Run with Python 3 and ffmpeg. Source attribution is in ../ui-sources-cc0.json.
Writes mono Vorbis assets directly; all processing uses in-memory PCM.
"""
import array
import math
from pathlib import Path
import shutil
import subprocess


RATE = 48000
ROOT = Path(__file__).resolve().parents[4]
SOUNDS = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds"
# Each gesture fits the shortest eight-tick gap, including pitch variation.
CLIPS = (
    ("item_pickup_1", 0.10, 0.37),
    ("item_pickup_2", 0.05, 0.37),
    ("item_pickup_3", 0.07, 0.36),
    ("backpack_close", 0.22, 0.38),
)


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    output = SOUNDS / "search"
    output.mkdir(parents=True, exist_ok=True)
    for index, (source, start, duration) in enumerate(CLIPS, 1):
        filters = (
            f"atrim=start={start}:duration={duration},asetpts=PTS-STARTPTS,"
            "highpass=f=140,lowpass=f=3400,"
            "acompressor=threshold=0.12:ratio=3:attack=8:release=65:makeup=1,"
            f"afade=t=in:d=0.022,afade=t=out:st={duration - 0.06}:d=0.06"
        )
        samples = array.array("f")
        samples.frombytes(run([
            ffmpeg, "-v", "error", "-i", str(SOUNDS / "ui" / (source + ".ogg")),
            "-af", filters, "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1",
        ]))
        rms = math.sqrt(sum(value * value for value in samples) / len(samples))
        if rms < 0.0001:
            raise ValueError(f"Silent source: {source}")
        # Round off isolated knocks before matching the body of each rustle.
        samples = array.array("f", (0.18 * math.tanh(value * 0.075 / rms / 0.18)
                                   for value in samples))
        peak = max(abs(value) for value in samples)
        rms = math.sqrt(sum(value * value for value in samples) / len(samples))
        gain = min(0.055 / rms, 0.32 / peak)
        pcm = array.array("f", (value * gain for value in samples)).tobytes()
        target = output / f"rummage_{index}.ogg"
        run([
            ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
            "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
            "-map_metadata", "-1", str(target),
        ], pcm)
        print(f"{target.name}: {duration:.2f}s, mono 48 kHz, peak {peak * gain:.3f}")


if __name__ == "__main__":
    main()
