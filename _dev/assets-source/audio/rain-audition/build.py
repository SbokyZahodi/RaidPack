"""Cut and mix the field recordings listed in recordings/sources.md.

Run with `py -3 _dev/assets-source/audio/rain-audition/build.py`.
Requires NumPy and ffmpeg. Only writes the three audition tracks.
"""

from pathlib import Path
import subprocess

import numpy as np


HERE = Path(__file__).resolve().parent
RECORDINGS = HERE / "recordings"
RATE = 44_100
CLOTH_CREDIT = (
    "splash_drops.aif by erpe, CC BY 4.0 "
    "(https://creativecommons.org/licenses/by/4.0/), "
    "https://freesound.org/people/erpe/sounds/162424/. "
    "Rearranged, filtered and mixed with rain-on-tent-01.flac by pbimal (CC0)."
)


def gain(db):
    return 10 ** (db / 20)


def frames(seconds):
    return round(seconds * RATE)


def decode(name, channels, audio_filter):
    data = subprocess.check_output([
        "ffmpeg", "-v", "error", "-i", str(RECORDINGS / name), "-af", audio_filter,
        "-ar", str(RATE), "-ac", str(channels), "-f", "f32le", "pipe:1",
    ])
    return np.frombuffer(data, dtype="<f4").astype(float).reshape(-1, channels)


def fades(samples, fade_in, fade_out):
    first, last = frames(fade_in), frames(fade_out)
    samples[:first] *= np.linspace(0, 1, first)[:, None]
    samples[-last:] *= np.linspace(1, 0, last)[:, None]
    return samples


def at_peak(samples, db):
    return samples * (gain(db) / np.max(np.abs(samples)))


def at_rms(samples, db):
    return samples * (gain(db) / np.sqrt(np.mean(samples**2)))


def cloth_drops():
    fabric = decode("drops-on-cloth.mp3", 1, "highpass=f=95,lowpass=f=5100")
    drops = []
    for onset in (0.08, 1.07, 2.09, 3.06, 4.07, 5.09, 6.06):
        clip = fabric[frames(onset - 0.045):frames(onset + 0.20)].copy()
        drops.append(fades(clip, 0.012, 0.046))

    return drops


def rain_on_cloth():
    drops = cloth_drops()
    tent = decode("rain-on-tent.flac", 1, "highpass=f=130,lowpass=f=4600")
    tent = at_rms(tent[:frames(8.9)], -37)
    result = np.repeat(tent, 2, axis=1)
    # Foreground beads are individual recordings of water landing on fabric.
    # Place them around the shoulders, with the original rain as the quiet bed.
    for at, index, level, pan in (
        (0.45, 0, -25, -0.22), (0.78, 4, -19, 0.12), (1.38, 1, -24, 0.24),
        (1.82, 5, -25, -0.18), (1.96, 2, -18, 0.19), (2.43, 3, -23, -0.26),
        (2.94, 6, -20, -0.11), (3.16, 0, -26, 0.14), (3.91, 4, -21, 0.28),
        (4.27, 1, -25, -0.12), (4.79, 3, -20, 0.16), (4.88, 5, -24, -0.25),
        (5.46, 2, -21, 0.08), (5.73, 1, -29, -0.22), (6.24, 6, -19, 0.18),
        (6.58, 4, -26, -0.16), (7.07, 0, -24, 0.26), (7.63, 5, -20, -0.12),
        (7.89, 2, -26, 0.16), (8.35, 3, -25, -0.14),
    ):
        clip = at_peak(drops[index], level) * np.sqrt((1 - pan, 1 + pan))
        start = frames(at)
        result[start:start + len(clip)] += clip
    return fades(result, 0.15, 0.32)


def encode(name, samples, title, credit):
    peak = np.max(np.abs(samples))
    if not np.all(np.isfinite(samples)) or not 0 < peak < 0.89:
        raise ValueError(f"Invalid signal for {name}, peak {peak:.3f}")
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", str(samples.shape[1]), "-i", "pipe:0", "-c:a", "libmp3lame",
        "-q:a", "2", "-metadata", f"title={title}", "-metadata", f"comment={credit}",
        str(HERE / f"{name}.mp3"),
    ], input=samples.astype("<f4").tobytes(), check=True)


def main():
    # Catch the occasional loud splash so quiet steps remain audible in the preview.
    limiter = "attack=1:release=35:level=false:latency=true"
    puddle = decode("puddlewalk.mp3", 2, f"highpass=f=55,alimiter=limit=0.14:{limiter}")
    puddle = at_peak(fades(puddle, 0.045, 0.26), -6.5)
    encode("field-wet-footsteps", puddle, "Footsteps through a puddle",
           "puddlewalk.wav by j1987 (CC0), https://freesound.org/people/j1987/sounds/106395/.")

    cloth = rain_on_cloth()
    encode("field-cloth-raindrops", cloth, "Raindrops on fabric", CLOTH_CREDIT)

    scene = decode("outdoor-walk.flac", 2, f"highpass=f=65,alimiter=limit=0.24:{limiter}")
    scene = at_peak(fades(scene, 0.27, 0.52), -7)
    scene[frames(0.35):frames(0.35) + len(cloth)] += cloth * gain(-6.5)
    encode("field-rain-and-steps", scene, "Walking in the rain",
           "Boots in rain by Felix Blume (CC0), "
           "https://freesound.org/people/felix.blume/sounds/638843/. " + CLOTH_CREDIT)


if __name__ == "__main__":
    main()
