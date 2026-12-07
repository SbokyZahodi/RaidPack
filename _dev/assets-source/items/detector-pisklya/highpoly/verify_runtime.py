"""Check the integrated Pisklya assets inside the Content module."""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[5]
ASSETS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"
MODELS = ASSETS / "models/item"
TEX = ASSETS / "textures/item/detector_pisklya_hi"
MODEL_ID = "detector_pisklya_hi"


def main():
    selector = json.loads((MODELS / "detector_otklik.json").read_text(encoding="utf-8"))
    assert selector["loader"] == "forge:obj"
    assert selector["model"] == f"examplemod:models/item/{MODEL_ID}.obj"
    assert selector["overrides"][0]["predicate"]["examplemod:detector_contact"] == 1
    assert selector["overrides"][0]["model"] == f"examplemod:item/{MODEL_ID}_contact"
    assert "display" in selector and "gui" in selector["display"]

    body = json.loads((MODELS / f"{MODEL_ID}.json").read_text(encoding="utf-8"))
    assert body["loader"] == "forge:obj"
    assert body["model"] == f"examplemod:models/item/{MODEL_ID}.obj"
    assert body["flip_v"] is True and body["automatic_culling"] is False
    assert body["textures"]["particle"] == f"examplemod:item/{MODEL_ID}/shell"
    assert "display" in body and "gui" in body["display"]

    contact = json.loads((MODELS / f"{MODEL_ID}_contact.json").read_text(encoding="utf-8"))
    assert contact["model"] == body["model"]
    assert contact["mtl_override"] == f"examplemod:models/item/{MODEL_ID}_contact.mtl"

    def lens_ka(path):
        text = (MODELS / path).read_text(encoding="utf-8")
        block = text.split("newmtl lens", 1)[1].split("newmtl", 1)[0]
        return "Ka 1 1 1" in block

    assert not lens_ka(f"{MODEL_ID}.mtl")
    assert lens_ka(f"{MODEL_ID}_contact.mtl")
    contact_mtl_text = (MODELS / f"{MODEL_ID}_contact.mtl").read_text(encoding="utf-8")
    assert "lens_lit" in contact_mtl_text.split("newmtl lens", 1)[1].split("newmtl", 1)[0]

    for name in ("shell", "rubber", "metal", "brass", "lens", "lens_lit", "details"):
        assert (TEX / f"{name}.png").exists(), name

    obj = MODELS / f"{MODEL_ID}.obj"
    positions = []
    faces = 0
    materials = set()
    current = None
    for line in obj.read_text(encoding="utf-8").splitlines():
        if line.startswith("v "):
            positions.append([float(v) for v in line.split()[1:4]])
        elif line.startswith("usemtl "):
            current = line.split(None, 1)[1]
            materials.add(current)
        elif line.startswith("f "):
            faces += 1
    assert faces > 2000
    xs = [p[0] for p in positions]
    ys = [p[1] for p in positions]
    zs = [p[2] for p in positions]
    assert min(xs) >= 0 and max(xs) <= 1
    assert min(ys) >= 0 and max(ys) <= 1
    assert min(zs) >= 0 and max(zs) <= 1
    mtl_text = (MODELS / f"{MODEL_ID}.mtl").read_text(encoding="utf-8")
    declared = {line.split(None, 1)[1] for line in mtl_text.splitlines() if line.startswith("newmtl ")}
    assert materials <= declared, materials - declared
    print(f"runtime OK: {faces} faces, {len(positions)} vertices, materials={sorted(materials)}")
    print(f"selector -> {selector['model']} / {selector['overrides'][0]['model']}")
    print(f"contact lens fullbright: {lens_ka(f'{MODEL_ID}_contact.mtl')}")


if __name__ == "__main__":
    main()
