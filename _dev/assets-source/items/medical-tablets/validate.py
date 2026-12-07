"""Validate tablet blister and pill OBJ/MTL/JSON/PNG assets and install into runtime mod."""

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
TABLET_IDS = ("caffeine_tablets", "antirad_tablets", "bio_sorbent_tablets", "psi_blocker_tablets")
PILL_IDS = ("medkit",) + TABLET_IDS
COMMON_TEX = ("foil", "pvc", "pill")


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
            idx = [tuple(int(v) - 1 for v in tok.split("/")) for tok in bits[1:]]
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
    for line in mtl_path.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "newmtl":
            declared.add(" ".join(bits[1:]))
        elif bits[0] == "map_Kd":
            stem = bits[-1].split("/")[-1]
            assert (TEX / f"{stem}.png").exists(), f"Missing texture {stem}.png"
    missing = used_materials - declared
    assert not missing, f"{obj_path.name}: undeclared materials {missing}"


def validate_all():
    for name in COMMON_TEX:
        p = TEX / f"{name}.png"
        assert p.exists(), f"Missing {p}"
        Image.open(p).verify()

    for item_id in TABLET_IDS:
        prefix = "caffeine" if item_id == "caffeine_tablets" else item_id
        det = TEX / f"{item_id}_details.png"
        assert det.exists(), f"Missing {det}"
        Image.open(det).verify()

        icon = TEX / f"{item_id}_icon.png"
        assert icon.exists(), f"Missing {icon}"
        with Image.open(icon) as im:
            assert im.size == (128, 128) and im.mode == "RGBA"

        for part in ("body", "cell", "body_left", "cell_left"):
            name = f"{prefix}_blister_{part}"
            validate_obj(OUT / f"{name}.obj", OUT / f"{name}.mtl")
            data = json.loads((OUT / f"{name}.json").read_text(encoding="utf-8"))
            assert data["loader"] == "forge:obj"
            assert data["model"] == f"examplemod:models/item/medical/{name}.obj"

        validate_obj(OUT / f"{item_id}_blister_full.obj", OUT / f"{item_id}_blister_full.mtl")
        item_json = json.loads((OUT / f"{item_id}.json").read_text(encoding="utf-8"))
        assert item_json["loader"] == "forge:separate_transforms"
        assert item_json["base"]["loader"] == "forge:obj"
        assert item_json["perspectives"]["gui"]["textures"]["layer0"] == f"examplemod:item/{item_id}_icon"

    for pill_id in PILL_IDS:
        name = f"{pill_id}_pill"
        validate_obj(OUT / f"{name}.obj", OUT / f"{name}.mtl")
        data = json.loads((OUT / f"{name}.json").read_text(encoding="utf-8"))
        assert data["loader"] == "forge:obj"

    print("Validation passed: all 4 tablet blisters, loose pills, textures, and 128x128 icons.")


def install_runtime():
    assert MED_ASSETS.exists(), f"Missing target assets dir: {MED_ASSETS}"
    tex_dst = MED_ASSETS / "textures/item/medical_tablets"
    tex_dst.mkdir(parents=True, exist_ok=True)
    for name in COMMON_TEX:
        shutil.copy2(TEX / f"{name}.png", tex_dst / f"{name}.png")
    for item_id in TABLET_IDS:
        shutil.copy2(TEX / f"{item_id}_details.png", tex_dst / f"{item_id}_details.png")
        shutil.copy2(TEX / f"{item_id}_icon.png", MED_ASSETS / f"textures/item/{item_id}_icon.png")

    med_models = MED_ASSETS / "models/item/medical"
    med_models.mkdir(parents=True, exist_ok=True)
    for item_id in TABLET_IDS:
        prefix = "caffeine" if item_id == "caffeine_tablets" else item_id
        for part in ("body", "cell", "body_left", "cell_left"):
            name = f"{prefix}_blister_{part}"
            shutil.copy2(OUT / f"{name}.obj", med_models / f"{name}.obj")
            shutil.copy2(OUT / f"{name}.mtl", med_models / f"{name}.mtl")
            shutil.copy2(OUT / f"{name}.json", med_models / f"{name}.json")
        shutil.copy2(OUT / f"{item_id}_blister_full.obj", med_models / f"{item_id}_blister_full.obj")
        shutil.copy2(OUT / f"{item_id}_blister_full.mtl", med_models / f"{item_id}_blister_full.mtl")
        shutil.copy2(OUT / f"{item_id}.json", MED_ASSETS / f"models/item/{item_id}.json")

    for pill_id in PILL_IDS:
        name = f"{pill_id}_pill"
        shutil.copy2(OUT / f"{name}.obj", med_models / f"{name}.obj")
        shutil.copy2(OUT / f"{name}.mtl", med_models / f"{name}.mtl")
        shutil.copy2(OUT / f"{name}.json", med_models / f"{name}.json")

    print("Installed all tablet blisters, loose pills, and icons into mods/07-project-y-medical.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--install", action="store_true")
    args = parser.parse_args()
    validate_all()
    if args.install:
        install_runtime()


if __name__ == "__main__":
    main()
