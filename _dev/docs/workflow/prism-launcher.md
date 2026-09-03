# Prism Launcher и игровой запуск

## Зафиксированная конфигурация

Рабочий instance:

- Prism Launcher: `Project Y - TaCZ`;
- Minecraft: `1.20.1`;
- Forge runtime: `47.4.10`;
- Java: `17`;
- путь по умолчанию: `%APPDATA%/PrismLauncher/instances/Project Y - TaCZ`;
- другой путь: переменная окружения `PROJECT_Y_PRISM_INSTANCE`.

Проверяемые значения находятся в `_dev/.project/project.json`. Фактическая версия Prism instance подтверждается файлом `mmc-pack.json`.

## Единственное правило запуска

Игру запускать только двойным кликом по локальному ярлыку:

```text
F:/project-y/Project Y - TaCZ.lnk
```

После клонирования ярлык создаётся командой:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File _dev/tools/setup-project.ps1
```

Файл `.lnk` не хранится в Git, потому что путь к установленному Prism
Launcher отличается на разных компьютерах.

Ярлык запускает `prismlauncher.exe` с аргументом `--launch "Project Y - TaCZ"`. Не использовать для игрового тестирования:

- запуск instance вручную из списка Prism Launcher;
- ярлыки на рабочем столе или в панели задач;
- `gradlew runClient`;
- сторонние launch-скрипты.

`_dev/build-mod.bat` только собирает мод и копирует jar в `minecraft/mods`; он не запускает игру.

## Перед запуском

ИИ-агент выполняет сборку и неигровые проверки. Он не запускает Prism Launcher или игру. Игровую проверку выполняет пользователь.

После изменения кода:

1. ИИ-агент выполняет `_dev/build-mod.bat`.
2. ИИ-агент убеждается, что сборка завершилась без ошибок.
3. ИИ-агент запускает `_dev/tools/verify-project.ps1`, если менялись пути или настройки.
4. Пользователь запускает игру через проектный `.lnk` и проверяет изменённое поведение внутри Minecraft.

Папка `_dev/run/` относится к ForgeGradle и не должна использоваться как замена Prism instance.
