# Иконка груза из тайника

Создана 2026-10-13 встроенным инструментом `image_gen`, прозрачный PNG.
Исходник: `quest-cargo-source.png`.
Игровая текстура: `assets/examplemod/textures/item/quest_cargo.png`, 128×128.
При подготовке текстуры удалены прозрачные поля исходника, предмет вписан
в 110×110 и размещён по центру прозрачного холста 128×128 с сохранением alpha.

Модель `examplemod:item/quest_cargo` выбирается для `minecraft:paper`
по свойству `examplemod:quest_cargo`, если есть непустая метка задания
`project_y_quest_item`. Это включает ранее сохранённый груз.

## Промпт

```text
Use case: stylized-concept
Asset type: Project Y / Minecraft 1.20.1 inventory item icon, stash quest cargo.
Primary request: a single compact sealed rectangular parcel recovered from a stalker's hidden stash, clearly readable at 64 to 128 pixels. Wrapped in worn olive-khaki waterproof canvas, bound with two broad aged brown straps crossing around the parcel, one small dull metal clasp and a small unlettered off-white paper seal tucked under the strap. Gently battered, restrained dirt and fraying, believable utilitarian post-apocalyptic equipment.
Style/medium: realistic game inventory asset, crisp textured painted 3D render, moderately chunky detail, muted STALKER equipment aesthetic, no pixelated Minecraft paper shape.
Composition/framing: isolated single object, three-quarter view from slightly above with top, front and right side visible, near-square compact silhouette, centered occupying about 82 percent of square image with consistent padding and no cropped parts.
Lighting/mood: soft upper-left light, clearly readable front and side faces, sufficient local contrast for a dark graphite inventory slot, subtle material highlights.
Color palette: desaturated khaki canvas, earthy brown straps, dull steel clasp, no bright accents.
Scene/backdrop: genuinely transparent alpha background, no floor, no surrounding scene, no external cast shadow.
Constraints: only one closed parcel, no weapons, no ammunition, no extra props, no frame, no labels or letters or numbers or logos or watermark. Preserve clean transparent edges.
```

