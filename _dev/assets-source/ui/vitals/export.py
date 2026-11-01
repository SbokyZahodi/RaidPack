"""Export vector masters as antialiased white masks. Requires Pillow and resvg-py."""
from pathlib import Path
from io import BytesIO
from PIL import Image
import resvg_py

source = Path(__file__).resolve().parent
target = source.parents[3] / 'mods/05-project-y-content/src/main/resources/assets/examplemod/textures/gui/vitals'
target.mkdir(parents=True, exist_ok=True)
for svg in sorted(source.glob('*.svg')):
    png = resvg_py.svg_to_bytes(svg_string=svg.read_text(), width=512, height=512)
    image = Image.open(BytesIO(png)).convert('RGBA').resize((128, 128), Image.Resampling.LANCZOS)
    # Keep white RGB even outside the shape to avoid dark fringes with linear filtering.
    mask = Image.new('RGBA', image.size, 'white')
    mask.putalpha(image.getchannel('A'))
    mask.save(target / (svg.stem + '.png'))
    (target / (svg.stem + '.png.mcmeta')).write_text('{"texture":{"blur":true,"clamp":true}}\n')
