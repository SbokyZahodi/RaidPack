# Концепты интерфейсов убежища — 2026-10-17

Два визуальных макета. Встроенный инструмент image_gen; изменения в игровой код не внесены. Сборка не требуется.

- hideout-upgrades.png — улучшения убежища.
- laptop-order.png — заказ снаряжения через ноутбук; выбранные товары и суммы показывают пример состояния корзины.

Изображения служат ориентиром компоновки. При реализации использовать Modern UI, GlassTheme и игровые иконки GlassItemIcons согласно UI-гайдлайну проекта.

## Промпт: улучшения

Use case: ui-mockup.
Create a polished production-quality REDESIGN concept for Project Y Minecraft survival RPG, screen 1 of 2: shelter upgrades. Input image 1 is the reference for existing content and gameplay rules, input image 2 is a reference for the shared dark UI. Redesign with clear hierarchy and visual polish, not a near-copy of the enormous empty text boxes.
Output one full-screen flat straight-on 16:9 1920x1080-style interface mockup, no physical device, no presentation board, no extra labels outside UI.
Art direction: translucent graphite glass #101518 panels on a very dark barely visible voxel bunker interior, subtle thin gray borders #626A6C, off-white #F0EEE6 text, muted #B4B4AE labels, restrained amber #FFAF32 accents and #352B19 selected surfaces. Rounded corners modest, 6px-equivalent. Contemporary clean Cyrillic sans-serif, excellent legibility. No neon, olive or green surfaces, no gritty decoration, no ornamental horizontal or vertical lines, no header underline, no scanlines, no fake connection/status text, no brand slogans.
Layout: a centered wide glass modal with generous outer margin. Header top left "ОБУСТРОЙСТВО УБЕЖИЩА", top right small "Баланс" and amber "578 536 ₽". Two equal well-proportioned cards side by side, substantially less empty space than references. Each card has a beautiful contained wide voxel game-object illustration in top portion: LEFT bunker kitchen worktop, simple stove and cookware; RIGHT rugged open laptop on simple wooden desk in bunker. Illustrations should show actual relevant objects, dark tasteful lighting, no text overlays. Each card then has title, floor label, concise benefits, state and action. Visual hierarchy is image then name then useful data then price/action.
LEFT exact text: "Кухня", "Первый этаж", "Еда с усилением на 1–2 часа", "Одна готовая порция. Следующая — через час игры.", small neutral state chip "Место подготовлено", amber price "150 000 ₽", amber primary button "Заказать улучшение".
RIGHT exact text: "Ноутбук", "Первый этаж", "Заказ снаряжения любого ранга", "До 2 экземпляров за заказ · Цена ×2", "Получение: грузовой схрон на Агропроме", discreet amber check state chip "Установлено", small muted "Стоимость установки" with "300 000 ₽", disabled dark button with checkmark "Установлено". The installed card must look available as an existing upgrade but its purchase action is disabled.
Footer bottom right compact keycap "Esc" and button label "Закрыть". Keep all content inside frame with disciplined alignment, readable text, no clipped elements. Do not add upgrades, timers, levels, purchase systems or gameplay features. The result should look like a sophisticated implementable Modern UI game menu.

## Промпт: заказ

Use case: ui-mockup.
Create screen 2 of a coordinated Project Y survival Minecraft RPG interface concept: ordering equipment via the shelter laptop.
Input image 1 is the old screen and provides real categories, names, prices, purchase rules. Input image 2 is the NEW finished shelter upgrades design: match its graphite glass material, restrained amber accent, Cyrillic typeface, outline weight, buttons, margins and dark voxel bunker background closely. Redesign layout for dense readable shopping, no physical laptop frame, no angled perspective, no presentation board. Output ONE full-screen straight-on 16:9 game menu.
Palette #101518 translucent graphite, item cards #212A2C, thin #626A6C gray outlines, text #F0EEE6 and #B4B4AE, amber #FFAF32, selected dark amber #352B19. Clean Cyrillic sans-serif. No neon, no green or olive theme. No decorative horizontal/vertical rules, no scanlines, no glows, no fake network statuses or atmospheric slogans.
Header left "ЗАКАЗ СНАРЯЖЕНИЯ"; right small "Баланс" and "578 536 ₽".
Main layout left 66% catalog, right 30% order summary, gap 20px. Categories horizontal above catalog: "Всё" (only this one selected amber), "Оружие / патроны", "Броня", "Расходники", "Приборы"; inactive categories graphite. Search field with small magnifying glass and placeholder "Поиск снаряжения".
Catalog six compact rectangular product cards in 2 columns by 3 rows with beautifully legible dark game-item thumbnails, small item name at top, thumbnail centered with generous room, amber price bottom left, compact plus button bottom right. Weapons should be believable detailed voxel/low-poly inventory renders fully contained in their thumbnails, not silhouettes, no cropping. Five listed products and one compact continuation card for another listed product not invented? Instead EXACTLY five products in five cards, sixth cell absent, no filler. Arrange first two rows two cards, last row one card. Products: "Taurus Model 943" price "16 000 ₽", "Glock 17" price "20 000 ₽", "Beretta M9A4" price "22 000 ₽", "MK23 SOCOM" price "44 000 ₽", "Chiappa Rhino .357" price "48 000 ₽". Taurus a dark revolver, Glock black pistol, Beretta tan pistol, MK23 dark large pistol, Rhino short-barrel dark revolver with brown grip. The Glock and Beretta cards are selected with thin amber border and a small check indicator instead of plus, other cards neutral with plus. Card geometry and text aligned.
Right summary is one tall glass panel with header "ВАШ ЗАКАЗ" and amber compact "2 / 2". Two compact selected rows with thumbnail, name, quantity "1 шт.", amber price and small × remove icon: Glock 17 "20 000 ₽", Beretta M9A4 "22 000 ₽". Below order rows meaningful muted state "Лимит: 2 экземпляра". Lower region shows small package icon with exact text "Получение", "Грузовой схрон · Агропром". Then concise note "Цены включают наценку ×2". Bottom summary: "Итого" and prominent amber "42 000 ₽". Small line "После покупки" and "536 536 ₽". Primary full-width amber dark-filled button "Оформить заказ". Make total arithmetic EXACT and text legible.
Footer bottom right compact keycap "Esc" and "Закрыть". Only functional icons, no invented stats, no rarity colors, no ranks, no sorting options or unavailable gameplay functions, no additional screens. Balance visual density with calm spacing, implementable Modern UI style.

## Финальная правка заказа

Edit this UI mockup with one precise change only: remove the thin horizontal gray divider line inside the right "ВАШ ЗАКАЗ" panel between the text "Цены включают наценку ×2" and the "Итого" total row. Replace that line with the same clean uninterrupted graphite glass background. Keep the spacing and ALL other pixels, panels, lettering, weapon thumbnails, prices, buttons, background, alignment and full 16:9 composition visually unchanged. No new elements, no decorative lines anywhere. This is a final polish correction to the original design.

