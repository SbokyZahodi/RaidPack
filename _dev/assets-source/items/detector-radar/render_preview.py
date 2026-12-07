"""Offline studio renders for the ergonomic DPA-02 Radar export.

Run from the project root:
    py -3 _dev/assets-source/items/detector-radar/render_preview.py
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
PISKLYA_HP = ROOT / "_dev/assets-source/items/detector-pisklya/highpoly"
sys.path.insert(0, str(PISKLYA_HP))

import render_preview as rp  # noqa: E402

RUNTIME_MODELS = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/models/item"
RUNTIME_TEX = ROOT / "mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/detector_radar"
PREVIEW = HERE / "preview"

# Register Radar-specific material specular properties
rp.MAT_PROPS.update({
    "slate": (0.14, 15.0, 0.0),
    "slate_dark": (0.11, 13.0, 0.0),
    "copper": (0.30, 26.0, 0.01),
})


def load_radar() -> rp.RenderMesh:
    rp.TEX = RUNTIME_TEX
    return rp.load_obj(RUNTIME_MODELS / "detector_radar.obj", RUNTIME_MODELS / "detector_radar.mtl")


def load_pisklya() -> rp.RenderMesh:
    rp.TEX = PISKLYA_HP / "out" / "textures"
    return rp.load_obj(PISKLYA_HP / "out" / "detector_pisklya_hi.obj",
                       PISKLYA_HP / "out" / "detector_pisklya_hi_contact.mtl")


def hero_sheet(mesh: rp.RenderMesh, out_dir: Path = PREVIEW):
    panel_w, panel_h = 720, 1000
    gap, header, footer = 30, 122, 44
    width = panel_w * 3 + gap * 4
    height = header + panel_h + footer + gap
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    rp.add_header(sheet, "ДПА-02 «РАДАР»",
                  "эргономичный секторный детектор · Project Y",
                  "ПРЕДПРОСМОТР МОДЕЛИ")
    views = [
        (mesh, 18, 16, "ВИД СПЕРЕДИ", 1, 34.0, (8.0, 7.6, 7.7)),
        (mesh, 164, 12, "ЗАДНЯЯ ПАНЕЛЬ", 2, 34.0, (8.0, 7.6, 7.7)),
        (mesh, 76, 10, "ПРОФИЛЬ", 3, 34.0, (8.0, 7.6, 7.7)),
    ]
    for index, (model, az, el, label, number, dist, focus) in enumerate(views):
        panel = rp.render_view(model, panel_w, panel_h, az, el, focus=focus, distance=dist)
        rp.add_panel_label(panel, label, number)
        sheet.paste(panel, (gap + index * (panel_w + gap), header))
    draw = ImageDraw.Draw(sheet)
    draw.text((44, height - 32),
              "Геометрия, UV и материалы: _dev/assets-source/items/detector-radar",
              font=rp._font(16, bold=False), fill=(108, 115, 107))
    tris = sum(2 if len(f.points) == 4 else 1 for f in mesh.faces)
    draw.text((width - 44, height - 32),
              f"{tris:,} треугольников · 9 материалов · собственные текстуры".replace(",", " "),
              font=rp._font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = out_dir / "detector-radar-preview.png"
    sheet.save(out)
    print("hero:", out)


def detail_sheet(mesh: rp.RenderMesh, out_dir: Path = PREVIEW):
    panel_w, panel_h = 820, 760
    gap, header, footer = 30, 122, 44
    icon_strip_h = 220
    width = panel_w * 2 + gap * 3
    height = header + panel_h * 2 + icon_strip_h + footer + gap * 2
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    rp.add_header(sheet, "ДПА-02 «РАДАР» · ДЕТАЛИ",
                  "OLED-экран, верхний сканер, динамик и хват",
                  "МАСШТАБ 1:1 НА ЭКРАНЕ НЕ ГАРАНТИРУЕТСЯ")

    closeups = [
        (8.0, 9.6, 8.0, 14, 16, "OLED-ДИСПЛЕЙ И КОЗЫРЁК", 1, 2.25),
        (8.0, 11.6, 6.9, 18, 22, "ВЕРХНИЙ СКАНЕР И АНТЕННЫ", 2, 2.25),
        (7.8, 7.6, 8.5, -16, 12, "ДИНАМИК, КОЛЁСИКО И ИНДИКАТОР", 3, 2.30),
        (8.0, 4.6, 7.6, 156, 10, "ХВАТ И БАТАРЕЙНЫЙ ОТСЕК", 4, 2.25),
    ]
    for index, (fx, fy, fz, az, el, label, number, zoom) in enumerate(closeups):
        panel = rp.render_view(mesh, panel_w, panel_h, az, el,
                               focus=(fx, fy, fz), distance=24.0, shadow=False, zoom=zoom)
        rp.add_panel_label(panel, label, number)
        x = gap + (index % 2) * (panel_w + gap)
        y = header + (index // 2) * (panel_h + gap)
        sheet.paste(panel, (x, y))

    strip_y = header + panel_h * 2 + gap
    draw = ImageDraw.Draw(sheet)
    draw.text((gap, strip_y + 2), "ЧИТАЕМОСТЬ В ИНВЕНТАРЕ",
              font=rp._font(20), fill=(212, 209, 194))
    icon = rp.render_view(mesh, 512, 512, 24, 14, focus=(8.0, 7.6, 7.7),
                          distance=34.0, background=False)
    bbox = icon.getbbox()
    icon = icon.crop(bbox)
    icon.thumbnail((190, 190), Image.Resampling.LANCZOS)
    sizes = (128, 96, 64, 48, 32)
    start_x = gap + 22
    for index, size in enumerate(sizes):
        tile = Image.new("RGB", (196, 170), (19, 23, 24))
        td = ImageDraw.Draw(tile)
        td.rectangle((0, 0, 195, 169), outline=(44, 51, 48), width=1)
        small = icon.copy()
        small.thumbnail((size, size), Image.Resampling.LANCZOS)
        tile.paste(small, ((196 - small.width) // 2, (150 - small.height) // 2),
                   small if small.mode == "RGBA" else None)
        td.text((10, 148), f"{size}px", font=rp._font(14, bold=False),
                fill=(130, 136, 128))
        sheet.paste(tile, (start_x + index * 206, strip_y + 36))
    draw.text((width - 44, height - 30),
              "Рендер выполнен по фактическому OBJ/MTL/PNG, без запуска игры",
              font=rp._font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = out_dir / "detector-radar-detail.png"
    sheet.save(out)
    print("detail:", out)


def family_sheet(pisklya: rp.RenderMesh, radar: rp.RenderMesh, out_dir: Path = PREVIEW):
    panel_w, panel_h = 860, 1020
    gap, header, footer = 30, 122, 50
    width = panel_w * 2 + gap * 3
    height = header + panel_h + footer + gap
    sheet = Image.new("RGB", (width, height), (11, 14, 15))
    rp.add_header(sheet, "ЛИНЕЙКА ДЕТЕКТОРОВ PROJECT Y",
                  "единая эргономика и разные силуэты",
                  "СРАВНЕНИЕ В ОДНОМ МАСШТАБЕ")
    for index, (model, label, number, lit) in enumerate((
            (pisklya, "ПИСКЛЯ П-01", 1, True),
            (radar, "ДПА-02 «РАДАР»", 2, False))):
        panel = rp.render_view(model, panel_w, panel_h, 18, 15,
                               focus=(8.0, 7.6, 7.7), distance=34.0, lit=lit)
        rp.add_panel_label(panel, label, number)
        sheet.paste(panel, (gap + index * (panel_w + gap), header))
    draw = ImageDraw.Draw(sheet)
    draw.text((44, height - 34),
              "Общая посадка в ладонь, наклонённая панель и чистые материалы",
              font=rp._font(16, bold=False), fill=(108, 115, 107))
    tris = sum(2 if len(f.points) == 4 else 1 for f in radar.faces)
    draw.text((width - 44, height - 34),
              f"Радар: {tris:,} треугольников · плавные нормали · запечённое AO".replace(",", " "),
              font=rp._font(16, bold=False), fill=(108, 115, 107), anchor="ra")
    out = out_dir / "detector-radar-family.png"
    sheet.save(out)
    print("family:", out)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out-dir", type=Path, default=PREVIEW)
    args = parser.parse_args()
    out_dir = args.out_dir
    out_dir.mkdir(parents=True, exist_ok=True)
    radar = load_radar()
    print("loaded radar:", len(radar.faces), "faces")
    hero_sheet(radar, out_dir)
    detail_sheet(radar, out_dir)
    pisklya_obj = PISKLYA_HP / "out" / "detector_pisklya_hi.obj"
    if pisklya_obj.exists():
        pisklya = load_pisklya()
        family_sheet(pisklya, radar, out_dir)


if __name__ == "__main__":
    main()
