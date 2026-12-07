"""Extract clean RGBA 256x256 inventory icon from makeshift_nvg_raw.jpg.

Removes the exterior white backdrop AND any enclosed pure-white cutouts
inside the head strap loop, then de-fringes semi-transparent edge pixels.
"""
from collections import deque
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
SRC = Path(__file__).resolve().parent / 'makeshift_nvg_raw.jpg'
DST = ROOT / 'mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/makeshift_nvg.png'
SIZE = 256


def is_bg_candidate(r: int, g: int, b: int, thresh: int = 236) -> bool:
    return r >= thresh and g >= thresh and b >= thresh and (max(r, g, b) - min(r, g, b)) <= 12


def find_white_components(px, w: int, h: int, thresh: int = 236, min_area: int = 150) -> set[tuple[int, int]]:
    seen = bytearray(w * h)
    cleared: set[tuple[int, int]] = set()
    for sy in range(h):
        for sx in range(w):
            idx = sy * w + sx
            if seen[idx]:
                continue
            r, g, b = px[sx, sy][:3]
            if not is_bg_candidate(r, g, b, thresh):
                seen[idx] = 1
                continue
            comp: list[tuple[int, int]] = []
            q = deque([(sx, sy)])
            seen[idx] = 1
            touches_border = False
            while q:
                x, y = q.popleft()
                comp.append((x, y))
                if x == 0 or y == 0 or x == w - 1 or y == h - 1:
                    touches_border = True
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    nx, ny = x + dx, y + dy
                    if 0 <= nx < w and 0 <= ny < h:
                        nidx = ny * w + nx
                        if not seen[nidx]:
                            seen[nidx] = 1
                            if is_bg_candidate(*px[nx, ny][:3], thresh):
                                q.append((nx, ny))
            if touches_border or len(comp) >= min_area:
                cleared.update(comp)
    return cleared


def main() -> None:
    img = Image.open(SRC).convert('RGBA')
    w, h = img.size
    px = img.load()

    bg = find_white_components(px, w, h, thresh=236, min_area=150)
    for x, y in bg:
        px[x, y] = (0, 0, 0, 0)

    for _pass in range(2):
        updates = []
        for y in range(1, h - 1):
            for x in range(1, w - 1):
                r, g, b, a = px[x, y]
                if a == 0:
                    continue
                adj_bg = sum(1 for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)) if px[x + dx, y + dy][3] == 0)
                if adj_bg == 0:
                    continue
                lum = (r + g + b) / 3.0
                if lum > 195 and (max(r, g, b) - min(r, g, b)) < 20:
                    new_a = max(0, min(255, int((255.0 - lum) / 60.0 * 255.0)))
                    if new_a < 25:
                        updates.append((x, y, (0, 0, 0, 0)))
                    else:
                        scale = 0.72
                        updates.append((x, y, (int(r * scale), int(g * scale), int(b * scale), new_a)))
        for x, y, rgba in updates:
            px[x, y] = rgba

    bbox = img.getbbox()
    if not bbox:
        raise RuntimeError('Empty icon after background removal')
    cropped = img.crop(bbox)
    cw, ch = cropped.size
    side = max(cw, ch)
    pad = int(round(side * 0.07))
    canvas_side = side + pad * 2
    square = Image.new('RGBA', (canvas_side, canvas_side), (0, 0, 0, 0))
    square.paste(cropped, ((canvas_side - cw) // 2, (canvas_side - ch) // 2))
    out = square.resize((SIZE, SIZE), Image.Resampling.LANCZOS)
    DST.parent.mkdir(parents=True, exist_ok=True)
    out.save(DST, format='PNG')
    print(f'Saved {DST} ({out.size}) from bbox {bbox}')


if __name__ == '__main__':
    main()
