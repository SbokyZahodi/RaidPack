# Пискля П-01: эргономичная высокополигональная модель

Авторский исходник и игровой экспорт обновлённой модели «Пискли»
`examplemod:detector_otklik` (в духе карманного детектора «Отклик»).
ID предмета, торговля и сейвы не менялись.

## Что это

- 8 552 треугольника, 4 820 граней (квады и треугольники), 0,76 MiB.
- Эргономичный силуэт: суженная прорезиненная рукоять с боковыми рёбрами хвата,
  расширенная верхняя головная часть под углом 22° к игроку, гладкий скруглённый
  купол без лишних мелких наклеек и текстового шума.
- 10 материалов: оливковый корпус (`shell` / `shell_dark`), тёмная анодированная
  лицевая панель (`gunmetal`), резина, сталь, тёмная сталь, латунь, линза,
  прокладки и индикатор питания.
- Собственные текстуры Project Y (`512²` корпус/резина/металл/латунь/линза,
  отдельная яркая `lens_lit.png` для вспышки контакта, `256²` статусный диод).
- Ключевые детали: крупная выпуклая янтарная линза с латунным кольцом,
  защитный козырёк сверху и две тонкие защитные дуги; фрезерованные прорези
  динамика; зелёный светодиод питания; откидная боковая антенна на шарнире со
  слотом укладки на правом борту; боковое колёсико настройки под большой палец,
  ползунок питания, задний батарейный люк и проушина под темляк.

## Исходники и проверка

```powershell
py -3 _dev/assets-source/items/detector-pisklya/highpoly/build.py
py -3 _dev/assets-source/items/detector-pisklya/highpoly/validate.py
py -3 _dev/assets-source/items/detector-pisklya/highpoly/render_preview.py
py -3 _dev/assets-source/items/detector-pisklya/highpoly/verify_runtime.py
```

`build.py` пишет в `out/`:

- `detector_pisklya_hi.obj` — игровая геометрия в блочных координатах 0..1;
- `detector_pisklya_hi.mtl` — обычные материалы (линза в выключенном состоянии);
- `detector_pisklya_hi.json` — item-модель `forge:obj` с display-трансформами;
- `detector_pisklya_hi_contact.mtl` — материалы контакта (`Ka 1 1 1` и
  `lens_lit.png` для яркой вспышки янтарной линзы);
- `detector_pisklya_hi_contact.json` — контактная модель с `mtl_override`;
- `detector_otklik.json` — готовая item-модель с `overrides` (копируется в
  runtime под именем `detector_otklik.json`);
- `textures/*.png` — исходные текстуры.

## Интеграция

Игровые файлы в модуле Content:

- `mods/05-project-y-content/src/main/resources/assets/examplemod/models/item/detector_otklik.json`
- `mods/05-project-y-content/src/main/resources/assets/examplemod/models/item/detector_pisklya_hi.*`
- `mods/05-project-y-content/src/main/resources/assets/examplemod/textures/item/detector_pisklya_hi/*.png`

## Что проверить в игре

Основная и левая рука, посадка рукояти в ладонь и наклон панели в первом лице;
GUI, инвентарь (читаемость силуэта и лампы), дроп и рамка; появление и потеря
контакта с артефактом, вспышка линзы днём и ночью; F5, смена слота, рукав брони.
Игровое тестирование выполняет пользователь.
