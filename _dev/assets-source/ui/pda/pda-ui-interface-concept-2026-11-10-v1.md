# Концепт экранного интерфейса ПДА — 10.11.2026

Статус: **предложение для обсуждения**, не утверждённая реализация.
Подготовлено встроенным imagegen, по одному вызову для каждой вкладки.
Игровой код, материалы корпуса, модель и хват не менялись.

## Изображения

- [Контракты](pda-ui-contracts-concept-2026-11-10-v1.png).
- [Рейд](pda-ui-raid-concept-2026-11-10-v1.png).

Это плоские растровые концепты области дисплея, не кадры из Minecraft.
При реализации значки нужно взять из существующих `PdaGlyphs`,
`FactionHudGlyphs` и ресурсов рангов: перерисованные генератором эмблемы
не являются новыми утверждёнными ассетами. Точные значения шкал задаются
данными игры, а не пикселями сгенерированного изображения.

Входные скриншоты пользователя: `2026-11-10_15.02.08.png` (рейд) и
`2026-11-10_15.02.11.png` (контракты).

## Проблемы текущих экранов

- На физическом дисплее рабочий текст и численные показатели мелкие,
  хотя карточки занимают много места. Увеличивать полезный текст,
  а не все подписи одинаково.
- У контрактов разнесены описание, цель, прогресс и награда.
  В `PdaContractBoard` высота карточки фиксирована; `drawContract`
  использует отдельные фиксированные вертикальные позиции.
  Поэтому пустые промежутки требуют пересборки компоновки.
- Контур выбора и подсветка наведения конкурируют с состоянием «В работе».
  Состояние задания должно читаться по подписи и прогрессу,
  выбор — по одному спокойному контуру, наведение — по лёгкой заливке.
- На вкладке рейда превью доминирует над описанием и списком задач.
  Название локации повторено крупным заголовком в двух местах.
  Правой колонке нужны большая ширина и более крупный рабочий текст.
- Яркая сплошная кнопка отправления заметнее полезных сведений.
  Предлагается компактное действие с приглушённой заливкой.

## Направление

Сохранить три колонки контрактов, горизонтальную навигацию, текущие сведения
и серо-зелёный акцент ПДА. Основы поверхностей сделать нейтральнее:
холодный графит, светлый текст, спокойные серые подписи. Внутри дисплея
не использовать потёртый материал инвентаря: износ остаётся на корпусе.

В карточке: отправитель и статус → название → короткая цель и пояснение →
прогресс → награда и действие. «Сдача в убежище» — информационная строка,
а не кнопка с неочевидной доступностью. Длинные описания и награды
проверять при реальном масштабе дисплея, включая прокрутку и обрезку.

На вкладке рейда немного уменьшить долю изображения, расширить колонку
подготовки, оставить одно основное название локации и собрать задачи
рядом с отправлением. Короткий футер ранга и баланса одинаков для вкладок.

## Полные запросы генерации

### Контракты

```text
Use case: ui-mockup. Create a high-fidelity redesign of ONLY the digital PDA interface visible in the input screenshot. Input image is a reference for the existing UI, Russian gameplay content and approved muted sage accent. Output a FLAT front-facing SCREEN-ONLY interface, landscape about 1800 x 960 (aspect 1.875:1), filling the entire image. Exclude all physical PDA housing, hands, room and photo perspective. This is a practical in-game UI concept, not a presentation board.
Keep the existing five horizontal navigation tabs in Russian: "Рейд", "Контракты", "Контакты", "История", "Сообщения". A small clock stays at upper right. Make active navigation unambiguous with a restrained sage selection mark. No invented status readouts, batteries, wifi, scanners, serial numbers, logos or gameplay mechanics.
Style: a calm utilitarian field terminal. COOL NEUTRAL GRAPHITE background around #151B1D, gently lighter charcoal surfaces around #202829, near-white text #E8ECE8, readable secondary gray #B8C2BE, sparing GRAY-SAGE accent #AFC4B9. No olive/brown/yellow cast, bright amber, saturated green, glow, CRT scanlines, noisy backgrounds, scratches behind text, glass glare or decorative texture overlays. Physical wear belongs to the real device outside this UI and is not part of this image. Simple outlines and 4px-style rounded corners, no stacks of nested boxes. Preserve existing outline faction symbols from the reference rather than inventing emblems.
READABILITY: restrained but substantially larger body text than the reference, clear Cyrillic, readable secondary labels. No miniature 6px-looking paragraphs. Closely group title, objective, progress and reward; eliminate the reference's large empty gaps. Empty breathing room belongs between meaningful groups. Subtle neutral outlines for ordinary surfaces; reserve a thin sage outline for the selected or actionable item, not every active contract. Status, selection and hover must not look identical.
A compact consistent bottom status row uses existing values exactly: "Новичок" and "268 / 10 000", a small meter with a truthful roughly 3 percent fill, and "Баланс 30 720 ₽". Keep this footer short. Do not add data or promotional copy. No external captions, callouts, arrows, watermark or side-by-side collage.
SCREEN: "Контракты" active, clock "18:33". Remove the redundant large second "Контракты" heading to reclaim reading space. A compact toolbar below navigation reads "Все 8", "В работе 7", "Доступные 1", with "Все 8" selected. At right use a readable but secondary "Обновление через 03:49".
Retain THREE equal-width contract columns, matching the approved three-column board. Make these first three cards compact and coherent, with enough breathing room but no huge dead spaces. Use a common sender/title/objective/progress/reward/action rhythm. The vertical scroll affordance and a small blank upper-edge glimpse of the continuation row indicate further contracts; do not invent titles or details for unseen contracts.
Card 1 is selected: existing gas-mask outline symbol, "Сталкерский канал", a quiet "В работе" status; prominent "Компас"; objective "Принести 4 × Компас"; short supporting text "Можно сдавать частями в убежище. Сданное сохраняется после смерти."; progress label "Сдано предметов" and "3 / 4" with 75 percent fill; reward "13 000 ₽" with "+20 рейтинга" readable nearby; enabled compact button "Сдать предметы". Strongest action among the three cards, using a restrained sage tinted fill and thin outline with near-white text.
Card 2: existing MercNET outline emblem, "MercNET", "В работе"; title "Ликвидация: Бандиты"; objective "Уничтожить 9 бандитов."; support "Только ваши убийства. Прогресс сохраняется после смерти."; progress "7 / 9", truthful ~78 percent fill; reward "17 500 ₽", "+30 рейтинга"; bottom information row with a small info symbol "Сдача в убежище", clearly informational rather than a disabled button.
Card 3: gas-mask outline emblem, "Сталкерский канал", "В работе"; title "Ликвидация: Военные"; objective "Уничтожить 5 военных."; support "Только ваши убийства. Прогресс сохраняется после смерти."; progress "0 / 5" empty meter; reward "34 500 ₽", "+70 рейтинга"; information row "Сдача в убежище".
Render the contract body, progress numbers and actionable button labels as immediately readable information, with larger hierarchy than sender and status. Card 2 and 3 have quiet neutral borders; card 1 alone has the clear selection outline. No bright full-card green selection, no repeated pointless "доступно" labels. Keep all text within its card without overlap or cutoff.
```

