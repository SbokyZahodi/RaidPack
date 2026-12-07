"""Build the offline UI sound auditions with Python 3 and ffmpeg.

The candidates are original synthesized signals. The runtime references are
for local comparison.
Run with --clicks to build the interface-click audition.
Run with --export-double or --export-smooth-click to export a game asset.
"""

import argparse
import base64
import io
import json
import math
import random
import struct
import subprocess
import wave
from html import escape
from pathlib import Path


RATE = 24000
HERE = Path(__file__).resolve().parent
SOUNDS = HERE.parents[3] / (
    "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds"
)
DOUBLE_PULSE = SOUNDS / "notification/double_pulse.ogg"
SMOOTH_CLICK = SOUNDS / "ui/click_smooth.ogg"
SMOOTH_CLICK_RMS = 0.050
NOTIFICATION_PAGE = HERE.parent / "notifications/audition/index.html"
CLICK_PAGE = HERE / "click.html"


def envelope(t, duration, attack, decay):
    if not 0 <= t < duration:
        return 0.0
    return min(1, t / attack, (duration - t) / 0.028) * math.exp(-t / decay)


def damped_pulse(t, frequency, duration, decay):
    if not 0 <= t < duration:
        return 0.0
    # The attack settles down by a few dozen hertz, like a damped device speaker.
    phase = math.tau * (frequency * t + 0.60 * (1 - math.exp(-t / 0.016)))
    overtone = 0.10 * math.sin(phase * 2) * math.exp(-t / 0.017)
    return envelope(t, duration, 0.009, decay) * (math.sin(phase) + overtone)


def impulse():
    duration = 0.13
    return [damped_pulse(i / RATE, 420, duration, 0.028) for i in range(round(RATE * duration))]


def double_pulse():
    samples = []
    for i in range(round(RATE * 0.205)):
        t = i / RATE
        first = damped_pulse(t, 435, 0.088, 0.021)
        second = 0.78 * damped_pulse(t - 0.091, 345, 0.114, 0.026)
        samples.append(first + second)
    return samples


def radio():
    samples = []
    random_source = random.Random(29)
    low = smoothed = slow = 0.0
    for i in range(round(RATE * 0.195)):
        t = i / RATE
        low += 0.16 * (random_source.uniform(-1, 1) - low)
        smoothed += 0.13 * (low - smoothed)
        slow += 0.038 * (smoothed - slow)
        noise = smoothed - slow
        opening = 0.85 * envelope(t, 0.068, 0.010, 0.032)
        closing = 0.43 * envelope(t - 0.131, 0.064, 0.010, 0.030)
        carrier = 0.20 * damped_pulse(t - 0.024, 350, 0.12, 0.033)
        samples.append(noise * (opening + closing) + carrier)
    return samples


def soft_press():
    """Reproduce the first audition's 56 ms soft press exactly."""
    duration = 0.056
    samples = []
    random_source = random.Random(71)
    low = smooth = 0.0
    for i in range(round(RATE * duration)):
        t = i / RATE
        low += 0.26 * (random_source.uniform(-1, 1) - low)
        smooth += 0.12 * (low - smooth)
        contact = 0.32 * (low - smooth) * envelope(t, 0.036, 0.002, 0.008)
        phase = math.tau * 440 * t
        housing = math.sin(phase) * envelope(t, duration, 0.004, 0.011)
        samples.append(contact + housing)
    return samples


def soften_attack(samples):
    result = []
    filtered = 0.0
    attack_frames = round(RATE * 0.010)
    for i, sample in enumerate(samples):
        filtered += 0.25 * (sample - filtered)
        fade = 0.5 - 0.5 * math.cos(math.pi * min(1, i / attack_frames))
        result.append(filtered * fade)
    return result


def decode_audio(path):
    pcm = subprocess.run([
        "ffmpeg", "-v", "error", "-i", str(path), "-ar", str(RATE),
        "-ac", "1", "-f", "f32le", "pipe:1",
    ], check=True, capture_output=True).stdout
    return [sample for sample, in struct.iter_unpack("<f", pcm)]


