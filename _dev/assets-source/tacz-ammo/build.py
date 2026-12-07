"""Export authored per-caliber images as a deterministic TaCZ icon pack.

Requires Python 3 and Pillow. No game, model renderer, or API calls are made.
"""

from __future__ import annotations

import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
import tempfile
import zipfile

from PIL import Image, ImageEnhance


SOURCE_ROOT = Path(__file__).resolve().parent
PROJECT_ROOT = SOURCE_ROOT.parents[2]
DEFAULT_OUTPUT = PROJECT_ROOT / "_dev/modpack/overrides/tacz/00_project_y_ammo_boxes.zip"
SLOT_PREFIX = "assets/tacz/textures/ammo/slot/"
# The photoreal sources are lit for close viewing. In a 16-pixel item slot and
# on the dark graphite UI the cartons turn into muddy brown patches, so the
# export lifts the midtones, restores saturation and keeps the cream labels
# bright. The pass is deterministic and never touches the authored sources.
LEGIBILITY_GAMMA = 1.30
LEGIBILITY_CONTRAST = 1.08
LEGIBILITY_BRIGHTNESS = 1.05
LEGIBILITY_SATURATION = 1.25
ICON_FILL = 228
EXPECTED_IDS = frozenset(
    "12g 20x82 22wmr 30_06 308 338 357mag 40mm 45acp 45_70 46x30 "
    "500mag 50ae 50bmg 545x39 556x45 57x28 58x42 68x51fury 762x25 "
    "762x39 762x54 792x57 9mm rpg_rocket".split()
)


def read_manifest() -> dict:
    manifest = json.loads((SOURCE_ROOT / "calibers.json").read_text(encoding="utf-8"))
    if manifest["schema"] != 1 or manifest["icon_size"] != 256:
        raise ValueError("Unsupported ammo-icon manifest format")
    ids = [item["id"] for item in manifest["items"]]
    if len(set(ids)) != len(ids) or set(ids) != EXPECTED_IDS:
        raise ValueError("Manifest must define all 25 TaCZ calibers exactly once")
    for item in manifest["items"]:
        if not re.fullmatch(r"[a-z0-9_]+", item["id"]):
            raise ValueError(f"Invalid ammo ID: {item['id']}")
        path = (SOURCE_ROOT / item["source"]).resolve()
        if not path.is_relative_to(SOURCE_ROOT) or not path.is_file():
            raise ValueError(f"Missing or invalid authored source: {item['source']}")
    return manifest


def legibility_lut() -> list[int]:
    values = []
    for value in range(256):
        normalized = (value / 255.0) ** (1.0 / LEGIBILITY_GAMMA)
        normalized = (normalized - 0.5) * LEGIBILITY_CONTRAST + 0.5
        normalized = min(1.0, max(0.0, normalized) * LEGIBILITY_BRIGHTNESS)
        values.append(round(normalized * 255))
    return values


def enhance_legibility(subject: Image.Image) -> Image.Image:
    """Brighten a cut-out box without clipping the printed label or brass."""
    red, green, blue, alpha = subject.split()
    rgb = Image.merge("RGB", (red, green, blue))
    rgb = rgb.point(legibility_lut() * 3)
    rgb = ImageEnhance.Color(rgb).enhance(LEGIBILITY_SATURATION)
    red, green, blue = rgb.split()
    return Image.merge("RGBA", (red, green, blue, alpha))


def icon_bytes(source: Path, size: int) -> bytes:
    with Image.open(source) as image:
        image.load()
        if image.mode != "RGBA":
            raise ValueError(f"Source must have authored RGBA transparency: {source}")
        alpha = image.getchannel("A")
        if alpha.getextrema()[0] != 0:
            raise ValueError(f"Source has no transparent background: {source}")
        # Ignore almost invisible alpha noise when finding the object bounds.
        bounds = alpha.point(lambda a: 255 if a > 16 else 0).getbbox()
        if bounds is None:
            raise ValueError(f"Source is empty: {source}")
        subject = enhance_legibility(image.crop(bounds))
        # Consistent envelope for inventory icons without distorting silhouettes.
        # Pillow resizes RGBA with premultiplied alpha to avoid dark fringes.
        subject.thumbnail((ICON_FILL, ICON_FILL), Image.Resampling.LANCZOS)
        canvas = Image.new("RGBA", (size, size))
        canvas.alpha_composite(subject, ((size - subject.width) // 2, (size - subject.height) // 2))
        output = BytesIO()
        canvas.save(output, "PNG", optimize=True)
        return output.getvalue()


def verify_pack(path: Path, manifest: dict) -> None:
    expected = {SLOT_PREFIX + item["id"] + ".png" for item in manifest["items"]}
    hashes: set[bytes] = set()
    with zipfile.ZipFile(path) as archive:
        if archive.testzip() is not None:
            raise ValueError("Corrupt ammo icon ZIP")
        names = archive.namelist()
        if len(names) != len(set(names)) or set(names) != expected | {"gunpack.meta.json"}:
            raise ValueError("Unexpected or duplicate pack entries")
        if json.loads(archive.read("gunpack.meta.json")) != {"namespace": "tacz"}:
            raise ValueError("Incorrect gun pack namespace")
        for name in sorted(expected):
            data = archive.read(name)
            with Image.open(BytesIO(data)) as icon:
                icon.load()
                if icon.mode != "RGBA" or icon.size != (256, 256):
                    raise ValueError(f"Invalid slot image: {name}")
                bounds = icon.getchannel("A").getbbox()
                if bounds is None or min(bounds[:2]) < 12 or max(bounds[2:]) > 244:
                    raise ValueError(f"Empty or clipped icon: {name}")
                digest = hashlib.sha256(icon.tobytes()).digest()
            if digest in hashes:
                raise ValueError(f"Calibers share an identical icon: {name}")
            hashes.add(digest)
    print(f"Verified {len(expected)} unique RGBA ammo icons, 256x256, transparent margins and valid TaCZ namespace.")


def build(output: Path, manifest: dict) -> None:
    entries = {"gunpack.meta.json": b'{"namespace":"tacz"}\n'}
    for item in manifest["items"]:
        entries[SLOT_PREFIX + item["id"] + ".png"] = icon_bytes(
            SOURCE_ROOT / item["source"], manifest["icon_size"]
        )
    output.parent.mkdir(parents=True, exist_ok=True)
    # Validate a complete new ZIP before replacing the working resource pack.
    with tempfile.NamedTemporaryFile(prefix="ammo-icons-", suffix=".zip", dir=output.parent, delete=False) as handle:
        staged = Path(handle.name)
    try:
        with zipfile.ZipFile(staged, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
            for name, data in sorted(entries.items()):
                info = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.create_system = 3
                info.external_attr = 0o644 << 16
                archive.writestr(info, data, compresslevel=9)
        verify_pack(staged, manifest)
        staged.replace(output)
    finally:
        staged.unlink(missing_ok=True)
    print(f"Created {output}")
    print(f"SHA-256 {hashlib.sha256(output.read_bytes()).hexdigest()}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-zip", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--verify-only", action="store_true", help="Check an existing pack without writing files")
    args = parser.parse_args()
    manifest = read_manifest()
    if args.verify_only:
        verify_pack(args.output_zip, manifest)
    else:
        build(args.output_zip, manifest)


if __name__ == "__main__":
    main()
