# Документация Project Y

## Основные документы

- [README проекта](../../README.md) — установка, сборка и структура каталогов;
- [Описание проекта](../../PROJECT_DESCRIPTION.md) — направления разработки;
- [Правила проекта](../../PROJECT_RULES.md) и [инструкции агентам](../../AGENTS.md);
- [Кастомные моды](../../mods/README.md) — назначение десяти модулей;
- [Карты](../../maps/README.md) — версии зон и снимки миров;
- [Исходные ассеты](../assets-source/README.md) — оригиналы, рецепты и источники;
- [Утилиты](../tools/README.md) и [модпак](../modpack/README.md).

## Архитектура

- [Редкие события рейда](workflow/rare-raid-events.md) — аирдроп, торговец с охраной,
  неизвестный сталкер, помощь отряду, частота и ручная проверка.
- [Боссы рейда](architecture/bosses.md) — каталог будущих боссов, шанс появления,
  свита, лут, метка на карте и «Полковник» на Агропроме.

- [Карта доменов](architecture/module-map.md) — ответственность и границы;
- [Экономика](architecture/economy.md) — деньги, баланс рейда и цены;
- [Развитие убежища](architecture/hideout-progression.md) — учёный, мастерская, кухня, радио, заказ снаряжения и резервирование мест;
- [Симуляция рейда](architecture/raid-life-simulation.md) и
  [взаимодействия A-life](architecture/alife-interactions.md);
- [Codex-строитель](architecture/codex-builder.md);
- [Гайдлайн интерфейсов](architecture/ui-guidelines.md) — стиль и состояния;
- [Гайдлайн игровых анимаций](architecture/animation-guidelines.md) — масса, инерция, хват, фазы, переходы и ручная проверка;
- [Шейдеры HUD](architecture/hud-shaders.md) — конвейер эффектов и проверки.
- [Разбор Spark от 24.10.2026](architecture/render-performance-2026-10-24.md) — затраты рендера, оптимизация и ручная проверка.

## Рабочие инструкции

- [Палитры пропсов и история построек](workflow/prop-palettes.md) — выбор по действиям,
  сравнение соседних объектов, журнал применения и проверка повторений;
- [Иллюстрированный каталог ZCraft](workflow/zcraft-atlas/README.md) — все варианты,
  два ракурса, размеры и поиск по ID/назначению;

- [Применение предметов ZCraft](workflow/zcraft-props.md) и
  [полный каталог ID](workflow/zcraft-catalog.md) — выбор тары, мебели и оборудования
  по назначению участка, сочетания и правила разнообразия;

- [Prism Launcher](workflow/prism-launcher.md) — окружение и запуск;
- [BlueMap](../tools/bluemap/README.md) — локальный просмотр мира в 3D;
- [Оружейный фонарь TaCZ](workflow/weapon-flashlight.md) — обвес, управление и проверки;
- [Создание персонажа](workflow/character-creation.md) — защищённый шаблон мира;
- [Убежище](workflow/hideout.md) — пять станций, резервирование, мутагены, модификации брони, блюда, музыкальное радио и заказ снаряжения;
- [Обновление карты](workflow/map-update.md) — приёмка построек и обновление базы для новых персонажей;
- [Работа с картой](workflow/map-building.md) — обследование, геометрия, безопасная запись и проверка;
- [Расстановка объектов в помещениях](workflow/interior-layout.md) — участки использования, группы мебели, привязки, проходы и геометрия;
- [Ранний загрузчик](workflow/early-loading-screen.md);
- [Симуляция рейда](workflow/raid-simulation.md) и
  [рейдовые находки](workflow/raid-discoveries.md);
- [Атмосфера](workflow/atmosphere.md) и [выброс](workflow/blowout.md);
- [HUD](workflow/field-hud.md) и [ПДА](workflow/pda.md);
- [Экран смерти](workflow/death-screen.md) — причина смерти и единственная кнопка возрождения;
- [Геометрическая трава](workflow/natural-grass.md) и
  [листва](workflow/natural-foliage.md);
- [Представление еды](workflow/food-presentations.md);
- [Голод и медицина](workflow/hunger.md) — пороги сытости, замедление, урон голодом и стоимость лечения;
- [Артефакты StalCraft](workflow/stalcraft-artefacts.md);
- [Классы и баланс брони](workflow/armor-balance.md) — защита, дыхание, цены и ранги всех костюмов;
- [Физическое тело игрока](workflow/player-ragdoll.md).

Технический источник правды для окружения:
[`_dev/.project/project.json`](../.project/project.json).
