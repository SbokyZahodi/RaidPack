"""Cap the imported Stalcraft armor atlases at a maximum texture size.

The 2019 suit converter builds one atlas per suit from several material maps.
Several atlases came out 4096 px wide, which costs 32 MiB of VRAM per suit and
makes the mod jar almost a gigabyte. This tool downscales the installed
``texture.png`` files in place, using premultiplied alpha so transparent
cut-outs do not get dark fringes. UVs are normalized, so a uniform resize keeps
them valid.

The originals can be archived next to the project so the operation is
reversible; ``_dev/tools/restore-armor-textures-4k.ps1`` restores an archive.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import sys
from datetime import datetime, timezone
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
ARMOR_TEXTURES = (
    ROOT
    / "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/models/armor"
)


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def relative(path: Path) -> str:
    return path.relative_to(ROOT).as_posix()


def resized(image: Image.Image, cap: int) -> Image.Image:
    if image.mode != "RGBA":
        image = image.convert("RGBA")
    scale = cap / max(image.size)
    size = (
        max(1, round(image.width * scale)),
        max(1, round(image.height * scale)),
    )
    if image.getchannel("A").getextrema() == (255, 255):
        # Fully opaque: no alpha weighting is needed and RGB resampling is faster.
        return image.convert("RGB").resize(size, Image.Resampling.LANCZOS).convert("RGBA")
    # RGBa is premultiplied; converting back afterwards avoids dark fringes.
    return image.convert("RGBa").resize(size, Image.Resampling.LANCZOS).convert("RGBA")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cap", type=int, default=2048, help="Maximum side in pixels (default: 2048).")
    parser.add_argument("--armor-dir", type=Path, default=ARMOR_TEXTURES, help="Directory with <suit>/texture.png.")
    parser.add_argument(
        "--backup-dir",
        type=Path,
        help="Archive originals here (files/ + manifest.json + RESTORE.md). Must not exist yet.",
    )
    parser.add_argument("--only", nargs="+", metavar="SUIT", help="Limit to these suit directory names.")
    parser.add_argument("--dry-run", action="store_true", help="Report what would change without writing.")
    parser.add_argument("--verbose", action="store_true", help="Print every processed file.")
    args = parser.parse_args()

    if args.cap < 64:
        raise SystemExit("--cap must be at least 64 px")
    armor_dir = args.armor_dir.resolve()
    if not armor_dir.is_dir():
        raise SystemExit(f"Armor texture directory not found: {armor_dir}")

    paths = sorted(armor_dir.glob("*/texture.png"))
    if args.only:
        wanted = set(args.only)
        paths = [path for path in paths if path.parent.name in wanted]
        missing = wanted - {path.parent.name for path in paths}
        if missing:
            raise SystemExit(f"Unknown suit(s): {', '.join(sorted(missing))}")

    targets: list[tuple[Path, tuple[int, int]]] = []
    for path in paths:
        with Image.open(path) as image:
            size = image.size
            if max(size) <= args.cap:
                continue
            targets.append((path, size))

    if not targets:
        print(f"No armor atlases larger than {args.cap}px under {armor_dir}")
        return 0

    before_bytes = sum(path.stat().st_size for path, _ in targets)
    expected: list[tuple[Path, tuple[int, int], tuple[int, int]]] = []
    for path, size in targets:
        scale = args.cap / max(size)
        new_size = (max(1, round(size[0] * scale)), max(1, round(size[1] * scale)))
        expected.append((path, size, new_size))

    print(f"Armor atlases over {args.cap}px: {len(targets)} of {len(paths)}")
    print(f"Original PNG bytes: {before_bytes / (1024 * 1024):.1f} MiB")
    if args.dry_run:
        for path, size, new_size in expected:
            print(f"  {relative(path)}: {size[0]}x{size[1]} -> {new_size[0]}x{new_size[1]}")
        return 0

    if args.backup_dir:
        backup_dir = args.backup_dir.resolve()
        if backup_dir.exists():
            raise SystemExit(f"Backup directory already exists: {backup_dir}")
        files_root = backup_dir / "files"
        manifest = {
            "created": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "cap": args.cap,
            "source": relative(armor_dir),
            "file_count": len(targets),
            "files": [],
        }
        for path, size in targets:
            source = path
            destination = files_root / relative(path)
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, destination)
            manifest["files"].append(
                {
                    "path": relative(path),
                    "width": size[0],
                    "height": size[1],
                    "bytes": source.stat().st_size,
                    "sha256": sha256(source),
                }
            )
        backup_dir.mkdir(parents=True, exist_ok=True)
        (backup_dir / "manifest.json").write_text(
            json.dumps(manifest, indent=2) + "\n", encoding="utf8"
        )
        (backup_dir / "RESTORE.md").write_text(
            "# Armor textures backup\n\n"
            f"Originals of the {len(targets)} armor atlases before the "
            f"{args.cap}px downscale.\n\n"
            "Restore (Minecraft must be closed):\n\n"
            "```powershell\n"
            "powershell -NoProfile -ExecutionPolicy Bypass -File "
            "_dev\\tools\\restore-armor-textures-4k.ps1 "
            f"-BackupDir \"{backup_dir}\"\n"
            "```\n\n"
            "The script verifies every SHA-256 from `manifest.json` before and after the copy.\n\n"
            "After restoring, rebuild and deploy with `_dev\\build-mod.bat` while Minecraft is closed.\n",
            encoding="utf8",
        )
        print(f"Backup: {backup_dir}")

    changed = 0
    after_bytes = 0
    sizes_after: dict[tuple[int, int], int] = {}
    for path, size in targets:
        with Image.open(path) as image:
            new_image = resized(image, args.cap)
        tmp = path.with_name(path.name + ".tmp")
        new_image.save(tmp, format="PNG", optimize=True)
        os.replace(tmp, path)
        with Image.open(path) as check:
            if check.size != new_image.size or max(check.size) > args.cap:
                raise SystemExit(f"Unexpected result for {path}: {check.size}")
        after_bytes += path.stat().st_size
        sizes_after[new_image.size] = sizes_after.get(new_image.size, 0) + 1
        changed += 1
        if args.verbose:
            print(
                f"  {relative(path)}: {size[0]}x{size[1]} -> "
                f"{new_image.size[0]}x{new_image.size[1]} "
                f"({path.stat().st_size / (1024 * 1024):.2f} MiB)"
            )

    # Count skipped files towards the final estimate.
    for path in paths:
        if all(path != target[0] for target in targets):
            after_bytes += path.stat().st_size

    print(f"Changed: {changed}; skipped (already <= {args.cap}px): {len(paths) - changed}")
    print(f"PNG bytes: {before_bytes / (1024 * 1024):.1f} -> "
          f"{after_bytes / (1024 * 1024):.1f} MiB for all {len(paths)} atlases")
    print("Sizes after: " + ", ".join(f"{w}x{h}: {count}" for (w, h), count in sorted(sizes_after.items())))
    return 0


if __name__ == "__main__":
    sys.exit(main())
