"""Mono food-use recordings built to the in-game use length.

Originals live in sources/ and are listed in sources.json. Output is the
runtime set under 05-project-y-content. Requires ffmpeg.

Bread and sausage are montages, not straight trims. Their originals open with
loud handling noise well before the first bite, so playing the recording from
the application start put crunching ahead of the item reaching the mouth. The
bite clusters are cut at their own onset and re-placed on the authored contact
times of FoodUseMotion (bread 1.60/2.18 s, sausage 1.96/3.38 s); the quiet
handling part stays a short softened lead-in. Every montage is measured after
encoding and fails the build if a contact has no crunch or something louder
sits in front of it.
"""
import hashlib
import argparse
import array
import math
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
SOURCES = HERE / "sources"
OUTPUT = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/sounds/food"

# Authored contacts: FoodUseMotion.BREAD_ITEM / SAUSAGE_ITEM bite stops.
BREAD_CONTACTS = (1.60, 2.18)
SAUSAGE_CONTACTS = (1.96, 3.38)

RECIPES = {
    "energy.ogg": ("energy_drink.ogg", "atrim=duration=4.80,afade=t=in:d=0.015,afade=t=out:st=4.35:d=0.45,asetpts=PTS-STARTPTS"),
    "stew.ogg": ("conserva_use.ogg", "atrim=duration=6.25,afade=t=in:d=0.015,afade=t=out:st=5.75:d=0.50,asetpts=PTS-STARTPTS"),
    "porridge.ogg": ("conserva_use.ogg", "atrim=start=1.72:end=6.0,asetpts=PTS-STARTPTS,afade=t=in:d=0.05,adelay=470:all=1,afade=t=out:st=4.4:d=0.35"),
}

# Montages: source, seconds, filter_complex, contacts that must land on a crunch.
# Each segment is trimmed at its own onset, so the shake of the recording keeps
# its internal shape while the whole cluster moves onto the authored contact.
MONTAKES = {
    # The two separated crunches leave time to take each galette out by hand.
    "irp.ogg": ("mfs_use_bread.ogg", 5.65, (2.05, 3.90),
                "[0:a]asplit=4[lead][one][two][tail];"
                "[lead]atrim=start=0:end=0.50,asetpts=PTS-STARTPTS,volume=-4dB,"
                "afade=t=in:d=0.03,afade=t=out:st=0.44:d=0.06,adelay=450:all=1[l1];"
                "[one]atrim=start=0.68:end=1.10,asetpts=PTS-STARTPTS,afade=t=in:d=0.008,"
                "afade=t=out:st=0.34:d=0.08,adelay=2030:all=1[o1];"
                "[two]atrim=start=1.63:end=2.25,asetpts=PTS-STARTPTS,afade=t=out:st=0.54:d=0.08,"
                "adelay=3880:all=1[t1];"
                "[tail]atrim=start=2.25:end=3.20,asetpts=PTS-STARTPTS,volume=-6dB,afade=t=in:d=0.05,"
                "afade=t=out:st=0.65:d=0.30,adelay=4500:all=1[x1];"
                "[l1][o1][t1][x1]amix=inputs=4:normalize=0,apad=whole_dur=5.65[out]"),
    "bread.ogg": ("mfs_use_bread.ogg", 3.75, BREAD_CONTACTS,
                  "[0:a]asplit=4[lead][one][two][tail];"
                  # Soft handling lead-in: the source's own quiet opening, 4 dB down.
                  "[lead]atrim=start=0.00:end=0.50,asetpts=PTS-STARTPTS,volume=-4dB,"
                  "afade=t=in:d=0.03,afade=t=out:st=0.44:d=0.06,adelay=0:all=1[l1];"
                  # Bite 1: source 0.68-1.10 (crust breaks at 0.70) -> 1.58-2.00.
                  "[one]atrim=start=0.68:end=1.10,asetpts=PTS-STARTPTS,afade=t=in:d=0.008,"
                  "afade=t=out:st=0.34:d=0.08,adelay=1580:all=1[o1];"
                  # Bite 2: source 1.63-2.25 (fresh onset at 1.65) -> 2.16-2.78.
                  "[two]atrim=start=1.63:end=2.25,asetpts=PTS-STARTPTS,afade=t=out:st=0.54:d=0.08,"
                  "adelay=2160:all=1[t1];"
                  # Quiet chewing bed after the second bite, tucked under the stow.
                  "[tail]atrim=start=2.25:end=3.20,asetpts=PTS-STARTPTS,volume=-6dB,afade=t=in:d=0.05,"
                  "afade=t=out:st=0.65:d=0.30,adelay=2780:all=1[x1];"
                  "[l1][o1][t1][x1]amix=inputs=4:normalize=0,apad=whole_dur=3.75[out]"),
    "sausage.ogg": ("mfs_use_kolbasa.ogg", 3.85, SAUSAGE_CONTACTS,
                    "[0:a]asplit=3[lead][one][two];"
                    # Handling lead-in only: the wrapper shake is 10 dB down so the bite owns the attack.
                    "[lead]atrim=start=0.00:end=0.85,asetpts=PTS-STARTPTS,volume=-10dB,"
                    "afade=t=in:d=0.03,afade=t=out:st=0.70:d=0.12,adelay=0:all=1[l1];"
                    # Bite 1: source 1.96-2.45 (casing snaps at 2.00) -> 1.96-2.45.
                    "[one]atrim=start=1.96:end=2.45,asetpts=PTS-STARTPTS,afade=t=in:d=0.006,"
                    "afade=t=out:st=0.39:d=0.10,adelay=1960:all=1[o1];"
                    # Bite 2: the original's first crisp cluster (0.55-1.05) -> 3.33-3.83.
                    "[two]atrim=start=0.55:end=1.05,asetpts=PTS-STARTPTS,afade=t=in:d=0.01,"
                    "afade=t=out:st=0.42:d=0.08,adelay=3330:all=1[t1];"
                    "[l1][o1][t1]amix=inputs=3:normalize=0,apad=whole_dur=3.85[out]"),
}


