# Menu concepts — 2026-10-16

Generated with built-in ImageGen. These are visual concepts, not runtime UI assets.
References: user screenshots of the main menu and character selection, including
actual olive SEVA, brown jacket, heavy armor and yellow protective suit models.

## Main menu prompt

Create a finished 16:9 modern Project Y Minecraft stalker mod main-menu mockup.
Overcast autumn Soviet checkpoint, cold daylight, olive SEVA stalker on right,
textured blocky world and character. Left-aligned PROJECT Y wordmark and spacious
vertical navigation: ВОЙТИ В ЗОНУ, СЕТЕВАЯ ИГРА, НАСТРОЙКИ, МОДЫ, separate ВЫХОД.
Graphite translucent glass, thin borders, warm amber selected state, ivory modern
Cyrillic sans-serif. No explanatory subtitles, slogans, fake data, footer noise,
oversized enclosing box, or unrelated copy. Premium restrained extraction-game UI.

## Character menu prompt

Create a finished 16:9 modern Project Y character-selection mockup in the same
visual language: graphite glass, restrained amber, ivory Cyrillic sans-serif,
muted misty autumn checkpoint, Minecraft mod models. Top ПЕРСОНАЖИ and НАЗАД.
Left: six compact cards in three columns and two rows, names smooth, SbokyZahodi1,
SbokyZahodis, STALCRAFT Zone, SbokyZahodi, S.T.A.L.C.R.A.F.T. Suits: olive SEVA,
brown jacket, black heavy armor, brown jacket, yellow hazmat, yellow hazmat.
Right: enlarged selected olive SEVA game model, name smooth, Костюм: Сева,
primary ВОЙТИ В ЗОНУ and secondary Переименовать, Пересоздать, Удалить.
Bottom left + СОЗДАТЬ ПЕРСОНАЖА. No slogans, fake stats, redundant subtitles,
footer instructions or unrelated text. Clear alignment and comfortable spacing.

## Runtime backgrounds

Built-in ImageGen edits of the approved menu concepts. Main-menu edit: remove all
UI, logo, labels, arrows and panels; seamlessly reconstruct checkpoint; preserve
SEVA stalker with lowered rifle on right, wet road, overcast autumn and blocky
style, calm shaded left third. Character-menu edit: remove all UI, text including
gate sign, all characters and thumbnails; reconstruct checkpoint with open wet
ground on right for live model and shaded woodland on left for live card grid.
No baked interface elements. Runtime files:
- `mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/project_y_title_background.png`
- `mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/project_y_characters_background.png`

Implementation keeps live Modern UI controls, save-backed selection and real
armor models; the main-menu background contains the decorative armed stalker.
Character grid uses three columns, scrolling, separate selected model, and all
existing world actions. Game behavior requires user verification.
