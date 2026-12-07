"""Extract clean RGBA 256x256 inventory icons from raw artefact-case renders.

Removes the exterior white backdrop and enclosed white cutout under the handle,
de-fringes semi-transparent edge pixels, and centers both variants identically
so switching or comparing intact/damaged icons preserves silhouette alignment.
"""
from collections import deque
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
HERE = Path(__file__).resolve().parent
OUT_TEX = ROOT / "mods/02-project-y-ai/src/main/resources/assets/examplemod/textures/item"
SIZE = 256


def is_bg_candidate(r: int, g: int, b: int, thresh: int = 238) -> bool:
    return r >= thresh and g >= thresh and b >= thresh and (max(r, g, b) - min(r, g, b)) <= 12


def find_white_components(px, w: int, h: int, thresh: int = 238, min_area: int = 120) -> set[tuple[int, int]]:
    seen = bytearray(w * h)
    cleared: set[tuple[int, int]] = set()
    for sy in range(h):
        for sx in range(w):
            idx = sy * w + sx
            if seen[idx]:
                continue
            if not is_bg_candidate(*px[sx, sy][:3], thresh):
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


def cutout(src: Path) -> Image.Image:
    img = Image.open(src).convert("RGBA")
    w, h = img.size
    px = img.load()

    bg = find_white_components(px, w, h, thresh=238, min_area=120)
    for x, y in bg:
        px[x, y] = (0, 0, 0, 0)

    # De-fringe anti-aliased white border pixels adjacent to transparency.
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
                if lum > 195 and (max(r, g, b) - min(r, g, b)) < 22:
                    new_a = max(0, min(255, int((255.0 - lum) / 60.0 * 255.0)))
                    if new_a < 25:
                        updates.append((x, y, (0, 0, 0, 0)))
                    else:
                        scale = 0.72
                        updates.append((x, y, (int(r * scale), int(g * scale), int(b * scale), new_a)))
        for x, y, rgba in updates:
            px[x, y] = rgba
    return img


def main() -> None:
    pairs = [
        (HERE / "rift_case_icon_raw.jpg", OUT_TEX / "rift_artefact_case_icon.png"),
        (HERE / "unstable_case_icon_raw.jpg", OUT_TEX / "unstable_artefact_case_icon.png"),
    ]
    cut_images = [(cutout(src), dst) for src, dst in pairs]
    # Shared bounding box keeps intact and damaged icons pixel-aligned.
    boxes = [img.getbbox() for img, _ in cut_images]
    if any(b is None for b in boxes):
        raise RuntimeError("Empty icon after background removal")
    shared_bbox = (
        min(b[0] for b in boxes),
        min(b[1] for b in boxes),
        max(b[2] for b in boxes),
        max(b[3] for b in boxes),
    )
    OUT_TEX.mkdir(parents=True, exist_ok=True)
    for img, dst in cut_images:
        cropped = img.crop(shared_bbox)
        cw, ch = cropped.size
        side = max(cw, ch)
        pad = int(round(side * 0.05))
        canvas_side = side + pad * 2
        square = Image.new("RGBA", (canvas_side, canvas_side), (0, 0, 0, 0))
        square.paste(cropped, ((canvas_side - cw) // 2, (canvas_side - ch) // 2))
        out = square.resize((SIZE, SIZE), Image.Resampling.LANCZOS)
        out.save(dst, format="PNG")
        print(f"Saved {dst} ({out.size}) from shared bbox {shared_bbox}")


if __name__ == "__main__":
    main()
