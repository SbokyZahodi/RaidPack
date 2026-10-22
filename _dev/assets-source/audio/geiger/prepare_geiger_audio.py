"""Synthesize original, dry Geiger-counter pulses. Requires Python 3 and ffmpeg.

No external recordings: seeded broadband transients with a short bipolar
speaker impulse, no sustained oscillator or electronic beep. PCM stays in memory.
"""
import array
import math
from pathlib import Path
import random
import shutil
import subprocess
import sys

RATE = 48000
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/geiger"


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg required")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for index, decay in enumerate((0.0014, 0.0018, 0.0022), 1):
        rng = random.Random(20261015 + index)
        samples = array.array("f")
        previous_noise = 0.0
        for frame in range(round(RATE * 0.028)):
            time = frame / RATE
            noise = rng.uniform(-1.0, 1.0)
            # Differentiate noise for a crisp snap, then let it decay in a few ms.
            crack = (noise - previous_noise) * math.exp(-time / decay)
            previous_noise = noise
            # Bipolar impulse: the mechanical response of a small detector speaker.
            phase = time / 0.00022
            impulse = (1.0 - phase) * math.exp(-phase)
            attack = min(1.0, frame / 5.0)
            samples.append(attack * (0.65 * crack + 0.85 * impulse))
        gain = 0.72 / max(abs(sample) for sample in samples)
        samples = array.array("f", (sample * gain for sample in samples))
        if sys.byteorder != "little":
            samples.byteswap()
        target = OUTPUT / f"click_{index}.ogg"
        subprocess.run([
            ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
            "-ac", "1", "-i", "pipe:0", "-af", "highpass=f=700,lowpass=f=10500",
            "-c:a", "libvorbis", "-q:a", "6", "-map_metadata", "-1", str(target),
        ], input=samples.tobytes(), check=True)
        print(f"{target.name}: 28 ms, mono {RATE} Hz, Vorbis")


if __name__ == "__main__":
    main()
