# Документация Project Y

## Основные документы

- [README проекта](../../README.md) — установка, сборка и структура каталогов;
- [Описание проекта](../../PROJECT_DESCRIPTION.md) — направления разработки;
- [Правила проекта](../../PROJECT_RULES.md) и [инструкции агентам](../../AGENTS.md);
- [Кастомные моды](../../mods/README.md) — назначение девяти модулей;
- [Карты](../../maps/README.md) — версии зон и снимки миров;
- [Исходные ассеты](../assets-source/README.md) — оригиналы, рецепты и источники;
- [Утилиты](../tools/README.md) и [модпак](../modpack/README.md).

## Архитектура

- [Карта доменов](architecture/module-map.md) — ответственность и границы;
- [Экономика](architecture/economy.md) — деньги, баланс рейда и цены;
- [Симуляция рейда](architecture/raid-life-simulation.md) и
  [взаимодействия A-life](architecture/alife-interactions.md);
- [Codex-строитель](architecture/codex-builder.md);
- [Гайдлайн интерфейсов](architecture/ui-guidelines.md) — стиль и состояния;
- [Шейдеры HUD](architecture/hud-shaders.md) — конвейер эффектов и проверки.

## Рабочие инструкции

- [Prism Launcher](workflow/prism-launcher.md) — окружение и запуск;
- [Оружейный фонарь TaCZ](workflow/weapon-flashlight.md) — обвес, управление и проверки;
- [Создание персонажа](workflow/character-creation.md) — защищённый шаблон мира;
- [Ранний загрузчик](workflow/early-loading-screen.md);
- [Симуляция рейда](workflow/raid-simulation.md) и
  [рейдовые находки](workflow/raid-discoveries.md);
- [Атмосфера](workflow/atmosphere.md) и [выброс](workflow/blowout.md);
- [HUD](workflow/field-hud.md) и [ПДА](workflow/pda.md);
- [Геометрическая трава](workflow/natural-grass.md) и
  [листва](workflow/natural-foliage.md);
- [Представление еды](workflow/food-presentations.md);
- [Артефакты StalCraft](workflow/stalcraft-artefacts.md);
- [Физическое тело игрока](workflow/player-ragdoll.md).

Технический источник правды для окружения:
[`_dev/.project/project.json`](../.project/project.json).
