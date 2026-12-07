"""Build an offline search-sound audition. Never writes to runtime resources.

First run: py -3 prepare_variants.py --capture-sources
Later:     py -3 prepare_variants.py
Requires numpy, scipy, soundfile and ffmpeg. See README.md for provenance.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import math
from pathlib import Path
import shutil
import subprocess

import numpy as np
import soundfile as sf
from scipy import signal
from scipy.ndimage import maximum_filter1d


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
RUNTIME = ROOT / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds"
RATE = 48000
FOLEY = ("item_pickup_1", "item_pickup_2", "item_pickup_3", "item_place_1",
         "item_place_2", "backpack_close", "armor_2")
CURRENT = tuple(f"rummage_{n}" for n in range(1, 5)) + ("found_1", "found_2")


def source(name: str) -> Path:
    return HERE / "sources" / ("current" if name in CURRENT else "foley") / (name + ".ogg")


def capture() -> None:
    """Freeze only missing sources; never replace an earlier baseline."""
    for folder, names in (("search", CURRENT), ("ui", FOLEY)):
        for name in names:
            destination = source(name)
            if destination.exists():
                continue
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(RUNTIME / folder / (name + ".ogg"), destination)


def decode(path: Path) -> np.ndarray:
    samples, rate = sf.read(path, dtype="float64", always_2d=True)
    samples = samples.mean(axis=1)
    if rate != RATE:
        gcd = math.gcd(rate, RATE)
        samples = signal.resample_poly(samples, RATE // gcd, rate // gcd)
    if not np.isfinite(samples).all() or len(samples) == 0:
        raise ValueError(f"Invalid source: {path}")
    return samples


def fades(samples: np.ndarray, attack: float, release: float) -> np.ndarray:
    samples = samples.copy()
    na = min(len(samples) // 2, int(attack * RATE))
    nr = min(len(samples) // 2, int(release * RATE))
    samples[:na] *= np.sin(np.linspace(0, np.pi / 2, na)) ** 2
    samples[-nr:] *= np.cos(np.linspace(0, np.pi / 2, nr)) ** 2
    return samples


def gesture(name: str, start: float, length: float, high: float, low: float,
            speed: float = 1.0, attack: float = 0.03, release: float = 0.09) -> np.ndarray:
    raw = decode(source(name))
    samples = raw[round(start * RATE):round((start + length) * RATE)]
    if len(samples) < 100:
        raise ValueError(f"Empty edit: {name} {start} {length}")
    if speed != 1.0:
        # Varispeed keeps the relationship between the recorded motion and pitch.
        samples = signal.resample_poly(samples, 1000, round(1000 * speed))
    sos = signal.butter(3, [high, low], "bandpass", fs=RATE, output="sos")
    samples = signal.sosfilt(sos, samples)
    # A 10 ms look-ahead peak envelope lowers recorded contact spikes without
    # sample-by-sample saturation. Three gentle passes also tame unusually
    # high-crest-factor sources, keeping variations at comparable RMS levels.
    for _ in range(3):
        envelope = maximum_filter1d(np.abs(samples), size=481, mode="nearest")
        rms = np.sqrt(np.mean(samples * samples))
        ceiling = max(2.8 * rms, 1e-5)
        gain = np.minimum(1.0, (ceiling / np.maximum(envelope, 1e-9)) ** .9)
        gain = signal.convolve(gain, np.ones(145) / 145, mode="same")
        samples *= gain
    return fades(samples, attack, release)


def level(samples: np.ndarray, db: float) -> np.ndarray:
    rms = float(np.sqrt(np.mean(samples * samples)))
    peak = float(np.max(np.abs(samples)))
    if rms < 1e-6:
        raise ValueError("Silent candidate")
    return samples * min(10 ** (db / 20) / rms, 0.42 / peak)


def layer(main: np.ndarray, secondary: np.ndarray, gain: float, offset: float) -> np.ndarray:
    start = round(offset * RATE)
    result = np.zeros(max(len(main), start + len(secondary)))
    result[:len(main)] += main
    result[start:start + len(secondary)] += secondary * gain
    return fades(result, 0.018, 0.06)


def encode(samples: np.ndarray, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
        "-map_metadata", "-1", str(path),
    ], input=samples.astype("<f4").tobytes(), check=True,
       stdout=subprocess.PIPE, stderr=subprocess.PIPE)


def metadata(path: Path) -> dict:
    samples = decode(path)
    return {
        "file": path.relative_to(HERE).as_posix(),
        "channels": sf.info(path).channels,
        "duration": round(len(samples) / RATE, 4),
        "rmsDb": round(20 * math.log10(float(np.sqrt(np.mean(samples * samples)))) , 2),
        "peakDb": round(20 * math.log10(float(np.max(np.abs(samples)))), 2),
        "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--capture-sources", action="store_true")
    args = parser.parse_args()
    if not shutil.which("ffmpeg"):
        raise SystemExit("ffmpeg is required")
    if args.capture_sources:
        capture()
    missing = [str(source(name)) for name in FOLEY + CURRENT if not source(name).exists()]
    if missing:
        raise SystemExit("Missing frozen sources. Use --capture-sources on the first run:\n" + "\n".join(missing))

    # These are distinct edits/compositions of recorded foley, not noise synthesis.
    cloth = [
        gesture("item_pickup_2", .09, .35, 180, 2500, .94, .045, .11),
        gesture("item_pickup_3", .10, .35, 180, 2700, .91, .035, .11),
        gesture("item_pickup_2", .16, .30, 210, 2300, 1.02, .04, .10),
    ]
    canvas = [
        gesture("backpack_close", .20, .38, 115, 2900, .91, .045, .10),
        gesture("item_place_2", .14, .37, 125, 3000, .90, .04, .11),
        gesture("backpack_close", .40, .34, 140, 2750, .95, .04, .10),
    ]
    # Keep the contact secondary: fabric remains the dominant source.
    gear = [
        layer(level(gesture("item_pickup_3", .06, .35, 180, 3300, .95), -27),
              level(gesture("armor_2", .48, .16, 500, 4200, 1.0, .025, .07), -27), .16, .10),
        layer(level(gesture("item_pickup_2", .10, .34, 150, 3200), -27),
              level(gesture("armor_2", .63, .18, 450, 3900, .94, .025, .07), -27), .18, .13),
        layer(level(gesture("item_place_2", .18, .30, 160, 3100), -27),
              level(gesture("armor_2", .35, .16, 500, 3800, 1.06, .025, .06), -27), .14, .08),
    ]
    quiet = [
        gesture("item_pickup_3", .12, .24, 240, 2100, 1.0, .045, .09),
        gesture("item_pickup_2", .18, .25, 230, 2050, 1.05, .045, .10),
        gesture("item_pickup_3", .23, .23, 230, 2200, .96, .045, .09),
    ]
    cloth_found = [gesture("item_pickup_3", .15, .13, 350, 2200, 1.05, .025, .05),
                   gesture("item_pickup_2", .22, .13, 350, 2100, 1.08, .025, .05)]
    canvas_found = [gesture("item_place_1", .23, .14, 190, 1900, 1.0, .03, .06),
                    gesture("item_place_2", .27, .14, 200, 2200, 1.05, .025, .06)]
    gear_found = [gesture("armor_2", .49, .115, 450, 3400, 1.08, .02, .045),
                  gesture("armor_2", .65, .12, 500, 3200, 1.03, .02, .045)]
    variants = [{
        "id": "current", "name": "Текущий звук", "number": "00",
        "description": "Два знакомых шороха и короткие тики при появлении вещей. Исходная версия для сравнения.",
        "character": "Как сейчас в исходниках", "searchGain": .7, "foundGain": .28,
        "rustles": [metadata(source(n)) for n in CURRENT[:4]],
        "found": [metadata(source(n)) for n in CURRENT[4:]],
    }]
    recipes = [
        ("cloth", "Мягкая ткань", "01", "Неглубокий шелест карманов; вместо тика — короткое касание ткани. С него предлагаю начать.",
         "Ткань · плавная атака", cloth, cloth_found, -26.5, -37.0),
        ("canvas", "Плотный брезент", "02", "Более весомое движение сумки и приглушённое касание вещи. Для обыска рюкзаков и ящиков.",
         "Брезент · плотный контакт", canvas, canvas_found, -26.5, -36.0),
        ("gear", "Перебор снаряжения", "03", "Ткань с небольшим слоем контактов фурнитуры. Больше деталей и фактуры, но без звонкого сигнала находки.",
         "Ткань + фурнитура", gear, gear_found, -26.5, -38.0),
        ("quiet", "Тихий обыск", "04", "Короткие приглушённые движения, на 4 дБ тише остальных. Появление вещей — без отдельного звука.",
         "Меньше звука · без тиков", quiet, [], -30.5, -38.0),
    ]
    for ident, name, number, description, character, rustles, found, rdb, fdb in recipes:
        variant = dict(id=ident, name=name, number=number, description=description,
                       character=character, searchGain=.7, foundGain=.28, rustles=[], found=[])
        for kind, clips, db in (("rustles", rustles, rdb), ("found", found, fdb)):
            for i, clip in enumerate(clips, 1):
                path = HERE / "candidates" / ident / f"{kind}-{i}.ogg"
                encode(level(clip, db), path)
                variant[kind].append(metadata(path))
        variants.append(variant)

    manifest = {
        "version": 1, "sampleRate": RATE, "runtimeChanged": False,
        "baseline": "Repository resources captured 2026-11-10; not a claim about the installed JAR.",
        "provenance": "Existing project recordings. See sources/provenance.json and ../../../README.md. Not a new CC0 recording pack.",
        "variants": variants,
    }
    (HERE / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    embedded = json.loads(json.dumps(manifest))
    for variant in embedded["variants"]:
        for clip in variant["rustles"] + variant["found"]:
            clip["audio"] = base64.b64encode((HERE / clip["file"]).read_bytes()).decode("ascii")
    template = (HERE / "page-template.html").read_text(encoding="utf-8")
    if template.count("__AUDIO_MANIFEST__") != 1:
        raise ValueError("Template must have exactly one manifest placeholder")
    page = template.replace("__AUDIO_MANIFEST__", json.dumps(embedded, ensure_ascii=False, separators=(",", ":")))
    if len(page.encode("utf-8")) > 1_000_000:
        raise ValueError("Audition page unexpectedly large")
    (HERE / "index.html").write_text(page, encoding="utf-8")
    provenance = {
        "note": "Frozen from existing project assets. Older audio/ui-sources-cc0.json does not describe all current recordings.",
        "authoritativeProjectNotes": "_dev/assets-source/README.md, section Звуки интерфейса",
        "foley": "item_pickup, item_place and armor_2: Audio Expansion (Aphrodite_child et al.), existing private-project usage. backpack_close: existing UI v4 archive; original upstream attribution not re-established here.",
        "baseline": "Unmodified repository loot_search/loot_found assets, retained for local comparison only.",
        "processing": "Crops, varispeed, bandpass, transient envelope, fades, gain and quiet layering. No newly recorded foley; do not relabel as CC0.",
        "sources": [metadata(source(name)) for name in FOLEY + CURRENT],
    }
    (HERE / "sources/provenance.json").write_text(json.dumps(provenance, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Built {len(variants) - 1} alternatives + baseline; {len(page.encode('utf-8')):,} byte offline page")
    for v in variants:
        print(v["id"], [(x["duration"], x["rmsDb"], x["peakDb"]) for x in v["rustles"]])


if __name__ == "__main__":
    main()
