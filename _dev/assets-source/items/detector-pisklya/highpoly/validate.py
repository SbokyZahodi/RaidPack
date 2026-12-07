"""Offline structural check for the high-poly Pisklya export."""

from __future__ import annotations

import json
import math
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
OUT = HERE / "out"
TEX = OUT / "textures"
MODEL_ID = "detector_pisklya_hi"


def main():
    obj = OUT / f"{MODEL_ID}.obj"
    mtl = OUT / f"{MODEL_ID}.mtl"
    model = OUT / f"{MODEL_ID}.json"
    positions, uvs, normals, colors = [], [], [], []
    faces = []
    materials = set()
    current = None
    for line in obj.read_text(encoding="utf-8").splitlines():
        bits = line.split()
        if not bits:
            continue
        tag = bits[0]
        if tag == "v":
            positions.append([float(v) for v in bits[1:4]])
        elif tag == "vt":
            uvs.append([float(v) for v in bits[1:3]])
        elif tag == "vn":
            normals.append([float(v) for v in bits[1:4]])
        elif tag == "vc":
            colors.append([float(v) for v in bits[1:4]])
        elif tag == "usemtl":
            current = " ".join(bits[1:])
            materials.add(current)
        elif tag == "f":
            idx = []
            for token in bits[1:]:
                parts = token.split("/")
                idx.append(tuple(int(v) - 1 if v else -1 for v in parts))
            faces.append((current, idx))

    positions = np.asarray(positions)
    uvs = np.asarray(uvs)
    normals = np.asarray(normals)
    colors = np.asarray(colors)
    assert len(positions) and len(uvs) and len(normals) and len(colors)
    assert positions.min() >= -1e-5 and positions.max() <= 1 + 1e-5, (
        "positions outside block space", positions.min(), positions.max())
    assert uvs.min() >= -1e-5 and uvs.max() <= 1 + 1e-5, (
        "UVs outside 0..1", uvs.min(), uvs.max())
    assert colors.min() >= -1e-5 and colors.max() <= 1 + 1e-5, (
        "vertex colours outside 0..1", colors.min(), colors.max())
    lengths = np.linalg.norm(normals, axis=1)
    assert np.allclose(lengths, 1.0, atol=2e-3), (lengths.min(), lengths.max())
    for material, idx in faces:
        assert 3 <= len(idx) <= 4
        for vi, ti, ni, ci in idx:
            assert 0 <= vi < len(positions)
            assert 0 <= ti < len(uvs)
            assert 0 <= ni < len(normals)
            assert 0 <= ci < len(colors)
    assert len({len(idx) for _, idx in faces}) <= 2

    mtl_text = mtl.read_text(encoding="utf-8")
    declared = set()
    textures = {}
    for line in mtl_text.splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "newmtl":
            declared.add(" ".join(bits[1:]))
        elif bits[0] == "map_Kd":
            textures[" ".join(bits[1:])] = bits[-1]
    assert materials <= declared, (materials - declared)
    for material, loc in textures.items():
        stem = loc.split("/")[-1]
        assert (TEX / (stem + ".png")).exists(), f"missing texture {stem}"
    data = json.loads(model.read_text(encoding="utf-8"))
    assert data["loader"] == "forge:obj"
    assert data["model"] == f"examplemod:models/item/{MODEL_ID}.obj"
    assert data["flip_v"] is True
    assert data["automatic_culling"] is False
    assert data["textures"]["particle"] == f"examplemod:item/{MODEL_ID}/shell"
    assert "display" in data and "gui" in data["display"]

    contact_mtl = OUT / f"{MODEL_ID}_contact.mtl"
    contact_json = OUT / f"{MODEL_ID}_contact.json"
    assert contact_mtl.exists() and contact_json.exists()
    contact_text = contact_mtl.read_text(encoding="utf-8")
    lens_block = contact_text.split("newmtl lens", 1)[1].split("newmtl", 1)[0]
    assert "Ka 1 1 1" in lens_block and "Ka 0 0 0" not in lens_block
    assert "lens_lit" in lens_block
    assert (TEX / "lens_lit.png").exists(), "missing texture lens_lit"
    contact_data = json.loads(contact_json.read_text(encoding="utf-8"))
    assert contact_data["mtl_override"] == f"examplemod:models/item/{MODEL_ID}_contact.mtl"
    assert contact_data["model"] == data["model"]

    selector = json.loads((OUT / "detector_otklik.json").read_text(encoding="utf-8"))
    assert selector["loader"] == "forge:obj"
    assert selector["model"] == data["model"]
    assert selector["overrides"][0]["predicate"]["examplemod:detector_contact"] == 1
    assert selector["overrides"][0]["model"] == f"examplemod:item/{MODEL_ID}_contact"
    assert "display" in selector and "gui" in selector["display"]

    quads = sum(1 for _, idx in faces if len(idx) == 4)
    tris = len(faces) - quads
    print("OBJ OK")
    print(f"  vertices {len(positions)}, UVs {len(uvs)}, normals {len(normals)}, colours {len(colors)}")
    print(f"  faces {len(faces)} ({quads} quads, {tris} triangles), {quads * 2 + tris} render triangles")
    print(f"  bounds x {positions[:,0].min():.4f}..{positions[:,0].max():.4f}, "
          f"y {positions[:,1].min():.4f}..{positions[:,1].max():.4f}, "
          f"z {positions[:,2].min():.4f}..{positions[:,2].max():.4f}")
    print(f"  materials {sorted(materials)}")
    print(f"  size {obj.stat().st_size / 1024 / 1024:.2f} MiB")


if __name__ == "__main__":
    main()
