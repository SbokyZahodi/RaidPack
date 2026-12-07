"""Synthesize the original raid arrival music cue (Python 3, NumPy, ffmpeg)."""

from pathlib import Path
import subprocess

import numpy as np


RATE = 44100
DURATION = 3.4
OUTPUT = Path(__file__).resolve().parents[4] / (
    "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/ambient/raid_arrival.ogg"
)


def ease(value):
    value = np.clip(value, 0, 1)
    return value * value * (3 - 2 * value)


def delay(signal, seconds):
    samples = round(seconds * RATE)
    return np.pad(signal[:-samples], (samples, 0))


def main():
    time = np.arange(round(RATE * DURATION)) / RATE
    age = np.maximum(time - 0.25, 0)
    tau = 2 * np.pi

    # A low fifth swells in as the title appears, without a sharp attack.
    chord = np.zeros_like(time)
    for frequency, gain, phase in ((73.42, 0.21, 0.2), (110, 0.16, 1.7), (146.83, 0.11, 0.5), (220, 0.06, 2.3)):
        drift = 0.17 * np.sin(tau * 0.64 * time + phase)
        chord += gain * np.sin(tau * frequency * time + phase + drift)
    chord *= ease(time / 0.52) * np.exp(-age / 0.95)

    # An inharmonic resonance gives the chord the color of a heavy steel plate.
    resonance = np.zeros_like(time)
    partials = ((127, 0.14, 0.62), (196, 0.095, 0.54), (283, 0.055, 0.42),
                (413, 0.037, 0.31), (639, 0.023, 0.19), (954, 0.008, 0.13))
    for frequency, gain, decay in partials:
        resonance += gain * np.sin(tau * frequency * age) * np.exp(-age / decay)
    resonance *= ease(age / 0.085)

    # Filtered air fills the attack, with small diffuse reflections in the tail.
    random = np.random.default_rng(1427)
    bins = np.fft.rfftfreq(len(time), 1 / RATE)
    spectrum = np.fft.rfft(random.standard_normal(len(time)))
    spectrum *= (1 - np.exp(-(bins / 170) ** 4)) * np.exp(-(bins / 840) ** 4)
    air = np.fft.irfft(spectrum, n=len(time))
    air *= 0.021 / air.std() * ease(time / 0.38) * np.exp(-age / 0.62)

    direct = chord + resonance + air
    left = direct + 0.16 * delay(resonance + air, 0.071) + 0.08 * delay(direct, 0.151)
    right = direct + 0.15 * delay(resonance + air, 0.093) + 0.09 * delay(direct, 0.193)
    stereo = np.column_stack((left, right)) * ease((DURATION - time) / 0.75)[:, None]
    stereo *= 0.47 / np.max(np.abs(stereo))

    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "f32le",
        "-ar", str(RATE), "-ac", "2", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5", str(OUTPUT),
    ], input=stereo.astype("<f4").tobytes(), check=True)


if __name__ == "__main__":
    main()
