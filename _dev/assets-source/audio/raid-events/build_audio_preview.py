"""Standalone audition of the exact current runtime exports; no server or game."""
from pathlib import Path
import base64
import html
import json

HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[3]
SOUNDS=ROOT/'mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/events'
titles={
    'airdrop_rotor':('Вертолёт','Запись зависшего вертолёта; движение источника задаётся игрой.'),
    'airdrop_canopy':('Купол в воздухе','Движение ткани, с паузами между хлопками.'),
    'airdrop_land':('Приземление груза','Глухой физический удар и тихий металлический отклик.'),
    'airdrop_fabric_settle':('Опадание купола','Короткий записанный жест ткани.'),
    'rift_idle':('Установка: холостой ход','Тихая механика; намеренно низкий уровень.'),
    'rift_running':('Установка: работа','Тот же мотор, чуть громче холостого хода.'),
    'rift_start':('Установка: включение','Записанный силовой выключатель и мотор.'),
    'rift_wave':('Установка: переключение','Короткий щелчок автомата.'),
    'rift_finish':('Установка: остановка','Записанный выбег мотора после отключения.'),
}
manifest=json.loads((HERE/'presentation-audio.json').read_text(encoding='utf-8'))
rows=[]
for name,(title,description) in titles.items():
    clip=base64.b64encode((SOUNDS/(name+'.ogg')).read_bytes()).decode()
    duration=manifest[name]['duration']
    rows.append(f'<article><div><strong>{html.escape(title)}</strong><p>{html.escape(description)}</p></div>'
                f'<audio aria-label="{html.escape(title)}" controls preload="metadata" src="data:audio/ogg;base64,{clip}"></audio></article>')
sources=json.loads((HERE/'sources-recorded/sources.json').read_text(encoding='utf-8'))
used={name for info in manifest.values() for name in info['sources']}
links=' · '.join(f'<a href="{html.escape(s["url"])}" target="_blank" rel="noreferrer">{html.escape(s["author"])}</a>'
                 for s in sources if s['file'] in used)
document='''<!doctype html><html lang="ru"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>*{box-sizing:border-box}body{margin:0;color:var(--foreground);font-family:var(--font-sans),sans-serif}
.intro{font-size:14px;line-height:1.55;margin:0 0 14px}article{display:grid;grid-template-columns:minmax(0,1fr) 250px;gap:16px;align-items:center;padding:12px 0;border-top:1px solid var(--border)}strong{font-size:14px}p{font-size:12px;color:var(--muted-foreground);line-height:1.45;margin:5px 0 0}audio{width:100%;height:34px}.credits{font-size:11px;line-height:1.6;color:var(--muted-foreground);margin-top:16px}a{color:var(--primary)}
@media(max-width:500px){article{grid-template-columns:1fr;gap:7px}}
</style><p class="intro">Новая звуковая версия на основе натурных записей. Без синтезированного шума, радиофильтра и искусственной реверберации. В игре звук установки дополнительно тихий и затухает с расстоянием.</p>'''
document+=''.join(rows)+f'<p class="credits">Источники записей, CC0: {links}. Обработка и исходники сохранены в проекте.</p>'
document+='''<script>for(const a of document.querySelectorAll('audio'))a.addEventListener('play',()=>{for(const b of document.querySelectorAll('audio'))if(a!==b)b.pause()});</script></html>'''
(HERE/'audio-preview.html').write_text(document,encoding='utf-8')
print(HERE/'audio-preview.html')
