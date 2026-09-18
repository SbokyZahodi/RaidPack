# Исходные ассеты

Здесь лежат материалы, которые являются источником для конвертации, рендера или
ручной подготовки. Они не должны подключаться в jar напрямую.

Сейчас в репозитории нет необработанных ассетов: используемые ресурсы уже
перенесены в соответствующие `mods/*/src/main/resources/`. Новые исходники
можно добавлять сюда, если они действительно нужны для дальнейшей разработки.

- `models/` — 3D-модели;
- `textures/` — исходные текстуры;
- `materials/` — материалы;
- `animations/` — анимации и позы;
- `reference/` — референсы и технические заметки;
- Runtime-копии ассетов находятся в `mods/*/src/main/resources/assets/`.
- Папки `_dev/build/`, `_dev/.gradle/` и `_dev/run/` генерируются автоматически и
  не редактируются вручную.

## Звуки обыска мутантов

`loot_skin` в `01-project-y-core` (резание вместо шороха при обыске тела мутанта)
собран из коротких CC0-сэмплов Freesound; атрибуция не требуется, файлы уже
сконвертированы в OGG и лежат в
`mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/search/`:

- `skin_1.ogg` — `slashkut.wav` by Abyssmal (Freesound #35213), CC0;
- `skin_2.ogg` — `Sword stab 3` by ihitokage (Freesound #395372), CC0;
- `skin_3.ogg` — `Sword stab 2` by ihitokage (Freesound #395373), CC0.
