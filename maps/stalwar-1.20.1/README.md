# StalWar 1.20.1

Версионируемая карта Project Y для Minecraft `1.20.1`.

- имя мира: `StalWar-1.20.1`;
- instance: `Project Y - TaCZ`;
- исходник зон: [`zones/project_y_zones.json`](zones/project_y_zones.json);
- описание архива и совместимости: [`manifest.json`](manifest.json).

Архив карты версии `v0.1.0`: [скачать с Яндекс.Диска](https://disk.yandex.ru/d/r5kWR5ro-W7tVA).

## Восстановление

1. Скачать архив карты нужной версии из внешнего хранилища.
2. Собрать архив 7-Zip, открыв файл с расширением `.7z.001`.
3. Распаковать папку мира в `minecraft/saves`.
4. Установить моды из `_dev/modpack/catalog/mods.md`.
5. Выполнить `_dev/build-mod.bat`.
6. Скопировать `zones/project_y_zones.json` в корень восстановленного мира и
   выполнить в игре `/projecty zones import`.

Снимок карты не содержит пользовательский прогресс игрока. Это намеренно:
версия должна быть общей для команды и воспроизводиться одинаково.
