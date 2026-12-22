# Modpack workspace

`_dev/modpack/` содержит переносимую часть конфигурации сборки, а не живую копию Prism Launcher instance.

Размещай здесь:

- `overrides/config/` — конфиги, которые должны поставляться с проектом;
- `overrides/defaultconfigs/` — дефолтные конфиги;
- `overrides/resourcepacks/` — проектные resource packs;
- `overrides/tacz/` — дополнительные TaCZ gun packs, которые копируются в
  `minecraft/tacz/`;
- `overrides/tacz/00_project_y_ammo_boxes.zip` — текстуры иконок патронов
  в слот (тот же namespace `tacz`, перекрывает дефолтные ассеты);
- `overrides/tacz/01_project_y_ammo_stack.zip` — data-оверрайд:
  `stack_size: 300` для всех обычных калибров (тяжёлые 40mm и rpg_rocket
  не трогаются). TaCZ читает паки из `minecraft/tacz/` по алфавиту и
  побеждает первый совпавший файл, поэтому пак обязан сортироваться
  раньше `tacz_default_gun` — не переименовывать;
  пути внутри ZIP должны использовать `/`, например
  `data/tacz/index/ammo/9mm.json`. Обратные слеши вызывают ошибку
  `UnionFileSystem$NoSuchFileException` при сканировании пака Forge/TaCZ;
- `overrides/tacz/02_project_y_extended_mags.zip` — текстуры иконок
  обвесов расширенного магазина (`extended_mag_1..3`, `light_extended_mag_1..3`,
  `shotgun_extended_mag_1..3`, `sniper_extended_mag_1..3`) в слот с
  прозрачным фоном; собирается из `_dev/assets-source/tacz-extended-mags/`;
- `overrides/tacz/zz_project_y_weapon_balance.zip` — data-оверрайд баланса
  оружия (FN FAL: повышен урон и смягчено падение урона с дистанции под
  3 выстрела по «Булату» вместо 5–6 у G3). Должен сортироваться **после**
  `tacz_default_gun`, так как `DelegatingPackResources.listResources`
  перебирает делегаты по порядку и при `data/`-сканировании побеждает
  последний совпавший файл;
- `overrides/shaderpacks/` — выбранные shader packs или их manifest;
- `catalog/` — список модов, версии, назначение и обязательность.

Не складывай сюда `saves/`, `logs/`, `crash-reports/`, кэш Prism или пользовательские настройки. Live-данные находятся во внешнем instance `Project Y - TaCZ`.

`Project_Y_Atmosphere.zip` и `Project_Y_Zone_Lite.zip` — генерируемые архивы,
которые не входят в Git. Их исходники находятся в `_dev/assets-source/`;
`build-atmosphere-pack.ps1` и `build-zone-lite.ps1` пересобирают паки,
а `_dev/build-mod.bat` вызывает их через скрипты установки.
