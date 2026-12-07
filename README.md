# RaidPack

RaidPack — модификация Minecraft 1.20.1 в стиле S.T.A.L.K.E.R. с рейдами,
лутом, NPC, зонами, бронёй и оружием TaCZ.

Многие ассеты взяты из старых версий STALCRAFT (мутанты, модели брони и некоторые иконки)
Так же используется звуковой пак https://www.moddb.com/mods/stalker-anomaly/addons/audio-expansion 
Исходная версия карты, которая в последствии была доработана под рейдовую систему https://www.planetminecraft.com/project/stalcraft-map-kostyakov-aleksvasev/

## Что собирается

ForgeGradle собирает единый jar `examplemod` из всех девяти каталогов модов
`01`–`09`. Назначение каждого модуля описано в
[`mods/README.md`](mods/README.md), а подключённые исходники и ресурсы — в
[`_dev/build.gradle`](_dev/build.gradle). Границы игровых доменов описаны в
[`карте доменов`](_dev/docs/architecture/module-map.md).

## Запуск и ручная проверка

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
