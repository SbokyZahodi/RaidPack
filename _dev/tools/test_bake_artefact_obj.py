"""Non-game regression check: py -3 _dev/tools/test_bake_artefact_obj.py."""

import importlib.util
import json
import tempfile
from pathlib import Path

from PIL import Image

spec = importlib.util.spec_from_file_location("baker", Path(__file__).with_name("bake-artefact-obj.py"))
baker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(baker)

with tempfile.TemporaryDirectory(prefix="artefact-check-") as tmp:
    root = Path(tmp)
    obj = root / "source.obj"
    obj.write_text("v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                   "vt -1.25 -0.25\nvt 2.25 1.25\nvt 1.000031 -0.000031\n"
                   "usemtl Material\nf 1/1 2/2 3/3\n")
    baked = root / "baked.obj"
    stats = baker.bake_obj(obj, baked)
    assert stats["texture_tiles"] == (5, 3)
    uvs = [tuple(map(float, line.split()[1:])) for line in baked.read_text().splitlines()
           if line.startswith("vt ")]
    assert all(0 <= value <= 1 for uv in uvs for value in uv)
    expected = [(-1.25, -0.25), (2.25, 1.25), (1.0, 0.0)]
    for uv, original in zip(uvs, expected):
        assert abs(uv[0] * 5 - 2 - original[0]) < 0.00001
        assert abs(uv[1] * 3 - 1 - original[1]) < 0.00001

    source = root / "source.png"
    tile = Image.new("RGBA", (2, 2))
    tile.putdata([(90, 20, 5, 0), (10, 80, 30, 64), (5, 9, 100, 128), (60, 40, 20, 255)])
    tile.save(source)
    result = root / "result.png"
    assert baker.dds_to_png(source, result, stats["texture_tiles"]) == (10, 6, "RGB")
    with Image.open(result) as image:
        for y in range(image.height):
            for x in range(image.width):
                assert image.getpixel((x, y)) == tile.getpixel((x % 2, y % 2))[:3]

    material = root / "source.mcmtl"
    material.write_text("newmtl glow\ndiffuse color 1 0.1 0\ndiffuse map glow.dds\n"
                        "alpha transparency true\nalpha blending true\nalpha factor 0.4\n"
                        "newmtl gloss\nalpha transparency true\nalpha as gloss true\n"
                        "newmtl specular\nalpha transparency true\nalpha as specular true\n")
    info = baker.parse_mcmtl(material)
    assert info["glow"]["alpha"] and info["glow"]["opacity"] == 0.4
    assert not info["gloss"]["alpha"] and not info["specular"]["alpha"]
    baker.dds_to_png(source, result, (2, 1), info["glow"]["alpha"], info["glow"]["opacity"])
    with Image.open(result) as image:
        assert image.mode == "RGBA"
        for y in range(image.height):
            for x in range(image.width):
                pixel = tile.getpixel((x % 2, y % 2))
                assert image.getpixel((x, y)) == (*pixel[:3], round(pixel[3] * 0.4))

    opaque = root / "opaque.png"
    Image.new("RGBA", (2, 2), (40, 80, 120, 255)).save(opaque)
    derived = root / "derived.png"
    baker.dds_to_png(opaque, derived, (1, 1), alpha=True, opacity=1.0)
    with Image.open(derived) as image:
        assert image.mode == "RGBA"
        alpha_value = image.getpixel((0, 0))[3]
        assert 48 <= alpha_value <= 230

    glass = root / "glass.png"
    assert baker.write_flat_png(glass, baker.GLASS_SHELL_COLOR, opacity=baker.GLASS_SHELL_OPACITY) == (16, 16, "RGBA")
    with Image.open(glass) as image:
        assert image.mode == "RGBA"
        assert image.getpixel((5, 5))[3] == round(baker.GLASS_SHELL_OPACITY * 255)
    assert baker.glass_shell_material()["glass_shell"] and baker.glass_shell_material()["alpha"]

    mtl = root / "baked.mtl"
    baker.write_mtl_multi(mtl, [("glow", "examplemod:models/artefacts/plamya", info["glow"]["diffuse_color"])])
    assert "map_Kd examplemod:models/artefacts/plamya\nKd 1.000000 0.100000 0.000000" in mtl.read_text()
    baker.write_mtl_multi(mtl, [("gnilec", "examplemod:models/artefacts/gnilec", (0.1, 0.1, 0.1)),
                               ("tinted", "examplemod:models/artefacts/tinted", (0.0, 0.6, 0.3)),
                               ("flat", None, (0.1, 0.1, 0.1))])
    assert "Kd 1.000000 1.000000 1.000000" in mtl.read_text()
    assert "Kd 0.000000 1.000000 0.500000" in mtl.read_text()
    assert "newmtl flat\nKd 0.100000 0.100000 0.100000" in mtl.read_text()
    item = root / "item.json"
    baker.write_item_json_multi(item, "plamya", ["examplemod:models/artefacts/plamya"], translucent=True)
    assert json.loads(item.read_text())["render_type"] == "minecraft:translucent"

    flat = root / "flat.png"
    assert baker.write_flat_png(flat, (0.0, 1.0, 0.0)) == (16, 16, "RGB")
    with Image.open(flat) as image:
        assert image.getpixel((5, 5)) == (0, 255, 0)
    white = root / "white.png"
    baker.write_flat_png(white, None)
    with Image.open(white) as image:
        assert image.getpixel((5, 5)) == (255, 255, 255)

print("OK: UV repeats, tint, glow opacity/render type, gloss/specular alpha, "
      "derived crystal alpha, glass shells and flat colour verified.")
