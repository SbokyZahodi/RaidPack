"""Prepare external CC0 backpack-open cues for Project Y.

The audition page (index.html) reads candidates/manifest.js.  These are new
Freesound recordings, not derivatives of sounds already used by the project.
Source pages, authors and licenses are recorded in sources-freesound/sources.json
and repeated in the manifest so the page can show attribution.

Run with Python 3 (numpy), ffmpeg and ffprobe:

    py -3 _dev/assets-source/audio/inventory/prepare_inventory_audio.py
"""
from __future__ import annotations

import array
import json
import math
import shutil
import subprocess
import sys
from pathlib import Path

import numpy as np


ROOT = Path(__file__).resolve().parents[4]
UI = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/ui"
SOURCE_DIR = Path(__file__).resolve().parent / "sources-freesound"
OUT = Path(__file__).resolve().parent / "candidates"
RATE = 48000
TARGET_RMS_DB = -23.5
PEAK_CEILING = 0.72
# Legacy Freesound audition selection; its backpack_open_soft export is no longer
# bound to the inventory. The current open/close pair uses prepare_inventory_pair.py.
CHOSEN = "fission9-rustle"

# New external recordings (Freesound, CC0).  Each recipe trims one short
# gesture, removes sub-bass and the brittle top end, then normalizes the result
# to the same RMS as the other UI cues.
RECIPES = (
    {
        "id": "fission9-rustle",
        "name": "Рюкзак",
        "source": "fission9_inventory_open_hq.mp3",
        "source_title": "Inventory Open",
        "author": "Fission9",
        "freesound_id": "568992",
        "source_url": "https://freesound.org/s/568992/",
        "start": 0.04,
        "duration": 0.46,
        "highpass": 120,
        "lowpass": 4500,
        "compressor": "threshold=0.12:ratio=3:attack=12:release=90",
        "fade_in": 0.025,
        "fade_out": 0.10,
        "description": "Новая запись открытия рюкзака: ткань и молния, но без резкого верха. Самый близкий к смыслу вариант.",
        "tags": ["ткань", "рюкзак", "новая запись"],
        "recommended": True,
    },
    {
        "id": "rickplayer-bag",
        "name": "Тихая сумка",
        "source": "rickplayer_open_bag_hq.mp3",
        "source_title": "Open Bag Sound",
        "author": "Rickplayer",
        "freesound_id": "531499",
        "source_url": "https://freesound.org/s/531499/",
        "start": 0.02,
        "duration": 0.64,
        "highpass": 100,
        "lowpass": 3800,
        "compressor": "threshold=0.10:ratio=3:attack=14:release=110",
        "fade_in": 0.03,
        "fade_out": 0.13,
        "description": "Очень тихое открытие сумки: больше шороха, меньше щелчка. Длиннее остальных, звучит спокойно.",
        "tags": ["ткань", "тихий", "длинный"],
    },
    {
        "id": "nox-zip",
        "name": "Молния",
        "source": "nox_object_zip_backpack_hq.mp3",
        "source_title": "Object_Zip_Backpack.wav",
        "author": "Nox_Sound",
        "freesound_id": "519477",
        "source_url": "https://freesound.org/s/519477/",
        "start": 0.06,
        "duration": 0.36,
        "highpass": 200,
        "lowpass": 5000,
        "compressor": "threshold=0.12:ratio=3:attack=10:release=80",
        "fade_in": 0.02,
        "fade_out": 0.09,
        "description": "Короткая молния рюкзака, ровная и без резких пиков. Ближе к старому характеру, но это новая запись.",
        "tags": ["молния", "короткий", "ровный"],
    },
    {
        "id": "bread-rustle",
        "name": "Шорох",
        "source": "breadparticles_backpack_rustling_hq.mp3",
        "source_title": "backpack rustling sounds",
        "author": "breadparticles",
        "freesound_id": "657832",
        "source_url": "https://freesound.org/s/657832/",
        "start": 0.66,
        "duration": 0.64,
        "highpass": 120,
        "lowpass": 3500,
        "compressor": "threshold=0.10:ratio=3:attack=14:release=110",
        "fade_in": 0.03,
        "fade_out": 0.13,
        "description": "Шорох вещей в рюкзаке: мягкий и глухой, но длиннее коротких вариантов.",
        "tags": ["ткань", "шорох", "глухой"],
    },
    {
        "id": "lukeo-rustle",
        "name": "Яркая молния",
        "source": "lukeo135_backpack_open_close_hq.mp3",
        "source_title": "Backpack Open & Close",
        "author": "Lukeo135",
        "freesound_id": "561000",
        "source_url": "https://freesound.org/s/561000/",
        "start": 0.20,
        "duration": 0.74,
        "highpass": 120,
        "lowpass": 4500,
        "compressor": "threshold=0.12:ratio=3:attack=12:release=90",
        "fade_in": 0.03,
        "fade_out": 0.14,
        "description": "Более звонкая молния с выраженным верхом. Заметнее остальных, для частого открытия может быть резкой.",
        "tags": ["молния", "яркий", "заметный"],
    },
    {
        "id": "err0r-quick-zip",
        "name": "Короткая молния",
        "source": "err0rc0de_quick_zipper_open_hq.mp3",
        "source_title": "Quick zipper open",
        "author": "Err0rC0de",
        "freesound_id": "488582",
        "source_url": "https://freesound.org/s/488582/",
        "start": 0.0,
        "duration": 0.24,
        "highpass": 200,
        "lowpass": 5000,
        "compressor": "threshold=0.12:ratio=3:attack=8:release=70",
        "fade_in": 0.012,
        "fade_out": 0.07,
        "description": "Самая короткая молния, почти щелчок. Хороша, если нужно минимум звука.",
        "tags": ["молния", "короткий", "щелчок"],
    },
    {
        "id": "j1987-snap",
        "name": "Кнопка",
        "source": "j1987_backpack_snap_hq.mp3",
        "source_title": "Backpack Snap",
        "author": "j1987",
        "freesound_id": "237048",
        "source_url": "https://freesound.org/s/237048/",
        "start": 4.15,
        "duration": 0.30,
        "highpass": 250,
        "lowpass": 5000,
        "compressor": "threshold=0.08:ratio=4:attack=8:release=70",
        "fade_in": 0.01,
        "fade_out": 0.09,
        "description": "Щелчок кнопки или застёжки. Заметный металлический акцент, не для частого повторения.",
        "tags": ["кнопка", "металл", "заметный"],
    },
)


