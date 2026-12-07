"""Rebuild the archived dark empty-slot armor silhouette.

The source is a body-armor render on a flat graphite background. The background
is removed by colour distance, the largest connected shape is closed and filled,
then its contour is smoothed with a periodic spline and rendered on a transparent
512x512 canvas. Current game textures are built by build-equipment-contours.ps1.

Requires numpy, scipy, opencv-python and Pillow.
Rebuild: py -3 _dev/assets-source/ui/inventory/build-armor-silhouette.py
"""
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage
from scipy.interpolate import splprep, splev

SOURCE = Path(__file__).resolve().parent
INPUT = SOURCE / 'armor-empty-source-2026-11-11.png'
OUTPUT = SOURCE / 'armor-empty-silhouette-2026-11-11.png'
SIZE = 512
PADDING = 16
FILL = (11, 15, 17)
BACKGROUND = (31, 38, 42)
SUPERSAMPLE = 8
CONTOUR_POINTS = 160
SPLINE_SMOOTHING = 50.0
SPLINE_SAMPLES = 2000


def resample_contour(points: np.ndarray, count: int) -> tuple[np.ndarray, np.ndarray]:
    """Resample a closed contour by arc length so the spline sees even spacing."""
    closed = np.vstack([points, points[:1]])
    segment = np.linalg.norm(np.diff(closed, axis=0), axis=1)
    cumulative = np.concatenate([[0.0], np.cumsum(segment)])
    wanted = np.linspace(0.0, cumulative[-1], count, endpoint=False)
    return (np.interp(wanted, cumulative, closed[:, 0]),
            np.interp(wanted, cumulative, closed[:, 1]))


def build_silhouette() -> Image.Image:
    image = Image.open(INPUT).convert('RGB')
    pixels = np.asarray(image).astype(np.float32)
    background = np.asarray(BACKGROUND, dtype=np.float32)
    distance = np.sqrt(((pixels - background) ** 2).sum(axis=2))
    coverage = np.clip((distance - 3.0) / 7.0, 0.0, 1.0)

    shape = ndimage.binary_closing(coverage > 0.5, iterations=1)
    labels, count = ndimage.label(shape)
    if count == 0:
        raise ValueError(f'No armor shape found in {INPUT}')
    sizes = ndimage.sum(shape, labels, range(1, count + 1))
    shape = labels == (int(np.argmax(sizes)) + 1)
    shape = ndimage.binary_fill_holes(shape)
    ys, xs = np.where(shape)
    crop = shape[int(ys.min()):int(ys.max()) + 1,
                 int(xs.min()):int(xs.max()) + 1].astype(np.uint8) * 255

    # Trace once at high resolution, then replace the pixel staircase with a
    # periodic spline. This smooths the outline without eroding the silhouette.
    big = cv2.resize(crop, (crop.shape[1] * SUPERSAMPLE, crop.shape[0] * SUPERSAMPLE),
                     interpolation=cv2.INTER_CUBIC)
    contours, _ = cv2.findContours((big > 127).astype(np.uint8),
                                   cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_NONE)
    if not contours:
        raise ValueError(f'No armor contour found in {INPUT}')
    contour = max(contours, key=cv2.contourArea).reshape(-1, 2)
    contour_x, contour_y = resample_contour(contour, CONTOUR_POINTS)
    spline, _ = splprep([contour_x, contour_y], s=SPLINE_SMOOTHING, per=True)
    angles = np.linspace(0.0, 1.0, SPLINE_SAMPLES, endpoint=False)
    smooth_x, smooth_y = splev(angles, spline)

    mask_image = Image.new('L', big.shape[::-1], 0)
    ImageDraw.Draw(mask_image).polygon(list(zip(smooth_x, smooth_y)), fill=255)
    mask = np.asarray(mask_image) > 0

    content_height = SIZE - PADDING * 2
    content_width = max(1, round(mask.shape[1] * content_height / mask.shape[0]))
    alpha = cv2.resize(mask.astype(np.uint8) * 255,
                       (content_width, content_height),
                       interpolation=cv2.INTER_AREA)
    canvas = np.zeros((SIZE, SIZE, 4), np.uint8)
    canvas[..., 0] = FILL[0]
    canvas[..., 1] = FILL[1]
    canvas[..., 2] = FILL[2]
    offset_x = (SIZE - content_width) // 2
    offset_y = (SIZE - content_height) // 2
    canvas[offset_y:offset_y + content_height,
           offset_x:offset_x + content_width, 3] = alpha
    return Image.fromarray(canvas, 'RGBA')


def main() -> None:
    icon = build_silhouette()
    icon.save(OUTPUT)
    print(OUTPUT)


if __name__ == '__main__':
    main()
