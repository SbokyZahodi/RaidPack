# Foliage materials

Generated with the built-in ImageGen tool. Source PNGs retain the generated
alpha; `prepare-foliage-textures.ps1` only resamples to the 256px game size.

Runtime assets:

- `mods/05-project-y-content/src/main/resources/assets/examplemod/textures/block/vegetation/spruce_spray.png`
- `mods/05-project-y-content/src/main/resources/assets/examplemod/textures/block/vegetation/leaf_spray.png`

## Exact spruce prompt

Use case: photorealistic-natural. Asset type: square alpha-cutout foliage texture for a real-time 3D game, to map onto intersecting planes on spruce tree canopies. Generate ONE square image of a dense organic flat spray of multiple short spruce twigs with fine individual evergreen needles, branch tips radiating in varied directions. Entire cluster fully inside frame with a thin fully transparent margin. Natural uneven rounded star-shaped silhouette, small see-through holes between needles, dense overlapping needles in the middle, no rectangular edges. Muted medium gray-green evergreen foliage, soft even diffuse lighting, no dramatic shadows, no gloss, crisp readable needles and slender brown twigs. Top-down orthographic botanical texture, fills about 90 percent of image. Genuine transparent alpha background. No ground, no pot, no trunk, no text, no diagram, no photo background, no checkerboard drawn into the image, no cast shadow.

## Exact broadleaf prompt

Use case: photorealistic-natural. Asset type: square alpha-cutout foliage material for a 3D game. ONE dense botanical cluster of short oak and birch-like leafy twigs, several dozen small realistic distinct pointed oval and lobed leaves, radiating organically in different directions, rounded irregular star-shaped silhouette, dense middle, see-through small spaces between leaves, thin fully transparent margin. Orthographic top-down texture, no perspective. IMPORTANT entirely neutral LIGHT GRAYSCALE material, silvery medium-light gray leaves with subtle veins, tiny gray twigs, NO GREEN because the 3D engine will multiply in its biome color. Even ambient diffuse lighting, minimal baked shadow, no white highlights. Crisp individual leaf edges. Fill 90 percent of square image. Genuine transparent alpha background. No text, no ground, no border, no checkerboard, no pot, no trunk, no cast shadow.
