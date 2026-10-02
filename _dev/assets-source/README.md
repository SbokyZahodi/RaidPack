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

## Звуки интерфейса

UI-сэмплы в `01-project-y-core` лежат в
`mods/01-project-y-core/src/main/resources/assets/examplemod/sounds/ui/`.
`audio/ui-sources-cc0.json` фиксирует раннюю CC0-версию набора; для текущих
файлов источники перечислены ниже.

### Audio Expansion (S.T.A.L.K.E.R. Anomaly, ModDB) — проприетарно

Часть UI-звуков взята из аудио-оверхола **Audio Expansion** для S.T.A.L.K.E.R.
Anomaly (`https://www.moddb.com/mods/stalker-anomaly/addons/audio-expansion`).
Автор: **Aphrodite_child**, соавторы и источники по README аддона:
Relax_68, maid, HarukaSai, Brainscorched, GSC, Oleh, Shrike. Лицензия аддона
проприетарная — звуки используются внутри проекта (модпак для приватной игры),
ре-дистрибуция как отдельного ассет-пака запрещена. Сэмплы конвертированы в
OGG mono 44.1 kHz, громкость выровнена (loudnorm, TP −3 dB):

- `item_pickup_1.ogg` — `inv_item_take`;
- `item_pickup_2.ogg` / `item_pickup_3.ogg` — `inv_items_generic_2/4`;
- `item_place_1.ogg` — `inv_slot`;
- `item_place_2.ogg` — `inv_slot_backpack`;
- `drop.ogg` — `inv_drop`;
- `armor_1.ogg` — `inv_slot_armor`;
- `armor_2.ogg` — `inv_slot_helmet` (оставлен в ресурсах, но не назначен единственному слоту нагрудной брони);
- `click_1.ogg` — `ui_menu_click`;
- `sort.ogg` — `inv_items_cloth_1`;
- `coin.ogg` — `inv_items_money_coin_1`;
- `pda_open.ogg` — `inv_items_pda_1` (звук обращения с ПДА вместо `inv_ruck_on`);
- `pda_close.ogg` — `inv_items_pda_2`;
- `pda_tab.ogg` — `pda_btn_press`.
- `weapon_1.ogg` / `weapon_2.ogg` / `weapon_3.ogg` — `inv_slot_ar` / `inv_slot_dmr` / `inv_slot_pistol`;
- `quickslot_1.ogg` / `quickslot_2.ogg` — `inv_items_generic_1/3`.

Открытие и закрытие инвентаря (`backpack_open.ogg` и `backpack_close.ogg`)
восстановлены как пара звуков молнии из резервной копии UI-пака
`sounds_ui_v4_2026-09-22_13-21.zip`. Обычный клик интерфейса `ui_click`
использует тот же `pda_tab.ogg`, что и переключение вкладок ПДА; прежние
`click_*.ogg` оставлены в ресурсах, но не назначены этому событию.

Попадание пули по незащищённому персонажу использует `combat/flesh_hit.ogg`
из встроенного набора `tacz_default_gun` мода TaCZ 1.1.8; звук разделки
`search/skin_*` оставлен только для попаданий мутантов.

### Kenney (CC0) — оставшиеся звуки

Kenney RPG Audio (`https://kenney.nl/assets/rpg-audio`):

- `item_deny.ogg` — `metalLatch`.

Kenney UI Audio (`https://kenney.nl/assets/ui-audio`): `click_2.ogg`,
`click_3.ogg` (`switch1` / `switch3`).

Kenney Interface Sounds (`https://kenney.nl/assets/interface-sounds`):
`confirm.ogg` (`confirmation_001`).
