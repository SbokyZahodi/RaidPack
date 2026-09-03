# Project Y

Project Y — модификация Minecraft 1.20.1 в стиле S.T.A.L.K.E.R. с рейдами,
лутом, NPC, зонами, бронёй и оружием TaCZ.

Репозиторий содержит исходники собственных модов, runtime-ресурсы, конфиги
модпака, переносимый ресурс-пак и сборочный проект ForgeGradle. Живой Prism
Launcher instance, сохранения, логи и кэш в репозиторий не входят.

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

В меню Minecraft включи ресурс-пак `STALCRAFT_OFT_PACK_1.20.1_Adapted.zip`,
если он ещё не включён. Его содержимое уже подготовлено под Minecraft `1.20.1`.

Если instance находится не в стандартном `%APPDATA%`, перед командами задай:

```powershell
$env:PROJECT_Y_PRISM_INSTANCE = 'C:\path\to\PrismLauncher\instances\Project Y - TaCZ'
```

Если Java 17 не добавлена в `PATH`, задай переменную `JAVA_HOME` на JDK 17.
Для проверки окружения отдельно используй:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File _dev/tools/verify-project.ps1
```

## Что собирается

Сейчас ForgeGradle собирает единый jar `examplemod` из следующих доменов:

- `01-project-y-core` — общая регистрация, HUD, экраны, инвентарь, сетевой слой
  и серверные зоны;
- `02-project-y-ai` — рейдовый отряд TACZ NPC и рюкзак добычи;
- `03-project-y-extraction` — рейдовый цикл и точки эвакуации;
- `05-project-y-content` — 28 комплектов брони OFT Legacy;
- `06-project-y-movement` — повышенный шаг и визуальный наклон камеры.

`04-project-y-zone` пока содержит архитектурную заготовку будущих аномалий и
состояния Зоны. Подробная карта находится в
[`_dev/docs/architecture/module-map.md`](_dev/docs/architecture/module-map.md).

## Запуск и ручная проверка

После успешной сборки игру запускай только через созданный в корне ярлык
`Project Y - TaCZ.lnk`. Проверь внутри игры:

1. загрузку титульного экрана и переходы меню;
2. клавишу `E`, кастомный инвентарь, оружейные и броневые слоты;
3. команды `/projecty zones ...` и импорт `project_y_zones.json`;
4. `/projecty raid validate`, старт рейда, NPC и рюкзак добычи;
5. отображение моделей брони, HUD и подъём по ступенчатым склонам.

Игровой запуск и поведенческое тестирование из скриптов сборки не выполняются.

## Структура

- `mods/` — исходники и runtime-ресурсы собственных модов;
- `_dev/` — Gradle wrapper, скрипты, документация и переносимые overrides;
- `PROJECT_DESCRIPTION.md` — описание направления проекта;
- `PROJECT_RULES.md` — обязательные правила разработки и проверки.
