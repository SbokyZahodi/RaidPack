# Tools

- `setup-project.ps1` создаёт локальный ярлык `Project Y - TaCZ.lnk` после
  установки Prism Launcher и создания instance.
- `verify-project.ps1` проверяет, что проектный ярлык указывает на Prism
  Launcher, запускает правильный instance, что в нём выбран Minecraft `1.20.1`
  и установлены compile/runtime-зависимости.
- `read-instance-path.ps1` печатает путь к зафиксированному Prism instance для проектных скриптов.
- `zone-editor-web/start-zone-editor.bat` запускает внешний редактор зон Project Y на `http://127.0.0.1:8765`.

Путь к instance можно переопределить переменной окружения
`PROJECT_Y_PRISM_INSTANCE`. Ярлык и пользовательские настройки намеренно не
хранятся в Git.

Инструменты только проверяют или подготавливают проект. Они не запускают игру.
