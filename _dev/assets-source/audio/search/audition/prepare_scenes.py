"""Compose new search actions from distinct recorded materials, not EQ presets.

Reads scene-sources/ and sources/current/. Writes scenes/, scene-manifest.json
and the offline index.html. Does not touch game code or runtime resources.
"""
from __future__ import annotations

import base64
import hashlib
import json
import math
from pathlib import Path
import subprocess

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

HERE = Path(__file__).resolve().parent
RATE = 48000
LENGTH = round(1.90 * RATE)
ARCHIVE_PREFIX = "Audio Expansion/Selections/Backpack - Inventory/gamedata/sounds/interface/"


def load(path: Path) -> np.ndarray:
    pcm, rate = sf.read(path, dtype="float64", always_2d=True)
    if rate != RATE:
        gcd = math.gcd(rate, RATE)
        pcm = resample_poly(pcm, RATE // gcd, rate // gcd, axis=0)
    if pcm.shape[1] == 1:
        pcm = np.repeat(pcm, 2, axis=1)
    if pcm.shape[1] != 2 or not np.isfinite(pcm).all():
        raise ValueError(f"Invalid source: {path}")
    return pcm


def fade(pcm: np.ndarray, attack: float = .004, release: float = .016) -> np.ndarray:
    pcm = pcm.copy()
    a = min(len(pcm) // 2, round(attack * RATE))
    r = min(len(pcm) // 2, round(release * RATE))
    pcm[:a] *= np.linspace(0, 1, a)[:, None]
    pcm[-r:] *= np.linspace(1, 0, r)[:, None]
    return pcm


def add(out: np.ndarray, pcm: np.ndarray, at: float, gain: float) -> None:
    pos = round(at * RATE)
    count = min(len(pcm), len(out) - pos)
    out[pos:pos + count] += pcm[:count] * gain


def write(pcm: np.ndarray, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", "2", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "4",
        "-map_metadata", "-1", str(path),
    ], input=pcm.astype("<f4").tobytes(), stdout=subprocess.PIPE,
        stderr=subprocess.PIPE, check=True)


def info(path: Path) -> dict:
    pcm, rate = sf.read(path, dtype="float64", always_2d=True)
    return dict(file=path.relative_to(HERE).as_posix(), duration=round(len(pcm) / rate, 6),
                channels=pcm.shape[1], peak=float(np.max(np.abs(pcm))),
                rms=float(np.sqrt(np.mean(pcm * pcm))),
                sha256=hashlib.sha256(path.read_bytes()).hexdigest())


def source(name: str) -> Path:
    return HERE / "scene-sources" / (name + ".ogg")


# Tuple fields: scene onset, recording, source onset, excerpt duration, layer gain.
# No pitch shifting, EQ variants, synthetic noise or reused v1 foley.
RECIPES = [
    dict(id="bag", name="Раскрыть и осмотреть сумку", number="01",
         description="Один связный жест: раскрытие, движение внутри сумки, перекладывание содержимого. Более протяжённая ручная работа вместо пары коротких шорохов.",
         actions="Раскрытие → движение рукой → содержимое",
         materials="Сумка и рюкзак",
         originals=[("inv_open", "Раскрытие"), ("inv_items_bag_1", "Движение сумки"), ("efp_backpack_pickup", "Рюкзак")],
         takes=[
             [(0, "inv_open", 0, .65, .65), (.38, "inv_items_bag_1", 0, .667, .55), (.92, "efp_backpack_pickup", 0, .58, .65)],
             [(0, "inv_ruck", 0, .43, .75), (.30, "inv_items_bag_2", 0, .666, .70), (.82, "inv_items_heavybag_2", 0, .48, .35), (1.18, "inv_items_bag_1", .30, .30, .50)],
             [(0, "efp_backpack_pickup", 0, .45, .75), (.35, "inv_open", .18, .70, .50), (.95, "inv_items_heavybag_1", 0, .50, .60)],
         ]),
    dict(id="contents", name="Перебрать мелкие вещи", number="02",
         description="Несколько разных предметов: бумага, упаковка, небольшая коробка. Частые отдельные движения с паузами — без постоянного тканевого шелеста.",
         actions="Бумага → упаковка → коробка → переложить",
         materials="Бумага, упаковка, коробочки",
         originals=[("inv_items_book_1", "Бумага / книга"), ("efp_snack_pickup", "Упаковка"), ("inv_items_candybox", "Небольшая коробка")],
         takes=[
             [(0, "inv_items_book_1", 0, .78, .75), (.45, "efp_snack_pickup", 0, .46, .80), (.98, "inv_items_candybox", 0, .40, .65), (1.27, "inv_items_book_2", .06, .34, .45)],
             [(0, "efp_snack_pickup", 0, .476, .80), (.33, "inv_items_book_2", 0, .60, .60), (.89, "inv_items_book_1", .10, .60, .65), (1.29, "inv_items_candybox", 0, .30, .55)],
             [(0, "inv_items_candybox", 0, .40, .70), (.26, "inv_items_book_1", 0, .80, .80), (.85, "efp_snack_pickup", 0, .46, .75), (1.22, "inv_items_book_2", 0, .38, .65)],
         ]),
    dict(id="case", name="Разобрать содержимое ящика", number="03",
         description="Жёсткие контакты футляра, движение набора инструментов и мелких деталей. Другой материал и вес; скорее для ящиков и тайников, чем для карманов.",
         actions="Футляр → инструменты → мелкие детали",
         materials="Жёсткая тара и инструменты",
         originals=[("inv_items_containerm", "Футляр"), ("inv_items_toolkit", "Набор инструментов"), ("inv_items_metaltools", "Мелкие инструменты")],
         takes=[
             [(0, "inv_items_containerm", 0, .45, .65), (.30, "inv_items_toolkit", 0, .70, .60), (.90, "inv_items_metaltools", 0, .47, .70), (1.25, "efp_key_pickup", 0, .33, .35)],
             [(0, "inv_items_containerw", 0, .50, .45), (.42, "inv_items_metaltools", 0, .47, .75), (.86, "inv_items_toolkit", .10, .50, .60), (1.32, "inv_close", .08, .30, .40)],
             [(0, "inv_close", 0, .45, .60), (.30, "inv_items_containerm", .05, .43, .60), (.78, "inv_items_toolkit", 0, .64, .60), (1.26, "efp_key_pickup", .05, .30, .40)],
         ]),
]


def baseline(take: int) -> np.ndarray:
    out = np.zeros((LENGTH, 2))
    current = HERE / "sources/current"
    for t, i, gain in [(0, take % 4 + 1, .7), (.8, (take + 2) % 4 + 1, .56)]:
        add(out, load(current / f"rummage_{i}.ogg"), t, gain)
    for i, tick in enumerate([3, 7, 12, 19, 24, 29]):
        pcm = load(current / f"found_{(take + i) % 2 + 1}.ogg")
        # Only the baseline retains the current game's pitch variation.
        pitch = 1.08 + ((i + 1) % 3) * .03
        pcm = resample_poly(pcm, 1000, round(pitch * 1000), axis=0)
        add(out, pcm, tick / 20, .28)
    return fade(out, .001, .025)


def main() -> None:
    used = {event[1] for recipe in RECIPES for take in recipe["takes"] for event in take}
    # All new assets must differ from the previous proposal's seven foley files.
    previous = {hashlib.sha256(p.read_bytes()).hexdigest() for p in (HERE / "sources/foley").glob("*.ogg")}
    assert all(hashlib.sha256(source(name).read_bytes()).hexdigest() not in previous for name in used)
    reference = [baseline(i) for i in range(3)]
    target_rms = float(np.mean([np.sqrt(np.mean(pcm * pcm)) for pcm in reference]))
    variants = [dict(id="current", name="Текущий обыск", number="00",
                     description="Исходные два шороха и тики находок. Только для сравнения с новыми сценами.",
                     actions="Шорох → шорох + тики", materials="Старый набор", takes=[], originals=[])]
    for i, pcm in enumerate(reference, 1):
        path = HERE / "scenes/current" / f"take-{i}.ogg"
        write(pcm, path)
        variants[0]["takes"].append(info(path))

    events_manifest = []
    for recipe in RECIPES:
        entry = {key: value for key, value in recipe.items() if key not in ("takes", "originals")}
        entry.update(takes=[], originals=[])
        for i, events in enumerate(recipe["takes"], 1):
            out = np.zeros((LENGTH, 2))
            for at, name, start, duration, gain in events:
                pcm = load(source(name))[round(start * RATE):round((start + duration) * RATE)]
                if len(pcm) < 100:
                    raise ValueError(f"Bad edit: {name}")
                # Level balancing is shared housekeeping, not the source of
                # variation. Preserve recorded speed, spectrum and transients.
                rms = float(np.sqrt(np.mean(pcm * pcm)))
                peak = float(np.max(np.abs(pcm)))
                pcm = fade(pcm * min(.075 / max(rms, 1e-9), .48 / max(peak, 1e-9)))
                add(out, pcm, at, gain)
            out = fade(out, .001, .04)
            rms = float(np.sqrt(np.mean(out * out)))
            peak = float(np.max(np.abs(out)))
            out *= min(target_rms / rms, .65 / peak)
            path = HERE / "scenes" / recipe["id"] / f"take-{i}.ogg"
            write(out, path)
            entry["takes"].append(info(path))
            events_manifest.append(dict(scene=recipe["id"], take=i, events=events))
        for name, label in recipe["originals"]:
            entry["originals"].append(dict(**info(source(name)), label=label))
        variants.append(entry)

    provenance = dict(
        archive=str(Path.home() / "Downloads/Audio_Expansion.8.7z"),
        credit="Audio Expansion, Aphrodite_child et al.; existing private-project usage. See _dev/assets-source/README.md.",
        note="Different source recordings, action orders and materials. Not newly recorded foley; not a CC0 asset pack.",
        processing="Selection, normal sample-rate conversion, edit-edge fades, layer balance and shared full-scene loudness matching. No pitch shift, spectral recoloring or synthetic noise in new scenes.",
        sources=[dict(**info(source(name)), archivePath=ARCHIVE_PREFIX + ("items/" if name.startswith(("efp_", "inv_items_")) else "") + name + ".ogg") for name in sorted(used)],
        recipes=events_manifest,
    )
    (HERE / "scene-sources/provenance.json").write_text(json.dumps(provenance, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    manifest = dict(version=2, sampleRate=RATE, sceneDuration=1.90, runtimeChanged=False,
                    newSourceCount=len(used), variants=variants)
    (HERE / "scene-manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for variant in variants:
        for clip in variant["takes"] + variant["originals"]:
            clip["audio"] = base64.b64encode((HERE / clip["file"]).read_bytes()).decode("ascii")
    template = (HERE / "scene-template.html").read_text(encoding="utf-8")
    assert template.count("__SCENE_MANIFEST__") == 1
    page = template.replace("__SCENE_MANIFEST__", json.dumps(manifest, ensure_ascii=False, separators=(",", ":")))
    assert len(page.encode("utf-8")) < 1_000_000
    (HERE / "index.html").write_text(page, encoding="utf-8")
    print(f"Built 3 distinct scenes x 3 takes; {len(used)} different source recordings; page {len(page.encode('utf-8')):,} bytes")
    for variant in variants:
        print(variant["id"], [(round(c["rms"], 5), round(c["peak"], 4)) for c in variant["takes"]])


if __name__ == "__main__":
    main()
