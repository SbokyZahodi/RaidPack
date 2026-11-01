# Project Y

Project Y — модификация Minecraft 1.20.1 в стиле S.T.A.L.K.E.R. с рейдами,
лутом, NPC, зонами, бронёй и оружием TaCZ.

Репозиторий содержит исходники собственных модов, runtime-ресурсы, конфиги
модпака, переносимый ресурс-пак и сборочный проект ForgeGradle. Живой Prism
Launcher instance, сохранения, логи и кэш в репозиторий не входят.

Отдельный [Project Y Launcher](launcher/README.md) разрабатывается в `launcher/`:
Electron, установка без Prism, подписанные обновления и отдельная доставка карты.
Это локальная alpha с подготовленным подключением издателя;
[схема хранения и выпуска](distribution/README.md). Текущий рабочий запуск
разработчика через проектный ярлык сохраняется.

## Точная конфигурация

- Minecraft `1.20.1`;
- Forge `47.4.10` для игрового instance;
- ForgeGradle использует Forge `47.4.23` для сборки;
- Java `17`;
- Prism Launcher instance: `Project Y - TaCZ`.

Сторонние jar-файлы не копируются в репозиторий. Их версии и назначение
зафиксированы в [`_dev/modpack/catalog/mods.md`](_dev/modpack/catalog/mods.md),
потому что распространение чужих бинарников требует отдельных прав и
лицензий.

## Установка с нуля

Нужны Windows, Prism Launcher и Java 17. В Prism Launcher создай instance с
именем `Project Y - TaCZ`, Minecraft `1.20.1` и Forge `47.4.10`.

Установи в его `minecraft/mods` обязательные зависимости из каталога:

- TaCZ `1.1.8-hotfix`;
- TACZ: NPCs `2.1.0`;
- Modern UI `3.12.0.1`;
- JourneyMap `6.0.4` — нужна для сборки API-интеграции, в игре overlay остаётся
  необязательным.

Остальные клиентские моды и их версии перечислены там же. После клонирования
репозитория из его корня выполни:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File _dev/tools/setup-project.ps1
_dev/build-mod.bat
```

Первый скрипт создаёт локальный `Project Y - TaCZ.lnk`. Второй собирает все
исходники, копирует jar и проектные конфиги в instance, а также устанавливает
в него ресурс-пак из `_dev/modpack/overrides/resourcepacks/`.

В меню Minecraft включи ресурс-пак `STALKER_X256_PACK_1.20.1_Adapted.zip`,
если он ещё не включён. Его содержимое уже подготовлено под Minecraft `1.20.1`
(адаптация `Stalker_x256_pack_1.5.2-1.8`: переименования текстур после
флаттенинга, `pack_format 15`, только текстуры — без звуков и MCPatcher-частей).

Если instance находится не в стандартном `%APPDATA%`, перед командами задай:

```powershell
$env:PROJECT_Y_PRISM_INSTANCE = 'C:\path\to\PrismLauncher\instances\Project Y - TaCZ'
```

Если Java 17 не добавлена в `PATH`, задай переменную `JAVA_HOME` на JDK 17.
Для проверки окружения отдельно используй:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File _dev/tools/verify-project.ps1
```

## Карта и версии зон

Исходник зон текущей карты находится в
[`maps/stalwar-1.20.1/zones/project_y_zones.json`](maps/stalwar-1.20.1/zones/project_y_zones.json).
Полный сохранённый мир не хранится в истории Git: его контрольные снимки
создаются скриптом `_dev/tools/export-map-version.ps1` и публикуются отдельно.
Архив карты `StalWar-1.20.1` версии `v0.1.0` находится на
[Яндекс.Диске](https://disk.yandex.ru/d/r5kWR5ro-W7tVA). Подробные правила commit,
tag и восстановления находятся в
[`maps/README.md`](maps/README.md) и разделе 6
[`PROJECT_RULES.md`](PROJECT_RULES.md).

## Что собирается

ForgeGradle собирает единый jar `examplemod` из всех девяти каталогов модов
`01`–`09`. Назначение каждого модуля описано в
[`mods/README.md`](mods/README.md), а подключённые исходники и ресурсы — в
[`_dev/build.gradle`](_dev/build.gradle). Границы игровых доменов описаны в
[`карте доменов`](_dev/docs/architecture/module-map.md).

## Запуск и ручная проверка

После успешной сборки игру запускай только через созданный в корне ярлык
`Project Y - TaCZ.lnk`. Проверь внутри игры:

1. загрузку титульного экрана и переходы меню;
2. клавишу `E`, кастомный инвентарь, оружейные и броневые слоты;
3. команды `/projecty zones ...` и импорт `project_y_zones.json`;
4. `/projecty raid validate`, старт рейда, NPC и лутаемые трупы;
5. отображение моделей брони, HUD и подъём по ступенчатым склонам.

Игровой запуск и поведенческое тестирование из скриптов сборки не выполняются.

## Структура

- `mods/` — исходники и runtime-ресурсы собственных модов;
- `_dev/` — Gradle wrapper, скрипты, документация и переносимые overrides;
- `maps/` — версии карт, исходники зон и правила снимков мира;
- `PROJECT_DESCRIPTION.md` — описание направления проекта;
- `PROJECT_RULES.md` — обязательные правила разработки и проверки.

Внутри каждого мода код находится в `src/main/java/`, runtime-ресурсы —
в `src/main/resources/`, неигровые проверки — в `src/test/`.
Исходные ассеты и рецепты подготовки хранятся в `_dev/assets-source/`,
утилиты — в `_dev/tools/`, машинные настройки — в `_dev/.project/`.
`_dev/build/`, `_dev/.gradle/` и dev-runtime генерируются и не входят в Git.
Prism instance с сохранениями и пользовательскими настройками находится
вне репозитория; путь задаёт `_dev/.project/project.json` или
`PROJECT_Y_PRISM_INSTANCE`.

Полный указатель инструкций и архитектуры:
[`_dev/docs/README.md`](_dev/docs/README.md).
