"""Build a persistent, offline ZCraft contact-sheet atlas from registered IDs.

Uses installed authored models/textures, never starts Minecraft or writes worlds.
The existing software renderer's unsupported models remain explicit error cards.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from preview_zcraft_props import Models, render

ROOT = Path(__file__).resolve().parents[3]
DEFAULT_OUTPUT = ROOT / '_dev/docs/workflow/zcraft-atlas'


def catalogue(path):
    group = ''
    result = {}
    for line in path.read_text(encoding='utf-8').splitlines():
        if line.startswith('## '):
            group = line[3:]
        if line.startswith('| `'):
            columns = line.split('|')
            for name in re.findall(r'`([a-z0-9_]+)`', columns[1]):
                if name in result:
                    raise ValueError('Duplicate catalogue ID: ' + name)
                result[name] = (group, columns[2].strip())
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, default=DEFAULT_OUTPUT)
    args = parser.parse_args()
    labels = catalogue(ROOT / '_dev/docs/workflow/zcraft-catalog.md')
    # Exact-variant descriptions take priority over a deliberately broad family row.
    spec = (ROOT / '_dev/docs/workflow/zcraft-props.md').read_text(encoding='utf-8')
    for line in spec.splitlines():
        if line.startswith('| `'):
            columns = line.split('|')
            for name in re.findall(r'`([a-z0-9_]+)`', columns[1]):
                if name in labels:
                    labels[name] = (labels[name][0], columns[2].strip() + '. ' + columns[3].strip())
    models = Models()
    try:
        names = [line.split('#', 1)[0].strip() for line in
                 models.jar.read('block_list.txt').decode('utf-8-sig').splitlines()]
        names = [name for name in names if name]
        if len(names) != len(set(names)) or set(names) != set(labels):
            raise ValueError('Registration and catalogue differ; update catalogue first')
        names.sort(key=lambda name: (labels[name][0], re.sub(r'\d+', lambda m: m[0].zfill(5), name)))
        output = args.output.resolve()
        output.mkdir(parents=True, exist_ok=True)
        font = ImageFont.truetype('C:/Windows/Fonts/arial.ttf', 17)
        small = ImageFont.truetype('C:/Windows/Fonts/arial.ttf', 14)
        entries = []
        sheets = []
        for start in range(0, len(names), 18):
            batch = names[start:start + 18]
            sheet = Image.new('RGB', (1200, 280 * ((len(batch) + 2) // 3)), (22, 27, 30))
            draw = ImageDraw.Draw(sheet)
            sheet_name = f'sheet-{start // 18 + 1:02}.webp'
            for i, name in enumerate(batch):
                x, y = i % 3 * 400, i // 3 * 280
                entry = dict(id=name, group=labels[name][0], role=labels[name][1],
                             sheet=sheet_name, x=x, y=y, width=400, height=280)
                draw.text((x + 8, y + 6), name, font=font, fill=(240, 231, 209))
                try:
                    faces = models.faces(name)
                    points = np.concatenate([face[0] for face in faces])
                    entry['bounds_south'] = [points.min(axis=0).tolist(), points.max(axis=0).tolist()]
                    entry['status'] = 'rendered'
                    draw.text((x + 8, y + 31), 'SOUTH | NW / SE | ' + ' x '.join(
                        f'{v:.2f}' for v in np.ptp(points, axis=0)) + ' m', font=small, fill=(175, 185, 192))
                    sheet.paste(render(faces, -35, (198, 218)), (x, y + 55))
                    sheet.paste(render(faces, 145, (198, 218)), (x + 200, y + 55))
                except (KeyError, ValueError, AssertionError) as error:
                    entry.update(status='unsupported', error=f'{type(error).__name__}: {error}')
                    draw.text((x + 8, y + 82), 'Модель не удалось отобразить', font=font, fill=(245, 170, 130))
                    draw.text((x + 8, y + 115), entry['error'][:48], font=small, fill=(175, 185, 192))
                entries.append(entry)
            sheet.save(output / sheet_name, quality=88, method=6)
            sheets.append(sheet_name)
            print(f'{sheet_name}: {min(start + 18, len(names))}/{len(names)}', flush=True)
        manifest = dict(format=1, jar=Path(models.jar.filename).name,
                        jar_sha256=hashlib.sha256(Path(models.jar.filename).read_bytes()).hexdigest(),
                        facing='south', views_degrees=[-35, 145], entries=entries)
        (output / 'index.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        links = '\n'.join(f'- [Лист {i + 1}]({sheet})' for i, sheet in enumerate(sheets))
        (output / 'README.md').write_text(
            '# Иллюстрированный каталог ZCraft\n\n'
            '[Открыть каталог с поиском](index.html) · [Спецификация](../zcraft-props.md)\n\n'
            'Все зарегистрированные варианты показаны с двух сторон. Размеры — геометрия '
            'модели в SOUTH, не коллизии. Масштаб подгоняется к карточке; сравнивать по линейке '
            'и размерам. Ошибки рендера явно отмечены. Изображения не заменяют осмотр в окружении.\n\n'
            'Обновление: `py -3 _dev/tools/map-adapt/build_zcraft_atlas.py`. '
            'Зависимости те же, что у `preview_zcraft_props.py`: Pillow и NumPy.\n\n' + links + '\n', encoding='utf-8')
        # Inline metadata: file:// works without a server or fetch permissions.
        payload = json.dumps(entries, ensure_ascii=False).replace('<', '\\u003c')
        html = '''<!doctype html><html lang="ru"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>ZCraft — выбор пропсов</title>
<style>body{font:15px system-ui;color:#e5e7eb;background:#171c20;margin:24px}a{color:#e2c17c}
input,select,button{padding:10px;margin:5px 10px 5px 0;background:#252c32;color:inherit;border:1px solid #55616b;border-radius:6px}
#cards{display:flex;flex-wrap:wrap;gap:18px;margin-top:20px}.card{width:400px;max-width:100%;background:#222a30;border-radius:8px;overflow:hidden}
.image{width:400px;height:280px;transform-origin:top left}.crop{height:280px;overflow:hidden}.text{padding:12px;overflow-wrap:anywhere}
small{color:#aab7c1}h1{font-size:24px}@media(max-width:450px){body{margin:10px}.crop{height:224px}.image{transform:scale(.8)}}</style>
<h1>ZCraft: сравнение пропсов</h1><p><a href="../zcraft-props.md">Правила выбора</a> · <a href="../zcraft-catalog.md">Назначение предметов</a></p>
<p>Два ракурса каждого точного ID. Размеры относятся к модели, а не коллизиям. Номера могут менять функцию предмета.</p>
<input id="query" type="search" placeholder="ID, предмет или назначение" aria-label="Поиск">
<select id="group" aria-label="Назначение"><option value="">Все назначения</option></select>
<label><input id="errors" type="checkbox">Только ошибки рендера</label>
<p id="count" aria-live="polite"></p><div id="cards"></div><button id="more">Показать ещё</button>
<script>const items=PAYLOAD;const q=document.querySelector('#query'),g=document.querySelector('#group'),e=document.querySelector('#errors');
for(const v of [...new Set(items.map(i=>i.group))]){const o=document.createElement('option');o.value=o.textContent=v;g.append(o)}
let filtered=[],shown=0;function add(){const box=document.querySelector('#cards');for(const item of filtered.slice(shown,shown+36)){
const card=document.createElement('article');card.className='card';const crop=document.createElement('div');crop.className='crop';
const pic=document.createElement('div');pic.className='image';pic.setAttribute('role','img');pic.setAttribute('aria-label',item.id+' — два ракурса');
pic.style.backgroundImage='url("'+item.sheet+'")';pic.style.backgroundPosition='-'+item.x+'px -'+item.y+'px';crop.append(pic);card.append(crop);
const text=document.createElement('div');text.className='text';const id=document.createElement('strong');id.textContent=item.id;text.append(id);
const role=document.createElement('p');role.textContent=item.role;text.append(role);const group=document.createElement('small');group.textContent=item.group;text.append(group);card.append(text);box.append(card)}
shown=Math.min(shown+36,filtered.length);document.querySelector('#more').hidden=shown>=filtered.length;document.querySelector('#count').textContent='Найдено '+filtered.length+' из '+items.length+' · показано '+shown}
function filter(){const term=q.value.toLowerCase().trim();filtered=items.filter(i=>(!g.value||i.group===g.value)&&(!e.checked||i.status!=='rendered')&&(!term||(i.id+' '+i.role+' '+i.group).toLowerCase().includes(term)));shown=0;document.querySelector('#cards').replaceChildren();add()}
q.addEventListener('input',filter);g.addEventListener('change',filter);e.addEventListener('change',filter);document.querySelector('#more').addEventListener('click',add);filter();</script></html>'''
        (output / 'index.html').write_text(html.replace('PAYLOAD', payload), encoding='utf-8')
        print(json.dumps(dict(total=len(entries), unsupported=sum(e['status'] != 'rendered' for e in entries))))
    finally:
        models.jar.close()


if __name__ == '__main__':
    main()
