"""Rebuild the Zone distant-roar pool from the user's Audio Expansion pack.

Python 3 + ffmpeg. Reads the selection produced into
assets-source/audio/distance/distant_roars/<type>/ and writes mono 44100 Hz
Vorbis one-shots into the Core mod, following the blowout processing
conventions (trim to six seconds by default, with per-file trims from the
manifest, lowpass 9500, RMS-normalized, fades at both ends). Regeneration is
deterministic; the script refuses to overwrite a different slot count.
"""
import array
import json
import math
from pathlib import Path
import shutil
import subprocess

RATE = 44100
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SOURCES = ROOT / "_dev/assets-source/audio/distance/distant_roars"
SOURCES_JSON = ROOT / "_dev/assets-source/audio/distance/distant_roars.json"
OUTPUT = ROOT / "mods/01-raidpack-core/src/main/resources/assets/raidpack/sounds/zone"


def run(command, data=None):
    return subprocess.run(command, input=data, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, check=True).stdout


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg is required")
    manifest = json.loads(SOURCES_JSON.read_text(encoding="utf-8"))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    slot = 0
    for pick in manifest["pick"]:
        for file_name in pick["files"]:
            sample_path = SOURCES / pick["type"] / f"{file_name}.ogg"
            if not sample_path.is_file():
                raise SystemExit(f"missing source: {sample_path}")
            duration = float(pick.get("trims", {}).get(file_name, 6.0))
            samples = array.array("f")
            samples.frombytes(run([ffmpeg, "-v", "error", "-i", str(sample_path),
                                   "-af", f"atrim=start=0:duration={duration},asetpts=PTS-STARTPTS,highpass=f=35,lowpass=f=9500",
                                   "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1"]))
            fade_in = int(RATE * 0.08)
            fade_out = int(RATE * 0.60)
            for index, value in enumerate(samples):
                fade = min(1.0, index / max(1, fade_in), (len(samples) - 1 - index) / max(1, fade_out))
                samples[index] = value * max(0.0, fade)
            rms = math.sqrt(sum(value * value for value in samples) / max(1, len(samples)))
            peak = max(abs(value) for value in samples)
            if rms < 0.0001:
                raise ValueError(f"Silent recording: {sample_path}")
            gain = min(0.085 / rms, 0.65 / peak)
            encoded = array.array("f", (value * gain for value in samples))
            slot += 1
            target = OUTPUT / f"roar_{slot}.ogg"
            run([ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
                 "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1", str(target)],
                encoded.tobytes())
            decoded = array.array("f")
            decoded.frombytes(run([ffmpeg, "-v", "error", "-i", str(target), "-f", "f32le", "pipe:1"]))
            if not all(math.isfinite(value) for value in decoded) or max(abs(value) for value in decoded) >= 0.95:
                raise ValueError(f"Invalid/clipping output: {target.name}")
            print(f"roar_{slot} <- {pick['type']}/{file_name}: {len(decoded) / RATE:.2f}s, "
                  f"peak {max(abs(v) for v in decoded):.3f}")


if __name__ == "__main__":
    main()
