"""Convert monochrome line-art nvg-empty-source.jpg into transparent RGBA nvg.png.

Matches armor.png pigment (95, 103, 99) with pure coverage alpha so GPU
mipmaps and SmoothGuiTextures scale cleanly without white fringing.
"""
from pathlib import Path
import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
SRC = Path(__file__).resolve().parent / 'nvg-empty-source.jpg'
DST = ROOT / 'mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/inventory/nvg.png'
SIZE = 512
LINE_RGB = (95, 103, 99)


def main() -> None:
    arr = np.asarray(Image.open(SRC).convert('RGB'), dtype=np.float32)
    luma = arr.mean(axis=2)
    # Line centers sit around luma 98-108, background is >= 248.
    alpha = np.clip((234.0 - luma) / (234.0 - 115.0), 0.0, 1.0)
    alpha[luma >= 234.0] = 0.0
    alpha_u8 = np.round(alpha * 255.0).astype(np.uint8)

    rgba = np.zeros((arr.shape[0], arr.shape[1], 4), dtype=np.uint8)
    rgba[..., 0] = LINE_RGB[0]
    rgba[..., 1] = LINE_RGB[1]
    rgba[..., 2] = LINE_RGB[2]
    rgba[..., 3] = alpha_u8

    img = Image.fromarray(rgba, 'RGBA')
    bbox = img.getbbox()
    if not bbox:
        raise RuntimeError('Empty contour after alpha extraction')
    cropped = img.crop(bbox)
    cw, ch = cropped.size
    side = max(cw, ch)
    pad = int(round(side * 0.08))
    canvas_side = side + pad * 2
    square = Image.new('RGBA', (canvas_side, canvas_side), (LINE_RGB[0], LINE_RGB[1], LINE_RGB[2], 0))
    square.paste(cropped, ((canvas_side - cw) // 2, (canvas_side - ch) // 2))
    out = square.resize((SIZE, SIZE), Image.Resampling.LANCZOS)
    # Re-pin RGB after Lanczos so transparent border texels keep clean line RGB.
    out_arr = np.array(out)
    out_arr[..., 0] = LINE_RGB[0]
    out_arr[..., 1] = LINE_RGB[1]
    out_arr[..., 2] = LINE_RGB[2]
    Image.fromarray(out_arr, 'RGBA').save(DST, format='PNG')
    print(f'Saved {DST} ({SIZE}x{SIZE}) from bbox {bbox}')


if __name__ == '__main__':
    main()
