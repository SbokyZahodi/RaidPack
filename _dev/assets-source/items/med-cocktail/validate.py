"""Validate exported Med Cocktail assets and optionally install them into runtime mods."""

from __future__ import annotations

import argparse
import json
import shutil
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
TEX = OUT / "textures"
ROOT = HERE.parents[3]

MED_ASSETS = ROOT / "mods/07-project-y-medical/src/main/resources/assets/examplemod"
CONTENT_MODELS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/models/item"

REQUIRED_TEXTURES = ("shell", "metal", "rubber", "fluid", "details")
PARTS = ("body", "plunger", "dose", "full")


def validate_obj(obj_path: Path, mtl_path: Path):
    positions, uvs, normals, colors = [], [], [], []
    faces = []
    used_materials = set()
    obj_names = set()
    current = None
    for line in obj_path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        tag = bits[0]
        if tag == "o":
            name = " ".join(bits[1:])
            assert name not in obj_names, f"{obj_path.name}: duplicate OBJ object {name}"
            obj_names.add(name)
        elif tag == "v":
            positions.append([float(v) for v in bits[1:4]])
        elif tag == "vt":
            uvs.append([float(v) for v in bits[1:3]])
        elif tag == "vn":
            normals.append([float(v) for v in bits[1:4]])
        elif tag == "vc":
            colors.append([float(v) for v in bits[1:4]])
        elif tag == "usemtl":
            current = " ".join(bits[1:])
            used_materials.add(current)
        elif tag == "f":
            idx = []
            for tok in bits[1:]:
                p = tok.split("/")
                idx.append(tuple(int(v) - 1 for v in p))
            faces.append((current, idx))

    positions = np.asarray(positions)
    uvs = np.asarray(uvs)
    normals = np.asarray(normals)
    colors = np.asarray(colors)
    assert len(positions) and len(uvs) and len(normals) and len(colors), f"{obj_path.name}: empty arrays"
    assert positions.min() >= -1e-5 and positions.max() <= 1.0 + 1e-5, (
        f"{obj_path.name}: positions out of 0..1: {positions.min()}..{positions.max()}")
    assert uvs.min() >= -1e-5 and uvs.max() <= 1.0 + 1e-5, (
        f"{obj_path.name}: UVs out of 0..1: {uvs.min()}..{uvs.max()}")
    assert colors.min() >= -1e-5 and colors.max() <= 1.0 + 1e-5, (
        f"{obj_path.name}: vertex colors out of 0..1")
    lengths = np.linalg.norm(normals, axis=1)
    assert np.allclose(lengths, 1.0, atol=2e-3), f"{obj_path.name}: non-unit normals"
    for _, idx in faces:
        assert 3 <= len(idx) <= 4
        for vi, ti, ni, ci in idx:
            assert 0 <= vi < len(positions)
            assert 0 <= ti < len(uvs)
            assert 0 <= ni < len(normals)
            assert 0 <= ci < len(colors)

    declared = set()
    cur_mtl = None
    for line in mtl_path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "newmtl":
            cur_mtl = " ".join(bits[1:])
            declared.add(cur_mtl)
        elif bits[0] == "map_Kd":
            tex_name = bits[-1].split("/")[-1]
            assert (TEX / f"{tex_name}.png").exists(), f"Missing texture {tex_name}.png"
    missing = used_materials - declared
    assert not missing, f"{obj_path.name}: undeclared materials {missing}"


def validate_all():
    for tex in REQUIRED_TEXTURES:
        p = TEX / f"{tex}.png"
        assert p.exists(), f"Missing {p}"
        Image.open(p).verify()

    icon = TEX / "med_cocktail_icon.png"
    assert icon.exists(), f"Missing {icon}"
    with Image.open(icon) as im:
        assert im.size == (128, 128), f"Expected 128x128 icon, got {im.size}"
        assert im.mode == "RGBA", f"Expected RGBA icon, got {im.mode}"

    for part in PARTS:
        obj = OUT / f"med_cocktail_{part}.obj"
        mtl = OUT / f"med_cocktail_{part}.mtl"
        jsn = OUT / f"med_cocktail_{part}.json"
        validate_obj(obj, mtl)
        data = json.loads(jsn.read_text(encoding="utf-8"))
        assert data["loader"] == "forge:obj"
        assert data["model"] == f"examplemod:models/item/medical/med_cocktail_{part}.obj"

    item_json = json.loads((OUT / "med_cocktail.json").read_text(encoding="utf-8"))
    assert item_json["loader"] == "forge:separate_transforms"
    assert item_json["base"]["loader"] == "forge:obj"
    assert item_json["perspectives"]["gui"]["textures"]["layer0"] == "examplemod:item/med_cocktail_icon"
    print("Validation passed: OBJ bounds, UVs, normals, vertex colors, MTL, JSON and 128x128 icon.")


def install_runtime():
    assert MED_ASSETS.exists(), f"Missing target assets dir: {MED_ASSETS}"
    assert CONTENT_MODELS.exists(), f"Missing target content models dir: {CONTENT_MODELS}"
    tex_dst = MED_ASSETS / "textures/item/med_cocktail"
    tex_dst.mkdir(parents=True, exist_ok=True)
    for tex in REQUIRED_TEXTURES:
        shutil.copy2(TEX / f"{tex}.png", tex_dst / f"{tex}.png")
    shutil.copy2(TEX / "med_cocktail_icon.png", MED_ASSETS / "textures/item/med_cocktail_icon.png")

    med_models = MED_ASSETS / "models/item/medical"
    med_models.mkdir(parents=True, exist_ok=True)
    for part in PARTS:
        shutil.copy2(OUT / f"med_cocktail_{part}.obj", med_models / f"med_cocktail_{part}.obj")
        shutil.copy2(OUT / f"med_cocktail_{part}.mtl", med_models / f"med_cocktail_{part}.mtl")
        if part in ("body", "plunger", "dose"):
            shutil.copy2(OUT / f"med_cocktail_{part}.json", med_models / f"med_cocktail_{part}.json")

    shutil.copy2(OUT / "med_cocktail.json", MED_ASSETS / "models/item/med_cocktail.json")

    # Mutagen items previously used "parent": "examplemod:item/med_cocktail", which cannot
    # inherit forge:separate_transforms / forge:obj geometry in Forge 1.20.1.
    for mutagen in ("mutagen_protection.json", "mutagen_mobility.json"):
        target = CONTENT_MODELS / mutagen
        if target.exists():
            shutil.copy2(OUT / "med_cocktail.json", target)

    print("Installed runtime models, textures, and GUI icon into mods/07-project-y-medical and mutagen items.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--install", action="store_true", help="Copy validated assets into runtime mod resources")
    args = parser.parse_args()
    validate_all()
    if args.install:
        install_runtime()


if __name__ == "__main__":
    main()
