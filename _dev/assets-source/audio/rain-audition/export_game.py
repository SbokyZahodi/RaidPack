"""Export the approved recordings as positional and close-up mono Vorbis clips."""

import subprocess

import numpy as np

from build import HERE, RATE, cloth_drops, decode, fades, frames, gain


DESTINATION = HERE.parents[3] / "mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/weather"


def export(name, clip, rms_db, peak_db):
    rms_gain = gain(rms_db) / np.sqrt(np.mean(clip**2))
    peak_gain = gain(peak_db) / np.max(np.abs(clip))
    clip = clip * min(rms_gain, peak_gain)
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", str(RATE),
        "-ac", "1", "-i", "pipe:0", "-c:a", "libvorbis", "-q:a", "5",
        str(DESTINATION / f"{name}.ogg"),
    ], input=clip.astype("<f4").tobytes(), check=True)


def main():
    DESTINATION.mkdir(parents=True, exist_ok=True)
    boots = decode("puddlewalk.mp3", 1, "highpass=f=55")
    contacts = ((0.055, 0.41), (0.62, 0.99), (1.29, 1.68), (1.83, 2.19),
                (2.31, 2.77), (3.44, 3.86), (4.15, 4.56), (4.74, 5.18))
    for index, (start, end) in enumerate(contacts, 1):
        clip = fades(boots[frames(start):frames(end)].copy(), 0.014, 0.065)
        export(f"wet_step_{index}", clip, rms_db=-33, peak_db=-9)

    for index, clip in enumerate(cloth_drops(), 1):
        export(f"armor_drop_{index}", clip, rms_db=-32, peak_db=-13)


if __name__ == "__main__":
    main()
