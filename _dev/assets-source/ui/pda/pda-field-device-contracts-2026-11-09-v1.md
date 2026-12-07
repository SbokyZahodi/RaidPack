# Концепт ПДА в руках — 09.11.2026, v1

Создан встроенным imagegen. Растровый концепт корпуса, хвата и страницы контрактов; не готовая 3D-модель и не игровой скриншот установленной реализации.

Изображение: `pda-field-device-contracts-2026-11-09-v1.png`.

Входы: пользовательский скриншот ПДА `2026-11-09_18.46.39.png` (композиция/данные) и `2026-11-09_18.46.13.png` (палитра нового инвентаря).

Износ относится к корпусу; интерфейс остаётся чистым. Форма прибора, материалы, хват и плотность контрактов служат ориентиром для последующего моделирования и UI. Краткие тексты карточек в генерации — эскиз компоновки, не замена игровых описаний. Код и runtime-ресурсы этим концептом не изменены.

## Полный промпт

```text
Use case: ui-mockup / style-transfer.
Create ONE polished in-game visual concept: a redesigned physical handheld PDA with its contracts interface, seen in first person in the same Minecraft-based survival game as IMAGE 1. IMAGE 1 is the scene, language, gameplay-content and UI reference. IMAGE 2 is ONLY a reference for the approved cool graphite material palette and restrained wear; do not copy its inventory layout. Deliver a single landscape 16:9 game screenshot concept, ideally 1920x1080, not a presentation board.

Preserve the recognizable block-built concrete shelter background and game's Minecraft/TaCZ visual style. The player's two dark-sleeved BLOCKY game hands support the lower sides/back of the PDA; show readable cuboid palm/thumb silhouettes and credible contact, not two huge black cuffs and not photorealistic human fingers. Near frontal view with a modest natural perspective so all display text is readable. Show the complete device and some room around it.

DEVICE DESIGN: a restrained, distinctive worn field communicator. A landscape body with slightly asymmetric silhouette: one side is a little wider and shaped for the grip. Substantial but modest frame, approximately 6–8 percent of device width on each side, slightly recessed glass, readable case thickness and soft beveled corners. Matte COOL GRAPHITE painted casing, darker rubber corner protection and side grip pads, tiny exposed gray-metal highlights only on worn edges. A pair of discreet recessed physical buttons, a small capped service connector and a few understated fasteners, thoughtfully placed rather than decorating every edge. Sparse irregular chips and scratches on outer corners, raised edges and grip contact areas, visible at normal viewing distance. The device should be feasible as a medium-detail low-poly game model. Avoid olive/yellow/brown cast, bright amber, rust-covered armor plating, enormous bolts, a glossy consumer tablet, sci-fi holograms or ornate props. No branding, serial-number slogans or made-up indicator readouts.

DISPLAY: clean dark neutral graphite with a restrained gray-SAGE accent and off-white typography. Keep surface wear on the physical CASE; do not scatter scratches, noisy texture or grime behind the UI text. Very faint glass reflection at the rim only, no glare over reading areas. Simple existing outline faction glyphs (gas mask, atom, coin), no invented colorful emblems. Clear hierarchy, compact spacing, slightly rounded controls, thin calm borders. Keep the screen sufficiently large for comfortable reading.

UI CONTENT, all in legible Russian:
Top horizontal navigation: "Рейд", "Контракты" (active), "Контакты", "История", "Сообщения". Small clock "18:08".
Below: heading "Контракты", filters "Все 4", "В работе 0", "Доступные 4"; a compact top-right refresh control "Обновить задания", price "10 000 ₽" and smaller timer "Обновление через 18:19".
Retain THREE contract columns but make their content more tightly grouped and more readable than the source. No big empty gaps between title and description, no redundant repeated availability labels. Order within each card: sender and outline symbol; prominent task name; a short readable mission description; "Агропром · Уровень 1"; restrained "Срочно" marker; reward/rating; one "Принять задание" button. A subtle vertical scrollbar indicates more contracts below.
Card 1, selected with thin sage outline: "Сталкерский канал"; "Потеряшка"; description "Сталкер ушёл в рейд и не вернулся. Найди контейнер с артефактом и донеси до убежища."; "18 125 ₽"; "+49 рейтинга".
Card 2: "Учёные"; "Уничтожение фауны"; description "Фауна рвёт маршруты снабжения. Найди выводок и уничтожь мутантов."; "15 625 ₽"; "+38 рейтинга".
Card 3: "Торговая Ассоциация"; "Расхититель тайников"; description "Из схрона пропал груз. Найди тайник в глубине Зоны и вынеси содержимое в убежище."; "23 750 ₽"; "+45 рейтинга".
Compact shared footer, much shorter than the source: rank "Опытный", progress "1 475 / 10 000" with a small corresponding meter; balance "712 925 ₽". Preserve useful information without a large empty footer strip.

Show a finished believable game frame in which the physical device feels material and handled, while the digital interface is calm and practical. No collage, callouts, arrows, outside titles, explanatory captions, watermarks, additional characters or new gameplay features.
```

