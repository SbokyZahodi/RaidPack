# ПДА — переработанный журнал заданий, 20.10.2026

Файл: `pda-redesign-concept-2026-10-20.png`.

Создан встроенным инструментом image_gen. Это визуальный концепт, а не готовая реализация Modern UI. Код, ресурсы исполняемого интерфейса и сохранения игры в рамках этой задачи не изменялись. Изображение не предназначено для установки как текстура всего экрана.

## Предложение по удобству

- Список заданий и подробности выбранного задания показаны одновременно.
- Статусы, прогресс, заказчик и награда читаются в компактных карточках; фильтры сокращают список по состоянию.
- Основное действие находится внизу панели задания; платное обновление доски вынесено отдельно.
- Материалы и палитра соответствуют графитовому стеклу и янтарным акцентам проекта; декоративные разделительные линии удалены.

Фильтры, отслеживание и превью цели — предложения для будущей реализации. Примерные записи и изображение местности служат только компоновке; при реализации данные должны приходить из действующего игрового состояния. Концепт не подтверждает наличие или работоспособность этих функций.

Референс: предоставленный пользователем скриншот текущего ПДА. У него заимствованы назначение экрана и основные значения, а не прежняя компоновка.

## Промпт генерации

```text
Use case: ui-mockup.
Asset type: one polished final visual concept for the Russian-language in-game PDA task journal in Project Y, a Minecraft survival mod with a restrained STALKER atmosphere.

Primary request: thoroughly redesign the attached PDA for beauty, clarity, comfort, and much better use of screen space. Make a high-fidelity premium game UI mockup, front-on and completely flat, in a wide 16:9 frame at 1920x1080 or higher. This is a new design proposal, not an implementation screenshot.
Input image 1 is a CONTENT AND CONTEXT REFERENCE ONLY. Preserve its task-journal purpose, four navigation sections, graphite and amber identity, meaningful game data, and Russian language. Completely rethink layout, density, typography and visual hierarchy. Do not reproduce its oversize task cards, repeated details buttons, or heavy ornate metal frame.

Art direction: beautiful quiet industrial elegance; translucent charcoal graphite glass over an extremely dim blurred abandoned industrial in-game environment. Rich but very subtle material depth. Warm off-white legible text, muted neutral grey secondary text, restrained warm amber #FFAF32 only for selection, money, and the main action. Fine neutral panel outlines, corners with small radii, refined consistent monoline icons. A thin unobtrusive dark device edge is enough. UI occupies about 92% of the frame, with generous outer breathing room. No green or olive UI theme, no cyan, no neon, no strong glow, no gratuitous weathering. Main surfaces #101518, nested cards #212A2C, calm hover #2C3536. Clear practical game UI, not a website dashboard.

Composition:
1. A compact global header spanning the content area, about 9% of available height. On the left a small amber rank emblem with the meaningful label "Репутация", the rank "Опытный", and a compact functional progress meter "1 212 / 10 000". Keep this subordinate to the task journal. On the right the balance as a clear useful financial summary "Баланс" and "65 805 ₽", plus small readable time "18:25". Do not fill empty space with extra widgets.
2. Slim left navigation, about 12% width, with icon AND natural Russian text in four clean horizontal navigation buttons: "Рейд" with keycap "1", "Задания" with keycap "2" selected in a muted amber tinted glass tile, "Контакты" with "3", and "История" with "4". At its bottom a small useful summary "Активные задания" with count "2". Navigation should be dramatically more compact and readable than the source, no enormous vertical cards or oversized icons.
3. Main content is a master-detail layout: a compact scannable quest list in the middle (about 42% of content width) and a spacious selected-task detail panel on the right (about 46%). Heading "Журнал заданий", secondary small "8 записей". Below the heading compact filter chips: "Все 8" selected, "В работе 2", "Доступные 6". They propose meaningful filtering, not decorative labels. No search field needed.
4. Show five compact list cards at once with consistent alignment. Each shows a small category icon, title, contact, concise status, and reward at the right. Selected first card: "Потеряшка", "Скиф", amber status chip "В работе", small muted terracotta urgent chip "Срочно", money "16 250 ₽", secondary "+25 рейтинга", progress "0 / 1". Selected state uses subtle amber tinted background and a precise fine amber outline. Other cards use calm graphite surfaces without amber outlines. Second card: "Потеряшка", "Ворон", "В работе", "16 250 ₽", "+23 рейтинга", "0 / 1". Third: "Проверка территории", "Цента", "Доступно", "2 500 ₽", "+49 рейтинга". Fourth: "Доставка припасов", "Скиф", "Доступно", "8 000 ₽". Fifth: "Поиск снаряжения", "Ворон", "Доступно", "12 500 ₽". These last example records are mockup content only. All cards should remain visually distinct through spacing and surfaces. Place a small functional amber scrollbar if needed.
5. Selected detail panel: a clear large heading "Потеряшка" and compact status "В работе". Show "Скиф" as the issuer with a small circular neutral monoline contact symbol, no portrait. Show small location/level metadata "Агропром · Уровень 1". A subtle red-brown urgent chip "Срочно". A readable short description in real Russian: "Найдите потерянный схрон и заберите груз." Then a clear subsection "Цель задания" with an unchecked objective row "Забрать груз из схрона" and "0 / 1". A restrained low-contrast topographic locator inset may appear as an environmental illustration of the current objective, not an interactive map or a fake live route. If used, keep it small and subordinate to the objective text. A grouped reward area lower in the panel, with label "Награда", money "16 250 ₽" prominent, and "+25 рейтинга" secondary. At the bottom one strong, clean amber filled primary button "Отслеживать задание" with a small crosshair icon. No disabled action duplicating "В работе", no repeated details buttons. Clear hierarchy and comfortable generous text margins.
6. Board refresh sits in its own small quiet area below the list: circular arrow icon, label "Обновить задания", cost "20 000 ₽", and the readable timer "Бесплатное обновление через 29:30". Keep it clearly visually secondary to the task-specific action, not a huge competing amber button. Below cost, small muted text "Цена сбросится после рейда" if it fits cleanly.
7. A slim shared footer with useful key hints: "↑ ↓  Выбор", "Колесо  Прокрутка", "1–4  Разделы", "Esc / P  Закрыть". Neat small dark keycaps, subdued amber symbols, neutral grey descriptions.

Typography and UX: exceptionally crisp highly legible modern humanist sans serif with correct Cyrillic, beautiful spacing, a strong distinction between headline, card title, body text, and metadata. Prefer natural sentence case over shouting all caps. Make task titles and objective text readable at a glance at 1920x1080. Align money consistently. Moderate density with useful content, not empty acreage. Visible statuses must use words as well as color. Two accepted tasks match the "2" active count. No marketing words, no slogans, no made-up signal strength, battery, connection state, version numbers, terminal gibberish, decorative English, or fake implementation labels. No standalone decorative horizontal/vertical lines, no separator rules, no scan lines, no text underlines. Separate sections with spacing and quiet surfaces. Line geometry is allowed only for meaningful icons, actual progress, the scrollbar, map geometry, and panel/selection outlines. No annotations, no comparison before/after sheet, no title outside the UI, no watermark. Render one complete finished interface with all edges fully visible.
```

## Промпт уточнения

Уточнение выполнено по первому сгенерированному варианту, чтобы убрать самостоятельные декоративные линии без изменения компоновки.

```text
Use case: ui-mockup. Input image 1 is the EDIT TARGET: the newly generated Project Y PDA interface.
Make one narrowly targeted refinement: remove ALL standalone decorative separator lines while keeping the entire existing interface composition, Russian text, task values, icon shapes, typography, colors, task list, map inset, panels, frame and selected states unchanged.
Specifically remove the two vertical separators surrounding the top balance group; remove horizontal divider rules below the selected task title and below the issuer/location row; remove the vertical separator between the monetary reward and the rating reward. Do not replace them with any other decorative lines. Use the already available spacing to separate those groups.
Keep all functional one-pixel panel outlines, button outlines, task selection outlines, checkbox outlines, icon strokes, the actual rank progress bar and the functional list scrollbar intact.
Do not add elements or text. Preserve the current readability, framing and wide 16:9 proportions. No glow, no watermark, no added embellishments. Render the same finished UI with only this separator cleanup.
```

