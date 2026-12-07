# Quest map markers

Approved references: `quest-map-concept.png` (badge composition) and
`quest-icons-source.png` (the eight generated symbols, row-major order).

`build-icons.py` extracts the actual symbols from the generated source instead
of replacing them with the generic PDA glyphs. Binoculars retain their round
lenses, the artifact its elongated facets and claws their tapered curves.
Each symbol sits in a charcoal octagonal medallion
with a colored edge and a fine broken outer perimeter, matching the concept.

The missing-stalker (`poteryashka`) marker uses a contour magnifying glass
drawn by the build script, replacing the portrait while retaining its amber badge.

The hunter-hunt (`hunter_hunt`) marker uses a contour beast skull with broad
cheekbones and long canines, identifying a powerful mutant rather than a human
target. The glyph is drawn by the build script and retains the red danger badge.
The original hood-and-reticle symbol in the source sheet is no longer used.

Rebuild with Python 3 and Pillow:

```
py -3 _dev/assets-source/ui/quest-map/build-icons.py
```

To rebuild only the hunter-hunt badge, append `--only hunter_hunt`.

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
