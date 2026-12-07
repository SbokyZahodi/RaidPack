# Корректировка и повторная генерация

Встроенный `image_gen`. Первый макет костюма требовал исправления числа узлов
и цен; первый запрос оружейного экрана был отклонён автоматическим фильтром.
Повторный запрос явно ограничивает изображение статичным игровым меню.
Он также был отклонён фильтром. Итог оружейного экрана сделан
в `weapon-template.html` / `weapon-mockup.html` из существующих ассетов TaCZ.

## Корректировка костюма

```text
Edit target: the attached Project Y armor workshop UI concept. Keep its entire appearance, exact 16:9 framing, all panels and background, the full armor at left, header and balance, full right detail panel, bottom purchase bar, typography, color palette, and selected '17 000 ₽' node visually unchanged.
Change ONLY the center upgrade-tree panel to correct the node count and numerical prices. This is a game UI diagram correction.
Remove the extra pairs of nodes at the far right of ALL FOUR rows. The entire tree must have EXACTLY TWELVE SQUARES TOTAL: four rows of THREE squares I, II, III, with a horizontal connector between them. There are NO fourth columns and NO purchase nodes after III. Make the three squares in every row evenly spaced, large enough to comfortably fill the existing center panel.
Row 1 'Баллистика': I installed with check and small price '12 000 ₽'; II selected with amber border and price '17 000 ₽'; III dim with price '19 000 ₽'.
Row 2 'Защита от мутантов': I installed check, '7 500 ₽'; II dim '10 500 ₽'; III dim '12 000 ₽'.
Row 3 'Аномальная защита': I dim '4 500 ₽'; II dim '6 500 ₽'; III dim '7 000 ₽'.
Row 4 'Утилитарные свойства': I installed check '6 000 ₽'; II dim '8 500 ₽'; III dim '9 500 ₽'.
Retain component images inside the twelve squares. Align all columns and all prices. All rows have THREE squares, no others.
Retain two compact mutually exclusive choice controls beneath the four rows: 'Специализация: Пули / Разрыв' and 'Контур: Био / Радиация', in a muted locked state. These are small text-option controls, not extra square nodes.
The prices across these twelve nodes now sum to exactly 120 000 ₽. The selected second ballistic node costs 17 000 ₽. Existing right-panel value '47,6% → 53,2%' and '+5,6 п.п.' remain unchanged. Text below the left armor stays 'Установлено 3 / 12' and 'Полная модернизация 120 000 ₽'. Bottom 'К оплате 17 000 ₽' remains.
All essential Russian text must be clean and readable. No extra price labels, no extra counters, no extra highlights.
```

## Игровое меню оружия

```text
Use case: ui-mockup. Generate a fictional PC videogame inventory customization MENU ONLY, high fidelity clean 16:9 landscape interface. This is an inert game asset preview on a workshop workbench; no people, no action, no violence, no battle, no firing, no projectiles, no injury.
Project Y Russian-language workshop, TaCZ-inspired layout. Black graphite matte interface panels, light gray readable sans serif, thin muted amber selection. Soft-focus warm-lit workshop background. Consistent unified header 'МАСТЕРСКАЯ', tabs 'КОСТЮМ' and selected 'ОРУЖИЕ', 'Баланс 240 000 ₽'.
Large LEFT 65% area: static side-profile 3D GAME MODEL preview of HK416D, as in the TaCZ Minecraft mod gunsmith menu. It sits alone horizontally on the table, muzzle left and stock right, an optic above and round magazine below. Caption 'HK416D', '5,56×45', and small 'Предпросмотр'. SIX small rectangular slot labels around the model, connected with quiet anchor lines to each corresponding part: 'ПРИЦЕЛ · 30 000 ₽', 'ЛАЗЕР · 8 000 ₽', 'ДУЛО · 18 000 ₽', 'РУКОЯТЬ · 12 000 ₽', selected amber 'МАГАЗИН · 50 000 ₽', 'ПРИКЛАД · 12 000 ₽'. No slot overlaps the model. No technical instructional diagrams, no real assembly instructions, only game menu buttons.
RIGHT 32% area: catalog header 'МАГАЗИНЫ' with FOUR spacious selection rows. Each has a small game inventory icon of the part. Exact row text:
'Штатный' — '30 патронов' — 'Установлен'
'Увеличенный I' — '40 патронов' — '20 000 ₽'
'Увеличенный II' — '50 патронов' — '35 000 ₽'
'Барабанный III' — '100 патронов' — '50 000 ₽' SELECTED with thin amber outline.
Below simple stat comparison 'Магазин 30 → 100' and 'Перезарядка дольше'. Small footer 'Свои обвесы: установка бесплатно'.
Full-width BOTTOM order bar: '6 новых обвесов', 'Стоимость сборки 130 000 ₽', prominent 'К оплате 130 000 ₽', button 'Установить обвесы', secondary 'Сбросить выбор', small 'ESC Закрыть'.
All six selected part prices sum exactly to 130 000 ₽ (30+8+18+12+50+12 thousand). This is a mixed-price basket; no 120k or 150k total in this screenshot. Keep Russian spelling accurate. Crisp professional videogame UI concept, no NPC portraits, no glowing sci-fi visuals, no website layout, no watermark.
```
