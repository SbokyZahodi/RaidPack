# Иконка КПК v4

Создана 2026-10-13 встроенным инструментом image_gen, редактирование `pda-icon-v3.png`.
Экран заменён на список записей со строкой состояния и навигацией; корпус сохранён.
Исходник: `pda-icon-v4.png`; игровая текстура: `assets/examplemod/textures/item/loot_pda_v4.png`, 128×128, прозрачный PNG.
Используется предметами `loot_pda` и `quest_pda`.

## Промпт

```text
Use case: precise-object-edit
Input image 1: edit target, the current transparent Project Y PDA inventory icon.
Primary request: Change ONLY the content displayed inside the glass screen to a believable personal digital assistant interface. This is a PDA for records and messages. Render a dark warm charcoal screen with restrained amber monochrome UI: a narrow status bar along the top with small battery and signal icons, below it a small rectangular header strip, then three stacked message/task list rows with small square document icons on the left and short horizontal text-like bars on the right, one softly highlighted row, and a tiny bottom navigation strip. Use broad clean legible graphic blocks rather than actual text, so the screen reads as a pocket computer at inventory icon size. Make the screen glass slightly worn but keep the UI clean and clearly visible. Remove every radar feature completely: no circles, no concentric rings, no crosshair, no radial sweep, no radar dots, no map.
Invariants: preserve the exact PDA housing, antenna, buttons, screws, worn graphite materials, silhouette, perspective, position and framing from the input. Keep the original warm amber #FFAF32 accent color with muted screen brightness, avoid an entirely luminous orange panel. Preserve actual transparent background and smooth alpha around the object. No background, no external shadow, no text, no letters, no numbers, no logos, no watermark.
```
