# Modpack workspace

`_dev/modpack/` содержит переносимую часть конфигурации сборки, а не живую копию Prism Launcher instance.

Размещай здесь:

- `overrides/config/` — конфиги, которые должны поставляться с проектом;
- `overrides/defaultconfigs/` — дефолтные конфиги;
- `overrides/resourcepacks/` — проектные resource packs;
- `overrides/tacz/` — дополнительные TaCZ gun packs, которые копируются в
  `minecraft/tacz/`;
- `overrides/shaderpacks/` — выбранные shader packs или их manifest;
- `catalog/` — список модов, версии, назначение и обязательность.

Не складывай сюда `saves/`, `logs/`, `crash-reports/`, кэш Prism или пользовательские настройки. Live-данные находятся во внешнем instance `Project Y - TaCZ`.

`Project_Y_Atmosphere.zip` и `Project_Y_Zone_Lite.zip` — генерируемые архивы,
которые не входят в Git. Их исходники находятся в `_dev/assets-source/`;
`build-atmosphere-pack.ps1` и `build-zone-lite.ps1` пересобирают паки,
а `_dev/build-mod.bat` вызывает их через скрипты установки.
