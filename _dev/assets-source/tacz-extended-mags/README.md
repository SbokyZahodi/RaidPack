# TaCZ: иконки расширенных магазинов

12 авторских изображений для всех четырёх семейств расширенных магазинов TaCZ
(`extended_mag_1..3`, `light_extended_mag_1..3`, `shotgun_extended_mag_1..3`,
`sniper_extended_mag_1..3`) в `sources/` с настоящей прозрачностью.

Общий стиль: матовая воронёная сталь, полимер и латунь (для дробовика — трубка
удлинителя с красными патронами 12×70), мягкий свет сверху слева, три уровня
различаются конструкцией, сдержанной цветовой лентой (олива / стальной синий /
сливовый) и трафаретом `I`, `II`, `III` на корпусе.

Исходники сгенерированы воспроизводимым WebGL2 PBR-рендерером
`render_sources.py` (512×512 RGBA).

## Сборка

Из корня проекта, Python 3 + Pillow:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File _dev/tools/build-tacz-extended-mag-icons.ps1
```

Экспорт обрезает пустые поля исходника, вписывает объект в 228×228 внутри
PNG 256×256 и применяет мягкое повышение читаемости для тёмных графитовых ячеек.

Проверка готового архива:

```powershell
py -3 _dev/assets-source/tacz-extended-mags/build.py --verify-only
```

Результат: `_dev/modpack/overrides/tacz/02_project_y_extended_mags.zip`.
Runtime-путь: `assets/tacz/textures/attachment/slot/<id>.png`.
При сборке `_dev/build-mod.bat` архив автоматически копируется в
`minecraft/tacz/` рабочего Prism instance.
