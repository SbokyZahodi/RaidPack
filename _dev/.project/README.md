# Project metadata

`project.json` — единый источник правды для ключевых ограничений окружения.

Особенно важные поля:

- `game.minecraftVersion` — зафиксированная версия Minecraft;
- `game.instance.name` и `game.instance.path` — рабочий Prism Launcher instance;
- `game.launch.policy` — запрет альтернативных способов игрового запуска;
- `game.launch.shortcut` — единственный проектный ярлык запуска;
- `workflow.prismInstanceIsExternal` — Prism instance находится вне исходного дерева и не дублируется в репозитории.
- `workflow.customModsRoot` — корневая папка собственных модов;
- `workflow.activeCustomMod` — мод, который сейчас собирается Gradle-проектом из `_dev`.

По умолчанию путь разворачивается через `%APPDATA%`. На другой установке можно
задать переменную окружения `PROJECT_Y_PRISM_INSTANCE`; она имеет приоритет над
значением из `project.json`. Если имя instance или путь к нему изменятся,
сначала обнови этот файл, `_dev/gradle.properties`, `_dev/build-mod.bat` и
создай локальный ярлык командой `_dev/tools/setup-project.ps1`, затем запусти
проверку проекта.
