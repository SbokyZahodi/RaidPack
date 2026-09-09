# StalWar 1.20.1

Версионируемая карта Project Y для Minecraft `1.20.1`.

- имя мира: `StalWar-1.20.1`;
- instance: `Project Y - TaCZ`;
- исходник зон: [`zones/project_y_zones.json`](zones/project_y_zones.json);
- описание архива и совместимости: [`manifest.json`](manifest.json).

Первые задания выбирают случайные координаты непосредственно внутри
`raid_boundary`, поэтому отдельные точки квестов в разметке карты не нужны.
После обновления JSON обязательно повторно выполните `/projecty zones import`
в восстановленном мире.

Каноническое хранилище снимков — GitHub Releases: теги
`map-stalwar-1.20.1-vX.Y.Z`. Зеркало (append-only, папки `vX.Y.Z`):
[Яндекс.Диск](https://disk.yandex.ru/d/r5kWR5ro-W7tVA).

## Восстановление

1. Скачать все части архива нужной версии:
   `gh release download map-stalwar-1.20.1-v0.1.0` или из зеркала.
2. Собрать архив 7-Zip, открыв файл с расширением `.7z.001`
   (при желании сверить хеши по `SHA256SUMS.txt`).
3. Распаковать папку мира в `minecraft/saves`.
4. Установить моды из `_dev/modpack/catalog/mods.md`.
5. Выполнить `_dev/build-mod.bat`.
6. Скопировать `zones/project_y_zones.json` в корень восстановленного мира и
   выполнить в игре `/projecty zones import`.

Снимок карты не содержит пользовательский прогресс игрока. Это намеренно:
версия должна быть общей для команды и воспроизводиться одинаково.
