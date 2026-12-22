# Исходные ассеты

Здесь лежат материалы, которые являются источником для конвертации, рендера или
ручной подготовки. Они не должны подключаться в jar напрямую.

Здесь сохранены оригиналы аудио, текстуры, концепты интерфейсов и загрузчика,
скины NPC, исходники шейдера Zone Lite и скрипты подготовки ресурсов.
Они нужны для повторной конвертации и дальнейшей разработки.

- `audio/` — оригиналы звуков, сведения об источниках и рецепты обработки;
- `textures/`, `vegetation/`, `tacz-ammo/` — исходные текстуры и материалы;
- `ui/`, `ui-concepts/`, `loading/` — визуальные концепты и промпты;
- `npc-skins/` — исходники скинов NPC;
- `atmosphere/`, `zone-lite/` — исходники атмосферного пака и шейдера;
- `blowout-sky/` — панорама неба выброса из StalCraft 2019 и заметки о преобразовании;
- Runtime-копии ассетов находятся в `mods/*/src/main/resources/assets/`.
- Папки `_dev/build/`, `_dev/.gradle/` и `_dev/run/` генерируются автоматически и
  не редактируются вручную.

## Небо выброса

Кубмапа `gloomycore:sky/world0/test_ejection.ol` из StalCraft 2019 преобразована
в эквиректангулярную панораму 2048×1024 и лежит в runtime-ресурсах
`01-raidpack-core`. Шейдер `blowout_skybox` сэмплирует её по направлению
камеры; источник, преобразование и проверки описаны в
[`blowout-sky/README.md`](blowout-sky/README.md) и
[`blowout.md`](../docs/workflow/blowout.md).

## Звуки выброса

Звуки выброса из пользовательского Audio Expansion находятся в `audio/blowout/`:
оригиналы, точные пути архива и рецепты — `sources/` и `sources.json`.
`prepare_blowout_audio.py` собирает предвестники, ветер, гул, удары и затухание
в runtime-ресурсы `01-raidpack-core`. Детали и игровые сценарии проверки:
[`blowout.md`](../docs/workflow/blowout.md).

## Звуки обыска мутантов

`loot_skin` в `01-raidpack-core` использует один звук `search/skin.ogg` из
пользовательского `Audio_Expansion.8.7z`: `efp_meat_pickup_1.ogg`, раздел
`Selections/Backpack - Inventory/gamedata/sounds/interface/items/`.
При первом обыске тела мутанта запись проигрывается один раз, без случайного
выбора или изменения высоты тона; обычный обыск сохраняет шорохи.
Оригинал, SHA-256 и рецепт конвертации находятся в `audio/search/sources/`,
`audio/search/skin-sources.json` и `audio/search/prepare_skin_audio.py`.
Обработка: полная запись 0,75 с, mono 44,1 кГц Vorbis, выравнивание громкости,
ограничение пиков и короткие затухания. Лицензионный режим тот же, что у
UI-сэмплов Audio Expansion ниже.

Прежние CC0-сэмплы Freesound сохранены в ресурсах, но не назначены событию:

