"""Non-game regression check: py -3 _dev/tools/test_bake_artefact_obj.py."""

import importlib.util
import json
import tempfile
from pathlib import Path

from PIL import Image, ImageStat

spec = importlib.util.spec_from_file_location("baker", Path(__file__).with_name("bake-artefact-obj.py"))
baker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(baker)

with tempfile.TemporaryDirectory(prefix="artefact-check-") as tmp:
    root = Path(tmp)
    obj = root / "source.obj"
    obj.write_text("v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                   "vt -1.25 -0.25\nvt 2.25 1.25\nvt 1.000031 -0.000031\n"
                   "usemtl Material\nf 1/1 2/2 3/3\nf 2/2 3/3 1/1\nf 3/3 2/2 1/1\n")
    baked = root / "baked.obj"
    stats = baker.bake_obj(obj, baked)
    assert stats["texture_tiles"] == (5, 3)
    assert stats["duplicates"] == 1 and stats["tris_out"] == 2, "keep the reverse-facing triangle"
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

    # Source PBR uses different coloured reflection maps for the same mesh.
    # The static approximation must keep those variants visibly distinct.
    specular = root / 'specular.png'
    Image.new('RGB', (2, 2), (0, 240, 0)).save(specular)
    baker.dds_to_png(source, result, specular_src=specular)
    with Image.open(result) as green:
        green_pixel = green.getpixel((0, 0))
    Image.new('RGB', (2, 2), (240, 0, 0)).save(specular)
    baker.dds_to_png(source, result, specular_src=specular)
    with Image.open(result) as red:
        red_pixel = red.getpixel((0, 0))
    assert green_pixel[1] > red_pixel[1] and red_pixel[0] > green_pixel[0]

    large = root / 'large.png'
    Image.new('RGB', (512, 512)).save(large)
    width, height, _ = baker.dds_to_png(large, result, (5, 3))
    assert width <= 2048 and height <= 2048 and width % 5 == 0 and height % 3 == 0
    assert width % 16 == 0 and height % 16 == 0, "sprites must retain block-atlas mip levels"

    material = root / "source.mcmtl"
    material.write_text("newmtl glow\ndiffuse color 0.3 0.3 0.3\ndiffuse map glow.dds\n"
                        "alpha transparency true\nalpha blending true\nalpha factor 0.4\nburn factor 0.75\n"
                        "newmtl refraction\ndiffuse map crystal.dds\nshader hook distortion\n"
                        "newmtl gloss\nalpha transparency true\nalpha as gloss true\n"
                        "newmtl specular\nalpha transparency true\nalpha as specular true\n")
    info = baker.parse_mcmtl(material)
    assert info["glow"]["alpha"] and info["glow"]["opacity"] == 0.4
    assert info["glow"]["preserve_intensity"] and not info["gloss"]["preserve_intensity"]
    assert info["refraction"]["distortion"] and not info["glow"]["distortion"]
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

    baker.dds_to_png(opaque, derived, alpha=True, derive_opaque_alpha=False)
    with Image.open(derived) as image:
        assert image.getpixel((0, 0))[3] == 255, "opaque lava core must not become transparent"

    shell = root / "shell.obj"
    shell.write_text("v 0 0 0\nv 1 0 0\nv 0 1 0\n"
                     "v -10 -10 0\nv 10 -10 0\nv 0 10 0\n"
                     "vt 0 0\nvt 1 0\nvt 0 1\n"
                     "usemtl core\nf 1/1 2/2 3/3\n"
                     "usemtl dist_body\nf 4/1 5/2 6/3\n")
    clean = root / "clean.obj"
    core = baker.bake_obj(shell, clean, keep_materials={"core"})
    assert core["tris_out"] == 1 and core["dropped_materials"] == ["dist_body"]
    assert core["bounds_in"] == (0.0, 0.0, 0.0, 1.0, 1.0, 0.0)
    assert "usemtl dist_body" not in clean.read_text(), "refraction shell must not obscure the core"

    mtl = root / "baked.mtl"
    baker.write_mtl_multi(mtl, [("glow", "examplemod:models/artefacts/moonlight", info["glow"]["diffuse_color"],
                                info["glow"]["preserve_intensity"])])
    assert "map_Kd examplemod:models/artefacts/moonlight\nKd 0.300000 0.300000 0.300000" in mtl.read_text()
    baker.write_mtl_multi(mtl, [("gnilec", "examplemod:models/artefacts/gnilec", (0.1, 0.1, 0.1), False),
                               ("tinted", "examplemod:models/artefacts/tinted", (0.0, 0.6, 0.3), False),
                               ("flat", None, (0.1, 0.1, 0.1), False)])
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

# Real imported models reported by the player: screen-space distortion must
# not cover their visible cores, and the original normal map must shade Kissel.
assets = Path(__file__).resolve().parents[2] / 'mods/05-project-y-content/src/main/resources/assets'
models = assets / 'examplemod/models/item/artefacts'
textures = assets / 'examplemod/textures/models/artefacts'
for artefact in ('plamya', 'sc2019_11151'):
    assert 'usemtl dist_body' not in (models / (artefact + '.obj')).read_text(encoding='utf8')
    assert 'dist_body' not in (models / (artefact + '.mtl')).read_text(encoding='utf8')
with Image.open(textures / 'plamya__bod2.png') as fire:
    assert fire.convert('RGBA').getchannel('A').getextrema() == (255, 255)
with Image.open(textures / 'sc2019_11151.png') as jelly:
    assert ImageStat.Stat(jelly.convert('RGB')).stddev[1] > 5, 'normal map must produce a shaded green surface'
    assert ImageStat.Stat(jelly.convert('RGB')).mean[1] > ImageStat.Stat(jelly.convert('RGB')).mean[0]
atlas = json.loads((assets / 'minecraft/atlases/blocks.json').read_text(encoding='utf8'))
filters = [entry['pattern']['path'] for entry in atlas['sources'] if entry['type'] == 'minecraft:filter'
           and entry['pattern'].get('namespace') == 'examplemod']
assert any('puzir__material' in pattern and 'sc2019_11350__body' in pattern for pattern in filters)
for material in models.glob('*.mtl'):
    text = material.read_text(encoding='utf8')
    assert 'examplemod:models/artefacts/puzir__material\n' not in text
    assert 'examplemod:models/artefacts/sc2019_11350__body\n' not in text

print("OK: UV repeats and mipmaps, tint, core opacity, refraction-shell removal and flat colour verified.")