def encode_wav(samples, target_rms=0.105):
    # Match the attack energy of both the current click and the sustained tones.
    window_length = round(RATE * 0.020)
    step = round(RATE * 0.005)
    max_energy = max(sum(x * x for x in samples[start:start + window_length])
                     for start in range(0, len(samples), step))
    rms = math.sqrt(max_energy / window_length)
    gain = min(target_rms / rms, 0.63 / max(map(abs, samples)))
    output = io.BytesIO()
    with wave.open(output, "wb") as wav:
        wav.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        wav.writeframes(struct.pack(f"<{len(samples)}h",
                                    *(round(x * gain * 32767) for x in samples)))
    return output.getvalue()


def export_ogg(path, samples, target_rms=0.105):
    ogg = subprocess.run([
        "ffmpeg", "-v", "error", "-f", "wav", "-i", "pipe:0", "-ar", "44100",
        "-c:a", "libvorbis", "-q:a", "5", "-fflags", "+bitexact", "-f", "ogg", "pipe:1",
    ], input=encode_wav(samples, target_rms), check=True, capture_output=True).stdout
    path.write_bytes(ogg)
    print(path)


def render_player(output, title, cues, repeat_label, repeat_count, repeat_interval):
    rows = []
    previews = {}
    for key, (name, description, samples, rms) in cues.items():
        duration = round(1000 * len(samples) / RATE)
        previews[key] = "data:audio/wav;base64," + base64.b64encode(encode_wav(samples, rms)).decode("ascii")
        rows.append(
            f'      <li><button type="button" data-cue="{key}" '
            f'aria-label="Воспроизвести: {escape(name)}"></button>'
            f'<div><strong>{escape(name)}</strong><p>{escape(description)}</p></div>'
            f'<span class="duration">{duration} мс</span></li>'
        )
        print(f"{key}: {duration} ms")
    html = (HERE / "player.html").read_text(encoding="utf-8")
    for key, value in {
        "title": escape(title), "rows": "\n".join(rows), "repeat_label": escape(repeat_label),
        "repeat_count": repeat_count, "repeat_interval": repeat_interval,
    }.items():
        html = html.replace(f"{{{{{key}}}}}", str(value))
    html = html.replace("/* AUDIO_DATA */", json.dumps(previews))
    output.write_text(html, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--export-double", action="store_true")
    mode.add_argument("--export-smooth-click", action="store_true")
    mode.add_argument("--clicks", action="store_true")
    args = parser.parse_args()
    if args.export_double:
        export_ogg(DOUBLE_PULSE, double_pulse())
    elif args.export_smooth_click:
        export_ogg(SMOOTH_CLICK, soften_attack(soft_press()), SMOOTH_CLICK_RMS)
    elif args.clicks:
        press = soft_press()
        cues = {
            "soft": ("Мягкое нажатие", "Оригинал из первой подборки.", press, 0.075),
            "quiet": ("Тише", "Тот же звук, примерно на 3,5 дБ тише.", press, 0.050),
            "smooth": ("Плавнее", "Уровень как у «Тише», с более мягким началом.",
                       soften_attack(press), SMOOTH_CLICK_RMS),
            "reference": ("Прежний клик", "Исходный звук обычной кнопки в Project Y.",
                          decode_audio(SOUNDS / "ui/pda_tab.ogg"), 0.105),
        }
        render_player(CLICK_PAGE, "Клик интерфейса", cues, "Серия ×5", 5, 180)
    else:
        cues = {
            "impulse": ("Импульс", "Один глухой короткий тон.", impulse(), 0.105),
            "double": ("Двойной сигнал", "Два приглушённых тона, второй ниже и тише.", double_pulse(), 0.105),
            "radio": ("Радиоприём", "Мягкий шорох приёмника с низким тоном.", radio(), 0.105),
            "reference": ("Прежний звук", "Исходный сигнал HUD-карточки.",
                          decode_audio(SOUNDS / "notification/terminal_note.ogg"), 0.105),
        }
        render_player(NOTIFICATION_PAGE, "Звук уведомления ПДА", cues, "Повтор ×3", 3, 570)


if __name__ == "__main__":
    main()
