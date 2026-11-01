"""Retained offline B-12 construction diagram; never an in-game screenshot."""
import argparse
import itertools
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

from dress_agroprom import AIR, WorldView
from nbtlib import get
from refine_b12_bunker import Refinement, WORLD


def render(output, backup=None, vertical_preview=False):
    view = WorldView(WORLD)
    if backup:
        layout = json.loads((backup / 'layout.json').read_text(encoding='utf-8'))
        name = lambda p: get(view.block(p), 'Name')
        block = view.block
        entity = lambda p: view.entities.get(p)
    else:
        if vertical_preview:
            from build_b12_vertical_shaft import VerticalShaft
            plan = VerticalShaft(view).build()
        else:
            plan = Refinement(view).build()
        layout = plan.layout
        name = plan.name
        block = plan.current
        entity = lambda p: plan.bes.get(p, view.entities.get(p))
    vertical = layout['hatch'].get('kind') == 'vertical'
    im = Image.new('RGB', (1600, 1040), '#171c20')
    d = ImageDraw.Draw(im)
    def text(x, y, s, size=18, color='#d8dedc', bold=False):
        font = ImageFont.truetype('C:/Windows/Fonts/' + ('arialbd.ttf' if bold else 'arial.ttf'), size)
        d.text((x, y), s, fill=color, font=font, spacing=7)
    text(38, 25, 'Б-12 / ВЕРТИКАЛЬНЫЙ ЛЮК' if vertical else 'Б-12 / ОТКРЫТЫЙ КРАСНЫЙ ЛЮК', 34, bold=True)
    text(40, 76, 'Вход −5538 · 80 · 2808     |     Помещения Y 65     |     Рабочий мир projecty-world', 20)
    text(40, 110, 'Офлайн-схема по блокам и моделям. Внешний вид и движение внутри игры ещё не проверены.', 18, '#98a5aa')
    scale = 22
    def pixel(x, z):
        return 40 + (x + 5554) * scale, 180 + (z - 2766) * scale
    def rect(b, fill, outline=None):
        d.rectangle((*pixel(b[0], b[2]), *pixel(b[3], b[5])), fill=fill, outline=outline)
    colors = dict(spine='#293239', quarters='#34483f', radio='#2c414e', power_store='#494234', mess_medical='#423b4c')
    for k, room in layout['rooms'].items():
        b = room['bounds']
        rect([b[0], 0, b[2], b[3] + 1, 0, b[5] + 1], colors[k])
    for x in range(-5554, -5521):
        for z in range(2766, 2794):
            n = name((x, 65, z))
            if n in {'minecraft:stone_bricks', 'minecraft:gray_terracotta', 'minecraft:cracked_stone_bricks', 'minecraft:mossy_stone_bricks'}:
                rect([x, 0, z, x + 1, 0, z + 1], '#6e7779')
            elif n == 'minecraft:iron_block':
                rect([x, 0, z, x + 1, 0, z + 1], '#b2b6b0')
            elif n == 'minecraft:barrel':
                rect([x, 0, z, x + 1, 0, z + 1], '#bb8d6b', '#161c20')
    for card in layout['furniture']:
        if card['pos'][1] > 66:
            continue
        b = card['visible_bounds']
        color = '#ecae56' if card.get('loot_registered') else '#e5d8b6' if card.get('event') else '#8d9ea1'
        rect(b, color, '#171c20')
    for label, x, z in [('БЫТ / МЕДИЦИНА', -5552.8, 2773.8),
                         ('СНАБЖЕНИЕ', -5533.6, 2774.4), ('ДИЗЕЛЬ', -5526.8, 2776.1),
                         ('СВЯЗЬ / АРХИВ', -5552.8, 2785.8), ('КОЙКИ', -5533.7, 2787.1)]:
        px, py = pixel(x, z)
        text(px, py, label, 14, '#f5ede0', True)
    if layout.get('food_stores'):
        px, py = pixel(-5548.5, 2769.5)
        text(px, py, 'ПРОДЗАПАС →', 15, '#ecae56', True)
    text(40, 150, 'ПЛАН ПОМЕЩЕНИЙ · СЕВЕР СВЕРХУ', 17, '#a4b1b5', True)
    text(349, 802, '↑ К ПОМЕЩЕНИЯМ', 16, '#eaae5b', True)
    text(44, 837, 'Золотой — новые пропсы лута; светлый — новый мелкий декор.', 17)
    authored = sum(bool(a.get('event')) for a in layout['furniture'])
    loot = sum(bool(a.get('loot_registered')) for a in layout['furniture'])
    text(44, 870, f"Декор: {authored} · Пропсы лута: {loot} · Подходы: {len(layout['routes'])}", 20, '#eaae5b', True)
    text(44, 910, 'Разграбленный архив, оборванный приём, брошенный ужин,\nнеудачная помощь и ремонт дизеля связаны с обстановкой комнат.', 18)

    # Orthographic reconstruction of the actual entrance block geometry.
    text(855, 150, 'ВХОД · ВИД С ЮГО-ВОСТОКА', 17, '#a4b1b5', True)
    palette = {'red_concrete': (157, 56, 35), 'red_terracotta': (132, 65, 57),
               'iron_block': (154, 160, 159), 'smooth_stone': (136, 141, 138),
               'gray_terracotta': (183, 183, 171), 'stone_bricks': (91, 100, 99),
               'grass_block': (75, 87, 48), 'dirt': (83, 70, 49), 'coarse_dirt': (101, 84, 56),
               'gravel': (112, 107, 91), 'yellow_concrete': (205, 157, 58), 'black_concrete': (35, 38, 39),
               'iron_bars': (111, 125, 127), 'redstone_lamp': (81, 55, 36), 'stone': (104, 109, 105),
               'sea_lantern': (174, 195, 183), 'stone_button': (113, 118, 111)}
    def project(v):
        if vertical:
            x, y, z = v[0] + 5537.5, v[1] - 80, v[2] - 2807
            return 1195 + (x - z) * 28, 455 + (x + z) * 11 - y * 25
        x, y, z = v[0] + 5537.5, v[1] - 80, v[2] - 2805
        return 1230 + (x - z) * 18, 460 + (x + z) * 8 - y * 20
    faces = []
    def mesh(vertices, material):
        rgb = palette.get(material, (118, 122, 110))
        for idx, shade in [((2, 3, 7, 6), 1.12), ((4, 6, 7, 5), .72), ((1, 5, 7, 3), .95)]:
            vs = [vertices[i] for i in idx]
            if len(set(vs)) < 3:
                continue
            depth = sum(v[0] + v[2] + v[1] * 1.9 for v in vs) / 4
            faces.append((depth, [project(v) for v in vs], tuple(min(255, round(c * shade)) for c in rgb)))
    def cube(lo, hi, material):
        mesh(list(itertools.product(*zip(lo, hi))), material)
    xr, yr, zr = (range(-5542, -5532), range(73, 85), range(2802, 2813)) if vertical else (range(-5544, -5531), range(73, 89), range(2797, 2817))
    for x, y, z in itertools.product(xr, yr, zr):
        p = (x, y, z)
        n = name(p)
        if n in AIR or n.startswith('zcraft'):
            continue
        material = n.split(':')[1]
        if n == 'framedblocks:framed_collapsible_block':
            be = entity(p)
            material = get(get(get(be, 'camo'), 'state'), 'Name').split(':')[1]
            packed = get(be, 'offsets')
            depths = [16 - ((packed >> (i * 5)) & 31) for i in range(4)]
            face = get(get(block(p), 'Properties'), 'face')
            mesh(Refinement.frame_vertices(p, face, depths), material)
        elif material.endswith('leaves') or '_wood' in material:
            continue
        elif material == 'stone_brick_stairs':
            cube(p, (x + 1, y + .5, z + 1), 'stone_bricks')
            cube((x, y + .5, z + .5), (x + 1, y + 1, z + 1), 'stone_bricks')
        elif material == 'iron_bars':
            cube((x + .4375, y, z), (x + .5625, y + 1, z + 1), material)
        elif material == 'ladder':
            for dx in (.125, .8125):
                cube((x + dx, y, z + .875), (x + dx + .0625, y + 1, z + .9375), 'iron_block')
            for dy in (.125, .375, .625, .875):
                cube((x + .125, y + dy, z + .875), (x + .875, y + dy + .0625, z + .9375), 'iron_block')
        elif material == 'lever':
            cube((x + .3125, y + .25, z), (x + .6875, y + .75, z + .25), 'iron_block')
        elif material == 'stone_button':
            cube((x + .3125, y + .375, z + .875), (x + .6875, y + .625, z + 1), material)
        else:
            cube(p, (x + 1, y + 1, z + 1), material)
    for _, vertices, color in sorted(faces, key=lambda f: f[0]):
        d.polygon(vertices, fill=color)
        d.line(vertices + vertices[:1], fill=tuple(round(c * .72) for c in color), width=1)
    if vertical:
        text(855, 795, 'Горловина 3 м · шахта 15 м вниз', 23, '#eaae5b', True)
        text(855, 838, 'Восьмигранный обод вровень с землёй.\nОткрытая красная крышка, петли и запор.\nНастенная лестница до уровня бункера.', 20)
    else:
        text(855, 795, 'Проём 5 × 7 м · крышка 7 × 9 м', 23, '#eaae5b', True)
        text(855, 838, 'Пять блоков ширины на всём спуске.\nПоднятая крышка, петли, боковые упоры.\nПорог заподлицо с площадкой, без дверей.', 20)
    text(855, 944, 'Здесь упрощены текстуры, свет и мелкие модели.\nЭто схема геометрии, а не визуальная приёмка.', 17, '#98a5aa')
    im.save(output)
    print(output)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--backup', type=Path)
    parser.add_argument('--vertical-preview', action='store_true')
    parser.add_argument('--output', type=Path, default=Path(__file__).with_name('B12_REWORK_PLAN.png'))
    args = parser.parse_args()
    render(args.output, args.backup, args.vertical_preview)
