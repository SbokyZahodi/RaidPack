"""Export the closed three-chamber icons, original meshes and material textures."""

import json
import sys
import tempfile
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE.parent / "artefact-case"))
from case_mesh import Mesh

ASSETS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod"
TEXTURES = ASSETS / "textures/item/artefact_containers"
ITEM_MODELS = ASSETS / "models/item"
MESHES = ITEM_MODELS / "artefact_containers"

TIERS = {
    "makeshift": ("galvanized", "brushed_steel", 2.27),
    "stalker": ("olive", "brushed_steel", 1.42),
    "masterwork": ("gunmetal", "brushed_steel", 0.87),
}
COLORS = {
    "galvanized": (143, 137, 124), "olive": (93, 98, 79), "gunmetal": (70, 76, 82),
    "brushed_steel": (146, 143, 134), "rubber": (53, 53, 51), "webbing": (120, 97, 70),
}


def build_materials(directory):
    directory.mkdir()
    for seed, (name, color) in enumerate(COLORS.items(), 1):
        rng = np.random.default_rng(seed)
        coarse = Image.fromarray(rng.integers(30, 226, (13, 13), dtype=np.uint8))
        mottling = (np.asarray(coarse.resize((128, 128), Image.Resampling.BICUBIC)) - 128.0) * 0.085
        grain = rng.normal(0, 3.2, (128, 128))
        if name == "brushed_steel":
            grain += rng.normal(0, 3.4, (128, 1))
        if name == "webbing":
            grid = np.indices((128, 128))
            grain += np.where((grid[0] + grid[1]) % 2, 8, -8)
        pixels = np.clip(np.array(color) + (grain + mottling)[..., None], 0, 255).astype(np.uint8)
        Image.fromarray(pixels).save(directory / f"{name}.png", optimize=True)


def build_case(tier):
    body, steel, radius = TIERS[tier]
    segments = 5 if tier == "makeshift" else 3 if tier == "stalker" else 1
    mesh = Mesh()
    mesh.prism("rear_mount", body, 2, (8, 8.3, 9.0), 13.7, 2.3, 0.56, 1.45, 0.21, 2)
    rim = "rubber" if tier == "stalker" else body if tier == "makeshift" else steel
    for cell, x in enumerate((3.45, 8.0, 12.55), 1):
        chamber = f"chamber_{cell}"
        mesh.prism(chamber, rim, 1, (x, 5.65, 8), 5.48, 4.56, radius + .14, .74, .22, segments)
        mesh.prism(chamber, body, 1, (x, 6.01, 8), 5.03, 4.44, radius, 3.53, .24, segments)
        mesh.prism(chamber, "rubber", 1, (x, 9.42, 8), 5.1, 4.50, radius, .34, .075, segments)
        mesh.prism(f"lid_{cell}", steel, 1, (x, 9.70, 8), 5.15, 4.54, radius, .37, .1, segments)
        mesh.prism(f"lid_{cell}", body, 1, (x, 9.94, 8), 4.9, 4.40, radius - .11, .66, .22, segments)
        height = 0.78 if tier == "masterwork" else 1.52
        mesh.prism(f"latch_{cell}", steel, 2, (x, 9.02, 5.62), 1.06, height, .17, -.44, .12, 2)
        if tier != "masterwork":
            mesh.prism(f"hinge_{cell}", steel, 0, (x - .52, 9.40, 5.25), .31, .29, .13, 1.04, .08, 3)
        for offset in (-.65, .65) if tier == "makeshift" else (0,):
            mesh.lathe_section(f"rivet_{cell}", steel, (x + offset, 7.15, 5.49), (0, 0, -1),
                               [(0.19, 0), (0.18, .13), (0.10, .19)], 9, cap_top=True)
    for direction in (-1, 1):
        end = 8 + direction * 7.1
        mesh.tube("mounting_ear", "webbing" if tier == "makeshift" else body,
                  [(end - direction * .33, 8.3, 9.9), (end, 8.3, 9.9),
                   (end, 8.3, 8.4), (end - direction * .33, 8.3, 8.4)], .18, sides=6)
    return mesh


def write_model(directory, tier, item_id):
    particles = f"examplemod:item/artefact_containers/{TIERS[tier][0]}"
    ground_scale = .52
    in_hand = .52
    data = {
        "loader": "forge:separate_transforms",
        "gui_light": "front",
        "textures": {"particle": particles},
        "base": {
            "loader": "forge:obj",
            "model": f"examplemod:models/item/artefact_containers/{item_id}.obj",
            "flip_v": True,
            "automatic_culling": False,
            "shade_quads": True,
            "render_type": "minecraft:cutout",
            "textures": {"particle": particles},
            "display": {
                "ground": {"translation": [0, 2.4, 0], "scale": [ground_scale] * 3},
                "thirdperson_righthand": {"rotation": [10, 90, 0], "translation": [0, 1.5, .5], "scale": [in_hand] * 3},
                "thirdperson_lefthand": {"rotation": [10, -90, 0], "translation": [0, 1.5, .5], "scale": [in_hand] * 3},
                "firstperson_righthand": {"rotation": [0, 145, 0], "translation": [0, -1.5, 0], "scale": [in_hand] * 3},
                "firstperson_lefthand": {"rotation": [0, -145, 0], "translation": [0, -1.5, 0], "scale": [in_hand] * 3},
            },
        },
        "perspectives": {"gui": {"parent": "minecraft:item/generated", "textures": {
            "layer0": f"examplemod:item/artefact_containers/{tier}_icon"
        }}},
    }
    (directory / f"{item_id}.json").write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def main():
    with tempfile.TemporaryDirectory(prefix=".export-", dir=HERE) as directory:
        staging = Path(directory)
        textures = staging / "textures"
        models = staging / "models"
        meshes = staging / "meshes"
        models.mkdir()
        build_materials(textures)
        materials = {name: f"examplemod:item/artefact_containers/{name}" for name in COLORS}
        for tier in TIERS:
            item_id = f"{tier}_artefact_container"
            mesh = build_case(tier)
            mesh.export_obj(meshes / f"{item_id}.obj", meshes / f"{item_id}.mtl", materials)
            with Image.open(HERE / f"{tier}-container-v4.png") as source:
                icon = source.resize((256, 256), Image.Resampling.LANCZOS)
                icon.save(textures / f"{tier}_icon.png", optimize=True)
            write_model(models, tier, item_id)
            print(item_id, mesh.stats())
        for staged, destination in ((textures, TEXTURES), (models, ITEM_MODELS), (meshes, MESHES)):
            destination.mkdir(parents=True, exist_ok=True)
            for path in staged.iterdir():
                path.replace(destination / path.name)


if __name__ == "__main__":
    main()
