# ПДА — концепты в исходном игровом кадре, редакция 2

Статус: предложение для обсуждения. Эти изображения не являются игровой реализацией.

Два исходных скриншота пользователя редактировались встроенным imagegen.
Цель — менять экран внутри существующего ПДА, сохраняя узнаваемые корпус,
кубические руки, камеру и окружение. Генеративное изображение не является
попиксельной гарантией сохранности области вне дисплея; в реализации
физическая модель, материалы и хват остаются существующими.

- [Контракты — список и досье](pda-ui-contracts-in-scene-2026-11-10-v2.png).
- [Рейд — выбор территории и общая область подготовки](pda-ui-raid-in-scene-2026-11-10-v2.png).

Это другое направление компоновки: вместо трёх одинаковых высоких карточек
предлагаются компактные строки контрактов и подробности выбранного задания.
Для рейда — вертикальный выбор территорий и единая область с описанием,
превью, задачами и компактным действием отправления.

Сведения и значения взяты из исходных кадров. При реализации используются
существующие значки и данные игры, а не растровые эмблемы и шкалы генератора.
Игровой код, ресурсы корпуса и установленный JAR в этом этапе не менялись.

## Входные кадры

- Контракты: `2026-11-10_15.02.11.png`.
- Рейд: `2026-11-10_15.02.08.png`.

## Полные запросы — встроенный imagegen

### Контракты

```text
Use case: ui-mockup / precise screen compositing edit.
INPUT IMAGE is the EDIT TARGET: an ORIGINAL 1920x1080 Minecraft screenshot showing a worn physical PDA held by fingerless cuboid game hands in a concrete shelter.
Produce the SAME complete 16:9 original game frame. EDIT ONLY THE DIGITAL INTERFACE INSIDE THE EXISTING GLASS DISPLAY, roughly quadrilateral x=320..1585, y=190..865. Preserve absolutely everything outside this display: device silhouette, casing width, screws, chipped paint, corner protectors, side pads, two recessed buttons, service cap, hands, room, light, camera position, angle, perspective, framing, and any screenshot notification outside the device. Do not zoom, crop to the screen, produce a flat isolated UI, redraw the PDA, invent fingers, change the housing, turn it into a photo-real tablet or create a presentation board.
USER REJECTED merely enlarging type and cleaning up the old card layout. Make a substantial DESIGN AND INFORMATION-ARCHITECTURE CHANGE INSIDE THE SCREEN. Build a distinctive calm field-terminal interface, like a practical mission dossier. It must look visibly different from the old uniform web-style card grid. Clear organization and an intentional asymmetrical layout, readable at this ACTUAL in-game screen size, with restrained industrial typography and strong typographic hierarchy.
Visual language: neutral COOL GRAPHITE #141B1E, slightly lighter SLATE work surfaces #232D31 and #2A363A; warm off-white #E4E8E3 text; secondary light gray #ADB8B8; desaturated gray-SAGE #A9BCAE used sparingly for active states and the main action. The panel base is neutral gray/slate, NOT uniformly green. Thin quiet borders only where useful; shallow 3-4px rounding; no huge rounded dashboard tiles, glows, neon, amber, decorative bars, faux technical readouts, scanlines, heavy gradients, grunge or scratches behind text. Keep light digital glass clean and practical. Existing worn physical body is the material contrast and stays unchanged.
Keep the existing horizontal primary navigation, recognizable and readable: "Рейд", "Контракты", "Контакты", "История", "Сообщения". Main page navigation is compact and subdued; active section has one clear sage mark. Do not add a sixth tab or side app launcher.
Keep a compact footer with the ORIGINAL existing novice rank emblem from the input, "Новичок", "268 / 10 000", a very small truthful ~3% progress fill, and "Баланс 30 720 ₽". Retain existing outline glyph identities, do not redesign emblems.
No invented gameplay, locations, named tasks, new currency, battery/signal/weather displays, serial-number slogans, new hardware, external captions, arrows or watermark. All Russian text must be clean and legible. Create a believable GAME SCREENSHOT CONCEPT with this newly designed screen convincingly integrated in the original physical device.
CONTRACTS SCREEN, clock "18:33", "Контракты" active.
REPLACE THE THREE TALL CONTRACT CARDS COMPLETELY with a TWO-PANE MISSION JOURNAL: a narrow compact contract list on the LEFT (~36% of work area) and a spacious focused dossier for ONE selected contract on the RIGHT (~64%). This must be an obvious structural redesign, not three slightly retouched cards or a larger font version of the source.
Top of content: a modest "Контракты" section label and compact filter tabs "Все 8", "В работе 7", "Доступные 1", with "Все 8" selected. At the upper right a quiet readable "Обновление через 03:49".
LEFT list has three visible, horizontally oriented practical rows with tight internal alignment, each MUCH shorter than an old full card. Each row shows existing sender, task title, progress number and reward, not repeated whole paragraphs. Clear selected state only on row 1: subtly lighter slate body and a narrow sage selection edge. Other rows have neutral surfaces and calm text. Do not fill all rows green.
Row 1: existing gas-mask glyph, "Сталкерский канал"; "Компас"; "3 / 4"; "13 000 ₽". SELECTED.
Row 2: existing MercNET emblem, "MercNET"; "Ликвидация: Бандиты"; "7 / 9"; "17 500 ₽".
Row 3: existing gas-mask glyph, "Сталкерский канал"; "Ликвидация: Военные"; "0 / 5"; "34 500 ₽".
Below these, a quiet continuation affordance "Ещё контрактов: 5". Do not invent unseen quest titles.
RIGHT selected mission dossier: use one composed open working surface rather than nested mini-cards. A small sender line with its existing outline glyph "Сталкерский канал" and quiet status "В работе"; a prominent but controlled title "Компас"; goal label "Цель" and highly readable "Принести 4 × Компас". Follow with the concise support text "Можно сдавать частями в убежище. Сданное сохраняется после смерти."
Make progress a focal group close to the goal: clear "Сдано предметов" and "3 / 4" with one thin proportional 75% meter. No pointless decorative lines or huge gaps. Then a clearly grouped reward region with "Награда", prominent "13 000 ₽" and "+20 рейтинга". Bottom of dossier holds one deliberate enabled primary action "Сдать предметы", compact height, restrained sage-tinted slate fill and readable light text.
Use the full available vertical space intelligently: list, dossier and footer all align to a clear baseline. Dossier text should feel like a field briefing and be substantially easier to scan than the old small card prose. No added item illustration or invented artifact model. Keep all typography inside the real glass boundaries.
```

