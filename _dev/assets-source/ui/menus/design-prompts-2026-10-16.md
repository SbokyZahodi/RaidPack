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

The earlier ImageGen edits of the approved menu concepts are superseded: both
derived stills were removed together with the looping courtyard video, because
the menu now continues the Project Y Forge early-loading screen instead of
cutting to a different scene. One still serves the main menu, character
selection and character creation:

- `mods/01-project-y-core/src/main/resources/assets/examplemod/textures/gui/project_y_menu_background.png`
  — byte copy of `_dev/early-agent/resources/assets/projecty/early_loading_background.png`
  (1672x941), the image the early agent draws behind its progress bar.

It is drawn as a static cover-scaled backdrop; the looping video, its FFmpeg
runtime, the rain soundtrack and the `projecty-menu-scene-client.toml` config are
gone. Implementation keeps live Modern UI controls, save-backed selection and
real armor models over the still. Character grid uses three columns, scrolling,
separate selected model, and all existing world actions. Game behavior requires
user verification.