### Рейд

```text
Use case: ui-mockup. Create a high-fidelity redesign of ONLY the digital PDA interface visible in the input screenshot. Input image is a reference for the existing UI, Russian gameplay content and approved muted sage accent. Output a FLAT front-facing SCREEN-ONLY interface, landscape about 1800 x 960 (aspect 1.875:1), filling the entire image. Exclude all physical PDA housing, hands, room and photo perspective. This is a practical in-game UI concept, not a presentation board.
Keep the existing five horizontal navigation tabs in Russian: "Рейд", "Контракты", "Контакты", "История", "Сообщения". A small clock stays at upper right. Make active navigation unambiguous with a restrained sage selection mark. No invented status readouts, batteries, wifi, scanners, serial numbers, logos or gameplay mechanics.
Style: a calm utilitarian field terminal. COOL NEUTRAL GRAPHITE background around #151B1D, gently lighter charcoal surfaces around #202829, near-white text #E8ECE8, readable secondary gray #B8C2BE, sparing GRAY-SAGE accent #AFC4B9. No olive/brown/yellow cast, bright amber, saturated green, glow, CRT scanlines, noisy backgrounds, scratches behind text, glass glare or decorative texture overlays. Physical wear belongs to the real device outside this UI and is not part of this image. Simple outlines and 4px-style rounded corners, no stacks of nested boxes. Preserve existing outline faction symbols from the reference rather than inventing emblems.
READABILITY: restrained but substantially larger body text than the reference, clear Cyrillic, readable secondary labels. No miniature 6px-looking paragraphs. Closely group title, objective, progress and reward; eliminate the reference's large empty gaps. Empty breathing room belongs between meaningful groups. Subtle neutral outlines for ordinary surfaces; reserve a thin sage outline for the selected or actionable item, not every active contract. Status, selection and hover must not look identical.
A compact consistent bottom status row uses existing values exactly: "Новичок" and "268 / 10 000", a small meter with a truthful roughly 3 percent fill, and "Баланс 30 720 ₽". Keep this footer short. Do not add data or promotional copy. No external captions, callouts, arrows, watermark or side-by-side collage.
SCREEN: "Рейд" active, clock "18:29".
Below main navigation place a compact dedicated territory selector: "Агропром" selected, "Свалка", "Кишка зоны", "Кордон". Distinguish this subordinate selector from the global tabs and do not let it obscure the territory image.
Main layout: existing Agroprom territory preview on the left roughly 56% of content width, practical mission briefing column on the right roughly 44%. Reuse the recognizable Minecraft industrial compound preview from the input (foggy factory roofs, trees, chimney); it is a static territory photograph, NOT an interactive tactical map. Do not draw new terrain, markers, paths, coordinates or radar.
Keep one prominent location name "Агропром" associated with the preview, with "Научно-исследовательский комплекс" as a clear smaller subtitle. Avoid repeating "Агропром" again as a competing large heading in the right column.
Right briefing column: short readable location description "Завод в низине: корпуса, труба, ржавые эстакады. Цеха давно пусты и гулки, лес подступает к краям. Выход — у периметра." with larger body text than source. A compact label/value "Угроза" / "Средняя" stays secondary.
Then a clear heading "Задания в рейде · 7", two compact useful task rows using the reference's existing outline symbols: "Компас" with "В работе", and "Ликвидация: Бандиты" with "В работе". A readable "Ещё заданий: 5" follows. Do not invent more quest names or show unverified progress values on this screen.
Place a single clearly actionable button "В рейд" at the bottom of the briefing column, compact height, sage tinted charcoal fill, thin sage border, readable light label. Avoid the reference's large bright mint slab. The preview, objective list and departure action should feel like one coherent preparation screen, not a large photo with tiny detached text.
No invented weather, radiation, equipment recommendations, readiness checks or departure costs.
```

