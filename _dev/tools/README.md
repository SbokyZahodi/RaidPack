# Tools

- `install-weapon-lighting.ps1` устанавливает закреплённые Open Lights / TACZ
  Open Lights, сверяет SHA-512, применяет конфиг обвеса и переносит клавишу N;
  не запускает игру, требует закрытого Minecraft.
- `test-weapon-lighting.ps1` проверяет установщик на временных экземплярах,
  включая сохранение пользовательского переназначения и отказ при неверном jar.

- `setup-project.ps1` создаёт локальный ярлык `Project Y - TaCZ.lnk` после
  установки Prism Launcher и создания instance.
- `verify-project.ps1` проверяет, что проектный ярлык указывает на Prism
  Launcher, запускает правильный instance, что в нём выбран Minecraft `1.20.1`
  и установлены compile/runtime-зависимости.
- `read-instance-path.ps1` печатает путь к зафиксированному Prism instance для проектных скриптов.
- `export-map-version.ps1` собирает снимок мира: канонизирует JSON зон,
  очищает снимок от пользовательского состояния, создаёт разбитый архив
  7-Zip и контрольные SHA-256.
- `publish-map-release.ps1` публикует неизменяемую версию карты: экспорт,
  commit и тег, зеркало Яндекс.Диска (append-only) и GitHub Release
  с частями архива и `SHA256SUMS.txt`.
- `zone-editor-web/start-zone-editor.bat` запускает внешний редактор зон Project Y на `http://127.0.0.1:8765`.
- `convert-mic.ps1` конвертирует reference-текстуры StalCraft (`.mic` — PNG
  с подменённой 8-байтной сигнатурой) в `.png` с сохранением структуры
  каталогов, проверяет чанк IHDR и печатает габариты каждого файла.
- `import-artefacts.ps1` переимпортирует артефакты из `stalcraft_pre` через
  `sc-file` (`pip install sc-file`): `.mcsa→.obj` и `.ol→.dds` складываются в
  `_dev/assets-source/artefacts/` как 3D-референс вне jar, а `.mic→.png`
  иконки копируются в `05-project-y-content` по provisional-маппингу
  (`.t`-конфиги референса зашифрованы, иконка меняется заменой одного PNG).

Путь к instance можно переопределить переменной окружения
`PROJECT_Y_PRISM_INSTANCE`. Ярлык и пользовательские настройки намеренно не
хранятся в Git.

Инструменты только проверяют или подготавливают проект. Они не запускают игру.
