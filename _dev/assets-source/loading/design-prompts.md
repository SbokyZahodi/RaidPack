# Loading screen design v2

Generated with the built-in ImageGen tool on 2026-10-03.
The prototype is a requested deliverable, not a temporary preview.

- Prototype: `project-y-loading-prototype-v2.png`.
- Production backdrop: `../../early-agent/resources/assets/projecty/early_loading_background.png`.
- The prototype's 47% is illustrative; the runtime draws actual stage progress.

## Prototype prompt

+Use case: ui-mockup.
Asset type: polished 16:9 PC game loading screen design prototype for PROJECT Y, a STALKER-inspired extraction survival game. Render the screen itself edge to edge, no window frame or device mockup.
Primary request: redesign an early Forge loading screen into a beautiful cinematic game opening screen, restrained, expensive-looking, legible, usable at 854x480 as well as 1920x1080.
Scene/backdrop: a desolate exclusion-zone industrial landscape at dusk, misty pine silhouettes, overgrown grass, distant cooling tower and electrical pylons, a subtle warm amber horizon at the far right. Dark petrol charcoal #080D0E; photographic concept-art texture with finely controlled haze. The left half is smoothly shaded almost black for text, the right half carries the atmospheric scenery. Continuous smooth gradient, absolutely no diagonal division.
Composition: generous margins, elegant bold clean sans-serif PROJECT Y title at x 7%, y 32%, width approximately 35%; PROJECT in warm ivory #F4F0E7 and Y in muted amber #E7B675. Small widely spaced amber eyebrow at x7%, y25%: "EXTRACTION / SURVIVAL". Small ivory subtitle beneath title at y43%: "У ЗОНЫ СВОИ ПРАВИЛА."
A refined loading panel at x7%, y62%, width 43%: small label "ПОДГОТОВКА ЗОНЫ", right-aligned amber "47%", then one very thin amber progress line on a dark gray track. Secondary quiet label below: "Загрузка ресурсов". Bottom left x7%, y92%: "THE EXCLUSION ZONE"; bottom right: "1.20.1 / FORGE 47". A hairline divider above footer. One small amber diamond before loading label. Keep this visual hierarchy exact.
Style: modern cinematic editorial typography, smooth antialiased text, sophisticated spacing, atmospheric art. No pixel font, no chunky boxes, no exaggerated HUD ornament, no large floating Y, no bright cyan, no character or weapon, no fake widgets, no extra text, no watermark. The title and background should look like one crafted composition. Prototype quality for direct implementation.

## Production backdrop edit prompt

+Use case: precise-object-edit.
Edit target: this Project Y loading screen prototype.
Produce the production static background for the game loader. Preserve the exact 16:9 dimensions, entire industrial sunset landscape, all lighting, dark left gradient, PROJECT Y title, eyebrow EXTRACTION / SURVIVAL, Russian slogan, footer and footer divider. Change only the loading panel area in the lower left (approximately x 7% to 51%, y 58% to 71%): remove the amber diamond, ПОДГОТОВКА ЗОНЫ label, 47% number, complete progress track and fill, and Загрузка ресурсов subtitle. Inpaint that entire small panel cleanly with the same dark vegetation and soft shaded background. Leave quiet dark space there for a real-time UI overlay. No added text, no new objects, no crop, no borders; the rest of the composition must remain identical.

## Redesign 2026-10-16

Built-in ImageGen, using the actual SEVA item icon and diffuse atlas as references.
Final runtime asset: `_dev/early-agent/resources/assets/projecty/early_loading_background.png`.
Prompt: Minecraft-style cinematic voxel artwork, olive SEVA stalker with broad visor
running from two mutant dogs along an abandoned Soviet industrial woodland road;
character on right, calm left side for loading UI, no text or logos.
Final edit prompt: preserve composition and subjects; overcast autumn Exclusion Zone,
cold grey clouds, muted olive and ochre, low mist, damp ground, readable midtones,
no sunshine, no crushed black shadows, no text or UI.
The sunny first variant was superseded at the user's request.