- `skin_1.ogg` — `slashkut.wav` by Abyssmal (Freesound #35213), CC0;
- `skin_2.ogg` — `Sword stab 3` by ihitokage (Freesound #395372), CC0;
- `skin_3.ogg` — `Sword stab 2` by ihitokage (Freesound #395373), CC0.

## Звуки интерфейса

UI-сэмплы в `01-raidpack-core` лежат в
`mods/01-raidpack-core/src/main/resources/assets/raidpack/sounds/ui/`.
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

Открытие и закрытие инвентаря (`inventory_open.ogg` и `inventory_close.ogg`)
используют парные `inv_open`/`inv_close` из раздела Audio Expansion
`Selections/Backpack - Inventory/gamedata/sounds/interface/`. Полные записи
1,09/0,80 с сохранены в исходном темпе; экспорт — mono 48 кГц, короткие фейды
и согласование уровня. Исходники, генератор `prepare_inventory_pair.py`
и `pair-manifest.json` с SHA-256 — в `audio/inventory/`.

Старые `backpack_open.ogg` и `backpack_close.ogg` из резервной копии UI-пака
`sounds_ui_v4_2026-09-22_13-21.zip` оставлены для сравнения.
Обычный клик интерфейса `ui_click` использует `ui/click_smooth.ogg`,
вариант «Плавнее» из [подборки кликов](audio/ui-audition/click.html).
Экспорт выполняет `py -3 _dev/assets-source/audio/ui-audition/build.py --export-smooth-click`.
Для переключения вкладок ПДА используется `ui/pda_tab.ogg`.

Старая молния открытия оказалась слишком тяжёлой для частого использования:
0,87 с, −16 LUFS и пик −1,9 dBFS — на 6–9 дБ громче остальных UI-звуков.
Событие `ui_backpack_open` ранее использовало `backpack_open_soft.ogg` —
новую внешнюю запись **Inventory Open** by Fission9 (Freesound #568992, CC0),
а не фрагмент уже существующего звука проекта. Запись обрезана до 0,46 с,
профильтрована (срез ниже 120 Гц и выше 4,5 кГц), сжата и выровнена по RMS
до −23,5 dBFS (пик −7,7 dBFS); звук воспроизводился на громкости 0,62 вместо 0,72.
Прежние `backpack_open.ogg` и `backpack_close.ogg` оставлены в ресурсах как
источники и для сравнения.

Для прослушивания прежних вариантов откройте страницу
`audio/inventory/index.html`; новые записи, манифест и runtime-копию выбранного
варианта собирает `audio/inventory/prepare_inventory_audio.py`
(Python 3 + numpy + ffmpeg). Источники, авторы и лицензии перечислены в
`audio/inventory/sources-freesound/sources.json` (все — Freesound CC0).
Страница локальная, показывает старый звук и семь новых внешних записей,
умеет выравнивать громкость, повторять звук восемь раз и делать A/B со старым.

## Звуки получения урона и попаданий

Набор `combat/` в `01-raidpack-core` подготовлен из пользовательского
`Audio_Expansion.8.7z` (версия 1.1.6 по `fomod/info.xml`, автор в этом файле —
`Ani HVX - GSC`). Отобранные оригиналы и точные пути внутри архива сохранены в
`audio/combat/sources/` и `audio/combat/sources.json`.

- `body_1..4.ogg` — короткие отфильтрованные фрагменты
  `monsters/bloodsucker/attack_hit_0/2/4/6`, дополненные глухим ударом и тканью
  из `inv_slot_armor` и `inv_items_cloth_2`;
- `mutant_1..3.ogg` — более тяжёлые варианты из `attack_hit_3/5/6` и того же
  фоли снаряжения;
- `armor_1..3.ogg` — короткие удары из `inv_slot_helmet` и `inv_slot_armor`.

Обработка: mono 44.1 kHz Vorbis, длина 0.30–0.43 с, короткие затухания,
выравнивание громкости и ограничение пиков. Пересборка:
`py -3 _dev/assets-source/audio/combat/prepare_combat_audio.py` (нужен ffmpeg).
Лицензионный режим тот же, что у уже используемых Audio Expansion UI-сэмплов.
Раздел `BulletImpactRemove` содержит тишину и не используется.

Локальный игрок получает звук тела при попадании пули без брони и при
обычном уроне (включая падение, огонь, утопление и замерзание); при попадании
пули в броню — удар снаряжения. Атака мутанта сохраняет тяжёлый телесный
звук и с бронёй, с тихим слоем снаряжения. Ванильные подзвуки атаки и повтор
удара при сильном уроне убраны. Замена ванильного hurt относится только к
локальному игроку; серверный пакет попадания отменяет отложенный общий звук.
`search/skin.ogg` используется для разделки, а прежний `combat/flesh_hit.ogg`
из TaCZ больше не назначен событиям попадания.

### Kenney (CC0) — оставшиеся звуки

Kenney RPG Audio (`https://kenney.nl/assets/rpg-audio`):

- `item_deny.ogg` — `metalLatch`.

Kenney UI Audio (`https://kenney.nl/assets/ui-audio`): `click_2.ogg`,
`click_3.ogg` (`switch1` / `switch3`).

Kenney Interface Sounds (`https://kenney.nl/assets/interface-sounds`):
`confirm.ogg` (`confirmation_001`).

## Звуки аномалий

Раздел `Selections/Anomalies/gamedata/sounds/anomaly` из Audio Expansion
1.1.6 заменяет синтезированные удары и прежний фон восьми типов аномалий.
Оригиналы — `audio/anomalies/sources/`, соответствие файлов и SHA-256 —
`audio/anomalies/sources.json`, обработка — `audio/anomalies/prepare_pack_audio.py`.
Скрипт сохраняет естественные разряды, гравитацию, кислоту, пар, огонь и
телепорт без добавленных синтезированных слоёв; mono 44,1 кГц Vorbis,
обрезка, выравнивание громкости, ограничение пиков, короткие затухания.
Лицензионный режим тот же, что у уже используемых Audio Expansion UI-сэмплов.

## Звуки еды

Записи использования предметов из того же `Audio_Expansion.8.7z`, раздел
`Miscellaneous/ItemUsage`. Оригиналы — `_dev/assets-source/audio/food/sources/`,
соответствие и обрезка — `sources.json` и `prepare_food_audio.py`.
В игре это `food_bread`, `food_sausage`, `food_stew`, `food_energy`
(`mfs_use_bread`, `mfs_use_kolbasa`, `conserva_use`, `energy_drink`).
Лицензионный режим тот же, что у UI-сэмплов Audio Expansion.

## Музыкальный плейлист радиостанции

Треки `radio_music_1..3` (`radio/music/radio_music_N.ogg`) предоставлены
в готовом виде; исходники и параметры кодирования в этом каталоге не ведутся.
События зарегистрированы как потоковая музыка (`stream`) с затуханием по
расстоянию.

## Эмбиент лабораторий и подземелий

Набор `underground/` в `01-raidpack-core` (25 OGG-файлов: постоянный бетонный
room-tone, 3 сменяемых тёмных дрона в стиле Х-18 и 6 семейств пространственных
3D-одношотов) собирается из подтверждённых CC0-записей Freesound и существующих
подземных дронов `audio/combat/tension/sound_*.ogg`. Загрузчик, манифест с
SHA-256 и скрипт мастеринга — в [`audio/underground/`](audio/underground/README.md).