### Рейд

```text
Use case: ui-mockup / precise screen compositing edit.
INPUT IMAGE is the EDIT TARGET: an ORIGINAL 1920x1080 Minecraft screenshot showing a worn physical PDA held by fingerless cuboid game hands in a concrete shelter.
Produce the SAME complete 16:9 original game frame. EDIT ONLY THE DIGITAL INTERFACE INSIDE THE EXISTING GLASS DISPLAY, roughly quadrilateral x=320..1585, y=190..865. Preserve absolutely everything outside this display: device silhouette, casing width, screws, chipped paint, corner protectors, side pads, two recessed buttons, service cap, hands, room, light, camera position, angle, perspective, framing, and any screenshot notification outside the device. Do not zoom, crop to the screen, produce a flat isolated UI, redraw the PDA, invent fingers, change the housing, turn it into a photo-real tablet or create a presentation board.
USER REJECTED merely enlarging type and cleaning up the old card layout. Make a substantial DESIGN AND INFORMATION-ARCHITECTURE CHANGE INSIDE THE SCREEN. Build a distinctive calm field-terminal interface, like a practical mission dossier. It must look visibly different from the old uniform web-style card grid. Clear organization and an intentional asymmetrical layout, readable at this ACTUAL in-game screen size, with restrained industrial typography and strong typographic hierarchy.
Visual language: neutral COOL GRAPHITE #141B1E, slightly lighter SLATE work surfaces #232D31 and #2A363A; warm off-white #E4E8E3 text; secondary light gray #ADB8B8; desaturated gray-SAGE #A9BCAE used sparingly for active states and the main action. The panel base is neutral gray/slate, NOT uniformly green. Thin quiet borders only where useful; shallow 3-4px rounding; no huge rounded dashboard tiles, glows, neon, amber, decorative bars, faux technical readouts, scanlines, heavy gradients, grunge or scratches behind text. Keep light digital glass clean and practical. Existing worn physical body is the material contrast and stays unchanged.
Keep the existing horizontal primary navigation, recognizable and readable: "Рейд", "Контракты", "Контакты", "История", "Сообщения". Main page navigation is compact and subdued; active section has one clear sage mark. Do not add a sixth tab or side app launcher.
Keep a compact footer with the ORIGINAL existing novice rank emblem from the input, "Новичок", "268 / 10 000", a very small truthful ~3% progress fill, and "Баланс 30 720 ₽". Retain existing outline glyph identities, do not redesign emblems.
No invented gameplay, locations, named tasks, new currency, battery/signal/weather displays, serial-number slogans, new hardware, external captions, arrows or watermark. All Russian text must be clean and legible. Create a believable GAME SCREENSHOT CONCEPT with this newly designed screen convincingly integrated in the original physical device.
RAID SCREEN, clock "18:29", "Рейд" active.
MAKE A STRUCTURALLY DIFFERENT PREPARATION SCREEN. Replace the old big photograph with four buttons across it and a tiny detached briefing column. Instead: a narrow LEFT territory rail (~22% of work area), and ONE coherent selected-territory briefing across the remaining ~78%.
LEFT rail: small heading "Территории"; four compact vertically stacked selectable rows "Агропром" (selected), "Свалка", "Кишка зоны", "Кордон". One subtle slate selected state and narrow sage selection edge. No invented thumbnails for other locations and no giant empty button cards.
MAIN selected territory workspace: ONE primary title "Агропром", subtitle "Научно-исследовательский комплекс", quiet compact threat label "Угроза: Средняя". No second competing big location heading.
A readable short briefing near the title: "Завод в низине: корпуса, труба, ржавые эстакады. Цеха давно пусты и гулки, лес подступает к краям. Выход — у периметра."
Below, integrate the REFERENCE'S EXISTING Agroprom industrial compound preview as a moderately sized LANDSCAPE TERRITORY PHOTOGRAPH on the middle-left of the main workspace. Reuse its foggy block-built roofs, trees and chimney; do not invent a tactical map, route lines, radar or markers. The preview now supports the briefing rather than swallowing the entire display.
Next to the preview, a readable task group "Задания в рейде · 7" with two existing task rows: crate outline symbol "Компас" / "В работе"; target outline symbol "Ликвидация: Бандиты" / "В работе"; followed by "Ещё заданий: 5". Do not invent progress counts on this page.
Anchor a single clear primary action "В рейд" at the bottom of this selected-territory workspace. Use an intentional compact restrained sage-tinted button, NOT the old large luminous mint slab. Maintain a clear hierarchy from territory choice to briefing/tasks to departure action. All relevant information is immediately readable and feels like a field instrument's operational page. No new safety checklist, recommended gear, costs or gameplay controls.
```

### Локальная доработка кнопки отправления

Применена к первому результату вкладки рейда. Остальная компоновка сохраняется.
В проекте сохранён итог этой доработки.

```text
Precise local edit of the INPUT IMAGE (the game screenshot redesign target). Change ONLY the existing large pale "В рейд" button near the bottom of the PDA's digital screen.
Keep the full screenshot, physical PDA body, hands, room, image size, camera, ALL text, all other interface layout, territory list, preview image, task rows, colors, footer and emblems unchanged.
Replace that full-width bright button with a COMPACT RIGHT-ALIGNED button in the same lower action area. Its width should be about 35 percent of the current button width, while retaining a comfortable height about the current height. At this image's resolution, approximately x=1070..1348, y=627..675. Fill is DARK DESATURATED SAGE-SLATE, approximately #3B504A, with one thin subdued gray-sage border and near-white label "В рейд". No glow, no bright mint slab, no gradient, no added caption or icon.
Restore the freed space to the LEFT of this compact button to the same uninterrupted dark graphite screen background; do not introduce another button, divider, bar, message, decoration or panel. Keep everything else EXACTLY as in the edit target. This is one small button edit, NOT a fresh redesign.
```

