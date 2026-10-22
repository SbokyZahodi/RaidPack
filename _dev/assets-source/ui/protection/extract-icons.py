from pathlib import Path
from PIL import Image
import numpy as np
from scipy import ndimage

root = Path(__file__).resolve().parents[4]
source = Path(__file__).with_name('protection-icons-clean-2026-10-16.png')
output = root / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/protection'
output.mkdir(parents=True, exist_ok=True)
sheet = Image.open(source).convert('RGBA')
names = ['bullet', 'rupture', 'bio', 'electric', 'thermal', 'radiation', 'psi', 'shield']
for index, name in enumerate(names):
    col, row = index % 4, index // 4
    cell = sheet.crop((round(col * sheet.width / 4), round(row * sheet.height / 2),
                       round((col + 1) * sheet.width / 4), round((row + 1) * sheet.height / 2)))
    pixels = np.array(cell)
    # Cut the generated opaque symbols from black. The previous generated
    # transparent sheet had distressed alpha throughout the symbols themselves.
    brightness = pixels[:, :, :3].max(axis=2).astype(float)
    coverage = np.clip((brightness - 8) / 32, 0, 1)
    labels, count = ndimage.label(coverage > 0)
    areas = np.bincount(labels.ravel())
    keep = areas >= 100
    keep[0] = False
    mask = keep[labels]
    pixels[:, :, 3] = np.where(mask, np.round(coverage * 255), 0).astype('uint8')
    pixels[:, :, :3] = np.clip(pixels[:, :, :3] / np.maximum(coverage[:, :, None], 0.001), 0, 255).astype('uint8')
    cutout = Image.fromarray(pixels)
    cutout = cutout.crop(cutout.getbbox())
    cutout.thumbnail((56, 56), Image.Resampling.LANCZOS)
    icon = Image.new('RGBA', (64, 64))
    icon.alpha_composite(cutout, ((64 - cutout.width) // 2, (64 - cutout.height) // 2))
    icon.save(output / (name + '.png'))
    (output / (name + '.png.mcmeta')).write_text(
        '{"texture":{"blur":true,"clamp":true}}\n', encoding='utf-8')
    print(name, cutout.size)