def run(command: list[str], data: bytes | None = None) -> bytes:
    return subprocess.run(
        command, input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True
    ).stdout


def decode(path: Path) -> np.ndarray:
    raw = run([
        "ffmpeg", "-v", "error", "-i", str(path),
        "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1",
    ])
    return np.frombuffer(raw, dtype=np.float32).copy()


def process(recipe: dict) -> np.ndarray:
    duration = recipe["duration"]
    fade_out_start = max(0.0, duration - recipe["fade_out"])
    filters = (
        f"atrim=start={recipe['start']}:duration={duration},asetpts=PTS-STARTPTS,"
        f"highpass=f={recipe['highpass']},lowpass=f={recipe['lowpass']},"
        f"acompressor={recipe['compressor']},"
        f"afade=t=in:st=0:d={recipe['fade_in']},"
        f"afade=t=out:st={fade_out_start}:d={recipe['fade_out']}"
    )
    raw = run([
        "ffmpeg", "-v", "error", "-i", str(SOURCE_DIR / recipe["source"]),
        "-af", filters, "-ac", "1", "-ar", str(RATE), "-f", "f32le", "pipe:1",
    ])
    samples = np.frombuffer(raw, dtype=np.float32).copy()
    if samples.size == 0:
        raise ValueError(f"Empty source: {recipe['source']}")
    rms = float(np.sqrt(np.mean(samples.astype(np.float64) ** 2)))
    if rms < 1e-5:
        raise ValueError(f"Silent source: {recipe['source']}")
    target = 10 ** (TARGET_RMS_DB / 20)
    samples *= target / rms
    peak = float(np.max(np.abs(samples)))
    if peak > PEAK_CEILING:
        samples *= PEAK_CEILING / peak
    return samples