def ffmpeg():
    return "ffmpeg"


def levels(path, rate=22050, window=441):
    """Half-overlapped RMS per window, in dB, plus the step between frames."""
    raw = subprocess.run([ffmpeg(), "-v", "error", "-i", str(path), "-ac", "1",
                          "-ar", str(rate), "-f", "f32le", "-"],
                         capture_output=True, check=True).stdout
    samples = array.array('f')
    samples.frombytes(raw[:len(raw) - len(raw) % 4])
    hop = window // 2
    frames = []
    for start in range(0, max(0, len(samples) - window), hop):
        block = samples[start:start + window]
        frames.append(20.0 * math.log10((sum(v * v for v in block) / window) ** .5 + 1e-7))
    return frames, hop / float(rate)


def peak(frames, step, begin, end):
    hits = [f for i, f in enumerate(frames) if begin <= i * step < end]
    return max(hits) if hits else -140.0


def check_contacts(path, contacts):
    """Fails when a contact has no fresh attack or the item rattles before it."""
    frames, step = levels(path)
    for contact in contacts:
        before = peak(frames, step, contact - 0.12, contact - 0.03)
        after = peak(frames, step, contact + 0.02, contact + 0.14)
        if after - before < 9.0:
            raise SystemExit(f"{path.name}: no bite attack at {contact:.2f}s "
                             f"({before:.1f} dB -> {after:.1f} dB)")
        print(f"  {path.name} contact {contact:.2f}s: {before:.1f} -> {after:.1f} dB "
              f"(+{after - before:.1f} dB attack)")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--kitchen-only', action='store_true', help='Keep the original four runtime clips unchanged')
    args = parser.parse_args()
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for target, (source, filters) in RECIPES.items():
        if args.kitchen_only and target != 'porridge.ogg': continue
        original = SOURCES / source
        if not original.is_file():
            raise SystemExit(f"Missing source: {original}")
        destination = OUTPUT / target
        subprocess.run([
            ffmpeg(), "-y", "-v", "error", "-i", str(original),
            "-af", filters, "-ac", "1", "-ar", "44100",
            "-c:a", "libvorbis", "-q:a", "5", str(destination),
        ], check=True)
        digest = hashlib.sha256(original.read_bytes()).hexdigest()
        print(f"{target} <= {source} {digest}")

    for target, (source, seconds, contacts, filters) in MONTAKES.items():
        if args.kitchen_only: continue
        original = SOURCES / source
        if not original.is_file():
            raise SystemExit(f"Missing source: {original}")
        destination = OUTPUT / target
        subprocess.run([
            ffmpeg(), "-y", "-v", "error", "-i", str(original),
            "-filter_complex", filters, "-map", "[out]",
            "-t", f"{seconds:g}", "-ac", "1", "-ar", "44100",
            "-c:a", "libvorbis", "-q:a", "5", str(destination),
        ], check=True)
        digest = hashlib.sha256(original.read_bytes()).hexdigest()
        print(f"{target} <= {source} {digest}")
        check_contacts(destination, contacts)

    # Only the two swallows: a cup has no can tab or opening phase.
    subprocess.run([
        ffmpeg(), "-y", "-v", "error", "-i", str(SOURCES / "energy_drink.ogg"),
        "-filter_complex",
        "[0:a]asplit=2[a][b];[a]atrim=start=2.90:end=3.35,asetpts=PTS-STARTPTS,afade=t=in:d=0.03,afade=t=out:st=0.40:d=0.05,adelay=1220:all=1[a1];"
        "[b]atrim=start=3.68:end=4.10,asetpts=PTS-STARTPTS,afade=t=in:d=0.03,afade=t=out:st=0.37:d=0.05,adelay=2640:all=1[b1];"
        "[a1][b1]amix=inputs=2:normalize=0,apad=whole_dur=4[out]",
        "-map", "[out]", "-t", "4", "-ac", "1", "-ar", "44100", "-c:a", "libvorbis", "-q:a", "5", str(OUTPUT / "tea.ogg")
    ], check=True)


if __name__ == "__main__":
    main()
