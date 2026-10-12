# PDA raid concept — 2026-10-09

Generated with the built-in image_gen tool. Final visual concept only; no runtime changes.

Guideline: `_dev/docs/architecture/ui-guidelines.md`.
References: user-provided PDA screenshot; approved inventory and trader concept images (materials and geometry only).
Final image: `pda-raid-concept-2026-10-09.png`.

## Generation prompt

Use case: ui-mockup.
Asset type: one high-fidelity visual concept of Project Y's in-game Russian PDA, RAID section, a single complete landscape screen at 16:9, aim for 1920x1080 or higher.
Primary request: Generate a redesigned PDA based on the project's CURRENT UI guidelines. This is a new visual mockup, not runtime implementation.
Input images: Image 1 is the user's current PDA screenshot, the reference for actual functional content and location image. Images 2 and 3 are the project's inventory and trader visual references for graphite glass materials, amber accents, typography and panel geometry ONLY. Current written rules below override old decorative separators visible in those references. Do NOT copy inventory/trader items, balance, reputation or their tabs.
Composition: straight-on flat game UI screenshot, NO physical tablet/device bezel, NO bolts, NO hands or characters. Faint, darkened atmospheric block-built Minecraft shelter/world behind translucent glass UI, strongest contrast given to text. Centered interface occupies most of the canvas with about 28 design-units outer margin, based on a 960x540 design grid. A separate compact header, narrow left navigation panel, wide main content panel, narrower right territory panel and compact bottom keyboard help surface. Clear consistent alignment, intentional gaps, small panel corner radii 4–7 design-units and card radii 3–4.
Palette from the official current UI guideline: panel body graphite #101518 with about 85% opacity, neutral surfaces #182023, card body #212A2C, thin quiet gray panel border #626A6C with partial opacity. Selected card/tab fill dark amber #352B19, active icon and interactive outline amber #FFAF32. Warm near-white text #F0EEE6, secondary #B4B4AE, quiet text #777C79. The base palette is graphite, not olive, green or teal. No glow. Glass through translucency, not shiny broad reflections.
Layout/content:
HEADER: left readable "ПДА", right compact real reference data "14:23" and "X -5353  Y 71  Z 2725". No subtitles or slogans.
LEFT NAV: four evenly spaced useful cards with consistent simple monochrome fine-line icons (map, notebook, contact, history): "РЕЙД", "ЗАДАНИЯ", "КОНТАКТЫ", "ИСТОРИЯ". РЕЙД selected with a thin full amber border, dark amber fill and amber map glyph, other cards graphite gray.
MAIN CONTENT: screen heading "Выход в Зону"; beneath it a selected location card showing a small amber map icon, prominent "АГРОПРОМ" and a single smaller subtitle "Заводской комплекс / туман". Below it make the atmospheric aerial preview of the user's abandoned BLOCK-BUILT industrial compound in gray mist the dominant large visual, with block-built trees, concrete buildings, central factory chimney and courtyard. Preserve the source location's Minecraft/block-built feel, avoid replacing it with a photorealistic city. Preview neatly contained in a quiet rounded thin gray border. Give the photo generous size and a clear hierarchy, eliminating the source screen's large pointless empty area.
RIGHT CONTENT: clean glass card with heading "ТЕРРИТОРИЯ"; legible multiline copy EXACTLY "Средняя угроза. Плотная застройка, лес по краям, выходы у периметра." A generously sized main action button aligned toward bottom, dark amber glass fill with crisp thin amber contour, amber arrow and readable "В РЕЙД". No redundant Enter subtitle here.
BOTTOM: useful keyboard hints with small dark keycaps, muted amber outlines and amber key text; gray action labels beside them. Exact groups "1–4" / "Разделы", "← →" / "Перейти", "↑ ↓" / "Выбор", "Enter" / "В рейд", "Esc / P" / "Закрыть". Keep labels clear and sufficiently large.
Typography: clean modern sans-serif with accurate Cyrillic, no pixel/Minecraft font, no text shadows. Headings 12–13, panel titles 9–11, body 8–9 and useful compact labels 7–8 in the 960x540 design grid, scale together for output resolution. No repeated labels or gibberish.
Strict current project constraints: absolutely NO standalone horizontal/vertical decorative lines, separators, heading underlines, scanlines, glint bands or ornamental corner brackets. Use gaps, grouping and surfaces to separate content. Thin closed panel/card contours and icon strokes ARE allowed. No extra game functions, no minimap, no fake status "Связь устойчива", no field report, no condition cards, no invented counters, no reputation/balance, no tabs beyond the four reference sections, no external branding or watermark. Make this a polished realistically implementable game UI closely matching the approved graphite glass / amber design system.

## Final correction prompt

Use case: precise-object-edit / ui-mockup.
Edit this generated Project Y PDA mockup with exactly ONE local correction: REMOVE the thin horizontal gray decorative divider immediately beneath the heading "ТЕРРИТОРИЯ" in the right panel, and seamlessly fill its former pixels with the same surrounding graphite translucent glass background.
The current project UI guidelines prohibit standalone decorative lines and heading underlines. Panel boundaries are allowed and must remain.
Keep EVERYTHING else unchanged: same full image dimensions, all panel borders, colors, layout, exact Russian Cyrillic labels, typography, location aerial image, world background, left navigation, header and bottom keyboard keycaps, amber selected state, amber primary button. Do not add any new line, divider, underline, decoration or text. Preserve all existing geometry and composition.
