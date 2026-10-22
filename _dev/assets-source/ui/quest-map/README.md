# Quest map markers

Approved references: `quest-map-concept.png` (badge composition) and
`quest-icons-source.png` (the eight generated symbols, row-major order).

`build-icons.py` extracts the actual symbols from the generated source instead
of replacing them with the generic PDA glyphs. Binoculars retain their round
lenses, the artifact its elongated facets, claws their tapered curves and the
hunter its hood and reticle. Each symbol sits in a charcoal octagonal medallion
with a colored edge and a fine broken outer perimeter, matching the concept.

Rebuild with Python 3 and Pillow:

```
py -3 _dev/assets-source/ui/quest-map/build-icons.py
```

Runtime assets are complete colored `128x128` RGBA badges with antialiased
edges. Every PNG has a `.png.mcmeta` enabling blur and clamp. They display at
36 design units, with the same texture used by the Modern UI fullscreen layer
and JourneyMap's native minimap/web markers. Do not tint the finished badge:
its graphite body and colored symbol already carry their intended colors.
`QuestMapStyle` owns the runtime texture/display dimensions and semantic colors;
keep the script's palette in sync with it.

The user's existing hover-only descriptions and localized titles are preserved.
The hover radius and label clearance cover the entire badge. No tracked-task
status is shown because the current quest snapshot has no selected-task state.
