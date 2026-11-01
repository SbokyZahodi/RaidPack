"""Generate a quiet synthetic tinnitus loop; no external recordings.

The client controls volume and fades this loop with the head-impact envelope.
"""
import array
import math
from pathlib import Path
import shutil
import subprocess

rate = 44100
# Integral frequencies and short edge fades keep the Vorbis loop boundary quiet.
length = rate * 2
pcm = array.array("f", ((0.11 * math.sin(2 * math.pi * 2800 * i / rate)
                       + 0.015 * math.sin(2 * math.pi * 2837 * i / rate))
                       * min(1, i / (rate * 0.02), (length - 1 - i) / (rate * 0.02))
                       for i in range(length)))
target = Path(__file__).resolve().parents[4] / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/combat/ear_ring.ogg"
subprocess.run([shutil.which("ffmpeg") or "ffmpeg", "-v", "error", "-y", "-f", "f32le",
                "-ar", str(rate), "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
                "-map_metadata", "-1", str(target)], input=pcm.tobytes(), check=True)
print(target)
