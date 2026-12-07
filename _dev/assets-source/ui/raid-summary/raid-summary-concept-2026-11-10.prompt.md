# Сводка рейда — концепт 10.11.2026

Статус: пользователь утвердил внедрение 10.11.2026 («Найс. Делаем»).

Изображение: `raid-summary-concept-2026-11-10.png`.

Способ: встроенный инструмент `image_gen`, редизайн по пользовательскому скриншоту `2026-11-10_14.18.00.png`.

Макет использует холодный графит и песочный акцент из действующего UI-гайдлайна. Реализация: `RaidSummaryScreen.java`. Изображение остаётся референсом компоновки; это не результат проверки игрового экрана. Общий материал панели используется из `FieldInventoryTheme`, текст и значения отрисовываются кодом.

## Полный запрос генерации

Use case: ui-mockup.
Create one polished, production-quality redesign of Project Y's Russian post-raid summary screen, using the attached screenshot as the edit target. This is a UI design proposal, not a promotional illustration. Preserve the screenshot's actual dark Minecraft industrial environment around the interface; replace the existing oversized interface with the new design. Wide 16:9 composition, straight-on crisp screen capture, ideally 1920x1080. No device frame, no perspective, no added logos, no presentation titles outside the UI.

Art direction: stylish, restrained, minimalist survival-game interface. Matte cool graphite (#1A2125), off-white typography (#E8ECEA), secondary cool gray (#B0B7B6), a muted warm sand accent (#C3B796). Quiet, almost solid panels, subtle fine grain only, very restrained edge wear. No glossy glass, no glow, no green or olive tint, no orange neon, no decorative HUD widgets, no ornate distressing. Thin precise dividers, extremely subtle outer edge, 6px corner radius. Clear modern sans-serif Cyrillic type, medium weight headings, excellent contrast and generous but purposeful spacing. Use sentence case for task titles; small tracked uppercase for section labels. Make it feel like an elegant field report. Avoid the generic three-box dashboard pattern.

Composition: center a compact horizontal panel about 1240px wide by 740px high, leaving the dark game world visible on all sides. Comfortable 48px inner padding. Consistent alignment and typography.
Header across panel: upper left small sand label "СВОДКА РЕЙДА"; upper right small gray location "АГРОПРОМ". Under the left label, large single-line off-white title "Эвакуация успешна" with a small simple sand checkmark to its left. A fine horizontal rule below the header.
Body below: asymmetrical two-column layout, about 36% left and 64% right, separated by a quiet vertical hairline. No individual rounded statistic cards.

LEFT COLUMN: large financial total first. Small gray label "ВСЕГО ПОЛУЧЕНО", very large sand value "+8 000 ₽". Under it two neat small rows with labels at left and amounts aligned right: "Задания" / "8 000 ₽", "Наличные" / "0 ₽". Further down, a fine short separator then a rating section. Small gray label "РЕЙТИНГ" with a prominent off-white "+75" below. Under that, "Новичок", and small actual progression numbers "25 → 100 / 10 000". Do not invent a long filled progress bar: 100 of 10000 is just 1%.

RIGHT COLUMN: heading "ВЫПОЛНЕННЫЕ ЗАДАНИЯ" at left, small sand completion count "4 / 4" at right. Four beautifully aligned rows with simple small checkmarks at left, task title and muted issuer stacked, and sand ruble reward right-aligned on the same right edge. Fine faint separators between rows. Data EXACTLY:
1. "Принести артефакт" / "Учёные" / "+2 500 ₽"
2. "Уничтожение отряда" / "MercNET" / "+2 500 ₽"
3. "Потеряшка" / "Сталкерский канал" / "+1 500 ₽"
4. "Проверка территории" / "Сталкерский канал" / "+1 500 ₽"
Do not show repetitive zero-rating rewards in each task row. No faction emblems, no new icons except simple existing-style checkmarks. At bottom of task list, small muted line "Незавершённых: 0". All four tasks fit without scrollbar.

FOOTER: fine horizontal separator. A single neat muted-sand filled action button at bottom right, about 240x48px, graphite label "ПРОДОЛЖИТЬ", optional small minimal "Enter" keyboard hint inside on the far right. Balance the footer whitespace. No other buttons, no fabricated statistics, no English headings, no watermark. Keep every Russian word correct and fully legible. Overall result should be dramatically cleaner and more composed than the reference, visually game-native, understated and premium.

