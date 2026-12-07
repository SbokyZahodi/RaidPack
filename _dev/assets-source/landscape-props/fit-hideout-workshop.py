"""Export an alcove-fitting variant of the installed ZCraft workbench."""
import argparse
import json
from pathlib import Path
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[3]
ASSETS = ROOT / "mods/10-project-y-hideout/src/main/resources/assets"


def export(archive: Path) -> None:
    with ZipFile(archive) as source:
        workbench = json.loads(source.read("assets/zcraft_decorations/models/block/gong_zuo_tai_3.json"))
        namespace, parent = workbench["parent"].split(":")
        model = json.loads(source.read(f"assets/{namespace}/models/{parent}.json"))
    elements = model["elements"]
    for element in elements:
        # Local north is the drawer side. On the south-facing bench this moves
        # the rear edge two model units into the room, clearing the wall.
        element["from"][2] -= 2
        element["to"][2] -= 2
        if "rotation" in element:
            element["rotation"]["origin"][2] -= 2

    output = ASSETS / "examplemod/models/block/hideout_workshop.json"
    textures = json.dumps(workbench["textures"], ensure_ascii=False)
    geometry = ",\n".join(f"    {json.dumps(element, ensure_ascii=False)}" for element in elements)
    output.write_text(f'{{\n  "textures": {textures},\n  "elements": [\n{geometry}\n  ]\n}}\n', encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    export(parser.parse_args().archive)
