"""Prepare quiet notification cues from the user's Audio Expansion pack.

Python 3 + ffmpeg. Original recordings stay in sources/; PCM stays in memory.
No synthesized tones or added layers. See sources.json for provenance/recipes.
"""
import array
import hashlib
import json
import math
from pathlib import Path
import shutil
import subprocess

RATE = 44100
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUTPUT = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/notification"
PDA = "Audio Expansion/Selections/Miscellaneous/UI and PDA/gamedata/sounds/device/PDA/"
INVENTORY = "Audio Expansion/Selections/Backpack - Inventory/gamedata/sounds/interface/"
CLIPS = [
    ("terminal_note.ogg", "pda_btn_press.ogg", PDA, 0.155, 0.11),
    ("task_resolved.ogg", "pda_objective.ogg", PDA, 0.680, 0.11),
    ("item_received.ogg", "inv_item_take.ogg", INVENTORY, 0.680, 0.10),
]


def run(command, data=None):
    return subprocess.run(command, input=data, capture_output=True, check=True).stdout


def main():
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SystemExit("ffmpeg required")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    manifest = {
        "archive": "Audio_Expansion.8.7z",
        "pack": "Audio Expansion 1.1.6",
        "author_from_fomod": "Ani HVX - GSC",
        "usage": "Same private-project usage as existing Audio Expansion assets; no standalone redistribution.",
        "processing": "Mono 44100 Hz Vorbis q5; highpass 80 Hz, lowpass 6500 Hz, RMS matching, peak <= 0.65, 3 ms attack / 25 ms release. No synthesized layers.",
        "clips": [],
    }
    for output, source, archive_dir, duration, target_rms in CLIPS:
        original = HERE / "sources" / source
        samples = array.array("f")
        samples.frombytes(run([
            ffmpeg, "-v", "error", "-i", str(original), "-af",
            f"atrim=duration={duration},asetpts=PTS-STARTPTS,highpass=f=80,lowpass=f=6500,"
            f"afade=t=in:d=0.003,afade=t=out:st={duration - 0.025}:d=0.025",
            "-ar", str(RATE), "-ac", "1", "-f", "f32le", "pipe:1",
        ]))
        rms = math.sqrt(sum(v * v for v in samples) / max(1, len(samples)))
        peak = max(abs(v) for v in samples)
        if rms < 0.0001:
            raise ValueError(f"Silent source: {source}")
        gain = min(target_rms / rms, 0.65 / peak)
        pcm = array.array("f", (v * gain for v in samples)).tobytes()
        run([
            ffmpeg, "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE), "-ac", "1",
            "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", "-map_metadata", "-1",
            str(OUTPUT / output),
        ], pcm)
        manifest["clips"].append({
            "output": output, "source": "sources/" + source, "archive_path": archive_dir + source,
            "source_sha256": hashlib.sha256(original.read_bytes()).hexdigest(),
            "duration": duration, "target_rms": target_rms,
        })
        print(f"{output}: {len(samples) / RATE:.3f}s, mono {RATE} Hz")
    (HERE / "sources.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
