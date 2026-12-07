"""Validate AI-2 medkit OBJ/MTL/JSON/PNG assets and optionally install into runtime mod."""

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
VARIANTS = ("medkit", "army_medkit", "sci_medkit")
COMMON_TEX = ("plastic", "metal", "paper")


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

    for kit in VARIANTS:
        det = TEX / f"{kit}_details.png"
        assert det.exists(), f"Missing {det}"
        Image.open(det).verify()

        icon = TEX / f"{kit}_ai_icon.png"
        assert icon.exists(), f"Missing {icon}"
        with Image.open(icon) as im:
            assert im.size == (128, 128) and im.mode == "RGBA"

        for part in ("body", "lid", "closed"):
            obj = OUT / f"{kit}_{part}.obj"
            mtl = OUT / f"{kit}_{part}.mtl"
            jsn = OUT / f"{kit}_{part}.json"
            validate_obj(obj, mtl)
            data = json.loads(jsn.read_text(encoding="utf-8"))
            assert data["loader"] == "forge:obj"
            assert data["model"] == f"examplemod:models/item/medical/{kit}_{part}.obj"

        item_json = json.loads((OUT / f"{kit}.json").read_text(encoding="utf-8"))
        assert item_json["loader"] == "forge:separate_transforms"
        assert item_json["base"]["loader"] == "forge:obj"
        assert item_json["perspectives"]["gui"]["textures"]["layer0"] == f"examplemod:item/{kit}_ai_icon"

    print("Validation passed: all 3 AI-2 medkits (OBJ, MTL, JSON, textures, 128x128 icons).")


def install_runtime():
    assert MED_ASSETS.exists(), f"Missing target assets dir: {MED_ASSETS}"
    tex_dst = MED_ASSETS / "textures/item/ai_medkit"
    tex_dst.mkdir(parents=True, exist_ok=True)
    for name in COMMON_TEX:
        shutil.copy2(TEX / f"{name}.png", tex_dst / f"{name}.png")
    for kit in VARIANTS:
        shutil.copy2(TEX / f"{kit}_details.png", tex_dst / f"{kit}_details.png")
        shutil.copy2(TEX / f"{kit}_ai_icon.png", MED_ASSETS / f"textures/item/{kit}_ai_icon.png")

    med_models = MED_ASSETS / "models/item/medical"
    med_models.mkdir(parents=True, exist_ok=True)
    for kit in VARIANTS:
        for part in ("body", "lid", "closed"):
            shutil.copy2(OUT / f"{kit}_{part}.obj", med_models / f"{kit}_{part}.obj")
            shutil.copy2(OUT / f"{kit}_{part}.mtl", med_models / f"{kit}_{part}.mtl")
            shutil.copy2(OUT / f"{kit}_{part}.json", med_models / f"{kit}_{part}.json")
        shutil.copy2(OUT / f"{kit}.json", MED_ASSETS / f"models/item/{kit}.json")

    print("Installed all 3 AI-2 medkits into mods/07-project-y-medical.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--install", action="store_true")
    args = parser.parse_args()
    validate_all()
    if args.install:
        install_runtime()


if __name__ == "__main__":
    main()