def measure(samples: np.ndarray) -> dict:
    data = samples.astype(np.float64)
    rms = float(np.sqrt(np.mean(data ** 2)))
    peak = float(np.max(np.abs(data)))
    window = np.hanning(min(4096, data.size))
    if data.size > window.size:
        step = max(1, window.size // 2)
        frames = [data[i:i + window.size] * window
                  for i in range(0, data.size - window.size, step)]
        spectrum = np.mean(np.abs(np.fft.rfft(frames, axis=1)), axis=0)
    else:
        spectrum = np.abs(np.fft.rfft(data * np.hanning(data.size)))
    freqs = np.fft.rfftfreq(window.size if data.size > window.size else data.size, 1 / RATE)
    total = float(np.sum(spectrum))
    hf = float(np.sum(spectrum[freqs >= 4000]))
    centroid = float(np.sum(freqs * spectrum) / total) if total else 0.0
    rms_db = 20 * math.log10(max(rms, 1e-9))
    peak_db = 20 * math.log10(max(peak, 1e-9))
    return {
        "duration": round(data.size / RATE, 3),
        "rmsDb": round(rms_db, 2),
        "peakDb": round(peak_db, 2),
        "crestDb": round(peak_db - rms_db, 1),
        "hfPercent": round(100 * hf / total, 1) if total else 0.0,
        "centroidHz": round(centroid),
    }


def waveform(samples: np.ndarray, buckets: int = 56) -> list[float]:
    data = np.abs(samples.astype(np.float64))
    edges = np.linspace(0, data.size, buckets + 1, dtype=int)
    peaks = np.array([data[a:b].max() if b > a else 0.0 for a, b in zip(edges, edges[1:])])
    peak = float(peaks.max())
    if peak <= 0:
        return [0.0] * buckets
    return [round(float(value / peak), 3) for value in peaks]


def encode(samples: np.ndarray, target: Path) -> None:
    pcm = array.array("f", samples.astype(np.float32)).tobytes()
    run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
        "-map_metadata", "-1", str(target),
    ], pcm)


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    for tool in ("ffmpeg", "ffprobe"):
        if not shutil.which(tool):
            raise SystemExit(f"{tool} is required")
    OUT.mkdir(parents=True, exist_ok=True)
    for stale in OUT.glob("*.ogg"):
        stale.unlink()
    stale_manifest = OUT / "manifest.js"
    if stale_manifest.exists():
        stale_manifest.unlink()

    # Keep the old in-game sound next to the alternatives so the page is
    # self-contained and the comparison is honest.
    current_source = UI / "backpack_open.ogg"
    current_target = OUT / "00-current.ogg"
    shutil.copyfile(current_source, current_target)
    current = decode(current_target)

    entries = [{
        "id": "current",
        "name": "Было в игре",
        "file": "candidates/00-current.ogg",
        "description": "Старая молния проекта. Громкая, широкая по спектру и заметно утомляет при повторении.",
        "tags": ["старый", "молния", "громкий"],
        "current": True,
        **measure(current),
        "waveform": waveform(current),
    }]

    targets = {}
    for index, recipe in enumerate(RECIPES, 1):
        samples = process(recipe)
        target = OUT / f"{index:02d}-{recipe['id']}.ogg"
        encode(samples, target)
        targets[recipe["id"]] = target
        final = decode(target)
        metrics = measure(final)
        entry = {
            "id": recipe["id"],
            "name": recipe["name"],
            "file": f"candidates/{target.name}",
            "description": recipe["description"],
            "tags": recipe["tags"],
            "author": recipe["author"],
            "sourceTitle": recipe["source_title"],
            "sourceUrl": recipe["source_url"],
            "freesoundId": recipe["freesound_id"],
            "license": "CC0",
            "recommended": bool(recipe.get("recommended", False)),
            **metrics,
            "waveform": waveform(final),
        }
        entries.append(entry)
        print(
            f"{entry['name']:18s} {entry['duration']:.2f}s  "
            f"RMS {entry['rmsDb']:6.1f} dBFS  peak {entry['peakDb']:5.1f}  "
            f"атака {entry['crestDb']:4.1f} dB  верх {entry['hfPercent']:4.1f}%  "
            f"центроид {entry['centroidHz']:4d} Hz"
        )

    manifest = OUT / "manifest.js"
    manifest.write_text(
        "window.INVENTORY_SOUNDS = "
        + json.dumps(entries, ensure_ascii=False, indent=2)
        + ";\n",
        encoding="utf-8",
    )
    print(f"Wrote {manifest}")

    if CHOSEN not in targets:
        raise SystemExit(f"CHOSEN variant {CHOSEN!r} is not in RECIPES")
    installed = UI / "backpack_open_soft.ogg"
    shutil.copyfile(targets[CHOSEN], installed)
    print(f"Installed {CHOSEN} -> {installed}")


if __name__ == "__main__":
    main()
