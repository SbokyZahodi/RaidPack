"""Export the recorded Audio Expansion inventory pair; no game launch or JAR install."""
from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
import subprocess

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
SOURCE = HERE / "sources-audio-expansion"
UI = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/ui"
ARCHIVE = Path.home() / "Downloads/Audio_Expansion.8.7z"
PREFIX = "Audio Expansion/Selections/Backpack - Inventory/gamedata/sounds/interface/"
RATE = 48000
RECORDINGS = {
    "open": "bf79ce6554506968762dcdec947e48a829a1aeed8fbc5aa490a2e461d90d1973",
    "close": "2b09da00d592dda9f6bb3ae7fc27abb125b4b7d2aab47d75e950c0d0873ad674",
}


def main():
    SOURCE.mkdir(parents=True, exist_ok=True)
    missing = ["inv_" + action + ".ogg" for action in RECORDINGS
               if not (SOURCE / ("inv_" + action + ".ogg")).exists()]
    if missing:
        subprocess.run([r"C:\Program Files\7-Zip\7z.exe", "e", str(ARCHIVE), "-y", "-o" + str(SOURCE),
                        *[PREFIX + name for name in missing]], check=True,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    UI.mkdir(parents=True, exist_ok=True)
    files = []
    for action, expected_hash in RECORDINGS.items():
        original = SOURCE / ("inv_" + action + ".ogg")
        source_hash = hashlib.sha256(original.read_bytes()).hexdigest()
        if source_hash != expected_hash:
            raise ValueError(f"Unexpected inventory source: {original}")
        recorded, rate = sf.read(original, dtype="float64", always_2d=True)
        pcm = recorded.mean(axis=1)
        if rate != RATE:
            divisor = math.gcd(rate, RATE)
            pcm = resample_poly(pcm, RATE // divisor, rate // divisor)
        if not np.isfinite(pcm).all() or not 0.2 < len(pcm) / RATE < 1.3:
            raise ValueError(f"Invalid inventory gesture: {original}")
        # Preserve the whole gesture at native speed; soften only file boundaries.
        attack, release = round(.006 * RATE), round(.035 * RATE)
        pcm[:attack] *= np.linspace(0, 1, attack)
        pcm[-release:] *= np.linspace(1, 0, release)
        gain = min(.05 / np.sqrt(np.mean(pcm * pcm)), .65 / np.max(np.abs(pcm)))
        pcm *= gain
        target = UI / ("inventory_" + action + ".ogg")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
                        "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1",
                        "-fflags", "+bitexact", "-flags:a", "+bitexact", str(target)],
                       input=pcm.astype("<f4").tobytes(), check=True,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        decoded, hz = sf.read(target)
        if decoded.ndim != 1 or hz != RATE or not np.isfinite(decoded).all() or np.max(np.abs(decoded)) >= .8:
            raise ValueError(f"Invalid inventory export: {target}")
        files.append(dict(file=target.relative_to(ROOT).as_posix(), event="ui_backpack_" + action,
                          source=original.relative_to(HERE).as_posix(), archivePath=PREFIX + original.name,
                          sourceSha256=source_hash, sourceDuration=round(len(recorded) / rate, 6),
                          duration=round(len(decoded) / hz, 6), sampleRate=hz, channels=1,
                          gain=round(float(gain), 6), rms=round(float(np.sqrt(np.mean(decoded * decoded))), 6),
                          peak=round(float(np.max(np.abs(decoded))), 6),
                          sha256=hashlib.sha256(target.read_bytes()).hexdigest()))
    manifest = dict(archive=str(ARCHIVE),
                    credit="Audio Expansion, Aphrodite_child et al.; existing private-project usage, not CC0.",
                    processing="Full recorded gestures, native speed and pitch; mono 48 kHz, 6/35 ms fades and level matching.",
                    files=files)
    (HERE / "pair-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for entry in files:
        print(f"{entry['event']}: {entry['duration']:.3f} s, mono {entry['sampleRate']} Hz, peak {entry['peak']:.3f}")


if __name__ == "__main__":
    main()
